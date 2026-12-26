#!/usr/bin/env bash
set -euo pipefail

cache="$1"
version=3.5.4
jar="$cache/zxing-core-$version.jar"
sha256=71de5d89341b5fcf5dd89da7f44e84d825d0e084cdf3ec77c9abe26b0f0ceb13
verify_sha256() {
    local expected="$1" file="$2" actual
    if command -v shasum >/dev/null 2>&1; then
        actual="$(shasum -a 256 "$file" | awk '{print $1}')"
    else
        actual="$(sha256sum "$file" | awk '{print $1}')"
    fi
    [[ "$actual" == "$expected" ]]
}
mkdir -p "$cache"
if [[ ! -f "$jar" ]] || ! verify_sha256 "$sha256" "$jar"; then
    download="$(mktemp "$cache/zxing.XXXXXXXX")"
    trap 'rm -f "$download"' EXIT
    curl -fsSL --retry 5 --retry-max-time 180 -o "$download" \
        "https://repo.maven.apache.org/maven2/com/google/zxing/core/$version/core-$version.jar"
    verify_sha256 "$sha256" "$download"
    mv "$download" "$jar"
fi
printf '%s\n' "$jar"
