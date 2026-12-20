#!/bin/bash
# usage: logs/shop.sh [all | name...]   the shop learner against the practice shops, no game needed: compiles the few files by themselves and runs them. A few seconds.
. "$(dirname "$0")/../env.sh"; cd "$BP/java-mod"; O=build/shop; mkdir -p $O
G="$(cygpath -w "$(ls "$BP_MAIN"/tools/gradle-home/caches/modules-2/files-2.1/com.google.code.gson/gson/2.14.0/*/gson-2.14.0.jar)")"
javac -encoding UTF-8 --release 25 -nowarn -cp "$G" -d $O src/main/java/blueprint/mod/shop/*.java src/gametest/java/blueprint/test/shop/*.java src/gametest/java/blueprint/mod/shop/*.java || exit 1
java -Dstdout.encoding=UTF-8 -Xmx400m -cp "$(cygpath -w $O);$G" blueprint.test.shop.Bench "$@"
