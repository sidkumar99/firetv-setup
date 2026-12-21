#!/bin/bash
# move.sh EXPECTED_APP ACTION TARGET  — hold OK on focused card, verify name, then "Move to…"/"Remove from" etc.
cd ~/firetv-setup
./tv.sh hold 1.5; sleep 1.2
name=$(./tv.sh ui | sed -n 1p | sed 's/^...//')
if [ "$name" != "$1" ]; then echo "focused '$name' != expected '$1' — aborting"; ./tv.sh key back; exit 1; fi
./tv.sh find "$2" >/dev/null || { echo "no action $2"; exit 1; }
./tv.sh key ok; sleep 1
if [ -n "$3" ]; then ./tv.sh find "$3" up >/dev/null || ./tv.sh find "$3" down >/dev/null; ./tv.sh key ok; sleep 1; fi
echo "done: $1 → $2 $3"
