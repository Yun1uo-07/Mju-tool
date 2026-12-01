package com.mju.campus.data

/**
 * 课表前后对比。
 *
 * ## 为什么要这个
 *
 * 老师临时调课、换教室、停课 —— 这些变化只在教务系统里，学生不打开就不知道。
 * 但"打开系统才能知道"这件事本身是可以解决的：后台定期拉一次，比对前后差异，
 * 有变化就发通知。这个对象负责的是**比对**这一段（纯函数，可单测）。
 */
object ScheduleDiff {

    /** 一条变化 */
    data class Change(
        /** 课程名 */
        val courseName: String,
        /** 人类可读描述，如「周三 3-4 节 改到 3B201」 */
        val detail: String,
        val kind: Kind
    ) {
        enum class Kind { ADDED, REMOVED, MOVED }
    }

    /**
     * 比对两批课表（都应是 `source == jwgl` 的教务课，调用方先过滤）。
     *
     * 判定口径：
     *  - 以「课程名 + 星期 + 节次 + 周次」为身份；
     *  - 身份相同但教室/老师变了 → MOVED（换教室是最常见的情况）；
     *  - 旧有新无 → REMOVED；新有旧无 → ADDED。
     */
    fun diff(old: List<Course>, new: List<Course>): List<Change> {
        if (old.isEmpty() && new.isEmpty()) return emptyList()

        val oldMap = old.associateBy { keyOf(it) }
        val newMap = new.associateBy { keyOf(it) }

        val changes = ArrayList<Change>()

        for ((key, n) in newMap) {
            val o = oldMap[key]
            if (o == null) {
                changes += Change(n.name, "${slotText(n)} 新增", Change.Kind.ADDED)
                continue
            }
            val moved = buildList {
                if (o.location.trim() != n.location.trim() && n.location.isNotBlank()) {
                    add("教室 ${o.location.ifBlank { "?" }} → ${n.location}")
                }
                if (o.teacher.trim() != n.teacher.trim() && n.teacher.isNotBlank()) {
                    add("教师 → ${n.teacher}")
                }
            }
            if (moved.isNotEmpty()) {
                changes += Change(n.name, "${slotText(n)} " + moved.joinToString("，"), Change.Kind.MOVED)
            }
        }

        for ((key, o) in oldMap) {
            if (key !in newMap) {
                changes += Change(o.name, "${slotText(o)} 已取消", Change.Kind.REMOVED)
            }
        }
        return changes
    }

    /**
     * 身份键。
     *
     * 不含教室/老师：这两项变了要报"换教室"，而不是"取消 + 新增"两条。
     * 也不含课程 id —— 教务同步时 id 里已经带了课程号，但补课/调周的 id 会变，
     * 用语义键更稳。
     */
    private fun keyOf(c: Course): String =
        "${c.name.trim()}|${c.dayOfWeek}|${c.startPeriod}-${c.endPeriod}|${c.weeks}"

    private fun slotText(c: Course): String {
        val day = "一二三四五六日".getOrNull(c.dayOfWeek - 1)?.let { "周$it" } ?: "周?"
        val periods = if (c.startPeriod == c.endPeriod) {
            "第${c.startPeriod}节"
        } else {
            "第${c.startPeriod}-${c.endPeriod}节"
        }
        return "$day $periods"
    }

    /** 通知标题用：一句话概括。 */
    fun summary(changes: List<Change>): String {
        if (changes.isEmpty()) return ""
        val added = changes.count { it.kind == Change.Kind.ADDED }
        val removed = changes.count { it.kind == Change.Kind.REMOVED }
        val moved = changes.count { it.kind == Change.Kind.MOVED }
        return buildList {
            if (added > 0) add("新增 $added")
            if (removed > 0) add("取消 $removed")
            if (moved > 0) add("调整 $moved")
        }.joinToString(" · ")
    }
}
