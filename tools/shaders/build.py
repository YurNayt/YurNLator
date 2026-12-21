"""Offline build for Android arm64. Run from Gradle or with Termux Clang for local tests."""
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path
import os
import shutil
import subprocess
import sys
import tarfile

here = Path(__file__).resolve().parent
out = Path(sys.argv[1]).resolve()
out.mkdir(parents=True, exist_ok=True)
src = out.parent / 'fossilize-build'
src.mkdir(exist_ok=True)
with tarfile.open(here / 'fossilize-src.tar.gz') as archive:
    for m in archive:
        assert (m.isfile() or m.isdir()) and not m.name.startswith('/') and '..' not in Path(m.name).parts
        archive.extract(m, src)

os.chdir(src)
shutil.copyfile(here / 'capture.hpp', 'layer/capture.hpp')

def replace(file, needle, replacement):
    s = Path(file).read_text()
    assert s.count(needle) == 1, needle
    Path(file).write_text(s.replace(needle, replacement))

# Keep the environment-based Linux loader interface of the guest, using Android libc.
replace('fossilize_db.cpp', '#elif !defined(ANDROID)', '#elif !defined(ANDROID) && !defined(__ANDROID__)')
dispatch = 'layer/dispatch.cpp'
replace(dispatch, '#include <mutex>', '#include <mutex>\n#include "capture.hpp"')
for kind in ['Instance', 'Device']:
    line = next(l for l in Path(dispatch).read_text().splitlines() if 'auto res = fpCreate'+kind+'(' in l)
    replace(dispatch, line, line + '\n\tYurn::event("' + kind.lower() + '", 0, 0, res, 0);')
replace(dispatch, '// Build a physical device features 2 struct',
        '''VkPhysicalDeviceProperties props{};
    layer->getTable()->GetPhysicalDeviceProperties(gpu, &props);
    Yurn::attach(*pDevice, props, fpGetDeviceProcAddr);
    // Build a physical device features 2 struct''')
replace(dispatch, 'layer->getTable()->DestroyDevice(device, pAllocator);',
        'Yurn::detach(device);\n\tlayer->getTable()->DestroyDevice(device, pAllocator);')
for kind in ['Graphics', 'Compute']:
    s = Path(dispatch).read_text()
    start = s.index('auto *layer = get_device_layer(device);', s.index('VKAPI_CALL Create'+kind+'Pipelines('))
    body = s[start:s.index('\n}', start)]
    replace(dispatch, body, 'return Yurn::compile(device, pipelineCache, "' + kind.lower() +
            '", createInfoCount, [&](VkPipelineCache pipelineCache) {\n\t' + body + '\n\t});')
replace('cli/device.cpp', 'static bool filter_instance_extension(const char *ext, uint32_t api_version)\n{',
        '''static bool filter_instance_extension(const char *ext, uint32_t api_version)
{
    if (!strcmp(ext, "VK_KHR_display") || !strcmp(ext, "VK_KHR_get_display_properties2") ||
        !strcmp(ext, "VK_EXT_acquire_drm_display") || !strcmp(ext, "VK_EXT_direct_mode_display")) return false;''')
replay = 'cli/fossilize_replay.cpp'
replace(replay, 'int main(int argc, char *argv[])\n{', """#include <sys/resource.h>
int main(int argc, char *argv[])
{
    fprintf(stderr, "YURN stage arguments\\n");
    if (getenv("YURN_REPLAY_NICE")) setpriority(PRIO_PROCESS, 0, 10);""")
# Emit the actual Vulkan return value separately from the replay process exit code.
for stage, call in [
    ('loader', 'volkInitialize()'),
    ('instance', 'vkCreateInstance(&instance_info, nullptr, &instance)'),
    ('enumerate', 'vkEnumeratePhysicalDevices(instance, &gpu_count, nullptr)'),
    ('adapters', 'vkEnumeratePhysicalDevices(instance, &gpu_count, gpus.data())'),
    ('device', 'vkCreateDevice(gpu, &device_info, nullptr, &device)'),
]:
    replace('cli/device.cpp', f'if ({call} != VK_SUCCESS)',
            f'fprintf(stderr, "YURN stage {stage}\\n");\n'
            f'\tconst VkResult yurn_{stage} = {call};\n'
            f'\tfprintf(stderr, "YURN vk {stage} %d\\n", int(yurn_{stage}));\n'
            f'\tif (yurn_{stage} == VK_ERROR_DEVICE_LOST) std::_Exit(42);\n'
            f'\tif (yurn_{stage} != VK_SUCCESS)')
