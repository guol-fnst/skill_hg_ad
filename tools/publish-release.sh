#!/usr/bin/env bash
set -euo pipefail
cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.."
repo=guol-fnst/skill_hg_ad
version=${1:?Usage: publish-release.sh VERSION}
[[ "$version" =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]] || { echo 'Invalid release version' >&2; exit 1; }
tag="v$version"
sha=$(git rev-parse HEAD)
for file in build/hongguo-swipe.apk build/hongguo-swipe-ocr-test.apk; do
    [[ -s "$file" ]] || { echo "Missing release asset: $file" >&2; exit 1; }
done
notes=$(mktemp "$PWD/build/release-notes.XXXXXXXX")
trap 'rm -f -- "$notes"' EXIT
printf '自动构建版本 %s\n\nCommit: %s\n\n- hongguo-swipe.apk：正式版\n- hongguo-swipe-ocr-test.apk：独立 OCR 测试版\n\n公开下载，无需 GitHub 令牌。\n' "$version" "$sha" > "$notes"
if gh release view "$tag" --repo "$repo" --json isDraft --jq .isDraft > build/release-draft-state.txt 2>/dev/null; then
    [[ "$(cat build/release-draft-state.txt)" == true ]] || { echo "Refusing to replace published release $tag; choose a new version" >&2; exit 1; }
    target=$(gh api "repos/$repo/releases/tags/$tag" --jq .target_commitish)
    [[ "$target" == "$sha" ]] || { echo 'Existing draft belongs to another commit' >&2; exit 1; }
else
    gh release create "$tag" --repo "$repo" --target "$sha" --title "$tag" --notes-file "$notes" --draft
fi
(
    cd build
    sha256sum hongguo-swipe.apk > hongguo-swipe.apk.sha256
    sha256sum hongguo-swipe-ocr-test.apk > hongguo-swipe-ocr-test.apk.sha256
)
gh release upload "$tag" build/hongguo-swipe.apk build/hongguo-swipe-ocr-test.apk \
    build/hongguo-swipe.apk.sha256 build/hongguo-swipe-ocr-test.apk.sha256 --repo "$repo" --clobber
# Make Latest visible only after both channels and their checksums are available.
gh release edit "$tag" --repo "$repo" --draft=false --latest
printf 'Published https://github.com/%s/releases/tag/%s\n' "$repo" "$tag"
