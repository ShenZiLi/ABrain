package app.abrain.recording

import app.abrain.archive.ListeningLine
import app.abrain.archive.RecognitionTask
import org.json.JSONArray
import org.json.JSONObject

internal object MessageProtocol {
    fun command(taskId: String, action: String, input: JSONObject = JSONObject()): JSONObject =
        JSONObject().put("header", JSONObject().put("action", action).put("task_id", taskId).put("streaming", "duplex"))
            .put("payload", JSONObject().put("input", input))

    fun start(taskId: String, options: MessageOptions, format: String, recent: List<String>): JSONObject {
        val input = JSONObject().put("context", options.context(recent))
        return command(taskId, "run-task", input).put("payload", JSONObject().put("input", input)
            .put("task_group", "audio").put("task", "asr").put("function", "recognition")
            .put("model", MESSAGE_MODEL).put("parameters", options.parameters(format)))
    }

    fun line(sessionId: String, taskId: String, sentence: JSONObject, raw: JSONObject,
        project: (Long, Boolean) -> Long): ListeningLine {
        val words = sentence.optJSONArray("words") ?: JSONArray()
        val converted = JSONArray()
        for (index in 0 until words.length()) {
            val word = JSONObject(words.getJSONObject(index).toString())
            if (!word.isNull("begin_time")) word.put("begin_time", project(word.getLong("begin_time"), false))
            if (!word.isNull("end_time")) word.put("end_time", project(word.getLong("end_time"), true))
            converted.put(word)
        }
        return ListeningLine(sessionId, "$taskId:${sentence.getInt("sentence_id")}",
            project(sentence.optLong("begin_time"), false), sentence.optString("text"), "final",
            if (sentence.isNull("end_time")) null else project(sentence.getLong("end_time"), true),
            converted.toString(), raw.toString(), MESSAGE_MODEL)
    }

    fun usage(previous: RecognitionTask, event: JSONObject): RecognitionTask {
        val usage = event.optJSONObject("payload")?.optJSONObject("usage") ?: return previous
        return previous.copy(rawJson = event.toString(),
            duration = usage.optLong("duration", previous.duration),
            inputTokens = usage.optLong("input_tokens", previous.inputTokens),
            outputTokens = usage.optLong("output_tokens", previous.outputTokens),
            totalTokens = usage.optLong("total_tokens", previous.totalTokens),
            finished = event.optJSONObject("header")?.optString("event") == "task-finished")
    }
}
