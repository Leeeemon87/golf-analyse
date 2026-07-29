package com.golf.analyzer

import android.Manifest
import android.app.ProgressDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.widget.ArrayAdapter
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.CameraSelector
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.FallbackStrategy
import androidx.camera.video.FileOutputOptions
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.golf.analyzer.databinding.ActivityMainBinding
import com.golf.analyzer.net.AnalysisBackendClient
import com.golf.analyzer.ui.applySystemBarPadding
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private val backendClient by lazy { AnalysisBackendClient(this) }
    private val proOptions = listOf(
        "Nelly Korda",
        "Rory McIlroy",
        "Tiger Woods",
        "Annika Sorenstam",
        "Stuart Appleby",
        "Ernie Els",
        "Tommy Fleetwood",
        "Adam Scott",
        "Justin Rose"
    )
    private var selectedPro = "Rory McIlroy"
    private var cameraProvider: ProcessCameraProvider? = null
    private var videoCapture: VideoCapture<Recorder>? = null
    private var activeRecording: Recording? = null
    private var recordingStopRequested = false
    private var lastDisplayedRecordingSecond = -1L
    private var uploadInProgress = false
    private var pendingReferenceMode: AnalysisBackendClient.ProReferenceMode? = null

    private val cameraPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) startCamera()
        else Toast.makeText(this, "需要相机权限", Toast.LENGTH_SHORT).show()
    }

    private val videoPicker = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) {
            analyzeVideo(uri)
        } else {
            uploadInProgress = false
            startCamera()
        }
    }

    private val proReferencePicker = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        val mode = pendingReferenceMode
        pendingReferenceMode = null
        if (uri != null && mode != null) {
            importProReference(uri, mode)
        } else {
            uploadInProgress = false
            startCamera()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.root.applySystemBarPadding()

        binding.spinnerPro.adapter = ArrayAdapter(
            this,
            R.layout.item_pro_spinner,
            proOptions
        ).apply {
            setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        }
        binding.spinnerPro.setSelection(proOptions.indexOf(selectedPro).coerceAtLeast(0))

        binding.tvStatus.text = "请将全身置于画面中央，录制或上传挥杆视频"
        binding.tvCount.text = "后端分析"
        binding.progressBar.progress = 0

        binding.btnReset.setOnClickListener {
            binding.progressBar.progress = 0
            binding.tvCount.text = "后端分析"
            binding.tvStatus.text = "请将全身置于画面中央，录制或上传挥杆视频"
        }

        binding.btnUploadVideo.setOnClickListener {
            selectedPro = binding.spinnerPro.selectedItem?.toString() ?: selectedPro
            uploadInProgress = true
            stopCamera()
            videoPicker.launch("video/*")
        }

        binding.btnRecordVideo.setOnClickListener {
            if (activeRecording == null) {
                startSwingRecording()
            } else {
                stopSwingRecording()
            }
        }

        binding.btnImportProImage.setOnClickListener {
            selectedPro = binding.spinnerPro.selectedItem?.toString() ?: selectedPro
            uploadInProgress = true
            pendingReferenceMode = AnalysisBackendClient.ProReferenceMode.IMAGE
            stopCamera()
            proReferencePicker.launch("image/*")
        }

        binding.btnImportProVideo.setOnClickListener {
            selectedPro = binding.spinnerPro.selectedItem?.toString() ?: selectedPro
            uploadInProgress = true
            pendingReferenceMode = AnalysisBackendClient.ProReferenceMode.VIDEO
            stopCamera()
            proReferencePicker.launch("video/*")
        }

        binding.btnLastResult.setOnClickListener {
            startActivity(Intent(this, AnalysisHistoryActivity::class.java))
        }

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
            == PackageManager.PERMISSION_GRANTED
        ) {
            startCamera()
        } else {
            cameraPermission.launch(Manifest.permission.CAMERA)
        }
    }

    private fun startCamera() {
        if (uploadInProgress) return

        val providerFuture = ProcessCameraProvider.getInstance(this)
        providerFuture.addListener({
            if (uploadInProgress || isFinishing || isDestroyed) return@addListener
            val provider = providerFuture.get()
            cameraProvider = provider

            val preview = Preview.Builder().build().also {
                it.setSurfaceProvider(binding.viewFinder.surfaceProvider)
            }
            val recorder = Recorder.Builder()
                .setQualitySelector(
                    QualitySelector.fromOrderedList(
                        listOf(Quality.HD, Quality.SD),
                        FallbackStrategy.lowerQualityOrHigherThan(Quality.SD)
                    )
                )
                .build()
            val recordingCapture = VideoCapture.withOutput(recorder)
            videoCapture = recordingCapture

            try {
                provider.unbindAll()
                provider.bindToLifecycle(
                    this,
                    CameraSelector.DEFAULT_BACK_CAMERA,
                    preview,
                    recordingCapture
                )
            } catch (e: Exception) {
                videoCapture = null
                Toast.makeText(this, "无法启动相机录制：${e.message}", Toast.LENGTH_LONG).show()
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun startSwingRecording() {
        if (uploadInProgress) return
        val capture = videoCapture
        if (capture == null) {
            Toast.makeText(this, "相机正在准备，请稍后再试", Toast.LENGTH_SHORT).show()
            startCamera()
            return
        }

        selectedPro = binding.spinnerPro.selectedItem?.toString() ?: selectedPro
        val outputDir = File(cacheDir, "recorded_swings").apply { mkdirs() }
        val outputFile = File(outputDir, "swing_${System.currentTimeMillis()}.mp4")
        val outputOptions = FileOutputOptions.Builder(outputFile).build()

        recordingStopRequested = false
        lastDisplayedRecordingSecond = -1L
        setRecordingUi(true)
        activeRecording = capture.output
            .prepareRecording(this, outputOptions)
            .start(ContextCompat.getMainExecutor(this)) { event ->
                when (event) {
                    is VideoRecordEvent.Start -> {
                        binding.tvStatus.text = "正在录制挥杆：0 / $MAX_RECORDING_SECONDS 秒"
                    }

                    is VideoRecordEvent.Status -> {
                        val elapsedSeconds = event.recordingStats.recordedDurationNanos / 1_000_000_000L
                        if (elapsedSeconds != lastDisplayedRecordingSecond) {
                            lastDisplayedRecordingSecond = elapsedSeconds
                            binding.tvStatus.text =
                                "正在录制挥杆：$elapsedSeconds / $MAX_RECORDING_SECONDS 秒"
                            if (elapsedSeconds >= MAX_RECORDING_SECONDS && !recordingStopRequested) {
                                stopSwingRecording()
                            }
                        }
                    }

                    is VideoRecordEvent.Finalize -> {
                        activeRecording = null
                        recordingStopRequested = false
                        lastDisplayedRecordingSecond = -1L
                        setRecordingUi(false)

                        if (isFinishing || isDestroyed) {
                            outputFile.delete()
                            return@start
                        }
                        if (event.hasError()) {
                            outputFile.delete()
                            binding.tvStatus.text = "录制失败，请重新尝试"
                            Toast.makeText(
                                this,
                                "录制失败：${event.cause?.message ?: event.error}",
                                Toast.LENGTH_LONG
                            ).show()
                            return@start
                        }

                        binding.tvStatus.text = "录制完成，正在分析..."
                        uploadInProgress = true
                        stopCamera()
                        analyzeVideo(Uri.fromFile(outputFile), outputFile)
                    }
                }
            }
    }

    private fun stopSwingRecording() {
        if (recordingStopRequested) return
        recordingStopRequested = true
        binding.btnRecordVideo.isEnabled = false
        binding.tvStatus.text = "正在结束录制并准备分析..."
        activeRecording?.stop()
    }

    private fun setRecordingUi(isRecording: Boolean) {
        binding.btnRecordVideo.text = if (isRecording) "停止并分析" else "开始录制挥杆"
        binding.btnRecordVideo.isEnabled = true
        binding.btnUploadVideo.isEnabled = !isRecording
        binding.btnImportProImage.isEnabled = !isRecording
        binding.btnImportProVideo.isEnabled = !isRecording
        binding.btnLastResult.isEnabled = !isRecording
        binding.btnReset.isEnabled = !isRecording
        binding.spinnerPro.isEnabled = !isRecording
    }

    private fun analyzeVideo(uri: Uri, temporarySource: File? = null) {
        uploadInProgress = true
        @Suppress("DEPRECATION")
        val progressDialog = ProgressDialog(this).apply {
            setTitle("后端分析视频中")
            setMessage("正在发送到本机服务，请稍候...")
            setCancelable(false)
            setProgressStyle(ProgressDialog.STYLE_SPINNER)
            show()
        }

        lifecycleScope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    backendClient.analyzeVideo(uri, selectedPro)
                }

                if (result.poseList.isEmpty()) {
                    Toast.makeText(
                        this@MainActivity,
                        "未能识别到挥杆姿势，请换一个视频",
                        Toast.LENGTH_SHORT
                    ).show()
                    return@launch
                }

                applyResult(result)
                goToResult()
            } catch (e: Exception) {
                Toast.makeText(
                    this@MainActivity,
                    "后端不可用或分析失败：${e.message}",
                    Toast.LENGTH_LONG
                ).show()
            } finally {
                progressDialog.dismiss()
                temporarySource?.delete()
                uploadInProgress = false
            }
        }
    }

    private fun importProReference(uri: Uri, mode: AnalysisBackendClient.ProReferenceMode) {
        uploadInProgress = true
        @Suppress("DEPRECATION")
        val progressDialog = ProgressDialog(this).apply {
            setTitle("导入明星参考")
            setMessage("正在解析并生成八个动作定格图...")
            setCancelable(false)
            setProgressStyle(ProgressDialog.STYLE_SPINNER)
            show()
        }

        lifecycleScope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    backendClient.importProReference(uri, selectedPro, mode)
                }

                if (result.poseList.isEmpty()) {
                    Toast.makeText(
                        this@MainActivity,
                        "未能提取可用的明星参考动作帧",
                        Toast.LENGTH_SHORT
                    ).show()
                    return@launch
                }

                binding.tvStatus.text = "已为 $selectedPro 导入 ${result.poseList.size} 个参考动作"
                binding.tvCount.text = "明星参考：${if (mode == AnalysisBackendClient.ProReferenceMode.VIDEO) "视频" else "图片"}"
                binding.progressBar.progress = result.poseList.size.coerceAtMost(binding.progressBar.max)
                applyResult(result)
                goToResult()
            } catch (e: Exception) {
                Toast.makeText(
                    this@MainActivity,
                    "明星参考导入失败：${e.message}",
                    Toast.LENGTH_LONG
                ).show()
            } finally {
                progressDialog.dismiss()
                uploadInProgress = false
            }
        }
    }

    private fun applyResult(result: AnalysisBackendClient.BackendAnalysisResult) {
        (application as GolfApp).applyAnalysisResult(result)
    }

    private fun stopCamera() {
        cameraProvider?.unbindAll()
        videoCapture = null
    }

    override fun onResume() {
        super.onResume()
        if (!uploadInProgress &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        ) {
            startCamera()
        }
    }

    private fun goToResult() {
        startActivity(Intent(this, ResultActivity::class.java))
    }

    override fun onDestroy() {
        activeRecording?.close()
        activeRecording = null
        super.onDestroy()
        stopCamera()
    }

    companion object {
        private const val MAX_RECORDING_SECONDS = 20L
    }
}
