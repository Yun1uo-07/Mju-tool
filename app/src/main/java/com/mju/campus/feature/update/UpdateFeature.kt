package com.mju.campus.feature.update

import com.mju.campus.data.update.DownloadProgress
import com.mju.campus.data.update.SignatureCheckResult
import com.mju.campus.data.update.UpdateCheckResult
import com.mju.campus.data.update.UpdateInfo
import com.mju.campus.data.update.UpdateSource
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

internal sealed interface UpdateUiState {
    data class Checking(val status: String = "正在连接镜像源检查更新…") : UpdateUiState
    data object UpToDate : UpdateUiState
    data class Available(val info: UpdateInfo) : UpdateUiState
    data class Downloading(
        val info: UpdateInfo,
        val status: String,
        val progress: DownloadProgress? = null
    ) : UpdateUiState

    data class Installing(val info: UpdateInfo) : UpdateUiState
    data class SignatureMismatch(
        val info: UpdateInfo,
        val installedSha: String,
        val apkSha: String
    ) : UpdateUiState
    data class Error(val message: String, val info: UpdateInfo? = null) : UpdateUiState
}

/** 生命周期跟随更新窗口。回调发回发起请求的协程，切源或关闭时一起取消。 */
internal class UpdateFeature(private val scope: CoroutineScope, private val source: UpdateSource) {
    private val current = MutableStateFlow<UpdateUiState>(UpdateUiState.Checking())
    val state = current.asStateFlow()
    private val preferred = MutableStateFlow<String?>(null)
    val selectedMirrorId = preferred.asStateFlow()
    val mirrors get() = source.mirrors
    private var active: Job? = null
    private var ready: File? = null

    fun select(id: String?) {
        if (id == null || mirrors.any { it.id == id }) preferred.value = id
    }

    fun browserUrl(info: UpdateInfo?) = source.browserUrl(info, preferred.value)

    fun check() {
        active?.cancel()
        ready = null
        val mirror = preferred.value
        current.value = UpdateUiState.Checking("正在通过可用镜像源检查最新版本…")
        active = scope.launch {
            try {
                val result = source.check(mirror) { text ->
                    launch {
                        if (current.value is UpdateUiState.Checking) current.value = UpdateUiState.Checking(text)
                    }
                }
                ensureActive()
                current.value = when (result) {
                    is UpdateCheckResult.Available -> UpdateUiState.Available(result.info)
                    UpdateCheckResult.UpToDate -> UpdateUiState.UpToDate
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ensureActive()
                current.value = UpdateUiState.Error(e.message ?: "检查更新失败")
            }
        }
    }

    fun nextMirror(info: UpdateInfo, from: String?): String {
        val index = mirrors.indexOfFirst { it.id == (from ?: preferred.value) }
        val next = mirrors[(index + 1) % mirrors.size]
        select(next.id)
        download(info)
        return next.name
    }

    fun download(info: UpdateInfo) {
        active?.cancel()
        ready = null
        val mirror = preferred.value
        current.value = UpdateUiState.Downloading(info, "正在匹配最快镜像节点…")
        active = scope.launch {
            try {
                val file = source.download(
                    info, mirror,
                    status = { text ->
                        launch {
                            val old = current.value as? UpdateUiState.Downloading
                            if (old != null) current.value = old.copy(status = text)
                        }
                    },
                    progress = { value ->
                        launch {
                            val old = current.value as? UpdateUiState.Downloading
                            if (old != null) current.value = old.copy(
                                status = "正在从「${value.mirrorName}」下载…", progress = value
                            )
                        }
                    }
                )
                ensureActive()
                verifyAndOpen(info, file)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ensureActive()
                current.value = UpdateUiState.Error(e.message ?: "下载或安装失败", info)
            }
        }
    }

    private suspend fun verifyAndOpen(info: UpdateInfo, file: File) {
        val signature = source.signature(file)
        currentCoroutineContext().ensureActive()
        current.value = when (signature) {
            is SignatureCheckResult.Mismatch ->
                UpdateUiState.SignatureMismatch(info, signature.installedShortSha, signature.apkShortSha)
            SignatureCheckResult.Unknown -> UpdateUiState.Error("无法验证安装包签名，请重新下载", info)
            SignatureCheckResult.Compatible -> {
                source.install(file)
                ready = file
                UpdateUiState.Installing(info)
            }
        }
    }

    fun reopen() {
        val info = (current.value as? UpdateUiState.Installing)?.info ?: return
        val file = ready ?: return
        if (active?.isActive == true) return
        active = scope.launch {
            try {
                verifyAndOpen(info, file)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ensureActive()
                current.value = UpdateUiState.Error(e.message ?: "打开安装器失败", info)
            }
        }
    }

    fun cancel() {
        active?.cancel()
        val loading = current.value as? UpdateUiState.Downloading ?: return
        current.value = UpdateUiState.Available(loading.info)
    }
}
