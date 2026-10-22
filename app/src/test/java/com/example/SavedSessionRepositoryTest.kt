package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.db.AppDatabase
import com.example.data.model.SavedSessionEntity
import com.example.data.model.SshAuthType
import com.example.data.model.SshKeyEntity
import com.example.data.repository.SavedSessionRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SavedSessionRepositoryTest {

    private lateinit var database: AppDatabase
    private lateinit var repository: SavedSessionRepository

    @Before
    fun setup() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = SavedSessionRepository(
            sessionDao = database.savedSessionDao(),
            keyDao = database.sshKeyDao(),
            hostDao = database.sshHostDao()
        )
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun `insert and retrieve saved session`() = runBlocking {
        val session = SavedSessionEntity(
            name = "Production VPS",
            host = "192.168.1.100",
            port = 22,
            username = "ubuntu",
            authType = SshAuthType.PASSWORD,
            groupTag = "Production",
            colorHex = "#3B82F6",
            isFavorite = true
        )

        repository.saveSession(session)

        val retrieved = repository.getSessionById(session.id)
        assertNotNull(retrieved)
        assertEquals("Production VPS", retrieved?.name)
        assertEquals("192.168.1.100", retrieved?.host)
        assertEquals(22, retrieved?.port)
        assertEquals("ubuntu", retrieved?.username)
        assertTrue(retrieved?.isFavorite == true)

        val allSessions = repository.allSessions.first()
        assertEquals(1, allSessions.size)
        assertEquals(session.id, allSessions.first().id)
    }

    @Test
    fun `associate private key with saved session profile`() = runBlocking {
        val testKey = SshKeyEntity(
            name = "deploy_ed25519",
            keyType = "ED25519",
            publicKey = "ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAI... deploy@vps",
            encryptedPrivateKey = "enc_priv_key_data",
            fingerprint = "SHA256:abcd1234efgh5678"
        )
        database.sshKeyDao().insertKey(testKey)

        val sessionWithKey = SavedSessionEntity(
            name = "Staging Telemetry Node",
            host = "telemetry.staging.internal",
            port = 2222,
            username = "telemetry",
            authType = SshAuthType.PRIVATE_KEY,
            privateKeyId = testKey.id,
            privateKeyAlias = testKey.name,
            groupTag = "Staging"
        )
        repository.saveSession(sessionWithKey)

        val loaded = repository.getSessionById(sessionWithKey.id)
        assertNotNull(loaded)
        assertEquals(SshAuthType.PRIVATE_KEY, loaded?.authType)
        assertEquals(testKey.id, loaded?.privateKeyId)
        assertEquals("deploy_ed25519", loaded?.privateKeyAlias)

        // Verify key is also in allKeys flow
        val keys = repository.allKeys.first()
        assertTrue(keys.any { it.id == testKey.id })
    }

    @Test
    fun `toggle favorite and update last connected timestamp`() = runBlocking {
        val session = SavedSessionEntity(
            name = "Database Server",
            host = "10.0.0.50",
            isFavorite = false,
            lastConnectedAt = 0L
        )
        repository.saveSession(session)

        // Toggle favorite
        repository.toggleFavorite(session.id, currentFavorite = false)
        var updated = repository.getSessionById(session.id)
        assertTrue(updated?.isFavorite == true)

        // Update last connected
        val timestamp = 1700000000000L
        repository.updateLastConnected(session.id, timestamp)
        updated = repository.getSessionById(session.id)
        assertEquals(timestamp, updated?.lastConnectedAt)
    }

    @Test
    fun `clone session creates independent copy`() = runBlocking {
        val original = SavedSessionEntity(
            name = "Web Front",
            host = "web.example.com",
            port = 22,
            username = "nginx",
            groupTag = "Production",
            colorHex = "#10B981"
        )
        repository.saveSession(original)

        val clone = repository.cloneSession(original)
        assertNotNull(clone)
        assertTrue(clone.id != original.id)
        assertEquals("Web Front (Copy)", clone.name)
        assertEquals(original.host, clone.host)
        assertEquals(original.username, clone.username)
        assertEquals(0L, clone.lastConnectedAt)

        val all = repository.allSessions.first()
        assertEquals(2, all.size)
    }

    @Test
    fun `delete session removes from database`() = runBlocking {
        val session = SavedSessionEntity(
            name = "Temp Sandbox",
            host = "127.0.0.1"
        )
        repository.saveSession(session)
        assertEquals(1, repository.allSessions.first().size)

        repository.deleteSession(session)
        assertEquals(0, repository.allSessions.first().size)
    }

    @Test
    fun `conversion between SavedSessionEntity and SshHost is lossless`() {
        val session = SavedSessionEntity(
            name = "Edge Gateway",
            host = "gateway.local",
            port = 8022,
            username = "admin",
            authType = SshAuthType.PRIVATE_KEY,
            encryptedPassword = "encrypted_secret",
            privateKeyId = "key_123",
            defaultThemeId = "tron",
            startupCommand = "uptime",
            isFavorite = true,
            lastConnectedAt = 12345678L
        )

        val sshHost = session.toSshHost()
        assertEquals(session.id, sshHost.id)
        assertEquals(session.name, sshHost.label)
        assertEquals(session.host, sshHost.host)
        assertEquals(session.port, sshHost.port)
        assertEquals(session.username, sshHost.username)
        assertEquals(session.authType, sshHost.authType)
        assertEquals(session.encryptedPassword, sshHost.encryptedSecret)
        assertEquals(session.privateKeyId, sshHost.keyId)
        assertEquals(session.defaultThemeId, sshHost.defaultThemeId)
        assertEquals(session.startupCommand, sshHost.startupCommand)
        assertEquals(session.isFavorite, sshHost.isFavorite)

        val backToSession = SavedSessionEntity.fromSshHost(sshHost, keyAlias = "alias_123", groupTag = "Edge")
        assertEquals(session.name, backToSession.name)
        assertEquals(session.host, backToSession.host)
        assertEquals("alias_123", backToSession.privateKeyAlias)
        assertEquals("Edge", backToSession.groupTag)
    }
}
