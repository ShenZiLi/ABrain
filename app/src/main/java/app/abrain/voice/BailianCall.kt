package app.abrain.voice

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.util.Base64
import app.abrain.archive.ArchiveRepository
import app.abrain.archive.Segment
import app.abrain.archive.VoiceLine
import app.abrain.recording.RecordingSession
import app.abrain.recording.SAMPLE_RATE
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject

internal enum class CallPhase { CONNECTING, LISTENING, ANSWERING, RECONNECTING, ENDED }

internal data class CallState(
    val status: String = "连接中...",
    val phase: CallPhase = CallPhase.CONNECTING,
    val live: Boolean = false,
    val speaking: Boolean = false,
    val inputLevel: Float = 0f,
    val ended: Boolean = false,
    val muted: Boolean = false,
    val draft: String = "",
    val lines: List<VoiceLine> = emptyList(),
)

internal class BailianCall(context: Context, private val settings: BailianSettings) {
    private val app = context.applicationContext
    private val audioManager = app.getSystemService(AudioManager::class.java)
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
    private var previousAudioMode: Int? = null
    private var previousAudioDevice: AudioDeviceInfo? = null
    private var changedDevice = false
    private var closed = false
    private var reconnectAttempts = 0
    private var reconnecting = false
    private var audioAppended = false
    private var lastPictureSent = -FRAME_INTERVAL_MS
    private var userSpeaking = false
    private var latestPicture: Picture? = null
    private data class Picture(val jpeg: ByteArray, val captured: Long, val active: () -> Boolean)
    private val turns = VoiceTurns()
    private var ordinal = 0
    private val samples = ShortArray(640)
    private val startupTimeout = Runnable { finish("网络延迟较高，请继续等待或挂断重试。") }
    private val reconnectTimeout = Runnable { finish("连接异常，请挂断重试。") }

    init {
        openSocket()
    }

