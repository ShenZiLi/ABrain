package app.abrain.memory

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.selection.SelectionContainer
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
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import app.abrain.archive.ArchiveRepository
import app.abrain.ui.GlassBackdrop
import app.abrain.ui.GlassPanel
import app.abrain.ui.GlassField
import app.abrain.ui.GlassDialog
import app.abrain.ui.Mark
import app.abrain.ui.MarkTile
import app.abrain.ui.SegmentedChoice
import app.abrain.ui.StatusChip
import app.abrain.voice.validGateway
import java.nio.ByteBuffer
import java.time.LocalDate
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val IMPORT_BYTES = 128 * 1024

@Composable
internal fun MemoryScreen(onClose: () -> Unit) {
    val context = LocalContext.current
    var repository by remember { mutableStateOf<MemoryRepository?>(null) }
    var error by remember { mutableStateOf(false) }
    BackHandler(onBack = onClose)
    LaunchedEffect(Unit) {
        try {
            repository = withContext(Dispatchers.IO) { ArchiveRepository.get(context).memories }
        } catch (failure: Exception) {
            if (failure is CancellationException) throw failure
            error = true
        }
    }
    GlassBackdrop {
        val store = repository
        if (store == null) {
            Column(Modifier.windowInsetsPadding(WindowInsets.safeDrawing).padding(20.dp)) {
                TextButton(onClick = onClose) { Text("返回") }
                Text(if (error) "无法打开记忆档案。" else "正在读取记忆档案")
            }
        } else {
            MemoryWorkspace(store, onClose)
        }
    }
}

