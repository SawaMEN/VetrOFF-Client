#!/usr/bin/env bash
set -euo pipefail

root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
out="${1:-$root/build/vetroff-core.jar}"
cache="$root/build/tooling"
json="$cache/json-20261213.jar"
json_sha=a7c05b8479650a14f0cd84efc117682b942d911306960c078f4c4d2cfec31a5c
verify_sha256() {
    local expected="$1" file="$2" actual
    if command -v shasum >/dev/null 2>&1; then
        actual="$(shasum -a 256 "$file" | awk '{print $1}')"
    else
        actual="$(sha256sum "$file" | awk '{print $1}')"
    fi
    [[ "$actual" == "$expected" ]]
}
mkdir -p "$cache" "$(dirname "$out")"
kotlin_home="$(bash "$root/tools/prepare-kotlin.sh" "$cache")"
if [[ ! -f "$json" ]] || ! verify_sha256 "$json_sha" "$json"; then
    download="$(mktemp "$cache/json.XXXXXXXX")"
    trap 'rm -f "$download"' EXIT
    curl -fsSL --retry 5 --retry-max-time 180 -o "$download" \
        "https://repo.maven.apache.org/maven2/org/json/json/20261213/json-20261213.jar"
    verify_sha256 "$json_sha" "$download"
    mv "$download" "$json"
fi
"$kotlin_home/bin/kotlinc" "$root/core/src/main/kotlin" -no-reflect -jvm-target 17 \
    -module-name vetroff_core -classpath "$json" -d "$out"

if [[ "${VETROFF_RUN_CORE_TESTS:-0}" == 1 ]]; then
    tests="$(mktemp -d "$cache/tests.XXXXXXXX")"
    trap 'rm -rf "$tests"' EXIT
    "$kotlin_home/bin/kotlinc" "$root/core/src/test/kotlin" -no-reflect -jvm-target 17 \
        -Xfriend-paths="$out" -classpath "$out:$json" -d "$tests/tests.jar"
    keytool -genkeypair -alias probe -keyalg EC -groupname secp256r1 -storetype PKCS12 \
        -keystore "$tests/tls.p12" -storepass testonly -dname CN=probe.test -ext SAN=dns:probe.test -validity 1
    "$kotlin_home/bin/kotlin" -J-Djavax.net.ssl.keyStore="$tests/tls.p12" -J-Djavax.net.ssl.keyStorePassword=testonly \
        -J-Djavax.net.ssl.trustStore="$tests/tls.p12" -J-Djavax.net.ssl.trustStorePassword=testonly \
        -classpath "$out:$json:$tests/tests.jar" app.vetroff.client.core.CoreRegressionKt
fi
