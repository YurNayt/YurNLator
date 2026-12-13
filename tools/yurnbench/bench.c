/*
 * YurnBench: the fixed x86 benchmark the bundle finder runs in a container (YurNLator, GPL-3.0).
 *
 * Three phases, always the same scene and the same amount of work:
 *   cpu  - 2 s single thread, then 4 s on every core: integer + float mixing over a small array.
 *   gpu  - procedural illuminated ring and 120k blended particles, timed on the GPU.
 *   mix  - 60k particles simulated on the CPU every frame, uploaded and drawn, plus a lighter shader.
 * Each GPU phase starts with 1.5 s of warm-up (shader compilation, DXVK pipelines) that is not counted.
 *
 * Next to the exe it writes status.json (a heartbeat every 0.5 s: the app's watchdog treats a
 * heartbeat that stops as a crash or a hang) and result.json at the end, then exits.
 * Arguments: --dx12 (the Direct3D 12 path, bench12.c), --long (measured phases 2.5 times longer),
 * --heat N (unmeasured CPU+GPU load first).
 * Build: tools/yurnbench/build.sh
 */
#define COBJMACROS
#define WIN32_LEAN_AND_MEAN
#include <windows.h>
#include <d3d11.h>
#include <dxgi.h>
#include <d3dcompiler.h>
#include <math.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#define W 1280
#define H 720
#define GPU_PARTICLES 120000
#define MIX_PARTICLES 60000
#define MAX_FRAMES 30000

static char dir[MAX_PATH];
static LARGE_INTEGER freq, t0;
static const char *phase = "start";
static int phaseFrames = 0;
static char errorText[512] = "";
static int api12 = 0;          /* --dx12: the Direct3D 12 path (bench12.c) */
static double lenScale = 1.6;  /* measured phases 1.6x the base lengths; --long: 4x */
static int heating = 0;        /* --heat: the unmeasured warm-up load runs as phase "heat" */

static int fail(const char *operation, HRESULT hr) {
    if (!errorText[0]) {
        snprintf(errorText, sizeof errorText, "%s 0x%08lx (%s, frame %d)",
                 operation, (unsigned long)hr, phase, phaseFrames);
        fprintf(stderr, "YurnBench: %s\n", errorText);
    }
    return 0;
}

static double now(void) {
    LARGE_INTEGER t;
    QueryPerformanceCounter(&t);
    return (double)(t.QuadPart - t0.QuadPart) / (double)freq.QuadPart;
}

static void path(char *out, const char *name) { snprintf(out, MAX_PATH, "%s\\%s", dir, name); }

static double lastBeat = -1;
static void heartbeat(int force) {
    double t = now();
    if (!force && t - lastBeat < 0.5) return;
    lastBeat = t;
    char p[MAX_PATH], tmp[MAX_PATH];
    path(p, "status.json");
    path(tmp, "status.tmp");
    FILE *f = fopen(tmp, "w");
    if (!f) return;
    fprintf(f, "{\"phase\":\"%s\",\"t\":%.2f,\"frames\":%d}\n", phase, t, phaseFrames);
    fclose(f);
    MoveFileExA(tmp, p, MOVEFILE_REPLACE_EXISTING);
}

static int pump(void) {
    MSG m;
    while (PeekMessageA(&m, NULL, 0, 0, PM_REMOVE)) {
        if (m.message == WM_QUIT) return fail("Benchmark window closed", E_ABORT);
        TranslateMessage(&m);
        DispatchMessageA(&m);
    }
    heartbeat(0);
    return 1;
}

static LRESULT CALLBACK wndproc(HWND h, UINT msg, WPARAM wp, LPARAM lp) {
    if (msg == WM_DESTROY) { PostQuitMessage(0); return 0; }
    return DefWindowProcA(h, msg, wp, lp);
}

/* ---- frame statistics ---- */

typedef struct { double avg, low1, low01, frameMs; int frames; double seconds; double gpuMs; int gpuSamples; double gpuLow1; int reps; } Stats;

/*
 * GPU time per frame from timestamp queries on the GPU itself: what the frame costs the GPU,
 * whatever caps the presented frame rate (the X server / compositor path often does, around
 * 60-70 FPS here). A ring of RING frames is read back without waiting.
 */
#define RING 6
static ID3D11Device *dev;            /* defined again with the other D3D objects (C tentative definitions) */
static ID3D11DeviceContext *ctx;
static ID3D11Query *qDisjoint[RING], *qBegin[RING], *qEnd[RING];
static int qPending[RING];
static int qFrame = 0;
static double gpuMsSum = 0;
static int gpuMsCount = 0;
static int gpuMeasure = 0;
/* Scenes drawn per presented frame in the GPU phase, tuned in the warm-up so the GPU is busy all
 * the time (the governor then runs it at full clock and the driver, not the governor, decides). */
static int qMeasured[RING];
static float gpuSceneMs[30000];
static int gpuSceneN = 0;

static int initQueries(void) {
    D3D11_QUERY_DESC d = {0};
    HRESULT hr;
    for (int i = 0; i < RING; i++) {
        d.Query = D3D11_QUERY_TIMESTAMP_DISJOINT;
        hr = ID3D11Device_CreateQuery(dev, &d, &qDisjoint[i]);
        if (FAILED(hr)) return fail("CreateQuery(disjoint)", hr);
        d.Query = D3D11_QUERY_TIMESTAMP;
        hr = ID3D11Device_CreateQuery(dev, &d, &qBegin[i]);
        if (FAILED(hr)) return fail("CreateQuery(start)", hr);
        hr = ID3D11Device_CreateQuery(dev, &d, &qEnd[i]);
        if (FAILED(hr)) return fail("CreateQuery(end)", hr);
    }
    return 1;
}

