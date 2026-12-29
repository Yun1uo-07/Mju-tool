package com.mju.campus.data

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters

/**
 * 学年 + 学期序号。
 *
 * - [xnm]：学年起始年份（如 2026 表示 2026-2027 学年）
 * - [term]：1=第一学期（秋）、2=第二学期（春）、3=短学期（暑）
 *
 * 正方教务的 `xqm` 参数分别对应 `"3"` / `"12"` / `"16"`。
 */
data class TermSpec(val xnm: Int, val term: Int) {
    /** 学期顺序值，跨年比较大小不出错。 */
    val rank: Int get() = xnm * 3 + term

    /** 正方教务 `xqm` 参数值。 */
    val jwglXqm: String
        get() = when (term) {
            2 -> "12"
            3 -> "16"
            else -> "3"
        }

    /** 例：2026-2027 */
    val academicYearLabel: String get() = "$xnm-${xnm + 1}"

    /** 例：2026-2027学年 第1学期 */
    val label: String
        get() = when (term) {
            3 -> "$xnm-${xnm + 1}学年 短学期"
            else -> "$xnm-${xnm + 1}学年 第${term}学期"
        }

    val semesterLabel: String
        get() = if (term == 3) "短学期" else "第 $term 学期"

    /** 唯一存储键，如 `2026_1`。 */
    val key: String get() = "${xnm}_${term}"

    companion object {
        fun fromJwgl(xnm: String, xqm: String, fallback: TermSpec = TermCalculator.autoTerm()): TermSpec {
            val value = xnm.trim()
            val year = value.substringBefore("-").toIntOrNull()
                ?.takeIf { it in 1900..2199 && (value == it.toString() || value == "$it-${it + 1}") }
                ?: fallback.xnm
            val term = when (xqm.trim()) {
                "12", "2" -> 2
                "16", "3_short", "short" -> 3
                "3", "1" -> 1
                else -> fallback.term
            }
            return TermSpec(year, term)
        }

        fun jwglXqmFor(term: Int): String = TermSpec(0, term).jwglXqm
    }
}

/**
 * 校历与学期推算工具，消除学年硬编码。
 */
object TermCalculator {

    val campusZone: ZoneId = ZoneId.of("Asia/Shanghai")

    fun today(zone: ZoneId = campusZone): LocalDate = LocalDate.now(zone)

    /**
     * 按校历规则推断当前学期：
     * - 9 月起：当年第 1 学期（如 2026-09-01 → 2026-2027 第 1 学期）
     * - 3 月起：上学年 第 2 学期（如 2027-03-05 → 2026-2027 第 2 学期）
     * - 1–2 月（寒假/秋季末）：归上学年 第 1 学期
     */
    fun autoTerm(today: LocalDate = today()): TermSpec {
        val month = today.monthValue
        return when {
            month >= 9 -> TermSpec(today.year, 1)
            month >= 3 -> TermSpec(today.year - 1, 2)
            else -> TermSpec(today.year - 1, 1)
        }
    }

    fun shouldReplaceLatest(existing: TermSpec?, incoming: TermSpec): Boolean =
        existing == null || incoming.rank >= existing.rank

    /**
     * 推算学期第 1 周周一：
     * - 第 1 学期：8 月末的第一个周一（>= 8-26）
     * - 第 2 学期：2 月末的第一个周一（>= 2-23）
     * - 短学期：6 月初的第一个周一（>= 6-1）
     */
    fun defaultTermStart(xnm: Int, term: Int): LocalDate {
        val anchor = when (term) {
            2 -> LocalDate.of(xnm + 1, 2, 23)
            3 -> LocalDate.of(xnm + 1, 6, 1)
            else -> LocalDate.of(xnm, 8, 26)
        }
        return anchor.with(TemporalAdjusters.nextOrSame(DayOfWeek.MONDAY))
    }

    fun defaultTermStartMillis(
        xnm: Int,
        term: Int,
        zone: ZoneId = ZoneId.systemDefault()
    ): Long = defaultTermStart(xnm, term).atStartOfDay(zone).toInstant().toEpochMilli()

    /** 今天处于第几周（开学前返回 1）。 */
    fun weekOf(termStart: LocalDate, today: LocalDate = today()): Int {
        val days = ChronoUnit.DAYS.between(termStart, today)
        if (days < 0) return 1
        return (days / 7).toInt() + 1
    }

    /** 供拉取课表时按优先级尝试的教务 `(xnm, xqm)` 候选列表。 */
    fun candidateJwglTerms(
        preferredXnm: String = "",
        preferredXqm: String = "",
        today: LocalDate = today()
    ): List<Pair<String, String>> {
        val out = LinkedHashSet<Pair<String, String>>()
        val pxnm = preferredXnm.trim()
        val pxqm = preferredXqm.trim()
        if (pxnm.isNotBlank() && pxqm.isNotBlank()) {
            val selected = TermSpec.fromJwgl(pxnm, pxqm, autoTerm(today))
            out.add(selected.xnm.toString() to selected.jwglXqm)
        }
        val current = autoTerm(today)
        out.add(current.xnm.toString() to current.jwglXqm)
        val prev = if (current.term == 2) TermSpec(current.xnm, 1) else TermSpec(current.xnm - 1, 2)
        val prev2 = if (prev.term == 2) TermSpec(prev.xnm, 1) else TermSpec(prev.xnm - 1, 2)
        val next = if (current.term == 1) TermSpec(current.xnm, 2) else TermSpec(current.xnm + 1, 1)
        out.add(prev.xnm.toString() to prev.jwglXqm)
        out.add(next.xnm.toString() to next.jwglXqm)
        out.add(prev2.xnm.toString() to prev2.jwglXqm)
        return out.toList()
    }

    /** 下拉可选学期列表。 */
    fun selectableTerms(center: TermSpec = autoTerm()): List<TermSpec> = buildList {
        for (xnm in (center.xnm - 1)..(center.xnm + 1)) {
            add(TermSpec(xnm, 1))
            add(TermSpec(xnm, 2))
        }
    }
}
