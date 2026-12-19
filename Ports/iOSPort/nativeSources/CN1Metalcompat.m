/*
 * Copyright (c) 2012, Codename One and/or its affiliates. All rights reserved.
 * DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
 * This code is free software; you can redistribute it and/or modify it
 * under the terms of the GNU General Public License version 2 only, as
 * published by the Free Software Foundation.  Codename One designates this
 * particular file as subject to the "Classpath" exception as provided
 * by Oracle in the LICENSE file that accompanied this code.
 *
 * This code is distributed in the hope that it will be useful, but WITHOUT
 * ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or
 * FITNESS FOR A PARTICULAR PURPOSE.  See the GNU General Public License
 * version 2 for more details (a copy is included in the LICENSE file that
 * accompanied this code).
 *
 * You should have received a copy of the GNU General Public License version
 * 2 along with this work; if not, write to the Free Software Foundation,
 * Inc., 51 Franklin St, Fifth Floor, Boston, MA 02110-1301 USA.
 *
 * Please contact Codename One through http://www.codenameone.com/ if you
 * need additional information or have any questions.
 */
#include "TargetConditionals.h"
#if !TARGET_OS_WATCH

#import "CN1RenderBackend.h"
#ifdef CN1_USE_METAL
#import "CN1Metalcompat.h"
#if TARGET_OS_OSX
#import "CN1AppKitCompat.h"
#endif
#import "CN1MetalPipelineCache.h"
#import "CN1MetalGlyphAtlas.h"
#import "METALView.h"
#import "CodenameOne_GLViewController.h"
#import "GLUIImage.h"
#import <CoreText/CoreText.h>

// --------------- Static state ---------------

static __unsafe_unretained id<MTLRenderCommandEncoder> activeEncoder = nil;
static simd_float4x4 currentProjection;
static simd_float4x4 currentModelView;
static simd_float4x4 currentTransform;
static int currentFramebufferWidth = 0;
static int currentFramebufferHeight = 0;
static CN1MetalPipelineCache *pipelineCache = nil;

// Graphics state a mid-frame encoder restart must carry over (see
// CN1MetalFrameFinished): whether a frame is live, the last scissor set on the
// screen encoder, and the active polygon clip (its points, since a new render
// pass starts with a cleared stencil; 0 = none, -1 = degenerate / clip all).
static BOOL frameLive = NO;
// YES while a mutable image's encoder is swapped in for the screen's (see
// CN1MetalBeginMutableImageDraw); its clips are not the screen's to carry.
static BOOL savedScreenStateValid = NO;
static BOOL carriedScissorValid = NO;
static int carriedScissor[4];
static float *carriedPolyX = NULL;
static float *carriedPolyY = NULL;
static int carriedPolyCapacity = 0;
static int carriedPolyN = 0;

// --------------- Per-encoder state cache ---------------
//
// Every drawQuad / drawSolidPrimitive used to call setRenderPipelineState
// and re-upload the matrix struct via setVertexBytes, even when the prior
// draw used the same pipeline and the matrices hadn't changed. For one-off
// fills that's fine, but UI code routinely emits a long burst of same-
// pipeline same-matrix solid-colour fills (gradients-as-scanlines, the
// hellocodenameone TextureBackdropPainter's diagonal stripes when a port
// lacks fillPolygon, RoundRectBorder's per-row interior fill, etc.). At
// burst counts of 100k+ draws, the redundant per-call setVertexBytes for
// a 192-byte matrix struct + the redundant pipeline state-set choke the
// CAMetalLayer command buffer to the point where a textured-backdrop
// dark-mode capture stalled the iOS Metal screenshot suite for ~18
// minutes (until the surrounding step's wall-clock timeout).
//
// Track the last-bound pipeline + matrix bytes per encoder; only forward
// to Metal when they actually changed. Invalidated on every `activeEncoder
// = ...` assignment because Metal command encoders don't carry state
// between encoders -- a fresh encoder needs the first call to actually
// bind the state, even if nominally it matches the previous encoder's.
static __unsafe_unretained id<MTLRenderPipelineState> lastBoundPipelineState = nil;
static CN1MetalMatrices lastBoundMatrices;
static BOOL lastBoundMatricesValid = NO;

// Polygon-shape clip state (#3921). The stencil reference counter is
// per-encoder: every fresh polygon clip increments it and writes the new
// value into the stencil texture, so the test for == reference naturally
// fails against any previously-written area. Keep three depth-stencil
// states, lazily built on first use:
//   AlwaysPass        — default for non-stencil draws (or after Disable)
//   WriteStencilRef   — polygon fill that paints stencil = reference
//   TestStencilEqualRef — subsequent draws clipped to stencil == ref
// We deliberately don't cache "is stencil clip active" because the
// encoder-state cache is reset across mutable-image Begin/End cycles
// (screen encoder state survives that round-trip but our cache doesn't).
// Both Apply and Disable unconditionally re-bind so the encoder state
// always matches the intent, at the cost of a redundant Metal API call
// in the no-op case.
static __strong id<MTLDepthStencilState> depthStencilStateAlwaysPass = nil;
static __strong id<MTLDepthStencilState> depthStencilStateWriteRef = nil;
static __strong id<MTLDepthStencilState> depthStencilStateTestEqualRef = nil;
static uint32_t currentStencilReference = 0;

static inline void invalidateEncoderStateCache(void) {
    lastBoundPipelineState = nil;
    lastBoundMatricesValid = NO;
    // A new encoder starts at stencil reference 0; ApplyPolygonStencilClip
    // bumps to 1 on first use. (The reference counter is encoder-scoped:
    // for the mutable round-trip case, the cached counter is reset when
    // the encoder cache is invalidated, but the *screen* encoder retains
    // its actual stencil values across the mutable detour. That's fine
    // because every fresh Apply call bumps the counter and writes the
    // new reference, so collisions are vanishingly unlikely.)
    currentStencilReference = 0;
}

#define CN1_MATRIX_STACK_DEPTH 32
static simd_float4x4 modelViewStack[CN1_MATRIX_STACK_DEPTH];
static int modelViewStackTop = 0;

static simd_float4x4 identityMatrix(void) {
    return (simd_float4x4){{
        { 1, 0, 0, 0 },
        { 0, 1, 0, 0 },
        { 0, 0, 1, 0 },
        { 0, 0, 0, 1 }
    }};
}

static simd_float4x4 cn1MatrixToSimd(CN1Matrix4 m) {
    simd_float4x4 r;
    memcpy(&r, m.m, sizeof(float) * 16);
    return r;
}

static CN1Matrix4 simdToCn1Matrix(simd_float4x4 m) {
    CN1Matrix4 r;
    memcpy(r.m, &m, sizeof(float) * 16);
    return r;
}

static void ensurePipelineCache(void) {
    if (pipelineCache == nil) {
        pipelineCache = [[CN1MetalPipelineCache alloc] initWithDevice:CN1MetalDevice()];
    }
}

// --------------- Encoder lifecycle ---------------

#ifdef CN1_TEXTURE_CENSUS
#define CN1_TEXCENSUS_SITES 32
static const char *cn1TexSiteNames[CN1_TEXCENSUS_SITES];
static long long cn1TexSiteBytes[CN1_TEXCENSUS_SITES];
static long cn1TexSiteCount[CN1_TEXCENSUS_SITES];
static int cn1TexSiteUsed = 0;
static pthread_mutex_t cn1TexCensusMutex = PTHREAD_MUTEX_INITIALIZER;

void cn1TextureCensusNote(const char *site, id<MTLTexture> t) {
    if(t == nil || site == 0) {
        return;
    }
    long long sz = (long long)[t allocatedSize];
    // Log the big ones individually with their true shape. allocatedSize alone
    // cannot be reasoned about -- a 2048x1536 BGRA8 render target reporting 21MB
    // against a raw 12.6MB is either a bigger texture than you assumed or GPU-side
    // compression metadata, and only the dimensions tell you which.
    if(sz >= 1048576) {
        fprintf(stderr, "[TEX] %-24s %5lux%-5lu fmt=%lu storage=%lu %.2fMB (raw %.2fMB)\n",
                site, (unsigned long)[t width], (unsigned long)[t height],
                (unsigned long)[t pixelFormat], (unsigned long)[t storageMode],
                sz / (1024.0 * 1024.0),
                ([t width] * [t height] * 4.0) / (1024.0 * 1024.0));
        fflush(stderr);
    }
    pthread_mutex_lock(&cn1TexCensusMutex); // cn1-blocking: cn1TexCensusMutex guards the texture census counters; holders update or print them, never wait
    int i = 0;
    for( ; i < cn1TexSiteUsed ; i++) {
        if(cn1TexSiteNames[i] == site) {   // string literals: pointer identity is enough
            break;
        }
    }
    if(i == cn1TexSiteUsed && cn1TexSiteUsed < CN1_TEXCENSUS_SITES) {
        cn1TexSiteNames[cn1TexSiteUsed++] = site;
    }
    if(i < CN1_TEXCENSUS_SITES) {
        cn1TexSiteBytes[i] += sz;
        cn1TexSiteCount[i]++;
    }
    pthread_mutex_unlock(&cn1TexCensusMutex);
}

void cn1TextureCensusDump(const char *label) {
    id<MTLDevice> d = CN1MetalDevice();
    pthread_mutex_lock(&cn1TexCensusMutex); // cn1-blocking: cn1TexCensusMutex guards the texture census counters; holders update or print them, never wait
    // currentAllocatedSize is LIVE; the per-site figures are CUMULATIVE. A site
    // whose cumulative total dwarfs the live total is churn, not residency --
    // which is itself the answer for the scratch/mutable-image paths.
    fprintf(stderr, "[TEX:%s] device live currentAllocatedSize=%.2fMB\n", label,
            d != nil ? [d currentAllocatedSize] / (1024.0 * 1024.0) : 0.0);
    for(int i = 0 ; i < cn1TexSiteUsed ; i++) {
        fprintf(stderr, "[TEX:%s]   %9.2fMB cumulative  %6ld allocs  %s\n", label,
                cn1TexSiteBytes[i] / (1024.0 * 1024.0), cn1TexSiteCount[i],
                cn1TexSiteNames[i]);
    }
    pthread_mutex_unlock(&cn1TexCensusMutex);
    fflush(stderr);
}
#endif

void CN1MetalBeginFrame(id<MTLRenderCommandEncoder> encoder,
                        simd_float4x4 projection,
                        int framebufferWidth,
                        int framebufferHeight) {
    BOOL resume = frameLive && encoder != nil;
    simd_float4x4 carriedTransform = currentTransform;
    BOOL scissorValid = carriedScissorValid;
    int scissor[4] = { carriedScissor[0], carriedScissor[1], carriedScissor[2], carriedScissor[3] };
    int polyN = carriedPolyN;
    activeEncoder = encoder;
    invalidateEncoderStateCache();
    currentProjection = projection;
    currentFramebufferWidth = framebufferWidth;
    currentFramebufferHeight = framebufferHeight;
    // modelView is always identity for 2D UI rendering. The GL path uses it
    // only as a y-flip in drawFrame; our ortho projection bakes the flip in.
    currentModelView = identityMatrix();
    ensurePipelineCache();
    if (!resume) {
        if (modelViewStackTop == 0) {
            currentTransform = identityMatrix();
        }
        carriedScissorValid = NO;
        carriedPolyN = 0;
        frameLive = encoder != nil;
        return;
    }
    // Mid-frame restart: put back what the previous encoder had. The polygon is
    // re-stamped first (it opens the scissor), then the scissor narrowed again.
    currentTransform = carriedTransform;
    if (polyN > 0) {
        CN1MetalApplyPolygonStencilClip(carriedPolyX, carriedPolyY, polyN);
    } else if (polyN < 0) {
        CN1MetalApplyPolygonStencilClip(NULL, NULL, 0);
    }
    if (scissorValid) {
        CN1MetalSetScissor(scissor[0], scissor[1], scissor[2], scissor[3]);
    }
}

void CN1MetalFrameFinished(void) {
    frameLive = NO;
    carriedScissorValid = NO;
    carriedPolyN = 0;
}

void CN1MetalEndFrame(void) {
    activeEncoder = nil;
    invalidateEncoderStateCache();
}

id<MTLRenderCommandEncoder> CN1MetalActiveEncoder(void) {
    return activeEncoder;
}

int CN1MetalFramebufferWidth(void) { return currentFramebufferWidth; }
int CN1MetalFramebufferHeight(void) { return currentFramebufferHeight; }

// Process-lifetime device + command queue cache. The original implementation
// dereferenced [[GLViewController instance] renderingView].layer to fetch the
// CAMetalLayer's device on every call, but -[CN1View layer] is a main-thread-
// only API. Paint runs on the Codename One EDT (a GCD background queue), and
// any drawShape → createAlphaMask → nativePathRendererCreateTexture path
// reaches CN1MetalDevice() from that thread. With Main Thread Checker
// enabled Xcode aborts the process before the first form renders.
//
// METALView publishes its device + command queue once at initWithCoder time
// (main thread) via CN1MetalSetDeviceAndCommandQueue; thereafter the two
// accessors return those statics without touching any CN1View property. The
// queue identity must remain the same one METALView uses for screen
// rendering: mutable-image setup command buffers commit to this queue and
// rely on FIFO ordering with the screen render command buffer so subsequent
// drawImage(mutable) samples land after the mutable's writes. Spinning up
// a separate queue here (e.g. via newCommandQueue against the cached device)
// breaks that ordering — Apple's cross-queue dependency tracker did not
// preserve the visible result in the iOS Metal screenshot suite (the
// DialogTheme TextureBackdropPainter's cached-stripe image rendered only
// behind the dialog, not below it).
static id<MTLDevice> cachedMetalDevice = nil;
static id<MTLCommandQueue> cachedMetalCommandQueue = nil;

void CN1MetalSetDeviceAndCommandQueue(id<MTLDevice> device, id<MTLCommandQueue> queue) {
#ifdef CN1_USE_ARC
    cachedMetalDevice = device;
    cachedMetalCommandQueue = queue;
#else
    // MRR: hold our own retain so both stay alive even after METALView
    // releases its references at process exit. Both are process-lifetime
    // singletons; no matching release is intended.
    if (cachedMetalDevice != device) {
        [device retain];
        [cachedMetalDevice release];
        cachedMetalDevice = device;
    }
    if (cachedMetalCommandQueue != queue) {
        [queue retain];
        [cachedMetalCommandQueue release];
        cachedMetalCommandQueue = queue;
    }
#endif
}

id<MTLDevice> CN1MetalDevice(void) {
    return cachedMetalDevice;
}

id<MTLCommandQueue> CN1MetalCommandQueue(void) {
    return cachedMetalCommandQueue;
}

// --------------- Matrix state ---------------

void CN1MetalSetTransform(CN1Matrix4 transform) {
    currentTransform = cn1MatrixToSimd(transform);
}

CN1Matrix4 CN1MetalGetTransform(void) {
    return simdToCn1Matrix(currentTransform);
}

void CN1MetalLoadIdentity(void) {
    currentModelView = identityMatrix();
}

void CN1MetalPushMatrix(void) {
    if (modelViewStackTop < CN1_MATRIX_STACK_DEPTH) {
        modelViewStack[modelViewStackTop++] = currentModelView;
    }
}

void CN1MetalPopMatrix(void) {
    if (modelViewStackTop > 0) {
        currentModelView = modelViewStack[--modelViewStackTop];
    }
}

void CN1MetalScale(float x, float y, float z) {
    simd_float4x4 s = (simd_float4x4){{
        { x, 0, 0, 0 },
        { 0, y, 0, 0 },
        { 0, 0, z, 0 },
        { 0, 0, 0, 1 }
    }};
    currentModelView = simd_mul(currentModelView, s);
}

void CN1MetalTranslate(float x, float y, float z) {
    simd_float4x4 t = identityMatrix();
    t.columns[3] = (simd_float4){ x, y, z, 1 };
    currentModelView = simd_mul(currentModelView, t);
}

