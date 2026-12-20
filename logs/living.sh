#!/bin/bash
# usage: logs/living.sh [skill names]   builds the living-things fixtures one after the other in one client, feeds them by command, and prints one table. Fixtures: node fixtures/make-living.mjs
. "$(dirname "$0")/../env.sh"; cd "$BP"
BP_LIST="$*" node runner/backends/local.mjs run --edition java --backend client --test living --fixture fixtures/tiny.nbt --minutes 30 > logs/last-run.json
R=$(ls -td runs/*-living-*/|head -1); echo "$R"; grep -h 'BPCHECK' $R/client.log | sed 's/.*BPCHECK//' | cut -c1-${W:-900}; grep -h -o 'BPSKILL.*' $R/client.log; grep -E 'error:|Printer failed' -A4 $R/client.log | cut -c1-300 | head -20
