package com.mju.campus.feature.electricity

import com.mju.campus.data.whq.*
import com.mju.sdk.electricity.WhqQueryState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import org.junit.Assert.*
import org.junit.Test

class MeterReadingsTest {
    private val first = WhqRoom("1", "东区", "1", "一号楼", "1", "101")
    private val second = first.copy(buildingId = "2", buildingName = "二号楼")

    private inner class Meter : MeterPort {
        val release = CompletableDeferred<Unit>()
        val stored = mutableListOf<WhqRoom>()
        var waitForDays = false
        var failHistory = false
        var accept = true
        override suspend fun selectOrResolve(room: WhqRoom?) = room
        override suspend fun read(room: WhqRoom): WhqReading {
            if (room == first && !waitForDays) withContext(NonCancellable) { release.await() }
            return WhqReading(room.buildingId.toDouble(), "")
        }
        override suspend fun saveIfCurrent(room: WhqRoom, reading: WhqReading): Boolean {
            if (accept) stored.add(room)
            return accept
        }
        override suspend fun days(room: WhqRoom): List<WhqDayUsage> {
            if (failHistory) error("明细暂不可用")
            if (room == first && waitForDays) withContext(NonCancellable) { release.await() }
            return listOf(WhqDayUsage("10-12", room.buildingId.toDouble()))
        }
    }

    @Test fun changingBuildingsRejectsLateBalanceEvenForIdenticalRoomNumbers() = runBlocking {
        val port = Meter()
        val meter = MeterReadings(port, this)
        meter.refresh(first)
        yield()
        meter.refresh(second)
        yield()
        port.release.complete(Unit)
        yield()
        assertEquals(listOf(second), port.stored)
        val state = meter.state.value
        assertEquals(second, state.room)
        assertEquals(2.0, (state.query as WhqQueryState.Success).reading.balance, 0.0)
        assertEquals(MeterSnapshot(), state.forConfig(WhqConfig(areaId = "1", buildingId = "1", roomId = "1")))
    }

    @Test fun oldHistoryCannotMixWithNewBalance() = runBlocking {
        val port = Meter().also { it.waitForDays = true }
        val meter = MeterReadings(port, this)
        meter.refresh(first)
        yield()
        meter.refresh(second)
        assertTrue(meter.state.value.days.isEmpty())
        yield()
        port.release.complete(Unit)
        yield()
        assertEquals(2.0, meter.state.value.days.single().kwh, 0.0)
    }

    @Test fun missingHistoryDoesNotHideConfirmedReading() = runBlocking {
        val meter = MeterReadings(Meter().also { it.failHistory = true }, this)
        meter.refresh(second)
        yield()
        assertTrue(meter.state.value.query is WhqQueryState.Success)
        assertTrue(meter.state.value.days.isEmpty())
    }

    @Test fun rejectedStoreWriteDoesNotPublishALocalReading() = runBlocking {
        val meter = MeterReadings(Meter().also { it.accept = false }, this)
        meter.refresh(second)
        yield()
        assertEquals(MeterSnapshot(), meter.state.value)
    }
}
