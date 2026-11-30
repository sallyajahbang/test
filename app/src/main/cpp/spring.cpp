#include <jni.h>

// Integrator spring (semi-implicit Euler, dengan substep untuk stabilitas).
// state[0] = posisi, state[1] = kecepatan. Ditulis langsung ke array Kotlin.
extern "C" JNIEXPORT void JNICALL
Java_com_sally_launcher_NativeSpring_step(
        JNIEnv* env,
        jclass,
        jfloatArray jstate,
        jfloat target,
        jfloat stiffness,
        jfloat damping,
        jfloat dt) {

    jfloat* s = env->GetFloatArrayElements(jstate, nullptr);
    if (s == nullptr) return;

    const int substeps = 4;
    const float h = dt / substeps;

    float pos = s[0];
    float vel = s[1];

    for (int i = 0; i < substeps; ++i) {
        const float accel = -stiffness * (pos - target) - damping * vel;
        vel += accel * h;
        pos += vel * h;
    }

    s[0] = pos;
    s[1] = vel;

    env->ReleaseFloatArrayElements(jstate, s, 0);
}
