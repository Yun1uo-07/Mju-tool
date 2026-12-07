package com.mju.campus.data

/**
 * 周课表小组件「空余留白 · 时间对齐」原生排布规划器。
 *
 * 将每天划分为 4 个大节槽位（`1-2` / `3-4` / `5-6` / `7-8`）；
 * 若本周任一天存在第 9 节及以后的晚课，自动启用第 5 个晚课槽位（`9-12`），所有列保持严格对齐。
 *
 * - 空闲槽位保持 `null`，由原生 `RemoteViews` / Compose 以 `INVISIBLE` 透明留白，露出玻璃底图；
 * - 跨 3-4 节长课（如 `1-4`、`5-7`、`5-8`）在相邻槽位无其他课程冲突时自动合并到 `span01`（占满上午 1-4）或
 *   `span23`（占满下午 5-8）拉长显示，直观反映整段被占用。
 */
data class PlannedWeekDayColumn(
    val dayOfWeek: Int,
    val dayLabel: String,
    val isToday: Boolean,
    /** 固定长度 5，对应大节槽位 0=(1-2), 1=(3-4), 2=(5-6), 3=(7-8), 4=(9-12)。被 span 合并或无课时为 null。 */
    val slots: List<PlannedSlotCard?>,
    /** 合并跨越槽位 0+1（1-4 节）的长课；无则为 null。 */
    val span01: PlannedSlotCard? = null,
    /** 合并跨越槽位 2+3（5-8 节）的长课；无则为 null。 */
    val span23: PlannedSlotCard? = null
)

data class PlannedSlotCard(
    val periodText: String,
    val courseName: String,
    val location: String,
    val colorIndex: Int,
    val isConflict: Boolean,
    val extraCount: Int = 0
)

data class PlannedWeekGrid(
    val hasEvening: Boolean,
    val columns: List<PlannedWeekDayColumn>
)

object WeekSlotLayoutPlanner {

    /** 将单节号映射到大节槽位索引：1-2 -> 0, 3-4 -> 1, 5-6 -> 2, 7-8 -> 3, 9+ -> 4。 */
    fun periodToSlot(period: Int): Int = when {
        period <= 2 -> 0
        period <= 4 -> 1
        period <= 6 -> 2
        period <= 8 -> 3
        else -> 4
    }

    fun plan(columns: List<WidgetDayColumn>): PlannedWeekGrid {
        val hasEvening = columns.any { col -> col.items.any { it.endPeriod >= 9 } }
        val plannedCols = columns.map { planDay(it) }
        return PlannedWeekGrid(hasEvening = hasEvening, columns = plannedCols)
    }

    fun planDay(column: WidgetDayColumn): PlannedWeekDayColumn {
        val sorted = column.items.sortedWith(
            compareBy<WidgetWeekItem> { it.startPeriod }.thenBy { it.endPeriod }
        )

        // 先按起始槽位分桶，统计每个槽位被哪些课程占据
        val slotBuckets = Array(5) { mutableListOf<WidgetWeekItem>() }
        sorted.forEach { item ->
            val startSlot = periodToSlot(item.startPeriod).coerceIn(0, 4)
            slotBuckets[startSlot].add(item)
        }

        val slots = arrayOfNulls<PlannedSlotCard>(5)
        var span01: PlannedSlotCard? = null
        var span23: PlannedSlotCard? = null

        // 判断上午 0..1 合并条件：槽位 0 有且仅有 1 门跨到槽位 1 的课，且槽位 1 本身无其他课
        val cand0 = slotBuckets[0].singleOrNull()
        val merge01 = cand0 != null &&
            periodToSlot(cand0.endPeriod) >= 1 &&
            slotBuckets[1].isEmpty()
        if (merge01 && cand0 != null) {
            span01 = toCard(cand0)
            slotBuckets[0].clear()
        }

        // 判断下午 2..3 合并条件：槽位 2 有且仅有 1 门跨到槽位 3 的课，且槽位 3 本身无其他课
        val cand2 = slotBuckets[2].singleOrNull()
        val merge23 = cand2 != null &&
            periodToSlot(cand2.endPeriod) >= 3 &&
            slotBuckets[3].isEmpty()
        if (merge23 && cand2 != null) {
            span23 = toCard(cand2)
            slotBuckets[2].clear()
        }

        for (s in 0..4) {
            val list = slotBuckets[s]
            if (list.isEmpty()) continue
            val first = list.first()
            slots[s] = if (list.size == 1) {
                toCard(first)
            } else {
                val minP = list.minOf { it.startPeriod }
                val maxP = list.maxOf { it.endPeriod }
                PlannedSlotCard(
                    periodText = "$minP-$maxP",
                    courseName = "${first.courseName}等${list.size}门",
                    location = "",
                    colorIndex = first.colorIndex,
                    isConflict = first.isConflict,
                    extraCount = list.size - 1
                )
            }
        }

        return PlannedWeekDayColumn(
            dayOfWeek = column.dayOfWeek,
            dayLabel = column.dayLabel,
            isToday = column.isToday,
            slots = slots.toList(),
            span01 = span01,
            span23 = span23
        )
    }

