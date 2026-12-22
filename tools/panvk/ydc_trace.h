// SPDX-License-Identifier: MIT
#pragma once
#include <stdint.h>
#include <stdbool.h>

#ifdef __cplusplus
extern "C" {
#endif
void ydc_descriptors(const void *owner, uint64_t slot, const void *data, unsigned count,
                     unsigned binding, unsigned element, unsigned type);
void ydc_table(const void *cmd, uint64_t gpu, const void *data, unsigned count);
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
