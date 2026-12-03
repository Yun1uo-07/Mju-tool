package com.mju.campus.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.UUID

@Serializable
data class PeriodTime(
    val period: Int,
    val start: String,
    val end: String
)

/**
 * 可编辑作息时间配置（8–16 节，24 小时制，结束晚于开始且前后不重叠）。
 */
@Serializable
data class ScheduleTiming(
    val count: Int = 12,
    val times: List<PeriodTime> = defaultPeriodTimes()
) {
    fun toPairs(): List<Pair<String, String>> {
        val indexed = times.associateBy { it.period }
        return (1..count.coerceIn(MIN_PERIODS, MAX_PERIODS)).map { p ->
            val item = indexed[p]
            (item?.start.orEmpty()) to (item?.end.orEmpty())
        }
    }

    fun startTime(period: Int): String =
        times.firstOrNull { it.period == period }?.start.orEmpty()

    fun endTime(period: Int): String =
        times.firstOrNull { it.period == period }?.end.orEmpty()

    fun validate(requireComplete: Boolean = false): String? {
        if (count !in MIN_PERIODS..MAX_PERIODS) return "每天节数应为 $MIN_PERIODS–$MAX_PERIODS 节"
        val ordered = times.sortedBy { it.period }
        if (ordered.map { it.period } != (1..count).toList()) return "请按顺序设置第 1–$count 节"
        var prevEnd = -1
        for (item in ordered) {
            if (!requireComplete && item.start.isBlank() && item.end.isBlank()) continue
            val s = parseMinutes(item.start) ?: return "请设置第 ${item.period} 节的开始时间（HH:mm）"
            val e = parseMinutes(item.end) ?: return "请设置第 ${item.period} 节的结束时间（HH:mm）"
            if (e <= s) return "第 ${item.period} 节结束时间须晚于开始时间"
            if (prevEnd >= 0 && s < prevEnd) return "第 ${item.period} 节与上一节时间重叠"
            prevEnd = e
        }
        return null
    }

    fun withCount(newCount: Int): ScheduleTiming {
        val clamped = newCount.coerceIn(MIN_PERIODS, MAX_PERIODS)
        val indexed = times.associateBy { it.period }
        val defaults = defaultPeriodTimes(clamped).associateBy { it.period }
        val next = (1..clamped).map { p ->
            indexed[p] ?: defaults[p] ?: PeriodTime(p, "", "")
        }
        return ScheduleTiming(count = clamped, times = next)
    }

    companion object {
        const val MIN_PERIODS = 8
        const val MAX_PERIODS = 16
        const val MAX_PRESETS = 12
        const val PRESET_NAME_LIMIT = 32

        private val CLOCK_REGEX = Regex("""(?:[01]\d|2[0-3]):[0-5]\d""")
        private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

        fun parseMinutes(hhmm: String): Int? {
            val t = hhmm.trim()
            if (!CLOCK_REGEX.matches(t)) return null
            val parts = t.split(":")
            return parts[0].toInt() * 60 + parts[1].toInt()
        }

        fun defaultPeriodTimes(count: Int = 12): List<PeriodTime> {
            val base = Semester.periodTimes.mapIndexed { idx, (s, e) ->
                PeriodTime(idx + 1, s, e)
            }
            val extra = listOf(
                PeriodTime(11, "20:20", "21:05"),
                PeriodTime(12, "21:15", "22:00"),
                PeriodTime(13, "22:10", "22:55"),
                PeriodTime(14, "23:00", "23:45"),
                PeriodTime(15, "", ""),
                PeriodTime(16, "", "")
            ).associateBy { it.period }
            return (1..count.coerceIn(MIN_PERIODS, MAX_PERIODS)).map { p ->
                base.getOrNull(p - 1)?.takeIf { p <= 10 } ?: extra[p] ?: PeriodTime(p, "", "")
            }
        }

        fun mjuDefault(): ScheduleTiming = ScheduleTiming(
            count = 12,
            times = Semester.periodTimes.mapIndexed { i, (s, e) -> PeriodTime(i + 1, s, e) }
        )

        fun decodeOrDefault(raw: String): ScheduleTiming {
            if (raw.isBlank()) return mjuDefault()
            return runCatching {
                val parsed = json.decodeFromString<ScheduleTiming>(raw)
                if (parsed.count in MIN_PERIODS..MAX_PERIODS && parsed.times.isNotEmpty()) parsed
                else mjuDefault()
            }.getOrDefault(mjuDefault())
        }

        fun encode(timing: ScheduleTiming): String = json.encodeToString(timing)

        fun builtInPresets(): List<ScheduleTimePreset> = listOf(
            ScheduleTimePreset(
                id = "builtin_mju_default",
                name = "闽大默认作息（12节）",
                timing = mjuDefault()
            ),
            ScheduleTimePreset(
                id = "builtin_mju_full_12",
                name = "闽大含晚11-12节（12节）",
                timing = ScheduleTiming(
                    count = 12,
                    times = defaultPeriodTimes(12).map {
                        when (it.period) {
                            11 -> PeriodTime(11, "20:20", "21:05")
                            12 -> PeriodTime(12, "21:15", "22:00")
                            else -> it
                        }
                    }
                )
            ),
            ScheduleTimePreset(
                id = "builtin_day_8",
                name = "精简白班（8节）",
                timing = ScheduleTiming(
                    count = 8,
                    times = mjuDefault().times.take(8)
                )
            )
        )
    }
}

@Serializable
data class ScheduleTimePreset(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val timing: ScheduleTiming
)
