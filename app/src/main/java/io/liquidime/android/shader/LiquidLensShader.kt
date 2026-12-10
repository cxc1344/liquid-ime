package io.liquidime.android.shader

import android.graphics.RuntimeShader

/**
 * True Liquid Glass AGSL RuntimeShader (Android 13+ / API 33+).
 *
 * Upgraded in v1.2 for translucent/transparent keyboard backdrops:
 * - Preserves backdrop alpha outside the lens so the underlying app shines through (`FLAG_BLUR_BEHIND`).
 * - Inside the lens, blends refracted RGB + Fresnel rim + dual-diagonal specular catchlights
 *   with proper premultiplied-alpha compositing (never darkens transparent gaps).
 */
object LiquidLensShader {

    const val AGSL_SOURCE: String = """
        uniform shader backdrop;
        uniform float2 uResolution;

        uniform float2 uLensCenter;
        uniform float2 uLensHalfSize;
        uniform float  uSquircleExp;
        uniform float  uBevelWidth;
        uniform float  uLensAlpha;

        uniform float2 uStretchAxis;
        uniform float  uStretch;

        uniform float2 uMergeCenter;
        uniform float2 uMergeHalfSize;
        uniform float  uMergeSmoothK;

        uniform float2 uTouchPos;
        uniform float  uPressIntensity;
        uniform float  uRefractionPx;
        uniform float  uDispersion;

        float sdSquircle(float2 p, float2 b, float n) {
            float2 safeB = max(b, float2(1.0));
            float2 q = abs(p) / safeB;
            float lp = pow(pow(q.x, n) + pow(q.y, n), 1.0 / n);
            float minDim = min(safeB.x, safeB.y);
            return (lp - 1.0) * minDim;
        }

        float smin(float a, float b, float k) {
            if (k <= 0.001) return min(a, b);
            float h = clamp(0.5 + 0.5 * (b - a) / k, 0.0, 1.0);
            return mix(b, a, h) - k * h * (1.0 - h);
        }

        float2 toSquashedLocal(float2 fragCoord) {
            float2 d = fragCoord - uLensCenter;
            float2 ax = uStretchAxis;
            float2 perp = float2(-ax.y, ax.x);
            float along = dot(d, ax);
            float across = dot(d, perp);
            float invS = 1.0 / max(uStretch, 0.5);
            return ax * (along * invS) + perp * (across * uStretch);
        }

        float sceneSdf(float2 fragCoord) {
            float2 p1 = toSquashedLocal(fragCoord);
            float d1 = sdSquircle(p1, uLensHalfSize, uSquircleExp);
            if (uMergeSmoothK > 0.001 && uMergeHalfSize.x > 1.0) {
                float d2 = sdSquircle(fragCoord - uMergeCenter, uMergeHalfSize, uSquircleExp);
                return smin(d1, d2, uMergeSmoothK);
            }
            return d1;
        }

        float2 sdfNormal(float2 p) {
            const float eps = 1.25;
            float gx = sceneSdf(p + float2(eps, 0.0)) - sceneSdf(p - float2(eps, 0.0));
            float gy = sceneSdf(p + float2(0.0, eps)) - sceneSdf(p - float2(0.0, eps));
            float2 g = float2(gx, gy);
            float len = length(g);
            return len > 0.0001 ? (g / len) : float2(0.0, -1.0);
        }

        float luma(half3 c) {
            return dot(float3(c), float3(0.2126, 0.7152, 0.0722));
        }

        half4 main(float2 fragCoord) {
            half4 baseColor = backdrop.eval(fragCoord);
            if (uLensAlpha <= 0.002) {
                return baseColor;
            }

            float d = sceneSdf(fragCoord);
            float shadowDist = sceneSdf(fragCoord - float2(0.0, 5.0));
            float shadowMask = exp(-max(shadowDist, 0.0) * 0.09) * 0.22 * uLensAlpha;

            float aaEdge = 1.0 - smoothstep(-0.75, 0.85, d);
            if (aaEdge <= 0.001) {
                return half4(baseColor.rgb * half(1.0 - shadowMask), max(baseColor.a, half(shadowMask * 0.5)));
            }

            float bevel = max(uBevelWidth, 4.0);
            float edgeT = clamp(1.0 + d / bevel, 0.0, 1.0);

            float domeSlope = pow(edgeT, 1.85);
            float2 n2d = sdfNormal(fragCoord);
            float nz = sqrt(max(1.0 - domeSlope * domeSlope * 0.88, 0.08));
            float3 N = normalize(float3(n2d * domeSlope, nz));

            float3 V = float3(0.0, 0.0, 1.0);
            float fresnel = pow(1.0 - clamp(dot(N, V), 0.0, 1.0), 2.6);

            float2 centerPull = (fragCoord - uLensCenter) * (-0.035 * (1.0 - edgeT));
            float2 rimShift = -n2d * (domeSlope * uRefractionPx);

            float disp = uDispersion * domeSlope;
            float2 uvR = clamp(fragCoord + centerPull + rimShift * (1.0 - disp), float2(0.0), uResolution - float2(1.0));
            float2 uvG = clamp(fragCoord + centerPull + rimShift,                float2(0.0), uResolution - float2(1.0));
            float2 uvB = clamp(fragCoord + centerPull + rimShift * (1.0 + disp), float2(0.0), uResolution - float2(1.0));

            half4 sR = backdrop.eval(uvR);
            half4 sG = backdrop.eval(uvG);
            half4 sB = backdrop.eval(uvB);
            half3 refracted = half3(sR.r, sG.g, sB.b);

            float bgLuma = luma(refracted);
            half3 glassTint = mix(half3(0.14, 0.17, 0.24), half3(0.96, 0.98, 1.0), half(smoothstep(0.18, 0.78, bgLuma)));
            float tintMix = mix(0.32, 0.18, smoothstep(0.2, 0.8, bgLuma));
            half3 glassColor = mix(refracted, glassTint, half(tintMix));

            // Dual-diagonal specular rim highlights + edge darkening band (iOS 27 upgrade)
            float rimBand = smoothstep(0.56, 0.99, edgeT);
            float diagTopLeft = max(dot(n2d, normalize(float2(-0.7071, -0.7071))), 0.0);
            float diagBotRight = max(dot(n2d, normalize(float2(0.7071, 0.7071))), 0.0);
            float specularRim = rimBand * (pow(diagTopLeft, 2.0) * 0.85 + pow(diagBotRight, 2.4) * 0.52);

            float caustic = smoothstep(0.45, 0.78, edgeT) * (1.0 - smoothstep(0.78, 0.98, edgeT)) * 0.18;
            float touchDist = length(fragCoord - uTouchPos);
            float touchGlow = exp(-touchDist * 0.022) * 0.25 * uPressIntensity;

            float specScale = mix(1.05, 0.75, smoothstep(0.55, 0.95, bgLuma));
            half3 highlight = half3(1.0, 1.0, 1.0) * half((fresnel * 0.45 + specularRim + caustic + touchGlow) * specScale);

            float mask = aaEdge * uLensAlpha;
            // Ensure lens glass itself has crisp optical alpha even over transparent keyboard gaps
            half outAlpha = mix(baseColor.a, max(baseColor.a, half(0.78)), half(mask));
            half3 finalGlass = clamp(glassColor * outAlpha + highlight * half(outAlpha), half3(0.0), half3(1.0));
            half3 outRgb = mix(baseColor.rgb * half(1.0 - shadowMask), finalGlass, half(mask));
            return half4(outRgb, outAlpha);
        }
    """

    fun create(): RuntimeShader = RuntimeShader(AGSL_SOURCE)
}
