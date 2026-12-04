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
#if TARGET_OS_OSX

#import <AppKit/AppKit.h>
#import <Carbon/Carbon.h>
#include "cn1_globals.h"

/*
 * Desktop integration: the status bar item (com.codename1.desktop.SystemTray)
 * and system wide hotkeys (com.codename1.desktop.GlobalHotkeys).
 *
 * Every call from Java copies what it needs on the calling thread and hops to
 * the main queue; a Java array never escapes into an asynchronous block. The
 * callbacks below are static Java methods that re-post to the EDT themselves,
 * and naming them here is what keeps them alive through dead-code removal.
 */

extern JAVA_VOID com_codename1_impl_mac_MacImplementation_macTrayClicked__(CODENAME_ONE_THREAD_STATE);
extern JAVA_VOID com_codename1_impl_mac_MacImplementation_macTrayMenuItem___int(CODENAME_ONE_THREAD_STATE, JAVA_INT index);
extern JAVA_VOID com_codename1_impl_mac_MacImplementation_macHotkey___int(CODENAME_ONE_THREAD_STATE, JAVA_INT hotkeyId);

#if __has_feature(objc_arc)
#define CN1_TRAY_RELEASE(o)
#else
#define CN1_TRAY_RELEASE(o) [(o) release]
#endif

@interface CN1MacTrayTarget : NSObject
- (void)cn1TrayClicked:(id)sender;
- (void)cn1TrayMenuItem:(id)sender;
@end

@implementation CN1MacTrayTarget
- (void)cn1TrayClicked:(id)sender {
    com_codename1_impl_mac_MacImplementation_macTrayClicked__(getThreadLocalData());
}
- (void)cn1TrayMenuItem:(id)sender {
    if (![sender isKindOfClass:[NSMenuItem class]]) {
        return;
    }
    com_codename1_impl_mac_MacImplementation_macTrayMenuItem___int(getThreadLocalData(),
            (JAVA_INT)((NSMenuItem *)sender).tag);
}
@end

/// Main thread only.
static NSStatusItem *cn1TrayItem = nil;
static CN1MacTrayTarget *cn1TrayTarget = nil;

/// Returns a +1 image built from packed ARGB pixels.
static NSImage *cn1TrayImage(NSData *argb, int width, int height) {
    NSBitmapImageRep *rep = [[NSBitmapImageRep alloc] initWithBitmapDataPlanes:NULL
            pixelsWide:width pixelsHigh:height bitsPerSample:8 samplesPerPixel:4
            hasAlpha:YES isPlanar:NO colorSpaceName:NSDeviceRGBColorSpace
            bitmapFormat:NSBitmapFormatAlphaNonpremultiplied bytesPerRow:width * 4 bitsPerPixel:32];
    const uint32_t *src = (const uint32_t *)argb.bytes;
    unsigned char *dst = rep.bitmapData;
    for (int i = 0; i < width * height; i++) {
        uint32_t p = src[i];
        dst[i * 4] = (unsigned char)((p >> 16) & 0xff);
        dst[i * 4 + 1] = (unsigned char)((p >> 8) & 0xff);
        dst[i * 4 + 2] = (unsigned char)(p & 0xff);
        dst[i * 4 + 3] = (unsigned char)((p >> 24) & 0xff);
    }
    // The menu bar is 22 points tall; 18 points is the platform icon size.
    NSImage *image = [[NSImage alloc] initWithSize:NSMakeSize(18, 18 * (CGFloat)height / (CGFloat)width)];
    [image addRepresentation:rep];
    CN1_TRAY_RELEASE(rep);
    return image;
}

