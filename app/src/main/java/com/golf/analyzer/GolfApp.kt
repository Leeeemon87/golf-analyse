package com.golf.analyzer

import android.app.Application
import com.golf.analyzer.data.CapturedPose

class GolfApp : Application() {
    var lastCapturedPoses: Map<SwingPhase, CapturedPose> = emptyMap()
    var lastCapturedPoseList: List<CapturedPose> = emptyList()
    var lastSummaryImagePath: String? = null
    var lastComparisonPlayer: String = "Rory McIlroy"
}
