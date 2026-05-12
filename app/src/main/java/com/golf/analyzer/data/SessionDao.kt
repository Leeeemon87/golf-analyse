package com.golf.analyzer.data

import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Dao
interface SessionDao {
    @Query("SELECT * FROM swing_sessions ORDER BY timestamp DESC")
    fun getAllSessions(): Flow<List<SwingSession>>

    @Insert
    suspend fun insert(session: SwingSession): Long

    @Delete
    suspend fun delete(session: SwingSession)

    @Query("SELECT * FROM swing_sessions WHERE id = :id")
    suspend fun getById(id: Long): SwingSession?
}