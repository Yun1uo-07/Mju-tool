package com.mju.campus.data

import kotlin.math.round

/**
 * 绩点计算：优先使用教务返回的课程绩点（jd），缺失时按 [GpaFormula] 换算。
 *
 * 默认公式为 5 分制 `(成绩-50)/10`，可在「我的 → 成绩页」切换成 4 分制 / 分档 / 自定义。
 * 平时成绩、等级制（优秀/良好/中等/及格/不及格）会先折算成百分制再换算。
 */
object GradeCalculator {

    private val SCORE_REGEX = Regex("""\d+(?:\.\d+)?""")

    fun parseScore(text: String): Double? {
        val t = text.trim()
        if (t.isEmpty()) return null
        SCORE_REGEX.find(t)?.value?.toDoubleOrNull()?.let { v ->
            if (v in 0.0..150.0) return v
        }
        return when {
            t.contains("优秀") -> 95.0
            t.contains("良好") -> 85.0
            t.contains("中等") -> 75.0
            t.contains("不及格") || t.contains("不合格") || t.contains("未通过") -> 55.0
            t.contains("及格") || t.contains("合格") || t.contains("通过") -> 65.0
            else -> null
        }
    }

    /** 兼容旧调用：5 分制线性 / 4 分制比例。 */
    fun fallbackPoint(score: Double, fivePointScale: Boolean = true): Double =
        if (fivePointScale) ((score - 50.0) / 10.0).coerceIn(0.0, 5.0)
        else (score / 100.0 * 4.0).coerceIn(0.0, 4.0)

    fun effectivePoint(
        grade: Grade,
        formula: GpaFormula = GpaFormula()
    ): Double? {
        grade.gradePoint?.let { return it }
        val score = grade.scoreValue ?: parseScore(grade.scoreText) ?: return null
        return formula.pointOf(score)
    }

    fun effectivePoint(grade: Grade, fivePointScale: Boolean): Double? =
        effectivePoint(grade, if (fivePointScale) GpaFormula() else GpaFormula(GpaFormula.PRESET_RATIO_4))

    /**
     * 汇总绩点。挂科课程按 0 绩点计入分母（与多数高校口径一致），
     * 已获学分只统计通过课程。
     */
    fun summarize(grades: List<Grade>, formula: GpaFormula = GpaFormula()): GradeSummary {
        var totalCredits = 0.0
        var earnedCredits = 0.0
        var gpaWeighted = 0.0
        var gpaCredits = 0.0
        var scoreWeighted = 0.0
        var scoreCredits = 0.0
        var failed = 0

        for (g in grades) {
            val credit = g.credit
            totalCredits += credit
            if (g.passed) earnedCredits += credit else failed++

            if (!g.includeInGpa) continue
            val point = effectivePoint(g, formula)
            if (point != null && credit > 0.0) {
                if (g.passed || formula.failedAsZero) {
                    gpaWeighted += point * credit
                    gpaCredits += credit
                }
            }
            val score = g.scoreValue ?: parseScore(g.scoreText)
            if (score != null && credit > 0.0) {
                scoreWeighted += score * credit
                scoreCredits += credit
            }
        }

        return GradeSummary(
            courseCount = grades.size,
            totalCredits = round1(totalCredits),
            earnedCredits = round1(earnedCredits),
            weightedGpa = if (gpaCredits > 0.0) round2(gpaWeighted / gpaCredits) else 0.0,
            weightedScore = if (scoreCredits > 0.0) round2(scoreWeighted / scoreCredits) else 0.0,
            gpaCredits = round1(gpaCredits),
            scoreCredits = round1(scoreCredits),
            failedCount = failed
        )
    }

    fun summarize(grades: List<Grade>, fivePointScale: Boolean): GradeSummary =
        summarize(grades, if (fivePointScale) GpaFormula() else GpaFormula(GpaFormula.PRESET_RATIO_4))

    private fun round1(v: Double): Double = round(v * 10.0) / 10.0
    private fun round2(v: Double): Double = round(v * 100.0) / 100.0
}
