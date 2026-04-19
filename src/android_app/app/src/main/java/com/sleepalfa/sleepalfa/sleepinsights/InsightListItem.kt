package com.sleepalfa.sleepalfa.sleepinsights

sealed class InsightListItem {
    data class Header(
        val label: String,
        val count: Int,
        val severity: SleepInsight.Severity
    ) : InsightListItem()

    data class Card(val insight: SleepInsight) : InsightListItem()
}
