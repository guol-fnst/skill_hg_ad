#!/usr/bin/env bash
set -euo pipefail
cd -- "$(dirname -- "${BASH_SOURCE[0]}")"

sdk=${ANDROID_SDK_ROOT:-${ANDROID_HOME:-/opt/android-sdk}}
tools="$sdk/build-tools/35.0.0"
platform="$sdk/platforms/android-35/android.jar"
publish=/mnt/disk/filebrowser/software
key_dir=${HONGGUO_SIGNING_DIR:-"${XDG_DATA_HOME:-$HOME/.local/share}/hongguo-swipe"}
apk_name=hongguo-swipe.apk
for cmd in java javac jar keytool openssl zip flock; do
    command -v "$cmd" >/dev/null || { echo "缺少构建工具 $cmd" >&2; exit 1; }
done
for file in "$tools"/{aapt2,d8,zipalign,apksigner}; do
    [[ -x "$file" ]] || { echo "缺少 Android 构建工具 $file" >&2; exit 1; }
done
[[ -r "$platform" ]] || { echo "缺少 Android 35 SDK $platform" >&2; exit 1; }

mkdir -p build "$publish"
(umask 077; mkdir -p "$key_dir")
(
    umask 077
    flock -x 9
    if [[ ! -e "$key_dir/release.p12" ]]; then
        if [[ ! -s "$key_dir/store.pass" ]]; then
            openssl rand -hex 24 > "$key_dir/store.pass"
        fi
        keytool -genkeypair -keystore "$key_dir/release.p12" -storetype PKCS12 \
            -storepass:file "$key_dir/store.pass" -alias hongguo-swipe \
            -keyalg RSA -keysize 3072 -validity 10000 -dname 'CN=Hongguo Swipe'
    fi
) 9>"$key_dir/build.lock"

work=$(mktemp -d "$PWD/build/work.XXXXXXXX")
staged=
trap 'rm -rf -- "$work"; if [[ -n "$staged" ]]; then rm -f -- "$staged"; fi' EXIT
mkdir "$work/generated" "$work/classes" "$work/dex"
"$tools/aapt2" compile --dir app/src/main/res -o "$work/resources.zip"
"$tools/aapt2" link -I "$platform" --manifest app/src/main/AndroidManifest.xml \
    --java "$work/generated" -o "$work/resources.apk" "$work/resources.zip"

mapfile -d '' sources < <(find app/src/main/java "$work/generated" -name '*.java' -print0)
javac --release 17 -encoding UTF-8 -classpath "$platform" -d "$work/classes" "${sources[@]}"
jar --create --file "$work/classes.jar" -C "$work/classes" .
"$tools/d8" --release --min-api 24 --lib "$platform" --output "$work/dex" "$work/classes.jar"
zip -q -j "$work/resources.apk" "$work/dex/classes.dex"
"$tools/zipalign" -f 4 "$work/resources.apk" "$work/aligned.apk"
"$tools/apksigner" sign --ks "$key_dir/release.p12" --ks-key-alias hongguo-swipe \
    --ks-pass "file:$key_dir/store.pass" --out "$work/$apk_name" "$work/aligned.apk"
"$tools/apksigner" verify --verbose "$work/$apk_name"
"$tools/zipalign" -c 4 "$work/$apk_name"
staged=$(mktemp "$publish/.${apk_name}.XXXXXXXX")
install -m 0644 "$work/$apk_name" "$staged"
mv -fT -- "$staged" "$publish/$apk_name"
install -m 0644 "$work/$apk_name" "build/$apk_name"
printf 'APK 已发布到 %s/%s\n' "$publish" "$apk_name"
