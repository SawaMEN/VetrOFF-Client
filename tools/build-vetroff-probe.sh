#!/usr/bin/env bash
set -euo pipefail

root="$1"
work="$2"
output="$3"
export GOTOOLCHAIN=local
revision=b0aec0388b540a95d808112c4c02dc52173a89dc
source="$work/vetroff-probe"
git clone --quiet --depth=1 --branch v0.1.6 https://github.com/SawaMEN/VetroffProxy.git "$source"
test "$(git -C "$source" rev-parse HEAD)" = "$revision"
mkdir -p "$source/cmd/android-latency-probe"
cp "$root/tools/vetroff-probe/main.go" "$source/cmd/android-latency-probe/main.go"
(cd "$source" && GOOS=android GOARCH=arm64 CGO_ENABLED=1 go build -mod=readonly \
    -trimpath -buildvcs=false -ldflags="-s -w" -o "$output" ./cmd/android-latency-probe)
