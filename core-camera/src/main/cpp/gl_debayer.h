#pragma once

#include <cstdint>
#include <vector>

#include <EGL/egl.h>
#include <EGL/eglext.h>
#include <GLES3/gl3.h>

#include "film_renderer.h"
#include "ring_buffer.h"

struct ANativeWindow;

// Per-frame look parameters, written by JNI setters, read on the GL thread.
struct LookParams {
    int logProfile = 0;      // 0 CINE_FLAT, 1 CINE_STD, 2 REC709, 3 ACES_CCT
    bool falseColor = false;
    bool zebras = false;
    float zebraHi = 0.95f;   // fraction of full scale
    bool peaking = false;
    float peakGain = 1.0f;
    // Row-major 3x3, applied to linear camera RGB right after debayer.
    // Identity = raw camera RGB (no IDT).
    float colorMat[9] = {1.f, 0.f, 0.f, 0.f, 1.f, 0.f, 0.f, 0.f, 1.f};
    // Per-channel white-balance gain applied right after debayer, before
    // colorMat. Identity = {1,1,1} (no WB correction).
    float wbGain[3] = {1.f, 1.f, 1.f};
    int   hotPixel = 0;       // 0 off, 1 on
    float sharpen  = 0.f;     // unsharp amount, 0 = off
    float denoise  = 0.f;     // 0..1 spatial denoise blend, 0 = off
    int   lensShadingOn = 0;  // 0 off, 1 on (applied only when a map is uploaded)
    // Optional per-frame dynamic sensor levels from CaptureResult (< 0 = use static sensor info).
    float dynamicBlack = -1.f;
    float dynamicWhite = -1.f;
    // Per-channel effective sensor clip ceiling normalized to [effBlack..effWhite] (0.05..1.0).
    // Automatically tracks hardware clipping below reported SENSOR_INFO_WHITE_LEVEL.
    float rawClipNorm[3] = {1.f, 1.f, 1.f};

    // M-Film 69-stock film simulation parameters
    int   filmEnabled = 0;       // 1 = M-Film linear sRGB + auto-key + halation + Cineon + LUT + grain
    float filmEvOffset = 0.3f;
    float filmAutoKeyTarget = 0.11f;
    int   filmAutoKeyOn = 1;
    float filmVignette = 0.06f;
    float filmHalStrength = 0.4f;
    float filmHalThr = 0.97f;
    float filmHalTint[3] = {1.0f, 0.28f, 0.06f};
    float filmGrain = 0.014f;
    float filmGrainSize = 0.95f;
    int   filmMono = 0;
    float filmMonoMix[3] = {0.f, 0.f, 0.f};
    float filmLutStrength = 1.0f;
    bool  bakeFilmInVideo = true;
    float digitalZoom = 1.0f;
    float cropAspect = 0.0f; // 0 = full open-gate sensor; >0 = target long-edge/short-edge aspect ratio
    int   previewRotDeg = 0;

    // Clamped vertex-stage GPU gyro EIS parameters (legacy scalar fallback + 17-row rolling-shutter mesh).
    float stabShiftX = 0.0f;
    float stabShiftY = 0.0f;
    float stabRollRad = 0.0f;
    float stabCropScale = 1.0f;
    StabMeshData stabMesh;

    // Calibrated sensor noise profile + filmic multi-scale & temporal NR parameters.
    float noiseShotS = 0.0004f;
    float noiseReadO = 0.00001f;
    float lumaDenoise = 0.0f;
    float chromaDenoise = 0.0f;
    float temporalMaxAlpha = 0.0f;
    float rawPreDenoise = 0.0f;
    float frameDeltaU = 0.0f;
    float frameDeltaV = 0.0f;
    bool  temporalReset = true;
};

// GLES3 debayer + look pipeline. One context owned by the render thread, a
// 1x1 pbuffer keeps it current with no window attached; the viewfinder and
// the encoder input are two window surfaces sharing the same context, so a
// RAW frame is uploaded once per frame and drawn to both.
class GlDebayer {
public:
    // Create display/context/program on the calling (render) thread.
    bool initContext();
    void destroyContext();

    // (Re)allocate the R16UI (RAW16) or R8 Y/U/V (YUV420) source textures for a new sensor configuration.
    bool configureSource(int rawW, int rawH, float blackLevel, float whiteLevel,
                         int cfaPattern, int sourceFormat = 0);

