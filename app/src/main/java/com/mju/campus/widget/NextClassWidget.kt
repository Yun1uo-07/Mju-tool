package com.mju.campus.widget

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import com.mju.campus.MainActivity
import com.mju.campus.R
import com.mju.campus.data.AppRepository
import com.mju.campus.data.CampusWidgetSnapshot
import com.mju.campus.data.NextClassInfo
import com.mju.campus.data.PlannedSlotCard
import com.mju.campus.data.ResolvedWidgetPalette
import com.mju.campus.data.Semester
import com.mju.campus.data.WeekSlotLayoutPlanner
import com.mju.campus.data.WeekWidgetLayout
import com.mju.campus.data.WidgetCourseStatus
import com.mju.campus.data.WidgetStyleConfig
import com.mju.campus.data.WidgetStyleStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.util.Calendar

/** 七种校园桌面小组件的元信息，供装扮工坊预览、单组件编辑与一键添加到桌面共用。 */
enum class CampusWidgetKind(
    val displayName: String,
    val sizeLabel: String,
    val defaultWidthDp: Int,
    val defaultHeightDp: Int,
    val receiverClass: Class<out AppWidgetProvider>
) {
    NEXT_CLASS("下一节课", "4×1", 280, 78, NextClassWidgetReceiver::class.java),
    COMPACT_NEXT("下一节课 · 迷你", "2×2", 140, 140, CompactNextWidgetReceiver::class.java),
    TODAY_SCHEDULE("今日课表 · 横版", "4×2", 300, 145, TodayScheduleWidgetReceiver::class.java),
    TODAY_VERTICAL("今日课表 · 竖版", "2×4", 150, 290, TodayVerticalWidgetReceiver::class.java),
    TODAY_TOMORROW("今明课表", "4×3", 300, 200, TodayTomorrowWidgetReceiver::class.java),
    WEEK_SCHEDULE("本周课表 · 5天", "4×4", 310, 290, WeekScheduleWidgetReceiver::class.java),
    WEEK7_SCHEDULE("七天周课表", "4×4", 320, 290, Week7ScheduleWidgetReceiver::class.java),
    PASS_CODE("校园通行码", "2×1", 156, 72, PassCodeWidgetReceiver::class.java)
}

enum class PinWidgetStatus {
    REQUESTED,
    UNSUPPORTED,
    FAILED
}

/** 桌面上已放置的小组件实例信息。 */
data class PlacedWidgetInfo(
    val appWidgetId: Int,
    val kind: CampusWidgetKind
)

/**
 * 校园桌面小组件统一渲染器。
 *
 * 所有组件共用 [CampusWidgetSnapshot] 与 [WidgetStyleStore]，只读一次 DataStore/缓存，
 * 按每个实例的 [WidgetStyleConfig] 渲染液态玻璃底图与自适应配色，并保留
 * `@RemoteView` 自检（[validate]）与纯文本兜底（[buildFallback]）策略。
 */
