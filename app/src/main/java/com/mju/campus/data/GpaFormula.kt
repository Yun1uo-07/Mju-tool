package com.mju.campus.data

import kotlinx.serialization.Serializable
import kotlin.math.round

/** 分档绩点：成绩 ≥ [min] 时取 [point]。 */
@Serializable
data class GpaBand(val min: Double, val point: Double)

/**
 * 绩点换算公式。
 *
 * 为什么需要它：不同学校 / 不同学院用的公式完全不一样，而且学习通只给出
 * **百分制综合成绩**，绩点是按学校配置的规则换算的。所以把公式做成可切换的，
 * 而不是写死一个「(成绩-50)/10」。
 *
 * 三种类型：
 *  - [KIND_LINEAR] 线性：`point = (score - offset) / divisor`，再夹到 `0..maxPoint`
 *  - [KIND_RATIO]  比例：`point = score / 100 * maxPoint`
 *  - [KIND_BAND]   分档：查 [bands]，取第一个满足 `score >= min` 的档位
 */
@Serializable
data class GpaFormula(
    val id: String = PRESET_FIVE_LINEAR,
    /** 线性公式的偏移量（如 50） */
    val offset: Double = 50.0,
    /** 线性公式的除数（如 10） */
    val divisor: Double = 10.0,
    /** 满绩（如 5.0 / 4.0） */
    val maxPoint: Double = 5.0,
    /** 不及格是否按 0 绩点计入平均（多数学校计入） */
    val failedAsZero: Boolean = true
) {
    val kind: String
        get() = when {
            id.startsWith("band") -> KIND_BAND
            id.startsWith("ratio") -> KIND_RATIO
            else -> KIND_LINEAR
        }

    val bands: List<GpaBand>
        get() = when (id) {
            PRESET_BAND_STANDARD_4 -> BANDS_STANDARD_4
            PRESET_BAND_PKU_4 -> BANDS_PKU_4
            PRESET_BAND_FIVE_LEVEL -> BANDS_FIVE_LEVEL
            else -> emptyList()
        }

    val displayName: String
        get() = name

    /** 百分制成绩 → 绩点。不及格统一 0 绩点。 */
    fun pointOf(score: Double): Double {
        if (score < 60.0) return 0.0
        val raw = when (kind) {
            KIND_BAND -> bands.firstOrNull { score >= it.min }?.point ?: 0.0
            KIND_RATIO -> score / 100.0 * maxPoint
            else -> (score - offset) / divisor
        }
        return round(raw * 100.0) / 100.0
    }

    /** 一句话描述公式，显示在界面上。 */
    val formulaText: String
        get() = when (kind) {
            KIND_BAND -> "按分数段查表，满绩 $maxPoint"
            KIND_RATIO -> "绩点 = 成绩 ÷ 100 × $maxPoint"
            else -> "绩点 =（成绩 − ${fmt(offset)}）÷ ${fmt(divisor)}，满绩 $maxPoint"
        }

    companion object {
        const val KIND_LINEAR = "linear"
        const val KIND_RATIO = "ratio"
        const val KIND_BAND = "band"

        const val PRESET_FIVE_LINEAR = "linear5"
        const val PRESET_RATIO_4 = "ratio4"
        const val PRESET_BAND_STANDARD_4 = "band_standard4"
        const val PRESET_BAND_PKU_4 = "band_pku4"
        const val PRESET_BAND_FIVE_LEVEL = "band_five"
        const val PRESET_FIVE_60 = "linear5_60"

        private fun fmt(v: Double): String =
            if (v % 1.0 == 0.0) v.toInt().toString() else v.toString()

        /** 常见高校 4 分制分档（90-100=4.0 / 85-89=3.7 …）。 */
        val BANDS_STANDARD_4 = listOf(
            GpaBand(90.0, 4.0),
            GpaBand(85.0, 3.7),
            GpaBand(82.0, 3.3),
            GpaBand(78.0, 3.0),
            GpaBand(75.0, 2.7),
            GpaBand(72.0, 2.3),
            GpaBand(68.0, 2.0),
            GpaBand(64.0, 1.5),
            GpaBand(60.0, 1.0)
        )

        /** 北大 4.0 制分档。 */
        val BANDS_PKU_4 = listOf(
            GpaBand(90.0, 4.0),
            GpaBand(85.0, 3.7),
            GpaBand(80.0, 3.3),
            GpaBand(75.0, 3.0),
            GpaBand(70.0, 2.7),
            GpaBand(65.0, 2.3),
            GpaBand(60.0, 1.7)
        )

        /** 五级制：优 / 良 / 中 / 及格。 */
        val BANDS_FIVE_LEVEL = listOf(
            GpaBand(90.0, 5.0),
            GpaBand(80.0, 4.0),
            GpaBand(70.0, 3.0),
            GpaBand(60.0, 2.0)
        )

        /** 可选项。 */
        val PRESETS: List<GpaFormula> = listOf(
            GpaFormula(PRESET_FIVE_LINEAR, offset = 50.0, divisor = 10.0, maxPoint = 5.0),
            GpaFormula(PRESET_FIVE_60, offset = 60.0, divisor = 8.0, maxPoint = 5.0),
            GpaFormula(PRESET_RATIO_4, maxPoint = 4.0),
            GpaFormula(PRESET_BAND_STANDARD_4, maxPoint = 4.0),
            GpaFormula(PRESET_BAND_PKU_4, maxPoint = 4.0),
            GpaFormula(PRESET_BAND_FIVE_LEVEL, maxPoint = 5.0)
        )

        fun byId(id: String): GpaFormula =
            PRESETS.firstOrNull { it.id == id } ?: PRESETS.first()
    }
}

/** 给 [GpaFormula] 补上显示名的扩展（避免把 name 写进序列化字段）。 */
val GpaFormula.name: String
    get() = when (id) {
        GpaFormula.PRESET_FIVE_LINEAR -> "5 分制 ·（成绩−50）÷10"
        GpaFormula.PRESET_FIVE_60 -> "5 分制 ·（成绩−60）÷8"
        GpaFormula.PRESET_RATIO_4 -> "4 分制 · 成绩÷100×4"
        GpaFormula.PRESET_BAND_STANDARD_4 -> "4 分制 · 标准分档"
        GpaFormula.PRESET_BAND_PKU_4 -> "4 分制 · 北大分档"
        GpaFormula.PRESET_BAND_FIVE_LEVEL -> "5 分制 · 五级分档"
        else -> "自定义"
    }
