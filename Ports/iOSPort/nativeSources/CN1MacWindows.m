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

#import "CN1MacWindows.h"

#if TARGET_OS_MACCATALYST

#import <CoreGraphics/CoreGraphics.h>
#include <stdlib.h>
#include <string.h>
#include <pthread.h>

/*
 * Delivery into the framework. Defined in IOSNative.m alongside the existing
 * pointerPressed / screenSizeChanged bridges, so all the ParparVM thread-state
 * handling stays in one place.
 */
extern void CN1MacWindowDeliverClose(int windowId);
extern void CN1MacWindowDeliverClosed(int windowId);
extern void CN1MacWindowDeliverMonitorsChanged(void);
extern void CN1MacWindowDeliverFocus(int windowId, BOOL gained);
extern void CN1MacWindowDeliverVisibility(int windowId, BOOL shown);
extern void CN1MacWindowDeliverActivationFailed(int windowId, int requestSeq);
extern void CN1MacWindowDeliverResize(int windowId, int width, int height);
extern void CN1MacWindowDeliverPointer(int windowId, int type, int x, int y);
extern void CN1MacWindowDeliverKey(int windowId, int keyCode, BOOL pressed);
extern void CN1MacWindowDeliverHover(int windowId, int type, int x, int y);
extern void CN1MacWindowDeliverWheel(int windowId, int x, int y, int scrollX, int scrollY,
                                     int precise, int modifiers);
extern void CN1MacWindowDeliverPinch(int windowId, float scale, int x, int y);
extern void CN1MacWindowDeliverRotation(int windowId, float radians, int x, int y);
extern void cn1CapturePointerMetadata(UITouch* touch);

/* The main view controller's UIKey mapping, shared so the two cannot drift. */
extern int cn1MapUIKeyToKeyCode(UIKey* key) API_AVAILABLE(ios(13.4));
/* Identity of the physical control behind a press, shared for the same reason:
 * the CN1 keycode is many-to-one, so ownership cannot be keyed on it. */
extern long long cn1PressIdentity(UIPress* press, int code) API_AVAILABLE(ios(13.4));
extern BOOL cn1HasNativeTextInput(UIView* view);
extern CN1View *editingComponent;

#define CN1_MAC_MAX_WINDOWS 32

/*
 * The view a Codename One window's content is presented in. The framework
 * renders into its own raster and hands it here; setting layer.contents is the
 * cheapest way to get that on screen without standing up a second Metal surface.
 */
@interface CN1MacWindowView : CN1View
@property (nonatomic, assign) int windowId;
@end

@implementation CN1MacWindowView

- (instancetype)initWithFrame:(CGRect)frame {
    self = [super initWithFrame:frame];
    if (self != nil) {
        self.opaque = YES;
        self.layer.magnificationFilter = kCAFilterNearest;
        self.multipleTouchEnabled = NO;
        self.userInteractionEnabled = YES;
    }
    return self;
}

- (void)presentImage:(CGImageRef)image {
    /* Assigning to layer.contents must happen on the main thread; the caller
     * dispatches, so this is only reached there. */
    self.layer.contents = (__bridge id) image;
}

- (void)deliver:(NSSet<UITouch*>*)touches type:(int)type {
    UITouch* t = [touches anyObject];
    if (t == nil) {
        return;
    }
    /* Capture the pointer type, pressure and tilt before the event is queued, the
     * same way the main surface's touch handlers do. Without it the queued event
     * carries the defaults, so a pen reads as an ordinary touch -- and the stylus
     * listeners the framework dispatches in a Window stayed silent no matter what
     * the Java side did. */
    cn1CapturePointerMetadata(t);
    /* UIKit reports the location in points while the window is laid out in device
     * pixels -- the resize path multiplies by the screen scale -- so an unscaled
     * coordinate arrives at half its rendered position on a Retina display and only
     * the top left corner of the window is clickable where it looks like it is. */
    CGPoint p = [t locationInView:self];
    CGFloat scale = self.window != nil ? self.window.screen.scale : 1.0;
    CN1MacWindowDeliverPointer(self.windowId, type,
            (int) (p.x * scale), (int) (p.y * scale));
}

- (void)touchesBegan:(NSSet<UITouch*>*)touches withEvent:(UIEvent*)event {
    [self deliver:touches type:1];
}

- (void)touchesMoved:(NSSet<UITouch*>*)touches withEvent:(UIEvent*)event {
    [self deliver:touches type:3];
}

- (void)touchesEnded:(NSSet<UITouch*>*)touches withEvent:(UIEvent*)event {
    [self deliver:touches type:2];
}

- (void)touchesCancelled:(NSSet<UITouch*>*)touches withEvent:(UIEvent*)event {
    [self deliver:touches type:2];
}

@end

static void CN1MacWindowReportLayout(int windowId, int width, int height);
static void CN1MacWindowApplyDecoration(UIWindowScene* scene, int decorated);

/* The view controller a Codename One window scene is rooted at. */
@interface CN1MacWindowController : UIViewController
@property (nonatomic, assign) int windowId;
@property (nonatomic, assign) CN1MacWindowView* content;
/* Presses this window handed to the framework from pressesBegan:, keyed by
 * physical control (cn1PressIdentity), so the end and the cancellation of a
 * press follow the decision made when it started rather than whatever the
 * editor is doing by then. See the presses overrides. */
@property (nonatomic, retain) NSMutableSet* cn1FrameworkOwnedPresses;
@end

@implementation CN1MacWindowController

/*
 * Hover, indirect scroll, magnify and rotate. A secondary scene is rooted at this
 * controller rather than at CodenameOne_GLViewController, and every one of these is
 * delivered by a gesture recognizer installed on that controller's view -- none of
 * them arrive as touches. Without the same recognizers here, a mouse hover, a wheel
 * or trackpad scroll and a trackpad pinch or rotation over a secondary window
 * produced no Codename One event at all. Each one is the main controller's handler
 * with the window id carried through, so the two cannot disagree about what a
 * gesture means.
 *
 * Codename One geometry is in device pixels and UIKit reports points, hence the
 * screen scale, exactly as the touch path does.
 */
- (CGFloat)cn1Scale {
    return self.view.window != nil ? self.view.window.screen.scale : 1.0;
}

- (void)cn1InstallWindowRecognizers {
    if (@available(macCatalyst 13.0, *)) {
        UIHoverGestureRecognizer* hover = [[UIHoverGestureRecognizer alloc]
                initWithTarget:self action:@selector(cn1WindowHover:)];
        /* Hover is independent of touch and must not preempt a tap, the same
         * reasoning as the main controller's. */
        hover.cancelsTouchesInView = NO;
        hover.delaysTouchesBegan = NO;
        hover.delaysTouchesEnded = NO;
        [self.view addGestureRecognizer:hover];
        [hover release];
    }
    if (@available(macCatalyst 13.4, *)) {
        /* maximumNumberOfTouches 0 restricts this to indirect-pointer scrolling, so
         * it never competes with the touch recognizers. */
        UIPanGestureRecognizer* scroll = [[UIPanGestureRecognizer alloc]
                initWithTarget:self action:@selector(cn1WindowScroll:)];
        scroll.allowedScrollTypesMask = UIScrollTypeMaskAll;
        scroll.maximumNumberOfTouches = 0;
        scroll.cancelsTouchesInView = NO;
        scroll.delaysTouchesBegan = NO;
        scroll.delaysTouchesEnded = NO;
        [self.view addGestureRecognizer:scroll];
        [scroll release];
    }
    UIPinchGestureRecognizer* pinch = [[UIPinchGestureRecognizer alloc]
            initWithTarget:self action:@selector(cn1WindowPinch:)];
    pinch.cancelsTouchesInView = NO;
    pinch.delaysTouchesBegan = NO;
    pinch.delaysTouchesEnded = NO;
    [self.view addGestureRecognizer:pinch];
    [pinch release];

    UIRotationGestureRecognizer* rotate = [[UIRotationGestureRecognizer alloc]
            initWithTarget:self action:@selector(cn1WindowRotate:)];
    rotate.cancelsTouchesInView = NO;
    rotate.delaysTouchesBegan = NO;
    rotate.delaysTouchesEnded = NO;
    [self.view addGestureRecognizer:rotate];
    [rotate release];
}

- (void)cn1WindowHover:(UIGestureRecognizer*)recognizer {
    CGPoint p = [recognizer locationInView:self.view];
    CGFloat scale = [self cn1Scale];
    int x = (int) (p.x * scale);
    int y = (int) (p.y * scale);
    switch (recognizer.state) {
        case UIGestureRecognizerStateBegan:
            CN1MacWindowDeliverHover(self.windowId, 1, x, y);
            break;
        case UIGestureRecognizerStateChanged:
            CN1MacWindowDeliverHover(self.windowId, 3, x, y);
            break;
        case UIGestureRecognizerStateEnded:
        case UIGestureRecognizerStateCancelled:
        case UIGestureRecognizerStateFailed:
            CN1MacWindowDeliverHover(self.windowId, 2, x, y);
            break;
        default:
            break;
    }
}

- (void)cn1WindowScroll:(UIPanGestureRecognizer*)recognizer {
    if (recognizer.state != UIGestureRecognizerStateBegan
            && recognizer.state != UIGestureRecognizerStateChanged) {
        return;
    }
    CGPoint loc = [recognizer locationInView:self.view];
    CGPoint t = [recognizer translationInView:self.view];
    CGFloat scale = [self cn1Scale];
    int dx = (int) (t.x * scale);
    int dy = (int) (t.y * scale);
    if (dx != 0 || dy != 0) {
        /* Not precise and no modifiers: this is what the Catalyst path has
           always reported, and UIKit gives the recognizer neither a device
           class nor a key mask to say otherwise. */
        CN1MacWindowDeliverWheel(self.windowId, (int) (loc.x * scale),
                (int) (loc.y * scale), dx, dy, 0, 0);
        /* Reset so each callback carries an incremental delta. */
        [recognizer setTranslation:CGPointZero inView:self.view];
    }
}

- (void)cn1WindowPinch:(UIPinchGestureRecognizer*)recognizer {
    if (recognizer.state == UIGestureRecognizerStateChanged && recognizer.scale > 0) {
        CGPoint loc = [recognizer locationInView:self.view];
        CGFloat scale = [self cn1Scale];
        CN1MacWindowDeliverPinch(self.windowId, (float) recognizer.scale,
                (int) (loc.x * scale), (int) (loc.y * scale));
        /* Incremental relative to 1.0, as the main controller does it. */
        recognizer.scale = 1.0;
    }
}

- (void)cn1WindowRotate:(UIRotationGestureRecognizer*)recognizer {
    if (recognizer.state == UIGestureRecognizerStateChanged && recognizer.rotation != 0) {
        CGPoint loc = [recognizer locationInView:self.view];
        CGFloat scale = [self cn1Scale];
        CN1MacWindowDeliverRotation(self.windowId, (float) recognizer.rotation,
                (int) (loc.x * scale), (int) (loc.y * scale));
        recognizer.rotation = 0;
    }
}

/*
 * Hardware keyboard. A secondary scene is rooted at this controller rather than at
 * CodenameOne_GLViewController, so without these the window's focused component
 * never receives a key: UIKit delivers presses up the responder chain of the window
 * that has focus, and only the main controller implements them.
 */
- (void)deliverPresses:(NSSet<UIPress*>*)presses pressed:(BOOL)pressed
                 event:(UIPressesEvent*)event {
    if (@available(iOS 13.4, *)) {
        BOOL handled = NO;
        for (UIPress* press in presses) {
            UIKey* key = press.key;
            int code = key != nil ? cn1MapUIKeyToKeyCode(key) : 0;
            if (code != 0) {
                CN1MacWindowDeliverKey(self.windowId, code, pressed);
                handled = YES;
            }
        }
        if (handled) {
            return;
        }
    }
    if (pressed) {
        [super pressesBegan:presses withEvent:event];
    } else {
        [super pressesEnded:presses withEvent:event];
    }
}

