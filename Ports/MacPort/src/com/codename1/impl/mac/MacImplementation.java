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

import com.codename1.impl.ios.IOSDesktopFiles;
import com.codename1.impl.ios.IOSImplementation;

/// The native macOS (AppKit) implementation.
///
/// It extends the iOS one rather than restating it, because the two ports share
/// far more than they differ: of the Objective-C behind `IOSNative`, roughly six
/// lines in seven touch no UIKit at all -- Foundation, CoreGraphics, CoreText,
/// Metal, AVFoundation, EventKit, CoreBluetooth, Network and Security are the
/// same frameworks on both platforms. What differs is the shell around them: the
/// application object, the windows, the event source, the text input client and
/// the menu bar. Those are what this class overrides.
///
/// #### Why the subclass has to be named in `@Concrete`
///
/// ParparVM devirtualizes every call made through a `CodenameOneImplementation`
/// reference straight to the class named in that annotation. Without
/// `mac = "com.codename1.impl.mac.MacImplementation"` on
/// `CodenameOneImplementation`, a macOS build binds all of them to
/// `IOSImplementation` and nothing here ever runs -- a green build with the port
/// inert. The annotation is the wiring, not documentation of it.
///
/// #### Why the native bindings stay in `com.codename1.impl.ios`
///
/// ParparVM also mangles the declaring package and class into every C symbol, so
/// moving `IOSNative` here would rename all 836 of its natives and oblige this
/// port to reimplement `IOSNative.m` rather than share it. That package is
/// therefore the Apple native-binding namespace rather than the iPhone package,
/// and it is shipped by both ports. Natives that genuinely cannot be shared live
/// on their own class instead: the Catalyst windowing ones on
/// `CatalystWindowNative`, which this port does not ship, and the AppKit ones on
/// `MacNative`, which the iOS port does not.
public class MacImplementation extends IOSImplementation {

    @Override
    public String getPlatformName() {
        return "mac";
    }

    /// macOS is a desktop, always -- unlike the iOS port, which has to ask the
    /// running process whether it happens to be a Catalyst app.
    @Override
    public boolean isDesktop() {
        return true;
    }

    /// @inheritDoc
    ///
    /// Desktop layers, not the inherited iPad ones.
    ///
    /// IOSImplementation.isTablet() answers `isDesktop() || ...`, and this port
    /// forces isDesktop() true, so the inherited implementation reported
    /// `tablet`, `ios`, `ipad`. Resources.openLayered then applied an
    /// application's iOS and iPad layers on a Mac and never its `_desktop.ovr`
    /// -- the wrong artwork on the one platform that has a desktop layer to
    /// apply.
    ///
    /// The JavaSE desktop port answers `desktop`, `tablet` for the same reason,
    /// and matching it means one override written for the desktop covers both.
    /// `mac` follows so a layer can name this port specifically, the way `ipad`
    /// does on iOS.
    @Override
    public String[] getPlatformOverrides() {
        return new String[] {"desktop", "tablet", "mac"};
    }

    /// @inheritDoc
    ///
    /// Aqua unless the application asks for an iOS theme by name. The port previously
    /// inherited IOSImplementation's chain, whose only choices are iOSModernTheme,
    /// iOS7Theme and iPhoneTheme, so a native Mac application installed an iPhone design
    /// language however its build hints were set. Bundling MacOSAquaTheme.res alongside
    /// them changed nothing on its own -- nothing loaded it.
    ///
    /// `modern` / `liquid` and `ios7` / `flat` stay meaningful and return null so the iOS
    /// chain handles them, which is how a project that deliberately wants the iOS look on
    /// macOS keeps it.
    @Override
    protected String nativeThemeResourceName(String mode) {
        if (mode == null || "auto".equals(mode) || "aqua".equals(mode) || "native".equals(mode)) {
            return "MacOSAquaTheme";
        }
        return null;
    }

    @Override
    protected String nativeFontName(String fontName) {
        // Aqua uses AppKit's regular weight and system italics. The iOS-style
        // modes deliberately retain their historical medium/Helvetica mapping;
        // changing those aliases would restyle existing modern-mode Mac apps.
        return nativeThemeResourceName(nativeThemeMode()) != null
                ? fontName : super.nativeFontName(fontName);
    }

    /// The natives this class needs directly. The window manager owns its own;
    /// density is asked for long before any secondary window exists.
    private final MacNative macNative = new MacNative();

    /// @inheritDoc
    @Override
    public boolean isFileAccessGrantRequired() {
        return IOSDesktopFiles.isSandboxed();
    }

    /// @inheritDoc
    @Override
    public String createFileAccessGrant(String path) {
        return isFileAccessGrantRequired() ? IOSDesktopFiles.bookmark(path) : super.createFileAccessGrant(path);
    }

    /// @inheritDoc
    @Override
    public String[] resolveFileAccessGrant(String token) {
        if (token == null || token.startsWith("file:") || token.startsWith("/")) {
            // a path stored by an unsandboxed build of the same app: nothing to resolve
            return super.resolveFileAccessGrant(token);
        }
        return IOSDesktopFiles.resolve(token);
    }

    /// @inheritDoc
    @Override
    public boolean isDefaultHandlerSupported() {
        return IOSDesktopFiles.isDefaultHandlerSupported();
    }

