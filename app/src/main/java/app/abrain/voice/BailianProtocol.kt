package app.abrain.voice

import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject

internal val bailianHttp = OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
    .pingInterval(20, TimeUnit.SECONDS).readTimeout(0, TimeUnit.SECONDS).build()

internal fun bailianRequest(settings: BailianSettings): Request =
    Request.Builder().url("wss://${settings.host}/api-ws/v1/realtime?model=$BAILIAN_VOICE_MODEL")
        .header("Authorization", "Bearer ${settings.apiKey}").build()

internal fun bailianSessionUpdate(): JSONObject =
    JSONObject().put("type", "session.update").put(
        "session", JSONObject()
            .put("modalities", JSONArray(listOf("text", "audio")))
            .put("audio", JSONObject().put("output", JSONObject().put("voice", "Tina")))
            .put("input_audio_transcription", JSONObject().put("model", "qwen3-asr-flash-realtime"))
            .put("turn_detection", JSONObject().put("type", "semantic_vad")
                .put("threshold", 0.6).put("silence_duration_ms", 900))
            .put("instructions", "你是 ABrain，一位说中文的 AI 伴侣。自然、简洁地回答。没有依据时说明不确定。"),
    )

internal fun bailianFailure(code: Int?): String = when (code) {
    401, 403 -> "百炼拒绝连接，请检查 API Key、地域和模型权限。"
    429 -> "百炼请求频率过高，请稍后再试。"
    else -> "无法连接阿里百炼，请检查网络。"
}

internal suspend fun testBailian(settings: BailianSettings) {
    check(settings.configured)
    try {
        withTimeout(14_000) {
            suspendCancellableCoroutine<Unit> { result ->
                fun fail(message: String) {
                    if (result.isActive) result.resumeWithException(IllegalStateException(message))
                }
                val ws = bailianHttp.newWebSocket(
                    bailianRequest(settings),
                    object : WebSocketListener() {
                        override fun onMessage(webSocket: WebSocket, text: String) {
                            if (!result.isActive) return
                            val type = runCatching { JSONObject(text).getString("type") }.getOrNull()
                            when (type) {
                                "session.created" -> if (!webSocket.send(bailianSessionUpdate().toString())) {
                                    webSocket.cancel()
                                    fail("百炼连接在测试中断开，请重试。")
                                }
                                "session.updated" -> {
                                    result.resume(Unit)
                                    webSocket.close(1000, null)
                                }
                                "error", null -> {
                                    webSocket.cancel()
                                    fail("百炼拒绝了所选模型的会话配置。")
                                }
                            }
                        }

                        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                            fail(bailianFailure(response?.code))
                        }

                        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                            webSocket.close(1000, null)
                            fail("百炼在测试完成前关闭了连接，请重试。")
                        }
                    },
                )
                result.invokeOnCancellation { ws.cancel() }
            }
        }
    } catch (_: TimeoutCancellationException) {
        throw IllegalStateException("百炼连接测试超时，请检查网络。")
    }
}
