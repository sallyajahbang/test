package com.sally.blurkit

import android.opengl.GLES20.*

/**
 * Area layar yang akan diberi efek blur realtime.
 * Koordinat dalam pixel GL (origin di kiri-bawah).
 */
data class BlurRegion(
    val left: Float,
    val bottom: Float,
    val right: Float,
    val top: Float,
    val cornerRadius: Float,
    val tint: FloatArray = floatArrayOf(0.06f, 0.06f, 0.08f, 0.45f)
)

/**
 * Blur realtime berbasis GPU.
 *
 * Alur per frame:
 *  1. Scene (frame kamera yang sudah difilter) disalin ke layar.
 *  2. Scene di-downsample ke ukuran kecil (1/[downscale]).
 *  3. Gaussian blur 9-tap, horizontal lalu vertikal, sebanyak [passes] kali.
 *  4. Setiap [BlurRegion] digambar dengan sudut membulat, memakai hasil blur + tint.
 */
class RealtimeBlur(
    private val downscale: Int = 4,
    private val passes: Int = 2
) {
    private var width = 0
    private var height = 0
    private var targetA: GlUtil.RenderTarget? = null
    private var targetB: GlUtil.RenderTarget? = null

    private var copyShader: GlUtil.Shader? = null
    private var downShader: GlUtil.Shader? = null
    private var blurShader: GlUtil.Shader? = null
    private var compositeShader: GlUtil.Shader? = null

    /** Harus dipanggil dari GL thread, di dalam konteks GL yang aktif. */
    fun init() {
        copyShader = GlUtil.Shader(VS_PASS, FS_COPY)
        downShader = GlUtil.Shader(VS_PASS, FS_DOWNSAMPLE)
        blurShader = GlUtil.Shader(VS_PASS, FS_BLUR)
        compositeShader = GlUtil.Shader(VS_PASS, FS_COMPOSITE)
    }

    fun setSize(w: Int, h: Int) {
        if (w == width && h == height) return
        width = w
        height = h
        targetA?.release()
        targetB?.release()
        val dw = maxOf(1, w / downscale)
        val dh = maxOf(1, h / downscale)
        targetA = GlUtil.RenderTarget(dw, dh)
        targetB = GlUtil.RenderTarget(dw, dh)
    }

    fun render(sceneTexture: Int, regions: List<BlurRegion>) {
        val a = targetA ?: return
        val b = targetB ?: return
        val copy = copyShader ?: return
        val down = downShader ?: return
        val blur = blurShader ?: return
        val composite = compositeShader ?: return

        // 1) Salin scene ke layar
        glDisable(GL_BLEND)
        glBindFramebuffer(GL_FRAMEBUFFER, 0)
        glViewport(0, 0, width, height)
        copy.use()
        bindTexture(0, sceneTexture)
        glUniform1i(copy.loc("uTex"), 0)
        GlUtil.drawFullQuad(copy.aPosition, copy.aTexCoord)

        if (regions.isEmpty()) return

        // 2) Downsample scene ke target A
        a.bind()
        down.use()
        bindTexture(0, sceneTexture)
        glUniform1i(down.loc("uTex"), 0)
        glUniform2f(down.loc("uTexel"), 1f / width, 1f / height)
        GlUtil.drawFullQuad(down.aPosition, down.aTexCoord)

        // 3) Gaussian blur bolak-balik A -> B -> A
        blur.use()
        glUniform1i(blur.loc("uTex"), 0)
        repeat(passes) {
            b.bind()
            bindTexture(0, a.texture)
            glUniform2f(blur.loc("uDir"), 1f / a.width, 0f)
            GlUtil.drawFullQuad(blur.aPosition, blur.aTexCoord)

            a.bind()
            bindTexture(0, b.texture)
            glUniform2f(blur.loc("uDir"), 0f, 1f / a.height)
            GlUtil.drawFullQuad(blur.aPosition, blur.aTexCoord)
        }

        // 4) Komposit area blur dengan sudut membulat dan tint ke layar
        glBindFramebuffer(GL_FRAMEBUFFER, 0)
        glViewport(0, 0, width, height)
        glEnable(GL_BLEND)
        glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA)
        composite.use()
        bindTexture(0, a.texture)
        glUniform1i(composite.loc("uBlur"), 0)
        glUniform2f(composite.loc("uRes"), width.toFloat(), height.toFloat())
        for (r in regions) {
            val cx = (r.left + r.right) / 2f
            val cy = (r.bottom + r.top) / 2f
            glUniform4f(
                composite.loc("uRect"),
                cx, cy,
                (r.right - r.left) / 2f,
                (r.top - r.bottom) / 2f
            )
            glUniform1f(composite.loc("uRadius"), r.cornerRadius)
            glUniform4f(composite.loc("uTint"), r.tint[0], r.tint[1], r.tint[2], r.tint[3])
            GlUtil.drawFullQuad(composite.aPosition, composite.aTexCoord)
        }
        glDisable(GL_BLEND)
    }

    fun release() {
        targetA?.release()
        targetB?.release()
        targetA = null
        targetB = null
    }

    private fun bindTexture(unit: Int, texture: Int) {
        glActiveTexture(GL_TEXTURE0 + unit)
        glBindTexture(GL_TEXTURE_2D, texture)
    }

    companion object {
        private val VS_PASS = """
            attribute vec4 aPosition;
            attribute vec2 aTexCoord;
            varying vec2 vTex;
            void main() {
                gl_Position = aPosition;
                vTex = aTexCoord;
            }
        """.trimIndent()

        private val FS_COPY = """
            precision mediump float;
            varying vec2 vTex;
            uniform sampler2D uTex;
            void main() {
                gl_FragColor = texture2D(uTex, vTex);
            }
        """.trimIndent()

        private val FS_DOWNSAMPLE = """
            precision mediump float;
            varying vec2 vTex;
            uniform sampler2D uTex;
            uniform vec2 uTexel;
            void main() {
                vec4 s = texture2D(uTex, vTex + uTexel * vec2(-1.0, -1.0));
                s += texture2D(uTex, vTex + uTexel * vec2( 1.0, -1.0));
                s += texture2D(uTex, vTex + uTexel * vec2(-1.0,  1.0));
                s += texture2D(uTex, vTex + uTexel * vec2( 1.0,  1.0));
                gl_FragColor = s * 0.25;
            }
        """.trimIndent()

        private val FS_BLUR = """
            precision mediump float;
            varying vec2 vTex;
            uniform sampler2D uTex;
            uniform vec2 uDir;
            void main() {
                vec4 c = vec4(0.0);
                c += texture2D(uTex, vTex - 4.0 * uDir) * 0.0162;
                c += texture2D(uTex, vTex - 3.0 * uDir) * 0.0540;
                c += texture2D(uTex, vTex - 2.0 * uDir) * 0.1216;
                c += texture2D(uTex, vTex - 1.0 * uDir) * 0.1946;
                c += texture2D(uTex, vTex)              * 0.2270;
                c += texture2D(uTex, vTex + 1.0 * uDir) * 0.1946;
                c += texture2D(uTex, vTex + 2.0 * uDir) * 0.1216;
                c += texture2D(uTex, vTex + 3.0 * uDir) * 0.0540;
                c += texture2D(uTex, vTex + 4.0 * uDir) * 0.0162;
                gl_FragColor = c;
            }
        """.trimIndent()

        private val FS_COMPOSITE = """
            precision highp float;
            uniform sampler2D uBlur;
            uniform vec2 uRes;
            uniform vec4 uRect;      // xy = pusat, zw = half-size (pixel)
            uniform float uRadius;
            uniform vec4 uTint;
            void main() {
                vec2 p = gl_FragCoord.xy - uRect.xy;
                vec2 q = abs(p) - (uRect.zw - vec2(uRadius));
                float d = length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - uRadius;
                float alpha = 1.0 - smoothstep(-0.8, 0.8, d);
                if (alpha <= 0.0) discard;
                vec3 blur = texture2D(uBlur, gl_FragCoord.xy / uRes).rgb;
                gl_FragColor = vec4(mix(blur, uTint.rgb, uTint.a), alpha);
            }
        """.trimIndent()
    }
}
