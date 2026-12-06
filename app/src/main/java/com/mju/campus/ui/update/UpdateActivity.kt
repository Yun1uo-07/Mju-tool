package com.mju.campus.ui.update

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.OpenInBrowser
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.mju.campus.BuildConfig
import com.mju.campus.data.update.DownloadProgress
import com.mju.campus.data.update.SignatureCheckResult
import com.mju.campus.data.update.UpdateCheckResult
import com.mju.campus.data.update.UpdateInfo
import com.mju.campus.data.update.UpdateManager
import com.mju.campus.ui.theme.GlassButton
import com.mju.campus.ui.theme.GlassCard
import com.mju.campus.ui.theme.GlassChip
import com.mju.campus.ui.theme.GlassSectionLabel
import com.mju.campus.ui.theme.LiquidBackground
import com.mju.campus.ui.theme.LiquidColors
import com.mju.campus.ui.theme.LiquidTopBar
import com.mju.campus.ui.theme.MjuCampusTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale

class UpdateActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MjuCampusTheme {
                LiquidBackground(Modifier.fillMaxSize()) {
                    UpdateContent(onBack = { finish() })
                }
            }
        }
    }
}

private sealed interface UpdateUiState {
    data class Checking(val status: String = "正在连接镜像源检查更新…") : UpdateUiState
    data object UpToDate : UpdateUiState
    data class Available(val info: UpdateInfo) : UpdateUiState
    data class Downloading(
        val info: UpdateInfo,
        val status: String,
        val progress: DownloadProgress? = null
    ) : UpdateUiState

    data class Installing(val info: UpdateInfo, val file: File) : UpdateUiState
    data class SignatureMismatch(
        val info: UpdateInfo,
        val file: File,
        val installedSha: String,
        val apkSha: String
    ) : UpdateUiState
    data class Error(val message: String, val info: UpdateInfo? = null) : UpdateUiState
}

