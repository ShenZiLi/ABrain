package app.abrain

import android.Manifest
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.abrain.archive.ArchiveRepository
import app.abrain.archive.SessionSummaryRow
import app.abrain.archive.VoiceLine
import app.abrain.archive.playArchive
import app.abrain.recording.ListeningPhase
import app.abrain.recording.ListeningState
import app.abrain.recording.RecordingNotification
import app.abrain.recording.RecordingService
import app.abrain.recording.SAMPLE_RATE
import app.abrain.recording.duration
import app.abrain.voice.BailianCall
import app.abrain.voice.VoiceDialog
import app.abrain.voice.VoiceTranscript
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class Playback(val sessionId: String, val paused: Boolean = false, val positionMs: Long = 0)

class MainActivity : ComponentActivity() {
    private val scope = CoroutineScope(Dispatchers.Main.immediate + SupervisorJob())
    private val sessions = MutableStateFlow<List<SessionSummaryRow>>(emptyList())
    private val message = MutableStateFlow<String?>(null)
    private val playback = MutableStateFlow<Playback?>(null)
    private var playJob: Job? = null
    private var showVoice by mutableStateOf(false)
    private var voiceCall by mutableStateOf<BailianCall?>(null)
    private var transcript by mutableStateOf<List<VoiceLine>?>(null)
    private var voicePermissionError by mutableStateOf(false)
    private var pendingVoice: Pair<String, String>? = null
    private var openingVoice by mutableStateOf(false)
    private val voicePermissions = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val pending = pendingVoice
        pendingVoice = null
        if (granted && pending != null && showVoice) startVoice(pending.first, pending.second)
        else voicePermissionError = !granted
    }

    private val permissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (hasPermission(Manifest.permission.RECORD_AUDIO)) {
            beginRecording()
        } else {
            message.value = "请授权麦克风后再开始录音。"
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        RecordingNotification(this)
        scope.launch {
            try {
                val archive = withContext(Dispatchers.IO) { ArchiveRepository.get(this@MainActivity) }
                archive.sessions().collect { sessions.value = it }
            } catch (failure: Exception) {
                if (failure is CancellationException) throw failure
                message.value = "无法读取录音档案，请检查设备存储。"
            }
        }
        val dark = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
            Configuration.UI_MODE_NIGHT_YES
        setContent {
            MaterialTheme(colorScheme = if (dark) darkColorScheme() else lightColorScheme()) {
                val status by RecordingService.state.collectAsState()
                val archive by sessions.collectAsState()
                val currentPlayback by playback.collectAsState()
                val alert by message.collectAsState()
                ListeningScreen(status, archive, currentPlayback, alert)
                if (showVoice) {
                    VoiceDialog(
                        voiceCall,
                        status.id == null && !openingVoice,
                        voicePermissionError,
                        onStart = ::requestVoice,
                        onClose = {
                            showVoice = false
                            voiceCall?.stop()
                        },
                    )
                }
                transcript?.let { VoiceTranscript(it) { transcript = null } }
            }
        }
    }

    @Composable
    private fun ListeningScreen(
        state: ListeningState,
        archive: List<SessionSummaryRow>,
        player: Playback?,
        alert: String?,
    ) {
        Surface(Modifier.fillMaxSize()) {
            LazyColumn(
                modifier = Modifier.windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(horizontal = 24.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                item {
                    Text("静默倾听", style = MaterialTheme.typography.headlineLarge, modifier = Modifier.padding(top = 24.dp))
                }
                item {
                    val label = when (state.phase) {
                        ListeningPhase.IDLE -> "主动开始后，锁屏也可以继续讲。"
                        ListeningPhase.PREPARING -> "正在准备麦克风"
                        ListeningPhase.RECORDING -> "正在录音"
                        ListeningPhase.PAUSED -> "录音已暂停"
                        ListeningPhase.ENDING -> "正在保存录音"
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(label, style = MaterialTheme.typography.bodyLarge)
                        if (state.id != null) Text(duration(state.seconds), style = MaterialTheme.typography.headlineMedium)
                    }
                }
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        when (state.phase) {
                            ListeningPhase.IDLE -> {
                                Button(onClick = ::requestRecording) { Text("开始倾听") }
                                OutlinedButton(onClick = {
                                    voicePermissionError = false
                                    showVoice = true
                                }) { Text("实时语音") }
                            }
                            ListeningPhase.RECORDING -> Button(onClick = { send(RecordingService.PAUSE, state.id) }) { Text("暂停") }
                            ListeningPhase.PAUSED -> Button(onClick = { send(RecordingService.RESUME, state.id) }) { Text("继续") }
                            else -> Unit
                        }
                        if (state.phase == ListeningPhase.RECORDING || state.phase == ListeningPhase.PAUSED) {
                            OutlinedButton(onClick = { send(RecordingService.FINISH, state.id) }) { Text("结束") }
                        }
                    }
                }
                (alert ?: state.error)?.let { text ->
                    item { Text(text, color = MaterialTheme.colorScheme.error) }
                }
                item {
                    HorizontalDivider(Modifier.padding(vertical = 6.dp))
                    Text("录音档案", style = MaterialTheme.typography.titleLarge)
                }
                if (archive.isEmpty()) item { Text("结束录音后，可以在这里回听。") }
                items(archive, key = { it.session.id }) { row ->
                    val active = player?.takeIf { it.sessionId == row.session.id }
                    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(row.session.createdAt)),
                            style = MaterialTheme.typography.titleMedium,
                        )
                        val status = when (row.session.status) {
                            "interrupted" -> row.session.reason ?: "录音已中断"
                            "recording" -> "录音中"
                            "paused" -> "已暂停"
                            else -> "已保存"
                        }
                        val label = if (row.session.kind == "voice") "实时语音 · " else ""
                        Text("$label${duration(row.frameCount / SAMPLE_RATE)} · $status")
                        if (active != null) Text("录音时间 ${duration(active.positionMs / 1_000)}")
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            OutlinedButton(
                                enabled = state.id == null && row.frameCount > 0,
                                onClick = {
                                    if (active != null) playback.value = active.copy(paused = !active.paused)
                                    else play(row.session.id)
                                },
                            ) { Text(when (active?.paused) { true -> "继续播放"; false -> "暂停播放"; null -> "回听" }) }
                            if (active != null) {
                                OutlinedButton(onClick = ::stopPlayback) { Text("停止") }
                            } else if (row.session.kind == "voice") {
                                OutlinedButton(onClick = { showTranscript(row.session.id) }) { Text("查看对话") }
                            }
                        }
                        HorizontalDivider(Modifier.padding(top = 4.dp))
                    }
                }
            }
        }
    }

    private fun requestRecording() {
        if (openingVoice || voiceCall?.state?.value?.ended == false) return
        message.value = null
        val missing = listOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.POST_NOTIFICATIONS)
            .filterNot(::hasPermission)
        if (missing.isEmpty()) beginRecording() else permissions.launch(missing.toTypedArray())
    }

    private fun beginRecording() {
        if (openingVoice || voiceCall?.state?.value?.ended == false) return
        val manager = getSystemService(NotificationManager::class.java)
        if (!manager.areNotificationsEnabled() ||
            manager.getNotificationChannel(RecordingNotification.CHANNEL)?.importance == NotificationManager.IMPORTANCE_NONE
        ) {
            message.value = "请在系统设置开启静默倾听通知，方便在锁屏时暂停或结束。"
            return
        }
        scope.launch {
            playJob?.cancelAndJoin()
            playback.value = null
            try {
                startForegroundService(Intent(this@MainActivity, RecordingService::class.java).setAction(RecordingService.START))
            } catch (_: IllegalStateException) {
                message.value = "请在 App 打开时启动录音。"
            } catch (_: SecurityException) {
                message.value = "请授权麦克风后再开始录音。"
            }
        }
    }

    private fun hasPermission(permission: String) = checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    private fun send(action: String, id: String?) {
        if (id == null) return
        startService(Intent(this, RecordingService::class.java).setAction(action).putExtra(RecordingService.SESSION_ID, id))
    }

    private fun requestVoice(endpoint: String, token: String) {
        voicePermissionError = false
        if (hasPermission(Manifest.permission.RECORD_AUDIO)) startVoice(endpoint, token)
        else {
            pendingVoice = endpoint to token
            voicePermissions.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    private fun startVoice(endpoint: String, token: String) {
        if (openingVoice || voiceCall?.state?.value?.ended == false || RecordingService.state.value.id != null) return
        openingVoice = true
        scope.launch {
            try {
                playJob?.cancelAndJoin()
                if (showVoice && RecordingService.state.value.id == null) {
                    voiceCall = BailianCall(this@MainActivity, endpoint, token)
                }
            } finally {
                openingVoice = false
            }
        }
    }

    private fun showTranscript(id: String) {
        scope.launch {
            try {
                transcript = withContext(Dispatchers.IO) { ArchiveRepository.get(this@MainActivity).voiceLines(id) }
            } catch (failure: Exception) {
                if (failure is CancellationException) throw failure
                message.value = "暂时无法打开这段对话。"
            }
        }
    }

    private fun play(id: String) {
        val previous = playJob
        previous?.cancel()
        playJob = scope.launch {
            previous?.join()
            if (RecordingService.state.value.id != null || voiceCall?.state?.value?.ended == false) return@launch
            message.value = null
            playback.value = Playback(id)
            try {
                withContext(Dispatchers.IO) {
                    val archive = ArchiveRepository.get(this@MainActivity)
                    playArchive(
                        archive, id,
                        isPaused = { playback.value?.paused == true },
                        position = { time -> playback.update { it?.copy(positionMs = time) } },
                        onDamagedSegment = { message.value = "已跳过损坏的录音片段。" },
                    )
                }
            } catch (failure: Exception) {
                if (failure is CancellationException) throw failure
                message.value = "暂时无法播放这段录音。"
            } finally {
                playback.value = null
            }
        }
    }

    private fun stopPlayback() {
        playJob?.cancel()
        playback.value = null
    }

    override fun onStop() {
        stopPlayback()
        voiceCall?.stop()
        super.onStop()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
