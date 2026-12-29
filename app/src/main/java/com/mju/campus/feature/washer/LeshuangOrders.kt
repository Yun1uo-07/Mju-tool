package com.mju.campus.feature.washer

import com.mju.campus.data.leshuang.LeshuangActiveOrder
import com.mju.campus.data.leshuang.LeshuangMachine
import com.mju.campus.data.leshuang.LeshuangOrderPort
import com.mju.campus.data.leshuang.LeshuangPriceTier
import com.mju.campus.data.leshuang.OrderStage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex

/** 提交前重新核对用户确认的设备和价格。任何写请求都不自动重放。 */
internal class LeshuangOrders(
    private val port: LeshuangOrderPort,
    private val clock: () -> Long = System::currentTimeMillis
) {
    private val action = Mutex()

    suspend fun <T> exclusive(block: suspend () -> T): T {
        check(action.tryLock()) { "已有订单或账号操作正在处理" }
        return try {
            block()
        } finally {
            action.unlock()
        }
    }

    suspend fun confirm(machine: LeshuangMachine, chosen: LeshuangPriceTier) = exclusive {
        val account = port.account()
        check(account.isBound) { "请先绑定个人账号" }
        check(account.activeOrder == null) { "请先核对当前订单，避免重复下单" }
        val latest = port.latest(machine.sn)
        check(latest.sn == machine.sn && latest.address == machine.address && latest.typeName == machine.typeName) {
            "设备信息有变动，请重新确认"
        }
        check(latest.isIdle) { "当前设备不可用，请刷新状态" }
        val tier = latest.prices.singleOrNull { it.priceId == chosen.priceId }
        check(tier != null && tier == chosen && tier.priceId.isNotBlank() && tier.times > 0 &&
            tier.effectivePrice.isFinite() && tier.effectivePrice > 0.0
        ) { "档位、时长或金额已变化，请重新确认" }
        val balance = port.currentBalance()
        check(balance.isFinite() && balance + 1e-6 >= tier.effectivePrice) { "当前可用余额不足" }

        // 网络断开、进程退出时也保留待核对标记，不能把没有收到响应当作没扣费。
        val draft = LeshuangActiveOrder(
            orderId = "", sn = latest.sn, address = latest.address,
            priceName = tier.name, money = tier.effectivePrice, durationMinutes = tier.times,
            startedAtMillis = clock(), stage = OrderStage.CREATING
        )
        port.replaceOrder(null, draft)
        try {
            val id = port.create(latest, tier).trim()
            check(id.isNotEmpty() && id != "null")
            val pending = draft.copy(orderId = id, stage = OrderStage.STARTING)
            port.replaceOrder(draft, pending)
            port.start(id)
            val active = pending.copy(stage = OrderStage.RUNNING, startedAtMillis = clock())
            port.replaceOrder(pending, active)
            active
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            error("下单或启动结果待核对，请先到乐爽官方页面查看订单与扣款，勿重复支付")
        }
    }

    suspend fun stop(expected: LeshuangActiveOrder) = exclusive {
        val current = port.account()
        check(current.isBound && current.activeOrder == expected && expected.orderId.isNotBlank() &&
            expected.stage == OrderStage.RUNNING
        ) { "当前订单已变化，请核对后再操作" }
        val pending = expected.copy(stage = OrderStage.STOPPING)
        port.replaceOrder(expected, pending)
        try {
            port.stop(expected.orderId)
            port.replaceOrder(pending, null)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            error("停止结果待核对，请到乐爽官方页面确认设备状态")
        }
    }

    suspend fun dismiss(expected: LeshuangActiveOrder) = exclusive {
        port.replaceOrder(expected, null)
    }
}
