#ifndef GREET_H
#define GREET_H
#include <stddef.h>
/* Writes "Hello, <name>!" into buf (at most cap bytes, always NUL-terminated); returns the length it wanted. */
size_t greet(char *buf, size_t cap, const char *name);
#endif
