package com.mju.campus.data.update

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import com.mju.campus.BuildConfig
import com.mju.campus.data.net.MjuHttp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.math.max

/** GitHub Release 下载与检查镜像源。 */
data class UpdateMirror(
    val id: String,
    val name: String,
    val subtitle: String,
    val prefix: String
) {
    /** 将原始 GitHub URL 包装为当前镜像地址；直连源原样返回。 */
    fun wrap(rawUrl: String): String =
        if (prefix.isBlank()) rawUrl else "${prefix.trimEnd('/')}/${rawUrl.trimStart('/')}"
}

data class UpdateInfo(
    val versionName: String,
    val tagName: String,
    /** 始终保存规范化的 GitHub 原始下载链接，下载时按所选镜像动态包装。 */
    val downloadUrl: String,
    val assetName: String,
    val notes: String = "",
    /** 本次成功查到版本信息的镜像 ID，下载时可优先复用同一连通节点。 */
    val checkedMirrorId: String? = null
)

data class DownloadProgress(
    val percent: Int,
    val downloadedBytes: Long,
    val totalBytes: Long,
    val mirrorName: String,
    val mirrorId: String,
    val speedBytesPerSec: Long
)

sealed interface UpdateCheckResult {
    data class Available(val info: UpdateInfo) : UpdateCheckResult
    data object UpToDate : UpdateCheckResult
}

/**
 * 从 GitHub Releases 检查更新、多镜像加速下载 APK 并交给系统安装器。
 *
 * 针对校园网 / 国内网络直连 GitHub 容易超时的问题：
 *  1. 内置多个常用 GitHub 镜像加速节点 + 官方直连兜底；
 *  2. 检查更新与 APK 下载均支持自动按序回退（单节点超时快速切下一个）以及用户手动指定镜像；
 *  3. 下载时校验 Content-Type 与 ZIP/APK 魔数（`PK`），防止镜像返回 HTML 错误页误当作安装包。
 */
object UpdateManager {

    const val REPO = "Yun1uo-07/Mju-tool"
    const val RELEASES_PAGE_URL = "https://github.com/$REPO/releases/latest"

    private const val GITHUB = "https://github.com"
    private const val LATEST_URL = "$GITHUB/$REPO/releases/latest"
    private const val ATOM_URL = "$GITHUB/$REPO/releases.atom"
    private const val API_URL = "https://api.github.com/repos/$REPO/releases/latest"
    private const val USER_AGENT = "MjuCampus/${BuildConfig.VERSION_NAME}"
    private const val MIN_VALID_APK_BYTES = 200L * 1024L

    val MIRRORS: List<UpdateMirror> = listOf(
        UpdateMirror("ghproxy_com", "镜像 1 · gh-proxy", "国内高速加速", "https://gh-proxy.com/"),
        UpdateMirror("ghfast", "镜像 2 · ghfast", "稳定加速节点", "https://ghfast.top/"),
        UpdateMirror("ghproxy_net", "镜像 3 · ghproxy.net", "经典加速节点", "https://ghproxy.net/"),
        UpdateMirror("hk_ghproxy", "镜像 4 · 香港节点", "HK 加速线路", "https://hk.gh-proxy.com/"),
        UpdateMirror("gh_llkk", "镜像 5 · llkk", "备用加速节点", "https://gh.llkk.cc/"),
        UpdateMirror("ghproxy_cc", "镜像 6 · ghproxy.cc", "备用加速节点", "https://ghproxy.cc/"),
        UpdateMirror("direct", "GitHub 直连", "官方原始源", "")
    )

