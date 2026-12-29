package com.mju.campus.feature.water

import com.mju.campus.data.water.*
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import org.junit.Assert.*
import org.junit.Test

class WaterAccountTest {
    private val first = WaterUser(1, uid = 11, name = "甲")
    private val second = WaterUser(2, uid = 22, name = "乙")

    private inner class Fake : WaterPort {
        var selected: WaterUser? = null
        var result = listOf(first)
        var wait: CompletableDeferred<Unit>? = null
        var saveCalls = 0
        var pageCalls = 0
        override suspend fun history(uid: Int, page: Int, filter: Int?): WaterWalletLogPage {
            pageCalls++
            if (uid == 11 && filter == null) withContext(NonCancellable) { wait?.await() }
            val base = uid * 100 + (filter ?: 0) * 10
            val rows = listOf(base + page, base + page + 1).map { WaterWalletLog(it, "示例", "-", 0.0, null, "", "") }
            return WaterWalletLogPage(rows, page, 3, 2)
        }
        override suspend fun lookup(text: String, progress: (String) -> Unit) =
            WaterSearchOutcome(result, text, WaterQueryKind.NAME)
        override suspend fun refresh(config: WaterConfig) = listOf(first, second).first { it.id == config.userId }
        override suspend fun update(user: WaterUser, edit: WaterEdit): Boolean {
            saveCalls++
            return true
        }
        override fun persist(user: WaterUser?) { selected = user }
    }

    @Test fun delayedHistoryIsDiscardedAfterSwitchingAccounts() = runBlocking {
        val api = Fake()
        api.wait = CompletableDeferred()
        val session = WaterAccount(api, this)
        session.choose(first)
        yield()
        session.choose(second)
        yield()
        api.wait!!.complete(Unit)
        yield()
        assertEquals(second, session.state.value.result)
        assertEquals(listOf(2201, 2202), session.state.value.page.logs.map { it.id })
    }

    @Test fun unbindingClearsDataEvenWithAnOutstandingRequest() = runBlocking {
        val api = Fake()
        api.wait = CompletableDeferred()
        val session = WaterAccount(api, this)
        session.choose(first)
        yield()
        session.unbind()
        api.wait!!.complete(Unit)
        yield()
        assertEquals(WaterState(), session.state.value)
        assertNull(api.selected)
    }

    @Test fun nextPageDeduplicatesAndFilterStartsOver() = runBlocking {
        val api = Fake()
        val session = WaterAccount(api, this)
        session.choose(second)
        yield()
        session.more()
        session.more()
        yield()
        assertEquals(listOf(2201, 2202, 2203), session.state.value.page.logs.map { it.id })
        session.more()
        assertEquals(2, api.pageCalls)
        session.filter(2)
        yield()
        assertEquals(listOf(2221, 2222), session.state.value.page.logs.map { it.id })
        assertEquals(1, session.state.value.page.page)
    }

    @Test fun ambiguousMatchesRequireSelectionAndPreviewDoesNotReplaceTheBinding() = runBlocking {
        val api = Fake()
        val session = WaterAccount(api, this)
        api.result = listOf(first, second)
        session.search("演示")
        yield()
        assertEquals(2, session.state.value.candidates.size)
        assertNull(api.selected)
        session.choose(second)
        api.result = listOf(first)
        session.search("甲")
        yield()
        assertEquals(first, session.state.value.result)
        assertEquals(second, api.selected)
    }

    @Test fun tapsOnSaveSubmitAtMostOnceWhilePending() = runBlocking {
        val api = Fake()
        val session = WaterAccount(api, this)
        session.choose(second)
        repeat(2) { session.save(WaterEdit(null, null, null, null, null)) {} }
        yield()
        assertEquals(1, api.saveCalls)
    }

    @Test fun equalLocalNumbersAcrossDifferentAccountTypesAreNotAUidMatch() {
        val bound = WaterConfig(userId = 1, uid = 11)
        assertFalse(bound.matches(WaterUser(1, source = WaterSource.MEMBERS)))
        assertTrue(bound.matches(first))
    }
}
