#!/bin/bash
# usage: logs/client.sh <test name> [runner flags]   one test entry of ModTest that needs no fixture: model, skills
. "$(dirname "$0")/../env.sh"; cd "$BP"; T=$1; shift
node runner/backends/local.mjs run --edition java --backend client --test $T --fixture fixtures/tiny.nbt --minutes ${M:-14} "$@" > logs/last-run.json 2> logs/last-err.txt
R=$(ls -td runs/*-$T-*/|head -1); echo "$R"; grep -hE 'BP(CHECK|MODEL|SKILL)' $R/client.log | sed 's/.*\(BP\)/\1/' | cut -c1-${W:-500}; grep -E 'error:|Printer failed|^Caused|rror:' -A4 $R/client.log | cut -c1-300 | head -20
