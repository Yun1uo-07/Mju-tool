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
import androidx.compose.material.icons.automirrored.outlined.EventNote
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.Calculate
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Email
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.LocalLaundryService
import androidx.compose.material.icons.outlined.MeetingRoom
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.PersonOutline
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Shower
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material.icons.outlined.WaterDrop
import androidx.compose.material.icons.outlined.Widgets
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
    onOpenGrades: () -> Unit,
    onOpenExams: () -> Unit,
    onOpenServices: () -> Unit,
    onOpenComprehensive: () -> Unit,
    onOpenClassroom: () -> Unit,
    onOpenElectricity: () -> Unit,
    onOpenWater: () -> Unit,
    onOpenWasher: () -> Unit,
    onOpenShower: () -> Unit,
    onOpenWidgetStudio: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val settings by vm.settings.collectAsState()
    val jwglConfig by vm.jwglConfig.collectAsState()
    val whqConfig by vm.whqConfig.collectAsState()
    val waterConfig by vm.waterConfig.collectAsState()
    val washerConfig by vm.washerConfig.collectAsState()
    val leshuangConfig by vm.leshuangConfig.collectAsState()
    val washerPlatform by vm.washerPlatform.collectAsState()
    val showerConfig by vm.showerConfig.collectAsState()
    val grades by vm.grades.collectAsState()
    val exams by vm.exams.collectAsState()
    val studentProfile by vm.studentProfile.collectAsState()
    val scheduleTiming by vm.scheduleTiming.collectAsState()
    val schedulePresets by vm.schedulePresets.collectAsState()
    val canUndoTiming by vm.canUndoTiming.collectAsState()
    val courses by vm.courses.collectAsState()
    val notes by vm.notes.collectAsState()
    val selectedTerm by vm.selectedTerm.collectAsState()

    var currentPage by rememberSaveable { mutableStateOf(ProfilePage.HOME) }
    val homeScrollState = rememberScrollState()
    val scheduleScrollState = rememberScrollState()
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
                            GlassDivider(alpha = 0.25f)
                            Spacer(Modifier.height(12.dp))

                            // 三栏状态概览（点击直达）
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                ProfileStatPill(
                                    label = "本学期课程",
                                    value = if (courses.isEmpty()) "未导入" else "${courses.size} 门",
                                    accent = if (courses.isEmpty()) MaterialTheme.colorScheme.onSurfaceVariant else LiquidColors.Blue,
                                    onClick = onOpenJiaowu,
                                    modifier = Modifier.weight(1f)
                                )
                                ProfileStatPill(
                                    label = "教务连接",
                                    value = if (jwglConfig.cookieEnc.isNotBlank()) "已连接" else "去登录",
                                    accent = if (jwglConfig.cookieEnc.isNotBlank()) LiquidColors.Mint else LiquidColors.Orange,
                                    onClick = onOpenJiaowu,
                                    modifier = Modifier.weight(1f)
                                )
                                val elecValue = whqConfig.lastBalance?.let { "${fmtBalance(it)} 度" }
                                    ?: if (whqConfig.hasRoom) whqConfig.roomLabel else "去设置"
                                val elecLow = whqConfig.lastBalance != null && whqConfig.lastBalance!! < whqConfig.threshold
                                ProfileStatPill(
                                    label = "宿舍电费",
                                    value = elecValue,
                                    accent = when {
                                        elecLow -> LiquidColors.Red
                                        whqConfig.lastBalance != null -> LiquidColors.Mint
                                        else -> LiquidColors.Orange
                                    },
                                    onClick = onOpenElectricity,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }

                        // -------- 分区 1：学习与校园 --------
                        SettingsGroup(title = "学习与校园") {
                            SettingsNavRow(
                                title = "成绩与学业",
                                subtitle = if (grades.isEmpty()) "加权绩点 · 分项明细 · 学业完成进度"
                                else "已同步 ${grades.size} 门 · ${settings.gpaFormula.displayName}",
                                icon = Icons.Outlined.BarChart,
                                iconTint = LiquidColors.Blue,
                                divider = true,
                                onClick = onOpenGrades
                            )
                            SettingsNavRow(
                                title = "考试安排",
                                subtitle = if (exams.isEmpty()) "考场时间、地点、座位号与倒计时"
                                else "本学期共 ${exams.size} 场考试",
                                value = if (exams.isNotEmpty()) "${exams.size} 场" else null,
                                valueColor = LiquidColors.Orange,
                                icon = Icons.AutoMirrored.Outlined.EventNote,
                                iconTint = LiquidColors.Orange,
                                divider = true,
                                onClick = onOpenExams
                            )
                            SettingsNavRow(
                                title = "综测计算",
                                subtitle = "德智体美劳各模块学分折算",
                                icon = Icons.Outlined.Calculate,
                                iconTint = LiquidColors.Indigo,
                                divider = true,
                                onClick = onOpenComprehensive
                            )
                            SettingsNavRow(
                                title = "空闲教室",
                                subtitle = "按周次 / 星期 / 节次查询空教室",
                                icon = Icons.Outlined.MeetingRoom,
                                iconTint = LiquidColors.Teal,
                                divider = true,
                                onClick = onOpenClassroom
                            )
                            val elecBadge = whqConfig.lastBalance?.let { "${fmtBalance(it)} 度" }
                            val elecLow = whqConfig.lastBalance != null && whqConfig.lastBalance!! < whqConfig.threshold
                            SettingsNavRow(
                                title = "宿舍电费",
                                subtitle = if (whqConfig.hasRoom) "${whqConfig.roomLabel} · 免登录直连查询"
                                else "选定宿舍即可查电量与低电预警",
                                value = elecBadge ?: if (whqConfig.hasRoom) "待查询" else "未选宿舍",
                                valueColor = when {
                                    elecLow -> LiquidColors.Red
                                    elecBadge != null -> LiquidColors.Mint
                                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                icon = Icons.Outlined.Bolt,
                                iconTint = LiquidColors.Orange,
                                divider = true,
                                onClick = onOpenElectricity
                            )
                            val waterBadge = waterConfig.lastBalance?.let { "${fmtBalance(it)} 元" }
                            SettingsNavRow(
                                title = "直饮水余额",
                                subtitle = if (waterConfig.isBound) "${waterConfig.displayTitle} · 余额、水卡状态与流水"
                                else "绑定本人直饮水账号，查余额与用水流水",
                                value = waterBadge ?: if (waterConfig.isBound) "待刷新" else "未绑定",
                                valueColor = if (waterBadge != null) LiquidColors.Teal else MaterialTheme.colorScheme.onSurfaceVariant,
                                icon = Icons.Outlined.WaterDrop,
                                iconTint = LiquidColors.Teal,
                                divider = true,
                                onClick = onOpenWater
                            )
                            val useLeshuang = washerPlatform == "leshuang" || (!washerConfig.isLoggedIn && leshuangConfig.isBound)
                            val washerBadge = if (useLeshuang) {
                                when {
                                    leshuangConfig.activeOrder != null -> "运行中"
                                    leshuangConfig.isBound -> "¥${fmtBalance(leshuangConfig.totalBalance)}"
                                    leshuangConfig.pinnedFloor.isNotBlank() -> leshuangConfig.pinnedFloor
                                    leshuangConfig.hasSharedQueryCred -> "免登录查空闲"
                                    else -> "双平台"
                                }
                            } else {
                                when {
                                    !washerConfig.isLoggedIn -> "未登录"
                                    washerConfig.lastStatusCode == 2 && washerConfig.lastLeftMinutes > 0 ->
                                        "剩 ${washerConfig.lastLeftMinutes} 分"
                                    washerConfig.lastRemainDays > 0 -> "月卡 ${washerConfig.lastRemainDays} 天"
                                    washerConfig.hasDevice -> "待机"
                                    else -> "已登录"
                                }
                            }
                            SettingsNavRow(
                                title = "宿舍洗衣机",
                                subtitle = if (useLeshuang) {
                                    when {
                                        leshuangConfig.isBound -> {
                                            val floorText = leshuangConfig.pinnedFloor.ifBlank { "乐爽 107 台设备" }
                                            "$floorText · 乐爽 / 小依双平台控机与取衣提醒"
                                        }
                                        leshuangConfig.hasSharedQueryCred -> "乐爽免登录直连查全校 107 台空闲，点机直跳微信付款"
                                        else -> "支持小依 & 乐爽双平台，查空闲、跳微信付款与取衣提醒"
                                    }
                                } else if (washerConfig.isLoggedIn) {
                                    val devText = washerConfig.deviceName.ifBlank { "小依账号" }
                                    "$devText · 实时状态、联网/蓝牙控制与取衣提醒"
                                } else {
                                    "支持小依 & 乐爽双平台，查空闲、月卡/余额与启动"
                                },
                                value = washerBadge,
                                valueColor = when {
                                    useLeshuang && leshuangConfig.activeOrder != null -> LiquidColors.Blue
                                    useLeshuang && (leshuangConfig.isBound || leshuangConfig.hasSharedQueryCred) -> LiquidColors.Teal
                                    !useLeshuang && washerConfig.lastStatusCode == 2 -> LiquidColors.Blue
                                    !useLeshuang && washerConfig.lastRemainDays > 0 -> LiquidColors.Mint
                                    !useLeshuang && washerConfig.isLoggedIn -> LiquidColors.Indigo
                                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                icon = Icons.Outlined.LocalLaundryService,
                                iconTint = LiquidColors.Blue,
                                divider = true,
                                onClick = onOpenWasher
                            )
                            val showerRunning = showerConfig.activeOrder != null
                            val showerBadge = when {
                                showerRunning -> "使用中"
                                !showerConfig.isBound -> "未绑定"
                                else -> showerConfig.displayBalanceText ?: "已绑定"
                            }
                            SettingsNavRow(
                                title = "宿舍洗浴",
                                subtitle = when {
                                    showerRunning -> "${showerConfig.activeOrder?.deviceName.orEmpty()} · 热水使用中，点击管理或关水"
                                    showerConfig.isBound -> {
                                        val devText = showerConfig.lastDevice?.name
                                            ?: showerConfig.projectName.ifBlank { "趣智校园账号" }
                                        "$devText · 扫码/蓝牙开水、双通道控阀与结算"
                                    }
                                    else -> "绑定趣智校园账号，支持 4G / 蓝牙直连控水"
                                },
                                value = showerBadge,
                                valueColor = when {
                                    showerRunning -> LiquidColors.Orange
                                    showerConfig.displayBalanceText != null -> LiquidColors.Teal
                                    showerConfig.isBound -> LiquidColors.Blue
                                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                icon = Icons.Outlined.Shower,
                                iconTint = LiquidColors.Teal,
                                divider = true,
                                onClick = onOpenShower
                            )
                            SettingsNavRow(
                                title = "教务服务",
                                subtitle = "自主选课 · 培养方案 · 评教 · 重修等入口",
                                icon = Icons.Outlined.Widgets,
                                iconTint = LiquidColors.Purple,
                                divider = false,
                                onClick = onOpenServices
                            )
                        }

                        // -------- 分区 2：教务与课表 --------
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

                        // -------- 分区 3：个人与数据 --------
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
                        SettingsGroup(title = "系统闹钟提醒") {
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

                        Text(
                            "提醒由系统 AlarmManager 调度，关闭 App 后依然准时触发，不会常驻后台耗电。",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 4.dp)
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

@Composable
private fun ProfileStatPill(
    label: String,
    value: String,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp, horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            value,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = accent,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.height(2.dp))
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1
        )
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
