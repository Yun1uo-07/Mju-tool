package com.mju.campus.feature.academic

import com.mju.campus.data.AppRepository
import com.mju.campus.data.CourseSource
import com.mju.campus.data.ScheduleDiff
import com.mju.campus.data.SecureStore
import com.mju.campus.data.TermSpec
import com.mju.campus.data.jwglxt.JwglSessionManager
import com.mju.campus.data.jwglxt.JwglxtClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext

/** 前台恢复与系统闹钟共用一次读取和提交。空响应、切换学期或换账号均不覆盖当前课表。 */
internal object TimetableRefresh {
    private val running = Mutex()
    private var attempt: Attempt? = null

    private class Attempt(val owner: Long, val term: TermSpec, val time: Long)

    suspend fun run(repo: AppRepository, scheduled: Boolean): List<ScheduleDiff.Change>? =
        withContext(Dispatchers.IO) {
            if (!running.tryLock()) return@withContext null
            try {
                val owner = JwglSessionManager.currentGeneration()
                val config = repo.jwglConfig.first()
                if (config.cookieEnc.isBlank()) return@withContext null
                val term = TermSpec.fromJwgl(config.xnm, config.xqm)
                val previous = attempt?.takeIf { it.owner == owner && it.term == term }?.time
                val now = System.currentTimeMillis()
                if (!SyncPolicy.shouldAutoSync(config.lastSync, now, previous, scheduled)) return@withContext null
                val old = repo.courses.first().filter { it.source == CourseSource.JWGL }
                if (scheduled && (old.isEmpty() || !repo.settings.first().autoCheckSchedule)) return@withContext null
                if (repo.selectedTerm.first() != term) return@withContext null
                attempt = Attempt(owner, term, now)
                val fetched = JwglSessionManager.withReadCookie(repo) { cookie ->
                    JwglxtClient().fetchScheduleWithSession(cookie, config.xnm, config.xqm)
                }
                ensureActive()
                if (fetched.courses.isEmpty() && fetched.practiceCourses.isEmpty()) return@withContext null
                // 只有实践课的异常/部分响应不能令已有的周课表消失。
                if (old.isNotEmpty() && fetched.courses.isEmpty()) return@withContext null
                val changes = ScheduleDiff.diff(old, fetched.courses)
                JwglSessionManager.commit(owner) {
                    if (scheduled && !repo.settings.first().autoCheckSchedule) return@commit null
                    val updated = repo.replaceSyncedSchedule(
                        fetched.courses, fetched.practiceCourses, term, requireSelected = true
                    )
                    if (!updated) return@commit null
                    if (fetched.cookie.isNotBlank() && repo.jwglConfig.first().cookieEnc == config.cookieEnc) {
                        repo.refreshJwglCookie(SecureStore.encrypt(fetched.cookie))
                    }
                    changes
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            } finally {
                running.unlock()
            }
        }
}
