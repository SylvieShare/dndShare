#include "DndBasis.h"
#include <algorithm>
#include <mutex>
#include "basis/basisu_transcoder.h"

extern "C" int dnd_decode_basis(const uint8_t* src, uint32_t length, uint32_t level,
                                uint32_t width, uint32_t height, uint8_t* dst, uint32_t capacity) {
    if (!src || !dst || length < 104 || length > 4u*1024*1024 || level >= 14 ||
        width == 0 || height == 0 || width > 1024 || height > 1024 ||
        capacity != width*height*4) return 0;
    try {
        static std::once_flag tables;
        std::call_once(tables, [] { basist::basisu_transcoder_init(); });
        basist::ktx2_transcoder decoder;
        if (!decoder.init(src,length) || decoder.get_faces() != 1 || decoder.get_layers() > 1 ||
            decoder.get_levels() <= level || decoder.get_width() > 8192 || decoder.get_height() > 8192 ||
            width != std::max(1u,decoder.get_width() >> level) ||
            height != std::max(1u,decoder.get_height() >> level)) return 0;
        if (!decoder.start_transcoding()) return 0;
        return decoder.transcode_image_level(level,0,0,dst,width*height,
            basist::transcoder_texture_format::cTFRGBA32) ? 1 : 0;
    } catch (...) {
        return 0;
    }
}
