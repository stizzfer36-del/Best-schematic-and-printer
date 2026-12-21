#!/bin/bash
# usage: logs/core.sh [part of a test's name]   compiles and runs the game-independent code (blueprint.mod.core, the plugin API, Economy) with its own checks: no game, no Gradle, some seconds.
# GSON=<gson jar> when it is not found by itself. JAVAC/JAVA: another JDK 25.
R="$(cd "$(dirname "$0")/.." && pwd)"; cd "$R/java-mod"; unset JAVA_TOOL_OPTIONS
H=/usr/lib/jvm/java-25-openjdk-amd64/bin; [ -x $H/javac ] || H="$(dirname "$(command -v javac)")"; JAVAC=${JAVAC:-$H/javac}; JAVA=${JAVA:-$H/java}
GSON=${GSON:-$(ls /opt/maven/lib/gson-*.jar 2>/dev/null | head -1)}; [ -n "$GSON" ] || GSON=$(find "${GRADLE_USER_HOME:-$HOME/.gradle}" -name 'gson-2*.jar' ! -name '*sources*' 2>/dev/null | head -1)
O=${OUT:-$(mktemp -d)}; mkdir -p "$O"; S=":"; case "$(uname -s)" in MINGW*|MSYS*|CYGWIN*) S=";"; O="$(cygpath -w "$O")"; GSON="$(cygpath -w "$GSON")";; esac
find src/main/java/blueprint/mod/core src/main/java/blueprint/mod/api src/main/java/blueprint/mod/Economy.java src/core-test/java -name '*.java' 2>/dev/null > "$O/files"
"$JAVAC" -nowarn -Xlint:none --release 25 -cp "$GSON" -d "$O/classes" @"$O/files" || exit 1
# the classes run beside each other; the output of each stays together
export JAVA O S GSON; one() { f=$1; c=${f#./}; c=${c%.java}; c=${c//\//.}; out="$("$JAVA" -XX:TieredStopAtLevel=1 -XX:+UseSerialGC -ea -cp "$O/classes$S$GSON" "$c" 2>&1)" && echo "$out" || { echo "$out"; echo "FAILED $c"; }; }; export -f one
(cd src/core-test/java && find . -name "*${1}*Test.java" | sort) > "$O/tests"; n=$(wc -l < "$O/tests"); xargs -P ${JOBS:-3} -I{} bash -c 'one {}' < "$O/tests" > "$O/out"; cat "$O/out"; bad=$(grep -c '^FAILED ' "$O/out")
echo "$n test classes, $bad failed"; exit $((bad>0))
