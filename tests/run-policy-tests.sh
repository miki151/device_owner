#!/bin/bash
set -euo pipefail

test_dir=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)
tree_root=$(cd -- "$test_dir/../../../.." && pwd)
test_output=$(mktemp -d /tmp/appblocker-policy-tests.XXXXXX)
trap 'rm -rf -- "$test_output"' EXIT

export JAVA_HOME="$tree_root/prebuilts/jdk/jdk21/linux-x86"
"$tree_root/external/kotlinc/bin/kotlinc" \
    "$test_dir/../src/main/java/eu/dumbdroid/deviceowner/policy/HiddenPolicyController.kt" \
    "$test_dir/HiddenPolicyControllerTest.kt" \
    -include-runtime -d "$test_output/tests.jar"
"$JAVA_HOME/bin/java" -jar "$test_output/tests.jar"
