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
sh -n module/uninstall.sh
sh -n scripts/smoke_check.sh
grep -q 'package_cache' module/customize.sh
grep -q "out.indexOf('enable=' + en)" module/webroot/index.html
grep -q "当前版本 $TAG / versionCode" README.md
grep -q "当前模块版本 \*\*$TAG\*\*" module/README.md
test -s module/system/app/AiCompositionOnly/AiCompositionOnly.apk
test -s module/lib/libmuse_photo_v2.so
test -d module/payload/beauty289
test "$(find module/payload/beauty289 -type f | wc -l | tr -d ' ')" = "60"
test -s module/zygisk/arm64-v8a.so
test ! -e module/payload/natural
test ! -e module/lib/libmuse_natural.so
test ! -e AiCompositionOnly/app/src/main/jniLibs/arm64-v8a/libmuse_natural.so
test ! -e AiCompositionOnly/app/src/main/java/local/jiege/aicomposition/natural
test ! -e native/natural
! grep -q 'libmuse_natural.so' AiCompositionOnly/app/src/main/assets/native_init
grep -qx 'libmuse_gallery_compat.so' AiCompositionOnly/app/src/main/assets/native_init
! grep -q 'natural_enable' module/config.prop
! grep -q 'natural_enable' module/webroot/index.html
! grep -q 'natural_enable' module/bin/setconfig.sh
grep -q 'persist.camera.hybridraw.SunsetEnhance 0' module/post-fs-data.sh
grep -q 'persist.camera.hybridraw.SunsetEnhance 0' module/uninstall.sh
unzip -tq module/system/app/AiCompositionOnly/AiCompositionOnly.apk >/dev/null
! unzip -l module/system/app/AiCompositionOnly/AiCompositionOnly.apk | grep -q 'libmuse_natural.so'
! unzip -p module/system/app/AiCompositionOnly/AiCompositionOnly.apk assets/native_init | grep -q 'libmuse_natural.so'
echo "verify_release ok: $TAG"
