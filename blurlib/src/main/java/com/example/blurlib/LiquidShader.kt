package com.example.blurlib

/**
 * AGSL (Android 13+ / API 33) untuk efek liquid glass.
 *
 * Yang dilakukan shader per pixel:
 *  - Jarak ke tepi rounded rect (SDF), dipakai untuk menentukan "rim" (area tepi).
 *  - Normal tepi dari gradien SDF, dipakai untuk refraksi (konten ditarik ke arah dalam).
 *  - Noise value 2D yang memberi distorsi organik, terutama di sudut.
 *  - Chromatic aberration tipis di tepi (R, G, B diambil dari offset berbeda).
 *  - Highlight specular di tepi yang menghadap cahaya, dan grain halus untuk tekstur frosted.
 *
 * Uniform:
 *  size      ukuran view (px)
 *  origin    posisi region di bitmap konten (px)
 *  region    ukuran region di bitmap konten (px)
 *  radius    corner radius (px view)
 *  edge      lebar area tepi (px view)
 *  refraction kekuatan distorsi (px view)
 *  light     arah cahaya ter-normalisasi
 */
internal object LiquidShader {

    const val SOURCE = """
        uniform shader content;
        uniform float2 size;
        uniform float2 origin;
        uniform float2 region;
        uniform float radius;
        uniform float edge;
        uniform float refraction;
        uniform float2 light;

        float hash21(float2 p) {
            p = fract(p * float2(123.34, 456.21));
            p += dot(p, p + 45.32);
            return fract(p.x * p.y);
        }

        float vnoise(float2 p) {
            float2 i = floor(p);
            float2 f = fract(p);
            f = f * f * (3.0 - 2.0 * f);
            float a = hash21(i);
            float b = hash21(i + float2(1.0, 0.0));
            float c = hash21(i + float2(0.0, 1.0));
            float d = hash21(i + float2(1.0, 1.0));
            return mix(mix(a, b, f.x), mix(c, d, f.x), f.y);
        }

        float sdRound(float2 p, float2 hs, float r) {
            float2 q = abs(p) - hs + r;
            return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r;
        }

        float4 main(float2 coord) {
            float2 hs = size * 0.5 - 1.0;
            float2 p = coord - size * 0.5;
            float d = sdRound(p, hs, radius);
            if (d > 0.5) {
                return float4(0.0);
            }

            float gx = sdRound(p + float2(1.0, 0.0), hs, radius) - sdRound(p - float2(1.0, 0.0), hs, radius);
            float gy = sdRound(p + float2(0.0, 1.0), hs, radius) - sdRound(p - float2(0.0, 1.0), hs, radius);
            float2 n = normalize(float2(gx, gy) + float2(1e-5));

            float rim = 1.0 - smoothstep(0.0, edge, -d);
            float2 nz = float2(vnoise(coord * 0.045), vnoise(coord * 0.045 + 17.3)) - 0.5;
            float2 offs = (-n + nz * 0.6) * refraction * rim * rim;
            float ca = 1.5 * rim;

            float2 k = region / size;
            float2 lo = origin;
            float2 hi = origin + region - 1.0;

            half4 cr = sample(content, clamp(origin + (coord + offs + n * ca) * k, lo, hi));
            half4 cg = sample(content, clamp(origin + (coord + offs) * k, lo, hi));
            half4 cb = sample(content, clamp(origin + (coord + offs - n * ca) * k, lo, hi));
            float3 col = float3(float(cr.r), float(cg.g), float(cb.b));

            float spec = pow(max(dot(n, light), 0.0), 6.0) * rim;
            col += spec * 0.6;
            col = mix(col, float3(1.0), 0.06);
            col += (hash21(coord) - 0.5) * 0.035;

            float alpha = 1.0 - smoothstep(-0.5, 0.5, d);
            return float4(clamp(col, 0.0, 1.0) * alpha, alpha);
        }
    """
}
