#!/bin/bash
# usage: logs/shopgame.sh "1 2 gates"   the shop in the real client, hidden, 854x480, ten times as fast
export BP_LIST="$1"; W=900 bash "$(dirname "$0")/client.sh" shop --speed 10 --minutes ${M:-10}; R=$(ls -td "$(dirname "$0")"/../runs/*-shop-*/|head -1); grep -h "BPINFO" $R/client.log | sed 's/.*BPINFO/BPINFO/' | cut -c1-700