void CN1MetalRotate(float angle, float x, float y, float z) {
    float rad = angle * (float)M_PI / 180.0f;
    float c = cosf(rad);
    float s = sinf(rad);
    float len = sqrtf(x*x + y*y + z*z);
    if (len > 0) { x /= len; y /= len; z /= len; }
    float ic = 1.0f - c;
    simd_float4x4 r = (simd_float4x4){{
        { x*x*ic + c,   y*x*ic + z*s, z*x*ic - y*s, 0 },
        { x*y*ic - z*s, y*y*ic + c,   z*y*ic + x*s, 0 },
        { x*z*ic + y*s, y*z*ic - x*s, z*z*ic + c,   0 },
        { 0, 0, 0, 1 }
    }};
    currentModelView = simd_mul(currentModelView, r);
}

// --------------- Clip state ---------------

void CN1MetalSetScissor(int x, int y, int width, int height) {
    if (activeEncoder == nil) return;
    if (!savedScreenStateValid) {
        carriedScissor[0] = x;
        carriedScissor[1] = y;
        carriedScissor[2] = width;
        carriedScissor[3] = height;
        carriedScissorValid = YES;
    }
    if (width <= 0 || height <= 0) {
        // Empty clip -- this MUST cull everything, it does NOT mean
        // "disable clipping". A 0/negative-size rect arrives here when the
        // framework intersected two non-overlapping clip rectangles (e.g.
        // clipRect after setClip lands fully outside the prior clip), which
        // NativeGraphics collapses to bounds (0,0,0,0). Issue #5263: the old
        // code opened the scissor to the full framebuffer here, so a fully
        // clipped-out fillRect/drawImage painted over the entire screen on
        // the (now default) Metal backend. Callers that genuinely want to
        // disable clipping pass explicit full-framebuffer dimensions (see
        // CN1MetalApplyPolygonStencilClip), which take the normal path below.
        [activeEncoder setScissorRect:(MTLScissorRect){0, 0, 1, 1}];
        return;
    }
    // Clamp to framebuffer; Metal requires scissor to be within the
    // attachment bounds or it fails the render pass.
    int fx = MAX(0, x);
    int fy = MAX(0, y);
    int fw = MIN(width, currentFramebufferWidth - fx);
    int fh = MIN(height, currentFramebufferHeight - fy);
    if (fw <= 0 || fh <= 0) {
        // Clip is entirely outside — cull everything (zero-size scissor).
        [activeEncoder setScissorRect:(MTLScissorRect){0, 0, 1, 1}];
        return;
    }
    [activeEncoder setScissorRect:(MTLScissorRect){
        (NSUInteger)fx, (NSUInteger)fy,
        (NSUInteger)fw, (NSUInteger)fh
    }];
}

// --------------- Polygon stencil clip (#3921) ---------------
//
// Forward declarations for the encoder-state cache helpers defined below
// (drawing-helpers section). The polygon stencil clip needs them too,
// and ANSI C requires the declaration to precede the call.
static inline void bindPipelineStateIfChanged(id<MTLRenderPipelineState> state);
static inline void uploadMatricesIfChanged(NSUInteger atIndex);

static id<MTLDepthStencilState> buildAlwaysPassDepthStencilState(void) {
    MTLDepthStencilDescriptor *desc = [[MTLDepthStencilDescriptor alloc] init];
    desc.depthCompareFunction = MTLCompareFunctionAlways;
    desc.depthWriteEnabled = NO;
    // Front + back stencil descriptors default to "always pass, keep on
    // every outcome" which is exactly what we want for non-stencil
    // draws -- the attachment exists but no draw engages it.
    id<MTLDepthStencilState> state = [CN1MetalDevice() newDepthStencilStateWithDescriptor:desc];
#ifndef CN1_USE_ARC
    [desc release];
#endif
    return state;
}

static id<MTLDepthStencilState> buildWriteStencilRefDepthStencilState(void) {
    MTLDepthStencilDescriptor *desc = [[MTLDepthStencilDescriptor alloc] init];
    desc.depthCompareFunction = MTLCompareFunctionAlways;
    desc.depthWriteEnabled = NO;
    MTLStencilDescriptor *s = [[MTLStencilDescriptor alloc] init];
    s.stencilCompareFunction = MTLCompareFunctionAlways;
    s.stencilFailureOperation = MTLStencilOperationKeep;
    s.depthFailureOperation = MTLStencilOperationKeep;
    s.depthStencilPassOperation = MTLStencilOperationReplace; // write reference
    s.readMask = 0xff;
    s.writeMask = 0xff;
    desc.frontFaceStencil = s;
    desc.backFaceStencil = s;
    id<MTLDepthStencilState> state = [CN1MetalDevice() newDepthStencilStateWithDescriptor:desc];
#ifndef CN1_USE_ARC
    [s release];
    [desc release];
#endif
    return state;
}

static id<MTLDepthStencilState> buildTestStencilEqualRefDepthStencilState(void) {
    MTLDepthStencilDescriptor *desc = [[MTLDepthStencilDescriptor alloc] init];
    desc.depthCompareFunction = MTLCompareFunctionAlways;
    desc.depthWriteEnabled = NO;
    MTLStencilDescriptor *s = [[MTLStencilDescriptor alloc] init];
    s.stencilCompareFunction = MTLCompareFunctionEqual;
    s.stencilFailureOperation = MTLStencilOperationKeep;
    s.depthFailureOperation = MTLStencilOperationKeep;
    s.depthStencilPassOperation = MTLStencilOperationKeep;
    s.readMask = 0xff;
    s.writeMask = 0x00; // never write while testing
    desc.frontFaceStencil = s;
    desc.backFaceStencil = s;
    id<MTLDepthStencilState> state = [CN1MetalDevice() newDepthStencilStateWithDescriptor:desc];
#ifndef CN1_USE_ARC
    [s release];
    [desc release];
#endif
    return state;
}

static void ensureDepthStencilStates(void) {
    if (depthStencilStateAlwaysPass == nil) {
        depthStencilStateAlwaysPass = buildAlwaysPassDepthStencilState();
    }
    if (depthStencilStateWriteRef == nil) {
        depthStencilStateWriteRef = buildWriteStencilRefDepthStencilState();
    }
    if (depthStencilStateTestEqualRef == nil) {
        depthStencilStateTestEqualRef = buildTestStencilEqualRefDepthStencilState();
    }
}

void CN1MetalApplyPolygonStencilClip(const float *xCoords, const float *yCoords, int num) {
    if (activeEncoder == nil || pipelineCache == nil) return;
    if (savedScreenStateValid) {
        // Drawing into a mutable image: nothing to carry for the screen.
    } else if (num >= 3 && xCoords != NULL && yCoords != NULL) {
        // Remember the polygon so a mid-frame restart can re-stamp it (the
        // restart itself passes these same buffers back in).
        if (xCoords != carriedPolyX) {
            if (num > carriedPolyCapacity) {
                float *nx = (float *)realloc(carriedPolyX, sizeof(float) * (size_t)num);
                float *ny = (float *)realloc(carriedPolyY, sizeof(float) * (size_t)num);
                if (nx != NULL) {
                    carriedPolyX = nx;
                }
                if (ny != NULL) {
                    carriedPolyY = ny;
                }
                if (nx != NULL && ny != NULL) {
                    carriedPolyCapacity = num;
                }
            }
            if (num <= carriedPolyCapacity) {
                memcpy(carriedPolyX, xCoords, sizeof(float) * (size_t)num);
                memcpy(carriedPolyY, yCoords, sizeof(float) * (size_t)num);
                carriedPolyN = num;
            } else {
                carriedPolyN = 0;
            }
        }
    } else {
        carriedPolyN = -1;
    }
    if (num < 3 || xCoords == NULL || yCoords == NULL) {
        // Degenerate polygon: nothing inside it can pass -- emulate by
        // shrinking the scissor to a zero-size rect (matches the
        // "everything is clipped out" intent).
        CN1MetalSetScissor(0, 0, 0, 0);
        ensureDepthStencilStates();
        [activeEncoder setDepthStencilState:depthStencilStateAlwaysPass];
        return;
    }
    ensureDepthStencilStates();

    // Bump the reference value (wrap at 255 -> 1 to avoid colliding with
    // the cleared-zero state). Each polygon clip gets a fresh ref so
    // earlier writes can't satisfy the test for the new clip.
    currentStencilReference++;
    if (currentStencilReference > 0xff) {
        currentStencilReference = 1;
    }

    // Open the scissor so the polygon fill isn't truncated by any prior
    // rectangular scissor. The stencil mask will produce the actual
    // shape; later draws may re-narrow with a scissor if the framework
    // also called clipRect with a rect.
    CN1MetalSetScissor(0, 0, currentFramebufferWidth, currentFramebufferHeight);

    // Build the triangle-fan vertex list for the polygon: (0, i, i+1)
    // for i in [1 .. num-1). Matches CN1MetalFillPolygon's convex-only
    // assumption. setVertexBytes has a 4KB cap, so batch like
    // FillPolygon does.
    enum { BATCH_TRIS = 168, BATCH_FLOATS = BATCH_TRIS * 6 };
    float stackBuf[BATCH_FLOATS];

    id<MTLRenderPipelineState> stencilWritePipeline = [pipelineCache pipelineFor:CN1MetalPipelineStencilWrite];
    if (stencilWritePipeline == nil) {
        return;
    }
    bindPipelineStateIfChanged(stencilWritePipeline);
    [activeEncoder setDepthStencilState:depthStencilStateWriteRef];
    [activeEncoder setStencilReferenceValue:currentStencilReference];

    // Polygon points arrive in screen pixel space (CN1's clipRect builds
    // them by transforming the user-coord intersection back through the
    // current transform on the Java side). The shader's vertex stage
    // would otherwise apply the live `currentTransform` again -- a
    // double-transform that shifts and re-rotates the stencil mask. Match
    // the legacy stencil sequence in ClipRect.m: render the polygon with
    // an identity transform, then restore.
    simd_float4x4 savedTransform = currentTransform;
    currentTransform = identityMatrix();
    uploadMatricesIfChanged(1);
    // The solid pipeline expects a fragment colour buffer at index 0. Color
    // writes are masked off on this pipeline so the value doesn't matter,
    // but we still need to bind *something* or the Metal validator will
    // fault. Use zero — premultiplied "discarded" colour.
    simd_float4 dummyColor = (simd_float4){0, 0, 0, 0};
    [activeEncoder setFragmentBytes:&dummyColor length:sizeof(dummyColor) atIndex:0];

    int triRemaining = num - 2;
    int firstTri = 0;
    while (triRemaining > 0) {
        int batch = (triRemaining > BATCH_TRIS) ? BATCH_TRIS : triRemaining;
        int out = 0;
        for (int t = 0; t < batch; t++) {
            int i = 1 + firstTri + t;          // 1, 2, 3, ...
            stackBuf[out++] = xCoords[0];      stackBuf[out++] = yCoords[0];
            stackBuf[out++] = xCoords[i];      stackBuf[out++] = yCoords[i];
            stackBuf[out++] = xCoords[i + 1];  stackBuf[out++] = yCoords[i + 1];
        }
        [activeEncoder setVertexBytes:stackBuf length:(NSUInteger)(out * sizeof(float)) atIndex:0];
        [activeEncoder drawPrimitives:MTLPrimitiveTypeTriangle vertexStart:0 vertexCount:(NSUInteger)(out / 2)];
        firstTri += batch;
        triRemaining -= batch;
    }

    // Restore the user transform so subsequent draws apply the same
    // rotation/scale/translate the framework's been accumulating. The
    // identity swap above was only for the polygon stencil write.
    currentTransform = savedTransform;
    // From now on, every draw on this encoder is masked to pixels where
    // stencil == currentStencilReference.
    [activeEncoder setDepthStencilState:depthStencilStateTestEqualRef];
    [activeEncoder setStencilReferenceValue:currentStencilReference];
}

void CN1MetalDisablePolygonStencilClip(void) {
    if (activeEncoder == nil) return;
    if (!savedScreenStateValid) {
        carriedPolyN = 0;
    }
    ensureDepthStencilStates();
    [activeEncoder setDepthStencilState:depthStencilStateAlwaysPass];
}

// --------------- Drawing helpers ---------------

static CN1MetalMatrices currentMatrices(void) {
    CN1MetalMatrices m;
    m.projection = currentProjection;
    m.modelView = currentModelView;
    m.transform = currentTransform;
    return m;
}

// Binds `state` on activeEncoder only when it differs from the last
// pipeline state we bound on this encoder. Saves a Metal API call per
// draw in the (very common) burst case where many consecutive draws
// reuse the same pipeline (e.g. solid-colour fillRect storms from
// gradient/scanline approximations).
static inline void bindPipelineStateIfChanged(id<MTLRenderPipelineState> state) {
    if (state == lastBoundPipelineState) return;
    [activeEncoder setRenderPipelineState:state];
    lastBoundPipelineState = state;
}

// setVertexBytes for the matrix struct dominates the CPU cost of a
// burst of fills (it's a 192-byte copy into the encoder's argument
// scratch on every call). Skip the upload when the matrix snapshot is
// byte-identical to the last one we uploaded on this encoder. The
// matrix mutators (Set/LoadIdentity/Push/Pop/Scale/Translate/Rotate)
// don't touch this cache themselves -- they only mutate the global
// matrix state; the cache compares against the bytes we last wrote
// and naturally re-uploads on the next draw if they've drifted.
static inline void uploadMatricesIfChanged(NSUInteger atIndex) {
    CN1MetalMatrices matrices = currentMatrices();
    if (lastBoundMatricesValid &&
        memcmp(&matrices, &lastBoundMatrices, sizeof(matrices)) == 0) {
        return;
    }
    [activeEncoder setVertexBytes:&matrices length:sizeof(matrices) atIndex:atIndex];
    lastBoundMatrices = matrices;
    lastBoundMatricesValid = YES;
}

static void drawQuad(CN1MetalPipeline pipeline,
                     const float vertices[8],
                     const float *texcoords, // may be NULL
                     simd_float4 color,
                     id<MTLTexture> texture) {
    if (activeEncoder == nil || pipelineCache == nil) {
        return;
    }
    id<MTLRenderPipelineState> state = [pipelineCache pipelineFor:pipeline];
    if (state == nil) {
        return;
    }
    bindPipelineStateIfChanged(state);

    // buffer(0): positions (8 floats = 4 x (x,y))
    [activeEncoder setVertexBytes:vertices length:sizeof(float) * 8 atIndex:0];
    // buffer(1): matrices
    uploadMatricesIfChanged(1);
    // buffer(2): optional texcoords (only textured/alpha-mask pipelines read this)
    if (texcoords != NULL) {
        [activeEncoder setVertexBytes:texcoords length:sizeof(float) * 8 atIndex:2];
    }
    // Fragment buffer(0): color uniform
    [activeEncoder setFragmentBytes:&color length:sizeof(color) atIndex:0];
    // Fragment texture(0): optional
    if (texture != nil) {
        [activeEncoder setFragmentTexture:texture atIndex:0];
    }
    [activeEncoder drawPrimitives:MTLPrimitiveTypeTriangleStrip vertexStart:0 vertexCount:4];
}

// Draws an arbitrary solid-color primitive (line / line strip / triangle list)
// with the pre-encoded vertex array. Used for DrawLine, DrawRect, FillPolygon.
static void drawSolidPrimitive(MTLPrimitiveType primitive,
                               const float *vertices,
                               int vertexCount,
                               simd_float4 color) {
    if (activeEncoder == nil || pipelineCache == nil || vertexCount <= 0) return;
    id<MTLRenderPipelineState> state = [pipelineCache pipelineFor:CN1MetalPipelineSolidColor];
    if (state == nil) return;
    // setVertexBytes has a 4KB limit; at 8 bytes per vertex (float2) that's
    // 512 vertices. Convex polygons from CN1 are well within that.
    size_t byteCount = sizeof(float) * 2 * (size_t)vertexCount;
    if (byteCount > 4096) return;

    bindPipelineStateIfChanged(state);
    [activeEncoder setVertexBytes:vertices length:byteCount atIndex:0];
    uploadMatricesIfChanged(1);
    [activeEncoder setFragmentBytes:&color length:sizeof(color) atIndex:0];
    [activeEncoder drawPrimitives:primitive vertexStart:0 vertexCount:(NSUInteger)vertexCount];
}

