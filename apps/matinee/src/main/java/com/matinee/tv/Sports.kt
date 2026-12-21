package com.matinee.tv

import android.graphics.Color
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/** One team in a game, as ESPN's public scoreboard describes it. */
data class Side(val id: String, val abbr: String, val name: String, val full: String, val color: Int,
                val record: String, val score: String, val rank: Int?, val league: String) {
    /** Full-colour logo made for dark backgrounds, resized by ESPN's image combiner. */
    fun logo(size: Int): String {
        val path = when (league) {
            "NBA" -> "nba/500-dark/${abbr.lowercase()}"
            "NFL" -> "nfl/500-dark/${abbr.lowercase()}"
            else -> "ncaa/500-dark/$id"
        }
        return "https://a.espncdn.com/combiner/i?img=/i/teamlogos/$path.png&w=$size&h=$size"
    }
    val label get() = (rank?.let { "#$it " } ?: "") + name
}

data class Match(val id: String, val league: String, val start: Instant, val state: String, val detail: String,
                 val away: Side, val home: Side, val networks: List<String>, val national: Boolean,
                 val note: String, val regional: Boolean = false) {
    val live get() = state == "in"
    val done get() = state == "post"
    /** The household app that carries this game, or null. */
    val service: String? get() = Sports.serviceFor(networks)
    fun involves(t: MyTeam) = league == t.league && (away.abbr == t.abbr || home.abbr == t.abbr)
}

data class MyTeam(val league: String, val abbr: String, val label: String, val feed: String)

object Sports {
    val teams = listOf(
        MyTeam("NCAAM", "ILL", "Illinois", "basketball/mens-college-basketball/teams/356"),
        MyTeam("NBA", "NY", "Knicks", "basketball/nba/teams/ny"),
        MyTeam("NBA", "CHI", "Bulls", "basketball/nba/teams/chi"),
        MyTeam("NFL", "CHI", "Bears", "football/nfl/teams/chi"),
    )

    /** Teams followed by each profile: Together, then the two people (same split as before). */
    fun teamsFor(profile: Int) = when (profile) {
        1 -> teams.filter { it.label in setOf("Illinois", "Knicks") }
        2 -> teams.filter { it.label in setOf("Illinois", "Bulls", "Bears") }
        else -> teams
    }

    private val zone: ZoneId = ZoneId.systemDefault()

    // Channels in YouTube TV's base plan (national feeds as ESPN names them).
    private val youtubeTv = setOf(
        "ABC", "ESPN", "ESPN2", "ESPNU", "ESPNEWS", "SEC NETWORK", "SECN", "ACC NETWORK", "ACCN", "BTN",
        "BIG TEN NETWORK", "CBS", "CBSSN", "CBS SPORTS NETWORK", "FOX", "FS1", "FS2", "NBC", "USA NET", "USA",
        "TNT", "TBS", "TRUTV", "NFL NET", "NFL NETWORK", "NBA TV", "GOLF", "CW", "THE CW")

    fun serviceFor(networks: List<String>): String? {
        val up = networks.map { it.uppercase().trim() }
        return when {
            up.any { it.contains("PRIME VIDEO") } -> "Prime Video"
            up.any { it == "NETFLIX" } -> "Netflix"
            up.any { it in youtubeTv } -> "YouTube TV"
            up.any { it == "HBO MAX" || it == "MAX" } -> "HBO Max"
            up.any { it == "YOUTUBE" } -> "YouTube"
            else -> null
        }
    }

    // ---- network ------------------------------------------------------------------------------------
    private val cache = ConcurrentHashMap<String, Pair<Long, String>>()

