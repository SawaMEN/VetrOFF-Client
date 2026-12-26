#!/usr/bin/env bash
set -euo pipefail

root="$1"
work="$2"
output="$3"
export GOTOOLCHAIN=local
revision=1c3dd09548992194842f394e0155d26ae1847576
source="$work/sudoku"
git clone --quiet --depth=1 --branch v0.5.2-2 https://github.com/SUDOKU-ASCII/sudoku.git "$source"
test "$(git -C "$source" rev-parse HEAD)" = "$revision"
git -C "$source" apply "$root/tools/sudoku/private-socks.patch"
cp "$root/tools/sudoku/private_socks.go" "$source/internal/app/vetroff_private_socks.go"
mkdir -p "$source/cmd/vetroff-android"
cp "$root/tools/sudoku/main.go" "$source/cmd/vetroff-android/main.go"
(cd "$source" && GOOS=android GOARCH=arm64 CGO_ENABLED=1 go build -mod=readonly \
    -trimpath -buildvcs=false -ldflags="-s -w" -o "$output" ./cmd/vetroff-android)
