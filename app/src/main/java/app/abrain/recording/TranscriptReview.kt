package app.abrain.recording

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.abrain.archive.*
import app.abrain.ui.*
import app.abrain.voice.BailianSettingsStore
import app.abrain.voice.VoiceCallService
import kotlinx.coroutines.*

@Composable
internal fun TranscriptReview(sessionId: String, onClose: () -> Unit, onSelect: (() -> Unit)? = null) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var archive by remember(sessionId) { mutableStateOf<ArchiveRepository?>(null) }
    var lines by remember(sessionId) { mutableStateOf(emptyList<ListeningLine>()) }
    var tasks by remember(sessionId) { mutableStateOf(emptyList<RecognitionTask>()) }
    var summary by remember(sessionId) { mutableStateOf<ListeningSummary?>(null) }
    var notice by remember { mutableStateOf("") }
    var position by remember { mutableStateOf(-1L) }
    var playing by remember { mutableStateOf<Job?>(null) }
    var expanded by remember { mutableStateOf<String?>(null) }
    var hotword by remember { mutableStateOf<String?>(null) }
    var exportBody by remember { mutableStateOf("") }
    var exportKind by remember { mutableStateOf<String?>(null) }
    var importedAudio by remember { mutableStateOf<ImportedAudio?>(null) }
    var exportOriginal by remember { mutableStateOf(false) }
    var exportWav by remember { mutableStateOf(false) }
    LaunchedEffect(sessionId) {
        try {
            val repo = withContext(Dispatchers.IO) { ArchiveRepository.get(context) }
            archive = repo
            lines = withContext(Dispatchers.IO) { repo.listeningLines(sessionId) }
            tasks = withContext(Dispatchers.IO) { repo.recognitionTasks(sessionId) }
            importedAudio = withContext(Dispatchers.IO) { repo.importedAudio(sessionId) }
            repo.observeSummary(sessionId).collect { summary = it }
        } catch (_: Exception) { notice = "无法读取原文，请检查设备存储。" }
    }
    DisposableEffect(sessionId) { onDispose { playing?.cancel() } }
    BackHandler(onBack = onClose)
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("*/*")) { uri ->
        if (uri != null) scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri, "wt")!!.use { output ->
                        if (exportWav) exportRecordingWav(archive!!, sessionId, output)
                        else if (exportOriginal) archive!!.openSource(sessionId).use { it.copyTo(output) }
                        else output.write(exportBody.encodeToByteArray())
                    }
                }
                notice = "文件已导出。"
            } catch (_: Exception) { notice = "导出失败，请重试。" }
        }
    }
    fun play(start: Long, end: Long?) {
        if (RecordingService.state.value.id != null || VoiceCallService.call.value?.state?.value?.ended == false) {
            notice = "请先结束录音或通话后回听。"
            return
        }
        playing?.cancel()
        playing = scope.launch {
            try {
                val repo = archive ?: return@launch
                withContext(Dispatchers.IO) {
                    playArchive(repo, sessionId, { false }, { position = it }, { notice = "录音存在损坏片段。" }, start, end)
                }
            } catch (failure: Exception) {
                if (failure is CancellationException) throw failure
                notice = failure.message ?: "暂时无法回听。"
            } finally { position = -1 }
        }
    }
    GlassBackdrop {
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("倾听原文", Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall)
                TextButton(onClick = onClose) { Text("返回") }
            }
            if (notice.isNotBlank()) Text(notice, style = MaterialTheme.typography.bodySmall)
            Row {
                TextButton(onClick = { exportKind = "txt" }) { Text("导出") }
                TextButton(onClick = { playing?.cancel(); position = -1 }) { Text("停止回听") }
                if (onSelect != null) TextButton(onClick = onSelect) { Text("加入提炼") }
            }
            importedAudio?.let { audio ->
                TextButton(onClick = { exportWav = false; exportOriginal = true; export.launch(audio.name) }) { Text("导出原音频") }
            }
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item {
                    GlassPanel(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("摘要", style = MaterialTheme.typography.titleMedium)
                            when (summary?.status) {
                                "complete" -> Text(summary!!.markdown)
                                "running" -> Text(if (ListeningSummaryJobs.isRunning(sessionId)) "摘要生成中…" else "上次摘要生成中断，可重试。")
                                "failed" -> Text(summary!!.error)
                                else -> Text("尚未生成摘要。")
                            }
                            if (summary?.status != "running" || !ListeningSummaryJobs.isRunning(sessionId)) {
                                TextButton(onClick = { ListeningSummaryJobs.request(context, sessionId) }) { Text("生成或重试摘要") }
                            }
                        }
                    }
                }
                items(lines, key = { it.itemKey }) { line ->
                    val active = position >= line.offsetMs && (line.endMs == null || position < line.endMs)
                    GlassPanel(Modifier.fillMaxWidth(), selected = active) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(subtitleClock(line.offsetMs) + (line.endMs?.let { "–" + subtitleClock(it) } ?: ""),
                                    Modifier.weight(1f), style = MaterialTheme.typography.labelMedium)
                                TextButton(onClick = { play(line.offsetMs, line.endMs) }) { Text("回听本句") }
                            }
                            Text((if (line.status == "partial") "〔未确认〕" else if (line.status == "gap") "〔字幕缺失〕" else "") + line.text)
                            if (line.timedWords().isNotEmpty()) TextButton(onClick = {
                                expanded = if (expanded == line.itemKey) null else line.itemKey
                            }) { Text(if (expanded == line.itemKey) "收起字词时间" else "字词时间与热词") }
                            if (expanded == line.itemKey) line.timedWords().forEach { word ->
                                Row(Modifier.fillMaxWidth()
                                    .background(if (position >= word.startMs && position < word.endMs) MaterialTheme.colorScheme.primaryContainer else androidx.compose.ui.graphics.Color.Transparent),
                                    verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f).clickable(enabled = word.startMs >= 0 && word.endMs > word.startMs) { play(word.startMs, word.endMs) }) {
                                        Text(word.text + word.punctuation)
                                        Text(if (word.startMs < 0 || word.endMs < 0) "无字词时间" else
                                            "${word.startMs}–${word.endMs} ms" + if (word.fixed) " · 已稳定" else "",
                                            style = MaterialTheme.typography.labelSmall)
                                    }
                                    TextButton(onClick = { hotword = word.text }) { Text("加入热词") }
                                }
                            }
                        }
                    }
                }
                item {
                    val input = tasks.sumOf { it.inputTokens }
                    val output = tasks.sumOf { it.outputTokens }
                    Text("识别用量 · 输入 $input / 输出 $output Token", style = MaterialTheme.typography.bodySmall)
                    Text("北京区原价估算 ¥" + "%.6f".format(java.util.Locale.ROOT, (input * 6.0 + output * 4.5) / 1_000_000) +
                        "，实际以百炼账单为准。", style = MaterialTheme.typography.bodySmall)
                    if (tasks.any { !it.finished }) Text("部分任务提前中断，用量可能尚未完整返回。", style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
    if (exportKind != null) GlassDialog("导出识别结果", Mark.DOCUMENT, { exportKind = null }) {
        listOf("txt" to "文字与摘要 TXT", "srt" to "带时间字幕 SRT", "json" to "完整识别数据 JSON").forEach { (format, label) ->
            OutlinedButton(onClick = {
                try {
                    exportBody = exportTranscript(format, lines, tasks, summary)
                    exportOriginal = false
                    exportWav = false
                    exportKind = null
                    export.launch("ABrain-倾听-$sessionId.$format")
                } catch (failure: Exception) { notice = failure.message.orEmpty(); exportKind = null }
            }) { Text(label) }
        }
        OutlinedButton(onClick = {
            exportWav = true
            exportOriginal = false
            exportKind = null
            export.launch("ABrain-$sessionId.wav")
        }) { Text("导出录音 WAV（与时间戳对齐）") }
    }
    hotword?.let { initial ->
        var text by remember(initial) { mutableStateOf(initial) }
        var strong by remember(initial) { mutableStateOf(false) }
        GlassDialog("加入人名、项目名或术语", Mark.DOCUMENT, { hotword = null }) {
            GlassField(text, { text = it }, label = { Text("准确写法") }, singleLine = true)
            SegmentedChoice(listOf("普通热词", "超级热词"), if (strong) 1 else 0) { strong = it == 1 }
            Button(onClick = {
                scope.launch {
                    try {
                        withContext(Dispatchers.IO) {
                            val store = BailianSettingsStore(context)
                            val options = store.loadRecognition()
                            val updated = options.copy(terms = options.terms.filterNot { it.text == text.trim() } +
                                RecognitionTerm(text.trim(), if (strong) 50 else 3))
                            store.saveRecognition(updated)
                        }
                        notice = "已保存为本机热词，下个识别段生效。"
                        hotword = null
                    } catch (failure: Exception) { notice = failure.message.orEmpty() }
                }
            }) { Text("保存热词") }
        }
    }
}
