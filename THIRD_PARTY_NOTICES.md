# Third-party notices

YurNLator is distributed under the GNU General Public License v3.0 (see `LICENSE`).

It contains code from these projects, under their own licenses:

| Project | License | What |
|---|---|---|
| [Winlator](https://github.com/brunodev85/winlator) by BrunoSX, Winlator Bionic, [Winlator Ludashi](https://github.com/StevenMXZ/Winlator-Ludashi) | MIT (`LICENSE-WINLATOR-MIT`) | the app base |
| [Bannerlator](https://github.com/The412Banner/Bannerlator) by The412Banner | GPL-3.0 | Wayland compositor (`cpp/waylandcomp`), LSFG Native, Win-FG engine, wrapper / driver catalogs |
| [Winlator Mali](https://github.com/GunaCharanTeja/WinlatorMali) | per upstream | Mali wrappers, BCn layer (leegao, modified by WinMali-Dev) |
| [WinXclipse](https://github.com/avavo/WinXclipse) | GPL-3.0 / per upstream | Wrapper-Default, Kirimu, Ludashi 2.4 and Ref4ik v6 Vulkan wrappers; Xclipse (RDNA2), July 13 and G-series BCn layer builds (leegao, modified by Fcharan / WinMali-Dev) |
| [RADV for Xclipse](https://github.com/JimVulkan/radv-xclipse) by JimVulkan | MIT (Mesa: MIT and others) | not bundled: listed in the driver downloads for Samsung Xclipse GPUs |
| [Faux123 PanVK universal v2.0.0](https://github.com/faux123/panvk-faux123-driver-ace/releases/tag/v2.0.0) | MIT | Optional Mali driver. Library and metadata repacked unchanged from `panvk_faux123_universal_v2.0.0.adpkg.zip` (SHA-256 `8f22191c20683d75e83bcd975a9263e1d24467a8ae8cc29df7d6b946ef425f1b`). License in `app/src/main/assets/graphics_driver/panvk-notices/LICENSE-faux123.txt`. |
| [PanVK kbase package 26.3.1](https://github.com/zenithblue-oss/panvk-kbase-android/releases/tag/panvk-kbase-v26.3.1) | Mesa (MIT/X11 and others) | Mali guest GPU driver (122i, Mesa `795ca7ff3e`). Upstream notices in `app/src/main/assets/graphics_driver/panvk-notices/`. |
| [AIO Graphics Test 2.3.1](https://github.com/The412Banner/AIO-Graphics-Test/releases/tag/2.3.1) by The412Banner and Xnick417x | Apache-2.0, with upstream third-party credits | Original x86 and x64 executables bundled. YurNLator replaces the hardcoded ImGui GPU caption in the installed copy with the system GPU label. The license and credits accompany them in `app/src/main/assets/aio-graphics-test/`. |
| [libwayland](https://gitlab.freedesktop.org/wayland/wayland) | MIT | Wayland server library (prebuilt, bionic) |
| [lsfg-vk](https://github.com/PancakeTAS/lsfg-vk), Eden Emulator Project | GPL-3.0-or-later | LSFG frame generation (needs the user's own Lossless.dll, not bundled) |
| [Winlator NeuralScale](https://github.com/michaelisomer-cyber/Winlator-NeuralScale) | GPL-3.0 | Adreno Vulkan FSR / DLSS compatibility layer and Windows bridge sources |
| [SmartAppUpdates](https://github.com/cundong/SmartAppUpdates) v2.0.0 | Apache-2.0; bundled bsdiff/bspatch and bzip2 notices | APK delta reconstruction library (`app/libs/SmartAppUpdates-2.0.0.aar`); license texts and checksum are in `app/libs/` |
| [Qualcomm Snapdragon Game Super Resolution](https://github.com/quic/snapdragon-gsr) | BSD-3-Clause (`LICENSE-SGSR2-BSD`) | SGSR 2 compute shaders adapted by Winlator NeuralScale |

The MIT notices of the Winlator base are kept as required by that license.

The NeuralScale-derived layer is based on commit `a0ab6b0f770e1a6786b4e68def46b4edb8baafd0`.
The power balancer, automatic backend selection and SGSR 2 integration are based on
[Winlator NeuralScale v6](https://github.com/michaelisomer-cyber/Winlator-NeuralScale/tree/6d102e3386093368311ae5a1592a44b04d535591).
Hexagon NPU and official Intel XeSS runtime binaries from that project are not included.

## LSFG frame generation (app/src/main/cpp/winlator/lsfg)
Native Lossless Scaling frame-generation chain, ported from Bannerlator (GPL-3.0), which ported it
from WinNative's vkr_lsfg.cpp (GPL-3.0-or-later); LSFG port credited to Camille LaVey / the Eden
Emulator Project, following upstream lsfg-vk. No Lossless Scaling code or shaders are shipped:
the shaders are read from the user's own Lossless.dll on the device.

## DXVK DXBC translator (app/src/main/cpp/thirdparty/dxbc)
zlib licence, (c) Philip Rebohle, Joshua Ashton, Robin Kertels, Jeffrey Ellison and contributors.
See thirdparty/dxbc/LICENSE.md.

## WFG frame generation (app/src/main/cpp/wfg)
WFG — WinNative/Winlator Frame Generator, (c) 2026 qwertypower (DEVAR Entertainment LLC), MIT
(wfg/LICENSE), from WinNative (github.com/WinNative-Emu/WinNative). A Vulkan compute realisation
of Dense Inverse Search optical flow; algorithm and reference from OpenCV's DISOpticalFlow
(Till Kroeger's OF_DIS). vkshim/vk_dispatch.h and bin2c.cmake are from WinNative (GPL-3.0).

## Windows components installer (app/src/main/java/com/winlator/cmod/components)
Component catalog reader, offline installer (MSI / cabinet / recorded-snapshot layout without
running the setup), undo journal, prefix detection and redistributable detection, ported from
Bannerlator (GPL-3.0). The catalog (components.json) is read from The412Banner/winlator-contents.
Codec settings (session/MediaDecoder) follow Bannerlator's MediaDecoder.

## 7-Zip (app/src/main/jniLibs/arm64-v8a/lib7zz.so)
7-Zip 24.08 console, (c) Igor Pavlov, GNU LGPL with unRAR restriction, built for Android/bionic;
taken from Bannerlator. See NOTICE_7ZIP.txt.

## DD Turnip Emu v1.8.0 (assets/graphics_driver/adrenotools-dd-turnip-v1.8.0.tzst)
DroidDeck, Mesa 27.0.0-devel at 856efacd5c77bf2c2bb826714123e1075ce6b1e5.
The Android emulator package is repacked with its NOTICE and licenses (GPL-3.0 and
Mesa license texts). Corresponding source, patches and build scripts are in
[DD-Turnip-v1.8.0-source.tar.xz](https://github.com/Droid-Deck/Drivers/releases/download/DD-Turnip-v1.8.0/DD-Turnip-v1.8.0-source.tar.xz).

## Banners-AIO Wayland (assets/wayland/banners-aio-r4.tzst)
The412Banner, Mesa Turnip and libdrm, v27.0.0-20261207-r4-Wayland.
Unmodified libraries and metadata from
[Bannerlator](https://github.com/The412Banner/Bannerlator/tree/ab6116d8c5dfd56bde6e679c716312377073a465/app/src/main/assets/wayland/aio).
Wayland fallback based on Bannerlator (GPL-3.0).

## UnhobbleX 0.0.1
The optional experimental CPU PhysX integration uses the unmodified x86 PhysXLoader.dll
from [UnhobbleX 0.0.1](https://github.com/villevu/UnhobbleX/releases/tag/v0.0.1).
Copyright (c) 2026 UnhobbleX authors, MIT. See assets/unhobblex/LICENSE and
assets/unhobblex/THIRD_PARTY_NOTICES.txt. Game compatibility data follows UnhobbleX
Games.cs. The offline MSI extraction approach follows
[Decky-UnhobbleX](https://github.com/mazillka/Decky-UnhobbleX).
NVIDIA game runtime files are supplied by the game and are not included here.
