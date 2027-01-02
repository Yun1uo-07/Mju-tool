package com.mju.campus.ui.chaoxing

import android.app.Activity
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.mju.campus.feature.study.StudyFeature
import com.mju.design.theme.GlassBottomSheet
import com.mju.design.theme.GlassButton
import com.mju.design.theme.GlassButtonVariant
import com.mju.design.theme.GlassCard
import com.mju.design.theme.GlassDivider
import com.mju.design.theme.GlassIconButton
import com.mju.design.theme.GlassSurfaceLevel
import com.mju.design.theme.GlassTextButton
import com.mju.design.theme.GlassTextField
import com.mju.design.theme.LocalMjuSemanticColors
import com.mju.design.theme.MjuRadius
import com.mju.design.theme.MjuSpacing

/**
 * 强液态玻璃原生学习通登录底部抽屉（可供「通知」页与「初次设置」向导复用）：
 * - 默认走超星 AES-128-CBC 协议直连登录，免 WebView 跳转；
 * - 支持可选「记住密码」（仅 AES-256-GCM 密文落盘在独立 mju_secure，绝不随云备份）；
 * - 若账号仅支持短信 / 学校机构登录或命中验证码，底部保留「网页兜底登录」一键切换。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChaoxingLoginSheet(
    learning: StudyFeature,
    onDismiss: () -> Unit,
    onLoggedIn: () -> Unit
) {
    val context = LocalContext.current
    val semantic = LocalMjuSemanticColors.current

    var phone by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }
    var rememberPwd by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var suggestWeb by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        val saved = learning.loadSavedChaoxingLogin()
        if (saved != null) {
            if (phone.isBlank()) phone = saved.phone
            if (password.isBlank()) password = saved.password
            rememberPwd = true
        }
    }

    val webFallbackLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { res ->
        if (res.resultCode == Activity.RESULT_OK) {
            onLoggedIn()
            onDismiss()
        }
    }

    GlassBottomSheet(
        onDismissRequest = { if (!busy) onDismiss() },
        title = "登录超星学习通",
        subtitle = "纯本地协议直连 · 同步通知、作业与签到",
        showCloseButton = !busy
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(MjuSpacing.md)
        ) {
            GlassTextField(
                value = phone,
                onValueChange = {
                    phone = it.trim()
                    errorMsg = null
                },
                label = "手机号 / 学习通账号",
                keyboardType = KeyboardType.Phone,
                enabled = !busy,
                modifier = Modifier.fillMaxWidth()
            )

            GlassTextField(
                value = password,
                onValueChange = {
                    password = it
                    errorMsg = null
                },
                label = "登录密码",
                keyboardType = KeyboardType.Password,
                enabled = !busy,
                visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                trailingIcon = {
                    GlassIconButton(
                        onClick = { showPassword = !showPassword },
                        contentDescription = if (showPassword) "隐藏密码" else "显示密码"
                    ) {
                        Icon(
                            if (showPassword) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                },
                modifier = Modifier.fillMaxWidth()
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(MjuRadius.smShape)
                    .clickable(enabled = !busy) { rememberPwd = !rememberPwd }
                    .padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Checkbox(
                    checked = rememberPwd,
                    onCheckedChange = { if (!busy) rememberPwd = it }
                )
                Spacer(Modifier.width(4.dp))
                Column {
                    Text("在本机记住密码", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
                    Text(
                        "仅 AES-256-GCM 加密存在本机，会话过期可一键重登，绝不上传",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (!errorMsg.isNullOrBlank()) {
                GlassCard(
                    level = GlassSurfaceLevel.SUBTLE,
                    shape = MjuRadius.smShape,
                    tint = semantic.danger,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
                ) {
                    Text(
                        errorMsg.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = semantic.danger
                    )
                }
            }

            GlassButton(
                text = if (busy) "正在建立学习通加密会话…" else "登录学习通",
                variant = GlassButtonVariant.PRIMARY,
                loading = busy,
                enabled = phone.isNotBlank() && password.isNotBlank(),
                onClick = {
                    busy = true
                    errorMsg = null
                    suggestWeb = false
                    learning.loginChaoxingNative(
                        phone = phone,
                        password = password,
                        rememberPassword = rememberPwd
                    ) { ok, msg, webHint ->
                        busy = false
                        if (ok) {
                            onLoggedIn()
                            onDismiss()
                        } else {
                            errorMsg = msg
                            suggestWeb = webHint
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth()
            )

            GlassDivider()

            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                GlassTextButton(
                    text = if (suggestWeb) "遇到验证？点此用网页兜底登录" else "短信 / 机构登录？改用网页兜底",
                    icon = Icons.Outlined.Language,
                    color = if (suggestWeb) semantic.warning else MaterialTheme.colorScheme.onSurfaceVariant,
                    enabled = !busy,
                    onClick = {
                        webFallbackLauncher.launch(Intent(context, ChaoxingLoginActivity::class.java))
                    }
                )
            }
        }
    }
}
