#!/bin/bash
# usage: logs/shop.sh [all | name...]   the shop learner against the practice shops, no game needed: compiles the few files by themselves and runs them. A few seconds.
cd "$(dirname "$0")/.."; S=";"
if command -v cygpath >/dev/null; then . ./env.sh; cd "$BP/java-mod"; O=build/shop; G="$(cygpath -w "$(ls "$BP_MAIN"/tools/gradle-home/caches/modules-2/files-2.1/com.google.code.gson/gson/2.14.0/*/gson-2.14.0.jar)")"; W="$(cygpath -w $O)"
else cd java-mod; unset JAVA_TOOL_OPTIONS; O="$(mktemp -d)"; W="$O"; S=":"; G="${GSON:-$(ls /opt/maven/lib/gson-*.jar | head -1)}"; PATH="/usr/lib/jvm/java-25-openjdk-amd64/bin:$PATH"; fi
mkdir -p "$O"
javac -encoding UTF-8 --release 25 -nowarn -cp "$G" -sourcepath src/main/java -d "$O" src/main/java/blueprint/mod/shop/*.java src/gametest/java/blueprint/test/shop/*.java src/gametest/java/blueprint/mod/shop/*.java || exit 1
java -Dstdout.encoding=UTF-8 -Xmx400m -cp "$W$S$G" blueprint.test.shop.Bench "$@"
