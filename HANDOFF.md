# Fire TV setup — handoff

Status as of 2026-12-20. Goal: turn the living-room Fire TV into a fast, ad-light, Apple TV–style
("Liquid Glass") entertainment system, then build a custom Android TV app on it.
Current values of every setting: [`SETTINGS.md`](SETTINGS.md) (`./check.sh` verifies them live). Every change made to the device is in [`ROLLBACK.md`](ROLLBACK.md) with its undo command.

---

## 1. The device (important: it's a TV, not a stick)

| | |
|---|---|
| Hardware | **Toshiba 50C350LU** 4K Fire TV Edition (2022), build model `AFTHA004`, codename `hazel`. The owner calls it a "Fire TV Stick", but ADB is connected to the TV's built-in Fire OS. |
| OS | Fire OS **7.7.1.8** (build PS7718), Android 9 / API 28. 32-bit ARM only (`armeabi-v7a`), Amlogic SoC, 4 cores |
| RAM / storage | 2 GB RAM (~0.9 GB available at idle); /data 11 GB, ~5.7 GB free |
| Display | Panel modes 1080p60, 2160p50, 2160p60 — **no 24 Hz**, so frame-rate matching is impossible. HDR10, HLG, Dolby Vision supported. UI renders at 1080p. |
| Decoders (hardware) | AV1, VP9, HEVC, H.264, Dolby Vision |
| Network | Wi-Fi 5 GHz, −42 dBm, 780 Mbps link — not a bottleneck |
| Audio | Built-in TV speakers only (no soundbar) |
| Remote | Bluetooth "Amazon Fire TV Remote" (vendor 0171, product 0424). Keys include APP_1–4, LIVE_TV, RECENTS, SETTINGS, CH±, colour keys. Its `/dev/input/eventN` number changes across reboots — look it up with `adb shell getevent -pl`. |
| ADB | `192.168.1.165:5555` over Wi-Fi (already authorised). `adb connect 192.168.1.165:5555` after a reboot. |

Before this work started, 50 Amazon packages had already been disabled (ads/ACR, shop, sneakpeek, metrics,
recommendations, etc.) — see `audit/packages_disabled.txt`. Launcher is **Projectivy 4.74 (free)**, sideloaded.

---

## 2. Project layout (on the Mac, `~/firetv-setup`)

```
ROLLBACK.md        every device change + undo (23 entries)
HANDOFF.md         this file
backup/            settings_{global,secure,system}.txt snapshots taken before any change
audit/             packages, meminfo, display/SurfaceFlinger dumps from the initial audit
screenshots/       numbered screenshots of every step (before/after)
apks/              verified third-party APKs (SmartTube)
apps/              Gradle project for our own apps (currently just :homeguard)
logs/bench_home.sh measures HOME-press → launcher latency from the event log
logs/commons.py    Wikimedia Commons search helper (wallpaper research)
tv.sh              remote-control helper (see §6)
uifocus.py, move.sh  helpers for driving Projectivy menus
```

Toolchain installed via Homebrew: `openjdk@17`, `gradle`, `android-commandlinetools`
(SDK at `/opt/homebrew/share/android-commandlinetools`, platforms 35 + 37, build-tools 35/36/37).
Build with `JAVA_HOME=/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home ./gradlew :homeguard:assembleRelease`
from `apps/`. AGP 9.5.3, Kotlin 2.5.0 (versions current as of Dec 2026).

---

## 3. Key findings (the non-obvious stuff)

