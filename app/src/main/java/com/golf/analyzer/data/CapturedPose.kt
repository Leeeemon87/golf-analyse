package com.golf.analyzer.data

import android.graphics.Bitmap
import com.golf.analyzer.SwingPhase

data class CapturedPose(
    val phase: SwingPhase,
    val bitmap: Bitmap,
    val filePath: String,
    val biomechanics: BiomechanicsData,
    val score: SwingScore,
    val phaseName: String = phase.name,
    val displayName: String = phase.displayName,
    val chineseName: String = phase.chineseName,
    val positionIndex: Int = phase.ordinal + 1,
    val comparison: ProComparison? = null,
    val proReferenceImagePath: String? = null,
    val proReferenceNote: String? = null,
    val proReferenceSourceUrl: String? = null,
    val proReferenceMode: String? = null,
    val timestamp: Long = System.currentTimeMillis()
)
