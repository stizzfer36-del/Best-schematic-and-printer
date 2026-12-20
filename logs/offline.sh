#!/bin/bash
# usage: logs/offline.sh [class]   runs a check on the game's own classes without a client: no window, no server. Needs a finished logs/build.sh.
. "$(dirname "$0")/../env.sh"; cd "$BP"; O=java-mod/build/offline; mkdir -p $O/classes
if [ ! -s $O/cp.txt ]; then cat > $O/cp.gradle <<'G'
allprojects { p -> p.afterEvaluate { def ss = p.extensions.getByName('sourceSets'); def fc = p.files(ss.main.compileClasspath, ss.main.runtimeClasspath); def out = System.getenv('CPOUT'); p.tasks.register('printCp') { inputs.files(fc); doLast { new File(out).text = inputs.files.files.join('\n') } } } }
G
(D=$PWD; cd java-mod; CPOUT="$(cygpath -w "$D/$O/cp.txt")" java -jar "$BP_TOOLS/gradle/gradle-9.9.4/lib/gradle-gradle-cli-main-9.9.4.jar" --offline --no-configuration-cache --console=plain -q -I "$(cygpath -w "$D/$O/cp.gradle")" printCp); fi
# the -cp value goes through a file: it is longer than a Windows command line
{ echo -n '-cp "'; { cat $O/cp.txt; echo; cygpath -w "$PWD/$O/classes"; } | sed 's/\\/\\\\/g' | tr '\n' ';'; echo '"'; } > $O/args
rm -rf $O/classes/*; javac -nowarn -Xlint:none -d $O/classes @$O/args java-mod/src/offline/java/blueprint/mod/*.java java-mod/src/gametest/java/blueprint/mod/{Places,Courses}.java 2>&1 | grep -E -A3 'error:' | head -${E:-30}
java $JOPT -Xmx900m --sun-misc-unsafe-memory-access=allow @$O/args "blueprint.mod.${1:-ModelOff}" "${@:2}" 2>&1 | sed "s/.*\[STD[A-Z]*\]: //"
