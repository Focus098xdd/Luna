package com.example.luna.common

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.OnConflictStrategy
import kotlinx.coroutines.flow.Flow

@Dao
interface PeerDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(peer: PeerEntity)

    @Query("DELETE FROM trusted_peers WHERE id = :id")
    suspend fun delete(id: String)

    @Query("SELECT * FROM trusted_peers ORDER BY trustedAt DESC")
    suspend fun getAll(): List<PeerEntity>

    @Query("SELECT * FROM trusted_peers WHERE id = :id")
    suspend fun findById(id: String): PeerEntity?

    @Query("SELECT * FROM trusted_peers ORDER BY trustedAt DESC")
    fun watchAll(): Flow<List<PeerEntity>>
}
