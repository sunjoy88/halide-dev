#include "gl_debayer.h"

#include <android/native_window.h>

#include "log_util.h"

namespace {

const char* kVert = R"(#version 300 es
uniform vec4 uTexRange;
uniform int uRotDeg;
uniform vec4 uStabParams; // shiftX, shiftY, rollRad, cropScale
out vec2 vUv;
void main() {
    // Fullscreen triangle from gl_VertexID, no buffers needed.
    vec2 pos = vec2(float((gl_VertexID & 1) << 2) - 1.0,
                    float((gl_VertexID & 2) << 1) - 1.0);
    vec2 uv = pos * 0.5 + 0.5;
    // Flip Y so row 0 (sensor top) lands at the top of the window.
    uv.y = 1.0 - uv.y;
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
    gl_Position = vec4(pos, 0.0, 1.0);
}
)";

const char* kFrag = R"(#version 300 es
precision highp float;
precision highp int;
precision highp usampler2D;
precision highp sampler3D;
uniform usampler2D uRaw;
uniform vec2 uRawSize;
uniform float uBlack;
uniform float uInvRange;
uniform float uRange;      // white - black: parameterizes the log curve per sensor
uniform int uCfa;
uniform int uLog;          // 0 CINE_FLAT, 1 CINE_STD, 2 REC709, 3 ACES_CCT
uniform int uFalseColor;
uniform int uZebra;
uniform float uZebraHi;
uniform int uPeak;
uniform float uPeakGain;
uniform vec3 uWbGain;     // per-channel white-balance gain, applied before uColorMat
uniform vec3 uClipNorm;   // per-channel normalized hardware clip ceiling (0.05..1.0)
uniform mat3 uColorMat;    // IDT: linear camera RGB -> working RGB, identity = off
uniform sampler3D uLut;
uniform int uLutEnabled;
uniform float uLutSize;
uniform int uHotPixel;
uniform float uSharpen;
uniform float uDenoise;
uniform int uShading;
uniform sampler2D uShadingMap;
in vec2 vUv;
out vec4 oColor;

float fetchRaw(ivec2 p) {
    p = clamp(p, ivec2(0), ivec2(uRawSize) - 1);
    return float(texelFetch(uRaw, p, 0).r);
}
float fetchPx(ivec2 p) {
    float v = fetchRaw(p);
    if (uHotPixel == 1) {
        // Same-color Bayer neighbors are 2 px away. Clamp true outliers
        // (hot/dead photosites) to the neighborhood range; leaves normal detail.
        float n0 = fetchRaw(p + ivec2(2, 0));
        float n1 = fetchRaw(p - ivec2(2, 0));
        float n2 = fetchRaw(p + ivec2(0, 2));
        float n3 = fetchRaw(p - ivec2(0, 2));
        float mx = max(max(n0, n1), max(n2, n3));
        float mn = min(min(n0, n1), min(n2, n3));
        v = clamp(v, mn, mx);
    }
    return (v - uBlack) * uInvRange;
}

vec3 decodeCell(ivec2 cell) {
    float p00 = fetchPx(cell);
    float p10 = fetchPx(cell + ivec2(1, 0));
    float p01 = fetchPx(cell + ivec2(0, 1));
    float p11 = fetchPx(cell + ivec2(1, 1));
    vec3 rgb;
    if (uCfa == 0)      rgb = vec3(p00, (p10 + p01) * 0.5, p11); // RGGB
    else if (uCfa == 1) rgb = vec3(p10, (p00 + p11) * 0.5, p01); // GRBG
    else if (uCfa == 2) rgb = vec3(p01, (p00 + p11) * 0.5, p10); // GBRG
    else                rgb = vec3(p11, (p10 + p01) * 0.5, p00); // BGGR
    return clamp(rgb, 0.0, 1.0);
}

