package app.abrain.recording

import org.json.JSONArray
import org.json.JSONObject

internal const val MESSAGE_MODEL = "qwen-audio-3.1-asr-flash-message"

internal data class RecognitionTerm(val text: String, val weight: Int = 3)

internal data class MessageOptions(
    val intermediate: Boolean = true,
    val polish: Boolean = false,
    val keepDialect: Boolean = true,
    val farField: Boolean = false,
    val silenceMs: Int = 800,
    val noise: Double = 0.0,
    val heartbeat: Boolean = true,
    val languages: List<String> = emptyList(),
    val vocabularyId: String = "",
    val terms: List<RecognitionTerm> = emptyList(),
    val background: String = "",
    val referenceReply: String = "",
    val contextEnabled: Boolean = true,
) {
    fun validate() {
        require(silenceMs in 200..6000) { "断句时间须为 200–6000 毫秒。" }
        require(noise.isFinite() && noise in -1.0..1.0) { "噪声阈值须为 -1 到 1。" }
        require(languages.size <= 4 && languages.distinct().size == languages.size &&
            languages.all { it in messageLanguages }) { "最多选择 4 种受支持的语言。" }
        require(terms.size <= 2000 && terms.count { it.weight == 50 } <= 50) { "热词最多 2000 个，超级热词最多 50 个。" }
        require(terms.all { it.text.isNotBlank() && (it.weight in 1..5 || it.weight == 50) }) { "热词权重须为 1–5 或 50。" }
        require(terms.map { it.text.trim() }.distinct().size == terms.size) { "热词不能重复。" }
        require(background.length + referenceReply.length <= 400) { "识别背景和参考回复合计最多 400 字。" }
        require(referenceReply.isBlank() || background.isNotBlank()) { "填写参考回复时，请同时填写对应的识别背景。" }
    }

    fun json(): JSONObject = JSONObject()
        .put("intermediate", intermediate).put("polish", polish).put("keepDialect", keepDialect)
        .put("farField", farField).put("silenceMs", silenceMs).put("noise", noise)
        .put("heartbeat", heartbeat).put("languages", JSONArray(languages))
        .put("vocabularyId", vocabularyId).put("background", background)
        .put("referenceReply", referenceReply).put("contextEnabled", contextEnabled)
        .put("terms", JSONArray().apply { terms.forEach { put(JSONObject().put("text", it.text).put("weight", it.weight)) } })

    fun parameters(format: String = "pcm"): JSONObject {
        validate()
        return JSONObject().put("format", format).put("sample_rate", 16000)
            .put("intermediate_result_enabled", intermediate).put("disfluency_removal_enabled", polish)
            .put("keep_dialect", keepDialect)
            .put("vad_model", if (farField) "far_field_meeting_16k" else "near_meeting_16k")
            .put("max_sentence_silence", silenceMs).put("speech_noise_threshold", noise)
            .put("heartbeat", heartbeat).apply {
                if (languages.isNotEmpty()) put("language_hints", JSONArray(languages))
                if (vocabularyId.isNotBlank()) put("vocabulary_id", vocabularyId.trim())
                if (terms.isNotEmpty()) put("vocabulary", JSONObject().apply { terms.forEach { put(it.text.trim(), it.weight) } })
            }
    }

    fun context(recent: List<String>): JSONArray {
        val result = JSONArray()
        if (!contextEnabled) return result
        fun add(role: String, type: String, text: String) {
            if (text.isNotBlank()) result.put(JSONObject().put("role", role)
                .put("content", JSONArray().put(JSONObject().put("type", type).put("text", text))))
        }
        add("user", "input_text", background.take(400))
        if (background.isNotBlank()) add("assistant", "text", referenceReply.take((400 - background.length).coerceAtLeast(0)))
        recent.takeLast(if (background.isBlank()) 5 else 4).forEach { add("user", "input_text", it.take(400)) }
        return result
    }

    companion object {
        fun from(json: JSONObject): MessageOptions {
            val words = json.optJSONArray("terms") ?: JSONArray()
            val languages = json.optJSONArray("languages") ?: JSONArray()
            return MessageOptions(
                json.optBoolean("intermediate", true), json.optBoolean("polish", false),
                json.optBoolean("keepDialect", true), json.optBoolean("farField", false),
                json.optInt("silenceMs", 800), json.optDouble("noise", 0.0), json.optBoolean("heartbeat", true),
                List(languages.length()) { languages.getString(it) }, json.optString("vocabularyId"),
                List(words.length()) { val row = words.getJSONObject(it); RecognitionTerm(row.getString("text"), row.getInt("weight")) },
                json.optString("background"), json.optString("referenceReply"), json.optBoolean("contextEnabled", true),
            ).also { it.validate() }
        }
    }
}

internal val messageLanguages = linkedMapOf(
    "zh" to "中文", "en" to "英语", "ja" to "日语", "ko" to "韩语", "vi" to "越南语",
    "th" to "泰语", "id" to "印尼语", "ms" to "马来语", "tl" to "菲律宾语", "hi" to "印地语",
    "ar" to "阿拉伯语", "fr" to "法语", "de" to "德语", "es" to "西班牙语", "pt" to "葡萄牙语",
    "ru" to "俄语", "it" to "意大利语", "nl" to "荷兰语", "sv" to "瑞典语", "da" to "丹麦语",
    "fi" to "芬兰语", "no" to "挪威语", "el" to "希腊语", "pl" to "波兰语", "cs" to "捷克语",
    "hu" to "匈牙利语", "ro" to "罗马尼亚语", "bg" to "保加利亚语", "hr" to "克罗地亚语", "sk" to "斯洛伐克语",
)
