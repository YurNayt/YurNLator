// Fixed-size evidence survives subsequent formats. Zero status means no completed test.
typedef struct {
    const char *status;
    int vk;
    unsigned count, pixel, failures, expected[4], actual[4], wantedTag, readTag;
} BCResult;
static BCResult results[7];

static void writeFormats(FILE *f) {
    if (mode >= TEXTURE_MEMORY)
        fprintf(f, ",\"framesChecked\":%u,\"uploads\":%u,\"revisits\":%u", frames, uploads, revisits);
    if (!usesTextures()) return;
    fprintf(f, ",\"formats\":{");
    int comma = 0;
    for (unsigned i = 0; i < 7; ++i) {
        const BCResult *r = results + i;
        if (!r->status) continue;
        fprintf(f, "%s\"BC%u\":{\"status\":\"%s\",\"code\":%d,\"passes\":%u",
            comma ? "," : "", i+1, r->status, r->vk, r->count);
        if (r->failures) {
            fprintf(f, ",\"x\":%u,\"y\":%u,\"failures\":%u", r->pixel % 1024, r->pixel / 1024, r->failures);
            if (!strcmp(r->status, "decode_error")) {
                fprintf(f, ",\"expectedBits\":[%u,%u,%u,%u],\"actualBits\":[%u,%u,%u,%u]",
                    r->expected[0], r->expected[1], r->expected[2], r->expected[3],
                    r->actual[0], r->actual[1], r->actual[2], r->actual[3]);
            } else fprintf(f, ",\"expectedTag\":%u,\"actualTag\":%u", r->wantedTag, r->readTag);
        }
        fprintf(f, "}");
        comma = 1;
    }
    fprintf(f, "}");
}

static int checkPixels(BCResult *r, const uint32_t *words, unsigned serial) {
    const unsigned pixels = 1024 * 1024;
    ++r->count;
    for (unsigned i = 0; i < pixels; ++i) {
        if (words[i] != i + serial && r->failures++ == 0) r->pixel = i;
    }
    if (!r->failures && !words[pixels]) return 1;
    unsigned pos = words[pixels] - 1;
    if (pos < pixels && words[pos] == UINT32_MAX) {
        r->status = "decode_error";
        r->pixel = pos;
        for (unsigned c = 0; c < 4; ++c) {
            r->expected[c] = words[pixels + 1 + c];
            r->actual[c] = words[pixels + 5 + c];
        }
    } else {
        r->status = "readback_error";
        if (!r->failures) {
            r->failures = 1;
            r->wantedTag = 0;
            r->readTag = words[pixels];
        } else {
            r->wantedTag = r->pixel + serial;
            r->readTag = words[r->pixel];
        }
    }
    return 0;
}