/*
 * A native text editor owns the keyboard while it is up, so a press that starts
 * while one is open is forwarded untouched. UIKit inserts typed text only after
 * every responder has declined the press, so claiming one here would swallow it
 * before the focused CN1UITextField could ever see it -- the defect issue #5709
 * reports against the main controller, which deliverPresses: was copied from.
 *
 * Ownership is decided ONCE, when the press begins, and recorded per key code.
 * The end and the cancellation follow that record rather than re-reading the
 * editor's state, because the two can disagree: Display.keyPressedImpl arms the
 * key-repeat and long-press timers and only keyReleased cancels them, so a
 * release diverted to UIKit because an editor opened mid-press would leave the
 * framework repeating a key the user has let go of. Keyed by physical control
 * rather than by CN1 keycode, which is many-to-one, and everything here is on
 * the main thread, so the set needs no synchronization.
 *
 * The guard sits in each override rather than in deliverPresses: because that
 * helper flattens the three phases into a BOOL, which is right for the
 * framework delivery -- CN1MacWindowDeliverKey deliberately treats a
 * cancellation as a release so a key cannot stay latched down -- and wrong for
 * UIKit, where a cancellation forwarded as pressesEnded: tells the text-input
 * chain a key completed when it was aborted. Each phase is forwarded as itself.
 *
 * editingComponent is global rather than per-window, so an editor open in a
 * sibling Codename One window also stops this window claiming a NEW press. That
 * is deliberate: scoping it with [editingComponent isDescendantOfView:self.view]
 * reads as more precise and is worse, because the editor host is re-parented
 * across scene grants -- editStringAtImpl puts the field on the MAIN view when
 * CN1MacWindowEditingHostView() has no content view yet and
 * CN1MacWindowReattachEditor moves it later -- so the scoped test would swallow
 * the keys of the very editor it is meant to protect. A key lost to a window
 * whose sibling has an editor open is the smaller failure.
 * Peer editors, including WebKit's HTML inputs, do not set editingComponent.
 * Check the native first responder in this window as well (issue #5740).
 */
/* Split a terminal set by who owns each press, because one UIPressesEvent can
 * carry both -- a key held from before an editor opened ends in the same event
 * as one pressed after it. Routing the whole batch by an aggregate answer gives
 * the framework a release for a key it never saw pressed and costs UIKit the
 * key-up for one it did. Each press leaves by the door its beginning chose,
 * exactly as CodenameOne_GLViewController does it.
 *
 * A press whose key does not map -- a bare modifier, or anything at all before
 * iOS 13.4, where nothing could have been claimed in the first place -- was
 * never owned and passes through. Both sets are left nil when empty so the
 * common single-press case allocates nothing. */
- (void)cn1PartitionTerminal:(NSSet<UIPress*>*)presses
                       owned:(NSMutableSet**)owned
                 passthrough:(NSMutableSet**)passthrough {
    *owned = nil;
    *passthrough = nil;
    for (UIPress* press in presses) {
        NSNumber* boxed = nil;
        if (@available(iOS 13.4, *)) {
            UIKey* key = press.key;
            int code = key != nil ? cn1MapUIKeyToKeyCode(key) : 0;
            if (code != 0) {
                boxed = [NSNumber numberWithLongLong:cn1PressIdentity(press, code)];
            }
        }
        if (boxed != nil && [self.cn1FrameworkOwnedPresses containsObject:boxed]) {
            [self.cn1FrameworkOwnedPresses removeObject:boxed];
            if (*owned == nil) {
                *owned = [NSMutableSet set];
            }
            [*owned addObject:press];
        } else {
            if (*passthrough == nil) {
                *passthrough = [NSMutableSet set];
            }
            [*passthrough addObject:press];
        }
    }
}

- (void)cn1NoteOwnedPressesFrom:(NSSet<UIPress*>*)presses {
    if (@available(iOS 13.4, *)) {
        for (UIPress* press in presses) {
            UIKey* key = press.key;
            int code = key != nil ? cn1MapUIKeyToKeyCode(key) : 0;
            if (code == 0) {
                continue;
            }
            if (self.cn1FrameworkOwnedPresses == nil) {
                self.cn1FrameworkOwnedPresses = [NSMutableSet set];
            }
            [self.cn1FrameworkOwnedPresses addObject:
                    [NSNumber numberWithLongLong:cn1PressIdentity(press, code)]];
        }
    }
}

/* The port builds without ARC, so the retained set is ours to give back. */
- (void)dealloc {
    [_cn1FrameworkOwnedPresses release];
    [super dealloc];
}

- (void)pressesBegan:(NSSet<UIPress*>*)presses withEvent:(UIPressesEvent*)event {
    if (editingComponent != nil || cn1HasNativeTextInput(self.view.window)) {
        [super pressesBegan:presses withEvent:event];
        return;
    }
    [self cn1NoteOwnedPressesFrom:presses];
    [self deliverPresses:presses pressed:YES event:event];
}

- (void)pressesEnded:(NSSet<UIPress*>*)presses withEvent:(UIPressesEvent*)event {
    NSMutableSet* owned = nil;
    NSMutableSet* passthrough = nil;
    [self cn1PartitionTerminal:presses owned:&owned passthrough:&passthrough];
    if (owned.count > 0) {
        [self deliverPresses:owned pressed:NO event:event];
    }
    if (passthrough.count > 0) {
        [super pressesEnded:passthrough withEvent:event];
    }
}

- (void)pressesCancelled:(NSSet<UIPress*>*)presses withEvent:(UIPressesEvent*)event {
    NSMutableSet* owned = nil;
    NSMutableSet* passthrough = nil;
    [self cn1PartitionTerminal:presses owned:&owned passthrough:&passthrough];
    if (owned.count > 0) {
        /* Treated as a release: leaving a key latched down in the framework is
         * worse than an extra release the focused component ignores. */
        [self deliverPresses:owned pressed:NO event:event];
    }
    if (passthrough.count > 0) {
        [super pressesCancelled:passthrough withEvent:event];
    }
}

- (void)viewDidLayoutSubviews {
    [super viewDidLayoutSubviews];
    /* Pin the content view to the controller's view rather than relying on the
     * autoresizing mask. The mask distributes a resize *delta*, so a content view
     * created while the window still had zero bounds stays at zero forever -- and
     * the size query reads the content view, so the window then reports nothing. */
    if (self.content != nil) {
        self.content.frame = self.view.bounds;
    }
    CGSize size = self.view.bounds.size;
    CGFloat scale = self.view.window != nil ? self.view.window.screen.scale : 1.0;
    CN1MacWindowReportLayout(self.windowId,
            (int) (size.width * scale), (int) (size.height * scale));
}

@end

typedef struct {
    UIWindowScene* scene;
    UIWindow* window;
    CN1MacWindowController* controller;
    CN1MacWindowView* content;
    int windowId;
    /* Bumped every time the slot is taken. A block queued on the main thread
     * captures the value it saw, so a request left over from a window that was
     * disposed cannot enqueue or adopt a scene for whoever took the slot next. */
    int generation;
    int inUse;
    /* A scene request is outstanding for this slot. Set before the request is made
     * rather than when the slot reaches the pending queue: the queueing happens on
     * the main queue, so between creation returning and that block running the slot
     * looked like it had no request at all, and a show() in that gap asked for a
     * second scene. Two adoptions then raced for one window. */
    int scenePending;
    /* Identifies which request an asynchronous failure belongs to. The error handler
     * captures the value at request time, so a retry that has already replaced the
     * request makes the older failure recognisable and droppable. */
    int requestSeq;
    int pendingWidth;
    int pendingHeight;
    /* The origin asked for, in pixels, and whether one was asked for at all. The
     * creation bridge carries x and y but adoption used to hardcode (0,0), so a
     * window positioned before its first show() -- a restored layout, or an explicit
     * setWindowLocation -- opened somewhere else. Zero positionSet means "no opinion",
     * which leaves the placement to the platform. */
    int pendingX;
    int pendingY;
    int positionSet;
    /* The visibility the framework last asked for. A scene is requested
     * asynchronously, so a show()/hide() pair can both land before one exists;
     * without recording it the hide is dropped and adoption shows the window
     * anyway, leaving a native window on screen the framework no longer paints. */
    int pendingVisible;
    /* Whether the application asked for a resizable window. Recorded rather than
     * consulted only at creation, because the scene arrives later and the size
     * restrictions can only be applied once it exists. */
    int resizable;
    /* The requested minimum, in pixels, or 0 for none. Recorded for the same reason
     * as resizable: the scene does not exist when the request is made. */
    int minWidth;
    int minHeight;
    /* Whether the application asked for a decorated window. Catalyst cannot remove
     * the frame, but it can hide the title bar's title and toolbar, which is the
     * part an application replacing the chrome cares about. */
    int decorated;
    /* Whether input is allowed inside the window. Recorded for the same reason as
     * pendingVisible: a modal can block a window whose scene has not connected yet,
     * and the request would otherwise be delivered to a nil window and dropped,
     * leaving the newly connected window's native peers interactive underneath a
     * modal that is supposed to be blocking them. 1 means enabled. */
    int inputEnabled;
    /* The geometry asked for but not yet granted, in pixels, or 0 when nothing is
     * outstanding. A recycled scene reports the *previous* window's size the moment
     * it is adopted, before the new geometry request lands, and delivering that would
     * lay the window out at the wrong size -- which a capture then records. Layout
     * sizes are suppressed until one matches what was asked for. */
    int awaitingWidth;
    int awaitingHeight;
    int staleLayoutDropped;
    NSString* pendingTitle;
} CN1MacWindow;

static CN1MacWindow g_macWindows[CN1_MAC_MAX_WINDOWS];

/* Defined further down, beside the main-window helpers that first needed it. */
static void CN1MacRunOnMainSync(void (^block)(void));
extern void CN1MacWindowReattachEditor(CN1View* host);
extern void CN1MacWindowDeliverContentReady(int windowId);
/* Defined below, beside the editing host lookup. */
static int g_editingSlot;

static CN1MacWindow* slotAt(int slot) {
    if (slot < 0 || slot >= CN1_MAC_MAX_WINDOWS) {
        return NULL;
    }
    if (!g_macWindows[slot].inUse) {
        return NULL;
    }
    return &g_macWindows[slot];
}

/*
 * A layout size from UIKit, filtered against any geometry still being asked for.
 *
 * A recycled scene reports the previous window's size the instant it is adopted --
 * before the new geometry request has landed -- and delivering that lays the window
 * out at the wrong size, which a capture then records. While a request is
 * outstanding only the size that was asked for is delivered; anything else is the
 * old geometry on its way out. Once it matches, the window is free again and every
 * later layout (a user resize) passes straight through.
 */
/* Guards the pending queue and the slot table's lifecycle fields. Both are
 * touched from two threads: scene requests and deliveries run on UIKit's main
 * queue, while create and destroy are called from the Codename One event
 * dispatch thread. Without it a dispose racing a scene delivery could pop a
 * half-compacted queue, or adopt a scene into a slot as it was being cleared,
 * misassigning or orphaning a native scene.
 *
 * The event dispatch thread never blocks on the main queue while holding this,
 * so it cannot deadlock against UIKit. The …Locked helpers assume it is held. */
static pthread_mutex_t g_slotLock = PTHREAD_MUTEX_INITIALIZER;

static void CN1MacWindowReportLayout(int windowId, int width, int height) {
    int iter;
    int drop = 0;
    /* Same critical section as the writer in CN1MacWindowSetBounds: the decision to
     * drop this layout and the clearing of the request have to see one consistent
     * set of the handshake fields. */
    pthread_mutex_lock(&g_slotLock); // cn1-blocking: g_slotLock guards the Mac window slot table; holders read/write slot fields and retain, never wait
    for (iter = 0; iter < CN1_MAC_MAX_WINDOWS; iter++) {
        CN1MacWindow* w = &g_macWindows[iter];
        if (!w->inUse || w->windowId != windowId) {
            continue;
        }
        if (w->awaitingWidth > 0 && w->awaitingHeight > 0) {
            if (width != w->awaitingWidth || height != w->awaitingHeight) {
                /* Only the first differing layout is dropped -- that is the
                 * recycled scene reporting the previous window's size before the
                 * request lands. A second one is the system's settled answer, which
                 * may legitimately differ from what was asked for (an oversized
                 * window, or one the window manager constrained), and discarding it
                 * forever would leave the framework laying out at a size the window
                 * does not have. */
                if (!w->staleLayoutDropped) {
                    w->staleLayoutDropped = 1;
                    drop = 1;
                    break;
                }
            }
            w->awaitingWidth = 0;
            w->awaitingHeight = 0;
            w->staleLayoutDropped = 0;
        }
        /* Whatever the window actually ended up as, including a size the user dragged
         * it to. Without this pendingWidth/Height only ever held the last size the
         * application asked for, so setResizable(false) pinned the restrictions to
         * that and snapped a user-resized window back to it. */
        w->pendingWidth = width;
        w->pendingHeight = height;
        break;
    }
    pthread_mutex_unlock(&g_slotLock);
    if (drop) {
        return;
    }
    /* Outside the lock: this re-enters Codename One, which must never happen while
     * holding a lock the event dispatch thread can be waiting on. */
    CN1MacWindowDeliverResize(windowId, width, height);
}

