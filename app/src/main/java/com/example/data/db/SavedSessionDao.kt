package com.example.data.db

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.example.data.model.SavedSessionEntity
import kotlinx.coroutines.flow.Flow

/**
 * Data Access Object for SavedSessionEntity providing reactive Flow queries
 * and suspend mutating methods.
 */
@Dao
interface SavedSessionDao {
    @Query("SELECT * FROM machine_profiles ORDER BY isFavorite DESC, lastConnectedAt DESC, name ASC")
    fun getAllSessions(): Flow<List<SavedSessionEntity>>

    @Query("SELECT * FROM machine_profiles WHERE id = :id")
    suspend fun getSessionById(id: String): SavedSessionEntity?

    @Query("SELECT * FROM machine_profiles WHERE isFavorite = 1 ORDER BY lastConnectedAt DESC")
    fun getFavoriteSessions(): Flow<List<SavedSessionEntity>>

    @Query("SELECT * FROM machine_profiles WHERE groupTag = :group ORDER BY name ASC")
    fun getSessionsByGroup(group: String): Flow<List<SavedSessionEntity>>

    @Query("SELECT DISTINCT groupTag FROM machine_profiles WHERE groupTag != '' ORDER BY groupTag ASC")
    fun getAllGroups(): Flow<List<String>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSession(session: SavedSessionEntity)

    @Update
    suspend fun updateSession(session: SavedSessionEntity)

    @Delete
    suspend fun deleteSession(session: SavedSessionEntity)

    @Query("UPDATE machine_profiles SET lastConnectedAt = :timestamp WHERE id = :id")
    suspend fun updateLastConnected(id: String, timestamp: Long)

    @Query("UPDATE machine_profiles SET isFavorite = :isFavorite WHERE id = :id")
    suspend fun updateFavorite(id: String, isFavorite: Boolean)

    @Query("SELECT COUNT(*) FROM machine_profiles")
    suspend fun getCount(): Int

    @Query(
        "SELECT * FROM machine_profiles WHERE name LIKE '%' || :query || '%' OR host LIKE '%' || :query || '%' OR username LIKE '%' || :query || '%' ORDER BY name ASC"
    )
    fun searchSessions(query: String): Flow<List<SavedSessionEntity>>

    @Query("DELETE FROM machine_profiles WHERE host IN (:hosts) OR name IN (:names)")
    suspend fun purgeMockSessions(hosts: List<String>, names: List<String>)
}