@Composable
private fun MemoryWorkspace(store: MemoryRepository, onClose: () -> Unit) {
    val resolver = LocalContext.current.contentResolver
    val scope = rememberCoroutineScope()
    val sources by store.sources.collectAsState(initial = emptyList())
    val allDimensions by store.dimensions.collectAsState(initial = emptyList())
    var tab by remember { mutableStateOf(0) }
    var profile by remember { mutableStateOf("user") }
    var dimensionId by remember { mutableStateOf<String?>(null) }
    var selected by remember { mutableStateOf(setOf<String>()) }
    var layer by remember { mutableStateOf(2) }
    var message by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var reload by remember { mutableStateOf(0) }
    var versions by remember { mutableStateOf<List<MemoryRevision>>(emptyList()) }
    var editing by remember { mutableStateOf<MemoryDimension?>(null) }
    var pendingImport by remember { mutableStateOf<Pair<String, String>?>(null) }
    var preview by remember { mutableStateOf<Preview?>(null) }
    var targetExport by remember { mutableStateOf<Preview?>(null) }
    var draft by remember { mutableStateOf<MemoryDraft?>(null) }
    var configureGateway by remember { mutableStateOf(false) }
    var endpoint by remember { mutableStateOf("") }
    var token by remember { mutableStateOf("") }
    val dimensions = allDimensions.filter { it.profile == profile }
    val dimension = dimensions.firstOrNull { it.id == dimensionId } ?: dimensions.firstOrNull()

    fun work(task: suspend () -> Unit) {
        if (busy) return
        busy = true
        message = ""
        scope.launch {
            try {
                task()
            } catch (failure: Exception) {
                if (failure is CancellationException) throw failure
                message = when (failure) {
                    is IllegalArgumentException, is IllegalStateException -> failure.message ?: "操作失败。"
                    is android.database.sqlite.SQLiteConstraintException -> "同一个分身中已有同名维度。"
                    else -> "操作失败，请检查文件、设备存储或网关连接。"
                }
            } finally {
                busy = false
            }
        }
    }

    fun openSource(ref: String) = work {
        val source = withContext(Dispatchers.IO) { store.material(ref) }
        if (source == null) {
            message = "找不到对应原文。"
        } else {
            val ext = if (ref.startsWith("v:")) "txt" else source.header.title.substringAfterLast('.', "txt")
            preview = Preview(source.header.title, source.document, "原始资料.$ext")
        }
    }

    val importer = rememberLauncherForActivityResult(OpenDocument()) { uri ->
        if (uri != null) work {
            pendingImport = withContext(Dispatchers.IO) { readSource(resolver, uri) }
        }
    }
    val exporter = rememberLauncherForActivityResult(CreateDocument("text/markdown")) { uri ->
        val document = targetExport
        targetExport = null
        if (uri != null && document != null) work {
            withContext(Dispatchers.IO) {
                checkNotNull(resolver.openOutputStream(uri, "wt")) { "无法打开导出文件。" }
                    .use { it.write(document.body.encodeToByteArray()) }
            }
            message = "文件已导出。"
        }
    }

    LaunchedEffect(dimension?.id, reload) {
        versions = emptyList()
        val id = dimension?.id ?: return@LaunchedEffect
        try {
            versions = withContext(Dispatchers.IO) { store.history(id) }
        } catch (failure: Exception) {
            if (failure is CancellationException) throw failure
            message = "暂时无法读取文档版本。"
        }
    }

    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 576.dp).fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
            Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                    MarkTile(Mark.ARCHIVE)
                    Text("分身记忆", Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.SemiBold)
                    TextButton(onClick = onClose) { Text("返回") }
                }
                SegmentedChoice(listOf("原始资料", "提炼", "产物"), tab) { tab = it }
            }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (message.isNotBlank()) Text(message, Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                style = MaterialTheme.typography.bodyMedium)
            LazyColumn(
                contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (tab == 0) {
                    item {
                        MemoryPanel {
                            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Heading("资料库")
                                    Muted(if (selected.isEmpty()) "选取资料后可进行提炼" else "已选 ${selected.size} 份")
                                }
                                MarkTile(Mark.DOCUMENT, prominent = true)
                            }
                            Button(
                                onClick = { importer.launch(arrayOf("text/*", "application/octet-stream")) },
                                modifier = Modifier.fillMaxWidth(),
                                enabled = !busy,
                            ) { Text("导入文档") }
                            if (selected.isNotEmpty()) {
                                OutlinedButton(onClick = { tab = 1 }, modifier = Modifier.fillMaxWidth()) {
                                    Text("提炼选中资料")
                                }
                            }
                        }
                    }
                    val groups = listOf(
                        Triple("对话实录", Mark.WAVE, sources.filter { it.ref.startsWith("v:") }),
                        Triple("文档原件", Mark.DOCUMENT, sources.filterNot { it.ref.startsWith("v:") }),
                    )
                    groups.forEach { (name, mark, entries) ->
                        item { SectionLabel(name, entries.size) }
                        if (entries.isEmpty()) item {
                            MemoryPanel { Muted(if (mark == Mark.WAVE) "已保存的实时对话会显示在这里。" else "还没有导入文档。") }
                        }
                        items(entries, key = { it.ref }) { source ->
                            SourceCard(source, mark, source.ref in selected, { openSource(source.ref) }) { checked ->
                                selected = if (checked) selected + source.ref else selected - source.ref
                            }
                        }
                    }
                } else {
                    item {
                        MemoryPanel {
                            Heading("提炼配置")
                            SegmentedChoice(listOf("我的分身", "伴侣分身"), if (profile == "user") 0 else 1) {
                                profile = if (it == 0) "user" else "companion"
                                dimensionId = null
                            }
                            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                                if (dimension != null) {
                                    Box(Modifier.weight(1f)) {
                                        DimensionPicker(dimensions, dimension) { dimensionId = it.id }
                                    }
                                }
                                TextButton(onClick = {
                                    editing = MemoryDimension(UUID.randomUUID().toString(), profile, "", "", "", "")
                                }) { Text("新增维度") }
                            }
                            if (dimension != null) {
                                TextButton(onClick = { editing = dimension }) { Text("编辑提炼配置") }
                            } else Muted("先创建你想提炼的维度。")
                        }
                    }
                    if (tab == 1 && dimension != null) item {
                        MemoryPanel {
                            Heading("本次提炼")
                            Muted(if (dimension.mode == DAILY) "精简文档 · 每天一篇" else "精简文档 · 整篇更新")
                            Muted(if (dimension.rulesMode == DAILY) "规则文档 · 每天一篇" else "规则文档 · 整篇更新")
                            Text("提炼提示词", style = MaterialTheme.typography.labelLarge)
                            Text(dimension.criteria, style = MaterialTheme.typography.bodyMedium)
                            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                                StatusChip("已选 ${selected.size} 份")
                                TextButton(onClick = { tab = 0 }) { Text("选择资料") }
                            }
                            if (DAILY in listOf(dimension.mode, dimension.rulesMode)) Muted("每次请选择同一天的资料。")
                            Button(onClick = { configureGateway = true }, enabled = selected.isNotEmpty() && !busy,
                                modifier = Modifier.fillMaxWidth()) { Text("通过百炼生成草稿") }
                        }
                    }
                    if (tab == 2) {
                        item {
                            SegmentedChoice(listOf("精简文档", "规则文档"), if (layer == 2) 0 else 1) { layer = it + 2 }
                        }
                        val documents = versions.filter { it.dimensionId == dimension?.id && it.layer == layer }.groupBy { it.day }
                        if (documents.isEmpty()) item {
                            MemoryPanel { Heading("还没有已确认的产物"); Muted("提炼并确认草稿后，可在这里查看版本和引用。") }
                        }
                        documents.forEach { (day, history) ->
                            item { SectionLabel(day.ifBlank { "整篇 Markdown" }, history.size) }
                            items(history) { revision ->
                                val current = revision == history.first()
                                val title = "第 ${revision.version} 版"
                                val label = dimension?.name.orEmpty()
                                MemoryPanel {
                                    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                                        MarkTile(Mark.DOCUMENT)
                                        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                                        if (current) StatusChip("当前")
                                    }
                                    Text(revision.markdown, maxLines = 2, overflow = TextOverflow.Ellipsis,
                                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    TextButton(onClick = {
                                        preview = Preview(
                                            "$label · $title", revision.markdown,
                                            "$label-${revision.layer}-${revision.day.ifBlank { "完整" }}-v${revision.version}.md",
                                            revision.sourceRefs.lines().filter(String::isNotBlank),
                                        )
                                    }) { Text("查看文档") }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    editing?.let { entry ->
        EditDimension(entry, busy, onClose = { editing = null }, onSave = { updated ->
            work {
                withContext(Dispatchers.IO) { store.saveDimension(updated, allDimensions.any { it.id == updated.id }) }
                editing = null
                dimensionId = updated.id
            }
        }, suggest = { current, intent, host, secret, use ->
            endpoint = host
            token = secret
            work {
                val suggested = withContext(Dispatchers.IO) { suggestCriteria(host, secret, current, intent) }
                use(suggested)
            }
        }, endpoint = endpoint, token = token)
    }
    pendingImport?.let { (title, raw) ->
        ImportDetails(title, onClose = { pendingImport = null }, onSave = { name, day ->
            work {
                withContext(Dispatchers.IO) { store.addSource(name, day, raw) }
                pendingImport = null
                message = "已保存原文。"
            }
        })
    }
    if (configureGateway && dimension != null) {
        MemoryGateway(endpoint, token, onClose = { configureGateway = false }, onConfirm = { host, secret ->
            endpoint = host
            token = secret
            configureGateway = false
            val refs = selected.toSet()
            work {
                draft = withContext(Dispatchers.IO) {
                    val input = store.prepare(dimension, refs)
                    extractMemory(host, secret, input)
                }
            }
        })
    }
    draft?.let { pending ->
        ReviewDraft(pending, busy, onClose = { draft = null }, onPublish = { result ->
            work {
                withContext(Dispatchers.IO) { store.publish(result) }
                draft = null
                reload++
                tab = 2
                message = "两层文档已保存，新旧版本都可以查看。"
            }
        })
    }
    preview?.let { document ->
        MemoryDialog(document.title, onClose = { preview = null }) {
            MemoryPanel {
                SelectionContainer { Text(document.body, style = MaterialTheme.typography.bodyLarge) }
            }
            if (document.refs.isNotEmpty()) Heading("引用资料")
            document.refs.forEach { ref ->
                val source = sources.firstOrNull { it.ref == ref }
                TextButton(onClick = { openSource(ref) }) { Text(source?.let { "${it.day} · ${it.title}" } ?: ref) }
            }
            OutlinedButton(onClick = {
                targetExport = document
                exporter.launch(document.file.replace('/', '-').replace('\\', '-'))
            }, enabled = !busy) { Text("导出文件") }
        }
    }
}

private data class Preview(val title: String, val body: String, val file: String, val refs: List<String> = emptyList())

private fun readSource(resolver: ContentResolver, uri: Uri): Pair<String, String> {
    val bytes = checkNotNull(resolver.openInputStream(uri)) { "无法读取所选文件。" }
        .use { it.readNBytes(IMPORT_BYTES + 1) }
    require(bytes.size <= IMPORT_BYTES) { "单篇原文最多 128 KB。" }
    val text = runCatching { Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString() }
        .getOrElse { throw IllegalArgumentException("请选择 UTF-8 编码的 Markdown 或文本。") }
    require(text.isNotBlank() && '\u0000' !in text) { "请选择非空的 Markdown 或文本。" }
    val title = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
        if (it.moveToFirst()) it.getString(0) else null
    } ?: "导入原文.md"
    return title to text
}

@Composable
private fun DimensionPicker(dimensions: List<MemoryDimension>, active: MemoryDimension?, use: (MemoryDimension) -> Unit) {
    var open by remember { mutableStateOf(false) }
    androidx.compose.foundation.layout.Box {
        OutlinedButton(onClick = { open = true }, enabled = dimensions.isNotEmpty()) { Text(active?.name ?: "选维度") }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            dimensions.forEach { dimension ->
                DropdownMenuItem(text = { Text(dimension.name) }, onClick = { open = false; use(dimension) })
            }
        }
    }
}

@Composable
private fun MemoryPanel(content: @Composable () -> Unit) {
    GlassPanel(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            content()
        }
    }
}

