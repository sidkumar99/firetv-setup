package com.matinee.tv

import android.app.Activity
import android.app.AlertDialog
import android.content.ComponentName
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextClock
import android.widget.TextView
import android.widget.Toast
import java.time.LocalDate
import kotlin.random.Random

/**
 * Matinée: the household's home screen. Everything is laid out on a 1280×720 virtual stage scaled to the
 * screen. Pages: Home (0), Illinois game day (1), Cinema (2), Sports (3), Listening (4), Apps (5), Film (6).
 */
class MainActivity : Activity() {
    // ---- data -------------------------------------------------------------------------------------------
    private val household by lazy {
        runCatching { assets.open("household.txt").bufferedReader().use { it.readLines() } }.getOrNull()?.takeIf { it.size >= 6 }
    }
    private val names by lazy { household?.take(3) ?: profiles }
    private val handles by lazy { household?.drop(3)?.take(3) ?: accounts }
    private val films by lazy { loadCatalog(this) }
    private val prefs by lazy { getSharedPreferences("household", 0) }

    // ---- state ------------------------------------------------------------------------------------------
    private var page = 0
    private var returnPage = 0
    private var returnFocus: String? = null
    private var who = 0
    private var mode = 0          // Cinema filter: 0 all, 1 both lists, 2 on our services, 3 under 2 hours, 4 search
    private var query = ""
    private var gridPage = 0
    private var hide = false
    private var current: Film? = null
    private var shown: Film? = null

    // ---- sports -----------------------------------------------------------------------------------------

    // ---- views ------------------------------------------------------------------------------------------
    private lateinit var root: FrameLayout
    private lateinit var backdrop: FrameLayout
    private lateinit var stage: FrameLayout
    private val layers = arrayOfNulls<ImageView>(2)
    private var front = 0
    private var backdropKey: String? = null
    private var scale = 1f
    private val handler = Handler(Looper.getMainLooper())
    private var heroViews: Hero? = null
    private var rowsInner: FrameLayout? = null
    private val rowItems = mutableListOf<MutableList<View>>()
    private val rowMemory = mutableMapOf<Int, Int>()
    private var heroButtons = listOf<View>()

    private class Hero(val eyebrow: TextView, val title: TextView, val meta: TextView, val summary: TextView,
                       val availability: TextView, val play: TextView)

    // ---- palette & type ---------------------------------------------------------------------------------
    private val ink = "#0E0D10"
    private val white = "#FFF8EF"
    private val gold = "#E9C893"
    private val grey = "#CFC8C1"
    private val muted = "#8E8781"
    private val regular by lazy { Typeface.createFromAsset(assets, "regular.ttf") }
    private val bold by lazy { Typeface.createFromAsset(assets, "bold.ttf") }
    private val brand by lazy { Typeface.createFromAsset(assets, "brand.ttf") }
    private val serif: Typeface = Typeface.create("serif", Typeface.NORMAL)

    private fun px(v: Int) = (v * scale + .5f).toInt()
    private fun color(s: String) = Color.parseColor(s)

