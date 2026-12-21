# Fire TV rollback log — Toshiba 50C350LU (AFTHA004, Fire OS 7.7.1.8)

Every change made to the TV, newest at the bottom, with the exact command to undo it.
Baseline backups (taken 2026-12-20 before any change): `backup/settings_{global,secure,system}.txt`,
`audit/packages_*.txt` (50 packages were ALREADY disabled before this session — see audit/packages_disabled.txt).

Device: `D=192.168.1.165:5555` — all undo commands are `adb -s $D shell <cmd>`.

| # | Change | Undo |
|---|--------|------|
| 1 | Privacy: Device Usage Data OFF (Settings › Preferences › Privacy, via UI) | Same screen → turn ON |
| 2 | Privacy: Collect App & OTA Usage Data OFF (UI) | Same screen → turn ON |
| 3 | Privacy: Interest-based Ads OFF (UI) | Same screen → turn ON |
| 4 | Featured Content: Video Autoplay OFF (audio autoplay greys out with it) | Settings › Preferences › Featured Content → ON |
| 5 | Sound › Advanced: Dialog Enhancer High → **Mid** | Set back to High |
| 6 | Sound › Advanced: Volume Leveler Off → **Low** | Set back to Off |
| 7 | Sound › Advanced: Speaker Virtualizer On-All content → **On-Dolby Atmos content** | Set back to On-All content |
| 8 | Background restricted (appops RUN_ANY_IN_BACKGROUND ignore): com.tubitv.ott tv.pluto.android tv.twitch.android.viewer com.peacock.peacockfiretv com.sling com.xfinity.cloudtvr.tenfoot com.cbs.ott com.hulu.plus com.disney.disneyplus com.apple.atve.amazon.appletv com.foxsports.videogo com.nbcuni.com.nbcsports.liveextra.firetv com.espn.gtv com.nbaimd.gametime.nba2011.amazon com.gotv.nflgamecenter.us.lite | `for p in <list>; do cmd appops set $p RUN_ANY_IN_BACKGROUND allow; done` |
| 9 | window_animation_scale & transition_animation_scale 1.0 → 0.5 (animator_duration_scale untouched so Projectivy motion stays smooth) | `settings put global window_animation_scale 1.0; settings put global transition_animation_scale 1.0` |
| 10 | Installed **HomeGuard** (dev.firetv.homeguard, our own 30 KB APK, source in apps/homeguard) | `pm uninstall dev.firetv.homeguard` |
| 11 | `settings put global alarm_manager_constants min_futurity=0` (was unset/null) | `settings delete global alarm_manager_constants` |
| 12 | `dumpsys deviceidle whitelist +dev.firetv.homeguard` | `dumpsys deviceidle whitelist -dev.firetv.homeguard` |
| 13 | Accessibility: Projectivy's override service replaced by HomeGuard (was `com.spocky.projengmenu/com.spocky.projengmenu.services.ProjectivyAccessibilityService`) | `settings put secure enabled_accessibility_services com.spocky.projengmenu/com.spocky.projengmenu.services.ProjectivyAccessibilityService` |
| 14 | HomeGuard v0.1 adds opt-in remote key remaps (none configured). Verified: survives reboot, HOME→Projectivy 250–785 ms (was 1.4–5 s, sometimes stuck on Amazon), Fire OS Settings reachable via Projectivy ⚙ › Android settings | — |
| 15 | Uninstalled at user request: ESPN (com.espn.gtv), FOX Sports (com.foxsports.videogo), NBA (com.nbaimd.gametime.nba2011.amazon), NBC Sports (com.nbcuni.com.nbcsports.liveextra.firetv), NFL (com.gotv.nflgamecenter.us.lite) | Reinstall from the Amazon Appstore |
| 16 | HomeGuard: UsageStats fallback detector; `appops set dev.firetv.homeguard GET_USAGE_STATS allow`. Key-filter flag removed (remaps parked until tested with physical remote) | `appops set dev.firetv.homeguard GET_USAGE_STATS default` |
| 17 | Picture › Apps & Video (SDR): Picture Mode **Dynamic → Movie** (long-press Home during playback › Picture) | Same menu → Dynamic |
| 18 | Picture › Apps & Video – HDR: Picture Mode **Standard → Movie**; Advanced: MPEG Noise Reduction On → **Off**, Dynamic Noise Reduction Low → **Off** | Same menu → Standard / On / Low |
| 19 | Private DNS (DNS-over-TLS) → AdGuard DNS: `settings put global private_dns_mode hostname; settings put global private_dns_specifier dns.adguard-dns.com` (both were unset) | `settings delete global private_dns_mode; settings delete global private_dns_specifier` |
| 20 | Installed SmartTube 32.99 stable (org.smarttube.stable) from github.com/yuliskov/SmartTube release 32.99s; SHA-256 56b88d0f…dd14 matches release notes; signer cert SHA-256 109735aa…482a (same as 32.97s) | `pm uninstall org.smarttube.stable` |
| 21 | `cmd package compile -m speed -f` for com.spocky.projengmenu org.smarttube.stable dev.firetv.homeguard com.netflix.ninja com.hbo.hbonow com.amazon.firebat com.amazon.firetv.youtube com.amazon.firetv.youtube.tv (+~300 MB) | `cmd package compile --reset <pkg>` for each |
| 22 | Projectivy (in-app, via UI): General › Override current launcher **OFF** (HomeGuard does it), Enable channels **OFF**, anonymous usage + crash reports **OFF**. Appearance › Categories: row titles OFF, hide rows above selection ON, unselected rows opacity ~25%, top margin 62%. Cards: titles OFF, rounder (+3), smaller (−2), spacing +2, ripple OFF, focused effect Glow/Pulse → **Drop shadow**, glow size reduced. Wallpaper: Wikimedia Commons › Landscapes, transition Zoom → **Fade**, update every **5:00**, picture adjust saturation −, contrast +, brightness −15, shadow overlay ~5 steps. Categories: the 5 streaming apps moved into the first category (still named "Sports"); Spotify removed from Favorites; old "Favorites" category now empty | Revert in Projectivy ⚙ › Projectivy settings / Edit categories (no file backup — free version) |
| 23 | SmartTube › SponsorBlock › Choose action › Sponsor: Skip with notification → **Only skip** (other categories still default) | Same menu |
| 24 | Tested `activity_manager_constants max_cached_processes=16` vs default 32 (logs/memtest_*.txt): no measurable gain → **reverted** (setting deleted) | — |
| 25 | Projectivy categories (UI): row 1 reordered HBO Max, YouTube, YouTube TV, Netflix, Prime Video → **YouTube TV, Netflix, HBO Max, Prime Video, YouTube** (long-press card › Reorder); empty "Favorites" category **deleted** (Menu › Edit categories › Favorites › Delete); row-1 category renamed **"Sports" → "Favorites"** | Long-press › Reorder back; Edit categories › New category "Favorites"; rename back to "Sports" |
| 26 | SmartTube › SponsorBlock › Choose action (all were Skip with notification except Filler = Do nothing): Intro, Interaction reminder, Self-promotion, Non-music → **Only skip**; Endcards, Preview, Interesting point → **Do nothing** (Sponsor already Only skip, Filler already Do nothing). Player › Video presets Disabled → **(4K) 2160p 60fps av01+hdr** (verified: OMX.amlogic.av1 HW decoder, 3840×2160, smooth). General › Set-up sections: **Shorts unticked**; General › Hide content: **Hide shorts everywhere ON**. AFR checked: off (unchanged) | Same menus; Video presets → Disabled; re-tick Shorts section; untick Hide shorts everywhere |
