package com.example.data.security

import android.util.Base64
import com.example.data.db.KnownHostDao
import com.example.data.model.KnownHostEntity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HostKeyVerifierTest {

    private companion object {
        private const val TEST_HOST = "bastion.example.internal"
        private const val TEST_PORT = 2222
        private const val TEST_LABEL = "Prod Bastion"
        private const val TEST_KEY_TYPE = "ssh-ed25519"
        private const val INITIAL_TIMESTAMP_MS = 1_000L
    }

    private class FakeKnownHostDao(
        private val onBeforeInsert: (suspend (KnownHostEntity) -> Unit)? = null
    ) : KnownHostDao {
        private val records = LinkedHashMap<Pair<String, Int>, KnownHostEntity>()
        var insertCount: Int = 0
            private set
        var updateLastSeenCount: Int = 0
            private set

        fun seed(entity: KnownHostEntity) {
            records[entity.host to entity.port] = entity
        }

        override suspend fun getKnownHost(host: String, port: Int): KnownHostEntity? =
            records[host to port]

        override suspend fun getKnownHostByName(host: String): KnownHostEntity? =
            records.values.firstOrNull { it.host == host }

        override fun getAllKnownHosts(): Flow<List<KnownHostEntity>> =
            flowOf(records.values.toList())

        override suspend fun getAllKnownHostsList(): List<KnownHostEntity> =
            records.values.toList()

        override suspend fun insertKnownHost(knownHost: KnownHostEntity) {
            onBeforeInsert?.invoke(knownHost)
            records[knownHost.host to knownHost.port] = knownHost
            insertCount += 1
        }

        override suspend fun deleteKnownHost(knownHost: KnownHostEntity) {
            val removed = records.remove(knownHost.host to knownHost.port)
            if (removed == null) return
        }

        override suspend fun deleteKnownHostByHostAndPort(host: String, port: Int) {
            val removed = records.remove(host to port)
            if (removed == null) return
        }

        override suspend fun updateLastSeen(host: String, port: Int, timestamp: Long) {
            val existing = records[host to port] ?: return
            records[host to port] = existing.copy(lastSeenAt = timestamp)
            updateLastSeenCount += 1
        }
    }

    private fun buildPresentedKey(
        rotationSalt: String = "",
        keyChangedHint: Boolean = false
    ): PresentedHostKey {
        val rawBytes = HostKeyVerifier.deriveHostKeyBytes(
            host = TEST_HOST,
            port = TEST_PORT,
            rotationSalt = rotationSalt
        )
        return PresentedHostKey(
            host = TEST_HOST,
            port = TEST_PORT,
            keyType = TEST_KEY_TYPE,
            publicKeyBase64 = Base64.encodeToString(rawBytes, Base64.NO_WRAP),
            serverLabel = TEST_LABEL,
            keyChangedHint = keyChangedHint
        )
    }

    private fun buildKnownHostEntity(presented: PresentedHostKey): KnownHostEntity {
        val rawBytes = Base64.decode(presented.publicKeyBase64, Base64.DEFAULT)
        return KnownHostEntity(
            host = presented.host,
            port = presented.port,
            keyType = presented.keyType,
            fingerprintSha256 = HostKeyVerifier.computeSha256Fingerprint(rawBytes),
            fingerprintMd5 = HostKeyVerifier.computeMd5Fingerprint(rawBytes),
            publicKeyBase64 = presented.publicKeyBase64,
            serverLabel = presented.serverLabel,
            trustedAt = INITIAL_TIMESTAMP_MS,
            lastSeenAt = INITIAL_TIMESTAMP_MS
        )
    }

    @Test
    fun `known matching host key is accepted without prompting and updates lastSeenAt`() = runBlocking {
        val presented = buildPresentedKey()
        val dao = FakeKnownHostDao()
        dao.seed(buildKnownHostEntity(presented))

        val accepted = HostKeyVerifier.verifyHostKey(
            presented = presented,
            knownHostDao = dao,
            ioDispatcher = Dispatchers.Unconfined
        ) {
            fail("Prompt must not be invoked for a known matching host key")
            false
        }

        assertTrue(accepted)
        assertEquals(0, dao.insertCount)
        assertEquals(1, dao.updateLastSeenCount)
        val stored = dao.getKnownHost(TEST_HOST, TEST_PORT)
        assertNotNull(stored)
        assertTrue((stored?.lastSeenAt ?: 0L) > INITIAL_TIMESTAMP_MS)
    }

    @Test
    fun `unknown host key accepted by user persists before returning true`() = runBlocking {
        val presented = buildPresentedKey()
        val events = mutableListOf<String>()
        val persistStarted = CompletableDeferred<Unit>()
        val releasePersist = CompletableDeferred<Unit>()
        val dao = FakeKnownHostDao(
            onBeforeInsert = {
                events += "persist_start"
                assertTrue(persistStarted.complete(Unit))
                releasePersist.await()
                events += "persist_end"
            }
        )

        val verification = async(Dispatchers.Unconfined) {
            val result = HostKeyVerifier.verifyHostKey(
                presented = presented,
                knownHostDao = dao,
                ioDispatcher = Dispatchers.Unconfined
            ) { details ->
                assertFalse(details.isHostKeyChanged)
                assertNull(details.previousFingerprint)
                details.onConfirm(true)
                events += "prompt_confirmed"
                true
            }
            events += "verify_returned"
            result
        }

        persistStarted.await()
        assertFalse(verification.isCompleted)
        assertNull(dao.getKnownHost(TEST_HOST, TEST_PORT))

        assertTrue(releasePersist.complete(Unit))
        assertTrue(verification.await())
        assertEquals(
            listOf("prompt_confirmed", "persist_start", "persist_end", "verify_returned"),
            events
        )
        val stored = dao.getKnownHost(TEST_HOST, TEST_PORT)
        assertNotNull(stored)
        assertEquals(presented.publicKeyBase64, stored?.publicKeyBase64)
        assertEquals(TEST_LABEL, stored?.serverLabel)
    }

    @Test
    fun `unknown host key accepted without remember does not persist trust`() = runBlocking {
        val presented = buildPresentedKey()
        val dao = FakeKnownHostDao()

        val accepted = HostKeyVerifier.verifyHostKey(
            presented = presented,
            knownHostDao = dao,
            ioDispatcher = Dispatchers.Unconfined
        ) { details ->
            details.onConfirm(false)
            true
        }

        assertTrue(accepted)
        assertEquals(0, dao.insertCount)
        assertNull(dao.getKnownHost(TEST_HOST, TEST_PORT))
    }

    @Test
    fun `unknown host key rejected by user returns false and persists nothing`() = runBlocking {
        val presented = buildPresentedKey()
        val dao = FakeKnownHostDao()

        val accepted = HostKeyVerifier.verifyHostKey(
            presented = presented,
            knownHostDao = dao,
            ioDispatcher = Dispatchers.Unconfined
        ) { details ->
            assertFalse(details.isHostKeyChanged)
            details.onReject()
            false
        }

        assertFalse(accepted)
        assertEquals(0, dao.insertCount)
        assertNull(dao.getKnownHost(TEST_HOST, TEST_PORT))
    }

    @Test
    fun `changed host key rejected by user preserves existing trusted key`() = runBlocking {
        val original = buildPresentedKey(rotationSalt = "original")
        val originalEntity = buildKnownHostEntity(original)
        val rotated = buildPresentedKey(rotationSalt = "mitm-rotated")
        val dao = FakeKnownHostDao()
        dao.seed(originalEntity)

        val accepted = HostKeyVerifier.verifyHostKey(
            presented = rotated,
            knownHostDao = dao,
            ioDispatcher = Dispatchers.Unconfined
        ) { details ->
            assertTrue(details.isHostKeyChanged)
            assertEquals(originalEntity.fingerprintSha256, details.previousFingerprint)
            details.onReject()
            false
        }

        assertFalse(accepted)
        assertEquals(0, dao.insertCount)
        assertEquals(0, dao.updateLastSeenCount)
        val stored = dao.getKnownHost(TEST_HOST, TEST_PORT)
        assertEquals(originalEntity.fingerprintSha256, stored?.fingerprintSha256)
        assertEquals(INITIAL_TIMESTAMP_MS, stored?.lastSeenAt)
    }

    @Test
    fun `changed host key explicitly confirmed replaces stored trusted key before returning`() = runBlocking {
        val original = buildPresentedKey(rotationSalt = "original")
        val originalEntity = buildKnownHostEntity(original)
        val rotated = buildPresentedKey(rotationSalt = "planned-rotation")
        val dao = FakeKnownHostDao()
        dao.seed(originalEntity)

        val accepted = HostKeyVerifier.verifyHostKey(
            presented = rotated,
            knownHostDao = dao,
            ioDispatcher = Dispatchers.Unconfined
        ) { details ->
            assertTrue(details.isHostKeyChanged)
            assertEquals(originalEntity.fingerprintSha256, details.previousFingerprint)
            details.onConfirm(true)
            true
        }

        assertTrue(accepted)
        assertEquals(1, dao.insertCount)
        val stored = dao.getKnownHost(TEST_HOST, TEST_PORT)
        assertEquals(rotated.publicKeyBase64, stored?.publicKeyBase64)
    }

    @Test
    fun `cancellation during prompt propagates CancellationException without persisting trust`() = runBlocking {
        val presented = buildPresentedKey()
        val dao = FakeKnownHostDao()
        val promptShown = CompletableDeferred<Unit>()
        val promptGate = CompletableDeferred<Boolean>()
        var caughtCancellation = false

        val job = launch(Dispatchers.Unconfined) {
            try {
                val accepted = HostKeyVerifier.verifyHostKey(
                    presented = presented,
                    knownHostDao = dao,
                    ioDispatcher = Dispatchers.Unconfined
                ) {
                    assertTrue(promptShown.complete(Unit))
                    promptGate.await()
                }
                fail("Expected CancellationException, got accepted=$accepted")
            } catch (e: CancellationException) {
                caughtCancellation = true
                throw e
            }
        }

        promptShown.await()
        job.cancel()
        job.join()

        assertTrue(job.isCancelled)
        assertTrue(caughtCancellation)
        assertEquals(0, dao.insertCount)
        assertNull(dao.getKnownHost(TEST_HOST, TEST_PORT))
    }

    @Test
    fun `cancellation during persistence propagates CancellationException without storing trust`() = runBlocking {
        val presented = buildPresentedKey()
        val persistStarted = CompletableDeferred<Unit>()
        val persistGate = CompletableDeferred<Unit>()
        val dao = FakeKnownHostDao(
            onBeforeInsert = {
                assertTrue(persistStarted.complete(Unit))
                persistGate.await()
            }
        )
        var caughtCancellation = false

        val job = launch(Dispatchers.Unconfined) {
            try {
                val accepted = HostKeyVerifier.verifyHostKey(
                    presented = presented,
                    knownHostDao = dao,
                    ioDispatcher = Dispatchers.Unconfined
                ) { details ->
                    details.onConfirm(true)
                    true
                }
                fail("Expected CancellationException during persistence, got accepted=$accepted")
            } catch (e: CancellationException) {
                caughtCancellation = true
                throw e
            }
        }

        persistStarted.await()
        job.cancel()
        job.join()

        assertTrue(job.isCancelled)
        assertTrue(caughtCancellation)
        assertEquals(0, dao.insertCount)
        assertNull(dao.getKnownHost(TEST_HOST, TEST_PORT))
    }

    @Test
    fun `formatKeyType preserves OpenSSH certificate labels`() {
        assertEquals(
            "ED25519 certificate",
            HostKeyVerifier.formatKeyType("ssh-ed25519-cert-v01@openssh.com")
        )
        assertEquals(
            "ECDSA (NIST P-384) certificate",
            HostKeyVerifier.formatKeyType("ecdsa-sha2-nistp384-cert-v01@openssh.com")
        )
        assertEquals(
            "RSA-SHA2 (512-bit) certificate",
            HostKeyVerifier.formatKeyType("rsa-sha2-512-cert-v01@openssh.com")
        )
    }
}
