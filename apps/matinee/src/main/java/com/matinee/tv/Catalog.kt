package com.matinee.tv

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** One way to watch a film on a household service. [type] is flatrate, ads, free, rent or buy. */
data class Offer(val service: String, val type: String, val price: String?, val deeplink: String?, val url: String?) {
    val label: String
        get() = when (type) {
            "flatrate" -> "Play on $service"
            "ads", "free" -> "Watch free on $service"
            "rent" -> "Rent on $service" + (price?.let { " · $it" } ?: "")
            "buy" -> "Buy on $service" + (price?.let { " · $it" } ?: "")
            else -> "Open $service"
        }
}

/**
 * A film from the Letterboxd watchlists. [lists] is a bit set: 1 = first profile, 2 = second, 3 = both.
 * Artwork paths are JustWatch image templates; see [image].
 */
data class Film(
    val title: String, val year: Int, val lists: Int, val runtime: Int, val genres: List<String>,
    val summary: String, val poster: String?, val backdrop: String?, val imdb: Double?,
    val offers: List<Offer>, val elsewhere: List<String>,
    val lbRating: Double? = null, val language: String? = null, val countries: List<String> = emptyList(),
    val directors: List<String> = emptyList(), val jw: String? = null,
) {
    /** Offers that cost nothing extra: included in a household subscription or free with ads. */
    val freeOffers: List<Offer> get() = offers.filter { it.type == "flatrate" || it.type == "ads" || it.type == "free" }
    val included: Offer? get() = offers.firstOrNull { it.type == "flatrate" }
    val free: Offer? get() = offers.firstOrNull { it.type == "ads" || it.type == "free" }
    val streamable: Boolean get() = included != null || free != null

    /** "Included with HBO Max", "Rent on Prime Video · $3.99", or where else it streams. */
    val availability: String
        get() = included?.let { "Included with ${it.service}" }
            ?: free?.let { "Free with ads on ${it.service}" }
            ?: offers.firstOrNull()?.let { "Rent or buy only (${it.service})" }
            ?: elsewhere.firstOrNull()?.let { "Streaming on $it" }
            ?: "Not streaming right now"

    val meta: String
        get() = listOfNotNull(
            year.takeIf { it > 0 }?.toString(),
            runtime.takeIf { it > 0 }?.let { if (it >= 60) "${it / 60}h ${it % 60}m" else "${it}m" },
            genres.take(2).joinToString(" · ").ifEmpty { null },
            lbRating?.let { "★ %.1f".format(it) } ?: imdb?.let { "IMDb " + (if (it % 1.0 == 0.0) it.toInt().toString() else "%.1f".format(it)) },
        ).joinToString("    ·    ")
}

/** JustWatch image URL for a template path such as /poster/123/{profile}/slug.{format}. */
fun image(path: String?, profile: String): String? =
    path?.let { "https://images.justwatch.com" + it.replace("{profile}", profile).replace("{format}", "webp") }

/** Loads catalog.json (built by tools/build_catalog.py); falls back to the bare watchlist snapshot. */
fun loadCatalog(ctx: Context): List<Film> = runCatching {
    val rows = JSONArray(ctx.assets.open("catalog.json").bufferedReader().use { it.readText() })
    (0 until rows.length()).map { parse(rows.getJSONObject(it)) }
}.recoverCatching {
    val rows = JSONArray(ctx.assets.open("lists.json").bufferedReader().use { it.readText() })
    (0 until rows.length()).map { parse(rows.getJSONObject(it)) }
}.getOrDefault(emptyList())

private fun parse(o: JSONObject): Film {
    fun strings(key: String) = o.optJSONArray(key)?.let { a -> (0 until a.length()).map { a.getString(it) } }.orEmpty()
    val offers = o.optJSONArray("offers")?.let { a ->
        (0 until a.length()).map { a.getJSONObject(it) }.map {
            Offer(it.getString("service"), it.getString("type"), it.optString("price").ifBlank { null }?.takeIf { p -> p != "null" },
                it.optString("deeplink").takeIf { d -> d.isNotBlank() && d != "null" },
                it.optString("url").takeIf { u -> u.isNotBlank() && u != "null" })
        }
    }.orEmpty()
    return Film(
        o.getString("title"), o.optInt("year"), o.optInt("lists", 1), o.optInt("runtime"), strings("genres"),
        o.optString("summary"), o.optString("poster").ifBlank { null }, strings("backdrops").firstOrNull(),
        o.optDouble("imdb").takeIf { !it.isNaN() }, offers, strings("elsewhere"),
        o.optDouble("lbRating").takeIf { !it.isNaN() }, o.optString("language").takeIf { it.isNotBlank() && it != "null" },
        strings("countries"), strings("directors"), o.optString("jw").takeIf { it.isNotBlank() && it != "null" },
    )
}

val profiles = listOf("Together", "Profile A", "Profile B")
val accounts = listOf("Household", "First profile", "Second profile")

