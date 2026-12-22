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
      fprintf(stderr, "YDC PanVK trace v1 enabled pid=%d\n", getpid());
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
   fprintf(out, "DRIVER v=1 pid=%d mono_ns=%llu CLOCK_REALTIME=%llu reason=%s dev=0x%llx group=%u status=0x%x sideband=0x%llx missed=%u unmatched=%u events=%llu retired=%llu\n",
           getpid(), (unsigned long long)mono, (unsigned long long)wall, reason,
           (unsigned long long)(uintptr_t)dev, group, status, (unsigned long long)sideband,
           missed, unmatched, (unsigned long long)event_count, (unsigned long long)old_count);
   for (uint64_t i = event_count > YDC_EVENTS ? event_count - YDC_EVENTS : 0; i < event_count; i++)
      ydc_print(out, "EVENT", &history[i % YDC_EVENTS]);
   for (unsigned i = 1; i < unused; i++)
      if (live_va[i].kind)
         ydc_print(out, "ACTIVE", &live_va[i]);
   for (uint64_t i = old_count > YDC_OLD ? old_count - YDC_OLD : 0; i < old_count; i++)
      ydc_print(out, "RETIRED", &retired[i % YDC_OLD]);
   fprintf(out, "END_DRIVER\n");
   if (fclose(out))
      fprintf(stderr, "YDC PanVK trace write failed\n");
}
