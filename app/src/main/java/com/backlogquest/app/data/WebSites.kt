package com.backlogquest.app.data

import org.json.JSONArray
import org.json.JSONObject

/** A website you've added games from, and how far you got, so you can come back to it. */
data class WebSite(
    val address: String,
    val source: String,
    val platform: String,
    /** The last page read, and the highest page known; 0 when the list isn't split into pages. */
    val page: Int = 0,
    val pages: Int = 0,
    /** Whether [page] was the end of the list. */
    val ended: Boolean = false,
    val at: String = "",
    /** Addresses you unticked, so they stay unticked. */
    val skipped: Set<String> = emptySet(),
) {
    val key: String get() = keyOf(address)

    /** Where to pick up: one page back, as games move between pages when a site adds or removes some. */
    val from: Int get() = maxOf(1, page)

    fun about(): String = when {
        page <= 0 -> "All on one page"
        ended -> "Read to the end (page $page)"
        pages > page -> "Read to page $page of $pages"
        else -> "Read to page $page"
    }

    fun toJson(): JSONObject = JSONObject().put("address", address).put("source", source).put("platform", platform)
        .put("page", page).put("pages", pages).put("ended", ended).put("at", at).put("skipped", JSONArray(skipped.toList()))

    companion object {
        private const val MAX_SKIPPED = 2000

        fun keyOf(address: String): String = WebImport.gameId(address.trim().substringBefore('#'))

        fun from(a: JSONArray?): List<WebSite> = a?.let { (0 until it.length()).mapNotNull { i -> it.optJSONObject(i) } }.orEmpty()
            .filter { it.optString("address").isNotBlank() }.map { o ->
                val s = o.optJSONArray("skipped")
                WebSite(
                    o.optString("address"), o.optString("source"), o.optString("platform"), o.optInt("page"), o.optInt("pages"),
                    o.optBoolean("ended"), o.optString("at"), s?.let { (0 until it.length()).map { i -> it.optString(i) }.toSet() }.orEmpty(),
                )
            }

        /** [sites] with [site] first. A site read again never goes back to an earlier page. */
        fun remember(sites: List<WebSite>, site: WebSite): List<WebSite> {
            val old = sites.firstOrNull { it.key == site.key }
            val now = if (old == null) site else site.copy(
                page = maxOf(old.page, site.page), pages = maxOf(old.pages, site.pages),
                ended = if (site.page >= old.page) site.ended || (old.ended && site.page == old.page) else old.ended,
                skipped = (old.skipped + site.skipped).toList().takeLast(MAX_SKIPPED).toSet(),
            )
            return listOf(now) + sites.filter { it.key != site.key }
        }
    }
}
