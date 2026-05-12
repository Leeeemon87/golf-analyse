package com.golf.analyzer.net

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import com.golf.analyzer.SwingPhase
import com.golf.analyzer.data.BiomechanicsData
import com.golf.analyzer.data.CapturedPose
import com.golf.analyzer.data.ProComparison
import com.golf.analyzer.data.SwingScore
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
        val summaryImagePath: String?,
        val pro: String
    )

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

        saveLastAnalysis(body)
        return parseResult(JSONObject(body))
    }

    fun loadLastAnalysis(): BackendAnalysisResult? {
        val file = lastAnalysisFile()
        if (!file.exists()) return null
        return parseResult(JSONObject(file.readText(Charsets.UTF_8)))
    }

    private fun parseResult(root: JSONObject): BackendAnalysisResult {
        val pro = root.optString("pro", "Rory McIlroy")
        val summaryPath = root.optString("summaryImage", "")
            .takeIf { it.isNotBlank() }
            ?.let { saveBase64Image(it, "summary_sequence_${System.currentTimeMillis()}.jpg").first }

        val poses = linkedMapOf<SwingPhase, CapturedPose>()
        val poseList = mutableListOf<CapturedPose>()
        val array = root.getJSONArray("poses")
        for (i in 0 until array.length()) {
            val item = array.getJSONObject(i)
            val phaseName = item.getString("phase")
            val phase = runCatching { SwingPhase.valueOf(phaseName) }.getOrNull()
                ?: SwingPhase.values()[i.coerceIn(0, SwingPhase.values().lastIndex)]
            val (path, bitmap) = saveBase64Image(item.getString("image"), "${phase.name}_${System.currentTimeMillis()}.jpg")
            val bio = parseBiomechanics(item.getJSONObject("biomechanics"))
            val score = parseScore(item.getJSONObject("score"))
            val comparison = item.optJSONObject("comparison")?.let { parseComparison(it) }
            val proReference = item.optJSONObject("proReference")
            val proReferencePath = proReference
                ?.optString("image")
                ?.takeIf { it.isNotBlank() }
                ?.let { saveBase64Image(it, "${phase.name}_pro_${System.currentTimeMillis()}.jpg").first }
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
        return BackendAnalysisResult(poses = poses, poseList = poseList, summaryImagePath = summaryPath, pro = pro)
    }

    private fun saveBase64Image(base64: String, fileName: String): Pair<String, android.graphics.Bitmap> {
        val bytes = Base64.decode(base64, Base64.DEFAULT)
        val bitmap = decodeSampledBitmap(bytes)
            ?: throw IllegalStateException("后端返回的图片无法解析")
        val dir = File(context.filesDir, "backend_frames").apply { mkdirs() }
        val file = File(dir, fileName)
        FileOutputStream(file).use { it.write(bytes) }
        return file.absolutePath to bitmap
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

    private fun saveLastAnalysis(body: String) {
        lastAnalysisFile().writeText(body, Charsets.UTF_8)
    }

    private fun lastAnalysisFile(): File {
        return File(context.filesDir, "last_backend_analysis.json")
    }
}