static void collectQueries(int wait);

static int checkDevice11(void) {
    HRESULT hr = ID3D11Device_GetDeviceRemovedReason(dev);
    return FAILED(hr) ? fail("D3D11 device removed", hr) : 1;
}

/* A completion marker covers even frames that had no free timestamp slot. */
static ID3D11Query *completion11;

static void drainQueries(void) {
    if (errorText[0] || !checkDevice11()) return;
    ID3D11DeviceContext_End(ctx, (ID3D11Asynchronous *)completion11);
    ID3D11DeviceContext_Flush(ctx);
    double deadline = now() + 2.0;
    while (now() < deadline) {
        HRESULT hr = ID3D11DeviceContext_GetData(ctx, (ID3D11Asynchronous *)completion11,
                                               NULL, 0, D3D11_ASYNC_GETDATA_DONOTFLUSH);
        if (FAILED(hr)) { fail("GetData(completion)", hr); return; }
        if (hr == S_OK) {
            collectQueries(1);
            if (!checkDevice11()) return;
            for (int i = 0; i < RING; i++)
                if (qPending[i]) { fail("Incomplete DX11 timestamps", E_FAIL); break; }
            return;
        }
        Sleep(5);
    }
    if (checkDevice11()) fail("DX11 GPU completion timeout", HRESULT_FROM_WIN32(WAIT_TIMEOUT));
}

static void collectQueries(int wait) {
    for (int i = 0; i < RING; i++) {
        if (!qPending[i] || !qDisjoint[i] || !qBegin[i] || !qEnd[i]) continue;
        D3D11_QUERY_DATA_TIMESTAMP_DISJOINT dj;
        UINT64 b, e;
        UINT flags = wait ? 0 : D3D11_ASYNC_GETDATA_DONOTFLUSH;
        HRESULT hr;
        hr = ID3D11DeviceContext_GetData(ctx, (ID3D11Asynchronous *)qDisjoint[i], &dj, sizeof dj, flags);
        if (FAILED(hr)) { fail("GetData(disjoint)", hr); return; }
        if (hr != S_OK) continue;
        hr = ID3D11DeviceContext_GetData(ctx, (ID3D11Asynchronous *)qBegin[i], &b, sizeof b, flags);
        if (FAILED(hr)) { fail("GetData(start)", hr); return; }
        if (hr != S_OK) continue;
        hr = ID3D11DeviceContext_GetData(ctx, (ID3D11Asynchronous *)qEnd[i], &e, sizeof e, flags);
        if (FAILED(hr)) { fail("GetData(end)", hr); return; }
        if (hr != S_OK) continue;
        qPending[i] = 0;
        if (dj.Disjoint || dj.Frequency == 0 || e <= b) continue;
        double ms = (double)(e - b) * 1000.0 / (double)dj.Frequency;
        if (ms <= 0 || ms >= 2000) continue;
        if (qMeasured[i]) {
            gpuMsSum += ms; gpuMsCount++;
            if (gpuSceneN < 30000) gpuSceneMs[gpuSceneN++] = (float)ms;
        }
    }
}

static int frameBegin(void) {
    int k = qFrame % RING;
    if (qPending[k]) collectQueries(0);
    if (qPending[k] || !qDisjoint[k] || !qBegin[k] || !qEnd[k]) return -1;
    qMeasured[k] = gpuMeasure;
    ID3D11DeviceContext_Begin(ctx, (ID3D11Asynchronous *)qDisjoint[k]);
    ID3D11DeviceContext_End(ctx, (ID3D11Asynchronous *)qBegin[k]);
    return k;
}

static void frameEnd(int k) {
    qFrame++;
    if (k < 0) return;
    ID3D11DeviceContext_End(ctx, (ID3D11Asynchronous *)qEnd[k]);
    ID3D11DeviceContext_End(ctx, (ID3D11Asynchronous *)qDisjoint[k]);
    qPending[k] = 1;
}
static float frameTimes[MAX_FRAMES];

static int cmpDesc(const void *a, const void *b) {
    float x = *(const float *)a, y = *(const float *)b;
    return x < y ? 1 : x > y ? -1 : 0;
}

static Stats stats(int n, double seconds) {
    Stats s = {0};
    s.frames = n;
    s.seconds = seconds;
    if (n <= 0 || seconds <= 0) return s;
    s.avg = n / seconds;
    qsort(frameTimes, n, sizeof(float), cmpDesc);
    int k1 = n / 100 > 0 ? n / 100 : 1, k01 = n / 1000 > 0 ? n / 1000 : 1;
    double sum = 0;
    for (int i = 0; i < k1; i++) sum += frameTimes[i];
    s.low1 = sum > 0 ? k1 / sum : 0;
    sum = 0;
    for (int i = 0; i < k01; i++) sum += frameTimes[i];
    s.low01 = sum > 0 ? k01 / sum : 0;
    s.frameMs = 1000.0 * seconds / n;
    return s;
}

/* ---- CPU work ---- */

typedef struct { volatile LONG stop; volatile LONG64 ops; unsigned seed; } Worker;

static unsigned long long cpuChunk(unsigned *seed) {
    /* One unit: 4096 steps of xorshift + float mixing over a 16 KB array. */
    static __thread float buf[4096];
    unsigned x = *seed;
    float acc = 0.f;
    for (int i = 0; i < 4096; i++) {
        x ^= x << 13; x ^= x >> 17; x ^= x << 5;
        int j = x & 4095;
        float v = buf[j] * 0.999f + (float)(x & 255) * 0.0039f;
        buf[j] = v;
        acc += v * 1.0001f - acc * 0.5f;
    }
    *seed = x + (unsigned)acc;
    return 1;
}

