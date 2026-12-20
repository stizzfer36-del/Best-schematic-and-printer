#!/bin/bash
# usage: logs/show.sh <word in run name>   waits up to 9 minutes for the newest run with that word, then prints what matters
cd "$(dirname "$0")/.."; D=$(ls -td runs/*$1* | head -1); for i in $(seq 105); do [ -f $D/client.log ] && break; sleep 5; done
echo $D; cat ../slots/stopped.log 2>/dev/null | tail -2; git tag; grep -E 'BP(CHECK|ROUND|TYPE)|not yet|slow|Printer time|Printer failed|shut in' $D/client.log | cut -c42-${W:-1500} | grep -vE 'BPTYPE (.*) ([0-9]+)/\2$' | grep -vE 'PASS (imported|every_block|part_chosen)'; [ -f $D/result.json ] && node -e 'const r=require("./'$D'/result.json");console.log((r.wrong??[]).slice(0,+(process.argv[1]??40)).join("\n"))' ${N:-40}
