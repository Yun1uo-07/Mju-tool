package com.mju.campus.data.update

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.FileProvider
import com.mju.campus.BuildConfig
import com.mju.campus.data.net.MjuHttp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.security.MessageDigest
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
    /** 本次竞速胜出的镜像 ID。 */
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

data class MirrorProbeResult(
    val mirror: UpdateMirror,
    val elapsedMs: Long,
    val ok: Boolean
)

sealed interface UpdateCheckResult {
    data class Available(val info: UpdateInfo) : UpdateCheckResult
    data object UpToDate : UpdateCheckResult
}

sealed interface SignatureCheckResult {
    data object Compatible : SignatureCheckResult
    data class Mismatch(val installedShortSha: String, val apkShortSha: String) : SignatureCheckResult
    data object Unknown : SignatureCheckResult
}

/**
 * 面向中国区网络深度优化的 GitHub Releases 更新引擎：
 * 1. **并发竞速检查**：所有国内加速镜像同时发起检查，最快节点秒回后立刻取消其余请求；
 * 2. **并发 Range 吞吐测速**：自动模式下下载前并行探测 64KB 数据包并校验 APK 魔数，实测选最快节点；
 * 3. **低速熔断切源**：下载持续低速（<40 KB/s）自动熔断并无缝切换至下一最快镜像；
 * 4. **安装前签名预检**：比对已安装 App 与新 APK 证书 SHA-256，签名冲突提前给出清晰处理指引。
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
    private const val LOW_SPEED_THRESHOLD_BPS = 40L * 1024L
    private const val LOW_SPEED_WARMUP_MS = 6_000L
    private const val LOW_SPEED_WINDOW_MS = 3_000L

    val MIRRORS: List<UpdateMirror> = listOf(
        UpdateMirror("edgeone_org", "EdgeOne 国内加速", "腾讯边缘节点，国内推荐", "https://edgeone.gh-proxy.org/"),
        UpdateMirror("hk_org", "香港高速节点", "HK 低延迟线路", "https://hk.gh-proxy.org/"),
        UpdateMirror("ghproxy_org", "gh-proxy.org", "国内主干加速", "https://gh-proxy.org/"),
        UpdateMirror("ghfast", "ghfast 加速", "国内稳定镜像", "https://ghfast.top/"),
        UpdateMirror("cdn_org", "多线 CDN 节点", "国内 CDN 分流", "https://cdn.gh-proxy.org/"),
        UpdateMirror("v6_org", "IPv6 双栈节点", "校园网 IPv6 直连加速", "https://v6.gh-proxy.org/"),
        UpdateMirror("ghproxy_com", "gh-proxy.com", "经典备用线路", "https://gh-proxy.com/"),
        UpdateMirror("direct", "GitHub 直连", "官方原始源", "")
    )

    private val checkHttp by lazy {
        MjuHttp.plain.newBuilder()
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(6, TimeUnit.SECONDS)
            .callTimeout(8, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    private val probeHttp by lazy {
        MjuHttp.plain.newBuilder()
            .connectTimeout(3, TimeUnit.SECONDS)
            .readTimeout(4, TimeUnit.SECONDS)
            .callTimeout(5, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    private val downloadHttp by lazy {
        MjuHttp.plain.newBuilder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    /**
     * 检查最新版本：
     * - 自动模式（`preferredMirrorId == null`）：并发竞速所有国内镜像，首个有效响应即刻返回；
     * - 手动模式：先尝试指定镜像，失败则并发竞速其余全部镜像。
     */
    suspend fun check(
        preferredMirrorId: String? = null,
        onStatus: (String) -> Unit = {}
    ): UpdateCheckResult = withContext(Dispatchers.IO) {
        if (!preferredMirrorId.isNullOrBlank()) {
            val preferred = MIRRORS.firstOrNull { it.id == preferredMirrorId }
            if (preferred != null) {
                onStatus("正在通过「${preferred.name}」检查最新版本…")
                val hit = runCatching { querySingleMirror(preferred) }.getOrNull()
                if (hit != null) {
                    return@withContext toCheckResult(hit)
                }
                onStatus("「${preferred.name}」响应失败，正在并发竞速其余国内节点…")
            }
        } else {
            onStatus("正在并发竞速 ${MIRRORS.size} 个加速节点，自动取最快响应…")
        }

        val raceCandidates = MIRRORS.filter { it.id != preferredMirrorId }
        val winner = raceCheckMirrors(raceCandidates)
        if (winner != null) {
            return@withContext toCheckResult(winner)
        }

        // 兜底直接查 GitHub API（部分校园网/代理环境仅放行 api.github.com）
        onStatus("正在尝试 GitHub API 兜底检查…")
        val apiFallback = runCatching { checkViaApi(MIRRORS.last()) }.getOrNull()
        if (apiFallback != null) {
            return@withContext toCheckResult(apiFallback)
        }

        throw IOException("所有 ${MIRRORS.size} 个镜像源均检查失败，请检查网络或点击下方用浏览器打开 Release 页")
    }

    private fun toCheckResult(info: UpdateInfo): UpdateCheckResult =
        if (isNewer(info.versionName, BuildConfig.VERSION_NAME)) {
            UpdateCheckResult.Available(info)
        } else {
            UpdateCheckResult.UpToDate
        }

    private suspend fun raceCheckMirrors(mirrors: List<UpdateMirror>): UpdateInfo? = coroutineScope {
        val winner = CompletableDeferred<UpdateInfo?>()
        val jobs = mirrors.map { mirror ->
            launch(Dispatchers.IO) {
                val info = runCatching { querySingleMirror(mirror) }.getOrNull()
                if (info != null) {
                    winner.complete(info)
                }
            }
        }
        val watcher = launch {
            jobs.forEach { it.join() }
            if (!winner.isCompleted) winner.complete(null)
        }
        val result = winner.await()
        jobs.forEach { it.cancel() }
        watcher.cancel()
        result
    }

    private fun querySingleMirror(mirror: UpdateMirror): UpdateInfo? =
        checkViaMirrorHtml(mirror)
            ?: checkViaMirrorAtom(mirror)
            ?: if (mirror.id == "direct") checkViaApi(mirror) else null

    /**
     * 并发向候选镜像发起 64KB Range 真实测速，校验返回 APK 文件头（PK），按真实耗时升序返回可用节点。
     */
    suspend fun probeFastestMirrors(
        canonicalUrl: String,
        candidates: List<UpdateMirror> = MIRRORS
    ): List<MirrorProbeResult> = coroutineScope {
        candidates.map { mirror ->
            async(Dispatchers.IO) {
                val t0 = System.currentTimeMillis()
                val ok = runCatching {
                    val req = Request.Builder()
                        .url(mirror.wrap(canonicalUrl))
                        .header("User-Agent", USER_AGENT)
                        .header("Range", "bytes=0-65535")
                        .header("Accept", "application/vnd.android.package-archive, application/octet-stream, */*")
                        .build()
                    probeHttp.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful && resp.code != 206) return@use false
                        val ct = resp.header("Content-Type").orEmpty()
                        if (ct.contains("text/html", ignoreCase = true)) return@use false
                        val stream = resp.body?.byteStream() ?: return@use false
                        val buf = ByteArray(16 * 1024)
                        var headerOk = false
                        var readTotal = 0
                        while (readTotal < 65536) {
                            val n = stream.read(buf)
                            if (n <= 0) break
                            if (!headerOk) {
                                if (!isValidApkHeader(buf, n)) return@use false
                                headerOk = true
                            }
                            readTotal += n
                        }
                        headerOk && readTotal >= 1024
                    }
                }.getOrDefault(false)
                MirrorProbeResult(mirror, System.currentTimeMillis() - t0, ok)
            }
        }.awaitAll().sortedWith(compareBy({ !it.ok }, { it.elapsedMs }))
    }

    /**
     * 下载 APK 安装包：
     * - 自动模式先并发 Range 测速选出当前网络最快国内节点；
     * - 下载过程启用低速熔断（持续 <40 KB/s 自动切下一最快节点）。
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

        val allOrdered: List<UpdateMirror> = if (preferredMirrorId.isNullOrBlank()) {
            onStatus("正在并发测速 ${MIRRORS.size} 个国内加速节点，自动挑选最快线路…")
            val probed = probeFastestMirrors(info.downloadUrl, MIRRORS)
            val fastestOk = probed.firstOrNull { it.ok }
            if (fastestOk != null) {
                onStatus("测速完成：优先「${fastestOk.mirror.name}」（${fastestOk.elapsedMs}ms）")
            }
            probed.map { it.mirror }
        } else {
            orderedMirrors(preferredMirrorId = preferredMirrorId, checkedMirrorId = info.checkedMirrorId)
        }

        val candidates = if (autoFallback) allOrdered else listOf(allOrdered.first())
        val failures = ArrayList<String>()

        for ((idx, mirror) in candidates.withIndex()) {
            currentCoroutineContext().ensureActive()
            if (temp.exists()) temp.delete()
            val hasNext = autoFallback && idx < candidates.lastIndex
            onStatus("正在连接「${mirror.name}」…")

            val downloadResult = runCatching {
                downloadFromMirror(
                    mirror = mirror,
                    canonicalUrl = info.downloadUrl,
                    tempFile = temp,
                    abortOnLowSpeed = hasNext,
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
            if (hasNext) {
                onStatus("「${mirror.name}」$reason，正在自动切换下一个更快节点…")
            }
        }

        val summary = failures.take(3).joinToString("；")
        throw IOException("全部镜像下载失败（$summary）。可点击下方用浏览器下载或稍后重试。")
    }

    /**
     * 安装前校验新 APK 与当前已安装 App 的签名证书是否一致，
     * 避免拉起系统安装器后只弹出晦涩的「应用未安装 / 签名不一致」。
     */
    fun checkSignatureCompatibility(context: Context, apkFile: File): SignatureCheckResult {
        return runCatching {
            val pm = context.packageManager
            val installedSig = installedSignaturesSha256(pm, context.packageName)
            val apkSig = archiveSignaturesSha256(pm, apkFile.absolutePath)
            if (installedSig.isEmpty() || apkSig.isEmpty()) {
                return@runCatching SignatureCheckResult.Unknown
            }
            if (installedSig.any { it in apkSig }) {
                SignatureCheckResult.Compatible
            } else {
                SignatureCheckResult.Mismatch(
                    installedShortSha = installedSig.first().take(12),
                    apkShortSha = apkSig.first().take(12)
                )
            }
        }.getOrDefault(SignatureCheckResult.Unknown)
    }

    private fun installedSignaturesSha256(pm: PackageManager, pkg: String): Set<String> {
        val info: PackageInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            pm.getPackageInfo(pkg, PackageManager.GET_SIGNING_CERTIFICATES)
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageInfo(pkg, PackageManager.GET_SIGNATURES)
        }
        return extractSigHashes(info)
    }

    private fun archiveSignaturesSha256(pm: PackageManager, apkPath: String): Set<String> {
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            @Suppress("DEPRECATION")
            PackageManager.GET_SIGNATURES
        }
        val info = pm.getPackageArchiveInfo(apkPath, flags) ?: return emptySet()
        return extractSigHashes(info)
    }

    private fun extractSigHashes(info: PackageInfo): Set<String> {
        val rawSigs = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val si = info.signingInfo ?: return emptySet()
            if (si.hasMultipleSigners()) si.apkContentsSigners else si.signingCertificateHistory
        } else {
            @Suppress("DEPRECATION")
            info.signatures
        } ?: return emptySet()
        val md = MessageDigest.getInstance("SHA-256")
        return rawSigs.map { sig ->
            md.digest(sig.toByteArray()).joinToString("") { "%02X".format(it) }
        }.toSet()
    }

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
        abortOnLowSpeed: Boolean,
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
                    throw IOException("返回网页而非安装包")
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
                        var windowStartMs = startTime
                        var windowStartBytes = 0L
                        var slowStreak = 0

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
                            // 低速熔断检查（仅在还有其他备用镜像时生效）
                            if (abortOnLowSpeed && now - startTime >= LOW_SPEED_WARMUP_MS && now - windowStartMs >= LOW_SPEED_WINDOW_MS) {
                                val winElapsed = (now - windowStartMs).coerceAtLeast(1L)
                                val winSpeed = ((done - windowStartBytes) * 1000L) / winElapsed
                                if (winSpeed < LOW_SPEED_THRESHOLD_BPS) {
                                    slowStreak++
                                    if (slowStreak >= 2) {
                                        call.cancel()
                                        throw IOException("节点限速过慢（${winSpeed / 1024} KB/s）")
                                    }
                                } else {
                                    slowStreak = 0
                                }
                                windowStartMs = now
                                windowStartBytes = done
                            }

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
