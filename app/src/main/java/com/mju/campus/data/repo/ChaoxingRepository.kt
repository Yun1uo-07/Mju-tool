package com.mju.campus.data.repo

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import com.mju.campus.data.ChaoxingNotice
import com.mju.campus.data.CxCourse
import com.mju.campus.data.CxExam
import com.mju.campus.data.CxQuestion
import com.mju.campus.data.CxWork
import com.mju.campus.data.SecurePrefsStore
import com.mju.campus.data.SignTask
import com.mju.campus.data.ai.AiSolverConfig
import com.mju.sdk.chaoxing.ChaoxingStudyClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString

/** 学习通通知、签到、学习任务、错题本与 AI 解题配置存储。 */
internal class ChaoxingRepository(
    private val store: DataStore<Preferences>,
    private val secure: SecurePrefsStore
) {
    private val json = RepoJson.instance

    val cxNotices: Flow<List<ChaoxingNotice>> = store.data
        .map { it[RepoKeys.CX_NOTICES] }
        .distinctUntilChanged()
        .map { raw ->
            raw?.let { runCatching { json.decodeFromString<List<ChaoxingNotice>>(it) }.getOrDefault(emptyList()) }
                ?: emptyList()
        }
        .flowOn(Dispatchers.Default)

    val cxCookie: Flow<String> = secure.cxCookieEnc
    val cxSavedPwdEnc: Flow<String> = secure.cxSavedPwdEnc

    val signTasks: Flow<List<SignTask>> = store.data
        .map { it[RepoKeys.CX_SIGN_TASKS] }
        .distinctUntilChanged()
        .map { raw ->
            raw?.let { runCatching { json.decodeFromString<List<SignTask>>(it) }.getOrDefault(emptyList()) }
                ?: emptyList()
        }
        .flowOn(Dispatchers.Default)

    val cxCourses: Flow<List<CxCourse>> = store.data
        .map { it[RepoKeys.CX_COURSES] }
        .distinctUntilChanged()
        .map { raw ->
            raw?.let { runCatching { json.decodeFromString<List<CxCourse>>(it) }.getOrDefault(emptyList()) }
                ?: emptyList()
        }
        .flowOn(Dispatchers.Default)

    val cxWorks: Flow<List<CxWork>> = store.data
        .map { it[RepoKeys.CX_WORKS] }
        .distinctUntilChanged()
        .map { raw ->
            raw?.let { runCatching { json.decodeFromString<List<CxWork>>(it) }.getOrDefault(emptyList()) }
                ?: emptyList()
        }
        .flowOn(Dispatchers.Default)

    val cxExams: Flow<List<CxExam>> = store.data
        .map { it[RepoKeys.CX_EXAMS] }
        .distinctUntilChanged()
        .map { raw ->
            raw?.let { runCatching { json.decodeFromString<List<CxExam>>(it) }.getOrDefault(emptyList()) }
                ?: emptyList()
        }
        .flowOn(Dispatchers.Default)

    val cxQuestions: Flow<List<CxQuestion>> = store.data
        .map { it[RepoKeys.CX_QUESTIONS] }
        .distinctUntilChanged()
        .map { raw ->
            raw?.let {
                runCatching {
                    json.decodeFromString<List<CxQuestion>>(it).map { q ->
                        val cleanAnalysis = ChaoxingStudyClient.sanitizeTextField(q.analysis)
                        val cleanMy = ChaoxingStudyClient.sanitizeTextField(q.myAnswer)
                        val cleanRight = ChaoxingStudyClient.sanitizeTextField(q.rightAnswer)
                        if (cleanAnalysis == q.analysis && cleanMy == q.myAnswer && cleanRight == q.rightAnswer) {
                            q
                        } else {
                            q.copy(analysis = cleanAnalysis, myAnswer = cleanMy, rightAnswer = cleanRight)
                        }
                    }
                }.getOrDefault(emptyList())
            } ?: emptyList()
        }
        .flowOn(Dispatchers.Default)

    val cxStudyLastSync: Flow<Long> = store.data.map { p -> p[RepoKeys.CX_STUDY_LAST_SYNC] ?: 0L }

    val aiConfig: Flow<AiSolverConfig> = combine(
        store.data.map { it[RepoKeys.AI_CONFIG_JSON] }.distinctUntilChanged(),
        secure.aiApiKeyEnc.distinctUntilChanged()
    ) { raw, keyEnc ->
        val cfg = raw?.let {
            runCatching { json.decodeFromString<AiSolverConfig>(it).normalized() }.getOrNull()
        } ?: AiSolverConfig()
        cfg.copy(hasApiKey = keyEnc.isNotBlank())
    }.flowOn(Dispatchers.Default)

    val aiApiKeyEnc: Flow<String> = secure.aiApiKeyEnc

    suspend fun replaceCxNotices(list: List<ChaoxingNotice>) {
        store.edit { p ->
            val old = decodeNotices(p).associateBy { it.id }
            val merged = list.map { n ->
                val prev = old[n.id]
                if (prev == null) n else n.copy(read = prev.read, done = prev.done)
            }
            p[RepoKeys.CX_NOTICES] = json.encodeToString<List<ChaoxingNotice>>(merged)
        }
    }

    suspend fun markNoticeRead(id: String, read: Boolean = true) {
        store.edit { p ->
            val list = decodeNotices(p).map { if (it.id == id) it.copy(read = read) else it }
            p[RepoKeys.CX_NOTICES] = json.encodeToString<List<ChaoxingNotice>>(list)
        }
    }

    suspend fun markNoticeDone(id: String, done: Boolean = true) {
        store.edit { p ->
            val list = decodeNotices(p).map {
                if (it.id == id) it.copy(done = done, read = if (done) true else it.read) else it
            }
            p[RepoKeys.CX_NOTICES] = json.encodeToString<List<ChaoxingNotice>>(list)
        }
    }

    suspend fun markAllNoticesRead() {
        store.edit { p ->
            val list = decodeNotices(p).map { it.copy(read = true) }
            p[RepoKeys.CX_NOTICES] = json.encodeToString<List<ChaoxingNotice>>(list)
        }
    }

    suspend fun saveCxCookie(cookieEnc: String) {
        secure.saveCxCookie(cookieEnc)
    }

    suspend fun saveCxSavedPwdEnc(enc: String) {
        secure.saveCxSavedPwd(enc)
    }

    suspend fun replaceSignTasks(list: List<SignTask>) {
        store.edit { p ->
            p[RepoKeys.CX_SIGN_TASKS] = json.encodeToString<List<SignTask>>(list)
        }
    }

    suspend fun replaceCxStudy(courses: List<CxCourse>, works: List<CxWork>, exams: List<CxExam>) {
        store.edit { p ->
            p[RepoKeys.CX_COURSES] = json.encodeToString<List<CxCourse>>(courses)
            p[RepoKeys.CX_WORKS] = json.encodeToString<List<CxWork>>(works)
            p[RepoKeys.CX_EXAMS] = json.encodeToString<List<CxExam>>(exams)
            p[RepoKeys.CX_STUDY_LAST_SYNC] = System.currentTimeMillis()
        }
    }

    suspend fun replaceCxQuestions(list: List<CxQuestion>) {
        store.edit { p ->
            val old = p[RepoKeys.CX_QUESTIONS]?.let {
                runCatching { json.decodeFromString<List<CxQuestion>>(it) }.getOrDefault(emptyList())
            } ?: emptyList()
            val oldById = old.associateBy { it.id }
            val oldByStem = old.associateBy { q ->
                "${q.courseId}|${q.title.replace(Regex("""\s+"""), "").take(64)}"
            }
            val merged = list.map { item ->
                val prev = oldById[item.id]
                    ?: oldByStem["${item.courseId}|${item.title.replace(Regex("""\s+"""), "").take(64)}"]
                if (prev == null) item
                else item.copy(
                    mastered = item.mastered || prev.mastered,
                    aiAnswer = item.aiAnswer.ifBlank { prev.aiAnswer },
                    aiModel = item.aiModel.ifBlank { prev.aiModel },
                    userNote = item.userNote.ifBlank { prev.userNote }
                )
            }
            p[RepoKeys.CX_QUESTIONS] = json.encodeToString<List<CxQuestion>>(merged)
        }
    }

    suspend fun setQuestionMastered(id: String, mastered: Boolean) {
        updateQuestion(id) { it.copy(mastered = mastered) }
    }

    suspend fun cleanDirtyCxQuestionsOnDisk() {
        store.edit { p ->
            val raw = p[RepoKeys.CX_QUESTIONS] ?: return@edit
            val decoded = runCatching { json.decodeFromString<List<CxQuestion>>(raw) }.getOrNull() ?: return@edit
            var changed = false
            val cleaned = decoded.map { q ->
                val a = ChaoxingStudyClient.sanitizeTextField(q.analysis)
                val m = ChaoxingStudyClient.sanitizeTextField(q.myAnswer)
                val r = ChaoxingStudyClient.sanitizeTextField(q.rightAnswer)
                if (a == q.analysis && m == q.myAnswer && r == q.rightAnswer) {
                    q
                } else {
                    changed = true
                    q.copy(analysis = a, myAnswer = m, rightAnswer = r)
                }
            }
            if (changed) {
                p[RepoKeys.CX_QUESTIONS] = json.encodeToString<List<CxQuestion>>(cleaned)
            }
        }
    }

    suspend fun saveQuestionAiAnswer(id: String, aiAnswer: String, aiModel: String) {
        updateQuestion(id) { it.copy(aiAnswer = aiAnswer, aiModel = aiModel) }
    }

    suspend fun saveQuestionNote(id: String, note: String) {
        updateQuestion(id) { it.copy(userNote = note.trim()) }
    }

    private suspend fun updateQuestion(id: String, transform: (CxQuestion) -> CxQuestion) {
        store.edit { p ->
            val list = p[RepoKeys.CX_QUESTIONS]?.let {
                runCatching { json.decodeFromString<List<CxQuestion>>(it) }.getOrDefault(emptyList())
            } ?: emptyList()
            p[RepoKeys.CX_QUESTIONS] = json.encodeToString<List<CxQuestion>>(
                list.map { if (it.id == id) transform(it) else it }
            )
        }
    }

    suspend fun saveAiConfig(config: AiSolverConfig, newApiKeyEnc: String? = null) {
        val clean = config.normalized().copy(hasApiKey = false)
        store.edit { p ->
            p[RepoKeys.AI_CONFIG_JSON] = json.encodeToString(clean)
        }
        if (newApiKeyEnc != null) {
            secure.saveAiApiKey(newApiKeyEnc)
        }
    }
}
