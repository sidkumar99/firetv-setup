#!/bin/bash
# Memory-pressure benchmark: app tour (x2) launch times + Projectivy jank + swap. Usage: memtest.sh LABEL
D=${D:-192.168.1.165:5555}; L=${1:-run}
APPS="com.netflix.ninja com.hbo.hbonow com.amazon.firetv.youtube org.smarttube.stable com.amazon.firetv.youtube.tv com.amazon.firebat"
comp(){ adb -s $D shell cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.LEANBACK_LAUNCHER $1 | tail -1 | tr -d '\r'; }
declare -A C; for p in $APPS; do C[$p]=$(comp $p); done
mem(){ adb -s $D shell cat /proc/meminfo | awk '/MemAvailable|SwapTotal|SwapFree/{v[$1]=$2} END{printf "avail=%dMB swap_used=%dMB", v["MemAvailable:"]/1024, (v["SwapTotal:"]-v["SwapFree:"])/1024}'; }
echo "[$L] start: $(mem) cached=$(adb -s $D shell dumpsys activity processes | grep -cE 'Proc #.*cch')"
for round in 1 2; do
  out=""; tot=0; cold=0
  for p in $APPS; do
    pre=$(adb -s $D shell pidof $p | tr -d '\r'); s=W; [ -z "$pre" ] && s=COLD
    r=$(adb -s $D shell am start -W -n ${C[$p]} 2>/dev/null | tr -d '\r')
    t=$(echo "$r" | awk '/TotalTime/{print $2}')
    [ "$s" = COLD ] && cold=$((cold+1)); tot=$((tot+${t:-0})); out="$out ${p##*.}:${t}${s:0:1}"
    sleep 6
  done
  echo "[$L] round $round: total=${tot}ms cold=$cold/6 |$out"
done
adb -s $D shell input keyevent 3; sleep 3
adb -s $D shell dumpsys gfxinfo com.spocky.projengmenu reset >/dev/null
for i in 1 2 3; do for k in 22 22 22 22 21 21 21 21 20 19; do adb -s $D shell input keyevent $k; sleep 0.25; done; done
adb -s $D shell dumpsys gfxinfo com.spocky.projengmenu | grep -E "Total frames rendered|Janky frames|90th percentile|99th percentile" | tr -s ' ' | sed "s/^/[$L] /"
echo "[$L] end: $(mem) cached=$(adb -s $D shell dumpsys activity processes | grep -cE 'Proc #.*cch')"