float lumaAt(ivec2 cell) {
    vec3 c = decodeCell(cell);
    return dot(c, vec3(0.2126, 0.7152, 0.0722));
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
    vec3 uWeight = inv * inv;
    float uSum = uWeight.r + uWeight.g + uWeight.b;
    float maxCh = max(wbRgb.r, max(wbRgb.g, wbRgb.b));
    float unclippedEst = (uSum > 1e-4) ? (dot(wbRgb, uWeight) / uSum) : maxCh;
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

// Layer 2: Post-matrix highlight magenta safety net.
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

vec3 applyLog(vec3 x) {
    if (uLog == 0) {
        // Differential flat log: full sensor range mapped into [0,1].
        return clamp(log2(x * uRange + 1.0) / log2(uRange + 1.0), 0.0, 1.0);
    } else if (uLog == 1) {
        return clamp(log2(x * 255.0 + 1.0) * 0.125, 0.0, 1.0);
    } else if (uLog == 3) {
        // ACEScct piecewise encode.
        vec3 lo = 10.5402377416545 * x + 0.0729055341958355;
        vec3 hi = (log2(max(x, vec3(1e-10))) + 9.72) / 17.52;
        return clamp(mix(hi, lo, step(x, vec3(0.0078125))), 0.0, 1.0);
    }
    // Rec709 OETF (uLog == 2, default).
    vec3 lo = 4.5 * x;
    vec3 hi = 1.099 * pow(max(x, vec3(1e-6)), vec3(0.45)) - 0.099;
    return clamp(mix(hi, lo, step(x, vec3(0.018))), 0.0, 1.0);
}

vec3 falseColorMap(float e) {
    if (e < 0.025) return vec3(0.45, 0.0, 0.85);   // crushed blacks
    if (e < 0.10)  return vec3(0.10, 0.25, 0.95);  // deep shadow
    if (e >= 0.94) return vec3(1.0, 0.05, 0.05);   // clipping
    if (e >= 0.86) return vec3(1.0, 0.55, 0.05);   // near clip
    if (e >= 0.77) return vec3(1.0, 0.95, 0.10);   // highlights
    if (e > 0.52 && e < 0.60) return vec3(1.0, 0.55, 0.75); // skin key
    if (e > 0.38 && e < 0.45) return vec3(0.15, 0.85, 0.20); // 18% gray
    return vec3(e, e, e);
}

void main() {
    vec2 rawPos = vUv * uRawSize * 0.5 - 0.5;
    vec2 cellF = floor(rawPos);
    vec2 frac = clamp(rawPos - cellF, 0.0, 1.0);
    ivec2 cell = ivec2(cellF) * 2;
    vec3 c00 = decodeCell(cell);
    vec3 c10 = decodeCell(cell + ivec2(2, 0));
    vec3 c01 = decodeCell(cell + ivec2(0, 2));
    vec3 c11 = decodeCell(cell + ivec2(2, 2));
    vec3 rgb = mix(mix(c00, c10, frac.x), mix(c01, c11, frac.x), frac.y);
    if (uDenoise > 0.0) {
        float k = clamp(uDenoise, 0.0, 1.0);
        float cL = dot(rgb, vec3(0.2126, 0.7152, 0.0722));
        vec3 cC = rgb - vec3(cL);
        float sigL = mix(0.018, 0.075, k) * (0.45 + sqrt(max(cL, 0.004)) * 1.35);
        float sigC = sigL * 3.0;
        float inv2L2 = 0.5 / max(sigL * sigL, 1e-6);
        float inv2C2 = 0.5 / max(sigC * sigC, 1e-6);
        float accL = cL;
        float wSumL = 1.0;
        vec3 accC = cC;
        float wSumC = 1.0;
        const ivec2 offs[8] = ivec2[8](
            ivec2( 2,  0), ivec2(-2,  0), ivec2( 0,  2), ivec2( 0, -2),
            ivec2( 2,  2), ivec2(-2,  2), ivec2( 2, -2), ivec2(-2, -2)
        );
        const float sw[8] = float[8](0.85, 0.85, 0.85, 0.85, 0.55, 0.55, 0.55, 0.55);
        for (int i = 0; i < 8; ++i) {
            vec3 n = decodeCell(cell + offs[i]);
            float nL = dot(n, vec3(0.2126, 0.7152, 0.0722));
            vec3 nC = n - vec3(nL);
            float dL = nL - cL;
            vec3 dC = nC - cC;
            float wL = sw[i] * exp(-dL * dL * inv2L2);
            float wC = sw[i] * exp(-(dL * dL * inv2L2 * 0.25 + dot(dC, dC) * inv2C2));
            accL += nL * wL;
            wSumL += wL;
            accC += nC * wC;
            wSumC += wC;
        }
        float cleanL = mix(cL, accL / wSumL, mix(0.40, 0.90, k));
        vec3 cleanC = mix(cC, accC / wSumC, mix(0.68, 0.96, k));
        rgb = clamp(vec3(cleanL) + cleanC, 0.0, 1.0);
    }
    if (uSharpen > 0.0) {
        vec3 na = decodeCell(cell + ivec2(2, 0));
        vec3 nb = decodeCell(cell - ivec2(2, 0));
        vec3 nc = decodeCell(cell + ivec2(0, 2));
        vec3 nd = decodeCell(cell - ivec2(0, 2));
        vec3 blur = (na + nb + nc + nd) * 0.25;
        rgb = clamp(rgb + uSharpen * (rgb - blur), 0.0, 1.0);
    }
    vec3 rawRgb = clamp(rgb, 0.0, 1.0);
    vec3 shading = (uShading == 1) ? max(texture(uShadingMap, vUv).rgb, vec3(0.001)) : vec3(1.0);
    vec3 effGain = shading * max(uWbGain, vec3(0.001));
    rgb = reconstructHighlights(rawRgb, effGain, uClipNorm);
    rgb = max(uColorMat * rgb, vec3(0.0));
    rgb = suppressHighlightMagenta(rgb, rawRgb, effGain, uClipNorm);
    vec3 enc = applyLog(rgb);
    float eLuma = dot(enc, vec3(0.2126, 0.7152, 0.0722));
    vec3 outc = enc;

    if (uLutEnabled == 1) {
        vec3 coord = clamp(enc, 0.0, 1.0) * ((uLutSize - 1.0) / uLutSize) + (0.5 / uLutSize);
        outc = texture(uLut, coord).rgb;
    }
    if (uFalseColor == 1) {
        outc = falseColorMap(eLuma);
    }
    if (uZebra == 1 && eLuma >= uZebraHi) {
        float stripe = step(0.5, fract((gl_FragCoord.x + gl_FragCoord.y) / 14.0));
        outc = mix(outc, vec3(stripe), 0.85);
    }
    if (uPeak == 1) {
        float c = lumaAt(cell);
        float lap = abs(4.0 * c
                        - lumaAt(cell + ivec2(2, 0)) - lumaAt(cell - ivec2(2, 0))
                        - lumaAt(cell + ivec2(0, 2)) - lumaAt(cell - ivec2(0, 2)));
        float edge = smoothstep(0.10, 0.22, lap * uPeakGain);
        outc = mix(outc, vec3(1.0, 0.1, 0.1), edge);
    }
    oColor = vec4(outc, 1.0);
}
)";

}  // namespace

