package com.mju.campus.feature.architecture

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/** Lightweight checks for the source boundaries in this single Android module. */
class ArchitectureTest {
    private val root = sequenceOf(File("."), File("app"))
        .map { it.resolve("src/main/java/com/mju/campus") }
        .first { it.resolve("ui/MainViewModel.kt").isFile }

    private fun checkSources(layer: String, violates: (String, String) -> Boolean) {
        val sources = root.resolve(layer).walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()
        assertTrue("No sources in $layer", sources.isNotEmpty())
        val problems = mutableListOf<String>()
        sources.forEach { file ->
            val path = file.relativeTo(root).invariantSeparatorsPath
            file.readLines().forEachIndexed { index, line ->
                val code = line.trim()
                if (!code.startsWith("//") && !code.startsWith("*") && !code.startsWith("/*") &&
                    violates(path, code)) {
                    problems.add("$path:${index + 1}")
                }
            }
        }
        assertTrue("Unexpected dependencies in $layer\n${problems.joinToString("\n")}", problems.isEmpty())
    }

    @Test fun dataDoesNotDependOnFeaturesOrPages() {
        checkSources("data") { _, line ->
            line.startsWith("import com.mju.campus.ui.") ||
                line.startsWith("import com.mju.campus.feature.") ||
                line.startsWith("import androidx.compose.")
        }
    }

    @Test fun featureLogicDoesNotDependOnPagesOrWebView() {
        checkSources("feature") { _, line ->
            line.startsWith("import com.mju.campus.ui.") ||
                line.startsWith("import androidx.compose.") ||
                line.startsWith("import android.webkit.")
        }
    }

    @Test fun pagesDoNotDependOnTheWholeAppGraph() {
        val assembly = setOf("ui/MainViewModel.kt", "ui/AppRoot.kt")
        val graph = Regex("""\b(MainViewModel|AppRepository)\b""")
        checkSources("ui") { path, line -> path !in assembly && graph.containsMatchIn(line) }
    }

    @Test fun pagesDoNotSendRequestsHandleCookiesOrWriteStorageDirectly() {
        val forbidden = listOf(
            "okhttp3.", "android.bluetooth.", "androidx.datastore.", "java.net.HttpURLConnection",
            "java.net.URLConnection", "java.net.URL(", ".openConnection(", ".newCall(",
            "new XMLHttpRequest(", "CookieManager", "SecureStore", "MjuHttp", "UpdateManager",
            ".getSharedPreferences(", "runBlocking", "MainScope(", "removeAllCookies(",
            "CalendarSyncHelper.syncCoursesToSystemCalendar(", "CalendarSyncHelper.clearSyncedEvents("
        )
        val service = Regex("""^import com\.mju\.campus\.data\..*\w+(Api|Client)(?:\s|$)""")
        checkSources("ui") { _, line ->
            forbidden.any(line::contains) || service.containsMatchIn(line)
        }
    }
}
