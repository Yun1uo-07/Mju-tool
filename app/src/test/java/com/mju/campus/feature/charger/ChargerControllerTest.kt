package com.mju.campus.feature.charger

import com.mju.campus.data.charger.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Test

class ChargerControllerTest {
    private val now = 1_800_000_000_000L
    private val device = ChargerCatalog.BUILT_IN_DEVICES.first { it.groupName == ChargerCatalog.DEFAULT_ZONE }
    private val account = ChargerCredential(jwtToken = "sample")
    private val live = ChargerLiveStatus(
        device.logicalCode, updatedAt = now, ports = listOf(ChargerPort(1, "1", "idle"))
    )

    private inner class Fake(var settings: ChargerSettings = ChargerSettings()) : ChargerStore, ChargerRemote {
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        var requests = 0
        var oldCompleted = false
        override suspend fun load() = settings
        override suspend fun saveCredential(value: ChargerCredential) { settings = settings.copy(credential = value) }
        override fun saveRelay(url: String) { settings = settings.copy(relay = url, autoSnapshot = url.isNotBlank()) }
        override fun saveZone(zone: String) { settings = settings.copy(zone = zone) }
        override fun saveFavorites(codes: Set<String>) { settings = settings.copy(favorites = codes) }
        override fun saveCustom(devices: List<ChargerDeviceMeta>) { settings = settings.copy(custom = devices) }
        private suspend fun ignoreCancellation() {
            started.complete(Unit)
            withContext(NonCancellable) { release.await() }
            oldCompleted = true
        }
        override suspend fun snapshot(source: String): ChargerRelaySnapshot {
            requests++
            if (source == "delayed") ignoreCancellation()
            return ChargerRelaySnapshot(now, mapOf(device.logicalCode to live))
        }
        override suspend fun records(credential: ChargerCredential, via: ChargerBillVia): ChargerHistory {
            if (via == ChargerBillVia.ALL) ignoreCancellation()
            return ChargerHistory(ChargerBalance(overallBalance = via.name), emptyList(), emptyList())
        }
        override suspend fun status(credential: ChargerCredential, code: String) = error("unexpected personal request")
        override suspend fun discover(credential: ChargerCredential, code: String) = error("unexpected discovery")
        override suspend fun balance(credential: ChargerCredential) = error("unexpected balance")
        override suspend fun updateRelay(url: String, secret: String, token: String) = error("unexpected write")
    }

    private fun exercise(settings: ChargerSettings = ChargerSettings(), run: suspend (Fake, ChargerController) -> Unit) =
        runBlocking {
            val fake = Fake(settings)
            val scope = CoroutineScope(coroutineContext + Job())
            val controller = ChargerController(fake, fake, scope) { now }
            scope.launch { controller.state.collect {} }
            try {
                withTimeout(3_000) { run(fake, controller) }
            } finally {
                fake.release.complete(Unit)
                scope.coroutineContext.job.cancelAndJoin()
            }
        }

    @Test fun pendingSnapshotCannotReconnectAfterUserDisconnects() = exercise { fake, controller ->
        var callback = false
        controller.saveRelayUrl("delayed") { callback = true }
        fake.started.await()
        controller.clearRelayUrl()
        controller.state.first { it.notice != null && !it.hasRelay }
        fake.release.complete(Unit)
        while (!fake.oldCompleted) yield()
        controller.toggleFavorite(device.logicalCode)
        val state = controller.state.first { device.logicalCode in it.favoriteCodes }
        assertFalse(callback)
        assertFalse(fake.settings.autoSnapshot)
        assertFalse(state.hasRelay)
        assertNull(state.summary().knownIdleCount)
    }

    @Test fun previousSourceCannotOverwriteMoreRecentChoice() = exercise { fake, controller ->
        controller.saveRelayUrl("delayed")
        fake.started.await()
        controller.saveRelayUrl("new")
        controller.state.first { it.relayUrl == "new" }
        fake.release.complete(Unit)
        while (!fake.oldCompleted) yield()
        controller.toggleOnlyIdle()
        val last = controller.state.first { it.onlyIdle }
        assertEquals("new", last.relayUrl)
        assertEquals("new", fake.settings.relay)
        assertEquals(1, last.summary().knownIdleCount)
    }

    @Test fun unbindingDoesNotRestoreLateBalance() = exercise(ChargerSettings(credential = account)) { fake, controller ->
        controller.loadBalanceAndRecords()
        fake.started.await()
        controller.clearCredential()
        controller.state.first { !it.account.isConfigured && it.notice != null }
        fake.release.complete(Unit)
        while (!fake.oldCompleted) yield()
        controller.toggleOnlyIdle()
        val last = controller.state.first { it.onlyIdle }
        assertNull(last.balance)
        assertFalse(last.recordsLoading)
        assertFalse(fake.settings.credential.isConfigured)
    }

    @Test fun newestBillFilterWins() = exercise(ChargerSettings(credential = account)) { fake, controller ->
        controller.loadBalanceAndRecords()
        fake.started.await()
        controller.selectBillVia(ChargerBillVia.REFUND)
        controller.state.first { it.balance != null }
        fake.release.complete(Unit)
        while (!fake.oldCompleted) yield()
        controller.toggleOnlyIdle()
        assertEquals("REFUND", controller.state.first { it.onlyIdle }.balance!!.overallBalance)
    }

    @Test fun scanAndSummaryUseSameRelayEvenWhenPersonalAccountIsConfigured() =
        exercise(ChargerSettings(credential = account, relay = "sample")) { fake, controller ->
            controller.lookupByQrOrCode(device.logicalCode)
            val state = controller.state.first { it.lookupDevice != null }
            assertEquals(1, fake.requests)
            assertEquals(1, state.lookupResult!!.second.idleCount)
            assertEquals(state.group().idle, controller.summary.first { it.isBound }.knownIdleCount)
            assertFalse(state.toString().contains("jwtToken"))
        }
}
