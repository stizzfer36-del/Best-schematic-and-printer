#!/bin/bash
# usage: logs/one.sh <name>   gates and tools on a copy made by snap.sh
cd "$(dirname "$0")/../snap-$1"; . ./env.sh; cd "$BP"; for t in gates tools; do node runner/backends/local.mjs run --edition java --backend client --test $t --fixture fixtures/tiny.nbt > logs/last-$t.json 2>logs/last-err.txt; R=$(ls -td runs/*-$t-*/|head -1); echo "$R"; grep -h BPCHECK $R/client.log | sed 's/.*BPCHECK//' | cut -c1-260; done
