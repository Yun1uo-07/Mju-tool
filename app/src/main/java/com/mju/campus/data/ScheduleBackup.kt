package com.mju.campus.data

import com.mju.campus.data.local.CachedSchedule
import kotlinx.serialization.Required
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.time.LocalDate

/**
 * 课表与笔记的本地备份格式。
 *
 * - 包含：多学期缓存课表、手动课程、笔记；
 * - **绝不包含**：教务密码、Cookie、学号、姓名等敏感凭据；
 * - 导入时校验格式、版本、体积、数量与字段范围，防止畸形文件破坏数据。
 */
@Serializable
data class MjuBackup(
    @Required val format: String = FORMAT,
    @Required val version: Int = VERSION,
    val semesters: List<CachedSchedule> = emptyList(),
    val manualCourses: List<Course> = emptyList(),
    val notes: List<Note> = emptyList()
) {
    fun encode(): String = json.encodeToString(serializer(), this)

    companion object {
        const val FORMAT = "mju-campus-backup"
        const val VERSION = 1
        const val MAX_SIZE_BYTES = 2 * 1024 * 1024

        private val json = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
            prettyPrint = true
        }

        fun create(
            semesters: List<CachedSchedule>,
            currentCourses: List<Course>,
            notes: List<Note>
        ): MjuBackup {
            val manual = (semesters.flatMap { it.courses } + currentCourses)
                .filter { it.source == CourseSource.MANUAL }
                .distinctBy { it.id }
            return MjuBackup(
                format = FORMAT,
                version = VERSION,
                semesters = semesters.sortedBy { TermSpec(it.xnm, it.term).rank },
                manualCourses = manual,
                notes = notes
            )
        }

        fun read(stream: InputStream): MjuBackup {
            val out = ByteArrayOutputStream()
            val buf = ByteArray(8192)
            while (true) {
                val n = stream.read(buf)
                if (n < 0) break
                require(out.size() + n <= MAX_SIZE_BYTES) { "备份文件超过 2MB 上限" }
                out.write(buf, 0, n)
            }
            return decode(out.toByteArray().toString(Charsets.UTF_8))
        }

        fun decode(raw: String): MjuBackup {
            val bytes = raw.toByteArray(Charsets.UTF_8)
            require(bytes.size <= MAX_SIZE_BYTES) { "备份文件超过 2MB 上限" }
            val data = json.decodeFromString(serializer(), raw)
            require(data.format == FORMAT) { "备份格式不匹配" }
            require(data.version == VERSION) { "不支持的备份版本：${data.version}" }
            require(data.semesters.size <= 60) { "学期数量超出上限" }
            require(data.manualCourses.size <= 400) { "手动课程数量超出上限" }
            require(data.notes.size <= 2000) { "笔记数量超出上限" }
            require(data.semesters.distinctBy { it.xnm to it.term }.size == data.semesters.size) {
                "备份内存在重复学期"
            }

            data.semesters.forEach { sem ->
                require(sem.xnm in 2000..2099 && sem.term in 1..3) { "学期范围无效" }
                require(sem.importedWeekCount in 0..40) { "周数范围无效" }
                sem.firstWeekMonday?.let { millis ->
                    val year = java.time.Instant.ofEpochMilli(millis)
                        .atZone(TermCalculator.campusZone).toLocalDate().year
                    require(year in 2000..2101) { "开学日期范围无效" }
                }
                require(sem.courses.size <= 400) { "单学期课程数超出上限" }
                sem.courses.forEach { validateCourse(it) }
                require(sem.practiceCourses.size <= 100) { "实践课数量超出上限" }
                sem.practiceCourses.forEach { pc ->
                    require(pc.name.isNotBlank() && pc.name.length <= 160) { "实践课名称无效" }
                    require(pc.teacher.length <= 160 && pc.weeksText.length <= 160) { "实践课字段过长" }
                }
            }
            data.manualCourses.forEach { validateCourse(it) }
            data.notes.forEach { n ->
                require(n.title.length <= 200 && n.courseName.length <= 160 && n.content.length <= 20_000) {
                    "笔记字段过长"
                }
            }
            return data
        }

        private fun validateCourse(c: Course) {
            require(c.name.isNotBlank() && c.name.length <= 160) { "课程名无效" }
            require(c.location.length <= 160 && c.teacher.length <= 160 && c.campus.length <= 160) {
                "课程字段过长"
            }
            require(c.dayOfWeek in 1..7 && c.startPeriod in 1..20 && c.endPeriod in c.startPeriod..20) {
                "课程节次/星期无效"
            }
            val parsedWeeks = Weeks.parse(c.weeks)
            if (c.weeks.isNotBlank() && parsedWeeks.isNotEmpty()) {
                require(parsedWeeks.all { it in 1..40 }) { "课程周次范围无效" }
            }
        }
    }
}
