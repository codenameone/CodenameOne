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
package com.codename1.impl.windows;

/**
 * Java side of the Win32 native bridge for the Windows port. Every {@code
 * native} method here has a matching ParparVM-mangled C function in the port's
 * {@code nativeSources} (Win32, Direct2D/DirectWrite, WIC, WinHTTP), translated
 * and linked by ParparVM's "windows" clean-target build. All methods are static
 * so the C signature is simply {@code (CODENAME_ONE_THREAD_STATE, args...)} with
 * no implicit {@code this}.
 *
 * <p>Peers (render targets, fonts, images, files, connections) are opaque
 * native pointers passed across as {@code long}; 0 means none/failure.</p>
 */
public final class WindowsNative {
    private WindowsNative() {
    }

    /* ---------------------------------------------------------- lifecycle */

    /** Writes a line to the native debug log (OutputDebugString + stderr). */
    public static native String nativeThemeSettings();

    public static native void nativeLog(String message);

    /**
     * True when the user has chosen the dark app theme.
     *
     * Reads AppsUseLightTheme under
     * HKCU\Software\Microsoft\Windows\CurrentVersion\Themes\Personalize, which is
     * the value the Settings app writes and the one every Windows application reads.
     * Note the inversion: the value is "use LIGHT", so 0 means dark and a missing value
     * means light, which is the pre-Windows-10 default.
     */
    public static native boolean systemUsesDarkTheme();

    /* ------------------------------------------------------------- VideoIO */
    /** True when the Media Foundation backend for VideoIO is available (MFStartup ok). */
    public static native boolean videoBackendAvailable();
    /** True when the Media Foundation H.265/HEVC encoder MFT is present. */
    public static native boolean videoSupportsHEVC();
    // Reader (IMFSourceReader). The peer owns the source reader; metadata getters are cheap.
    public static native long videoReaderOpen(String path);
    public static native int videoReaderWidth(long peer);
    public static native int videoReaderHeight(long peer);
    public static native long videoReaderDuration(long peer);
    public static native float videoReaderFrameRate(long peer);
    public static native boolean videoReaderHasVideo(long peer);
    public static native boolean videoReaderHasAudio(long peer);
    public static native int videoReaderAudioSampleRate(long peer);
    public static native int videoReaderAudioChannels(long peer);
    /** Frame accurate decode (SetCurrentPosition + read) to width*height*4 RGBA bytes, or null. */
    public static native byte[] videoReaderFrameAt(long peer, long ms);
    /** Decodes the whole audio track to interleaved signed 16-bit little-endian PCM, or null. */
    public static native byte[] videoReaderReadAudio(long peer);
    public static native void videoReaderClose(long peer);
    // Writer (IMFSinkWriter). Streaming: configure once, write samples, finalize.
    public static native long videoWriterOpen(String outPath, boolean hevc, int width, int height, float fps,
            int videoBitRate, int gop, boolean hasAudio, int audioBitRate, int sampleRate, int channels);
    public static native void videoWriterFrame(long peer, byte[] rgba, int width, int height, long ptsMs);
    public static native void videoWriterAudio(long peer, byte[] pcm, int sampleRate, int channels, long ptsMs);
    public static native boolean videoWriterClose(long peer);

    /**
     * True when the CN1_FAULT_SELFTEST environment variable is set. Read via the
     * Win32 environment (the clean target does not translate System.getenv), it
     * gates the launcher's deterministic check that a null deref surfaces as a
     * catchable NullPointerException through the native fault handler.
     */
    public static native boolean faultSelfTestEnabled();

    /* ----------------------------------------- crash protection */
    // Pairs with cn1_windows_crash_protection.c. crashProtectionInstall is
    // idempotent; SetUnhandledExceptionFilter catches every SEH-raised
    // fault (access violation, stack overflow, divide-by-zero, illegal
    // instruction) and signal() catches the abort()/raise() paths the
    // CRT exposes. Stderr is spliced into a 32 KB ring buffer so the
    // OutputDebugString / fprintf chatter leading up to the crash makes
    // it into the GitHub issue body.
    public static native void crashProtectionInstall();
    public static native String crashProtectionLogSnapshot();
    public static native String crashProtectionConsumePending();

    /* ----------------------------------------- BrowserComponent (WebView2) */

    /** True when WebView2 is compiled in (the SDK was present at build time). */
    public static native boolean browserSupported();

    /** Creates a WebView2-backed browser peer; returns an opaque native handle. */
    public static native long browserCreate(int width, int height);

    /**
     * Re-hosts the browser in the given window. A BrowserComponent is routinely
     * constructed while detached, so the window it belongs to is only known once the
     * component is initialized in its real hierarchy.
     */
    public static native void browserSetHost(long peer, int slot);

    public static native void browserSetHtml(long peer, String html);

    public static native void browserSetUrl(long peer, String url);

    public static native void browserExecute(long peer, String js);

    public static native void browserSetBounds(long peer, int x, int y, int w, int h);

    /** Next queued browser event ("LOAD" or "NAV|<url>"), or null when none. */
    public static native String browserPollEvent(long peer);

    /** PNG bytes of the current WebView2 content, or null if not captured yet. */
    public static native byte[] browserCapturePng(long peer);

    public static native void browserDestroy(long peer);

    /** Creates the main window plus the Direct2D/DirectWrite/WIC factories. */
    public static native void initDisplay(String title, int width, int height);

    public static native int getDisplayWidth();

    public static native int getDisplayHeight();

    /**
     * Fills {left, top, right, bottom} with the pixels to keep clear at each edge
     * of the main window and returns true, or returns false when there is no such
     * area. Only the UWP (Xbox) build has one: a television may crop its edges.
     */
    public static native boolean safeAreaInsets(int[] out);

    /** Real horizontal screen DPI (96 == 100% scale). */
    public static native int screenDpi();

    /** The window's graphics peer (a Direct2D render target wrapper). */
    public static native long getWindowGraphics();

    /** Presents the given dirty rectangle of the window's back buffer. */
    public static native void flushGraphics(long graphics, int x, int y, int width, int height);

    /**
     * Sets the 2D affine transform on the graphics' Direct2D render target. The
     * six values are the Codename One affine (m00,m10,m01,m11,m02,m12).
     */
    public static native void setTransform(long graphics, float m00, float m10, float m01,
            float m11, float m02, float m12);

    /**
     * Drains one queued input event into {@code out}
     * ([type, x, y, keyCode, windowId]); returns true if an event was dequeued.
     * See the {@code CN1_EVENT_*} constants in cn1_windows.h for the type codes.
     *
     * <p>{@code windowId} is zero for the application's main window, which is every
     * event this port produced before desktop windows existed. A shorter array is
     * still accepted and simply drops the trailing fields.</p>
     */
    public static native boolean pollEvent(int[] out);

    // ---- native menu bar (cn1_windows_menu.cpp) ------------------------------

    /**
     * Rebuilds the window's native menu bar from one encoded row per command:
     * {@code "<menuHint>\t<label>\t<shortcutKeyChar>\t<shortcutModifiers>\t<commandId>"},
     * rows separated by {@code '\n'}.
     *
     * <p>The same encoding IOSImplementation uses for the macOS menu, deliberately: the
     * three ParparVM desktop ports share it so a second format is not a second thing to
     * keep in step with Command's placement constants.</p>
     *
     * <p>An empty or null spec removes the menu bar. A selection comes back as a
     * {@code CN1_EVENT_MENU_COMMAND} through pollEvent carrying the command id, so the
     * command runs on the EDT rather than on the message pump.</p>
     */
    public static native void menuSetCommands(String spec);

