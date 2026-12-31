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
#import <objc/runtime.h>
#include <sys/stat.h>
#include <limits.h>
#import <QuartzCore/QuartzCore.h>
#import "CodenameOne_GLViewController.h"

#if TARGET_OS_OSX
// From Ports/MacPort, reachable only on a macOS build where both ports' native
// sources are staged into one directory.
#import "CN1AppKitCompat.h"
#endif
#if TARGET_OS_OSX
#import "CN1MacHost.h"
#endif
#if TARGET_OS_MACCATALYST
#import "CN1MacWindows.h"
#endif
#ifdef CN1_USE_METAL
#import "METALView.h"
#import "CN1Metalcompat.h"
#endif
#import "CN1DragAndDrop.h"
#import "ExecutableOp.h"
#import "FillRect.h"
#import "ClipRect.h"
#import "DrawLine.h"
#import "BlurRegion.h"
#import "DrawRect.h"
#import "ClearRect.h"
#import "FillPolygon.h"
#import "DrawString.h"
#import "DrawPath.h"
#import "DrawTextureAlphaMask.h"
#import "SetTransform.h"
#import "DrawImage.h"
#import "TileImage.h"
#import "GLUIImage.h"
#import "ResetAffine.h"
#import "Scale.h"
#import "Rotate.h"
#import "PaintOp.h"
#import "RadialGradientPaint.h"
// Not compiled on the native macOS port.
#if !TARGET_OS_OSX
#import "CN1UITextView.h"
#endif
// Not compiled on the native macOS port.
#if !TARGET_OS_OSX
#import "CN1UITextField.h"
#endif
#if !TARGET_OS_WATCH
#import <AudioToolbox/AudioToolbox.h>
#else
#import "CN1WatchHost.h"
#import "CN1WatchRenderingView.h"
#endif
#import "DrawGradientTextureCache.h"
#import "DrawStringTextureCache.h"
#import <CoreLocation/CoreLocation.h>
#include "com_codename1_impl_ios_IOSImplementation.h"
// Not available on macOS.
#if !TARGET_OS_OSX
#import <MobileCoreServices/UTCoreTypes.h>
#endif
#include "com_codename1_payment_Product.h"
#include "com_codename1_ui_Display.h"
#include "com_codename1_impl_CodenameOneImplementation.h"
#include "com_codename1_ui_Component.h"
#include "com_codename1_impl_ios_TextEditUtil.h"
#include "com_codename1_impl_ios_ZoozPurchase.h"
#include "com_codename1_ui_plaf_UIManager.h"
#include "com_codename1_payment_Receipt.h"
#import "CN1RenderBackend.h"
#include "java_lang_System.h"

static char cn1MainQueueSpecificKey;

static void cn1EnsureMainQueueSpecificKey(void) {
    static dispatch_once_t onceToken;
    dispatch_once(&onceToken, ^{
        dispatch_queue_set_specific(dispatch_get_main_queue(), &cn1MainQueueSpecificKey,
                                    &cn1MainQueueSpecificKey, NULL);
    });
}

/* The block runs while the calling Java thread is parked: callers convert every Java
   value (toNSString, array data) before calling, never inside the block. */
void cn1RunSyncOnMainQueue(void (^block)(void)) {
    cn1EnsureMainQueueSpecificKey();
    if ([NSThread isMainThread] || dispatch_get_specific(&cn1MainQueueSpecificKey) != NULL) {
        block();
    } else {
        CN1_YIELD_THREAD_IF_ATTACHED(cn1Att);
        dispatch_sync(dispatch_get_main_queue(), block);
        CN1_RESUME_THREAD_IF_ATTACHED(cn1Att);
    }
}

#ifdef INCLUDE_GOOGLE_CONNECT
#ifndef GOOGLE_SIGNIN
#import <GoogleOpenSource/GoogleOpenSource.h>
#else
#import <GoogleSignIn/GoogleSignIn.h>
#endif
#endif
#import "com_codename1_payment_Purchase.h"



//#define CN1_USE_SPLASH_SCREEN
//#define CN1_DISABLE_LAUNCH_PLACEHOLDER

// Launch placeholder: covers the GL/Metal layer from the moment the window
// becomes key until the EDT presents its first content frame. The window's
// first Core Animation commit happens long before Display.init and the first
// form paint, so without this the system launch screen is replaced by a black
// surface for a noticeable moment (issue #5210). The placeholder mirrors the
// default launch storyboard -- Launch.Foreground.png centered at natural
// size -- over a background that tracks light/dark mode, then fades out when
// drawFrame presents the first frame that actually executed draw ops.
// Opt out with the ios.launchPlaceholder=false build hint.
#if !TARGET_OS_WATCH
static CN1View *cn1LaunchPlaceholderView = nil;
static BOOL cn1LaunchPlaceholderDone = NO;

void CN1DismissLaunchPlaceholder(void) {
// UIKit-only helper. AppKit's equivalent is a different API rather than a
// renamed one, so this is inert on the native macOS port until it is ported.
#if TARGET_OS_OSX
#else
    cn1LaunchPlaceholderDone = YES;
    if (cn1LaunchPlaceholderView == nil) {
        return;
    }
    CN1View *placeholder = cn1LaunchPlaceholderView;
    cn1LaunchPlaceholderView = nil;
    [CN1View animateWithDuration:0.15 animations:^{
        placeholder.alpha = 0;
    } completion:^(BOOL finished) {
        [placeholder removeFromSuperview];
#ifndef CN1_USE_ARC
        [placeholder release];
#endif
    }];
#endif
}
#else
void CN1DismissLaunchPlaceholder(void) {
}
#endif

#if !TARGET_OS_WATCH
// UIKit-only declaration: the type in its signature does not exist on macOS,
// so the whole declaration is dropped rather than just its body. Guarding
// only the body would leave a signature naming an unknown type.
#if !TARGET_OS_OSX
void CN1ShowLaunchPlaceholder(UIWindow *window) {
// UIKit-only helper. AppKit's equivalent is a different API rather than a
// renamed one, so this is inert on the native macOS port until it is ported.
#if TARGET_OS_OSX
#else
#if defined(CN1_DISABLE_LAUNCH_PLACEHOLDER) || defined(CN1_USE_SPLASH_SCREEN) || TARGET_OS_MACCATALYST
    // A Mac window appears instantly, and CN1_USE_SPLASH_SCREEN draws its own
    // splash directly into the GL surface; in both cases the placeholder
    // would only hide content.
#else
    if (cn1LaunchPlaceholderDone || cn1LaunchPlaceholderView != nil || window == nil) {
        return;
    }
    CN1View *placeholder = [[CN1View alloc] initWithFrame:window.bounds];
    placeholder.autoresizingMask = UIViewAutoresizingFlexibleWidth | UIViewAutoresizingFlexibleHeight;
    placeholder.userInteractionEnabled = NO;
    if (@available(iOS 13.0, *)) {
#if TARGET_OS_TV
        placeholder.backgroundColor = [UIColor whiteColor];
#else
        placeholder.backgroundColor = [UIColor systemBackgroundColor];
#endif
    } else {
        placeholder.backgroundColor = [UIColor whiteColor];
    }
    // Prefer the image the launch storyboard shows, rendered the same way
    // (centered at natural size, matching its contentMode=center image view)
    // so the handoff from the system launch screen is seamless. Fall back to
    // the primary app icon when it isn't bundled, e.g. a custom storyboard.
    CN1Image *icon = [CN1Image imageNamed:@"Launch.Foreground.png"];
    BOOL isRawIcon = NO;
    if (icon == nil) {
        NSDictionary *icons = [[NSBundle mainBundle] objectForInfoDictionaryKey:@"CFBundleIcons"];
        NSArray *iconFiles = [[icons objectForKey:@"CFBundlePrimaryIcon"] objectForKey:@"CFBundleIconFiles"];
        if ([iconFiles isKindOfClass:[NSArray class]] && [iconFiles count] > 0) {
            icon = [CN1Image imageNamed:(NSString*)[iconFiles lastObject]];
        }
        isRawIcon = YES;
    }
    if (icon != nil) {
        UIImageView *iconView = [[UIImageView alloc] initWithImage:icon];
        if (isRawIcon) {
            // Bundle icons are square PNGs without the home-screen mask;
            // round them so the placeholder reads as "the app icon".
            CGFloat side = MIN(icon.size.width, icon.size.height);
            side = MIN(side, (CGFloat)152);
            iconView.frame = CGRectMake(0, 0, side, side);
            iconView.contentMode = UIViewContentModeScaleAspectFill;
            iconView.layer.cornerRadius = side * 0.2237f;
            iconView.layer.masksToBounds = YES;
            if (@available(iOS 13.0, *)) {
                iconView.layer.cornerCurve = kCACornerCurveContinuous;
            }
        }
        iconView.center = CGPointMake(CGRectGetMidX(placeholder.bounds), CGRectGetMidY(placeholder.bounds));
        iconView.autoresizingMask = UIViewAutoresizingFlexibleLeftMargin | UIViewAutoresizingFlexibleRightMargin
                | UIViewAutoresizingFlexibleTopMargin | UIViewAutoresizingFlexibleBottomMargin;
        [placeholder addSubview:iconView];
#ifndef CN1_USE_ARC
        [iconView release];
#endif
    }
    [window addSubview:placeholder];
    // the static keeps ownership; released when the dismissal fade completes
    cn1LaunchPlaceholderView = placeholder;
    // Safety net: if the first frame never presents (EDT wedged before the
    // first paint) drop the placeholder rather than masking the app forever.
    dispatch_after(dispatch_time(DISPATCH_TIME_NOW, (int64_t)(10 * NSEC_PER_SEC)), dispatch_get_main_queue(), ^{
        CN1DismissLaunchPlaceholder();
    });
#endif
#endif
}
#endif
#endif

// Last touch positions.  Helpful to know on the iPad when some popover stuff
// needs a source rect that the java API doesn't pass through.
int CN1lastTouchX=0;
int CN1lastTouchY=0;
BOOL skipNextTouch = NO;

// A flag to enable/disable the CN1TapGestureRecognizer for handling pointer events
// The new way of handing pointer events is with the gesture recognizer rather 
// than directly in the view controller because it can catch all events without
// consuming them, so it plays nicer with native peer components.
// This flag is turned on by [CN1TapGestureRecognizer install:]
BOOL CN1useTapGestureRecognizer=NO;

extern void repaintUI();
extern NSDate* currentDatePickerDate;
extern JAVA_LONG currentDatePickerDuration;
extern bool datepickerPopover;
extern bool galleryPopover;
//int lastWindowSize = -1;
extern void stringEdit(int finished, int cursorPos, NSString* text);

// important, this must stay as NO for the iphone builder to work properly during translation
BOOL vkbAlwaysOpen = NO;
BOOL viewDidAppearRepaint = YES;
_Atomic JAVA_BOOLEAN lowMemoryMode = 0;

static CGAffineTransform currentMutableTransform;
static BOOL currentMutableTransformSet = NO;

// keyboard width and height.  Updated when keyboard is shown and hidden
int vkbHeight = 0;
int vkbWidth = 0;

NSMutableArray* touchesArray = nil;

int nextPowerOf2(int val) {
    int i;
    for(i = 8 ; i < val ; i *= 2);
    return i;
}

int displayWidth = -1;
int displayHeight = -1;
BOOL CN1_blockPaste=NO;
BOOL CN1_blockCut=NO;
BOOL CN1_blockCopy=NO;
JAVA_INT safeLeft = 0;
JAVA_INT safeRight = 0;
JAVA_INT safeTop = 0;
JAVA_INT safeBottom = 0;

JAVA_INT getSafeLeft() {
    return safeLeft;
}

JAVA_INT getSafeRight() {
    return safeRight;
}

JAVA_INT getSafeBottom() {
    return safeBottom;
}

JAVA_INT getSafeTop() {
    return safeTop;
}

#if !TARGET_OS_WATCH
CN1View *editingComponent;

#if TARGET_OS_MACCATALYST
/*
 * Moves an editor that had to start before its window's scene existed.
 *
 * Editing can begin in the same event dispatch turn as Window.show(), and the scene
 * is granted asynchronously -- so CN1MacWindowEditingHostView() can be nil while a
 * secondary window is genuinely the requested host. The editor went to the main
 * controller's view and stayed there, visible and typeable in the wrong window,
 * because adoption never revisited it. Called from CN1MacWindowSceneConnected.
 */
void CN1MacWindowReattachEditor(CN1View* host) {
    if (host == nil || editingComponent == nil) {
        return;
    }
    if (editingComponent.superview == host) {
        return;
    }
    [editingComponent removeFromSuperview];
    [host addSubview:editingComponent];
    [editingComponent becomeFirstResponder];
    [editingComponent setNeedsDisplay];
}
#endif

// Currently used only for datepicker but could be used for
// other things.  A persistent reference to the action sheet
// so that it can be resized and manipulated as necessary
// on things like orientation changes.
CN1View *currentActionSheet;
#endif

float editCompoentX, editCompoentY, editCompoentW, editCompoentH;
int editComponentPadTop, editComponentPadLeft;
BOOL firstTime = YES;
BOOL retinaBug;
float scaleValue = 1;
extern BOOL isAppSuspended;

#if !TARGET_OS_WATCH
static void updateDisplayMetricsFromView(CN1View *view) {
    if (view == nil) {
        return;
    }
    displayWidth = (int)(view.bounds.size.width * scaleValue);
    displayHeight = (int)(view.bounds.size.height * scaleValue);
}
#endif

// On iPad with UIScene, view.bounds (and even window.bounds) can transiently
// be in the snapshot orientation between sceneDidEnterBackground and the
// first post-foreground layout pass. Cross-check against the windowScene's
// interfaceOrientation -- which reflects what the user actually sees -- and
// swap the dimensions if they contradict it, for a full screen window: the
// aspect of any other says nothing about the orientation. Without this, sampling bounds
// during the foreground transition publishes a swapped-dimension
// screenSizeChanged event between stop and start (issue #4767).
#if !TARGET_OS_WATCH
static CGSize cn1OrientationCorrectSize(CN1View *view) {
    CGSize size = view.bounds.size;
#if TARGET_OS_MACCATALYST || TARGET_OS_TV
    // Mac Catalyst windows are user-resizable and don't have a true device
    // orientation; tvOS likewise has no device orientation. Trust the view bounds.
    return size;
#else
#if __IPHONE_OS_VERSION_MAX_ALLOWED >= 130000
    if (@available(iOS 13.0, *)) {
        // An iOS app running on Apple Silicon ("Designed for iPad", reported by
        // isiOSAppOnMac) is NOT a Mac Catalyst build -- TARGET_OS_MACCATALYST is
        // false here -- yet it presents in a freely resizable Mac window. The
        // orientation cross-check below assumes scene.interfaceOrientation agrees
        // with the window's aspect once UIKit settles, the only disagreement being
        // a transient mid-rotation snapshot on a physical iPad (issue #4767). On
        // Mac the reported orientation and the window aspect diverge permanently,
        // so the swap fires forever and lays the form out sideways into the window
        // -- the squished initial presentation in issue #5278. Trust the raw
        // bounds there, exactly as the Mac Catalyst / tvOS branch above does.
        if (@available(iOS 14.0, *)) {
            if ([[NSProcessInfo processInfo] isiOSAppOnMac]) {
                return size;
            }
        }
        UIWindowScene *scene = view.window.windowScene;
        // The reported orientation is the screen's. A window that shares an iPad's screen -- Stage
        // Manager, Split View, Slide Over -- has whatever shape the user gave it, a landscape
        // window on a portrait iPad included, and swapping its sides laid the form out for a
        // window of the other shape, stretched into this one. Only a view that fills the screen,
        // either way round, can be caught in the wrong orientation.
        if (scene != nil) {
            CGSize screen = scene.screen.bounds.size;
            if (fabs(MIN(size.width, size.height) - MIN(screen.width, screen.height)) > 1
                    || fabs(MAX(size.width, size.height) - MAX(screen.width, screen.height)) > 1) {
                return size;
            }
        }
        if (scene != nil) {
            UIInterfaceOrientation o = scene.interfaceOrientation;
            if (o != UIInterfaceOrientationUnknown) {
                BOOL shouldBePortrait = UIInterfaceOrientationIsPortrait(o);
                BOOL isPortrait = size.height >= size.width;
                if (shouldBePortrait != isPortrait) {
                    return CGSizeMake(size.height, size.width);
                }
            }
        }
    }
#endif
    return size;
#endif
}
#endif
BOOL forceSlideUpField;

// UIScrollView subclass used solely to receive the status-bar tap
// (scrollViewShouldScrollToTop:) on iOS. Verified against iOS 26 simulator:
// the scene receives UIStatusBarTapAction but UIKit only routes it to a
// scroll view that passes a strict combination of checks --
//   * frame intersects the status-bar strip (so we pin frame to that
//     strip rather than the whole view; a full-screen frame caused iOS
//     to skip the dispatch entirely).
//   * alpha == 1.0 (fully transparent backgroundColor still counts as
//     visible; alpha == 0 / 0.004 was rejected by iOS 13+).
//   * pointInside returns YES at the tap location (default behavior with
//     a strip-shaped frame is exactly what we want).
//   * scrollsToTop=YES, scrollEnabled=YES, !hidden, contentOffset.y > 0,
//     contentSize > bounds.
// layoutSubviews keeps contentSize one point larger than the bounds so the
// "must be scrollable" check passes regardless of how the strip resizes
// on rotation / safe-area changes.
#if !TARGET_OS_WATCH
// UIKit-only declaration: the type in its signature does not exist on macOS,
// so the whole declaration is dropped rather than just its body. Guarding
// only the body would leave a signature naming an unknown type.
#if !TARGET_OS_OSX
@interface CN1StatusBarTapProxyView : UIScrollView
@end
#endif
// UIKit-only declaration: the type in its signature does not exist on macOS,
// so the whole declaration is dropped rather than just its body. Guarding
// only the body would leave a signature naming an unknown type.
#if !TARGET_OS_OSX
@implementation CN1StatusBarTapProxyView
- (void)layoutSubviews {
// UIKit-only helper. AppKit's equivalent is a different API rather than a
// renamed one, so this is inert on the native macOS port until it is ported.
#if TARGET_OS_OSX
#else
    [super layoutSubviews];
    CGSize sz = self.bounds.size;
    if (sz.width < 1) sz.width = 1;
    if (sz.height < 1) sz.height = 1;
    self.contentSize = CGSizeMake(sz.width, sz.height + 1);
    if (self.contentOffset.y <= 0) {
        self.contentOffset = CGPointMake(0, 1);
    }
#endif
}
@end
#endif
#endif

// The status-bar tap proxy is a UIScrollView subclass, and macOS has no status
// bar for it to sit under -- the same reason watchOS falls back to id here.
#if !TARGET_OS_WATCH && !TARGET_OS_OSX
static CN1StatusBarTapProxyView *cn1StatusBarTapProxy = nil;
#else
static id cn1StatusBarTapProxy = nil;
#endif

// Diagnostic counters for the status-bar tap-to-scroll-to-top path. Exposed
// to Java via Display.getProperty("cn1.iosStatusBarTap.*") so users can
// confirm whether iOS actually delivered the scroll-to-top message and
// what coordinates were synthesized into CodenameOne. Useful when the
// gesture appears to do nothing on a device but works in the simulator.
static int cn1StatusBarTapCount = 0;
static double cn1StatusBarTapLastEpochMillis = 0;
static int cn1StatusBarTapLastX = -1;
static int cn1StatusBarTapLastY = -1;

int cn1GetStatusBarTapCount() { return cn1StatusBarTapCount; }
double cn1GetStatusBarTapLastEpochMillis() { return cn1StatusBarTapLastEpochMillis; }
int cn1GetStatusBarTapLastX() { return cn1StatusBarTapLastX; }
int cn1GetStatusBarTapLastY() { return cn1StatusBarTapLastY; }
BOOL cn1IsStatusBarTapProxyInstalled() {
// UIKit-only helper. AppKit's equivalent is a different API rather than a
// renamed one, so this is inert on the native macOS port until it is ported.
#if TARGET_OS_OSX
    return NO;
#else
#if TARGET_OS_WATCH
    return NO;
#else
    return cn1StatusBarTapProxy != nil && cn1StatusBarTapProxy.superview != nil;
#endif
#endif
}

// Forward declarations -- the actual definitions of pointerPressedC and
// pointerReleasedC live further down in this file, but cn1FireStatusBarTap
// (defined immediately below so it sits next to the static counter state it
// drives) needs to call them.
extern void pointerPressedC(int* x, int* y, int length);
extern void pointerReleasedC(int* x, int* y, int length);

// Fires the same diagnostic-counter bump and synthesized pointer event the
// scrollViewShouldScrollToTop: delegate dispatches. Exposed so an
// instrumented native interface can drive the path from a screenshot test
// without waiting for a real status-bar tap.
void cn1FireStatusBarTap() {
// UIKit-only helper. AppKit's equivalent is a different API rather than a
// renamed one, so this is inert on the native macOS port until it is ported.
#if TARGET_OS_OSX
#else
    int xArray[1];
    int yArray[1];
    xArray[0] = displayWidth / 2;
    // y=0 lands above CN1's StatusBar Container -- the form has a small
    // top padding/margin (typically ~9pt; 27px at 3x) before the toolbar
    // starts. We synthesize the tap at the middle of safeAreaInsets.top
    // (in native pixels) to land squarely inside the StatusBar bar that
    // Toolbar.initTitleBarStatus creates, so its pointer-released listener
    // (which scrolls the form to top) actually fires.
    CGFloat statusBarPoints = 22.0;
#if !TARGET_OS_WATCH
    if (cn1StatusBarTapProxy != nil && cn1StatusBarTapProxy.window != nil) {
        if (@available(iOS 11.0, *)) {
            CGFloat top = cn1StatusBarTapProxy.window.safeAreaInsets.top;
            if (top > 0) {
                statusBarPoints = top;
            }
        }
    }
#endif
    // scaleValue is the device pixel scale (1, 2, 3 on iOS); displayWidth
    // is already in native pixels, so multiply points by scaleValue to
    // stay in the same coordinate system.
    int statusBarPxNative = (int)(statusBarPoints * scaleValue);
    // Aim for the middle of the safe-area top strip; fall back to 30 if
    // the math degenerated.
    yArray[0] = statusBarPxNative > 6 ? statusBarPxNative / 2 : 30;
    cn1StatusBarTapCount++;
    cn1StatusBarTapLastEpochMillis = [[NSDate date] timeIntervalSince1970] * 1000.0;
    cn1StatusBarTapLastX = xArray[0];
    cn1StatusBarTapLastY = yArray[0];
    pointerPressedC(xArray, yArray, 1);
    pointerReleasedC(xArray, yArray, 1);
    // Re-arm the proxy for the NEXT status-bar tap. iOS only routes the tap to
    // a scroll view whose contentOffset.y > 0 ("scrolled away from top"); after
    // it dispatches scrollViewShouldScrollToTop: it settles the proxy back to
    // the top. Doing the reset synchronously here (we are called from inside
    // that delegate while UIKit is still mid-tap) gets clobbered, so the proxy
    // stays at offset 0 and iOS never delivers a second tap until the next
    // viewDidAppear re-pins it -- the "scroll-to-top only works once per Form"
    // bug (#5163). Bouncing the reset to the next main-queue turn lets UIKit
    // finish the gesture first so the (0,1) re-arm actually sticks.
#if !TARGET_OS_WATCH
    dispatch_async(dispatch_get_main_queue(), ^{
        if (cn1StatusBarTapProxy != nil) {
            cn1StatusBarTapProxy.contentOffset = CGPointMake(0, 1);
        }
    });
#endif
#endif
}


// 1 for portrait lock, and 2 for landscape lock
int orientationLock = 0;
int upsideDownMultiplier = -1;
int currentlyEditingMaxLength;
BOOL currentlyReturnExitsEditing = NO;

#ifndef CN1_USE_ARC
NSAutoreleasePool *globalCodenameOnePool;
#endif
void initVMImpl() {
#ifndef CN1_USE_ARC
    // initialize an auto release pool for the CodenameOne main thread
    globalCodenameOnePool = [[NSAutoreleasePool alloc] init];
#endif
}

void deinitVMImpl() {
#ifndef CN1_USE_ARC
    [globalCodenameOnePool release];
#endif
}

extern void pointerPressed(int* x, int* y, int length);
extern void pointerDragged(int* x, int* y, int length);
extern void pointerReleased(int* x, int* y, int length);
#if !TARGET_OS_WATCH
// UIKit-only declaration: the type in its signature does not exist on macOS,
// so the whole declaration is dropped rather than just its body. Guarding
// only the body would leave a signature naming an unknown type.
#if !TARGET_OS_OSX
extern void cn1CapturePointerMetadata(UITouch* touch);
#endif
#endif
extern void pointerWheelMovedCallback(int x, int y, int scrollX, int scrollY,
                                      int precise, int modifiers);
extern void pinchMagnifyCallback(float scale, int x, int y);
extern void CN1MacPinchBegin(void);
extern void CN1MacPinchRelease(int x, int y);
extern void rotationGestureCallback(float radians, int x, int y);
extern void screenSizeChanged(int width, int height);
extern void keyPressedNative(int keyCode);
extern void keyReleasedNative(int keyCode);
extern void pointerHoverPressedNative(int x, int y);
extern void pointerHoverNative(int x, int y);
extern void pointerHoverReleasedNative(int x, int y);

// Sentinel keycodes forwarded to IOSImplementation for non-printable hardware
// keys. Values match IOS_IMPL_KEY_* in IOSImplementation.java and the Android
// DROID_IMPL_KEY_* sentinels so cross-platform key handlers can match either.
#define CN1_IOS_KEY_LEFT        (-23446)
#define CN1_IOS_KEY_RIGHT       (-23447)
#define CN1_IOS_KEY_UP          (-23448)
#define CN1_IOS_KEY_DOWN        (-23449)
#define CN1_IOS_KEY_BACKSPACE   (-23453)
#define CN1_IOS_KEY_ENTER       (-23460)
#define CN1_IOS_KEY_TAB         (-23461)
#define CN1_IOS_KEY_ESCAPE      (-23462)
#define CN1_IOS_KEY_HOME        (-23463)
#define CN1_IOS_KEY_END         (-23464)
#define CN1_IOS_KEY_PAGE_UP     (-23465)
#define CN1_IOS_KEY_PAGE_DOWN   (-23466)
#define CN1_IOS_KEY_INSERT      (-23467)
#define CN1_IOS_KEY_FORWARD_DEL (-23468)
#define CN1_IOS_KEY_F1          (-23469)
#define CN1_IOS_KEY_F2          (-23470)
#define CN1_IOS_KEY_F3          (-23471)
#define CN1_IOS_KEY_F4          (-23472)
#define CN1_IOS_KEY_F5          (-23473)
#define CN1_IOS_KEY_F6          (-23474)
#define CN1_IOS_KEY_F7          (-23475)
#define CN1_IOS_KEY_F8          (-23476)
#define CN1_IOS_KEY_F9          (-23477)
#define CN1_IOS_KEY_F10         (-23478)
#define CN1_IOS_KEY_F11         (-23479)
#define CN1_IOS_KEY_F12         (-23480)

// Codename One's Display.MEDIA_KEY_PLAY_PAUSE value, forwarded for the Apple TV remote play/pause.
#define CN1_IOS_KEY_PLAY_PAUSE  (25)

#if TARGET_OS_TV
// Translate an Apple TV Siri Remote button (UIPressType) into the framework key code. The remote
// delivers these via UIPress.type rather than UIPress.key. Menu maps to the back/escape key,
// Select to enter, the directional buttons to the arrow keys and play/pause to the media key.
static int cn1MapUIPressTypeToKeyCode(UIPressType type) {
// UIKit-only helper. AppKit's equivalent is a different API rather than a
// renamed one, so this is inert on the native macOS port until it is ported.
#if TARGET_OS_OSX
    return 0;
#else
    switch (type) {
        case UIPressTypeUpArrow:
            return CN1_IOS_KEY_UP;
        case UIPressTypeDownArrow:
            return CN1_IOS_KEY_DOWN;
        case UIPressTypeLeftArrow:
            return CN1_IOS_KEY_LEFT;
        case UIPressTypeRightArrow:
            return CN1_IOS_KEY_RIGHT;
        case UIPressTypeSelect:
            return CN1_IOS_KEY_ENTER;
        case UIPressTypeMenu:
            return CN1_IOS_KEY_ESCAPE;
        case UIPressTypePlayPause:
            return CN1_IOS_KEY_PLAY_PAUSE;
        default:
            return 0;
    }
#endif
}
#endif

// Translate a UIKey from a hardware keyboard into the integer the framework
// expects: a negative sentinel for non-printable keys, a unicode codepoint for
// printable characters, or 0 if we don't recognize the key.
#if !TARGET_OS_WATCH
/* Not static: the Mac Catalyst window controller needs the same mapping, and
 * duplicating a hundred-case switch would let the two drift apart. */
// UIKit-only declaration: the type in its signature does not exist on macOS,
// so the whole declaration is dropped rather than just its body. Guarding
// only the body would leave a signature naming an unknown type.
#if !TARGET_OS_OSX
int cn1MapUIKeyToKeyCode(UIKey *key) API_AVAILABLE(ios(13.4)) {
// UIKit-only helper. AppKit's equivalent is a different API rather than a
// renamed one, so this is inert on the native macOS port until it is ported.
#if TARGET_OS_OSX
    return 0;
#else
    switch (key.keyCode) {
        case UIKeyboardHIDUsageKeyboardReturnOrEnter:
        case UIKeyboardHIDUsageKeypadEnter:
            return CN1_IOS_KEY_ENTER;
        case UIKeyboardHIDUsageKeyboardTab:
            return CN1_IOS_KEY_TAB;
        case UIKeyboardHIDUsageKeyboardEscape:
            return CN1_IOS_KEY_ESCAPE;
        case UIKeyboardHIDUsageKeyboardDeleteOrBackspace:
            return CN1_IOS_KEY_BACKSPACE;
        case UIKeyboardHIDUsageKeyboardDeleteForward:
            return CN1_IOS_KEY_FORWARD_DEL;
        case UIKeyboardHIDUsageKeyboardInsert:
            return CN1_IOS_KEY_INSERT;
        case UIKeyboardHIDUsageKeyboardHome:
            return CN1_IOS_KEY_HOME;
        case UIKeyboardHIDUsageKeyboardEnd:
            return CN1_IOS_KEY_END;
        case UIKeyboardHIDUsageKeyboardPageUp:
            return CN1_IOS_KEY_PAGE_UP;
        case UIKeyboardHIDUsageKeyboardPageDown:
            return CN1_IOS_KEY_PAGE_DOWN;
        case UIKeyboardHIDUsageKeyboardLeftArrow:
            return CN1_IOS_KEY_LEFT;
        case UIKeyboardHIDUsageKeyboardRightArrow:
            return CN1_IOS_KEY_RIGHT;
        case UIKeyboardHIDUsageKeyboardUpArrow:
            return CN1_IOS_KEY_UP;
        case UIKeyboardHIDUsageKeyboardDownArrow:
            return CN1_IOS_KEY_DOWN;
        case UIKeyboardHIDUsageKeyboardF1:  return CN1_IOS_KEY_F1;
        case UIKeyboardHIDUsageKeyboardF2:  return CN1_IOS_KEY_F2;
        case UIKeyboardHIDUsageKeyboardF3:  return CN1_IOS_KEY_F3;
        case UIKeyboardHIDUsageKeyboardF4:  return CN1_IOS_KEY_F4;
        case UIKeyboardHIDUsageKeyboardF5:  return CN1_IOS_KEY_F5;
        case UIKeyboardHIDUsageKeyboardF6:  return CN1_IOS_KEY_F6;
        case UIKeyboardHIDUsageKeyboardF7:  return CN1_IOS_KEY_F7;
        case UIKeyboardHIDUsageKeyboardF8:  return CN1_IOS_KEY_F8;
        case UIKeyboardHIDUsageKeyboardF9:  return CN1_IOS_KEY_F9;
        case UIKeyboardHIDUsageKeyboardF10: return CN1_IOS_KEY_F10;
        case UIKeyboardHIDUsageKeyboardF11: return CN1_IOS_KEY_F11;
        case UIKeyboardHIDUsageKeyboardF12: return CN1_IOS_KEY_F12;
        default: {
            // Standalone modifier presses (Shift / Control / Option / Command /
            // CapsLock) carry no characters; let the responder chain handle them.
            NSString *chars = key.characters;
            if (chars.length == 0) {
                return 0;
            }
            unichar c = [chars characterAtIndex:0];
            if (c == 0) {
                return 0;
            }
            return (int)c;
        }
    }
#endif
}
#endif
#endif

/* Identity of the physical control behind a press, deliberately NOT its CN1
 * keycode. cn1MapUIKeyToKeyCode is many-to-one -- Return and keypad Enter both
 * become CN1_IOS_KEY_ENTER, and a keypad digit produces the same codepoint as
 * its top-row twin -- so ownership keyed by the CN1 code cannot tell two such
 * presses apart, and one key's release would be handed to the other key's
 * owner. The HID usage is per physical key.
 *
 * The three sources are namespaced so they can share one set without ever
 * colliding: a HID usage, a tvOS remote button (which carries no UIKey at all),
 * and, only when neither exists, the mapped CN1 code -- tracked imprecisely
 * beats untracked, an untracked press being the stuck repeat timer this whole
 * mechanism exists to prevent. Every value involved is far below the namespace
 * stride.
 *
 * Not static: the Mac Catalyst window controller keys its own ownership set the
 * same way, and two copies of this rule would drift. */
#if !TARGET_OS_WATCH
#if !TARGET_OS_OSX
#define CN1_PRESS_ID_HID_KEY        0x1000000LL
#define CN1_PRESS_ID_REMOTE_BUTTON  0x2000000LL
#define CN1_PRESS_ID_MAPPED_CODE    0x3000000LL

long long cn1PressIdentity(UIPress *press, int code) API_AVAILABLE(ios(13.4)) {
    UIKey *key = press.key;
    if (key != nil && key.keyCode != 0) {
        return CN1_PRESS_ID_HID_KEY + (long long) key.keyCode;
    }
#if TARGET_OS_TV
    if (key == nil) {
        return CN1_PRESS_ID_REMOTE_BUTTON + (long long) press.type;
    }
#endif
    return CN1_PRESS_ID_MAPPED_CODE + (long long) code;
}
#endif
#endif

void pointerPressedC(int* x, int* y, int length) {
    //CN1Log(@"pointerPressedC started");
    pointerPressed(x, y, length);
    //CN1Log(@"pointerPressedC finished");
}

void pointerDraggedC(int* x, int* y, int length) {
    //CN1Log(@"pointerDraggedC started");
    pointerDragged(x, y, length);
    //CN1Log(@"pointerDraggedC finished");
}
void pointerReleasedC(int* x, int* y, int length) {
    //CN1Log(@"pointerReleasedC started");
    pointerReleased(x, y, length);
    //CN1Log(@"pointerReleasedC finished");
}
void screenSizeChangedC(int width, int height) {
    //CN1Log(@"screenSizeChangedC started");
    screenSizeChanged(width, height);
    //CN1Log(@"screenSizeChangedC finished");
}

void* Java_com_codename1_impl_ios_IOSImplementation_createImageImpl
(void* data, int dataLength, int* widthAndHeightReturnValue) {
    //CN1Log(@"Java_com_codename1_impl_ios_IOSImplementation_createImageImpl started for dataLength %i", dataLength);
    if (widthAndHeightReturnValue != NULL) {
        widthAndHeightReturnValue[0] = 0;
        widthAndHeightReturnValue[1] = 0;
    }
    NSData* nd = data != NULL && dataLength > 0 ? [NSData dataWithBytes:data length:dataLength] : nil;
    __block CN1Image* img = nil;
#if TARGET_OS_WATCH
    // watchOS image decoding is main-thread-affine in this host. The CN1SS
    // websocket callback can arrive off-main, so decode synchronously on the
    // main queue instead of returning a zero-size GLUIImage.
    void (^decodeImageData)(void) = ^{
        img = CN1AppleImageWithDataCompat(nd);
#ifndef CN1_USE_ARC
        [img retain];
#endif
    };
    if ([NSThread isMainThread]) {
        decodeImageData();
    } else {
        CN1_YIELD_THREAD;
        dispatch_sync(dispatch_get_main_queue(), decodeImageData);
        CN1_RESUME_THREAD;
    }
#else
    img = CN1AppleImageWithDataCompat(nd); // mrr: no block in this branch; the watch-only block above is not compiled
#endif
    if (img == nil) {
#if TARGET_OS_WATCH
        const unsigned char *bytes = data;
        unsigned int b0 = data != NULL && dataLength > 0 ? bytes[0] : 0;
        unsigned int b1 = data != NULL && dataLength > 1 ? bytes[1] : 0;
        unsigned int b2 = data != NULL && dataLength > 2 ? bytes[2] : 0;
        unsigned int b3 = data != NULL && dataLength > 3 ? bytes[3] : 0;
        NSLog(@"CN1SS:ERR:watch PNG decode failed length=%d magic=%02x%02x%02x%02x",
              dataLength, b0, b1, b2, b3);
#endif
        return NULL;
    }
    widthAndHeightReturnValue[0] = (int)img.size.width;
    widthAndHeightReturnValue[1] = (int)img.size.height;
    //CN1Log(@"Java_com_codename1_impl_ios_IOSImplementation_createImageImpl finished width %i, height %i", (int)widthAndHeightReturnValue[0], (int)widthAndHeightReturnValue[1]);
    if (widthAndHeightReturnValue[0] <= 0 || widthAndHeightReturnValue[1] <= 0) {
#if TARGET_OS_WATCH
        NSLog(@"CN1SS:ERR:watch PNG decode produced invalid size length=%d size=%dx%d",
              dataLength, widthAndHeightReturnValue[0], widthAndHeightReturnValue[1]);
#endif
#ifndef CN1_USE_ARC
        [img release];
#endif
        return NULL;
    }

#ifndef CN1_USE_ARC
    GLUIImage *result = [[GLUIImage alloc] initWithImage:img];
#if TARGET_OS_WATCH
    [img release];
#endif
    return result;
#else
    return (__bridge void*)[[GLUIImage alloc] initWithImage:img];
#endif
}

void Java_com_codename1_impl_ios_IOSImplementation_setImageName(void* nativeImage, const char* name) {
#ifndef CN1_USE_ARC
    GLUIImage* img = (GLUIImage*)nativeImage;
#else
    GLUIImage* img = (__bridge GLUIImage*)nativeImage;
#endif
    if(name != nil) {
        [img setName:[NSString stringWithUTF8String:name]];
    }
}

