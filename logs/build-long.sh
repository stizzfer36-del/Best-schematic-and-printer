#!/bin/bash
# like build.sh, with the whole message of every error
. "$(dirname "$0")/../env.sh"; cd "$BP/java-mod"; java -jar "$BP_TOOLS/gradle/gradle-9.9.4/lib/gradle-gradle-cli-main-9.9.4.jar" --no-daemon --offline --console=plain compileJava compileGametestJava 2>&1 | grep -E -A4 'error:|BUILD' | cut -c1-330
