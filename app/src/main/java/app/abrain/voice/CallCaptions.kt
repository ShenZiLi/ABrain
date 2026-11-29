package app.abrain.voice

internal data class CallCaption(
    val key: String,
    val text: String,
    val user: Boolean,
)

/** The camera caption must never fall back to a user's transcription. */
internal fun companionCaption(state: CallState?): String? =
    state?.draft?.takeIf { it.isNotBlank() }
        ?: state?.lines?.lastOrNull { it.speaker == "伴侣" && it.text.isNotBlank() }?.text

internal fun conversationCaptions(state: CallState): List<CallCaption> {
    val captions = state.lines.filter { it.text.isNotBlank() }.map {
        CallCaption("line-${it.ordinal}", it.text, it.speaker == "你")
    }
    val draft = state.draft.takeIf { it.isNotBlank() } ?: return captions
    // Saving a completed answer and clearing its draft are consecutive state updates.
    // Do not show the same answer twice during that handoff.
    val last = captions.lastOrNull()
    return if (last?.user == false && last.text == draft) captions
        else captions + CallCaption("draft", draft, false)
}