int isIPad() {
#if TARGET_OS_WATCH
    return 0;
#elif TARGET_OS_OSX
    // Reported as a tablet, which is what Display.isTablet() is asking and what
    // the framework uses to pick between phone and large-screen layouts. Mac
    // Catalyst answers the same way, because it runs under the iPad idiom, so
    // both Mac ports lay out alike.
    return 1;
#else
    return UI_USER_INTERFACE_IDIOM() == UIUserInterfaceIdiomPad;
#endif
}

#if TARGET_OS_WATCH || TARGET_OS_OSX
// There is no iOS version to compare against on macOS, and every one of these
// checks asks "is this at least iOS N" for an N long past. Answering NO to
// "less than" makes each of them true, which is the honest reading: the
// capability they gate on is present.
#define SYSTEM_VERSION_LESS_THAN(v)                 (NO)
#else
#define SYSTEM_VERSION_LESS_THAN(v)                 ([[[UIDevice currentDevice] systemVersion] compare:v options:NSNumericSearch] == NSOrderedAscending)
#endif

int cn1IsIOS8 = -1;
int cn1IsIOS8_2 = -1;
int cn1IsIOS10 = -1;
BOOL isIOS10() {
    if (cn1IsIOS10 < 0) {
        cn1IsIOS10 = !SYSTEM_VERSION_LESS_THAN(@"10.0") ? 1:0;
    }
    return cn1IsIOS10 > 0;
}

BOOL isIOS8() {
    if (cn1IsIOS8 < 0) {
        cn1IsIOS8 = !SYSTEM_VERSION_LESS_THAN(@"8.0") ? 1:0;
    }
    return cn1IsIOS8 > 0;
}
BOOL isIOS8_2() {
    if (cn1IsIOS8_2 < 0) {
        cn1IsIOS8_2 = !SYSTEM_VERSION_LESS_THAN(@"8.2") ? 1:0;
    }
    return cn1IsIOS8_2 > 0;
}

BOOL isVKBAlwaysOpen() {
#if TARGET_OS_OSX
    // There is no virtual keyboard on a Mac, so it is never open.
    return NO;
#else
    if(vkbAlwaysOpen) {
        if(isIOS8() && !isIPad() && displayWidth > displayHeight) {
            return NO;
        }
#if !TARGET_OS_WATCH && !TARGET_OS_TV
        else if (!isIOS8() && !isIPad() && ([[UIApplication sharedApplication] statusBarOrientation] == UIInterfaceOrientationLandscapeLeft || [[UIApplication sharedApplication] statusBarOrientation] == UIInterfaceOrientationLandscapeRight)) {
            // iOS 7 needs a more specific check to find out if we are in landscape mode
            return NO;
        }
#endif
        return YES;
    }
    return NO;
#endif
}


#if !TARGET_OS_WATCH
// UIKit-only declaration: the type in its signature does not exist on macOS,
// so the whole declaration is dropped rather than just its body. Guarding
// only the body would leave a signature naming an unknown type.
#if !TARGET_OS_OSX
// The done-button colour as the EDT reads it, so the main-queue block that
// builds the toolbar need not enter Java (it runs while the EDT is parked).
// Autoreleased into the caller's pool, which outlives the dispatch_sync.
static NSString* cn1_doneButtonTint(CN1_THREAD_STATE_SINGLE_ARG) {
#if TARGET_OS_OSX
    return nil;
#else
    enteringNativeAllocations();
    JAVA_OBJECT d = com_codename1_ui_Display_getInstance__(threadStateData);
    JAVA_OBJECT pkey = fromNSString(threadStateData, @"ios.doneButtonColor");
    JAVA_OBJECT pvalue = com_codename1_ui_Display_getProperty___java_lang_String_java_lang_String_R_java_lang_String(threadStateData, d, pkey, JAVA_NULL);
    NSString* r = pvalue != JAVA_NULL ? toNSString(threadStateData, pvalue) : nil;
    finishedNativeAllocations();
    return r;
#endif
}

static void cn1_applyDoneButtonTint(UIBarButtonItem* btn, NSString* tint) {
#if !TARGET_OS_OSX
    if (tint != nil) {
        btn.tintColor = UIColorFromRGB([tint intValue], 255);
    }
#endif
}

void cn1_setStyleDoneButton(CN1_THREAD_STATE_MULTI_ARG UIBarButtonItem* btn) {
// UIKit-only helper. AppKit's equivalent is a different API rather than a
// renamed one, so this is inert on the native macOS port until it is ported.
#if TARGET_OS_OSX
#else
    enteringNativeAllocations();
    JAVA_OBJECT d = com_codename1_ui_Display_getInstance__(threadStateData);
    JAVA_OBJECT pkey = fromNSString(threadStateData, @"ios.doneButtonColor");
    JAVA_OBJECT pvalue = com_codename1_ui_Display_getProperty___java_lang_String_java_lang_String_R_java_lang_String(threadStateData, d, pkey, JAVA_NULL);
    
    if (pvalue != JAVA_NULL) {
        NSString* nstr = toNSString(threadStateData, pvalue);
        btn.tintColor = UIColorFromRGB([nstr intValue], 255);
    }
    finishedNativeAllocations();
#endif
}
#endif
#endif



#if !TARGET_OS_OSX && !TARGET_OS_WATCH
// A keyboard with no Return key: the toolbar is the only place its Next or Done
// can live.
static BOOL cn1IsPadKeyboard(UIKeyboardType type) {
    return type == UIKeyboardTypeDecimalPad
        || type == UIKeyboardTypePhonePad
        || type == UIKeyboardTypeNumberPad;
}

static BOOL cn1ExplicitKeyboardAction(void) {
#ifndef NEW_CODENAME_ONE_VM
    return com_codename1_impl_ios_TextEditUtil_isExplicitKeyboardAction__();
#else
    return com_codename1_impl_ios_TextEditUtil_isExplicitKeyboardAction___R_boolean(CN1_THREAD_GET_STATE_PASS_SINGLE_ARG);
#endif
}

// Whether such a keyboard gets the toolbar on this device. An iPad's docked
// number pad is a full keyboard with a Return key, so it is left alone; its
// floating keyboard is not, and nothing here can tell the two apart, so a field
// that chose its action with "nextButton"/"doneButton" gets the toolbar on an
// iPad whichever keyboard is up -- beside a Return key when it is the docked one.
static BOOL cn1PadKeyboardNeedsToolbar(UIKeyboardType type) {
    return cn1IsPadKeyboard(type) && (!isIPad() || cn1ExplicitKeyboardAction());
}

// The developer's choice (showToolbar), minus landscape -- except where the
// toolbar is the keyboard's only action key. Unused on tvOS, which has no toolbar.
__attribute__((unused)) static BOOL cn1EditToolbarAllowed(BOOL showToolbar, BOOL landscape, UIKeyboardType type) {
    return showToolbar && (!landscape || cn1PadKeyboardNeedsToolbar(type));
}
#endif
#if !TARGET_OS_OSX && !TARGET_OS_WATCH
// ---------------------------------------------------------------------------------------------
// Autofill. The Java side says what the next edited field holds (an AutofillHint purpose token,
// the W3C autocomplete vocabulary) and, for a sign-in field, what its partner holds -- the
// password beside a username, or the reverse. Both are recorded on the EDT by
// IOSNative.setEditingAutofill and read by editStringAtImpl on the same thread, before it
// dispatches to the main queue.
//
// The partner matters because iOS fills a sign-in as a pair: choosing a saved password on the
// username field fills the password field too -- but only a password field it can see. The port
// shows one native field at a time, so a nearly transparent companion field stands in for the
// partner while the first is edited, and what iOS writes into it is handed back to Java
// (IOSImplementation.autofillCompanionChanged), which sets it on the real field.
// ---------------------------------------------------------------------------------------------
static NSString *cn1NextAutofillHint = nil;
static NSString *cn1NextCompanionHint = nil;
static NSString *cn1NextCompanionText = nil;
static int cn1NextCompanionSession = 0;
static UITextField *cn1AutofillCompanion = nil;
// The Java editing session cn1AutofillCompanion belongs to. Sent with every value, so Java gives
// it to that session's partner, never to the partner of an edit that started since.
static int cn1AutofillCompanionSession = 0;

extern void com_codename1_impl_ios_IOSImplementation_autofillCompanionChanged___java_lang_String_int(CN1_THREAD_STATE_MULTI_ARG JAVA_OBJECT text, JAVA_INT session);

/// The UITextContentType for an autofill purpose token, or nil for none. Shared with
/// CN1TextInputView.m, which edits through the pure-editor path.
NSString *cn1TextContentTypeForAutofillHint(NSString *purpose) {
    if (purpose == nil || purpose.length == 0) {
        return nil;
    }
    if (@available(iOS 12, tvOS 12, *)) {
        if ([purpose isEqualToString:@"username"]) return UITextContentTypeUsername;
        if ([purpose isEqualToString:@"current-password"]) return UITextContentTypePassword;
        if ([purpose isEqualToString:@"new-password"]) return UITextContentTypeNewPassword;
        if ([purpose isEqualToString:@"one-time-code"]) return UITextContentTypeOneTimeCode;
        if ([purpose isEqualToString:@"email"]) return UITextContentTypeEmailAddress;
        if ([purpose isEqualToString:@"tel"]) return UITextContentTypeTelephoneNumber;
        if ([purpose isEqualToString:@"name"]) return UITextContentTypeName;
        if ([purpose isEqualToString:@"given-name"]) return UITextContentTypeGivenName;
        if ([purpose isEqualToString:@"additional-name"]) return UITextContentTypeMiddleName;
        if ([purpose isEqualToString:@"family-name"]) return UITextContentTypeFamilyName;
        if ([purpose isEqualToString:@"organization"]) return UITextContentTypeOrganizationName;
        if ([purpose isEqualToString:@"street-address"]) return UITextContentTypeFullStreetAddress;
        if ([purpose isEqualToString:@"address-line1"]) return UITextContentTypeStreetAddressLine1;
        if ([purpose isEqualToString:@"address-line2"]) return UITextContentTypeStreetAddressLine2;
        if ([purpose isEqualToString:@"address-level2"]) return UITextContentTypeAddressCity;
        if ([purpose isEqualToString:@"address-level1"]) return UITextContentTypeAddressState;
        if ([purpose isEqualToString:@"postal-code"]) return UITextContentTypePostalCode;
        if ([purpose isEqualToString:@"country-name"]) return UITextContentTypeCountryName;
        if ([purpose isEqualToString:@"cc-number"]) return UITextContentTypeCreditCardNumber;
        if ([purpose isEqualToString:@"url"]) return UITextContentTypeURL;
    }
#if defined(__IPHONE_17_0)
    if (@available(iOS 17, tvOS 17, *)) {
        if ([purpose isEqualToString:@"cc-name"]) return UITextContentTypeCreditCardName;
        if ([purpose isEqualToString:@"cc-exp"]) return UITextContentTypeCreditCardExpiration;
        if ([purpose isEqualToString:@"cc-exp-month"]) return UITextContentTypeCreditCardExpirationMonth;
        if ([purpose isEqualToString:@"cc-exp-year"]) return UITextContentTypeCreditCardExpirationYear;
        if ([purpose isEqualToString:@"cc-csc"]) return UITextContentTypeCreditCardSecurityCode;
        if ([purpose isEqualToString:@"bday"]) return UITextContentTypeBirthdate;
    }
#endif
    return nil;
}

static BOOL cn1IsPasswordPurpose(NSString *purpose) {
    return [purpose isEqualToString:@"current-password"] || [purpose isEqualToString:@"new-password"];
}

void cn1SetEditingAutofill(NSString *hint, NSString *companionHint, NSString *companionText, int session) {
    cn1NextCompanionSession = session;
    // Owned copies (MRC): the strings handed in are autoreleased into the caller's pool.
    NSString *h = [hint copy];
    NSString *ch = [companionHint copy];
    NSString *ct = [companionText copy];
#ifndef CN1_USE_ARC
    [cn1NextAutofillHint release];
    [cn1NextCompanionHint release];
    [cn1NextCompanionText release];
#endif
    cn1NextAutofillHint = h;
    cn1NextCompanionHint = ch;
    cn1NextCompanionText = ct;
}

/// The recorded purpose for the pure-editor path (CN1TextInputView.m), handed over owned; the
/// companion is not used there, so it is dropped.
NSString *cn1TakeNextAutofillHint(void) {
    NSString *h = cn1NextAutofillHint;
    cn1NextAutofillHint = nil;
#ifndef CN1_USE_ARC
    [cn1NextCompanionHint release];
    [cn1NextCompanionText release];
#endif
    cn1NextCompanionHint = nil;
    cn1NextCompanionText = nil;
    return h;
}

@interface CN1AutofillCompanionTarget : NSObject
- (void)companionChanged:(UITextField *)field;
- (void)companionChangedNotification:(NSNotification *)note;
@end

@implementation CN1AutofillCompanionTarget
- (void)companionChanged:(UITextField *)field {
    if (field != cn1AutofillCompanion) {
        return;
    }
    NSString *text = field.text == nil ? @"" : field.text;
    com_codename1_impl_ios_IOSImplementation_autofillCompanionChanged___java_lang_String_int(CN1_THREAD_GET_STATE_PASS_ARG
            fromNSString(CN1_THREAD_GET_STATE_PASS_ARG text), cn1AutofillCompanionSession);
}
- (void)companionChangedNotification:(NSNotification *)note {
    [self companionChanged:(UITextField *)note.object];
}
@end

static CN1AutofillCompanionTarget *cn1AutofillCompanionTarget = nil;

/// Main thread. Removes the companion of the field that was being edited, if there is one.
static void cn1RemoveAutofillCompanion(void) {
    if (cn1AutofillCompanion == nil) {
        return;
    }
    UITextField *c = cn1AutofillCompanion;
    cn1AutofillCompanion = nil;
    cn1AutofillCompanionSession = 0;
    [[NSNotificationCenter defaultCenter] removeObserver:cn1AutofillCompanionTarget
                                                    name:UITextFieldTextDidChangeNotification object:c];
    [c removeTarget:cn1AutofillCompanionTarget action:NULL forControlEvents:UIControlEventAllEvents];
    [c removeFromSuperview];
#ifndef CN1_USE_ARC
    [c release];
#endif
}

/// Main thread. Puts the companion for the partner field beside the field being edited. It must
/// be in the window and not hidden for iOS to fill it, so it is a single point at almost zero
/// opacity rather than a hidden view, and it takes no touches.
static void cn1AddAutofillCompanion(UIView *editing, NSString *purpose, NSString *text, int session) {
    cn1RemoveAutofillCompanion();
    NSString *type = cn1TextContentTypeForAutofillHint(purpose);
    if (type == nil || editing.superview == nil) {
        return;
    }
    if (cn1AutofillCompanionTarget == nil) {
        cn1AutofillCompanionTarget = [[CN1AutofillCompanionTarget alloc] init];
    }
    CGRect f = editing.frame;
    UITextField *c = [[UITextField alloc] initWithFrame:CGRectMake(f.origin.x, f.origin.y, 1, 1)];
    c.alpha = 0.02;
    c.userInteractionEnabled = NO;
    c.textContentType = type;
    c.secureTextEntry = cn1IsPasswordPurpose(purpose);
    c.autocorrectionType = UITextAutocorrectionTypeNo;
    c.autocapitalizationType = UITextAutocapitalizationTypeNone;
    c.text = text == nil ? @"" : text;
    [c addTarget:cn1AutofillCompanionTarget action:@selector(companionChanged:) forControlEvents:UIControlEventEditingChanged];
    [[NSNotificationCenter defaultCenter] addObserver:cn1AutofillCompanionTarget
                                             selector:@selector(companionChangedNotification:)
                                                 name:UITextFieldTextDidChangeNotification object:c];
    [editing.superview insertSubview:c belowSubview:editing];
    cn1AutofillCompanion = c; // owns the +1 from alloc
    cn1AutofillCompanionSession = session;
}

/// Display.commitAutofill(): iOS offers to save a sign-in when a username and a password field
/// holding values leave the window. The port's own native field is gone by the time a form is
/// submitted, so a pair carrying the submitted values is put into the window and taken out again
/// on the next turn of the run loop.
void cn1CommitAutofillCredentials(NSString *user, NSString *password, BOOL newPassword) {
    NSString *u = [user copy];
    NSString *p = [password copy];
    dispatch_async(dispatch_get_main_queue(), ^{
        UIView *root = [CodenameOne_GLViewController instance].view;
        if (root != nil && u.length > 0 && p.length > 0) {
            UITextField *uf = [[UITextField alloc] initWithFrame:CGRectMake(0, 0, 1, 1)];
            UITextField *pf = [[UITextField alloc] initWithFrame:CGRectMake(0, 1, 1, 1)];
            uf.alpha = 0.02;
            pf.alpha = 0.02;
            uf.userInteractionEnabled = NO;
            pf.userInteractionEnabled = NO;
            if (@available(iOS 12, tvOS 12, *)) {
                uf.textContentType = UITextContentTypeUsername;
                pf.textContentType = newPassword ? UITextContentTypeNewPassword : UITextContentTypePassword;
            }
            pf.secureTextEntry = YES;
            uf.text = u;
            pf.text = p;
            [root addSubview:uf];
            [root addSubview:pf];
            dispatch_async(dispatch_get_main_queue(), ^{
                [uf removeFromSuperview];
                [pf removeFromSuperview];
#ifndef CN1_USE_ARC
                [uf release];
                [pf release];
#endif
            });
        }
#ifndef CN1_USE_ARC
        [u release];
        [p release];
#endif
    });
}
#endif

void Java_com_codename1_impl_ios_IOSImplementation_editStringAtImpl
(CN1_THREAD_STATE_MULTI_ARG int x, int y, int w, int h, void* font, int isSingleLine, int rows, int maxSize,
 int constraint, const char* str, int len, BOOL forceSlideUp,
 int color, JAVA_LONG imagePeer, int padTop, int padBottom, int padLeft, int padRight, NSString* hintString, int hintColor, BOOL showToolbar, BOOL blockCopyPaste, int alignment, int verticalAlignment, BOOL returnExitsEditing) {
    // Native text editing is not wired up on the native macOS port yet: this
    // body builds a UITextField or UITextView and drives it through the UIKit
    // keyboard, and AppKit's equivalent is NSTextInputClient on the rendering
    // view rather than a renamed control. Doing nothing here leaves the
    // framework's own editing path in charge, and the pure
    // com.codename1.ui.editor engine needs no native editor at all.
#if TARGET_OS_OSX
#else
#if !TARGET_OS_WATCH
    // In landscape there is little room for the toolbar, so it is left out -- but
    // only for a keyboard that has a Return key. This used to be unconditional, and
    // isIOS8() is true of every device now, so a number pad in landscape had neither
    // a Return key nor a toolbar: no Next, no Done, no way to leave the field from
    // the keyboard. See cn1EditToolbarAllowed.
    __attribute__((unused)) const BOOL cn1LandscapeEdit = isIOS8() && displayHeight < displayWidth;
    //CN1Log(@"Java_com_codename1_impl_ios_IOSImplementation_editStringAtImpl");
    currentlyEditingMaxLength = maxSize;
    // Honored by the UITextView shouldChangeTextInRange: delegate (METALView) to
    // intercept Return on multi-line text areas when the iosReturnExitsEditing client
    // property is set on the editing component.
    currentlyReturnExitsEditing = returnExitsEditing && !isSingleLine;
    // What IOSNative.setEditingAutofill recorded for this field, taken over (one owned
    // reference each) so the next edit starts clean.
    NSString *cn1EditHint = cn1NextAutofillHint;
    NSString *cn1EditCompanionHint = cn1NextCompanionHint;
    NSString *cn1EditCompanionText = cn1NextCompanionText;
    int cn1EditCompanionSession = cn1NextCompanionSession;
    cn1NextCompanionSession = 0;
    cn1NextAutofillHint = nil;
    cn1NextCompanionHint = nil;
    cn1NextCompanionText = nil;
    // Java state is read here, before CN1_YIELD_THREAD: while the EDT waits for
    // the main queue the collector may run, so the block below must not enter Java.
    JAVA_BOOLEAN cn1EditIsLastEdit = com_codename1_impl_ios_TextEditUtil_isLastEditComponent___R_boolean(CN1_THREAD_GET_STATE_PASS_SINGLE_ARG);
    NSString *cn1EditDoneTitle = nil, *cn1EditNextTitle = nil, *cn1EditDoneTint = nil;
    {
        JAVA_OBJECT cn1Uim = com_codename1_ui_plaf_UIManager_getInstance___R_com_codename1_ui_plaf_UIManager(CN1_THREAD_GET_STATE_PASS_SINGLE_ARG);
        cn1EditDoneTitle = toNSString(CN1_THREAD_GET_STATE_PASS_ARG com_codename1_ui_plaf_UIManager_localize___java_lang_String_java_lang_String_R_java_lang_String(CN1_THREAD_GET_STATE_PASS_ARG cn1Uim, fromNSString(CN1_THREAD_GET_STATE_PASS_ARG @"done"), fromNSString(CN1_THREAD_GET_STATE_PASS_ARG @"Done")));
        cn1EditNextTitle = toNSString(CN1_THREAD_GET_STATE_PASS_ARG com_codename1_ui_plaf_UIManager_localize___java_lang_String_java_lang_String_R_java_lang_String(CN1_THREAD_GET_STATE_PASS_ARG cn1Uim, fromNSString(CN1_THREAD_GET_STATE_PASS_ARG @"next"), fromNSString(CN1_THREAD_GET_STATE_PASS_ARG @"Next")));
        cn1EditDoneTint = cn1_doneButtonTint(CN1_THREAD_GET_STATE_PASS_SINGLE_ARG);
    }
    __block BOOL cn1EditRepaint = NO;
    CN1_YIELD_THREAD;
    dispatch_sync(dispatch_get_main_queue(), ^{
        if(editingComponent != nil) {
            [editingComponent resignFirstResponder];
            [editingComponent removeFromSuperview];
#ifndef CN1_USE_ARC
            [editingComponent release];
#endif
            editingComponent = nil;
#if !TARGET_OS_OSX && !TARGET_OS_WATCH
            cn1RemoveAutofillCompanion();
#endif
            if(isVKBAlwaysOpen()) {
                cn1EditRepaint = YES; // repainted after CN1_RESUME_THREAD
            }
        }
        float scale = scaleValue;
#if TARGET_OS_MACCATALYST
        {
            /* The owning window's backing scale when this edit belongs to a Codename
             * One window, since scaleValue is the *main* scene's. Two Catalyst scenes
             * can sit on displays of different scale, and converting with the wrong
             * one left the native field oversized or undersized and displaced from
             * the lightweight field it replaces -- the same defect peers had before
             * they were given the owning window's scale. Zero means the main surface,
             * which keeps scaleValue. */
            extern double CN1MacWindowEditingScale(void);
            double windowScale = CN1MacWindowEditingScale();
            if (windowScale > 0) {
                scale = (float) windowScale;
            }
        }
#endif
        editCompoentX = (x + padLeft) / scale;
        editCompoentY = (y + padTop) / scale;
        editComponentPadTop = padTop;
        editComponentPadLeft = padLeft;
        if (scale > 1) {
            editCompoentY -= 1.5;
        } else {
            editCompoentY -= 1;
        }
        editCompoentW = (w - padLeft - padRight) / scale;
        editCompoentH = (h - padTop - padBottom) / scale;
        forceSlideUpField = forceSlideUp;
        CGRect rect = CGRectMake(editCompoentX, editCompoentY, editCompoentW, editCompoentH);
        if(isSingleLine) {
            CN1UITextField* utf = [[CN1UITextField alloc] initWithFrame:rect];
            utf.blockPaste = CN1_blockPaste || blockCopyPaste;
            utf.blockCopy = CN1_blockCopy || blockCopyPaste;
            utf.blockCut = CN1_blockCut || blockCopyPaste;
            utf.contentVerticalAlignment = verticalAlignment == 4 ? UIControlContentVerticalAlignmentCenter :
                verticalAlignment == 2 ? UIControlContentVerticalAlignmentBottom : UIControlContentVerticalAlignmentTop;
            utf.textAlignment = alignment == 4 ? NSTextAlignmentCenter :
                alignment == 3 ? NSTextAlignmentRight : NSTextAlignmentLeft;
            editingComponent = utf;
            [utf setTextColor:UIColorFromRGB(color, 255)];
            utf.tintColor = UIColorFromRGB(color, 255);
            if(hintString != nil) {
                utf.placeholder = hintString;
                utf.attributedPlaceholder = [[NSAttributedString alloc] initWithString:hintString attributes:[NSDictionary dictionaryWithObject:UIColorFromRGB(hintColor, 255) forKey:NSForegroundColorAttributeName]];
            }
            
            // INITIAL_CAPS_WORD
            if((constraint & 0x100000) == 0x100000) {
                utf.autocapitalizationType = UITextAutocapitalizationTypeWords;
            } else {
                // INITIAL_CAPS_SENTENCE
                if((constraint & 0x200000) == 0x200000) {
                    utf.autocapitalizationType = UITextAutocapitalizationTypeSentences;
                } else {
                    // UPPERCASE
                    if((constraint & 0x800000) == 0x800000) {
                        utf.autocapitalizationType = UITextAutocapitalizationTypeAllCharacters;
                    } else {
                        utf.autocapitalizationType = UITextAutocapitalizationTypeNone;
                    }
                }
            }
            
            // NON_PREDICTIVE
            if((constraint & 0x80000) == 0x80000) {
                utf.autocorrectionType = UITextAutocorrectionTypeNo;
            }
            // SENSITIVE: no autocorrection or spell checking, so the keyboard learns nothing
            if((constraint & 0x40000) == 0x40000) {
                utf.autocorrectionType = UITextAutocorrectionTypeNo;
                utf.spellCheckingType = UITextSpellCheckingTypeNo;
            }
            
            // PASSWORD
            if((constraint & 0x10000) == 0x10000) {
                utf.secureTextEntry = YES;
                if (@available(iOS 11, *)) {
                    utf.textContentType = UITextContentTypePassword;
                }
            }
            
            if ((constraint & 0x400000) == 0x400000) {
                if (@available(iOS 11, *)) {
                    utf.textContentType = UITextContentTypeUsername;
                }
            }
            
            // EMAILADDR
            int cccc = constraint & 0xff;
            if(cccc == 1) {
                utf.keyboardType = UIKeyboardTypeEmailAddress;
                utf.autocapitalizationType = UITextAutocapitalizationTypeNone;
                if (@available(iOS 10, *)) {
                    utf.textContentType = UITextContentTypeEmailAddress;
                }
            } else {
                // NUMERIC
                if(cccc == 2) {
                    utf.keyboardType = UIKeyboardTypeNumberPad;
                } else {
                    // PHONENUMBER
                    if(cccc == 3) {
                        utf.keyboardType = UIKeyboardTypePhonePad;
                        if (@available(iOS 10, *)) {
                            utf.textContentType = UITextContentTypeTelephoneNumber;
                        }
                    } else {
                        // URL
                        if(cccc == 4) {
                            utf.keyboardType = UIKeyboardTypeURL;
                            utf.autocapitalizationType = UITextAutocapitalizationTypeNone;
                            if (@available(iOS 10, *)) {
                                utf.textContentType = UITextContentTypeURL;
                            }
                        } else {
                            // DECIMAL
                            if(cccc == 5) {
                                utf.keyboardType = UIKeyboardTypeDecimalPad;
                            }
                        }
                    }
                }
            }

            // ONE_TIME_CODE, applied after the base type so it wins: it says what the
            // value IS, where the others say how it is typed. iOS offers the code from
            // the incoming message in the suggestion bar for a field that declares it,
            // and offers nothing for a field that does not.
            if((constraint & 0x1000000) == 0x1000000) {
                if (@available(iOS 12, *)) {
                    utf.textContentType = UITextContentTypeOneTimeCode;
                }
                // and no correcting or capitalizing it: the keyboard would otherwise change
                // a code between the user reading it and the server checking it. A digit code
                // is safe by virtue of its keypad; one that takes letters is not.
                utf.autocorrectionType = UITextAutocorrectionTypeNo;
                utf.autocapitalizationType = UITextAutocapitalizationTypeNone;
            }
            if(scale != 1) {
                float s = ((BRIDGE_CAST CN1Font*)font).pointSize / scale;
                utf.font = [((BRIDGE_CAST CN1Font*)font) fontWithSize:s];
            } else {
                utf.font = (BRIDGE_CAST CN1Font*)font;
            }
            utf.text = [NSString stringWithUTF8String:str];
            utf.delegate = [[CodenameOne_GLViewController instance] renderingView];
            [utf setBackgroundColor:[UIColor clearColor]];
            
            JAVA_BOOLEAN isLastEdit = cn1EditIsLastEdit;
            if (isLastEdit) {
                utf.returnKeyType = UIReturnKeyDone;
            } else {
                utf.returnKeyType = UIReturnKeyNext;
                if(isVKBAlwaysOpen()) {
                    if(utf.keyboardType != UIKeyboardTypeDecimalPad
                       && utf.keyboardType != UIKeyboardTypePhonePad
                       && utf.keyboardType != UIKeyboardTypeNumberPad) {
                        isLastEdit = YES;
                    }
                }
            }
            
            utf.borderStyle = UITextBorderStyleNone;
            [[NSNotificationCenter defaultCenter]
             addObserver:utf.delegate
             selector:@selector(textFieldDidChange)
             name:UITextFieldTextDidChangeNotification
             object:utf];
            
            if (cn1PadKeyboardNeedsToolbar(utf.keyboardType)
                 || (utf.returnKeyType == UIReturnKeyNext && isVKBAlwaysOpen() && !isIPad())) {
                //add navigation toolbar to the top of the keyboard
#if !TARGET_OS_TV
                if(cn1EditToolbarAllowed(showToolbar, cn1LandscapeEdit, utf.keyboardType)) {
#ifndef CN1_USE_ARC
                    UIToolbar *toolbar = [[[UIToolbar alloc] init] autorelease];
#else
                    UIToolbar *toolbar = [[UIToolbar alloc] init];
#endif
                    [toolbar setBarStyle:UIBarStyleBlackTranslucent];
                    [toolbar sizeToFit];
                    
                    //add a space filler to the left:
                    UIBarButtonItem *flexButton = [[UIBarButtonItem alloc] initWithBarButtonSystemItem:
                                                   UIBarButtonSystemItemFlexibleSpace target: nil action:nil];
                    
                    NSString* buttonTitle;
                    UIBarButtonItem *doneButton;
                    NSArray *itemsArray = nil;
                    if (isLastEdit) {
                        buttonTitle = cn1EditDoneTitle;
                        doneButton = [[UIBarButtonItem alloc]initWithTitle:buttonTitle style:UIBarButtonItemStyleDone target:utf.delegate action:@selector(keyboardDoneClicked)];
                        cn1_applyDoneButtonTint(doneButton, cn1EditDoneTint);
                    } else {
                        buttonTitle = cn1EditNextTitle;
                        doneButton = [[UIBarButtonItem alloc]initWithTitle:buttonTitle style:UIBarButtonItemStyleDone target:utf.delegate action:@selector(keyboardNextClicked)];
                        cn1_applyDoneButtonTint(doneButton, cn1EditDoneTint);
                        if(isVKBAlwaysOpen() && (utf.keyboardType == UIKeyboardTypeDecimalPad
                                             || utf.keyboardType == UIKeyboardTypePhonePad
                                             || utf.keyboardType == UIKeyboardTypeNumberPad)) {
                            // we need both done and next
                            buttonTitle = cn1EditDoneTitle;
                            UIBarButtonItem *anotherButton = [[UIBarButtonItem alloc]initWithTitle:buttonTitle style:UIBarButtonItemStyleDone target:utf.delegate action:@selector(keyboardDoneClicked)];
                            cn1_applyDoneButtonTint(anotherButton, cn1EditDoneTint);
                            itemsArray = [NSArray arrayWithObjects: flexButton, anotherButton, doneButton, nil];
#ifndef CN1_USE_ARC
                            [anotherButton release];
#endif
                        }
                    }
                    
                    if(itemsArray == nil) {
                        itemsArray = [NSArray arrayWithObjects: flexButton, doneButton, nil];
                    }
                    
#ifndef CN1_USE_ARC
                    [flexButton release];
                    [doneButton release];
#endif
                    [toolbar setItems:itemsArray];
                    [utf setInputAccessoryView:toolbar];
                }
#endif
            }
        } else {
            CN1UITextView* utv = [[CN1UITextView alloc] initWithFrame:rect];
            utv.blockPaste = CN1_blockPaste || blockCopyPaste;
            utv.blockCopy = CN1_blockCopy || blockCopyPaste;
            utv.blockCut = CN1_blockCut || blockCopyPaste;
            // Avoid competing with the CN1 status-bar tap proxy: iOS only fires
            // scrollViewShouldScrollToTop: when exactly one scroll view has
            // scrollsToTop=YES, and UITextView's internal scroll view defaults
            // to YES.
            #if !TARGET_OS_TV
            #if !TARGET_OS_TV
            utv.scrollsToTop = NO;
            #endif
            #endif
            [utv setBackgroundColor:[UIColor clearColor]];
            [utv.layer setBorderColor:[[UIColor clearColor] CGColor]];
            [utv.layer setBorderWidth:0];
            [utv setTextColor:UIColorFromRGB(color, 255)];
            utv.tintColor = UIColorFromRGB(color, 255);
            editingComponent = utv;
            if(scale != 1) {
                float s = ((BRIDGE_CAST CN1Font*)font).pointSize / scale;
                utv.font = [((BRIDGE_CAST CN1Font*)font) fontWithSize:s];
            } else {
                utv.font = (BRIDGE_CAST CN1Font*)font;
            }
            utv.text = [NSString stringWithUTF8String:str];
            utv.delegate = [[CodenameOne_GLViewController instance] renderingView];

            // When iosReturnExitsEditing is set on a multi-line TextArea, present the
            // Return key as "Done" -- the actual exit-on-return is enforced by the
            // shouldChangeTextInRange: delegate, which intercepts a "\n" replacement.
            if (currentlyReturnExitsEditing) {
                utv.returnKeyType = UIReturnKeyDone;
            }
            
            // Apply constraints for multiline text view
            // INITIAL_CAPS_WORD
            if((constraint & 0x100000) == 0x100000) {
                utv.autocapitalizationType = UITextAutocapitalizationTypeWords;
            } else {
                // INITIAL_CAPS_SENTENCE
                if((constraint & 0x200000) == 0x200000) {
                    utv.autocapitalizationType = UITextAutocapitalizationTypeSentences;
                } else {
                    // UPPERCASE
                    if((constraint & 0x800000) == 0x800000) {
                        utv.autocapitalizationType = UITextAutocapitalizationTypeAllCharacters;
                    } else {
                        utv.autocapitalizationType = UITextAutocapitalizationTypeNone;
                    }
                }
            }
            
            // NON_PREDICTIVE
            if((constraint & 0x80000) == 0x80000) {
                utv.autocorrectionType = UITextAutocorrectionTypeNo;
            }
            // SENSITIVE: no autocorrection or spell checking, so the keyboard learns nothing
            if((constraint & 0x40000) == 0x40000) {
                utv.autocorrectionType = UITextAutocorrectionTypeNo;
                utv.spellCheckingType = UITextSpellCheckingTypeNo;
            }
            
            // PASSWORD (Note: multiline password fields are uncommon, but supported)
            if((constraint & 0x10000) == 0x10000) {
                utv.secureTextEntry = YES;
                if (@available(iOS 11, *)) {
                    utv.textContentType = UITextContentTypePassword;
                }
            }
            
            if ((constraint & 0x400000) == 0x400000) {
                if (@available(iOS 11, *)) {
                    utv.textContentType = UITextContentTypeUsername;
                }
            }
            
            // EMAILADDR and other keyboard types (these apply even to multiline)
            int cccc = constraint & 0xff;
            if(cccc == 1) {
                utv.keyboardType = UIKeyboardTypeEmailAddress;
                utv.autocapitalizationType = UITextAutocapitalizationTypeNone;
                if (@available(iOS 10, *)) {
                    utv.textContentType = UITextContentTypeEmailAddress;
                }
            } else {
                // NUMERIC
                if(cccc == 2) {
                    utv.keyboardType = UIKeyboardTypeNumberPad;
                } else {
                    // PHONENUMBER
                    if(cccc == 3) {
                        utv.keyboardType = UIKeyboardTypePhonePad;
                        if (@available(iOS 10, *)) {
                            utv.textContentType = UITextContentTypeTelephoneNumber;
                        }
                    } else {
                        // URL
                        if(cccc == 4) {
                            utv.keyboardType = UIKeyboardTypeURL;
                            utv.autocapitalizationType = UITextAutocapitalizationTypeNone;
                            if (@available(iOS 10, *)) {
                                utv.textContentType = UITextContentTypeURL;
                            }
                        } else {
                            // DECIMAL
                            if(cccc == 5) {
                                utv.keyboardType = UIKeyboardTypeDecimalPad;
                            }
                        }
                    }
                }
            }

            // ONE_TIME_CODE, applied after the base type so it wins: it says what the
            // value IS, where the others say how it is typed. iOS offers the code from
            // the incoming message in the suggestion bar for a field that declares it,
            // and offers nothing for a field that does not.
            if((constraint & 0x1000000) == 0x1000000) {
                if (@available(iOS 12, *)) {
                    utv.textContentType = UITextContentTypeOneTimeCode;
                }
                // and no correcting or capitalizing it: the keyboard would otherwise change
                // a code between the user reading it and the server checking it. A digit code
                // is safe by virtue of its keypad; one that takes letters is not.
                utv.autocorrectionType = UITextAutocorrectionTypeNo;
                utv.autocapitalizationType = UITextAutocapitalizationTypeNone;
            }

#if !TARGET_OS_TV
            if(cn1EditToolbarAllowed(showToolbar, cn1LandscapeEdit, utv.keyboardType)) {
                //add navigation toolbar to the top of the keyboard
#ifndef CN1_USE_ARC
                UIToolbar *toolbar = [[[UIToolbar alloc] init] autorelease];
#else
                UIToolbar *toolbar = [[UIToolbar alloc] init];
#endif
                [toolbar setBarStyle:UIBarStyleBlackTranslucent];
                [toolbar sizeToFit];
                
                //add a space filler to the left:
                UIBarButtonItem *flexButton = [[UIBarButtonItem alloc] initWithBarButtonSystemItem:
                                               UIBarButtonSystemItemFlexibleSpace target: nil action:nil];
                
                NSString* buttonTitle;
                
                JAVA_BOOLEAN isLastEdit = cn1EditIsLastEdit;
                UIBarButtonItem *doneButton;
                if (isLastEdit) {
                    buttonTitle = cn1EditDoneTitle;
                    doneButton = [[UIBarButtonItem alloc]initWithTitle:buttonTitle style:UIBarButtonItemStyleDone target:utv.delegate action:@selector(keyboardDoneClicked)];
                    cn1_applyDoneButtonTint(doneButton, cn1EditDoneTint);
                } else {
                    buttonTitle = cn1EditNextTitle;
                    doneButton = [[UIBarButtonItem alloc]initWithTitle:buttonTitle style:UIBarButtonItemStyleDone target:utv.delegate action:@selector(keyboardNextClicked)];
                    cn1_applyDoneButtonTint(doneButton, cn1EditDoneTint);
                }
                NSArray *itemsArray = [NSArray arrayWithObjects: flexButton, doneButton, nil];
                
#ifndef CN1_USE_ARC
                [flexButton release];
                [doneButton release];
#endif
                [toolbar setItems:itemsArray];
                [utv setInputAccessoryView:toolbar];
            }
#endif
        }
        editingComponent.opaque = NO;
        CN1View* editHost = [CodenameOne_GLViewController instance].view;
#if TARGET_OS_MACCATALYST
        {
            /* A field inside a Codename One window belongs in that window's view.
             * Added to the main controller's view unconditionally, the editor stayed
             * on the main surface while the user typed into a secondary window. iOS
             * keeps the original path exactly. */
            CN1View* windowHost = CN1MacWindowEditingHostView();
            if (windowHost != nil) {
                editHost = windowHost;
            }
            /* windowHost can be nil for a window whose scene has not been granted
             * yet, since editing can start in the same turn as show(). The editor
             * goes to the main view for now and CN1MacWindowSceneConnected moves it
             * across through CN1MacWindowReattachEditor once the content view
             * exists -- without that it stayed on the main surface for good. */
        }
#endif
        // The field's own autofill hint, applied last so it wins over what the constraint
        // implied above: it says what the value IS. "off" clears the content type.
        if (cn1EditHint != nil) {
            NSString *contentType = [cn1EditHint isEqualToString:@"off"] ? nil
                : cn1TextContentTypeForAutofillHint(cn1EditHint);
            if (contentType != nil || [cn1EditHint isEqualToString:@"off"]) {
                [(id)editingComponent setTextContentType:contentType];
            }
        }
        [editHost addSubview:editingComponent];
        if (cn1EditCompanionHint != nil) {
            cn1AddAutofillCompanion(editingComponent, cn1EditCompanionHint, cn1EditCompanionText, cn1EditCompanionSession);
        }
        [editingComponent becomeFirstResponder];
        [editHost resignFirstResponder];
        [editingComponent setNeedsDisplay];
        
    });
    CN1_RESUME_THREAD;
    if (cn1EditRepaint) {
        repaintUI();
    }
#ifndef CN1_USE_ARC
    [cn1EditHint release];
    [cn1EditCompanionHint release];
    [cn1EditCompanionText release];
#endif
#endif
    //CN1Log(@"Java_com_codename1_impl_ios_IOSImplementation_editStringAtImpl finished");
#endif
}


