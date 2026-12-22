#!/bin/bash
# Opens a normal, visible game window with the version in play/ and its throwaway world. Ends when the window is closed.
T="$(cd "$(dirname "$0")" && pwd)"; cd "$T/play"; . ./env.sh; S="$T/../cloud09-tests/slots"
export JAVA_TOOL_OPTIONS="-Xmx2500m"
( for i in $(seq 90); do sleep 2; p=$(powershell -NoProfile -Command "(Get-CimInstance Win32_Process -Filter \"name='java.exe'\" | ? { \$_.CommandLine -like '*tenx-tests\\play*' -and \$_.CommandLine -like '*KnotClient*' -and \$_.CommandLine -notlike '*gradle-cli*' }).ProcessId" | tr -d '\r' | head -1); if [ -n "$p" ]; then for n in 1 2; do [ -f "$S/slot$n" ] || { printf %s "$p" > "$S/slot$n"; echo "game pid $p in slot$n"; break; }; done; break; fi; done ) &
cd java-mod; "$JAVA_HOME/bin/java" -jar "$(find "$BP_MAIN/tools" -name 'gradle-gradle-cli-main-9.9.4.jar' | head -1)" --console=plain --offline --no-daemon runClient --args="--quickPlaySingleplayer ${WORLD:-BlueprintTest}" > "$T/play.log" 2>&1; echo "window closed, exit $?"; for n in 1 2; do p=$(cat "$S/slot$n" 2>/dev/null); [ -n "$p" ] && ! tasklist //FI "PID eq $p" 2>/dev/null | grep -q "$p" && rm -f "$S/slot$n"; done
