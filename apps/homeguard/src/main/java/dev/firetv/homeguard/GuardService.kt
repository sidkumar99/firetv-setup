package dev.firetv.homeguard

import android.accessibilityservice.AccessibilityService
import android.app.AlarmManager
import android.app.PendingIntent
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent

/**
 * Fire OS 7 will not let the HOME key reach a third-party launcher, so this service
 * redirects after the fact: when Amazon's home window comes to the front, it starts the
 * target launcher.
 *
 * The launch goes through an AlarmManager PendingIntent rather than startActivity().
 * Alarms are delivered by system_server, which is exempt from Android's post-HOME
 * app-switch lock (APP_SWITCH_DELAY_TIME, ~5 s). This only helps when
 * `alarm_manager_constants min_futurity=0` is set; otherwise alarms are deferred.
 *
 * Accessibility event delivery on Fire OS 7 occasionally stops while the service stays
 * bound, so a UsageStats poll (screen on only, once a second) acts as a fallback detector.
 *
 * It can also remap remote buttons that Fire OS lets through to accessibility key
 * filters: a mapped key launches an app instead; unmapped keys pass through untouched.
 */
class GuardService : AccessibilityService() {

    private val handler = Handler(Looper.getMainLooper())
    private var foregroundPkg: String? = null
    private var attempts = 0

    /** Set when the user deliberately opens Fire OS Settings, which lives inside Amazon's launcher. */
    private var settingsUntil = 0L
    private var settingsEnteredAt = 0L

    /** Wall-clock time of the last redirect, to avoid the poll re-handling the same foreground event. */
    private var lastRedirectWall = 0L
    private var lastA11yWindowEventWall = 0L

    private val poll = object : Runnable {
        override fun run() {
            if ((getSystemService(Context.POWER_SERVICE) as PowerManager).isInteractive) checkUsageStats()
            handler.postDelayed(this, POLL_MS)
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        val pkg = event.packageName?.toString() ?: return
        if (event.eventType == AccessibilityEvent.TYPE_VIEW_FOCUSED) {
            if (pkg !in AMAZON_HOME_PACKAGES) return
            if (Config.debug(this)) Log.i(TAG, "focus cls=${event.className} desc=${event.contentDescription}")
            // HOME pressed while in Fire OS Settings fires no window change (same activity), but focus
            // jumps to the launcher's "Home" nav tab. Treat that as leaving Settings.
            val now = SystemClock.elapsedRealtime()
            // While Settings is still opening, the launcher may restore focus to the Home tab first.
            val settled = now - settingsEnteredAt > SETTINGS_SETTLE_MS
            if (event.contentDescription == HOME_TAB_DESCRIPTION && now < settingsUntil && settled) {
                settingsUntil = 0
                attempts = 0
                redirect("left Settings")
            }
            return
        }
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val cls = event.className?.toString().orEmpty()
        val now = SystemClock.elapsedRealtime()
        if (Config.debug(this)) Log.i(TAG, "window pkg=$pkg cls=$cls")
        lastA11yWindowEventWall = System.currentTimeMillis()

        // Transient overlays (volume, Alexa, toasts) report their own package; ignore system UI noise.
        if (pkg in IGNORED_PACKAGES) return

        if (pkg in SETTINGS_ENTRY_PACKAGES || cls in SETTINGS_ENTRY_CLASSES) {
            settingsUntil = now + SETTINGS_ENTRY_GRACE_MS
            settingsEnteredAt = now
        }

        val previous = foregroundPkg
        foregroundPkg = pkg

        if (pkg !in AMAZON_HOME_PACKAGES) {
            attempts = 0
            if (pkg != previous && pkg != Config.target(this).packageName) settingsUntil = minOf(settingsUntil, now + SETTINGS_ENTRY_GRACE_MS)
            return
        }

        if (now < settingsUntil) {
            // The user is in Fire OS Settings: keep them there for as long as they stay inside the launcher.
            settingsUntil = now + SETTINGS_STAY_MS
            Log.i(TAG, "Amazon launcher shown for Settings; not redirecting")
            return
        }
        redirect("window $cls")
    }

    private fun redirect(reason: String) {
        if (attempts >= MAX_ATTEMPTS) {
            Log.w(TAG, "giving up after $attempts attempts")
            return
        }
        attempts++
        lastRedirectWall = System.currentTimeMillis()
        val target = Config.target(this)
        Log.i(TAG, "redirect #$attempts → ${target.flattenToShortString()} ($reason)")

        launchViaAlarm(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).setComponent(target), requestCode = 0)

        // Amazon's launcher sometimes re-asserts itself after finishing its own startup;
        // check back and fire again if it still owns the screen.
        handler.removeCallbacks(recheck)
        handler.postDelayed(recheck, RECHECK_MS)
    }

    private val recheck = Runnable {
        if (foregroundPkg in AMAZON_HOME_PACKAGES && SystemClock.elapsedRealtime() >= settingsUntil) {
            redirect("still on Amazon home")
        }
    }

