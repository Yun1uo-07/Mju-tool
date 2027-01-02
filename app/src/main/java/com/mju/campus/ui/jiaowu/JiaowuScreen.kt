package com.mju.campus.ui.jiaowu

import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.drawable.Icon
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.mju.campus.R
import com.mju.campus.data.TermSpec
import com.mju.campus.feature.academic.AcademicSync
import com.mju.campus.feature.academic.LoginForm
import com.mju.campus.feature.academic.LoginState
import com.mju.campus.feature.schedule.ScheduleFeature
import com.mju.campus.platform.web.AcademicBrowser
import com.mju.campus.ui.academic.AcademicTermPicker
import com.mju.design.theme.GlassButton
import com.mju.design.theme.GlassCard
import com.mju.design.theme.GlassSurfaceLevel
import com.mju.design.theme.GlassTextField
import com.mju.design.theme.LiquidColors
import com.mju.design.theme.MjuPageScaffold
import com.mju.design.theme.MjuSpacing

private class LoginEntry(academic: AcademicSync) : ViewModel() {
    val login = academic.newLogin(viewModelScope)
}

@Composable
fun JiaowuScreen(
    schedule: ScheduleFeature,
    academic: AcademicSync,
    onBack: () -> Unit,
    openPortal: Boolean = false
) {
    val model = viewModel { LoginEntry(academic) }
    val login = model.login
    val state by login.state.collectAsState()
    val courses by schedule.courses.collectAsState()
    var initial by remember { mutableStateOf<LoginForm?>(null) }
    LaunchedEffect(academic) {
        val form = academic.initialForm()
        initial = form
        if (openPortal && login.state.value == LoginState.Idle) login.openPortal(form.xnm, form.xqm)
    }
    AcademicBrowser(login, state as? LoginState.Browser)
    initial?.let { form ->
        JiaowuContent(form, courses.size, state, login::signIn, login::openPortal, onBack)
    }
}

