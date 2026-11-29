package app.abrain.recording

import android.annotation.SuppressLint
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioRecordingConfiguration
import android.media.MediaRecorder
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import app.abrain.archive.ArchiveRepository
import app.abrain.archive.Segment
import app.abrain.archive.ListeningLine
import app.abrain.voice.BailianSettingsStore
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal enum class ListeningPhase { IDLE, PREPARING, RECORDING, PAUSED, ENDING, SAVED }

internal data class ListeningState(
    val id: String? = null,
    val phase: ListeningPhase = ListeningPhase.IDLE,
    val seconds: Long = 0,
    val error: String? = null,
    val savedId: String? = null,
    val lines: List<ListeningLine> = emptyList(),
    val draft: String = "",
    val subtitleNotice: String? = null,
    val settling: Boolean = false,
    val amplitude: Float = 0f,
    val tasks: List<app.abrain.archive.RecognitionTask> = emptyList(),
    val startedAt: Long = 0,
    val draftOffsetMs: Long = 0,
)

class RecordingService : Service() {
    private val thread = HandlerThread("ABrain audio")
    private lateinit var worker: Handler
    private lateinit var notifications: RecordingNotification
    private var archive: ArchiveRepository? = null
    private var session: RecordingSession? = null
    private var microphone: AudioRecord? = null
    private var callback: AudioManager.AudioRecordingCallback? = null
    private var shutdownMessage: String? = null
    private var ownsSession = false
    private var recognition: ListeningRecognition? = null
    private var finishRequested = false
    private var draining = false
    private var drainingClient: ListeningRecognition? = null
    private val settledCallbacks = mutableListOf<() -> Unit>()
    private var origin = 0L
    private val samples = ShortArray(SAMPLE_RATE / 10)
    private val wakeLock by lazy {
        getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ABrain:Recording")
            .apply { setReferenceCounted(false) }
    }

