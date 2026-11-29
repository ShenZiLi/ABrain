package app.abrain.archive

import app.abrain.recording.SAMPLE_RATE
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Preserves recording timeline gaps so exported SRT and word times align with the WAV. */
internal fun exportRecordingWav(archive: ArchiveRepository, id: String, output: OutputStream) {
    val segments = archive.segments(id)
    require(segments.isNotEmpty()) { "没有可导出的本机 PCM 片段。" }
    val frames = segments.maxOf { it.startMs * SAMPLE_RATE / 1000 + it.frames }
    val bytes = frames * 2
    require(bytes + 36 <= 0xffffffffL) { "录音超过 WAV 文件格式支持的大小。" }
    val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
    header.put("RIFF".encodeToByteArray()).putInt((bytes + 36).toInt()).put("WAVEfmt ".encodeToByteArray())
        .putInt(16).putShort(1).putShort(1).putInt(SAMPLE_RATE).putInt(SAMPLE_RATE * 2)
        .putShort(2).putShort(16).put("data".encodeToByteArray()).putInt(bytes.toInt())
    output.write(header.array())
    var cursor = 0L
    val silence = ByteArray(32 * 1024)
    for (segment in segments) {
        val start = segment.startMs * SAMPLE_RATE / 1000
        var gapBytes = (start - cursor).coerceAtLeast(0) * 2
        while (gapBytes > 0) {
            val count = minOf(gapBytes, silence.size.toLong()).toInt()
            output.write(silence, 0, count)
            gapBytes -= count
        }
        val pcm = archive.read(segment)
        val skip = ((cursor - start).coerceAtLeast(0) * 2).coerceAtMost(pcm.size.toLong()).toInt()
        output.write(pcm, skip, pcm.size - skip)
        cursor = maxOf(cursor, start + segment.frames)
    }
}