    /// The modifier keys held down right now, as a bitmask: 1 shift, 2 control, 4 alt.
    ///
    /// Queried on demand rather than carried on each key event, the way the macOS port does
    /// it. A modifier pressed on its own produces no key event at all, so a value latched
    /// from the last key event would be stale exactly when it is asked for -- and Shift-Tab
    /// asks while Shift is held and Tab is the key that arrived.
    public static native int currentModifiers();

    // ---- additional desktop windows (cn1_windows_desktopwindow.cpp) ----------
    //
    // A window is addressed by the slot index returned from desktopWindowCreate;
    // the windowId passed in is the framework's own id, which the native layer
    // stores and echoes back on every event so input can be routed without a
    // lookup on the pump thread.

    /** Creates a hidden native window; returns its slot, or -1 on failure. */
    public static native int desktopWindowCreate(int windowId, String title, int x, int y,
            int width, int height, boolean decorated, boolean resizable, int ownerSlot,
            boolean positionSet);

    /** Destroys a native window and releases its render target. */
    public static native void desktopWindowDestroy(int slot);

    /** Maps or unmaps a native window. */
    public static native void desktopWindowShow(int slot, boolean visible);

    /// Sets the MAIN window's title. The desktopWindow* family above addresses secondary
    /// Window peers by slot; this is the one the form title goes to in desktop "native"
    /// title-bar mode, where the CN1 title area is suppressed. A no-op when headless.
    public static native void mainWindowSetTitle(String title);
    public static native void mainWindowTitleBarInsets(int[] result);
    public static native void mainWindowTitleBarRegions(int[] regions);

    public static native void desktopWindowSetTitle(int slot, String title);

    public static native void desktopWindowSetBounds(int slot, int x, int y, int width, int height);

    /** Fills {@code out} with x, y, width and height in desktop coordinates. */
    public static native void desktopWindowGetBounds(int slot, int[] out);

    public static native boolean mainWindowGetBounds(int[] out);

    /** Width of the window's drawable area in pixels. */
    public static native int desktopWindowGetWidth(int slot);

    /** Height of the window's drawable area in pixels. */
    public static native int desktopWindowGetHeight(int slot);

    /**
     * The window's CN1Graphics pointer. Also applies any resize the pump thread
     * recorded, on the calling (drawing) thread and between frames.
     */
    public static native long desktopWindowGraphics(int slot);

    public static native void desktopWindowSetResizable(int slot, boolean resizable);

    /// Adds or removes the window's title bar and border.
    public static native void desktopWindowSetDecorated(int slot, boolean decorated);

    public static native void desktopWindowSetAlwaysOnTop(int slot, boolean onTop);

    /** The smallest frame the user may drag the window to; 0 clears the constraint. */
    public static native void desktopWindowSetMinimumSize(int slot, int width, int height);

    /** Applies WS_EX_TOOLWINDOW, keeping a palette out of the task bar and Alt-Tab. */
    public static native void desktopWindowSetUtility(int slot, boolean utility);

    /** Enables or disables input, which is how native modality is applied. */
    public static native void desktopWindowSetEnabled(int slot, boolean enabled);

    /** Enables or disables the main window, for an application-modal window. */
    public static native void mainWindowSetEnabled(boolean enabled);

    public static native void desktopWindowFocus(int slot);

    /** 0 restores, 1 minimizes, 2 toggles maximized. */
    public static native void desktopWindowSetState(int slot, int state);

    // ---- monitors ----

    public static native int monitorCount();

    public static native int primaryMonitor();

    /** Fills {@code out} with a monitor's bounds, or its work area when asked. */
    public static native void monitorBounds(int monitor, boolean workArea, int[] out);

    public static native int monitorDpi(int monitor);

    /** The monitor a window currently sits on. */
    public static native int monitorForWindow(int slot);

    /// The monitor the application's main window sits on. The main window has no
    /// desktop-window slot, so `#monitorForWindow(int)` cannot answer for it.
    public static native int monitorForMainWindow();

    /** Rebuilds the Windows UI Automation virtual fragment tree. */
    public static native void accessibilityBegin();
    public static native void accessibilityNode(long id, long parentId, String role, String label,
            String description, String value, int x, int y, int width, int height, int stateFlags);
    public static native void accessibilityAction(long nodeId, String actionId, int actionHash, String label);
    public static native void accessibilityEnd(int changeType);

    /**
     * True when an integrated or external touch digitizer is present, used for
     * {@code Display.isTouchScreen()} (queries GetSystemMetrics(SM_DIGITIZER)).
     */
    public static native boolean isTouchDevice();

    public static native boolean isHighContrastEnabled();

    public static native boolean isReduceMotionEnabled();

    public static native boolean isScreenReaderEnabled();

    /**
     * Parks the calling (main) thread to keep the process alive in headless
     * screenshot mode, where there is no window message loop. The EDT exits the
     * process via {@link #headlessTick()} once the screenshot has been written.
     */
    public static native void runHeadlessLoop();

    /** Terminates the process with the given exit code. */
    public static native void exitProcess(int code);

    /** Sleeps the calling thread for the given milliseconds (native Sleep). */
    public static native void sleepMillis(int millis);

    /**
     * Parks the calling (main) thread for up to {@code timeoutMillis} to keep the
     * process alive while worker threads run, then force-exits. Callers exit
     * early via {@link #exitProcess(int)} when their async work completes.
     */
    public static native void parkMainThread(int timeoutMillis);

    /**
     * Pumps one batch of Win32 messages on the calling thread. Blocks for the
     * next window message, dispatches it (and any already-queued burst), then
     * returns so the caller can drain the translated input into Codename One on
     * this thread -- which wakes the EDT. Must be called on the thread that
     * created the window (the app's main thread, after Display.init). Returns
     * {@code false} once the window has closed and the loop should stop.
     *
     * @see WindowsImplementation#runMainEventLoop()
     */
    public static native boolean pumpMessages();

    /**
     * Creates an offscreen (WIC-backed) Direct2D graphics target of the given
     * size. Used for headless rendering and the screenshot tests; draws go
     * through the same graphics bridge as the on-screen target.
     */
    public static native long createOffscreenGraphics(int width, int height);

    /** Encodes the offscreen target behind {@code graphics} to a PNG file. */
    public static native boolean saveGraphicsToPng(long graphics, String path);

    /**
     * Enables headless screenshot mode (call before {@code initDisplay}): the
     * display renders into an offscreen WIC bitmap of the given size and, once
     * the UI has painted and settled, the bitmap is written to {@code path} and
     * the process exits. Lets CI capture a deterministic PNG with no window.
     */
    public static native void enableHeadlessScreenshot(String path, int width, int height);

    /**
     * Enables offscreen-capture mode for the long-running cn1ss WebSocket
     * screenshot suite (call before {@code initDisplay}). A hidden window is
     * still created -- so the message pump, DPI and exact client size match a
     * normal run -- but the EDT paints into an offscreen WIC bitmap of that
     * client size, so {@link #captureWindowToPngBytes()} returns a real rendered
     * frame every time instead of falling back to a per-screenshot mutable-image
     * repaint (the expensive step that stalled the slow windows-11-arm runner
     * mid-suite). Unlike {@link #enableHeadlessScreenshot} there is no auto-exit.
     */
    public static native void enableOffscreenCapture();

    /**
     * Encodes a {@code width*height} block of straight-alpha ARGB pixels (CN1
     * getRGB layout) to PNG and returns the bytes. Backs the port's ImageIO.
     */
    public static native byte[] encodeArgbToPng(int[] argb, int width, int height);