    // Viewfinder surface. Pass nullptr to detach. Takes ownership of window.
    void setPreviewWindow(ANativeWindow* window);
    // Encoder input surface (from AMediaCodec). Does NOT own the window.
    bool setEncoderWindow(ANativeWindow* window, int outW, int outH);
    void clearEncoderWindow();

    bool hasPreview() const { return previewSurface_ != EGL_NO_SURFACE; }
    bool hasEncoder() const { return encoderSurface_ != EGL_NO_SURFACE; }

    // Upload one RAW16 frame (once per frame, shared by preview, encoder & still).
    void uploadFrame(const uint8_t* raw16);

    // Render linear/key/halation FBO passes once per uploaded frame when film mode is active.
    void prepareFilmFrame(const LookParams& look);

    // Letterboxed draw to the viewfinder with scopes enabled.
    bool drawPreview(const LookParams& look);
    // Draw to the encoder surface (baked film look or clean log depending on look.bakeFilmInVideo).
    bool drawEncoder(const LookParams& look, int64_t presentationTimeNs);

    // Capture a full-resolution processed RGBA8 frame on the GL thread.
    bool captureStill(const LookParams& look, float cropAspect,
                      std::vector<uint8_t>& outRgba, int& outW, int& outH);

    // Multi-frame linear HDR burst stacking (ghost-rejecting temporal merge on GPU).
    bool beginBurstStack(const LookParams& look);
    bool accumulateBurstFrame(const LookParams& look, float shiftUvX, float shiftUvY);
    bool finalizeBurstStill(const LookParams& look, float cropAspect,
                            std::vector<uint8_t>& outRgba, int& outW, int& outH);

    // Upload a size*size*size*3 RGB LUT as a GL_TEXTURE_3D. Render-thread only.
    bool uploadLut(const float* data, int size);
    bool uploadLutRgb8(const uint8_t* rgb8, int size);
    void clearLut();

    bool uploadShadingMap(const float* rgb, int cols, int rows);
    void clearShadingMap();

private:
    GLuint compile(GLenum type, const char* src);
    void applyUniforms(const LookParams& look, bool scopes, bool allowLut, int rotDeg = 0,
                       float xMin = 0.f, float xMax = 1.f, float yMin = 0.f, float yMax = 1.f);

    EGLDisplay display_ = EGL_NO_DISPLAY;
    EGLConfig config_ = nullptr;
    EGLContext context_ = EGL_NO_CONTEXT;
    EGLSurface pbuffer_ = EGL_NO_SURFACE;
    EGLSurface previewSurface_ = EGL_NO_SURFACE;
    EGLSurface encoderSurface_ = EGL_NO_SURFACE;
    ANativeWindow* previewWindow_ = nullptr;
    PFNEGLPRESENTATIONTIMEANDROIDPROC presentationTime_ = nullptr;

    GLuint program_ = 0;
    GLuint texture_ = 0;
    GLuint yTex_ = 0;
    GLuint uTex_ = 0;
    GLuint vTex_ = 0;
    GLuint vao_ = 0;
    int uLog_ = -1, uFalse_ = -1, uZebra_ = -1, uZebraHi_ = -1;
    int uPeak_ = -1, uPeakGain_ = -1, uBlack_ = -1, uInvRange_ = -1, uRange_ = -1;
    int uColorMat_ = -1, uLutEnabled_ = -1, uLutSize_ = -1;
    int uWbGain_ = -1;
    int uClipNorm_ = -1;
    int uHotPixel_ = -1, uSharpen_ = -1, uDenoise_ = -1, uShading_ = -1;
    int uTexRange_ = -1, uRotDeg_ = -1, uStabParams_ = -1;
    GLuint shadingTex_ = 0; int shadingCols_ = 0, shadingRows_ = 0;

    GLuint lutTex_ = 0;
    int lutSize_ = 0;

    int rawW_ = 0, rawH_ = 0, outW_ = 0, outH_ = 0;
    float black_ = 64.0f, white_ = 1023.0f;
    int cfa_ = 0;
    int sourceFormat_ = 0; // 0 = RAW16, 1 = YUV420

    FilmRenderer film_;
};
