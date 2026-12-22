// SPDX-License-Identifier: MIT
#include "ydc_trace.h"
#include <fcntl.h>
#include <pthread.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/syscall.h>
#include <time.h>
#include <unistd.h>

#define YDC_SLOTS 65536
#define YDC_OLD 16384
#define YDC_EVENTS 16384

struct ydc_row {
   const char *kind;
   uintptr_t object;
   uint64_t base, size, x, y, ns, seq;
   long tid;
   int next;
};

static struct ydc_row live_va[YDC_SLOTS + 1], retired[YDC_OLD], life[YDC_OLD], history[YDC_EVENTS];
static int buckets[YDC_SLOTS], free_head;
static unsigned unused = 1, missed, unmatched;
static uint64_t old_count, event_count, serial;
static pthread_mutex_t trace_lock = PTHREAD_MUTEX_INITIALIZER;
static pthread_once_t trace_once = PTHREAD_ONCE_INIT;
static char trace_path[4096];
static bool frozen;
static unsigned modes;
static int journal = -1;
static uint64_t checkpoint;

static bool
option(const char *key, bool fallback)
{
   const char *s = getenv(key);
   return s ? !strcmp(s, "1") : fallback;
}

static void
ydc_init(void)
{
   const char *prefix = getenv("YURN_VK_ERROR_PREFIX");
   const char *enable = getenv("YDC_VK_ERRORS");
   const char *deep = getenv("YDC_VK_DEEP");
   if (!prefix || prefix[0] != '/' || !enable || strcmp(enable, "1") ||
       !deep || strcmp(deep, "1"))
      return;
   int n = snprintf(trace_path, sizeof(trace_path), "%s-%d.log.panvk", prefix, getpid());
   if (n < 0 || (size_t)n >= sizeof(trace_path))
      trace_path[0] = 0;
   else {
      modes = (option("YDC_INPUTS", true) ? YDC_INPUTS : 0) |
              (option("YDC_LIVE", true) ? YDC_LIVE : 0) |
              (option("YDC_SYNC", false) ? YDC_SYNC : 0) |
              (option("YDC_HOLD", false) ? YDC_HOLD : 0) |
              (option("YDC_QUARANTINE", false) ? YDC_QUARANTINE : 0);
      if (modes & YDC_LIVE) {
         char path[sizeof(trace_path) + 8];
         snprintf(path, sizeof(path), "%s.live", trace_path);
         journal = open(path, O_WRONLY | O_CREAT | O_EXCL | O_CLOEXEC | O_NOFOLLOW, 0600);
         if (journal < 0)
            modes &= ~YDC_LIVE;
      }
      fprintf(stderr, "YDC PanVK trace v5 enabled pid=%d modes=%u\n", getpid(), modes);
   }
}

bool
ydc_option(unsigned flag)
{
   pthread_once(&trace_once, ydc_init);
   return (modes & flag) != 0;
}

static bool
ydc_begin(void)
{
   pthread_once(&trace_once, ydc_init);
   if (!trace_path[0])
      return false;
   pthread_mutex_lock(&trace_lock);
   if (!frozen)
      return true;
   pthread_mutex_unlock(&trace_lock);
   return false;
}

static uint64_t
ydc_ns(clockid_t clock)
{
   struct timespec t = {0};
   clock_gettime(clock, &t);
   return (uint64_t)t.tv_sec * 1000000000 + t.tv_nsec;
}

static struct ydc_row
ydc_record(const char *kind, const void *obj, uint64_t base,
           uint64_t size, uint64_t x, uint64_t y)
{
   return (struct ydc_row){kind, (uintptr_t)obj, base, size, x, y,
                           ydc_ns(CLOCK_MONOTONIC), ++serial, syscall(SYS_gettid), 0};
}

// Fields are decoded only while PanVK owns the source bytes. Never follow a
// GPU pointer, or read a descriptor set asynchronously from a fault handler.
#define YDC_FIELDS 65536
#define YDC_BINARIES 8192
struct ydc_field {
   uint64_t seq, slot, address, length, owner;
   uint32_t binding, element, type, tag;
   uint8_t raw[32];
};
static struct ydc_field fields[YDC_FIELDS];
static struct ydc_row binaries[YDC_BINARIES];
static uint64_t field_count, binary_count;

