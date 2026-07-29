package com.golf.analyzer

import android.app.Application
import com.golf.analyzer.data.CapturedPose
import com.golf.analyzer.data.ScoreSummary
import com.golf.analyzer.data.SwingTempoAnalysis
import com.golf.analyzer.net.AnalysisBackendClient

class GolfApp : Application() {
    var lastCapturedPoses: Map<SwingPhase, CapturedPose> = emptyMap()
    var lastCapturedPoseList: List<CapturedPose> = emptyList()
    var lastSummaryImagePath: String? = null
    var lastComparisonPlayer: String = "Rory McIlroy"
    var lastAnalysisId: String? = null
    var lastTotalScore: Float? = null
    var lastAlgorithmVersion: String? = null
    var lastTempoAnalysis: SwingTempoAnalysis? = null
    var lastScoreSummary: ScoreSummary? = null

    fun applyAnalysisResult(result: AnalysisBackendClient.BackendAnalysisResult) {
        lastCapturedPoses = result.poses
        lastCapturedPoseList = result.poseList
        lastSummaryImagePath = result.summaryImagePath
        lastComparisonPlayer = result.pro
        lastAnalysisId = result.historyId
        lastTotalScore = result.totalScore
        lastAlgorithmVersion = result.algorithmVersion
        lastTempoAnalysis = result.tempo
        lastScoreSummary = result.scoreSummary
    }
}
