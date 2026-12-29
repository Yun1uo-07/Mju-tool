package com.mju.campus.feature.washer

import com.mju.campus.data.leshuang.LeshuangActiveOrder
import com.mju.campus.data.leshuang.LeshuangConfig
import com.mju.campus.data.leshuang.LeshuangMachine
import com.mju.campus.data.leshuang.LeshuangMachineState
import com.mju.campus.data.leshuang.LeshuangOrderPort
import com.mju.campus.data.leshuang.LeshuangPriceTier
import com.mju.campus.data.leshuang.OrderStage
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class LeshuangOrdersTest {
    private val normal = LeshuangPriceTier("normal", "标准", 3.0, 0.0, 30)
    private val shown = LeshuangMachine(1, "测试机", "测试一层", LeshuangMachineState.IDLE, "空闲", true, 0, listOf(normal))
    private inner class Fake : LeshuangOrderPort {
        var saved = LeshuangConfig(isBound = true)
        var device = shown
        var cash = 4.0
        var fail = ""
        var id = "test-id"
        var latch: CompletableDeferred<Unit>? = null
        val entered = CompletableDeferred<Unit>()
        val sent = mutableListOf<String>()
        override suspend fun account() = saved
        override suspend fun latest(sn: Int) = device
        override suspend fun currentBalance() = cash
        override suspend fun create(machine: LeshuangMachine, tier: LeshuangPriceTier): String {
            assertEquals(OrderStage.CREATING, saved.activeOrder?.stage)
            sent += "create"
            entered.complete(Unit)
            latch?.await()
            if (fail == "create") throw IOException()
            return id
        }
        override suspend fun start(orderId: String) {
            assertEquals(OrderStage.STARTING, saved.activeOrder?.stage)
            assertEquals(id, orderId)
            sent += "start"
            if (fail == "start") throw IOException()
        }
        override suspend fun stop(orderId: String) {
            assertEquals(OrderStage.STOPPING, saved.activeOrder?.stage)
            sent += "stop"
            if (fail == "stop") throw IOException()
        }
        override suspend fun replaceOrder(expected: LeshuangActiveOrder?, new: LeshuangActiveOrder?) {
            check(saved.activeOrder == expected)
            saved = saved.copy(activeOrder = new)
        }
    }

    @Test fun successKeepsTheActualOrderUntilStopIsConfirmed() = runBlocking {
        val port = Fake()
        val orders = LeshuangOrders(port) { 1234L }
        val active = orders.confirm(shown, normal)
        assertEquals(1234L, active.startedAtMillis)
        assertEquals(OrderStage.RUNNING, active.stage)
        assertEquals(active, port.saved.activeOrder)
        assertTrue(runCatching { orders.stop(active.copy(orderId = "different")) }.isFailure)
        assertTrue(runCatching { orders.confirm(shown, normal) }.isFailure)
        orders.stop(active)
        assertNull(port.saved.activeOrder)
        assertEquals(listOf("create", "start", "stop"), port.sent)
    }

    @Test fun cannotStartAChangedMachineOrTier() = runBlocking {
        val port = Fake()
        val orders = LeshuangOrders(port)
        for (result in listOf(
            shown.copy(sn = 2), shown.copy(address = "另一层"), shown.copy(online = false),
            shown.copy(state = LeshuangMachineState.RUNNING), shown.copy(prices = emptyList()),
            shown.copy(prices = listOf(normal.copy(money = 3.5))),
            shown.copy(prices = listOf(normal.copy(times = 40))),
            shown.copy(prices = listOf(normal, normal))
        )) {
            port.device = result
            assertTrue(runCatching { orders.confirm(shown, normal) }.isFailure)
        }
        assertTrue(port.sent.isEmpty())
        assertNull(port.saved.activeOrder)
    }

    @Test fun sharedReadOnlyAccessAndInsufficientBalanceCannotPay() = runBlocking {
        val port = Fake()
        val orders = LeshuangOrders(port)
        port.saved = LeshuangConfig(isBound = false, hasSharedQueryCred = true)
        assertTrue(runCatching { orders.confirm(shown, normal) }.isFailure)
        port.saved = LeshuangConfig(isBound = true)
        for (amount in listOf(2.99, Double.NaN)) {
            port.cash = amount
            assertTrue(runCatching { orders.confirm(shown, normal) }.isFailure)
        }
        assertTrue(port.sent.isEmpty())
    }

    @Test fun doubleTapCannotIssueASecondOrder() = runBlocking {
        val port = Fake()
        val orders = LeshuangOrders(port)
        val release = CompletableDeferred<Unit>()
        port.latch = release
        val first = async { orders.confirm(shown, normal) }
        port.entered.await()
        try {
            assertTrue(runCatching { orders.confirm(shown, normal) }.isFailure)
            assertTrue(runCatching { orders.dismiss(port.saved.activeOrder!!) }.isFailure)
        } finally {
            release.complete(Unit)
        }
        first.await()
        assertEquals(listOf("create", "start"), port.sent)
    }

    @Test fun lostAcknowledgementRemainsUncertainAfterReopening() = runBlocking {
        for (point in listOf("create", "start", "missing-id")) {
            val port = Fake()
            val orders = LeshuangOrders(port)
            port.fail = point
            if (point == "missing-id") port.id = ""
            assertTrue(runCatching { orders.confirm(shown, normal) }.isFailure)
            port.saved = Json.decodeFromString<LeshuangConfig>(Json.encodeToString(port.saved))
            val pending = port.saved.activeOrder!!
            assertEquals(if (point == "start") OrderStage.STARTING else OrderStage.CREATING, pending.stage)
            val reopened = LeshuangOrders(port)
            assertTrue(runCatching { reopened.confirm(shown, normal) }.isFailure)
            assertTrue(runCatching { reopened.stop(pending) }.isFailure)
            assertEquals(1, port.sent.count { it == "create" })
            assertEquals(if (point == "start") 1 else 0, port.sent.count { it == "start" })
            reopened.dismiss(pending)
            assertNull(port.saved.activeOrder)
        }
    }

    @Test fun lostStopResponseDoesNotReportAStoppedMachine() = runBlocking {
        val port = Fake()
        val orders = LeshuangOrders(port)
        val active = orders.confirm(shown, normal)
        port.fail = "stop"
        assertTrue(runCatching { orders.stop(active) }.isFailure)
        assertTrue(runCatching { orders.stop(active) }.isFailure)
        assertEquals(OrderStage.STOPPING, port.saved.activeOrder?.stage)
        assertEquals(1, port.sent.count { it == "stop" })
    }

    @Test fun legacyRunningRecordsDoNotNeedAMigration() {
        val order = Json.decodeFromString<LeshuangActiveOrder>(
            """{"orderId":"one","sn":1,"address":"A","priceName":"test","money":2,"durationMinutes":20,"startedAtMillis":1}"""
        )
        assertEquals(OrderStage.RUNNING, order.stage)
    }
}
