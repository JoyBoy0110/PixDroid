#!/usr/bin/env bash
# Run before every release. Replays every fix in tests/regressions.json, so a bug cannot come back twice.
#   scripts/release-check.sh            offline (scripted model, no key)
#   PIXCHECK_API_KEY=... PIXCHECK_MODEL=openai/gpt-oss-120b PIXCHECK_BASE_URL=https://api.groq.com/openai/v1 \
#     scripts/release-check.sh --live   also runs the scenarios that need a real model
set -euo pipefail
cd "$(dirname "$0")/.."
LIVE=""; [ "${1:-}" = "--live" ] && LIVE="--live"

make fmt >/dev/null
make vet
make test
make build >/dev/null
go build -o build/pixcheck ./cmd/pixcheck
./build/pixcheck run --binary build/pixdroid $LIVE

VERSION=$(tr -d '[:space:]' < VERSION)
if ! grep -q "\"version\": \"$VERSION\"" tests/regressions.json; then
  echo
  echo "NOTE: tests/regressions.json has no entry for $VERSION."
  echo "If this release fixes a bug, record it so it is replayed from now on:"
  echo "  ./build/pixcheck add --id <id> --version $VERSION --title '...' --cause '...' --expect '...' [--send '...' --reply-contains '...' | --go-test TestName | --selftest name]"
fi
