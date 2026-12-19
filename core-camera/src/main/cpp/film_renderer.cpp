#include "film_renderer.h"
#include "gl_debayer.h"

#include <android/log.h>
#include <algorithm>
#include <cmath>
#include <cstring>

#define TAG "FilmRenderer"
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, TAG, __VA_ARGS__)
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, TAG, __VA_ARGS__)

namespace {

const char* kQuadVs = R"(#version 300 es
uniform int uFlipY;
uniform int uRotDeg;
uniform vec4 uTexRange;   // xMin, xMax, yMin, yMax
uniform vec4 uStabParams; // shiftX, shiftY, rollRad, cropScale
out vec2 vUv;
out vec2 vScreenUv;
void main() {
    vec2 pos;
    if (gl_VertexID == 0) pos = vec2(-1.0, -1.0);
    else if (gl_VertexID == 1) pos = vec2(3.0, -1.0);
    else pos = vec2(-1.0, 3.0);
    gl_Position = vec4(pos, 0.0, 1.0);
    vec2 uv = pos * 0.5 + 0.5;
    if (uFlipY == 1) uv.y = 1.0 - uv.y;
    vScreenUv = uv;
    vec2 baseUv = uv;
    if (uStabParams.w > 1.001) {
        vec2 centered = baseUv - vec2(0.5);
        float c = cos(uStabParams.z);
        float s = sin(uStabParams.z);
        vec2 rot = vec2(centered.x * c - centered.y * s,
                        centered.x * s + centered.y * c);
        baseUv = clamp(rot / uStabParams.w + vec2(0.5) + uStabParams.xy, vec2(0.0), vec2(1.0));
    }
    vec2 zUv = vec2(mix(uTexRange.x, uTexRange.y, baseUv.x),
                    mix(uTexRange.z, uTexRange.w, baseUv.y));
    if (uRotDeg == 90) {
        vUv = vec2(zUv.y, 1.0 - zUv.x);
    } else if (uRotDeg == 180) {
        vUv = vec2(1.0 - zUv.x, 1.0 - zUv.y);
    } else if (uRotDeg == 270) {
        vUv = vec2(1.0 - zUv.y, zUv.x);
    } else {
        vUv = zUv;
    }
}
)";

// 16x16 grid vertex shader for the final composite pass: maps screen coordinates into native
// sensor UV space FIRST (so portrait viewfinder and landscape MP4 encoder share identical
// physical axes), then evaluates per-row rolling-shutter un-skew + aspect-corrected rigid
// Euclidean rotation without diagonal shear or black borders.
const char* kCompositeMeshVs = R"(#version 300 es
layout(location = 0) in vec2 aPos;
uniform int uFlipY;
uniform int uRotDeg;
uniform vec4 uTexRange;    // xMin, xMax, yMin, yMax
uniform int uStabEnabled;
uniform float uSensorAspect;
uniform vec4 uRowStab[17]; // [shiftU, shiftV, rollRad, cropScale] per native sensor row (v = 0..1)
out vec2 vUv;
out vec2 vScreenUv;
void main() {
    gl_Position = vec4(aPos, 0.0, 1.0);
    vec2 uv = aPos * 0.5 + 0.5;
    if (uFlipY == 1) uv.y = 1.0 - uv.y;
    vScreenUv = uv;

    vec2 zUv = vec2(mix(uTexRange.x, uTexRange.y, uv.x),
                    mix(uTexRange.z, uTexRange.w, uv.y));
    vec2 sUv;
    if (uRotDeg == 90) {
        sUv = vec2(zUv.y, 1.0 - zUv.x);
    } else if (uRotDeg == 180) {
        sUv = vec2(1.0 - zUv.x, 1.0 - zUv.y);
    } else if (uRotDeg == 270) {
        sUv = vec2(1.0 - zUv.y, zUv.x);
    } else {
        sUv = zUv;
    }

    if (uStabEnabled == 1) {
        float rowF = clamp(sUv.y, 0.0, 1.0) * 16.0;
        int r0 = int(floor(rowF));
        int r1 = min(r0 + 1, 16);
        float rf = rowF - float(r0);
        vec4 st = mix(uRowStab[r0], uRowStab[r1], rf);

        vec2 c = sUv - vec2(0.5);
        c.x *= uSensorAspect;
        float cs = cos(st.z);
        float sn = sin(st.z);
        vec2 rot = vec2(c.x * cs - c.y * sn,
                        c.x * sn + c.y * cs);
        rot.x /= uSensorAspect;
        vUv = clamp(rot / st.w + vec2(0.5) + st.xy, vec2(0.0), vec2(1.0));
    } else {
        vUv = sUv;
    }
}
)";

// Pass 1: Edge-directed bilinear Bayer debayer + hot pixel suppression + lens shading + WB + IDT.
const char* kDebayerFs = R"(#version 300 es
precision highp float;
precision highp usampler2D;

in vec2 vUv;
out vec4 fragColor;

uniform usampler2D uRawTex;
uniform sampler2D uShadingMap;
uniform ivec2 uRawSize;
uniform int uCfa;       // 0=RGGB, 1=GRBG, 2=GBRG, 3=BGGR
uniform float uBlack;
uniform float uWhite;
uniform vec3 uWbGain;
uniform vec3 uClipNorm;
uniform mat3 uColorMat;
uniform int uShading;
uniform int uHotPixel;
uniform float uDenoise;
uniform float uOutInvScale; // 1.0 if RGBA16F, 0.25 if RGBA8 fallback

float sampleNorm(ivec2 p) {
    ivec2 c = clamp(p, ivec2(0), uRawSize - ivec2(1));
    uint rawVal = texelFetch(uRawTex, c, 0).r;
    return clamp((float(rawVal) - uBlack) / max(uWhite - uBlack, 1.0), 0.0, 1.0);
}

// Layer 1: Sensor-space highlight reconstruction relative to the effective per-channel
// hardware clip ceiling (uClipNorm). Reconstructs clipped channels before the color matrix
// so green-first saturation (hard rail or CMOS soft knee) cannot turn highlights purple.
vec3 reconstructHighlights(vec3 rawRgb, vec3 effGain, vec3 clipNorm) {
    vec3 safeClip = max(clipNorm, vec3(0.05));
    vec3 rel = clamp(rawRgb / safeClip, 0.0, 1.0);
    vec3 wbRgb = rawRgb * effGain;

    vec3 clipMask = smoothstep(vec3(0.72), vec3(0.90), rel);
    float maxClip = max(clipMask.r, max(clipMask.g, clipMask.b));
    if (maxClip <= 0.0001) {
        return wbRgb;
    }

    vec3 inv = 1.0 - clipMask;
    // Quadratic unclipped weighting prevents partially-clipping green from dragging
    // the reconstructed highlight estimate downward.
    vec3 uWeight = inv * inv;
    float uSum = uWeight.r + uWeight.g + uWeight.b;
    float maxCh = max(wbRgb.r, max(wbRgb.g, wbRgb.b));
    float unclippedEst = (uSum > 1e-4) ? (dot(wbRgb, uWeight) / uSum) : maxCh;
    // Smoothly converge to neutral maxCh as 2 or 3 channels saturate.
    float multiClip = 1.0 - smoothstep(0.15, 1.65, uSum);
    float target = mix(unclippedEst, maxCh, multiClip);
    float minRB = min(wbRgb.r, wbRgb.b);
    float gTarget = (clipMask.g > 0.0) ? max(target, minRB) : target;

    vec3 rec = vec3(
        mix(wbRgb.r, max(wbRgb.r, target),  clipMask.r),
        mix(wbRgb.g, max(wbRgb.g, gTarget), clipMask.g),
        mix(wbRgb.b, max(wbRgb.b, target),  clipMask.b)
    );
    float allHi = smoothstep(0.76, 0.92, min(rel.r, min(rel.g, rel.b)));
    if (allHi > 0.0001) {
        float peak = max(rec.r, max(rec.g, rec.b));
        rec = mix(rec, vec3(peak), allHi);
    }
    return rec;
}

// Layer 2: Post-matrix highlight magenta safety net. Catches residual purple/magenta
// from unmodeled CMOS analog soft knees or undetected lower clip ceilings while leaving
// midtones, warm lamps, blue skies, and genuine magenta flowers/neon untouched.
vec3 suppressHighlightMagenta(vec3 srgb, vec3 rawRgb, vec3 effGain, vec3 clipNorm) {
    vec3 safeClip = max(clipNorm, vec3(0.05));
    vec3 rel = clamp(rawRgb / safeClip, 0.0, 1.0);
    float minRB = min(srgb.r, srgb.b);
    if (minRB <= srgb.g || rel.g <= 0.55) {
        return srgb;
    }
    float whiteCeil = min(effGain.r * safeClip.r, min(effGain.g * safeClip.g, effGain.b * safeClip.b));
    float maxS = max(srgb.r, max(srgb.g, srgb.b));
    float gHi = smoothstep(0.55, 0.76, rel.g);
    float lumHi = smoothstep(0.75 * whiteCeil, 1.15 * whiteCeil, maxS);
    float magFix = gHi * lumHi;
    if (magFix <= 0.0001) {
        return srgb;
    }
    float luma = dot(srgb, vec3(0.2126, 0.7152, 0.0722));
    float neutralHi = max(luma, 0.5 * (maxS + minRB));
    return mix(srgb, vec3(neutralHi), magFix);
}

// Same-channel 2-pixel-offset hot pixel suppression and CFA-safe edge-preserving pre-denoise.
// Keeps R/G/B strictly separated so Green pixels never bleed into Red/Blue channels.
float cleanSample(ivec2 p, float c) {
    if (uHotPixel == 0 && uDenoise <= 0.001) return c;
    float s0 = sampleNorm(p + ivec2(-2, 0));
    float s1 = sampleNorm(p + ivec2( 2, 0));
    float s2 = sampleNorm(p + ivec2( 0,-2));
    float s3 = sampleNorm(p + ivec2( 0, 2));
    if (uHotPixel != 0 || uDenoise > 0.001) {
        float mx = max(max(s0, s1), max(s2, s3));
        float mn = min(min(s0, s1), min(s2, s3));
        if (uHotPixel != 0) {
            c = min(c, max(mx * 1.85, 0.02));
        } else {
            // Soft impulse clamp suppresses isolated high-ISO RAW salt-and-pepper outliers.
            float tol = mix(0.06, 0.025, clamp(uDenoise, 0.0, 1.0));
            c = clamp(c, mn - tol, mx + tol);
        }
    }
    if (uDenoise > 0.001) {
        float k = clamp(uDenoise, 0.0, 1.0);
        float sigma = mix(0.014, 0.052, k) * (0.45 + sqrt(max(c, 0.003)) * 1.45);
        float inv2Sig2 = 0.5 / max(sigma * sigma, 1e-6);
        float wSum = 1.0;
        float acc = c;
        float d0 = s0 - c; float w0 = exp(-d0 * d0 * inv2Sig2); acc += s0 * w0; wSum += w0;
        float d1 = s1 - c; float w1 = exp(-d1 * d1 * inv2Sig2); acc += s1 * w1; wSum += w1;
        float d2 = s2 - c; float w2 = exp(-d2 * d2 * inv2Sig2); acc += s2 * w2; wSum += w2;
        float d3 = s3 - c; float w3 = exp(-d3 * d3 * inv2Sig2); acc += s3 * w3; wSum += w3;
        c = mix(c, acc / wSum, clamp(k * 0.65, 0.0, 0.65));
    }
    return c;
}

// Fast same-channel 2-tap impulse clean for adjacent Bayer neighbors so noisy R/G/B
// photosites don't inject zipper color speckle during interpolation.
float cleanNeighbor(ivec2 p) {
    float c = sampleNorm(p);
    if (uDenoise <= 0.001) return c;
    float k = clamp(uDenoise, 0.0, 1.0);
    float a = sampleNorm(p + ivec2(-2, 0));
    float b = sampleNorm(p + ivec2( 2, 0));
    float sigma = mix(0.014, 0.050, k) * (0.45 + sqrt(max(c, 0.003)) * 1.45);
    float inv2Sig2 = 0.5 / max(sigma * sigma, 1e-6);
    float da = a - c; float wa = exp(-da * da * inv2Sig2);
    float db = b - c; float wb = exp(-db * db * inv2Sig2);
    float avg = (c + a * wa + b * wb) / (1.0 + wa + wb);
    return mix(c, avg, k * 0.55);
}

void main() {
    ivec2 p = clamp(ivec2(vUv * vec2(uRawSize)), ivec2(0), uRawSize - ivec2(1));
    int rx = uCfa & 1;
    int ry = (uCfa >> 1) & 1;
    int px = p.x & 1;
    int py = p.y & 1;

    float C  = cleanSample(p, sampleNorm(p));
    float L  = cleanNeighbor(p + ivec2(-1,  0));
    float R  = cleanNeighbor(p + ivec2( 1,  0));
    float U  = cleanNeighbor(p + ivec2( 0, -1));
    float D  = cleanNeighbor(p + ivec2( 0,  1));
    float UL = sampleNorm(p + ivec2(-1, -1));
    float UR = sampleNorm(p + ivec2( 1, -1));
    float DL = sampleNorm(p + ivec2(-1,  1));
    float DR = sampleNorm(p + ivec2( 1,  1));

    // Edge-directed green at R/B sites prevents zipper artifacts cleanly.
    float dh = abs(L - R);
    float dv = abs(U - D);
    float edgeG = (dh < dv * 0.9) ? (0.5 * (L + R))
                : ((dv < dh * 0.9) ? (0.5 * (U + D))
                                   : (0.25 * (L + R + U + D)));

    vec3 rgb;
    if (px == rx && py == ry) {
        rgb = vec3(C, edgeG, 0.25 * (UL + UR + DL + DR));
    } else if (px == (1 - rx) && py == (1 - ry)) {
        rgb = vec3(0.25 * (UL + UR + DL + DR), edgeG, C);
    } else if (py == ry) {
        rgb = vec3(0.5 * (L + R), C, 0.5 * (U + D));
    } else {
        rgb = vec3(0.5 * (U + D), C, 0.5 * (L + R));
    }

    vec3 rawRgb = clamp(rgb, 0.0, 1.0);
    vec3 shading = (uShading == 1) ? max(texture(uShadingMap, vUv).rgb, vec3(0.001)) : vec3(1.0);
    vec3 effGain = shading * max(uWbGain, vec3(0.001));
    rgb = reconstructHighlights(rawRgb, effGain, uClipNorm);
    rgb = max(uColorMat * rgb, vec3(0.0));
    rgb = suppressHighlightMagenta(rgb, rawRgb, effGain, uClipNorm);
    fragColor = vec4(rgb * uOutInvScale, 1.0);
}
)";

