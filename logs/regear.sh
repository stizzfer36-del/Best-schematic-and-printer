#!/bin/bash
# usage: logs/regear.sh <name>   on a copy of the code at ten times speed: the regear with the scaffolding numbers, then the small builds that need temporary blocks
cd "$(dirname "$0")/.."; N=$1; S=snap-$N; mkdir -p $S/runs; cp -r java-mod runner fixtures logs env.sh $S/; bash $S/logs/build.sh | head -5
while ps -ef | grep -q '[b]ash logs/release.sh'; do sleep 3; done
cd $S; . ./env.sh; cd "$BP"; export BP_SPEED=10
BP_DIRT=64 node runner/backends/local.mjs run --edition java --backend client --test build --fixture fixtures/regear.litematic > logs/last-run.json 2> logs/last-err.txt
R=$(ls -td runs/*-build-*/|head -1); echo "$R"; grep -h BPCHECK $R/client.log | sed 's/.*BPCHECK//' | cut -c1-400; node ../../robot.mjs $R | head -12
W=420 bash logs/feel.sh "staircase.schem:fast things.nbt:fast bridge.nbt:fast hanging.nbt:fast redstone.nbt:fast reactions.nbt:fast furniture.nbt:fast house.litematic:fast house.litematic:fast"
