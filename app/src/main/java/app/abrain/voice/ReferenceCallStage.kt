package app.abrain.voice

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.abrain.R
import app.abrain.ui.TextButton
import app.abrain.ui.motionDuration

@Composable
internal fun ReferenceCallStage(
    state: CallState?, pictures: CallPictureState, subtitles: Boolean,
    notice: String?, retry: Boolean,
    onSubtitle: () -> Unit, onFlip: () -> Unit, onMute: () -> Unit,
    onShare: () -> Unit, onCamera: () -> Unit, onHangUp: () -> Unit,
    onRetry: () -> Unit, onInterrupt: () -> Unit,
    portrait: @Composable () -> Unit, transcript: @Composable () -> Unit,
) {
    val camera = pictures.source == CallPictureSource.CAMERA
    val ink = if (camera) Color.White else Color(0xFF303030)
    val hint = if (camera) Color.White else Color(0xFF7C777D)
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val compact = maxHeight < 520.dp
        val diameter = minOf(72.dp, (maxWidth - 88.dp) / 4)
        if (camera) {
            CameraViewfinder(pictures.preview, Modifier.fillMaxSize()
                .background(Color.Black).semantics { contentDescription = "全屏摄像头预览" })
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
                0f to Color.Black.copy(alpha = .16f), .6f to Color.Transparent,
                1f to Color.Black.copy(alpha = .45f))))
        } else {
            // Updated subtitle reference: warm pink above, pale blue below.
            Box(Modifier.fillMaxSize().background(Brush.linearGradient(
                listOf(Color(0xFFFFD0DD), Color(0xFFF1E2EF), Color(0xFFDCEEFF)),
                end = Offset(constraints.maxWidth * .7f, constraints.maxHeight * .85f))))
        }
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
            Row(Modifier.fillMaxWidth().padding(top = 12.dp, end = 8.dp),
                horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                if (camera) IconButton(onClick = onFlip, enabled = pictures.preview != null,
                    modifier = Modifier.size(48.dp).semantics { contentDescription = "切换镜头" }) {
                    Canvas(Modifier.size(26.dp)) {
                        val u = size.width / 24
                        drawArc(ink, 205f, 145f, false, Offset(3*u, 3*u), Size(18*u,18*u),
                            style = Stroke(2*u, cap = StrokeCap.Round))
                        drawArc(ink, 25f, 145f, false, Offset(3*u, 3*u), Size(18*u,18*u),
                            style = Stroke(2*u, cap = StrokeCap.Round))
                        drawLine(ink,Offset(21*u,11*u),Offset(17*u,9*u),2*u,StrokeCap.Round)
                        drawLine(ink,Offset(3*u,13*u),Offset(7*u,15*u),2*u,StrokeCap.Round)
                    }
                }
                IconButton(onClick = onSubtitle, modifier = Modifier.size(48.dp).semantics {
                    contentDescription = if (subtitles) "关闭字幕" else "显示字幕"
                    selected = subtitles
                }) { Text("字", color = ink, fontSize = 25.sp, fontWeight = FontWeight.Medium) }
            }
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                if (!camera) {
                    if (subtitles) transcript() else portrait()
                } else if (subtitles) {
                    companionCaption(state)?.let { text ->
                        CameraCompanionCaption(text, Modifier.align(Alignment.TopCenter))
                    }
                }
            }
            Column(Modifier.fillMaxWidth().padding(bottom = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally) {
                notice?.let { Text(it, color = hint, fontSize = 13.sp, textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 20.dp).semantics { liveRegion = LiveRegionMode.Polite }) }
                if (retry) TextButton(onClick = onRetry) { Text("重新连接 / 授权", color = ink) }
                val answering = state?.live == true && state.speaking
                Box(Modifier.size(48.dp).clickable(
                    enabled = answering, role = Role.Button,
                    onClickLabel = "打断伴侣回答", onClick = onInterrupt,
                ).semantics {
                    contentDescription = if (answering) "打断伴侣回答" else "麦克风声音指示"
                }, contentAlignment = Alignment.Center) {
                    if (answering) {
                        Box(Modifier.size(18.dp).background(Color(0xFF858585), RoundedCornerShape(4.dp)))
                    } else {
                        VoiceInputDots(if (state?.live == true && !state.muted) state.inputLevel else 0f, hint)
                    }
                }
                Spacer(Modifier.height(if (compact) 4.dp else 20.dp))
                Text(if (answering) "说话或点击打断" else "你可以开始说话",
                    color = hint, fontSize = 16.sp,
                    modifier = Modifier.clickable(enabled = answering, role = Role.Button,
                        onClickLabel = "打断伴侣回答", onClick = onInterrupt))
                Spacer(Modifier.height(if (compact) 12.dp else 26.dp))
                Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    val live = state?.live == true
                    val mic = state?.muted != true
                    ReferenceCallButton(if (mic) R.drawable.call_mic_on else R.drawable.call_mic_off,
                        if (mic) "关闭麦克风" else "开启麦克风", mic, camera, live, diameter, onMute)
                    val share = pictures.source == CallPictureSource.SCREEN
                    ReferenceCallButton(if (share) R.drawable.call_share_on else R.drawable.call_share_off,
                        if (share) "停止共享屏幕" else "共享屏幕", share, camera, live, diameter, onShare)
                    ReferenceCallButton(if (camera) R.drawable.call_camera_on else R.drawable.call_camera_off,
                        if (camera) "关闭摄像头" else "开启摄像头", camera, camera, live, diameter, onCamera)
                    ReferenceCallButton(R.drawable.call_end, "结束通话", false, camera, true, diameter, onHangUp, true)
                }
            }
        }
    }
}

