package com.example.feature.gitreview

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GitReviewReducerTest {
    @Test
    fun `refresh clears previous failure and reports the next failure`() {
        val pending = GitReviewReducer.reduce(GitReviewState(error = "old"), GitReviewEvent.Refresh)
        assertTrue(pending.loading)
        assertEquals(null, pending.error)
        val failed = GitReviewReducer.reduce(pending, GitReviewEvent.Failed("offline"))
        assertFalse(failed.loading)
        assertEquals("offline", failed.error)
    }
}