GLuint GlDebayer::compile(GLenum type, const char* src) {
    GLuint sh = glCreateShader(type);
    glShaderSource(sh, 1, &src, nullptr);
    glCompileShader(sh);
    GLint ok = 0;
    glGetShaderiv(sh, GL_COMPILE_STATUS, &ok);
    if (!ok) {
        char log[1024];
        glGetShaderInfoLog(sh, sizeof(log), nullptr, log);
        LOGE("GlDebayer: shader compile failed: %s", log);
        glDeleteShader(sh);
        return 0;
    }
    return sh;
}

bool GlDebayer::initContext() {
    display_ = eglGetDisplay(EGL_DEFAULT_DISPLAY);
    if (display_ == EGL_NO_DISPLAY || !eglInitialize(display_, nullptr, nullptr)) {
        LOGE("GlDebayer: eglInitialize failed");
        return false;
    }
    const EGLint cfgAttr[] = {
        EGL_RENDERABLE_TYPE, EGL_OPENGL_ES3_BIT,
        EGL_SURFACE_TYPE, EGL_WINDOW_BIT | EGL_PBUFFER_BIT,
        EGL_RED_SIZE, 8, EGL_GREEN_SIZE, 8, EGL_BLUE_SIZE, 8,
        EGL_RECORDABLE_ANDROID, 1,
        EGL_NONE,
    };
    EGLint numCfg = 0;
    if (!eglChooseConfig(display_, cfgAttr, &config_, 1, &numCfg) || numCfg == 0) {
        LOGE("GlDebayer: no recordable ES3 config");
        return false;
    }
    const EGLint ctxAttr[] = {EGL_CONTEXT_CLIENT_VERSION, 3, EGL_NONE};
    context_ = eglCreateContext(display_, config_, EGL_NO_CONTEXT, ctxAttr);
    const EGLint pbAttr[] = {EGL_WIDTH, 1, EGL_HEIGHT, 1, EGL_NONE};
    pbuffer_ = eglCreatePbufferSurface(display_, config_, pbAttr);
    if (context_ == EGL_NO_CONTEXT || pbuffer_ == EGL_NO_SURFACE ||
        !eglMakeCurrent(display_, pbuffer_, pbuffer_, context_)) {
        LOGE("GlDebayer: context init failed 0x%x", eglGetError());
        return false;
    }
    presentationTime_ = reinterpret_cast<PFNEGLPRESENTATIONTIMEANDROIDPROC>(
        eglGetProcAddress("eglPresentationTimeANDROID"));

    GLuint vs = compile(GL_VERTEX_SHADER, kVert);
    GLuint fs = compile(GL_FRAGMENT_SHADER, kFrag);
    if (!vs || !fs) return false;
    program_ = glCreateProgram();
    glAttachShader(program_, vs);
    glAttachShader(program_, fs);
    glLinkProgram(program_);
    glDeleteShader(vs);
    glDeleteShader(fs);
    GLint linked = 0;
    glGetProgramiv(program_, GL_LINK_STATUS, &linked);
    if (!linked) {
        char log[1024];
        glGetProgramInfoLog(program_, sizeof(log), nullptr, log);
        LOGE("GlDebayer: link failed: %s", log);
        return false;
    }
    glGenVertexArrays(1, &vao_);
    glUseProgram(program_);
    glUniform1i(glGetUniformLocation(program_, "uRaw"), 0);
    glUniform1i(glGetUniformLocation(program_, "uLut"), 1);
    glUniform1i(glGetUniformLocation(program_, "uShadingMap"), 2);
    uLog_ = glGetUniformLocation(program_, "uLog");
    uFalse_ = glGetUniformLocation(program_, "uFalseColor");
    uZebra_ = glGetUniformLocation(program_, "uZebra");
    uZebraHi_ = glGetUniformLocation(program_, "uZebraHi");
    uPeak_ = glGetUniformLocation(program_, "uPeak");
    uPeakGain_ = glGetUniformLocation(program_, "uPeakGain");
    uBlack_ = glGetUniformLocation(program_, "uBlack");
    uInvRange_ = glGetUniformLocation(program_, "uInvRange");
    uRange_ = glGetUniformLocation(program_, "uRange");
    uColorMat_ = glGetUniformLocation(program_, "uColorMat");
    uWbGain_ = glGetUniformLocation(program_, "uWbGain");
    uClipNorm_ = glGetUniformLocation(program_, "uClipNorm");
    uHotPixel_ = glGetUniformLocation(program_, "uHotPixel");
    uSharpen_  = glGetUniformLocation(program_, "uSharpen");
    uDenoise_  = glGetUniformLocation(program_, "uDenoise");
    uShading_  = glGetUniformLocation(program_, "uShading");
    uLutEnabled_ = glGetUniformLocation(program_, "uLutEnabled");
    uLutSize_ = glGetUniformLocation(program_, "uLutSize");
    uTexRange_ = glGetUniformLocation(program_, "uTexRange");
    uRotDeg_ = glGetUniformLocation(program_, "uRotDeg");
    uStabParams_ = glGetUniformLocation(program_, "uStabParams");
    glUniform4f(uTexRange_, 0.f, 1.f, 0.f, 1.f);
    glUniform1i(uRotDeg_, 0);
    glUniform4f(uStabParams_, 0.f, 0.f, 0.f, 1.f);
    glPixelStorei(GL_UNPACK_ALIGNMENT, 2);
    film_.init();
    LOGI("GlDebayer: context ready");
    return true;
}

