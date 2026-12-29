package com.mju.campus.data.jwglxt

import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * 只串行化本地提交，不在网络请求期间占锁。账号切换完成后，旧请求失去写入资格。
 * 登录过程中读取到的旧代号也会在切换结束时失效。
 */
internal class AcademicSessionLock {
    private val commits = Mutex()
    private val epoch = AtomicLong()
    val generation get() = epoch.get()

    suspend fun <T> read(action: suspend () -> T): Pair<Long, T> =
        commits.withLock { generation to action() }

    suspend fun <T> commit(owner: Long, action: suspend () -> T): T = commits.withLock {
        check(owner == generation) { "教务账号已变化，请重新查询" }
        action()
    }

    suspend fun replace(expected: Long? = null, action: suspend () -> Unit): Long = commits.withLock {
        check(expected == null || expected == generation) { "教务登录状态已变化，请重新登录" }
        try {
            action()
        } finally {
            epoch.incrementAndGet()
        }
        generation
    }
}
