#!/usr/bin/env bash
# Keep the default repository unless Central explicitly rate-limits dependency resolution.
set -euo pipefail
log=$(mktemp)
trap 'rm -- "$log"' EXIT
if ./mvnw -B -ntp "$@" 2>&1 | tee "$log"; then
  exit 0
fi

if ! grep -Eq 'Could not transfer artifact .* from/to central \(https://repo\.maven\.apache\.org/maven2/?\): status code: 429([^0-9]|$)' "$log"; then
  exit 1
fi
echo "Maven Central returned HTTP 429. Retrying once with the Google-hosted Central mirror."
./mvnw -B -ntp -U --settings .mvn/central-fallback.xml "$@"