// Pass 1B (Standard YUV420 fallback): full-range JFIF/BT.601 YUV -> sRGB -> exact inverse sRGB
// linear light + optional user white-balance warmth bias -> linearFbo_.
const char* kYuvLinearFs = R"(#version 300 es
precision highp float;

in vec2 vUv;
out vec4 fragColor;

uniform sampler2D uYTex;
uniform sampler2D uUTex;
uniform sampler2D uVTex;
uniform vec3 uWbGain;
uniform float uOutInvScale;

vec3 srgbToLinear(vec3 c) {
    vec3 lo = c / 12.92;
    vec3 hi = pow((c + 0.055) / 1.055, vec3(2.4));
    return mix(lo, hi, step(vec3(0.04045), c));
}

void main() {
    float y = texture(uYTex, vUv).r;
    float u = texture(uUTex, vUv).r - 0.5;
    float v = texture(uVTex, vUv).r - 0.5;
    vec3 srgb = clamp(vec3(
        y + 1.402 * v,
        y - 0.344136 * u - 0.714136 * v,
        y + 1.772 * u
    ), 0.0, 1.0);
    vec3 lin = srgbToLinear(srgb) * max(uWbGain, vec3(0.001));
    fragColor = vec4(max(lin, vec3(0.0)) * uOutInvScale, 1.0);
}
)";

// Auto-key reduction pass: averages 4x4 grid inside each cell of a 16x12 FBO
// and packs 16-bit normalized luminance into RG of RGBA8 (range 0..8.0 linear).
const char* kKeyFs = R"(#version 300 es
precision highp float;

in vec2 vUv;
out vec4 fragColor;

uniform sampler2D uLinearTex;
uniform float uLinearScale;
uniform vec2 uCellSize; // (1/16, 1/12)

void main() {
    float sum = 0.0;
    vec2 base = vUv - 0.5 * uCellSize;
    for (int j = 0; j < 4; ++j) {
        for (int i = 0; i < 4; ++i) {
            vec2 off = vec2((float(i) + 0.5) * 0.25, (float(j) + 0.5) * 0.25) * uCellSize;
            vec3 c = texture(uLinearTex, clamp(base + off, vec2(0.0), vec2(1.0))).rgb * uLinearScale;
            sum += dot(c, vec3(0.2126, 0.7152, 0.0722));
        }
    }
    float meanLuma = sum / 16.0;
    float norm16 = clamp(meanLuma / 8.0, 0.0, 0.99998);
    float scaled = norm16 * 255.0;
    float hi = floor(scaled) / 255.0;
    float lo = fract(scaled);
    fragColor = vec4(hi, lo, 0.0, 1.0);
}
)";

// Halation extract pass at quarter resolution: extracts bright specular excess above threshold.
const char* kHalExtractFs = R"(#version 300 es
precision highp float;

in vec2 vUv;
out vec4 fragColor;

uniform sampler2D uLinearTex;
uniform float uLinearScale;
uniform float uFilmScale;
uniform float uVignette;
uniform float uHalThr;
uniform vec2 uTexelSize;

void main() {
    vec2 d = vUv * 2.0 - 1.0;
    float vig = max(0.0, 1.0 - uVignette * dot(d, d));

    // 4-tap box read so small specular pinpoints are never missed at 1/4 res.
    vec2 o = uTexelSize * 1.0;
    vec3 c0 = texture(uLinearTex, vUv + vec2(-o.x, -o.y)).rgb;
    vec3 c1 = texture(uLinearTex, vUv + vec2( o.x, -o.y)).rgb;
    vec3 c2 = texture(uLinearTex, vUv + vec2(-o.x,  o.y)).rgb;
    vec3 c3 = texture(uLinearTex, vUv + vec2( o.x,  o.y)).rgb;
    vec3 rgb = 0.25 * (c0 + c1 + c2 + c3) * uLinearScale * uFilmScale * vig;

    float luma = dot(rgb, vec3(0.2126, 0.7152, 0.0722));
    float excess = max(luma - uHalThr, 0.0);
    fragColor = vec4(excess / max(uLinearScale, 1.0), 0.0, 0.0, 1.0);
}
)";

// Clean separable 9-tap Gaussian blur for halation glow.
const char* kBlurFs = R"(#version 300 es
precision highp float;

in vec2 vUv;
out vec4 fragColor;

uniform sampler2D uSrcTex;
uniform vec2 uDir; // (stepX, 0) or (0, stepY)

void main() {
    const float w[5] = float[5](0.2270270, 0.1945946, 0.1216216, 0.0540541, 0.0162162);
    float acc = texture(uSrcTex, vUv).r * w[0];
    for (int i = 1; i < 5; ++i) {
        vec2 off = uDir * float(i);
        acc += texture(uSrcTex, clamp(vUv + off, vec2(0.0), vec2(1.0))).r * w[i];
        acc += texture(uSrcTex, clamp(vUv - off, vec2(0.0), vec2(1.0))).r * w[i];
    }
    fragColor = vec4(acc, 0.0, 0.0, 1.0);
}
)";

// Pass 3: M-Film composite or Pro Log composite + LUT + correlated grain + viewfinder scopes.
const char* kCompositeFs = R"(#version 300 es
precision highp float;
precision mediump sampler3D;

in vec2 vUv;
in vec2 vScreenUv;
out vec4 fragColor;

uniform sampler2D uLinearTex;
uniform sampler2D uHalTex;
uniform sampler3D uLut;
uniform sampler2D uChromaPyrTex;

uniform float uLinearScale;
uniform vec2 uLinearTexel;
uniform vec2 uOutRes;
uniform float uDigitalZoom;
uniform int uUseBicubic;
uniform float uSharpen;
uniform float uDenoise;
uniform float uChromaStrength;
uniform float uShotS;
uniform float uReadO;

uniform int uFilmEnabled;
uniform float uFilmScale;
uniform float uVignette;
uniform float uHalStrength;
uniform float uHalThr;
uniform vec3 uHalTint;
uniform float uHalInvScale;

uniform int uMono;
uniform vec3 uMonoMix;

uniform int uLutEnabled;
uniform float uLutSize;
uniform float uLutStrength;

uniform float uGrain;
uniform float uGrainSize;
uniform float uFrameSeed;

uniform int uLogProfile;
uniform int uScopes;
uniform int uFalseColor;
uniform int uZebras;
uniform float uZebraHi;
uniform int uPeaking;
uniform float uPeakGain;

float log10f(float x) {
    return log(max(x, 1e-6)) * 0.4342944819;
}

vec3 cineFlat(vec3 x) {
    vec3 v = max(x, vec3(0.0));
    return (log(vec3(1.0) + v * 120.0) / log(121.0)) * 0.92 + 0.04;
}

vec3 cineStd(vec3 x) {
    vec3 v = max(x, vec3(0.0));
    return pow(v / (v + vec3(0.55)), vec3(1.0 / 2.2)) * 1.15;
}

vec3 rec709(vec3 x) {
    vec3 v = clamp(x, 0.0, 1.0);
    return mix(v * 4.5, 1.099 * pow(v, vec3(0.45)) - 0.099, step(vec3(0.018), v));
}

vec3 acesCct(vec3 x) {
    vec3 v = max(x, vec3(0.0));
    vec3 lin = 10.5402377416545 * v + 0.0729055341958355;
    vec3 lg  = (log(max(v, vec3(1e-6))) / log(2.0) + 9.72) / 17.52;
    return clamp(mix(lin, lg, step(vec3(0.0078125), v)), 0.0, 1.0);
}

vec3 applyProLog(vec3 rgb) {
    if (uLogProfile == 0) return cineFlat(rgb);
    if (uLogProfile == 1) return cineStd(rgb);
    if (uLogProfile == 2) return rec709(rgb);
    return acesCct(rgb);
}

vec3 falseColorLut(float y) {
    if (y < 0.05) return vec3(0.35, 0.0, 0.55);
    if (y < 0.18) return vec3(0.0,  0.25, 0.85);
    if (y < 0.35) return vec3(0.0,  0.75, 0.75);
    if (y < 0.45) return vec3(0.0,  0.80, 0.15);
    if (y < 0.55) return vec3(0.85, 0.15, 0.75);
    if (y < 0.75) return vec3(0.75, 0.75, 0.75);
    if (y < 0.90) return vec3(0.95, 0.85, 0.0);
    return vec3(0.95, 0.05, 0.05);
}

// Fast 2D -> 1D hash for organic film grain
float hash21(vec2 p) {
    vec3 p3 = fract(vec3(p.xyx) * 0.1031);
    p3 += dot(p3, p3.yzx + 33.33);
    return fract((p3.x + p3.y) * p3.z);
}

// Correlated clumped noise mimicking M-Film GRAIN_TAP multi-tap spatial correlation.
float smoothClumpNoise(vec2 p) {
    vec2 i = floor(p);
    vec2 f = fract(p);
    vec2 u = f * f * (3.0 - 2.0 * f);
    float a = hash21(i);
    float b = hash21(i + vec2(1.0, 0.0));
    float c = hash21(i + vec2(0.0, 1.0));
    float d = hash21(i + vec2(1.0, 1.0));
    return mix(mix(a, b, u.x), mix(c, d, u.x), u.y);
}

float organicGrainSample(vec2 px, float gSize, float seed) {
    vec2 gPos = px / max(gSize, 0.55) + vec2(seed * 37.0, seed * 91.0);
    float n1 = smoothClumpNoise(gPos) - 0.5;
    float n2 = smoothClumpNoise(gPos * 2.13 + vec2(19.3, 7.1)) - 0.5;
    // Normalized triangular-like zero-mean distribution around [-0.5..+0.5]
    return n1 * 0.65 + n2 * 0.35;
}

// Fast 9-tap hardware-bilinear Catmull-Rom bicubic sampler for crisp digital zoom
// (eliminates soft/blocky GL_LINEAR pixel stretching at 2x 46mm and pinch zoom) with
// gentle local neighborhood clamping to prevent specular ringing halos.
vec3 sampleLinearBicubic(vec2 uv) {
    if (uUseBicubic == 0) {
        return texture(uLinearTex, uv).rgb * uLinearScale;
    }
    vec2 texSize = 1.0 / max(uLinearTexel, vec2(1e-6));
    vec2 samplePos = uv * texSize;
    vec2 texPos1 = floor(samplePos - 0.5) + 0.5;
    vec2 f = samplePos - texPos1;
    vec2 f2 = f * f;
    vec2 f3 = f2 * f;

    vec2 w0 = f2 - 0.5 * (f3 + f);
    vec2 w1 = 1.5 * f3 - 2.5 * f2 + 1.0;
    vec2 w3 = 0.5 * (f3 - f2);
    vec2 w2 = 1.0 - w0 - w1 - w3;

    vec2 w12 = w1 + w2;
    vec2 offset12 = w2 / max(w12, vec2(1e-5));

    vec2 t0  = clamp((texPos1 - 1.0) * uLinearTexel, vec2(0.0), vec2(1.0));
    vec2 t12 = clamp((texPos1 + offset12) * uLinearTexel, vec2(0.0), vec2(1.0));
    vec2 t3  = clamp((texPos1 + 2.0) * uLinearTexel, vec2(0.0), vec2(1.0));

    vec3 c00 = texture(uLinearTex, vec2(t0.x,  t0.y)).rgb;
    vec3 c10 = texture(uLinearTex, vec2(t12.x, t0.y)).rgb;
    vec3 c20 = texture(uLinearTex, vec2(t3.x,  t0.y)).rgb;

    vec3 c01 = texture(uLinearTex, vec2(t0.x,  t12.y)).rgb;
    vec3 c11 = texture(uLinearTex, vec2(t12.x, t12.y)).rgb;
    vec3 c21 = texture(uLinearTex, vec2(t3.x,  t12.y)).rgb;

    vec3 c02 = texture(uLinearTex, vec2(t0.x,  t3.y)).rgb;
    vec3 c12 = texture(uLinearTex, vec2(t12.x, t3.y)).rgb;
    vec3 c22 = texture(uLinearTex, vec2(t3.x,  t3.y)).rgb;

    vec3 row0 = c00 * w0.x + c10 * w12.x + c20 * w3.x;
    vec3 row1 = c01 * w0.x + c11 * w12.x + c21 * w3.x;
    vec3 row2 = c02 * w0.x + c12 * w12.x + c22 * w3.x;
    vec3 res = row0 * w0.y + row1 * w12.y + row2 * w3.y;

    // Soft anti-ringing guard against local cross extrema so high-contrast edges stay clean.
    vec3 lo = min(c11, min(min(c10, c12), min(c01, c21)));
    vec3 hi = max(c11, max(max(c10, c12), max(c01, c21)));
    res = clamp(res, lo * 0.90, hi * 1.10);
    return max(res, vec3(0.0)) * uLinearScale;
}