bool GlDebayer::configureSource(int rawW, int rawH, float blackLevel,
                                float whiteLevel, int cfaPattern, int sourceFormat) {
    rawW_ = rawW; rawH_ = rawH;
    black_ = blackLevel; white_ = whiteLevel; cfa_ = cfaPattern;
    sourceFormat_ = sourceFormat;

    if (texture_) { glDeleteTextures(1, &texture_); texture_ = 0; }
    if (yTex_) { glDeleteTextures(1, &yTex_); yTex_ = 0; }
    if (uTex_) { glDeleteTextures(1, &uTex_); uTex_ = 0; }
    if (vTex_) { glDeleteTextures(1, &vTex_); vTex_ = 0; }

    if (sourceFormat_ == 1) {
        auto allocPlane = [](GLuint& tex, int w, int h) {
            glGenTextures(1, &tex);
            glBindTexture(GL_TEXTURE_2D, tex);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
            glTexStorage2D(GL_TEXTURE_2D, 1, GL_R8, w, h);
        };
        glActiveTexture(GL_TEXTURE0);
        allocPlane(yTex_, rawW_, rawH_);
        allocPlane(uTex_, rawW_ / 2, rawH_ / 2);
        allocPlane(vTex_, rawW_ / 2, rawH_ / 2);
    } else {
        glGenTextures(1, &texture_);
        glActiveTexture(GL_TEXTURE0);
        glBindTexture(GL_TEXTURE_2D, texture_);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_NEAREST);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_NEAREST);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
        glTexStorage2D(GL_TEXTURE_2D, 1, GL_R16UI, rawW_, rawH_);

        glUseProgram(program_);
        glUniform2f(glGetUniformLocation(program_, "uRawSize"), (float)rawW_, (float)rawH_);
        glUniform1f(uBlack_, black_);
        float range = white_ - black_ > 0 ? white_ - black_ : 1.0f;
        glUniform1f(uInvRange_, 1.0f / range);
        glUniform1f(uRange_, range);
        glUniform3f(uClipNorm_, 1.0f, 1.0f, 1.0f);
        glUniform1i(glGetUniformLocation(program_, "uCfa"), cfa_);
    }

    if (!film_.configure(rawW_, rawH_, black_, white_, cfa_)) return false;
    LOGI("GlDebayer: source %dx%d fmt=%d cfa=%d black=%.0f white=%.0f",
         rawW_, rawH_, sourceFormat_, cfa_, black_, white_);
    return glGetError() == GL_NO_ERROR;
}

void GlDebayer::setPreviewWindow(ANativeWindow* window) {
    if (window != nullptr && window == previewWindow_ && previewSurface_ != EGL_NO_SURFACE) {
        // Same SurfaceHolder window (e.g. surfaceChanged immediately after surfaceCreated):
        // drop the extra ref and keep the live EGLSurface intact.
        ANativeWindow_release(window);
        return;
    }
    if (previewSurface_ != EGL_NO_SURFACE) {
        eglMakeCurrent(display_, pbuffer_, pbuffer_, context_);
        eglDestroySurface(display_, previewSurface_);
        previewSurface_ = EGL_NO_SURFACE;
    }
    if (previewWindow_) { ANativeWindow_release(previewWindow_); previewWindow_ = nullptr; }
    if (!window) return;
    previewWindow_ = window;  // already acquired by the caller
    previewSurface_ = eglCreateWindowSurface(display_, config_, window, nullptr);
    if (previewSurface_ == EGL_NO_SURFACE) {
        LOGE("GlDebayer: preview surface failed 0x%x", eglGetError());
        ANativeWindow_release(previewWindow_);
        previewWindow_ = nullptr;
    } else {
        LOGI("GlDebayer: preview attached");
    }
}

bool GlDebayer::setEncoderWindow(ANativeWindow* window, int outW, int outH) {
    clearEncoderWindow();
    outW_ = outW; outH_ = outH;
    encoderSurface_ = eglCreateWindowSurface(display_, config_, window, nullptr);
    if (encoderSurface_ == EGL_NO_SURFACE) {
        LOGE("GlDebayer: encoder surface failed 0x%x", eglGetError());
        return false;
    }
    return true;
}

void GlDebayer::clearEncoderWindow() {
    if (encoderSurface_ != EGL_NO_SURFACE) {
        eglMakeCurrent(display_, pbuffer_, pbuffer_, context_);
        eglDestroySurface(display_, encoderSurface_);
        encoderSurface_ = EGL_NO_SURFACE;
    }
}

void GlDebayer::uploadFrame(const uint8_t* raw16) {
    if (sourceFormat_ == 1) {
        const int cw = rawW_ / 2;
        const int ch = rawH_ / 2;
        const size_t yBytes = static_cast<size_t>(rawW_) * static_cast<size_t>(rawH_);
        const size_t uvBytes = static_cast<size_t>(cw) * static_cast<size_t>(ch);
        glPixelStorei(GL_UNPACK_ALIGNMENT, 1);
        glActiveTexture(GL_TEXTURE0);
        glBindTexture(GL_TEXTURE_2D, yTex_);
        glTexSubImage2D(GL_TEXTURE_2D, 0, 0, 0, rawW_, rawH_, GL_RED, GL_UNSIGNED_BYTE, raw16);
        glBindTexture(GL_TEXTURE_2D, uTex_);
        glTexSubImage2D(GL_TEXTURE_2D, 0, 0, 0, cw, ch, GL_RED, GL_UNSIGNED_BYTE, raw16 + yBytes);
        glBindTexture(GL_TEXTURE_2D, vTex_);
        glTexSubImage2D(GL_TEXTURE_2D, 0, 0, 0, cw, ch, GL_RED, GL_UNSIGNED_BYTE, raw16 + yBytes + uvBytes);
    } else {
        glPixelStorei(GL_UNPACK_ALIGNMENT, 2);
        glActiveTexture(GL_TEXTURE0);
        glBindTexture(GL_TEXTURE_2D, texture_);
        glTexSubImage2D(GL_TEXTURE_2D, 0, 0, 0, rawW_, rawH_, GL_RED_INTEGER,
                        GL_UNSIGNED_SHORT, raw16);
    }
    film_.resetFramePrepared();
}