replace('cli/device.cpp', '#include "device.hpp"', '#include <cstdlib>\n#include "device.hpp"')
for stage, marker in [('archive', 'if (!resolver->prepare())'),
                      ('cache', 'if (vkCreatePipelineCache(device->get_device(), &info, nullptr, &disk_pipeline_cache) != VK_SUCCESS)'),
                      ('save', 'if (vkGetPipelineCacheData(device->get_device(), disk_pipeline_cache, &pipeline_cache_size, nullptr) == VK_SUCCESS)')]:
    source = Path(replay).read_text()
    assert marker in source
    Path(replay).write_text(source.replace(marker, f'fprintf(stderr, "YURN stage {stage}\\n");\n' + marker, 1))
for kind in ['Graphics', 'Compute']:
    s = Path(replay).read_text()
    start = s.index('VkResult result = vkCreate'+kind+'Pipelines(')
    body = s[start:s.index('if (result == VK_SUCCESS)', start)]
    replace(replay, body, 'fprintf(stderr, "YURN begin %016llx\\n", (unsigned long long)work_item.hash);\n' +
            body + '''fprintf(stderr, "YURN end %016llx %d\\n", (unsigned long long)work_item.hash, int(result));
        if (result == VK_ERROR_DEVICE_LOST) std::_Exit(42);
        ''')

ndk = len(sys.argv) > 2
cc = Path(sys.argv[2]) / 'aarch64-linux-android26-clang' if ndk else Path('clang')
flags = ['-UANDROID', '-fPIC', '-O2', '-DNDEBUG', '-fvisibility=hidden', '-DNO_ROBUST_REPLAYER=1']
flags += ['-I'+d for d in ['.', 'khronos', 'rapidjson/include', 'miniz', 'cli/volk', 'cli/SPIRV-Headers/include/spirv/unified1']]
base = 'miniz/miniz.c fossilize.cpp fossilize_application_filter.cpp fossilize_db.cpp varint.cpp path.cpp'.split()
layer = 'layer/device.cpp layer/dispatch.cpp layer/instance.cpp layer/dispatch_helper.cpp'.split()
cli = 'cli/volk/volk.c cli/device.cpp cli/file.cpp cli/cli_parser.cpp cli/fossilize_feature_filter.cpp cli/fossilize_replay.cpp'.split()
def compile_file(name):
    opt = '-std=c++17' if name.endswith('.cpp') else '-D_LARGEFILE64_SOURCE'
    subprocess.run([cc, *flags, opt, '-c', name, '-o', name+'.o'], check=True)

with ThreadPoolExecutor(2) as pool:
    list(pool.map(compile_file, base+layer+cli))

for dest, mode, files in [('libYurnCapture.so','-shared',layer), ('yurn-replay','-pie',cli)]:
    subprocess.run([str(cc)+'++' if ndk else 'clang++', mode, '-Wl,-z,defs,-s,--exclude-libs,ALL,-z,max-page-size=16384',
                    *(['-static-libstdc++'] if ndk else []), '-o', out/dest,
                    *(name+'.o' for name in base+files), '-ldl', '-llog'], check=True)
shutil.copyfile(here/'NOTICES.txt', out/'NOTICES.txt')

# Standalone explicit layer. No dependency on shader capture or replay at runtime.
subprocess.run([str(cc)+'++' if ndk else 'clang++', *flags, '-std=c++17', '-shared',
                '-Wl,-z,defs,-s,--exclude-libs,ALL,-z,max-page-size=16384',
                *(['-static-libstdc++'] if ndk else []), here/'vk_errors.cpp',
                '-o', out/'libYurnErrors.so'], check=True)
