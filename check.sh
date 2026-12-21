#!/bin/bash
# Prints the current value of every ADB-readable setting documented in SETTINGS.md (no identifiers).
D=${D:-192.168.1.165:5555}
s(){ printf "  %-44s %s\n" "$1 $2" "$(adb -s $D shell settings get $1 $2 | tr -d '\r')"; }
echo "== Device";   printf "  %-44s %s\n" "Fire OS / build" "$(adb -s $D shell getprop ro.build.mktg.fireos | tr -d '\r') / $(adb -s $D shell getprop ro.build.display.id | tr -d '\r')"
echo "== HOME redirect (HomeGuard)"
s secure enabled_accessibility_services; s secure accessibility_enabled; s global alarm_manager_constants
printf "  %-44s %s\n" "deviceidle whitelist" "$(adb -s $D shell dumpsys deviceidle whitelist | grep -c homeguard) entry"
printf "  %-44s %s\n" "appops GET_USAGE_STATS" "$(adb -s $D shell cmd appops get dev.firetv.homeguard GET_USAGE_STATS | tr -d '\r')"
printf "  %-44s %s\n" "resumed activity" "$(adb -s $D shell dumpsys activity activities | grep -oE 'mResumedActivity.*u0 [^ ]+' | awk '{print $NF}')"
echo "== Privacy"
s secure settingsApp:deviceUsageData:value; s secure settingsApp:appUsageData:value; s secure advertisingIdApp:interestBasedAds:value; s secure limit_ad_tracking; s global com.amazon.tv.settings.featured_item_video_enabled
echo "== Network"; s global private_dns_mode; s global private_dns_specifier
echo "== UI / power"
s global window_animation_scale; s global transition_animation_scale; s global animator_duration_scale
s secure screensaver_components; s secure screensaver_enabled; s secure sleep_timeout; s system screen_off_timeout; s global heads_up_notifications_enabled
echo "== Audio (system-level)"; s global digital_audio_format; s global encoded_surround_output
echo "== Background-restricted apps"
for p in com.tubitv.ott tv.pluto.android tv.twitch.android.viewer com.peacock.peacockfiretv com.sling com.xfinity.cloudtvr.tenfoot com.cbs.ott com.hulu.plus com.disney.disneyplus com.apple.atve.amazon.appletv; do printf "  %-44s %s\n" $p "$(adb -s $D shell cmd appops get $p RUN_ANY_IN_BACKGROUND | tr -d '\r' | sed 's/RUN_ANY_IN_BACKGROUND: //')"; done
echo "== Compiler filter (speed = precompiled)"
adb -s $D shell dumpsys package dexopt | tr -d '\r' | awk '/^ *\[/{p=$1} /status=/{if (p ~ /projengmenu|smarttube|homeguard|netflix|hbonow|firebat|firetv.youtube/) {match($0,/status=[^]]+/); print "  " p " " substr($0,RSTART,RLENGTH); p=""}}'
echo "== Third-party packages"; adb -s $D shell pm list packages -3 | sed 's/package:/  /' | sort | tr -d '\r'
echo "== Disabled packages: $(adb -s $D shell pm list packages -d | wc -l | tr -d ' ')"