void GlDebayer::prepareFilmFrame(const LookParams& look) {
    if (!film_.isFramePrepared()) {
        if (sourceFormat_ == 1) {
            film_.prepareYuvFrame(yTex_, uTex_, vTex_, look);
        } else {
            film_.prepareFrame(texture_, shadingTex_, look);
        }
    }
}

namespace {
void computeSensorCrop(int rawW, int rawH, float cropAspect,
                       float& xMin, float& xMax, float& yMin, float& yMax) {
    xMin = 0.f; xMax = 1.f; yMin = 0.f; yMax = 1.f;
    if (cropAspect <= 0.05f || rawW <= 0 || rawH <= 0) return;
    const float sensorAspect = (float)rawW / (float)rawH;
    const float target = (rawW >= rawH)
        ? ((cropAspect >= 1.f) ? cropAspect : (1.f / cropAspect))
        : ((cropAspect <= 1.f) ? cropAspect : (1.f / cropAspect));
    if (target > sensorAspect + 0.005f) {
        float hFrac = sensorAspect / target;
        if (hFrac < 0.05f) hFrac = 0.05f;
        if (hFrac > 1.f) hFrac = 1.f;
        yMin = 0.5f * (1.f - hFrac);
        yMax = 1.f - yMin;
    } else if (target < sensorAspect - 0.005f) {
        float wFrac = target / sensorAspect;
        if (wFrac < 0.05f) wFrac = 0.05f;
        if (wFrac > 1.f) wFrac = 1.f;
        xMin = 0.5f * (1.f - wFrac);
        xMax = 1.f - xMin;
    }
}
}  // namespace

void GlDebayer::applyUniforms(const LookParams& look, bool scopes, bool allowLut, int rotDeg,
                              float xMin, float xMax, float yMin, float yMax) {
    glUseProgram(program_);
    glUniform1i(uLog_, look.logProfile);
    glUniform1i(uFalse_, scopes && look.falseColor ? 1 : 0);
    glUniform1i(uZebra_, scopes && look.zebras ? 1 : 0);
    glUniform1f(uZebraHi_, look.zebraHi);
    glUniform1i(uPeak_, scopes && look.peaking ? 1 : 0);
    glUniform1f(uPeakGain_, look.peakGain);
    // look.colorMat is row-major; glUniformMatrix3fv on GLES requires
    // transpose = GL_FALSE, so flip into column-major here.
    float colMajor[9];
    for (int r = 0; r < 3; r++)
        for (int c = 0; c < 3; c++)
            colMajor[c * 3 + r] = look.colorMat[r * 3 + c];
    glUniformMatrix3fv(uColorMat_, 1, GL_FALSE, colMajor);
    glUniform3fv(uWbGain_, 1, look.wbGain);
    glUniform3fv(uClipNorm_, 1, look.rawClipNorm);
    const float effBlack = (look.dynamicBlack >= 0.0f) ? look.dynamicBlack : black_;
    const float effWhite = (look.dynamicWhite > effBlack + 1.0f) ? look.dynamicWhite : white_;
    const float effRange = effWhite - effBlack > 1.0f ? effWhite - effBlack : 1.0f;
    glUniform1f(uBlack_, effBlack);
    glUniform1f(uInvRange_, 1.0f / effRange);
    glUniform1f(uRange_, effRange);
    glUniform1i(uHotPixel_, look.hotPixel);
    glUniform1f(uSharpen_, look.sharpen);
    glUniform1f(uDenoise_, look.denoise);
    const bool shadingOn = look.lensShadingOn && shadingCols_ > 0 && shadingRows_ > 0;
    glUniform1i(uShading_, shadingOn ? 1 : 0);
    if (shadingOn) {
        glActiveTexture(GL_TEXTURE2);
        glBindTexture(GL_TEXTURE_2D, shadingTex_);
    }
    const bool lutOn = allowLut && lutSize_ > 0;
    glUniform1i(uLutEnabled_, lutOn ? 1 : 0);
    if (lutOn) {
        glUniform1f(uLutSize_, (float)lutSize_);
        glActiveTexture(GL_TEXTURE1);
        glBindTexture(GL_TEXTURE_3D, lutTex_);
    }
    const float z = look.digitalZoom > 1.0f ? look.digitalZoom : 1.0f;
    if (z > 1.001f) {
        const float cx = 0.5f * (xMin + xMax);
        const float cy = 0.5f * (yMin + yMax);
        const float hx = 0.5f * (xMax - xMin) / z;
        const float hy = 0.5f * (yMax - yMin) / z;
        xMin = cx - hx;
        xMax = cx + hx;
        yMin = cy - hy;
        yMax = cy + hy;
    }
    glUniform4f(uTexRange_, xMin, xMax, yMin, yMax);
    glUniform1i(uRotDeg_, rotDeg);
    if (look.stabCropScale > 1.001f) {
        glUniform4f(uStabParams_, look.stabShiftX, look.stabShiftY, look.stabRollRad, look.stabCropScale);
    } else {
        glUniform4f(uStabParams_, 0.f, 0.f, 0.f, 1.f);
    }
}

