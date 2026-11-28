package app.abrain

import android.Manifest
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloatAsState
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.abrain.archive.ArchiveRepository
import app.abrain.archive.SessionSummaryRow
import app.abrain.archive.VoiceLine
import app.abrain.archive.playArchive
import app.abrain.memory.MemoryScreen
import app.abrain.recording.ListeningPhase
import app.abrain.recording.ListeningState
import app.abrain.recording.RecordingNotification
import app.abrain.recording.RecordingService
import app.abrain.recording.SAMPLE_RATE
import app.abrain.recording.duration
import app.abrain.ui.ABrainTheme
import app.abrain.ui.EaseOutStrong
import app.abrain.ui.GlassBackdrop
import app.abrain.ui.GlassPanel
import app.abrain.ui.Motion
import app.abrain.ui.motionDuration
import app.abrain.ui.ListeningOrb
import app.abrain.ui.Mark
import app.abrain.ui.MarkTile
import app.abrain.ui.SegmentedChoice
import app.abrain.ui.SettingsHomeScreen
import app.abrain.ui.SettingsScreen
import app.abrain.ui.StatusChip
import app.abrain.ui.ThemeMode
import app.abrain.ui.ThemeModeStore
import app.abrain.voice.BailianCall
import app.abrain.voice.BailianSettings
import app.abrain.voice.BailianSettingsStore
import app.abrain.voice.VoiceScreen
import app.abrain.voice.VoiceTranscript
import app.abrain.voice.testBailian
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
    private var page by mutableStateOf(0)
    private var showModelSettings by mutableStateOf(false)
    private var themeMode by mutableStateOf(ThemeMode.SYSTEM)
    private val themeStore by lazy { ThemeModeStore(applicationContext) }
    private var voiceCall by mutableStateOf<BailianCall?>(null)
    private var transcript by mutableStateOf<List<VoiceLine>?>(null)
    private var voicePermissionError by mutableStateOf(false)
    private var pendingVoice: BailianSettings? = null
    private var openingVoice by mutableStateOf(false)
    private val modelStore by lazy { BailianSettingsStore(applicationContext) }
    private var modelSettings by mutableStateOf(BailianSettings())
    private var settingsBusy by mutableStateOf(true)
    private var settingsNotice by mutableStateOf<String?>(null)
    private val voicePermissions = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val pending = pendingVoice
        pendingVoice = null
        if (granted && pending != null && showVoice) startVoice(pending)
        else if (showVoice && pending != null) voicePermissionError = !granted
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
        RecordingNotification(this)
        applySystemBars(themeMode)
        themeMode = themeStore.load()
        scope.launch {
            try {
                modelSettings = withContext(Dispatchers.IO) { modelStore.load() }
            } catch (failure: Exception) {
                if (failure is CancellationException) throw failure
                settingsNotice = "无法读取模型配置，请重新保存。"
            } finally {
                settingsBusy = false
            }
        }
        scope.launch {
            try {
                val archive = withContext(Dispatchers.IO) { ArchiveRepository.get(this@MainActivity) }
                archive.sessions().collect { sessions.value = it }
            } catch (failure: Exception) {
                if (failure is CancellationException) throw failure
                message.value = "无法读取录音档案，请检查设备存储。"
            }
        }
        setContent {
            ABrainTheme(themeMode) {
                if (showVoice) {
                    VoiceScreen(voiceCall, voicePermissionError, ::retryVoice, ::closeVoice)
                } else {
                    val status by RecordingService.state.collectAsState()
                    val archive by sessions.collectAsState()
                    val currentPlayback by playback.collectAsState()
                    val alert by message.collectAsState()
                    BackHandler(enabled = page == 2) {
                        if (showModelSettings) showModelSettings = false else page = 0
                    }
                    Scaffold(
                        containerColor = MaterialTheme.colorScheme.background,
                        contentWindowInsets = WindowInsets(0, 0, 0, 0),
                        bottomBar = {
                            Surface(color = MaterialTheme.colorScheme.surface, tonalElevation = 2.dp) {
                                Box(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 20.dp, vertical = 6.dp),
                                    contentAlignment = Alignment.Center) {
                                    Box(Modifier.widthIn(max = 540.dp)) {
                                        SegmentedChoice(listOf("首页", "分身记忆", "设置"), page) { page = it }
                                    }
                                }
                            }
                        },
                    ) { insets ->
                        Box(Modifier.fillMaxSize().padding(insets).consumeWindowInsets(insets)) {
                            when (page) {
                                1 -> MemoryScreen(modelSettings, onClose = { page = 0 }, onConfigure = { page = 2 })
                                2 -> {
                                    val duration = motionDuration(Motion.EnterMs)
                                    AnimatedContent(
                                        targetState = showModelSettings,
                                        transitionSpec = {
                                            val enter = fadeIn(animationSpec = tween(duration, easing = EaseOutStrong)) +
                                                scaleIn(initialScale = 0.97f, animationSpec = tween(duration, easing = EaseOutStrong))
                                            enter togetherWith fadeOut(animationSpec = tween(duration, easing = EaseOutStrong))
                                        },
                                        label = "settings-navigation",
                                    ) { detail ->
                                        if (detail) {
                                            SettingsScreen(modelSettings, settingsNotice, settingsBusy,
                                                ::saveModelSettings) { showModelSettings = false }
                                        } else {
                                            SettingsHomeScreen(
                                                themeMode = themeMode,
                                                onThemeMode = { mode ->
                                                    themeMode = mode
                                                    themeStore.save(mode)
                                                    applySystemBars(mode)
                                                },
                                                modelConfigured = modelSettings.configured,
                                                onOpenModelSettings = { showModelSettings = true },
                                            )
                                        }
                                    }
                                }
                                else -> ListeningScreen(status, archive, currentPlayback, alert)
                            }
                        }
                    }
                    transcript?.let { VoiceTranscript(it) { transcript = null } }
                }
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
        GlassBackdrop {
            BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                val compact = maxHeight < 480.dp
                LazyColumn(
                    modifier = Modifier.widthIn(max = 576.dp).fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing),
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    item {
                        Text("ABrain", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    }
                    item { ListeningPanel(state, compact) }
                    (alert ?: state.error)?.let { text ->
                        item { Text(text, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
                    }
                    item {
                        Row(Modifier.fillMaxWidth().padding(top = 6.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                            Text("录音档案", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.SemiBold)
                            if (archive.isNotEmpty()) StatusChip("${archive.size} 段")
                        }
                    }
                    if (archive.isEmpty()) item {
                        GlassPanel(Modifier.fillMaxWidth()) {
                            Text("结束录音后，可以在这里回听。", Modifier.padding(16.dp),
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    itemsIndexed(archive, key = { _, row -> row.session.id }) { index, row ->
                        val active = player?.takeIf { it.sessionId == row.session.id }
                        // 列表错峰进入：只动 opacity/translationY，走 GPU 合成，不触发布局。
                        val appear by animateFloatAsState(
                            targetValue = 1f,
                            animationSpec = tween(
                                durationMillis = motionDuration(Motion.EnterMs),
                                delayMillis = (index.coerceAtMost(5) * Motion.StaggerMs).let {
                                    if (motionDuration(Motion.EnterMs) <= Motion.ReducedEnterMs) 0 else it
                                },
                                easing = EaseOutStrong,
                            ),
                            label = "archive-entry",
                        )
                        GlassPanel(Modifier.fillMaxWidth().graphicsLayer {
                            alpha = appear
                            translationY = (1f - appear) * 8.dp.toPx()
                        }) {
                            Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                val status = when (row.session.status) {
                                    "interrupted" -> row.session.reason ?: "录音已中断"
                                    "recording" -> "录音中"
                                    "paused" -> "已暂停"
                                    else -> "已保存"
                                }
                                val label = if (row.session.kind == "voice") "实时语音" else "静默倾听"
                                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                                    MarkTile(Mark.WAVE)
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(label, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                        Text(DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
                                            .format(Date(row.session.createdAt)), style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    StatusChip(duration(row.frameCount / SAMPLE_RATE))
                                }
                                Text(status, style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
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
                            }
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun ListeningPanel(state: ListeningState, compact: Boolean) {
        GlassPanel(Modifier.fillMaxWidth(), featured = true) {
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = if (compact) 8.dp else 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 8.dp),
            ) {
                ListeningOrb(state.phase == ListeningPhase.RECORDING, if (compact) 72.dp else 128.dp)
                Text("静默倾听", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold)
                val label = when (state.phase) {
                    ListeningPhase.IDLE -> "锁屏后也可以继续讲"
                    ListeningPhase.PREPARING -> "正在准备麦克风"
                    ListeningPhase.RECORDING -> "正在录音"
                    ListeningPhase.PAUSED -> "录音已暂停"
                    ListeningPhase.ENDING -> "正在保存录音"
                }
                Text(label, style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
                if (state.id != null) {
                    Text(duration(state.seconds), style = MaterialTheme.typography.headlineMedium.copy(fontFeatureSettings = "tnum"))
                }
                when (state.phase) {
                    ListeningPhase.IDLE -> {
                        Button(onClick = ::requestRecording, modifier = Modifier.fillMaxWidth()) { Text("开始倾听") }
                        OutlinedButton(
                            onClick = ::requestVoice,
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text("实时语音") }
                    }
                    ListeningPhase.RECORDING, ListeningPhase.PAUSED -> {
                        val paused = state.phase == ListeningPhase.PAUSED
                        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp)) {
                            Button(
                                onClick = { send(if (paused) RecordingService.RESUME else RecordingService.PAUSE, state.id) },
                                modifier = Modifier.weight(1f),
                            ) { Text(if (paused) "继续" else "暂停") }
                            OutlinedButton(onClick = { send(RecordingService.FINISH, state.id) }, modifier = Modifier.weight(1f)) {
                                Text("结束")
                            }
                        }
                    }
                    else -> Unit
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

    private fun applySystemBars(mode: ThemeMode) {
        val dark = when (mode) {
            ThemeMode.SYSTEM -> resources.configuration.uiMode and
                android.content.res.Configuration.UI_MODE_NIGHT_MASK ==
                android.content.res.Configuration.UI_MODE_NIGHT_YES
            ThemeMode.LIGHT -> false
            ThemeMode.DARK -> true
        }
        val barStyle = if (dark) SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        else SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.WHITE)
        enableEdgeToEdge(
            statusBarStyle = barStyle,
            navigationBarStyle = if (dark) SystemBarStyle.dark(android.graphics.Color.TRANSPARENT) else barStyle,
        )
    }

    private fun hasPermission(permission: String) = checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    private fun send(action: String, id: String?) {
        if (id == null) return
        startService(Intent(this, RecordingService::class.java).setAction(action).putExtra(RecordingService.SESSION_ID, id))
    }

    private fun saveModelSettings(settings: BailianSettings) {
        if (settingsBusy) return
        settingsBusy = true
        scope.launch {
            try {
                if (settings.enabled) {
                    settingsNotice = "正在测试所选模型的连接…"
                    try {
                        testBailian(settings)
                    } catch (failure: IllegalStateException) {
                        settingsNotice = failure.message ?: "百炼连接测试失败。"
                        return@launch
                    }
                }
                withContext(Dispatchers.IO) { modelStore.save(settings) }
                modelSettings = settings
                settingsNotice = if (settings.enabled) "连接测试通过，设置已保存在本机。" else "模型设置已保存在本机。"
            } catch (failure: Exception) {
                if (failure is CancellationException) throw failure
                settingsNotice = "无法保存模型设置。"
            } finally {
                settingsBusy = false
            }
        }
    }

    private fun requestVoice() {
        if (openingVoice || settingsBusy || voiceCall?.state?.value?.ended == false ||
            RecordingService.state.value.id != null) return
        if (!modelSettings.configured) {
            settingsNotice = "请选择阿里百炼，填写业务空间 ID 和 API Key 后保存。"
            page = 2
            return
        }
        voicePermissionError = false
        voiceCall = null
        showVoice = true
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        prepareVoice()
    }

    private fun retryVoice() {
        if (!showVoice || openingVoice || voiceCall?.state?.value?.ended == false) return
        if (voicePermissionError && !hasPermission(Manifest.permission.RECORD_AUDIO) &&
            !shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO)
        ) {
            startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                android.net.Uri.fromParts("package", packageName, null)))
            return
        }
        voiceCall = null
        voicePermissionError = false
        prepareVoice()
    }

    private fun prepareVoice() {
        val settings = modelSettings
        if (hasPermission(Manifest.permission.RECORD_AUDIO)) startVoice(settings)
        else {
            pendingVoice = settings
            voicePermissions.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    private fun closeVoice() {
        showVoice = false
        pendingVoice = null
        voiceCall?.stop()
        window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    private fun startVoice(settings: BailianSettings) {
        if (openingVoice || voiceCall?.state?.value?.ended == false || RecordingService.state.value.id != null) return
        openingVoice = true
        scope.launch {
            try {
                playJob?.cancelAndJoin()
                if (showVoice && RecordingService.state.value.id == null) {
                    voiceCall = BailianCall(this@MainActivity, settings)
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
        if (showVoice && pendingVoice == null && !voicePermissionError) closeVoice()
        super.onStop()
    }

    override fun onDestroy() {
        voiceCall?.stop()
        scope.cancel()
        super.onDestroy()
    }
}
