package com.golf.analyzer.analysis

import android.content.Context
import android.graphics.Bitmap
import com.golf.analyzer.SwingPhase
import com.golf.analyzer.data.CapturedPose
import com.golf.analyzer.ml.PoseClassifier
import com.golf.analyzer.ml.PoseDetector
import java.io.File
import java.io.FileOutputStream

class SwingCaptureManager(
    private val context: Context,
    private val onPhaseCaptured: (phase: SwingPhase, count: Int) -> Unit,
    private val onAllCaptured: (poses: Map<SwingPhase, CapturedPose>) -> Unit
) {
    private val capturedPoses = mutableMapOf<SwingPhase, CapturedPose>()
    private val detector by lazy { PoseDetector(context) }
    private val analyzer  = BiomechanicsAnalyzer()
    private val scorer    = SwingScorer()

    val capturedCount get() = capturedPoses.size
    val isComplete    get() = capturedPoses.size == SwingPhase.values().size

    fun processFrame(bitmap: Bitmap) {
        val keypoints = try { detector.detect(bitmap) }
        catch (e: Exception) { return }
        if (keypoints.isEmpty()) return

        val phase = PoseClassifier.classify(keypoints)
        val bio   = analyzer.analyze(keypoints, bitmap.width, bitmap.height)
        val score = scorer.compute(bio, phase)

        // 如果该阶段已有，只在新帧分数更高时替换
        val existing = capturedPoses[phase]
        if (existing != null && existing.score.total >= score.total) return

        val path = saveFrame(bitmap, phase)
        capturedPoses[phase] = CapturedPose(
            phase        = phase,
            bitmap       = bitmap,
            filePath     = path,
            biomechanics = bio,
            score        = score
        )
        onPhaseCaptured(phase, capturedPoses.size)
        if (isComplete) onAllCaptured(capturedPoses.toMap())
    }

    private fun saveFrame(bmp: Bitmap, phase: SwingPhase): String {
        val dir  = File(context.filesDir, "swing_frames").apply { mkdirs() }
        val file = File(dir, "${phase.name}_${System.currentTimeMillis()}.jpg")
        FileOutputStream(file).use { out ->
            bmp.compress(Bitmap.CompressFormat.JPEG, 90, out)
        }
        return file.absolutePath
    }

    fun getResults(): Map<SwingPhase, CapturedPose> = capturedPoses.toMap()
    fun reset() = capturedPoses.clear()
    fun close() = detector.close()
}
