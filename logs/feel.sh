#!/bin/bash
# usage: logs/feel.sh "<file:profile[:switch]> ..." [runner flags]   several small builds in one client, then how the camera behaved in each
. "$(dirname "$0")/../env.sh"; cd "$BP"; L=$1; shift
BP_LIST="$L" node runner/backends/local.mjs run --edition java --backend client --test feel --fixture fixtures/tiny.nbt --minutes 14 "$@" > logs/last-run.json 2> logs/last-err.txt
R=$(ls -td runs/*-feel-*/|head -1); echo "$R"; grep -h 'BPCHECK' $R/client.log | sed 's/.*BPCHECK//' | cut -c1-${W:-420}; grep -E 'error:|Printer failed' -A4 $R/client.log | cut -c1-300 | head -20; node logs/turning.mjs $R*/
