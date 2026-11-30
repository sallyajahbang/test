#include <jni.h>

// Dipanggil dari MainActivity.getNotificationTitle()
extern "C" JNIEXPORT jstring JNICALL
Java_com_example_headsup_MainActivity_getNotificationTitle(JNIEnv *env, jobject /* thiz */) {
    return env->NewStringUTF("Heads-up dari C++");
}

// Dipanggil dari MainActivity.getNotificationBody()
extern "C" JNIEXPORT jstring JNICALL
Java_com_example_headsup_MainActivity_getNotificationBody(JNIEnv *env, jobject /* thiz */) {
    return env->NewStringUTF("Ini notifikasi popup yang dibuat dari Kotlin + C++");
}
