# Current settings — reference

The complete current configuration of the TV as of 2026-12-20, so nobody has to re-audit it.
**Run `./check.sh`** to confirm the ADB-readable values live (takes ~10 s). Settings that only exist in a UI
(picture, sound, Projectivy, SmartTube) are listed here with where to find them. Change history and undo
commands are in [ROLLBACK.md](ROLLBACK.md).

Legend: **bold** = changed by us · *(default)* = factory/pre-existing value, deliberately left alone.

---

## Device facts (fixed — no need to re-check)

| | |
|---|---|
| Model | Toshiba 50C350LU Fire TV Edition (2022), `AFTHA004` / `hazel` |
| OS | Fire OS 7.7.1.8, build PS7718 — Android 9 / API 28, 32-bit ARM (`armeabi-v7a`) |
| Memory / storage | 2 GB RAM; /data 11 GB (~5.7 GB free) |
| Panel modes | 1080p60, 2160p50, 2160p60 (active: 2160p60). **No 24 Hz** → frame-rate matching impossible |
| HDR | Dolby Vision, HDR10, HLG (native — built-in apps only switch to HDR for HDR content) |
| HW decoders | AV1, VP9, HEVC, H.264, Dolby Vision |
| Wi-Fi | 5 GHz, ≈ −42 dBm, 780 Mbps link |
| Remote | Bluetooth (vendor 0171 / product 0424): APP_1–4, LIVE_TV, RECENTS, SETTINGS, CH±, colour keys |
| ADB | `192.168.1.165:5555` (Wi-Fi, authorised) |

---

## Home button / launcher

