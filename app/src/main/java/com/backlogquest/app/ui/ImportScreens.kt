package com.backlogquest.app.ui

import android.annotation.SuppressLint
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.backlogquest.app.data.AppState
import com.backlogquest.app.data.BacklogViewModel
import com.backlogquest.app.data.Game
import com.backlogquest.app.data.ImportError
import com.backlogquest.app.data.ImportItem
import com.backlogquest.app.data.GameStore
import com.backlogquest.app.data.StoreFetch
import com.backlogquest.app.data.StoreSignIn
import com.backlogquest.app.data.deviceName
import com.backlogquest.app.data.fmtNum
import com.backlogquest.app.data.newId
import com.backlogquest.app.data.normTitle
import com.backlogquest.app.data.today
import kotlinx.coroutines.launch
import org.json.JSONArray

/** Full-screen window: sign in to a store, read the library, then pick what to add. */
@Composable
fun StoreImportDialog(vm: BacklogViewModel, store: GameStore, link: String? = null, onDismiss: () -> Unit) {
    val signIn = remember(store) { StoreSignIn(store) }
    var phase by remember { mutableStateOf("signin") } // signin, loading, review, error
    var progress by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    var items by remember { mutableStateOf(listOf<ImportItem>()) }
    var webView by remember { mutableStateOf<WebView?>(null) }
    var gotResult by remember { mutableStateOf(false) }
    var stuck by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()

    fun onResult(result: String) {
        if (gotResult) return
        gotResult = true
        phase = "loading"
        progress = "Signed in. Reading your ${store.label} library…"
        scope.launch {
            try {
                items = StoreFetch.fetch(signIn, result) { msg -> scope.launch { progress = msg } }
                phase = "review"
            } catch (e: ImportError) {
                error = e.message ?: "Something went wrong."
                phase = "error"
            } catch (e: Exception) {
                error = "Couldn't read your ${store.label} library. The store may have changed how it works; " +
                    "let Claude know so the app can be updated."
                phase = "error"
            }
        }
    }

    fun useLink(text: String) {
        val code = signIn.resultFromCopied(text)
        if (code != null) onResult(code)
        else if (store == GameStore.PLAYSTATION) stuck = NO_PSN_CODE
        else stuck = "That isn't the right link yet. It starts with embed.gog.com/on_login_success and has a code in it. " +
            "Finish signing in, then copy the address from the top of the browser."
    }
    LaunchedEffect(link) { link?.let { useLink(it) } }

    FullScreenSheet(onDismiss) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SectionTitle("IMPORT FROM ${store.label.uppercase()}", Modifier.weight(1f))
            PixelButton("CLOSE", onClick = onDismiss)
        }
        when (phase) {
            "signin" -> if (signIn.inBrowser) BrowserSignIn(signIn, stuck, Modifier.weight(1f)) { useLink(it) } else {
                Hint(
                    "Sign in to ${store.label} below. Your password goes straight to ${store.label}; " +
                        "the app only reads your list of games. Use email and password: " +
                        "\"Sign in with Google/Apple\" buttons don't work inside apps.",
                )
                if (signIn.tip.isNotBlank()) Text(signIn.tip, color = BQ.B, fontSize = 13.sp)
                if (stuck.isNotBlank()) Text(stuck, color = BQ.CoolFg, fontSize = 13.sp)
                AndroidView(
                    factory = { ctx ->
                        signInWebView(
                            ctx, signIn,
                            onResult = { r -> onResult(r) },
                            onStuck = { msg -> stuck = msg },
                        ).also { webView = it }
                    },
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    PixelButton("I'VE SIGNED IN", kind = BtnKind.B) {
                        stuck = ""
                        // Steam: ask for the token with the sign-in cookies first.
                        steamFromCookies(signIn, onResult = { r -> onResult(r) }) {
                            webView?.loadUrl(signIn.retryUrl)
                        }
                    }
                    Hint("Tap this if nothing happens after signing in.", Modifier.weight(1f))
                }
            }
            "loading" -> Column(
                Modifier
                    .fillMaxWidth()
                    .weight(1f),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                CircularProgressIndicator(color = BQ.B)
                Spacer(Modifier.height(12.dp))
                Hint(progress)
            }
            "error" -> Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(error, color = BQ.CoolFg, fontSize = 15.sp)
                PixelButton("TRY AGAIN", kind = BtnKind.B) {
                    gotResult = false
                    stuck = ""
                    phase = "signin"
                }
            }
            "review" -> ImportReview(vm, store, items, Modifier.weight(1f), onDone = onDismiss)
        }
    }
}