    /**
     * Encodes the current window render target to PNG bytes. In headless /
     * offscreen mode the target is a WIC bitmap the EDT paints into, so this is
     * a deterministic snapshot of the rendered UI (the proven render path) for
     * the cn1ss WebSocket sink. 0-length/null on failure.
     */
    public static native byte[] captureWindowToPngBytes();

    /**
     * PNG bytes of one secondary window's client area, or null when it cannot be
     * read. Unlike {@link #captureWindowToPngBytes()} this is a real readback of
     * what the window is showing, native peers and editors included -- a secondary
     * window draws into an ID2D1HwndRenderTarget, which has no WIC bitmap behind it,
     * so it is captured through PrintWindow rather than through the encoder.
     *
     * @param slot the window's slot in the native window table
     * @return the PNG bytes, or null
     */
    public static native byte[] captureDesktopWindowToPngBytes(int slot);

    /* ----------------------------------------------------- graphics state */

    public static native int getColor(long graphics);

    public static native void setColor(long graphics, int rgb);

    public static native void setAlpha(long graphics, int alpha);

    public static native int getAlpha(long graphics);

    public static native void setNativeFont(long graphics, long font);

    public static native int getClipX(long graphics);

    public static native int getClipY(long graphics);

    public static native int getClipWidth(long graphics);

    public static native int getClipHeight(long graphics);

    public static native void setClip(long graphics, int x, int y, int width, int height);

    /** Issue #5273: records the current paintDirty flush region on the window
     *  graphics so a rect clip set while a component paints is confined to it
     *  (see WindowsImplementation.setPaintDirtyRegionClip). width/height == 0
     *  disables the clamp. */
    public static native void setFlushRect(long graphics, int x, int y, int width, int height);

    public static native void clipRect(long graphics, int x, int y, int width, int height);

    /** Sets the clip to an arbitrary screen-space polygon/path (flattened, same
     *  encoding as {@link #fillShape}). Used for clipRect under a transform and
     *  setClip(Shape). */
    public static native void setClipShape(long graphics, float[] coords, int[] types, int typeCount, int windingRule);

    /* ---------------------------------------------------------- drawing */

    public static native void drawLine(long graphics, int x1, int y1, int x2, int y2);

    public static native void fillRect(long graphics, int x, int y, int width, int height);

    public static native void drawRect(long graphics, int x, int y, int width, int height);

    public static native void drawRoundRect(long graphics, int x, int y, int width, int height, int arcWidth, int arcHeight);

    /** Fills an arbitrary path. {@code types} are segment ops (0=move,1=line,
     *  2=quad,3=cubic,4=close); {@code coords} is the packed coordinate stream
     *  they index. windingRule: 0=even-odd, 1=non-zero. */
    public static native void fillShape(long graphics, float[] coords, int[] types, int typeCount, int windingRule);

    /** Strokes an arbitrary path (see {@link #fillShape}) with the given line width. */
    public static native void drawShape(long graphics, float[] coords, int[] types, int typeCount, int windingRule, float lineWidth);

    public static native void fillRoundRect(long graphics, int x, int y, int width, int height, int arcWidth, int arcHeight);

    public static native void fillArc(long graphics, int x, int y, int width, int height, int startAngle, int arcAngle);

    public static native void drawArc(long graphics, int x, int y, int width, int height, int startAngle, int arcAngle);

    public static native void drawString(long graphics, String str, int x, int y);

    public static native void drawImage(long graphics, long image, int x, int y);

    public static native void drawImageScaled(long graphics, long image, int x, int y, int width, int height);

    public static native void drawRGB(long graphics, int[] rgbData, int offset, int x, int y, int width, int height, boolean processAlpha);

    /* ----------------------------------------------------------- fonts */

    public static native long createFont(int face, int style, int size);

    public static native long getDefaultFont();

    public static native int stringWidth(long font, String str);

    public static native int charWidth(long font, char c);

    public static native int charsWidth(long font, char[] chars, int offset, int length);

    public static native int fontHeight(long font);

    /// Pixels from the top of a line to the baseline drawString draws on.
    public static native int fontAscent(long font);

    /**
     * Resolves a TrueType/native font name to a DirectWrite family and returns a
     * font peer. {@code native:} scheme names map to the platform UI family;
     * other names are treated as literal families. {@code fileName} is the CN1
     * fallback path, unused on Windows. 0 means failure.
     */
    public static native long loadTrueTypeFont(String fontName, String fileName);

    /**
     * Loads a bundled TrueType font from its bytes (read out of the exe's embedded
     * PE resources) via the DirectWrite in-memory font loader -- no file on disk,
     * keeping the executable self-contained. Falls back to a system family from
     * {@code fontName} when {@code data} is null/empty or registration fails.
     */
    public static native long loadTrueTypeFontFromMemory(String fontName, byte[] data);

    /**
     * Whether DirectWrite can load a font from memory on this system (it needs
     * IDWriteFactory5, Windows 10 1703 and later).
     */
    public static native boolean isFontMemoryLoadingSupported();

    /** Derives a new font peer at the given pixel size and CN1 style/weight bits. */
    public static native long deriveTrueTypeFont(long font, float size, int weight);

    /* ---------------------------------------------------------- images */

    public static native long createImageFromARGB(int[] argb, int width, int height);

    public static native long createImageFromFile(String path);

    public static native long createImageFromBytes(byte[] data, int offset, int length);

    public static native long createMutableImage(int width, int height, int fillColor);

    public static native int imageWidth(long image);

    public static native int imageHeight(long image);

    public static native long scaleImage(long image, int width, int height);

    public static native void imageGetRGB(long image, int[] arr, int offset, int x, int y, int width, int height);

    public static native long getImageGraphics(long image);

    /* ------------------------------------------------------- filesystem */

    /**
     * The bytes of a classpath resource embedded in the executable's PE resource
     * section (e.g. {@code "/theme.res"}), or {@code null} when no such resource
     * was embedded. Resources are baked in by the ParparVM windows target so the
     * single .exe is self-contained -- the Windows analog of the iOS .app bundle.
     */
    public static native byte[] resourceBytes(String name);

    /* ------------------------------------------------- native text editing */

    /**
     * Overlays a native Win32 EDIT control at the component's text-area bounds
     * (padding already applied), styled to match the Codename One field: the same
     * font ({@code fontPeer}, a CN1Font*), foreground/background colour (0xRRGGBB,
     * or -1 for default) and {@code align} (0 left, 1 center, 2 right). Focuses it
     * and returns an opaque peer (0 when there is no host window, e.g. headless).
     * {@code singleLine} commits on Enter; a multi-line control inserts newlines
     * and commits on focus loss. Created on the pump thread; the EDT polls
     * {@link #editIsDone(long)}.
     */
    public static native long editStringAt(int x, int y, int w, int h, String text,
            boolean singleLine, int maxSize, long fontPeer, int fgColor, int bgColor, int align,
            int slot);

    /** True once the user has committed the native edit (Enter / focus loss). */
    public static native boolean editIsDone(long peer);

    /** True when Enter in a single-line field is what ended the native edit. */
    public static native boolean editEntered(long peer);

    /** The native EDIT control's current text. */
    public static native String editGetText(long peer);

    /** Tears down the native EDIT control. */
    public static native void editClose(long peer);

    public static native long fileOpenRead(String path);

    public static native long fileOpenWrite(String path, boolean append);

    /** Why the most recent open failed, for the exception the port raises. */
    public static native String lastIoError();

    /* ---------------------------------------------------------- crypto */

    /** Fills {@code out} with fresh entropy; false when the platform RNG failed. */
    public static native boolean secureRandomBytes(byte[] out);

