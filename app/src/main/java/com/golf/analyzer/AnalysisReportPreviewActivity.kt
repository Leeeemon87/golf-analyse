package com.golf.analyzer

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowInsetsControllerCompat
import com.golf.analyzer.data.AnalysisReportDocument
import com.golf.analyzer.data.AnalysisReportOptions
import com.golf.analyzer.data.AnalysisReportPreset
import com.golf.analyzer.data.AnalysisReportPresetOptions
import com.golf.analyzer.databinding.ActivityAnalysisReportPreviewBinding
import com.golf.analyzer.ui.applySystemBarPadding

class AnalysisReportPreviewActivity : AppCompatActivity() {

    private lateinit var binding: ActivityAnalysisReportPreviewBinding
    private lateinit var document: AnalysisReportDocument
    private var reportText: String = ""
    private var preferredOptions = AnalysisReportOptions()
    private var applyingPreset = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        document = documentFromIntent(intent) ?: run {
            finish()
            return
        }

        binding = ActivityAnalysisReportPreviewBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.root.applySystemBarPadding()
        WindowInsetsControllerCompat(window, binding.root).isAppearanceLightStatusBars = true

        preferredOptions = loadPreferredOptions()
        setupSectionOption(
            binding.cbScoreSummary,
            document.scoreSummary != null,
            preferredOptions.includeScoreSummary
        )
        setupSectionOption(
            binding.cbPersonalBaseline,
            document.personalBaseline != null,
            preferredOptions.includePersonalBaseline
        )
        setupSectionOption(binding.cbTempo, document.tempo != null, preferredOptions.includeTempo)
        setupSectionOption(
            binding.cbTrainingFocus,
            document.trainingFocus != null,
            preferredOptions.includeTrainingFocus
        )

        setPresetSelection(AnalysisReportPresetOptions.matchingPreset(preferredOptions))
        binding.rgReportPreset.setOnCheckedChangeListener { _, checkedId ->
            if (!applyingPreset) presetForId(checkedId)?.let(::applyPreset)
        }

        listOf(
            binding.cbScoreSummary,
            binding.cbPersonalBaseline,
            binding.cbTempo,
            binding.cbTrainingFocus
        ).forEach { checkBox ->
            checkBox.setOnCheckedChangeListener { _, _ ->
                if (!applyingPreset) {
                    preferredOptions = preferredOptionsFromVisibleSelections()
                    setPresetSelection(AnalysisReportPresetOptions.matchingPreset(preferredOptions))
                }
                updatePreview()
            }
        }