void
ydc_descriptors(const void *owner, uint64_t slot, const void *data, unsigned count,
                unsigned binding, unsigned element, unsigned type)
{
   if (!data || !count || !ydc_begin())
      return;
   for (unsigned i = 0; i < count; i++) {
      const uint8_t *p = (const uint8_t *)data + 32ull * i;
      uint32_t tag;
      memcpy(&tag, p, 4);
      uint64_t address = 0, length = 0;
      // Panfrost v12 genxml: buffer address at word 2, texture surfaces at 4.
      // Other tags invalidate an older slot without interpreting payload data.
      if ((tag & 15) == 9) {
         memcpy(&address, p + 8, 8);
         memcpy(&length, p + 4, 4);
      } else if ((tag & 15) == 2) {
         memcpy(&address, p + 16, 8);
         length = 32;
      }
      fields[field_count++ % YDC_FIELDS] = (struct ydc_field){
         ++serial, slot + 32ull * i, address, length, (uintptr_t)owner,
         binding, element, type, tag & 15, {0}};
      memcpy(fields[(field_count - 1) % YDC_FIELDS].raw, p, 32);
   }
   pthread_mutex_unlock(&trace_lock);
}

void
ydc_table(const void *cmd, uint64_t gpu, const void *data, unsigned count)
{
   if (!data || !ydc_begin())
      return;
   for (unsigned i = 0; i < count; i++) {
      uint64_t resource[2];
      memcpy(resource, (const uint8_t *)data + 16ull * i, sizeof(resource));
      fields[field_count++ % YDC_FIELDS] = (struct ydc_field){
         ++serial, gpu + 16ull * i, resource[0] & UINT64_C(0x00ffffffffffffff),
         resource[1], (uintptr_t)cmd, i, count, (resource[0] >> 56) & 1, 16, {0}};
      memcpy(fields[(field_count - 1) % YDC_FIELDS].raw, resource, 16);
   }
   pthread_mutex_unlock(&trace_lock);
}

// Absolute offsets distinguish overwritten code from a new shader at the same VA.
#define YDC_CODE_BYTES (32u * 1024 * 1024)
static uint8_t code_store[YDC_CODE_BYTES];
static uint64_t code_head, code_offsets[YDC_BINARIES], code_skipped;
#define YDC_SNAPSHOTS 8192
struct ydc_snapshot {
   struct ydc_row row;
   uint8_t raw[512];
};
static struct ydc_snapshot snapshots[3][YDC_SNAPSHOTS];
static uint64_t snapshot_count[3];

// Only driver-owned, CPU-readable, committed mappings are registered. A BO
// is removed before eviction/unmap under the same lock used by the sampler.
#define YDC_MAPS 16384
struct ydc_map {
   const void *dev, *bo;
   const uint8_t *cpu;
   uint64_t va, size, generation;
};
static struct ydc_map maps[YDC_MAPS];
static unsigned map_count;
static uint64_t generation;
static struct ydc_map dropped[512];
static unsigned drop_index;

void
ydc_mapping(const void *dev, const void *bo, uint64_t va, size_t size, const void *cpu)
{
   if (!ydc_option(YDC_INPUTS) || !ydc_begin())
      return;
   if (cpu && size && map_count < YDC_MAPS) {
      maps[map_count++] = (struct ydc_map){dev, bo, cpu, va, size, ++generation};
      history[event_count++ % YDC_EVENTS] = ydc_record("map_add", bo, va, size, generation, 0);
   } else if (cpu) {
      missed++;
   } else {
      for (unsigned i = 0; i < map_count; ++i) {
         if (maps[i].bo == bo && maps[i].dev == dev) {
            history[event_count++ % YDC_EVENTS] =
               ydc_record("map_drop", bo, maps[i].va, maps[i].size, maps[i].generation, 0);
            dropped[drop_index % 512] = maps[i];
            dropped[drop_index++ % 512].cpu = NULL;
            maps[i] = maps[--map_count];
            break;
         }
      }
   }
   pthread_mutex_unlock(&trace_lock);
}

static const struct ydc_map *
lookup_map(const void *dev, uint64_t va)
{
   for (unsigned i = map_count; i; --i) {
      const struct ydc_map *m = &maps[i-1];
      if (m->dev == dev && va >= m->va && va - m->va < m->size)
         return m;
   }
   return NULL;
}