    /**
     * AES in the mode named by {@code transformation}. For GCM the
     * authentication tag is appended to the ciphertext, which is the
     * convention the portable API documents.
     */
    public static native byte[] aesCrypt(String transformation, boolean encrypt,
            byte[] key, byte[] iv, byte[] aad, byte[] data);

    /** RSA with an X.509 public key when encrypting, PKCS#8 when decrypting. */
    public static native byte[] rsaCrypt(String transformation, boolean encrypt,
            byte[] key, byte[] data);

    public static native byte[] signData(String algorithm, byte[] privateKeyPkcs8, byte[] data);

    public static native boolean verifyData(String algorithm, byte[] publicKeyX509,
            byte[] data, byte[] signature);

    /**
     * A fresh RSA pair as one array: a four-byte big-endian public-key length,
     * the X.509 public key, then the PKCS#8 private key.
     */
    public static native byte[] generateRsaKeyPair(int bits);

    /**
     * A fresh P-256 pair as 96 raw bytes, X || Y || D, the coordinates and
     * scalar of BCrypt's ECC private blob. The DER encodings are built in Java.
     */
    public static native byte[] generateEcRaw();

    /**
     * P-256 ECDH of a raw private key (X || Y || D, 96 bytes) and a raw peer
     * point (X || Y, 64 bytes). Returns the 32-byte big-endian x coordinate.
     */
    public static native byte[] ecdhRaw(byte[] privateXyd, byte[] peerXy);

    /** Why the most recent crypto call failed, for the CryptoException message. */
    public static native String lastCryptoError();

    /// Empties the last-error slot so a following call's failure can be told
    /// apart from a stale message.
    public static native void clearCryptoError();

    public static native int fileRead(long handle, byte[] buffer, int offset, int length);

    public static native int fileWrite(long handle, byte[] buffer, int offset, int length);

    public static native void fileClose(long handle);

    public static native boolean fileExists(String path);

    /**
     * Creates a file only if it does not exist: 1 created, 0 already there, -1 the attempt failed.
     *
     * <p>Decided by the operating system, so two processes racing cannot both be told they created
     * it. {@code fileExists} followed by a write is two operations and answers both of them yes.
     */
    public static native int fileCreateExclusive(String path);

    /**
     * Takes an exclusive lock on a file, creating it if needed: the handle, or 0 if it could not
     * be taken.
     *
     * <p>The operating system releases this when the process ends however it ends, which is what
     * a file's existence cannot offer: a process that died holding a gate left it standing
     * forever, and every later caller read it as a live writer.
     */
    public static native long fileLockExclusive(String path);

    /** Releases a lock {@link #fileLockExclusive(String)} took. */
    public static native void fileUnlock(long handle);



    /**
     * The operating system's own answer to "which file is this", as a string.
     *
     * <p>Two names can reach one file: an 8.3 short name, a junction, a hard link. Comparing the
     * names says they are different; the volume serial number and file index say they are not.
     * Returns null when there is no file to ask about, which the caller reads as "no identity" and
     * falls back to the name.
     *
     * <p>Not stable across a delete and recreate -- the index is reused for whatever is created
     * next -- so it identifies an OPEN file, never a database by name. The persistent managed key
     * alias stays name-based for exactly that reason.
     *
     * @param path the file to identify
     * @return the identity, or null when the file cannot be opened
     */
    public static native String fileIdentity(String path);


    /**
     * The operating system's own upper-casing of a string, which is the rule the filesystem
     * compares names by.
     *
     * <p>Unlike {@link #fileIdentity(String)} this needs no file: it is a property of the text, so
     * it is stable before the file exists and after it has been deleted and made again. That is
     * what a managed key alias needs.
     *
     * @param text the string to fold
     * @return the folded string, or null if the platform would not fold it
     */
    public static native String caseFold(String text);

    public static native boolean fileIsDirectory(String path);

    public static native long fileLength(String path);

    public static native void fileDelete(String path);

    public static native void fileMkdir(String path);

    public static native void fileRename(String path, String newName);

    public static native String[] fileList(String dir);

    public static native String storageDir();

    /**
     * The user locale's monetary conventions, in the six-line form
     * {@code com.codename1.impl.LocaleCurrencyFormat} reads; null when Windows
     * does not answer.
     */
    public static native String localeCurrency();

    /** Directory of the running executable; resources are resolved relative to it. */
    public static native String executableDir();

    public static native String[] fileRoots();

    public static native long fileRootSize(String root);

    public static native long fileRootFree(String root);

    public static native boolean fileIsHidden(String path);

    public static native void fileSetHidden(String path, boolean hidden);

    /* --------------------------------------------------------- network */

    public static native long httpOpen(String url, boolean read, boolean write);

    public static native void httpSetMethod(long connection, boolean post);

    public static native void httpSetHeader(long connection, String key, String value);

    /// A method other than the GET or POST [#httpSetMethod] selects.
    public static native void httpSetCustomMethod(long connection, String method);

    public static native void httpSetConnectTimeout(long connection, int millis);

    public static native void httpSetReadTimeout(long connection, int millis);

    /// Why the transfer failed -- refused, timed out, reset -- or null when the
    /// server answered, whatever its status.
    public static native String httpFailure(long connection);

    public static native int httpResponseCode(long connection);

    public static native String httpResponseMessage(long connection);

    public static native int httpContentLength(long connection);

    public static native String httpHeaderField(long connection, String name);

    public static native String[] httpHeaderFieldNames(long connection);

    /// Bytes read into `buffer`, -1 at the end of the body, or -2 when the read
    /// failed; [#httpFailure(long)] then says why.
    public static native int httpReadBody(long connection, byte[] buffer, int offset, int length);

    public static native int httpWriteBody(long connection, byte[] buffer, int offset, int length);

    public static native void httpClose(long connection);

    /* ---------------------------------------------------------- sockets */

    /** Connects a TCP socket to host:port (timeoutMillis 0 = blocking). 0 = failure. */
    public static native long socketConnect(String host, int port, int timeoutMillis);

    /** Blocking read into buffer[offset..offset+length); returns bytes read, -1 on EOF/error. */
    public static native int socketRead(long socket, byte[] buffer, int offset, int length);

    /** Writes the full range; returns bytes written, -1 on error. */
    public static native int socketWrite(long socket, byte[] buffer, int offset, int length);

    /** Bytes available for a non-blocking read without blocking. */
    public static native int socketAvailable(long socket);

    /** Closes and frees the socket peer. */
    public static native void socketClose(long socket);

    /** Last WinSock error code for the socket, or -1. */
    public static native int socketErrorCode(long socket);

    /** True while the socket peer is open. */
    public static native boolean socketConnected(long socket);

    /** Upgrades the socket to TLS (Schannel, verified against host); false on failure. */
    public static native boolean socketStartTls(long socket, String host);

    /** Bounds a read; socketRead then returns 0 on timeout. 0 = no timeout. */
    public static native void socketSetReadTimeout(long socket, int millis);

    /** The last TLS error text, or null. */
    public static native String socketErrorMessage(long socket);

    /** The local host name (used by Socket.getHostOrIP). */
    public static native String getHostOrIP();

    /* ------------------------------------------------------- clipboard */

    public static native void clipboardSetText(String text);

    public static native String clipboardGetText();

    public static native void clipboardSetImage(byte[] png);

    public static native byte[] clipboardGetImage();

    public static native void clipboardSetFiles(String[] paths);

    public static native String[] clipboardGetFiles();

    /* ----------------------------------------------------- shell / launch */

    /**
     * Hands a URI or path to the Windows shell ({@code ShellExecuteW "open"}):
     * {@code http(s):} opens the browser, {@code tel:} the dialer, {@code sms:}
     * the Messaging app, {@code mailto:} the mail client, a filesystem path its
     * registered program. Returns {@code true} only when the shell accepted it
     * (no handler registered reports {@code false} rather than fabricating
     * success).
     */
    public static native boolean shellOpen(String target);