static simd_float4 premultipliedColor(int color, int alpha) {
    float a = alpha / 255.0f;
    return (simd_float4){
        ((color >> 16) & 0xff) / 255.0f * a,
        ((color >> 8)  & 0xff) / 255.0f * a,
        ((color)       & 0xff) / 255.0f * a,
        a
    };
}

// --------------- Public draw primitives ---------------

void CN1MetalFillRect(int color, int alpha, int x, int y, int width, int height) {
    simd_float4 colorV = premultipliedColor(color, alpha);
    float vertices[8] = {
        (float)x,         (float)y,
        (float)(x+width), (float)y,
        (float)x,         (float)(y+height),
        (float)(x+width), (float)(y+height)
    };
    drawQuad(CN1MetalPipelineSolidColor, vertices, NULL, colorV, nil);
}

// GPU line rasterisation snaps each line to the pixel grid: a horizontal
// line at integer y straddles the boundary between row y-1 and row y, so
// hardware antialiasing splits the coverage between two rows at half
// intensity each -- the line ends up looking 2 px wide and washed out.
// The standard fix is to offset the line's endpoints by half a pixel so
// the line passes through the pixel-centre of a single row. The legacy
// DrawLine / DrawRect ops already do this (DrawLine.m:122, DrawRect.m:122).
//
// One catch: `MTLPrimitiveTypeLine` clips at the viewport boundary, and
// pushing endpoints to `(coord + 0.5)` shoves a line that ends at the
// viewport's right/bottom edge (pixel coord == viewport size) just
// outside the [-1, 1] NDC range. For DrawLine that's used inside
// graphics tests like TileImage's source bitmap (a 20x20 mutable image
// drawn with `drawLine(0, 0, 20, 20)` and `drawLine(20, 0, 0, 20)`),
// pushing the (20, 20) endpoint to (20.5, 20.5) makes the GPU clip the
// line entirely, leaving the resulting tile a solid colour with no X
// at all. Snap each endpoint independently: only nudge to a pixel
// centre when doing so would not push it past the viewport, otherwise
// pull back from the boundary by 0.5 to keep the line inside.
//
// DrawRect doesn't need that guard -- its end vertex is `x + width`,
// which is always one pixel past the rect's last drawn pixel, so
// `+ 0.5` lands inside the visible viewport for any valid rect (and
// rect's right/bottom-edge lines are *supposed* to be flush against
// the viewport edge in their natural use case).
static inline float lineCoord(int v, int extent) {
    if (extent > 0 && v >= extent) return (float)v - 0.5f;
    return (float)v + 0.5f;
}
void CN1MetalDrawLine(int color, int alpha, int x1, int y1, int x2, int y2) {
    simd_float4 colorV = premultipliedColor(color, alpha);
    int fbW = currentFramebufferWidth;
    int fbH = currentFramebufferHeight;
    float vertices[4] = {
        lineCoord(x1, fbW), lineCoord(y1, fbH),
        lineCoord(x2, fbW), lineCoord(y2, fbH)
    };
    drawSolidPrimitive(MTLPrimitiveTypeLine, vertices, 2, colorV);
}

void CN1MetalDrawRect(int color, int alpha, int x, int y, int width, int height) {
    simd_float4 colorV = premultipliedColor(color, alpha);
    // Closed rectangle outline as a 5-vertex line strip. +0.5 on every
    // vertex for the same pixel-centre reason as CN1MetalDrawLine.
    float vertices[10] = {
        (float)x         + 0.5f, (float)y          + 0.5f,
        (float)(x+width) + 0.5f, (float)y          + 0.5f,
        (float)(x+width) + 0.5f, (float)(y+height) + 0.5f,
        (float)x         + 0.5f, (float)(y+height) + 0.5f,
        (float)x         + 0.5f, (float)y          + 0.5f
    };
    drawSolidPrimitive(MTLPrimitiveTypeLineStrip, vertices, 5, colorV);
}

void CN1MetalFillPolygon(const float *xCoords, const float *yCoords, int num,
                         int color, int alpha) {
    if (num < 3) return;
    simd_float4 colorV = premultipliedColor(color, alpha);
    // Triangulate as a fan from vertex 0: (0,1,2), (0,2,3), (0,3,4), ...
    // Works for convex polygons only, matching the GL path's assumption.
    //
    // setVertexBytes has a 4KB hard limit (= 512 float2 vertices = ~170
    // triangles per draw call). Polygons with more triangles must be
    // submitted in chunks. The previous implementation silently truncated
    // at 170 triangles, leaving half a 360-point circle unfilled in
    // graphics-fill-polygon. Fix: emit batches of up to BATCH_TRIS
    // triangles, each starting from vertex 0 (so the fan still meets
    // contiguously). Adjacent chunks share the seam vertex (i, i+1) so
    // the visual surface stays gap-free.
    enum { BATCH_TRIS = 168, BATCH_FLOATS = BATCH_TRIS * 6 };
    float stackBuf[BATCH_FLOATS];
    int triRemaining = num - 2;
    int firstTri = 0;
    while (triRemaining > 0) {
        int batch = (triRemaining > BATCH_TRIS) ? BATCH_TRIS : triRemaining;
        int out = 0;
        for (int t = 0; t < batch; t++) {
            int i = 1 + firstTri + t;            // 1, 2, 3, ...
            stackBuf[out++] = xCoords[0];        stackBuf[out++] = yCoords[0];
            stackBuf[out++] = xCoords[i];        stackBuf[out++] = yCoords[i];
            stackBuf[out++] = xCoords[i + 1];    stackBuf[out++] = yCoords[i + 1];
        }
        drawSolidPrimitive(MTLPrimitiveTypeTriangle, stackBuf, out / 2, colorV);
        firstTri += batch;
        triRemaining -= batch;
    }
}

void CN1MetalClearRect(int x, int y, int width, int height) {
    simd_float4 zero = (simd_float4){0, 0, 0, 0};
    float vertices[8] = {
        (float)x,         (float)y,
        (float)(x+width), (float)y,
        (float)x,         (float)(y+height),
        (float)(x+width), (float)(y+height)
    };
    drawQuad(CN1MetalPipelineClearPunch, vertices, NULL, zero, nil);
}

void CN1MetalDrawImage(id<MTLTexture> texture, int alpha, int x, int y, int width, int height) {
    if (texture == nil) return;
    float a = alpha / 255.0f;
    // Texture tint uses straight alpha modulator (no premultiplication here;
    // the fragment shader handles it).
    simd_float4 tint = (simd_float4){ a, a, a, a };
    float vertices[8] = {
        (float)x,         (float)y,
        (float)(x+width), (float)y,
        (float)x,         (float)(y+height),
        (float)(x+width), (float)(y+height)
    };
    // V=0-at-top sampling: memory_row_0 lands at the top vertex. For
    // CN1Image-backed sources, CN1MetalTextureFromUIImage stores them in the
    // GL-compatible layout (memory_row_0 = source's visual BOTTOM), so this
    // mapping renders the source upside-down vs. its natural orientation —
    // matching what GL does for assets designed against its V=1-at-top
    // convention. For mutable-image targets, Phase 3 renders into the texture
    // with user-y=0 at memory_row_0, so V=0-at-top correctly puts the
    // mutable's own top at dest top.
    static const float texcoords[8] = {
        0, 0,
        1, 0,
        0, 1,
        1, 1
    };
    drawQuad(CN1MetalPipelineTexturedRGBA, vertices, texcoords, tint, texture);
}

/**
 * Draws a texture with analytically rounded, antialiased corners.
 *
 * <p>The point of this is what does NOT happen: nobody builds a rounded copy of
 * the bitmap. The runtime used to read a picture back with getRGB, clear the
 * alpha outside the corner arcs, and upload the result as a second image --
 * per picture, inside the layout that produces the first frame. The corners are
 * a property of how the picture is DRAWN, and this is where that belongs.</p>
 *
 * <p>Radius is in destination pixels and is clamped to half the smaller side.</p>
 */
void CN1MetalDrawImageRounded(id<MTLTexture> texture, int alpha, int x, int y,
                              int width, int height, float cornerRadius) {
    CN1MetalDrawImageRegionRounded(texture, alpha, x, y, width, height, cornerRadius,
                                   0.0f, 0.0f, 1.0f, 1.0f);
}

/**
 * CN1MetalDrawImageRounded for PART of the texture: the region (u0, v0, du, dv), in
 * the normalised coordinates of the drawn picture (0,0 top left, 1,1 bottom right),
 * is stretched over the destination and the DESTINATION's corners are rounded.
 *
 * <p>This is what lets a picture scaled to overflow its box -- BoxFit.cover, the
 * gallery's cards -- be drawn rounded without a copy. Drawing the whole picture
 * rounded puts the corners outside the box, where the box's clip cuts them off and
 * the card shows square; so the caller used to read the pixels back, cut the corners
 * into them and upload a second image, holding every such picture twice in memory
 * and twice on the GPU. Showing only the region inside the box, rounded, is the
 * same picture with no second copy.</p>
 */
void CN1MetalDrawImageRegionRounded(id<MTLTexture> texture, int alpha, int x, int y,
                                    int width, int height, float cornerRadius,
                                    float u0, float v0, float du, float dv) {
    if (texture == nil || width <= 0 || height <= 0) return;
    if (du <= 0.0f || dv <= 0.0f) {
        u0 = 0.0f; v0 = 0.0f; du = 1.0f; dv = 1.0f;
    }
    BOOL whole = u0 == 0.0f && v0 == 0.0f && du == 1.0f && dv == 1.0f;
    if (cornerRadius <= 0.0f && whole) {
        CN1MetalDrawImage(texture, alpha, x, y, width, height);
        return;
    }
    if (activeEncoder == nil || pipelineCache == nil) return;
    id<MTLRenderPipelineState> state = [pipelineCache pipelineFor:CN1MetalPipelineTexturedRounded];
    if (state == nil) {
        CN1MetalDrawImage(texture, alpha, x, y, width, height);
        return;
    }
    bindPipelineStateIfChanged(state);

    float a = alpha / 255.0f;
    simd_float4 tint = (simd_float4){ a, a, a, a };
    float vertices[8] = {
        (float)x,         (float)y,
        (float)(x+width), (float)y,
        (float)x,         (float)(y+height),
        (float)(x+width), (float)(y+height)
    };
    // Same V=0-at-top mapping CN1MetalDrawImage uses; see the note there for why
    // the source is stored bottom-up.
    static const float texcoords[8] = { 0, 0,  1, 0,  0, 1,  1, 1 };
    [activeEncoder setVertexBytes:vertices length:sizeof(float) * 8 atIndex:0];
    uploadMatricesIfChanged(1);
    [activeEncoder setVertexBytes:texcoords length:sizeof(float) * 8 atIndex:2];
    [activeEncoder setFragmentBytes:&tint length:sizeof(tint) atIndex:0];
    // A zero radius is valid here: the rounded pipeline at r = 0 is a plain
    // textured draw of the region, which CN1MetalDrawImage cannot do.
    simd_float4 params = (simd_float4){ (float)width, (float)height,
                                        cornerRadius > 0.0f ? cornerRadius : 0.0f, 0.0f };
    [activeEncoder setFragmentBytes:&params length:sizeof(params) atIndex:1];
    simd_float4 region = (simd_float4){ u0, v0, du, dv };
    [activeEncoder setFragmentBytes:&region length:sizeof(region) atIndex:2];
    [activeEncoder setFragmentTexture:texture atIndex:0];
    [activeEncoder drawPrimitives:MTLPrimitiveTypeTriangleStrip vertexStart:0 vertexCount:4];
}

void CN1MetalDrawLens(id<MTLTexture> texture, int x, int y, int w, int h,
                      int fw, int fh, float magnify, float aberration,
                      int tintColor, float tintStrength, float cornerRadiusPx) {
    if (activeEncoder == nil || pipelineCache == nil || texture == nil) {
        return;
    }
    id<MTLRenderPipelineState> state = [pipelineCache pipelineFor:CN1MetalPipelineLens];
    if (state == nil) {
        return;
    }
    bindPipelineStateIfChanged(state);
    float vertices[8] = {
        (float)x,       (float)y,
        (float)(x+w),   (float)y,
        (float)x,       (float)(y+h),
        (float)(x+w),   (float)(y+h)
    };
    // The source is a direct BLIT of the screen region (memory row 0 = region top),
    // so V=0-at-top samples the correct (un-flipped) orientation.
    static const float texcoords[8] = { 0, 0,  1, 0,  0, 1,  1, 1 };
    [activeEncoder setVertexBytes:vertices length:sizeof(float) * 8 atIndex:0];
    uploadMatricesIfChanged(1);
    [activeEncoder setVertexBytes:texcoords length:sizeof(float) * 8 atIndex:2];
    simd_float4 p0 = (simd_float4){ (float)fw, (float)fh, magnify, aberration };
    simd_float4 p1 = (simd_float4){ ((tintColor >> 16) & 0xff) / 255.0f,
                                    ((tintColor >> 8) & 0xff) / 255.0f,
                                    (tintColor & 0xff) / 255.0f, tintStrength };
    simd_float4 p2 = (simd_float4){ cornerRadiusPx, 0.0f, 0.0f, 0.0f };
    [activeEncoder setFragmentBytes:&p0 length:sizeof(p0) atIndex:0];
    [activeEncoder setFragmentBytes:&p1 length:sizeof(p1) atIndex:1];
    [activeEncoder setFragmentBytes:&p2 length:sizeof(p2) atIndex:2];
    [activeEncoder setFragmentTexture:texture atIndex:0];
    [activeEncoder drawPrimitives:MTLPrimitiveTypeTriangleStrip vertexStart:0 vertexCount:4];
}

void CN1MetalDrawColorMatrix(id<MTLTexture> texture, id<MTLTexture> mask, int x, int y, int w, int h,
                             int fw, int fh, const float* matrix, float cornerRadiusPx, float amount) {
    if (activeEncoder == nil || pipelineCache == nil || texture == nil || matrix == NULL) {
        return;
    }
    id<MTLRenderPipelineState> state = [pipelineCache pipelineFor:CN1MetalPipelineColorMatrix];
    if (state == nil) {
        return;
    }
    bindPipelineStateIfChanged(state);
    float vertices[8] = {
        (float)x,       (float)y,
        (float)(x+w),   (float)y,
        (float)x,       (float)(y+h),
        (float)(x+w),   (float)(y+h)
    };
    // The source is a direct blit of the screen region (row 0 = region top) and the
    // mask is sampled exactly as CN1MetalDrawImage would draw it over the region, so
    // both use the V=0-at-top mapping.
    static const float texcoords[8] = { 0, 0,  1, 0,  0, 1,  1, 1 };
    [activeEncoder setVertexBytes:vertices length:sizeof(float) * 8 atIndex:0];
    uploadMatricesIfChanged(1);
    [activeEncoder setVertexBytes:texcoords length:sizeof(float) * 8 atIndex:2];
    simd_float4 rows[4] = {
        (simd_float4){ matrix[0], matrix[1], matrix[2], matrix[3] },
        (simd_float4){ matrix[4], matrix[5], matrix[6], matrix[7] },
        (simd_float4){ matrix[8], matrix[9], matrix[10], matrix[11] },
        (simd_float4){ (float)fw, (float)fh, cornerRadiusPx, amount }
    };
    simd_float4 flags = (simd_float4){ mask != nil ? 1.0f : 0.0f, 0.0f, 0.0f, 0.0f };
    [activeEncoder setFragmentBytes:rows length:sizeof(rows) atIndex:0];
    [activeEncoder setFragmentBytes:&flags length:sizeof(flags) atIndex:1];
    [activeEncoder setFragmentTexture:texture atIndex:0];
    // A bound texture is required even when unused; the source doubles as a dummy.
    [activeEncoder setFragmentTexture:(mask != nil ? mask : texture) atIndex:1];
    [activeEncoder drawPrimitives:MTLPrimitiveTypeTriangleStrip vertexStart:0 vertexCount:4];
}

// Scratch textures of the GPU glass, reused across frames: 0 = the raw backdrop,
// 1 and 2 = the material / blur ping-pong pair. Sizes are rounded up so a glass
// rect that changes every frame (the pulsing tab bar) does not reallocate them.
static id<MTLTexture> cn1GlassScratch[3];