uint64_t
ydc_start(void)
{
   if (!ydc_begin())
      return 0;
   uint64_t start = field_count;
   pthread_mutex_unlock(&trace_lock);
   return start;
}

static const uint8_t *
sample(const void *dev, const void *cmd, const char *kind, uint64_t va,
       uint64_t size, uint64_t slot, uint64_t *available)
{
   const struct ydc_map *m = lookup_map(dev, va);
   if (!m || size > m->size - (va - m->va)) {
      if (!m) {
         for (unsigned i = 0; i < 512; ++i) {
            const struct ydc_map *old = &dropped[(drop_index - 1 - i) % 512];
            if (old->dev == dev && va >= old->va && va - old->va < old->size) {
               history[event_count++ % YDC_EVENTS] =
                  ydc_record("past_map", cmd, va, size, slot, old->generation);
               return NULL;
            }
         }
      }
      history[event_count++ % YDC_EVENTS] =
         ydc_record(m ? "short_map" : "unknown_map", cmd, va, size, slot, m ? m->generation : 0);
      return NULL;
   }
   const uint8_t *p = m->cpu + (va - m->va);
   struct ydc_snapshot *s = &snapshots[2][snapshot_count[2]++ % YDC_SNAPSHOTS];
   size_t n = size < sizeof(s->raw) ? size : sizeof(s->raw);
   s->row = ydc_record(kind, cmd, va, n, slot, m->generation);
   memcpy(s->raw, p, n);
   *available = size;
   return p;
}

// Re-read the current descriptor bytes, including updates after recording.
// Do not chase arbitrary GPU pointers, sparse allocations or external imports.
void
ydc_inputs(const void *dev, const void *cmd, uint64_t start)
{
   if (!ydc_option(YDC_INPUTS) || !ydc_begin())
      return;
   unsigned budget = 2048, sets = 0;
   uint64_t scanned = 0;
   for (; scanned < YDC_FIELDS && scanned < field_count && field_count - scanned > start; scanned++) {
      const struct ydc_field *f = &fields[(field_count - 1 - scanned) % YDC_FIELDS];
      if (f->owner != (uintptr_t)cmd || f->tag != 16 || !f->length || !f->address)
         continue;
      if (!budget || sets == 128)
         break;
      sets++;
      uint64_t size = 0;
      const uint8_t *p = sample(dev, cmd, "set_bytes", f->address, f->length, f->slot, &size);
      if (!p || !f->type)
         continue;
      for (uint64_t off = 0; off + 32 <= size && budget; off += 32) {
         budget--;
         uint32_t len;
         uint64_t addr, unused_size;
         unsigned tag = p[off] & 15;
         if (tag != 9 && tag != 2)
            continue;
         memcpy(&addr, p + off + (tag == 9 ? 8 : 16), 8);
         memcpy(&len, p + off + 4, 4);
         if (tag == 2)
            len = 32;
         if (addr && len)
            sample(dev, cmd, tag == 9 ? "buffer" : "texture", addr, len,
                   f->address + off, &unused_size);
      }
   }
   history[event_count++ % YDC_EVENTS] =
      ydc_record("input_scan", cmd, 0, sets, 2048 - budget,
                 !budget || field_count - scanned > start);
   pthread_mutex_unlock(&trace_lock);
}


void
ydc_snapshot(const char *kind, const void *owner, uint64_t gpu,
             const void *data, size_t size, uint64_t aux)
{
   if (!data || !size || !ydc_begin())
      return;
   // Long-lived texture tables must survive many frames of per-draw captures.
   unsigned bank = !strcmp(kind, "surface");
   struct ydc_snapshot *s = &snapshots[bank][snapshot_count[bank]++ % YDC_SNAPSHOTS];
   size_t n = size > sizeof(s->raw) ? sizeof(s->raw) : size;
   s->row = ydc_record(kind, owner, gpu, n, size, aux);
   memcpy(s->raw, data, n);
   pthread_mutex_unlock(&trace_lock);
}

