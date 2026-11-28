package app.abrain.voice

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.os.Handler
import android.os.HandlerThread
import android.util.Base64
import app.abrain.BuildConfig
import app.abrain.archive.ArchiveRepository
import app.abrain.archive.Segment
import app.abrain.archive.VoiceLine
import app.abrain.recording.RecordingSession
import app.abrain.recording.SAMPLE_RATE
import java.net.URI
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.ArrayDeque
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject

internal data class CallState(
    val status: String = "正在连接阿里云百炼",
    val live: Boolean = false,
    val speaking: Boolean = false,
    val ended: Boolean = false,
    val draft: String = "",
    val lines: List<VoiceLine> = emptyList(),
)

internal fun validGateway(value: String): Boolean {
    val uri = runCatching { URI(value) }.getOrNull() ?: return false
    val encrypted = uri.scheme == "wss"
    val emulator = BuildConfig.DEBUG && uri.scheme == "ws" && uri.host == "10.0.2.2"
    return (encrypted || emulator) && uri.host != null && uri.userInfo == null &&
        uri.fragment == null && uri.query == null && uri.rawPath == "/v1/voice" &&
        (uri.port == -1 || uri.port in 1..65_535) &&
        runCatching { Request.Builder().url(value).build() }.isSuccess
}

internal class BailianCall(context: Context, model: BailianModel, apiKey: String) {
    private val app = context.applicationContext
    private val thread = HandlerThread("ABrain voice call").apply { start() }
    private val worker = Handler(thread.looper)
    private val id = UUID.randomUUID().toString()
    private val mutableState = MutableStateFlow(CallState())
    val state = mutableState.asStateFlow()

    private var socket: WebSocket? = null
    private var archive: ArchiveRepository? = null
    private var archivedPcm: RecordingSession? = null
    private var mic: AudioRecord? = null
    private var echo: AcousticEchoCanceler? = null
    private var track: AudioTrack? = null
    private var closed = false
    private var responseId: String? = null
    private var responseDone = false
    private var reply = ""
    private val queued = ArrayDeque<ByteArray>()
    private var bufferedBytes = 0
    private var offset = 0
    private var writtenFrames = 0L
    private var ordinal = 0
    private val samples = ShortArray(640)
    private val startupTimeout = Runnable { finish("连接百炼超时，请检查网络。") }