/* Assumes g_slotLock is held: the table it scans is mutated by both threads. */
static int slotForSceneLocked(UIWindowScene* scene) {
    int iter;
    for (iter = 0; iter < CN1_MAC_MAX_WINDOWS; iter++) {
        if (g_macWindows[iter].inUse && g_macWindows[iter].scene == scene) {
            return iter;
        }
    }
    return -1;
}

/*
 * Slots that have asked for a scene and are still waiting for one, oldest first.
 *
 * The system hands scenes back asynchronously, so a slot cannot simply take "the
 * next arrival": open two windows in quick succession and picking the first
 * unattached slot each time would swap their identities. Scenes are delivered in
 * the order they were requested, so a FIFO matches them correctly. Only touched
 * on the main thread, where both the request and the delivery happen.
 */
static int g_pendingSlots[CN1_MAC_MAX_WINDOWS];
static int g_pendingCount;



static void pushPendingSlotLocked(int slot) {
    if (g_pendingCount < CN1_MAC_MAX_WINDOWS) {
        g_pendingSlots[g_pendingCount++] = slot;
    }
}

static int popPendingSlotLocked(void) {
    int slot;
    int iter;
    if (g_pendingCount <= 0) {
        return -1;
    }
    slot = g_pendingSlots[0];
    for (iter = 1; iter < g_pendingCount; iter++) {
        g_pendingSlots[iter - 1] = g_pendingSlots[iter];
    }
    g_pendingCount--;
    return slot;
}

/*
 * Asks the system to give a scene the supplied frame, in points. Catalyst has no
 * direct window-move or window-resize API; a geometry preference is the supported
 * way to ask, and the window manager remains free to adjust the result -- which is
 * why every caller re-reads the delivered size rather than assuming it was granted.
 * Must be called on the main thread.
 */
static void CN1MacWindowRequestGeometry(UIWindowScene* scene, CGRect frame) {
    if (scene == nil) {
        return;
    }
    if (@available(macCatalyst 16.0, *)) {
        UIWindowSceneGeometryPreferencesMac* prefs =
                [[UIWindowSceneGeometryPreferencesMac alloc] initWithSystemFrame:frame];
        [scene requestGeometryUpdateWithPreferences:prefs errorHandler:^(NSError* error) {
            NSLog(@"CN1: window geometry request failed: %@", error);
        }];
        [prefs release];
    }
}

/*
 * Gets a window to the content size Codename One asked for, and keeps it there.
 *
 * Two separate problems, and an earlier attempt at each made things worse.
 *
 * A geometry preference is a request, not an instruction. When the window manager
 * ignores one the scene keeps the size it already had -- Catalyst's 1024x768 default
 * -- and nothing asked again, so the window stayed wrong for good and the windowed
 * screenshot suite came up short of captures.
 *
 * And the preference is a *system* frame, which encloses the title bar, while what
 * has to come out right is the content area. Whether the chrome is charged against a
 * request depends on when it arrives, so the same window came back 900x700 on one run
 * and 900x684 on the next -- fine for a live application, fatal for a golden.
 *
 * So: sample twice and only act on a settled reading, then apply **one** correction,
 * capped. The cap is what makes this safe. Correcting from an unsettled reading is
 * how a 400x300 window was once driven to its 120x120 minimum and a 1000x400 window
 * overshot to 1700x400; a correction that can only ever move the frame by the width
 * of some chrome cannot do either, whatever it measures.
 */
#define CN1_GEOMETRY_CHROME_SLACK 64.0
#define CN1_GEOMETRY_ATTEMPTS 10

static CGSize CN1MacWindowContentSize(UIWindow* window) {
    /* The root view controller's view, because that is the same thing
     * viewDidLayoutSubviews reports to the framework as the window's size. */
    CN1View* rootView = window.rootViewController.view;
    return rootView != nil ? rootView.bounds.size : window.bounds.size;
}

static void CN1MacWindowSettleGeometry(int slot, int generation, UIWindowScene* scene,
        UIWindow* window, CGSize wantedContent, CGRect request, CGSize lastSample,
        int attemptsLeft);

/*
 * True while this settler still owns the window it was started for.
 *
 * A settler runs for up to a couple of seconds after the request, and a disposed
 * window's scene goes back to the recycling pool inside that window. Without this a
 * settler left over from the closed window would go on sampling -- and re-requesting
 * geometry -- against the scene now hosting a *different* window, resizing the
 * replacement out from under it.
 */
static BOOL CN1MacWindowSettlerStillOwns(int slot, int generation, UIWindowScene* scene) {
    BOOL owns = NO;
    if (slot < 0 || slot >= CN1_MAC_MAX_WINDOWS) {
        return NO;
    }
    pthread_mutex_lock(&g_slotLock); // cn1-blocking: g_slotLock guards the Mac window slot table; holders read/write slot fields and retain, never wait
    owns = g_macWindows[slot].inUse
            && g_macWindows[slot].generation == generation
            && g_macWindows[slot].scene == scene;
    pthread_mutex_unlock(&g_slotLock);
    return owns;
}

static void CN1MacWindowSettleGeometryStep(int slot, int generation,
        UIWindowScene* scene, UIWindow* window, CGSize wantedContent, CGRect request,
        CGSize lastSample, int attemptsLeft) {
    if (!CN1MacWindowSettlerStillOwns(slot, generation, scene)) {
        return;
    }
    CGSize got = CN1MacWindowContentSize(window);
    if (got.width <= 0 || got.height <= 0) {
        CN1MacWindowSettleGeometry(slot, generation, scene, window, wantedContent,
                request, got, attemptsLeft - 1);
        return;
    }
    CGFloat dw = wantedContent.width - got.width;
    CGFloat dh = wantedContent.height - got.height;
    if (fabs(dw) <= 1.0 && fabs(dh) <= 1.0) {
        return;                      /* content is what was asked for */
    }
    BOOL settled = fabs(got.width - lastSample.width) <= 1.0
            && fabs(got.height - lastSample.height) <= 1.0;
    if (!settled) {
        /* Still laying out. Look again without touching the request -- acting on a
         * reading that is still moving is what caused the two earlier regressions. */
        CN1MacWindowSettleGeometry(slot, generation, scene, window, wantedContent,
                request, got, attemptsLeft - 1);
        return;
    }
    if (fabs(dw) > CN1_GEOMETRY_CHROME_SLACK || fabs(dh) > CN1_GEOMETRY_CHROME_SLACK) {
        /* Nowhere near: the request was ignored rather than adjusted for chrome. Ask
         * again for exactly the same frame -- never a computed one, which could not
         * be trusted at this distance. */
        CN1MacWindowRequestGeometry(scene, request);
        CN1MacWindowSettleGeometry(slot, generation, scene, window, wantedContent,
                request, got, attemptsLeft - 1);
        return;
    }
    /* Chrome-sized shortfall on a settled window: correct once, by that much. */
    CGRect next = CGRectMake(request.origin.x, request.origin.y,
            request.size.width + dw, request.size.height + dh);
    CN1MacWindowRequestGeometry(scene, next);
    CN1MacWindowSettleGeometry(slot, generation, scene, window, wantedContent, next,
            got, attemptsLeft - 1);
}

static void CN1MacWindowSettleGeometry(int slot, int generation, UIWindowScene* scene,
        UIWindow* window, CGSize wantedContent, CGRect request, CGSize lastSample,
        int attemptsLeft) {
    if (scene == nil || window == nil || attemptsLeft <= 0) {
        return;
    }
    /* Retained across the delay: this port builds without ARC, and a disconnect can
     * release either of these while the check is queued. */
    UIWindowScene* heldScene = [scene retain];
    UIWindow* heldWindow = [window retain];
    dispatch_after(dispatch_time(DISPATCH_TIME_NOW, (int64_t) (0.25 * NSEC_PER_SEC)),
            dispatch_get_main_queue(), ^{
        CN1MacWindowSettleGeometryStep(slot, generation, heldScene, heldWindow,
                wantedContent, request, lastSample, attemptsLeft);
        [heldWindow release];
        [heldScene release];
    });
}

static void dropPendingSlotLocked(int slot) {
    int read;
    int write = 0;
    for (read = 0; read < g_pendingCount; read++) {
        if (g_pendingSlots[read] != slot) {
            g_pendingSlots[write++] = g_pendingSlots[read];
        }
    }
    g_pendingCount = write;
}

/*
 * Identity carried on an activation request so the scene that answers it can be
 * matched to the window that asked, instead of to the oldest outstanding request.
 *
 * The FIFO this used to rely on assumes UIKit connects scenes in request order, which
 * it does not promise: two windows opened together could be handed each other's scene
 * and with it each other's title, geometry, content and lifecycle events. The token is
 * the request's slot and its generation, so a request left over from a disposed window
 * is recognised as stale rather than matched to whoever holds the slot now.
 */
/* No token of ours on the connection: the request queue decides, as it always did. */
#define CN1_MAC_SLOT_NO_TOKEN (-1)
/* Our token, for a window that has since gone. The scene belongs to nobody. */
#define CN1_MAC_SLOT_STALE (-2)

static NSString* const CN1_MAC_WINDOW_ACTIVITY = @"com.codenameone.window.activation";
static NSString* const CN1_MAC_WINDOW_SLOT_KEY = @"cn1WindowSlot";
static NSString* const CN1_MAC_WINDOW_GENERATION_KEY = @"cn1WindowGeneration";

/* Caller owns the result. */
static NSUserActivity* CN1MacWindowRequestActivity(int slot, int generation) {
    NSUserActivity* activity =
            [[NSUserActivity alloc] initWithActivityType:CN1_MAC_WINDOW_ACTIVITY];
    activity.userInfo = @{ CN1_MAC_WINDOW_SLOT_KEY : @(slot),
                           CN1_MAC_WINDOW_GENERATION_KEY : @(generation) };
    return activity;
}

/*
 * The slot a connecting scene was requested for, or -1 when it carries no token of
 * ours -- a scene the system created on its own, or a system that did not deliver the
 * activity back. The caller then falls back to the request queue, which is what this
 * always did.
 */
static int CN1MacWindowSlotForActivities(NSSet<NSUserActivity*>* activities) {
    BOOL stale = NO;
    if (activities == nil) {
        return CN1_MAC_SLOT_NO_TOKEN;
    }
    for (NSUserActivity* activity in activities) {
        if (![activity.activityType isEqualToString:CN1_MAC_WINDOW_ACTIVITY]) {
            continue;
        }
        NSNumber* slot = activity.userInfo[CN1_MAC_WINDOW_SLOT_KEY];
        NSNumber* generation = activity.userInfo[CN1_MAC_WINDOW_GENERATION_KEY];
        if (slot == nil || generation == nil) {
            continue;
        }
        int s = [slot intValue];
        int g = [generation intValue];
        if (s < 0 || s >= CN1_MAC_MAX_WINDOWS) {
            continue;
        }
        /* Ours, but the window that asked has been disposed -- and the slot may belong
         * to another window now, so this scene is not for it either. Reported as stale
         * rather than as no token at all: falling back to the queue would hand this
         * scene to an unrelated pending window, and with an empty queue the delegate
         * would install a second copy of the application's main root into it. */
        if (!g_macWindows[s].inUse || g_macWindows[s].generation != g) {
            stale = YES;
            continue;
        }
        return s;
    }
    return stale ? CN1_MAC_SLOT_STALE : CN1_MAC_SLOT_NO_TOKEN;
}

static BOOL isPendingSlotLocked(int slot) {
    int iter;
    for (iter = 0; iter < g_pendingCount; iter++) {
        if (g_pendingSlots[iter] == slot) {
            return YES;
        }
    }
    return NO;
}

/*
 * A scene activation the system refused. The slot was queued before the request and
 * scenes are matched to queued slots in arrival order, so leaving a failed slot in
 * the queue hands the *next* window's scene to this one -- and that window then waits
 * for a scene that has already been consumed. Dropping the slot keeps the queue
 * aligned with the requests still outstanding.
 *
 * The framework is told the activation failed, which is not the same as reporting a
 * minimize: the minimize path keeps a modal window's registration on purpose, so a
 * modal that never appeared would go on blocking input to every other window while
 * showModal() waited for it. It is not a close either -- the window stays registered
 * so a later show() can ask for a scene again, where a close would dispose the
 * application's window object.
 */