void
ydc_binary(const void *variant, uint64_t gpu, const void *data, unsigned size, unsigned stage)
{
   if (!data || !size || !ydc_begin())
      return;
   pthread_mutex_unlock(&trace_lock);
   // Stable FNV-1a identifier for matching code to BINARY and verifying export.
   uint64_t hash = UINT64_C(14695981039346656037);
   for (unsigned i = 0; i < size; i++)
      hash = (hash ^ ((const uint8_t *)data)[i]) * UINT64_C(1099511628211);
   if (!ydc_begin())
      return;
   unsigned index = binary_count++ % YDC_BINARIES;
   code_offsets[index] = UINT64_MAX;
   if (size <= YDC_CODE_BYTES) {
      unsigned start = code_head % YDC_CODE_BYTES;
      if (size > YDC_CODE_BYTES - start) {
         code_head += YDC_CODE_BYTES - start;
         start = 0;
      }
      code_offsets[index] = code_head;
      memcpy(code_store + start, data, size);
      code_head += size;
   } else {
      code_skipped++;
   }
   binaries[index] =
      ydc_record("binary", variant, gpu, size, hash, stage);
   pthread_mutex_unlock(&trace_lock);
}

void
ydc_event(const char *kind, const void *obj, uint64_t base,
          uint64_t size, uint64_t x, uint64_t y)
{
   if (!ydc_begin())
      return;
   struct ydc_row r = ydc_record(kind, obj, base, size, x, y);
   history[event_count++ % YDC_EVENTS] = r;
   if (journal >= 0 && ((!strcmp(kind, "emit") && x == 1) ||
                        !strcmp(kind, "fragment_stage") || !strcmp(kind, "cs_regs") ||
                        !strcmp(kind, "hold_bo") || !strcmp(kind, "release_bo"))) {
      char line[192] = {0};
      int len = snprintf(line, sizeof(line), "%llu %llu %s %llx %llx %llu %llx %llx %u",
                         (unsigned long long)r.seq, (unsigned long long)r.ns, kind,
                         (unsigned long long)r.object, (unsigned long long)base,
                         (unsigned long long)size, (unsigned long long)x, (unsigned long long)y, modes);
      if (len > 0 && (size_t)len < sizeof(line)) {
         memset(line + len, ' ', sizeof(line) - len);
         line[sizeof(line)-1] = '\n';
         if (pwrite(journal, line, sizeof(line), (checkpoint++ % 4096) * sizeof(line)) !=
             (ssize_t)sizeof(line)) {
            close(journal);
            journal = -1;
            fprintf(stderr, "YDC checkpoint write failed\n");
         }
      }
   }
   pthread_mutex_unlock(&trace_lock);
}

void
ydc_range(const char *kind, const void *dev, const void *obj,
          uint64_t base, uint64_t size, unsigned type, bool bind)
{
   if (!size || !ydc_begin())
      return;
   int *link = &buckets[((base >> 8) ^ ((uintptr_t)obj >> 4)) % YDC_SLOTS];
   if (bind) {
      int i = free_head;
      if (i)
         free_head = live_va[i].next;
      else if (unused <= YDC_SLOTS)
         i = unused++;
      if (i) {
         live_va[i] = ydc_record(kind, obj, base, size, type, (uintptr_t)dev);
         live_va[i].next = *link;
         *link = i;
      } else {
         missed++;
      }
   } else {
      while (*link) {
         struct ydc_row *r = &live_va[*link];
         if (r->object == (uintptr_t)obj && r->base == base && r->size == size &&
             r->y == (uintptr_t)dev && r->x == type && !strcmp(kind, r->kind))
            break;
         link = &r->next;
      }
      int i = *link;
      if (i) {
         retired[old_count++ % YDC_OLD] = ydc_record(kind, obj, base, size, type, (uintptr_t)dev);
         // Preserve the actual bind generation even if the same VA is reused.
         life[(old_count - 1) % YDC_OLD] = live_va[i];
         *link = live_va[i].next;
         live_va[i].kind = NULL;
         live_va[i].next = free_head;
         free_head = i;
      } else {
         unmatched++;
      }
   }
   pthread_mutex_unlock(&trace_lock);
}

static void
ydc_print(FILE *out, const char *state, const struct ydc_row *r)
{
   if (state[0] == 'R') {
      const struct ydc_row *start = &life[r - retired];
      fprintf(out, "RETIRED bind_seq=%llu bind_ns=%llu bind_tid=%ld",
              (unsigned long long)start->seq, (unsigned long long)start->ns, start->tid);
      state = "";
   }
   fprintf(out, "%s kind=%s seq=%llu mono_ns=%llu tid=%ld obj=0x%llx gpu=0x%llx bytes=%llu x=0x%llx y=0x%llx\n",
           state, r->kind, (unsigned long long)r->seq, (unsigned long long)r->ns,
           r->tid, (unsigned long long)r->object, (unsigned long long)r->base,
           (unsigned long long)r->size, (unsigned long long)r->x, (unsigned long long)r->y);
}