@Composable
internal fun JiaowuContent(
    initial: LoginForm,
    courseCount: Int,
    state: LoginState,
    onSubmit: (LoginForm) -> Unit,
    onPortal: (String, String) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    var term by remember { mutableStateOf(TermSpec.fromJwgl(initial.xnm, initial.xqm)) }
    var user by remember { mutableStateOf(initial.user) }
    var pwd by remember { mutableStateOf(initial.pwd) }
    var rememberPwd by remember { mutableStateOf(initial.rememberPassword) }
    val loading = state !is LoginState.Idle && state !is LoginState.Finished
    val success = state !is LoginState.Finished || state.ok
    val status = when (state) {
        LoginState.Idle -> ""
        LoginState.Authenticating -> "正在登录统一身份认证…"
        LoginState.Importing -> "正在导入课表…"
        is LoginState.Browser -> "正在进行校园统一身份认证…"
        is LoginState.Finished -> state.message
    }

    MjuPageScaffold(
        title = "教务同步",
        subtitle = if (courseCount == 0) "正方教务 · 课表 / 成绩" else "已导入 $courseCount 个课块",
        onBack = onBack
    ) { pad ->
        Column(
            Modifier
                .padding(pad)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = MjuSpacing.screenHorizontal)
                .padding(top = MjuSpacing.xs, bottom = MjuSpacing.bottomSafe),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            GlassCard(contentPadding = PaddingValues(16.dp)) {
                Text("导入课表的学期", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(10.dp))
                AcademicTermPicker(term, enabled = !loading) { term = it }
            }

            // 推荐方式 HERO 卡
            GlassCard(
                level = GlassSurfaceLevel.HERO,
                tint = LiquidColors.Blue,
                contentPadding = PaddingValues(18.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier
                            .size(42.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(
                                Brush.linearGradient(
                                    listOf(LiquidColors.Blue.copy(alpha = 0.92f), LiquidColors.Indigo.copy(alpha = 0.78f))
                                )
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("①", style = MaterialTheme.typography.titleMedium, color = Color.White, fontWeight = FontWeight.Bold)
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("统一身份认证登录", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "推荐 · 支持滑块与短信",
                            style = MaterialTheme.typography.labelSmall,
                            color = LiquidColors.Blue,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    "进入后点『账号登录』，用学号 + 密码登录。App 会等你真正进入教务首页后自动抓会话、导入课表。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(14.dp))
                GlassButton(
                    text = "打开门户登录",
                    onClick = { onPortal(term.xnm.toString(), term.jwglXqm) },
                    primary = true,
                    enabled = !loading,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                // 「官网 → 教务系统 → 课表查询」三层点击，每次都要点一遍。
                // 给个桌面快捷方式，长按图标或一键添加都能直达。
                GlassButton(
                    text = "添加「教务课表」到桌面",
                    onClick = { pinJwglShortcut(context) },
                    modifier = Modifier.fillMaxWidth()
                )
            }

            // 推荐：统一身份认证（CAS）纯 HTTP 直连，不需要开网页
            GlassCard(contentPadding = PaddingValues(18.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier
                            .size(42.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color.White.copy(alpha = 0.45f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("②", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("统一身份认证一键直连", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "推荐 · 直连失败时自动在后台静默认证并同步",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                GlassTextField(
                    value = user, onValueChange = { user = it },
                    label = "学号", modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                GlassTextField(
                    value = pwd, onValueChange = { pwd = it },
                    label = "统一身份认证密码",
                    keyboardType = androidx.compose.ui.text.input.KeyboardType.Password,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(12.dp))
                // 「记住密码」——默认关。打开后用密码自动续期，关了只存会话票据。
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { rememberPwd = !rememberPwd }
                        .padding(vertical = 2.dp)
                ) {
                    Checkbox(
                        checked = rememberPwd,
                        onCheckedChange = { rememberPwd = it },
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Column {
                        Text(
                            "记住密码（会话过期时自动续期）",
                            style = MaterialTheme.typography.labelMedium
                        )
                        Text(
                            "关闭时只保存加密后的会话票据，过期需重新登录",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                GlassButton(
                    text = if (loading) "登录并同步中…" else "登录并同步",
                    onClick = {
                        onSubmit(
                            LoginForm(
                                user.trim(), pwd,
                                term.xnm.toString(),
                                term.jwglXqm,
                                rememberPwd
                            )
                        )
                    },
                    loading = loading,
                    enabled = !loading,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    if (rememberPwd) {
                        "密码经 Android Keystore 加密后存本机，不随云备份上传；可在「我的」里清空。"
                    } else {
                        "本次输入的密码不会被保存，只保存加密后的会话票据。"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            AnimatedVisibility(visible = loading, enter = fadeIn(), exit = fadeOut()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(
                        Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = LiquidColors.Blue
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("处理中…", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

            if (status.isNotBlank()) {
                GlassCard(
                    contentPadding = PaddingValues(14.dp),
                    tint = if (success) LiquidColors.Mint else LiquidColors.Red
                ) {
                    Text(
                        status,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (success) LiquidColors.Mint else MaterialTheme.colorScheme.error
                    )
                }
            }

            Text(
                "同步只更新所选学期的教务课程，保留手动添加的课程。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
        }
    }
}

/**
 * 把「教务课表」钉到桌面。
 *
 * 静态快捷方式（长按图标）只在 API 25+ 的启动器里显示，而且很多人不知道。
 * `requestPinShortcut` 是让用户**一键添加**到桌面，更直观。
 * 不支持的启动器（少数国产 ROM）会返回 false，此时提示用户长按图标即可。
 */
private fun pinJwglShortcut(context: android.content.Context) {
    val mgr = context.getSystemService(ShortcutManager::class.java)
    if (mgr == null || !mgr.isRequestPinShortcutSupported) {
        Toast.makeText(context, "当前桌面不支持一键添加，可长按 App 图标选择「教务课表」", Toast.LENGTH_LONG).show()
        return
    }
    val shortcut = ShortcutInfo.Builder(context, "jwgl_schedule_pinned")
        .setShortLabel("教务课表")
        .setLongLabel("直接打开教务课表（统一身份认证）")
        .setIcon(Icon.createWithResource(context, R.mipmap.ic_launcher))
        .setIntent(
            Intent(context, com.mju.campus.MainActivity::class.java)
                .setAction(Intent.ACTION_VIEW)
                .putExtra(com.mju.campus.MainActivity.EXTRA_OPEN, "jwgl_login")
        )
        .build()
    runCatching { mgr.requestPinShortcut(shortcut, null) }
        .onFailure {
            Toast.makeText(context, "添加失败，可长按 App 图标选择「教务课表」", Toast.LENGTH_LONG).show()
        }
}