static void CN1MacWindowActivationFailed(int slot, int generation, int requestSeq) {
    int windowId;
    CN1MacWindow* w;
    pthread_mutex_lock(&g_slotLock); // cn1-blocking: g_slotLock guards the Mac window slot table; holders read/write slot fields and retain, never wait
    w = slotAt(slot);
    if (w != NULL && w->generation == generation && w->requestSeq != requestSeq) {
        /* A later request has replaced the one that failed. It owns the slot now, and
         * applying this failure would take down a window that request may be about to
         * bring up. Captured with the request rather than read here, because the
         * replacement can be started before this handler runs. */
        pthread_mutex_unlock(&g_slotLock);
        return;
    }
    if (w == NULL || w->generation != generation) {
        /* The window was disposed and the slot handed to another one before this
         * arrived. The failure belongs to a window that no longer exists, and
         * applying it here would drop the *replacement's* pending request and report
         * the replacement hidden -- the same corruption this function exists to
         * prevent, one window along. */
        pthread_mutex_unlock(&g_slotLock);
        return;
    }
    dropPendingSlotLocked(slot);
    windowId = w->windowId;
    /* Otherwise a scene adopted later would map a window the framework has been
     * told is down. */
    w->pendingVisible = 0;
    /* No request outstanding any more, so a later show() may ask again. */
    w->scenePending = 0;
    pthread_mutex_unlock(&g_slotLock);
    /* The token travels with the failure so the Java side can tell whether a retry has
     * replaced this request in the window between here and the event dispatch thread
     * running the notification. Sampling it over there instead would sample the retry. */
    CN1MacWindowDeliverActivationFailed(windowId, requestSeq);
}

/*
 * Scenes that a closed window gave back, kept alive for the next one.
 *
 * A scene session is not a cheap object and the system does not hand them out on
 * demand: asking for one while a previous destruction is still in flight fails with
 * "scene invalidated before create completion", and the window that asked is then
 * left with no scene at all. Closing one window and opening another is completely
 * ordinary, so recycling is the only way that sequence can be reliable. Only touched
 * on the main thread.
 */
static UIWindowScene* g_freeScenes[CN1_MAC_MAX_WINDOWS];
static int g_freeSceneCount;

static UIWindowScene* takeFreeScene(void) {
    if (g_freeSceneCount <= 0) {
        return NULL;
    }
    return g_freeScenes[--g_freeSceneCount];
}

int CN1MacWindowCreate(int windowId, NSString* title, int x, int y, int width, int height,
        BOOL decorated, BOOL resizable, BOOL positionSet) {
    int slot = -1;
    int iter;
    for (iter = 0; iter < CN1_MAC_MAX_WINDOWS; iter++) {
        if (!g_macWindows[iter].inUse) {
            slot = iter;
            break;
        }
    }
    if (slot < 0) {
        return -1;
    }
    {
        int generation = g_macWindows[slot].generation + 1;
        memset(&g_macWindows[slot], 0, sizeof(CN1MacWindow));
        g_macWindows[slot].generation = generation;
    }
    g_macWindows[slot].inUse = 1;
    g_macWindows[slot].windowId = windowId;
    g_macWindows[slot].pendingWidth = width;
    g_macWindows[slot].pendingHeight = height;
    g_macWindows[slot].pendingX = x;
    g_macWindows[slot].pendingY = y;
    /* Carried through rather than inferred from the coordinates: a window explicitly
     * placed at 0,0 is placed, and guessing from the numbers made it look unplaced so
     * the window server put it wherever it liked. */
    g_macWindows[slot].positionSet = positionSet ? 1 : 0;
    g_macWindows[slot].pendingTitle = [title retain];
    g_macWindows[slot].resizable = resizable ? 1 : 0;
    g_macWindows[slot].decorated = decorated ? 1 : 0;
    /* Set explicitly because the slot was just memset to zero, and zero here would
     * mean "input disabled" -- every new window would come up inert. */
    g_macWindows[slot].inputEnabled = 1;
    /* Before this function returns, not inside the block below: the block runs on the
     * main queue, and a show() in the gap saw a slot with no scene and nothing pending
     * and asked for a second one. */
    g_macWindows[slot].scenePending = 1;
    g_macWindows[slot].requestSeq++;

    const int generation = g_macWindows[slot].generation;
    const int requestSeq = g_macWindows[slot].requestSeq;
    dispatch_async(dispatch_get_main_queue(), ^{
        pthread_mutex_lock(&g_slotLock); // cn1-blocking: g_slotLock guards the Mac window slot table; holders read/write slot fields and retain, never wait
        if (!g_macWindows[slot].inUse || g_macWindows[slot].generation != generation) {
            /* The window was disposed before this ran; the slot may already belong to
             * another one, and requesting a scene for it would leave an orphan. */
            pthread_mutex_unlock(&g_slotLock);
            return;
        }
        UIWindowScene* recycled = takeFreeScene();
        if (recycled != nil) {
            /* Adopt it straight away rather than going through the pending queue:
             * there is no asynchronous delivery to wait for. */
            pushPendingSlotLocked(slot);
            pthread_mutex_unlock(&g_slotLock);
            CN1MacWindowSceneConnected(recycled);
            [recycled release];
            return;
        }
        // Enqueue and request on the same main-thread turn, so the queue order is
        // exactly the request order the system will deliver scenes in.
        pushPendingSlotLocked(slot);
        pthread_mutex_unlock(&g_slotLock);
        if (@available(macCatalyst 13.0, *)) {
            UISceneActivationRequestOptions* options =
                    [[UISceneActivationRequestOptions alloc] init];
            options.requestingScene = [UIApplication sharedApplication].connectedScenes.anyObject;
            NSUserActivity* identity = CN1MacWindowRequestActivity(slot, generation);
            [[UIApplication sharedApplication] requestSceneSessionActivation:nil
                                                                userActivity:identity
                                                                     options:options
                                                                errorHandler:^(NSError* error) {
                NSLog(@"CN1: window scene activation failed: %@", error);
                CN1MacWindowActivationFailed(slot, generation, requestSeq);
            }];
            [identity release];
            [options release];
        }
    });
    return slot;
}

/*
 * Adopts a newly connected scene into the slot that asked for it. Called from the
 * scene delegate, which is the only place a scene object becomes available.
 */
BOOL CN1MacWindowAdoptScene(UIWindowScene* scene, NSSet<NSUserActivity*>* activities) {
    BOOL claimed;
    int requested;
    pthread_mutex_lock(&g_slotLock); // cn1-blocking: g_slotLock guards the Mac window slot table; holders read/write slot fields and retain, never wait
    // The slot this scene was actually requested for, when the system handed our token
    // back. NO_TOKEN means it did not, and the request queue decides instead -- which
    // is what this always did.
    requested = CN1MacWindowSlotForActivities(activities);
    if (requested == CN1_MAC_SLOT_STALE) {
        /* Ours, for a window that no longer exists. Claimed so the delegate does not
         * treat it as the application's own scene and install a second main root into
         * it, and parked rather than dropped, for the same reason a scene whose slot
         * has gone is parked below: it is a live scene and the system will not hand
         * out unlimited numbers of them. */
        if (scene != nil && g_freeSceneCount < CN1_MAC_MAX_WINDOWS) {
            scene.title = @"";
            g_freeScenes[g_freeSceneCount++] = [scene retain];
        }
        pthread_mutex_unlock(&g_slotLock);
        return YES;
    }
    // Nothing is waiting, or this scene was already adopted: it belongs to the
    // application's main form.
    claimed = (requested >= 0 || g_pendingCount > 0) && slotForSceneLocked(scene) < 0;
    pthread_mutex_unlock(&g_slotLock);
    if (!claimed) {
        return NO;
    }
    CN1MacWindowSceneConnectedFor(scene, requested);
    return YES;
}

/*
 * The window a scene belongs to, or -1 for the application's main scene. Lets the
 * scene delegate route activation and disconnection without knowing about slots.
 */
int CN1MacWindowIdForScene(UIWindowScene* scene) {
    int windowId;
    pthread_mutex_lock(&g_slotLock); // cn1-blocking: g_slotLock guards the Mac window slot table; holders read/write slot fields and retain, never wait
    {
        int slot = slotForSceneLocked(scene);
        windowId = slot < 0 ? -1 : g_macWindows[slot].windowId;
    }
    pthread_mutex_unlock(&g_slotLock);
    return windowId;
}

/*
 * The user closed the window with the native close control.
 *
 * Reported as a close that has already happened, not as a request. UIKit hands the
 * disconnect over after the scene is gone, so there is nothing left to veto: asking
 * would let DO_NOTHING_ON_CLOSE leave a registered window painting into a surface
 * that no longer exists, and HIDE_ON_CLOSE keep a window with no scene to show
 * again. An application that needs to intervene closes the window itself, which is
 * a request and is vetoable.
 */
void CN1MacWindowSceneDisconnected(UIWindowScene* scene) {
    /* Locked against CN1MacWindowDestroy, which snapshots this same slot and
     * clears it. Unsynchronized, the two interleaved badly in both directions:
     * teardown could snapshot w->scene after this released it but before it was
     * nilled, and then message or release a deallocated scene, or this could read
     * w->windowId after teardown had zeroed the slot and report the close under a
     * window id that no longer meant anything. */
    UIWindowScene* dead = nil;
    int windowId = -1;
    pthread_mutex_lock(&g_slotLock); // cn1-blocking: g_slotLock guards the Mac window slot table; holders read/write slot fields and retain, never wait
    {
        int slot = slotForSceneLocked(scene);
        if (slot >= 0) {
            CN1MacWindow* w = &g_macWindows[slot];
            /* The scene is gone, so it must not be recycled or presented into. */
            dead = w->scene;
            w->scene = nil;
            windowId = w->windowId;
        }
    }
    pthread_mutex_unlock(&g_slotLock);
    /* Both outside the lock: -release can run arbitrary teardown, and delivering
     * the close re-enters Codename One, which must never happen while holding a
     * lock the event dispatch thread can be waiting on. */
    [dead release];
    if (windowId >= 0) {
        CN1MacWindowDeliverClosed(windowId);
    }
}

void CN1MacWindowSceneConnected(UIWindowScene* scene) {
    CN1MacWindowSceneConnectedFor(scene, -1);
}

/*
 * Adopts a scene into the window it was requested for.
 *
 * `requested` is the slot the arriving scene's own token names, or -1 when it carries
 * none -- a scene the system produced without one, or a system that did not hand the
 * activity back. Only then does the request queue decide, which is what this did for
 * every scene before the token existed.
 */
