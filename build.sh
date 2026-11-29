#!/usr/bin/env bash
set -euo pipefail
cd -- "$(dirname -- "${BASH_SOURCE[0]}")"
sdk=${ANDROID_SDK_ROOT:-${ANDROID_HOME:-/opt/android-sdk}}
tools="$sdk/build-tools/35.0.0"
publish=${HONGGUO_PUBLISH_DIR:-/mnt/disk/filebrowser/software}
key_dir=${HONGGUO_SIGNING_DIR:-"${XDG_DATA_HOME:-$HOME/.local/share}/hongguo-swipe"}
for cmd in java gh python3 flock; do command -v "$cmd" >/dev/null || { echo "Missing $cmd" >&2; exit 1; }; done
for file in "$key_dir/release.p12" "$key_dir/store.pass" "$key_dir/test-debug.keystore"; do
    [[ -s "$file" ]] || { echo "Missing persistent signing file: $file" >&2; exit 1; }
done
for tool in aapt apksigner zipalign; do [[ -x "$tools/$tool" ]] || { echo "Missing $tools/$tool" >&2; exit 1; }; done
exec 9>"$key_dir/build.lock"
flock -x 9
mkdir -p build "$publish"
if [[ -n "${HONGGUO_RELEASE_VERSION:-}" && -n "${HONGGUO_RELEASE_VERSION_CODE:-}" ]]; then
    version=$HONGGUO_RELEASE_VERSION
    code=$HONGGUO_RELEASE_VERSION_CODE
else
    latest=$(gh release list --repo guol-fnst/skill_hg_ad --exclude-drafts --exclude-pre-releases --limit 1 --json tagName --jq '.[0].tagName // ""')
    metadata=$(python3 tools/release-version.py --latest "$latest")
    version=$(sed -n 's/^version=//p' <<< "$metadata")
    code=$(sed -n 's/^version_code=//p' <<< "$metadata")
fi
[[ "$version" =~ ^[0-9]+\.[0-9]+\.[0-9]+$ && "$code" =~ ^[0-9]+$ ]] || { echo 'Invalid release version' >&2; exit 1; }
ANDROID_HOME="$sdk" HONGGUO_TEST_KEYSTORE="$key_dir/test-debug.keystore" bash ./gradlew \
    :app:assembleProductionRelease :app:assembleExperimentDebug \
    "-PreleaseVersionName=$version" "-PreleaseVersionCode=$code" --console plain
work=$(mktemp -d "$PWD/build/work.XXXXXXXX")
trap 'rm -rf -- "$work"' EXIT
unsigned=app/build/outputs/apk/production/release/app-production-release-unsigned.apk
"$tools/zipalign" -f 4 "$unsigned" "$work/aligned.apk"
"$tools/apksigner" sign --ks "$key_dir/release.p12" --ks-key-alias hongguo-swipe \
    --ks-pass "file:$key_dir/store.pass" --out "$work/hongguo-swipe.apk" "$work/aligned.apk"
"$tools/apksigner" verify --verbose "$work/hongguo-swipe.apk"
"$tools/zipalign" -c 4 "$work/hongguo-swipe.apk"
install -m 0644 "$work/hongguo-swipe.apk" build/hongguo-swipe.apk
install -m 0644 app/build/outputs/apk/experiment/debug/app-experiment-debug.apk build/hongguo-swipe-ocr-test.apk
"$tools/apksigner" verify --verbose build/hongguo-swipe-ocr-test.apk
install -m 0644 build/hongguo-swipe.apk "$publish/hongguo-swipe.apk"
install -m 0644 build/hongguo-swipe-ocr-test.apk "$publish/hongguo-swipe-ocr-test.apk"
if [[ "${HONGGUO_PUBLISH_RELEASE:-1}" == 1 ]]; then bash tools/publish-release.sh "$version"; fi
