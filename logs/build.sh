#!/bin/bash
. "$(dirname "$0")/../env.sh"; cd "$BP/java-mod"; java -jar "$BP_TOOLS/gradle/gradle-9.9.4/lib/gradle-gradle-cli-main-9.9.4.jar" --offline --console=plain compileJava compileGametestJava 2>&1 | grep -E 'error|BUILD'
