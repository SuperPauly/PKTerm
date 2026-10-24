package com.example.data.db

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.example.data.model.SshHost
import kotlinx.coroutines.flow.Flow

@Dao
interface SshHostDao {
    @Query("SELECT * FROM ssh_hosts ORDER BY isFavorite DESC, lastConnectedAt DESC, label ASC")
    fun getAllHosts(): Flow<List<SshHost>>

    @Query("SELECT * FROM ssh_hosts WHERE id = :id")
    suspend fun getHostById(id: String): SshHost?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertHost(host: SshHost)

    @Update
    suspend fun updateHost(host: SshHost)

    @Delete
    suspend fun deleteHost(host: SshHost)

    @Query("UPDATE ssh_hosts SET lastConnectedAt = :timestamp WHERE id = :id")
    suspend fun updateLastConnected(id: String, timestamp: Long)

    @Query("UPDATE ssh_hosts SET isFavorite = :isFavorite WHERE id = :id")
    suspend fun updateFavorite(id: String, isFavorite: Boolean)

    @Query("DELETE FROM ssh_hosts WHERE host IN (:hosts) OR label IN (:labels)")
    suspend fun purgeMockHosts(hosts: List<String>, labels: List<String>)
}
