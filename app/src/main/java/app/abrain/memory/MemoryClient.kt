package app.abrain.memory

import app.abrain.voice.validGateway
import java.util.concurrent.TimeUnit
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

private val client = OkHttpClient.Builder().callTimeout(85, TimeUnit.SECONDS)
    .followRedirects(false).followSslRedirects(false).build()

internal fun extractMemory(voiceEndpoint: String, token: String, input: MemoryInput): MemoryDraft {
    val sources = JSONArray()
    input.raw.forEach { source ->
        sources.put(JSONObject()
            .put("ref", source.header.ref)
            .put("title", source.header.title)
            .put("day", source.header.day)
            .put("raw", source.document))
    }
    val payload = JSONObject()
        .put("profile", input.dimension.profile).put("dimension", input.dimension.name)
        .put("mode", input.dimension.mode).put("rules_mode", input.dimension.rulesMode)
        .put("day", input.day).put("criteria", input.dimension.criteria)
        .put("previous_summary", input.previousSummary?.markdown.orEmpty())
        .put("previous_rules", input.previousRules?.markdown.orEmpty())
        .put("sources", sources)
    val body = callMemory(voiceEndpoint, token, "extract", payload)
    val summary = body.getString("summary")
    val rules = body.getString("rules")
    check(summary.isNotBlank() && summary.length <= 16000 && rules.isNotBlank() && rules.length <= 16000) {
        "百炼没有返回两层可用文档。"
    }
    return MemoryDraft(input, summary, rules)
}

internal fun suggestCriteria(voiceEndpoint: String, token: String, entry: MemoryDimension, intent: String): String {
    val payload = JSONObject()
        .put("profile", entry.profile).put("dimension", entry.name)
        .put("mode", entry.mode).put("rules_mode", entry.rulesMode).put("intent", intent)
    val criteria = callMemory(voiceEndpoint, token, "criteria", payload).getString("criteria")
    check(criteria.isNotBlank() && criteria.length <= 3000) { "百炼没有返回可用的规则草稿。" }
    return criteria
}

private fun callMemory(voiceEndpoint: String, token: String, operation: String, payload: JSONObject): JSONObject {
    require(validGateway(voiceEndpoint)) { "请输入有效的网关地址。" }
    val endpoint = voiceEndpoint.removeSuffix("/v1/voice")
        .replaceFirst("wss://", "https://").replaceFirst("ws://", "http://") + "/v1/memory/$operation"
    val encoded = payload.toString().encodeToByteArray()
    require(encoded.size <= 512 * 1024) { "所选材料过大，请减少本批材料。" }
    val request = Request.Builder().url(endpoint).header("Authorization", "Bearer $token")
        .post(encoded.toRequestBody("application/json; charset=utf-8".toMediaType())).build()
    return client.newCall(request).execute().use { response ->
        check(response.isSuccessful) {
            when (response.code) {
                401 -> "网关令牌无效。"
                413, 422 -> "网关拒绝了本批材料，请核对日期或减少文字量。"
                else -> "百炼提炼失败，请检查网关和模型权限。"
            }
        }
        JSONObject(checkNotNull(response.body).string())
    }
}
