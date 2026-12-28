#include <jni.h>
#include <stdint.h>
#include <stdlib.h>
#include "lame.h"

#define FN(name) JNICALL Java_com_z3rotheone_audiotoolz_media_LameNative_##name

JNIEXPORT jlong FN(open)(JNIEnv *env, jclass cls, jint rate, jint channels, jint kbps) {
    lame_t l = lame_init();
    if (!l) return 0;
    lame_set_in_samplerate(l, rate);
    lame_set_out_samplerate(l, rate);
    lame_set_num_channels(l, channels);
    lame_set_mode(l, channels == 1 ? MONO : JOINT_STEREO);
    lame_set_VBR(l, vbr_off);
    lame_set_brate(l, kbps);
    lame_set_quality(l, 3);
    lame_set_bWriteVbrTag(l, 1);
    lame_set_write_id3tag_automatic(l, 0);
    if (lame_init_params(l) < 0) {
        lame_close(l);
        return 0;
    }
    return (jlong) (intptr_t) l;
}

/* pcm is interleaved, -1..1, with as many channels as open() was given. */
JNIEXPORT jint FN(encode)(JNIEnv *env, jclass cls, jlong handle, jfloatArray pcm, jint frames,
                          jbyteArray out) {
    lame_t l = (lame_t) (intptr_t) handle;
    const int channels = lame_get_num_channels(l);
    if ((*env)->GetArrayLength(env, pcm) < frames * channels) return -10;
    const jsize cap = (*env)->GetArrayLength(env, out);
    jfloat *in = (*env)->GetFloatArrayElements(env, pcm, NULL);
    if (!in) return -11;
    jbyte *dst = (*env)->GetByteArrayElements(env, out, NULL);
    if (!dst) {
        (*env)->ReleaseFloatArrayElements(env, pcm, in, JNI_ABORT);
        return -11;
    }
    int n;
    if (channels == 1) {
        n = lame_encode_buffer_ieee_float(l, in, in, frames, (unsigned char *) dst, cap);
    } else {
        n = lame_encode_buffer_interleaved_ieee_float(l, in, frames, (unsigned char *) dst, cap);
    }
    (*env)->ReleaseByteArrayElements(env, out, dst, 0);
    (*env)->ReleaseFloatArrayElements(env, pcm, in, JNI_ABORT);
    return n;
}

JNIEXPORT jint FN(flush)(JNIEnv *env, jclass cls, jlong handle, jbyteArray out) {
    const jsize cap = (*env)->GetArrayLength(env, out);
    jbyte *dst = (*env)->GetByteArrayElements(env, out, NULL);
    if (!dst) return -11;
    int n = lame_encode_flush((lame_t) (intptr_t) handle, (unsigned char *) dst, cap);
    (*env)->ReleaseByteArrayElements(env, out, dst, 0);
    return n;
}

/* The finished info frame, to write over the placeholder at the start of the file. */
JNIEXPORT jint FN(infoFrame)(JNIEnv *env, jclass cls, jlong handle, jbyteArray out) {
    const jsize cap = (*env)->GetArrayLength(env, out);
    jbyte *dst = (*env)->GetByteArrayElements(env, out, NULL);
    if (!dst) return -11;
    size_t n = lame_get_lametag_frame((lame_t) (intptr_t) handle, (unsigned char *) dst, cap);
    (*env)->ReleaseByteArrayElements(env, out, dst, 0);
    return n > (size_t) cap ? 0 : (jint) n;
}

JNIEXPORT void FN(close)(JNIEnv *env, jclass cls, jlong handle) {
    lame_close((lame_t) (intptr_t) handle);
}
