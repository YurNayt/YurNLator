set(VULKAN_RENDERER_DIR ${CMAKE_CURRENT_SOURCE_DIR}/winlator/renderer/vulkan)

add_custom_command(
    OUTPUT ${CMAKE_CURRENT_BINARY_DIR}/window_vert.h
    COMMAND glslangValidator -V --vn window_vert_code
            -x -o ${CMAKE_CURRENT_BINARY_DIR}/window_vert.h
            ${VULKAN_RENDERER_DIR}/window.vert
    DEPENDS ${VULKAN_RENDERER_DIR}/window.vert
    COMMENT "Compiling window.vert -> window_vert.h"
)

add_custom_command(
    OUTPUT ${CMAKE_CURRENT_BINARY_DIR}/window_frag.h
    COMMAND glslangValidator -V --vn window_frag_code
            -x -o ${CMAKE_CURRENT_BINARY_DIR}/window_frag.h
            ${VULKAN_RENDERER_DIR}/window.frag
    DEPENDS ${VULKAN_RENDERER_DIR}/window.frag
    COMMENT "Compiling window.frag -> window_frag.h"
)

add_custom_command(
    OUTPUT ${CMAKE_CURRENT_BINARY_DIR}/window_sgsr_frag.h
    COMMAND glslangValidator -V --vn window_sgsr_frag_code
            -x -o ${CMAKE_CURRENT_BINARY_DIR}/window_sgsr_frag.h
            ${VULKAN_RENDERER_DIR}/window_sgsr.frag
    DEPENDS ${VULKAN_RENDERER_DIR}/window_sgsr.frag
    COMMENT "Compiling window_sgsr.frag -> window_sgsr_frag.h"
)

add_custom_command(
    OUTPUT ${CMAKE_CURRENT_BINARY_DIR}/window_fsr1_frag.h
    COMMAND glslangValidator -V --vn window_fsr1_frag_code
            -x -o ${CMAKE_CURRENT_BINARY_DIR}/window_fsr1_frag.h
            ${VULKAN_RENDERER_DIR}/window_fsr1.frag
    DEPENDS ${VULKAN_RENDERER_DIR}/window_fsr1.frag
    COMMENT "Compiling single-pass FSR -> window_fsr1_frag.h"
)

add_custom_command(
    OUTPUT ${CMAKE_CURRENT_BINARY_DIR}/window_lanczos_frag.h
    COMMAND glslangValidator -V --vn window_lanczos_frag_code
            -x -o ${CMAKE_CURRENT_BINARY_DIR}/window_lanczos_frag.h
            ${VULKAN_RENDERER_DIR}/window_lanczos.frag
    DEPENDS ${VULKAN_RENDERER_DIR}/window_lanczos.frag
    COMMENT "Compiling Lanczos 2 -> window_lanczos_frag.h"
)

add_custom_command(
    OUTPUT ${CMAKE_CURRENT_BINARY_DIR}/window_stretch_frag.h
    COMMAND glslangValidator -V --vn window_stretch_frag_code
            -x -o ${CMAKE_CURRENT_BINARY_DIR}/window_stretch_frag.h
            ${VULKAN_RENDERER_DIR}/window_stretch.frag
    DEPENDS ${VULKAN_RENDERER_DIR}/window_stretch.frag
    COMMENT "Compiling window_stretch.frag -> window_stretch_frag.h"
)

add_custom_command(
    OUTPUT ${CMAKE_CURRENT_BINARY_DIR}/window_postfx_frag.h
    COMMAND glslangValidator -V --vn window_postfx_frag_code
            -x -o ${CMAKE_CURRENT_BINARY_DIR}/window_postfx_frag.h
            ${VULKAN_RENDERER_DIR}/window_postfx.frag
    DEPENDS ${VULKAN_RENDERER_DIR}/window_postfx.frag
    COMMENT "Compiling window_postfx.frag -> window_postfx_frag.h"
)

