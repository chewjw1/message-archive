#!/usr/bin/env bash
# Does not need signing or Gmail credentials. Run with --offline after priming Gradle.
set -euo pipefail
cd "$(dirname "$0")/.."
python3 tools/verify-android.py
./gradlew --console=plain "$@" :app:clean :app:assembleDebug :app:assembleRelease \
  :app:lintVitalRelease :app:lintRelease :app:testDebugUnitTest
python3 tools/check-results.py