    /// @inheritDoc
    @Override
    public boolean isDefaultHandler(String type) {
        return IOSDesktopFiles.isDefaultHandler(type);
    }

    /// @inheritDoc
    @Override
    public boolean setDefaultHandler(String[] types) {
        return IOSDesktopFiles.setDefaultHandler(types);
    }

    /// A second binding for the static termination path, which has no instance
    /// to reach. MacNative holds no state -- it is a set of native bindings --
    /// so a second one costs nothing.
    private static final MacNative TERMINATION_NATIVE = new MacNative();

    /// @inheritDoc
    ///
    /// The main window shows the current form's modified state as the dot in its
    /// close button, and its file (`Form.getDocumentFile()`) as the title's proxy
    /// icon and Command-click folder menu, so both follow the form as the title does.
    @Override
    public void refreshNativeTitle() {
        super.refreshNativeTitle();
        syncDocumentWindow(getCurrentForm());
    }

    /// @inheritDoc
    ///
    /// The main window takes the shown form's file and modified state, so the home
    /// screen after a document shows neither.
    @Override
    public void setCurrentForm(com.codename1.ui.Form f) {
        super.setCurrentForm(f);
        syncDocumentWindow(f);
    }

    private void syncDocumentWindow(com.codename1.ui.Form f) {
        if (f != null && isDesktop() && !(f instanceof com.codename1.ui.Dialog)) {
            macNative.macWindowSetDocumentEdited(-1, f.isDocumentModified());
            macNative.macWindowSetRepresentedFile(-1, f.getDocumentFile());
        }
    }

    /// @inheritDoc
    ///
    /// From the monitor's backing scale, not from how wide the window is.
    ///
    /// The inherited iOS answer reads isTablet() -- true here -- and then treats
    /// any display at least 1100 pixels wide as a Retina iPad, so an ordinary 1x
    /// desktop window got DENSITY_VERY_HIGH and about twice the theme scaling it
    /// should have. A desktop's width says nothing about its density. This is the
    /// same rule the JavaSE desktop port applies to its own retina scale, so the
    /// two desktops agree.
    ///
    /// Deliberately not cached, unlike the iOS implementation: dragging a window
    /// between a Retina and a 1x monitor changes the answer, and a cached one
    /// would keep scaling for the display the application started on.
    @Override
    public int getDeviceDensity() {
        int scaleTimes100 = macNative.macMonitorScaleTimes100(
                Math.max(0, macNative.macMonitorForMainWindow()));
        if (scaleTimes100 <= 0) {
            return super.getDeviceDensity();
        }
        return scaleTimes100 > 150
                ? com.codename1.ui.Display.DENSITY_VERY_HIGH
                : com.codename1.ui.Display.DENSITY_MEDIUM;
    }

    /// @inheritDoc
    ///
    /// Scaled off the monitor rather than off the iPad constants.
    ///
    /// The inherited version picks a pixels-per-millimetre figure from the same
    /// width heuristic getDeviceDensity() used, so an ordinary 1x desktop window
    /// was handed the Retina-iPad constant and every millimetre-based dimension
    /// came out roughly twice its intended size. It cannot simply defer to the
    /// density-based mapping in CodenameOneImplementation either, because super
    /// here is IOSImplementation, which is the implementation being corrected.
    ///
    /// Five pixels per millimetre at 1x is what that mapping gives DENSITY_MEDIUM
    /// and is about right for a desktop display; a Retina Mac has twice the
    /// pixels in the same millimetre, so the scale multiplies it directly. Note
    /// this deliberately does NOT use macMonitorDpi(): NSDeviceResolution reports
    /// the backing store's nominal 72 or 144, not the physical density these
    /// units need.
    @Override
    public int convertToPixels(int dipCount, boolean horizontal) {
        int scaleTimes100 = macNative.macMonitorScaleTimes100(
                Math.max(0, macNative.macMonitorForMainWindow()));
        if (scaleTimes100 <= 0) {
            return super.convertToPixels(dipCount, horizontal);
        }
        return (int) Math.round(((double) dipCount) * 5.0 * scaleTimes100 / 100.0);
    }

    /// @inheritDoc
    ///
    /// The arrows, mapped the way every other desktop port maps them.
    ///
    /// CN1MacKeyCodeForEvent already emits the JavaSE convention -- -91 up, -92
    /// down, -93 left, -94 right -- but the inherited iOS implementation turns
    /// any code at or below -20 into its negation, so Up arrived as 91 and no
    /// GAME_* comparison in Form, Window or any list ever matched it. Keyboard
    /// focus traversal and arrow navigation therefore did nothing at all on this
    /// port. Anything else still gets the iOS answer, which is what the media
    /// keys rely on.
    ///
    /// Return is the fire key, as it is on JavaSE, but note the code differs:
    /// JavaSE emits -90 for VK_ENTER while CN1MacKeyCode emits 10, so 10 is what
    /// is mapped here. Without it Button.keyPressed()/keyReleased() -- which
    /// activate only on GAME_FIRE -- never fire, and the port can traverse to a
    /// button with the arrows but cannot press it.
    @Override
    public int getGameAction(int keyCode) {
        switch (keyCode) {
            case -91: return com.codename1.ui.Display.GAME_UP;
            case -92: return com.codename1.ui.Display.GAME_DOWN;
            case -93: return com.codename1.ui.Display.GAME_LEFT;
            case -94: return com.codename1.ui.Display.GAME_RIGHT;
            case 10: return com.codename1.ui.Display.GAME_FIRE;
            default: return super.getGameAction(keyCode);
        }
    }

