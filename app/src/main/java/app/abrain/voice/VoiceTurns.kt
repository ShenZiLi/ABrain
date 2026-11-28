package app.abrain.voice

internal class VoiceReply(val id: String) {
    val audio = ArrayDeque<ByteArray>()
    var text = ""
    var status: String? = null
    var written = 0L
    var offset = 0
    var buffered = 0
    var cancelConfirmationUntil = 0L

    fun drained(played: Long, now: Long): Boolean =
        status != null && audio.isEmpty() && played >= written && now >= cancelConfirmationUntil
}

internal class VoiceTurns {
    private val replies = linkedMapOf<String, VoiceReply>()
    private var candidate: Pair<String, String>? = null
    val head get() = replies.values.firstOrNull()
    val active get() = replies.isNotEmpty()

    fun add(id: String) {
        replies.getOrPut(id) { VoiceReply(id) }
    }

    operator fun get(id: String): VoiceReply? = replies[id]

    fun remove(reply: VoiceReply) {
        replies.remove(reply.id)
        if (candidate?.second == reply.id) candidate = null
    }

    fun heardSpeech(itemId: String) {
        candidate = head?.let { itemId to it.id }
    }

    fun confirmedSpeech(itemId: String): VoiceReply? {
        val speech = candidate ?: return null
        if (speech.first != itemId) return null
        candidate = null
        return replies[speech.second]
    }

    fun clearSpeech() {
        candidate = null
    }

    fun anotherReplyGenerating(reply: VoiceReply): Boolean =
        replies.values.any { it !== reply && it.status == null }
}
