package com.backlogquest.app.ui

import android.annotation.SuppressLint
import android.os.Handler
import android.os.Looper
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import org.json.JSONArray

/**
 * Open in browser, for Import from web: the page in the app's own browser, where you can sign in
 * and scroll (or let it scroll by itself until nothing more loads), then Read games hands the
 * page as it is now, with everything that loaded, to [onRead].
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun ScrollReadDialog(address: String, onRead: (html: String, url: String) -> Unit, onDismiss: () -> Unit) {
    var web by remember { mutableStateOf<WebView?>(null) }
    var scrolling by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf("Sign in if the site needs it, then scroll or press AUTO-SCROLL.") }
    val ticker = remember { Handler(Looper.getMainLooper()) }

    // Auto-scroll: to the bottom every 1.5 s; stops once the page hasn't grown for 5 goes.
    // [last page height, goes without growth], kept across recompositions.
    val count = remember { IntArray(2) }
    fun stop(message: String) {
        scrolling = false
        ticker.removeCallbacksAndMessages(null)
        note = message
    }
    fun tick() {
        val w = web ?: return
        w.evaluateJavascript(
            "(function(){window.scrollTo(0,document.documentElement.scrollHeight);" +
                "return [document.documentElement.scrollHeight, document.querySelectorAll('a[href]').length];})()",
        ) { r ->
            if (!scrolling) return@evaluateJavascript
            val a = runCatching { JSONArray(r) }.getOrNull()
            val height = a?.optInt(0) ?: 0
            val links = a?.optInt(1) ?: 0
            if (height == count[0]) count[1]++ else count[1] = 0
            count[0] = height
            if (count[1] >= 5) {
                stop("Nothing more is loading: $links links on the page. Press READ GAMES.")
            } else {
                note = "Scrolling… $links links so far."
                ticker.postDelayed({ tick() }, 1_500)
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            ticker.removeCallbacksAndMessages(null)
            web?.let { it.stopLoading(); it.destroy() }
        }
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.fillMaxSize().background(BQ.Shell2)) {
            Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Hint(note)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (scrolling) PixelButton("STOP SCROLLING") { stop("Stopped. Scroll more or press READ GAMES.") }
                    else PixelButton("AUTO-SCROLL") {
                        count[0] = -1
                        count[1] = 0
                        scrolling = true
                        tick()
                    }
                    PixelButton("READ GAMES", kind = BtnKind.B) {
                        val w = web ?: return@PixelButton
                        stop("Reading…")
                        w.evaluateJavascript("document.documentElement.outerHTML") { r ->
                            val html = runCatching { JSONArray("[$r]").getString(0) }.getOrDefault("")
                            onRead(html, w.url ?: address)
                        }
                    }
                    PixelButton("CLOSE", onClick = onDismiss)
                }
            }
            AndroidView(
                factory = { ctx ->
                    WebView(ctx).apply {
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.loadWithOverviewMode = true
                        settings.useWideViewPort = true
                        CookieManager.getInstance().setAcceptCookie(true)
                        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                        // Links open here, so signing in and moving around stay in the app.
                        webViewClient = WebViewClient()
                        loadUrl(address)
                    }.also { web = it }
                },
                modifier = Modifier.weight(1f).fillMaxWidth(),
            )
        }
    }
}
