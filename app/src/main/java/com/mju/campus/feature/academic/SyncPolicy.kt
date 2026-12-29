package com.mju.campus.feature.academic

/** 前台恢复按所选学期的成功时间判断。失败不会推进成功时间，但会短暂限制重试。 */
object SyncPolicy {
    const val TTL_MS = 12L * 60 * 60 * 1000
    const val MIN_GAP_MS = 3L * 60 * 1000

    fun shouldAutoSync(
        lastSyncAt: Long,
        now: Long = System.currentTimeMillis(),
        lastAttempt: Long? = null,
        scheduled: Boolean = false
    ): Boolean {
        if (lastAttempt != null && now - lastAttempt in 0 until MIN_GAP_MS) return false
        if (lastSyncAt <= 0L || now < lastSyncAt) return true
        return now - lastSyncAt >= if (scheduled) MIN_GAP_MS else TTL_MS
    }
}