static id<MTLTexture> cn1GlassTexture(int slot, int w, int h) {
    id<MTLTexture> t = cn1GlassScratch[slot];
    if (t != nil && (int)t.width >= w && (int)t.height >= h) {
        return t;
    }
    id<MTLDevice> device = CN1MetalDevice();
    if (device == nil) {
        return nil;
    }
    int aw = (w + 63) & ~63;
    int ah = (h + 63) & ~63;
    if (t != nil) {
        aw = MAX(aw, (int)t.width);
        ah = MAX(ah, (int)t.height);
    }
    MTLTextureDescriptor *desc = [MTLTextureDescriptor
        texture2DDescriptorWithPixelFormat:MTLPixelFormatBGRA8Unorm width:aw height:ah mipmapped:NO];
    desc.usage = MTLTextureUsageRenderTarget | MTLTextureUsageShaderRead;
    desc.storageMode = MTLStorageModePrivate;
    id<MTLTexture> nt = [device newTextureWithDescriptor:desc];
    CN1_TEX_NOTE("glassGpuScratch", nt);
    if (nt == nil) {
        return nil;
    }
#ifndef CN1_USE_ARC
    [cn1GlassScratch[slot] release];
#endif
    cn1GlassScratch[slot] = nt;
    return nt;
}

// One offscreen full-viewport pass of a glass pipeline.
static void cn1GlassPass(id<MTLCommandBuffer> cb, id<MTLRenderPipelineState> ps, id<MTLTexture> target,
                         int w, int h, id<MTLTexture> src, const void *b0, size_t l0, const void *b1, size_t l1,
                         const void *b2, size_t l2) {
    MTLRenderPassDescriptor *d = [MTLRenderPassDescriptor renderPassDescriptor];
    d.colorAttachments[0].texture = target;
    d.colorAttachments[0].loadAction = MTLLoadActionDontCare;
    d.colorAttachments[0].storeAction = MTLStoreActionStore;
    id<MTLRenderCommandEncoder> enc = [cb renderCommandEncoderWithDescriptor:d];
    if (enc == nil) {
        return;
    }
    [enc setRenderPipelineState:ps];
    [enc setViewport:(MTLViewport){ 0.0, 0.0, (double)w, (double)h, 0.0, 1.0 }];
    if (b0 != NULL) { [enc setFragmentBytes:b0 length:l0 atIndex:0]; }
    if (b1 != NULL) { [enc setFragmentBytes:b1 length:l1 atIndex:1]; }
    if (b2 != NULL) { [enc setFragmentBytes:b2 length:l2 atIndex:2]; }
    [enc setFragmentTexture:src atIndex:0];
    [enc drawPrimitives:MTLPrimitiveTypeTriangle vertexStart:0 vertexCount:3];
    [enc endEncoding];
}

BOOL CN1MetalGlassEncode(id<MTLCommandBuffer> cb, id<MTLTexture> backdrop, int fx, int fy, int fw, int fh,
                         float rad, float sat, float scale, float offset, float curve, float curveMid,
                         CN1MetalGlassPatch *out) {
    if (cb == nil || backdrop == nil || pipelineCache == nil || out == NULL || fw <= 0 || fh <= 0) {
        return NO;
    }
    id<MTLRenderPipelineState> pm = [pipelineCache pipelineFor:CN1MetalPipelineGlassMaterial];
    id<MTLRenderPipelineState> ph = [pipelineCache pipelineFor:CN1MetalPipelineGlassBoxH];
    id<MTLRenderPipelineState> pv = [pipelineCache pipelineFor:CN1MetalPipelineGlassBoxV];
    id<MTLRenderPipelineState> po = [pipelineCache pipelineFor:CN1MetalPipelineGlassOptics];
    if (pm == nil || ph == nil || pv == nil || po == nil) {
        return NO;
    }
    int texW = (int)backdrop.width, texH = (int)backdrop.height;
    int pad = (int)ceilf(rad) * 3 + 1;
    int bw = fw + 2 * pad, bh = fh + 2 * pad;
    int ax0 = fx - pad; if (ax0 < 0) ax0 = 0;
    int ay0 = fy - pad; if (ay0 < 0) ay0 = 0;
    int ax1 = fx + fw + pad; if (ax1 > texW) ax1 = texW;
    int ay1 = fy + fh + pad; if (ay1 > texH) ay1 = texH;
    int aw = ax1 - ax0, ah = ay1 - ay0;
    if (aw <= 0 || ah <= 0) {
        return NO;
    }
    id<MTLTexture> a = cn1GlassTexture(0, aw, ah);
    id<MTLTexture> b = cn1GlassTexture(1, bw, bh);
    id<MTLTexture> t = cn1GlassTexture(2, bw, bh);
    if (a == nil || b == nil || t == nil) {
        return NO;
    }
    id<MTLBlitCommandEncoder> blit = [cb blitCommandEncoder];
    [blit copyFromTexture:backdrop sourceSlice:0 sourceLevel:0
              sourceOrigin:MTLOriginMake(ax0, ay0, 0) sourceSize:MTLSizeMake(aw, ah, 1)
                 toTexture:a destinationSlice:0 destinationLevel:0
         destinationOrigin:MTLOriginMake(0, 0, 0)];
    [blit endEncoding];
    // 1) Colour material into the padded buffer, edges replicated.
    simd_int4 mp = (simd_int4){ fx - pad - ax0, fy - pad - ay0, aw, ah };
    simd_float4 m1 = (simd_float4){ sat, scale, offset, curve };
    simd_float4 m2 = (simd_float4){ curveMid, 0, 0, 0 };
    cn1GlassPass(cb, pm, b, bw, bh, a, &mp, sizeof(mp), &m1, sizeof(m1), &m2, sizeof(m2));
    // 2) Three box-blur iterations (glassGaussianBlur), each horizontal then vertical.
    if (rad >= 0.75f) {
        int r = (int)(rad + 0.5f);
        if (r < 1) { r = 1; }
        simd_int4 bp = (simd_int4){ r, bw, bh, 0 };
        for (int i = 0; i < 3; i++) {
            cn1GlassPass(cb, ph, t, bw, bh, b, &bp, sizeof(bp), NULL, 0, NULL, 0);
            cn1GlassPass(cb, pv, b, bw, bh, t, &bp, sizeof(bp), NULL, 0, NULL, 0);
        }
    }
    out->blurred = b;
    out->raw = a;
    out->pad = pad;
    out->bw = bw;
    out->bh = bh;
    out->rawX = fx - ax0;
    out->rawY = fy - ay0;
    out->rawW = aw;
    out->rawH = ah;
    return YES;
}

void CN1MetalDrawGlass(const CN1MetalGlassPatch *patch, int x, int y, int w, int h, int fw, int fh,
                       float cornerRadius, float s, float refract, float specular, float outline) {
    if (activeEncoder == nil || pipelineCache == nil || patch == NULL || patch->blurred == nil) {
        return;
    }
    id<MTLRenderPipelineState> state = [pipelineCache pipelineFor:CN1MetalPipelineGlassOptics];
    if (state == nil) {
        return;
    }
    bindPipelineStateIfChanged(state);
    float vertices[8] = {
        (float)x,       (float)y,
        (float)(x+w),   (float)y,
        (float)x,       (float)(y+h),
        (float)(x+w),   (float)(y+h)
    };
    static const float texcoords[8] = { 0, 0,  1, 0,  0, 1,  1, 1 };
    [activeEncoder setVertexBytes:vertices length:sizeof(float) * 8 atIndex:0];
    uploadMatricesIfChanged(1);
    [activeEncoder setVertexBytes:texcoords length:sizeof(float) * 8 atIndex:2];
    simd_float4 p0 = (simd_float4){ (float)fw, (float)fh, cornerRadius, s };
    simd_float4 p1 = (simd_float4){ refract, specular, outline, 0 };
    simd_int4 p2 = (simd_int4){ patch->pad, patch->bw, patch->bh, 0 };
    simd_int4 p3 = (simd_int4){ patch->rawX, patch->rawY, patch->rawW, patch->rawH };
    [activeEncoder setFragmentBytes:&p0 length:sizeof(p0) atIndex:0];
    [activeEncoder setFragmentBytes:&p1 length:sizeof(p1) atIndex:1];
    [activeEncoder setFragmentBytes:&p2 length:sizeof(p2) atIndex:2];
    [activeEncoder setFragmentBytes:&p3 length:sizeof(p3) atIndex:3];
    [activeEncoder setFragmentTexture:patch->blurred atIndex:0];
    [activeEncoder setFragmentTexture:patch->raw atIndex:1];
    [activeEncoder drawPrimitives:MTLPrimitiveTypeTriangleStrip vertexStart:0 vertexCount:4];
}

void CN1MetalDrawGlassLens(id<MTLTexture> texture, int srcX, int srcY, int srcW, int srcH,
                           int qx, int qy, int qw, int qh, float s,
                           float lx, float ly, float lw, float lh, float cornerRadiusPx,
                           const float* optics, float amount) {
    if (activeEncoder == nil || pipelineCache == nil || texture == nil || optics == NULL) {
        return;
    }
    id<MTLRenderPipelineState> state = [pipelineCache pipelineFor:CN1MetalPipelineGlassLens];
    if (state == nil) {
        return;
    }
    bindPipelineStateIfChanged(state);
    float vertices[8] = {
        (float)qx,        (float)qy,
        (float)(qx + qw), (float)qy,
        (float)qx,        (float)(qy + qh),
        (float)(qx + qw), (float)(qy + qh)
    };
    static const float texcoords[8] = { 0, 0,  1, 0,  0, 1,  1, 1 };
    [activeEncoder setVertexBytes:vertices length:sizeof(float) * 8 atIndex:0];
    uploadMatricesIfChanged(1);
    [activeEncoder setVertexBytes:texcoords length:sizeof(float) * 8 atIndex:2];
    // geo: the quad in physical pixels (x, y, w, h); lens: the lens rect;
    // src: the blit's origin and size; misc: corner radius, amount.
    simd_float4 geo = (simd_float4){ qx * s, qy * s, qw * s, qh * s };
    simd_float4 lens = (simd_float4){ lx, ly, lw, lh };
    simd_float4 src = (simd_float4){ (float)srcX, (float)srcY, (float)srcW, (float)srcH };
    simd_float4 misc = (simd_float4){ cornerRadiusPx, amount, 0, 0 };
    float o[16];
    for (int i = 0; i < 16; i++) { o[i] = optics[i]; }
    [activeEncoder setFragmentBytes:&geo length:sizeof(geo) atIndex:0];
    [activeEncoder setFragmentBytes:&lens length:sizeof(lens) atIndex:1];
    [activeEncoder setFragmentBytes:&src length:sizeof(src) atIndex:2];
    [activeEncoder setFragmentBytes:&misc length:sizeof(misc) atIndex:3];
    [activeEncoder setFragmentBytes:o length:sizeof(o) atIndex:4];
    [activeEncoder setFragmentTexture:texture atIndex:0];
    [activeEncoder drawPrimitives:MTLPrimitiveTypeTriangleStrip vertexStart:0 vertexCount:4];
}

void CN1MetalTileImage(id<MTLTexture> texture, int alpha,
                       int x, int y, int width, int height,
                       int imageWidth, int imageHeight) {
    if (texture == nil || width <= 0 || height <= 0 || imageWidth <= 0 || imageHeight <= 0) return;
    float a = alpha / 255.0f;
    simd_float4 tint = (simd_float4){ a, a, a, a };

    for (int yPos = 0; yPos < height; yPos += imageHeight) {
        int dh = imageHeight;
        if (yPos + dh > height) dh = height - yPos;
        float vMax = (float)dh / (float)imageHeight;
        for (int xPos = 0; xPos < width; xPos += imageWidth) {
            int dw = imageWidth;
            if (xPos + dw > width) dw = width - xPos;
            float uMax = (float)dw / (float)imageWidth;
            int dx = x + xPos;
            int dy = y + yPos;
            float vertices[8] = {
                (float)dx,        (float)dy,
                (float)(dx + dw), (float)dy,
                (float)dx,        (float)(dy + dh),
                (float)(dx + dw), (float)(dy + dh)
            };
            float texcoords[8] = {
                0.0f, 0.0f,
                uMax, 0.0f,
                0.0f, vMax,
                uMax, vMax
            };
            drawQuad(CN1MetalPipelineTexturedRGBA, vertices, texcoords, tint, texture);
        }
    }
}

// --------------- Text rendering (CoreText glyph atlas) ---------------
//
// Per the Metal-port plan's Phase 4: shape the string via CoreText and
// emit one alpha-mask quad per glyph against the per-(font, pointSize)
// R8 atlas owned by CN1MetalGlyphAtlas. There is no whole-string CG-
// rasterise fallback -- the plan was explicit ("Delete DrawStringTextureCache
// usage on the Metal path -- no more whole-string LRU"). If the atlas
// or CTLine cannot be built we log and skip the string; that exposes
// the failure rather than papering over it with a different pipeline
// that would silently mask the bug.

// Returns the effective screen-pixel scale baked into the current
// transform. The vertex shader applies `projection * modelView *
// transform * pos`; projection / modelView are stable per frame and
// expressed in framebuffer units, so any *additional* scaling comes
// from `currentTransform`. For text rendering we want to know that
// effective scale up front so the glyph atlas can rasterise at the
// matching pixel size; otherwise the atlas glyph art (rasterised at
// font.pointSize) is sampled through a stretched quad and the glyph
// turns into a smear at every `g.setTransform(scale)` site -- e.g.
// the SVG transcoder painting `<text>` under a viewBox-to-display
// scale, which is the most visible offender.
//
// Pulls a uniform scale by averaging the magnitudes of the two basis
// vectors of the upper-left 2x2 (sx along the X column, sy along the
// Y column). Shear-only or pure-rotation matrices return 1 because
// both column magnitudes stay at 1; pure scale returns the scale.
// We do *not* try to handle non-uniform scale separately -- the
// glyph atlas slot key is one float (pointSize), so even if the
// SVG draws with sx != sy we have to pick one. Going with the
// geometric mean keeps the rasterised glyph close to either bound
// and the residual GPU stretch only kicks in along the dimension
// that's farther from the mean.
static inline float currentTransformGlyphScale(void) {
    float c0x = currentTransform.columns[0].x;
    float c0y = currentTransform.columns[0].y;
    float c1x = currentTransform.columns[1].x;
    float c1y = currentTransform.columns[1].y;
    float sx = sqrtf(c0x * c0x + c0y * c0y);
    float sy = sqrtf(c1x * c1x + c1y * c1y);
    float s = (sx + sy) * 0.5f;
    // Reject NaN / inf / non-positive values: any of those would
    // poison `font.pointSize * s` below and produce a CN1Font with
    // bad metrics that hangs the CTLine layout. `isfinite` is true
    // only for finite numbers; treat anything else as "use unscaled
    // font" by returning 1.0 (the `useScaledFont` gate at the call
    // site clears that to the fast path).
    if (!isfinite(s) || s <= 0.0f) return 1.0f;
    // Cap at 8x to keep the atlas from rasterising absurdly large
    // bitmaps for a runaway transform; well past 8x the difference
    // between "atlas-perfect" and "sampled-and-filtered" is below
    // what the user can see anyway.
    if (s < 1.0f) s = 1.0f;     // No down-rasterising; 1px atlas is fine for downscale.
    if (s > 8.0f) s = 8.0f;
    return s;
}