void CN1MacWindowSceneConnectedFor(UIWindowScene* scene, int requested) {
    int contentReadyWindowId = -1;
    int slot;
    CN1MacWindow* w;
    pthread_mutex_lock(&g_slotLock); // cn1-blocking: g_slotLock guards the Mac window slot table; holders read/write slot fields and retain, never wait
    if (requested >= 0) {
        slot = requested;
        /* Its queue entry is spent either way; leaving it would hand the next scene
         * to a window that already has one. */
        dropPendingSlotLocked(slot);
    } else {
        slot = popPendingSlotLocked();
    }
    if (slot < 0 || !g_macWindows[slot].inUse) {
        /* The window this scene was requested for is already gone. Park the scene
         * rather than dropping it on the floor: it is a live native scene, and
         * leaking one per raced dispose eventually exhausts what the system will
         * hand out. */
        if (scene != nil && g_freeSceneCount < CN1_MAC_MAX_WINDOWS) {
            scene.title = @"";
            g_freeScenes[g_freeSceneCount++] = [scene retain];
        }
        pthread_mutex_unlock(&g_slotLock);
        return;
    }
    w = &g_macWindows[slot];
    /* The request this scene answers is done. A later show() may ask again if the
     * window is closed and reopened. */
    w->scenePending = 0;
    w->scene = [scene retain];
    /* Held across the rest of the adoption so a dispose cannot clear the slot
     * from under it. Only UIKit calls follow -- nothing re-enters Codename One --
     * so this cannot deadlock against the event dispatch thread. */

    /* A slot can be adopted more than once. A close that a modal blocks is put
     * back through CN1MacWindowReopen, and disconnection releases only the scene:
     * the window, controller and view built for the previous scene are still
     * here. Overwriting the three pointers below without releasing them leaks an
     * entire native window and view hierarchy on every blocked close. Nothing in
     * this file implements dealloc, so none of these releases re-enters Codename
     * One and they are safe under the lock. */
    if (w->window != nil || w->controller != nil || w->content != nil) {
        UIWindow* staleWindow = w->window;
        CN1MacWindowController* staleController = w->controller;
        CN1MacWindowView* staleContent = w->content;
        w->window = nil;
        w->controller = nil;
        w->content = nil;
        [staleContent removeFromSuperview];
        staleWindow.rootViewController = nil;
        staleWindow.hidden = YES;
        [staleContent release];
        [staleController release];
        [staleWindow release];
    }

    w->window = [[UIWindow alloc] initWithWindowScene:scene];
    w->controller = [[CN1MacWindowController alloc] init];
    w->controller.windowId = w->windowId;

    w->content = [[CN1MacWindowView alloc] initWithFrame:w->window.bounds];
    w->content.windowId = w->windowId;
    w->content.autoresizingMask = UIViewAutoresizingFlexibleWidth | UIViewAutoresizingFlexibleHeight;
    w->controller.view.backgroundColor = [UIColor blackColor];
    [w->controller.view addSubview:w->content];
    w->controller.content = w->content;
    /* After the view exists, since every recognizer attaches to it. */
    [w->controller cn1InstallWindowRecognizers];
    CN1MacWindowApplyDecoration(scene, w->decorated);

    w->window.rootViewController = w->controller;
    /* An editor that had to start before this scene existed went to the main view;
     * now that there is a content view for the window it was meant for, move it.
     * Peers created in that same window get the same treatment. */
    if (g_editingSlot == slot) {
        CN1MacWindowReattachEditor(w->content);
    }
    contentReadyWindowId = w->windowId;
    /* As with visibility: honour the input state last asked for. A window opened
     * while an application modal is already up has its blocking requested before the
     * scene exists, and without this the peers inside it stayed interactive. */
    w->window.userInteractionEnabled = w->inputEnabled ? YES : NO;
    /* Honour the visibility last asked for rather than always showing: a window
     * hidden before its scene arrived must not appear now. */
    if (w->pendingVisible) {
        [w->window makeKeyAndVisible];
    } else {
        w->window.hidden = YES;
    }

    if (w->pendingTitle != nil) {
        scene.title = w->pendingTitle;
    }
    if (w->pendingWidth > 0 && w->pendingHeight > 0) {
        /* Ask for the size the window was created with. Without this the system
         * hands the scene whatever size it feels like -- in practice the main
         * scene's size -- and the Codename One window then lays out into a raster
         * that does not match what was requested. Codename One geometry is in
         * pixels and UIKit's is in points, hence the divide by the screen scale.
         * The restrictions have to be relaxed first, because the system clamps the
         * requested frame against them and the default minimum is larger than a
         * small window. They are lowered rather than pinned to the requested size,
         * so the window stays resizable by hand afterwards. */
        CGFloat scale = w->window.screen != nil ? w->window.screen.scale : 1.0;
        CGFloat pointWidth = w->pendingWidth / scale;
        CGFloat pointHeight = w->pendingHeight / scale;
        /* Until this lands, a layout report is the old geometry -- see
         * CN1MacWindowReportLayout. */
        w->awaitingWidth = w->pendingWidth;
        w->awaitingHeight = w->pendingHeight;
        w->staleLayoutDropped = 0;
        if (scene.sizeRestrictions != nil) {
            if (w->resizable) {
                CGFloat minW = w->minWidth > 0 ? w->minWidth / scale : MIN(pointWidth, 120);
                CGFloat minH = w->minHeight > 0 ? w->minHeight / scale : MIN(pointHeight, 120);
                scene.sizeRestrictions.minimumSize = CGSizeMake(minW, minH);
                scene.sizeRestrictions.maximumSize = CGSizeMake(CGFLOAT_MAX, CGFLOAT_MAX);
            } else {
                /* Pinned both ways, which is how Catalyst expresses a fixed size.
                 * The flag reached creation and was then dropped, so a window the
                 * framework reported as non-resizable could still be dragged out of
                 * shape by the user. */
                scene.sizeRestrictions.minimumSize = CGSizeMake(pointWidth, pointHeight);
                scene.sizeRestrictions.maximumSize = CGSizeMake(pointWidth, pointHeight);
            }
        }
        /* The requested origin, when one was asked for. Hardcoding (0,0) here threw
         * away an explicitly positioned or restored window's placement. */
        CGFloat pointX = w->positionSet ? w->pendingX / scale : 0;
        CGFloat pointY = w->positionSet ? w->pendingY / scale : 0;
        CGRect wantedFrame = CGRectMake(pointX, pointY, pointWidth, pointHeight);
        CN1MacWindowRequestGeometry(scene, wantedFrame);
        CN1MacWindowSettleGeometry(slot, w->generation, scene, w->window,
                CGSizeMake(pointWidth, pointHeight), wantedFrame,
                CGSizeMake(-1, -1), CN1_GEOMETRY_ATTEMPTS);
    }
    pthread_mutex_unlock(&g_slotLock);
    /* Outside the lock, and it re-enters Codename One. Peers created before this
     * scene existed were left on the main surface; the framework walks the window's
     * tree and re-attaches them now that there is somewhere to put them. Driving it
     * from the component tree rather than from a native queue means there is no
     * retained view to purge when a peer or its window goes away, no fixed table to
     * overflow, and no stale entry to reattach into a recycled slot. */
    if (contentReadyWindowId >= 0) {
        CN1MacWindowDeliverContentReady(contentReadyWindowId);
    }
}

void CN1MacWindowDestroy(int slot) {
    CN1MacWindow* w = slotAt(slot);
    if (w == NULL) {
        return;
    }
    /* The whole teardown is one critical section: removing the slot from the
     * pending queue, taking ownership of the native objects and clearing the slot
     * have to be indivisible against a scene delivery arriving on the main queue,
     * which pops that same queue and adopts into that same slot. Splitting them
     * let a delivery adopt a scene into a slot that was half cleared. */
    pthread_mutex_lock(&g_slotLock); // cn1-blocking: g_slotLock guards the Mac window slot table; holders read/write slot fields and retain, never wait
    dropPendingSlotLocked(slot);
    UIWindowScene* scene = w->scene;
    UIWindow* window = w->window;
    CN1MacWindowController* controller = w->controller;
    CN1MacWindowView* content = w->content;
    NSString* title = w->pendingTitle;
    /* Bumped across the clear, so a request still queued for this window sees a
     * different generation and does nothing. */
    int generation = w->generation + 1;
    memset(w, 0, sizeof(CN1MacWindow));
    w->generation = generation;
    pthread_mutex_unlock(&g_slotLock);

    dispatch_async(dispatch_get_main_queue(), ^{
        if (window != nil) {
            window.hidden = YES;
            window.rootViewController = nil;
        }
        if (scene != nil && g_freeSceneCount < CN1_MAC_MAX_WINDOWS) {
            /* Park the scene instead of destroying it -- see g_freeScenes. Its
             * ownership moves from the slot to the pool, so it is deliberately not
             * released here. */
            scene.title = @"";
            g_freeScenes[g_freeSceneCount++] = scene;
        } else if (scene != nil) {
            UISceneDestructionRequestOptions* opts =
                    [[UISceneDestructionRequestOptions alloc] init];
            [[UIApplication sharedApplication] requestSceneSessionDestruction:scene.session
                                                                      options:opts
                                                                 errorHandler:nil];
            [opts release];
            [scene release];
        }
        /* No ARC in this port: everything retained above is released here, after
         * UIKit has finished with it on the main thread. */
        [content release];
        [controller release];
        [window release];
        [title release];
    });
}

/*
 * Asks the system for a scene again after one was disconnected without the app
 * getting a say. Reuses the slot, so the framework's peer and raster stay valid.
 */
BOOL CN1MacWindowReopen(int slot) {
    CN1MacWindow* w = slotAt(slot);
    if (w == NULL || w->scene != nil) {
        return NO;
    }
    /* Under the lock for the same reason as the other pending state: adoption
     * reads this field while holding it. */
    pthread_mutex_lock(&g_slotLock); // cn1-blocking: g_slotLock guards the Mac window slot table; holders read/write slot fields and retain, never wait
    w->pendingVisible = 1;
    /* Marked in flight here for the same reason creation does it. */
    w->scenePending = 1;
    w->requestSeq++;
    pthread_mutex_unlock(&g_slotLock);
    const int generation = w->generation;
    const int requestSeq = w->requestSeq;
    dispatch_async(dispatch_get_main_queue(), ^{
        pthread_mutex_lock(&g_slotLock); // cn1-blocking: g_slotLock guards the Mac window slot table; holders read/write slot fields and retain, never wait
        if (!g_macWindows[slot].inUse || g_macWindows[slot].generation != generation) {
            pthread_mutex_unlock(&g_slotLock);
            return;
        }
        UIWindowScene* recycled = takeFreeScene();
        pushPendingSlotLocked(slot);
        pthread_mutex_unlock(&g_slotLock);
        if (recycled != nil) {
            CN1MacWindowSceneConnected(recycled);
            [recycled release];
            return;
        }
        if (@available(macCatalyst 13.0, *)) {
            UISceneActivationRequestOptions* options =
                    [[UISceneActivationRequestOptions alloc] init];
            options.requestingScene = [UIApplication sharedApplication].connectedScenes.anyObject;
            NSUserActivity* identity = CN1MacWindowRequestActivity(slot, generation);
            [[UIApplication sharedApplication] requestSceneSessionActivation:nil
                                                                userActivity:identity
                                                                     options:options
                                                                errorHandler:^(NSError* error) {
                NSLog(@"CN1: window scene reopen failed: %@", error);
                CN1MacWindowActivationFailed(slot, generation, requestSeq);
            }];
            [identity release];
            [options release];
        }
    });
    return YES;
}

void CN1MacWindowSetInputEnabled(int slot, BOOL enabled) {
    CN1MacWindow* w = slotAt(slot);
    if (w == NULL) {
        return;
    }
    UIWindow* window;
    /* Recorded before it is applied, so a request that arrives before the scene
     * exists is honoured at adoption instead of being delivered to a nil window --
     * and recorded under the slot lock, because CN1MacWindowSceneConnected reads
     * this field and installs the window while holding it. Unsynchronized, adoption
     * could enable the hierarchy from the value this call is in the middle of
     * replacing while this call sees a nil window and returns, leaving the peers
     * interactive underneath the modal. */
    pthread_mutex_lock(&g_slotLock); // cn1-blocking: g_slotLock guards the Mac window slot table; holders read/write slot fields and retain, never wait
    w->inputEnabled = enabled ? 1 : 0;
    window = [w->window retain];
    pthread_mutex_unlock(&g_slotLock);
    if (window == nil) {
        return;
    }
    dispatch_async(dispatch_get_main_queue(), ^{
        /* Covers every touch inside the window while a modal blocks it. The scene's
         * own title bar is AppKit chrome the app does not own, so its close button
         * stays live -- see the note on CN1MacWindowSceneDisconnected. */
        window.userInteractionEnabled = enabled;
        [window release];
    });
}

/*
 * Displays being attached, removed or reconfigured. UIScreen posts all three, and
 * the app has no other way to learn about them, so a Codename One monitor listener
 * depends entirely on these.
 */
@interface CN1MacScreenWatch : NSObject
@end

@implementation CN1MacScreenWatch
- (void)screensChanged:(NSNotification*)note {
    CN1MacWindowDeliverMonitorsChanged();
}
@end

static CN1MacScreenWatch* g_screenWatch;

void CN1MacWindowWatchScreens(void) {
    if (g_screenWatch != nil) {
        return;
    }
    g_screenWatch = [[CN1MacScreenWatch alloc] init];
    NSNotificationCenter* nc = [NSNotificationCenter defaultCenter];
    [nc addObserver:g_screenWatch selector:@selector(screensChanged:)
               name:UIScreenDidConnectNotification object:nil];
    [nc addObserver:g_screenWatch selector:@selector(screensChanged:)
               name:UIScreenDidDisconnectNotification object:nil];
    [nc addObserver:g_screenWatch selector:@selector(screensChanged:)
               name:UIScreenModeDidChangeNotification object:nil];
}

