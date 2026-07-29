package com.golf.analyzer.data

data class TrainingPoseScore(
    val phaseName: String,
    val displayName: String,
    val chineseName: String,
    val score: Float,
    val coachTip: String? = null
)

data class TrainingExercise(
    val id: String,
    val phaseName: String,
    val phaseLabel: String,
    val title: String,
    val reason: String,
    val instructions: String,
    val currentScore: Float,
    val targetScore: Float,
    val durationMinutes: Int
)

data class PersonalizedTrainingPlan(
    val averageScore: Float,
    val exercises: List<TrainingExercise>
) {
    val totalMinutes: Int = exercises.sumOf { it.durationMinutes }
}

object PersonalizedTrainingPlanBuilder {

    fun build(poses: List<TrainingPoseScore>, maxExercises: Int = 3): PersonalizedTrainingPlan {
        if (poses.isEmpty() || maxExercises <= 0) {
            return PersonalizedTrainingPlan(averageScore = 0f, exercises = emptyList())
        }

        val sorted = poses.sortedBy { it.score }
        val chosen = mutableListOf<Pair<TrainingPoseScore, DrillTemplate>>()
        val usedDrills = mutableSetOf<String>()
        sorted.forEach { pose ->
            val drill = drillFor(pose.searchText())
            if (drill.key !in usedDrills && chosen.size < maxExercises) {
                chosen += pose to drill
                usedDrills += drill.key
            }
        }
        if (chosen.size < maxExercises) {
            sorted.forEach { pose ->
                if (chosen.none { it.first.phaseName == pose.phaseName } && chosen.size < maxExercises) {
                    chosen += pose to drillFor(pose.searchText())
                }
            }
        }

        return PersonalizedTrainingPlan(
            averageScore = poses.map { it.score }.average().toFloat(),
            exercises = chosen.map { (pose, drill) ->
                TrainingExercise(
                    id = "${drill.key}_${pose.phaseName}",
                    phaseName = pose.phaseName,
                    phaseLabel = "${pose.displayName} · ${pose.chineseName}",
                    title = drill.title,
                    reason = pose.coachTip?.takeIf { it.isNotBlank() }
                        ?: "该阶段当前 ${"%.0f".format(pose.score)} 分，是本轮优先提升项。",
                    instructions = drill.instructions,
                    currentScore = pose.score,
                    targetScore = targetScore(pose.score),
                    durationMinutes = drill.durationMinutes
                )
            }
        )
    }

    private fun targetScore(score: Float): Float {
        val step = when {
            score < 40f -> 12f
            score < 60f -> 10f
            else -> 6f
        }
        return (score + step).coerceAtMost(90f)
    }

    private fun TrainingPoseScore.searchText(): String {
        return "$phaseName $displayName $chineseName"
    }

    private fun drillFor(phaseDescription: String): DrillTemplate {
        val normalized = phaseDescription.uppercase()
        return when {
            normalized.contains("SETUP") || normalized.contains("ADDRESS") -> DrillTemplate(
                key = "alignment",
                title = "站姿与瞄准线校准",
                instructions = "放置两根平行校准杆；脚尖线对准目标左侧；保持脊柱自然前倾，完成 10 次静态检查。",
                durationMinutes = 3
            )
            normalized.contains("TAKEAWAY") || normalized.contains("BACKSWING") -> DrillTemplate(
                key = "takeaway",
                title = "慢速一体化起杆",
                instructions = "腋下夹毛巾，以 50% 速度起杆；手臂与胸口同步转动；到半程停顿 2 秒，重复 8 次。",
                durationMinutes = 4
            )
            normalized.contains("TOP") || normalized.contains("TRANSITION") -> DrillTemplate(
                key = "transition",
                title = "顶点停顿与下杆顺序",
                instructions = "上杆至顶点停顿 1 秒；先转髋、再落手；用半挥杆完成 8 次空挥，避免上身抢先。",
                durationMinutes = 4
            )
            normalized.contains("DOWN") || normalized.contains("IMPACT") -> DrillTemplate(
                key = "impact",
                title = "击球区低点控制",
                instructions = "在球后放一条毛巾；挥杆时先触球再触地；以 60% 力量连续完成 10 次，保持头部稳定。",
                durationMinutes = 5
            )
            normalized.contains("RELEASE") || normalized.contains("FOLLOW") || normalized.contains("FINISH") -> DrillTemplate(
                key = "finish",
                title = "释放与平衡收势",
                instructions = "完成挥杆后保持收势 3 秒；胸口面向目标；重心稳定在前脚，每组连续完成 8 次。",
                durationMinutes = 3
            )
            else -> DrillTemplate(
                key = "slow_motion_${normalized.hashCode()}",
                title = "关键阶段慢动作复盘",
                instructions = "对照动作帧进行 50% 速度空挥；到目标位置停顿 2 秒；确认姿态后完成 8 次重复。",
                durationMinutes = 4
            )
        }
    }

    private data class DrillTemplate(
        val key: String,
        val title: String,
        val instructions: String,
        val durationMinutes: Int
    )
}
