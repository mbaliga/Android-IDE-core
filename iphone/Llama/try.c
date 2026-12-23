// SPDX-License-Identifier: GPL-3.0-or-later
// Asks a model file for a few words through the bridge, to know that it works before it goes into the app.
#include "include/fb_llama.h"
#include <stdio.h>
#include <string.h>
static int pieces = 0;
static void piece(void *who, const char *text, int32_t n, float logprob, float entropy) { (void)who; (void)entropy; if (logprob <= 0.0f) pieces++; fwrite(text, 1, (size_t)n, stdout); }
int main(int argc, char **argv) {
    if (argc < 2) return 2;
    if (fb_load("/not/a/model.gguf", 512, false)) { puts("a missing file loaded"); return 1; }
    int64_t h = fb_load(argv[1], 512, false); if (!h) { puts("it didn't load"); return 1; }
    int32_t n = fb_count(h, "Once upon a time", 16); printf("%d tokens\n", n);
    const char *roles[] = {"user"}, *contents[] = {"Once upon a time \xF0\x9F\xAB\x96"};
    fb_ask a = {.temperature = 0.7f, .top_p = 0.9f, .min_p = 0.05f, .repeat_penalty = 1.1f, .top_k = 40, .max_tokens = 48, .save_path = argc > 2 ? argv[2] : NULL};
    char *wrong = fb_generate(h, roles, contents, 1, a, NULL, piece); puts("");
    if (wrong) { puts(wrong); return 1; }
    int first = pieces; a.load_path = a.save_path; a.save_path = NULL; wrong = fb_generate(h, roles, contents, 1, a, NULL, piece); puts("");
    if (wrong) { puts(wrong); return 1; }
    fb_free(h); printf("%d and %d pieces\n", first, pieces - first);
    return n > 0 && first > 0 && pieces > first ? 0 : 1;
}
