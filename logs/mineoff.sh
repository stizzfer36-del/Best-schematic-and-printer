#!/bin/bash
# usage: logs/mineoff.sh <scenes> [trace]   the miner in the offline rig, at idle priority. Real chunk areas from ../L/chunks by name, e.g. s1004-a0:diamond:24000
cd "$(dirname "$0")/.."; export CHUNKS="$(cygpath -w "$PWD/../L/chunks")"
( sleep 6; powershell.exe -NoProfile -Command "Get-CimInstance Win32_Process -Filter \"name='java.exe'\" | Where-Object { \$_.CommandLine -like '*MineOff*' } | ForEach-Object { (Get-Process -Id \$_.ProcessId).PriorityClass = 'Idle' }" ) &
bash logs/offline.sh MineOff "$@"
