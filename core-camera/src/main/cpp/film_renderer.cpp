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

uniform float uLinearScale;
uniform vec2 uLinearTexel;
uniform vec2 uOutRes;
uniform float uDigitalZoom;
uniform float uSharpen;
uniform float uDenoise;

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
    if (uDigitalZoom <= 1.05) {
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

// Gain-aware edge-preserving bilateral denoise in exposure-normalized linear RGB
// with 3x stronger chroma smoothing (erases high-ISO shadow color blotches while
// preserving fine luminance edges and intentional film grain added later).
vec3 bilateralDenoiseLinear(vec3 centerRgb, vec2 uv, float strength, float gainScale, float zoomFactor) {
    float k = clamp(strength, 0.0, 1.0);
    float g = max(gainScale, 0.25);
    float z = max(zoomFactor, 1.0);
    vec3 scaledCenter = centerRgb * g;
    float cLuma = dot(scaledCenter, vec3(0.2126, 0.7152, 0.0722));
    vec3 cChroma = scaledCenter - vec3(cLuma);

    // Thresholds are calibrated in exposure-normalized linear space so shadows stay
    // effectively denoised even when Auto-Key or EV push lifts a dim raw frame.
    float zoomLumaGuard = mix(1.0, 0.80, clamp((z - 1.0) * 0.5, 0.0, 1.0));
    float sigLuma = mix(0.018, 0.075, k) * (0.45 + sqrt(max(cLuma, 0.004)) * 1.35) * zoomLumaGuard;
    float sigChroma = sigLuma * 3.0;
    float inv2L2 = 0.5 / max(sigLuma * sigLuma, 1e-6);
    float inv2C2 = 0.5 / max(sigChroma * sigChroma, 1e-6);
    // Shrink spatial step gently under digital zoom so magnified pixels don't smear into tiles.
    float stepMul = mix(1.05, 1.65, k) * mix(1.0, 1.0 / sqrt(z), 0.75);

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

    float cleanLuma = mix(cLuma, lumaAcc / lumaW, mix(0.40, 0.86, k));
    vec3 cleanChroma = mix(cChroma, chromaAcc / chromaW, mix(0.68, 0.96, k));
    return max((vec3(cleanLuma) + cleanChroma) / g, vec3(0.0));
}

void main() {
    vec3 rgb = sampleLinearBicubic(vUv);

    if (uDenoise > 0.001) {
        float effGain = (uFilmEnabled == 1) ? max(uFilmScale, 0.25) : 1.0;
        rgb = bilateralDenoiseLinear(rgb, vUv, uDenoise, effGain, uDigitalZoom);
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
    float sigma = 0.022 + sqrt(max(refLum, 0.002)) * 0.12;
    float ratio = err / max(sigma, 0.005);
    float r2 = ratio * ratio;
    float w = 1.0 / (1.0 + r2 * r2);
    w *= (1.0 - smoothstep(1.6, 2.8, ratio));

    vec3 blended = (acc * accW + curRaw * w) / max(accW + w, 1e-4);
    float nextW = (uUseAlphaWeight == 1) ? (accW + w) : 1.0;
    fragColor = vec4(max(blended, vec3(0.0)), nextW);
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
    debayerProg_   = compileProgram(kQuadVs, kDebayerFs);
    yuvLinearProg_ = compileProgram(kQuadVs, kYuvLinearFs);
    keyProg_       = compileProgram(kQuadVs, kKeyFs);
    halExtractProg_= compileProgram(kQuadVs, kHalExtractFs);
    blurProg_      = compileProgram(kQuadVs, kBlurFs);
    compositeProg_ = compileProgram(kQuadVs, kCompositeFs);
    copyProg_      = compileProgram(kQuadVs, kCopyFs);
    burstMergeProg_= compileProgram(kQuadVs, kBurstMergeFs);
    ready_ = (debayerProg_ && yuvLinearProg_ && keyProg_ && halExtractProg_ &&
              blurProg_ && compositeProg_ && copyProg_ && burstMergeProg_);
    if (!ready_) {
        LOGE("FilmRenderer init failed");
        destroy();
        return false;
    }
    LOGI("FilmRenderer programs initialized");
    return true;
}

void FilmRenderer::releaseFbos() {
    auto delFbo = [](GLuint& fbo, GLuint& tex) {
        if (fbo) { glDeleteFramebuffers(1, &fbo); fbo = 0; }
        if (tex) { glDeleteTextures(1, &tex); tex = 0; }
    };
    delFbo(linearFbo_, linearTex_);
    delFbo(keyFbo_, keyTex_);
    delFbo(halFboA_, halTexA_);
    delFbo(halFboB_, halTexB_);
    delFbo(stillFbo_, stillTex_);
    delFbo(burstRefFbo_, burstRefTex_);
    delFbo(burstAccFboA_, burstAccTexA_);
    delFbo(burstAccFboB_, burstAccTexB_);
    stillW_ = stillH_ = 0;
    burstActiveOnA_ = true;
    burstAccCount_ = 0.0f;
}

void FilmRenderer::destroy() {
    releaseFbos();
    auto delProg = [](GLuint& p) { if (p) { glDeleteProgram(p); p = 0; } };
    delProg(debayerProg_);
    delProg(yuvLinearProg_);
    delProg(keyProg_);
    delProg(halExtractProg_);
    delProg(blurProg_);
    delProg(compositeProg_);
    delProg(copyProg_);
    delProg(burstMergeProg_);
    if (vao_) { glDeleteVertexArrays(1, &vao_); vao_ = 0; }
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

void FilmRenderer::renderLinearRaw(GLuint rawTex, GLuint shadingTex, const LookParams& look) {
    glBindVertexArray(vao_);
    glDisable(GL_BLEND);

    // Pass 1: Debayer + lens shading + WB + ColorMat -> linearFbo_
    glBindFramebuffer(GL_FRAMEBUFFER, linearFbo_);
    glViewport(0, 0, linearW_, linearH_);
    glUseProgram(debayerProg_);
    glUniform1i(glGetUniformLocation(debayerProg_, "uFlipY"), 0);
    glUniform1i(glGetUniformLocation(debayerProg_, "uRotDeg"), 0);
    glUniform4f(glGetUniformLocation(debayerProg_, "uTexRange"), 0.f, 1.f, 0.f, 1.f);
    glUniform4f(glGetUniformLocation(debayerProg_, "uStabParams"), 0.f, 0.f, 0.f, 1.f);
    glActiveTexture(GL_TEXTURE0);
    glBindTexture(GL_TEXTURE_2D, rawTex);
    glUniform1i(glGetUniformLocation(debayerProg_, "uRawTex"), 0);
    glActiveTexture(GL_TEXTURE3);
    glBindTexture(GL_TEXTURE_2D, shadingTex);
    glUniform1i(glGetUniformLocation(debayerProg_, "uShadingMap"), 3);
    glUniform2i(glGetUniformLocation(debayerProg_, "uRawSize"), rawW_, rawH_);
    glUniform1i(glGetUniformLocation(debayerProg_, "uCfa"), cfa_);
    const float effBlack = (look.dynamicBlack >= 0.0f) ? look.dynamicBlack : black_;
    const float effWhite = (look.dynamicWhite > effBlack + 1.0f) ? look.dynamicWhite : white_;
    glUniform1f(glGetUniformLocation(debayerProg_, "uBlack"), effBlack);
    glUniform1f(glGetUniformLocation(debayerProg_, "uWhite"), effWhite);
    glUniform3fv(glGetUniformLocation(debayerProg_, "uWbGain"), 1, look.wbGain);
    glUniform3fv(glGetUniformLocation(debayerProg_, "uClipNorm"), 1, look.rawClipNorm);
    float colMajor[9];
    for (int r = 0; r < 3; ++r) {
        for (int c = 0; c < 3; ++c) {
            colMajor[c * 3 + r] = look.colorMat[r * 3 + c];
        }
    }
    glUniformMatrix3fv(glGetUniformLocation(debayerProg_, "uColorMat"), 1, GL_FALSE, colMajor);
    glUniform1i(glGetUniformLocation(debayerProg_, "uShading"),
                (look.lensShadingOn && shadingTex != 0) ? 1 : 0);
    glUniform1i(glGetUniformLocation(debayerProg_, "uHotPixel"), look.hotPixel);
    glUniform1f(glGetUniformLocation(debayerProg_, "uDenoise"), look.denoise);
    glUniform1f(glGetUniformLocation(debayerProg_, "uOutInvScale"), 1.0f / linearScale_);
    glDrawArrays(GL_TRIANGLES, 0, 3);
}

void FilmRenderer::renderLinearYuv(GLuint yTex, GLuint uTex, GLuint vTex, const LookParams& look) {
    glBindVertexArray(vao_);
    glDisable(GL_BLEND);

    // Pass 1B: Full-range YUV420 -> sRGB -> linear sRGB + warmth bias -> linearFbo_
    glBindFramebuffer(GL_FRAMEBUFFER, linearFbo_);
    glViewport(0, 0, linearW_, linearH_);
    glUseProgram(yuvLinearProg_);
    glUniform1i(glGetUniformLocation(yuvLinearProg_, "uFlipY"), 0);
    glUniform1i(glGetUniformLocation(yuvLinearProg_, "uRotDeg"), 0);
    glUniform4f(glGetUniformLocation(yuvLinearProg_, "uTexRange"), 0.f, 1.f, 0.f, 1.f);
    glUniform4f(glGetUniformLocation(yuvLinearProg_, "uStabParams"), 0.f, 0.f, 0.f, 1.f);

    glActiveTexture(GL_TEXTURE0);
    glBindTexture(GL_TEXTURE_2D, yTex);
    glUniform1i(glGetUniformLocation(yuvLinearProg_, "uYTex"), 0);

    glActiveTexture(GL_TEXTURE1);
    glBindTexture(GL_TEXTURE_2D, uTex);
    glUniform1i(glGetUniformLocation(yuvLinearProg_, "uUTex"), 1);

    glActiveTexture(GL_TEXTURE2);
    glBindTexture(GL_TEXTURE_2D, vTex);
    glUniform1i(glGetUniformLocation(yuvLinearProg_, "uVTex"), 2);

    glUniform3fv(glGetUniformLocation(yuvLinearProg_, "uWbGain"), 1, look.wbGain);
    glUniform1f(glGetUniformLocation(yuvLinearProg_, "uOutInvScale"), 1.0f / linearScale_);
    glDrawArrays(GL_TRIANGLES, 0, 3);
}

void FilmRenderer::blitTexture(GLuint srcTex, GLuint dstFbo, int w, int h) {
    glBindVertexArray(vao_);
    glDisable(GL_BLEND);
    glBindFramebuffer(GL_FRAMEBUFFER, dstFbo);
    glViewport(0, 0, w, h);
    glUseProgram(copyProg_);
    glUniform1i(glGetUniformLocation(copyProg_, "uFlipY"), 0);
    glUniform1i(glGetUniformLocation(copyProg_, "uRotDeg"), 0);
    glUniform4f(glGetUniformLocation(copyProg_, "uTexRange"), 0.f, 1.f, 0.f, 1.f);
    glUniform4f(glGetUniformLocation(copyProg_, "uStabParams"), 0.f, 0.f, 0.f, 1.f);
    glActiveTexture(GL_TEXTURE0);
    glBindTexture(GL_TEXTURE_2D, srcTex);
    glUniform1i(glGetUniformLocation(copyProg_, "uSrcTex"), 0);
    glDrawArrays(GL_TRIANGLES, 0, 3);
}

void FilmRenderer::prepareFrame(GLuint rawTex, GLuint shadingTex, const LookParams& look) {
    if (!ready_ || !linearFbo_ || !rawTex) return;
    ++frameCounter_;
    renderLinearRaw(rawTex, shadingTex, look);
    runFilmAnalysisPasses(look);
}

void FilmRenderer::prepareYuvFrame(GLuint yTex, GLuint uTex, GLuint vTex, const LookParams& look) {
    if (!ready_ || !linearFbo_ || !yTex || !uTex || !vTex) return;
    ++frameCounter_;
    renderLinearYuv(yTex, uTex, vTex, look);
    runFilmAnalysisPasses(look);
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

bool FilmRenderer::accumulateBurstFromLinear(float shiftUvX, float shiftUvY) {
    if (!burstRefFbo_ || !burstAccFboA_ || !burstAccFboB_) return false;
    GLuint srcAccTex = burstActiveOnA_ ? burstAccTexA_ : burstAccTexB_;
    GLuint dstAccFbo = burstActiveOnA_ ? burstAccFboB_ : burstAccFboA_;

    glBindVertexArray(vao_);
    glDisable(GL_BLEND);
    glBindFramebuffer(GL_FRAMEBUFFER, dstAccFbo);
    glViewport(0, 0, linearW_, linearH_);
    glUseProgram(burstMergeProg_);
    glUniform1i(glGetUniformLocation(burstMergeProg_, "uFlipY"), 0);
    glUniform1i(glGetUniformLocation(burstMergeProg_, "uRotDeg"), 0);
    glUniform4f(glGetUniformLocation(burstMergeProg_, "uTexRange"), 0.f, 1.f, 0.f, 1.f);
    glUniform4f(glGetUniformLocation(burstMergeProg_, "uStabParams"), 0.f, 0.f, 0.f, 1.f);

    glActiveTexture(GL_TEXTURE0);
    glBindTexture(GL_TEXTURE_2D, burstRefTex_);
    glUniform1i(glGetUniformLocation(burstMergeProg_, "uRefTex"), 0);

    glActiveTexture(GL_TEXTURE1);
    glBindTexture(GL_TEXTURE_2D, srcAccTex);
    glUniform1i(glGetUniformLocation(burstMergeProg_, "uAccTex"), 1);

    glActiveTexture(GL_TEXTURE2);
    glBindTexture(GL_TEXTURE_2D, linearTex_);
    glUniform1i(glGetUniformLocation(burstMergeProg_, "uCurTex"), 2);

    glUniform2f(glGetUniformLocation(burstMergeProg_, "uShiftUv"), shiftUvX, shiftUvY);
    glUniform2f(glGetUniformLocation(burstMergeProg_, "uTexel"), 1.0f / linearW_, 1.0f / linearH_);
    glUniform1f(glGetUniformLocation(burstMergeProg_, "uLinearScale"), linearScale_);
    glUniform1f(glGetUniformLocation(burstMergeProg_, "uAccWeight"), burstAccCount_);
    glUniform1i(glGetUniformLocation(burstMergeProg_, "uUseAlphaWeight"), linearIsFloat_ ? 1 : 0);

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
    return accumulateBurstFromLinear(shiftUvX, shiftUvY);
}

bool FilmRenderer::accumulateBurstYuv(GLuint yTex, GLuint uTex, GLuint vTex, const LookParams& look,
                                      float shiftUvX, float shiftUvY) {
    if (!ready_ || !linearFbo_ || !yTex || !uTex || !vTex) return false;
    renderLinearYuv(yTex, uTex, vTex, look);
    return accumulateBurstFromLinear(shiftUvX, shiftUvY);
}

bool FilmRenderer::finalizeBurstStill(GLuint lutTex, int lutSize,
                                      const LookParams& look,
                                      float cropAspect,
                                      std::vector<uint8_t>& outRgba,
                                      int& outW, int& outH) {
    if (!ready_ || !linearFbo_ || burstAccCount_ < 1.0f) return false;
    GLuint finalAccTex = burstActiveOnA_ ? burstAccTexA_ : burstAccTexB_;
    blitTexture(finalAccTex, linearFbo_, linearW_, linearH_);
    runFilmAnalysisPasses(look);
    return captureStill(lutTex, lutSize, look, cropAspect, outRgba, outW, outH);
}

void FilmRenderer::runFilmAnalysisPasses(const LookParams& look) {
    if (look.filmEnabled) {
        // 2. Auto-Key exposure metering: downsample 4x4 per cell to 16x12 RGBA8
        if (look.filmAutoKeyOn) {
            glBindFramebuffer(GL_FRAMEBUFFER, keyFbo_);
            glViewport(0, 0, kKeyW, kKeyH);
            glUseProgram(keyProg_);
            glUniform1i(glGetUniformLocation(keyProg_, "uFlipY"), 0);
            glUniform1i(glGetUniformLocation(keyProg_, "uRotDeg"), 0);
            glUniform4f(glGetUniformLocation(keyProg_, "uTexRange"), 0.f, 1.f, 0.f, 1.f);
            glUniform4f(glGetUniformLocation(keyProg_, "uStabParams"), 0.f, 0.f, 0.f, 1.f);
            glActiveTexture(GL_TEXTURE0);
            glBindTexture(GL_TEXTURE_2D, linearTex_);
            glUniform1i(glGetUniformLocation(keyProg_, "uLinearTex"), 0);
            glUniform1f(glGetUniformLocation(keyProg_, "uLinearScale"), linearScale_);
            glUniform2f(glGetUniformLocation(keyProg_, "uCellSize"), 1.0f / kKeyW, 1.0f / kKeyH);
            glDrawArrays(GL_TRIANGLES, 0, 3);

            uint8_t buf[kKeyW * kKeyH * 4];
            glReadPixels(0, 0, kKeyW, kKeyH, GL_RGBA, GL_UNSIGNED_BYTE, buf);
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
        } else {
            filmScale_ = std::pow(2.0f, look.filmEvOffset);
        }

        // 3. Halation extract + 2-pass wide separable Gaussian blur
        if (look.filmHalStrength > 0.001f) {
            glBindFramebuffer(GL_FRAMEBUFFER, halFboA_);
            glViewport(0, 0, halW_, halH_);
            glUseProgram(halExtractProg_);
            glUniform1i(glGetUniformLocation(halExtractProg_, "uFlipY"), 0);
            glUniform1i(glGetUniformLocation(halExtractProg_, "uRotDeg"), 0);
            glUniform4f(glGetUniformLocation(halExtractProg_, "uTexRange"), 0.f, 1.f, 0.f, 1.f);
            glUniform4f(glGetUniformLocation(halExtractProg_, "uStabParams"), 0.f, 0.f, 0.f, 1.f);
            glActiveTexture(GL_TEXTURE0);
            glBindTexture(GL_TEXTURE_2D, linearTex_);
            glUniform1i(glGetUniformLocation(halExtractProg_, "uLinearTex"), 0);
            glUniform1f(glGetUniformLocation(halExtractProg_, "uLinearScale"), linearScale_);
            glUniform1f(glGetUniformLocation(halExtractProg_, "uFilmScale"), filmScale_);
            glUniform1f(glGetUniformLocation(halExtractProg_, "uVignette"), look.filmVignette);
            glUniform1f(glGetUniformLocation(halExtractProg_, "uHalThr"), look.filmHalThr);
            glUniform2f(glGetUniformLocation(halExtractProg_, "uTexelSize"), 1.0f / halW_, 1.0f / halH_);
            glDrawArrays(GL_TRIANGLES, 0, 3);

            glUseProgram(blurProg_);
            glUniform1i(glGetUniformLocation(blurProg_, "uFlipY"), 0);
            glUniform1i(glGetUniformLocation(blurProg_, "uRotDeg"), 0);
            glUniform4f(glGetUniformLocation(blurProg_, "uTexRange"), 0.f, 1.f, 0.f, 1.f);
            glUniform4f(glGetUniformLocation(blurProg_, "uStabParams"), 0.f, 0.f, 0.f, 1.f);
            GLint uSrc = glGetUniformLocation(blurProg_, "uSrcTex");
            GLint uDir = glGetUniformLocation(blurProg_, "uDir");

            // Two separable passes create a wide, organic red halation scatter (~2.5% frame width)
            for (int iter = 0; iter < 2; ++iter) {
                float stepMul = (iter == 0) ? 2.0f : 3.5f;
                glBindFramebuffer(GL_FRAMEBUFFER, halFboB_);
                glActiveTexture(GL_TEXTURE0);
                glBindTexture(GL_TEXTURE_2D, halTexA_);
                glUniform1i(uSrc, 0);
                glUniform2f(uDir, stepMul / halW_, 0.0f);
                glDrawArrays(GL_TRIANGLES, 0, 3);

                glBindFramebuffer(GL_FRAMEBUFFER, halFboA_);
                glActiveTexture(GL_TEXTURE0);
                glBindTexture(GL_TEXTURE_2D, halTexB_);
                glUniform1i(uSrc, 0);
                glUniform2f(uDir, 0.0f, stepMul / halH_);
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

    glBindVertexArray(vao_);
    glUseProgram(compositeProg_);
    glUniform1i(glGetUniformLocation(compositeProg_, "uFlipY"), flipY ? 1 : 0);
    glUniform1i(glGetUniformLocation(compositeProg_, "uRotDeg"), rotDeg);
    glUniform4f(glGetUniformLocation(compositeProg_, "uTexRange"), xMin, xMax, yMin, yMax);
    const bool useStab = allowStab && look.stabCropScale > 1.001f;
    if (useStab) {
        glUniform4f(glGetUniformLocation(compositeProg_, "uStabParams"),
                    look.stabShiftX, look.stabShiftY, look.stabRollRad, look.stabCropScale);
    } else {
        glUniform4f(glGetUniformLocation(compositeProg_, "uStabParams"), 0.f, 0.f, 0.f, 1.f);
    }

    glActiveTexture(GL_TEXTURE0);
    glBindTexture(GL_TEXTURE_2D, linearTex_);
    glUniform1i(glGetUniformLocation(compositeProg_, "uLinearTex"), 0);

    glActiveTexture(GL_TEXTURE1);
    glBindTexture(GL_TEXTURE_2D, halTexA_);
    glUniform1i(glGetUniformLocation(compositeProg_, "uHalTex"), 1);

    glActiveTexture(GL_TEXTURE2);
    glBindTexture(GL_TEXTURE_3D, lutTex);
    glUniform1i(glGetUniformLocation(compositeProg_, "uLut"), 2);

    glUniform1f(glGetUniformLocation(compositeProg_, "uLinearScale"), linearScale_);
    glUniform2f(glGetUniformLocation(compositeProg_, "uLinearTexel"), 1.0f / linearW_, 1.0f / linearH_);
    glUniform2f(glGetUniformLocation(compositeProg_, "uOutRes"), float(outPixelW), float(outPixelH));
    const float effZoom = std::max(look.digitalZoom, 1.0f) * (useStab ? look.stabCropScale : 1.0f);
    glUniform1f(glGetUniformLocation(compositeProg_, "uDigitalZoom"), effZoom);
    glUniform1f(glGetUniformLocation(compositeProg_, "uSharpen"), look.sharpen);
    glUniform1f(glGetUniformLocation(compositeProg_, "uDenoise"), look.denoise);

    glUniform1i(glGetUniformLocation(compositeProg_, "uFilmEnabled"), look.filmEnabled ? 1 : 0);
    glUniform1f(glGetUniformLocation(compositeProg_, "uFilmScale"), filmScale_);
    glUniform1f(glGetUniformLocation(compositeProg_, "uVignette"), look.filmVignette);
    glUniform1f(glGetUniformLocation(compositeProg_, "uHalStrength"), look.filmHalStrength);
    glUniform1f(glGetUniformLocation(compositeProg_, "uHalThr"), look.filmHalThr);
    glUniform3fv(glGetUniformLocation(compositeProg_, "uHalTint"), 1, look.filmHalTint);
    glUniform1f(glGetUniformLocation(compositeProg_, "uHalInvScale"), halIsFloat_ ? 1.0f : linearScale_);

    glUniform1i(glGetUniformLocation(compositeProg_, "uMono"), look.filmMono ? 1 : 0);
    glUniform3fv(glGetUniformLocation(compositeProg_, "uMonoMix"), 1, look.filmMonoMix);

    int useLut = (allowLut && lutTex != 0 && lutSize > 1) ? 1 : 0;
    glUniform1i(glGetUniformLocation(compositeProg_, "uLutEnabled"), useLut);
    glUniform1f(glGetUniformLocation(compositeProg_, "uLutSize"), float(lutSize));
    glUniform1f(glGetUniformLocation(compositeProg_, "uLutStrength"), look.filmLutStrength);

    glUniform1f(glGetUniformLocation(compositeProg_, "uGrain"), look.filmGrain);
    glUniform1f(glGetUniformLocation(compositeProg_, "uGrainSize"), look.filmGrainSize);
    glUniform1f(glGetUniformLocation(compositeProg_, "uFrameSeed"), frameSeed);

    glUniform1i(glGetUniformLocation(compositeProg_, "uLogProfile"), look.logProfile);
    glUniform1i(glGetUniformLocation(compositeProg_, "uScopes"), allowScopes ? 1 : 0);
    glUniform1i(glGetUniformLocation(compositeProg_, "uFalseColor"), (allowScopes && look.falseColor) ? 1 : 0);
    glUniform1i(glGetUniformLocation(compositeProg_, "uZebras"), (allowScopes && look.zebras) ? 1 : 0);
    glUniform1f(glGetUniformLocation(compositeProg_, "uZebraHi"), look.zebraHi);
    glUniform1i(glGetUniformLocation(compositeProg_, "uPeaking"), (allowScopes && look.peaking) ? 1 : 0);
    glUniform1f(glGetUniformLocation(compositeProg_, "uPeakGain"), look.peakGain);

    glDrawArrays(GL_TRIANGLES, 0, 3);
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
