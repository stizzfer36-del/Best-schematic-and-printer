#!/bin/bash
# usage: logs/suite.sh "<fixture> [flags]" ...   waits for a free client slot, one after the other
. "$(dirname "$0")/../env.sh"; cd "$BP"
for a in "$@"; do t=build; case "$a" in *--test*) t="";; esac
node runner/backends/local.mjs run --edition java --backend client ${t:+--test build} --fixture fixtures/$a > logs/last-run.json
R=$(ls -td runs/*/|head -1); echo "$R $a"; grep -h 'BPCHECK' $R/client.log | sed 's/.*BPCHECK//' | grep -E 'FAIL|finished|readback' | cut -c1-${W:-900}; grep -E 'error:|Printer failed' -A4 $R/client.log | cut -c1-300 | head -20
grep -o '"failure":"[^"]*"' $R/placements.jsonl 2>/dev/null | cut -c1-90 | sort | uniq -c; done