static DWORD WINAPI cpuThread(LPVOID p) {
    Worker *w = (Worker *)p;
    LONG64 n = 0;
    while (!w->stop) { cpuChunk(&w->seed); n++; if ((n & 63) == 0) w->ops = n; }
    w->ops = n;
    return 0;
}

/* ---- D3D11 ---- */

static ID3D11Device *dev;
static ID3D11DeviceContext *ctx;
static IDXGISwapChain *swap;
static ID3D11RenderTargetView *rtv;
static ID3D11VertexShader *vsFull, *vsPart;
static ID3D11PixelShader *psHeavy, *psPart;
static ID3D11Buffer *cb, *instGpu, *instMix;
static ID3D11InputLayout *layout;
static ID3D11BlendState *blend;
static char adapterName[128] = "";

static const char *HLSL =
    "cbuffer C : register(b0) { float time; float detail; float2 pad; };\n"
    "struct VO { float4 pos : SV_Position; float2 uv : TEXCOORD0; float4 col : COLOR0; };\n"
    "\n"
    "VO vs_full(uint id : SV_VertexID) {\n"
    "    VO o;\n"
    "    float2 uv = float2((id << 1) & 2, id & 2);\n"
    "    o.pos = float4(uv * float2(2, -2) + float2(-1, 1), 0, 1);\n"
    "    o.uv = uv; o.col = 1;\n"
    "    return o;\n"
    "}\n"
    "\n"
    "float hash(float2 p) {\n"
    "    p = frac(p * float2(0.1031, 0.11369));\n"
    "    p += dot(p, p.yx + 19.19);\n"
    "    return frac((p.x + p.y) * p.x);\n"
    "}\n"
    "\n"
    "float2 rotate(float2 p, float angle) {\n"
    "    float s = sin(angle), c = cos(angle);\n"
    "    return float2(c * p.x - s * p.y, s * p.x + c * p.y);\n"
    "}\n"
    "\n"
    "float3 ringSpace(float3 p, float tilt, float turn) {\n"
    "    p.xy = rotate(p.xy, turn);\n"
    "    p.yz = rotate(p.yz, tilt);\n"
    "    return p;\n"
    "}\n"
    "\n"
    "float2 ringSection(float3 p) {\n"
    "    return float2(length(p.xy) - 0.83, p.z);\n"
    "}\n"
    "\n"
    "float3 background(float2 p) {\n"
    "    float r = length(p);\n"
    "    float2 grid = abs(frac(p * 6.0 + 0.5) - 0.5);\n"
    "    float gridLine = 1.0 - smoothstep(0.004, 0.025, min(grid.x, grid.y));\n"
    "    float orbit = 1.0 - smoothstep(0.002, 0.014, abs(r - 0.88));\n"
    "    float outer = 1.0 - smoothstep(0.002, 0.010, abs(r - 1.15));\n"
    "    float ticks = step(0.83, frac(atan2(p.y, p.x) * 13.0));\n"
    "    float3 color = float3(0.003, 0.008, 0.020) + exp(-r * r * 2.8) * float3(0.016, 0.042, 0.068);\n"
    "    color += float3(0.020, 0.075, 0.110) * (orbit * 0.22 + outer * ticks * 0.5 + gridLine * exp(-r) * 0.22);\n"
    "    return color;\n"
    "}\n"
    "\n"
    "float4 ps_heavy(VO i) : SV_Target {\n"
    "    float2 screen = (i.uv * 2.0 - 1.0) * float2(1.777778, -1.0);\n"
    "    float3 color = background(screen);\n"
    "    float tilt = 0.55 + 0.22 * sin(time * 0.65);\n"
    "    float turn = time * 0.36;\n"
    "    float3 eye = ringSpace(float3(0.0, 0.0, -3.4), tilt, turn);\n"
    "    float3 ray = ringSpace(normalize(float3(screen, 2.0)), tilt, turn);\n"
    "    float projection = dot(eye, ray);\n"
    "    float bounds = projection * projection - dot(eye, eye) + 1.4 * 1.4;\n"
    "    // Skip ray marching outside the bounding sphere.\n"
    "    if (bounds > 0.0) {\n"
    "        float range = sqrt(bounds);\n"
    "        float distanceAlong = -projection - range;\n"
    "        float back = -projection + range;\n"
    "        bool shellHit = false;\n"
    "        int steps = detail > 0.5 ? 46 : 32;\n"
    "        [loop] for (int stepIndex = 0; stepIndex < steps; ++stepIndex) {\n"
    "            float3 p = eye + ray * distanceAlong;\n"
    "            float d = length(ringSection(p)) - 0.455;\n"
    "            if (d < 0.004) { shellHit = true; break; }\n"
    "            distanceAlong += max(d, 0.004);\n"
    "            if (distanceAlong > back) break;\n"
    "        }\n"
    "        // Accumulate the fibers from front to back until the opaque surface.\n"
    "        if (shellHit) {\n"
    "            float3 fiberColor = 0.0;\n"
    "            float transmission = 1.0;\n"
    "            float3 keyLight = normalize(float3(-0.55, 0.65, -0.65));\n"
    "            int layers = detail > 0.5 ? 12 : 8;\n"
    "            float stepSize = detail > 0.5 ? 0.021 : 0.031;\n"
    "            [loop] for (int layer = 0; layer < layers; ++layer) {\n"
    "                float3 p = eye + ray * distanceAlong;\n"
    "                float2 section = ringSection(p);\n"
    "                float height = length(section) - 0.30;\n"
    "                float u = atan2(p.y, p.x);\n"
    "                float v = atan2(section.y, section.x);\n"
    "                float phase = u * 3.0 - v * 1.7 + time * 0.7;\n"
    "                float3 metal = lerp(float3(0.045, 0.29, 0.43), float3(0.77, 0.24, 0.035),\n"
    "                                    smoothstep(-0.35, 0.65, sin(phase)));\n"
    "                float3 radial = float3(normalize(p.xy), 0.0);\n"
    "                float3 normal = normalize(radial * section.x + float3(0.0, 0.0, section.y));\n"
    "                float facing = saturate(dot(normal, -ray));\n"
    "                float light = 0.20 + 0.80 * saturate(dot(normal, keyLight));\n"
    "                if (height <= 0.0) {\n"
    "                    float rim = pow(1.0 - facing, 3.0);\n"
    "                    float glint = pow(saturate(dot(reflect(ray, normal), keyLight)), 22.0);\n"
    "                    fiberColor += transmission * (metal * light * 0.54 + rim * float3(0.14, 0.27, 0.33) + glint * 0.32);\n"
    "                    transmission = 0.0;\n"
    "                    break;\n"
    "                }\n"
    "                float2 furUV = float2(u * 38.197186, v * 35.014087) + float2(height * 29.0, height * 13.0);\n"
    "                float2 cell = floor(furUV);\n"
    "                float2 strand = frac(furUV) - (0.32 + hash(cell) * 0.36);\n"
    "                float taper = saturate(1.0 - height / 0.155);\n"
    "                float mask = 1.0 - smoothstep(0.06, 0.10 + taper * 0.38, length(strand));\n"
    "                float opacity = mask * taper * taper * 0.66;\n"
    "                fiberColor += transmission * opacity * metal * (light + 0.6 * (1.0 - facing));\n"
    "                transmission *= 1.0 - opacity;\n"
    "                distanceAlong += stepSize;\n"
    "            }\n"
    "            color = fiberColor + color * transmission;\n"
    "        }\n"
    "    }\n"
    "    return float4(sqrt(saturate(color)), 1.0);\n"
    "}\n"
    "\n"
    "struct PI { float4 p : INST; };\n"
    "VO vs_part(uint id : SV_VertexID, PI inst) {\n"
    "    float2 c[6] = { float2(-1,-1), float2(1,-1), float2(-1,1), float2(-1,1), float2(1,-1), float2(1,1) };\n"
    "    VO o;\n"
    "    float2 p = inst.p.xy * float2(1.777778, 1.0);\n"
    "    float2 center = rotate(p, inst.p.w * 0.55) * float2(0.5625, 1.0);\n"
    "    float2 q = c[id % 6];\n"
    "    o.pos = float4(center + q * inst.p.z * float2(0.5625, 1.0), 0, 1);\n"
    "    o.uv = q * 0.5 + 0.5;\n"
    "    float fade = smoothstep(0.61, 1.18, length(p));\n"
    "    float3 tint = lerp(float3(0.25, 0.72, 0.94), float3(1.0, 0.63, 0.23), inst.p.w);\n"
    "    o.col = float4(tint, fade * (0.022 + 0.055 * pow(inst.p.w, 8.0)));\n"
    "    return o;\n"
    "}\n"
    "float4 ps_part(VO i) : SV_Target {\n"
    "    float d = length(i.uv - 0.5) * 2.0;\n"
    "    clip(1.0 - d);\n"
    "    float falloff = 1.0 - d;\n"
    "    return float4(i.col.rgb, i.col.a * falloff * falloff);\n"
    "}\n";

