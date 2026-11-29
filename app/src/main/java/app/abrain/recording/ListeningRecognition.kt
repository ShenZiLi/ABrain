package app.abrain.recording

import android.os.Handler
import android.os.HandlerThread
import okio.ByteString.Companion.toByteString
import app.abrain.archive.RecognitionTask
import app.abrain.archive.ListeningLine
import app.abrain.voice.BailianSettings
import app.abrain.voice.bailianFailure
import app.abrain.voice.bailianHttp
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject

/** Owns network work only. Recording and database callbacks run on the recording worker. */
internal class ListeningRecognition(
    private val id: String,
    private val settings: BailianSettings,
    private val callback: Handler,
    private val onLine: (ListeningLine) -> Unit,
    private val onDraft: (String) -> Unit,
    private val onStatus: (String?) -> Unit,
    private val options: MessageOptions = MessageOptions(),
    private val format: String = "pcm",
    private val onTask: (RecognitionTask) -> Unit = {},
    private val recentContext: List<String> = emptyList(),
    private val imported: Boolean = false,
) {
    private val thread = HandlerThread("ABrain subtitles").apply { start() }
    private val handler = Handler(thread.looper)
    private val queued = AtomicInteger()
    private var socket: WebSocket? = null
    private var generation = ""
    @Volatile private var ready = false
    private var closing = false
    @Volatile private var stopped = false
    @Volatile var terminalError: String? = null
        private set
    private var importedFrames = 0L
    private var retry = 0
    private var startOffset = 0L
    private var latestOffset = 0L
    private var gapStart: Long? = null
    private data class Frame(val bytes: ByteArray, val offsetMs: Long)
    private val pending = ArrayDeque<Frame>()
    private val timeline = AudioTimeMap()
    private val recent = recentContext.takeLast(5).toMutableList()
    private var lastUsage = RecognitionTask("", id, MESSAGE_MODEL, options.json().toString(), "", 0, 0, 0, 0, false)
    private var pendingBytes = 0
    private val drafts = ListeningDrafts()
    private val starts = mutableMapOf<String, Long>()
    private var onStopped: (() -> Unit)? = null

    init { handler.post { connect() } }

    fun offer(samples: ShortArray, frames: Int, offsetMs: Long) {
        if (frames <= 0) return
        val bytes = frames * 2
        if (queued.addAndGet(bytes) > 64_000) {
            queued.addAndGet(-bytes)
            handler.post { fail("字幕发送积压，录音继续。", false) }
            return
        }
        val pcm = ByteBuffer.allocate(bytes).order(ByteOrder.LITTLE_ENDIAN)
        pcm.asShortBuffer().put(samples, 0, frames)
        if (!handler.post {
            queued.addAndGet(-bytes)
            if (!stopped && !closing) {
                latestOffset = offsetMs + frames * 1000L / SAMPLE_RATE
                if (ready) sendAudio(Frame(pcm.array(), offsetMs))
                else if (pendingBytes + bytes <= 64_000 && socket != null) {
                    if (pending.isEmpty()) startOffset = offsetMs
                    pending.addLast(Frame(pcm.array(), offsetMs))
                    pendingBytes += bytes
                } else if (gapStart == null) gapStart = offsetMs
            }
        }) queued.addAndGet(-bytes)
    }

    fun finish(done: () -> Unit) {
        if (!handler.post {
            if (stopped) { callback.post(done); return@post }
            closing = true
            onStopped = done
            handler.removeCallbacks(reconnect)
            if (ready && socket?.send(taskEvent("finish-task").toString()) == true) {
                handler.postDelayed({ shutdown(true) }, 5_000)
            } else {
                if (pendingBytes > 0 && gapStart == null) gapStart = startOffset
                shutdown(true)
            }
        }) callback.post(done)
    }

    fun cancel() { handler.post { shutdown(true) } }

    private val reconnect = Runnable { connect() }

    private fun taskEvent(action: String, input: JSONObject = JSONObject()) = MessageProtocol.command(generation, action, input)

    suspend fun sendImported(bytes: ByteArray) {
        kotlinx.coroutines.withTimeout(30_000) {
            while (!ready || (socket?.queueSize() ?: 0) > 64_000) {
                check(!stopped && terminalError == null) { terminalError ?: "音频识别任务已停止。" }
                kotlinx.coroutines.delay(20)
            }
            val done = kotlinx.coroutines.CompletableDeferred<Unit>()
            if (!handler.post {
                if (stopped || !ready) done.completeExceptionally(IllegalStateException(terminalError ?: "识别连接中断。"))
                else {
                    sendAudio(Frame(bytes, importedFrames * 1000 / SAMPLE_RATE))
                    if (format == "pcm") importedFrames += bytes.size / 2
                    done.complete(Unit)
                }
            }) error("识别任务已停止。")
            done.await()
        }
    }

    private fun connect() {
        if (stopped || closing) return
        if (!settings.configured) {
            callback.post { onStatus("尚未配置百炼，录音继续。请配置后重试字幕。") }
            return
        }
        generation = UUID.randomUUID().toString()
        ready = false
        timeline.clear()
        startOffset = latestOffset
        lastUsage = RecognitionTask(generation, id, MESSAGE_MODEL, options.json().put("format", format).toString(), "", 0, 0, 0, 0, false)
        val initialTask = lastUsage
        callback.post { onTask(initialTask) }
        callback.post { onStatus("正在连接实时字幕…") }
        val epoch = generation
        val request = Request.Builder()
            .url("wss://${settings.host}/api-ws/v1/inference")
            .header("Authorization", "Bearer ${settings.apiKey}").build()
        socket = bailianHttp.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                handler.post {
                    if (epoch == generation && !stopped) {
                        webSocket.send(MessageProtocol.start(generation, options, format, recent).toString())
                    }
                }
            }
            override fun onMessage(webSocket: WebSocket, text: String) {
                handler.post {
                    if (!stopped && epoch == generation) {
                        runCatching { receive(JSONObject(text)) }
                            .onFailure { fail("字幕响应异常，录音继续。", true) }
                    }
                }
            }
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                handler.post {
                    if (!stopped && epoch == generation) {
                        fail(bailianFailure(response?.code) + "录音继续。", response?.code !in listOf(401, 403))
                    }
                }
            }
            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(code, null)
                handler.post {
                    if (!stopped && epoch == generation) fail("字幕连接已中断，录音继续。", true)
                }
            }
        })
        handler.postDelayed({
            if (!stopped && epoch == generation && !ready) fail("字幕连接超时，录音继续。", true)
        }, 14_000)
    }

    private fun receive(data: JSONObject) {
        val header = data.optJSONObject("header") ?: return
        if (header.optString("task_id") != generation) return
        val payload = data.optJSONObject("payload") ?: JSONObject()
        val event = header.optString("event")
        if (payload.has("usage")) {
            lastUsage = MessageProtocol.usage(lastUsage, data)
            val task = lastUsage
            callback.post { onTask(task) }
        }
        when (event) {
            "task-started" -> {
                ready = true
                retry = 0
                closeGap()
                callback.post { onStatus(null) }
                while (pending.isNotEmpty() && ready) {
                    val frame = pending.removeFirst()
                    pendingBytes -= frame.bytes.size
                    sendAudio(frame)
                }
            }
            "result-generated" -> {
                val sentence = payload.optJSONObject("output")?.optJSONObject("sentence") ?: return
                if (sentence.optBoolean("heartbeat")) return
                val sentenceId = sentence.optInt("sentence_id", -1)
                if (sentenceId < 1) return
                val key = sentenceId.toString()
                val final = sentence.optBoolean("sentence_end")
                val text = sentence.optString("text")
                starts[key] = project(sentence.optLong("begin_time"))
                if (final) {
                    if (!drafts.complete(key)) return
                    val line = MessageProtocol.line(id, generation, sentence, data, ::project)
                    if (text.isNotBlank()) {
                        callback.post { onLine(line) }
                        recent.add(text)
                        while (recent.size > 5) recent.removeAt(0)
                        if (options.contextEnabled && !closing) socket?.send(taskEvent("continue-task",
                            JSONObject().put("context", options.context(recent))).toString())
                    }
                } else {
                    val stash = sentence.optJSONObject("stash")?.optString("text").orEmpty()
                    drafts.update(key, text, stash)
                }
                val preview = drafts.preview
                callback.post { onDraft(preview) }
            }
            "task-finished" -> {
                val task = lastUsage.copy(finished = true)
                callback.post { onTask(task) }
                if (closing) shutdown(true) else fail("字幕任务已结束，正在重连。", true)
            }
            "task-failed" -> fail("Message 识别失败：${header.optString("error_code")} ${header.optString("error_message")}", false)
        }
    }

    private fun project(timeMs: Long, endBoundary: Boolean = false): Long =
        if (format == "pcm") timeline.project(timeMs, endBoundary) else timeMs

    private fun sendAudio(frame: Frame) {
        val ws = socket ?: return
        if (ws.queueSize() > 128_000 || !ws.send(frame.bytes.toByteString())) {
            fail("字幕发送中断，录音继续。", true)
        } else if (format == "pcm") {
            timeline.append(frame.bytes.size / 2, frame.offsetMs)
        }
    }

    private fun emit(key: String, text: String, status: String) {
        if (text.isBlank()) return
        val line = ListeningLine(id, "$generation:$key", starts[key] ?: latestOffset, text, status)
        callback.post { onLine(line) }
    }

    private fun saveDrafts() {
        drafts.pending.forEach { (key, text) -> emit(key, text, "partial") }
        drafts.clear()
        callback.post { onDraft("") }
    }

    private fun closeGap() {
        gapStart?.let { start ->
            val line = ListeningLine(id, "gap:${UUID.randomUUID()}", start, "此段暂无字幕", "gap")
            callback.post { onLine(line) }
        }
        gapStart = null
    }

    private fun fail(message: String, retryable: Boolean) {
        if (stopped) return
        saveDrafts()
        ready = false
        generation = UUID.randomUUID().toString()
        socket?.cancel()
        socket = null
        if (gapStart == null) gapStart = if (pendingBytes > 0) startOffset else latestOffset
        pending.clear()
        pendingBytes = 0
        callback.post { onStatus(message) }
        if (!retryable || imported) terminalError = message
        if (closing) { shutdown(true); return }
        handler.removeCallbacks(reconnect)
        if (retryable && !imported) handler.postDelayed(reconnect, (1_000L shl retry.coerceAtMost(5)).coerceAtMost(30_000L))
        retry++
    }

    private fun shutdown(savePartial: Boolean) {
        if (stopped) return
        stopped = true
        if (savePartial) saveDrafts()
        closeGap()
        socket?.close(1000, null)
        socket = null
        handler.removeCallbacksAndMessages(null)
        onStopped?.let { callback.post(it) }
        thread.quitSafely()
    }
}