// Calibrated filmic fine bilateral denoise in exposure-normalized linear RGB.
// Derives edge thresholds directly from physical sensor shot/read noise (uShotS, uReadO),
// keeping luminance micro-texture crisp while polishing fine residual 1-3px chroma speckle.
vec3 bilateralDenoiseLinear(vec3 centerRgb, vec2 uv, float lumaStrength, float chromaStrength,
                            float gainScale, float zoomFactor, float shotS, float readO) {
    float kL = clamp(lumaStrength, 0.0, 1.0);
    float kC = clamp(chromaStrength, 0.0, 1.0);
    float g = max(gainScale, 0.25);
    float z = max(zoomFactor, 1.0);
    float cLumaLin = max(dot(centerRgb, vec3(0.2126, 0.7152, 0.0722)), 0.0);
    vec3 scaledCenter = centerRgb * g;
    float cLuma = cLumaLin * g;
    vec3 cChroma = scaledCenter - vec3(cLuma);

    // Physical linear sensor noise std scaled into exposure-normalized space.
    float physSig = max(sqrt(max(shotS * cLumaLin + readO, 0.0)), 0.003);
    float zoomLumaGuard = mix(1.0, 0.78, clamp((z - 1.0) * 0.5, 0.0, 1.0));
    float sigLuma = physSig * g * mix(1.15, 2.35, kL) * zoomLumaGuard;
    float sigChroma = physSig * g * mix(3.2, 6.2, kC);
    float inv2L2 = 0.5 / max(sigLuma * sigLuma, 1e-6);
    float inv2C2 = 0.5 / max(sigChroma * sigChroma, 1e-6);
    // Shrink spatial step gently under digital zoom so magnified pixels don't smear into tiles.
    float stepMul = mix(1.0, 1.45, max(kL, kC * 0.75)) * mix(1.0, 1.0 / sqrt(z), 0.75);

    const vec2 offs[8] = vec2[8](
        vec2(-1.0,  0.0), vec2( 1.0,  0.0), vec2( 0.0, -1.0), vec2( 0.0,  1.0),
        vec2(-1.0, -1.0), vec2( 1.0, -1.0), vec2(-1.0,  1.0), vec2( 1.0,  1.0)
    );
    const float sw[8] = float[8](
        0.85, 0.85, 0.85, 0.85,
        0.55, 0.55, 0.55, 0.55
    );

    float lumaAcc = cLuma;
    float lumaW = 1.0;
    vec3 chromaAcc = cChroma;
    float chromaW = 1.0;

    for (int i = 0; i < 8; ++i) {
        vec2 nuv = clamp(uv + offs[i] * uLinearTexel * stepMul, vec2(0.0), vec2(1.0));
        vec3 nRgb = texture(uLinearTex, nuv).rgb * uLinearScale * g;
        float nLuma = dot(nRgb, vec3(0.2126, 0.7152, 0.0722));
        float dL = nLuma - cLuma;
        vec3 nChroma = nRgb - vec3(nLuma);
        vec3 dC = nChroma - cChroma;
        float wL = sw[i] * exp(-dL * dL * inv2L2);
        float wC = sw[i] * exp(-(dL * dL * inv2L2 * 0.25 + dot(dC, dC) * inv2C2));
        lumaAcc += nLuma * wL;
        lumaW += wL;
        chromaAcc += nChroma * wC;
        chromaW += wC;
    }

    float lumaBlend = (kL > 0.001) ? mix(0.18, 0.68, kL) : 0.0;
    float chromaBlend = (kC > 0.001) ? mix(0.48, 0.92, kC) : 0.0;
    float cleanLuma = mix(cLuma, lumaAcc / lumaW, lumaBlend);
    vec3 cleanChroma = mix(cChroma, chromaAcc / chromaW, chromaBlend);
    return max((vec3(cleanLuma) + cleanChroma) / g, vec3(0.0));
}

void main() {
    vec3 rgb = sampleLinearBicubic(vUv);

    float effGain = (uFilmEnabled == 1) ? max(uFilmScale, 0.25) : 1.0;

    // Stage 1: Multi-scale quarter-res luminance-guided chroma blotch removal.
    // Eradicates medium/low-frequency purple-green shadow mottle while leaving 100% of
    // full-resolution luminance detail untouched.
    if (uChromaStrength > 0.001) {
        float cLuma = max(dot(rgb, vec3(0.2126, 0.7152, 0.0722)), 0.0);
        vec3 cChroma = rgb - vec3(cLuma);
        vec3 pyrRgb = texture(uChromaPyrTex, vUv).rgb * uLinearScale;
        float pyrLuma = max(dot(pyrRgb, vec3(0.2126, 0.7152, 0.0722)), 0.0);
        vec3 pyrChroma = pyrRgb - vec3(pyrLuma);
        float baseNoise = max(sqrt(max(uShotS * cLuma + uReadO, 0.0)), 0.004);
        float edgeSigma = baseNoise * 4.5 + 0.024;
        float dL = cLuma - pyrLuma;
        float edgeGate = exp(-(dL * dL) / max(2.0 * edgeSigma * edgeSigma, 1e-5));
        float shadowFocus = mix(1.0, 0.72, smoothstep(0.18, 0.65, cLuma * effGain));
        float mixW = clamp(uChromaStrength * edgeGate * shadowFocus, 0.0, 0.94);
        rgb = max(vec3(cLuma) + mix(cChroma, pyrChroma, mixW), vec3(0.0));
    }

    // Stage 2: Calibrated fine bilateral polish (residual fine chroma speckle + subtle luma).
    if (uDenoise > 0.001 || uChromaStrength > 0.001) {
        rgb = bilateralDenoiseLinear(rgb, vUv, uDenoise, uChromaStrength,
                                     effGain, uDigitalZoom, uShotS, uReadO);
    }

    // Subtle zoom-adaptive micro-contrast recovery keeps 2x (46mm) crops crisp without haloing.
    float effSharpen = uSharpen + clamp((uDigitalZoom - 1.05) * 0.22, 0.0, 0.28);
    if (effSharpen > 0.001) {
        vec3 n = texture(uLinearTex, clamp(vUv + vec2(0.0, -uLinearTexel.y), vec2(0.0), vec2(1.0))).rgb * uLinearScale;
        vec3 s = texture(uLinearTex, clamp(vUv + vec2(0.0,  uLinearTexel.y), vec2(0.0), vec2(1.0))).rgb * uLinearScale;
        vec3 w = texture(uLinearTex, clamp(vUv + vec2(-uLinearTexel.x, 0.0), vec2(0.0), vec2(1.0))).rgb * uLinearScale;
        vec3 e = texture(uLinearTex, clamp(vUv + vec2( uLinearTexel.x, 0.0), vec2(0.0), vec2(1.0))).rgb * uLinearScale;
        vec3 blur = 0.25 * (n + s + w + e);
        vec3 detail = clamp((rgb - blur) * effSharpen, -rgb * 0.35, rgb * 0.45 + vec3(0.04));
        rgb = max(rgb + detail, vec3(0.0));
    }

    vec3 outc;
    if (uFilmEnabled == 1) {
        // Optional B&W filter mix prior to curve/LUT
        if (uMono == 1 && dot(uMonoMix, vec3(1.0)) > 0.001) {
            float m = dot(rgb, uMonoMix);
            rgb = vec3(m);
        }

        // Vignette (evaluated in output-frame UV so framing stays uniform under zoom) + Auto-Key & EV
        vec2 d = vScreenUv * 2.0 - 1.0;
        float vig = max(0.0, 1.0 - uVignette * dot(d, d));
        vec3 c = max(rgb, vec3(0.0)) * uFilmScale * vig;

        // Non-self-blooming halation (subtracts fraction of pixel's own excess)
        if (uHalStrength > 0.001) {
            float luma = dot(c, vec3(0.2126, 0.7152, 0.0722));
            float ownExcess = max(luma - uHalThr, 0.0);
            float blurExcess = texture(uHalTex, vUv).r * uHalInvScale;
            float halo = max(blurExcess - ownExcess * 0.55, 0.0) * uHalStrength;
            c += uHalTint * halo;
        }

        // Cineon log encode: (685 + 300 * log10(0.9892*x + 0.0108)) / 1023
        vec3 cineon = vec3(
            clamp((685.0 + 300.0 * log10f(c.r * 0.9892 + 0.0108)) / 1023.0, 0.0, 1.0),
            clamp((685.0 + 300.0 * log10f(c.g * 0.9892 + 0.0108)) / 1023.0, 0.0, 1.0),
            clamp((685.0 + 300.0 * log10f(c.b * 0.9892 + 0.0108)) / 1023.0, 0.0, 1.0)
        );

        vec3 baseDisplay = pow(clamp(c / (c + 0.35), 0.0, 1.0), vec3(1.0 / 2.2));
        if (uLutEnabled == 1) {
            vec3 coord = cineon * ((uLutSize - 1.0) / uLutSize) + (0.5 / uLutSize);
            vec3 lutOut = texture(uLut, coord).rgb;
            outc = (uLutStrength >= 0.999) ? lutOut : mix(baseDisplay, lutOut, uLutStrength);
        } else {
            outc = baseDisplay;
        }

        // Correlated midtone-weighted grain evaluated in output-frame pixels so grain
        // stays fine and natural instead of magnifying into blocks at 46mm / digital zoom.
        if (uGrain > 0.0001) {
            float Y = clamp(dot(outc, vec3(0.2126, 0.7152, 0.0722)), 0.0, 1.0);
            float bell = 4.0 * Y * (1.0 - Y);
            float weight = uGrain * (0.25 + 1.45 * bell) * 2.2;
            vec2 px = vScreenUv * uOutRes;
            float gLuma = organicGrainSample(px, uGrainSize, uFrameSeed);
            if (uMono == 1) {
                outc += vec3(gLuma * weight);
            } else {
                float gChroma = organicGrainSample(px + vec2(41.7, 17.9), uGrainSize * 1.15, uFrameSeed + 0.37);
                outc += vec3(gLuma * weight + gChroma * weight * 0.16,
                             gLuma * weight - gChroma * weight * 0.06,
                             gLuma * weight - gChroma * weight * 0.14);
            }
            outc = clamp(outc, 0.0, 1.0);
        }
    } else {
        vec3 enc = applyProLog(rgb);
        outc = enc;
        if (uLutEnabled == 1) {
            vec3 coord = clamp(enc, 0.0, 1.0) * ((uLutSize - 1.0) / uLutSize) + (0.5 / uLutSize);
            outc = texture(uLut, coord).rgb;
        }
    }

    if (uScopes == 1) {
        float y = clamp(dot(outc, vec3(0.2126, 0.7152, 0.0722)), 0.0, 1.0);
        if (uFalseColor == 1) {
            outc = falseColorLut(y);
        }
        if (uZebras == 1 && y >= uZebraHi) {
            float stripe = step(0.5, fract((gl_FragCoord.x + gl_FragCoord.y) * 0.0625));
            outc = mix(outc, vec3(1.0, 0.25, 0.20), stripe * 0.7);
        }
        if (uPeaking == 1) {
            vec3 cN = texture(uLinearTex, vUv + vec2(0.0, -uLinearTexel.y)).rgb * uLinearScale;
            vec3 cS = texture(uLinearTex, vUv + vec2(0.0,  uLinearTexel.y)).rgb * uLinearScale;
            vec3 cW = texture(uLinearTex, vUv + vec2(-uLinearTexel.x, 0.0)).rgb * uLinearScale;
            vec3 cE = texture(uLinearTex, vUv + vec2( uLinearTexel.x, 0.0)).rgb * uLinearScale;
            float lC = dot(rgb, vec3(0.2126, 0.7152, 0.0722));
            float lN = dot(cN, vec3(0.2126, 0.7152, 0.0722));
            float lS = dot(cS, vec3(0.2126, 0.7152, 0.0722));
            float lW = dot(cW, vec3(0.2126, 0.7152, 0.0722));
            float lE = dot(cE, vec3(0.2126, 0.7152, 0.0722));
            float edge = abs(lC * 4.0 - lN - lS - lW - lE);
            if (edge * uPeakGain > 0.12) {
                outc = mix(outc, vec3(0.925, 0.659, 0.204), 0.85); // Warm M-Film amber peaking
            }
        }
    }

    fragColor = vec4(clamp(outc, 0.0, 1.0), 1.0);
}
)";

// Direct pass-through blit for RGBA16F linear HDR burst buffers.
const char* kCopyFs = R"(#version 300 es
precision highp float;
in vec2 vUv;
out vec4 fragColor;
uniform sampler2D uSrcTex;
void main() {
    fragColor = vec4(texture(uSrcTex, vUv).rgb, 1.0);
}
)";

// Ghost-rejecting temporal merge shader in linear HDR RGB space.
// Compares a 5-tap cross patch around the shifted sample against the calmest anchor frame;
// static low-light pixels merge with full weight (sqrt(N) SNR gain) while moving objects
// smoothly reject (weight -> 0) to preserve the razor-sharp anchor with zero ghosting.
const char* kBurstMergeFs = R"(#version 300 es
precision highp float;

in vec2 vUv;
out vec4 fragColor;

uniform sampler2D uRefTex;
uniform sampler2D uAccTex;
uniform sampler2D uCurTex;
uniform vec2 uShiftUv;
uniform vec2 uTexel;
uniform float uLinearScale;
uniform float uAccWeight;
uniform int uUseAlphaWeight;
uniform float uShotS;
uniform float uReadO;