static ID3DBlob *compile(const char *entry, const char *target) {
    ID3DBlob *code = NULL, *err = NULL;
    HRESULT hr = D3DCompile(HLSL, strlen(HLSL), "yurnbench", NULL, NULL, entry, target, 0, 0, &code, &err);
    if (FAILED(hr)) {
        snprintf(errorText, sizeof errorText, "shader %s: 0x%08lx %s", entry, (unsigned long)hr,
                 err ? (const char *)ID3D10Blob_GetBufferPointer(err) : "");
        for (char *c = errorText; *c; c++) if (*c == '"' || *c == '\\' || *c < 32) *c = ' ';
        return NULL;
    }
    return code;
}

static int initD3D(HWND hwnd) {
    DXGI_SWAP_CHAIN_DESC sd = {0};
    sd.BufferCount = 1;
    sd.BufferDesc.Width = W;
    sd.BufferDesc.Height = H;
    sd.BufferDesc.Format = DXGI_FORMAT_R8G8B8A8_UNORM;
    sd.BufferUsage = DXGI_USAGE_RENDER_TARGET_OUTPUT;
    sd.OutputWindow = hwnd;
    sd.SampleDesc.Count = 1;
    sd.Windowed = TRUE;
    sd.SwapEffect = DXGI_SWAP_EFFECT_DISCARD;
    D3D_FEATURE_LEVEL levels[] = { D3D_FEATURE_LEVEL_11_0, D3D_FEATURE_LEVEL_10_1, D3D_FEATURE_LEVEL_10_0 };
    HRESULT hr = D3D11CreateDeviceAndSwapChain(NULL, D3D_DRIVER_TYPE_HARDWARE, NULL, 0, levels, 3,
                                               D3D11_SDK_VERSION, &sd, &swap, &dev, NULL, &ctx);
    if (FAILED(hr)) { snprintf(errorText, sizeof errorText, "D3D11CreateDeviceAndSwapChain 0x%08lx", (unsigned long)hr); return 0; }

    IDXGIDevice *xd = NULL;
    IDXGIAdapter *ad = NULL;
    if (SUCCEEDED(ID3D11Device_QueryInterface(dev, &IID_IDXGIDevice, (void **)&xd)) && SUCCEEDED(IDXGIDevice_GetAdapter(xd, &ad))) {
        DXGI_ADAPTER_DESC d;
        if (SUCCEEDED(IDXGIAdapter_GetDesc(ad, &d))) {
            int j = 0;
            for (int i = 0; d.Description[i] && j < (int)sizeof adapterName - 1; i++)
                if (d.Description[i] >= 32 && d.Description[i] < 127 && d.Description[i] != '"' && d.Description[i] != '\\')
                    adapterName[j++] = (char)d.Description[i];
            adapterName[j] = 0;
        }
        IDXGIAdapter_Release(ad);
    }
    if (xd) IDXGIDevice_Release(xd);

    ID3D11Texture2D *back = NULL;
    hr = IDXGISwapChain_GetBuffer(swap, 0, &IID_ID3D11Texture2D, (void **)&back);
    if (FAILED(hr)) return fail("GetBuffer", hr);
    hr = ID3D11Device_CreateRenderTargetView(dev, (ID3D11Resource *)back, NULL, &rtv);
    ID3D11Texture2D_Release(back);
    if (FAILED(hr)) return fail("CreateRenderTargetView", hr);

    ID3DBlob *b;
    if (!(b = compile("vs_full", "vs_4_0"))) return 0;
    hr = ID3D11Device_CreateVertexShader(dev, ID3D10Blob_GetBufferPointer(b), ID3D10Blob_GetBufferSize(b), NULL, &vsFull);
    if (FAILED(hr)) { ID3D10Blob_Release(b); return fail("CreateVertexShader(full)", hr); }
    ID3D10Blob_Release(b);
    if (!(b = compile("vs_part", "vs_4_0"))) return 0;
    hr = ID3D11Device_CreateVertexShader(dev, ID3D10Blob_GetBufferPointer(b), ID3D10Blob_GetBufferSize(b), NULL, &vsPart);
    if (FAILED(hr)) { ID3D10Blob_Release(b); return fail("CreateVertexShader(particles)", hr); }
    D3D11_INPUT_ELEMENT_DESC ie = { "INST", 0, DXGI_FORMAT_R32G32B32A32_FLOAT, 0, 0, D3D11_INPUT_PER_INSTANCE_DATA, 1 };
    hr = ID3D11Device_CreateInputLayout(dev, &ie, 1, ID3D10Blob_GetBufferPointer(b), ID3D10Blob_GetBufferSize(b), &layout);
    if (FAILED(hr)) { ID3D10Blob_Release(b); return fail("CreateInputLayout", hr); }
    ID3D10Blob_Release(b);
    if (!(b = compile("ps_heavy", "ps_4_0"))) return 0;
    hr = ID3D11Device_CreatePixelShader(dev, ID3D10Blob_GetBufferPointer(b), ID3D10Blob_GetBufferSize(b), NULL, &psHeavy);
    if (FAILED(hr)) { ID3D10Blob_Release(b); return fail("CreatePixelShader(full)", hr); }
    ID3D10Blob_Release(b);
    if (!(b = compile("ps_part", "ps_4_0"))) return 0;
    hr = ID3D11Device_CreatePixelShader(dev, ID3D10Blob_GetBufferPointer(b), ID3D10Blob_GetBufferSize(b), NULL, &psPart);
    if (FAILED(hr)) { ID3D10Blob_Release(b); return fail("CreatePixelShader(particles)", hr); }
    ID3D10Blob_Release(b);

    D3D11_BUFFER_DESC bd = {0};
    bd.ByteWidth = 16;
    bd.Usage = D3D11_USAGE_DYNAMIC;
    bd.BindFlags = D3D11_BIND_CONSTANT_BUFFER;
    bd.CPUAccessFlags = D3D11_CPU_ACCESS_WRITE;
    hr = ID3D11Device_CreateBuffer(dev, &bd, NULL, &cb);
    if (FAILED(hr)) return fail("CreateBuffer(constants)", hr);

    /* Particles for the GPU phase: fixed, generated once from a fixed seed. */
    float *p = (float *)malloc(sizeof(float) * 4 * GPU_PARTICLES);
    if (!p) return fail("Allocate GPU particles", E_OUTOFMEMORY);
    unsigned x = 12345;
    for (int i = 0; i < GPU_PARTICLES; i++) {
        x = x * 1664525u + 1013904223u; p[i * 4 + 0] = ((x >> 8) & 0xffff) / 32768.f - 1.f;
        x = x * 1664525u + 1013904223u; p[i * 4 + 1] = ((x >> 8) & 0xffff) / 32768.f - 1.f;
        p[i * 4 + 2] = 0.003f + (i % 9) * 0.0011f;
        p[i * 4 + 3] = (i % 97) / 97.f;
    }
    D3D11_SUBRESOURCE_DATA init = { p, 0, 0 };
    bd.ByteWidth = sizeof(float) * 4 * GPU_PARTICLES;
    bd.Usage = D3D11_USAGE_IMMUTABLE;
    bd.BindFlags = D3D11_BIND_VERTEX_BUFFER;
    bd.CPUAccessFlags = 0;
    hr = ID3D11Device_CreateBuffer(dev, &bd, &init, &instGpu);
    free(p);
    if (FAILED(hr)) return fail("CreateBuffer(gpu)", hr);
    bd.ByteWidth = sizeof(float) * 4 * MIX_PARTICLES;
    bd.Usage = D3D11_USAGE_DYNAMIC;
    bd.CPUAccessFlags = D3D11_CPU_ACCESS_WRITE;
    hr = ID3D11Device_CreateBuffer(dev, &bd, NULL, &instMix);
    if (FAILED(hr)) return fail("CreateBuffer(mix)", hr);

    D3D11_BLEND_DESC bl = {0};
    bl.RenderTarget[0].BlendEnable = TRUE;
    bl.RenderTarget[0].SrcBlend = D3D11_BLEND_SRC_ALPHA;
    bl.RenderTarget[0].DestBlend = D3D11_BLEND_INV_SRC_ALPHA;
    bl.RenderTarget[0].BlendOp = D3D11_BLEND_OP_ADD;
    bl.RenderTarget[0].SrcBlendAlpha = D3D11_BLEND_ONE;
    bl.RenderTarget[0].DestBlendAlpha = D3D11_BLEND_ZERO;
    bl.RenderTarget[0].BlendOpAlpha = D3D11_BLEND_OP_ADD;
    bl.RenderTarget[0].RenderTargetWriteMask = D3D11_COLOR_WRITE_ENABLE_ALL;
    hr = ID3D11Device_CreateBlendState(dev, &bl, &blend);
    if (FAILED(hr)) return fail("CreateBlendState", hr);

    D3D11_VIEWPORT vp = { 0, 0, W, H, 0, 1 };
    ID3D11DeviceContext_RSSetViewports(ctx, 1, &vp);
    D3D11_QUERY_DESC completion = { D3D11_QUERY_EVENT, 0 };
    hr = ID3D11Device_CreateQuery(dev, &completion, &completion11);
    if (FAILED(hr)) return fail("CreateQuery(completion)", hr);
    return initQueries();
}

