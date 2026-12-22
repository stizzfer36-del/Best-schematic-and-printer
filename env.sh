# source this. This worktree has its own code and runs; the JDK, Gradle and game caches are shared with the main folder.
export BP="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
export BP_MAIN="${BP_MAIN:-$(cygpath -u "$USERPROFILE")/Documents/Default Project/blueprint-mod}" # the folder with tools, slots and game caches; set it before for another place
export BP_TOOLS="$(cygpath -w "$BP_MAIN/tools")"; export BP_SLOTS="$(cygpath -w "$BP_MAIN/round2/slots")"
[ -n "$BP_FIRST" ] && export BP_SLOTS="$(dirname "$BP_SLOTS")/slots-first"
export JAVA_HOME="$(cygpath -w "$BP_MAIN/tools/jdk/jdk-25.0.5.1+2")"; export GRADLE_USER_HOME="$(cygpath -w "$BP_MAIN/tools/gradle-home")"
export PATH="$BP_MAIN/tools/jdk/jdk-25.0.5.1+2/bin:$PATH"
