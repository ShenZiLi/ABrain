import asyncio
import base64
import json
import unittest
from contextlib import asynccontextmanager

from fastapi.testclient import TestClient
from starlette.websockets import WebSocketDisconnect

from gateway.bailian import MODEL, Settings, create_app


class FakeBailian:
    def __init__(self):
        self.events = asyncio.Queue()
        self.events.put_nowait({"type": "session.created"})
        self.audio_packets = 0

    async def send(self, raw):
        request = json.loads(raw)
        if request["type"] == "session.update":
            assert request["session"]["modalities"] == ["text", "audio"]
            assert request["session"]["audio"]["output"]["voice"] == "Tina"
            assert request["session"]["input_audio_transcription"]["model"] == "qwen3-asr-flash-realtime"
            await self.events.put({"type": "session.updated"})
        elif request["type"] == "input_audio_buffer.append":
            assert base64.b64decode(request["audio"]) == b"\x01\x00"
            self.audio_packets += 1
            turn = self.audio_packets
            response_id = f"answer-{turn}"
            await self.events.put(
                {
                    "type": "conversation.item.input_audio_transcription.completed",
                    "item_id": f"user-{turn}",
                    "transcript": f"提问 {turn}",
                }
            )
            await self.events.put({"type": "response.created", "response": {"id": response_id}})
            await self.events.put({"type": "response.audio.delta", "response_id": response_id, "delta": "AQA="})
            await self.events.put(
                {"type": "response.audio_transcript.delta", "response_id": response_id, "delta": f"回答 {turn}"}
            )
            if turn != 1:
                await self.events.put(
                    {"type": "response.done", "response": {"id": response_id, "status": "completed"}}
                )
        elif request["type"] == "response.cancel":
            await self.events.put({"type": "response.audio.delta", "response_id": "answer-1", "delta": "AQA="})
            await self.events.put(
                {"type": "response.done", "response": {"id": "answer-1", "status": "cancelled"}}
            )

    async def recv(self):
        return json.dumps(await self.events.get())

    def __aiter__(self):
        return self

    async def __anext__(self):
        return await self.recv()


class BailianGatewayTest(unittest.TestCase):
    settings = Settings("upstream-test-key", "ws-test", "cn-beijing", "a" * 32, "Tina")

    def setUp(self):
        @asynccontextmanager
        async def connector(url, **kwargs):
            self.assertEqual(f"wss://ws-test.cn-beijing.maas.aliyuncs.com/api-ws/v1/realtime?model={MODEL}", url)
            self.assertEqual({"Authorization": "Bearer upstream-test-key"}, kwargs["additional_headers"])
            yield FakeBailian()

        self.client = TestClient(create_app(self.settings, connector))
        self.headers = {"Authorization": f"Bearer {self.settings.token}"}

    def test_two_voice_turns_interrupt_and_drop_stale_output(self):
        with self.client.websocket_connect("/v1/voice", headers=self.headers) as session:
            self.assertEqual({"type": "ready"}, session.receive_json())
            for number in (1, 2):
                session.send_bytes(b"\x01\x00")
                self.assertEqual(f"提问 {number}", session.receive_json()["text"])
                self.assertEqual(f"answer-{number}", session.receive_json()["id"])
                self.assertEqual("AQA=", session.receive_json()["delta"])
                self.assertEqual(f"回答 {number}", session.receive_json()["delta"])
                if number == 1:
                    session.send_text("interrupt")
                self.assertEqual(
                    {"type": "response_done", "id": f"answer-{number}", "interrupted": number == 1},
                    session.receive_json(),
                )

    def test_refuses_unauthorized_connection(self):
        with self.assertRaises(WebSocketDisconnect):
            with self.client.websocket_connect("/v1/voice"):
                pass

    def test_refuses_malformed_audio(self):
        with self.client.websocket_connect("/v1/voice", headers=self.headers) as session:
            self.assertEqual("ready", session.receive_json()["type"])
            session.send_bytes(b"\x00")
            self.assertEqual({"type": "error", "code": "protocol"}, session.receive_json())


if __name__ == "__main__":
    unittest.main()
