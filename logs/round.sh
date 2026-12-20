#!/bin/bash
# usage: logs/round.sh fluids.nbt house.litematic care gates tools ...   several tests in one client start
. "$(dirname "$0")/../env.sh"; cd "$BP"
BP_LIST="$*" node runner/backends/local.mjs run --edition java --backend client --test round --fixture fixtures/tiny.nbt --minutes ${MIN:-40} > logs/last-run.json
R=$(ls -td runs/*-round-*/|head -1); echo "$R"; grep -h 'BPROUNDTEST\|BPCHECK\|BPSKILL\|care:' $R/client.log | sed 's/.*STDOUT\]: //; s/.*BPCHECK//; s/.*care:/   care:/' | cut -c1-${W:-500}; grep -E 'error:|Printer failed' -A4 $R/client.log | cut -c1-300 | head -20