bool GlDebayer::drawPreview(const LookParams& look) {
    if (previewSurface_ == EGL_NO_SURFACE) return false;
    if (!eglMakeCurrent(display_, previewSurface_, previewSurface_, context_)) {
        EGLint err = eglGetError();
        LOGE("GlDebayer: preview makeCurrent 0x%x", err);
        eglMakeCurrent(display_, pbuffer_, pbuffer_, context_);
        if (err == EGL_BAD_SURFACE || err == EGL_BAD_NATIVE_WINDOW) {
            eglDestroySurface(display_, previewSurface_);
            previewSurface_ = EGL_NO_SURFACE;
            if (previewWindow_) { ANativeWindow_release(previewWindow_); previewWindow_ = nullptr; }
        }
        return false;
    }
    // Never block the encode path on display vsync.
    eglSwapInterval(display_, 0);
    const bool useFilmPipeline =
        look.filmEnabled || sourceFormat_ == 1 || look.stabMesh.enabled ||
        look.chromaDenoise > 0.001f || look.temporalMaxAlpha > 0.001f || look.lumaDenoise > 0.001f;
    if (useFilmPipeline) {
        prepareFilmFrame(look);
        if (!eglMakeCurrent(display_, previewSurface_, previewSurface_, context_)) {
            EGLint err = eglGetError();
            LOGE("GlDebayer: preview re-makeCurrent 0x%x", err);
            eglMakeCurrent(display_, pbuffer_, pbuffer_, context_);
            if (err == EGL_BAD_SURFACE || err == EGL_BAD_NATIVE_WINDOW) {
                eglDestroySurface(display_, previewSurface_);
                previewSurface_ = EGL_NO_SURFACE;
                if (previewWindow_) { ANativeWindow_release(previewWindow_); previewWindow_ = nullptr; }
            }
            return false;
        }
    }
    EGLint sw = 0, sh = 0;
    eglQuerySurface(display_, previewSurface_, EGL_WIDTH, &sw);
    eglQuerySurface(display_, previewSurface_, EGL_HEIGHT, &sh);
    if (sw <= 0 || sh <= 0) return false;

    // Actively crop the live viewfinder into the selected aspect ratio, rotated upright for display orientation.
    glBindFramebuffer(GL_FRAMEBUFFER, 0);
    glClearColor(0.f, 0.f, 0.f, 1.f);
    glViewport(0, 0, sw, sh);
    glClear(GL_COLOR_BUFFER_BIT);

    float sXMin = 0.f, sXMax = 1.f, sYMin = 0.f, sYMax = 1.f;
    computeSensorCrop(rawW_, rawH_, look.cropAspect, sXMin, sXMax, sYMin, sYMax);
    const float croppedW = (float)rawW_ * (sXMax - sXMin);
    const float croppedH = (float)rawH_ * (sYMax - sYMin);

    int rot = ((look.previewRotDeg % 360) + 360) % 360;
    float effW = (rot == 90 || rot == 270) ? croppedH : croppedW;
    float effH = (rot == 90 || rot == 270) ? croppedW : croppedH;
    float frameAspect = effW / (effH > 0.f ? effH : 1.f);
    float surfAspect = (float)sw / (float)sh;
    int vw = sw, vh = sh, vx = 0, vy = 0;
    if (surfAspect > frameAspect) {
        vw = (int)(sh * frameAspect); vx = (sw - vw) / 2;
    } else {
        vh = (int)(sw / frameAspect); vy = (sh - vh) / 2;
    }
    if (vw < 1) vw = 1;
    if (vh < 1) vh = 1;
    glViewport(vx, vy, vw, vh);

    // Vertex shaders apply uTexRange before uRotDeg rotation; swap X/Y bounds for 90/270 turns.
    const float uXMin = (rot == 90 || rot == 270) ? sYMin : sXMin;
    const float uXMax = (rot == 90 || rot == 270) ? sYMax : sXMax;
    const float uYMin = (rot == 90 || rot == 270) ? sXMin : sYMin;
    const float uYMax = (rot == 90 || rot == 270) ? sXMax : sYMax;

    if (useFilmPipeline) {
        film_.drawComposite(lutTex_, lutSize_, look,
                            /*flipY=*/true, /*allowScopes=*/true, /*allowLut=*/true,
                            uXMin, uXMax, uYMin, uYMax, vw, vh, film_.frameSeed(), rot);
    } else {
        applyUniforms(look, /*scopes=*/true, /*allowLut=*/true, rot, uXMin, uXMax, uYMin, uYMax);
        glBindVertexArray(vao_);
        glDrawArrays(GL_TRIANGLES, 0, 3);
    }
    if (!eglSwapBuffers(display_, previewSurface_)) {
        EGLint err = eglGetError();
        LOGE("GlDebayer: preview swap 0x%x", err);
        eglMakeCurrent(display_, pbuffer_, pbuffer_, context_);
        if (err == EGL_BAD_SURFACE || err == EGL_BAD_NATIVE_WINDOW) {
            eglDestroySurface(display_, previewSurface_);
            previewSurface_ = EGL_NO_SURFACE;
            if (previewWindow_) { ANativeWindow_release(previewWindow_); previewWindow_ = nullptr; }
        }
        return false;
    }
    return true;
}

