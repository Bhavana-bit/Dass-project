package com.sleepalfa.sleepalfa

import android.os.Bundle
import android.view.View
import android.widget.ProgressBar
import android.widget.TextView
import androidx.fragment.app.Fragment

/**
 * Goals tab — displays hardcoded sleep improvement goals with progress bars.
 */
class GoalsFragment : Fragment(R.layout.fragment_goals) {

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        populateHardcodedGoals(view)
    }

    private fun populateHardcodedGoals(view: View) {
        // Streak
        view.findViewById<TextView>(R.id.txt_streak_count).text =
            getString(R.string.goals_streak_days, 5)

        // Weekly summary
        view.findViewById<TextView>(R.id.txt_goals_met).text =
            getString(R.string.goals_met_format, 2, 4)

        // Goal 1: Sleep Duration — 75%
        setGoalProgress(view, R.id.txt_goal_duration_pct, R.id.progress_duration, 75)

        // Goal 2: Consistent Bedtime — 60%
        setGoalProgress(view, R.id.txt_goal_bedtime_pct, R.id.progress_bedtime, 60)

        // Goal 3: Deep Sleep — 45%
        setGoalProgress(view, R.id.txt_goal_deep_pct, R.id.progress_deep, 45)

        // Goal 4: Sleep Score — 82%
        setGoalProgress(view, R.id.txt_goal_score_pct, R.id.progress_score, 82)
    }

    private fun setGoalProgress(view: View, textId: Int, progressId: Int, pct: Int) {
        view.findViewById<TextView>(textId).text =
            getString(R.string.goals_progress_format, pct)
        view.findViewById<ProgressBar>(progressId).progress = pct
    }
}