void CN1MetalDrawString(NSString *str, CN1Font *font, int color, int alpha, int x, int y) {
    if (str == nil || font == nil || str.length == 0) return;

    // CoreText shapes glyphs and the atlas rasterises them at font.pointSize
    // — but the active Graphics transform may be scaling the whole drawing
    // up before the framebuffer write. If we hand the shader a quad sized to
    // the unscaled glyph and let the transform stretch it on the GPU, the
    // result is a smeared/blurry glyph (Codename One's SVG transcoder paints
    // viewBox-relative text through `g.setTransform(scale*translate)`, so the
    // screen scale is routinely 2x-4x). Detect the scale baked into
    // `currentTransform` and rasterise the atlas at the effective pixel size
    // so the shader transform produces a 1:1 sample. We then divide the
    // returned glyph metrics back down by the same factor so the vertex
    // coords stay in unscaled space — the GPU re-applies `currentTransform`
    // for free and the final on-screen position matches the unscaled path.
    float glyphScale = currentTransformGlyphScale();
    BOOL useScaledFont = (glyphScale > 1.01f);
    CN1Font *renderFont = useScaledFont
        ? [font fontWithSize:font.pointSize * glyphScale]
        : font;
    if (renderFont == nil) {
        renderFont = font;
        useScaledFont = NO;
    }

    // The atlas is resolved PER RUN below (not once for renderFont). CoreText
    // font-substitutes any character the base font lacks — emoji to Apple
    // Color Emoji, CJK/Arabic/Hebrew to their own fonts — and emits a separate
    // run whose glyph ids index THAT font, not renderFont. Rasterising those
    // ids against renderFont's glyph table produced unrelated glyphs (the
    // "random Chinese characters" emoji bug). Each run now rasterises against
    // the font CoreText actually resolved for it.

    // Pass the CN1Font directly as the kCTFontAttributeName value. CoreText
    // accepts CN1Font here and uses it to drive glyph mapping and positions
    // -- keeping the CTLine completely consistent with how UIKit's
    // drawAtPoint:withAttributes: shapes the same string. Bridging through
    // atlas.ctFont (built via CTFontCreateWithFontDescriptor) was producing
    // slightly different metrics for the first DrawString call after a
    // fresh form, which surfaced as the TL panel of graphics-draw-string-
    // decorated rendering larger/wider glyphs than TR/BL/BR despite
    // identical Java state.
    NSDictionary *attrs = @{ (__bridge NSString *)kCTFontAttributeName: renderFont };
    CFAttributedStringRef attrStr = CFAttributedStringCreate(NULL,
                                                             (__bridge CFStringRef)str,
                                                             (__bridge CFDictionaryRef)attrs);
    if (attrStr == NULL) {
        NSLog(@"CN1MetalDrawString: CFAttributedStringCreate failed for \"%@\"; string skipped", str);
        return;
    }
    CTLineRef line = CTLineCreateWithAttributedString(attrStr);
    CFRelease(attrStr);
    if (line == NULL) {
        NSLog(@"CN1MetalDrawString: CTLineCreateWithAttributedString failed for \"%@\"; string skipped", str);
        return;
    }

    // cn1's drawString convention: (x, y) is the TOP-LEFT of the line bbox
    // in Y-down screen coords (matches the GL path's whole-string-bitmap
    // approach where drawAtPoint:withAttributes: puts line TOP at the given
    // point). UIKit's drawAtPoint then places the baseline at point.y +
    // font.ascender; we mirror that exactly so per-glyph positioning lines
    // up with the Phase-2 fallback and with GL output. Using CN1Font.ascender
    // (not CTFontGetAscent) is intentional — UIKit's metric is what
    // drawAtPoint references and the values can disagree slightly across
    // fonts.
    //
    // Use the ORIGINAL font's ascender (and the original pointSize) so the
    // baseline lands where the caller-side framework expects, even when we
    // upscaled the atlas. The atlas-internal metrics (renderFont) reflect
    // the rasterised size; we divide them by `glyphScale` below to bring
    // them back into caller-side coords.
    float baselineY = (float)y + (float)font.ascender;
    float invScale = useScaledFont ? (1.0f / glyphScale) : 1.0f;

    simd_float4 colorV = premultipliedColor(color, alpha);
    // Colour-emoji runs draw through the TexturedRGBA pipeline, which samples
    // the premultiplied BGRA atlas and multiplies by a straight alpha
    // modulator (same as DrawImage) — the glyph keeps its own colours and is
    // NOT tinted with the text colour.
    float emojiA = alpha / 255.0f;
    simd_float4 emojiTint = (simd_float4){ emojiA, emojiA, emojiA, emojiA };

    CFArrayRef runs = CTLineGetGlyphRuns(line);
    CFIndex runCount = CFArrayGetCount(runs);
    for (CFIndex r = 0; r < runCount; r++) {
        CTRunRef run = CFArrayGetValueAtIndex(runs, r);
        CFIndex glyphCount = CTRunGetGlyphCount(run);
        if (glyphCount == 0) continue;

        // Resolve the atlas for the font CoreText chose for THIS run. The
        // kCTFontAttributeName value is a CTFontRef for runs CoreText
        // font-substituted (the fallback font — emoji/CJK/etc.), but for the
        // base run it can be the very CN1Font we passed in as the shaping
        // attribute. CN1Font and CTFontRef are NOT toll-free bridged, so probe
        // the CF type before calling CTFont C functions on it; fall back to
        // the CN1Font entry point (and finally renderFont) otherwise.
        CFDictionaryRef runAttrs = CTRunGetAttributes(run);
        CFTypeRef fontVal = (runAttrs != NULL)
            ? CFDictionaryGetValue(runAttrs, kCTFontAttributeName) : NULL;
        CN1MetalGlyphAtlas *atlas;
        if (fontVal != NULL && CFGetTypeID(fontVal) == CTFontGetTypeID()) {
            atlas = [CN1MetalGlyphAtlas atlasForCTFont:(CTFontRef)fontVal];
        } else if (fontVal != NULL && [(__bridge id)fontVal isKindOfClass:[CN1Font class]]) {
            atlas = [CN1MetalGlyphAtlas atlasForFont:(__bridge CN1Font *)fontVal];
        } else {
            atlas = [CN1MetalGlyphAtlas atlasForFont:renderFont];
        }
        if (atlas == nil) continue;     // device unavailable / atlas full
        BOOL atlasIsColor = atlas.isColor;

        const CGGlyph *glyphPtr = CTRunGetGlyphsPtr(run);
        CGGlyph *glyphBuf = NULL;
        if (glyphPtr == NULL) {
            glyphBuf = (CGGlyph *)malloc(sizeof(CGGlyph) * (size_t)glyphCount);
            CTRunGetGlyphs(run, CFRangeMake(0, glyphCount), glyphBuf);
            glyphPtr = glyphBuf;
        }
        const CGPoint *posPtr = CTRunGetPositionsPtr(run);
        CGPoint *posBuf = NULL;
        if (posPtr == NULL) {
            posBuf = (CGPoint *)malloc(sizeof(CGPoint) * (size_t)glyphCount);
            CTRunGetPositions(run, CFRangeMake(0, glyphCount), posBuf);
            posPtr = posBuf;
        }

        for (CFIndex i = 0; i < glyphCount; i++) {
            CGGlyph g = glyphPtr[i];
            CN1MetalGlyphSlot *slot = [atlas slotForGlyph:g];
            if (slot == nil) continue;          // atlas full
            if (slot.width == 0) continue;      // empty glyph (space, control)

            // Read texture + dims AFTER slotForGlyph: a first-reference glyph
            // can trigger tryGrowAtlas, which replaces the MTLTexture and
            // doubles textureWidth/Height. Capturing before the loop would
            // sample a freed texture / wrong UVs for everything past the grow.
            // An oversized glyph lives in a texture of its own (#6393).
            id<MTLTexture> atlasTex = slot.ownTexture != nil ? slot.ownTexture : atlas.texture;
            int textureW = slot.ownTexture != nil ? slot.width : atlas.textureWidth;
            int textureH = slot.ownTexture != nil ? slot.height : atlas.textureHeight;

            // Slot bitmap covers (bbox + 2px padding). Place the slot's
            // top-left so the glyph art lines up with where CT expects:
            //   bbox-left-on-screen  = x + posX + bearingX
            //   bbox-top-on-screen   = baselineY - posY - (bearingY + bbox.height)
            // Slot extends 1px above and to the left of the bbox.
            //
            // When the atlas was rasterised at the upscaled size, the
            // CoreText positions and slot metrics are in renderFont-pixel
            // space (which is glyphScale times the caller-side pixel space).
            // Divide each one back down by glyphScale so the emitted vertex
            // coords live in caller-side space — the vertex shader will
            // re-apply currentTransform (the same scale we factored out) and
            // produce a quad of the correct on-screen size, sampling
            // 1:1 against the now-matching atlas.
            float posX = (float)posPtr[i].x * invScale;
            float posY = (float)posPtr[i].y * invScale;
            float bearingX = slot.bearingX * invScale;
            float bearingY = slot.bearingY * invScale;
            float bboxHeight = slot.bboxHeight * invScale;
            // Slot width/height and the 1px padding are BITMAP pixels; a glyph
            // rasterised below full size (slot.rasterScale < 1, see
            // CN1_METAL_GLYPH_RASTER_MAX) is scaled back up by the quad.
            float rs = slot.rasterScale > 0.0f ? slot.rasterScale : 1.0f;
            float bitmapToCaller = invScale / rs;
            float gx = (float)x + posX + bearingX - bitmapToCaller;
            float gy = baselineY - posY - (bearingY + bboxHeight) - bitmapToCaller;
            float gw = (float)slot.width * bitmapToCaller;
            float gh = (float)slot.height * bitmapToCaller;

            float vertices[8] = {
                gx,        gy,
                gx + gw,   gy,
                gx,        gy + gh,
                gx + gw,   gy + gh
            };

            // CN1MetalGlyphAtlas rasterises with default Y-up CG; the
            // glyph ends up right-side-up in raster memory order with
            // memory_row_0 at the slot's TOP edge. V=0-at-top sampling
            // maps the slot rect to the dest quad without a flip.
            float u0 = (float)slot.atlasX / (float)textureW;
            float u1 = (float)(slot.atlasX + slot.width) / (float)textureW;
            float v0 = (float)slot.atlasY / (float)textureH;
            float v1 = (float)(slot.atlasY + slot.height) / (float)textureH;
            float texcoords[8] = {
                u0, v0,
                u1, v0,
                u0, v1,
                u1, v1,
            };

            if (atlasIsColor) {
                // Premultiplied BGRA emoji glyph: sample-and-modulate by alpha,
                // no colour tint. Matches CN1MetalDrawImage's blend path.
                drawQuad(CN1MetalPipelineTexturedRGBA, vertices, texcoords, emojiTint, atlasTex);
            } else {
                drawQuad(CN1MetalPipelineAlphaMask, vertices, texcoords, colorV, atlasTex);
            }
        }

        if (glyphBuf) free(glyphBuf);
        if (posBuf) free(posBuf);
    }

    CFRelease(line);
}

// --------------- Gradient rendering ---------------
// Per the Metal-port plan's Phase 1 pipeline list (linear-gradient,
// radial-gradient): pure-GPU MSL shaders, no CGBitmap rasterise, no
// LRU cache. The shaders interpolate startColor->endColor across the
// quad in 0..1 texcoord space; see cn1_fs_linear_gradient and
// cn1_fs_radial_gradient in CN1MetalShaders.metal.

// Convert a 0xAARRGGBB int (alpha=0 implies opaque, matching Java's
// historical createImage/setColor convention) to a premultiplied
// simd_float4. Used by the gradient shaders, which expect premultiplied
// inputs because the pipeline blend factors are (One, OneMinusSrcAlpha).
static simd_float4 premultipliedFromARGB(int argb) {
    float a = ((argb >> 24) & 0xff) / 255.0f;
    if (((argb >> 24) & 0xff) == 0) {
        a = 1.0f; // alpha=0 in legacy paint state means "opaque" (see GL gradient impl)
    }
    float r = ((argb >> 16) & 0xff) / 255.0f;
    float g = ((argb >> 8)  & 0xff) / 255.0f;
    float b = ( argb        & 0xff) / 255.0f;
    return (simd_float4){ r * a, g * a, b * a, a };
}

// Quad-with-three-uniforms helper. The gradient and alpha-mask-radial
// pipelines all need (startColor, endColor, params) as fragment buffers
// 0/1/2 plus a 0..1 texcoord at vertex buffer 2. drawQuad above only
// supports a single fragment uniform so we have a separate helper
// instead of overloading it.
static void drawGradientQuad(CN1MetalPipeline pipeline,
                             const float vertices[8],
                             const float texcoords[8],
                             simd_float4 startColor,
                             simd_float4 endColor,
                             simd_float4 params) {
    if (activeEncoder == nil || pipelineCache == nil) return;
    id<MTLRenderPipelineState> state = [pipelineCache pipelineFor:pipeline];
    if (state == nil) return;
    bindPipelineStateIfChanged(state);
    [activeEncoder setVertexBytes:vertices  length:sizeof(float) * 8 atIndex:0];
    uploadMatricesIfChanged(1);
    [activeEncoder setVertexBytes:texcoords length:sizeof(float) * 8 atIndex:2];
    [activeEncoder setFragmentBytes:&startColor length:sizeof(startColor) atIndex:0];
    [activeEncoder setFragmentBytes:&endColor   length:sizeof(endColor)   atIndex:1];
    [activeEncoder setFragmentBytes:&params     length:sizeof(params)     atIndex:2];
    [activeEncoder drawPrimitives:MTLPrimitiveTypeTriangleStrip vertexStart:0 vertexCount:4];
}

void CN1MetalDrawGradient(int type, int startColor, int endColor,
                          int x, int y, int width, int height,
                          float relativeX, float relativeY, float relativeSize) {
    if (width <= 0 || height <= 0) return;

    // Per the plan's Phase 1: gradients render through pure-GPU MSL
    // fragment shaders -- no CGContextDrawLinearGradient / CGContextDrawRadialGradient,
    // no offscreen bitmap upload, no LRU cache. The shader interpolates
    // start->end across the quad in 0..1 texcoord space.
    simd_float4 sc = premultipliedFromARGB(startColor);
    simd_float4 ec = premultipliedFromARGB(endColor);

    float vertices[8] = {
        (float)x,           (float)y,
        (float)(x + width), (float)y,
        (float)x,           (float)(y + height),
        (float)(x + width), (float)(y + height)
    };
    static const float texcoords[8] = {
        0.0f, 0.0f,
        1.0f, 0.0f,
        0.0f, 1.0f,
        1.0f, 1.0f
    };

    // Constants must match DrawGradient.h.
    enum { GRAD_TYPE_RADIAL = 1, GRAD_TYPE_HORIZONTAL = 2, GRAD_TYPE_VERTICAL = 3 };

    switch (type) {
        case GRAD_TYPE_HORIZONTAL: {
            // axis.x == 1 picks texcoord.x as the gradient parameter t.
            simd_float4 axis = (simd_float4){ 1.0f, 0.0f, 0.0f, 0.0f };
            drawGradientQuad(CN1MetalPipelineLinearGradient, vertices, texcoords, sc, ec, axis);
            break;
        }
        case GRAD_TYPE_VERTICAL: {
            // axis.x == 0 picks texcoord.y.
            simd_float4 axis = (simd_float4){ 0.0f, 0.0f, 0.0f, 0.0f };
            drawGradientQuad(CN1MetalPipelineLinearGradient, vertices, texcoords, sc, ec, axis);
            break;
        }
        case GRAD_TYPE_RADIAL: {
            // Mirror the GL/CG semantics: centre at (relativeX, relativeY)
            // in 0..1 fractions of (width, height); radius_px = relativeSize
            // * MIN(width, height); convert that radius into 0..1 texcoord
            // space along each axis (different along each axis whenever
            // width != height -- the resulting elliptical iso-curves match
            // CGContextDrawRadialGradient's circular iso-curves at the
            // smaller-dim boundary).
            float minDim = (float)((width < height) ? width : height);
            float radiusPx = relativeSize * minDim;
            float rxTex = radiusPx / (float)width;
            float ryTex = radiusPx / (float)height;
            simd_float4 params = (simd_float4){ relativeX, relativeY, rxTex, ryTex };
            drawGradientQuad(CN1MetalPipelineRadialGradient, vertices, texcoords, sc, ec, params);
            break;
        }
    }
}

// --------------- Multi-stop gradient (CSS Gradient API) ---------------
//
// Single pipeline handles linear / radial / conic. Header + geometry +
// up-to-8 stops are packed into 4 fragment constant buffers (see
// cn1_fs_multistop_gradient in CN1MetalShaders.metal for the layout).
// Inputs that exceed CN1_METAL_GRAD_MAX_STOPS are downsampled by the
// caller -- we don't silently truncate here because the gradient looks
// visibly wrong with a hard truncation.

