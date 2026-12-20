#!/bin/bash
# usage: logs/part.sh <fixture.litematic> "<x0,z0,x1,z1,layers>" <minutes> [more runner flags]   e.g. --film 4
. "$(dirname "$0")/../env.sh"; cd "$BP"; F=$1; P=$2; M=$3; shift 3
node runner/backends/local.mjs run --edition java --backend client --test part --fixture fixtures/$F --part $P --minutes $M "$@" > logs/last-part.txt 2>&1
D=$(ls -td runs/*part* | head -1); echo $D; grep -E 'Printer time|BP(CHECK|ROUND|TYPE)|error:|Printer failed|^Caused|^\s+at blueprint|rror:' $D/client.log | cut -c12-${W:-900} | head -70
