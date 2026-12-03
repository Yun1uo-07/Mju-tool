package com.mju.campus.data

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import java.io.File
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.time.ZoneId
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * 标准 iCalendar (.ics) 课表导出器。
 *
 * 基于 [ScheduleOccurrences.resolveSemester] 展开逐次课程事件，
 * 因此手动调课 / 停课 / 补课 / 作息变更都会自动反映在导出的日历中。
 */
object ICalExporter {

    fun generateIcs(
        courses: List<Course>,
        weekStartMillis: Long,
        totalWeeks: Int,
        timing: ScheduleTiming = ScheduleTiming.mjuDefault(),
        adjustments: ScheduleAdjustments = ScheduleAdjustments(),
        calendarName: String = "闽江校园通课表",
        zone: ZoneId = TermCalculator.campusZone
    ): String {
        val tz = TimeZone.getTimeZone(zone)
        val utcFmt = SimpleDateFormat("yyyyMMdd'T'HHmmss'Z'", Locale.ROOT).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        val localFmt = SimpleDateFormat("yyyyMMdd'T'HHmmss", Locale.ROOT).apply {
            timeZone = tz
        }
        val nowStamp = utcFmt.format(Date())

        val sb = StringBuilder()
        sb.appendLine("BEGIN:VCALENDAR")
        sb.appendLine("VERSION:2.0")
        sb.appendLine("PRODID:-//MjuCampus//Timetable//CN")
        sb.appendLine("CALSCALE:GREGORIAN")
        sb.appendLine("METHOD:PUBLISH")
        sb.appendLine("X-WR-CALNAME:${escape(calendarName)}")
        sb.appendLine("X-WR-TIMEZONE:${zone.id}")

        val occurrences = ScheduleOccurrences.resolveSemester(
            courses = courses,
            weekStartMillis = weekStartMillis,
            totalWeeks = totalWeeks,
            timing = timing,
            adjustments = adjustments,
            zone = zone
        )
        for (occ in occurrences) {
            val c = occ.course
            val uid = sha1Hex("${c.id}|${occ.date}|${occ.startAtMillis}").take(20)
            val descParts = listOfNotNull(
                c.teacher.takeIf { it.isNotBlank() }?.let { "教师：$it" },
                "第 ${occ.week} 周 · 第 ${c.startPeriod}-${c.endPeriod} 节",
                if (occ.isAdjusted) "（已调课）" else null
            )
            sb.appendLine("BEGIN:VEVENT")
            sb.appendLine("UID:$uid@mju.campus")
            sb.appendLine("DTSTAMP:$nowStamp")
            sb.appendLine("DTSTART;TZID=${zone.id}:${localFmt.format(Date(occ.startAtMillis))}")
            sb.appendLine("DTEND;TZID=${zone.id}:${localFmt.format(Date(occ.endAtMillis))}")
            sb.appendLine("SUMMARY:${escape(c.name)}")
            if (c.location.isNotBlank()) {
                sb.appendLine("LOCATION:${escape(c.location)}")
            }
            sb.appendLine("DESCRIPTION:${escape(descParts.joinToString("\n"))}")
            sb.appendLine("END:VEVENT")
        }
        sb.appendLine("END:VCALENDAR")
        return sb.toString()
    }

    fun shareIcs(context: Context, icsContent: String, termLabel: String = "") {
        val dir = File(context.cacheDir, "exports").apply { mkdirs() }
        val dateStr = SimpleDateFormat("yyyyMMdd", Locale.ROOT).format(Date())
        val safeTerm = termLabel.replace(Regex("""[^\w\u4e00-\u9fa5-]"""), "_").take(24)
        val fileName = if (safeTerm.isNotBlank()) "课表_${safeTerm}_$dateStr.ics" else "课表_$dateStr.ics"
        val file = File(dir, fileName)
        file.writeText(icsContent, Charsets.UTF_8)

        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/calendar"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, fileName)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "导出课表到日历"))
    }

    internal fun escape(value: String): String = value
        .replace("\\", "\\\\")
        .replace("\r\n", "\n")
        .replace("\r", "\n")
        .replace("\n", "\\n")
        .replace(",", "\\,")
        .replace(";", "\\;")

    private fun sha1Hex(input: String): String {
        val bytes = MessageDigest.getInstance("SHA-1").digest(input.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }
}