    /// Names the window a component lives in, so a text session binds to it.
    ///
    /// The native side records the session's owner when it starts, and without
    /// this it would take the key window -- right when the user clicked into the
    /// field, wrong when the application called startEditingAsync() on a field
    /// in a window that is visible but not key. Only this class can answer it:
    /// the shared editing entry points take no window, and the component knows
    /// its own top level.
    private void nameEditingWindow(com.codename1.ui.Component cmp) {
        macNative.macTextInputSetOwnerWindow(ownerWindowId(cmp));
    }

    // Keep the native-only callback reachable to ParparVM's dead-code eliminator.
    private static boolean titleInsetsCallbackLink;

    /// AppKit published changed title metrics after an asynchronous query.
    public static void macTitleBarInsetsChanged() {
        if (!com.codename1.ui.Display.isInitialized()) {
            return;
        }
        com.codename1.ui.Display.getInstance().callSerially(new Runnable() {
            @Override
            public void run() {
                com.codename1.ui.Form form = com.codename1.ui.Display.getInstance().getCurrent();
                if (form != null) {
                    form.revalidate();
                    form.repaint();
                }
            }
        });
    }

    private boolean characterPaletteClaimed;

    /// @inheritDoc
    ///
    /// An application asks before it lists its own Emoji & Symbols entry, so the first
    /// question also takes the entry from AppKit, which otherwise adds a second one to any
    /// menu titled Edit.
    @Override
    public boolean isCharacterPaletteSupported() {
        if (!characterPaletteClaimed) {
            characterPaletteClaimed = true;
            macNative.macCharacterPalette(false);
        }
        return true;
    }

    /// @inheritDoc
    @Override
    public void showCharacterPalette() {
        macNative.macCharacterPalette(true);
    }

    /// @inheritDoc
    @Override
    public int[] getNativeWindowTitleBarInsets(com.codename1.ui.Component toolbar) {
        if (ownerWindowId(toolbar) != -2) {
            return null;
        }
        if (titleInsetsCallbackLink) {
            macTitleBarInsetsChanged();
        }
        int[] result = new int[5];
        macNative.macTitleBarInsets(result);
        return result;
    }

    /// @inheritDoc
    @Override
    public void setNativeWindowTitleBarRegions(com.codename1.ui.Component toolbar, int[] regions) {
        macNative.macSetTitleBarRegions(ownerWindowId(toolbar), regions);
    }

    /// Which surface the native side should treat as the owner of the next
    /// presentation or editing session.
    ///
    /// Three answers, not two. A component in a secondary Window gives that
    /// window's framework id. A component on the main Form gives -2, the main
    /// rendering surface: it has no Window and therefore no id, and answering
    /// "unknown" for it let the pending owner be cleared, which fell back to
    /// whichever window was key -- the wrong one in exactly the case worth
    /// naming, a picker opened for the main Form while a secondary window has
    /// focus. -1 is the only genuinely unknown case, a null source, and is the
    /// one entitled to fall back.
    ///
    /// -2 for the main window and -1 for none are the values createWindow()
    /// already uses for ownership, rather than a second convention.
    ///
    /// The value is the framework's window id, NOT the native slot: a slot is an
    /// index into the window table and is reused once a window is disposed,
    /// while an id belongs to the Window and starts at 1. Handing one where the
    /// other was expected named a different window, or none, and the ownership
    /// check then refused the field's keys.
    private static int ownerWindowId(com.codename1.ui.Component cmp) {
        if (cmp == null) {
            return -1;
        }
        com.codename1.ui.TopLevelContainer top = cmp.getTopLevelContainer();
        if (top instanceof com.codename1.ui.Window) {
            return ((com.codename1.ui.Window) top).getWindowId();
        }
        return -2;
    }

    /// @inheritDoc
    ///
    /// Names the source component's window so the popover anchors there.
    ///
    /// The coordinates handed to the native picker are relative to the source
    /// component's window, but the presentation anchored in the KEY window --
    /// right when the user tapped the Picker, wrong when the application opened
    /// one for a component in another visible window, which put the popover over
    /// the wrong window at unrelated coordinates.
    ///
    /// Hooked here rather than by overriding showNativePicker, because the
    /// owner is process-wide and the native presentation consumes it
    /// asynchronously. invokeAndBlock keeps the EDT live while a picker is up,
    /// so a second request is reachable, and the shared implementation answers
    /// that one "cancelled" without presenting anything. Staging before the
    /// call therefore let a request that was about to be refused overwrite the
    /// owner belonging to the picker still on screen -- anchoring it in the
    /// second window at coordinates measured in the first, or, if it had
    /// already presented, leaving a stale owner for the next presentation to
    /// pick up. This hook runs only for the request that took the slot.
    @Override
    protected void nativePickerAcquired(com.codename1.ui.Component source) {
        nameNextPresentationWindow(source);
    }

    /// Names the surface a component lives on for the next popover presentation.
    private void nameNextPresentationWindow(com.codename1.ui.Component cmp) {
        macNative.macPresentationSetOwnerWindow(ownerWindowId(cmp));
    }

