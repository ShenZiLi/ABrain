package app.abrain.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CallDisplayTest {
    @Test
    fun defaultShowsPortraitUntilSubtitlesAreEnabled() {
        assertEquals(CallDisplayMode.PORTRAIT, CallDisplayMode.Default)
        assertFalse(CallDisplayMode.Default.showsSubtitles)
        assertTrue(CallDisplayMode.Default.showsPortrait)
    }

    @Test
    fun toggleIsInvolution() {
        val start = CallDisplayMode.Default
        assertNotEquals(start, start.toggle())
        assertEquals(start, start.toggle().toggle())
    }

    @Test
    fun panesAreMutuallyExclusive() {
        CallDisplayMode.entries.forEach { mode ->
            assertTrue(mode.showsPortrait != mode.showsSubtitles)
            assertEquals(1, listOf(mode.showsPortrait, mode.showsSubtitles).count { it })
        }
    }

    @Test
    fun toggleFlipsExactlyOnePane() {
        val subtitles = CallDisplayMode.SUBTITLES
        assertTrue(subtitles.showsSubtitles)
        assertFalse(subtitles.showsPortrait)
        val portrait = subtitles.toggle()
        assertTrue(portrait.showsPortrait)
        assertFalse(portrait.showsSubtitles)
    }
}
