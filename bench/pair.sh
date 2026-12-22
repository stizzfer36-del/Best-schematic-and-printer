#!/bin/bash
# pair.sh <name> "<seeds a>" "<seeds b>" [VAR=...]: natural worlds in both slots at once
n=$1; a=$2; b=$3; shift 3
(bash bench.sh new $n BP_LIST="${LIST:-wild}" BP_SEEDS="$a" MIN=20 "$@" > $n.a.txt 2>&1 &); sleep 22; bash bench.sh new2 ${n}b BP_LIST="${LIST:-wild}" BP_SEEDS="$b" MIN=20 "$@" > $n.b.txt 2>&1
k=0; while ! grep -q "BPINFO\|error" $n.a.txt && [ $((k++)) -lt 80 ]; do sleep 5; done; cat $n.a.txt $n.b.txt | grep -v BPCHECK | cut -c1-480
