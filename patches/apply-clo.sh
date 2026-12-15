#!/bin/bash
# Fixes outside the device tree that a CLO/AOSPA (Penguin OS) build of Tetris needs.
# Idempotent; re-run on every build so repo sync never drops them.
P=device/nothing/Tetris/patches
[ -f vendor/aospa/target/product/aospa-target.mk ] || exit 0
# Recovery: AOSPA's minui DRM backend is Qualcomm SDE-only; use LineageOS's generic one on MediaTek.
M=bootable/recovery/minui
if ! cmp -s $P/recovery-minui/graphics_drm.cpp $M/graphics_drm.cpp || ! cmp -s $P/recovery-minui/graphics_drm.h $M/graphics_drm.h; then
  cp $P/recovery-minui/graphics_drm.cpp $P/recovery-minui/graphics_drm.h $M/
fi
# Android 17 labels /sys/class/powercap itself; MediaTek's duplicate labels break precompiled_sepolicy.
G=device/mediatek/sepolicy_vndr/base/vendor/genfs_contexts
if grep -qs "^genfscon sysfs /class/powercap " "$G"; then
  sed -i '/^genfscon sysfs \/class\/powercap /d; /^genfscon sysfs \/devices\/virtual\/powercap /d' "$G"
fi
# AOSPA's build has no add-radio-file-sha1-checked (Lineage's); calling it silently adds nothing.
V=vendor/nothing/Tetris/Android.mk
if ! grep -q "define add-radio-file-sha1-checked" build/make/core/definitions.mk && grep -q "add-radio-file-sha1-checked" "$V" 2>/dev/null; then
  sed -i -E 's/\$\(call add-radio-file-sha1-checked,([^,]+),[0-9a-f]+\)/$(call add-radio-file,\1)/' "$V"
fi
# libsink-mtk (IMS video) needs the Android 14/15 AudioTrack constructor with IAudioTrackCallback.
A=hardware/lineage/compat/libaudioclient/AudioTrack.cpp
if [ -f "$A" ] && ! grep -q "used by MediaTek libsink-mtk" "$A"; then
  python3 - "$A" "$P/audioclient-shim/IAudioTrackCallback.cpp" <<'PY'
import sys
p, add = sys.argv[1], open(sys.argv[2]).read()
s = open(p).read(); i = s.rfind("}  // namespace android")
if i < 0: sys.exit(0)
open(p, "w").write(s[:i] + add + s[i:])
PY
fi
exit 0