        binding.btnBack.setOnClickListener { finish() }
        binding.btnCopyReport.setOnClickListener { copyReport() }
        binding.btnShareReport.setOnClickListener { shareReport() }
        updatePreview(persist = false)
    }

    private fun setupSectionOption(view: View, available: Boolean, selected: Boolean) {
        view.visibility = if (available) View.VISIBLE else View.GONE
        if (view is android.widget.CheckBox) view.isChecked = available && selected
    }

    private fun selectedOptions() = AnalysisReportOptions(
        includeScoreSummary = binding.cbScoreSummary.isChecked,
        includePersonalBaseline = binding.cbPersonalBaseline.isChecked,
        includeTempo = binding.cbTempo.isChecked,
        includeTrainingFocus = binding.cbTrainingFocus.isChecked
    )

    private fun preferredOptionsFromVisibleSelections() = preferredOptions.copy(
        includeScoreSummary = selectedWhenAvailable(
            binding.cbScoreSummary.visibility == View.VISIBLE,
            binding.cbScoreSummary.isChecked,
            preferredOptions.includeScoreSummary
        ),
        includePersonalBaseline = selectedWhenAvailable(
            binding.cbPersonalBaseline.visibility == View.VISIBLE,
            binding.cbPersonalBaseline.isChecked,
            preferredOptions.includePersonalBaseline
        ),
        includeTempo = selectedWhenAvailable(
            binding.cbTempo.visibility == View.VISIBLE,
            binding.cbTempo.isChecked,
            preferredOptions.includeTempo
        ),
        includeTrainingFocus = selectedWhenAvailable(
            binding.cbTrainingFocus.visibility == View.VISIBLE,
            binding.cbTrainingFocus.isChecked,
            preferredOptions.includeTrainingFocus
        )
    )

    private fun selectedWhenAvailable(available: Boolean, selected: Boolean, fallback: Boolean): Boolean =
        if (available) selected else fallback

    private fun applyPreset(preset: AnalysisReportPreset) {
        applyingPreset = true
        preferredOptions = AnalysisReportPresetOptions.forPreset(preset)
        binding.cbScoreSummary.isChecked =
            document.scoreSummary != null && preferredOptions.includeScoreSummary
        binding.cbPersonalBaseline.isChecked =
            document.personalBaseline != null && preferredOptions.includePersonalBaseline
        binding.cbTempo.isChecked = document.tempo != null && preferredOptions.includeTempo
        binding.cbTrainingFocus.isChecked =
            document.trainingFocus != null && preferredOptions.includeTrainingFocus
        applyingPreset = false
        setPresetSelection(preset)
        updatePreview()
    }

    private fun setPresetSelection(preset: AnalysisReportPreset?) {
        applyingPreset = true
        if (preset == null) {
            binding.rgReportPreset.clearCheck()
        } else {
            binding.rgReportPreset.check(idForPreset(preset))
        }
        applyingPreset = false
        binding.tvPresetState.text = when (preset) {
            AnalysisReportPreset.FULL -> "完整版：保留所有可用章节"
            AnalysisReportPreset.COACH -> "教练版：隐藏个人基线，保留动作依据"
            AnalysisReportPreset.MINIMAL -> "精简版：只保留总分、阶段分数和说明"
            null -> "自定义：按当前章节开关生成"
        }
    }

    private fun idForPreset(preset: AnalysisReportPreset): Int = when (preset) {
        AnalysisReportPreset.FULL -> binding.rbFull.id
        AnalysisReportPreset.COACH -> binding.rbCoach.id
        AnalysisReportPreset.MINIMAL -> binding.rbMinimal.id
    }

    private fun presetForId(id: Int): AnalysisReportPreset? = when (id) {
        binding.rbFull.id -> AnalysisReportPreset.FULL
        binding.rbCoach.id -> AnalysisReportPreset.COACH
        binding.rbMinimal.id -> AnalysisReportPreset.MINIMAL
        else -> null
    }

    private fun updatePreview(persist: Boolean = true) {
        val options = selectedOptions()
        reportText = document.render(options)
        binding.tvReportPreview.text = reportText
        binding.tvReportMeta.text =
            "已选 ${document.selectedSectionCount(options)} 个章节 · ${reportText.length} 字"
        if (persist) savePreferredOptions()
    }

    private fun loadPreferredOptions(): AnalysisReportOptions {
        val preferences = getSharedPreferences(PREFERENCE_FILE, MODE_PRIVATE)
        return AnalysisReportOptions(
            includeScoreSummary = preferences.getBoolean(KEY_SCORE_SUMMARY, true),
            includePersonalBaseline = preferences.getBoolean(KEY_PERSONAL_BASELINE, true),
            includeTempo = preferences.getBoolean(KEY_TEMPO, true),
            includeTrainingFocus = preferences.getBoolean(KEY_TRAINING_FOCUS, true)
        )
    }

    private fun savePreferredOptions() {
        getSharedPreferences(PREFERENCE_FILE, MODE_PRIVATE).edit()
            .putBoolean(KEY_SCORE_SUMMARY, preferredOptions.includeScoreSummary)
            .putBoolean(KEY_PERSONAL_BASELINE, preferredOptions.includePersonalBaseline)
            .putBoolean(KEY_TEMPO, preferredOptions.includeTempo)
            .putBoolean(KEY_TRAINING_FOCUS, preferredOptions.includeTrainingFocus)
            .apply()
    }

    private fun copyReport() {
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText(REPORT_SUBJECT, reportText))
        Toast.makeText(this, "报告已复制，可直接粘贴发送", Toast.LENGTH_SHORT).show()
    }

    private fun shareReport() {
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, REPORT_SUBJECT)
            putExtra(Intent.EXTRA_TEXT, reportText)
        }
        startActivity(Intent.createChooser(sendIntent, "分享挥杆分析报告"))
    }

    companion object {
        private const val EXTRA_SUMMARY = "report_summary"
        private const val EXTRA_SCORE_SUMMARY = "report_score_summary"
        private const val EXTRA_PERSONAL_BASELINE = "report_personal_baseline"
        private const val EXTRA_TEMPO = "report_tempo"
        private const val EXTRA_PHASES = "report_phases"
        private const val EXTRA_TRAINING_FOCUS = "report_training_focus"
        private const val EXTRA_DISCLAIMER = "report_disclaimer"
        private const val REPORT_SUBJECT = "Golf Analyzer 挥杆分析报告"
        private const val PREFERENCE_FILE = "analysis_report_preferences"
        private const val KEY_SCORE_SUMMARY = "include_score_summary"
        private const val KEY_PERSONAL_BASELINE = "include_personal_baseline"
        private const val KEY_TEMPO = "include_tempo"
        private const val KEY_TRAINING_FOCUS = "include_training_focus"

        fun newIntent(context: Context, document: AnalysisReportDocument) =
            Intent(context, AnalysisReportPreviewActivity::class.java).apply {
                putExtra(EXTRA_SUMMARY, document.summary)
                putExtra(EXTRA_SCORE_SUMMARY, document.scoreSummary)
                putExtra(EXTRA_PERSONAL_BASELINE, document.personalBaseline)
                putExtra(EXTRA_TEMPO, document.tempo)
                putExtra(EXTRA_PHASES, document.phases)
                putExtra(EXTRA_TRAINING_FOCUS, document.trainingFocus)
                putExtra(EXTRA_DISCLAIMER, document.disclaimer)
            }

        private fun documentFromIntent(intent: Intent): AnalysisReportDocument? {
            val summary = intent.getStringExtra(EXTRA_SUMMARY) ?: return null
            val disclaimer = intent.getStringExtra(EXTRA_DISCLAIMER) ?: return null
            return AnalysisReportDocument(
                summary = summary,
                scoreSummary = intent.getStringExtra(EXTRA_SCORE_SUMMARY),
                personalBaseline = intent.getStringExtra(EXTRA_PERSONAL_BASELINE),
                tempo = intent.getStringExtra(EXTRA_TEMPO),
                phases = intent.getStringExtra(EXTRA_PHASES),
                trainingFocus = intent.getStringExtra(EXTRA_TRAINING_FOCUS),
                disclaimer = disclaimer
            )
        }
    }
}