JAVA_VOID com_codename1_impl_mac_MacNative_macSetTray___int_1ARRAY_int_int_java_lang_String_java_lang_String_1ARRAY(
        CODENAME_ONE_THREAD_STATE, JAVA_OBJECT __cn1ThisObject, JAVA_OBJECT argbObject, JAVA_INT width,
        JAVA_INT height, JAVA_OBJECT tooltipObject, JAVA_OBJECT labelsObject) {
    NSData *argb = nil;
    if (argbObject != JAVA_NULL && width > 0 && height > 0
            && ((JAVA_ARRAY)argbObject)->length >= width * height) {
        argb = [[NSData alloc] initWithBytes:CN1_ARRAY_DATA((JAVA_ARRAY)argbObject)
                                      length:(NSUInteger)width * (NSUInteger)height * sizeof(JAVA_ARRAY_INT)];
    }
    NSString *tooltip = tooltipObject == JAVA_NULL ? nil : toNSString(threadStateData, tooltipObject);
    NSMutableArray *labels = [[NSMutableArray alloc] init];
    if (labelsObject != JAVA_NULL) {
        JAVA_ARRAY arr = (JAVA_ARRAY)labelsObject;
        JAVA_OBJECT *items = (JAVA_OBJECT *)CN1_ARRAY_DATA(arr);
        for (int i = 0; i < arr->length; i++) {
            NSString *s = items[i] == JAVA_NULL ? nil : toNSString(threadStateData, items[i]);
            [labels addObject:s == nil ? @"" : s];
        }
    }
    dispatch_async(dispatch_get_main_queue(), ^{
        if (argb == nil) {
            if (cn1TrayItem != nil) {
                [[NSStatusBar systemStatusBar] removeStatusItem:cn1TrayItem];
                CN1_TRAY_RELEASE(cn1TrayItem);
                cn1TrayItem = nil;
            }
            return;
        }
        if (cn1TrayTarget == nil) {
            cn1TrayTarget = [[CN1MacTrayTarget alloc] init];
        }
        if (cn1TrayItem == nil) {
            cn1TrayItem = [[NSStatusBar systemStatusBar] statusItemWithLength:NSSquareStatusItemLength];
#if !__has_feature(objc_arc)
            [cn1TrayItem retain];
#endif
        }
        NSImage *image = cn1TrayImage(argb, width, height);
        cn1TrayItem.button.image = image;
        CN1_TRAY_RELEASE(image);
        cn1TrayItem.button.toolTip = tooltip;
        if (labels.count == 0) {
            // No menu: a click on the icon is the event.
            cn1TrayItem.menu = nil;
            cn1TrayItem.button.target = cn1TrayTarget;
            cn1TrayItem.button.action = @selector(cn1TrayClicked:);
        } else {
            NSMenu *menu = [[NSMenu alloc] initWithTitle:@""];
            for (NSUInteger i = 0; i < labels.count; i++) {
                NSMenuItem *item = [[NSMenuItem alloc] initWithTitle:labels[i]
                        action:@selector(cn1TrayMenuItem:) keyEquivalent:@""];
                item.target = cn1TrayTarget;
                item.tag = (NSInteger)i;
                [menu addItem:item];
                CN1_TRAY_RELEASE(item);
            }
            cn1TrayItem.menu = menu;
            CN1_TRAY_RELEASE(menu);
        }
    });
    CN1_TRAY_RELEASE(argb);
    CN1_TRAY_RELEASE(labels);
}

// --- hotkeys ---------------------------------------------------------------

#define CN1_MAX_HOTKEYS 64
/// Main thread only. Slot i holds the Java id in cn1HotkeyIds[i].
static EventHotKeyRef cn1HotkeyRefs[CN1_MAX_HOTKEYS];
static int cn1HotkeyIds[CN1_MAX_HOTKEYS];
static BOOL cn1HotkeyHandlerInstalled = NO;

static OSStatus cn1HotkeyHandler(EventHandlerCallRef next, EventRef event, void *userData) {
    EventHotKeyID hk;
    if (GetEventParameter(event, kEventParamDirectObject, typeEventHotKeyID, NULL,
            sizeof(hk), NULL, &hk) == noErr && hk.signature == 'CN1H') {
        com_codename1_impl_mac_MacImplementation_macHotkey___int(getThreadLocalData(), (JAVA_INT)hk.id);
    }
    return noErr;
}

