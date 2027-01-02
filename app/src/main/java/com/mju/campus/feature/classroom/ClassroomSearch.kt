package com.mju.campus.feature.classroom

import com.mju.campus.data.Classroom
import com.mju.campus.data.TermSpec
import com.mju.sdk.jwgl.AcademicQueryException
import com.mju.campus.data.jwglxt.ClassroomClient
import com.mju.campus.data.jwglxt.ClassroomPage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

data class ClassroomQuery(
    val year: String,
    val term: String,
    val weeks: Set<Int>,
    val periods: Set<Int>,
    val dayOfWeek: Int,
    val keyword: String = "",
    val minSeats: Int = 0,
    val buildingId: String = "",
    val categoryId: String = ""
) {
    internal val valid get() = weeks.isNotEmpty() && periods.isNotEmpty() &&
        weeks.all { it in 1..32 } && periods.all { it in 1..32 } && dayOfWeek in 1..7 && minSeats >= 0
}

sealed interface ClassroomState {
    data object Ready : ClassroomState
    data object Searching : ClassroomState
    data class Available(
        val query: ClassroomQuery,
        val rooms: List<Classroom>,
        val page: Int,
        val received: Int,
        val total: Int?,
        val more: Boolean,
        val checkedAt: Long,
        val loadingNext: Boolean = false,
        val nextFailed: Boolean = false
    ) : ClassroomState {
        // The official directory also carries retired locations and off-campus practice venues.
        val active = rooms.filterNot { it.category.trim() == "废除" }
        val teaching = active.filter { it.category.contains("教室") }
        val retiredCount get() = rooms.size - active.size
    }
    data class Empty(val query: ClassroomQuery) : ClassroomState
    data class Error(val reason: Failure) : ClassroomState
    enum class Failure { DENIED, INVALID_FILTERS, LOGIN_REQUIRED, BAD_RESPONSE, TIMEOUT, CANCELLED, WEB_UNAVAILABLE }

    // A one-use handle. Never serialize the session into saved state or diagnostics.
    class Browser internal constructor(
        val query: ClassroomQuery,
        val visible: Boolean,
        internal val seedCookie: String
    ) : ClassroomState {
        val year get() = query.year
        val term get() = query.term
        val zcd get() = ClassroomClient.weekMask(query.weeks)
        val jcd get() = ClassroomClient.periodMask(query.periods)
        val xqj get() = query.dayOfWeek
        val keyword get() = query.keyword
        val minSeats get() = query.minSeats
    }
}

internal interface ClassroomSource {
    suspend fun direct(query: ClassroomQuery, page: Int = 1): ClassroomPage
    suspend fun browserSession(): String
    suspend fun fromBrowser(query: ClassroomQuery, json: String, cookie: String): ClassroomPage
}

/** One search per navigation entry. State transitions and callbacks run on the caller's main scope. */
class ClassroomSearch internal constructor(private val source: ClassroomSource) {
    private val current = MutableStateFlow<ClassroomState>(ClassroomState.Ready)
    val state = current.asStateFlow()
    private var revision = 0L
    private var launched: ClassroomState.Browser? = null

    fun reset() {
        revision++
        launched = null
        current.value = ClassroomState.Ready
    }

    suspend fun submit(input: ClassroomQuery, manual: Boolean = false) {
        if (current.value is ClassroomState.Browser || current.value is ClassroomState.Searching) return
        if (!input.valid) {
            current.value = ClassroomState.Error(ClassroomState.Failure.INVALID_FILTERS)
            return
        }
        val term = TermSpec.fromJwgl(input.year, input.term)
        val query = input.copy(
            year = term.xnm.toString(), term = term.jwglXqm,
            weeks = input.weeks.toSet(), periods = input.periods.toSet(), keyword = input.keyword.trim()
        )
        val id = ++revision
        current.value = ClassroomState.Searching
        try {
            if (manual) {
                current.value = ClassroomState.Browser(query, visible = true, seedCookie = "")
                return
            }
            val rooms = try {
                source.direct(query)
            } catch (_: AcademicQueryException.Denied) {
                if (revision == id) current.value = ClassroomState.Error(ClassroomState.Failure.DENIED)
                return
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (revision != id) return
                val cookie = source.browserSession()
                if (revision == id) current.value = ClassroomState.Browser(query, visible = false, cookie)
                return
            }
            if (revision == id) complete(query, rooms)
        } catch (cancelled: CancellationException) {
            if (revision == id) reset()
            throw cancelled
        } catch (_: Exception) {
            if (revision == id) current.value = ClassroomState.Error(ClassroomState.Failure.WEB_UNAVAILABLE)
        }
    }

    fun claimManualLaunch(request: ClassroomState.Browser): Boolean {
        if (!request.visible || current.value !== request || launched === request) return false
        launched = request
        return true
    }

    fun fail(request: ClassroomState.Browser, reason: ClassroomState.Failure) {
        if (current.value !== request) return
        launched = null
        current.value = ClassroomState.Error(reason)
    }

    suspend fun browserResult(request: ClassroomState.Browser, json: String, cookie: String) {
        if (current.value !== request) return
        launched = null
        val id = revision
        current.value = ClassroomState.Searching
        try {
            val rooms = source.fromBrowser(request.query, json, cookie)
            if (id == revision) complete(request.query, rooms)
        } catch (cancelled: CancellationException) {
            if (id == revision) reset()
            throw cancelled
        } catch (_: Exception) {
            if (id == revision) current.value = ClassroomState.Error(ClassroomState.Failure.BAD_RESPONSE)
        }
    }

    suspend fun loadNext() {
        val previous = current.value as? ClassroomState.Available ?: return
        if (!previous.more || previous.loadingNext) return
        val id = revision
        current.value = previous.copy(loadingNext = true, nextFailed = false)
        try {
            val next = source.direct(previous.query, previous.page + 1)
            if (id != revision) return
            check(next.number == previous.page + 1 && next.total == previous.total && next.received > 0)
            check(next.rooms.none { row -> previous.rooms.any { it.id == row.id } })
            complete(previous.query, next, previous)
        } catch (cancelled: CancellationException) {
            if (id == revision) current.value = previous
            throw cancelled
        } catch (_: Exception) {
            if (id == revision) current.value = previous.copy(nextFailed = true)
        }
    }

    private fun complete(query: ClassroomQuery, next: ClassroomPage, previous: ClassroomState.Available? = null) {
        val received = (previous?.received ?: 0) + next.received
        val nextTotal = next.total
        val more = next.pages?.let { next.number < it } ?: (received < (nextTotal ?: received))
        if (nextTotal != null) check(if (more) received < nextTotal else received == nextTotal)
        current.value = if (received == 0) ClassroomState.Empty(query)
        else ClassroomState.Available(
            query = query, rooms = previous?.rooms.orEmpty() + next.rooms,
            page = next.number, received = received, total = next.total, more = more,
            checkedAt = System.currentTimeMillis()
        )
    }

    companion object { const val SILENT_TIMEOUT_MS = 18_000L }
}
