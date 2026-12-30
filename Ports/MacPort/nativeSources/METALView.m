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
#import <TargetConditionals.h>
#if TARGET_OS_OSX

#import "METALView.h"
#import "CN1AppKitCompat.h"
#import "CN1MacTextInput.h"
#import "CN1Metalcompat.h"
#include <stdatomic.h>
#import <IOSurface/IOSurface.h>
#include <os/lock.h>

/// Three, not two. The window server is not asked when it has finished reading a
/// surface -- there is no such callback -- so the only safe surface to draw into
/// is one it does not currently hold. IOSurfaceIsInUse() reports exactly that,
/// and a third slot means the renderer still has somewhere to go on the frame
/// where one surface is on screen and another is still being picked up. Two
/// slots have to reuse the older one as soon as the compositor is more than a
/// frame behind, which is the tearing this whole path exists to avoid.
#define CN1_PRESENT_SURFACE_COUNT 3

#include "cn1_globals.h"

/// Orthographic projection with the origin at the top left.
///
/// Passing bottom=h and top=0 makes y=0 land at the top of the drawable, which
/// is where Codename One expects it. The alternative is a flip in the model-view
/// matrix and a compensating translate, which the OpenGL path had to do and
/// which is a permanent source of off-by-one at the edges.
static simd_float4x4 CN1MacOrtho(float left, float right, float bottom, float top,
                                 float nearZ, float farZ) {
    float ral = right + left, rsl = right - left;
    float tab = top + bottom, tsb = top - bottom;
    float fan = farZ + nearZ, fsn = farZ - nearZ;
    simd_float4x4 m;
    m.columns[0] = (simd_float4){ 2.0f / rsl, 0.0f, 0.0f, 0.0f };
    m.columns[1] = (simd_float4){ 0.0f, 2.0f / tsb, 0.0f, 0.0f };
    m.columns[2] = (simd_float4){ 0.0f, 0.0f, -2.0f / fsn, 0.0f };
    m.columns[3] = (simd_float4){ -ral / rsl, -tab / tsb, -fan / fsn, 1.0f };
    return m;
}

/// A transparent view that swallows every mouse event reaching it.
///
/// cn1InputEnabled stops THIS view dispatching input to the framework, which is
/// enough while everything is drawn by Metal. A native peer is not: a
/// BrowserComponent, a video player or a map is a real NSView under
/// peerComponentsLayer and AppKit delivers to it directly, so a modal dialog
/// left the content behind it clickable and typable. Covering the peers with a
/// view that answers hitTest: with itself is what blocks them -- the
/// application-modal session cannot, because this port begins a session and
/// never pumps it with runModalSession:.
@interface CN1InputBlockingView : NSView
@end

@implementation CN1InputBlockingView
- (NSView *)hitTest:(NSPoint)point {
    return self;
}
- (BOOL)acceptsFirstResponder {
    return NO;
}
- (void)mouseDown:(NSEvent *)event {
}
- (void)rightMouseDown:(NSEvent *)event {
}
- (void)otherMouseDown:(NSEvent *)event {
}
- (void)scrollWheel:(NSEvent *)event {
}
@end

@interface METALView ()
- (BOOL)cn1DeferNativeEdit:(void (^)(void))edit;
- (void)cn1SendEditorKeyCommand:(int)command modifiers:(int)modifiers;
- (void)cn1SendEditorKeyCommand:(int)command;
@end

/// Hardware key codes with a slot in pressedCodes. AppKit's virtual key codes
/// are all below 128; a code past the table is released by its character.
#define CN1_MAC_KEY_SLOTS 256

@implementation METALView {
    NSTrackingArea *cn1TrackingArea;
    NSMutableIndexSet *consumedKeys;
    /// The code each held key's press was delivered with, by hardware key code,
    /// so that its release is delivered with the same one. The character changes
    /// with the modifiers between down and up: a capital typed with Shift let go
    /// first went down as 'T' and came up as 't', and Display drops a release
    /// whose press it never saw, so the capital was never released.
    int pressedCodes[CN1_MAC_KEY_SLOTS];
    NSUInteger selectionAnchor;
    BOOL selectionAnchorValid;
    /// The magnify gesture's factor since it began. AppKit reports increments;
    /// pinch() wants the total, so it is accumulated across the phase.
    double cn1PinchScale;
    /// Whether a magnify gesture has been reported to the framework and not yet
    /// released, so its termination can be delivered even once input is off.
    BOOL cn1PinchActive;
    /// Covers the native peers while input is disabled; nil when it is enabled.
    NSView *cn1InputBlocker;
    /// A resize the main thread asked for that the render thread has not applied.
    ///
    /// AppKit resizes on ITS thread while the event dispatch thread may be
    /// mid-frame, and the resize replaces the very encoder and textures that
    /// frame is encoding into -- concurrent use and teardown of one Metal
    /// encoder, which is a validation failure or a crash rather than a glitch.
    /// The request is recorded here and applied by the render thread at a frame
    /// boundary, where by definition no encoder exists.
    int cn1PendingFbWidth;
    int cn1PendingFbHeight;
    BOOL cn1FbResizePending;
    /// Whether a pointer press was delivered and its release has not been.
    ///
    /// A modal opened from a press handler or a timer disables this view between
    /// the press and the release, and dropping that release left Form and Window
    /// holding a pressed component and an unfinished drag for good -- the paths
    /// that clear them are pointerReleased(). The release that closes an open
    /// press is delivered even once input is off, exactly as a magnify gesture's
    /// termination is.
    BOOL cn1PointerPressActive;
    /// Sub-pixel scroll left over from previous events.
    ///
    /// The wheel callback takes integers, and a precise trackpad delta scaled
    /// below one pixel truncated to zero -- independently per event, so slow
    /// two-finger scrolling emitted an unbounded run of zero-delta events and
    /// moved nothing at all. The remainder is carried instead, so those events
    /// accumulate into the first whole pixel and the content creeps as it should.
    double cn1WheelRemainderX;
    double cn1WheelRemainderY;
    /// The surfaces the window server composites, and the Metal textures that
    /// write into them.
    ///
    /// A small ring, not the single surface this started with and not
    /// CAMetalLayer's pool either (see makeBackingLayer). Handing the layer a
    /// surface does not wait for the window server to finish reading it, so
    /// writing the NEXT frame into the same surface can land while the previous
    /// composite is still in progress and put half of each frame on screen.
    ///
    /// Which slot a frame goes to is decided by asking IOSurfaceIsInUse() rather
    /// than by taking turns -- see presentFramebuffer. A turn order alone still
    /// wraps onto a surface the compositor is holding as soon as it falls far
    /// enough behind, because nothing in this path ever waits for it.
    IOSurfaceRef cn1PresentSurfaces[CN1_PRESENT_SURFACE_COUNT];
    id<MTLTexture> cn1PresentTextures[CN1_PRESENT_SURFACE_COUNT];
    /// Where to START looking, not the slot in use: presentFramebuffer skips any
    /// surface the window server still holds, so this only sets the search order.
    int cn1PresentIndex;

    /// Bumped whenever the surfaces are rebuilt, so a frame that was already in
    /// flight can tell that it belongs to the previous size.
    ///
    /// ATOMIC because the two sides are different threads: the bump happens on
    /// the thread that rebuilds the framebuffer, and the read happens in a Metal
    /// completion callback on the queue's own thread. A plain int there is a
    /// data race, and the callback would not be guaranteed to observe the bump.
    _Atomic int cn1PresentGeneration;

    /// Whether a blit into each surface has been submitted but not yet
    /// completed.
    ///
    /// IOSurfaceIsInUse() answers "is the compositor reading this", which is
    /// only half the question. Between committing a frame's blit and its
    /// completion handler running, the surface is not yet attached to the layer,
    /// so the compositor does not hold it and the query says false -- while the
    /// GPU still has to write it and the pending handler is still going to hand
    /// it over. Metal lets several command buffers be in flight at once, so
    /// without this the search wraps the pool and picks that surface again; the
    /// newer blit then overwrites it just as the older completion exposes it.
    ///
    /// ATOMIC because the two sides are different threads: set on the thread
    /// that paints, cleared in the completion callback on the queue's thread.
    _Atomic int cn1PresentInFlight[CN1_PRESENT_SURFACE_COUNT];

    /// Set when a frame had to be dropped because every surface was busy.
    ///
    /// Dropping alone is not enough. drawFrame ignores the result and marks the
    /// frame painted either way, so if that drop was the last frame of a burst
    /// and the application then goes idle, nothing else asks to paint and the
    /// screen keeps showing the previous frame indefinitely. This says a frame
    /// is owed, and the completion that frees a surface pays it.
    _Atomic int cn1PresentDeferred;

    /// The slot most recently handed to layer.contents, or -1 before the first.
    ///
    /// Neither of the other two tests covers it. IOSurfaceIsInUse() answers for
    /// the window server, which does not own the surface until Core Animation
    /// has handed the transaction over -- and between the assignment and that
    /// handoff it reads false. The in-flight flag is already clear by then, since
    /// the GPU finished before the handler ran. So for that window a surface the
    /// layer is about to display looks free to both tests, and a renderer fast
    /// enough to wrap the pool would draw over the frame being shown.
    ///
    /// Excluding it outright is simpler than trying to observe the handoff: the
    /// surface under the layer is never a legal target no matter who owns it,
    /// and it stops being current the moment a later frame replaces it.
    _Atomic int cn1PresentCurrent;

    /// Whether each surface is currently marked purgeable (volatile).
    ///
    /// Memory at rest. Three full-window surfaces exist so a frame always has one
    /// the window server is not reading, but once the application is idle only
    /// the surface under the layer is ever looked at again. The other two stay
    /// allocated, and each is a whole window of BGRA -- two thirds of what this
    /// path holds, counted in the process footprint for as long as the window is
    /// open. A volatile surface is not counted, and the kernel may reclaim its
    /// pages under pressure. Nothing is lost if it does: every frame blits the
    /// entire framebuffer into the surface it picks, so a surface's previous
    /// contents are never read. A surface is made non-volatile again before that
    /// blit, under cn1PresentLock, so it cannot be purged while it is written.
    BOOL cn1PresentVolatile[CN1_PRESENT_SURFACE_COUNT];

    /// Guards cn1PresentVolatile and the choice of a surface against the idle
    /// sweep that marks surfaces volatile (cn1RetireIdleSurfaces, on the main
    /// queue) and against the rebuild that releases them. Without it the sweep
    /// could mark a surface volatile between the render thread choosing it and
    /// the blit, or touch a surface the rebuild has just released. Native-side
    /// state only; held for a handful of flag reads and at most three
    /// IOSurfaceSetPurgeable calls.
    os_unfair_lock cn1PresentLock;

    /// Consecutive sweeps that found a released surface still held by the window
    /// server. Bounds the retries, so a surface that stays in use (it should not)
    /// cannot keep a timer alive forever.
    int cn1PresentSweepRetries;

    /// Whether screenTexture is currently marked purgeable, and the frame counter
    /// that decides when it may be. Both guarded by cn1PresentLock.
    ///
    /// At rest the persistent target duplicates the surface under the layer: every
    /// presented frame blits all of it there. So once a frame's GPU work completes
    /// and no newer frame has started, the texture is marked volatile and stops
    /// counting in the footprint. The next user of it -- a frame, or a readback --
    /// makes it non-volatile first (cn1ScreenTextureResidentFor:), and if the kernel
    /// did reclaim the pages, copies the surface under the layer back into it
    /// before anything reads it. The counter is what keeps a late completion from
    /// marking the texture volatile under a frame that has already begun.
    BOOL cn1ScreenVolatile;
    unsigned long long cn1ScreenFrameSeq;
    /// The counter value of the frame currently being encoded; render thread only.
    unsigned long long cn1OpenFrameSeq;
}

@synthesize commandQueue;
@synthesize commandBuffer;
@synthesize renderPassDescriptor;
@synthesize renderCommandEncoder;
@synthesize screenTexture;
@synthesize stencilTexture;
@synthesize peerComponentsLayer;
@synthesize framebufferWidth;
@synthesize framebufferHeight;
@synthesize projectionMatrix;
@synthesize cn1WindowId;
@synthesize cn1InputEnabled;
@synthesize cn1TitleBarRegions;

/// Custom setter so the peer blocker follows the flag wherever it is set from.
- (void)setCn1InputEnabled:(BOOL)enabled {
    cn1InputEnabled = enabled;
    [self cn1UpdateInputBlocker];
}

/// Adds or removes the blocker so it always sits above every peer.
- (void)cn1UpdateInputBlocker {
    if (cn1InputEnabled) {
        if (cn1InputBlocker != nil) {
            [cn1InputBlocker removeFromSuperview];
#ifndef CN1_USE_ARC
            [cn1InputBlocker release];
#endif
            cn1InputBlocker = nil;
        }
        return;
    }
    if (cn1InputBlocker == nil) {
        cn1InputBlocker = [[CN1InputBlockingView alloc] initWithFrame:self.bounds];
        cn1InputBlocker.autoresizingMask = NSViewWidthSizable | NSViewHeightSizable;
    }
    // Re-added rather than left where it is: a peer added while input was
    // already disabled would otherwise sit above the blocker and stay live.
    [cn1InputBlocker removeFromSuperview];
    [self addSubview:cn1InputBlocker positioned:NSWindowAbove relativeTo:nil];
}

// ---- view configuration -------------------------------------------------

/// A plain CALayer fed an IOSurface, NOT a CAMetalLayer.
///
/// CAMetalLayer owns a pool of drawables and will not go below two of them, and
/// each one is a full-window IOSurface -- 11.7MB at a 1024x717 Retina window. On
/// top of that the renderer needs its own persistent screenTexture, because
/// Codename One queues only what changed since the last frame and therefore has
/// to keep the previous one. So the pool was pure overhead: three full-size
/// buffers to present a single image, measured at 21.5MB of IOSurface against
/// the 11.6MB a single-surface compositor uses for the same window.
///
/// Presenting through IOSurfaces instead lets the window server composite
/// directly out of shared memory, and the renderer picks a surface the server is
/// not holding (presentFramebuffer) so the one being composited is never the one
/// being written -- a single surface let the next frame land on top of a
/// composite still in progress.
///
/// The honest cost: CN1_PRESENT_SURFACE_COUNT surfaces plus the persistent
/// screenTexture is one buffer MORE than CAMetalLayer's pool, so this no longer
/// wins on memory the way the two-surface version did. It is bought
/// deliberately. During a handoff the server can hold both the surface still on
/// screen and the one just attached, so with only two the renderer has nowhere
/// untouched to draw and has to overwrite a held surface -- which is the tearing
/// this whole path exists to prevent. The third slot is what keeps a free
/// surface available across that handoff.
///
/// Layer-hosted still: AppKit adopts this as the view's own layer and never
/// draws into it.
- (CALayer *)makeBackingLayer {
    CALayer *l = [CALayer layer];
    l.opaque = YES;
    // Top-left, matching -isFlipped, or the image lands upside down.
    l.contentsGravity = kCAGravityTopLeft;
    l.geometryFlipped = YES;
    return l;
}

- (BOOL)wantsUpdateLayer {
    return YES;
}

/// Top-left origin, matching Codename One's coordinate space. This is the single
/// highest-leverage line in the port: without it every boundary -- mouse
/// locations, tracking areas, peer frames, the text input client's rects --
/// needs its own vertical flip, and each new one is a fresh chance to get it
/// wrong.
- (BOOL)isFlipped {
    return YES;
}

- (BOOL)isOpaque {
    return YES;
}

- (BOOL)acceptsFirstResponder {
    return YES;
}

/// A click that activates the window should also reach the app, which is what a
/// Codename One user expects from a tap and is not AppKit's default.
- (BOOL)acceptsFirstMouse:(NSEvent *)event {
    return YES;
}

/// The pull trigger the projection gate needs on this platform.
///
/// isAssistiveTechnologyActive can only read VoiceOver's preference on macOS --
/// the platform publishes no running flag for Switch Control or Voice Control
/// and no notification when any of them starts. So a client that is not
/// VoiceOver got a false from that gate, AccessibilityManager.invalidate()
/// declined to schedule a projection, and the client walked an empty tree while
/// the port advertised accessibility support.
///
/// A real client asking for our children is the one signal that does not depend
/// on a flag the platform withholds, which is exactly why the UIKit views hang
/// the same call off their accessibilityElements getter. Latching here makes the
/// gate answer true from then on and the tree arrive on the next projection.
- (NSArray *)accessibilityChildren {
    extern void cn1AccessibilityNoteClientQuery(void);
    cn1AccessibilityNoteClientQuery();
    return [super accessibilityChildren];
}

- (instancetype)initWithFrame:(NSRect)frameRect {
    self = [super initWithFrame:frameRect];
    if (self) {
        // Negative means "the application's own window", which has no framework
        // window id. A secondary window overwrites this at creation.
        self.cn1WindowId = -1;
        self.cn1InputEnabled = YES;
        [self cn1SetupMetal];
    }
    return self;
}

- (void)cn1SetupMetal {
    self.wantsLayer = YES;
    self.layerContentsRedrawPolicy = NSViewLayerContentsRedrawDuringViewResize;
    // Without TopLeft the layer scales its last frame while the user drags a
    // resize, which reads as a smear rather than a redraw.
    self.layerContentsPlacement = NSViewLayerContentsPlacementTopLeft;

    // The FIRST view to get here decides the device and the command queue for
    // the whole process; every later window reuses them.
    //
    // Not a micro-optimisation. Mutable-image work commits to the queue
    // CN1Metalcompat publishes and relies on FIFO ordering against the screen
    // render, so a second window that minted its own queue and republished it
    // would leave the first window's screen render on a queue Metal orders
    // against nothing -- a mutable sampled before its writes land, which shows
    // up as a stale or torn frame rather than as an error. A texture is also
    // bound to the device that made it, so two devices cannot share one.
    id<MTLDevice> device = CN1MetalDevice();
    BOOL ownsDevice = NO;
    if (device == nil) {
        device = MTLCreateSystemDefaultDevice();
        ownsDevice = YES;
    }
    // Nothing to configure on the layer: it is a plain CALayer and the surface
    // carries the pixel format and the colour space. See makeBackingLayer.

    id<MTLCommandQueue> queue = CN1MetalCommandQueue();
    if (queue == nil) {
        queue = [device newCommandQueue];
        self.commandQueue = queue;
#ifndef CN1_USE_ARC
        [queue release];
#endif
    } else {
        self.commandQueue = queue;
    }
    // Published once, on the main thread, so CN1Metalcompat's accessors are
    // cheap static reads from the EDT and any background queue rather than a
    // dereference of this view's layer. A repeat call with the values already
    // held is a no-op, which is what every window after the first makes.
    CN1MetalSetDeviceAndCommandQueue(device, self.commandQueue);
#ifndef CN1_USE_ARC
    if (ownsDevice) {
        // MTLCreateSystemDefaultDevice returns +1; the layer and the compat
        // cache both hold their own retain by now.
        [device release];
    }
#else
    (void)ownsDevice;
#endif

    [self updateBackingSize];
}

- (void)updateBackingSize {
    CGFloat s = CN1AppKitBackingScale(self);
    NSSize sz = self.bounds.size;
    [self updateFrameBufferSize:(int)(sz.width * s) h:(int)(sz.height * s)];
}

/// Re-asked rather than cached: dragging a window between a Retina and a
/// non-Retina display changes the answer while the app is running.
- (void)viewDidChangeBackingProperties {
    [super viewDidChangeBackingProperties];
    // The shared point<->pixel global as well as this view's framebuffer. The
    // two are read by different code -- the renderer re-asks the view, while the
    // peer layout and the native pickers read the global -- so refreshing only
    // one leaves them disagreeing after the window moves to a display with a
    // different backing scale. The host resolves it against the MAIN window, so
    // a secondary view calling this cannot claim the value.
    extern void CN1MacRefreshScaleValue(void);
    CN1MacRefreshScaleValue();
    [self updateBackingSize];
}

- (void)setFrameSize:(NSSize)newSize {
    [super setFrameSize:newSize];
    [self updateBackingSize];
}

/// The first point at which a real surface can be sized correctly: the view now
/// has a window, so CN1AppKitBackingScale answers with the display's true scale
/// rather than 1. Sizing is deliberately declined before this (see
/// updateFrameBufferSize:h:), so this is what actually allocates the surface --
/// once, at the right size.
- (void)viewDidMoveToWindow {
    [super viewDidMoveToWindow];
    [self updateBackingSize];
}

// ---- framebuffer --------------------------------------------------------

/// Records a resize for the render thread to apply.
///
/// Called from AppKit's thread on a live resize, and from the framework's own
/// paths. It touches nothing the render thread is using: the textures and the
/// encoder are replaced in applyPendingFrameBufferSize, which runs at a frame
/// boundary on the thread that paints.
- (void)updateFrameBufferSize:(int)w h:(int)h {
    // No window yet means there is no real surface to make. The view's backing
    // scale is only known once it belongs to a window, so a framebuffer sized
    // before then is provisional -- allocated at 1x and thrown away the instant
    // the view joins a Retina window, which is a second full-size IOSurface for
    // nothing. Measured: 21.5MB across 12 IOSurface regions instead of 10.8MB
    // across 4.
    //
    // Declining here loses nothing. AppKit re-drives the size the moment the
    // view has a window, through viewDidMoveToWindow and
    // viewDidChangeBackingProperties, and the framework works from mock
    // dimensions until then -- it does not need a surface before the first Form
    // is shown, only a size to lay out against.
    if (self.window == nil) {
        return;
    }
    int pw = w, ph = h;
    if (pw <= 0 || ph <= 0) {
        CGFloat s = CN1AppKitBackingScale(self);
        pw = (int)(self.bounds.size.width * s);
        ph = (int)(self.bounds.size.height * s);
    }
    if (pw <= 0 || ph <= 0 || (pw == framebufferWidth && ph == framebufferHeight)) {
        return;
    }
    cn1PendingFbWidth = pw;
    cn1PendingFbHeight = ph;
    cn1FbResizePending = YES;
    // drawableSize is NOT set here, deliberately. It has to change together with
    // screenTexture and framebufferWidth/Height: setting it now would shrink the
    // next drawable while the texture and the cached dimensions are still the
    // old size, and presentFramebuffer's blit would then copy old dimensions
    // into a smaller destination -- a Metal validation failure or a crash. All
    // three move together in applyPendingFrameBufferSize.
    //
    // And the framework is WOKEN, not merely invalidated. This view is layer
    // hosted with no drawRect: or updateLayer path, so setNeedsDisplay: alone
    // reaches nothing: an idle main window resized to a new size kept its old
    // layout and its old framebuffer until some unrelated change happened to
    // paint, because applyPendingFrameBufferSize -- and the screenSizeChanged()
    // inside it -- only runs when a frame starts. Asking for a repaint is what
    // makes that frame happen; the Metal resources still change at its boundary
    // and screenSizeChanged() still runs on the thread that paints.
    [self setNeedsDisplay:YES];
    extern BOOL cn1MacRuntimeIsJavaReady(void);
    extern void repaintUI(void);
    if (cn1MacRuntimeIsJavaReady()) {
        repaintUI();
    }
}