static void ydc_dump_raw(uint64_t sideband);

void
ydc_fault(const char *reason, const void *dev, unsigned group,
          unsigned status, uint64_t sideband)
{
   if (!ydc_begin())
      return;
   // Freeze before I/O. No driver thread waits on a file writer under trace_lock.
   frozen = true;
   pthread_mutex_unlock(&trace_lock);
   uint64_t mono = ydc_ns(CLOCK_MONOTONIC), wall = ydc_ns(CLOCK_REALTIME);
   int fd = open(trace_path, O_WRONLY | O_CREAT | O_EXCL | O_CLOEXEC | O_NOFOLLOW, 0600);
   FILE *out = fd >= 0 ? fdopen(fd, "w") : NULL;
   if (!out) {
      if (fd >= 0)
         close(fd);
      fprintf(stderr, "YDC PanVK trace open failed\n");
      return;
   }
   fprintf(out, "DRIVER v=2 pid=%d mono_ns=%llu CLOCK_REALTIME=%llu reason=%s dev=0x%llx group=%u status=0x%x sideband=0x%llx missed=%u unmatched=%u events=%llu retired=%llu\n",
           getpid(), (unsigned long long)mono, (unsigned long long)wall, reason,
           (unsigned long long)(uintptr_t)dev, group, status, (unsigned long long)sideband,
           missed, unmatched, (unsigned long long)event_count, (unsigned long long)old_count);
   for (uint64_t i = event_count > YDC_EVENTS ? event_count - YDC_EVENTS : 0; i < event_count; i++)
      ydc_print(out, "EVENT", &history[i % YDC_EVENTS]);
   fprintf(out, "TRACE fields=%llu binaries=%llu retained_fields=%u retained_binaries=%u modes=%u checkpoints=%llu journal=%d\n",
           (unsigned long long)field_count, (unsigned long long)binary_count,
           YDC_FIELDS, YDC_BINARIES, modes, (unsigned long long)checkpoint, journal >= 0);
   for (uint64_t i = binary_count > YDC_BINARIES ? binary_count - YDC_BINARIES : 0; i < binary_count; i++)
      ydc_print(out, "BINARY", &binaries[i % YDC_BINARIES]);
   for (uint64_t i = field_count > YDC_FIELDS ? field_count - YDC_FIELDS : 0; i < field_count; i++) {
      const struct ydc_field *f = &fields[i % YDC_FIELDS];
      fprintf(out, "FIELD seq=%llu slot=0x%llx gpu=0x%llx bytes=%llu obj=0x%llx binding=%u element=%u type=%u tag=%u\n",
              (unsigned long long)f->seq, (unsigned long long)f->slot,
              (unsigned long long)f->address, (unsigned long long)f->length,
              (unsigned long long)f->owner, f->binding, f->element, f->type, f->tag);
   }
   for (unsigned i = 1; i < unused; i++)
      if (live_va[i].kind)
         ydc_print(out, "ACTIVE", &live_va[i]);
   for (uint64_t i = old_count > YDC_OLD ? old_count - YDC_OLD : 0; i < old_count; i++) {
      ydc_print(out, "RETIRED", &retired[i % YDC_OLD]);
   }
   fprintf(out, "END_DRIVER\n");
   if (fclose(out))
      fprintf(stderr, "YDC PanVK trace write failed\n");
   ydc_dump_raw(sideband);
}

// Retain full instruction words from CPU-owned root chunks. Never look up
// or follow an address from a CALL after the GPU has reported an error.
#define YDC_ROOTS 192
#define YDC_OPS 4096
struct ydc_root_record {
   uintptr_t queue;
   uint64_t gpu, serial;
   unsigned subqueue, count;
   uint64_t words[YDC_OPS];
};
static struct ydc_root_record roots[YDC_ROOTS];
static uint64_t root_count;

