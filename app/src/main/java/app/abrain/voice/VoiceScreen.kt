package app.abrain.voice

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.abrain.ui.GlassBackdrop
import app.abrain.ui.GlassDialog
import app.abrain.ui.GlassPanel
import app.abrain.ui.ListeningOrb
import app.abrain.ui.Mark
import app.abrain.ui.StatusChip
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val suggestions = listOf("你好，我的朋友", "再说一遍", "我想挂断了")

@Composable
internal fun VoiceScreen(
    call: BailianCall?,
    permissionError: Boolean,
    onRetry: () -> Unit,
    onClose: () -> Unit,
) {
    val state = call?.state?.collectAsState()?.value
    var subtitles by rememberSaveable { mutableStateOf(true) }
    var confirmHangup by rememberSaveable { mutableStateOf(false) }
    var exitArmed by remember { mutableStateOf(false) }
    var localHint by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(exitArmed) {
        if (exitArmed) {
            delay(2_000)
            exitArmed = false
        }
    }
    BackHandler {
        when {
            confirmHangup -> confirmHangup = false
            exitArmed -> onClose()
            else -> exitArmed = true
        }
    }
    if (confirmHangup) {
        GlassDialog("结束实时通话", Mark.WAVE, { confirmHangup = false }) {
            Text("是否挂断当前通话?", style = MaterialTheme.typography.bodyLarge)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { confirmHangup = false }, modifier = Modifier.weight(1f)) { Text("取消") }
                Button(onClick = { confirmHangup = false; onClose() }, modifier = Modifier.weight(1f)) { Text("确认挂断") }
            }
        }
    }
    GlassBackdrop {
        BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            val compact = maxHeight < 520.dp
            Column(Modifier.widthIn(max = 600.dp).fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
                Row(
                    Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("实时通话", Modifier.weight(1f).semantics { heading() },
                        style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                    TextButton(onClick = { subtitles = !subtitles }) {
                        Text(if (subtitles) "隐藏字幕" else "显示字幕")
                    }
                }
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 8.dp),
                ) {
                    val active = state?.live == true && !state.ended
                    val listening = active && state.phase == CallPhase.LISTENING && !state.muted
                    ListeningOrb(state?.speaking == true || listening, if (compact) 84.dp else 132.dp)
                    val status = when {
                        permissionError -> "请开启麦克风权限后开始对话。"
                        state == null -> "连接中..."
                        exitArmed -> "再按一次退出"
                        state.muted -> "麦克风已静音"
                        else -> state.status
                    }
                    Text(status, Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
                    state?.phase?.let { phase ->
                        StatusChip(when (phase) {
                            CallPhase.CONNECTING -> "连接中"
                            CallPhase.LISTENING -> "正在听"
                            CallPhase.ANSWERING -> "回答中"
                            CallPhase.RECONNECTING -> "重新连接中"
                            CallPhase.ENDED -> "已结束"
                        })
                    }
                    localHint?.let { hint ->
                        Text("本地提示：$hint（未发送）", style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
                    }
                }
                if (state?.live == true && !state.ended && !state.speaking && !state.muted) {
                    LazyRow(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        contentPadding = PaddingValues(horizontal = 4.dp),
                    ) {
                        item { Text("你可以问我", Modifier.padding(end = 4.dp),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        items(suggestions) { suggestion ->
                            TextButton(
                                onClick = { localHint = suggestion },
                                modifier = Modifier.background(MaterialTheme.colorScheme.surfaceContainer,
                                    RoundedCornerShape(50)),
                            ) { Text(suggestion, style = MaterialTheme.typography.labelMedium) }
                        }
                    }
                }
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    if (subtitles && state != null) CallTranscript(state)
                }
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    GlassPanel(Modifier.fillMaxWidth()) {
                        Row(
                            Modifier.fillMaxWidth().padding(vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                        ) {
                            if (permissionError || state?.ended == true) {
                                OutlinedButton(onClick = onRetry, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                                    Text(if (permissionError) "重新授权" else "重新连接")
                                }
                                Button(onClick = onClose, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) { Text("返回") }
                            } else {
                                val muted = state?.muted == true
                                CallControl(
                                    if (muted) CallIcon.MIC_OFF else CallIcon.MIC,
                                    if (muted) "取消静音" else "静音",
                                    enabled = state?.live == true, onClick = { call?.toggleMute() },
                                )
                                CallControl(CallIcon.INTERRUPT, "打断", enabled = state?.speaking == true) { call?.interrupt() }
                                CallControl(CallIcon.HANG_UP, "挂断") { confirmHangup = true }
                            }
                        }
                    }
                }
            }
        }
    }
}

private enum class CallIcon { MIC, MIC_OFF, INTERRUPT, HANG_UP }

