package app.abrain.recording

import app.abrain.archive.ListeningLine
import app.abrain.archive.ListeningSummary
import app.abrain.archive.RecognitionTask
import org.json.JSONArray
import org.json.JSONObject

internal fun ListeningLine.timedWords(): List<TimedWord> = runCatching {
    val rows = JSONArray(wordsJson)
    List(rows.length()) { index ->
        val word = rows.getJSONObject(index)
        TimedWord(word.optString("text"), word.optString("punctuation"),
            if (word.isNull("begin_time")) -1 else word.getLong("begin_time"),
            if (word.isNull("end_time")) -1 else word.getLong("end_time"), word.optBoolean("fixed"))
    }
}.getOrDefault(emptyList())

internal fun exportTranscript(format: String, lines: List<ListeningLine>, tasks: List<RecognitionTask>, summary: ListeningSummary?): String {
    val ordered = lines.sortedBy { it.offsetMs }
    return when (format) {
        "json" -> JSONObject().put("model", tasks.firstOrNull()?.model.orEmpty())
            .put("summary", summary?.markdown.orEmpty()).put("summary_status", summary?.status.orEmpty())
            .put("lines", JSONArray().apply { ordered.forEach { line ->
                put(JSONObject().put("item_key", line.itemKey).put("begin_time", line.offsetMs)
                    .put("end_time", line.endMs ?: JSONObject.NULL).put("text", line.text)
                    .put("status", line.status).put("model", line.model)
                    .put("words", JSONArray(line.wordsJson))
                    .put("raw", if (line.rawJson.isBlank()) JSONObject.NULL else JSONObject(line.rawJson)))
            } }).put("tasks", JSONArray().apply { tasks.forEach { task ->
                put(JSONObject().put("task_id", task.taskId).put("model", task.model)
                    .put("options", JSONObject(task.optionsJson)).put("input_tokens", task.inputTokens)
                    .put("output_tokens", task.outputTokens).put("total_tokens", task.totalTokens)
                    .put("duration", task.duration).put("finished", task.finished)
                    .put("raw", if (task.rawJson.isBlank()) JSONObject.NULL else JSONObject(task.rawJson)))
            } }).toString(2)
        "srt" -> {
            val timed = ordered.filter { it.status == "final" && it.model == MESSAGE_MODEL && it.endMs != null && it.endMs > it.offsetMs }
            require(timed.isNotEmpty()) { "这份记录没有模型返回的句子起止时间，无法导出精确 SRT。" }
            timed.mapIndexed { index, line ->
                "${index + 1}\n${srtTime(line.offsetMs)} --> ${srtTime(line.endMs!!)}\n${line.text}\n"
            }.joinToString("\n")
        }
        else -> buildString {
            ordered.forEach { append("[" + subtitleClock(it.offsetMs) + "] ")
                if (it.status != "final") append(if (it.status == "gap") "〔字幕缺失〕" else "〔未确认〕")
                appendLine(it.text); appendLine()
            }
            if (!summary?.markdown.isNullOrBlank()) { appendLine("摘要"); append(summary?.markdown) }
        }
    }
}

internal fun srtTime(timeMs: Long): String {
    val ms = timeMs.coerceAtLeast(0)
    return "%02d:%02d:%02d,%03d".format(java.util.Locale.ROOT, ms / 3600000, ms / 60000 % 60, ms / 1000 % 60, ms % 1000)
}
