#include <stdint.h>
#include <stddef.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

uint32_t string_size(const char *text) {
    size_t size = strlen(text);
    return (uint32_t) size;
}
