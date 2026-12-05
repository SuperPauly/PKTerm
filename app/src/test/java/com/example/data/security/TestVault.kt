package com.example.data.security

import com.example.core.contracts.Outcome
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

internal fun testAesKey(): SecretKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()

internal fun testVault(key: SecretKey = testAesKey()): KeystoreVault = KeystoreVault { Outcome.Ok(key) }