    override fun onCreate() {
        super.onCreate()
        thread.start()
        worker = Handler(thread.looper)
        notifications = RecordingNotification(this)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val id = intent?.getStringExtra(SESSION_ID)
        when (intent?.action) {
            RETRY_SUBTITLES -> worker.post {
                if (mutableState.value.phase == ListeningPhase.RECORDING && !draining) {
                    settleRecognition { startRecognition() }
                }
            }
            START -> if (mutableState.value.id == null) {
                val newId = UUID.randomUUID().toString()
                ownsSession = true
                mutableState.value = ListeningState(newId, ListeningPhase.PREPARING, startedAt = System.currentTimeMillis())
                try {
                    startForeground(
                        RecordingNotification.ID, notifications.build(newId, "正在准备录音"),
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE,
                    )
                    worker.post { begin(newId) }
                } catch (_: SecurityException) {
                    shutdownMessage = "麦克风权限不可用，请在 App 中重新开启。"
                    stopSelf()
                }
            }
            PAUSE, RESUME, FINISH -> {
                if (id != null && mutableState.value.id == id) {
                    worker.post {
                        if (mutableState.value.id != id || session == null) return@post
                        when (intent.action) {
                            PAUSE -> pause(id)
                            RESUME -> if (mutableState.value.phase == ListeningPhase.PAUSED && !mutableState.value.settling) capture(id)
                            FINISH -> complete(id)
                        }
                    }
                } else if (mutableState.value.id == null) {
                    stopSelf()
                }
            }
            else -> stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun begin(id: String) {
        try {
            val data = ArchiveRepository.get(this)
            data.start(id)
            archive = data
            origin = SystemClock.elapsedRealtime()
            session = RecordingSession { chunk ->
                data.seal(Segment(id, chunk.sequence, chunk.startMs, chunk.frames), chunk.bytes)
            }
            capture(id)
        } catch (_: Exception) {
            complete(id, "无法打开录音档案，请检查设备存储。", saveTail = false)
        }
    }

    @SuppressLint("MissingPermission", "WakelockTimeout")
    private fun capture(id: String) {
        try {
            val buffer = AudioRecord.getMinBufferSize(
                SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
            )
            if (buffer <= 0) throw IOException("Unsupported capture format")
            val recorder = AudioRecord(
                MediaRecorder.AudioSource.MIC, SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT, maxOf(buffer * 2, SAMPLE_RATE * 2),
            )
            microphone = recorder
            check(recorder.state == AudioRecord.STATE_INITIALIZED)
            val listener = object : AudioManager.AudioRecordingCallback() {
                override fun onRecordingConfigChanged(configs: List<AudioRecordingConfiguration>) {
                    if (microphone === recorder && configs.any { it.isClientSilenced }) {
                        complete(id, "系统暂时占用了麦克风，录音已中断。", saveTail = false)
                    }
                }
            }
            callback = listener
            recorder.registerAudioRecordingCallback({ worker.post(it) }, listener)
            wakeLock.acquire()
            recorder.startRecording()
            check(recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING)
            session?.resume(SystemClock.elapsedRealtime() - origin)
            archive?.state(id, "recording")
            update(id, ListeningPhase.RECORDING, "正在静默倾听")
            startRecognition()
            worker.post(read)
        } catch (_: Exception) {
            complete(id, "无法使用麦克风或更新录音档案。", saveTail = false)
        }
    }

    private val read = object : Runnable {
        override fun run() {
            val recorder = microphone ?: return
            val id = mutableState.value.id ?: return
            val frames = try {
                recorder.read(samples, 0, samples.size, AudioRecord.READ_NON_BLOCKING)
            } catch (_: Exception) {
                AudioRecord.ERROR_INVALID_OPERATION
            }
            if (frames < 0) {
                complete(id, "麦克风采集中断，已保存可用片段。")
                return
            }
            try {
                val offsetMs = session?.nextSampleMs ?: (SystemClock.elapsedRealtime() - origin)
                session?.append(samples, frames)
                if (frames > 0) {
                    var peak = 0
                    for (index in 0 until frames) peak = maxOf(peak, kotlin.math.abs(samples[index].toInt()))
                    mutableState.value = mutableState.value.copy(amplitude = peak / 32768f)
                }
                recognition?.offer(samples, frames, offsetMs)
                if (seconds() != mutableState.value.seconds) {
                    mutableState.value = mutableState.value.copy(seconds = seconds())
                }
            } catch (_: Exception) {
                complete(id, "录音写入失败，请检查剩余空间。", saveTail = false)
                return
            }
            worker.postDelayed(this, 20)
        }
    }

    private fun pause(id: String) {
        if (microphone == null) return
        releaseMicrophone()
        settleRecognition {}
        try {
            session?.pause()
            archive?.state(id, "paused")
            update(id, ListeningPhase.PAUSED, "静默倾听已暂停")
        } catch (_: Exception) {
            complete(id, "录音写入失败，请检查剩余空间。", saveTail = false)
        }
    }

    private fun startRecognition() {
        val state = mutableState.value
        val id = state.id ?: return
        if (state.phase != ListeningPhase.RECORDING || recognition != null) return
        try {
            recognition = ListeningRecognition(id, BailianSettingsStore(this).load(), worker,
                onLine = { line ->
                    if (mutableState.value.id != id) return@ListeningRecognition
                    try {
                        archive?.save(line)
                        val previous = mutableState.value
                        mutableState.value = previous.copy(lines = (previous.lines.filterNot { it.itemKey == line.itemKey } + line)
                            .sortedWith(compareBy({ it.offsetMs }, { it.itemKey })))
                    } catch (_: Exception) {
                        mutableState.value = mutableState.value.copy(subtitleNotice = "字幕保存失败，请检查设备存储。")
                    }
                },
                onDraft = { if (mutableState.value.id == id) mutableState.value = mutableState.value.copy(draft = it) },
                onStatus = { if (mutableState.value.id == id) mutableState.value = mutableState.value.copy(subtitleNotice = it) },
                options = BailianSettingsStore(this).loadRecognition(),
                recentContext = state.lines.filter { it.status == "final" }.takeLast(5).map { it.text },
                onTask = { task ->
                    if (mutableState.value.id == id) {
                        try {
                            archive?.save(task)
                            val previous = mutableState.value
                            mutableState.value = previous.copy(tasks = previous.tasks.filterNot { it.taskId == task.taskId } + task)
                        } catch (_: Exception) {
                            mutableState.value = mutableState.value.copy(subtitleNotice = "识别用量保存失败，请检查设备存储。")
                        }
                    }
                })
        } catch (_: Exception) {
            mutableState.value = state.copy(subtitleNotice = "无法读取百炼配置，录音继续。")
        }
    }

    private fun settleRecognition(done: () -> Unit) {
        settledCallbacks += done
        if (draining) return
        val current = recognition
        recognition = null
        fun settled() {
            draining = false
            drainingClient = null
            mutableState.value = mutableState.value.copy(settling = false)
            val callbacks = settledCallbacks.toList()
            settledCallbacks.clear()
            callbacks.forEach { it() }
        }
        if (current == null) { settled(); return }
        draining = true
        drainingClient = current
        mutableState.value = mutableState.value.copy(settling = true)
        current.finish { settled() }
    }

    private fun complete(id: String, reason: String? = null, saveTail: Boolean = true) {
        if (finishRequested) return
        finishRequested = true
        releaseMicrophone()
        mutableState.value = mutableState.value.copy(phase = ListeningPhase.ENDING, seconds = seconds())
        var error = reason
        try {
            session?.finish(saveTail)
        } catch (_: Exception) {
            error = "录音保存不完整，请检查剩余空间。"
        }
        session = null
        settleRecognition {
            try {
                if (mutableState.value.lines.isEmpty()) {
                    val line = ListeningLine(id, "no-subtitle", 0, "本次暂无字幕，录音已保存。", "gap")
                    archive?.save(line)
                    mutableState.value = mutableState.value.copy(lines = listOf(line))
                }
                archive?.state(id, if (error == null) "complete" else "interrupted", error)
            } catch (_: Exception) {
                error = "暂时无法更新档案，已封存片段将在重新打开时恢复。"
            }
            archive = null
            mutableState.value = mutableState.value.copy(
                id = null, savedId = id, phase = ListeningPhase.SAVED, error = error, settling = false,
            )
            ListeningSummaryJobs.request(applicationContext, id)
            Handler(mainLooper).post {
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
    }

    private fun releaseMicrophone() {
        worker.removeCallbacks(read)
        val recorder = microphone ?: return
        microphone = null
        callback?.let { runCatching { recorder.unregisterAudioRecordingCallback(it) } }
        callback = null
        runCatching { recorder.stop() }
        runCatching { recorder.release() }
        if (wakeLock.isHeld) wakeLock.release()
    }

    private fun seconds() = (session?.framesCaptured ?: 0) / SAMPLE_RATE

    private fun update(id: String, phase: ListeningPhase, label: String) {
        val seconds = seconds()
        mutableState.value = mutableState.value.copy(id = id, phase = phase, seconds = seconds)
        notifications.show(id, label, seconds, phase == ListeningPhase.PAUSED)
    }

    override fun onDestroy() {
        val id = if (ownsSession) mutableState.value.id else null
        worker.post {
            recognition?.cancel()
            drainingClient?.cancel()
            recognition = null
            if (id != null && mutableState.value.phase != ListeningPhase.SAVED) {
                releaseMicrophone()
                val saved = runCatching { session?.finish() }.isSuccess
                val reason = if (saved) "录音服务已停止。" else "录音保存不完整，请检查剩余空间。"
                val draft = mutableState.value.draft
                if (draft.isNotBlank()) runCatching {
                    archive?.save(ListeningLine(id, "interrupted-draft", SystemClock.elapsedRealtime() - origin, draft, "partial"))
                }
                runCatching { archive?.state(id, "interrupted", reason) }
                Handler(mainLooper).post { mutableState.value = ListeningState(error = reason) }
            }
            releaseMicrophone()
            thread.quitSafely()
        }
        super.onDestroy()
    }

    companion object {
        internal const val START = "app.abrain.START"
        internal const val PAUSE = "app.abrain.PAUSE"
        internal const val RESUME = "app.abrain.RESUME"
        internal const val FINISH = "app.abrain.FINISH"
        internal const val RETRY_SUBTITLES = "app.abrain.RETRY_SUBTITLES"
        internal const val SESSION_ID = "session"
        private val mutableState = MutableStateFlow(ListeningState())
        internal val state = mutableState.asStateFlow()
    }
}
