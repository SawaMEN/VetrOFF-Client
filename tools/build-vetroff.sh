#!/usr/bin/env bash
# Build the VPN and the latency check in one JNI library. Both consume the
# original link, including the browser profile and certificate constraints.
set -euo pipefail
root="$(cd "$(dirname "$0")/.." && pwd)"
stage="$(cd "$1" && pwd -P)"
# git apply in the archived native/src tree must not discover the APK
# repository above build/. Otherwise Git silently skips all Neqo hunks.
export GIT_CEILING_DIRECTORIES="$stage${GIT_CEILING_DIRECTORIES:+:$GIT_CEILING_DIRECTORIES}"
arch="${2:-arm64}"
source_dir="$stage/VetroffProxy"
export ANDROID_NDK_HOME="$ANDROID_HOME/ndk/30.0.16248370"
read -r revision tag < <(python3 - "$root/cores.lock.json" <<'PY'
import json, sys
with open(sys.argv[1]) as f:
    core = json.load(f)["VetroffProxy"]
print(core["commit"], core["tag"])
PY
)
[[ "$revision" =~ ^[0-9a-f]{40}$ ]]
if [[ "$tag" =~ ^v[0-9]+[.][0-9]+[.][0-9]+$ ]]; then
    ref="refs/tags/$tag"
elif [[ "$tag" =~ ^dev-([0-9a-f]{7,40})$ && "$revision" == "${BASH_REMATCH[1]}"* ]]; then
    ref="$revision"
else
    echo "VetroffProxy lock has an invalid tag or dev revision" >&2
    exit 1
fi
git init -q "$source_dir"
git -C "$source_dir" fetch --quiet --depth=1 https://github.com/SawaMEN/VetroffProxy.git "$ref"
git -C "$source_dir" checkout --quiet --detach FETCH_HEAD
test "$(git -C "$source_dir" rev-parse HEAD)" = "$revision"

# Adapt only the build driver. Keep the upstream checkout clean and its
# pinned dependency, ELF, AAR and license checks intact. Include Go TLS for
# existing links that explicitly select it, alongside NSS and Neqo.
export VETROFF_SOURCE="$source_dir" VETROFF_PROBE="$root/tools/vetroff-probe"
python3 - "$source_dir/scripts/build_android_mozilla.sh" "$stage/native-build.sh" <<'PY'
from pathlib import Path
import sys
driver = Path(sys.argv[1]).read_text()
for old, new in [
    ('cd "$(dirname "$0")/.."', 'cd "$VETROFF_SOURCE"'),
    ('tags=nss,neqo,mozilla', 'tags=nss,neqo'),
    ('git apply rust/candidates/neqo-0.37.0/bridge-compatibility.patch',
     'git apply rust/candidates/neqo-0.37.0/bridge-compatibility.patch\n'
     """grep -Fxq 'const Version = "0.37.0"' internal/neqo/api.go"""),
    ('cd "$src"', 'cd "$src"\ncp "$VETROFF_PROBE"/*.go android/sdk/\n'
                  'cp -R "$VETROFF_PROBE/clientprobe" internal/\n'
                  'cp "$VETROFF_PROBE/tun/latency.go" host/tun/androidtun/'),
]:
    if driver.count(old) != 1:
        raise SystemExit("VetroffProxy build contract changed")
    driver = driver.replace(old, new)
Path(sys.argv[2]).write_text(driver)
PY
# First exercise the old portable build without Android or a remote server.
mkdir "$stage/portable"
git -C "$source_dir" archive HEAD | tar -xf - -C "$stage/portable"
cp "$VETROFF_PROBE"/*.go "$stage/portable/android/sdk/"
cp -R "$VETROFF_PROBE/clientprobe" "$stage/portable/internal/"
(cd "$stage/portable" && go test -mod=readonly ./android/sdk ./internal/clientprobe -run '^(TestPanelH2Links|TestProbeRejectsMalformedLink|TestLatency|TestInspect|TestAudit)$' -v)
bash "$stage/native-build.sh" "$stage/native" "$arch"
(cd "$stage/native/package" && sha256sum -c SHA256SUMS)
