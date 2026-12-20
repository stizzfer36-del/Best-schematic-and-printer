#!/bin/bash
# The fixtures that guard what already works, one after the other.
cd "$(dirname "$0")/.."; bash logs/suite.sh "staircase.schem --fast 1" "redstone.nbt --fast 1" "reactions.nbt --fast 1" "house.litematic --fast 1" "tiny.nbt --test gates" "tiny.nbt --test tools"
