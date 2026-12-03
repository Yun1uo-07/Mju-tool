package com.mju.campus.widget

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.os.SystemClock
import android.util.Log
import android.view.View
import android.widget.RemoteViews
import com.mju.campus.MainActivity
import com.mju.campus.R
import com.mju.campus.data.AppRepository
import com.mju.campus.data.CampusWidgetSnapshot
import com.mju.campus.data.NextClassInfo
import com.mju.campus.data.Semester
import com.mju.campus.data.WidgetCourseStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.util.Calendar

/**
 * 校园桌面小组件统一渲染器。
 *
 * 所有组件共用 [CampusWidgetSnapshot]，只读一次 DataStore/缓存并保持相同的
 * `@RemoteView` 自检（[validate]）与纯文本兜底（[buildFallback]）策略。
 */
class NextClassWidget : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        val snapshot = loadSnapshot(context)
        appWidgetIds.forEach { id -> renderNextClass(context, appWidgetManager, id, snapshot) }
    }

    override fun onEnabled(context: Context) {
        WidgetScheduler.scheduleNextBoundary(context)
    }

    override fun onDisabled(context: Context) {
        if (!hasAnyWidgets(context)) {
            WidgetScheduler.cancel(context)
        }
    }

    companion object {
        private const val TAG = "NextClassWidget"

        private val ALL_RECEIVERS = listOf(
            NextClassWidgetReceiver::class.java,
            CompactNextWidgetReceiver::class.java,
            TodayScheduleWidgetReceiver::class.java,
            TodayVerticalWidgetReceiver::class.java,
            WeekScheduleWidgetReceiver::class.java
        )

        private val COURSE_BG_RES = intArrayOf(
            R.drawable.widget_course_0,
            R.drawable.widget_course_1,
            R.drawable.widget_course_2,
            R.drawable.widget_course_3,
            R.drawable.widget_course_4,
            R.drawable.widget_course_5
        )

        private data class TodayRowIds(val root: Int, val time: Int, val name: Int, val place: Int)
        private val TODAY_ROWS = listOf(
            TodayRowIds(R.id.today_row_0, R.id.today_time_0, R.id.today_name_0, R.id.today_place_0),
            TodayRowIds(R.id.today_row_1, R.id.today_time_1, R.id.today_name_1, R.id.today_place_1),
            TodayRowIds(R.id.today_row_2, R.id.today_time_2, R.id.today_name_2, R.id.today_place_2),
            TodayRowIds(R.id.today_row_3, R.id.today_time_3, R.id.today_name_3, R.id.today_place_3)
        )

        private data class VTodayRowIds(val root: Int, val meta: Int, val name: Int, val place: Int)
        private val VTODAY_ROWS = listOf(
            VTodayRowIds(R.id.vtoday_row_0, R.id.vtoday_meta_0, R.id.vtoday_name_0, R.id.vtoday_place_0),
            VTodayRowIds(R.id.vtoday_row_1, R.id.vtoday_meta_1, R.id.vtoday_name_1, R.id.vtoday_place_1),
            VTodayRowIds(R.id.vtoday_row_2, R.id.vtoday_meta_2, R.id.vtoday_name_2, R.id.vtoday_place_2),
            VTodayRowIds(R.id.vtoday_row_3, R.id.vtoday_meta_3, R.id.vtoday_name_3, R.id.vtoday_place_3),
            VTodayRowIds(R.id.vtoday_row_4, R.id.vtoday_meta_4, R.id.vtoday_name_4, R.id.vtoday_place_4)
        )

        private data class WeekCardIds(val card: Int, val period: Int, val name: Int, val room: Int)
        private data class WeekColIds(val col: Int, val header: Int, val cards: List<WeekCardIds>, val more: Int)
        private val WEEK_COLS = listOf(
            WeekColIds(
                R.id.week_col_0, R.id.week_hd_0,
                listOf(
                    WeekCardIds(R.id.week_card_0_0, R.id.week_p_0_0, R.id.week_n_0_0, R.id.week_r_0_0),
                    WeekCardIds(R.id.week_card_0_1, R.id.week_p_0_1, R.id.week_n_0_1, R.id.week_r_0_1),
                    WeekCardIds(R.id.week_card_0_2, R.id.week_p_0_2, R.id.week_n_0_2, R.id.week_r_0_2),
                    WeekCardIds(R.id.week_card_0_3, R.id.week_p_0_3, R.id.week_n_0_3, R.id.week_r_0_3)
                ),
                R.id.week_more_0
            ),
            WeekColIds(
                R.id.week_col_1, R.id.week_hd_1,
                listOf(
                    WeekCardIds(R.id.week_card_1_0, R.id.week_p_1_0, R.id.week_n_1_0, R.id.week_r_1_0),
                    WeekCardIds(R.id.week_card_1_1, R.id.week_p_1_1, R.id.week_n_1_1, R.id.week_r_1_1),
                    WeekCardIds(R.id.week_card_1_2, R.id.week_p_1_2, R.id.week_n_1_2, R.id.week_r_1_2),
                    WeekCardIds(R.id.week_card_1_3, R.id.week_p_1_3, R.id.week_n_1_3, R.id.week_r_1_3)
                ),
                R.id.week_more_1
            ),
            WeekColIds(
                R.id.week_col_2, R.id.week_hd_2,
                listOf(
                    WeekCardIds(R.id.week_card_2_0, R.id.week_p_2_0, R.id.week_n_2_0, R.id.week_r_2_0),
                    WeekCardIds(R.id.week_card_2_1, R.id.week_p_2_1, R.id.week_n_2_1, R.id.week_r_2_1),
                    WeekCardIds(R.id.week_card_2_2, R.id.week_p_2_2, R.id.week_n_2_2, R.id.week_r_2_2),
                    WeekCardIds(R.id.week_card_2_3, R.id.week_p_2_3, R.id.week_n_2_3, R.id.week_r_2_3)
                ),
                R.id.week_more_2
            ),
            WeekColIds(
                R.id.week_col_3, R.id.week_hd_3,
                listOf(
                    WeekCardIds(R.id.week_card_3_0, R.id.week_p_3_0, R.id.week_n_3_0, R.id.week_r_3_0),
                    WeekCardIds(R.id.week_card_3_1, R.id.week_p_3_1, R.id.week_n_3_1, R.id.week_r_3_1),
                    WeekCardIds(R.id.week_card_3_2, R.id.week_p_3_2, R.id.week_n_3_2, R.id.week_r_3_2),
                    WeekCardIds(R.id.week_card_3_3, R.id.week_p_3_3, R.id.week_n_3_3, R.id.week_r_3_3)
                ),
                R.id.week_more_3
            ),
            WeekColIds(
                R.id.week_col_4, R.id.week_hd_4,
                listOf(
                    WeekCardIds(R.id.week_card_4_0, R.id.week_p_4_0, R.id.week_n_4_0, R.id.week_r_4_0),
                    WeekCardIds(R.id.week_card_4_1, R.id.week_p_4_1, R.id.week_n_4_1, R.id.week_r_4_1),
                    WeekCardIds(R.id.week_card_4_2, R.id.week_p_4_2, R.id.week_n_4_2, R.id.week_r_4_2),
                    WeekCardIds(R.id.week_card_4_3, R.id.week_p_4_3, R.id.week_n_4_3, R.id.week_r_4_3)
                ),
                R.id.week_more_4
            )
        )

        fun hasAnyWidgets(context: Context): Boolean {
            val mgr = AppWidgetManager.getInstance(context) ?: return false
            return ALL_RECEIVERS.any { cls ->
                mgr.getAppWidgetIds(ComponentName(context, cls)).isNotEmpty()
            }
        }

        /** 渲染全套校园桌面小组件，并重排下一次边界闹钟。 */
        fun refresh(context: Context) {
            val mgr = AppWidgetManager.getInstance(context) ?: return
            val nextIds = mgr.getAppWidgetIds(ComponentName(context, NextClassWidgetReceiver::class.java))
            val compactIds = mgr.getAppWidgetIds(ComponentName(context, CompactNextWidgetReceiver::class.java))
            val todayIds = mgr.getAppWidgetIds(ComponentName(context, TodayScheduleWidgetReceiver::class.java))
            val verticalIds = mgr.getAppWidgetIds(ComponentName(context, TodayVerticalWidgetReceiver::class.java))
            val weekIds = mgr.getAppWidgetIds(ComponentName(context, WeekScheduleWidgetReceiver::class.java))

            if (nextIds.isEmpty() && compactIds.isEmpty() && todayIds.isEmpty() &&
                verticalIds.isEmpty() && weekIds.isEmpty()
            ) {
                WidgetScheduler.cancel(context)
                return
            }

            val snapshot = loadSnapshot(context)
            nextIds.forEach { renderNextClass(context, mgr, it, snapshot) }
            compactIds.forEach { renderCompactNext(context, mgr, it, snapshot) }
            todayIds.forEach { renderTodaySchedule(context, mgr, it, snapshot) }
            verticalIds.forEach { renderTodayVertical(context, mgr, it, snapshot) }
            weekIds.forEach { renderWeekSchedule(context, mgr, it, snapshot) }

            WidgetScheduler.scheduleNextBoundary(context)
        }

        fun refreshAsync(context: Context) {
            val app = context.applicationContext
            CoroutineScope(Dispatchers.Default + SupervisorJob()).launch {
                runCatching { refresh(app) }.onFailure { Log.w(TAG, "刷新小组件失败", it) }
            }
        }

        internal fun render(context: Context, mgr: AppWidgetManager, widgetId: Int) {
            renderNextClass(context, mgr, widgetId, loadSnapshot(context))
        }

        private fun loadSnapshot(context: Context): CampusWidgetSnapshot {
            val repo = AppRepository.get(context)
            return runBlocking {
                val courses = repo.courses.first()
                val settings = repo.settings.first()
                val term = repo.selectedTerm.first()
                val periodTimes = repo.scheduleTiming.first().toPairs()
                val adjustments = repo.scheduleAdjustments.first()
                CampusWidgetSnapshot.build(
                    courses = courses,
                    settings = settings,
                    termLabel = term.label,
                    periodTimes = periodTimes,
                    adjustments = adjustments
                )
            }
        }

        private fun renderWithFallback(
            context: Context,
            mgr: AppWidgetManager,
            widgetId: Int,
            snapshot: CampusWidgetSnapshot,
            openToday: Boolean,
            builder: () -> RemoteViews
        ) {
            val views = runCatching(builder).getOrNull()
            val ok = views != null && validate(context, views) &&
                runCatching { mgr.updateAppWidget(widgetId, views) }.isSuccess
            if (!ok) {
                Log.w(TAG, "主布局不可用，改用兜底布局")
                runCatching { mgr.updateAppWidget(widgetId, buildFallback(context, snapshot, openToday)) }
                    .onFailure { Log.w(TAG, "兜底布局也失败", it) }
            }
        }

        private fun renderNextClass(
            context: Context,
            mgr: AppWidgetManager,
            widgetId: Int,
            snapshot: CampusWidgetSnapshot
        ) = renderWithFallback(context, mgr, widgetId, snapshot, openToday = false) {
            buildNextClassViews(context, snapshot)
        }

        private fun renderCompactNext(
            context: Context,
            mgr: AppWidgetManager,
            widgetId: Int,
            snapshot: CampusWidgetSnapshot
        ) = renderWithFallback(context, mgr, widgetId, snapshot, openToday = false) {
            buildCompactNextViews(context, snapshot)
        }

        private fun renderTodaySchedule(
            context: Context,
            mgr: AppWidgetManager,
            widgetId: Int,
            snapshot: CampusWidgetSnapshot
        ) = renderWithFallback(context, mgr, widgetId, snapshot, openToday = true) {
            buildTodayScheduleViews(context, snapshot)
        }

        private fun renderTodayVertical(
            context: Context,
            mgr: AppWidgetManager,
            widgetId: Int,
            snapshot: CampusWidgetSnapshot
        ) = renderWithFallback(context, mgr, widgetId, snapshot, openToday = true) {
            buildTodayVerticalViews(context, snapshot)
        }

        private fun renderWeekSchedule(
            context: Context,
            mgr: AppWidgetManager,
            widgetId: Int,
            snapshot: CampusWidgetSnapshot
        ) = renderWithFallback(context, mgr, widgetId, snapshot, openToday = false) {
            buildWeekScheduleViews(context, snapshot)
        }

        private fun validate(context: Context, views: RemoteViews): Boolean =
            runCatching { views.apply(context, null) }.isSuccess

        /** 只用 LinearLayout + TextView 的兜底布局。 */
        private fun buildFallback(
            context: Context,
            snapshot: CampusWidgetSnapshot,
            openToday: Boolean
        ): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget_fallback)
            val info = snapshot.nextClass
            if (info == null) {
                views.setTextViewText(R.id.fallback_title, if (openToday) "今日课表" else "下一节课")
                views.setTextViewText(
                    R.id.fallback_course,
                    if (!snapshot.hasScheduleData) "还没有课表数据" else "今天没有课了"
                )
                views.setTextViewText(R.id.fallback_when, "")
            } else {
                views.setTextViewText(R.id.fallback_title, if (info.ongoing) "正在上课" else info.dayLabel)
                views.setTextViewText(R.id.fallback_course, info.courseName)
                views.setTextViewText(
                    R.id.fallback_when,
                    info.periodText + if (info.location.isNotBlank()) " · @" + info.location else ""
                )
            }
            views.setOnClickPendingIntent(R.id.fallback_root, launchIntent(context, openToday))
            return views
        }

        private fun buildNextClassViews(context: Context, snapshot: CampusWidgetSnapshot): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget_next_class)
            views.setOnClickPendingIntent(R.id.widget_root, launchIntent(context, openToday = false))
            bindNextClassContent(
                context = context,
                views = views,
                snapshot = snapshot,
                pillId = R.id.widget_pill,
                countdownId = R.id.widget_countdown,
                courseId = R.id.widget_course,
                whenId = R.id.widget_when,
                placeId = R.id.widget_place,
                emptyTitleId = R.id.widget_empty_title,
                emptyHintId = R.id.widget_empty_hint
            )
            return views
        }

        private fun buildCompactNextViews(context: Context, snapshot: CampusWidgetSnapshot): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget_compact_next)
            views.setOnClickPendingIntent(R.id.compact_root, launchIntent(context, openToday = false))
            bindNextClassContent(
                context = context,
                views = views,
                snapshot = snapshot,
                pillId = R.id.compact_pill,
                countdownId = R.id.compact_countdown,
                courseId = R.id.compact_course,
                whenId = R.id.compact_when,
                placeId = R.id.compact_place,
                emptyTitleId = R.id.compact_empty_title,
                emptyHintId = R.id.compact_empty_hint
            )
            return views
        }

        private fun bindNextClassContent(
            context: Context,
            views: RemoteViews,
            snapshot: CampusWidgetSnapshot,
            pillId: Int,
            countdownId: Int,
            courseId: Int,
            whenId: Int,
            placeId: Int,
            emptyTitleId: Int,
            emptyHintId: Int
        ) {
            val info = snapshot.nextClass
            if (info == null) {
                views.setViewVisibility(countdownId, View.GONE)
                views.setViewVisibility(courseId, View.GONE)
                views.setViewVisibility(whenId, View.GONE)
                views.setViewVisibility(placeId, View.GONE)
                views.setViewVisibility(emptyTitleId, View.VISIBLE)
                views.setViewVisibility(emptyHintId, View.VISIBLE)
                views.setTextViewText(pillId, context.getString(R.string.widget_label_next))
                if (snapshot.hasScheduleData) {
                    views.setTextViewText(emptyTitleId, context.getString(R.string.widget_empty_no_more))
                    views.setTextViewText(emptyHintId, context.getString(R.string.widget_empty_hint))
                } else {
                    views.setTextViewText(emptyTitleId, context.getString(R.string.widget_empty_no_data))
                    views.setTextViewText(emptyHintId, context.getString(R.string.widget_empty_no_data_hint))
                }
                return
            }

            views.setViewVisibility(emptyTitleId, View.GONE)
            views.setViewVisibility(emptyHintId, View.GONE)
            views.setViewVisibility(courseId, View.VISIBLE)
            views.setViewVisibility(whenId, View.VISIBLE)

            views.setTextViewText(pillId, pillText(info))
            views.setTextViewText(courseId, info.courseName)
            views.setTextViewText(whenId, info.periodText)

            if (info.location.isNotBlank()) {
                views.setViewVisibility(placeId, View.VISIBLE)
                views.setTextViewText(placeId, "@" + info.location)
            } else {
                views.setViewVisibility(placeId, View.GONE)
            }

            val target = info.countdownTargetMillis
            if (target > System.currentTimeMillis()) {
                views.setViewVisibility(countdownId, View.VISIBLE)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                    views.setChronometerCountDown(countdownId, true)
                }
                val nowWall = System.currentTimeMillis()
                val elapsedBase = SystemClock.elapsedRealtime() + (target - nowWall)
                views.setChronometer(countdownId, elapsedBase, info.countdownPrefix + " %s", true)
            } else {
                views.setViewVisibility(countdownId, View.GONE)
            }
        }

        private fun buildTodayScheduleViews(context: Context, snapshot: CampusWidgetSnapshot): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget_today_schedule)
            views.setOnClickPendingIntent(R.id.today_root, launchIntent(context, openToday = true))

            views.setTextViewText(R.id.today_title, "今日课表 · ${snapshot.dateLabel}")
            val weekPart = if (snapshot.currentWeek > 0) "第${snapshot.currentWeek}周" else "未开课"
            views.setTextViewText(R.id.today_badge, "$weekPart · ${snapshot.todayCourses.size}节")

            val list = snapshot.todayCourses
            if (list.isEmpty()) {
                TODAY_ROWS.forEach { views.setViewVisibility(it.root, View.GONE) }
                views.setViewVisibility(R.id.today_more, View.GONE)
                views.setViewVisibility(R.id.today_empty_title, View.VISIBLE)
                views.setViewVisibility(R.id.today_empty_hint, View.VISIBLE)
                if (!snapshot.hasScheduleData) {
                    views.setTextViewText(R.id.today_empty_title, context.getString(R.string.widget_empty_no_data))
                    views.setTextViewText(R.id.today_empty_hint, context.getString(R.string.widget_empty_no_data_hint))
                } else {
                    views.setTextViewText(R.id.today_empty_title, "今日无课 · 放松一下")
                    val tomorrowHint = snapshot.tomorrowFirst?.let {
                        "明日首节：${it.courseName} ${it.startTime}" +
                            if (it.location.isNotBlank()) " @${it.location}" else ""
                    } ?: "点这里查看完整课表"
                    views.setTextViewText(R.id.today_empty_hint, tomorrowHint)
                }
                return views
            }

            views.setViewVisibility(R.id.today_empty_title, View.GONE)
            views.setViewVisibility(R.id.today_empty_hint, View.GONE)

            TODAY_ROWS.forEachIndexed { idx, row ->
                val item = list.getOrNull(idx)
                if (item == null) {
                    views.setViewVisibility(row.root, View.GONE)
                } else {
                    views.setViewVisibility(row.root, View.VISIBLE)
                    val isOngoing = item.status == WidgetCourseStatus.ONGOING
                    val isFinished = item.status == WidgetCourseStatus.FINISHED
                    views.setInt(
                        row.root,
                        "setBackgroundResource",
                        if (isOngoing) R.drawable.widget_item_active_bg else R.drawable.widget_item_bg
                    )
                    val timePrefix = if (isOngoing) "上课中 · " else ""
                    views.setTextViewText(row.time, "$timePrefix${item.startTime}")
                    views.setTextColor(
                        row.time,
                        when {
                            isOngoing -> Color.parseColor("#1B8F3A")
                            isFinished -> Color.parseColor("#8E95A2")
                            else -> Color.parseColor("#0A84FF")
                        }
                    )
                    views.setTextViewText(row.name, item.courseName)
                    views.setTextColor(
                        row.name,
                        if (isFinished) Color.parseColor("#7A818E") else Color.parseColor("#16181D")
                    )
                    if (item.location.isNotBlank()) {
                        views.setViewVisibility(row.place, View.VISIBLE)
                        views.setTextViewText(row.place, "@${item.location}")
                    } else {
                        views.setViewVisibility(row.place, View.GONE)
                    }
                }
            }

            val extra = list.size - TODAY_ROWS.size
            if (extra > 0) {
                views.setViewVisibility(R.id.today_more, View.VISIBLE)
                views.setTextViewText(R.id.today_more, "还有 $extra 节课 · 点此查看完整今日课表")
            } else {
                views.setViewVisibility(R.id.today_more, View.GONE)
            }
            return views
        }

        private fun buildTodayVerticalViews(context: Context, snapshot: CampusWidgetSnapshot): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget_today_vertical)
            views.setOnClickPendingIntent(R.id.vtoday_root, launchIntent(context, openToday = true))

            views.setTextViewText(R.id.vtoday_title, "今日课表")
            val weekPart = if (snapshot.currentWeek > 0) "第${snapshot.currentWeek}周" else "未开课"
            views.setTextViewText(R.id.vtoday_sub, "${snapshot.shortDateLabel} · $weekPart")

            val list = snapshot.todayCourses
            if (list.isEmpty()) {
                VTODAY_ROWS.forEach { views.setViewVisibility(it.root, View.GONE) }
                views.setViewVisibility(R.id.vtoday_more, View.GONE)
                views.setViewVisibility(R.id.vtoday_empty_title, View.VISIBLE)
                views.setViewVisibility(R.id.vtoday_empty_hint, View.VISIBLE)
                if (!snapshot.hasScheduleData) {
                    views.setTextViewText(R.id.vtoday_empty_title, "还没有课表")
                    views.setTextViewText(R.id.vtoday_empty_hint, context.getString(R.string.widget_empty_no_data_hint))
                } else {
                    views.setTextViewText(R.id.vtoday_empty_title, "今日无课")
                    val hint = snapshot.tomorrowFirst?.let {
                        "明日：${it.courseName} ${it.startTime}"
                    } ?: "点这里查看周课表"
                    views.setTextViewText(R.id.vtoday_empty_hint, hint)
                }
                return views
            }

            views.setViewVisibility(R.id.vtoday_empty_title, View.GONE)
            views.setViewVisibility(R.id.vtoday_empty_hint, View.GONE)

            VTODAY_ROWS.forEachIndexed { idx, row ->
                val item = list.getOrNull(idx)
                if (item == null) {
                    views.setViewVisibility(row.root, View.GONE)
                } else {
                    views.setViewVisibility(row.root, View.VISIBLE)
                    val isOngoing = item.status == WidgetCourseStatus.ONGOING
                    val isFinished = item.status == WidgetCourseStatus.FINISHED
                    views.setInt(
                        row.root,
                        "setBackgroundResource",
                        if (isOngoing) R.drawable.widget_item_active_bg else R.drawable.widget_item_bg
                    )
                    val tag = when (item.status) {
                        WidgetCourseStatus.ONGOING -> "正在上 · "
                        WidgetCourseStatus.FINISHED -> "已结束 · "
                        WidgetCourseStatus.UPCOMING -> ""
                    }
                    views.setTextViewText(row.meta, "$tag${item.periodText} ${item.startTime}")
                    views.setTextColor(
                        row.meta,
                        when {
                            isOngoing -> Color.parseColor("#1B8F3A")
                            isFinished -> Color.parseColor("#8E95A2")
                            else -> Color.parseColor("#0A84FF")
                        }
                    )
                    views.setTextViewText(row.name, item.courseName)
                    views.setTextColor(
                        row.name,
                        if (isFinished) Color.parseColor("#7A818E") else Color.parseColor("#16181D")
                    )
                    if (item.location.isNotBlank()) {
                        views.setViewVisibility(row.place, View.VISIBLE)
                        views.setTextViewText(row.place, "@${item.location}")
                    } else {
                        views.setViewVisibility(row.place, View.GONE)
                    }
                }
            }

            val extra = list.size - VTODAY_ROWS.size
            if (extra > 0) {
                views.setViewVisibility(R.id.vtoday_more, View.VISIBLE)
                views.setTextViewText(R.id.vtoday_more, "+ 还有 $extra 节课")
            } else {
                views.setViewVisibility(R.id.vtoday_more, View.GONE)
            }
            return views
        }

        private fun buildWeekScheduleViews(context: Context, snapshot: CampusWidgetSnapshot): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget_week_schedule)
            views.setOnClickPendingIntent(R.id.week_root, launchIntent(context, openToday = false))

            val weekLabel = if (snapshot.currentWeek > 0) "第 ${snapshot.currentWeek} 周" else "本周课表"
            views.setTextViewText(R.id.week_title, weekLabel)
            views.setTextViewText(
                R.id.week_sub,
                if (snapshot.hasScheduleData) "${snapshot.termLabel} · ${snapshot.weekTotalCount} 门/节"
                else "未同步课表"
            )

            if (!snapshot.hasScheduleData) {
                views.setViewVisibility(R.id.week_grid, View.GONE)
                views.setViewVisibility(R.id.week_footer, View.GONE)
                views.setViewVisibility(R.id.week_empty, View.VISIBLE)
                views.setTextViewText(R.id.week_empty, "还没有课表数据，点此打开 Mju 同步")
                return views
            }

            views.setViewVisibility(R.id.week_grid, View.VISIBLE)
            views.setViewVisibility(R.id.week_empty, View.GONE)

            WEEK_COLS.forEachIndexed { dIdx, colIds ->
                val dayCol = snapshot.weekColumns.getOrNull(dIdx)
                if (dayCol == null) {
                    views.setViewVisibility(colIds.col, View.GONE)
                    return@forEachIndexed
                }
                views.setViewVisibility(colIds.col, View.VISIBLE)
                views.setTextViewText(colIds.header, dayCol.dayLabel)
                views.setTextColor(
                    colIds.header,
                    if (dayCol.isToday) Color.parseColor("#0A84FF") else Color.parseColor("#60646C")
                )
                views.setInt(
                    colIds.col,
                    "setBackgroundResource",
                    if (dayCol.isToday) R.drawable.widget_col_today_bg else 0
                )

                colIds.cards.forEachIndexed { cIdx, cardIds ->
                    val item = dayCol.items.getOrNull(cIdx)
                    if (item == null) {
                        views.setViewVisibility(cardIds.card, View.GONE)
                    } else {
                        views.setViewVisibility(cardIds.card, View.VISIBLE)
                        val bg = if (item.isConflict) R.drawable.widget_course_conflict
                        else COURSE_BG_RES[item.colorIndex.coerceIn(0, COURSE_BG_RES.lastIndex)]
                        views.setInt(cardIds.card, "setBackgroundResource", bg)
                        views.setTextViewText(cardIds.period, item.periodText)
                        views.setTextViewText(cardIds.name, item.courseName)
                        if (item.location.isNotBlank()) {
                            views.setViewVisibility(cardIds.room, View.VISIBLE)
                            views.setTextViewText(cardIds.room, "@${item.location}")
                        } else {
                            views.setViewVisibility(cardIds.room, View.GONE)
                        }
                    }
                }

                val extra = dayCol.items.size - colIds.cards.size
                if (extra > 0) {
                    views.setViewVisibility(colIds.more, View.VISIBLE)
                    views.setTextViewText(colIds.more, "+$extra")
                } else {
                    views.setViewVisibility(colIds.more, View.GONE)
                }
            }

            if (snapshot.weekendCount > 0) {
                views.setViewVisibility(R.id.week_footer, View.VISIBLE)
                views.setTextViewText(R.id.week_footer, "周末另有 ${snapshot.weekendCount} 门课程 · 点击查看完整 7 天")
            } else {
                views.setViewVisibility(R.id.week_footer, View.GONE)
            }
            return views
        }

        private fun pillText(info: NextClassInfo): String =
            if (info.ongoing) "正在上课" else info.dayLabel

        private fun launchIntent(context: Context, openToday: Boolean): PendingIntent {
            val intent = Intent(context, MainActivity::class.java)
                .putExtra(MainActivity.EXTRA_OPEN, if (openToday) "schedule_today" else "schedule")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            return PendingIntent.getActivity(
                context,
                if (openToday) 1 else 0,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }
    }
}

