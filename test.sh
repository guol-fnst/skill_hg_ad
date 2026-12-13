#!/usr/bin/env bash
set -euo pipefail
cd -- "$(dirname -- "${BASH_SOURCE[0]}")"
work=$(mktemp -d)
trap 'rm -rf -- "$work"' EXIT
main=app/src/main/java/local/hongguo/swipe
javac --release 17 -encoding UTF-8 -d "$work" "$main/Page.java" "$main/OcrGate.java" "$main/OcrText.java" "$main/SwipePlan.java" "$main/ScanPolicy.java" "$main/SwipeSessions.java" "$main/ReleaseVersion.java" tests/SwipeTests.java
java -cp "$work" local.hongguo.swipe.SwipeTests "$@"
