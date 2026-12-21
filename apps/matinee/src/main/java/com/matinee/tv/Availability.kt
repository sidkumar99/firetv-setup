package com.matinee.tv

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Keeps "where can we watch it" current without rebuilding the app. Every few days, asks JustWatch's public
 * GraphQL API for the offers of each catalog film by its JustWatch ID (40 films per request; no account, and
 * nothing but public title IDs is sent) and stores the result in filesDir/availability.json, which
 * [apply] lays over the bundled catalog.
 */
object Availability {
    private const val MAX_AGE_MS = 3L * 24 * 3600 * 1000
    private const val BATCH = 40
    private val RANK = mapOf("flatrate" to 0, "free" to 1, "ads" to 1, "rent" to 2, "buy" to 3)

    /** JustWatch package technicalName → household service (prefixes catch the "with ads" and kids variants). */
    fun serviceFor(tech: String): String? = when {
        tech.startsWith("netflix") -> "Netflix"
        tech == "max" || tech.startsWith("hbomax") -> "HBO Max"
        tech.startsWith("amazonprime") || tech == "amazon" -> "Prime Video"
        tech == "youtubetv" -> "YouTube TV"
        tech == "youtubefree" || tech == "youtube" -> "YouTube"
        else -> null
    }

    private fun file(ctx: Context) = File(ctx.filesDir, "availability.json")

    fun isStale(ctx: Context) = System.currentTimeMillis() - file(ctx).lastModified() > MAX_AGE_MS

    /** Replaces each film's offers with the stored refresh, when there is one for it. */
    fun apply(ctx: Context, films: List<Film>): List<Film> {
        val stored = runCatching { JSONObject(file(ctx).readText()) }.getOrNull() ?: return films
        return films.map { f ->
            val o = f.jw?.let { stored.optJSONObject(it) } ?: return@map f
            val offers = o.optJSONArray("offers")?.let { a -> (0 until a.length()).map { a.getJSONObject(it) }.map {
                Offer(it.getString("service"), it.getString("type"), it.optString("price").takeIf { p -> p.isNotBlank() && p != "null" },
                    it.optString("deeplink").takeIf { d -> d.isNotBlank() && d != "null" }, it.optString("url").takeIf { u -> u.isNotBlank() && u != "null" })
            } }.orEmpty()
            val elsewhere = o.optJSONArray("elsewhere")?.let { a -> (0 until a.length()).map { a.getString(it) } }.orEmpty()
            f.copy(offers = offers, elsewhere = elsewhere)
        }
    }

    /** Fetches fresh offers for [films]; returns true when the stored file was updated. Call off the main thread. */
    fun refresh(ctx: Context, films: List<Film>): Boolean {
        val ids = films.mapNotNull { it.jw }.distinct()
        if (ids.isEmpty()) return false
        val out = JSONObject()
        for (chunk in ids.chunked(BATCH)) {
            val query = buildString {
                append("query{")
                chunk.forEachIndexed { i, id ->
                    append("f$i: node(id:\"$id\"){ ... on Movie { offers(country:US,platform:WEB){ monetizationType ")
                    append("retailPrice(language:en) standardWebURL deeplinkURL(platform:ANDROID_TV) package{technicalName clearName} } } } ")
                }
                append("}")
            }
            val data = post(JSONObject().put("query", query).toString())?.optJSONObject("data") ?: return false
            chunk.forEachIndexed { i, id -> data.optJSONObject("f$i")?.optJSONArray("offers")?.let { out.put(id, condense(it)) } }
            Thread.sleep(800)
        }
        if (out.length() < ids.size / 2) return false // mostly failed: keep what we had
        val f = file(ctx)
        File(f.path + ".part").apply { writeText(out.toString()) }.renameTo(f)
        return true
    }

    /** Best offer per household service (included > free > rent > buy) plus other subscriptions that carry it. */
    private fun condense(offers: JSONArray): JSONObject {
        val best = LinkedHashMap<String, JSONObject>()
        val elsewhere = sortedSetOf<String>()
        for (i in 0 until offers.length()) {
            val o = offers.getJSONObject(i)
            val pkg = o.optJSONObject("package") ?: continue
            val type = o.optString("monetizationType").lowercase()
            val service = serviceFor(pkg.optString("technicalName"))
            if (service == null) { if (type == "flatrate") elsewhere += pkg.optString("clearName"); continue }
            val rank = RANK[type] ?: 9
            val prev = best[service]
            if (prev == null || rank < (RANK[prev.getString("type")] ?: 9)) {
                best[service] = JSONObject().put("service", service).put("type", type)
                    .put("price", o.opt("retailPrice") ?: JSONObject.NULL)
                    .put("deeplink", o.opt("deeplinkURL") ?: JSONObject.NULL).put("url", o.opt("standardWebURL") ?: JSONObject.NULL)
            }
        }
        val sorted = best.values.sortedBy { RANK[it.getString("type")] ?: 9 }
        return JSONObject().put("offers", JSONArray(sorted)).put("elsewhere", JSONArray(elsewhere.take(6)))
    }

    private fun post(body: String): JSONObject? = runCatching {
        val conn = URL("https://apis.justwatch.com/graphql").openConnection() as HttpURLConnection
        try {
            conn.requestMethod = "POST"; conn.doOutput = true
            conn.connectTimeout = 8000; conn.readTimeout = 15000
            conn.setRequestProperty("Content-Type", "application/json")
            conn.outputStream.use { it.write(body.toByteArray()) }
            if (conn.responseCode != 200) return@runCatching null
            JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
        } finally { conn.disconnect() }
    }.getOrNull()
}
