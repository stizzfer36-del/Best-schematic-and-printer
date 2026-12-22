#!/bin/bash
# bash house.sh <dir>: the house with different switches, six seeds each
cd "$(dirname "$0")"; run() { n=$1; shift; XJ="$*" bash bench.sh $D $n BP_LIST="house.litematic" BP_SEEDS="1 2 3 4 5 6" MIN=25 2>&1 | grep -E "BPBENCH|FAIL|error" | cut -c1-200; r=$(grep "^$n " results.txt | tail -1 | grep -oE 'runs/[^ /]+'); echo "$n $*"; for t in $D/$r/trace-*.tsv; do node swings.mjs $t 0 | tail -1; done; node turnsrc.mjs $D/$r | tr -d '\n '; echo; }
D=$1; shift; for c in "$@"; do run ${c%%:*} ${c#*:}; done
