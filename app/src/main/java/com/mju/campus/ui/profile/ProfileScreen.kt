package com.mju.campus.ui.profile

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Email
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.PersonOutline
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mju.campus.BuildConfig
import com.mju.campus.R
import com.mju.campus.data.GpaFormula
import com.mju.campus.data.PeriodTime
import com.mju.campus.data.ScheduleTiming
import com.mju.campus.data.Weeks
import com.mju.campus.data.name
import com.mju.campus.ui.MainViewModel
import com.mju.campus.ui.update.UpdateActivity
import com.mju.campus.ui.theme.GlassButton
import com.mju.campus.ui.theme.GlassCard
import com.mju.campus.ui.theme.GlassChip
import com.mju.campus.ui.theme.GlassDivider
import com.mju.campus.ui.theme.GlassSectionLabel
import com.mju.campus.ui.theme.GlassTextField
import com.mju.campus.ui.theme.LiquidColors
import com.mju.campus.ui.theme.LiquidTopBar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

private enum class ProfilePage(val title: String, val subtitle: String? = null) {
    HOME("我的"),
    SCHEDULE("课表与学期", "开学日期、总周数与显示偏好"),
    TIMING("作息时间预设", "仅影响当前学期，支持保存与撤回"),
    REMINDERS("上课提醒", "使用系统闹钟调度，不常驻后台"),
    APPEARANCE("外观与护眼主题", "预设配色、自定义主色与柔和度调节"),
    DATA("备份与数据", "仅导出课表与笔记，凭据不离开本机"),
    ABOUT("关于、开源与隐私", "闽江校园通 · v${BuildConfig.VERSION_NAME}")
}

private const val GITHUB_URL = "https://github.com/Yun1uo-07/Mju-tool"
private const val FEEDBACK_EMAIL = "z772395@gmail.com"

/** 把任意时间戳回退到所在周的周一 00:00。 */
private fun mondayOf(millis: Long): Long {
    val cal = Calendar.getInstance().apply {
        timeInMillis = millis
        firstDayOfWeek = Calendar.MONDAY
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }
    val dow = cal.get(Calendar.DAY_OF_WEEK)
    val delta = if (dow == Calendar.SUNDAY) -6 else Calendar.MONDAY - dow
    cal.add(Calendar.DAY_OF_MONTH, delta)
    return cal.timeInMillis
}

private fun mondayMillis(): Long {
    val cal = Calendar.getInstance()
    cal.firstDayOfWeek = Calendar.MONDAY
    cal.set(Calendar.DAY_OF_WEEK, Calendar.MONDAY)
    cal.set(Calendar.HOUR_OF_DAY, 0)
    cal.set(Calendar.MINUTE, 0)
    cal.set(Calendar.SECOND, 0)
    cal.set(Calendar.MILLISECOND, 0)
    return cal.timeInMillis
}

private fun fmtDate(millis: Long): String {
    if (millis <= 0L) return "未设置"
    val cal = Calendar.getInstance().apply { timeInMillis = millis }
    return "${cal.get(Calendar.YEAR)}-${cal.get(Calendar.MONTH) + 1}-${cal.get(Calendar.DAY_OF_MONTH)}"
}

private fun fmtSyncTime(millis: Long): String {
    if (millis <= 0L) return "尚未同步"
    return SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(millis))
}

