// SPDX-License-Identifier: MIT
#pragma once
#include <stdint.h>
#include <stddef.h>
#include <stdbool.h>

#ifdef __cplusplus
extern "C" {
#endif
enum ydc_mode {
   YDC_INPUTS = 1, YDC_LIVE = 2, YDC_SYNC = 4, YDC_HOLD = 8, YDC_QUARANTINE = 16, YDC_MAX = 32,
};
bool ydc_option(unsigned flag);
uint64_t ydc_start(void);
void ydc_mapping(const void *dev, const void *bo, uint64_t va, size_t size, const void *cpu);
void ydc_inputs(const void *dev, const void *cmd, uint64_t start);
void ydc_root(const void *queue, unsigned subqueue, uint64_t gpu, const uint64_t *cpu,
              unsigned count, unsigned capacity);
typedef const char *(*ydc_opcode_name)(unsigned);
void ydc_csf_dump(const void *queue, unsigned subqueue, uint64_t job, uint64_t completed,
                  uint64_t gpu, const volatile void *cpu, unsigned capacity,
                  uint64_t extract, uint64_t insert, uint32_t fragment, ydc_opcode_name name);
void ydc_descriptors(const void *owner, uint64_t slot, const void *data, unsigned count,
                     unsigned binding, unsigned element, unsigned type);
void ydc_table(const void *cmd, uint64_t gpu, const void *data, unsigned count);
void ydc_snapshot(const char *kind, const void *owner, uint64_t gpu,
                  const void *data, size_t size, uint64_t aux);
void ydc_binary(const void *variant, uint64_t gpu, const void *data, unsigned size, unsigned stage);
void ydc_range(const char *kind, const void *device, const void *object,
               uint64_t base, uint64_t size, unsigned type, bool bind);
void ydc_event(const char *kind, const void *object, uint64_t base,
               uint64_t size, uint64_t x, uint64_t y);
void ydc_fault(const char *reason, const void *device, unsigned group,
               unsigned status, uint64_t sideband);
#ifdef __cplusplus
}
#endif