float luma(vec3 c) {
    return dot(c, vec3(0.2126, 0.7152, 0.0722));
}

void main() {
    vec4 accSample = texture(uAccTex, vUv);
    vec3 acc = accSample.rgb;
    float accW = (uUseAlphaWeight == 1) ? max(accSample.a, 1.0) : max(uAccWeight, 1.0);

    vec2 curUv = vUv + uShiftUv;
    if (curUv.x < 0.002 || curUv.x > 0.998 || curUv.y < 0.002 || curUv.y > 0.998) {
        fragColor = vec4(acc, (uUseAlphaWeight == 1) ? accW : 1.0);
        return;
    }

    vec3 refC = texture(uRefTex, vUv).rgb * uLinearScale;
    vec3 curRaw = texture(uCurTex, curUv).rgb;
    vec3 curC = curRaw * uLinearScale;

    vec2 ox = vec2(uTexel.x * 1.5, 0.0);
    vec2 oy = vec2(0.0, uTexel.y * 1.5);
    vec3 rN = texture(uRefTex, clamp(vUv - oy, vec2(0.0), vec2(1.0))).rgb * uLinearScale;
    vec3 rS = texture(uRefTex, clamp(vUv + oy, vec2(0.0), vec2(1.0))).rgb * uLinearScale;
    vec3 rW = texture(uRefTex, clamp(vUv - ox, vec2(0.0), vec2(1.0))).rgb * uLinearScale;
    vec3 rE = texture(uRefTex, clamp(vUv + ox, vec2(0.0), vec2(1.0))).rgb * uLinearScale;

    vec3 cN = texture(uCurTex, clamp(curUv - oy, vec2(0.0), vec2(1.0))).rgb * uLinearScale;
    vec3 cS = texture(uCurTex, clamp(curUv + oy, vec2(0.0), vec2(1.0))).rgb * uLinearScale;
    vec3 cW = texture(uCurTex, clamp(curUv - ox, vec2(0.0), vec2(1.0))).rgb * uLinearScale;
    vec3 cE = texture(uCurTex, clamp(curUv + ox, vec2(0.0), vec2(1.0))).rgb * uLinearScale;

    float err = length(refC - curC) * 0.40
              + (length(rN - cN) + length(rS - cS) + length(rW - cW) + length(rE - cE)) * 0.15;
    float refLum = (luma(refC) + luma(rN) + luma(rS) + luma(rW) + luma(rE)) * 0.2;
    float physSigma = max(sqrt(max(uShotS * max(refLum, 0.0) + uReadO, 0.0)), 0.004);
    float sigma = physSigma * 2.8 + 0.008;
    float ratio = err / max(sigma, 0.005);
    float r2 = ratio * ratio;
    float w = 1.0 / (1.0 + r2 * r2);
    w *= (1.0 - smoothstep(1.55, 2.65, ratio));

    vec3 blended = (acc * accW + curRaw * w) / max(accW + w, 1e-4);
    float nextW = (uUseAlphaWeight == 1) ? (accW + w) : 1.0;
    fragColor = vec4(max(blended, vec3(0.0)), nextW);
}
)";

// Gyro-compensated motion-adaptive temporal noise reduction (MCTF) in linear RGB.
// Warps the previous temporal frame using inter-frame gyro UV shift and computes a 5-tap
// cross-patch consistency check normalized by physical sensor shot/read noise. Static
// backgrounds average cleanly across frames while moving subjects and camera bumps
// reject instantaneously with zero ghosting or comet trails.
const char* kTemporalMergeFs = R"(#version 300 es
precision highp float;

in vec2 vUv;
out vec4 fragColor;

uniform sampler2D uCurTex;
uniform sampler2D uHistTex;
uniform vec2 uDeltaUv;
uniform vec2 uTexel;
uniform float uLinearScale;
uniform float uMaxAlpha;
uniform float uShotS;
uniform float uReadO;

float luma(vec3 c) {
    return dot(c, vec3(0.2126, 0.7152, 0.0722));
}

void main() {
    vec3 curRaw = texture(uCurTex, vUv).rgb;
    vec2 prevUv = vUv + uDeltaUv;
    if (prevUv.x < 0.002 || prevUv.x > 0.998 || prevUv.y < 0.002 || prevUv.y > 0.998) {
        fragColor = vec4(max(curRaw, vec3(0.0)), 1.0);
        return;
    }

    vec3 curC = curRaw * uLinearScale;
    vec3 histRaw = texture(uHistTex, prevUv).rgb;
    vec3 histC = histRaw * uLinearScale;

    vec2 ox = vec2(uTexel.x * 1.5, 0.0);
    vec2 oy = vec2(0.0, uTexel.y * 1.5);
    vec3 cN = texture(uCurTex, clamp(vUv - oy, vec2(0.0), vec2(1.0))).rgb * uLinearScale;
    vec3 cS = texture(uCurTex, clamp(vUv + oy, vec2(0.0), vec2(1.0))).rgb * uLinearScale;
    vec3 cW = texture(uCurTex, clamp(vUv - ox, vec2(0.0), vec2(1.0))).rgb * uLinearScale;
    vec3 cE = texture(uCurTex, clamp(vUv + ox, vec2(0.0), vec2(1.0))).rgb * uLinearScale;

    vec3 hN = texture(uHistTex, clamp(prevUv - oy, vec2(0.0), vec2(1.0))).rgb * uLinearScale;
    vec3 hS = texture(uHistTex, clamp(prevUv + oy, vec2(0.0), vec2(1.0))).rgb * uLinearScale;
    vec3 hW = texture(uHistTex, clamp(prevUv - ox, vec2(0.0), vec2(1.0))).rgb * uLinearScale;
    vec3 hE = texture(uHistTex, clamp(prevUv + ox, vec2(0.0), vec2(1.0))).rgb * uLinearScale;

    float err = length(curC - histC) * 0.42
              + (length(cN - hN) + length(cS - hS) + length(cW - hW) + length(cE - hE)) * 0.145;
    float refLum = (luma(curC) + luma(cN) + luma(cS) + luma(cW) + luma(cE)) * 0.2;
    float physSigma = max(sqrt(max(uShotS * max(refLum, 0.0) + uReadO, 0.0)), 0.0035);
    float sigma = physSigma * 2.35 + 0.004;
    float ratio = err / max(sigma, 0.004);
    float r2 = ratio * ratio;
    float w = clamp(uMaxAlpha, 0.0, 0.85) / (1.0 + r2 * r2);
    w *= (1.0 - smoothstep(1.35, 2.25, ratio));

    vec3 outRgb = mix(curRaw, histRaw, w);
    fragColor = vec4(max(outRgb, vec3(0.0)), 1.0);
}
)";

// Quarter-resolution 4-tap box downsample of linear RGB for multi-scale chroma denoising.
const char* kChromaDownFs = R"(#version 300 es
precision highp float;

in vec2 vUv;
out vec4 fragColor;

uniform sampler2D uLinearTex;
uniform vec2 uHalfTexel; // 1.0 / (quarterW, quarterH) * 0.25 -> ~1 full-res texel offset

void main() {
    vec2 o = uHalfTexel;
    vec3 c0 = texture(uLinearTex, clamp(vUv + vec2(-o.x, -o.y), vec2(0.0), vec2(1.0))).rgb;
    vec3 c1 = texture(uLinearTex, clamp(vUv + vec2( o.x, -o.y), vec2(0.0), vec2(1.0))).rgb;
    vec3 c2 = texture(uLinearTex, clamp(vUv + vec2(-o.x,  o.y), vec2(0.0), vec2(1.0))).rgb;
    vec3 c3 = texture(uLinearTex, clamp(vUv + vec2( o.x,  o.y), vec2(0.0), vec2(1.0))).rgb;
    fragColor = vec4(max(0.25 * (c0 + c1 + c2 + c3), vec3(0.0)), 1.0);
}
)";

// Luminance-guided 9-tap cross-bilateral chroma filter at quarter resolution.
// Smooths medium/low-frequency color blotches across 12-20px full-res radii while keeping
// luminance edges strictly intact so bright/dark boundaries never suffer color bleed.
const char* kChromaFilterFs = R"(#version 300 es
precision highp float;

in vec2 vUv;
out vec4 fragColor;

uniform sampler2D uSrcTex;
uniform vec2 uTexel;
uniform float uStepMul;
uniform float uLinearScale;
uniform float uShotS;
uniform float uReadO;

void main() {
    vec3 cRgb = texture(uSrcTex, vUv).rgb * uLinearScale;
    float cLuma = max(dot(cRgb, vec3(0.2126, 0.7152, 0.0722)), 0.0);
    vec3 cChroma = cRgb - vec3(cLuma);

    float baseNoise = max(sqrt(max(uShotS * cLuma + uReadO, 0.0)), 0.004);
    float sigL = baseNoise * 3.8 + 0.014;
    float sigC = baseNoise * 8.5 + 0.045;
    float inv2L2 = 0.5 / max(sigL * sigL, 1e-6);
    float inv2C2 = 0.5 / max(sigC * sigC, 1e-6);

    const vec2 offs[8] = vec2[8](
        vec2(-1.0,  0.0), vec2( 1.0,  0.0), vec2( 0.0, -1.0), vec2( 0.0,  1.0),
        vec2(-1.0, -1.0), vec2( 1.0, -1.0), vec2(-1.0,  1.0), vec2( 1.0,  1.0)
    );
    const float sw[8] = float[8](
        0.85, 0.85, 0.85, 0.85,
        0.55, 0.55, 0.55, 0.55
    );

    vec3 chromaAcc = cChroma;
    float wSum = 1.0;
    for (int i = 0; i < 8; ++i) {
        vec2 nuv = clamp(vUv + offs[i] * uTexel * uStepMul, vec2(0.0), vec2(1.0));
        vec3 nRgb = texture(uSrcTex, nuv).rgb * uLinearScale;
        float nLuma = max(dot(nRgb, vec3(0.2126, 0.7152, 0.0722)), 0.0);
        vec3 nChroma = nRgb - vec3(nLuma);
        float dL = nLuma - cLuma;
        vec3 dC = nChroma - cChroma;
        float w = sw[i] * exp(-(dL * dL * inv2L2 + dot(dC, dC) * inv2C2));
        chromaAcc += nChroma * w;
        wSum += w;
    }

    vec3 outRgb = max(vec3(cLuma) + chromaAcc / wSum, vec3(0.0)) / max(uLinearScale, 1.0);
    fragColor = vec4(outRgb, 1.0);
}
)";

GLuint compileOne(GLenum type, const char* src) {
    GLuint s = glCreateShader(type);
    glShaderSource(s, 1, &src, nullptr);
    glCompileShader(s);
    GLint ok = 0;
    glGetShaderiv(s, GL_COMPILE_STATUS, &ok);
    if (!ok) {
        char log[512];
        glGetShaderInfoLog(s, sizeof(log), nullptr, log);
        LOGE("Shader compile failed: %s", log);
        glDeleteShader(s);
        return 0;
    }
    return s;
}

} // namespace

GLuint FilmRenderer::compileProgram(const char* vsSrc, const char* fsSrc) {
    GLuint vs = compileOne(GL_VERTEX_SHADER, vsSrc);
    GLuint fs = compileOne(GL_FRAGMENT_SHADER, fsSrc);
    if (!vs || !fs) {
        if (vs) glDeleteShader(vs);
        if (fs) glDeleteShader(fs);
        return 0;
    }
    GLuint prog = glCreateProgram();
    glAttachShader(prog, vs);
    glAttachShader(prog, fs);
    glLinkProgram(prog);
    glDeleteShader(vs);
    glDeleteShader(fs);
    GLint ok = 0;
    glGetProgramiv(prog, GL_LINK_STATUS, &ok);
    if (!ok) {
        char log[512];
        glGetProgramInfoLog(prog, sizeof(log), nullptr, log);
        LOGE("Program link failed: %s", log);
        glDeleteProgram(prog);
        return 0;
    }
    return prog;
}

