package com.mju.campus.platform.location

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Looper
import androidx.core.content.ContextCompat
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/**
 * 定位签到取坐标。
 *
 * 没有引 play-services-location：整个 App 只有这一个地方要定位，
 * 为一次 `getCurrentLocation` 背一个 GMS 依赖不值得（离线构建也拉不到）。
 * 系统 [LocationManager] 的 `requestSingleUpdate` 足够，取不到就返回上次已知位置。
 */
object CxLocation {

    fun granted(context: Context): Boolean {
        val fine = ContextCompat.checkSelfPermission(
            context, Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(
            context, Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        return fine || coarse
    }

    /** 取一次当前位置；超时 / 无权限返回 null（调用方退化成网页版）。 */
    suspend fun current(context: Context, timeoutMs: Long = 9000L): Location? {
        if (!granted(context)) return null
        val manager = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
            ?: return null
        val providers = runCatching {
            manager.getProviders(true).filter {
                it == LocationManager.GPS_PROVIDER || it == LocationManager.NETWORK_PROVIDER
            }
        }.getOrDefault(emptyList())
        if (providers.isEmpty()) return null
        val last = providers.mapNotNull { provider ->
            try {
                manager.getLastKnownLocation(provider)
            } catch (_: SecurityException) {
                null
            } catch (_: IllegalArgumentException) {
                null
            }
        }.maxByOrNull { it.time }

        val fresh = withTimeoutOrNull(timeoutMs) {
            suspendCancellableCoroutine<Location?> { cont ->
                var done = false
                val listener = object : LocationListener {
                    override fun onLocationChanged(location: Location) {
                        if (!done) {
                            done = true
                            runCatching { manager.removeUpdates(this) }
                            cont.resume(location)
                        }
                    }

                    @Deprecated("API 29 起由 onLocationChanged 覆盖")
                    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit

                    override fun onProviderEnabled(provider: String) = Unit

                    override fun onProviderDisabled(provider: String) = Unit
                }
                var registered = false
                for (provider in providers) {
                    if (done || !cont.isActive) break
                    try {
                        @Suppress("DEPRECATION")
                        manager.requestSingleUpdate(provider, listener, Looper.getMainLooper())
                        registered = true
                    } catch (_: SecurityException) {
                        // 粗略定位可能只允许网络提供程序。
                    } catch (_: IllegalArgumentException) {
                        // 提供程序可能已关闭。
                    }
                }
                if (!registered && !done && cont.isActive) {
                    done = true
                    cont.resume(null)
                }
                cont.invokeOnCancellation {
                    runCatching { manager.removeUpdates(listener) }
                }
            }
        }
        if (!granted(context)) return null
        return fresh ?: last
    }
}
