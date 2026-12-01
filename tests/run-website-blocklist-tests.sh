#!/usr/bin/env bash
set -euo pipefail

app_dir=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.." && pwd)
kotlin_compiler=${KOTLINC:-kotlinc}
test_output=$(mktemp -d "${TMPDIR:-/tmp}/website-blocklist-tests.XXXXXX")
trap 'rm -rf -- "$test_output"' EXIT
"$kotlin_compiler" \
    "$app_dir/src/main/java/eu/dumbdroid/deviceowner/policy/InternetPolicyController.kt" \
    "$app_dir/src/main/java/eu/dumbdroid/deviceowner/policy/WebsiteBlocklistController.kt" \
    "$app_dir/tests/WebsiteBlocklistControllerTest.kt" \
    -include-runtime -d "$test_output/website-blocklist-tests.jar"
java -jar "$test_output/website-blocklist-tests.jar"
