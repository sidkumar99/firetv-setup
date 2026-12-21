#!/bin/bash
# HOME press -> Projectivy resumed latency, from the events log. Usage: bench_home.sh [runs]
D=${D:-192.168.1.165:5555}; N=${1:-3}; TARGET=${TARGET:-com.spocky.projengmenu}
for i in $(seq $N); do
  adb -s $D shell am start -W -n com.netflix.ninja/.MainActivity >/dev/null 2>&1; sleep 6
  adb -s $D logcat -b all -c
  adb -s $D shell input keyevent KEYCODE_HOME; sleep 9
  adb -s $D logcat -d -b events -v epoch | python3 -c "
import sys,re
t0=ta=tp=None
for l in sys.stdin:
    p=l.split()
    if len(p)<2: continue
    t=float(p[0])
    if t0 is None and 'am_pause_activity' in l and 'userLeaving=true' in l: t0=t
    elif t0 and ta is None and 'am_resume_activity' in l and 'amazon.tv.launcher' in l: ta=t
    elif t0 and tp is None and 'am_resume_activity' in l and '$TARGET' in l: tp=t
f=lambda x: f'{(x-t0)*1000:.0f}ms' if (x and t0) else 'n/a'
print(f'run $i: amazon_home={f(ta)} target_resumed={f(tp)}')"
done
