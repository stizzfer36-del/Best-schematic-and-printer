#!/bin/bash
# usage: logs/look.sh <look|fps> <fixture> [window, e.g. 1920x1080] [minutes]   pictures and layout check, or frame rates
. "$(dirname "$0")/../env.sh"; cd "$BP"
node runner/backends/local.mjs run --edition java --backend client --test $1 --fixture fixtures/$2 --part "${3:-854x480}" --minutes ${4:-20} > logs/last-$1.txt 2>&1
D=$(ls -td runs/java-client-$1-* | head -1); echo $D; grep -hE 'BP(CHECK|FPS|INFO ghost)|error:|Printer failed|^Caused|^\s+at blueprint|rror:' $D/client.log | cut -c1-${W:-700} | head -60
