package app.abrain.recording

import java.nio.ByteBuffer
import java.nio.ByteOrder

internal const val SAMPLE_RATE = 16_000
private const val CHUNK_FRAMES = SAMPLE_RATE * 5

internal data class PcmChunk(val sequence: Int, val startMs: Long, val frames: Int, val bytes: ByteArray)

internal class RecordingSession(private val seal: (PcmChunk) -> Unit) {
    private val buffer = ShortArray(CHUNK_FRAMES)
    private var fill = 0
    private var sequence = 0
    private var framesSinceResume = 0L
    private var resumeAt = 0L
    private var active = false
    private var finished = false
    var framesCaptured = 0L
        private set
    val nextSampleMs get() = resumeAt + (framesSinceResume + fill) * 1000 / SAMPLE_RATE

    fun resume(atMs: Long) {
        if (active || finished) return
        framesSinceResume = 0
        resumeAt = atMs
        active = true
    }

    fun append(samples: ShortArray, frames: Int) {
        if (!active) return
        var offset = 0
        while (offset < frames) {
            val count = minOf(frames - offset, buffer.size - fill)
            samples.copyInto(buffer, fill, offset, offset + count)
            fill += count
            offset += count
            framesCaptured += count
            if (fill == buffer.size) flush()
        }
    }

    fun pause() {
        if (!active) return
        active = false
        flush()
    }

    fun finish(saveTail: Boolean = true) {
        if (finished) return
        finished = true
        active = false
        if (saveTail) flush()
        fill = 0
    }

    private fun flush() {
        if (fill == 0) return
        val pcm = ByteBuffer.allocate(fill * Short.SIZE_BYTES).order(ByteOrder.LITTLE_ENDIAN)
        pcm.asShortBuffer().put(buffer, 0, fill)
        seal(PcmChunk(sequence, resumeAt + framesSinceResume * 1_000 / SAMPLE_RATE, fill, pcm.array()))
        framesSinceResume += fill
        sequence++
        fill = 0
    }
}
