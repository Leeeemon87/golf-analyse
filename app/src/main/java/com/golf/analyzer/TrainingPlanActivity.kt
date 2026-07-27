package com.golf.analyzer

import android.os.Bundle
import android.os.CountDownTimer
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowInsetsControllerCompat
import androidx.recyclerview.widget.LinearLayoutManager
import com.golf.analyzer.data.PersonalizedTrainingPlanBuilder
import com.golf.analyzer.data.TrainingPoseScore
import com.golf.analyzer.databinding.ActivityTrainingPlanBinding
import com.golf.analyzer.ui.TrainingPlanAdapter
import com.golf.analyzer.ui.applySystemBarPadding
import java.util.Locale

class TrainingPlanActivity : AppCompatActivity() {

    private lateinit var binding: ActivityTrainingPlanBinding
    private var countdown: CountDownTimer? = null
    private var remainingMillis = TIMER_DURATION_MILLIS
    private var timerRunning = false
    private lateinit var progressKey: String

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
        val plan = PersonalizedTrainingPlanBuilder.build(
            poses.map { pose ->
                TrainingPoseScore(
                    phaseName = pose.phaseName,
                    displayName = pose.displayName,
                    chineseName = pose.chineseName,
                    score = pose.score.total,
                    coachTip = pose.score.tips.firstOrNull()
                )
            }
        )
        if (plan.exercises.isEmpty()) {
            Toast.makeText(this, "当前结果无法生成训练计划", Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        progressKey = "completed_${app.lastAnalysisId ?: planSignature(poses.map { it.phaseName to it.score.total })}"
        val preferences = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
        val completed = preferences.getStringSet(progressKey, emptySet()).orEmpty().toSet()

        binding.tvCurrentScore.text = "%.0f".format(plan.averageScore)
        binding.tvPlanMeta.text = "${plan.exercises.size} 个专项 · 建议 ${plan.totalMinutes} 分钟"
        binding.tvFocusSummary.text = "首要训练：${plan.exercises.first().phaseLabel}"
        binding.rvExercises.layoutManager = LinearLayoutManager(this)
        binding.rvExercises.adapter = TrainingPlanAdapter(plan.exercises, completed) { updated ->
            preferences.edit().putStringSet(progressKey, updated).apply()
            updateProgress(updated.size, plan.exercises.size)
            if (updated.size == plan.exercises.size) {
                Toast.makeText(this, "本轮训练计划已完成，可以重新录制验证进步", Toast.LENGTH_LONG).show()
            }
        }
        updateProgress(completed.size, plan.exercises.size)
        updateTimerText()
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
