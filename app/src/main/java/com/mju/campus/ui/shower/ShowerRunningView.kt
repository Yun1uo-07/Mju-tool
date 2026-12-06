package com.mju.campus.ui.shower

import android.app.Activity
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bluetooth
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.PowerSettingsNew
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material.icons.outlined.WbSunny
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mju.campus.data.shower.ShowerUsageState
import com.mju.campus.ui.theme.GlassButton
import com.mju.campus.ui.theme.GlassCard
import com.mju.campus.ui.theme.LiquidColors
import kotlinx.coroutines.delay

/**
 * 洗浴中沉浸式控制视图（含计时器、自动关停倒计时、屏幕常亮开关、误返回拦截）。
 */
@Composable
fun ShowerRunningPanel(
    state: ShowerUsageState.Running,
    keepScreenOn: Boolean,
    onToggleKeepScreenOn: (Boolean) -> Unit,
    onStop: () -> Unit,
    onBackConfirmed: () -> Unit
) {
    val context = LocalContext.current
    var nowMillis by remember(state.startedAtMillis) { mutableLongStateOf(System.currentTimeMillis()) }
    var showBackConfirm by remember { mutableStateOf(false) }

    // 仅在前台且用户开启常亮时持有 FLAG_KEEP_SCREEN_ON，退出即释放
    DisposableEffect(keepScreenOn) {
        val window = (context as? Activity)?.window
        if (keepScreenOn) {
            window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        onDispose {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    LaunchedEffect(state.startedAtMillis) {
        while (true) {
            nowMillis = System.currentTimeMillis()
            delay(1_000L)
        }
    }

    BackHandler {
        showBackConfirm = true
    }

    val elapsed = state.elapsedSeconds(nowMillis)
    val autoTotal = state.autoCloseSeconds
    val autoRemain = if (autoTotal != null && autoTotal > 0) {
        (autoTotal - elapsed).coerceAtLeast(0L)
    } else null

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        GlassCard(
            tint = if (state.isBle) LiquidColors.Indigo else LiquidColors.Teal,
            contentPadding = PaddingValues(22.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(
                            (if (state.isBle) LiquidColors.Indigo else LiquidColors.Blue).copy(alpha = 0.16f)
                        )
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Icon(
                        if (state.isBle) Icons.Outlined.Bluetooth else Icons.Outlined.Cloud,
                        contentDescription = null,
                        tint = if (state.isBle) LiquidColors.Indigo else LiquidColors.Blue,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        if (state.isBle) "蓝牙直连出水中" else "云端出水中",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = if (state.isBle) LiquidColors.Indigo else LiquidColors.Blue
                    )
                }
                if (state.preDeduct.isPositive()) {
                    Text(
                        "预扣 ${state.preDeduct.withSymbol()}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Spacer(Modifier.height(14.dp))
            Text(
                state.deviceName,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            if (!state.feeDescription.isNullOrBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    "费率：${state.feeDescription}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Spacer(Modifier.height(20.dp))
            Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                Text(
                    text = formatDuration(elapsed),
                    fontSize = 46.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            Spacer(Modifier.height(8.dp))
            Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                Text(
                    text = if (state.orderNo.isNotBlank()) "订单号 ${state.orderNo}" else "设备已开阀，结束请点击下方关水",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (autoRemain != null && autoTotal != null && autoTotal > 0) {
                Spacer(Modifier.height(16.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        "闲置自动关停参考",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        "剩余 ${formatDuration(autoRemain)}",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = if (autoRemain < 60L) LiquidColors.Orange else LiquidColors.Blue
                    )
                }
                Spacer(Modifier.height(6.dp))
                LinearProgressIndicator(
                    progress = { (autoRemain.toFloat() / autoTotal.toFloat()).coerceIn(0f, 1f) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(50)),
                    color = if (autoRemain < 60L) LiquidColors.Orange else LiquidColors.Blue,
                    trackColor = Color.White.copy(alpha = 0.25f)
                )
            }

            Spacer(Modifier.height(22.dp))
            GlassButton(
                text = "结束洗浴并结算",
                primary = true,
                icon = Icons.Outlined.PowerSettingsNew,
                modifier = Modifier.fillMaxWidth(),
                onClick = onStop
            )
        }

        // 屏幕常亮开关卡片
        GlassCard(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    Icon(
                        Icons.Outlined.WbSunny,
                        contentDescription = null,
                        tint = LiquidColors.Orange,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(10.dp))
                    Column {
                        Text(
                            "洗浴中保持屏幕常亮",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            "离开本页后自动恢复系统息屏设置",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Switch(checked = keepScreenOn, onCheckedChange = onToggleKeepScreenOn)
            }
        }
    }

    if (showBackConfirm) {
        AlertDialog(
            onDismissRequest = { showBackConfirm = false },
            title = { Text("热水仍在使用中") },
            text = {
                Text(
                    if (state.isBle) {
                        "当前为蓝牙直连出水，离开页面不会自动关水。返回后再进本页仍可恢复关水。"
                    } else {
                        "当前水表仍处于开阀状态，离开页面不会自动停水。确定先离开吗？"
                    }
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showBackConfirm = false
                    onBackConfirmed()
                }) { Text("先离开") }
            },
            dismissButton = {
                TextButton(onClick = { showBackConfirm = false }) { Text("留在此页") }
            }
        )
    }
}

@Composable
fun ShowerBusyProgressPanel(title: String, detail: String) {
    GlassCard(tint = LiquidColors.Blue, contentPadding = PaddingValues(24.dp)) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            CircularProgressIndicator(
                color = LiquidColors.Blue,
                strokeWidth = 3.dp,
                modifier = Modifier.size(34.dp)
            )
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text(
                detail,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
fun ShowerUncertainPanel(
    state: ShowerUsageState.Uncertain,
    onVerify: () -> Unit,
    onRetryClose: () -> Unit
) {
    GlassCard(tint = LiquidColors.Orange, contentPadding = PaddingValues(20.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                Icons.Outlined.WarningAmber,
                contentDescription = null,
                tint = LiquidColors.Orange,
                modifier = Modifier.size(22.dp)
            )
            Spacer(Modifier.width(8.dp))
            Text(
                "设备状态待核对（${state.deviceName}）",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
        }
        Spacer(Modifier.height(10.dp))
        Text(
            state.reason,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(Modifier.height(16.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            GlassButton(
                text = "刷新核对状态",
                primary = !state.canRetryClose,
                icon = Icons.Outlined.Refresh,
                modifier = Modifier.weight(1f),
                onClick = onVerify
            )
            if (state.canRetryClose) {
                GlassButton(
                    text = "重试关阀",
                    primary = true,
                    icon = Icons.Outlined.PowerSettingsNew,
                    modifier = Modifier.weight(1f),
                    onClick = onRetryClose
                )
            }
        }
    }
}

fun formatDuration(totalSeconds: Long): String {
    val s = totalSeconds.coerceAtLeast(0L)
    val h = s / 3600L
    val m = (s % 3600L) / 60L
    val sec = s % 60L
    return if (h > 0L) "%02d:%02d:%02d".format(h, m, sec) else "%02d:%02d".format(m, sec)
}