    private val checkHttp by lazy {
        MjuHttp.plain.newBuilder()
            .connectTimeout(7, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .callTimeout(15, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    private val downloadHttp by lazy {
        MjuHttp.plain.newBuilder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    /**
     * 检查最新版本。
     *
     * @param preferredMirrorId null 表示自动依次尝试所有镜像；非 null 时优先尝试指定镜像，失败再回退其它节点。
     * @param onStatus 实时回调当前尝试的节点，便于界面展示进度。
     */
    suspend fun check(
        preferredMirrorId: String? = null,
        onStatus: (String) -> Unit = {}
    ): UpdateCheckResult = withContext(Dispatchers.IO) {
        val candidates = orderedMirrors(preferredMirrorId = preferredMirrorId)
        val errors = ArrayList<String>()

        for (mirror in candidates) {
            currentCoroutineContext().ensureActive()
            onStatus("正在通过「${mirror.name}」检查最新版本…")
            val info = runCatching {
                checkViaMirrorHtml(mirror)
                    ?: checkViaMirrorAtom(mirror)
                    ?: if (mirror.id == "direct") checkViaApi(mirror) else null
            }.onFailure { err ->
                if (err is CancellationException) throw err
                errors += "${mirror.name}: ${err.message ?: "连接超时"}"
            }.getOrNull()

            if (info != null) {
                return@withContext if (isNewer(info.versionName, BuildConfig.VERSION_NAME)) {
                    UpdateCheckResult.Available(info)
                } else {
                    UpdateCheckResult.UpToDate
                }
            }
        }

        // 兜底再尝试一次 GitHub API（部分网络仅放行 api.github.com）
        onStatus("正在尝试 GitHub API 兜底检查…")
        val apiFallback = runCatching { checkViaApi(MIRRORS.last()) }.getOrNull()
        if (apiFallback != null) {
            return@withContext if (isNewer(apiFallback.versionName, BuildConfig.VERSION_NAME)) {
                UpdateCheckResult.Available(apiFallback)
            } else {
                UpdateCheckResult.UpToDate
            }
        }

        val detail = if (errors.isEmpty()) "" else "（已尝试 ${candidates.size} 个源均超时或不可用）"
        throw IOException("所有镜像源均检查失败$detail，可稍后重试或点击下方用浏览器打开 Release 页")
    }

    /**
     * 下载 APK 安装包，支持多镜像自动回退与实时进度/网速回调。
     *
     * @param preferredMirrorId 用户手动选中的镜像；null 时优先复用检查成功的节点，再依次回退。
     * @param autoFallback 为 true 时若当前镜像失败会自动切换下一个可用镜像。
     */
    suspend fun download(
        context: Context,
        info: UpdateInfo,
        preferredMirrorId: String? = null,
        autoFallback: Boolean = true,
        onStatus: (String) -> Unit = {},
        onProgress: (DownloadProgress) -> Unit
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

        val allOrdered = orderedMirrors(
            preferredMirrorId = preferredMirrorId,
            checkedMirrorId = info.checkedMirrorId
        )
        val candidates = if (autoFallback) allOrdered else listOf(allOrdered.first())
        val failures = ArrayList<String>()

        for (mirror in candidates) {
            currentCoroutineContext().ensureActive()
            if (temp.exists()) temp.delete()
            onStatus("正在连接「${mirror.name}」…")

            val downloadResult = runCatching {
                downloadFromMirror(
                    mirror = mirror,
                    canonicalUrl = info.downloadUrl,
                    tempFile = temp,
                    onProgress = onProgress
                )
            }
            if (downloadResult.isSuccess) {
                if (!temp.renameTo(target)) {
                    temp.copyTo(target, overwrite = true)
                    temp.delete()
                }
                return@withContext target
            }

            val err = downloadResult.exceptionOrNull()
            if (err is CancellationException) {
                temp.delete()
                throw err
            }
            temp.delete()
            val reason = err?.message ?: "连接失败"
            failures += "${mirror.name}：$reason"
            if (autoFallback && mirror != candidates.last()) {
                onStatus("「${mirror.name}」不可用，正在切换下一个镜像…")
            }
        }

        val summary = failures.take(3).joinToString("；")
        throw IOException("全部镜像下载失败（$summary）。可尝试切换其他镜像或使用浏览器下载。")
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

    internal fun orderedMirrors(
        preferredMirrorId: String? = null,
        checkedMirrorId: String? = null
    ): List<UpdateMirror> {
        val result = ArrayList<UpdateMirror>(MIRRORS.size)
        fun push(id: String?) {
            if (id.isNullOrBlank()) return
            val found = MIRRORS.firstOrNull { it.id == id } ?: return
            if (found !in result) result += found
        }
        push(preferredMirrorId)
        push(checkedMirrorId)
        MIRRORS.forEach { if (it !in result) result += it }
        return result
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

    /** 将相对路径、直连路径或被镜像改写后的路径统一还原为规范 GitHub 原始 URL。 */
    internal fun normalizeGithubUrl(rawHref: String): String? {
        val trimmed = rawHref.trim()
        if (trimmed.isBlank()) return null
        val githubIdx = trimmed.indexOf("https://github.com/", ignoreCase = true)
        if (githubIdx >= 0) {
            return trimmed.substring(githubIdx)
        }
        if (trimmed.startsWith("/")) {
            return GITHUB + trimmed
        }
        return null
    }

    internal fun extractTagFromHtmlOrUrl(finalUrl: String, html: String): String? {
        val tagRegex = Regex("""/releases/tag/([^/?#"'<\s]+)""")
        return tagRegex.find(finalUrl)?.groupValues?.get(1)
            ?: tagRegex.find(html)?.groupValues?.get(1)
    }

    internal fun extractApkHref(assetHtml: String): String? {
        val matches = Regex("""href="([^"]*/releases/download/[^"]+\.apk)"""", RegexOption.IGNORE_CASE)
            .findAll(assetHtml)
            .mapNotNull { normalizeGithubUrl(it.groupValues[1]) }
            .toList()
        if (matches.isEmpty()) return null
        return matches.firstOrNull {
            it.substringAfterLast('/').contains("release", ignoreCase = true)
        } ?: matches.first()
    }

    internal fun isValidApkHeader(header: ByteArray, readCount: Int): Boolean =
        readCount >= 2 && header[0] == 0x50.toByte() && header[1] == 0x4B.toByte()

    private suspend fun downloadFromMirror(
        mirror: UpdateMirror,
        canonicalUrl: String,
        tempFile: File,
        onProgress: (DownloadProgress) -> Unit
    ) {
        val url = mirror.wrap(canonicalUrl)
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .header("Accept", "application/vnd.android.package-archive, application/octet-stream, */*")
            .build()

        val call: Call = downloadHttp.newCall(request)
        try {
            call.execute().use { response ->
                if (!response.isSuccessful) {
                    throw IOException("HTTP ${response.code}")
                }
                val contentType = response.header("Content-Type").orEmpty()
                if (contentType.contains("text/html", ignoreCase = true)) {
                    throw IOException("镜像返回了网页而非安装包")
                }
                val body = response.body ?: throw IOException("响应体为空")
                val total = body.contentLength()
                if (total in 1 until MIN_VALID_APK_BYTES) {
                    throw IOException("安装包大小异常（$total 字节）")
                }

                body.byteStream().use { input ->
                    tempFile.outputStream().use { output ->
                        val buffer = ByteArray(64 * 1024)
                        var done = 0L
                        var headerChecked = false
                        val startTime = System.currentTimeMillis()
                        var lastEmitAt = 0L

                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val read = input.read(buffer)
                            if (read == -1) break
                            if (!headerChecked) {
                                if (!isValidApkHeader(buffer, read)) {
                                    throw IOException("文件头校验失败，非有效 APK")
                                }
                                headerChecked = true
                            }
                            output.write(buffer, 0, read)
                            done += read

                            val now = System.currentTimeMillis()
                            if (now - lastEmitAt >= 120L || (total > 0 && done >= total)) {
                                lastEmitAt = now
                                val elapsedMs = (now - startTime).coerceAtLeast(1L)
                                val speed = (done * 1000L) / elapsedMs
                                val percent = if (total > 0) {
                                    ((done * 100) / total).toInt().coerceIn(0, 100)
                                } else {
                                    -1
                                }
                                onProgress(
                                    DownloadProgress(
                                        percent = percent,
                                        downloadedBytes = done,
                                        totalBytes = total,
                                        mirrorName = mirror.name,
                                        mirrorId = mirror.id,
                                        speedBytesPerSec = speed
                                    )
                                )
                            }
                        }

                        if (!headerChecked || done < MIN_VALID_APK_BYTES) {
                            throw IOException("下载不完整（仅 $done 字节）")
                        }
                        if (total > 0 && done < total) {
                            throw IOException("连接中断，文件未下载完整")
                        }
                    }
                }
                onProgress(
                    DownloadProgress(
                        percent = 100,
                        downloadedBytes = tempFile.length(),
                        totalBytes = tempFile.length(),
                        mirrorName = mirror.name,
                        mirrorId = mirror.id,
                        speedBytesPerSec = 0L
                    )
                )
            }
        } catch (e: CancellationException) {
            call.cancel()
            throw e
        }
    }

    private fun checkViaMirrorHtml(mirror: UpdateMirror): UpdateInfo? {
        val request = Request.Builder()
            .url(mirror.wrap(LATEST_URL))
            .header("User-Agent", USER_AGENT)
            .header("Accept", "text/html,application/xhtml+xml")
            .build()
        checkHttp.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return null
            val finalUrl = response.request.url.toString()
            val body = response.body?.string().orEmpty()
            val tag = extractTagFromHtmlOrUrl(finalUrl, body) ?: return null
            val notes = Regex("""<h1>(.*?)</h1>""", RegexOption.DOT_MATCHES_ALL)
                .find(body)?.groupValues?.get(1)?.let(::stripHtml).orEmpty()
            return fetchExpandedAssets(mirror, tag, notes)
        }
    }

    private fun checkViaMirrorAtom(mirror: UpdateMirror): UpdateInfo? {
        val request = Request.Builder()
            .url(mirror.wrap(ATOM_URL))
            .header("User-Agent", USER_AGENT)
            .header("Accept", "application/atom+xml, application/xml, text/xml")
            .build()
        checkHttp.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return null
            val xml = response.body?.string().orEmpty()
            if (!xml.contains("<entry>")) return null
            val firstEntry = xml.substringAfter("<entry>").substringBefore("</entry>")
            val tag = extractTagFromHtmlOrUrl("", firstEntry) ?: return null
            val title = Regex("""<title[^>]*>(.*?)</title>""", RegexOption.DOT_MATCHES_ALL)
                .find(firstEntry)?.groupValues?.get(1)?.let(::stripHtml).orEmpty()
            return fetchExpandedAssets(mirror, tag, title)
        }
    }

    private fun fetchExpandedAssets(
        mirror: UpdateMirror,
        tag: String,
        notes: String
    ): UpdateInfo? {
        val assetUrl = mirror.wrap("$GITHUB/$REPO/releases/expanded_assets/$tag")
        val assetRequest = Request.Builder()
            .url(assetUrl)
            .header("User-Agent", USER_AGENT)
            .build()
        checkHttp.newCall(assetRequest).execute().use { assetResponse ->
            if (!assetResponse.isSuccessful) return null
            val assetHtml = assetResponse.body?.string().orEmpty()
            val canonicalUrl = extractApkHref(assetHtml) ?: return null
            val name = canonicalUrl.substringAfterLast('/')
            return UpdateInfo(
                versionName = tag.removePrefix("v"),
                tagName = tag,
                downloadUrl = canonicalUrl,
                assetName = name,
                notes = notes,
                checkedMirrorId = mirror.id
            )
        }
    }

    private fun checkViaApi(mirror: UpdateMirror): UpdateInfo? {
        val request = Request.Builder()
            .url(mirror.wrap(API_URL))
            .header("User-Agent", USER_AGENT)
            .header("Accept", "application/vnd.github+json")
            .build()
        checkHttp.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return null
            val body = response.body?.string().orEmpty()
            if (!body.trimStart().startsWith("{")) return null
            val json = JSONObject(body)
            if (json.has("message")) return null
            val tag = json.optString("tag_name")
            val assets = json.optJSONArray("assets") ?: return null
            var chosenName = ""
            var chosenUrl = ""
            for (i in 0 until assets.length()) {
                val asset = assets.optJSONObject(i) ?: continue
                val name = asset.optString("name")
                if (!name.endsWith(".apk", ignoreCase = true)) continue
                val url = normalizeGithubUrl(asset.optString("browser_download_url")) ?: continue
                if (chosenUrl.isBlank() || name.contains("release", ignoreCase = true)) {
                    chosenName = name
                    chosenUrl = url
                    if (name.contains("release", ignoreCase = true)) break
                }
            }
            if (chosenUrl.isBlank()) return null
            return UpdateInfo(
                versionName = tag.removePrefix("v"),
                tagName = tag,
                downloadUrl = chosenUrl,
                assetName = chosenName,
                notes = json.optString("body").take(500),
                checkedMirrorId = mirror.id
            )
        }
    }

    private fun stripHtml(value: String): String =
        value.replace(Regex("<[^>]+>"), " ")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace(Regex("\\s+"), " ")
            .trim()
}