    init {
        val request = bailianRequest(model, apiKey)
        worker.post {
            socket = bailianHttp.newWebSocket(request, object : WebSocketListener() {
                override fun onMessage(webSocket: WebSocket, text: String) {
                    worker.post {
                        if (!closed) try {
                            event(JSONObject(text))
                        } catch (_: Exception) {
                            finish("语音会话处理失败，已保存可用内容。")
                        }
                    }
                }

                override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                    webSocket.close(1000, null)
                    worker.post { finish("语音连接已结束。") }
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    worker.post {
                        finish(bailianFailure(response?.code))
                    }
                }
            })
            worker.postDelayed(startupTimeout, 25_000)
        }
    }

    fun interrupt() {
        worker.post {
            if (!closed && responseId != null) try {
                val generating = !responseDone
                endReply(interrupted = true)
                if (generating) send(JSONObject().put("type", "response.cancel"))
            } catch (_: Exception) {
                finish("无法保存被打断的回答。")
            }
        }
    }

    fun stop() {
        if (!state.value.ended) worker.post { finish() }
    }

    private fun event(event: JSONObject) {
        when (event.getString("type")) {
            "session.created" -> send(bailianSessionUpdate())
            "session.updated" -> if (mic == null) startAudio()
            "input_audio_buffer.speech_started" -> {
                endReply(interrupted = true)
                mutableState.value = mutableState.value.copy(status = "正在听你说")
            }
            "input_audio_buffer.speech_stopped" -> mutableState.value = mutableState.value.copy(status = "伴侣在回答")
            "conversation.item.input_audio_transcription.completed" -> save("你", event.optString("transcript"))
            "response.created" -> {
                endReply(interrupted = true)
                responseId = event.getJSONObject("response").getString("id")
                mutableState.value = mutableState.value.copy(speaking = true, status = "伴侣在回答")
            }
            "response.audio.delta" -> if (event.getString("response_id") == responseId) {
                val bytes = Base64.decode(event.getString("delta"), Base64.DEFAULT)
                if (bytes.size % 2 != 0 || bufferedBytes + bytes.size > OUTPUT_RATE * 2 * 30) {
                    finish("回复音频缓冲异常，会话已结束。")
                } else if (bytes.isNotEmpty()) {
                    queued.addLast(bytes)
                    bufferedBytes += bytes.size
                }
            }
            "response.audio_transcript.delta", "response.audio_transcript.done" -> if (event.getString("response_id") == responseId) {
                reply = if (event.has("transcript")) event.getString("transcript").take(20_000)
                else (reply + event.optString("delta")).take(20_000)
                mutableState.value = mutableState.value.copy(draft = reply)
            }
            "response.done" -> {
                val response = event.getJSONObject("response")
                if (response.getString("id") == responseId) {
                    if (response.optString("status") == "completed") responseDone = true
                    else endReply(interrupted = true)
                }
            }
            "error" -> {
                val code = event.optJSONObject("error")?.optString("code").orEmpty()
                if (code !in setOf("response_cancel_not_active", "response_not_found")) {
                    finish("百炼拒绝了语音会话，请检查设置中的 Key 和模型权限。")
                }
            }
        }
    }

    private fun send(event: JSONObject) {
        check(socket?.send(event.toString()) == true)
    }

    @SuppressLint("MissingPermission")
    private fun startAudio() {
        worker.removeCallbacks(startupTimeout)
        val inputSize = AudioRecord.getMinBufferSize(
            SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
        )
        val outputSize = AudioTrack.getMinBufferSize(
            OUTPUT_RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT,
        )
        check(inputSize > 0 && outputSize > 0)
        val source = AudioRecord(
            MediaRecorder.AudioSource.VOICE_COMMUNICATION, SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT, inputSize * 2,
        ).also { mic = it }
        check(source.state == AudioRecord.STATE_INITIALIZED)
        if (AcousticEchoCanceler.isAvailable()) {
            echo = runCatching { AcousticEchoCanceler.create(source.audioSessionId)?.apply { enabled = true } }
                .getOrNull()
        }
        val sink = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build(),
            )
            .setAudioFormat(
                AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(OUTPUT_RATE).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build(),
            )
            .setBufferSizeInBytes(outputSize * 2)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build().also { track = it }
        check(sink.state == AudioTrack.STATE_INITIALIZED)
        val repository = ArchiveRepository.get(app)
        repository.start(id, "voice")
        archive = repository
        archivedPcm = RecordingSession { repository.seal(Segment(id, it.sequence, it.startMs, it.frames), it.bytes) }
            .also { it.resume(0) }
        source.startRecording()
        check(source.recordingState == AudioRecord.RECORDSTATE_RECORDING)
        mutableState.value = CallState(status = "可以开始说话", live = true)
        worker.post(pump)
    }

    private val pump = object : Runnable {
        override fun run() {
            val source = mic ?: return
            val sink = track ?: return
            try {
                val count = source.read(samples, 0, samples.size, AudioRecord.READ_NON_BLOCKING)
                check(count >= 0)
                if (count > 0) {
                    archivedPcm?.append(samples, count)
                    val data = ByteBuffer.allocate(count * 2).order(ByteOrder.LITTLE_ENDIAN)
                    data.asShortBuffer().put(samples, 0, count)
                    val connection = checkNotNull(socket)
                    check(connection.queueSize() < SAMPLE_RATE * 3L * 3)
                    send(JSONObject().put("type", "input_audio_buffer.append")
                        .put("audio", Base64.encodeToString(data.array(), Base64.NO_WRAP)))
                }
                queued.firstOrNull()?.let { packet ->
                    if (sink.playState != AudioTrack.PLAYSTATE_PLAYING) sink.play()
                    val bytes = sink.write(packet, offset, packet.size - offset, AudioTrack.WRITE_NON_BLOCKING)
                    check(bytes >= 0)
                    offset += bytes
                    writtenFrames += bytes / 2
                    bufferedBytes -= bytes
                    if (offset == packet.size) {
                        queued.removeFirst()
                        offset = 0
                    }
                }
                if (responseDone && queued.isEmpty() && sink.playbackHeadPosition.toUInt().toLong() >= writtenFrames) {
                    endReply(interrupted = false)
                }
                worker.postDelayed(this, 15)
            } catch (_: Exception) {
                finish("语音传输或录音写入失败，已保留可用内容。")
            }
        }
    }

    private fun endReply(interrupted: Boolean) {
        if (responseId == null) return
        track?.apply {
            if (playState == AudioTrack.PLAYSTATE_PLAYING) pause()
            flush()
        }
        queued.clear()
        bufferedBytes = 0
        offset = 0
        writtenFrames = 0
        responseId = null
        responseDone = false
        val text = reply
        reply = ""
        save("伴侣", text, interrupted)
        mutableState.value = mutableState.value.copy(speaking = false, draft = "", status = "可以继续说话")
    }

    private fun save(speaker: String, text: String, interrupted: Boolean = false) {
        if (text.isBlank() && !interrupted) return
        val line = VoiceLine(id, ordinal++, speaker, text.take(20_000), interrupted)
        archive?.save(line)
        mutableState.value = mutableState.value.copy(lines = (mutableState.value.lines + line).takeLast(80))
    }

    private fun finish(reason: String? = null) {
        if (closed) return
        closed = true
        worker.removeCallbacksAndMessages(null)
        socket?.close(1000, null)
        runCatching { mic?.stop() }
        runCatching { mic?.release() }
        runCatching { echo?.release() }
        val replySaved = runCatching { endReply(interrupted = true) }.isSuccess
        val audioSaved = runCatching { archivedPcm?.finish() }.isSuccess
        runCatching { track?.release() }
        val finalReason = if (replySaved && audioSaved) reason else "会话保存不完整，请检查设备存储。"
        runCatching { archive?.state(id, if (finalReason == null) "complete" else "interrupted", finalReason) }
        mutableState.value = mutableState.value.copy(
            status = finalReason ?: "语音会话已结束", live = false, speaking = false, ended = true,
        )
        thread.quitSafely()
    }

    companion object {
        private const val OUTPUT_RATE = 24_000
    }
}
