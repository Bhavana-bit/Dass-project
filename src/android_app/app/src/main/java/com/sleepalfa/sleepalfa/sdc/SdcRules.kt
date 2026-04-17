package com.sleepalfa.sleepalfa.sdc

import java.time.LocalDate
import java.time.temporal.ChronoUnit

interface DailyScoreCalculator {
    fun score(answers: List<Boolean>): Int
}

class YesNoScoreCalculator : DailyScoreCalculator {
    override fun score(answers: List<Boolean>): Int = answers.count { it }
}

interface OpeningLineProvider {
    fun openingLine(dayOneBased: Int): String
}

class FixedOpeningLineProvider : OpeningLineProvider {
    override fun openingLine(dayOneBased: Int): String {
        val base = SdcRules.OPENING_LINES[dayOneBased - 1]
        return if (dayOneBased in SdcRules.ENERGY_PROMPT_DAYS) {
            "$base\n\nAre you noticing a difference in your energy or sleep?"
        } else {
            base
        }
    }
}

object SdcRules {
    const val TOTAL_DAYS = 21
    const val QUESTIONS_PER_DAY = 5
    const val MAX_SCORE_PER_DAY = 5
    const val PERFECT_TOTAL_SCORE = 105

    val QUESTIONS: List<String> = listOf(
        "Q1 Sleep Timing — Did you go to bed before 11:00 PM?",
        "Q2 Sleep Duration — Did you get 6–8 hours of sleep?",
        "Q3 Screen Hygiene — Did you avoid screens 30 min before bedtime?",
        "Q4 Stimulant Control — Did you avoid caffeine (coffee, tea, energy drinks) after 6 PM?",
        "Q5 Dinner Timing — Did you finish your last meal before 9 PM?"
    )

    val OPENING_LINES: List<String> = listOf(
        "Day 1 — Let's Begin. Today is the first step towards taking control of your sleep.",
        "Small habits, done daily, create big change.",
        "You're already ahead of most people — keep going.",
        "Consistency is more powerful than motivation.",
        "You're building something most people ignore — your sleep.",
        "Discipline today = energy tomorrow.",
        "One week done. Notice the difference.",
        "This is where habits start becoming natural.",
        "Stay focused — you're doing well.",
        "Halfway to a new version of you.",
        "You're building control over your life, not just sleep.",
        "Keep showing up — that's the real win.",
        "Consistency compounds — trust the process.",
        "You're no longer trying — you're becoming.",
        "You've come this far — don't slow down.",
        "Stay disciplined, even on busy days.",
        "You're closer than you think.",
        "Finish strong — this is where it matters most.",
        "Almost there. Stay locked in.",
        "One more push.",
        "Day 21 — Final Check-in. This is your final step. Show up fully."
    )

    val ENERGY_PROMPT_DAYS = setOf(7, 10, 14, 18)

    fun dayIndexFromEnrollment(enrollmentDateIso: String, today: LocalDate = LocalDate.now()): Int {
        val start = LocalDate.parse(enrollmentDateIso)
        return ChronoUnit.DAYS.between(start, today).toInt()
    }

    fun totalScore(scores: List<Int?>): Int = scores.filterNotNull().sum()

    fun currentStreak(scores: List<Int?>): Int {
        var i = scores.indexOfLast { it != null }
        if (i < 0) return 0

        var streak = 0
        while (i >= 0) {
            val score = scores[i] ?: break
            if (score > 0) {
                streak++
                i--
            } else {
                break
            }
        }
        return streak
    }
}

object FollowUpMessageTemplates {
    fun firstReminder(name: String): String =
        "Hey $name, just a quick reminder to complete your SleepAlfa check-in for today. " +
            "It takes less than a minute — and consistency is what drives real change. " +
            "Reply YES/NO anytime today."

    fun secondReminder(name: String): String =
        "Hey $name, don't miss today's check-in — even one small step keeps you on track. " +
            "Reply with your YES/NO whenever you can. You've got this."

    fun reactivation(name: String): String =
        "Hey $name, we missed your check-in yesterday — and that's okay. " +
            "What matters is getting back on track today. " +
            "Don't let one miss turn into two — let's continue the journey."

    fun twoPlusDaysInactive(name: String): String =
        "Hey $name, we noticed you've been inactive for a couple of days. " +
            "Most people drop off not because they can't do it — but because they lose momentum. " +
            "Let's restart today. Even small steps count."
}
