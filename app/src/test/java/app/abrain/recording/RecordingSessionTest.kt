package app.abrain.recording

import org.junit.Assert.assertEquals
import org.junit.Test

class RecordingSessionTest {
    private val segments = mutableListOf<PcmChunk>()
    private val session = RecordingSession { segments.add(it) }

    @Test
    fun pauseSealsTailAndResumeKeepsGap() {
        session.resume(0)
        session.append(ShortArray(16_000), 16_000)
        session.pause()
        session.resume(3_000)
        session.append(ShortArray(16_000), 16_000)
        session.finish()

        assertEquals(listOf(0L, 3_000L), segments.map { it.startMs })
        assertEquals(listOf(0, 1), segments.map { it.sequence })
        assertEquals(listOf(16_000, 16_000), segments.map { it.frames })
    }

    @Test
    fun sealsAtFiveSecondsAndIgnoresInputAfterFinish() {
        session.resume(250)
        session.append(ShortArray(81_600), 81_600)
        assertEquals(80_000, segments.single().frames)
        session.finish()
        session.append(ShortArray(1), 1)
        session.resume(9_000)
        session.append(ShortArray(1), 1)
        session.finish()

        assertEquals(listOf(250L, 5_250L), segments.map { it.startMs })
        assertEquals(listOf(80_000, 1_600), segments.map { it.frames })
    }

    @Test
    fun duplicateResumeDoesNotResetTimelineAndDiscardKeepsSealedPrefix() {
        session.resume(0)
        session.append(ShortArray(10), 10)
        session.resume(500)
        session.append(ShortArray(80_000), 80_000)
        session.finish(saveTail = false)
        assertEquals(0L, segments.single().startMs)
        assertEquals(80_000, segments.single().frames)
    }
}
