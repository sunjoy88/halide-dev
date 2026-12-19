#pragma once

#include <cstdint>
#include <vector>
#include <GLES3/gl3.h>

struct LookParams;

/**
 * Multi-pass GLES3 M-Film color & optical pipeline:
 *  - Pass 1: Edge-aware bilinear Bayer debayer + lens shading + WB + D65 sRGB matrix -> linear FBO.
 *  - Key Pass: 16x12 16-bit packed luma reduction -> smoothed scanner auto-key 0.11 gain.
 *  - Halation Pass: Quarter-res excess-above-threshold extract + separable Gaussian blur.
 *  - Composite Pass: Non-self-blooming halation + vignette + Cineon log encode + 33^3 LUT +
 *    midtone-weighted correlated film grain + optional viewfinder scopes.
 *  - Still Capture Pass: Offscreen FBO composite (with optional aspect crop) + RGBA8 readback.
 */
class FilmRenderer {
public:
    bool init();
    void destroy();

    bool configure(int rawW, int rawH, float blackLevel, float whiteLevel, int cfaPattern);

    /** Reset per-frame prepared flag when a new RAW16 buffer arrives. */
    void resetFramePrepared() { preparedThisFrame_ = false; }
    bool isFramePrepared() const { return preparedThisFrame_; }

    /** Render Pass 1 (RAW16 Bayer), Auto-Key meter, and Halation blur passes for the current frame. */
    void prepareFrame(GLuint rawTex, GLuint shadingTex, const LookParams& look);

    /** Render Pass 1B (Standard YUV420 -> linear sRGB), Auto-Key meter, and Halation blur passes. */
    void prepareYuvFrame(GLuint yTex, GLuint uTex, GLuint vTex, const LookParams& look);

    /** Draw composite output into currently bound FBO/window viewport. */
    void drawComposite(GLuint lutTex, int lutSize,
                       const LookParams& look,
                       bool flipY,
                       bool allowScopes,
                       bool allowLut,
                       float xMin, float xMax, float yMin, float yMax,
                       int outPixelW, int outPixelH,
                       float frameSeed,
                       int rotDeg = 0,
                       bool allowStab = true);

    /** Render a cropped/full-res processed RGBA8 frame into [outRgba] for still JPEG capture. */
    bool captureStill(GLuint lutTex, int lutSize,
                      const LookParams& look,
                      float cropAspect,
                      std::vector<uint8_t>& outRgba,
                      int& outW, int& outH);

    /** Begin a linear HDR burst stack using the currently uploaded RAW16 or YUV anchor frame. */
    bool beginBurstStackRaw(GLuint rawTex, GLuint shadingTex, const LookParams& look);
    bool beginBurstStackYuv(GLuint yTex, GLuint uTex, GLuint vTex, const LookParams& look);

    /** Align & ghost-reject-merge an additional burst frame into the running linear HDR stack. */
    bool accumulateBurstRaw(GLuint rawTex, GLuint shadingTex, const LookParams& look,
                            float shiftUvX, float shiftUvY);
    bool accumulateBurstYuv(GLuint yTex, GLuint uTex, GLuint vTex, const LookParams& look,
                            float shiftUvX, float shiftUvY);

    /** Finalize the linear HDR burst stack through auto-key, halation, LUT, grain, and RGBA8 readback. */
    bool finalizeBurstStill(GLuint lutTex, int lutSize,
                            const LookParams& look,
                            float cropAspect,
                            std::vector<uint8_t>& outRgba,
                            int& outW, int& outH);

