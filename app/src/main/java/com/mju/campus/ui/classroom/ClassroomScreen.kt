package com.mju.campus.ui.classroom

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.net.http.SslError
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.SslErrorHandler
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.mju.campus.data.Classroom
import com.mju.campus.data.TermCalculator
import com.mju.campus.data.Weeks
import com.mju.campus.data.jwglxt.ClassroomClient
import com.mju.campus.data.net.MjuLinks
import com.mju.campus.ui.MainViewModel
import com.mju.campus.ui.theme.GlassButton
import com.mju.campus.ui.theme.GlassCard
import com.mju.campus.ui.theme.GlassChip
import com.mju.campus.ui.theme.GlassTextField
import com.mju.campus.ui.theme.LiquidColors
import com.mju.campus.ui.theme.LiquidTopBar
import kotlinx.coroutines.delay

@Composable
fun ClassroomScreen(vm: MainViewModel, onBack: () -> Unit) {
    val config by vm.jwglConfig.collectAsState()
    val settings by vm.settings.collectAsState()
    val context = LocalContext.current

    val todayWeek = remember(settings.weekStartMillis, settings.totalWeeks) {
        Weeks.currentWeek(settings.weekStartMillis, settings.totalWeeks)
    }
    var selectedWeeks by remember {
        mutableStateOf(setOf(if (todayWeek > 0) todayWeek else 1))
    }
    var selectedPeriods by remember { mutableStateOf(setOf(1, 2)) }
    var dayOfWeek by remember { mutableStateOf(if (Weeks.todayIndex() in 1..7) Weeks.todayIndex() else 1) }
    var keyword by remember { mutableStateOf("") }
    var minSeats by remember { mutableStateOf("") }

    var loading by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    var ok by remember { mutableStateOf(false) }
    var results by remember { mutableStateOf<List<Classroom>>(emptyList()) }
    var silentReq by remember { mutableStateOf<SilentClassroomReq?>(null) }

    LaunchedEffect(silentReq?.id) {
        val req = silentReq ?: return@LaunchedEffect
        delay(18_000)
        if (silentReq?.id == req.id) {
            silentReq = null
            loading = false
            ok = false
            status = "后台自动查询超时，请尝试点「网页模式」或先在「教务同步」重新登录"
        }
    }

    // 网页模式查询（最可靠，等价于用户在网页里点进该菜单）
    val webLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { res ->
        if (res.resultCode == Activity.RESULT_OK) {
            val json = res.data?.getStringExtra(ClassroomWebActivity.EXTRA_RESULT_JSON).orEmpty()
            val liveCookie = res.data?.getStringExtra(ClassroomWebActivity.EXTRA_COOKIE).orEmpty()
            if (liveCookie.isNotBlank()) vm.saveRefreshedJwglCookie(liveCookie, config.xnm, config.xqm)
            val list = ClassroomClient().parse(json)
            loading = false
            if (list.isEmpty()) {
                ok = false
                status = "该时段没有空闲教室，换个周次 / 节次试试"
                results = emptyList()
            } else {
                ok = true
                status = "共 ${list.size} 间空闲教室"
                results = list
            }
        } else {
            loading = false
            ok = false
            status = "已取消网页查询"
        }
    }

    val periodNames = listOf(
        "1", "2", "3", "4", "5", "6", "7", "8", "9", "10", "11", "12"
    )
    val dayNames = listOf("一", "二", "三", "四", "五", "六", "日")

    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            LiquidTopBar(
                title = "空闲教室",
                subtitle = if (results.isEmpty()) "按周次 / 星期 / 节次查询" else "共 ${results.size} 间",
                onBack = onBack
            )
        }
    ) { pad ->
        LazyColumn(
            Modifier
                .padding(pad)
                .fillMaxSize()
                .padding(horizontal = 20.dp),
            contentPadding = PaddingValues(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                GlassCard(tint = LiquidColors.Teal, contentPadding = PaddingValues(18.dp)) {
                    Text("查询条件", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(10.dp))

                    // 周次
                    Text("周次（可多选）", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(6.dp))
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        (1..settings.totalWeeks.coerceAtLeast(1)).forEach { w ->
                            val sel = w in selectedWeeks
                            SmallToggle(
                                label = "$w",
                                selected = sel,
                                isToday = w == todayWeek,
                                onClick = {
                                    selectedWeeks = if (sel) selectedWeeks - w else selectedWeeks + w
                                }
                            )
                        }
                    }

                    Spacer(Modifier.height(12.dp))
                    Text("星期", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(6.dp))
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        (1..7).forEach { d ->
                            SmallToggle(
                                label = dayNames[d - 1],
                                selected = dayOfWeek == d,
                                isToday = d == Weeks.todayIndex(),
                                compact = true,
                                onClick = { dayOfWeek = d }
                            )
                        }
                    }

                    Spacer(Modifier.height(12.dp))
                    Text("节次（可多选）", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(6.dp))
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        periodNames.forEachIndexed { idx, label ->
                            val p = idx + 1
                            val sel = p in selectedPeriods
                            SmallToggle(
                                label = label,
                                selected = sel,
                                isToday = false,
                                onClick = {
                                    selectedPeriods = if (sel) selectedPeriods - p else selectedPeriods + p
                                }
                            )
                        }
                    }

                    Spacer(Modifier.height(12.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        GlassTextField(
                            value = keyword,
                            onValueChange = { keyword = it },
                            label = "场地名称 / 编号",
                            modifier = Modifier.weight(1f)
                        )
                        GlassTextField(
                            value = minSeats,
                            onValueChange = { minSeats = it.filter { c -> c.isDigit() } },
                            label = "最少座位",
                            modifier = Modifier.width(110.dp),
                            keyboardType = KeyboardType.Number
                        )
                    }

                    Spacer(Modifier.height(14.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        GlassButton(
                            text = if (loading) "查询中…" else "直接查询",
                            onClick = {
                                if (loading) return@GlassButton
                                if (selectedWeeks.isEmpty() || selectedPeriods.isEmpty()) {
                                    ok = false
                                    status = "请至少选择一个周次和一个节次"
                                    return@GlassButton
                                }
                                loading = true
                                ok = false
                                status = "正在查询…"
                                vm.queryClassrooms(
                                    year = config.xnm,
                                    term = config.xqm,
                                    weeks = selectedWeeks,
                                    periods = selectedPeriods,
                                    dayOfWeek = dayOfWeek,
                                    keyword = keyword.trim(),
                                    minSeats = minSeats.toIntOrNull() ?: 0
                                ) { success, msg, list ->
                                    if (success || msg.contains("没有空闲教室")) {
                                        loading = false
                                        ok = success
                                        status = msg
                                        results = list
                                    } else {
                                        // 纯 HTTP 受教务菜单会话或 Cookie 限制时，自动在后台静默用隐藏 WebView 完成菜单初始化并查询，不用用户跳转或手动点网页模式
                                        status = "正在后台同步教务菜单状态并查询…"
                                        val w = selectedWeeks
                                        val p = selectedPeriods
                                        val d = dayOfWeek
                                        val kw = keyword.trim()
                                        val ms = minSeats.toIntOrNull() ?: 0
                                        vm.getSavedJwglCookie { savedCookie ->
                                            val auto = TermCalculator.autoTerm()
                                            silentReq = SilentClassroomReq(
                                                year = config.xnm.ifBlank { auto.xnm.toString() },
                                                term = config.xqm.ifBlank { auto.jwglXqm },
                                                zcd = ClassroomClient.weekMask(w),
                                                jcd = ClassroomClient.periodMask(p),
                                                xqj = d,
                                                keyword = kw,
                                                minSeats = ms,
                                                seedCookie = savedCookie
                                            )
                                        }
                                    }
                                }
                            },
                            primary = true,
                            enabled = !loading,
                            modifier = Modifier.weight(1f)
                        )
                        GlassButton(
                            text = "网页模式",
                            onClick = {
                                if (loading) return@GlassButton
                                if (selectedWeeks.isEmpty() || selectedPeriods.isEmpty()) {
                                    ok = false
                                    status = "请至少选择一个周次和一个节次"
                                    return@GlassButton
                                }
                                loading = true
                                ok = false
                                status = "正在打开教务页面…"
                                val zcd = ClassroomClient.weekMask(selectedWeeks)
                                val jcd = ClassroomClient.periodMask(selectedPeriods)
                                webLauncher.launch(
                                    Intent(context, ClassroomWebActivity::class.java)
                                        .putExtra(ClassroomWebActivity.EXTRA_YEAR, config.xnm)
                                        .putExtra(ClassroomWebActivity.EXTRA_TERM, config.xqm)
                                        .putExtra(ClassroomWebActivity.EXTRA_ZCD, zcd)
                                        .putExtra(ClassroomWebActivity.EXTRA_JCD, jcd)
                                        .putExtra(ClassroomWebActivity.EXTRA_XQJ, dayOfWeek)
                                        .putExtra(ClassroomWebActivity.EXTRA_KEYWORD, keyword.trim())
                                        .putExtra(
                                            ClassroomWebActivity.EXTRA_MIN_SEATS,
                                            minSeats.toIntOrNull() ?: 0
                                        )
                                )
                            },
                            enabled = !loading,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        GlassButton(
                            text = "重置条件",
                            onClick = {
                                selectedWeeks = setOf(if (todayWeek > 0) todayWeek else 1)
                                selectedPeriods = setOf(1, 2)
                                dayOfWeek = if (Weeks.todayIndex() in 1..7) Weeks.todayIndex() else 1
                                keyword = ""
                                minSeats = ""
                                results = emptyList()
                                status = ""
                            },
                            enabled = !loading,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "「直接查询」走接口，「网页模式」在教务页面内查询——后者更稳，教务要求先进菜单才能查。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    if (loading) {
                        Spacer(Modifier.height(10.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(
                                Modifier.size(15.dp),
                                strokeWidth = 2.dp,
                                color = LiquidColors.Teal
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("查询中…", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    if (status.isNotBlank()) {
                        Spacer(Modifier.height(10.dp))
                        Text(
                            status,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (ok) LiquidColors.Mint else MaterialTheme.colorScheme.error
                        )
                    }
                }
            }

            if (results.isNotEmpty()) {
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("查询结果", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.width(8.dp))
                        GlassChip(
                            label = "第 ${selectedWeeks.sorted().joinToString(",")} 周 · 周${dayNames[dayOfWeek - 1]} · 第 ${selectedPeriods.sorted().joinToString(",")} 节",
                            selected = false,
                            onClick = {}
                        )
                    }
                }
                items(results, key = { it.id }) { room ->
                    ClassroomCard(room)
                }
            } else if (!loading) {
                item {
                    GlassCard(contentPadding = PaddingValues(18.dp)) {
                        Text("还没有结果", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "选好周次、星期、节次后点「直接查询」。若教务菜单状态未激活，系统会自动在后台完成加载，无需手动切换页面。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }

    // 隐藏后台 WebView 兜底：同源打开空闲教室页后立即用同步 XHR 查询，并回写 Cookie
    silentReq?.let { req ->
        key(req.id) {
            SilentClassroomWebRunner(
                req = req,
                onResult = { json, liveCookie ->
                    if (liveCookie.isNotBlank()) {
                        vm.saveRefreshedJwglCookie(liveCookie, req.year, req.term)
                    }
                    silentReq = null
                    loading = false
                    if (json.trimStart().startsWith("{")) {
                        val list = ClassroomClient().parse(json)
                        if (list.isEmpty()) {
                            ok = false
                            status = "该时段没有空闲教室，换个周次 / 节次试试"
                            results = emptyList()
                        } else {
                            ok = true
                            status = "共 ${list.size} 间空闲教室"
                            results = list
                        }
                    } else {
                        ok = false
                        status = "教务接口未返回数据：请点「网页模式」或到「教务同步」重新登录一次"
                    }
                },
                onNeedLogin = {
                    silentReq = null
                    loading = false
                    ok = false
                    status = "教务登录态已失效，请先到「我的 → 教务同步」重新登录一次"
                }
            )
        }
    }
}

private data class SilentClassroomReq(
    val id: Long = System.nanoTime(),
    val year: String,
    val term: String,
    val zcd: Int,
    val jcd: Int,
    val xqj: Int,
    val keyword: String,
    val minSeats: Int,
    val seedCookie: String
)

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun SilentClassroomWebRunner(
    req: SilentClassroomReq,
    onResult: (String, String) -> Unit,
    onNeedLogin: () -> Unit
) {
    AndroidView(
        modifier = Modifier
            .size(1.dp)
            .alpha(0f),
        factory = { ctx ->
            var fired = false
            var loginTimerPosted = false
            WebView(ctx).apply {
                MjuLinks.applyHardenedSettings(
                    settings,
                    "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 " +
                        "(KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
                )
                val cm = CookieManager.getInstance()
                cm.setAcceptCookie(true)
                cm.setAcceptThirdPartyCookies(this, true)
                if (req.seedCookie.isNotBlank()) {
                    req.seedCookie.split(";").forEach { part ->
                        val kv = part.trim()
                        if (kv.contains("=")) cm.setCookie("http://jwgl.mju.edu.cn", kv)
                    }
                    cm.flush()
                }

                addJavascriptInterface(
                    object {
                        @JavascriptInterface
                        fun onJson(json: String) {
                            val live = CookieManager.getInstance()
                                .getCookie("http://jwgl.mju.edu.cn")
                                .orEmpty()
                            post { onResult(json, live) }
                        }
                    },
                    "MjuBridge"
                )

                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(
                        view: WebView,
                        request: WebResourceRequest
                    ): Boolean = !MjuLinks.allowedJwglOnly(request.url.toString())

                    override fun shouldInterceptRequest(
                        view: WebView?,
                        request: WebResourceRequest?
                    ): WebResourceResponse? {
                        val target = request?.url?.toString().orEmpty()
                        if (target.isNotBlank() && !MjuLinks.allowedJwglOnly(target)) {
                            return MjuLinks.forbiddenResponse()
                        }
                        return super.shouldInterceptRequest(view, request)
                    }

                    override fun onReceivedSslError(
                        view: WebView?,
                        handler: SslErrorHandler?,
                        error: SslError?
                    ) {
                        handler?.cancel()
                    }

                    override fun onPageFinished(view: WebView, url: String?) {
                        super.onPageFinished(view, url)
                        val u = url.orEmpty()
                        CookieManager.getInstance().flush()
                        if (u.contains("cdjy_cxKxcdlb") && !u.contains("authserver") && !u.contains("login_slogin")) {
                            if (fired) return
                            fired = true
                            view.postDelayed({
                                val js = ClassroomWebActivity.buildQueryJs(
                                    year = req.year,
                                    term = req.term,
                                    zcd = req.zcd,
                                    jcd = req.jcd,
                                    xqj = req.xqj,
                                    keyword = req.keyword,
                                    minSeats = req.minSeats,
                                    buildingId = ""
                                )
                                view.evaluateJavascript(js) { }
                            }, 800)
                        } else if ((u.contains("authserver") || u.contains("login_slogin")) && !loginTimerPosted) {
                            loginTimerPosted = true
                            // 给 CASTGC 自动免密回跳留 2.5 秒窗口；若仍停在认证页说明需要重新手动登录
                            view.postDelayed({
                                val curUrl = view.url.orEmpty()
                                if (!fired && (curUrl.contains("authserver") || curUrl.contains("login_slogin"))) {
                                    onNeedLogin()
                                }
                            }, 2500)
                        }
                    }
                }

                loadUrl(
                    "http://jwgl.mju.edu.cn/jwglxt/cdjy/cdjy_cxKxcdlb.html" +
                        "?gnmkdm=N2155&layout=default"
                )
            }
        }
    )
}

@Composable
private fun SmallToggle(
    label: String,
    selected: Boolean,
    isToday: Boolean,
    compact: Boolean = false,
    onClick: () -> Unit
) {
    Box(
        Modifier
            .height(34.dp)
            .clip(RoundedCornerShape(11.dp))
            .background(
                when {
                    selected -> Brush.linearGradient(listOf(LiquidColors.Blue, LiquidColors.Indigo))
                    isToday -> Brush.linearGradient(
                        listOf(
                            LiquidColors.Blue.copy(alpha = 0.22f),
                            LiquidColors.Blue.copy(alpha = 0.10f)
                        )
                    )
                    else -> Brush.linearGradient(
                        listOf(Color.White.copy(alpha = 0.52f), Color.White.copy(alpha = 0.26f))
                    )
                }
            )
            .clickable(onClick = onClick)
            .padding(horizontal = if (compact) 8.dp else 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (selected) Color.White
            else if (isToday) LiquidColors.Blue
            else MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun ClassroomCard(room: Classroom) {
    GlassCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        contentPadding = PaddingValues(16.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(
                        Brush.linearGradient(
                            listOf(
                                LiquidColors.Teal.copy(alpha = 0.9f),
                                LiquidColors.Blue.copy(alpha = 0.7f)
                            )
                        )
                    ),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    room.name.takeLast(2),
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White,
                    fontWeight = FontWeight.Bold
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    room.name,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    listOf(
                        if (room.code.isNotBlank()) "编号 ${room.code}" else "",
                        room.building,
                        room.campus,
                        room.category
                    ).filter { it.isNotBlank() }.joinToString(" · "),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (room.seats > 0) {
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        "${room.seats}",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text("座位", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}
