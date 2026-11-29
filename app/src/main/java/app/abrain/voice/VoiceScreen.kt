package app.abrain.voice

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import app.abrain.ui.Button
import androidx.compose.material3.MaterialTheme
import app.abrain.ui.OutlinedButton
import androidx.compose.material3.Text
import app.abrain.ui.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.abrain.ui.GlassDialog
import app.abrain.ui.CompanionAvatar
import app.abrain.ui.Mark
import app.abrain.ui.rememberReducedMotion
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch


@Composable
internal fun VoiceScreen(
    call: BailianCall?,
    permissionError: Boolean,
    onRetry: () -> Unit,
    onClose: () -> Unit,
    pictures: CallPictureState,
    startupError: String?,
    onCamera: () -> Unit,
    onShare: () -> Unit,
    onFlipCamera: () -> Unit,
) {
    val state = call?.state?.collectAsState()?.value
    var displayMode by rememberSaveable { mutableStateOf(CallDisplayMode.Default) }
    val camera = pictures.source == CallPictureSource.CAMERA
    var cameraCaptionVisible by rememberSaveable { mutableStateOf(true) }
    LaunchedEffect(camera) {
        if (camera) cameraCaptionVisible = true
    }
    var confirmHangup by rememberSaveable { mutableStateOf(false) }
    var exitArmed by remember { mutableStateOf(false) }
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
    ReferenceCallStage(
        state = state, pictures = pictures,
        subtitles = if (camera) cameraCaptionVisible else displayMode.showsSubtitles,
        notice = when {
            exitArmed -> "再按一次退出"
            permissionError -> "请开启麦克风权限后开始对话"
            startupError != null -> startupError
            pictures.notice != null -> pictures.notice
            state?.ended == true -> state.status
            state?.live != true -> state?.status ?: "连接中…"
            state.muted -> "麦克风已静音"
            pictures.source == CallPictureSource.SCREEN -> "正在共享屏幕"
            else -> null
        },
        retry = permissionError || startupError != null || state?.ended == true,
        onSubtitle = {
            if (camera) cameraCaptionVisible = !cameraCaptionVisible
            else displayMode = displayMode.toggle()
        }, onFlip = onFlipCamera,
        onMute = { call?.toggleMute() }, onShare = onShare, onCamera = onCamera,
        onHangUp = { confirmHangup = true }, onRetry = onRetry,
        onInterrupt = { call?.interrupt() },
        portrait = { CallPortrait(state) }, transcript = { CallSubtitleStage(state) },
    )
}

@Composable
private fun CallPortrait(state: CallState?) {
    val palette = MaterialTheme.colorScheme
    val speaking = state?.speaking == true
    val active = speaking && !rememberReducedMotion()

    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val diameter = minOf(276.dp, maxWidth * 0.78f, maxHeight * 0.92f)
        Box(Modifier.size(diameter), contentAlignment = Alignment.Center) {
            val breath = if (active) {
                val transition = rememberInfiniteTransition(label = "portrait")
                transition.animateFloat(
                    initialValue = 0.86f, targetValue = 1f,
                    animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse),
                    label = "breath",
                ).value
            } else 1f
            Canvas(Modifier.fillMaxSize()) {
                drawCircle(
                    color = palette.primary.copy(alpha = if (speaking) 0.30f else 0.11f),
                    radius = size.minDimension * 0.49f * breath,
                    style = Stroke(1.5.dp.toPx()),
                )
            }
            Box(
                Modifier.size(diameter * 0.80f)
                    .clip(androidx.compose.foundation.shape.CircleShape)
                    .semantics { contentDescription = if (speaking) "伴侣头像，正在回答" else "伴侣头像" },
                contentAlignment = Alignment.Center,
            ) {
                CompanionAvatar(Modifier.fillMaxSize(), description = null, imageResource = app.abrain.R.drawable.companion_call_avatar)
            }
        }
    }
}

@Composable
private fun CallSubtitleStage(state: CallState?) {
    if (state == null || (state.lines.none { it.text.isNotBlank() } && state.draft.isBlank())) {
        Box(Modifier.fillMaxSize().padding(horizontal = 34.dp, vertical = 16.dp)) {
            Text(
                when {
                    state?.ended == true -> "本次通话暂无字幕"
                    state?.live == true -> "开口说话，字幕将在这里显示"
                    else -> "等待通话连接"
                },
                color = Color(0xFF808080), fontSize = 17.sp, lineHeight = 26.sp,
            )
        }
    } else CallTranscript(state)
}

@Composable
private fun CallTranscript(state: CallState) {
    val list = rememberLazyListState()
    val coroutineScope = rememberCoroutineScope()
    var follow by rememberSaveable { mutableStateOf(true) }
    val captions = conversationCaptions(state)
    LaunchedEffect(list) {
        snapshotFlow { list.isScrollInProgress }.collect { scrolling ->
            if (!scrolling) follow = !list.canScrollForward
        }
    }
    LaunchedEffect(captions) {
        val count = captions.size
        if (count > 0 && follow && !list.isScrollInProgress) list.scrollToItem(count - 1, Int.MAX_VALUE / 2)
    }
    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.fillMaxSize(), state = list,
            contentPadding = PaddingValues(horizontal = 34.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            items(captions, key = { it.key }) { caption ->
                CallLine(caption.text, caption.user)
            }
        }
        if (!follow && captions.isNotEmpty()) TextButton(
            onClick = {
                follow = true
                coroutineScope.launch {
                    list.scrollToItem(captions.lastIndex, Int.MAX_VALUE / 2)
                }
            },
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 8.dp)
                .background(MaterialTheme.colorScheme.surfaceContainer, RoundedCornerShape(50)),
        ) { Text("回到最新") }
    }
}

@Composable
private fun CallLine(text: String, user: Boolean) {
    Text(
        text, Modifier.fillMaxWidth(),
        style = MaterialTheme.typography.bodyLarge.copy(fontSize = 17.sp, lineHeight = 26.sp),
        color = if (user) Color(0xFF808080) else Color.Black,
    )
}
