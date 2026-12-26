#!/usr/bin/env bash
set -euo pipefail

cache="$1"
version=2.0.21
sha256=0352c0a45bd22f80f6b26e485cd04da8047baa5de54865281fb9f89a4a7bcf2a

if [[ -n "${VETROFF_KOTLIN_HOME:-}" ]]; then
    test -x "$VETROFF_KOTLIN_HOME/bin/kotlinc"
    printf '%s\n' "$VETROFF_KOTLIN_HOME"
    exit
fi
if [[ ! -x "$cache/kotlin-$version/kotlinc/bin/kotlinc" ]]; then
    mkdir -p "$cache"
    work="$(mktemp -d "$cache/kotlin.XXXXXXXX")"
    trap 'rm -rf "$work"' EXIT
    curl -fsSL --retry 5 --retry-max-time 180 -o "$work/compiler.zip" \
        "https://github.com/JetBrains/kotlin/releases/download/v$version/kotlin-compiler-$version.zip"
    if command -v shasum >/dev/null 2>&1; then
        actual="$(shasum -a 256 "$work/compiler.zip" | awk '{print $1}')"
    else
        actual="$(sha256sum "$work/compiler.zip" | awk '{print $1}')"
    fi
    test "$actual" = "$sha256"
    unzip -q "$work/compiler.zip" -d "$work"
    mkdir -p "$cache/kotlin-$version"
    mv "$work/kotlinc" "$cache/kotlin-$version/"
fi
printf '%s\n' "$cache/kotlin-$version/kotlinc"
