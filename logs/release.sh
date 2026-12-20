#!/bin/bash
# usage: [BP_SPEED=10] logs/release.sh <name> [commit]   everything a commit must pass, on a copy of that commit (default: the last one): small builds, trips, then gates, supply chests and tools in one client
cd "$(dirname "$0")/.."; S=snap-$1; mkdir -p $S/runs; git archive ${2:-HEAD} java-mod runner fixtures logs env.sh | tar x -C $S; cp logs/*.mjs $S/logs/; git rev-parse --short ${2:-HEAD}
bash $S/logs/build.sh | head -5
while ps -ef | grep -q '[b]ash logs/regear.sh'; do sleep 3; done
cd $S; . ./env.sh; cd "$BP"
W=420 bash logs/feel.sh "house.litematic:fast house.litematic:fast house.litematic:fast house.litematic:fast:fault redstone.nbt:fast reactions.nbt:fast staircase.schem:fast furniture.nbt:fast things.nbt:fast bridge.nbt:fast hanging.nbt:fast water.nbt:fast things.nbt:fast:slips redstone.nbt:fast:slips" --minutes 25
for t in trips round; do node runner/backends/local.mjs run --edition java --backend client --test $t --fixture fixtures/tiny.nbt --minutes 30 > logs/last-$t.json 2> logs/last-err.txt
R=$(ls -td runs/*-$t-*/|head -1); echo "$R"; grep -h 'BPCHECK\|BPSCENE' $R/client.log | sed 's/.*BPCHECK//;s/.*BPSCENE/SCENE/' | cut -c1-300; [ $t = trips ] && node logs/variety.mjs $R; done
