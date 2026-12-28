// SPDX-License-Identifier: MIT
#include "ydc_trace.h"
#include <errno.h>
#include <fcntl.h>
#include <inttypes.h>
#include <sys/mman.h>
#include <pthread.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <strings.h>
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

// Variable length, process-local byte ring. Absolute positions reject stale
// entries even when a large sample overwrites many small records at once.
#define MAX_RECORDS 65536u
#define MAX_SAMPLE (1024u * 1024)
struct extra {
   struct ydc_row row;
   uint64_t offset;
};
static struct extra *extras;
static uint8_t *arena;
static uint64_t capacity, head, captured, clipped, omitted, map_misses;
static const char *const counters[] = {
   "hold_bo", "release_bo", "hold_set", "reuse_set", "set_alloc", "set_free",
   "sync_wait", "emit", "fragment_stage", "cs_regs", "fatal_queue", "idvs", "pool_reset", "heap_renew", "idx_bounds",
};
#define NCOUNTERS (sizeof(counters) / sizeof(counters[0]))
static uint64_t totals[NCOUNTERS], last_seen[NCOUNTERS], adds, drops;

static bool
option(const char *key, bool fallback)
{
   const char *s = getenv(key);
   return s ? !strcmp(s, "1") : fallback;
}


static void init9(void);
static FILE *v7;
static bool fbd19;
static unsigned seconds, mib_limit;
static const struct { const char *name; unsigned bit; } selections[] = {
   {"CAPTURE", Y7_CAPTURE}, {"MARKS", Y7_MARKS}, {"WAIT_BEFORE", Y7_BEFORE},
   {"WAIT_AFTER", Y7_AFTER}, {"BO_QUARANTINE", Y7_BO}, {"HEAP_ISOLATE", Y8_HEAP},
};

static unsigned
bounded(const char *key, unsigned fallback, unsigned upper)
{
   const char *s = getenv(key);
   if (!s)
      return fallback;
   char *end;
   unsigned long n = strtoul(s, &end, 10);
   return (*end || !n || n > upper) ? fallback : (unsigned)n;
}

static bool lite;
enum { TLS21_MIB = 768, FLOOR21_MIB = 768, SWAP21_MIB = 2560, SAMPLE21_MS = 100 };
static bool memory21;
static bool wls_enabled;
static size_t tls_idle_limit;
static bool list18;
static const char *stub18;
static uint64_t session18;

static bool
hashes18(const char *s)
{
   if (!s || !*s)
      return false;
   for (;;) {
      if (strspn(s, "0123456789abcdefABCDEF") != 64)
         return false;
      s += 64;
      if (!*s)
         return true;
      if (*s++ != ',')
         return false;
   }
}

static uint64_t next_page_ns;

static void
start7(const char *mode)
{
   char path[sizeof(trace_path) + 8];
   snprintf(path, sizeof(path), "%s.v7", trace_path);
   int fd = open(path, O_WRONLY | O_CREAT | O_EXCL | O_CLOEXEC | O_NOFOLLOW, 0600);
   if (fd < 0 || !(v7 = fdopen(fd, "w"))) {
      if (fd >= 0)
         close(fd);
      fprintf(stderr, "YDC dev7 cannot open journal, mode disabled\n");
      return;
   }
   seconds = bounded("YDC_BO_SECONDS", 2, 30);
   mib_limit = bounded("YDC_BO_MIB", 64, 256);
   const char *chosen = "INVALID";
   if (!option("YDC_SYNC", false) && !option("YDC_HOLD", false) &&
       !option("YDC_QUARANTINE", false)) {
      for (unsigned i = 0; i < sizeof(selections)/sizeof(selections[0]); i++) {
         if (!strcmp(mode, selections[i].name)) {
            modes = selections[i].bit;
            chosen = selections[i].name;
         }
      }
   }
   lite = (modes & Y8_HEAP) && option("PANVK_YDC_LITE", false);
   if (!strcmp(mode, "BASELINE")) {
      chosen = "BASELINE";
      modes = Y18_BASE | Y18_FS | Y12_PHASES | Y13_FS;
      fbd19 = option("PANVK_YDC_FBD19", false);
      if (fbd19 && option("PANVK_YDC_WAIT19", false))
         modes |= Y15_WAIT;
      if (fbd19 && option("PANVK_YDC_TILER20", false)) {
         modes |= Y20_TILER;
         if (option("PANVK_YDC_ZS20", false))
            modes |= Y20_ZS;
      }
      wls_enabled = false;
      tls_idle_limit = SIZE_MAX;
      lite = true;
      init9();
   }
   if (modes & Y8_HEAP) {
      if (option("PANVK_YDC_PHASES", false))
         modes |= Y12_PHASES;
      if (option("PANVK_YDC_DEFER", false))
         modes |= Y12_DEFER;
      if (lite && (modes & Y12_PHASES) && option("PANVK_YDC_FS", true))
         modes |= Y13_FS;
      if (option("PANVK_YDC_FS_SYNC", false))
         modes |= Y14_SYNC;
      if ((modes & Y13_FS) && option("PANVK_YDC_FS_WAIT", false))
         modes |= Y15_WAIT;
      if ((modes & Y15_WAIT) && option("PANVK_YDC_FS_DRAIN", false))
         modes |= Y16_DRAIN;
      if ((modes & Y15_WAIT) && option("PANVK_YDC_FS_HORIZONTAL", false))
         modes |= Y17_HORIZONTAL;
      if ((modes & Y13_FS) && option("PANVK_YDC_CPU_SYNC", false))
         modes |= Y15_CPU;
      init9();
   }
   if ((modes & Y13_FS) && (list18 || stub18))
      modes |= Y18_FS;
   fprintf(v7, "V7 pid=%d mode=%s", getpid(), chosen);
   for (unsigned i = 0; i < sizeof(selections)/sizeof(selections[0]); i++)
      fprintf(v7, " %s=%u", selections[i].name, !!(modes & selections[i].bit));
   fprintf(v7, " seconds=%u mib=%u extra_flush=%u legacy=0 lite=%u phases=%u defer=%u fs13=%u fs_wait=%u cpu_sync=%u fs_drain=%u fs_horizontal=%u\n",
           seconds, mib_limit, !!(modes & Y14_SYNC), lite, !!(modes & Y12_PHASES),
           !!(modes & Y12_DEFER), !!(modes & Y13_FS), !!(modes & Y15_WAIT), !!(modes & Y15_CPU),
           !!(modes & Y16_DRAIN), !!(modes & Y17_HORIZONTAL));
   if (modes & Y18_FS) {
      const bool base = modes & Y18_BASE;
      const char *debug = getenv("PANVK_DEBUG");
      const char *renew = getenv("PANVK_KBASE_HEAP_RENEW_WORK");
      char limit[32] = "off";
      if (tls_idle_limit != SIZE_MAX)
         snprintf(limit, sizeof(limit), "%zu", tls_idle_limit >> 20);
      fprintf(v7, "CONFIG18 YDC_MODE=%s YDC_VK_ERRORS=1 YDC_VK_DEEP=1"
              " PANVK_DEBUG=%s PANVK_KBASE_HEAP_RENEW_WORK=%s PANVK_KBASE_COHERENT_POOLS=%d"
              " PANVK_YDC_WLS=%d PANVK_YDC_TLS_CACHE_MB=%s PANVK_YDC_LITE=%d"
              " PANVK_YDC_PHASES=%d PANVK_YDC_DEFER=%d PANVK_YDC_FS=%d"
              " PANVK_YDC_FS_SYNC=%d PANVK_YDC_FS_WAIT=%d PANVK_YDC_FS_DRAIN=%d"
              " PANVK_YDC_CPU_SYNC=%d PANVK_YDC_FS_HORIZONTAL=%d"
              " PANVK_YDC_FS_LIST=%d PANVK_YDC_FS_STUB=%s cache=session marks_ls_wait=1"
              " heap_isolate=%d stub_invalid=%d\n",
              chosen, base || !debug || !*debug ? "off" : debug,
              base || !renew ? "65536" : renew,
              !base && option("PANVK_KBASE_COHERENT_POOLS", false), wls_enabled,
              limit,
              lite, !!(modes & Y12_PHASES), !!(modes & Y12_DEFER), !!(modes & Y13_FS),
              !!(modes & Y14_SYNC), !!(modes & Y15_WAIT), !!(modes & Y16_DRAIN),
              !!(modes & Y15_CPU), !!(modes & Y17_HORIZONTAL), list18,
              stub18 ? stub18 : "off", !!(modes & Y8_HEAP),
              !stub18 && getenv("PANVK_YDC_FS_STUB") && *getenv("PANVK_YDC_FS_STUB"));
      if (base && (fbd19 || option("PANVK_YDC_WAIT19", false)))
         fprintf(v7, "CONFIG19 PANVK_YDC_FBD19=%d PANVK_YDC_WAIT19=%d\n",
                 fbd19, !!(modes & Y15_WAIT));
      if (base && (option("PANVK_YDC_TILER20", false) || option("PANVK_YDC_ZS20", false)))
         fprintf(v7, "CONFIG20 PANVK_YDC_TILER20=%d PANVK_YDC_ZS20=%d\n",
                 !!(modes & Y20_TILER), !!(modes & Y20_ZS));
   }
   if (memory21)
      fprintf(v7, "CONFIG21 PANVK_YDC_MEMORY21=1 slots=1 cmd_tls_MiB=%d"
              " floor_MiB=%d swap_MiB=%d sample_ms=%d\n",
              TLS21_MIB, FLOOR21_MIB, SWAP21_MIB, SAMPLE21_MS);
   fflush(v7);
   fprintf(stderr, "YDC PanVK trace v9 enabled driver=dev21 pid=%d mode=%s seconds=%u mib=%u\n",
           getpid(), chosen, seconds, mib_limit);
}

// dev18 keeps the v9 wire format and existing capture tools.
static struct {
   uint64_t requests, allocations, failures, hits, waits, private_count;
   uint64_t requested, allocated, avoided, trimmed, dropped, largest, last_ns;
} wls;

bool
ydc_wls_enabled(void)
{
   ydc_option(0);
   return wls_enabled;
}

size_t
ydc_tls_idle_limit(void)
{
   ydc_option(0);
   return tls_idle_limit;
}

