package com.mju.campus.ui.update

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import com.mju.campus.data.update.UpdateCheckResult
import com.mju.campus.data.update.UpdateInfo
import com.mju.campus.data.update.UpdateManager
import com.mju.campus.ui.theme.GlassButton
import com.mju.campus.ui.theme.GlassCard
import com.mju.campus.ui.theme.LiquidBackground
import com.mju.campus.ui.theme.LiquidColors
import com.mju.campus.ui.theme.LiquidTopBar
import com.mju.campus.ui.theme.MjuCampusTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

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
    data object Checking : UpdateUiState
    data object UpToDate : UpdateUiState
    data class Available(val info: UpdateInfo) : UpdateUiState
    data class Downloading(val percent: Int) : UpdateUiState
    data object Installing : UpdateUiState
    data class Error(val message: String) : UpdateUiState
}

@Composable
private fun UpdateContent(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var state by remember { mutableStateOf<UpdateUiState>(UpdateUiState.Checking) }

    fun check() {
        scope.launch {
            state = UpdateUiState.Checking
            state = try {
                when (val result = UpdateManager.check()) {
                    is UpdateCheckResult.Available -> UpdateUiState.Available(result.info)
                    UpdateCheckResult.UpToDate -> UpdateUiState.UpToDate
                }
            } catch (e: Exception) {
                UpdateUiState.Error(e.message ?: "检查更新失败")
            }
        }
    }

    fun downloadAndInstall(info: UpdateInfo) {
        scope.launch {
            state = UpdateUiState.Downloading(0)
            try {
                val file = UpdateManager.download(context, info) { percent ->
                    scope.launch { state = UpdateUiState.Downloading(percent) }
                }
                state = UpdateUiState.Installing
                UpdateManager.install(context, file)
            } catch (e: Exception) {
                state = UpdateUiState.Error(e.message ?: "下载或安装失败")
            }
        }
    }

    LaunchedEffect(Unit) { check() }

    // 检查到新版本后自动开始下载；下载完成直接拉起系统安装器，用户只需确认安装。
    LaunchedEffect(state) {
        val available = state as? UpdateUiState.Available ?: return@LaunchedEffect
        delay(700)
        downloadAndInstall(available.info)
    }

    Column(Modifier.fillMaxSize()) {
        LiquidTopBar(
            title = "检查更新",
            subtitle = "当前版本 v${BuildConfig.VERSION_NAME}",
            onBack = onBack
        )
        Column(
            Modifier
                .fillMaxSize()
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            GlassCard(contentPadding = PaddingValues(20.dp)) {
                when (val current = state) {
                    UpdateUiState.Checking -> RowCenter {
                        CircularProgressIndicator(
                            modifier = Modifier.size(24.dp),
                            strokeWidth = 2.5.dp,
                            color = LiquidColors.Blue
                        )
                        Text("正在检查最新版本…", style = MaterialTheme.typography.bodyMedium)
                    }

                    UpdateUiState.UpToDate -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("已是最新版本", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text(
                            "当前 v${BuildConfig.VERSION_NAME}，暂时没有新的 Release。",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        GlassButton(text = "重新检查", onClick = { check() }, modifier = Modifier.fillMaxWidth())
                    }

                    is UpdateUiState.Available -> Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            "发现新版本：v${current.info.versionName}",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            "当前 v${BuildConfig.VERSION_NAME} · 安装包 ${current.info.assetName}",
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
                            text = "下载并安装",
                            onClick = { downloadAndInstall(current.info) },
                            primary = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    is UpdateUiState.Downloading -> Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            "正在下载新版本… ${current.percent}%",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        LinearProgressIndicator(
                            progress = { current.percent / 100f },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Text(
                            "下载完成后会打开系统安装器；请在系统提示中允许安装。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    UpdateUiState.Installing -> Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("安装器已打开", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text(
                            "请在系统安装页面确认安装。安装完成后，旧安装包会在下次启动 App 时自动清理。",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        GlassButton(text = "完成", onClick = onBack, modifier = Modifier.fillMaxWidth())
                    }

                    is UpdateUiState.Error -> Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("检查更新失败", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text(
                            current.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                        GlassButton(text = "重试", onClick = { check() }, modifier = Modifier.fillMaxWidth())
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
