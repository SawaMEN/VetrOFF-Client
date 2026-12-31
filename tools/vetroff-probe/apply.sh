#!/usr/bin/env bash
# Run only in the build's disposable VetroffProxy source archive.
set -euo pipefail
overlay="$(cd "$(dirname "$0")" && pwd)"
cp "$overlay"/*.go android/sdk/
cp -R "$overlay/clientprobe" internal/
cp "$overlay/tun/latency.go" host/tun/androidtun/
test "$(git hash-object host/tun/engine/stack.go)" = "99e62a46013082b5070cbc8acc73c7eccec66873"
git apply --unidiff-zero "$overlay/engine/android_dns.patch"
cp "$overlay/engine/"*.go host/tun/engine/
