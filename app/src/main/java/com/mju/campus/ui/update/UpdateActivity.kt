package com.mju.campus.ui.update

import android.content.Intent
import android.net.Uri
import android.os.Bundle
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
import androidx.compose.foundation.layout.navigationBarsPadding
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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import com.mju.campus.BuildConfig
import com.mju.campus.data.update.AndroidUpdates
import com.mju.campus.data.update.UpdateInfo
import com.mju.campus.feature.update.UpdateFeature
import com.mju.campus.feature.update.UpdateUiState
import com.mju.design.theme.GlassButton
import com.mju.design.theme.GlassButtonSize
import com.mju.design.theme.GlassButtonVariant
import com.mju.design.theme.GlassCard
import com.mju.design.theme.GlassChip
import com.mju.design.theme.GlassSectionLabel
import com.mju.design.theme.GlassSurfaceLevel
import com.mju.design.theme.LiquidBackground
import com.mju.design.theme.LiquidColors
import com.mju.design.theme.MjuPageScaffold
import com.mju.design.theme.MjuSpacing
import com.mju.design.theme.tabular
import com.mju.campus.ui.theme.MjuCampusTheme
import java.util.Locale

class UpdateActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val feature = UpdateFeature(lifecycleScope, AndroidUpdates(applicationContext))
        feature.check()
        setContent {
            MjuCampusTheme {
                LiquidBackground(Modifier.fillMaxSize()) {
                    UpdateContent(feature, onBack = { finish() })
                }
            }
        }
    }
}

@Composable
private fun UpdateContent(feature: UpdateFeature, onBack: () -> Unit) {
    val context = LocalContext.current
    val state by feature.state.collectAsState()
    val selectedMirrorId by feature.selectedMirrorId.collectAsState()

    fun openInBrowser(url: String) {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }
            .onFailure { Toast.makeText(context, "未找到可用浏览器", Toast.LENGTH_SHORT).show() }
    }

    fun switchToNextMirror(info: UpdateInfo, currentMirrorId: String?) {
        val name = feature.nextMirror(info, currentMirrorId)
        Toast.makeText(context, "已切换至「$name」", Toast.LENGTH_SHORT).show()
    }

    MjuPageScaffold(
        title = "检查更新",
        subtitle = "当前版本 v${BuildConfig.VERSION_NAME} · 支持多镜像加速",
        onBack = {
            feature.cancel()
            onBack()
        }
    ) { pad ->
        Column(
            Modifier
                .padding(pad)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = MjuSpacing.screenHorizontal)
                .padding(top = MjuSpacing.xs, bottom = MjuSpacing.bottomSafe),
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
                        onClick = { feature.select(null) }
                    )
                    feature.mirrors.forEach { mirror ->
                        GlassChip(
                            label = mirror.name,
                            selected = selectedMirrorId == mirror.id,
                            accent = if (mirror.id == "direct") LiquidColors.Indigo else LiquidColors.Teal,
                            onClick = { feature.select(mirror.id) }
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
                val chosenDesc = selectedMirrorId?.let { id ->
                    feature.mirrors.firstOrNull { it.id == id }
                        ?.let { "当前优先使用：${it.name}（${it.subtitle}），限速或不可用时自动切换其他更快节点。" }
                } ?: "当前模式：并发竞速检查 + 下载前实测 8 个国内/香港节点吞吐，低速自动熔断切源。"
                Text(
                    chosenDesc,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // ---------------- 2. 检查与下载 HERO 主卡片 ----------------
            GlassCard(
                level = GlassSurfaceLevel.HERO,
                contentPadding = PaddingValues(20.dp)
            ) {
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
                            onClick = feature::check,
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
                            feature.mirrors.firstOrNull { it.id == id }?.name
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
                            onClick = { feature.download(current.info) },
                            primary = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        GlassButton(
                            text = "用浏览器下载（当前所选镜像）",
                            icon = Icons.Outlined.OpenInBrowser,
                            onClick = {
                                openInBrowser(feature.browserUrl(current.info))
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    is UpdateUiState.Downloading -> Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        val prog = current.progress
                        val percentLabel = if (prog != null && prog.percent >= 0) "${prog.percent}%" else "下载中…"
                        Text(
                            "正在下载 v${current.info.versionName} · $percentLabel",
                            style = MaterialTheme.typography.titleMedium.tabular(),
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
                                    style = MaterialTheme.typography.labelSmall.tabular(),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    if (prog.speedBytesPerSec > 0) "${formatBytes(prog.speedBytesPerSec)}/s" else "",
                                    style = MaterialTheme.typography.labelSmall.tabular(),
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
                                variant = GlassButtonVariant.TONAL,
                                size = GlassButtonSize.COMPACT,
                                onClick = { switchToNextMirror(current.info, prog?.mirrorId) },
                                modifier = Modifier.weight(1.3f)
                            )
                            GlassButton(
                                text = "取消",
                                variant = GlassButtonVariant.SECONDARY,
                                size = GlassButtonSize.COMPACT,
                                onClick = {
                                    feature.cancel()
                                },
                                modifier = Modifier.weight(0.75f)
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
                            onClick = feature::reopen,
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
                            "当前应用证书 ${current.installedSha}… 与下载的安装包证书 ${current.apkSha}… 不同，无法覆盖安装。请确认版本来源。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        GlassButton(
                            text = "重新检查更新",
                            primary = true,
                            onClick = feature::check,
                            modifier = Modifier.fillMaxWidth()
                        )
                        GlassButton(
                            text = "查看发布页",
                            onClick = { openInBrowser(feature.browserUrl(null)) },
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
                                    onClick = feature::check,
                                    modifier = Modifier.weight(0.8f)
                                )
                            }
                        } else {
                            GlassButton(
                                text = "重新检查",
                                icon = Icons.Outlined.Refresh,
                                onClick = feature::check,
                                primary = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        GlassButton(
                            text = "用浏览器打开 Release 页",
                            icon = Icons.Outlined.OpenInBrowser,
                            onClick = {
                                openInBrowser(feature.browserUrl(current.info))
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