    /// @inheritDoc
    ///
    /// Names the editing component's window before the shared path starts the
    /// session, which is what keeps a programmatic edit in a non-key window from
    /// binding the session to whichever window happens to be key.
    @Override
    public void editString(com.codename1.ui.Component cmp, int maxSize, int constraint,
            String text, int initiatingKeycode) {
        nameEditingWindow(cmp);
        super.editString(cmp, maxSize, constraint, text, initiatingKeycode);
    }

    /// @inheritDoc
    ///
    /// Finder's own icon, from NSWorkspace: the blue folder, a package's or a document's
    /// application icon.
    @Override
    public com.codename1.ui.Image getFileIcon(String path, int size) {
        if (size > 1024) {
            return null;
        }
        int[] argb = new int[size * size];
        if (!macNative.macFileIcon(path, size, argb)) {
            return null;
        }
        return com.codename1.ui.Image.createImage(argb, size, size);
    }

    /// @inheritDoc
    ///
    /// The AppKit session is the editor, so its selection is the one Cut, Copy and typing use.
    @Override
    public void selectAllNativeEditorText(com.codename1.ui.Component c) {
        if (isEditingText(c)) {
            macNative.macTextInputSelectAll();
        }
    }

    /// @inheritDoc
    @Override
    public int[] getNativeEditorSelection(com.codename1.ui.Component c) {
        if (!isEditingText(c)) {
            return null;
        }
        long packed = macNative.macTextInputSelection();
        if (packed < 0) {
            return null;
        }
        return new int[] {(int) (packed >>> 32), (int) (packed & 0xffffffffL)};
    }

    /// @inheritDoc
    ///
    /// As `#editString(com.codename1.ui.Component, int, int, String, int)`: the
    /// pure editor reaches the same session and needs the same owner.
    @Override
    public Object startTextInput(com.codename1.ui.TextInputClient client,
            com.codename1.ui.TextInputConfig config) {
        // TextInputClient declares no component accessor, but every client the
        // pure editor uses IS one -- EditField, CodeEditor, RichTextArea. A
        // client that is not leaves the owner unnamed and the native side falls
        // back to the key window, which is the old behaviour and no worse.
        nameEditingWindow(client instanceof com.codename1.ui.Component
                ? (com.codename1.ui.Component) client : null);
        return super.startTextInput(client, config);
    }

    /// @inheritDoc
    ///
    /// From the modifier state AppKit last reported, rather than the base
    /// implementation's unconditional false.
    ///
    /// These four are how application code asks what was held during a key
    /// press, and every one of them answered false on this port: the modifier
    /// mask reached pointer and wheel listeners but nothing else, so Shift-Tab
    /// was indistinguishable from Tab outside the native menu and text paths.
    /// The native side records the flags from key events AND from flagsChanged:,
    /// because a modifier pressed on its own produces no key event at all.
    @Override
    public boolean isShiftKeyDown() {
        return (macNative.macCurrentModifiers() & 1) != 0;
    }

    /// @inheritDoc
    ///
    /// See `#isShiftKeyDown()`.
    @Override
    public boolean isControlKeyDown() {
        return (macNative.macCurrentModifiers() & 2) != 0;
    }

    /// @inheritDoc
    ///
    /// Option is what Alt is called on a Mac keyboard. See `#isShiftKeyDown()`.
    @Override
    public boolean isAltKeyDown() {
        return (macNative.macCurrentModifiers() & 4) != 0;
    }

    /// @inheritDoc
    ///
    /// Command is Meta here. See `#isShiftKeyDown()`.
    @Override
    public boolean isMetaKeyDown() {
        return (macNative.macCurrentModifiers() & 8) != 0;
    }

    /// @inheritDoc
    ///
    /// False. A Mac reports one pointer, and this port only ever sends one.
    ///
    /// Every pointer path in METALView delivers a length of 1, because an NSEvent
    /// carries a single cursor location -- the trackpad's extra fingers arrive as
    /// gestures such as magnify, not as additional pointers. The inherited answer
    /// is an unconditional true earned by a touchscreen, so an application that
    /// asks before enabling a multi-touch interaction enabled one that can never
    /// be driven here.
    @Override
    public boolean isMultiTouch() {
        return false;
    }

    /// @inheritDoc
    ///
    /// False, because this port has no call detector to speak for.
    ///
    /// The inherited answer is an unconditional true, and it is earned there by
    /// applicationWillResignActive() setting the flag isInCall() returns -- on
    /// iOS, resigning active is how a call announces itself. This port routes
    /// that transition to macApplicationWillResignActive() instead, deliberately,
    /// because on a Mac it only means another application came to the front. So
    /// nothing ever sets the flag and isInCall() is permanently false. Claiming
    /// the capability while always answering "no call" is worse than declining
    /// it: a caller that checks first cannot tell the difference between a quiet
    /// line and a detector that never fires. Flip this when a macOS backend
    /// exists to set the flag.
    @Override
    public boolean isCallDetectionSupported() {
        return false;
    }

    /// @inheritDoc
    ///
    /// The reverse of `#getGameAction(int)`, so code that asks which key drives
    /// an action gets an answer rather than the inherited -1.
    @Override
    public int getKeyCode(int gameAction) {
        switch (gameAction) {
            case com.codename1.ui.Display.GAME_UP: return -91;
            case com.codename1.ui.Display.GAME_DOWN: return -92;
            case com.codename1.ui.Display.GAME_LEFT: return -93;
            case com.codename1.ui.Display.GAME_RIGHT: return -94;
            case com.codename1.ui.Display.GAME_FIRE: return 10;
            default: return super.getKeyCode(gameAction);
        }
    }