static int present11(UINT syncInterval) {
    HRESULT hr = IDXGISwapChain_Present(swap, syncInterval, 0);
    if (hr != S_OK) return fail("DX11 Present", hr);
    return checkDevice11();
}

static int drawFull(float time, float detail) {
    D3D11_MAPPED_SUBRESOURCE m;
    HRESULT hr = ID3D11DeviceContext_Map(ctx, (ID3D11Resource *)cb, 0, D3D11_MAP_WRITE_DISCARD, 0, &m);
    if (FAILED(hr)) return fail("Map(constants)", hr);
    float *f = (float *)m.pData;
    f[0] = time; f[1] = detail; f[2] = 0; f[3] = 0;
    ID3D11DeviceContext_Unmap(ctx, (ID3D11Resource *)cb, 0);
    ID3D11DeviceContext_OMSetRenderTargets(ctx, 1, &rtv, NULL);
    ID3D11DeviceContext_OMSetBlendState(ctx, NULL, NULL, 0xffffffff);
    ID3D11DeviceContext_IASetInputLayout(ctx, NULL);
    ID3D11DeviceContext_IASetPrimitiveTopology(ctx, D3D11_PRIMITIVE_TOPOLOGY_TRIANGLELIST);
    ID3D11DeviceContext_VSSetShader(ctx, vsFull, NULL, 0);
    ID3D11DeviceContext_PSSetShader(ctx, psHeavy, NULL, 0);
    ID3D11DeviceContext_PSSetConstantBuffers(ctx, 0, 1, &cb);
    ID3D11DeviceContext_Draw(ctx, 3, 0);
    return 1;
}

