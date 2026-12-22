#!/usr/bin/env bash
# Run only in the disposable Ubuntu container of panvk-dev.yml.
set -euo pipefail
export DEBIAN_FRONTEND=noninteractive
apt-get update -qq
apt-get install -y --no-install-recommends ca-certificates curl git zip xz-utils \
  build-essential meson ninja-build pkg-config python3-mako python3-yaml python3-packaging \
  bison flex glslang-tools libdrm-dev libexpat1-dev zlib1g-dev libelf-dev \
  llvm-21-dev libclang-21-dev clang-21 libclc-21-dev libclc-21 libllvmspirvlib-21-dev \
  spirv-tools spirv-tools-dev spirv-headers libx11-xcb-dev libxshmfence-dev \
  libxcb-randr0-dev libxcb-dri3-dev libxcb-present-dev libxcb-shm0-dev \
  libxcb-sync-dev libxcb-xfixes0-dev libxcb-dri2-0-dev libxcb-keysyms1-dev
export PATH="/usr/lib/llvm-21/bin:$PATH"

rev=5a07217f034b3e50d8c7c7794f97a2df1742613b
git init -q mesa
git -C mesa fetch -q --depth=1 https://github.com/chaotic-cx/mesa-mirror.git "$rev"
git -C mesa checkout -q --detach "$rev"
for family in common android kbase-common app-loader wsi csf csf-v11 jm-v9 jm-v7 jm-v7-wip; do
  dir=/zen/patches/$family
  for patch in "$dir"/*.patch; do
    test -f "$patch" || continue
    git -C mesa apply --whitespace=nowarn "$patch" ||
      git -C mesa apply --recount --whitespace=nowarn "$patch"
  done
  if test -d "$dir/files"; then cp -r "$dir/files/." mesa/; fi
done
git -C mesa apply /ydc/panvk.patch
cp /ydc/ydc_trace.[ch] mesa/src/panfrost/lib/kmod/
common=(-Dbuildtype=release -Dgallium-drivers= -Dvulkan-drivers=panfrost -Dglx=disabled
        -Degl=disabled -Dgbm=disabled -Dopengl=false -Dgles1=disabled -Dgles2=disabled -Dzstd=disabled)
meson setup host mesa "${common[@]}" -Dplatforms= -Dmesa-clc=enabled -Dinstall-mesa-clc=true \
  -Dprecomp-compiler=enabled -Dinstall-precomp-compiler=true -Dllvm=enabled -Dspirv-tools=enabled
ninja -C host -j4 src/compiler/clc/mesa_clc src/compiler/spirv/vtn_bindgen2 src/panfrost/clc/panfrost_compile

curl --retry 3 -fsSL https://dri.freedesktop.org/libdrm/libdrm-2.4.125.tar.xz -o drm.tar.xz
echo 'd4bae92797a50f81a93524762e0410a49cd84cfa0f997795bc0172ac8fb1d96a  drm.tar.xz' | sha256sum -c
tar xf drm.tar.xz
sed -i '1i#include <sys/sysmacros.h>' libdrm-2.4.125/xf86drm.c
export W=$PWD
export PATH="$W/host/src/compiler/clc:$W/host/src/compiler/spirv:$W/host/src/panfrost/clc:/ndk/toolchains/llvm/prebuilt/linux-x86_64/bin:$PATH"
mkdir -p deps/lib/pkgconfig deps/include host/bin
cp -r /usr/include/{X11,xcb} deps/include/
for pc in xcb xcb-randr xcb-dri3 xcb-present xcb-shm xcb-sync xcb-xfixes x11-xcb xshmfence; do
 printf 'prefix=%s\nincludedir=${prefix}/include\nName: %s\nDescription: header only\nVersion: 1.17.0\nCflags: -I${includedir}\nLibs:\n' "$W/deps" "$pc" >"deps/lib/pkgconfig/$pc.pc"
done
printf 'Name: zlib\nDescription: NDK zlib\nVersion: 1.3\nLibs: -lz\n' >deps/lib/pkgconfig/zlib.pc
cat >a.ini <<'INI'
[binaries]
c = 'aarch64-linux-android29-clang'
cpp = 'aarch64-linux-android29-clang++'
ar = 'llvm-ar'
strip = 'llvm-strip'
pkg-config = 'pkg-config'
[host_machine]
system = 'android'
cpu_family = 'aarch64'
cpu = 'aarch64'
endian = 'little'
[properties]
needs_exe_wrapper = true
pkg_config_libdir = '/build/deps/lib/pkgconfig'
[built-in options]
c_link_args = ['-Wl,-z,max-page-size=16384']
cpp_link_args = ['-Wl,-z,max-page-size=16384','-static-libstdc++']
INI
meson setup drmb libdrm-2.4.125 --cross-file a.ini --prefix="$W/deps" --libdir=lib -Dbuildtype=release -Ddefault_library=static -Dintel=disabled -Dradeon=disabled -Damdgpu=disabled -Dnouveau=disabled -Dvmwgfx=disabled -Domap=disabled -Dexynos=disabled -Dfreedreno=disabled -Dtegra=disabled -Dvc4=disabled -Detnaviv=disabled -Dcairo-tests=disabled -Dman-pages=disabled -Dvalgrind=disabled -Dtests=false -Dudev=false
ninja -C drmb -j4 install
meson setup android mesa "${common[@]}" --cross-file a.ini -Dplatforms=android,x11 \
  -Dandroid-stub=true -Dandroid-strict=false -Dpanfrost-kmds=kbase -Dmesa-clc=system \
  -Dprecomp-compiler=system -Dxlib-lease=disabled -Dlibunwind=disabled
ninja -C android -j4 src/panfrost/vulkan/libvulkan_panfrost.so
llvm-strip -o libvulkan_panfrost.so android/src/panfrost/vulkan/libvulkan_panfrost.so
readelf -d libvulkan_panfrost.so | grep NEEDED
readelf -Ws libvulkan_panfrost.so | grep -w vk_icdGetInstanceProcAddr
strings libvulkan_panfrost.so | grep 'YDC PanVK trace v7'
cp /ydc/meta.json .
zip /out/PanVK-YDC-dev.zip meta.json libvulkan_panfrost.so
cp /zen/NOTICE.md /zen/sources.lock /out/
cp -r /zen/LICENSES /out/zen-licenses
cp -r mesa/licenses /out/mesa-licenses
cp mesa/docs/license.rst /out/
cd /out
sha256sum PanVK-YDC-dev.zip > SHA256SUMS