void
ydc_root(const void *queue, unsigned subqueue, uint64_t gpu, const uint64_t *cpu,
         unsigned count, unsigned capacity)
{
   if (!cpu || (uintptr_t)cpu == UINTPTR_MAX || !count || count > capacity || !ydc_begin())
      return;
   struct ydc_root_record *r = &roots[root_count++ % YDC_ROOTS];
   r->queue = (uintptr_t)queue;
   r->gpu = gpu;
   r->subqueue = subqueue;
   r->serial = ++serial;
   r->count = count;
   for (unsigned i = 0; i < count && i < YDC_OPS; i++)
      r->words[i] = cpu[i];
   pthread_mutex_unlock(&trace_lock);
}

// Frozen metadata is immutable. Use the actual emitted job, not the most
// recently submitted command buffer (several jobs may already be queued).
static const struct ydc_root_record *
ydc_find_root(uintptr_t queue, unsigned subqueue, uint64_t job)
{
   for (uint64_t n = 0; n < event_count && n < YDC_EVENTS; n++) {
      const struct ydc_row *event = &history[(event_count - 1 - n) % YDC_EVENTS];
      if (event->object != queue || event->x != subqueue || event->y != job ||
          strcmp(event->kind, "emit"))
         continue;
      for (uint64_t j = 0; j < root_count && j < YDC_ROOTS; j++) {
         const struct ydc_root_record *r = &roots[(root_count - 1 - j) % YDC_ROOTS];
         if (r->queue == queue && r->serial < event->seq && r->subqueue == subqueue &&
             r->gpu == event->base && (uint64_t)r->count * 8 == event->size)
            return r;
      }
      break;
   }
   return NULL;
}

void
ydc_csf_dump(const void *queue, unsigned subqueue, uint64_t job, uint64_t completed,
             uint64_t gpu, const volatile void *cpu, unsigned capacity,
             uint64_t extract, uint64_t insert, uint32_t fragment, ydc_opcode_name name)
{
   pthread_mutex_lock(&trace_lock);
   bool ready = frozen && trace_path[0];
   pthread_mutex_unlock(&trace_lock);
   if (!ready || !name)
      return;

   // O_EXCL allows only one writer per subqueue even with concurrent waits.
   char path[sizeof(trace_path) + 32];
   snprintf(path, sizeof(path), "%s.cs%u", trace_path, subqueue);
   int fd = open(path, O_WRONLY | O_CREAT | O_EXCL | O_CLOEXEC | O_NOFOLLOW, 0600);
   if (fd < 0)
      return;
   FILE *out = fdopen(fd, "w");
   if (!out) {
      close(fd);
      return;
   }
   fprintf(out, "CSF pid=%d queue=0x%llx subqueue=%u target=%llu completed=%llu fragment=%u "
           "base=0x%llx capacity=%u extract=%llu insert=%llu\n", getpid(),
           (unsigned long long)(uintptr_t)queue, subqueue, (unsigned long long)job,
           (unsigned long long)completed, fragment, (unsigned long long)gpu, capacity,
           (unsigned long long)extract, (unsigned long long)insert);

   // Both counters are absolute byte positions. Walk at most one revolution,
   // mapping each complete instruction back into the owned CPU mapping.
   if (!cpu || (uintptr_t)cpu == UINTPTR_MAX || !capacity || capacity > 65536 ||
       ((capacity | extract | insert) & 7) || insert < extract ||
       insert - extract > capacity || gpu > UINT64_MAX - (capacity - 1)) {
      fprintf(out, "RING unavailable\n");
   } else {
      const volatile uint8_t *ring = cpu;
      for (uint64_t pos = extract; pos < insert; pos += 8) {
         unsigned off = pos % capacity;
         uint64_t word = 0;
         for (unsigned j = 0; j < 8; j++)
            word |= (uint64_t)ring[off + j] << (8 * j);
         unsigned op = word >> 56;
         fprintf(out, "RING gpu=0x%llx opcode=%u word=0x%016llx %s\n",
                 (unsigned long long)(gpu + off), op, (unsigned long long)word, name(op));
      }
   }
   // A fence can target a later job than the first unfinished one.
   const struct ydc_root_record *root =
      completed < job ? ydc_find_root((uintptr_t)queue, subqueue, completed + 1) : NULL;
   if (root) {
      fprintf(out, "ROOT job=%llu gpu=0x%llx count=%u truncated=%u\n",
              (unsigned long long)(completed + 1), (unsigned long long)root->gpu,
              root->count, (unsigned)(root->count > YDC_OPS));
      for (unsigned i = 0; i < root->count && i < YDC_OPS; i++)
         fprintf(out, "OP index=%u opcode=%u word=0x%016llx %s\n", i,
                 (unsigned)(root->words[i] >> 56), (unsigned long long)root->words[i],
                 name(root->words[i] >> 56));
   } else {
      fprintf(out, "ROOT unavailable\n");
   }
   fprintf(out, "END_CSF\n");
   if (fclose(out))
      fprintf(stderr, "YDC CSF trace write failed\n");
}