bool GlDebayer::drawEncoder(const LookParams& look, int64_t presentationTimeNs) {
    if (encoderSurface_ == EGL_NO_SURFACE) return false;
    if (!eglMakeCurrent(display_, encoderSurface_, encoderSurface_, context_)) {
        LOGE("GlDebayer: encoder makeCurrent 0x%x", eglGetError());
        return false;
    }
    const float rawAspect = (float)rawW_ / (float)(rawH_ > 0 ? rawH_ : 1);
    const float encAspect = (float)outW_ / (float)(outH_ > 0 ? outH_ : 1);
    float xMin = 0.f, xMax = 1.f, yMin = 0.f, yMax = 1.f;
    if (encAspect > rawAspect + 0.005f) {
        float hFrac = rawAspect / encAspect;
        yMin = 0.5f * (1.f - hFrac);
        yMax = 1.f - yMin;
    } else if (encAspect < rawAspect - 0.005f) {
        float wFrac = encAspect / rawAspect;
        xMin = 0.5f * (1.f - wFrac);
        xMax = 1.f - xMin;
    }

    const bool bakeFilm = (look.filmEnabled && look.bakeFilmInVideo);
    const bool useFilmPipeline =
        bakeFilm || sourceFormat_ == 1 || look.stabMesh.enabled ||
        look.chromaDenoise > 0.001f || look.temporalMaxAlpha > 0.001f || look.lumaDenoise > 0.001f;
    if (useFilmPipeline) {
        prepareFilmFrame(look);
        LookParams encLook = look;
        if (!bakeFilm) encLook.filmEnabled = 0;
        glBindFramebuffer(GL_FRAMEBUFFER, 0);
        glViewport(0, 0, outW_, outH_);
        film_.drawComposite(lutTex_, lutSize_, encLook,
                            /*flipY=*/true, /*allowScopes=*/false, /*allowLut=*/bakeFilm,
                            xMin, xMax, yMin, yMax, outW_, outH_, film_.frameSeed());
    } else {
        glBindFramebuffer(GL_FRAMEBUFFER, 0);
        glViewport(0, 0, outW_, outH_);
        applyUniforms(look, /*scopes=*/false, /*allowLut=*/false, 0, xMin, xMax, yMin, yMax);
        glBindVertexArray(vao_);
        glDrawArrays(GL_TRIANGLES, 0, 3);
    }
    if (presentationTime_) presentationTime_(display_, encoderSurface_, presentationTimeNs);
    if (!eglSwapBuffers(display_, encoderSurface_)) {
        LOGE("GlDebayer: encoder swap 0x%x", eglGetError());
        return false;
    }
    return true;
}

