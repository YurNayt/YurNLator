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

#define YDC_SLOTS 32768
#define YDC_OLD 2048
#define YDC_EVENTS 4096

struct ydc_row {
   const char *kind;
   uintptr_t object;
   uint64_t base, size, x, y, ns, seq;
   long tid;
   int next;
};

static struct ydc_row live_va[YDC_SLOTS + 1], retired[YDC_OLD], history[YDC_EVENTS];
static int buckets[YDC_SLOTS], free_head;
static unsigned unused = 1, missed, unmatched;
static uint64_t old_count, event_count, serial;
static pthread_mutex_t trace_lock = PTHREAD_MUTEX_INITIALIZER;
static pthread_once_t trace_once = PTHREAD_ONCE_INIT;
static char trace_path[4096];
static bool frozen;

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
   else
      fprintf(stderr, "YDC PanVK trace v3 enabled pid=%d\n", getpid());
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
#define YDC_FIELDS 16384
#define YDC_BINARIES 4096
struct ydc_field {
   uint64_t seq, slot, address, length, owner;
   uint32_t binding, element, type, tag;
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
         binding, element, type, tag & 15};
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
         resource[1], (uintptr_t)cmd, i, count, (resource[0] >> 56) & 1, 16};
   }
   pthread_mutex_unlock(&trace_lock);
}

void
ydc_binary(const void *variant, uint64_t gpu, const void *data, unsigned size, unsigned stage)
{
   if (!data || !size || !ydc_begin())
      return;
   pthread_mutex_unlock(&trace_lock);
   // Stable FNV-1a identifier for the compiled variant, never dump machine code.
   uint64_t hash = UINT64_C(14695981039346656037);
   for (unsigned i = 0; i < size; i++)
      hash = (hash ^ ((const uint8_t *)data)[i]) * UINT64_C(1099511628211);
   if (!ydc_begin())
      return;
   binaries[binary_count++ % YDC_BINARIES] =
      ydc_record("binary", variant, gpu, size, hash, stage);
   pthread_mutex_unlock(&trace_lock);
}

void
ydc_event(const char *kind, const void *obj, uint64_t base,
          uint64_t size, uint64_t x, uint64_t y)
{
   if (!ydc_begin())
      return;
   history[event_count++ % YDC_EVENTS] = ydc_record(kind, obj, base, size, x, y);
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
   fprintf(out, "%s kind=%s seq=%llu mono_ns=%llu tid=%ld obj=0x%llx gpu=0x%llx bytes=%llu x=0x%llx y=0x%llx\n",
           state, r->kind, (unsigned long long)r->seq, (unsigned long long)r->ns,
           r->tid, (unsigned long long)r->object, (unsigned long long)r->base,
           (unsigned long long)r->size, (unsigned long long)r->x, (unsigned long long)r->y);
}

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
   fprintf(out, "TRACE fields=%llu binaries=%llu retained_fields=%u retained_binaries=%u\n",
           (unsigned long long)field_count, (unsigned long long)binary_count,
           YDC_FIELDS, YDC_BINARIES);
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
   for (uint64_t i = old_count > YDC_OLD ? old_count - YDC_OLD : 0; i < old_count; i++)
      ydc_print(out, "RETIRED", &retired[i % YDC_OLD]);
   fprintf(out, "END_DRIVER\n");
   if (fclose(out))
      fprintf(stderr, "YDC PanVK trace write failed\n");
}

// Retain only instruction opcodes from CPU-owned root chunks. Never look up
// or follow an address from a CALL after the GPU has reported an error.
#define YDC_ROOTS 96
#define YDC_OPS 1024
struct ydc_root_record {
   uintptr_t queue;
   uint64_t gpu, serial;
   unsigned subqueue, count;
   uint8_t op[YDC_OPS];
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
      r->op[i] = cpu[i] >> 56;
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
         unsigned op = ring[off + 7];
         fprintf(out, "RING gpu=0x%llx opcode=%u %s\n",
                 (unsigned long long)(gpu + off), op, name(op));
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
         fprintf(out, "OP index=%u opcode=%u %s\n", i, root->op[i], name(root->op[i]));
   } else {
      fprintf(out, "ROOT unavailable\n");
   }
   fprintf(out, "END_CSF\n");
   if (fclose(out))
      fprintf(stderr, "YDC CSF trace write failed\n");
}
