package com.matinee.tv

import android.content.Context
import android.content.Intent
import android.graphics.drawable.Drawable
import android.net.Uri
import android.provider.Settings

/** An installed, launchable app as shown in the Apps page. */
data class App(val pkg: String, val label: String, val banner: Drawable?, val icon: Drawable?)

/** Opens apps and title-level deep links, using the package names that exist on Fire OS. */
object Launch {
    /** Candidates in preference order; the Fire OS builds come first. */
    private val packages = mapOf(
        "Netflix" to listOf("com.netflix.ninja", "com.netflix.mediaclient"),
        "HBO Max" to listOf("com.hbo.hbonow", "com.wbd.stream", "com.hbo.hbomax"),
        "Prime Video" to listOf("com.amazon.firebat", "com.amazon.amazonvideo.livingroom", "com.amazon.avod.thirdpartyclient"),
        "YouTube" to listOf("com.amazon.firetv.youtube", "com.google.android.youtube.tv", "com.google.android.youtube"),
        "YouTube TV" to listOf("com.amazon.firetv.youtube.tv", "com.google.android.youtube.tvunplugged"),
        "Spotify" to listOf("com.spotify.tv.android", "com.spotify.music"),
        "SmartTube" to listOf("org.smarttube.stable", "org.smarttube.beta"),
        "Projectivy" to listOf("com.spocky.projengmenu"),
    )

    private fun launchIntent(ctx: Context, pkg: String): Intent? =
        ctx.packageManager.getLeanbackLaunchIntentForPackage(pkg) ?: ctx.packageManager.getLaunchIntentForPackage(pkg)

    fun installed(ctx: Context, name: String): String? = packages[name]?.firstOrNull { launchIntent(ctx, it) != null }

    fun open(ctx: Context, name: String): Boolean = installed(ctx, name)?.let { openPackage(ctx, it) } ?: false

    fun openPackage(ctx: Context, pkg: String): Boolean {
        val intent = launchIntent(ctx, pkg) ?: return false
        return start(ctx, intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    /** Fire OS Settings (HomeGuard lets it stay open). */
    fun settings(ctx: Context) = start(ctx, Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))

    /**
     * Opens the film's own page in the service's app. Detail pages rather than "watch" links, so nothing starts
     * playing by surprise. Falls back to the app's home screen when the link can't be resolved.
     */
    fun play(ctx: Context, offer: Offer): Boolean {
        val pkg = installed(ctx, offer.service) ?: return false
        val link = when (offer.service) {
            // JustWatch gives /watch/<id> for Android TV; /title/<id> opens the details page instead.
            "Netflix" -> offer.url ?: offer.deeplink?.let { Regex("netflix\\.com/watch/(\\d+)").find(it)?.groupValues?.get(1) }
                ?.let { "https://www.netflix.com/title/$it" }
            else -> offer.url
        }
        if (link != null) {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(link)).setPackage(pkg).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (offer.service == "Netflix") intent.putExtra("source", "30")
            if (intent.resolveActivity(ctx.packageManager) != null && start(ctx, intent)) return true
        }
        return openPackage(ctx, pkg)
    }

    /** Every launchable app except Matinée itself, TV banners first. */
    fun all(ctx: Context): List<App> {
        val pm = ctx.packageManager
        val seen = mutableSetOf<String>()
        return listOf(Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER).flatMap { cat ->
            pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(cat), 0)
        }.filter { it.activityInfo.packageName != ctx.packageName && seen.add(it.activityInfo.packageName) }
            .map { App(it.activityInfo.packageName, it.loadLabel(pm).toString(), it.activityInfo.loadBanner(pm), it.loadIcon(pm)) }
            .sortedBy { it.label.lowercase() }
    }

    private fun start(ctx: Context, intent: Intent) =
        runCatching { ctx.startActivity(intent) }.isSuccess
}
