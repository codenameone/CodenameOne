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
package com.codename1.impl.mac;

/// The AppKit-only native bindings.
///
/// ParparVM mangles the declaring package and class into every C symbol, so a
/// native's class is the unit at which it can be included in or excluded from a
/// port. `IOSNative` is shared verbatim with the iOS port and may therefore only
/// declare natives whose implementation compiles against both `iphoneos` and
/// `macosx`. Anything that needs AppKit belongs here, where the iOS build never
/// sees it -- and its Catalyst counterpart belongs on
/// `com.codename1.impl.ios.CatalystWindowNative`, which this port does not ship.
///
/// Windows are addressed by an `int` slot rather than by a pointer, so no native
/// address ever crosses into Java and a stale slot fails as a bounds check
/// instead of as a wild pointer.
class MacNative {

    /// Creates a window and returns its slot, or a negative number on failure.
    /// `positionSet` distinguishes a window explicitly placed at 0,0 from one
    /// that was never placed; inferred from the coordinates alone the two are
    /// the same, and the window server then puts the second one wherever it
    /// likes.
    /// `ownerSlot` is what makes an owned window behave like one: AppKit keeps a
    /// child window above its owner and takes it along when the owner is
    /// minimized, hidden or closed. -2 asks for the application's main window,
    /// -1 leaves the window unowned, and anything else is another window's slot.
    /// Unowned has to be its own value rather than a default, so a genuinely
    /// independent window is not quietly made a child of the main one.
    native int macWindowCreate(int windowId, String title, int x, int y, int width, int height,
            boolean decorated, boolean resizable, int ownerSlot, boolean positionSet);

    /// Tells AppKit the termination work is finished, so a quit answered with
    /// NSTerminateLater can proceed. Safe to call from any thread; the native
    /// hops to the main queue itself.
    native void replyToTermination();

    /// Asks AppKit to quit, so a programmatic exit runs the same lifecycle a
    /// Cmd-Q or a window close does. See MacImplementation.exitApplication.
    native void requestTerminate();

    /// The Character Viewer (Edit > Emoji & Symbols). `open` false only claims the entry:
    /// AppKit stops adding its own to the Edit menu, so the application's one shows once.
    /// True opens the viewer for the key window. Hops to the main queue itself.
    native void macCharacterPalette(boolean open);

    native void macTitleBarInsets(int[] result);
    native void macSetTitleBarRegions(int windowId, int[] regions);

    native void macWindowDestroy(int slot);

    native void macWindowShow(int slot, boolean visible);

    native void macWindowSetTitle(int slot, String title);

    /// Sets NSWindow.documentEdited, the dot in the close button of a window whose
    /// document has unsaved changes. A negative slot is the main window.
    native void macWindowSetDocumentEdited(int slot, boolean edited);

    /// Sets NSWindow.representedURL, the proxy icon in the title and the Command-click
    /// menu of the folders the file is in. `path` is a path or `file:` URL; null clears
    /// it. A negative slot is the main window.
    native void macWindowSetRepresentedFile(int slot, String path);

    native void macWindowSetBounds(int slot, int x, int y, int width, int height);

    /// Fills `out` with x, y, width, height in Codename One pixels.
    native void macWindowGetBounds(int slot, int[] out);

    native boolean macMainWindowGetBounds(int[] out);

    native int macWindowGetWidth(int slot);

    native int macWindowGetHeight(int slot);

    native void macWindowSetResizable(int slot, boolean resizable);

    native void macWindowSetDecorated(int slot, boolean decorated);

    native void macWindowSetMinimumSize(int slot, int width, int height);

    native void macWindowSetAlwaysOnTop(int slot, boolean alwaysOnTop);

    /// Covers the window's display with it above the menu bar, hiding the menu bar
    /// and the Dock, or gives them back and restores the window's level and frame.
    native void macWindowSetFullScreen(int slot, boolean fullScreen);

    /// Switches the window between an `NSWindow` and an `NSPanel`. AppKit decides
    /// panel behaviour at creation, so this recreates the window; the caller sees
    /// only that the flag took effect.
    native void macWindowSetUtility(int slot, boolean utility);

    native void macWindowMinimize(int slot);

    native void macWindowRestore(int slot);

    native void macWindowToggleMaximize(int slot);

    native void macWindowRequestFocus(int slot);

