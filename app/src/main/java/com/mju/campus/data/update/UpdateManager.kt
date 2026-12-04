package com.mju.campus.data.update

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import com.mju.campus.BuildConfig
import com.mju.campus.data.net.MjuHttp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.math.max

data class UpdateInfo(
    val versionName: String,
    val tagName: String,
    val downloadUrl: String,
    val assetName: String,
    val notes: String = ""
)

sealed interface UpdateCheckResult {
    data class Available(val info: UpdateInfo) : UpdateCheckResult
    data object UpToDate : UpdateCheckResult
}

/**
 * 从 GitHub Releases 检查更新、下载 APK 并交给系统安装器。
 *
 * 采用两步：
 *  1. 请求 `/releases/latest`，从重定向后的 URL 取 tag（不依赖 API 限额）；
 *  2. 请求 `expanded_assets` 页面解析 APK 链接。
 * 如果网页结构变化，再回退到 GitHub API。
 */
object UpdateManager {

    private const val REPO = "Yun1uo-07/Mju-tool"
    private const val GITHUB = "https://github.com"
    private const val LATEST_URL = "$GITHUB/$REPO/releases/latest"
    private const val API_URL = "https://api.github.com/repos/$REPO/releases/latest"
    private const val USER_AGENT = "MjuCampus/${BuildConfig.VERSION_NAME}"

    private val http by lazy {
        MjuHttp.plain.newBuilder()
            .readTimeout(30, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    suspend fun check(): UpdateCheckResult = withContext(Dispatchers.IO) {
        val info = checkViaHtml() ?: checkViaApi()
            ?: throw IOException("检查更新失败，请检查网络后重试")
        if (isNewer(info.versionName, BuildConfig.VERSION_NAME)) {
            UpdateCheckResult.Available(info)
        } else {
            UpdateCheckResult.UpToDate
        }
    }

    suspend fun download(
        context: Context,
        info: UpdateInfo,
        onProgress: (Int) -> Unit
    ): File = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        // 下载前清掉上一次的安装包/半成品，避免缓存目录越堆越大
        dir.listFiles()?.forEach { file ->
            if (file.isFile && (file.name.endsWith(".apk") || file.name.endsWith(".part"))) {
                file.delete()
            }
        }
        val safeName = info.assetName
            .replace(Regex("""[^A-Za-z0-9._-]"""), "_")
            .ifBlank { "mju-update.apk" }
        val target = File(dir, safeName)
        val temp = File(dir, "$safeName.part")
        val request = Request.Builder()
            .url(info.downloadUrl)
            .header("User-Agent", USER_AGENT)
            .build()
        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("下载失败：HTTP ${response.code}")
            val body = response.body ?: throw IOException("下载失败：响应为空")
            val total = body.contentLength()
            body.byteStream().use { input ->
                temp.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var read: Int
                    var done = 0L
                    while (input.read(buffer).also { read = it } != -1) {
                        output.write(buffer, 0, read)
                        done += read
                        if (total > 0) {
                            onProgress(((done * 100) / total).toInt().coerceIn(0, 100))
                        }
                    }
                }
            }
        }
        if (!temp.renameTo(target)) {
            temp.copyTo(target, overwrite = true)
            temp.delete()
        }
        onProgress(100)
        target
    }

    /** 打开系统安装器。APK 通过 FileProvider 暴露，安装完成后由 [cleanup] 清理。 */
    fun install(context: Context, file: File) {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    /** App 启动时清掉旧的更新安装包；保留刚下载的 10 分钟，避免安装器还没读完就删掉。 */
    fun cleanup(context: Context) {
        runCatching {
            val dir = File(context.cacheDir, "updates")
            val cutoff = System.currentTimeMillis() - 10 * 60 * 1000L
            dir.listFiles()?.forEach { file ->
                if (file.isFile && file.lastModified() < cutoff) file.delete()
            }
        }
    }

    internal fun isNewer(latest: String, current: String): Boolean {
        fun numbers(value: String): List<Int> =
            Regex("""\d+""").findAll(value).map { it.value.toIntOrNull() ?: 0 }.toList()
        val a = numbers(latest)
        val b = numbers(current)
        for (i in 0 until max(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }

    private fun checkViaHtml(): UpdateInfo? = runCatching {
        val request = Request.Builder()
            .url(LATEST_URL)
            .header("User-Agent", USER_AGENT)
            .header("Accept", "text/html,application/xhtml+xml")
            .build()
        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return@use null
            val finalUrl = response.request.url.toString()
            val tag = Regex("""/releases/tag/([^/?#]+)""").find(finalUrl)
                ?.groupValues?.get(1) ?: return@use null
            val body = response.body?.string().orEmpty()
            val notes = Regex("""<h1>(.*?)</h1>""", RegexOption.DOT_MATCHES_ALL)
                .find(body)?.groupValues?.get(1)?.let(::stripHtml).orEmpty()
            val assetRequest = Request.Builder()
                .url("$GITHUB/$REPO/releases/expanded_assets/$tag")
                .header("User-Agent", USER_AGENT)
                .build()
            http.newCall(assetRequest).execute().use { assetResponse ->
                if (!assetResponse.isSuccessful) return@use null
                val assetHtml = assetResponse.body?.string().orEmpty()
                val href = Regex("""href="(/[^"]+/releases/download/[^"]+\.apk)"""")
                    .find(assetHtml)?.groupValues?.get(1) ?: return@use null
                val name = href.substringAfterLast('/')
                UpdateInfo(
                    versionName = tag.removePrefix("v"),
                    tagName = tag,
                    downloadUrl = GITHUB + href,
                    assetName = name,
                    notes = notes
                )
            }
        }
    }.getOrNull()

    private fun checkViaApi(): UpdateInfo? = runCatching {
        val request = Request.Builder()
            .url(API_URL)
            .header("User-Agent", USER_AGENT)
            .header("Accept", "application/vnd.github+json")
            .build()
        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return@use null
            val body = response.body?.string().orEmpty()
            val json = JSONObject(body)
            if (json.has("message")) return@use null
            val tag = json.optString("tag_name")
            val assets = json.optJSONArray("assets") ?: return@use null
            var chosenName = ""
            var chosenUrl = ""
            for (i in 0 until assets.length()) {
                val asset = assets.optJSONObject(i) ?: continue
                val name = asset.optString("name")
                if (!name.endsWith(".apk", ignoreCase = true)) continue
                val url = asset.optString("browser_download_url")
                if (url.isBlank()) continue
                // 优先 release 包，其次第一个 APK
                if (chosenUrl.isBlank() || name.contains("release", ignoreCase = true)) {
                    chosenName = name
                    chosenUrl = url
                    if (name.contains("release", ignoreCase = true)) break
                }
            }
            if (chosenUrl.isBlank()) return@use null
            UpdateInfo(
                versionName = tag.removePrefix("v"),
                tagName = tag,
                downloadUrl = chosenUrl,
                assetName = chosenName,
                notes = json.optString("body").take(500)
            )
        }
    }.getOrNull()

    private fun stripHtml(value: String): String =
        value.replace(Regex("<[^>]+>"), " ")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace(Regex("\\s+"), " ")
            .trim()
}