/// Maps an upper case ASCII letter or digit onto an ANSI virtual key code.
static int cn1MacKeyCode(int key) {
    static const int letters[26] = {
        kVK_ANSI_A, kVK_ANSI_B, kVK_ANSI_C, kVK_ANSI_D, kVK_ANSI_E, kVK_ANSI_F, kVK_ANSI_G,
        kVK_ANSI_H, kVK_ANSI_I, kVK_ANSI_J, kVK_ANSI_K, kVK_ANSI_L, kVK_ANSI_M, kVK_ANSI_N,
        kVK_ANSI_O, kVK_ANSI_P, kVK_ANSI_Q, kVK_ANSI_R, kVK_ANSI_S, kVK_ANSI_T, kVK_ANSI_U,
        kVK_ANSI_V, kVK_ANSI_W, kVK_ANSI_X, kVK_ANSI_Y, kVK_ANSI_Z };
    static const int digits[10] = {
        kVK_ANSI_0, kVK_ANSI_1, kVK_ANSI_2, kVK_ANSI_3, kVK_ANSI_4,
        kVK_ANSI_5, kVK_ANSI_6, kVK_ANSI_7, kVK_ANSI_8, kVK_ANSI_9 };
    if (key >= 'A' && key <= 'Z') {
        return letters[key - 'A'];
    }
    if (key >= '0' && key <= '9') {
        return digits[key - '0'];
    }
    return -1;
}

JAVA_BOOLEAN com_codename1_impl_mac_MacNative_macRegisterHotkey___int_int_int_R_boolean(
        CODENAME_ONE_THREAD_STATE, JAVA_OBJECT __cn1ThisObject, JAVA_INT hotkeyId, JAVA_INT key, JAVA_INT modifiers) {
    int code = cn1MacKeyCode(key);
    if (code < 0) {
        return JAVA_FALSE;
    }
    // GlobalHotkeys.MOD_CTRL=1, MOD_SHIFT=2, MOD_ALT=4, MOD_META=8.
    UInt32 mods = 0;
    if (modifiers & 1) { mods |= controlKey; }
    if (modifiers & 2) { mods |= shiftKey; }
    if (modifiers & 4) { mods |= optionKey; }
    if (modifiers & 8) { mods |= cmdKey; }
    __block BOOL ok = NO;
    void (^work)(void) = ^{
        if (!cn1HotkeyHandlerInstalled) {
            EventTypeSpec spec = { kEventClassKeyboard, kEventHotKeyPressed };
            InstallApplicationEventHandler(&cn1HotkeyHandler, 1, &spec, NULL, NULL);
            cn1HotkeyHandlerInstalled = YES;
        }
        int slot = -1;
        for (int i = 0; i < CN1_MAX_HOTKEYS; i++) {
            if (cn1HotkeyRefs[i] == NULL) {
                if (slot < 0) { slot = i; }
            } else if (cn1HotkeyIds[i] == hotkeyId) {
                UnregisterEventHotKey(cn1HotkeyRefs[i]);
                cn1HotkeyRefs[i] = NULL;
                if (slot < 0) { slot = i; }
            }
        }
        if (slot < 0) {
            return;
        }
        EventHotKeyID hk;
        hk.signature = 'CN1H';
        hk.id = (UInt32)hotkeyId;
        EventHotKeyRef ref = NULL;
        // Fails when another application already owns the combination.
        if (RegisterEventHotKey((UInt32)code, mods, hk, GetApplicationEventTarget(), 0, &ref) == noErr) {
            cn1HotkeyRefs[slot] = ref;
            cn1HotkeyIds[slot] = hotkeyId;
            ok = YES;
        }
    };
    // Synchronous, because the answer is the return value. Nothing on the main
    // thread waits for the EDT while a hotkey is being registered. The caller
    // is a managed thread parked here running no Java, so it is marked
    // inactive for the wait (as cn1LinuxRunOnMainAndWait and the blocking
    // StoreKit/socket natives do): a collection must not wait the safepoint
    // bound for it. The block touches only C locals, never a Java object.
    if ([NSThread isMainThread]) {
        work();
    } else {
        CN1_YIELD_THREAD;
        dispatch_sync(dispatch_get_main_queue(), work);
        CN1_RESUME_THREAD;
    }
    return ok ? JAVA_TRUE : JAVA_FALSE;
}

JAVA_VOID com_codename1_impl_mac_MacNative_macUnregisterHotkey___int(
        CODENAME_ONE_THREAD_STATE, JAVA_OBJECT __cn1ThisObject, JAVA_INT hotkeyId) {
    dispatch_async(dispatch_get_main_queue(), ^{
        for (int i = 0; i < CN1_MAX_HOTKEYS; i++) {
            if (cn1HotkeyRefs[i] != NULL && cn1HotkeyIds[i] == hotkeyId) {
                UnregisterEventHotKey(cn1HotkeyRefs[i]);
                cn1HotkeyRefs[i] = NULL;
            }
        }
    });
}

#endif
