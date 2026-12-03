#!/usr/bin/env bash
set -euo pipefail

ndk="$1"
work="$2"
hev="$work/hev"
revision=75dbc1e9ace6c70d3d1b94df7c283efe1de7effc
if [[ ! -d "$hev/.git" ]]; then
    git clone --quiet --depth=1 --branch 2.20.0 https://github.com/heiher/hev-socks5-tunnel.git "$hev"
fi
test "$(git -C "$hev" rev-parse HEAD)" = "$revision"
git -C "$hev" submodule update --init --recursive --depth=1 --quiet
"$ndk/ndk-build" NDK_PROJECT_PATH="$hev" APP_BUILD_SCRIPT="$hev/Android.mk" \
    NDK_APPLICATION_MK="$hev/Application.mk" APP_ABI=arm64-v8a APP_MODULES=hev-socks5-tunnel \
    NDK_OUT="$work/hev-obj" NDK_LIBS_OUT="$work/hev-libs" -j "$(getconf _NPROCESSORS_ONLN)"
