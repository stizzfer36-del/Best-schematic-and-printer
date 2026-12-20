#!/bin/bash
# The fixtures that guard what already works, one after the other.
cd "$(dirname "$0")/.."; bash logs/suite.sh "staircase.schem" "redstone.nbt" "reactions.nbt" "house.litematic" "tiny.nbt --test gates" "tiny.nbt --test tools"