@Composable
private fun CallControl(icon: CallIcon, label: String, enabled: Boolean = true, onClick: () -> Unit) {
    val palette = MaterialTheme.colorScheme
    val hangUp = icon == CallIcon.HANG_UP
    val muted = icon == CallIcon.MIC_OFF
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        FilledIconButton(
            onClick = onClick,
            enabled = enabled,
            modifier = Modifier.size(if (hangUp) 60.dp else 56.dp).semantics { contentDescription = label },
            colors = IconButtonDefaults.filledIconButtonColors(
                containerColor = when {
                    hangUp -> palette.error
                    muted -> palette.primary
                    else -> palette.surfaceContainer
                },
                contentColor = when {
                    hangUp -> palette.onError
                    muted -> palette.onPrimary
                    else -> palette.primary
                },
            ),
        ) {
            val ink = LocalContentColor.current
            Canvas(Modifier.size(26.dp)) {
                val unit = size.width / 24f
                fun point(x: Float, y: Float) = Offset(x * unit, y * unit)
                fun line(x1: Float, y1: Float, x2: Float, y2: Float) =
                    drawLine(ink, point(x1, y1), point(x2, y2), 1.8f * unit, StrokeCap.Round)
                when (icon) {
                    CallIcon.MIC, CallIcon.MIC_OFF -> {
                        drawRoundRect(ink, point(9f, 3f), Size(6 * unit, 12 * unit), CornerRadius(3 * unit))
                        drawArc(ink, 0f, 180f, false, point(5.5f, 5.5f), Size(13 * unit, 13 * unit),
                            style = Stroke(1.8f * unit, cap = StrokeCap.Round))
                        line(12f, 18.5f, 12f, 22f)
                        if (muted) line(4f, 4f, 20f, 20f)
                    }
                    CallIcon.INTERRUPT -> drawRoundRect(ink, point(6f, 6f), Size(12 * unit, 12 * unit), CornerRadius(2 * unit))
                    CallIcon.HANG_UP -> drawPath(Path().apply {
                        moveTo(3 * unit, 14 * unit)
                        cubicTo(3 * unit, 7 * unit, 21 * unit, 7 * unit, 21 * unit, 14 * unit)
                        lineTo(21 * unit, 16.5f * unit)
                        quadraticTo(21 * unit, 17.5f * unit, 19.5f * unit, 17.5f * unit)
                        lineTo(16 * unit, 16.5f * unit)
                        lineTo(16 * unit, 13 * unit)
                        quadraticTo(12 * unit, 11.5f * unit, 8 * unit, 13 * unit)
                        lineTo(8 * unit, 16.5f * unit)
                        lineTo(4.5f * unit, 17.5f * unit)
                        quadraticTo(3 * unit, 17.5f * unit, 3 * unit, 16.5f * unit)
                        close()
                    }, ink)
                }
            }
        }
        Text(label, style = MaterialTheme.typography.labelSmall, color = palette.onSurfaceVariant)
    }
}

@Composable
private fun CallTranscript(state: CallState) {
    val list = rememberLazyListState()
    val coroutineScope = rememberCoroutineScope()
    var follow by remember { mutableStateOf(true) }
    val visibleDraft = state.draft.isNotBlank()
    LaunchedEffect(list) {
        snapshotFlow { list.isScrollInProgress }.collect { scrolling ->
            if (!scrolling) follow = !list.canScrollForward
        }
    }
    LaunchedEffect(state.lines.lastOrNull()?.ordinal, state.draft) {
        val count = state.lines.size + if (visibleDraft) 1 else 0
        if (count > 0 && follow && !list.isScrollInProgress) list.scrollToItem(count - 1, Int.MAX_VALUE / 2)
    }
    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(20.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            items(state.lines, key = { it.ordinal }) { line ->
                CallLine(line.text, line.speaker == "你", line.interrupted)
            }
            if (visibleDraft) item(key = "draft") { CallLine(state.draft, false, false) }
        }
        if (!follow && state.lines.isNotEmpty()) {
            TextButton(
                onClick = {
                    follow = true
                    coroutineScope.launch {
                        list.scrollToItem(state.lines.size - 1 + if (visibleDraft) 1 else 0, Int.MAX_VALUE / 2)
                    }
                },
                modifier = Modifier.align(Alignment.BottomCenter)
                    .background(MaterialTheme.colorScheme.surfaceContainer, RoundedCornerShape(50)),
            ) { Text("回到最新") }
        }
    }
}

@Composable
private fun CallLine(text: String, user: Boolean, interrupted: Boolean) {
    val colors = MaterialTheme.colorScheme
    Box(Modifier.fillMaxWidth(), contentAlignment = if (user) Alignment.CenterEnd else Alignment.CenterStart) {
        Column(
            if (user) Modifier.fillMaxWidth(.82f)
            else Modifier.fillMaxWidth(),
            horizontalAlignment = if (user) Alignment.End else Alignment.Start,
        ) {
            if (text.isNotBlank()) Text(
                text,
                if (user) Modifier.background(colors.primaryContainer, MaterialTheme.shapes.medium).padding(12.dp)
                else Modifier,
                style = MaterialTheme.typography.bodyLarge,
                color = if (user) colors.onPrimaryContainer else colors.onSurface,
            )
            if (interrupted) Text("已打断", style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
        }
    }
}