BOOL isRetinaBug() {
#if TARGET_OS_WATCH || TARGET_OS_OSX
    // The bug is an iOS 5 iPad one; there is no macOS equivalent to work around.
    return NO;
#else
    return isIPad() && [[UIScreen mainScreen] scale] == 2 && SYSTEM_VERSION_LESS_THAN(@"6.0");
#endif
}

BOOL isRetina() {
#if TARGET_OS_WATCH
    return YES;
#elif TARGET_OS_OSX
    return [NSScreen mainScreen].backingScaleFactor > 1;
#else
    if([[UIScreen mainScreen] scale] > 1) {
        return !isRetinaBug();
    }
    return NO;
#endif
}

BOOL isIOS7() {
    return !SYSTEM_VERSION_LESS_THAN(@"7.0");
}


/// Frees the premultiplied buffer handed to CGImageCreate once CoreGraphics is
/// finished with it. Must be a C function pointer, so it lives at file scope.
static void cn1ArgbImageFreeData(void * __unused info, const void *data, size_t __unused size) {
    free((void *)data);
}

void* Java_com_codename1_impl_ios_IOSImplementation_createImageFromARGBImpl
(int* buffer, int width, int height) {
    size_t bufferLength = (size_t)width * (size_t)height * 4;
    size_t bytesPerRow = 4 * (size_t)width;

    CGColorSpaceRef colorSpaceRef = CGColorSpaceCreateDeviceRGB();
    if(colorSpaceRef == NULL) {
        CN1Log(@"Error allocating color space");
        return nil;
    }

    // PREMULTIPLY IN ONE PASS. Codename One hands over straight (un-premultiplied)
    // ARGB and CoreGraphics wants it premultiplied, and the way that conversion
    // used to happen was: wrap the caller's array in a CGImage, malloc a second
    // full-size buffer, memset it, wrap THAT in a bitmap context, draw the first
    // image into the second through the whole CoreGraphics pixel pipeline, then
    // make a third CGImage out of the result. All of it to multiply three bytes
    // by a fourth. Image.createImage(int[], w, h) is on the start-up path -- it
    // is how the runtime rounds the corners of every card image -- so this ran
    // once per picture during the first frame.
    uint32_t *pixels = (uint32_t *)malloc(bufferLength);
    if(pixels == NULL) {
        CN1Log(@"Error: Memory not allocated for bitmap");
        CGColorSpaceRelease(colorSpaceRef);
        return nil;
    }
    const uint32_t *src = (const uint32_t *)buffer;
    size_t count = (size_t)width * (size_t)height;
    for(size_t i = 0 ; i < count ; i++) {
        uint32_t p = src[i];
        uint32_t a = (p >> 24) & 0xff;
        if(a == 0xff) {
            pixels[i] = p;
            continue;
        }
        if(a == 0) {
            pixels[i] = 0;
            continue;
        }
        uint32_t r = (p >> 16) & 0xff;
        uint32_t g = (p >> 8) & 0xff;
        uint32_t b = p & 0xff;
        // Rounded, not truncated: CoreGraphics rounds, and a truncating
        // premultiply drifts one level darker on every semi-transparent pixel.
        r = (r * a + 127) / 255;
        g = (g * a + 127) / 255;
        b = (b * a + 127) / 255;
        pixels[i] = (a << 24) | (r << 16) | (g << 8) | b;
    }

    CGDataProviderRef provider = CGDataProviderCreateWithData(NULL, pixels, bufferLength,
                                                              cn1ArgbImageFreeData);
    if(provider == NULL) {
        free(pixels);
        CGColorSpaceRelease(colorSpaceRef);
        return nil;
    }

    CGImageRef imageRef = CGImageCreate(width,
                                        height,
                                        8,
                                        32,
                                        bytesPerRow,
                                        colorSpaceRef,
                                        kCGBitmapByteOrder32Little | kCGImageAlphaPremultipliedFirst,
                                        provider,
                                        NULL,
                                        // shouldInterpolate: YES, matching what
                                        // this used to produce. The path this
                                        // replaced ended in
                                        // CGBitmapContextCreateImage, and an
                                        // image from a bitmap context carries
                                        // shouldInterpolate YES; building it
                                        // directly defaults to whatever is
                                        // passed here, and NO turns every scaled
                                        // draw of an ARGB-built image into
                                        // nearest-neighbour sampling.
                                        //
                                        // Invisible at 1:1, which is why it
                                        // survived: it only shows when the image
                                        // is drawn at a size other than its own,
                                        // and then it shows as the whole picture
                                        // -- a smooth gradient turns blocky.
                                        YES,
                                        kCGRenderingIntentDefault);

    CN1Image *image = nil;
    if(imageRef != NULL) {
#if TARGET_OS_OSX
        image = CN1AppleImageWithCGImage(imageRef);
#else
        image = [CN1Image imageWithCGImage:imageRef];
#endif
        CGImageRelease(imageRef);
    }

    CGColorSpaceRelease(colorSpaceRef);
    // The provider owns `pixels` now and frees it through the callback.
    CGDataProviderRelease(provider);

    if(image == nil) {
        return nil;
    }
    return (BRIDGE_CAST void*) [[GLUIImage alloc] initWithImage:image];
}

void* Java_com_codename1_impl_ios_createImageFromAlphaMask(JAVA_BYTE* buffer, int width, int height, int color)
{
// UIKit-only helper. AppKit's equivalent is a different API rather than a
// renamed one, so this is inert on the native macOS port until it is ported.
#if TARGET_OS_OSX
    return nil;
#else
    size_t obufferLength = width * height * 4;
    size_t obitsPerComponent = 8;
    size_t obitsPerPixel = 32;
    size_t obytesPerRow = 4 * width;
    
    
    uint32_t* opixels = (uint32_t*)malloc(obufferLength);
    
    
    size_t ibufferLength = width * height;
    for ( size_t i=0; i<ibufferLength; i++){
        opixels[i] = color & (((uint32_t)buffer[i]) << 6);
    }
    void* out = Java_com_codename1_impl_ios_IOSImplementation_createImageFromARGBImpl(opixels, width, height);
    free(opixels);
    return out;
#endif
}

void* Java_com_codename1_impl_ios_IOSImplementation_scaleImpl
(void* peer, int width, int height) {
    // NOT used
    //CN1Image* img = (CN1Image*)peer;
    return 0;
}

int maxVal(int a, int b) {
    if(a > b) {
        return a;
    }
    return b;
}

CGContextRef roundRect(CGContextRef context, int color, int alpha, int x, int y, int width, int height, int arcWidth, int arcHeight) {
    [UIColorFromRGB(color, alpha) set];
    CGRect rrect = CGRectMake(x, y, width, height);
    CGFloat radius = MAX(arcWidth, arcHeight)/2.0;
    CGFloat minx = CGRectGetMinX(rrect), midx = CGRectGetMidX(rrect), maxx = CGRectGetMaxX(rrect);
    CGFloat miny = CGRectGetMinY(rrect), midy = CGRectGetMidY(rrect), maxy = CGRectGetMaxY(rrect);
    CGContextMoveToPoint(context, minx, midy);
    CGContextAddArcToPoint(context, minx, miny, midx, miny, radius);
    CGContextAddArcToPoint(context, maxx, miny, maxx, midy, radius);
    CGContextAddArcToPoint(context, maxx, maxy, midx, maxy, radius);
    CGContextAddArcToPoint(context, minx, maxy, minx, midy, radius);
    CGContextClosePath(context);
    return context;
}

void Java_com_codename1_impl_ios_IOSImplementation_nativeDrawRoundRectMutableImpl
(int color, int alpha, int x, int y, int width, int height, int arcWidth, int arcHeight) {
#ifdef CN1_USE_METAL
    // Dead under Metal -- MutableGraphics builds a round-rect GeneralPath
    // and routes it through the alpha-mask Metal pipeline (Renderer.c ->
    // R8 MTLTexture -> DrawTextureAlphaMask op tagged with the mutable
    // target). The Java side gates with `metalRendering` before calling
    // this JNI.
#else
    CGContextRef context = UIGraphicsGetCurrentContext();
    if (currentMutableTransformSet) {
        CGContextSaveGState(context);
        CGContextConcatCTM(context, currentMutableTransform);
    }
    CGContextStrokePath(roundRect(context, color, alpha, x, y, width, height, arcWidth, arcHeight));
    if (currentMutableTransformSet) {
        CGContextRestoreGState(context);
    }
#endif
}

void Java_com_codename1_impl_ios_IOSImplementation_setAntiAliasedMutableImpl
(JAVA_BOOLEAN antialiased) {
#ifdef CN1_USE_METAL
    // Metal pipelines are antialiased by default; CG's runtime AA toggle
    // has no direct equivalent. The visible behaviour matches
    // "antialiased=YES" everywhere on Metal.
    (void)antialiased;
#else
    CGContextRef context = UIGraphicsGetCurrentContext();
    CGContextSetAllowsAntialiasing(context, antialiased);
#endif
}

void Java_com_codename1_impl_ios_IOSImplementation_resetAffineGlobal() {
    ResetAffine* f = [[ResetAffine alloc] init];
    [CodenameOne_GLViewController upcoming:f];
#ifndef CN1_USE_ARC
    [f release];
#endif
}

void Java_com_codename1_impl_ios_IOSImplementation_scale(float x, float y) {
    Scale* f = [[Scale alloc] initWithArgs:x yy:y];
    [CodenameOne_GLViewController upcoming:f];
#ifndef CN1_USE_ARC
    [f release];
#endif
}

extern void Java_com_codename1_impl_ios_IOSImplementation_nativeDrawImageGlobalImpl
(void* peer, int alpha, int x, int y, int width, int height, int renderingHints);


void Java_com_codename1_impl_ios_IOSImplementation_nativeDrawRoundRectGlobalImpl
(int color, int alpha, int x, int y, int width, int height, int arcWidth, int arcHeight) {
#ifdef CN1_USE_METAL
    // Dead under Metal -- GlobalGraphics builds a round-rect GeneralPath
    // and routes it through nativeDrawShape (alpha-mask Metal pipeline).
#else
    UIGraphicsBeginImageContextWithOptions(CGSizeMake(width, height), NO, 1.0);
    CGContextRef context = UIGraphicsGetCurrentContext();
    CGContextStrokePath(roundRect(context, color, alpha, 0, 0, width, height, arcWidth, arcHeight));
    CN1Image* img = UIGraphicsGetImageFromCurrentImageContext();
    UIGraphicsEndImageContext();

    GLUIImage* glu = [[GLUIImage alloc] initWithImage:img];
    Java_com_codename1_impl_ios_IOSImplementation_nativeDrawImageGlobalImpl((BRIDGE_CAST void*) glu, 255, x, y, width, height, 0);
#ifndef CN1_USE_ARC
    [glu release];
#endif
#endif
}


void Java_com_codename1_impl_ios_IOSImplementation_nativeFillRoundRectMutableImpl
(int color, int alpha, int x, int y, int width, int height, int arcWidth, int arcHeight) {
#ifdef CN1_USE_METAL
    // Dead under Metal -- MutableGraphics goes through the alpha-mask
    // Metal pipeline (build path, Renderer.c -> R8 MTLTexture ->
    // DrawTextureAlphaMask op tagged with currentMutableImage).
#else
    CGContextRef context = UIGraphicsGetCurrentContext();
    if (currentMutableTransformSet) {
        CGContextSaveGState(context);
        CGContextConcatCTM(context, currentMutableTransform);
    }
    CGContextFillPath(roundRect(context, color, alpha, x, y, width, height, arcWidth, arcHeight));
    if (currentMutableTransformSet) {
        CGContextRestoreGState(context);
    }
#endif
}

void Java_com_codename1_impl_ios_IOSImplementation_nativeFillRoundRectGlobalImpl
(int color, int alpha, int x, int y, int width, int height, int arcWidth, int arcHeight) {
#ifdef CN1_USE_METAL
    // Dead under Metal -- GlobalGraphics routes through the alpha-mask
    // Metal pipeline.
#else
    UIGraphicsBeginImageContextWithOptions(CGSizeMake(width, height), NO, 1.0);
    CGContextRef context = UIGraphicsGetCurrentContext();
    CGContextFillPath(roundRect(context, color, alpha, 0, 0, width, height, arcWidth, arcHeight));
    CN1Image* img = UIGraphicsGetImageFromCurrentImageContext();
    UIGraphicsEndImageContext();

    GLUIImage* glu = [[GLUIImage alloc] initWithImage:img];
    Java_com_codename1_impl_ios_IOSImplementation_nativeDrawImageGlobalImpl((BRIDGE_CAST void*)glu, 255, x, y, width, height, 0);
#ifndef CN1_USE_ARC
    [glu release];
#endif
#endif
}

#define PI 3.14159265358979323846
CGContextRef drawArc(CGContextRef context, int color, int alpha, int x, int y, int width, int height, int startAngle, int angle, BOOL fill) {
    if (angle < 0) {
        startAngle += angle;
        angle = -angle;
    }
    
    [UIColorFromRGB(color, alpha) set];
    if(width == height) {
        int radius = MIN(width, height) / 2;
        if (fill){
            CGContextBeginPath(context);
            CGContextMoveToPoint(context, x+width/2, y+width/2);
        }
        CGContextAddArc (context, x + radius, y + radius, radius, -startAngle * PI / 180, (-startAngle-angle) * PI / 180, 1);
        if (fill){
            CGContextClosePath(context);
        }
    } else {
        CGFloat cx = x+width/2;
        CGFloat cy = y+height/2;
        CGMutablePathRef path = CGPathCreateMutable();
        
        CGAffineTransform t = CGAffineTransformMakeTranslation(cx, cy);
        t = CGAffineTransformConcat(CGAffineTransformMakeScale(1.0, height/(float)width), t);
        
        CGFloat radius = width/2;
        if (fill){
            CGPathMoveToPoint(path, &t, 0, 0);
            CGPathAddLineToPoint(path, &t, radius * cos(-startAngle*PI/180), radius * sin(-(startAngle)*PI/180));
        }
        CGPathAddArc(path, &t, 0, 0, radius, -startAngle * PI / 180, (-startAngle-angle) * PI / 180, 1);
        
        if (fill){
            CGPathAddLineToPoint(path, &t, 0, 0);
        }
        
        CGContextAddPath(context, path);
        if (fill){
            CGContextClosePath(context);
        }
        CFRelease(path);
    }
    return context;
}

void Java_com_codename1_impl_ios_IOSImplementation_nativeDrawArcMutableImpl
(int color, int alpha, int x, int y, int width, int height, int startAngle, int angle) {
#ifdef CN1_USE_METAL
    // Dead under Metal -- MutableGraphics builds a GeneralPath via
    // drawingArcPath.arc(...) and routes through nativeDrawShape (alpha-mask
    // Metal pipeline tagged with currentMutableImage).
#else
    CGContextRef context = UIGraphicsGetCurrentContext();
    if (currentMutableTransformSet) {
        CGContextSaveGState(context);
        CGContextConcatCTM(context, currentMutableTransform);
    }
    CGContextStrokePath(drawArc(context, color, alpha, x, y, width, height, startAngle, angle, NO));
    if (currentMutableTransformSet) {
        CGContextRestoreGState(context);
    }
#endif
}

void Java_com_codename1_impl_ios_IOSImplementation_nativeFillRadialGradientMutableImpl
(CGContextRef context, RadialGradientPaint* gradient, int x, int y, int width, int height, int startAngle, int angle) {
    if (angle < 0) {
        startAngle += angle;
        angle = -angle;
    }
    int scolor = gradient.startColor;
    int ecolor = gradient.endColor;
    CGFloat components[8] = {
        ((float)((scolor >> 16) & 0xff))/255.0, \
        ((float)((scolor >> 8) & 0xff))/255.0, ((float)(scolor & 0xff))/255.0, 1.0,
        ((float)((ecolor >> 16) & 0xff))/255.0, \
        ((float)((ecolor >> 8) & 0xff))/255.0, ((float)(ecolor & 0xff))/255.0, 1.0
    };
    size_t num_locations = 2;
    CGFloat locations[2] = { 0.0, 1.0 };
    
    CGColorSpaceRef colorSpace = CGColorSpaceCreateDeviceRGB();
    CGGradientRef myGradient = CGGradientCreateWithColorComponents (colorSpace, components, locations, num_locations);
    CGColorSpaceRelease(colorSpace); colorSpace = NULL;
    
    CGContextSaveGState(context);
    drawArc(context, gradient.startColor, 1.0, x, y, width, height, startAngle, angle, YES);
    CGContextClip(context);
    CGContextDrawRadialGradient(context, myGradient, CGPointMake(gradient.x+gradient.width/2, gradient.y+gradient.height/2), 0, CGPointMake(gradient.x+gradient.width/2, gradient.y+gradient.height/2), gradient.width/2, 0);
    CGGradientRelease(myGradient), myGradient = NULL;
    CGContextRestoreGState(context);
}

void Java_com_codename1_impl_ios_IOSImplementation_nativeFillArcMutableImpl
(int color, int alpha, int x, int y, int width, int height, int startAngle, int angle) {
#ifdef CN1_USE_METAL
    // Dead under Metal -- MutableGraphics builds drawingArcPath via
    // GeneralPath.arc(...) and routes through nativeFillShape (alpha-mask
    // Metal pipeline tagged with currentMutableImage). RadialGradientPaint
    // composes through the AlphaMaskRadial pipeline at draw time
    // (DrawTextureAlphaMask.execute checks PaintOp and routes to
    // CN1MetalDrawAlphaMaskRadial).
#else
    CGContextRef context = UIGraphicsGetCurrentContext();
    if (currentMutableTransformSet) {
        CGContextSaveGState(context);
        CGContextConcatCTM(context, currentMutableTransform);
    }
    if ([PaintOp getCurrentMutable] != NULL && [[PaintOp getCurrentMutable] isKindOfClass:[RadialGradientPaint class]]) {
        Java_com_codename1_impl_ios_IOSImplementation_nativeFillRadialGradientMutableImpl(
            context, (RadialGradientPaint*)[PaintOp getCurrentMutable], x, y, width, height, startAngle, angle
        );
    } else {
        CGContextFillPath(drawArc(context, color, alpha, x, y, width, height, startAngle, angle, YES));
    }
    if (currentMutableTransformSet) {
        CGContextRestoreGState(context);
    }
#endif
}

// START: Drawing Shapes -------------------------------------------------------------------------------------------

void Java_com_codename1_impl_ios_IOSImplementation_fillConvexPolygonImpl(JAVA_OBJECT points, int color, int alpha)
{
#ifndef NEW_CODENAME_ONE_VM
    org_xmlvm_runtime_XMLVMArray* pArray = points;
    JAVA_ARRAY_FLOAT* data = (JAVA_ARRAY_FLOAT*)pArray->fields.org_xmlvm_runtime_XMLVMArray.array_;
    int len = pArray->fields.org_xmlvm_runtime_XMLVMArray.length_;
#else
    JAVA_ARRAY_FLOAT* data = (JAVA_ARRAY_FLOAT*)CN1_ARRAY_DATA((JAVA_ARRAY)points);
    int len = ((JAVA_ARRAY)points)->length;
#endif
    //CN1Log(@"Len is %d", len);
    JAVA_FLOAT x[len/2];
    JAVA_FLOAT y[len/2];
    
    int j = 0;
    for ( int i=0; i<len; i+=2){
        
        x[j] = data[i];
        y[j] = data[i+1];
        j++;
    }
    
    
    
    FillPolygon *f = [[FillPolygon alloc] initWithArgs:x y:y num:(int)len/2 color:(int)color alpha:(int)alpha];
    [CodenameOne_GLViewController upcoming:f];
#ifndef CN1_USE_ARC
    [f release];
#endif
}


void Java_com_codename1_impl_ios_IOSImplementation_nativeDrawPathImpl
(Renderer * renderer, int color, int alpha, int x, int y, int w, int h)
{
    
    DrawPath *f = [[DrawPath alloc] initWithArgs:renderer color:color alpha:alpha];
    [CodenameOne_GLViewController upcoming:f];
#ifndef CN1_USE_ARC
    [f release];
#endif
    // add to pipeline here
    
}


void Java_com_codename1_impl_ios_IOSImplementation_drawTextureAlphaMaskImpl(JAVA_LONG textureName, int color, int alpha, int x, int y, int w, int h)
{

    DrawTextureAlphaMask *f = [[DrawTextureAlphaMask alloc] initWithArgs:textureName color:color alpha:alpha x:x y:y w:w h:h];
#ifdef CN1_USE_METAL
    // If a mutable image is the current draw target (the Java side called
    // startDrawingOnImage(...) to begin painting INTO an Image), tag the op
    // so drawFrame's drain (Phase 3 v2) routes it to that image's encoder
    // instead of the screen encoder. This is what unifies mutable-image
    // shape rendering with the screen pipeline -- the same alpha-mask
    // texture goes to the same Metal alpha-mask shader, just bound to a
    // different render target.
    GLUIImage *mutableTarget = [CodenameOne_GLViewController instance].currentMutableImage;
    if (mutableTarget != nil) {
        [f setTarget:mutableTarget];
    }
#endif
    [CodenameOne_GLViewController upcoming:f];
#ifndef CN1_USE_ARC
    [f release];
#endif

}

// END: Drawing Shapes ---------------------------------------------------------------------------------------------
void com_codename1_impl_ios_IOSImplementation_nativeSetTransformImpl___float_float_float_float_float_float_float_float_float_float_float_float_float_float_float_float_int_int(JAVA_OBJECT instanceObject,
                                                                                                                                                                               JAVA_FLOAT a0, JAVA_FLOAT a1, JAVA_FLOAT a2, JAVA_FLOAT a3,
                                                                                                                                                                               JAVA_FLOAT b0, JAVA_FLOAT b1, JAVA_FLOAT b2, JAVA_FLOAT b3,
                                                                                                                                                                               JAVA_FLOAT c0, JAVA_FLOAT c1, JAVA_FLOAT c2, JAVA_FLOAT c3,
                                                                                                                                                                               JAVA_FLOAT d0, JAVA_FLOAT d1, JAVA_FLOAT d2, JAVA_FLOAT d3,
                                                                                                                                                                               JAVA_INT originX, JAVA_INT originY
                                                                                                                                                                               )
{
    //    dispatch_async(dispatch_get_main_queue(), ^{
    // The input is row-major and CN1Matrix4 stores column-major, so the
    // literal below is the transpose of the arguments.
    CN1Matrix4 m = (CN1Matrix4){ {
        a0, b0, c0, d0,
        a1, b1, c1, d1,
        a2, b2, c2, d2,
        a3, b3, c3, d3
    } };
    
    SetTransform *f = [[SetTransform alloc] initWithArgs:m originX:originX originY:originY];
    [CodenameOne_GLViewController upcoming:f];
#ifndef CN1_USE_ARC
    [f release];
#endif
    //    });
}

void com_codename1_impl_ios_IOSImplementation_nativeSetTransformMutableImpl___float_float_float_float_float_float_float_float_float_float_float_float_float_float_float_float_int_int(JAVA_OBJECT instanceObject,
                                                                                                                                                                               JAVA_FLOAT a0, JAVA_FLOAT a1, JAVA_FLOAT a2, JAVA_FLOAT a3,
                                                                                                                                                                               JAVA_FLOAT b0, JAVA_FLOAT b1, JAVA_FLOAT b2, JAVA_FLOAT b3,
                                                                                                                                                                               JAVA_FLOAT c0, JAVA_FLOAT c1, JAVA_FLOAT c2, JAVA_FLOAT c3,
                                                                                                                                                                               JAVA_FLOAT d0, JAVA_FLOAT d1, JAVA_FLOAT d2, JAVA_FLOAT d3,
                                                                                                                                                                               JAVA_INT originX, JAVA_INT originY
                                                                                                                                                                               )
{
#ifdef CN1_USE_METAL
    {
        GLUIImage *target = [CodenameOne_GLViewController instance].currentMutableImage;
        if (target == nil) return;
        // The input is row-major and CN1Matrix4 stores column-major, so the
        // literal below is the transpose of the arguments.
        CN1Matrix4 m = (CN1Matrix4){ {
            a0, b0, c0, d0,
            a1, b1, c1, d1,
            a2, b2, c2, d2,
            a3, b3, c3, d3
        } };
        SetTransform *f = [[SetTransform alloc] initWithArgs:m originX:originX originY:originY];
        [f setTarget:target];
        [CodenameOne_GLViewController upcoming:f];
#ifndef CN1_USE_ARC
        [f release];
#endif
        return;
    }
#endif
    POOL_BEGIN();
    currentMutableTransformSet = NO;
    // The input is row-major and CN1Matrix4 stores column-major, so the
    // literal below is the transpose of the arguments.
    CN1Matrix4 m = (CN1Matrix4){ {
        a0, b0, c0, d0,
        a1, b1, c1, d1,
        a2, b2, c2, d2,
        a3, b3, c3, d3
    } };
#if !TARGET_OS_WATCH
    CATransform3D output;
    float rowMajor[16];
    CGFloat caMatrix[16];

    memcpy(rowMajor, m.m, sizeof(rowMajor)); //copy the matrix into the buffer
    for(int i=0; i<16; i++) caMatrix[i] = rowMajor[i]; //this will do the typecast if needed

    output = *((CATransform3D *)caMatrix);

    if (!CATransform3DIsIdentity(output)) {
        CGAffineTransform affine = CATransform3DGetAffineTransform(output);
        currentMutableTransform = affine;
        currentMutableTransformSet = YES;
    }
#else
    // watchOS: build the 2D affine submatrix directly (same components
    // CATransform3DGetAffineTransform would extract: a=m11,b=m12,c=m21,d=m22,
    // tx=m41,ty=m42 of the column-major matrix). Without this the mutable-image
    // transform was never applied on watch -> rotate/translate/perspective did
    // nothing on the "image" graphics variants.
    CGAffineTransform affine = CGAffineTransformMake(a0, b0, a1, b1, a3, b3);
    if (!CGAffineTransformIsIdentity(affine)) {
        currentMutableTransform = affine;
        currentMutableTransformSet = YES;
    }
#endif
    POOL_END();
}



CGContextRef Java_com_codename1_impl_ios_IOSImplementation_drawPath(CN1_THREAD_STATE_MULTI_ARG JAVA_INT commandsLen, JAVA_OBJECT commandsArr, JAVA_INT pointsLen, JAVA_OBJECT pointsArr) {
    CGContextRef context = UIGraphicsGetCurrentContext();
    CGContextBeginPath(context);
    JAVA_INT pointsIndex = 0;
    JAVA_BYTE currType;
#ifndef NEW_CODENAME_ONE_VM
    org_xmlvm_runtime_XMLVMArray* intArray = commandsArr;
    JAVA_ARRAY_BYTE* commands = (JAVA_ARRAY_BYTE*)intArray->fields.org_xmlvm_runtime_XMLVMArray.array_;
    org_xmlvm_runtime_XMLVMArray* floatArray = commandsArr;
    JAVA_ARRAY_FLOAT* points = (JAVA_ARRAY_FLOAT*)floatArray->fields.org_xmlvm_runtime_XMLVMArray.array_;
#else
    JAVA_ARRAY_BYTE* commands = (JAVA_BYTE*)CN1_ARRAY_DATA((JAVA_ARRAY)commandsArr);
    JAVA_ARRAY_FLOAT* points = (JAVA_FLOAT*)CN1_ARRAY_DATA((JAVA_ARRAY)pointsArr);
#endif
    
    
    CGFloat px1, px2, px3, px4, py1, py2, py3, py4;
    for (JAVA_INT cmdIndex = 0; cmdIndex < commandsLen; cmdIndex++) {
        currType = (JAVA_INT)commands[cmdIndex];
        switch (currType) {
            case CN1_SEG_MOVETO: {
                px1 = points[pointsIndex++];
                py1 = points[pointsIndex++];
                CGContextMoveToPoint(context, px1, py1);
                break;
            }
                
            case CN1_SEG_LINETO: {
                px1 = points[pointsIndex++];
                py1 = points[pointsIndex++];
                CGContextAddLineToPoint(context, px1, py1);
                break;
            }
                
            case CN1_SEG_QUADTO: {
                px1 = points[pointsIndex++];
                py1 = points[pointsIndex++];
                px2 = points[pointsIndex++];
                py2 = points[pointsIndex++];
                CGContextAddQuadCurveToPoint(context, px1, py1, px2, py2);
                break;
            }
                
            case CN1_SEG_CUBICTO: {
                px1 = points[pointsIndex++];
                py1 = points[pointsIndex++];
                px2 = points[pointsIndex++];
                py2 = points[pointsIndex++];
                px3 = points[pointsIndex++];
                py3 = points[pointsIndex++];
                CGContextAddCurveToPoint(context, px1, py1, px2, py2, px3, py3);
                break;
            }
                
            case CN1_SEG_CLOSE: {
                CGContextClosePath(context);
                break;
            }
                
                
                
        }
        
    }
    
    return context;
}


static CGContextRef cn1CreateARGBBitmapContext(CGSize size) {

    CGColorSpaceRef colorSpace = CGColorSpaceCreateDeviceRGB();
    if (colorSpace == NULL) {
        CN1Log(@"Error allocating color space");
        return NULL;
    }
    void *bitmapData = malloc(size.width * size.height * 4);
    if (bitmapData == NULL) {
        CN1Log(@"Error: Memory not allocated!");
        CGColorSpaceRelease(colorSpace);
        return NULL;
    }
    CGContextRef context = CGBitmapContextCreate(bitmapData, size.width, size.height, 8, size.width * 4, colorSpace, kCGImageAlphaPremultipliedFirst);
    CGColorSpaceRelease(colorSpace);
    if (context == NULL) {
        CN1Log(@"Error:  Context not created");
        free(bitmapData);
        return NULL;
    }
    return context;
}

static UInt8* cn1CreateBitmap(CN1Image* image) {
    CGContextRef context = cn1CreateARGBBitmapContext(image.size);
    if (context == NULL) return NULL;
    CGRect rect = CGRectMake(0.0f, 0.0f, image.size.width, image.size.height);
    CGContextClearRect(context, rect);
#if TARGET_OS_OSX
    // NSImage holds representations rather than a bitmap, so the CGImage is
    // asked for at the rect being drawn rather than read off a property.
    CGContextDrawImage(context, rect, CN1AppKitCGImageFromNSImage(image));
#else
    CGContextDrawImage(context, rect, image.CGImage);
#endif
    UInt8* data = CGBitmapContextGetData(context);
    CGContextRelease(context);
    return data;
}

static void cn1MaskifyBitmap(UInt8* bits, int width, int height) {
    int len = width * height * 4;
    
    for (int i=0; i<len; i+=4) {
        bits[i+1] = bits[i+2] = bits[i + 3] = 0;
        
    }
}

static CN1Image* cn1ImageWithBits(UInt8* bits, int width, int height) {
    CGColorSpaceRef colorSpace = CGColorSpaceCreateDeviceRGB();
    if (colorSpace == NULL) {
        CN1Log(@"Error allocating color space");
        return NULL;
    }
    CGContextRef context = CGBitmapContextCreate(bits, width, height, 8, width * 4, colorSpace, kCGImageAlphaPremultipliedFirst);
    if (context == NULL) {
        NSLog(@"Error: context not created");
        CGColorSpaceRelease(colorSpace);
        return NULL;
    }
    CGColorSpaceRelease(colorSpace);
    CGImageRef imageRef = CGBitmapContextCreateImage(context);
    free(CGBitmapContextGetData(context));
    CGContextRelease(context);
#if TARGET_OS_OSX
    CN1Image* newImage = CN1AppleImageWithCGImage(imageRef);
#else
    CN1Image* newImage = [CN1Image imageWithCGImage:imageRef];
#endif
    CFRelease(imageRef);
    return newImage;
    
    
}
void Java_com_codename1_impl_ios_IOSNative_nativeDrawShadowMutable(CN1_THREAD_STATE_MULTI_ARG JAVA_LONG image, 
    JAVA_INT x, JAVA_INT y, JAVA_INT offsetX, JAVA_INT offsetY, JAVA_INT blurRadius, JAVA_INT spreadRadius, JAVA_INT color, JAVA_FLOAT opacity) {
// UIKit-only helper. AppKit's equivalent is a different API rather than a
// renamed one, so this is inert on the native macOS port until it is ported.
#if TARGET_OS_OSX
#else
    
    CN1Image* i = [(BRIDGE_CAST GLUIImage*)image getImage];
    
    UInt8 *inbits = cn1CreateBitmap(i);
    if (inbits == NULL) {
        CN1Log(@"Error:  Failed to create bitmap for shadow");
        return;
    }
    cn1MaskifyBitmap(inbits, floor(i.size.width), floor(i.size.height));
    
    CN1Image* mask = cn1ImageWithBits(inbits, floor(i.size.width), floor(i.size.height));
    //free(inbits);
    if (mask == NULL) {
        CN1Log(@"Error: Failed to generate image for shadow from bitmap");
        return;
    }
    CGContextRef context = UIGraphicsGetCurrentContext();
    CGContextSaveGState(context);
    if (currentMutableTransformSet) {
        
        CGContextConcatCTM(context, currentMutableTransform);
    }

    int renderWidth = floor(i.size.width) + 2 * spreadRadius;
    int renderHeight = floor(i.size.height) + 2 * spreadRadius;
    int renderX = x + offsetX - spreadRadius;
    int renderY = y + offsetY - spreadRadius;

    CGContextSetShadowWithColor(context, CGSizeMake(0, 0), blurRadius, [UIColorFromRGB(color, 255) CGColor]);
    [mask drawInRect:CGRectMake(renderX, renderY, renderWidth, renderHeight) blendMode:kCGBlendModeNormal alpha: opacity];
    
    CGContextRestoreGState(context);
    
    

#endif
}

void Java_com_codename1_impl_ios_IOSImplementation_nativeDrawImageMutableImpl
(void* peer, int alpha, int x, int y, int width, int height, int renderingHints) {
#ifdef CN1_USE_METAL
    {
        GLUIImage *target = [CodenameOne_GLViewController instance].currentMutableImage;
        if (target == nil) return;
        DrawImage *f = [[DrawImage alloc] initWithArgs:alpha xpos:x ypos:y i:(BRIDGE_CAST GLUIImage*)peer w:width h:height];
        [f setRenderingHints:renderingHints];
        [f setTarget:target];
        [CodenameOne_GLViewController upcoming:f];
#ifndef CN1_USE_ARC
        [f release];
#endif
        return;
    }
#endif
    //CN1Log(@"Java_com_codename1_impl_ios_IOSImplementation_nativeDrawImageMutableImpl %i started at %i, %i", (int)peer, x, y);
    CN1Image* i = [(BRIDGE_CAST GLUIImage*)peer getImage];
    CGContextRef context = UIGraphicsGetCurrentContext();
    if (currentMutableTransformSet) {
        CGContextSaveGState(context);
        CGContextConcatCTM(context, currentMutableTransform);
    }
    if (alpha == 255) {
        [i drawInRect:CGRectMake(x, y, width, height)];
    } else {
    #if TARGET_OS_OSX
    // NSImage takes the source rect and a compositing operation where UIImage
    // takes a blend mode; NSZeroRect means the whole image, and SourceOver is
    // what kCGBlendModeNormal means.
    [i drawInRect:CGRectMake(x, y, width, height) fromRect:NSZeroRect
        operation:NSCompositingOperationSourceOver fraction:alpha/(CGFloat)255];
#else
    [i drawInRect:CGRectMake(x, y, width, height) blendMode:kCGBlendModeNormal alpha:alpha/(CGFloat)255];
#endif
    }
    if (currentMutableTransformSet) {
        CGContextRestoreGState(context);
    }
    //CN1Log(@"Java_com_codename1_impl_ios_IOSImplementation_nativeDrawImageMutableImpl finished");
}

