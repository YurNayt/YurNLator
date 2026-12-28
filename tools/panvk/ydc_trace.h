// SPDX-License-Identifier: MIT
#pragma once
#include <stdint.h>
#include <stddef.h>
#include <stdbool.h>

#ifdef __cplusplus
extern "C" {
#endif
/* dev10: one recording, one compute subqueue. A slot stays busy until
 * the caller emits an unconditional wait covering all compute iterators. */
struct ydc_wls_slot {
   uint64_t address, capacity;
   bool busy;
};
struct ydc_wls {
   struct ydc_wls_slot slots[2];
};

static inline unsigned
ydc_wls_pick(const struct ydc_wls *state, uint64_t bytes)
{
   const struct ydc_wls_slot *a = &state->slots[0], *b = &state->slots[1];
   if (a->capacity < bytes && b->capacity < bytes)
      return a->capacity <= b->capacity ? 0 : 1;
   if (a->capacity < bytes) return 1;
   if (b->capacity < bytes) return 0;
   if (a->busy != b->busy) return a->busy ? 1 : 0;
   return a->capacity <= b->capacity ? 0 : 1;
}

bool ydc_memory21_enabled(void);
bool ydc21_reserve(const uint64_t *counter, uint64_t bytes);
void ydc21_finish(uint64_t bytes);
bool ydc_wls_enabled(void);
size_t ydc_tls_idle_limit(void);
enum ydc_mode {
   YDC_INPUTS = 1, YDC_LIVE = 2, YDC_SYNC = 4, YDC_HOLD = 8, YDC_QUARANTINE = 16, YDC_MAX = 32,
};
enum ydc7_mode {
   Y7_CAPTURE = 64, Y7_MARKS = 128, Y7_BEFORE = 256, Y7_AFTER = 512, Y7_BO = 1024,
   Y8_HEAP = 2048, Y12_PHASES = 4096, Y12_DEFER = 8192, Y13_FS = 16384,
   Y14_SYNC = 32768, Y15_WAIT = 65536, Y15_CPU = 131072, Y16_DRAIN = 262144,
   Y17_HORIZONTAL = 524288,
   Y18_BASE = 1048576, Y18_FS = 2097152,
   Y20_TILER = 4194304, Y20_ZS = 8388608,
   Y7_GPU = Y18_BASE | Y8_HEAP | Y7_MARKS | Y7_BEFORE | Y7_AFTER, Y7_ANY = Y7_GPU | Y7_BO | Y7_CAPTURE,
};
enum ydc7_point {
   Y7_IDVS, Y7_VT_DONE, Y7_FRAGMENT, Y7_FINISH, Y7_QUERIES,
   Y7_TS_VT, Y7_TS_FS, Y7_TS_C, Y7_A, Y7_B, Y7_POINTS
};
// The first and last pages remain reserved for descriptors and padding.
#define Y8_GEOM_SIZE (64u * 1024u)
#define Y8_GEOM_STRIDE (Y8_GEOM_SIZE + 4096u)
static inline uint64_t ydc_geometry(uint64_t base, unsigned slot)
{
   return (base + 4096 + (uint64_t)slot * Y8_GEOM_STRIDE) | (Y8_GEOM_SIZE >> 12);
}
#define Y7_PASSES 8
#define Y7_BASE 192
#define Y20_BASE 832
#define Y20_WORDS 22
void ydc7_queue(const void *dev, const void *queue, const void *page, unsigned visibility);
void ydc7_wait(const void *queue, unsigned sq, uint64_t target);
struct ydc7_hold;
struct ydc7_hold *ydc7_create(const void *device);
bool ydc7_defer(struct ydc7_hold *h, void *ptr, size_t size);
void ydc7_destroy(struct ydc7_hold *h);
bool ydc_option(unsigned flag);
enum ydc_cache_op { Y14_USER = 1, Y14_IOCTL, Y14_IOCTL_ERROR };
void ydc_cache14(const void *dev, const void *bo, uint64_t offset,
                 uint64_t size, enum ydc_cache_op op);
// IDs are process-local. The journal maps each ID to the original SPIR-V.
struct ydc18_pass {
   uint64_t recording;
   uint32_t draws, count, ids[32];
};
struct ydc18_info {
   uint8_t hash[32];
   bool discard, depth, stencil, writes, stub, unsupported;
   uint32_t loops, dynamic, unknown;
};
bool ydc18_selected(const uint8_t hash[32]);
uint32_t ydc18_shader(const struct ydc18_info *info, uint64_t address,
                      uint64_t size, unsigned regs, unsigned tls);
uint64_t ydc18_session(void);
void ydc18_begin(struct ydc18_pass *state);
void ydc18_draw(struct ydc18_pass *state, unsigned pass, uint32_t id);
void ydc18_pass_end(struct ydc18_pass *state, unsigned pass, unsigned width,
                    unsigned height, unsigned targets);
void ydc18_bind(const void *queue, uint64_t gpu, uint64_t recording);
void ydc18_publish(const void *queue, uint64_t last);
uint64_t ydc_start(void);
void ydc_draw17(const void *cmd, uint64_t table, uint32_t pass, uint64_t code,
                uint64_t bytes, uint32_t regs, uint32_t tls);
void ydc_fb17(const void *cmd, uint32_t pass, uint64_t fbd, uint64_t bytes,
              uint32_t width, uint32_t height, uint32_t tile_px, uint32_t tile_bytes,
              uint32_t samples, uint32_t targets, uint32_t layers, uint32_t order);
enum ydc15_cache { Y15_UNKNOWN, Y15_COHERENT, Y15_UNCACHED, Y15_CACHED, Y15_DMA };
typedef bool (*ydc_clean_fn)(const void *bo, uint64_t offset, uint64_t size);
void ydc_mapping15(const void *dev, const void *bo, uint64_t va, size_t size, const void *cpu,
                   enum ydc15_cache policy, ydc_clean_fn clean);
void ydc_mapping(const void *dev, const void *bo, uint64_t va, size_t size, const void *cpu);
void ydc_inputs(const void *dev, const void *cmd, uint64_t start);
void ydc_root(const void *queue, unsigned subqueue, uint64_t gpu, const uint64_t *cpu,
              unsigned count, unsigned capacity);
void ydc_root13(const void *queue, unsigned subqueue, uint64_t gpu, const uint64_t *cpu,
                unsigned count, unsigned capacity, const void *dev, const void *cmd, uint64_t start);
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
