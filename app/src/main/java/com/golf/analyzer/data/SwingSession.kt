package com.golf.analyzer.data

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "swing_sessions")
data class SwingSession(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val timestamp: Long = System.currentTimeMillis(),
    val totalScore: Float,
    val grade: String,
    val posesJson: String,   // 存10个姿势路径+指标的JSON
    val notes: String = ""
)