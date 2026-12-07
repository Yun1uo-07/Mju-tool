package com.mju.campus.ui.chaoxing

import android.app.Activity
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.mju.campus.ui.MainViewModel
import com.mju.campus.ui.theme.GlassButton
import com.mju.campus.ui.theme.GlassDivider
import com.mju.campus.ui.theme.GlassTextButton
import com.mju.campus.ui.theme.GlassTextField
import com.mju.campus.ui.theme.LiquidColors

/**
 * 液态玻璃原生学习通登录底部弹窗（可供「通知」页与「初次设置」向导复用）：
 * - 默认走超星 AES-128-CBC 协议直连登录，免 WebView 跳转；
 * - 支持可选「记住密码」（仅 AES-256-GCM 密文落盘在独立 mju_secure，绝不随云备份）；
 * - 若账号仅支持短信 / 学校机构登录或命中验证码，底部保留「网页兜底登录」一键切换。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChaoxingLoginSheet(
    vm: MainViewModel,
    onDismiss: () -> Unit,
    onLoggedIn: (cookie: String) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val context = LocalContext.current
    val dark = androidx.compose.foundation.isSystemInDarkTheme()

    var phone by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }
    var rememberPwd by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var suggestWeb by remember { mutableStateOf(false) }

    // 自动回填上次本机加密记住的手机号和密码
    LaunchedEffect(Unit) {
        val saved = vm.loadSavedChaoxingLogin()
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
            val ck = res.data?.getStringExtra(ChaoxingLoginActivity.EXTRA_COOKIE).orEmpty()
            if (ck.isNotBlank()) {
                onLoggedIn(ck)
                onDismiss()
            } else {
                errorMsg = "网页登录未返回有效会话，请重试"
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = { if (!busy) onDismiss() },
        sheetState = sheetState,
        containerColor = if (dark) Color(0xFF141824) else Color(0xFFF7F9FE)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 22.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        Modifier
                            .size(38.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(LiquidColors.Blue.copy(alpha = 0.16f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Outlined.Lock,
                            contentDescription = null,
                            tint = LiquidColors.Blue,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Column {
                        Text(
                            "登录超星学习通",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            "纯本地协议直连 · 同步通知、作业与签到",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                IconButton(onClick = { if (!busy) onDismiss() }) {
                    Icon(Icons.Outlined.Close, contentDescription = "关闭")
                }
            }

            GlassTextField(
                value = phone,
                onValueChange = {
                    phone = it.trim()
                    errorMsg = null
                },
                label = "手机号 / 学习通账号",
                keyboardType = KeyboardType.Phone,
                modifier = Modifier.fillMaxWidth()
            )

            OutlinedTextField(
                value = password,
                onValueChange = {
                    password = it
                    errorMsg = null
                },
                label = { Text("登录密码", style = MaterialTheme.typography.labelSmall) },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                textStyle = MaterialTheme.typography.bodyMedium,
                visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                trailingIcon = {
                    IconButton(onClick = { showPassword = !showPassword }) {
                        Icon(
                            if (showPassword) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                            contentDescription = if (showPassword) "隐藏密码" else "显示密码",
                            modifier = Modifier.size(19.dp)
                        )
                    }
                },
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = Color.White.copy(alpha = if (dark) 0.12f else 0.52f),
                    unfocusedContainerColor = Color.White.copy(alpha = if (dark) 0.08f else 0.34f),
                    focusedBorderColor = LiquidColors.Blue,
                    unfocusedBorderColor = Color.White.copy(alpha = if (dark) 0.18f else 0.70f),
                    focusedLabelColor = LiquidColors.Blue,
                    unfocusedLabelColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    cursorColor = LiquidColors.Blue
                ),
                modifier = Modifier.fillMaxWidth()
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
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
                Box(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(LiquidColors.Red.copy(alpha = 0.12f))
                        .padding(horizontal = 12.dp, vertical = 9.dp)
                ) {
                    Text(
                        errorMsg.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = LiquidColors.Red
                    )
                }
            }

            GlassButton(
                text = if (busy) "正在直连登录…" else "登录学习通",
                primary = true,
                enabled = !busy && phone.isNotBlank() && password.isNotBlank(),
                onClick = {
                    busy = true
                    errorMsg = null
                    suggestWeb = false
                    vm.loginChaoxingNative(
                        phone = phone,
                        password = password,
                        rememberPassword = rememberPwd
                    ) { ok, msg, cookie, webHint ->
                        busy = false
                        if (ok && !cookie.isNullOrBlank()) {
                            onLoggedIn(cookie)
                            onDismiss()
                        } else {
                            errorMsg = msg
                            suggestWeb = webHint
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth()
            )

            if (busy) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "正在建立学习通加密会话…",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            GlassDivider()

            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    Icons.Outlined.Language,
                    contentDescription = null,
                    tint = if (suggestWeb) LiquidColors.Orange else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(15.dp)
                )
                Spacer(Modifier.width(4.dp))
                GlassTextButton(
                    text = if (suggestWeb) "遇到验证？点此用网页兜底登录" else "短信 / 机构登录？改用网页兜底",
                    color = if (suggestWeb) LiquidColors.Orange else MaterialTheme.colorScheme.onSurfaceVariant,
                    onClick = {
                        if (!busy) {
                            webFallbackLauncher.launch(Intent(context, ChaoxingLoginActivity::class.java))
                        }
                    }
                )
            }
        }
    }
}
