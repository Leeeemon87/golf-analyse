package com.golf.analyzer.analysis

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import com.golf.analyzer.SwingPhase
import com.golf.analyzer.data.CapturedPose
import com.golf.analyzer.ml.PoseClassifier
import com.golf.analyzer.ml.PoseDetector
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class VideoAnalyzer(private val context: Context) {

    private val detector  = PoseDetector(context)
    private val analyzer  = BiomechanicsAnalyzer()
    private val scorer    = SwingScorer()

    data class AnalysisProgress(
        val current: Int,
        val total: Int,
        val message: String
    )

    /**
     * 从视频中提取帧，分析并返回10个阶段的姿势
     * onProgress: 进度回调
     */
    suspend fun analyzeVideo(
        uri: Uri,
        onProgress: (AnalysisProgress) -> Unit
    ): Map<SwingPhase, CapturedPose> = withContext(Dispatchers.IO) {

        val retriever = MediaMetadataRetriever()
        retriever.setDataSource(context, uri)

        // 获取视频时长（微秒）
        val durationMs = retriever.extractMetadata(
            MediaMetadataRetriever.METADATA_KEY_DURATION
        )?.toLong() ?: 0L
        val durationUs = durationMs * 1000

        // 每隔一段时间取一帧，最多取100帧
        val frameCount = 100
        val interval = durationUs / frameCount

        val capturedPoses = mutableMapOf<SwingPhase, CapturedPose>()
        val captureManager = SwingCaptureManager(
            context = context,
            onPhaseCaptured = { _, _ -> },
            onAllCaptured = { }
        )

        onProgress(AnalysisProgress(0, frameCount, "开始分析视频..."))

        for (i in 0 until frameCount) {
            if (capturedPoses.size == SwingPhase.values().size) break

            val timeUs = i * interval
            val bitmap = try {
                retriever.getFrameAtTime(
                    timeUs,
                    MediaMetadataRetriever.OPTION_CLOSEST_SYNC
                )
            } catch (e: Exception) {
                null
            } ?: continue

            // 检测姿势
            val keypoints = try {
                detector.detect(bitmap)
            } catch (e: Exception) {
                continue
            }

            val phase = PoseClassifier.classify(keypoints)

            if (!capturedPoses.containsKey(phase)) {
                val bio   = analyzer.analyze(keypoints, bitmap.width, bitmap.height)
                val score = scorer.compute(bio, phase)
                val path  = saveBitmap(bitmap, phase)

                capturedPoses[phase] = CapturedPose(
                    phase        = phase,
                    bitmap       = bitmap,
                    filePath     = path,
                    biomechanics = bio,
                    score        = score
                )

                withContext(Dispatchers.Main) {
                    onProgress(AnalysisProgress(
                        current = capturedPoses.size,
                        total   = SwingPhase.values().size,
                        message = "已识别: ${phase.chineseName}"
                    ))
                }
            }

            withContext(Dispatchers.Main) {
                onProgress(AnalysisProgress(i + 1, frameCount, "分析帧 ${i + 1}/$frameCount"))
            }
        }

        retriever.release()
        capturedPoses
    }

    private fun saveBitmap(bmp: Bitmap, phase: SwingPhase): String {
        val dir  = java.io.File(context.filesDir, "swing_frames").apply { mkdirs() }
        val file = java.io.File(dir, "${phase.name}_${System.currentTimeMillis()}.jpg")
        java.io.FileOutputStream(file).use { out ->
            bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, out)
        }
        return file.absolutePath
    }

    fun close() = detector.close()
}