/**
 * 上下课边界刷新。
 *
 * Chronometer 自己能倒数，但**课本身会换**：8:30 那节上完，组件还挂着它。
 * 系统对组件的定时刷新下限是 30 分钟，等它太晚，所以我们在**下一个边界时刻**
 * 定一个非精确闹钟，到点统一重画全套小组件。
 */
object WidgetScheduler {

    private const val REQUEST_BOUNDARY = 7421
    const val ACTION_BOUNDARY = "com.mju.campus.widget.BOUNDARY"

    fun scheduleNextBoundary(context: Context) {
        val am = context.getSystemService(AlarmManager::class.java) ?: return
        val pi = boundaryIntent(context)
        runCatching { am.cancel(pi) }

        val periodTimes = runCatching {
            runBlocking { AppRepository.get(context).scheduleTiming.first().toPairs() }
        }.getOrDefault(Semester.periodTimes)
        val at = nextBoundaryMillis(periodTimes) ?: return
        runCatching { am.setAndAllowWhileIdle(AlarmManager.RTC, at, pi) }
            .onFailure { Log.w("WidgetScheduler", "设置边界闹钟失败", it) }
    }

    fun cancel(context: Context) {
        val am = context.getSystemService(AlarmManager::class.java) ?: return
        runCatching { am.cancel(boundaryIntent(context)) }
    }

