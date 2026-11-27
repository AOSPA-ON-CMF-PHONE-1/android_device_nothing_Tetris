#!/bin/bash
# Tetris (CMF Phone 1) -> AOSPA one-shot setup. Run from AOSPA root after repo sync:
#   bash device/nothing/Tetris/aospa/setup.sh
cd "${1:-$PWD}" || exit 1
DT=device/nothing/Tetris
SRC=$DT/aospa
LOS_BRANCH=${LOS_BRANCH:-lineage-24.0}
say() { echo -e "\n=== $*"; }
[ -f "$SRC/aospa_Tetris.mk" ] || { echo "ERROR: run from AOSPA root"; exit 1; }

say "1/6 AOSPA product"
mkdir -p vendor/aospa/products/Tetris
cp -f "$SRC/aospa_Tetris.mk" "$SRC/beans.xml" vendor/aospa/products/Tetris/
if ! grep -q "Tetris/aospa_Tetris.mk" vendor/aospa/products/AndroidProducts.mk; then
cat >> vendor/aospa/products/AndroidProducts.mk <<'EOT'

PRODUCT_MAKEFILES += $(LOCAL_DIR)/Tetris/aospa_Tetris.mk
COMMON_LUNCH_CHOICES += aospa_Tetris-userdebug aospa_Tetris-eng
EOT
echo registered; else echo already registered; fi

say "2/6 Lineage helper repos"
[ -d device/lineage/sepolicy ] || git clone -q --depth=1 -b "$LOS_BRANCH" https://github.com/LineageOS/android_device_lineage_sepolicy device/lineage/sepolicy
[ -d hardware/google/pixel ] || git clone -q --depth=1 -b "$LOS_BRANCH" https://github.com/LineageOS/android_hardware_google_pixel hardware/google/pixel
[ -f hardware/google/pixel/touch/Android.bp ] && mv hardware/google/pixel/touch/Android.bp hardware/google/pixel/touch/Android.bp.off
echo done

say "3/6 python patches"
python3 - <<'EOT'
import re, os
def patch(path, fn, label):
    if not os.path.exists(path):
        print(label, ": file missing, skipped"); return
    s = open(path).read()
    n = fn(s)
    if n is None or n == s:
        print(label, ": nothing to do"); return
    if not os.path.exists(path + ".bak"):
        open(path + ".bak", "w").write(s)
    open(path, "w").write(n)
    print(label, ": patched")
def richtap(s):
    return re.sub(r'cc_prebuilt_library_shared \{\n    name: "vendor\.aac\.hardware\.richtap\.vibrator-V2-ndk",.*?\n\}\n\n', '', s, count=1, flags=re.S)
def shim(s):
    return re.sub(r'cc_library_shared \{\n    name: "libcodec2_hidl_shim",.*?\n\}\n\n', '', s, count=1, flags=re.S)
def recov(s):
    old = ("ifneq ($(TARGET_NO_RECOVERY), true)\nINSTALLED_RECOVERYIMAGE_TARGET := $(PRODUCT_OUT)/recovery.img\n"
           "else\nINSTALLED_RECOVERYIMAGE_TARGET :=\nendif\n")
    new = ("ifneq ($(TARGET_NO_RECOVERY), true)\nifneq ($(BOARD_MOVE_RECOVERY_RESOURCES_TO_VENDOR_BOOT), true)\n"
           "INSTALLED_RECOVERYIMAGE_TARGET := $(PRODUCT_OUT)/recovery.img\nelse\nINSTALLED_RECOVERYIMAGE_TARGET :=\nendif\n"
           "else\nINSTALLED_RECOVERYIMAGE_TARGET :=\nendif\n")
    return s.replace(old, new)
patch("vendor/nothing/Tetris/Android.bp", richtap, "richtap prebuilt")
patch("hardware/lineage/compat/Android.bp", shim, "compat libcodec2_hidl_shim")
patch("device/qcom/common/generate_extra_images.mk", recov, "qcom recovery.img")
EOT

say "4/6 sepolicy types"
f=$DT/sepolicy/vendor/sysfs_supply.te
mkdir -p "$(dirname "$f")"
if [ ! -f "$f" ]; then
cat > "$f" <<'EOT'
type vendor_sysfs_battery_supply, fs_type, sysfs_type;
type vendor_sysfs_usb_supply, fs_type, sysfs_type;
EOT
echo created; else echo exists; fi

say "5/6 kernel repo check"
grep -q 'name: "generated_kernel_headers"' device/nothing/Tetris-kernel/Android.bp 2>/dev/null && echo "headers OK" || echo "WARNING: Tetris-kernel/Android.bp missing headers modules"
grep -q "Image:kernel" device/nothing/Tetris-kernel/kernel.mk 2>/dev/null && echo "kernel copy OK" || echo "WARNING: Tetris-kernel/kernel.mk missing Image:kernel"

say "6/6 disable Qualcomm-only Android.bp (loop)"
if [ "${SKIP_QCOM:-0}" = "1" ]; then echo skipped; else
source build/envsetup.sh >/dev/null 2>&1
lunch aospa_Tetris-userdebug >/dev/null 2>&1
for i in $(seq 1 25); do
  m nothing > /tmp/soong_setup.log 2>&1 && { echo "analysis OK after $i rounds"; break; }
  grep -oE '^error: [^: ]+Android\.bp' /tmp/soong_setup.log | sed 's/^error: //' | sort -u > /tmp/errs_setup.txt
  Q=$(grep -E '^(vendor|hardware)/qcom' /tmp/errs_setup.txt)
  O=$(grep -vE '^(vendor|hardware)/qcom' /tmp/errs_setup.txt)
  if [ -n "$O" ]; then echo "NON-QCOM errors:"; echo "$O"; break; fi
  if [ -z "$Q" ]; then echo "stopped, other error:"; grep -m5 -A3 "error:" /tmp/soong_setup.log; break; fi
  echo "round $i: disabling $(echo "$Q" | wc -l) qcom bp files"
  echo "$Q" | while read -r f; do [ -f "$f" ] && mv "$f" "$f.off"; done
done
fi
echo -e "\nDone. Build: source build/envsetup.sh && lunch aospa_Tetris-userdebug && m"