    /* ----------------------------------------------------- secure storage */

    /**
     * Encrypts {@code data} with the Windows Data Protection API
     * ({@code CryptProtectData}) so the ciphertext is decryptable only by the
     * current Windows user on this machine. Returns the encrypted bytes, or
     * {@code null} on failure. Backs {@link WindowsSecureStorage}.
     */
    public static native byte[] dpapiProtect(byte[] data);

    /** Inverse of {@link #dpapiProtect}: decrypts a DPAPI blob, or {@code null}. */
    public static native byte[] dpapiUnprotect(byte[] data);

    /* --------------------------------------------------- local notifications */

    /**
     * Displays a local-notification balloon ({@code Shell_NotifyIcon}) with the
     * given title/body, remembering {@code id} so a click can be routed back. The
     * call is marshaled to the window-owning pump thread. No-op in headless mode.
     */
    public static native void showNotification(String id, String title, String body);

    /**
     * Returns (and clears) the id of a clicked notification balloon, or
     * {@code null} when none was clicked since the last poll. Drained by the EDT.
     */
    public static native String notificationPollClicked();

    /* ------------------------------------------- tray icon and global hotkeys */

    /**
     * Adds, updates or (null {@code argb}) removes the application tray icon
     * (cn1_windows_systray.c). {@code labels} are the context menu items joined
     * with a newline, or null for none. A left click queues
     * CN1_EVENT_TRAY_CLICK, a chosen item CN1_EVENT_TRAY_MENU with its index.
     * The UWP build stubs it out.
     */
    public static native void traySet(int[] argb, int width, int height, String tooltip, String labels);

    /**
     * Registers a system wide hotkey with RegisterHotKey; a press queues
     * CN1_EVENT_HOTKEY carrying {@code id}. False when the combination is taken,
     * the key is not a letter or digit, or the build is UWP.
     */
    public static native boolean hotkeyRegister(int id, int key, int modifiers);

    /** Removes a hotkey registered with {@link #hotkeyRegister}. */
    public static native void hotkeyUnregister(int id);

    /* ------------------------------------------------ floating widget windows */

    /**
     * {@code x} sentinel for {@link #widgetSetPosition}: center the widget
     * window horizontally on the primary work area (used by the live activity
     * pill). A sentinel rather than a sign test because real window coordinates
     * are legitimately negative on multi-monitor setups. Mirrors
     * {@code CN1_WIDGET_POS_CENTER_H} in cn1_windows_widgets.cpp.
     */
    public static final int WIDGET_POS_CENTER_H = Integer.MIN_VALUE;

    /**
     * Creates a floating layered widget window (WS_POPUP + WS_EX_LAYERED |
     * TOPMOST | TOOLWINDOW | NOACTIVATE) of the given pixel size -- the desktop
     * lowering of {@code com.codename1.surfaces}. Creation is marshaled to the
     * window-owning pump thread (WM_CN1_WIDGET); the window shows nothing until
     * the first {@link #widgetUpdatePixels} blit. Default placement is the
     * top-right of the primary work area. Returns an opaque peer, or 0 in
     * headless mode.
     */
    public static native long widgetCreate(int w, int h);

    /**
     * Pushes {@code w*h} straight-alpha ARGB pixels (the CN1 getRGB layout,
     * typically a {@code SurfaceRasterizer} result) into the widget window. The
     * pixels are premultiplied into a 32-bit DIB and blitted via
     * UpdateLayeredWindow with per-pixel alpha, which also resizes the window
     * to {@code w x h} -- so a DPI change is handled by simply re-rendering at
     * the new pixel size. Transparent pixels are not part of the window, giving
     * rounded corners for free.
     */
    public static native void widgetUpdatePixels(long peer, int[] argb, int w, int h);

    /**
     * Moves the widget window to the given screen position;
     * {@code x ==} {@link #WIDGET_POS_CENTER_H} centers it horizontally on the
     * primary work area.
     */
    public static native void widgetSetPosition(long peer, int x, int y);

    /** The widget window's current screen x (for position persistence). */
    public static native int widgetGetX(long peer);

    /** The widget window's current screen y (for position persistence). */
    public static native int widgetGetY(long peer);

    /**
     * Sets the action hit rectangles in window (client) pixels, packed as
     * {@code [x,y,w,h, x,y,w,h, ...]}. Clicks inside a hit-rect are queued as
     * events ({@link #widgetPollEvent}); everywhere else the widget body is a
     * drag handle (WM_NCHITTEST returns HTCAPTION).
     */
    public static native void widgetSetHitRects(long peer, int[] rects);

    /** Destroys the widget window and frees the peer (marshaled; do not reuse the peer). */
    public static native void widgetDestroy(long peer);

    /**
     * Next queued widget event, or {@code null} when none:
     * {@code "<peer>;click;<x>;<y>"} (a click inside a hit-rect, client pixels)
     * or {@code "<peer>;moved;<x>;<y>"} (drag finished / DPI changed, screen
     * position). Drained by the EDT in {@code drainInput}, mirroring
     * {@link #browserPollEvent}.
     */
    public static native String widgetPollEvent();

    /**
     * The widget window's current per-monitor DPI scale (96 dpi == 1.0), so
     * the bridge rasterizes dips at the right pixel size; peer 0 reports the
     * main window's scale as the pre-creation estimate.
     */
    public static native float widgetGetDpiScale(long peer);

    /** Brings the main app window to the foreground (widget click routing). */
    public static native void widgetFocusApp();

    /**
     * Shows a modal native file dialog and returns the chosen path, or
     * {@code null} on cancel (or in headless mode). {@code type} mirrors the
     * Display gallery types (0 image, 1 video, 2 all) and selects the file
     * filter. The dialog runs on the window-owning pump thread; the caller
     * blocks until the user chooses.
     */
    public static native String fileDialog(boolean save, int type, String title);

    /**
     * Shows the rich open/save dialog behind Display.showOpenDialog and
     * showSaveDialog (IFileOpenDialog / IFileSaveDialog). Filters and options
     * are encoded by {@link com.codename1.impl.NativeFileDialogCodec}, which
     * also decodes the answer; {@code null} means cancelled or headless.
     * {@code clientGuid} and {@code defaultFolder} carry the Windows-only hints.
     * Runs on the pump thread; the caller blocks until the user chooses.
     */
    public static native String[] fileDialogEx(boolean save, String title, String acceptLabel,
            String initialDir, String suggestedName, String[] filters, int selectedFilter,
            boolean multi, boolean dirs, boolean confirmOverwrite, boolean showHidden, String[] options,
            String clientGuid, String defaultFolder);

    /* ----------------------------------------------------------- media */

    /** Creates a Media Foundation player from the given bytes (spooled to a temp
     *  file). {@code length} is the valid byte count; {@code mimeType} hints the
     *  source resolver. Returns a peer handle, or 0 on failure. */
    public static native long mediaCreate(byte[] data, int length, String mimeType);

    public static native void mediaPlay(long peer);

    public static native void mediaPause(long peer);

    public static native void mediaSetTime(long peer, int millis);

    public static native int mediaGetTime(long peer);

    public static native int mediaGetDuration(long peer);

    public static native void mediaSetVolume(long peer, int volume);

    public static native boolean mediaIsPlaying(long peer);

    public static native boolean mediaIsEnded(long peer);

    public static native boolean mediaIsVideo(long peer);

    /** Stops playback, frees the engine and deletes the temp file. */
    public static native void mediaDestroy(long peer);

    /* ------------------------------------------------------ audio recording */