static void drawParticles(ID3D11Buffer *inst, int count) {
    UINT stride = 16, offset = 0;
    ID3D11DeviceContext_OMSetBlendState(ctx, blend, NULL, 0xffffffff);
    ID3D11DeviceContext_IASetInputLayout(ctx, layout);
    ID3D11DeviceContext_IASetVertexBuffers(ctx, 0, 1, &inst, &stride, &offset);
    ID3D11DeviceContext_VSSetShader(ctx, vsPart, NULL, 0);
    ID3D11DeviceContext_PSSetShader(ctx, psPart, NULL, 0);
    ID3D11DeviceContext_DrawInstanced(ctx, 6, count, 0, 0);
}

static void clear(float r, float g, float b) {
    float c[4] = { r, g, b, 1 };
    ID3D11DeviceContext_ClearRenderTargetView(ctx, rtv, c);
}

/* ---- phases ---- */

static double cpuSt = 0, cpuMt = 0;
static int cores = 1;

static int runCpu(void) {
    phase = "cpu";
    Worker w[64];
    SYSTEM_INFO si;
    GetSystemInfo(&si);
    cores = si.dwNumberOfProcessors > 64 ? 64 : (int)si.dwNumberOfProcessors;
    if (cores < 1) cores = 1;
    for (int pass = 0; pass < 2; pass++) {
        int n = pass == 0 ? 1 : cores;
        double len = (pass == 0 ? 2.0 : 4.0) * lenScale;
        HANDLE th[64];
        for (int i = 0; i < n; i++) { w[i].stop = 0; w[i].ops = 0; w[i].seed = 777 + i; th[i] = CreateThread(NULL, 0, cpuThread, &w[i], 0, NULL); }
        double start = now();
        while (now() - start < len) {
            if (!pump()) break;
            if (!api12) {
                clear(0.05f, 0.05f, 0.1f + 0.1f * (float)pass);
                if (!present11(1)) break;
            }
            Sleep(30);
        }
        double secs = now() - start;
        for (int i = 0; i < n; i++) w[i].stop = 1;
        WaitForMultipleObjects(n, th, TRUE, 5000);
        LONG64 total = 0;
        for (int i = 0; i < n; i++) { total += w[i].ops; CloseHandle(th[i]); }
        if (errorText[0]) return 0;
        double mops = total * 4096.0 / secs / 1e6;
        if (pass == 0) cpuSt = mops; else cpuMt = mops;
    }
    return 1;
}

