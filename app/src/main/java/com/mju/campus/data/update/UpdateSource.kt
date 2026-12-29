package com.mju.campus.data.update

import android.content.Context
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal interface UpdateSource {
    val mirrors: List<UpdateMirror>
    fun browserUrl(info: UpdateInfo?, preferred: String?): String
    suspend fun check(preferred: String?, status: (String) -> Unit): UpdateCheckResult
    suspend fun download(
        info: UpdateInfo,
        preferred: String?,
        status: (String) -> Unit,
        progress: (DownloadProgress) -> Unit
    ): File
    suspend fun signature(file: File): SignatureCheckResult
    fun install(file: File)
}

internal class AndroidUpdates(private val context: Context) : UpdateSource {
    override val mirrors get() = UpdateManager.MIRRORS

    override fun browserUrl(info: UpdateInfo?, preferred: String?): String {
        if (info == null) return UpdateManager.RELEASES_PAGE_URL
        val mirror = UpdateManager.orderedMirrors(preferred, info.checkedMirrorId).first()
        return mirror.wrap(info.downloadUrl)
    }

    override suspend fun check(preferred: String?, status: (String) -> Unit) =
        UpdateManager.check(preferred, status)

    override suspend fun download(
        info: UpdateInfo,
        preferred: String?,
        status: (String) -> Unit,
        progress: (DownloadProgress) -> Unit
    ): File = downloads.withLock {
        UpdateManager.download(context, info, preferred, autoFallback = true, onStatus = status, onProgress = progress)
    }

    override suspend fun signature(file: File) = withContext(Dispatchers.IO) {
        UpdateManager.checkSignatureCompatibility(context, file)
    }

    override fun install(file: File) = UpdateManager.install(context, file)

    private companion object {
        // 两个镜像写入同一个临时文件。换源时等旧请求退出再开始写入。
        val downloads = Mutex()
    }
}