/** Connects your PlayStation account, so trophies are read straight from it. */
@Composable
fun PsnConnectDialog(vm: BacklogViewModel, onDismiss: () -> Unit) {
    val signIn = remember { StoreSignIn(GameStore.PLAYSTATION) }
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf("") }
    FullScreenSheet(onDismiss) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SectionTitle("CONNECT PLAYSTATION", Modifier.weight(1f))
            PixelButton("CLOSE", onClick = onDismiss)
        }
        if (busy) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            CircularProgressIndicator(color = BQ.B)
            Hint("Connecting…")
        }
        BrowserSignIn(signIn, problem, Modifier.weight(1f), connect = true) { text ->
            val code = signIn.resultFromCopied(text)
            if (code == null) problem = NO_PSN_CODE
            else if (!busy) {
                busy = true
                problem = ""
                scope.launch {
                    val wrong = vm.connectPsn(code)
                    busy = false
                    if (wrong == null) onDismiss() else problem = wrong
                }
            }
        }
    }
}

private const val NO_PSN_CODE = "There's no code in that. It's 64 letters and numbers, after \"npsso\". " +
    "If the page showed an error instead, sign in at step 1 and open it again."

/** Sign in with your own browser, then bring back the address or code it ends on. */
@Composable
private fun BrowserSignIn(signIn: StoreSignIn, problem: String, modifier: Modifier, connect: Boolean = false, onLink: (String) -> Unit) {
    val ctx = LocalContext.current
    var typed by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    val name = signIn.store.label
    val psn = signIn.store == GameStore.PLAYSTATION
    Column(modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Hint("$name's sign-in page doesn't work inside apps, so this uses your browser. Your password only goes to $name; the app just reads your ${if (connect) "trophies" else "list of games"}.")
        @Composable
        fun step(text: String) = Text(text, color = BQ.Ink, fontWeight = FontWeight.Bold, fontSize = 16.sp)
        fun open(url: String) {
            note = try {
                ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                ""
            } catch (e: Exception) {
                "Couldn't open a browser."
            }
        }
        step("1. Sign in")
        if (psn) {
            Hint("Tap Sign In at the top of PlayStation's page. Skip this if you're already signed in there.")
            PixelButton("OPEN PLAYSTATION", Modifier.fillMaxWidth(), kind = BtnKind.A) { open(signIn.startUrl) }
            step("2. Copy your code")
            Hint("This opens a page with one line of text. Hold your finger on the long code after \"npsso\" and copy it. Copying the whole line is fine too.")
            PixelButton("OPEN CODE PAGE", Modifier.fillMaxWidth(), kind = BtnKind.A) { open(StoreSignIn.PSN_SSO) }
        } else {
            PixelButton("OPEN $name SIGN-IN", Modifier.fillMaxWidth(), kind = BtnKind.A) { open(signIn.startUrl) }
            step("2. Copy the address")
            Hint("You'll end up on an empty page. That's meant to happen. Tap the address bar at the top and copy the whole address.")
        }
        step("3. Come back here")
        PixelButton(if (connect) "PASTE AND CONNECT" else "PASTE AND IMPORT", Modifier.fillMaxWidth(), kind = BtnKind.B) {
            val clip = ctx.getSystemService(ClipboardManager::class.java)
            val text = clip?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(ctx)?.toString().orEmpty()
            if (text.isBlank()) note = "Nothing's been copied yet."
            else {
                note = ""
                // What you copied signs you in, so it isn't left on the clipboard.
                if (signIn.resultFromCopied(text) != null && Build.VERSION.SDK_INT >= 28) clip?.clearPrimaryClip()
                onLink(text)
            }
        }
        listOf(note, problem).firstOrNull { it.isNotBlank() }?.let { Text(it, color = BQ.CoolFg, fontSize = 13.sp) }
        OutlinedTextField(
            value = typed, onValueChange = { typed = it }, label = { Text("Or paste it here") }, singleLine = true,
            colors = bqFieldColors(), modifier = Modifier.fillMaxWidth(),
        )
        if (typed.isNotBlank()) PixelButton(if (connect) "CONNECT" else "IMPORT", Modifier.fillMaxWidth(), kind = BtnKind.B) { note = ""; onLink(typed) }
        Hint(
            if (connect) "Keep that code to yourself: it's as good as your password for about two months. The app uses it once, then keeps its own sign-in, locked, on this phone. You can disconnect whenever you like."
            else if (psn) "Keep that code to yourself: it's as good as your password for about two months. The app uses it once and doesn't save it."
            else "Be quick between steps 2 and 3: the address only works once and runs out after a short while.",
        )
    }
}