1. **The Amazon launcher cannot be replaced on Fire OS 7.7 without root.** `com.amazon.tv.launcher` is a
   protected package (can't disable/uninstall/suspend), `set-home-activity` is ignored, and HOME never reaches
   accessibility key filters. The only option is to *redirect after Amazon's home appears*.
2. **Why the stock Projectivy redirect was slow and flaky:** it uses a normal `startActivity`, which hits Android's
   post-HOME app-switch lock (~5 s). Measured 1.4–5 s, and sometimes Amazon's launcher re-took focus and stayed.
   Launching via an `AlarmManager` PendingIntent (sent by system_server) bypasses the lock **if**
   `alarm_manager_constants min_futurity=0`. Technique from github.com/aaronjothish/fire-tv-fireos7-notes.
3. **Fire OS Settings lives inside the Amazon launcher** (`android.settings.SETTINGS` → `CTSDummySettingsHandler` →
   Amazon home's Settings tab). Any redirector must exempt it or Settings becomes unreachable.
4. **Accessibility event delivery can silently stop** while the service stays bound (happened once; only a reboot
   fixed it; root cause not identified). Hence the UsageStats fallback in HomeGuard.
5. **ADB-injected keys don't pass through accessibility key filters**, and `input keyevent --longpress` is too short
   for Projectivy (it launches the app). A real long-press needs raw `sendevent` on the remote's input node.
6. This TV has **separate picture profiles for SDR and HDR**, and they're only editable during playback
   (long-press Home › Picture).
7. Projectivy free: **Custom search for Wikimedia wallpapers is disabled/greyed**, "Media file" (video wallpaper)
   is Premium, and **categories can't be reordered** in the UI (we worked around by moving apps between categories).

---

## 4. What's done

### Phase 1 — Audit ✅
Full audit captured in `audit/` and `backup/`; screenshots `00–03`.

### Phase 2 — Performance & launcher ✅ (one item parked)
- **HomeGuard** (`apps/homeguard`, package `dev.firetv.homeguard`) — our own ~30 KB accessibility service:
  - Watches for Amazon's home window → relaunches Projectivy via AlarmManager. **HOME → Projectivy now 250–785 ms**
    (was 1.4–5 s and sometimes failed). Survives reboot.
  - Exempts Fire OS Settings (detects entry via `com.amazon.tv.settings.v2`/quicksettings, then redirects again when
    focus lands on the launcher's "Home" nav tab, ignoring the first 1.5 s while Settings opens).
  - **Fallback:** polls UsageStats once a second (screen on only); if Amazon home is foreground and accessibility
    missed it, redirects and logs `fallback: accessibility missed Amazon home …` (Log.w, tag `HomeGuard`).
  - Config over adb: `am broadcast -n dev.firetv.homeguard/.ConfigReceiver -a dev.firetv.homeguard.CONFIG`
    with `--es target <pkg/.Activity>`, `--ez debug true|false`, `--es map "<keycode>=<package>"`, `--ei unmap <keycode>`.
  - Required device state: accessibility service enabled, `min_futurity=0`, deviceidle whitelist,
    `appops GET_USAGE_STATS allow` (all in ROLLBACK #10–16).
  - Projectivy's own accessibility service is **disabled** and its "Override current launcher" is OFF — don't
    re-enable them, they'll fight HomeGuard and block Fire OS Settings.
- Privacy toggles off (device/app usage data, interest-based ads), featured-video autoplay off.
- 15 non-favourite streaming apps background-restricted; window/transition animations 0.5×.
- **Private DNS → AdGuard DNS** (DoT). Verified ad/telemetry hosts blocked, normal hosts resolve.
- **Precompiled** (`compile -m speed`) the 8 main apps; SmartTube cold start ~15–20 % faster.
- Sports apps (ESPN, FOX Sports, NBA, NBC Sports, NFL) **uninstalled at the owner's request**.
- Deliberately *not* done: further Amazon debloat (remaining packages are input/Alexa/DRM/OTA), blocking OTA
  updates, rooting (no public exploit for PS7718; brick risk on a TV).
- **Parked:** remote button remapping. The code is still in `GuardService.kt` (`onKeyEvent` + key map), but
  `canRequestFilterKeyEvents` / `flagRequestFilterKeyEvents` were removed from `res/xml/guard_service.xml` while
  debugging, so it's inactive. Needs the owner to press APP_1–4 / LIVE_TV /
  RECENTS on the physical remote with debug on to see which keys reach the filter.

### Phase 3 — Visual redesign 🟡 mostly done
Apple TV / Liquid Glass direction (full ROLLBACK #22): no row titles or card labels; single floating row at 62 %
top margin over full-bleed photography; unselected rows at ~25 % opacity (frosted look); smaller, rounder cards
with drop-shadow focus (no glow/ripple); wallpaper = Wikimedia Commons "Landscapes", 5-min fade, slightly muted
and darkened, light shadow overlay. Screenshots `78_home_v1`, `98_home_v2`.

### Phase 4 — Playback ✅
- Picture: SDR **Dynamic → Movie**; HDR **Standard → Movie**, HDR noise reduction off (SDR keeps MPEG NR On /
  DNR Low for compressed streams). Warm 1, sharpness 0, dynamic backlight/local contrast/super-resolution off,
  HDR tone mapping on. Backlight still 100 — suggested 60–75 for night viewing (owner's call).
- Sound: Dialog Enhancer Mid, Volume Leveler Low, Virtualizer Atmos-only, mode Movie.
- No forced HDR exists for built-in apps; no 24 Hz mode, so AFR is pointless.

### Phase 5 — SmartTube 🟡 installed, half-configured
- **32.99 stable** (`org.smarttube.stable`, armeabi-v7a) from the official GitHub release; SHA-256 matched the
  release's VirusTotal hash; signer cert `109735aa…482a` matches 32.97s (post-Nov-2025-incident key). No old
  (compromised-era) SmartTube was ever on the device. Stock YouTube kept as fallback.
- SponsorBlock enabled; only **Sponsor → Only skip** set so far.

---

## 5. Open items / next steps (in recommended order)

1. ✅ **Done 2026-12-20** (ROLLBACK #24) — ~~**Finish the home row.** Reorder the first row to **YouTube TV, Netflix, HBO Max, Prime Video, YouTube**
   (currently HBO Max, YouTube, YouTube TV, Netflix, Prime Video). Long-press a card (real hold:
   `./tv.sh hold 1.5`) › Reorder. Rename that category from "Sports" to "Favorites" and delete the now-empty old
   "Favorites" category (it shows a stray "Manage apps" card below the row).~~
2. ✅ **Done 2026-12-20** except Google sign-in and the optional section cull — ~~**Finish SmartTube:** SponsorBlock — Intro/Interaction/Self-promo/Non-music → Only skip; Endcards/Preview/
   Interesting point/Filler → Do nothing. Player — allow AV1/VP9 up to 4K60 (hardware-decoded), AFR off.
   UI — hide Shorts and unneeded sections. Owner must sign in to their Google account themselves.~~
3. **Check HomeGuard health** after a day of real use:
   `adb logcat -d -s HomeGuard | grep fallback` — any hits mean accessibility missed events; investigate cause.
4. ✅ **Done 2026-12-21** — Aerial Views verified end-to-end: started by itself after 5 min idle, 4K HEVC on the HW decoder; TV sleeps at 30 min — ~~**Ambient mode (Phase 6):** recommended **Aerial Views** (open-source, streams Apple aerials, no local storage)
   from its official GitHub; set as screensaver via `settings put secure screensaver_components …`
   (current: `com.amazon.ftv.screensaver/.app.services.ScreensaverService`).~~ Aerial Views runs; remaining: set `screen_off_timeout` < `sleep_timeout` (see SETTINGS.md). Paintings / pixel-art / photography collections aren't in its built-in sources; add later through "Custom feeds" or the Phase 7 app. Its "Projectivy Integration" can feed these videos to Projectivy live wallpapers (needs Premium).
5. Optional: turn off Live TV channel sync for Tubi/Pluto/Sling/Peacock (Settings › Live TV).
6. 🟡 **Matinée (Phase 7) — v0.5 is the home screen** (ROLLBACK #29). Module `apps/matinee` (plain Views on a
   1280×720 virtual stage, not Compose). Dev build `com.matinee.tv.dev`; the owner's original `com.matinee.tv` v0.4
   stays installed. Build: `cd apps && JAVA_HOME=/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home ./gradlew :matinee:assembleDebug`.
   - Catalog: `apps/matinee/tools/build_catalog.py` looks up each watchlist film (title + year only) on JustWatch's public
     GraphQL → `src/main/assets/catalog.json` (378 films, 370 posters, offers + deep links). The 378-film list and
     household names live in `private-assets/` (gitignored; copy from ~/Desktop/Matinee-Dev). Re-run the script to refresh availability.
   - Images come from images.justwatch.com at runtime, cached in memory (24 MB) and on disk (≤120 MB, `cacheDir/img`).
   - Deep links verified: Prime Video (detail page), HBO Max (profile picker, then the film). **Netflix unverified** —
     its screen is FLAG_SECURE, so the owner has to look. YouTube TV has no film links: it opens the app.
   - Sports page (v0.6): ESPN public scoreboards (no key) for NBA (7 days), NFL (this + next week), ranked college
     basketball (today/tomorrow) and the household teams' schedules; full ESPN logos (500-dark via the combiner),
     team colours. Networks map to apps in `Sports.serviceFor` (YouTube TV base channels, Prime Video, Netflix, HBO Max).
     Overlapping Sunday CBS/Fox NFL games are flagged regional. Today refreshes every minute while the page is open, later days every 30 min.
   - Cinema (v0.7): filter bar (Where — default "Free tonight", i.e. included or free with ads; Genre (multi),
     Era, Length, Letterboxd rating, Language (multi, incl. "Not English"), Search by title or director, Clear) with
     side panels that show live counts; "Help us pick" (mood → time → subtitles → 3 suggestions); Best match = both
     lists, then Letterboxd rating. Paid (rent/buy) offers are hidden app-wide by the owner's request.
   - Catalog now also has Letterboxd rating, primary language, countries and director (public film pages, cached in
     tools/.cache/letterboxd.json). `build_catalog.py ... --refresh` re-checks JustWatch availability for every film.
   - On-device availability refresh (`Availability.kt`): every 3 days, ~10 batched JustWatch requests by public title
     ID → filesDir/availability.json, laid over the bundled catalog. Service mapping is prefix-based (catches
     "with Ads" variants); keep `Availability.serviceFor` and `service_for` in build_catalog.py in step.
   - Spotify Listening Room works (notification access granted, ROLLBACK #30): art, title/artist/album, progress, album-tinted background.
   - Remaining (as of 2026-12-21, 2 AM):
     1. Owner to check "Play on Netflix" lands on the film page (FLAG_SECURE — can't screenshot). Try Ad Astra.
     2. Owner: which of Peacock / Paramount+ / Hulu / Disney+ / Sling are paid for? If any, add to
        `Sports.serviceFor` (e.g. NBA on Peacock, CBS games on Paramount+) and to the film services.
     3. NBCSN: unknown whether YouTube TV carries it (Knicks games); currently shown as "may not be on your services".
     4. Cinema: final look at the darker "Help us pick" overlay was not screenshotted before handoff; check
        `Something scary` → English only flow. Verify the first on-device availability refresh ran
        (`adb shell run-as com.matinee.tv.dev ls -l files/`).
     5. 4 films are on HBO Max only via the Amazon channel per JustWatch (Sing Sing, The Lighthouse, Girls Trip,
        Freaky Tales) — counted as not on services; they may in fact be in the HBO Max app.
     6. After a day of real use: HomeGuard health check (`adb logcat -d -s HomeGuard | grep fallback`) BEFORE any bench_home run.
     7. Optional: Live TV channel sync off; identify the idle ADB peer 192.168.1.222.

### Needs the owner (can't be done remotely)
- Sign in at **amazon.com/privacyprefs** to opt out of cross-context behavioural ads.
- Press remote buttons (APP_1–4, LIVE_TV, RECENTS) once for the remap test.
- Decide on **Projectivy Premium** (~$7.50 one-time): unlocks video wallpapers (real Apple-style aerials as the
  home background), custom Wikimedia search, icon packs, themes. Not purchased.
- Google sign-in inside SmartTube; any account logins.

---

## 6. Working with the TV — tips & gotchas

- `./tv.sh key up down left right ok back home menu settings` (or `KEYCODE_*`); `./tv.sh shot NAME [width]`
  saves a screenshot to `screenshots/NAME.png`; `./tv.sh ui` / `./tv.sh find "Label"` dump the UI via
  `uiautomator` and press down until that label is focused; `./tv.sh hold [secs]` = real long-press on OK.
  `hold` now finds the remote's `/dev/input/eventN` by name (it moved event7 → event8 after a reboot).
- **Projectivy menu navigation:** send D-pad keys with `KD=1.0` (≥1 s apart). At the default 0.6 s, focus
  stalled on **Uninstall** in the app long-press menu. In that menu, Reorder is 4× UP from "App settings" (wraps).
  Text fields: `input text` fills the field, then press Back once to open the Fire keyboard and choose **Next** to save.
- **Timeouts:** `secure sleep_timeout` puts the TV to SLEEP (screen off), not the screensaver. To test the screensaver, lower
  `system screen_off_timeout` (e.g. 60000) and keep `sleep_timeout` larger; `service call dreams 1` and Somnambulator don't work here.
- SmartTube is abandoned at the owner's request (left installed, configured as in SETTINGS.md); don't spend more time on it.
- SmartTube option dialogs: keyboard focus does **not** start on the selected radio — read `checked="true"` from a
  `uiautomator dump` instead of trusting focus. `uiautomator` also lags panel animations; trust screenshots if they disagree.
- `logs/bench_home.sh` runs `logcat -c` — do the `grep fallback` HomeGuard health check **before** benchmarking.
- Possible (unconfirmed) link: the accessibility stall in §3.4 happened during heavy `uiautomator dump` use.
  A single dump didn't reproduce it, but prefer screenshots when you can, and re-test HOME after menu automation.
- Opening Fire OS Settings: Projectivy ⚙ › Android settings (HomeGuard keeps it open). Don't remove HomeGuard's
  Settings exemption.
- Picture settings: start any video, then `adb shell input keyevent --longpress 3` › Picture. Watch out: the
  picker lists stay open after selecting, and the panel times out after ~10 s of inactivity.
- After rebuilding HomeGuard, re-enable it cleanly:
  `settings put secure enabled_accessibility_services '""'` then set it to
  `dev.firetv.homeguard/dev.firetv.homeguard.GuardService`, and re-run `./logs/bench_home.sh 3`.
- Owner preferences learned: act rather than over-explore menus; minimal, cinematic, Apple TV look; don't
  screenshot-verify every app unless needed; ask before purchases, sign-ins, or uninstalls.
