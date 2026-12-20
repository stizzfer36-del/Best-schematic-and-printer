#!/bin/bash
# usage: logs/filmed.sh   the next round: bridge and walls again, then a filmed house with the mistakes switch on, then the trips
cd "$(dirname "$0")/.."
W=420 bash logs/snap.sh next "house.litematic:fast:slips bridge.nbt:fast bridge.nbt:fast staircase.schem:fast hanging.nbt:fast water.nbt:fast" --film 1 --minutes 25 > logs/last-film.txt 2>&1
cd snap-next; . ./env.sh; cd "$BP"; node runner/backends/local.mjs run --edition java --backend client --test trips --fixture fixtures/tiny.nbt --minutes 20 > logs/last-trips.json 2> logs/last-err.txt
R=$(ls -td runs/*-trips-*/|head -1); echo "$R"; grep -h BPCHECK $R/client.log | sed 's/.*BPCHECK//' | cut -c1-300; node logs/variety.mjs $R
