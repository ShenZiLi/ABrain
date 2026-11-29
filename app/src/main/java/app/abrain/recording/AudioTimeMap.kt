package app.abrain.recording

internal data class AudioSpan(val sentStartMs: Long, val durationMs: Long, val localStartMs: Long)

/** Converts model task time into the recording timeline, including pauses and network gaps. */
internal class AudioTimeMap {
    private val spans = mutableListOf<AudioSpan>()
    private var sentFrames = 0L
    fun append(frames: Int, localStartMs: Long) {
        val start = sentFrames * 1000 / SAMPLE_RATE
        val end = (sentFrames + frames) * 1000 / SAMPLE_RATE
        val previous = spans.lastOrNull()
        if (previous != null && previous.sentStartMs + previous.durationMs == start &&
            previous.localStartMs + previous.durationMs == localStartMs) {
            spans[spans.lastIndex] = previous.copy(durationMs = end - previous.sentStartMs)
        } else spans += AudioSpan(start, end - start, localStartMs)
        sentFrames += frames
    }
    fun project(timeMs: Long, endBoundary: Boolean = false): Long {
        if (spans.isEmpty()) return timeMs
        val boundary = if (endBoundary) spans.firstOrNull {
            timeMs > it.sentStartMs && timeMs <= it.sentStartMs + it.durationMs
        } else null
        val span = boundary ?: spans.lastOrNull { it.sentStartMs <= timeMs } ?: spans.first()
        return span.localStartMs + (timeMs - span.sentStartMs).coerceIn(0, span.durationMs)
    }
    fun clear() { spans.clear(); sentFrames = 0 }
}

internal data class TimedWord(val text: String, val punctuation: String, val startMs: Long, val endMs: Long, val fixed: Boolean)
