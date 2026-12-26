#!/usr/bin/env bash
set -euo pipefail

root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
sdk="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
: "${sdk:?Set ANDROID_HOME to an Android SDK with platform 35 and build-tools 35.0.0}"
build_tools="$sdk/build-tools/35.0.0"
ndk="${ANDROID_NDK_HOME:-$sdk/ndk/29.0.14206865}"
android_jar="$sdk/platforms/android-35/android.jar"
src="$root/android/app/src/main"
out="$root/build"
mkdir -p "$out"
kotlin_home="$(bash "$root/tools/prepare-kotlin.sh" "$out/tooling")"
zxing="$(bash "$root/tools/prepare-zxing.sh" "$out/tooling")"
stage="$(mktemp -d "$out/android.XXXXXXXX")"
trap 'rm -rf "$stage"' EXIT

python3 "$root/tools/fetch-cores.py" "$out/cores" --all
archive="$out/cores/$(python3 -c 'import json,sys; print(json.load(open(sys.argv[1]))["VetroffProxy"]["asset"])' "$root/cores.lock.json")"
mkdir -p "$stage/assets/licenses" "$stage/lib/arm64-v8a"
unzip -p "$archive" vetroff-tun.aar > "$stage/vetroff-tun.aar"
unzip -p "$stage/vetroff-tun.aar" classes.jar > "$stage/core.jar"
unzip -p "$stage/vetroff-tun.aar" jni/arm64-v8a/libgojni.so > "$stage/lib/arm64-v8a/libgojni.so"
unzip -p "$archive" LICENSE > "$stage/assets/licenses/VetroffProxy.txt"
unzip -p "$archive" gVisor-LICENSE > "$stage/assets/licenses/gVisor.txt"

asset_name() {
    python3 -c 'import json,sys; print(json.load(open(sys.argv[1]))[sys.argv[2]]["asset"])'         "$root/cores.lock.json" "$1"
}
native="$stage/lib/arm64-v8a"
unzip -p "$out/cores/$(asset_name NaiveProxy)" lib/arm64-v8a/libnaive.so > "$native/libnaive.so"
cp "$out/cores/$(asset_name Hysteria2)" "$native/libhysteria.so"
tar -xOzf "$out/cores/$(asset_name Mieru)" mieru > "$native/libmieru.so"

bash "$root/tools/build-bridge.sh" "$ndk" "$out"
cp "$out/hev-libs/arm64-v8a/libhev-socks5-tunnel.so" "$native/"
android_clang=("$ndk"/toolchains/llvm/prebuilt/*/bin/aarch64-linux-android29-clang)
test -x "${android_clang[0]}"
CC="${android_clang[0]}" bash "$root/tools/build-sudoku.sh" "$root" "$stage" "$native/libvetroff_sudoku_adapter.so"
CC="${android_clang[0]}" bash "$root/tools/build-vetroff-probe.sh" "$root" "$stage" "$native/libvetroff_probe.so"

cp "$stage/sudoku/LICENSE" "$stage/assets/licenses/Sudoku.txt"
cp "$out/hev/LICENSE" "$stage/assets/licenses/hev-socks5-tunnel.txt"
for component in hev-task-system lwip yaml; do
    cp "$out/hev/third-part/$component/LICENSE" "$stage/assets/licenses/$component.txt"
done
cp "$root/tools/licenses/"*.txt "$stage/assets/licenses/"
cp "$root/cores.lock.json" "$stage/assets/"
if [[ -d "$src/assets" ]]; then
    cp -r "$src/assets/"* "$stage/assets/"
fi
cp "$kotlin_home/license/LICENSE.txt" "$stage/assets/licenses/Kotlin.txt"
cp "$kotlin_home/license/NOTICE.txt" "$stage/assets/licenses/Kotlin-NOTICE.txt"


"$build_tools/aapt2" compile --dir "$src/res" -o "$stage/resources.zip"
mkdir -p "$stage/generated" "$stage/r-classes"
"$build_tools/aapt2" link -I "$android_jar" --manifest "$src/AndroidManifest.xml" \
    --java "$stage/generated" -A "$stage/assets" -o "$stage/unsigned.apk" "$stage/resources.zip"
javac --release 17 -classpath "$android_jar" -d "$stage/r-classes" \
    "$stage/generated/app/vetroff/client/R.java"
jar cf "$stage/resources.jar" -C "$stage/r-classes" .

bash "$root/tools/build-core.sh" "$stage/vetroff-core.jar"
"$kotlin_home/bin/kotlinc" "$src/kotlin" -no-reflect -jvm-target 17 -module-name vetroff_android \
    -classpath "$android_jar:$stage/core.jar:$stage/vetroff-core.jar:$stage/resources.jar:$zxing" -d "$stage/app.jar"
"$build_tools/d8" --min-api 29 --lib "$android_jar" --output "$stage" \
    "$stage/app.jar" "$stage/resources.jar" "$stage/vetroff-core.jar" "$stage/core.jar" \
    "$kotlin_home/lib/kotlin-stdlib.jar" "$zxing"
# Native libraries are extracted at install time (extractNativeLibs=true).
# Compress the APK distribution without modifying any upstream ELF binary.
(cd "$stage" && zip -q unsigned.apk classes*.dex && zip -q -9 unsigned.apk lib/arm64-v8a/*.so)
"$build_tools/zipalign" -P 16 -f 4 "$stage/unsigned.apk" "$stage/aligned.apk"

if [[ "${VETROFF_RELEASE:-0}" == 1 ]]; then
    : "${VETROFF_KEYSTORE:?Release keystore required}"
    : "${VETROFF_KEY_ALIAS:?Release key alias required}"
    : "${VETROFF_STORE_PASSWORD:?Release keystore password required}"
    : "${VETROFF_KEY_PASSWORD:?Release key password required}"
    key="$VETROFF_KEYSTORE"
    alias="$VETROFF_KEY_ALIAS"
    apk="VetrOFF-Android-arm64.apk"
else
    key="$out/debug.keystore"
    alias=androiddebugkey
    apk="VetrOFF-Android-arm64-debug.apk"
    export VETROFF_STORE_PASSWORD=android VETROFF_KEY_PASSWORD=android
    if [[ ! -f "$key" ]]; then
        keytool -genkeypair -keystore "$key" -storepass android -keypass android -alias androiddebugkey \
            -dname "CN=Android Debug,O=Android,C=US" -keyalg RSA -keysize 2048 -validity 10000
    fi
fi
"$build_tools/apksigner" sign --ks "$key" --ks-pass env:VETROFF_STORE_PASSWORD --key-pass env:VETROFF_KEY_PASSWORD \
    --ks-key-alias "$alias" --out "$stage/$apk" "$stage/aligned.apk"
"$build_tools/apksigner" verify --print-certs "$stage/$apk"
"$build_tools/zipalign" -c -P 16 4 "$stage/$apk"
python3 "$root/tools/apk-size-report.py" "$stage/$apk" > "$out/apk-size-report.json"
mv "$stage/$apk" "$out/"
tar -czf "$out/sudoku-v0.5.2-2-android-source.tar.gz" --exclude=.git -C "$stage" sudoku
echo "$out/$apk"
