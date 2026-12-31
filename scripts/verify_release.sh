#!/bin/sh
# Local/CI sanity checks for release tags and shell assets.
set -eu
TAG="${1:-$(grep '^version=' module/module.prop | head -1 | cut -d= -f2)}"
MOD_VER=$(grep '^version=' module/module.prop | head -1 | cut -d= -f2)
[ "$TAG" = "$MOD_VER" ] || { echo "tag $TAG != module.prop $MOD_VER" >&2; exit 1; }
sh -n module/service.sh
sh -n module/post-fs-data.sh
sh -n module/bin/setconfig.sh
sh -n module/customize.sh
test -s module/system/app/AiCompositionOnly/AiCompositionOnly.apk
test -s module/lib/libmuse_photo_v2.so
test -d module/payload/beauty289
test "$(find module/payload/beauty289 -type f | wc -l | tr -d ' ')" = "60"
test -s module/zygisk/arm64-v8a.so
unzip -tq module/system/app/AiCompositionOnly/AiCompositionOnly.apk >/dev/null
echo "verify_release ok: $TAG"