    // =========================================================================================== lifecycle
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        Images.init(this)
        who = prefs.getInt("profile", 0); hide = prefs.getBoolean("hide", false)
        root = FrameLayout(this).apply { setBackgroundColor(color(ink)); clipChildren = true }
        setContentView(root)
        root.post {
            scale = minOf(root.width / 1280f, root.height / 720f)
            backdrop = FrameLayout(this)
            root.addView(backdrop, FrameLayout.LayoutParams(px(1280), px(720), Gravity.CENTER))
            for (i in 0..1) layers[i] = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP; alpha = 0f }
                .also { backdrop.addView(it, FrameLayout.LayoutParams(-1, -1)) }
            stage = FrameLayout(this).apply { clipChildren = false }
            root.addView(stage, FrameLayout.LayoutParams(px(1280), px(720), Gravity.CENTER))
            render()
        }
    }

    /** HomeGuard sends ACTION_MAIN + CATEGORY_HOME here: always land on the Home page. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (::stage.isInitialized && intent.hasCategory(Intent.CATEGORY_HOME)) {
            closeDialogs(); page = 0; current = null; render()
        }
    }

    override fun onResume() {
        super.onResume()
        handler.postDelayed(refresh, 60000)
        if (::stage.isInitialized && page == 4) render()
    }

    override fun onPause() {
        handler.removeCallbacks(refresh)
        listening?.unregisterCallback(nowPlaying); listening = null
        super.onPause()
    }

    @Deprecated("Fire TV Back key")
    override fun onBackPressed() {
        when {
            page == 6 -> { page = returnPage; render(returnFocus) }
            page != 0 -> navigate(0)
            else -> Unit // Matinée is the home screen: Back on Home stays here
        }
    }

    private val refresh = object : Runnable {
        override fun run() {
            if (page == 3) loadGames()
            handler.postDelayed(this, 60000)
        }
    }

    // ============================================================================================ backdrop
    /** Crossfades the full-screen backdrop to [url] (a JustWatch backdrop) or a bundled asset. */
    private fun setBackdrop(url: String?, asset: String? = null, dim: Float = 1f) {
        val key = url ?: asset
        if (key == backdropKey) { layers[front]?.animate()?.alpha(dim)?.setDuration(300)?.start(); return }
        backdropKey = key
        val next = layers[1 - front]!!
        val prev = layers[front]!!
        fun swap() {
            next.animate().alpha(dim).setDuration(450).start()
            prev.animate().alpha(0f).setDuration(450).start()
            front = 1 - front
        }
        when {
            url != null -> Images.load(next, url, 1440, 810, fade = false) { ok -> if (ok && backdropKey == key) swap() }
            asset != null -> {
                next.tag = asset
                runCatching { assets.open("$asset.img").use { BitmapFactory.decodeStream(it) } }.getOrNull()
                    ?.let { next.setImageBitmap(it); swap() } ?: prev.animate().alpha(0f).setDuration(300).start()
            }
            else -> { prev.animate().alpha(0f).setDuration(300).start(); backdropKey = null }
        }
    }

    // ============================================================================================ building
    private fun <T : View> add(v: T, x: Int, y: Int, w: Int, h: Int, parent: ViewGroup = stage): T {
        parent.addView(v, FrameLayout.LayoutParams(px(w), px(h)).apply { leftMargin = px(x); topMargin = px(y) })
        return v
    }

    private fun text(s: String, x: Int, y: Int, w: Int, h: Int, size: Int = 17, ink: String = white,
                     font: Typeface = regular, parent: ViewGroup = stage) =
        add(TextView(this), x, y, w, h, parent).apply {
            text = s; setTextColor(color(ink)); typeface = font; includeFontPadding = false
            setTextSize(TypedValue.COMPLEX_UNIT_PX, size * scale); gravity = Gravity.CENTER_VERTICAL
        }

    /** Width in virtual px of [s] set in the bold face at [size]. */
    private fun textWidth(s: String, size: Int): Int =
        (android.graphics.Paint().apply { typeface = bold; textSize = size.toFloat() }.measureText(s) + .5f).toInt()

    private fun gradient(x: Int, y: Int, w: Int, h: Int, o: GradientDrawable.Orientation, vararg colors: String) =
        add(View(this), x, y, w, h).apply { background = GradientDrawable(o, colors.map { color(it) }.toIntArray()) }

    private fun rounded(fill: String, radius: Int = 10, stroke: String? = null) = GradientDrawable().apply {
        setColor(color(fill)); cornerRadius = px(radius).toFloat()
        if (stroke != null) setStroke(px(2), color(stroke))
    }

    /** Pill button: translucent glass at rest, warm white when focused (tvOS-style). */
    private fun button(s: String, x: Int, y: Int, w: Int, h: Int = 44, size: Int = 16, selected: Boolean = false,
                       parent: ViewGroup = stage, action: () -> Unit): TextView {
        val rest = if (selected) "#4DFFF8EF" else "#29FFFFFF"
        val v = text(s, x, y, w, h, size, if (selected) white else grey, bold, parent)
        v.gravity = Gravity.CENTER; v.maxLines = 1; v.ellipsize = TextUtils.TruncateAt.END
        v.setPadding(px(14), 0, px(14), 0)
        v.background = rounded(rest, h / 2)
        v.isFocusable = true
        v.setOnClickListener { action() }
        v.setOnFocusChangeListener { _, f ->
            v.background = rounded(if (f) white else rest, h / 2)
            v.setTextColor(color(if (f) "#141216" else if (selected) white else grey))
            v.animate().scaleX(if (f) 1.06f else 1f).scaleY(if (f) 1.06f else 1f).setDuration(140).start()
        }
        return v
    }

    /** Poster card: artwork over a typographic fallback, rounded, lifts when focused. */
    private fun poster(f: Film, w: Int, h: Int, tag: String, onFocus: () -> Unit): FrameLayout {
        val card = FrameLayout(this)
        val palette = listOf("#5A3439", "#1E4551", "#52422B", "#343657", "#583628", "#284437", "#48324D")
        card.background = rounded(palette[(f.title.hashCode() and Int.MAX_VALUE) % palette.size], 8)
        card.outlineProvider = ViewOutlineProvider.BACKGROUND; card.clipToOutline = true
        card.addView(TextView(this).apply {
            text = f.title + (if (f.year > 0) "\n\n${f.year}" else ""); gravity = Gravity.CENTER; typeface = serif
            setTextColor(color(white)); setPadding(px(8), px(8), px(8), px(8))
            setAutoSizeTextTypeUniformWithConfiguration(px(10), px(20), 1, TypedValue.COMPLEX_UNIT_PX)
        }, FrameLayout.LayoutParams(-1, -1))
        val art = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        card.addView(art, FrameLayout.LayoutParams(-1, -1))
        Images.load(art, image(f.poster, "s332"), px(w), px(h))
        card.foreground = rounded("#00000000", 8)
        card.tag = tag; card.contentDescription = f.title; card.isFocusable = true
        card.setOnClickListener { openFilm(f, tag) }
        card.setOnFocusChangeListener { _, focused ->
            card.foreground = rounded("#00000000", 8, if (focused) white else null)
            card.animate().scaleX(if (focused) 1.1f else 1f).scaleY(if (focused) 1.1f else 1f)
                .translationZ(if (focused) px(16).toFloat() else 0f).setDuration(160).start()
            if (focused) onFocus()
        }
        return card
    }

    /** Makes [key] a dead end on [v], so focus doesn't jump diagonally off the end of a bar. */
    private fun stopAt(v: View, key: Int) {
        v.setOnKeyListener { _, code, e -> code == key && e.action == KeyEvent.ACTION_DOWN }
    }

    private fun closeDialogs() { /* dialogs are short-lived; nothing persistent to close */ }

    private fun navigate(n: Int) {
        page = n; gridPage = 0; heroMatch = null; if (n != 2) { query = ""; mode = 0 }
        render(); if (n == 3) loadGames()
    }

    // ============================================================================================== render
    private fun render(focusTag: String? = null) {
        stage.removeAllViews(); heroViews = null; rowsInner = null; rowItems.clear(); sportsHero = null; heroButtons = listOf()
        listening?.unregisterCallback(nowPlaying); listening = null
        when (page) {
            0 -> home(); 1 -> sports(); 2 -> cinema(); 3 -> sports(); 4 -> listeningRoom(); 5 -> apps(); 6 -> film()
        }
        if (page != 6) topBar()
        focusTag?.let { t -> stage.findViewWithTag<View>(t)?.let { v -> v.post { v.requestFocus() } } }
    }

    private fun scrims(strength: Float = 1f) {
        val a = { base: Int -> String.format("#%02X0E0D10", (base * strength).toInt().coerceIn(0, 255)) }
        gradient(0, 0, 960, 720, GradientDrawable.Orientation.LEFT_RIGHT, a(245), a(190), a(0))
        gradient(0, 280, 1280, 440, GradientDrawable.Orientation.TOP_BOTTOM, a(0), a(215), a(255))
        gradient(0, 0, 1280, 130, GradientDrawable.Orientation.TOP_BOTTOM, a(170), a(0))
    }

    private fun topBar() {
        text("Matinée.", 60, 26, 190, 54, 34, white, brand)
        val tabs = listOf("Home" to 0, "Cinema" to 2, "Sports" to 3, "Listening" to 4, "Apps" to 5)
        var x = 262
        for ((label, dest) in tabs) {
            val w = textWidth(label, 15) + 36
            val selected = dest == page || (dest == 0 && page == 1) || (dest == 3 && page == 1 && false)
            val tab = button(label, x, 32, w, 40, 15, selected) { navigate(dest) }
            tab.tag = "tab:$dest"
            if (dest == 0) stopAt(tab, KeyEvent.KEYCODE_DPAD_LEFT)
            x += w + 10
        }
        add(TextClock(this), 900, 32, 130, 40).apply {
            setTextColor(color(grey)); format12Hour = "h:mm a"; format24Hour = "HH:mm"; typeface = regular
            gravity = Gravity.CENTER; setTextSize(TypedValue.COMPLEX_UNIT_PX, 16 * scale)
        }
        stopAt(button(names[who] + "  ▾", 1040, 32, 176, 40, 15) { profileMenu() }, KeyEvent.KEYCODE_DPAD_RIGHT)
    }

    // ================================================================================================ home
    private fun day() = LocalDate.now().toEpochDay()
    private fun pool() = films.filter { who == 0 || it.lists and who != 0 }
    private fun dailyShuffle(list: List<Film>) = list.shuffled(Random(day() * 31 + who))

    private fun feature(): Film? {
        val p = pool()
        val candidates = p.filter { it.lists == 3 && it.backdrop != null }.ifEmpty { p.filter { it.streamable && it.backdrop != null } }
            .ifEmpty { p.filter { it.backdrop != null } }.ifEmpty { p }
        return candidates.getOrNull((day() % candidates.size.coerceAtLeast(1)).toInt())
    }

    private fun home() {
        val lead = current ?: feature()
        scrims()
        // Hero: text for whichever film is highlighted
        val eyebrow = text("", 64, 118, 600, 28, 14, gold, bold)
        val title = text("", 60, 146, 760, 84, 58, white, serif).apply {
            maxLines = 1; setAutoSizeTextTypeUniformWithConfiguration(px(30), px(60), 2, TypedValue.COMPLEX_UNIT_PX)
        }
        val meta = text("", 64, 236, 760, 28, 16, grey)
        val summary = text("", 64, 268, 600, 74, 17, grey).apply { maxLines = 3; ellipsize = TextUtils.TruncateAt.END; gravity = Gravity.TOP; setLineSpacing(0f, 1.18f) }
        val availability = text("", 64, 346, 600, 26, 15, gold, bold)
        val play = button("Play", 64, 382, 250, 46, 16) { current?.let { watch(it) } }
        play.tag = "hero:play"
        val details = button("Details", 326, 382, 130, 46, 16) { current?.let { openFilm(it, "hero:details") } }
        details.tag = "hero:details"
        val pickButton = button(if (who == 0) "Pick for us" else "Pick for me", 468, 382, 160, 46, 16) { pick() }
        heroViews = Hero(eyebrow, title, meta, summary, availability, play)
        heroButtons = listOf(play, details, pickButton)
        for (b in heroButtons) {
            b.setOnKeyListener { _, code, e ->
                if (e.action == KeyEvent.ACTION_DOWN && code == KeyEvent.KEYCODE_DPAD_DOWN) {
                    rowItems.firstOrNull()?.let { it.getOrNull(rowMemory[0] ?: 0) ?: it.firstOrNull() }?.requestFocus(); true
                } else false
            }
        }
        lead?.let { showHero(it, immediate = true) }

        // Rows scroll vertically inside a clipped viewport below the hero
        // Clip to the viewport itself (clipChildren only clips each child to its own bounds). The top edge sits
        // 14 px above the row titles so focused (scaled) posters aren't cut off.
        val viewport = add(FrameLayout(this), 0, 430, 1280, 290)
        viewport.clipBounds = android.graphics.Rect(0, 0, px(1280), px(290))
        val inner = FrameLayout(this).apply { clipChildren = false }
        viewport.addView(inner, FrameLayout.LayoutParams(px(1280), px(900)))
        rowsInner = inner; rowStep = 236
        val p = pool()
        val tonight = dailyShuffle(p.filter { it.streamable && it.poster != null }).sortedByDescending { it.lists == 3 }.take(24)
        val saved = dailyShuffle(p.filter { !it.streamable && it.poster != null }).take(24)
        filmRow(inner, 0, "Streaming tonight on your services", tonight, "home0")
        filmRow(inner, 1, if (who == 0) "From your watchlists" else names[who] + "’s watchlist", saved, "home1")
        appsRow(inner, 2)
        play.post { (stage.findViewWithTag<View>(returnFocus ?: "") ?: play).requestFocus(); returnFocus = null }
    }

    private var rowStep = 236

    /** Scrolls the home rows so row [index] sits at the top of the viewport. */
    private fun scrollRows(index: Int) {
        rowsInner?.animate()?.translationY(-px(index * rowStep).toFloat())?.setDuration(260)?.start()
        val a = if (index >= 2) 0.15f else 1f
        heroViews?.let { h -> listOf(h.eyebrow, h.title, h.meta, h.summary, h.availability).forEach { it.animate().alpha(a).setDuration(260).start() } }
        heroButtons.forEach { it.animate().alpha(a).setDuration(260).start() }
    }

    /** Up/Down between home rows go to the remembered item of the neighbouring row (or the hero buttons). */
    private fun rowKeys(view: View, row: Int, index: Int) {
        while (rowItems.size <= row) rowItems.add(mutableListOf())
        rowItems[row].add(view)
        view.setOnKeyListener { _, code, e ->
            if (e.action != KeyEvent.ACTION_DOWN) return@setOnKeyListener false
            rowMemory[row] = index
            when (code) {
                KeyEvent.KEYCODE_DPAD_UP -> {
                    if (row == 0) { scrollRows(0); stage.findViewWithTag<View>("hero:play")?.requestFocus() }
                    else rowItems[row - 1].let { it.getOrNull(rowMemory[row - 1] ?: 0) ?: it.firstOrNull() }?.requestFocus()
                    true
                }
                KeyEvent.KEYCODE_DPAD_DOWN -> {
                    rowItems.getOrNull(row + 1)?.let { it.getOrNull(rowMemory[row + 1] ?: 0) ?: it.firstOrNull() }?.requestFocus()
                    true
                }
                else -> false
            }
        }
    }

    /** Keeps [card] fully on screen inside its row, with a 64 px margin (HorizontalScrollView alone lags behind scaling). */
    private fun reveal(scroll: HorizontalScrollView, card: View) {
        val margin = px(64)
        val left = card.left - margin
        val right = card.right + margin - scroll.width
        val target = when { left < scroll.scrollX -> left; right > scroll.scrollX -> right; else -> return }
        scroll.smoothScrollTo(target.coerceAtLeast(0), 0)
    }

    private fun filmRow(parent: FrameLayout, index: Int, title: String, items: List<Film>, key: String) {
        val y = index * rowStep + 14
        text(title, 64, y, 900, 30, 19, white, bold, parent)
        if (items.isEmpty()) { text("Nothing here yet", 64, y + 40, 600, 40, 17, muted, parent = parent); return }
        val scroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false; clipChildren = false; clipToPadding = false; isFillViewport = false
        }
        val strip = LinearLayout(this).apply { clipChildren = false; clipToPadding = false; setPadding(px(64), px(14), px(64), px(18)) }
        scroll.addView(strip)
        items.forEachIndexed { i, f ->
            lateinit var card: FrameLayout
            card = poster(f, 118, 177, "$key:$i") { scrollRows(index); showHero(f); reveal(scroll, card); rowMemory[index] = i }
            rowKeys(card, index, i)
            strip.addView(card, LinearLayout.LayoutParams(px(118), px(177)).apply { rightMargin = px(16) })
        }
        add(scroll, 0, y + 22, 1280, 214, parent)
    }

    private fun appsRow(parent: FrameLayout, index: Int) {
        val y = index * rowStep + 14
        text("Apps", 64, y, 600, 30, 19, white, bold, parent)
        val scroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; clipChildren = false; clipToPadding = false }
        val strip = LinearLayout(this).apply { clipChildren = false; clipToPadding = false; setPadding(px(64), px(14), px(64), px(18)) }
        scroll.addView(strip)
        val names = listOf("YouTube TV", "Netflix", "HBO Max", "Prime Video", "YouTube", "Spotify")
        val tiles = names.mapNotNull { n -> Launch.installed(this, n)?.let { pkg -> Triple(n, pkg as String?, { Launch.open(this, n); Unit }) } } +
            listOf(Triple("All apps", null, { navigate(5) }), Triple("Fire TV Settings", null, { Launch.settings(this); Unit }),
                Triple("Projectivy", Launch.installed(this, "Projectivy"), { Launch.open(this, "Projectivy"); Unit }))
        tiles.forEachIndexed { i, (label, pkg, action) ->
            lateinit var tile: FrameLayout
            tile = appTile(label, pkg, 192, 108, "apps:$i", action) { scrollRows(index); reveal(scroll, tile); rowMemory[index] = i }
            rowKeys(tile, index, i)
            strip.addView(tile, LinearLayout.LayoutParams(px(192), px(108)).apply { rightMargin = px(18) })
        }
        add(scroll, 0, y + 22, 1280, 150, parent)
    }

    /** 16:9 app tile using the app's TV banner, or its icon and name. */
    private fun appTile(label: String, pkg: String?, w: Int, h: Int, tag: String, action: () -> Unit, onFocus: () -> Unit = {}): FrameLayout {
        val tile = FrameLayout(this)
        tile.background = rounded("#2E2A30", 10)
        tile.outlineProvider = ViewOutlineProvider.BACKGROUND; tile.clipToOutline = true
        val banner = pkg?.let { runCatching { packageManager.getApplicationBanner(it) }.getOrNull() }
        if (banner != null) {
            tile.addView(ImageView(this).apply { setImageDrawable(banner); scaleType = ImageView.ScaleType.CENTER_CROP }, FrameLayout.LayoutParams(-1, -1))
        } else {
            val icon = pkg?.let { runCatching { packageManager.getApplicationIcon(it) }.getOrNull() }
            if (icon != null) tile.addView(ImageView(this).apply { setImageDrawable(icon) },
                FrameLayout.LayoutParams(px(h / 2), px(h / 2), Gravity.CENTER_HORIZONTAL).apply { topMargin = px(h / 7) })
            tile.addView(TextView(this).apply {
                text = when (label) { "All apps" -> "⊞\nAll apps"; "Fire TV Settings" -> "⚙\nSettings"; else -> label }
                gravity = if (icon != null) Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL else Gravity.CENTER
                setTextColor(color(white)); typeface = bold; setTextSize(TypedValue.COMPLEX_UNIT_PX, 15 * scale * (if (icon == null && label.length < 18) 1.15f else 1f))
                setPadding(px(8), px(8), px(8), px(10)); maxLines = 2; ellipsize = TextUtils.TruncateAt.END
            }, FrameLayout.LayoutParams(-1, -1))
        }
        tile.foreground = rounded("#00000000", 10)
        tile.tag = tag; tile.contentDescription = label; tile.isFocusable = true
        tile.setOnClickListener { action() }
        tile.setOnFocusChangeListener { _, f ->
            tile.foreground = rounded("#00000000", 10, if (f) white else null)
            tile.animate().scaleX(if (f) 1.08f else 1f).scaleY(if (f) 1.08f else 1f)
                .translationZ(if (f) px(14).toFloat() else 0f).setDuration(160).start()
            if (f) onFocus()
        }
        return tile
    }

    private val heroUpdate = Runnable { shown?.let { fillHero(it) } }

    /** Updates the hero for [f]; debounced so fast scrolling doesn't thrash the backdrop. */
    private fun showHero(f: Film, immediate: Boolean = false) {
        current = f; shown = f
        handler.removeCallbacks(heroUpdate)
        if (immediate) fillHero(f) else handler.postDelayed(heroUpdate, 140)
    }

    private fun owner(f: Film) = when (f.lists) {
        3 -> "ON BOTH WATCHLISTS"; 1 -> names[1].uppercase() + "’S WATCHLIST"; 2 -> names[2].uppercase() + "’S WATCHLIST"; else -> "FROM THE HOUSEHOLD"
    }

    private fun fillHero(f: Film) {
        val h = heroViews ?: return
        h.eyebrow.text = owner(f)
        h.title.text = f.title
        h.meta.text = f.meta
        h.summary.text = f.summary.ifBlank { "From your Letterboxd watchlist." }
        h.availability.text = if (f.streamable || f.offers.isEmpty()) f.availability else "Not included with your subscriptions"
        h.play.text = when { f.included != null -> "▶  Play on ${f.included!!.service}"; f.free != null -> "▶  Free on ${f.free!!.service}"
            f.offers.isNotEmpty() -> f.offers.first().label; else -> "Where to watch" }
        setBackdrop(image(f.backdrop, "s1440"), dim = 1f)
    }

    // ============================================================================================== cinema
    private fun cinemaPool(): List<Film> = pool().filter {
        when (mode) { 1 -> it.lists == 3; 2 -> it.streamable; 3 -> it.runtime in 1..119; 4 -> it.title.contains(query, true); else -> true }
    }.sortedWith(compareByDescending<Film> { it.lists == 3 }.thenByDescending { it.streamable }.thenBy { it.poster == null })

    private fun cinema() {
        scrims(1.15f)
        val items = cinemaPool()
        val pages = (items.size + 13) / 14
        gridPage = gridPage.coerceIn(0, (pages - 1).coerceAtLeast(0))
        text(if (who == 0) "Our watchlists" else names[who] + "’s watchlist", 60, 96, 700, 56, 40, white, serif)
        text("${items.size} films" + (if (pages > 1) "   ·   page ${gridPage + 1} of $pages" else ""), 64, 150, 500, 24, 15, gold, bold)
        val filters = listOf("All", "Both lists", "On our services", "Under 2 hours", if (mode == 4) "“$query”" else "Search")
        var x = 64
        filters.forEachIndexed { i, s ->
            val w = textWidth(s, 14) + 34
            button(s, x, 186, w, 38, 14, mode == i) {
                if (i == 4) searchDialog() else { mode = i; gridPage = 0; render("filter:$i") }
            }.tag = "filter:$i"
            x += w + 10
        }
        button(if (who == 0) "Pick for us" else "Pick for me", 1060, 186, 156, 38, 14) { pick() }
        val focusInfo = text("", 64, 684, 1150, 26, 15, grey)
        if (items.isEmpty()) { text("No films match. Try another filter.", 64, 300, 800, 40, 20, grey); return }
        items.drop(gridPage * 14).take(14).forEachIndexed { i, f ->
            val col = i % 7; val row = i / 7
            val card = poster(f, 140, 210, "grid:$i") {
                focusInfo.text = f.title + "    ·    " + f.meta + "    ·    " + f.availability
                setBackdrop(image(f.backdrop, "s1440"), dim = 0.55f)
            }
            add(card, 64 + col * 164, 240 + row * 222, 140, 210)
            card.setOnKeyListener { _, code, e ->
                if (e.action != KeyEvent.ACTION_DOWN) return@setOnKeyListener false
                when {
                    code == KeyEvent.KEYCODE_DPAD_DOWN && row == 1 && gridPage + 1 < pages -> { gridPage++; render("grid:$col"); true }
                    code == KeyEvent.KEYCODE_DPAD_UP && row == 0 && gridPage > 0 -> { gridPage--; render("grid:${7 + col}"); true }
                    else -> false
                }
            }
        }
        if (stage.findFocus() == null) stage.findViewWithTag<View>("filter:$mode")?.let { v -> v.post { if (stage.findFocus() == null) v.requestFocus() } }
    }

    private fun searchDialog() {
        val field = EditText(this).apply { setText(query); hint = "Film title" }
        AlertDialog.Builder(this).setTitle("Search the watchlists").setView(field)
            .setPositiveButton("Search") { _, _ -> query = field.text.toString().trim(); mode = if (query.isEmpty()) 0 else 4; gridPage = 0; render("grid:0") }
            .setNegativeButton("Cancel", null).show()
    }

    // ================================================================================================ film
    private var filmShown: Film? = null

    private fun openFilm(f: Film, from: String) {
        returnPage = page; returnFocus = from; filmShown = f; page = 6; render()
    }

    private fun film() {
        val f = filmShown ?: return
        setBackdrop(image(f.backdrop, "s1440"), dim = 1f)
        scrims(1.05f)
        text(owner(f), 64, 92, 700, 26, 14, gold, bold)
        text(f.title, 60, 120, 820, 140, 56, white, serif).apply {
            maxLines = 2; gravity = Gravity.BOTTOM or Gravity.START
            setAutoSizeTextTypeUniformWithConfiguration(px(30), px(58), 2, TypedValue.COMPLEX_UNIT_PX)
        }
        text(f.meta, 64, 270, 820, 28, 17, grey)
        text(f.summary.ifBlank { "No synopsis available." }, 64, 308, 640, 150, 18, grey).apply {
            gravity = Gravity.TOP; maxLines = 5; ellipsize = TextUtils.TruncateAt.END; setLineSpacing(0f, 1.2f)
        }
        // One button per service (best offer each), then the rest
        val offers = f.offers.distinctBy { it.service }.take(3)
        var x = 64
        var first: View? = null
        offers.forEach { o ->
            val label = (if (o.type == "flatrate" || o.type == "ads" || o.type == "free") "▶  " else "") + o.label
            val w = textWidth(label, 16) + 40
            val b = button(label, x, 478, w, 48, 16) { if (!Launch.play(this, o)) toast("${o.service} isn’t installed on this TV") }
            if (first == null) first = b
            x += w + 12
        }
        if (offers.isEmpty()) {
            text(f.elsewhere.takeIf { it.isNotEmpty() }?.let { "Streaming on " + it.joinToString(", ") + " — not on your services." }
                ?: "Not streaming on your services right now.", 64, 478, 900, 48, 17, gold, bold)
        }
        val back = button("Back", if (offers.isEmpty()) 64 else x, if (offers.isEmpty()) 540 else 478, 110, 48, 16) { onBackPressed() }
        button("Another pick", (if (offers.isEmpty()) 64 else x) + 122, if (offers.isEmpty()) 540 else 478, 160, 48, 16) { pick(skip = f) }
        if (offers.isNotEmpty() && f.elsewhere.isNotEmpty()) text("Also streaming on " + f.elsewhere.joinToString(", "), 64, 540, 900, 26, 15, muted)
        // Poster on the right
        add(poster(f, 250, 375, "film:poster") {}.apply { isFocusable = false; translationZ = px(10).toFloat() }, 960, 120, 250, 375)
        (first ?: back).let { v -> v.post { v.requestFocus() } }
    }

    private fun watch(f: Film) {
        val o = f.included ?: f.free ?: f.offers.firstOrNull()
        if (o == null || !Launch.play(this, o)) openFilm(f, "hero:play")
    }

    private fun pick(skip: Film? = null) {
        val base = if (page == 2) cinemaPool() else pool()
        val choices = base.filter { it != skip && it.streamable }.ifEmpty { base.filter { it != skip } }
        val f = choices.randomOrNull() ?: return toast("Nothing else to pick from here.")
        if (page != 6) { returnPage = page; returnFocus = stage.findFocus()?.tag as? String }
        filmShown = f; page = 6; render()
    }

    // ================================================================================================ apps
    private fun apps() {
        setBackdrop(image(feature()?.backdrop, "s1440"), dim = 0.35f)
        scrims(1.2f)
        text("Apps", 60, 96, 600, 56, 40, white, serif)
        val scroll = ScrollView(this).apply { isVerticalScrollBarEnabled = false; clipChildren = false; clipToPadding = false; isSmoothScrollingEnabled = true }
        val grid = FrameLayout(this).apply { clipChildren = false }
        scroll.addView(grid, FrameLayout.LayoutParams(px(1280), -2))
        add(scroll, 0, 160, 1280, 560)
        // Household favourites first, in this order; then Settings and Projectivy; then everything else A–Z
        val favourites = listOf("Netflix", "HBO Max", "Prime Video", "YouTube TV", "YouTube")
            .mapNotNull { n -> Launch.installed(this, n)?.let { pkg -> Triple(n, pkg as String?, { Launch.openPackage(this, pkg); Unit }) } }
        val pinned = favourites.mapNotNull { it.second }.toSet() + "com.spocky.projengmenu"
        val entries = favourites +
            listOf(Triple("Fire TV Settings", null as String?, { Launch.settings(this); Unit }),
                Triple("Projectivy", Launch.installed(this, "Projectivy"), { Launch.open(this, "Projectivy"); Unit })) +
            Launch.all(this).filter { it.pkg !in pinned }.map { a -> Triple(a.label, a.pkg as String?, { Launch.openPackage(this, a.pkg); Unit }) }
        entries.forEachIndexed { i, (label, pkg, action) ->
            val col = i % 5; val row = i / 5
            add(appTile(label, pkg, 210, 118, "app:$i", action), 64 + col * 230, 16 + row * 168, 210, 118, grid)
            text(label, 64 + col * 230, 16 + row * 168 + 124, 210, 26, 14, grey, parent = grid).apply { gravity = Gravity.CENTER; maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
        }
        add(View(this), 0, 16 + ((entries.size + 4) / 5) * 168 + 40, 10, 10, grid)
        stage.findViewWithTag<View>("app:0")?.let { v -> v.post { v.requestFocus() } }
    }

    // =========================================================================================== listening
    private var listening: MediaController? = null
    private val nowPlaying = object : MediaController.Callback() {
        override fun onMetadataChanged(metadata: MediaMetadata?) { if (page == 4) handler.post { render() } }
        override fun onPlaybackStateChanged(state: PlaybackState?) { if (page == 4) handler.post { render() } }
    }

    /** Spotify's media session, readable only once notification access has been granted to MediaListener. */
    private fun spotifySession(): MediaController? = runCatching {
        (getSystemService(MEDIA_SESSION_SERVICE) as MediaSessionManager)
            .getActiveSessions(ComponentName(this, MediaListener::class.java))
            .firstOrNull { it.packageName.startsWith("com.spotify") }
    }.getOrNull()

    private fun hasMediaAccess() = runCatching {
        (getSystemService(MEDIA_SESSION_SERVICE) as MediaSessionManager).getActiveSessions(ComponentName(this, MediaListener::class.java)); true
    }.getOrDefault(false)

    private fun listeningRoom() {
        val session = spotifySession()
        val meta = session?.metadata
        val art: Bitmap? = meta?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART) ?: meta?.getBitmap(MediaMetadata.METADATA_KEY_ART)
        if (session != null && meta != null) {
            listening = session; session.registerCallback(nowPlaying, handler)
            val tint = art?.let { Bitmap.createScaledBitmap(it, 1, 1, true).getPixel(0, 0) }?.let { c ->
                // Keep the album's hue but never let a pale cover wash out the page: cap brightness, add a little colour
                val hsv = FloatArray(3).also { Color.colorToHSV(c, it) }
                hsv[2] = hsv[2].coerceAtMost(0.42f); hsv[1] = hsv[1].coerceAtMost(0.55f)
                Color.HSVToColor(hsv)
            } ?: color("#3A2A35")
            setBackdrop(null)
            add(View(this), 0, 0, 1280, 720).background = GradientDrawable(GradientDrawable.Orientation.TL_BR,
                intArrayOf(blend(tint, 0.85f), blend(tint, 0.45f), color(ink)))
            val cover = add(ImageView(this), 64, 140, 400, 400).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP; setImageBitmap(art)
                outlineProvider = object : ViewOutlineProvider() { override fun getOutline(v: View, o: Outline) { o.setRoundRect(0, 0, v.width, v.height, px(12).toFloat()) } }
                clipToOutline = true; translationZ = px(20).toFloat()
            }
            if (art == null) cover.setImageDrawable(ColorDrawable(blend(tint, 0.6f)))
            val playing = session.playbackState?.state == PlaybackState.STATE_PLAYING
            text(if (playing) "NOW PLAYING ON SPOTIFY" else "PAUSED ON SPOTIFY", 520, 170, 700, 28, 15, gold, bold)
            text(meta.getString(MediaMetadata.METADATA_KEY_TITLE).orEmpty(), 516, 202, 700, 140, 52, white, serif).apply {
                maxLines = 2; gravity = Gravity.TOP; setAutoSizeTextTypeUniformWithConfiguration(px(28), px(54), 2, TypedValue.COMPLEX_UNIT_PX)
            }
            text(meta.getString(MediaMetadata.METADATA_KEY_ARTIST).orEmpty(), 520, 350, 700, 34, 24, white)
            text(meta.getString(MediaMetadata.METADATA_KEY_ALBUM).orEmpty(), 520, 388, 700, 30, 18, grey)
            val duration = meta.getLong(MediaMetadata.METADATA_KEY_DURATION)
            if (duration > 0) {
                add(View(this), 520, 440, 600, 4).background = rounded("#40FFFFFF", 2)
                val bar = add(View(this), 520, 440, 1, 4).apply { background = rounded(white, 2); pivotX = 0f }
                val tick = object : Runnable {
                    override fun run() {
                        if (page != 4) return
                        val s = listening?.playbackState ?: return
                        var pos = s.position
                        if (s.state == PlaybackState.STATE_PLAYING) pos += ((android.os.SystemClock.elapsedRealtime() - s.lastPositionUpdateTime) * s.playbackSpeed).toLong()
                        bar.scaleX = px(600) * (pos.coerceIn(0, duration).toFloat() / duration)
                        handler.postDelayed(this, 1000)
                    }
                }
                tick.run()
            }
            button("Open Spotify", 520, 480, 200, 48, 16) { Launch.open(this, "Spotify") }.tag = "spotify"
        } else {
            setBackdrop(null)
            add(View(this), 0, 0, 1280, 720).background = GradientDrawable(GradientDrawable.Orientation.TL_BR,
                intArrayOf(color("#2B3A2F"), color("#1A1B1F"), color(ink)))
            text("LISTENING ROOM", 64, 170, 700, 28, 15, gold, bold)
            text("Put on a record.", 60, 200, 900, 90, 62, white, serif)
            text(if (hasMediaAccess()) "Play something on Spotify — from here, or from either phone with Spotify Connect — and it will show up on this screen."
                else "Play from either phone with Spotify Connect, or open Spotify here.", 64, 300, 700, 60, 19, grey).apply { maxLines = 3 }
            button("Open Spotify", 64, 390, 200, 48, 16) { Launch.open(this, "Spotify") }.tag = "spotify"
        }
        stage.findViewWithTag<View>("spotify")?.let { v -> v.post { v.requestFocus() } }
    }

    private fun blend(c: Int, keep: Float) = Color.rgb((Color.red(c) * keep).toInt(), (Color.green(c) * keep).toInt(), (Color.blue(c) * keep).toInt())

    // ============================================================================================== sports
    private var games: List<Match> = emptyList()
    private var gamesNote = ""
    private var gamesSignature = 0
    private var loadingGames = false
    private var heroMatch: Match? = null
    private var sportsHero: FrameLayout? = null

    private fun loadGames() {
        if (loadingGames) return
        loadingGames = true
        Thread {
            val result = runCatching { Sports.load() }.getOrNull()
            runOnUiThread {
                loadingGames = false
                if (isDestroyed || isFinishing) return@runOnUiThread
                if (result != null && result.matches.isNotEmpty()) games = result.matches
                gamesNote = when {
                    result == null || result.matches.isEmpty() -> if (games.isEmpty()) "Schedules are unavailable right now." else ""
                    result.failed > 0 -> "Some schedules didn’t load."
                    else -> ""
                }
                val signature = games.map { listOf(it.id, it.state, it.detail, it.away.score, it.home.score) }.hashCode() + gamesNote.hashCode()
                if (page == 3 && signature != gamesSignature) { gamesSignature = signature; render(stage.findFocus()?.tag as? String) }
                gamesSignature = signature
            }
        }.start()
    }

    private fun sportsRows(): List<Pair<String, List<Match>>> {
        val mine = Sports.teamsFor(who)
        val now = java.time.Instant.now()
        val upcoming = games.filter { !it.done }
        val yours = mine.flatMap { t ->
            val g = games.filter { it.involves(t) }
            // today's result (if any), then live or next game
            g.filter { it.done && it.start > now.minusSeconds(12 * 3600) }.takeLast(1) + g.filter { !it.done }.take(2)
        }.distinctBy { it.id }.sortedWith(compareBy<Match> { !it.live }.thenBy { it.done }.thenBy { it.start })
        val yourIds = yours.map { it.id }.toSet()
        val watchable = upcoming.filter { it.service != null && it.id !in yourIds }
        return listOf(
            "Live now" to upcoming.filter { it.live && (it.service != null || it.id in yourIds) },
            (if (who == 0) "Your teams" else names[who] + "’s teams") to yours,
            "NBA on your services" to watchable.filter { it.league == "NBA" && !it.live }.take(18),
            "NFL on your services" to watchable.filter { it.league == "NFL" && !it.live }.take(18),
            "College basketball · ranked" to watchable.filter { it.league == "NCAAM" && !it.live && (it.away.rank != null || it.home.rank != null) }.take(14),
        ).filter { it.second.isNotEmpty() }
    }

    private fun featured(rows: List<Pair<String, List<Match>>>): Match? {
        val mine = Sports.teamsFor(who)
        val soon = java.time.Instant.now().plusSeconds(36 * 3600)
        return games.firstOrNull { it.live && mine.any(it::involves) }
            ?: games.firstOrNull { it.live && it.service != null && it.national }
            ?: games.firstOrNull { !it.done && it.start < soon && mine.any(it::involves) }
            ?: rows.flatMap { it.second }.firstOrNull { !it.done && !it.regional }
            ?: rows.firstOrNull()?.second?.firstOrNull()
    }

    private fun sports() {
        setBackdrop(null)
        val hero = add(FrameLayout(this), 0, 0, 1280, 720)
        sportsHero = hero
        if (games.isEmpty()) {
            hero.background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(color("#1F2A3A"), color(ink)))
            text("SPORTS", 64, 300, 1152, 28, 15, gold, bold, hero).gravity = Gravity.CENTER
            text(if (loadingGames || gamesNote.isEmpty()) "Finding tonight’s games…" else gamesNote, 64, 330, 1152, 60, 40, white, serif, hero).gravity = Gravity.CENTER
            if (!loadingGames) loadGames()
            return
        }
        val rows = sportsRows()
        val lead = heroMatch?.let { h -> games.firstOrNull { it.id == h.id } } ?: featured(rows)
        lead?.let { fillSportsHero(it) }

        val viewport = add(FrameLayout(this), 0, 408, 1280, 312)
        viewport.clipBounds = android.graphics.Rect(0, 0, px(1280), px(312))
        val inner = FrameLayout(this).apply { clipChildren = false }
        viewport.addView(inner, FrameLayout.LayoutParams(px(1280), px(rows.size * sportsStep + 200)))
        rowsInner = inner; rowStep = sportsStep
        rows.forEachIndexed { r, (title, items) -> matchRow(inner, r, title, items) }
        if (gamesNote.isNotEmpty()) text(gamesNote, 700, 380, 516, 24, 13, muted).gravity = Gravity.END or Gravity.CENTER_VERTICAL
        stage.post { if (stage.findFocus() == null) stage.findViewWithTag<View>("hero:play")?.requestFocus() }
    }

    private val sportsStep = 178

    private fun matchRow(parent: FrameLayout, index: Int, title: String, items: List<Match>) {
        val y = index * sportsStep + 12
        text(title, 64, y, 900, 28, 18, white, bold, parent)
        val scroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; clipChildren = false; clipToPadding = false }
        val strip = LinearLayout(this).apply { clipChildren = false; clipToPadding = false; setPadding(px(64), px(12), px(64), px(14)) }
        scroll.addView(strip)
        items.forEachIndexed { i, m ->
            lateinit var card: FrameLayout
            card = matchCard(m, "sp:$index:$i") { scrollRows(index); reveal(scroll, card); rowMemory[index] = i; showMatch(m) }
            rowKeys(card, index, i)
            strip.addView(card, LinearLayout.LayoutParams(px(244), px(128)).apply { rightMargin = px(16) })
        }
        add(scroll, 0, y + 22, 1280, 160, parent)
    }

    /** Darkened team colour, so white type and logos always read on it. */
    private fun teamTone(c: Int, maxValue: Float = 0.5f): Int {
        val hsv = FloatArray(3).also { Color.colorToHSV(c, it) }
        hsv[2] = hsv[2].coerceAtMost(maxValue); hsv[1] = hsv[1].coerceAtMost(0.85f)
        return Color.HSVToColor(hsv)
    }

    private fun withAlpha(c: Int, a: Int) = Color.argb(a, Color.red(c), Color.green(c), Color.blue(c))

    private fun logo(side: Side, x: Int, y: Int, size: Int, parent: ViewGroup, source: Int = 200, fade: Boolean = true) =
        add(ImageView(this), x, y, size, size, parent).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            Images.load(this, side.logo(source), px(size), px(size), fade = fade, alpha = true)
        }

    private fun scoreLine(m: Match) = if (hide && (m.live || m.done)) "" else "${m.away.score}  –  ${m.home.score}"

    private fun matchCard(m: Match, tag: String, onFocus: () -> Unit): FrameLayout {
        val card = FrameLayout(this)
        card.background = rounded("#1C1B21", 12)
        card.outlineProvider = ViewOutlineProvider.BACKGROUND; card.clipToOutline = true
        card.addView(View(this).apply {
            background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(withAlpha(teamTone(m.away.color, 0.6f), 0xD0), withAlpha(teamTone(m.away.color), 0x30), 0x00000000,
                    withAlpha(teamTone(m.home.color), 0x30), withAlpha(teamTone(m.home.color, 0.6f), 0xD0)))
        }, FrameLayout.LayoutParams(-1, -1))
        logo(m.away, 14, 14, 58, card, 120)
        logo(m.home, 172, 14, 58, card, 120)
        text(m.away.abbr, 8, 76, 70, 20, 13, white, bold, card).gravity = Gravity.CENTER
        text(m.home.abbr, 166, 76, 70, 20, 13, white, bold, card).gravity = Gravity.CENTER
        val (big, small, smallInk) = when {
            m.live -> Triple(scoreLine(m).replace("  ", "").ifEmpty { "LIVE" }, m.detail, "#FF6B5E")
            m.done -> Triple(scoreLine(m).replace("  ", "").ifEmpty { "Final" }, if (hide) "" else "Final", muted)
            else -> Triple(Sports.time(m), Sports.day(m), grey)
        }
        val bigText: CharSequence = if (!m.live && !m.done) android.text.SpannableString(big).apply {
            setSpan(android.text.style.RelativeSizeSpan(0.5f), big.length - 3, big.length, 0) } else big
        text("", 72, 22, 100, 32, if (big.length > 6 && (m.live || m.done)) 19 else 23, white, bold, card).apply { text = bigText; gravity = Gravity.CENTER; maxLines = 1 }
        text(small, 70, 54, 104, 18, 12, smallInk, bold, card).apply { gravity = Gravity.CENTER; maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
        val channel = m.networks.firstOrNull().orEmpty()
        val where = when { m.regional -> "$channel · regional"; m.service != null && !channel.equals(m.service, true) -> "$channel · ${m.service}"
            else -> channel.ifEmpty { "TV TBD" } }
        card.addView(View(this).apply { setBackgroundColor(color("#59000000")) },
            FrameLayout.LayoutParams(-1, px(26), Gravity.BOTTOM))
        text((if (m.live) "●  " else "") + where, 12, 103, 220, 22, 12, if (m.service != null) grey else muted, bold, card).apply {
            maxLines = 1; ellipsize = TextUtils.TruncateAt.END
            if (m.live) setTextColor(color("#FFB4AC"))
        }
        card.foreground = rounded("#00000000", 12)
        card.tag = tag; card.isFocusable = true
        card.contentDescription = "${m.away.full} at ${m.home.full}, $where"
        card.setOnClickListener { watchMatch(m) }
        card.setOnFocusChangeListener { _, f ->
            card.foreground = rounded("#00000000", 12, if (f) white else null)
            card.animate().scaleX(if (f) 1.08f else 1f).scaleY(if (f) 1.08f else 1f)
                .translationZ(if (f) px(14).toFloat() else 0f).setDuration(160).start()
            if (f) onFocus()
        }
        return card
    }

    private val matchUpdate = Runnable { heroMatch?.let { fillSportsHero(it) } }

    private fun showMatch(m: Match) {
        if (heroMatch?.id == m.id) return
        heroMatch = m
        handler.removeCallbacks(matchUpdate); handler.postDelayed(matchUpdate, 130)
    }

    private fun watchMatch(m: Match) {
        val app = m.service ?: "YouTube TV"
        if (!Launch.open(this, app)) toast("$app isn’t installed on this TV")
    }

    /** The big matchup at the top: team colours, oversized logos, time or score, and where to watch. */
    private fun fillSportsHero(m: Match) {
        val hero = sportsHero ?: return
        heroMatch = m
        hero.removeAllViews()
        val a = teamTone(m.away.color, 0.55f); val h = teamTone(m.home.color, 0.55f)
        hero.background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(a, blend(a, 0.55f), color("#151419"), blend(h, 0.55f), h))
        // Oversized watermark logos bleeding off the edges
        logo(m.away, -170, 0, 540, hero, 500, fade = false).alpha = 0.10f
        logo(m.home, 910, 0, 540, hero, 500, fade = false).alpha = 0.10f
        hero.addView(View(this).apply { background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(color("#990E0D10"), 0x000E0D10, 0x000E0D10, color("#E60E0D10"), color(ink))) }, FrameLayout.LayoutParams(-1, -1))

        val eyebrow = listOfNotNull(
            if (m.live) "●  LIVE" else null,
            m.note.takeIf { it.isNotBlank() && it.length < 40 }?.uppercase(),
            when (m.league) { "NCAAM" -> "COLLEGE BASKETBALL"; else -> m.league },
            if (Sports.teamsFor(who).any(m::involves)) "YOUR TEAM" else null,
        ).joinToString("   ·   ")
        text(eyebrow, 64, 100, 1152, 24, 14, if (m.live) "#FF8A80" else gold, bold, hero).gravity = Gravity.CENTER

        for ((side, x) in listOf(m.away to 80, m.home to 870)) {
            logo(side, x + 90, 134, 150, hero, 400)
            text(side.label, x, 290, 330, 40, 30, white, serif, hero).apply { gravity = Gravity.CENTER; maxLines = 1
                setAutoSizeTextTypeUniformWithConfiguration(px(18), px(30), 1, TypedValue.COMPLEX_UNIT_PX) }
            text(side.record, x, 328, 330, 22, 15, grey, regular, hero).gravity = Gravity.CENTER
        }

        val (big, small) = when {
            m.live -> (scoreLine(m).ifEmpty { "LIVE" }) to m.detail
            m.done -> (scoreLine(m).ifEmpty { "Final" }) to (if (hide) "Scores hidden" else "Final")
            else -> Sports.time(m) to Sports.day(m)
        }
        text(small.uppercase(), 420, 140, 440, 24, 16, if (m.live) "#FF8A80" else gold, bold, hero).gravity = Gravity.CENTER
        text(big, 420, 166, 440, 72, 60, white, bold, hero).apply { gravity = Gravity.CENTER; maxLines = 1
            setAutoSizeTextTypeUniformWithConfiguration(px(30), px(60), 2, TypedValue.COMPLEX_UNIT_PX) }

        val channels = m.networks.take(3).joinToString(" · ").ifEmpty { "TV to be announced" }
        val availability = when {
            m.regional -> "$channels · regional, may not air here"
            m.service != null && m.networks.any { it.equals(m.service, true) || it.contains(m.service!!, true) } -> "Streaming on ${m.service}"
            m.service != null -> "$channels  —  on your ${m.service}"
            m.national -> "$channels  —  may not be on your services"
            else -> "$channels  —  local broadcast"
        }
        text(availability, 420, 270, 440, 22, 15, if (m.service != null) grey else muted, regular, hero).gravity = Gravity.CENTER

        val label = "▶  " + (if (m.service != null) "Watch on ${m.service}" else "Open YouTube TV")
        val w1 = textWidth(label, 16) + 48
        val w2 = 150
        val x0 = 640 - (w1 + 12 + w2) / 2
        val play = button(label, x0, 318, w1, 46, 16, parent = hero) { watchMatch(m) }
        play.tag = "hero:play"
        val toggle = button(if (hide) "Show scores" else "Hide scores", x0 + w1 + 12, 318, w2, 46, 15, parent = hero) {
            hide = !hide; prefs.edit().putBoolean("hide", hide).apply(); render("hero:hide")
        }
        toggle.tag = "hero:hide"
        for (b in listOf(play, toggle)) b.setOnKeyListener { _, code, e ->
            if (e.action == KeyEvent.ACTION_DOWN && code == KeyEvent.KEYCODE_DPAD_DOWN) {
                rowItems.firstOrNull()?.let { it.getOrNull(rowMemory[0] ?: 0) ?: it.firstOrNull() }?.requestFocus(); true
            } else false
        }
    }

    // ============================================================================================ profiles
    private fun profileMenu() {
        AlertDialog.Builder(this).setTitle("Who’s watching?")
            .setItems(names.mapIndexed { i, n -> n + "    " + handles.getOrElse(i) { "" } }.toTypedArray()) { _, i ->
                who = i; gridPage = 0; query = ""; mode = 0; current = null; heroMatch = null
                prefs.edit().putInt("profile", who).apply(); render()
            }.show()
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()
}