#if TARGET_OS_WATCH || TARGET_OS_TV || TARGET_OS_OSX
#define CN1_SW_SIZE(str, fnt) ([(str) sizeWithAttributes:@{NSFontAttributeName: (fnt)}].width)
#else
#define CN1_SW_SIZE(str, fnt) ([(str) sizeWithFont:(fnt)].width)
#endif
#import "CN1StringWidth.h"

int Java_com_codename1_impl_ios_IOSImplementation_stringWidthNativeImpl
(void* peer, const char* str, int len) {
    //CN1Log(@"Java_com_codename1_impl_ios_IOSImplementation_stringWidthNativeImpl started");
    if(len == 0 || str == NULL) {
        return 0;
    }
    CN1Font* f = (BRIDGE_CAST CN1Font*)peer;
	NSString* s = [NSString stringWithUTF8String:str];
    //CN1Log(@"String is %@", s);
    //CN1Log(@"Font is %i", (int)f);
    //CN1Log(@"Java_com_codename1_impl_ios_IOSImplementation_stringWidthNativeImpl finished");
// macOS never had -[NSString sizeWithFont:] either; the attributed-string
// measurement below is the same answer for a plain font.
#if TARGET_OS_WATCH || TARGET_OS_TV || TARGET_OS_OSX
    if (s == nil) { return 0; }
    if (f == nil) { f = [CN1Font systemFontOfSize:16.0]; }
#endif
    // CN1StringWidthOf counts trailing whitespace, which Apple's sizing drops
    // for a right-to-left string; see CN1StringWidth.h.
    return (int)CN1StringWidthOf(s, f);
}


int Java_com_codename1_impl_ios_IOSImplementation_charWidthNativeImpl
(void* peer, int chr) {
    CN1Font* f = (BRIDGE_CAST CN1Font*)peer;
// macOS never had -[NSString sizeWithFont:] either; the attributed-string
// measurement below is the same answer for a plain font.
#if TARGET_OS_WATCH || TARGET_OS_TV || TARGET_OS_OSX
    if (f == nil) { f = [CN1Font systemFontOfSize:16.0]; }
    return [[NSString stringWithCharacters:((const unichar *)&chr) length:1] sizeWithAttributes:@{NSFontAttributeName: f}].width;
#else
    return [[NSString stringWithCharacters:((const unichar *)&chr) length:1] sizeWithFont:f].width;
#endif
}


int Java_com_codename1_impl_ios_IOSImplementation_getFontHeightNativeImpl
(void* peer) {
    CN1Font* f = (BRIDGE_CAST CN1Font*)peer;
#if TARGET_OS_OSX
    return (int)CN1AppleFontLineHeight(f);
#else
    return (int)[f lineHeight];
#endif
}

int Java_com_codename1_impl_ios_IOSImplementation_getFontAscentNativeImpl
(void* peer){
    CN1Font* f = (BRIDGE_CAST CN1Font*)peer;
    return (int)roundf([f ascender]);
}

int Java_com_codename1_impl_ios_IOSImplementation_getFontDescentNativeImpl
(void* peer){
    CN1Font* f = (BRIDGE_CAST CN1Font*)peer;
    return (int)roundf([f descender]);
}

void vibrateDevice() {
#if !TARGET_OS_WATCH
    AudioServicesPlayAlertSound(kSystemSoundID_Vibrate);
#endif
}

void* Java_com_codename1_impl_ios_IOSImplementation_createSystemFontImpl
(int face, int style, int size) {
	POOL_BEGIN();
    //CN1Log(@"Java_com_codename1_impl_ios_IOSImplementation_createSystemFontImpl started");
    int pSize = 14;
    
    // size small
    if(size == 8) {
        pSize = 11;
    } else {
        // large
        if(size == 16) {
            pSize = 20;
        }
    }
    
    pSize *= scaleValue;
    
    CN1Font* fnt;
    
    // if this is a monospace font
    if((face & 32) == 32) {
        fnt = [CN1Font fontWithName:@"Courier" size:pSize];
    } else {
        // bold
        if((style & 1) == 1) {
            fnt = [CN1Font boldSystemFontOfSize:pSize];
        } else {
            // italic
            if((style & 2) == 2) {
#if TARGET_OS_OSX
                // NSFont has no italicSystemFontOfSize:, so the trait is applied
                // to the system font instead. NSFontManager returns the input
                // font unchanged when the family has no italic face, which is
                // the same graceful degradation UIFont gives.
                fnt = [[NSFontManager sharedFontManager]
                        convertFont:[NSFont systemFontOfSize:pSize]
                        toHaveTrait:NSItalicFontMask];
#else
                fnt = [CN1Font italicSystemFontOfSize:pSize];
#endif
            } else {
                fnt = [CN1Font systemFontOfSize:pSize];
            }
        }
    }
#ifndef CN1_USE_ARC
    [fnt retain];
#endif
    POOL_END();
    //CN1Log(@"Java_com_codename1_impl_ios_IOSImplementation_createSystemFontImpl finished %i", (int)fnt);
    return (BRIDGE_CAST void*)fnt;
}


/*
 * Class:     com_codename1_impl_ios_IOSImplementation
 * Method:    getDisplayWidth
 * Signature: ()I
 */
int Java_com_codename1_impl_ios_IOSImplementation_getDisplayWidthImpl() {
#if TARGET_OS_WATCH
    // No CN1View metrics on watchOS; the CG surface is the source of truth.
    // scaleValue is 1 on the watch slice, so logical points == CN1 pixels.
    CN1WatchRenderingView *v = [CN1WatchHost sharedHost].renderingView;
    if (v != nil && [v logicalWidth] > 0) {
        return [v logicalWidth];
    }
#endif
#if TARGET_OS_OSX
    // The window is the source of truth on macOS, and this is where it gets
    // built: the framework asks for the display size before it lays anything
    // out, which makes it the earliest point that is both on a real thread and
    // certain to happen. There is no fixed screen to fall back on the way a
    // phone has one.
    return [CN1MacHost sharedHost].displayWidth;
#else
    return displayWidth;
#endif
}

/*
 * Class:     com_codename1_impl_ios_IOSImplementation
 * Method:    getDisplayHeight
 * Signature: ()I
 */
int
Java_com_codename1_impl_ios_IOSImplementation_getDisplayHeightImpl() {
    //GET_DIPLAY_HEIGHT_MARKER
#if TARGET_OS_WATCH
    CN1WatchRenderingView *v = [CN1WatchHost sharedHost].renderingView;
    if (v != nil && [v logicalHeight] > 0) {
        return [v logicalHeight];
    }
#endif
#if TARGET_OS_OSX
    return [CN1MacHost sharedHost].displayHeight;
#else
    return displayHeight;
#endif
}


void Java_com_codename1_impl_ios_IOSImplementation_flushBufferImpl
(void* peer, int x, int y, int width, int height) {
#if TARGET_OS_OSX
    // This entry point flushes the main PaintSurface. Secondary windows use
    // macWindowFlush directly. Creating a window's cached Graphics can leave
    // its view selected before the main surface's pending repaint is flushed;
    // make the destination explicit so that repaint cannot cover the dialog.
    [CN1MacHost sharedHost].activeRenderingView = nil;
#endif
    //CN1Log(@"Java_com_codename1_impl_ios_IOSImplementation_flushBufferImpl started");
    [[CodenameOne_GLViewController instance] flushBuffer:(BRIDGE_CAST CN1Image *)peer x:x y:y width:width height:height];
    //CN1Log(@"Java_com_codename1_impl_ios_IOSImplementation_flushBufferImpl finished");
}

void Java_com_codename1_impl_ios_IOSImplementation_flushBufferForReadbackImpl
(int x, int y, int width, int height) {
    [[CodenameOne_GLViewController instance] flushBufferForReadback:x y:y width:width height:height];
}


void Java_com_codename1_impl_ios_IOSImplementation_setNativeClippingMutableImpl
(int x, int y, int width, int height, int clipApplied) {
#ifdef CN1_USE_METAL
    {
        GLUIImage *target = [CodenameOne_GLViewController instance].currentMutableImage;
        if (target == nil) return;
        ClipRect *f = [[ClipRect alloc] initWithArgs:x ypos:y w:width h:height f:clipApplied];
        [f setTarget:target];
        [[CodenameOne_GLViewController instance] upcomingAddClip:f];
#ifndef CN1_USE_ARC
        [f release];
#endif
        return;
    }
#endif
    CGContextRef context = UIGraphicsGetCurrentContext();
    //CN1Log(@"Native mutable clipping applied %i on context %i x: %i y: %i width: %i height: %i", clipApplied, (int)context, x, y, width, height);
    //if(clipApplied) {
    CGContextRestoreGState(context);
    //}
    CGContextSaveGState(context);
    UIRectClip(CGRectMake(x, y, width, height));
    //CN1Log(@"Java_com_codename1_impl_ios_IOSImplementation_setNativeClippingMutableImpl finished");
}

void Java_com_codename1_impl_ios_IOSImplementation_setNativeClippingShapeMutableImpl
(int numCommands, JAVA_OBJECT commands, int numPoints, JAVA_OBJECT points)
{
#ifdef CN1_USE_METAL
    // Polygon-shape clipping for mutable images on Metal (#3921). Queue a
    // ClipRect polygon op against the mutable target; its execute method
    // on the drain path routes through CN1MetalApplyPolygonStencilClip,
    // which fills the polygon into the per-mutable-image stencil texture
    // (allocated by CN1MetalBeginMutableImageDraw) and switches the
    // depth-stencil state so subsequent draws on the mutable's encoder
    // are masked to the polygon shape.
    //
    // The points buffer received here is a full GeneralPath dump: anchor
    // + control coords interleaved as float pairs. Curve control points
    // can sit outside the actual rasterised path, but CN1's clip
    // construction only emits polygon paths through this entry point
    // (Java side: NativeGraphics.clipRect:4670 -> inverseClip path
    // intersect, which only produces line segments). For non-polygon
    // shapes a future patch can route through an alpha-mask stencil
    // fill; today the line-only assumption matches every clip CN1 can
    // build.
    (void)numCommands; (void)commands;
    GLUIImage *target = [CodenameOne_GLViewController instance].currentMutableImage;
    if (target == nil) return;
#ifndef NEW_CODENAME_ONE_VM
    org_xmlvm_runtime_XMLVMArray* pArray = points;
    JAVA_ARRAY_FLOAT* data = (JAVA_ARRAY_FLOAT*)pArray->fields.org_xmlvm_runtime_XMLVMArray.array_;
    int bufferLen = pArray->fields.org_xmlvm_runtime_XMLVMArray.length_;
#else
    JAVA_ARRAY_FLOAT* data = (JAVA_ARRAY_FLOAT*)CN1_ARRAY_DATA((JAVA_ARRAY)points);
    int bufferLen = ((JAVA_ARRAY)points)->length;
#endif
    // Use the Java-passed `numPoints` (the actual used float count from
    // shape.getPointsSize()) -- the underlying buffer is reused / grown-
    // only by getTmpNativeDrawShape_coords, so its JAVA_ARRAY length can
    // exceed the actual point count and trailing slots contain stale
    // data from previous (larger) shapes. Reading those would inject
    // spurious polygon vertices that produce visible spike artefacts in
    // the clipped fill (#3921 / PR #4924).
    int len = numPoints;
    if (len > bufferLen) len = bufferLen; // safety clamp
    if (len < 6 || data == NULL) return; // need at least 3 (x, y) pairs
    int numPairs = len / 2;
    JAVA_FLOAT x[numPairs];
    JAVA_FLOAT y[numPairs];
    for (int i = 0; i < numPairs; i++) {
        x[i] = data[i * 2];
        y[i] = data[i * 2 + 1];
    }
    ClipRect *f = [[ClipRect alloc] initWithPolygon:x y:y length:numPairs];
    [f setTarget:target];
    [[CodenameOne_GLViewController instance] upcomingAddClip:f];
#ifndef CN1_USE_ARC
    [f release];
#endif
#else
    CGContextRef context = UIGraphicsGetCurrentContext();
    CGContextRestoreGState(context);
    CGContextSaveGState(context);
    CGContextClip(Java_com_codename1_impl_ios_IOSImplementation_drawPath(CN1_THREAD_GET_STATE_PASS_ARG numCommands, commands, numPoints, points));
#endif
}

void Java_com_codename1_impl_ios_IOSImplementation_setNativeClippingGlobalImpl
(int x, int y, int width, int height, int clipApplied) {
    //    CN1Log(@"Native global clipping applied: %i x: %i y: %i width: %i height: %i", clipApplied, x, y, width, height);
    ClipRect* f = [[ClipRect alloc] initWithArgs:x ypos:y w:width h:height f:clipApplied];
    [[CodenameOne_GLViewController instance] upcomingAddClip:f];
#ifndef CN1_USE_ARC
    [f release];
#endif
    //CN1Log(@"Java_com_codename1_impl_ios_IOSImplementation_setNativeClippingGlobalImpl finished");
}

void Java_com_codename1_impl_ios_IOSImplementation_setNativeClippingMaskGlobalImpl(JAVA_LONG textureName, JAVA_INT x, JAVA_INT y, JAVA_INT w, JAVA_INT h)
{
    ClipRect* f = [[ClipRect alloc] initWithArgs:x ypos:y w:w h:h f:0 texture:textureName];
    [[CodenameOne_GLViewController instance] upcomingAddClip:f];
#ifndef CN1_USE_ARC
    [f release];
#endif
}

void Java_com_codename1_impl_ios_IOSImplementation_setNativeClippingPolygonGlobalImpl(JAVA_OBJECT points)
{
// Runs on macOS too. This was stubbed out behind TARGET_OS_OSX as a
// "UIKit-only helper", and it is nothing of the sort: the body builds a
// ClipRect from the polygon and queues it with upcomingAddClip, exactly as
// the RECT clip immediately above does -- no UIKit anywhere -- and
// ClipRect's own Metal branch renders a polygon through the stencil, which
// is how iOS Metal satisfies these same tests.
//
// Stubbed, every non-rectangular clip was silently discarded and the last
// rectangle stood in for it. Measured on the running Mac app: 13957 clips
// reached the native layer and NOT ONE arrived as a polygon. That is the
// whole of the rotated-clip failure (the fill covered the entire cell) and
// of the SVG one (clipped_badge and gradient_circle drawn as oversized
// unclipped shapes) -- one dropped call, two "rendering defects".
#ifndef NEW_CODENAME_ONE_VM
    org_xmlvm_runtime_XMLVMArray* pArray = points;
    JAVA_ARRAY_FLOAT* data = (JAVA_ARRAY_FLOAT*)pArray->fields.org_xmlvm_runtime_XMLVMArray.array_;
    int len = pArray->fields.org_xmlvm_runtime_XMLVMArray.length_;
#else
    JAVA_ARRAY_FLOAT* data = (JAVA_ARRAY_FLOAT*)CN1_ARRAY_DATA((JAVA_ARRAY)points);
    int len = ((JAVA_ARRAY)points)->length;
#endif
    //CN1Log(@"Len is %d", len);
    JAVA_FLOAT x[len/2];
    JAVA_FLOAT y[len/2];
    
    int j = 0;
    for ( int i=0; i<len; i+=2){
        
        x[j] = data[i];
        y[j] = data[i+1];
        j++;
    }
    
    ClipRect* f = [[ClipRect alloc] initWithPolygon:x y:y length:len/2];
    [[CodenameOne_GLViewController instance] upcomingAddClip:f];
#ifndef CN1_USE_ARC
    [f release];
#endif
}


void Java_com_codename1_impl_ios_IOSImplementation_nativeDrawLineMutableImpl
(int color, int alpha, int x1, int y1, int x2, int y2) {
#ifdef CN1_USE_METAL
    {
        GLUIImage *target = [CodenameOne_GLViewController instance].currentMutableImage;
        if (target == nil) return;
        DrawLine *f = [[DrawLine alloc] initWithArgs:color a:alpha xpos1:x1 ypos1:y1 xpos2:x2 ypos2:y2];
        [f setTarget:target];
        [CodenameOne_GLViewController upcoming:f];
#ifndef CN1_USE_ARC
        [f release];
#endif
        return;
    }
#endif
    //CN1Log(@"Java_com_codename1_impl_ios_IOSImplementation_nativeDrawLineMutableImpl started");
    [UIColorFromRGB(color, alpha) set];
    CGContextRef context = UIGraphicsGetCurrentContext();
    if (currentMutableTransformSet) {
        CGContextSaveGState(context);
        CGContextConcatCTM(context, currentMutableTransform);
    }
    CGContextMoveToPoint(context, x1, y1);
    CGContextAddLineToPoint(context, x2, y2);
    CGContextStrokePath(context);
    if (currentMutableTransformSet) {
        CGContextRestoreGState(context);
    }
    //CN1Log(@"Java_com_codename1_impl_ios_IOSImplementation_nativeDrawLineMutableImpl finished");
}

void Java_com_codename1_impl_ios_IOSImplementation_nativeDrawLineGlobalImpl
(int color, int alpha, int x1, int y1, int x2, int y2) {
    //CN1Log(@"Java_com_codename1_impl_ios_IOSImplementation_nativeDrawLineGlobalImpl started");
    DrawLine* f = [[DrawLine alloc] initWithArgs:color a:alpha xpos1:x1 ypos1:y1 xpos2:x2 ypos2:y2];
    [CodenameOne_GLViewController upcoming:f];
#ifndef CN1_USE_ARC
    [f release];
#endif
    //CN1Log(@"Java_com_codename1_impl_ios_IOSImplementation_nativeDrawLineGlobalImpl finished");
}

void Java_com_codename1_impl_ios_IOSImplementation_nativeBlurScreenRegionImpl
(int x, int y, int width, int height, float radius) {
    BlurRegion* f = [[BlurRegion alloc] initWithArgs:x ypos:y w:width h:height r:radius];
    [CodenameOne_GLViewController upcoming:f];
#ifndef CN1_USE_ARC
    [f release];
#endif
}

void Java_com_codename1_impl_ios_IOSImplementation_nativeGlassScreenRegionImpl
(int x, int y, int width, int height, float radius, float cornerRadius, float sat,
 float scale, float offset, float refract, float specular, float curve, float curveMid, float outline) {
    BlurRegion* f = [[BlurRegion alloc] initWithGlassArgs:x ypos:y w:width h:height r:radius
                                             cornerRadius:cornerRadius sat:sat scale:scale
                                                   offset:offset refract:refract specular:specular
                                                    curve:curve curveMid:curveMid outline:outline];
    [CodenameOne_GLViewController upcoming:f];
#ifndef CN1_USE_ARC
    [f release];
#endif
}

void Java_com_codename1_impl_ios_IOSImplementation_nativeLensScreenRegionImpl
(int x, int y, int width, int height, float cornerRadius, float magnify,
 float aberration, int tintColor, float tintStrength) {
    BlurRegion* f = [[BlurRegion alloc] initWithLensArgs:x ypos:y w:width h:height
                                            cornerRadius:cornerRadius magnify:magnify
                                              aberration:aberration tintColor:tintColor tintStrength:tintStrength];
    [CodenameOne_GLViewController upcoming:f];
#ifndef CN1_USE_ARC
    [f release];
#endif
}

void Java_com_codename1_impl_ios_IOSImplementation_nativeGlassLensScreenRegionImpl
(int x, int y, int width, int height, float cornerRadius, const float* optics, int count, float amount) {
    BlurRegion* f = [[BlurRegion alloc] initWithGlassLensArgs:x ypos:y w:width h:height cornerRadius:cornerRadius
                                                       optics:optics count:count amount:amount];
    [CodenameOne_GLViewController upcoming:f];
#ifndef CN1_USE_ARC
    [f release];
#endif
}

// Defined further down; declared here for the mask hand-off below.
void* Java_com_codename1_impl_ios_IOSImplementation_finishDrawingOnImageImpl();

void Java_com_codename1_impl_ios_IOSImplementation_nativeColorMatrixScreenRegionImpl
(int x, int y, int width, int height, const float* matrix, void* maskPeer, float cornerRadius, float amount) {
    if (maskPeer != NULL && ((BRIDGE_CAST void*)[CodenameOne_GLViewController instance].currentMutableImage) == maskPeer) {
        // The mask is still being drawn into; close it so its texture is complete.
        Java_com_codename1_impl_ios_IOSImplementation_finishDrawingOnImageImpl();
    }
    BlurRegion* f = [[BlurRegion alloc] initWithColorMatrixArgs:x ypos:y w:width h:height matrix:matrix
                                                           mask:(BRIDGE_CAST GLUIImage*)maskPeer
                                                   cornerRadius:cornerRadius amount:amount];
    [CodenameOne_GLViewController upcoming:f];
#ifndef CN1_USE_ARC
    [f release];
#endif
}

void Java_com_codename1_impl_ios_IOSImplementation_nativeRotateGlobalImpl
(float angle, int x, int y) {
    //CN1Log(@"Java_com_codename1_impl_ios_IOSImplementation_nativeDrawLineGlobalImpl started");
    Rotate* f = [[Rotate alloc] initWithArgs:angle xx:x yy:y];
    [CodenameOne_GLViewController upcoming:f];
#ifndef CN1_USE_ARC
    [f release];
#endif
    //CN1Log(@"Java_com_codename1_impl_ios_IOSImplementation_nativeDrawLineGlobalImpl finished");
}

void Java_com_codename1_impl_ios_IOSImplementation_nativeFillRectMutableImpl
(int color, int alpha, int x, int y, int width, int height) {
#ifdef CN1_USE_METAL
    {
        GLUIImage *target = [CodenameOne_GLViewController instance].currentMutableImage;
        if (target == nil) return;
        FillRect *f = [[FillRect alloc] initWithArgs:color a:alpha xpos:x ypos:y w:width h:height];
        [f setTarget:target];
        [CodenameOne_GLViewController upcoming:f];
#ifndef CN1_USE_ARC
        [f release];
#endif
        return;
    }
#endif
    //CN1Log(@"Java_com_codename1_impl_ios_IOSImplementation_nativeFillRectMutableImpl started");
    [UIColorFromRGB(color, alpha) set];
    CGContextRef context = UIGraphicsGetCurrentContext();
    if (currentMutableTransformSet) {
        CGContextSaveGState(context);
        CGContextConcatCTM(context, currentMutableTransform);
    }
    CGContextFillRect(context, CGRectMake(x, y, width, height));
    if (currentMutableTransformSet) {
        CGContextRestoreGState(context);
    }
    //CN1Log(@"Java_com_codename1_impl_ios_IOSImplementation_nativeFillRectMutableImpl finished");
}

void Java_com_codename1_impl_ios_IOSImplementation_clearRectMutable(int x, int y, int w, int h) {
#ifdef CN1_USE_METAL
    {
        GLUIImage *target = [CodenameOne_GLViewController instance].currentMutableImage;
        if (target == nil) return;
        ClearRect *f = [[ClearRect alloc] initWithArgs:x ypos:y w:w h:h];
        [f setTarget:target];
        [CodenameOne_GLViewController upcoming:f];
#ifndef CN1_USE_ARC
        [f release];
#endif
        return;
    }
#endif
    CGContextRef context = UIGraphicsGetCurrentContext();
    if (currentMutableTransformSet) {
        CGContextSaveGState(context);
        CGContextConcatCTM(context, currentMutableTransform);
    }
    CGContextClearRect(context, CGRectMake(x, y, w, h));
    if (currentMutableTransformSet) {
        CGContextRestoreGState(context);
    }

}

void Java_com_codename1_impl_ios_IOSImplementation_clearRectGlobal(int x, int y, int w, int h) {
    ClearRect* f = [[ClearRect alloc] initWithArgs:x ypos:y w:w h:h];
    [CodenameOne_GLViewController upcoming:f];
#ifndef CN1_USE_ARC
    [f release];
#endif
}

void Java_com_codename1_impl_ios_IOSImplementation_nativeFillRectGlobalImpl
(int color, int alpha, int x, int y, int width, int height) {
    //CN1Log(@"Java_com_codename1_impl_ios_IOSImplementation_nativeFillRectGlobalImpl started");
    FillRect* f = [[FillRect alloc] initWithArgs:color a:alpha xpos:x ypos:y w:width h:height];
    [CodenameOne_GLViewController upcoming:f];
#ifndef CN1_USE_ARC
    [f release];
#endif
    //CN1Log(@"Java_com_codename1_impl_ios_IOSImplementation_nativeFillRectGlobalImpl finished");
}

void Java_com_codename1_impl_ios_IOSImplementation_nativeDrawRectMutableImpl
(int color, int alpha, int x, int y, int width, int height) {
#ifdef CN1_USE_METAL
    {
        GLUIImage *target = [CodenameOne_GLViewController instance].currentMutableImage;
        if (target == nil) return;
        DrawRect *f = [[DrawRect alloc] initWithArgs:color a:alpha xpos:x ypos:y w:width h:height];
        [f setTarget:target];
        [CodenameOne_GLViewController upcoming:f];
#ifndef CN1_USE_ARC
        [f release];
#endif
        return;
    }
#endif
    //CN1Log(@"Java_com_codename1_impl_ios_IOSImplementation_nativeDrawRectMutableImpl started");
    [UIColorFromRGB(color, alpha) set];
    CGContextRef context = UIGraphicsGetCurrentContext();
    if (currentMutableTransformSet) {
        CGContextSaveGState(context);
        CGContextConcatCTM(context, currentMutableTransform);
    }
    CGContextStrokeRect(context, CGRectMake(x, y, width, height));
    if (currentMutableTransformSet) {
        CGContextRestoreGState(context);
    }
    //CN1Log(@"Java_com_codename1_impl_ios_IOSImplementation_nativeDrawRectMutableImpl finished");
}

void Java_com_codename1_impl_ios_IOSImplementation_nativeDrawRectGlobalImpl
(int color, int alpha, int x, int y, int width, int height) {
    //CN1Log(@"Java_com_codename1_impl_ios_IOSImplementation_nativeDrawRectImpl started");
    DrawRect* f = [[DrawRect alloc] initWithArgs:color a:alpha xpos:x ypos:y w:width h:height];
    [CodenameOne_GLViewController upcoming:f];
#ifndef CN1_USE_ARC
    [f release];
#endif
    //CN1Log(@"Java_com_codename1_impl_ios_IOSImplementation_nativeDrawRectImpl finished");
}

void Java_com_codename1_impl_ios_IOSImplementation_nativeDrawStringMutableImpl
(int color, int alpha, void* fontPeer, NSString* str, int x, int y) {
#ifdef CN1_USE_METAL
    {
        GLUIImage *target = [CodenameOne_GLViewController instance].currentMutableImage;
        if (target == nil) return;
        DrawString *f = [[DrawString alloc] initWithArgs:color a:alpha xpos:x ypos:y s:str f:(BRIDGE_CAST CN1Font*)fontPeer];
        [f setTarget:target];
        [CodenameOne_GLViewController upcoming:f];
#ifndef CN1_USE_ARC
        [f release];
#endif
        return;
    }
#endif
    //CN1Log(@"Java_com_codename1_impl_ios_IOSImplementation_nativeDrawStringMutableImpl started");
#if TARGET_OS_WATCH
    // On watch the instance's drawString enqueues a SCREEN op; for the mutable
    // image we must draw straight into the active UIGraphics image context
    // (set up by startDrawingOnImageImpl) or the text never lands in the image.
    {
        CGContextRef context = UIGraphicsGetCurrentContext();
        if (context == NULL) { return; }
        CN1Font *f = (BRIDGE_CAST CN1Font*)fontPeer;
        if (f == nil) { f = [CN1Font systemFontOfSize:16.0]; }
        if (str == nil) { return; }
        CGContextSaveGState(context);
        if (currentMutableTransformSet) {
            CGContextConcatCTM(context, currentMutableTransform);
        }
        CGFloat rr = ((color >> 16) & 0xff) / 255.0;
        CGFloat gg = ((color >> 8) & 0xff) / 255.0;
        CGFloat bb = (color & 0xff) / 255.0;
        NSDictionary *attrs = @{
            NSFontAttributeName : f,
            NSForegroundColorAttributeName : [UIColor colorWithRed:rr green:gg blue:bb alpha:alpha / 255.0]
        };
        [str drawAtPoint:CGPointMake(x, y) withAttributes:attrs];
        CGContextRestoreGState(context);
    }
    return;
#else
    [[CodenameOne_GLViewController instance] drawString:color alpha:alpha font:(BRIDGE_CAST CN1Font*)fontPeer str:str x:x y:y];
#endif
    //CN1Log(@"Java_com_codename1_impl_ios_IOSImplementation_nativeDrawStringMutableImpl finished");
}

void Java_com_codename1_impl_ios_IOSImplementation_nativeDrawStringGlobalImpl
(int color, int alpha, void* fontPeer, NSString* str, int x, int y) {
    //CN1Log(@"Java_com_codename1_impl_ios_IOSImplementation_nativeDrawStringImpl started");
    DrawString* f = [[DrawString alloc] initWithArgs:color a:alpha xpos:x ypos:y s:str f:(BRIDGE_CAST CN1Font*)fontPeer];
    [CodenameOne_GLViewController upcoming:f];
#ifndef CN1_USE_ARC
    [f release];
#endif
    //CN1Log(@"Java_com_codename1_impl_ios_IOSImplementation_nativeDrawStringImpl finished");
}

void* Java_com_codename1_impl_ios_IOSImplementation_createNativeMutableImageImpl
(int width, int height, int argb) {
    //CN1Log(@"createNativeMutableImageImpl");
    BOOL opaque = ((argb & 0xff000000) == 0xff000000);
    UIGraphicsBeginImageContextWithOptions(CGSizeMake(width, height), opaque, 1.0);
    [UIColorFromARGB(argb) set];
    UIRectFill(CGRectMake(0, 0, width, height));
    CN1Image* img = UIGraphicsGetImageFromCurrentImageContext();
    UIGraphicsEndImageContext();
    //[img retain];
    //CN1Log(@"createNativeMutableImageImpl finished %i ", (int)img);
    GLUIImage* gl = [[GLUIImage alloc] initWithImage:img];
#ifdef CN1_USE_METAL
    // Phase 3 v2: stash the fill colour so when startDrawingOnImage
    // lazily allocates the Metal render-target texture (via
    // CN1MetalEnsureMutableTexture), the clear pass uses this colour
    // instead of (0,0,0,0). Mirrors UIRectFill(argb) above for the CG
    // backing, so screen-side DrawImage of a freshly-created mutable
    // sees the same starting pixels regardless of which backing wins.
    [gl setMtlMutableInitialARGB:argb];
#endif
    return (BRIDGE_CAST void*)gl;
}

void Java_com_codename1_impl_ios_IOSImplementation_startDrawingOnImageImpl
(int width, int height, void *peer) {
#ifdef CN1_USE_METAL
    {
        // Phase 3 v2: ensure the mutable image has a Metal render-target
        // texture sized to the requested dims, then publish it as the
        // current mutable target. Subsequent nativeXxxMutableImpl JNIs
        // queue ExecutableOps tagged with this target; drawFrame opens an
        // encoder against the texture when it drains them.
        GLUIImage *gl = (BRIDGE_CAST GLUIImage*)peer;
        CN1MetalEnsureMutableTexture(gl, width, height);
        [CodenameOne_GLViewController instance].currentMutableImage = gl;
        currentMutableTransformSet = NO;
        return;
    }
#endif
    //CN1Log(@"Java_com_codename1_impl_ios_IOSImplementation_startDrawingOnImageImpl");
    CN1Image* original = [(BRIDGE_CAST GLUIImage*)peer getImage];
    UIGraphicsBeginImageContextWithOptions(CGSizeMake(width, height), NO, 1.0);
    if(original != NULL) {
    #if TARGET_OS_OSX
    [original drawAtPoint:CGPointZero fromRect:NSZeroRect
                operation:NSCompositingOperationSourceOver fraction:1.0];
#else
    [original drawAtPoint:CGPointZero];
#endif
    }

    CGContextRef context = UIGraphicsGetCurrentContext();
    CGContextSaveGState(context);
    [CodenameOne_GLViewController instance].currentMutableImage = (BRIDGE_CAST GLUIImage*)peer;
    currentMutableTransformSet = NO;
    //CN1Log(@"Java_com_codename1_impl_ios_IOSImplementation_startDrawingOnImageImpl finished");
}

void* Java_com_codename1_impl_ios_IOSImplementation_finishDrawingOnImageImpl() {
#ifdef CN1_USE_METAL
    {
        // Phase 3 v2: clear the current mutable target. Pending ops (queued
        // between Begin/Finish) will drain on the next drawFrame; the
        // mutable's MTLTexture continues to hold its accumulated pixels.
        // Readback paths (Image.getRGB, encode-as-PNG/JPEG, toImage)
        // explicitly call CN1MetalFlushMutableImageSync before reading.
        GLUIImage *gl = [CodenameOne_GLViewController instance].currentMutableImage;
        [CodenameOne_GLViewController instance].currentMutableImage = nil;
        currentMutableTransformSet = NO;
        return (BRIDGE_CAST void*)gl;
    }
#endif
    CN1Image* img = UIGraphicsGetImageFromCurrentImageContext();
    //CN1Log(@"Java_com_codename1_impl_ios_IOSImplementation_finishDrawingOnImageImpl %i", ((int)img));
    UIGraphicsEndImageContext();
    GLUIImage *gl = [CodenameOne_GLViewController instance].currentMutableImage;
    [gl setImage:img];
    [CodenameOne_GLViewController instance].currentMutableImage = nil;
    currentMutableTransformSet = NO;
    return (BRIDGE_CAST void*)gl;
}

void Java_com_codename1_impl_ios_IOSImplementation_imageRgbToIntArrayCGImpl
(void* peer, int* arr, int x, int y, int width, int height, int imgWidth, int imgHeight);

void Java_com_codename1_impl_ios_IOSImplementation_imageRgbToIntArrayImpl
(void* peer, int* arr, int x, int y, int width, int height, int imgWidth, int imgHeight) {
#ifdef CN1_USE_METAL
    {
        // Phase 3 v2 readback. Was disabled in 9b2aaf11d on suspicion of a
        // DrawImage-test hang (GPU memory pressure → nextDrawable wedge),
        // but the legacy CG-from-CN1Image fallback returns the stale
        // initial-fill pixels for any mutable that's been drawn into via
        // Metal — animation/transition tests added in master #4821 then
        // emit empty grids and downstream EDT scheduling stalls trying
        // to advance to the next test.
        //
        // The original GPU-pressure concern is mitigated by the resource-
        // leak fix in commit e548d1afb (each transient GLUIImage no longer
        // pins +1 retains on its mtlMutableTexture / command buffer / read
        // textures). Reinstate the path so getRGB sees real Metal pixels.
        //
        // If we're still inside a draw-on-image session we must close it
        // first so the queued ops are visible to the drain (mirrors the
        // legacy path's finishDrawingOnImageImpl call below).
        GLUIImage *gl = (BRIDGE_CAST GLUIImage*)peer;
        if ([gl mtlMutableTexture] != nil) {
            BOOL stillDrawing = (((BRIDGE_CAST void*)[CodenameOne_GLViewController instance].currentMutableImage) == peer);
            BOOL savedTransformSet = currentMutableTransformSet;
            if (stillDrawing) {
                Java_com_codename1_impl_ios_IOSImplementation_finishDrawingOnImageImpl();
            }
            // flushBuffer dispatches synchronously to main and runs
            // drawFrame, which drains queued ExecutableOps -- including
            // any with target=this image -- through Begin/End mutable
            // encoders so the texture is up-to-date. The bounding rect
            // doesn't matter for the queue drain (drawFrame uses it only
            // for ClipRect.setDrawRect on screen ops).
            // Mutable image readback can be requested while draw ops are still
            // queued. Drain them synchronously before reading pixels so clip
            // and transform assertions inspect the image that was actually
            // drawn, not the previous renderer state.
            [[CodenameOne_GLViewController instance] flushBufferForReadback:0 y:0 width:displayWidth height:displayHeight];
            CN1MetalReadMutableImagePixels(gl, arr, x, y, width, height, imgWidth, imgHeight);
            if (stillDrawing) {
                Java_com_codename1_impl_ios_IOSImplementation_startDrawingOnImageImpl(imgWidth, imgHeight, peer);
                currentMutableTransformSet = savedTransformSet;
            }
            return;
        }
    }
#endif
    Java_com_codename1_impl_ios_IOSImplementation_imageRgbToIntArrayCGImpl(
        peer, arr, x, y, width, height, imgWidth, imgHeight);
}

/// The CoreGraphics reader: rasterises the picture into the caller's array. Kept
/// separate so the Metal fast path above can be checked against it.
void Java_com_codename1_impl_ios_IOSImplementation_imageRgbToIntArrayCGImpl
(void* peer, int* arr, int x, int y, int width, int height, int imgWidth, int imgHeight) {
    BOOL currentlyDrawing = NO;
    BOOL oldCurrentMutableTransformSet = currentMutableTransformSet;
    if(((BRIDGE_CAST void*)[CodenameOne_GLViewController instance].currentMutableImage) == peer) {
        currentlyDrawing = YES;
        Java_com_codename1_impl_ios_IOSImplementation_finishDrawingOnImageImpl();
    }
    // set all pixels to transparent white to solve http://code.google.com/p/codenameone/issues/detail?id=923
    // This caused a regression in masking for some reason...
    /*for(int iter = 0 ; iter < width * height ; iter++) {
        arr[iter] = 0xffffff;
    }*/
    CN1Image* img = [(BRIDGE_CAST GLUIImage*)peer getImage];
    CGColorSpaceRef coloSpaceRgb = CGColorSpaceCreateDeviceRGB();
    CGContextRef context = CGBitmapContextCreate(arr, width, height, 8, width * 4,
                                                 coloSpaceRgb,
                                                 kCGBitmapByteOrder32Little | kCGImageAlphaPremultipliedFirst);
    
    float scaleX = ((float)imgWidth)/((float)img.size.width);
    float scaleY = ((float)imgHeight)/((float)img.size.height);
    CGRect r = CGRectMake(-x / scaleX, -(imgHeight - y - height) / scaleY, img.size.width * scaleX, img.size.height * scaleY);
#if TARGET_OS_OSX
    CGImageRef cgImg = CN1AppleCGImageOf(img);
#else
    CGImageRef cgImg = [img CGImage];
#endif
    CGContextDrawImage(context, r, cgImg);
    
    CGColorSpaceRelease(coloSpaceRgb);
    CGContextRelease(context);
    if (currentlyDrawing) {
        Java_com_codename1_impl_ios_IOSImplementation_startDrawingOnImageImpl(imgWidth, imgHeight, peer);
        currentMutableTransformSet = oldCurrentMutableTransformSet;
    }
}



