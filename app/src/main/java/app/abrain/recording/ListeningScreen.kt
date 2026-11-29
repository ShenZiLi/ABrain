package app.abrain.recording

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal fun subtitleClock(ms: Long): String {
    val total = ms.coerceAtLeast(0) / 1000
    return if (total >= 3600) "%d:%02d:%02d".format(total / 3600, total / 60 % 60, total % 60)
    else "%02d:%02d".format(total / 60, total % 60)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ListeningScreen(
    state: ListeningState,
    onCollapse: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onFinish: () -> Unit,
    onRetry: () -> Unit,
    onConfigure: () -> Unit,
    onViewOriginal: (String) -> Unit,
) {
    var confirmEnd by remember { mutableStateOf(false) }
    var reviewing by remember { mutableStateOf(false) }
    var summary by remember(state.savedId) { mutableStateOf<app.abrain.archive.ListeningSummary?>(null) }
    val context = androidx.compose.ui.platform.LocalContext.current
    LaunchedEffect(state.savedId) {
        state.savedId?.let { id ->
            val archive = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                app.abrain.archive.ArchiveRepository.get(context)
            }
            archive.observeSummary(id).collect { summary = it }
        }
    }
    val list = rememberLazyListState()
    val saved = state.phase == ListeningPhase.SAVED
    val paused = state.phase == ListeningPhase.PAUSED
    val waiting = state.phase == ListeningPhase.PREPARING || state.phase == ListeningPhase.ENDING
    val blue = Color(0xFF0000FF)
    val ink = Color(0xFF252525)
    val gray = Color(0xFF999999)
    val title = remember(state.id, state.savedId) {
        "录音纪要" + SimpleDateFormat("MM/dd HH:mm", Locale.ROOT).format(Date(state.startedAt.takeIf { it > 0 } ?: System.currentTimeMillis()))
    }
    var follow by remember { mutableStateOf(true) }
    val dragged by list.interactionSource.collectIsDraggedAsState()
    LaunchedEffect(dragged) { if (dragged) follow = false }
    LaunchedEffect(state.lines.size, state.draft, follow) {
        if (follow) {
            withFrameNanos { }
            if (list.layoutInfo.totalItemsCount > 0) list.scrollToItem(list.layoutInfo.totalItemsCount - 1)
        }
    }
    fun back() { if (saved || state.id == null) onCollapse() else confirmEnd = true }
    BackHandler { back() }
    MaterialTheme(colorScheme = lightColorScheme(primary = blue, background = Color.White,
        surface = Color.White, onSurface = ink, onBackground = ink)) {
        Column(Modifier.fillMaxSize().background(Color.White).windowInsetsPadding(WindowInsets.safeDrawing)) {
            Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { back() }) {
                    Canvas(Modifier.size(24.dp)) {
                        drawLine(ink, Offset(size.width * .65f, size.height * .15f), Offset(size.width * .30f, size.height * .5f), 2.dp.toPx(), StrokeCap.Round)
                        drawLine(ink, Offset(size.width * .30f, size.height * .5f), Offset(size.width * .65f, size.height * .85f), 2.dp.toPx(), StrokeCap.Round)
                    }
                }
                Text(title, Modifier.weight(1f), fontSize = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            }
            state.subtitleNotice?.let { notice ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(notice, Modifier.weight(1f), fontSize = 12.sp, color = gray)
                    if (!saved) TextButton(onClick = onRetry, enabled = !waiting && !state.settling && !paused) { Text("重试") }
                }
            }
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = list,
                contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(32.dp)) {
                if (state.lines.isEmpty() && state.draft.isBlank()) item {
                    Text(if (paused) "录音已暂停" else "正在倾听，识别文字将显示在这里", color = gray, fontSize = 16.sp)
                }
                items(state.lines, key = { it.itemKey }) { line ->
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        SpeakerMeta(when (line.status) { "gap" -> "字幕缺失"; "partial" -> "发言人识别未完成"; else -> "发言人" },
                            line.offsetMs, if (line.status == "final") Color(0xFFFF663F) else gray)
                        Text(line.text, fontSize = 16.sp, lineHeight = 28.sp, color = if (line.status == "final") ink else gray)
                    }
                }
                if (state.draft.isNotBlank()) item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        SpeakerMeta("发言人识别中", state.draftOffsetMs, gray)
                        Text(state.draft, fontSize = 16.sp, lineHeight = 28.sp, color = gray)
                    }
                }
            }
            if (!follow) TextButton(onClick = { follow = true }, modifier = Modifier.align(Alignment.End)) { Text("回到最新") }
            if (saved) {
                Text(when (summary?.status) {
                    "complete" -> "录音、原文和摘要已保存"
                    "failed" -> "录音和原文已保存，摘要失败，可在查看中重试"
                    else -> "录音和原文已保存，正在生成摘要"
                }, Modifier.padding(horizontal = 20.dp), fontSize = 12.sp, color = gray)
            }
            Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 20.dp)
                .shadow(12.dp, RoundedCornerShape(18.dp), ambientColor = Color(0x18000000), spotColor = Color(0x18000000))
                .background(Color.White, RoundedCornerShape(18.dp)).padding(horizontal = 16.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                RecordingWave(if (paused || saved) 0f else state.amplitude, gray)
                Text(when { saved -> "已保存"; paused -> "暂停中"; waiting || state.settling -> "收尾中"; else -> subtitleClock(state.seconds * 1000) },
                    Modifier.weight(1f), fontSize = 16.sp, color = gray, maxLines = 1)
                if (saved) {
                    Button(onClick = { reviewing = true }, shape = RoundedCornerShape(50),
                        colors = ButtonDefaults.buttonColors(containerColor = blue), contentPadding = PaddingValues(horizontal = 14.dp)) { Text("查看") }
                    TextButton(onClick = onCollapse) { Text("完成", color = ink) }
                } else {
                    Button(onClick = if (paused) onResume else onPause, enabled = !waiting && !state.settling && state.id != null,
                        shape = RoundedCornerShape(50), modifier = Modifier.height(38.dp),
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = if (paused) blue else Color(0xFFF1F2FF),
                            contentColor = if (paused) Color.White else blue)) {
                        if (paused) Text("继续", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        else Canvas(Modifier.size(18.dp)) {
                            drawLine(blue, Offset(size.width * .30f, size.height * .2f), Offset(size.width * .30f, size.height * .8f), 4.dp.toPx(), StrokeCap.Round)
                            drawLine(blue, Offset(size.width * .70f, size.height * .2f), Offset(size.width * .70f, size.height * .8f), 4.dp.toPx(), StrokeCap.Round)
                        }
                    }
                    Button(onClick = { confirmEnd = true }, enabled = !waiting && state.id != null,
                        shape = RoundedCornerShape(50), modifier = Modifier.height(38.dp),
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFF7F7F7), contentColor = ink)) {
                        Text("结束", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
        if (confirmEnd) ModalBottomSheet(onDismissRequest = { confirmEnd = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = Color.White, scrimColor = Color.Black.copy(alpha = .60f),
            shape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp), dragHandle = null) {
            Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
                Text("确认结束录音", color = ink, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                Text(if (paused) "录音已暂停，结束录音后将开始总结" else "正在录音，结束录音后将开始总结",
                    color = gray, fontSize = 16.sp)
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(onClick = { confirmEnd = false }, modifier = Modifier.weight(1f).height(50.dp),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFF7F7F7), contentColor = ink)) { Text("继续录音", fontSize = 16.sp) }
                    Button(onClick = { confirmEnd = false; onFinish() }, modifier = Modifier.weight(1f).height(50.dp),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFE5EBFF), contentColor = blue)) { Text("结束", fontSize = 16.sp) }
                }
            }
        }
        if (reviewing && state.savedId != null) {
            TranscriptReview(state.savedId, onClose = { reviewing = false })
        }
    }
}

