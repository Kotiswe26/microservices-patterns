#!/usr/bin/env bash
# Run Gradle unit tests for all backend services.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT"

chmod +x ./gradlew
./gradlew test --no-daemon

echo "All Gradle tests passed."
