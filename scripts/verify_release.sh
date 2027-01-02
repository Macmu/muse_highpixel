#!/bin/sh
# Local/CI sanity checks for release tags and shell assets.
set -eu
assert_no_match() {
    desc="$1"; shift
    if "$@" >/dev/null 2>&1; then
        echo "unexpected match: $desc" >&2
        exit 1
    fi
}
assert_no_apk_entry() {
    if unzip -l module/system/app/AiCompositionOnly/AiCompositionOnly.apk | grep -q "$1"; then
        echo "unexpected APK entry: $1" >&2
        exit 1
    fi
}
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
test ! -e module/payload/x10_basictone
test ! -e module/payload/ipu
test ! -e AiCompositionOnly/app/src/main/jniLibs/arm64-v8a/libmuse_gallery_compat.so
test ! -e AiCompositionOnly/app/src/main/jniLibs/arm64-v8a/libmuse_capture_compat.so
test ! -e AiCompositionOnly/app/src/main/jniLibs/arm64-v8a/libmuse_palette_x10.so
test ! -e AiCompositionOnly/app/src/main/jniLibs/arm64-v8a/libsharebuffer.so
test ! -e AiCompositionOnly/app/src/main/assets/native_init
test -s module/bin/compat.sh
grep -q 'EXPECTED_GALLERY_VER="17.31.17"' module/bin/compat.sh
assert_no_match 'legacy palette code' grep -q '17.24.80\|replaceSdkLoader\|p010PathOnly\|muse_palette_x10\|muse_gallery_compat\|muse_capture_compat' AiCompositionOnly/app/src/main/java/local/jiege/aicomposition/palette/PaletteHooks.java
assert_no_match 'x10/ipu staging code' grep -q 'STOCK_NATIVE_PALETTE\|x10_basictone\|payload/ipu' module/post-fs-data.sh module/service.sh module/bin/setconfig.sh
grep -q 'reused cached beauty289 fb_model' module/post-fs-data.sh
grep -q 'c693cae49bef71' module/post-fs-data.sh
grep -q 'gallery mismatch; palette disabled' module/service.sh
assert_no_match 'natural config key' grep -q 'natural_enable' module/config.prop
assert_no_match 'natural WebUI' grep -q 'natural_enable' module/webroot/index.html
assert_no_match 'natural setconfig' grep -q 'natural_enable' module/bin/setconfig.sh
grep -q 'persist.camera.hybridraw.SunsetEnhance 0' module/post-fs-data.sh
grep -q 'persist.camera.hybridraw.SunsetEnhance 0' module/uninstall.sh
unzip -tq module/system/app/AiCompositionOnly/AiCompositionOnly.apk >/dev/null
assert_no_apk_entry 'libmuse_natural.so'
assert_no_apk_entry 'libmuse_palette_x10.so'
assert_no_apk_entry 'lib/sharebuffer.so'
assert_no_apk_entry 'assets/native_init'
echo "verify_release ok: $TAG"
