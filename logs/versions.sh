#!/bin/bash
# usage: logs/versions.sh [gradle tasks]   every game version in java-mod/versions, one after the other; default: compile. For release jars: logs/versions.sh jar
. "$(dirname "$0")/../env.sh"; cd "$BP/java-mod"; bad=0; T=("$@"); [ $# = 0 ] && T=(compileJava compileGametestJava)
for f in versions/*.properties; do v=$(basename "$f" .properties); echo "== $v"
out=$(java -jar "$BP_TOOLS/gradle/gradle-9.9.4/lib/gradle-gradle-cli-main-9.9.4.jar" --offline --console=plain "-Pmc=$v" "${T[@]}" 2>&1) || bad=1; echo "$out" | grep -E 'error|went wrong|BUILD' -A${A:-1} | cut -c1-260; done; exit $bad
