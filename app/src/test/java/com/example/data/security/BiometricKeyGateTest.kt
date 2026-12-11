package com.example.data.security

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BiometricKeyGateTest {
    @Test
    fun `unlock state is owned per instance`() {
        val a = BiometricKeyGate()
        val b = BiometricKeyGate()
        a.recordAuthenticationSuccess(nowMs = 10_000L)
        assertTrue(a.isKeyAccessAuthorized(gateEnabled = true, deviceSecure = true, nowMs = 20_000L))
        assertFalse(b.isKeyAccessAuthorized(gateEnabled = true, deviceSecure = true, nowMs = 20_000L))
        a.lockNow()
        assertFalse(a.isKeyAccessAuthorized(gateEnabled = true, deviceSecure = true, nowMs = 20_000L))
    }
}