    native void macWindowSetInputEnabled(int slot, boolean enabled);

    native void macMainWindowSetInputEnabled(boolean enabled);

    /// Begins a modal session for the window, or ends the one it holds.
    /// `applicationWide` distinguishes MODALITY_APPLICATION from
    /// MODALITY_WINDOW. Only the former runs an AppKit modal session: that stops
    /// every other window taking focus, which is right for application modality
    /// and wrong for window modality, where an unrelated top-level window has to
    /// stay usable.
    native void macWindowSetModal(int slot, boolean modal, boolean applicationWide);

    native boolean macWindowReopen(int slot);

    native void macWindowSetIcon(int slot, int[] argb, int width, int height);

    /// Fills `argb` (size by size, not premultiplied) with Finder's icon for a file or
    /// folder, from NSWorkspace; false when there is no such file.
    native boolean macFileIcon(String path, int size, int[] argb);

    /// Directs the shared drawing pipeline at this window's Metal layer. Every
    /// operation queued after this and before the matching flush lands there.
    native void macWindowBeginPaint(int slot);

    /// Draws everything queued since `macWindowBeginPaint` and presents it. The
    /// rectangle bounds the region actually repainted.
    native void macWindowFlush(int slot, int x, int y, int width, int height);

    /// Reads the window's last presented frame back into `argb`.
    native boolean macWindowCapture(int slot, int[] argb, int width, int height);

    /// Starts observing screen configuration changes, which arrive back as
    /// `CN1MacWindowDeliverMonitorsChanged`.
    native void macWindowWatchScreens();

    native int macMonitorCount();

    native int macPrimaryMonitor();

    /// Fills `out` with x, y, width, height for the monitor, in Codename One
    /// pixels and in a top-left origin space rather than AppKit's bottom-left
    /// one.
    native void macMonitorBounds(int monitor, boolean workArea, int[] out);

    native int macMonitorDpi(int monitor);

    native int macMonitorScaleTimes100(int monitor);

    /// Sets the pointer cursor, as one of Component's cursor constants.
    ///
    /// Pushed from the event dispatch thread rather than pulled by AppKit,
    /// because resolving which component is under the pointer means reading the
    /// component tree, and that may only happen on the dispatch thread. AppKit's
    /// own cursorUpdate: is answered from the value this leaves behind.
    native void macSetCursor(int cursor);

    native int macMonitorForWindow(int slot);

    /// Names the window whose field is about to be edited, so the text session
    /// binds to it rather than to whichever window happens to be key.
    ///
    /// startEditingAsync() can open an editor in a window that is visible but not
    /// key, and inferring the owner from NSApp.keyWindow then attached the
    /// session to the wrong one: the intended field received the callbacks while
    /// keyboard and input-method ownership sat elsewhere. -1 means the main
    /// window.
    ///
    /// Takes the framework's window id, NOT the native slot: those are different
    /// numbers, and the Java side holds the id.
    /// Anchors the next picker or share popover in a named window instead of the
    /// key one, for a presentation the application opened rather than the user.
    /// Takes the framework's window id; -1 restores the default.
    native void macPresentationSetOwnerWindow(int windowId);

    /// The modifier keys held right now, as PointerEvent's mask: shift 1,
    /// control 2, alt 4, meta 8.
    native int macCurrentModifiers();

    native void macTextInputSetOwnerWindow(int windowId);

    /// Selects the whole text of the live editing session; nothing when none is active.
    native void macTextInputSelectAll();

    /// The live session's selection as start in the high 32 bits and end in the low,
    /// or -1 when no session is active.
    native long macTextInputSelection();

    native int macMonitorForMainWindow();

    native String macMonitorName(int monitor);

    /// Shows, updates or removes (null `argb`) the NSStatusItem. `argb` is the
    /// icon as packed ARGB pixels; `labels` are the menu items in order. Reports
    /// through MacImplementation.macTrayClicked / macTrayMenuItem.
    native void macSetTray(int[] argb, int width, int height, String tooltip, String[] labels);

    /// Registers a system wide hotkey through Carbon's RegisterEventHotKey,
    /// which needs no accessibility permission. Reports through
    /// MacImplementation.macHotkey.
    native boolean macRegisterHotkey(int id, int key, int modifiers);

    /// Removes a hotkey registered through macRegisterHotkey.
    native void macUnregisterHotkey(int id);
}
