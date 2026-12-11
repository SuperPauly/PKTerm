package com.example.data.ssh

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SshKeepAliveControllerTest {
    @Test
    fun `active flag is owned per instance`() {
        val a = SshKeepAliveController()
        val b = SshKeepAliveController()
        assertFalse(a.isServiceActive)
        a.isServiceActive = true
        assertTrue(a.isServiceActive)
        assertFalse(b.isServiceActive)
    }
}
