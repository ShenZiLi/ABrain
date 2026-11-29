package app.abrain.recording

import app.abrain.archive.ListeningLine
import app.abrain.archive.RecognitionTask
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class MessageProtocolTest {
    @Test fun requestContainsAllOptionsAndUsesMessageTaskProtocol() {
        val options = MessageOptions(polish = true, keepDialect = true, farField = true, silenceMs = 1200,
            noise = .2, languages = listOf("zh", "en"), vocabularyId = "vocab-id",
            terms = listOf(RecognitionTerm("祺元", 50), RecognitionTerm("洛柯", 4)), background = "项目是祺元。")
        val request = MessageProtocol.start("task", options, "pcm", listOf("同事叫洛柯。"))
        assertEquals("run-task", request.getJSONObject("header").getString("action"))
        val payload = request.getJSONObject("payload")
        assertEquals(MESSAGE_MODEL, payload.getString("model"))
        val parameters = payload.getJSONObject("parameters")
        assertEquals(16000, parameters.getInt("sample_rate"))
        assertTrue(parameters.getBoolean("intermediate_result_enabled"))
        assertTrue(parameters.getBoolean("heartbeat"))
        assertTrue(parameters.getBoolean("disfluency_removal_enabled"))
        assertEquals("far_field_meeting_16k", parameters.getString("vad_model"))
        assertEquals(50, parameters.getJSONObject("vocabulary").getInt("祺元"))
        assertEquals("vocab-id", parameters.getString("vocabulary_id"))
        assertEquals(2, parameters.getJSONArray("language_hints").length())
        assertEquals(2, payload.getJSONObject("input").getJSONArray("context").length())
        assertEquals(options, MessageOptions.from(options.json()))
    }

    @Test fun contextPreservesBackgroundAndBoundsRecentTurns() {
        val options = MessageOptions(background = "项目背景", referenceReply = "参考回复")
        val context = options.context((1..10).map { "第$it 句".repeat(200) })
        assertEquals(6, context.length()) // five user messages and one assistant
        assertEquals("user", context.getJSONObject(0).getString("role"))
        assertEquals("assistant", context.getJSONObject(1).getString("role"))
        assertEquals(400, context.getJSONObject(2).getJSONArray("content").getJSONObject(0).getString("text").length)
        assertEquals(0, options.copy(contextEnabled = false).context(listOf("private")).length())
    }

    @Test fun invalidVocabularyAndLanguageLimitsAreRejected() {
        assertThrows(IllegalArgumentException::class.java) { MessageOptions(terms = List(51) { RecognitionTerm("name$it", 50) }).validate() }
        assertThrows(IllegalArgumentException::class.java) { MessageOptions(terms = listOf(RecognitionTerm("same"), RecognitionTerm("same"))).validate() }
        assertThrows(IllegalArgumentException::class.java) { MessageOptions(languages = listOf("zh","en","ja","ko","fr")).validate() }
        assertThrows(IllegalArgumentException::class.java) { MessageOptions(noise = Double.NaN).validate() }
        assertThrows(IllegalArgumentException::class.java) { MessageOptions(silenceMs = 199).validate() }
        MessageOptions(terms = List(50) { RecognitionTerm("name$it", 50) }).validate()
    }

    @Test fun taskTimesRemainCorrectAcrossRecordingPausesAndGapBoundaries() {
        val timeline = AudioTimeMap()
        timeline.append(16000, 0)
        timeline.append(16000, 5000)
        assertEquals(500L, timeline.project(500))
        assertEquals(5500L, timeline.project(1500))
        assertEquals(1000L, timeline.project(1000, true))
        assertEquals(5000L, timeline.project(1000))
        val sentence = JSONObject("""{"sentence_id":2,"begin_time":1200,"end_time":1700,"text":"项目。","words":[{"text":"项目","punctuation":"。","begin_time":1200,"end_time":1700,"fixed":true}]}""")
        val line = MessageProtocol.line("session", "task", sentence, JSONObject().put("payload", sentence)) { t, end -> timeline.project(t, end) }
        assertEquals(5200L, line.offsetMs)
        assertEquals(5700L, line.endMs)
        val word = line.timedWords().single()
        assertEquals(5200L, word.startMs)
        assertEquals("。", word.punctuation)
        assertTrue(word.fixed)
        assertEquals(1200, JSONObject(line.rawJson).getJSONObject("payload").getInt("begin_time"))
    }

    @Test fun cumulativeUsageReplacesPreviousValuesInsteadOfBeingSummed() {
        val initial = RecognitionTask("task", "session", MESSAGE_MODEL, "{}", "", 0, 0, 0, 0, false)
        fun event(count: Int, finished: Boolean) = JSONObject().put("header", JSONObject().put("event", if (finished) "task-finished" else "result-generated"))
            .put("payload", JSONObject().put("usage", JSONObject().put("input_tokens", count).put("output_tokens", 3).put("total_tokens", count + 3)))
        val middle = MessageProtocol.usage(initial, event(10, false))
        val final = MessageProtocol.usage(middle, event(20, true))
        assertEquals(20L, final.inputTokens)
        assertEquals(23L, final.totalTokens)
        assertTrue(final.finished)
        assertEquals(final, MessageProtocol.usage(final, event(20, true)))
    }

    @Test fun srtAndJsonKeepExactTimesAndLegacyRecordsDoNotInventThem() {
        val line = ListeningLine("session","task:1",1500,"你好","final",2500,"[]","{}",MESSAGE_MODEL)
        assertEquals("1\n00:00:01,500 --> 00:00:02,500\n你好\n", exportTranscript("srt", listOf(line), emptyList(), null))
        val raw = JSONObject(exportTranscript("json", listOf(line), emptyList(), null))
        assertEquals(1500, raw.getJSONArray("lines").getJSONObject(0).getInt("begin_time"))
        assertThrows(IllegalArgumentException::class.java) {
            exportTranscript("srt", listOf(line.copy(model = "", endMs = null)), emptyList(), null)
        }
    }
}
