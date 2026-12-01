package com.mju.campus.data

/** 闽江大学校历与作息时间 */
object Semester {
    const val DEFAULT_TOTAL_WEEKS = 20

    /** 当前推断学期的默认第一周周一（不再写死某一年）。 */
    fun defaultWeekStart(term: TermSpec = TermCalculator.autoTerm()): Long =
        TermCalculator.defaultTermStartMillis(term.xnm, term.term)

    /** 每节课起止时间（来自作息时间表），第 11-12 节暂空 */
    val periodTimes: List<Pair<String, String>> = listOf(
        "08:30" to "09:15",
        "09:25" to "10:10",
        "10:30" to "11:15",
        "11:25" to "12:10",
        "14:00" to "14:45",
        "14:55" to "15:40",
        "15:50" to "16:35",
        "16:45" to "17:30",
        "18:30" to "19:15",
        "19:25" to "20:10",
        "" to "",
        "" to ""
    )

    fun startTime(period: Int): String = periodTimes.getOrNull(period - 1)?.first ?: ""

    fun endTime(period: Int): String = periodTimes.getOrNull(period - 1)?.second ?: ""
}
