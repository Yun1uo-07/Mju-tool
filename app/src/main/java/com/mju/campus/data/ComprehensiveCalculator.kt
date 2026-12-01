package com.mju.campus.data

import kotlin.math.round

/**
 * 闽江大学综测计算器（2025 细则口径）。
 *
 * 德育 F1 = (A1 基本分 50 + A2 日常表现 20 + A3 奖励分 − A4 扣罚分) × 20%
 * 智育 F2 = (B1 学分加权平均分 × 80% + B2 奖励分 − B3 扣罚分) × 65%
 * 体育 F3 = (C1 基本分 + C2 奖励分 − C3 扣罚分) × 5%
 * 美育 F4 = (D1 基本分 + D2 奖励分 − D3 扣罚分) × 5%
 * 劳育 F5 = (E1 基本分 + E2 奖励分) × 5%
 * 总分 F = F1 + F2 + F3 + F4 + F5
 *
 * 各学院文件可能在奖励分上限、扣分标准上不同；权重按学校办法统一为 20/65/5/5/5。
 */
object ComprehensiveCalculator {

    fun calculate(record: ComprehensiveRecord): ComprehensiveResult {
        val moralRaw = (record.moralBase + record.moralDaily + record.moralBonus - record.moralPenalty)
            .coerceIn(0.0, 100.0)
        val academicRaw = (record.academicScore * 0.8 + record.academicBonus - record.academicPenalty)
            .coerceIn(0.0, 100.0)
        val physicalRaw = (record.physicalBase + record.physicalBonus - record.physicalPenalty)
            .coerceIn(0.0, 100.0)
        val aestheticRaw = (record.aestheticBase + record.aestheticBonus - record.aestheticPenalty)
            .coerceIn(0.0, 100.0)
        val laborRaw = (record.laborBase + record.laborBonus)
            .coerceIn(0.0, 100.0)

        val moralScore = moralRaw * record.moralWeight / 100.0
        val academicScore = academicRaw * record.academicWeight / 100.0
        val physicalScore = physicalRaw * record.physicalWeight / 100.0
        val aestheticScore = aestheticRaw * record.aestheticWeight / 100.0
        val laborScore = laborRaw * record.laborWeight / 100.0
        val weightSum = record.moralWeight + record.academicWeight +
            record.physicalWeight + record.aestheticWeight + record.laborWeight

        return ComprehensiveResult(
            moralRaw = round2(moralRaw),
            academicRaw = round2(academicRaw),
            physicalRaw = round2(physicalRaw),
            aestheticRaw = round2(aestheticRaw),
            laborRaw = round2(laborRaw),
            moralScore = round2(moralScore),
            academicScore = round2(academicScore),
            physicalScore = round2(physicalScore),
            aestheticScore = round2(aestheticScore),
            laborScore = round2(laborScore),
            total = round2(moralScore + academicScore + physicalScore + aestheticScore + laborScore),
            weightSum = round1(weightSum)
        )
    }

    private fun round1(v: Double): Double = round(v * 10.0) / 10.0
    private fun round2(v: Double): Double = round(v * 100.0) / 100.0
}