bool FilmRenderer::init() {
    if (ready_) return true;
    glGenVertexArrays(1, &vao_);

    // Static 16x16 rolling-shutter warp grid (17x17 = 289 vertices, 512 triangles).
    constexpr int kGridN = 16;
    constexpr int kGridV = kGridN + 1;
    std::vector<float> verts;
    verts.reserve(static_cast<size_t>(kGridV * kGridV * 2));
    for (int iy = 0; iy < kGridV; ++iy) {
        const float y = -1.0f + 2.0f * (float(iy) / float(kGridN));
        for (int ix = 0; ix < kGridV; ++ix) {
            const float x = -1.0f + 2.0f * (float(ix) / float(kGridN));
            verts.push_back(x);
            verts.push_back(y);
        }
    }
    std::vector<uint16_t> indices;
    indices.reserve(static_cast<size_t>(kGridN * kGridN * 6));
    for (int iy = 0; iy < kGridN; ++iy) {
        for (int ix = 0; ix < kGridN; ++ix) {
            const uint16_t i00 = static_cast<uint16_t>(iy * kGridV + ix);
            const uint16_t i10 = static_cast<uint16_t>(i00 + 1);
            const uint16_t i01 = static_cast<uint16_t>(i00 + kGridV);
            const uint16_t i11 = static_cast<uint16_t>(i01 + 1);
            indices.push_back(i00);
            indices.push_back(i10);
            indices.push_back(i11);
            indices.push_back(i00);
            indices.push_back(i11);
            indices.push_back(i01);
        }
    }
    meshIndexCount_ = static_cast<int>(indices.size());
    glGenVertexArrays(1, &meshVao_);
    glGenBuffers(1, &meshVbo_);
    glGenBuffers(1, &meshIbo_);
    glBindVertexArray(meshVao_);
    glBindBuffer(GL_ARRAY_BUFFER, meshVbo_);
    glBufferData(GL_ARRAY_BUFFER, static_cast<GLsizeiptr>(verts.size() * sizeof(float)),
                 verts.data(), GL_STATIC_DRAW);
    glEnableVertexAttribArray(0);
    glVertexAttribPointer(0, 2, GL_FLOAT, GL_FALSE, 2 * sizeof(float), nullptr);
    glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, meshIbo_);
    glBufferData(GL_ELEMENT_ARRAY_BUFFER, static_cast<GLsizeiptr>(indices.size() * sizeof(uint16_t)),
                 indices.data(), GL_STATIC_DRAW);
    glBindVertexArray(0);
    glBindBuffer(GL_ARRAY_BUFFER, 0);

    debayerProg_     = compileProgram(kQuadVs, kDebayerFs);
    yuvLinearProg_   = compileProgram(kQuadVs, kYuvLinearFs);
    keyProg_         = compileProgram(kQuadVs, kKeyFs);
    halExtractProg_  = compileProgram(kQuadVs, kHalExtractFs);
    blurProg_        = compileProgram(kQuadVs, kBlurFs);
    compositeProg_   = compileProgram(kCompositeMeshVs, kCompositeFs);
    copyProg_        = compileProgram(kQuadVs, kCopyFs);
    burstMergeProg_  = compileProgram(kQuadVs, kBurstMergeFs);
    tempMergeProg_   = compileProgram(kQuadVs, kTemporalMergeFs);
    chromaDownProg_  = compileProgram(kQuadVs, kChromaDownFs);
    chromaFilterProg_= compileProgram(kQuadVs, kChromaFilterFs);
    ready_ = (debayerProg_ && yuvLinearProg_ && keyProg_ && halExtractProg_ &&
              blurProg_ && compositeProg_ && copyProg_ && burstMergeProg_ &&
              tempMergeProg_ && chromaDownProg_ && chromaFilterProg_);
    if (!ready_) {
        LOGE("FilmRenderer init failed");
        destroy();
        return false;
    }
    cacheUniforms();
    glGenBuffers(2, keyPbo_);
    for (int i = 0; i < 2; ++i) {
        glBindBuffer(GL_PIXEL_PACK_BUFFER, keyPbo_[i]);
        glBufferData(GL_PIXEL_PACK_BUFFER, kKeyW * kKeyH * 4, nullptr, GL_STREAM_READ);
        keyPboPrimed_[i] = false;
    }
    glBindBuffer(GL_PIXEL_PACK_BUFFER, 0);
    keyPboIdx_ = 0;
    LOGI("FilmRenderer programs, cached uniforms, async key PBOs & 16x16 mesh initialized");
    return true;
}

void FilmRenderer::cacheUniforms() {
    auto loc = [](GLuint p, const char* name) -> GLint {
        return glGetUniformLocation(p, name);
    };

    uDeb_.flipY = loc(debayerProg_, "uFlipY");
    uDeb_.rotDeg = loc(debayerProg_, "uRotDeg");
    uDeb_.texRange = loc(debayerProg_, "uTexRange");
    uDeb_.stabParams = loc(debayerProg_, "uStabParams");
    uDeb_.rawTex = loc(debayerProg_, "uRawTex");
    uDeb_.shadingMap = loc(debayerProg_, "uShadingMap");
    uDeb_.rawSize = loc(debayerProg_, "uRawSize");
    uDeb_.cfa = loc(debayerProg_, "uCfa");
    uDeb_.black = loc(debayerProg_, "uBlack");
    uDeb_.white = loc(debayerProg_, "uWhite");
    uDeb_.wbGain = loc(debayerProg_, "uWbGain");
    uDeb_.clipNorm = loc(debayerProg_, "uClipNorm");
    uDeb_.colorMat = loc(debayerProg_, "uColorMat");
    uDeb_.shading = loc(debayerProg_, "uShading");
    uDeb_.hotPixel = loc(debayerProg_, "uHotPixel");
    uDeb_.denoise = loc(debayerProg_, "uDenoise");
    uDeb_.outInvScale = loc(debayerProg_, "uOutInvScale");

    uYuv_.flipY = loc(yuvLinearProg_, "uFlipY");
    uYuv_.rotDeg = loc(yuvLinearProg_, "uRotDeg");
    uYuv_.texRange = loc(yuvLinearProg_, "uTexRange");
    uYuv_.stabParams = loc(yuvLinearProg_, "uStabParams");
    uYuv_.yTex = loc(yuvLinearProg_, "uYTex");
    uYuv_.uTex = loc(yuvLinearProg_, "uUTex");
    uYuv_.vTex = loc(yuvLinearProg_, "uVTex");
    uYuv_.wbGain = loc(yuvLinearProg_, "uWbGain");
    uYuv_.outInvScale = loc(yuvLinearProg_, "uOutInvScale");

    uCopy_.flipY = loc(copyProg_, "uFlipY");
    uCopy_.rotDeg = loc(copyProg_, "uRotDeg");
    uCopy_.texRange = loc(copyProg_, "uTexRange");
    uCopy_.stabParams = loc(copyProg_, "uStabParams");
    uCopy_.srcTex = loc(copyProg_, "uSrcTex");

    uTemp_.flipY = loc(tempMergeProg_, "uFlipY");
    uTemp_.rotDeg = loc(tempMergeProg_, "uRotDeg");
    uTemp_.texRange = loc(tempMergeProg_, "uTexRange");
    uTemp_.stabParams = loc(tempMergeProg_, "uStabParams");
    uTemp_.curTex = loc(tempMergeProg_, "uCurTex");
    uTemp_.histTex = loc(tempMergeProg_, "uHistTex");
    uTemp_.deltaUv = loc(tempMergeProg_, "uDeltaUv");
    uTemp_.texel = loc(tempMergeProg_, "uTexel");
    uTemp_.linearScale = loc(tempMergeProg_, "uLinearScale");
    uTemp_.maxAlpha = loc(tempMergeProg_, "uMaxAlpha");
    uTemp_.shotS = loc(tempMergeProg_, "uShotS");
    uTemp_.readO = loc(tempMergeProg_, "uReadO");

    uChrDown_.flipY = loc(chromaDownProg_, "uFlipY");
    uChrDown_.rotDeg = loc(chromaDownProg_, "uRotDeg");
    uChrDown_.texRange = loc(chromaDownProg_, "uTexRange");
    uChrDown_.stabParams = loc(chromaDownProg_, "uStabParams");
    uChrDown_.linearTex = loc(chromaDownProg_, "uLinearTex");
    uChrDown_.halfTexel = loc(chromaDownProg_, "uHalfTexel");

    uChrFilt_.flipY = loc(chromaFilterProg_, "uFlipY");
    uChrFilt_.rotDeg = loc(chromaFilterProg_, "uRotDeg");
    uChrFilt_.texRange = loc(chromaFilterProg_, "uTexRange");
    uChrFilt_.stabParams = loc(chromaFilterProg_, "uStabParams");
    uChrFilt_.texel = loc(chromaFilterProg_, "uTexel");
    uChrFilt_.linearScale = loc(chromaFilterProg_, "uLinearScale");
    uChrFilt_.shotS = loc(chromaFilterProg_, "uShotS");
    uChrFilt_.readO = loc(chromaFilterProg_, "uReadO");
    uChrFilt_.srcTex = loc(chromaFilterProg_, "uSrcTex");
    uChrFilt_.stepMul = loc(chromaFilterProg_, "uStepMul");

    uBurst_.flipY = loc(burstMergeProg_, "uFlipY");
    uBurst_.rotDeg = loc(burstMergeProg_, "uRotDeg");
    uBurst_.texRange = loc(burstMergeProg_, "uTexRange");
    uBurst_.stabParams = loc(burstMergeProg_, "uStabParams");
    uBurst_.refTex = loc(burstMergeProg_, "uRefTex");
    uBurst_.accTex = loc(burstMergeProg_, "uAccTex");
    uBurst_.curTex = loc(burstMergeProg_, "uCurTex");
    uBurst_.shiftUv = loc(burstMergeProg_, "uShiftUv");
    uBurst_.texel = loc(burstMergeProg_, "uTexel");
    uBurst_.linearScale = loc(burstMergeProg_, "uLinearScale");
    uBurst_.accWeight = loc(burstMergeProg_, "uAccWeight");
    uBurst_.useAlphaWeight = loc(burstMergeProg_, "uUseAlphaWeight");
    uBurst_.shotS = loc(burstMergeProg_, "uShotS");
    uBurst_.readO = loc(burstMergeProg_, "uReadO");

    uKey_.flipY = loc(keyProg_, "uFlipY");
    uKey_.rotDeg = loc(keyProg_, "uRotDeg");
    uKey_.texRange = loc(keyProg_, "uTexRange");
    uKey_.stabParams = loc(keyProg_, "uStabParams");
    uKey_.linearTex = loc(keyProg_, "uLinearTex");
    uKey_.linearScale = loc(keyProg_, "uLinearScale");
    uKey_.cellSize = loc(keyProg_, "uCellSize");

    uHalExt_.flipY = loc(halExtractProg_, "uFlipY");
    uHalExt_.rotDeg = loc(halExtractProg_, "uRotDeg");
    uHalExt_.texRange = loc(halExtractProg_, "uTexRange");
    uHalExt_.stabParams = loc(halExtractProg_, "uStabParams");
    uHalExt_.linearTex = loc(halExtractProg_, "uLinearTex");
    uHalExt_.linearScale = loc(halExtractProg_, "uLinearScale");
    uHalExt_.filmScale = loc(halExtractProg_, "uFilmScale");
    uHalExt_.vignette = loc(halExtractProg_, "uVignette");
    uHalExt_.halThr = loc(halExtractProg_, "uHalThr");
    uHalExt_.texelSize = loc(halExtractProg_, "uTexelSize");

    uBlur_.flipY = loc(blurProg_, "uFlipY");
    uBlur_.rotDeg = loc(blurProg_, "uRotDeg");
    uBlur_.texRange = loc(blurProg_, "uTexRange");
    uBlur_.stabParams = loc(blurProg_, "uStabParams");
    uBlur_.srcTex = loc(blurProg_, "uSrcTex");
    uBlur_.dir = loc(blurProg_, "uDir");

    uComp_.flipY = loc(compositeProg_, "uFlipY");
    uComp_.rotDeg = loc(compositeProg_, "uRotDeg");
    uComp_.texRange = loc(compositeProg_, "uTexRange");
    uComp_.stabEnabled = loc(compositeProg_, "uStabEnabled");
    uComp_.sensorAspect = loc(compositeProg_, "uSensorAspect");
    uComp_.rowStab = loc(compositeProg_, "uRowStab");
    uComp_.linearTex = loc(compositeProg_, "uLinearTex");
    uComp_.halTex = loc(compositeProg_, "uHalTex");
    uComp_.lut = loc(compositeProg_, "uLut");
    uComp_.chromaPyrTex = loc(compositeProg_, "uChromaPyrTex");
    uComp_.linearScale = loc(compositeProg_, "uLinearScale");
    uComp_.linearTexel = loc(compositeProg_, "uLinearTexel");
    uComp_.outRes = loc(compositeProg_, "uOutRes");
    uComp_.digitalZoom = loc(compositeProg_, "uDigitalZoom");
    uComp_.useBicubic = loc(compositeProg_, "uUseBicubic");
    uComp_.sharpen = loc(compositeProg_, "uSharpen");
    uComp_.denoise = loc(compositeProg_, "uDenoise");
    uComp_.chromaStrength = loc(compositeProg_, "uChromaStrength");
    uComp_.shotS = loc(compositeProg_, "uShotS");
    uComp_.readO = loc(compositeProg_, "uReadO");
    uComp_.filmEnabled = loc(compositeProg_, "uFilmEnabled");
    uComp_.filmScale = loc(compositeProg_, "uFilmScale");
    uComp_.vignette = loc(compositeProg_, "uVignette");
    uComp_.halStrength = loc(compositeProg_, "uHalStrength");
    uComp_.halThr = loc(compositeProg_, "uHalThr");
    uComp_.halTint = loc(compositeProg_, "uHalTint");
    uComp_.halInvScale = loc(compositeProg_, "uHalInvScale");
    uComp_.mono = loc(compositeProg_, "uMono");
    uComp_.monoMix = loc(compositeProg_, "uMonoMix");
    uComp_.lutEnabled = loc(compositeProg_, "uLutEnabled");
    uComp_.lutSize = loc(compositeProg_, "uLutSize");
    uComp_.lutStrength = loc(compositeProg_, "uLutStrength");
    uComp_.grain = loc(compositeProg_, "uGrain");
    uComp_.grainSize = loc(compositeProg_, "uGrainSize");
    uComp_.frameSeed = loc(compositeProg_, "uFrameSeed");
    uComp_.logProfile = loc(compositeProg_, "uLogProfile");
    uComp_.scopes = loc(compositeProg_, "uScopes");
    uComp_.falseColor = loc(compositeProg_, "uFalseColor");
    uComp_.zebras = loc(compositeProg_, "uZebras");
    uComp_.zebraHi = loc(compositeProg_, "uZebraHi");
    uComp_.peaking = loc(compositeProg_, "uPeaking");
    uComp_.peakGain = loc(compositeProg_, "uPeakGain");
}

