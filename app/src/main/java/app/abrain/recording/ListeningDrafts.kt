package app.abrain.recording

/** A completed item cannot be reopened by a delayed partial or emitted twice. */
internal class ListeningDrafts {
    val pending = linkedMapOf<String, String>()
    private val completed = mutableSetOf<String>()
    val preview get() = pending.values.joinToString("\n")

    fun update(key: String, prefix: String, suffix: String): Boolean {
        if (key in completed) return false
        pending[key] = (prefix + suffix).take(20_000)
        return true
    }

    fun complete(key: String): Boolean {
        if (!completed.add(key)) return false
        pending.remove(key)
        return true
    }

    fun clear() { pending.clear() }
}
