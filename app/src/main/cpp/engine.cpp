#include <jni.h>
#include <android/log.h>

#define LOG_TAG "TECLAS_TM_ENGINE"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)

extern "C" {

JNIEXPORT void JNICALL
Java_com_tiagomaia_teclastm_MainActivity_nativeInitEngine(JNIEnv* env, jobject thiz) {
    (void)env;
    (void)thiz;
    LOGI("TECLAS-TM native engine initialized");
}

JNIEXPORT void JNICALL
Java_com_tiagomaia_teclastm_MainActivity_nativeNoteOn(JNIEnv* env, jobject thiz, jint note, jint velocity) {
    (void)env;
    (void)thiz;
    LOGI("NoteOn: %d vel: %d", note, velocity);
}

JNIEXPORT void JNICALL
Java_com_tiagomaia_teclastm_MainActivity_nativeNoteOff(JNIEnv* env, jobject thiz, jint note) {
    (void)env;
    (void)thiz;
    LOGI("NoteOff: %d", note);
}

}