/// Applies a recorded resize. Render thread only, at a frame boundary.
- (void)applyPendingFrameBufferSize {
    if (!cn1FbResizePending) {
        return;
    }
    cn1FbResizePending = NO;
    int pw = cn1PendingFbWidth, ph = cn1PendingFbHeight;
    if (pw <= 0 || ph <= 0 || (pw == framebufferWidth && ph == framebufferHeight)) {
        return;
    }
    // No encoder can be live here -- this runs before one is created -- but the
    // teardown is kept for the framework paths that call in mid-frame.
    if (self.renderCommandEncoder != nil) {
        CN1MetalEndFrame();
        [self.renderCommandEncoder endEncoding];
        self.renderCommandEncoder = nil;
    }
    if (self.commandBuffer != nil) {
        [self.commandBuffer commit];
        self.commandBuffer = nil;
        self.renderPassDescriptor = nil;
    }

    framebufferWidth = pw;
    framebufferHeight = ph;
    projectionMatrix = CN1MacOrtho(0.0f, (float)pw, (float)ph, 0.0f, -1.0f, 1.0f);

    // The drawable's size changes HERE, with the texture and the dimensions it
    // has to agree with, and on the thread that renders. Splitting them was what
    // let a live shrink land between setFramebuffer and presentFramebuffer and
    // blit an old-sized texture into a new, smaller drawable.
    self.layer.contentsScale = CN1AppKitBackingScale(self);

    // The surface the window server reads. Replaced rather than resized: an
    // IOSurface is fixed at its creation size. Under cn1PresentLock, so the idle
    // sweep never touches a surface while it is being released or replaced.
    os_unfair_lock_lock(&cn1PresentLock);
    for (int i = 0; i < CN1_PRESENT_SURFACE_COUNT; i++) {
        cn1PresentVolatile[i] = NO;
    }
    for (int i = 0; i < CN1_PRESENT_SURFACE_COUNT; i++) {
        if (cn1PresentTextures[i] != nil) {
            [cn1PresentTextures[i] release];
            cn1PresentTextures[i] = nil;
        }
        if (cn1PresentSurfaces[i] != NULL) {
            CFRelease(cn1PresentSurfaces[i]);
            cn1PresentSurfaces[i] = NULL;
        }
    }
    cn1PresentIndex = 0;
    for (int i = 0; i < CN1_PRESENT_SURFACE_COUNT; i++) {
        // The surfaces these referred to are gone; a leftover flag would
        // retire the new slot that inherits the index.
        atomic_store_explicit(&cn1PresentInFlight[i], 0, memory_order_release);
    }
    // The rebuild path asks for a repaint of its own, so an owed frame is
    // already covered and the flag would otherwise ask for a second one.
    atomic_store_explicit(&cn1PresentDeferred, 0, memory_order_release);
    // Nothing is under the layer any more either; the surface it named is gone.
    atomic_store_explicit(&cn1PresentCurrent, -1, memory_order_release);
    atomic_fetch_add_explicit(&cn1PresentGeneration, 1, memory_order_release);
    NSDictionary *surfaceProps = @{
        (id)kIOSurfaceWidth:           @(pw),
        (id)kIOSurfaceHeight:          @(ph),
        (id)kIOSurfaceBytesPerElement: @4,
        (id)kIOSurfacePixelFormat:     @((unsigned int)'BGRA'),
    };
    for (int i = 0; i < CN1_PRESENT_SURFACE_COUNT; i++) {
        cn1PresentSurfaces[i] = IOSurfaceCreate((CFDictionaryRef)surfaceProps);
        if (cn1PresentSurfaces[i] == NULL) {
            continue;
        }
        // sRGB, for the same reason the CAMetalLayer carried it: CoreGraphics
        // rasterises into DeviceRGB, and a surface tagged linear displays it
        // too bright.
        IOSurfaceSetValue(cn1PresentSurfaces[i], CFSTR("IOSurfaceColorSpace"), kCGColorSpaceSRGB);
        MTLTextureDescriptor *pdesc = [MTLTextureDescriptor
            texture2DDescriptorWithPixelFormat:MTLPixelFormatBGRA8Unorm
            width:pw height:ph mipmapped:NO];
        pdesc.usage = MTLTextureUsageRenderTarget | MTLTextureUsageShaderRead;
        pdesc.storageMode = MTLStorageModeShared;
        cn1PresentTextures[i] = [CN1MetalDevice() newTextureWithDescriptor:pdesc
                                                                iosurface:cn1PresentSurfaces[i]
                                                                    plane:0];
    }
    if (cn1PresentSurfaces[0] != NULL && self.layer.contents == nil) {
        // The first one, so there is something to show before a frame is drawn.
        // Every later frame re-points the layer at whichever surface it just
        // filled, which is also what marks the layer dirty.
        //
        // Only when the layer shows nothing yet. On a resize the layer still holds
        // the last frame (Core Animation retains the surface it shows, so releasing
        // ours above does not free it), and re-pointing it at a new surface nobody
        // has drawn into blanked the whole window on every step of a live resize --
        // the flicker. The old frame stays up, top-left placed, until the first
        // frame at the new size replaces it.
        [CATransaction begin];
        [CATransaction setDisableActions:YES];
        self.layer.contents = (id)cn1PresentSurfaces[0];
        [CATransaction commit];
        atomic_store_explicit(&cn1PresentCurrent, 0, memory_order_release);
    }
    os_unfair_lock_unlock(&cn1PresentLock);

    // The persistent target. Codename One only queues the operations that
    // changed since the previous frame, so it has to survive between them; a
    // Metal drawable does not, being cleared on acquire.
    MTLTextureDescriptor *desc = [MTLTextureDescriptor
        texture2DDescriptorWithPixelFormat:MTLPixelFormatBGRA8Unorm
        width:pw height:ph mipmapped:NO];
    desc.usage = MTLTextureUsageRenderTarget | MTLTextureUsageShaderRead;
    desc.storageMode = MTLStorageModePrivate;
    id<MTLTexture> newScreen = [CN1MetalDevice() newTextureWithDescriptor:desc];
    os_unfair_lock_lock(&cn1PresentLock);
    self.screenTexture = newScreen;
    cn1ScreenVolatile = NO;
    // A new texture is a new frame sequence: a command buffer from before the rebuild
    // can complete after it, and its frameSeq must not match, or its handler marks THIS
    // texture volatile while its clear or first resized frame is still using it.
    ++cn1ScreenFrameSeq;
    os_unfair_lock_unlock(&cn1PresentLock);
#ifndef CN1_USE_ARC
    [newScreen release];
#endif

    // Private storage comes back uninitialised, and the first frame loads
    // rather than clears, so anything not yet drawn would sample garbage.
    id<MTLCommandBuffer> clearCb = [self.commandQueue commandBuffer];
    MTLRenderPassDescriptor *clearPass = [MTLRenderPassDescriptor renderPassDescriptor];
    clearPass.colorAttachments[0].texture = self.screenTexture;
    clearPass.colorAttachments[0].loadAction = MTLLoadActionClear;
    clearPass.colorAttachments[0].storeAction = MTLStoreActionStore;
    clearPass.colorAttachments[0].clearColor = MTLClearColorMake(0.0, 0.0, 0.0, 1.0);
    id<MTLRenderCommandEncoder> clearEnc =
        [clearCb renderCommandEncoderWithDescriptor:clearPass];
    [clearEnc endEncoding];
    [clearCb commit];

    // Every pipeline in the cache declares a Stencil8 stencil format for
    // polygon clipping, and Metal aborts if a pass binds one without a matching
    // attachment -- so this exists whether or not the frame actually clips.
    MTLTextureDescriptor *stencilDesc = [MTLTextureDescriptor
        texture2DDescriptorWithPixelFormat:MTLPixelFormatStencil8
        width:pw height:ph mipmapped:NO];
    stencilDesc.usage = MTLTextureUsageRenderTarget;
    stencilDesc.storageMode = MTLStorageModePrivate;
    // Memoryless where the GPU can: the stencil is cleared at the start of every
    // pass and never stored (createRenderPassDescriptor), so on an Apple GPU it can
    // live in tile memory alone and needs no allocation -- a full window of
    // Stencil8 less at rest. Private elsewhere, where memoryless does not exist.
    if (@available(macOS 11.0, *)) {
        if ([CN1MetalDevice() supportsFamily:MTLGPUFamilyApple1]) {
            stencilDesc.storageMode = MTLStorageModeMemoryless;
        }
    }
    id<MTLTexture> newStencil = [CN1MetalDevice() newTextureWithDescriptor:stencilDesc];
    self.stencilTexture = newStencil;
#ifndef CN1_USE_ARC
    [newStencil release];
#endif

    // The framework has to hear about it, not just the framebuffer. Resizing the
    // main NSWindow reallocated the Metal target and stopped there, so the
    // current Form kept its old bounds: laid out and repainted for a size the
    // window no longer has. Secondary windows never had this problem because
    // their delegate calls CN1MacWindowDeliverResize; window 0 has no such
    // delegate and this is its equivalent.
    //
    // The FIRST sizing is delivered too, and that is not an oversight corrected
    // later -- it is required. The framework no longer learns the window size by
    // asking for it: a size query does not build a window any more (see
    // -displayWidth in CN1MacHost.m, where doing so blocked the event dispatch
    // thread for 56-86ms of every launch), so by the time this runs the
    // framework has already been told the DEFAULT size and laid out against it.
    // The first real size is therefore a genuine change, and skipping it left
    // the application permanently laid out for a window it does not have.
    //
    // Still skipped until Java exists, since this runs from AppKit before the
    // app's main thread has constructed anything. That costs nothing here: this
    // method only runs at a frame boundary on the thread that paints, and a
    // frame is driven by the framework, so a sizing that arrives early is
    // applied at the first frame instead -- by which point Java is ready.
    // The MAIN view only. screenSizeChanged() sets the framework's one display
    // size, so a secondary window running through here would resize the main
    // Form to the auxiliary window's dimensions. Those windows have their own
    // channel: CN1MacWindowRecord.windowDidResize: already sends
    // CN1MacWindowDeliverResize for them, which is per window by construction.
    // cn1WindowId is -1 for the host's view and >= 0 for every created window,
    // the same test the pointer and key paths use.
    extern void screenSizeChanged(int width, int height);
    extern BOOL cn1MacRuntimeIsJavaReady(void);
    // Publish the size to the shared displayWidth/displayHeight globals as
    // well. They live in CodenameOne_GLViewController.m, start life at -1, and
    // every one of their assignments is inside UIKit-only code (view.bounds,
    // viewWillTransitionToSize:, didRotateFromInterfaceOrientation:) that this
    // port never reaches -- so on macOS they stayed -1 for the whole run while
    // the port kept its real size on CN1MacHost.
    //
    // Shared code reads them and cannot know that. Both readers pass them
    // straight to a flush as a RECT: gausianBlurImage flushes the screen
    // before reading a mutable image back, and Display.screenshot() drains
    // through flushBufferForReadback. A flush of 0,0,-1x-1 becomes
    // ClipRect's drawingRect, which clamps every screen op in that drain to a
    // negative-width scissor -- so the ops were not drawn late or in the wrong
    // place, they were discarded. That is the missing tiles in the blur grid
    // and the stale previous form under a capture.
    //
    // Set unconditionally and before the guards below: the value has to be
    // right from the first sizing, whereas screenSizeChanged deliberately
    // waits for a SECOND one and for Java. Main view only, for the same reason
    // screenSizeChanged is -- these globals name the one main display.
    if (self.cn1WindowId < 0) {
        extern int displayWidth;
        extern int displayHeight;
        displayWidth = pw;
        displayHeight = ph;
    }
    // The FIRST sizing is delivered: displayWidth reports a default until the
    // window exists, so the framework has laid out against that and the real
    // size IS a change it has to hear about.
    if (self.cn1WindowId < 0 && cn1MacRuntimeIsJavaReady()) {
        screenSizeChanged(pw, ph);
    }
}

- (void)createRenderPassDescriptor {
    if (self.screenTexture == nil) {
        self.renderPassDescriptor = nil;
        return;
    }
    self.renderPassDescriptor = [MTLRenderPassDescriptor renderPassDescriptor];
    MTLRenderPassColorAttachmentDescriptor *color =
        self.renderPassDescriptor.colorAttachments[0];
    color.texture = self.screenTexture;
    // Load, not clear: Codename One queues only the operations that changed, so
    // the previous frame's pixels have to still be there.
    if (clearRetainedFramebufferOnNextFrame) {
        color.loadAction = MTLLoadActionClear;
        color.clearColor = MTLClearColorMake(0.0, 0.0, 0.0, 1.0);
        clearRetainedFramebufferOnNextFrame = NO;
    } else {
        color.loadAction = MTLLoadActionLoad;
    }
    color.storeAction = MTLStoreActionStore;
    if (self.stencilTexture != nil) {
        MTLRenderPassStencilAttachmentDescriptor *stencil =
            self.renderPassDescriptor.stencilAttachment;
        stencil.texture = self.stencilTexture;
        stencil.loadAction = MTLLoadActionClear;
        stencil.storeAction = MTLStoreActionDontCare;
        stencil.clearStencil = 0;
    }
}

/// Makes screenTexture safe to read and draw into for work encoded on {@code cb},
/// restoring its contents if the kernel reclaimed them while it was volatile
/// (see cn1ScreenVolatile). Render thread, or readback, before anything touches the
/// texture on {@code cb}. Returns the frame counter value this use owns.
- (unsigned long long)cn1ScreenTextureResidentFor:(id<MTLCommandBuffer>)cb {
    BOOL lost = NO;
    id<MTLTexture> source = nil;
    id<MTLTexture> target = nil;
    os_unfair_lock_lock(&cn1PresentLock);
    unsigned long long seq = ++cn1ScreenFrameSeq;
    if (cn1ScreenVolatile && self.screenTexture != nil) {
        MTLPurgeableState old = [self.screenTexture setPurgeableState:MTLPurgeableStateNonVolatile];
        cn1ScreenVolatile = NO;
        if (old == MTLPurgeableStateEmpty) {
            lost = YES;
            target = self.screenTexture;
            // The surface under the layer holds exactly what the texture held: the
            // last presented frame copied all of it there. It is never volatile.
            int current = atomic_load_explicit(&cn1PresentCurrent, memory_order_acquire);
            if (current >= 0 && current < CN1_PRESENT_SURFACE_COUNT) {
                source = cn1PresentTextures[current];
            }
#ifndef CN1_USE_ARC
            [target retain];
            [source retain];
#endif
        }
    }
    os_unfair_lock_unlock(&cn1PresentLock);
    if (lost) {
        if (source != nil && cb != nil
                && source.width == target.width && source.height == target.height) {
            id<MTLBlitCommandEncoder> restore = [cb blitCommandEncoder];
            [restore copyFromTexture:source sourceSlice:0 sourceLevel:0
                        sourceOrigin:MTLOriginMake(0, 0, 0)
                          sourceSize:MTLSizeMake(target.width, target.height, 1)
                           toTexture:target destinationSlice:0 destinationLevel:0
                   destinationOrigin:MTLOriginMake(0, 0, 0)];
            [restore endEncoding];
        } else {
            // Nothing to copy from: clear, and let the next full repaint fill it.
            [self invalidateRetainedFramebuffer];
        }
#ifndef CN1_USE_ARC
        [target release];
        [source release];
#endif
    }
    return seq;
}

- (void)setFramebuffer {
    // Tolerates being called more than once per frame, as the UIKit backend
    // does: creating a second encoder would discard everything queued against
    // the first. Only presentFramebuffer ends and commits.
    if (self.renderCommandEncoder != nil) {
        return;
    }
    // The frame boundary, and the only place a resize may touch the textures:
    // no encoder exists yet, so nothing can be encoding into what is replaced.
    [self applyPendingFrameBufferSize];
    self.commandBuffer = [self.commandQueue commandBuffer];
    // Before the render pass loads it; see cn1ScreenVolatile.
    cn1OpenFrameSeq = [self cn1ScreenTextureResidentFor:self.commandBuffer];
    [self createRenderPassDescriptor];
    if (self.renderPassDescriptor == nil) {
        self.renderCommandEncoder = nil;
        return;
    }
    self.renderCommandEncoder =
        [self.commandBuffer renderCommandEncoderWithDescriptor:self.renderPassDescriptor];
    [self.renderCommandEncoder setViewport:(MTLViewport){
        0.0, 0.0, (double)framebufferWidth, (double)framebufferHeight, 0.0, 1.0 }];
    // Publish encoder and projection so each ExecutableOp's Metal branch finds
    // them. The global is correct here because the event dispatch thread paints
    // one window at a time.
    CN1MetalBeginFrame(self.renderCommandEncoder, projectionMatrix,
                       framebufferWidth, framebufferHeight);
}

/// Marks every surface nobody is reading volatile, so an idle window counts one
/// surface in the footprint rather than three (see cn1PresentVolatile).
///
/// Main queue only. A surface is left alone while it is under the layer, while a
/// blit into it is in flight, or while the window server still holds it; the
/// last of those clears on its own a composite later, so the sweep retries a
/// bounded number of times instead of leaving that surface resident.
- (void)cn1RetireIdleSurfaces {
    BOOL held = NO;
    os_unfair_lock_lock(&cn1PresentLock);
    int current = atomic_load_explicit(&cn1PresentCurrent, memory_order_acquire);
    for (int i = 0; i < CN1_PRESENT_SURFACE_COUNT; i++) {
        if (i == current || cn1PresentSurfaces[i] == NULL || cn1PresentVolatile[i]
                || atomic_load_explicit(&cn1PresentInFlight[i], memory_order_acquire)) {
            continue;
        }
        if (IOSurfaceIsInUse(cn1PresentSurfaces[i])) {
            held = YES;
            continue;
        }
        IOSurfaceSetPurgeable(cn1PresentSurfaces[i], kIOSurfacePurgeableVolatile, NULL);
        cn1PresentVolatile[i] = YES;
    }
    os_unfair_lock_unlock(&cn1PresentLock);
    if (held && cn1PresentSweepRetries++ < 40) {
        METALView *sweepView = self;
        dispatch_after(dispatch_time(DISPATCH_TIME_NOW, (int64_t)(NSEC_PER_SEC / 20)),
                       dispatch_get_main_queue(), ^{
            [sweepView cn1RetireIdleSurfaces];
        });
    }
}

/// Asks the framework for another frame, if one is owed.
///
/// Clears the owed flag first and only acts if it was set, so the two callers --
/// a GPU completion that freed a surface, and the timer below for when no GPU
/// work is outstanding -- cannot both ask for the same frame.
- (void)cn1PayDeferredPresent {
    // Readiness FIRST, and only then clear the flag. Clearing it and then
    // discovering there is nobody to ask would drop the frame on the floor with
    // the flag saying it had been paid, which is the failure this whole retry
    // exists to prevent. Left set, it is still owed and the next completion or
    // timer pays it.
    extern BOOL cn1MacRuntimeIsJavaReady(void);
    if (!cn1MacRuntimeIsJavaReady()) {
        return;
    }
    if (!atomic_exchange_explicit(&cn1PresentDeferred, 0, memory_order_acq_rel)) {
        return;
    }
    if (self.cn1WindowId >= 0) {
        // A secondary window has to be asked for by name. repaintUI() repaints
        // Display.getCurrent(), which is the main form -- for one of these it
        // dirties the wrong surface entirely, so the frame stays owed while the
        // flag above says it was paid. cn1WindowId is -1 for the host's view and
        // >= 0 for a created window, the same test the pointer and key paths use.
        extern void CN1MacWindowDeliverRepaint(int windowId);
        CN1MacWindowDeliverRepaint(self.cn1WindowId);
        return;
    }
    extern void repaintUI(void);
    repaintUI();
}

/// Gives up on presenting this frame, recording that one is owed and arranging
/// for it to be asked for again.
///
/// EVERY path that abandons a present goes through here. Having two of them do
/// it separately is what let the nil-texture case drift: it committed and
/// returned like the exhausted-pool case but never set the flag, so that frame
/// was simply lost -- drawFrame ignores the result and marks it painted.
- (BOOL)cn1DeferFrameAndCommit {
    atomic_store_explicit(&cn1PresentDeferred, 1, memory_order_release);
    // Who pays it back depends on why we gave up. A blit still in flight will
    // free a slot and ask from its completion; with nothing in flight, no
    // completion is coming -- the window server releases surfaces silently -- so
    // time it instead. Immediately would only spin, one display interval later
    // usually will not.
    BOOL anyInFlight = NO;
    for (int i = 0; i < CN1_PRESENT_SURFACE_COUNT; i++) {
        if (atomic_load_explicit(&cn1PresentInFlight[i], memory_order_acquire)) {
            anyInFlight = YES;
            break;
        }
    }
    if (!anyInFlight) {
        METALView *deferredView = self;
        dispatch_after(dispatch_time(DISPATCH_TIME_NOW, (int64_t)(NSEC_PER_SEC / 60)),
                       dispatch_get_main_queue(), ^{
            [deferredView cn1PayDeferredPresent];
        });
    }
    [self.commandBuffer commit];
    self.commandBuffer = nil;
    return NO;
}

