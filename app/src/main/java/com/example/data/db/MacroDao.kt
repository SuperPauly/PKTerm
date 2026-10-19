package com.example.data.db

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.example.data.model.MacroEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface MacroDao {
    @Query("SELECT * FROM ssh_macros ORDER BY createdAt ASC")
    fun getAllMacros(): Flow<List<MacroEntity>>

    @Query("SELECT * FROM ssh_macros WHERE addedToKeybar = 1 ORDER BY createdAt ASC")
    fun getKeybarMacros(): Flow<List<MacroEntity>>

    @Query("SELECT * FROM ssh_macros WHERE id = :id")
    suspend fun getMacroById(id: String): MacroEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMacro(macro: MacroEntity)

    @Update
    suspend fun updateMacro(macro: MacroEntity)

    @Delete
    suspend fun deleteMacro(macro: MacroEntity)

    @Query("UPDATE ssh_macros SET addedToKeybar = :added WHERE id = :id")
    suspend fun updateAddedToKeybar(id: String, added: Boolean)
}
