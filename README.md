# firetv-setup

Turning a Fire TV Edition television (Toshiba 50C350LU, Fire OS 7.7 / Android 9) into a fast, ad-light,
Apple TV–style home theater — without root.

- **[HANDOFF.md](HANDOFF.md)** — current state, key findings, and next steps. Start here.
- **[SETTINGS.md](SETTINGS.md)** — the current value of every setting; `./check.sh` verifies them live.
- **[ROLLBACK.md](ROLLBACK.md)** — every change made to the device, with the command to undo it.
- **[apps/homeguard](apps/homeguard)** — a ~30 KB accessibility service that sends the HOME button to a custom
  launcher (Projectivy) in ~250–800 ms instead of 1.4–5 s, by launching through an `AlarmManager` PendingIntent
  to bypass Android's post-HOME app-switch lock. Keeps Fire OS Settings reachable, and falls back to UsageStats
  polling if accessibility events stop arriving.
- `tv.sh`, `uifocus.py`, `move.sh` — ADB helpers for driving the TV UI; `logs/bench_home.sh` measures HOME latency.

Build HomeGuard (JDK 17, Android SDK 37):

```sh
cd apps && ./gradlew :homeguard:assembleRelease
```

Credit: the AlarmManager / `min_futurity=0` technique is from
[aaronjothish/fire-tv-fireos7-notes](https://github.com/aaronjothish/fire-tv-fireos7-notes).
