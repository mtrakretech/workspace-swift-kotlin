package com.violakrd.workspace.data

import android.annotation.SuppressLint
import android.content.Context
import android.os.SystemClock
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import com.violakrd.workspace.core.BrowserCheckSolver
import com.violakrd.workspace.core.SessionCookies
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.HttpUrl
import kotlin.coroutines.resume

/**
 * The host sometimes answers with a page that wants to see a real browser. This opens the site once, out of sight, the
 * way the old app did all the time, and shares what the browser was given with the app's own connection.
 */
class HiddenBrowserCheck(
    private val context: Context,
    private val cookies: SessionCookies,
    private val userAgent: String,
) : BrowserCheckSolver {
    private val one = Mutex()
    private var passedAt = 0L

    override suspend fun solve(url: HttpUrl): Boolean = one.withLock {
        // Several requests meet the page at the same moment. The first one solves it for all.
        if (SystemClock.elapsedRealtime() - passedAt < 5_000) return true
        val passed = withContext(Dispatchers.Main) { withTimeoutOrNull(25_000) { open(url) } } == true
        if (passed) {
            CookieManager.getInstance().flush()
            cookies.adopt(CookieManager.getInstance().getCookie(url.toString()), System.currentTimeMillis() + 12 * 60 * 60 * 1000L)
            passedAt = SystemClock.elapsedRealtime()
        }
        passed
    }

    @SuppressLint("SetJavaScriptEnabled")
    private suspend fun open(url: HttpUrl): Boolean {
        val view = try {
            WebView(context)
        } catch (_: RuntimeException) {
            // A phone without a working web view cannot pass, and must not crash either.
            return false
        }
        try {
            view.settings.javaScriptEnabled = true
            view.settings.domStorageEnabled = true
            view.settings.userAgentString = userAgent
            view.webViewClient = WebViewClient()
            view.loadUrl(url.toString())
            // The website's own page has this element. The check's page does not. The caller sets the time limit.
            do delay(400) while (view.ask("document.getElementById('root') !== null") != "true")
            return true
        } finally {
            view.stopLoading()
            view.destroy()
        }
    }

    private suspend fun WebView.ask(script: String): String? = suspendCancellableCoroutine { waiting ->
        evaluateJavascript(script) { if (waiting.isActive) waiting.resume(it) }
    }
}
