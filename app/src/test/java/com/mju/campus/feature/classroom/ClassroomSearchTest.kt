package com.mju.campus.feature.classroom

import com.mju.campus.data.jwglxt.ClassroomPage
import com.mju.campus.data.Classroom
import com.mju.campus.data.jwglxt.ClassroomClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.*
import org.junit.Test

class ClassroomSearchTest {
    private val query = ClassroomQuery("2026", "3", setOf(7), setOf(3, 4), 1, " A ")
    private val room = Classroom(id = "demo", name = "模拟教室")
    private class Fake(val find: suspend (ClassroomQuery) -> List<Classroom>) : ClassroomSource {
        var calls = 0
        var webCalls = 0
        override suspend fun direct(query: ClassroomQuery, page: Int): ClassroomPage {
            calls++
            return ClassroomPage(find(query))
        }
        override suspend fun browserSession() = "temporary"
        override suspend fun fromBrowser(query: ClassroomQuery, json: String, cookie: String): ClassroomPage {
            webCalls++
            return ClassroomClient().parsePage(json)
        }
    }

    @Test fun validEmptyNeverOpensBrowser() = runBlocking {
        val search = ClassroomSearch(Fake { emptyList() })
        search.submit(query)
        assertTrue(search.state.value is ClassroomState.Empty)
    }

    @Test fun translatedMessageNeverSelectsBranch() = runBlocking {
        val source = Fake { error("没有空闲教室") }
        val search = ClassroomSearch(source)
        search.submit(query)
        val request = search.state.value as ClassroomState.Browser
        assertFalse(request.visible)
        assertEquals("A", request.keyword)
        assertEquals(12, request.jcd)
        search.browserResult(request, """{"items":[]}""", "")
        assertTrue(search.state.value is ClassroomState.Empty)
        assertEquals(1, source.webCalls)
    }

    @Test fun expiredWebCallbackCannotReplaceNewResult() = runBlocking {
        val source = Fake { listOf(room) }
        val search = ClassroomSearch(source)
        search.submit(query, manual = true)
        val old = search.state.value as ClassroomState.Browser
        assertTrue(search.claimManualLaunch(old))
        assertFalse(search.claimManualLaunch(old))
        assertEquals(0, source.calls)
        search.fail(old, ClassroomState.Failure.TIMEOUT)
        search.submit(query)
        search.browserResult(old, """{"items":[]}""", "")
        assertEquals(0, source.webCalls)
        assertEquals(listOf(room), (search.state.value as ClassroomState.Available).rooms)
    }

    @Test fun invalidFiltersNeverReachNetwork() = runBlocking {
        val source = Fake { error("unexpected") }
        val search = ClassroomSearch(source)
        search.submit(query.copy(weeks = emptySet()))
        assertEquals(0, source.calls)
        assertEquals(ClassroomState.Error(ClassroomState.Failure.INVALID_FILTERS), search.state.value)
    }

    @Test fun repeatedTapAndLateCompletionAreIgnored() = runBlocking {
        val pending = CompletableDeferred<List<Classroom>>()
        val source = Fake { pending.await() }
        val search = ClassroomSearch(source)
        val job = launch { search.submit(query) }
        yield()
        search.submit(query)
        assertEquals(1, source.calls)
        search.reset()
        pending.complete(listOf(room))
        job.join()
        assertEquals(ClassroomState.Ready, search.state.value)
    }

    @Test fun cancellationIsNotARequestForWebLogin() = runBlocking {
        val search = ClassroomSearch(Fake { throw CancellationException() })
        val result = runCatching { search.submit(query) }
        assertTrue(result.exceptionOrNull() is CancellationException)
        assertEquals(ClassroomState.Ready, search.state.value)
    }

    @Test fun serverErrorIsNeverRenderedAsNoRooms() {
        val client = ClassroomClient()
        for (body in listOf("<html/>", "{}", """{"success":false,"items":[]}""", """{"items":[{"unknown":"?"}]}""")) {
            assertTrue(runCatching { client.parse(body) }.isFailure)
        }
        assertTrue(client.parse("""{"data":{"items":[]}}""").isEmpty())
        val rooms = client.parse("""{"items":[{"cdbh":"A1","cdmc":"Demo"},{"cdbh":"A1","cdmc":"Demo"}]}""")
        assertEquals(1, rooms.size)
        assertEquals("Demo", rooms.single().name)
    }
}
