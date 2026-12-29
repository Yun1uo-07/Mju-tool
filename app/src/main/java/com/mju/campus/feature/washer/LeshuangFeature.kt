package com.mju.campus.feature.washer

import com.mju.campus.data.leshuang.LeshuangActiveOrder
import com.mju.campus.data.leshuang.LeshuangCatalog
import com.mju.campus.data.leshuang.LeshuangController
import com.mju.campus.data.leshuang.LeshuangMachine
import com.mju.campus.data.leshuang.LeshuangPriceTier
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal data class LeshuangState(
    val refreshing: Boolean = false,
    val syncing: Boolean = false,
    val binding: Boolean = false,
    val ordering: Boolean = false,
    val stopping: Boolean = false,
    val error: String? = null,
    val single: LeshuangMachine? = null,
    val confirm: Pair<LeshuangMachine, LeshuangPriceTier>? = null,
    val stopTarget: LeshuangActiveOrder? = null
) {
    val accountBusy get() = binding || syncing || ordering || stopping || refreshing
}

internal class LeshuangFeature(
    private val remote: LeshuangController,
    private val scope: CoroutineScope,
    private val remind: (LeshuangActiveOrder) -> Unit,
    private val cancelReminder: () -> Unit
) {
    private val orders = LeshuangOrders(remote)
    private val current = MutableStateFlow(LeshuangState())
    val state = current.asStateFlow()
    private var ui: LeshuangState
        get() = current.value
        set(value) { current.value = value }
    private val notices = MutableSharedFlow<String>(extraBufferCapacity = 3)
    val messages = notices.asSharedFlow()
    private var lookup: Job? = null
    val defaultUrl get() = LeshuangController.DEFAULT_CONFIG_URL
    val floor = MachineList(scope, { LeshuangCatalog.BY_FLOOR[it].orEmpty().toSet() }, remote::queryFloor)
    val district = MachineList(scope, { key ->
        LeshuangCatalog.floorsForDistrict(key).flatMap { LeshuangCatalog.BY_FLOOR[it].orEmpty() }.toSet()
    }, remote::queryDistrict).apply { select("2区") }

    private fun fail(message: String) {
        ui = ui.copy(error = message)
        notices.tryEmit(message)
    }

    private fun command(
        failure: String,
        finish: () -> Unit = {},
        action: suspend () -> Unit
    ) = scope.launch {
        try {
            action()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (e: IllegalStateException) {
            fail(e.message ?: failure)
        } catch (_: Exception) {
            fail(failure)
        } finally {
            finish()
        }
    }

    /** 不从尚未加载的默认配置推断账号状态。 */
    fun enter() = command("无法读取洗衣配置") {
        val config = remote.account()
        when {
            config.isBound -> refreshBalance()
            !config.hasSharedQueryCred -> syncConfig(force = false)
        }
        if (config.isBound || config.hasSharedQueryCred) floor.refresh(config.pinnedFloor)
    }

    fun refreshBalance() {
        if (ui.accountBusy) return
        ui = ui.copy(refreshing = true, error = null)
        command("余额刷新失败，请稍后重试", { ui = ui.copy(refreshing = false) }) {
            remote.refreshProfile()
        }
    }

    fun syncConfig(force: Boolean, newAddress: String? = null) {
        if (ui.accountBusy) return
        ui = ui.copy(syncing = true, error = null)
        command("只读配置同步失败，请检查地址或网络", { ui = ui.copy(syncing = false) }) {
            if (newAddress != null) remote.setCustomConfigUrl(newAddress.trim())
            remote.syncSharedConfigFromGitHub(force)
            if (force) notices.tryEmit("只读配置已更新")
            floor.refresh(remote.account().pinnedFloor)
        }
    }

    fun selectFloor(name: String) = command("保存常驻楼层失败") {
        remote.setPinnedFloor(name)
        floor.select(name)
        val config = remote.account()
        if (config.isBound || config.hasSharedQueryCred) floor.refresh(name)
    }

    fun onlyIdle(enabled: Boolean) = command("保存筛选条件失败") { remote.setOnlyIdle(enabled) }

    fun find(raw: String) {
        if (raw.isBlank()) return
        dismissSingle()
        ui = ui.copy(error = null)
        lookup = command("未读到该设备，请核对编号和网络") {
            val machine = remote.querySingleMachine(raw)
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            check(LeshuangCatalog.extractMachineSn(raw) == machine.sn) { "返回设备与查询编号不一致" }
            ui = ui.copy(single = machine)
        }
    }

    fun dismissSingle() {
        lookup?.cancel()
        ui = ui.copy(single = null)
    }

    fun bind(input: String?) {
        if (ui.accountBusy) return
        ui = ui.copy(binding = true, error = null, confirm = null, stopTarget = null)
        command("账号操作失败，请核对绑定信息和网络", { ui = ui.copy(binding = false) }) {
            orders.exclusive {
                check(remote.account().activeOrder == null) { "请先核对并清理原账号的订单记录" }
                if (input == null) remote.unbind() else remote.bind(input)
            }
            dismissSingle()
            floor.invalidate()
            district.invalidate()
            notices.tryEmit(if (input == null) "已解绑个人账号" else "已绑定个人账号")
            val config = remote.account()
            if (config.hasSharedQueryCred || config.isBound) floor.refresh(config.pinnedFloor)
        }
    }

    fun prepare(machine: LeshuangMachine, tier: LeshuangPriceTier) {
        if (ui.ordering || ui.stopping || ui.binding) return
        ui = ui.copy(confirm = machine to tier, error = null)
    }

    fun dismissPayment() {
        if (!ui.ordering) ui = ui.copy(confirm = null)
    }

    fun confirmPayment(selection: Pair<LeshuangMachine, LeshuangPriceTier>) {
        if (ui.confirm !== selection || ui.ordering || ui.stopping || ui.binding) return
        ui = ui.copy(ordering = true, error = null)
        command("下单结果待核对，请先到官方页面确认", {
            ui = ui.copy(ordering = false, confirm = null)
        }) {
            val active = withContext(Dispatchers.IO) { orders.confirm(selection.first, selection.second) }
            notices.tryEmit(if (runCatching { remind(active) }.isSuccess) {
                "已启动 ${active.sn}，已设置 ${active.durationMinutes} 分钟后取衣提醒"
            } else "已启动 ${active.sn}，未能设置取衣提醒")
            afterChange()
        }
    }

    fun prepareStop(order: LeshuangActiveOrder?) {
        if (!ui.stopping && !ui.ordering) ui = ui.copy(stopTarget = order)
    }

    fun confirmStop(target: LeshuangActiveOrder) {
        if (ui.stopTarget != target || ui.stopping || ui.ordering || ui.binding) return
        ui = ui.copy(stopping = true, error = null)
        command("停止结果待核对，请先到官方页面确认", {
            ui = ui.copy(stopping = false, stopTarget = null)
        }) {
            withContext(Dispatchers.IO) { orders.stop(target) }
            runCatching { cancelReminder() }
            notices.tryEmit("停止指令已确认")
            afterChange()
        }
    }

    private fun afterChange() {
        district.invalidate()
        command("操作已确认，设备或余额刷新失败") {
            floor.refresh(remote.account().pinnedFloor)
            remote.refreshProfile()
        }
    }

    fun dismissOrder(target: LeshuangActiveOrder) = command("本地订单状态有变化，请重新核对") {
        orders.dismiss(target)
    }
}
