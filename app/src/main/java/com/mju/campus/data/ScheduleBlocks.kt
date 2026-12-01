package com.mju.campus.data

/**
 * 课表里的一个「连续块」。
 *
 * [courses] 只有一个元素时是普通课；**多于一个就是冲突**（同一时段两门课）。
 */
data class ScheduleBlock(
    val startPeriod: Int,
    val endPeriod: Int,
    val courses: List<Course>
) {
    val isConflict: Boolean get() = courses.size > 1
    val periodCount: Int get() = endPeriod - startPeriod + 1
}

/**
 * 把某一天的课切成互不重叠的块。
 *
 * ## 为什么需要
 *
 * 课表直接按 `startPeriod..endPeriod` 画矩形时，两门时间重叠的课会**互相盖住**：
 * 后画的把先画的挡住，用户只看到一门，以为课表少了一门。
 *
 * 典型场景：甲课 1-4 节、乙课 3-6 节（同一格）。正确画法是切成三段：
 *
 *     甲 1-2 节  |  冲突 3-4 节（甲+乙）  |  乙 5-6 节
 *
 * ## 算法
 *
 * 逐节扫（不是逐课扫），看这一节被哪几门课占着：
 *  - 集合相同且相邻 → 合并成一个更长的块；
 *  - 集合变了 → 另起一块。
 *
 * 逐节扫的好处是"任意重叠形态"都对：包含（甲 1-6、乙 2-3）、
 * 链式（甲 1-2、乙 2-3、丙 3-4）、完全重合，都不需要特判。
 *
 * 纯函数，没有 Android 依赖，可以直接单测。
 */
object ScheduleBlocks {

    /**
     * @param courses 全量课程（内部自己按 [dayOfWeek] 过滤）
     * @param day 星期几 1..7
     * @param maxPeriod 作息表节数，默认 12
     */
    fun ofDay(courses: List<Course>, day: Int, maxPeriod: Int = 12): List<ScheduleBlock> {
        val ordered = courses.filter { it.dayOfWeek == day }
        if (ordered.isEmpty()) return emptyList()

        val out = ArrayList<ScheduleBlock>()
        for (p in 1..maxPeriod) {
            val active = ordered.filter { p in it.startPeriod..it.endPeriod }
            if (active.isEmpty()) continue

            val last = out.lastOrNull()
            // 相邻 + 占用集合完全一致 → 延长上一块
            if (last != null && last.endPeriod == p - 1 && sameCourses(last.courses, active)) {
                out[out.lastIndex] = last.copy(endPeriod = p)
            } else {
                out.add(ScheduleBlock(p, p, active))
            }
        }
        return out
    }

    /**
     * 比较两批课是不是同一组。
     *
     * 按 id 比而不是按对象比：同一门课每次同步可能换对象实例，
     * 但 id 是稳定的（见 JwglxtClient.jwglCourseId），所以这里必须用 id。
     */
    private fun sameCourses(a: List<Course>, b: List<Course>): Boolean {
        if (a.size != b.size) return false
        val ids = a.mapTo(HashSet(a.size)) { it.id }
        return b.all { it.id in ids }
    }

    /** 这一天有没有冲突（给顶部提示用）。 */
    fun hasConflict(courses: List<Course>, day: Int, maxPeriod: Int = 12): Boolean =
        ofDay(courses, day, maxPeriod).any { it.isConflict }
}
