package com.mju.campus.feature.classroom

import com.mju.campus.data.AppRepository
import com.mju.campus.data.SecureStore
import com.mju.campus.data.jwglxt.ClassroomClient
import com.mju.campus.data.jwglxt.ClassroomPage
import com.mju.campus.data.jwglxt.JwglSessionManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

class ClassroomFeature(private val repo: AppRepository) {
    fun newSearch() = ClassroomSearch(JwglClassroomSource(repo))
}

private class JwglClassroomSource(private val repo: AppRepository) : ClassroomSource {
    private val client = ClassroomClient()
    private val generation = JwglSessionManager.currentGeneration()
    private var paginationCookie = ""

    override suspend fun direct(query: ClassroomQuery, page: Int) = withContext(Dispatchers.IO) {
        check(generation == JwglSessionManager.currentGeneration()) { "教务登录状态已变更" }
        if (page == 1) paginationCookie = ""
        fun load(session: String) = client.pageWithSession(
            cookie = session, year = query.year, term = query.term,
            weeks = query.weeks, periods = query.periods, dayOfWeek = query.dayOfWeek,
            keyword = query.keyword, minSeats = query.minSeats,
            buildingId = query.buildingId, categoryId = query.categoryId, page = page
        )
        val (rooms, cookie) = if (paginationCookie.isNotBlank()) {
            load(paginationCookie)
        } else {
            JwglSessionManager.withReadCookie(repo) { session -> load(session) }
        }
        ensureActive()
        check(generation == JwglSessionManager.currentGeneration()) { "教务登录状态已变更" }
        if (cookie.isNotBlank()) paginationCookie = cookie
        rooms
    }

    override suspend fun browserSession() = withContext(Dispatchers.IO) {
        val encrypted = repo.jwglConfig.first().cookieEnc
        runCatching { SecureStore.decrypt(encrypted) }.getOrDefault("")
    }

    override suspend fun fromBrowser(query: ClassroomQuery, json: String, cookie: String): ClassroomPage =
        withContext(Dispatchers.IO) {
            val rooms = client.parsePage(json)
            ensureActive()
            // 网页里选择的账号可能与已绑定的教务账号不同，只用于这次查询的后续页。
            check(generation == JwglSessionManager.currentGeneration()) { "教务登录状态已变更" }
            paginationCookie = cookie.trim()
            rooms
        }
}
