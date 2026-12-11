package com.example.feature.terminal

import com.example.kitty.Osc21337Status
import com.example.kitty.Osc3008ContextEntry
import com.example.kitty.Osc7501State
import com.example.kitty.Osc7501TaskStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TerminalOscPillModelTest {
    private fun pill(
        task: Osc7501TaskStatus? = null,
        status: Osc21337Status = Osc21337Status(),
        ctx: Osc3008ContextEntry? = null,
        exit: Int? = null,
        badge: String? = null,
    ) = oscPillModel(task, status, ctx, exit, badge)

    private fun task(state: Osc7501State, progress: Int? = null, title: String? = "Build") =
        Osc7501TaskStatus(id = "t1", state = state, progress = progress, app = "cc", title = title)

    @Test
    fun nothingReportedHidesPill() {
        assertNull(pill())
        assertNull(pill(badge = "  "))
    }

    @Test
    fun blockedTaskWinsOverFailingExit() {
        val model = pill(task = task(Osc7501State.BLOCKED), exit = 2)!!
        assertEquals(OscPillTone.BLOCKED, model.tone)
        assertEquals("cc: Build • ✗2", model.text)
    }

    @Test
    fun nonZeroExitIsErrorEvenWhileWorking() {
        assertEquals(OscPillTone.ERROR, pill(task = task(Osc7501State.WORKING), exit = 1)!!.tone)
        assertEquals("✗2", pill(exit = 2)!!.text)
    }

    @Test
    fun workingTaskShowsProgress() {
        val model = pill(task = task(Osc7501State.WORKING, progress = 40))!!
        assertEquals(OscPillTone.WORKING, model.tone)
        assertEquals("cc: Build (40%)", model.text)
    }

    @Test
    fun doneTaskWithCleanExit() {
        val model = pill(task = task(Osc7501State.DONE), exit = 0)!!
        assertEquals(OscPillTone.DONE, model.tone)
        assertEquals("cc: Build • ✓0", model.text)
    }

    @Test
    fun cleanExitAloneUsesDefaultTone() {
        val model = pill(exit = 0)!!
        assertEquals(OscPillTone.DEFAULT, model.tone)
        assertEquals("✓0", model.text)
    }

    @Test
    fun statusIndicatorColorSelectsCustomTone() {
        val model = pill(status = Osc21337Status(status = "Deploying", indicatorColorHex = "#112233"))!!
        assertEquals(OscPillTone.CUSTOM, model.tone)
        assertEquals("#112233", model.indicatorHex)
        assertEquals("Deploying", model.text)
        assertEquals(OscPillTone.DEFAULT, pill(status = Osc21337Status(status = "Idle"))!!.tone)
    }

    @Test
    fun contextTextFallsBackFromUserHostToCwdToId() {
        assertEquals("[ssh] bob@host", pill(ctx = Osc3008ContextEntry(id = "c1", type = "ssh", user = "bob", hostname = "host"))!!.text)
        assertEquals("[subcontext] /tmp", pill(ctx = Osc3008ContextEntry(id = "c2", cwd = "/tmp"))!!.text)
        assertEquals("[subcontext] c3", pill(ctx = Osc3008ContextEntry(id = "c3"))!!.text)
    }

    @Test
    fun badgeIsShownWhenNothingElseIs() {
        assertEquals("dev", pill(badge = "dev")!!.text)
    }

    @Test
    fun textIsCappedAt38Chars() {
        assertEquals(38, pill(task = task(Osc7501State.WORKING, title = "x".repeat(80)))!!.text.length)
    }
}
