package app.abrain.voice

import app.abrain.archive.VoiceLine
import org.junit.Assert.*
import org.junit.Test

class CallCaptionsTest {
    private fun line(ordinal: Int, speaker: String, text: String) =
        VoiceLine("call", ordinal, speaker, text, false)

    @Test fun cameraNeverFallsBackToUserText() {
        assertNull(companionCaption(null))
        assertNull(companionCaption(CallState(lines = listOf(line(0, "你", "用户发言")))))
        val state = CallState(lines = listOf(line(0, "伴侣", "伴侣回答"), line(1, "你", "下一句用户发言")))
        assertEquals("伴侣回答", companionCaption(state))
        assertEquals("正在生成", companionCaption(state.copy(draft = "正在生成")))
        assertEquals("伴侣回答", companionCaption(state.copy(draft = "  ")))
    }

    @Test fun conversationRetainsOrderAndRoles() {
        val rows = conversationCaptions(CallState(lines = listOf(
            line(0, "你", "用户发言"), line(1, "伴侣", "伴侣回答"),
            line(2, "你", "继续"),
        ), draft = "正在回答"))
        assertEquals(listOf("用户发言", "伴侣回答", "继续", "正在回答"), rows.map { it.text })
        assertEquals(listOf(true, false, true, false), rows.map { it.user })
        assertEquals(rows.size, rows.map { it.key }.distinct().size)
    }

    @Test fun completingDraftDoesNotDuplicateAnAnswer() {
        val state = CallState(lines = listOf(line(0, "伴侣", "完成的回答")), draft = "完成的回答")
        assertEquals(1, conversationCaptions(state).size)
        assertEquals(conversationCaptions(state), conversationCaptions(state.copy(draft = "")))
        // Matching user words are a different role and must not swallow an answer.
        assertEquals(2, conversationCaptions(CallState(
            lines = listOf(line(0, "你", "你好")), draft = "你好",
        )).size)
    }
}
