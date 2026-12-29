package com.mju.campus.platform.web

import android.graphics.Bitmap
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient

/** WebView also calls onPageFinished for its built-in error page. Never start a query from it. */
internal abstract class CampusPageClient : WebViewClient() {
    var ready = false
        private set
    private var failed = false

    final override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
        ready = false
        failed = false
        loading(view, url)
    }

    final override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
        if (request.isForMainFrame) fail(view, null)
    }

    final override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, response: WebResourceResponse) {
        if (request.isForMainFrame) fail(view, response.statusCode)
    }

    private fun fail(view: WebView, status: Int?) {
        if (failed) return
        failed = true
        ready = false
        unavailable(view, status)
    }

    final override fun onPageFinished(view: WebView, url: String?) {
        if (failed || url.isNullOrBlank() || url != view.url) return
        ready = true
        pageReady(view, url)
    }

    open fun loading(view: WebView, url: String?) = Unit
    abstract fun unavailable(view: WebView, status: Int?)
    abstract fun pageReady(view: WebView, url: String)
}
