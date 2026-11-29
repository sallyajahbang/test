// Pipeline blur + liquid glass untuk Android 10+ (OpenGL ES 2.0 + FBO).
// Alur per frame:
//   1. Crop rasio dari texture kamera (OES) -> FBO "sharp"
//   2. Downsample ke FBO setengah ukuran
//   3. Kawase blur (ping-pong) sebanyak `passes` kali
//   4. Komposit: area kaca (rounded rect) memakai blur yang dibiaskan (refraksi),
//      saturasi, tepi terang (specular) dan dispersi warna di tepi.
#include <jni.h>
#include <GLES2/gl2.h>
#include <GLES2/gl2ext.h>
#include <android/log.h>
#include <algorithm>
#include <cmath>

#define TAG "SallyBlur"
#define MAX_RECTS 8
#define PARAM_COUNT 12

namespace {

const char* kVs = R"(
attribute vec2 aPos;
varying vec2 vUv;
void main() {
    gl_Position = vec4(aPos, 0.0, 1.0);
    vUv = aPos * 0.5 + 0.5;
}
)";

const char* kCropFs = R"(
#extension GL_OES_EGL_image_external : require
#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif
uniform samplerExternalOES uTex;
uniform mat4 uTexMatrix;
uniform vec2 uCrop;
varying vec2 vUv;
void main() {
    vec2 uv = (uTexMatrix * vec4(vUv, 0.0, 1.0)).xy;
    uv = (uv - 0.5) * uCrop + 0.5;
    gl_FragColor = texture2D(uTex, uv);
}
)";

const char* kBlurFs = R"(
#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif
uniform sampler2D uTex;
uniform vec2 uTexel;
uniform float uOffset;
varying vec2 vUv;
void main() {
    vec2 o = uTexel * uOffset;
    vec4 c = texture2D(uTex, vUv + vec2(-o.x, -o.y));
    c += texture2D(uTex, vUv + vec2( o.x, -o.y));
    c += texture2D(uTex, vUv + vec2(-o.x,  o.y));
    c += texture2D(uTex, vUv + vec2( o.x,  o.y));
    gl_FragColor = c * 0.25;
}
)";

const char* kCompFs = R"(
#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif
uniform sampler2D uSharp;
uniform sampler2D uBlur;
uniform vec4 uRects[8];     // x, y, w, h (piksel window, origin kiri-bawah)
uniform float uRadii[8];
uniform int uCount;
uniform float uTint;
uniform float uEdge;        // lebar tepi dalam piksel
uniform float uRefraction;
uniform vec2 uViewSize;     // ukuran viewport dalam piksel
varying vec2 vUv;

float sdRoundBox(vec2 p, vec2 c, vec2 hs, float r) {
    vec2 q = abs(p - c) - hs + vec2(r);
    return min(max(q.x, q.y), 0.0) + length(max(q, vec2(0.0))) - r;
}

void main() {
    vec4 sharp = texture2D(uSharp, vUv);
    vec2 p = gl_FragCoord.xy;

    // Cari area kaca terdekat
    float bestD = 1e6;
    vec4 bestR = vec4(0.0);
    float bestRad = 0.0;
    for (int i = 0; i < 8; i++) {
        if (i >= uCount) break;
        vec4 r = uRects[i];
        float rad = min(uRadii[i], min(r.z, r.w) * 0.5);
        float d = sdRoundBox(p, r.xy + r.zw * 0.5, r.zw * 0.5, rad);
        if (d < bestD) { bestD = d; bestR = r; bestRad = rad; }
    }
    if (bestD > 1.5) {
        gl_FragColor = sharp;
        return;
    }
    float mask = 1.0 - smoothstep(-0.5, 0.5, bestD);

    // Normal permukaan (arah keluar dari tepi) dari gradien SDF
    vec2 c = bestR.xy + bestR.zw * 0.5;
    vec2 hs = bestR.zw * 0.5;
    vec2 g = vec2(
        sdRoundBox(p + vec2(1.0, 0.0), c, hs, bestRad) - sdRoundBox(p - vec2(1.0, 0.0), c, hs, bestRad),
        sdRoundBox(p + vec2(0.0, 1.0), c, hs, bestRad) - sdRoundBox(p - vec2(0.0, 1.0), c, hs, bestRad));
    vec2 n = normalize(g + vec2(1e-5));

    // Refraksi: sampel ditarik ke arah dalam, makin kuat dekat tepi (efek lensa cembung)
    float depth = clamp(-bestD / uEdge, 0.0, 1.0);
    float bulge = pow(1.0 - depth, 2.0);
    vec2 off = -n * bulge * uRefraction * uEdge * 0.6 / uViewSize;
    vec3 refr = vec3(
        texture2D(uBlur, vUv + off * 1.04).r,
        texture2D(uBlur, vUv + off).g,
        texture2D(uBlur, vUv + off * 0.96).b);

    // Saturasi naik sedikit, lalu tint putih tipis
    float lum = dot(refr, vec3(0.299, 0.587, 0.114));
    refr = mix(vec3(lum), refr, 1.25);
    vec3 glass = mix(refr, vec3(1.0), uTint);

    // Tepi terang dari arah cahaya kiri-atas + garis tepi halus
    float rim = 1.0 - smoothstep(0.0, uEdge, -bestD);
    float spec = pow(max(dot(n, normalize(vec2(-0.45, 0.89))), 0.0), 4.0);
    float border = 1.0 - smoothstep(0.0, 1.2, abs(bestD));
    glass += vec3(0.55 * spec * rim + 0.35 * border);

    gl_FragColor = vec4(mix(sharp.rgb, clamp(glass, 0.0, 1.0), mask), 1.0);
}
)";

