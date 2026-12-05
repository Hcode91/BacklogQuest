package com.backlogquest.app.ui

import android.annotation.SuppressLint
import android.content.Context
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
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.backlogquest.app.data.BacklogViewModel
import com.backlogquest.app.data.GeForceNow

/** Seconds to wait between pages, so it reads at about the pace of a person. */
private const val PAGE_GAP_MS = 4_000L
/** Time for a page to finish drawing its list before it's read. */
private const val SETTLE_MS = 2_000L
/** Never go past this many pages, in case the page links can't be read. */
private const val MAX_PAGES = 400

/**
 * Full-screen window that updates the saved list of GeForce NOW games from gg.deals: it opens
 * the list in the app's browser (you pass Cloudflare's check yourself if it asks), then goes
 * through the pages one by one, adding titles it hasn't seen before and saving after each page.
 * If it's stopped, the next update carries on from the same page.
 */
@Composable
fun GfnListDialog(vm: BacklogViewModel, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val start = remember { GeForceNow.loadExtra(ctx) }
    var saved by remember { mutableStateOf(start) }
    var page by remember { mutableIntStateOf(if (start.resumePage > 0) start.resumePage else 1) }
    var lastPage by remember { mutableIntStateOf(0) }
    var newThisRun by remember { mutableIntStateOf(0) }
    var status by remember { mutableStateOf("Opening gg.deals…") }
    var checking by remember { mutableStateOf(false) }
    var done by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var web by remember { mutableStateOf<WebView?>(null) }
    val handler = remember { Handler(Looper.getMainLooper()) }
    // Bumped for every page load, so a late callback for an older page does nothing.
    var generation by remember { mutableIntStateOf(0) }
    var previousTitles by remember { mutableStateOf(emptySet<String>()) }
    // The page load already read, so a second "finished" for the same page isn't counted twice.
    var handled by remember { mutableIntStateOf(-1) }

    fun save(resume: Int, finished: Boolean) {
        val e = saved.copy(resumePage = resume, updated = if (finished) System.currentTimeMillis() else saved.updated)
        saved = e
        try {
            GeForceNow.saveExtra(ctx, e)
        } catch (_: Exception) {
        }
    }

    fun finish(message: String) {
        done = true
        checking = false
        save(0, true)
        status = message
        vm.loadGeForceNow(force = true)
    }

    fun load(n: Int) {
        generation++
        page = n
        checking = false
        status = "Reading page $n${if (lastPage > 0) " of $lastPage" else ""}…"
        web?.loadUrl(GeForceNow.ggDealsPage(n))
    }

    fun read(gen: Int, tries: Int) {
        val view = web ?: return
        if (gen != generation || done) return
        view.evaluateJavascript(GeForceNow.PAGE_SCRIPT) { raw ->
            if (gen != generation || done) return@evaluateJavascript
            val r = GeForceNow.parsePage(raw)
            when {
                r != null && r.challenge -> {
                    // Cloudflare's check: wait for you to pass it, looking again every few seconds.
                    checking = true
                    status = "gg.deals wants to check you're human. Complete the check below and it'll carry on."
                    handler.postDelayed({ read(gen, 0) }, 3_000)
                }
                r == null || r.titles.isEmpty() -> {
                    if (tries < 3) {
                        handler.postDelayed({ read(gen, tries + 1) }, SETTLE_MS)
                    } else if (page > 1 && lastPage == 0 || (lastPage > 0 && page > lastPage)) {
                        finish("Done. ${"%,d".format(saved.titles.size)} games saved, $newThisRun new.")
                    } else {
                        failed = true
                        save(page, false)
                        status = "Couldn't find any games on page $page. gg.deals may have changed its pages; " +
                            "tell Claude what this page shows. Your progress is saved."
                    }
                }
                else -> {
                    if (handled == gen) return@evaluateJavascript
                    handled = gen
                    checking = false
                    val (merged, added) = GeForceNow.mergeTitles(saved.titles, r.titles)
                    saved = saved.copy(titles = merged)
                    newThisRun += added
                    if (r.lastPage > lastPage) lastPage = r.lastPage
                    val samePageAgain = r.titles.toSet() == previousTitles
                    previousTitles = r.titles.toSet()
                    when {
                        // The site showed the same games again: the list has run out.
                        samePageAgain -> finish("Done. ${"%,d".format(saved.titles.size)} games saved, $newThisRun new.")
                        (lastPage > 0 && page >= lastPage) || page >= MAX_PAGES ->
                            finish("Done. ${"%,d".format(saved.titles.size)} games saved, $newThisRun new.")
                        else -> {
                            save(page + 1, false)
                            status = "Page $page${if (lastPage > 0) " of $lastPage" else ""}: ${r.titles.size} games, $added new " +
                                "(${"%,d".format(saved.titles.size)} saved). Next page in a moment…"
                            val next = page + 1
                            val g = generation
                            handler.postDelayed({ if (g == generation && !done) load(next) }, PAGE_GAP_MS)
                        }
                    }
                }
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            handler.removeCallbacksAndMessages(null)
            web?.stopLoading()
            web?.destroy()
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .background(BQ.Shell)
                .systemBarsPadding()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SectionTitle("GEFORCE NOW LIST", Modifier.weight(1f))
                PixelButton(if (done) "CLOSE" else "STOP") {
                    if (!done) {
                        generation++
                        handler.removeCallbacksAndMessages(null)
                        save(page, false)
                        vm.loadGeForceNow(force = true)
                    }
                    onDismiss()
                }
            }
            Hint(
                "Reads gg.deals' list of GeForce NOW games, page by page, and adds any it hasn't saved yet. " +
                    "Stopping keeps what's been read; next time it carries on from page $page.",
            )
            Text(status, color = if (checking || failed) BQ.CoolFg else BQ.B, fontSize = 13.sp)
            if (failed) {
                PixelButton("TRY THIS PAGE AGAIN", kind = BtnKind.B) {
                    failed = false
                    load(page)
                }
            }
            AndroidView(
                factory = { c ->
                    gfnWebView(c) { gen -> handler.postDelayed({ read(gen, 0) }, SETTLE_MS) }
                        .also { w ->
                            web = w
                            w.tag = { generation }
                            load(page)
                        }
                },
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            )
        }
    }
}

/** The browser window. [onLoaded] gets the page load's number each time a page finishes. */
@SuppressLint("SetJavaScriptEnabled")
private fun gfnWebView(ctx: Context, onLoaded: (Int) -> Unit): WebView {
    val w = WebView(ctx)
    w.settings.javaScriptEnabled = true
    w.settings.domStorageEnabled = true
    w.settings.loadWithOverviewMode = true
    w.settings.useWideViewPort = true
    CookieManager.getInstance().setAcceptCookie(true)
    CookieManager.getInstance().setAcceptThirdPartyCookies(w, true)
    w.webViewClient = object : WebViewClient() {
        override fun onPageFinished(view: WebView, url: String?) {
            @Suppress("UNCHECKED_CAST")
            val gen = (view.tag as? () -> Int)?.invoke() ?: return
            onLoaded(gen)
        }
    }
    return w
}