    /// @inheritDoc
    ///
    /// The duration variants as well as the shared list. CN1MacPickers builds an
    /// hours-only and a minutes-only field set, but Picker asks this before it
    /// calls showNativePicker() -- so while the inherited answer named only
    /// PICKER_TYPE_DURATION, both of those branches were unreachable and the
    /// lightweight spinner was shown instead. Native code that nothing can call
    /// is the failure this port has to be most careful about.
    @Override
    public boolean isNativePickerTypeSupported(int pickerType) {
        return pickerType == com.codename1.ui.Display.PICKER_TYPE_DURATION_HOURS
                || pickerType == com.codename1.ui.Display.PICKER_TYPE_DURATION_MINUTES
                || super.isNativePickerTypeSupported(pickerType);
    }

    /// @inheritDoc
    ///
    /// "macOS", not the inherited "iOS". getPlatformName() has reported "mac"
    /// since this port existed, but the documented property API is a second way
    /// to ask the same question and it still answered for the superclass -- so
    /// an application or a diagnostic that reads OS or Platform saw an iOS
    /// process and could pick iOS behaviour on a Mac. Every other key stays with
    /// IOSImplementation, which is the point of subclassing it.
    @Override
    public String getProperty(String key, String defaultValue) {
        if ("OS".equalsIgnoreCase(key) || "Platform".equalsIgnoreCase(key)) {
            return "macOS";
        }
        return super.getProperty(key, defaultValue);
    }

    /// @inheritDoc
    ///
    /// False, because nothing on this port can ever deliver it. The capability
    /// is a promise that `Lifecycle.onReceivedSharedContent()` will be called,
    /// and the single producer of that callback is the share-extension handler
    /// in `CodenameOne_GLAppDelegate.m` -- a UIKit source this build excludes,
    /// fed by an app extension the macOS builder deliberately does not generate.
    /// The AppKit URL handler is not a substitute: it delivers through `AppArg`
    /// and the `URLCallback` interface, which is a different API.
    ///
    /// Inheriting the iOS answer meant an application that gates its sharing UI
    /// on this waited for a callback that had no way to arrive -- worse than a
    /// missing feature, because it looks like one that is merely slow.
    @Override
    public boolean isReceiveSharedContentSupported() {
        return false;
    }

    /// @inheritDoc
    ///
    /// Answered by AVFoundation rather than assumed. The inherited answer is an
    /// unconditional true, which is wrong for a Mac with no camera attached, and
    /// this port used to answer an unconditional false, which was wrong for
    /// every Mac that has one.
    @Override
    public boolean hasCamera() {
        return MacCameraCapture.hasCamera();
    }

    /// Moves editing to the next or previous field, for Tab and Shift-Tab.
    ///
    /// Called from the text input path while a session owns the responder. Tab
    /// there used to end editing and report an editor action, which the pure
    /// editor reads as action 0 -- insert a newline -- so Tab typed a line break
    /// into a single line field instead of moving on, and Shift-Tab did the same
    /// thing forwards.
    ///
    /// Traversal comes from the form's own tab iterator, which is what decides
    /// the order everywhere else, so Tab here visits the fields in the order the
    /// framework already believes they are in.
    /// The low level camera backend, with a permission probe that asks rather
    /// than assumes -- see MacCameraImpl. The inherited one cannot: iOS resolves
    /// camera permission when the session runs and offers no synchronous query,
    /// so its probe returns success unconditionally and
    /// Camera.requestPermissions() reported granted even after a denial.
    @Override
    public com.codename1.impl.CameraImpl createCameraImpl() {
        return new MacCameraImpl();
    }

    /// This port draws its own controls, so the pointer cursor is its own to
    /// maintain: nothing in the framework pushes one down, and
    /// Component.setCursor() is documented as ignored wherever
    /// isSetCursorSupported() answers false. It answers true here.
    public boolean isSetCursorSupported() {
        return true;
    }

    /// The cursor last handed to AppKit, so an unchanged hover costs nothing.
    /// A mouse move fires continuously and the native call crosses to the main
    /// queue; setting the same cursor thousands of times a second is the kind of
    /// thing that shows up as a busy CPU on an idle app.
    private static int lastCursor = -1;

