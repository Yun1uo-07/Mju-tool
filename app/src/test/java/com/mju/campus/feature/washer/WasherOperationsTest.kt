package com.mju.campus.feature.washer

import com.mju.campus.data.washer.*
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException

class WasherOperationsTest {
    private val machine = WasherDevice(name = "DEMO", online = true)
    private val config = WasherConfig(deviceName = "DEMO")
    private inner class Fake : WasherQueries {
        var status = machine as WasherDevice?
        var details = machine.copy(remainDays = 2) as WasherDevice?
        var list = listOf(machine)
        var throwStatus = false
        var detailCalls = 0
        override fun status(name: String) = if (throwStatus) throw IOException() else status
        override fun detail(name: String): WasherDevice? {
            detailCalls++
            return details
        }
        override fun devices() = list
        override fun balance(area: String, device: WasherDevice?) = WasherBalance(remainMoney = 5.0)
        override fun prices(name: String): WasherPriceTable? = throw IOException()
        override fun records(): List<WasherRecord> = emptyList()
    }

    @Test fun detailEnrichesButDoesNotReplaceRunningState() {
        val query = Fake()
        query.status = machine.copy(statusCode = 2, leftMinutes = 17)
        val data = query.snapshot(config)
        assertTrue(data.device!!.isRunning)
        assertEquals(17, data.device.leftMinutes)
        assertEquals(2, data.device.remainDays)
        assertEquals(5.0, data.balance!!.remainMoney, 0.0)
        assertNull(data.prices)
    }

    @Test fun failedReadCanUseSecondChannel() {
        val query = Fake()
        query.throwStatus = true
        assertEquals(2, query.snapshot(config).device!!.remainDays)
        assertEquals(1, query.detailCalls)
    }

    @Test fun cannotSilentlyChooseAnotherMachineWhenSwitching() {
        val query = Fake()
        assertThrows(IllegalStateException::class.java) { query.snapshot(config, "MISSING") }
        assertEquals(machine, query.snapshot(WasherConfig()).device)
    }

    @Test fun bleDoesNotReplaceUnknownFields() {
        val data = WasherSnapshot(device = machine.copy(washStatus = 3))
        assertEquals(data, data.withBle(WasherBleState()))
        val next = data.withBle(WasherBleState(deviceState = 2, leftMinutes = 5))
        assertEquals(3, next.device!!.washStatus)
        assertEquals(5, next.device.leftMinutes)
    }

    @Test fun doubleTapCannotChargeTwice() {
        val gate = WasherStartGate()
        val choice = gate.prepare(machine, 2, 3, StartChannel.ONLINE)!!
        assertTrue(gate.consume(choice, machine))
        assertFalse(gate.consume(choice, machine))
        assertNull(gate.prepare(machine, 2, 3, StartChannel.ONLINE))
        gate.finish()
        assertFalse(gate.consume(choice, machine))
    }

    @Test fun switchedOrBusyDeviceInvalidatesConfirmation() {
        val gate = WasherStartGate()
        val a = gate.prepare(machine, 2, 3, StartChannel.BLUETOOTH)!!
        assertFalse(gate.consume(a, machine.copy(name = "OTHER")))
        val b = gate.prepare(machine, 2, 3, StartChannel.ONLINE)!!
        assertFalse(gate.consume(b, machine.copy(statusCode = 2)))
        val c = gate.prepare(machine, 2, 3, StartChannel.ONLINE)!!
        gate.discard()
        assertFalse(gate.consume(c, machine))
        assertNull(gate.prepare(machine.copy(online = false), 2, 3, StartChannel.ONLINE))
    }

    @Test fun noFallbackAfterAWriteWithMissingAcknowledgement() {
        var fallbackCount = 0
        assertThrows(IOException::class.java) {
            dispatchOnline(false, { throw IOException("simulated missing acknowledgement") }, {
                fallbackCount++
                "sent"
            })
        }
        assertEquals(0, fallbackCount)
    }

    @Test fun fallbackAllowedOnlyBeforeDispatch() {
        val result = dispatchOnline(false, { throw WasherTcpClient.BeforeDispatchException(IOException()) }, { "alternate" })
        assertEquals("alternate", result)
        assertEquals("primary", dispatchOnline(true, { error("unexpected") }, { "primary" }))
        assertEquals("accepted", dispatchOnline(false, { "accepted" }, { error("unexpected") }))
    }
}