static double sceneLow1(void) {
    if (gpuSceneN <= 0) return 0;
    qsort(gpuSceneMs, gpuSceneN, sizeof(float), cmpDesc);
    int k = gpuSceneN / 100 > 0 ? gpuSceneN / 100 : 1;
    double sum = 0;
    for (int i = 0; i < k; i++) sum += gpuSceneMs[i];
    return sum > 0 ? 1000.0 * k / sum : 0;
}

static Stats runGpu(double warm, double len) {
    phase = "gpu";
    phaseFrames = 0;
    gpuMsSum = 0; gpuMsCount = 0; gpuSceneN = 0;
    double start = now(), last = start, measureFrom = start + warm;
    int n = 0;
    while (1) {
        if (!pump()) break;
        double t = now();
        if (t - start > warm + len) break;
        gpuMeasure = t >= measureFrom;
        int q = frameBegin();
        if (errorText[0]) break;
        clear(0, 0, 0);
        if (!drawFull((float)(t - start), 1.0f)) break;
        drawParticles(instGpu, GPU_PARTICLES);
        frameEnd(q);
        if (!present11(0)) break;
        double t2 = now();
        if (t2 >= measureFrom && n < MAX_FRAMES) frameTimes[n++] = (float)(t2 - last);
        last = t2;
        phaseFrames++;
    }
    double measuredSeconds = now() - measureFrom;
    drainQueries();
    gpuMeasure = 0;
    Stats st = stats(n, measuredSeconds);
    st.gpuSamples = gpuMsCount;
    st.gpuMs = gpuMsCount ? gpuMsSum / gpuMsCount : 0;
    st.gpuLow1 = sceneLow1();
    st.reps = 1;
    return st;
}

static float *sim;      /* x, y, vx, vy per particle */

static Stats runMix(double warm, double len) {
    phase = heating ? "heat" : "mix";
    phaseFrames = 0;
    gpuMsSum = 0; gpuMsCount = 0; gpuSceneN = 0;
    if (!sim) {
        sim = (float *)malloc(sizeof(float) * 4 * MIX_PARTICLES);
        if (!sim) { fail("Allocate mixed particles", E_OUTOFMEMORY); return (Stats){0}; }
        unsigned x = 999;
        for (int i = 0; i < MIX_PARTICLES; i++) {
            x = x * 1664525u + 1013904223u; sim[i * 4] = ((x >> 8) & 0xffff) / 32768.f - 1.f;
            x = x * 1664525u + 1013904223u; sim[i * 4 + 1] = ((x >> 8) & 0xffff) / 32768.f - 1.f;
            sim[i * 4 + 2] = 0; sim[i * 4 + 3] = 0;
        }
    }
    double start = now(), last = start, measureFrom = start + warm;
    int n = 0;
    while (1) {
        if (!pump()) break;
        double t = now();
        if (t - start > warm + len) break;
        /* Fixed time step so the work per frame never depends on the frame rate. */
        const float dt = 1.f / 60.f;
        D3D11_MAPPED_SUBRESOURCE m;
        HRESULT hr = ID3D11DeviceContext_Map(ctx, (ID3D11Resource *)instMix, 0, D3D11_MAP_WRITE_DISCARD, 0, &m);
        if (FAILED(hr)) { fail("Map(mix particles)", hr); break; }
        float *o = (float *)m.pData;
        for (int i = 0; i < MIX_PARTICLES; i++) {
            float *s = sim + i * 4;
            float ax = -s[0] * 0.8f + 0.3f * sinf(s[1] * 3.1f + (float)t);
            float ay = -s[1] * 0.8f + 0.3f * cosf(s[0] * 2.7f - (float)t);
            s[2] = (s[2] + ax * dt) * 0.995f;
            s[3] = (s[3] + ay * dt) * 0.995f;
            s[0] += s[2] * dt;
            s[1] += s[3] * dt;
            if (s[0] < -1 || s[0] > 1) s[2] = -s[2];
            if (s[1] < -1 || s[1] > 1) s[3] = -s[3];
            o[i * 4] = s[0]; o[i * 4 + 1] = s[1]; o[i * 4 + 2] = 0.006f; o[i * 4 + 3] = (i % 89) / 89.f;
        }
        ID3D11DeviceContext_Unmap(ctx, (ID3D11Resource *)instMix, 0);
        gpuMeasure = t >= measureFrom;
        int q = frameBegin();
        if (errorText[0]) break;
        clear(0, 0, 0);
        if (!drawFull((float)(t - start), 0.0f)) break;
        drawParticles(instMix, MIX_PARTICLES);
        frameEnd(q);
        if (!present11(0)) break;
        double t2 = now();
        if (t2 >= measureFrom && n < MAX_FRAMES) frameTimes[n++] = (float)(t2 - last);
        last = t2;
        phaseFrames++;
    }
    double measuredSeconds = now() - measureFrom;
    drainQueries();
    gpuMeasure = 0;
    Stats st = stats(n, measuredSeconds);
    st.gpuSamples = gpuMsCount;
    st.gpuMs = gpuMsCount ? gpuMsSum / gpuMsCount : 0;
    return st;
}

