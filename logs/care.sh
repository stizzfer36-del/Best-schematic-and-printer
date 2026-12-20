#!/bin/bash
# usage: logs/care.sh   eating, rest, totem, armour and bag order in the middle of a build, in the real client
. "$(dirname "$0")/../env.sh"; cd "$BP"; node runner/backends/local.mjs run --edition java --backend client --test care --fixture fixtures/tiny.nbt > logs/last-run.json
R=$(ls -td runs/*-care-*/|head -1); echo "$R"; grep -h 'BPCHECK\|care:' $R/client.log | sed 's/.*BPCHECK//; s/.*care:/   care:/' | cut -c1-400; grep -E 'error:|Printer failed' -A4 $R/client.log | head