private fun fmtBalance(v: Double): String =
    if (v == v.toLong().toDouble()) "%.0f".format(v) else "%.2f".format(v)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileScreen(
    vm: MainViewModel,
    onOpenJiaowu: () -> Unit,
    onOpenWidgetStudio: () -> Unit,
    onOpenOnboarding: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val settings by vm.settings.collectAsState()
    val jwglConfig by vm.jwglConfig.collectAsState()
    val studentProfile by vm.studentProfile.collectAsState()
    val scheduleTiming by vm.scheduleTiming.collectAsState()
    val schedulePresets by vm.schedulePresets.collectAsState()
    val canUndoTiming by vm.canUndoTiming.collectAsState()
    val courses by vm.courses.collectAsState()
    val notes by vm.notes.collectAsState()
    val selectedTerm by vm.selectedTerm.collectAsState()
    val appearance by vm.appearance.collectAsState()

    var currentPage by rememberSaveable { mutableStateOf(ProfilePage.HOME) }
    val homeScrollState = rememberScrollState()
    val scheduleScrollState = rememberScrollState()
    val appearanceScrollState = rememberScrollState()
    var confirmClear by remember { mutableStateOf(false) }
    var showDatePicker by remember { mutableStateOf(false) }
    var showProfileDialog by remember { mutableStateOf(false) }
    var editName by remember(settings.studentName) { mutableStateOf(settings.studentName) }
    var editFormulaId by remember(settings.gpaFormulaId) { mutableStateOf(settings.gpaFormulaId) }
    var backupStatus by remember { mutableStateOf("") }

    BackHandler(enabled = currentPage != ProfilePage.HOME) {
        currentPage = if (currentPage == ProfilePage.TIMING) ProfilePage.SCHEDULE else ProfilePage.HOME
    }

    // 打开「后台检查课表」或「上课提醒」时申请通知权限（Android 13+ 必须）
    val notifPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ -> /* 拒绝也不阻塞保存，只是收不到通知 */ }

    val exportBackupLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val res = runCatching {
                val json = vm.exportBackupJson()
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(json.toByteArray(Charsets.UTF_8))
                    } ?: error("无法打开目标文件")
                }
            }
            backupStatus = if (res.isSuccess) "备份已导出（不含密码与会话）"
            else "导出失败：${res.exceptionOrNull()?.message.orEmpty()}"
            Toast.makeText(context, backupStatus, Toast.LENGTH_SHORT).show()
        }
    }

    val importBackupLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val raw = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openInputStream(uri)?.use {
                        it.readBytes().toString(Charsets.UTF_8)
                    }.orEmpty()
                }.getOrDefault("")
            }
            if (raw.isBlank()) {
                backupStatus = "读取备份文件失败"
                return@launch
            }
            vm.importBackupJson(raw) { _, msg ->
                backupStatus = msg
                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
            }
        }
    }

    val currentWeek = remember(settings.weekStartMillis, settings.totalWeeks) {
        Weeks.currentWeek(settings.weekStartMillis, settings.totalWeeks)
    }
    val weekSummary = when {
        settings.weekStartMillis <= 0L -> "未设开学日"
        currentWeek > 0 -> "第 $currentWeek / ${settings.totalWeeks} 周"
        else -> "共 ${settings.totalWeeks} 周"
    }
    val enabledReminderCount = listOf(
        settings.remindBeforeClass,
        settings.remindAtClassStart,
        settings.remindEarlyMorning
    ).count { it }

    Scaffold(
        containerColor = Color.Transparent,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            LiquidTopBar(
                title = currentPage.title,
                subtitle = if (currentPage == ProfilePage.HOME) {
                    "${selectedTerm.label} · $weekSummary"
                } else {
                    currentPage.subtitle
                },
                onBack = if (currentPage == ProfilePage.HOME) null else {
                    {
                        currentPage = if (currentPage == ProfilePage.TIMING) ProfilePage.SCHEDULE else ProfilePage.HOME
                    }
                }
            )
        }
    ) { pad ->
        AnimatedContent(
            targetState = currentPage,
            modifier = Modifier
                .padding(pad)
                .fillMaxSize(),
            transitionSpec = {
                val forward = targetState != ProfilePage.HOME
                if (forward) {
                    (fadeIn(tween(170, easing = FastOutSlowInEasing)) +
                        slideInHorizontally(tween(190, easing = FastOutSlowInEasing)) { it / 14 })
                        .togetherWith(fadeOut(tween(120)))
                } else {
                    (fadeIn(tween(160)) +
                        slideInHorizontally(tween(170)) { -it / 16 })
                        .togetherWith(
                            fadeOut(tween(120)) +
                                slideOutHorizontally(tween(160)) { it / 14 }
                        )
                }
            },
            label = "profile-page"
        ) { page ->
            val pageScrollState = when (page) {
                ProfilePage.HOME -> homeScrollState
                ProfilePage.SCHEDULE -> scheduleScrollState
                ProfilePage.APPEARANCE -> appearanceScrollState
                else -> rememberScrollState()
            }
            Column(
                Modifier
                    .fillMaxSize()
                    .verticalScroll(pageScrollState)
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 30.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                when (page) {
                    ProfilePage.HOME -> {
                        // -------- 顶部个人名片卡 --------
                        GlassCard(
                            tint = LiquidColors.Blue,
                            contentPadding = PaddingValues(18.dp),
                            onClick = {
                                editName = settings.studentName
                                editFormulaId = settings.gpaFormulaId
                                showProfileDialog = true
                            }
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    Modifier
                                        .size(58.dp)
                                        .clip(RoundedCornerShape(18.dp))
                                        .background(Color.White.copy(alpha = 0.62f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Image(
                                        painter = painterResource(R.drawable.mju_logo),
                                        contentDescription = "闽江大学校徽",
                                        modifier = Modifier.size(46.dp)
                                    )
                                }
                                Spacer(Modifier.width(14.dp))
                                Column(Modifier.weight(1f)) {
                                    val displayName = settings.studentName.ifBlank { studentProfile.name }
                                    Text(
                                        displayName.ifBlank { "点击设置昵称" },
                                        style = MaterialTheme.typography.titleLarge,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Spacer(Modifier.height(3.dp))
                                    val sid = jwglConfig.username.ifBlank { studentProfile.studentId }
                                    val deptClass = listOf(
                                        studentProfile.department,
                                        studentProfile.major.ifBlank { studentProfile.className }
                                    ).filter { it.isNotBlank() }.joinToString(" · ")
                                    Text(
                                        listOfNotNull(
                                            sid.takeIf { it.isNotBlank() }?.let { "学号 $it" },
                                            deptClass.takeIf { it.isNotBlank() },
                                            weekSummary
                                        ).joinToString(" · "),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Icon(
                                    Icons.Outlined.Edit,
                                    contentDescription = "编辑个人资料",
                                    tint = LiquidColors.Blue,
                                    modifier = Modifier.size(20.dp)
                                )
                            }

                            Spacer(Modifier.height(14.dp))
                            GlassDivider(alpha = 0.22f)
                            Spacer(Modifier.height(12.dp))

                            // 极简本学期进度光条（Apple ID 卡片克制美学，点击直达学期设置）
                            val totalWeeks = settings.totalWeeks.coerceAtLeast(1)
                            val clampedWeek = currentWeek.coerceIn(0, totalWeeks)
                            val targetProgress = when {
                                settings.weekStartMillis <= 0L -> 0f
                                clampedWeek <= 0 -> 0f
                                else -> (clampedWeek.toFloat() / totalWeeks.toFloat()).coerceIn(0f, 1f)
                            }
                            val animatedProgress by animateFloatAsState(
                                targetValue = targetProgress,
                                animationSpec = tween(420, easing = FastOutSlowInEasing),
                                label = "term-progress"
                            )
                            val percentText = if (settings.weekStartMillis <= 0L) {
                                "点击设置开学日 ›"
                            } else {
                                "${(targetProgress * 100).toInt()}%"
                            }

                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .clickable { currentPage = ProfilePage.SCHEDULE }
                                    .padding(vertical = 2.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        "${selectedTerm.label} · $weekSummary",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Medium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        percentText,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = LiquidColors.Blue
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(6.dp)
                                        .clip(RoundedCornerShape(50))
                                        .background(
                                            MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)
                                        )
                                ) {
                                    if (animatedProgress > 0.01f) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth(animatedProgress.coerceAtLeast(0.05f))
                                                .height(6.dp)
                                                .clip(RoundedCornerShape(50))
                                                .background(
                                                    Brush.horizontalGradient(
                                                        listOf(
                                                            LiquidColors.Blue,
                                                            LiquidColors.Indigo,
                                                            LiquidColors.Teal
                                                        )
                                                    )
                                                )
                                        )
                                    }
                                }
                            }
                        }

                        // -------- 分区 1：教务与课表 --------
                        SettingsGroup(title = "教务与课表") {
                            SettingsNavRow(
                                title = "教务账号与同步",
                                subtitle = if (jwglConfig.username.isNotBlank()) {
                                    "学号 ${jwglConfig.username} · ${fmtSyncTime(jwglConfig.lastSync)}"
                                } else {
                                    "登录正方教务，自动导入本学期课表"
                                },
                                value = if (jwglConfig.cookieEnc.isNotBlank()) "已连接" else "未登录",
                                valueColor = if (jwglConfig.cookieEnc.isNotBlank()) LiquidColors.Mint else LiquidColors.Orange,
                                icon = Icons.Outlined.School,
                                iconTint = LiquidColors.Blue,
                                divider = true,
                                onClick = onOpenJiaowu
                            )
                            SettingsNavRow(
                                title = "课表与学期设置",
                                subtitle = "开学日期 · 总周数 · 周末与周次过滤 · 后台检查",
                                value = "${settings.totalWeeks} 周",
                                icon = Icons.Outlined.CalendarMonth,
                                iconTint = LiquidColors.Indigo,
                                divider = true,
                                onClick = { currentPage = ProfilePage.SCHEDULE }
                            )
                            SettingsNavRow(
                                title = "上课提醒",
                                subtitle = "课前 15 分钟 / 准点 / 晚间早八提醒",
                                value = if (enabledReminderCount == 0) "已关闭" else "已开 $enabledReminderCount 项",
                                valueColor = if (enabledReminderCount > 0) LiquidColors.Blue else MaterialTheme.colorScheme.onSurfaceVariant,
                                icon = Icons.Outlined.NotificationsActive,
                                iconTint = LiquidColors.Orange,
                                divider = true,
                                onClick = { currentPage = ProfilePage.REMINDERS }
                            )
                            SettingsNavRow(
                                title = "外观与护眼主题",
                                subtitle = "明暗模式 · 柔和预设 · 主色 · 光斑与雾感",
                                value = com.mju.campus.data.AppThemePresets.resolve(appearance.presetId).name,
                                valueColor = MaterialTheme.colorScheme.primary,
                                icon = Icons.Outlined.Palette,
                                iconTint = MaterialTheme.colorScheme.primary,
                                divider = true,
                                onClick = { currentPage = ProfilePage.APPEARANCE }
                            )
                            SettingsNavRow(
                                title = "桌面小组件装扮",
                                subtitle = "背景颜色 · 透明度 · 液态光斑 · 相册磨砂 · 单组件定制",
                                value = "液态玻璃",
                                valueColor = LiquidColors.Teal,
                                icon = Icons.Outlined.Palette,
                                iconTint = LiquidColors.Teal,
                                divider = false,
                                onClick = onOpenWidgetStudio
                            )
                        }

                        // -------- 分区 2：个人与数据 --------
                        SettingsGroup(title = "个人与数据") {
                            SettingsNavRow(
                                title = "个人资料与偏好",
                                subtitle = "本地昵称 · 默认绩点换算公式",
                                value = settings.studentName.ifBlank { "未设置" },
                                icon = Icons.Outlined.PersonOutline,
                                iconTint = LiquidColors.Purple,
                                divider = true,
                                onClick = {
                                    editName = settings.studentName
                                    editFormulaId = settings.gpaFormulaId
                                    showProfileDialog = true
                                }
                            )
                            SettingsNavRow(
                                title = "重新运行初次设置",
                                subtitle = "分步引导配置教务、宿舍服务、驿站与提醒",
                                icon = Icons.Outlined.AutoAwesome,
                                iconTint = LiquidColors.Blue,
                                divider = true,
                                onClick = onOpenOnboarding
                            )
                            SettingsNavRow(
                                title = "备份与数据管理",
                                subtitle = "课表 ${courses.size} 门 · 笔记 ${notes.size} 条 · 导出或清空",
                                icon = Icons.Outlined.CloudDownload,
                                iconTint = LiquidColors.Mint,
                                divider = true,
                                onClick = { currentPage = ProfilePage.DATA }
                            )
                            SettingsNavRow(
                                title = "关于、开源与隐私",
                                subtitle = "开源仓库 · 反馈邮箱 · 本地加密说明 · v${BuildConfig.VERSION_NAME}",
                                icon = Icons.Outlined.Info,
                                iconTint = MaterialTheme.colorScheme.onSurfaceVariant,
                                divider = false,
                                onClick = { currentPage = ProfilePage.ABOUT }
                            )
                        }
                    }

                    // ==================== 二级页：课表与学期 ====================
                    ProfilePage.SCHEDULE -> {
                        SettingsGroup(title = "学期信息") {
                            SettingsValueRow(label = "当前学期", value = selectedTerm.label, divider = true)
                            SettingsNavRow(
                                title = "开学第一周（周一）",
                                subtitle = "若所选日期非周一，会自动对齐到该周周一",
                                value = fmtDate(settings.weekStartMillis),
                                valueColor = LiquidColors.Blue,
                                icon = Icons.Outlined.CalendarMonth,
                                iconTint = LiquidColors.Blue,
                                divider = true,
                                onClick = { showDatePicker = true }
                            )
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column {
                                    Text("学期总周数", style = MaterialTheme.typography.bodyLarge)
                                    Text(
                                        "用于周次切换上限与当前周计算",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    IconButton(onClick = {
                                        if (settings.totalWeeks > 1) {
                                            vm.saveSettings(settings.copy(totalWeeks = settings.totalWeeks - 1))
                                        }
                                    }) { Icon(Icons.Filled.Remove, contentDescription = "减少") }
                                    Text(
                                        "${settings.totalWeeks} 周",
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.width(46.dp),
                                        textAlign = TextAlign.Center
                                    )
                                    IconButton(onClick = {
                                        if (settings.totalWeeks < 30) {
                                            vm.saveSettings(settings.copy(totalWeeks = settings.totalWeeks + 1))
                                        }
                                    }) { Icon(Icons.Filled.Add, contentDescription = "增加") }
                                }
                            }
                        }

                        SettingsGroup(title = "显示与自动检查") {
                            SettingsSwitchRow(
                                title = "显示周末",
                                subtitle = "在课表网格中展示周六与周日",
                                checked = settings.showWeekend,
                                divider = true,
                                onCheckedChange = { vm.saveSettings(settings.copy(showWeekend = it)) }
                            )
                            SettingsSwitchRow(
                                title = "只看当前周",
                                subtitle = "关闭后同时显示非本周的课程",
                                checked = settings.filterByWeek,
                                divider = true,
                                onCheckedChange = { vm.saveSettings(settings.copy(filterByWeek = it)) }
                            )
                            SettingsSwitchRow(
                                title = "后台检查课表变动",
                                subtitle = if (settings.rememberJwglPassword) {
                                    "每 3 小时检查一次，老师调课或换教室会发通知"
                                } else {
                                    "需先在教务登录页勾选「记住密码」，否则会话过期后无法续查"
                                },
                                checked = settings.autoCheckSchedule,
                                divider = false,
                                onCheckedChange = { on ->
                                    if (on && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                        notifPermLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                                    }
                                    vm.saveSettings(settings.copy(autoCheckSchedule = on))
                                }
                            )
                        }

                        SettingsGroup(title = "作息时间") {
                            SettingsNavRow(
                                title = "作息预设与节次时间",
                                subtitle = "仅应用到当前学期（8–16 节，支持撤回）",
                                value = "${scheduleTiming.count} 节",
                                icon = Icons.Outlined.Schedule,
                                iconTint = LiquidColors.Blue,
                                divider = false,
                                onClick = { currentPage = ProfilePage.TIMING }
                            )
                        }
                    }

                    // ==================== 二级页：作息时间预设 ====================
                    ProfilePage.TIMING -> {
                        TimingPresetsPage(
                            currentTiming = scheduleTiming,
                            presets = schedulePresets,
                            canUndo = canUndoTiming,
                            onApply = { timing ->
                                vm.applyScheduleTiming(timing) { _, msg ->
                                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                }
                            },
                            onUndo = {
                                vm.undoScheduleTiming { _, msg ->
                                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                }
                            },
                            onSavePreset = { name, timing ->
                                vm.saveSchedulePreset(name, timing) { _, msg ->
                                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                }
                            },
                            onDeletePreset = { id -> vm.deleteSchedulePreset(id) }
                        )
                    }

                    // ==================== 二级页：上课提醒 ====================
                    ProfilePage.REMINDERS -> {
                        var healthTick by remember { mutableStateOf(0) }
                        var calBusy by remember { mutableStateOf(false) }
                        var calStatusMsg by remember { mutableStateOf<String?>(null) }
                        var pendingCalAction by remember { mutableStateOf<(() -> Unit)?>(null) }
                        val calPermLauncher = rememberLauncherForActivityResult(
                            ActivityResultContracts.RequestMultiplePermissions()
                        ) { grants ->
                            val granted = grants.values.all { it }
                            val act = pendingCalAction
                            pendingCalAction = null
                            if (granted) {
                                act?.invoke()
                            } else {
                                Toast.makeText(context, "未授予系统日历权限，无法写入课表日程", Toast.LENGTH_SHORT).show()
                            }
                        }

                        fun runWithCalendarPerm(action: () -> Unit) {
                            if (com.mju.campus.notify.CalendarSyncHelper.hasCalendarPermission(context)) {
                                action()
                            } else {
                                pendingCalAction = action
                                calPermLauncher.launch(
                                    arrayOf(
                                        android.Manifest.permission.READ_CALENDAR,
                                        android.Manifest.permission.WRITE_CALENDAR
                                    )
                                )
                            }
                        }

                        val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
                        androidx.compose.runtime.DisposableEffect(lifecycleOwner) {
                            val obs = androidx.lifecycle.LifecycleEventObserver { _, ev ->
                                if (ev == androidx.lifecycle.Lifecycle.Event.ON_RESUME) healthTick++
                            }
                            lifecycleOwner.lifecycle.addObserver(obs)
                            onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
                        }
                        val health = remember(healthTick) {
                            com.mju.campus.notify.ReminderAlarms.checkHealth(context)
                        }
                        val currentStyle = settings.resolvedReminderStyle
                        val nextAlarm = remember(courses, settings, scheduleTiming, healthTick) {
                            com.mju.campus.notify.ClassReminders.nextReminderPreview(
                                courses = courses,
                                settings = settings,
                                periodTimes = scheduleTiming.toPairs()
                            )
                        }

                        // 1. 推荐方案：一键写入手机系统日历（0 后台、0 耗电、MIUI 永不杀）
                        GlassCard(
                            tint = LiquidColors.Teal,
                            contentPadding = PaddingValues(16.dp)
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text(
                                    "零耗电方案 · 同步到手机系统日历（推荐）",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = LiquidColors.Teal
                                )
                                Text(
                                    "把本学期课表写入手机自带日历（含课前 15 分钟横幅提醒）。完全不占本 App 后台、零额外耗电，划掉 App 依然 100% 准时，还自动联动负一屏与手环手表。",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    GlassButton(
                                        text = if (calBusy) "正在写入…" else "一键写入系统日历",
                                        primary = true,
                                        enabled = !calBusy,
                                        onClick = {
                                            runWithCalendarPerm {
                                                calBusy = true
                                                scope.launch {
                                                    val res = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                                        com.mju.campus.notify.CalendarSyncHelper.syncCoursesToSystemCalendar(
                                                            context = context,
                                                            courses = courses,
                                                            settings = settings,
                                                            periodTimes = scheduleTiming.toPairs(),
                                                            remindBeforeMinutes = 15
                                                        )
                                                    }
                                                    calBusy = false
                                                    calStatusMsg = res.message
                                                    Toast.makeText(context, res.message, Toast.LENGTH_LONG).show()
                                                }
                                            }
                                        },
                                        modifier = Modifier.weight(1.35f)
                                    )
                                    GlassButton(
                                        text = "清理日程",
                                        enabled = !calBusy,
                                        onClick = {
                                            runWithCalendarPerm {
                                                calBusy = true
                                                scope.launch {
                                                    val res = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                                        com.mju.campus.notify.CalendarSyncHelper.clearSyncedEvents(context)
                                                    }
                                                    calBusy = false
                                                    calStatusMsg = res.message
                                                    Toast.makeText(context, res.message, Toast.LENGTH_SHORT).show()
                                                }
                                            }
                                        },
                                        modifier = Modifier.weight(0.65f)
                                    )
                                }
                                if (!calStatusMsg.isNullOrBlank()) {
                                    Text(
                                        calStatusMsg!!,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = LiquidColors.Teal
                                    )
                                }
                            }
                        }

                        // 2. App 内提醒方式（默认仅震动无声横幅，教室不尴尬） + 唯一测试按钮
                        GlassCard(
                            tint = LiquidColors.Blue,
                            contentPadding = PaddingValues(16.dp)
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text(
                                    "提醒声音方式（教室不社死）",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold
                                )
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    com.mju.campus.data.ReminderStyle.entries.forEach { st ->
                                        GlassChip(
                                            label = st.label,
                                            selected = currentStyle == st,
                                            accent = if (st == com.mju.campus.data.ReminderStyle.SOUND) LiquidColors.Orange else LiquidColors.Blue,
                                            onClick = {
                                                vm.saveSettings(settings.copy(reminderStyle = st.code))
                                            }
                                        )
                                    }
                                }
                                Text(
                                    currentStyle.subtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    GlassButton(
                                        text = "立即预览",
                                        onClick = {
                                            if (!com.mju.campus.notify.ReminderAlarms.canPostNotifications(context)) {
                                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                                    notifPermLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                                                }
                                                Toast.makeText(context, "请先开启通知权限", Toast.LENGTH_SHORT).show()
                                            } else {
                                                com.mju.campus.notify.ReminderAlarms.sendStylePreviewNotification(context, currentStyle)
                                                Toast.makeText(context, "已按「${currentStyle.label}」发出一则提醒预览", Toast.LENGTH_SHORT).show()
                                            }
                                        },
                                        modifier = Modifier.weight(1f)
                                    )
                                    GlassButton(
                                        text = "15 秒锁屏实测",
                                        primary = true,
                                        onClick = {
                                            if (!com.mju.campus.notify.ReminderAlarms.canPostNotifications(context)) {
                                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                                    notifPermLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                                                }
                                                Toast.makeText(context, "请先开启通知权限", Toast.LENGTH_SHORT).show()
                                            } else {
                                                val mode = com.mju.campus.notify.ReminderAlarms.scheduleDelayedSelfTest(context, 15)
                                                Toast.makeText(
                                                    context,
                                                    "已设 15 秒后提醒（$mode），现在可锁屏验证是否准时弹出",
                                                    Toast.LENGTH_LONG
                                                ).show()
                                            }
                                        },
                                        modifier = Modifier.weight(1.25f)
                                    )
                                }
                            }
                        }

                        // 3. App 定时提醒开关
                        SettingsGroup(title = "App 内定时提醒") {
                            SettingsSwitchRow(
                                title = "课前 15 分钟提醒",
                                subtitle = "在每节课开始前 15 分钟发出通知",
                                checked = settings.remindBeforeClass,
                                divider = true,
                                onCheckedChange = { on ->
                                    if (on && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                        notifPermLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                                    }
                                    vm.saveSettings(settings.copy(remindBeforeClass = on))
                                }
                            )
                            SettingsSwitchRow(
                                title = "准点上课提醒",
                                subtitle = "到达上课时间点时发出通知",
                                checked = settings.remindAtClassStart,
                                divider = true,
                                onCheckedChange = { on ->
                                    if (on && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                        notifPermLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                                    }
                                    vm.saveSettings(settings.copy(remindAtClassStart = on))
                                }
                            )
                            SettingsSwitchRow(
                                title = "前一天 22:00 提醒明天早八",
                                subtitle = "次日有第 1–2 节课时提前一晚提醒",
                                checked = settings.remindEarlyMorning,
                                divider = false,
                                onCheckedChange = { on ->
                                    if (on && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                        notifPermLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                                    }
                                    vm.saveSettings(settings.copy(remindEarlyMorning = on))
                                }
                            )
                        }

                        // 4. MIUI / 国产系统后台定时放行体检（说明零常驻耗电）
                        GlassCard(
                            tint = if (health.allGood) LiquidColors.Mint else LiquidColors.Orange,
                            contentPadding = PaddingValues(16.dp)
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    "定时唤醒权限检查",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = if (health.allGood) LiquidColors.Mint else LiquidColors.Orange
                                )
                                Text(
                                    "已升级为系统 AlarmClock 闹钟级唤醒（免受 Doze 9 分钟限流与 MIUI 对齐延迟）；平时不常驻后台，放行「自启动 / 省电无限制」仅用于在到点时准时唤醒发通知。",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                ReminderHealthRow(
                                    label = "通知发送权限",
                                    ok = health.notificationsEnabled,
                                    actionText = "去开启",
                                    onAction = {
                                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                            notifPermLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                                        }
                                        com.mju.campus.notify.ReminderAlarms.openNotificationSettings(context)
                                    }
                                )
                                ReminderHealthRow(
                                    label = "悬浮横幅显示（点击检查本渠道）",
                                    ok = false,
                                    actionText = "去检查",
                                    onAction = {
                                        com.mju.campus.notify.ReminderAlarms.openChannelSettings(context, currentStyle)
                                    }
                                )
                                if (health.isMiuiOrChineseOem) {
                                    ReminderHealthRow(
                                        label = "自启动管理（MIUI 12.5 定时必开）",
                                        ok = false,
                                        actionText = "去放行",
                                        onAction = {
                                            com.mju.campus.notify.ReminderAlarms.openAutostartSettings(context)
                                        }
                                    )
                                }
                                if (health.needsExactAlarmSetting) {
                                    ReminderHealthRow(
                                        label = "精确闹钟权限（Android 12+）",
                                        ok = health.exactAlarmAllowed,
                                        actionText = "去授权",
                                        onAction = {
                                            com.mju.campus.notify.ReminderAlarms.openExactAlarmSettings(context)
                                        }
                                    )
                                }
                                ReminderHealthRow(
                                    label = "省电策略无限制（防息屏拦截）",
                                    ok = health.ignoringBatteryOptimizations,
                                    actionText = "去设置",
                                    onAction = {
                                        com.mju.campus.notify.ReminderAlarms.openBatteryOptimizationSettings(context)
                                    }
                                )
                                GlassDivider()
                                val nextText = if (nextAlarm != null) {
                                    val fmt = java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.getDefault())
                                    val (title, _) = com.mju.campus.notify.ClassReminders.formatNotificationContent(nextAlarm)
                                    "下一次 App 定时唤醒：${fmt.format(java.util.Date(nextAlarm.triggerAtMillis))} · ${nextAlarm.course.name}（$title）"
                                } else if (!settings.remindBeforeClass && !settings.remindAtClassStart && !settings.remindEarlyMorning) {
                                    "当前未开启 App 内定时提醒（可直接使用上方「系统日历」零耗电方案）"
                                } else if (courses.isEmpty()) {
                                    "当前暂无课表数据，请先同步教务课表"
                                } else {
                                    "未来 7 天暂无待触发课程"
                                }
                                Text(
                                    nextText,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    // ==================== 二级页：外观与护眼主题 ====================
                    ProfilePage.APPEARANCE -> {
                        AppearanceSection(
                            config = appearance,
                            onUpdate = { vm.saveAppearance(it) },
                            onSyncToWidgets = { isDark ->
                                vm.syncAppearanceToWidgets(appearance, isDark)
                            },
                            onReset = {
                                vm.saveAppearance(com.mju.campus.data.AppAppearanceConfig())
                            }
                        )
                    }

                    // ==================== 二级页：备份与数据 ====================
                    ProfilePage.DATA -> {
                        SettingsGroup(title = "本地备份与恢复") {
                            SettingsNavRow(
                                title = "导出备份文件 (.json)",
                                subtitle = "当前共 ${courses.size} 门课、${notes.size} 条笔记（不含密码与 Cookie）",
                                icon = Icons.Outlined.CloudDownload,
                                iconTint = LiquidColors.Blue,
                                divider = true,
                                onClick = { exportBackupLauncher.launch("mju-campus-backup.json") }
                            )
                            SettingsNavRow(
                                title = "从备份文件恢复",
                                subtitle = "选择之前导出的 mju-campus-backup.json",
                                icon = Icons.Outlined.UploadFile,
                                iconTint = LiquidColors.Mint,
                                divider = false,
                                onClick = { importBackupLauncher.launch(arrayOf("application/json", "*/*")) }
                            )
                        }

                        if (backupStatus.isNotBlank()) {
                            Text(
                                backupStatus,
                                style = MaterialTheme.typography.labelMedium,
                                color = LiquidColors.Blue,
                                modifier = Modifier.padding(horizontal = 4.dp)
                            )
                        }

                        SettingsGroup(title = "危险操作") {
                            SettingsNavRow(
                                title = "清空本机全部数据",
                                subtitle = "删除所有课程、成绩、笔记、设置与全部登录会话",
                                icon = Icons.Outlined.DeleteOutline,
                                iconTint = LiquidColors.Red,
                                titleColor = LiquidColors.Red,
                                divider = false,
                                onClick = { confirmClear = true }
                            )
                        }
                    }

                    // ==================== 二级页：关于与隐私 ====================
                    ProfilePage.ABOUT -> {
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .padding(vertical = 8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Box(
                                Modifier
                                    .size(72.dp)
                                    .clip(RoundedCornerShape(22.dp))
                                    .background(Color.White.copy(alpha = 0.7f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Image(
                                    painter = painterResource(R.drawable.mju_logo),
                                    contentDescription = "闽江大学校徽",
                                    modifier = Modifier.size(56.dp)
                                )
                            }
                            Spacer(Modifier.height(2.dp))
                            Text("闽江校园通", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                            Text(
                                "版本 v${BuildConfig.VERSION_NAME}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        SettingsGroup(title = "数据与隐私") {
                            SettingsNavRow(
                                title = "凭据本地加密",
                                subtitle = "教务密码/会话与学习通 Cookie 均通过 Android Keystore AES-GCM 加密存在独立 mju_secure 存储，不上传服务器、不进云备份",
                                icon = Icons.Outlined.Security,
                                iconTint = LiquidColors.Mint,
                                divider = true
                            )
                            SettingsValueRow(label = "已接入服务", value = "教务 · 学习通 · 校园地图 · 电费 · 直饮水", divider = false)
                        }

                        val openLink: (String) -> Unit = { url ->
                            runCatching {
                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                            }.onFailure {
                                Toast.makeText(context, "没有可打开该链接的应用", Toast.LENGTH_SHORT).show()
                            }
                        }

                        SettingsGroup(title = "版本与更新") {
                            SettingsNavRow(
                                title = "检查更新",
                                subtitle = "从 GitHub Releases 检查、下载并安装新版本",
                                value = "检查",
                                valueColor = LiquidColors.Blue,
                                icon = Icons.Outlined.CloudDownload,
                                iconTint = LiquidColors.Blue,
                                divider = false,
                                onClick = {
                                    context.startActivity(
                                        Intent(context, UpdateActivity::class.java)
                                    )
                                }
                            )
                        }

                        SettingsGroup(title = "开源与反馈") {
                            SettingsNavRow(
                                title = "GitHub 开源仓库",
                                subtitle = GITHUB_URL,
                                value = "打开",
                                valueColor = LiquidColors.Blue,
                                icon = Icons.Outlined.Code,
                                iconTint = LiquidColors.Blue,
                                divider = true,
                                onClick = { openLink(GITHUB_URL) }
                            )
                            SettingsNavRow(
                                title = "反馈邮箱",
                                subtitle = FEEDBACK_EMAIL,
                                value = "写信",
                                valueColor = LiquidColors.Mint,
                                icon = Icons.Outlined.Email,
                                iconTint = LiquidColors.Mint,
                                divider = true,
                                onClick = { openLink("mailto:$FEEDBACK_EMAIL") }
                            )
                            SettingsValueRow(label = "开源许可", value = "MIT License", divider = false)
                        }

                        Text(
                            "闽江校园通以 MIT 协议开源，欢迎提交 Issue / PR。App 不收集、不上传任何个人数据。",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 4.dp)
                        )
                    }
                }
            }
        }
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("确认清空？") },
            text = { Text("将删除本机所有课程、成绩、笔记与登录会话，无法恢复。") },
            confirmButton = {
                TextButton(onClick = {
                    vm.clearAll()
                    confirmClear = false
                    Toast.makeText(context, "已清空本机全部数据", Toast.LENGTH_SHORT).show()
                }) { Text("清空", color = LiquidColors.Red) }
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = false }) { Text("取消") }
            }
        )
    }

    if (showDatePicker) {
        val pickerState = rememberDatePickerState(
            initialSelectedDateMillis = if (settings.weekStartMillis > 0L) settings.weekStartMillis
            else mondayMillis()
        )
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(onClick = {
                    val picked = pickerState.selectedDateMillis
                    if (picked != null) {
                        vm.saveSettings(settings.copy(weekStartMillis = mondayOf(picked)))
                    }
                    showDatePicker = false
                }) { Text("确定") }
            },
            dismissButton = {
                TextButton(onClick = { showDatePicker = false }) { Text("取消") }
            }
        ) {
            DatePicker(state = pickerState, showModeToggle = false)
        }
    }

    if (showProfileDialog) {
        ProfileEditDialog(
            name = editName,
            onNameChange = { editName = it },
            studentId = jwglConfig.username,
            formulaId = editFormulaId,
            onFormulaChange = { editFormulaId = it },
            onDismiss = { showProfileDialog = false },
            onSave = {
                val chosen = GpaFormula.byId(editFormulaId)
                vm.saveSettings(
                    settings.copy(
                        studentName = editName.trim(),
                        gpaFormulaId = chosen.id,
                        gpaOffset = chosen.offset,
                        gpaDivisor = chosen.divisor,
                        gpaMaxPoint = chosen.maxPoint
                    )
                )
                showProfileDialog = false
                Toast.makeText(context, "个人资料已保存", Toast.LENGTH_SHORT).show()
            }
        )
    }
}

