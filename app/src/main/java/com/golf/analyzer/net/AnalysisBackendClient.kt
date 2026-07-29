package com.golf.analyzer.net

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import com.golf.analyzer.SwingPhase
import com.golf.analyzer.data.BiomechanicsData
import com.golf.analyzer.data.CapturedPose
import com.golf.analyzer.data.LocalTrainingAdvice
import com.golf.analyzer.data.LocalTrainingRecommendation
import com.golf.analyzer.data.PersonalizedTrainingPlan
import com.golf.analyzer.data.ProComparison
import com.golf.analyzer.data.ScorePhaseSummary
import com.golf.analyzer.data.ScoreSummary
import com.golf.analyzer.data.SwingScore
import com.golf.analyzer.data.SwingTempoAnalysis
import com.golf.analyzer.data.TrainingPoseScore
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

class AnalysisBackendClient(
    private val context: Context,
    private val baseUrl: String = "http://10.0.2.2:8000"
) {

    data class BackendAnalysisResult(
        val poses: Map<SwingPhase, CapturedPose>,
        val poseList: List<CapturedPose>,
        val totalScore: Float,
        val algorithmVersion: String?,
        val summaryImagePath: String?,
        val pro: String,
        val historyId: String? = null,
        val tempo: SwingTempoAnalysis? = null,
        val scoreSummary: ScoreSummary? = null
    )

    data class AnalysisHistoryItem(
        val id: String,
        val pro: String,
        val totalScore: Float,
        val grade: String,
        val poseCount: Int,
        val createdAtMillis: Long,
        val algorithmVersion: String? = null,
        val tempoScore: Float? = null,
        val tempoRatio: Float? = null
    )

    data class HistoryComparisonRecord(
        val id: String,
        val pro: String,
        val totalScore: Float,
        val createdAtMillis: Long,
        val algorithmVersion: String?,
        val poses: List<HistoryComparisonPose>,
        val tempo: SwingTempoAnalysis? = null
    )

    data class HistoryComparisonPose(
        val phaseName: String,
        val displayName: String,
        val chineseName: String,
        val positionIndex: Int,
        val score: Float,
        val imagePath: String
    )

    enum class ProReferenceMode(
        val apiValue: String,
        val contentType: String,
        val fileName: String
    ) {
        IMAGE("image", "image/jpeg", "reference.jpg"),
        VIDEO("video", "video/mp4", "reference.mp4")
    }

    fun analyzeVideo(uri: Uri, pro: String): BackendAnalysisResult {
        val encodedPro = URLEncoder.encode(pro, "UTF-8")
        val boundary = "GolfAnalyzerBoundary${System.currentTimeMillis()}"
        val connection = (URL("$baseUrl/analyze?pro=$encodedPro").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 15_000
            readTimeout = 240_000
            doOutput = true
            setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
            setRequestProperty("Accept", "application/json")
        }

        BufferedOutputStream(connection.outputStream).use { output ->
            output.write("--$boundary\r\n".toByteArray())
            output.write("Content-Disposition: form-data; name=\"video\"; filename=\"swing.mp4\"\r\n".toByteArray())
            output.write("Content-Type: video/mp4\r\n\r\n".toByteArray())
            context.contentResolver.openInputStream(uri)?.use { input ->
                val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                while (true) {
                    val read = input.read(buffer)
                    if (read <= 0) break
                    output.write(buffer, 0, read)
                }
            } ?: throw IllegalArgumentException("无法读取选择的视频")
            output.write("\r\n--$boundary--\r\n".toByteArray())
            output.flush()
        }

        val responseCode = connection.responseCode
        val stream = if (responseCode in 200..299) connection.inputStream else connection.errorStream
        val body = stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        connection.disconnect()

        if (responseCode !in 200..299) {
            val detail = runCatching { JSONObject(body).optString("detail") }.getOrNull()
            throw IllegalStateException(detail?.takeIf { it.isNotBlank() } ?: "后端分析失败: HTTP $responseCode")
        }

        val historyId = saveAnalysis(body)
        return parseResult(
            root = JSONObject(body),
            cacheKey = "current_${System.currentTimeMillis()}",
            historyId = historyId
        )
    }

    fun importProReference(uri: Uri, pro: String, mode: ProReferenceMode): BackendAnalysisResult {
        val encodedPro = URLEncoder.encode(pro, "UTF-8")
        val boundary = "GolfAnalyzerBoundary${System.currentTimeMillis()}"
        val connection = (URL("$baseUrl/pro-reference?pro=$encodedPro&mode=${mode.apiValue}").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 15_000
            readTimeout = 240_000
            doOutput = true
            setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
            setRequestProperty("Accept", "application/json")
        }

        BufferedOutputStream(connection.outputStream).use { output ->
            output.write("--$boundary\r\n".toByteArray())
            output.write("Content-Disposition: form-data; name=\"file\"; filename=\"${mode.fileName}\"\r\n".toByteArray())
            output.write("Content-Type: ${mode.contentType}\r\n\r\n".toByteArray())
            context.contentResolver.openInputStream(uri)?.use { input ->
                val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                while (true) {
                    val read = input.read(buffer)
                    if (read <= 0) break
                    output.write(buffer, 0, read)
                }
            } ?: throw IllegalArgumentException("无法读取选择的明星参考素材")
            output.write("\r\n--$boundary--\r\n".toByteArray())
            output.flush()
        }

        val responseCode = connection.responseCode
        val stream = if (responseCode in 200..299) connection.inputStream else connection.errorStream
        val body = stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        connection.disconnect()

        if (responseCode !in 200..299) {
            val detail = runCatching { JSONObject(body).optString("detail") }.getOrNull()
            throw IllegalStateException(detail?.takeIf { it.isNotBlank() } ?: "明星参考导入失败: HTTP $responseCode")
        }

        return parseResult(JSONObject(body))
    }

    fun requestTrainingAdvice(
        sessionScore: Float,
        comparisonPlayer: String,
        poses: List<TrainingPoseScore>,
        plan: PersonalizedTrainingPlan,
        tempo: SwingTempoAnalysis?
    ): LocalTrainingAdvice {
        val requestJson = JSONObject().apply {
            put("sessionScore", sessionScore.toDouble())
            put("comparisonPlayer", comparisonPlayer)
            put("phases", JSONArray().apply {
                poses.forEach { pose ->
                    put(JSONObject().apply {
                        put("phaseName", pose.phaseName)
                        put("displayName", pose.displayName)
                        put("chineseName", pose.chineseName)
                        put("score", pose.score.toDouble())
                        pose.coachTip?.takeIf { it.isNotBlank() }?.let { put("coachTip", it) }
                    })
                }
            })
            put("exercises", JSONArray().apply {
                plan.exercises.forEach { exercise ->
                    put(JSONObject().apply {
                        put("title", exercise.title)
                        put("reason", exercise.reason)
                        put("instructions", exercise.instructions)
                        put("durationMinutes", exercise.durationMinutes)
                    })
                }
            })
            tempo?.let {
                put("tempo", JSONObject().apply {
                    put("ratio", it.ratio.toDouble())
                    put("score", it.score.toDouble())
                    put("rating", it.rating)
                    put("advice", JSONArray(it.advice))
                })
            }
        }
        val connection = (URL("$baseUrl/training-advice").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 5_000
            readTimeout = 120_000
            doOutput = true
            setRequestProperty("Accept", "application/json")
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
        }
        connection.outputStream.use { output ->
            output.write(requestJson.toString().toByteArray(Charsets.UTF_8))
        }
        val responseCode = connection.responseCode
        val stream = if (responseCode in 200..299) connection.inputStream else connection.errorStream
        val body = stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        connection.disconnect()
        if (responseCode !in 200..299) {
            val detail = runCatching { JSONObject(body).optString("detail") }.getOrNull()
            throw IllegalStateException(
                detail?.takeIf { it.isNotBlank() } ?: "训练建议生成失败: HTTP $responseCode"
            )
        }
        val root = JSONObject(body)
        val recommendationJson = root.optJSONArray("recommendations") ?: JSONArray()
        val recommendations = buildList {
            for (index in 0 until recommendationJson.length()) {
                recommendationJson.optJSONObject(index)?.let { item ->
                    val title = item.optString("title").trim()
                    val action = item.optString("action").trim()
                    if (title.isNotEmpty() && action.isNotEmpty()) {
                        add(
                            LocalTrainingRecommendation(
                                title = title,
                                action = action,
                                reason = item.optString("reason").trim()
                            )
                        )
                    }
                }
            }
        }
        if (recommendations.isEmpty()) {
            throw IllegalStateException("训练建议响应不完整")
        }
        return LocalTrainingAdvice(
            summary = root.optString("summary", "已根据本轮结果生成训练重点。"),
            recommendations = recommendations,
            safetyNote = root.optString("safetyNote"),
            generator = root.optString("generator", "rule-fallback"),
            model = root.optString("model", "Qwen2.5-0.5B-Instruct Q4_K_M"),
            inferenceMs = root.optDouble("inferenceMs", 0.0).toFloat(),
            fallbackReason = root.optString("fallbackReason")
                .trim()
                .takeIf { it.isNotEmpty() && it != "null" }
        )
    }

    fun loadLastAnalysis(): BackendAnalysisResult? {
        val file = lastAnalysisFile()
        if (!file.exists()) return null
        return parseResult(
            root = JSONObject(file.readText(Charsets.UTF_8)),
            cacheKey = "legacy_last",
            historyId = LEGACY_HISTORY_ID
        )
    }

    fun listAnalysisHistory(): List<AnalysisHistoryItem> {
        val historyFiles = historyDirectory()
            .listFiles { file -> file.isFile && file.name.startsWith(HISTORY_FILE_PREFIX) && file.extension == "json" }
            .orEmpty()
            .sortedByDescending { historyTimestamp(it) }

        if (historyFiles.isEmpty()) {
            val legacy = lastAnalysisFile()
            return if (legacy.exists()) {
                listOfNotNull(parseHistoryItem(legacy, LEGACY_HISTORY_ID))
            } else {
                emptyList()
            }
        }
        return historyFiles.mapNotNull { parseHistoryItem(it, it.name) }
    }

    fun loadAnalysisHistory(id: String): BackendAnalysisResult? {
        val file = resolveHistoryFile(id)
        if (!file.exists()) return null
        val cacheKey = id.replace(Regex("[^A-Za-z0-9_-]"), "_")
        return parseResult(
            root = JSONObject(file.readText(Charsets.UTF_8)),
            cacheKey = cacheKey,
            historyId = id
        )
    }

    fun loadHistoryForComparison(id: String): HistoryComparisonRecord? {
        val file = resolveHistoryFile(id)
        if (!file.exists()) return null
        return runCatching {
            val root = JSONObject(file.readText(Charsets.UTF_8))
            val cacheKey = id.replace(Regex("[^A-Za-z0-9_-]"), "_")
            val posesJson = root.optJSONArray("poses") ?: JSONArray()
            val poses = buildList {
                for (index in 0 until posesJson.length()) {
                    val pose = posesJson.getJSONObject(index)
                    val phaseName = pose.optString("phase", "PHASE_${index + 1}")
                    val imagePath = saveBase64File(
                        pose.getString("image"),
                        "${cacheKey}_${index + 1}_${phaseName}.jpg",
                        "comparison_frames"
                    )
                    add(
                        HistoryComparisonPose(
                            phaseName = phaseName,
                            displayName = pose.optString("displayName", phaseName),
                            chineseName = pose.optString("chineseName", "阶段 ${index + 1}"),
                            positionIndex = pose.optInt("positionIndex", index + 1),
                            score = pose.optJSONObject("score")?.optDouble("total", 0.0)?.toFloat() ?: 0f,
                            imagePath = imagePath
                        )
                    )
                }
            }.sortedBy { it.positionIndex }
            val averageScore = poses.map { it.score }.average().takeIf { !it.isNaN() }?.toFloat() ?: 0f
            HistoryComparisonRecord(
                id = id,
                pro = root.optString("pro", "Rory McIlroy"),
                totalScore = root.optDouble("totalScore", averageScore.toDouble()).toFloat(),
                createdAtMillis = historyTimestamp(file),
                algorithmVersion = parseAlgorithmVersion(root),
                poses = poses,
                tempo = root.optJSONObject("tempo")?.let { parseTempo(it) }
            )
        }.getOrNull()
    }

    private fun parseResult(
        root: JSONObject,
        cacheKey: String = "preview_${System.currentTimeMillis()}",
        historyId: String? = null
    ): BackendAnalysisResult {
        val pro = root.optString("pro", "Rory McIlroy")
        val summaryPath = root.optString("summaryImage", "")
            .takeIf { it.isNotBlank() }
            ?.let { saveBase64Image(it, "${cacheKey}_summary.jpg").first }

        val poses = linkedMapOf<SwingPhase, CapturedPose>()
        val poseList = mutableListOf<CapturedPose>()
        val array = root.getJSONArray("poses")
        for (i in 0 until array.length()) {
            val item = array.getJSONObject(i)
            val phaseName = item.getString("phase")
            val phase = runCatching { SwingPhase.valueOf(phaseName) }.getOrNull()
                ?: SwingPhase.values()[i.coerceIn(0, SwingPhase.values().lastIndex)]
            val frameKey = "${cacheKey}_${i + 1}_${phaseName}"
            val (path, bitmap) = saveBase64Image(item.getString("image"), "${frameKey}.jpg")
            val bio = parseBiomechanics(item.getJSONObject("biomechanics"))
            val score = parseScore(item.getJSONObject("score"))
            val comparison = item.optJSONObject("comparison")?.let { parseComparison(it) }
            val proReference = item.optJSONObject("proReference")
            val proReferencePath = proReference
                ?.optString("image")
                ?.takeIf { it.isNotBlank() }
                ?.let { saveBase64Image(it, "${frameKey}_pro.jpg").first }
            val capturedPose = CapturedPose(
                phase = phase,
                bitmap = bitmap,
                filePath = path,
                biomechanics = bio,
                score = score,
                phaseName = phaseName,
                displayName = item.optString("displayName", phase.displayName),
                chineseName = item.optString("chineseName", phase.chineseName),
                positionIndex = item.optInt("positionIndex", i + 1),
                comparison = comparison,
                proReferenceImagePath = proReferencePath,
                proReferenceNote = proReference?.optString("note")?.takeIf { it.isNotBlank() },
                proReferenceSourceUrl = proReference?.optString("sourceUrl")?.takeIf { it.isNotBlank() },
                proReferenceMode = proReference?.optString("mode")?.takeIf { it.isNotBlank() }
            )
            poses[phase] = capturedPose
            poseList.add(capturedPose)
        }
        return BackendAnalysisResult(
            poses = poses,
            poseList = poseList,
            totalScore = root.optDouble(
                "totalScore",
                poseList.map { it.score.total }.average().takeIf { !it.isNaN() } ?: 0.0
            ).toFloat().takeIf { it.isFinite() }?.coerceIn(0f, 100f) ?: 0f,
            algorithmVersion = parseAlgorithmVersion(root),
            summaryImagePath = summaryPath,
            pro = pro,
            historyId = historyId,
            tempo = root.optJSONObject("tempo")?.let { parseTempo(it) },
            scoreSummary = root.optJSONObject("scoreSummary")?.let { parseScoreSummary(it) }
        )
    }

    private fun saveBase64Image(base64: String, fileName: String): Pair<String, android.graphics.Bitmap> {
        val bytes = Base64.decode(base64, Base64.DEFAULT)
        val bitmap = decodeSampledBitmap(bytes)
            ?: throw IllegalStateException("后端返回的图片无法解析")
        val dir = File(context.filesDir, "backend_frames").apply { mkdirs() }
        val file = File(dir, fileName)
        if (!file.exists()) {
            FileOutputStream(file).use { it.write(bytes) }
        }
        return file.absolutePath to bitmap
    }

    private fun saveBase64File(base64: String, fileName: String, directoryName: String): String {
        val dir = File(context.filesDir, directoryName).apply { mkdirs() }
        val file = File(dir, File(fileName).name)
        if (!file.exists()) {
            val bytes = Base64.decode(base64, Base64.DEFAULT)
            FileOutputStream(file).use { it.write(bytes) }
        }
        return file.absolutePath
    }

    private fun decodeSampledBitmap(bytes: ByteArray, maxSize: Int = 720): Bitmap? {
        val bounds = BitmapFactory.Options().apply {
            inJustDecodeBounds = true
        }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)

        val options = BitmapFactory.Options().apply {
            inSampleSize = calculateInSampleSize(bounds.outWidth, bounds.outHeight, maxSize)
        }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
    }

    private fun calculateInSampleSize(width: Int, height: Int, maxSize: Int): Int {
        var sample = 1
        var halfWidth = width / 2
        var halfHeight = height / 2
        while (halfWidth / sample >= maxSize || halfHeight / sample >= maxSize) {
            sample *= 2
        }
        return sample.coerceAtLeast(1)
    }

    private fun parseBiomechanics(json: JSONObject) = BiomechanicsData(
        xFactor = json.optDouble("xFactor").toFloat(),
        shoulderAngle = json.optDouble("shoulderAngle").toFloat(),
        hipAngle = json.optDouble("hipAngle").toFloat(),
        spineTilt = json.optDouble("spineTilt").toFloat(),
        armSymmetry = json.optDouble("armSymmetry").toFloat(),
        headOffset = json.optDouble("headOffset").toFloat(),
        weightBalance = json.optDouble("weightBalance").toFloat(),
        xfStretch = json.optDouble("xfStretch").toFloat()
    )

    private fun parseScore(json: JSONObject) = SwingScore(
        total = json.optDouble("total").toFloat(),
        grade = json.optString("grade", "BEGINNER"),
        details = parseFloatMap(json.optJSONObject("details")),
        tips = parseStringList(json.optJSONArray("tips"))
    )

    private fun parseComparison(json: JSONObject) = ProComparison(
        player = json.optString("player", "Rory McIlroy"),
        score = json.optDouble("score").toFloat(),
        deltas = parseFloatMap(json.optJSONObject("deltas")),
        advice = parseStringList(json.optJSONArray("advice"))
    )

    private fun parseTempo(json: JSONObject) = SwingTempoAnalysis(
        backswingMs = json.optDouble("backswingMs").toFloat(),
        downswingMs = json.optDouble("downswingMs").toFloat(),
        transitionMs = json.optDouble("transitionMs").toFloat(),
        followThroughMs = json.optDouble("followThroughMs").toFloat(),
        totalSwingMs = json.optDouble("totalSwingMs").toFloat(),
        ratio = json.optDouble("ratio").toFloat(),
        score = json.optDouble("score").toFloat(),
        rating = json.optString("rating", "待评估"),
        advice = parseStringList(json.optJSONArray("advice"))
    )

    private fun parseScoreSummary(json: JSONObject) = ScoreSummary(
        confidence = json.optDouble("confidence").toFloat(),
        confidenceLevel = json.optString("confidenceLevel", "待评估"),
        phaseSpread = json.optDouble("phaseSpread").toFloat(),
        consistencyScore = json.optDouble("consistencyScore").toFloat(),
        referenceCoverage = json.optDouble("referenceCoverage").toFloat(),
        analyzedPhaseCount = json.optInt("analyzedPhaseCount"),
        strongestPhase = json.optJSONObject("strongestPhase")?.let { parseScorePhaseSummary(it) },
        weakestPhase = json.optJSONObject("weakestPhase")?.let { parseScorePhaseSummary(it) },
        components = parseFloatMap(json.optJSONObject("components")),
        message = json.optString("message")
    )

    private fun parseScorePhaseSummary(json: JSONObject) = ScorePhaseSummary(
        phase = json.optString("phase"),
        displayName = json.optString("displayName"),
        chineseName = json.optString("chineseName", json.optString("displayName", "阶段")),
        positionIndex = json.optInt("positionIndex"),
        score = json.optDouble("score").toFloat()
    )

    private fun parseAlgorithmVersion(root: JSONObject): String? =
        root.optJSONObject("analysisDiagnostics")
            ?.optString("algorithmVersion")
            ?.trim()
            ?.takeIf { it.isNotEmpty() }

    private fun parseFloatMap(json: JSONObject?): Map<String, Float> {
        if (json == null) return emptyMap()
        return buildMap {
            val keys = json.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                put(key, json.optDouble(key).toFloat())
            }
        }
    }

    private fun parseStringList(array: JSONArray?): List<String> {
        if (array == null) return emptyList()
        return buildList {
            for (i in 0 until array.length()) add(array.optString(i))
        }
    }

    private fun saveAnalysis(body: String): String {
        migrateLegacyAnalysisIfNeeded()
        lastAnalysisFile().writeText(body, Charsets.UTF_8)
        val historyFile = File(historyDirectory(), "$HISTORY_FILE_PREFIX${System.currentTimeMillis()}.json")
        historyFile.writeText(body, Charsets.UTF_8)
        trimHistory()
        return historyFile.name
    }

    private fun lastAnalysisFile(): File {
        return File(context.filesDir, "last_backend_analysis.json")
    }

    private fun resolveHistoryFile(id: String): File {
        return if (id == LEGACY_HISTORY_ID) {
            lastAnalysisFile()
        } else {
            File(historyDirectory(), File(id).name)
        }
    }

    private fun historyDirectory(): File {
        return File(context.filesDir, "analysis_history").apply { mkdirs() }
    }

    private fun migrateLegacyAnalysisIfNeeded() {
        val legacy = lastAnalysisFile()
        val historyDir = historyDirectory()
        if (!legacy.exists() || historyDir.listFiles()?.isNotEmpty() == true) return
        val legacyTimestamp = legacy.lastModified()
        val migrated = File(historyDir, "$HISTORY_FILE_PREFIX${legacyTimestamp}.json")
        legacy.copyTo(migrated, overwrite = false)
        migrated.setLastModified(legacyTimestamp)
    }

    private fun trimHistory() {
        historyDirectory()
            .listFiles { file -> file.isFile && file.name.startsWith(HISTORY_FILE_PREFIX) && file.extension == "json" }
            .orEmpty()
            .sortedByDescending { historyTimestamp(it) }
            .drop(MAX_HISTORY_COUNT)
            .forEach { historyFile ->
                if (historyFile.delete()) {
                    deleteComparisonFrames(historyFile.name)
                }
            }
    }

    private fun deleteComparisonFrames(historyId: String) {
        val cacheKey = historyId.replace(Regex("[^A-Za-z0-9_-]"), "_")
        File(context.filesDir, "comparison_frames")
            .listFiles { file -> file.isFile && file.name.startsWith("${cacheKey}_") }
            .orEmpty()
            .forEach { it.delete() }
    }

    private fun parseHistoryItem(file: File, id: String): AnalysisHistoryItem? = runCatching {
        val root = JSONObject(file.readText(Charsets.UTF_8))
        val score = root.optDouble("totalScore", 0.0).toFloat()
        val poseCount = root.optJSONArray("poses")?.length() ?: 0
        val tempo = root.optJSONObject("tempo")
        AnalysisHistoryItem(
            id = id,
            pro = root.optString("pro", "Rory McIlroy"),
            totalScore = score,
            grade = gradeForScore(score),
            poseCount = poseCount,
            createdAtMillis = historyTimestamp(file),
            algorithmVersion = parseAlgorithmVersion(root),
            tempoScore = tempo?.optDouble("score")?.toFloat(),
            tempoRatio = tempo?.optDouble("ratio")?.toFloat()
        )
    }.getOrNull()

    private fun historyTimestamp(file: File): Long {
        return file.name
            .removePrefix(HISTORY_FILE_PREFIX)
            .removeSuffix(".json")
            .toLongOrNull()
            ?: file.lastModified()
    }

    private fun gradeForScore(score: Float): String = when {
        score >= 85f -> "PRO"
        score >= 70f -> "ADVANCED"
        score >= 55f -> "INTER"
        else -> "BEGINNER"
    }

    companion object {
        private const val MAX_HISTORY_COUNT = 20
        private const val HISTORY_FILE_PREFIX = "analysis_"
        private const val LEGACY_HISTORY_ID = "legacy_last"
    }
}
