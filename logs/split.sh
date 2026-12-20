#!/bin/bash
# usage: logs/split.sh fixtures/<file> ...   how the Printer splits blueprints into things; no game client needed
. "$(dirname "$0")/../env.sh"; cd "$BP/java-mod"; O=build/split; mkdir -p $O
if [ ! -s $O/cp.arg ]; then echo "allprojects { afterEvaluate { def cp = sourceSets.gametest.runtimeClasspath; tasks.register('printCp') { doLast { println 'CP=' + cp.asPath } } } }" > $O/cp.gradle
java -jar "$BP_TOOLS/gradle/gradle-9.9.4/lib/gradle-gradle-cli-main-9.9.4.jar" --offline --console=plain --no-configuration-cache -I $O/cp.gradle printCp 2>&1 | grep '^CP=' | cut -c4- | sed 's#\\#/#g; s#^#-cp\n"#; s#$#"#' > $O/cp.arg; sed -i '1s/"$//' $O/cp.arg; fi
F=(); for f in "$@"; do F+=("../../../$f"); done; cd $O; java -Xmx1g "@cp.arg" blueprint.mod.ThingsCheck "${F[@]}" 2>&1 | grep STDOUT | sed 's/.*STDOUT\]: //'; rm -rf logs