/// Whether this build can round a picture's corners as it draws it. Only the
/// Metal renderer has the shader; the GL and CoreGraphics paths do not, and the
/// caller keeps its own fallback for them.
JAVA_BOOLEAN Java_com_codename1_impl_ios_IOSImplementation_isRoundedImageDrawSupportedImpl(void) {
#if defined(CN1_USE_METAL) && !TARGET_OS_WATCH
    return JAVA_TRUE;
#else
    return JAVA_FALSE;
#endif
}

void Java_com_codename1_impl_ios_IOSImplementation_nativeDrawImageRoundedGlobalImpl
(void* peer, int alpha, int x, int y, int width, int height, int renderingHints, float cornerRadius,
 float u0, float v0, float du, float dv) {
#ifdef CN1_USE_METAL
    if(((BRIDGE_CAST void*)[CodenameOne_GLViewController instance].currentMutableImage) == peer) {
        Java_com_codename1_impl_ios_IOSImplementation_finishDrawingOnImageImpl();
    }
    DrawImage* f = [[DrawImage alloc] initWithArgs:alpha xpos:x ypos:y i:(BRIDGE_CAST GLUIImage*)peer w:width h:height];
    [f setRenderingHints:renderingHints];
    [f setCornerRadius:cornerRadius];
    [f setRegionX:u0 y:v0 w:du h:dv];
    [CodenameOne_GLViewController upcoming:f];
#ifndef CN1_USE_ARC
    [f release];
#endif
#else
    Java_com_codename1_impl_ios_IOSImplementation_nativeDrawImageGlobalImpl(peer, alpha, x, y, width, height, renderingHints);
#endif
}

void Java_com_codename1_impl_ios_IOSImplementation_nativeDrawImageRoundedMutableImpl
(void* peer, int alpha, int x, int y, int width, int height, int renderingHints, float cornerRadius,
 float u0, float v0, float du, float dv) {
#ifdef CN1_USE_METAL
    GLUIImage *target = [CodenameOne_GLViewController instance].currentMutableImage;
    if (target == nil) return;
    DrawImage *f = [[DrawImage alloc] initWithArgs:alpha xpos:x ypos:y i:(BRIDGE_CAST GLUIImage*)peer w:width h:height];
    [f setRenderingHints:renderingHints];
    [f setCornerRadius:cornerRadius];
    [f setRegionX:u0 y:v0 w:du h:dv];
    [f setTarget:target];
    [CodenameOne_GLViewController upcoming:f];
#ifndef CN1_USE_ARC
    [f release];
#endif
#else
    Java_com_codename1_impl_ios_IOSImplementation_nativeDrawImageMutableImpl(peer, alpha, x, y, width, height, renderingHints);
#endif
}

void Java_com_codename1_impl_ios_IOSImplementation_nativeDrawImageGlobalImpl
(void* peer, int alpha, int x, int y, int width, int height, int renderingHints) {
    //CN1Log(@"Java_com_codename1_impl_ios_IOSImplementation_nativeDrawImageGlobalImpl %i started at %i, %i", (int)peer, x, y);
    if(((BRIDGE_CAST void*)[CodenameOne_GLViewController instance].currentMutableImage) == peer) {
        Java_com_codename1_impl_ios_IOSImplementation_finishDrawingOnImageImpl();
    }
    DrawImage* f = [[DrawImage alloc] initWithArgs:alpha xpos:x ypos:y i:(BRIDGE_CAST GLUIImage*)peer w:width h:height];
    [f setRenderingHints:renderingHints];
    [CodenameOne_GLViewController upcoming:f];
#ifndef CN1_USE_ARC
    [f release];
#endif
    //CN1Log(@"Java_com_codename1_impl_ios_IOSImplementation_nativeDrawImageGlobalImpl finished");
}

void Java_com_codename1_impl_ios_IOSImplementation_nativeTileImageGlobalImpl
(void* peer, int alpha, int x, int y, int width, int height) {
    //CN1Log(@"Java_com_codename1_impl_ios_IOSImplementation_nativeTileImageGlobalImpl %i started at %i, %i", (int)peer, x, y);
    if(((BRIDGE_CAST void*)[CodenameOne_GLViewController instance].currentMutableImage) == peer) {
        Java_com_codename1_impl_ios_IOSImplementation_finishDrawingOnImageImpl();
    }
    TileImage* f = [[TileImage alloc] initWithArgs:alpha xpos:x ypos:y i:(BRIDGE_CAST GLUIImage*)peer w:width h:height];
#ifdef CN1_USE_METAL
    // Phase 3 v2: if a mutable target is currently active, tag the op
    // so drawFrame's drain routes it to the mutable's encoder. Java's
    // tileImage(graphics, ...) sets this up by calling ng.checkControl
    // before the JNI -- on the mutable branch, currentMutableImage =
    // panelImg; on the screen branch, the GlobalGraphics.checkControl
    // path cleared it via finishDrawingOnImage so it's nil here.
    GLUIImage *target = [CodenameOne_GLViewController instance].currentMutableImage;
    if (target != nil) {
        [f setTarget:target];
    }
#endif
    [CodenameOne_GLViewController upcoming:f];
#ifndef CN1_USE_ARC
    [f release];
#endif
    //CN1Log(@"Java_com_codename1_impl_ios_IOSImplementation_nativeTileImageGlobalImpl finished");
}

void Java_com_codename1_impl_ios_IOSImplementation_deleteNativePeerImpl(void* peer) {
    GLUIImage* original = (BRIDGE_CAST GLUIImage*)peer;
    //CN1Log(@"deleteNativePeerImpl retainCount: %i", [original retainCount]);
#ifndef CN1_USE_ARC
    [original release];
#endif
}

void Java_com_codename1_impl_ios_IOSImplementation_deleteNativeFontPeerImpl(void* peer) {
    CN1Font* original = (BRIDGE_CAST CN1Font*)peer;
    //CN1Log(@"deleteNativeFontPeerImpl retainCount: %i", [original retainCount]);
#ifndef CN1_USE_ARC
    [original release];
#endif
}

void loadResourceFile
(const char* name, int nameLen, const char* type, int typeLen, void* data) {
    //CN1Log(@"loadResourceFile started");
    NSString* path = [[NSBundle mainBundle] pathForResource:[NSString stringWithUTF8String:name] ofType:[NSString stringWithUTF8String:type]];
    // Parked for the read only: data is the caller's Java array, written after the resume.
    NSData* iData = nil;
    CN1_PARKED(iData = [NSData dataWithContentsOfFile:path]);
    [iData getBytes:data];
    //CN1Log(@"loadResourceFile finished");
}

int getResourceSize(const char* name, int nameLen, const char* type, int typeLen) {
    NSString* nameNS = [NSString stringWithUTF8String:name];
    NSString* typeNS = type == NULL ? nil : [NSString stringWithUTF8String:type];
    //CN1Log(@"getResourceSize %@ %@ started", nameNS, typeNS);
    NSString* path = [[NSBundle mainBundle] pathForResource:nameNS ofType:typeNS];
    if(path == nil) {
        return -1;
    }
    // The size from the file system, not by reading the file. This used to load
    // the whole resource into an NSData just to take its length, and it runs in
    // front of every getResourceAsStream -- so each bundled resource was read in
    // full twice, and the gallery's images, theme and fonts paid for it inside
    // the first frame of a launch.
    struct stat st;
    if (stat([path fileSystemRepresentation], &st) != 0) {
        return -1;
    }
    return st.st_size > INT_MAX ? INT_MAX : (int)st.st_size;
}


int isPainted() {
    if([[CodenameOne_GLViewController instance] isPaintFinished]) {
        return 1;
    }
    return 0;
}

#if !TARGET_OS_WATCH
// UIKit-only declaration: the type in its signature does not exist on macOS,
// so the whole declaration is dropped rather than just its body. Guarding
// only the body would leave a signature naming an unknown type.
#if !TARGET_OS_OSX
@interface CodenameOne_GLViewController ()
@property (nonatomic, assign) CADisplayLink *displayLink;
@end
#endif

// UIKit-only declaration: the type in its signature does not exist on macOS,
// so the whole declaration is dropped rather than just its body. Guarding
// only the body would leave a signature naming an unknown type.
#if !TARGET_OS_OSX
@implementation CodenameOne_GLViewController

#if !TARGET_OS_OSX && !TARGET_OS_WATCH
- (void)traitCollectionDidChange:(UITraitCollection*)previousTraitCollection {
    [super traitCollectionDidChange:previousTraitCollection];
    com_codename1_impl_ios_IOSImplementation_nativeThemeSettingsChanged__(CN1_THREAD_GET_STATE_PASS_SINGLE_ARG);
}
#endif


@synthesize displayLink, currentMutableImage, animating;
static CodenameOne_GLViewController *sharedSingleton;
+(BOOL)isDrawTextureSupported {
// UIKit-only helper. AppKit's equivalent is a different API rather than a
// renamed one, so this is inert on the native macOS port until it is ported.
#if TARGET_OS_OSX
    return NO;
#else
    return sharedSingleton->drawTextureSupported;
#endif
}

+(BOOL)isCurrentMutableTransformSet {
    return currentMutableTransformSet;
}

+(CGAffineTransform) currentMutableTransform {
    return currentMutableTransform;
}

#if !TARGET_OS_OSX && !TARGET_OS_WATCH
// Outside the size-publishing branches below: viewSafeAreaInsetsDidChange calls
// it on every UIKit slice, Catalyst and tvOS included, and those take the
// other branch.
// Reads the window's safe-area insets into the globals the Java side asks for.
// Answers whether any of them changed.
- (BOOL)cn1ReadSafeAreaInsets {
    UIEdgeInsets in = self.view.window.safeAreaInsets;
    JAVA_INT l = (JAVA_INT)in.left * scaleValue;
    JAVA_INT r = (JAVA_INT)in.right * scaleValue;
    JAVA_INT t = (JAVA_INT)in.top * scaleValue;
    JAVA_INT b = (JAVA_INT)in.bottom * scaleValue;
    if (l == safeLeft && r == safeRight && t == safeTop && b == safeBottom) {
        return NO;
    }
    safeLeft = l;
    safeRight = r;
    safeTop = t;
    safeBottom = b;
    return YES;
}
#endif

#if defined(CN1_USE_METAL) && (TARGET_OS_MACCATALYST || TARGET_OS_TV)
// On Mac Catalyst the iOS XIB never compiles (IBAgent-macOS-UIKit crashes
// on it under Xcode 26) and on tvOS the iOS XIBs are excluded from the bundle
// entirely (TvNativeBuilder), so both pass nil to initWithNibName: and the
// on it under Xcode 26), so CodenameOne_GLAppDelegate.m passes nil to
// initWithNibName: and the default loadView would hand us a plain
// CN1View. The rendering pipeline expects [renderingView] to find a METALView
// in self.view or its subviews; without one CN1MetalSetDeviceAndCommand-
// Queue never runs and CN1MetalGlyphAtlas+atlasForFont: returns nil for
// every font ("no atlas available" on every CN1MetalDrawString). Build
// the METALView programmatically and set it as the controller's view.
- (void)loadView {
    CGRect screen = [UIScreen mainScreen].bounds;
    if (CGRectIsEmpty(screen)) {
        screen = CGRectMake(0, 0, 1024, 684);
    }
    METALView *rv = [[METALView alloc] initWithFrame:screen];
    rv.autoresizingMask = UIViewAutoresizingFlexibleWidth | UIViewAutoresizingFlexibleHeight;
    self.view = rv;
#ifndef CN1_USE_ARC
    [rv release];
#endif
}

// Mac Catalyst routinely fires layoutSubviews several times per second
// while the window is being laid out (Catalyst's UINSView host bridge
// negotiates size with NSWindow on the AppKit side, then echoes that
// back into UIKit through repeated layoutIfNeeded passes). Re-emitting
// screenSizeChanged on every cycle reallocated CN1Metal mutable
// textures faster than the GC could reclaim them -- a CI run sat at
// 70+ GB resident memory after a minute. The guard here debounces:
// fire screenSizeChanged at most once per ~250 ms, and only when the
// observed size actually differs by more than one pixel from the
// previously reported size. The displayLink isn't running in this
// port (CADisplayLink is commented out -- see startAnimation), so we
// rely on this hook to keep the Metal layer in sync with the host
// window when the user resizes. Skipping it means form.show() after
// the first frame stops triggering a repaint of the GL view (every
// subsequent screenshot captures whatever the GL view was last asked
// to paint, which is usually the previous test's form).
- (void)viewDidLayoutSubviews {
    [super viewDidLayoutSubviews];
    if (self.view == nil) return;
    CGSize sz = self.view.bounds.size;
    int newW = (int)(sz.width * scaleValue);
    int newH = (int)(sz.height * scaleValue);
    if (newW <= 0 || newH <= 0) return;
    int dw = newW - displayWidth;
    int dh = newH - displayHeight;
    if (dw < 0) dw = -dw;
    if (dh < 0) dh = -dh;
    if (dw <= 1 && dh <= 1) {
        return;
    }
    static NSTimeInterval lastFire = 0;
    NSTimeInterval now = [NSDate timeIntervalSinceReferenceDate];
    if (lastFire != 0 && (now - lastFire) < 0.25) {
        return;
    }
    lastFire = now;
    displayWidth = newW;
    displayHeight = newH;
    screenSizeChanged(displayWidth, displayHeight);
}

#elif !TARGET_OS_OSX && !TARGET_OS_WATCH
#define CN1_PUBLISH_VIEW_SIZE_FROM_LAYOUT 1
// Defined further down, beside the drawing code that reads it.
extern bool lockDrawing;

// viewWillTransitionToSize: is how an iPhone learns about a rotation, and it
// is not delivered when the interface rotates while a full-screen modal that
// supports only portrait covers this view -- the camera of
// UIImagePickerController is one. The device is turned with the modal up, the
// interface stays portrait, and when the modal is dismissed the view comes back
// laid out landscape with no transition at all. Every form then drew at the
// portrait size stretched across the landscape view until the next rotation
// (issue #6080). Layout always runs with the real bounds, so any size the
// transition callbacks did not publish is published here.
//
// Nothing to debounce, unlike Catalyst above: an iPhone view changes size on a
// rotation or a split-screen resize, not continuously. In the usual case
// viewWillTransitionToSize: has already published the new size and this
// returns at the comparison. The keyboard moves this view's origin, never its
// size, so it does not reach this either.
- (void)viewDidLayoutSubviews {
    [super viewDidLayoutSubviews];
    [self cn1PublishViewSizeIfChanged];
}

// The other half of #6080. With the app in landscape, a stale size can be
// published around the portrait-only camera covering this view -- possibly a
// portrait viewWillTransitionToSize:, or updateCanvas: swapping the bounds to
// match a scene that still reports portrait; the device log did not say. The view itself
// never leaves landscape, so when the user stays in landscape its bounds never
// change and no layout pass runs to correct the published size. viewDidAppear
// and the transition's completion therefore re-read the real bounds as well.
- (void)cn1PublishViewSizeIfChanged {
    // The same reason viewWillTransitionToSize: gives: iOS lays the view out
    // at the opposite orientation for its background snapshot.
    if (isAppSuspended || self.view == nil) {
        return;
    }
    // The insets go stale the same way the size does. viewSafeAreaInsetsDidChange
    // is not sent to a view that a presented controller covers, so a rotation
    // under one -- an orientation-locked screen, a camera -- left the landscape
    // insets in place after the app was back in portrait, and every form with a
    // safe area was squeezed between the old notch margins.
    if (self.view.window != nil && [self cn1ReadSafeAreaInsets]) {
        [self cn1UpdateStatusBarTapProxyFrame];
        lockDrawing = NO;
        repaintUI();
    }
    CGSize sz = self.view.bounds.size;
    int newW = (int)(sz.width * scaleValue);
    int newH = (int)(sz.height * scaleValue);
    if (newW <= 0 || newH <= 0) {
        return;
    }
    int dw = newW - displayWidth;
    int dh = newH - displayHeight;
    if (dw < 0) dw = -dw;
    if (dh < 0) dh = -dh;
    if (dw <= 1 && dh <= 1) {
        return;
    }
    // Rare by construction (a rotation normally publishes first), so it is
    // worth a line: it names the stale size the next time #6080 recurs.
    CN1Log(@"CN1: view is %dx%d px but the published size was %dx%d; republishing",
          newW, newH, displayWidth, displayHeight);
    [[self renderingView] updateFrameBufferSize:newW h:newH];
    [[self renderingView] deleteFramebuffer];
    displayWidth = newW;
    displayHeight = newH;
    lockDrawing = NO;
    screenSizeChanged(displayWidth, displayHeight);
    repaintUI();
}

#endif

#ifdef INCLUDE_MOPUB
@synthesize adView;
- (void)viewDidLoad {
#ifndef CN1_USE_ARC
    if(isIPad()) {
        self.adView = [[[MPAdView alloc] initWithAdUnitId:MOPUB_TABLET_AD_UNIT
                                                     size:MOPUB_TABLET_AD_SIZE] autorelease];
    } else {
        self.adView = [[[MPAdView alloc] initWithAdUnitId:MOPUB_AD_UNIT
                                                     size:MOPUB_AD_SIZE] autorelease];
    }
#else
    if(isIPad()) {
        self.adView = [[MPAdView alloc] initWithAdUnitId:MOPUB_TABLET_AD_UNIT
                                                    size:MOPUB_TABLET_AD_SIZE];
    } else {
        self.adView = [[MPAdView alloc] initWithAdUnitId:MOPUB_AD_UNIT
                                                    size:MOPUB_AD_SIZE];
    }
#endif
    self.adView.delegate = self;
    CGRect frame = self.adView.frame;
    CGSize size = [self.adView adContentViewSize];
    frame.origin.y = [[UIScreen mainScreen] applicationFrame].size.height - size.height;
    self.adView.frame = frame;
    [self.view addSubview:self.adView];
    [self.adView loadAd];
    [super viewDidLoad];
    updateDisplayMetricsFromView(self.view);
    [self cn1InstallStatusBarTapProxy];
    [self cn1InstallHoverRecognizer];
    [self cn1InstallScrollRecognizer];
    [self cn1InstallPinchRecognizer];
    // Native drag and drop, both directions. Inert where the platform has no drag interaction.
    CN1InstallDragAndDrop(self.view);
    [self cn1InstallRotationRecognizer];
    //replaceViewDidLoad
    [self initGoogleConnect];
}

#pragma mark - <MPAdViewDelegate>
- (UIViewController *)viewControllerForPresentingModalView {
    return self;
}
#else
- (void)viewDidLoad {
// UIKit-only helper. AppKit's equivalent is a different API rather than a
// renamed one, so this is inert on the native macOS port until it is ported.
#if TARGET_OS_OSX
#else
    [super viewDidLoad];
    updateDisplayMetricsFromView(self.view);
    [self cn1InstallStatusBarTapProxy];
    [self cn1InstallHoverRecognizer];
    [self cn1InstallScrollRecognizer];
    [self cn1InstallPinchRecognizer];
    // Native drag and drop, both directions. Inert where the platform has no drag interaction.
    CN1InstallDragAndDrop(self.view);
    [self cn1InstallRotationRecognizer];
    //replaceViewDidLoad
    [self initGoogleConnect];
#endif
}
#endif

- (void)cn1InstallStatusBarTapProxy {
// UIKit-only helper. AppKit's equivalent is a different API rather than a
// renamed one, so this is inert on the native macOS port until it is ported.
#if TARGET_OS_OSX
#else
    // Install the proxy as a sibling of self.view at the UIWindow level (not
    // as a descendant of self.view). iOS still walks the entire window
    // hierarchy when routing UIStatusBarTapAction → scrollViewShouldScrollToTop:,
    // so the proxy is found, but cn1_captureView (which renders self.view's
    // subtree) doesn't include it, so screenshot tests are not affected.
    UIWindow *window = self.view.window;
    if (window == nil) {
        // Window isn't attached yet (viewDidLoad runs before the view is
        // installed in a window). viewDidAppear calls us again -- skip.
        return;
    }
    if (cn1StatusBarTapProxy != nil) {
        if (cn1StatusBarTapProxy.superview != window) {
            [cn1StatusBarTapProxy removeFromSuperview];
            [window addSubview:cn1StatusBarTapProxy];
        }
        // Update frame to just the status-bar strip whenever we re-attach;
        // safeAreaInsets.top is sometimes 0 at viewDidLoad and only correct
        // by viewDidAppear.
        [self cn1UpdateStatusBarTapProxyFrame];
        return;
    }
    cn1StatusBarTapProxy = [[CN1StatusBarTapProxyView alloc] initWithFrame:window.bounds];
    cn1StatusBarTapProxy.delegate = self;
    cn1StatusBarTapProxy.backgroundColor = [UIColor clearColor];
    #if !TARGET_OS_TV
    #if !TARGET_OS_TV
    cn1StatusBarTapProxy.scrollsToTop = YES;
    #endif
    #endif
    // userInteractionEnabled must remain YES; iOS skips the
    // scrollViewShouldScrollToTop: dispatch for views that have it disabled.
    // Touches in the rest of the screen pass through naturally because the
    // proxy frame is pinned to just the status-bar strip.
    cn1StatusBarTapProxy.userInteractionEnabled = YES;
    cn1StatusBarTapProxy.scrollEnabled = YES;
    cn1StatusBarTapProxy.showsVerticalScrollIndicator = NO;
    cn1StatusBarTapProxy.showsHorizontalScrollIndicator = NO;
    cn1StatusBarTapProxy.bounces = NO;
    // Don't autoresize height -- cn1UpdateStatusBarTapProxyFrame manually
    // pins the proxy to just the status-bar strip; FlexibleWidth +
    // FlexibleBottomMargin keep that strip stuck to the top on rotation.
    cn1StatusBarTapProxy.autoresizingMask = UIViewAutoresizingFlexibleWidth | UIViewAutoresizingFlexibleBottomMargin;
    cn1StatusBarTapProxy.alpha = 1.0f;
    cn1StatusBarTapProxy.hidden = NO;
    cn1StatusBarTapProxy.opaque = NO;
#if __IPHONE_OS_VERSION_MAX_ALLOWED >= 110000
    if (@available(iOS 11.0, *)) {
        cn1StatusBarTapProxy.contentInsetAdjustmentBehavior = UIScrollViewContentInsetAdjustmentNever;
    }
#endif
    cn1StatusBarTapProxy.contentSize = CGSizeMake(window.bounds.size.width, 100);
    cn1StatusBarTapProxy.contentOffset = CGPointMake(0, 1);
    [window addSubview:cn1StatusBarTapProxy];
    [self cn1UpdateStatusBarTapProxyFrame];
#endif
}

- (void)cn1UpdateStatusBarTapProxyFrame {
// UIKit-only helper. AppKit's equivalent is a different API rather than a
// renamed one, so this is inert on the native macOS port until it is ported.
#if TARGET_OS_OSX
#else
    if (cn1StatusBarTapProxy == nil) return;
    UIWindow *window = cn1StatusBarTapProxy.window;
    if (window == nil) window = self.view.window;
    CGFloat width = (window != nil) ? window.bounds.size.width : self.view.bounds.size.width;
    if (width < 1) width = 1;
    // Match the proxy frame to the real status-bar strip, which is also where
    // CN1's Toolbar StatusBar Container sits (it uses setSafeArea(true), so
    // its height tracks safeAreaInsets.top). Earlier revisions hard-coded a
    // 44pt minimum here, but on iPhones without a notch (status bar = 20pt)
    // that turned the proxy into a window-level touch sink that swallowed
    // taps in the 20-44pt strip -- right where toolbar content sits below
    // the StatusBar Container. See #4978.
    CGFloat statusBarHeight = 0.0;
    if (@available(iOS 11.0, *)) {
        statusBarHeight = self.view.safeAreaInsets.top;
    }
    if (statusBarHeight <= 0) {
        // Pre-iOS 11, or safe-area insets not yet populated, fall back to
        // the legacy status-bar frame.
        #if TARGET_OS_TV
        statusBarHeight = 0;
        #else
        statusBarHeight = [UIApplication sharedApplication].statusBarFrame.size.height;
        #endif
    }
    // Floor of 1pt keeps the proxy non-empty so iOS still routes
    // UIStatusBarTapAction to it when the status bar is hidden. Cap at 80pt
    // for unusual device modes (Dynamic Island is ~59pt today).
    if (statusBarHeight < 1) statusBarHeight = 1;
    if (statusBarHeight > 80) statusBarHeight = 80;
    cn1StatusBarTapProxy.frame = CGRectMake(0, 0, width, statusBarHeight);
    cn1StatusBarTapProxy.contentSize = CGSizeMake(width, statusBarHeight + 1);
    cn1StatusBarTapProxy.contentOffset = CGPointMake(0, 1);
#endif
}

// UIKit-only declaration: the type in its signature does not exist on macOS,
// so the whole declaration is dropped rather than just its body. Guarding
// only the body would leave a signature naming an unknown type.
#if !TARGET_OS_OSX
- (BOOL)scrollViewShouldScrollToTop:(UIScrollView *)scrollView {
// UIKit-only helper. AppKit's equivalent is a different API rather than a
// renamed one, so this is inert on the native macOS port until it is ported.
#if TARGET_OS_OSX
    return NO;
#else
    if (scrollView == cn1StatusBarTapProxy) {
        cn1FireStatusBarTap();
        return NO;
    }
    return YES;
#endif
}
#endif

- (void)initGoogleConnect {
#ifdef INCLUDE_GOOGLE_CONNECT
#ifndef GOOGLE_SIGNIN
  GPPSignIn *signIn = [GPPSignIn sharedInstance];
  signIn.shouldFetchGooglePlusUser = YES;

  //signIn.shouldFetchGoogleUserEmail = YES;  // Uncomment to get the user's email

  // You previously set kClientId in the "Initialize the Google+ client" step
  // signIn.clientID = googleClientId;

  // Uncomment one of these two statements for the scope you chose in the previous step
  signIn.scopes = @[ kGTLAuthScopePlusLogin ];  // "https://www.googleapis.com/auth/plus.login" scope
  //signIn.scopes = @[ @"profile" ];            // "profile" scope

  // Optional: declare signIn.actions, see "app activities"
  signIn.delegate = self;
#else
  // Nothing to prime for GoogleSignIn 7: none of the three properties this
  // used to set still exist. The client id and the scopes are arguments to the
  // sign-in call itself (see googleLogin in GoogleConnectImpl.m), which always
  // requests the basic profile scopes, and the delegate is now a completion
  // handler passed at the same call.
#endif
#endif

}

#ifdef INCLUDE_GOOGLE_CONNECT
#ifndef GOOGLE_SIGNIN
extern void com_codename1_impl_ios_GoogleConnectImpl_finishedWithAuth(GTMOAuth2Authentication *auth, NSError * error);

- (void)finishedWithAuth: (GTMOAuth2Authentication *)auth
                   error: (NSError *) error {
    com_codename1_impl_ios_GoogleConnectImpl_finishedWithAuth(auth, error);
}
#endif
// The GoogleSignIn path has no callbacks here any more: the two delegate
// methods this file used to implement went away with GIDSignInDelegate, and
// the result now arrives at the completion handler GoogleConnectImpl.m
// installs, which is also where the Java-side fields are written. Nothing
// forwards through the view controller.
#endif

bool lockDrawing;
- (void)viewDidAppear:(BOOL)animated {
// UIKit-only helper. AppKit's equivalent is a different API rather than a
// renamed one, so this is inert on the native macOS port until it is ported.
#if TARGET_OS_OSX
#else
    [super viewDidAppear:animated];
#if defined(CN1_USE_METAL) && TARGET_OS_MACCATALYST
    // Reapply displayWidth / displayHeight once the view is attached to
    // its window. The AppDelegate seeds them from [UIScreen mainScreen].bounds
    // which on Mac Catalyst is the full Mac display (e.g., 1470x956), not
    // the app window (1024x768 by default). Without this update the form
    // lays out for the full screen but renders into the window-sized
    // framebuffer. Doing this in viewDidLayoutSubviews instead caused a
    // runaway form-relayout loop (observed locally: 70+ GB resident memory
    // after a minute) -- layoutSubviews fires repeatedly during normal
    // Catalyst window updates and re-triggering screenSizeChanged on every
    // cycle re-allocated Metal mutable-image textures faster than the GC
    // could reclaim them.
    if (self.view != nil) {
        CGSize sz = self.view.bounds.size;
        int newW = (int)(sz.width * scaleValue);
        int newH = (int)(sz.height * scaleValue);
        if (newW > 0 && newH > 0 && (displayWidth != newW || displayHeight != newH)) {
            displayWidth = newW;
            displayHeight = newH;
            screenSizeChanged(displayWidth, displayHeight);
        }
    }
#endif
    [self becomeFirstResponder];
    [self updateCanvas:animated];
#ifdef CN1_PUBLISH_VIEW_SIZE_FROM_LAYOUT
    // After the portrait-only camera closes over a landscape app that stayed
    // landscape, the reported display was portrait while the view's bounds
    // were landscape (#6080 case 3), and since the bounds never change no
    // layout pass corrects it. Which publication went stale is not pinned
    // down: updateCanvas: itself sizes through cn1OrientationCorrectSize,
    // which swaps the bounds if the scene still reports portrait at this
    // moment. So the bounds are re-read once the dismissal has settled, after
    // updateCanvas:, and cn1PublishViewSizeIfChanged logs any correction.
    dispatch_async(dispatch_get_main_queue(), ^{
        [self cn1PublishViewSizeIfChanged];
    });
#endif
    // Re-install / bring the status-bar tap proxy to the front. Native peers
    // (browsers, video, etc.) added after viewDidLoad can obscure it or push
    // sibling scroll views into the hierarchy.
    [self cn1InstallStatusBarTapProxy];
    //replaceViewDidAppear
#endif
}

-(void)updateCanvas:(BOOL)animated {
    if(viewDidAppearRepaint) {
        if(animated) {
            // postpone this to the next edt cycle to prevent a black screen
            dispatch_async(dispatch_get_main_queue(), ^{
                repaintUI();
            });
        }
    }
    if(touchesArray != nil) {
        [touchesArray removeAllObjects];
    }
    CGSize size = cn1OrientationCorrectSize(self.view);
    //if(currentWidth != displayWidth) {
    // Note:  While it may be tempting to only update the frame buffer if the size has changed,
    // doing that causes a bug whereby the app may paint with the wrong dimensions
    // when opening from the background on iPad with multitasking enabled.
    // https://github.com/codenameone/CodenameOne/issues/2819
    // This may be caused by the fact the getDisplayWidthImpl() and getDisplayHeightImpl() update
    // the display width/height each time to match the view, without performing other resizing
    // details, so it is possible that the size change event still needs to be sent
    // even if the display width already matches the value we're given here.
    [[self renderingView] updateFrameBufferSize:(int)(size.width * scaleValue) h:(int)(size.height * scaleValue)];
    displayWidth = (int)size.width * scaleValue;
    displayHeight = (int)size.height * scaleValue;
    screenSizeChanged(displayWidth, displayHeight);
    //}

}

- (BOOL)canBecomeFirstResponder {
    return YES;
}

// UIKit-only declaration: the type in its signature does not exist on macOS,
// so the whole declaration is dropped rather than just its body. Guarding
// only the body would leave a signature naming an unknown type.
#if !TARGET_OS_OSX
- (void)remoteControlReceivedWithEvent:(UIEvent *)receivedEvent {
// UIKit-only helper. AppKit's equivalent is a different API rather than a
// renamed one, so this is inert on the native macOS port until it is ported.
#if TARGET_OS_OSX
#else
    if (receivedEvent.type == UIEventTypeRemoteControl) {
        JAVA_OBJECT o = com_codename1_ui_Display_getInstance__(CN1_THREAD_GET_STATE_PASS_SINGLE_ARG);
#ifndef NEW_CODENAME_ONE_VM
        o = com_codename1_ui_Display_getImplementation__(o);
#else
        o = com_codename1_ui_Display_getImplementation___R_com_codename1_impl_CodenameOneImplementation(CN1_THREAD_GET_STATE_PASS_ARG o);
#endif
        switch (receivedEvent.subtype) {
            case UIEventSubtypeRemoteControlPlay:
            case UIEventSubtypeRemoteControlPause:
            case UIEventSubtypeRemoteControlTogglePlayPause:
                CN1Log(@"Play or stop invoked");
                com_codename1_impl_CodenameOneImplementation_keyPressed___int(CN1_THREAD_GET_STATE_PASS_ARG o, -24);
                com_codename1_impl_CodenameOneImplementation_keyReleased___int(CN1_THREAD_GET_STATE_PASS_ARG o, -24);
                break;
                
            case UIEventSubtypeRemoteControlPreviousTrack:
                CN1Log(@"Previous invoked");
                com_codename1_impl_CodenameOneImplementation_keyPressed___int(CN1_THREAD_GET_STATE_PASS_ARG o, -21);
                com_codename1_impl_CodenameOneImplementation_keyReleased___int(CN1_THREAD_GET_STATE_PASS_ARG o, -21);
                break;
                
            case UIEventSubtypeRemoteControlNextTrack:
                CN1Log(@"Next invoked");
                com_codename1_impl_CodenameOneImplementation_keyPressed___int(CN1_THREAD_GET_STATE_PASS_ARG o, -20);
                com_codename1_impl_CodenameOneImplementation_keyReleased___int(CN1_THREAD_GET_STATE_PASS_ARG o, -20);
                break;
                
            default:
                break;

        }
    }
#endif
}
#endif

#if !TARGET_OS_OSX
// BrowserComponent's editor belongs to WebKit, so it never sets
// editingComponent. Find the focused native text input using public UIKit
// protocols, including inputs nested inside a peer's private view hierarchy.
// Scope the search to this window so a peer in another scene cannot steal keys.
BOOL cn1HasNativeTextInput(UIView *view) {
    if ([view isFirstResponder] && [view conformsToProtocol:@protocol(UIKeyInput)]) {
        return YES;
    }
    for (UIView *child in view.subviews) {
        if (cn1HasNativeTextInput(child)) {
            return YES;
        }
    }
    return NO;
}
#endif

// Key codes this controller handed to the framework from pressesBegan:. A press
// the framework owns has to be completed with the framework whatever the editor
// does in between -- Display.keyPressedImpl arms the key-repeat and long-press
// timers and only keyReleased cancels them, so a release diverted to UIKit
// instead would leave CN1 repeating a key the user has already let go of. The
// converse pairs up too: a press that went to UIKit while an editor was open
// has its release forwarded there even if the editor closed meanwhile.
//
// Keyed by cn1PressIdentity, the physical control rather than the CN1 code the
// framework was handed, so two keys that share a code cannot take each other's
// entry. The same physical key cannot be down twice, so the identity is
// unambiguous. Main thread only, like every other UIKit callback in this file,
// so it needs no synchronization.
//
// A press whose terminal phase never arrives (the app suspended mid-key) leaves
// its code behind. The cost is one later release of that same key routed to the
// framework instead of UIKit; the repeat-timer wedge this prevents is the
// larger failure, and before this the release was misrouted unconditionally.
#if !TARGET_OS_OSX
static NSMutableSet *cn1FrameworkOwnedPresses = nil;

static void cn1NoteFrameworkOwnsPress(long long identity) {
    if (cn1FrameworkOwnedPresses == nil) {
        cn1FrameworkOwnedPresses = [[NSMutableSet alloc] init];
    }
    [cn1FrameworkOwnedPresses addObject:[NSNumber numberWithLongLong:identity]];
}

/* YES exactly once per recorded press, so the release reaches the framework and
 * nothing is left armed for the next press of the same key. */
static BOOL cn1TakeFrameworkOwnedPress(long long identity) {
    NSNumber *boxed = [NSNumber numberWithLongLong:identity];
    if (![cn1FrameworkOwnedPresses containsObject:boxed]) {
        return NO;
    }
    [cn1FrameworkOwnedPresses removeObject:boxed];
    return YES;
}
#endif

// Hardware keyboard support (BT keyboard on iPad/iPhone, Magic Keyboard,
// Mac Catalyst host keyboard, hardware keyboard in the iOS simulator via
// Cmd-Shift-K). UIKey arrived in iOS 13.4 -- on older versions the
// responder chain falls back to the existing UITextField editing path.
//
// Whether a press belongs to the framework is decided ONCE, in pressesBegan:,
// and the end and cancellation follow that decision through
// cn1TakeFrameworkOwnedPress above rather than re-reading the editor's state.
//
// While a native text editor is up (editingComponent != nil) the press is
// forwarded untouched and never recorded. UIKit inserts typed text at the END
// of the responder chain, after every responder has declined the press, so
// consuming one here is what stops it reaching the focused CN1UITextField /
// CN1UITextView -- and cn1MapUIKeyToKeyCode maps a printable character to its
// unicode codepoint, which is never zero, so "handled" swallowed every key. A
// hardware keyboard then typed nothing at all while the on-screen keyboard,
// which raises no UIPress, kept working: issue #5709.
//
// Forwarding rather than returning early is deliberate. [super pressesBegan:]
// is exactly what an app that does not override this method does, and it is
// the only way the press reaches UIKit's text-input pipeline; returning here
// swallows it just as effectively as claiming it did.
//
// CN1 key listeners not firing during text editing is the intended outcome:
// arrow keys and backspace belong to the caret while a field is focused.
//
// The test is the port's existing "editing is live" sentinel, the same one
// CN1TapGestureRecognizer and the touch path below use. Narrowing it to
// [editingComponent isFirstResponder] would put the swallow back for the
// window between the editor being created and UIKit granting it focus,
// which is exactly when the first keystroke of a fast typist arrives.
// Also check the window's native first responder: HTML inputs inside a
// BrowserComponent do not use editingComponent (issue #5740).
// UIKit-only declaration: the type in its signature does not exist on macOS,
// so the whole declaration is dropped rather than just its body. Guarding
// only the body would leave a signature naming an unknown type.
#if !TARGET_OS_OSX
- (void)pressesBegan:(NSSet<UIPress *> *)presses withEvent:(UIPressesEvent *)event {
// UIKit-only helper. AppKit's equivalent is a different API rather than a
// renamed one, so this is inert on the native macOS port until it is ported.
#if TARGET_OS_OSX
#else
    if (editingComponent != nil || cn1HasNativeTextInput(self.view.window)) {
        [super pressesBegan:presses withEvent:event];
        return;
    }
    if (@available(iOS 13.4, *)) {
        BOOL handled = NO;
        NSMutableSet *passthrough = nil;
        for (UIPress *press in presses) {
            UIKey *key = press.key;
            int code = key != nil ? cn1MapUIKeyToKeyCode(key) : 0;
#if TARGET_OS_TV
            if (code == 0) {
                code = cn1MapUIPressTypeToKeyCode(press.type);
            }
#endif
            if (code == 0 && key == nil) {
                continue;
            }
            if (code != 0) {
                keyPressedNative(code);
                cn1NoteFrameworkOwnsPress(cn1PressIdentity(press, code));
                handled = YES;
            } else {
                if (passthrough == nil) {
                    passthrough = [NSMutableSet set];
                }
                [passthrough addObject:press];
            }
        }
        if (handled) {
            if (passthrough.count > 0) {
                [super pressesBegan:passthrough withEvent:event];
            }
            return;
        }
    }
    [super pressesBegan:presses withEvent:event];
#endif
}
#endif

