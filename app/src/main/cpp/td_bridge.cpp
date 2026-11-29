#include <jni.h>
#include <td/telegram/td_json_client.h>

extern "C" {

JNIEXPORT jlong JNICALL
Java_com_example_tgclient_TdNative_create(JNIEnv*, jobject) {
    return reinterpret_cast<jlong>(td_json_client_create());
}

JNIEXPORT void JNICALL
Java_com_example_tgclient_TdNative_send(JNIEnv* env, jobject, jlong client, jstring req) {
    const char* s = env->GetStringUTFChars(req, nullptr);
    td_json_client_send(reinterpret_cast<void*>(client), s);
    env->ReleaseStringUTFChars(req, s);
}

JNIEXPORT jstring JNICALL
Java_com_example_tgclient_TdNative_receive(JNIEnv* env, jobject, jlong client, jdouble timeout) {
    const char* r = td_json_client_receive(reinterpret_cast<void*>(client), timeout);
    return r ? env->NewStringUTF(r) : nullptr;
}

JNIEXPORT void JNICALL
Java_com_example_tgclient_TdNative_destroy(JNIEnv*, jobject, jlong client) {
    td_json_client_destroy(reinterpret_cast<void*>(client));
}

}