set(VULKAN_CONTEXT_SOURCE ${VULKAN_RENDERER_DIR}/VulkanRendererContext.cpp)
set(VULKAN_CONTEXT_LEGACY ${CMAKE_CURRENT_BINARY_DIR}/VulkanRendererContext_legacy.cpp)
set_property(DIRECTORY APPEND PROPERTY CMAKE_CONFIGURE_DEPENDS ${VULKAN_CONTEXT_SOURCE})
file(READ ${VULKAN_CONTEXT_SOURCE} VULKAN_CONTEXT_TEXT)

set(PIPELINE_OPT_INCLUDE_MARKER "#include <dlfcn.h>\n")
string(FIND "${VULKAN_CONTEXT_TEXT}" "${PIPELINE_OPT_INCLUDE_MARKER}" PIPELINE_OPT_INCLUDE_POS)
if(PIPELINE_OPT_INCLUDE_POS EQUAL -1)
    message(FATAL_ERROR "VulkanRendererContext.cpp changed: pipeline-opt include marker not found")
endif()
string(REPLACE
    "${PIPELINE_OPT_INCLUDE_MARKER}"
    "#include <dlfcn.h>\n#include \"VulkanRendererPipelineOpt.h\"\n"
    VULKAN_CONTEXT_TEXT
    "${VULKAN_CONTEXT_TEXT}")

set(PIPELINE_OPT_DESTROY_MARKER "    vk_.DeviceWaitIdle(device);\n    for (auto& [id, wt] : texMap) destroyWinTex(wt);")
string(FIND "${VULKAN_CONTEXT_TEXT}" "${PIPELINE_OPT_DESTROY_MARKER}" PIPELINE_OPT_DESTROY_POS)
if(PIPELINE_OPT_DESTROY_POS EQUAL -1)
    message(FATAL_ERROR "VulkanRendererContext.cpp changed: pipeline-opt destroy marker not found")
endif()
string(REPLACE
    "${PIPELINE_OPT_DESTROY_MARKER}"
    "    vk_.DeviceWaitIdle(device);\n    VulkanRendererDestroyOpaquePipeline(this);\n    for (auto& [id, wt] : texMap) destroyWinTex(wt);"
    VULKAN_CONTEXT_TEXT
    "${VULKAN_CONTEXT_TEXT}")

set(LANCZOS_DESTROY_MARKER "    if (fsr1Pipeline != VK_NULL_HANDLE) vk_.DestroyPipeline(device, fsr1Pipeline, nullptr);\n")
string(FIND "${VULKAN_CONTEXT_TEXT}" "${LANCZOS_DESTROY_MARKER}" LANCZOS_DESTROY_POS)
if(LANCZOS_DESTROY_POS EQUAL -1)
    message(FATAL_ERROR "VulkanRendererContext.cpp changed: Lanczos destroy marker not found")
endif()
string(REPLACE
    "${LANCZOS_DESTROY_MARKER}"
    "    if (fsr1Pipeline != VK_NULL_HANDLE) vk_.DestroyPipeline(device, fsr1Pipeline, nullptr);\n    if (lanczosPipeline != VK_NULL_HANDLE) vk_.DestroyPipeline(device, lanczosPipeline, nullptr);\n"
    VULKAN_CONTEXT_TEXT
    "${VULKAN_CONTEXT_TEXT}")

set(RECORD_CMD_MARKER "void VulkanRendererContext::recordCmdBuf(VkCommandBuffer cb, uint32_t imgIdx,")
set(RENDER_LOOP_MARKER "\nvoid VulkanRendererContext::renderLoop() {")
string(FIND "${VULKAN_CONTEXT_TEXT}" "${RECORD_CMD_MARKER}" RECORD_CMD_POS)
string(FIND "${VULKAN_CONTEXT_TEXT}" "${RENDER_LOOP_MARKER}" RENDER_LOOP_POS)
if(RECORD_CMD_POS EQUAL -1 OR RENDER_LOOP_POS EQUAL -1)
    message(FATAL_ERROR "VulkanRendererContext.cpp changed: unable to isolate legacy recordCmdBuf")