    /**
     * Starts recording from the default microphone (waveIn) into a PCM WAV file
     * at {@code path}. {@code sampleRate}/{@code channels} use sensible defaults
     * when &lt;= 0. Returns an opaque peer, or 0 on failure (no mic / open error).
     */
    public static native long audioRecStart(String path, int sampleRate, int channels);

    /** Stops recording, finalizes the WAV header and frees the peer. */
    public static native void audioRecStop(long peer);

    // ---- real-time PCM output (com.codename1.media.audio.AudioContext), cn1_windows_audioout.c ----
    /// Opens the default output; 0 when there is none.
    public static native long audioOutOpen(int sampleRate, int channels);

    /// The rate the output runs at.
    public static native int audioOutRate(long handle);

    /// Queues up to `frames` interleaved frames from frame `offsetFrames`
    /// without blocking; answers the frames taken.
    public static native int audioOutWrite(long handle, float[] pcm, int offsetFrames, int frames);

    /// Starts or resumes playback.
    public static native void audioOutStart(long handle);

    /// Pauses playback.
    public static native void audioOutStop(long handle);

    /// Releases the output.
    public static native void audioOutClose(long handle);

    /// Seconds between queueing a frame and hearing it.
    public static native double audioOutLatency(long handle);

    /* ------------------------------------------- biometric (Windows Hello) */

    /**
     * Windows Hello availability via {@code UserConsentVerifier}: 0 Available,
     * 1 DeviceNotPresent, 2 NotConfiguredForUser, 3 DisabledByPolicy,
     * 4 DeviceBusy. Returns 1 when WinRT is unavailable (stub build).
     */
    public static native int biometricAvailability();

    /**
     * Shows the Windows Hello consent prompt with {@code message}; returns true
     * when the user is verified. Blocks (call off the EDT). Returns false in the
     * stub build.
     */
    public static native boolean biometricAuthenticate(String message);

    /* -------------------------------------------------- location (WinRT) */

    /**
     * Fills {@code out} with the current fix [latitude, longitude, accuracy(m),
     * altitude(m), direction(deg), velocity(m/s)] from the WinRT Geolocator and
     * returns true; false when location is disabled/unavailable. Blocks (call off
     * the EDT).
     */
    public static native boolean locationGetCurrent(double[] out);

    /* -------------------------------------------------- contacts (WinRT) */

    /**
     * Reads the user's contacts via the WinRT {@code ContactStore} and returns
     * them as a single blob: records separated by {@code 0x1E}, fields (id, name,
     * phone, email) by {@code 0x1F}. {@code null} when the store is inaccessible
     * (no WinRT / access denied); empty string when there are simply no contacts.
     * Blocks (call off the EDT).
     */
    public static native String contactsGetAll();

    /* ----------------------------------------------------- share (WinRT) */

    /**
     * Shows the Windows share UI (WinRT {@code DataTransferManager}) for the given
     * text + title, marshaled to the window thread. Returns false in headless /
     * WinRT-less builds.
     */
    public static native boolean shareText(String text, String title);

    /* --------------------------------------------------------------- printing */

    /**
     * Prints a document file through the Win32 printing system: shows the modal
     * system print dialog ({@code PrintDlgW}, run on the window-owning pump
     * thread like {@link #fileDialog}), then rasterizes the document and spools
     * it to the chosen printer's device context. {@code mimeType} selects the
     * renderer -- {@code image/*} decodes through the port's WIC helper,
     * {@code application/pdf} rasterizes each page via WinRT Windows.Data.Pdf
     * at the printer's DPI. Blocks for the whole flow (call off the EDT).
     * Returns 0 once the job was handed to the print spooler, 1 when the user
     * cancelled the dialog, 2 on failure ({@link #printLastError()} carries a
     * short description).
     */
    public static native int printDocument(String path, String mimeType, String jobName);

    /**
     * Short description of the most recent {@link #printDocument} failure, or
     * {@code null} when the last request did not fail.
     */
    public static native String printLastError();

    /* ----------------------------------------------------------- camera */

    /**
     * Grabs a single frame from the default webcam via Media Foundation and
     * returns it as a CN1 ARGB {@code int[]} (length width*height), filling
     * {@code outDims[0]=width, [1]=height}. Returns {@code null} when there is no
     * camera or capture fails. Blocks briefly (call off the EDT).
     */
    public static native int[] cameraCaptureFrame(int[] outDims);

    /**
     * Friendly names of the connected video capture devices, packed as
     * {@code "name|external|0|0;name|external|0|0;..."} (the format
     * {@link WindowsCameraImpl} parses into {@code CameraInfo}). Empty string when
     * none / Media Foundation is unavailable.
     */
    public static native String cameraEnumerate();

    /**
     * Starts a continuous capture session on the given device index (a worker
     * thread runs a Media Foundation source-reader loop, keeping the latest frame).
     * {@code reqW/reqH} are preferred preview dimensions (best-effort). Returns an
     * opaque session handle, or 0 if no camera / startup failed.
     */
    public static native long cameraSessionStart(int deviceIndex, int reqW, int reqH);

    /** Stops the capture session, joins its worker thread and frees it. */
    public static native void cameraSessionStop(long handle);

    /** Pauses / resumes frame grabbing without tearing down the session. */
    public static native void cameraSessionSetPaused(long handle, boolean paused);

    /**
     * Returns a copy of the most recent captured frame as a CN1 ARGB {@code int[]}
     * (length width*height), filling {@code outDims[0]=width, [1]=height}.
     * {@code null} until the first frame has arrived. The preview peer and the
     * frame listener poll this.
     */
    public static native int[] cameraSessionLatestFrame(long handle, int[] outDims);

    /**
     * Sets the zoom ratio (1.0 = none) through the device's IAMCameraControl,
     * clamped to its range. A device without a zoom control ignores it.
     */
    public static native void cameraSessionSetZoom(long handle, float ratio);

    /**
     * Asks the lens to refocus by switching its focus control to auto (UVC has no
     * focus point). A device without auto focus ignores it.
     */
    public static native void cameraSessionFocus(long handle);

    /**
     * Starts writing the session's frames to an H.264 MP4 at the native
     * {@code path}, with AAC audio from the default microphone when
     * {@code audio}. Returns 0 when recording as requested, 1 when recording
     * video only because no audio capture device could be opened, -1 for a bad
     * handle or a recording already running, -2 while the camera is not open
     * yet, -3 when the writer or encoder could not be set up.
     */
    public static native int cameraSessionStartRecording(long handle, String path, boolean audio);

    /**
     * Stops recording and finalizes the MP4. False when no recording was running
     * or nothing playable was written.
     */
    public static native boolean cameraSessionStopRecording(long handle);

    // ----------------------------------------------------------- native peers

    /**
     * Generic native-peer placement (implemented in cn1_windows_peer.cpp). The
     * {@code peer} is an app-provided child HWND (boxed as a long) returned from a
     * {@code @NativeInterface}; these reparent it onto the host window and
     * move/size/show it to track the lightweight {@link com.codename1.ui.PeerComponent}.
     */
    public static native void peerInitialized(long peer, int slot, int x, int y, int w, int h);

    /** Repositions / resizes the peer HWND to the component's absolute bounds. */
    public static native void peerSetBounds(long peer, int x, int y, int w, int h);

    /** Shows / hides the peer HWND (transition lightweight mode). */
    public static native void peerSetVisible(long peer, boolean visible);

    /** Hides and detaches the peer HWND (the app still owns its lifetime). */
    public static native void peerDeinitialized(long peer);

    /** Fills {@code out[0]=w, [1]=h} with the peer HWND's current size (0 if none). */
    public static native void peerCalcPreferredSize(long peer, int dispW, int dispH, int[] out);