void CN1MetalFillGradient(int kind,
                          int stopCount,
                          const float *positions,
                          const float *premultipliedRgba,
                          int cycleMethod,
                          float angleDegreesOrFromAngle,
                          float cx, float cy, float rx, float ry,
                          int shape,
                          int destX, int destY, int destW, int destH) {
    if (activeEncoder == nil || pipelineCache == nil) return;
    if (destW <= 0 || destH <= 0) return;
    if (stopCount < 2 || positions == NULL || premultipliedRgba == NULL) return;
    if (stopCount > CN1_METAL_GRAD_MAX_STOPS) {
        stopCount = CN1_METAL_GRAD_MAX_STOPS;
    }
    id<MTLRenderPipelineState> state = [pipelineCache pipelineFor:CN1MetalPipelineMultiStopGradient];
    if (state == nil) return;
    bindPipelineStateIfChanged(state);

    float vertices[8] = {
        (float)destX,             (float)destY,
        (float)(destX + destW),   (float)destY,
        (float)destX,             (float)(destY + destH),
        (float)(destX + destW),   (float)(destY + destH)
    };
    static const float texcoords[8] = {
        0.0f, 0.0f,
        1.0f, 0.0f,
        0.0f, 1.0f,
        1.0f, 1.0f
    };

    simd_float4 header = (simd_float4){
        (float)kind,
        (float)cycleMethod,
        (float)stopCount,
        (float)shape
    };

    simd_float4 geom;
    if (kind == 0) {
        // CSS 0deg points up; the shader uses (sin, -cos) so that
        // dot(p, axis) is positive going from top to bottom for 180deg
        // and from left to right for 90deg.
        float rad = angleDegreesOrFromAngle * (float)(M_PI / 180.0);
        geom = (simd_float4){ sinf(rad), -cosf(rad), 0.0f, 0.0f };
    } else if (kind == 1) {
        geom = (simd_float4){ cx, cy, rx, ry };
    } else {
        float rad = angleDegreesOrFromAngle * (float)(M_PI / 180.0);
        geom = (simd_float4){ cx, cy, rad, 0.0f };
    }

    // Pack positions into ceil(N/4) float4s. Pad unused slots with the
    // last position so the shader's tail walk falls through cleanly even
    // if stopCount happens to coincide with a multiple of 4.
    simd_float4 packedPositions[2];
    float lastPos = positions[stopCount - 1];
    for (int i = 0; i < 8; i++) {
        float v = (i < stopCount) ? positions[i] : lastPos;
        int p = i >> 2;
        int s = i & 3;
        if (s == 0) packedPositions[p].x = v;
        else if (s == 1) packedPositions[p].y = v;
        else if (s == 2) packedPositions[p].z = v;
        else             packedPositions[p].w = v;
    }

    simd_float4 packedColors[CN1_METAL_GRAD_MAX_STOPS];
    for (int i = 0; i < CN1_METAL_GRAD_MAX_STOPS; i++) {
        int srcIdx = (i < stopCount) ? i : stopCount - 1;
        packedColors[i] = (simd_float4){
            premultipliedRgba[srcIdx * 4 + 0],
            premultipliedRgba[srcIdx * 4 + 1],
            premultipliedRgba[srcIdx * 4 + 2],
            premultipliedRgba[srcIdx * 4 + 3]
        };
    }

    [activeEncoder setVertexBytes:vertices length:sizeof(float) * 8 atIndex:0];
    uploadMatricesIfChanged(1);
    [activeEncoder setVertexBytes:texcoords length:sizeof(float) * 8 atIndex:2];
    [activeEncoder setFragmentBytes:&header length:sizeof(header) atIndex:0];
    [activeEncoder setFragmentBytes:&geom length:sizeof(geom) atIndex:1];
    [activeEncoder setFragmentBytes:packedPositions length:sizeof(packedPositions) atIndex:2];
    [activeEncoder setFragmentBytes:packedColors length:sizeof(packedColors) atIndex:3];
    [activeEncoder drawPrimitives:MTLPrimitiveTypeTriangleStrip vertexStart:0 vertexCount:4];
}

// Gaussian blur is intentionally not implemented at the Metal layer.
// IOSNative.gausianBlurImage routes everything through CIGaussianBlur,
// which is itself Metal-backed under the hood (Apple uses
// MPSImageGaussianBlur internally) and matches the GL reference's
// visual output - including the soft halo produced by CIGaussianBlur's
// output-extent expansion that neither a hand-rolled separable
// fragment-shader convolution nor a direct MPSImageGaussianBlur call
// reproduces without significant additional bookkeeping (sigma
// scaling, padded dst).

// --------------- Alpha mask rendering (path-based shapes) ---------------

id<MTLTexture> CN1MetalCreateAlphaMaskTexture(const uint8_t *bytes, int width, int height) {
    if (bytes == NULL || width <= 0 || height <= 0) {
        return nil;
    }
    id<MTLDevice> device = CN1MetalDevice();
    if (device == nil) {
        return nil;
    }
    MTLTextureDescriptor *desc = [MTLTextureDescriptor
        texture2DDescriptorWithPixelFormat:MTLPixelFormatR8Unorm
        width:width height:height mipmapped:NO];
    desc.usage = MTLTextureUsageShaderRead;
    id<MTLTexture> tex = [device newTextureWithDescriptor:desc];
    CN1_TEX_NOTE("alphaMaskGlyph", tex);
    if (tex == nil) {
        return nil;
    }
    [tex replaceRegion:MTLRegionMake2D(0, 0, width, height)
           mipmapLevel:0
             withBytes:bytes
           bytesPerRow:width];
    return tex;
}

void CN1MetalDrawAlphaMask(id<MTLTexture> texture, int color, int alpha,
                           int x, int y, int width, int height) {
    if (texture == nil) {
        return;
    }
    // The AlphaMask fragment shader (cn1_fs_alpha_mask) does:
    //   float a = sample(tex).r;
    //   return float4(color.rgb * a, color.a * a);
    // For premultiplied-alpha blending we need (R*a, G*a, B*a, a) where a is
    // (alpha/255) and (R,G,B) are color components. The shader multiplies by
    // tex.r once; we pass color premultiplied by alpha so the final out is
    // (R*alpha*a, G*alpha*a, B*alpha*a, alpha*a) which matches GL's
    // DrawTextureAlphaMask basic shader.
    simd_float4 colorV = premultipliedColor(color, alpha);
    float vertices[8] = {
        (float)x,           (float)y,
        (float)(x + width), (float)y,
        (float)x,           (float)(y + height),
        (float)(x + width), (float)(y + height)
    };
    static const float texcoords[8] = {
        0.0f, 0.0f,
        1.0f, 0.0f,
        0.0f, 1.0f,
        1.0f, 1.0f
    };
    drawQuad(CN1MetalPipelineAlphaMask, vertices, texcoords, colorV, texture);
}

// Draw an alpha-mask quad with a radial gradient as colour source. Mirrors
// the GL radial-gradient program in DrawTextureAlphaMask.m:340-395 — the
// gradient is parameterised in texcoord-space (0..1) so the shader can
// compute it without knowing screen coordinates. Caller passes the
// gradient's screen-space bbox (gx, gy, gw, gh) and we convert to
// texcoord-space relative to the alpha-mask quad (x, y, width, height).
void CN1MetalDrawAlphaMaskRadial(id<MTLTexture> texture,
                                 int x, int y, int width, int height,
                                 int startColor, int endColor,
                                 float gx, float gy, float gw, float gh) {
    if (texture == nil || width <= 0 || height <= 0) return;
    if (activeEncoder == nil || pipelineCache == nil) return;
    id<MTLRenderPipelineState> state = [pipelineCache pipelineFor:CN1MetalPipelineAlphaMaskRadial];
    if (state == nil) return;
    bindPipelineStateIfChanged(state);

    float vertices[8] = {
        (float)x,           (float)y,
        (float)(x + width), (float)y,
        (float)x,           (float)(y + height),
        (float)(x + width), (float)(y + height)
    };
    static const float texcoords[8] = {
        0.0f, 0.0f,
        1.0f, 0.0f,
        0.0f, 1.0f,
        1.0f, 1.0f
    };
    [activeEncoder setVertexBytes:vertices length:sizeof(float) * 8 atIndex:0];
    uploadMatricesIfChanged(1);
    [activeEncoder setVertexBytes:texcoords length:sizeof(float) * 8 atIndex:2];

    // Premultiplied colours so blending produces the right output.
    simd_float4 startV = premultipliedColor(startColor, 0xff);
    simd_float4 endV   = premultipliedColor(endColor,   0xff);
    // Centre and radii in texcoord space.
    float cx = (gx + gw / 2.0f - (float)x) / (float)width;
    float cy = (gy + gh / 2.0f - (float)y) / (float)height;
    float rx = (gw / 2.0f) / (float)width;
    float ry = (gh / 2.0f) / (float)height;
    simd_float4 params = (simd_float4){ cx, cy, rx, ry };
    [activeEncoder setFragmentBytes:&startV length:sizeof(startV) atIndex:0];
    [activeEncoder setFragmentBytes:&endV   length:sizeof(endV)   atIndex:1];
    [activeEncoder setFragmentBytes:&params length:sizeof(params) atIndex:2];
    [activeEncoder setFragmentTexture:texture atIndex:0];
    [activeEncoder drawPrimitives:MTLPrimitiveTypeTriangleStrip vertexStart:0 vertexCount:4];
}

// --------------- Texture helpers ---------------

id<MTLTexture> CN1MetalTextureFromUIImage(CN1Image *image) {
    if (image == nil) return nil;
    id<MTLDevice> device = CN1MetalDevice();
    if (device == nil) return nil;
    // Pixel dimensions, which the two platforms answer differently. UIImage
    // reports point size and carries a separate scale; NSImage has no scale at
    // all, because it is a container of representations rather than one bitmap,
    // and the honest pixel size is the one its CGImage actually has. Multiplying
    // an NSImage's size by a scale it does not have would silently produce a
    // half-resolution texture on every Retina Mac.
    int w, h;
#if TARGET_OS_OSX
    CGImageRef probe = CN1AppKitCGImageFromNSImage(image);
    if (probe == NULL) return nil;
    w = (int)CGImageGetWidth(probe);
    h = (int)CGImageGetHeight(probe);
#else
    w = (int)image.size.width * image.scale;
    h = (int)image.size.height * image.scale;
#endif
    if (w <= 0 || h <= 0) return nil;

    // Rasterize CN1Image into a CGBitmapContext, then upload as MTLTexture.
    // No CTM flip: with default CG (Y-up) coords, CGContextDrawImage lays the
    // source's row 0 at the BOTTOM of memory and the source's last row at
    // memory_row_0 — i.e. the texture is stored upside-down in memory order.
    // That mirrors GLUIImage.getTexture's POW2 layout (modulo padding) and is
    // the orientation cn1's iOS theme assets are designed for: GL's V=1-at-top
    // sampling renders them right-side-up; Metal's V=0-at-top sampling on this
    // same memory layout reproduces GL's pixels exactly. Flipping the CTM
    // here (the original implementation) made source row 0 land at
    // memory_row_0 and produced a 1-pixel decoration leak at the title-bar
    // top edge (rows 246-247) because cn1 9-patch slices put their drop-shadow
    // row at source row 0 — which GL has always rendered at dest BOTTOM.
    // ONE COPY THROUGH A SCRATCH BUFFER, DELIBERATELY.
    //
    // The obvious optimisation here is to make the texture a view onto an
    // MTLBuffer and point CoreGraphics at that buffer's contents, so the picture
    // is rasterised once, into the memory the GPU samples, with no scratch and no
    // replaceRegion copy. That was tried and REVERTED: a pixel-level check of the
    // resulting texture against CoreGraphics -- read the texture's bytes and the
    // same picture's CoreGraphics rasterisation and compare pixel by pixel --
    // found regions of the texture reading back as ZERO
    // -- unwritten -- on roughly one read in ten, 1554 and 45856 pixels of a
    // 560x384 image on two runs. Adding CGContextFlush before the texture is
    // created did not fix it; it only made the clean runs more common, which is
    // worse than not helping.
    //
    // Whatever the cause -- CoreGraphics deferring into a linear destination, or
    // this function racing another thread through getMTLTexture -- the failure is
    // intermittent and silent, and it corrupts what is DRAWN, not just what is
    // read back. replaceRegion copies the bytes out through CoreGraphics' own
    // accounting and has never shown a hole. If you revisit this, the check above
    // is how you find out, and one clean run proves nothing: three consecutive
    // clean runs preceded the two that failed.
    CGColorSpaceRef cs = CGColorSpaceCreateDeviceRGB();
    void *rawData = calloc((size_t)h * (size_t)w * 4, sizeof(uint8_t));
    CGContextRef ctx = CGBitmapContextCreate(rawData, w, h, 8, (size_t)w * 4, cs,
        kCGImageAlphaPremultipliedLast | kCGBitmapByteOrder32Big);
    CGColorSpaceRelease(cs);
    // NSImage has no CGImage property, for the same reason it has no scale: it
    // holds representations and has to be asked which one, for what rect.
#if TARGET_OS_OSX
    CGContextDrawImage(ctx, CGRectMake(0, 0, w, h), CN1AppKitCGImageFromNSImage(image));
#else
    CGContextDrawImage(ctx, CGRectMake(0, 0, w, h), image.CGImage);
#endif
    CGContextRelease(ctx);

    MTLTextureDescriptor *desc = [MTLTextureDescriptor
        texture2DDescriptorWithPixelFormat:MTLPixelFormatRGBA8Unorm
        width:w height:h mipmapped:NO];
    desc.usage = MTLTextureUsageShaderRead;
    id<MTLTexture> texture = [device newTextureWithDescriptor:desc];
    CN1_TEX_NOTE("textureFromUIImage", texture);
    [texture replaceRegion:MTLRegionMake2D(0, 0, w, h)
               mipmapLevel:0
                 withBytes:rawData
               bytesPerRow:w * 4];
    free(rawData);
    return texture;
}

// --------------- Phase 3 v2: mutable-image rendering ---------------

// Saved screen state during a mutable-image drain. drawFrame opens the
// screen encoder via setFramebuffer (publishing it into activeEncoder).
// When draining a mutable target we side-trip: save these globals, swap
// to the mutable encoder, encode the mutable's ops, then restore.
// Single-threaded: drawFrame is the only drainer; nested mutable side-trips
// are not supported (and not needed -- ops are flat in a single queue).
static __unsafe_unretained id<MTLRenderCommandEncoder> savedScreenEncoder = nil;
static simd_float4x4 savedScreenProjection;
static int savedScreenFw = 0;
static int savedScreenFh = 0;
static uint32_t savedScreenStencilReference = 0;

// Build a Y-down ortho projection for an offscreen (w x h) framebuffer.
// Mirrors METALView's CN1MetalOrtho -- if that one ever changes, update
// this in lockstep.
static simd_float4x4 mutableProjection(int w, int h) {
    float invW = 1.0f / (float)w;
    float invH = 1.0f / (float)h;
    return (simd_float4x4){{
        { 2.0f * invW,           0.0f,                  0.0f,    0.0f },
        { 0.0f,                  -2.0f * invH,          0.0f,    0.0f },
        { 0.0f,                  0.0f,                  0.5f,    0.0f },
        { -1.0f,                 1.0f,                  0.5f,    1.0f }
    }};
}