    private fun get(path: String, ttlMs: Long): String {
        cache[path]?.let { if (System.currentTimeMillis() - it.first < ttlMs) return it.second }
        val conn = URL("https://site.api.espn.com/apis/site/v2/sports/$path").openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 5000; conn.readTimeout = 8000
            conn.setRequestProperty("Accept", "application/json")
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            cache[path] = System.currentTimeMillis() to body
            return body
        } finally { conn.disconnect() }
    }

    private const val LIVE_TTL = 60_000L
    private const val LATER_TTL = 30 * 60_000L
    private val ymd = DateTimeFormatter.ofPattern("yyyyMMdd")

    class Result(val matches: List<Match>, val failed: Int, val total: Int)

    /**
     * Everything the Sports page shows: NBA for the next week, the NFL's current and next week, ranked college
     * basketball today/tomorrow, and each household team's schedule. Today's pages refresh every minute,
     * later days every 30 minutes.
     */
    fun load(): Result {
        val today = LocalDate.now(zone)
        val requests = mutableListOf<Pair<String, String>>() // path to league
        for (d in 0..6) requests += "basketball/nba/scoreboard?dates=${ymd.format(today.plusDays(d.toLong()))}" to "NBA"
        for (d in 0..1) requests += "basketball/mens-college-basketball/scoreboard?groups=50&limit=200&dates=${ymd.format(today.plusDays(d.toLong()))}" to "NCAAM"
        requests += "football/nfl/scoreboard" to "NFL"
        for (t in teams) requests += "${t.feed}/schedule" to t.league

        val found = LinkedHashMap<String, Match>()
        var failed = 0
        var nflNext: String? = null
        for ((path, league) in requests) {
            val ttl = if (path.contains(ymd.format(today)) || path.endsWith("nfl/scoreboard")) LIVE_TTL else LATER_TTL
            val json = runCatching { JSONObject(get(path, ttl)) }.getOrNull()
            if (json == null) { failed++; continue }
            if (path.endsWith("nfl/scoreboard")) {
                val week = json.optJSONObject("week")?.optInt("number") ?: 0
                val type = json.optJSONObject("season")?.optInt("type") ?: 2
                if (week > 0) nflNext = "football/nfl/scoreboard?seasontype=$type&week=${week + 1}"
            }
            val fromSchedule = path.endsWith("/schedule")
            collect(json, league, found, keepExisting = fromSchedule)
        }
        nflNext?.let { p ->
            runCatching { JSONObject(get(p, LATER_TTL)) }.getOrNull()?.let { collect(it, "NFL", found, false) } ?: failed++
        }
        // Sunday-afternoon CBS/Fox games that overlap are regional: only one per network airs locally.
        val all = found.values.toList()
        val clash = all.filter { it.league == "NFL" }.groupBy { it.start to it.networks.firstOrNull() }.filterValues { it.size > 1 }
            .values.flatten().map { it.id }.toSet()
        val matches = all.map { if (it.id in clash) it.copy(regional = true) else it }.sortedBy { it.start }
        return Result(matches, failed, requests.size + 1)
    }

    private fun collect(json: JSONObject, league: String, into: MutableMap<String, Match>, keepExisting: Boolean) {
        val events = json.optJSONArray("events") ?: return
        val cutoff = Instant.now().minus(14, ChronoUnit.HOURS)
        val horizon = Instant.now().plus(30, ChronoUnit.DAYS)
        for (i in 0 until events.length()) {
            val m = runCatching { parse(events.getJSONObject(i), league) }.getOrNull() ?: continue
            if (m.start < cutoff || m.start > horizon) continue
            if (keepExisting && into.containsKey(m.id)) continue
            into[m.id] = m
        }
    }

    private fun parse(e: JSONObject, league: String): Match? {
        val c = e.getJSONArray("competitions").getJSONObject(0)
        val comps = c.getJSONArray("competitors")
        if (comps.length() != 2) return null
        fun side(o: JSONObject): Side {
            val t = o.getJSONObject("team")
            val score = when (val s = o.opt("score")) { is JSONObject -> s.optString("displayValue"); is String -> s; else -> "" }
            val record = o.optJSONArray("records")?.optJSONObject(0)?.optString("summary")
                ?: o.optJSONArray("record")?.optJSONObject(0)?.optString("displayValue") ?: ""
            val rank = o.optJSONObject("curatedRank")?.optInt("current", 99)?.takeIf { it in 1..25 }
            val color = runCatching { Color.parseColor("#" + t.getString("color")) }.getOrDefault(Color.rgb(58, 58, 64))
            return Side(t.optString("id"), t.optString("abbreviation"), t.optString("shortDisplayName", t.optString("name")),
                t.optString("displayName"), color, record, score, rank, league)
        }
        val a = comps.getJSONObject(0); val b = comps.getJSONObject(1)
        val homeJson = if (a.optString("homeAway") == "home") a else b
        val awayJson = if (homeJson === a) b else a
        val type = (c.optJSONObject("status") ?: e.optJSONObject("status"))?.optJSONObject("type")
        val state = type?.optString("state").orEmpty().ifEmpty { "pre" }
        val detail = type?.optString("shortDetail").orEmpty()

        val national = mutableListOf<String>(); val local = mutableListOf<String>()
        fun add(name: String?, isNational: Boolean) {
            val n = name?.trim().orEmpty()
            if (n.isEmpty() || n.contains("League Pass", true)) return
            if (isNational) { if (n !in national) national += n } else if (n !in local) local += n
        }
        c.optJSONArray("geoBroadcasts")?.let { arr ->
            for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { g ->
                add(g.optJSONObject("media")?.optString("shortName"), g.optJSONObject("market")?.optString("type") == "National")
            }
        }
        c.optJSONArray("broadcasts")?.let { arr ->
            for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { br ->
                val nat = br.opt("market").let { m -> (m is String && m.equals("national", true)) || (m is JSONObject && m.optString("type") == "National") }
                br.optJSONObject("media")?.optString("shortName")?.let { add(it, nat) }
                br.optJSONArray("names")?.let { ns -> for (j in 0 until ns.length()) add(ns.optString(j), nat) }
            }
        }
        val start = OffsetDateTime.parse(e.getString("date").let { if (it.length == 17) it.replace("Z", ":00Z") else it }).toInstant()
        val note = c.optJSONArray("notes")?.optJSONObject(0)?.optString("headline").orEmpty()
        return Match(e.getString("id"), league, start, state, detail, side(awayJson), side(homeJson),
            national.ifEmpty { local }, national.isNotEmpty(), note)
    }

    // ---- labels -------------------------------------------------------------------------------------
    private val clock = DateTimeFormatter.ofPattern("h:mm a", Locale.US)
    private val weekday = DateTimeFormatter.ofPattern("EEEE", Locale.US)
    private val date = DateTimeFormatter.ofPattern("EEE, MMM d", Locale.US)

    /** "Tonight", "Tomorrow", "Christmas Day", "Saturday" or "Sun, Jan 4". */
    fun day(m: Match): String {
        val local = m.start.atZone(zone)
        val days = ChronoUnit.DAYS.between(LocalDate.now(zone), local.toLocalDate())
        return when {
            local.monthValue == 12 && local.dayOfMonth == 25 -> "Christmas Day"
            local.monthValue == 1 && local.dayOfMonth == 1 -> "New Year’s Day"
            days == 0L -> if (local.hour >= 17) "Tonight" else "Today"
            days == 1L -> "Tomorrow"
            days in 2..6 -> weekday.format(local)
            else -> date.format(local)
        }
    }

    fun time(m: Match): String = clock.format(m.start.atZone(zone))
}