// A length-prefixed stream: a partial file still has a readable prefix.
// All words are little endian on Android arm64. No pointers are followed here.
static void
raw_block(FILE *out, const char *kind, uint64_t seq, uint64_t gpu, uint64_t obj,
          uint64_t x, uint64_t y, const void *data, uint64_t n)
{
   char tag[16] = {0};
   snprintf(tag, sizeof(tag), "%s", kind);
   const uint64_t hdr[] = {seq, gpu, obj, x, y, n};
   fwrite(tag, sizeof(tag), 1, out);
   fwrite(hdr, sizeof(hdr), 1, out);
   if (n)
      fwrite(data, 1, n, out);
}

static void
ydc_dump_raw(uint64_t sideband)
{
   char path[sizeof(trace_path) + 8];
   snprintf(path, sizeof(path), "%s.raw", trace_path);
   int fd = open(path, O_WRONLY | O_CREAT | O_EXCL | O_CLOEXEC | O_NOFOLLOW, 0600);
   FILE *out = fd >= 0 ? fdopen(fd, "wb") : NULL;
   if (!out) {
      if (fd >= 0)
         close(fd);
      fprintf(stderr, "YDC raw trace open failed\n");
      return;
   }
   setvbuf(out, NULL, _IOFBF, 131072);
   raw_block(out, "PANVK4", serial, sideband, getpid(), field_count, binary_count, NULL, 0);
   // Newest first for crash-time I/O. seq joins records to the text log.
   for (uint64_t n = 0; n < root_count && n < YDC_ROOTS; ++n) {
      const struct ydc_root_record *r = &roots[(root_count - 1 - n) % YDC_ROOTS];
      unsigned count = r->count < YDC_OPS ? r->count : YDC_OPS;
      raw_block(out, "root", r->serial, r->gpu, r->queue, r->subqueue, r->count,
                r->words, 8ull * count);
   }
   for (unsigned bank = 0; bank < 3; ++bank) {
      uint64_t count = snapshot_count[bank];
      for (uint64_t n = 0; n < count && n < YDC_SNAPSHOTS; ++n) {
         const struct ydc_snapshot *s = &snapshots[bank][(count - 1 - n) % YDC_SNAPSHOTS];
         const struct ydc_row *r = &s->row;
         raw_block(out, r->kind, r->seq, r->base, r->object, r->x, r->y, s->raw, r->size);
      }
   }
   for (uint64_t n = 0; n < field_count && n < YDC_FIELDS; ++n) {
      const struct ydc_field *f = &fields[(field_count - 1 - n) % YDC_FIELDS];
      raw_block(out, f->tag == 16 ? "table" : "desc", f->seq, f->slot, f->owner,
                f->address, f->tag, f->raw, f->tag == 16 ? 16 : 32);
   }
   uint64_t missing = 0;
   for (uint64_t n = 0; n < binary_count && n < YDC_BINARIES; ++n) {
      unsigned i = (binary_count - 1 - n) % YDC_BINARIES;
      const struct ydc_row *r = &binaries[i];
      if (code_offsets[i] == UINT64_MAX || code_head - code_offsets[i] > YDC_CODE_BYTES) {
         missing++;
         continue;
      }
      raw_block(out, "shader", r->seq, r->base, r->object, r->x, r->y,
                code_store + code_offsets[i] % YDC_CODE_BYTES, r->size);
   }
   raw_block(out, "END", serial, missing, code_skipped, snapshot_count[0] + snapshot_count[1] + snapshot_count[2], root_count, NULL, 0);
   bool failed = ferror(out) != 0;
   if (fclose(out) || failed)
      fprintf(stderr, "YDC raw trace write failed\n");
}
