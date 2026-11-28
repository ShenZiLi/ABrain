import asyncio
import base64
import hmac
import json
import os
import re
import time
from dataclasses import dataclass

from fastapi import FastAPI, WebSocket, WebSocketDisconnect
from starlette.websockets import WebSocketState
from websockets.asyncio.client import connect
from websockets.exceptions import WebSocketException
from gateway.memory import bailian_criteria, bailian_extract, install_memory


MODEL = "qwen3.8-omni-flash-realtime"
REGIONS = {"cn-beijing", "ap-southeast-1"}
MAX_FRAME_BYTES = 6400
SESSION_SECONDS = 20 * 60
PCM_BYTES_PER_SECOND = 32000
DEFAULT_PERSONA = (
    "你是 ABrain，一位说中文的 AI 伴侣。自然、简洁地回答。"
    "先理解用户的问题，再给出有帮助的回应。没有依据时说明不确定，"
    "不要假称记得当前会话之外的经历。"
)


@dataclass(frozen=True)
class Settings:
    api_key: str
    workspace: str
    region: str
    token: str
    voice: str

    @classmethod
    def from_env(cls):
        values = cls(
            os.getenv("DASHSCOPE_API_KEY", ""),
            os.getenv("DASHSCOPE_WORKSPACE_ID", ""),
            os.getenv("DASHSCOPE_REGION", "cn-beijing"),
            os.getenv("ABRAIN_GATEWAY_TOKEN", ""),
            os.getenv("DASHSCOPE_VOICE", "Tina"),
        )
        if (
            not values.api_key
            or not re.fullmatch(r"[A-Za-z0-9][A-Za-z0-9-]{0,62}", values.workspace)
            or values.region not in REGIONS
            or not re.fullmatch(r"[A-Za-z0-9_-]{32,128}", values.token)
        ):
            raise RuntimeError("配置百炼 API 密钥、Workspace ID、有效地域和独立的网关令牌。")
        return values

    @property
    def url(self):
        return (
            f"wss://{self.workspace}.{self.region}.maas.aliyuncs.com"
            f"/api-ws/v1/realtime?model={MODEL}"
        )


def session_update(voice):
    return {
        "type": "session.update",
        "session": {
            "modalities": ["text", "audio"],
            "input_audio_transcription": {"model": "qwen3-asr-flash-realtime"},
            "audio": {"output": {"voice": voice}},
            "turn_detection": {"type": "server_vad", "silence_duration_ms": 700},
            "instructions": DEFAULT_PERSONA,
        },
    }


class ProtocolError(Exception):
    pass


class UpstreamError(Exception):
    pass


async def send_event(upstream, event):
    await upstream.send(json.dumps(event))


async def wait_until_ready(upstream, voice):
    async with asyncio.timeout(12):
        while True:
            event = json.loads(await upstream.recv())
            if event["type"] == "session.created":
                await send_event(upstream, session_update(voice))
            elif event["type"] == "session.updated":
                return
            elif event["type"] == "error":
                raise UpstreamError