// UIKit-only declaration: the type in its signature does not exist on macOS,
// so the whole declaration is dropped rather than just its body. Guarding
// only the body would leave a signature naming an unknown type.
#if !TARGET_OS_OSX
- (void)pressesEnded:(NSSet<UIPress *> *)presses withEvent:(UIPressesEvent *)event {
// UIKit-only helper. AppKit's equivalent is a different API rather than a
// renamed one, so this is inert on the native macOS port until it is ported.
#if TARGET_OS_OSX
#else
    if (@available(iOS 13.4, *)) {
        BOOL handled = NO;
        NSMutableSet *passthrough = nil;
        for (UIPress *press in presses) {
            UIKey *key = press.key;
            int code = key != nil ? cn1MapUIKeyToKeyCode(key) : 0;
#if TARGET_OS_TV
            if (code == 0) {
                code = cn1MapUIPressTypeToKeyCode(press.type);
            }
#endif
            if (code == 0 && key == nil) {
                continue;
            }
            if (code != 0 && cn1TakeFrameworkOwnedPress(cn1PressIdentity(press, code))) {
                keyReleasedNative(code);
                handled = YES;
            } else {
                if (passthrough == nil) {
                    passthrough = [NSMutableSet set];
                }
                [passthrough addObject:press];
            }
        }
        if (handled) {
            if (passthrough.count > 0) {
                [super pressesEnded:passthrough withEvent:event];
            }
            return;
        }
    }
    [super pressesEnded:presses withEvent:event];
#endif
}
#endif

// UIKit-only declaration: the type in its signature does not exist on macOS,
// so the whole declaration is dropped rather than just its body. Guarding
// only the body would leave a signature naming an unknown type.
#if !TARGET_OS_OSX
- (void)pressesCancelled:(NSSet<UIPress *> *)presses withEvent:(UIPressesEvent *)event {
// UIKit-only helper. AppKit's equivalent is a different API rather than a
// renamed one, so this is inert on the native macOS port until it is ported.
#if TARGET_OS_OSX
#else
    if (@available(iOS 13.4, *)) {
        for (UIPress *press in presses) {
            UIKey *key = press.key;
            int code = key != nil ? cn1MapUIKeyToKeyCode(key) : 0;
#if TARGET_OS_TV
            if (code == 0) {
                code = cn1MapUIPressTypeToKeyCode(press.type);
            }
#endif
            if (code == 0 && key == nil) {
                continue;
            }
            if (code != 0 && cn1TakeFrameworkOwnedPress(cn1PressIdentity(press, code))) {
                keyReleasedNative(code);
            }
        }
    }
    [super pressesCancelled:presses withEvent:event];
#endif
}
#endif

// Hover support for BT mouse / iPad trackpad / Apple Pencil hover. Wired up
// once viewDidLoad has run; only attaches on iOS 13.0+ where
// UIHoverGestureRecognizer exists.
- (void)cn1InstallHoverRecognizer {
// UIKit-only helper. AppKit's equivalent is a different API rather than a
// renamed one, so this is inert on the native macOS port until it is ported.
#if TARGET_OS_OSX
#else
#if !TARGET_OS_TV
    if (@available(iOS 13.0, *)) {
        UIHoverGestureRecognizer *hover = [[UIHoverGestureRecognizer alloc]
                                           initWithTarget:self
                                                   action:@selector(cn1HandleHover:)];
        // UIGestureRecognizer defaults cancelsTouchesInView to YES, which on
        // simulator builds where the host-mac mouse cursor is always hovering
        // over the window can cancel taps before they reach touchesBegan:.
        // Hover is independent of touch; don't let it preempt.
        hover.cancelsTouchesInView = NO;
        hover.delaysTouchesBegan = NO;
        hover.delaysTouchesEnded = NO;
        [self.view addGestureRecognizer:hover];
#ifndef CN1_USE_ARC
        [hover release];
#endif
    }
#endif
#endif
}

// UIKit-only declaration: the type in its signature does not exist on macOS,
// so the whole declaration is dropped rather than just its body. Guarding
// only the body would leave a signature naming an unknown type.
#if !TARGET_OS_OSX
- (void)cn1HandleHover:(UIGestureRecognizer *)recognizer API_AVAILABLE(ios(13.0)) {
// UIKit-only helper. AppKit's equivalent is a different API rather than a
// renamed one, so this is inert on the native macOS port until it is ported.
#if TARGET_OS_OSX
#else
    CGPoint p = [recognizer locationInView:self.view];
    int x = (int)(p.x * scaleValue);
    int y = (int)(p.y * scaleValue);
    switch (recognizer.state) {
        case UIGestureRecognizerStateBegan:
            pointerHoverPressedNative(x, y);
            break;
        case UIGestureRecognizerStateChanged:
            pointerHoverNative(x, y);
            break;
        case UIGestureRecognizerStateEnded:
        case UIGestureRecognizerStateCancelled:
        case UIGestureRecognizerStateFailed:
            pointerHoverReleasedNative(x, y);
            break;
        default:
            break;
    }
#endif
}
#endif

// Trackpad / Magic Mouse / mouse wheel scroll support. A pan recognizer with
// maximumNumberOfTouches == 0 only fires for indirect-pointer scrolling (no
// finger on the glass), so it never competes with the touch / tap recognizers.
// allowedScrollTypesMask == all picks up both discrete (wheel) and continuous
// (trackpad) scrolling. The scroll delta is routed through the same wheel
// pipeline as the desktop and Android ports so WheelEvent is one universal
// scroll-gesture API across every platform. Requires iOS 13.4+.
- (void)cn1InstallScrollRecognizer {
// UIKit-only helper. AppKit's equivalent is a different API rather than a
// renamed one, so this is inert on the native macOS port until it is ported.
#if TARGET_OS_OSX
#else
#if !TARGET_OS_TV
    if (@available(iOS 13.4, *)) {
        UIPanGestureRecognizer *scroll = [[UIPanGestureRecognizer alloc]
                                          initWithTarget:self
                                                  action:@selector(cn1HandleScroll:)];
        scroll.allowedScrollTypesMask = UIScrollTypeMaskAll;
        scroll.maximumNumberOfTouches = 0;
        scroll.cancelsTouchesInView = NO;
        scroll.delaysTouchesBegan = NO;
        scroll.delaysTouchesEnded = NO;
        [self.view addGestureRecognizer:scroll];
#ifndef CN1_USE_ARC
        [scroll release];
#endif
    }
#endif
#endif
}

// UIKit-only declaration: the type in its signature does not exist on macOS,
// so the whole declaration is dropped rather than just its body. Guarding
// only the body would leave a signature naming an unknown type.
#if !TARGET_OS_OSX
- (void)cn1HandleScroll:(UIPanGestureRecognizer *)recognizer API_AVAILABLE(ios(13.4)) {
// UIKit-only helper. AppKit's equivalent is a different API rather than a
// renamed one, so this is inert on the native macOS port until it is ported.
#if TARGET_OS_OSX
#else
    if (recognizer.state == UIGestureRecognizerStateBegan
            || recognizer.state == UIGestureRecognizerStateChanged) {
        CGPoint loc = [recognizer locationInView:self.view];
        CGPoint t = [recognizer translationInView:self.view];
        int dx = (int)(t.x * scaleValue);
        int dy = (int)(t.y * scaleValue);
        if (dx != 0 || dy != 0) {
            // A scroll pan is a drag-like gesture, so the translation maps
            // directly onto the wheel delta (positive dy reveals content above).
            // Precise: the deltas come off a pan recognizer over a touch or
            // trackpad surface, never a notched wheel. No modifiers: the
            // recognizer is not given a key mask, so claiming one would be
            // inventing it.
            pointerWheelMovedCallback((int)(loc.x * scaleValue), (int)(loc.y * scaleValue), dx, dy,
                                      1, 0);
            // Reset so each callback carries an incremental delta.
            [recognizer setTranslation:CGPointZero inView:self.view];
        }
    }
#endif
}
#endif

// Magnify (pinch) and rotation gesture recognizers for the Mac Catalyst trackpad. These are scoped
// to Mac Catalyst on purpose: on iOS a two finger pinch already drives the existing multi-touch
// Component pinch via pointerDragged, so installing a UIPinchGestureRecognizer there would double
// apply it. On the Mac the trackpad pinch/rotate are not delivered as multi-touch, so these
// recognizers give the "beyond the scroll wheel" trackpad gestures the desktop expects. Each maps
// to the cross-platform Component pinch / rotation callbacks and resets its scale/rotation after
// every callback so the delta is incremental.
- (void)cn1InstallPinchRecognizer {
#if TARGET_OS_MACCATALYST
    UIPinchGestureRecognizer *pinch = [[UIPinchGestureRecognizer alloc]
                                       initWithTarget:self
                                               action:@selector(cn1HandlePinch:)];
    pinch.cancelsTouchesInView = NO;
    pinch.delaysTouchesBegan = NO;
    pinch.delaysTouchesEnded = NO;
    [self.view addGestureRecognizer:pinch];
#ifndef CN1_USE_ARC
    [pinch release];
#endif
#endif
}

#if TARGET_OS_MACCATALYST
- (void)cn1HandlePinch:(UIPinchGestureRecognizer *)recognizer {
    if (recognizer.state == UIGestureRecognizerStateBegan) {
        // Reported so the framework keeps the whole gesture on one component,
        // and so a previous gesture whose end never arrived cannot strand this
        // one.
        CN1MacPinchBegin();
        return;
    }
    if (recognizer.state == UIGestureRecognizerStateChanged) {
        CGPoint loc = [recognizer locationInView:self.view];
        float scale = (float)recognizer.scale;
        if (scale > 0) {
            pinchMagnifyCallback(scale, (int)(loc.x * scaleValue), (int)(loc.y * scaleValue));
            // Reset so each callback carries an incremental scale relative to 1.0.
            recognizer.scale = 1.0;
        }
    } else if (recognizer.state == UIGestureRecognizerStateEnded
               || recognizer.state == UIGestureRecognizerStateCancelled) {
        // The end of the gesture, which this path never used to report. A
        // trackpad pinch produces no touch events, so nothing else tells the
        // framework the fingers left -- a component that zooms stayed in its
        // pinching state afterwards. It also matters now that Display keeps the
        // gesture on its first consumer: without a release the claim would never
        // be given up and every later pinch in the process would be delivered to
        // that same component.
        CGPoint loc = [recognizer locationInView:self.view];
        CN1MacPinchRelease((int)(loc.x * scaleValue), (int)(loc.y * scaleValue));
    }
}
#endif

- (void)cn1InstallRotationRecognizer {
#if TARGET_OS_MACCATALYST
    UIRotationGestureRecognizer *rotate = [[UIRotationGestureRecognizer alloc]
                                           initWithTarget:self
                                                   action:@selector(cn1HandleRotation:)];
    rotate.cancelsTouchesInView = NO;
    rotate.delaysTouchesBegan = NO;
    rotate.delaysTouchesEnded = NO;
    [self.view addGestureRecognizer:rotate];
#ifndef CN1_USE_ARC
    [rotate release];
#endif
#endif
}

#if TARGET_OS_MACCATALYST
- (void)cn1HandleRotation:(UIRotationGestureRecognizer *)recognizer {
    if (recognizer.state == UIGestureRecognizerStateChanged) {
        CGPoint loc = [recognizer locationInView:self.view];
        float radians = (float)recognizer.rotation;
        if (radians != 0) {
            rotationGestureCallback(radians, (int)(loc.x * scaleValue), (int)(loc.y * scaleValue));
            // Reset so each callback carries an incremental rotation.
            recognizer.rotation = 0;
        }
    }
}
#endif

extern CN1Matrix4 CN1transformMatrix;
extern int CN1transformMatrixVersion;
extern BOOL cn1CompareMatrices(CN1Matrix4 m1, CN1Matrix4 m2);

-(CN1Image*)createSplashImage {
// UIKit-only helper. AppKit's equivalent is a different API rather than a
// renamed one, so this is inert on the native macOS port until it is ported.
#if TARGET_OS_OSX
    return nil;
#else
#if !TARGET_OS_TV
    UIInterfaceOrientation orientation = [[UIApplication sharedApplication] statusBarOrientation];
    bool isPortrait = (orientation == UIInterfaceOrientationPortrait || orientation == UIInterfaceOrientationPortraitUpsideDown);
    
    CN1Image *img = nil;
    if(isIPad()) {
        if(scaleValue > 1) {
            if(!isPortrait) {
                img = [CN1Image imageNamed:@"Default-Landscape@2x.png"];
            } else {
                img = [CN1Image imageNamed:@"Default-Portrait@2x.png"];
            }
        } else {
            if(!isPortrait) {
                NSString* str = [[[NSBundle mainBundle] resourcePath] stringByAppendingPathComponent:@"Default-Landscape.png"];
                NSData* iData = [NSData dataWithContentsOfFile:str];
                img = [[CN1Image alloc] initWithData:iData];
            } else {
                NSString* str = [[[NSBundle mainBundle] resourcePath] stringByAppendingPathComponent:@"Default-Portrait.png"];
                NSData* iData = [NSData dataWithContentsOfFile:str];
                img = [[CN1Image alloc] initWithData:iData];
            }
        }
    } else {
        /*if([UIScreen mainScreen].scale > 1) {
         if(Java_com_codename1_impl_ios_IOSImplementation_getDisplayHeightImpl() > 960) {
         img = [CN1Image imageNamed:@"Default@2x.png"];
         } else {
         img = [CN1Image imageNamed:@"Default@2x.png"];
         }
         } else {
         img = [CN1Image imageNamed:@"Default.png"];
         }*/
        if(Java_com_codename1_impl_ios_IOSImplementation_getDisplayHeightImpl() > 960) {
            int largest = MAX(Java_com_codename1_impl_ios_IOSImplementation_getDisplayHeightImpl(), Java_com_codename1_impl_ios_IOSImplementation_getDisplayWidthImpl());
            
            // iphone 5x
            if(largest < 1200) {
                img = [CN1Image imageNamed:@"Default-568h@2x.png"];
            } else {
                // iphone 6
                if(largest < 1400) {
                    img = [CN1Image imageNamed:@"Default-667h@2x.png"];
                } else {
                    if (largest == 2436) {
                        // iPhone X
                        bool isPortrait = (orientation == UIInterfaceOrientationPortrait || orientation == UIInterfaceOrientationPortraitUpsideDown);
                        if(isPortrait) {
                            img = [CN1Image imageNamed:@"Default-iPhoneX@3.png"];
                        } else {
                            img = [CN1Image imageNamed:@"Default-iPhoneX-Landscape@3.png"];
                        }
                    } else {
                        bool isPortrait = (orientation == UIInterfaceOrientationPortrait || orientation == UIInterfaceOrientationPortraitUpsideDown);
                        // iphone 6+
                        if(isPortrait) {
                            img = [CN1Image imageNamed:@"Default-736h@3x.png"];
                        } else {
                            img = [CN1Image imageNamed:@"Default-736h-Landscape@3x.png"];
                        }
                    }
                }
            }
        } else {
            img = [CN1Image imageNamed:@"Default.png"];
        }
    }
    return img;
#else
    return nil;
#endif
#endif
}

METALView* lastFoundRenderingView;
/**
 * By default the view of the CodenameOne_GLViewController is a METALView object.  But
 * if there are peer components, and they are to be painted behind, then the view hierarchy
 * is re-rooted with a parent.  This method is a convenience method in cases where
 * we need to obtain the METALView.
 */
// UIKit-only declaration: the type in its signature does not exist on macOS,
// so the whole declaration is dropped rather than just its body. Guarding
// only the body would leave a signature naming an unknown type.
#if !TARGET_OS_OSX
-(METALView*) renderingView {
    Class renderingClass = [METALView class];
    if ([self.view class] == renderingClass) {
        lastFoundRenderingView = (METALView*)self.view;
        return lastFoundRenderingView;
    }
    for (CN1View* child in self.view.subviews) {

        if ([child class] == renderingClass) {
            lastFoundRenderingView = (METALView*)child;
            return lastFoundRenderingView;
        }
    }
    if (lastFoundRenderingView != nil && lastFoundRenderingView.peerComponentsLayer != nil) {
        // This is an edge case that occurs if we add a peer component for the first time while
        // the app is in transition.  In this case, the new root would be added
        // to the UITransitionView, and when the transition is complete, the 
        // AutoLayoutView has the original rendering view added to it, but our view controller
        // would lose the reference to it.
        // We need to re-do the re-rooting of the rendering view and peer components layer in this case.
        CN1View* parent = [lastFoundRenderingView superview];
        CN1View* newRoot = [lastFoundRenderingView.peerComponentsLayer superview];
        [lastFoundRenderingView removeFromSuperview];
        [newRoot addSubview:lastFoundRenderingView];
        [parent addSubview:newRoot];
        self.view = newRoot;
        return lastFoundRenderingView;
    }
    NSLog(@"METALView not found.  This is not good!!");
    return nil;
}
#endif

- (void)awakeFromNib
{
// UIKit-only helper. AppKit's equivalent is a different API rather than a
// renamed one, so this is inert on the native macOS port until it is ported.
#if TARGET_OS_OSX
#else
    retinaBug = isRetinaBug();
    if(retinaBug) {
        scaleValue = 1;
    } else {
        scaleValue = [UIScreen mainScreen].scale;
    }
    sharedSingleton = self;
    [self initVars];
    [[self renderingView] setFramebuffer];
    //self.view.autoresizingMask = UIViewAutoresizingFlexibleWidth | UIViewAutoresizingFlexibleHeight;
    //self.view.autoresizesSubviews = YES;

    animating = FALSE;
    animationFrameInterval = 1;
    self.displayLink = nil;
    
#ifdef CN1_USE_METAL
    // Metal builds don't query GL extensions; the OES_draw_texture fast
    // path is GL-only. Default to true so behaviour matches a typical
    // device GL response.
    drawTextureSupported = YES;
#endif
    //CN1Log(@"Draw texture extension %i", (int)drawTextureSupported);
    
#if !TARGET_OS_TV
#if !TARGET_OS_TV
    // register for keyboard notifications
    [[NSNotificationCenter defaultCenter] addObserver:self
                                             selector:@selector(keyboardWillShow:)
                                                 name:UIKeyboardWillShowNotification
                                               object:self.view.window];
    // register for keyboard notifications
    [[NSNotificationCenter defaultCenter] addObserver:self
                                             selector:@selector(keyboardWillHide:)
                                                 name:UIKeyboardWillHideNotification
                                               object:self.view.window];
#endif
    
    //detect orientation by statusBarOrientation
    UIInterfaceOrientation orientation = [[UIApplication sharedApplication] statusBarOrientation];
    bool isPortrait = (orientation == UIInterfaceOrientationPortrait || orientation == UIInterfaceOrientationPortraitUpsideDown);
#else
    bool isPortrait = NO;
#endif
#ifdef CN1_USE_SPLASH_SCREEN
    CN1Image *img = [self createSplashImage];
#else
    CN1Image* img = nil;
#endif
    
    #if !TARGET_OS_TV
    [self.view setMultipleTouchEnabled:YES];
    #endif
    if(img != nil) {
        float scale = scaleValue;
        DrawImage* dr;
        GLUIImage* gl;
        
        int wi = Java_com_codename1_impl_ios_IOSImplementation_getDisplayWidthImpl();
        int he = Java_com_codename1_impl_ios_IOSImplementation_getDisplayHeightImpl();
        
        //some hacking to scale launch image so that it will be drawn correctly
        float xScale = 1;
        int statusbarHeight = 20;
        if(isIOS7()) {
            statusbarHeight = 0;
        }
        if(isPortrait) {
            //add statusbar fix 20 pix only if not an iPad a iPad Launch images height is without statusbar
            CGImageRef imageRef = CGImageCreateWithImageInRect(CN1AppleCGImageOfCompat(img), CGRectMake(0, statusbarHeight * scale, wi, he));
            img = [CN1Image imageWithCGImage:imageRef];
            CGImageRelease(imageRef);
            
            gl = [[GLUIImage alloc] initWithImage:img];
            dr = [[DrawImage alloc] initWithArgs:255 xpos:0 ypos:0 i:gl w:img.size.width h:img.size.height];
            [[self renderingView] setFramebuffer];
        } else {
            //add statusbar fix 20 pix only if not an iPad a iPad Launch images height is without statusbar
            
            CGImageRef imageRef;
            if (isIOS8()){
                imageRef = CGImageCreateWithImageInRect(CN1AppleCGImageOfCompat(img), CGRectMake(0, statusbarHeight * scale, wi, he));
            } else {
                imageRef = CGImageCreateWithImageInRect([img CGImage], CGRectMake(0, statusbarHeight * scale, he, wi));

            }
            img = [CN1Image imageWithCGImage:imageRef];
            CGImageRelease(imageRef);
            
            gl = [[GLUIImage alloc] initWithImage:img];
            int imgHeight = img.size.height;
            int imgWidth = img.size.width;
            if (isIOS8()){
                dr = [[DrawImage alloc] initWithArgs:255 xpos:0 ypos:0 i:gl w:imgWidth h:imgHeight];
            } else {
                dr = [[DrawImage alloc] initWithArgs:255 xpos:0 ypos:0 i:gl w:imgHeight h:imgWidth];
            }
            
            CN1Log(@"Drew image on %i, %i for display %i, %i", imgHeight, imgWidth, wi, he);
            [[self renderingView] setFramebuffer];
        }

        


        [dr execute];
#ifndef CN1_USE_ARC
        [gl release];
        [dr release];
#endif


        [[self renderingView] presentFramebuffer];
    }
#ifdef CN1_USE_STOREKIT
    // StoreKit 2 when the OS has it, otherwise the StoreKit 1 queue (CN1StoreKit.m).
    CN1StoreKitInstallObserver();
#endif
#endif
}

CGFloat getOriginY() {
    int statusbarHeight = 20;
    if(isIOS7()) {
        statusbarHeight = 0;
    }
    if (isIOS8()) {
        return [CodenameOne_GLViewController instance].view.frame.origin.y;
    } else {
        if (displayHeight > displayWidth) {
            return [CodenameOne_GLViewController instance].view.frame.origin.y * upsideDownMultiplier - ((upsideDownMultiplier == -1) ? 0 : statusbarHeight);
        } else {
            return -[CodenameOne_GLViewController instance].view.frame.origin.x * upsideDownMultiplier - ((upsideDownMultiplier == 1) ? 0 : statusbarHeight);
        }
    }
}

CGRect setOriginY(CGFloat y, CGRect frame) {
    int statusbarHeight = 20;
    if(isIOS7()) {
        statusbarHeight = 0;
    }
    if (isIOS8()) {
        frame.origin.y = y;
    } else {
        if (displayHeight > displayWidth) {
            frame.origin.y = y * upsideDownMultiplier + ((upsideDownMultiplier == -1) ? 0 : statusbarHeight);
        } else {
            frame.origin.x = -y * upsideDownMultiplier + ((upsideDownMultiplier == 1) ? 0 : statusbarHeight);
        }
    }
    return frame;
}


BOOL patch = NO;
int keyboardSlideOffset;
int keyboardHeight;


- (void)keyboardWillHide:(NSNotification *)n
{
// UIKit-only helper. AppKit's equivalent is a different API rather than a
// renamed one, so this is inert on the native macOS port until it is ported.
#if TARGET_OS_OSX
#else
    @synchronized([CodenameOne_GLViewController instance]) { // cn1-blocking: GL controller monitor guards the paint op queues; holders move/swap ops, never wait
        [currentTarget removeAllObjects];
    }
    keyboardIsShown = NO;
    
    // vkbHeight and vkbWidth may be redundant with keyboardWidth value
    // These are exposed in Java by the getVKBWidth() and getVKBHeight()
    // native methods, and are used to calculate padding for bottom form padding keyboard.
    vkbHeight = 0;
    vkbWidth = 0;
    keyboardHeight = 0;
    //int statusbarHeight = 20;
    //if(isIOS7()) {
    //    statusbarHeight = 0;
    //}
    
    // Callback to java to handle case when keyboard is hidden -- for async editing
    // with bottom form padding currently so that the form can readjust its padding
    // to use the new space.
    com_codename1_impl_ios_IOSImplementation_keyboardWillBeHidden__(CN1_THREAD_GET_STATE_PASS_SINGLE_ARG);
    
    CGRect viewFrame = self.view.frame;
    
    if (!isVKBAlwaysOpen() && getOriginY() != 0) {
        viewFrame = setOriginY(0, viewFrame);
        // https://github.com/codenameone/CodenameOne/issues/1074
#ifdef __IPHONE_7_0
        if (isIOS7()) {
            prefersStatusBarHidden = NO;
            #if !TARGET_OS_TV
            [self setNeedsStatusBarAppearanceUpdate];
            #endif
        }
#endif
        [CN1View beginAnimations:nil context:NULL];
        [CN1View setAnimationBeginsFromCurrentState:YES];
        [CN1View setAnimationDuration:0.3];
        [self.view setFrame:viewFrame];
        [CN1View commitAnimations];
        
    }
    
#ifdef NEW_CODENAME_ONE_VM
    repaintUI();
#else
    com_codename1_impl_ios_IOSImplementation_paintNow__(CN1_THREAD_GET_STATE_PASS_SINGLE_ARG);
#endif
#endif
 }


BOOL prefersStatusBarHidden = NO;
// com.codename1.ui.SystemBars: the hidden flag the application asked for, kept
// apart from prefersStatusBarHidden, which the keyboard code resets, and the
// SystemBars.STYLE_* constant (0 default, 1 light content, 2 dark content).
BOOL cn1UserStatusBarHidden = NO;
int cn1StatusBarStyle = 0;

- (BOOL) prefersStatusBarHidden {
    return prefersStatusBarHidden || cn1UserStatusBarHidden;
}

#if !TARGET_OS_TV
- (UIStatusBarStyle) preferredStatusBarStyle {
    if (cn1StatusBarStyle == 1) {
        return UIStatusBarStyleLightContent;
    }
    if (cn1StatusBarStyle == 2) {
        if (@available(iOS 13, *)) {
            return UIStatusBarStyleDarkContent;
        }
    }
    return UIStatusBarStyleDefault;
}
#endif


- (void)keyboardWillShow:(NSNotification *)n
{
// UIKit-only helper. AppKit's equivalent is a different API rather than a
// renamed one, so this is inert on the native macOS port until it is ported.
#if TARGET_OS_OSX
#else
    // Hide the datepicker if it is currently showing.
    [self datePickerCancel];
    
    
    NSDictionary* userInfo = [n userInfo];
    
    // get the size of the keyboard
    CGRect keyboardEndFrame;
    #if !TARGET_OS_TV
    [[userInfo objectForKey:UIKeyboardFrameEndUserInfoKey] getValue:&keyboardEndFrame];
    #endif
    CGRect keyboardFrame = [self.view convertRect:keyboardEndFrame fromView:nil];
    
    keyboardHeight = keyboardFrame.size.height;
    vkbHeight = (JAVA_INT)keyboardHeight;
    vkbWidth = (JAVA_INT)keyboardFrame.size.width;
    //int statusbarHeight = 20;
    //if(isIOS7()) {
    //    statusbarHeight = 0;
    //}
    
    keyboardFrame.origin.y += getOriginY();// - statusbarHeight;
    
    // Callback to Java for async editing so that it can resize the form to account for the
    // keyboard taking up space.
    com_codename1_impl_ios_IOSImplementation_keyboardWillBeShown__(CN1_THREAD_GET_STATE_PASS_SINGLE_ARG);

    if (editingComponent != nil && !isVKBAlwaysOpen()) {
        // resize the noteView
        CGRect viewFrame = self.view.frame;
        
        if (keyboardFrame.origin.y > 0) {
            keyboardSlideOffset = keyboardFrame.origin.y - (editCompoentY + editCompoentH + 10);
        } else {
            keyboardSlideOffset = 0;
        }
        if(keyboardSlideOffset <  0) {
            keyboardSlideOffset = keyboardSlideOffset < -editCompoentY ? -editCompoentY : keyboardSlideOffset;
            if (keyboardHeight + editCompoentH > displayHeight / scaleValue) {
                // If the keyboard covers up part of the field, we'll update
                // the size of the native text component.
                com_codename1_impl_ios_IOSImplementation_resizeNativeTextComponentCallback__(CN1_THREAD_GET_STATE_PASS_SINGLE_ARG);
            }
            //https://github.com/codenameone/CodenameOne/issues/1074
#ifdef __IPHONE_7_0
            if (isIOS7()) {
                prefersStatusBarHidden = YES;
                #if !TARGET_OS_TV
                [self setNeedsStatusBarAppearanceUpdate];
                #endif
            }
#endif
            viewFrame = setOriginY(keyboardSlideOffset, viewFrame);
            [CN1View beginAnimations:nil context:NULL];
            [CN1View setAnimationBeginsFromCurrentState:YES];
            [CN1View setAnimationDuration:0.3];
            [self.view setFrame:viewFrame];
            [CN1View commitAnimations];  
        } else {
            keyboardSlideOffset = 0;
        }
    }
    keyboardIsShown = YES;
#endif
}

- (void)dealloc
{
// UIKit-only helper. AppKit's equivalent is a different API rather than a
// renamed one, so this is inert on the native macOS port until it is ported.
#if TARGET_OS_OSX
#else


#ifdef INCLUDE_MOPUB
    self.adView = nil;
#endif
    
#ifndef CN1_USE_ARC
    [cn1StatusBarTapProxy release];
#endif
    cn1StatusBarTapProxy = nil;
    
#ifndef CN1_USE_ARC
    [super dealloc];
#endif
#endif
}

- (void)didReceiveMemoryWarning
{
    // Releases the view if it doesn't have a superview.
    //[super didReceiveMemoryWarning];
    com_codename1_impl_ios_IOSImplementation_flushSoftRefMap__(CN1_THREAD_GET_STATE_PASS_SINGLE_ARG);
#ifndef NEW_CODENAME_ONE_VM
    GC_gcollect_and_unmap();
#else
    lowMemoryMode = 1;
    java_lang_System_gc__(CN1_THREAD_GET_STATE_PASS_SINGLE_ARG);
#endif
    
    // Release any cached data, images, etc. that aren't in use.
}

- (void)viewWillAppear:(BOOL)animated
{
// UIKit-only helper. AppKit's equivalent is a different API rather than a
// renamed one, so this is inert on the native macOS port until it is ported.
#if TARGET_OS_OSX
#else
    [self startAnimation];
    [super viewWillAppear:animated];
#endif
}

- (void)viewWillDisappear:(BOOL)animated
{
// UIKit-only helper. AppKit's equivalent is a different API rather than a
// renamed one, so this is inert on the native macOS port until it is ported.
#if TARGET_OS_OSX
#else
    [self stopAnimation];
    
    [super viewWillDisappear:animated];
#endif
}

- (void)viewDidUnload
{
// UIKit-only helper. AppKit's equivalent is a different API rather than a
// renamed one, so this is inert on the native macOS port until it is ported.
#if TARGET_OS_OSX
#else
	[super viewDidUnload];
#endif
}

- (NSInteger)animationFrameInterval
{
// UIKit-only helper. AppKit's equivalent is a different API rather than a
// renamed one, so this is inert on the native macOS port until it is ported.
#if TARGET_OS_OSX
    return 0;
#else
    return animationFrameInterval;
#endif
}

- (void)setAnimationFrameInterval:(NSInteger)frameInterval
{
// UIKit-only helper. AppKit's equivalent is a different API rather than a
// renamed one, so this is inert on the native macOS port until it is ported.
#if TARGET_OS_OSX
#else
    if (frameInterval >= 1) {
        animationFrameInterval = frameInterval;
        
        if (animating) {
            [self stopAnimation];
            [self startAnimation];
        }
    }
#endif
}

- (void)startAnimation
{
    /*if (!animating) {
     CADisplayLink *aDisplayLink = [[UIScreen mainScreen] displayLinkWithTarget:self selector:@selector(drawScreen)];
     [aDisplayLink setFrameInterval:animationFrameInterval];
     [aDisplayLink addToRunLoop:[NSRunLoop currentRunLoop] forMode:NSDefaultRunLoopMode];
     self.displayLink = aDisplayLink;
     
     animating = TRUE;
     }*/
}

- (void)stopAnimation
{
// UIKit-only helper. AppKit's equivalent is a different API rather than a
// renamed one, so this is inert on the native macOS port until it is ported.
#if TARGET_OS_OSX
#else
    if (animating) {
        [self.displayLink invalidate];
        self.displayLink = nil;
        animating = FALSE;
    }
#endif
}

- (void)drawScreen {
// UIKit-only helper. AppKit's equivalent is a different API rather than a
// renamed one, so this is inert on the native macOS port until it is ported.
#if TARGET_OS_OSX
#else
    [self drawFrame:[CodenameOne_GLViewController instance].view.bounds];
#endif
}

// NOTE:  This is deprecated.  It is no longer called at all in iOS 11.3 (at least!) and higher.
// You should handle device rotation in the viewWillTransitionToSize method.
// UIKit-only declaration: the type in its signature does not exist on macOS,
// so the whole declaration is dropped rather than just its body. Guarding
// only the body would leave a signature naming an unknown type.
#if !TARGET_OS_OSX
- (void)willRotateToInterfaceOrientation:(UIInterfaceOrientation)toInterfaceOrientation duration:(NSTimeInterval)duration {
// UIKit-only helper. AppKit's equivalent is a different API rather than a
// renamed one, so this is inert on the native macOS port until it is ported.
#if TARGET_OS_OSX
#else
    if(firstTime) {
        return;
    }
    //WILL_ROTATE_TO_INTERFACE_MARKER
    if(editingComponent != nil) {
        if([editingComponent isKindOfClass:[UITextView class]]) {
            UITextView* v = (UITextView*)editingComponent;
            stringEdit(YES, -1, v.text);
        } else {
            UITextField* v = (UITextField*)editingComponent;
            stringEdit(YES, -1, v.text);
        }
        [editingComponent resignFirstResponder];
        [editingComponent removeFromSuperview];
#ifndef CN1_USE_ARC
        [editingComponent release];
#endif
        editingComponent = nil;
#if !TARGET_OS_OSX && !TARGET_OS_WATCH
        cn1RemoveAutofillCompanion();
#endif
        displayWidth = (int)self.view.bounds.size.width * scaleValue;
        displayHeight = (int)self.view.bounds.size.height * scaleValue;
    }
    @synchronized([CodenameOne_GLViewController instance]) { // cn1-blocking: GL controller monitor guards the paint op queues; holders move/swap ops, never wait
        [currentTarget removeAllObjects];
        lockDrawing = YES;
    }
    com_codename1_impl_ios_IOSImplementation_paintNow__(CN1_THREAD_GET_STATE_PASS_SINGLE_ARG);
    @synchronized([CodenameOne_GLViewController instance]) { // cn1-blocking: GL controller monitor guards the paint op queues; holders move/swap ops, never wait
        [currentTarget addObjectsFromArray:upcomingTarget];
        [upcomingTarget removeAllObjects];
    }
    
    [self drawFrame:CGRectMake(0, 0, Java_com_codename1_impl_ios_IOSImplementation_getDisplayWidthImpl(), Java_com_codename1_impl_ios_IOSImplementation_getDisplayHeightImpl())];
#ifdef INCLUDE_MOPUB
    [self.adView rotateToOrientation:toInterfaceOrientation];
#endif
#endif
}
#endif


- (BOOL)shouldAutorotate {
// UIKit-only helper. AppKit's equivalent is a different API rather than a
// renamed one, so this is inert on the native macOS port until it is ported.
#if TARGET_OS_OSX
    return NO;
#else
    UIInterfaceOrientation interfaceOrientation = [[UIDevice currentDevice] orientation];
    upsideDownMultiplier = 1;
    
#ifdef NEW_CODENAME_ONE_VM
    if (interfaceOrientation==UIInterfaceOrientationUnknown) {
        return YES;
    }
#endif
    
    //CN1Log(@"%d %d x %d %d", interfaceOrientation, displayWidth, displayHeight, self.interfaceOrientation);
    if (!isIOS8()) {
        
        if (self.interfaceOrientation == UIInterfaceOrientationLandscapeLeft) {
            upsideDownMultiplier = -1;
        }
        //CN1Log(@"multiplier %d", upsideDownMultiplier);
        if (isIPad() && self.interfaceOrientation == UIInterfaceOrientationPortraitUpsideDown) {
            upsideDownMultiplier = -1;
        }
    }
    // We return YES here to allow the system to check supportedInterfaceOrientations.
    // If we return NO, the system will not attempt to rotate, even if the current orientation
    // is not supported by the mask (which effectively prevents programmatic rotation).
    // The supportedInterfaceOrientations method will ensure the app stays locked if needed.
    return YES;
#endif
}


// UIKit-only declaration: the type in its signature does not exist on macOS,
// so the whole declaration is dropped rather than just its body. Guarding
// only the body would leave a signature naming an unknown type.
#if !TARGET_OS_OSX
- (BOOL)shouldAutorotateToInterfaceOrientation:(UIInterfaceOrientation)interfaceOrientation
{
// UIKit-only helper. AppKit's equivalent is a different API rather than a
// renamed one, so this is inert on the native macOS port until it is ported.
#if TARGET_OS_OSX
    return NO;
#else
    upsideDownMultiplier = 1;
    switch (orientationLock) {
        case 0:
            if(interfaceOrientation == UIInterfaceOrientationLandscapeLeft || interfaceOrientation == UIInterfaceOrientationPortraitUpsideDown) {
                upsideDownMultiplier = -1;
            }
            return YES;
            
        case 1:
            if(interfaceOrientation == UIInterfaceOrientationPortrait) {
                if(interfaceOrientation == UIInterfaceOrientationLandscapeLeft || interfaceOrientation == UIInterfaceOrientationPortraitUpsideDown) {
                    upsideDownMultiplier = -1;
                }
                return YES;
            }
            return NO;
            
        default:
            if(interfaceOrientation == UIInterfaceOrientationLandscapeLeft || interfaceOrientation == UIInterfaceOrientationLandscapeRight || interfaceOrientation == UIInterfaceOrientationPortraitUpsideDown) {
                if(interfaceOrientation == UIInterfaceOrientationLandscapeLeft || interfaceOrientation == UIInterfaceOrientationPortraitUpsideDown) {
                    upsideDownMultiplier = -1;
                }
                return YES;
            }
    }
    return NO;
#endif
}
#endif

