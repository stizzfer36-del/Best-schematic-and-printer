#!/bin/bash
# usage: [BP_SPEED=10] logs/release.sh <name>   everything a commit must pass, on a copy of the code: small builds, trips, then gates, supply chests and tools in one client
cd "$(dirname "$0")/.."; N=$1
W=420 bash logs/snap.sh $N "house.litematic:fast house.litematic:fast house.litematic:fast house.litematic:fast:fault redstone.nbt:fast reactions.nbt:fast staircase.schem:fast furniture.nbt:fast things.nbt:fast bridge.nbt:fast hanging.nbt:fast water.nbt:fast things.nbt:fast:slips redstone.nbt:fast:slips" --minutes 25
cd snap-$N; . ./env.sh; cd "$BP"
for t in trips round; do unset BP_LIST; node runner/backends/local.mjs run --edition java --backend client --test $t --fixture fixtures/tiny.nbt --minutes 30 > logs/last-$t.json 2> logs/last-err.txt
R=$(ls -td runs/*-$t-*/|head -1); echo "$R"; grep -h 'BPCHECK\|BPSCENE' $R/client.log | sed 's/.*BPCHECK//;s/.*BPSCENE/SCENE/' | cut -c1-300; [ $t = trips ] && node logs/variety.mjs $R; done
