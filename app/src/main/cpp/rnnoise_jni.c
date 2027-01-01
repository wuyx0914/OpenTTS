// JNI bridge for RNNoise. The denoiser works on 480-sample (10 ms @ 48 kHz) float frames and
// uses the model compiled into rnn_data.c, so no weights file is needed at runtime.
#include <jni.h>
#include <stdint.h>
#include "rnnoise.h"

JNIEXPORT jint JNICALL
Java_dev_wuyx_opentts_engine_RnNoise_nativeFrameSize(JNIEnv *env, jclass clazz) {
    (void) env; (void) clazz;
    return rnnoise_get_frame_size();
}

JNIEXPORT jlong JNICALL
Java_dev_wuyx_opentts_engine_RnNoise_nativeCreate(JNIEnv *env, jclass clazz) {
    (void) env; (void) clazz;
    return (jlong) (intptr_t) rnnoise_create(NULL);
}

// Processes one frame; returns the speech probability (0..1) for the frame.
JNIEXPORT jfloat JNICALL
Java_dev_wuyx_opentts_engine_RnNoise_nativeProcessFrame(JNIEnv *env, jclass clazz, jlong handle,
                                                        jfloatArray input, jfloatArray output) {
    (void) clazz;
    jfloat *in = (*env)->GetFloatArrayElements(env, input, NULL);
    jfloat *out = (*env)->GetFloatArrayElements(env, output, NULL);
    float vad = rnnoise_process_frame((DenoiseState *) (intptr_t) handle, out, in);
    (*env)->ReleaseFloatArrayElements(env, input, in, JNI_ABORT);
    (*env)->ReleaseFloatArrayElements(env, output, out, 0);
    return vad;
}

JNIEXPORT void JNICALL
Java_dev_wuyx_opentts_engine_RnNoise_nativeDestroy(JNIEnv *env, jclass clazz, jlong handle) {
    (void) env; (void) clazz;
    rnnoise_destroy((DenoiseState *) (intptr_t) handle);
}
