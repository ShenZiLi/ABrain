package app.abrain.recording

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.abrain.ui.*
import app.abrain.voice.BailianSettingsStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

@Composable
internal fun MessageSettingsScreen(onClose: () -> Unit) {
    val context = LocalContext.current
    val store = remember { BailianSettingsStore(context) }
    val scope = rememberCoroutineScope()
    var options by remember { mutableStateOf(MessageOptions()) }
    var loaded by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var silence by remember { mutableStateOf("800") }
    var noise by remember { mutableStateOf("0.0") }
    var wordEditor by remember { mutableStateOf(false) }
    var editingWord by remember { mutableStateOf<String?>(null) }
    var wordText by remember { mutableStateOf("") }
    var weight by remember { mutableStateOf(3) }
    var search by remember { mutableStateOf("") }
    var page by remember { mutableStateOf(0) }
    var languageEditor by remember { mutableStateOf(false) }
    var pendingAudio by remember { mutableStateOf<Pair<android.net.Uri, String>?>(null) }
    var audioFormat by remember { mutableStateOf("wav") }
    var importReview by remember { mutableStateOf<String?>(null) }
    val audioImport by AudioImportJobs.state.collectAsState()
    val audioPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val name = context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                if (it.moveToFirst()) it.getString(0) else null
            } ?: "音频.wav"
            audioFormat = when (val ext = name.substringAfterLast('.').lowercase()) {
                "ogg" -> "opus"; "spx" -> "speex"; "m4a" -> "aac"
                "pcm", "wav", "mp3", "opus", "speex", "aac", "amr" -> ext
                else -> "wav"
            }
            pendingAudio = uri to name
        }
    }
    LaunchedEffect(Unit) {
        try {
            options = withContext(Dispatchers.IO) { store.loadRecognition() }
            silence = options.silenceMs.toString()
            noise = options.noise.toString()
            loaded = true
        } catch (_: Exception) { notice = "无法读取识别配置，请检查本机存储。" }
    }
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            try {
                val words = withContext(Dispatchers.IO) {
                    val bytes = context.contentResolver.openInputStream(uri)!!.use { it.readNBytes(2 * 1024 * 1024 + 1) }
                    require(bytes.size <= 2 * 1024 * 1024) { "词表文件超过 2 MB。" }
                    val raw = bytes.decodeToString().trim()
                    if (raw.startsWith("[")) {
                        val rows = JSONArray(raw)
                        List(rows.length()) { val row = rows.getJSONObject(it); RecognitionTerm(row.getString("text"), row.optInt("weight", 3)) }
                    } else raw.lines().filter { it.isNotBlank() }.map {
                        val parts = it.split('|', limit = 2)
                        RecognitionTerm(parts[0].trim(), parts.getOrNull(1)?.trim()?.toIntOrNull() ?: 3)
                    }
                }
                val combined = (options.terms + words).associateBy { it.text }.values.toList()
                options.copy(terms = combined).validate()
                options = options.copy(terms = combined)
                notice = "词表已读入，保存后生效。"
            } catch (failure: Exception) { notice = failure.message ?: "无法读取词表。" }
        }
    }
    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri, "wt")!!.use {
                        it.write(options.json().getJSONArray("terms").toString(2).encodeToByteArray())
                    }
                }
                notice = "热词已导出。"
            } catch (_: Exception) { notice = "热词导出失败。" }
        }
    }
    BackHandler(onBack = onClose)
    GlassBackdrop {
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("倾听识别设置", Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall)
                TextButton(onClick = onClose) { Text("返回") }
            }
            Text(MESSAGE_MODEL, style = MaterialTheme.typography.labelSmall)
            if (notice.isNotBlank()) Text(notice, style = MaterialTheme.typography.bodySmall)
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(enabled = !audioImport.busy, onClick = { audioPicker.launch(arrayOf("audio/*", "application/ogg", "application/octet-stream")) }) {
                    Text("导入音频并识别")
                }
                if (audioImport.message.isNotBlank()) Text(audioImport.message, style = MaterialTheme.typography.bodySmall)
                if (!audioImport.busy && audioImport.sessionId != null) {
                    TextButton(onClick = { importReview = audioImport.sessionId }) { Text("查看导入识别结果") }
                }
                OptionSwitch("实时显示中间字幕", options.intermediate) { options = options.copy(intermediate = it) }
                OptionSwitch("润色最终结果（整理语气词、重复和自我纠正）", options.polish) { options = options.copy(polish = it) }
                OptionSwitch("保留方言原有表达", options.keepDialect) { options = options.copy(keepDialect = it) }
                OptionSwitch("长时间静默保持字幕连接", options.heartbeat) { options = options.copy(heartbeat = it) }
                Text("拾音场景", fontWeight = FontWeight.SemiBold)
                SegmentedChoice(listOf("手持近场", "会议远场"), if (options.farField) 1 else 0) {
                    options = options.copy(farField = it == 1)
                }
                GlassField(silence, { silence = it.filter(Char::isDigit).take(4) },
                    label = { Text("断句静音时长（200–6000 毫秒）") }, singleLine = true)
                GlassField(noise, { noise = it.take(6) }, label = { Text("噪声阈值（-1 到 1）") }, singleLine = true)
                Text("阈值越高越容易忽略弱声音，建议小幅调整。", style = MaterialTheme.typography.bodySmall)
                OutlinedButton(onClick = { languageEditor = true }) {
                    Text(if (options.languages.isEmpty()) "语种：自动识别" else "语种：" + options.languages.joinToString { messageLanguages[it].orEmpty() })
                }
                OutlinedButton(onClick = { wordEditor = true }) { Text("人名、项目名与术语（${options.terms.size}）") }
                GlassField(options.vocabularyId, { options = options.copy(vocabularyId = it.trim()) },
                    label = { Text("百炼预编译词表 ID（可选）") }, singleLine = true)
                Text("即时词与预编译词表会合并；合计超过 2000 词时服务端可能随机截取，请控制总量。", style = MaterialTheme.typography.bodySmall)
                OptionSwitch("使用识别背景和近期转写增强上下文", options.contextEnabled) { options = options.copy(contextEnabled = it) }
                GlassField(options.background, { options = options.copy(background = it.take((400 - options.referenceReply.length).coerceAtLeast(0))) },
                    label = { Text("识别背景：涉及的人物、项目和领域") }, minLines = 3)
                GlassField(options.referenceReply, { options = options.copy(referenceReply = it.take((400 - options.background.length).coerceAtLeast(0))) },
                    label = { Text("参考回复（可选，与背景合计最多 400 字）") }, minLines = 2)
                Text("背景与所选热词会随识别请求发送至百炼。保存后用于新识别段，正在倾听时可用「重试字幕」应用。", style = MaterialTheme.typography.bodySmall)
            }
            Button(enabled = loaded && !busy, modifier = Modifier.fillMaxWidth(), onClick = {
                scope.launch {
                    busy = true
                    try {
                        val updated = options.copy(silenceMs = silence.toIntOrNull() ?: 0, noise = noise.toDoubleOrNull() ?: Double.NaN)
                        updated.validate()
                        withContext(Dispatchers.IO) { store.saveRecognition(updated) }
                        options = updated
                        notice = "识别设置已保存在本机。"
                    } catch (failure: Exception) { notice = failure.message ?: "保存失败。" }
                    finally { busy = false }
                }
            }) { Text("保存识别设置") }
        }
    }
    if (languageEditor) GlassDialog("语种提示（最多 4 种）", Mark.WAVE, { languageEditor = false }) {
        TextButton(onClick = { options = options.copy(languages = emptyList()) }) { Text("自动识别") }
        messageLanguages.forEach { (code, name) ->
            OptionSwitch(name, code in options.languages) {
                options = options.copy(languages = if (!it) options.languages - code else
                    if (options.languages.size < 4) options.languages + code else options.languages)
            }
        }
    }
    if (wordEditor) GlassDialog("人名、项目名与术语", Mark.DOCUMENT, { wordEditor = false }) {
        Text("普通权重 1–5，50 为超级热词，最多 50 个超级热词。")
        Row {
            TextButton(onClick = { editingWord = ""; wordText = ""; weight = 3 }) { Text("新增") }
            TextButton(onClick = { importer.launch(arrayOf("text/*", "application/json")) }) { Text("导入") }
            TextButton(onClick = { exporter.launch("ABrain-热词.json") }) { Text("导出") }
        }
        Text("导入支持 JSON 或每行「词语|权重」的 UTF-8 文本。", style = MaterialTheme.typography.bodySmall)
        GlassField(search, { search = it; page = 0 }, label = { Text("搜索热词") }, singleLine = true)
        val matches = options.terms.filter { it.text.contains(search, ignoreCase = true) }
        val pages = ((matches.size + 19) / 20).coerceAtLeast(1)
        val shownPage = page.coerceAtMost(pages - 1)
        matches.drop(shownPage * 20).take(20).forEach { term ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(term.text + " · " + if (term.weight == 50) "超级热词" else "权重 ${term.weight}", Modifier.weight(1f))
                TextButton(onClick = { editingWord = term.text; wordText = term.text; weight = term.weight }) { Text("编辑") }
                TextButton(onClick = { options = options.copy(terms = options.terms - term) }) { Text("删除") }
            }
        }
        Row {
            TextButton(enabled = shownPage > 0, onClick = { page = shownPage - 1 }) { Text("上一页") }
            Text("${shownPage + 1}/$pages")
            TextButton(enabled = shownPage + 1 < pages, onClick = { page = shownPage + 1 }) { Text("下一页") }
        }
    }
    editingWord?.let { original ->
        GlassDialog("编辑热词", Mark.DOCUMENT, { editingWord = null }) {
            GlassField(wordText, { wordText = it }, label = { Text("人物、项目或术语的准确写法") }, singleLine = true)
            SegmentedChoice(listOf("1", "2", "3", "4", "5", "超级"), if (weight == 50) 5 else weight - 1) {
                weight = if (it == 5) 50 else it + 1
            }
            Button(onClick = {
                try {
                    val terms = options.terms.filterNot { it.text == original } + RecognitionTerm(wordText.trim(), weight)
                    options.copy(terms = terms).validate()
                    options = options.copy(terms = terms)
                    editingWord = null
                } catch (failure: Exception) { notice = failure.message.orEmpty() }
            }) { Text("应用到词表") }
        }
    }
    pendingAudio?.let { (uri, name) ->
        GlassDialog("识别导入音频", Mark.WAVE, { pendingAudio = null }) {
            Text(name)
            Text("请选择原文件编码。要求 16 kHz 单声道；裸 PCM 为 16-bit 小端，Opus/Speex 须使用 Ogg 封装。识别会将该音频发送到百炼，并在本机加密保存副本。")
            listOf("pcm", "wav", "mp3", "opus", "speex", "aac", "amr").forEach { format ->
                OptionSwitch(format.uppercase(), audioFormat == format) { if (it) audioFormat = format }
            }
            Button(onClick = {
                AudioImportJobs.start(context, uri, name, audioFormat)
                pendingAudio = null
            }) { Text("开始识别") }
        }
    }
    importReview?.let { id -> TranscriptReview(id, onClose = { importReview = null }) }
}

@Composable
private fun OptionSwitch(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Checkbox(checked, onCheckedChange = onChange)
    }
}
