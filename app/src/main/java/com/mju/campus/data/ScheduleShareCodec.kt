package com.mju.campus.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Base64
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import kotlin.math.abs

@Serializable
data class SharedCourse(
    val n: String,
    val d: Int,
    val s: Int,
    val e: Int,
    val w: List<Int>,
    val r: String = "",
    val t: String = "",
    val a: String = ""
)

@Serializable
data class SharedSchedule(
    val m: String,
    val c: List<SharedCourse>
) {
    val monday: LocalDate get() = LocalDate.parse(m)

    fun mondayMillis(zone: ZoneId = ZoneId.systemDefault()): Long =
        monday.atStartOfDay(zone).toInstant().toEpochMilli()

    fun suggestedTerm(): TermSpec = ((monday.year - 1)..monday.year).flatMap { year ->
        (1..3).map { TermSpec(year, it) }
    }.minBy { abs(TermCalculator.defaultTermStart(it.xnm, it.term).toEpochDay() - monday.toEpochDay()) }

    fun toCourses(term: TermSpec = suggestedTerm()): List<Course> = c.mapIndexed { idx, item ->
        val weeksStr = Weeks.format(item.w.toSet()).ifBlank { "1-20" }
        Course(
            id = "share|${term.xnm}|${term.jwglXqm}|${item.n}|${item.d}|${item.s}-${item.e}|$weeksStr|$idx",
            name = item.n,
            teacher = item.t,
            location = item.r,
            dayOfWeek = item.d,
            startPeriod = item.s,
            endPeriod = item.e,
            weeks = weeksStr,
            colorIndex = (item.n.hashCode() and 0x7fffffff) % 6,
            weekText = if (weeksStr.contains("周")) weeksStr else "${weeksStr}周",
            source = CourseSource.MANUAL,
            campus = item.a
        )
    }
}

/**
 * 课表口令编解码器：`GZIP` + `Base64 URL-safe`，前缀 `MJU1:`。
 *
 * 只带当前学期课程、教师、教室、周次、第一周周一，不带笔记、密码或 Cookie。
 */
object MjuShareCodec {

    const val PREFIX = "MJU1:"
    const val SHARE_BANNER = "闽江校园课表口令 "
    const val MAX_TOKEN = 96_000
    private const val MAX_JSON = 256_000
    private val json = Json { ignoreUnknownKeys = true }

    fun from(weekStartMillis: Long, courses: List<Course>, zone: ZoneId = ZoneId.systemDefault()): SharedSchedule {
        val monday = if (weekStartMillis > 0L) {
            Instant.ofEpochMilli(weekStartMillis).atZone(zone).toLocalDate()
                .with(java.time.temporal.TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        } else {
            val auto = TermCalculator.autoTerm()
            TermCalculator.defaultTermStart(auto.xnm, auto.term)
        }
        val items = courses.map { c ->
            val weekList = Weeks.parse(c.weeks).toList().sorted().ifEmpty { (1..16).toList() }
            SharedCourse(
                n = c.name.trim(),
                d = c.dayOfWeek,
                s = c.startPeriod,
                e = c.endPeriod,
                w = weekList,
                r = c.location.trim(),
                t = c.teacher.trim(),
                a = c.campus.trim()
            )
        }.distinct()
        return SharedSchedule(m = monday.toString(), c = items).also(::validate)
    }

    fun encode(data: SharedSchedule, withBanner: Boolean = false): String {
        validate(data)
        val raw = json.encodeToString(SharedSchedule.serializer(), data).toByteArray(Charsets.UTF_8)
        require(raw.size <= MAX_JSON) { "课表数据过大" }
        val out = ByteArrayOutputStream()
        GZIPOutputStream(out).use { it.write(raw) }
        val payload = Base64.getUrlEncoder().withoutPadding().encodeToString(out.toByteArray())
        val token = (if (withBanner) SHARE_BANNER else "") + PREFIX + payload
        require(token.length <= MAX_TOKEN) { "课表口令超出长度上限" }
        return token
    }

    fun decode(input: String): SharedSchedule {
        require(input.length <= MAX_TOKEN) { "口令过长" }
        val text = input.trim()
        val idx = text.indexOf(PREFIX, ignoreCase = true)
        require(idx >= 0) { "未识别的课表口令（缺少 $PREFIX 前缀）" }
        val encoded = text.substring(idx + PREFIX.length).filterNot(Char::isWhitespace)
        require(encoded.isNotEmpty()) { "口令内容为空" }
        val zipped = Base64.getUrlDecoder().decode(encoded)
        val raw = GZIPInputStream(zipped.inputStream()).use { readBounded(it, MAX_JSON) }
        return json.decodeFromString(SharedSchedule.serializer(), raw.toString(Charsets.UTF_8))
            .also(::validate)
    }

    fun read(stream: InputStream): SharedSchedule =
        decode(readBounded(stream, MAX_TOKEN * 2).toString(Charsets.UTF_8).removePrefix("\uFEFF"))

    private fun readBounded(stream: InputStream, limit: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        while (true) {
            val n = stream.read(buf)
            if (n < 0) return out.toByteArray()
            require(out.size() + n <= limit) { "数据大小超出限制" }
            out.write(buf, 0, n)
        }
    }

    private fun validate(data: SharedSchedule) {
        val monday = data.monday
        require(monday.year in 2000..2100 && monday.dayOfWeek == DayOfWeek.MONDAY) {
            "开学日期必须是 2000-2100 年间的周一"
        }
        require(data.c.size in 1..400) { "课程数量需在 1..400 之间" }
        require(data.c.all { item ->
            item.n.isNotBlank() &&
                listOf(item.n, item.r, item.t, item.a).all { v ->
                    v.length <= 160 && v.none(Char::isISOControl)
                } &&
                item.d in 1..7 &&
                item.s in 1..20 &&
                item.e in item.s..20 &&
                item.w.size in 1..40 &&
                item.w.all { w -> w in 1..40 }
        }) { "课表内存在非法课程字段" }
    }
}