    private fun toCard(item: WidgetWeekItem): PlannedSlotCard = PlannedSlotCard(
        periodText = item.periodText,
        courseName = item.courseName,
        location = item.location,
        colorIndex = item.colorIndex,
        isConflict = item.isConflict
    )

    /** 装扮工坊实时预览用的示例周课表（与经典空余留白场景一致，含周一上午空、周五 5-7 跨槽拉长）。 */
    fun samplePreviewColumns(is7Day: Boolean): List<WidgetDayColumn> {
        val base = listOf(
            WidgetDayColumn(
                dayOfWeek = 1, dayLabel = "周一", isToday = false, totalBlockCount = 2,
                items = listOf(
                    WidgetWeekItem("5-6", "实用美术基础", "工B311", colorIndex = 5, isConflict = false, startPeriod = 5, endPeriod = 6),
                    WidgetWeekItem("7-8", "思政法治", "3A216", colorIndex = 2, isConflict = false, startPeriod = 7, endPeriod = 8)
                )
            ),
            WidgetDayColumn(
                dayOfWeek = 2, dayLabel = "周二", isToday = false, totalBlockCount = 1,
                items = listOf(
                    WidgetWeekItem("5-6", "大学英语1", "1B201", colorIndex = 3, isConflict = false, startPeriod = 5, endPeriod = 6)
                )
            ),
            WidgetDayColumn(
                dayOfWeek = 3, dayLabel = "周三", isToday = true, totalBlockCount = 2,
                items = listOf(
                    WidgetWeekItem("1-2", "传播学概论", "3A605", colorIndex = 4, isConflict = false, startPeriod = 1, endPeriod = 2),
                    WidgetWeekItem("3-4", "大学体育", "体育馆", colorIndex = 0, isConflict = false, startPeriod = 3, endPeriod = 4)
                )
            ),
            WidgetDayColumn(
                dayOfWeek = 4, dayLabel = "周四", isToday = false, totalBlockCount = 2,
                items = listOf(
                    WidgetWeekItem("1-2", "广告学概论", "2B101", colorIndex = 1, isConflict = false, startPeriod = 1, endPeriod = 2),
                    WidgetWeekItem("7-8", "思政法治", "3A216", colorIndex = 2, isConflict = false, startPeriod = 7, endPeriod = 8)
                )
            ),
            WidgetDayColumn(
                dayOfWeek = 5, dayLabel = "周五", isToday = false, totalBlockCount = 3,
                items = listOf(
                    WidgetWeekItem("1-2", "大学英语1", "1B201", colorIndex = 3, isConflict = false, startPeriod = 1, endPeriod = 2),
                    WidgetWeekItem("3-4", "中国文学", "3A402", colorIndex = 4, isConflict = false, startPeriod = 3, endPeriod = 4),
                    WidgetWeekItem("5-7", "市场营销学", "工B509", colorIndex = 0, isConflict = false, startPeriod = 5, endPeriod = 7)
                )
            )
        )
        if (!is7Day) return base
        return base + listOf(
            WidgetDayColumn(
                dayOfWeek = 6, dayLabel = "周六", isToday = false, totalBlockCount = 1,
                items = listOf(
                    WidgetWeekItem("3-4", "创新选修", "2A105", colorIndex = 1, isConflict = false, startPeriod = 3, endPeriod = 4)
                )
            ),
            WidgetDayColumn(dayOfWeek = 7, dayLabel = "周日", isToday = false, totalBlockCount = 0, items = emptyList())
        )
    }
}
