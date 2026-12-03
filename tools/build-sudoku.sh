#!/usr/bin/env bash
set -euo pipefail

root="$1"
work="$2"
output="$3"
export GOTOOLCHAIN=local
revision=b1d1f0e767653d2c70e2ff814a01264c7dedf1f4
source="$work/sudoku"
git clone --quiet --depth=1 --branch v0.5.2-1 https://github.com/SUDOKU-ASCII/sudoku.git "$source"
test "$(git -C "$source" rev-parse HEAD)" = "$revision"
git -C "$source" apply "$root/tools/sudoku/private-socks.patch"
cp "$root/tools/sudoku/private_socks.go" "$source/internal/app/vetroff_private_socks.go"
mkdir -p "$source/cmd/vetroff-android"
cp "$root/tools/sudoku/main.go" "$source/cmd/vetroff-android/main.go"
(cd "$source" && GOOS=android GOARCH=arm64 CGO_ENABLED=0 go build -mod=readonly \
    -trimpath -buildvcs=false -ldflags="-s -w" -o "$output" ./cmd/vetroff-android)