/**
 * Steam only: gets the token in the background with the window's sign-in cookies, then calls
 * [onResult]; if that doesn't work (or it isn't Steam), calls [otherwise] instead.
 */
private fun steamFromCookies(signIn: StoreSignIn, onResult: (String) -> Unit, otherwise: () -> Unit) {
    if (signIn.store != GameStore.STEAM) return otherwise()
    val cookies = try {
        listOf("https://store.steampowered.com", "https://steamcommunity.com")
            .mapNotNull { CookieManager.getInstance().getCookie(it) }
            .firstOrNull { it.contains("steamLoginSecure=") }
    } catch (e: Exception) {
        null
    }
    if (cookies == null) return otherwise()
    val main = android.os.Handler(android.os.Looper.getMainLooper())
    Thread {
        val token = signIn.steamTokenFromCookies(cookies)
        main.post { if (token != null) onResult(token) else otherwise() }
    }.start()
}

/** The browser window used to sign in. Watches pages for the code/token that means you're in. */
@SuppressLint("SetJavaScriptEnabled")
private fun signInWebView(
    ctx: android.content.Context,
    signIn: StoreSignIn,
    onResult: (String) -> Unit,
    onStuck: (String) -> Unit,
): WebView {
    val web = WebView(ctx)
    var sentToLogin = false
    var sawSignInPage = false
    var fetchedAfterSignIn = false

    fun readPage(view: WebView, url: String) {
        view.evaluateJavascript(signIn.pageScript) { raw ->
            val text = try {
                if (raw == null || raw == "null") "" else JSONArray("[$raw]").optString(0)
            } catch (e: Exception) {
                ""
            }
            val result = signIn.resultFromText(text)
            val login = signIn.loginUrl
            when {
                result != null -> onResult(result)
                // The token page says you're not signed in yet: go to the sign-in page.
                login != null && !sentToLogin -> {
                    sentToLogin = true
                    view.loadUrl(login)
                }
                else -> onStuck(
                    "Couldn't get your ${signIn.store.label} sign-in. If you've signed in, tap I've signed in. " +
                        "If this keeps happening, tell Claude what the page shows.",
                )
            }
        }
    }

    web.settings.javaScriptEnabled = true
    web.settings.domStorageEnabled = true
    signIn.userAgent?.let { web.settings.userAgentString = it }
    web.settings.loadWithOverviewMode = true
    web.settings.useWideViewPort = true
    web.settings.builtInZoomControls = true
    web.settings.displayZoomControls = false
    CookieManager.getInstance().setAcceptCookie(true)
    CookieManager.getInstance().setAcceptThirdPartyCookies(web, true)

    web.webViewClient = object : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val url = request.url.toString()
            signIn.resultFromUrl(url)?.let {
                onResult(it)
                return true
            }
            // Don't try to open app links (e.g. PlayStation's own app scheme).
            return !url.startsWith("http")
        }

        override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
            val u = url ?: return
            signIn.resultFromUrl(u)?.let {
                view.stopLoading()
                onResult(it)
            }
        }

        override fun onPageFinished(view: WebView, url: String?) {
            val u = url ?: return
            signIn.resultFromUrl(u)?.let {
                onResult(it)
                return
            }
            if (signIn.isSignInPage(u)) {
                sawSignInPage = true
                fetchedAfterSignIn = false
            }
            // Back on the store's site after signing in: fetch the token page.
            if (sawSignInPage && !fetchedAfterSignIn && signIn.isBackOnSite(u)) {
                fetchedAfterSignIn = true
                steamFromCookies(signIn, onResult) { view.loadUrl(signIn.retryUrl) }
                return
            }
            if (signIn.wantsPageText(u)) {
                // Steam can show a normal page here instead of the token: use the cookies then.
                steamFromCookies(signIn, onResult) { readPage(view, u) }
            }
        }
    }
    web.loadUrl(signIn.startUrl)
    return web
}

