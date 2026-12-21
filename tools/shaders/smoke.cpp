// A minimal compute pipeline for offline Fossilize replay with --null-device.
#include "fossilize.hpp"
#include "fossilize_db.hpp"
#include <cassert>
#include <memory>
int main() {
    using namespace Fossilize;
    std::unique_ptr<DatabaseInterface> db(create_database("smoke.foz", DatabaseMode::OverWrite));
    StateRecorder rec;
    rec.init_recording_synchronized(db.get());
    VkPipelineLayoutCreateInfo layout{VK_STRUCTURE_TYPE_PIPELINE_LAYOUT_CREATE_INFO};
    assert(rec.record_pipeline_layout((VkPipelineLayout)1, layout));
    const uint32_t code[] = {0x07230203,0x10000,0,6,0,0x20011,1,0x3000e,0,1,
        0x5000f,5,4,0x6e69616d,0,0x60010,4,17,1,1,1,0x20013,1,0x30021,2,1,
        0x50036,1,4,0,2,0x200f8,5,0x100fd,0x10038};
    VkShaderModuleCreateInfo module{VK_STRUCTURE_TYPE_SHADER_MODULE_CREATE_INFO};
    module.pCode = code;
    module.codeSize = sizeof(code);
    assert(rec.record_shader_module((VkShaderModule)1, module));
    VkComputePipelineCreateInfo pipeline{VK_STRUCTURE_TYPE_COMPUTE_PIPELINE_CREATE_INFO};
    pipeline.layout = (VkPipelineLayout)1;
    pipeline.stage.sType = VK_STRUCTURE_TYPE_PIPELINE_SHADER_STAGE_CREATE_INFO;
    pipeline.stage.module = (VkShaderModule)1;
    pipeline.stage.pName = "main";
    pipeline.stage.stage = VK_SHADER_STAGE_COMPUTE_BIT;
    assert(rec.record_compute_pipeline((VkPipeline)1, pipeline, nullptr, 0));
}
