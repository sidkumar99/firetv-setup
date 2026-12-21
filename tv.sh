#!/bin/bash
# tv.sh helpers: ./tv.sh shot NAME  |  ./tv.sh key K1 K2 ...  (keys: up down left right ok back home menu settings, or KEYCODE_*)
D=${D:-192.168.1.165:5555}; cmd=$1; shift
case $cmd in
  shot) n=${1:-shot}; adb -s $D exec-out screencap -p > /tmp/tv_full.png && sips -Z ${2:-960} /tmp/tv_full.png --out ~/firetv-setup/screenshots/$n.png >/dev/null && echo ~/firetv-setup/screenshots/$n.png ;;
  ui) adb -s $D shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb -s $D exec-out cat /sdcard/ui.xml | python3 ~/firetv-setup/uifocus.py ;;
  find) dir=${2:-down}; for i in $(seq 1 ${3:-30}); do f=$($0 ui | grep '^>>' ); if echo "$f" | grep -qF "$1"; then echo "$f" | head -3; exit 0; fi; $0 key $dir; done; echo "NOT FOUND: $1"; exit 1 ;;
  hold) ev=$(adb -s $D shell getevent -pl | tr -d '\r' | awk '/^add device/{d=$NF} /name:.*"Amazon Fire TV Remote"/{print d; exit}')
        [ -n "$ev" ] || { echo "remote input node not found"; exit 1; }
        adb -s $D shell "sendevent $ev 1 96 1; sendevent $ev 0 0 0; sleep ${1:-1.2}; sendevent $ev 1 96 0; sendevent $ev 0 0 0" ;;
  key) for k in "$@"; do case $k in up) k=19;; down) k=20;; left) k=21;; right) k=22;; ok) k=23;; back) k=4;; home) k=3;; menu) k=82;; settings) k=176;; esac
       adb -s $D shell input keyevent $k; sleep ${KD:-0.6}; done ;;
esac