// UIKit-only declaration: the type in its signature does not exist on macOS,
// so the whole declaration is dropped rather than just its body. Guarding
// only the body would leave a signature naming an unknown type.
#if !TARGET_OS_OSX
- (UIInterfaceOrientationMask)supportedInterfaceOrientations {
// UIKit-only helper. AppKit's equivalent is a different API rather than a
// renamed one, so this is inert on the native macOS port until it is ported.
#if TARGET_OS_OSX
    return 0;
#else
    switch (orientationLock) {
        case 1:
            return UIInterfaceOrientationMaskPortrait | UIInterfaceOrientationMaskPortraitUpsideDown;
        case 2:
            return UIInterfaceOrientationMaskLandscape;
        default:
            return UIInterfaceOrientationMaskAll;
    }
#endif
}
#endif

-(void) viewWillTransitionToSize:(CGSize)size withTransitionCoordinator:(id)coordinator {
// UIKit-only helper. AppKit's equivalent is a different API rather than a
// renamed one, so this is inert on the native macOS port until it is ported.
#if TARGET_OS_OSX
#else
    // iOS fires this during its background snapshot pass on iPad with the
    // opposite-orientation size. Publishing that would deliver a swapped
    // screenSizeChanged to the EDT between stop and start.
    if (isAppSuspended) {
        return;
    }

    if(editingComponent != nil) {
        // Since willRotateToInterfaceOrientation is deprecated, newer versions (tested 11.3)
        // don't call it anymore on rotation.
        // So we duplicate this check for text editing here now.
        // Currently we just end text editing when the device is rotated.  A smoother UX would
        // result from a more nuanced approach (e.g. close it and reopen it when rotation is 
        // complete.  But we'll tackle that as required/requested.
        if([editingComponent isKindOfClass:[UITextView class]]) {
            UITextView* v = (UITextView*)editingComponent;
            stringEdit(YES, -1, v.text);
        } else {
            UITextField* v = (UITextField*)editingComponent;
            stringEdit(YES, -1, v.text);
        }
        [editingComponent resignFirstResponder];
        [editingComponent removeFromSuperview];
#ifndef CN1_USE_ARC
        [editingComponent release];
#endif
        editingComponent = nil;
#if !TARGET_OS_OSX && !TARGET_OS_WATCH
        cn1RemoveAutofillCompanion();
#endif
    }
    
    // simply create a property of 'BOOL' type
    // Pass physical pixels: viewWillTransitionToSize: fires before UIKit
    // updates the view's bounds, so a bounds read here would still return
    // the previous orientation. The METALView resize logic trusts these
    // parameters instead (#4954).
    [[self renderingView] updateFrameBufferSize:(int)(size.width * scaleValue) h:(int)(size.height * scaleValue)];
    [[self renderingView] deleteFramebuffer];

    // Scale before truncating, as cn1PublishViewSizeIfChanged does: a
    // fractional point width would otherwise disagree with it by more than
    // its tolerance and republish after every resize.
    displayWidth = (int)(size.width * scaleValue);
    displayHeight = (int)(size.height * scaleValue);
    
    lockDrawing = NO;
    
    screenSizeChanged(displayWidth, displayHeight);
    repaintUI();
#ifdef CN1_PUBLISH_VIEW_SIZE_FROM_LAYOUT
    // A size announced to a covered controller may never become its bounds
    // (#6080, see cn1PublishViewSizeIfChanged); settle on the real ones.
    if (coordinator != nil) {
        [coordinator animateAlongsideTransition:nil completion:^(id context) {
            // Still covered, the bounds are the stale ones; republishing them
            // would only churn the framebuffer. viewDidAppear settles it.
            if (self.presentedViewController == nil) {
                [self cn1PublishViewSizeIfChanged];
            }
        }];
    }
#endif
    
    if ( currentActionSheet != nil ){
        [CN1View beginAnimations:nil context:nil];
        [CN1View setAnimationDuration:0.5];
        [CN1View setAnimationCurve:UIViewAnimationCurveEaseOut];
        
        currentActionSheet.frame = CGRectMake(0, displayHeight/scaleValue-246, displayWidth/scaleValue, 246);
        [CN1View commitAnimations];
    }
#ifdef INCLUDE_MOPUB
    CGSize adsize = [self.adView adContentViewSize];
    CGFloat centeredX = (size.width - size.width) / 2;
    CGFloat bottomAlignedY =size.height - size.height;
    self.adView.frame = CGRectMake(centeredX, bottomAlignedY, adsize.width, adsize.height);
#endif
#endif
}

- (void)viewSafeAreaInsetsDidChange {
// UIKit-only helper. AppKit's equivalent is a different API rather than a
// renamed one, so this is inert on the native macOS port until it is ported.
#if TARGET_OS_OSX
#else
    [super viewSafeAreaInsetsDidChange];
    [self cn1ReadSafeAreaInsets];

    // Status-bar tap proxy height tracks safeAreaInsets.top, so refresh it
    // here so rotations and other safe-area changes keep the proxy aligned
    // with the real status-bar strip (and don't leak touch interception
    // into the rest of the toolbar).
    [self cn1UpdateStatusBarTapProxyFrame];

    lockDrawing = NO;
    repaintUI();
#endif
}

// UIKit-only declaration: the type in its signature does not exist on macOS,
// so the whole declaration is dropped rather than just its body. Guarding
// only the body would leave a signature naming an unknown type.
#if !TARGET_OS_OSX
-(void)didRotateFromInterfaceOrientation:(UIInterfaceOrientation)fromInterfaceOrientation {
// UIKit-only helper. AppKit's equivalent is a different API rather than a
// renamed one, so this is inert on the native macOS port until it is ported.
#if TARGET_OS_OSX
#else
    if (isAppSuspended) {
        return;
    }

    [[self renderingView] updateFrameBufferSize:(int)(self.view.bounds.size.width * scaleValue) h:(int)(self.view.bounds.size.height * scaleValue)];
    [[self renderingView] deleteFramebuffer];

    displayWidth = (int)self.view.bounds.size.width * scaleValue;
    displayHeight = (int)self.view.bounds.size.height * scaleValue;
    
    lockDrawing = NO;
    
    screenSizeChanged(displayWidth, displayHeight);
    repaintUI();
    
    if ( currentActionSheet != nil ){
        [CN1View beginAnimations:nil context:nil];
        [CN1View setAnimationDuration:0.5];
        [CN1View setAnimationCurve:UIViewAnimationCurveEaseOut];
        
        currentActionSheet.frame = CGRectMake(0, displayHeight/scaleValue-246, displayWidth/scaleValue, 246);
        [CN1View commitAnimations];
    }
#ifdef INCLUDE_MOPUB
    CGSize size = [self.adView adContentViewSize];
    CGFloat centeredX = (self.view.bounds.size.width - size.width) / 2;
    CGFloat bottomAlignedY = self.view.bounds.size.height - size.height;
    self.adView.frame = CGRectMake(centeredX, bottomAlignedY, size.width, size.height);
#endif
    
    //DID_ROTATE_FROM_INTERFACE_MARKER
#endif
}
#endif

//INJECT_METHODS_MARKER

//static CN1Image *img = nil;
//static GLUIImage* glut = nil;

- (void)drawFrame:(CGRect)rect
{
    [self drawFrame:rect allowInactive:NO];
}

- (void)drawFrame:(CGRect)rect allowInactive:(BOOL)allowInactive
{
// UIKit-only helper. AppKit's equivalent is a different API rather than a
// renamed one, so this is inert on the native macOS port until it is ported.
#if TARGET_OS_OSX
#else
#if TARGET_OS_MACCATALYST
    // A Mac app keeps rendering its window while it isn't the focused
    // application -- only a truly backgrounded/occluded app stops. iOS, by
    // contrast, must not touch the GPU outside the foreground-active state,
    // hence the strict gate below. On Mac Catalyst that strict gate is wrong:
    // during a long headless screenshot run the app routinely loses "active"
    // status, after which every drawFrame would no-op and the Metal
    // screenTexture (which Display.screenshot() reads back) would freeze on the
    // last-active frame for the rest of the suite. Allow rendering whenever the
    // app isn't backgrounded so the screen texture stays current.
    if(!allowInactive && [UIApplication sharedApplication].applicationState == UIApplicationStateBackground) {
        return;
    }
#else
    if(!allowInactive && [UIApplication sharedApplication].applicationState != UIApplicationStateActive) {
        return;
    }
#endif
    id renderingView = [self renderingView];
#ifdef CN1_USE_METAL
    BOOL hasScreenOps = NO;
    if (currentTarget != nil) {
        for (ExecutableOp *ex in currentTarget) {
            if ([ex target] == nil) {
                hasScreenOps = YES;
                break;
            }
        }
    }
    if (hasScreenOps && [renderingView respondsToSelector:@selector(prepareRetainedFramebufferForDrawRect:displayWidth:displayHeight:)]) {
        [renderingView prepareRetainedFramebufferForDrawRect:rect displayWidth:displayWidth displayHeight:displayHeight];
    }
#endif
    [renderingView setFramebuffer];
    BOOL drewContentOps = NO;
    if(currentTarget != nil) {
        if([currentTarget count] > 0) {
            [ClipRect setDrawRect:rect];
            //CN1Log(@"Clipping rect to: %i, %i, %i %i", (int)rect.origin.x, (int)rect.origin.y, (int)rect.size.width, (int)rect.size.height );
            
            //CN1Log(@"self.view.bounds.size.height %i displayHeight %i", (int)self.view.bounds.size.height, displayHeight);
            NSMutableArray* cp = nil;
            @synchronized([CodenameOne_GLViewController instance]) { // cn1-blocking: GL controller monitor guards the paint op queues; holders move/swap ops, never wait
                cp = [currentTarget copy];
                [currentTarget removeAllObjects];
            }
#ifdef CN1_USE_METAL
            // Phase 3 v2: walk the queue, switching encoders when target
            // changes. nil target = screen (already opened by setFramebuffer
            // at top of drawFrame). non-nil target = mutable GLUIImage --
            // open a fresh CB+encoder against its texture, drain its ops,
            // commit (no wait) at next switch or end. Readback paths call
            // CN1MetalFlushMutableImageSync to wait on the commit.
            GLUIImage *currentDrainTarget = nil;
            BOOL mutableEncoderOpen = NO;
            for (ExecutableOp *ex in cp) {
                GLUIImage *opTarget = [ex target];
                if (opTarget != currentDrainTarget) {
                    if (mutableEncoderOpen) {
                        CN1MetalEndMutableImageDraw(currentDrainTarget);
                        mutableEncoderOpen = NO;
                    }
                    currentDrainTarget = opTarget;
                    if (opTarget != nil) {
                        mutableEncoderOpen = CN1MetalBeginMutableImageDraw(opTarget);
                    }
                }
                // Skip mutable ops whose encoder failed to open. Screen
                // ops (target=nil) always execute against the screen
                // encoder set up by setFramebuffer.
                if (opTarget != nil && !mutableEncoderOpen) continue;
                [ex executeWithClipping];
                if (opTarget == nil) {
                    // Screen-targeted op: this present puts real content on
                    // the GL layer (a drain of only mutable-image ops doesn't).
                    drewContentOps = YES;
                }
            }
            if (mutableEncoderOpen) {
                CN1MetalEndMutableImageDraw(currentDrainTarget);
            }
#endif
            //CN1Log(@"Total memory is: %i", [ExecutableOp get_free_memory]);
#ifndef CN1_USE_ARC
            [cp release];
#endif

            [DrawGradientTextureCache flushDeleted];
            [DrawStringTextureCache flushDeleted];
            if(firstTime) {
#ifndef NEW_CODENAME_ONE_VM
                GC_enable();
#endif
                firstTime = NO;
            }
        }
        
        // update the position of the edit component during drag events, we have to do this here
        // since the animation might run for a while
        if(NO && isVKBAlwaysOpen() && editingComponent != nil && !editingComponent.hidden) {
#ifndef NEW_CODENAME_ONE_VM
            com_codename1_impl_ios_IOSImplementation* impl = (com_codename1_impl_ios_IOSImplementation*)com_codename1_impl_ios_IOSImplementation_GET_instance();
            com_codename1_ui_Component* comp = (com_codename1_ui_Component*)impl->fields.com_codename1_impl_ios_IOSImplementation.currentEditing_;
#else
            struct obj__com_codename1_impl_ios_IOSImplementation* impl = (struct obj__com_codename1_impl_ios_IOSImplementation*)get_static_com_codename1_impl_ios_IOSImplementation_instance(CN1_THREAD_GET_STATE_PASS_SINGLE_ARG);
            JAVA_OBJECT comp = impl->com_codename1_impl_ios_IOSImplementation_currentEditing;
#endif
            if(comp != NULL) {
                /* The same scale the editor was created with. Creation was corrected
                 * to use the owning window's, and leaving this on the main scene's
                 * meant the editor jumped back to the wrong offset the first time
                 * scrolling or layout moved the field. */
                float editScale = scaleValue;
#if TARGET_OS_MACCATALYST
                {
                    extern double CN1MacWindowEditingScale(void);
                    double windowScale = CN1MacWindowEditingScale();
                    if (windowScale > 0) {
                        editScale = (float) windowScale;
                    }
                }
#endif
#ifndef NEW_CODENAME_ONE_VM
                float newEditCompoentX = (com_codename1_ui_Component_getAbsoluteX__(comp) + com_codename1_ui_Component_getScrollX__(comp) + editComponentPadLeft) / editScale;
                float newEditCompoentY = (com_codename1_ui_Component_getAbsoluteY__(comp) + com_codename1_ui_Component_getScrollY__(comp) + editComponentPadTop) / editScale;
#else
                float newEditCompoentX = (com_codename1_ui_Component_getAbsoluteX___R_int(CN1_THREAD_GET_STATE_PASS_ARG (JAVA_OBJECT)comp) + com_codename1_ui_Component_getScrollX___R_int(CN1_THREAD_GET_STATE_PASS_ARG (JAVA_OBJECT)comp) + editComponentPadLeft) / editScale;
                float newEditCompoentY = (com_codename1_ui_Component_getAbsoluteY___R_int(CN1_THREAD_GET_STATE_PASS_ARG (JAVA_OBJECT)comp) + com_codename1_ui_Component_getScrollY___R_int(CN1_THREAD_GET_STATE_PASS_ARG (JAVA_OBJECT)comp) + editComponentPadTop) / editScale;
#endif
                if(newEditCompoentX != editCompoentX || newEditCompoentY != editCompoentY) {
                    for (UIWindow *window in [[UIApplication sharedApplication] windows])
                    {
                        NSString* windowDescription = [[window class] description];
                        if([windowDescription isEqualToString:@"UITextEffectsWindow"]) {
                            for(CN1View *v in window.subviews) {
                                if([[[v class] description] isEqualToString:@"UIAutocorrectInlinePrompt"]) {
                                    v.frame = CGRectMake(newEditCompoentX,
                                                         newEditCompoentY,
                                                         v.frame.size.width, v.frame.size.height);
                                    
                                    float vkbPos = displayHeight / scaleValue - keyboardHeight;
                                    if(newEditCompoentY  > vkbPos) {
                                        v.hidden = YES;
                                    } else {
                                        v.hidden = NO;
                                    }
                                    break;
                                }
                            }
                            break;
                        }
                    }
                    editCompoentX = newEditCompoentX;
                    editCompoentY = newEditCompoentY;
                    editingComponent.frame = CGRectMake(editCompoentX, editCompoentY, editCompoentW, editCompoentH);
                }
            }
        }
    }

    [renderingView presentFramebuffer];
    if (drewContentOps && !cn1LaunchPlaceholderDone) {
        // First frame with real content is on screen -- fade out the launch
        // placeholder installed by cn1InstallRootViewControllerIntoWindow.
        CN1DismissLaunchPlaceholder();
    }
#endif
}


-(void)searchHierarchy:(CN1View*)view {
    if(view.subviews != nil) {
        for(CN1View *v in view.subviews) {
            CN1Log(@"Found entry: %@", [[v class] description]);
            [self searchHierarchy:v];
        }
    }
}



-(BOOL)isPaintFinished {
    return painted;
}

-(void)flushBuffer:(CN1Image *)buff x:(int)x y:(int)y width:(int)width height:(int)height {
    /*if(editingComponent != nil) {
     return;
     }*/
    //currentBackBuffer = buff;
    if(lockDrawing) {
        return;
    }
    CGRect rect = CGRectMake(x, y, width, height);
    painted = NO;
	//[self performSelectorOnMainThread:@selector(setNeedsDisplay) withObject:0 waitUntilDone:NO];
    void (^flushBlock)(void) = ^{
        @synchronized([CodenameOne_GLViewController instance]) { // cn1-blocking: GL controller monitor guards the paint op queues; holders move/swap ops, never wait
            if([currentTarget count] > 0) {
                [currentTarget addObjectsFromArray:upcomingTarget];
                [upcomingTarget removeAllObjects];
            } else {
                NSMutableArray* tmp = currentTarget;
                currentTarget = upcomingTarget;
                upcomingTarget = tmp;
            }
            //[layerDelegate updateArray:currentTarget];
        }
        //[self setNeedsDisplayInRect:rect];
        [self drawFrame:rect];
    };
    cn1RunSyncOnMainQueue(flushBlock);
    /*int timeout = 5;
     while (!painted && timeout > 0) {
     sleep(5);
     timeout--;
     }*/
}

// Readback callers need a completed renderer state before they touch pixels.
// The normal flush path may leave work queued for the next frame; this helper
// drains the queue on the main thread and allows the draw even when invoked from
// a test readback path that is not tied to the app-active display loop.
-(void)flushBufferForReadback:(int)x y:(int)y width:(int)width height:(int)height {
    CGRect rect = CGRectMake(x, y, width, height);
    painted = NO;
    void (^flushBlock)(void) = ^{
        @synchronized([CodenameOne_GLViewController instance]) { // cn1-blocking: GL controller monitor guards the paint op queues; holders move/swap ops, never wait
            if([currentTarget count] > 0) {
                [currentTarget addObjectsFromArray:upcomingTarget];
                [upcomingTarget removeAllObjects];
            } else {
                NSMutableArray* tmp = currentTarget;
                currentTarget = upcomingTarget;
                upcomingTarget = tmp;
            }
        }
        [self drawFrame:rect allowInactive:YES];
    };
    cn1RunSyncOnMainQueue(flushBlock);
}

-(void)drawString:(int)color alpha:(int)alpha font:(CN1Font*)font str:(NSString*)str x:(int)x y:(int)y {
// UIKit-only helper. AppKit's equivalent is a different API rather than a
// renamed one, so this is inert on the native macOS port until it is ported.
#if TARGET_OS_OSX
#else
	POOL_BEGIN();
    UIColor* col = UIColorFromRGB(color,alpha);
    [col set];
    CGContextRef context = UIGraphicsGetCurrentContext();
    if (currentMutableTransformSet) {
        CGContextSaveGState(context);
        CGContextConcatCTM(context, currentMutableTransform);
    }
#if TARGET_OS_TV
	[str drawAtPoint:CGPointMake(x, y) withAttributes:@{NSFontAttributeName: font}];
#else
	[str drawAtPoint:CGPointMake(x, y) withFont:font];
#endif
    if (currentMutableTransformSet) {
        CGContextRestoreGState(context);
    }
    //CN1Log(@"Drawing the string %@ at %i, %i", str, x, y);
	POOL_END();
#endif
}


+ (void)initialize
{
    static BOOL initialized = NO;
    if(!initialized)
    {
        initialized = YES;
        //sharedSingleton = [[CodenameOne_GLViewController alloc] init];
        //[sharedSingleton initVars];
    }
}

-(void)initVars {
    currentTarget = [[NSMutableArray alloc] init];
    upcomingTarget = [[NSMutableArray alloc] init];
}

+(CodenameOne_GLViewController*)instance {
	return sharedSingleton;
}

+(void)upcoming:(ExecutableOp*)op {
    [sharedSingleton upcomingAdd:op];
}

-(void)upcomingAdd:(ExecutableOp*)op {
    @synchronized([CodenameOne_GLViewController instance]) { // cn1-blocking: GL controller monitor guards the paint op queues; holders move/swap ops, never wait
        [upcomingTarget addObject:op];
    }
}

-(void)upcomingAddClip:(ExecutableOp*)op {
// UIKit-only helper. AppKit's equivalent is a different API rather than a
// renamed one, so this is inert on the native macOS port until it is ported.
#if TARGET_OS_OSX
#else
    @synchronized([CodenameOne_GLViewController instance]) { // cn1-blocking: GL controller monitor guards the paint op queues; holders move/swap ops, never wait
        int count = upcomingTarget.count;
        if(count > 0 && [[upcomingTarget lastObject] isKindOfClass:[ClipRect class]]) {
            [upcomingTarget replaceObjectAtIndex:count-1 withObject:op];
        } else {
            [upcomingTarget addObject:op];
        }
    }
#endif
}



// UIKit-only declaration: the type in its signature does not exist on macOS,
// so the whole declaration is dropped rather than just its body. Guarding
// only the body would leave a signature naming an unknown type.
#if !TARGET_OS_OSX
-(void)touchesBegan:(NSSet *)touches withEvent:(UIEvent *)event {
// UIKit-only helper. AppKit's equivalent is a different API rather than a
// renamed one, so this is inert on the native macOS port until it is ported.
#if TARGET_OS_OSX
#else
    if (CN1useTapGestureRecognizer) {
        // We moved to using a CN1TapGestureRecognizer to handle pointer
        // events rather than the view controller because it is able to 
        // catch all events, even ones that land on a native peer.
        return;
    }
	POOL_BEGIN();
    if(touchesArray == nil) {
        touchesArray = [[NSMutableArray alloc] init];
    }
    UITouch* touch = [touches anyObject];
    NSArray *ts = [touches allObjects];
    [touchesArray addObjectsFromArray:ts];
    int xArray[[touches count]];
    int yArray[[touches count]];
    CGPoint point = [touch locationInView:self.view];
    if([touches count] > 1) {
        for(int iter = 0 ; iter < [ts count] ; iter++) {
            UITouch* currentTouch = [ts objectAtIndex:iter];
            CGPoint currentPoint = [currentTouch locationInView:self.view];
            xArray[iter] = (int)currentPoint.x * scaleValue;
            yArray[iter] = (int)currentPoint.y * scaleValue;
            CN1lastTouchX = (int)currentPoint.x;
            CN1lastTouchY = (int)currentPoint.y;
        }
    } else {
        xArray[0] = (int)point.x * scaleValue;
        yArray[0] = (int)point.y * scaleValue;
        CN1lastTouchX = (int)point.x;
        CN1lastTouchY = (int)point.y;
    }
    cn1CapturePointerMetadata(touch);
    pointerPressedC(xArray, yArray, [touches count]);
    POOL_END();
#endif
}
#endif

-(void)foldKeyboard:(CGPoint) point {
// UIKit-only helper. AppKit's equivalent is a different API rather than a
// renamed one, so this is inert on the native macOS port until it is ported.
#if TARGET_OS_OSX
#else
    POOL_BEGIN();
    if(editingComponent != nil) {
        if(!(editCompoentX <= point.x && editCompoentY <= point.y && editCompoentW + editCompoentX >= point.x &&
             editCompoentY + editCompoentH >= point.y)) {
            if([editingComponent isKindOfClass:[UITextView class]]) {
                UITextView* v = (UITextView*)editingComponent;
                stringEdit(YES, -1, v.text);
            } else {
                UITextField* v = (UITextField*)editingComponent;
                stringEdit(YES, -1, v.text);
            }
            [editingComponent resignFirstResponder];
            [editingComponent removeFromSuperview];
#ifndef CN1_USE_ARC
            [editingComponent release];
#endif
            editingComponent = nil;
#if !TARGET_OS_OSX && !TARGET_OS_WATCH
            cn1RemoveAutofillCompanion();
#endif
            displayWidth = (int)self.view.bounds.size.width * scaleValue;
            displayHeight = (int)self.view.bounds.size.height * scaleValue;
            //screenSizeChanged(displayWidth, displayHeight);
            repaintUI();
            
            //skipNextTouch = YES;
            //return;
        }
    }
    POOL_END();
#endif
}

// UIKit-only declaration: the type in its signature does not exist on macOS,
// so the whole declaration is dropped rather than just its body. Guarding
// only the body would leave a signature naming an unknown type.
#if !TARGET_OS_OSX
-(void)touchesCancelled:(NSSet *)touches withEvent:(UIEvent *)event {
// UIKit-only helper. AppKit's equivalent is a different API rather than a
// renamed one, so this is inert on the native macOS port until it is ported.
#if TARGET_OS_OSX
#else
    if (CN1useTapGestureRecognizer) {
        // We moved to using a CN1TapGestureRecognizer to handle pointer
        // events rather than the view controller because it is able to 
        // catch all events, even ones that land on a native peer.
        return;
    }
    if(skipNextTouch) {
        skipNextTouch = NO;
        return;
    }
	POOL_BEGIN();
    NSArray *ts = [touches allObjects];
    [touchesArray removeObjectsInArray:ts];
    UITouch* touch = [touches anyObject];
    int xArray[[touches count]];
    int yArray[[touches count]];
    CGPoint point = [touch locationInView:self.view];
    if([touches count] > 1) {
        for(int iter = 0 ; iter < [ts count] ; iter++) {
            UITouch* currentTouch = [ts objectAtIndex:iter];
            CGPoint currentPoint = [currentTouch locationInView:self.view];
            xArray[iter] = (int)currentPoint.x * scaleValue;
            yArray[iter] = (int)currentPoint.y * scaleValue;
        }
    } else {
        xArray[0] = (int)point.x * scaleValue;
        yArray[0] = (int)point.y * scaleValue;
    }
    if(!isVKBAlwaysOpen()) {
        [self foldKeyboard:point];
    }
    cn1CapturePointerMetadata(touch);
    pointerReleasedC(xArray, yArray, [touches count]);
    POOL_END();
#endif
}
#endif

// UIKit-only declaration: the type in its signature does not exist on macOS,
// so the whole declaration is dropped rather than just its body. Guarding
// only the body would leave a signature naming an unknown type.
#if !TARGET_OS_OSX
-(void)touchesEnded:(NSSet *)touches withEvent:(UIEvent *)event {
// UIKit-only helper. AppKit's equivalent is a different API rather than a
// renamed one, so this is inert on the native macOS port until it is ported.
#if TARGET_OS_OSX
#else
    if (CN1useTapGestureRecognizer) {
        // We moved to using a CN1TapGestureRecognizer to handle pointer
        // events rather than the view controller because it is able to 
        // catch all events, even ones that land on a native peer.
        return;
    }
    if(skipNextTouch) {
        skipNextTouch = NO;
        return;
    }
	POOL_BEGIN();
    NSArray *ts = [touches allObjects];
    [touchesArray removeObjectsInArray:ts];
    if([touchesArray count] > 0) {
        POOL_END();
        return;
    }
    UITouch* touch = [touches anyObject];
    int xArray[[touches count]];
    int yArray[[touches count]];
    CGPoint point = [touch locationInView:self.view];
    //CN1Log(@"Released %i fingers", [touches count]);
    if([touches count] > 1) {
        for(int iter = 0 ; iter < [ts count] ; iter++) {
            UITouch* currentTouch = [ts objectAtIndex:iter];
            CGPoint currentPoint = [currentTouch locationInView:self.view];
            xArray[iter] = (int)currentPoint.x * scaleValue;
            yArray[iter] = (int)currentPoint.y * scaleValue;
        }
    } else {
        xArray[0] = (int)point.x * scaleValue;
        yArray[0] = (int)point.y * scaleValue;
    }
    if(!isVKBAlwaysOpen()) {
        //CGPoint scaledPoint = CGPointMake(point.x * scaleValue, point.y * scaleValue);
        [self foldKeyboard:point];
    }
    cn1CapturePointerMetadata(touch);
    pointerReleasedC(xArray, yArray, [touches count]);
    POOL_END();
#endif
}
#endif

// UIKit-only declaration: the type in its signature does not exist on macOS,
// so the whole declaration is dropped rather than just its body. Guarding
// only the body would leave a signature naming an unknown type.
#if !TARGET_OS_OSX
-(void)touchesMoved:(NSSet *)touches withEvent:(UIEvent *)event {
// UIKit-only helper. AppKit's equivalent is a different API rather than a
// renamed one, so this is inert on the native macOS port until it is ported.
#if TARGET_OS_OSX
#else
    if (CN1useTapGestureRecognizer) {
        // We moved to using a CN1TapGestureRecognizer to handle pointer
        // events rather than the view controller because it is able to 
        // catch all events, even ones that land on a native peer.
        return;
    }
    if(skipNextTouch || (editingComponent != nil && !isVKBAlwaysOpen())) {
        return;
    }
	POOL_BEGIN();
    UITouch* touch = [touches anyObject];
    int xArray[[touchesArray count]];
    int yArray[[touchesArray count]];
    CGPoint point = [touch locationInView:self.view];
    cn1CapturePointerMetadata(touch);
    if([touchesArray count] > 1) {
        for(int iter = 0 ; iter < [touchesArray count] ; iter++) {
            UITouch* currentTouch = [touchesArray objectAtIndex:iter];
            CGPoint currentPoint = [currentTouch locationInView:self.view];
            xArray[iter] = (int)currentPoint.x * scaleValue;
            yArray[iter] = (int)currentPoint.y * scaleValue;
            //CN1Log(@"Dragging x: %i y: %i id: %i", xArray[iter], yArray[iter], currentTouch);
        }
        pointerDraggedC(xArray, yArray, [touchesArray count]);
    } else {
        xArray[0] = (int)point.x * scaleValue;
        yArray[0] = (int)point.y * scaleValue;
        pointerDraggedC(xArray, yArray, [touches count]);
    }
    POOL_END();
#endif
}
#endif

- (void) locationManager:(CLLocationManager *)manager
     didUpdateToLocation:(CLLocation *)newLocation
            fromLocation:(CLLocation *)oldLocation{
    com_codename1_impl_ios_IOSImplementation_locationUpdate__(CN1_THREAD_GET_STATE_PASS_SINGLE_ARG);
}

- (void)locationManager:(CLLocationManager *)manager didEnterRegion:(CLRegion *)region {
    com_codename1_impl_ios_IOSImplementation_onGeofenceEnter___java_lang_String(CN1_THREAD_GET_STATE_PASS_ARG fromNSString(CN1_THREAD_GET_STATE_PASS_ARG [region identifier]));
}
 
- (void)locationManager:(CLLocationManager *)manager didExitRegion:(CLRegion *)region {
    com_codename1_impl_ios_IOSImplementation_onGeofenceExit___java_lang_String(CN1_THREAD_GET_STATE_PASS_ARG fromNSString(CN1_THREAD_GET_STATE_PASS_ARG [region identifier]));
}

#if TARGET_OS_TV
extern id popoverController;
#else
// UIKit-only declaration: the type in its signature does not exist on macOS,
// so the whole declaration is dropped rather than just its body. Guarding
// only the body would leave a signature naming an unknown type.
#if !TARGET_OS_OSX
extern UIPopoverController* popoverController;
#endif
#endif
extern int popoverSupported();

#ifdef INCLUDE_PHOTOLIBRARY_USAGE
#ifdef ENABLE_GALLERY_MULTISELECT
int cn1_waitingForImagesCount=0;
NSMutableString *cn1_waitingForImages=NULL;
void cn1_addSelectedImagePath(NSString* path) {
    if (cn1_waitingForImages.length != 0) {
        [cn1_waitingForImages appendString:@"\n"];
    }
    [cn1_waitingForImages appendString:path];
    cn1_waitingForImagesCount--;
    if (cn1_waitingForImagesCount <= 0) {
        com_codename1_impl_ios_IOSImplementation_capturePictureResult___java_lang_String(CN1_THREAD_GET_STATE_PASS_ARG fromNSString(CN1_THREAD_GET_STATE_PASS_ARG [NSString stringWithString:cn1_waitingForImages]));
    }
}

- (void)qb_imagePickerController:(QBImagePickerController *)picker didFinishPickingAssets:(NSArray *)assets {
    if (cn1_waitingForImages == NULL) {
        cn1_waitingForImages = [[NSMutableString alloc] init];
    } else {
        [cn1_waitingForImages setString:@""];
    }
    cn1_waitingForImagesCount = [assets count];
    __block int idx=0;
    PHImageRequestOptions *options = [PHImageRequestOptions new];
    options.synchronous = YES;
    options.networkAccessAllowed = YES;
    for (PHAsset *asset in assets) {
        @autoreleasepool {
            if (asset.mediaType == PHAssetMediaTypeImage) {
                [[PHImageManager defaultManager] requestImageForAsset:asset 
                                  targetSize:CGSizeMake(asset.pixelWidth, asset.pixelHeight)
                                 contentMode:PHImageContentModeDefault
                                     options:options
                               resultHandler:^(CN1Image *originalImage, NSDictionary *info) {
                    CN1Image* image = originalImage;
                    if (([(NSNumber*)[info valueForKey:PHImageResultIsDegradedKey] boolValue] == YES)) {
                        return;
                    }

//$$ DISABLE_IMAGE_ROTATION_FIX_START
#ifndef LOW_MEM_CAMERA
                    if (image.imageOrientation != UIImageOrientationUp) {
                        UIGraphicsBeginImageContextWithOptions(image.size, NO, image.scale);
                        [image drawInRect:(CGRect){0, 0, image.size}];
                        image = UIGraphicsGetImageFromCurrentImageContext();
                        UIGraphicsEndImageContext();
                    }
#endif
//$$ DISABLE_IMAGE_ROTATION_FIX_END

                    NSData* data = UIImageJPEGRepresentation(image, 90 / 100.0f);

                    NSArray *paths = NSSearchPathForDirectoriesInDomains(NSDocumentDirectory, NSUserDomainMask, YES);
                    NSString *documentsDirectory = [paths objectAtIndex:0];
                    NSString *path = [documentsDirectory stringByAppendingPathComponent:[NSString stringWithFormat:@"temp_image_%d.jpg", idx++]];
                    [data writeToFile:path atomically:YES];
                    cn1_addSelectedImagePath(path);
                }];
            } else {
                PHVideoRequestOptions *options = [PHVideoRequestOptions new];
                options.version = PHVideoRequestOptionsVersionOriginal;
                options.networkAccessAllowed = YES;

                [[PHImageManager defaultManager] requestAVAssetForVideo:asset
                                                                options:options
                                                          resultHandler:
                 ^(AVAsset * _Nullable avasset,
                   AVAudioMix * _Nullable audioMix,
                   NSDictionary * _Nullable info)
                {
                    NSError *error;
                    AVURLAsset *avurlasset = (AVURLAsset*) avasset;
                    NSArray *paths = NSSearchPathForDirectoriesInDomains(NSDocumentDirectory, NSUserDomainMask, YES);
                    NSString *documentsDirectory = [paths objectAtIndex:0];
                    NSString *path = [documentsDirectory stringByAppendingPathComponent:[NSString stringWithFormat:@"temp_video_%d.%@", idx++, avurlasset.URL.pathExtension]];
                    // Write to documents folder
                    NSURL *fileURL = [NSURL fileURLWithPath:path];
                    [[NSFileManager defaultManager] removeItemAtURL:fileURL error:nil];
                    if ([[NSFileManager defaultManager] copyItemAtURL:avurlasset.URL
                                                                 toURL:fileURL
                                                                 error:&error]) {
                        cn1_addSelectedImagePath(path);
                    } else {
                        cn1_addSelectedImagePath([NSString stringWithFormat:@"!{Error: %@}", [error localizedDescription]]);
                    }
                 }];
            }
        } 
    }

#ifdef LOW_MEM_CAMERA
    [picker dismissModalViewControllerAnimated:NO];
#else
    [picker dismissModalViewControllerAnimated:YES];
#endif
    popoverController = nil;
    popoverControllerInstance = nil;
    galleryPopover = NO;
}
- (void)qb_imagePickerControllerDidCancel:(QBImagePickerController *)picker
{
    com_codename1_impl_ios_IOSImplementation_capturePictureResult___java_lang_String(CN1_THREAD_GET_STATE_PASS_ARG nil);
    [picker dismissModalViewControllerAnimated:YES];
    popoverController = nil;
    popoverControllerInstance = nil;
    galleryPopover = NO;
}

