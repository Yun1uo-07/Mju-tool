package com.mju.campus.feature.study

import android.app.Application
import com.mju.campus.data.AppRepository
import com.mju.campus.data.CxCourse
import com.mju.campus.data.CxExam
import com.mju.campus.data.CxQuestion
import com.mju.campus.data.CxWork
import com.mju.campus.data.SecureStore
import com.mju.campus.data.chaoxing.ChaoxingStudyClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class QuestionBank(
    private val app: Application,
    private val repo: AppRepository,
    private val scope: CoroutineScope
) {
    val cxQuestions: StateFlow<List<CxQuestion>> =
        repo.cxQuestions.stateIn(scope, SharingStarted.WhileSubscribed(30_000), emptyList())

    /**
     * 错题本：按「答卷」收题。
     *
     * 之前的实现只调官方错题集（`wrong-collection`），那个接口给的是题库视角的题，
     * 不告诉你来自哪次作业/考试，而且经常不同步测验。
     * 现在改成扫所有已批作业 + 已结束考试，逐份拉 `reVersionPaperMarkContentNew`，
     * 只留答错的题，并带上「哪门课 / 哪次作业或考试 / 第几题 / 分值」。
     */
    fun syncWrongBook(onDone: (Boolean, String) -> Unit) {
        scope.launch {
            val outcome = withContext(Dispatchers.IO) {
                runCatching {
                    val cookie = SecureStore.decrypt(repo.cxCookie.first())
                    if (cookie.isBlank()) error("还没有学习通会话：请先到「通知」页登录一次")
                    val client = ChaoxingStudyClient()
                    val courses = repo.cxCourses.first()
                    val works = repo.cxWorks.first()
                    val exams = repo.cxExams.first()
                    val papers = ArrayList<PaperRef>()
                    val seenPaperUrls = HashSet<String>()

                    // 1. 作业答卷：不再因为列表 URL 缺 answerId 就直接跳过，允许对已完成/已过期作业跟随 302 补拿答卷
                    for (w in works) {
                        if (w.url.isBlank()) continue
                        val hasDirectId = queryOf(w.url, "answerId").isNotBlank() ||
                            queryOf(w.url, "id").isNotBlank() ||
                            w.url.contains("/work/view", ignoreCase = true)
                        if (!hasDirectId && !w.done && w.state != 3) continue
                        val course = CxCourse(w.courseId, w.classId, w.cpi, w.courseName)
                        val resolvedUrl = client.resolveWorkPaperUrl(cookie, w.url)
                        if (resolvedUrl.isBlank() || !seenPaperUrls.add(resolvedUrl)) continue
                        papers.add(PaperRef(course, resolvedUrl, w.title, "work", w.deadline))
                    }

                    // 2. 考试答卷：按课程取本课 openc，跟随 transfer 落地页拿真 examAnswerId
                    val opencByCourse = HashMap<String, String>()
                    for (e in exams) {
                        if (e.url.isBlank()) continue
                        val openc = opencByCourse.getOrPut(e.courseId) {
                            runCatching {
                                client.fetchToken(
                                    cookie,
                                    CxCourse(e.courseId, e.classId, e.cpi, e.courseName)
                                ).openc
                            }.getOrDefault("")
                        }
                        val paperUrl = client.resolveExamPaperUrl(cookie, e.url, openc) ?: continue
                        if (!seenPaperUrls.add(paperUrl)) continue
                        val course = CxCourse(e.courseId, e.classId, e.cpi, e.courseName)
                        papers.add(PaperRef(course, paperUrl, e.title, "exam", e.timeText))
                    }

                    // 3. 官方错题集：补齐未在作业/考试列表中出现的章节测验与课程错题
                    val officialCourses = LinkedHashMap<String, CxCourse>().apply {
                        courses.forEach { put(it.key, it) }
                        works.forEach { w ->
                            val c = CxCourse(w.courseId, w.classId, w.cpi, w.courseName)
                            if (c.courseId.isNotBlank() && c.classId.isNotBlank()) putIfAbsent(c.key, c)
                        }
                        exams.forEach { e ->
                            val c = CxCourse(e.courseId, e.classId, e.cpi, e.courseName)
                            if (c.courseId.isNotBlank() && c.classId.isNotBlank()) putIfAbsent(c.key, c)
                        }
                    }.values.toList()

                    if (papers.isEmpty() && officialCourses.isEmpty()) {
                        error("没有可复盘的课程、作业或考试：先点「同步」拉一次课程，再收错题")
                    }

                    val paperAcc = java.util.Collections.synchronizedList(ArrayList<CxQuestion>())
                    val officialAcc = java.util.Collections.synchronizedList(ArrayList<CxQuestion>())
                    val total = java.util.concurrent.atomic.AtomicInteger(0)
                    val failed = java.util.concurrent.atomic.AtomicInteger(0)
                    val dump = java.util.concurrent.atomic.AtomicReference("")

                    coroutineScope {
                        papers.chunked(3).forEach { group ->
                            group.map { p ->
                                async(Dispatchers.IO) {
                                    runCatching {
                                        val qs = client.fetchPaperByUrl(
                                            cookie = cookie,
                                            url = p.url,
                                            course = p.course,
                                            sourceTitle = p.title,
                                            sourceKind = p.kind,
                                            sourceTime = p.time
                                        )
                                        total.addAndGet(qs.size)
                                        // 命中错/半对标记或得分低于满分即收（含无标准答案的错题/主观题）
                                        paperAcc.addAll(qs.filter { it.isWrongOrDeducted })
                                        val needsDump = qs.isEmpty() ||
                                            qs.all { it.myAnswer.isBlank() && it.rightAnswer.isBlank() && it.earnedScore.isBlank() }
                                        if (needsDump && dump.get().isBlank()) {
                                            val html = runCatching { client.rawHtml(cookie, p.url) }
                                                .getOrDefault("")
                                            if (html.isNotBlank()) dump.set(savePaperDump(p.title, p.url, html))
                                        }
                                    }.onFailure { failed.incrementAndGet() }
                                }
                            }.awaitAll()
                        }

                        officialCourses.chunked(3).forEach { group ->
                            group.map { c ->
                                async(Dispatchers.IO) {
                                    runCatching {
                                        val qs = client.fetchAllWrongQuestionsForCourse(cookie, c)
                                        total.addAndGet(qs.size)
                                        officialAcc.addAll(qs)
                                    }
                                }
                            }.awaitAll()
                        }
                    }

                    // 合并去重：优先保留带答卷出处/分值的答卷错题，再用官方错题集补漏
                    val merged = LinkedHashMap<String, CxQuestion>()
                    fun dedupKey(q: CxQuestion): String =
                        "${q.courseId}|${q.title.replace(Regex("""\s+"""), "").take(72)}"
                    paperAcc.forEach { q -> merged[dedupKey(q)] = q }
                    officialAcc.forEach { q ->
                        val k = dedupKey(q)
                        val existing = merged[k]
                        if (existing == null) {
                            merged[k] = q
                        } else if (existing.rightAnswer.isBlank() && q.rightAnswer.isNotBlank()) {
                            merged[k] = existing.copy(
                                rightAnswer = q.rightAnswer,
                                analysis = existing.analysis.ifBlank { q.analysis }
                            )
                        }
                    }
                    val finalList = merged.values.toList()
                    repo.replaceCxQuestions(finalList)
                    val noStd = finalList.count { !it.hasStandardAnswer }
                    WrongReport(
                        papers = papers.size,
                        officialCourses = officialCourses.size,
                        questions = total.get(),
                        wrong = finalList.size,
                        noStdCount = noStd,
                        failed = failed.get(),
                        dumpPath = dump.get()
                    )
                }
            }
            val r = outcome.getOrNull()
            if (r == null) {
                onDone(false, outcome.exceptionOrNull()?.message ?: "错题同步失败")
            } else {
                val base = "扫了 ${r.papers} 份答卷 + ${r.officialCourses} 门课错题集 · 收 ${r.wrong} 道错题" +
                    (if (r.noStdCount > 0) "（含无标答 ${r.noStdCount} 道）" else "") +
                    (if (r.failed > 0) " · 失败 ${r.failed}" else "")
                val tail = if (r.wrong == 0 && r.papers > 0 && r.dumpPath.isNotBlank()) {
                    "（没收到错题，已存诊断页：${r.dumpPath}）"
                } else ""
                onDone(true, base + tail)
            }
        }
    }

    private data class PaperRef(
        val course: CxCourse,
        val url: String,
        val title: String,
        val kind: String,
        val time: String
    )

    private data class WrongReport(
        val papers: Int,
        val officialCourses: Int,
        val questions: Int,
        val wrong: Int,
        val noStdCount: Int,
        val failed: Int,
        val dumpPath: String
    )

    /** 解析不出题时把原始页面存到 App 外部目录，方便用户回传结构。 */
    private fun savePaperDump(title: String, url: String, html: String): String = runCatching {
        val dir = app.getExternalFilesDir("debug") ?: return ""
        dir.mkdirs()
        val safe = title.replace(Regex("""[\\/:*?"<>|]"""), "_").take(24).ifBlank { "paper" }
        val stamp = System.currentTimeMillis()
        val file = java.io.File(dir, "paper_${safe}_$stamp.html")
        file.writeText(html)
        java.io.File(dir, "paper_${safe}_$stamp.url.txt").writeText(url)
        file.absolutePath
    }.getOrDefault("")

    /**
     * 从一份已批作业 / 答卷里补收错题（官方错题集有时不同步测验）。
     * `answerId` / `examId` 从作业直达链接的参数里取。
     */
    fun syncPaperQuestions(work: CxWork, onDone: (Boolean, String) -> Unit) {
        scope.launch {
            val outcome = withContext(Dispatchers.IO) {
                runCatching {
                    val cookie = SecureStore.decrypt(repo.cxCookie.first())
                    if (cookie.isBlank()) error("还没有学习通会话")
                    val course = CxCourse(
                        courseId = work.courseId,
                        classId = work.classId,
                        cpi = work.cpi,
                        name = work.courseName
                    )
                    val client = ChaoxingStudyClient()
                    val answerId = queryOf(work.url, "answerId").ifBlank { queryOf(work.url, "id") }
                    val examId = queryOf(work.url, "examId")
                    val url = when {
                        work.url.isNotBlank() -> client.resolveWorkPaperUrl(cookie, work.url)
                        answerId.isNotBlank() -> client.paperUrl(course, answerId, examId)
                        else -> ""
                    }
                    if (url.isBlank()) error("这条记录里没有可解析的答卷链接，请点「打开」查看网页")
                    val questions = client.fetchPaperByUrl(
                        cookie = cookie,
                        url = url,
                        course = course,
                        sourceTitle = work.title,
                        sourceKind = "work",
                        sourceTime = work.deadline
                    )
                    if (questions.isEmpty()) error("答卷里没有解析出题目（可能老师未开放查看或需网页登录）")
                    val wrongOnly = questions.filter { it.isWrongOrDeducted }.ifEmpty { questions }
                    val existing = repo.cxQuestions.first().filterNot { q -> wrongOnly.any { it.id == q.id } }
                    repo.replaceCxQuestions(existing + wrongOnly)
                    wrongOnly.size to questions.size
                }
            }
            val res = outcome.getOrNull()
            if (res == null) onDone(false, outcome.exceptionOrNull()?.message ?: "复盘失败")
            else onDone(true, "解析 ${res.second} 题 · 收录 ${res.first} 题进错题本")
        }
    }

    /** 已结束 / 已批阅的考试：补拿本课 openc + 跟随 302 解析答卷，把错题/扣分题收进错题本。 */
    fun syncPaperForExam(exam: CxExam, onDone: (Boolean, String) -> Unit) {
        scope.launch {
            val outcome = withContext(Dispatchers.IO) {
                runCatching {
                    val cookie = SecureStore.decrypt(repo.cxCookie.first())
                    if (cookie.isBlank()) error("还没有学习通会话")
                    val course = CxCourse(
                        courseId = exam.courseId,
                        classId = exam.classId,
                        cpi = exam.cpi,
                        name = exam.courseName
                    )
                    val client = ChaoxingStudyClient()
                    val openc = runCatching { client.fetchToken(cookie, course).openc }.getOrDefault("")
                    val resolvedUrl = client.resolveExamPaperUrl(cookie, exam.url, openc)
                    val questions = if (!resolvedUrl.isNullOrBlank()) {
                        client.fetchPaperByUrl(
                            cookie = cookie,
                            url = resolvedUrl,
                            course = course,
                            sourceTitle = exam.title,
                            sourceKind = "exam",
                            sourceTime = exam.timeText
                        )
                    } else {
                        val answerId = queryOf(exam.url, "examAnswerId")
                            .ifBlank { queryOf(exam.url, "answerId") }
                            .ifBlank { queryOf(exam.url, "id") }
                        val examId = queryOf(exam.url, "examId").ifBlank { answerId }
                        if (answerId.isBlank()) error("这场考试未开放答卷查看或缺少答卷 id，请点「打开」看网页")
                        client.fetchPaperQuestions(
                            cookie = cookie,
                            course = course,
                            answerId = answerId,
                            examId = examId,
                            openc = openc,
                            sourceTitle = exam.title,
                            sourceKind = "exam",
                            sourceTime = exam.timeText
                        )
                    }
                    if (questions.isEmpty()) error("答卷里没有解析出题目（可能学校设置了禁止查看答卷）")
                    val wrongOnly = questions.filter { it.isWrongOrDeducted }.ifEmpty { questions }
                    val existing = repo.cxQuestions.first().filterNot { q -> wrongOnly.any { it.id == q.id } }
                    repo.replaceCxQuestions(existing + wrongOnly)
                    wrongOnly.size to questions.size
                }
            }
            val res = outcome.getOrNull()
            if (res == null) onDone(false, outcome.exceptionOrNull()?.message ?: "复盘失败")
            else onDone(true, "解析 ${res.second} 题 · 收录 ${res.first} 题进错题本")
        }
    }

    /** 本地「已掌握 / 仍需复习」。 */
    fun setQuestionMastered(id: String, mastered: Boolean) {
        scope.launch { repo.setQuestionMastered(id, mastered) }
    }

    fun saveQuestionNote(id: String, note: String) {
        scope.launch { repo.saveQuestionNote(id, note) }
    }

    private fun queryOf(url: String, key: String): String {
        val q = url.substringAfter('?', "")
        if (q.isBlank()) return ""
        return q.split('&').firstOrNull { it.substringBefore('=') == key }?.substringAfter('=', "")
            .orEmpty()
    }
}