- (BOOL)presentFramebuffer {
    // Whatever happens below, this frame is over (see CN1MetalFrameFinished).
    CN1MetalFrameFinished();
    if (self.renderCommandEncoder == nil) {
        self.commandBuffer = nil;
        return NO;
    }
    CN1MetalEndFrame();
    [self.renderCommandEncoder endEncoding];
    self.renderCommandEncoder = nil;
    self.renderPassDescriptor = nil;

    // Draw into a surface the window server is NOT holding, rather than trusting
    // a turn order. Alternation alone only moves the problem: nothing here waits
    // for the compositor, so if it falls more than one frame behind, the turn
    // comes back round to a surface it is still reading and half of each frame
    // lands on screen -- the exact artefact this path exists to prevent.
    //
    // IOSurfaceIsInUse() is that missing acknowledgement. Verified rather than
    // assumed: binding an MTLTexture to a surface does NOT mark it in use, a
    // surface the window server is displaying DOES report in use, and it stops
    // reporting so once the layer has moved on -- so this genuinely distinguishes
    // "still being read" from "safe to overwrite".
    //
    // The search starts at the slot after the one used last, so a surface is not
    // immediately reused while its own completion handler is still pending.
    int presentIdx = -1;
    // Choosing, reserving and making the surface non-volatile happen together
    // under the lock: see cn1PresentVolatile.
    os_unfair_lock_lock(&cn1PresentLock);
    for (int i = 0; i < CN1_PRESENT_SURFACE_COUNT; i++) {
        int candidate = (cn1PresentIndex + i) % CN1_PRESENT_SURFACE_COUNT;
        if (cn1PresentSurfaces[candidate] != NULL
                // A surface can exist with no texture: the build loop only skips
                // a slot whose IOSurfaceCreate failed, so a
                // newTextureWithDescriptor that returns nil under GPU pressure
                // leaves one behind. Selecting it meant giving up on the frame.
                && cn1PresentTextures[candidate] != nil
                && candidate != atomic_load_explicit(&cn1PresentCurrent, memory_order_acquire)
                && !atomic_load_explicit(&cn1PresentInFlight[candidate], memory_order_acquire)
                && !IOSurfaceIsInUse(cn1PresentSurfaces[candidate])) {
            presentIdx = candidate;
            break;
        }
    }
    if (presentIdx >= 0) {
        // Reserved here rather than after the blit is encoded, so the sweep cannot
        // see it as idle in between.
        atomic_store_explicit(&cn1PresentInFlight[presentIdx], 1, memory_order_release);
        if (cn1PresentVolatile[presentIdx]) {
            // Whatever the kernel did with the old pages does not matter: the blit
            // below overwrites the whole surface.
            IOSurfaceSetPurgeable(cn1PresentSurfaces[presentIdx],
                                  kIOSurfacePurgeableNonVolatile, NULL);
            cn1PresentVolatile[presentIdx] = NO;
        }
    }
    os_unfair_lock_unlock(&cn1PresentLock);
    if (presentIdx < 0) {
        // Every surface is still held. Overwriting one anyway would undo the
        // check just made, so drop the frame instead: the command buffer is
        // still committed, and screenTexture is persistent -- Codename One
        // queues only what changed, so the drawing is not lost and the next
        // present carries it. Blocking to wait is not an option either; that
        // wait was 16ms of start-up.
        //
        // This cannot starve: the window server holds the surface it is
        // DISPLAYING, so at rest exactly one of the three is in use and the
        // renderer always has somewhere to go. Reaching here at all means a
        // handoff is in flight, which resolves on its own.
        // Every surface was busy. Nothing else here may abandon a frame by
        // hand -- see cn1DeferFrameAndCommit.
        return [self cn1DeferFrameAndCommit];
    }
    cn1PresentIndex = (presentIdx + 1) % CN1_PRESENT_SURFACE_COUNT;
    id<MTLTexture> presentTexture = cn1PresentTextures[presentIdx];
    if (presentTexture == nil) {
        // Selection excludes these now, so this is belt and braces -- but it
        // gives up the same way everything else does rather than losing the
        // frame, which is what it used to do.
        atomic_store_explicit(&cn1PresentInFlight[presentIdx], 0, memory_order_release);
        return [self cn1DeferFrameAndCommit];
    }
    id<MTLBlitCommandEncoder> blit = [self.commandBuffer blitCommandEncoder];
    [blit copyFromTexture:self.screenTexture
              sourceSlice:0 sourceLevel:0
             sourceOrigin:MTLOriginMake(0, 0, 0)
               sourceSize:MTLSizeMake(framebufferWidth, framebufferHeight, 1)
                toTexture:presentTexture
         destinationSlice:0 destinationLevel:0
        destinationOrigin:MTLOriginMake(0, 0, 0)];
    [blit endEncoding];
    // Handed to the compositor from the completion handler rather than by
    // blocking here.
    //
    // The surface has to be complete before the window server may read it, which
    // presentDrawable: used to guarantee. Waiting for it on this thread does
    // guarantee it -- and cost 16ms of start-up, measured, because this thread is
    // the one the framework paints on and it cannot do anything else meanwhile.
    // The completion handler gives the same ordering for free: it runs once the
    // GPU has finished the blit, which is exactly the condition that has to hold
    // before the layer may point at the surface.
    //
    // The layer is retained by the block automatically; the surface is a CF type
    // and is not, so it is retained explicitly for the block's lifetime.
    atomic_store_explicit(&cn1PresentInFlight[presentIdx], 1, memory_order_release);
    CALayer *presentLayer = self.layer;
    IOSurfaceRef presented = cn1PresentSurfaces[presentIdx];
    CFRetain(presented);
    // The generation this frame was drawn for. A resize between the commit and
    // the completion rebuilds the surfaces at the new size, and handing the
    // layer this retained OLD one would show the previous frame stretched or
    // cropped until something newer completed -- visible flicker while dragging
    // a window edge. A superseded frame is simply dropped: the resize path has
    // already installed the new surface for the layer to show.
    // Captured by value; the block retains self until it runs, which is exactly
    // as long as the check needs it. No __weak here -- this port compiles
    // without ARC and __weak is not available.
    int frameGeneration = atomic_load_explicit(&cn1PresentGeneration, memory_order_acquire);
    METALView *presentView = self;
    const int completedIdx = presentIdx;
    const unsigned long long frameSeq = cn1OpenFrameSeq;
    [self.commandBuffer addCompletedHandler:^(id<MTLCommandBuffer> cb) {
        // One load for both decisions below, so they cannot disagree.
        int currentGeneration = atomic_load_explicit(&presentView->cn1PresentGeneration,
                                                     memory_order_acquire);
        if (currentGeneration == frameGeneration) {
            [CATransaction begin];
            [CATransaction setDisableActions:YES];
            // Re-assigned every frame: the assignment is what marks the layer
            // dirty for the next composite.
            presentLayer.contents = (id)presented;
            [CATransaction commit];
            // Reserved from here until a later frame takes its place, which is
            // what covers the window where the server does not own it yet.
            //
            // ONE slot is enough, and tracking every committed transaction would
            // not buy anything. A layer holds a single contents value rather than
            // a queue of pending ones, so when a later frame assigns over this
            // one the earlier surface is superseded before the server ever sees
            // it. That leaves an older slot in exactly two states, both already
            // covered: the server latched it, and IOSurfaceIsInUse reports it --
            // or it never did, and the surface will not be displayed at all.
            //
            // The pairing is what makes that safe. contents and this reservation
            // are assigned together here, and the in-flight flag is only cleared
            // afterwards, so the slot the layer points at is protected by one or
            // the other at every instant -- including the gap between these two
            // stores, where the slot is still marked in flight.
            atomic_store_explicit(&presentView->cn1PresentCurrent, completedIdx,
                                  memory_order_release);
        }
        // Only while this is still the generation that set it. A resize
        // rebuilds the surfaces and zeroes every flag, so by the time an older
        // frame lands, the slot with this index is a DIFFERENT surface that a
        // newer frame may already have claimed -- clearing it then would
        // advertise a surface whose own blit is still in flight, which is the
        // reuse this flag exists to stop. Nothing leaks by skipping it: the
        // rebuild already cleared what this frame set.
        if (currentGeneration == frameGeneration) {
            atomic_store_explicit(&presentView->cn1PresentInFlight[completedIdx], 0,
                                  memory_order_release);
            // The persistent target duplicates what this frame just put under the
            // layer. Unless a newer frame (or a readback) has started using it since,
            // it may stop counting in the footprint; see cn1ScreenVolatile.
            os_unfair_lock_lock(&presentView->cn1PresentLock);
            if (presentView->cn1ScreenFrameSeq == frameSeq && !presentView->cn1ScreenVolatile
                    && presentView.screenTexture != nil) {
                [presentView.screenTexture setPurgeableState:MTLPurgeableStateVolatile];
                presentView->cn1ScreenVolatile = YES;
            }
            os_unfair_lock_unlock(&presentView->cn1PresentLock);
            // A surface just became free. If a frame was dropped because none
            // was, ask the framework to paint again -- the content of that frame
            // is still in screenTexture, but only a frame started on the thread
            // that paints may touch it, so this WAKES that thread rather than
            // re-presenting from here. Same reason updateBackingSize does it: a
            // layer-hosted view has no drawRect:, so setNeedsDisplay: alone
            // reaches nothing.
            dispatch_async(dispatch_get_main_queue(), ^{
                [presentView cn1PayDeferredPresent];
            });
            // The surface this replaced is idle now, or will be once the window
            // server lets go of it. Shortly after, not immediately: the server
            // still holds it until its next composite.
            dispatch_after(dispatch_time(DISPATCH_TIME_NOW, (int64_t)(NSEC_PER_SEC / 20)),
                           dispatch_get_main_queue(), ^{
                presentView->cn1PresentSweepRetries = 0;
                [presentView cn1RetireIdleSurfaces];
            });
        }
        CFRelease(presented);
    }];
    [self.commandBuffer commit];
    self.commandBuffer = nil;
    return YES;
}

#ifndef CN1_USE_ARC
/// Balances every retain this view holds, because nothing else did.
///
/// The class had no dealloc at all and macWindowDestroy() does not call
/// deleteFramebuffer, so disposing a secondary Window released the view object
/// and leaked everything it owned -- including the screen and stencil textures,
/// which are a full window's worth of pixels each. Open and close a few desktop
/// windows and that is tens of megabytes that never come back; do it in a loop
/// and the process runs out.
///
/// The textures go through deleteFramebuffer rather than being released here,
/// so there is one place that knows what the framebuffer consists of.
- (void)dealloc {
    [self deleteFramebuffer];
    self.commandQueue = nil;
    self.commandBuffer = nil;
    self.renderPassDescriptor = nil;
    self.renderCommandEncoder = nil;
    self.peerComponentsLayer = nil;
    self.cn1TitleBarRegions = nil;
    if (cn1TrackingArea != nil) {
        [self removeTrackingArea:cn1TrackingArea];
        [cn1TrackingArea release];
        cn1TrackingArea = nil;
    }
    if (cn1InputBlocker != nil) {
        [cn1InputBlocker removeFromSuperview];
        [cn1InputBlocker release];
        cn1InputBlocker = nil;
    }
    [consumedKeys release];
    consumedKeys = nil;
    [super dealloc];
}
#endif

- (void)deleteFramebuffer {
    os_unfair_lock_lock(&cn1PresentLock);
    self.screenTexture = nil;
    cn1ScreenVolatile = NO;
    ++cn1ScreenFrameSeq;   // see setupFramebuffer: no older frame may claim what comes next
    os_unfair_lock_unlock(&cn1PresentLock);
    self.stencilTexture = nil;
    os_unfair_lock_lock(&cn1PresentLock);
    for (int i = 0; i < CN1_PRESENT_SURFACE_COUNT; i++) {
        cn1PresentVolatile[i] = NO;
    }
    for (int i = 0; i < CN1_PRESENT_SURFACE_COUNT; i++) {
        if (cn1PresentTextures[i] != nil) {
            [cn1PresentTextures[i] release];
            cn1PresentTextures[i] = nil;
        }
        if (cn1PresentSurfaces[i] != NULL) {
            CFRelease(cn1PresentSurfaces[i]);
            cn1PresentSurfaces[i] = NULL;
        }
    }
    cn1PresentIndex = 0;
    for (int i = 0; i < CN1_PRESENT_SURFACE_COUNT; i++) {
        // The surfaces these referred to are gone; a leftover flag would
        // retire the new slot that inherits the index.
        atomic_store_explicit(&cn1PresentInFlight[i], 0, memory_order_release);
    }
    // The rebuild path asks for a repaint of its own, so an owed frame is
    // already covered and the flag would otherwise ask for a second one.
    atomic_store_explicit(&cn1PresentDeferred, 0, memory_order_release);
    // Nothing is under the layer any more either; the surface it named is gone.
    atomic_store_explicit(&cn1PresentCurrent, -1, memory_order_release);
    os_unfair_lock_unlock(&cn1PresentLock);
    framebufferWidth = 0;
    framebufferHeight = 0;
}

- (void)invalidateRetainedFramebuffer {
    retainedFramebufferInvalid = YES;
    // Cleared unconditionally on the next frame rather than waiting for a
    // repaint that covers the whole screen: a partial repaint routinely lands
    // first, loads the stale texture, and pins whatever the discarded contents
    // left behind until something dirties the region again.
    clearRetainedFramebufferOnNextFrame = YES;
}

- (void)prepareRetainedFramebufferForDrawRect:(CGRect)rect displayWidth:(int)displayWidth
                                displayHeight:(int)displayHeight {
    // Only when a clear is actually owed. A full-screen repaint is the moment
    // it is safe to take one, not a reason to: the framework queues only the
    // operations that changed, so wiping on every full repaint erases
    // everything drawn in an earlier frame that this one does not touch.
    if (!retainedFramebufferInvalid) {
        return;
    }
    // The retained target's own size, not the reported display size: the two
    // can disagree briefly while a resize settles, and consuming the
    // invalidation against the wrong one clears a target the repaint does not
    // actually cover.
    int targetWidth = framebufferWidth > 0 ? framebufferWidth : displayWidth;
    int targetHeight = framebufferHeight > 0 ? framebufferHeight : displayHeight;
    if (targetWidth <= 0 || targetHeight <= 0) {
        return;
    }
    if (rect.origin.x <= 0 && rect.origin.y <= 0
            && rect.origin.x + rect.size.width >= targetWidth
            && rect.origin.y + rect.size.height >= targetHeight) {
        clearRetainedFramebufferOnNextFrame = YES;
        retainedFramebufferInvalid = NO;
    }
}

// ---- readback -----------------------------------------------------------

- (BOOL)readbackInto:(unsigned int *)argb width:(int)w height:(int)h {
    if (argb == NULL || self.screenTexture == nil
            || w != framebufferWidth || h != framebufferHeight) {
        return NO;
    }
    // Blit into shared storage first: the screen texture is private, so the CPU
    // cannot read it directly.
    MTLTextureDescriptor *desc = [MTLTextureDescriptor
        texture2DDescriptorWithPixelFormat:MTLPixelFormatBGRA8Unorm
        width:w height:h mipmapped:NO];
    desc.usage = MTLTextureUsageShaderRead;
    desc.storageMode = MTLStorageModeShared;
    id<MTLTexture> staging = [CN1MetalDevice() newTextureWithDescriptor:desc];
    if (staging == nil) {
        return NO;
    }
    id<MTLCommandBuffer> cb = [self.commandQueue commandBuffer];
    // The texture may be volatile between frames; see cn1ScreenVolatile.
    [self cn1ScreenTextureResidentFor:cb];
    id<MTLBlitCommandEncoder> blit = [cb blitCommandEncoder];
    [blit copyFromTexture:self.screenTexture
              sourceSlice:0 sourceLevel:0
             sourceOrigin:MTLOriginMake(0, 0, 0)
               sourceSize:MTLSizeMake(w, h, 1)
                toTexture:staging
         destinationSlice:0 destinationLevel:0
        destinationOrigin:MTLOriginMake(0, 0, 0)];
    [blit endEncoding];
    [cb commit];
    [cb waitUntilCompleted];
    [staging getBytes:argb bytesPerRow:(NSUInteger)w * 4
           fromRegion:MTLRegionMake2D(0, 0, w, h) mipmapLevel:0];
#ifndef CN1_USE_ARC
    [staging release];
#endif
    return YES;
}

// ---- peer components ----------------------------------------------------

- (void)addPeerComponent:(CN1View *)view {
    if (view == nil) {
        return;
    }
    if (self.peerComponentsLayer == nil) {
        NSView *host = [[NSView alloc] initWithFrame:self.bounds];
        host.autoresizingMask = NSViewWidthSizable | NSViewHeightSizable;
        self.peerComponentsLayer = host;
        [self addSubview:host];
#ifndef CN1_USE_ARC
        [host release];
#endif
    }
    [self.peerComponentsLayer addSubview:view];
    // Keeps the blocker above whatever was just added.
    [self cn1UpdateInputBlocker];
}

// ---- input --------------------------------------------------------------

// The framework's own C bridges. Reused rather than replaced: the Java side of
// input is identical on every Apple port, and the only thing that differs is
// what produces the events -- UITouch there, NSEvent here.
extern void pointerPressed(int *x, int *y, int length);
extern void pointerDragged(int *x, int *y, int length);
extern void pointerReleased(int *x, int *y, int length);
extern void CN1MacPointerButton(int button, int mask, int modifiers);
extern void CN1MacCopyTextSelection(int windowId);
extern void CN1MacStockEditAction(int windowId, int action);
extern void CN1MacPinchBegin(void);
extern void CN1MacPinchRelease(int x, int y);
extern void pointerHoverNative(int x, int y);
extern void pointerHoverPressedNative(int x, int y);
extern void pointerHoverReleasedNative(int x, int y);
extern void keyPressedNative(int keyCode);
extern void keyReleasedNative(int keyCode);
extern void pointerWheelMovedCallback(int x, int y, int scrollX, int scrollY,
                                      int precise, int modifiers);
extern void pinchMagnifyCallback(float scale, int x, int y);
extern void rotationGestureCallback(float radians, int x, int y);

// The per-window equivalents, shared with Mac Catalyst. A secondary window's
// events carry its id so Desktop can route them without a lookup on AppKit's
// thread; the main window has no id and uses the bridges above, which is also
// what keeps the single window screenshot baselines exercising the identical
// Java path they always did.
extern void CN1MacWindowDeliverPointer(int windowId, int type, int x, int y);
extern void CN1MacWindowDeliverHover(int windowId, int type, int x, int y);
extern void CN1MacWindowDeliverWheel(int windowId, int x, int y, int scrollX, int scrollY,
                                     int precise, int modifiers);
extern void CN1MacWindowDeliverPinch(int windowId, float scale, int x, int y);
extern void CN1MacWindowDeliverRotation(int windowId, float radians, int x, int y);
extern void CN1MacWindowDeliverKey(int windowId, int keyCode, BOOL pressed);

- (CGPoint)cn1PointFromEvent:(NSEvent *)event {
    NSPoint p = [self convertPoint:event.locationInWindow fromView:nil];
    // The view is flipped, so p is already top-left based. Only the scale to
    // device pixels remains, which is what Codename One lays out in.
    CGFloat s = CN1AppKitBackingScale(self);
    return CGPointMake(p.x * s, p.y * s);
}

/// Pointer event types as Desktop.windowPointerCallback reads them.
#define CN1_POINTER_PRESSED  1
#define CN1_POINTER_RELEASED 2
#define CN1_POINTER_DRAGGED  3

- (void)cn1Deliver:(NSEvent *)event to:(void (*)(int *, int *, int))fn type:(int)type {
    // A release closing a press this view already delivered goes through even
    // with input disabled. Everything else -- a new press, a drag, anything
    // while no press is open -- stays blocked.
    BOOL closingOpenPress = type == CN1_POINTER_RELEASED && cn1PointerPressActive;
    if (!self.cn1InputEnabled && !closingOpenPress) {
        return;
    }
    if (type == CN1_POINTER_PRESSED) {
        cn1PointerPressActive = YES;
    } else if (type == CN1_POINTER_RELEASED) {
        cn1PointerPressActive = NO;
    }
    CGPoint p = [self cn1PointFromEvent:event];
    int x = (int)p.x, y = (int)p.y;
    if (self.cn1WindowId >= 0) {
        CN1MacWindowDeliverPointer(self.cn1WindowId, type, x, y);
        return;
    }
    fn(&x, &y, 1);
}

// PointerEvent constants, kept here rather than imported because the Java side
// is what defines them and this file cannot see it.
#define CN1_PE_BUTTON_PRIMARY   0
#define CN1_PE_BUTTON_SECONDARY 1
#define CN1_PE_MASK_PRIMARY     (1 << 0)
#define CN1_PE_MASK_SECONDARY   (1 << 1)
#define CN1_PE_BUTTON_MIDDLE    2
#define CN1_PE_MASK_MIDDLE      (1 << 2)
// Back and forward are first-class in PointerEvent -- BUTTON_BACK/FORWARD and
// MASK_BACK/FORWARD -- so a mouse that has them must not have them reported as
// the middle button.
#define CN1_PE_BUTTON_NONE      (-1)
#define CN1_PE_BUTTON_BACK      3
#define CN1_PE_BUTTON_FORWARD   4
#define CN1_PE_MASK_BACK        (1 << 3)
#define CN1_PE_MASK_FORWARD     (1 << 4)
#define CN1_PE_MODIFIER_SHIFT   (1 << 0)
#define CN1_PE_MODIFIER_CONTROL (1 << 1)
#define CN1_PE_MODIFIER_ALT     (1 << 2)
#define CN1_PE_MODIFIER_META    (1 << 3)

/// PointerEvent's modifier mask for a set of AppKit flags.
static int cn1ModifiersOfFlags(NSEventModifierFlags flags) {
    int m = 0;
    if (flags & NSEventModifierFlagShift)   { m |= CN1_PE_MODIFIER_SHIFT; }
    if (flags & NSEventModifierFlagControl) { m |= CN1_PE_MODIFIER_CONTROL; }
    // Option is what Alt is called on a Mac keyboard, and Command is Meta.
    if (flags & NSEventModifierFlagOption)  { m |= CN1_PE_MODIFIER_ALT; }
    if (flags & NSEventModifierFlagCommand) { m |= CN1_PE_MODIFIER_META; }
    return m;
}

/// PointerEvent's modifier mask for the keys held during this event.
static int cn1ModifiersOf(NSEvent *event) {
    return cn1ModifiersOfFlags(event.modifierFlags);
}

/// The modifier keys held right now, in PointerEvent's mask.
///
/// Display.isShiftKeyDown() and its three siblings answer from the base
/// implementation, which returns false on every port that does not track this.
/// The mask reached pointer and wheel listeners but nothing else, so an
/// application handling a key press could not tell Shift-Tab from Tab, or
/// Command-N from N, outside the native menu and text paths.
///
/// Read from the event rather than polled, and updated by flagsChanged: as well
/// as by key events: pressing Shift alone produces no keyDown at all, so without
/// that transition the state would be stale exactly while a modifier is held on
/// its own.
static int cn1CurrentModifiers = 0;

int CN1MacCurrentModifiers(void) {
    return cn1CurrentModifiers;
}

/// Re-reads the modifiers from AppKit, for the activation boundary.
///
/// The three updates above are all key-window events, and an application that
/// is not active receives none of them. Cmd-Tab away while holding Command and
/// release it in the other application and this one never sees the
/// flagsChanged: that would have cleared the bit, so the mask stayed "Command
/// held" and the next mouse-driven action read as Command-clicked until some
/// unrelated key event corrected it.
///
/// +[NSEvent modifierFlags] is the current GLOBAL state and answers whether or
/// not this application is active, which is why the boundary can be resynced
/// rather than merely cleared: a user who Cmd-Tabs back while still holding
/// Command is holding it, and zeroing the mask would be just as wrong in the
/// other direction.
void CN1MacRefreshModifiers(void) {
    cn1CurrentModifiers = cn1ModifiersOfFlags([NSEvent modifierFlags]);
}

/// The buttons currently HELD, which is what getButtonMask() answers.
///
/// Read from AppKit rather than staged from the event that triggered the call:
/// on a release the triggering button is no longer down, and reporting it as
/// held told every release listener the opposite of what had just happened.
static int cn1HeldButtonMask(void) {
    NSUInteger pressed = [NSEvent pressedMouseButtons];
    int mask = 0;
    if (pressed & (1 << 0)) { mask |= CN1_PE_MASK_PRIMARY; }
    if (pressed & (1 << 1)) { mask |= CN1_PE_MASK_SECONDARY; }
    if (pressed & (1 << 2)) { mask |= CN1_PE_MASK_MIDDLE; }
    if (pressed & (1 << 3)) { mask |= CN1_PE_MASK_BACK; }
    if (pressed & (1 << 4)) { mask |= CN1_PE_MASK_FORWARD; }
    return mask;
}

/// The Codename One button for an AppKit buttonNumber.
///
/// AppKit routes everything that is not left or right through otherMouse*, so
/// the number is the only thing that distinguishes middle from back from
/// forward. Labelling them all BUTTON_MIDDLE meant an application could not tell
/// a navigation button from a middle click and ran middle-click behaviour for
/// it. A number beyond forward has no PointerEvent equivalent, so it reports
/// BUTTON_NONE rather than claiming to be a button it is not.
static int cn1ButtonFromNumber(NSInteger buttonNumber) {
    switch (buttonNumber) {
        case 0: return CN1_PE_BUTTON_PRIMARY;
        case 1: return CN1_PE_BUTTON_SECONDARY;
        case 2: return CN1_PE_BUTTON_MIDDLE;
        case 3: return CN1_PE_BUTTON_BACK;
        case 4: return CN1_PE_BUTTON_FORWARD;
        default: return CN1_PE_BUTTON_NONE;
    }
}

- (BOOL)cn1IsTitleBarEvent:(NSEvent *)event {
    if (!self.cn1InputEnabled || self.cn1TitleBarRegions.length < 4 * sizeof(int32_t)) {
        return NO;
    }
    CGPoint p = [self cn1PointFromEvent:event];
    const int32_t *regions = self.cn1TitleBarRegions.bytes;
    NSUInteger count = self.cn1TitleBarRegions.length / (4 * sizeof(int32_t));
    for (NSUInteger i = 0; i < count; i++) {
        const int32_t *r = regions + i * 4;
        BOOL inside = p.x >= r[0] && p.y >= r[1] && p.x < r[0] + r[2] && p.y < r[1] + r[3];
        if ((i == 0 && !inside) || (i > 0 && inside)) {
            return NO;
        }
    }
    return YES;
}

- (void)mouseDown:(NSEvent *)event {
    if ([self cn1IsTitleBarEvent:event]) {
        if (event.clickCount == 2) {
            NSUserDefaults *defaults = [NSUserDefaults standardUserDefaults];
            NSString *action = [defaults stringForKey:@"AppleActionOnDoubleClick"];
            if ((action != nil && [action caseInsensitiveCompare:@"Minimize"] == NSOrderedSame)
                    || (action == nil && [defaults boolForKey:@"AppleMiniaturizeOnDoubleClick"])) {
                [self.window performMiniaturize:nil];
            } else if (action == nil || [action caseInsensitiveCompare:@"Maximize"] == NSOrderedSame
                    || [action caseInsensitiveCompare:@"Zoom"] == NSOrderedSame
                    || [action caseInsensitiveCompare:@"Fill"] == NSOrderedSame) {
                // These canvas windows use AppKit's full visible-frame standard
                // size, so native zoom also provides Fill and restores on repeat.
                [self.window performZoom:nil];
            }
        } else {
            // AppKit owns tracking, screen snapping and the final release. No
            // Java press is sent, so dragging cannot activate a document control.
            [self.window performWindowDragWithEvent:event];
        }
        return;
    }
    CN1MacPointerButton(CN1_PE_BUTTON_PRIMARY, cn1HeldButtonMask(), cn1ModifiersOf(event));
    [self cn1Deliver:event to:pointerPressed type:CN1_POINTER_PRESSED];
}

- (void)mouseDragged:(NSEvent *)event {
    CN1MacPointerButton(CN1_PE_BUTTON_PRIMARY, cn1HeldButtonMask(), cn1ModifiersOf(event));
    [self cn1Deliver:event to:pointerDragged type:CN1_POINTER_DRAGGED];
}

- (void)mouseUp:(NSEvent *)event {
    if (!cn1PointerPressActive) { return; }
    CN1MacPointerButton(CN1_PE_BUTTON_PRIMARY, cn1HeldButtonMask(), cn1ModifiersOf(event));
    [self cn1Deliver:event to:pointerReleased type:CN1_POINTER_RELEASED];
}

