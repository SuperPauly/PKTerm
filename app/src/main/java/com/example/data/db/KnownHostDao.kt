package com.example.data.db

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.example.data.model.KnownHostEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface KnownHostDao {
    @Query("SELECT * FROM ssh_known_hosts WHERE host = :host AND port = :port LIMIT 1")
    suspend fun getKnownHost(host: String, port: Int): KnownHostEntity?

    @Query("SELECT * FROM ssh_known_hosts WHERE host = :host LIMIT 1")
    suspend fun getKnownHostByName(host: String): KnownHostEntity?

    @Query("SELECT * FROM ssh_known_hosts ORDER BY lastSeenAt DESC")
    fun getAllKnownHosts(): Flow<List<KnownHostEntity>>

    @Query("SELECT * FROM ssh_known_hosts ORDER BY lastSeenAt DESC")
    suspend fun getAllKnownHostsList(): List<KnownHostEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertKnownHost(knownHost: KnownHostEntity)

    @Delete
    suspend fun deleteKnownHost(knownHost: KnownHostEntity)

    @Query("DELETE FROM ssh_known_hosts WHERE host = :host AND port = :port")
    suspend fun deleteKnownHostByHostAndPort(host: String, port: Int)

    @Query("UPDATE ssh_known_hosts SET lastSeenAt = :timestamp WHERE host = :host AND port = :port")
    suspend fun updateLastSeen(host: String, port: Int, timestamp: Long)
}
