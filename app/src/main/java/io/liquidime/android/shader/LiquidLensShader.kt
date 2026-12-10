package io.liquidime.android.shader

import android.graphics.RuntimeShader

/**
 * True Liquid Glass AGSL RuntimeShader (Android 13+ / API 33+).
 *
 * Inspired by iOS 26 `_UILiquidLensView` + `CASDFLayer`:
 * 1. Superellipse (Squircle) SDF with anisotropic volume-preserving Squash & Stretch.
 * 2. Polynomial smooth union (`smin`) for organic liquid fusion between adjacent glass lenses.
 * 3. Virtual 3D convex bevel normal derived analytically from the SDF gradient near the rim.
 * 4. Snell's-law inspired thick-glass refraction (crystal-clear center, curved rim bending).
 * 5. Physical RGB Chromatic Aberration (dispersive rainbow fringing along the curved bevel).
 * 6. Fresnel grazing highlight + dual-diagonal specular rim sheen (top-left & bottom-right).
 * 7. Adaptive backdrop luminance (smoky glass over dark content, luminous clear glass over light).
 * 8. Touch-point radial specular glow.
 */
object LiquidLensShader {

    const val AGSL_SOURCE: String = """
        uniform shader backdrop;
        uniform float2 uResolution;

        // Primary active lens (px)
        uniform float2 uLensCenter;
        uniform float2 uLensHalfSize;
        uniform float  uSquircleExp;    // ~4.2 for Apple-style continuous squircle
        uniform float  uBevelWidth;     // px width of curved 3D glass rim (e.g. 22.0)
        uniform float  uLensAlpha;      // 0..1 visibility envelope (spring-driven)

        // Volume-preserving Squash & Stretch along motion axis
        uniform float2 uStretchAxis;    // normalized motion vector
        uniform float  uStretch;        // >= 1.0 along axis, 1/uStretch perpendicular

        // Optional secondary glass pill for CASDFLayer-style smoothUnion (smin) liquid fusion
        uniform float2 uMergeCenter;
        uniform float2 uMergeHalfSize;
        uniform float  uMergeSmoothK;   // 0.0 disables secondary pill; e.g. 26.0 enables liquid bridge

        // Interactive press glow & optical tuning
        uniform float2 uTouchPos;
        uniform float  uPressIntensity; // 0..1
        uniform float  uRefractionPx;   // max rim refraction displacement in px (e.g. 26.0)
        uniform float  uDispersion;     // RGB chromatic aberration strength (e.g. 0.22)

        // Continuous superellipse (squircle) signed distance approximation in px
        float sdSquircle(float2 p, float2 b, float n) {
            float2 safeB = max(b, float2(1.0));
            float2 q = abs(p) / safeB;
            float lp = pow(pow(q.x, n) + pow(q.y, n), 1.0 / n);
            // Scale back to approximate Euclidean pixel distance for uniform bevel width
            float minDim = min(safeB.x, safeB.y);
            return (lp - 1.0) * minDim;
        }

        // Polynomial smooth minimum (Inigo Quilez) for liquid SDF merging
        float smin(float a, float b, float k) {
            if (k <= 0.001) return min(a, b);
            float h = clamp(0.5 + 0.5 * (b - a) / k, 0.0, 1.0);
            return mix(b, a, h) - k * h * (1.0 - h);
        }

        // Transforms world pixel coord into the primary lens's volume-preserving squashed local space
        float2 toSquashedLocal(float2 fragCoord) {
            float2 d = fragCoord - uLensCenter;
            float2 ax = uStretchAxis;
            float2 perp = float2(-ax.y, ax.x);
            float along = dot(d, ax);
            float across = dot(d, perp);
            // Inverse scale: stretching shape by uStretch along ax means dividing sample coord by uStretch
            float invS = 1.0 / max(uStretch, 0.5);
            float2 localScaled = ax * (along * invS) + perp * (across * uStretch);
            return localScaled;
        }

        // Combined SDF of the active Liquid Lens + optional nearby glass element
        float sceneSdf(float2 fragCoord) {
            float2 p1 = toSquashedLocal(fragCoord);
            float d1 = sdSquircle(p1, uLensHalfSize, uSquircleExp);
            if (uMergeSmoothK > 0.001 && uMergeHalfSize.x > 1.0) {
                float d2 = sdSquircle(fragCoord - uMergeCenter, uMergeHalfSize, uSquircleExp);
                return smin(d1, d2, uMergeSmoothK);
            }
            return d1;
        }

        // Analytical finite-difference 2D outward normal from SDF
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

            // Soft contact shadow directly beneath the lifted liquid lens
            float shadowDist = sceneSdf(fragCoord - float2(0.0, 6.0));
            float shadowMask = exp(-max(shadowDist, 0.0) * 0.085) * 0.28 * uLensAlpha;

            // Outside the lens: composite subtle drop shadow over backdrop
            float aaEdge = 1.0 - smoothstep(-0.75, 0.85, d);
            if (aaEdge <= 0.001) {
                return half4(baseColor.rgb * half(1.0 - shadowMask), baseColor.a);
            }

            // Inside the lens: compute virtual 3D convex dome profile
            // edgeT = 0 at flat clear center, 1 right at the outer glass rim
            float bevel = max(uBevelWidth, 4.0);
            float edgeT = clamp(1.0 + d / bevel, 0.0, 1.0);

            // Convex hemisphere slope: gentle near center, steep at rim (true lens curvature)
            float domeSlope = pow(edgeT, 1.85);
            float2 n2d = sdfNormal(fragCoord);
            float nz = sqrt(max(1.0 - domeSlope * domeSlope * 0.88, 0.08));
            float3 N = normalize(float3(n2d * domeSlope, nz));

            // View vector straight down (+Z); Snell's law refraction displacement
            float3 V = float3(0.0, 0.0, 1.0);
            float fresnel = pow(1.0 - clamp(dot(N, V), 0.0, 1.0), 2.8);

            // Center stays crisp (subtle magnifying pull), rim refracts strongly along 2D normal
            float2 centerPull = (fragCoord - uLensCenter) * (-0.035 * (1.0 - edgeT));
            float2 rimShift = -n2d * (domeSlope * uRefractionPx);

            // Physical RGB Chromatic Aberration (R bends less, B bends more -> rainbow bevel)
            float disp = uDispersion * domeSlope;
            float2 uvR = clamp(fragCoord + centerPull + rimShift * (1.0 - disp), float2(0.0), uResolution - float2(1.0));
            float2 uvG = clamp(fragCoord + centerPull + rimShift,                float2(0.0), uResolution - float2(1.0));
            float2 uvB = clamp(fragCoord + centerPull + rimShift * (1.0 + disp), float2(0.0), uResolution - float2(1.0));

            half r = backdrop.eval(uvR).r;
            half g = backdrop.eval(uvG).g;
            half b = backdrop.eval(uvB).b;
            half3 refracted = half3(r, g, b);

            // Micro-frost only along the thickest bevel curve while keeping center optically clear
            half3 blurSample = (
                backdrop.eval(clamp(uvG + float2(2.0, 0.0), float2(0.0), uResolution - float2(1.0))).rgb +
                backdrop.eval(clamp(uvG - float2(2.0, 0.0), float2(0.0), uResolution - float2(1.0))).rgb +
                backdrop.eval(clamp(uvG + float2(0.0, 2.0), float2(0.0), uResolution - float2(1.0))).rgb +
                backdrop.eval(clamp(uvG - float2(0.0, 2.0), float2(0.0), uResolution - float2(1.0))).rgb
            ) * half(0.25);
            refracted = mix(refracted, blurSample, half(edgeT * 0.28));

            // Adaptive background luminance:
            // Dark backdrop -> smoky tinted glass; Light backdrop -> crystal-clear luminous glass
            float bgLuma = luma(refracted);
            half3 glassTint = mix(half3(0.08, 0.10, 0.14), half3(0.96, 0.98, 1.0), half(smoothstep(0.18, 0.78, bgLuma)));
            float tintMix = mix(0.22, 0.12, smoothstep(0.2, 0.8, bgLuma));
            half3 glassColor = mix(refracted, glassTint, half(tintMix));

            // Dual-diagonal specular rim highlights (top-left primary + bottom-right counter-sheen)
            float rimBand = smoothstep(0.58, 0.99, edgeT);
            float diagTopLeft = max(dot(n2d, normalize(float2(-0.7071, -0.7071))), 0.0);
            float diagBotRight = max(dot(n2d, normalize(float2(0.7071, 0.7071))), 0.0);
            float specularRim = rimBand * (pow(diagTopLeft, 2.2) * 0.78 + pow(diagBotRight, 2.6) * 0.48);

            // Subtle inner caustic ring just inside the bevel
            float caustic = smoothstep(0.45, 0.78, edgeT) * (1.0 - smoothstep(0.78, 0.98, edgeT)) * 0.16;

            // Touch-point diffused radial glow
            float touchDist = length(fragCoord - uTouchPos);
            float touchGlow = exp(-touchDist * 0.022) * 0.22 * uPressIntensity;

            // Combine optical speculars (attenuated gently on very bright backgrounds to avoid clipping)
            float specScale = mix(1.05, 0.72, smoothstep(0.55, 0.95, bgLuma));
            half3 highlight = half3(1.0, 1.0, 1.0) * half((fresnel * 0.42 + specularRim + caustic + touchGlow) * specScale);

            half3 finalGlass = clamp(glassColor + highlight, half3(0.0), half3(1.0));
            float mask = aaEdge * uLensAlpha;
            half3 outRgb = mix(baseColor.rgb * half(1.0 - shadowMask), finalGlass, half(mask));
            return half4(outRgb, baseColor.a);
        }
    """

    fun create(): RuntimeShader = RuntimeShader(AGSL_SOURCE)
}