// Every button that is not left or right. AppKit routes them all through
// otherMouse*, so without these three a middle click produced no pointer event
// at all -- and reporting them all as the middle button, which is what this did
// first, is the same mistake one step in: buttonNumber is what tells middle from
// back from forward.
- (void)otherMouseDown:(NSEvent *)event {
    CN1MacPointerButton(cn1ButtonFromNumber(event.buttonNumber), cn1HeldButtonMask(),
                        cn1ModifiersOf(event));
    [self cn1Deliver:event to:pointerPressed type:CN1_POINTER_PRESSED];
}

- (void)otherMouseDragged:(NSEvent *)event {
    CN1MacPointerButton(cn1ButtonFromNumber(event.buttonNumber), cn1HeldButtonMask(),
                        cn1ModifiersOf(event));
    [self cn1Deliver:event to:pointerDragged type:CN1_POINTER_DRAGGED];
}

- (void)otherMouseUp:(NSEvent *)event {
    CN1MacPointerButton(cn1ButtonFromNumber(event.buttonNumber), cn1HeldButtonMask(),
                        cn1ModifiersOf(event));
    [self cn1Deliver:event to:pointerReleased type:CN1_POINTER_RELEASED];
}

// Right and middle buttons reach Codename One as ordinary pointer events,
// because its input model has one pointer. What distinguishes them is the
// metadata recorded first: without it every click read as primary, so
// PointerEvent.isSecondaryButton() was false for a right click and the
// framework's context-menu and selection logic could not tell the two apart.
// The Linux and native Windows ports set the same metadata from their own input
// handlers. A context menu, if the application wants one, still comes from
// menuForEvent: rather than from a second button here.
//
// Display.isRightMouseButtonDown() is a separate, older API that reads no
// metadata; the base implementation answers false and only JavaSE overrides it,
// so it stays false here as it does on Linux and Windows.
- (void)rightMouseDown:(NSEvent *)event {
    CN1MacPointerButton(CN1_PE_BUTTON_SECONDARY, cn1HeldButtonMask(), cn1ModifiersOf(event));
    [self cn1Deliver:event to:pointerPressed type:CN1_POINTER_PRESSED];
}

- (void)rightMouseDragged:(NSEvent *)event {
    CN1MacPointerButton(CN1_PE_BUTTON_SECONDARY, cn1HeldButtonMask(), cn1ModifiersOf(event));
    [self cn1Deliver:event to:pointerDragged type:CN1_POINTER_DRAGGED];
}

- (void)rightMouseUp:(NSEvent *)event {
    CN1MacPointerButton(CN1_PE_BUTTON_SECONDARY, cn1HeldButtonMask(), cn1ModifiersOf(event));
    [self cn1Deliver:event to:pointerReleased type:CN1_POINTER_RELEASED];
}

/// Asks the framework which cursor belongs at this point.
///
/// Declared here rather than called directly so the mangled name lives in one
/// place: ParparVM encodes the whole Java signature into the symbol, and a
/// mistyped one links against nothing and fails silently.
static void cn1MacRequestCursor(int windowId, int x, int y) {
    extern void com_codename1_impl_mac_MacImplementation_macHoverCursor___int_int_int(
            CODENAME_ONE_THREAD_STATE, JAVA_INT windowId, JAVA_INT x, JAVA_INT y);
    struct ThreadLocalData *threadStateData = getThreadLocalData();
    com_codename1_impl_mac_MacImplementation_macHoverCursor___int_int_int(
            threadStateData, (JAVA_INT)windowId, (JAVA_INT)x, (JAVA_INT)y);
}

- (void)mouseMoved:(NSEvent *)event {
    if (!self.cn1InputEnabled) {
        return;
    }
    // Staged for the hover too, not only for clicks. The metadata is sticky --
    // it is whatever the last press left behind -- so moving the mouse after a
    // right click reported a hovering SECONDARY button with that click's
    // modifiers, and before any click at all it reported TYPE_UNKNOWN with the
    // default primary button. PointerEvent documents hover as BUTTON_NONE, and
    // the mask still carries whatever is genuinely held so a drag-hover is not
    // misreported as nothing held.
    CN1MacPointerButton(CN1_PE_BUTTON_NONE, cn1HeldButtonMask(), cn1ModifiersOf(event));
    CGPoint p = [self cn1PointFromEvent:event];
    // The cursor is asked for alongside the hover, not instead of it. AppKit
    // cannot answer which component is under the pointer -- that is a walk of
    // the component tree and may only happen on the dispatch thread -- so the
    // question goes up and the answer comes back through macSetCursor.
    cn1MacRequestCursor(self.cn1WindowId < 0 ? 0 : self.cn1WindowId, (int)p.x, (int)p.y);
    if (self.cn1WindowId >= 0) {
        CN1MacWindowDeliverHover(self.cn1WindowId, CN1_POINTER_DRAGGED, (int)p.x, (int)p.y);
        return;
    }
    pointerHoverNative((int)p.x, (int)p.y);
}

/// The pointer entered the view. The tracking area below asks for this, and
/// without a handler an application overriding pointerHoverPressed() never heard
/// about a pointer arriving -- on the main form or in a secondary window.
- (void)mouseEntered:(NSEvent *)event {
    if (!self.cn1InputEnabled) {
        return;
    }
    // Staged for the hover too, not only for clicks. The metadata is sticky --
    // it is whatever the last press left behind -- so moving the mouse after a
    // right click reported a hovering SECONDARY button with that click's
    // modifiers, and before any click at all it reported TYPE_UNKNOWN with the
    // default primary button. PointerEvent documents hover as BUTTON_NONE, and
    // the mask still carries whatever is genuinely held so a drag-hover is not
    // misreported as nothing held.
    CN1MacPointerButton(CN1_PE_BUTTON_NONE, cn1HeldButtonMask(), cn1ModifiersOf(event));
    CGPoint p = [self cn1PointFromEvent:event];
    if (self.cn1WindowId >= 0) {
        CN1MacWindowDeliverHover(self.cn1WindowId, CN1_POINTER_PRESSED, (int)p.x, (int)p.y);
        return;
    }
    pointerHoverPressedNative((int)p.x, (int)p.y);
}

/// The pointer left the view, which is the other half of the hover lifecycle.
- (void)mouseExited:(NSEvent *)event {
    if (!self.cn1InputEnabled) {
        return;
    }
    // Staged for the hover too, not only for clicks. The metadata is sticky --
    // it is whatever the last press left behind -- so moving the mouse after a
    // right click reported a hovering SECONDARY button with that click's
    // modifiers, and before any click at all it reported TYPE_UNKNOWN with the
    // default primary button. PointerEvent documents hover as BUTTON_NONE, and
    // the mask still carries whatever is genuinely held so a drag-hover is not
    // misreported as nothing held.
    CN1MacPointerButton(CN1_PE_BUTTON_NONE, cn1HeldButtonMask(), cn1ModifiersOf(event));
    CGPoint p = [self cn1PointFromEvent:event];
    if (self.cn1WindowId >= 0) {
        CN1MacWindowDeliverHover(self.cn1WindowId, CN1_POINTER_RELEASED, (int)p.x, (int)p.y);
        return;
    }
    pointerHoverReleasedNative((int)p.x, (int)p.y);
}

/// mouseMoved: is not delivered without a tracking area, and the area has to be
/// rebuilt whenever the view resizes -- InVisibleRect keeps it in step.
- (void)updateTrackingAreas {
    [super updateTrackingAreas];
    if (cn1TrackingArea != nil) {
        [self removeTrackingArea:cn1TrackingArea];
#ifndef CN1_USE_ARC
        [cn1TrackingArea release];
#endif
        cn1TrackingArea = nil;
    }
    // ActiveInActiveApp, not ActiveInKeyWindow. Only one window is key, so the
    // key-window option switched hover off in every other window this
    // application has on screen: moving the pointer over a second Window updated
    // no hover state, no tooltip and no hover listener until the user clicked to
    // make it key. Every visible window of an active application should track,
    // which is what ActiveInActiveApp means.
    //
    // Input gating is unaffected: mouseMoved:, mouseEntered: and mouseExited:
    // each check cn1InputEnabled themselves, so a window a modal has disabled
    // still dispatches no hover.
    cn1TrackingArea = [[NSTrackingArea alloc]
        initWithRect:NSZeroRect
             options:NSTrackingMouseMoved | NSTrackingMouseEnteredAndExited
                     | NSTrackingActiveInActiveApp | NSTrackingInVisibleRect
               owner:self
            userInfo:nil];
    [self addTrackingArea:cn1TrackingArea];
}

- (void)scrollWheel:(NSEvent *)event {
    if (!self.cn1InputEnabled) {
        return;
    }
    CGFloat dx = event.scrollingDeltaX;
    CGFloat dy = event.scrollingDeltaY;
    if (dx == 0 && dy == 0) {
        return;
    }
    if (!event.hasPreciseScrollingDeltas) {
        // A discrete wheel reports lines where a trackpad reports points. Left
        // alike, a wheel notch scrolls about a twentieth of what the user
        // expects.
        dx *= 16;
        dy *= 16;
    }
    // isDirectionInvertedFromDevice is deliberately NOT applied. NSEvent.h is
    // explicit that scrollingDeltaX/Y "are automatically inverted ... according
    // to the user's preferences", and that the flag exists so a use which should
    // NOT respect that preference can "compensate by multiplying -1". Scrolling a
    // view is the ordinary use, not the exceptional one, so compensating here
    // inverted a second time and scrolled against every other Mac application for
    // anyone with Natural scrolling on -- which is the default.
    // Momentum arrives as further scrollWheel: events with a momentumPhase set,
    // so it is forwarded like any other delta rather than being recomputed on
    // top of what the system already sent -- doubling it is what makes a port
    // scroll twice as far as every other Mac app.
    CGFloat s = CN1AppKitBackingScale(self);
    CGPoint p = [self cn1PointFromEvent:event];
    // Forwarded from the event, not assumed. hasPreciseScrollingDeltas is the
    // same flag the delta scaling above already branches on -- reporting a
    // notched wheel as a trackpad while multiplying its delta by 16 told the
    // framework two contradictory things about one event. And the modifier mask
    // is what a wheel listener needs to implement control-wheel-to-zoom, which
    // is the gesture the richer overload exists for; dropping it meant no
    // listener on this port could ever see a held key.
    int precise = event.hasPreciseScrollingDeltas ? 1 : 0;
    int modifiers = cn1ModifiersOf(event);
    // Truncation with the remainder carried, rather than per event. trunc()
    // rather than a cast so the two directions round the same way: a cast toward
    // zero and a remainder that keeps its sign together lose nothing, while
    // rounding here would make an event and its leftover disagree.
    // Not negated: the framework's wheel delta is a drag's, positive revealing what is
    // above or to the left, and so is AppKit's scrollingDelta under the user's own
    // direction preference. Negating it scrolled every plain list backwards, and
    // ScrollSurface, which applied the delta with the opposite sign as well, hid that
    // in the document viewer, where the two errors cancelled.
    double wantX = cn1WheelRemainderX + (dx * s);
    double wantY = cn1WheelRemainderY + (dy * s);
    double sendX = trunc(wantX);
    double sendY = trunc(wantY);
    cn1WheelRemainderX = wantX - sendX;
    cn1WheelRemainderY = wantY - sendY;
    if (sendX == 0.0 && sendY == 0.0) {
        // Nothing whole yet. Swallowed rather than sent, because a zero-delta
        // wheel event is not information the framework can use and the scroll it
        // belongs to is still accumulating.
        return;
    }
    if (self.cn1WindowId >= 0) {
        CN1MacWindowDeliverWheel(self.cn1WindowId, (int)p.x, (int)p.y,
                                 (int)sendX, (int)sendY, precise, modifiers);
        return;
    }
    pointerWheelMovedCallback((int)p.x, (int)p.y, (int)sendX, (int)sendY,
                              precise, modifiers);
}

- (void)magnifyWithEvent:(NSEvent *)event {
    // Gated like the mouse, wheel and key paths. A window the modal
    // stack has declared non-interactive could still be pinched and
    // rotated, which is content the user is not supposed to be able to
    // touch -- and unlike a click there is no framework-side filter
    // behind this one.
    //
    // The END of a gesture already in flight is the exception. Showing a modal
    // mid-pinch disables this window's input, and dropping the Ended that
    // follows left the component pinching for good -- ImageViewer never gets
    // pinchReleased() and never commits the zoom the user just performed. New
    // and continuing updates stay suppressed; only the release closing an
    // already-open gesture is let through.
    BOOL terminating = event.phase == NSEventPhaseEnded
            || event.phase == NSEventPhaseCancelled;
    if (!self.cn1InputEnabled && !(terminating && cn1PinchActive)) {
        return;
    }
    CGPoint p = [self cn1PointFromEvent:event];
    // AppKit reports the increment since the LAST event. Codename One's pinch()
    // wants the factor since the gesture STARTED: ImageViewer computes
    // currentZoom * scale against the zoom it saved when the gesture began, so
    // feeding it increments left the image parked at one increment's worth of
    // zoom however far the user pinched.
    if (event.phase == NSEventPhaseBegan) {
        cn1PinchScale = 1.0;
        // Reported so the framework can keep the whole gesture on one component
        // instead of resolving it from the coordinates on every update, and so a
        // previous gesture whose end never arrived cannot strand this one.
        cn1PinchActive = YES;
        CN1MacPinchBegin();
    }
    cn1PinchScale *= (1.0 + event.magnification);
    float scale = (float)cn1PinchScale;
    if (terminating) {
        // A trackpad gesture produces no pointer events, so the two-pointer path
        // that normally ends a pinch never runs here and the component would
        // stay in its pinching state after the user's fingers left.
        cn1PinchScale = 1.0;
        cn1PinchActive = NO;
        CN1MacPinchRelease((int)p.x, (int)p.y);
        return;
    }
    if (self.cn1WindowId >= 0) {
        CN1MacWindowDeliverPinch(self.cn1WindowId, scale, (int)p.x, (int)p.y);
        return;
    }
    pinchMagnifyCallback(scale, (int)p.x, (int)p.y);
}

- (void)rotateWithEvent:(NSEvent *)event {
    // Gated like the mouse, wheel and key paths. A window the modal
    // stack has declared non-interactive could still be pinched and
    // rotated, which is content the user is not supposed to be able to
    // touch -- and unlike a click there is no framework-side filter
    // behind this one.
    if (!self.cn1InputEnabled) {
        return;
    }
    CGPoint p = [self cn1PointFromEvent:event];
    // AppKit gives degrees counter-clockwise, the callback wants radians
    // clockwise.
    float radians = (float)(-event.rotation * M_PI / 180.0);
    if (self.cn1WindowId >= 0) {
        CN1MacWindowDeliverRotation(self.cn1WindowId, radians, (int)p.x, (int)p.y);
        return;
    }
    rotationGestureCallback(radians, (int)p.x, (int)p.y);
}

/// Maps an NSEvent key to the code Codename One expects. The printable keys are
/// their own character; the rest follow the framework's negative game-action
/// convention, which is what Form's key handling matches on.
static int CN1MacKeyCode(NSEvent *event) {
    NSString *chars = event.charactersIgnoringModifiers;
    if (chars.length == 0) {
        return 0;
    }
    unichar c = [chars characterAtIndex:0];
    switch (c) {
        case NSUpArrowFunctionKey:    return -91;
        case NSDownArrowFunctionKey:  return -92;
        case NSLeftArrowFunctionKey:  return -93;
        case NSRightArrowFunctionKey: return -94;
        case NSDeleteFunctionKey:     return 127;
        case 0x7f:                    return 8;   // backspace
        case 0x0d: case 0x03:         return 10;  // return / enter
        case 0x1b:                    return 27;  // escape
        default:                      return (int)c;
    }
}

/// Hardware key codes whose press this view swallowed, so the matching release
/// can be swallowed too. Keyed on event.keyCode rather than the character,
/// because the character changes with the modifiers between down and up.
///
/// Needed because the two are gated independently in time: a press consumed by
/// an input session is followed by a release that arrives after the session has
/// ended -- pressing Return in a single-line field finishes editing, and the
/// unmatched release then reached Form.keyReleased() and fired the form's
/// default command. Gating keyUp: on the CURRENT state instead would swallow
/// the release of a key pressed before the session began.
- (NSMutableIndexSet *)cn1ConsumedKeys {
    if (consumedKeys == nil) {
        consumedKeys = [[NSMutableIndexSet alloc] init];
    }
    return consumedKeys;
}

- (void)flagsChanged:(NSEvent *)event {
    // A modifier pressed or released on its own, which produces no key event.
    cn1CurrentModifiers = cn1ModifiersOf(event);
    [super flagsChanged:event];
}

- (void)keyDown:(NSEvent *)event {
    cn1CurrentModifiers = cn1ModifiersOf(event);
    if (!self.cn1InputEnabled) {
        [[self cn1ConsumedKeys] addIndex:event.keyCode];
        return;
    }
    if (cn1OwnsSession(self, [CN1MacTextInputSession sharedSession])) {
        // Hands the key to the input context, which is what turns a keystroke
        // into insertText:, setMarkedText: or doCommandBySelector:. Doing this
        // rather than reading characters directly is what buys dead keys, CJK
        // input methods, dictation and the Emacs key bindings for free.
        [[self cn1ConsumedKeys] addIndex:event.keyCode];
        if ([self cn1DeferNativeEdit:^{
            cn1CurrentModifiers = cn1ModifiersOf(event);
            [self interpretKeyEvents:@[event]];
        }]) { return; }
        [self interpretKeyEvents:@[event]];
        return;
    }
    // This press is an ordinary one, so any claim still held on the same key is
    // stale and has to go before it can swallow this press's release.
    //
    // A claim is entered on the keyDown and cleared on the matching keyUp, and
    // the keyUp does not always come: swallow a key in a text session, switch
    // applications before letting go, and the release is delivered to whoever
    // is frontmost instead. The claim then outlived its press, and the next
    // ordinary press of that key had ITS release swallowed as the old one --
    // leaving the framework a keyPressed with no keyReleased, which is how a
    // control ends up stuck down.
    //
    // Reconciled here rather than on a focus-loss notification: this is the
    // moment the claim is provably stale, and it needs no notification to
    // arrive for that to be true.
    [[self cn1ConsumedKeys] removeIndex:event.keyCode];
    int code = CN1MacKeyCode(event);
    if (code == 0) {
        return;
    }
    if (event.keyCode < CN1_MAC_KEY_SLOTS) {
        pressedCodes[event.keyCode] = code;
    }
    if (self.cn1WindowId >= 0) {
        CN1MacWindowDeliverKey(self.cn1WindowId, code, YES);
        return;
    }
    keyPressedNative(code);
}

// ---- NSTextInputClient ---------------------------------------------------

/// Applies an edit and answers how many characters were ACTUALLY inserted, or
/// -1 when the edit was refused.
///
/// Not a BOOL: a length-limited field truncates what it accepts, and a caller
/// that places the caret using the length it asked for puts it past the end of
/// the text. The next edit then fails the range guard and every text-input
/// query sees an invalid selection.
- (NSInteger)cn1ReplaceRange:(NSRange)range withString:(NSString *)string {
    CN1MacTextInputSession *session = [CN1MacTextInputSession sharedSession];
    if (range.location == NSNotFound) {
        return -1;
    }
    if (NSMaxRange(range) > session.text.length) {
        return -1;
    }
    NSString *inserted = string != nil ? string : @"";
    // The field's maximum, enforced here because nothing after this point does.
    // TextArea.setText() RAISES maxSize to fit an over-long value instead of
    // refusing it, so one paste past the limit disables the limit permanently.
    // Truncated rather than rejected outright, which is what a Mac text field
    // does with a paste that does not fit.
    if (session.maxSize > 0) {
        NSUInteger remaining = session.text.length - range.length;
        if (remaining >= session.maxSize) {
            // Already full, and this edit adds rather than replaces.
            if (inserted.length > 0) {
                return -1;
            }
        } else if (inserted.length > session.maxSize - remaining) {
            // Cut on a character boundary, not a UTF-16 one. substringToIndex:
            // counts code units, so a limit landing inside a surrogate pair --
            // any emoji or other non-BMP character -- kept half of it and handed
            // the framework a malformed NSString, which then reads back as
            // replacement text and throws off every later caret and delete
            // offset. rangeOfComposedCharacterSequenceAtIndex: reports where the
            // character straddling the limit begins, and dropping it whole is
            // the only cut that stays inside maxSize.
            NSUInteger limit = session.maxSize - remaining;
            NSRange straddling = [inserted rangeOfComposedCharacterSequenceAtIndex:limit];
            if (straddling.location < limit) {
                limit = straddling.location;
            }
            if (limit == 0) {
                // Not even one character fits. Rejected rather than applied as an
                // empty replacement, which would silently delete whatever the
                // edit was meant to replace.
                return -1;
            }
            inserted = [inserted substringToIndex:limit];
        }
    }
    session.text = [session.text stringByReplacingCharactersInRange:range
                                                         withString:inserted];
    // Reported as the operation it is. The pure editor owns its own document and
    // cannot take a whole-text replacement; the legacy path ignores this and
    // sends the document at commit instead.
    CN1MacTextInputNotifyReplace(range, inserted);
    return (NSInteger)inserted.length;
}

/// The range an edit applies to: an explicit one if the input method gave one,
/// otherwise the marked text, otherwise the selection.
- (NSRange)cn1EffectiveRange:(NSRange)replacementRange {
    CN1MacTextInputSession *session = [CN1MacTextInputSession sharedSession];
    if (replacementRange.location != NSNotFound) {
        return replacementRange;
    }
    if (session.markedRange.location != NSNotFound) {
        return session.markedRange;
    }
    return session.selectedRange;
}

- (void)insertText:(id)string replacementRange:(NSRange)replacementRange {
    if ([self cn1DeferNativeEdit:^{ [self insertText:string replacementRange:replacementRange]; }]) { return; }
    CN1MacTextInputSession *session = [CN1MacTextInputSession sharedSession];
    if (!cn1OwnsSession(self, session)) {
        return;
    }
    [self cn1ForgetAnchor];
    NSString *inserted = [string isKindOfClass:[NSAttributedString class]]
        ? [(NSAttributedString *)string string]
        : (NSString *)string;
    if (inserted == nil) {
        return;
    }
    if (!session.multiline
            && [inserted rangeOfCharacterFromSet:
                    [NSCharacterSet newlineCharacterSet]].location != NSNotFound) {
        // A single line field takes a newline as "done", so a pasted paragraph
        // becomes one line rather than silently losing everything after the
        // first break.
        //
        // Tested against the SAME character set the normalization below uses. A
        // bare carriage return, or the Unicode line and paragraph separators an
        // input method can produce, contain no "\n" at all: the guard skipped
        // them and the separator went into a single-line TextField unchanged.
        inserted = [[inserted componentsSeparatedByCharactersInSet:
                        [NSCharacterSet newlineCharacterSet]]
                    componentsJoinedByString:@" "];
    }
    NSRange range = [self cn1EffectiveRange:replacementRange];
    NSInteger accepted = [self cn1ReplaceRange:range withString:inserted];
    if (accepted < 0) {
        return;
    }
    session.markedRange = NSMakeRange(NSNotFound, 0);
    // The ACCEPTED length, not the requested one: a length-limited field
    // truncates a paste, and counting the original left the caret past the end
    // of the text that actually landed.
    session.selectedRange = NSMakeRange(range.location + (NSUInteger)accepted, 0);
    [session commitFinished:NO];
}

