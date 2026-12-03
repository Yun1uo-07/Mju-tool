package com.mju.campus.data

import java.time.Instant
import java.time.ZoneId
import java.util.Collections

/**
 * 周次解析：把教务返回的 `zcd`（如 `1-16周`、`1-8周,10-16周`、`1-15单周`、`2-16双周`）
 * 解析成具体周次集合，用于按周筛选课表。
 */
object Weeks {

    private const val PARSE_CACHE_LIMIT = 256
    private val parseCache: MutableMap<String, Set<Int>> = Collections.synchronizedMap(
        object : LinkedHashMap<String, Set<Int>>(64, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Set<Int>>?): Boolean =
                size > PARSE_CACHE_LIMIT
        }
    )

    /** 解析周次字符串，返回 1..40 的周次集合。解析不出时返回空集合（调用方按「全周」处理）。 */
    fun parse(spec: String): Set<Int> {
        parseCache[spec]?.let { return it }
        val result = parseUncached(spec)
        parseCache[spec] = result
        return result
    }

    private fun parseUncached(spec: String): Set<Int> {
        val s = spec.trim()
            .replace("周", "")
            .replace("第", "")
            .replace("，", ",")
            .replace("、", ",")
            .replace("；", ",")
            .replace(";", ",")
            // 教务导出里连字符有全角/半角/长短横线各种写法，统一成 ASCII `-`
            .replace("~", "-")
            .replace("～", "-")
            .replace("—", "-")
            .replace("–", "-")
            .replace("－", "-")
            .replace("−", "-")
            .replace("至", "-")
            .replace(" ", "")
        if (s.isEmpty()) return emptySet()

        val out = LinkedHashSet<Int>()
        // 单双周标记可能只作用于某一段：
        // `9-11周(单),12-14周,16-18周` 里的 12-14 是全周，不是单周。
        // 旧实现把整个字符串里的“单”当成全局标记，导致 12-14 被删掉。
        for (rawPart in s.split(",")) {
            if (rawPart.isBlank()) continue
            val oddOnly = rawPart.contains("单")
            val evenOnly = rawPart.contains("双")
            val cleaned = rawPart.replace("单", "")
                .replace("双", "")
                .replace("(", "")
                .replace(")", "")
            val partWeeks = LinkedHashSet<Int>()
            for (part in cleaned.split("-")) {
                if (part.isBlank()) continue
                part.toIntOrNull()?.let { partWeeks.add(it) }
            }
            // `a-b` 形式需要展开；上面的 split 后只有两个数字，单独处理。
            val range = cleaned.split("-")
            if (range.size == 2) {
                val a = range[0].toIntOrNull()
                val b = range[1].toIntOrNull()
                if (a != null && b != null && a <= b) {
                    for (w in a..b) partWeeks.add(w)
                }
            }
            val filtered = when {
                oddOnly && !evenOnly -> partWeeks.filterTo(LinkedHashSet()) { it in 1..40 && it % 2 == 1 }
                evenOnly && !oddOnly -> partWeeks.filterTo(LinkedHashSet()) { it in 1..40 && it % 2 == 0 }
                else -> partWeeks.filterTo(LinkedHashSet()) { it in 1..40 }
            }
            out.addAll(filtered)
        }
        return if (out.isEmpty()) emptySet() else Collections.unmodifiableSet(out)
    }

    /** 把周次集合压缩成 `1-8,10-16` 形式。空集合返回空串。 */
    fun format(set: Set<Int>): String {
        if (set.isEmpty()) return ""
        val sorted = set.filter { it > 0 }.sorted()
        if (sorted.isEmpty()) return ""
        val parts = ArrayList<String>()
        var start = sorted[0]
        var prev = sorted[0]
        for (i in 1 until sorted.size) {
            val cur = sorted[i]
            if (cur == prev + 1) {
                prev = cur
            } else {
                parts.add(if (start == prev) "$start" else "$start-$prev")
                start = cur
                prev = cur
            }
        }
        parts.add(if (start == prev) "$start" else "$start-$prev")
        return parts.joinToString(",")
    }

    /** 该课程在指定周是否要上。周次为空视为全周有效。 */
    fun isActive(course: Course, week: Int): Boolean {
        val set = parse(course.weeks)
        return set.isEmpty() || week in set
    }

    /** 第 week 周对应的周一 00:00（毫秒）。 */
    fun mondayOf(week: Int, weekStartMillis: Long): Long =
        weekStartMillis + (week - 1).toLong() * 7L * 24 * 3600 * 1000

    /** 今天是第几周（1 起）。未设置开学日期或超出范围返回 0。 */
    fun currentWeek(weekStartMillis: Long, totalWeeks: Int, now: Long = System.currentTimeMillis()): Int {
        if (weekStartMillis <= 0L) return 0
        if (now < weekStartMillis) return 0
        val week = ((now - weekStartMillis) / (7L * 24 * 3600 * 1000)).toInt() + 1
        return if (week in 1..totalWeeks) week else 0
    }

    /** 今天是本周第几天（1=周一 … 7=周日）。 */
    fun todayIndex(now: Long = System.currentTimeMillis()): Int {
        val cal = java.util.Calendar.getInstance().apply { timeInMillis = now }
        val dow = cal.get(java.util.Calendar.DAY_OF_WEEK) // 1=周日
        return if (dow == java.util.Calendar.SUNDAY) 7 else dow - 1
    }

    /**
     * 今天的日期串 `yyyy-MM-dd`，用来当 Compose `remember` 的 key。
     *
     * 为什么需要它：`remember(weekStartMillis, totalWeeks)` 这两个 key 在跨天时**不会变**，
     * 所以 App 后台过夜、第二天回到课表页时，`currentWeek()` 还是昨天算出来的结果——
     * 周一早上打开会看到上周的课表。把"今天"也放进 key，跨天时它自然变化，重算即生效。
     */
    fun todayKey(now: Long = System.currentTimeMillis()): String =
        Instant.ofEpochMilli(now).atZone(ZoneId.systemDefault()).toLocalDate().toString()

    /**
     * 该课在 [week] 周、[dayOfWeek] 这天是否要上（周次 + 星期双重判断）。
     * 给课表渲染用，省得每处都写两遍条件。
     */
    fun isActiveOn(course: Course, week: Int, dayOfWeek: Int): Boolean =
        course.dayOfWeek == dayOfWeek && isActive(course, week)
}