    /// Resolves the cursor for a hover and hands it to AppKit.
    ///
    /// Invoked from the rendering view's mouseMoved:, which cannot answer the
    /// question itself: the component under the pointer is found by walking the
    /// component tree, and that may only be read on the dispatch thread. So the
    /// walk is scheduled here and the answer is pushed back down.
    ///
    /// Resolved against the hovered WINDOW's own top level rather than
    /// Display.getCurrent(), for the reason the JavaSE port gives at the same
    /// point: a secondary window's components are the ones under this pointer,
    /// and reading the current form would answer about the wrong hierarchy.
    /// Delivers a deep link to the application ON THE EDT.
    ///
    /// Called from AppKit's main thread, both for a URL opened while running and
    /// for one replayed out of the cold-launch queue. The shared
    /// IOSImplementation.shouldApplicationHandleURL runs the application's
    /// URLCallback synchronously and then sets the AppArg property, which routes
    /// a URL-shaped value into Navigation.dispatchExternalUrl; off the EDT that
    /// uses callSeriallyAndWait. So calling it directly from here ran
    /// application UI code on the wrong thread, and a callback that touched
    /// BrowserComponent.setURL() reached the shared browser native's
    /// dispatch_sync back onto the main queue it was already occupying, which
    /// deadlocks outright.
    ///
    /// callSerially rather than callSeriallyAndWait, deliberately: this runs on
    /// the thread AppKit needs to keep servicing, and waiting for the EDT from
    /// it is the deadlock this exists to avoid.
    ///
    /// A macOS shim rather than a change to the shared method, so the iOS
    /// delegate keeps the behaviour it has today.
    /// Runs the termination lifecycle ON THE EDT, then tells AppKit it may
    /// finish quitting.
    ///
    /// applicationWillTerminate() calls the application's stop() and destroy()
    /// synchronously, and the delegate that used to invoke it ran on AppKit's
    /// main thread: ordinary UI cleanup raced the framework, and cleanup that
    /// touched BrowserComponent.setURL() reached the shared browser native's
    /// dispatch_sync back onto the main queue it was already occupying and
    /// deadlocked -- the application hanging on quit rather than closing.
    ///
    /// Blocking the main thread to wait for the EDT is not the alternative: it
    /// is the same deadlock from the other side. So the delegate answers
    /// NSTerminateLater and this hands the work to the EDT; when it is done,
    /// the native reply lets the quit proceed. cn1MacReplyToTermination is
    /// called from the EDT and does its own hop to the main queue.
    /// Quits through AppKit, so a programmatic exit runs the same lifecycle
    /// every other exit does.
    ///
    /// The inherited implementation is System.exit(0), which translates to the
    /// C exit() and takes the process down where it stands -- past
    /// applicationShouldTerminate:, so macRunTerminationLifecycle below never
    /// runs and the application's stop() and destroy() never happen. Cmd-Q and
    /// closing the window got that cleanup; Display.exitApplication() did not,
    /// which is the sort of difference that silently loses whatever an
    /// application saves in destroy().
    ///
    /// terminate: is the same request the Quit menu item sends, so every exit
    /// now takes one path: applicationShouldTerminate: defers with
    /// NSTerminateLater, the lifecycle runs on the EDT, and the reply lets
    /// AppKit finish.
    @Override
    public void exitApplication() {
        // the decision is made: applicationShouldTerminate: must not ask again
        quitApproved = true;
        TERMINATION_NATIVE.requestTerminate();
    }

    // set once a quit is decided (exitApplication, or every exit request listener agreed)
    private static boolean quitApproved;

    /// Whether a quit may run its lifecycle now. Asked synchronously by
    /// applicationShouldTerminate: on AppKit's main thread, so it reads fields and
    /// nothing else. False while the application has exit request listeners that
    /// were not asked yet: the native side then cancels this termination and calls
    /// `#macQuitRequested()`, which asks them on the EDT and quits again if they
    /// agree. Answering NSTerminateLater and asking inside it instead would run the
    /// listeners' dialogs in AppKit's modal termination run loop.
    ///
    /// #### Returns
    ///
    /// true when the termination may proceed
    public static boolean macQuitApproved() {
        if (quitApproved || !com.codename1.ui.Display.isInitialized()) {
            return true;
        }
        com.codename1.ui.Display d = com.codename1.ui.Display.getInstance();
        return d == null || !d.hasExitRequestListeners();
    }

    /// A Cmd-Q, the Dock's Quit or the main window's close button, cancelled by the
    /// native side until the exit request listeners agree. See `#macQuitApproved()`.
    public static void macQuitRequested() {
        final com.codename1.ui.Display d = com.codename1.ui.Display.getInstance();
        d.callSerially(new Runnable() {
            @Override
            public void run() {
                // the close button has already taken the window away, and a listener's
                // dialog shows in it
                d.restoreMinimizedApplication();
                if (d.requestExit()) {
                    quitApproved = true;
                    TERMINATION_NATIVE.requestTerminate();
                }
            }
        });
    }

    public static void macRunTerminationLifecycle() {
        if (!com.codename1.ui.Display.isInitialized()) {
            TERMINATION_NATIVE.replyToTermination();
            return;
        }
        com.codename1.ui.Display d = com.codename1.ui.Display.getInstance();
        if (d == null || d.isEdt()) {
            IOSImplementation.applicationWillTerminate();
            TERMINATION_NATIVE.replyToTermination();
            return;
        }
        d.callSerially(new Runnable() {
            @Override
            public void run() {
                try {
                    IOSImplementation.applicationWillTerminate();
                } finally {
                    // Always replied to, including when the application's own
                    // destroy() throws: a quit that never completes because
                    // cleanup failed is worse than a quit that loses the tail
                    // of that cleanup.
                    TERMINATION_NATIVE.replyToTermination();
                }
            }
        });
    }

    public static void macDeliverUrl(final String url) {
        if (url == null) {
            return;
        }
        if (com.codename1.ui.Display.isInitialized()
                && !com.codename1.ui.Display.getInstance().isEdt()) {
            com.codename1.ui.Display.getInstance().callSerially(new Runnable() {
                @Override
                public void run() {
                    IOSImplementation.shouldApplicationHandleURL(url, null);
                }
            });
            return;
        }
        // Already on the EDT, or Display is not up yet and callSerially has
        // nowhere to queue: deliver inline, which is what the caller did before.
        IOSImplementation.shouldApplicationHandleURL(url, null);
    }

