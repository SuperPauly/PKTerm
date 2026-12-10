package com.example.data.db

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Query
import androidx.room.RewriteQueriesToDropUnusedColumns
import androidx.room.Update
import androidx.room.Upsert
import com.example.data.model.MachineProfileEntity
import com.example.data.model.SshHost
import kotlinx.coroutines.flow.Flow

@Dao
@RewriteQueriesToDropUnusedColumns
interface SshHostDao {
    @Query("SELECT * FROM machine_profiles WHERE transportKind = 'SSH' ORDER BY isFavorite DESC, lastConnectedAt DESC, name ASC")
    fun getAllHosts(): Flow<List<SshHost>>

    @Query("SELECT * FROM machine_profiles WHERE id = :id AND transportKind = 'SSH'")
    suspend fun getHostById(id: String): SshHost?

    @Upsert(entity = MachineProfileEntity::class)
    suspend fun insertHost(host: SshHost)

    @Update(entity = MachineProfileEntity::class)
    suspend fun updateHost(host: SshHost)

    @Delete(entity = MachineProfileEntity::class)
    suspend fun deleteHost(host: SshHost)

    @Query("UPDATE machine_profiles SET lastConnectedAt = :timestamp WHERE id = :id AND transportKind = 'SSH'")
    suspend fun updateLastConnected(id: String, timestamp: Long)

    @Query("UPDATE machine_profiles SET isFavorite = :isFavorite WHERE id = :id AND transportKind = 'SSH'")
    suspend fun updateFavorite(id: String, isFavorite: Boolean)

    @Query("DELETE FROM machine_profiles WHERE transportKind = 'SSH' AND (host IN (:hosts) OR name IN (:labels))")
    suspend fun purgeMockHosts(hosts: List<String>, labels: List<String>)
}
