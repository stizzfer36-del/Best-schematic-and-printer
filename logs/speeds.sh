#!/bin/bash
# the same small builds at several speeds. usage: logs/speeds.sh "<speeds>" "<list for feel.sh>"
cd "$(dirname "$0")/.."; for x in $1; do W=200 bash logs/feel.sh "$2" --speed $x | grep -vE 'extra_blocks|^[0-9]-|^ALL'; R=$(ls -td runs/*-feel-*/|head -1); grep -ho 'BPINFO speed.*' $R/client.log; done
