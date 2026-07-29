package com.golf.analyzer

import com.golf.analyzer.data.PersonalizedTrainingPlanBuilder
import com.golf.analyzer.data.TrainingPoseScore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PersonalizedTrainingPlanTest {

    @Test
    fun build_prioritizesWeakScoresAndAvoidsDuplicateDrills() {
        val plan = PersonalizedTrainingPlanBuilder.build(
            listOf(
                pose("ADDRESS", 28f),
                pose("SETUP", 30f),
                pose("IMPACT", 35f),
                pose("FINISH", 42f),
                pose("TOP", 70f)
            )
        )

        assertEquals(3, plan.exercises.size)
        assertEquals("ADDRESS", plan.exercises[0].phaseName)
        assertEquals("IMPACT", plan.exercises[1].phaseName)
        assertEquals("FINISH", plan.exercises[2].phaseName)
        assertEquals(plan.exercises.size, plan.exercises.map { it.title }.distinct().size)
    }

    @Test
    fun build_setsAchievableTargetsAndKeepsCoachTip() {
        val plan = PersonalizedTrainingPlanBuilder.build(
            listOf(
                pose("IMPACT", 32f, "保持头部稳定"),
                pose("TOP", 88f),
                pose("FINISH", 60f)
            )
        )

        val impact = plan.exercises.first { it.phaseName == "IMPACT" }
        val top = plan.exercises.first { it.phaseName == "TOP" }
        assertEquals(44f, impact.targetScore, 0.01f)
        assertEquals("保持头部稳定", impact.reason)
        assertEquals(90f, top.targetScore, 0.01f)
        assertTrue(plan.totalMinutes > 0)
    }

    @Test
    fun build_recognizesReadableNamesWhenBackendKeysAreGeneric() {
        val plan = PersonalizedTrainingPlanBuilder.build(
            listOf(
                backendPose("P01", "Address", "瞄准站位", 25f),
                backendPose("P02", "Takeaway Start", "起杆初段", 27f),
                backendPose("P03", "Half Backswing", "半程上杆", 38f),
                backendPose("P04", "Top", "上杆顶点", 45f)
            )
        )

        assertEquals("站姿与瞄准线校准", plan.exercises[0].title)
        assertEquals("慢速一体化起杆", plan.exercises[1].title)
        assertEquals("顶点停顿与下杆顺序", plan.exercises[2].title)
    }

    @Test
    fun build_emptyInputReturnsEmptyPlan() {
        val plan = PersonalizedTrainingPlanBuilder.build(emptyList())

        assertEquals(0f, plan.averageScore, 0.01f)
        assertTrue(plan.exercises.isEmpty())
        assertEquals(0, plan.totalMinutes)
    }

    private fun pose(name: String, score: Float, tip: String? = null) = TrainingPoseScore(
        phaseName = name,
        displayName = name.lowercase().replaceFirstChar { it.uppercase() },
        chineseName = name,
        score = score,
        coachTip = tip
    )

    private fun backendPose(
        phaseName: String,
        displayName: String,
        chineseName: String,
        score: Float
    ) = TrainingPoseScore(
        phaseName = phaseName,
        displayName = displayName,
        chineseName = chineseName,
        score = score
    )
}