int CN1MacWindowRequestSeq(int slot) {
    int seq = 0;
    CN1MacWindow* w;
    pthread_mutex_lock(&g_slotLock); // cn1-blocking: g_slotLock guards the Mac window slot table; holders read/write slot fields and retain, never wait
    w = slotAt(slot);
    if (w != NULL) {
        seq = w->requestSeq;
    }
    pthread_mutex_unlock(&g_slotLock);
    return seq;
}

void CN1MacWindowShow(int slot, BOOL visible) {
    CN1MacWindow* w = slotAt(slot);
    if (w == NULL) {
        return;
    }
    UIWindow* window;
    /* Recorded whether or not a scene exists yet, so adoption can honour it, and
     * under the slot lock for the same reason as the input state: adoption reads
     * pendingVisible while holding it. */
    BOOL needsScene;
    pthread_mutex_lock(&g_slotLock); // cn1-blocking: g_slotLock guards the Mac window slot table; holders read/write slot fields and retain, never wait
    w->pendingVisible = visible ? 1 : 0;
    window = [w->window retain];
    /* An earlier activation was refused, so this window has no scene and none is on
     * the way. Without asking again, showing it would only set pendingVisible on a
     * window that can never appear, while the framework painted it as visible. The
     * pending-queue test is what keeps this from firing during a normal first show,
     * where the scene is simply still in flight. */
    needsScene = visible && w->scene == nil && !w->scenePending
            && !isPendingSlotLocked(slot);
    pthread_mutex_unlock(&g_slotLock);
    if (needsScene) {
        [window release];
        CN1MacWindowReopen(slot);
        return;
    }
    dispatch_async(dispatch_get_main_queue(), ^{
        if (window != nil) {
            window.hidden = visible ? NO : YES;
            if (visible) {
                [window makeKeyAndVisible];
            }
        }
        [window release];
    });
}

void CN1MacWindowSetTitle(int slot, NSString* title) {
    CN1MacWindow* w = slotAt(slot);
    if (w == NULL) {
        return;
    }
    NSString* retained = [title retain];
    NSString* old;
    NSString* forBlock;
    UIWindowScene* scene;
    /* Swapped under the slot lock. This runs on the event dispatch thread while
     * CN1MacWindowSceneConnected can be adopting the same slot on UIKit's main
     * queue, and adoption reads pendingTitle under this lock. Unsynchronized, a
     * title change could release the very string adoption was about to assign --
     * this file builds without ARC, so that is a use after free rather than a
     * missed update. */
    pthread_mutex_lock(&g_slotLock); // cn1-blocking: g_slotLock guards the Mac window slot table; holders read/write slot fields and retain, never wait
    old = w->pendingTitle;
    w->pendingTitle = retained;
    scene = w->scene;
    /* An extra reference for the block: the slot's reference belongs to the slot,
     * and a later setTitle can replace and release it before the block runs. The
     * scene needs the same treatment -- CN1MacWindowSceneDisconnected can clear and
     * release it between this snapshot and the block, and the block would then
     * message a deallocated UIWindowScene. */
    forBlock = [retained retain];
    scene = [scene retain];
    pthread_mutex_unlock(&g_slotLock);
    /* Released outside the lock, because -release can run arbitrary teardown. */
    [old release];
    dispatch_async(dispatch_get_main_queue(), ^{
        if (scene != nil) {
            scene.title = forBlock == nil ? @"" : forBlock;
        }
        [forBlock release];
        [scene release];
    });
}

void CN1MacWindowSetBounds(int slot, int x, int y, int width, int height) {
    CN1MacWindow* w = slotAt(slot);
    if (w == NULL) {
        return;
    }
    /* The five geometry handshake fields move together and are read by
     * CN1MacWindowReportLayout on UIKit's main thread. Updated unlocked, a layout
     * callback landing mid-update could accept a recycled scene's old size, or clear
     * a request that had only half arrived -- either way the framework lays out at
     * dimensions the native window does not have. */
    UIWindowScene* scene;
    UIWindow* window;
    pthread_mutex_lock(&g_slotLock); // cn1-blocking: g_slotLock guards the Mac window slot table; holders read/write slot fields and retain, never wait
    w->pendingWidth = width;
    w->pendingHeight = height;
    /* The origin too, and the fact that one was given. Scene activation is
     * asynchronous, so a move made straight after show() usually finds no scene at
     * all: only the size was recorded, the request went to a nil scene and was
     * dropped, and adoption then placed the window at the origin it was created with.
     * Recording it here means adoption applies the move when the scene arrives. */
    w->pendingX = x;
    w->pendingY = y;
    w->positionSet = 1;
    w->awaitingWidth = width;
    w->awaitingHeight = height;
    w->staleLayoutDropped = 0;
    /* Retained for the block: a native disconnection can clear and release the
     * scene between this snapshot and the block running on the main queue, and the
     * block would then message a deallocated object. */
    scene = [w->scene retain];
    window = [w->window retain];
    pthread_mutex_unlock(&g_slotLock);
    dispatch_async(dispatch_get_main_queue(), ^{
        /* Codename One geometry is in pixels, UIKit's is in points. */
        CGFloat scale = (window != nil && window.screen != nil) ? window.screen.scale : 1.0;
        // Deliberately a single request. setBounds is defined in native coordinates
        // including chrome, so the system frame *is* what was asked for -- converging
        // on a content size here would silently redefine the API.
        CN1MacWindowRequestGeometry(scene,
                CGRectMake(x / scale, y / scale, width / scale, height / scale));
        [scene release];
        [window release];
    });
}

void CN1MacWindowGetBounds(int slot, int* out) {
    CN1MacWindow* w = slotAt(slot);
    UIWindow* window;
    int pendingBounds[4];
    if (w == NULL || out == NULL) {
        return;
    }
    /* Snapshotted and retained under the lock, then read on the main queue. This
     * runs on the event dispatch thread while CN1MacWindowSceneConnected can be
     * replacing and releasing this very window under the lock, and UIKit geometry
     * must not be read off the main thread anyway. */
    pthread_mutex_lock(&g_slotLock); // cn1-blocking: g_slotLock guards the Mac window slot table; holders read/write slot fields and retain, never wait
    window = [w->window retain];
    /* Copied under the same lock rather than read afterwards. These are the fallback
     * answer when no scene has connected yet, and CN1MacWindowReportLayout updates
     * pendingWidth and pendingHeight under this lock from UIKit's main queue -- so
     * reading them unlocked could return a rectangle mixing an old origin with a new
     * size, which setWindowSize() then feeds straight back to the platform. */
    pendingBounds[0] = w->pendingX;
    pendingBounds[1] = w->pendingY;
    pendingBounds[2] = w->pendingWidth;
    pendingBounds[3] = w->pendingHeight;
    pthread_mutex_unlock(&g_slotLock);
    if (window != nil) {
        __block CGFloat scale = 1.0;
        __block CGRect f = CGRectZero;
        CN1MacRunOnMainSync(^{
            /* Reported in pixels, matching CN1MacWindowGetWidth/Height and the pixel
             * geometry Codename One passes in; UIKit frames are in points. */
            scale = window.screen != nil ? window.screen.scale : 1.0;
            f = window.frame;
        });
        [window release];
        out[0] = (int) (f.origin.x * scale);
        out[1] = (int) (f.origin.y * scale);
        out[2] = (int) (f.size.width * scale);
        out[3] = (int) (f.size.height * scale);
    } else {
        /* The requested origin, not (0,0). A window that has returned from show()
         * but whose scene has not connected yet is still readable, and a
         * setWindowSize() reads these bounds and writes the whole rectangle back --
         * so reporting a zero origin here overwrote an explicitly placed window's
         * position before it ever appeared. The size below already worked this way. */
        out[0] = pendingBounds[0];
        out[1] = pendingBounds[1];
        out[2] = pendingBounds[2];
        out[3] = pendingBounds[3];
    }
}

/*
 * The scene's size once it exists, and the requested size until then.
 *
 * The system grants a scene asynchronously and can refuse outright, so a window has
 * to be usable before one arrives: falling back to the request is what lets it lay
 * out and render meanwhile. Once a scene attaches, viewDidLayoutSubviews delivers
 * the real size and the framework re-lays out against it.
 */
/*
 * One axis of the laid-out size, synchronized the same way the bounds read is: the
 * controller, its view and the window are snapshotted and retained under the slot
 * lock, and their UIKit geometry is read on the main queue. Adoption replaces all
 * three, so reading them here unsynchronized could message a deallocated object or
 * mix a new view's bounds with an old window's scale.
 */
static int CN1MacWindowLayoutExtent(int slot, int wantWidth) {
    CN1MacWindow* w = slotAt(slot);
    CN1MacWindowController* controller;
    UIWindow* window;
    int pending;
    __block CGFloat extent = 0;
    __block CGFloat scale = 1.0;
    if (w == NULL) {
        return 0;
    }
    pthread_mutex_lock(&g_slotLock); // cn1-blocking: g_slotLock guards the Mac window slot table; holders read/write slot fields and retain, never wait
    controller = [w->controller retain];
    window = [w->window retain];
    pending = wantWidth ? w->pendingWidth : w->pendingHeight;
    pthread_mutex_unlock(&g_slotLock);
    if (controller == nil) {
        [window release];
        return pending;
    }
    CN1MacRunOnMainSync(^{
        /* The controller's view, not the content subview: that is what the window
         * manager lays out and what viewDidLayoutSubviews reports back. */
        CGSize size = controller.view.bounds.size;
        extent = wantWidth ? size.width : size.height;
        scale = window != nil ? window.screen.scale : 1.0;
    });
    [controller release];
    [window release];
    return (int) (extent * scale);
}

int CN1MacWindowGetWidth(int slot) {
    return CN1MacWindowLayoutExtent(slot, 1);
}

int CN1MacWindowGetHeight(int slot) {
    return CN1MacWindowLayoutExtent(slot, 0);
}

void CN1MacWindowFocus(int slot) {
    CN1MacWindow* w = slotAt(slot);
    if (w == NULL) {
        return;
    }
    UIWindow* window;
    /* Under the lock and retained, like every other snapshot handed to a block in
     * this file: scene re-adoption replaces and releases the window, and the block
     * would otherwise message a deallocated object. */
    pthread_mutex_lock(&g_slotLock); // cn1-blocking: g_slotLock guards the Mac window slot table; holders read/write slot fields and retain, never wait
    window = [w->window retain];
    pthread_mutex_unlock(&g_slotLock);
    dispatch_async(dispatch_get_main_queue(), ^{
        [window makeKeyAndVisible];
        [window release];
    });
}

void CN1MacWindowSetState(int slot, int state) {
    /* Catalyst exposes no programmatic minimize or zoom to a UIKit app; the
     * window manager owns those. Focus is the one that is available. */
    if (state == 3) {
        CN1MacWindowFocus(slot);
    }
}

/*
 * Puts a native peer inside the window that owns it, at the given Codename One
 * rectangle.
 *
 * Peer attachment hard-coded the main controller's view, so a browser, camera or
 * video view inside a Codename One window appeared over the main surface and took
 * its input there -- while the developer guide promises peers live in the owning
 * scene's hierarchy. The frame is converted with that window's own screen scale
 * rather than the global one, since two scenes can sit on displays of different
 * backing scale.
 *
 * Returns NO when the slot has no content view yet, so the caller can leave the peer
 * where it is rather than lose it.
 */
BOOL CN1MacWindowAttachPeer(int slot, CN1View* peer, int x, int y, int width, int height) {
    __block BOOL attached = NO;
    if (peer == nil || slot < 0) {
        return NO;
    }
    CN1MacRunOnMainSync(^{
        CN1MacWindow* w;
        CN1View* host;
        CGFloat scale;
        pthread_mutex_lock(&g_slotLock); // cn1-blocking: g_slotLock guards the Mac window slot table; holders read/write slot fields and retain, never wait
        w = slotAt(slot);
        host = w == NULL ? nil : [w->content retain];
        scale = (w != NULL && w->window != nil && w->window.screen != nil)
                ? w->window.screen.scale : 1.0;
        pthread_mutex_unlock(&g_slotLock);
        if (host == nil) {
            /* Not an error: a peer can be created in the same event dispatch turn as
             * show(), before the scene is granted. The framework re-attaches every
             * peer in the window when adoption reports the content view ready, so
             * there is nothing to remember here. */
            return;
        }
        if (peer.superview != host) {
            [peer removeFromSuperview];
            [host addSubview:peer];
        }
        if (width > 0 && height > 0) {
            [peer setFrame:CGRectMake(x / scale, y / scale, width / scale, height / scale)];
            [peer setNeedsDisplay];
        }
        [host release];
        attached = YES;
    });
    return attached;
}