- (void)setMarkedText:(id)string
        selectedRange:(NSRange)selectedRange
     replacementRange:(NSRange)replacementRange {
    if ([self cn1DeferNativeEdit:^{ [self setMarkedText:string selectedRange:selectedRange replacementRange:replacementRange]; }]) { return; }
    CN1MacTextInputSession *session = [CN1MacTextInputSession sharedSession];
    if (!cn1OwnsSession(self, session)) {
        return;
    }
    NSString *marked = [string isKindOfClass:[NSAttributedString class]]
        ? [(NSAttributedString *)string string]
        : (NSString *)string;
    if (marked == nil) {
        marked = @"";
    }
    NSRange range = [self cn1EffectiveRange:replacementRange];
    NSInteger acceptedMarked = [self cn1ReplaceRange:range withString:marked];
    if (acceptedMarked < 0) {
        return;
    }
    if ((NSUInteger)acceptedMarked < marked.length) {
        // Truncated by the field's maximum, so the composing run is only as long
        // as what landed.
        marked = [marked substringToIndex:(NSUInteger)acceptedMarked];
    }
    // The marked run is pushed into the framework's text so a composition is
    // visible as it is typed. Codename One has no way to express the system
    // underline that normally distinguishes uncommitted text, so composing
    // characters read as ordinary ones until they are committed.
    session.markedRange = marked.length > 0
        ? NSMakeRange(range.location, marked.length)
        : NSMakeRange(NSNotFound, 0);
    // Clamped to what was ACCEPTED, not to what the input method proposed. The
    // two differ whenever the field's maxSize truncated the marked run: the IME
    // reports a caret inside the composition it offered, so accepting one unit
    // of a two-unit composition with the caret at offset 2 would put
    // selectedRange past the end of the document. Every later replacement-range
    // check and text-input query is validated against the document length, so
    // they all start failing and the field stops accepting input.
    NSUInteger selStart = selectedRange.location;
    if (selStart > marked.length) {
        selStart = marked.length;
    }
    NSUInteger selLength = selectedRange.length;
    if (selStart + selLength > marked.length) {
        selLength = marked.length - selStart;
    }
    session.selectedRange = NSMakeRange(range.location + selStart, selLength);
    // The composing run, so the pure editor can render it as uncommitted. The
    // replacement above already told it what changed; this says the change is
    // still being composed. The clamped caret, for the same reason.
    CN1MacTextInputNotifyComposing(marked, (NSInteger)selStart);
    [session commitFinished:NO];
}

- (void)unmarkText {
    CN1MacTextInputSession *session = [CN1MacTextInputSession sharedSession];
    if (session.discardingSupersededComposition) {
        // This unmark belongs to a session that has already been replaced. Its
        // teardown is inside discardMarkedText right now, and the singleton
        // read here has since been rebound to a different editor -- so
        // reporting it would send tiFinishComposing, carrying the NEW session's
        // incremented edit sequence, to an editor whose own composition may
        // have only just begun, ending or corrupting it.
        //
        // cn1OwnsSession does not cover this: two editors sharing a rendering
        // view produce the same owner, so that gate answers yes for both. It
        // asks which VIEW owns the session; this asks which SESSION.
        //
        // Returning is the whole handling. The teardown is already performing
        // the discard, so re-entering it here would only come straight back.
        return;
    }
    if ([self cn1DeferNativeEdit:^{ [self unmarkText]; }]) { return; }
    CN1MacTextInputNotifyFinishComposing();
    session.markedRange = NSMakeRange(NSNotFound, 0);
    [[NSTextInputContext currentInputContext] discardMarkedText];
}

- (NSRange)selectedRange {
    return [CN1MacTextInputSession sharedSession].selectedRange;
}

- (NSRange)markedRange {
    return [CN1MacTextInputSession sharedSession].markedRange;
}

- (BOOL)hasMarkedText {
    return [CN1MacTextInputSession sharedSession].markedRange.location != NSNotFound;
}

- (NSAttributedString *)attributedSubstringForProposedRange:(NSRange)range
                                                actualRange:(NSRangePointer)actualRange {
    NSString *text = [CN1MacTextInputSession sharedSession].text;
    NSRange clamped = NSIntersectionRange(range, NSMakeRange(0, text.length));
    if (actualRange != NULL) {
        *actualRange = clamped;
    }
    if (clamped.length == 0) {
        return nil;
    }
    NSAttributedString *result =
        [[NSAttributedString alloc] initWithString:[text substringWithRange:clamped]];
    // AppKit does not take ownership of what this returns, and an input method
    // asks for it repeatedly while composing -- so a +1 return under this
    // project's manual retain/release leaks once per query, for as long as the
    // user is typing.
#ifndef CN1_USE_ARC
    [result autorelease];
#endif
    return result;
}

- (NSArray<NSAttributedStringKey> *)validAttributesForMarkedText {
    return @[];
}

- (NSRect)firstRectForCharacterRange:(NSRange)range
                         actualRange:(NSRangePointer)actualRange {
    if (actualRange != NULL) {
        *actualRange = range;
    }
    CN1MacTextInputSession *session = [CN1MacTextInputSession sharedSession];
    CGRect caret = session.caretRect;
    CGFloat scale = CN1AppKitBackingScale(self);
    // The framework reports the caret in device pixels in its own top left
    // space; the view is flipped, so this is a scale into points and then the
    // two conversions AppKit asks for. This must end in SCREEN coordinates --
    // returning window ones puts the candidate window in the right place on a
    // single display and the wrong place on every other one, which is close to
    // impossible to notice on a development machine.
    NSRect inView = NSMakeRect(caret.origin.x / scale, caret.origin.y / scale,
                               caret.size.width / scale, caret.size.height / scale);
    NSRect inWindow = [self convertRect:inView toView:nil];
    return [self.window convertRectToScreen:inWindow];
}

- (NSUInteger)characterIndexForPoint:(NSPoint)point {
    // Used by the dictionary lookup and writing direction menus. Codename One
    // does not expose a character index for a point, and guessing one would
    // make those features point at the wrong word rather than do nothing.
    return NSNotFound;
}

#if defined(__MAC_OS_X_VERSION_MAX_ALLOWED) && __MAC_OS_X_VERSION_MAX_ALLOWED >= 140000
/// macOS 14 draws a system cursor accessory -- the input-source / Caps Lock indicator with
/// its own insertion bar -- at firstRectForCharacterRange: for any NSTextInputClient. The
/// framework paints its own blinking caret, so the system one was a second, non-blinking
/// caret standing at the click. The framework's caret is the only one.
- (NSTextCursorAccessoryPlacement)preferredTextAccessoryPlacement API_AVAILABLE(macos(14.0)) {
    return NSTextCursorAccessoryPlacementInvisible;
}
#endif

/// The end of the selection the keyboard is moving, given where the anchor is.
///
/// Not "the left edge when going left": that loses which end is fixed, so
/// reversing direction grew the selection from the other side instead of
/// contracting it. From caret 5, Shift-Left gives [4,5); Shift-Right then has to
/// come back to 5, not run on to [4,6).
static NSUInteger cn1ActiveEdge(NSRange sel, NSUInteger anchor) {
    return anchor == sel.location ? NSMaxRange(sel) : sel.location;
}

/// The offset of the first character on the line holding `at`.
- (NSUInteger)cn1LineStart:(NSUInteger)at inText:(NSString *)text {
    if (text == nil || at == 0) {
        return 0;
    }
    NSUInteger limit = MIN(at, text.length);
    NSRange before = NSMakeRange(0, limit);
    NSRange nl = [text rangeOfCharacterFromSet:[NSCharacterSet newlineCharacterSet]
                                       options:NSBackwardsSearch
                                         range:before];
    return nl.location == NSNotFound ? 0 : NSMaxRange(nl);
}

/// The offset just past the last character on the line holding `at`.
- (NSUInteger)cn1LineEnd:(NSUInteger)at inText:(NSString *)text {
    if (text == nil) {
        return 0;
    }
    NSUInteger from = MIN(at, text.length);
    NSRange rest = NSMakeRange(from, text.length - from);
    NSRange nl = [text rangeOfCharacterFromSet:[NSCharacterSet newlineCharacterSet]
                                       options:0
                                         range:rest];
    return nl.location == NSNotFound ? text.length : nl.location;
}

/// The index just past the line break beginning at `at`, treating CRLF as one.
///
/// A line break is one break to the user and two UTF-16 units on the wire, and
/// text arriving from the framework can hold either form. Stepping over a single
/// unit left the caret between the CR and the LF, where the next lookup found
/// the LF and reported an empty line -- so Down had to be pressed twice to reach
/// the next line, and once put the caret inside the break itself. CRLF is not a
/// composed character sequence as far as NSString is concerned, so nothing does
/// this on our behalf.
- (NSUInteger)cn1AfterLineBreak:(NSUInteger)at inText:(NSString *)text {
    if (text == nil || at >= text.length) {
        return text == nil ? 0 : text.length;
    }
    NSUInteger next = at + 1;
    if ([text characterAtIndex:at] == 0x000D && next < text.length
            && [text characterAtIndex:next] == 0x000A) {
        next++;
    }
    return next;
}

/// The index at which the line break ending just before `lineStart` begins.
///
/// The mirror of cn1AfterLineBreak: for Up, which walks the other way and would
/// otherwise treat the LF of a CRLF as a line of its own.
- (NSUInteger)cn1BeforeLineBreak:(NSUInteger)lineStart inText:(NSString *)text {
    if (text == nil || lineStart == 0) {
        return 0;
    }
    NSUInteger end = MIN(lineStart, text.length) - 1;
    if (end > 0 && [text characterAtIndex:end] == 0x000A
            && [text characterAtIndex:end - 1] == 0x000D) {
        end--;
    }
    return end;
}

/// Where Up or Down puts the caret: the same column on the neighbouring line,
/// clamped to that line's length.
- (NSUInteger)cn1VerticalTarget:(NSRange)sel up:(BOOL)up inText:(NSString *)text {
    if (text == nil) {
        return 0;
    }
    NSUInteger at = up ? sel.location : NSMaxRange(sel);
    NSUInteger lineStart = [self cn1LineStart:at inText:text];
    NSUInteger column = at - lineStart;
    if (up) {
        if (lineStart == 0) {
            // Already on the first line: Up goes to the very start, which is
            // what a Mac text field does rather than nothing at all.
            return 0;
        }
        NSUInteger prevEnd = [self cn1BeforeLineBreak:lineStart inText:text];
        NSUInteger prevStart = [self cn1LineStart:prevEnd inText:text];
        return MIN(prevStart + column, prevEnd);
    }
    NSUInteger lineEnd = [self cn1LineEnd:at inText:text];
    if (lineEnd >= text.length) {
        return text.length;
    }
    NSUInteger nextStart = [self cn1AfterLineBreak:lineEnd inText:text];
    NSUInteger nextEnd = [self cn1LineEnd:nextStart inText:text];
    return MIN(nextStart + column, nextEnd);
}

/// The fixed end of the selection the keyboard is building.
///
/// Remembered across keystrokes, because the range alone cannot say which end is
/// anchored: [4,5) is the same range whether the user shift-lefted from 5 or
/// shift-righted from 4, and the next keystroke has to grow from the other end
/// in each case. Forgotten whenever the selection stops matching what was
/// recorded, which is how an ordinary click or an insertion starts a fresh one.
- (NSUInteger)cn1SelectionAnchor:(NSRange)sel {
    CN1MacTextInputSession *session = [CN1MacTextInputSession sharedSession];
    if (session.pureEditor && (session.selectionAnchor == sel.location
            || session.selectionAnchor == NSMaxRange(sel))) {
        return session.selectionAnchor;
    }
    if (selectionAnchorValid
            && (selectionAnchor == sel.location || selectionAnchor == NSMaxRange(sel))) {
        return selectionAnchor;
    }
    // No usable memory: a collapsed caret anchors on itself, and a selection made
    // some other way anchors at its start, which is what AppKit does.
    return sel.location;
}

- (void)cn1RememberAnchor:(NSUInteger)anchor {
    [CN1MacTextInputSession sharedSession].selectionAnchor = anchor;
    selectionAnchor = anchor;
    selectionAnchorValid = YES;
}

/// The index one composed character before `at`.
///
/// Not `at - 1`: an emoji, a flag or a combining sequence is several UTF-16
/// units, and a caret parked inside one splits a surrogate pair the moment
/// anything is inserted or deleted there -- committing text the framework cannot
/// render. The deletion handlers already move by composed sequence; the caret
/// has to agree with them.
- (NSUInteger)cn1IndexBefore:(NSUInteger)at inText:(NSString *)text {
    if (at == 0 || text == nil || at > text.length) {
        return 0;
    }
    NSRange seq = [text rangeOfComposedCharacterSequenceAtIndex:at - 1];
    return seq.location;
}

/// The index one composed character after `at`.
- (NSUInteger)cn1IndexAfter:(NSUInteger)at inText:(NSString *)text {
    if (text == nil || at >= text.length) {
        return text == nil ? 0 : text.length;
    }
    NSRange seq = [text rangeOfComposedCharacterSequenceAtIndex:at];
    return NSMaxRange(seq);
}

/// Grows or shrinks a selection towards `to`, keeping the far edge anchored.
- (NSRange)cn1Extend:(NSRange)sel to:(NSUInteger)to anchor:(NSUInteger)anchor {
    NSUInteger lo = MIN(anchor, to);
    NSUInteger hi = MAX(anchor, to);
    return NSMakeRange(lo, hi - lo);
}

/// Anything that is not a shift-arrow ends the selection gesture, so the next
/// one starts from wherever the caret ended up rather than from a stale anchor.
- (void)cn1ForgetAnchor {
    selectionAnchorValid = NO;
}

/// Moves the caret or selection and tells the pure editor. A caret move is not
/// an edit, so it never reaches cn1ReplaceRange -- without this the editor's own
/// caret stayed where it was while the shadow moved, and the next insertion
/// landed at the wrong offset.
- (void)cn1SetSelection:(NSRange)sel {
    [CN1MacTextInputSession sharedSession].selectedRange = sel;
    CN1MacTextInputNotifySelection(sel);
}

- (void)doCommandBySelector:(SEL)selector {
    if ([self cn1DeferNativeEdit:^{ [self doCommandBySelector:selector]; }]) { return; }
    CN1MacTextInputSession *session = [CN1MacTextInputSession sharedSession];
    if (!cn1OwnsSession(self, session)) {
        [super doCommandBySelector:selector];
        return;
    }
    NSRange sel = session.selectedRange;
    NSUInteger len = session.text.length;

    if (session.pureEditor) {
        // TextInputClient owns visual lines and the direction of its selection.
        // AppKit still interprets the event first, so input methods get first refusal.
        int command = 0;
        int modifiers = 0;
        NSString *name = NSStringFromSelector(selector);
        NSString *suffix = @"AndModifySelection:";
        if ([name hasSuffix:suffix]) {
            modifiers |= 1; // TextInputClient.MOD_SHIFT
            name = [[name substringToIndex:name.length - suffix.length] stringByAppendingString:@":"];
        }
        // The session's text is what the client chose to report, which for a document is
        // the caret's paragraph alone. Whatever can leave it belongs to the client: an
        // arrow at a paragraph's end, Backspace at its start (which joins it to the one
        // before) and Command-A all did nothing here, and did nothing at all on an empty
        // line. Left and Right go there too, because which way they move depends on the
        // paragraph's direction. A deletion inside the text keeps the composed-character
        // native path below.
        BOOL hasMarked = session.markedRange.location != NSNotFound;
        if ([name isEqualToString:@"moveParagraphBackward:"]) {
            command = 3; modifiers |= 4;
        } else if ([name isEqualToString:@"moveParagraphForward:"]) {
            command = 4; modifiers |= 4;
        } else if ([name isEqualToString:@"moveToBeginningOfParagraph:"]) {
            command = 5; modifiers |= 4;
        } else if ([name isEqualToString:@"moveToEndOfParagraph:"]) {
            command = 6; modifiers |= 4;
        } else if ([name isEqualToString:@"moveWordLeft:"]) {
            command = 21; // KEY_WORD_LEFT: spatial direction
        } else if ([name isEqualToString:@"moveWordRight:"]) {
            command = 22; // KEY_WORD_RIGHT: spatial direction
        } else if ([name isEqualToString:@"moveWordBackward:"]) {
            command = 1; modifiers |= 4; // KEY_LEFT, MOD_ALT
        } else if ([name isEqualToString:@"moveWordForward:"]) {
            command = 2; modifiers |= 4; // KEY_RIGHT, MOD_ALT
        } else if ([name isEqualToString:@"moveLeft:"]) {
            command = 1; // KEY_LEFT
        } else if ([name isEqualToString:@"moveRight:"]) {
            command = 2; // KEY_RIGHT
        } else if ([name isEqualToString:@"selectAll:"]) {
            command = 15; // KEY_SELECT_ALL
        } else if ([name isEqualToString:@"deleteBackward:"] && !hasMarked && sel.length == 0 && sel.location == 0) {
            command = 9; // KEY_BACKSPACE
        } else if ([name isEqualToString:@"deleteForward:"] && !hasMarked && sel.length == 0 && sel.location >= len) {
            command = 10; // KEY_DELETE
        } else if ([name isEqualToString:@"moveUp:"]) {
            command = 3;
        } else if ([name isEqualToString:@"moveDown:"]) {
            command = 4;
        } else if ([name isEqualToString:@"moveToBeginningOfLine:"] || [name isEqualToString:@"moveToLeftEndOfLine:"]) {
            command = 5;
        } else if ([name isEqualToString:@"moveToEndOfLine:"] || [name isEqualToString:@"moveToRightEndOfLine:"]) {
            command = 6;
        } else if ([name isEqualToString:@"moveToBeginningOfDocument:"]) {
            command = 5; modifiers |= 2; // KEY_HOME, MOD_CTRL
        } else if ([name isEqualToString:@"moveToEndOfDocument:"]) {
            command = 6; modifiers |= 2; // KEY_END, MOD_CTRL
        } else if ([name isEqualToString:@"pageUp:"]) {
            command = 7;
        } else if ([name isEqualToString:@"pageDown:"]) {
            command = 8;
        } else if ([name isEqualToString:@"scrollPageUp:"]) {
            command = 19; // KEY_SCROLL_PAGE_UP: viewport only
        } else if ([name isEqualToString:@"scrollPageDown:"]) {
            command = 20; // KEY_SCROLL_PAGE_DOWN: viewport only
        } else if ([name isEqualToString:@"deleteWordBackward:"]) {
            command = 9; modifiers |= 4;
        } else if ([name isEqualToString:@"deleteWordForward:"]) {
            command = 10; modifiers |= 4;
        }
        if (command != 0) {
            [self cn1SendEditorKeyCommand:command modifiers:modifiers];
            [self cn1ForgetAnchor];
            return;
        }
    }

    if (selector == @selector(insertNewline:)) {
        if (session.multiline) {
            [self insertText:@"\n" replacementRange:NSMakeRange(NSNotFound, 0)];
        } else {
            [session commitFinished:YES];
        }
        return;
    }
    if (selector == @selector(insertTab:) || selector == @selector(insertBacktab:)) {
        BOOL forward = (selector == @selector(insertTab:));
        if (session.pureEditor && session.multiline) {
            // TextInputClient owns indentation in a multiline editor, as on
            // iOS. Do not end its session or move focus before delivering Tab.
            // Single-line fields and the legacy text path still traverse below.
            [self cn1SendEditorKeyCommand:18 modifiers:forward ? 0 : 1];
            return;
        }
        // Tab moves focus rather than inserting, which is the AppKit convention.
        //
        // The two are told apart, and traversal is asked for explicitly. Ending
        // the session and reporting an editor action was not the same thing: the
        // pure editor reads that action as 0, which is "insert a newline", so Tab
        // put a line break into the field it was supposed to leave -- and
        // Shift-Tab, arriving here as the same case, did whatever Tab did.
        [session commitFinished:YES];
        extern JAVA_VOID com_codename1_impl_mac_MacImplementation_macTraverseTextEditing___boolean(
                CODENAME_ONE_THREAD_STATE, JAVA_BOOLEAN forward);
        struct ThreadLocalData *threadStateData = getThreadLocalData();
        com_codename1_impl_mac_MacImplementation_macTraverseTextEditing___boolean(
                threadStateData, forward ? JAVA_TRUE : JAVA_FALSE);
        return;
    }
    if (selector == @selector(cancelOperation:)) {
        [session commitFinished:YES];
        return;
    }
    if (selector == @selector(deleteBackward:)) {
        if (sel.length > 0) {
            [self cn1ReplaceRange:sel withString:@""];
            [self cn1SetSelection:NSMakeRange(sel.location, 0)];
        } else if (sel.location > 0) {
            // Steps by composed character so deleting an emoji or an accented
            // letter removes the whole thing rather than half of it.
            NSRange back = [session.text rangeOfComposedCharacterSequenceAtIndex:sel.location - 1];
            [self cn1ReplaceRange:back withString:@""];
            [self cn1SetSelection:NSMakeRange(back.location, 0)];
        }
        [session commitFinished:NO];
        return;
    }
    if (selector == @selector(deleteForward:)) {
        if (sel.length > 0) {
            [self cn1ReplaceRange:sel withString:@""];
            [self cn1SetSelection:NSMakeRange(sel.location, 0)];
        } else if (sel.location < len) {
            NSRange fwd = [session.text rangeOfComposedCharacterSequenceAtIndex:sel.location];
            [self cn1ReplaceRange:fwd withString:@""];
            [self cn1SetSelection:NSMakeRange(fwd.location, 0)];
        }
        [session commitFinished:NO];
        return;
    }
    // Forgotten INSIDE the plain-movement branches, not before them. These two
    // resets ran unconditionally, so by the time a ...AndModifySelection:
    // selector was matched further down the anchor it depends on had already
    // been discarded: a second Shift-Left re-derived the anchor from the current
    // selection and collapsed it instead of extending, so holding Shift and
    // pressing an arrow twice from offset 5 gave [4,5) and then 4 rather than
    // [3,5). A plain arrow genuinely ends the selection gesture and still
    // forgets; an extending one must not.
    if (selector == @selector(moveLeft:) || selector == @selector(moveBackward:)) {
        NSUInteger at = sel.length > 0 ? sel.location
            : [self cn1IndexBefore:sel.location inText:session.text];
        [self cn1SetSelection:NSMakeRange(at, 0)];
        [self cn1ForgetAnchor];
        return;
    }
    if (selector == @selector(moveRight:) || selector == @selector(moveForward:)) {
        NSUInteger at = sel.length > 0 ? NSMaxRange(sel)
            : [self cn1IndexAfter:sel.location inText:session.text];
        [self cn1SetSelection:NSMakeRange(at, 0)];
        [self cn1ForgetAnchor];
        return;
    }
    // Shift-arrow and its line/document variants. AppKit turns them into these
    // ...AndModifySelection: selectors, and the fallback below used to swallow
    // every one -- so a keyboard user could not select text at all, in any
    // TextField or TextArea on the port.
    if (selector == @selector(moveLeftAndModifySelection:)
        || selector == @selector(moveBackwardAndModifySelection:)) {
        NSUInteger anchor = [self cn1SelectionAnchor:sel];
        NSUInteger to = [self cn1IndexBefore:cn1ActiveEdge(sel, anchor) inText:session.text];
        [self cn1SetSelection:[self cn1Extend:sel to:to anchor:anchor]];
        [self cn1RememberAnchor:anchor];
        return;
    }
    if (selector == @selector(moveRightAndModifySelection:)
        || selector == @selector(moveForwardAndModifySelection:)) {
        NSUInteger anchor = [self cn1SelectionAnchor:sel];
        NSUInteger to = [self cn1IndexAfter:cn1ActiveEdge(sel, anchor) inText:session.text];
        [self cn1SetSelection:[self cn1Extend:sel to:to anchor:anchor]];
        [self cn1RememberAnchor:anchor];
        return;
    }
    // Split from the document selectors below for the same reason the
    // unmodified line commands further down are: grouped together,
    // Shift-Home on the third line of a TextArea selected back through every
    // preceding line instead of stopping where the line starts. The bug was
    // fixed for the plain movement and left standing for the selecting
    // variant, which is the same key with Shift held.
    if (selector == @selector(moveToBeginningOfLineAndModifySelection:)
        || selector == @selector(moveToLeftEndOfLineAndModifySelection:)
        || selector == @selector(moveToBeginningOfParagraphAndModifySelection:)) {
        NSUInteger anchor = [self cn1SelectionAnchor:sel];
        NSUInteger to = [self cn1LineStart:cn1ActiveEdge(sel, anchor) inText:session.text];
        [self cn1SetSelection:[self cn1Extend:sel to:to anchor:anchor]];
        [self cn1RememberAnchor:anchor];
        return;
    }
    if (selector == @selector(moveToEndOfLineAndModifySelection:)
        || selector == @selector(moveToRightEndOfLineAndModifySelection:)
        || selector == @selector(moveToEndOfParagraphAndModifySelection:)) {
        NSUInteger anchor = [self cn1SelectionAnchor:sel];
        NSUInteger to = [self cn1LineEnd:cn1ActiveEdge(sel, anchor) inText:session.text];
        [self cn1SetSelection:[self cn1Extend:sel to:to anchor:anchor]];
        [self cn1RememberAnchor:anchor];
        return;
    }
    if (selector == @selector(moveToBeginningOfDocumentAndModifySelection:)) {
        NSUInteger anchor = [self cn1SelectionAnchor:sel];
        [self cn1SetSelection:[self cn1Extend:sel to:0 anchor:anchor]];
        [self cn1RememberAnchor:anchor];
        return;
    }
    if (selector == @selector(moveToEndOfDocumentAndModifySelection:)) {
        NSUInteger anchor = [self cn1SelectionAnchor:sel];
        [self cn1SetSelection:[self cn1Extend:sel to:len anchor:anchor]];
        [self cn1RememberAnchor:anchor];
        return;
    }
    // Line and paragraph commands stay on the line. They used to be grouped with
    // the document ones, so Home on the third line of a TextArea jumped to
    // offset 0 and End jumped to the end of the whole field -- which is a
    // different key's behaviour, not a rough approximation of this one.
    if (selector == @selector(moveToBeginningOfLine:)
        || selector == @selector(moveToLeftEndOfLine:)
        || selector == @selector(moveToBeginningOfParagraph:)) {
        [self cn1SetSelection:NSMakeRange([self cn1LineStart:sel.location
                                                     inText:session.text], 0)];
        return;
    }
    if (selector == @selector(moveToEndOfLine:)
        || selector == @selector(moveToRightEndOfLine:)
        || selector == @selector(moveToEndOfParagraph:)) {
        [self cn1SetSelection:NSMakeRange([self cn1LineEnd:NSMaxRange(sel)
                                                   inText:session.text], 0)];
        return;
    }
    if (selector == @selector(moveToBeginningOfDocument:)) {
        [self cn1SetSelection:NSMakeRange(0, 0)];
        return;
    }
    if (selector == @selector(moveToEndOfDocument:)) {
        [self cn1SetSelection:NSMakeRange(len, 0)];
        return;
    }
    // Up and Down. Swallowed entirely before this, so the caret could not move
    // between lines of a TextArea at all -- the one thing a multiline editor is
    // for. The column is taken from the current line and reapplied to the
    // neighbouring one, clamped to its length, which is what every Mac text
    // control does.
    if (selector == @selector(moveUp:) || selector == @selector(moveDown:)) {
        BOOL up = selector == @selector(moveUp:);
        [self cn1SetSelection:NSMakeRange([self cn1VerticalTarget:sel up:up
                                                           inText:session.text], 0)];
        return;
    }
    if (selector == @selector(moveUpAndModifySelection:)
        || selector == @selector(moveDownAndModifySelection:)) {
        BOOL up = selector == @selector(moveUpAndModifySelection:);
        NSUInteger anchor = [self cn1SelectionAnchor:sel];
        NSRange active = NSMakeRange(cn1ActiveEdge(sel, anchor), 0);
        NSUInteger to = [self cn1VerticalTarget:active up:up inText:session.text];
        session.selectedRange = [self cn1Extend:sel to:to anchor:anchor];
        CN1MacTextInputNotifySelection(session.selectedRange);
        [self cn1RememberAnchor:anchor];
        return;
    }
    if (selector == @selector(selectAll:)) {
        [self cn1RememberAnchor:0];
        [self cn1SetSelection:NSMakeRange(0, len)];
        return;
    }
    if (selector == @selector(deleteToEndOfLine:) || selector == @selector(deleteToEndOfParagraph:)) {
        // To the end of THIS line, not of the text. Control-K in a multiline
        // editor deleted every remaining line, because the range ran to len.
        NSRange target;
        if (sel.length > 0) {
            // A selection is what Control-K acts on when there is one, the same
            // as every other delete command here.
            target = sel;
        } else {
            NSUInteger lineEnd = [self cn1LineEnd:sel.location inText:session.text];
            if (lineEnd <= sel.location) {
                // Already at the end of the line. AppKit's own behaviour is to
                // take the newline itself, joining this line with the next --
                // the WHOLE newline, so a CRLF does not leave its LF behind as
                // an empty line.
                lineEnd = MIN([self cn1AfterLineBreak:sel.location inText:session.text], len);
            }
            target = NSMakeRange(sel.location, lineEnd - sel.location);
        }
        if (target.length == 0) {
            return;
        }
        [self cn1ReplaceRange:target withString:@""];
        [self cn1SetSelection:NSMakeRange(target.location, 0)];
        [session commitFinished:NO];
        return;
    }
    // Anything left is a binding with no meaning for a single field editor.
    // Swallowed rather than passed up, because NSResponder answers an unhandled
    // text command with a beep.
}


