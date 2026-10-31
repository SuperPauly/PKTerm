package com.example.ui.terminal

import com.example.data.ssh.TranscriptEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PrettyPrintLoggingTest {

    @Test
    fun testParseHttpErrorLine() {
        val raw = "█   Error: Provider request failed with HTTP 502"
        val entry = TranscriptEntry(timestamp = 1700000000000L, text = raw)
        val item = LogPrettyPrinter.parse(1, entry)

        assertEquals(LogCategory.ERROR, item.category)
        assertEquals("HTTP 502", item.httpStatus)
        assertEquals("Error: Provider request failed with HTTP 502", item.cleanedText)
    }

    @Test
    fun testParseAiAgentToolCommands() {
        val raw = "+ 4 commands, 2 thoughts, 5 tools"
        val entry = TranscriptEntry(timestamp = 1700000000000L, text = raw)
        val item = LogPrettyPrinter.parse(2, entry)

        assertEquals(LogCategory.AI_AGENT, item.category)
        assertEquals("+ 4 commands, 2 thoughts, 5 tools", item.cleanedText)
    }

    @Test
    fun testParseModelSwitchLine() {
        val raw = "Switched model to oneprovider/gpt-6.1-sol (medium)"
        val entry = TranscriptEntry(timestamp = 1700000000000L, text = raw)
        val item = LogPrettyPrinter.parse(3, entry)

        assertEquals(LogCategory.AI_AGENT, item.category)
        assertNotNull(item.modelTag)
        assertTrue(item.modelTag!!.contains("gpt-6.1-sol"))
    }

    @Test
    fun testParseBuildMetrics() {
        val raw = "Build · oneprovider/gpt-6-sol · 7m 27s"
        val entry = TranscriptEntry(timestamp = 1700000000000L, text = raw)
        val item = LogPrettyPrinter.parse(4, entry)

        assertEquals(LogCategory.METRICS, item.category)
        assertNotNull(item.durationOrMetric)
        assertEquals("7m 27s", item.durationOrMetric)
    }

    @Test
    fun testParseTpsMetrics() {
        val raw = "TPS - | AVG 118 | TTFT 1.2s"
        val entry = TranscriptEntry(timestamp = 1700000000000L, text = raw)
        val item = LogPrettyPrinter.parse(5, entry)

        assertEquals(LogCategory.METRICS, item.category)
        assertNotNull(item.durationOrMetric)
    }

    @Test
    fun testParseProgressDividerArtifact() {
        val raw = "████████████████████████████████████████████████████████████"
        val entry = TranscriptEntry(timestamp = 1700000000000L, text = raw)
        val item = LogPrettyPrinter.parse(6, entry)

        assertTrue(item.isProgressArtifact)
        assertTrue(item.cleanedText.contains("Progress / Divider"))
    }

    @Test
    fun testBuildColorizedTextHighlightsSearchTerm() {
        val raw = "git diff --cached -check flags trailing whitespace in three imported files"
        val entry = TranscriptEntry(timestamp = 1700000000000L, text = raw)
        val item = LogPrettyPrinter.parse(7, entry)

        val annotated = LogPrettyPrinter.buildColorizedText(item, searchQuery = "diff")
        assertEquals(item.cleanedText, annotated.text)
        assertTrue(annotated.spanStyles.isNotEmpty())
    }
}