    /**
     * Captures the peer HWND to CN1 ARGB pixels via {@code PrintWindow} (length
     * width*height), filling {@code outDims[0]=w, [1]=h}, for the offscreen
     * screenshot / transition peer image. {@code null} on failure.
     */
    public static native int[] peerCaptureArgb(long peer, int[] outDims);

    // ---------------------------------------------------------------------
    // 3D / Direct3D 11 backend (com.codename1.gpu). Implemented in
    // nativeSources/cn1_windows_d3d.cpp. Every peer is an opaque long (a D3D
    // object pointer cast to long); 0 means none / unsupported. The render model
    // is offscreen: the device renders one frame into an off-screen render target
    // and gl3dCaptureFrame reads it back as a PNG for the peer-image path.
    // ---------------------------------------------------------------------

    /** Creates the D3D11 context (device + offscreen render target manager); 0 if Direct3D is unavailable. */
    public static native long gl3dCreateContext();
    /** Destroys the context and all GPU objects it still owns. */
    public static native void gl3dDestroyContext(long contextPeer);
    /** (Re)sizes the offscreen render target to width x height and begins a frame. */
    public static native void gl3dBeginFrame(long contextPeer, int width, int height);
    /** Resolves the current frame's render target and returns it encoded as PNG bytes. */
    public static native byte[] gl3dCaptureFrame(long contextPeer);
    /** Writes the current frame to a PNG file (headless-screenshot convenience). */
    public static native boolean gl3dCaptureToFile(long contextPeer, String path);

    /** Uploads interleaved vertex floats into an immutable D3D vertex buffer. */
    public static native long gl3dCreateFloatBuffer(float[] data, int floatCount);
    public static native void gl3dUpdateFloatBuffer(long bufferPeer, float[] data, int floatCount);
    /** Uploads 16-bit indices into a D3D index buffer. */
    public static native long gl3dCreateShortBuffer(short[] data, int indexCount);
    public static native void gl3dUpdateShortBuffer(long bufferPeer, short[] data, int indexCount);
    /** Uploads packed ARGB pixels into an RGBA D3D texture + SRV. */
    public static native long gl3dCreateTexture(int[] argb, int width, int height);
    public static native void gl3dDisposeBuffer(long bufferPeer);
    public static native void gl3dDisposeTexture(long texturePeer);
    public static native void gl3dDisposePipeline(long pipelinePeer);

    /**
     * Compiles the supplied HLSL source (D3DCompile vs_4_0 / ps_4_0) once and
     * builds the input layout + blend/rasterizer/depth state for the given render
     * state. Returns the pipeline handle or 0.
     */
    public static native long gl3dGetOrCreatePipeline(long contextPeer, String key, String hlslSource,
            int blendMode, int cullMode, int depthTest, int depthWrite);

    public static native void gl3dClear(long contextPeer, int argbColor, boolean clearColor, boolean clearDepth);
    public static native void gl3dSetViewport(long contextPeer, int x, int y, int width, int height);

    public static native void gl3dDrawIndexed(long contextPeer, long pipelinePeer, long vboPeer, int strideBytes,
            long iboPeer, int indexCount, int primitive, float[] uniforms, int uniformFloats,
            long texturePeer, int texFilter, int texWrap);
    public static native void gl3dDrawArrays(long contextPeer, long pipelinePeer, long vboPeer, int strideBytes,
            int vertexCount, int primitive, float[] uniforms, int uniformFloats,
            long texturePeer, int texFilter, int texWrap);

    /** Starts the shadow pass: binds a size x size R32_FLOAT depth map as the target and clears it; false if it cannot. */
    /** Binds a ShaderMaterial texture and sampler at slot `index` for the next draw. */
    public static native void gl3dBindTexture(long contextPeer, int index, long texturePeer, int texFilter,
            int texWrap);
    public static native boolean gl3dBeginShadowPass(long contextPeer, int width, int size);
    /** Ends the shadow pass and rebinds the scene target and viewport. */
    public static native void gl3dEndShadowPass(long contextPeer);
    /** Creates a sampleable colour texture a pass can draw into; 0 when it cannot. */
    public static native long gl3dCreateRenderTarget(long contextPeer, int width, int height);
    /** Draws into the target texture (width x height, with its own depth) cleared to argb, until gl3dEndRenderTarget. */
    public static native boolean gl3dBeginRenderTarget(long contextPeer, long texturePeer, int width, int height,
            int argb);
    /** Restores the target and viewport that were bound at gl3dBeginRenderTarget. */
    public static native void gl3dEndRenderTarget(long contextPeer);
    /** Binds (or unbinds) the shadow map at t1/s1 for the following draws. */
    public static native void gl3dSetShadowSampling(long contextPeer, boolean on);
    /** Redirects drawing into an offscreen scene target (plus bloom targets if bloom); false if it cannot. */
    public static native boolean gl3dBeginPost(long contextPeer, boolean bloom);
    /**
     * Runs bloom (bright, two blur rounds) and the composite into the frame target.
     * The 16 float parameters are documented in WindowsGraphicsDevice.endPostProcess.
     */
    public static native void gl3dEndPost(long contextPeer, long brightPipeline, long blurPipeline,
            long compositePipeline, float[] params);

    // ---- SQLite bindings. Implemented in cn1_windows_db.c from the shared cn1_db_sqlite_impl.h. ----

    /** True when a database file exists at this absolute path. */
    public static native boolean sqlDbExists(String path);
    /** Removes the database file at this absolute path. */
    public static native void sqlDbDelete(String path);
    /** Opens or creates a database, returning the sqlite3 peer. */
    public static native long sqlDbOpen(String path) throws java.io.IOException;
    /**
     * Applies an encryption key and checks that it decrypts, returning false when it does not.
     * Reporting rather than throwing keeps a wrong key distinguishable from a failure to open.
     */
    public static native boolean sqlDbApplyKey(long dbPeer, String key) throws java.io.IOException;

    /// Applies the key and probes it, reporting the SQLite result rather than a bare pass or fail.
    ///
    /// 0 is SQLITE_OK. 26 is SQLITE_NOTADB, which is what a key that did not decrypt the file
    /// looks like, because the plaintext it produces has no valid header. Anything else is a
    /// corrupt image or a read error, which no key repairs, so those must not be reported as a
    /// wrong key.
    public static native int sqlDbApplyKeyStatus(long dbPeer, String key) throws java.io.IOException;
    /** Re-keys an open database, or removes the key when passed null. */
    public static native void sqlDbRekey(long dbPeer, String key) throws java.io.IOException;
    /** True when the linked engine supports encryption. */
    public static native boolean sqlDbIsCipherAvailable();
    public static native void sqlDbClose(long dbPeer) throws java.io.IOException;
    /** Runs a whole script, which may contain several statements. */
    /** Whether the engine reports a transaction in progress, which is sqlite3_get_autocommit. */
    public static native boolean sqlDbInTransaction(long dbPeer) throws java.io.IOException;

    public static native void sqlDbExecScript(long dbPeer, String sql) throws java.io.IOException;