    public static void macHoverCursor(final int windowId, final int x, final int y) {
        com.codename1.ui.Display.getInstance().callSerially(new Runnable() {
            @Override
            public void run() {
                com.codename1.ui.TopLevelContainer top = windowId > 0
                        && com.codename1.ui.Desktop.isSupported()
                        ? com.codename1.ui.Desktop.getInstance().windowById(windowId)
                        : com.codename1.ui.Display.getInstance().getCurrent();
                int cursor = com.codename1.ui.Component.DEFAULT_CURSOR;
                if (top != null && top.isEnableCursors()) {
                    com.codename1.ui.Component cmp = top.asContainer().getComponentAt(x, y);
                    if (cmp != null) {
                        cursor = cmp.getCursor();
                    }
                }
                if (cursor != lastCursor) {
                    lastCursor = cursor;
                    new MacNative().macSetCursor(cursor);
                }
            }
        });
    }

    public static void macTraverseTextEditing(final boolean forward) {
        com.codename1.ui.Display.getInstance().callSerially(new Runnable() {
            @Override
            public void run() {
                // The focused WINDOW first, then the current form.
                //
                // A secondary Window keeps its own focus and its own traversal
                // order, and is not a Form: reading Display.getCurrent() gave the
                // main form while the user was typing in a window, so Tab either
                // moved focus in the wrong top level or found nothing to move.
                // getComponentForm() is null inside a Window for the same reason,
                // which is why the target is resolved from the top level itself
                // rather than from the component.
                com.codename1.ui.Window window =
                        com.codename1.ui.Desktop.isSupported()
                            ? com.codename1.ui.Desktop.getInstance().getFocusedWindow() : null;
                com.codename1.ui.Component current;
                com.codename1.ui.Form.TabIterator it;
                if (window != null) {
                    current = window.getFocused();
                    if (current == null) {
                        return;
                    }
                    it = window.getTabIterator(current);
                } else {
                    com.codename1.ui.Form form =
                            com.codename1.ui.Display.getInstance().getCurrent();
                    current = form == null ? null : form.getFocused();
                    if (current == null) {
                        return;
                    }
                    it = form.getTabIterator(current);
                }
                if (it == null) {
                    return;
                }
                com.codename1.ui.Component target = forward ? it.getNext() : it.getPrevious();
                if (target == null || !target.isFocusable()) {
                    return;
                }
                target.requestFocus();
                // Editing follows focus, which is what Tab means in a form being
                // filled in. A component with no editor treats this as a no-op,
                // so a Tab landing on a button simply focuses it.
                target.startEditingAsync();
            }
        });
    }

    /// @inheritDoc
    ///
    /// Driven from the portable camera session rather than from a native picker.
    ///
    /// The inherited implementation drives UIImagePickerController, the UIKit
    /// modal capture UI, and macOS has no such class -- which is what this port
    /// used to report "no camera" for. It does not need one: com.codename1.camera
    /// is the same AVFoundation bridge on both platforms, so the modal API is
    /// served by driving the low level one. See MacCameraCapture.
    @Override
    public void capturePhoto(com.codename1.ui.events.ActionListener response) {
        MacCameraCapture.capturePhoto(response);
    }

    /// @inheritDoc
    ///
    /// As `#capturePhoto(com.codename1.ui.events.ActionListener)`, recording to a
    /// file through the same session.
    @Override
    public void captureVideo(com.codename1.ui.events.ActionListener response) {
        MacCameraCapture.captureVideo(response);
    }

    /// @inheritDoc
    ///
    /// The constrained overload, overridden as well because the two do not reach
    /// each other here. The iOS port routes the no-constraint call INTO this one,
    /// so overriding only the other left an application calling
    /// Capture.captureVideo(constraints, ...) dispatched to the inherited UIKit
    /// path -- which checks INCLUDE_CAMERA_USAGE, a define this builder never
    /// sets, and threw the iOS build-hint exception rather than recording.
    ///
    /// The constraints themselves are not applied: the session records at the
    /// device's own settings, and VideoCaptureConstraints documents that a
    /// platform may return something other than what was asked for. Reporting a
    /// video the caller can use is better than refusing one because a preferred
    /// size could not be honoured.
    @Override
    public void captureVideo(com.codename1.capture.VideoCaptureConstraints constraints,
            com.codename1.ui.events.ActionListener response) {
        MacCameraCapture.captureVideo(response);
    }

    /// @inheritDoc
    ///
    /// Null until there is an AppKit 3D backend. The inherited answer is
    /// non-null whenever Metal rendering is on, which it always is here, so
    /// isGpuSupported() said yes -- and then createPeer() returned null every
    /// time, because gl3dCreateContext is one of the CN1AppKitGL3D stubs and
    /// answers 0. An application checking the capability took its GPU path and
    /// got no surface, rather than taking the fallback it has for platforms
    /// without one.
    ///
    /// A real implementation over MTKView is a separate piece of work, and the
    /// stubs say so where they are defined.
    @Override
    public com.codename1.impl.gpu.GpuImplementation getGpuImplementation() {
        return null;
    }

