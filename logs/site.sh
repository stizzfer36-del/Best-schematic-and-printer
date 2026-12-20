#!/bin/bash
# usage: logs/site.sh <fixture> [dirt] [out folder] [seed]   a whole build offline (see Site.java): no window, no server, no slot. Needs a finished logs/build.sh.
. "$(dirname "$0")/../env.sh"; cd "$BP"; O=java-mod/build/offline
[ -s $O/args ] || E=0 bash logs/offline.sh Numbers > /dev/null
mkdir -p $O/stub $O/site; javac -nowarn -Xlint:none -d $O/stub @$O/args java-mod/src/offline/stub/net/fabricmc/fabric/api/client/keymapping/v1/*.java 2>&1 | grep -A3 error: | head
javac -nowarn -Xlint:none -d $O/site -cp "$(cygpath -w "$PWD/$O/stub");$(tr -d '\r' < $O/cp.txt | tr '\n' ';')" java-mod/src/offline/java/blueprint/mod/*.java java-mod/src/gametest/java/blueprint/mod/{Places,Courses}.java 2>&1 | grep -A3 error: | head -20
java $JOPT -Xmx1200m --sun-misc-unsafe-memory-access=allow -cp "$(cygpath -w "$PWD/$O/stub");$(cygpath -w "$PWD/$O/site");$(tr -d '\r' < $O/cp.txt | tr '\n' ';')" blueprint.mod.Site "$@" 2>&1 | sed "s/.*\[STD[A-Z]*\]: //"
