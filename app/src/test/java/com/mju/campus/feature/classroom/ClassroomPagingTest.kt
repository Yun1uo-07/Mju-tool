package com.mju.campus.feature.classroom

import com.mju.campus.data.Classroom
import com.mju.campus.data.jwglxt.AcademicQueryException
import com.mju.campus.data.jwglxt.ClassroomClient
import com.mju.campus.data.jwglxt.ClassroomPage
import com.mju.campus.data.jwglxt.classroomForm
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.*
import org.junit.Test

class ClassroomPagingTest {
    private val query = ClassroomQuery("2026", "1", setOf(12), setOf(1, 2), 2)
    private val first = ClassroomPage(
        listOf(
            Classroom(id = "1", category = "智慧教室"),
            Classroom(id = "2", category = "废除")
        ), number = 1, total = 4, pages = 2
    )
    private val next = ClassroomPage(
        listOf(
            Classroom(id = "3", category = "多媒体教室"),
            Classroom(id = "4", category = "校外实践")
        ), number = 2, total = 4, pages = 2
    )
    private inner class Fake(var second: ClassroomPage = next) : ClassroomSource {
        var requests = 0
        var error: Exception? = null
        var wait: CompletableDeferred<Unit>? = null
        override suspend fun direct(query: ClassroomQuery, page: Int): ClassroomPage {
            assertEquals("3", query.term)
            requests++
            error?.let { throw it }
            if (page == 1) return first
            wait?.await()
            return second
        }
        override suspend fun browserSession() = error("not needed")
        override suspend fun fromBrowser(query: ClassroomQuery, json: String, cookie: String) = first
    }

    @Test fun changingPagesRetainsFullCountAndFiltersDecommissionedLocations() = runBlocking {
        val fake = Fake()
        val search = ClassroomSearch(fake)
        search.submit(query)
        val start = search.state.value as ClassroomState.Available
        assertEquals(2, start.received)
        assertEquals(4, start.total)
        assertTrue(start.more)
        search.loadNext()
        search.loadNext()
        val done = search.state.value as ClassroomState.Available
        assertFalse(done.more)
        assertEquals(1, done.retiredCount)
        assertEquals(3, done.active.size)
        assertEquals(listOf("1", "3"), done.teaching.map { it.id })
        assertEquals(2, fake.requests)
    }

    @Test fun latePageCannotResurrectAResetSearch() = runBlocking {
        val fake = Fake().also { it.wait = CompletableDeferred() }
        val search = ClassroomSearch(fake)
        search.submit(query)
        val job = launch { search.loadNext() }
        yield()
        search.loadNext()
        search.reset()
        fake.wait!!.complete(Unit)
        job.join()
        assertEquals(2, fake.requests)
        assertEquals(ClassroomState.Ready, search.state.value)
    }

    @Test fun duplicateOrChangedPageDoesNotDiscardVisibleResults() = runBlocking {
        for (bad in listOf(first, next.copy(total = 7), next.copy(rooms = first.rooms))) {
            val fake = Fake(bad)
            val search = ClassroomSearch(fake)
            search.submit(query)
            search.loadNext()
            val failed = search.state.value as ClassroomState.Available
            assertTrue(failed.nextFailed)
            assertEquals(first.rooms, failed.rooms)
            fake.second = next
            search.loadNext()
            assertFalse((search.state.value as ClassroomState.Available).more)
        }
    }

    @Test fun explicitDenialIsNotRetriedInAWebView() = runBlocking {
        val fake = Fake().also { it.error = AcademicQueryException.Denied() }
        val search = ClassroomSearch(fake)
        search.submit(query)
        assertEquals(ClassroomState.Error(ClassroomState.Failure.DENIED), search.state.value)
        assertEquals(1, fake.requests)
    }

    @Test fun contractIncludesSchoolPageCountsAndReadableBuilding() {
        val page = ClassroomClient().parsePage(
            """{"totalPage":2,"totalResult":3,"currentPage":1,"items":[
                {"cdbh":"D1","cdmc":"教室1","jxlmc":"东楼","lh":"12"},
                {"cdbh":"D2","cdmc":"教室2","cdlbmc":"废除"}]}"""
        )
        assertEquals("东楼", page.rooms.first().building)
        assertEquals(2, page.received)
        assertEquals(3, page.total)
        val form = classroomForm("2026", "1", 2, 3, 4, "A&区", 20, "B", page = 2)
        assertTrue(form.contains("&xqm=3&"))
        assertTrue(form.contains("&queryModel.currentPage=2&"))
        assertTrue(form.contains("&cdmc=A%26"))
    }
}