    bool isReady() const { return ready_; }
    float currentFilmScale() const { return filmScale_; }
    float frameSeed() const { return float(frameCounter_ % 1024); }
    int linearW() const { return linearW_; }
    int linearH() const { return linearH_; }

private:
    bool createFbo(int w, int h, bool wantFloat, GLuint& outFbo, GLuint& outTex, bool& outIsFloat);
    bool ensureBurstFbos();
    bool ensureTemporalFbos();
    bool ensureChromaFbos();
    void releaseFbos();
    void renderLinearRaw(GLuint rawTex, GLuint shadingTex, const LookParams& look);
    void renderLinearYuv(GLuint yTex, GLuint uTex, GLuint vTex, const LookParams& look);
    void runTemporalDenoise(const LookParams& look);
    void runChromaPyramid(const LookParams& look);
    void blitTexture(GLuint srcTex, GLuint dstFbo, int w, int h);
    bool beginBurstFromLinear();
    bool accumulateBurstFromLinear(const LookParams& look, float shiftUvX, float shiftUvY);
    void runFilmAnalysisPasses(const LookParams& look, bool syncKeyRead = false);
    void cacheUniforms();
    GLuint compileProgram(const char* vs, const char* fs);

    struct DebayerUniforms {
        GLint flipY = -1, rotDeg = -1, texRange = -1, stabParams = -1;
        GLint rawTex = -1, shadingMap = -1, rawSize = -1, cfa = -1;
        GLint black = -1, white = -1, wbGain = -1, clipNorm = -1, colorMat = -1;
        GLint shading = -1, hotPixel = -1, denoise = -1, outInvScale = -1;
    } uDeb_;

    struct YuvUniforms {
        GLint flipY = -1, rotDeg = -1, texRange = -1, stabParams = -1;
        GLint yTex = -1, uTex = -1, vTex = -1, wbGain = -1, outInvScale = -1;
    } uYuv_;

    struct CopyUniforms {
        GLint flipY = -1, rotDeg = -1, texRange = -1, stabParams = -1, srcTex = -1;
    } uCopy_;

    struct TempMergeUniforms {
        GLint flipY = -1, rotDeg = -1, texRange = -1, stabParams = -1;
        GLint curTex = -1, histTex = -1, deltaUv = -1, texel = -1;
        GLint linearScale = -1, maxAlpha = -1, shotS = -1, readO = -1;
    } uTemp_;

    struct ChromaDownUniforms {
        GLint flipY = -1, rotDeg = -1, texRange = -1, stabParams = -1;
        GLint linearTex = -1, halfTexel = -1;
    } uChrDown_;

    struct ChromaFilterUniforms {
        GLint flipY = -1, rotDeg = -1, texRange = -1, stabParams = -1;
        GLint texel = -1, linearScale = -1, shotS = -1, readO = -1;
        GLint srcTex = -1, stepMul = -1;
    } uChrFilt_;

    struct BurstMergeUniforms {
        GLint flipY = -1, rotDeg = -1, texRange = -1, stabParams = -1;
        GLint refTex = -1, accTex = -1, curTex = -1, shiftUv = -1, texel = -1;
        GLint linearScale = -1, accWeight = -1, useAlphaWeight = -1;
        GLint shotS = -1, readO = -1;
    } uBurst_;

    struct KeyUniforms {
        GLint flipY = -1, rotDeg = -1, texRange = -1, stabParams = -1;
        GLint linearTex = -1, linearScale = -1, cellSize = -1;
    } uKey_;

    struct HalExtractUniforms {
        GLint flipY = -1, rotDeg = -1, texRange = -1, stabParams = -1;
        GLint linearTex = -1, linearScale = -1, filmScale = -1;
        GLint vignette = -1, halThr = -1, texelSize = -1;
    } uHalExt_;

    struct BlurUniforms {
        GLint flipY = -1, rotDeg = -1, texRange = -1, stabParams = -1;
        GLint srcTex = -1, dir = -1;
    } uBlur_;

