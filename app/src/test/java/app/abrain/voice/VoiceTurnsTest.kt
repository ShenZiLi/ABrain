package app.abrain.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceTurnsTest {
    @Test
    fun speechStartAndUnrelatedCommitLeavePlaybackIntact() {
        val turns = VoiceTurns()
        turns.add("reply")
        val reply = turns.head
        turns.heardSpeech("sound")
        assertSame(reply, turns.head)
        assertNull(turns.confirmedSpeech("stale"))
        assertSame(reply, turns.head)
        assertSame(reply, turns.confirmedSpeech("sound"))
        assertNull(turns.confirmedSpeech("sound"))
    }

    @Test
    fun lateEventsCannotChangeTheNextReply() {
        val turns = VoiceTurns()
        turns.add("first")
        val first = checkNotNull(turns.head)
        turns.heardSpeech("user")
        turns.add("second")
        assertSame(first, turns.head)
        assertTrue(turns.anotherReplyGenerating(first))
        turns.remove(first)
        assertNull(turns["first"])
        assertNull(turns.confirmedSpeech("user"))
        assertEquals("second", turns.head?.id)
    }

    @Test
    fun modelCompletionStillWaitsForDevicePlayback() {
        val reply = VoiceReply("reply").apply { written = 100 }
        assertFalse(reply.drained(100, 0))
        reply.status = "completed"
        assertFalse(reply.drained(99, 0))
        reply.audio.addLast(byteArrayOf(0, 0))
        assertFalse(reply.drained(100, 0))
        reply.audio.clear()
        assertTrue(reply.drained(100, 0))
    }

    @Test
    fun upstreamCancellationLeavesTimeForSpeechConfirmation() {
        val reply = VoiceReply("reply").apply {
            status = "cancelled"
            cancelConfirmationUntil = 1_500
        }
        assertFalse(reply.drained(0, 1_499))
        assertTrue(reply.drained(0, 1_500))
    }
}