bool GlDebayer::uploadLut(const float* data, int size) {
    if (size <= 0 || !data) {
        clearLut();
        return false;
    }
    if (lutTex_) { glDeleteTextures(1, &lutTex_); lutTex_ = 0; }
    glGenTextures(1, &lutTex_);
    glActiveTexture(GL_TEXTURE1);
    glBindTexture(GL_TEXTURE_3D, lutTex_);
    glTexParameteri(GL_TEXTURE_3D, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
    glTexParameteri(GL_TEXTURE_3D, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
    glTexParameteri(GL_TEXTURE_3D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
    glTexParameteri(GL_TEXTURE_3D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
    glTexParameteri(GL_TEXTURE_3D, GL_TEXTURE_WRAP_R, GL_CLAMP_TO_EDGE);
    glTexImage3D(GL_TEXTURE_3D, 0, GL_RGB16F, size, size, size, 0, GL_RGB, GL_FLOAT, data);
    bool ok = glGetError() == GL_NO_ERROR;
    lutSize_ = ok ? size : 0;
    LOGI("GlDebayer: LUT upload size=%d ok=%d", size, ok);
    return ok;
}

bool GlDebayer::uploadLutRgb8(const uint8_t* rgb8, int size) {
    if (size <= 0 || !rgb8) {
        clearLut();
        return false;
    }
    if (lutTex_) { glDeleteTextures(1, &lutTex_); lutTex_ = 0; }
    glGenTextures(1, &lutTex_);
    glActiveTexture(GL_TEXTURE1);
    glBindTexture(GL_TEXTURE_3D, lutTex_);
    glTexParameteri(GL_TEXTURE_3D, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
    glTexParameteri(GL_TEXTURE_3D, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
    glTexParameteri(GL_TEXTURE_3D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
    glTexParameteri(GL_TEXTURE_3D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
    glTexParameteri(GL_TEXTURE_3D, GL_TEXTURE_WRAP_R, GL_CLAMP_TO_EDGE);
    glPixelStorei(GL_UNPACK_ALIGNMENT, 1);
    glTexImage3D(GL_TEXTURE_3D, 0, GL_RGB8, size, size, size, 0, GL_RGB, GL_UNSIGNED_BYTE, rgb8);
    glPixelStorei(GL_UNPACK_ALIGNMENT, 2);
    bool ok = glGetError() == GL_NO_ERROR;
    lutSize_ = ok ? size : 0;
    LOGI("GlDebayer: RGB8 LUT upload size=%d ok=%d", size, ok);
    return ok;
}

bool GlDebayer::captureStill(const LookParams& look, float cropAspect,
                             std::vector<uint8_t>& outRgba, int& outW, int& outH) {
    if (display_ == EGL_NO_DISPLAY || context_ == EGL_NO_CONTEXT) return false;
    if (eglGetCurrentContext() != context_) {
        EGLSurface surf = (previewSurface_ != EGL_NO_SURFACE) ? previewSurface_ : pbuffer_;
        if (!eglMakeCurrent(display_, surf, surf, context_)) return false;
    }
    prepareFilmFrame(look);
    return film_.captureStill(lutTex_, lutSize_, look, cropAspect, outRgba, outW, outH);
}

bool GlDebayer::beginBurstStack(const LookParams& look) {
    if (display_ == EGL_NO_DISPLAY || context_ == EGL_NO_CONTEXT) return false;
    if (eglGetCurrentContext() != context_) {
        EGLSurface surf = (previewSurface_ != EGL_NO_SURFACE) ? previewSurface_ : pbuffer_;
        if (!eglMakeCurrent(display_, surf, surf, context_)) return false;
    }
    if (sourceFormat_ == 1) {
        return film_.beginBurstStackYuv(yTex_, uTex_, vTex_, look);
    }
    return film_.beginBurstStackRaw(texture_, shadingTex_, look);
}

bool GlDebayer::accumulateBurstFrame(const LookParams& look, float shiftUvX, float shiftUvY) {
    if (display_ == EGL_NO_DISPLAY || context_ == EGL_NO_CONTEXT) return false;
    if (eglGetCurrentContext() != context_) {
        EGLSurface surf = (previewSurface_ != EGL_NO_SURFACE) ? previewSurface_ : pbuffer_;
        if (!eglMakeCurrent(display_, surf, surf, context_)) return false;
    }
    if (sourceFormat_ == 1) {
        return film_.accumulateBurstYuv(yTex_, uTex_, vTex_, look, shiftUvX, shiftUvY);
    }
    return film_.accumulateBurstRaw(texture_, shadingTex_, look, shiftUvX, shiftUvY);
}

bool GlDebayer::finalizeBurstStill(const LookParams& look, float cropAspect,
                                   std::vector<uint8_t>& outRgba, int& outW, int& outH) {
    if (display_ == EGL_NO_DISPLAY || context_ == EGL_NO_CONTEXT) return false;
    if (eglGetCurrentContext() != context_) {
        EGLSurface surf = (previewSurface_ != EGL_NO_SURFACE) ? previewSurface_ : pbuffer_;
        if (!eglMakeCurrent(display_, surf, surf, context_)) return false;
    }
    return film_.finalizeBurstStill(lutTex_, lutSize_, look, cropAspect, outRgba, outW, outH);
}

void GlDebayer::clearLut() {
    if (lutTex_) { glDeleteTextures(1, &lutTex_); lutTex_ = 0; }
    lutSize_ = 0;
}

bool GlDebayer::uploadShadingMap(const float* rgb, int cols, int rows) {
    if (cols <= 0 || rows <= 0 || !rgb) { clearShadingMap(); return false; }
    if (shadingTex_) { glDeleteTextures(1, &shadingTex_); shadingTex_ = 0; }
    glGenTextures(1, &shadingTex_);
    glActiveTexture(GL_TEXTURE2);
    glBindTexture(GL_TEXTURE_2D, shadingTex_);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
    glTexImage2D(GL_TEXTURE_2D, 0, GL_RGB16F, cols, rows, 0, GL_RGB, GL_FLOAT, rgb);
    bool ok = glGetError() == GL_NO_ERROR;
    shadingCols_ = ok ? cols : 0;
    shadingRows_ = ok ? rows : 0;
    LOGI("GlDebayer: shading map %dx%d ok=%d", cols, rows, ok);
    return ok;
}

void GlDebayer::clearShadingMap() {
    if (shadingTex_) { glDeleteTextures(1, &shadingTex_); shadingTex_ = 0; }
    shadingCols_ = shadingRows_ = 0;
}

void GlDebayer::destroyContext() {
    if (display_ != EGL_NO_DISPLAY && pbuffer_ != EGL_NO_SURFACE && context_ != EGL_NO_CONTEXT) {
        eglMakeCurrent(display_, pbuffer_, pbuffer_, context_);
        film_.destroy();
    }
    if (texture_) { glDeleteTextures(1, &texture_); texture_ = 0; }
    if (yTex_) { glDeleteTextures(1, &yTex_); yTex_ = 0; }
    if (uTex_) { glDeleteTextures(1, &uTex_); uTex_ = 0; }
    if (vTex_) { glDeleteTextures(1, &vTex_); vTex_ = 0; }
    if (lutTex_) { glDeleteTextures(1, &lutTex_); lutTex_ = 0; }
    lutSize_ = 0;
    if (shadingTex_) { glDeleteTextures(1, &shadingTex_); shadingTex_ = 0; }
    shadingCols_ = shadingRows_ = 0;
    if (display_ != EGL_NO_DISPLAY) {
        eglMakeCurrent(display_, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT);
        if (previewSurface_ != EGL_NO_SURFACE) eglDestroySurface(display_, previewSurface_);
        if (encoderSurface_ != EGL_NO_SURFACE) eglDestroySurface(display_, encoderSurface_);
        if (pbuffer_ != EGL_NO_SURFACE) eglDestroySurface(display_, pbuffer_);
        if (context_ != EGL_NO_CONTEXT) eglDestroyContext(display_, context_);
        eglTerminate(display_);
    }
    if (previewWindow_) { ANativeWindow_release(previewWindow_); previewWindow_ = nullptr; }
    display_ = EGL_NO_DISPLAY;
    previewSurface_ = encoderSurface_ = pbuffer_ = EGL_NO_SURFACE;
    context_ = EGL_NO_CONTEXT;
    program_ = texture_ = yTex_ = uTex_ = vTex_ = vao_ = 0;
}