    private fun openSocket() {
        worker.post {
            if (closed) return@post
            audioAppended = false
            userSpeaking = false
            socket = bailianHttp.newWebSocket(bailianRequest(settings), object : WebSocketListener() {
                override fun onMessage(webSocket: WebSocket, text: String) {
                    worker.post {
                        if (!closed && socket === webSocket) try {
                            event(JSONObject(text))
                        } catch (_: Exception) {
                            finish("语音会话处理失败，已保存可用内容。")
                        }
                    }
                }

                override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                    webSocket.close(1000, null)
                    worker.post { if (socket === webSocket) disconnected("语音连接已结束。") }
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    worker.post { if (socket === webSocket) disconnected(bailianFailure(response?.code), response?.code) }
                }
            })
            if (reconnecting) worker.postDelayed(reconnectTimeout, 12_000)
            else worker.postDelayed(startupTimeout, 25_000)
        }
    }

    private fun disconnected(reason: String, code: Int? = null) {
        if (closed || reconnecting) return
        worker.removeCallbacks(startupTimeout)
        val permanent = code in setOf(401, 403, 429) || reason.startsWith("百炼")
        if (!state.value.live || !networkRelated(reason) || reconnectAttempts >= MAX_RECONNECT || permanent) {
            finish(reason)
            return
        }
        reconnectAttempts++
        reconnecting = true
        mutableState.value = mutableState.value.copy(
            status = "当前网络波动中，正在重新连接", phase = CallPhase.RECONNECTING,
        )
        socket = null
        worker.postDelayed({ openSocket() }, RECONNECT_DELAY_MS * reconnectAttempts)
    }

    private fun networkRelated(reason: String): Boolean =
        reason.contains("网络") || reason.contains("连接") || reason.contains("超时")

    fun interrupt() {
        worker.post {
            val reply = turns.head
            if (!closed && reply != null) try {
                val cancelUpstream = !reconnecting && reply.status == null && !turns.anotherReplyGenerating(reply)
                endReply(reply, interrupted = true)
                if (cancelUpstream) send(JSONObject().put("type", "response.cancel"))
            } catch (_: Exception) {
                finish("打断回复时连接或保存失败。")
            }
        }
    }

    fun toggleMute() {
        worker.post {
            if (closed || !state.value.live) return@post
            val source = mic ?: return@post
            try {
                val muted = !state.value.muted
                if (muted) {
                    userSpeaking = false
                    source.stop()
                    turns.clearSpeech()
                    if (!reconnecting) send(JSONObject().put("type", "input_audio_buffer.clear"))
                    archivedPcm?.pause()
                } else {
                    source.startRecording()
                    check(source.recordingState == AudioRecord.RECORDSTATE_RECORDING)
                    archivedPcm?.let { it.resume(it.framesCaptured * 1_000L / SAMPLE_RATE) }
                }
                mutableState.value = mutableState.value.copy(muted = muted, inputLevel = 0f)
            } catch (_: Exception) {
                finish("无法切换麦克风，已保存可用内容。")
            }
        }
    }

    fun stop() {
        if (!state.value.ended) worker.post { finish() }
    }

    fun sendPicture(jpeg: ByteArray, sourceIsActive: () -> Boolean) {
        if (jpeg.isEmpty() || jpeg.size > MAX_PICTURE_BYTES) return
        val picture = Picture(jpeg, SystemClock.elapsedRealtime(), sourceIsActive)
        worker.post {
            if (closed || !picture.active()) return@post
            latestPicture = picture
            flushPicture()
        }
    }

    private fun flushPicture() {
        val connection = socket ?: return
        val picture = latestPicture ?: return
        val now = SystemClock.elapsedRealtime()
        if (closed || reconnecting || !state.value.live || !audioAppended || !userSpeaking ||
            !picture.active() || now - picture.captured > FRAME_INTERVAL_MS * 2 ||
            now - lastPictureSent < FRAME_INTERVAL_MS || connection.queueSize() > 4 * 1024
        ) return
        if (connection.send(JSONObject().put("type", "input_image_buffer.append")
            .put("image", Base64.encodeToString(picture.jpeg, Base64.NO_WRAP)).toString())) {
            lastPictureSent = now
            latestPicture = null
        }
    }

    private fun event(event: JSONObject) {
        when (event.getString("type")) {
            "session.created" -> send(bailianSessionUpdate())
            "session.updated" -> if (mic == null) {
                startAudio()
            } else if (reconnecting) {
                reconnecting = false
                worker.removeCallbacks(reconnectTimeout)
                while (true) {
                    val reply = turns.head ?: break
                    endReply(reply, interrupted = false)
                }
                mutableState.value = mutableState.value.copy(
                    status = "网络已恢复，连接正常", phase = CallPhase.LISTENING,
                )
                worker.postDelayed({ if (!closed && !reconnecting) refreshReply() }, 1_200)
            }
            "input_audio_buffer.speech_started" -> if (!state.value.muted) {
                userSpeaking = true
                flushPicture()
                event.optString("item_id").takeIf { it.isNotBlank() }?.let(turns::heardSpeech)
                if (!turns.active) mutableState.value = mutableState.value.copy(
                    status = "正在听...", phase = CallPhase.LISTENING,
                )
            }
            "input_audio_buffer.speech_stopped" -> userSpeaking = false
            "input_audio_buffer.committed" -> if (!state.value.muted) {
                userSpeaking = false
                turns.confirmedSpeech(event.optString("item_id"))?.let { reply ->
                    retireDrainedReply()
                    if (turns.head === reply) endReply(reply, interrupted = true)
                }
                refreshReply("伴侣在回答")
            }
            "conversation.item.input_audio_transcription.completed" -> save("你", event.optString("transcript"))
            "response.created" -> {
                turns.add(event.getJSONObject("response").getString("id"))
                refreshReply()
            }
            "response.audio.delta" -> turns[event.getString("response_id")]?.let { reply ->
                val bytes = Base64.decode(event.getString("delta"), Base64.DEFAULT)
                if (bytes.size % 2 != 0 || reply.buffered + bytes.size > OUTPUT_RATE * 2 * 30) {
                    finish("回复音频缓冲异常，会话已结束。")
                } else if (bytes.isNotEmpty()) {
                    reply.audio.addLast(bytes)
                    reply.buffered += bytes.size
                }
            }
            "response.audio_transcript.delta", "response.audio_transcript.done" -> turns[event.getString("response_id")]?.let { reply ->
                reply.text = if (event.has("transcript")) event.getString("transcript").take(20_000)
                else (reply.text + event.optString("delta")).take(20_000)
                if (turns.head === reply) refreshReply()
            }
            "response.done" -> {
                val response = event.getJSONObject("response")
                turns[response.getString("id")]?.let { reply ->
                    reply.status = response.optString("status")
                    if (reply.status == "cancelled") {
                        reply.cancelConfirmationUntil = SystemClock.elapsedRealtime() + CANCEL_CONFIRMATION_MS
                    }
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
        previousAudioMode = audioManager.mode
        previousAudioDevice = audioManager.communicationDevice
        audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
        val device = audioManager.communicationDevice
        if (device == null || device.type == AudioDeviceInfo.TYPE_BUILTIN_EARPIECE) {
            val speaker = audioManager.availableCommunicationDevices
                .firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
            if (speaker != null) changedDevice = audioManager.setCommunicationDevice(speaker)
        }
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
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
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
        mutableState.value = CallState(status = "你可以开始说话", phase = CallPhase.LISTENING, live = true)
        worker.post(pump)
    }

    private var lastLevelAt = 0L

    private val pump = object : Runnable {
        override fun run() {
            val source = mic ?: return
            val sink = track ?: return
            try {
                val count = if (state.value.muted) 0 else source.read(samples, 0, samples.size, AudioRecord.READ_NON_BLOCKING)
                check(count >= 0)
                val now = SystemClock.elapsedRealtime()
                if (now - lastLevelAt >= 60) {
                    lastLevelAt = now
                    mutableState.value = mutableState.value.copy(
                        inputLevel = if (state.value.muted) 0f else callInputLevel(samples, count),
                    )
                }
                if (count > 0) {
                    archivedPcm?.append(samples, count)
                    val connection = socket
                    if (!reconnecting && connection != null) {
                        val data = ByteBuffer.allocate(count * 2).order(ByteOrder.LITTLE_ENDIAN)
                        data.asShortBuffer().put(samples, 0, count)
                        check(connection.queueSize() < SAMPLE_RATE * 3L * 3)
                        send(JSONObject().put("type", "input_audio_buffer.append")
                            .put("audio", Base64.encodeToString(data.array(), Base64.NO_WRAP)))
                        audioAppended = true
                    }
                }
                turns.head?.let { reply ->
                    reply.audio.firstOrNull()?.let { packet ->
                        if (sink.playState != AudioTrack.PLAYSTATE_PLAYING) sink.play()
                        val bytes = sink.write(packet, reply.offset, packet.size - reply.offset, AudioTrack.WRITE_NON_BLOCKING)
                        check(bytes >= 0)
                        reply.offset += bytes
                        reply.written += bytes / 2
                        reply.buffered -= bytes
                        if (reply.offset == packet.size) {
                            reply.audio.removeFirst()
                            reply.offset = 0
                        }
                    }
                }
                retireDrainedReply()
                worker.postDelayed(this, 15)
            } catch (_: Exception) {
                finish("语音传输或录音写入失败，已保留可用内容。")
            }
        }
    }

    private fun retireDrainedReply() {
        val reply = turns.head ?: return
        val played = track?.playbackHeadPosition?.toUInt()?.toLong() ?: 0
        if (reply.drained(played, SystemClock.elapsedRealtime())) endReply(reply, interrupted = false)
    }

    private fun endReply(reply: VoiceReply, interrupted: Boolean) {
        track?.apply {
            if (playState == AudioTrack.PLAYSTATE_PLAYING) pause()
            flush()
        }
        turns.remove(reply)
        save("伴侣", reply.text, interrupted)
        refreshReply()
    }

    private fun refreshReply(idle: String = "你可以问我") {
        val replying = turns.active
        mutableState.value = mutableState.value.copy(
            speaking = replying, draft = turns.head?.text.orEmpty(),
            status = if (replying) "说话或点击打断" else idle,
            phase = if (replying) CallPhase.ANSWERING else CallPhase.LISTENING,
        )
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
        reconnecting = false
        worker.removeCallbacksAndMessages(null)
        socket?.close(1000, null)
        runCatching { mic?.stop() }
        runCatching { mic?.release() }
        runCatching { echo?.release() }
        val replySaved = runCatching {
            while (true) {
                val reply = turns.head ?: break
                endReply(reply, interrupted = false)
            }
        }.isSuccess
        val audioSaved = runCatching { archivedPcm?.finish() }.isSuccess
        runCatching { track?.release() }
        runCatching {
            if (changedDevice && previousAudioDevice?.let(audioManager::setCommunicationDevice) != true) {
                audioManager.clearCommunicationDevice()
            }
        }
        previousAudioMode?.let { mode -> runCatching { audioManager.mode = mode } }
        val finalReason = if (replySaved && audioSaved) reason else "会话保存不完整，请检查设备存储。"
        runCatching { archive?.state(id, if (finalReason == null) "complete" else "interrupted", finalReason) }
        mutableState.value = mutableState.value.copy(
            status = finalReason ?: "当前通话已结束", live = false, speaking = false,
            ended = true, phase = CallPhase.ENDED, inputLevel = 0f,
        )
        thread.quitSafely()
    }

    companion object {
        private const val OUTPUT_RATE = 24_000
        private const val CANCEL_CONFIRMATION_MS = 1_500L
        private const val MAX_RECONNECT = 2
        private const val RECONNECT_DELAY_MS = 900L
    }
}