void FilmRenderer::releaseFbos() {
    auto delFbo = [](GLuint& fbo, GLuint& tex) {
        if (fbo) { glDeleteFramebuffers(1, &fbo); fbo = 0; }
        if (tex) { glDeleteTextures(1, &tex); tex = 0; }
    };
    delFbo(linearFbo_, linearTex_);
    activeLinearTex_ = 0;
    delFbo(keyFbo_, keyTex_);
    delFbo(halFboA_, halTexA_);
    delFbo(halFboB_, halTexB_);
    delFbo(tempFboA_, tempTexA_);
    delFbo(tempFboB_, tempTexB_);
    delFbo(chromaFboA_, chromaTexA_);
    delFbo(chromaFboB_, chromaTexB_);
    delFbo(stillFbo_, stillTex_);
    delFbo(burstRefFbo_, burstRefTex_);
    delFbo(burstAccFboA_, burstAccTexA_);
    delFbo(burstAccFboB_, burstAccTexB_);
    stillW_ = stillH_ = 0;
    tempValid_ = false;
    tempOnA_ = true;
    hasChromaPyr_ = false;
    burstActiveOnA_ = true;
    burstAccCount_ = 0.0f;
    keyPboPrimed_[0] = false;
    keyPboPrimed_[1] = false;
    keyPboIdx_ = 0;
}

void FilmRenderer::destroy() {
    releaseFbos();
    if (keyPbo_[0] || keyPbo_[1]) {
        glDeleteBuffers(2, keyPbo_);
        keyPbo_[0] = keyPbo_[1] = 0;
    }
    auto delProg = [](GLuint& p) { if (p) { glDeleteProgram(p); p = 0; } };
    delProg(debayerProg_);
    delProg(yuvLinearProg_);
    delProg(keyProg_);
    delProg(halExtractProg_);
    delProg(blurProg_);
    delProg(compositeProg_);
    delProg(copyProg_);
    delProg(burstMergeProg_);
    delProg(tempMergeProg_);
    delProg(chromaDownProg_);
    delProg(chromaFilterProg_);
    if (vao_) { glDeleteVertexArrays(1, &vao_); vao_ = 0; }
    if (meshVao_) { glDeleteVertexArrays(1, &meshVao_); meshVao_ = 0; }
    if (meshVbo_) { glDeleteBuffers(1, &meshVbo_); meshVbo_ = 0; }
    if (meshIbo_) { glDeleteBuffers(1, &meshIbo_); meshIbo_ = 0; }
    meshIndexCount_ = 0;
    ready_ = false;
    preparedThisFrame_ = false;
}

bool FilmRenderer::createFbo(int w, int h, bool wantFloat, GLuint& outFbo, GLuint& outTex, bool& outIsFloat) {
    glGenTextures(1, &outTex);
    glBindTexture(GL_TEXTURE_2D, outTex);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);

    glGenFramebuffers(1, &outFbo);
    glBindFramebuffer(GL_FRAMEBUFFER, outFbo);

    if (wantFloat) {
        glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA16F, w, h, 0, GL_RGBA, GL_HALF_FLOAT, nullptr);
        glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, outTex, 0);
        if (glCheckFramebufferStatus(GL_FRAMEBUFFER) == GL_FRAMEBUFFER_COMPLETE) {
            outIsFloat = true;
            glBindFramebuffer(GL_FRAMEBUFFER, 0);
            return true;
        }
    }

    // Fallback to RGBA8 (caller uses linearScale_ = 4.0 to encode 0..4 HDR linear)
    glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA8, w, h, 0, GL_RGBA, GL_UNSIGNED_BYTE, nullptr);
    glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, outTex, 0);
    bool ok = (glCheckFramebufferStatus(GL_FRAMEBUFFER) == GL_FRAMEBUFFER_COMPLETE);
    outIsFloat = false;
    glBindFramebuffer(GL_FRAMEBUFFER, 0);
    if (!ok) {
        LOGE("createFbo(%d x %d) failed even for RGBA8", w, h);
    }
    return ok;
}

bool FilmRenderer::configure(int rawW, int rawH, float blackLevel, float whiteLevel, int cfaPattern) {
    if (!ready_ && !init()) return false;
    releaseFbos();

    rawW_ = rawW;
    rawH_ = rawH;
    black_ = blackLevel;
    white_ = whiteLevel;
    cfa_ = cfaPattern;

    // Keep full sensor resolution up to 4608px wide (captures full 12.5MP binned RAW natively).
    linearW_ = (rawW > 4608) ? rawW / 2 : rawW;
    linearH_ = (rawW > 4608) ? rawH / 2 : rawH;
    halW_ = std::max(64, linearW_ / 4);
    halH_ = std::max(48, linearH_ / 4);

    if (!createFbo(linearW_, linearH_, true, linearFbo_, linearTex_, linearIsFloat_)) return false;
    activeLinearTex_ = linearTex_;
    linearScale_ = linearIsFloat_ ? 1.0f : 4.0f;

    bool keyFloat = false;
    if (!createFbo(kKeyW, kKeyH, false, keyFbo_, keyTex_, keyFloat)) return false;

    bool halAFloat = false, halBFloat = false;
    if (!createFbo(halW_, halH_, true, halFboA_, halTexA_, halAFloat)) return false;
    if (!createFbo(halW_, halH_, true, halFboB_, halTexB_, halBFloat)) return false;
    halIsFloat_ = (halAFloat && halBFloat);

    hasKeyHistory_ = false;
    smoothedKeyEv_ = 0.0f;
    filmScale_ = 1.0f;
    preparedThisFrame_ = false;
    LOGI("FilmRenderer configured %dx%d (linear %dx%d float=%d, hal %dx%d float=%d)",
         rawW_, rawH_, linearW_, linearH_, linearIsFloat_, halW_, halH_, halIsFloat_);
    return true;
}

bool FilmRenderer::ensureBurstFbos() {
    if (burstRefFbo_ && burstAccFboA_ && burstAccFboB_) return true;
    if (linearW_ <= 0 || linearH_ <= 0) return false;
    bool f0 = false, f1 = false, f2 = false;
    if (!createFbo(linearW_, linearH_, linearIsFloat_, burstRefFbo_, burstRefTex_, f0)) return false;
    if (!createFbo(linearW_, linearH_, linearIsFloat_, burstAccFboA_, burstAccTexA_, f1)) return false;
    if (!createFbo(linearW_, linearH_, linearIsFloat_, burstAccFboB_, burstAccTexB_, f2)) return false;
    return true;
}

bool FilmRenderer::ensureTemporalFbos() {
    if (tempFboA_ && tempFboB_) return true;
    if (linearW_ <= 0 || linearH_ <= 0) return false;
    bool f0 = false, f1 = false;
    if (!createFbo(linearW_, linearH_, linearIsFloat_, tempFboA_, tempTexA_, f0)) return false;
    if (!createFbo(linearW_, linearH_, linearIsFloat_, tempFboB_, tempTexB_, f1)) return false;
    tempValid_ = false;
    tempOnA_ = true;
    return true;
}

bool FilmRenderer::ensureChromaFbos() {
    if (chromaFboA_ && chromaFboB_) return true;
    if (halW_ <= 0 || halH_ <= 0) return false;
    bool f0 = false, f1 = false;
    if (!createFbo(halW_, halH_, linearIsFloat_, chromaFboA_, chromaTexA_, f0)) return false;
    if (!createFbo(halW_, halH_, linearIsFloat_, chromaFboB_, chromaTexB_, f1)) return false;
    return true;
}

void FilmRenderer::renderLinearRaw(GLuint rawTex, GLuint shadingTex, const LookParams& look) {
    glBindVertexArray(vao_);
    glDisable(GL_BLEND);

    // Pass 1: Debayer + lens shading + WB + ColorMat -> linearFbo_
    glBindFramebuffer(GL_FRAMEBUFFER, linearFbo_);
    glViewport(0, 0, linearW_, linearH_);
    glUseProgram(debayerProg_);
    glUniform1i(uDeb_.flipY, 0);
    glUniform1i(uDeb_.rotDeg, 0);
    glUniform4f(uDeb_.texRange, 0.f, 1.f, 0.f, 1.f);
    glUniform4f(uDeb_.stabParams, 0.f, 0.f, 0.f, 1.f);
    glActiveTexture(GL_TEXTURE0);
    glBindTexture(GL_TEXTURE_2D, rawTex);
    glUniform1i(uDeb_.rawTex, 0);
    glActiveTexture(GL_TEXTURE3);
    glBindTexture(GL_TEXTURE_2D, shadingTex);
    glUniform1i(uDeb_.shadingMap, 3);
    glUniform2i(uDeb_.rawSize, rawW_, rawH_);
    glUniform1i(uDeb_.cfa, cfa_);
    const float effBlack = (look.dynamicBlack >= 0.0f) ? look.dynamicBlack : black_;
    const float effWhite = (look.dynamicWhite > effBlack + 1.0f) ? look.dynamicWhite : white_;
    glUniform1f(uDeb_.black, effBlack);
    glUniform1f(uDeb_.white, effWhite);
    glUniform3fv(uDeb_.wbGain, 1, look.wbGain);
    glUniform3fv(uDeb_.clipNorm, 1, look.rawClipNorm);
    float colMajor[9];
    for (int r = 0; r < 3; ++r) {
        for (int c = 0; c < 3; ++c) {
            colMajor[c * 3 + r] = look.colorMat[r * 3 + c];
        }
    }
    glUniformMatrix3fv(uDeb_.colorMat, 1, GL_FALSE, colMajor);
    glUniform1i(uDeb_.shading, (look.lensShadingOn && shadingTex != 0) ? 1 : 0);
    glUniform1i(uDeb_.hotPixel, look.hotPixel);
    glUniform1f(uDeb_.denoise, look.rawPreDenoise);
    glUniform1f(uDeb_.outInvScale, 1.0f / linearScale_);
    glDrawArrays(GL_TRIANGLES, 0, 3);
    activeLinearTex_ = linearTex_;
}

void FilmRenderer::renderLinearYuv(GLuint yTex, GLuint uTex, GLuint vTex, const LookParams& look) {
    glBindVertexArray(vao_);
    glDisable(GL_BLEND);

    // Pass 1B: Full-range YUV420 -> sRGB -> linear sRGB + warmth bias -> linearFbo_
    glBindFramebuffer(GL_FRAMEBUFFER, linearFbo_);
    glViewport(0, 0, linearW_, linearH_);
    glUseProgram(yuvLinearProg_);
    glUniform1i(uYuv_.flipY, 0);
    glUniform1i(uYuv_.rotDeg, 0);
    glUniform4f(uYuv_.texRange, 0.f, 1.f, 0.f, 1.f);
    glUniform4f(uYuv_.stabParams, 0.f, 0.f, 0.f, 1.f);

    glActiveTexture(GL_TEXTURE0);
    glBindTexture(GL_TEXTURE_2D, yTex);
    glUniform1i(uYuv_.yTex, 0);

    glActiveTexture(GL_TEXTURE1);
    glBindTexture(GL_TEXTURE_2D, uTex);
    glUniform1i(uYuv_.uTex, 1);

    glActiveTexture(GL_TEXTURE2);
    glBindTexture(GL_TEXTURE_2D, vTex);
    glUniform1i(uYuv_.vTex, 2);

    glUniform3fv(uYuv_.wbGain, 1, look.wbGain);
    glUniform1f(uYuv_.outInvScale, 1.0f / linearScale_);
    glDrawArrays(GL_TRIANGLES, 0, 3);
    activeLinearTex_ = linearTex_;
}

void FilmRenderer::blitTexture(GLuint srcTex, GLuint dstFbo, int w, int h) {
    glBindVertexArray(vao_);
    glDisable(GL_BLEND);
    glBindFramebuffer(GL_FRAMEBUFFER, dstFbo);
    glViewport(0, 0, w, h);
    glUseProgram(copyProg_);
    glUniform1i(uCopy_.flipY, 0);
    glUniform1i(uCopy_.rotDeg, 0);
    glUniform4f(uCopy_.texRange, 0.f, 1.f, 0.f, 1.f);
    glUniform4f(uCopy_.stabParams, 0.f, 0.f, 0.f, 1.f);
    glActiveTexture(GL_TEXTURE0);
    glBindTexture(GL_TEXTURE_2D, srcTex);
    glUniform1i(uCopy_.srcTex, 0);
    glDrawArrays(GL_TRIANGLES, 0, 3);
}

void FilmRenderer::runTemporalDenoise(const LookParams& look) {
    if (look.temporalMaxAlpha <= 0.001f || !tempMergeProg_) {
        tempValid_ = false;
        activeLinearTex_ = linearTex_;
        return;
    }
    if (!ensureTemporalFbos()) {
        tempValid_ = false;
        activeLinearTex_ = linearTex_;
        return;
    }
    if (look.temporalReset || !tempValid_) {
        blitTexture(linearTex_, tempFboA_, linearW_, linearH_);
        tempValid_ = true;
        tempOnA_ = true;
        activeLinearTex_ = tempTexA_;
        return;
    }

    GLuint srcHistTex = tempOnA_ ? tempTexA_ : tempTexB_;
    GLuint dstTempFbo = tempOnA_ ? tempFboB_ : tempFboA_;
    GLuint dstTempTex = tempOnA_ ? tempTexB_ : tempTexA_;

    glBindVertexArray(vao_);
    glDisable(GL_BLEND);
    glBindFramebuffer(GL_FRAMEBUFFER, dstTempFbo);
    glViewport(0, 0, linearW_, linearH_);
    glUseProgram(tempMergeProg_);
    glUniform1i(uTemp_.flipY, 0);
    glUniform1i(uTemp_.rotDeg, 0);
    glUniform4f(uTemp_.texRange, 0.f, 1.f, 0.f, 1.f);
    glUniform4f(uTemp_.stabParams, 0.f, 0.f, 0.f, 1.f);

    glActiveTexture(GL_TEXTURE0);
    glBindTexture(GL_TEXTURE_2D, linearTex_);
    glUniform1i(uTemp_.curTex, 0);

    glActiveTexture(GL_TEXTURE1);
    glBindTexture(GL_TEXTURE_2D, srcHistTex);
    glUniform1i(uTemp_.histTex, 1);

    glUniform2f(uTemp_.deltaUv, look.frameDeltaU, look.frameDeltaV);
    glUniform2f(uTemp_.texel, 1.0f / linearW_, 1.0f / linearH_);
    glUniform1f(uTemp_.linearScale, linearScale_);
    glUniform1f(uTemp_.maxAlpha, look.temporalMaxAlpha);
    glUniform1f(uTemp_.shotS, look.noiseShotS);
    glUniform1f(uTemp_.readO, look.noiseReadO);

    glDrawArrays(GL_TRIANGLES, 0, 3);
    tempOnA_ = !tempOnA_;
    // Zero-copy: downstream passes read directly from the active temporal ping-pong output.
    activeLinearTex_ = dstTempTex;
}