    private fun nextBoundaryMillis(periodTimes: List<Pair<String, String>> = Semester.periodTimes): Long? {
        val now = Calendar.getInstance()
        val nowMs = now.timeInMillis
        val today = ArrayList<Long>()

        for ((start, end) in periodTimes) {
            listOf(start, end).forEach { hhmm ->
                parseMillis(now, hhmm)?.let { today.add(it) }
            }
        }
        today.sort()
        today.firstOrNull { it > nowMs + 1_000L }?.let { return it }

        return (now.clone() as Calendar).apply {
            add(Calendar.DAY_OF_MONTH, 1)
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 5)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }

    private fun parseMillis(base: Calendar, hhmm: String): Long? {
        if (hhmm.isBlank()) return null
        val parts = hhmm.split(":")
        if (parts.size != 2) return null
        val h = parts[0].toIntOrNull() ?: return null
        val m = parts[1].toIntOrNull() ?: return null
        return (base.clone() as Calendar).apply {
            set(Calendar.HOUR_OF_DAY, h)
            set(Calendar.MINUTE, m)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }

    private fun boundaryIntent(context: Context): PendingIntent {
        val intent = Intent(context, NextClassWidgetReceiver::class.java).setAction(ACTION_BOUNDARY)
        return PendingIntent.getBroadcast(
            context,
            REQUEST_BOUNDARY,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}
