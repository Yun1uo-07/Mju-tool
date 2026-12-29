package com.mju.campus.feature.water

import com.mju.campus.data.water.WaterConfig
import com.mju.campus.data.water.WaterSearchOutcome
import com.mju.campus.data.water.WaterSource
import com.mju.campus.data.water.WaterUser
import com.mju.campus.data.water.WaterWalletLog
import com.mju.campus.data.water.WaterWalletLogPage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class WaterState(
    val result: WaterUser? = null,
    val candidates: List<WaterUser> = emptyList(),
    val loading: Boolean = false,
    val error: String? = null,
    val progress: String? = null,
    val diagnostics: List<String> = emptyList(),
    val filter: Int? = null,
    val page: WaterWalletLogPage = emptyWallet(),
    val logsLoading: Boolean = false,
    val logsFailed: Boolean = false,
    val saving: Boolean = false,
    val saveMessage: String? = null
)

private fun emptyWallet() = WaterWalletLogPage(emptyList(), 1, 0, 0)

class WaterEdit(val mobile: String?, val schoolId: Int?, val clazz: String?, val sex: Int?, val identify: Int?)

internal interface WaterPort {
    suspend fun history(uid: Int, page: Int, filter: Int?): WaterWalletLogPage
    suspend fun lookup(text: String, progress: (String) -> Unit): WaterSearchOutcome
    suspend fun refresh(config: WaterConfig): WaterUser?
    suspend fun update(user: WaterUser, edit: WaterEdit): Boolean
    fun persist(user: WaterUser?)
}

internal fun WaterConfig.matches(user: WaterUser): Boolean {
    if (!isBound) return false
    if (uid > 0 && user.lookupUid > 0) return uid == user.lookupUid
    return userId == user.id && membersOnly == (user.source == WaterSource.MEMBERS)
}

private fun WaterUser.config() = WaterConfig(
    userId = id, uid = lookupUid, name = name.orEmpty(), mobile = mobile.orEmpty(),
    school = school.orEmpty(), membersOnly = source == WaterSource.MEMBERS
)

/** Holds a screen's selected account, pagination and outstanding work across configuration changes. */
class WaterAccount internal constructor(private val source: WaterPort, private val scope: CoroutineScope) {
    private val current = MutableStateFlow(WaterState())
    val state = current.asStateFlow()
    private var bound = WaterConfig()
    private var accountVersion = 0L
    private var pageVersion = 0L
    private var lookup: Job? = null
    private var history: Job? = null

    fun attach(config: WaterConfig) {
        val changed = config.userId != bound.userId || config.uid != bound.uid || config.membersOnly != bound.membersOnly
        bound = config
        if (!changed || current.value.result?.let(config::matches) == true) return
        clearView()
        if (config.isBound) refresh()
    }

    fun unbind() {
        bound = WaterConfig()
        clearView()
        source.persist(null)
    }

    private fun clearView() {
        accountVersion++
        pageVersion++
        lookup?.cancel()
        history?.cancel()
        current.value = WaterState()
    }

    fun choose(user: WaterUser) {
        if (current.value.saving) return
        clearView()
        show(user, bind = true)
    }

    private fun show(user: WaterUser, bind: Boolean) {
        val same = current.value.result?.let { it.config().matches(user) } == true
        current.update { it.copy(
            result = user, candidates = emptyList(), error = null,
            page = if (same) it.page else emptyWallet(),
            saveMessage = if (same) it.saveMessage else null
        ) }
        if (bind || bound.matches(user)) {
            bound = user.config()
            source.persist(user)
        }
        loadHistory(current.value.filter, append = false)
    }

    fun refresh() {
        val target = current.value.result?.config() ?: bound
        if (!target.isBound) return
        query {
            val user = source.refresh(target)
            if (it != accountVersion) return@query
            if (user == null) current.update { s -> s.copy(error = "暂未获取到最新余额，请稍后重试") }
            else show(user, bind = false)
        }
    }

    fun search(raw: String) {
        val text = raw.trim()
        if (text.isBlank()) return
        query { version ->
            val outcome = source.lookup(text) { message ->
                scope.launch {
                    if (version == accountVersion && current.value.loading) current.update { it.copy(progress = message) }
                }
            }
            if (version != accountVersion) return@query
            current.update { it.copy(diagnostics = outcome.diagnostics) }
            when (outcome.users.size) {
                0 -> current.update { it.copy(error = "没有找到匹配的直饮水账号") }
                1 -> show(outcome.users.single(), bind = !bound.isBound)
                else -> current.update { it.copy(candidates = outcome.users) }
            }
        }
    }

    private fun query(block: suspend (Long) -> Unit) {
        if (current.value.saving || current.value.loading) return
        val version = ++accountVersion
        current.update { it.copy(loading = true, error = null, candidates = emptyList(), diagnostics = emptyList()) }
        lookup = scope.launch {
            try {
                block(version)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                if (version == accountVersion) current.update { it.copy(error = e.message ?: "查询失败") }
            } finally {
                if (version == accountVersion) current.update { it.copy(loading = false, progress = null) }
            }
        }
    }

    fun filter(value: Int?) = loadHistory(value, append = false)

    fun more() {
        val state = current.value
        if (!state.logsLoading && state.page.page < state.page.totalPage) loadHistory(state.filter, append = true)
    }

    private fun loadHistory(filter: Int?, append: Boolean) {
        val uid = current.value.result?.lookupUid ?: bound.uid
        val version = ++pageVersion
        history?.cancel()
        val previous = current.value.page
        val page = if (append) previous.page + 1 else 1
        current.update { it.copy(
            filter = filter, page = if (append) previous else emptyWallet(),
            logsLoading = uid > 0, logsFailed = false
        ) }
        if (uid <= 0) return
        history = scope.launch {
            try {
                val result = source.history(uid, page, filter)
                if (version == pageVersion) {
                    val merged = if (append) (previous.logs + result.logs).distinctBy { it.id } else result.logs
                    current.update { it.copy(page = result.copy(logs = merged)) }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (version == pageVersion) current.update { it.copy(logsFailed = true) }
            } finally {
                if (version == pageVersion) current.update { it.copy(logsLoading = false) }
            }
        }
    }

    fun save(edit: WaterEdit, onSaved: () -> Unit) {
        val user = current.value.result ?: return
        if (!user.editable || current.value.saving || current.value.loading) return
        val version = accountVersion
        current.update { it.copy(saving = true, saveMessage = null) }
        scope.launch {
            try {
                val ok = source.update(user, edit)
                if (version != accountVersion) return@launch
                if (!ok) {
                    current.update { it.copy(saveMessage = "保存失败，请检查填写字段") }
                    return@launch
                }
                current.update { it.copy(saveMessage = "资料已保存，正在刷新") }
                val updated = try {
                    source.refresh(user.config())
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    null
                }
                if (version != accountVersion) return@launch
                if (updated != null) {
                    show(updated, bind = false)
                    current.update { it.copy(saveMessage = "个人资料已保存") }
                    onSaved()
                } else current.update { it.copy(saveMessage = "资料已保存，请手动刷新余额") }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (version == accountVersion) current.update { it.copy(saveMessage = "提交结果未知，请刷新核对") }
            } finally {
                if (version == accountVersion) current.update { it.copy(saving = false) }
            }
        }
    }
}