CN1View* CN1MacWindowContentView(int slot) {
    CN1MacWindow* w = slotAt(slot);
    return w == NULL ? nil : w->content;
}

/* Frees a frame's pixels once Core Graphics has finished with the image. */
static void cn1MacReleasePixels(void* info, const void* data, size_t size) {
    (void) info;
    (void) size;
    free((void*) data);
}

void CN1MacWindowPresent(int slot, void* argb, int width, int height) {
    CN1MacWindow* w = slotAt(slot);
    if (w == NULL || argb == NULL || width <= 0 || height <= 0) {
        return;
    }
    CN1MacWindowView* view;
    /* Retained for the block below for the same reason as the window and the scene:
     * adoption releases the previous content view when it builds a new one. */
    pthread_mutex_lock(&g_slotLock); // cn1-blocking: g_slotLock guards the Mac window slot table; holders read/write slot fields and retain, never wait
    view = [w->content retain];
    pthread_mutex_unlock(&g_slotLock);
    if (view == nil) {
        return;
    }
    {
        size_t bytes = (size_t) width * (size_t) height * 4;
        /* Copy before wrapping, and do not be tempted to wrap the caller's memory to
         * save the copy. The caller hands us a Java int[]'s data pointer, and that
         * array is garbage the moment this returns -- the collector is free to reclaim
         * or move it while the image below is still referencing the memory on a later
         * main-queue turn. MacWindowManager now reuses one frame buffer per window
         * rather than allocating per frame, which makes wrapping strictly worse: the
         * next frame overwrites the very array a still-live CGImage would point at.
         * This is C heap with a deterministic lifetime (cn1MacReleasePixels below),
         * not garbage-collected memory, so it is not the per-frame GC pressure the
         * Java-side reuse was there to remove. */
        void* pixels = malloc(bytes);
        if (pixels == NULL) {
            [view release];
            return;
        }
        memcpy(pixels, argb, bytes);
        {
            CGColorSpaceRef cs = CGColorSpaceCreateDeviceRGB();
            /* A data provider with a release callback, rather than a bitmap context:
             * CGBitmapContextCreateImage is copy-on-write, so it is not defined when
             * the backing buffer becomes free to release. Here the buffer's lifetime is
             * explicit -- Core Graphics calls cn1MacReleasePixels once the image is
             * finished with it. */
            CGDataProviderRef provider =
                    CGDataProviderCreateWithData(NULL, pixels, bytes, cn1MacReleasePixels);
            CGImageRef image = NULL;
            if (provider != NULL) {
                /* Codename One hands back straight (non-premultiplied) ARGB and a
                 * window's content is opaque, so skip the alpha channel rather than
                 * declaring it premultiplied -- claiming premultiplied would darken
                 * every pixel that is not fully opaque. ByteOrder32Little pairs with
                 * ARGB ints on a little-endian host. */
                image = CGImageCreate(width, height, 8, 32, (size_t) width * 4, cs,
                        kCGImageAlphaNoneSkipFirst | kCGBitmapByteOrder32Little,
                        provider, NULL, false, kCGRenderingIntentDefault);
                CGDataProviderRelease(provider);
            } else {
                free(pixels);
            }
            CGColorSpaceRelease(cs);
            if (image != NULL) {
                dispatch_async(dispatch_get_main_queue(), ^{
                    [view presentImage:image];
                    CGImageRelease(image);
                    [view release];
                });
            } else {
                [view release];
            }
        }
    }
}

BOOL CN1MacMultiWindowSupported(void) {
    id value = [[NSBundle mainBundle]
            objectForInfoDictionaryKey:@"UIApplicationSceneManifest"];
    if (![value isKindOfClass:[NSDictionary class]]) {
        return NO;
    }
    {
        id multi = [(NSDictionary*) value
                objectForKey:@"UIApplicationSupportsMultipleScenes"];
        return [multi respondsToSelector:@selector(boolValue)]
                && [multi boolValue] ? YES : NO;
    }
}

/* ------------------------------------------------------------- monitors */

/*
 * Every one of these is called from the Codename One event dispatch thread and every
 * one of them reads UIKit state -- the screen list, its members and their geometry.
 * UIScreen is main-thread state and the collection mutates as displays connect and
 * disconnect, so each takes its whole answer inside one CN1MacRunOnMainSync rather
 * than reading across the boundary.
 */
int CN1MacMonitorCount(void) {
    __block int count = 0;
    CN1MacRunOnMainSync(^{
        /* UIKit on Catalyst reports the screens the app can see. */
        count = (int) [UIScreen screens].count;
    });
    return count;
}

int CN1MacPrimaryMonitor(void) {
    __block int primary = 0;
    CN1MacRunOnMainSync(^{
        NSArray<UIScreen*>* screens = [UIScreen screens];
        NSUInteger iter;
        for (iter = 0; iter < screens.count; iter++) {
            if (screens[iter] == [UIScreen mainScreen]) {
                primary = (int) iter;
                break;
            }
        }
    });
    return primary;
}

/* Callers must already be on the main queue: the screen it returns is only valid
 * there, and reading a property off it later would move the race rather than fix it. */
static UIScreen* screenAt(int monitor) {
    NSArray<UIScreen*>* screens = [UIScreen screens];
    if (monitor >= 0 && monitor < (int) screens.count) {
        return screens[monitor];
    }
    return [UIScreen mainScreen];
}

void CN1MacMonitorBounds(int monitor, BOOL workArea, int* out) {
    __block CGRect r = CGRectZero;
    __block CGFloat scale = 1.0;
    if (out == NULL) {
        return;
    }
    CN1MacRunOnMainSync(^{
        UIScreen* screen = screenAt(monitor);
        r = screen.bounds;
        scale = screen.scale;
    });
    /* UIScreen has no work-area concept; the menu bar and dock are excluded from
     * a Catalyst app's usable area by the window server rather than reported, so
     * the bounds are the best available answer for both. */
    (void) workArea;
    /* In pixels, like CN1MacWindowGetBounds. Monitor and window rectangles are
     * combined by centerOnDesktop() and compared when a position is persisted, so
     * two coordinate systems would silently place windows wrong on a Retina
     * display. */
    out[0] = (int) (r.origin.x * scale);
    out[1] = (int) (r.origin.y * scale);
    out[2] = (int) (r.size.width * scale);
    out[3] = (int) (r.size.height * scale);
}

double CN1MacMonitorScale(int monitor) {
    __block double scale = 1.0;
    CN1MacRunOnMainSync(^{
        scale = (double) screenAt(monitor).scale;
    });
    return scale;
}

int CN1MacMonitorDpi(int monitor) {
    /* Catalyst reports a backing scale rather than a physical resolution; 72
     * points per inch times that scale is the conventional macOS mapping. */
    __block double scale = 1.0;
    CN1MacRunOnMainSync(^{
        scale = (double) screenAt(monitor).scale;
    });
    return (int) (72.0 * scale + 0.5);
}

int CN1MacMonitorForWindow(int slot) {
    CN1MacWindow* w = slotAt(slot);
    UIWindow* window;
    __block int found = -1;
    if (w == NULL) {
        return CN1MacPrimaryMonitor();
    }
    /* Snapshotted and retained under the lock and inspected on the main queue, like
     * the geometry reads: adoption replaces and releases this window, and UIScreen
     * association is UIKit state that does not belong to the event dispatch thread. */
    pthread_mutex_lock(&g_slotLock); // cn1-blocking: g_slotLock guards the Mac window slot table; holders read/write slot fields and retain, never wait
    window = [w->window retain];
    pthread_mutex_unlock(&g_slotLock);
    if (window == nil) {
        return CN1MacPrimaryMonitor();
    }
    CN1MacRunOnMainSync(^{
        NSArray<UIScreen*>* screens = [UIScreen screens];
        NSUInteger iter;
        for (iter = 0; iter < screens.count; iter++) {
            if (screens[iter] == window.screen) {
                found = (int) iter;
                break;
            }
        }
    });
    [window release];
    return found >= 0 ? found : CN1MacPrimaryMonitor();
}

/* The screen the application's own scene is on. The main window has no slot, so
 * CN1MacMonitorForWindow cannot answer for it, and without this everything
 * positioned against the main form reported the primary screen even after the user
 * had dragged the application to an external display. */
/* Applies a resizability change to a window that already has a scene. The flag is
 * also recorded so a scene adopted later (a reopen, or a request still in flight)
 * picks up the current value rather than the one from creation. */
void CN1MacWindowSetResizable(int slot, BOOL resizable) {
    CN1MacWindow* w = slotAt(slot);
    if (w == NULL) {
        return;
    }
    pthread_mutex_lock(&g_slotLock); // cn1-blocking: g_slotLock guards the Mac window slot table; holders read/write slot fields and retain, never wait
    w->resizable = resizable ? 1 : 0;
    /* Retained for the block, as elsewhere in this file. */
    UIWindowScene* scene = [w->scene retain];
    int pixelWidth = w->pendingWidth;
    int pixelHeight = w->pendingHeight;
    /* Snapshotted under the lock with the rest: re-enabling resize has to put the
     * application's own minimum back, not the fallback floor below. Replacing it left
     * the window resizable below a minimum its Java getter still reported. */
    int minPixelWidth = w->minWidth;
    int minPixelHeight = w->minHeight;
    pthread_mutex_unlock(&g_slotLock);
    if (scene == nil) {
        /* No scene yet: adoption reads the flag. */
        return;
    }
    dispatch_async(dispatch_get_main_queue(), ^{
        if (scene.sizeRestrictions == nil) {
            [scene release];
            return;
        }
        CGFloat scale = scene.screen != nil ? scene.screen.scale : 1.0;
        CGFloat pointWidth = pixelWidth / scale;
        CGFloat pointHeight = pixelHeight / scale;
        if (resizable) {
            if (minPixelWidth > 0 && minPixelHeight > 0) {
                /* A configured minimum wins: it is what the framework reports, so it
                 * has to be what the platform enforces. */
                scene.sizeRestrictions.minimumSize =
                        CGSizeMake(minPixelWidth / scale, minPixelHeight / scale);
            } else {
                /* No minimum configured, so fall back to a floor small enough not to
                 * be a constraint in practice while keeping the window grabbable. */
                scene.sizeRestrictions.minimumSize =
                        CGSizeMake(MIN(pointWidth, 120), MIN(pointHeight, 120));
            }
            scene.sizeRestrictions.maximumSize = CGSizeMake(CGFLOAT_MAX, CGFLOAT_MAX);
        } else {
            scene.sizeRestrictions.minimumSize = CGSizeMake(pointWidth, pointHeight);
            scene.sizeRestrictions.maximumSize = CGSizeMake(pointWidth, pointHeight);
        }
        [scene release];
    });
}

/* Hides or shows the scene's title bar chrome. Catalyst cannot remove the window
 * frame the way an undecorated desktop window does, but it can hide the title and
 * the toolbar, which is what an application supplying its own chrome needs -- and
 * without it setDecorated(false) changed the framework's state while the window
 * kept a standard title bar, and could show two sets of chrome at once. */
static void CN1MacWindowApplyDecoration(UIWindowScene* scene, int decorated) {
    if (scene == nil) {
        return;
    }
    if (@available(macCatalyst 13.0, *)) {
        UITitlebar* bar = scene.titlebar;
        if (bar != nil) {
            bar.titleVisibility = decorated ? UITitlebarTitleVisibilityVisible
                    : UITitlebarTitleVisibilityHidden;
            if (!decorated) {
                bar.toolbar = nil;
            }
        }
    }
}

/* Applies a decoration change to a window that may already have a scene, and
 * records it for a scene adopted later. */
void CN1MacWindowSetDecorated(int slot, BOOL decorated) {
    CN1MacWindow* w = slotAt(slot);
    if (w == NULL) {
        return;
    }
    pthread_mutex_lock(&g_slotLock); // cn1-blocking: g_slotLock guards the Mac window slot table; holders read/write slot fields and retain, never wait
    w->decorated = decorated ? 1 : 0;
    /* Retained for the block, as elsewhere in this file. */
    UIWindowScene* scene = [w->scene retain];
    pthread_mutex_unlock(&g_slotLock);
    if (scene == nil) {
        return;
    }
    dispatch_async(dispatch_get_main_queue(), ^{
        CN1MacWindowApplyDecoration(scene, decorated ? 1 : 0);
        [scene release];
    });
}

