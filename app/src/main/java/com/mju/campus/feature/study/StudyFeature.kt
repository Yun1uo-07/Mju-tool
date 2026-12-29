package com.mju.campus.feature.study

import com.mju.campus.data.AppRepository
import com.mju.campus.data.CxCourse
import com.mju.campus.data.CxExam
import com.mju.campus.data.CxWork
import com.mju.campus.data.SecureStore
import com.mju.campus.data.SignTask
import com.mju.campus.data.chaoxing.ChaoxingClient
import com.mju.campus.data.chaoxing.ChaoxingLoginClient
import com.mju.campus.data.chaoxing.ChaoxingLoginResult
import com.mju.campus.data.chaoxing.ChaoxingStudyClient
import com.mju.campus.data.chaoxing.CxExamMerge
import com.mju.campus.data.chaoxing.SavedChaoxingPassword
import com.mju.campus.data.chaoxing.SignClient
import java.time.Year
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class StudyFeature(
    private val repo: AppRepository,
    private val scope: CoroutineScope
) {
    val cxNotices = repo.cxNotices.stateIn(scope, SharingStarted.WhileSubscribed(5_000), emptyList())
    // 通知页只读会话是否存在。需要验证或恢复时才访问密钥库。
    val hasSession: StateFlow<Boolean> = repo.cxCookie
        .map { it.isNotBlank() }
        .stateIn(scope, SharingStarted.WhileSubscribed(5_000), false)
    val connected: StateFlow<Boolean> = repo.cxCookie
        .map { encrypted -> runCatching { SecureStore.decrypt(encrypted).isNotBlank() }.getOrDefault(false) }
        .flowOn(Dispatchers.IO)
        .stateIn(scope, SharingStarted.WhileSubscribed(5_000), false)
    val signTasks: StateFlow<List<SignTask>> =
        repo.signTasks.stateIn(scope, SharingStarted.WhileSubscribed(30_000), emptyList())
    val cxCourses: StateFlow<List<CxCourse>> =
        repo.cxCourses.stateIn(scope, SharingStarted.WhileSubscribed(30_000), emptyList())
    val cxWorks: StateFlow<List<CxWork>> =
        repo.cxWorks.stateIn(scope, SharingStarted.WhileSubscribed(30_000), emptyList())
    val examItems: StateFlow<List<CxExam>> = combine(repo.cxExams, repo.cxNotices) { exams, notices ->
        CxExamMerge.merge(exams, notices)
    }.flowOn(Dispatchers.Default).stateIn(scope, SharingStarted.WhileSubscribed(30_000), emptyList())

    val cxStudyLastSync: StateFlow<Long> =
        repo.cxStudyLastSync.stateIn(scope, SharingStarted.WhileSubscribed(5_000), 0L)

    fun markNoticeRead(id: String, read: Boolean = true) = scope.launch { repo.markNoticeRead(id, read) }
    fun markNoticeDone(id: String, done: Boolean = true) = scope.launch { repo.markNoticeDone(id, done) }
    fun markAllNoticesRead() = scope.launch { repo.markAllNoticesRead() }

    /** 官方登录与通知列表是独立结果。无通知的用户也可以进入课程和作业。 */
    suspend fun acceptLogin(notice: String, main: String): Boolean = withContext(Dispatchers.IO) {
        val merged = StudySession.merge(notice, main)
        if (!StudySession.hasLogin(merged)) return@withContext false
        try {
            repo.saveCxCookie(SecureStore.encrypt(merged))
            true
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            false
        }
    }

    fun syncChaoxing(onDone: (Boolean, String) -> Unit) {
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                try {
                    val encrypted = repo.cxCookie.first()
                    val cookie = SecureStore.decrypt(encrypted)
                    if (cookie.isBlank()) return@withContext false to "请重新登录学习通"
                    val list = ChaoxingClient().fetchNotices(cookie, Year.now().toString())
                    when {
                        encrypted != repo.cxCookie.first() -> false to "登录账号已变更，请重新同步"
                        list.isEmpty() -> false to "本年度未获取到通知，上次记录已保留"
                        else -> {
                            repo.replaceCxNotices(list)
                            true to "同步成功，共 ${list.size} 条通知"
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    false to "通知同步失败，请检查网络或重新登录"
                }
            }
            onDone(result.first, result.second)
        }
    }

    /** 学习通原生直连登录（AES-128-CBC 协议），成功后保存加密会话与可选记住密码。 */
    fun loginChaoxingNative(
        phone: String,
        password: String,
        rememberPassword: Boolean,
        onDone: (ok: Boolean, msg: String, suggestWeb: Boolean) -> Unit
    ) {
        scope.launch {
            val res = withContext(Dispatchers.IO) {
                ChaoxingLoginClient().login(phone, password)
            }
            when (res) {
                is ChaoxingLoginResult.Success -> {
                    withContext(Dispatchers.IO) {
                        repo.saveCxCookie(SecureStore.encrypt(res.cookie))
                        if (rememberPassword) {
                            val raw = kotlinx.serialization.json.Json.encodeToString(
                                SavedChaoxingPassword.serializer(),
                                SavedChaoxingPassword(res.phone, password)
                            )
                            repo.saveCxSavedPwdEnc(SecureStore.encrypt(raw))
                        } else {
                            repo.saveCxSavedPwdEnc("")
                        }
                    }
                    onDone(true, "学习通登录成功", false)
                }
                is ChaoxingLoginResult.Failure -> {
                    onDone(false, res.message, res.suggestWebFallback)
                }
            }
        }
    }

    /** 读取本机加密记住的学习通账号密码（用于原生登录弹窗自动回填）。 */
    suspend fun loadSavedChaoxingLogin(): SavedChaoxingPassword? = withContext(Dispatchers.IO) {
        runCatching {
            val enc = repo.cxSavedPwdEnc.first()
            if (enc.isBlank()) return@runCatching null
            val raw = SecureStore.decrypt(enc)
            if (raw.isBlank()) return@runCatching null
            kotlinx.serialization.json.Json.decodeFromString(SavedChaoxingPassword.serializer(), raw)
        }.getOrNull()
    }

    /** 学习通签到：拉取待签到活动列表并入库。 */
    fun syncSignTasks(onDone: (Boolean, String) -> Unit) {
        scope.launch {
            val outcome = withContext(Dispatchers.IO) {
                runCatching {
                    val enc = repo.cxCookie.first()
                    val cookie = SecureStore.decrypt(enc)
                    if (cookie.isBlank()) error("还没有学习通会话：请先到「通知」页登录一次")
                    SignClient().fetchSignTasks(cookie)
                }
            }
            val list = outcome.getOrNull()
            if (list == null) {
                onDone(false, outcome.exceptionOrNull()?.message ?: "拉取签到列表失败")
            } else {
                repo.replaceSignTasks(list)
                val pending = list.count { it.state == 0 }
                onDone(true, "共 ${list.size} 个签到活动，其中 $pending 个待签到")
            }
        }
    }

    /** 与客户端请求共用解析规则。网页返回未知内容时保留上次活动。 */
    fun importSignTasks(json: String, onDone: (Boolean, String) -> Unit) {
        scope.launch {
            val list = withContext(Dispatchers.Default) { SignClient().parseSignTasks(json) }
            if (list.isEmpty()) {
                onDone(false, "网页未读到签到活动，已保留已有记录")
            } else {
                repo.replaceSignTasks(list)
                onDone(true, "共 ${list.size} 个签到，待签到 ${list.count { it.state == 0 }} 个")
            }
        }
    }

    /** 执行普通签到 / 签到码签到。 */
    fun doSign(activeId: String, courseId: String, classId: String, signCode: String, onDone: (Boolean, String) -> Unit) {
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val enc = repo.cxCookie.first()
                    val cookie = SecureStore.decrypt(enc)
                    if (cookie.isBlank()) error("还没有学习通会话：请先到「通知」页登录一次")
                    SignClient().doSign(cookie, activeId, courseId, classId, signCode)
                }
            }
            val ok = result.getOrNull() == true
            if (ok) {
                // 本地状态改成已签到
                val tasks = repo.signTasks.first().map {
                    if (it.activeId == activeId) it.copy(state = 1) else it
                }
                repo.replaceSignTasks(tasks)
                onDone(true, "签到成功")
            } else {
                onDone(false, result.exceptionOrNull()?.message ?: "签到失败：可能需要定位 / 手势 / 扫码，请用网页版完成")
            }
        }
    }

    /**
     * 定位签到：把真实经纬度直传 `stuSignajax`。
     *
     * 老师若额外开了拍照 / 人脸二次校验，接口会返回失败，这时上层会退化成
     * 打开该活动自带的 url（WebView 里相机可用），不会卡在这里。
     */
    fun signWithLocation(
        task: SignTask,
        latitude: Double,
        longitude: Double,
        address: String,
        onDone: (Boolean, String) -> Unit
    ) {
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val cookie = SecureStore.decrypt(repo.cxCookie.first())
                    if (cookie.isBlank()) error("还没有学习通会话：请先到「通知」页登录一次")
                    SignClient().doSign(
                        cookie = cookie,
                        activeId = task.activeId,
                        courseId = task.courseId,
                        classId = task.classId,
                        signCode = "",
                        latitude = latitude,
                        longitude = longitude,
                        address = address,
                        enc = task.enc
                    )
                }
            }
            val ok = result.getOrNull() == true
            if (ok) {
                val tasks = repo.signTasks.first().map { if (it.activeId == task.activeId) it.copy(state = 1) else it }
                repo.replaceSignTasks(tasks)
                onDone(true, "定位签到成功")
            } else {
                onDone(false, result.exceptionOrNull()?.message ?: "定位签到被拒：可能需要拍照/人脸，已为你打开网页版")
            }
        }
    }

    /** 扫码签到的提交地址（由 WebView 带着会话打开）。 */
    fun qrSignUrl(scanned: String, onDone: (String?) -> Unit) {
        scope.launch {
            val url = withContext(Dispatchers.IO) {
                runCatching {
                    val cookie = SecureStore.decrypt(repo.cxCookie.first())
                    if (cookie.isBlank()) error("还没有学习通会话")
                    SignClient().qrSignUrl(cookie, scanned)
                }.getOrNull()
            }
            onDone(url)
        }
    }

    /**
     * 课程 / 作业 / 考试全量同步。
     *
     * 课程列表 → 每门课拿令牌 → 作业 + 考试。四门一批并发，
     * 全局 client 已经按主机 300ms 节流，这里只控制并发度。
     */
    fun syncChaoxingStudy(onDone: (Boolean, String) -> Unit) {
        scope.launch {
            val outcome = withContext(Dispatchers.IO) {
                runCatching {
                    val cookie = SecureStore.decrypt(repo.cxCookie.first())
                    if (cookie.isBlank()) error("还没有学习通会话：请先到「通知」页登录一次")
                    val client = ChaoxingStudyClient()
                    val courses = client.fetchCourses(cookie)
                    if (courses.isEmpty()) error("没有拉到课程，可能会话已失效")
                    val works = java.util.Collections.synchronizedList(ArrayList<CxWork>())
                    val exams = java.util.Collections.synchronizedList(ArrayList<CxExam>())
                    coroutineScope {
                        courses.chunked(4).forEach { group ->
                            group.map { c ->
                                async(Dispatchers.IO) {
                                    runCatching {
                                        val token = client.fetchToken(cookie, c)
                                        works.addAll(client.fetchWorks(cookie, c, token))
                                        exams.addAll(client.fetchExams(cookie, c, token))
                                    }
                                }
                            }.awaitAll()
                        }
                    }
                    val nameById = courses.associate { it.courseId to it.name }
                    val centerExams = runCatching { client.fetchExamCenter(cookie) }
                        .getOrDefault(emptyList())
                        .map { e ->
                            e.copy(courseName = e.courseName.ifBlank { nameById[e.courseId].orEmpty() })
                        }
                    repo.replaceCxStudy(
                        courses,
                        works.toList(),
                        // 课程页里的考试 + 考试中心的全量考试（含已结束、跨课程）
                        (exams.toList() + centerExams)
                            .distinctBy { "${it.courseId}|${it.title}|${it.timeText}" }
                    )
                    Triple(courses.size, works.size, exams.size)
                }
            }
            val t = outcome.getOrNull()
            if (t == null) {
                onDone(false, outcome.exceptionOrNull()?.message ?: "同步失败")
            } else {
                val pending = repo.cxWorks.first().count { !it.done }
                onDone(true, "${t.first} 门课 · 作业 ${t.second} 条（未完成 $pending）· 考试 ${t.third} 条")
            }
        }
    }
}
