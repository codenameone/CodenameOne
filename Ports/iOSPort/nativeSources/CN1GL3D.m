/*
 * Copyright (c) 2026, Codename One and/or its affiliates. All rights reserved.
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

#import "CN1GL3D.h"
#import "xmlvm.h"

#ifdef CN1_USE_METAL
#import "com_codename1_impl_ios_IOSGLSurface.h"

// Pixel format of the depth attachment shared by all 3D pipelines.
static const MTLPixelFormat CN1GL3D_DEPTH_FORMAT = MTLPixelFormatDepth32Float;

// ---------------------------------------------------------------------------
// Cached pipeline state variant.
// ---------------------------------------------------------------------------
@interface CN1GL3DPipeline : NSObject
@property (nonatomic, strong) id<MTLRenderPipelineState> pipelineState;
@property (nonatomic, strong) id<MTLDepthStencilState> depthStencilState;
@property (nonatomic, assign) MTLCullMode cullMode;
@end

@implementation CN1GL3DPipeline
@end

// ---------------------------------------------------------------------------
// The post processing chain: bright, blur and composite pipelines (all render
// to BGRA8Unorm with no depth) compiled once from the MSL the Java side hands
// over.
// ---------------------------------------------------------------------------
@interface CN1GL3DPost : NSObject
@property (nonatomic, strong) id<MTLRenderPipelineState> bright;
@property (nonatomic, strong) id<MTLRenderPipelineState> blur;
@property (nonatomic, strong) id<MTLRenderPipelineState> composite;
@end

@implementation CN1GL3DPost
@end

// ---------------------------------------------------------------------------
// The Metal 3D view / context.
// ---------------------------------------------------------------------------
@interface CN1GL3DView () {
    BOOL _pendingClearColor;
    BOOL _pendingClearDepth;
    MTLClearColor _clearColor;
    MTLViewport _viewport;
    BOOL _hasViewport;
    BOOL _continuous;
    int _depthWidth;
    int _depthHeight;
    // Per frame state. The main encoder is created lazily at the first draw so
    // a shadow pass or a post process target can come first in the frame.
    id<MTLCommandBuffer> _frameCB;
    id<CAMetalDrawable> _frameDrawable;
    int _frameW;
    int _frameH;
    BOOL _encodedThisFrame;
    BOOL _inShadow;
    BOOL _postActive;
    BOOL _shadowReady;
    BOOL _postBloom;
    BOOL _inTarget;
}
@property (nonatomic, strong) id<MTLTexture> shadowTexture;
@property (nonatomic, strong) id<MTLTexture> sceneTexture;
// the colour lookup strip of the next composite, or nil (gl3dSetPostLut)
@property (nonatomic, strong) id<MTLTexture> postLut;
@property (nonatomic, strong) id<MTLTexture> bloomA;
@property (nonatomic, strong) id<MTLTexture> bloomB;
@property (nonatomic, strong) CN1GL3DPost *post;
@property (nonatomic, strong) id<MTLTexture> depthTexture;
// the depth buffer render targets share, sized to the target being drawn
@property (nonatomic, strong) id<MTLTexture> targetDepth;
@property (nonatomic, strong) CADisplayLink *displayLink;
@property (nonatomic, strong) NSMutableDictionary<NSString *, CN1GL3DPipeline *> *pipelineCache;
@property (nonatomic, strong) id<MTLRenderCommandEncoder> currentEncoder;
- (id<MTLRenderCommandEncoder>)activeEncoder;
- (BOOL)beginShadowPass:(int)width height:(int)size;
- (void)endShadowPass;
- (BOOL)isInShadowPass;
- (BOOL)isInRenderTarget;
- (id<MTLTexture>)newRenderTarget:(int)w height:(int)h;
- (BOOL)beginRenderTarget:(id<MTLTexture>)target clear:(int)argb;
- (void)endRenderTarget;
- (BOOL)shadowAvailable;
- (BOOL)beginPostProcess:(NSString *)source bloom:(BOOL)bloom;
- (void)endPostProcess:(const float *)params;
- (void)teardown;
- (CN1GL3DPipeline *)pipelineForKey:(NSString *)key source:(NSString *)mslSource
        blendMode:(int)blendMode cullMode:(int)cullMode
        depthTest:(int)depthTest depthWrite:(int)depthWrite strideBytes:(int)strideBytes;
@end

@implementation CN1GL3DView

+ (Class)layerClass {
    return [CAMetalLayer class];
}

- (instancetype)initWithFrame:(CGRect)frame {
    self = [super initWithFrame:frame];
    if (self) {
        _device = MTLCreateSystemDefaultDevice();
        if (_device == nil) {
            return nil;
        }
        _commandQueue = [_device newCommandQueue];
        // Owned (+1) allocation: the generated Codename One Objective-C is compiled
        // without ARC, so an autoreleased [NSMutableDictionary dictionary] assigned
        // straight to the strong ivar is never retained and gets freed when the
        // autorelease pool drains. The first pipeline lookup then messages a freed
        // object (a native crash the signal handler surfaces as a NullPointerException).
        _pipelineCache = [[NSMutableDictionary alloc] init];
        _pendingClearColor = YES;
        _pendingClearDepth = YES;
        _clearColor = MTLClearColorMake(0, 0, 0, 1);
        _hasViewport = NO;
        _continuous = NO;

        CAMetalLayer *layer = (CAMetalLayer *) self.layer;
        layer.device = _device;
        layer.pixelFormat = MTLPixelFormatBGRA8Unorm;
        layer.framebufferOnly = YES;
        layer.opaque = YES;
        // Match the device scale. traitCollection.displayScale avoids the
        // deprecated UIScreen.mainScreen; it falls back to 2.0 before the view
        // is attached to a window (layoutSubviews re-derives the real scale).
        CGFloat scale = self.traitCollection.displayScale;
        self.contentScaleFactor = scale > 0.0 ? scale : 2.0;
    }
    return self;
}

- (void)layoutSubviews {
    [super layoutSubviews];
    CAMetalLayer *layer = (CAMetalLayer *) self.layer;
    CGFloat scale = self.contentScaleFactor;
    int pw = (int)(self.bounds.size.width * scale);
    int ph = (int)(self.bounds.size.height * scale);
    if (pw < 1) pw = 1;
    if (ph < 1) ph = 1;
    layer.drawableSize = CGSizeMake(pw, ph);
    [self ensureDepth:pw h:ph];
    if (!_continuous) {
        [self requestRender];
    }
}

- (void)ensureDepth:(int)w h:(int)h {
    if (_depthTexture != nil && _depthWidth == w && _depthHeight == h) {
        return;
    }
    MTLTextureDescriptor *dd = [MTLTextureDescriptor texture2DDescriptorWithPixelFormat:CN1GL3D_DEPTH_FORMAT
                                                                                  width:w height:h mipmapped:NO];
    // shader read too: the post composite samples it for ambient occlusion,
    // depth of field and outlines
    dd.usage = MTLTextureUsageRenderTarget | MTLTextureUsageShaderRead;
    dd.storageMode = MTLStorageModePrivate;
    _depthTexture = [_device newTextureWithDescriptor:dd];
    _depthWidth = w;
    _depthHeight = h;
}

- (void)setContinuous:(BOOL)continuous {
    _continuous = continuous;
    dispatch_async(dispatch_get_main_queue(), ^{
        if (continuous) {
            if (self.displayLink == nil) {
                self.displayLink = [CADisplayLink displayLinkWithTarget:self selector:@selector(renderFrame)];
                [self.displayLink addToRunLoop:[NSRunLoop mainRunLoop] forMode:NSRunLoopCommonModes];
            }
            self.displayLink.paused = NO;
        } else {
            self.displayLink.paused = YES;
        }
    });
}

- (void)requestRender {
    if ([NSThread isMainThread]) {
        [self renderFrame];
    } else {
        dispatch_async(dispatch_get_main_queue(), ^{
            [self renderFrame];
        });
    }
}

- (void)renderFrame {
    CAMetalLayer *layer = (CAMetalLayer *) self.layer;
    int w = (int) layer.drawableSize.width;
    int h = (int) layer.drawableSize.height;
    if (w < 1 || h < 1) {
        return;
    }
    [self ensureDepth:w h:h];
    id<CAMetalDrawable> drawable = [layer nextDrawable];
    if (drawable == nil) {
        return;
    }

    _frameCB = [self.commandQueue commandBuffer];
    _frameDrawable = drawable;
    _frameW = w;
    _frameH = h;
    _encodedThisFrame = NO;
    _inShadow = NO;
    _postActive = NO;
    self.currentEncoder = nil;

    // Hand control to the Java renderer; its draw calls route back through the
    // gl3dDraw* bridge functions and use the encoder activeEncoder opens.
    com_codename1_impl_ios_IOSGLSurface_onFrameNative___long_int_int(
        CN1_THREAD_GET_STATE_PASS_ARG (JAVA_LONG) self.contextHandle, w, h);

    // A pass the renderer left open is closed here; an unfinished post process
    // is abandoned and the frame presents what the screen held.
    if (_inShadow) {
        [self endShadowPass];
    }
    if (_inTarget) {
        [self endRenderTarget];
    }
    if (_postActive) {
        _postActive = NO;
        [self.currentEncoder endEncoding];
        self.currentEncoder = nil;
        _pendingClearColor = YES;
        _pendingClearDepth = YES;
    }
    if (!_encodedThisFrame) {
        // nothing drew: still open the pass so the pending clear is presented
        [self activeEncoder];
    }
    [self.currentEncoder endEncoding];
    self.currentEncoder = nil;
    [_frameCB presentDrawable:drawable];
    [_frameCB commit];
    _frameCB = nil;
    _frameDrawable = nil;
}

- (void)recordClear:(int)argb color:(BOOL)clearColor depth:(BOOL)clearDepth {
    if (clearColor) {
        float a = ((argb >> 24) & 0xff) / 255.0f;
        float r = ((argb >> 16) & 0xff) / 255.0f;
        float g = ((argb >> 8) & 0xff) / 255.0f;
        float b = (argb & 0xff) / 255.0f;
        _clearColor = MTLClearColorMake(r, g, b, a);
        _pendingClearColor = YES;
    }
    if (clearDepth) {
        _pendingClearDepth = YES;
    }
}

- (void)recordViewport:(int)x y:(int)y width:(int)width height:(int)height {
    _viewport = (MTLViewport){(double) x, (double) y, (double) width, (double) height, 0.0, 1.0};
    _hasViewport = YES;
}

// Opens the main pass on first use in a frame (the drawable, or the post
// process scene target) and applies the pending clear. A shadow pass in
// progress answers its own encoder. Depth is never stored, so a shadow pass or
// post process begun AFTER opaque scene draws loses the depth of those draws;
// both are expected first in the frame, before the scene is drawn.
- (id<MTLRenderCommandEncoder>)activeEncoder {
    if (self.currentEncoder != nil || _frameCB == nil) {
        return self.currentEncoder;
    }
    MTLRenderPassDescriptor *rpd = [MTLRenderPassDescriptor renderPassDescriptor];
    id<MTLTexture> colorTex = _postActive ? self.sceneTexture : _frameDrawable.texture;
    rpd.colorAttachments[0].texture = colorTex;
    rpd.colorAttachments[0].clearColor = _clearColor;
    rpd.colorAttachments[0].loadAction = _pendingClearColor ? MTLLoadActionClear : MTLLoadActionLoad;
    rpd.colorAttachments[0].storeAction = MTLStoreActionStore;
    rpd.depthAttachment.texture = _depthTexture;
    rpd.depthAttachment.clearDepth = 1.0;
    rpd.depthAttachment.loadAction = _pendingClearDepth ? MTLLoadActionClear
            : (_encodedThisFrame ? MTLLoadActionLoad : MTLLoadActionDontCare);
    // the scene's depth is kept while post processing, for the composite
    rpd.depthAttachment.storeAction = _postActive ? MTLStoreActionStore : MTLStoreActionDontCare;
    _pendingClearColor = NO;
    _pendingClearDepth = NO;
    id<MTLRenderCommandEncoder> encoder = [_frameCB renderCommandEncoderWithDescriptor:rpd];
    if (!_hasViewport) {
        _viewport = (MTLViewport){0.0, 0.0, (double) _frameW, (double) _frameH, 0.0, 1.0};
    }
    [encoder setViewport:_viewport];
    self.currentEncoder = encoder;
    _encodedThisFrame = YES;
    return encoder;
}

- (BOOL)isInShadowPass {
    return _inShadow;
}

- (BOOL)shadowAvailable {
    return _shadowReady && !_inShadow && self.shadowTexture != nil;
}

// Ends whichever pass is open so the next one can begin.
- (void)closeEncoder {
    if (self.currentEncoder != nil) {
        [self.currentEncoder endEncoding];
        self.currentEncoder = nil;
    }
}

- (BOOL)beginShadowPass:(int)width height:(int)size {
    if (_frameCB == nil || _inShadow || size < 16 || size > 8192 || width < size || width > 16384) {
        return NO;
    }
    if (self.shadowTexture == nil || (int) self.shadowTexture.width != width
            || (int) self.shadowTexture.height != size) {
        MTLTextureDescriptor *td = [MTLTextureDescriptor texture2DDescriptorWithPixelFormat:CN1GL3D_DEPTH_FORMAT
                                                                                      width:width height:size mipmapped:NO];
        td.usage = MTLTextureUsageRenderTarget | MTLTextureUsageShaderRead;
        td.storageMode = MTLStorageModePrivate;
        self.shadowTexture = [_device newTextureWithDescriptor:td];
        if (self.shadowTexture == nil) {
            return NO;
        }
    }
    [self closeEncoder];
    MTLRenderPassDescriptor *rpd = [MTLRenderPassDescriptor renderPassDescriptor];
    rpd.depthAttachment.texture = self.shadowTexture;
    rpd.depthAttachment.clearDepth = 1.0;
    rpd.depthAttachment.loadAction = MTLLoadActionClear;
    rpd.depthAttachment.storeAction = MTLStoreActionStore;
    id<MTLRenderCommandEncoder> enc = [_frameCB renderCommandEncoderWithDescriptor:rpd];
    [enc setViewport:(MTLViewport){0.0, 0.0, (double) width, (double) size, 0.0, 1.0}];
    self.currentEncoder = enc;
    _inShadow = YES;
    return YES;
}

- (BOOL)isInRenderTarget {
    return _inTarget;
}

// A render target is a colour texture in the drawable's format, so every
// pipeline built for the frame draws into it unchanged.
- (id<MTLTexture>)newRenderTarget:(int)w height:(int)h {
    if (w < 1 || h < 1 || w > 16384 || h > 16384) {
        return nil;
    }
    MTLTextureDescriptor *td = [MTLTextureDescriptor texture2DDescriptorWithPixelFormat:MTLPixelFormatBGRA8Unorm
                                                                                  width:w height:h mipmapped:NO];
    td.usage = MTLTextureUsageRenderTarget | MTLTextureUsageShaderRead;
    td.storageMode = MTLStorageModePrivate;
    return [_device newTextureWithDescriptor:td];
}

// Opens a pass of its own into the target, like the shadow pass. The main
// pass reopens at the next draw after it, loading its colour; the frame's
// pending clear, if nothing drew yet, still applies there.
- (BOOL)beginRenderTarget:(id<MTLTexture>)target clear:(int)argb {
    if (_frameCB == nil || _inShadow || _inTarget || _postActive || target == nil) {
        return NO;
    }
    int w = (int) target.width;
    int h = (int) target.height;
    if (self.targetDepth == nil || (int) self.targetDepth.width != w || (int) self.targetDepth.height != h) {
        MTLTextureDescriptor *dd = [MTLTextureDescriptor texture2DDescriptorWithPixelFormat:CN1GL3D_DEPTH_FORMAT
                                                                                      width:w height:h mipmapped:NO];
        dd.usage = MTLTextureUsageRenderTarget;
        dd.storageMode = MTLStorageModePrivate;
        self.targetDepth = [_device newTextureWithDescriptor:dd];
        if (self.targetDepth == nil) {
            return NO;
        }
    }
    [self closeEncoder];
    MTLRenderPassDescriptor *rpd = [MTLRenderPassDescriptor renderPassDescriptor];
    rpd.colorAttachments[0].texture = target;
    rpd.colorAttachments[0].clearColor = MTLClearColorMake(((argb >> 16) & 0xff) / 255.0,
            ((argb >> 8) & 0xff) / 255.0, (argb & 0xff) / 255.0, ((argb >> 24) & 0xff) / 255.0);
    rpd.colorAttachments[0].loadAction = MTLLoadActionClear;
    rpd.colorAttachments[0].storeAction = MTLStoreActionStore;
    rpd.depthAttachment.texture = self.targetDepth;
    rpd.depthAttachment.clearDepth = 1.0;
    rpd.depthAttachment.loadAction = MTLLoadActionClear;
    rpd.depthAttachment.storeAction = MTLStoreActionDontCare;
    id<MTLRenderCommandEncoder> enc = [_frameCB renderCommandEncoderWithDescriptor:rpd];
    [enc setViewport:(MTLViewport){0.0, 0.0, (double) w, (double) h, 0.0, 1.0}];
    self.currentEncoder = enc;
    _inTarget = YES;
    return YES;
}

- (void)endRenderTarget {
    if (!_inTarget) {
        return;
    }
    [self closeEncoder];
    _inTarget = NO;
}

- (void)endShadowPass {
    if (!_inShadow) {
        return;
    }
    [self closeEncoder];
    _inShadow = NO;
    _shadowReady = YES;
}

- (BOOL)buildPost:(NSString *)source {
    NSError *err = nil;
    id<MTLLibrary> lib = [self.device newLibraryWithSource:source options:nil error:&err];
    if (lib == nil) {
        NSLog(@"[CN1GL3D] post process shader compile failed: %@", err);
        return NO;
    }
    id<MTLFunction> vfn = [lib newFunctionWithName:@"cn1_post_vertex"];
    NSArray *names = @[@"cn1_bright_fragment", @"cn1_blur_fragment", @"cn1_composite_fragment"];
    id<MTLRenderPipelineState> states[3];
    for (int i = 0; i < 3; i++) {
        id<MTLFunction> ffn = [lib newFunctionWithName:names[i]];
        if (vfn == nil || ffn == nil) {
            NSLog(@"[CN1GL3D] missing post process entry point %@", names[i]);
            return NO;
        }
        MTLRenderPipelineDescriptor *desc = [[MTLRenderPipelineDescriptor alloc] init];
        desc.vertexFunction = vfn;
        desc.fragmentFunction = ffn;
        desc.colorAttachments[0].pixelFormat = MTLPixelFormatBGRA8Unorm;
        states[i] = [self.device newRenderPipelineStateWithDescriptor:desc error:&err];
        if (states[i] == nil) {
            NSLog(@"[CN1GL3D] post process pipeline failed: %@", err);
            return NO;
        }
    }
    CN1GL3DPost *p = [[CN1GL3DPost alloc] init];
    p.bright = states[0];
    p.blur = states[1];
    p.composite = states[2];
    self.post = p;
    return YES;
}

- (id<MTLTexture>)colorTarget:(id<MTLTexture>)existing w:(int)w h:(int)h {
    if (existing != nil && (int) existing.width == w && (int) existing.height == h) {
        return existing;
    }
    MTLTextureDescriptor *td = [MTLTextureDescriptor texture2DDescriptorWithPixelFormat:MTLPixelFormatBGRA8Unorm
                                                                                  width:w height:h mipmapped:NO];
    td.usage = MTLTextureUsageRenderTarget | MTLTextureUsageShaderRead;
    td.storageMode = MTLStorageModePrivate;
    return [_device newTextureWithDescriptor:td];
}

static id<MTLTexture> CN1GL3DWhite(CN1GL3DView *view);

- (BOOL)beginPostProcess:(NSString *)source bloom:(BOOL)bloom {
    if (_frameCB == nil || _postActive || _inShadow || _frameW < 1 || _frameH < 1) {
        return NO;
    }
    if (self.post == nil && (source == nil || ![self buildPost:source])) {
        return NO;
    }
    self.sceneTexture = [self colorTarget:self.sceneTexture w:_frameW h:_frameH];
    if (bloom) {
        int bw = _frameW / 4 < 1 ? 1 : _frameW / 4;
        int bh = _frameH / 4 < 1 ? 1 : _frameH / 4;
        self.bloomA = [self colorTarget:self.bloomA w:bw h:bh];
        self.bloomB = [self colorTarget:self.bloomB w:bw h:bh];
    }
    if (self.sceneTexture == nil || (bloom && (self.bloomA == nil || self.bloomB == nil))) {
        return NO;
    }
    // Whatever was drawn to the screen so far is overwritten by the composite.
    [self closeEncoder];
    _postActive = YES;
    _postBloom = bloom;
    _pendingClearColor = YES;
    _pendingClearDepth = YES;
    return YES;
}

// One full screen pass into dst. bytes is 16 bytes (bright, blur) or the
// composite block.
- (void)postPass:(id<MTLTexture>)dst pipeline:(id<MTLRenderPipelineState>)pso
        tex0:(id<MTLTexture>)t0 tex1:(id<MTLTexture>)t1 bytes:(const void *)bytes length:(int)length {
    MTLRenderPassDescriptor *rpd = [MTLRenderPassDescriptor renderPassDescriptor];
    rpd.colorAttachments[0].texture = dst;
    rpd.colorAttachments[0].loadAction = MTLLoadActionDontCare;
    rpd.colorAttachments[0].storeAction = MTLStoreActionStore;
    id<MTLRenderCommandEncoder> enc = [_frameCB renderCommandEncoderWithDescriptor:rpd];
    [enc setRenderPipelineState:pso];
    [enc setFragmentBytes:bytes length:length atIndex:0];
    [enc setFragmentTexture:t0 atIndex:0];
    if (t1 != nil) {
        [enc setFragmentTexture:t1 atIndex:1];
    }
    if (pso == self.post.composite) {
        id<MTLTexture> lut = self.postLut != nil ? self.postLut : CN1GL3DWhite(self);
        [enc setFragmentTexture:_depthTexture atIndex:2];
        [enc setFragmentTexture:lut atIndex:3];
    }
    [enc drawPrimitives:MTLPrimitiveTypeTriangleStrip vertexStart:0 vertexCount:4];
    [enc endEncoding];
}

// params: 0 threshold, 1 bloom intensity, 2 contrast, 3 saturation, 4-7 lift,
// 8-11 gain, 12 vignette, 13 grain, 14 time, 15 bloom on, 16-21 effects,
// 22-33 the depth effects GraphicsDevice.packDepthEffects writes.
- (void)endPostProcess:(const float *)p {
    if (!_postActive) {
        return;
    }
    [self activeEncoder]; // opens the scene pass if nothing drew, applying the clear
    [self closeEncoder];
    _postActive = NO;
    id<MTLTexture> scene = self.sceneTexture;
    id<MTLTexture> bloomTex = scene;
    BOOL bloom = _postBloom && p[15] > 0.5f;
    if (bloom) {
        float bw = (float) self.bloomA.width;
        float bh = (float) self.bloomA.height;
        float bright[4] = {p[0], 1.0f / (float) scene.width, 1.0f / (float) scene.height, 0.0f};
        [self postPass:self.bloomA pipeline:self.post.bright tex0:scene tex1:nil bytes:bright length:16];
        for (int i = 0; i < 2; i++) {
            float spread = 1.0f + (float) i;
            float dx[4] = {spread / bw, 0.0f, 0.0f, 0.0f};
            [self postPass:self.bloomB pipeline:self.post.blur tex0:self.bloomA tex1:nil bytes:dx length:16];
            float dy[4] = {0.0f, spread / bh, 0.0f, 0.0f};
            [self postPass:self.bloomA pipeline:self.post.blur tex0:self.bloomB tex1:nil bytes:dy length:16];
        }
        bloomTex = self.bloomA;
    }
    // 16-21 are the effects GraphicsDevice.packPostEffects writes
    float u[36] = {
        bloom ? p[1] : 0.0f, p[2], p[3], p[12],
        p[4], p[5], p[6], 0.0f,
        p[8], p[9], p[10], 0.0f,
        p[13], p[14], (float) scene.width, (float) scene.height,
        p[16], p[17], p[18], 0.0f,
        p[19], p[20], 0.0f, 0.0f,
        p[22], p[23], p[24], p[25],
        p[26], p[27], p[28], self.postLut != nil ? p[29] : 0.0f,
        p[30], p[31], p[32], 0.0f
    };
    [self postPass:_frameDrawable.texture pipeline:self.post.composite tex0:scene tex1:bloomTex bytes:u length:144];
    // Drawing continues on the screen, which now holds the composite; its depth
    // was never stored, so it starts clean.
    _pendingClearColor = NO;
    _pendingClearDepth = YES;
}

- (CN1GL3DPipeline *)pipelineForKey:(NSString *)key source:(NSString *)mslSource
        blendMode:(int)blendMode cullMode:(int)cullMode
        depthTest:(int)depthTest depthWrite:(int)depthWrite strideBytes:(int)strideBytes {
    CN1GL3DPipeline *cached = self.pipelineCache[key];
    if (cached != nil) {
        return cached;
    }

    NSError *err = nil;
    id<MTLLibrary> lib = [self.device newLibraryWithSource:mslSource options:nil error:&err];
    if (lib == nil) {
        NSLog(@"[CN1GL3D] shader compile failed for %@: %@", key, err);
        return nil;
    }
    id<MTLFunction> vfn = [lib newFunctionWithName:@"cn1_vertex_main"];
    // A "shadow|" key is a depth-only caster pipeline with no colour
    // attachment, to match the shadow map pass. The plain caster has no
    // fragment function; a material whose custom shader moves vertices or
    // discards fragments ("shadow|depth|") brings one that writes no colour
    // and only discards.
    BOOL depthOnly = [key hasPrefix:@"shadow|"];
    id<MTLFunction> ffn = (depthOnly && ![key hasPrefix:@"shadow|depth|"]) ? nil
            : [lib newFunctionWithName:@"cn1_fragment_main"];
    if (vfn == nil || (ffn == nil && !depthOnly)) {
        NSLog(@"[CN1GL3D] missing shader entry points for %@", key);
        return nil;
    }

    MTLRenderPipelineDescriptor *desc = [[MTLRenderPipelineDescriptor alloc] init];
    desc.vertexFunction = vfn;
    desc.fragmentFunction = ffn;
    desc.colorAttachments[0].pixelFormat = depthOnly ? MTLPixelFormatInvalid : MTLPixelFormatBGRA8Unorm;
    desc.depthAttachmentPixelFormat = CN1GL3D_DEPTH_FORMAT;

    if (depthOnly) {
        desc.colorAttachments[0].blendingEnabled = NO;
    } else if (blendMode == 1) { // ALPHA (source-over)
        desc.colorAttachments[0].blendingEnabled = YES;
        desc.colorAttachments[0].rgbBlendOperation = MTLBlendOperationAdd;
        desc.colorAttachments[0].alphaBlendOperation = MTLBlendOperationAdd;
        desc.colorAttachments[0].sourceRGBBlendFactor = MTLBlendFactorSourceAlpha;
        // One, not SourceAlpha: the alpha channel accumulates coverage
        // (a = sa + da * (1 - sa)) so a frame cleared opaque stays opaque.
        // Weighted by itself it left 0.76 under a 40% quad, which the opaque
        // layer hides here but which made the same scene translucent on the
        // ports that read the frame back (RenderState.BlendMode's contract).
        desc.colorAttachments[0].sourceAlphaBlendFactor = MTLBlendFactorOne;
        desc.colorAttachments[0].destinationRGBBlendFactor = MTLBlendFactorOneMinusSourceAlpha;
        desc.colorAttachments[0].destinationAlphaBlendFactor = MTLBlendFactorOneMinusSourceAlpha;
    } else if (blendMode == 2) { // ADDITIVE
        desc.colorAttachments[0].blendingEnabled = YES;
        desc.colorAttachments[0].rgbBlendOperation = MTLBlendOperationAdd;
        desc.colorAttachments[0].alphaBlendOperation = MTLBlendOperationAdd;
        desc.colorAttachments[0].sourceRGBBlendFactor = MTLBlendFactorSourceAlpha;
        desc.colorAttachments[0].sourceAlphaBlendFactor = MTLBlendFactorOne;
        desc.colorAttachments[0].destinationRGBBlendFactor = MTLBlendFactorOne;
        // Coverage, as in the ALPHA mode above and on every other backend.
        desc.colorAttachments[0].destinationAlphaBlendFactor = MTLBlendFactorOneMinusSourceAlpha;
    } else {
        desc.colorAttachments[0].blendingEnabled = NO;
    }

    // Vertex layout decoded from the stride. We declare position at attribute(0)
    // and, depending on the canonical interleaved layout implied by the stride,
    // normal and/or texcoord at their float-offset attribute indices (matching
    // the [[attribute(n)]] indices the MSL generator emits). Attributes not
    // referenced by the compiled shader are ignored by Metal.
    MTLVertexDescriptor *vd = [MTLVertexDescriptor vertexDescriptor];
    int strideFloats = strideBytes / 4;
    vd.attributes[0].format = MTLVertexFormatFloat3; // position
    vd.attributes[0].offset = 0;
    vd.attributes[0].bufferIndex = 0;
    if (strideFloats == 5) {
        // position + texcoord: texcoord at float offset 3
        vd.attributes[3].format = MTLVertexFormatFloat2;
        vd.attributes[3].offset = 12;
        vd.attributes[3].bufferIndex = 0;
    } else if (strideFloats == 6) {
        // position + normal: normal at float offset 3
        vd.attributes[3].format = MTLVertexFormatFloat3;
        vd.attributes[3].offset = 12;
        vd.attributes[3].bufferIndex = 0;
    } else if (strideFloats == 8) {
        // position + normal + texcoord
        vd.attributes[3].format = MTLVertexFormatFloat3;
        vd.attributes[3].offset = 12;
        vd.attributes[3].bufferIndex = 0;
        vd.attributes[6].format = MTLVertexFormatFloat2;
        vd.attributes[6].offset = 24;
        vd.attributes[6].bufferIndex = 0;
    } else if (strideFloats == 16) {
        // VertexFormat.SKINNED: position, normal, texcoord, then four joint
        // indices at float 8 and their weights at float 12
        vd.attributes[3].format = MTLVertexFormatFloat3;
        vd.attributes[3].offset = 12;
        vd.attributes[3].bufferIndex = 0;
        vd.attributes[6].format = MTLVertexFormatFloat2;
        vd.attributes[6].offset = 24;
        vd.attributes[6].bufferIndex = 0;
        vd.attributes[8].format = MTLVertexFormatFloat4;
        vd.attributes[8].offset = 32;
        vd.attributes[8].bufferIndex = 0;
        vd.attributes[12].format = MTLVertexFormatFloat4;
        vd.attributes[12].offset = 48;
        vd.attributes[12].bufferIndex = 0;
    }
    vd.layouts[0].stride = strideBytes;
    vd.layouts[0].stepFunction = MTLVertexStepFunctionPerVertex;
    desc.vertexDescriptor = vd;

    id<MTLRenderPipelineState> pso = [self.device newRenderPipelineStateWithDescriptor:desc error:&err];
    if (pso == nil) {
        NSLog(@"[CN1GL3D] pipeline state creation failed for %@: %@", key, err);
        return nil;
    }

    MTLDepthStencilDescriptor *dsd = [[MTLDepthStencilDescriptor alloc] init];
    dsd.depthCompareFunction = depthTest ? MTLCompareFunctionLess : MTLCompareFunctionAlways;
    dsd.depthWriteEnabled = depthWrite ? YES : NO;
    id<MTLDepthStencilState> dss = [self.device newDepthStencilStateWithDescriptor:dsd];

    CN1GL3DPipeline *p = [[CN1GL3DPipeline alloc] init];
    p.pipelineState = pso;
    p.depthStencilState = dss;
    p.cullMode = cullMode == 1 ? MTLCullModeBack : (cullMode == 2 ? MTLCullModeFront : MTLCullModeNone);
    self.pipelineCache[key] = p;
    return p;
}

- (void)teardown {
    self.displayLink.paused = YES;
    [self.displayLink invalidate];
    self.displayLink = nil;
    [self.pipelineCache removeAllObjects];
    self.shadowTexture = nil;
    self.sceneTexture = nil;
    self.bloomA = nil;
    self.bloomB = nil;
    self.post = nil;
}

@end

// ---------------------------------------------------------------------------
// IOSNative bridge functions. Each `native ... gl3d*` on IOSNative.java has a
// matching C function. Buffer/texture handles are Objective-C object pointers
// cast to JAVA_LONG; retained via __bridge_retained, released in dispose*.
// Pipelines are owned by the view's cache (pointers are non-owning).
// ---------------------------------------------------------------------------

JAVA_LONG com_codename1_impl_ios_IOSNative_gl3dCreateContext___R_long(
        CN1_THREAD_STATE_MULTI_ARG JAVA_OBJECT instanceObject) {
    __block CN1GL3DView *view = nil;
    void (^create)(void) = ^{
        view = [[CN1GL3DView alloc] initWithFrame:CGRectMake(0, 0, 1, 1)];
    };
    if ([NSThread isMainThread]) {
        create();
    } else {
        CN1_YIELD_THREAD;
        dispatch_sync(dispatch_get_main_queue(), create);
        CN1_RESUME_THREAD;
    }
    if (view == nil) {
        return 0;
    }
    long handle = (long)(__bridge_retained void *) view;
    view.contextHandle = handle;
    return (JAVA_LONG) handle;
}

JAVA_LONG com_codename1_impl_ios_IOSNative_gl3dGetViewPeer___long_R_long(
        CN1_THREAD_STATE_MULTI_ARG JAVA_OBJECT instanceObject, JAVA_LONG contextPeer) {
    if (contextPeer == 0) return 0;
    CN1GL3DView *view = (__bridge CN1GL3DView *)(void *) contextPeer;
    return (JAVA_LONG)(__bridge_retained void *) view;
}

void com_codename1_impl_ios_IOSNative_gl3dDestroyContext___long(
        CN1_THREAD_STATE_MULTI_ARG JAVA_OBJECT instanceObject, JAVA_LONG contextPeer) {
    if (contextPeer == 0) return;
    CN1GL3DView *view = (__bridge_transfer CN1GL3DView *)(void *) contextPeer;
    dispatch_async(dispatch_get_main_queue(), ^{
        [view teardown];
    });
    view = nil; // released by __bridge_transfer
}

void com_codename1_impl_ios_IOSNative_gl3dSetContinuous___long_boolean(
        CN1_THREAD_STATE_MULTI_ARG JAVA_OBJECT instanceObject, JAVA_LONG contextPeer, JAVA_BOOLEAN continuous) {
    if (contextPeer == 0) return;
    CN1GL3DView *view = (__bridge CN1GL3DView *)(void *) contextPeer;
    [view setContinuous:continuous ? YES : NO];
}

void com_codename1_impl_ios_IOSNative_gl3dRequestRender___long(
        CN1_THREAD_STATE_MULTI_ARG JAVA_OBJECT instanceObject, JAVA_LONG contextPeer) {
    if (contextPeer == 0) return;
    CN1GL3DView *view = (__bridge CN1GL3DView *)(void *) contextPeer;
    [view requestRender];
}

// Builds a MTLBuffer over the SIMD aligned Java array. The payload sits at
// CN1_ARRAY_DATA((JAVA_ARRAY)arr). newBufferWithBytesNoCopy needs page (4096 byte)
// alignment, which the 16-byte SIMD allocator does not guarantee, so we use a
// single cheap copy unless the pointer happens to be page aligned (true zero
// copy path).
static id<MTLBuffer> CN1GL3DMakeBuffer(id<MTLDevice> device, void *ptr, int byteLength) {
    if (byteLength <= 0) {
        return [device newBufferWithLength:16 options:MTLResourceStorageModeShared];
    }
    NSUInteger pageSize = (NSUInteger) getpagesize();
    if (((uintptr_t) ptr % pageSize) == 0) {
        id<MTLBuffer> b = [device newBufferWithBytesNoCopy:ptr length:byteLength
                                                  options:MTLResourceStorageModeShared
                                              deallocator:nil];
        if (b != nil) {
            return b;
        }
    }
    return [device newBufferWithBytes:ptr length:byteLength options:MTLResourceStorageModeShared];
}

JAVA_LONG com_codename1_impl_ios_IOSNative_gl3dCreateFloatBuffer___float_1ARRAY_int_R_long(
        CN1_THREAD_STATE_MULTI_ARG JAVA_OBJECT instanceObject, JAVA_OBJECT data, JAVA_INT floatCount) {
    JAVA_ARRAY_FLOAT *ptr = (JAVA_ARRAY_FLOAT *)CN1_ARRAY_DATA((JAVA_ARRAY)data);
    id<MTLDevice> device = MTLCreateSystemDefaultDevice();
    id<MTLBuffer> buf = CN1GL3DMakeBuffer(device, ptr, (int)(floatCount * sizeof(JAVA_ARRAY_FLOAT)));
    return (JAVA_LONG)(__bridge_retained void *) buf;
}

void com_codename1_impl_ios_IOSNative_gl3dUpdateFloatBuffer___long_float_1ARRAY_int(
        CN1_THREAD_STATE_MULTI_ARG JAVA_OBJECT instanceObject, JAVA_LONG bufferPeer, JAVA_OBJECT data, JAVA_INT floatCount) {
    if (bufferPeer == 0) return;
    id<MTLBuffer> buf = (__bridge id<MTLBuffer>)(void *) bufferPeer;
    JAVA_ARRAY_FLOAT *ptr = (JAVA_ARRAY_FLOAT *)CN1_ARRAY_DATA((JAVA_ARRAY)data);
    int byteLength = (int)(floatCount * sizeof(JAVA_ARRAY_FLOAT));
    if ((int) buf.length >= byteLength && buf.contents != NULL) {
        memcpy(buf.contents, ptr, byteLength);
    }
}

JAVA_LONG com_codename1_impl_ios_IOSNative_gl3dCreateShortBuffer___short_1ARRAY_int_R_long(
        CN1_THREAD_STATE_MULTI_ARG JAVA_OBJECT instanceObject, JAVA_OBJECT data, JAVA_INT indexCount) {
    JAVA_ARRAY_SHORT *ptr = (JAVA_ARRAY_SHORT *)CN1_ARRAY_DATA((JAVA_ARRAY)data);
    id<MTLDevice> device = MTLCreateSystemDefaultDevice();
    id<MTLBuffer> buf = CN1GL3DMakeBuffer(device, ptr, (int)(indexCount * sizeof(JAVA_ARRAY_SHORT)));
    return (JAVA_LONG)(__bridge_retained void *) buf;
}

void com_codename1_impl_ios_IOSNative_gl3dUpdateShortBuffer___long_short_1ARRAY_int(
        CN1_THREAD_STATE_MULTI_ARG JAVA_OBJECT instanceObject, JAVA_LONG bufferPeer, JAVA_OBJECT data, JAVA_INT indexCount) {
    if (bufferPeer == 0) return;
    id<MTLBuffer> buf = (__bridge id<MTLBuffer>)(void *) bufferPeer;
    JAVA_ARRAY_SHORT *ptr = (JAVA_ARRAY_SHORT *)CN1_ARRAY_DATA((JAVA_ARRAY)data);
    int byteLength = (int)(indexCount * sizeof(JAVA_ARRAY_SHORT));
    if ((int) buf.length >= byteLength && buf.contents != NULL) {
        memcpy(buf.contents, ptr, byteLength);
    }
}

JAVA_LONG com_codename1_impl_ios_IOSNative_gl3dCreateTexture___int_1ARRAY_int_int_R_long(
        CN1_THREAD_STATE_MULTI_ARG JAVA_OBJECT instanceObject, JAVA_OBJECT argb, JAVA_INT width, JAVA_INT height) {
    if (width <= 0 || height <= 0) return 0;
    JAVA_ARRAY_INT *src = (JAVA_ARRAY_INT *)CN1_ARRAY_DATA((JAVA_ARRAY)argb);
    id<MTLDevice> device = MTLCreateSystemDefaultDevice();
    MTLTextureDescriptor *td = [MTLTextureDescriptor texture2DDescriptorWithPixelFormat:MTLPixelFormatBGRA8Unorm
                                                                                  width:width height:height mipmapped:NO];
    td.usage = MTLTextureUsageShaderRead;
    id<MTLTexture> tex = [device newTextureWithDescriptor:td];
    // Codename One stores pixels as packed ARGB ints. On little endian the int
    // 0xAARRGGBB has bytes B,G,R,A in memory, which is exactly BGRA8Unorm, so
    // the int array maps directly to the texture with no swizzle.
    [tex replaceRegion:MTLRegionMake2D(0, 0, width, height)
           mipmapLevel:0
             withBytes:src
           bytesPerRow:width * 4];
    return (JAVA_LONG)(__bridge_retained void *) tex;
}

void com_codename1_impl_ios_IOSNative_gl3dDisposeBuffer___long(
        CN1_THREAD_STATE_MULTI_ARG JAVA_OBJECT instanceObject, JAVA_LONG bufferPeer) {
    if (bufferPeer == 0) return;
    id<MTLBuffer> buf = (__bridge_transfer id<MTLBuffer>)(void *) bufferPeer;
    buf = nil;
}

void com_codename1_impl_ios_IOSNative_gl3dDisposeTexture___long(
        CN1_THREAD_STATE_MULTI_ARG JAVA_OBJECT instanceObject, JAVA_LONG texturePeer) {
    if (texturePeer == 0) return;
    id<MTLTexture> tex = (__bridge_transfer id<MTLTexture>)(void *) texturePeer;
    tex = nil;
}

void com_codename1_impl_ios_IOSNative_gl3dDisposePipeline___long(
        CN1_THREAD_STATE_MULTI_ARG JAVA_OBJECT instanceObject, JAVA_LONG pipelinePeer) {
    // Pipelines are owned by the view's cache; nothing to release per handle.
}

JAVA_LONG com_codename1_impl_ios_IOSNative_gl3dGetOrCreatePipeline___long_java_lang_String_java_lang_String_int_int_int_int_R_long(
        CN1_THREAD_STATE_MULTI_ARG JAVA_OBJECT instanceObject, JAVA_LONG contextPeer,
        JAVA_OBJECT key, JAVA_OBJECT mslSource, JAVA_INT blendMode, JAVA_INT cullMode,
        JAVA_INT depthTest, JAVA_INT depthWrite) {
    if (contextPeer == 0) return 0;
    CN1GL3DView *view = (__bridge CN1GL3DView *)(void *) contextPeer;
    NSString *keyStr = toNSString(CN1_THREAD_GET_STATE_PASS_ARG key);
    NSString *srcStr = toNSString(CN1_THREAD_GET_STATE_PASS_ARG mslSource);
    // Recover the stride from the key encoding "...|sNN|..." so we can build the
    // vertex descriptor. Falls back to position-only on parse failure.
    // Searched from the END, for "|s" followed by a digit: the material part of
    // the key comes first and has its own "|s" segments ("|sh:" for a custom
    // shader, "|skin3" for skinning), and taking the first match parsed those as
    // a zero stride, so the descriptor declared position alone and Metal
    // rejected every pipeline whose shader reads a normal, uv or joints.
    int strideBytes = 12;
    NSRange search = NSMakeRange(0, [keyStr length]);
    while (search.length > 0) {
        NSRange r = [keyStr rangeOfString:@"|s" options:NSBackwardsSearch range:search];
        if (r.location == NSNotFound) break;
        NSUInteger at = r.location + 2;
        if (at < [keyStr length]) {
            unichar c = [keyStr characterAtIndex:at];
            if (c >= '0' && c <= '9') {
                int parsed = (int)[[keyStr substringFromIndex:at] intValue];
                if (parsed > 0) strideBytes = parsed;
                break;
            }
        }
        search = NSMakeRange(0, r.location);
    }
    CN1GL3DPipeline *p = [view pipelineForKey:keyStr source:srcStr
                                    blendMode:blendMode cullMode:cullMode
                                    depthTest:depthTest depthWrite:depthWrite strideBytes:strideBytes];
    if (p == nil) {
        return 0;
    }
    return (JAVA_LONG)(__bridge void *) p;
}

void com_codename1_impl_ios_IOSNative_gl3dClear___long_int_boolean_boolean(
        CN1_THREAD_STATE_MULTI_ARG JAVA_OBJECT instanceObject, JAVA_LONG contextPeer,
        JAVA_INT argbColor, JAVA_BOOLEAN clearColor, JAVA_BOOLEAN clearDepth) {
    if (contextPeer == 0) return;
    CN1GL3DView *view = (__bridge CN1GL3DView *)(void *) contextPeer;
    [view recordClear:argbColor color:clearColor ? YES : NO depth:clearDepth ? YES : NO];
}

void com_codename1_impl_ios_IOSNative_gl3dSetViewport___long_int_int_int_int(
        CN1_THREAD_STATE_MULTI_ARG JAVA_OBJECT instanceObject, JAVA_LONG contextPeer,
        JAVA_INT x, JAVA_INT y, JAVA_INT width, JAVA_INT height) {
    if (contextPeer == 0) return;
    CN1GL3DView *view = (__bridge CN1GL3DView *)(void *) contextPeer;
    // Inside a shadow pass the viewport picks the cascade's square of the
    // shadow map, and inside a render target a part of the target; neither
    // is the frame's viewport, so it is not recorded.
    if ([view isInShadowPass] || [view isInRenderTarget]) {
        if (view.currentEncoder != nil) {
            [view.currentEncoder setViewport:(MTLViewport){(double) x, (double) y, (double) width,
                    (double) height, 0.0, 1.0}];
        }
        return;
    }
    [view recordViewport:x y:y width:width height:height];
    // Only an already open main pass is touched; opening one here would run
    // ahead of a post process target the frame is about to begin.
    id<MTLRenderCommandEncoder> enc = view.currentEncoder;
    if (enc != nil) {
        MTLViewport vp = (MTLViewport){(double) x, (double) y, (double) width, (double) height, 0.0, 1.0};
        [enc setViewport:vp];
    }
}

static MTLPrimitiveType CN1GL3DPrimitive(int primitive) {
    switch (primitive) {
        case 0: return MTLPrimitiveTypePoint;
        case 1: return MTLPrimitiveTypeLine;
        case 2: return MTLPrimitiveTypeLineStrip;
        case 4: return MTLPrimitiveTypeTriangleStrip;
        case 3:
        default: return MTLPrimitiveTypeTriangle;
    }
}

// One sampler per filter/wrap pair, made once per device: a scene of sprites
// draws hundreds of textured quads a frame, and a new sampler state for each
// was an allocation per draw.
static id<MTLSamplerState> CN1GL3DSampler(CN1GL3DView *view, int texFilter, int texWrap) {
    static id<MTLSamplerState> cn1Samplers[4];
    static void *cn1SamplerDevice = NULL;
    if (cn1SamplerDevice != (__bridge void *) view.device) {
        for (int i = 0; i < 4; i++) {
            cn1Samplers[i] = nil;
        }
        cn1SamplerDevice = (__bridge void *) view.device;
    }
    int key = (texFilter ? 1 : 0) | (texWrap ? 2 : 0);
    if (cn1Samplers[key] == nil) {
        MTLSamplerDescriptor *sd = [[MTLSamplerDescriptor alloc] init];
        sd.minFilter = texFilter ? MTLSamplerMinMagFilterLinear : MTLSamplerMinMagFilterNearest;
        sd.magFilter = texFilter ? MTLSamplerMinMagFilterLinear : MTLSamplerMinMagFilterNearest;
        sd.sAddressMode = texWrap ? MTLSamplerAddressModeRepeat : MTLSamplerAddressModeClampToEdge;
        sd.tAddressMode = texWrap ? MTLSamplerAddressModeRepeat : MTLSamplerAddressModeClampToEdge;
        cn1Samplers[key] = [view.device newSamplerStateWithDescriptor:sd];
    }
    return cn1Samplers[key];
}

// A 1x1 white texture for a declared custom texture with nothing bound: Metal
// leaves an unbound slot undefined, GL samples it as black or white by driver.
static id<MTLTexture> CN1GL3DWhite(CN1GL3DView *view) {
    static id<MTLTexture> cn1White = nil;
    static void *cn1WhiteDevice = NULL;
    if (cn1White == nil || cn1WhiteDevice != (__bridge void *) view.device) {
        MTLTextureDescriptor *td = [MTLTextureDescriptor texture2DDescriptorWithPixelFormat:MTLPixelFormatRGBA8Unorm
                                                                                     width:1 height:1 mipmapped:NO];
        cn1White = [view.device newTextureWithDescriptor:td];
        uint32_t px = 0xffffffffu;
        [cn1White replaceRegion:MTLRegionMake2D(0, 0, 1, 1) mipmapLevel:0 withBytes:&px bytesPerRow:4];
        cn1WhiteDevice = (__bridge void *) view.device;
    }
    return cn1White;
}

// Floats in the CN1Uniforms block; IOSGraphicsDevice.UNIFORM_FLOATS.
#define CN1GL3D_UNIFORM_FLOATS 196

static void CN1GL3DBindCommon(CN1GL3DView *view, CN1GL3DPipeline *p,
        id<MTLBuffer> vbo, JAVA_OBJECT uniforms, int uniformFloats,
        long texturePeer, int texFilter, int texWrap) {
    id<MTLRenderCommandEncoder> enc = [view activeEncoder];
    [enc setRenderPipelineState:p.pipelineState];
    [enc setDepthStencilState:p.depthStencilState];
    [enc setCullMode:p.cullMode];
    // The portable API uses the GL convention (counter-clockwise front faces).
    // The generated MSL no longer negates clip.y (that flipped the scene upside
    // down), so on-screen winding matches the portable convention directly: a CCW
    // front face is CCW in Metal's framebuffer space too. Front-facing winding is
    // therefore COUNTER-CLOCKWISE.
    [enc setFrontFacingWinding:MTLWindingCounterClockwise];
    [enc setVertexBuffer:vbo offset:0 atIndex:0];

    JAVA_ARRAY_FLOAT *uptr = (JAVA_ARRAY_FLOAT *)CN1_ARRAY_DATA((JAVA_ARRAY)uniforms);
    // A skinned draw appends its joint rows (three float4 per joint) after
    // the CN1Uniforms block (IOSGraphicsDevice.packUniforms); the vertex
    // function reads them from buffer 2. Uniforms and the 64 joints together
    // stay under setVertexBytes' 4 KB.
    int baseFloats = uniformFloats > CN1GL3D_UNIFORM_FLOATS ? CN1GL3D_UNIFORM_FLOATS : uniformFloats;
    int ubytes = (int)(baseFloats * sizeof(JAVA_ARRAY_FLOAT));
    [enc setVertexBytes:uptr length:ubytes atIndex:1];
    [enc setFragmentBytes:uptr length:ubytes atIndex:1];
    if (uniformFloats > CN1GL3D_UNIFORM_FLOATS) {
        [enc setVertexBytes:uptr + CN1GL3D_UNIFORM_FLOATS
                     length:(NSUInteger)(uniformFloats - CN1GL3D_UNIFORM_FLOATS) * sizeof(JAVA_ARRAY_FLOAT)
                    atIndex:2];
    }

    // The shadow map rides along at fragment texture 1 for every draw once one
    // has been rendered; shaders that do not sample it ignore the binding.
    if ([view shadowAvailable]) {
        [enc setFragmentTexture:view.shadowTexture atIndex:1];
    }
    if (texturePeer != 0) {
        id<MTLTexture> tex = (__bridge id<MTLTexture>)(void *) texturePeer;
        [enc setFragmentTexture:tex atIndex:0];
        [enc setFragmentSamplerState:CN1GL3DSampler(view, texFilter, texWrap) atIndex:0];
    }
}

void com_codename1_impl_ios_IOSNative_gl3dDrawIndexed___long_long_long_int_long_int_int_float_1ARRAY_int_long_int_int(
        CN1_THREAD_STATE_MULTI_ARG JAVA_OBJECT instanceObject, JAVA_LONG contextPeer,
        JAVA_LONG pipelinePeer, JAVA_LONG vboPeer, JAVA_INT strideBytes, JAVA_LONG iboPeer,
        JAVA_INT indexCount, JAVA_INT primitive, JAVA_OBJECT uniforms, JAVA_INT uniformFloats,
        JAVA_LONG texturePeer, JAVA_INT texFilter, JAVA_INT texWrap) {
    if (contextPeer == 0 || pipelinePeer == 0 || vboPeer == 0 || iboPeer == 0) return;
    CN1GL3DView *view = (__bridge CN1GL3DView *)(void *) contextPeer;
    if ([view activeEncoder] == nil) return;
    CN1GL3DPipeline *p = (__bridge CN1GL3DPipeline *)(void *) pipelinePeer;
    id<MTLBuffer> vbo = (__bridge id<MTLBuffer>)(void *) vboPeer;
    id<MTLBuffer> ibo = (__bridge id<MTLBuffer>)(void *) iboPeer;
    CN1GL3DBindCommon(view, p, vbo, uniforms, uniformFloats, (long) texturePeer, texFilter, texWrap);
    [[view activeEncoder] drawIndexedPrimitives:CN1GL3DPrimitive(primitive)
                                     indexCount:indexCount
                                      indexType:MTLIndexTypeUInt16
                                    indexBuffer:ibo
                              indexBufferOffset:0];
}

void com_codename1_impl_ios_IOSNative_gl3dDrawArrays___long_long_long_int_int_int_float_1ARRAY_int_long_int_int(
        CN1_THREAD_STATE_MULTI_ARG JAVA_OBJECT instanceObject, JAVA_LONG contextPeer,
        JAVA_LONG pipelinePeer, JAVA_LONG vboPeer, JAVA_INT strideBytes, JAVA_INT vertexCount,
        JAVA_INT primitive, JAVA_OBJECT uniforms, JAVA_INT uniformFloats,
        JAVA_LONG texturePeer, JAVA_INT texFilter, JAVA_INT texWrap) {
    if (contextPeer == 0 || pipelinePeer == 0 || vboPeer == 0) return;
    CN1GL3DView *view = (__bridge CN1GL3DView *)(void *) contextPeer;
    if ([view activeEncoder] == nil) return;
    CN1GL3DPipeline *p = (__bridge CN1GL3DPipeline *)(void *) pipelinePeer;
    id<MTLBuffer> vbo = (__bridge id<MTLBuffer>)(void *) vboPeer;
    CN1GL3DBindCommon(view, p, vbo, uniforms, uniformFloats, (long) texturePeer, texFilter, texWrap);
    [[view activeEncoder] drawPrimitives:CN1GL3DPrimitive(primitive) vertexStart:0 vertexCount:vertexCount];
}

void com_codename1_impl_ios_IOSNative_gl3dBindTexture___long_int_long_int_int(
        CN1_THREAD_STATE_MULTI_ARG JAVA_OBJECT instanceObject, JAVA_LONG contextPeer, JAVA_INT index,
        JAVA_LONG texturePeer, JAVA_INT texFilter, JAVA_INT texWrap) {
    if (contextPeer == 0) return;
    CN1GL3DView *view = (__bridge CN1GL3DView *)(void *) contextPeer;
    id<MTLRenderCommandEncoder> enc = [view activeEncoder];
    if (enc == nil) return;
    id<MTLTexture> tex = texturePeer != 0 ? (__bridge id<MTLTexture>)(void *) texturePeer : CN1GL3DWhite(view);
    [enc setFragmentTexture:tex atIndex:index];
    [enc setFragmentSamplerState:CN1GL3DSampler(view, texFilter, texWrap) atIndex:index];
}

JAVA_BOOLEAN com_codename1_impl_ios_IOSNative_gl3dBeginShadowPass___long_int_int_R_boolean(
        CN1_THREAD_STATE_MULTI_ARG JAVA_OBJECT instanceObject, JAVA_LONG contextPeer, JAVA_INT width, JAVA_INT size) {
    if (contextPeer == 0) return 0;
    CN1GL3DView *view = (__bridge CN1GL3DView *)(void *) contextPeer;
    return [view beginShadowPass:width height:size] ? 1 : 0;
}

void com_codename1_impl_ios_IOSNative_gl3dEndShadowPass___long(
        CN1_THREAD_STATE_MULTI_ARG JAVA_OBJECT instanceObject, JAVA_LONG contextPeer) {
    if (contextPeer == 0) return;
    CN1GL3DView *view = (__bridge CN1GL3DView *)(void *) contextPeer;
    [view endShadowPass];
}

JAVA_LONG com_codename1_impl_ios_IOSNative_gl3dCreateRenderTarget___long_int_int_R_long(
        CN1_THREAD_STATE_MULTI_ARG JAVA_OBJECT instanceObject, JAVA_LONG contextPeer, JAVA_INT width, JAVA_INT height) {
    if (contextPeer == 0) return 0;
    CN1GL3DView *view = (__bridge CN1GL3DView *)(void *) contextPeer;
    id<MTLTexture> tex = [view newRenderTarget:width height:height];
    if (tex == nil) return 0;
    // released by gl3dDisposeTexture like any texture
    return (JAVA_LONG)(__bridge_retained void *) tex;
}

JAVA_BOOLEAN com_codename1_impl_ios_IOSNative_gl3dBeginRenderTarget___long_long_int_int_int_R_boolean(
        CN1_THREAD_STATE_MULTI_ARG JAVA_OBJECT instanceObject, JAVA_LONG contextPeer, JAVA_LONG texturePeer,
        JAVA_INT width, JAVA_INT height, JAVA_INT argb) {
    if (contextPeer == 0 || texturePeer == 0) return 0;
    CN1GL3DView *view = (__bridge CN1GL3DView *)(void *) contextPeer;
    id<MTLTexture> tex = (__bridge id<MTLTexture>)(void *) texturePeer;
    return [view beginRenderTarget:tex clear:argb] ? 1 : 0;
}

void com_codename1_impl_ios_IOSNative_gl3dEndRenderTarget___long(
        CN1_THREAD_STATE_MULTI_ARG JAVA_OBJECT instanceObject, JAVA_LONG contextPeer) {
    if (contextPeer == 0) return;
    CN1GL3DView *view = (__bridge CN1GL3DView *)(void *) contextPeer;
    [view endRenderTarget];
}

JAVA_BOOLEAN com_codename1_impl_ios_IOSNative_gl3dBeginPostProcess___long_java_lang_String_boolean_R_boolean(
        CN1_THREAD_STATE_MULTI_ARG JAVA_OBJECT instanceObject, JAVA_LONG contextPeer,
        JAVA_OBJECT mslSource, JAVA_BOOLEAN bloom) {
    if (contextPeer == 0) return 0;
    CN1GL3DView *view = (__bridge CN1GL3DView *)(void *) contextPeer;
    NSString *src = mslSource == JAVA_NULL ? nil : toNSString(CN1_THREAD_GET_STATE_PASS_ARG mslSource);
    return [view beginPostProcess:src bloom:bloom ? YES : NO] ? 1 : 0;
}

void com_codename1_impl_ios_IOSNative_gl3dSetPostLut___long_long(
        CN1_THREAD_STATE_MULTI_ARG JAVA_OBJECT instanceObject, JAVA_LONG contextPeer, JAVA_LONG texturePeer) {
    if (contextPeer == 0) return;
    CN1GL3DView *view = (__bridge CN1GL3DView *)(void *) contextPeer;
    view.postLut = texturePeer != 0 ? (__bridge id<MTLTexture>)(void *) texturePeer : nil;
}

void com_codename1_impl_ios_IOSNative_gl3dEndPostProcess___long_float_1ARRAY(
        CN1_THREAD_STATE_MULTI_ARG JAVA_OBJECT instanceObject, JAVA_LONG contextPeer, JAVA_OBJECT params) {
    if (contextPeer == 0) return;
    CN1GL3DView *view = (__bridge CN1GL3DView *)(void *) contextPeer;
    JAVA_ARRAY_FLOAT *p = (JAVA_ARRAY_FLOAT *)CN1_ARRAY_DATA((JAVA_ARRAY)params);
    [view endPostProcess:p];
}

#endif /* CN1_USE_METAL */

#else
// Compiled out on watchOS: this file is Metal / UIKit-only and the watch
// slice renders through the Core Graphics backend instead. The typedef keeps the
// translation unit non-empty, which ISO C requires.
typedef int cn1_cn1gl3d_unused_on_watch;
#endif // !TARGET_OS_WATCH
