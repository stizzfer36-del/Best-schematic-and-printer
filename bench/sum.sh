#!/bin/bash
# bash sum.sh <dir> <name>...: house runs in one line each: mean ticks, swings, degrees, stands
cd "$(dirname "$0")"; d=$1; shift
for n in "$@"; do r=$(grep "^$n " results.txt | tail -1 | grep -oE 'runs/[^ /]+'); [ -z "$r" ] && continue
t=$(grep -hoE 'BPCHECK PASS house_[0-9]+ :: [0-9]+' $d/$r/client.log | awk '{s+=$NF;n++;l=l" "$NF}END{printf "%.0f of %d (%s )",s/n,n,l}')
s=$(for f in $d/$r/trace-*.tsv; do node swings.mjs $f 0 | tail -1; done | awk '{a+=$2;b+=$5;c+=$9;n++}END{printf "swings %.1f big %.1f degrees %.0f",a/n,b/n,c/n}')
u=$(node turnsrc.mjs $d/$r | tr -d '\n ,{}' | sed 's/blocks:/\n/g' | sed -nE 's/^[0-9]+stands:([0-9]+)standsWith1or2:([0-9]+)turnWithin:([0-9]+)leastWithin:([0-9]+)turnBetween:([0-9]+)perStand:.*/\1 \2 \3 \4 \5/p' | awk '{a+=$1;b+=$2;c+=$3;e+=$4;f+=$5;n++}END{if(n)printf "stands %.1f small %.1f within %.0f between %.0f",a/n,b/n,c/n,f/n}')
echo "$n: $t; $s; $u"; done