@Composable
private fun Heading(label: String) {
    Text(label, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
}

@Composable
private fun Muted(label: String) {
    Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun SectionLabel(label: String, count: Int) {
    Row(Modifier.fillMaxWidth().padding(top = 5.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Heading(label)
        StatusChip(count.toString())
    }
}

@Composable
private fun SourceCard(source: SourceHeader, mark: Mark, picked: Boolean, onOpen: () -> Unit, onSelect: (Boolean) -> Unit) {
    GlassPanel(Modifier.fillMaxWidth(), selected = picked) {
        Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
            Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
            MarkTile(mark)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(source.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Muted(source.day)
            }
            TextButton(onClick = onOpen) { Text("查看") }
            Checkbox(checked = picked, onCheckedChange = onSelect,
                modifier = Modifier.semantics { contentDescription = "选择 ${source.title}" })
        }
    }
}

@Composable
private fun MemoryDialog(title: String, onClose: () -> Unit, body: @Composable () -> Unit) =
    GlassDialog(title, Mark.DOCUMENT, onClose, body)

@Composable
private fun EditDimension(
    entry: MemoryDimension,
    busy: Boolean,
    onClose: () -> Unit,
    onSave: (MemoryDimension) -> Unit,
    suggest: (MemoryDimension, String, String, String, (String) -> Unit) -> Unit,
    endpoint: String,
    token: String,
) {
    var name by remember(entry.id) { mutableStateOf(entry.name) }
    var criteria by remember(entry.id) { mutableStateOf(entry.criteria) }
    var mode by remember(entry.id) { mutableStateOf(entry.mode) }
    var rulesMode by remember(entry.id) { mutableStateOf(entry.rulesMode) }
    var intent by remember(entry.id) { mutableStateOf("") }
    var aiFields by remember(entry.id) { mutableStateOf(false) }
    var askGateway by remember(entry.id) { mutableStateOf(false) }
    val draft = entry.copy(name = name.trim(), criteria = criteria.trim(), mode = mode, rulesMode = rulesMode)
    val ready = name.isNotBlank() && mode.isNotBlank() && rulesMode.isNotBlank()
    MemoryDialog("维度设置", onClose) {
        GlassField(name, { name = it.take(60) }, label = { Text("维度名称") }, singleLine = true)
        UpdateMode("第二层 · 精简内容", mode) { mode = it }
        UpdateMode("第三层 · 规则与核心要点", rulesMode) { rulesMode = it }
        GlassField(criteria, { criteria = it.take(3000) }, label = { Text("提炼提示词") }, minLines = 3)
        TextButton(onClick = { aiFields = !aiFields }) { Text("用 AI 起草提示词") }
        if (aiFields) {
            GlassField(intent, { intent = it.take(3000) }, label = { Text("你希望关注什么") }, minLines = 2)
            OutlinedButton(onClick = { askGateway = true }, enabled = ready && intent.isNotBlank() && !busy) {
                Text("起草提示词")
            }
        }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        Button(onClick = { onSave(draft) }, enabled = ready && criteria.isNotBlank() && !busy) {
            Text("保存设置")
        }
    }
    if (askGateway) {
        MemoryGateway(
            endpoint, token, onClose = { askGateway = false },
            consent = "仅发送你填写的维度、更新方式和提炼意图。草稿由你编辑并保存。",
            onConfirm = { host, secret ->
                askGateway = false
                suggest(draft, intent.trim(), host, secret) { criteria = it }
            },
        )
    }
}

@Composable
private fun UpdateMode(title: String, selected: String, onSelect: (String) -> Unit) {
    Heading(title)
    SegmentedChoice(listOf("整篇更新", "每天一篇"), listOf(DOCUMENT, DAILY).indexOf(selected)) {
        onSelect(if (it == 0) DOCUMENT else DAILY)
    }
}

@Composable
private fun ImportDetails(initialTitle: String, onClose: () -> Unit, onSave: (String, String) -> Unit) {
    var title by remember { mutableStateOf(initialTitle.take(200)) }
    var day by remember { mutableStateOf(LocalDate.now().toString()) }
    MemoryDialog("导入原始资料", onClose) {
        GlassField(title, { title = it.take(200) }, label = { Text("标题") }, singleLine = true)
        GlassField(day, { day = it.take(10) }, label = { Text("资料日期 YYYY-MM-DD") }, singleLine = true)
        Button(onClick = { onSave(title, day) }, enabled = title.isNotBlank() && day.length == 10 &&
            runCatching { LocalDate.parse(day) }.isSuccess) { Text("原样保存") }
    }
}

@Composable
private fun MemoryGateway(
    previousEndpoint: String,
    previousToken: String,
    onClose: () -> Unit,
    consent: String = "将发送本次选中的原文和该维度已有的提炼文档。你确认草稿后才会生成新版本。",
    onConfirm: (String, String) -> Unit,
) {
    var url by remember { mutableStateOf(previousEndpoint) }
    var token by remember { mutableStateOf(previousToken) }
    MemoryDialog("百炼提炼", onClose) {
        GlassField(url, { url = it }, label = { Text("实时语音网关地址") }, singleLine = true)
        GlassField(token, { token = it }, label = { Text("网关访问令牌") }, singleLine = true,
            visualTransformation = PasswordVisualTransformation())
        Text(consent)
        Button(onClick = { onConfirm(url.trim(), token.trim()) }, enabled = validGateway(url.trim()) &&
            token.trim().matches(Regex("[A-Za-z0-9_-]{32,128}"))) { Text("发送并生成草稿") }
    }
}

@Composable
private fun ReviewDraft(draft: MemoryDraft, busy: Boolean, onClose: () -> Unit, onPublish: (MemoryDraft) -> Unit) {
    var summary by remember(draft) { mutableStateOf(draft.summary) }
    var rules by remember(draft) { mutableStateOf(draft.rules) }
    MemoryDialog("确认提炼草稿", onClose) {
        Text(draft.input.dimension.name + draft.input.day.ifBlank { "" }.let { if (it.isBlank()) it else " · $it" })
        GlassField(summary, { summary = it.take(16000) }, label = { Text("第二层 · 精简内容") }, minLines = 3)
        GlassField(rules, { rules = it.take(16000) }, label = { Text("第三层 · 规则与核心要点") }, minLines = 3)
        Button(onClick = { onPublish(draft.copy(summary = summary, rules = rules)) },
            enabled = !busy && summary.isNotBlank() && rules.isNotBlank()) { Text("确认并保存两层") }
    }
}
