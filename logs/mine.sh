#!/bin/bash
# usage: logs/mine.sh <test> <parts> [minutes] [lane]   one hidden test game at speed 10 through the line in slots/. With a lane name it runs on its own copy of the present files, so that several can run at once.
cd "$(dirname "$0")/.."; T=$1; P=$2; M=${3:-14}; L=$4; export GRADLE_LIMIT=1
if [ -n "$L" ]; then D="$PWD/lanes/$L"; mkdir -p "$D/runs"; rm -rf "$D/java-mod/src"; tar c --exclude=java-mod/build --exclude=java-mod/.gradle java-mod runner fixtures env.sh | tar x -C "$D"; cd "$D"; fi
. ./env.sh; export BP_SPEED=${BP_SPEED:-10}; mkdir -p java-mod/build/run/clientGameTest
[ -f java-mod/build/run/clientGameTest/options.txt ] || printf 'version:5141\nrenderDistance:6\nsimulationDistance:6\nparticles:2\nentityShadows:false\nenableVsync:false\nmipmapLevels:0\n' > java-mod/build/run/clientGameTest/options.txt
node runner/backends/local.mjs run --edition java --backend client --test "$T" --fixture fixtures/tiny.nbt ${P:+--part "$P"} --minutes "$M" > last-$T.json 2> last-$T.err
R=$(node -e 'try{console.log(JSON.parse(require("fs").readFileSync(process.argv[1],"utf8")).id)}catch{}' last-$T.json); [ -z "$R" ] && { tail -5 last-$T.err; exit 1; }
echo "run $R"; grep -aE "BPCHECK|BPINFO|BPMINE|error:" "runs/$R/client.log" | sed 's/.*\(BPCHECK\|BPINFO\|BPMINE\)/\1/' | cut -c1-600
