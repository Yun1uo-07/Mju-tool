package com.mju.campus.ui.shower

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Sms
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.mju.campus.data.shower.SavedShowerPassword
import com.mju.campus.data.shower.ShowerResult
import com.mju.campus.data.shower.describe
import com.mju.design.theme.GlassButton
import com.mju.design.theme.GlassButtonSize
import com.mju.design.theme.GlassButtonVariant
import com.mju.design.theme.GlassCard
import com.mju.design.theme.GlassIconButton
import com.mju.design.theme.GlassSegmentItem
import com.mju.design.theme.GlassSegmentedControl
import com.mju.design.theme.GlassSurfaceLevel
import com.mju.design.theme.GlassTextField
import com.mju.design.theme.LiquidColors
import com.mju.design.theme.LocalMjuSemanticColors
import com.mju.design.theme.MjuRadius
import com.mju.design.theme.MjuSpacing
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 趣智校园账号绑定卡片（默认短信验证码登录，可切换密码登录）。
 * 验证码倒计时按手机号独立跟踪，切换手机号不会串用倒计时。
 */
@Composable
fun ShowerLoginCard(
    initialPhone: String = "",
    savedPasswordLogin: SavedShowerPassword? = null,
    onSendSms: suspend (String) -> ShowerResult<Unit>,
    onLoginBySms: suspend (String, String) -> ShowerResult<*>,
    onLoginByPassword: suspend (String, String, Boolean) -> ShowerResult<*>,
    onClearSavedPassword: () -> Unit = {},
    onLoginSuccess: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val semantic = LocalMjuSemanticColors.current
    var useSmsMode by rememberSaveable { mutableStateOf(true) }
    var phone by rememberSaveable { mutableStateOf(initialPhone) }
    var smsCode by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    var rememberPassword by rememberSaveable { mutableStateOf(false) }
    var appliedSavedCred by rememberSaveable { mutableStateOf(false) }
    var showPassword by rememberSaveable { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var infoMsg by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(initialPhone) {
        if (phone.isBlank() && initialPhone.isNotBlank()) {
            phone = initialPhone
        }
    }

    LaunchedEffect(savedPasswordLogin) {
        val saved = savedPasswordLogin ?: return@LaunchedEffect
        if (!appliedSavedCred && saved.isValid()) {
            appliedSavedCred = true
            if (phone.isBlank() || phone == saved.telephone) {
                phone = saved.telephone
                if (password.isBlank()) password = saved.password
                useSmsMode = false
                rememberPassword = true
            }
        }
    }

    val cooldownUntilByPhone = remember { mutableStateMapOf<String, Long>() }
    var tick by remember { mutableIntStateOf(0) }
    val normalizedPhone = phone.trim()
    val remainSec = ((cooldownUntilByPhone[normalizedPhone] ?: 0L) - System.currentTimeMillis())
        .let { if (it > 0L) ((it + 999L) / 1000L).toInt() else 0 }

    LaunchedEffect(remainSec > 0, tick) {
        if (remainSec > 0) {
            delay(1_000L)
            tick++
        }
    }

    GlassCard(
        level = GlassSurfaceLevel.HERO,
        shape = MjuRadius.lgShape,
        tint = LiquidColors.Blue,
        contentPadding = PaddingValues(MjuSpacing.cardDefault)
    ) {
        Text(
            "绑定趣智校园账号",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold
        )
        Spacer(Modifier.height(4.dp))
        Text(
            "会话令牌经本机 Android Keystore 加密保存，不入云备份；解绑仅清本机，不影响官方小程序。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(14.dp))

        GlassSegmentedControl(
            items = listOf(
                GlassSegmentItem("短信验证码", Icons.Outlined.Sms),
                GlassSegmentItem("密码登录", Icons.Outlined.Lock)
            ),
            selectedIndex = if (useSmsMode) 0 else 1,
            onSelect = { idx ->
                useSmsMode = idx == 0
                errorMsg = null
            }
        )
        Spacer(Modifier.height(14.dp))

        GlassTextField(
            value = phone,
            onValueChange = { raw ->
                val next = raw.filter { ch -> ch.isDigit() }.take(11)
                val prev = phone
                phone = next
                errorMsg = null
                if (!useSmsMode) {
                    val matched = savedPasswordLogin?.takeIf { it.telephone == next }
                    if (matched != null) {
                        password = matched.password
                        rememberPassword = true
                    } else if (prev.length == 11 && next != prev) {
                        password = ""
                        rememberPassword = false
                    }
                }
            },
            label = "手机号（11 位）",
            keyboardType = KeyboardType.Phone,
            enabled = !busy,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(10.dp))

        if (useSmsMode) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                GlassTextField(
                    value = smsCode,
                    onValueChange = {
                        smsCode = it.filter { ch -> ch.isDigit() }.take(8)
                        errorMsg = null
                    },
                    label = "短信验证码",
                    keyboardType = KeyboardType.Number,
                    enabled = !busy,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(10.dp))
                GlassButton(
                    text = if (remainSec > 0) "${remainSec}s" else "获取验证码",
                    variant = GlassButtonVariant.TONAL,
                    size = GlassButtonSize.COMPACT,
                    enabled = !busy && remainSec == 0 && normalizedPhone.length == 11,
                    onClick = {
                        val targetPhone = normalizedPhone
                        errorMsg = null
                        infoMsg = null
                        busy = true
                        scope.launch {
                            val r = onSendSms(targetPhone)
                            busy = false
                            if (r is ShowerResult.Ok) {
                                cooldownUntilByPhone[targetPhone] = System.currentTimeMillis() + 60_000L
                                tick++
                                infoMsg = "验证码已发送至 $targetPhone"
                            } else {
                                if (phone.trim() == targetPhone) {
                                    errorMsg = r.describe()
                                }
                            }
                        }
                    }
                )
            }
        } else {
            GlassTextField(
                value = password,
                onValueChange = {
                    password = it
                    errorMsg = null
                },
                label = "趣智校园密码",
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
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "本机加密记住密码",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        "loginCode 过期后自动预填，一键重新登录（不后台静默重登）",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.width(10.dp))
                Switch(
                    checked = rememberPassword,
                    enabled = !busy,
                    onCheckedChange = { checked ->
                        rememberPassword = checked
                        if (!checked && savedPasswordLogin?.telephone == normalizedPhone) {
                            onClearSavedPassword()
                        }
                    }
                )
            }
        }

        if (!infoMsg.isNullOrBlank()) {
            Spacer(Modifier.height(8.dp))
            Text(infoMsg!!, style = MaterialTheme.typography.bodySmall, color = semantic.success)
        }
        if (!errorMsg.isNullOrBlank()) {
            Spacer(Modifier.height(8.dp))
            Text(errorMsg!!, style = MaterialTheme.typography.bodySmall, color = semantic.danger)
        }

        Spacer(Modifier.height(16.dp))
        GlassButton(
            text = if (busy) "登录中…" else "登录并绑定",
            variant = GlassButtonVariant.PRIMARY,
            loading = busy,
            enabled = normalizedPhone.length == 11 &&
                (if (useSmsMode) smsCode.length >= 4 else password.isNotEmpty()),
            icon = if (busy) null else if (useSmsMode) Icons.Outlined.Sms else Icons.Outlined.Lock,
            modifier = Modifier.fillMaxWidth(),
            onClick = {
                val targetPhone = normalizedPhone
                errorMsg = null
                infoMsg = null
                busy = true
                scope.launch {
                    val r = if (useSmsMode) {
                        onLoginBySms(targetPhone, smsCode.trim())
                    } else {
                        onLoginByPassword(targetPhone, password, rememberPassword)
                    }
                    busy = false
                    if (r is ShowerResult.Ok) {
                        onLoginSuccess()
                    } else {
                        errorMsg = r.describe()
                    }
                }
            }
        )
    }
}
