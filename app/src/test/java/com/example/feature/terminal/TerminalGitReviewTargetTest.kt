package com.example.feature.terminal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TerminalGitReviewTargetTest {
    @Test
    fun `prefers the OSC 1337 directory and labels it after the tab title`() {
        val target = gitReviewTarget("main", "/srv/a", "/srv/b")
        assertEquals("/srv/a", target.directory)
        assertEquals("main \u2022 /srv/a", target.label)
    }

    @Test
    fun `falls back to the OSC 3008 context directory`() {
        val target = gitReviewTarget("main", null, "/srv/b")
        assertEquals("/srv/b", target.directory)
        assertEquals("main \u2022 /srv/b", target.label)
    }

    @Test
    fun `blank directory is kept for loading but omitted from the label`() {
        val target = gitReviewTarget("main", "  ", null)
        assertEquals("  ", target.directory)
        assertEquals("main", target.label)
    }

    @Test
    fun `no directory yields the bare tab title`() {
        val target = gitReviewTarget("main", null, null)
        assertNull(target.directory)
        assertEquals("main", target.label)
    }
}