    /// @inheritDoc
    ///
    /// False. This port delivers mouse and trackpad events, not touch, and the
    /// inherited answer is an unconditional true because every other consumer of
    /// IOSImplementation is a touch device.
    ///
    /// Display caches it once, so a Mac build came up with every touch-only
    /// behaviour selected -- command, spinner, map, focus and scrollbar paths
    /// all pick their variant from this.
    @Override
    public boolean isTouchDevice() {
        return false;
    }

    /// @inheritDoc
    ///
    /// A Mac has no SMS. sendSMS() is a no-op on this port, and the inherited
    /// answer said SMS_INTERACTIVE -- so an application offered a compose path
    /// that silently did nothing. The macOS chapter promises Display reports it
    /// unsupported, which is now true.
    @Override
    public int getSMSSupport() {
        return com.codename1.ui.Display.SMS_NOT_SUPPORTED;
    }

    /// @inheritDoc
    ///
    /// False: a desktop window has no orientation to lock, lockOrientation is a
    /// no-op here, and the macOS chapter promises this reads as unsupported.
    /// The inherited answer excludes only the watch and the TV.
    @Override
    public boolean canForceOrientation() {
        return false;
    }

    /// @inheritDoc
    ///
    /// False: there is no contacts backend on this port. The shared
    /// implementation is the legacy AddressBook C API, which does not exist on
    /// macOS -- the Catalyst slice already undefines the gate for the same
    /// reason -- and no Contacts.framework backend has been written.
    ///
    /// Reported rather than left at the inherited true so an application that
    /// checks before reading contacts takes its unsupported path, instead of
    /// calling in and receiving an iOS build-hint exception.
    @Override
    public boolean isContactsPermissionGranted() {
        return false;
    }

    private AppKitWindowManager windowManager;

    /// @inheritDoc
    ///
    /// Unconditional here. The iOS port has to read
    /// `UIApplicationSupportsMultipleScenes` back out of the bundle before it can
    /// offer windows, because on Mac Catalyst that key is what decides whether a
    /// second scene can be activated at all. AppKit is multi-window natively,
    /// with no manifest key and no opt-in, so there is nothing to consult and no
    /// build that could answer differently.
    @Override
    public com.codename1.impl.WindowManager getWindowManager() {
        if (windowManager == null) {
            windowManager = new AppKitWindowManager(this);
        }
        return windowManager;
    }

    /// Called by CN1MacTray.m on the AppKit main thread when the status item is
    /// clicked while it has no menu.
    public static void macTrayClicked() {
        if (com.codename1.ui.Display.isInitialized()) {
            com.codename1.ui.Display.getInstance().callSerially(new DesktopEvent(0, 0));
        }
    }

    /// Called by CN1MacTray.m on the AppKit main thread when a tray menu item
    /// is chosen.
    public static void macTrayMenuItem(int index) {
        if (com.codename1.ui.Display.isInitialized()) {
            com.codename1.ui.Display.getInstance().callSerially(new DesktopEvent(1, index));
        }
    }

    /// Called by CN1MacTray.m on the AppKit main thread when a registered
    /// hotkey is pressed.
    public static void macHotkey(int id) {
        if (com.codename1.ui.Display.isInitialized()) {
            com.codename1.ui.Display.getInstance().callSerially(new DesktopEvent(2, id));
        }
    }

    /// Delivers a tray or hotkey event on the EDT.
    private static final class DesktopEvent implements Runnable {
        private final int kind;
        private final int value;

        DesktopEvent(int kind, int value) {
            this.kind = kind;
            this.value = value;
        }

        @Override
        public void run() {
            if (kind == 0) {
                com.codename1.desktop.SystemTray.fireClicked();
            } else if (kind == 1) {
                com.codename1.desktop.SystemTray.fireMenuItem(value);
            } else {
                com.codename1.desktop.GlobalHotkeys.fireHotkey(value);
            }
        }
    }

    @Override
    protected com.codename1.impl.FeaturePlatforms createFeaturePlatforms() {
        return new com.codename1.impl.FeaturePlatforms(null, new MacDesktopIntegrationPlatform(), null, null);
    }

    private final class MacDesktopIntegrationPlatform extends com.codename1.impl.DesktopIntegrationPlatform {

        /// @inheritDoc
        @Override
        public boolean isSystemTraySupported() {
            return true;
        }

        /// @inheritDoc
        @Override
        public void setSystemTray(com.codename1.ui.Image icon, String tooltip, String[] menuLabels) {
            if (icon == null) {
                macNative.macSetTray(null, 0, 0, null, null);
                return;
            }
            macNative.macSetTray(icon.getRGB(), icon.getWidth(), icon.getHeight(), tooltip,
                    menuLabels == null ? new String[0] : menuLabels);
        }

        /// @inheritDoc
        @Override
        public boolean isHotkeySupported() {
            return true;
        }

        /// @inheritDoc
        @Override
        public boolean isHotkeyGlobal() {
            return true;
        }

        /// @inheritDoc
        @Override
        public boolean registerHotkey(int id, int key, int modifiers) {
            return macNative.macRegisterHotkey(id, key, modifiers);
        }

        /// @inheritDoc
        @Override
        public void unregisterHotkey(int id) {
            macNative.macUnregisterHotkey(id);
        }
    }
}
