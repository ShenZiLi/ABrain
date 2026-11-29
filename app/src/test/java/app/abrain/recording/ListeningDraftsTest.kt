package app.abrain.recording

import org.junit.Assert.*
import org.junit.Test

class ListeningDraftsTest {
    @Test fun partialReplacesTheSentenceInsteadOfAppendingDuplicatePrefixes() {
        val drafts = ListeningDrafts()
        drafts.update("one", "", "今天")
        drafts.update("one", "今天", "天气不错")
        assertEquals("今天天气不错", drafts.preview)
    }

    @Test fun delayedPartialsAndDuplicateFinalsCannotReopenACompletedSentence() {
        val drafts = ListeningDrafts()
        drafts.update("one", "", "你好")
        assertTrue(drafts.complete("one"))
        assertFalse(drafts.complete("one"))
        assertFalse(drafts.update("one", "", "旧字幕"))
        assertEquals("", drafts.preview)
    }

    @Test fun finishingOneSentenceRetainsOtherUnconfirmedSentences() {
        val drafts = ListeningDrafts()
        drafts.update("one", "", "第一句")
        drafts.update("two", "", "第二句")
        drafts.complete("one")
        assertEquals(mapOf("two" to "第二句"), drafts.pending)
    }
}
