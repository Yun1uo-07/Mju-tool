package com.mju.campus.feature.update

import com.mju.campus.data.update.DownloadProgress
import com.mju.campus.data.update.SignatureCheckResult
import com.mju.campus.data.update.UpdateCheckResult
import com.mju.campus.data.update.UpdateInfo
import com.mju.campus.data.update.UpdateMirror
import com.mju.campus.data.update.UpdateSource
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

class UpdateFeatureTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val info = UpdateInfo("1", "test", "https://example.invalid/file", "fixture")
    private val backend = Fake()
    private val model = UpdateFeature(scope, backend)

    @After fun release() = scope.cancel()

    @Test fun checkingDoesNotDownloadAndOnlyUsesValidMirrorChoices() {
        model.select("b")
        model.select("removed")
        model.check()
        assertEquals("b", backend.checked)
        assertEquals(UpdateUiState.Available(info), model.state.value)
        assertEquals("b", model.browserUrl(info))
        assertTrue(backend.requests.isEmpty())
        model.select(null)
        backend.result = UpdateCheckResult.UpToDate
        model.check()
        assertEquals(UpdateUiState.UpToDate, model.state.value)
        assertNull(backend.checked)
    }

    @Test fun switchRejectsLateProgressAndWrapsToTheFirstMirror() {
        backend.wait = CompletableDeferred()
        model.select("b")
        model.download(info)
        val late = backend.reports.last()
        assertEquals("Alpha", model.nextMirror(info, "b"))
        assertEquals(listOf("b", "a"), backend.requests)
        backend.reports.last()("current")
        late("obsolete")
        assertEquals("current", (model.state.value as UpdateUiState.Downloading).status)
        backend.wait!!.complete(Unit)
        assertEquals(1, backend.launches)
        assertTrue(model.state.value is UpdateUiState.Installing)
    }

    @Test fun cancelledDownloadCannotLaunchInstallerOrOverwriteScreen() {
        backend.wait = CompletableDeferred()
        model.download(info)
        model.cancel()
        backend.reports.first()("late")
        backend.wait!!.complete(Unit)
        assertEquals(UpdateUiState.Available(info), model.state.value)
        assertEquals(0, backend.launches)
    }

    @Test fun incompatibleAndUnknownSignaturesNeverOpenInstaller() {
        backend.signature = SignatureCheckResult.Mismatch("a", "b")
        model.download(info)
        assertEquals(UpdateUiState.SignatureMismatch(info, "a", "b"), model.state.value)
        model.reopen()
        backend.signature = SignatureCheckResult.Unknown
        model.download(info)
        assertTrue(model.state.value is UpdateUiState.Error)
        model.reopen()
        assertEquals(0, backend.launches)
    }

    @Test fun installerRetryRechecksFileAndPreservesTheVersionOnFailure() {
        model.download(info)
        model.reopen()
        assertEquals(2, backend.launches)
        backend.signature = SignatureCheckResult.Unknown
        model.reopen()
        assertEquals(2, backend.launches)
        assertEquals(info, (model.state.value as UpdateUiState.Error).info)
    }

    @Test fun transferFailureCanBeRetriedWithoutAnotherVersionLookup() {
        backend.offline = true
        model.download(info)
        assertEquals(info, (model.state.value as UpdateUiState.Error).info)
        assertEquals(0, backend.launches)
        backend.offline = false
        model.download(info)
        assertEquals(1, backend.launches)
    }

    private inner class Fake : UpdateSource {
        override val mirrors = listOf(UpdateMirror("a", "Alpha", "", ""), UpdateMirror("b", "Beta", "", ""))
        var checked: String? = null
        var result: UpdateCheckResult = UpdateCheckResult.Available(info)
        var wait: CompletableDeferred<Unit>? = null
        var signature: SignatureCheckResult = SignatureCheckResult.Compatible
        var offline = false
        val requests = mutableListOf<String?>()
        val reports = mutableListOf<(String) -> Unit>()
        var launches = 0
        override fun browserUrl(info: UpdateInfo?, preferred: String?) = preferred.orEmpty()
        override suspend fun check(preferred: String?, status: (String) -> Unit): UpdateCheckResult {
            checked = preferred
            return result
        }
        override suspend fun download(
            info: UpdateInfo, preferred: String?, status: (String) -> Unit, progress: (DownloadProgress) -> Unit
        ): File {
            requests.add(preferred)
            reports.add(status)
            if (offline) throw IOException("offline")
            wait?.await()
            return File("unused")
        }
        override suspend fun signature(file: File) = signature
        override fun install(file: File) { launches++ }
    }
}
