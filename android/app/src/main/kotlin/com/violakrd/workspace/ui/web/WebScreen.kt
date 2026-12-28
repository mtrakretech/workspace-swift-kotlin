package com.violakrd.workspace.ui.web

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.webkit.*
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.violakrd.workspace.session.SignedIn
import com.violakrd.workspace.ui.parts.Quiet
import com.violakrd.workspace.ui.parts.RoundButton
import com.violakrd.workspace.ui.shell.Header
import com.violakrd.workspace.ui.shell.LocalRoom
import com.violakrd.workspace.ui.theme.Icons
import com.violakrd.workspace.ui.theme.Viola

/** Viola AI still opens as the website's page. Its own screen comes with its stage of the build. */
@Composable
fun AssistantScreen(person: SignedIn) = WebPage(person, "Viola AI", "/", null)

@Composable
fun WebScreen(person: SignedIn, title: String, path: String, onBack: () -> Unit) = WebPage(person, title, path, onBack)

/**
 * A page of our own website inside the app, with the person's session. It never leaves our address: every other link
 * opens in the phone's browser, where this session is not known.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun WebPage(person: SignedIn, title: String, path: String, onBack: (() -> Unit)?) {
    val site = person.graph.site
    val room = LocalRoom.current
    var progress by remember { mutableIntStateOf(0) }
    var failed by remember { mutableStateOf(false) }
    var canGoBack by remember { mutableStateOf(false) }
    var view by remember { mutableStateOf<WebView?>(null) }
    var answer by remember { mutableStateOf<ValueCallback<Array<Uri>>?>(null) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        answer?.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(result.resultCode, result.data))
        answer = null
    }
    BackHandler(canGoBack) { view?.goBack() }

    Column(Modifier.fillMaxSize().background(Viola.night).padding(top = room.calculateTopPadding())) {
        Header(title, onBack = onBack) { RoundButton(Icons.Refresh, "Load again", size = 42.dp) { failed = false; view?.reload() } }
        if (progress in 1..99 && !failed) LinearWavyProgressIndicator(progress = { progress / 100f }, modifier = Modifier.fillMaxWidth(), color = Viola.cream, trackColor = Viola.line)
        if (failed) Quiet(Icons.Offline, "This page could not be opened", "Check your connection and try again.") { failed = false; view?.reload() }
        AndroidView(
            factory = { context ->
                WebView(context).apply {
                    setBackgroundColor(0xFF0B0B0B.toInt())
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.mediaPlaybackRequiresUserGesture = false
                    settings.allowFileAccess = false
                    settings.allowContentAccess = false
                    settings.userAgentString = person.graph.userAgent
                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                            if (request.url.host == site.host && request.url.scheme == "https") return false
                            if (request.isForMainFrame && request.url.scheme in setOf("https", "http", "mailto", "tel")) {
                                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, request.url)) }
                            }
                            return true
                        }

                        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                            if (request.isForMainFrame) failed = true
                        }

                        override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) {
                            canGoBack = view.canGoBack()
                        }

                        // Without this the whole app closes when the page's own process runs out of memory.
                        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                            failed = true
                            return true
                        }
                    }
                    webChromeClient = object : WebChromeClient() {
                        override fun onProgressChanged(view: WebView, newProgress: Int) {
                            progress = newProgress
                        }

                        override fun onShowFileChooser(view: WebView, callback: ValueCallback<Array<Uri>>, params: FileChooserParams): Boolean {
                            answer?.onReceiveValue(null)
                            answer = callback
                            return runCatching { pick.launch(params.createIntent()) }.onFailure { answer = null }.isSuccess
                        }
                    }
                    val jar = CookieManager.getInstance()
                    jar.setAcceptThirdPartyCookies(this, false)
                    for (cookie in person.graph.cookies.forWebView()) jar.setCookie(site.toString(), cookie)
                    site.resolve(path)?.takeIf { it.host == site.host }?.let { loadUrl(it.toString()) }
                    view = this
                }
            },
            onRelease = { it.stopLoading(); it.destroy() },
            modifier = Modifier.fillMaxSize().weight(1f).padding(bottom = room.calculateBottomPadding()).imePadding(),
        )
    }
}
