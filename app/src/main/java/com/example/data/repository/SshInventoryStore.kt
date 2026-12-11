package com.example.data.repository

import com.example.data.db.AppDatabase
import com.example.data.model.KnownHostEntity
import com.example.data.model.SshHost
import com.example.data.model.SshKeyEntity
import kotlinx.coroutines.flow.Flow

/** Saved SSH hosts, keys and known hosts, exposed to UI without Room types. */
class SshInventoryStore(database: AppDatabase) {
    private val hostDao = database.sshHostDao()
    private val keyDao = database.sshKeyDao()
    private val knownHostDao = database.knownHostDao()

    val hosts: Flow<List<SshHost>> = hostDao.getAllHosts()
    val keys: Flow<List<SshKeyEntity>> = keyDao.getAllKeys()
    val knownHosts: Flow<List<KnownHostEntity>> = knownHostDao.getAllKnownHosts()

    suspend fun insertHost(host: SshHost) = hostDao.insertHost(host)

    suspend fun deleteHost(host: SshHost) = hostDao.deleteHost(host)

    suspend fun updateLastConnected(id: String, timestamp: Long) = hostDao.updateLastConnected(id, timestamp)

    suspend fun updateFavorite(id: String, isFavorite: Boolean) = hostDao.updateFavorite(id, isFavorite)

    suspend fun deleteKnownHost(knownHost: KnownHostEntity) = knownHostDao.deleteKnownHost(knownHost)
}
