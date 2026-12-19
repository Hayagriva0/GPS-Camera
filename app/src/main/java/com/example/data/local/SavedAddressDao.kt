package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface SavedAddressDao {
    @Query("SELECT * FROM saved_addresses ORDER BY updatedAtMillis DESC")
    fun observeAll(): Flow<List<SavedAddressEntity>>

    @Query("SELECT * FROM saved_addresses ORDER BY updatedAtMillis DESC")
    suspend fun getAll(): List<SavedAddressEntity>

    @Query("SELECT * FROM saved_addresses WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): SavedAddressEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertOrUpdate(address: SavedAddressEntity): Long

    @Query("DELETE FROM saved_addresses WHERE id = :id")
    suspend fun deleteById(id: Long)
}