@Composable
private fun SpeakerMeta(label: String, offsetMs: Long, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Canvas(Modifier.size(18.dp)) {
            val unit = size.width / 18
            drawCircle(color, 2.2f * unit, Offset(7 * unit, 6 * unit), style = Stroke(1.4f * unit))
            drawArc(color, 210f, 120f, false, Offset(1 * unit, 12 * unit), androidx.compose.ui.geometry.Size(12 * unit, 7 * unit), style = Stroke(1.4f * unit))
            drawArc(color, -55f, 110f, false, Offset(9 * unit, 2 * unit), androidx.compose.ui.geometry.Size(5 * unit, 8 * unit), style = Stroke(1.3f * unit))
            drawArc(color, -55f, 110f, false, Offset(9 * unit, 0f), androidx.compose.ui.geometry.Size(8 * unit, 12 * unit), style = Stroke(1.3f * unit))
        }
        Text(label, fontSize = 12.sp, color = Color(0xFF999999))
        Text(subtitleClock(offsetMs), fontSize = 12.sp, color = Color(0xFF999999))
    }
}

@Composable
private fun RecordingWave(amplitude: Float, color: Color) {
    Canvas(Modifier.width(46.dp).height(18.dp)) {
        for (i in 0..12) {
            val x = size.width * i / 13
            val factor = .3f + ((i * 7) % 11) / 11f * .7f
            val half = (size.height * amplitude.coerceIn(0f, 1f) * factor / 2).coerceAtLeast(1.dp.toPx())
            drawLine(color, Offset(x, size.height / 2 - half), Offset(x, size.height / 2 + half), 1.8.dp.toPx(), StrokeCap.Round)
        }
    }
}
