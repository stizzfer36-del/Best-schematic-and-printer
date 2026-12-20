#!/bin/bash
# usage: logs/sweep.sh "<fixture flags>" <deg/s>...   the same build at several turning speeds
cd "$(dirname "$0")/.."
for t in "$@"; do BP_SWEEP=$t bash logs/suite.sh "$F --fast 1" > /dev/null 2>&1; R=$(ls -td runs/*/|head -1); echo "$t deg/s: $(grep -h 'BPCHECK' $R/client.log | grep -E 'FAIL|finished|readback' | sed 's/.*BPCHECK//' | cut -c1-110 | tr '\n' '|') misses $(grep -c '"failure"' $R/placements.jsonl)"; done
