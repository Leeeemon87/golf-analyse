package com.golf.analyzer

import android.os.Bundle
import android.os.CountDownTimer
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.golf.analyzer.data.PersonalizedTrainingPlan
import com.golf.analyzer.data.PersonalizedTrainingPlanBuilder
import com.golf.analyzer.data.TrainingPoseScore
import com.golf.analyzer.databinding.ActivityTrainingPlanBinding
import com.golf.analyzer.net.AnalysisBackendClient
import com.golf.analyzer.ui.TrainingPlanAdapter
import com.golf.analyzer.ui.applySystemBarPadding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

class TrainingPlanActivity : AppCompatActivity() {

    private lateinit var binding: ActivityTrainingPlanBinding
    private var countdown: CountDownTimer? = null
    private var remainingMillis = TIMER_DURATION_MILLIS
    private var timerRunning = false
    private lateinit var progressKey: String
    private lateinit var trainingScores: List<TrainingPoseScore>
    private lateinit var currentPlan: PersonalizedTrainingPlan

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityTrainingPlanBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.root.applySystemBarPadding()
        WindowInsetsControllerCompat(window, binding.root).isAppearanceLightStatusBars = true

        binding.btnBack.setOnClickListener { finish() }
        binding.btnTimer.setOnClickListener {
            if (timerRunning) pauseTimer() else startTimer()
        }
        binding.btnResetTimer.setOnClickListener { resetTimer() }

        val app = application as GolfApp
        val poses = app.lastCapturedPoseList.ifEmpty {
            SwingPhase.ALL.mapNotNull { app.lastCapturedPoses[it] }
        }
        trainingScores = poses.map { pose ->
                TrainingPoseScore(
                    phaseName = pose.phaseName,
                    displayName = pose.displayName,
                    chineseName = pose.chineseName,
                    score = pose.score.total,
                    coachTip = pose.score.tips.firstOrNull()
                )
            }
        currentPlan = PersonalizedTrainingPlanBuilder.build(trainingScores)
        if (currentPlan.exercises.isEmpty()) {
            Toast.makeText(this, "当前结果无法生成训练计划", Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        progressKey = "completed_${app.lastAnalysisId ?: planSignature(poses.map { it.phaseName to it.score.total })}"
        val preferences = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
        val completed = preferences.getStringSet(progressKey, emptySet()).orEmpty().toSet()

        binding.tvCurrentScore.text = "%.0f".format(currentPlan.averageScore)
        binding.tvPlanMeta.text = "${currentPlan.exercises.size} 个专项 · 建议 ${currentPlan.totalMinutes} 分钟"
        binding.tvFocusSummary.text = "首要训练：${currentPlan.exercises.first().phaseLabel}"
        binding.rvExercises.layoutManager = LinearLayoutManager(this)
        binding.rvExercises.adapter = TrainingPlanAdapter(currentPlan.exercises, completed) { updated ->
            preferences.edit().putStringSet(progressKey, updated).apply()
            updateProgress(updated.size, currentPlan.exercises.size)
            if (updated.size == currentPlan.exercises.size) {
                Toast.makeText(this, "本轮训练计划已完成，可以重新录制验证进步", Toast.LENGTH_LONG).show()
            }
        }
        updateProgress(completed.size, currentPlan.exercises.size)
        updateTimerText()
        binding.btnRetryAiAdvice.setOnClickListener { loadLocalAiAdvice(app) }
        loadLocalAiAdvice(app)
    }

    private fun loadLocalAiAdvice(app: GolfApp) {
        binding.progressAiAdvice.visibility = View.VISIBLE
        binding.btnRetryAiAdvice.visibility = View.GONE
        binding.tvAiStatus.text = "本地 Qwen 小模型生成中…"
        binding.tvAiAdvice.text = "正在把阶段分数、节奏和规则训练动作整理成优先练习顺序。"
        lifecycleScope.launch {
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    AnalysisBackendClient(this@TrainingPlanActivity).requestTrainingAdvice(
                        sessionScore = app.lastTotalScore ?: currentPlan.averageScore,
                        comparisonPlayer = app.lastComparisonPlayer,
                        poses = trainingScores,
                        plan = currentPlan,
                        tempo = app.lastTempoAnalysis
                    )
                }
            }
            binding.progressAiAdvice.visibility = View.GONE
            result.onSuccess { advice ->
                binding.tvAiStatus.text = if (advice.generatedByModel) {
                    "本地 Qwen 0.5B · ${"%.1f".format(advice.inferenceMs / 1000f)} 秒"
                } else {
                    "确定性训练建议 · 本轮模型已安全回退"
                }
                binding.tvAiAdvice.text = advice.displayText()
                binding.btnRetryAiAdvice.visibility =
                    if (advice.generatedByModel) View.GONE else View.VISIBLE
            }.onFailure {
                binding.tvAiStatus.text = "确定性训练建议 · 后端未连接"
                binding.tvAiAdvice.text = buildRuleFallbackText()
                binding.btnRetryAiAdvice.visibility = View.VISIBLE
            }
        }
    }

    private fun buildRuleFallbackText(): String = buildString {
        append("训练页面仍可正常使用，先按最低分阶段完成以下练习：")
        currentPlan.exercises.forEachIndexed { index, exercise ->
            append("\n\n${index + 1}. ${exercise.title}\n${exercise.instructions}")
        }
        append("\n\n安全提示：练习前充分热身；如有疼痛请立即停止。")
    }

    private fun updateProgress(completed: Int, total: Int) {
        binding.progressTraining.max = total
        binding.progressTraining.progress = completed
        binding.tvProgress.text = "已完成 $completed / $total"
        binding.tvCompletionHint.visibility = if (completed == total) View.VISIBLE else View.GONE
    }

    private fun startTimer() {
        timerRunning = true
        binding.btnTimer.text = "暂停"
        countdown = object : CountDownTimer(remainingMillis, 1_000L) {
            override fun onTick(millisUntilFinished: Long) {
                remainingMillis = millisUntilFinished
                updateTimerText()
            }

            override fun onFinish() {
                timerRunning = false
                remainingMillis = 0L
                updateTimerText()
                binding.btnTimer.text = "本轮完成"
                binding.btnTimer.isEnabled = false
                Toast.makeText(this@TrainingPlanActivity, "5 分钟训练完成，休息后可进行下一组", Toast.LENGTH_LONG).show()
            }
        }.start()
    }

    private fun pauseTimer() {
        countdown?.cancel()
        countdown = null
        timerRunning = false
        binding.btnTimer.text = "继续"
    }

    private fun resetTimer() {
        countdown?.cancel()
        countdown = null
        timerRunning = false
        remainingMillis = TIMER_DURATION_MILLIS
        binding.btnTimer.isEnabled = true
        binding.btnTimer.text = "开始训练"
        updateTimerText()
    }

    private fun updateTimerText() {
        val totalSeconds = (remainingMillis / 1_000L).coerceAtLeast(0L)
        binding.tvTimer.text = String.format(
            Locale.getDefault(),
            "%02d:%02d",
            totalSeconds / 60L,
            totalSeconds % 60L
        )
    }

    private fun planSignature(scores: List<Pair<String, Float>>): String {
        return scores.joinToString("|") { "${it.first}:${"%.0f".format(it.second)}" }.hashCode().toString()
    }

    override fun onStop() {
        if (timerRunning) pauseTimer()
        super.onStop()
    }

    override fun onDestroy() {
        countdown?.cancel()
        super.onDestroy()
    }

    companion object {
        private const val PREFS_NAME = "training_plan_progress"
        private const val TIMER_DURATION_MILLIS = 5 * 60 * 1_000L
    }
}