    /** Fallback: find the most recent foreground activity from UsageStats and redirect if it is Amazon's home. */
    private fun checkUsageStats() {
        val usm = getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
        val now = System.currentTimeMillis()
        val events = usm.queryEvents(now - POLL_WINDOW_MS, now)
        val e = UsageEvents.Event()
        var lastPkg: String? = null
        var lastAt = 0L
        var settingsAt = 0L
        while (events.hasNextEvent()) {
            events.getNextEvent(e)
            if (e.eventType != UsageEvents.Event.MOVE_TO_FOREGROUND) continue
            if (e.packageName in SETTINGS_ENTRY_PACKAGES) settingsAt = e.timeStamp
            lastPkg = e.packageName
            lastAt = e.timeStamp
        }
        if (lastPkg !in AMAZON_HOME_PACKAGES || lastAt <= lastRedirectWall) return
        if (lastAt - settingsAt < SETTINGS_ENTRY_GRACE_MS) return // opened via Settings
        if (SystemClock.elapsedRealtime() < settingsUntil) return
        // Give the accessibility path its normal chance first.
        if (now - lastAt < FALLBACK_DELAY_MS) return
        Log.w(TAG, "fallback: accessibility missed Amazon home (last a11y window event ${(now - lastA11yWindowEventWall) / 1000}s ago)")
        foregroundPkg = lastPkg
        attempts = 0
        redirect("usage-stats fallback")
    }

    private fun launchViaAlarm(intent: Intent, requestCode: Int) {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        val pending = PendingIntent.getActivity(
            this, requestCode, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val alarms = getSystemService(Context.ALARM_SERVICE) as AlarmManager
        alarms.setExact(AlarmManager.ELAPSED_REALTIME, SystemClock.elapsedRealtime(), pending)
    }

    override fun onKeyEvent(event: KeyEvent): Boolean {
        if (Config.debug(this)) Log.i(TAG, "key ${KeyEvent.keyCodeToString(event.keyCode)} (${event.keyCode}) scan=${event.scanCode} action=${event.action}")
        val pkg = Config.keyMapping(this, event.keyCode) ?: return false
        // Consume both halves of the press so the original action never fires.
        if (event.action == KeyEvent.ACTION_UP && event.repeatCount == 0) {
            val launch = packageManager.getLeanbackLaunchIntentForPackage(pkg)
                ?: packageManager.getLaunchIntentForPackage(pkg)
            if (launch == null) {
                Log.w(TAG, "mapped key ${event.keyCode} → $pkg, but it has no launch intent")
            } else {
                Log.i(TAG, "key ${event.keyCode} → $pkg")
                launchViaAlarm(launch, requestCode = event.keyCode)
            }
        }
        return true
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    override fun onServiceConnected() {
        Log.i(TAG, "connected; target=${Config.target(this).flattenToShortString()}")
        handler.removeCallbacks(poll)
        handler.post(poll)
    }

    companion object {
        const val TAG = "HomeGuard"
        private const val MAX_ATTEMPTS = 4
        private const val RECHECK_MS = 900L
        private const val POLL_MS = 1_000L
        private const val POLL_WINDOW_MS = 4_000L
        private const val FALLBACK_DELAY_MS = 600L
        private const val SETTINGS_ENTRY_GRACE_MS = 3_000L
        private const val SETTINGS_SETTLE_MS = 1_500L
        private const val SETTINGS_STAY_MS = 10 * 60_000L

        private const val HOME_TAB_DESCRIPTION = "Home"

        val AMAZON_HOME_PACKAGES = setOf("com.amazon.tv.launcher", "com.amazon.firehomestarter")

        /** Things that open Fire OS Settings just before Amazon's launcher appears. */
        val SETTINGS_ENTRY_PACKAGES = setOf("com.amazon.tv.settings.v2", "com.amazon.tv.quicksettings.ui")
        val SETTINGS_ENTRY_CLASSES = setOf("com.amazon.tv.settings.v2.compliance.CTSDummySettingsHandler")

        val IGNORED_PACKAGES = setOf("com.android.systemui", "android", "com.amazon.vizzini", "com.amazon.tv.ime")
    }
}

object Config {
    private const val PREFS = "config"
    val DEFAULT_TARGET = ComponentName("com.spocky.projengmenu", "com.spocky.projengmenu.ui.home.MainActivity")

    fun target(ctx: Context): ComponentName =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("target", null)
            ?.let(ComponentName::unflattenFromString) ?: DEFAULT_TARGET

    fun debug(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("debug", false)

    /** Package launched by a remapped remote key, or null to let the key through. */
    fun keyMapping(ctx: Context, keyCode: Int): String? =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("key_$keyCode", null)

    /** [map] is "keyCode=package"; [unmap] is a key code. */
    fun update(ctx: Context, target: String?, debug: Boolean?, map: String? = null, unmap: Int? = null) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().apply {
            target?.let { putString("target", it) }
            debug?.let { putBoolean("debug", it) }
            map?.split('=', limit = 2)?.takeIf { it.size == 2 }?.let { (code, pkg) -> putString("key_${code.trim()}", pkg.trim()) }
            unmap?.let { remove("key_$it") }
        }.apply()
    }
}
