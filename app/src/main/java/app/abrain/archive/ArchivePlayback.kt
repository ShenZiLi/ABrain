package app.abrain.archive

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import app.abrain.recording.SAMPLE_RATE
import java.io.IOException
import kotlinx.coroutines.delay

internal suspend fun playArchive(
    archive: ArchiveRepository,
    sessionId: String,
    isPaused: () -> Boolean,
    position: (Long) -> Unit,
    onDamagedSegment: () -> Unit,
) {
    val segments = archive.segments(sessionId)
    if (segments.isEmpty()) return
    val format = AudioFormat.Builder()
        .setSampleRate(SAMPLE_RATE)
        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
        .build()
    val buffer = AudioTrack.getMinBufferSize(SAMPLE_RATE, format.channelMask, format.encoding)
    if (buffer <= 0) throw IOException("设备不支持回放格式")
    val track = AudioTrack.Builder()
        .setAudioAttributes(
            AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build(),
        )
        .setAudioFormat(format)
        .setBufferSizeInBytes(buffer * 2)
        .setTransferMode(AudioTrack.MODE_STREAM)
        .build()

    try {
        track.play()
        var framesWritten = 0L
        for (segment in segments) {
            val pcm = try {
                archive.read(segment)
            } catch (_: Exception) {
                onDamagedSegment()
                continue
            }
            position(segment.startMs)
            var offset = 0
            while (offset < pcm.size) {
                track.followPause(isPaused)
                val count = track.write(pcm, offset, pcm.size - offset, AudioTrack.WRITE_NON_BLOCKING)
                if (count < 0) throw IOException("设备无法播放录音")
                offset += count
                if (count == 0) delay(15)
            }
            framesWritten += segment.frames
        }
        while (track.playbackHeadPosition.toUInt().toLong() < framesWritten) {
            track.followPause(isPaused)
            delay(30)
        }
    } finally {
        track.release()
    }
}

private suspend fun AudioTrack.followPause(isPaused: () -> Boolean) {
    if (!isPaused()) return
    pause()
    while (isPaused()) delay(30)
    play()
}