struct CropProg { GLuint id = 0; GLint uTex = -1, uTexMatrix = -1, uCrop = -1; };
struct BlurProg { GLuint id = 0; GLint uTex = -1, uTexel = -1, uOffset = -1; };
struct CompProg {
    GLuint id = 0;
    GLint uSharp = -1, uBlur = -1, uRects = -1, uRadii = -1, uCount = -1,
          uTint = -1, uEdge = -1, uRefraction = -1, uViewSize = -1;
};

struct Target {
    GLuint fbo = 0;
    GLuint tex = 0;
    int w = 0;
    int h = 0;
};

struct State {
    CropProg crop;
    BlurProg blur;
    CompProg comp;
    GLuint oes = 0;
    Target sharp;
    Target half[2];
};

State g;

const GLfloat kQuad[8] = {-1.f, -1.f, 1.f, -1.f, -1.f, 1.f, 1.f, 1.f};

GLuint compileShader(GLenum type, const char* src) {
    GLuint s = glCreateShader(type);
    glShaderSource(s, 1, &src, nullptr);
    glCompileShader(s);
    GLint ok = 0;
    glGetShaderiv(s, GL_COMPILE_STATUS, &ok);
    if (!ok) {
        char log[512];
        glGetShaderInfoLog(s, sizeof(log), nullptr, log);
        __android_log_print(ANDROID_LOG_ERROR, TAG, "shader error: %s", log);
    }
    return s;
}

GLuint linkProgram(const char* vs, const char* fs) {
    GLuint v = compileShader(GL_VERTEX_SHADER, vs);
    GLuint f = compileShader(GL_FRAGMENT_SHADER, fs);
    GLuint p = glCreateProgram();
    glAttachShader(p, v);
    glAttachShader(p, f);
    glBindAttribLocation(p, 0, "aPos");
    glLinkProgram(p);
    GLint ok = 0;
    glGetProgramiv(p, GL_LINK_STATUS, &ok);
    glDeleteShader(v);
    glDeleteShader(f);
    if (!ok) {
        __android_log_print(ANDROID_LOG_ERROR, TAG, "link program gagal");
        glDeleteProgram(p);
        return 0;
    }
    return p;
}

void destroyTarget(Target& t) {
    if (t.tex) glDeleteTextures(1, &t.tex);
    if (t.fbo) glDeleteFramebuffers(1, &t.fbo);
    t = Target();
}

void ensureTarget(Target& t, int w, int h) {
    if (t.fbo && t.w == w && t.h == h) return;
    destroyTarget(t);
    t.w = w;
    t.h = h;
    glGenTextures(1, &t.tex);
    glBindTexture(GL_TEXTURE_2D, t.tex);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
    glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA, w, h, 0, GL_RGBA, GL_UNSIGNED_BYTE, nullptr);

    glGenFramebuffers(1, &t.fbo);
    glBindFramebuffer(GL_FRAMEBUFFER, t.fbo);
    glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, t.tex, 0);
    if (glCheckFramebufferStatus(GL_FRAMEBUFFER) != GL_FRAMEBUFFER_COMPLETE)
        __android_log_print(ANDROID_LOG_ERROR, TAG, "FBO tidak lengkap");
    glBindFramebuffer(GL_FRAMEBUFFER, 0);
    glBindTexture(GL_TEXTURE_2D, 0);
}

void drawQuad() {
    glEnableVertexAttribArray(0);
    glVertexAttribPointer(0, 2, GL_FLOAT, GL_FALSE, 0, kQuad);
    glDrawArrays(GL_TRIANGLE_STRIP, 0, 4);
    glDisableVertexAttribArray(0);
}

