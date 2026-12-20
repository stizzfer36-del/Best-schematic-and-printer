#!/bin/bash
# usage: logs/snap.sh <name> <feel list> [runner flags]   copies the code as it is now to snap-<name>, builds it there and runs the list, so the work here can go on.
cd "$(dirname "$0")/.."; S=snap-$1; shift; mkdir -p $S; cp -r java-mod runner fixtures logs env.sh $S/; rm -rf $S/java-mod/run $S/java-mod/build/run; mkdir -p $S/runs
bash $S/logs/build.sh && { while ps -ef | grep -q '[b]ash snap-.*/logs/feel.sh'; do sleep 3; done; W=${W:-420} bash $S/logs/feel.sh "$@"; }