class NextClassWidget : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        val loaded = loadState(context)
        appWidgetIds.forEach { id ->
            renderNextClass(context, appWidgetManager, id, loaded.snapshot, loaded.styles.resolve(id))
        }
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

        private data class LoadedWidgetState(
            val snapshot: CampusWidgetSnapshot,
            val styles: WidgetStyleStore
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

        private val TT_TODAY_ROWS = listOf(
            VTodayRowIds(R.id.tt_t_row_0, R.id.tt_t_meta_0, R.id.tt_t_name_0, R.id.tt_t_place_0),
            VTodayRowIds(R.id.tt_t_row_1, R.id.tt_t_meta_1, R.id.tt_t_name_1, R.id.tt_t_place_1),
            VTodayRowIds(R.id.tt_t_row_2, R.id.tt_t_meta_2, R.id.tt_t_name_2, R.id.tt_t_place_2),
            VTodayRowIds(R.id.tt_t_row_3, R.id.tt_t_meta_3, R.id.tt_t_name_3, R.id.tt_t_place_3)
        )

        private val TT_TOMORROW_ROWS = listOf(
            VTodayRowIds(R.id.tt_m_row_0, R.id.tt_m_meta_0, R.id.tt_m_name_0, R.id.tt_m_place_0),
            VTodayRowIds(R.id.tt_m_row_1, R.id.tt_m_meta_1, R.id.tt_m_name_1, R.id.tt_m_place_1),
            VTodayRowIds(R.id.tt_m_row_2, R.id.tt_m_meta_2, R.id.tt_m_name_2, R.id.tt_m_place_2),
            VTodayRowIds(R.id.tt_m_row_3, R.id.tt_m_meta_3, R.id.tt_m_name_3, R.id.tt_m_place_3)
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

        private val WEEK7_COLS = listOf(
            WeekColIds(
                R.id.week7_col_0, R.id.week7_hd_0,
                listOf(
                    WeekCardIds(R.id.week7_card_0_0, R.id.week7_p_0_0, R.id.week7_n_0_0, R.id.week7_r_0_0),
                    WeekCardIds(R.id.week7_card_0_1, R.id.week7_p_0_1, R.id.week7_n_0_1, R.id.week7_r_0_1),
                    WeekCardIds(R.id.week7_card_0_2, R.id.week7_p_0_2, R.id.week7_n_0_2, R.id.week7_r_0_2),
                    WeekCardIds(R.id.week7_card_0_3, R.id.week7_p_0_3, R.id.week7_n_0_3, R.id.week7_r_0_3)
                ),
                R.id.week7_more_0
            ),
            WeekColIds(
                R.id.week7_col_1, R.id.week7_hd_1,
                listOf(
                    WeekCardIds(R.id.week7_card_1_0, R.id.week7_p_1_0, R.id.week7_n_1_0, R.id.week7_r_1_0),
                    WeekCardIds(R.id.week7_card_1_1, R.id.week7_p_1_1, R.id.week7_n_1_1, R.id.week7_r_1_1),
                    WeekCardIds(R.id.week7_card_1_2, R.id.week7_p_1_2, R.id.week7_n_1_2, R.id.week7_r_1_2),
                    WeekCardIds(R.id.week7_card_1_3, R.id.week7_p_1_3, R.id.week7_n_1_3, R.id.week7_r_1_3)
                ),
                R.id.week7_more_1
            ),
            WeekColIds(
                R.id.week7_col_2, R.id.week7_hd_2,
                listOf(
                    WeekCardIds(R.id.week7_card_2_0, R.id.week7_p_2_0, R.id.week7_n_2_0, R.id.week7_r_2_0),
                    WeekCardIds(R.id.week7_card_2_1, R.id.week7_p_2_1, R.id.week7_n_2_1, R.id.week7_r_2_1),
                    WeekCardIds(R.id.week7_card_2_2, R.id.week7_p_2_2, R.id.week7_n_2_2, R.id.week7_r_2_2),
                    WeekCardIds(R.id.week7_card_2_3, R.id.week7_p_2_3, R.id.week7_n_2_3, R.id.week7_r_2_3)
                ),
                R.id.week7_more_2
            ),
            WeekColIds(
                R.id.week7_col_3, R.id.week7_hd_3,
                listOf(
                    WeekCardIds(R.id.week7_card_3_0, R.id.week7_p_3_0, R.id.week7_n_3_0, R.id.week7_r_3_0),
                    WeekCardIds(R.id.week7_card_3_1, R.id.week7_p_3_1, R.id.week7_n_3_1, R.id.week7_r_3_1),
                    WeekCardIds(R.id.week7_card_3_2, R.id.week7_p_3_2, R.id.week7_n_3_2, R.id.week7_r_3_2),
                    WeekCardIds(R.id.week7_card_3_3, R.id.week7_p_3_3, R.id.week7_n_3_3, R.id.week7_r_3_3)
                ),
                R.id.week7_more_3
            ),
            WeekColIds(
                R.id.week7_col_4, R.id.week7_hd_4,
                listOf(
                    WeekCardIds(R.id.week7_card_4_0, R.id.week7_p_4_0, R.id.week7_n_4_0, R.id.week7_r_4_0),
                    WeekCardIds(R.id.week7_card_4_1, R.id.week7_p_4_1, R.id.week7_n_4_1, R.id.week7_r_4_1),
                    WeekCardIds(R.id.week7_card_4_2, R.id.week7_p_4_2, R.id.week7_n_4_2, R.id.week7_r_4_2),
                    WeekCardIds(R.id.week7_card_4_3, R.id.week7_p_4_3, R.id.week7_n_4_3, R.id.week7_r_4_3)
                ),
                R.id.week7_more_4
            ),
            WeekColIds(
                R.id.week7_col_5, R.id.week7_hd_5,
                listOf(
                    WeekCardIds(R.id.week7_card_5_0, R.id.week7_p_5_0, R.id.week7_n_5_0, R.id.week7_r_5_0),
                    WeekCardIds(R.id.week7_card_5_1, R.id.week7_p_5_1, R.id.week7_n_5_1, R.id.week7_r_5_1),
                    WeekCardIds(R.id.week7_card_5_2, R.id.week7_p_5_2, R.id.week7_n_5_2, R.id.week7_r_5_2),
                    WeekCardIds(R.id.week7_card_5_3, R.id.week7_p_5_3, R.id.week7_n_5_3, R.id.week7_r_5_3)
                ),
                R.id.week7_more_5
            ),
            WeekColIds(
                R.id.week7_col_6, R.id.week7_hd_6,
                listOf(
                    WeekCardIds(R.id.week7_card_6_0, R.id.week7_p_6_0, R.id.week7_n_6_0, R.id.week7_r_6_0),
                    WeekCardIds(R.id.week7_card_6_1, R.id.week7_p_6_1, R.id.week7_n_6_1, R.id.week7_r_6_1),
                    WeekCardIds(R.id.week7_card_6_2, R.id.week7_p_6_2, R.id.week7_n_6_2, R.id.week7_r_6_2),
                    WeekCardIds(R.id.week7_card_6_3, R.id.week7_p_6_3, R.id.week7_n_6_3, R.id.week7_r_6_3)
                ),
                R.id.week7_more_6
            )
        )

        private data class AlignedSlotIds(val wrap: Int, val card: Int, val period: Int, val name: Int, val room: Int)
        private data class AlignedWeekColIds(
            val col: Int,
            val header: Int,
            val slots: List<AlignedSlotIds>,
            val span01: AlignedSlotIds,
            val span23: AlignedSlotIds,
            val spanTail: Int
        )

        private val WEEK_ALIGNED_COLS = listOf(
            AlignedWeekColIds(
                R.id.weeka_col_0, R.id.weeka_hd_0,
                listOf(
                    AlignedSlotIds(R.id.weeka_slot_0_0, R.id.weeka_card_0_0, R.id.weeka_p_0_0, R.id.weeka_n_0_0, R.id.weeka_r_0_0),
                    AlignedSlotIds(R.id.weeka_slot_0_1, R.id.weeka_card_0_1, R.id.weeka_p_0_1, R.id.weeka_n_0_1, R.id.weeka_r_0_1),
                    AlignedSlotIds(R.id.weeka_slot_0_2, R.id.weeka_card_0_2, R.id.weeka_p_0_2, R.id.weeka_n_0_2, R.id.weeka_r_0_2),
                    AlignedSlotIds(R.id.weeka_slot_0_3, R.id.weeka_card_0_3, R.id.weeka_p_0_3, R.id.weeka_n_0_3, R.id.weeka_r_0_3),
                    AlignedSlotIds(R.id.weeka_slot_0_4, R.id.weeka_card_0_4, R.id.weeka_p_0_4, R.id.weeka_n_0_4, R.id.weeka_r_0_4)
                ),
                AlignedSlotIds(R.id.weeka_span01_0, R.id.weeka_span01_card_0, R.id.weeka_span01_p_0, R.id.weeka_span01_n_0, R.id.weeka_span01_r_0),
                AlignedSlotIds(R.id.weeka_span23_0, R.id.weeka_span23_card_0, R.id.weeka_span23_p_0, R.id.weeka_span23_n_0, R.id.weeka_span23_r_0),
                R.id.weeka_spantail_0
            ),
            AlignedWeekColIds(
                R.id.weeka_col_1, R.id.weeka_hd_1,
                listOf(
                    AlignedSlotIds(R.id.weeka_slot_1_0, R.id.weeka_card_1_0, R.id.weeka_p_1_0, R.id.weeka_n_1_0, R.id.weeka_r_1_0),
                    AlignedSlotIds(R.id.weeka_slot_1_1, R.id.weeka_card_1_1, R.id.weeka_p_1_1, R.id.weeka_n_1_1, R.id.weeka_r_1_1),
                    AlignedSlotIds(R.id.weeka_slot_1_2, R.id.weeka_card_1_2, R.id.weeka_p_1_2, R.id.weeka_n_1_2, R.id.weeka_r_1_2),
                    AlignedSlotIds(R.id.weeka_slot_1_3, R.id.weeka_card_1_3, R.id.weeka_p_1_3, R.id.weeka_n_1_3, R.id.weeka_r_1_3),
                    AlignedSlotIds(R.id.weeka_slot_1_4, R.id.weeka_card_1_4, R.id.weeka_p_1_4, R.id.weeka_n_1_4, R.id.weeka_r_1_4)
                ),
                AlignedSlotIds(R.id.weeka_span01_1, R.id.weeka_span01_card_1, R.id.weeka_span01_p_1, R.id.weeka_span01_n_1, R.id.weeka_span01_r_1),
                AlignedSlotIds(R.id.weeka_span23_1, R.id.weeka_span23_card_1, R.id.weeka_span23_p_1, R.id.weeka_span23_n_1, R.id.weeka_span23_r_1),
                R.id.weeka_spantail_1
            ),
            AlignedWeekColIds(
                R.id.weeka_col_2, R.id.weeka_hd_2,
                listOf(
                    AlignedSlotIds(R.id.weeka_slot_2_0, R.id.weeka_card_2_0, R.id.weeka_p_2_0, R.id.weeka_n_2_0, R.id.weeka_r_2_0),
                    AlignedSlotIds(R.id.weeka_slot_2_1, R.id.weeka_card_2_1, R.id.weeka_p_2_1, R.id.weeka_n_2_1, R.id.weeka_r_2_1),
                    AlignedSlotIds(R.id.weeka_slot_2_2, R.id.weeka_card_2_2, R.id.weeka_p_2_2, R.id.weeka_n_2_2, R.id.weeka_r_2_2),
                    AlignedSlotIds(R.id.weeka_slot_2_3, R.id.weeka_card_2_3, R.id.weeka_p_2_3, R.id.weeka_n_2_3, R.id.weeka_r_2_3),
                    AlignedSlotIds(R.id.weeka_slot_2_4, R.id.weeka_card_2_4, R.id.weeka_p_2_4, R.id.weeka_n_2_4, R.id.weeka_r_2_4)
                ),
                AlignedSlotIds(R.id.weeka_span01_2, R.id.weeka_span01_card_2, R.id.weeka_span01_p_2, R.id.weeka_span01_n_2, R.id.weeka_span01_r_2),
                AlignedSlotIds(R.id.weeka_span23_2, R.id.weeka_span23_card_2, R.id.weeka_span23_p_2, R.id.weeka_span23_n_2, R.id.weeka_span23_r_2),
                R.id.weeka_spantail_2
            ),
            AlignedWeekColIds(
                R.id.weeka_col_3, R.id.weeka_hd_3,
                listOf(
                    AlignedSlotIds(R.id.weeka_slot_3_0, R.id.weeka_card_3_0, R.id.weeka_p_3_0, R.id.weeka_n_3_0, R.id.weeka_r_3_0),
                    AlignedSlotIds(R.id.weeka_slot_3_1, R.id.weeka_card_3_1, R.id.weeka_p_3_1, R.id.weeka_n_3_1, R.id.weeka_r_3_1),
                    AlignedSlotIds(R.id.weeka_slot_3_2, R.id.weeka_card_3_2, R.id.weeka_p_3_2, R.id.weeka_n_3_2, R.id.weeka_r_3_2),
                    AlignedSlotIds(R.id.weeka_slot_3_3, R.id.weeka_card_3_3, R.id.weeka_p_3_3, R.id.weeka_n_3_3, R.id.weeka_r_3_3),
                    AlignedSlotIds(R.id.weeka_slot_3_4, R.id.weeka_card_3_4, R.id.weeka_p_3_4, R.id.weeka_n_3_4, R.id.weeka_r_3_4)
                ),
                AlignedSlotIds(R.id.weeka_span01_3, R.id.weeka_span01_card_3, R.id.weeka_span01_p_3, R.id.weeka_span01_n_3, R.id.weeka_span01_r_3),
                AlignedSlotIds(R.id.weeka_span23_3, R.id.weeka_span23_card_3, R.id.weeka_span23_p_3, R.id.weeka_span23_n_3, R.id.weeka_span23_r_3),
                R.id.weeka_spantail_3
            ),
            AlignedWeekColIds(
                R.id.weeka_col_4, R.id.weeka_hd_4,
                listOf(
                    AlignedSlotIds(R.id.weeka_slot_4_0, R.id.weeka_card_4_0, R.id.weeka_p_4_0, R.id.weeka_n_4_0, R.id.weeka_r_4_0),
                    AlignedSlotIds(R.id.weeka_slot_4_1, R.id.weeka_card_4_1, R.id.weeka_p_4_1, R.id.weeka_n_4_1, R.id.weeka_r_4_1),
                    AlignedSlotIds(R.id.weeka_slot_4_2, R.id.weeka_card_4_2, R.id.weeka_p_4_2, R.id.weeka_n_4_2, R.id.weeka_r_4_2),
                    AlignedSlotIds(R.id.weeka_slot_4_3, R.id.weeka_card_4_3, R.id.weeka_p_4_3, R.id.weeka_n_4_3, R.id.weeka_r_4_3),
                    AlignedSlotIds(R.id.weeka_slot_4_4, R.id.weeka_card_4_4, R.id.weeka_p_4_4, R.id.weeka_n_4_4, R.id.weeka_r_4_4)
                ),
                AlignedSlotIds(R.id.weeka_span01_4, R.id.weeka_span01_card_4, R.id.weeka_span01_p_4, R.id.weeka_span01_n_4, R.id.weeka_span01_r_4),
                AlignedSlotIds(R.id.weeka_span23_4, R.id.weeka_span23_card_4, R.id.weeka_span23_p_4, R.id.weeka_span23_n_4, R.id.weeka_span23_r_4),
                R.id.weeka_spantail_4
            )
        )

        private val WEEK7_ALIGNED_COLS = listOf(
            AlignedWeekColIds(
                R.id.week7a_col_0, R.id.week7a_hd_0,
                listOf(
                    AlignedSlotIds(R.id.week7a_slot_0_0, R.id.week7a_card_0_0, R.id.week7a_p_0_0, R.id.week7a_n_0_0, R.id.week7a_r_0_0),
                    AlignedSlotIds(R.id.week7a_slot_0_1, R.id.week7a_card_0_1, R.id.week7a_p_0_1, R.id.week7a_n_0_1, R.id.week7a_r_0_1),
                    AlignedSlotIds(R.id.week7a_slot_0_2, R.id.week7a_card_0_2, R.id.week7a_p_0_2, R.id.week7a_n_0_2, R.id.week7a_r_0_2),
                    AlignedSlotIds(R.id.week7a_slot_0_3, R.id.week7a_card_0_3, R.id.week7a_p_0_3, R.id.week7a_n_0_3, R.id.week7a_r_0_3),
                    AlignedSlotIds(R.id.week7a_slot_0_4, R.id.week7a_card_0_4, R.id.week7a_p_0_4, R.id.week7a_n_0_4, R.id.week7a_r_0_4)
                ),
                AlignedSlotIds(R.id.week7a_span01_0, R.id.week7a_span01_card_0, R.id.week7a_span01_p_0, R.id.week7a_span01_n_0, R.id.week7a_span01_r_0),
                AlignedSlotIds(R.id.week7a_span23_0, R.id.week7a_span23_card_0, R.id.week7a_span23_p_0, R.id.week7a_span23_n_0, R.id.week7a_span23_r_0),
                R.id.week7a_spantail_0
            ),
            AlignedWeekColIds(
                R.id.week7a_col_1, R.id.week7a_hd_1,
                listOf(
                    AlignedSlotIds(R.id.week7a_slot_1_0, R.id.week7a_card_1_0, R.id.week7a_p_1_0, R.id.week7a_n_1_0, R.id.week7a_r_1_0),
                    AlignedSlotIds(R.id.week7a_slot_1_1, R.id.week7a_card_1_1, R.id.week7a_p_1_1, R.id.week7a_n_1_1, R.id.week7a_r_1_1),
                    AlignedSlotIds(R.id.week7a_slot_1_2, R.id.week7a_card_1_2, R.id.week7a_p_1_2, R.id.week7a_n_1_2, R.id.week7a_r_1_2),
                    AlignedSlotIds(R.id.week7a_slot_1_3, R.id.week7a_card_1_3, R.id.week7a_p_1_3, R.id.week7a_n_1_3, R.id.week7a_r_1_3),
                    AlignedSlotIds(R.id.week7a_slot_1_4, R.id.week7a_card_1_4, R.id.week7a_p_1_4, R.id.week7a_n_1_4, R.id.week7a_r_1_4)
                ),
                AlignedSlotIds(R.id.week7a_span01_1, R.id.week7a_span01_card_1, R.id.week7a_span01_p_1, R.id.week7a_span01_n_1, R.id.week7a_span01_r_1),
                AlignedSlotIds(R.id.week7a_span23_1, R.id.week7a_span23_card_1, R.id.week7a_span23_p_1, R.id.week7a_span23_n_1, R.id.week7a_span23_r_1),
                R.id.week7a_spantail_1
            ),
            AlignedWeekColIds(
                R.id.week7a_col_2, R.id.week7a_hd_2,
                listOf(
                    AlignedSlotIds(R.id.week7a_slot_2_0, R.id.week7a_card_2_0, R.id.week7a_p_2_0, R.id.week7a_n_2_0, R.id.week7a_r_2_0),
                    AlignedSlotIds(R.id.week7a_slot_2_1, R.id.week7a_card_2_1, R.id.week7a_p_2_1, R.id.week7a_n_2_1, R.id.week7a_r_2_1),
                    AlignedSlotIds(R.id.week7a_slot_2_2, R.id.week7a_card_2_2, R.id.week7a_p_2_2, R.id.week7a_n_2_2, R.id.week7a_r_2_2),
                    AlignedSlotIds(R.id.week7a_slot_2_3, R.id.week7a_card_2_3, R.id.week7a_p_2_3, R.id.week7a_n_2_3, R.id.week7a_r_2_3),
                    AlignedSlotIds(R.id.week7a_slot_2_4, R.id.week7a_card_2_4, R.id.week7a_p_2_4, R.id.week7a_n_2_4, R.id.week7a_r_2_4)
                ),
                AlignedSlotIds(R.id.week7a_span01_2, R.id.week7a_span01_card_2, R.id.week7a_span01_p_2, R.id.week7a_span01_n_2, R.id.week7a_span01_r_2),
                AlignedSlotIds(R.id.week7a_span23_2, R.id.week7a_span23_card_2, R.id.week7a_span23_p_2, R.id.week7a_span23_n_2, R.id.week7a_span23_r_2),
                R.id.week7a_spantail_2
            ),
            AlignedWeekColIds(
                R.id.week7a_col_3, R.id.week7a_hd_3,
                listOf(
                    AlignedSlotIds(R.id.week7a_slot_3_0, R.id.week7a_card_3_0, R.id.week7a_p_3_0, R.id.week7a_n_3_0, R.id.week7a_r_3_0),
                    AlignedSlotIds(R.id.week7a_slot_3_1, R.id.week7a_card_3_1, R.id.week7a_p_3_1, R.id.week7a_n_3_1, R.id.week7a_r_3_1),
                    AlignedSlotIds(R.id.week7a_slot_3_2, R.id.week7a_card_3_2, R.id.week7a_p_3_2, R.id.week7a_n_3_2, R.id.week7a_r_3_2),
                    AlignedSlotIds(R.id.week7a_slot_3_3, R.id.week7a_card_3_3, R.id.week7a_p_3_3, R.id.week7a_n_3_3, R.id.week7a_r_3_3),
                    AlignedSlotIds(R.id.week7a_slot_3_4, R.id.week7a_card_3_4, R.id.week7a_p_3_4, R.id.week7a_n_3_4, R.id.week7a_r_3_4)
                ),
                AlignedSlotIds(R.id.week7a_span01_3, R.id.week7a_span01_card_3, R.id.week7a_span01_p_3, R.id.week7a_span01_n_3, R.id.week7a_span01_r_3),
                AlignedSlotIds(R.id.week7a_span23_3, R.id.week7a_span23_card_3, R.id.week7a_span23_p_3, R.id.week7a_span23_n_3, R.id.week7a_span23_r_3),
                R.id.week7a_spantail_3
            ),
            AlignedWeekColIds(
                R.id.week7a_col_4, R.id.week7a_hd_4,
                listOf(
                    AlignedSlotIds(R.id.week7a_slot_4_0, R.id.week7a_card_4_0, R.id.week7a_p_4_0, R.id.week7a_n_4_0, R.id.week7a_r_4_0),
                    AlignedSlotIds(R.id.week7a_slot_4_1, R.id.week7a_card_4_1, R.id.week7a_p_4_1, R.id.week7a_n_4_1, R.id.week7a_r_4_1),
                    AlignedSlotIds(R.id.week7a_slot_4_2, R.id.week7a_card_4_2, R.id.week7a_p_4_2, R.id.week7a_n_4_2, R.id.week7a_r_4_2),
                    AlignedSlotIds(R.id.week7a_slot_4_3, R.id.week7a_card_4_3, R.id.week7a_p_4_3, R.id.week7a_n_4_3, R.id.week7a_r_4_3),
                    AlignedSlotIds(R.id.week7a_slot_4_4, R.id.week7a_card_4_4, R.id.week7a_p_4_4, R.id.week7a_n_4_4, R.id.week7a_r_4_4)
                ),
                AlignedSlotIds(R.id.week7a_span01_4, R.id.week7a_span01_card_4, R.id.week7a_span01_p_4, R.id.week7a_span01_n_4, R.id.week7a_span01_r_4),
                AlignedSlotIds(R.id.week7a_span23_4, R.id.week7a_span23_card_4, R.id.week7a_span23_p_4, R.id.week7a_span23_n_4, R.id.week7a_span23_r_4),
                R.id.week7a_spantail_4
            ),
            AlignedWeekColIds(
                R.id.week7a_col_5, R.id.week7a_hd_5,
                listOf(
                    AlignedSlotIds(R.id.week7a_slot_5_0, R.id.week7a_card_5_0, R.id.week7a_p_5_0, R.id.week7a_n_5_0, R.id.week7a_r_5_0),
                    AlignedSlotIds(R.id.week7a_slot_5_1, R.id.week7a_card_5_1, R.id.week7a_p_5_1, R.id.week7a_n_5_1, R.id.week7a_r_5_1),
                    AlignedSlotIds(R.id.week7a_slot_5_2, R.id.week7a_card_5_2, R.id.week7a_p_5_2, R.id.week7a_n_5_2, R.id.week7a_r_5_2),
                    AlignedSlotIds(R.id.week7a_slot_5_3, R.id.week7a_card_5_3, R.id.week7a_p_5_3, R.id.week7a_n_5_3, R.id.week7a_r_5_3),
                    AlignedSlotIds(R.id.week7a_slot_5_4, R.id.week7a_card_5_4, R.id.week7a_p_5_4, R.id.week7a_n_5_4, R.id.week7a_r_5_4)
                ),
                AlignedSlotIds(R.id.week7a_span01_5, R.id.week7a_span01_card_5, R.id.week7a_span01_p_5, R.id.week7a_span01_n_5, R.id.week7a_span01_r_5),
                AlignedSlotIds(R.id.week7a_span23_5, R.id.week7a_span23_card_5, R.id.week7a_span23_p_5, R.id.week7a_span23_n_5, R.id.week7a_span23_r_5),
                R.id.week7a_spantail_5
            ),
            AlignedWeekColIds(
                R.id.week7a_col_6, R.id.week7a_hd_6,
                listOf(
                    AlignedSlotIds(R.id.week7a_slot_6_0, R.id.week7a_card_6_0, R.id.week7a_p_6_0, R.id.week7a_n_6_0, R.id.week7a_r_6_0),
                    AlignedSlotIds(R.id.week7a_slot_6_1, R.id.week7a_card_6_1, R.id.week7a_p_6_1, R.id.week7a_n_6_1, R.id.week7a_r_6_1),
                    AlignedSlotIds(R.id.week7a_slot_6_2, R.id.week7a_card_6_2, R.id.week7a_p_6_2, R.id.week7a_n_6_2, R.id.week7a_r_6_2),
                    AlignedSlotIds(R.id.week7a_slot_6_3, R.id.week7a_card_6_3, R.id.week7a_p_6_3, R.id.week7a_n_6_3, R.id.week7a_r_6_3),
                    AlignedSlotIds(R.id.week7a_slot_6_4, R.id.week7a_card_6_4, R.id.week7a_p_6_4, R.id.week7a_n_6_4, R.id.week7a_r_6_4)
                ),
                AlignedSlotIds(R.id.week7a_span01_6, R.id.week7a_span01_card_6, R.id.week7a_span01_p_6, R.id.week7a_span01_n_6, R.id.week7a_span01_r_6),
                AlignedSlotIds(R.id.week7a_span23_6, R.id.week7a_span23_card_6, R.id.week7a_span23_p_6, R.id.week7a_span23_n_6, R.id.week7a_span23_r_6),
                R.id.week7a_spantail_6
            )
        )

        fun hasAnyWidgets(context: Context): Boolean {
            val mgr = AppWidgetManager.getInstance(context) ?: return false
            return CampusWidgetKind.entries.any { kind ->
                mgr.getAppWidgetIds(ComponentName(context, kind.receiverClass)).isNotEmpty()
            }
        }

        /** 列出当前桌面上所有已添加的小组件实例（供装扮工坊逐个编辑）。 */
        fun getPlacedWidgets(context: Context): List<PlacedWidgetInfo> {
            val mgr = AppWidgetManager.getInstance(context) ?: return emptyList()
            val out = ArrayList<PlacedWidgetInfo>()
            CampusWidgetKind.entries.forEach { kind ->
                val ids = mgr.getAppWidgetIds(ComponentName(context, kind.receiverClass))
                ids.forEach { id -> out.add(PlacedWidgetInfo(id, kind)) }
            }
            return out
        }

        /** 根据 `appWidgetId` 反查组件类型，供长按配置页展示对应预览。 */
        fun kindOf(context: Context, widgetId: Int): CampusWidgetKind {
            val mgr = AppWidgetManager.getInstance(context) ?: return CampusWidgetKind.NEXT_CLASS
            val provider = runCatching { mgr.getAppWidgetInfo(widgetId)?.provider }.getOrNull()
            if (provider != null) {
                CampusWidgetKind.entries.firstOrNull {
                    it.receiverClass.name == provider.className
                }?.let { return it }
            }
            CampusWidgetKind.entries.forEach { kind ->
                val ids = mgr.getAppWidgetIds(ComponentName(context, kind.receiverClass))
                if (widgetId in ids) return kind
            }
            return CampusWidgetKind.NEXT_CLASS
        }

        /**
         * 请求系统启动器把指定类型的小组件固定到桌面（API 26+）。
         *
         * 传入真实 [PendingIntent] 回调与预览 [Bundle]，兼容 Android 11~15 启动器要求；
         * 注意部分国产 ROM（MIUI / HyperOS / ColorOS / HarmonyOS）可能要求开启「桌面快捷方式」权限，
         * 界面层会配合展示一键跳转权限页与手动添加指引。
         */
        fun requestPin(context: Context, kind: CampusWidgetKind): PinWidgetStatus {
            val mgr = AppWidgetManager.getInstance(context) ?: return PinWidgetStatus.UNSUPPORTED
            if (!mgr.isRequestPinAppWidgetSupported) return PinWidgetStatus.UNSUPPORTED
            val provider = ComponentName(context, kind.receiverClass)
            val callbackIntent = Intent(context, kind.receiverClass)
                .setAction(WidgetScheduler.ACTION_WIDGET_PINNED)
            val callbackFlags = PendingIntent.FLAG_UPDATE_CURRENT or
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
            val successCallback = PendingIntent.getBroadcast(
                context,
                7500 + kind.ordinal,
                callbackIntent,
                callbackFlags
            )
            val extras = Bundle().apply {
                // 仅传入纯轻量加载布局作为固定确认框预览，避免 Binder 过大导致启动器拒绝弹窗
                putParcelable(
                    AppWidgetManager.EXTRA_APPWIDGET_PREVIEW,
                    RemoteViews(context.packageName, R.layout.widget_loading)
                )
            }
            return runCatching {
                val accepted = mgr.requestPinAppWidget(provider, extras, successCallback)
                if (accepted) PinWidgetStatus.REQUESTED else PinWidgetStatus.UNSUPPORTED
            }.getOrDefault(PinWidgetStatus.FAILED)
        }

        /** 渲染全套校园桌面小组件，并重排下一次边界闹钟。 */
        fun refresh(context: Context) {
            val mgr = AppWidgetManager.getInstance(context) ?: return
            val nextIds = mgr.getAppWidgetIds(ComponentName(context, NextClassWidgetReceiver::class.java))
            val compactIds = mgr.getAppWidgetIds(ComponentName(context, CompactNextWidgetReceiver::class.java))
            val todayIds = mgr.getAppWidgetIds(ComponentName(context, TodayScheduleWidgetReceiver::class.java))
            val verticalIds = mgr.getAppWidgetIds(ComponentName(context, TodayVerticalWidgetReceiver::class.java))
            val todayTomorrowIds = mgr.getAppWidgetIds(ComponentName(context, TodayTomorrowWidgetReceiver::class.java))
            val weekIds = mgr.getAppWidgetIds(ComponentName(context, WeekScheduleWidgetReceiver::class.java))
            val week7Ids = mgr.getAppWidgetIds(ComponentName(context, Week7ScheduleWidgetReceiver::class.java))
            val passCodeIds = mgr.getAppWidgetIds(ComponentName(context, PassCodeWidgetReceiver::class.java))

            if (nextIds.isEmpty() && compactIds.isEmpty() && todayIds.isEmpty() &&
                verticalIds.isEmpty() && todayTomorrowIds.isEmpty() && weekIds.isEmpty() &&
                week7Ids.isEmpty() && passCodeIds.isEmpty()
            ) {
                WidgetScheduler.cancel(context)
                return
            }

            val loaded = loadState(context)
            nextIds.forEach { id ->
                renderNextClass(context, mgr, id, loaded.snapshot, loaded.styles.resolve(id))
            }
            compactIds.forEach { id ->
                renderCompactNext(context, mgr, id, loaded.snapshot, loaded.styles.resolve(id))
            }
            todayIds.forEach { id ->
                renderTodaySchedule(context, mgr, id, loaded.snapshot, loaded.styles.resolve(id))
            }
            verticalIds.forEach { id ->
                renderTodayVertical(context, mgr, id, loaded.snapshot, loaded.styles.resolve(id))
            }
            todayTomorrowIds.forEach { id ->
                renderTodayTomorrow(context, mgr, id, loaded.snapshot, loaded.styles.resolve(id))
            }
            weekIds.forEach { id ->
                renderWeekSchedule(context, mgr, id, loaded.snapshot, loaded.styles.resolve(id))
            }
            week7Ids.forEach { id ->
                renderWeek7Schedule(context, mgr, id, loaded.snapshot, loaded.styles.resolve(id))
            }
            passCodeIds.forEach { id ->
                renderPassCode(context, mgr, id, loaded.snapshot, loaded.styles.resolve(id))
            }

            WidgetScheduler.scheduleNextBoundary(context)
        }

        /** 立即刷新单个小组件实例（供长按配置页保存后立刻生效）。 */
        fun refreshSingle(context: Context, widgetId: Int) {
            val mgr = AppWidgetManager.getInstance(context) ?: return
            val loaded = loadState(context)
            val style = loaded.styles.resolve(widgetId)
            when (kindOf(context, widgetId)) {
                CampusWidgetKind.NEXT_CLASS -> renderNextClass(context, mgr, widgetId, loaded.snapshot, style)
                CampusWidgetKind.COMPACT_NEXT -> renderCompactNext(context, mgr, widgetId, loaded.snapshot, style)
                CampusWidgetKind.TODAY_SCHEDULE -> renderTodaySchedule(context, mgr, widgetId, loaded.snapshot, style)
                CampusWidgetKind.TODAY_VERTICAL -> renderTodayVertical(context, mgr, widgetId, loaded.snapshot, style)
                CampusWidgetKind.TODAY_TOMORROW -> renderTodayTomorrow(context, mgr, widgetId, loaded.snapshot, style)
                CampusWidgetKind.WEEK_SCHEDULE -> renderWeekSchedule(context, mgr, widgetId, loaded.snapshot, style)
                CampusWidgetKind.WEEK7_SCHEDULE -> renderWeek7Schedule(context, mgr, widgetId, loaded.snapshot, style)
                CampusWidgetKind.PASS_CODE -> renderPassCode(context, mgr, widgetId, loaded.snapshot, style)
            }
            WidgetScheduler.scheduleNextBoundary(context)
        }

        fun refreshAsync(context: Context) {
            val app = context.applicationContext
            CoroutineScope(Dispatchers.Default + SupervisorJob()).launch {
                runCatching { refresh(app) }.onFailure { Log.w(TAG, "刷新小组件失败", it) }
            }
        }

        internal fun render(context: Context, mgr: AppWidgetManager, widgetId: Int) {
            val loaded = loadState(context)
            renderNextClass(context, mgr, widgetId, loaded.snapshot, loaded.styles.resolve(widgetId))
        }

        private fun loadState(context: Context): LoadedWidgetState {
            val repo = AppRepository.get(context)
            return runBlocking {
                val courses = repo.courses.first()
                val settings = repo.settings.first()
                val term = repo.selectedTerm.first()
                val periodTimes = repo.scheduleTiming.first().toPairs()
                val adjustments = repo.scheduleAdjustments.first()
                val styles = repo.widgetStyleStore.first()
                val snapshot = CampusWidgetSnapshot.build(
                    courses = courses,
                    settings = settings,
                    termLabel = term.label,
                    periodTimes = periodTimes,
                    adjustments = adjustments
                )
                LoadedWidgetState(snapshot, styles)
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
            snapshot: CampusWidgetSnapshot,
            style: WidgetStyleConfig
        ) = renderWithFallback(context, mgr, widgetId, snapshot, openToday = false) {
            buildNextClassViews(context, mgr, widgetId, snapshot, style)
        }

        private fun renderCompactNext(
            context: Context,
            mgr: AppWidgetManager,
            widgetId: Int,
            snapshot: CampusWidgetSnapshot,
            style: WidgetStyleConfig
        ) = renderWithFallback(context, mgr, widgetId, snapshot, openToday = false) {
            buildCompactNextViews(context, mgr, widgetId, snapshot, style)
        }

        private fun renderTodaySchedule(
            context: Context,
            mgr: AppWidgetManager,
            widgetId: Int,
            snapshot: CampusWidgetSnapshot,
            style: WidgetStyleConfig
        ) = renderWithFallback(context, mgr, widgetId, snapshot, openToday = true) {
            buildTodayScheduleViews(context, mgr, widgetId, snapshot, style)
        }

        private fun renderTodayVertical(
            context: Context,
            mgr: AppWidgetManager,
            widgetId: Int,
            snapshot: CampusWidgetSnapshot,
            style: WidgetStyleConfig
        ) = renderWithFallback(context, mgr, widgetId, snapshot, openToday = true) {
            buildTodayVerticalViews(context, mgr, widgetId, snapshot, style)
        }

        private fun renderWeekSchedule(
            context: Context,
            mgr: AppWidgetManager,
            widgetId: Int,
            snapshot: CampusWidgetSnapshot,
            style: WidgetStyleConfig
        ) = renderWithFallback(context, mgr, widgetId, snapshot, openToday = false) {
            buildWeekScheduleViews(context, mgr, widgetId, snapshot, style)
        }

        private fun renderTodayTomorrow(
            context: Context,
            mgr: AppWidgetManager,
            widgetId: Int,
            snapshot: CampusWidgetSnapshot,
            style: WidgetStyleConfig
        ) = renderWithFallback(context, mgr, widgetId, snapshot, openToday = true) {
            buildTodayTomorrowViews(context, mgr, widgetId, snapshot, style)
        }

        private fun renderWeek7Schedule(
            context: Context,
            mgr: AppWidgetManager,
            widgetId: Int,
            snapshot: CampusWidgetSnapshot,
            style: WidgetStyleConfig
        ) = renderWithFallback(context, mgr, widgetId, snapshot, openToday = false) {
            buildWeek7ScheduleViews(context, mgr, widgetId, snapshot, style)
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

        private fun applyGlassBackdrop(
            context: Context,
            mgr: AppWidgetManager,
            widgetId: Int,
            kind: CampusWidgetKind,
            style: WidgetStyleConfig,
            views: RemoteViews,
            bgImageId: Int,
            maxPixelBudget: Double? = null
        ): ResolvedWidgetPalette {
            val (wDp, hDp) = WidgetGlassRenderer.resolveWidgetSizeDp(
                mgr, widgetId, kind.defaultWidthDp, kind.defaultHeightDp
            )
            val rendered = if (maxPixelBudget != null) {
                WidgetGlassRenderer.renderBackdrop(context, style, wDp, hDp, maxPixelBudget = maxPixelBudget)
            } else {
                WidgetGlassRenderer.renderBackdrop(context, style, wDp, hDp)
            }
            views.setImageViewBitmap(bgImageId, rendered.bitmap)
            return rendered.palette
        }

        private fun applyPillStyle(
            views: RemoteViews,
            pillId: Int,
            palette: ResolvedWidgetPalette,
            style: WidgetStyleConfig
        ) {
            views.setTextColor(pillId, palette.accentText)
            if (style.itemSurfaceOpacity < 0.04f) {
                views.setInt(pillId, "setBackgroundResource", 0)
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                views.setInt(pillId, "setBackgroundResource", R.drawable.widget_pill_mask)
                views.setColorStateList(
                    pillId,
                    "setBackgroundTintList",
                    ColorStateList.valueOf(palette.pillBgArgb)
                )
            } else {
                views.setInt(
                    pillId,
                    "setBackgroundResource",
                    if (palette.isDarkSurface) R.drawable.widget_pill_dark else R.drawable.widget_pill
                )
            }
        }

        private fun applyItemRowStyle(
            views: RemoteViews,
            rowId: Int,
            isOngoing: Boolean,
            palette: ResolvedWidgetPalette,
            style: WidgetStyleConfig
        ) {
            if (!isOngoing && style.itemSurfaceOpacity < 0.04f) {
                views.setInt(rowId, "setBackgroundResource", 0)
                return
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                views.setInt(rowId, "setBackgroundResource", R.drawable.widget_item_mask)
                views.setColorStateList(
                    rowId,
                    "setBackgroundTintList",
                    ColorStateList.valueOf(if (isOngoing) palette.itemActiveBgArgb else palette.itemBgArgb)
                )
            } else {
                val res = when {
                    isOngoing && palette.isDarkSurface -> R.drawable.widget_item_active_dark
                    isOngoing -> R.drawable.widget_item_active_bg
                    palette.isDarkSurface -> R.drawable.widget_item_bg_dark
                    else -> R.drawable.widget_item_bg
                }
                views.setInt(rowId, "setBackgroundResource", res)
            }
        }

        private fun applyTodayColStyle(
            views: RemoteViews,
            colId: Int,
            isToday: Boolean,
            palette: ResolvedWidgetPalette
        ) {
            if (!isToday) {
                views.setInt(colId, "setBackgroundResource", 0)
                return
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                views.setInt(colId, "setBackgroundResource", R.drawable.widget_col_today_mask)
                views.setColorStateList(
                    colId,
                    "setBackgroundTintList",
                    ColorStateList.valueOf(palette.todayColBgArgb)
                )
            } else {
                views.setInt(
                    colId,
                    "setBackgroundResource",
                    if (palette.isDarkSurface) R.drawable.widget_col_today_dark else R.drawable.widget_col_today_bg
                )
            }
        }

        private fun bindRefreshButton(
            context: Context,
            views: RemoteViews,
            refreshId: Int,
            style: WidgetStyleConfig,
            palette: ResolvedWidgetPalette
        ) {
            if (style.showRefreshButton) {
                views.setViewVisibility(refreshId, View.VISIBLE)
                views.setInt(refreshId, "setColorFilter", palette.secondaryText)
                views.setOnClickPendingIntent(refreshId, manualRefreshIntent(context))
            } else {
                views.setViewVisibility(refreshId, View.GONE)
            }
        }

        private fun setScaledTextSize(views: RemoteViews, id: Int, baseSp: Float, scale: Float) {
            views.setTextViewTextSize(id, TypedValue.COMPLEX_UNIT_SP, baseSp * scale)
        }

        private fun buildNextClassViews(
            context: Context,
            mgr: AppWidgetManager,
            widgetId: Int,
            snapshot: CampusWidgetSnapshot,
            style: WidgetStyleConfig
        ): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget_next_class)
            val palette = applyGlassBackdrop(
                context, mgr, widgetId, CampusWidgetKind.NEXT_CLASS, style, views, R.id.widget_bg_image
            )
            views.setOnClickPendingIntent(R.id.widget_root, launchIntent(context, openToday = false))
            bindRefreshButton(context, views, R.id.widget_refresh, style, palette)
            bindNextClassContent(
                context = context,
                views = views,
                snapshot = snapshot,
                style = style,
                palette = palette,
                compact = false,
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

        private fun buildCompactNextViews(
            context: Context,
            mgr: AppWidgetManager,
            widgetId: Int,
            snapshot: CampusWidgetSnapshot,
            style: WidgetStyleConfig
        ): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget_compact_next)
            val palette = applyGlassBackdrop(
                context, mgr, widgetId, CampusWidgetKind.COMPACT_NEXT, style, views, R.id.compact_bg_image
            )
            views.setOnClickPendingIntent(R.id.compact_root, launchIntent(context, openToday = false))
            bindRefreshButton(context, views, R.id.compact_refresh, style, palette)
            bindNextClassContent(
                context = context,
                views = views,
                snapshot = snapshot,
                style = style,
                palette = palette,
                compact = true,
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
            style: WidgetStyleConfig,
            palette: ResolvedWidgetPalette,
            compact: Boolean,
            pillId: Int,
            countdownId: Int,
            courseId: Int,
            whenId: Int,
            placeId: Int,
            emptyTitleId: Int,
            emptyHintId: Int
        ) {
            val scale = style.textScale
            applyPillStyle(views, pillId, palette, style)
            views.setTextColor(countdownId, palette.countdownText)
            views.setTextColor(courseId, palette.primaryText)
            views.setTextColor(whenId, palette.secondaryText)
            views.setTextColor(placeId, palette.accentText)
            views.setTextColor(emptyTitleId, palette.primaryText)
            views.setTextColor(emptyHintId, palette.secondaryText)

            setScaledTextSize(views, pillId, if (compact) 10f else 10.5f, scale)
            setScaledTextSize(views, countdownId, if (compact) 10f else 10.5f, scale)
            setScaledTextSize(views, courseId, if (compact) 14f else 15f, scale)
            setScaledTextSize(views, whenId, if (compact) 10.5f else 10.5f, scale)
            setScaledTextSize(views, placeId, if (compact) 10.5f else 10.5f, scale)
            setScaledTextSize(views, emptyTitleId, if (compact) 14f else 14.5f, scale)
            setScaledTextSize(views, emptyHintId, if (compact) 10.5f else 10.5f, scale)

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
            if (info.ongoing) {
                views.setTextColor(pillId, palette.ongoingText)
            }
            views.setTextViewText(courseId, info.courseName)
            views.setTextViewText(whenId, info.periodText)

            if (style.showLocation && info.location.isNotBlank()) {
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

        private fun buildTodayScheduleViews(
            context: Context,
            mgr: AppWidgetManager,
            widgetId: Int,
            snapshot: CampusWidgetSnapshot,
            style: WidgetStyleConfig
        ): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget_today_schedule)
            val palette = applyGlassBackdrop(
                context, mgr, widgetId, CampusWidgetKind.TODAY_SCHEDULE, style, views, R.id.today_bg_image
            )
            views.setOnClickPendingIntent(R.id.today_root, launchIntent(context, openToday = true))
            bindRefreshButton(context, views, R.id.today_refresh, style, palette)

            val scale = style.textScale
            views.setTextColor(R.id.today_title, palette.primaryText)
            setScaledTextSize(views, R.id.today_title, 13f, scale)
            applyPillStyle(views, R.id.today_badge, palette, style)
            setScaledTextSize(views, R.id.today_badge, 10.5f, scale)
            views.setTextColor(R.id.today_more, palette.countdownText)
            setScaledTextSize(views, R.id.today_more, 10f, scale)
            views.setTextColor(R.id.today_empty_title, palette.primaryText)
            setScaledTextSize(views, R.id.today_empty_title, 15f, scale)
            views.setTextColor(R.id.today_empty_hint, palette.secondaryText)
            setScaledTextSize(views, R.id.today_empty_hint, 11f, scale)

            views.setTextViewText(R.id.today_title, "今日课表 · ${snapshot.dateLabel}")
            val weekPart = if (snapshot.currentWeek > 0) "第${snapshot.currentWeek}周" else "未开课"
            val visibleList = if (style.hideFinishedToday) {
                snapshot.todayCourses.filter { it.status != WidgetCourseStatus.FINISHED }
            } else {
                snapshot.todayCourses
            }
            views.setTextViewText(R.id.today_badge, "$weekPart · ${visibleList.size}节")

            if (visibleList.isEmpty()) {
                TODAY_ROWS.forEach { views.setViewVisibility(it.root, View.GONE) }
                views.setViewVisibility(R.id.today_more, View.GONE)
                views.setViewVisibility(R.id.today_empty_title, View.VISIBLE)
                views.setViewVisibility(R.id.today_empty_hint, View.VISIBLE)
                if (!snapshot.hasScheduleData) {
                    views.setTextViewText(R.id.today_empty_title, context.getString(R.string.widget_empty_no_data))
                    views.setTextViewText(R.id.today_empty_hint, context.getString(R.string.widget_empty_no_data_hint))
                } else {
                    val allDone = snapshot.todayCourses.isNotEmpty()
                    views.setTextViewText(
                        R.id.today_empty_title,
                        if (allDone) "今日课程已全部结束" else "今日无课 · 放松一下"
                    )
                    val tomorrowHint = snapshot.tomorrowFirst?.let {
                        "明日首节：${it.courseName} ${it.startTime}" +
                            if (style.showLocation && it.location.isNotBlank()) " @${it.location}" else ""
                    } ?: "点这里查看完整课表"
                    views.setTextViewText(R.id.today_empty_hint, tomorrowHint)
                }
                return views
            }

            views.setViewVisibility(R.id.today_empty_title, View.GONE)
            views.setViewVisibility(R.id.today_empty_hint, View.GONE)

            TODAY_ROWS.forEachIndexed { idx, row ->
                val item = visibleList.getOrNull(idx)
                if (item == null) {
                    views.setViewVisibility(row.root, View.GONE)
                } else {
                    views.setViewVisibility(row.root, View.VISIBLE)
                    val isOngoing = item.status == WidgetCourseStatus.ONGOING
                    val isFinished = item.status == WidgetCourseStatus.FINISHED
                    applyItemRowStyle(views, row.root, isOngoing, palette, style)
                    val timePrefix = if (isOngoing) "上课中 · " else ""
                    views.setTextViewText(row.time, "$timePrefix${item.startTime}")
                    views.setTextColor(
                        row.time,
                        when {
                            isOngoing -> palette.ongoingText
                            isFinished -> palette.mutedText
                            else -> palette.accentText
                        }
                    )
                    setScaledTextSize(views, row.time, 10.5f, scale)

                    views.setTextViewText(row.name, item.courseName)
                    views.setTextColor(row.name, if (isFinished) palette.mutedText else palette.primaryText)
                    setScaledTextSize(views, row.name, 11.5f, scale)

                    if (style.showLocation && item.location.isNotBlank()) {
                        views.setViewVisibility(row.place, View.VISIBLE)
                        views.setTextViewText(row.place, "@${item.location}")
                        views.setTextColor(row.place, palette.secondaryText)
                        setScaledTextSize(views, row.place, 10.5f, scale)
                    } else {
                        views.setViewVisibility(row.place, View.GONE)
                    }
                }
            }

            val extra = visibleList.size - TODAY_ROWS.size
            if (extra > 0) {
                views.setViewVisibility(R.id.today_more, View.VISIBLE)
                views.setTextViewText(R.id.today_more, "还有 $extra 节课 · 点此查看完整今日课表")
            } else {
                views.setViewVisibility(R.id.today_more, View.GONE)
            }
            return views
        }

        private fun buildTodayVerticalViews(
            context: Context,
            mgr: AppWidgetManager,
            widgetId: Int,
            snapshot: CampusWidgetSnapshot,
            style: WidgetStyleConfig
        ): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget_today_vertical)
            val palette = applyGlassBackdrop(
                context, mgr, widgetId, CampusWidgetKind.TODAY_VERTICAL, style, views, R.id.vtoday_bg_image
            )
            views.setOnClickPendingIntent(R.id.vtoday_root, launchIntent(context, openToday = true))
            bindRefreshButton(context, views, R.id.vtoday_refresh, style, palette)

            val scale = style.textScale
            views.setTextColor(R.id.vtoday_title, palette.primaryText)
            setScaledTextSize(views, R.id.vtoday_title, 13.5f, scale)
            applyPillStyle(views, R.id.vtoday_sub, palette, style)
            setScaledTextSize(views, R.id.vtoday_sub, 10f, scale)
            views.setTextColor(R.id.vtoday_more, palette.countdownText)
            setScaledTextSize(views, R.id.vtoday_more, 10f, scale)
            views.setTextColor(R.id.vtoday_empty_title, palette.primaryText)
            setScaledTextSize(views, R.id.vtoday_empty_title, 14f, scale)
            views.setTextColor(R.id.vtoday_empty_hint, palette.secondaryText)
            setScaledTextSize(views, R.id.vtoday_empty_hint, 10.5f, scale)

            views.setTextViewText(R.id.vtoday_title, "今日课表")
            val weekPart = if (snapshot.currentWeek > 0) "第${snapshot.currentWeek}周" else "未开课"
            views.setTextViewText(R.id.vtoday_sub, "${snapshot.shortDateLabel} · $weekPart")

            val visibleList = if (style.hideFinishedToday) {
                snapshot.todayCourses.filter { it.status != WidgetCourseStatus.FINISHED }
            } else {
                snapshot.todayCourses
            }

            if (visibleList.isEmpty()) {
                VTODAY_ROWS.forEach { views.setViewVisibility(it.root, View.GONE) }
                views.setViewVisibility(R.id.vtoday_more, View.GONE)
                views.setViewVisibility(R.id.vtoday_empty_title, View.VISIBLE)
                views.setViewVisibility(R.id.vtoday_empty_hint, View.VISIBLE)
                if (!snapshot.hasScheduleData) {
                    views.setTextViewText(R.id.vtoday_empty_title, "还没有课表")
                    views.setTextViewText(R.id.vtoday_empty_hint, context.getString(R.string.widget_empty_no_data_hint))
                } else {
                    val allDone = snapshot.todayCourses.isNotEmpty()
                    views.setTextViewText(
                        R.id.vtoday_empty_title,
                        if (allDone) "今日课已结束" else "今日无课"
                    )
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
                val item = visibleList.getOrNull(idx)
                if (item == null) {
                    views.setViewVisibility(row.root, View.GONE)
                } else {
                    views.setViewVisibility(row.root, View.VISIBLE)
                    val isOngoing = item.status == WidgetCourseStatus.ONGOING
                    val isFinished = item.status == WidgetCourseStatus.FINISHED
                    applyItemRowStyle(views, row.root, isOngoing, palette, style)
                    val tag = when (item.status) {
                        WidgetCourseStatus.ONGOING -> "正在上 · "
                        WidgetCourseStatus.FINISHED -> "已结束 · "
                        WidgetCourseStatus.UPCOMING -> ""
                    }
                    views.setTextViewText(row.meta, "$tag${item.periodText} ${item.startTime}")
                    views.setTextColor(
                        row.meta,
                        when {
                            isOngoing -> palette.ongoingText
                            isFinished -> palette.mutedText
                            else -> palette.accentText
                        }
                    )
                    setScaledTextSize(views, row.meta, 9.5f, scale)

                    views.setTextViewText(row.name, item.courseName)
                    views.setTextColor(row.name, if (isFinished) palette.mutedText else palette.primaryText)
                    setScaledTextSize(views, row.name, 11.5f, scale)

                    if (style.showLocation && item.location.isNotBlank()) {
                        views.setViewVisibility(row.place, View.VISIBLE)
                        views.setTextViewText(row.place, "@${item.location}")
                        views.setTextColor(row.place, palette.secondaryText)
                        setScaledTextSize(views, row.place, 9.5f, scale)
                    } else {
                        views.setViewVisibility(row.place, View.GONE)
                    }
                }
            }

            val extra = visibleList.size - VTODAY_ROWS.size
            if (extra > 0) {
                views.setViewVisibility(R.id.vtoday_more, View.VISIBLE)
                views.setTextViewText(R.id.vtoday_more, "+ 还有 $extra 节课")
            } else {
                views.setViewVisibility(R.id.vtoday_more, View.GONE)
            }
            return views
        }

        private fun bindAlignedSlotCard(
            views: RemoteViews,
            ids: AlignedSlotIds,
            card: PlannedSlotCard?,
            style: WidgetStyleConfig,
            periodSp: Float,
            nameSp: Float,
            roomSp: Float
        ) {
            if (card == null) {
                views.setViewVisibility(ids.wrap, View.INVISIBLE)
                return
            }
            views.setViewVisibility(ids.wrap, View.VISIBLE)
            val bg = if (card.isConflict) R.drawable.widget_course_conflict
            else COURSE_BG_RES[Math.floorMod(card.colorIndex, COURSE_BG_RES.size)]
            views.setInt(ids.card, "setBackgroundResource", bg)
            views.setTextViewText(ids.period, card.periodText)
            views.setTextViewText(ids.name, card.courseName)
            val scale = style.textScale
            setScaledTextSize(views, ids.period, periodSp, scale)
            setScaledTextSize(views, ids.name, nameSp, scale)
            if (style.showLocation && card.location.isNotBlank()) {
                views.setViewVisibility(ids.room, View.VISIBLE)
                views.setTextViewText(ids.room, "@${card.location}")
                setScaledTextSize(views, ids.room, roomSp, scale)
            } else {
                views.setViewVisibility(ids.room, View.GONE)
            }
        }

        private fun buildWeekScheduleViews(
            context: Context,
            mgr: AppWidgetManager,
            widgetId: Int,
            snapshot: CampusWidgetSnapshot,
            style: WidgetStyleConfig
        ): RemoteViews {
            val useAligned = style.weekLayout == WeekWidgetLayout.TIME_GRID && snapshot.hasScheduleData
            val layoutRes = if (useAligned) R.layout.widget_week_schedule_aligned else R.layout.widget_week_schedule
            val views = RemoteViews(context.packageName, layoutRes)
            val palette = applyGlassBackdrop(
                context = context,
                mgr = mgr,
                widgetId = widgetId,
                kind = CampusWidgetKind.WEEK_SCHEDULE,
                style = style,
                views = views,
                bgImageId = R.id.week_bg_image
            )
            views.setOnClickPendingIntent(R.id.week_root, launchIntent(context, openToday = false))
            bindRefreshButton(context, views, R.id.week_refresh, style, palette)

            val scale = style.textScale
            applyPillStyle(views, R.id.week_title, palette, style)
            setScaledTextSize(views, R.id.week_title, 10.5f, scale)
            views.setTextColor(R.id.week_sub, palette.secondaryText)
            setScaledTextSize(views, R.id.week_sub, 10.5f, scale)
            views.setTextColor(R.id.week_empty, palette.secondaryText)
            setScaledTextSize(views, R.id.week_empty, 11f, scale)
            views.setTextColor(R.id.week_footer, palette.countdownText)
            setScaledTextSize(views, R.id.week_footer, 10f, scale)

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

            views.setViewVisibility(R.id.week_empty, View.GONE)
            views.setViewVisibility(R.id.week_grid, View.VISIBLE)

            if (useAligned) {
                val planned = WeekSlotLayoutPlanner.plan(snapshot.weekColumns)
                WEEK_ALIGNED_COLS.forEachIndexed { dIdx, colIds ->
                    val dayCol = planned.columns.getOrNull(dIdx)
                    if (dayCol == null) {
                        views.setViewVisibility(colIds.col, View.GONE)
                        return@forEachIndexed
                    }
                    views.setViewVisibility(colIds.col, View.VISIBLE)
                    views.setTextViewText(colIds.header, dayCol.dayLabel)
                    views.setTextColor(
                        colIds.header,
                        if (dayCol.isToday) palette.accentText else palette.secondaryText
                    )
                    setScaledTextSize(views, colIds.header, 10f, scale)
                    applyTodayColStyle(views, colIds.col, dayCol.isToday, palette)

                    val slotPeriodSp = if (planned.hasEvening) 8f else 8.5f
                    val slotNameSp = if (planned.hasEvening) 9f else 9.5f
                    val slotRoomSp = if (planned.hasEvening) 7.5f else 8f

                    for (sIdx in 0..3) {
                        bindAlignedSlotCard(
                            views, colIds.slots[sIdx], dayCol.slots[sIdx],
                            style, slotPeriodSp, slotNameSp, slotRoomSp
                        )
                    }
                    if (planned.hasEvening) {
                        bindAlignedSlotCard(
                            views, colIds.slots[4], dayCol.slots[4],
                            style, slotPeriodSp, slotNameSp, slotRoomSp
                        )
                        views.setViewVisibility(colIds.spanTail, View.INVISIBLE)
                    } else {
                        views.setViewVisibility(colIds.slots[4].wrap, View.GONE)
                        views.setViewVisibility(colIds.spanTail, View.GONE)
                    }
                    bindAlignedSlotCard(views, colIds.span01, dayCol.span01, style, slotPeriodSp, slotNameSp, slotRoomSp)
                    bindAlignedSlotCard(views, colIds.span23, dayCol.span23, style, slotPeriodSp, slotNameSp, slotRoomSp)
                }
            } else {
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
                        if (dayCol.isToday) palette.accentText else palette.secondaryText
                    )
                    setScaledTextSize(views, colIds.header, 10f, scale)
                    applyTodayColStyle(views, colIds.col, dayCol.isToday, palette)

                    colIds.cards.forEachIndexed { cIdx, cardIds ->
                        val item = dayCol.items.getOrNull(cIdx)
                        if (item == null) {
                            views.setViewVisibility(cardIds.card, View.GONE)
                        } else {
                            views.setViewVisibility(cardIds.card, View.VISIBLE)
                            val bg = if (item.isConflict) R.drawable.widget_course_conflict
                            else COURSE_BG_RES[Math.floorMod(item.colorIndex, COURSE_BG_RES.size)]
                            views.setInt(cardIds.card, "setBackgroundResource", bg)
                            views.setTextViewText(cardIds.period, item.periodText)
                            views.setTextViewText(cardIds.name, item.courseName)
                            setScaledTextSize(views, cardIds.period, 8.5f, scale)
                            setScaledTextSize(views, cardIds.name, 9.5f, scale)
                            if (style.showLocation && item.location.isNotBlank()) {
                                views.setViewVisibility(cardIds.room, View.VISIBLE)
                                views.setTextViewText(cardIds.room, "@${item.location}")
                                setScaledTextSize(views, cardIds.room, 8f, scale)
                            } else {
                                views.setViewVisibility(cardIds.room, View.GONE)
                            }
                        }
                    }

                    val extra = dayCol.items.size - colIds.cards.size
                    if (extra > 0) {
                        views.setViewVisibility(colIds.more, View.VISIBLE)
                        views.setTextViewText(colIds.more, "+$extra")
                        views.setTextColor(colIds.more, palette.secondaryText)
                        setScaledTextSize(views, colIds.more, 9f, scale)
                    } else {
                        views.setViewVisibility(colIds.more, View.GONE)
                    }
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

        /** 今日 + 明日双栏结合版小组件渲染。 */
        private fun buildTodayTomorrowViews(
            context: Context,
            mgr: AppWidgetManager,
            widgetId: Int,
            snapshot: CampusWidgetSnapshot,
            style: WidgetStyleConfig
        ): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget_today_tomorrow)
            val palette = applyGlassBackdrop(
                context, mgr, widgetId, CampusWidgetKind.TODAY_TOMORROW, style, views, R.id.tt_bg_image
            )
            views.setOnClickPendingIntent(R.id.tt_root, launchIntent(context, openToday = true))
            bindRefreshButton(context, views, R.id.tt_refresh, style, palette)

            val scale = style.textScale
            views.setTextColor(R.id.tt_title, palette.primaryText)
            setScaledTextSize(views, R.id.tt_title, 12.5f, scale)
            applyPillStyle(views, R.id.tt_week_pill, palette, style)
            setScaledTextSize(views, R.id.tt_week_pill, 10f, scale)
            views.setTextViewText(
                R.id.tt_week_pill,
                if (snapshot.currentWeek > 0) "第${snapshot.currentWeek}周" else "未开课"
            )
            views.setTextColor(R.id.tt_no_data, palette.secondaryText)
            setScaledTextSize(views, R.id.tt_no_data, 11f, scale)

            if (!snapshot.hasScheduleData) {
                views.setViewVisibility(R.id.tt_columns, View.GONE)
                views.setViewVisibility(R.id.tt_no_data, View.VISIBLE)
                return views
            }
            views.setViewVisibility(R.id.tt_columns, View.VISIBLE)
            views.setViewVisibility(R.id.tt_no_data, View.GONE)

            val todayVisible = if (style.hideFinishedToday) {
                snapshot.todayCourses.filter { it.status != WidgetCourseStatus.FINISHED }
            } else {
                snapshot.todayCourses
            }
            val tomorrowList = snapshot.tomorrowCourses

            // 左栏：今日
            views.setTextViewText(R.id.tt_today_hd, "今日 · ${snapshot.shortDateLabel}")
            views.setTextColor(R.id.tt_today_hd, palette.accentText)
            setScaledTextSize(views, R.id.tt_today_hd, 10.5f, scale)
            views.setTextViewText(R.id.tt_today_cnt, "${todayVisible.size}节")
            views.setTextColor(R.id.tt_today_cnt, palette.secondaryText)
            setScaledTextSize(views, R.id.tt_today_cnt, 9.5f, scale)
            bindDualColumnRows(
                views = views,
                rows = TT_TODAY_ROWS,
                items = todayVisible,
                emptyViewId = R.id.tt_t_empty,
                moreViewId = R.id.tt_t_more,
                emptyText = if (snapshot.todayCourses.isNotEmpty()) "今日课已结束" else "今日无课",
                defaultMetaColor = palette.accentText,
                palette = palette,
                style = style
            )

            // 右栏：明日
            views.setTextViewText(R.id.tt_tom_hd, "明日 · ${snapshot.tomorrowDateLabel}")
            views.setTextColor(R.id.tt_tom_hd, palette.countdownText)
            setScaledTextSize(views, R.id.tt_tom_hd, 10.5f, scale)
            views.setTextViewText(R.id.tt_tom_cnt, "${tomorrowList.size}节")
            views.setTextColor(R.id.tt_tom_cnt, palette.secondaryText)
            setScaledTextSize(views, R.id.tt_tom_cnt, 9.5f, scale)
            bindDualColumnRows(
                views = views,
                rows = TT_TOMORROW_ROWS,
                items = tomorrowList,
                emptyViewId = R.id.tt_m_empty,
                moreViewId = R.id.tt_m_more,
                emptyText = "明日无课",
                defaultMetaColor = palette.countdownText,
                palette = palette,
                style = style
            )
            return views
        }

        private fun bindDualColumnRows(
            views: RemoteViews,
            rows: List<VTodayRowIds>,
            items: List<com.mju.campus.data.WidgetTodayItem>,
            emptyViewId: Int,
            moreViewId: Int,
            emptyText: String,
            defaultMetaColor: Int,
            palette: ResolvedWidgetPalette,
            style: WidgetStyleConfig
        ) {
            val scale = style.textScale
            views.setTextColor(emptyViewId, palette.secondaryText)
            setScaledTextSize(views, emptyViewId, 10.5f, scale)
            views.setTextColor(moreViewId, palette.countdownText)
            setScaledTextSize(views, moreViewId, 9f, scale)

            if (items.isEmpty()) {
                rows.forEach { views.setViewVisibility(it.root, View.GONE) }
                views.setViewVisibility(moreViewId, View.GONE)
                views.setViewVisibility(emptyViewId, View.VISIBLE)
                views.setTextViewText(emptyViewId, emptyText)
                return
            }
            views.setViewVisibility(emptyViewId, View.GONE)
            rows.forEachIndexed { idx, row ->
                val item = items.getOrNull(idx)
                if (item == null) {
                    views.setViewVisibility(row.root, View.GONE)
                } else {
                    views.setViewVisibility(row.root, View.VISIBLE)
                    val isOngoing = item.status == WidgetCourseStatus.ONGOING
                    val isFinished = item.status == WidgetCourseStatus.FINISHED
                    applyItemRowStyle(views, row.root, isOngoing, palette, style)
                    val prefix = if (isOngoing) "上课中 " else ""
                    views.setTextViewText(row.meta, "$prefix${item.startTime} ${item.periodText}")
                    views.setTextColor(
                        row.meta,
                        when {
                            isOngoing -> palette.ongoingText
                            isFinished -> palette.mutedText
                            else -> defaultMetaColor
                        }
                    )
                    setScaledTextSize(views, row.meta, 9f, scale)

                    views.setTextViewText(row.name, item.courseName)
                    views.setTextColor(row.name, if (isFinished) palette.mutedText else palette.primaryText)
                    setScaledTextSize(views, row.name, 10.5f, scale)

                    if (style.showLocation && item.location.isNotBlank()) {
                        views.setViewVisibility(row.place, View.VISIBLE)
                        views.setTextViewText(row.place, "@${item.location}")
                        views.setTextColor(row.place, palette.secondaryText)
                        setScaledTextSize(views, row.place, 8.5f, scale)
                    } else {
                        views.setViewVisibility(row.place, View.GONE)
                    }
                }
            }
            val extra = items.size - rows.size
            if (extra > 0) {
                views.setViewVisibility(moreViewId, View.VISIBLE)
                views.setTextViewText(moreViewId, "+ 还有 $extra 节")
            } else {
                views.setViewVisibility(moreViewId, View.GONE)
            }
        }

        /** 完整七天（周一 ~ 周日）周课表小组件渲染。 */
        private fun buildWeek7ScheduleViews(
            context: Context,
            mgr: AppWidgetManager,
            widgetId: Int,
            snapshot: CampusWidgetSnapshot,
            style: WidgetStyleConfig
        ): RemoteViews {
            val useAligned = style.weekLayout == WeekWidgetLayout.TIME_GRID && snapshot.hasScheduleData
            val layoutRes = if (useAligned) R.layout.widget_week7_schedule_aligned else R.layout.widget_week7_schedule
            val views = RemoteViews(context.packageName, layoutRes)
            val palette = applyGlassBackdrop(
                context = context,
                mgr = mgr,
                widgetId = widgetId,
                kind = CampusWidgetKind.WEEK7_SCHEDULE,
                style = style,
                views = views,
                bgImageId = R.id.week7_bg_image
            )
            views.setOnClickPendingIntent(R.id.week7_root, launchIntent(context, openToday = false))
            bindRefreshButton(context, views, R.id.week7_refresh, style, palette)

            val scale = style.textScale
            applyPillStyle(views, R.id.week7_title, palette, style)
            setScaledTextSize(views, R.id.week7_title, 10f, scale)
            views.setTextColor(R.id.week7_sub, palette.secondaryText)
            setScaledTextSize(views, R.id.week7_sub, 10f, scale)
            views.setTextColor(R.id.week7_empty, palette.secondaryText)
            setScaledTextSize(views, R.id.week7_empty, 11f, scale)

            val weekLabel = if (snapshot.currentWeek > 0) "第 ${snapshot.currentWeek} 周" else "七天课表"
            views.setTextViewText(R.id.week7_title, weekLabel)
            views.setTextViewText(
                R.id.week7_sub,
                if (snapshot.hasScheduleData) "周一至周日 · 共 ${snapshot.weekTotalCount} 门/节"
                else "未同步课表"
            )

            if (!snapshot.hasScheduleData) {
                views.setViewVisibility(R.id.week7_grid, View.GONE)
                views.setViewVisibility(R.id.week7_empty, View.VISIBLE)
                views.setTextViewText(R.id.week7_empty, "还没有课表数据，点此打开 Mju 同步")
                return views
            }

            views.setViewVisibility(R.id.week7_empty, View.GONE)
            views.setViewVisibility(R.id.week7_grid, View.VISIBLE)

            val shortDays = listOf("一", "二", "三", "四", "五", "六", "日")
            if (useAligned) {
                val planned = WeekSlotLayoutPlanner.plan(snapshot.fullWeekColumns)
                WEEK7_ALIGNED_COLS.forEachIndexed { dIdx, colIds ->
                    val dayCol = planned.columns.getOrNull(dIdx)
                    if (dayCol == null) {
                        views.setViewVisibility(colIds.col, View.GONE)
                        return@forEachIndexed
                    }
                    views.setViewVisibility(colIds.col, View.VISIBLE)
                    views.setTextViewText(colIds.header, shortDays.getOrElse(dIdx) { dayCol.dayLabel })
                    views.setTextColor(
                        colIds.header,
                        if (dayCol.isToday) palette.accentText else palette.secondaryText
                    )
                    setScaledTextSize(views, colIds.header, 9.5f, scale)
                    applyTodayColStyle(views, colIds.col, dayCol.isToday, palette)

                    val slotPeriodSp = if (planned.hasEvening) 7f else 7.5f
                    val slotNameSp = if (planned.hasEvening) 8f else 8.5f
                    val slotRoomSp = if (planned.hasEvening) 6.5f else 7f

                    for (sIdx in 0..3) {
                        bindAlignedSlotCard(
                            views, colIds.slots[sIdx], dayCol.slots[sIdx],
                            style, slotPeriodSp, slotNameSp, slotRoomSp
                        )
                    }
                    if (planned.hasEvening) {
                        bindAlignedSlotCard(
                            views, colIds.slots[4], dayCol.slots[4],
                            style, slotPeriodSp, slotNameSp, slotRoomSp
                        )
                        views.setViewVisibility(colIds.spanTail, View.INVISIBLE)
                    } else {
                        views.setViewVisibility(colIds.slots[4].wrap, View.GONE)
                        views.setViewVisibility(colIds.spanTail, View.GONE)
                    }
                    bindAlignedSlotCard(views, colIds.span01, dayCol.span01, style, slotPeriodSp, slotNameSp, slotRoomSp)
                    bindAlignedSlotCard(views, colIds.span23, dayCol.span23, style, slotPeriodSp, slotNameSp, slotRoomSp)
                }
                return views
            }

            WEEK7_COLS.forEachIndexed { dIdx, colIds ->
                val dayCol = snapshot.fullWeekColumns.getOrNull(dIdx)
                if (dayCol == null) {
                    views.setViewVisibility(colIds.col, View.GONE)
                    return@forEachIndexed
                }
                views.setViewVisibility(colIds.col, View.VISIBLE)
                views.setTextViewText(colIds.header, shortDays.getOrElse(dIdx) { dayCol.dayLabel })
                views.setTextColor(
                    colIds.header,
                    if (dayCol.isToday) palette.accentText else palette.secondaryText
                )
                setScaledTextSize(views, colIds.header, 9.5f, scale)
                applyTodayColStyle(views, colIds.col, dayCol.isToday, palette)

                colIds.cards.forEachIndexed { cIdx, cardIds ->
                    val item = dayCol.items.getOrNull(cIdx)
                    if (item == null) {
                        views.setViewVisibility(cardIds.card, View.GONE)
                    } else {
                        views.setViewVisibility(cardIds.card, View.VISIBLE)
                        val bg = if (item.isConflict) R.drawable.widget_course_conflict
                        else COURSE_BG_RES[Math.floorMod(item.colorIndex, COURSE_BG_RES.size)]
                        views.setInt(cardIds.card, "setBackgroundResource", bg)
                        views.setTextViewText(cardIds.period, item.periodText)
                        views.setTextViewText(cardIds.name, item.courseName)
                        setScaledTextSize(views, cardIds.period, 7.5f, scale)
                        setScaledTextSize(views, cardIds.name, 8.5f, scale)
                        if (style.showLocation && item.location.isNotBlank()) {
                            views.setViewVisibility(cardIds.room, View.VISIBLE)
                            views.setTextViewText(cardIds.room, "@${item.location}")
                            setScaledTextSize(views, cardIds.room, 7f, scale)
                        } else {
                            views.setViewVisibility(cardIds.room, View.GONE)
                        }
                    }
                }

                val extra = dayCol.items.size - colIds.cards.size
                if (extra > 0) {
                    views.setViewVisibility(colIds.more, View.VISIBLE)
                    views.setTextViewText(colIds.more, "+$extra")
                    views.setTextColor(colIds.more, palette.secondaryText)
                    setScaledTextSize(views, colIds.more, 8f, scale)
                } else {
                    views.setViewVisibility(colIds.more, View.GONE)
                }
            }
            return views
        }

        private fun renderPassCode(
            context: Context,
            mgr: AppWidgetManager,
            widgetId: Int,
            snapshot: CampusWidgetSnapshot,
            style: WidgetStyleConfig
        ) = renderWithFallback(context, mgr, widgetId, snapshot, openToday = false) {
            buildPassCodeViews(context, mgr, widgetId, style)
        }

        private fun buildPassCodeViews(
            context: Context,
            mgr: AppWidgetManager,
            widgetId: Int,
            style: WidgetStyleConfig
        ): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget_pass_code)
            val palette = applyGlassBackdrop(
                context = context,
                mgr = mgr,
                widgetId = widgetId,
                kind = CampusWidgetKind.PASS_CODE,
                style = style,
                views = views,
                bgImageId = R.id.pass_bg_image
            )
            views.setOnClickPendingIntent(R.id.pass_root, launchPassCodeIntent(context))
            val opts = runCatching { mgr.getAppWidgetOptions(widgetId) }.getOrNull()
            val minW = opts?.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 156) ?: 156
            val miniMode = minW in 1..114
            views.setViewVisibility(R.id.pass_wide_box, if (miniMode) View.GONE else View.VISIBLE)
            views.setViewVisibility(R.id.pass_mini_box, if (miniMode) View.VISIBLE else View.GONE)

            val scale = style.textScale
            views.setTextColor(R.id.pass_wide_title, palette.primaryText)
            setScaledTextSize(views, R.id.pass_wide_title, 13f, scale)
            views.setTextColor(R.id.pass_wide_sub, 0xFF35AE81.toInt())
            setScaledTextSize(views, R.id.pass_wide_sub, 10f, scale)
            views.setTextColor(R.id.pass_mini_title, palette.primaryText)
            setScaledTextSize(views, R.id.pass_mini_title, 10f, scale)
            return views
        }

        private fun launchPassCodeIntent(context: Context): PendingIntent {
            val intent = Intent(context, MainActivity::class.java)
                .putExtra(MainActivity.EXTRA_OPEN, "passcode")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            return PendingIntent.getActivity(
                context,
                7430,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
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

        private fun manualRefreshIntent(context: Context): PendingIntent {
            val intent = Intent(context, NextClassWidgetReceiver::class.java)
                .setAction(WidgetScheduler.ACTION_MANUAL_REFRESH)
            return PendingIntent.getBroadcast(
                context,
                7422,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }
    }
}

/**
 * 上下课边界刷新与手动快捷刷新广播动作。
 *
 * Chronometer 自己能倒数，但**课本身会换**：8:30 那节上完，组件还挂着它。
 * 系统对组件的定时刷新下限是 30 分钟，等它太晚，所以我们在**下一个边界时刻**
 * 定一个非精确闹钟，到点统一重画全套小组件。
 */
object WidgetScheduler {

    private const val REQUEST_BOUNDARY = 7421
    const val ACTION_BOUNDARY = "com.mju.campus.widget.BOUNDARY"
    const val ACTION_MANUAL_REFRESH = "com.mju.campus.widget.MANUAL_REFRESH"
    const val ACTION_WIDGET_PINNED = "com.mju.campus.widget.PINNED"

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
