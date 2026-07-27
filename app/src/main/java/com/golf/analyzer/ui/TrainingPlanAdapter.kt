package com.golf.analyzer.ui

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.golf.analyzer.data.TrainingExercise
import com.golf.analyzer.databinding.ItemTrainingExerciseBinding

class TrainingPlanAdapter(
    private val exercises: List<TrainingExercise>,
    completedIds: Set<String>,
    private val onCompletionChanged: (Set<String>) -> Unit
) : RecyclerView.Adapter<TrainingPlanAdapter.VH>() {

    class VH(val binding: ItemTrainingExerciseBinding) : RecyclerView.ViewHolder(binding.root)

    private val completed = completedIds.toMutableSet()

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = VH(
        ItemTrainingExerciseBinding.inflate(LayoutInflater.from(parent.context), parent, false)
    )

    override fun getItemCount() = exercises.size

    override fun onBindViewHolder(holder: VH, position: Int) {
        val exercise = exercises[position]
        holder.binding.apply {
            tvExerciseTitle.text = "${position + 1}. ${exercise.title}"
            tvPhase.text = exercise.phaseLabel
            tvTarget.text = "当前 ${"%.0f".format(exercise.currentScore)} → 目标 ${"%.0f".format(exercise.targetScore)}"
            tvReason.text = exercise.reason
            tvInstructions.text = exercise.instructions
            tvDuration.text = "${exercise.durationMinutes} 分钟"
            cbCompleted.isChecked = exercise.id in completed
            root.alpha = if (cbCompleted.isChecked) 0.72f else 1f
            root.setOnClickListener { toggle(exercise, holder.bindingAdapterPosition) }
        }
    }

    private fun toggle(exercise: TrainingExercise, position: Int) {
        if (position == RecyclerView.NO_POSITION) return
        if (!completed.add(exercise.id)) completed.remove(exercise.id)
        notifyItemChanged(position)
        onCompletionChanged(completed.toSet())
    }
}
