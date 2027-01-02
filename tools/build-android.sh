#!/usr/bin/env bash
set -euo pipefail

root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
sdk="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
: "${sdk:?Set ANDROID_HOME to an Android SDK with platform 37.2 and build-tools 37.0.0}"
build_tools="$sdk/build-tools/37.0.0"
if [[ ! -d "$build_tools" ]]; then
    build_tools="$(find "$sdk/build-tools" -mindepth 1 -maxdepth 1 -type d | sort -V | tail -n 1)"
fi
ndk="${ANDROID_NDK_HOME:-$sdk/ndk/30.0.16248370}"
if [[ ! -d "$ndk" ]]; then
    ndk="$(find "$sdk/ndk" -mindepth 1 -maxdepth 1 -type d 2>/dev/null | sort -V | tail -n 1)"
fi
app_dir="$root/android/app"
out="$root/build"
mkdir -p "$out"
stage="$(mktemp -d "$out/android.XXXXXXXX")"
trap 'rm -rf "$stage"' EXIT

# 1. Build and test pure JVM core module
bash "$root/tools/build-core.sh" "$out/vetroff-core.jar"

# 2. Fetch pinned assets and build VetroffProxy from the pinned source
python3 "$root/tools/fetch-cores.py" "$out/cores"
asset_name() {
    python3 -c 'import json,sys; print(json.load(open(sys.argv[1]))[sys.argv[2]]["asset"])' \
        "$root/cores.lock.json" "$1"
}

libs_dir="$app_dir/libs"
jni_dir="$app_dir/src/main/jniLibs/arm64-v8a"
assets_dir="$app_dir/src/main/assets"
licenses_dir="$assets_dir/licenses"
rm -rf "$libs_dir" "$jni_dir" "$licenses_dir"
mkdir -p "$libs_dir" "$jni_dir" "$licenses_dir"

cp "$out/vetroff-core.jar" "$libs_dir/vetroff-core.jar"

bash "$root/tools/build-vetroff.sh" "$stage"
native="$stage/native/package"
cp "$native/vetroff-mozilla-arm64.aar" "$libs_dir/"
cp "$native/LICENSE" "$licenses_dir/VetroffProxy.txt"
cp "$native/THIRD_PARTY_NOTICES.txt" "$licenses_dir/VetroffProxy-NOTICES.txt"
mkdir "$licenses_dir/vetroff"
cp -R "$native/licenses" "$native/THIRD_PARTY_NOTICES.txt" "$native/rust-dependencies.json" "$licenses_dir/vetroff/"

unzip -p "$out/cores/$(asset_name NaiveProxy)" lib/arm64-v8a/libnaive.so > "$jni_dir/libnaive.so"
cp "$out/cores/$(asset_name Hysteria2)" "$jni_dir/libhysteria.so"
tar -xOzf "$out/cores/$(asset_name Mieru)" mieru > "$jni_dir/libmieru.so"

# 3. Build native hev-socks5-tunnel bridge, and Sudoku adapter
bash "$root/tools/build-bridge.sh" "$ndk" "$out"
cp "$out/hev-libs/arm64-v8a/libhev-socks5-tunnel.so" "$jni_dir/"

android_clang=("$ndk"/toolchains/llvm/prebuilt/*/bin/aarch64-linux-android29-clang)
test -x "${android_clang[0]}"
CC="${android_clang[0]}" bash "$root/tools/build-sudoku.sh" "$root" "$stage" "$jni_dir/libvetroff_sudoku_adapter.so"

# 4. Stage licenses & pinned core manifest
cp "$stage/sudoku/LICENSE" "$licenses_dir/Sudoku.txt"
cp "$out/hev/LICENSE" "$licenses_dir/hev-socks5-tunnel.txt"
for component in hev-task-system lwip yaml; do
    cp "$out/hev/third-part/$component/LICENSE" "$licenses_dir/$component.txt"
done
cp "$root/tools/licenses/"*.txt "$licenses_dir/"
cp "$root/cores.lock.json" "$assets_dir/cores.lock.json"

# 5. Build Jetpack Compose Material 3 APK with Gradle (R8 minified release build)
if [[ "${VETROFF_RELEASE:-0}" == 1 ]]; then
    : "${VETROFF_KEYSTORE:?Release keystore required}"
    : "${VETROFF_KEY_ALIAS:?Release key alias required}"
    : "${VETROFF_STORE_PASSWORD:?Release keystore password required}"
    : "${VETROFF_KEY_PASSWORD:?Release key password required}"
    apk="VetrOFF-Android-arm64.apk"
else
    apk="VetrOFF-Android-arm64-debug.apk"
fi

(cd "$root/android" && ANDROID_HOME="$sdk" ./gradlew --no-daemon :app:assembleRelease)
built_apk="$app_dir/build/outputs/apk/release/app-release.apk"
test -f "$built_apk"

cp "$built_apk" "$stage/$apk"
"$build_tools/apksigner" verify --print-certs "$stage/$apk"
"$build_tools/zipalign" -c -P 16 4 "$stage/$apk"
# Confirm Gradle packaged the complete native dependency set.
python3 - "$native/vetroff-mozilla-arm64.aar" "$stage/$apk" "$root/cores.lock.json" <<'PY'
from pathlib import Path
import sys, zipfile
with zipfile.ZipFile(sys.argv[1]) as aar, zipfile.ZipFile(sys.argv[2]) as apk:
    if apk.read("assets/cores.lock.json") != Path(sys.argv[3]).read_bytes():
        raise SystemExit("Packaged core versions differ from cores.lock.json")
    expected = {p.replace("jni/", "lib/", 1) for p in aar.namelist() if p.endswith(".so")}
    missing = expected.difference(apk.namelist())
    if missing or "lib/arm64-v8a/libgojni.so" not in expected:
        raise SystemExit(f"Incomplete VetroffProxy JNI package: {sorted(missing)}")
PY
python3 "$root/tools/apk-size-report.py" "$stage/$apk" > "$out/apk-size-report.json"
mv "$stage/$apk" "$out/$apk"
tar -czf "$out/sudoku-v0.5.2-2-android-source.tar.gz" --exclude=.git -C "$stage" sudoku
echo "$out/$apk"
