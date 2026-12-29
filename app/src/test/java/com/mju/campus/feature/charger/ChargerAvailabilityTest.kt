package com.mju.campus.feature.charger

import com.mju.campus.data.charger.*
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.*
import org.junit.Test

class ChargerAvailabilityTest {
    private val now = 1_800_000_000_000L
    private val a = ChargerDeviceMeta("A", "东区")
    private val b = ChargerDeviceMeta("B", "东区")
    private val ports = listOf(ChargerPort(1, "1", "busy"), ChargerPort(2, "2", "idle"))
    private val live = ChargerLiveStatus("A", ports = ports, updatedAt = now)
    private val full = ChargerUiState(
        devices = listOf(a, b), selectedZone = "东区", relayUrl = "sample",
        liveMap = mapOf("A" to live, "B" to live.copy(logicalCode = "B")),
        lookupDevice = a
    )
    private fun parse(json: String) = ChargerApi().parseRelaySnapshot(Json.parseToJsonElement(json).jsonObject)

    @Test fun missingSourceTimeIsNotDownloadTime() {
        val snapshot = parse("""{"devices":[{"logicalCode":"A","ports":[{"portNo":1,"status":"idle"}]}]}""")
        assertEquals(0L, snapshot.updatedAt)
        assertEquals(0L, snapshot.liveMap.getValue("A").updatedAt)
        val view = ChargerSession(full.replaceSnapshot("sample", snapshot, full.devices)).at(now)
        assertTrue(view.summary().outdated)
        assertNull(view.group().idle)
        assertTrue(view.lookupResult!!.second.ports.isEmpty())
    }

    @Test fun shorterSourceLifetimeAndPerDeviceTimestampsTakePrecedence() {
        val snapshot = parse("""{"updatedAt":$now,"cacheTtlSec":20,"devices":[
          {"logicalCode":"A","ports":[{"portNo":1,"status":"busy"}]},
          {"logicalCode":"B","updatedAt":${now-30000},"ports":[{"portNo":1,"status":"idle"}]}]}""")
        val session = ChargerSession(full.replaceSnapshot("sample", snapshot, full.devices))
        assertEquals(0, session.at(now).summary().knownIdleCount)
        assertEquals(1, session.at(now).summary().knownTotalCount)
        assertEquals(setOf("B"), session.at(now).outdatedCodes)
        assertNull(session.at(now + 20_000).summary().knownIdleCount)
    }

    @Test fun expiredAndFutureSamplesLeaveDirectoryAndDetailAccessible() {
        val session = ChargerSession(full.copy(onlyIdle = true))
        for (t in listOf(now - 1, now + 300_000)) {
            val view = session.at(t)
            assertNull(view.summary().knownIdleCount)
            assertTrue(view.summary().outdated)
            assertTrue(view.lookupResult!!.second.ports.isEmpty())
            assertEquals(listOf(a, b), view.group().visible)
            assertEquals(a, view.lookupDevice)
        }
    }

    @Test fun snapshotReplacementNeverKeepsObservationsFromPreviousSource() {
        val sample = ChargerRelaySnapshot(now, mapOf("B" to live.copy(logicalCode = "B")))
        val changed = full.replaceSnapshot("new", sample, full.devices)
        assertEquals(setOf("B"), changed.liveMap.keys)
        assertNull(changed.lookupDevice)
        val same = ChargerSession(full.replaceSnapshot("sample", sample, full.devices)).at(now)
        assertEquals(a, same.lookupDevice)
        assertTrue(same.lookupResult!!.second.ports.isEmpty())
        assertEquals(1, same.group().idle)
    }

    @Test fun offlineFailedUnknownOrDuplicatePortsNeverLookFullyOccupied() {
        for (sample in listOf(
            live.copy(online = false), live.copy(error = "失败"),
            live.copy(ports = listOf(ChargerPort(1, "1", "unknown"))),
            live.copy(ports = ports + ports.first())
        )) {
            val state = ChargerSession(full.copy(liveMap = mapOf("A" to sample))).at(now)
            assertNull(state.group().total)
            assertNull(state.summary().knownIdleCount)
            assertTrue(state.lookupResult!!.second.ports.isEmpty())
        }
    }

    @Test fun privateDetailsExpireIndependentlyFromPublicData() {
        val account = ChargerCredential(jwtToken = "sample", expiresAtSec = now / 1000 + 1)
        val session = ChargerSession(full.copy(balance = ChargerBalance("5")), account)
        assertEquals(1000L, session.nextCheckMs(now))
        assertNotNull(session.at(now).balance)
        val later = session.at(now + 1000)
        assertNull(later.balance)
        assertEquals(2, later.summary().knownIdleCount)
        val direct = session.copy(view = full.copy(relayUrl = "")).at(now + 1000)
        assertNull(direct.group().idle)
        assertTrue(direct.summary().isExpired)
    }

    @Test fun stayingOnScreenRemovesCountsWithoutRefreshingTheNetwork() = runBlocking {
        var ticks = 0
        val source = flowOf(ChargerSession(full.copy(ttlMillis = 1L)))
        val views = withTimeout(2_000) { source.visibleState { now + ticks++ }.take(2).toList() }
        assertEquals(2, views.first().group().idle)
        assertNull(views.last().group().idle)
    }
}