void CN1MetalEnsureMutableTexture(GLUIImage *image, int width, int height) {
    if (image == nil || width <= 0 || height <= 0) return;
    id<MTLTexture> existing = [image mtlMutableTexture];
    if (existing != nil &&
        [image mtlMutableWidth] == width &&
        [image mtlMutableHeight] == height) {
        return;
    }
    id<MTLDevice> device = CN1MetalDevice();
    if (device == nil) return;
    MTLTextureDescriptor *desc = [MTLTextureDescriptor
        texture2DDescriptorWithPixelFormat:MTLPixelFormatBGRA8Unorm
        width:(NSUInteger)width height:(NSUInteger)height mipmapped:NO];
    desc.usage = MTLTextureUsageRenderTarget | MTLTextureUsageShaderRead;
    desc.storageMode = MTLStorageModePrivate;
    id<MTLTexture> tex = [device newTextureWithDescriptor:desc];
    CN1_TEX_NOTE("mutableImage", tex);
    if (tex == nil) return;
    // Clear new texture to the fill colour stashed by createNativeMutableImage.
    // Default Image.createImage(w, h) → 0xffffffff opaque white; createImage(w, h, argb)
    // honours the user's fill. Sentinel 0 (uninitialised ivar) keeps the prior
    // transparent-black behaviour for non-mutable getMTLTexture paths.
    int argb = [image mtlMutableInitialARGB];
    double a = ((argb >> 24) & 0xff) / 255.0;
    double r = ((argb >> 16) & 0xff) / 255.0;
    double g = ((argb >> 8)  & 0xff) / 255.0;
    double b = ( argb        & 0xff) / 255.0;
    // Store premultiplied so subsequent ops (which run through the
    // pipeline cache's premultiplied blend: src=One, dst=OneMinusSrcAlpha)
    // composite correctly when this texture is later sampled. Without this,
    // a half-transparent green fill (Image.createImage(w,h, 0x2000ff00))
    // sampled at full green=1.0 + alpha=0.125 gets blended as green*1.0 +
    // dst*(1-0.125) instead of green*0.125 + dst*(1-0.125), producing a
    // saturated cyan when composed over a blue background instead of the
    // intended faintly-green tint. (Compare graphics-draw-image-rect's
    // blue arcs visible through the green mutableWithAlpha box: GL renders
    // them blue with a faint green wash; pre-fix Metal rendered them
    // turquoise.)
    // Single command buffer combining clear + (optional) CN1Image seed.
    // The seed render pass loadAction=Load reads the cleared bg from the
    // earlier subpass within the same cb -- using two separate cb's
    // would race because cb commit is async on the queue and the seed
    // pass's Load could capture pre-clear state. Render-pass-based seed
    // (vs blit) is required because CN1MetalTextureFromUIImage allocates
    // RGBA8Unorm textures while the mutable target is BGRA8Unorm; a
    // blit would copy raw bytes and swap R/B, the textured pipeline's
    // sampler does the format conversion automatically.
    id<MTLCommandQueue> queue = CN1MetalCommandQueue();
    CN1Image *existingUI = [image getImage];
    if (queue != nil) {
        id<MTLCommandBuffer> setupCb = [queue commandBuffer];

        // Pass 1: clear to bg colour.
        MTLRenderPassDescriptor *clearPass = [MTLRenderPassDescriptor renderPassDescriptor];
        clearPass.colorAttachments[0].texture = tex;
        clearPass.colorAttachments[0].loadAction = MTLLoadActionClear;
        clearPass.colorAttachments[0].storeAction = MTLStoreActionStore;
        clearPass.colorAttachments[0].clearColor = MTLClearColorMake(r * a, g * a, b * a, a);
        [[setupCb renderCommandEncoderWithDescriptor:clearPass] endEncoding];

        // Pass 2: if the GLUIImage has an existing CN1Image (e.g. it was
        // returned by gausianBlurImage / FontImage / etc.), seed the
        // freshly-cleared mutable texture with those pixels so subsequent
        // draws layer on top. Without this seed gausianBlurImage's blurred
        // shadow halo (Switch's createRoundThumbImage path) is lost the
        // moment the next draw triggers EnsureMutableTexture, and the
        // composited Switch ends up with no outline halo around the thumb.
        // GL's startDrawingOnImageImpl gets this implicitly by drawing the
        // existing CN1Image into the CG context.
        ensurePipelineCache();
        id<MTLRenderPipelineState> seedState = (existingUI != nil && pipelineCache != nil)
            ? [pipelineCache pipelineFor:CN1MetalPipelineTexturedRGBA]
            : nil;
        if (seedState != nil) {
            id<MTLTexture> srcTex = CN1MetalTextureFromUIImage(existingUI);
            if (srcTex != nil) {
                MTLRenderPassDescriptor *seedPass = [MTLRenderPassDescriptor renderPassDescriptor];
                seedPass.colorAttachments[0].texture = tex;
                seedPass.colorAttachments[0].loadAction = MTLLoadActionLoad;
                seedPass.colorAttachments[0].storeAction = MTLStoreActionStore;
                // Pipelines in CN1MetalPipelineCache declare
                // stencilAttachmentPixelFormat=Stencil8 (polygon-clip #3921),
                // so every pass that binds one must attach a Stencil8 texture
                // or Metal aborts in setRenderPipelineState: with a pixel-
                // format mismatch (issue #5103). The seed draw never engages
                // the stencil test, so a throwaway clear-on-load attachment
                // is sufficient.
                id<MTLTexture> seedStencilTex = nil;
                MTLTextureDescriptor *seedStencilDesc = [MTLTextureDescriptor
                    texture2DDescriptorWithPixelFormat:MTLPixelFormatStencil8
                    width:(NSUInteger)width height:(NSUInteger)height mipmapped:NO];
                seedStencilDesc.usage = MTLTextureUsageRenderTarget;
                seedStencilDesc.storageMode = MTLStorageModePrivate;
                seedStencilTex = [device newTextureWithDescriptor:seedStencilDesc];
                CN1_TEX_NOTE("mutableSeedStencil", seedStencilTex);
                if (seedStencilTex != nil) {
                    seedPass.stencilAttachment.texture = seedStencilTex;
                    seedPass.stencilAttachment.loadAction = MTLLoadActionClear;
                    seedPass.stencilAttachment.storeAction = MTLStoreActionDontCare;
                    seedPass.stencilAttachment.clearStencil = 0;
                }
                id<MTLRenderCommandEncoder> seedEnc = [setupCb renderCommandEncoderWithDescriptor:seedPass];
#ifndef CN1_USE_ARC
                // renderCommandEncoderWithDescriptor: retains attachments for
                // the duration of the encoded pass; drop our +1 now.
                [seedStencilTex release];
#endif
                [seedEnc setViewport:(MTLViewport){0.0, 0.0, (double)width, (double)height, 0.0, 1.0}];
                [seedEnc setRenderPipelineState:seedState];

                CN1MetalMatrices seedMatrices;
                seedMatrices.projection = mutableProjection(width, height);
                seedMatrices.modelView = identityMatrix();
                seedMatrices.transform = identityMatrix();

                float seedVerts[8] = {
                    0.0f,         0.0f,
                    (float)width, 0.0f,
                    0.0f,         (float)height,
                    (float)width, (float)height
                };
                // V flipped: source memory_row_0 = visual BOTTOM (no CTM
                // flip in CN1MetalTextureFromUIImage), so we want V=1 at
                // dest top (sample source's last memory row = visual top
                // there) and V=0 at dest bottom.
                float seedTexcoords[8] = {
                    0.0f, 1.0f,
                    1.0f, 1.0f,
                    0.0f, 0.0f,
                    1.0f, 0.0f
                };
                simd_float4 seedTint = (simd_float4){ 1.0f, 1.0f, 1.0f, 1.0f };
                [seedEnc setVertexBytes:seedVerts length:sizeof(seedVerts) atIndex:0];
                [seedEnc setVertexBytes:&seedMatrices length:sizeof(seedMatrices) atIndex:1];
                [seedEnc setVertexBytes:seedTexcoords length:sizeof(seedTexcoords) atIndex:2];
                [seedEnc setFragmentBytes:&seedTint length:sizeof(seedTint) atIndex:0];
                [seedEnc setFragmentTexture:srcTex atIndex:0];
                [seedEnc drawPrimitives:MTLPrimitiveTypeTriangleStrip vertexStart:0 vertexCount:4];
                [seedEnc endEncoding];
#ifndef CN1_USE_ARC
                // CN1MetalTextureFromUIImage returns a +1 retain. Metal
                // keeps the texture alive internally for the duration of
                // the encoded work, so dropping the retain now is safe.
                [srcTex release];
#endif
            }
        }

        [setupCb commit];
    }
    [image setMtlMutableTexture:tex width:width height:height];
    // setMtlMutableTexture retains; balance the +1 from
    // newTextureWithDescriptor: so the GLUIImage owns the only retain.
    // Without this the texture leaks even with the dealloc release.
#ifndef CN1_USE_ARC
    [tex release];
#endif
}

BOOL CN1MetalBeginMutableImageDraw(GLUIImage *image) {
    if (image == nil) return NO;
    id<MTLTexture> tex = [image mtlMutableTexture];
    if (tex == nil) return NO;
    int w = [image mtlMutableWidth];
    int h = [image mtlMutableHeight];
    id<MTLCommandQueue> queue = CN1MetalCommandQueue();
    if (queue == nil) return NO;
    id<MTLCommandBuffer> cb = [queue commandBuffer];
    if (cb == nil) return NO;
    MTLRenderPassDescriptor *desc = [MTLRenderPassDescriptor renderPassDescriptor];
    desc.colorAttachments[0].texture = tex;
    // Load existing pixels so successive frames accumulate -- the GL/CG path
    // semantically holds an "image buffer" that persists between draws into
    // the same Image.getGraphics().
    desc.colorAttachments[0].loadAction = MTLLoadActionLoad;
    desc.colorAttachments[0].storeAction = MTLStoreActionStore;
    // Attach a Stencil8 for polygon-shape clipping (#3921). Private
    // storage (Memoryless isn't supported on the iOS Simulator on older
    // Intel-Mac CI runners; see the note in METALView.m). Stencil values
    // are scoped to this Begin/End cycle -- the next mutable draw on the
    // same image will allocate a fresh stencil texture and clear it.
    id<MTLDevice> device = CN1MetalDevice();
    id<MTLTexture> stencilTex = nil;
    if (device != nil) {
        // The stencil only lives for one pass (cleared on load, never stored),
        // so passes of the same size share one texture: Metal orders passes on
        // this queue, and allocating (and zeroing) a fresh image-sized texture
        // per pass dominated frames that draw into an image every frame.
        static id<MTLTexture> cachedStencil = nil;
        if (cachedStencil != nil && (int)cachedStencil.width == w && (int)cachedStencil.height == h) {
            stencilTex = cachedStencil;
#ifndef CN1_USE_ARC
            [stencilTex retain];
#endif
        } else {
            MTLTextureDescriptor *stencilDesc = [MTLTextureDescriptor
                texture2DDescriptorWithPixelFormat:MTLPixelFormatStencil8
                width:(NSUInteger)w height:(NSUInteger)h mipmapped:NO];
            stencilDesc.usage = MTLTextureUsageRenderTarget;
            stencilDesc.storageMode = MTLStorageModePrivate;
            stencilTex = [device newTextureWithDescriptor:stencilDesc];
            CN1_TEX_NOTE("mutableDrawStencil", stencilTex);
            if (stencilTex != nil) {
#ifndef CN1_USE_ARC
                [stencilTex retain];
                [cachedStencil release];
#endif
                cachedStencil = stencilTex;
            }
        }
        if (stencilTex != nil) {
            desc.stencilAttachment.texture = stencilTex;
            desc.stencilAttachment.loadAction = MTLLoadActionClear;
            desc.stencilAttachment.storeAction = MTLStoreActionDontCare;
            desc.stencilAttachment.clearStencil = 0;
        }
    }
    id<MTLRenderCommandEncoder> enc = [cb renderCommandEncoderWithDescriptor:desc];
#ifndef CN1_USE_ARC
    // Render pass descriptor retains the stencil attachment for the
    // pass duration; drop our local +1 once the encoder is built.
    [stencilTex release];
#endif
    if (enc == nil) return NO;
    [enc setViewport:(MTLViewport){0.0, 0.0, (double)w, (double)h, 0.0, 1.0}];

    // Save current screen state (drawFrame opened the screen encoder via
    // setFramebuffer before starting drain) and swap in the mutable's.
    // Include the polygon-clip stencil reference so the screen's stencil
    // values don't collide with the mutable's (each has its own stencil
    // texture, so the counters are independent; but the screen counter
    // must come back unchanged so the next screen polygon clip lands at
    // ref+1 rather than 1, which would alias against any pixels the
    // screen wrote at ref=1 earlier in this frame).
    savedScreenEncoder = activeEncoder;
    savedScreenProjection = currentProjection;
    savedScreenFw = currentFramebufferWidth;
    savedScreenFh = currentFramebufferHeight;
    savedScreenStencilReference = currentStencilReference;
    savedScreenStateValid = YES;

    activeEncoder = enc;
    invalidateEncoderStateCache();
    currentProjection = mutableProjection(w, h);
    currentFramebufferWidth = w;
    currentFramebufferHeight = h;

    // Stash the cb on the image so End can commit + readback can wait.
    [image setMtlMutableCommandBuffer:cb];
    return YES;
}

void CN1MetalEndMutableImageDraw(GLUIImage *image) {
    if (image == nil) return;
    if (activeEncoder != nil) {
        [activeEncoder endEncoding];
    }
    id<MTLCommandBuffer> cb = [image mtlMutableCommandBuffer];
    if (cb != nil) {
        [cb commit];
        // Keep the cb on the image so readback paths can waitUntilCompleted.
        // It will be released when a subsequent Begin overwrites it (the
        // Metal driver releases the buffer once GPU work is done).
    }

    // Restore screen state so subsequent screen-target ops on the drain
    // queue continue to use the screen encoder.
    if (savedScreenStateValid) {
        activeEncoder = savedScreenEncoder;
        invalidateEncoderStateCache();
        currentProjection = savedScreenProjection;
        currentFramebufferWidth = savedScreenFw;
        currentFramebufferHeight = savedScreenFh;
        // Restore the screen-side stencil reference counter so any
        // pre-detour polygon clip's writes are still distinguishable
        // from a fresh post-detour clip (see Begin's note).
        currentStencilReference = savedScreenStencilReference;
        savedScreenEncoder = nil;
        savedScreenStateValid = NO;
    }
}

// Wait for a Metal command buffer to finish WITHOUT the risk of blocking the
// calling thread forever. Plain [cb waitUntilCompleted] deadlocks on a buffer
// that was created but never committed (the readback runs between a mutable
// image's Begin and End), and it blocks indefinitely on a genuinely stuck GPU
// command buffer. Both modes intermittently hung the iOS Metal screenshot
// suite inside the readback path (e.g. ChartRotatedScreenshotTest): the app
// stalls with no crash and no Metal validation error, the runner eventually
// SIGTERMs it, and every test after the stall is silently dropped.
//
// Returns YES only when the buffer reached Completed. On NO the caller reads
// back whatever is currently in the texture, so the affected screenshot fails
// visibly against its golden instead of taking down the whole suite.
static BOOL cn1MetalWaitCommandBufferBounded(id<MTLCommandBuffer> cb, double timeoutSeconds) {
    if (cb == nil) return YES;
    MTLCommandBufferStatus st = cb.status;
    if (st == MTLCommandBufferStatusCompleted) return YES;
    if (st == MTLCommandBufferStatusError) return NO;
    if (st == MTLCommandBufferStatusNotEnqueued || st == MTLCommandBufferStatusEnqueued) {
        // Never committed -> it will never be submitted to the GPU, so
        // waitUntilCompleted would block forever. Do not wait.
        NSLog(@"CN1Metal: readback on an uncommitted command buffer (status=%ld); skipping wait to avoid deadlock", (long)st);
        return NO;
    }
    // Committed/Scheduled: it should complete. Poll the status with a deadline
    // as a backstop against a stuck buffer rather than calling the unbounded
    // waitUntilCompleted.
    NSDate *deadline = [NSDate dateWithTimeIntervalSinceNow:timeoutSeconds];
    for (;;) {
        st = cb.status;
        if (st == MTLCommandBufferStatusCompleted) return YES;
        if (st == MTLCommandBufferStatusError) return NO;
        if ([deadline timeIntervalSinceNow] <= 0) {
            NSLog(@"CN1Metal: command buffer wait timed out after %.1fs (status=%ld); proceeding to avoid suite hang", timeoutSeconds, (long)st);
            return NO;
        }
        // _IF_ATTACHED: this runs inside main-queue blocks (readbacks under
        // dispatch_sync while the Java caller is already parked) as well as on
        // Java threads. A plain yield would register the main thread with the
        // VM, or yield a second time on a parked thread.
        CN1_YIELD_THREAD_IF_ATTACHED(cn1WaitTs);
        [NSThread sleepForTimeInterval:0.004];
        CN1_RESUME_THREAD_IF_ATTACHED(cn1WaitTs);
    }
}