@Composable
private fun SettingsGroup(
    title: String,
    content: @Composable ColumnScope.() -> Unit
) {
    Column {
        GlassSectionLabel(title, modifier = Modifier.padding(bottom = 4.dp))
        GlassCard(contentPadding = PaddingValues(0.dp), content = content)
    }
}

@Composable
private fun SettingsNavRow(
    title: String,
    subtitle: String? = null,
    value: String? = null,
    valueColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    titleColor: Color = MaterialTheme.colorScheme.onSurface,
    icon: ImageVector,
    iconTint: Color,
    divider: Boolean,
    onClick: (() -> Unit)? = null
) {
    Row(
        Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 16.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(34.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(iconTint.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(19.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                color = titleColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!subtitle.isNullOrBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (!value.isNullOrBlank()) {
            Spacer(Modifier.width(8.dp))
            Text(
                value,
                style = MaterialTheme.typography.labelMedium,
                color = valueColor,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (onClick != null) {
            Spacer(Modifier.width(4.dp))
            Icon(
                Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                modifier = Modifier.size(20.dp)
            )
        }
    }
    if (divider) {
        GlassDivider(modifier = Modifier.padding(start = 62.dp), alpha = 0.22f)
    }
}

@Composable
private fun SettingsSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    divider: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(2.dp))
            Text(
                subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
    if (divider) {
        GlassDivider(modifier = Modifier.padding(horizontal = 16.dp), alpha = 0.22f)
    }
}

@Composable
private fun SettingsValueRow(label: String, value: String, divider: Boolean) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(12.dp))
        Text(
            value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            textAlign = TextAlign.End
        )
    }
    if (divider) {
        GlassDivider(modifier = Modifier.padding(horizontal = 16.dp), alpha = 0.22f)
    }
}

/** 个人资料与偏好编辑弹窗：昵称 + 默认绩点公式。 */
@Composable
private fun ProfileEditDialog(
    name: String,
    onNameChange: (String) -> Unit,
    studentId: String,
    formulaId: String,
    onFormulaChange: (String) -> Unit,
    onDismiss: () -> Unit,
    onSave: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("个人资料与偏好") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    if (studentId.isNotBlank()) "教务学号：$studentId（本机加密保存，不上传服务器）"
                    else "信息仅保存在本机，不会上传。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                GlassTextField(
                    value = name,
                    onValueChange = onNameChange,
                    label = "昵称",
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    "默认绩点公式",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    GpaFormula.PRESETS.forEach { preset ->
                        GlassChip(
                            label = preset.displayName,
                            selected = formulaId == preset.id,
                            onClick = { onFormulaChange(preset.id) }
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onSave) { Text("保存") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

@Composable
private fun TimingPresetsPage(
    currentTiming: ScheduleTiming,
    presets: List<com.mju.campus.data.ScheduleTimePreset>,
    canUndo: Boolean,
    onApply: (ScheduleTiming) -> Unit,
    onUndo: () -> Unit,
    onSavePreset: (String, ScheduleTiming) -> Unit,
    onDeletePreset: (String) -> Unit
) {
    var draft by remember(currentTiming) { mutableStateOf(currentTiming) }
    var showSaveDialog by remember { mutableStateOf(false) }
    var presetName by remember { mutableStateOf("") }
    val validationErr = remember(draft) { draft.validate(requireComplete = false) }
    val builtIn = remember { ScheduleTiming.builtInPresets() }

    SettingsGroup(title = "快速套用预设") {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                builtIn.forEach { preset ->
                    GlassChip(
                        label = preset.name,
                        selected = draft == preset.timing,
                        onClick = { draft = preset.timing }
                    )
                }
            }
            if (presets.isNotEmpty()) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    presets.forEach { preset ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            GlassChip(
                                label = preset.name,
                                selected = draft == preset.timing,
                                onClick = { draft = preset.timing }
                            )
                            IconButton(
                                onClick = { onDeletePreset(preset.id) },
                                modifier = Modifier.size(26.dp)
                            ) {
                                Icon(
                                    Icons.Outlined.DeleteOutline,
                                    contentDescription = "删除预设",
                                    tint = LiquidColors.Red,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    SettingsGroup(title = "节次与时间（24小时制 HH:mm）") {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text("每日总节数", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = {
                    if (draft.count > ScheduleTiming.MIN_PERIODS) {
                        draft = draft.withCount(draft.count - 1)
                    }
                }) { Icon(Icons.Filled.Remove, contentDescription = "减少节数") }
                Text("${draft.count} 节", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                IconButton(onClick = {
                    if (draft.count < ScheduleTiming.MAX_PERIODS) {
                        draft = draft.withCount(draft.count + 1)
                    }
                }) { Icon(Icons.Filled.Add, contentDescription = "增加节数") }
            }
        }
        GlassDivider(Modifier.padding(horizontal = 16.dp), alpha = 0.22f)
        draft.times.forEachIndexed { idx, pt ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    "第${pt.period}节",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.width(46.dp)
                )
                OutlinedTextField(
                    value = pt.start,
                    onValueChange = { v ->
                        val next = draft.times.map {
                            if (it.period == pt.period) it.copy(start = v.take(5)) else it
                        }
                        draft = draft.copy(times = next)
                    },
                    placeholder = { Text("08:30") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                Text("—", color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedTextField(
                    value = pt.end,
                    onValueChange = { v ->
                        val next = draft.times.map {
                            if (it.period == pt.period) it.copy(end = v.take(5)) else it
                        }
                        draft = draft.copy(times = next)
                    },
                    placeholder = { Text("09:15") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
            }
            if (idx != draft.times.lastIndex) {
                GlassDivider(Modifier.padding(horizontal = 16.dp), alpha = 0.16f)
            }
        }
    }

    if (validationErr != null) {
        Text(
            validationErr,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier.padding(horizontal = 4.dp)
        )
    }

    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        GlassButton(
            text = "应用到当前学期",
            onClick = { onApply(draft) },
            primary = true,
            enabled = validationErr == null,
            modifier = Modifier.weight(1f)
        )
        GlassButton(
            text = "存为预设",
            onClick = {
                presetName = ""
                showSaveDialog = true
            },
            enabled = validationErr == null,
            modifier = Modifier.weight(0.75f)
        )
    }
    if (canUndo) {
        GlassButton(
            text = "撤回上次作息更改",
            onClick = onUndo,
            modifier = Modifier.fillMaxWidth()
        )
    }

    if (showSaveDialog) {
        AlertDialog(
            onDismissRequest = { showSaveDialog = false },
            title = { Text("保存为作息预设") },
            text = {
                OutlinedTextField(
                    value = presetName,
                    onValueChange = { presetName = it.take(ScheduleTiming.PRESET_NAME_LIMIT) },
                    label = { Text("预设名称（最多 32 字）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    onSavePreset(presetName, draft)
                    showSaveDialog = false
                }) { Text("保存") }
            },
            dismissButton = {
                TextButton(onClick = { showSaveDialog = false }) { Text("取消") }
            }
        )
    }
}

@Composable
private fun ReminderHealthRow(
    label: String,
    ok: Boolean,
    actionText: String,
    onAction: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f)
        )
        Spacer(Modifier.width(8.dp))
        if (ok) {
            Text(
                "已就绪",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = LiquidColors.Mint
            )
        } else {
            TextButton(
                onClick = onAction,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp)
            ) {
                Text(
                    actionText,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = LiquidColors.Orange
                )
            }
        }
    }
}