- (void)keyUp:(NSEvent *)event {
    cn1CurrentModifiers = cn1ModifiersOf(event);
    // Taken before anything can return, so a release that is not delivered
    // leaves nothing behind for the next one.
    int pressed = 0;
    if (event.keyCode < CN1_MAC_KEY_SLOTS) {
        pressed = pressedCodes[event.keyCode];
        pressedCodes[event.keyCode] = 0;
    }
    if ([[self cn1ConsumedKeys] containsIndex:event.keyCode]) {
        [[self cn1ConsumedKeys] removeIndex:event.keyCode];
        return;
    }
    if (!self.cn1InputEnabled) {
        return;
    }
    int code = pressed != 0 ? pressed : CN1MacKeyCode(event);
    if (code == 0) {
        return;
    }
    if (self.cn1WindowId >= 0) {
        CN1MacWindowDeliverKey(self.cn1WindowId, code, NO);
        return;
    }
    keyReleasedNative(code);
}

// ---- Edit menu -----------------------------------------------------------
//
// The menu bar's Edit items have nil targets, which is how AppKit is meant to
// work: it walks the responder chain and whoever is first responder answers.
// This view IS the first responder while a text field is being edited, and it
// answered none of them -- so the whole Edit menu and its Command-X/C/V stayed
// greyed out during text entry, on a port whose point is being a real Mac app.
//
// The edits go through the same cn1EffectiveRange/cn1ReplaceRange/commitFinished
// path insertText: uses, so the framework sees a paste exactly as it sees typing.

/// The selection, or an empty range when there is no session.
- (NSRange)cn1SelectionForEditing {
    CN1MacTextInputSession *session = [CN1MacTextInputSession sharedSession];
    // Ownership, not merely activity. The Edit menu and its shortcuts act on the
    // key window, so a window that does not own the session must not report a
    // selection out of it -- cutting from this menu would otherwise delete text
    // from a field in another window.
    if (!cn1OwnsSession(self, session)) {
        return NSMakeRange(NSNotFound, 0);
    }
    NSRange sel = session.selectedRange;
    if (sel.location == NSNotFound || NSMaxRange(sel) > session.text.length) {
        return NSMakeRange(NSNotFound, 0);
    }
    return sel;
}

/// Whether the active text session belongs to THIS view.
///
/// The session is a singleton and making another window key does not end it, so
/// a bare `active` test let every window's view claim the keystrokes and type
/// into a field owned by a different window. A view that does not own the
/// session treats keys as ordinary game and shortcut keys, which is what it
/// would do with no session at all.
static BOOL cn1OwnsSession(NSView *view, CN1MacTextInputSession *session) {
    return session != nil && session.active && session.ownerView == view;
}

/// The process-wide clipboard blocks, set through Display.setProperty.
extern BOOL CN1_blockPaste;
extern BOOL CN1_blockCut;
extern BOOL CN1_blockCopy;

/// Either door closed is a block: the global switch, or the field's own argument
/// -- but the field's only where THIS view is the one editing it.
///
/// The session is a singleton, so testing session.active alone let a protected
/// field still open in one window block Copy in another: the second window's
/// view does not own that session and its Copy is about its own selectable Label
/// or SpanLabel, which the protected field has nothing to do with. The global
/// switch keeps applying everywhere, because that is what makes it global.
static BOOL cn1SessionBlocks(NSView *view, CN1MacTextInputSession *session) {
    return session != nil && session.blockCopyPaste && cn1OwnsSession(view, session);
}

static BOOL cn1CopyBlocked(NSView *view, CN1MacTextInputSession *session) {
    return CN1_blockCopy || cn1SessionBlocks(view, session);
}

static BOOL cn1CutBlocked(NSView *view, CN1MacTextInputSession *session) {
    return CN1_blockCut || cn1SessionBlocks(view, session);
}

static BOOL cn1PasteBlocked(NSView *view, CN1MacTextInputSession *session) {
    return CN1_blockPaste || cn1SessionBlocks(view, session);
}

- (BOOL)validateUserInterfaceItem:(id<NSValidatedUserInterfaceItem>)item {
    SEL action = [item action];
    CN1MacTextInputSession *session = [CN1MacTextInputSession sharedSession];
    // Clipboard blocking, which reaches this view through two doors: the
    // process-wide flags behind Display.setProperty("blockCopyPaste") and the
    // per-field argument editStringAt carries. Neither was consulted here, so
    // Command-C, Command-X, Command-V and the Edit menu stayed live in a field
    // that had explicitly refused them -- the shortcuts go through the responder
    // chain and never touch the portable menu that was doing the blocking.
    if ((action == @selector(copy:) && cn1CopyBlocked(self, session))
            || (action == @selector(cut:) && cn1CutBlocked(self, session))
            || (action == @selector(paste:) && cn1PasteBlocked(self, session))) {
        return NO;
    }
    if (action == @selector(undo:) || action == @selector(redo:)) {
        // Offered to the pure editor, which owns an undo stack and has always
        // been able to use it: EditorView.onKeyCommand handles KEY_UNDO and
        // KEY_REDO. This port simply never forwarded them, so Command-Z and the
        // Edit menu were dead in an EditField or CodeEditor -- disabled with a
        // comment saying the editor owns its own undo, which was the reason to
        // FORWARD them rather than a reason to refuse.
        //
        // The legacy TextField path still refuses: that session really does keep
        // no undo stack, and nothing behind it would answer.
        return session.pureEditor && cn1OwnsSession(self, session);
    }
    if (action == @selector(paste:)) {
        if (!cn1OwnsSession(self, session)) {
            // no field is being edited: the application's own Paste may take it (cells
            // of a grid), see -paste:; asked of Java only when it runs, as for -copy:
            return YES;
        }
        return [[NSPasteboard generalPasteboard] canReadObjectForClasses:@[[NSString class]]
                                                                 options:nil];
    }
    if (action == @selector(selectAll:)) {
        // an empty paragraph is not an empty document: only the client knows
        return cn1OwnsSession(self, session) && (session.pureEditor || session.text.length > 0);
    }
    if ((action == @selector(cut:) || action == @selector(copy:))
            && session.pureEditor && cn1OwnsSession(self, session)) {
        // The Java editor owns the selection. Its shadow text is one paragraph, so a
        // selection across paragraphs reads as empty here, and Cut and Copy were dead
        // over exactly the selections people make most. A Cut with nothing selected
        // does nothing on the Java side.
        return YES;
    }
    if (action == @selector(cut:) && !cn1OwnsSession(self, session)) {
        // the application's own Cut (selected grid cells), see -cut:
        return YES;
    }
    if (action == @selector(cut:) || action == @selector(delete:)) {
        // Editing commands, so they need an editing session. A lightweight
        // selection is a selectable Label -- there is nothing to cut out of it.
        return [self cn1SelectionForEditing].length > 0;
    }
    if (action == @selector(copy:)) {
        if (cn1OwnsSession(self, session)) {
            return [self cn1SelectionForEditing].length > 0;
        }
        // With no session the form's own TextSelection may hold one -- a
        // selectable Label or SpanLabel, which the desktop selects by pressing
        // rather than through the portable floating Copy menu. Enabled without
        // asking whether it is empty: the answer lives in the component
        // hierarchy, which belongs to the event dispatch thread, and this is
        // AppKit's main thread asking synchronously while the menu opens. A Copy
        // that turns out to have nothing to copy does nothing, which is a great
        // deal better than a Copy that is permanently grey over selected text.
        return YES;
    }
    return [super validateUserInterfaceItem:item];
}

/// TextInputClient.KEY_UNDO and KEY_REDO, which EditorView already implements.
///
/// Action methods rather than a doCommandBySelector: case, because that is how
/// Command-Z and the Edit menu arrive: through the responder chain, to a first
/// responder that implements them. The port never did, so both were dead in an
/// EditField or CodeEditor even though the editor behind them has an undo stack.
///
/// Reported as a key COMMAND rather than an editor action: an action ends the
/// session, and undo is something done inside one.
- (BOOL)cn1DeferNativeEdit:(void (^)(void))edit {
    CN1MacTextInputSession *session = [CN1MacTextInputSession sharedSession];
    return session.pureEditor && cn1OwnsSession(self, session) && [session deferNativeEdit:edit];
}

- (void)cn1SendEditorKeyCommand:(int)command modifiers:(int)modifiers {
    CN1MacTextInputSession *session = [CN1MacTextInputSession sharedSession];
    // The Java editor owns rich paste/undo results. Hold subsequent native edits
    // until its sequenced state echo supplies the new text and selection.
    if (session.markedRange.location != NSNotFound) {
        session.markedRange = NSMakeRange(NSNotFound, 0);
        CN1MacTextInputNotifyFinishComposing();
    }
    extern JAVA_VOID com_codename1_impl_ios_IOSImplementation_tiKeyCommandWithSequence___int_int_int(
            CODENAME_ONE_THREAD_STATE, JAVA_INT cmd, JAVA_INT modifiers, JAVA_INT sequence);
    struct ThreadLocalData *threadStateData = getThreadLocalData();
    com_codename1_impl_ios_IOSImplementation_tiKeyCommandWithSequence___int_int_int(
            threadStateData, (JAVA_INT)command, (JAVA_INT)modifiers, [session beginEditorCommand]);
}

- (void)cn1SendEditorKeyCommand:(int)command {
    [self cn1SendEditorKeyCommand:command modifiers:0];
}

/// Guarded here as well as in validateUserInterfaceItem:, for the reason -copy:
/// gives immediately below: a key equivalent reaches the responder chain
/// directly and never asks whether the menu item is enabled. Validation alone
/// left Command-Z live in a window whose rendering view had become first
/// responder while the editor session belonged to a different one, and the
/// command went to the process-global session -- undoing text in a window the
/// user was not looking at.
///
/// The condition is the same one validation answers with, deliberately: two
/// spellings of "may this view undo" would eventually disagree.
- (void)cn1PerformEditorUndoRedo:(int)command {
    if ([self cn1DeferNativeEdit:^{ [self cn1PerformEditorUndoRedo:command]; }]) { return; }
    CN1MacTextInputSession *session = [CN1MacTextInputSession sharedSession];
    if (!session.pureEditor || !cn1OwnsSession(self, session)) {
        return;
    }
    [self cn1SendEditorKeyCommand:command];
}

- (void)undo:(id)sender {
    [self cn1PerformEditorUndoRedo:16];
}

- (void)redo:(id)sender {
    [self cn1PerformEditorUndoRedo:17];
}

- (void)copy:(id)sender {
    if ([self cn1DeferNativeEdit:^{ [self copy:sender]; }]) { return; }
    // Checked here as well as in validation: a key equivalent reaches the
    // responder chain directly and never asks whether the menu item is
    // enabled, so validation alone leaves Command-C working.
    if (cn1CopyBlocked(self, [CN1MacTextInputSession sharedSession])) {
        return;
    }
    if (!cn1OwnsSession(self, [CN1MacTextInputSession sharedSession])) {
        // The form's own selection, copied on the event dispatch thread where
        // the hierarchy can be walked safely. Reached when no session is running
        // AND when one belongs to another window, which is right either way:
        // this window's own selection is what its Copy should take.
        CN1MacCopyTextSelection(self.cn1WindowId);
        return;
    }
    if ([CN1MacTextInputSession sharedSession].pureEditor) {
        // The Java editor owns the selection and the rich clipboard
        // representations. Asked before the shadow's selection, which covers one
        // paragraph and so reads as empty for a selection across several.
        [self cn1SendEditorKeyCommand:12]; // TextInputClient.KEY_COPY
        return;
    }
    NSRange sel = [self cn1SelectionForEditing];
    if (sel.length == 0) {
        return;
    }
    NSPasteboard *pb = [NSPasteboard generalPasteboard];
    [pb clearContents];
    [pb writeObjects:@[[[CN1MacTextInputSession sharedSession].text
                            substringWithRange:sel]]];
}

- (void)cut:(id)sender {
    if ([self cn1DeferNativeEdit:^{ [self cut:sender]; }]) { return; }
    if (cn1CutBlocked(self, [CN1MacTextInputSession sharedSession])) {
        return;
    }
    if ([CN1MacTextInputSession sharedSession].pureEditor
            && cn1OwnsSession(self, [CN1MacTextInputSession sharedSession])) {
        // before the shadow's one-paragraph selection, as in -copy:
        [self cn1SendEditorKeyCommand:13]; // TextInputClient.KEY_CUT
        return;
    }
    if (!cn1OwnsSession(self, [CN1MacTextInputSession sharedSession])) {
        // no field is being edited: the form's own Cut command, if it has one
        CN1MacStockEditAction(self.cn1WindowId, 1);
        return;
    }
    NSRange sel = [self cn1SelectionForEditing];
    if (sel.length == 0) {
        return;
    }
    [self copy:sender];
    [self delete:sender];
}

- (void)delete:(id)sender {
    if ([self cn1DeferNativeEdit:^{ [self delete:sender]; }]) { return; }
    NSRange sel = [self cn1SelectionForEditing];
    if (sel.length == 0) {
        return;
    }
    // Only -1 is a refusal. cn1ReplaceRange: answers the number of characters
    // it ACCEPTED, and a deletion accepts none -- so testing it as a boolean
    // took the failure path on every successful delete, after the shadow text
    // had already been mutated: the legacy editor never got commitFinished:
    // and the pure editor kept a selection over characters that no longer
    // exist, which then corrupts the next edit.
    if ([self cn1ReplaceRange:sel withString:@""] < 0) {
        return;
    }
    CN1MacTextInputSession *session = [CN1MacTextInputSession sharedSession];
    session.markedRange = NSMakeRange(NSNotFound, 0);
    session.selectedRange = NSMakeRange(sel.location, 0);
    [session commitFinished:NO];
}

- (void)paste:(id)sender {
    if ([self cn1DeferNativeEdit:^{ [self paste:sender]; }]) { return; }
    CN1MacTextInputSession *session = [CN1MacTextInputSession sharedSession];
    if (cn1PasteBlocked(self, session)) {
        return;
    }
    if (!cn1OwnsSession(self, session)) {
        // no field is being edited: the form's own Paste command (cells of a grid)
        CN1MacStockEditAction(self.cn1WindowId, 2);
        return;
    }
    if (session.pureEditor) {
        [self cn1SendEditorKeyCommand:14]; // TextInputClient.KEY_PASTE
        return;
    }
    NSString *pasted = [[NSPasteboard generalPasteboard]
                            stringForType:NSPasteboardTypeString];
    if (pasted == nil) {
        return;
    }
    // Through insertText:, so a multi-line paste into a single-line field is
    // flattened the same way a typed newline is rather than being truncated.
    [self insertText:pasted replacementRange:NSMakeRange(NSNotFound, 0)];
}

- (void)selectAll:(id)sender {
    if ([self cn1DeferNativeEdit:^{ [self selectAll:sender]; }]) { return; }
    CN1MacTextInputSession *session = [CN1MacTextInputSession sharedSession];
    // Ownership, like every other Edit action. Command-A is a key equivalent and
    // arrives here directly, so testing only "a session is active" let the key
    // window select all the text of an editor running in a DIFFERENT window --
    // the one case validation never sees, because a key equivalent does not ask
    // whether the menu item is enabled.
    if (!cn1OwnsSession(self, session)) {
        return;
    }
    if (session.pureEditor) {
        // all of the client's document, not the paragraph this session holds of it
        [self cn1SendEditorKeyCommand:15]; // TextInputClient.KEY_SELECT_ALL
        [self cn1ForgetAnchor];
        return;
    }
    session.markedRange = NSMakeRange(NSNotFound, 0);
    // Through the helper, so the pure editor hears about it. Command-A and the
    // Edit menu land here directly rather than through doCommandBySelector, so
    // assigning the shadow alone left the Java editor with no selection to
    // render -- and a following Cut or Copy then acted on nothing.
    [self cn1RememberAnchor:0];
    [self cn1SetSelection:NSMakeRange(0, session.text.length)];
}

/// The cursor the framework last resolved for whatever the pointer is over.
///
/// Written from the dispatch thread through macSetCursor and read on the main
/// thread; an int assignment is atomic on every architecture this ships to, and
/// a cursor that lags a frame is invisible next to one that is simply wrong.
static int cn1MacCursor = 0;

/// Maps a Codename One cursor constant onto AppKit's.
///
/// AppKit has no wait cursor to offer -- the spinning wait is the system's to
/// show, not an application's -- and no distinct diagonal resize cursors, so
/// those fall back to the nearest thing that exists rather than to the arrow,
/// which would say "nothing here is interactive".
static NSCursor *cn1MacCursorFor(int cursor) {
    switch (cursor) {
        case 1:  return [NSCursor crosshairCursor];          // CROSSHAIR_CURSOR
        case 2:  return [NSCursor IBeamCursor];              // TEXT_CURSOR
        case 4: case 5: case 6: case 7:                      // the diagonal resizes
        case 8: case 9:                                      // N_ and S_RESIZE
            return [NSCursor resizeUpDownCursor];
        case 10: case 11:                                    // W_ and E_RESIZE
            return [NSCursor resizeLeftRightCursor];
        case 12: return [NSCursor pointingHandCursor];       // HAND_CURSOR
        case 13: return [NSCursor openHandCursor];           // MOVE_CURSOR
        default: return [NSCursor arrowCursor];              // DEFAULT_CURSOR, WAIT
    }
}

JAVA_VOID com_codename1_impl_mac_MacNative_macSetCursor___int(CODENAME_ONE_THREAD_STATE,
        JAVA_OBJECT __cn1ThisObject, JAVA_INT cursor) {
    cn1MacCursor = (int)cursor;
    dispatch_async(dispatch_get_main_queue(), ^{
        // invalidateCursorRectsForView: rather than setting the cursor here.
        // AppKit resets the cursor itself whenever the pointer crosses a
        // boundary, so a cursor set directly is overwritten moments later; the
        // rect is the thing it consults, and this asks it to consult it again.
        //
        // EVERY rendering view, not just the shared host's. A secondary Window
        // has its own METALView, and each installs a single rect over its whole
        // bounds -- so moving between two controls inside one crosses no
        // boundary AppKit would notice, and invalidating only the main host left
        // that window's cursor stale for as long as the pointer stayed in it.
        //
        // By enumeration rather than by remembering which view asked. The answer
        // arrives from the dispatch thread some time after the question, and a
        // pointer to a view held across that gap is a pointer to a view that may
        // have been closed. There are a handful of windows; this is cheap.
        for (NSWindow *window in [NSApp windows]) {
            NSView *view = window.contentView;
            if ([view isKindOfClass:[METALView class]]) {
                [window invalidateCursorRectsForView:view];
                continue;
            }
            for (NSView *child in view.subviews) {
                if ([child isKindOfClass:[METALView class]]) {
                    [window invalidateCursorRectsForView:child];
                }
            }
        }
    });
}

/// The whole surface takes whatever the framework last resolved.
///
/// This used to add an arrow over the bounds unconditionally, directly under a
/// comment promising an I-beam -- so a TextField could never show one however it
/// was configured, and the port looked like it had no editable text at all. A
/// blanket arrow is worse than no rect: it overrides what AppKit would otherwise
/// inherit.
- (void)resetCursorRects {
    [super resetCursorRects];
    [self addCursorRect:self.bounds cursor:cn1MacCursorFor(cn1MacCursor)];
}

// ---- protocol members with no AppKit meaning ----------------------------

// AppKit has no software keyboard and no UITextField delegate. These exist to
// satisfy CN1RenderingView, which the UIKit ports need them for.
- (void)keyboardDoneClicked {
}

- (void)keyboardNextClicked {
}

- (void)textFieldDidChange {
}