@Composable
private fun UpdateContent(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var state by remember { mutableStateOf<UpdateUiState>(UpdateUiState.Checking()) }
    /** null 表示自动按序优选所有镜像，非 null 表示优先从用户选定的镜像拉取。 */
    var selectedMirrorId by remember { mutableStateOf<String?>(null) }
    var activeJob by remember { mutableStateOf<Job?>(null) }

    fun openInBrowser(url: String) {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }
            .onFailure { Toast.makeText(context, "未找到可用浏览器", Toast.LENGTH_SHORT).show() }
    }

    fun check() {
        activeJob?.cancel()
        activeJob = scope.launch {
            state = UpdateUiState.Checking("正在通过可用镜像源检查最新版本…")
            state = try {
                val result = UpdateManager.check(
                    preferredMirrorId = selectedMirrorId,
                    onStatus = { statusText ->
                        scope.launch {
                            if (state is UpdateUiState.Checking) {
                                state = UpdateUiState.Checking(statusText)
                            }
                        }
                    }
                )
                when (result) {
                    is UpdateCheckResult.Available -> UpdateUiState.Available(result.info)
                    UpdateCheckResult.UpToDate -> UpdateUiState.UpToDate
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                UpdateUiState.Error(e.message ?: "检查更新失败")
            }
        }
    }

    fun downloadAndInstall(info: UpdateInfo, mirrorOverrideId: String? = selectedMirrorId) {
        activeJob?.cancel()
        activeJob = scope.launch {
            state = UpdateUiState.Downloading(
                info = info,
                status = "正在匹配最快镜像节点…"
            )
            try {
                val file = UpdateManager.download(
                    context = context,
                    info = info,
                    preferredMirrorId = mirrorOverrideId,
                    autoFallback = true,
                    onStatus = { statusText ->
                        scope.launch {
                            val cur = state as? UpdateUiState.Downloading ?: return@launch
                            state = cur.copy(status = statusText)
                        }
                    },
                    onProgress = { progress ->
                        scope.launch {
                            val cur = state as? UpdateUiState.Downloading ?: return@launch
                            state = cur.copy(
                                status = "正在从「${progress.mirrorName}」下载…",
                                progress = progress
                            )
                        }
                    }
                )
                val sigResult = UpdateManager.checkSignatureCompatibility(context, file)
                if (sigResult is SignatureCheckResult.Mismatch) {
                    state = UpdateUiState.SignatureMismatch(
                        info = info,
                        file = file,
                        installedSha = sigResult.installedShortSha,
                        apkSha = sigResult.apkShortSha
                    )
                } else {
                    state = UpdateUiState.Installing(info, file)
                    UpdateManager.install(context, file)
                }
            } catch (e: CancellationException) {
                // 用户主动取消或切换镜像，不显示错误页
            } catch (e: Exception) {
                state = UpdateUiState.Error(e.message ?: "下载或安装失败", info = info)
            }
        }
    }

    fun switchToNextMirror(info: UpdateInfo, currentMirrorId: String?) {
        val mirrors = UpdateManager.MIRRORS
        val curIdx = mirrors.indexOfFirst { it.id == (currentMirrorId ?: selectedMirrorId) }
        val next = mirrors[(curIdx + 1) % mirrors.size]
        selectedMirrorId = next.id
        Toast.makeText(context, "已切换至「${next.name}」", Toast.LENGTH_SHORT).show()
        downloadAndInstall(info, mirrorOverrideId = next.id)
    }

    LaunchedEffect(Unit) { check() }

    Column(Modifier.fillMaxSize()) {
        LiquidTopBar(
            title = "检查更新",
            subtitle = "当前版本 v${BuildConfig.VERSION_NAME} · 支持多镜像加速",
            onBack = {
                activeJob?.cancel()
                onBack()
            }
        )
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // ---------------- 1. 多镜像源选择器 ----------------
            GlassCard(contentPadding = PaddingValues(16.dp)) {
                GlassSectionLabel("下载镜像源（超时自动切下一个节点）")
                Spacer(Modifier.height(8.dp))
                Row(
                    Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    GlassChip(
                        label = "自动优选",
                        selected = selectedMirrorId == null,
                        accent = LiquidColors.Blue,
                        onClick = { selectedMirrorId = null }
                    )
                    UpdateManager.MIRRORS.forEach { mirror ->
                        GlassChip(
                            label = mirror.name,
                            selected = selectedMirrorId == mirror.id,
                            accent = if (mirror.id == "direct") LiquidColors.Indigo else LiquidColors.Teal,
                            onClick = { selectedMirrorId = mirror.id }
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
                val chosenDesc = selectedMirrorId?.let { id ->
                    UpdateManager.MIRRORS.firstOrNull { it.id == id }
                        ?.let { "当前优先使用：${it.name}（${it.subtitle}），限速或不可用时自动切换其他更快节点。" }
                } ?: "当前模式：并发竞速检查 + 下载前实测 8 个国内/香港节点吞吐，低速自动熔断切源。"
                Text(
                    chosenDesc,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // ---------------- 2. 检查与下载主卡片 ----------------
            GlassCard(contentPadding = PaddingValues(20.dp)) {
                when (val current = state) {
                    is UpdateUiState.Checking -> RowCenter {
                        CircularProgressIndicator(
                            modifier = Modifier.size(26.dp),
                            strokeWidth = 2.6.dp,
                            color = LiquidColors.Blue
                        )
                        Text(
                            current.status,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            "如某节点连接缓慢会自动切换，无需手动等待超时",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    UpdateUiState.UpToDate -> Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("已是最新版本", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text(
                            "当前 v${BuildConfig.VERSION_NAME}，暂时没有新的 Release。",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        GlassButton(
                            text = "重新检查",
                            icon = Icons.Outlined.Refresh,
                            onClick = { check() },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    is UpdateUiState.Available -> Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            "发现新版本：v${current.info.versionName}",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        val checkedMirrorName = current.info.checkedMirrorId?.let { id ->
                            UpdateManager.MIRRORS.firstOrNull { it.id == id }?.name
                        }
                        Text(
                            buildString {
                                append("当前 v${BuildConfig.VERSION_NAME} · ${current.info.assetName}")
                                if (checkedMirrorName != null) append("\n已通过「$checkedMirrorName」获取版本信息")
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (current.info.notes.isNotBlank()) {
                            Text(
                                current.info.notes,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        GlassButton(
                            text = "立即下载并安装",
                            icon = Icons.Outlined.CloudDownload,
                            onClick = { downloadAndInstall(current.info) },
                            primary = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        GlassButton(
                            text = "用浏览器下载（当前所选镜像）",
                            icon = Icons.Outlined.OpenInBrowser,
                            onClick = {
                                val mirror = UpdateManager.orderedMirrors(
                                    preferredMirrorId = selectedMirrorId,
                                    checkedMirrorId = current.info.checkedMirrorId
                                ).first()
                                openInBrowser(mirror.wrap(current.info.downloadUrl))
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    is UpdateUiState.Downloading -> Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        val prog = current.progress
                        val percentLabel = if (prog != null && prog.percent >= 0) "${prog.percent}%" else "下载中…"
                        Text(
                            "正在下载 v${current.info.versionName} · $percentLabel",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            current.status,
                            style = MaterialTheme.typography.bodySmall,
                            color = LiquidColors.Blue,
                            fontWeight = FontWeight.Medium
                        )
                        if (prog != null && prog.percent >= 0) {
                            LinearProgressIndicator(
                                progress = { prog.percent / 100f },
                                modifier = Modifier.fillMaxWidth()
                            )
                        } else {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        }
                        if (prog != null) {
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    if (prog.totalBytes > 0) {
                                        "${formatBytes(prog.downloadedBytes)} / ${formatBytes(prog.totalBytes)}"
                                    } else {
                                        "已下载 ${formatBytes(prog.downloadedBytes)}"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    if (prog.speedBytesPerSec > 0) "${formatBytes(prog.speedBytesPerSec)}/s" else "",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            GlassButton(
                                text = "换下一个镜像",
                                icon = Icons.Outlined.SwapHoriz,
                                onClick = { switchToNextMirror(current.info, prog?.mirrorId) },
                                modifier = Modifier.weight(1.2f)
                            )
                            GlassButton(
                                text = "取消",
                                onClick = {
                                    activeJob?.cancel()
                                    state = UpdateUiState.Available(current.info)
                                },
                                modifier = Modifier.weight(0.8f)
                            )
                        }
                    }

                    is UpdateUiState.Installing -> Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("安装包已就绪", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text(
                            "已拉起系统安装器。请在系统提示中允许并确认安装；旧安装包会在下次启动 App 时自动清理。",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        GlassButton(
                            text = "重新打开安装器",
                            onClick = { UpdateManager.install(context, current.file) },
                            primary = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        GlassButton(text = "完成", onClick = onBack, modifier = Modifier.fillMaxWidth())
                    }

                    is UpdateUiState.SignatureMismatch -> Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            "检测到安装包签名不一致",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = LiquidColors.Orange
                        )
                        Text(
                            "当前手机上已安装的版本（证书 ${current.installedSha}…）与新下载安装包（证书 ${current.apkSha}…）签名不同，直接覆盖会被系统拒绝。\n\n常见原因：旧版是测试/旧版随机签名包，新版已切换为统一正式签名。建议先在「我的 → 备份与数据」导出课表，卸载旧版后再安装新版，之后每次更新即可无痛覆盖。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        GlassButton(
                            text = "打开应用信息（卸载旧版）",
                            primary = true,
                            onClick = {
                                val intent = Intent(
                                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                    Uri.fromParts("package", context.packageName, null)
                                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                runCatching { context.startActivity(intent) }
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                        GlassButton(
                            text = "仍尝试直接打开安装器",
                            onClick = { UpdateManager.install(context, current.file) },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    is UpdateUiState.Error -> Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            if (current.info != null) "下载失败" else "检查更新失败",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            current.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                        if (current.info != null) {
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                GlassButton(
                                    text = "换镜像重试下载",
                                    icon = Icons.Outlined.SwapHoriz,
                                    onClick = { switchToNextMirror(current.info, selectedMirrorId) },
                                    primary = true,
                                    modifier = Modifier.weight(1.2f)
                                )
                                GlassButton(
                                    text = "重新检查",
                                    onClick = { check() },
                                    modifier = Modifier.weight(0.8f)
                                )
                            }
                        } else {
                            GlassButton(
                                text = "重新检查",
                                icon = Icons.Outlined.Refresh,
                                onClick = { check() },
                                primary = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        GlassButton(
                            text = "用浏览器打开 Release 页",
                            icon = Icons.Outlined.OpenInBrowser,
                            onClick = {
                                val target = current.info?.let { info ->
                                    UpdateManager.orderedMirrors(selectedMirrorId, info.checkedMirrorId)
                                        .first().wrap(info.downloadUrl)
                                } ?: UpdateManager.RELEASES_PAGE_URL
                                openInBrowser(target)
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RowCenter(content: @Composable () -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) { content() }
}

private fun formatBytes(bytes: Long): String {
    if (bytes < 1024L) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return String.format(Locale.US, "%.0f KB", kb)
    val mb = kb / 1024.0
    return String.format(Locale.US, "%.2f MB", mb)
}