private fun defaultDevice(s: AppState, store: GameStore): String {
    fun find(vararg words: String) = s.devices.firstOrNull { d -> words.any { d.name.contains(it, ignoreCase = true) } }?.id
    return when (store) {
        GameStore.PLAYSTATION -> find("ps5", "ps4", "playstation", "ps")
        GameStore.XBOX -> find("xbox")
        else -> find("pc", "steam deck", "laptop")
    } ?: s.devices.firstOrNull { !it.exempt }?.id ?: s.devices.first().id
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ImportReview(
    vm: BacklogViewModel,
    store: GameStore,
    found: List<ImportItem>,
    modifier: Modifier,
    onDone: () -> Unit,
) {
    val s = vm.state
    val have = remember {
        (s.games.map { normTitle(it.title) } + vm.ref.history.map { normTitle(it.title) }).toSet()
    }
    val all = remember(found) { found.distinctBy { normTitle(it.title) }.sortedBy { it.title.lowercase() } }
    val fresh = remember(all) { all.filter { normTitle(it.title) !in have } }
    val alreadyCount = all.size - fresh.size
    val picked = remember(fresh) { mutableStateMapOf<String, Boolean>().apply { fresh.forEach { put(it.title, it.suggested) } } }
    var device by remember { mutableStateOf(defaultDevice(s, store)) }
    var search by remember { mutableStateOf("") }
    val shown = fresh.filter { search.isBlank() || it.title.contains(search.trim(), ignoreCase = true) }
    val count = fresh.count { picked[it.title] == true }

    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Hint(
            "${all.size} games found. " +
                (if (alreadyCount > 0) "$alreadyCount are already in your games or history, so they're left out. " else "") +
                "Untick anything you don't want in your backlog.",
        )
        Text("Play these on", color = BQ.Muted, fontSize = 12.sp)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            s.devices.forEach { d -> TabChip(d.name, device == d.id) { device = d.id } }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            PixelButton("ALL") { fresh.forEach { picked[it.title] = true } }
            PixelButton("NONE") { fresh.forEach { picked[it.title] = false } }
            if (fresh.any { it.hours > 0 }) {
                PixelButton("UNPLAYED ONLY") { fresh.forEach { picked[it.title] = it.hours < 0.5 } }
            }
        }
        OutlinedTextField(
            value = search, onValueChange = { search = it },
            placeholder = { Text("Search") }, singleLine = true, colors = bqFieldColors(),
            modifier = Modifier.fillMaxWidth(),
        )
        LazyColumn(Modifier.weight(1f)) {
            items(shown, key = { it.title }) { item ->
                val on = picked[item.title] == true
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable { picked[item.title] = !on }
                        .padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(
                        checked = on, onCheckedChange = { picked[item.title] = it },
                        colors = CheckboxDefaults.colors(checkedColor = BQ.B, uncheckedColor = BQ.Muted, checkmarkColor = BQ.Shell),
                    )
                    Column(Modifier.weight(1f)) {
                        Text(item.title, color = BQ.Ink, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                        val meta = listOf(
                            item.platform,
                            if (item.hours >= 0.1) "${fmtNum(Math.round(item.hours * 10) / 10.0)}h played" else "",
                            item.note,
                        ).filter { it.isNotBlank() }.joinToString(" · ")
                        if (meta.isNotEmpty()) Text(meta, color = BQ.Muted, fontSize = 12.sp)
                    }
                }
            }
        }
        PixelButton(
            if (count == 0) "NOTHING SELECTED" else "ADD $count TO BACKLOG",
            kind = BtnKind.A,
            enabled = count > 0,
            modifier = Modifier.fillMaxWidth(),
        ) {
            val devName = deviceName(s, device)
            var order = System.currentTimeMillis()
            val added = fresh.filter { picked[it.title] == true }.map { item ->
                Game(
                    id = newId(),
                    title = item.title.take(120),
                    device = device,
                    status = "backlog",
                    platform = if (item.platform.equals(devName, ignoreCase = true)) "" else item.platform,
                    source = item.store,
                    addedAt = today(),
                    order = order++,
                )
            }
            vm.update { st ->
                val existing = st.games.map { normTitle(it.title) }.toSet()
                st.copy(games = st.games + added.filter { normTitle(it.title) !in existing })
            }
            vm.showToast("ADDED ${added.size} GAMES\nfrom ${store.label}")
            onDone()
        }
    }
}