    public static native long sqlDbChanges(long dbPeer);
    public static native long sqlDbLastInsertRowid(long dbPeer);
    public static native long sqlStmtPrepare(long dbPeer, String sql) throws java.io.IOException;
    public static native int sqlStmtParameterCount(long stmtPeer) throws java.io.IOException;
    public static native void sqlStmtBindNull(long stmtPeer, int index) throws java.io.IOException;
    public static native void sqlStmtBindText(long stmtPeer, int index, byte[] utf8) throws java.io.IOException;
    public static native void sqlStmtBindBlob(long stmtPeer, int index, byte[] value) throws java.io.IOException;
    public static native void sqlStmtBindLong(long stmtPeer, int index, long value) throws java.io.IOException;
    public static native void sqlStmtBindDouble(long stmtPeer, int index, double value) throws java.io.IOException;
    /** Steps a statement, returning true when it landed on a row. */
    public static native boolean sqlStmtStep(long stmtPeer) throws java.io.IOException;
    /** Resets a statement to before its first row, keeping its bindings. */
    public static native void sqlStmtReset(long stmtPeer) throws java.io.IOException;
    public static native void sqlStmtFinalize(long stmtPeer) throws java.io.IOException;
    /** Steps to completion and finalizes, for statements that return no rows. */
    public static native void sqlStmtExecuteAndFinalize(long stmtPeer) throws java.io.IOException;

    public static native int sqlColCount(long stmtPeer) throws java.io.IOException;
    public static native byte[] sqlColName(long stmtPeer, int col) throws java.io.IOException;
    public static native int sqlColType(long stmtPeer, int col);
    public static native boolean sqlColIsNull(long stmtPeer, int col) throws java.io.IOException;
    public static native byte[] sqlColText(long stmtPeer, int col) throws java.io.IOException;
    // Text as a String read or built in place by the native, with no UTF-8 byte[] in between.
    public static native void sqlStmtBindString(long stmtPeer, int index, String value) throws java.io.IOException;
    public static native String sqlColString(long stmtPeer, int col) throws java.io.IOException;
    public static native String sqlColNameString(long stmtPeer, int col) throws java.io.IOException;
    // The whole current row, written into the caller's array; false when it is too short.
    public static native boolean sqlRowValues(long stmtPeer, Object[] out);
    // SQLite's result code instead of an exception, and the connection's message of the last one.
    public static native int sqlStmtStepStatus(long stmtPeer);
    // 0 when the statement does not compile; the message is then sqlDbErrorText's.
    public static native long sqlStmtPrepareStatus(long dbPeer, String sql);
    public static native String sqlDbErrorText(long dbPeer);
    public static native int sqlStmtFinalizeStatus(long stmtPeer);
    // Bind, step to the end and reset in one call: 0, -3 for a parameter count the statement does
    // not take, -2 for a parameter only Java binds (nothing ran), else SQLite's code. On 0,
    // counts (if not null) receives the changes and the last row id.
    public static native int sqlStmtRunStatus(long stmtPeer, Object[] params, long[] counts);
    public static native byte[] sqlColBlob(long stmtPeer, int col) throws java.io.IOException;
    public static native double sqlColDouble(long stmtPeer, int col) throws java.io.IOException;
    public static native long sqlColLong(long stmtPeer, int col) throws java.io.IOException;
    // SQL functions written in Java (Database.createFunction). The engine calls back into
    // sqlFunctionCall below, which hands the call to the port's database class; that reads the
    // arguments and sets the result through these while sqlite3_step waits.
    /// Where the engine's SQL function calls go. Installed by WindowsDatabase when it loads,
    /// which is before any function can be registered, so it is never null when called.
    interface SqlFunctionHandler {
        void call(long ctx, int id, int argc, long argv);
    }

    static SqlFunctionHandler sqlFunctionHandler;

    /// Called by the engine (cn1_windows_db.c) while a statement calls a Java function. It lives
    /// here rather than in WindowsDatabase because the C that calls it is compiled into every
    /// translation, and a translation that never names the database class would otherwise
    /// fail to link.
    static void sqlFunctionCall(long ctx, int id, int argc, long argv) {
        SqlFunctionHandler h = sqlFunctionHandler;
        if (h != null) {
            h.call(ctx, id, argc, argv);
        }
    }

    public static native int sqlDbCreateFunction(long dbPeer, byte[] nameUtf8, int argCount, int id);
    public static native int sqlValueType(long argv, int index);
    public static native long sqlValueLong(long argv, int index);
    public static native double sqlValueDouble(long argv, int index);
    public static native byte[] sqlValueText(long argv, int index);
    public static native byte[] sqlValueBlob(long argv, int index);
    public static native void sqlResultNull(long ctx);
    public static native void sqlResultLong(long ctx, long value);
    public static native void sqlResultDouble(long ctx, double value);
    public static native void sqlResultText(long ctx, byte[] utf8);
    public static native void sqlResultBlob(long ctx, byte[] value);
    public static native void sqlResultError(long ctx, byte[] utf8);

    /// True when the exe was built for the embedded (kiosk) target
    /// (`windows.embedded=true`, cn1_windows_embedded.cpp): a constant of the
    /// build, never a runtime switch.
    public static native boolean isEmbeddedDisplay();

    // ---- com.codename1.hardware (cn1_windows_hardware.cpp). Each returns a value
    // >= 0 or a negative Linux errno, the contract KernelHardware reads;
    // -ETIMEDOUT reports a timeout.
    public static native int hwGpioOpen(String chip, int line, boolean output, boolean high, int bias, int edges);
    public static native int hwGpioRead(int handle);
    public static native int hwGpioWrite(int handle, boolean high);
    public static native int hwGpioWaitEdge(int handle, int timeoutMs, long[] timestampOut);
    public static native int hwI2cOpen(int bus, int address);
    public static native int hwI2cTransfer(int handle, byte[] write, int writeLen, byte[] read, int readLen);
    public static native int hwSpiOpen(int bus, int chipSelect, int mode, int speedHz, int bitsPerWord);
    public static native int hwSpiTransfer(int handle, byte[] tx, byte[] rx, int len);
    public static native int hwSerialOpen(String device, int baud, int dataBits, int parity, int stopBits);
    public static native int hwSerialRead(int handle, byte[] buf, int off, int len, int timeoutMs);
    public static native int hwSerialWrite(int handle, byte[] buf, int off, int len);
    public static native int hwPwmOpen(int chip, int channel);
    public static native int hwPwmConfigure(int handle, long periodNanos, long dutyNanos, boolean enabled);
    public static native int hwCanOpen(String iface);
    public static native int hwCanSend(int handle, int id, boolean extended, byte[] data, int len);
    public static native int hwCanReceive(int handle, int[] idOut, byte[] data, int timeoutMs);
    public static native int hwWatchdogOpen(int timeoutSeconds);
    public static native int hwWatchdogKick(int handle);
    public static native void hwClose(int handle, boolean disarm);
    public static native String hwList(int kind);
    public static native int hwBacklight(int op, int value);

    /* --------------------------------------------- passkeys (webauthn.dll) */
    // cn1_windows_webauthn.c. webauthn.dll is loaded on first use; false when
    // Windows has none (before 10 1903) and in a UWP build.
    public static native boolean webauthnAvailable();
    // Blocking. Variable-length inputs are concatenated with an int[] of
    // lengths; the outputs come back concatenated with their lengths in out:
    // out[0] HRESULT, out[1] id, out[2] attestationObject, out[3] 1 platform /
    // 2 cross-platform / 0 unknown, out[4] authenticatorData.
    public static native byte[] webauthnMakeCredential(String rpId, String rpName, byte[] userId,
            String userName, String userDisplayName, byte[] clientDataJson, int[] algorithms,
            byte[] excludeIds, int[] excludeLengths, int attachment, int residentKey,
            int userVerification, int attestation, int timeoutMs, int[] out);
    // out[0] HRESULT, out[1] id, out[2] authenticatorData, out[3] signature,
    // out[4] userHandle.
    public static native byte[] webauthnGetAssertion(String rpId, byte[] clientDataJson,
            byte[] allowIds, int[] allowLengths, int userVerification, int timeoutMs, int[] out);
}
