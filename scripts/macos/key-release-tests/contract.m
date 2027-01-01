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
// The production key handlers from METALView.m, extracted by check.py into
// keycode.h and view.h, fed the events AppKit itself builds for each sequence.
#import <AppKit/AppKit.h>
#import <Carbon/Carbon.h>
#include <stdio.h>

static int pressedLog[16], releasedLog[16], pressedCount, releasedCount;
static void keyPressedNative(int code) { pressedLog[pressedCount++] = code; }
static void keyReleasedNative(int code) { releasedLog[releasedCount++] = code; }
static void CN1MacWindowDeliverKey(int windowId, int code, BOOL pressed) {
    if (pressed) {
        keyPressedNative(code);
    } else {
        keyReleasedNative(code);
    }
}
static int cn1ModifiersOf(NSEvent *event) { return 0; }
static int cn1CurrentModifiers = 0;

@interface CN1MacTextInputSession : NSObject
+ (instancetype)sharedSession;
@end
@implementation CN1MacTextInputSession
+ (instancetype)sharedSession { return nil; }
@end
static BOOL cn1OwnsSession(NSView *view, CN1MacTextInputSession *session) { return NO; }

#include "keycode.h"
#ifndef CN1_MAC_KEY_SLOTS
#define CN1_MAC_KEY_SLOTS 256
#endif

@interface METALView : NSView
@property (nonatomic, assign) int cn1WindowId;
@property (nonatomic, assign) BOOL cn1InputEnabled;
- (BOOL)cn1DeferNativeEdit:(void (^)(void))edit;
@end
@implementation METALView {
    NSMutableIndexSet *consumedKeys;
    int pressedCodes[CN1_MAC_KEY_SLOTS];
}
- (BOOL)cn1DeferNativeEdit:(void (^)(void))edit { return NO; }
#include "view.h"
@end

/// A key event as AppKit builds it from the hardware, with the characters it
/// maps the key to under these modifiers. Built, never posted.
static NSEvent *key(CGKeyCode code, BOOL down, CGEventFlags flags) {
    CGEventRef cg = CGEventCreateKeyboardEvent(NULL, code, down);
    CGEventSetFlags(cg, flags);
    NSEvent *event = [NSEvent eventWithCGEvent:cg];
    CFRelease(cg);
    return event;
}

static int expect(const char *what, const int *log, int count, const int *want, int wanted) {
    int ok = count == wanted;
    for (int i = 0; ok && i < count; i++) {
        ok = log[i] == want[i];
    }
    printf("%s %s:", ok ? "ok  " : "FAIL", what);
    for (int i = 0; i < count; i++) {
        printf(" %d", log[i]);
    }
    printf("\n");
    return ok;
}

int main(void) {
    @autoreleasepool {
        METALView *view = [[METALView alloc] initWithFrame:NSMakeRect(0, 0, 10, 10)];
        view.cn1InputEnabled = YES;
        view.cn1WindowId = -1;
        // Shift down, T down, Shift up, T up -- a capital typed fast. AppKit reports
        // T's release by the character T maps to once Shift is up.
        [view keyDown:key(kVK_ANSI_T, YES, kCGEventFlagMaskShift)];
        [view keyUp:key(kVK_ANSI_T, NO, 0)];
        // a plain letter, as ever
        [view keyDown:key(kVK_ANSI_O, YES, 0)];
        [view keyUp:key(kVK_ANSI_O, NO, 0)];
        // a release whose press this view never saw keeps its own character
        [view keyUp:key(kVK_ANSI_X, NO, 0)];
        // and a key is not released twice with its old code
        [view keyDown:key(kVK_ANSI_T, YES, kCGEventFlagMaskShift)];
        [view keyUp:key(kVK_ANSI_T, NO, kCGEventFlagMaskShift)];
        [view keyUp:key(kVK_ANSI_T, NO, 0)];
        [view release];
    }
    const int pressed[] = {'T', 'o', 'T'};
    const int released[] = {'T', 'o', 'x', 'T', 't'};
    int ok = expect("pressed", pressedLog, pressedCount, pressed, 3);
    ok = expect("released", releasedLog, releasedCount, released, 5) && ok;
    return ok ? 0 : 1;
}