static void writeStats(FILE *f, const char *name, Stats s) {
    fprintf(f, "\"%s\":{\"avg\":%.2f,\"low1\":%.2f,\"low01\":%.2f,\"frame_ms\":%.3f,\"frames\":%d,\"seconds\":%.2f,"
               "\"gpu_ms\":%.3f,\"gpu_samples\":%d,\"gpu_low1\":%.2f,\"reps\":%d}",
            name, s.avg, s.low1, s.low01, s.frameMs, s.frames, s.seconds, s.gpuMs, s.gpuSamples, s.gpuLow1, s.reps);
}

static void writeJsonString(FILE *file, const char *value) {
    fputc('"', file);
    for (const unsigned char *p = (const unsigned char *)value; *p; p++) {
        if (*p == '"' || *p == '\\') fputc('\\', file);
        if (*p < 32 || *p >= 127) fprintf(file, "\\u%04x", (unsigned)*p);
        else fputc(*p, file);
    }
    fputc('"', file);
}

static void writeResult(int ok, Stats g, Stats x) {
    char p[MAX_PATH], tmp[MAX_PATH];
    path(p, "result.json");
    path(tmp, "result.tmp");
    FILE *f = fopen(tmp, "w");
    if (!f) return;
    fprintf(f, "{\"version\":7,\"api\":\"%s\",\"long\":%s,\"done\":%s,\"error\":",
            api12 ? "d3d12" : "d3d11", lenScale > 2 ? "true" : "false", ok ? "true" : "false");
    writeJsonString(f, errorText);
    fprintf(f, ",\"adapter\":\"%s\",\"cores\":%d,", adapterName, cores);
    fprintf(f, "\"cpu\":{\"st\":%.1f,\"mt\":%.1f},", cpuSt, cpuMt);
    writeStats(f, "gpu", g);
    fputc(',', f);
    writeStats(f, "mix", x);
    fprintf(f, ",\"total_s\":%.2f}\n", now());
    fclose(f);
    MoveFileExA(tmp, p, MOVEFILE_REPLACE_EXISTING);
}

#include "bench12.c"

int WINAPI WinMain(HINSTANCE inst, HINSTANCE prev, LPSTR cmd, int show) {
    (void)prev; (void)show;
    if (cmd && strstr(cmd, "--dx12")) api12 = 1;
    if (cmd && strstr(cmd, "--long")) lenScale = 4.0;
    double heatSeconds = 0;
    if (cmd) { const char *h = strstr(cmd, "--heat "); if (h) heatSeconds = atof(h + 7); }
    QueryPerformanceFrequency(&freq);
    QueryPerformanceCounter(&t0);
    GetModuleFileNameA(NULL, dir, MAX_PATH);
    char *slash = strrchr(dir, '\\');
    if (slash) *slash = 0;
    heartbeat(1);

    WNDCLASSA wc = {0};
    wc.lpfnWndProc = wndproc;
    wc.hInstance = inst;
    wc.lpszClassName = "YurnBench";
    wc.hCursor = LoadCursor(NULL, IDC_ARROW);
    RegisterClassA(&wc);
    /* The window covers the whole screen whatever its size; the swapchain keeps rendering W x H
     * (comparable scores) and is scaled onto it. A fixed W x H window filled only part of a
     * screen of another size (tablets). */
    int sw = GetSystemMetrics(SM_CXSCREEN), sh = GetSystemMetrics(SM_CYSCREEN);
    if (sw <= 0 || sh <= 0) { sw = W; sh = H; }
    HWND hwnd = CreateWindowExA(WS_EX_TOPMOST, "YurnBench", "YurnBench", WS_POPUP | WS_VISIBLE, 0, 0, sw, sh, NULL, NULL, inst, NULL);
    Stats none = {0};
    phase = "init";
    if (!hwnd) { strcpy(errorText, "CreateWindow"); writeResult(0, none, none); return 1; }
    if (!(api12 ? init12(hwnd) : initD3D(hwnd))) { heartbeat(1); writeResult(0, none, none); return 2; }

    if (heatSeconds > 0) {
        /* Heat soak: the same CPU+GPU load as the mixed phase, not counted. A cold phone scores
         * higher on its first run than on the same bundle later in the series. */
        heating = 1;
        if (api12) run12(1, heatSeconds, 0.1); else runMix(heatSeconds, 0.1);
        heating = 0;
    }
    if (errorText[0] || !runCpu()) { writeResult(0, none, none); return 3; }
    Stats g = api12 ? run12(0, 3.0, 8.0 * lenScale) : runGpu(3.0, 8.0 * lenScale);
    if (!errorText[0] && (g.frames <= 0 || g.gpuSamples <= 0 || g.gpuMs <= 0.05 || g.gpuLow1 <= 0))
        fail("No valid GPU phase timing", E_FAIL);
    if (errorText[0]) { writeResult(0, g, none); return 4; }
    Stats x = api12 ? run12(1, 1.5, 8.0 * lenScale) : runMix(1.5, 8.0 * lenScale);
    if (!errorText[0] && (x.frames <= 0 || x.gpuSamples <= 0 || x.gpuMs <= 0))
        fail("No valid mixed phase timing", E_FAIL);
    if (errorText[0]) { writeResult(0, g, x); return 5; }
    phase = "done";
    heartbeat(1);
    writeResult(1, g, x);
    ExitProcess(0);
    return 0;
}