/* Records a minimum size and applies it to an existing scene. Codename One
 * geometry is in pixels and UIKit's in points, hence the screen scale. */
void CN1MacWindowSetMinimumSize(int slot, int width, int height) {
    CN1MacWindow* w = slotAt(slot);
    if (w == NULL) {
        return;
    }
    pthread_mutex_lock(&g_slotLock); // cn1-blocking: g_slotLock guards the Mac window slot table; holders read/write slot fields and retain, never wait
    w->minWidth = width > 0 ? width : 0;
    w->minHeight = height > 0 ? height : 0;
    /* Retained for the block, as elsewhere in this file. */
    UIWindowScene* scene = [w->scene retain];
    int resizable = w->resizable;
    pthread_mutex_unlock(&g_slotLock);
    if (scene == nil || !resizable) {
        [scene release];
        /* A fixed window's restrictions are pinned to its size; a minimum would
         * fight that. */
        return;
    }
    dispatch_async(dispatch_get_main_queue(), ^{
        if (scene.sizeRestrictions == nil) {
            [scene release];
            return;
        }
        CGFloat scale = scene.screen != nil ? scene.screen.scale : 1.0;
        if (width > 0 && height > 0) {
            scene.sizeRestrictions.minimumSize = CGSizeMake(width / scale, height / scale);
        } else {
            /* The SPI expresses "no minimum" as non-positive dimensions. Skipping the
             * update left the previous native minimum in force while the getter
             * reported no constraint, so a cleared minimum silently kept applying.
             * CGSizeZero is what a scene starts with. */
            scene.sizeRestrictions.minimumSize = CGSizeZero;
        }
        [scene release];
    });
}

/* The window whose field is being edited, or -1 for the application's main
 * surface. There is one native editor at a time -- IOSImplementation keeps a single
 * currentEditing -- so a single slot is enough to route it, and it avoids threading
 * a window through the twenty-odd argument editStringAt bridge. */
static int g_editingSlot = -1;

void CN1MacWindowSetEditingSlot(int slot) {
    pthread_mutex_lock(&g_slotLock); // cn1-blocking: g_slotLock guards the Mac window slot table; holders read/write slot fields and retain, never wait
    g_editingSlot = slot;
    pthread_mutex_unlock(&g_slotLock);
}

/* The view the native editor should be added to. Returns nil for the main surface,
 * which leaves the caller on its existing path. */
/* The backing scale of the window an edit belongs to, or 0 when the edit is on the
 * application's own surface. The editor's frame is otherwise converted with the
 * process-global scaleValue, which is the main scene's -- on a mixed-DPI desktop that
 * left the native field oversized or undersized and displaced from the lightweight
 * one, exactly as it did for peers before they were given the owning window's scale. */
double CN1MacWindowEditingScale(void) {
    __block double scale = 0;
    int slot;
    pthread_mutex_lock(&g_slotLock); // cn1-blocking: g_slotLock guards the Mac window slot table; holders read/write slot fields and retain, never wait
    slot = g_editingSlot;
    pthread_mutex_unlock(&g_slotLock);
    if (slot < 0) {
        return 0;
    }
    CN1MacRunOnMainSync(^{
        CN1MacWindow* w;
        UIWindow* window;
        pthread_mutex_lock(&g_slotLock); // cn1-blocking: g_slotLock guards the Mac window slot table; holders read/write slot fields and retain, never wait
        w = slotAt(slot);
        window = w == NULL ? nil : [w->window retain];
        pthread_mutex_unlock(&g_slotLock);
        if (window != nil && window.screen != nil) {
            scale = window.screen.scale;
        }
        [window release];
    });
    return scale;
}

/*
 * The view controller a system sheet should be presented from, or nil when no
 * Codename One window owns the window the user is in.
 *
 * Sharing, camera capture, the photo gallery, the file chooser and the full screen
 * video player all present from CodenameOne_GLViewController, which is rooted at the
 * application's main scene. Invoked from a secondary window that put the sheet over
 * the main window instead -- and the share popover, which anchors to a view, landed
 * at coordinates belonging to a window the user was not looking at.
 *
 * The key window is the right question rather than a window id threaded down from
 * Java: Display.share(), Capture.capturePhoto() and FileChooser are context free
 * statics with nothing to thread. Returning nil rather than a fallback keeps the
 * decision at the call site, which is where the existing behaviour lives.
 */
static int g_focusedWindowId = -1;

void CN1MacWindowNoteFocus(int windowId, BOOL gained) {
    pthread_mutex_lock(&g_slotLock); // cn1-blocking: g_slotLock guards the Mac window slot table; holders read/write slot fields and retain, never wait
    if (gained) {
        g_focusedWindowId = windowId;
    } else if (g_focusedWindowId == windowId) {
        g_focusedWindowId = -1;
    }
    pthread_mutex_unlock(&g_slotLock);
}

UIViewController* CN1MacWindowPresentingController(void) {
    __block UIViewController* found = nil;
    int focused;
    pthread_mutex_lock(&g_slotLock); // cn1-blocking: g_slotLock guards the Mac window slot table; holders read/write slot fields and retain, never wait
    focused = g_focusedWindowId;
    pthread_mutex_unlock(&g_slotLock);
    /* The main scene is where the user is, and it already presents correctly through
     * CodenameOne_GLViewController. */
    if (focused < 0) {
        return nil;
    }
    CN1MacRunOnMainSync(^{
        for (UIScene* scene in [UIApplication sharedApplication].connectedScenes) {
            if (![scene isKindOfClass:[UIWindowScene class]]) {
                continue;
            }
            UIWindowScene* windowScene = (UIWindowScene*) scene;
            if (windowScene.activationState != UISceneActivationStateForegroundActive) {
                continue;
            }
            /* The one the user is actually in, not merely the first that is foreground
             * active: several scenes can be, connectedScenes has no focus ordering, and
             * taking the first put the sheet over an arbitrary window -- or over a
             * secondary one when the action was invoked from the main scene. */
            if (CN1MacWindowIdForScene(windowScene) != focused) {
                continue;
            }
            for (UIWindow* window in windowScene.windows) {
                if (window.isKeyWindow && window.rootViewController != nil) {
                    found = [[window.rootViewController retain] autorelease];
                    break;
                }
            }
            if (found != nil) {
                break;
            }
        }
    });
    return found;
}

/*
 * The view a popover presented by CN1MacWindowPresentingController should anchor to,
 * or nil. The controller's own view, so the popover's source rectangle is in the
 * coordinate space of the window the sheet is appearing over.
 */
CN1View* CN1MacWindowPresentingView(void) {
    UIViewController* c = CN1MacWindowPresentingController();
    return c == nil ? nil : c.view;
}

CN1View* CN1MacWindowContentViewForWindowId(int windowId) {
    int i;
    CN1View* content = nil;
    /* Under the lock like every other slot read: this runs on the event dispatch
     * thread while adoption can be replacing the content view. */
    pthread_mutex_lock(&g_slotLock); // cn1-blocking: g_slotLock guards the Mac window slot table; holders read/write slot fields and retain, never wait
    for (i = 0; i < CN1_MAC_MAX_WINDOWS; i++) {
        CN1MacWindow* w = slotAt(i);
        if (w != NULL && w->windowId == windowId) {
            content = w->content == nil ? nil : [[w->content retain] autorelease];
            break;
        }
    }
    pthread_mutex_unlock(&g_slotLock);
    return content;
}

CN1View* CN1MacWindowEditingHostView(void) {
    CN1MacWindow* w;
    CN1View* content;
    /* Under the lock like every other slot read: this runs on the event dispatch
     * thread while adoption can be replacing the content view. */
    pthread_mutex_lock(&g_slotLock); // cn1-blocking: g_slotLock guards the Mac window slot table; holders read/write slot fields and retain, never wait
    w = g_editingSlot < 0 ? NULL : slotAt(g_editingSlot);
    content = w == NULL ? nil : [[w->content retain] autorelease];
    pthread_mutex_unlock(&g_slotLock);
    return content;
}

/*
 * Blocks input to the application's own window while a Codename One window holds an
 * application modal.
 *
 * The framework's event filter drops packed input events before they reach a
 * component, but a UIKit peer -- a native editor, a web view, a media control --
 * receives its touches directly from the window server and never passes through
 * that filter. Without this the main window's peers stayed fully interactive
 * underneath a modal that was supposed to be blocking them.
 *
 * The main scene is the connected window scene that no Codename One window claims,
 * the same way CN1MacMonitorForMainWindow finds it.
 */
/* Runs a block on the main queue and waits. Reads that have to return a value
 * cannot dispatch_async, and UIKit geometry must be read on the main thread. */
static void CN1MacRunOnMainSync(void (^block)(void)) {
    if ([NSThread isMainThread]) {
        block();
    } else {
        CN1_YIELD_THREAD_IF_ATTACHED(cn1Att);
        dispatch_sync(dispatch_get_main_queue(), block);
        CN1_RESUME_THREAD_IF_ATTACHED(cn1Att);
    }
}

/*
 * The application's own window in pixels, or NO when it cannot be found.
 *
 * centerOn(Form) needs this: a Form lives in the main window, so centring over one
 * means centring over that window. Without it the framework falls back to the
 * monitor work area, which is a different place whenever the main window has been
 * moved, resized or simply does not fill the screen.
 *
 * The main scene is the connected window scene no Codename One window claims, the
 * same way CN1MacMonitorForMainWindow finds it.
 */
BOOL CN1MacMainWindowGetBounds(int* out) {
    __block BOOL found = NO;
    if (out == NULL) {
        return NO;
    }
    CN1MacRunOnMainSync(^{
        for (UIScene* scene in [UIApplication sharedApplication].connectedScenes) {
            if (![scene isKindOfClass:[UIWindowScene class]]) {
                continue;
            }
            UIWindowScene* windowScene = (UIWindowScene*) scene;
            if (CN1MacWindowIdForScene(windowScene) >= 0) {
                continue;
            }
            for (UIWindow* window in windowScene.windows) {
                CGFloat scale = window.screen != nil ? window.screen.scale : 1.0;
                CGRect f = window.frame;
                out[0] = (int) (f.origin.x * scale);
                out[1] = (int) (f.origin.y * scale);
                out[2] = (int) (f.size.width * scale);
                out[3] = (int) (f.size.height * scale);
                found = YES;
                break;
            }
            if (found) {
                break;
            }
        }
    });
    return found;
}

void CN1MacMainWindowSetInputEnabled(BOOL enabled) {
    dispatch_async(dispatch_get_main_queue(), ^{
        for (UIScene* scene in [UIApplication sharedApplication].connectedScenes) {
            if (![scene isKindOfClass:[UIWindowScene class]]) {
                continue;
            }
            UIWindowScene* windowScene = (UIWindowScene*) scene;
            if (CN1MacWindowIdForScene(windowScene) >= 0) {
                continue;
            }
            for (UIWindow* window in windowScene.windows) {
                window.userInteractionEnabled = enabled;
            }
        }
    });
}

int CN1MacMonitorForMainWindow(void) {
    __block int found = -1;
    /* connectedScenes and the screen list are both main-thread state, and both
     * mutate as scenes and displays come and go -- so the scene lookup and the
     * screen match happen inside one pass rather than across the boundary. Nesting
     * is safe: CN1MacRunOnMainSync runs the block inline when already on the main
     * thread, which is also why the CN1MacPrimaryMonitor() fallbacks below cannot
     * deadlock. */
    CN1MacRunOnMainSync(^{
        UIScreen* main = nil;
        NSArray<UIScreen*>* screens;
        NSUInteger iter;
        for (UIScene* scene in [UIApplication sharedApplication].connectedScenes) {
            if (![scene isKindOfClass:[UIWindowScene class]]) {
                continue;
            }
            /* Skip the scenes belonging to Codename One windows; what is left is the
             * application's own. */
            if (CN1MacWindowIdForScene((UIWindowScene*) scene) >= 0) {
                continue;
            }
            main = ((UIWindowScene*) scene).screen;
            break;
        }
        if (main == nil) {
            return;
        }
        screens = [UIScreen screens];
        for (iter = 0; iter < screens.count; iter++) {
            if (screens[iter] == main) {
                found = (int) iter;
                return;
            }
        }
    });
    return found >= 0 ? found : CN1MacPrimaryMonitor();
}

#endif /* TARGET_OS_MACCATALYST */