static void
ydc_init(void)
{
   list18 = option("PANVK_YDC_FS_LIST", false);
   const char *requested = getenv("PANVK_YDC_FS_STUB");
   if (hashes18(requested))
      stub18 = requested;
   struct timespec now = {0};
   clock_gettime(CLOCK_MONOTONIC, &now);
   session18 = ((uint64_t)now.tv_sec * 1000000000 + now.tv_nsec) ^ ((uint64_t)getpid() << 32);
   wls_enabled = option("PANVK_YDC_WLS", true);
   const char *cap = getenv("PANVK_YDC_TLS_CACHE_MB");
   tls_idle_limit = cap && !strcmp(cap, "off") ? SIZE_MAX :
      cap && !strcmp(cap, "0") ? 0 :
      (size_t)bounded("PANVK_YDC_TLS_CACHE_MB", 8, 256) * 1024 * 1024;
   const char *mode21 = getenv("YDC_MODE");
   memory21 = mode21 && !strcmp(mode21, "HEAP_ISOLATE") &&
              option("PANVK_YDC_MEMORY21", false);
   if (memory21) {
      wls_enabled = true;
      tls_idle_limit = 0;
   }
   const char *prefix = getenv("YURN_VK_ERROR_PREFIX");
   const char *enable = getenv("YDC_VK_ERRORS");
   const char *deep = getenv("YDC_VK_DEEP");
   if (!prefix || prefix[0] != '/' || !enable || strcmp(enable, "1") ||
       !deep || strcmp(deep, "1"))
      return;
   int n = snprintf(trace_path, sizeof(trace_path), "%s-%d.log.panvk", prefix, getpid());
   if (n < 0 || (size_t)n >= sizeof(trace_path))
      trace_path[0] = 0;
   else if ((getenv("YDC_MODE") && *getenv("YDC_MODE")) || list18 || stub18) {
      const char *profile = getenv("YDC_MODE");
      start7(profile && *profile ? profile : "BASELINE");
      if (!modes)
         trace_path[0] = 0;
   } else {
      modes = (option("YDC_INPUTS", true) ? YDC_INPUTS : 0) |
              (option("YDC_LIVE", true) ? YDC_LIVE : 0) |
              (option("YDC_SYNC", false) ? YDC_SYNC : 0) |
              (option("YDC_HOLD", false) ? YDC_HOLD : 0) |
              (option("YDC_QUARANTINE", false) ? YDC_QUARANTINE : 0);
      if (option("YDC_MAX", false)) {
         const char *v = getenv("YDC_MAX_MIB");
         char *end = NULL;
         unsigned long mib = v ? strtoul(v, &end, 10) : 64;
         if ((v && *end) || mib < 8 || mib > 256)
            mib = 64;
         capacity = mib * 1024 * 1024;
         arena = malloc(capacity);
         extras = calloc(MAX_RECORDS, sizeof(*extras));
         if (arena && extras)
            modes |= YDC_MAX | YDC_INPUTS;
         else {
            free(arena);
            free(extras);
            arena = NULL;
            extras = NULL;
            capacity = 0;
            fprintf(stderr, "YDC MAX allocation failed, using basic trace\n");
         }
      }
      if (modes & YDC_LIVE) {
         char path[sizeof(trace_path) + 8];
         snprintf(path, sizeof(path), "%s.live", trace_path);
         journal = open(path, O_WRONLY | O_CREAT | O_EXCL | O_CLOEXEC | O_NOFOLLOW, 0600);
         if (journal < 0)
            modes &= ~YDC_LIVE;
      }
      fprintf(stderr, "YDC PanVK trace v9 enabled driver=dev21 pid=%d modes=%u\n", getpid(), modes);
   }
}

bool
ydc_option(unsigned flag)
{
   pthread_once(&trace_once, ydc_init);
   return (modes & flag) != 0;
}