/// Whether the renderer draws straight to the drawable instead of accumulating
/// into a retained target.
///
/// Always no here. The UIKit backend offers it behind CN1_DIRECT_DRAWABLE, and
/// it only works because that backend pairs it with repainting the whole Form
/// every frame; this driver accumulates into a persistent screen texture, which
/// is what makes a partial flush cheap. IOSNative asks because the Java paint
/// model has to follow the renderer's choice rather than decide it, so the
/// answer has to come from the renderer that is actually running.
int cn1DirectToDrawableEnabled(void) {
    return 0;
}

// ---- materials ----------------------------------------------------------

/// The shared drawing pipeline's Codename One pixels to AppKit points factor.
/// Set by CN1MacHost when the window is built.
extern float scaleValue;


// ---------------------------------------------------------------------------
// Live-screen "Liquid Glass" material helpers. Faithful C ports of the proven
// offscreen recipe in IOSImplementation (glassMaterialInPlace, sampleBilinear,
// applyGlassOptics) so the running app produces the SAME glass as the fidelity
// tiles. The whole pipeline runs in one top-down ARGB integer buffer (no
// CIImage/CG round-trip) to avoid orientation ambiguity; glassScreenRegionX
// below ties them together against the live screenTexture.
// ---------------------------------------------------------------------------

// One separable box-blur iteration (horizontal then vertical) of the given
// radius via a sliding running-sum: O(w*h) REGARDLESS of radius, edge-clamped.
static void glassBoxBlurOnce(uint32_t *buf, uint32_t *tmp, int w, int h, int r) {
    if (r < 1) { return; }
    float norm = 1.0f / (float)(2 * r + 1);
    for (int y = 0; y < h; y++) {
        uint32_t *row = buf + (size_t)y * w;
        uint32_t *trow = tmp + (size_t)y * w;
        int sr = 0, sg = 0, sb = 0;
        for (int k = -r; k <= r; k++) {
            int xx = k < 0 ? 0 : (k >= w ? w - 1 : k);
            uint32_t p = row[xx]; sr += (p >> 16) & 0xff; sg += (p >> 8) & 0xff; sb += p & 0xff;
        }
        for (int x = 0; x < w; x++) {
            trow[x] = 0xff000000u | ((uint32_t)(int)(sr * norm + 0.5f) << 16) | ((uint32_t)(int)(sg * norm + 0.5f) << 8) | (uint32_t)(int)(sb * norm + 0.5f);
            int xo = x - r; if (xo < 0) xo = 0;
            int xi = x + r + 1; if (xi >= w) xi = w - 1;
            uint32_t po = row[xo], pi = row[xi];
            sr += (int)((pi >> 16) & 0xff) - (int)((po >> 16) & 0xff);
            sg += (int)((pi >> 8) & 0xff) - (int)((po >> 8) & 0xff);
            sb += (int)(pi & 0xff) - (int)(po & 0xff);
        }
    }
    for (int x = 0; x < w; x++) {
        int sr = 0, sg = 0, sb = 0;
        for (int k = -r; k <= r; k++) {
            int yy = k < 0 ? 0 : (k >= h ? h - 1 : k);
            uint32_t p = tmp[(size_t)yy * w + x]; sr += (p >> 16) & 0xff; sg += (p >> 8) & 0xff; sb += p & 0xff;
        }
        for (int y = 0; y < h; y++) {
            buf[(size_t)y * w + x] = 0xff000000u | ((uint32_t)(int)(sr * norm + 0.5f) << 16) | ((uint32_t)(int)(sg * norm + 0.5f) << 8) | (uint32_t)(int)(sb * norm + 0.5f);
            int yo = y - r; if (yo < 0) yo = 0;
            int yi = y + r + 1; if (yi >= h) yi = h - 1;
            uint32_t po = tmp[(size_t)yo * w + x], pi = tmp[(size_t)yi * w + x];
            sr += (int)((pi >> 16) & 0xff) - (int)((po >> 16) & 0xff);
            sg += (int)((pi >> 8) & 0xff) - (int)((po >> 8) & 0xff);
            sb += (int)(pi & 0xff) - (int)(po & 0xff);
        }
    }
}

// The two raster helpers the glass material is built from. Copied rather than
// shared because they are file-static in the UIKit backend's METALView.m, which
// this port excludes -- and they are plain integer arithmetic over a pixel
// buffer, with nothing platform-specific to diverge.


// Triple box blur ~ Gaussian of sigma ~= radius (Jarosz). RADIUS-INDEPENDENT cost
// so the large (radius ~64px) nav/tab bar glass blurs stay cheap -- a true
// Gaussian kernel here was hundreds of ms per call and timed the suite out.
// Edge-clamped, in place. Alpha assumed opaque (backdrop) and kept at 0xff.
static void glassGaussianBlur(uint32_t *buf, int w, int h, float radius) {
    if (radius < 0.75f || w <= 0 || h <= 0) { return; }
    int r = (int)(radius + 0.5f);
    if (r < 1) { r = 1; }
    uint32_t *tmp = (uint32_t *)malloc((size_t)w * (size_t)h * 4);
    if (tmp == NULL) { return; }
    glassBoxBlurOnce(buf, tmp, w, h, r);
    glassBoxBlurOnce(buf, tmp, w, h, r);
    glassBoxBlurOnce(buf, tmp, w, h, r);
    free(tmp);
}

static inline int glassBilerp(int c00, int c10, int c01, int c11, float tx, float ty) {
    float top = c00 + (c10 - c00) * tx;
    float bot = c01 + (c11 - c01) * tx;
    return (int)(top + (bot - top) * ty + 0.5f);
}

static uint32_t glassSampleBilinear(uint32_t *buf, int w, int h, float fx, float fy) {
    if (fx < 0.0f) fx = 0.0f; else if (fx > w - 1) fx = w - 1;
    if (fy < 0.0f) fy = 0.0f; else if (fy > h - 1) fy = h - 1;
    int x0 = (int)fx, y0 = (int)fy;
    int x1 = x0 + 1 < w ? x0 + 1 : x0, y1 = y0 + 1 < h ? y0 + 1 : y0;
    float tx = fx - x0, ty = fy - y0;
    uint32_t p00 = buf[(size_t)y0 * w + x0], p10 = buf[(size_t)y0 * w + x1];
    uint32_t p01 = buf[(size_t)y1 * w + x0], p11 = buf[(size_t)y1 * w + x1];
    int r = glassBilerp((p00 >> 16) & 0xff, (p10 >> 16) & 0xff, (p01 >> 16) & 0xff, (p11 >> 16) & 0xff, tx, ty);
    int g = glassBilerp((p00 >> 8) & 0xff, (p10 >> 8) & 0xff, (p01 >> 8) & 0xff, (p11 >> 8) & 0xff, tx, ty);
    int b = glassBilerp(p00 & 0xff, p10 & 0xff, p01 & 0xff, p11 & 0xff, tx, ty);
    return ((uint32_t)r << 16) | ((uint32_t)g << 8) | (uint32_t)b;
}

// Rounded-rect SDF mask + edge refraction + specular rim. Reads the blurred
// padded buffer src (component at offset (pad,pad)), writes a PREMULTIPLIED
// ARGB patch (rw x rh) with transparent corners. s = contentScaleFactor (logical
// lengths -- cornerRadius, rim width -- scale to physical px). cornerRadius < 0
// means capsule.
// One channel of the iOS 27 edge outline: glass c at coverage alpha composited
// over backdrop b, then darkened by min(76 * w, 0.78 * w * b) -- at full strength
// the max(b - 76, 0.22 * b) measured on the native boundary pixel. Mirrors
// IOSImplementation.glassOutlineChannel; separate statements keep the compiler
// from contracting the blend into an fma the Java side does not do.
static int glassOutlineChannel(int c, int b, float alpha, float w) {
    float v = c * alpha;
    float under = b * (1.0f - alpha);
    v = v + under;
    float dark = 76.0f * w;
    float alt = 0.78f * w * b;
    if (alt < dark) { dark = alt; }
    v = v - dark;
    return v <= 0.0f ? 0 : (v >= 255.0f ? 255 : (int)(v + 0.5f));
}

static void glassApplyOptics(uint32_t *src, int bw, int bh, int pad, uint32_t *out,
        int rw, int rh, float cornerRadius, float refract, float specular, float s,
        float outline, const uint32_t *raw) {
    float hw = rw / 2.0f, hh = rh / 2.0f;
    float minhh = hw < hh ? hw : hh;
    float r;
    if (cornerRadius < 0.0f) { r = minhh; }
    else { r = cornerRadius * s; if (r > minhh) r = minhh; }
    if (r < 0.0f) r = 0.0f;
    float band = minhh * 0.6f;
    float rimW = 3.0f * s;
    for (int y = 0; y < rh; y++) {
        float py = y + 0.5f;
        for (int x = 0; x < rw; x++) {
            float px = x + 0.5f;
            float dx = fabsf(px - hw) - (hw - r);
            float dy = fabsf(py - hh) - (hh - r);
            float axx = dx > 0 ? dx : 0, ayy = dy > 0 ? dy : 0;
            float outside = sqrtf(axx * axx + ayy * ayy);
            float mxv = dx > dy ? dx : dy;
            float inside = mxv < 0 ? mxv : 0;
            float sdf = outside + inside - r;
            float depth = -sdf;
            if (depth <= 0.0f) { out[(size_t)y * rw + x] = 0; continue; }
            float alpha = depth >= 1.0f ? 1.0f : depth;
            // Bottom-edge feather for rectangular chrome bars (Toolbar/TitleArea,
            // cornerRadius == 0): a native nav bar's glass fades into the content
            // below instead of stopping at a hard rectangular edge. Ramp the glass
            // alpha down over the bottom ~22% so the blurred bar blends into the
            // sharp backdrop beneath it. Capsules (-1) and rounded panels (>0) keep
            // their crisp shape (unaffected).
            if (cornerRadius == 0.0f) {
                float fb = rh * 0.22f;
                if (fb > 1.0f && py > rh - fb) {
                    float fade = (rh - py) / fb;
                    if (fade < 0.0f) fade = 0.0f;
                    alpha *= fade;
                }
            }
            float sx = x, sy = y;
            if (refract > 0.0f && band > 0.0f && depth < band) {
                float t = 1.0f - depth / band;
                float distortion = 1.0f - sqrtf(fmaxf(0.0f, 1.0f - t * t));
                sx = x - (px - hw) * distortion * refract;
                sy = y - (py - hh) * distortion * refract;
            }
            uint32_t col = glassSampleBilinear(src, bw, bh, sx + pad, sy + pad);
            int rr = (col >> 16) & 0xff, gg = (col >> 8) & 0xff, bb = col & 0xff;
            if (specular > 0.0f && depth < rimW) {
                float rim = 1.0f - depth / rimW;
                float topBias = 0.55f + 0.45f * (1.0f - py / rh);
                int add = (int)(specular * rim * topBias * 70.0f);
                rr = rr + add > 255 ? 255 : rr + add;
                gg = gg + add > 255 ? 255 : gg + add;
                bb = bb + add > 255 ? 255 : bb + add;
            }
            // iOS 27 edge outline (GlassRecipe.getOutline) on the outermost pixel,
            // weighted by the horizontal component of the edge normal. Emitted
            // opaque: it is already composited over the backdrop it darkens.
            if (outline > 0.0f && depth < 1.0f && raw != NULL) {
                float wx;
                if (dx > 0 && dy > 0) { wx = outside > 0.0f ? axx / outside : 0.0f; }
                else { wx = dx >= dy ? 1.0f : 0.0f; }
                float ow = outline * wx;
                if (ow > 0.0f) {
                    uint32_t bk = raw[(size_t)y * rw + x];
                    rr = glassOutlineChannel(rr, (int)((bk >> 16) & 0xff), alpha, ow);
                    gg = glassOutlineChannel(gg, (int)((bk >> 8) & 0xff), alpha, ow);
                    bb = glassOutlineChannel(bb, (int)(bk & 0xff), alpha, ow);
                    out[(size_t)y * rw + x] = 0xff000000u | ((uint32_t)rr << 16) | ((uint32_t)gg << 8) | (uint32_t)bb;
                    continue;
                }
            }
            int a = (int)(alpha * 255.0f);
            int pr = rr * a / 255, pg = gg * a / 255, pb = bb * a / 255;
            out[(size_t)y * rw + x] = ((uint32_t)a << 24) | ((uint32_t)pr << 16) | ((uint32_t)pg << 8) | (uint32_t)pb;
        }
    }
}

//
// The blur, glass and lens backdrop materials, shared with the UIKit backend
// almost line for line: the recipe is Metal for the capture and CoreImage for
// the filter, and both are the same framework on either platform. The two
// differences are the backing scale, which an NSView reports under a different
// name, and building an image from a CGImage, which NSImage does through an
// initializer rather than a class method.

/// Releases a per-frame scratch texture on an early-exit path.
///
/// newTextureWithDescriptor: follows the "new" convention and hands back a +1
/// texture, and this port is compiled without ARC, so a scratch that is not
/// released is a GPU allocation the size of the blurred region leaked once per
/// repaint -- an animated blur walks through memory quickly. The three
/// long-lived textures in this file (the screen, the stencil and the readback
/// staging texture) were already released; these per-frame ones were not.
///
/// Written as a macro because every one of these methods leaves through several
/// inline `if (...) { ...; return; }` guards, and spelling the #ifndef out at
/// each of them would bury the guard it is attached to.
#ifdef CN1_USE_ARC
#define CN1_SCRATCH_RELEASE
#else
#define CN1_SCRATCH_RELEASE [scratch release];
#endif

- (void)blurScreenRegionX:(int)x y:(int)y w:(int)w h:(int)h radius:(float)radius {
    if (self.screenTexture == nil || w <= 0 || h <= 0 || radius <= 0.0f) {
        return;
    }
    // The same CN1-logical -> framebuffer-pixel ratio the glass and lens paths
    // derive, and for the same reason: the host reports its size in backing
    // pixels, so scaleValue already carries the display's scale and the incoming
    // coordinates are device pixels. Multiplying by the backing scale on top of
    // that sampled a region at twice the requested position and size, which put
    // anything in the right or bottom half of the window outside the texture
    // entirely and clipped it away.
    float sv = scaleValue > 0.0f ? scaleValue : 1.0f;
    CGFloat s = CN1AppKitBackingScale(self) / sv;
    int texW = (int)self.screenTexture.width, texH = (int)self.screenTexture.height;
    int fx = (int)(x * s), fy = (int)(y * s), fw = (int)(w * s), fh = (int)(h * s);
    if (fx < 0) { fw += fx; fx = 0; }
    if (fy < 0) { fh += fy; fy = 0; }
    if (fx + fw > texW) { fw = texW - fx; }
    if (fy + fh > texH) { fh = texH - fy; }
    if (fw <= 0 || fh <= 0) { return; }

    // 1) End + commit the screen encoder so screenTexture holds the backdrop
    //    drawn so far this frame, then wait so the blit-read sees it.
    if (self.renderCommandEncoder != nil) {
        CN1MetalEndFrame();
        [self.renderCommandEncoder endEncoding];
        self.renderCommandEncoder = nil;
    }
    id<MTLCommandBuffer> cb = self.commandBuffer;
    self.commandBuffer = nil;
    if (cb != nil) {
        [cb commit];
        [cb waitUntilCompleted];
    }

    // 2) Blit the region into a shared scratch texture and read its bytes.
    id<MTLDevice> device = CN1MetalDevice();
    MTLTextureDescriptor *desc = [MTLTextureDescriptor
        texture2DDescriptorWithPixelFormat:MTLPixelFormatBGRA8Unorm width:fw height:fh mipmapped:NO];
    desc.usage = MTLTextureUsageShaderRead;
    desc.storageMode = MTLStorageModeShared;
    id<MTLTexture> scratch = [device newTextureWithDescriptor:desc];
    id<MTLCommandBuffer> blitCb = [self.commandQueue commandBuffer];
    id<MTLBlitCommandEncoder> blit = [blitCb blitCommandEncoder];
    [blit copyFromTexture:self.screenTexture sourceSlice:0 sourceLevel:0
              sourceOrigin:MTLOriginMake(fx, fy, 0) sourceSize:MTLSizeMake(fw, fh, 1)
                 toTexture:scratch destinationSlice:0 destinationLevel:0
         destinationOrigin:MTLOriginMake(0, 0, 0)];
    [blit endEncoding];
    [blitCb commit];
    [blitCb waitUntilCompleted];

    NSUInteger rowBytes = (NSUInteger)fw * 4;
    uint8_t *bytes = (uint8_t *)malloc(rowBytes * (NSUInteger)fh);
    if (bytes == NULL) { [self setFramebuffer]; CN1_SCRATCH_RELEASE return; }
    [scratch getBytes:bytes bytesPerRow:rowBytes fromRegion:MTLRegionMake2D(0, 0, fw, fh) mipmapLevel:0];

    // 3) CIGaussianBlur + saturation (the UIBlurEffect-style material recipe).
    CGColorSpaceRef cs = CGColorSpaceCreateDeviceRGB();
    CGContextRef bmp = CGBitmapContextCreate(bytes, fw, fh, 8, rowBytes, cs,
        kCGImageAlphaPremultipliedFirst | kCGBitmapByteOrder32Little);
    CGImageRef srcCg = CGBitmapContextCreateImage(bmp);
    CIImage *ci = [CIImage imageWithCGImage:srcCg];
    CIFilter *sat = [CIFilter filterWithName:@"CIColorControls"];
    [sat setValue:ci forKey:kCIInputImageKey];
    [sat setValue:@(1.8) forKey:@"inputSaturation"];
    CIFilter *gb = [CIFilter filterWithName:@"CIGaussianBlur"];
    [gb setValue:[sat outputImage] forKey:kCIInputImageKey];
    [gb setValue:@(radius * s) forKey:kCIInputRadiusKey];
    CIImage *clamped = [[gb outputImage] imageByClampingToExtent];
    // Retain the cached context: under MRC the autoreleased CIContext would
    // dangle and crash on the next glass paint (a static Foundation cache must
    // be +1 retained). The retain is a harmless no-op under ARC.
    static CIContext *ciCtx = nil;
    if (ciCtx == nil) {
        ciCtx = [CIContext contextWithMTLDevice:device];
#ifndef CN1_USE_ARC
        [ciCtx retain];
#endif
    }
    CGImageRef outCg = [ciCtx createCGImage:clamped fromRect:CGRectMake(0, 0, fw, fh)];
    CN1Image *blurredImage = outCg ? CN1AppKitNSImageFromCGImage(outCg) : nil;
    if (srcCg) { CGImageRelease(srcCg); }
    if (outCg) { CGImageRelease(outCg); }
    CGContextRelease(bmp);
    CGColorSpaceRelease(cs);
    free(bytes);

    // 4) Restart the screen encoder (loadAction Load preserves screenTexture).
    [self setFramebuffer];

    // 5) Draw the blurred patch back over the region (display coords).
    if (blurredImage != nil) {
        id<MTLTexture> blurredTex = CN1MetalTextureFromUIImage(blurredImage);
        if (blurredTex != nil) {
            CN1MetalDrawImage(blurredTex, 255, x, y, w, h);
        }
    }
#ifndef CN1_USE_ARC
    [scratch release];
#endif
}

// Live-screen "Liquid Glass" MATERIAL: the full backdrop-filter recipe matching
// the offscreen IOSImplementation.glassRegion that drives the fidelity tiles.
// 1) read a screenTexture region PADDED by 3*radius (edge-replicated so the blur
//    never fades into the component edge), 2) apply the affine colour material,
// 3) Gaussian-blur, 4) apply optics (rounded-rect SDF mask + edge refraction +
// specular rim), 5) draw the pill-shaped translucent glass patch back over the
// backdrop so the component's fill + foreground (queued next) paint on top. Runs
// ---- live-glass patch cache ------------------------------------------------
// Caching/invalidation policy for the live-screen glass materials (review):
//   * A glass surface only pays at all when it REPAINTS; a static chrome bar
//     over static content costs nothing between repaints.
//   * When it does repaint, the backdrop readback (commit + waitUntilCompleted
//     + blit + getBytes) is unavoidable for correctness -- the material is a
//     function of the pixels behind the glass. What CAN be skipped is the
//     expensive composition: the per-pixel colour transform, the Gaussian
//     blur and the edge optics.
//   * So the composed patch is cached per glass rect: while the rect, the
//     material parameters AND a hash of the backdrop bytes are unchanged
//     (i.e. "backdrop and bounds are stable"), the cached patch is redrawn
//     directly. When the backdrop changes -- scrolling content under the bar,
//     an animation behind the glass -- the hash misses and the patch is
//     recomposed that frame; there is no stale-glass failure mode because the
//     decision is taken from the actual backdrop bytes, not from heuristics.
//   * The travelling selection LENS never takes this path: it is a pure GPU
//     fragment shader on the frame's own command buffer (lensScreenRegionX),
//     with no sync and no readback, so it needs no cache.
// Define CN1_GLASS_PROFILE to NSLog per-paint timing + cache hit/miss so the
// frame-cost evidence is reproducible on any device/simulator build.
#define CN1_GLASS_PATCH_CACHE_SLOTS 8
typedef struct {
    int valid;
    int fx, fy, fw, fh;
    // curve/curveMid are part of the KEY, not decoration: without them a curved
    // (iOS 27 dark) recipe and an affine one with the same other constants would
    // share a slot, and the second paint would be served the first one's patch.
    float rad, cornerRadius, sat, scale, offset, refract, specular, curve, curveMid, outline;
    uint64_t backdropHash;
    uint32_t *patch;       // composed premultiplied glass patch (fw*fh), malloc'd
} CN1GlassPatchCacheEntry;
static CN1GlassPatchCacheEntry cn1GlassPatchCache[CN1_GLASS_PATCH_CACHE_SLOTS];
static int cn1GlassPatchCacheNext = 0;

// FNV-1a over the backdrop words -- a fraction of the cost of the blur pass it
// can save, and any real backdrop change flips it.
static uint64_t cn1GlassBackdropHash(const uint8_t *bytes, size_t len) {
    const uint32_t *words = (const uint32_t *)bytes;
    size_t n = len / 4;
    uint64_t hsh = 1469598103934665603ULL;
    for (size_t i = 0; i < n; i++) {
        hsh ^= words[i];
        hsh *= 1099511628211ULL;
    }
    return hsh;
}

