package com.example.data.repository

import com.example.data.db.SavedSessionDao
import com.example.data.db.SshHostDao
import com.example.data.db.SshKeyDao
import com.example.data.model.SavedSessionEntity
import com.example.data.model.SshKeyEntity
import kotlinx.coroutines.flow.Flow
import java.util.UUID

/**
 * Repository pattern implementation for Room SavedSessionEntity,
 * abstracting data access for the ViewModel and UI layer.
 */
class SavedSessionRepository(
    private val sessionDao: SavedSessionDao,
    private val keyDao: SshKeyDao,
    private val hostDao: SshHostDao? = null
) {
    val allSessions: Flow<List<SavedSessionEntity>> = sessionDao.getAllSessions()
    val favoriteSessions: Flow<List<SavedSessionEntity>> = sessionDao.getFavoriteSessions()
    val allGroups: Flow<List<String>> = sessionDao.getAllGroups()
    val allKeys: Flow<List<SshKeyEntity>> = keyDao.getAllKeys()

    suspend fun getSessionById(id: String): SavedSessionEntity? {
        return sessionDao.getSessionById(id)
    }

    suspend fun saveSession(session: SavedSessionEntity) {
        sessionDao.insertSession(session)
        // Also keep sshHostDao synchronized so existing SSH connections work seamlessly
        hostDao?.let { dao ->
            dao.insertHost(session.toSshHost())
        }
    }

    suspend fun deleteSession(session: SavedSessionEntity) {
        sessionDao.deleteSession(session)
        hostDao?.let { dao ->
            dao.deleteHost(session.toSshHost())
        }
    }

    suspend fun toggleFavorite(id: String, currentFavorite: Boolean) {
        sessionDao.updateFavorite(id, !currentFavorite)
        hostDao?.updateFavorite(id, !currentFavorite)
    }

    suspend fun updateLastConnected(id: String, timestamp: Long = System.currentTimeMillis()) {
        sessionDao.updateLastConnected(id, timestamp)
        hostDao?.updateLastConnected(id, timestamp)
    }

    suspend fun cloneSession(session: SavedSessionEntity): SavedSessionEntity {
        val cloned = session.copy(
            id = UUID.randomUUID().toString(),
            name = "${session.name} (Copy)",
            lastConnectedAt = 0L,
            createdAt = System.currentTimeMillis()
        )
        sessionDao.insertSession(cloned)
        hostDao?.insertHost(cloned.toSshHost())
        return cloned
    }

    fun searchSessions(query: String): Flow<List<SavedSessionEntity>> {
        return sessionDao.searchSessions(query)
    }

    suspend fun purgeLegacyMockConnections() {
        val mockHosts = listOf("10.24.0.15", "192.168.1.150", "db.internal.cloud")
        val mockNames = listOf(
            "Production API Cluster",
            "Staging Telemetry Node",
            "Observability DB Primary",
            "Prod Telemetry Node"
        )
        sessionDao.purgeMockSessions(mockHosts, mockNames)
        hostDao?.purgeMockHosts(mockHosts, mockNames)
    }
}