static bool
lite11(void)
{
   pthread_once(&trace_once, ydc_init);
   return lite;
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

bool
ydc_memory21_enabled(void)
{
   ydc_option(0);
   return memory21;
}

/* Per process, like panvk_mem_stats. Never hold this lock across BO creation. */
static pthread_mutex_t lock21 = PTHREAD_MUTEX_INITIALIZER;
static uint64_t pending21, sampled21, spent21, avail21, swap21;
static bool stopped21;

static uint64_t
read_kib21(const char *path, const char *key)
{
   FILE *f = fopen(path, "re");
   if (!f)
      return UINT64_MAX;
   char line[256];
   uint64_t value = UINT64_MAX;
   size_t n = strlen(key);
   while (fgets(line, sizeof(line), f)) {
      if (!strncmp(line, key, n) &&
          sscanf(line + n, "%" SCNu64, &value) == 1)
         break;
   }
   fclose(f);
   return value;
}

static const char *
reason21(uint64_t live, uint64_t bytes)
{
   const uint64_t cap = (uint64_t)TLS21_MIB << 20;
   if (avail21 == UINT64_MAX || swap21 == UINT64_MAX)
      return "telemetry";
   if (live > cap || pending21 > cap - live || bytes > cap - live - pending21)
      return "cmd_tls";
   if (swap21 >= SWAP21_MIB * 1024)
      return "swap";
   if (avail21 <= FLOOR21_MIB * 1024 + ((spent21 + bytes + 1023) >> 10))
      return "available";
   return NULL;
}

bool
ydc21_reserve(const uint64_t *counter, uint64_t bytes)
{
   int saved = errno;
   char record[384] = {0};
   pthread_mutex_lock(&lock21);
   if (!stopped21) {
      uint64_t now = ydc_ns(CLOCK_MONOTONIC);
      if (!sampled21 || now - sampled21 >= SAMPLE21_MS * 1000000ull) {
         avail21 = read_kib21("/proc/meminfo", "MemAvailable:");
         swap21 = read_kib21("/proc/self/status", "VmSwap:");
         sampled21 = now;
         spent21 = pending21;
      }
      uint64_t live = __atomic_load_n(counter, __ATOMIC_RELAXED);
      const char *reason = reason21(live, bytes);
      if (reason) {
         stopped21 = true;
         snprintf(record, sizeof(record),
                  "MEM21 reason=%s live_B=%" PRIu64 " pending_B=%" PRIu64
                  " request_B=%" PRIu64 " spent_B=%" PRIu64
                  " avail_KiB=%" PRIu64 " swap_KiB=%" PRIu64 "\n",
                  reason, live, pending21, bytes, spent21, avail21, swap21);
      } else {
         pending21 += bytes;
         spent21 += bytes;
      }
   }
   bool ok = !stopped21;
   pthread_mutex_unlock(&lock21);
   if (record[0]) {
      fputs(record, stderr);
      pthread_mutex_lock(&trace_lock);
      if (v7 && !frozen) {
         fputs(record, v7);
         fflush(v7);
      }
      pthread_mutex_unlock(&trace_lock);
   }
   errno = saved;
   return ok;
}

void
ydc21_finish(uint64_t bytes)
{
   pthread_mutex_lock(&lock21);
   pending21 -= bytes;
   pthread_mutex_unlock(&lock21);
}

static struct ydc_row
ydc_record(const char *kind, const void *obj, uint64_t base,
           uint64_t size, uint64_t x, uint64_t y)
{
   return (struct ydc_row){kind, (uintptr_t)obj, base, size, x, y,
                           ydc_ns(CLOCK_MONOTONIC), ++serial, syscall(SYS_gettid), 0};
}


// Control-plane observations only. The last emitted job is context for a BO
// operation; it need not be the job that used this allocation.
#define BO_RING 32768
#define Y7_QUEUES 32
struct job7 { const void *queue; uint64_t job; unsigned sq; };
struct queue7 {
   const void *dev, *queue;
   const volatile uint64_t *page;
   unsigned visibility;
   uint64_t emitted[3], ordinal;
};
static struct queue7 queues[Y7_QUEUES];
static uint64_t recording18;
static uint32_t shader18;

static void
hex18(char out[65], const uint8_t hash[32])
{
   const char digits[] = "0123456789abcdef";
   for (unsigned i = 0; i < 32; ++i) {
      out[2*i] = digits[hash[i] >> 4];
      out[2*i+1] = digits[hash[i] & 15];
   }
   out[64] = 0;
}

uint64_t
ydc18_session(void)
{
   return ydc_option(Y18_FS) ? session18 : 0;
}

bool
ydc18_selected(const uint8_t hash[32])
{
   if (!ydc_option(Y18_FS) || !stub18 || !memcmp(hash, (uint8_t[32]){0}, 32))
      return false;
   char text[65];
   hex18(text, hash);
   for (const char *p = stub18; ; p += 65) {
      if (!strncasecmp(p, text, 64))
         return true;
      if (!p[64])
         return false;
   }
}

uint32_t
ydc18_shader(const struct ydc18_info *info, uint64_t address, uint64_t size,
             unsigned regs, unsigned tls)
{
   if (!ydc_option(Y18_FS) || !ydc_begin())
      return 0;
   char hash[65];
   hex18(hash, info->hash);
   uint32_t id = ++shader18;
   fprintf(v7, "SHADER18 id=%u hash=%s va=0x%" PRIx64 " stub=%d unsupported=%d",
           id, hash, address, info->stub, info->unsupported);
   if (list18 || stub18)
      fprintf(v7, " bytes=%" PRIu64 " regs=%u tls=%u discard=%d depth=%d stencil=%d"
              " resource_write=%d loops=%u data_loop=%u unknown_loop=%u",
              size, regs, tls, info->discard, info->depth, info->stencil, info->writes,
              info->loops, info->dynamic, info->unknown);
   fputc('\n', v7);
   if (info->stub || info->unsupported)
      fflush(v7);
   pthread_mutex_unlock(&trace_lock);
   return id;
}

void
ydc18_begin(struct ydc18_pass *state)
{
   *state = (struct ydc18_pass){0};
   if (ydc_option(Y18_FS) && ydc_begin()) {
      state->recording = ++recording18;
      pthread_mutex_unlock(&trace_lock);
   }
}

// Full sets are streamed in chunks. The reader unions IDs by SPIR-V hash.
static void
ids18(struct ydc18_pass *s, unsigned pass)
{
   if (s->count) {
      fprintf(v7, "IDS18 rec=%" PRIu64 " pass=%u ids=", s->recording, pass);
      for (unsigned i = 0; i < s->count; i++)
         fprintf(v7, "%s%u", i ? "," : "", s->ids[i]);
      fputc('\n', v7);
      s->count = 0;
   }
}

void
ydc18_draw(struct ydc18_pass *s, unsigned pass, uint32_t id)
{
   if (!s->recording)
      return;
   ++s->draws;
   for (unsigned i = 0; i < s->count; ++i)
      if (s->ids[i] == id)
         return;
   if (s->count == 32) {
      if (!ydc_begin())
         return;
      ids18(s, pass);
      pthread_mutex_unlock(&trace_lock);
   }
   s->ids[s->count++] = id;
}

void
ydc18_pass_end(struct ydc18_pass *s, unsigned pass, unsigned width,
                unsigned height, unsigned targets)
{
   if (!s->recording || !ydc_begin())
      return;
   ids18(s, pass);
   fprintf(v7, "PASS18 rec=%" PRIu64 " pass=%u size=%ux%u rt=%u draws=%u\n",
           s->recording, pass, width, height, targets, s->draws);
   s->draws = 0;
   pthread_mutex_unlock(&trace_lock);
}

void
ydc18_bind(const void *queue, uint64_t gpu, uint64_t recording)
{
   if (!recording || !ydc_begin())
      return;
   fprintf(v7, "BIND18 q=%p gpu=%" PRIx64 " rec=%" PRIu64 "\n", queue, gpu, recording);
   pthread_mutex_unlock(&trace_lock);
}

void
ydc18_publish(const void *queue, uint64_t last)
{
   if (!ydc_option(Y18_FS) || !ydc_begin())
      return;
   for (unsigned i = 0; i < Y7_QUEUES; ++i) {
      if (queues[i].queue != queue || !queues[i].page)
         continue;
      fprintf(v7, "PUB18 q=%p job=%" PRIu64 " done=%" PRIu64 "\n",
              queue, last, queues[i].page[8]);
      break;
   }
   pthread_mutex_unlock(&trace_lock);
}

static struct {
   struct ydc_row r;
   struct job7 context;
   uint64_t sent[3], done[3];
} bo_log[BO_RING];
static uint64_t bo_count, emitted, skipped_queues, skipped_waits;
static _Thread_local struct job7 waiting;

// dev9: CPU-only flight recorder. All operations run under trace_lock.
// Pre-trigger data stays in RAM. Drop whole records on wrap, keep a bounded
// tail after the first notification even when the final fault is minutes later.
#define FLIGHT_BYTES (8u * 1024u * 1024u)
#define FLIGHT_INDEX 65536u
struct flight_header {
   char tag[16];
   uint64_t seq, ns, object, gpu, size, x, y, payload;
};
_Static_assert(sizeof(struct flight_header) == 80, "flight format");
static uint8_t *flight;
static uint64_t positions[FLIGHT_INDEX], first9, next9, cursor9;
static uint64_t poll9, post_bytes;
static unsigned post_jobs;
static int heap9 = -1;
static FILE *out9;
static bool triggered9, finished9;
static char signal9[sizeof(trace_path) + 16];

static void
init9(void)
{
   snprintf(signal9, sizeof(signal9), "%s.first58", trace_path);
   char path[sizeof(trace_path)+16];
   snprintf(path, sizeof(path), "%s.heap", trace_path);
   heap9 = open(path, O_WRONLY | O_CREAT | O_EXCL | O_CLOEXEC | O_NOFOLLOW, 0600);
   flight = malloc(FLIGHT_BYTES);
   if (!flight || heap9 < 0)
      fprintf(stderr, "YDC dev9 recorder incomplete heap=%d flight=%d\n", heap9 >= 0, !!flight);
}

static void
lifetime9(const struct ydc_row *r)
{
   if (heap9 < 0)
      return;
   char line[320];
   int n = snprintf(line, sizeof(line), "%s %" PRIu64 " %" PRIu64 " %" PRIu64
                    " 0x%" PRIxPTR " 0x%" PRIx64 " %" PRIu64 " 0x%" PRIx64 " 0x%" PRIx64 "\n",
                    r->kind, r->seq, r->ns, ydc_ns(CLOCK_BOOTTIME), r->object,
                    r->base, r->size, r->x, r->y);
   if (n <= 0 || (size_t)n >= sizeof(line) || write(heap9, line, n) != n) {
      close(heap9);
      heap9 = -1;
      fprintf(stderr, "YDC heap history write failed\n");
   }
}

static void
ring_write9(const void *data, size_t size)
{
   size_t pos = cursor9 % FLIGHT_BYTES;
   size_t n = size < FLIGHT_BYTES - pos ? size : FLIGHT_BYTES - pos;
   memcpy(flight + pos, data, n);
   if (size > n)
      memcpy(flight, (const uint8_t *)data + n, size - n);
   cursor9 += size;
}

static void
packet9(struct ydc_row r, const void *data, size_t size)
{
   if (!flight || finished9 || size > 32768)
      return;
   struct flight_header h = {{0}, r.seq, r.ns, r.object, r.base, r.size, r.x, r.y, size};
   snprintf(h.tag, sizeof(h.tag), "%s", r.kind);
   if (out9) {
      if (post_bytes + sizeof(h) + size > FLIGHT_BYTES &&
          strcmp(r.kind, "fatal_end") && strcmp(r.kind, "window_end")) {
         post_bytes = FLIGHT_BYTES;
         return;
      }
      fwrite(&h, 1, sizeof(h), out9);
      if (size)
         fwrite(data, 1, size, out9);
      post_bytes += sizeof(h) + size;
      return;
   }
   while (first9 < next9 && (next9 - first9 >= FLIGHT_INDEX ||
          cursor9 + sizeof(h) + size - positions[first9 % FLIGHT_INDEX] > FLIGHT_BYTES))
      first9++;
   positions[next9++ % FLIGHT_INDEX] = cursor9;
   ring_write9(&h, sizeof(h));
   if (size)
      ring_write9(data, size);
}

// The completion page is owned by the registered queue until ydc7_queue(NULL).
// These are best-effort CPU observations, not assertions of GPU completion.
static void
pages9(void)
{
   for (unsigned i = 0; i < Y7_QUEUES; ++i) {
      const struct queue7 *q = &queues[i];
      if (!q->page)
         continue;
      uint64_t buf[Y7_BASE/8 + Y7_POINTS * Y7_PASSES];
      for (unsigned j = 0; j < sizeof(buf)/8; ++j)
         buf[j] = q->page[j];
      packet9(ydc_record("marks9", q->queue, 0, sizeof(buf), q->visibility,
                         q->emitted[1]), buf, sizeof(buf));
   }
}

static void
trigger9(const char *reason)
{
   if (!flight || triggered9)
      return;
   triggered9 = true;
   struct ydc_row stamp = ydc_record(reason, NULL, 0, getpid(), first9, ydc_ns(CLOCK_BOOTTIME));
   lifetime9(&stamp);
   packet9(stamp, NULL, 0);
   pages9();
   char path[sizeof(trace_path)+16];
   snprintf(path, sizeof(path), "%s.flight", trace_path);
   int fd = open(path, O_WRONLY | O_CREAT | O_EXCL | O_CLOEXEC | O_NOFOLLOW, 0600);
   out9 = fd >= 0 ? fdopen(fd, "wb") : NULL;
   if (!out9) {
      if (fd >= 0)
         close(fd);
      finished9 = true;
      fprintf(stderr, "YDC flight open failed\n");
      return;
   }
   setvbuf(out9, NULL, _IOFBF, 65536);
   uint64_t start = positions[first9 % FLIGHT_INDEX];
   size_t bytes = cursor9 - start, pos = start % FLIGHT_BYTES;
   size_t n = bytes < FLIGHT_BYTES - pos ? bytes : FLIGHT_BYTES - pos;
   fwrite(flight + pos, 1, n, out9);
   if (bytes > n)
      fwrite(flight, 1, bytes - n, out9);
   if (fflush(out9) || ferror(out9))
      fprintf(stderr, "YDC flight prefix incomplete\n");
}

static void
finish9(const char *reason)
{
   if (!out9)
      return;
   packet9(ydc_record(reason, NULL, 0, post_jobs, post_bytes, 0), NULL, 0);
   bool failed = ferror(out9);
   if (fclose(out9) || failed)
      fprintf(stderr, "YDC flight tail incomplete\n");
   out9 = NULL;
   finished9 = true;
}

static void
observe9(struct ydc_row r)
{
   if (!strcmp(r.kind, "heap_new") || !strcmp(r.kind, "heap_retire") ||
       !strcmp(r.kind, "heap_term") || !strcmp(r.kind, "heap_gone") ||
       !strcmp(r.kind, "heap_failed") || !strcmp(r.kind, "heap_renew") ||
       !strcmp(r.kind, "geom_slot") || !strcmp(r.kind, "geom_switch"))
      lifetime9(&r);
   // geom_slot follows the descriptor write, before the next submission.
   // Preserve the previous generation's high water marks outside the ring.
   if (!strcmp(r.kind, "geom_slot")) {
      for (unsigned i = 0; i < Y7_QUEUES; ++i) {
         const struct queue7 *q = &queues[i];
         if (!q->page || (uintptr_t)q->queue != r.object)
            continue;
         struct ydc_row limit = ydc_record("slot_limit", q->queue, r.base, r.y,
                                          q->emitted[0], q->emitted[1]);
         struct ydc_row seen = ydc_record("slot_seen", q->queue, r.base, r.y,
                                         q->page[0], q->page[8]);
         lifetime9(&limit);
         lifetime9(&seen);
         break;
      }
   }
   if (finished9 || !flight)
      return;
   bool emit = !strcmp(r.kind, "emit") && r.x == 1;
   bool regs = !strcmp(r.kind, "cs_regs");
   bool hit = (regs && (r.size & 255) == 0x58) ||
              (!strcmp(r.kind, "recoverable") && (r.y & 255) == 0x58);
   packet9(r, NULL, 0);
   if (emit || regs || hit || !strcmp(r.kind, "done")) {
      if ((emit || regs) && (!lite || r.ns >= next_page_ns)) {
         pages9();
         next_page_ns = r.ns + 10000000;
      }
      if (hit)
         trigger9("driver58");
      else if (!triggered9 && r.ns >= poll9) {
         poll9 = r.ns + 10000000;
         if (access(signal9, F_OK) == 0)
            trigger9("kernel_signal");
      } else if (emit && out9) {
         post_jobs++;
         if (!(post_jobs % 8))
            fflush(out9);
      }
   }
   if (out9 && (post_jobs >= 128 || post_bytes >= FLIGHT_BYTES))
      finish9("window_end");
}


static void
record_bo(const void *dev, const char *action, const void *obj,
          uint64_t va, uint64_t bytes, unsigned flags)
{
   if (!(modes & Y7_ANY))
      return;
   unsigned i = bo_count++ % BO_RING;
   bo_log[i].r = ydc_record(action, obj, va, bytes, flags, (uintptr_t)dev);
   bo_log[i].context = (struct job7){0};
   const struct queue7 *last = NULL;
   uint64_t latest = 0;
   for (unsigned k = 0; k < Y7_QUEUES; k++) {
      const struct queue7 *q = &queues[k];
      if (q->dev == dev && q->ordinal > latest) {
         last = q;
         latest = q->ordinal;
         unsigned sq = (unsigned)(latest & 3);
         bo_log[i].context = (struct job7){q->queue, q->emitted[sq], sq};
      }
   }
   // Context only. This queue may not be the consumer of this BO.
   if (last && (modes & (Y8_HEAP | Y18_BASE))) {
      for (unsigned sq = 0; sq < 3; ++sq) {
         bo_log[i].sent[sq] = last->emitted[sq];
         bo_log[i].done[sq] = last->page[8*sq];
      }
   }
}

/* Counts CPU recording requests, not completed GPU jobs or resident bytes.
 * All updates and snapshots are serialized by trace_lock. */
static void
wls_summary(FILE *out, uint64_t ns)
{
   fprintf(out, "WLS dev=18 mono_ns=%" PRIu64 " enabled=%u idle_limit=%zu"
           " requests=%" PRIu64 " allocations=%" PRIu64 " failed=%" PRIu64
           " private=%" PRIu64 " reuse=%" PRIu64 " waits=%" PRIu64
           " requested_B=%" PRIu64 " allocated_B=%" PRIu64 " avoided_B=%" PRIu64
           " max_B=%" PRIu64 " trim_bos=%" PRIu64 " trim_B=%" PRIu64 "\n",
           ns, (unsigned)wls_enabled, tls_idle_limit, wls.requests, wls.allocations,
           wls.failures, wls.private_count, wls.hits, wls.waits, wls.requested,
           wls.allocated, wls.avoided, wls.largest, wls.dropped, wls.trimmed);
}

static void
wls_record(const struct ydc_row *r)
{
   if (!strcmp(r->kind, "wls_trim")) {
      wls.trimmed += r->size;
      wls.dropped += r->x;
   } else {
      ++wls.requests;
      wls.requested += r->size;
      if (r->size > wls.largest)
         wls.largest = r->size;
      if (!r->base) {
         ++wls.failures;
      } else if (!strcmp(r->kind, "wls_reuse")) {
         ++wls.hits;
         wls.waits += !!r->y;
         wls.avoided += r->size;
      } else {
         ++wls.allocations;
         wls.allocated += r->size;
         wls.private_count += !strcmp(r->kind, "wls_private");
      }
   }
   if (!wls.last_ns || r->ns - wls.last_ns >= 10000000000ull) {
      wls.last_ns = r->ns;
      if (v7) {
         wls_summary(v7, r->ns);
         fflush(v7);
      } else {
         wls_summary(stderr, r->ns);
      }
   }
}

static void
dump7(const char *reason, const void *dev, unsigned status, uint64_t sideband)
{
   if (!v7 || !(modes & Y7_ANY))
      return;
   // Called with trace_lock held, so the registered pages cannot be unmapped.
   // Snapshot before file I/O. No cache invalidation or new GPU submission.
   static uint64_t td20[Y7_QUEUES][Y20_WORDS];
   static uint64_t page[Y7_QUEUES][(Y7_BASE / 8) + Y7_POINTS * Y7_PASSES];
   for (unsigned k = 0; k < Y7_QUEUES; k++) {
      const struct queue7 *q = &queues[k];
      if (!q->page || q->dev != dev)
         continue;
      for (unsigned i = 0; i < sizeof(page[k])/8; i++)
         page[k][i] = q->page[i];
      if (modes & Y20_TILER) {
         for (unsigned i = 0; i < Y20_WORDS; ++i)
            td20[k][i] = q->page[Y20_BASE/8 + i];
         if (td20[k][0] != q->page[Y20_BASE/8])
            td20[k][Y20_WORDS-1] = 0;
      }
   }
   wls_summary(v7, ydc_ns(CLOCK_MONOTONIC));
   bool fault = strcmp(reason, "close") != 0;
   fprintf(v7, "%s reason=%s mono_ns=%" PRIu64 " real_ns=%" PRIu64
           " dev=%p status=0x%x sideband=0x%" PRIx64 " emitted=%" PRIu64
           " skipped_queues=%" PRIu64 " skipped_waits=%" PRIu64
           " wait_queue=%p wait_sq=%u target=%" PRIu64 " bo_events=%" PRIu64 "\n",
           fault ? "FAULT" : "CLOSE", reason, ydc_ns(CLOCK_MONOTONIC),
           ydc_ns(CLOCK_REALTIME), dev, status, sideband, emitted, skipped_queues,
           skipped_waits, fault ? waiting.queue : NULL, fault ? waiting.sq : 0,
           fault ? waiting.job : 0, bo_count);
   fflush(v7);
   for (unsigned k = 0; k < Y7_QUEUES; k++) {
      const struct queue7 *q = &queues[k];
      if (!q->page || q->dev != dev)
         continue;
      fprintf(v7, "QUEUE queue=%p visibility=%u guaranteed=0", q->queue, q->visibility);
      for (unsigned i = 0; i < 3; i++)
         fprintf(v7, " emitted%u=%" PRIu64 " done%u=%" PRIu64 " pre%u=%" PRIu64,
                 i, q->emitted[i], i, page[k][8*i], i, page[k][8*i+3] & UINT64_C(0xfffffffffff));
      fprintf(v7, "\n");
      if (modes & Y12_PHASES) {
         const uint64_t mask = UINT64_C(0xfffffffffff);
         fprintf(v7, "FS_PHASE queue=%p pre=%" PRIu64 " returned=%" PRIu64
                 " retired=%" PRIu64 " done=%" PRIu64 "\n", q->queue,
                 page[k][11] & mask, page[k][12] & mask, page[k][13] & mask, page[k][8]);
      }
      if (modes & Y20_TILER) {
         fprintf(v7, "TD20 queue=%p words=", q->queue);
         for (unsigned i = 0; i < Y20_WORDS; ++i)
            fprintf(v7, "%s%" PRIx64, i ? "," : "", td20[k][i]);
         fputc('\n', v7);
      }
      if (modes & Y7_GPU) {
         for (unsigned i = 0; i < Y7_POINTS * Y7_PASSES; i++) {
            uint64_t m = page[k][Y7_BASE/8 + i];
            if (m)
               fprintf(v7, "MARK queue=%p slot=%u point=%u pass=%u job=%u\n",
                       q->queue, i/Y7_POINTS, i%Y7_POINTS, (unsigned)(m>>32), (unsigned)m);
         }
      }
   }
   if (fault) {
      for (uint64_t n = bo_count > BO_RING ? bo_count-BO_RING : 0; n < bo_count; n++) {
         const struct ydc_row *r = &bo_log[n % BO_RING].r;
         const struct job7 *j = &bo_log[n % BO_RING].context;
         fprintf(v7, "BO op=%s seq=%" PRIu64 " mono_ns=%" PRIu64
                 " dev=0x%" PRIx64 " obj=0x%" PRIxPTR " va=0x%" PRIx64
                 " bytes=%" PRIu64 " flags=0x%" PRIx64 " queue=%p sq=%u job=%" PRIu64 "\n",
                 r->kind, r->seq, r->ns, r->y, r->object, r->base, r->size, r->x,
                 j->queue, j->sq, j->job);
         if (j->queue && (modes & (Y8_HEAP | Y18_BASE))) {
            const uint64_t *sent = bo_log[n % BO_RING].sent;
            const uint64_t *done = bo_log[n % BO_RING].done;
            fprintf(v7, "BO_PROGRESS seq=%" PRIu64 " sent=%" PRIu64 ",%" PRIu64 ",%" PRIu64
                    " done=%" PRIu64 ",%" PRIu64 ",%" PRIu64 "\n",
                    r->seq, sent[0], sent[1], sent[2], done[0], done[1], done[2]);
         }
      }
   }
   fprintf(v7, "END7\n");
   fflush(v7);
}

void
ydc7_queue(const void *dev, const void *queue, const void *page, unsigned visibility)
{
   if (!ydc_option(Y7_ANY) || !ydc_begin())
      return;
   for (unsigned i = 0; i < Y7_QUEUES; i++) {
      if (page ? !queues[i].page : queues[i].queue == queue) {
         if (!page) {
            if (flight && !triggered9 && access(signal9, F_OK) == 0)
               trigger9("kernel_signal");
            dump7("close", dev, 0, 0);
            if (out9) {
               pages9();
               fflush(out9);
            }
         }
         if (!page && heap9 >= 0) {
            struct ydc_row close = ydc_record("queue_close", queue, 0, 0, 0, 0);
            lifetime9(&close);
            if (flight && !finished9)
               packet9(close, NULL, 0);
         }
         if ((modes & Y18_FS) && page)
            fprintf(v7, "OPEN18 q=%p\n", queue);
         queues[i] = page ? (struct queue7){dev,queue,page,visibility,{0},0}
                          : (struct queue7){0};
         pthread_mutex_unlock(&trace_lock);
         return;
      }
   }
   if (page)
      skipped_queues++;
   pthread_mutex_unlock(&trace_lock);
}

void
ydc7_wait(const void *queue, unsigned sq, uint64_t target)
{
   waiting = (struct job7){queue, target, sq};
}

// Ownership is transferred only for native free-on-munmap SAME_VA mappings.
// One joinable worker per kbase device, with a process-wide byte ceiling.
struct ydc7_hold {
   pthread_t worker;
   pthread_mutex_t lock;
   pthread_cond_t wake;
   bool stop;
   unsigned first, count;
   const void *device;
   struct { void *p; size_t size; uint64_t deadline; } entries[256];
};
static size_t held7;

static void *
expire7(void *arg)
{
   struct ydc7_hold *h = arg;
   pthread_mutex_lock(&h->lock);
   while (!h->stop || h->count) {
      if (!h->count) {
         pthread_cond_wait(&h->wake, &h->lock);
         continue;
      }
      unsigned i = h->first;
      uint64_t d = h->entries[i].deadline;
      if (!h->stop && ydc_ns(CLOCK_MONOTONIC) < d) {
         struct timespec until = {d / 1000000000, d % 1000000000};
         pthread_cond_timedwait(&h->wake, &h->lock, &until);
         continue;
      }
      void *p = h->entries[i].p;
      size_t size = h->entries[i].size;
      h->first = (i+1) % 256;
      h->count--;
      pthread_mutex_unlock(&h->lock);
      int ret = munmap(p, size);
      if (ydc_begin()) {
         if (!ret)
            held7 -= size;
         record_bo(h->device, ret ? "unmap_error" : "unmap", NULL, (uintptr_t)p, size, 0);
         pthread_mutex_unlock(&trace_lock);
      }
      pthread_mutex_lock(&h->lock);
   }
   pthread_mutex_unlock(&h->lock);
   return NULL;
}

struct ydc7_hold *
ydc7_create(const void *device)
{
   if (!ydc_option(Y7_BO | Y12_DEFER))
      return NULL;
   struct ydc7_hold *h = calloc(1, sizeof(*h));
   if (!h)
      return NULL;
   h->device = device;
   pthread_condattr_t a;
   if (pthread_condattr_init(&a))
      goto fail;
   if (pthread_condattr_setclock(&a, CLOCK_MONOTONIC) || pthread_cond_init(&h->wake, &a)) {
      pthread_condattr_destroy(&a);
      goto fail;
   }
   pthread_condattr_destroy(&a);
   if (pthread_mutex_init(&h->lock, NULL))
      goto cond;
   if (!pthread_create(&h->worker, NULL, expire7, h))
      return h;
   pthread_mutex_destroy(&h->lock);
cond:
   pthread_cond_destroy(&h->wake);
fail:
   free(h);
   fprintf(stderr, "YDC dev7 quarantine unavailable\n");
   return NULL;
}

bool
ydc7_defer(struct ydc7_hold *h, void *p, size_t size)
{
   if (!h || !p || !size || !ydc_begin())
      return false;
   pthread_mutex_lock(&h->lock);
   bool ok = !h->stop && h->count < 256 && size <= (size_t)mib_limit*1024*1024-held7;
   if (ok) {
      unsigned i = (h->first + h->count++) % 256;
      h->entries[i].p = p;
      h->entries[i].size = size;
      h->entries[i].deadline = ydc_ns(CLOCK_MONOTONIC) + seconds * UINT64_C(1000000000);
      held7 += size;
      pthread_cond_signal(&h->wake);
   }
   record_bo(h->device, ok ? "hold" : "limit", NULL, (uintptr_t)p, size, 0);
   pthread_mutex_unlock(&h->lock);
   pthread_mutex_unlock(&trace_lock);
   return ok;
}

void
ydc7_destroy(struct ydc7_hold *h)
{
   if (!h)
      return;
   pthread_mutex_lock(&h->lock);
   h->stop = true;
   pthread_cond_signal(&h->wake);
   pthread_mutex_unlock(&h->lock);
   pthread_join(h->worker, NULL);
   pthread_cond_destroy(&h->wake);
   pthread_mutex_destroy(&h->lock);
   free(h);
}

// Only called with trace_lock held and a validated CPU source.
static void
capture(const char *kind, const void *obj, uint64_t gpu, const void *src,
        uint64_t requested, size_t limit, uint64_t aux)
{
   if (!arena || !requested)
      return;
   size_t n = requested < limit ? requested : limit;
   if (!n) {
      omitted++;
      return;
   }
   if (n < requested)
      clipped++;
   size_t pos = head % capacity;
   if (n > capacity - pos) {
      head += capacity - pos;
      pos = 0;
   }
   struct extra *e = &extras[captured++ % MAX_RECORDS];
   e->offset = head;
   e->row = ydc_record(kind, obj, gpu, n, requested, aux);
   memcpy(arena + pos, src, n);
   head += n;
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
   if (!data || !count || lite11() || !ydc_begin())
      return;
   if (flight)
      packet9(ydc_record("descriptors", owner, slot, 32ull * count, binding, type),
              data, 32ull * (count > 64 ? 64 : count));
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
   if (!data || lite11() || !ydc_begin())
      return;
   if (flight && count)
      packet9(ydc_record("table", cmd, gpu, 16ull * count, count, 0),
              data, 16ull * (count > 64 ? 64 : count));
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
   uint64_t va, size, generation, born;
   enum ydc15_cache policy;
   ydc_clean_fn clean;
};
static struct ydc_map maps[YDC_MAPS];
static unsigned map_count;
static uint64_t generation;
static struct ydc_map dropped[512];
static unsigned drop_index;

#define CACHE14_COUNT 512
struct cache14 {
   const void *dev, *bo;
   uint64_t offset, size, seq;
   enum ydc_cache_op op;
};
static struct cache14 cache14[CACHE14_COUNT];
static uint64_t cache14_count;

void
ydc_cache14(const void *dev, const void *bo, uint64_t offset,
            uint64_t size, enum ydc_cache_op op)
{
   int saved = errno;
   if (size && ydc_option(Y13_FS) && ydc_begin()) {
      cache14[cache14_count++ % CACHE14_COUNT] =
         (struct cache14){dev, bo, offset, size, ++serial, op};
      pthread_mutex_unlock(&trace_lock);
   }
   errno = saved;
}

static void submit14(const void *queue, uint64_t gpu, uint64_t bytes, uint64_t job);

void
ydc_mapping(const void *dev, const void *bo, uint64_t va, size_t size, const void *cpu)
{
   ydc_mapping15(dev, bo, va, size, cpu, Y15_UNKNOWN, NULL);
}

void
ydc_mapping15(const void *dev, const void *bo, uint64_t va, size_t size, const void *cpu,
              enum ydc15_cache policy, ydc_clean_fn clean)
{
   if (!ydc_option(YDC_INPUTS | Y13_FS) || !ydc_begin())
      return;
   if (cpu && size && map_count < YDC_MAPS) {
      adds++;
      maps[map_count++] = (struct ydc_map){dev, bo, cpu, va, size, ++generation, serial, policy, clean};
      history[event_count++ % YDC_EVENTS] = ydc_record("map_add", bo, va, size, generation, 0);
   } else if (cpu) {
      missed++;
   } else {
      for (unsigned i = 0; i < map_count; ++i) {
         if (maps[i].bo == bo && maps[i].dev == dev) {
            history[event_count++ % YDC_EVENTS] =
               ydc_record("map_drop", bo, maps[i].va, maps[i].size, maps[i].generation, 0);
            drops++;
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

#define REF13_LIMIT 16384
struct ref13 {
   const void *cmd;
   uint64_t table, va, bytes;
   uint32_t kind, pass, info[8];
};
static struct ref13 refs13[REF13_LIMIT];
static uint64_t refs13_count;

// Only CPU-authored first-layer FBDs. A command may be resubmitted long
// after packing. Use an absolute ticket, never an old slot with the same VA.
#define PACK19_COUNT 512
#define PACK19_BYTES 1024
static struct packed19 {
   const void *cmd;
   uint64_t va, size, seq, ticket;
   uint8_t bytes[PACK19_BYTES];
} packed19[PACK19_COUNT];
static uint64_t ticket19, ref_ticket19[REF13_LIMIT];

// Keep shader metadata together with its table even if other command
// buffers record concurrently. Only copy scalar values, never shader bytes.
void
ydc_draw17(const void *cmd, uint64_t table, uint32_t pass, uint64_t code,
           uint64_t bytes, uint32_t regs, uint32_t tls)
{
   if (!ydc_option(Y13_FS) || !ydc_begin())
      return;
   refs13[refs13_count++ % REF13_LIMIT] =
      (struct ref13){cmd, table, code, bytes, 20, pass, {regs, tls}};
   pthread_mutex_unlock(&trace_lock);
}

void
ydc_fb17(const void *cmd, uint32_t pass, uint64_t fbd, uint64_t bytes,
         uint32_t width, uint32_t height, uint32_t tile_px, uint32_t tile_bytes,
         uint32_t samples, uint32_t targets, uint32_t layers, uint32_t order)
{
   if (!ydc_option(Y13_FS) || !ydc_begin())
      return;
   if (fbd19) {
      uint64_t *ticket = &ref_ticket19[refs13_count % REF13_LIMIT];
      *ticket = 0;
      for (uint64_t n = 0; n < ticket19 && n < PACK19_COUNT; ++n) {
         struct packed19 *p = &packed19[(ticket19 - n) % PACK19_COUNT];
         if (p->cmd == cmd && p->va == fbd && p->size == bytes) {
            *ticket = p->ticket;
            p->cmd = NULL;
            break;
         }
      }
   }
   refs13[refs13_count++ % REF13_LIMIT] =
      (struct ref13){cmd, 0, fbd, bytes, 21, pass,
                     {width, height, tile_px, tile_bytes, samples, targets, layers, order}};
   pthread_mutex_unlock(&trace_lock);
}

uint64_t
ydc_start(void)
{
   if ((lite11() && !(modes & Y13_FS)) || !ydc_begin())
      return 0;
   uint64_t start = (modes & Y13_FS) ? refs13_count : field_count;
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

// Check the entire declared range, even if only a prefix is retained.
// Never dereference a GPU VA or walk beyond the registered CPU mapping.
static void
capture_range(const void *dev, const void *cmd, const char *kind, uint64_t va,
              uint64_t bytes, uint64_t slot, size_t limit, size_t *left)
{
   if (!va || !bytes)
      return;
   const struct ydc_map *m = lookup_map(dev, va);
   if (!m || bytes > m->size - (va - m->va)) {
      map_misses++;
      history[event_count++ % YDC_EVENTS] =
         ydc_record("max_unmapped", cmd, va, bytes, slot, m ? m->generation : 0);
      return;
   }
   size_t n = limit < *left ? limit : *left;
   capture(kind, cmd, va, m->cpu + (va - m->va), bytes, n, slot);
   *left -= bytes < n ? bytes : n;
}

static void
geometry(const void *dev, const void *cmd)
{
   uint64_t end = event_count, start = end;
   while (start && end - start < YDC_EVENTS) {
      const struct ydc_row *r = &history[--start % YDC_EVENTS];
      if (r->object == (uintptr_t)cmd && !strcmp(r->kind, "begin"))
         break;
   }
   const struct ydc_row *first = &history[start % YDC_EVENTS];
   if (start == end || first->object != (uintptr_t)cmd || strcmp(first->kind, "begin"))
      return;
   size_t left = MAX_SAMPLE;
   // Scan backwards. Defer event writes so we cannot overwrite our input.
   struct ydc_row ranges[128];
   unsigned count = 0;
   for (uint64_t i = end; i > start;) {
      const struct ydc_row *r = &history[--i % YDC_EVENTS];
      if (r->object != (uintptr_t)cmd ||
          (strcmp(r->kind, "vb") && strcmp(r->kind, "idx_range") && strcmp(r->kind, "indirect")))
         continue;
      if (count == 128) {
         omitted++;
         continue;
      }
      ranges[count++] = *r;
   }
   for (unsigned i = 0; i < count; i++) {
      struct ydc_row *r = &ranges[i];
      capture_range(dev, cmd, !strcmp(r->kind, "vb") ? "vertex_bytes" :
                    !strcmp(r->kind, "indirect") ? "indirect_bytes" : "index_bytes",
                    r->base, r->size, r->seq, 65536, &left);
   }
}

// Re-read the current descriptor bytes, including updates after recording.
// Do not chase arbitrary GPU pointers, sparse allocations or external imports.
void
ydc_inputs(const void *dev, const void *cmd, uint64_t start)
{
   if (!ydc_option(YDC_INPUTS) || !ydc_begin())
      return;
   if (arena && field_count > start)
      geometry(dev, cmd);
   size_t left = 4 * MAX_SAMPLE;
   unsigned initial = arena ? 32768 : 2048;
   unsigned budget = initial, sets = 0;
   uint64_t scanned = 0;
   for (; scanned < YDC_FIELDS && scanned < field_count && field_count - scanned > start; scanned++) {
      const struct ydc_field *f = &fields[(field_count - 1 - scanned) % YDC_FIELDS];
      if (f->owner != (uintptr_t)cmd || f->tag != 16 || !f->length || !f->address)
         continue;
      if (!budget || sets == (arena ? 2048 : 128))
         break;
      sets++;
      uint64_t size = 0;
      const uint8_t *p = sample(dev, cmd, "set_bytes", f->address, f->length, f->slot, &size);
      if (arena && p && size > 512)
         capture_range(dev, cmd, "full_set", f->address, size, f->slot, MAX_SAMPLE, &left);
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
         if (!addr || !len)
            continue;
         const uint8_t *data = sample(dev, cmd, tag == 9 ? "buffer" : "texture",
                                      addr, len, f->address + off, &unused_size);
         if (!arena || !data)
            continue;
         if (tag == 9 && len > 512)
            capture_range(dev, cmd, "full_buffer", addr, len, f->address + off, MAX_SAMPLE, &left);
         // Mali v12 generic plane, first surface only. Do not interpret
         // AFBC, sparse or null planes as generic image memory.
         if (tag == 2 && data[0] == 0x1a) {
            uint32_t lo;
            uint64_t packed;
            memcpy(&lo, data + 4, 4);
            memcpy(&packed, data + 8, 8);
            capture_range(dev, cmd, "image_bytes", packed & UINT64_C(0xffffffffffff),
                          ((packed >> 48) << 32) | lo, addr, 16384, &left);
         }
      }
   }
   history[event_count++ % YDC_EVENTS] =
      ydc_record("input_scan", cmd, 0, sets, initial - budget,
                 !budget || field_count - scanned > start);
   pthread_mutex_unlock(&trace_lock);
}


void
ydc_snapshot(const char *kind, const void *owner, uint64_t gpu,
             const void *data, size_t size, uint64_t aux)
{
   if (lite11() && fbd19 && !strcmp(kind, "framebuffer")) {
      if (!data || !gpu || !size || size > PACK19_BYTES || !ydc_begin())
         return;
      uint64_t t = ++ticket19;
      struct packed19 *p = &packed19[t % PACK19_COUNT];
      p->cmd = owner;
      p->va = gpu;
      p->size = size;
      p->seq = ++serial;
      p->ticket = t;
      memcpy(p->bytes, data, size);
      pthread_mutex_unlock(&trace_lock);
      return;
   }
   if (lite11() && strcmp(kind, "vt_ctx") && strcmp(kind, "fs_ctx") &&
       strcmp(kind, "vt_heap") && strcmp(kind, "fs_heap") && strcmp(kind, "heap_init"))
      return;
   if (!data || !size || !ydc_begin())
      return;
   // Long-lived texture tables must survive many frames of per-draw captures.
   unsigned bank = !strcmp(kind, "surface");
   struct ydc_snapshot *s = &snapshots[bank][snapshot_count[bank]++ % YDC_SNAPSHOTS];
   size_t n = size > sizeof(s->raw) ? sizeof(s->raw) : size;
   s->row = ydc_record(kind, owner, gpu, n, size, aux);
   memcpy(s->raw, data, n);
   if (flight)
      packet9(s->row, s->raw, n);
   if (arena && size > n)
      capture("full_snapshot", owner, gpu, data, size, MAX_SAMPLE, s->row.seq);
   pthread_mutex_unlock(&trace_lock);
}

void
ydc_binary(const void *variant, uint64_t gpu, const void *data, unsigned size, unsigned stage)
{
   if (!data || !size || lite11() || !ydc_begin())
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

// Keep queue, fragment and allocator diagnostics without serializing every
// draw, shader or descriptor update on trace_lock.
static bool
lite_event(const char *kind)
{
   static const char *const keep[] = {
      "emit", "dependency", "submit", "sync_wait", "wait", "wait_skip",
      "progress", "completion", "done", "cs_error", "watchdog", "ring",
      "fragment_stage", "markers", "scoreboard", "cs_regs", "all_queues",
      "recoverable", "fs_drain16", "fs_flush14", "fs_fbd_plan", "fs_oom_plan", "frag_plan", "finish_plan",
   };
   if (!strncmp(kind, "heap_", 5) || !strncmp(kind, "geom_", 5) ||
       !strncmp(kind, "wls_", 4))
      return true;
   for (unsigned i = 0; i < sizeof(keep)/sizeof(keep[0]); ++i)
      if (kind[0] == keep[i][0] && !strcmp(kind, keep[i]))
         return true;
   return false;
}

void
ydc_event(const char *kind, const void *obj, uint64_t base,
          uint64_t size, uint64_t x, uint64_t y)
{
   if (lite11() && (modes & Y13_FS) && !strcmp(kind, "fs")) {
      if (base && ydc_begin()) {
         refs13[refs13_count++ % REF13_LIMIT] = (struct ref13){.cmd = obj, .table = base};
         pthread_mutex_unlock(&trace_lock);
      }
      return;
   }
   if ((lite && !lite_event(kind)) || !ydc_begin())
      return;
   struct ydc_row r = ydc_record(kind, obj, base, size, x, y);
   if ((modes & Y13_FS) && x == 1 && !strcmp(kind, "submit"))
      submit14(obj, base, size, y + 1);
   if (!strncmp(kind, "wls_", 4))
      wls_record(&r);
   history[event_count++ % YDC_EVENTS] = r;
   if (modes & (Y8_HEAP | Y18_BASE))
      observe9(r);
   if ((modes & Y18_FS) && x == 1 && !strcmp(kind, "emit"))
      fprintf(v7, "EMIT18 q=%p gpu=%" PRIx64 " job=%" PRIu64 "\n", obj, base, y);
   if (modes & Y7_ANY) {
      if (!strcmp(kind, "wait_skip"))
         skipped_waits++;
      if (!strcmp(kind, "emit") && x < 3) {
         emitted++;
         for (unsigned i = 0; i < Y7_QUEUES; i++) {
            if (queues[i].queue == obj) {
               queues[i].emitted[x] = y;
               queues[i].ordinal = (emitted << 2) | x;
               break;
            }
         }
      }
   }
   for (unsigned i = 0; i < NCOUNTERS; i++)
      if (!strcmp(kind, counters[i])) {
         totals[i]++;
         last_seen[i] = r.seq;
         break;
      }
   if (journal >= 0 && ((!strcmp(kind, "emit") && (arena || x == 1)) ||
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
   if (!strcmp(kind, "BO"))
      record_bo(dev, bind ? "alloc" : "free", obj, base, size, type);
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
   // Freeze before I/O. dev9 serializes the bounded trigger dump here.
   frozen = true;
   if (flight) {
      if (!triggered9)
         trigger9(access(signal9, F_OK) == 0 ? "kernel_signal" : "fatal_only");
      pages9();
      finish9("fatal_end");
   }
   dump7(reason, dev, status, sideband);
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
   fprintf(out, "TRACE fields=%llu binaries=%llu retained_fields=%u retained_binaries=%u modes=%u checkpoints=%llu journal=%d",
           (unsigned long long)field_count, (unsigned long long)binary_count,
           YDC_FIELDS, YDC_BINARIES, modes, (unsigned long long)checkpoint, journal >= 0);
   for (unsigned i = 0; i < NCOUNTERS; i++)
      fprintf(out, " total_%s=%llu last_%s=%llu", counters[i],
              (unsigned long long)totals[i], counters[i], (unsigned long long)last_seen[i]);
   /* Keep v2 readers compatible by extending the existing TRACE record. */
   fprintf(out, " wls_requests=%" PRIu64 " wls_allocations=%" PRIu64
           " wls_failed=%" PRIu64 " wls_private=%" PRIu64
           " wls_reuse=%" PRIu64 " wls_waits=%" PRIu64
           " wls_requested_B=%" PRIu64 " wls_allocated_B=%" PRIu64
           " wls_avoided_B=%" PRIu64 " wls_max_B=%" PRIu64
           " wls_trim_bos=%" PRIu64 " wls_trim_B=%" PRIu64,
           wls.requests, wls.allocations, wls.failures, wls.private_count,
           wls.hits, wls.waits, wls.requested, wls.allocated, wls.avoided,
           wls.largest, wls.dropped, wls.trimmed);
   fprintf(out, " max_capacity=%llu records=%llu clipped=%llu omitted=%llu unmapped=%llu map_add=%llu map_drop=%llu\n",
           (unsigned long long)capacity, (unsigned long long)captured,
           (unsigned long long)clipped, (unsigned long long)omitted,
           (unsigned long long)map_misses, (unsigned long long)adds, (unsigned long long)drops);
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

// Only snapshot descriptor metadata during submit, never on a fault. A GPU
// address is not a CPU pointer. Registered mappings are pinned by trace_lock.
#define FS13_ROOTS 256
#define FS13_ITEMS 1024
#define FS15_WORDS 256
#define FS20_WORDS 384
#define FS_LIMIT ((modes & Y20_TILER) ? FS20_WORDS : FS15_WORDS)
struct item13 {
   uint64_t kind, va, size, source;
   uint8_t bytes[32];
};
struct frame13 {
   uint64_t seq, gpu, queue, cmd, count, used, clipped;
   const void *dev;
   bool submitted;
   uint64_t words[FS20_WORDS];
   struct item13 *items;
   struct item13 base[FS13_ITEMS];
};
static struct frame13 frames13[FS13_ROOTS];
static uint64_t frame_count13;

// Most streams only use a few dozen records. Under trace_lock, lend large
// captures one of 16 extra slots until their frame is reused. No allocation
// on submit or fault. 4096 descriptors x 3 + tables, sets, moves and job.
#define FS16_ITEMS 13312
static struct {
   struct frame13 *owner;
   struct item13 items[FS16_ITEMS];
} expanded16[16];

static bool
reserve16(struct frame13 *f, unsigned needed)
{
   if (needed <= FS13_ITEMS)
      return true;
   if (needed > FS16_ITEMS)
      return false;
   if (f->items != f->base)
      return true;
   for (unsigned i = 0; i < 16; ++i) {
      if (!expanded16[i].owner) {
         expanded16[i].owner = f;
         f->items = expanded16[i].items;
         memcpy(f->items, f->base, f->used * sizeof(*f->items));
         return true;
      }
   }
   return false;
}

static const uint8_t *
read13(const void *dev, uint64_t va, uint64_t size)
{
   if (!va || !size)
      return NULL;
   const struct ydc_map *m = lookup_map(dev, va);
   if (!m || m->cpu == MAP_FAILED || size > m->size - (va - m->va))
      return NULL;
   return m->cpu + (va - m->va);
}

static bool
item13(struct frame13 *f, uint64_t kind, uint64_t va, uint64_t size,
       uint64_t source, const void *bytes, unsigned n)
{
   // Always reserve one record for the job number, even on a clipped capture.
   if (!reserve16(f, f->used + (f->submitted ? 1u : 2u))) {
      f->clipped = 1;
      return false;
   }
   struct item13 *r = &f->items[f->used++];
   *r = (struct item13){kind, va, size, source, {0}};
   if (bytes)
      memcpy(r->bytes, bytes, n);
   return true;
}

// Called before the queue is submitted. Registration, unmap and capture
// share trace_lock. The callback must not re-enter the trace machinery.
enum clean15_result { CLEAN15_NONE, CLEAN15_OK, CLEAN15_FAIL, CLEAN15_REPEAT, CLEAN15_LIMIT };
struct range15 { uint64_t generation, offset, length; };
struct budget15 {
   unsigned count;
   uint64_t bytes;
   struct range15 ranges[128];
};

static enum clean15_result
clean15(struct budget15 *budget, const struct ydc_map *m, uint64_t off, uint64_t size)
{
   if (!(modes & Y15_CPU) || !m->clean ||
       (m->policy != Y15_CACHED && m->policy != Y15_DMA))
      return CLEAN15_NONE;
   // DMA_BUF_IOCTL_SYNC covers the whole mapping, once per submission.
   for (unsigned i = 0; i < budget->count; ++i) {
      const struct range15 *r = &budget->ranges[i];
      if (r->generation == m->generation &&
          (m->policy == Y15_DMA || (off >= r->offset && off - r->offset < r->length &&
                                   size <= r->length - (off - r->offset))))
         return CLEAN15_REPEAT;
   }
   uint64_t cost = m->policy == Y15_DMA ? m->size : size;
   if (budget->count == 128 || cost > (UINT64_C(256) << 20) - budget->bytes)
      return CLEAN15_LIMIT;
   budget->ranges[budget->count++] = (struct range15){m->generation, off, size};
   budget->bytes += cost;
   int saved = errno;
   bool ok = m->clean(m->bo, off, size);
   errno = saved;
   return ok ? CLEAN15_OK : CLEAN15_FAIL;
}

// Retain only fingerprints of CPU-readable buffer bytes. Values are
// comparable within a capture, not evidence of what the GPU observed.
#define SAMPLE14_BYTES 512
static void
buffer14(struct frame13 *f, const void *dev, const struct item13 *r, unsigned kind,
         struct budget15 *budget)
{
   uint64_t n = r->size < SAMPLE14_BYTES ? r->size : SAMPLE14_BYTES;
   uint64_t info[4] = {0};
   const struct ydc_map *m = lookup_map(dev, r->va);
   if (n && r->va && m && m->cpu != MAP_FAILED &&
       r->size <= m->size - (r->va - m->va)) {
      uint64_t offset = r->va - m->va;
      const volatile uint8_t *p = m->cpu + offset;
      info[0] = UINT64_C(14695981039346656037);
      for (uint64_t i = 0; i < n; ++i)
         info[0] = (info[0] ^ p[i]) * UINT64_C(1099511628211);
      info[1] = m->generation;
      for (uint64_t i = 0; i < CACHE14_COUNT && i < cache14_count; ++i) {
         const struct cache14 *c = &cache14[(cache14_count - i - 1) % CACHE14_COUNT];
         if (c->seq <= m->born)
            break;
         if (c->dev == dev && c->bo == m->bo && offset >= c->offset &&
             offset - c->offset < c->size && n <= c->size - (offset - c->offset)) {
            info[2] = c->seq;
            info[3] = c->op;
            break;
         }
      }
      info[3] |= (uint64_t)m->policy << 8;
      if (budget)
         info[3] |= (uint64_t)clean15(budget, m, offset, r->size) << 16;
   }
   item13(f, kind, r->va, n, r->source, info, sizeof(info));
}

static void
plane14(struct frame13 *f, const void *dev, uint64_t target, uint64_t source)
{
   const uint8_t *p = read13(dev, target, 32);
   if (!p) {
      item13(f, 17, 0, 0, source, NULL, 0);
      return;
   }
   // v12 genxml: single-plane Generic, ASTC 2D/3D, AFBC and AFRC
   // use the same split length and pointer fields. Never read texel data.
   uint8_t plane[32];
   memcpy(plane, p, sizeof(plane));
   unsigned type = plane[0] >> 4;
   if ((plane[0] & 15) != 10 ||
       (type != 1 && type != 4 && type != 5 && type != 6 && type != 10)) {
      item13(f, 18, 0, 0, source, plane, 32);
      return;
   }
   uint64_t packed;
   uint32_t low;
   memcpy(&packed, plane + 8, 8);
   memcpy(&low, plane + 4, 4);
   item13(f, 14, packed & UINT64_C(0xffffffffffff),
          ((packed >> 48) << 32) | low, source, plane, 32);
}

// v12 framebuffer, pre-frame slot 1 (Z/S). Read only registered CPU
// mappings under trace_lock. Save the DCD, SPD, first resource and up to
// four descriptors, never code, pixel data or a GPU-generated list.
static void
preload20(struct frame13 *f, unsigned stage, const uint8_t *fb, uint64_t pass)
{
   uint32_t dims;
   uint64_t base;
   memcpy(&dims, fb + 32, 4);
   memcpy(&base, fb + 24, 8);
   if (dims != (973u | (549u << 16)) || !(fb[0] & 0x38) ||
       !base || (base & 63) || base > UINT64_MAX - 256)
      return;
   uint64_t dcd[16];
   const uint8_t *src = read13(f->dev, base + 128, sizeof(dcd));
   unsigned k = stage == 23 ? 30 : 40;
   if (!src) {
      item13(f, k + 9, base + 128, 128, pass, NULL, 0);
      return;
   }
   memcpy(dcd, src, sizeof(dcd));
   for (unsigned i = 0; i < 4; ++i)
      if (!item13(f, k + i, base + 128 + i * 32, 32, pass, dcd + 4*i, 32))
         return;
   const uint8_t *spd = read13(f->dev, dcd[13], 32);
   if (spd)
      item13(f, k + 4, dcd[13], 32, pass, spd, 32);
   uint64_t table = dcd[12] & ~UINT64_C(63);
   if ((dcd[12] & 63) != 4)
      return;
   const uint8_t *entry = read13(f->dev, table, 16);
   if (!entry)
      return;
   uint64_t res[2];
   memcpy(res, entry, 16);
   item13(f, k + 5, table, 16, pass, res, 16);
   if (!(res[0] & (UINT64_C(1) << 56)) || !res[1] || res[1] > 128 || (res[1] & 31))
      return;
   uint64_t addr = res[0] & UINT64_C(0x00ffffffffffffff);
   const uint8_t *set = read13(f->dev, addr, res[1]);
   for (unsigned i = 0; set && i < res[1]; i += 32) {
      const uint8_t *desc = set + i;
      item13(f, k + 6, addr+i, 32, pass, desc, 32);
      if ((desc[0] & 15) == 2) {
         uint64_t target;
         memcpy(&target, desc + 16, 8);
         const uint8_t *plane = read13(f->dev, target, 32);
         if (plane)
            item13(f, k + 7, target, 32, pass, plane, 32);
      }
   }
}

// 22/23/24 = pack, root capture, pre-emit. 25/26/27 = 32-byte
// chunks keyed by stage, pass and byte address. Never follow GPU pointers.
static void
sample19(struct frame13 *f, unsigned stage, uint64_t va, uint64_t size,
         uint64_t pass, uint64_t ticket)
{
   if (!size || size > PACK19_BYTES || !va || va > UINT64_MAX - size) {
      f->clipped = 1;
      return;
   }
   const uint8_t *src = NULL;
   uint64_t meta[4] = {serial, 0, 0, 0};
   if (stage == 22) {
      const struct packed19 *p = &packed19[ticket % PACK19_COUNT];
      if (ticket && p->ticket == ticket && p->va == va && p->size == size) {
         meta[0] = p->seq;
         src = p->bytes;
      }
   } else {
      const struct ydc_map *m = lookup_map(f->dev, va);
      if (m && (src = read13(f->dev, va, size))) {
         meta[1] = m->generation;
         meta[2] = (uintptr_t)m->bo;
      }
   }
   meta[3] = !!src;
   if (!item13(f, stage, va, size, pass, meta, sizeof(meta)) || !src)
      return;
   if ((modes & Y20_TILER) && stage != 22 && size >= 128)
      preload20(f, stage, src, pass);
   for (unsigned off = 0; off < size; off += 32) {
      unsigned n = size - off < 32 ? size - off : 32;
      if (!item13(f, stage + 3, va + off, n, pass, src + off, n))
         break;
   }
}

// The KBase submit event follows pan_kmod_flush_bo_map_syncs(). Never
// resample a later job with the same root address on a second submit.
static void
submit14(const void *queue, uint64_t gpu, uint64_t bytes, uint64_t job)
{
   if ((bytes < 195 * 8 && !(modes & Y18_BASE)) || bytes > FS_LIMIT * 8)
      return;
   for (uint64_t n = 0; n < frame_count13 && n < FS13_ROOTS; ++n) {
      struct frame13 *f = &frames13[(frame_count13 - 1 - n) % FS13_ROOTS];
      if (f->queue != (uintptr_t)queue || f->gpu != gpu || f->count * 8 != bytes)
         continue;
      if (f->submitted)
         return;
      f->submitted = true;
      unsigned used = f->used;
      item13(f, 19, gpu, bytes, job, NULL, 0);
      if (fbd19) {
         for (unsigned k = 0; k < Y7_QUEUES; ++k) {
            const struct queue7 *q = &queues[k];
            if (q->queue == queue && q->page) {
               uint64_t progress[] = {serial, q->page[0], q->page[8], q->page[16]};
               item13(f, 28, gpu, bytes, job, progress, sizeof(progress));
               break;
            }
         }
         for (unsigned i = 0; i < used; ++i) {
            const struct item13 *r = &f->items[i];
            if (r->kind == 21)
               sample19(f, 24, r->va, r->size, r->source, 0);
         }
      }
      for (unsigned i = 0; i < used; ++i) {
         if (f->items[i].kind != 9)
            continue;
         if (!reserve16(f, f->used + 1)) {
            f->clipped = 1;
            break;
         }
         buffer14(f, f->dev, &f->items[i], 16, NULL);
      }
      return;
   }
}


static void
capture13(const void *dev, const void *cmd, uint64_t start,
          const struct ydc_root_record *root)
{
   if (!dev || !cmd || root->subqueue != 1 ||
       (root->count < 195 && !(modes & Y18_BASE)) || root->count > FS_LIMIT ||
       (!(modes & (Y15_WAIT | Y18_BASE)) && root->count != 195 && root->count != 198 &&
        !((modes & Y14_SYNC) && (root->count == 197 || root->count == 200))))
      return;
   struct frame13 *f = &frames13[frame_count13++ % FS13_ROOTS];
   if (f->items && f->items != f->base) {
      for (unsigned i = 0; i < 16; ++i)
         if (expanded16[i].owner == f)
            expanded16[i].owner = NULL;
   }
   f->items = f->base;
   struct budget15 cpu = {0};
   f->dev = dev;
   f->submitted = false;
   f->seq = root->serial;
   f->gpu = root->gpu;
   f->queue = root->queue;
   f->cmd = (uintptr_t)cmd;
   f->count = root->count;
   f->used = f->clipped = 0;
   memcpy(f->words, root->words, 8 * f->count);

   // v12 MOVE48. Keep the original tagged value in words. Only the FBD
   // pointer register has six known low tag bits. Do not follow immediates.
   for (unsigned i = 0; i < root->count; i++) {
      uint64_t w = root->words[i], va = w & UINT64_C(0xffffffffffff);
      if ((w >> 56) != 1 || va < 4096)
         continue;
      if (((w >> 48) & 255) == 40)
         va &= ~UINT64_C(63);
      const struct ydc_map *m = lookup_map(dev, va);
      item13(f, 1, va, 1, i, m ? &m->generation : NULL, 8);
   }

   // Deduplicate resource tables and descriptor sets, newest draw first.
   // The v12 resource table is 64-byte aligned. The low bits carry
   // the entry count. Resource addresses are 56-bit and sizes are bytes.
   uint64_t seen[256];
   unsigned tables = 0, sets = 0, budget = 4096;
   if (start > refs13_count || refs13_count - start > REF13_LIMIT) {
      start = refs13_count > REF13_LIMIT ? refs13_count - REF13_LIMIT : 0;
      f->clipped = 1;
   }
   // Bound new metadata to the spare space in a dev16 expanded frame.
   // Preserve framebuffer plans first. Group draws by pass and shader VA.
   unsigned first = f->used;
   for (uint64_t i = refs13_count; i > start; ) {
      const struct ref13 *r = &refs13[--i % REF13_LIMIT];
      if (r->cmd != cmd || r->kind != 21)
         continue;
      if (f->used - first >= 32) {
         f->clipped = 1;
         break;
      }
      item13(f, 21, r->va, r->bytes, r->pass, r->info, sizeof(r->info));
   }
   if (fbd19) {
      unsigned count = 0;
      for (uint64_t i = refs13_count; i > start && count < 32; ) {
         unsigned index = --i % REF13_LIMIT;
         const struct ref13 *r = &refs13[index];
         if (r->cmd != cmd || r->kind != 21)
            continue;
         sample19(f, 22, r->va, r->bytes, r->pass, ref_ticket19[index]);
         sample19(f, 23, r->va, r->bytes, r->pass, 0);
         count++;
      }
   }
   unsigned shaders = f->used;
   for (uint64_t i = refs13_count; i > start; ) {
      const struct ref13 *r = &refs13[--i % REF13_LIMIT];
      if (r->cmd != cmd || r->kind != 20)
         continue;
      unsigned j = shaders;
      while (j < f->used && (f->items[j].va != r->va || f->items[j].source != r->pass))
         ++j;
      if (j == f->used) {
         if (j - shaders >= 192) {
            f->clipped = 1;
            continue;
         }
         if (!item13(f, 20, r->va, r->bytes, r->pass, r->info, sizeof(r->info)))
            break;
      }
      uint32_t draws;
      memcpy(&draws, f->items[j].bytes + 8, sizeof(draws));
      draws++;
      memcpy(f->items[j].bytes + 8, &draws, sizeof(draws));
   }
   for (uint64_t i = refs13_count; i > start; ) {
      const struct ref13 *r = &refs13[--i % REF13_LIMIT];
      if (r->cmd != cmd || !r->table)
         continue;
      unsigned j = 0;
      while (j < tables && seen[j] != r->table)
         j++;
      if (j < tables)
         continue;
      if (tables == 256) {
         f->clipped = 1;
         break;
      }
      seen[tables++] = r->table;
      uint64_t va = r->table & ~UINT64_C(63), n = r->table & 63;
      const uint8_t *table = read13(dev, va, 16 * n);
      if (!item13(f, table ? 3 : 4, va, n * 16, r->table, NULL, 0))
         return;
      for (unsigned t = 0; table && t < n; t++) {
         uint64_t res[2];
         memcpy(res, table + t * 16, sizeof(res));
         if (!(res[0] & (UINT64_C(1) << 56)) || !res[1])
            continue;
         uint64_t addr = res[0] & UINT64_C(0x00ffffffffffffff);
         bool duplicate = false;
         for (unsigned k = 0; k < f->used; k++) {
            const struct item13 *a = &f->items[k];
            if (a->kind == 5 && a->va == addr && a->size == res[1]) {
               duplicate = true;
               break;
            }
         }
         if (duplicate)
            continue;
         if (++sets > 256) {
            f->clipped = 1;
            return;
         }
         const uint8_t *set = read13(dev, addr, res[1]);
         if (!item13(f, set ? 5 : 6, addr, res[1], va + 16*t, res, 16))
            return;
         for (uint64_t off = 0; set && off + 32 <= res[1]; off += 32) {
            if (!budget) {
               f->clipped = 1;
               return;
            }
            budget--;
            const uint8_t *p = set + off;
            unsigned tag = p[0] & 15;
            if (tag != 2 && tag != 9)
               continue;
            uint64_t target;
            uint32_t len = 32;
            memcpy(&target, p + (tag == 2 ? 16 : 8), 8);
            if (tag == 9)
               memcpy(&len, p + 4, 4);
            if (!item13(f, tag, target, len, addr + off, p, 32))
               return;
            if (tag == 2)
               plane14(f, dev, target, addr + off);
            else
               buffer14(f, dev, &f->items[f->used - 1], 15, &cpu);
         }
      }
   }
}



void
ydc_root(const void *queue, unsigned subqueue, uint64_t gpu, const uint64_t *cpu,
         unsigned count, unsigned capacity)
{
   ydc_root13(queue, subqueue, gpu, cpu, count, capacity, NULL, NULL, 0);
}

void
ydc_root13(const void *queue, unsigned subqueue, uint64_t gpu, const uint64_t *cpu,
           unsigned count, unsigned capacity, const void *dev, const void *cmd, uint64_t start)
{
   if (!cpu || (uintptr_t)cpu == UINTPTR_MAX || !count || count > capacity || !ydc_begin())
      return;
   struct ydc_root_record *r = &roots[root_count++ % YDC_ROOTS];
   r->queue = (uintptr_t)queue;
   r->gpu = gpu;
   r->subqueue = subqueue;
   r->serial = ++serial;
   r->count = count;
   if (flight && !lite)
      packet9(ydc_record("root", queue, gpu, 8ull * count, subqueue, r->serial),
              cpu, 8ull * (count > YDC_OPS ? YDC_OPS : count));
   if (arena && count > YDC_OPS)
      capture("full_root", queue, gpu, cpu, 8ull * count, MAX_SAMPLE, r->serial);
   for (unsigned i = 0; i < count && i < YDC_OPS; i++)
      r->words[i] = cpu[i];
   if (modes & Y13_FS)
      capture13(dev, cmd, start, r);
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
   for (uint64_t n = 0; n < frame_count13 && n < FS13_ROOTS; ++n) {
      const struct frame13 *f = &frames13[(frame_count13 - 1 - n) % FS13_ROOTS];
      raw_block(out, "fs13_root", f->seq, f->gpu, f->queue, f->cmd, f->count,
                f->words, 8 * f->count);
      raw_block(out, "fs13_items", f->seq, f->gpu, f->queue, f->used, f->clipped,
                f->items, f->used * sizeof(f->items[0]));
   }
   // Newest first for crash-time I/O. seq joins records to the text log.
   for (uint64_t n = 0; n < root_count && n < YDC_ROOTS; ++n) {
      const struct ydc_root_record *r = &roots[(root_count - 1 - n) % YDC_ROOTS];
      unsigned count = r->count < YDC_OPS ? r->count : YDC_OPS;
      raw_block(out, "root", r->serial, r->gpu, r->queue, r->subqueue, r->count,
                r->words, 8ull * count);
   }
   for (uint64_t n = 0; n < captured && n < MAX_RECORDS; n++) {
      const struct extra *e = &extras[(captured - 1 - n) % MAX_RECORDS];
      if (head - e->offset > capacity)
         break;
      const struct ydc_row *r = &e->row;
      raw_block(out, r->kind, r->seq, r->base, r->object, r->x, r->y,
                arena + e->offset % capacity, r->size);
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