#ifdef USE_PHOTOKIT_FOR_MULTIGALLERY
- (void)picker:(PHPickerViewController *)picker didFinishPicking:(NSArray<PHPickerResult *> *)results API_UNAVAILABLE(watchos)
{
// UIKit-only helper. AppKit's equivalent is a different API rather than a
// renamed one, so this is inert on the native macOS port until it is ported.
#if TARGET_OS_OSX
#else
    if (cn1_waitingForImages == NULL) {
        cn1_waitingForImages = [[NSMutableString alloc] init];
    } else {
        [cn1_waitingForImages setString:@""];
    }

    NSMutableArray<PHAsset *> *assets = [NSMutableArray new];
    for (PHPickerResult *result in results) {
           NSString *assetIdentifier = result.assetIdentifier;
           if (assetIdentifier) {
               PHFetchResult<PHAsset *> *fetchResult = [PHAsset fetchAssetsWithLocalIdentifiers:@[assetIdentifier] options:nil];
               [assets addObject:fetchResult.firstObject];
           }
       }

    cn1_waitingForImagesCount = [assets count];
    __block int idx=0;
    PHImageRequestOptions *options = [PHImageRequestOptions new];
    options.synchronous = YES;
    options.networkAccessAllowed = YES;
    for (PHAsset *asset in assets) {
        @autoreleasepool {
            if (asset.mediaType == PHAssetMediaTypeImage) {
                [[PHImageManager defaultManager] requestImageForAsset:asset
                                  targetSize:CGSizeMake(asset.pixelWidth, asset.pixelHeight)
                                 contentMode:PHImageContentModeDefault
                                     options:options
                               resultHandler:^(CN1Image *originalImage, NSDictionary *info) {
                    CN1Image* image = originalImage;
                    if (([(NSNumber*)[info valueForKey:PHImageResultIsDegradedKey] boolValue] == YES)) {
                        return;
                    }

//$$ DISABLE_IMAGE_ROTATION_FIX_START
#ifndef LOW_MEM_CAMERA
                    if (image.imageOrientation != UIImageOrientationUp) {
                        UIGraphicsBeginImageContextWithOptions(image.size, NO, image.scale);
                        [image drawInRect:(CGRect){0, 0, image.size}];
                        image = UIGraphicsGetImageFromCurrentImageContext();
                        UIGraphicsEndImageContext();
                    }
#endif
//$$ DISABLE_IMAGE_ROTATION_FIX_END

                    NSData* data = UIImageJPEGRepresentation(image, 90 / 100.0f);

                    NSArray *paths = NSSearchPathForDirectoriesInDomains(NSDocumentDirectory, NSUserDomainMask, YES);
                    NSString *documentsDirectory = [paths objectAtIndex:0];
                    NSString *path = [documentsDirectory stringByAppendingPathComponent:[NSString stringWithFormat:@"temp_image_%d.jpg", idx++]];
                    [data writeToFile:path atomically:YES];
                    cn1_addSelectedImagePath(path);
                }];
            } else {
                PHVideoRequestOptions *options = [PHVideoRequestOptions new];
                options.version = PHVideoRequestOptionsVersionOriginal;
                options.networkAccessAllowed = YES;

                [[PHImageManager defaultManager] requestAVAssetForVideo:asset
                                                                options:options
                                                          resultHandler:
                 ^(AVAsset * _Nullable avasset,
                   AVAudioMix * _Nullable audioMix,
                   NSDictionary * _Nullable info)
                {
                    NSError *error;
                    AVURLAsset *avurlasset = (AVURLAsset*) avasset;
                    NSArray *paths = NSSearchPathForDirectoriesInDomains(NSDocumentDirectory, NSUserDomainMask, YES);
                    NSString *documentsDirectory = [paths objectAtIndex:0];
                    NSString *path = [documentsDirectory stringByAppendingPathComponent:[NSString stringWithFormat:@"temp_video_%d.%@", idx++, avurlasset.URL.pathExtension]];
                    // Write to documents folder
                    NSURL *fileURL = [NSURL fileURLWithPath:path];
                    [[NSFileManager defaultManager] removeItemAtURL:fileURL error:nil];
                    if ([[NSFileManager defaultManager] copyItemAtURL:avurlasset.URL
                                                                 toURL:fileURL
                                                                 error:&error]) {
                        cn1_addSelectedImagePath(path);
                    } else {
                        cn1_addSelectedImagePath([NSString stringWithFormat:@"!{Error: %@}", [error localizedDescription]]);
                    }
                 }];
            }
        }
    }

#ifdef LOW_MEM_CAMERA
    [picker dismissModalViewControllerAnimated:NO];
#else
    [picker dismissModalViewControllerAnimated:YES];
#endif
    popoverController = nil;
    popoverControllerInstance = nil;
    galleryPopover = NO;
#endif
}
#endif

#endif
#endif

#if !TARGET_OS_WATCH && !TARGET_OS_TV
static NSString *cn1CopyPickedDocumentToTemp(NSURL *url) {
    if (url == nil) {
        return nil;
    }
    BOOL securityScoped = [url startAccessingSecurityScopedResource];
    @try {
        NSString *fileName = [url lastPathComponent];
        if (fileName == nil || [fileName length] == 0) {
            fileName = @"selected-file";
        }
        NSString *destinationName = [NSString stringWithFormat:@"%@-%@", [[NSUUID UUID] UUIDString], fileName];
        NSString *destinationPath = [NSTemporaryDirectory() stringByAppendingPathComponent:destinationName];
        NSURL *destinationURL = [NSURL fileURLWithPath:destinationPath];
        NSFileManager *fileManager = [NSFileManager defaultManager];
        [fileManager removeItemAtURL:destinationURL error:nil];

        NSError *error = nil;
        if ([url isFileURL] && [fileManager copyItemAtURL:url toURL:destinationURL error:&error]) {
            return destinationPath;
        }

        NSData *data = [NSData dataWithContentsOfURL:url options:0 error:&error];
        if (data != nil && [data writeToURL:destinationURL options:NSDataWritingAtomic error:&error]) {
            return destinationPath;
        }
        NSLog(@"Codename One file chooser failed to copy selected document: %@", error);
        return nil;
    } @finally {
        if (securityScoped) {
            [url stopAccessingSecurityScopedResource];
        }
    }
}

// UIKit-only declaration: the type in its signature does not exist on macOS,
// so the whole declaration is dropped rather than just its body. Guarding
// only the body would leave a signature naming an unknown type.
#if !TARGET_OS_OSX
- (void)documentPicker:(UIDocumentPickerViewController *)controller didPickDocumentsAtURLs:(NSArray<NSURL *> *)urls {
// UIKit-only helper. AppKit's equivalent is a different API rather than a
// renamed one, so this is inert on the native macOS port until it is ported.
#if TARGET_OS_OSX
#else
    NSString *path = nil;
    if ([urls count] > 0) {
        path = cn1CopyPickedDocumentToTemp([urls objectAtIndex:0]);
    }
    com_codename1_impl_ios_IOSImplementation_fileChooserResult___java_lang_String(CN1_THREAD_GET_STATE_PASS_ARG path == nil ? nil : fromNSString(CN1_THREAD_GET_STATE_PASS_ARG path));
    if (controller.presentingViewController != nil) {
        [controller dismissViewControllerAnimated:YES completion:nil];
    }
#endif
}
#endif

// UIKit-only declaration: the type in its signature does not exist on macOS,
// so the whole declaration is dropped rather than just its body. Guarding
// only the body would leave a signature naming an unknown type.
#if !TARGET_OS_OSX
- (void)documentPicker:(UIDocumentPickerViewController *)controller didPickDocumentAtURL:(NSURL *)url {
// UIKit-only helper. AppKit's equivalent is a different API rather than a
// renamed one, so this is inert on the native macOS port until it is ported.
#if TARGET_OS_OSX
#else
    NSString *path = cn1CopyPickedDocumentToTemp(url);
    com_codename1_impl_ios_IOSImplementation_fileChooserResult___java_lang_String(CN1_THREAD_GET_STATE_PASS_ARG path == nil ? nil : fromNSString(CN1_THREAD_GET_STATE_PASS_ARG path));
    if (controller.presentingViewController != nil) {
        [controller dismissViewControllerAnimated:YES completion:nil];
    }
#endif
}
#endif

// UIKit-only declaration: the type in its signature does not exist on macOS,
// so the whole declaration is dropped rather than just its body. Guarding
// only the body would leave a signature naming an unknown type.
#if !TARGET_OS_OSX
- (void)documentPickerWasCancelled:(UIDocumentPickerViewController *)controller {
// UIKit-only helper. AppKit's equivalent is a different API rather than a
// renamed one, so this is inert on the native macOS port until it is ported.
#if TARGET_OS_OSX
#else
    com_codename1_impl_ios_IOSImplementation_fileChooserResult___java_lang_String(CN1_THREAD_GET_STATE_PASS_ARG nil);
    if (controller.presentingViewController != nil) {
        [controller dismissViewControllerAnimated:YES completion:nil];
    }
#endif
}
#endif
#endif

#if !TARGET_OS_TV
// UIKit-only declaration: the type in its signature does not exist on macOS,
// so the whole declaration is dropped rather than just its body. Guarding
// only the body would leave a signature naming an unknown type.
#if !TARGET_OS_OSX
-(void)imagePickerControllerDidCancel:(UIImagePickerController *)picker {
// UIKit-only helper. AppKit's equivalent is a different API rather than a
// renamed one, so this is inert on the native macOS port until it is ported.
#if TARGET_OS_OSX
#else
    //[self dismissModalViewControllerAnimated:YES];
    com_codename1_impl_ios_IOSImplementation_capturePictureResult___java_lang_String(CN1_THREAD_GET_STATE_PASS_ARG nil);
    [picker dismissModalViewControllerAnimated:YES];
    popoverController = nil;
    popoverControllerInstance = nil;
    galleryPopover = NO;
#endif
}
#endif

//#define LOW_MEM_CAMERA
// UIKit-only declaration: the type in its signature does not exist on macOS,
// so the whole declaration is dropped rather than just its body. Guarding
// only the body would leave a signature naming an unknown type.
#if !TARGET_OS_OSX
- (void)imagePickerController:(UIImagePickerController*)picker didFinishPickingMediaWithInfo:(NSDictionary*)info {
// UIKit-only helper. AppKit's equivalent is a different API rather than a
// renamed one, so this is inert on the native macOS port until it is ported.
#if TARGET_OS_OSX
#else

    NSString* mediaType = [info objectForKey:UIImagePickerControllerMediaType];
    NSURL* mediaURL = [info objectForKey:@"UIImagePickerControllerImageURL"];
    if ([mediaType isEqualToString:@"public.image"]) {
        // get the image
        CN1Image* originalImage = [info objectForKey:UIImagePickerControllerOriginalImage];

        CN1Image* image = originalImage;

#ifndef LOW_MEM_CAMERA
        if (image.imageOrientation != UIImageOrientationUp) {
            UIGraphicsBeginImageContextWithOptions(image.size, NO, image.scale);
            [image drawInRect:(CGRect){0, 0, image.size}];
            image = UIGraphicsGetImageFromCurrentImageContext();
            UIGraphicsEndImageContext();
        }
#endif
        NSString* fileName = (mediaURL != nil) ? [mediaURL lastPathComponent] : nil;
        fileName = fileName == nil ? nil : [fileName lowercaseString];
        NSData* data;
        NSString* tempImageName = @"temp_image.jpg";
        if (fileName == nil || [fileName hasSuffix:@".jpg"] || [fileName hasSuffix:@".jpeg"]) {
            data = UIImageJPEGRepresentation(image, 90 / 100.0f);
        } else if ([fileName hasSuffix:@".png"]) {
            tempImageName = @"temp_image.png";
            data = UIImagePNGRepresentation(image);
        } else {
            tempImageName = @"temp_image.png";
            data = UIImagePNGRepresentation(image);
        }
        
        NSArray *paths = NSSearchPathForDirectoriesInDomains(NSDocumentDirectory, NSUserDomainMask, YES);
        NSString *documentsDirectory = [paths objectAtIndex:0];
        NSString *path = [documentsDirectory stringByAppendingPathComponent:tempImageName];
        [data writeToFile:path atomically:YES];
        com_codename1_impl_ios_IOSImplementation_capturePictureResult___java_lang_String(CN1_THREAD_GET_STATE_PASS_ARG fromNSString(CN1_THREAD_GET_STATE_PASS_ARG path));
    
        
    } else {
        // was movie type
        NSString *moviePath = [[info objectForKey: UIImagePickerControllerMediaURL] absoluteString];
        com_codename1_impl_ios_IOSImplementation_captureMovieResult___java_lang_String(CN1_THREAD_GET_STATE_PASS_ARG fromNSString(CN1_THREAD_GET_STATE_PASS_ARG moviePath));
    }
    
    if(popoverSupported() && popoverController != nil) {
        [popoverController dismissPopoverAnimated:YES];
    } else {
#ifdef LOW_MEM_CAMERA
        [picker dismissModalViewControllerAnimated:NO];
#else
        [picker dismissModalViewControllerAnimated:YES];
#endif
    }
    popoverController = nil;
    popoverControllerInstance = nil;
    galleryPopover = NO;

#endif
}
#endif

#if !TARGET_OS_WATCH && !TARGET_OS_TV
#endif // !TARGET_OS_TV (UIImagePickerController delegates)
// UIKit-only declaration: the type in its signature does not exist on macOS,
// so the whole declaration is dropped rather than just its body. Guarding
// only the body would leave a signature naming an unknown type.
#if !TARGET_OS_OSX
// Dismissed through the composer itself rather than through self. UIKit forwards a
// dismiss sent to a presented controller on to whichever controller presented it, so
// this works no matter who that was. Sending it to self only ever worked because self
// was always the presenter: on Mac Catalyst a composer opened from a focused secondary
// window is presented by that window's controller, and asking the main controller to
// dismiss something it never presented does nothing at all -- Send and Cancel would
// both leave the sheet on screen with no way to close it.
-(void) mailComposeController:(MFMailComposeViewController*)controller didFinishWithResult:(MFMailComposeResult)result error:(NSError*)error {
	[controller dismissViewControllerAnimated:YES completion:nil];
}
#endif

// UIKit-only declaration: the type in its signature does not exist on macOS,
// so the whole declaration is dropped rather than just its body. Guarding
// only the body would leave a signature naming an unknown type.
#if !TARGET_OS_OSX
-(void) messageComposeViewController:(MFMessageComposeViewController*)controller didFinishWithResult:(MessageComposeResult)result {
	// Through the composer, for the reason given on the mail delegate above.
	[controller dismissViewControllerAnimated:YES completion:nil];
}
#endif
#endif // !TARGET_OS_WATCH && !TARGET_OS_TV (MessageUI delegates)

- (void)audioRecorderDidFinishRecording:(AVAudioRecorder *)recorder successfully:(BOOL)flag {
    CN1Log(@"audioRecorderDidFinishRecording: %i", (int)flag);
}

- (void)audioRecorderEncodeErrorDidOccur:(AVAudioRecorder *)recorder error:(NSError *)error {
    if(error != nil) {
        CN1Log(@"audioRecorderEncodeErrorDidOccur: %@", [error localizedDescription]);
    } else {
        CN1Log(@"audioRecorderEncodeErrorDidOccur with null argument");
    }
}

#ifdef INCLUDE_ZOOZ
-(void)paymentSuccessWithResponse: (ZooZPaymentResponse *)response{
    NSString* tid = response.transactionID;
    JAVA_FLOAT amount = response.paidAmount;
    com_codename1_impl_ios_ZoozPurchase_paymentSuccessWithResponse___java_lang_String_float(CN1_THREAD_GET_STATE_PASS_ARG fromNSString(CN1_THREAD_GET_STATE_PASS_ARG tid), amount);
    dispatch_async(dispatch_get_main_queue(), ^{
        repaintUI();
    });
}

// Zooz callback methods
-(void)paymentSuccessDialogClosed{
    dispatch_async(dispatch_get_main_queue(), ^{
        repaintUI();
    });
}
-(void)paymentCanceled{
    com_codename1_impl_ios_ZoozPurchase_paymentCanceledOrFailed___java_lang_String(CN1_THREAD_GET_STATE_PASS_ARG JAVA_NULL);
    //User decided to close the dialog and not to pay
    dispatch_async(dispatch_get_main_queue(), ^{
        repaintUI();
    });
}
-(void)openPaymentRequestFailed: (ZooZPaymentRequest *)request withErrorCode:
(int)errorCode andErrorMessage: (NSString *)errorMessage{
    com_codename1_impl_ios_ZoozPurchase_paymentCanceledOrFailed___java_lang_String(CN1_THREAD_GET_STATE_PASS_ARG fromNSString(CN1_THREAD_GET_STATE_PASS_ARG errorMessage));
    //Some error occurred with opening the request to ZooZ servers, usually a network issue or wrong credentials issue
    dispatch_async(dispatch_get_main_queue(), ^{
        repaintUI();
    });
}
#endif


// One complete arm per platform, rather than a shared body with the signature
// switched above it. Written as a nested #if it emitted, on tvOS, the opening
// brace of the id-typed signature and then skipped the body AND its closing
// brace -- which live in the #else -- so every method after this one parsed
// inside it and the first of them failed with "use of undeclared identifier".
// The macOS arm was the same mistake mirrored: it dropped the signature and
// kept the lone closing brace, which is unnoticed only because the mac build
// excludes this file altogether.
#if TARGET_OS_TV
// tvOS has no UIPopoverController, so the delegate exists to satisfy the
// protocol and there is never a popover for it to report dismissed.
- (void) popoverControllerDidDismissPopover:(id) popoverController {
}
#elif !TARGET_OS_OSX
// UIKit-only declaration: the type in its signature does not exist on macOS,
// so the whole declaration is dropped rather than just its body. Guarding
// only the body would leave a signature naming an unknown type.
- (void) popoverControllerDidDismissPopover:(UIPopoverController *) popoverController {
    if(datepickerPopover) {
        if(currentDatePickerDate != nil) {
#ifndef CN1_USE_ARC
            [currentDatePickerDate release];
#endif
            currentDatePickerDate = nil;
        }
        com_codename1_impl_ios_IOSImplementation_datePickerResult___long(CN1_THREAD_GET_STATE_PASS_ARG -1);
        datepickerPopover = NO;
    }
    if(galleryPopover) {
        com_codename1_impl_ios_IOSImplementation_capturePictureResult___java_lang_String(CN1_THREAD_GET_STATE_PASS_ARG nil);
        popoverController = nil;
        popoverControllerInstance = nil;
        galleryPopover = NO;
    }
}
#endif

// These picker-state globals are defined (unguarded) in IOSNative.m; declare
// them above the tvOS guard so the non-guarded picker-dismiss code still links.
extern int stringPickerSelection;
extern JAVA_OBJECT pickerStringArray;
extern JAVA_LONG defaultDatePickerDate;
#if !TARGET_OS_TV
// UIKit-only declaration: the type in its signature does not exist on macOS,
// so the whole declaration is dropped rather than just its body. Guarding
// only the body would leave a signature naming an unknown type.
#if !TARGET_OS_OSX
- (void)datePickerChangeDate:(UIDatePicker *)sender {
// UIKit-only helper. AppKit's equivalent is a different API rather than a
// renamed one, so this is inert on the native macOS port until it is ported.
#if TARGET_OS_OSX
#else
    if (sender.datePickerMode == UIDatePickerModeCountDownTimer) {
        currentDatePickerDuration = sender.countDownDuration * 1000;
        return;
    } 
    if(currentDatePickerDate != nil) {
#ifndef CN1_USE_ARC
        [currentDatePickerDate release];
#endif
    }
    currentDatePickerDate = sender.date;
    
#ifndef CN1_USE_ARC
    [currentDatePickerDate retain];
#endif
#endif
}
#endif

extern int stringPickerSelection;
#ifndef NEW_CODENAME_ONE_VM
extern org_xmlvm_runtime_XMLVMArray* pickerStringArray;
#else
extern JAVA_OBJECT pickerStringArray;
#endif
extern JAVA_LONG defaultDatePickerDate;
// UIKit-only declaration: the type in its signature does not exist on macOS,
// so the whole declaration is dropped rather than just its body. Guarding
// only the body would leave a signature naming an unknown type.
#if !TARGET_OS_OSX
- (void)actionSheet:(UIActionSheet *)actionSheet didDismissWithButtonIndex:(NSInteger)buttonIndex {
// UIKit-only helper. AppKit's equivalent is a different API rather than a
// renamed one, so this is inert on the native macOS port until it is ported.
#if TARGET_OS_OSX
#else
    if (currentDatePickerDuration >= 0) {
        com_codename1_impl_ios_IOSImplementation_datePickerResult___long(CN1_THREAD_GET_STATE_PASS_ARG currentDatePickerDuration);
        currentDatePickerDuration = -1;
        return;
    }
    if(currentDatePickerDate == nil) {
        if(pickerStringArray == nil) {
            com_codename1_impl_ios_IOSImplementation_datePickerResult___long(CN1_THREAD_GET_STATE_PASS_ARG -1);
        } else {
            com_codename1_impl_ios_IOSImplementation_datePickerResult___long(CN1_THREAD_GET_STATE_PASS_ARG stringPickerSelection);
#ifndef NEW_CODENAME_ONE_VM
            pickerStringArray = nil;
#else
            pickerStringArray = JAVA_NULL;
#endif
        }
    } else {
        com_codename1_impl_ios_IOSImplementation_datePickerResult___long(CN1_THREAD_GET_STATE_PASS_ARG [currentDatePickerDate timeIntervalSince1970] * 1000);
#ifndef CN1_USE_ARC
        [currentDatePickerDate release];
#endif
        currentDatePickerDate = nil;
    }
#endif
}
#endif

- (void)datePickerCancel {
// UIKit-only helper. AppKit's equivalent is a different API rather than a
// renamed one, so this is inert on the native macOS port until it is ported.
#if TARGET_OS_OSX
#else
    if (currentActionSheet != nil) {
        com_codename1_impl_ios_IOSImplementation_datePickerResult___long(CN1_THREAD_GET_STATE_PASS_ARG -1);
        currentDatePickerDate = nil;
        currentDatePickerDuration = -1;
        pickerStringArray = nil;
        //NSArray* arr = [CodenameOne_GLViewController instance].view.subviews;
        //CN1View* v = (CN1View*)[arr objectAtIndex:0];
        [currentActionSheet removeFromSuperview];
        currentActionSheet = nil;
        repaintUI();
    }
#endif
}

- (void)datePickerDismiss {
// UIKit-only helper. AppKit's equivalent is a different API rather than a
// renamed one, so this is inert on the native macOS port until it is ported.
#if TARGET_OS_OSX
#else
    if (currentDatePickerDuration >= 0) {
        com_codename1_impl_ios_IOSImplementation_datePickerResult___long(CN1_THREAD_GET_STATE_PASS_ARG currentDatePickerDuration);
        currentDatePickerDuration = -1;
    } else if(currentDatePickerDate == nil) {
        if(pickerStringArray == nil) {
            com_codename1_impl_ios_IOSImplementation_datePickerResult___long(CN1_THREAD_GET_STATE_PASS_ARG -1);
        } else {
            JAVA_ARRAY arr = (JAVA_ARRAY)pickerStringArray;
            
            if (stringPickerSelection < 0 && arr->length > 0) {
                stringPickerSelection = 0;
            }
            com_codename1_impl_ios_IOSImplementation_datePickerResult___long(CN1_THREAD_GET_STATE_PASS_ARG stringPickerSelection);
#ifndef NEW_CODENAME_ONE_VM
            pickerStringArray = nil;
#else
            pickerStringArray = JAVA_NULL;
#endif
        }
    } else {
        com_codename1_impl_ios_IOSImplementation_datePickerResult___long(CN1_THREAD_GET_STATE_PASS_ARG [currentDatePickerDate timeIntervalSince1970] * 1000);
        currentDatePickerDate = nil;
    }
    NSArray* arr = [CodenameOne_GLViewController instance].view.subviews;
    CN1View* v = (CN1View*)[arr objectAtIndex:0];
    if(currentActionSheet != nil) {
        v = currentActionSheet;
    }
    [v removeFromSuperview];
    currentActionSheet = nil;
    repaintUI();
    
#endif
}

- (void)datePickerDismissActionSheet:(id)sender {
// UIKit-only helper. AppKit's equivalent is a different API rather than a
// renamed one, so this is inert on the native macOS port until it is ported.
#if TARGET_OS_OSX
#else
    UISegmentedControl* s = sender;
    UIActionSheet* sheet = (UIActionSheet*)[s superview];
    [sheet dismissWithClickedButtonIndex:0 animated:YES];
    if (currentDatePickerDuration >= 0) {
        com_codename1_impl_ios_IOSImplementation_datePickerResult___long(CN1_THREAD_GET_STATE_PASS_ARG currentDatePickerDuration);
        currentDatePickerDuration = -1;
    } else if(currentDatePickerDate == nil) {
        if(pickerStringArray == nil) {
            com_codename1_impl_ios_IOSImplementation_datePickerResult___long(CN1_THREAD_GET_STATE_PASS_ARG -1);
        } else {
            com_codename1_impl_ios_IOSImplementation_datePickerResult___long(CN1_THREAD_GET_STATE_PASS_ARG stringPickerSelection);
#ifndef NEW_CODENAME_ONE_VM
            pickerStringArray = nil;
#else
            pickerStringArray = JAVA_NULL;
#endif
        }
    } else {
        com_codename1_impl_ios_IOSImplementation_datePickerResult___long(CN1_THREAD_GET_STATE_PASS_ARG [currentDatePickerDate timeIntervalSince1970] * 1000);
        currentDatePickerDate = nil;
    }
#endif
}
#endif // !TARGET_OS_TV (UIDatePicker / UIActionSheet)

#if TARGET_OS_TV
id popoverControllerInstance;
#else
UIPopoverController* popoverControllerInstance;
#endif
- (void)pickerComponentDismiss {
// UIKit-only helper. AppKit's equivalent is a different API rather than a
// renamed one, so this is inert on the native macOS port until it is ported.
#if TARGET_OS_OSX
#else
    if(popoverControllerInstance != nil) {
        [popoverControllerInstance dismissPopoverAnimated:YES];
        popoverControllerInstance = nil;
        if (currentDatePickerDuration >= 0) {
            com_codename1_impl_ios_IOSImplementation_datePickerResult___long(CN1_THREAD_GET_STATE_PASS_ARG currentDatePickerDuration);
            currentDatePickerDuration = -1;
            defaultDatePickerDate = 0;
            currentDatePickerDate = nil;
        } else if(currentDatePickerDate == nil) {
            if(pickerStringArray == nil) {
                if(defaultDatePickerDate != 0) {
                    com_codename1_impl_ios_IOSImplementation_datePickerResult___long(CN1_THREAD_GET_STATE_PASS_ARG defaultDatePickerDate);
                    defaultDatePickerDate = 0;
                    currentDatePickerDate = nil;
                } else {
                    com_codename1_impl_ios_IOSImplementation_datePickerResult___long(CN1_THREAD_GET_STATE_PASS_ARG -1);
                }
            } else {
                com_codename1_impl_ios_IOSImplementation_datePickerResult___long(CN1_THREAD_GET_STATE_PASS_ARG stringPickerSelection);
                defaultDatePickerDate = 0;
#ifndef NEW_CODENAME_ONE_VM
                pickerStringArray = nil;
#else
                pickerStringArray = JAVA_NULL;
#endif
            }
        } else {
            com_codename1_impl_ios_IOSImplementation_datePickerResult___long(CN1_THREAD_GET_STATE_PASS_ARG [currentDatePickerDate timeIntervalSince1970] * 1000);
            defaultDatePickerDate = 0;
            currentDatePickerDate = nil;
        }
    }
#endif
}

// Doesn't work for some reason
//-(void)actionSheetCancel:(UIActionSheet *)actionSheet {
//}

#if !TARGET_OS_TV
// UIKit-only declaration: the type in its signature does not exist on macOS,
// so the whole declaration is dropped rather than just its body. Guarding
// only the body would leave a signature naming an unknown type.
#if !TARGET_OS_OSX
- (void)pickerView:(UIPickerView *)pickerView didSelectRow: (NSInteger)row inComponent:(NSInteger)component {
// UIKit-only helper. AppKit's equivalent is a different API rather than a
// renamed one, so this is inert on the native macOS port until it is ported.
#if TARGET_OS_OSX
#else
    stringPickerSelection = row;
#endif
}
#endif

// tell the picker how many rows are available for a given component
// UIKit-only declaration: the type in its signature does not exist on macOS,
// so the whole declaration is dropped rather than just its body. Guarding
// only the body would leave a signature naming an unknown type.
#if !TARGET_OS_OSX
- (NSInteger)pickerView:(UIPickerView *)pickerView numberOfRowsInComponent:(NSInteger)component {
// UIKit-only helper. AppKit's equivalent is a different API rather than a
// renamed one, so this is inert on the native macOS port until it is ported.
#if TARGET_OS_OSX
    return 0;
#else
#ifndef NEW_CODENAME_ONE_VM
    JAVA_ARRAY_OBJECT* data = (JAVA_ARRAY_OBJECT*)pickerStringArray->fields.org_xmlvm_runtime_XMLVMArray.array_;
    return pickerStringArray->fields.org_xmlvm_runtime_XMLVMArray.length_;
#else
    JAVA_ARRAY arr = (JAVA_ARRAY)pickerStringArray;
    return arr->length;
#endif
#endif
}
#endif

// tell the picker how many components it will have
// UIKit-only declaration: the type in its signature does not exist on macOS,
// so the whole declaration is dropped rather than just its body. Guarding
// only the body would leave a signature naming an unknown type.
#if !TARGET_OS_OSX
- (NSInteger)numberOfComponentsInPickerView:(UIPickerView *)pickerView {
// UIKit-only helper. AppKit's equivalent is a different API rather than a
// renamed one, so this is inert on the native macOS port until it is ported.
#if TARGET_OS_OSX
    return 0;
#else
    return 1;
#endif
}
#endif

// tell the picker the title for a given component
// UIKit-only declaration: the type in its signature does not exist on macOS,
// so the whole declaration is dropped rather than just its body. Guarding
// only the body would leave a signature naming an unknown type.
#if !TARGET_OS_OSX
- (NSString *)pickerView:(UIPickerView *)pickerView titleForRow:(NSInteger)row forComponent:(NSInteger)component {
// UIKit-only helper. AppKit's equivalent is a different API rather than a
// renamed one, so this is inert on the native macOS port until it is ported.
#if TARGET_OS_OSX
    return nil;
#else
#ifndef NEW_CODENAME_ONE_VM
    JAVA_ARRAY_OBJECT* data = (JAVA_ARRAY_OBJECT*)pickerStringArray->fields.org_xmlvm_runtime_XMLVMArray.array_;
    return toNSString(data[row]);
#else
    JAVA_ARRAY arr = (JAVA_ARRAY)pickerStringArray;
    JAVA_ARRAY_OBJECT* o = (JAVA_ARRAY_OBJECT*)CN1_ARRAY_DATA(arr);
    return toNSString(CN1_THREAD_GET_STATE_PASS_ARG o[row]);
#endif
#endif
}
#endif

// tell the picker the width of each row for a given component
// UIKit-only declaration: the type in its signature does not exist on macOS,
// so the whole declaration is dropped rather than just its body. Guarding
// only the body would leave a signature naming an unknown type.
#if !TARGET_OS_OSX
- (CGFloat)pickerView:(UIPickerView *)pickerView widthForComponent:(NSInteger)component {
// UIKit-only helper. AppKit's equivalent is a different API rather than a
// renamed one, so this is inert on the native macOS port until it is ported.
#if TARGET_OS_OSX
    return 0;
#else
    int sectionWidth = 300;
    return sectionWidth;
#endif
}
#endif




// UIKit-only declaration: the type in its signature does not exist on macOS,
// so the whole declaration is dropped rather than just its body. Guarding
// only the body would leave a signature naming an unknown type.
#if !TARGET_OS_OSX
- (void)documentInteractionControllerDidEndPreview:(UIDocumentInteractionController *)controller
{
// UIKit-only helper. AppKit's equivalent is a different API rather than a
// renamed one, so this is inert on the native macOS port until it is ported.
#if TARGET_OS_OSX
#else
#endif
}
#endif

// UIKit-only declaration: the type in its signature does not exist on macOS,
// so the whole declaration is dropped rather than just its body. Guarding
// only the body would leave a signature naming an unknown type.
#if !TARGET_OS_OSX
- (UIViewController *) documentInteractionControllerViewControllerForPreview: (UIDocumentInteractionController *) controller
{
// UIKit-only helper. AppKit's equivalent is a different API rather than a
// renamed one, so this is inert on the native macOS port until it is ported.
#if TARGET_OS_OSX
    return nil;
#else
    return self;
#endif
}
#endif


#endif // !TARGET_OS_TV (UIPickerView / UIDocumentInteractionController)
@end
#endif
#endif

// The StoreKit delegate lives in a category, outside the UIKit controller's
// @implementation above, because that implementation is compiled out on the
// native macOS port (CN1MacViewController.m supplies the class there). A
// category attaches to whichever of the two is in the build, so iOS, tvOS and
// macOS run the same product listing, transaction and receipt code. Nothing in
// it is UIKit: StoreKit 1 and the app receipt are the same API on all three.
// watchOS is left out, as it always was -- the watch driver never observed the
// payment queue.
#if defined(CN1_USE_STOREKIT) && !TARGET_OS_WATCH
extern JAVA_OBJECT productsArrayPending;

@implementation CodenameOne_GLViewController (CN1StoreKit)
- (void)productsRequest:(SKProductsRequest *)request didReceiveResponse:(SKProductsResponse *)response {
	POOL_BEGIN();
    if(productsArrayPending != nil) {
#ifndef NEW_CODENAME_ONE_VM
        org_xmlvm_runtime_XMLVMArray* pArray = productsArrayPending;
        JAVA_ARRAY_OBJECT* data = (JAVA_ARRAY_OBJECT*)pArray->fields.org_xmlvm_runtime_XMLVMArray.array_;
#else
        JAVA_ARRAY pArray = (JAVA_ARRAY)productsArrayPending;
        JAVA_ARRAY_OBJECT* data = (JAVA_ARRAY_OBJECT*)CN1_ARRAY_DATA(pArray);
#endif
        NSArray* arr = response.products;
        int count = arr.count;
        for(int iter = 0 ; iter < count ; iter++) {
            SKProduct* prod = [arr objectAtIndex:iter];
            NSString* sku = [prod productIdentifier];
            com_codename1_payment_Product_setSku___java_lang_String(CN1_THREAD_GET_STATE_PASS_ARG data[iter], fromNSString(CN1_THREAD_GET_STATE_PASS_ARG sku));
            
            NSNumberFormatter *numberFormatter = [[NSNumberFormatter alloc] init];
            [numberFormatter setFormatterBehavior:NSNumberFormatterBehavior10_4];
            [numberFormatter setNumberStyle:NSNumberFormatterCurrencyStyle];
            [numberFormatter setLocale:prod.priceLocale];
            NSString *formattedString = [numberFormatter stringFromNumber:prod.price];
            com_codename1_payment_Product_setLocalizedPrice___java_lang_String(CN1_THREAD_GET_STATE_PASS_ARG data[iter], fromNSString(CN1_THREAD_GET_STATE_PASS_ARG formattedString));
            
            
            com_codename1_payment_Product_setDescription___java_lang_String(CN1_THREAD_GET_STATE_PASS_ARG data[iter], fromNSString(CN1_THREAD_GET_STATE_PASS_ARG [prod localizedDescription]));
            com_codename1_payment_Product_setDisplayName___java_lang_String(CN1_THREAD_GET_STATE_PASS_ARG data[iter], fromNSString(CN1_THREAD_GET_STATE_PASS_ARG [prod localizedTitle]));
        }
    }
    productsArrayPending = nil;
    com_codename1_impl_ios_ZoozPurchase_fetchProductsComplete__(CN1_THREAD_GET_STATE_PASS_SINGLE_ARG);
    POOL_END();
}


-(void)request:(SKRequest *)request didFailWithError:(NSError *)error
{
    POOL_BEGIN();
    com_codename1_impl_ios_ZoozPurchase_fetchProductsCanceledOrFailed___java_lang_String(CN1_THREAD_GET_STATE_PASS_ARG fromNSString(CN1_THREAD_GET_STATE_PASS_ARG [error localizedDescription]));
    
    POOL_END();
}

extern SKPayment *paymentInstance;
- (void)paymentQueue:(SKPaymentQueue *)queue updatedTransactions:(NSArray *)transactions
{
    for (SKPaymentTransaction *transaction in transactions)
    {
        switch (transaction.transactionState)
        {
            case SKPaymentTransactionStatePurchased:
                
                [[SKPaymentQueue defaultQueue] finishTransaction: transaction];
                NSData *receipt = nil;
#if TARGET_OS_OSX
                // macOS never had the per-transaction receipt: the app receipt
                // (Contents/_MASReceipt/receipt) is the only one, and it is the
                // same payload the iOS arm posts.
                NSURL *receiptURL = [[NSBundle mainBundle] appStoreReceiptURL];
                receipt = receiptURL ? [NSData dataWithContentsOfURL : receiptURL] : nil;
#else
                if (isIOS7()) {
                    NSURL *receiptURL = [[NSBundle mainBundle] appStoreReceiptURL];
                    receipt = [NSData dataWithContentsOfURL : receiptURL];
                } else {
                    receipt = transaction.transactionReceipt;
                }
#endif
                
                // Post the receipt
                com_codename1_payment_Purchase_postReceipt___java_lang_String_java_lang_String_java_lang_String_long_java_lang_String(CN1_THREAD_GET_STATE_PASS_ARG
                    get_static_com_codename1_payment_Receipt_STORE_CODE_ITUNES(),
                    fromNSString(CN1_THREAD_GET_STATE_PASS_ARG transaction.payment.productIdentifier),
                    fromNSString(CN1_THREAD_GET_STATE_PASS_ARG transaction.transactionIdentifier),
                    (JAVA_LONG)[transaction.transactionDate timeIntervalSince1970] * 1000,
                    receipt ? fromNSString(CN1_THREAD_GET_STATE_PASS_ARG [receipt base64EncodedStringWithOptions:0]) : JAVA_NULL
                );
                    
                com_codename1_impl_ios_IOSImplementation_itemPurchased___java_lang_String(CN1_THREAD_GET_STATE_PASS_ARG fromNSString(CN1_THREAD_GET_STATE_PASS_ARG transaction.payment.productIdentifier));
                continue;
            case SKPaymentTransactionStateFailed:
                if (transaction.error.code != SKErrorPaymentCancelled) {
                    CN1Log(@"Transaction error %@", transaction.error);
                    com_codename1_impl_ios_IOSImplementation_itemPurchaseError___java_lang_String_java_lang_String(CN1_THREAD_GET_STATE_PASS_ARG fromNSString(CN1_THREAD_GET_STATE_PASS_ARG transaction.payment.productIdentifier), fromNSString(CN1_THREAD_GET_STATE_PASS_ARG transaction.error.localizedDescription));
                }
                [[SKPaymentQueue defaultQueue] finishTransaction: transaction];
                continue;
                
            case SKPaymentTransactionStateRestored:
                CN1Log(@"Transaction restored SKPaymentTransactionStateRestored %@", transaction.originalTransaction.payment.productIdentifier);
                
                [[SKPaymentQueue defaultQueue] finishTransaction: transaction];
                com_codename1_impl_ios_IOSImplementation_itemRestored___java_lang_String(CN1_THREAD_GET_STATE_PASS_ARG fromNSString(CN1_THREAD_GET_STATE_PASS_ARG transaction.originalTransaction.payment.productIdentifier));
                continue;
            case SKPaymentTransactionStatePurchasing:
                CN1Log(@"SKPaymentTransactionStatePurchasing");
                continue;
            default:
                CN1Log(@"Transaction error %i", (int)transaction.transactionState);
                [[SKPaymentQueue defaultQueue] finishTransaction: transaction];
                continue;
        }
    }
}

-(void)paymentQueueRestoreCompletedTransactionsFinished:(SKPaymentQueue *)queue
{
    CN1Log(@"Restore transactions finished");
    com_codename1_impl_ios_IOSImplementation_restoreRequestComplete__(CN1_THREAD_GET_STATE_PASS_SINGLE_ARG);
}
-(void)paymentQueue:(SKPaymentQueue *)queue restoreCompletedTransactionsFailedWithError:(NSError *)error
{
    CN1Log(@"Restore error");
    com_codename1_impl_ios_IOSImplementation_restoreRequestError___java_lang_String(CN1_THREAD_GET_STATE_PASS_ARG fromNSString(CN1_THREAD_GET_STATE_PASS_ARG error.localizedDescription));
}

@end
#endif
