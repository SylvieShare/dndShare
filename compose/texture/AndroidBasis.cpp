#include <jni.h>
#include <vector>
#include "DndBasis.h"

extern "C" JNIEXPORT jbyteArray JNICALL
Java_ru_dndshare_preview_NativeBasis_decode(JNIEnv* env, jobject, jbyteArray input,
                                          jint level, jint width, jint height) {
    if (!input || width < 1 || height < 1 || width > 1024 || height > 1024) return nullptr;
    const jsize length = env->GetArrayLength(input);
    if (length < 104 || length > 4 * 1024 * 1024) return nullptr;
    try {
        std::vector<uint8_t> bytes(length);
        env->GetByteArrayRegion(input, 0, length, reinterpret_cast<jbyte*>(bytes.data()));
        if (env->ExceptionCheck()) return nullptr;
        std::vector<uint8_t> rgba(width * height * 4);
        if (!dnd_decode_basis(bytes.data(),length,level,width,height,rgba.data(),rgba.size())) return nullptr;
        auto out = env->NewByteArray(static_cast<jsize>(rgba.size()));
        if (out) env->SetByteArrayRegion(out,0,static_cast<jsize>(rgba.size()),reinterpret_cast<jbyte*>(rgba.data()));
        return out;
    } catch (...) {
        return nullptr;
    }
}
