package com.mju.campus.data.shower

import java.io.IOException

/**
 * 趣智校园统一结果契约。
 *
 * 服务端业务失败也返回 HTTP 200，由 [ShowerHttpClient] 统一解包 `success/errorCode`
 * 并映射到这里，避免上层把失败当成空数据静默放过。
 */
sealed class ShowerResult<out T> {
    data class Ok<T>(val value: T) : ShowerResult<T>()

    /** 会话失效（errorCode=8 或 401/403 或挤号文案）。绝不自动重试密码登录。 */
    data object SessionExpired : ShowerResult<Nothing>()

    /** 当前账号对该 projectId 无权访问。 */
    data class NoProjectAccess(val projectId: String) : ShowerResult<Nothing>()

    /** errorCode=13 多次失败账号暂时锁定。 */
    data object AccountLocked : ShowerResult<Nothing>()

    /** errorCode=12 手机号或密码错误。 */
    data object BadCredentials : ShowerResult<Nothing>()

    /** errorCode=29 短信验证码错误或已失效。 */
    data object SmsCodeExpired : ShowerResult<Nothing>()

    /** errorCode=306 设备不在线（可能是蓝牙表或设备断网）。 */
    data class DeviceOffline(val snCode: String, val message: String = "设备不在线") : ShowerResult<Nothing>()

    /** errorCode=307 设备使用中。 */
    data class DeviceBusy(val snCode: String, val message: String = "设备正在使用中") : ShowerResult<Nothing>()

    /** errorCode=519 设备不存在。 */
    data class DeviceNotFound(val snCode: String) : ShowerResult<Nothing>()

    /** 其他服务端业务错误。 */
    data class Remote(val code: Int, val message: String) : ShowerResult<Nothing>()

    /** 网络层异常，可重试。 */
    data class Network(val cause: Throwable) : ShowerResult<Nothing>()

    val isOk: Boolean get() = this is Ok
    fun valueOrNull(): T? = (this as? Ok)?.value
}

/** 将非 [ShowerResult.Ok] 失败结果类型安全地转换到任意目标类型（避免 unchecked cast 警告）。 */
fun <R> ShowerResult<*>.asFailure(): ShowerResult<R> = when (this) {
    is ShowerResult.Ok -> error("Expected failure ShowerResult, got Ok")
    ShowerResult.SessionExpired -> ShowerResult.SessionExpired
    is ShowerResult.NoProjectAccess -> this
    ShowerResult.AccountLocked -> ShowerResult.AccountLocked
    ShowerResult.BadCredentials -> ShowerResult.BadCredentials
    ShowerResult.SmsCodeExpired -> ShowerResult.SmsCodeExpired
    is ShowerResult.DeviceOffline -> this
    is ShowerResult.DeviceBusy -> this
    is ShowerResult.DeviceNotFound -> this
    is ShowerResult.Remote -> this
    is ShowerResult.Network -> this
}

class ShowerApiException(
    val code: Int,
    override val message: String,
    val path: String = "",
    val withAuth: Boolean = true
) : IOException(message + if (path.isNotEmpty()) " ($path)" else "")

fun ShowerResult<*>.describe(): String = when (this) {
    is ShowerResult.Ok -> "成功"
    ShowerResult.SessionExpired -> "登录态已过期或在其他设备登录，请重新登录"
    is ShowerResult.NoProjectAccess -> "当前账号无权操作该校区设备"
    ShowerResult.AccountLocked -> "登录失败次数过多，账号已暂时锁定，请稍后再试"
    ShowerResult.BadCredentials -> "手机号或密码错误"
    ShowerResult.SmsCodeExpired -> "验证码错误或已失效，请重新获取"
    is ShowerResult.DeviceOffline -> message.ifBlank { "设备不在线，若是蓝牙水表请切换蓝牙直连" }
    is ShowerResult.DeviceBusy -> message.ifBlank { "设备正在使用中" }
    is ShowerResult.DeviceNotFound -> "未找到该设备，请核对二维码或 MAC"
    is ShowerResult.Remote -> message.ifBlank { "请求失败（错误码 $code）" }
    is ShowerResult.Network -> "网络连接失败，请检查网络后重试"
}
