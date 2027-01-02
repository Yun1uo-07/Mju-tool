package com.mju.campus.ui.map

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Navigation
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.mju.campus.MainActivity
import com.mju.campus.R
import com.mju.design.theme.LocalMjuReducedMotion
import com.mju.design.theme.tabular
import org.json.JSONObject

/** 实时步行导航状态（由地图 WebView 经 MjuHost.onNavigationUpdate 推送）。 */
data class NavLiveState(
    val active: Boolean = false,
    val dest: String = "",
    val remainMeters: Int = 0,
    val totalMeters: Int = 0,
    val minutes: Int = 0,
    val nextStep: String = ""
) {
    val remainText: String
        get() = when {
            remainMeters <= 0 -> "已到达"
            remainMeters >= 1000 -> String.format("%.2f km", remainMeters / 1000.0)
            else -> "${remainMeters} m"
        }

    companion object {
        fun parse(json: String): NavLiveState? {
            if (json.isBlank()) return null
            return runCatching {
                val o = JSONObject(json)
                if (!o.optBoolean("active", false)) return null
                NavLiveState(
                    active = true,
                    dest = o.optString("dest", "目的地"),
                    remainMeters = o.optInt("remainMeters", 0),
                    totalMeters = o.optInt("totalMeters", 0),
                    minutes = o.optInt("minutes", 1),
                    nextStep = o.optString("nextStep", "沿路线步行")
                )
            }.getOrNull()
        }
    }
}

/**
 * 灵动岛 / 实况窗系统通知同步：
 * 发送常驻导航进度通知（HyperOS 超级岛、OriginOS 原子岛、ColorOS 流体云、Flyme 实况窗及
 * Android 15/16 Live Updates 会自动识别 CATEGORY_NAVIGATION 常驻进度并折叠为状态胶囊）。
 */
object NavNotificationHelper {
    private const val CHANNEL_ID = "mju_nav_live"
    private const val NOTIF_ID = 4102

    fun update(context: Context, state: NavLiveState?) {
        val mgr = context.getSystemService(NotificationManager::class.java) ?: return
        if (state == null || !state.active) {
            mgr.cancel(NOTIF_ID)
            return
        }
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(
                CHANNEL_ID,
                "校园导航实时进度",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "用于支持灵动岛 / 实况窗的手机实时展示步行剩余距离"
                setShowBadge(false)
            }
            mgr.createNotificationChannel(ch)
        }

        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pi = PendingIntent.getActivity(
            context,
            100,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val progressMax = state.totalMeters.coerceAtLeast(1)
        val walked = (state.totalMeters - state.remainMeters).coerceIn(0, progressMax)
        val summary = if (state.remainMeters <= 0) {
            "已到达 ${state.dest} 附近"
        } else {
            "还剩 ${state.remainText} · 约 ${state.minutes} 分钟 · ${state.nextStep}"
        }

        val extras = Bundle().apply {
            putBoolean("android.requestPromotedOngoing", true)
            putBoolean("android.liveActivity", true)
        }

        val notif = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setColor(0xFF0A84FF.toInt())
            .setContentTitle("导航前往 ${state.dest}")
            .setContentText(summary)
            .setSubText(if (state.remainMeters <= 0) "已到达" else "剩 ${state.remainText}")
            .setCategory(Notification.CATEGORY_NAVIGATION)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setProgress(progressMax, walked, false)
            .setContentIntent(pi)
            .addExtras(extras)
            .build()

        mgr.notify(NOTIF_ID, notif)
    }

    fun cancel(context: Context) {
        runCatching {
            context.getSystemService(NotificationManager::class.java)?.cancel(NOTIF_ID)
        }
    }
}

/**
 * 应用内顶部「灵动岛」实时导航胶囊：
 * 适配所有手机（含挖孔屏 / 灵动岛机型），常驻显示剩余距离、目的地与一键结束按钮。
 */
@Composable
fun NavigationIslandPill(
    state: NavLiveState?,
    onOpenRoute: () -> Unit,
    onStop: () -> Unit,
    modifier: Modifier = Modifier
) {
    val reducedMotion = LocalMjuReducedMotion.current
    AnimatedVisibility(
        visible = state?.active == true,
        enter = if (reducedMotion) fadeIn() else fadeIn() + scaleIn(initialScale = 0.88f),
        exit = if (reducedMotion) fadeOut() else fadeOut() + scaleOut(targetScale = 0.88f),
        modifier = modifier
    ) {
        val s = state ?: return@AnimatedVisibility
        Row(
            modifier = Modifier
                .widthIn(min = 210.dp, max = 350.dp)
                .clip(RoundedCornerShape(24.dp))
                .background(
                    Brush.horizontalGradient(
                        listOf(Color(0xF009111F), Color(0xF0111C33))
                    )
                )
                .border(1.dp, Color(0x664DA3FF), RoundedCornerShape(24.dp))
                .clickable(onClick = onOpenRoute)
                .padding(horizontal = 12.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(24.dp)
                    .clip(CircleShape)
                    .background(Brush.linearGradient(listOf(Color(0xFF4DA3FF), Color(0xFF37E0C8)))),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Filled.Navigation,
                    contentDescription = "导航中",
                    tint = Color(0xFF07111F),
                    modifier = Modifier.size(14.dp)
                )
            }
            Column(Modifier.weight(1f, fill = false)) {
                Text(
                    text = if (s.remainMeters <= 0) "已到达 · ${s.dest}" else "剩 ${s.remainText} · ${s.minutes}分钟",
                    color = Color.White,
                    style = androidx.compose.material3.MaterialTheme.typography.labelLarge.tabular(),
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${s.dest} · ${s.nextStep}",
                    color = Color(0xFFAEC4E8),
                    fontSize = 10.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(2.dp))
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0x33F87171))
                    .clickable(onClick = onStop)
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                contentAlignment = Alignment.Center
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    Icon(
                        Icons.Filled.Close,
                        contentDescription = "结束导航",
                        tint = Color(0xFFFCA5A5),
                        modifier = Modifier.size(13.dp)
                    )
                    Text(
                        text = "结束",
                        color = Color(0xFFFCA5A5),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}