void CN1MetalFlushMutableImageSync(GLUIImage *image) {
    if (image == nil) return;
    id<MTLCommandBuffer> cb = [image mtlMutableCommandBuffer];
    if (cb == nil) return;
    // Bounded wait: never block the screenshot/readback path forever on an
    // uncommitted or stuck command buffer (see cn1MetalWaitCommandBufferBounded).
    cn1MetalWaitCommandBufferBounded(cb, 8.0);
    // Don't nil the cb -- multiple readbacks of the same already-completed
    // buffer should be no-op-fast.
}

BOOL CN1MetalReadMutableImagePixels(GLUIImage *image, int *outARGB,
                                     int x, int y, int w, int h,
                                     int imgWidth, int imgHeight) {
    if (image == nil || outARGB == NULL || w <= 0 || h <= 0) return NO;
    id<MTLTexture> tex = [image mtlMutableTexture];
    if (tex == nil) return NO;

    // Ensure GPU work for this image is finished before sampling.
    CN1MetalFlushMutableImageSync(image);

    int texW = (int)tex.width;
    int texH = (int)tex.height;

    id<MTLDevice> device = CN1MetalDevice();
    if (device == nil) return NO;
    id<MTLCommandQueue> queue = CN1MetalCommandQueue();
    if (queue == nil) return NO;

    // Work out the REGION first, and stage only that. This used to allocate a
    // scratch texture the size of the whole image, blit the whole image into it
    // and pull all of it back, so a 100x100 getRGB on a full-screen mutable
    // allocated 12MB of texture, moved 12MB across the blit and malloc'd 12MB
    // more, to deliver 40KB. When no scaling is in play the requested rect maps
    // one-to-one onto texture pixels; a scaled read still has to sample the
    // whole surface.
    float scaleX = (imgWidth  > 0) ? ((float)texW / (float)imgWidth)  : 1.0f;
    float scaleY = (imgHeight > 0) ? ((float)texH / (float)imgHeight) : 1.0f;
    BOOL unscaled = (scaleX == 1.0f && scaleY == 1.0f);
    int readX = 0, readY = 0, readW = texW, readH = texH;
    if (unscaled) {
        readX = x < 0 ? 0 : x;
        readY = y < 0 ? 0 : y;
        readW = w;
        readH = h;
        if (readX + readW > texW) readW = texW - readX;
        if (readY + readH > texH) readH = texH - readY;
        if (readW <= 0 || readH <= 0) {
            unscaled = NO;
            readX = 0; readY = 0; readW = texW; readH = texH;
        }
    }

    // Private storage textures can't be getBytes'd directly on iOS. Blit
    // the region into a shared-storage scratch texture, wait, then read.
    MTLTextureDescriptor *desc = [MTLTextureDescriptor
        texture2DDescriptorWithPixelFormat:MTLPixelFormatBGRA8Unorm
        width:(NSUInteger)readW height:(NSUInteger)readH mipmapped:NO];
    desc.usage = MTLTextureUsageShaderRead;
    desc.storageMode = MTLStorageModeShared;
    id<MTLTexture> shared = [device newTextureWithDescriptor:desc];
    CN1_TEX_NOTE("mutableFlushShared", shared);
    if (shared == nil) return NO;

    id<MTLCommandBuffer> blitCb = [queue commandBuffer];
    id<MTLBlitCommandEncoder> blit = [blitCb blitCommandEncoder];
    [blit copyFromTexture:tex sourceSlice:0 sourceLevel:0
              sourceOrigin:MTLOriginMake((NSUInteger)readX, (NSUInteger)readY, 0)
                sourceSize:MTLSizeMake((NSUInteger)readW, (NSUInteger)readH, 1)
                 toTexture:shared destinationSlice:0 destinationLevel:0
         destinationOrigin:MTLOriginMake(0, 0, 0)];
    [blit endEncoding];
    [blitCb commit];
    cn1MetalWaitCommandBufferBounded(blitCb, 8.0);

    NSUInteger rowBytes = (NSUInteger)(readW * 4);
    uint8_t *bytes = (uint8_t *)malloc(rowBytes * (NSUInteger)readH);
    if (bytes == NULL) {
#ifndef CN1_USE_ARC
        [shared release];
#endif
        return NO;
    }
    // From the ZERO origin: the blit above copied the (readX, readY) region of
    // the source INTO this scratch at (0, 0), and the scratch is only readW by
    // readH, so a region starting at (readX, readY) runs off the end of it.
    // Metal fails the read for any ordinary non-origin subregion. The loop
    // below already treats the scratch as zero-based (srcX = (x + col) - readX).
    [shared getBytes:bytes bytesPerRow:rowBytes
          fromRegion:MTLRegionMake2D(0, 0,
                                     (NSUInteger)readW, (NSUInteger)readH)
         mipmapLevel:0];

    for (int row = 0; row < h; row++) {
        for (int col = 0; col < w; col++) {
            int srcX, srcY;
            if (unscaled) {
                srcX = (x + col) - readX;
                srcY = (y + row) - readY;
            } else {
                // The scratch holds the whole surface in this branch, so the
                // scaled coordinates index it directly.
                srcX = (int)((x + col) * scaleX);
                srcY = (int)((y + row) * scaleY);
            }
            int dstIdx = row * w + col;
            if (srcX < 0 || srcX >= readW || srcY < 0 || srcY >= readH) {
                outARGB[dstIdx] = 0;
                continue;
            }
            int srcIdx = srcY * (int)rowBytes + srcX * 4;
            uint8_t b = bytes[srcIdx + 0];
            uint8_t g = bytes[srcIdx + 1];
            uint8_t r = bytes[srcIdx + 2];
            uint8_t a = bytes[srcIdx + 3];
            outARGB[dstIdx] = ((int)a << 24) | ((int)r << 16) | ((int)g << 8) | (int)b;
        }
    }
    free(bytes);
#ifndef CN1_USE_ARC
    // shared is +1 from newTextureWithDescriptor: release it now that the
    // CPU-visible bytes are copied out. Without this every Image.getRGB
    // round-trip leaks a full-resolution staging texture.
    [shared release];
#endif
    return YES;
}

// CGDataProviderCreateWithData expects a C function pointer for the
// release callback, not a block, so this lives at file scope.
static void cn1MetalReadbackFreeData(void * __unused info, const void *data, size_t __unused size) {
    free((void *)data);
}

CN1Image *CN1MetalReadMutableImageAsUIImage(GLUIImage *image) {
    if (image == nil) return nil;
    id<MTLTexture> tex = [image mtlMutableTexture];
    if (tex == nil) return nil;

    CN1MetalFlushMutableImageSync(image);

    int texW = (int)tex.width;
    int texH = (int)tex.height;
    if (texW <= 0 || texH <= 0) return nil;

    id<MTLDevice> device = CN1MetalDevice();
    id<MTLCommandQueue> queue = CN1MetalCommandQueue();
    if (device == nil || queue == nil) return nil;

    // Same blit-to-shared dance as CN1MetalReadMutableImagePixels: private
    // textures aren't getBytes'able directly. Build the CN1Image from the
    // shared scratch's bytes.
    MTLTextureDescriptor *desc = [MTLTextureDescriptor
        texture2DDescriptorWithPixelFormat:MTLPixelFormatBGRA8Unorm
        width:(NSUInteger)texW height:(NSUInteger)texH mipmapped:NO];
    desc.usage = MTLTextureUsageShaderRead;
    desc.storageMode = MTLStorageModeShared;
    id<MTLTexture> shared = [device newTextureWithDescriptor:desc];
    CN1_TEX_NOTE("mutableReadShared", shared);
    if (shared == nil) return nil;

    id<MTLCommandBuffer> blitCb = [queue commandBuffer];
    id<MTLBlitCommandEncoder> blit = [blitCb blitCommandEncoder];
    [blit copyFromTexture:tex sourceSlice:0 sourceLevel:0
              sourceOrigin:MTLOriginMake(0, 0, 0)
                sourceSize:MTLSizeMake((NSUInteger)texW, (NSUInteger)texH, 1)
                 toTexture:shared destinationSlice:0 destinationLevel:0
         destinationOrigin:MTLOriginMake(0, 0, 0)];
    [blit endEncoding];
    [blitCb commit];
    cn1MetalWaitCommandBufferBounded(blitCb, 8.0);

    NSUInteger rowBytes = (NSUInteger)(texW * 4);
    NSUInteger byteCount = rowBytes * (NSUInteger)texH;
    uint8_t *bytes = (uint8_t *)malloc(byteCount);
    if (bytes == NULL) {
#ifndef CN1_USE_ARC
        [shared release];
#endif
        return nil;
    }
    [shared getBytes:bytes bytesPerRow:rowBytes
          fromRegion:MTLRegionMake2D(0, 0, (NSUInteger)texW, (NSUInteger)texH)
         mipmapLevel:0];
#ifndef CN1_USE_ARC
    [shared release];
#endif

    // Wrap the BGRA buffer as a CGImage / CN1Image. The provider takes
    // ownership of the malloc'd bytes via the freeData callback below.
    CGColorSpaceRef cs = CGColorSpaceCreateDeviceRGB();
    CGDataProviderRef provider = CGDataProviderCreateWithData(NULL, bytes, byteCount,
        cn1MetalReadbackFreeData);
    CGImageRef cgImg = CGImageCreate((size_t)texW, (size_t)texH, 8, 32, rowBytes, cs,
        (CGBitmapInfo)(kCGBitmapByteOrder32Little | kCGImageAlphaPremultipliedFirst),
        provider, NULL, NO, kCGRenderingIntentDefault);
    CGDataProviderRelease(provider);
    CGColorSpaceRelease(cs);
    if (cgImg == NULL) return nil;
#if TARGET_OS_OSX
    CN1Image *out = CN1AppleImageWithCGImage(cgImg);
#else
    CN1Image *out = [CN1Image imageWithCGImage:cgImg];
#endif
    CGImageRelease(cgImg);
    return out;
}

// --------------- Mutable-image suspend/resume backup (issue #5153) ---------------
//
// Private-storage textures backing mutable images can have their contents
// discarded while the app is suspended, so a cached mutable image (e.g. the
// RoundBorder drop shadow under a FloatingActionButton) would sample garbage
// on resume and render as a violet fill. We keep a weak registry of every
// live mutable image and, on applicationWillResignActive, read each one back
// into its CN1Image backing and drop the volatile texture. The texture is
// transparently rebuilt from that backing the next time the image is painted
// or sampled (CN1MetalEnsureMutableTexture / GLUIImage.getMTLTexture both
// re-seed from getImage), so the pixels survive the round trip.

static NSHashTable *gMutableImageRegistry = nil; // weak refs, no ownership
static id gMutableImageRegistryToken = nil;      // @synchronized lock token

static void cn1EnsureMutableImageRegistry(void) {
    static dispatch_once_t once;
    dispatch_once(&once, ^{
        gMutableImageRegistry = [[NSHashTable weakObjectsHashTable] retain];
        gMutableImageRegistryToken = [[NSObject alloc] init];
    });
}

void CN1MetalRegisterMutableImage(GLUIImage *image) {
    if (image == nil) return;
    cn1EnsureMutableImageRegistry();
    @synchronized (gMutableImageRegistryToken) { // cn1-blocking: gMutableImageRegistryToken guards the mutable image registry; holders add/remove/snapshot, never wait
        [gMutableImageRegistry addObject:image];
    }
}

void CN1MetalUnregisterMutableImage(GLUIImage *image) {
    if (image == nil || gMutableImageRegistry == nil) return;
    @synchronized (gMutableImageRegistryToken) { // cn1-blocking: gMutableImageRegistryToken guards the mutable image registry; holders add/remove/snapshot, never wait
        [gMutableImageRegistry removeObject:image];
    }
}

// --------------- Texture-discard recovery (issue #5349) ---------------
//
// iOS discards the contents of MTLStorageModePrivate textures while the app is
// suspended (and can reclaim them under memory pressure). CN1 caches such
// textures for every image, so after a resume it would sample the discarded
// garbage and paint a violet/magenta fill on any surface the diff-painter does
// not fully repaint (Toolbar, unselected Tabs, a FAB shadow, a Switch thumb).
//
// A monotonically increasing generation, bumped on foreground and on memory
// warning. GLUIImage.getMTLTexture re-decodes its read-only texture from the
// retained CN1Image the first time it is sampled in a newer generation. This is
// the only safe recovery signal: probing the OS purgeable state per-draw
// (setPurgeableState) trips Metal's commit-time lockPurgeableObjects validation
// on textures already referenced by an in-flight command buffer.
static volatile int gTextureValidateGeneration = 0;

int CN1MetalTextureValidateGeneration(void) {
    return gTextureValidateGeneration;
}

void CN1MetalBumpTextureValidateGeneration(void) {
    gTextureValidateGeneration++;
}

void CN1MetalBackupMutableImagesForSuspend(void) {
    if (gMutableImageRegistry == nil) return;
    NSArray *snapshot;
    @synchronized (gMutableImageRegistryToken) { // cn1-blocking: gMutableImageRegistryToken guards the mutable image registry; holders add/remove/snapshot, never wait
        // allObjects returns a strong-referencing array, so the images stay
        // alive for the duration of the loop even though the table is weak.
        // Iterating the snapshot (not the table) also makes the mutations
        // below -- which can unregister images -- safe.
        snapshot = [gMutableImageRegistry allObjects];
    }
    for (GLUIImage *image in snapshot) {
        if ([image mtlMutableTexture] == nil) {
            // Layer B (issue #5349): a plain read-only image whose texture was
            // uploaded from a CN1Image. Drop it now so it re-decodes from that
            // retained CN1Image after resume instead of sampling the contents
            // iOS discards during suspend. (Also frees GPU memory before we go
            // to the background.) getMTLTexture's generation check is the
            // primary guard; this just reclaims eagerly.
            [image dropReadOnlyCachedTexture];
            continue;
        }
        // Read the current GPU pixels back into a CN1Image *before* dropping
        // the texture or its pending command buffer (the readback waits on
        // that command buffer).
        CN1Image *backup = CN1MetalReadMutableImageAsUIImage(image);
        if (backup == nil) {
            // Readback failed -- keep the existing texture rather than lose
            // the content outright; nothing better we can do here.
            continue;
        }
        [image setMtlMutableCommandBuffer:nil];
        [image setMtlMutableTexture:nil width:0 height:0];
        // setImage: becomes the seed source for the lazy rebuild and also
        // invalidates the read-only mtlTexture cache.
        [image setImage:backup];
    }
    // Glyph atlases are private-storage textures too; drop them so text
    // re-rasterises after resume rather than sampling discarded contents.
    extern void CN1MetalGlyphAtlasReleaseAll(void);
    CN1MetalGlyphAtlasReleaseAll();
}

// --------------- Memory-pressure cache release ---------------
//
// METALView observes UIApplicationDidReceiveMemoryWarning and calls
// this. We drop the lazy texture caches (whole-string text, gradient,
// per-(font,size) glyph atlases) but keep the pipeline state cache —
// rebuilding pipelines is expensive and they're tiny. The screen
// texture stays too; updateFrameBufferSize: handles its replacement
// on resize. Cleared caches re-fill on demand on the next frame.

extern void CN1MetalGlyphAtlasReleaseAll(void);

void CN1MetalReleaseCaches(void) {
    // Whole-string text cache no longer exists -- text rendering goes
    // exclusively through the CN1MetalGlyphAtlas (Phase 4 mandate).
    // Gradient cache no longer exists either -- gradients render through
    // pure-GPU MSL fragment shaders (Phase 1 pipeline list:
    // linear-gradient / radial-gradient), no offscreen bitmap to cache.
    // Only the glyph atlases need releasing under memory pressure.
    CN1MetalGlyphAtlasReleaseAll();
    // issue #5349: a memory warning means the OS is (or is about to start)
    // reclaiming resources -- bump the generation so cached read-only image
    // textures re-decode from their CN1Image on next use rather than risk
    // sampling contents the OS discarded.
    CN1MetalBumpTextureValidateGeneration();
}

#endif /* CN1_USE_METAL */

#else
// Compiled out on watchOS: this file is Metal / UIKit-only and the watch
// slice renders through the Core Graphics backend instead. The typedef keeps the
// translation unit non-empty, which ISO C requires.
typedef int cn1_cn1metalcompat_unused_on_watch;
#endif // !TARGET_OS_WATCH
