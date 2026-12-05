#!/usr/bin/env bash
set -euo pipefail

cache="$1"
version=3.5.4
jar="$cache/zxing-core-$version.jar"
sha256=71de5d89341b5fcf5dd89da7f44e84d825d0e084cdf3ec77c9abe26b0f0ceb13
mkdir -p "$cache"
if [[ ! -f "$jar" ]] || ! echo "$sha256  $jar" | sha256sum --check --status; then
    download="$(mktemp "$cache/zxing.XXXXXXXX")"
    trap 'rm -f "$download"' EXIT
    curl -fsSL --retry 5 --retry-max-time 180 -o "$download" \
        "https://repo.maven.apache.org/maven2/com/google/zxing/core/$version/core-$version.jar"
    echo "$sha256  $download" | sha256sum --check --status
    mv "$download" "$jar"
fi
printf '%s\n' "$jar"
