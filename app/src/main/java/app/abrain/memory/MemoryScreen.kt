package app.abrain.memory

import android.content.ContentResolver
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import app.abrain.ui.Motion
import app.abrain.ui.motionDuration
import app.abrain.ui.pageTransition
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Spacer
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
import app.abrain.ui.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import app.abrain.ui.OutlinedButton
import androidx.compose.material3.Text
import app.abrain.ui.TextButton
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
import app.abrain.voice.BailianSettings
import java.nio.ByteBuffer
import java.time.LocalDate
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val IMPORT_BYTES = 128 * 1024

@Composable
internal fun MemoryScreen(modelSettings: BailianSettings, onClose: () -> Unit, onConfigure: () -> Unit) {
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
            MemoryWorkspace(store, modelSettings, onClose, onConfigure)
        }
    }
}

@Composable
private fun MemoryWorkspace(
    store: MemoryRepository, modelSettings: BailianSettings, onClose: () -> Unit, onConfigure: () -> Unit,
) {
    val resolver = LocalContext.current.contentResolver
    val scope = rememberCoroutineScope()
    val sources by store.sources.collectAsState(initial = emptyList())
    val allDimensions by store.dimensions.collectAsState(initial = emptyList())
    var tab by remember { mutableStateOf(0) }
    var sourcePage by rememberSaveable { mutableStateOf<SourcePage?>(null) }
    var conversationPage by rememberSaveable { mutableStateOf(1) }
    var documentPage by rememberSaveable { mutableStateOf(1) }
    var pendingDelete by remember { mutableStateOf(setOf<String>()) }
    var managing by rememberSaveable { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }
    var detail by remember { mutableStateOf<RawMaterial?>(null) }
    var detailMenu by remember { mutableStateOf(false) }
    var profile by remember { mutableStateOf("user") }
    var dimensionId by remember { mutableStateOf<String?>(null) }
    var selected by rememberSaveable { mutableStateOf(setOf<String>()) }
    var layer by remember { mutableStateOf(2) }
    var message by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var reload by remember { mutableStateOf(0) }
    var versions by remember { mutableStateOf<List<MemoryRevision>>(emptyList()) }
    var editing by remember { mutableStateOf<MemoryDimension?>(null) }
    var pendingImport by remember { mutableStateOf<Pair<String, String>?>(null) }
    var preview by remember { mutableStateOf<Preview?>(null) }
    var returnPreview by remember { mutableStateOf<Preview?>(null) }
    var targetExport by remember { mutableStateOf<Preview?>(null) }
    var draft by remember { mutableStateOf<MemoryDraft?>(null) }
    var confirmExtraction by remember { mutableStateOf(false) }
    BackHandler(enabled = sourcePage != null) { sourcePage = null }
    val dimensions = allDimensions.filter { it.profile == profile }
    val dimension = dimensions.firstOrNull { it.id == dimensionId } ?: dimensions.firstOrNull()

    fun select(ref: String, checked: Boolean) {
        if (!checked) selected = selected - ref
        else if (selected.size < 30) selected = selected + ref
        else message = "每次最多选择 30 份原文。"
    }
    fun finishManagement() {
        if (selected.isEmpty()) managing = false else confirmClear = true
    }
    fun closeDetail() {
        detail = null
        detailMenu = false
        preview = returnPreview
        returnPreview = null
    }
    BackHandler(enabled = managing && detail == null && sourcePage == null) { finishManagement() }
    BackHandler(enabled = detail != null) { closeDetail() }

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
                    else -> "操作失败，请检查文件、设备存储或百炼连接。"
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
            returnPreview = preview
            preview = null
            detail = source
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
                    Text(sourcePage?.label ?: "记忆", Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.SemiBold)
                    if (sourcePage != null) TextButton(onClick = {
                        if (managing) finishManagement() else managing = true
                    }) { Text(if (managing) "完成" else "管理") }
                    TextButton(onClick = {
                        if (sourcePage != null) sourcePage = null
                        else if (managing) finishManagement() else onClose()
                    }) { Text("返回") }
                }
                if (sourcePage == null) SegmentedChoice(listOf("原文", "提炼", "产物"), tab) { tab = it }
            }
            AnimatedVisibility(busy, enter = fadeIn(), exit = fadeOut()) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            if (message.isNotBlank()) Text(message, Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                style = MaterialTheme.typography.bodyMedium)
            val duration = motionDuration(Motion.EnterMs)
            AnimatedContent(
                targetState = tab,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                transitionSpec = { pageTransition(duration, forward = targetState > initialState) },
                label = "memory-tabs",
            ) { visibleTab ->
                if (visibleTab == 0) {
                    OriginalSources(
                        section = sourcePage,
                        sources = sources,
                        selected = selected,
                        managing = managing,
                        requestedPage = if (sourcePage == SourcePage.DOCUMENTS) documentPage else conversationPage,
                        onPage = { if (sourcePage == SourcePage.DOCUMENTS) documentPage = it else conversationPage = it },
                        onSection = { sourcePage = it },
                        onOpen = { openSource(it.ref) },
                        onSelect = ::select,
                        onDelete = { pendingDelete = selected },
                        onMessage = { message = it },
                        onImport = { importer.launch(arrayOf("text/*", "application/octet-stream")) },
                        onExtract = { sourcePage = null; tab = 1 },
                        busy = busy,
                    )
                } else {
                    LazyColumn(
                        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 24.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        if (visibleTab == 1) item {
                            MemoryPanel {
                                Heading("已选原文（${selected.size}）")
                                sources.filter { it.ref in selected }.forEach { source ->
                                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                        Text(source.title + " · " + source.day,
                                            Modifier.weight(1f).clickable { openSource(source.ref) },
                                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                                        TextButton(onClick = { selected = selected - source.ref }) { Text("移除") }
                                    }
                                }
                                TextButton(onClick = { tab = 0; managing = true }) { Text("选择资料") }
                            }
                        }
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
                        if (visibleTab == 1 && dimension != null) item {
                            MemoryPanel {
                                Heading("本次提炼")
                                Muted(if (dimension.mode == DAILY) "精简文档 · 每天一篇" else "精简文档 · 整篇更新")
                                Muted(if (dimension.rulesMode == DAILY) "规则文档 · 每天一篇" else "规则文档 · 整篇更新")
                                Text("提炼提示词", style = MaterialTheme.typography.labelLarge)
                                Text(dimension.criteria, style = MaterialTheme.typography.bodyMedium)
                                if (DAILY in listOf(dimension.mode, dimension.rulesMode)) Muted("每次请选择同一天的资料。")
                                val mixedDates = DAILY in listOf(dimension.mode, dimension.rulesMode) &&
                                    sources.filter { it.ref in selected }.map { it.day }.distinct().size > 1
                                if (mixedDates) Text("按天更新需要选择同一天的原文，请调整选择。", color = MaterialTheme.colorScheme.error)
                                Button(onClick = { confirmExtraction = true }, enabled = selected.isNotEmpty() && !busy && !mixedDates,
                                    modifier = Modifier.fillMaxWidth()) { Text("通过百炼生成草稿") }
                            }
                        }
                        if (visibleTab == 2) {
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
    }

    if (confirmClear) MemoryDialog("结束管理？", onClose = { confirmClear = false }) {
        Text("将清空已选的 ${selected.size} 份原文。")
        Button(onClick = { selected = emptySet(); managing = false; confirmClear = false }) { Text("清空并完成") }
    }
    if (pendingDelete.isNotEmpty()) {
        MemoryDialog("删除 ${pendingDelete.size} 份原文？", onClose = { if (!busy) pendingDelete = emptySet() }) {
            Text("删除对话文字或应用内导入的文档副本。对话音频仍可在录音档案回听，已有产物保留版本。")
            Button(enabled = !busy, onClick = {
                val refs = pendingDelete
                work {
                    withContext(Dispatchers.IO) { store.deleteSources(refs) }
                    selected = selected - refs
                    if (detail?.header?.ref in refs) closeDetail()
                    pendingDelete = emptySet()
                }
            }) { Text("确认删除") }
        }
    }
    editing?.let { entry ->
        EditDimension(entry, busy, onClose = { editing = null }, onSave = { updated ->
            work {
                withContext(Dispatchers.IO) { store.saveDimension(updated, allDimensions.any { it.id == updated.id }) }
                editing = null
                dimensionId = updated.id
            }
        }, suggest = { current, intent, use ->
            work {
                val suggested = withContext(Dispatchers.IO) { suggestCriteria(modelSettings, current, intent) }
                use(suggested)
            }
        }, configured = modelSettings.configured, onConfigure = onConfigure)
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
    if (confirmExtraction && dimension != null) {
        MemoryConsent(modelSettings.configured, onConfigure, onClose = { confirmExtraction = false }, onConfirm = {
            confirmExtraction = false
            val refs = selected.toSet()
            work {
                draft = withContext(Dispatchers.IO) {
                    val input = store.prepare(dimension, refs)
                    extractMemory(modelSettings, input)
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
                selected = emptySet()
                managing = false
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
                TextButton(onClick = { openSource(ref) }, enabled = source != null) {
                    Text(source?.let { "${it.day} · ${it.title}" } ?: "原文已删除")
                }
            }
            OutlinedButton(onClick = {
                targetExport = document
                exporter.launch(document.file.replace('/', '-').replace('\\', '-'))
            }, enabled = !busy) { Text("导出文件") }
        }
    }
    detail?.let { material ->
        if (material.listeningSessionId != null) {
            app.abrain.recording.TranscriptReview(material.listeningSessionId, onClose = { closeDetail() },
                onSelect = { select(material.header.ref, true); managing = true })
        } else {
        val header = material.header
        GlassBackdrop {
            Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { closeDetail() }) { Text("返回") }
                    Text(if (header.conversation) "对话原文" else "文档原文", Modifier.weight(1f),
                        style = MaterialTheme.typography.titleLarge)
                    Box {
                        TextButton(onClick = { detailMenu = true }) { Text("更多") }
                        DropdownMenu(expanded = detailMenu, onDismissRequest = { detailMenu = false }) {
                            DropdownMenuItem(text = { Text("导出") }, onClick = {
                                detailMenu = false
                                targetExport = Preview(header.title, material.document, "${header.title}.md")
                                exporter.launch("${header.title.replace('/', '-').replace('\\', '-')}.md")
                            })
                            DropdownMenuItem(text = { Text("删除") }, onClick = {
                                detailMenu = false
                                pendingDelete = setOf(header.ref)
                            })
                        }
                    }
                }
                Text(header.title, style = MaterialTheme.typography.titleMedium)
                Muted(sourceTime(header))
                if (message.isNotBlank()) Text(message, color = MaterialTheme.colorScheme.error)
                Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (material.turns.isEmpty()) {
                        SelectionContainer { Text(material.document, style = MaterialTheme.typography.bodyLarge) }
                    } else {
                        material.turns.forEach { turn ->
                            GlassPanel(Modifier.fillMaxWidth(), selected = turn.speaker == "你") {
                                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(turn.speaker + if (turn.interrupted) " · 已打断" else "",
                                        style = MaterialTheme.typography.labelLarge)
                                    SelectionContainer { Text(turn.text, style = MaterialTheme.typography.bodyLarge) }
                                }
                            }
                        }
                    }
                }
                OutlinedButton(enabled = !busy && header.ref !in selected, onClick = {
                    select(header.ref, true)
                    managing = true
                }, modifier = Modifier.fillMaxWidth()) {
                    Text(if (header.ref in selected) "已加入提炼" else "加入提炼")
                }
                if (selected.isNotEmpty()) TextButton(onClick = {
                    detail = null
                    returnPreview = null
                    sourcePage = null
                    tab = 1
                }) { Text("前往提炼（${selected.size}）") }
            }
        }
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

private enum class SourcePage(val label: String, val prefix: String) {
    CONVERSATIONS("对话", "v:"),
    DOCUMENTS("文档", "d:"),
}

private fun sourceTime(source: SourceHeader): String =
    java.time.Instant.ofEpochMilli(source.createdAt).atZone(java.time.ZoneId.systemDefault())
        .format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))

@Composable
private fun OriginalSources(
    section: SourcePage?,
    sources: List<SourceHeader>,
    selected: Set<String>,
    managing: Boolean,
    requestedPage: Int,
    onPage: (Int) -> Unit,
    onSection: (SourcePage) -> Unit,
    onOpen: (SourceHeader) -> Unit,
    onSelect: (String, Boolean) -> Unit,
    onDelete: () -> Unit,
    onMessage: (String) -> Unit,
    onImport: () -> Unit,
    onExtract: () -> Unit,
    busy: Boolean,
) {
    val entries = remember(sources, section) {
        if (section == null) sources else sources.filter { it.ref.startsWith(section.prefix) }
    }
    var jump by remember { mutableStateOf(false) }
    var pageInput by remember { mutableStateOf("") }
    var compactMenu by remember { mutableStateOf(false) }
    val fontScale = LocalDensity.current.fontScale
    val rowHeight = (76 * fontScale.coerceAtLeast(1f)).dp
    val footerHeight = (52 * fontScale.coerceAtLeast(1f)).dp
    BoxWithConstraints(Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 8.dp)) {
        val compact = section != null && maxHeight < rowHeight + footerHeight * 3 + 8.dp
        val toolbarHeight = if (!compact && (section == null || managing || section == SourcePage.DOCUMENTS)) footerHeight else 0.dp
        val headingHeight = if (section == null) 36.dp else 0.dp
        val reserved = toolbarHeight + headingHeight + (if (section != null) footerHeight else 0.dp) +
            (if (section != null && managing && !compact) footerHeight else 0.dp)
        val capacity = ((maxHeight - reserved) / (rowHeight + 8.dp)).toInt().coerceAtLeast(0)
        val pages = if (capacity == 0) 1 else ((entries.size + capacity - 1) / capacity).coerceAtLeast(1)
        val page = if (section == null) 1 else requestedPage.coerceIn(1, pages)
        LaunchedEffect(page, section) { if (section != null) onPage(page) }
        val visible = entries.drop((page - 1) * capacity).take(capacity)
        fun selectPage() {
            val allPicked = visible.all { it.ref in selected }
            val candidates = visible.filterNot { it.ref in selected }
            if (allPicked) visible.forEach { onSelect(it.ref, false) }
            else if (selected.size + candidates.size > 30) onMessage("每次最多选择 30 份，请减少选择。")
            else candidates.forEach { onSelect(it.ref, true) }
        }
        Column(Modifier.fillMaxSize()) {
            if (section == null) {
                Row(Modifier.fillMaxWidth().height(toolbarHeight), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    SourcePage.entries.forEach { destination ->
                        OutlinedButton(onClick = { onSection(destination) }, modifier = Modifier.weight(1f)) {
                            Text(destination.label)
                        }
                    }
                }
                Row(Modifier.fillMaxWidth().height(headingHeight),
                    Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    Heading("近期")
                    if (selected.isNotEmpty()) TextButton(onClick = onExtract) { Text("提炼已选（${selected.size}）") }
                }
            } else if (managing && !compact) {
                Row(Modifier.fillMaxWidth().height(toolbarHeight), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    TextButton(enabled = !busy && visible.isNotEmpty(), onClick = {
                        selectPage()
                    }) { Text("全选本页") }
                    if (section == SourcePage.DOCUMENTS) {
                        TextButton(onClick = onImport, enabled = !busy) { Text("导入") }
                    }
                    Text("已选 ${selected.size}", style = MaterialTheme.typography.labelMedium)
                }
            } else if (section == SourcePage.DOCUMENTS && !compact) {
                Row(Modifier.height(toolbarHeight), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedButton(onClick = onImport, enabled = !busy) { Text("导入文档") }
                }
            }
            if (entries.isEmpty()) Muted(
                when (section) {
                    SourcePage.CONVERSATIONS -> "暂无对话，首页聊天结束后会显示在这里。"
                    SourcePage.DOCUMENTS -> "暂无文档，点击上方导入。"
                    null -> "暂无原文，可在首页聊天或进入文档导入。"
                }
            )
            visible.forEach { source ->
                SourceCard(
                    source, source.ref in selected, rowHeight, managing,
                    onClick = { if (managing) onSelect(source.ref, source.ref !in selected) else onOpen(source) },
                    onSelect = { onSelect(source.ref, it) },
                    enabled = !busy,
                )
                Spacer(Modifier.height(8.dp))
            }
            if (section != null) {
                Spacer(Modifier.weight(1f))
                if (managing && !compact) {
                    Row(Modifier.fillMaxWidth().height(footerHeight), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                        TextButton(onClick = onDelete, enabled = selected.isNotEmpty() && !busy) { Text("删除") }
                        TextButton(onClick = onExtract, enabled = selected.isNotEmpty() && !busy) { Text("提炼") }
                    }
                }
                Row(Modifier.fillMaxWidth().height(footerHeight), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    if (compact && (managing || section == SourcePage.DOCUMENTS)) Box {
                        TextButton(onClick = { compactMenu = true }) { Text(if (managing) "已选 ${selected.size}" else "操作") }
                        DropdownMenu(expanded = compactMenu, onDismissRequest = { compactMenu = false }) {
                            if (managing) {
                                DropdownMenuItem(text = { Text("全选本页") }, enabled = !busy && visible.isNotEmpty(),
                                    onClick = { selectPage(); compactMenu = false })
                                DropdownMenuItem(text = { Text("提炼") }, enabled = selected.isNotEmpty() && !busy,
                                    onClick = { compactMenu = false; onExtract() })
                                DropdownMenuItem(text = { Text("删除") }, enabled = selected.isNotEmpty() && !busy,
                                    onClick = { compactMenu = false; onDelete() })
                            }
                            if (section == SourcePage.DOCUMENTS) {
                                DropdownMenuItem(text = { Text("导入文档") }, enabled = !busy,
                                    onClick = { compactMenu = false; onImport() })
                            }
                        }
                    }
                    TextButton(onClick = { onPage(page - 1) }, enabled = page > 1) { Text("上一页") }
                    TextButton(onClick = { pageInput = page.toString(); jump = true }) { Text("$page / $pages 页") }
                    TextButton(onClick = { onPage(page + 1) }, enabled = page < pages) { Text("下一页") }
                }
            }
        }
        if (jump) MemoryDialog("跳转页码", onClose = { jump = false }) {
            GlassField(pageInput, { pageInput = it.filter(Char::isDigit).take(9) },
                label = { Text("页码（1–$pages）") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
            val target = pageInput.toIntOrNull()
            Button(enabled = target != null && target in 1..pages, onClick = {
                onPage(target ?: page)
                jump = false
            }) { Text("跳转") }
        }
    }
}

@Composable
private fun SourceCard(
    source: SourceHeader, picked: Boolean, height: androidx.compose.ui.unit.Dp, managing: Boolean,
    onClick: () -> Unit, onSelect: (Boolean) -> Unit, enabled: Boolean,
) {
    GlassPanel(Modifier.fillMaxWidth().height(height).clickable(enabled = enabled, onClick = onClick),
        selected = managing && picked) {
        Row(Modifier.fillMaxSize().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            MarkTile(if (source.conversation) Mark.WAVE else Mark.DOCUMENT)
            Column(Modifier.weight(1f).padding(start = 12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(source.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(sourceTime(source), style = MaterialTheme.typography.bodySmall, maxLines = 1)
            }
            if (managing) Checkbox(checked = picked, enabled = enabled, onCheckedChange = onSelect,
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
    suggest: (MemoryDimension, String, (String) -> Unit) -> Unit,
    configured: Boolean,
    onConfigure: () -> Unit,
) {
    var name by remember(entry.id) { mutableStateOf(entry.name) }
    var criteria by remember(entry.id) { mutableStateOf(entry.criteria) }
    var mode by remember(entry.id) { mutableStateOf(entry.mode) }
    var rulesMode by remember(entry.id) { mutableStateOf(entry.rulesMode) }
    var intent by remember(entry.id) { mutableStateOf("") }
    var aiFields by remember(entry.id) { mutableStateOf(false) }
    var confirmCriteria by remember(entry.id) { mutableStateOf(false) }
    val draft = entry.copy(name = name.trim(), criteria = criteria.trim(), mode = mode, rulesMode = rulesMode)
    val ready = name.isNotBlank() && mode.isNotBlank() && rulesMode.isNotBlank()
    MemoryDialog("维度设置", onClose) {
        GlassField(name, { name = it.take(60) }, label = { Text("维度名称") }, singleLine = true)
        UpdateMode("第二层 · 精简内容", mode) { mode = it }
        UpdateMode("第三层 · 规则与核心要点", rulesMode) { rulesMode = it }
        GlassField(criteria, { criteria = it.take(3000) }, label = { Text("提炼提示词") }, minLines = 3)
        TextButton(onClick = { aiFields = !aiFields }) { Text("用 AI 起草提示词") }
        AnimatedVisibility(aiFields, enter = fadeIn(), exit = fadeOut()) {
            Column {
                GlassField(intent, { intent = it.take(3000) }, label = { Text("你希望关注什么") }, minLines = 2)
                OutlinedButton(onClick = { confirmCriteria = true }, enabled = ready && intent.isNotBlank() && !busy) {
                    Text("起草提示词")
                }
            }
        }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        Button(onClick = { onSave(draft) }, enabled = ready && criteria.isNotBlank() && !busy) {
            Text("保存设置")
        }
    }
    if (confirmCriteria) {
        MemoryConsent(
            configured, onConfigure, onClose = { confirmCriteria = false },
            consent = "仅发送你填写的维度、更新方式和提炼意图。草稿由你编辑并保存。",
            onConfirm = {
                confirmCriteria = false
                suggest(draft, intent.trim()) { criteria = it }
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
    MemoryDialog("导入文档", onClose) {
        GlassField(title, { title = it.take(200) }, label = { Text("标题") }, singleLine = true)
        GlassField(day, { day = it.take(10) }, label = { Text("资料日期 YYYY-MM-DD") }, singleLine = true)
        Button(onClick = { onSave(title, day) }, enabled = title.isNotBlank() && day.length == 10 &&
            runCatching { LocalDate.parse(day) }.isSuccess) { Text("原样保存") }
    }
}

@Composable
private fun MemoryConsent(
    configured: Boolean,
    onConfigure: () -> Unit,
    onClose: () -> Unit,
    consent: String = "将发送本次选中的原文和该维度已有的提炼文档。你确认草稿后才会生成新版本。",
    onConfirm: () -> Unit,
) {
    MemoryDialog("百炼提炼", onClose) {
        if (configured) {
            Text(consent)
            Button(onClick = onConfirm) { Text("发送并生成草稿") }
        } else {
            Text("请先在设置中选择阿里百炼并保存。")
            Button(onClick = onConfigure) { Text("前往设置") }
        }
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