void FilmRenderer::runChromaPyramid(const LookParams& look) {
    if (look.chromaDenoise <= 0.001f || !chromaDownProg_ || !chromaFilterProg_) {
        hasChromaPyr_ = false;
        return;
    }
    if (!ensureChromaFbos()) {
        hasChromaPyr_ = false;
        return;
    }

    const GLuint srcLinear = activeLinearTex_ ? activeLinearTex_ : linearTex_;

    glBindVertexArray(vao_);
    glDisable(GL_BLEND);

    // 1. 4-tap box downsample full-res linear -> quarter-res chromaFboA_
    glBindFramebuffer(GL_FRAMEBUFFER, chromaFboA_);
    glViewport(0, 0, halW_, halH_);
    glUseProgram(chromaDownProg_);
    glUniform1i(uChrDown_.flipY, 0);
    glUniform1i(uChrDown_.rotDeg, 0);
    glUniform4f(uChrDown_.texRange, 0.f, 1.f, 0.f, 1.f);
    glUniform4f(uChrDown_.stabParams, 0.f, 0.f, 0.f, 1.f);
    glActiveTexture(GL_TEXTURE0);
    glBindTexture(GL_TEXTURE_2D, srcLinear);
    glUniform1i(uChrDown_.linearTex, 0);
    glUniform2f(uChrDown_.halfTexel,
                1.0f / std::max(linearW_, 1), 1.0f / std::max(linearH_, 1));
    glDrawArrays(GL_TRIANGLES, 0, 3);

    // 2. Two-pass luminance-guided multi-scale cross-bilateral chroma filter (medium + wide blotches)
    glUseProgram(chromaFilterProg_);
    glUniform1i(uChrFilt_.flipY, 0);
    glUniform1i(uChrFilt_.rotDeg, 0);
    glUniform4f(uChrFilt_.texRange, 0.f, 1.f, 0.f, 1.f);
    glUniform4f(uChrFilt_.stabParams, 0.f, 0.f, 0.f, 1.f);
    glUniform2f(uChrFilt_.texel, 1.0f / halW_, 1.0f / halH_);
    glUniform1f(uChrFilt_.linearScale, linearScale_);
    glUniform1f(uChrFilt_.shotS, look.noiseShotS);
    glUniform1f(uChrFilt_.readO, look.noiseReadO);

    // Pass 2a (chromaTexA_ -> chromaFboB_): medium radius (~10 full-res px diameter)
    glBindFramebuffer(GL_FRAMEBUFFER, chromaFboB_);
    glActiveTexture(GL_TEXTURE0);
    glBindTexture(GL_TEXTURE_2D, chromaTexA_);
    glUniform1i(uChrFilt_.srcTex, 0);
    glUniform1f(uChrFilt_.stepMul, 1.25f);
    glDrawArrays(GL_TRIANGLES, 0, 3);

    // Pass 2b (chromaTexB_ -> chromaFboA_): wide radius (~20+ full-res px diameter)
    glBindFramebuffer(GL_FRAMEBUFFER, chromaFboA_);
    glActiveTexture(GL_TEXTURE0);
    glBindTexture(GL_TEXTURE_2D, chromaTexB_);
    glUniform1i(uChrFilt_.srcTex, 0);
    glUniform1f(uChrFilt_.stepMul, 2.35f);
    glDrawArrays(GL_TRIANGLES, 0, 3);

    hasChromaPyr_ = true;
}

void FilmRenderer::prepareFrame(GLuint rawTex, GLuint shadingTex, const LookParams& look) {
    if (!ready_ || !linearFbo_ || !rawTex) return;
    ++frameCounter_;
    renderLinearRaw(rawTex, shadingTex, look);
    runTemporalDenoise(look);
    runChromaPyramid(look);
    runFilmAnalysisPasses(look, /*syncKeyRead=*/false);
}

void FilmRenderer::prepareYuvFrame(GLuint yTex, GLuint uTex, GLuint vTex, const LookParams& look) {
    if (!ready_ || !linearFbo_ || !yTex || !uTex || !vTex) return;
    ++frameCounter_;
    renderLinearYuv(yTex, uTex, vTex, look);
    runTemporalDenoise(look);
    runChromaPyramid(look);
    runFilmAnalysisPasses(look, /*syncKeyRead=*/false);
}

bool FilmRenderer::beginBurstFromLinear() {
    if (!ensureBurstFbos()) return false;
    blitTexture(linearTex_, burstRefFbo_, linearW_, linearH_);
    blitTexture(linearTex_, burstAccFboA_, linearW_, linearH_);
    glBindFramebuffer(GL_FRAMEBUFFER, 0);
    glBindVertexArray(0);
    burstActiveOnA_ = true;
    burstAccCount_ = 1.0f;
    return true;
}

bool FilmRenderer::beginBurstStackRaw(GLuint rawTex, GLuint shadingTex, const LookParams& look) {
    if (!ready_ || !linearFbo_ || !rawTex) return false;
    ++frameCounter_;
    renderLinearRaw(rawTex, shadingTex, look);
    return beginBurstFromLinear();
}

bool FilmRenderer::beginBurstStackYuv(GLuint yTex, GLuint uTex, GLuint vTex, const LookParams& look) {
    if (!ready_ || !linearFbo_ || !yTex || !uTex || !vTex) return false;
    ++frameCounter_;
    renderLinearYuv(yTex, uTex, vTex, look);
    return beginBurstFromLinear();
}

bool FilmRenderer::accumulateBurstFromLinear(const LookParams& look, float shiftUvX, float shiftUvY) {
    if (!burstRefFbo_ || !burstAccFboA_ || !burstAccFboB_) return false;
    GLuint srcAccTex = burstActiveOnA_ ? burstAccTexA_ : burstAccTexB_;
    GLuint dstAccFbo = burstActiveOnA_ ? burstAccFboB_ : burstAccFboA_;

    glBindVertexArray(vao_);
    glDisable(GL_BLEND);
    glBindFramebuffer(GL_FRAMEBUFFER, dstAccFbo);
    glViewport(0, 0, linearW_, linearH_);
    glUseProgram(burstMergeProg_);
    glUniform1i(uBurst_.flipY, 0);
    glUniform1i(uBurst_.rotDeg, 0);
    glUniform4f(uBurst_.texRange, 0.f, 1.f, 0.f, 1.f);
    glUniform4f(uBurst_.stabParams, 0.f, 0.f, 0.f, 1.f);

    glActiveTexture(GL_TEXTURE0);
    glBindTexture(GL_TEXTURE_2D, burstRefTex_);
    glUniform1i(uBurst_.refTex, 0);

    glActiveTexture(GL_TEXTURE1);
    glBindTexture(GL_TEXTURE_2D, srcAccTex);
    glUniform1i(uBurst_.accTex, 1);

    glActiveTexture(GL_TEXTURE2);
    glBindTexture(GL_TEXTURE_2D, linearTex_);
    glUniform1i(uBurst_.curTex, 2);

    glUniform2f(uBurst_.shiftUv, shiftUvX, shiftUvY);
    glUniform2f(uBurst_.texel, 1.0f / linearW_, 1.0f / linearH_);
    glUniform1f(uBurst_.linearScale, linearScale_);
    glUniform1f(uBurst_.accWeight, burstAccCount_);
    glUniform1i(uBurst_.useAlphaWeight, linearIsFloat_ ? 1 : 0);
    glUniform1f(uBurst_.shotS, look.noiseShotS);
    glUniform1f(uBurst_.readO, look.noiseReadO);

    glDrawArrays(GL_TRIANGLES, 0, 3);
    glBindFramebuffer(GL_FRAMEBUFFER, 0);
    glBindVertexArray(0);

    burstActiveOnA_ = !burstActiveOnA_;
    burstAccCount_ += 1.0f;
    return true;
}

bool FilmRenderer::accumulateBurstRaw(GLuint rawTex, GLuint shadingTex, const LookParams& look,
                                      float shiftUvX, float shiftUvY) {
    if (!ready_ || !linearFbo_ || !rawTex) return false;
    renderLinearRaw(rawTex, shadingTex, look);
    return accumulateBurstFromLinear(look, shiftUvX, shiftUvY);
}

bool FilmRenderer::accumulateBurstYuv(GLuint yTex, GLuint uTex, GLuint vTex, const LookParams& look,
                                      float shiftUvX, float shiftUvY) {
    if (!ready_ || !linearFbo_ || !yTex || !uTex || !vTex) return false;
    renderLinearYuv(yTex, uTex, vTex, look);
    return accumulateBurstFromLinear(look, shiftUvX, shiftUvY);
}

bool FilmRenderer::finalizeBurstStill(GLuint lutTex, int lutSize,
                                      const LookParams& look,
                                      float cropAspect,
                                      std::vector<uint8_t>& outRgba,
                                      int& outW, int& outH) {
    if (!ready_ || !linearFbo_ || burstAccCount_ < 1.0f) return false;
    GLuint finalAccTex = burstActiveOnA_ ? burstAccTexA_ : burstAccTexB_;
    blitTexture(finalAccTex, linearFbo_, linearW_, linearH_);
    activeLinearTex_ = linearTex_;
    tempValid_ = false; // Invalidate live video MCTF history after burst pause.

    // Multi-frame stacking reduces variance by ~1/N; relax spatial luma NR proportionally
    // so stacked night stills stay razor-sharp while chroma pyramid erases residual mottle.
    LookParams burstLook = look;
    const float invSqrtN = 1.0f / std::sqrt(std::max(burstAccCount_, 1.0f));
    burstLook.lumaDenoise *= invSqrtN;
    burstLook.noiseShotS *= (1.0f / std::max(burstAccCount_, 1.0f));
    burstLook.noiseReadO *= (1.0f / std::max(burstAccCount_, 1.0f));

    runChromaPyramid(burstLook);
    runFilmAnalysisPasses(burstLook, /*syncKeyRead=*/true);
    return captureStill(lutTex, lutSize, burstLook, cropAspect, outRgba, outW, outH);
}