endif()
string(REPLACE
    "${RECORD_CMD_MARKER}"
    "#if 0\n${RECORD_CMD_MARKER}"
    VULKAN_CONTEXT_TEXT
    "${VULKAN_CONTEXT_TEXT}")
string(REPLACE
    "${RENDER_LOOP_MARKER}"
    "\n#endif\n${RENDER_LOOP_MARKER}"
    VULKAN_CONTEXT_TEXT
    "${VULKAN_CONTEXT_TEXT}")

set(FILTER_CREATE_MARKER "    if (mode == 3 && fsr1Pipeline == VK_NULL_HANDLE) createFsr1Pipeline();\n")
string(FIND "${VULKAN_CONTEXT_TEXT}" "${FILTER_CREATE_MARKER}" FILTER_CREATE_POS)
if(FILTER_CREATE_POS EQUAL -1)
    message(FATAL_ERROR "VulkanRendererContext.cpp changed: filter creation marker not found")
endif()
string(REPLACE
    "${FILTER_CREATE_MARKER}"
    "    if (mode == 3 && fsr1Pipeline == VK_NULL_HANDLE) createFsr1Pipeline();\n    if (mode == 4 && lanczosPipeline == VK_NULL_HANDLE) createLanczosPipeline();\n"
    VULKAN_CONTEXT_TEXT
    "${VULKAN_CONTEXT_TEXT}")

string(REPLACE
    "auto modeName=[](int m){ return m==1?\"NEAREST\":m==2?\"SGSR\":m==3?\"FSR1\":\"LINEAR\"; };"
    "auto modeName=[](int m){ return m==1?\"NEAREST\":m==2?\"SGSR\":m==3?\"FSR\":m==4?\"LANCZOS2\":m==5?\"COLOR_BOOST\":\"LINEAR\"; };"
    VULKAN_CONTEXT_TEXT
    "${VULKAN_CONTEXT_TEXT}")
string(REPLACE
    "filterMode, filterMode==3?\"FSR1\":filterMode==2?\"SGSR\":filterMode==1?\"NEAREST\":\"LINEAR\");"
    "filterMode, filterMode==5?\"COLOR_BOOST\":filterMode==4?\"LANCZOS2\":filterMode==3?\"FSR\":filterMode==2?\"SGSR\":filterMode==1?\"NEAREST\":\"LINEAR\");"
    VULKAN_CONTEXT_TEXT
    "${VULKAN_CONTEXT_TEXT}")

file(WRITE ${VULKAN_CONTEXT_LEGACY} "${VULKAN_CONTEXT_TEXT}")

# Keep X++ and its native renderer isolated from the Java X server and Wayland.
add_subdirectory(wfg)
set(vk ${CMAKE_CURRENT_SOURCE_DIR}/winlator/renderer/vulkan)
file(GLOB lsfg_sources CONFIGURE_DEPENDS ${vk}/lsfg/*.cpp)
set(winfg_dir ${CMAKE_CURRENT_SOURCE_DIR}/../winlator/renderer/vulkan/winfg)
set(XPLUS_RENDERER
    ${winfg_dir}/winfg_engine.cpp ${winfg_dir}/winfg_vkd.cpp ${winfg_dir}/framegen.cpp
    ${VULKAN_CONTEXT_LEGACY}
    ${vk}/VulkanRendererFilters.cpp ${vk}/VulkanRendererWfg.cpp
    ${vk}/VulkanRendererPipelineOpt.cpp ${vk}/vk_dispatch.c
    ${vk}/view_transformation.cpp ${vk}/xform.cpp
    ${vk}/lsfg/lsfg_dll.c ${lsfg_sources})
foreach(shader window_vert window_frag window_sgsr_frag window_fsr1_frag window_lanczos_frag window_stretch_frag window_postfx_frag)
    list(APPEND XPLUS_SHADERS ${CMAKE_CURRENT_BINARY_DIR}/${shader}.h)
endforeach()
add_custom_target(xplus_shaders DEPENDS ${XPLUS_SHADERS})
add_subdirectory(ludashix11)
add_dependencies(ludashix11 xplus_shaders)
