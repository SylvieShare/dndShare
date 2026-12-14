#pragma once
#include <stdint.h>

#ifdef __cplusplus
extern "C" {
#endif
// Caller owns both buffers. Output is width * height unpremultiplied RGBA8 pixels.
int dnd_decode_basis(const uint8_t* src, uint32_t length, uint32_t level,
                     uint32_t width, uint32_t height, uint8_t* dst, uint32_t capacity);
#ifdef __cplusplus
}
#endif
