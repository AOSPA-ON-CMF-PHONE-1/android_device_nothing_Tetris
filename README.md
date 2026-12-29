# Device configuration for CMF Phone 1

The CMF Phone 1 (codenamed _"Tetris"_) is a budget/mid-range smartphone from CMF by Nothing.

It was released in July 2024.

## Device specifications

Basic    | Spec Sheet
--------:|:-------------------------
CPU      | Octa-core (4x2.5 GHz Cortex-A78 & 4x2.0 GHz Cortex-A55)
Platform | MediaTek Dimensity 7300 (4 nm)
GPU      | Mali-G615 MC2
Memory   | 6/8 GB, LPDDR4X
Storage  | 128/256 GB, UFS 2.2
Shipped Android Version | 14
Battery  | Li-ion 5000 mAh, non-removable
Display  | 1080 x 2400 pixels, 6.67 inches (~395 ppi density)
Camera   | 50 MP main, 16 MP front 

## Device picture

![CMF Phone 1](https://fdn2.gsmarena.com/vv/pics/nothing/nothing-cmf-phone-1-02.jpg "CMF Phone 1")

## Kernel sources

The ROM build uses the prebuilt kernel and matching modules from
`AOSPA-ON-CMF-PHONE-1/android_device_nothing_Tetris-kernel` (`calcite`), synced at
`device/nothing/Tetris-kernel`. The full build manifest is
`AOSPA-ON-CMF-PHONE-1/android_manifest` (`local_manifests/Tetris.xml`), which also
syncs the Linux 6.1 kernel source, MT6878 kernel modules, and
`AOSPA-ON-CMF-PHONE-1/android_kernel_device_modules_6.1_nothing_mt6878`
(`calcite`) under `kernel/platform/kernel-6.1` for kernel rebuilds.
`manifests/tetris-kernel-platform.xml` defines that kernel source platform
without the rest of the device manifest. The signed DTBO remains in
`prebuilts/dtbo.img`.

## Copyright

```
Copyright (C) 2026 Paranoid Android

SPDX-License-Identifier: Apache-2.0
```