// during the drain like blurScreenRegionX; one GPU sync per glass paint.
- (void)glassScreenRegionX:(int)x y:(int)y w:(int)w h:(int)h radius:(float)radius
              cornerRadius:(float)cornerRadius sat:(float)sat scale:(float)scale
                    offset:(float)offset refract:(float)refract specular:(float)specular
                     curve:(float)curve curveMid:(float)curveMid outline:(float)outline {
    if (self.screenTexture == nil || w <= 0 || h <= 0 || radius <= 0.0f) {
        return;
    }
    // CN1-logical -> framebuffer-pixel scale. NOT contentScaleFactor alone:
    // scaleValue maps UIKit-points -> CN1-logical (1 in a normal app, but e.g. 3
    // in the fidelity app which runs logical==physical pixel coords). The real
    // logical->pixel ratio is contentScaleFactor/scaleValue (= 3/3 = 1 there,
    // 3/1 = 3 in a normal retina app). Using raw contentScaleFactor triple-scaled
    // the region in the fidelity app (wrong screenTexture slice + 3x radius).
    float sv = scaleValue > 0.0f ? scaleValue : 1.0f;
    CGFloat s = CN1AppKitBackingScale(self) / sv;
    int texW = (int)self.screenTexture.width, texH = (int)self.screenTexture.height;
    int fx = (int)(x * s), fy = (int)(y * s), fw = (int)(w * s), fh = (int)(h * s);
    if (fx < 0) { fw += fx; fx = 0; }
    if (fy < 0) { fh += fy; fy = 0; }
    if (fx + fw > texW) { fw = texW - fx; }
    if (fy + fh > texH) { fh = texH - fy; }
    if (fw <= 0 || fh <= 0) { return; }
    float rad = radius * (float)s;
    int pad = (int)ceilf(rad) * 3 + 1;
    int bw = fw + 2 * pad, bh = fh + 2 * pad;

    // GPU path: the whole material on the frame's own command buffer, no sync and
    // no readback (see CN1MetalGlassEncode). The CPU path below is the fallback
    // when the pipelines are unavailable, and CN1_GLASS_CPU=1 forces it.
    static int cn1GlassForceCpu = -1;
    if (cn1GlassForceCpu < 0) {
        const char *env = getenv("CN1_GLASS_CPU");
        cn1GlassForceCpu = (env != NULL && env[0] == '1') ? 1 : 0;
    }
    if (!cn1GlassForceCpu) {
        if (self.renderCommandEncoder != nil) {
            CN1MetalEndFrame();
            [self.renderCommandEncoder endEncoding];
            self.renderCommandEncoder = nil;
        }
        if (self.commandBuffer == nil) {
            self.commandBuffer = [self.commandQueue commandBuffer];
        }
        CN1MetalGlassPatch patch;
        if (CN1MetalGlassEncode(self.commandBuffer, self.screenTexture, fx, fy, fw, fh, rad, sat, scale, offset,
                                curve, curveMid, &patch)) {
            [self createRenderPassDescriptor];
            if (self.renderPassDescriptor == nil) { return; }
            self.renderCommandEncoder = [self.commandBuffer renderCommandEncoderWithDescriptor:self.renderPassDescriptor];
            [self.renderCommandEncoder setViewport:(MTLViewport){ 0.0, 0.0, (double)framebufferWidth, (double)framebufferHeight, 0.0, 1.0 }];
            CN1MetalBeginFrame(self.renderCommandEncoder, projectionMatrix, framebufferWidth, framebufferHeight);
            CN1MetalDrawGlass(&patch, x, y, w, h, fw, fh, cornerRadius, (float)s, refract, specular, outline);
            return;
        }
    }

    // 1) End + commit the screen encoder so screenTexture holds the backdrop.
    if (self.renderCommandEncoder != nil) {
        CN1MetalEndFrame();
        [self.renderCommandEncoder endEncoding];
        self.renderCommandEncoder = nil;
    }
    id<MTLCommandBuffer> cb = self.commandBuffer;
    self.commandBuffer = nil;
    if (cb != nil) { [cb commit]; [cb waitUntilCompleted]; }

    // 2) Blit the clamped padded region and read its bytes.
    int ax0 = fx - pad; if (ax0 < 0) ax0 = 0;
    int ay0 = fy - pad; if (ay0 < 0) ay0 = 0;
    int ax1 = fx + fw + pad; if (ax1 > texW) ax1 = texW;
    int ay1 = fy + fh + pad; if (ay1 > texH) ay1 = texH;
    int aw = ax1 - ax0, ah = ay1 - ay0;
    if (aw <= 0 || ah <= 0) { [self setFramebuffer]; return; }
    id<MTLDevice> device = CN1MetalDevice();
    MTLTextureDescriptor *desc = [MTLTextureDescriptor
        texture2DDescriptorWithPixelFormat:MTLPixelFormatBGRA8Unorm width:aw height:ah mipmapped:NO];
    desc.usage = MTLTextureUsageShaderRead;
    desc.storageMode = MTLStorageModeShared;
    id<MTLTexture> scratch = [device newTextureWithDescriptor:desc];
    id<MTLCommandBuffer> blitCb = [self.commandQueue commandBuffer];
    id<MTLBlitCommandEncoder> blit = [blitCb blitCommandEncoder];
    [blit copyFromTexture:self.screenTexture sourceSlice:0 sourceLevel:0
              sourceOrigin:MTLOriginMake(ax0, ay0, 0) sourceSize:MTLSizeMake(aw, ah, 1)
                 toTexture:scratch destinationSlice:0 destinationLevel:0
         destinationOrigin:MTLOriginMake(0, 0, 0)];
    [blit endEncoding];
    [blitCb commit];
    [blitCb waitUntilCompleted];
    NSUInteger availRow = (NSUInteger)aw * 4;
    uint8_t *avail = (uint8_t *)malloc(availRow * (NSUInteger)ah);
    if (avail == NULL) { [self setFramebuffer]; CN1_SCRATCH_RELEASE return; }
    [scratch getBytes:avail bytesPerRow:availRow fromRegion:MTLRegionMake2D(0, 0, aw, ah) mipmapLevel:0];

#ifdef CN1_GLASS_PROFILE
    CFTimeInterval cn1gpT0 = CACurrentMediaTime();
#endif
    // 2b) Patch cache: when this glass rect, its material params AND the
    //     backdrop bytes are unchanged since the last composition, redraw the
    //     cached patch and skip the transform + blur + optics entirely (see
    //     the policy comment above the cache).
    uint64_t backdropHash = cn1GlassBackdropHash(avail, availRow * (NSUInteger)ah);
    int cacheSlot = -1;
    for (int ci = 0; ci < CN1_GLASS_PATCH_CACHE_SLOTS; ci++) {
        CN1GlassPatchCacheEntry *e = &cn1GlassPatchCache[ci];
        if (e->valid && e->fx == fx && e->fy == fy && e->fw == fw && e->fh == fh
                && e->rad == rad && e->cornerRadius == cornerRadius && e->sat == sat
                && e->scale == scale && e->offset == offset && e->refract == refract
                && e->specular == specular && e->curve == curve && e->curveMid == curveMid
                && e->outline == outline) {
            cacheSlot = ci;
            if (e->backdropHash == backdropHash && e->patch != NULL) {
                free(avail);
                [self setFramebuffer];
                [self drawGlassPatch:e->patch fw:fw fh:fh x:x y:y w:w h:h];
#ifdef CN1_GLASS_PROFILE
                NSLog(@"CN1GLASSPROF hit rect=%d,%d %dx%d hash=%016llx %.2fms",
                      fx, fy, fw, fh, (unsigned long long)backdropHash,
                      (CACurrentMediaTime() - cn1gpT0) * 1000.0);
#endif
                CN1_SCRATCH_RELEASE return;
            }
            break;
        }
    }

    // 3) Edge-replicate into a padded buffer and apply the colour material.
    uint32_t *prgb = (uint32_t *)malloc((size_t)bw * (size_t)bh * 4);
    if (prgb == NULL) { free(avail); [self setFramebuffer]; CN1_SCRATCH_RELEASE return; }
    for (int by = 0; by < bh; by++) {
        int ay = (fy - pad + by) - ay0; if (ay < 0) ay = 0; else if (ay >= ah) ay = ah - 1;
        for (int bx = 0; bx < bw; bx++) {
            int axc = (fx - pad + bx) - ax0; if (axc < 0) axc = 0; else if (axc >= aw) axc = aw - 1;
            uint8_t *p = avail + (size_t)ay * availRow + (size_t)axc * 4;
            float bch = p[0], gch = p[1], rch = p[2];   // BGRA premult-first (backdrop opaque)
            float lum = 0.2126f * rch + 0.7152f * gch + 0.0722f * bch;
            float rr = (lum + (rch - lum) * sat) * scale + offset;
            float gg = (lum + (gch - lum) * sat) * scale + offset;
            float bb = (lum + (bch - lum) * sat) * scale + offset;
            if (curve != 0.0f) {
                // Luminance curve, identical to IOSImplementation.glassMaterialInPlace:
                // iOS 27's dark glass bends, and no affine constants express that.
                float d = lum / 255.0f - curveMid;
                float k = curve * 255.0f * d * d;
                rr += k; gg += k; bb += k;
            }
            int ri = rr < 0 ? 0 : (rr > 255 ? 255 : (int)rr);
            int gi = gg < 0 ? 0 : (gg > 255 ? 255 : (int)gg);
            int bi = bb < 0 ? 0 : (bb > 255 ? 255 : (int)bb);
            prgb[(size_t)by * bw + bx] = 0xff000000u | ((uint32_t)ri << 16) | ((uint32_t)gi << 8) | (uint32_t)bi;
        }
    }
    // The iOS 27 edge outline darkens the BACKDROP under the edge, so keep the
    // raw pixels under the component (0xffRRGGBB) before avail goes. A failed
    // allocation only loses the outline, never the glass.
    uint32_t *raw = NULL;
    if (outline > 0.0f) {
        raw = (uint32_t *)malloc((size_t)fw * (size_t)fh * 4);
        if (raw != NULL) {
            for (int ry = 0; ry < fh; ry++) {
                uint8_t *row = avail + (size_t)(fy + ry - ay0) * availRow + (size_t)(fx - ax0) * 4;
                for (int rx = 0; rx < fw; rx++) {
                    uint8_t *p = row + (size_t)rx * 4;
                    raw[(size_t)ry * fw + rx] = 0xff000000u | ((uint32_t)p[2] << 16)
                            | ((uint32_t)p[1] << 8) | (uint32_t)p[0];
                }
            }
        }
    }
    free(avail);

    // 4) Blur the padded material buffer, then optics -> premultiplied patch.
    glassGaussianBlur(prgb, bw, bh, rad);
    uint32_t *out = (uint32_t *)malloc((size_t)fw * (size_t)fh * 4);
    if (out == NULL) { free(prgb); [self setFramebuffer]; CN1_SCRATCH_RELEASE return; }
    glassApplyOptics(prgb, bw, bh, pad, out, fw, fh, cornerRadius, refract, specular, (float)s,
            outline, raw);
    free(prgb);
    if (raw != NULL) { free(raw); }

    // 4b) Store the composed patch in the cache (the cache owns the buffer).
    if (cacheSlot < 0) {
        cacheSlot = cn1GlassPatchCacheNext;
        cn1GlassPatchCacheNext = (cn1GlassPatchCacheNext + 1) % CN1_GLASS_PATCH_CACHE_SLOTS;
    }
    CN1GlassPatchCacheEntry *entry = &cn1GlassPatchCache[cacheSlot];
    if (entry->patch != NULL) {
        free(entry->patch);
    }
    entry->valid = 1;
    entry->fx = fx; entry->fy = fy; entry->fw = fw; entry->fh = fh;
    entry->rad = rad; entry->cornerRadius = cornerRadius; entry->sat = sat;
    entry->scale = scale; entry->offset = offset; entry->refract = refract;
    entry->specular = specular; entry->curve = curve; entry->curveMid = curveMid; entry->outline = outline;
    entry->backdropHash = backdropHash;
    entry->patch = out;

    // 5) Restart the screen encoder, then draw the glass patch back (display coords).
    [self setFramebuffer];
    [self drawGlassPatch:out fw:fw fh:fh x:x y:y w:w h:h];
#ifdef CN1_GLASS_PROFILE
    NSLog(@"CN1GLASSPROF miss rect=%d,%d %dx%d hash=%016llx %.2fms",
          fx, fy, fw, fh, (unsigned long long)backdropHash,
          (CACurrentMediaTime() - cn1gpT0) * 1000.0);
#endif
#ifndef CN1_USE_ARC
    [scratch release];
#endif
}

// Uploads a composed premultiplied-BGRA glass patch and draws it at the given
// CN1-logical rect. The patch buffer is NOT consumed (the cache owns it).
- (void)drawGlassPatch:(uint32_t *)patch fw:(int)fw fh:(int)fh x:(int)x y:(int)y w:(int)w h:(int)h {
    CGColorSpaceRef cs = CGColorSpaceCreateDeviceRGB();
    CGContextRef bmp = CGBitmapContextCreate(patch, fw, fh, 8, (size_t)fw * 4, cs,
        kCGImageAlphaPremultipliedFirst | kCGBitmapByteOrder32Little);
    CGImageRef outCg = bmp ? CGBitmapContextCreateImage(bmp) : NULL;
    if (outCg != NULL) {
        CN1Image *glassImage = CN1AppKitNSImageFromCGImage(outCg);
        id<MTLTexture> glassTex = CN1MetalTextureFromUIImage(glassImage);
        if (glassTex != nil) { CN1MetalDrawImage(glassTex, 255, x, y, w, h); }
        CGImageRelease(outCg);
    }
    if (bmp != NULL) { CGContextRelease(bmp); }
    CGColorSpaceRelease(cs);
}

// Live-screen iOS 26 selection "drop" LENS. Unlike glassScreenRegionX (a frosted
// blur behind the content) this is painted OVER the bar + the black glyphs and
// reads them back: it magnifies, chromatically aberrates and dark->accent tints
// the live content beneath it (see glassApplyLens). No padding/blur -- the lens
// samples within its own bounds. Runs during the drain like the glass op.
- (void)lensScreenRegionX:(int)x y:(int)y w:(int)w h:(int)h cornerRadius:(float)cornerRadius
                  magnify:(float)magnify aberration:(float)aberration tintColor:(int)tintColor tintStrength:(float)tintStrength {
    if (self.screenTexture == nil || w <= 0 || h <= 0) {
        return;
    }
    float sv = scaleValue > 0.0f ? scaleValue : 1.0f;
    CGFloat s = CN1AppKitBackingScale(self) / sv;
    int texW = (int)self.screenTexture.width, texH = (int)self.screenTexture.height;
    int fx = (int)(x * s), fy = (int)(y * s), fw = (int)(w * s), fh = (int)(h * s);
    if (fx < 0) { fw += fx; fx = 0; }
    if (fy < 0) { fh += fy; fy = 0; }
    if (fx + fw > texW) { fw = texW - fx; }
    if (fy + fh > texH) { fh = texH - fy; }
    if (fw <= 0 || fh <= 0) { return; }

    // GPU LENS: blit the bar region to a scratch texture and draw the drop quad with the
    // cn1_fs_lens shader sampling it -- entirely on the GPU. The old path read the region
    // back to the CPU (2x waitUntilCompleted stalls + getBytes + a CN1Image->texture upload)
    // EVERY frame, capping the morph at ~6fps; this keeps it at frame rate.
    //
    // 1) End the current render encoder so the bar draws are flushed into screenTexture, but
    //    KEEP the frame's command buffer: the blit + lens draw go on the SAME buffer so the
    //    GPU executes bar-draw -> blit -> lens-draw in order (Metal tracks texture hazards),
    //    with no CPU sync.
    if (self.renderCommandEncoder != nil) {
        CN1MetalEndFrame();
        [self.renderCommandEncoder endEncoding];
        self.renderCommandEncoder = nil;
    }
    if (self.commandBuffer == nil) {
        // A prior op already committed it; screenTexture holds the bar, so a fresh buffer is fine.
        self.commandBuffer = [self.commandQueue commandBuffer];
    }

    // 2) Scratch texture (Private = GPU-only; ShaderRead for the fragment sample).
    id<MTLDevice> device = CN1MetalDevice();
    MTLTextureDescriptor *desc = [MTLTextureDescriptor
        texture2DDescriptorWithPixelFormat:MTLPixelFormatBGRA8Unorm width:fw height:fh mipmapped:NO];
    desc.usage = MTLTextureUsageShaderRead;
    desc.storageMode = MTLStorageModePrivate;
    id<MTLTexture> scratch = [device newTextureWithDescriptor:desc];
    if (scratch == nil) { [self setFramebuffer]; CN1_SCRATCH_RELEASE return; }

    // 3) Blit the bar region screenTexture -> scratch on the frame's command buffer.
    id<MTLBlitCommandEncoder> blit = [self.commandBuffer blitCommandEncoder];
    [blit copyFromTexture:self.screenTexture sourceSlice:0 sourceLevel:0
              sourceOrigin:MTLOriginMake(fx, fy, 0) sourceSize:MTLSizeMake(fw, fh, 1)
                 toTexture:scratch destinationSlice:0 destinationLevel:0
         destinationOrigin:MTLOriginMake(0, 0, 0)];
    [blit endEncoding];

    // 4) Restart a render encoder on the SAME command buffer (loadAction Load preserves the
    //    bar) and re-publish it to the CN1Metalcompat draw layer.
    [self createRenderPassDescriptor];
    if (self.renderPassDescriptor == nil) { CN1_SCRATCH_RELEASE return; }
    self.renderCommandEncoder = [self.commandBuffer renderCommandEncoderWithDescriptor:self.renderPassDescriptor];
    [self.renderCommandEncoder setViewport:(MTLViewport){ 0.0, 0.0, (double)framebufferWidth, (double)framebufferHeight, 0.0, 1.0 }];
    CN1MetalBeginFrame(self.renderCommandEncoder, projectionMatrix, framebufferWidth, framebufferHeight);

    // 5) Draw the lens quad sampling scratch (cornerRadius logical -> physical px; < 0 = capsule).
    float crPx = cornerRadius < 0.0f ? -1.0f : cornerRadius * (float)s;
    CN1MetalDrawLens(scratch, x, y, w, h, fw, fh, magnify, aberration, tintColor, tintStrength, crPx);
#ifndef CN1_USE_ARC
    [scratch release];
#endif
}

// Graphics.colorMatrixRegion on the live screen. Same GPU route as the lens: end
// the encoder, blit the painted region to a scratch texture on the frame's own
// command buffer, restart the encoder, then draw a quad that reads the scratch
// copy (and the mask) through cn1_fs_colormatrix. No CPU readback.
- (void)colorMatrixScreenRegionX:(int)x y:(int)y w:(int)w h:(int)h matrix:(const float*)matrix
                            mask:(id<MTLTexture>)mask cornerRadius:(float)cornerRadius amount:(float)amount {
    if (self.screenTexture == nil || w <= 0 || h <= 0 || amount <= 0.0f) {
        return;
    }
    float sv = scaleValue > 0.0f ? scaleValue : 1.0f;
    CGFloat s = CN1AppKitBackingScale(self) / sv;
    int texW = (int)self.screenTexture.width, texH = (int)self.screenTexture.height;
    // The scratch covers the FULL region, with the on-screen part copied to its
    // offset inside it, so the quad, the texture coordinates and the mask all stay
    // anchored to the region when it runs off a screen edge (the off-screen part
    // of the quad falls outside the viewport).
    int fullW = (int)(w * s), fullH = (int)(h * s);
    int fx = (int)(x * s), fy = (int)(y * s), fw = fullW, fh = fullH, ox = 0, oy = 0;
    if (fx < 0) { ox = -fx; fw += fx; fx = 0; }
    if (fy < 0) { oy = -fy; fh += fy; fy = 0; }
    if (fx + fw > texW) { fw = texW - fx; }
    if (fy + fh > texH) { fh = texH - fy; }
    if (fw <= 0 || fh <= 0 || fullW <= 0 || fullH <= 0) { return; }

    if (self.renderCommandEncoder != nil) {
        CN1MetalEndFrame();
        [self.renderCommandEncoder endEncoding];
        self.renderCommandEncoder = nil;
    }
    if (self.commandBuffer == nil) {
        self.commandBuffer = [self.commandQueue commandBuffer];
    }
    id<MTLDevice> device = CN1MetalDevice();
    MTLTextureDescriptor *desc = [MTLTextureDescriptor
        texture2DDescriptorWithPixelFormat:MTLPixelFormatBGRA8Unorm width:fullW height:fullH mipmapped:NO];
    desc.usage = MTLTextureUsageShaderRead;
    desc.storageMode = MTLStorageModePrivate;
    id<MTLTexture> scratch = [device newTextureWithDescriptor:desc];
    if (scratch == nil) { [self setFramebuffer]; CN1_SCRATCH_RELEASE return; }
    id<MTLBlitCommandEncoder> blit = [self.commandBuffer blitCommandEncoder];
    [blit copyFromTexture:self.screenTexture sourceSlice:0 sourceLevel:0
              sourceOrigin:MTLOriginMake(fx, fy, 0) sourceSize:MTLSizeMake(fw, fh, 1)
                 toTexture:scratch destinationSlice:0 destinationLevel:0
         destinationOrigin:MTLOriginMake(ox, oy, 0)];
    [blit endEncoding];

    [self createRenderPassDescriptor];
    if (self.renderPassDescriptor == nil) { CN1_SCRATCH_RELEASE return; }
    self.renderCommandEncoder = [self.commandBuffer renderCommandEncoderWithDescriptor:self.renderPassDescriptor];
    [self.renderCommandEncoder setViewport:(MTLViewport){ 0.0, 0.0, (double)framebufferWidth, (double)framebufferHeight, 0.0, 1.0 }];
    CN1MetalBeginFrame(self.renderCommandEncoder, projectionMatrix, framebufferWidth, framebufferHeight);

    float crPx = cornerRadius < 0.0f ? -1.0f : cornerRadius * (float)s;
    CN1MetalDrawColorMatrix(scratch, mask, x, y, w, h, fullW, fullH, matrix, crPx, amount);
#ifndef CN1_USE_ARC
    [scratch release];
#endif
}

// Graphics.glassLensRegion on the live screen, on the GPU like the colour matrix:
// blit the lens plus the distance its refraction may reach, then draw the lens
// plus its margin (outline, shadow) with cn1_fs_glass_lens sampling the copy.
- (void)glassLensScreenRegionX:(int)x y:(int)y w:(int)w h:(int)h cornerRadius:(float)cornerRadius
                        optics:(const float*)optics amount:(float)amount {
    if (self.screenTexture == nil || w <= 0 || h <= 0 || amount <= 0.0f || optics == NULL) {
        return;
    }
    float sv = scaleValue > 0.0f ? scaleValue : 1.0f;
    CGFloat s = CN1AppKitBackingScale(self) / sv;
    float o[16];
    for (int i = 0; i < 16; i++) { o[i] = optics[i]; }
    // GlassLensBlend lengths: bevel, max shift, outline width, rim width, end-shade
    // width, shadow width -- logical units in, physical pixels here.
    static const int lengths[6] = { 0, 1, 4, 7, 9, 12 };
    for (int i = 0; i < 6; i++) { o[lengths[i]] *= (float)s; }
    int margin = (int)ceilf(o[12] * 3.0f) + 1;
    int reach = (int)ceilf(o[1]) + 1 + margin;
    float lx = x * (float)s, ly = y * (float)s, lw = w * (float)s, lh = h * (float)s;
    int texW = (int)self.screenTexture.width, texH = (int)self.screenTexture.height;
    int sx0 = MAX(0, (int)floorf(lx) - reach), sy0 = MAX(0, (int)floorf(ly) - reach);
    int sx1 = MIN(texW, (int)ceilf(lx + lw) + reach), sy1 = MIN(texH, (int)ceilf(ly + lh) + reach);
    if (sx1 <= sx0 || sy1 <= sy0) { return; }
    int sw = sx1 - sx0, sh = sy1 - sy0;
    int ml = (int)ceilf(margin / (float)s);
    int qx = x - ml, qy = y - ml, qw = w + 2 * ml, qh = h + 2 * ml;

    if (self.renderCommandEncoder != nil) {
        CN1MetalEndFrame();
        [self.renderCommandEncoder endEncoding];
        self.renderCommandEncoder = nil;
    }
    if (self.commandBuffer == nil) {
        self.commandBuffer = [self.commandQueue commandBuffer];
    }
    id<MTLDevice> device = CN1MetalDevice();
    MTLTextureDescriptor *desc = [MTLTextureDescriptor
        texture2DDescriptorWithPixelFormat:MTLPixelFormatBGRA8Unorm width:sw height:sh mipmapped:NO];
    desc.usage = MTLTextureUsageShaderRead;
    desc.storageMode = MTLStorageModePrivate;
    id<MTLTexture> scratch = [device newTextureWithDescriptor:desc];
    CN1_TEX_NOTE("glassLensScratch", scratch);
    if (scratch == nil) { [self setFramebuffer]; return; }
    id<MTLBlitCommandEncoder> blit = [self.commandBuffer blitCommandEncoder];
    [blit copyFromTexture:self.screenTexture sourceSlice:0 sourceLevel:0
              sourceOrigin:MTLOriginMake(sx0, sy0, 0) sourceSize:MTLSizeMake(sw, sh, 1)
                 toTexture:scratch destinationSlice:0 destinationLevel:0
         destinationOrigin:MTLOriginMake(0, 0, 0)];
    [blit endEncoding];

    [self createRenderPassDescriptor];
    if (self.renderPassDescriptor == nil) {
#ifndef CN1_USE_ARC
        [scratch release];
#endif
        return;
    }
    self.renderCommandEncoder = [self.commandBuffer renderCommandEncoderWithDescriptor:self.renderPassDescriptor];
    [self.renderCommandEncoder setViewport:(MTLViewport){ 0.0, 0.0, (double)framebufferWidth, (double)framebufferHeight, 0.0, 1.0 }];
    CN1MetalBeginFrame(self.renderCommandEncoder, projectionMatrix, framebufferWidth, framebufferHeight);

    float crPx = cornerRadius < 0.0f ? -1.0f : cornerRadius * (float)s;
    CN1MetalDrawGlassLens(scratch, sx0, sy0, sw, sh, qx, qy, qw, qh, (float)s, lx, ly, lw, lh, crPx, o, amount);
#ifndef CN1_USE_ARC
    [scratch release];
#endif
}

@end

#endif
