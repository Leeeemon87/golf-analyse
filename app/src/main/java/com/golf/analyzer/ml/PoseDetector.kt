package com.golf.analyzer.ml

import android.content.Context
import android.graphics.Bitmap
import org.tensorflow.lite.Interpreter
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel

class PoseDetector(context: Context) {

    companion object {
        const val NUM_KEYPOINTS = 17
        private const val MODEL_FILE    = "yolov8_pose.tflite"
        private const val INPUT_SIZE    = 256
        private const val CONF_THRESHOLD = 0.3f
        private const val KP_THRESHOLD  = 0.3f
        private const val NUM_DETECTIONS = 1344
    }

    data class Keypoint(
        val y: Float,
        val x: Float,
        val score: Float
    )

    private val interpreter: Interpreter

    init {
        val options = Interpreter.Options().apply {
            setNumThreads(4)
        }
        interpreter = Interpreter(loadModel(context), options)
    }

    private fun loadModel(context: Context): ByteBuffer {
        val fd = context.assets.openFd(MODEL_FILE)
        return FileInputStream(fd.fileDescriptor).channel.map(
            FileChannel.MapMode.READ_ONLY,
            fd.startOffset,
            fd.declaredLength
        )
    }

    fun detect(bitmap: Bitmap): List<Keypoint> {
        val resized = Bitmap.createScaledBitmap(bitmap, INPUT_SIZE, INPUT_SIZE, true)

        // 输入 buffer [1, 256, 256, 3] float32
        val inputBuffer = ByteBuffer.allocateDirect(
            1 * INPUT_SIZE * INPUT_SIZE * 3 * 4
        ).apply { order(ByteOrder.nativeOrder()) }

        val pixels = IntArray(INPUT_SIZE * INPUT_SIZE)
        resized.getPixels(pixels, 0, INPUT_SIZE, 0, 0, INPUT_SIZE, INPUT_SIZE)
        for (px in pixels) {
            inputBuffer.putFloat(((px shr 16) and 0xFF) / 255f)
            inputBuffer.putFloat(((px shr 8)  and 0xFF) / 255f)
            inputBuffer.putFloat((px           and 0xFF) / 255f)
        }
        inputBuffer.rewind()

        // 输出 shape: [1, 56, 1344]
        val outputBuffer = Array(1) { Array(56) { FloatArray(NUM_DETECTIONS) } }
        interpreter.run(inputBuffer, outputBuffer)

        return parsePose(outputBuffer[0], bitmap.width, bitmap.height)
    }

    private fun parsePose(output: Array<FloatArray>, imgW: Int, imgH: Int): List<Keypoint> {
        var bestConf  = CONF_THRESHOLD
        var bestIndex = -1

        for (i in 0 until NUM_DETECTIONS) {
            val conf = output[4][i]
            if (conf > bestConf) {
                bestConf  = conf
                bestIndex = i
            }
        }

        if (bestIndex == -1) return emptyList()

        val keypoints = Array(NUM_KEYPOINTS) { Keypoint(0f, 0f, 0f) }
        for (k in 0 until NUM_KEYPOINTS) {
            val baseIdx = 5 + k * 3
            val kpX     = output[baseIdx][bestIndex]       / INPUT_SIZE
            val kpY     = output[baseIdx + 1][bestIndex]   / INPUT_SIZE
            val kpScore = output[baseIdx + 2][bestIndex]

            keypoints[k] = Keypoint(
                y     = kpY.coerceIn(0f, 1f),
                x     = kpX.coerceIn(0f, 1f),
                score = if (kpScore > KP_THRESHOLD) kpScore else 0f
            )
        }
        return keypoints.toList()
    }

    fun close() = interpreter.close()
}