class Conversation:
    def __init__(self, client, upstream):
        self.client = client
        self.upstream = upstream
        self.active_response = None
        self.interrupted = set()

    async def receive_audio(self):
        started = time.monotonic()
        sent = 0
        while True:
            message = await self.client.receive()
            if message["type"] == "websocket.disconnect":
                return
            audio = message.get("bytes")
            if audio is None:
                if message.get("text") != "interrupt":
                    raise ProtocolError
                if self.active_response and self.active_response not in self.interrupted:
                    self.interrupted.add(self.active_response)
                    await send_event(self.upstream, {"type": "response.cancel"})
                continue
            if not 0 < len(audio) <= MAX_FRAME_BYTES or len(audio) % 2:
                raise ProtocolError
            sent += len(audio)
            if sent > (time.monotonic() - started + 2) * PCM_BYTES_PER_SECOND:
                raise ProtocolError
            await send_event(
                self.upstream,
                {"type": "input_audio_buffer.append", "audio": base64.b64encode(audio).decode("ascii")},
            )

    async def receive_reply(self):
        async for raw in self.upstream:
            event = json.loads(raw)
            kind = event["type"]
            if kind == "input_audio_buffer.speech_started":
                if self.active_response:
                    self.interrupted.add(self.active_response)
                await self.client.send_json({"type": "speech_started"})
            elif kind == "input_audio_buffer.speech_stopped":
                await self.client.send_json({"type": "speech_stopped"})
            elif kind == "conversation.item.input_audio_transcription.completed":
                await self.client.send_json(
                    {"type": "user_text", "id": event["item_id"], "text": event["transcript"]}
                )
            elif kind == "response.created":
                self.active_response = event["response"]["id"]
                await self.client.send_json({"type": "response_started", "id": self.active_response})
            elif kind in {"response.audio.delta", "response.audio_transcript.delta"}:
                response_id = event["response_id"]
                if response_id == self.active_response and response_id not in self.interrupted:
                    await self.client.send_json(
                        {
                            "type": "audio" if kind == "response.audio.delta" else "assistant_delta",
                            "id": response_id,
                            "delta": event["delta"],
                        }
                    )
            elif kind == "response.audio_transcript.done":
                if event["response_id"] not in self.interrupted:
                    await self.client.send_json(
                        {"type": "assistant_text", "id": event["response_id"], "text": event["transcript"]}
                    )
            elif kind == "response.done":
                response_id = event["response"]["id"]
                if self.active_response == response_id:
                    self.active_response = None
                await self.client.send_json(
                    {
                        "type": "response_done",
                        "id": response_id,
                        "interrupted": (
                            response_id in self.interrupted or event["response"]["status"] != "completed"
                        ),
                    }
                )
                self.interrupted.discard(response_id)
            elif kind == "error":
                error = event.get("error", {})
                if error.get("code") not in {"response_cancel_not_active", "response_not_found"}:
                    raise UpstreamError

    async def run(self):
        tasks = [asyncio.create_task(self.receive_audio()), asyncio.create_task(self.receive_reply())]
        try:
            done, _ = await asyncio.wait(tasks, return_when=asyncio.FIRST_COMPLETED)
            for task in done:
                task.result()
        finally:
            for task in tasks:
                task.cancel()
            await asyncio.gather(*tasks, return_exceptions=True)


def create_app(settings=None, connector=connect, memory_extractor=bailian_extract, criteria_generator=bailian_criteria):
    app = FastAPI(docs_url=None, redoc_url=None, openapi_url=None)
    busy = False
    def resolve_settings():
        return settings or Settings.from_env()

    install_memory(app, resolve_settings, memory_extractor, criteria_generator)

    @app.websocket("/v1/voice")
    async def voice(client: WebSocket):
        nonlocal busy
        config = settings or Settings.from_env()
        provided = client.headers.get("authorization", "")
        if not hmac.compare_digest(provided.encode(), f"Bearer {config.token}".encode()):
            await client.close(code=1008)
            return
        if busy:
            await client.accept()
            await client.send_json({"type": "error", "code": "busy"})
            await client.close(code=1013)
            return
        busy = True
        try:
            await client.accept()
            async with connector(
                config.url,
                additional_headers={"Authorization": f"Bearer {config.api_key}"},
                open_timeout=10,
                close_timeout=2,
                max_size=2**20,
            ) as upstream:
                await wait_until_ready(upstream, config.voice)
                await client.send_json({"type": "ready"})
                async with asyncio.timeout(SESSION_SECONDS):
                    await Conversation(client, upstream).run()
            if client.client_state != WebSocketState.DISCONNECTED:
                await client.close()
        except WebSocketDisconnect:
            pass
        except ProtocolError:
            await report_error(client, "protocol", 1008)
        except TimeoutError:
            await report_error(client, "timeout", 1011)
        except (UpstreamError, WebSocketException, OSError, ValueError, KeyError):
            await report_error(client, "bailian", 1011)
        finally:
            busy = False

    return app


async def report_error(client, code, close_code):
    try:
        await client.send_json({"type": "error", "code": code})
        await client.close(code=close_code)
    except (WebSocketDisconnect, RuntimeError, OSError):
        pass


def from_environment():
    return create_app(Settings.from_env())
