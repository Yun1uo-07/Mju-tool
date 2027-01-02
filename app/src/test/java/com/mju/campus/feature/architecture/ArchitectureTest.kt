package com.mju.campus.feature.architecture

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/** Multi-module & layered architecture guardrails for MjuCampus. */
class ArchitectureTest {
    private val appDir = sequenceOf(File("."), File("app"))
        .first { it.resolve("src/main/java/com/mju/campus/ui/MainViewModel.kt").isFile }
    private val root = appDir.resolve("src/main/java/com/mju/campus")
    private val repoRoot = if (appDir.resolve("sdk").isDirectory) appDir else appDir.canonicalFile.parentFile

    private fun checkSources(layer: String, violates: (String, String) -> Boolean) {
        val sources = root.resolve(layer).walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()
        assertTrue("No sources in $layer", sources.isNotEmpty())
        val problems = mutableListOf<String>()
        sources.forEach { file ->
            val path = file.relativeTo(root).invariantSeparatorsPath
            file.readLines().forEachIndexed { index, line ->
                val code = line.trim()
                if (!code.startsWith("//") && !code.startsWith("*") && !code.startsWith("/*") &&
                    violates(path, code)
                ) {
                    problems.add("$path:${index + 1}")
                }
            }
        }
        assertTrue("Unexpected dependencies in $layer\n${problems.joinToString("\n")}", problems.isEmpty())
    }

    @Test
    fun dataDoesNotDependOnFeaturesOrPages() {
        checkSources("data") { _, line ->
            line.startsWith("import com.mju.campus.ui.") ||
                line.startsWith("import com.mju.campus.feature.") ||
                line.startsWith("import androidx.compose.")
        }
    }

    @Test
    fun featureLogicDoesNotDependOnPagesOrWebView() {
        checkSources("feature") { _, line ->
            line.startsWith("import com.mju.campus.ui.") ||
                line.startsWith("import androidx.compose.") ||
                line.startsWith("import android.webkit.")
        }
    }

    @Test
    fun pagesDoNotDependOnTheWholeAppGraph() {
        val assembly = setOf("ui/MainViewModel.kt", "ui/AppRoot.kt")
        val graph = Regex("""\b(MainViewModel|AppRepository)\b""")
        checkSources("ui") { path, line -> path !in assembly && graph.containsMatchIn(line) }
    }

    @Test
    fun pagesDoNotSendRequestsHandleCookiesOrWriteStorageDirectly() {
        val forbidden = listOf(
            "okhttp3.", "android.bluetooth.", "androidx.datastore.", "java.net.HttpURLConnection",
            "java.net.URLConnection", "java.net.URL(", ".openConnection(", ".newCall(",
            "new XMLHttpRequest(", "CookieManager", "SecureStore", "MjuHttp", "UpdateManager",
            ".getSharedPreferences(", "runBlocking", "MainScope(", "removeAllCookies(",
            "CalendarSyncHelper.syncCoursesToSystemCalendar(", "CalendarSyncHelper.clearSyncedEvents("
        )
        val appService = Regex("""^import com\.mju\.campus\.data\..*\w+(Api|Client)(?:\s|$)""")
        val sdkService = Regex("""^import com\.mju\.sdk\..*\w+(Api|Client|Sdk)(?:\s|$)""")
        checkSources("ui") { _, line ->
            forbidden.any(line::contains) || appService.containsMatchIn(line) || sdkService.containsMatchIn(line)
        }
    }

    @Test
    fun pureJvmSdksDoNotDependOnAndroid() {
        val sdkRoot = repoRoot.resolve("sdk")
        assertTrue("sdk/ directory not found at ${sdkRoot.path}", sdkRoot.isDirectory)
        val sdkSources = sdkRoot.walkTopDown()
            .filter { it.isFile && it.extension == "kt" && it.invariantSeparatorsPath.contains("/src/main/") }
            .toList()
        assertTrue("No SDK sources found", sdkSources.isNotEmpty())
        val problems = mutableListOf<String>()
        sdkSources.forEach { file ->
            val rel = file.relativeTo(repoRoot).invariantSeparatorsPath
            file.readLines().forEachIndexed { index, line ->
                val code = line.trim()
                if (code.startsWith("import android.") || code.startsWith("import androidx.")) {
                    problems.add("$rel:${index + 1}: $code")
                }
            }
        }
        assertTrue("Android imports leaked into pure-JVM SDKs:\n${problems.joinToString("\n")}", problems.isEmpty())
    }
}
