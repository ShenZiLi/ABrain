package app.abrain.memory

import app.abrain.archive.ArchiveDatabase
import java.time.LocalDate
import java.util.UUID
import java.util.concurrent.Callable
import kotlinx.coroutines.flow.combine

internal data class RawMaterial(
    val header: SourceHeader,
    val document: String,
    val turns: List<app.abrain.archive.VoiceLine> = emptyList(),
    val listeningSessionId: String? = null,
)

internal fun recentSources(sources: List<SourceHeader>): List<SourceHeader> =
    sources.sortedWith(compareByDescending<SourceHeader> { it.createdAt }.thenByDescending { it.ref })

internal data class MemoryInput(
    val dimension: MemoryDimension,
    val day: String,
    val raw: List<RawMaterial>,
    val previousSummary: MemoryRevision?,
    val previousRules: MemoryRevision?,
) {
    val summaryDay get() = if (dimension.mode == DAILY) day else ""
    val rulesDay get() = if (dimension.rulesMode == DAILY) day else ""
}

internal data class MemoryDraft(val input: MemoryInput, val summary: String, val rules: String)

internal fun revisionDay(mode: String, sourceDays: List<String>): String =
    if (mode == DAILY) sourceDays.distinct().singleOrNull()
        ?: throw IllegalArgumentException("逐日更新时，请选择同一天的原始材料。")
    else ""

internal class MemoryRepository(private val db: ArchiveDatabase) {
    private val dao = db.memory()
    val dimensions = dao.dimensions()
    val sources = combine(dao.imports(), dao.conversations()) { imported, conversations ->
        recentSources(imported + conversations.map(::conversationHeader))
    }

    fun addSource(title: String, day: String, raw: String) {
        require(title.isNotBlank() && raw.isNotBlank())
        val date = LocalDate.parse(day).toString()
        require(date.length == 10)
        dao.insertSource(MemorySource(UUID.randomUUID().toString(), title.take(200), date, raw, System.currentTimeMillis()))
    }

    fun material(ref: String): RawMaterial? {
        if (ref.startsWith("d:")) {
            val row = dao.source(ref.removePrefix("d:")) ?: return null
            return RawMaterial(SourceHeader(ref, row.title, row.day, row.importedAt), row.raw)
        }
        if (!ref.startsWith("v:")) return null
        val id = ref.removePrefix("v:")
        val session = db.archive().session(id) ?: return null
        if (session.status !in listOf("complete", "interrupted")) return null
        val lines = db.archive().voiceLines(id)
        if (session.kind.startsWith("listening")) {
            val subtitles = db.archive().listeningLines(id)
            if (subtitles.isEmpty()) return null
            return RawMaterial(conversationHeader(session), subtitles.joinToString("\n\n") {
                val prefix = when (it.status) { "gap" -> "〔字幕缺失〕"; "partial" -> "〔未确认〕"; else -> "" }
                prefix + it.text
            }, listeningSessionId = id)
        }
        if (lines.isEmpty()) return null
        return RawMaterial(
            conversationHeader(session),
            lines.joinToString("\n\n") { line -> "${line.speaker}：${line.text}" },
            lines,
        )
    }

    fun deleteSources(refs: Set<String>) {
        db.runInTransaction {
            refs.forEach { ref ->
                require(material(ref) != null) { "原文已不可用，请刷新后重试。" }
                when {
                    ref.startsWith("d:") -> dao.deleteImport(ref.removePrefix("d:"))
                    ref.startsWith("v:") -> {
                        dao.deleteConversation(ref.removePrefix("v:"))
                        dao.deleteListening(ref.removePrefix("v:"))
                        db.archive().deleteRecognitionTasks(ref.removePrefix("v:"))
                        db.archive().deleteSummary(ref.removePrefix("v:"))
                    }
                }
            }
        }
    }

    fun saveDimension(dimension: MemoryDimension, existing: Boolean) {
        require(dimension.profile in listOf("user", "companion"))
        require(listOf(dimension.mode, dimension.rulesMode).all { it in listOf(DOCUMENT, DAILY) })
        require(dimension.name.isNotBlank() && dimension.name.length <= 60)
        require(dimension.criteria.isNotBlank() && dimension.criteria.length <= 3000)
        if (existing) dao.updateDimension(dimension) else dao.insertDimension(dimension)
    }

    fun history(id: String) = dao.revisions(id)

    fun prepare(dimension: MemoryDimension, refs: Set<String>): MemoryInput {
        require(refs.size in 1..30) { "每次请选择 1 至 30 份材料。" }
        val sources = refs.map { requireNotNull(material(it)) { "所选材料已不可用。" } }
            .sortedWith(compareBy({ it.header.day }, { it.header.title }))
        val day = revisionDay(if (dimension.rulesMode == DAILY) DAILY else dimension.mode, sources.map { it.header.day })
        return db.runInTransaction(Callable {
            require(dao.dimension(dimension.id) == dimension) { "维度设置已更新，请重新选择。" }
            MemoryInput(
                dimension, day, sources,
                dao.latest(dimension.id, 2, if (dimension.mode == DAILY) day else ""),
                dao.latest(dimension.id, 3, if (dimension.rulesMode == DAILY) day else ""),
            )
        })
    }

    fun publish(draft: MemoryDraft) {
        val (input, summary, rules) = draft
        require(summary.isNotBlank() && summary.length <= 16000 && rules.isNotBlank() && rules.length <= 16000)
        db.runInTransaction {
            val id = input.dimension.id
            check(dao.dimension(id) == input.dimension &&
                dao.latest(id, 2, input.summaryDay)?.version == input.previousSummary?.version &&
                dao.latest(id, 3, input.rulesDay)?.version == input.previousRules?.version) {
                "维度或文档版本已变化，请重新提炼。"
            }
            val savedAt = System.currentTimeMillis()
            val refs = input.raw.map { it.header.ref }
            check(refs.all { material(it) != null }) { "原文已删除，请重新选择资料并提炼。" }
            fun revision(layer: Int, day: String, old: MemoryRevision?, markdown: String, inherited: List<String>) =
                MemoryRevision(
                    id, layer, day, (old?.version ?: 0) + 1, markdown,
                    (old?.sourceRefs.orEmpty().lineSequence().filter(String::isNotBlank).toList() + inherited + refs)
                        .distinct().joinToString("\n"),
                    savedAt,
                )
            dao.saveRevision(revision(2, input.summaryDay, input.previousSummary, summary, emptyList()))
            val inherited = input.previousSummary?.sourceRefs.orEmpty().lines().filter(String::isNotBlank)
            dao.saveRevision(revision(3, input.rulesDay, input.previousRules, rules, inherited))
        }
    }
}
