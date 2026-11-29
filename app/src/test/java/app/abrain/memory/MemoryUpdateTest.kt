package app.abrain.memory

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class MemoryUpdateTest {
    @Test
    fun recentUsesImportTimeAndSessionTimeInsteadOfMaterialDate() {
        val older = SourceHeader("v:old", "实时对话", "2026-11-29", 100)
        val imported = SourceHeader("d:recent", "旧日记", "2020-01-01", 300)
        val sameTime = SourceHeader("v:new", "实时对话", "2026-11-29", 300)
        assertEquals(
            listOf(sameTime, imported, older),
            recentSources(listOf(older, imported, sameTime)),
        )
    }

    @Test
    fun conversationKeepsExactTimestampOutsideTitle() {
        val header = conversationHeader(app.abrain.archive.Session("id", 1795900200123, "complete", kind = "voice"))
        assertEquals(1795900200123, header.createdAt)
        assertEquals("实时对话", header.title)
        assertEquals(true, header.conversation)
    }
    @Test
    fun snapshotAcceptsMultipleDatesAndUsesAnUndatedVersion() {
        assertEquals("", revisionDay(DOCUMENT, listOf("2026-11-27", "2026-11-28")))
    }

    @Test
    fun dailyUsesTheMaterialsDateAndRejectsMixedDates() {
        assertEquals("2026-11-28", revisionDay(DAILY, listOf("2026-11-28", "2026-11-28")))
        assertThrows(IllegalArgumentException::class.java) {
            revisionDay(DAILY, listOf("2026-11-27", "2026-11-28"))
        }
    }

    @Test
    fun layersCanUseDifferentUpdateModes() {
        val dimension = MemoryDimension("test", "user", "项目决策", DOCUMENT, DAILY, "我的规则")
        val input = MemoryInput(dimension, "2026-11-28", emptyList(), null, null)
        assertEquals("", input.summaryDay)
        assertEquals("2026-11-28", input.rulesDay)
        val reverse = input.copy(dimension = dimension.copy(mode = DAILY, rulesMode = DOCUMENT))
        assertEquals("2026-11-28", reverse.summaryDay)
        assertEquals("", reverse.rulesDay)
    }
}
