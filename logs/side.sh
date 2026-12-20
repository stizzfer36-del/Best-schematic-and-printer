#!/bin/bash
# usage: logs/side.sh [gradle tasks]   the three version folders at the same time, each its own version and its own build folder; default: compile. A build starts only while 3 GB stay free.
. "$(dirname "$0")/../env.sh"; ROOT="$BP/.."; T=("$@"); [ $# = 0 ] && T=(compileJava compileGametestJava); bad=0; declare -A P
freemb(){ awk '/MemFree|MemAvailable/{m=$2} END{print int(m/1024)}' /proc/meminfo; }
for v in ${VERS:-26.4 26.3 26.2}; do
	for i in $(seq 60); do [ "$(freemb)" -gt 4000 ] && break; sleep 3; done; [ "$(freemb)" -gt 4000 ] || { echo "== $v: not started, only $(freemb) MB free"; bad=1; continue; }
	( cd "$ROOT/$v/java-mod" && java -Xmx128M -jar "$BP_TOOLS/gradle/gradle-9.9.4/lib/gradle-gradle-cli-main-9.9.4.jar" --offline --console=plain --no-daemon -Dorg.gradle.jvmargs=-Xmx640M "-Pmc=$v" "${T[@]}" > build-side.log 2>&1 ) & P[$v]=$!; sleep 4
done
for v in "${!P[@]}"; do wait "${P[$v]}" || bad=1; echo "== $v"; grep -E 'error:|went wrong|BUILD' -A${A:-1} "$ROOT/$v/java-mod/build-side.log" | cut -c1-260; done; exit $bad