void runBlur(GLuint inTex, int sw, int sh, const Target& dst, float offset) {
    glBindFramebuffer(GL_FRAMEBUFFER, dst.fbo);
    glViewport(0, 0, dst.w, dst.h);
    glUseProgram(g.blur.id);
    glActiveTexture(GL_TEXTURE0);
    glBindTexture(GL_TEXTURE_2D, inTex);
    glUniform1i(g.blur.uTex, 0);
    glUniform2f(g.blur.uTexel, 1.f / sw, 1.f / sh);
    glUniform1f(g.blur.uOffset, offset);
    drawQuad();
}

}  // namespace

extern "C" JNIEXPORT jint JNICALL
Java_com_sally_blur_BlurNative_nativeInit(JNIEnv*, jobject) {
    g = State();

    g.crop.id = linkProgram(kVs, kCropFs);
    g.crop.uTex = glGetUniformLocation(g.crop.id, "uTex");
    g.crop.uTexMatrix = glGetUniformLocation(g.crop.id, "uTexMatrix");
    g.crop.uCrop = glGetUniformLocation(g.crop.id, "uCrop");

    g.blur.id = linkProgram(kVs, kBlurFs);
    g.blur.uTex = glGetUniformLocation(g.blur.id, "uTex");
    g.blur.uTexel = glGetUniformLocation(g.blur.id, "uTexel");
    g.blur.uOffset = glGetUniformLocation(g.blur.id, "uOffset");

    g.comp.id = linkProgram(kVs, kCompFs);
    g.comp.uSharp = glGetUniformLocation(g.comp.id, "uSharp");
    g.comp.uBlur = glGetUniformLocation(g.comp.id, "uBlur");
    g.comp.uRects = glGetUniformLocation(g.comp.id, "uRects");
    g.comp.uRadii = glGetUniformLocation(g.comp.id, "uRadii");
    g.comp.uCount = glGetUniformLocation(g.comp.id, "uCount");
    g.comp.uTint = glGetUniformLocation(g.comp.id, "uTint");
    g.comp.uEdge = glGetUniformLocation(g.comp.id, "uEdge");
    g.comp.uRefraction = glGetUniformLocation(g.comp.id, "uRefraction");
    g.comp.uViewSize = glGetUniformLocation(g.comp.id, "uViewSize");

    glGenTextures(1, &g.oes);
    glBindTexture(GL_TEXTURE_EXTERNAL_OES, g.oes);
    glTexParameteri(GL_TEXTURE_EXTERNAL_OES, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
    glTexParameteri(GL_TEXTURE_EXTERNAL_OES, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
    glTexParameteri(GL_TEXTURE_EXTERNAL_OES, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
    glTexParameteri(GL_TEXTURE_EXTERNAL_OES, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
    return static_cast<jint>(g.oes);
}

/**
 * params = [surfW, surfH, srcW, srcH, ratioW, ratioH, radius, passes, tint,
 *           rectCount, edgePx, refraction]
 * srcW/srcH = ukuran buffer kamera (sebelum rotasi). Aspek tampilan dihitung dari
 * matrix SurfaceTexture, sehingga rotasi dan flip sudah ikut diperhitungkan.
 * rects = per region 5 float: x, y, w, h (piksel window), cornerRadius
 */
extern "C" JNIEXPORT void JNICALL
Java_com_sally_blur_BlurNative_nativeDraw(JNIEnv* env, jobject,
                                          jfloatArray jTex,
                                          jfloatArray jParams,
                                          jfloatArray jRects) {
    if (!g.crop.id || !g.blur.id || !g.comp.id || !g.oes) return;

    GLfloat tm[16];
    env->GetFloatArrayRegion(jTex, 0, 16, tm);
    GLfloat p[PARAM_COUNT];
    env->GetFloatArrayRegion(jParams, 0, PARAM_COUNT, p);

    const int surfW = static_cast<int>(p[0]);
    const int surfH = static_cast<int>(p[1]);
    if (surfW <= 0 || surfH <= 0) return;

    const float srcW = p[2];
    const float srcH = p[3];
    const float ratioW = p[4];
    const float ratioH = p[5];
    const float radius = p[6];
    const int passes = std::clamp(static_cast<int>(p[7]), 0, 8);
    const float tint = p[8];
    int count = std::min(static_cast<int>(p[9]), MAX_RECTS);
    count = std::min(count, static_cast<int>(env->GetArrayLength(jRects)) / 5);
    const float edgePx = std::max(p[10], 1.f);
    const float refraction = p[11];

    GLfloat rects[MAX_RECTS * 4] = {0};
    GLfloat radii[MAX_RECTS] = {0};
    if (count > 0) {
        GLfloat tmp[MAX_RECTS * 5];
        env->GetFloatArrayRegion(jRects, 0, count * 5, tmp);
        for (int i = 0; i < count; i++) {
            rects[i * 4 + 0] = tmp[i * 5 + 0];
            rects[i * 4 + 1] = tmp[i * 5 + 1];
            rects[i * 4 + 2] = tmp[i * 5 + 2];
            rects[i * 4 + 3] = tmp[i * 5 + 3];
            radii[i] = tmp[i * 5 + 4];
        }
    }

    // Letterbox sesuai rasio target (tidak pernah gepeng)
    const float target = ratioW / ratioH;
    const float screen = static_cast<float>(surfW) / surfH;
    int vw = surfW, vh = surfH;
    if (screen > target) vw = static_cast<int>(std::lround(surfH * target));
    else                 vh = static_cast<int>(std::lround(surfW / target));
    vw = std::max(vw, 2);
    vh = std::max(vh, 2);
    const int vx = (surfW - vw) / 2;
    const int vy = (surfH - vh) / 2;

    // Aspek gambar yang benar-benar terlihat, setelah rotasi/flip dari SurfaceTexture.
    // Extent sumbu layar = jumlah kontribusi dari sumbu buffer.
    const float visW = std::fabs(tm[0]) * srcW + std::fabs(tm[4]) * srcH;
    const float visH = std::fabs(tm[1]) * srcW + std::fabs(tm[5]) * srcH;
    const float visA = (visH > 0.f) ? visW / visH : (srcW / srcH);

    // Fill-crop: bagian gambar dipotong agar mengisi viewport tanpa distorsi
    const float viewA = static_cast<float>(vw) / vh;
    const float cx = visA > viewA ? viewA / visA : 1.f;
    const float cy = visA > viewA ? 1.f : visA / viewA;

    const int hw = std::max(vw / 2, 1);
    const int hh = std::max(vh / 2, 1);
    ensureTarget(g.sharp, vw, vh);
    ensureTarget(g.half[0], hw, hh);
    ensureTarget(g.half[1], hw, hh);

    // Pass 1: crop dari OES ke FBO sharp
    glBindFramebuffer(GL_FRAMEBUFFER, g.sharp.fbo);
    glViewport(0, 0, vw, vh);
    glUseProgram(g.crop.id);
    glActiveTexture(GL_TEXTURE0);
    glBindTexture(GL_TEXTURE_EXTERNAL_OES, g.oes);
    glUniform1i(g.crop.uTex, 0);
    glUniformMatrix4fv(g.crop.uTexMatrix, 1, GL_FALSE, tm);
    glUniform2f(g.crop.uCrop, cx, cy);
    drawQuad();

    // Pass 2..: downsample + Kawase blur ping-pong
    GLuint blurred = g.sharp.tex;
    if (count > 0 && passes > 0) {
        runBlur(g.sharp.tex, vw, vh, g.half[0], 1.0f);
        int last = 0;
        for (int i = 1; i < passes; i++) {
            const int next = 1 - last;
            runBlur(g.half[last].tex, g.half[last].w, g.half[last].h,
                    g.half[next], radius * (i + 0.5f));
            last = next;
        }
        blurred = g.half[last].tex;
    }

    // Komposit ke layar
    glBindFramebuffer(GL_FRAMEBUFFER, 0);
    glViewport(0, 0, surfW, surfH);
    glClearColor(0.f, 0.f, 0.f, 1.f);
    glClear(GL_COLOR_BUFFER_BIT);
    glViewport(vx, vy, vw, vh);

    glUseProgram(g.comp.id);
    glActiveTexture(GL_TEXTURE0);
    glBindTexture(GL_TEXTURE_2D, g.sharp.tex);
    glUniform1i(g.comp.uSharp, 0);
    glActiveTexture(GL_TEXTURE1);
    glBindTexture(GL_TEXTURE_2D, blurred);
    glUniform1i(g.comp.uBlur, 1);
    glUniform4fv(g.comp.uRects, MAX_RECTS, rects);
    glUniform1fv(g.comp.uRadii, MAX_RECTS, radii);
    glUniform1i(g.comp.uCount, count);
    glUniform1f(g.comp.uTint, tint);
    glUniform1f(g.comp.uEdge, edgePx);
    glUniform1f(g.comp.uRefraction, refraction);
    glUniform2f(g.comp.uViewSize, static_cast<float>(vw), static_cast<float>(vh));
    drawQuad();
    glActiveTexture(GL_TEXTURE0);
}
