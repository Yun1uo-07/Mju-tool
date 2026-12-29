package com.mju.campus.platform.web

import android.content.Context
import android.webkit.WebView
import com.mju.campus.BuildConfig

/** 地图 Web 资产升级时只清理一次旧缓存。 */
internal fun prepareMapAssets(view: WebView) {
    val prefs = view.context.getSharedPreferences("mju_map", Context.MODE_PRIVATE)
    val stamp = "${BuildConfig.VERSION_CODE}-9"
    if (prefs.getString("asset_stamp", "") == stamp) return
    view.clearCache(true)
    prefs.edit().putString("asset_stamp", stamp).apply()
}
