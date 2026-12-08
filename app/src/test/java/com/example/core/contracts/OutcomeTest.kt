package com.example.core.contracts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OutcomeTest {

    private sealed interface SampleVaultError {
        data object KeyUnavailable : SampleVaultError
        data class CipherFailure(val reason: String) : SampleVaultError
    }

    @Test
    fun `ok and err expose expected flags and accessors`() {
        val ok: Outcome<Int, SampleVaultError> = Outcome.ok(42)
        val err: Outcome<Int, SampleVaultError> = Outcome.err(SampleVaultError.KeyUnavailable)

        assertTrue(ok.isOk)
        assertFalse(ok.isErr)
        assertEquals(42, ok.getOrNull())
        assertNull(ok.errorOrNull())

        assertFalse(err.isOk)
        assertTrue(err.isErr)
        assertNull(err.getOrNull())
        assertEquals(SampleVaultError.KeyUnavailable, err.errorOrNull())
    }

    @Test
    fun `map transforms Ok value and preserves Err without invoking transform`() {
        var errTransformCalled = false
        val mappedOk = Outcome.ok(10).map { it * 2 }
        val mappedErr: Outcome<Int, SampleVaultError> =
            Outcome.err(SampleVaultError.KeyUnavailable).map { value: Int ->
                errTransformCalled = true
                value * 2
            }

        assertEquals(Outcome.Ok(20), mappedOk)
        assertEquals(Outcome.Err(SampleVaultError.KeyUnavailable), mappedErr)
        assertFalse(errTransformCalled)
    }

    @Test
    fun `flatMap chains Ok results and short-circuits on Err`() {
        val chainedOk = Outcome.ok("secret")
            .flatMap { Outcome.ok(it.length) }
        val failedInChain: Outcome<Int, SampleVaultError> = Outcome.ok("secret")
            .flatMap { Outcome.err(SampleVaultError.CipherFailure("bad tag")) }
        var secondStepCalled = false
        val shortCircuited: Outcome<Int, SampleVaultError> =
            Outcome.err(SampleVaultError.KeyUnavailable)
                .flatMap { value: String ->
                    secondStepCalled = true
                    Outcome.ok(value.length)
                }

        assertEquals(Outcome.Ok(6), chainedOk)
        assertEquals(Outcome.Err(SampleVaultError.CipherFailure("bad tag")), failedInChain)
        assertEquals(Outcome.Err(SampleVaultError.KeyUnavailable), shortCircuited)
        assertFalse(secondStepCalled)
    }

    @Test
    fun `mapError transforms Err and preserves Ok without invoking transform`() {
        var okTransformCalled = false
        val mappedOk: Outcome<String, String> = Outcome.ok("cipher").mapError {
            okTransformCalled = true
            "unexpected"
        }
        val mappedErr = Outcome.err(SampleVaultError.CipherFailure("corrupt"))
            .mapError { error -> "vault:${error.reason}" }

        assertEquals(Outcome.Ok("cipher"), mappedOk)
        assertFalse(okTransformCalled)
        assertEquals(Outcome.Err("vault:corrupt"), mappedErr)
    }

    @Test
    fun `fold getOrElse recover and side-effect hooks behave deterministically`() {
        val okValue = Outcome.ok(7)
        val errValue: Outcome<Int, SampleVaultError> = Outcome.err(SampleVaultError.KeyUnavailable)

        assertEquals("ok:7", okValue.fold(onOk = { "ok:$it" }, onErr = { "err:$it" }))
        assertEquals(
            "err:KeyUnavailable",
            errValue.fold(onOk = { "ok:$it" }, onErr = { "err:$it" }),
        )
        assertEquals(7, okValue.getOrElse { -1 })
        assertEquals(-1, errValue.getOrElse { -1 })
        assertEquals(Outcome.Ok(99), errValue.recover { 99 })

        val observed = mutableListOf<String>()
        val chainedOk = okValue
            .onOk { observed.add("ok:$it") }
            .onErr { observed.add("err:$it") }
        val chainedErr = errValue
            .onOk { observed.add("ok:$it") }
            .onErr { observed.add("err:$it") }

        assertEquals(okValue, chainedOk)
        assertEquals(errValue, chainedErr)
        assertEquals(listOf("ok:7", "err:KeyUnavailable"), observed)
    }
}