    struct CompositeUniforms {
        GLint flipY = -1, rotDeg = -1, texRange = -1;
        GLint stabEnabled = -1, sensorAspect = -1, rowStab = -1;
        GLint linearTex = -1, halTex = -1, lut = -1, chromaPyrTex = -1;
        GLint linearScale = -1, linearTexel = -1, outRes = -1;
        GLint digitalZoom = -1, useBicubic = -1;
        GLint sharpen = -1, denoise = -1, chromaStrength = -1;
        GLint shotS = -1, readO = -1;
        GLint filmEnabled = -1, filmScale = -1, vignette = -1;
        GLint halStrength = -1, halThr = -1, halTint = -1, halInvScale = -1;
        GLint mono = -1, monoMix = -1;
        GLint lutEnabled = -1, lutSize = -1, lutStrength = -1;
        GLint grain = -1, grainSize = -1, frameSeed = -1;
        GLint logProfile = -1, scopes = -1, falseColor = -1;
        GLint zebras = -1, zebraHi = -1, peaking = -1, peakGain = -1;
    } uComp_;

    bool ready_ = false;
    bool preparedThisFrame_ = false;

    int rawW_ = 0, rawH_ = 0;
    int linearW_ = 0, linearH_ = 0;
    int halW_ = 0, halH_ = 0;
    float black_ = 64.f, white_ = 1023.f;
    int cfa_ = 0;

    GLuint vao_ = 0;
    GLuint meshVao_ = 0;
    GLuint meshVbo_ = 0;
    GLuint meshIbo_ = 0;
    int meshIndexCount_ = 0;

    // Programs
    GLuint debayerProg_ = 0;
    GLuint yuvLinearProg_ = 0;
    GLuint keyProg_ = 0;
    GLuint halExtractProg_ = 0;
    GLuint blurProg_ = 0;
    GLuint compositeProg_ = 0;
    GLuint copyProg_ = 0;
    GLuint burstMergeProg_ = 0;
    GLuint tempMergeProg_ = 0;
    GLuint chromaDownProg_ = 0;
    GLuint chromaFilterProg_ = 0;

    // FBOs & Textures
    GLuint linearFbo_ = 0, linearTex_ = 0;
    // Points to either linearTex_ or the active temporal ping-pong output texture (zero-copy).
    GLuint activeLinearTex_ = 0;
    bool linearIsFloat_ = true;
    float linearScale_ = 1.0f;

    static constexpr int kKeyW = 16;
    static constexpr int kKeyH = 12;
    GLuint keyFbo_ = 0, keyTex_ = 0;
    GLuint keyPbo_[2] = {0, 0};
    bool keyPboPrimed_[2] = {false, false};
    int keyPboIdx_ = 0;

    GLuint halFboA_ = 0, halTexA_ = 0;
    GLuint halFboB_ = 0, halTexB_ = 0;
    bool halIsFloat_ = true;

    // Lazy-allocated linear ping-pong FBOs for gyro-compensated temporal NR (MCTF)
    GLuint tempFboA_ = 0, tempTexA_ = 0;
    GLuint tempFboB_ = 0, tempTexB_ = 0;
    bool tempValid_ = false;
    bool tempOnA_ = true;

    // Lazy-allocated quarter-res FBOs for luminance-guided multi-scale chroma denoising
    GLuint chromaFboA_ = 0, chromaTexA_ = 0;
    GLuint chromaFboB_ = 0, chromaTexB_ = 0;
    bool hasChromaPyr_ = false;

    GLuint stillFbo_ = 0, stillTex_ = 0;
    int stillW_ = 0, stillH_ = 0;

    // Lazy-allocated RGBA16F FBOs for multi-frame linear HDR burst stacking
    GLuint burstRefFbo_ = 0, burstRefTex_ = 0;
    GLuint burstAccFboA_ = 0, burstAccTexA_ = 0;
    GLuint burstAccFboB_ = 0, burstAccTexB_ = 0;
    bool burstActiveOnA_ = true;
    float burstAccCount_ = 0.0f;

    // Smoothed auto-key scanner state
    float smoothedKeyEv_ = 0.0f;
    bool hasKeyHistory_ = false;
    float filmScale_ = 1.0f;
    uint32_t frameCounter_ = 0;
};
