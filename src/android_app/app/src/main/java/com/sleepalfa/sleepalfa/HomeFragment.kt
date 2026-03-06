package com.sleepalfa.sleepalfa

import android.animation.ValueAnimator
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.widget.TextView
import androidx.fragment.app.Fragment

/**
 * Home screen — the default landing page after sign-in.
 * Currently a placeholder; sleep metrics and diagrams will be added here later.
 */
class HomeFragment : Fragment() {

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        return inflater.inflate(R.layout.fragment_home, container, false)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        val txtScore = view.findViewById<TextView>(R.id.txt_sleep_score)
        val targetScore = 82
        ValueAnimator.ofInt(0, targetScore).apply {
            duration = 1200
            interpolator = DecelerateInterpolator()
            addUpdateListener { txtScore.text = (it.animatedValue as Int).toString() }
            start()
        }
    }
}