@Composable
private fun CameraCompanionCaption(text: String, modifier: Modifier = Modifier) {
    val measurer = rememberTextMeasurer()
    val style = MaterialTheme.typography.bodyLarge.copy(
        color = Color.Black, fontSize = 17.sp, lineHeight = 26.sp,
    )
    BoxWithConstraints(modifier.fillMaxWidth().padding(horizontal = 19.dp, vertical = 8.dp)
        .background(Color.White.copy(alpha = .80f), RoundedCornerShape(12.dp))
        .padding(horizontal = 16.dp, vertical = 10.dp)) {
        val layout = measurer.measure(AnnotatedString(text), style,
            constraints = Constraints(maxWidth = constraints.maxWidth))
        val visible = if (layout.lineCount > 2) text.substring(layout.getLineStart(layout.lineCount - 2)) else text
        Text(visible, style = style, maxLines = 2, modifier = Modifier.fillMaxWidth())
    }
}

@Composable
private fun VoiceInputDots(level: Float, ink: Color) {
    val smoothed by animateFloatAsState(level, tween(motionDuration(90)), label = "microphone-level")
    Canvas(Modifier.size(48.dp, 24.dp)) {
        val dot = 12.dp.toPx()
        for (i in 0..2) {
            val height = dot + smoothed * (if (i == 1) 12.dp.toPx() else 8.dp.toPx())
            drawRoundRect(ink, Offset(i * 16.dp.toPx(), (size.height-height)/2),
                Size(dot,height), CornerRadius(dot/2))
        }
    }
}

@Composable
private fun ReferenceCallButton(
    resource: Int, label: String, active: Boolean, camera: Boolean, enabled: Boolean,
    diameter: androidx.compose.ui.unit.Dp, onClick: () -> Unit, end: Boolean = false,
) {
    val background = if (active) Color.White else if (camera) Color.White.copy(alpha=.12f) else Color(0xFF68616E).copy(alpha=.09f)
    IconButton(onClick = onClick, enabled = enabled,
        modifier = Modifier.size(diameter).background(background, CircleShape).semantics {
            contentDescription = label
            if (!end) selected = active
        }) {
        Image(painterResource(resource), null, Modifier.size(diameter * .43f),
            colorFilter = if (end) null else ColorFilter.tint(
                (if (camera && !active) Color.White else Color.Black).copy(alpha = if (enabled) 1f else .38f)))
    }
}