| Setting | Value |
|---|---|
| Launcher | **Matinée v0.5** (`com.matinee.tv.dev`, built from apps/matinee); Projectivy 4.74 (free) kept as fallback |
| Real HOME activity | Amazon `com.amazon.tv.launcher` *(protected — cannot be changed without root)* |
| Accessibility services | **`dev.firetv.homeguard/dev.firetv.homeguard.GuardService` only** (Projectivy's own service disabled) |
| `global alarm_manager_constants` | **`min_futurity=0`** (required for HomeGuard's fast path) |
| Deviceidle whitelist | **`dev.firetv.homeguard`** |
| AppOps `GET_USAGE_STATS` (HomeGuard) | **allow** (fallback detector) |
| HomeGuard config | target **`com.matinee.tv.dev/com.matinee.tv.MainActivity`** (was Projectivy; ROLLBACK #29), debug **off**, no key remaps |
| Fire OS Settings access | Matinée › Apps row › Settings, or Apps page › Fire TV Settings (HomeGuard lets it stay open); Projectivy also reachable from both |
| Result | HOME → Matinée Home in ~350–710 ms (bench_home, 2026-12-21) |

## Privacy & ads

| Setting (Settings › Preferences › Privacy) | Value |
|---|---|
| Automatic Content Recognition | Off *(was already off)* |
| Device Usage Data | **Off** |
| Collect App & OTA Usage Data | **Off** |
| Interest-based Ads | **Off** (`limit_ad_tracking=1`) |
| Your Ads Privacy Choices (cross-context ads) | **Not set** — needs owner sign-in at amazon.com/privacyprefs |
| Featured Content › Video autoplay | **Off** (audio autoplay greyed out with it) |
| Private DNS | **`hostname` → `dns.adguard-dns.com`** (DNS-over-TLS ad/tracker blocking) |
| Disabled Amazon packages | 50 *(all pre-existing — list in `audit/packages_disabled.txt`)* |

## Picture (Display & Sounds › Picture — editable only during playback: long-press Home › Picture)

| | SDR ("Apps & Video") | HDR ("Apps & Video – HDR") |
|---|---|---|
| Picture Mode | **Movie** (was Dynamic) | **Movie** (was Standard) |
| Backlight | 100 *(default — 60–75 suggested at night)* | 100 |
| Contrast / Brightness / Color / Tint | 83 / 0 / 0 / 0 | 90 / 0 / 0 / 0 |
| Sharpness | 0 | 0 |
| Color temperature | Warm 1 | Warm 1 |
| Dynamic Backlight / Local Contrast / Super Resolution | Off / Off / Off | Off / Off / Off |
| Dynamic Contrast | Off | — |
| HDR Tone Mapping | — | On |
| MPEG Noise Reduction | On *(kept for compressed SDR)* | **Off** |
| Dynamic Noise Reduction | Low *(kept)* | **Off** |
| Game Mode (ALLM) | On (auto) | On (auto) |

HDMI inputs and Composite have their own (untouched) picture profiles.

## Sound (Display & Sounds › Sound)

| Setting | Value |
|---|---|
| Sound Mode | Movie *(default)*; Bass / Treble / Balance 0 |
| Dialog Enhancer | **Mid** (was High) |
| Volume Leveler | **Low** (was Off) |
| Speaker Virtualizer | **On – Dolby Atmos content** (was On – All content) |
| `digital_audio_format` / `encoded_surround_output` | 2 / 0 *(default — TV speakers, no passthrough)* |

## System UI, power, performance

| Setting | Value |
|---|---|
| `window_animation_scale` / `transition_animation_scale` | **0.5** / **0.5** |
| `animator_duration_scale` | default (1.0) — kept so Projectivy motion stays smooth |
| Screensaver | **Aerial Views 1.9.1** (`com.neilturner.aerialviews/.ui.screensaver.DreamActivity`, both `screensaver_components` and `screensaver_default_component`). Sources: Apple (139 videos, **4K HEVC SDR**) + Amazon ambient (85 videos: space, beach, nature, city, sea, **4K HEVC**). Streams, no local storage |
| Timeouts | **5 min → screensaver, 30 min → TV sleeps.** `system screen_off_timeout` **300000** (+ `secure contextual_screen_off_timeout` **300000**) = when the screensaver starts (Android "nap"); `secure sleep_timeout` **1800000** = when the TV sleeps. Keep sleep > screen-off, or the TV naps and sleeps at once and the screensaver never shows |
| Heads-up notifications | On *(default — candidate to turn off)* |
| Background-restricted (`RUN_ANY_IN_BACKGROUND ignore`) | **Tubi, Pluto, Twitch, Peacock, Sling, Xfinity, Paramount+, Hulu, Disney+, Apple TV** |
| Unrestricted | Netflix, HBO Max, Prime Video, YouTube, YouTube TV, Spotify, SmartTube, Projectivy |
| Precompiled (`compile -m speed`) | **Projectivy, SmartTube, HomeGuard, Netflix, HBO Max, Prime Video, YouTube, YouTube TV** — app updates revert this |
| Not yet checked | Power Controls › Quick Start, Live TV source sync, Notification settings |

## Installed third-party apps

Netflix, HBO Max, Prime Video (built-in `com.amazon.firebat`), YouTube, YouTube TV, Hulu, Disney+, Peacock,
Paramount+, Apple TV, Sling, Xfinity, Tubi, Pluto, Twitch, Spotify, **Projectivy**, **SmartTube 32.99**,
**HomeGuard**. Uninstalled by request: ESPN, FOX Sports, NBA, NBC Sports, NFL.

---

## Projectivy (⚙ › Projectivy settings) — no export in the free version

| Area | Setting | Value |
|---|---|---|
| General | Override current launcher | **Off** (HomeGuard replaces it — keep off) |
| | Enable channels | **Off** (faster startup, no recommendation rows) |
| | Anonymous usage / crash reports | **Off / Off** |
| | Check for updates | On |
| Categories | Show title | **Off** |
| | Keep focused category position fixed | On |
| | Hide rows above selection | **On** |
| | Unselected rows opacity | **~25 %** |
| | Top margin | **62 %** |
| Cards | Show title | **Off** |
| | Rounded corners / size / spacing | **+3 / −2 / +2 steps** from default |
| | Ripple effect | **Off** |
| | Focused card effect | **Drop shadow** (was Glow + Pulse), glow size reduced |
| | TV / mobile card aspect | 16:9 / 1:1 |
| Wallpaper | Source | Wikimedia Commons › **Landscapes** (custom search is greyed out in free) |
| | Image transition | **Fade** (was Zoom) |
| | Update frequency | **5:00 min** (was ~1 min) |
| | Picture adjustment | Saturation −1 step, contrast +1 step, **brightness −15**, shadow overlay +5 steps, blur 0 |
| Categories (content) | Row 1 **"Favorites"** (renamed from "Sports") | **YouTube TV, Netflix, HBO Max, Prime Video, YouTube** |
| | Old empty "Favorites" category | **Deleted** (no more stray "Manage apps" card) |
| | Other categories | Inputs, TV Apps, Mobile Apps, Settings, Display *(auto)* |

Premium-only (not purchased): video / custom media wallpaper, custom Wikimedia search, icon packs, themes, fonts.

## SmartTube (side menu › Settings)

| Setting | Value |
|---|---|
| Version / package | 32.99 stable, `org.smarttube.stable` (official GitHub; hash + signer verified) |
| SponsorBlock | Enabled. **Only skip:** Sponsor, Intro, Interaction reminder, Self-promotion, Non-music. **Do nothing:** Endcards, Preview/recap, Interesting point, Filler |
| Player › Video presets | **(4K) 2160p 60fps av01+hdr** (was Disabled/auto). Verified HW AV1 decode at 3840×2160 (25 fps test video; 4K60 not yet stress-tested) |
| Auto Frame Rate | Off *(default — no 24 Hz panel mode)* |
| General › Set-up sections | **Shorts off**; Home, Kids, Sports, LIVE, Gaming, News, Music, Channels, Subscriptions, History, Playlists, My videos on; Notifications, Trending off *(defaults)* |
| General › Hide content | **Hide shorts everywhere ON** (Hide shorts from Subscriptions was already on) |
| Account | Not signed in (owner must do it) |
