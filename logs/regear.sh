#!/bin/bash
# usage: logs/regear.sh <name>   in a copy made by release.sh, at ten times speed: the regear with the scaffolding numbers
cd "$(dirname "$0")/../snap-$1"; . ./env.sh; cd "$BP"; export BP_SPEED=10
BP_DIRT=64 node runner/backends/local.mjs run --edition java --backend client --test build --fixture fixtures/regear.litematic > logs/last-run.json 2> logs/last-err.txt
R=$(ls -td runs/*-build-*/|head -1); echo "$R"; grep -h BPCHECK $R/client.log | sed 's/.*BPCHECK//' | cut -c1-400; node ../../robot.mjs $R
