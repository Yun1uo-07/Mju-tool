package com.mju.campus.data.chaoxing

import com.mju.campus.data.ChaoxingNotice
import com.mju.campus.data.CxExam
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/**
 * 考试列表合并器。
 *
 * 两个来源：
 *  1. 教务/学习通考试接口（`exam-list`）——字段最全，但各校入口不同，
 *     而且**已结束的考试经常在另一个页签里**，接口拉不到；
 *  2. 通知流里的「考试通知」——一定包含考试时间，过期了也还在。
 *
 * 所以界面上的考试 = 接口结果 + 通知里的考试，按课程 + 标题去重，
 * 再用时间判断「已结束 / 进行中 / 未开始」，保证截止之后也留在列表里。
 */
object CxExamMerge {

    private val TIME_LINE = Regex("""考试时间\s*[:：]\s*([^\n]+)""")
    private val COURSE_LINE = Regex("""课程名称\s*[:：]\s*([^\n]+)""")
    private val NAME_LINE = Regex("""考试名称\s*[:：]\s*([^\n]+)""")
    private val STAMP = Regex("""(\d{1,2})[-/](\d{1,2})\s+(\d{1,2}):(\d{2})""")

    /** 通知 → 考试条目。解析不出时间的通知不进考试列表。 */
    fun fromNotices(notices: List<ChaoxingNotice>, now: Long = System.currentTimeMillis()): List<CxExam> {
        val out = ArrayList<CxExam>()
        for (n in notices) {
            if (n.kind != "exam") continue
            val text = listOf(n.title, n.content).joinToString("\n")
            val timeLine = TIME_LINE.find(text)?.groupValues?.getOrNull(1)?.trim().orEmpty()
            val stamps = STAMP.findAll(timeLine).toList()
            if (stamps.isEmpty()) continue
            val start = toDateTime(stamps.first(), now)
            val end = toDateTime(stamps.last(), now) ?: start
            val courseName = COURSE_LINE.find(text)?.groupValues?.getOrNull(1)?.trim().orEmpty()
            val examName = NAME_LINE.find(text)?.groupValues?.getOrNull(1)?.trim()
                .orEmpty().ifBlank { n.title }
            val state = stateAt(start, end, now)
            out.add(
                CxExam(
                    id = "notice|${n.id}",
                    courseName = courseName,
                    title = examName,
                    state = state,
                    statusText = statusAt(start, end, now),
                    timeText = timeLine,
                    url = n.url
                )
            )
        }
        return out.distinctBy { "${it.courseName}|${it.title}|${it.timeText}" }
    }

    /**
     * 合并接口结果与通知结果。
     * 接口条目如果没有状态，也按时间补一个「已结束」，避免过期后从界面消失。
     */
    fun merge(
        synced: List<CxExam>,
        notices: List<ChaoxingNotice>,
        now: Long = System.currentTimeMillis()
    ): List<CxExam> {
        val fromNotice = fromNotices(notices, now)
        val keys = HashSet<String>()
        val merged = ArrayList<CxExam>()

        for (e in synced) {
            val key = "${e.courseName}|${e.title}"
            keys.add(key)
            val stamps = STAMP.findAll(e.timeText).toList()
            val patched = if (e.state == 0 && stamps.size >= 2) {
                val start = toDateTime(stamps.first(), now)
                val end = toDateTime(stamps.last(), now) ?: start
                e.copy(
                    state = stateAt(start, end, now),
                    statusText = statusAt(start, end, now)
                )
            } else e
            merged.add(patched)
        }
        for (e in fromNotice) {
            val key = "${e.courseName}|${e.title}"
            if (key in keys) continue
            keys.add(key)
            merged.add(e)
        }
        // 未结束的排前面，已结束的按时间倒序垫底
        return merged.sortedWith(
            compareBy<CxExam> { it.state == 3 }
                .thenByDescending { it.timeText }
        )
    }

    private fun toDateTime(match: MatchResult, now: Long): LocalDateTime? {
        val month = match.groupValues[1].toIntOrNull() ?: return null
        val day = match.groupValues[2].toIntOrNull() ?: return null
        val hour = match.groupValues[3].toIntOrNull() ?: return null
        val minute = match.groupValues[4].toIntOrNull() ?: return null
        // 用「现在」的年份，跨年时再回退一年，保证测试和线上口径一致
        val zone = ZoneId.systemDefault()
        val year = java.time.Instant.ofEpochMilli(now).atZone(zone).year
        val candidate = runCatching {
            LocalDateTime.of(LocalDate.of(year, month, day), LocalTime.of(hour, minute))
        }.getOrNull() ?: return null
        val candidateMillis = candidate.atZone(zone).toInstant().toEpochMilli()
        return if (candidateMillis - now > 300L * 24 * 3600 * 1000) {
            candidate.minusYears(1)
        } else candidate
    }

    private fun stateAt(start: LocalDateTime?, end: LocalDateTime?, now: Long): Int {
        val endMillis = end?.atZone(ZoneId.systemDefault())?.toInstant()?.toEpochMilli() ?: return 0
        return if (endMillis < now) 3 else 0
    }

    private fun statusAt(start: LocalDateTime?, end: LocalDateTime?, now: Long): String {
        val startMillis = start?.atZone(ZoneId.systemDefault())?.toInstant()?.toEpochMilli() ?: 0L
        val endMillis = end?.atZone(ZoneId.systemDefault())?.toInstant()?.toEpochMilli() ?: 0L
        return when {
            endMillis in 1 until now -> "已结束"
            startMillis > now -> "未开始"
            startMillis > 0 && endMillis >= now -> "进行中"
            else -> ""
        }
    }
}
