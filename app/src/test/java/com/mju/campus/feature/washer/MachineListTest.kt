package com.mju.campus.feature.washer

import com.mju.campus.data.leshuang.LeshuangMachine
import com.mju.campus.data.leshuang.LeshuangMachineState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import org.junit.Assert.*
import org.junit.Test

class MachineListTest {
    private fun row(sn: Int) = LeshuangMachine(sn, "测试机", "一层", LeshuangMachineState.IDLE, "空闲", true, 0, emptyList())

    @Test fun lateFloorResultNeverReplacesTheNewSelection() = runBlocking {
        val gate = CompletableDeferred<Unit>()
        val catalog = MachineList(this, { setOf(it.toInt()) }, { key ->
            if (key == "1") withContext(NonCancellable) { gate.await() }
            listOf(row(key.toInt()))
        })
        catalog.refresh("1")
        yield()
        catalog.refresh("2")
        yield()
        gate.complete(Unit)
        yield()
        val state = catalog.state.value
        catalog.invalidate()
        assertEquals("2", state.key)
        assertEquals(listOf(2), state.rows.map { it.sn })
    }

    @Test fun partialRefreshExcludesOtherFloorsAndDuplicates() = runBlocking {
        var requests = 0
        val catalog = MachineList(this, { setOf(1, 2) }, {
            requests++
            listOf(row(1), row(1), row(3))
        }, now = { 42L })
        catalog.refresh("A")
        catalog.refresh("A")
        yield()
        val snapshot = catalog.state.value
        catalog.select("B")
        assertEquals(1, requests)
        assertEquals(42L, snapshot.checkedAt)
        assertTrue(snapshot.message.orEmpty().contains("1 / 2"))
        assertEquals(1, snapshot.rows.size)
        assertTrue(catalog.state.value.rows.isEmpty())
    }

    @Test fun expiredAndFailedDataCannotBeShownAsIdle() = runBlocking {
        val catalog = MachineList(this, { setOf(1) }, {
            if (it == "A") listOf(row(1)) else error("offline")
        }, lifetime = 12L)
        catalog.refresh("A")
        val expired = withTimeout(1500) { catalog.state.first { it.message?.contains("过期") == true } }
        assertTrue(expired.rows.isEmpty())
        catalog.refresh("B")
        yield()
        assertTrue(catalog.state.value.rows.isEmpty())
        assertTrue(catalog.state.value.message.orEmpty().contains("失败"))
    }
}
