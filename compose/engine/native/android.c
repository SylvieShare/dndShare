//go:build android && cgo

#include <stdlib.h>
#include <string.h>
#include <jni.h>
extern char *DndSheetRules(void*, int);

JNIEXPORT jbyteArray JNICALL Java_ru_dndshare_preview_SheetEngine_calculate(
    JNIEnv *env, jobject self, jbyteArray input) {
    jsize n = (*env)->GetArrayLength(env, input);
    jbyte *bytes = (*env)->GetByteArrayElements(env, input, NULL);
    if (!bytes) return NULL;
    char *result = DndSheetRules(bytes, n);
    (*env)->ReleaseByteArrayElements(env, input, bytes, JNI_ABORT);
    if (!result) return NULL;
    jsize size = (jsize)strlen(result);
    jbyteArray out = (*env)->NewByteArray(env, size);
    if (out) (*env)->SetByteArrayRegion(env, out, 0, size, (const jbyte*)result);
    free(result);
    return out;
}