void FilmRenderer::runFilmAnalysisPasses(const LookParams& look, bool syncKeyRead) {
    const GLuint srcLinear = activeLinearTex_ ? activeLinearTex_ : linearTex_;
    if (look.filmEnabled) {
        // 2. Auto-Key exposure metering: downsample 4x4 per cell to 16x12 RGBA8.
        // Live frames use async double-buffered PBO readback every 3rd frame so the GPU
        // pipeline never stalls on a synchronous glReadPixels flush.
        if (look.filmAutoKeyOn) {
            auto applyKeySamples = [&](const uint8_t* buf) {
                double sum = 0.0;
                constexpr int count = kKeyW * kKeyH;
                for (int i = 0; i < count; ++i) {
                    float norm = (float(buf[i * 4]) + float(buf[i * 4 + 1]) / 255.0f) / 255.0f;
                    sum += double(norm) * 8.0;
                }
                float meanLuma = std::max(1e-4f, float(sum / count));
                // Cap positive Auto-Key digital amplification to +1.75 EV (~3.36x) so dim indoor
                // scenes never suffer 20x digital shadow-noise blowup on top of sensor ISO.
                float rawKeyEv = std::clamp(std::log2(look.filmAutoKeyTarget / meanLuma), -2.5f, 1.75f);
                if (!hasKeyHistory_) {
                    smoothedKeyEv_ = rawKeyEv;
                    hasKeyHistory_ = true;
                } else {
                    smoothedKeyEv_ += (rawKeyEv - smoothedKeyEv_) * 0.28f;
                }
                filmScale_ = std::pow(2.0f, smoothedKeyEv_ + look.filmEvOffset);
            };

            const bool sampleNow = syncKeyRead || !hasKeyHistory_ || ((frameCounter_ % 3u) == 0u);
            if (sampleNow) {
                if (!syncKeyRead && keyPbo_[0] && keyPbo_[1]) {
                    const int readIdx = keyPboIdx_ ^ 1;
                    if (keyPboPrimed_[readIdx]) {
                        glBindBuffer(GL_PIXEL_PACK_BUFFER, keyPbo_[readIdx]);
                        void* mapped = glMapBufferRange(
                            GL_PIXEL_PACK_BUFFER, 0, kKeyW * kKeyH * 4, GL_MAP_READ_BIT);
                        if (mapped) {
                            applyKeySamples(static_cast<const uint8_t*>(mapped));
                            glUnmapBuffer(GL_PIXEL_PACK_BUFFER);
                        }
                        glBindBuffer(GL_PIXEL_PACK_BUFFER, 0);
                    } else if (!hasKeyHistory_) {
                        filmScale_ = std::pow(2.0f, look.filmEvOffset);
                    }
                }

                glBindFramebuffer(GL_FRAMEBUFFER, keyFbo_);
                glViewport(0, 0, kKeyW, kKeyH);
                glUseProgram(keyProg_);
                glUniform1i(uKey_.flipY, 0);
                glUniform1i(uKey_.rotDeg, 0);
                glUniform4f(uKey_.texRange, 0.f, 1.f, 0.f, 1.f);
                glUniform4f(uKey_.stabParams, 0.f, 0.f, 0.f, 1.f);
                glActiveTexture(GL_TEXTURE0);
                glBindTexture(GL_TEXTURE_2D, srcLinear);
                glUniform1i(uKey_.linearTex, 0);
                glUniform1f(uKey_.linearScale, linearScale_);
                glUniform2f(uKey_.cellSize, 1.0f / kKeyW, 1.0f / kKeyH);
                glDrawArrays(GL_TRIANGLES, 0, 3);

                glPixelStorei(GL_PACK_ALIGNMENT, 1);
                if (!syncKeyRead && keyPbo_[0] && keyPbo_[1]) {
                    glBindBuffer(GL_PIXEL_PACK_BUFFER, keyPbo_[keyPboIdx_]);
                    glReadPixels(0, 0, kKeyW, kKeyH, GL_RGBA, GL_UNSIGNED_BYTE, nullptr);
                    glBindBuffer(GL_PIXEL_PACK_BUFFER, 0);
                    keyPboPrimed_[keyPboIdx_] = true;
                    keyPboIdx_ ^= 1;
                } else {
                    glBindBuffer(GL_PIXEL_PACK_BUFFER, 0);
                    uint8_t buf[kKeyW * kKeyH * 4];
                    glReadPixels(0, 0, kKeyW, kKeyH, GL_RGBA, GL_UNSIGNED_BYTE, buf);
                    applyKeySamples(buf);
                }
            } else {
                filmScale_ = std::pow(2.0f, (hasKeyHistory_ ? smoothedKeyEv_ : 0.0f) + look.filmEvOffset);
            }
        } else {
            filmScale_ = std::pow(2.0f, look.filmEvOffset);
        }

        // 3. Halation extract + 2-pass wide separable Gaussian blur
        if (look.filmHalStrength > 0.001f) {
            glBindFramebuffer(GL_FRAMEBUFFER, halFboA_);
            glViewport(0, 0, halW_, halH_);
            glUseProgram(halExtractProg_);
            glUniform1i(uHalExt_.flipY, 0);
            glUniform1i(uHalExt_.rotDeg, 0);
            glUniform4f(uHalExt_.texRange, 0.f, 1.f, 0.f, 1.f);
            glUniform4f(uHalExt_.stabParams, 0.f, 0.f, 0.f, 1.f);
            glActiveTexture(GL_TEXTURE0);
            glBindTexture(GL_TEXTURE_2D, srcLinear);
            glUniform1i(uHalExt_.linearTex, 0);
            glUniform1f(uHalExt_.linearScale, linearScale_);
            glUniform1f(uHalExt_.filmScale, filmScale_);
            glUniform1f(uHalExt_.vignette, look.filmVignette);
            glUniform1f(uHalExt_.halThr, look.filmHalThr);
            glUniform2f(uHalExt_.texelSize, 1.0f / halW_, 1.0f / halH_);
            glDrawArrays(GL_TRIANGLES, 0, 3);

            glUseProgram(blurProg_);
            glUniform1i(uBlur_.flipY, 0);
            glUniform1i(uBlur_.rotDeg, 0);
            glUniform4f(uBlur_.texRange, 0.f, 1.f, 0.f, 1.f);
            glUniform4f(uBlur_.stabParams, 0.f, 0.f, 0.f, 1.f);

            // Two separable passes create a wide, organic red halation scatter (~2.5% frame width)
            for (int iter = 0; iter < 2; ++iter) {
                float stepMul = (iter == 0) ? 2.0f : 3.5f;
                glBindFramebuffer(GL_FRAMEBUFFER, halFboB_);
                glActiveTexture(GL_TEXTURE0);
                glBindTexture(GL_TEXTURE_2D, halTexA_);
                glUniform1i(uBlur_.srcTex, 0);
                glUniform2f(uBlur_.dir, stepMul / halW_, 0.0f);
                glDrawArrays(GL_TRIANGLES, 0, 3);

                glBindFramebuffer(GL_FRAMEBUFFER, halFboA_);
                glActiveTexture(GL_TEXTURE0);
                glBindTexture(GL_TEXTURE_2D, halTexB_);
                glUniform1i(uBlur_.srcTex, 0);
                glUniform2f(uBlur_.dir, 0.0f, stepMul / halH_);
                glDrawArrays(GL_TRIANGLES, 0, 3);
            }
        }
    }

    glBindFramebuffer(GL_FRAMEBUFFER, 0);
    glBindVertexArray(0);
    preparedThisFrame_ = true;
}

static inline void applyDigitalZoomRange(float digitalZoom,
                                         float& xMin, float& xMax,
                                         float& yMin, float& yMax) {
    float z = std::max(digitalZoom, 1.0f);
    if (z <= 1.001f) return;
    float cx = 0.5f * (xMin + xMax);
    float cy = 0.5f * (yMin + yMax);
    float hx = 0.5f * (xMax - xMin) / z;
    float hy = 0.5f * (yMax - yMin) / z;
    xMin = cx - hx;
    xMax = cx + hx;
    yMin = cy - hy;
    yMax = cy + hy;
}

void FilmRenderer::drawComposite(GLuint lutTex, int lutSize,
                                 const LookParams& look,
                                 bool flipY,
                                 bool allowScopes,
                                 bool allowLut,
                                 float xMin, float xMax, float yMin, float yMax,
                                 int outPixelW, int outPixelH,
                                 float frameSeed,
                                 int rotDeg,
                                 bool allowStab) {
    if (!ready_ || !preparedThisFrame_) return;

    applyDigitalZoomRange(look.digitalZoom, xMin, xMax, yMin, yMax);
    const GLuint srcLinear = activeLinearTex_ ? activeLinearTex_ : linearTex_;

    glBindVertexArray(meshVao_);
    glUseProgram(compositeProg_);
    glUniform1i(uComp_.flipY, flipY ? 1 : 0);
    glUniform1i(uComp_.rotDeg, rotDeg);
    glUniform4f(uComp_.texRange, xMin, xMax, yMin, yMax);
    const bool useStab = allowStab && look.stabMesh.enabled && look.stabMesh.cropScale > 1.001f;
    glUniform1i(uComp_.stabEnabled, useStab ? 1 : 0);
    const float sensorAspect = (look.stabMesh.sensorAspect > 0.1f)
        ? look.stabMesh.sensorAspect
        : (float(linearW_) / float(std::max(linearH_, 1)));
    glUniform1f(uComp_.sensorAspect, sensorAspect);
    if (useStab) {
        glUniform4fv(uComp_.rowStab, kStabMeshRows, look.stabMesh.rowParams);
    }

    glActiveTexture(GL_TEXTURE0);
    glBindTexture(GL_TEXTURE_2D, srcLinear);
    glUniform1i(uComp_.linearTex, 0);

    glActiveTexture(GL_TEXTURE1);
    glBindTexture(GL_TEXTURE_2D, halTexA_);
    glUniform1i(uComp_.halTex, 1);

    glActiveTexture(GL_TEXTURE2);
    glBindTexture(GL_TEXTURE_3D, lutTex);
    glUniform1i(uComp_.lut, 2);

    glActiveTexture(GL_TEXTURE3);
    glBindTexture(GL_TEXTURE_2D, (hasChromaPyr_ && chromaTexA_) ? chromaTexA_ : srcLinear);
    glUniform1i(uComp_.chromaPyrTex, 3);

    glUniform1f(uComp_.linearScale, linearScale_);
    glUniform2f(uComp_.linearTexel, 1.0f / linearW_, 1.0f / linearH_);
    glUniform2f(uComp_.outRes, float(outPixelW), float(outPixelH));
    const float effZoom = std::max(look.digitalZoom, 1.0f) * (useStab ? look.stabMesh.cropScale : 1.0f);
    // Keep 9-tap Catmull-Rom bicubic strictly for actual user digital zoom (or zoomed stills),
    // never triggered accidentally by live EIS crop margins.
    const bool useBicubic = (look.digitalZoom > 1.15f) || (!allowStab && look.digitalZoom > 1.05f);
    glUniform1f(uComp_.digitalZoom, effZoom);
    glUniform1i(uComp_.useBicubic, useBicubic ? 1 : 0);
    glUniform1f(uComp_.sharpen, look.sharpen);
    glUniform1f(uComp_.denoise, look.lumaDenoise);
    glUniform1f(uComp_.chromaStrength, hasChromaPyr_ ? look.chromaDenoise : 0.0f);
    glUniform1f(uComp_.shotS, look.noiseShotS);
    glUniform1f(uComp_.readO, look.noiseReadO);

    glUniform1i(uComp_.filmEnabled, look.filmEnabled ? 1 : 0);
    glUniform1f(uComp_.filmScale, filmScale_);
    glUniform1f(uComp_.vignette, look.filmVignette);
    glUniform1f(uComp_.halStrength, look.filmHalStrength);
    glUniform1f(uComp_.halThr, look.filmHalThr);
    glUniform3fv(uComp_.halTint, 1, look.filmHalTint);
    glUniform1f(uComp_.halInvScale, halIsFloat_ ? 1.0f : linearScale_);

    glUniform1i(uComp_.mono, look.filmMono ? 1 : 0);
    glUniform3fv(uComp_.monoMix, 1, look.filmMonoMix);

    int useLut = (allowLut && lutTex != 0 && lutSize > 1) ? 1 : 0;
    glUniform1i(uComp_.lutEnabled, useLut);
    glUniform1f(uComp_.lutSize, float(lutSize));
    glUniform1f(uComp_.lutStrength, look.filmLutStrength);

    glUniform1f(uComp_.grain, look.filmGrain);
    glUniform1f(uComp_.grainSize, look.filmGrainSize);
    glUniform1f(uComp_.frameSeed, frameSeed);

    glUniform1i(uComp_.logProfile, look.logProfile);
    glUniform1i(uComp_.scopes, allowScopes ? 1 : 0);
    glUniform1i(uComp_.falseColor, (allowScopes && look.falseColor) ? 1 : 0);
    glUniform1i(uComp_.zebras, (allowScopes && look.zebras) ? 1 : 0);
    glUniform1f(uComp_.zebraHi, look.zebraHi);
    glUniform1i(uComp_.peaking, (allowScopes && look.peaking) ? 1 : 0);
    glUniform1f(uComp_.peakGain, look.peakGain);

    glDrawElements(GL_TRIANGLES, meshIndexCount_, GL_UNSIGNED_SHORT, nullptr);
    glBindVertexArray(0);
}

bool FilmRenderer::captureStill(GLuint lutTex, int lutSize,
                                const LookParams& look,
                                float cropAspect,
                                std::vector<uint8_t>& outRgba,
                                int& outW, int& outH) {
    if (!ready_ || !preparedThisFrame_) return false;

    float sensorAspect = float(linearW_) / float(std::max(linearH_, 1));
    float xMin = 0.0f, xMax = 1.0f, yMin = 0.0f, yMax = 1.0f;
    outW = linearW_;
    outH = linearH_;

    if (cropAspect > 0.05f) {
        // Compute sensor-space crop corresponding to requested aspect (rotated upright afterward).
        float target = (linearW_ >= linearH_)
            ? ((cropAspect >= 1.0f) ? cropAspect : (1.0f / cropAspect))
            : ((cropAspect <= 1.0f) ? cropAspect : (1.0f / cropAspect));
        if (target > sensorAspect + 0.005f) {
            float hFrac = std::clamp(sensorAspect / target, 0.05f, 1.0f);
            yMin = 0.5f * (1.0f - hFrac);
            yMax = 1.0f - yMin;
            outH = std::max(64, int(std::lround(linearH_ * hFrac)) & ~1);
        } else if (target < sensorAspect - 0.005f) {
            float wFrac = std::clamp(target / sensorAspect, 0.05f, 1.0f);
            xMin = 0.5f * (1.0f - wFrac);
            xMax = 1.0f - xMin;
            outW = std::max(64, int(std::lround(linearW_ * wFrac)) & ~1);
        }
    }

    if (!stillFbo_ || stillW_ != outW || stillH_ != outH) {
        if (stillFbo_) { glDeleteFramebuffers(1, &stillFbo_); stillFbo_ = 0; }
        if (stillTex_) { glDeleteTextures(1, &stillTex_); stillTex_ = 0; }
        bool dummyFloat = false;
        if (!createFbo(outW, outH, false, stillFbo_, stillTex_, dummyFloat)) return false;
        stillW_ = outW;
        stillH_ = outH;
    }

    glBindFramebuffer(GL_FRAMEBUFFER, stillFbo_);
    glViewport(0, 0, outW, outH);
    // uFlipY = 0 keeps row 0 at FBO bottom so glReadPixels outputs top-down Android Bitmap order.
    // allowStab = false guarantees stills are never cropped by live video EIS.
    drawComposite(lutTex, lutSize, look,
                  /*flipY=*/false,
                  /*allowScopes=*/false,
                  /*allowLut=*/true,
                  xMin, xMax, yMin, yMax,
                  outW, outH,
                  float(frameCounter_ % 997),
                  /*rotDeg=*/0,
                  /*allowStab=*/false);

    glFinish();
    outRgba.resize(size_t(outW) * size_t(outH) * 4);
    glPixelStorei(GL_PACK_ALIGNMENT, 1);
    glReadPixels(0, 0, outW, outH, GL_RGBA, GL_UNSIGNED_BYTE, outRgba.data());
    glBindFramebuffer(GL_FRAMEBUFFER, 0);
    return true;
}
