package com.backlogquest.app.discover

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

data class CatalogueState(val games: List<Game> = emptyList(), val loading: Boolean = false, val error: String? = null, val offline: Boolean = false, val nextPage: Int? = null, val total: Int? = null, val loadingMore: Boolean = false)
class ShelfViewModel(application: Application) : AndroidViewModel(application) {
    val graph = AppGraph(application)
    private val preferences = application.getSharedPreferences("discover", 0)
    private val _public = MutableStateFlow(preferences.getBoolean("public", true))
    val publicDownloads = _public.asStateFlow()
    private val _disabled = MutableStateFlow(preferences.getStringSet("disabled", emptySet())!!.toSet())
    val disabled = _disabled.asStateFlow()
    private val _wishlist = MutableStateFlow(preferences.getBoolean("wishlist", true))
    /** Whether games from the sources go on the wishlist by themselves. */
    val wishlist = _wishlist.asStateFlow()
    private var wishlistJob: Job? = null
    private val _status = MutableStateFlow<Map<String,String>>(emptyMap())
    val status = _status.asStateFlow()
    private val _catalogue = MutableStateFlow(CatalogueState())
    val catalogue = _catalogue.asStateFlow()
    val favorites = graph.repository.favorites.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val recent = graph.repository.recent.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val downloads = graph.db.shelf().downloads().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val messages = MutableSharedFlow<String>(extraBufferCapacity = 5)
    private var loadJob: Job? = null
    private var active: String? = null
    init { viewModelScope.launch { while(isActive) { safely { graph.downloads.refresh() }; delay(1500) } } }
    fun setPublic(value: Boolean) { preferences.edit().putBoolean("public", value).apply(); _public.value = value }
    fun enable(id: String, value: Boolean) { _disabled.value = if(value) _disabled.value - id else _disabled.value + id; preferences.edit().putStringSet("disabled", _disabled.value).apply() }
    fun setWishlist(value: Boolean) { preferences.edit().putBoolean("wishlist", value).apply(); _wishlist.value = value }
    /**
     * Keeps the wishlist up to date with the sources that are on, for as long as the app is open. Sources not read
     * yet, or not for a week, are fetched one at a time. Sources that come in pages only have their first page
     * fetched; the rest are added as you load them in Discover. [add] takes games by source name and says how many were new.
     */
    fun keepWishlist(add: suspend (List<Pair<String, List<Game>>>) -> Int, added: (Int) -> Unit) {
        if(wishlistJob != null) return
        wishlistJob = viewModelScope.launch {
            combine(wishlist, disabled) { on, off -> on to off }.collectLatest { (on, off) ->
                if(!on) return@collectLatest
                delay(2000) // Lets the app open first, and settles a few switches in a row.
                val dao = graph.db.shelf()
                val sources = graph.registry.providers.filter { it.id !in off }
                val done = HashMap<String, ProviderSaved>()
                suspend fun addSaved(saved: List<ProviderSaved>): Int {
                    val now = saved.associateBy { it.provider }
                    val changed = sources.filter { p -> now[p.id] != null && now[p.id] != done[p.id] }
                    if(changed.isEmpty()) return 0
                    val found = withContext(Dispatchers.Default) {
                        changed.map { p -> p.name.substringBefore(" · ").trim() to dao.catalogue(p.id).map(graph.repository::decode) }
                    }
                    val count = add(found)
                    changed.forEach { done[it.id] = now.getValue(it.id) }
                    return count
                }
                try {
                    var total = addSaved(dao.saved().first())
                    for(p in sources) {
                        val snapshot = dao.snapshot(p.id)
                        if(!wishlistDue(snapshot, p is PagedGameProvider, System.currentTimeMillis())) continue
                        try { graph.repository.catalogue(p.id, refresh = snapshot != null) }
                        catch(e: CancellationException) { throw e }
                        catch(e: Exception) { continue } // Offline or down: tried again next time the app opens.
                        total += addSaved(dao.saved().first())
                    }
                    if(total > 0) added(total)
                    dao.saved().distinctUntilChanged().collect { saved -> addSaved(saved).let { if(it > 0) added(it) } }
                } catch(e: CancellationException) { throw e }
                catch(e: Exception) { messages.emit(e.message ?: "Couldn't add Discover games to your wishlist") }
            }
        }
    }
    fun load(provider: String, refresh: Boolean = false) {
        if(provider == active && !refresh && _catalogue.value.games.isNotEmpty()) return
        loadJob?.cancel(); active = provider
        _catalogue.value = CatalogueState(loading = true)
        loadJob = viewModelScope.launch {
            try {
                val (games, offline) = graph.repository.catalogue(provider, refresh)
                val snapshot = graph.db.shelf().snapshot(provider)
                _catalogue.value = CatalogueState(games, offline = offline, nextPage = snapshot?.nextPage, total = snapshot?.total)
                _status.value += provider to if(offline) "Offline · cached catalogue" else "Catalogue available"
            } catch(e: CancellationException) { throw e }
            catch(e: Exception) { _catalogue.value = CatalogueState(error = e.message ?: "Connection failed"); _status.value += provider to "Connection failed" }
        }
    }
    fun loadMore(provider: String) {
        if(active != provider || _catalogue.value.loading || _catalogue.value.loadingMore || _catalogue.value.nextPage == null) return
        _catalogue.value = _catalogue.value.copy(loadingMore = true)
        loadJob = viewModelScope.launch {
            try {
                val games = graph.repository.loadMore(provider)
                val snapshot = graph.db.shelf().snapshot(provider)
                if(active == provider) _catalogue.value = _catalogue.value.copy(games = games, nextPage = snapshot?.nextPage, total = snapshot?.total, loadingMore = false, offline = false)
            } catch(e: CancellationException) { throw e }
            catch(e: Exception) {
                if(active == provider) _catalogue.value = _catalogue.value.copy(loadingMore = false)
                messages.emit(e.message ?: "Could not load more listings. Saved entries are still available.")
            }
        }
    }
    fun view(game: Game) { viewModelScope.launch { safely { graph.repository.view(game) } } }
    fun favorite(game: Game) { viewModelScope.launch { safely { graph.repository.toggleFavorite(game) } } }
    fun download(game: Game, file: GameFile) { viewModelScope.launch { safely { graph.downloads.enqueue(game.title, file, publicDownloads.value); messages.emit("Download started") } } }
    fun cancel(row: DownloadRecord) { viewModelScope.launch { safely { graph.downloads.cancel(row) } } }
    fun retry(row: DownloadRecord) { viewModelScope.launch { safely { graph.downloads.retry(row) } } }
    fun export(row: DownloadRecord, uri: android.net.Uri) { viewModelScope.launch { safely { graph.downloads.export(row, uri); messages.emit("File saved") } } }
    fun clearCatalogue() { loadJob?.cancel(); active = null; viewModelScope.launch { safely { graph.repository.clearCache(); _catalogue.value = CatalogueState(); messages.emit("Catalogue cache cleared; favorites and recent games retained") } } }
    private suspend fun safely(block: suspend () -> Unit) { try { block() } catch(e: CancellationException) { throw e } catch(e: Exception) { messages.emit(e.message ?: "Operation failed") } }
    override fun onCleared() { graph.db.close(); super.onCleared() }
}

private const val WEEK_MS = 7L * 24 * 60 * 60 * 1000
/** Whether a source should be fetched for the wishlist. Refreshing one that comes in pages would drop the pages you've loaded. */
internal fun wishlistDue(snapshot: CatalogueSnapshot?, paged: Boolean, now: Long): Boolean =
    snapshot == null || (!paged && now - snapshot.fetchedAt > WEEK_MS)
