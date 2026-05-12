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
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.golf.analyzer.databinding.ActivityMainBinding
import com.golf.analyzer.net.AnalysisBackendClient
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
        "Ernie Els"
    )
    private var selectedPro = "Rory McIlroy"
    private var cameraProvider: ProcessCameraProvider? = null
    private var uploadInProgress = false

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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.spinnerPro.adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_dropdown_item,
            proOptions
        )
        binding.spinnerPro.setSelection(proOptions.indexOf(selectedPro).coerceAtLeast(0))

        binding.tvStatus.text = "请选择视频上传分析"
        binding.tvCount.text = "后端分析"
        binding.progressBar.progress = 0

        binding.btnReset.setOnClickListener {
            binding.progressBar.progress = 0
            binding.tvCount.text = "后端分析"
            binding.tvStatus.text = "请选择视频上传分析"
        }

        binding.btnUploadVideo.setOnClickListener {
            selectedPro = binding.spinnerPro.selectedItem?.toString() ?: selectedPro
            uploadInProgress = true
            stopCamera()
            videoPicker.launch("video/*")
        }

        binding.btnLastResult.setOnClickListener {
            lifecycleScope.launch {
                val result = withContext(Dispatchers.IO) {
                    backendClient.loadLastAnalysis()
                }
                if (result == null || result.poseList.isEmpty()) {
                    Toast.makeText(this@MainActivity, "还没有可查看的上次分析记录", Toast.LENGTH_SHORT).show()
                    return@launch
                }
                applyResult(result)
                goToResult()
            }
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
            val provider = providerFuture.get()
            cameraProvider = provider

            val preview = Preview.Builder().build().also {
                it.setSurfaceProvider(binding.viewFinder.surfaceProvider)
            }

            provider.unbindAll()
            provider.bindToLifecycle(
                this,
                CameraSelector.DEFAULT_BACK_CAMERA,
                preview
            )
        }, ContextCompat.getMainExecutor(this))
    }

    private fun analyzeVideo(uri: Uri) {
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
                uploadInProgress = false
            }
        }
    }

    private fun applyResult(result: AnalysisBackendClient.BackendAnalysisResult) {
        (application as GolfApp).apply {
            lastCapturedPoses = result.poses
            lastCapturedPoseList = result.poseList
            lastSummaryImagePath = result.summaryImagePath
            lastComparisonPlayer = result.pro
        }
    }

    private fun stopCamera() {
        cameraProvider?.unbindAll()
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
        super.onDestroy()
        stopCamera()
    }
}
