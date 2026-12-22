#include "greet.h"
#include <stdio.h>
#include <string.h>

static int failures = 0;
#define CHECK(c) do { if (!(c)) { printf("FAIL %s:%d %s\n", __FILE__, __LINE__, #c); failures++; } } while (0)

int main(void) {
    char b[32];
    CHECK(greet(b, sizeof b, "x") == 9 && strcmp(b, "Hello, x!") == 0);
    char small[6];
    CHECK(greet(small, sizeof small, "long name") == 17 && strcmp(small, "Hello") == 0);   /* truncated, still terminated */
    if (failures == 0) puts("ok - greet");
    return failures ? 1 : 0;
}
