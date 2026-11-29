package app.abrain.archive

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import app.abrain.recording.SAMPLE_RATE
import kotlinx.coroutines.*
import java.io.IOException

internal object ArchivePlaybackOwner {
    private var active: Job? = null
    @Synchronized fun claim(job: Job): Job? = active.also { active = job }
    @Synchronized fun release(job: Job) { if (active === job) active = null }
    suspend fun stop() {
        val previous = synchronized(this) { active.also { active = null } }
        previous?.cancelAndJoin()
    }
}

internal suspend fun playArchive(
    archive: ArchiveRepository,
    sessionId: String,
    isPaused: () -> Boolean,
    position: (Long) -> Unit,
    onDamagedSegment: () -> Unit,
    startAtMs: Long = 0,
    endAtMs: Long? = null,
) {
    val job = currentCoroutineContext()[Job]!!
    val previous = ArchivePlaybackOwner.claim(job)
    if (previous !== job) previous?.cancelAndJoin()
    try {
        currentCoroutineContext().ensureActive()
        playAudio(archive, sessionId, isPaused, position, onDamagedSegment, startAtMs, endAtMs)
    } finally { ArchivePlaybackOwner.release(job) }
}

private suspend fun playAudio(
    archive: ArchiveRepository, sessionId: String, isPaused: () -> Boolean,
    position: (Long) -> Unit, onDamagedSegment: () -> Unit, startAtMs: Long, endAtMs: Long?,
) {
    val imported = archive.importedAudio(sessionId)
    check(imported == null || imported.decoded) { "手机暂不能解码此音频，请导出原音频回听。" }
    val segments = archive.segments(sessionId).filter {
        it.startMs + it.frames * 1000L / SAMPLE_RATE > startAtMs && (endAtMs == null || it.startMs < endAtMs)
    }
    check(segments.isNotEmpty()) { "这段音频暂时无法在手机回听，可导出原音频。" }
    val format = AudioFormat.Builder().setSampleRate(SAMPLE_RATE)
        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).setEncoding(AudioFormat.ENCODING_PCM_16BIT).build()
    val buffer = AudioTrack.getMinBufferSize(SAMPLE_RATE, format.channelMask, format.encoding)
    if (buffer <= 0) throw IOException("设备不支持回放格式")
    val track = AudioTrack.Builder().setAudioAttributes(AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
        .setAudioFormat(format).setBufferSizeInBytes(buffer * 2).setTransferMode(AudioTrack.MODE_STREAM).build()
    data class Played(val firstFrame: Long, val frames: Int, val localMs: Long)
    val timeline = mutableListOf<Played>()
    var framesWritten = 0L
    fun updatePosition() {
        val head = track.playbackHeadPosition.toUInt().toLong()
        val span = timeline.lastOrNull { head >= it.firstFrame } ?: return
        position(span.localMs + (head - span.firstFrame).coerceAtMost(span.frames.toLong()) * 1000 / SAMPLE_RATE)
    }
    try {
        track.play()
        for (segment in segments) {
            currentCoroutineContext().ensureActive()
            val pcm = try { archive.read(segment) } catch (_: Exception) { onDamagedSegment(); continue }
            val skipFrames = ((startAtMs - segment.startMs).coerceAtLeast(0) * SAMPLE_RATE / 1000)
                .coerceAtMost(segment.frames.toLong()).toInt()
            val finalFrame = if (endAtMs == null) segment.frames else
                ((endAtMs - segment.startMs).coerceAtLeast(0) * SAMPLE_RATE / 1000)
                    .coerceAtMost(segment.frames.toLong()).toInt()
            if (finalFrame <= skipFrames) continue
            timeline += Played(framesWritten, finalFrame - skipFrames, segment.startMs + skipFrames * 1000L / SAMPLE_RATE)
            var offset = skipFrames * 2
            while (offset < finalFrame * 2) {
                currentCoroutineContext().ensureActive()
                track.followPause(isPaused)
                val count = track.write(pcm, offset, finalFrame * 2 - offset, AudioTrack.WRITE_NON_BLOCKING)
                if (count < 0) throw IOException("设备无法播放录音")
                offset += count
                updatePosition()
                if (count == 0) delay(15)
            }
            framesWritten += finalFrame - skipFrames
        }
        while (track.playbackHeadPosition.toUInt().toLong() < framesWritten) {
            track.followPause(isPaused)
            updatePosition()
            delay(30)
        }
        updatePosition()
    } finally { track.release() }
}

private suspend fun AudioTrack.followPause(isPaused: () -> Boolean) {
    if (!isPaused()) return
    pause()
    while (isPaused()) delay(30)
    play()
}
