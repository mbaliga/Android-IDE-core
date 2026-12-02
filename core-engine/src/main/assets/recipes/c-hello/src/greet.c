#include "greet.h"
#include <stdio.h>

size_t greet(char *buf, size_t cap, const char *name) {
    int n = snprintf(buf, cap, "Hello, %s!", name);
    return n < 0 ? 0 : (size_t)n;
}
