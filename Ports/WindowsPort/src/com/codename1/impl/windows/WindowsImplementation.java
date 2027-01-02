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

import com.codename1.ui.Desktop;
import com.codename1.impl.CodenameOneImplementation;
import com.codename1.impl.WebSocketImpl;
import com.codename1.io.Util;
import com.codename1.l10n.L10NManager;
import com.codename1.media.Media;
import com.codename1.printing.PrintResult;
import com.codename1.printing.PrintResultListener;
import com.codename1.ui.Component;
import com.codename1.ui.Display;
import com.codename1.ui.Image;
import com.codename1.ui.Stroke;
import com.codename1.ui.geom.PathIterator;
import com.codename1.ui.geom.Shape;
import com.codename1.ui.accessibility.AccessibilityAction;
import com.codename1.ui.accessibility.AccessibilityNodeSnapshot;
import com.codename1.ui.accessibility.AccessibilityTreeSnapshot;
import java.io.ByteArrayOutputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Calendar;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Native Windows (Win32, desktop / tablet) implementation of the Codename One
 * platform layer. The runtime is produced by ParparVM's "windows" clean-target
 * build and linked into a standalone executable; graphics go through Direct2D,
 * text through DirectWrite, image decode through WIC and networking through
 * WinHTTP, all reached via the {@link WindowsNative} bridge.
 *
 * <p>Peers (graphics targets, fonts, images) are opaque native {@code long}
 * pointers boxed as {@link Long}. A handful of hooks that need richer desktop
 * UX (native text editing / IME, native peer components) are intentionally
 * minimal in this first cut and grow in later phases.</p>
 */
public class WindowsImplementation extends CodenameOneImplementation {

    /// Slot value meaning "the application's main window" for the native editor.
    /// Matches the -1 the native side tests for.
    static final int MAIN_WINDOW_SLOT = -1;


    @Override
    public boolean isHighContrastEnabled() {
        return WindowsNative.isHighContrastEnabled();
    }

    @Override
    public boolean isReduceMotionEnabled() {
        return WindowsNative.isReduceMotionEnabled();
    }

    @Override
    public boolean isScreenReaderEnabled() {
        return WindowsNative.isScreenReaderEnabled();
    }
    private static WindowsImplementation INSTANCE;

    // Event type codes; must mirror the CN1EventType enum in cn1_windows.h.
    private static final int EVENT_POINTER_PRESSED = 1;
    private static final int EVENT_POINTER_RELEASED = 2;
    private static final int EVENT_POINTER_DRAGGED = 3;
    private static final int EVENT_KEY_PRESSED = 4;
    private static final int EVENT_KEY_RELEASED = 5;
    private static final int EVENT_SIZE_CHANGED = 6;
    private static final int EVENT_CLOSE = 7;
    private static final int EVENT_MOUSE_WHEEL = 8;
    private static final int EVENT_MOUSE_HWHEEL = 9;
    private static final int EVENT_PINCH = 10;
    // The pinch phases. Same numbers as the Linux port on purpose: the two
    // desktop wire protocols are parallel and drifting them apart costs more
    // than it saves.
    /// The magnify factor since the gesture began, which is what
    /// Component.pinch() is specified to receive. Reset by both phases so a
    /// gesture cannot inherit the previous one's zoom.
    private float pinchScale = 1f;

    /// Pointer motion with no button held. Must match CN1_EVENT_POINTER_HOVER in
    /// nativeSources/cn1_windows.h -- the two tables are the wire protocol and a
    /// mismatch routes an event to the wrong handler rather than failing.
    private static final int EVENT_POINTER_HOVER = 22;
    /// A native menu bar item was chosen; the key field carries the command id
    /// setNativeCommands handed out. Must match CN1_EVENT_MENU_COMMAND in cn1_windows.h.
    private static final int EVENT_MENU_COMMAND = 23;
    private static final int EVENT_THEME_SETTINGS_CHANGED = 24;
    /// The application tray icon and hotkeys. Must match CN1_EVENT_TRAY_CLICK,
    /// CN1_EVENT_TRAY_MENU and CN1_EVENT_HOTKEY in cn1_windows.h.
    private static final int EVENT_TRAY_CLICK = 25;
    private static final int EVENT_TRAY_MENU = 26;
    private static final int EVENT_HOTKEY = 27;
    private static final int EVENT_PINCH_BEGIN = 20;
    private static final int EVENT_PINCH_END = 21;
    private static final int EVENT_ROTATE = 11;
    private static final int EVENT_ACCESSIBILITY_ACTION = 12;
    // Additional desktop windows. These always carry a non-zero window id.
    private static final int EVENT_WINDOW_CLOSE = 13;
    private static final int EVENT_WINDOW_FOCUS = 14;
    private static final int EVENT_WINDOW_MONITOR = 15;
    private static final int EVENT_WINDOW_SHOWN = 16;
    private static final int EVENT_WINDOW_HIDDEN = 17;
    private static final int EVENT_WINDOW_MOVED = 18;
    private static final int EVENT_MONITORS_CHANGED = 19;

    // The native gesture events encode their float (incremental scale / radians) as
    // an int in 1/10000 units; see CN1_GESTURE_FIXED in cn1_windows.h.
    private static final float GESTURE_FIXED = 10000f;

    // One mouse-wheel notch is WHEEL_DELTA (120). Windows defaults to scrolling
    // three lines per notch; * 5 then converted through the screen DPI gives a
    // comfortable per-notch pixel travel that scales with the display, matching
    // the JavaSE desktop port's feel.
    private static final int WHEEL_DELTA = 120;

    private long windowGraphicsPeer;
    private Long windowGraphics;
    private Long defaultFont;
    private L10NManager l10n;
    private com.codename1.ui.util.ImageIO imageIO;
    private final int[] eventScratch = new int[5];
    private final Map<String, Integer> accessibilityActionTokens = new HashMap<String, Integer>();
    private final Map<Integer, AccessibilityActionTarget> accessibilityActionTargets =
            new HashMap<Integer, AccessibilityActionTarget>();
    private int nextAccessibilityActionToken = 1;

    /**
     * Registers the singleton so the Win32 native bootstrap and message loop can
     * route events back into the EDT through {@link #getInstance()}.
     */
    public WindowsImplementation() {
        INSTANCE = this;
    }

    /**
     * The single live implementation instance, or {@code null} before the port
     * has been constructed.
     */
    private WindowsWindowManager windowManager;

    /**
     * @inheritDoc
     */
    @Override
    public com.codename1.impl.WindowManager getWindowManager() {
        if (windowManager == null) {
            windowManager = new WindowsWindowManager();
        }
        return windowManager;
    }

    public static WindowsImplementation getInstance() {
        return INSTANCE;
    }

    /* -------------------------------------------------------------- helpers */

    private static long peer(Object o) {
        return o == null ? 0L : ((Long) o).longValue();
    }

    private String storagePath(String name) {
        return WindowsNative.storageDir() + getFileSystemSeparator() + name;
    }

    /// The native path of a `file://` URL. This port writes `file://C:/x`,
    /// but the standard form of the same URL is `file:///C:/x` -- which is
    /// what `java.io.File` hands over for an absolute path -- and its leading
    /// slash makes `/C:/x`, a name Windows refuses (error 123).
    private static String stripFileUrl(String path) {
        if (path.startsWith("file://")) {
            String p = path.substring("file://".length());
            if (p.length() > 2 && p.charAt(0) == '/' && p.charAt(2) == ':'
                    && Character.isLetter(p.charAt(1))) {
                return p.substring(1);
            }
            return p;
        }
        return path;
    }

    private static byte[] readFully(InputStream i) throws IOException {
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int read = i.read(buffer);
        while (read > 0) {
            bo.write(buffer, 0, read);
            read = i.read(buffer);
        }
        return bo.toByteArray();
    }

    /* ----------------------------------------------------------- lifecycle */

    /** The port's bundled native (material) theme, embedded in the executable. */
    private static final String NATIVE_THEME_RES = "windowsNativeTheme.res";

    private volatile int screenDpi = 96;

    /**
     * The live implementation instance, captured for {@link #runMainEventLoop()}
     * which is static (called straight from the app's main thread). There is only
     * ever one display, so a single static handle is sufficient.
     */
    private static WindowsImplementation mainLoopInstance;

    /// The size the main window opens at, before the user or the window manager
    /// changes it. Set by the generated bootstrap stub from the `desktop.width` and
    /// `desktop.height` build hints, BEFORE Display.init: init creates the window,
    /// and a resize afterwards would lay the first form out twice.
    private static int defaultWindowWidth = 800;
    private static int defaultWindowHeight = 600;

    /// Called by the generated bootstrap stub only; see defaultWindowWidth.
    ///
    /// @param width the window's initial content width in pixels; ignored unless positive
    /// @param height the window's initial content height in pixels; ignored unless positive
    public static void setDefaultWindowSize(int width, int height) {
        if (width > 0) {
            defaultWindowWidth = width;
        }
        if (height > 0) {
            defaultWindowHeight = height;
        }
    }

    /// The C crypto kernels when the translator linked them (an
    /// application that uses the elliptic-curve or Keccak APIs), otherwise
    /// the default engine.
    @Override
    public com.codename1.security.CryptoEngine createCryptoEngine() {
        return com.codename1.security.NativeCryptoEngine.create(super.createCryptoEngine());
    }

    @Override
    public void init(Object m) {
        // The class library (vm/JavaAPI) reaches the EDT, the log, secure
        // random bytes, digests and locale symbols through Codename One.
        com.codename1.impl.CoreJdkHostInstaller.install();
        WindowsNative.initDisplay("Codename One", defaultWindowWidth, defaultWindowHeight);
        windowGraphicsPeer = WindowsNative.getWindowGraphics();
        windowGraphics = Long.valueOf(windowGraphicsPeer);
        defaultFont = Long.valueOf(WindowsNative.getDefaultFont());
        screenDpi = WindowsNative.screenDpi();
        if (screenDpi <= 0) {
            screenDpi = 96;
        }
        mainLoopInstance = this;
        // Passkeys over webauthn.dll. Registering costs nothing at startup: the
        // DLL is loaded the first time WebAuthnClient asks isSupported().
        com.codename1.io.webauthn.WebAuthnNativeImpl.init();
        // Deferred, not installed here: an application that installs its own theme
        // with setThemeProps -- every Flutter application, and any theme without
        // @includeNativeBool -- resets the table and discards this one before
        // anything reads it, and parsing and applying it was about 26ms of every
        // launch of the transpiled Flutter gallery, all of it thrown away. It is
        // still installed for an application with no theme of its own, the moment
        // anything first reads the theme. See UIManager.setDeferredBaseTheme.
        com.codename1.ui.plaf.UIManager.getInstance().setDeferredBaseTheme(new Runnable() {
            @Override
            public void run() {
                installNativeTheme();
            }
        });
    }

    /**
     * The app's main thread calls this after {@code Display.init()} to keep the
     * process alive and own the Win32 message pump. Window messages are delivered
     * to the thread that created the window (this one), so input must be pumped
     * and dispatched here -- not on the EDT, which is a separate thread that
     * sleeps on the Display lock. Each pumped batch is drained into Codename One
     * via {@link #drainInput()} (pointerPressed/keyPressed/sizeChanged), and those
     * calls notify the Display lock, waking the EDT to lay out and repaint.
     *
     * <p>This mirrors how every desktop Codename One port feeds events from the
     * native UI thread to the EDT; it returns only when the window closes.</p>
     */
    public static void runMainEventLoop() {
        WindowsImplementation impl = mainLoopInstance;
        // Flush anything queued while the window was being created (e.g. the
        // initial WM_SIZE) before we start blocking for new messages.
        if (impl != null) {
            impl.drainInput();
        }
        while (WindowsNative.pumpMessages()) {
            if (impl != null) {
                impl.drainInput();
            }
        }
    }

    /* Desktop pixel conversion uses the real screen DPI rather than the mobile
     * density buckets, so mm-based theme metrics are sized correctly. dipCount
     * is in thousandths of a millimetre (see Display.convertToPixels). */
    @Override
    public int convertToPixels(int dipCount, boolean horizontal) {
        return Math.round(dipCount * (screenDpi / 25.4f));
    }

    @Override
    public int getDeviceDensity() {
        if (screenDpi >= 240) {
            return Display.DENSITY_VERY_HIGH;
        }
        if (screenDpi >= 180) {
            return Display.DENSITY_HIGH;
        }
        if (screenDpi >= 120) {
            return Display.DENSITY_MEDIUM;
        }
        return Display.DENSITY_LOW;
    }

    @Override
    public boolean hasNativeTheme() {
        InputStream in = getResourceAsStream(WindowsImplementation.class, "/" + NATIVE_THEME_RES);
        if (in == null) {
            return false;
        }
        try {
            in.close();
        } catch (IOException ignore) {
        }
        return true;
    }

    /**
     * Applies the port's bundled native theme (a material theme shipped next to
     * the executable) as the base look, mirroring how the iOS port installs
     * iOSModernTheme.res. An app that loads its own theme layers over this.
     * Silently does nothing when the theme resource is absent. This is the
     * framework hook (UIManager calls it for {@code @includeNativeBool} themes);
     * init() defers it (UIManager.setDeferredBaseTheme) so an app with no
     * theme of its own still gets it, without paying for it when the app installs one.
     */
    private boolean installingNativeTheme;

    @Override
    public void installNativeTheme() {
        // Re-entrancy guard. UIManager.buildTheme() calls installNativeTheme()
        // for any theme carrying @includeNativeBool: true. The bundled native
        // theme can itself carry that flag -- a CSS theme staged as the native
        // theme keeps `includeNativeBool: true` from the app's #Constants -- so
        // setThemeProps() below would recurse straight back into this method and
        // re-open/re-apply the resource forever: the EDT never returns and the
        // heap is exhausted before the first frame (observed as the native theme
        // resource being loaded hundreds of times until a GC-thread crash). The
        // native theme only needs to install once; the nested request is a no-op.
        if (installingNativeTheme) {
            return;
        }
        InputStream in = getResourceAsStream(WindowsImplementation.class, "/" + NATIVE_THEME_RES);
        if (in == null) {
            return;
        }
        installingNativeTheme = true;
        try {
            com.codename1.ui.util.Resources r = com.codename1.ui.util.Resources.open(in);
            String[] names = r.getThemeResourceNames();
            if (names != null && names.length > 0) {
                com.codename1.ui.plaf.UIManager.getInstance().setThemeMap(r.getThemeMap(names[0]));
            }
        } catch (Throwable t) {
            // A bad/absent theme must not stop the app from starting.
        } finally {
            installingNativeTheme = false;
            try {
                in.close();
            } catch (IOException ignore) {
            }
        }
    }

    /* ------------------------------------------- BrowserComponent (WebView2) */

    @Override
    public boolean isNativeBrowserComponentSupported() {
        return WindowsNative.browserSupported();
    }

    @Override
    public com.codename1.ui.PeerComponent createBrowserComponent(Object browserComponent) {
        return new WindowsBrowserComponent((com.codename1.ui.BrowserComponent) browserComponent);
    }

    @Override
    public void setBrowserPage(com.codename1.ui.PeerComponent browserPeer, String html, String baseUrl) {
        ((WindowsBrowserComponent) browserPeer).setHtml(html);
    }

    @Override
    public void setBrowserURL(com.codename1.ui.PeerComponent browserPeer, String url) {
        ((WindowsBrowserComponent) browserPeer).setUrl(url);
    }

    @Override
    public void browserExecute(com.codename1.ui.PeerComponent browserPeer, String javaScript) {
        ((WindowsBrowserComponent) browserPeer).execute(javaScript);
    }

    /* ----------------------------------------------- generic native peers */

    // Wraps an app @NativeInterface-returned native widget (a child HWND boxed as
    // a long[]) in a PeerComponent that places/sizes/shows the HWND over the
    // lightweight component -- the generic peer-placement path (the analog of iOS
    // NativeIPhoneView), used by native interfaces and the camera preview.
    @Override
    public com.codename1.ui.PeerComponent createNativePeer(Object nativeComponent) {
        if (nativeComponent instanceof long[]) {
            return new WindowsGenericPeer(nativeComponent);
        }
        return super.createNativePeer(nativeComponent);
    }

    // Direct3D 11 backend for the portable 3D API (com.codename1.gpu). The
    // surface reports unsupported (createPeer returns null) when Direct3D cannot
    // be initialized, matching the port's "real data or unsupported" rule.
    private final com.codename1.impl.gpu.GpuImplementation gpuImpl =
            new com.codename1.impl.gpu.GpuImplementation() {
        @Override
        public com.codename1.ui.PeerComponent createPeer(com.codename1.gpu.RenderView view) {
            WindowsGLSurface surface = new WindowsGLSurface(view);
            if (surface.getContextPeer() == 0) {
                return null;
            }
            return surface;
        }

        @Override
        public void setContinuous(com.codename1.ui.PeerComponent peer, boolean continuous) {
            if (peer instanceof WindowsGLSurface) {
                ((WindowsGLSurface) peer).setContinuous(continuous);
            }
        }

        @Override
        public void requestRender(com.codename1.ui.PeerComponent peer) {
            if (peer instanceof WindowsGLSurface) {
                ((WindowsGLSurface) peer).requestRender();
            }
        }
    };

    @Override
    public com.codename1.impl.gpu.GpuImplementation getGpuImplementation() {
        return gpuImpl;
    }

    // SIMD acceleration: SSE2 (x64) / NEON (arm64) backed vector kernels, the
    // x86/ARM analog of the iOS IOSSimd/NEON layer. WindowsSimd.isSupported()
    // returns true and the hot-path operations run native intrinsics; ops it does
    // not override fall back to the portable Simd scalar loop (still correct).
    @Override
    public com.codename1.util.Simd createSimd() {
        return new WindowsSimd();
    }

    // DPAPI-backed secure storage (the desktop analog of the iOS keychain /
    // Android EncryptedSharedPreferences non-prompting store). Used by the
    // networking layer to read API keys / tokens at rest; see WindowsSecureStorage.
    private com.codename1.security.SecureStorage secureStorage;

    @Override
    public com.codename1.security.SecureStorage getSecureStorage() {
        if (secureStorage == null) {
            secureStorage = new WindowsSecureStorage();
        }
        return secureStorage;
    }

    // Windows Hello biometric authentication (WinRT UserConsentVerifier). Reports
    // unsupported honestly when no Hello hardware is present or WinRT is absent.
    private com.codename1.security.Biometrics biometrics;

    @Override
    public com.codename1.security.Biometrics getBiometrics() {
        if (biometrics == null) {
            biometrics = new WindowsBiometrics();
        }
        return biometrics;
    }

    // Real BLE central via the in-process libcn1ble engine (btleplug -> WinRT),
    // reached through the native WindowsBleBridge. Peripheral / L2CAP / classic
    // report unsupported (btleplug is central-only).
    private com.codename1.bluetooth.Bluetooth bluetooth;

    @Override
    public com.codename1.bluetooth.Bluetooth getBluetooth() {
        if (bluetooth == null) {
            bluetooth = new com.codename1.impl.bluetooth.NativeBluetooth(
                    new WindowsBleBridge());
        }
        return bluetooth;
    }

    private com.codename1.health.Health health;

    /// Returns a local health store. There is no platform health provider
    /// on this port, so the store reports
    /// {@code HealthAvailability.LOCAL_ONLY}: reads and writes work and
    /// are this app's own, but nothing else writes into it. The Bluetooth
    /// sensor layer is unaffected and works fully.
    @Override
    public com.codename1.health.Health getHealth() {
        // Guarded because everything the store serializes is per-instance:
        // the authorization queue, the subscription registry, drain
        // coalescing and the persisted-cursor lock. Two threads racing this
        // getter each got their own store, and two stores coordinate on
        // nothing -- they would launch overlapping permission flows despite
        // the queue inside each one being correct.
        synchronized (WindowsImplementation.class) {
            if (health == null) {
                health = new com.codename1.impl.health.LocalHealth();
            }
            return health;
        }
    }

    private com.codename1.home.spi.HomeBridge homeBridge;

    private com.codename1.impl.nearby.LocalNearbyBridge nearbyBridge;

    /// Returns a local simulated home. There is no HomeKit or Google Home on
    /// this port, so the bridge reports
    /// {@code HomeAvailability.LOCAL_ONLY}: the accessories are furnished by
    /// {@code SyntheticHome}, reads and writes work and are durable, and
    /// nothing outside this app can see them.
    ///
    /// Worth having rather than answering unsupported, because almost all of a
    /// smart-home feature -- laying out a room, wiring a control to a write,
    /// rendering an unreachable accessory -- is code that has nothing to do
    /// with hardware, and a port that reported nothing would make all of it
    /// testable only on a phone.
    @Override
    public com.codename1.home.spi.HomeBridge getHomeBridge() {
        // Guarded because the bridge holds the graph, the current trait
        // values and the undelivered-change queues. Two threads racing this
        // getter would each get their own home, and two homes coordinate on
        // nothing -- a write through one would be invisible to a
        // subscription registered against the other.
        synchronized (WindowsImplementation.class) {
            if (homeBridge == null) {
                com.codename1.impl.home.LocalHomeBridge local =
                        new com.codename1.impl.home.LocalHomeBridge();
                com.codename1.impl.home.SyntheticHome.populate(local);
                homeBridge = local;
            }
            return homeBridge;
        }
    }

    /// The nearby bridge for the native Windows port: a simulated
    /// implementation rather than no implementation, for the same reason
    /// [#getHomeBridge()] carries one.
    /// Ranging UI, an association flow and a transport screen are almost
    /// entirely code with nothing to do with radios, and a port that reported
    /// nothing would make all of it testable only on a pair of phones.
    ///
    /// It reports `LOCAL_ONLY`, never `AVAILABLE`, so an app can tell the
    /// developer the peers it is tracking are not real.
    @Override
    public com.codename1.nearby.spi.NearbyBridge getNearbyBridge() {
        // Guarded for the reason the home bridge is: the bridge holds the
        // live sessions, the association store and the connection set, and
        // two threads racing this getter would each get their own -- a
        // session prepared through one would be invisible to the other.
        synchronized (WindowsImplementation.class) {
            if (nearbyBridge == null) {
                com.codename1.impl.nearby.LocalNearbyBridge local =
                        new com.codename1.impl.nearby.LocalNearbyBridge();
                com.codename1.impl.nearby.SyntheticNearby.populate(local);
                nearbyBridge = local;
            }
            return nearbyBridge;
        }
    }


    // WinRT Geolocator-backed location. getCurrentLocation reports OUT_OF_SERVICE
    // honestly when Windows location is disabled / denied.
    private com.codename1.location.LocationManager locationManager;

    @Override
    public com.codename1.location.LocationManager getLocationManager() {
        if (locationManager == null) {
            locationManager = new WindowsLocationManager();
        }
        return locationManager;
    }

    /* ------------------------------------------------------------ contacts
     * Backed by the WinRT ContactStore (cn1_windows_winrt.cpp). One native call
     * returns every contact as a delimited blob which is parsed and briefly
     * cached here so getAllContacts() + the per-id getContactById() the base
     * runs in a loop share a single store read. */
    private java.util.HashMap<String, String[]> contactCache;

    private java.util.HashMap<String, String[]> contacts() {
        if (contactCache == null) {
            contactCache = new java.util.HashMap<String, String[]>();
            String blob = WindowsNative.contactsGetAll();
            if (blob != null && blob.length() > 0) {
                // Not String.split: the device class library has no String member that
                // takes a regular expression. An application's calls are moved to
                // StringRegex by its own build, which never sees this class, so here
                // the call reached the link as an undefined symbol.
                String[] records = com.codename1.util.regex.StringRegex.split(blob, "\u001e");
                for (int i = 0; i < records.length; i++) {
                    String[] f = com.codename1.util.regex.StringRegex.split(records[i], "\u001f", -1);
                    if (f.length >= 1 && f[0].length() > 0) {
                        contactCache.put(f[0], f);
                    }
                }
            }
        }
        return contactCache;
    }

    @Override
    public String[] getAllContacts(boolean withNumbers) {
        java.util.HashMap<String, String[]> all = contacts();
        java.util.ArrayList<String> ids = new java.util.ArrayList<String>();
        for (String[] f : all.values()) {
            // withNumbers filters to contacts that have a phone number.
            if (!withNumbers || (f.length > 2 && f[2].length() > 0)) {
                ids.add(f[0]);
            }
        }
        return ids.toArray(new String[ids.size()]);
    }

    @Override
    public com.codename1.contacts.Contact getContactById(String id) {
        String[] f = contacts().get(id);
        if (f == null) {
            return null;
        }
        com.codename1.contacts.Contact c = new com.codename1.contacts.Contact();
        c.setId(f[0]);
        if (f.length > 1) {
            c.setDisplayName(f[1]);
        }
        if (f.length > 2 && f[2].length() > 0) {
            c.setPrimaryPhoneNumber(f[2]);
            java.util.Hashtable phones = new java.util.Hashtable();
            phones.put("mobile", f[2]);
            c.setPhoneNumbers(phones);
        }
        if (f.length > 3 && f[3].length() > 0) {
            c.setPrimaryEmail(f[3]);
            java.util.Hashtable emails = new java.util.Hashtable();
            emails.put("home", f[3]);
            c.setEmails(emails);
        }
        return c;
    }

    @Override
    public int getDisplayWidth() {
        return WindowsNative.getDisplayWidth();
    }

    @Override
    public int getDisplayHeight() {
        return WindowsNative.getDisplayHeight();
    }

    @Override
    public void flushGraphics() {
        WindowsNative.flushGraphics(windowGraphicsPeer, 0, 0, getDisplayWidth(), getDisplayHeight());
    }

    /*
     * Rasterize linear gradients on the fly (direct drawLine strips) rather than
     * caching them in a mutable Image, matching iOS / Android / JavaScript. The
     * cached path draws the gradient via impl.drawImage, which -- unlike the core
     * drawLine primitives -- does NOT pre-add the graphics' xTranslate to the
     * blit position. LinearGradientPaint.paint sets a rotation matrix that
     * Graphics.setTransform conjugates with T(xTranslate) (since
     * isTranslationSupported() is false here), so the un-translated drawImage
     * lands off-cell: the SVG gradient_circle / clipped_badge fills rendered
     * outside their clip (an empty disc) while solid fills under the same clip
     * were fine. Disabling the cache routes the fill through drawLine, which
     * positions correctly.
     */
    @Override
    protected boolean cacheLinearGradients() {
        return false;
    }

    /* --------------------------------------------------------------- camera */

    // The richer com.codename1.camera CameraImpl (device camera API): a Media
    // Foundation capture session with an image-based live preview peer, stills and
    // a frame listener (WindowsCameraImpl). Video/flash/zoom/focus are honestly
    // reported unsupported there (a generic desktop webcam exposes none via the
    // source reader). The legacy Capture API capturePhoto below remains for the
    // simple "take a photo" path.
    @Override
    public com.codename1.impl.CameraImpl createCameraImpl() {
        return new WindowsCameraImpl();
    }

    // Legacy Capture API: capturePhoto grabs a single real frame from the default
    // webcam via Media Foundation (cn1_windows_camera.cpp) -- the honest desktop
    // snapshot, never synthetic.
    @Override
    public void capturePhoto(final com.codename1.ui.events.ActionListener response) {
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                String result = null;
                try {
                    int[] dims = new int[2];
                    int[] argb = WindowsNative.cameraCaptureFrame(dims);
                    if (argb != null && dims[0] > 0 && dims[1] > 0) {
                        byte[] png = WindowsNative.encodeArgbToPng(argb, dims[0], dims[1]);
                        String path = WindowsNative.storageDir() + getFileSystemSeparator()
                                + "cn1photo" + System.currentTimeMillis() + ".png";
                        OutputStream os = openOutputStream(path);
                        os.write(png);
                        os.close();
                        result = "file://" + path.replace('\\', '/');
                    }
                } catch (Throwable err) {
                    err.printStackTrace();
                }
                final com.codename1.ui.events.ActionEvent ev = result != null
                        ? new com.codename1.ui.events.ActionEvent(result) : null;
                Display.getInstance().callSerially(new Runnable() {
                    @Override
                    public void run() {
                        response.actionPerformed(ev);
                    }
                });
            }
        }, "cn1-windows-capturephoto");
        t.setDaemon(true);
        t.start();
    }

    @Override
    public void flushGraphics(int x, int y, int width, int height) {
        WindowsNative.flushGraphics(windowGraphicsPeer, x, y, width, height);
    }

    /// Issue #5273: confine a clip set while a component paints to its flushed
    /// (dirty) region. The Windows port draws screen ops immediately into a
    /// persistent Direct2D surface (RETAIN_CONTENTS on-screen, the WIC bitmap in
    /// offscreen capture), so without this an oversized clip would escape the
    /// repainted sub-region and overwrite pixels outside it that stay stale until
    /// a full repaint -- the same defect the iOS Metal and Linux Cairo backends
    /// had, caught by the graphics-partial-flush-clip-escape screenshot test.
    @Override
    protected void setPaintDirtyRegionClip(int x, int y, int width, int height) {
        if (windowGraphicsPeer != 0) {
            WindowsNative.setFlushRect(windowGraphicsPeer, x, y, width, height);
        }
    }

    /*
     * Capture the already-rendered window instead of the base behaviour, which
     * re-paints the current form into a fresh mutable image
     * (current.paintComponent(img.getGraphics(), true)). Re-painting a *heavy*
     * form into a mutable-image target drops every grid cell after the first --
     * the screenshot suite's draw-arc (100 concentric arcs/cell) and
     * draw-image-rect came out with only the top-left quadrant filled while the
     * rest stayed form background. The live window target painted the same form
     * correctly through the normal flush path, so read it back directly. In CI
     * the window is the headless WIC bitmap, so captureWindowToPngBytes returns
     * the current frame; if it is not WIC-backed (on-screen HWND target) it
     * returns null and we fall back to the base mutable-image capture.
     */
    @Override
    public void screenshot(com.codename1.util.SuccessCallback<Image> callback) {
        byte[] png = WindowsNative.captureWindowToPngBytes();
        if (png != null && png.length > 0) {
            try {
                callback.onSucess(Image.createImage(new java.io.ByteArrayInputStream(png)));
                return;
            } catch (IOException ex) {
                ex.printStackTrace();
            }
        }
        super.screenshot(callback);
    }

    @Override
    public void edtIdle(boolean enter) {
        // Intentionally empty: the Win32 message pump and input dispatch run on the
        // main thread (see runMainEventLoop), and the EDT is woken by the Display
        // lock notifications those dispatches trigger. The EDT therefore idles by
        // sleeping on the lock like every other Codename One platform -- it must
        // not pump or drain on its own (it is not the window's owning thread).
    }

    // High bits the native layer ORs into a pointer event's key field to flag the
    // input source (see cn1_windows.h CN1_PE_TOUCH_FLAG / CN1_PE_PEN_FLAG); the low
    // byte is the button bitmask (PointerEvent.MASK_*).
    private static final int POINTER_BUTTON_BITS = 0xFF;
    private static final int POINTER_TOUCH_FLAG = 256;
    private static final int POINTER_PEN_FLAG = 512;

    // Decodes the native pointer key field (button mask + touch/pen flags) into the
    // cross-platform PointerEvent metadata for the next dispatched pointer event, so
    // the rich pointer / context-menu APIs report the real button and device type.
    private void markPointer(int keyField) {
        int mask = keyField & POINTER_BUTTON_BITS;
        int type;
        if ((keyField & POINTER_PEN_FLAG) != 0) {
            type = com.codename1.ui.events.PointerEvent.TYPE_STYLUS;
        } else if ((keyField & POINTER_TOUCH_FLAG) != 0) {
            type = com.codename1.ui.events.PointerEvent.TYPE_TOUCH;
        } else {
            type = com.codename1.ui.events.PointerEvent.TYPE_MOUSE;
        }
        int button;
        if (mask == 0) {
            mask = com.codename1.ui.events.PointerEvent.MASK_PRIMARY;
            button = com.codename1.ui.events.PointerEvent.BUTTON_PRIMARY;
        } else if ((mask & com.codename1.ui.events.PointerEvent.MASK_PRIMARY) != 0) {
            button = com.codename1.ui.events.PointerEvent.BUTTON_PRIMARY;
        } else if ((mask & com.codename1.ui.events.PointerEvent.MASK_SECONDARY) != 0) {
            button = com.codename1.ui.events.PointerEvent.BUTTON_SECONDARY;
        } else if ((mask & com.codename1.ui.events.PointerEvent.MASK_MIDDLE) != 0) {
            button = com.codename1.ui.events.PointerEvent.BUTTON_MIDDLE;
        } else if ((mask & com.codename1.ui.events.PointerEvent.MASK_BACK) != 0) {
            button = com.codename1.ui.events.PointerEvent.BUTTON_BACK;
        } else {
            button = com.codename1.ui.events.PointerEvent.BUTTON_FORWARD;
        }
        setPointerEventMetadata(button, mask, type, 1f, 0, 0, 0, 0, false);
    }

    void dispatchPointerHover(int windowId, int x, int y, int keyField) {
        // Keep the native mouse/pen source, but hover has no contact pressure.
        // markPointer resets the other fields so earlier contact metadata cannot leak in.
        markPointer(keyField);
        setPointerButton(com.codename1.ui.events.PointerEvent.BUTTON_NONE, 0);
        setPointerPressure(0f);
        setPointerHovering(true);
        windowPointerHover(windowId, x, y);
    }

    // WM_DPICHANGED carries the new monitor DPI; ordinary appearance events carry zero.
    // Publish it before the EDT rebuilds any theme metrics using convertToPixels().
    void dispatchThemeSettingsChanged(int dpi) {
        if (dpi > 0 && dpi != screenDpi) {
            screenDpi = dpi;
            refreshForDpiChange();
        }
        Display.getInstance().nativeThemeSettingsChanged();
    }

    void refreshForDpiChange() {
        if (!Display.isInitialized()) {
            return;
        }
        Display.getInstance().callSerially(new Runnable() {
            @Override
            public void run() {
                // A monitor change can leave all appearance settings equal. Rebuild
                // physical-unit fonts and invalidate preferred sizes regardless.
                com.codename1.ui.plaf.UIManager.getInstance().refreshTheme();
                com.codename1.ui.Form form = Display.getInstance().getCurrent();
                if (form != null) {
                    form.refreshTheme(true);
                    form.repaint();
                }
                for (com.codename1.ui.Window window : Desktop.getInstance().getWindows()) {
                    window.refreshTheme(true);
                    window.revalidateLater();
                    window.repaint();
                }
            }
        });
    }

    private void drainInput() {
        while (WindowsNative.pollEvent(eventScratch)) {
            int type = eventScratch[0];
            int x = eventScratch[1];
            int y = eventScratch[2];
            int key = eventScratch[3];
            // Zero is the main window, which is every event this port produced
            // before desktop windows existed.
            int windowId = eventScratch[4];
            switch (type) {
                case EVENT_POINTER_PRESSED:
                    markPointer(key);
                    windowPointerPressed(windowId, x, y);
                    break;
                case EVENT_POINTER_RELEASED:
                    markPointer(key);
                    windowPointerReleased(windowId, x, y);
                    break;
                case EVENT_POINTER_DRAGGED:
                    markPointer(key);
                    windowPointerDragged(windowId, x, y);
                    break;
                case EVENT_POINTER_HOVER:
                    // Routed by window id rather than restricted to the main one.
                    // windowPointerHover hands a secondary window's event to that
                    // window's own Desktop instance, so a control in one reaches the
                    // hover state like any other; the earlier main-window-only guard
                    // made hover unreachable there.
                    dispatchPointerHover(windowId, x, y, key);
                    break;
                case EVENT_KEY_PRESSED:
                    reportGamepadKey(key, true);
                    windowKeyPressed(windowId, key);
                    break;
                case EVENT_KEY_RELEASED:
                    reportGamepadKey(key, false);
                    windowKeyReleased(windowId, key);
                    break;
                case EVENT_SIZE_CHANGED:
                    if (windowId == 0) {
                        sizeChanged(x, y);
                    } else {
                        Desktop.getInstance().windowSizeChanged(windowId, x, y);
                    }
                    break;
                case EVENT_WINDOW_CLOSE:
                    Desktop.getInstance().windowCloseRequested(windowId);
                    break;
                case EVENT_THEME_SETTINGS_CHANGED:
                    dispatchThemeSettingsChanged(key);
                    break;
                case EVENT_WINDOW_FOCUS:
                    if (key != 0) { Display.getInstance().nativeThemeSettingsChanged(); }
                    Desktop.getInstance().windowFocusChanged(windowId, key != 0);
                    break;
                case EVENT_WINDOW_MONITOR:
                    Desktop.getInstance().windowMonitorChanged(windowId);
                    break;
                case EVENT_WINDOW_SHOWN:
                    Desktop.getInstance().windowShowNotify(windowId);
                    break;
                case EVENT_WINDOW_HIDDEN:
                    Desktop.getInstance().windowHideNotify(windowId);
                    break;
                case EVENT_WINDOW_MOVED:
                    Desktop.getInstance().windowMoved(windowId);
                    break;
                case EVENT_MONITORS_CHANGED:
                    Desktop.getInstance().monitorsChanged();
                    break;
                case EVENT_MOUSE_WHEEL:
                    // key carries the signed wheel delta (multiple of WHEEL_DELTA).
                    // A forward (positive) notch reveals content above, i.e. drags
                    // the finger down -> positive scrollY. Map through the shared
                    // CodenameOneImplementation.pointerWheelMoved scroll gesture.
                    windowPointerWheelMoved(windowId, x, y, 0, wheelUnits(key), false, 0);
                    break;
                case EVENT_MOUSE_HWHEEL:
                    // A positive horizontal notch tilts right (scrolls content
                    // left), i.e. drags the finger left -> negative scrollX.
                    windowPointerWheelMoved(windowId, x, y, -wheelUnits(key), 0, false, 0);
                    break;
                case EVENT_PINCH_BEGIN:
                    pinchScale = 1f;
                    Display.getInstance().firePinchBeginGesture();
                    break;
                case EVENT_PINCH_END:
                    pinchScale = 1f;
                    Display.getInstance().firePinchReleaseGesture(x, y);
                    break;
                case EVENT_PINCH:
                    // The native reports the change SINCE THE LAST EVENT, and
                    // Component.pinch() is specified as the factor since the
                    // gesture began: ImageViewer computes currentZoom * scale
                    // and only moves currentZoom in pinchReleased(). Forwarding
                    // the increment made a whole gesture land on its last tiny
                    // step, so a pinch barely zoomed at all.
                    pinchScale *= key / GESTURE_FIXED;
                    com.codename1.ui.Desktop.getInstance().windowMagnifyGesture(windowId, x, y, pinchScale);
                    break;
                case EVENT_ROTATE:
                    // key is the incremental rotation in 1/10000 radians.
                    com.codename1.ui.Desktop.getInstance().windowRotationGesture(windowId, x, y, key / GESTURE_FIXED);
                    break;
                case EVENT_CLOSE:
                    Display.getInstance().exitApplication();
                    break;
                case EVENT_ACCESSIBILITY_ACTION:
                    AccessibilityActionTarget actionTarget = accessibilityActionTargets.get(Integer.valueOf(key));
                    if (actionTarget != null) {
                        performAccessibilityAction(actionTarget.nodeId, actionTarget.actionId, null);
                    }
                    break;
                case EVENT_MENU_COMMAND:
                    fireNativeMenuCommand(key);
                    break;
                case EVENT_TRAY_CLICK:
                    com.codename1.desktop.SystemTray.fireClicked();
                    break;
                case EVENT_TRAY_MENU:
                    com.codename1.desktop.SystemTray.fireMenuItem(key);
                    break;
                case EVENT_HOTKEY:
                    com.codename1.desktop.GlobalHotkeys.fireHotkey(key);
                    break;
                default:
                    break;
            }
        }
        // A clicked notification balloon hands its id back here; deliver it to the
        // app's LocalNotificationCallback like the mobile ports do.
        String clicked = WindowsNative.notificationPollClicked();
        if (clicked != null) {
            dispatchLocalNotification(clicked);
        }
        // Floating widget window events (clicks inside action hit-rects, drag
        // moves) are queued on the pump thread by cn1_windows_widgets.cpp and
        // drained here alongside every other input queue. The bridge routes
        // clicks through Surfaces.dispatchAction, which marshals to the EDT.
        if (surfaceBridge != null) {
            String widgetEvent = WindowsNative.widgetPollEvent();
            while (widgetEvent != null) {
                surfaceBridge.handleNativeEvent(widgetEvent);
                widgetEvent = WindowsNative.widgetPollEvent();
            }
        }
    }

    /* ------------------------------------------------------ external surfaces */

    // volatile: created lazily on the EDT (getSurfaceBridge), read by the main
    // pump thread inside drainInput
    private volatile WindowsWidgetBridge surfaceBridge;

    /**
     * The Windows lowering of {@code com.codename1.surfaces}: floating layered
     * widget windows plus a live activity pill (see {@link WindowsWidgetBridge}).
     * Lazy so apps that never touch the surfaces API pay nothing.
     */
    @Override
    public com.codename1.surfaces.spi.SurfaceBridge getSurfaceBridge() {
        if (surfaceBridge == null) {
            surfaceBridge = new WindowsWidgetBridge();
        }
        return surfaceBridge;
    }

    /// {@inheritDoc}
    ///
    /// Only the main surface. The native side keeps one accessibility tree for the
    /// process -- every window here is served by the same provider -- so projecting a
    /// secondary window's nodes would install them as the application's and replace the
    /// main surface's with them, while an update for a window that is not focused would
    /// describe the wrong surface entirely. A window therefore has no accessibility yet
    /// rather than the wrong accessibility, which is where this stood before there were
    /// windows to get wrong. Per-surface native storage is what would lift it.
    ///
    /// #### Parameters
    ///
    /// - `changeType`: bit mask of `AccessibilityManager.CHANGE_*` constants
    ///
    /// - `windowId`: the surface that changed, zero for the main one
    @Override
    public void accessibilityTreeChanged(int changeType, int windowId) {
        if (windowId != 0) {
            return;
        }
        accessibilityTreeChanged(changeType);
    }

    @Override
    public void accessibilityTreeChanged(int changeType) {
        AccessibilityTreeSnapshot tree = getAccessibilityTreeSnapshot();
        Set<String> liveActionKeys = new HashSet<String>();
        WindowsNative.accessibilityBegin();
        for (AccessibilityNodeSnapshot node : tree.getNodes().values()) {
            int flags = (node.isFocusable() ? 1 : 0) | (node.isFocused() ? 2 : 0)
                    | (Boolean.TRUE.equals(node.getEnabled()) ? 4 : 0)
                    | (Boolean.TRUE.equals(node.getSelected()) ? 8 : 0)
                    | (node.getChecked().ordinal() << 4)
                    | (Boolean.TRUE.equals(node.getExpanded()) ? 64 : 0)
                    | (Boolean.TRUE.equals(node.getInvalid()) ? 128 : 0);
            com.codename1.ui.geom.Rectangle b = node.getBounds();
            WindowsNative.accessibilityNode(node.getId(), node.getParentId(), node.getRole().name(), accessibilityName(node),
                    accessibilityDescription(node), node.getValue(), b.getX(), b.getY(), b.getWidth(), b.getHeight(), flags);
            for (AccessibilityAction action : node.getActions()) {
                if (action.isEnabled()) {
                    String actionKey = accessibilityActionKey(node.getId(), action.getId());
                    liveActionKeys.add(actionKey);
                    WindowsNative.accessibilityAction(node.getId(), action.getId(),
                            accessibilityActionToken(node.getId(), action.getId()),
                            action.getLabel() == null ? action.getId() : action.getLabel());
                }
            }
        }
        WindowsNative.accessibilityEnd(changeType);
        Iterator<Map.Entry<String, Integer>> iterator = accessibilityActionTokens.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<String, Integer> entry = iterator.next();
            if (!liveActionKeys.contains(entry.getKey())) {
                accessibilityActionTargets.remove(entry.getValue());
                iterator.remove();
            }
        }
    }

    private int accessibilityActionToken(long nodeId, String actionId) {
        String key = accessibilityActionKey(nodeId, actionId);
        Integer existing = accessibilityActionTokens.get(key);
        if (existing != null) {
            accessibilityActionTargets.put(existing, new AccessibilityActionTarget(nodeId, actionId));
            return existing.intValue();
        }
        int candidate = nextAccessibilityActionToken;
        while (accessibilityActionTargets.containsKey(Integer.valueOf(candidate))) {
            candidate = nextAccessibilityActionToken(candidate);
        }
        nextAccessibilityActionToken = nextAccessibilityActionToken(candidate);
        Integer token = Integer.valueOf(candidate);
        accessibilityActionTokens.put(key, token);
        accessibilityActionTargets.put(token, new AccessibilityActionTarget(nodeId, actionId));
        return candidate;
    }

    private int nextAccessibilityActionToken(int current) {
        return current == Integer.MAX_VALUE ? 1 : current + 1;
    }

    private String accessibilityActionKey(long nodeId, String actionId) {
        return nodeId + "\n" + actionId;
    }

    private static final class AccessibilityActionTarget {
        final long nodeId;
        final String actionId;

        AccessibilityActionTarget(long nodeId, String actionId) {
            this.nodeId = nodeId;
            this.actionId = actionId;
        }
    }

    // The provider has no value pattern, so a value -- what a named field holds, the choice of a
    // picker -- is read as part of the name, "Name, Logo", or it would not be read at all.
    private static String accessibilityName(AccessibilityNodeSnapshot node) {
        String label = node.getLabel();
        String value = node.getValue();
        if (value == null || value.length() == 0 || node.getRange() != null) return label;
        return label == null || label.length() == 0 ? value : label + ", " + value;
    }

    private String accessibilityDescription(AccessibilityNodeSnapshot node) {
        StringBuilder out = new StringBuilder();
        // an empty field's hint is its name, which is read already
        if (node.getHint() != null && !node.getHint().equals(node.getLabel())) out.append(node.getHint());
        if (node.getDescription() != null) {
            if (out.length() > 0) out.append(". ");
            out.append(node.getDescription());
        }
        if (node.getValidationError() != null) {
            if (out.length() > 0) out.append(". ");
            out.append(node.getValidationError());
        }
        return out.length() == 0 ? null : out.toString();
    }

    @Override
    public boolean isAccessibilityTreeSupported() {
        return true;
    }

    /* --------------------------------------------------- local notifications
     * Desktop semantic (mirrors the JavaSE port): while the app runs, a Timer
     * fires the notification at its scheduled time and Shell_NotifyIcon shows a
     * tray balloon; clicking it dispatches the id to the app's
     * LocalNotificationCallback. */
    private java.util.Timer localNotificationsTimer;
    private final java.util.HashMap<String, java.util.TimerTask> localNotifications =
            new java.util.HashMap<String, java.util.TimerTask>();

    @Override
    public void scheduleLocalNotification(final com.codename1.notifications.LocalNotification notif,
            long firstTime, int repeat) {
        if (localNotificationsTimer == null) {
            localNotificationsTimer = new java.util.Timer();
        }
        java.util.TimerTask old = localNotifications.get(notif.getId());
        if (old != null) {
            old.cancel();
        }
        java.util.TimerTask task = new java.util.TimerTask() {
            @Override
            public void run() {
                WindowsNative.showNotification(notif.getId(), notif.getAlertTitle(), notif.getAlertBody());
            }
        };
        localNotifications.put(notif.getId(), task);
        long period = repeatPeriod(repeat);
        if (period <= 0) {
            localNotificationsTimer.schedule(task, new Date(firstTime));
        } else {
            localNotificationsTimer.schedule(task, new Date(firstTime), period);
        }
    }

    @Override
    public void cancelLocalNotification(String notificationId) {
        java.util.TimerTask task = localNotifications.remove(notificationId);
        if (task != null) {
            task.cancel();
        }
    }

    private static long repeatPeriod(int repeat) {
        switch (repeat) {
            case com.codename1.notifications.LocalNotification.REPEAT_MINUTE:
                return 60 * 1000L;
            case com.codename1.notifications.LocalNotification.REPEAT_HOUR:
                return 60 * 60 * 1000L;
            case com.codename1.notifications.LocalNotification.REPEAT_DAY:
                return 24 * 60 * 60 * 1000L;
            case com.codename1.notifications.LocalNotification.REPEAT_WEEK:
                return 7 * 24 * 60 * 60 * 1000L;
            default:
                return 0L;
        }
    }

    private void dispatchLocalNotification(final String notificationId) {
        Object app = getCurrentApplicationInstance();
        if (app instanceof com.codename1.notifications.LocalNotificationCallback) {
            final com.codename1.notifications.LocalNotificationCallback cb =
                    (com.codename1.notifications.LocalNotificationCallback) app;
            Display.getInstance().callSerially(new Runnable() {
                @Override
                public void run() {
                    cb.localNotificationReceived(notificationId);
                }
            });
        }
    }

    /**
     * Converts a raw Win32 wheel delta (a signed multiple of {@link #WHEEL_DELTA})
     * into a pixel scroll distance for {@link #pointerWheelMoved}. Scaled through
     * the real screen DPI so one notch travels a comparable physical distance at
     * any density.
     */
    private int wheelUnits(int delta) {
        int notches = delta / WHEEL_DELTA;
        if (notches == 0) {
            // Sub-notch high-resolution wheels still deliver a fraction of travel.
            notches = delta > 0 ? 1 : -1;
        }
        return notches * convertToPixels(15, true);
    }

    @Override
    public Object getNativeGraphics() {
        return windowGraphics;
    }

    @Override
    public Object getNativeGraphics(Object image) {
        return Long.valueOf(WindowsNative.getImageGraphics(peer(image)));
    }

    /* ------------------------------------------------------------- transforms
     * Direct2D supports 2D affine transforms natively, so the port implements
     * the Transform SPI (charts, rotated/scaled drawing, transition effects rely
     * on it -- the default impl throws "Transforms not supported"). The native
     * transform object is a 6-element double affine [m00,m10,m01,m11,m02,m12]:
     * x' = m00*x + m01*y + m02, y' = m10*x + m11*y + m12. 3D/perspective is not
     * supported. The current per-graphics transform is tracked here and pushed to
     * the render target via WindowsNative.setTransform. */
    private final java.util.HashMap<Long, com.codename1.ui.Transform> graphicsTransforms =
            new java.util.HashMap<Long, com.codename1.ui.Transform>();

    @Override
    public boolean isTransformSupported() {
        return true;
    }

    /* The port fully supports 2D affine transforms (setTransform + the legacy
     * scale/rotate below). The base default is false, which made every test that
     * guards on g.isAffineSupported() (Rotate, Scale, AffineScale, ...) bail out
     * and draw "Affine unsupported" instead of the transformed content. */
    @Override
    public boolean isAffineSupported() {
        return true;
    }

    @Override
    public void resetAffine(Object graphics) {
        setTransform(graphics, com.codename1.ui.Transform.makeIdentity());
    }

    /*
     * Software Gaussian blur. Direct2D has a blur effect but it needs the
     * ID2D1DeviceContext/effects pipeline the port's plain render targets don't
     * use; a pure-pixel blur (the same approach iOS/Android fall back to) is
     * simpler and correct. Three box-blur passes approximate a Gaussian; alpha is
     * premultiplied so transparent edges (drop shadows -- the Switch thumb, etc.)
     * blur without dark halos.
     */
    @Override
    public boolean isGaussianBlurSupported() {
        return true;
    }

    @Override
    public Image gaussianBlurImage(Image image, float radius) {
        if (image == null) {
            return image;
        }
        int w = image.getWidth();
        int h = image.getHeight();
        int rad = Math.round(radius);
        if (w <= 0 || h <= 0 || rad <= 0) {
            return image;
        }
        int[] px = image.getRGB();
        if (px == null || px.length != w * h) {
            return image;
        }
        for (int i = 0; i < px.length; i++) {
            int p = px[i];
            int a = p >>> 24;
            int r = ((p >> 16) & 0xff) * a / 255;
            int g = ((p >> 8) & 0xff) * a / 255;
            int b = (p & 0xff) * a / 255;
            px[i] = (a << 24) | (r << 16) | (g << 8) | b;
        }
        int[] tmp = new int[px.length];
        for (int pass = 0; pass < 3; pass++) {
            boxBlur(px, tmp, w, h, rad, true);
            boxBlur(tmp, px, w, h, rad, false);
        }
        for (int i = 0; i < px.length; i++) {
            int p = px[i];
            int a = p >>> 24;
            if (a == 0) {
                px[i] = 0;
                continue;
            }
            int r = Math.min(255, ((p >> 16) & 0xff) * 255 / a);
            int g = Math.min(255, ((p >> 8) & 0xff) * 255 / a);
            int b = Math.min(255, (p & 0xff) * 255 / a);
            px[i] = (a << 24) | (r << 16) | (g << 8) | b;
        }
        // Callers composite ON TOP of the blur result -- Switch blurs its thumb's
        // drop shadow and then draws the knob onto the blurred image -- so the
        // result has to be drawable. Image.createImage(int[], w, h) builds an
        // ARGB-backed CN1Image with no Direct2D render target, and
        // getImageGraphics then answers 0: Graphics wraps a null peer, and every
        // subsequent draw either vanishes or dereferences it. Blit the pixels
        // into a mutable image so the port matches JavaSE, where the blur result
        // is a BufferedImage and getGraphics has always worked.
        Image blurred = Image.createImage(px, w, h);
        Image drawable = Image.createImage(w, h, 0);
        drawable.getGraphics().drawImage(blurred, 0, 0);
        return drawable;
    }

    /** One separable box-blur pass over premultiplied ARGB; edges clamp. */
    private static void boxBlur(int[] src, int[] dst, int w, int h, int rad, boolean horizontal) {
        int div = 2 * rad + 1;
        if (horizontal) {
            for (int y = 0; y < h; y++) {
                int row = y * w;
                for (int x = 0; x < w; x++) {
                    int aSum = 0, rSum = 0, gSum = 0, bSum = 0;
                    for (int k = -rad; k <= rad; k++) {
                        int xx = x + k;
                        if (xx < 0) {
                            xx = 0;
                        } else if (xx >= w) {
                            xx = w - 1;
                        }
                        int p = src[row + xx];
                        aSum += p >>> 24;
                        rSum += (p >> 16) & 0xff;
                        gSum += (p >> 8) & 0xff;
                        bSum += p & 0xff;
                    }
                    dst[row + x] = ((aSum / div) << 24) | ((rSum / div) << 16) | ((gSum / div) << 8) | (bSum / div);
                }
            }
        } else {
            for (int x = 0; x < w; x++) {
                for (int y = 0; y < h; y++) {
                    int aSum = 0, rSum = 0, gSum = 0, bSum = 0;
                    for (int k = -rad; k <= rad; k++) {
                        int yy = y + k;
                        if (yy < 0) {
                            yy = 0;
                        } else if (yy >= h) {
                            yy = h - 1;
                        }
                        int p = src[yy * w + x];
                        aSum += p >>> 24;
                        rSum += (p >> 16) & 0xff;
                        gSum += (p >> 8) & 0xff;
                        bSum += p & 0xff;
                    }
                    dst[y * w + x] = ((aSum / div) << 24) | ((rSum / div) << 16) | ((gSum / div) << 8) | (bSum / div);
                }
            }
        }
    }

    /*
     * Two different questions share this name. The no-arg form (reached via
     * Transform.isPerspectiveSupported()) asks whether the transform MATH does the
     * homogeneous w-divide -- it does (Matrix), so graphics-transform-perspective
     * can project its own corners. The Object form (reached via
     * Graphics.isPerspectiveTransformSupported()) asks whether the GRAPHICS can
     * RENDER a primitive under a perspective matrix -- it cannot: the Direct2D
     * target is 2D-affine and setTransform only keeps the affine sub-matrix. So it
     * must return false, otherwise FlipTransition / ComponentReplace(flip) draw the
     * form image under a perspective transform whose perspective term is dropped,
     * collapsing the mid-flip frames to nothing (black). Returning false makes the
     * flip use its 2D scaled-drawImage fallback, which renders.
     */
    @Override
    public boolean isPerspectiveTransformSupported() {
        return true;
    }

    @Override
    public boolean isTransformSupported(Object graphics) {
        return true;
    }

    @Override
    public boolean isPerspectiveTransformSupported(Object graphics) {
        return false;
    }

    // The transform SPI is backed by Matrix (a pure-Java 4x4, shared with the iOS
    // port). A 4x4 is required because the 3D test content (graphics-transform-
    // perspective / -camera) composes makeIdentity -> translate/scale/rotate over
    // a real z axis -> concatenate(makePerspective) and projects the model corners
    // through transformPoint, which performs the homogeneous (w) divide. The
    // Direct2D render target itself stays a 2D affine: setTransform(graphics, ...)
    // extracts the affine sub-matrix for the native layer, while any perspective
    // projection happens here in Java (transformPoint) before a primitive is drawn.
    @Override
    public Object makeTransformAffine(double m00, double m10, double m01, double m11, double m02, double m12) {
        return Matrix.make(new float[] {
            (float) m00, (float) m10, 0, 0,
            (float) m01, (float) m11, 0, 0,
            0, 0, 1, 0,
            (float) m02, (float) m12, 0, 1
        });
    }

    @Override
    public void setTransformAffine(Object nt, double m00, double m10, double m01, double m11, double m02, double m12) {
        ((Matrix) nt).setData(new float[] {
            (float) m00, (float) m10, 0, 0,
            (float) m01, (float) m11, 0, 0,
            0, 0, 1, 0,
            (float) m02, (float) m12, 0, 1
        });
    }

    @Override
    public Object makeTransformTranslation(float x, float y, float z) {
        return Matrix.makeTranslation(x, y, z);
    }

    @Override
    public void setTransformTranslation(Object nt, float x, float y, float z) {
        ((Matrix) nt).setTranslation(x, y, z);
    }

    @Override
    public Object makeTransformScale(float sx, float sy, float sz) {
        Matrix out = Matrix.makeIdentity();
        out.scale(sx, sy, sz);
        return out;
    }

    @Override
    public void setTransformScale(Object nt, float sx, float sy, float sz) {
        Matrix out = (Matrix) nt;
        out.setIdentity();
        out.scale(sx, sy, sz);
    }

    @Override
    public Object makeTransformRotation(float angle, float x, float y, float z) {
        return Matrix.makeRotation(angle, x, y, z);
    }

    @Override
    public void setTransformRotation(Object nt, float angle, float x, float y, float z) {
        Matrix m = (Matrix) nt;
        m.setIdentity();
        m.rotate(angle, x, y, z);
    }

    @Override
    public Object makeTransformPerspective(float fovy, float aspect, float zNear, float zFar) {
        return Matrix.makePerspective(fovy, aspect, zNear, zFar);
    }

    @Override
    public void setTransformPerspective(Object nt, float fovy, float aspect, float zNear, float zFar) {
        ((Matrix) nt).setPerspective(fovy, aspect, zNear, zFar);
    }

    @Override
    public Object makeTransformOrtho(float left, float right, float bottom, float top, float near, float far) {
        return Matrix.makeOrtho(left, right, bottom, top, near, far);
    }

    @Override
    public void setTransformOrtho(Object nt, float left, float right, float bottom, float top, float near, float far) {
        ((Matrix) nt).setOrtho(left, right, bottom, top, near, far);
    }

    @Override
    public Object makeTransformCamera(float eyeX, float eyeY, float eyeZ, float centerX, float centerY, float centerZ, float upX, float upY, float upZ) {
        return Matrix.makeCamera(eyeX, eyeY, eyeZ, centerX, centerY, centerZ, upX, upY, upZ);
    }

    @Override
    public void setTransformCamera(Object nt, float eyeX, float eyeY, float eyeZ, float centerX, float centerY, float centerZ, float upX, float upY, float upZ) {
        ((Matrix) nt).setCamera(eyeX, eyeY, eyeZ, centerX, centerY, centerZ, upX, upY, upZ);
    }

    @Override
    public void transformRotate(Object nt, float angle, float x, float y, float z) {
        ((Matrix) nt).rotate(angle, x, y, z);
    }

    @Override
    public void transformTranslate(Object nt, float x, float y, float z) {
        ((Matrix) nt).translate(x, y, z);
    }

    @Override
    public void transformScale(Object nt, float x, float y, float z) {
        ((Matrix) nt).scale(x, y, z);
    }

    @Override
    public Object makeTransformIdentity() {
        return Matrix.makeIdentity();
    }

    @Override
    public void setTransformIdentity(Object nt) {
        ((Matrix) nt).setIdentity();
    }

    @Override
    public Object makeTransformInverse(Object nt) {
        Matrix copy = ((Matrix) nt).copy();
        return copy.invert() ? copy : null;
    }

    @Override
    public void setTransformInverse(Object nt) throws com.codename1.ui.Transform.NotInvertibleException {
        if (!((Matrix) nt).invert()) {
            throw new com.codename1.ui.Transform.NotInvertibleException();
        }
    }

    @Override
    public void copyTransform(Object src, Object dest) {
        ((Matrix) dest).setData(((Matrix) src).getData());
    }

    @Override
    public void concatenateTransform(Object t1, Object t2) {
        ((Matrix) t1).concatenate((Matrix) t2);
    }

    @Override
    public boolean transformNativeEqualsImpl(Object t1, Object t2) {
        if (t1 == null) {
            return t2 == null;
        }
        if (t2 == null) {
            return false;
        }
        return java.util.Arrays.equals(((Matrix) t1).getData(), ((Matrix) t2).getData());
    }

    // Project a point through the 4x4, performing the homogeneous (w) divide so a
    // perspective transform foreshortens correctly. The base implementation throws
    // "Transforms not supported", which the lightweight Picker's 3D Scene hits
    // while projecting its wheel bounds -- the throw propagates through paint and
    // wedges the EDT in a repaint loop.
    @Override
    public void transformPoint(Object nativeTransform, float[] in, float[] out) {
        ((Matrix) nativeTransform).transformPoints(Math.min(3, in.length), in, 0, out, 0, 1);
    }

    @Override
    public void transformPoints(Object nativeTransform, int pointSize, float[] in, int srcPos, float[] out, int destPos, int numPoints) {
        ((Matrix) nativeTransform).transformPoints(pointSize, in, srcPos, out, destPos, numPoints);
    }

    @Override
    public void setTransform(Object graphics, com.codename1.ui.Transform transform) {
        long g = peer(graphics);
        if (transform == null) {
            graphicsTransforms.remove(Long.valueOf(g));
            WindowsNative.setTransform(g, 1, 0, 0, 1, 0, 0);
            return;
        }
        graphicsTransforms.put(Long.valueOf(g), transform.copy());
        // Pull the 2D affine sub-matrix out of the 4x4 (column-major: m00,m10 at
        // [0],[1]; m01,m11 at [4],[5]; m02,m12 -- the translation -- at [12],[13]).
        // The render target is affine-only; any perspective term is applied in Java
        // (transformPoint) before drawing, never pushed down to Direct2D.
        float[] d = ((Matrix) transform.getNativeTransform()).getData();
        WindowsNative.setTransform(g, d[0], d[1], d[4], d[5], d[12], d[13]);
    }

    @Override
    public com.codename1.ui.Transform getTransform(Object graphics) {
        com.codename1.ui.Transform t = graphicsTransforms.get(Long.valueOf(peer(graphics)));
        return t == null ? com.codename1.ui.Transform.makeIdentity() : t.copy();
    }

    @Override
    public void getTransform(Object graphics, com.codename1.ui.Transform t) {
        com.codename1.ui.Transform cur = graphicsTransforms.get(Long.valueOf(peer(graphics)));
        if (cur == null) {
            t.setIdentity();
        } else {
            t.setTransform(cur);
        }
    }

    /*
     * Legacy affine API (g.scale / g.rotate / g.rotateRadians). The base impl is a
     * no-op ("Affine unsupported"), so these did nothing -- graphics-rotate and any
     * g.scale-based drawing rendered untransformed. Compose onto the current
     * transform exactly as the JavaSE/iOS ports do; getTransform/setTransform
     * already handle the component cell offset.
     */
    @Override
    public void scale(Object graphics, float x, float y) {
        com.codename1.ui.Transform t = getTransform(graphics);
        t.scale(x, y);
        setTransform(graphics, t);
    }

    @Override
    public void rotate(Object graphics, float angle) {
        rotate(graphics, angle, 0, 0);
    }

    @Override
    public void rotate(Object graphics, float angle, int pivotX, int pivotY) {
        com.codename1.ui.Transform t = getTransform(graphics);
        t.rotate(angle, pivotX, pivotY);
        setTransform(graphics, t);
    }

    /*
     * translateMatrix composes the translation directly onto the affine matrix --
     * the matrix-correct counterpart of the integer translate accumulator -- so it
     * pairs with scale()/rotate() exactly as on iOS/JavaSE/Android. Without this
     * the base falls back to translate(int,int): a following g.scale() then
     * multiplies that integer cell anchor, which threw the inscribed-triangle-grid
     * cells off-panel (the sy=2 row rendered below the panel and vanished). Since
     * the port already drives all of scale/rotate/setTransform through one Matrix,
     * advertise support and compose here too.
     */
    @Override
    public boolean isTranslateMatrixSupported() {
        return true;
    }

    @Override
    public void translateMatrix(Object graphics, float x, float y) {
        com.codename1.ui.Transform t = getTransform(graphics);
        t.translate(x, y);
        setTransform(graphics, t);
    }

    /* ------------------------------------------------------- graphics state */

    @Override
    public int getColor(Object graphics) {
        return WindowsNative.getColor(peer(graphics));
    }

    @Override
    public void setColor(Object graphics, int rgb) {
        WindowsNative.setColor(peer(graphics), rgb);
    }

    @Override
    public void setAlpha(Object graphics, int alpha) {
        WindowsNative.setAlpha(peer(graphics), alpha);
    }

    @Override
    public int getAlpha(Object graphics) {
        return WindowsNative.getAlpha(peer(graphics));
    }

    @Override
    public void setNativeFont(Object graphics, Object font) {
        WindowsNative.setNativeFont(peer(graphics), peer(font));
    }

    @Override
    public int getClipX(Object graphics) {
        return WindowsNative.getClipX(peer(graphics));
    }

    @Override
    public int getClipY(Object graphics) {
        return WindowsNative.getClipY(peer(graphics));
    }

    @Override
    public int getClipWidth(Object graphics) {
        return WindowsNative.getClipWidth(peer(graphics));
    }

    @Override
    public int getClipHeight(Object graphics) {
        return WindowsNative.getClipHeight(peer(graphics));
    }

    @Override
    public void setClip(Object graphics, int x, int y, int width, int height) {
        WindowsNative.setClip(peer(graphics), x, y, width, height);
    }

    @Override
    public void clipRect(Object graphics, int x, int y, int width, int height) {
        com.codename1.ui.Transform t = getTransform(graphics);
        if (t == null || t.isIdentity()) {
            WindowsNative.clipRect(peer(graphics), x, y, width, height);
            return;
        }
        /* Under a rotation/scale the clip rect becomes a transformed quad (the
         * clip-under-rotation case). Pass the RAW rect corners; the native layer
         * applies the transform captured at setClip time as the mask transform, so
         * the clip lands exactly where the (equally transformed) drawing does. */
        float[] coords = {
            x,         y,
            x + width, y,
            x + width, y + height,
            x,         y + height
        };
        int[] types = { 0, 1, 1, 1, 4 };
        WindowsNative.setClipShape(peer(graphics), coords, types, 5, 1);
    }

    @Override
    public boolean isShapeClipSupported(Object graphics) {
        return true;
    }

    @Override
    public void setClip(Object graphics, Shape shape) {
        if (shape == null) {
            return;
        }
        FlatPath fp = flattenShape(shape);
        /* The reference renderer clips a straight-edge polygon to its bounding box but
         * tessellates a curved clip precisely -- pixel-verified against the goldens:
         * graphics-clip's triangle fills its whole bbox, while the SVG gradient_circle
         * and clipped_badge clip to the exact curve. Mirror that: MOVE/LINE/CLOSE only
         * -> bbox; any QUAD/CUBIC -> precise geometry. */
        boolean curved = false;
        for (int i = 0; i < fp.typeCount; i++) {
            if (fp.types[i] == 2 || fp.types[i] == 3) {
                curved = true;
                break;
            }
        }
        if (curved) {
            /* Pass the RAW path. cn1WinPushClip applies the world transform captured
             * at setClip time as the layer maskTransform, so a curved clip lands
             * exactly where drawShape draws the same path -- correct under scale/
             * rotate. Pre-transforming the points here instead double-counted the cell
             * offset under a GeneratedSVGImage's viewBox scale and pushed the gradient
             * fill off its clip disc. */
            WindowsNative.setClipShape(peer(graphics), fp.coords, fp.types, fp.typeCount, fp.windingRule);
            return;
        }
        /* Polygon: clip to the screen-space bounding box (axis-aligned rect clip).
         * Transform the corners through the current affine for the bbox since the
         * rect-clip path carries no transform of its own. */
        float[] c = fp.coords;
        com.codename1.ui.Transform t = getTransform(graphics);
        if (t != null && !t.isIdentity()) {
            float[] in = new float[2];
            float[] out = new float[2];
            for (int i = 0; i + 1 < c.length; i += 2) {
                in[0] = c[i];
                in[1] = c[i + 1];
                t.transformPoint(in, out);
                c[i] = out[0];
                c[i + 1] = out[1];
            }
        }
        float minX = Float.MAX_VALUE, minY = Float.MAX_VALUE;
        float maxX = -Float.MAX_VALUE, maxY = -Float.MAX_VALUE;
        for (int i = 0; i + 1 < c.length; i += 2) {
            minX = Math.min(minX, c[i]);
            maxX = Math.max(maxX, c[i]);
            minY = Math.min(minY, c[i + 1]);
            maxY = Math.max(maxY, c[i + 1]);
        }
        if (maxX >= minX) {
            WindowsNative.setClip(peer(graphics), (int) Math.floor(minX), (int) Math.floor(minY),
                    (int) Math.ceil(maxX - minX), (int) Math.ceil(maxY - minY));
        }
    }

    /* Clip stack. The base pushClip/popClip are unimplemented no-ops, so a
     * clipRect inside push/pop never restored -- the narrowed clip leaked to
     * everything drawn afterwards (visible as the clip test's quadrants clipping
     * each other). Save/restore the rect clip explicitly. */
    private final java.util.HashMap<Long, java.util.ArrayList<int[]>> clipStacks =
            new java.util.HashMap<Long, java.util.ArrayList<int[]>>();

    @Override
    public void pushClip(Object graphics) {
        Long g = Long.valueOf(peer(graphics));
        java.util.ArrayList<int[]> stack = clipStacks.get(g);
        if (stack == null) {
            stack = new java.util.ArrayList<int[]>();
            clipStacks.put(g, stack);
        }
        stack.add(new int[] {
                getClipX(graphics), getClipY(graphics), getClipWidth(graphics), getClipHeight(graphics)
        });
    }

    @Override
    public void popClip(Object graphics) {
        java.util.ArrayList<int[]> stack = clipStacks.get(Long.valueOf(peer(graphics)));
        if (stack != null && !stack.isEmpty()) {
            int[] c = stack.remove(stack.size() - 1);
            setClip(graphics, c[0], c[1], c[2], c[3]);
        }
    }

    /* ------------------------------------------------------------- drawing */

    @Override
    public void drawLine(Object graphics, int x1, int y1, int x2, int y2) {
        WindowsNative.drawLine(peer(graphics), x1, y1, x2, y2);
    }

    @Override
    public void fillRect(Object graphics, int x, int y, int width, int height) {
        WindowsNative.fillRect(peer(graphics), x, y, width, height);
    }

    @Override
    public void drawRect(Object graphics, int x, int y, int width, int height) {
        WindowsNative.drawRect(peer(graphics), x, y, width, height);
    }

    @Override
    public void drawRoundRect(Object graphics, int x, int y, int width, int height, int arcWidth, int arcHeight) {
        WindowsNative.drawRoundRect(peer(graphics), x, y, width, height, arcWidth, arcHeight);
    }

    @Override
    public void fillRoundRect(Object graphics, int x, int y, int width, int height, int arcWidth, int arcHeight) {
        WindowsNative.fillRoundRect(peer(graphics), x, y, width, height, arcWidth, arcHeight);
    }

    /*
     * Direct2D fills/strokes path geometry natively, so the port supports arbitrary
     * shapes. This is what makes RoundBorder / RoundRectBorder (material pill
     * buttons, rounded dialogs, chat bubbles) and Graphics.fillShape/drawShape
     * render -- the base impl returns false and those backgrounds stay blank.
     */
    @Override
    public boolean isShapeSupported(Object graphics) {
        return true;
    }

    @Override
    public void fillShape(Object graphics, Shape shape) {
        FlatPath fp = flattenShape(shape);
        WindowsNative.fillShape(peer(graphics), fp.coords, fp.types, fp.typeCount, fp.windingRule);
    }

    @Override
    public void drawShape(Object graphics, Shape shape, Stroke stroke) {
        FlatPath fp = flattenShape(shape);
        float lineWidth = stroke != null ? stroke.getLineWidth() : 1f;
        WindowsNative.drawShape(peer(graphics), fp.coords, fp.types, fp.typeCount, fp.windingRule, lineWidth);
    }

    /*
     * The base fillPolygon / drawPolygon are software scanline fills built on
     * drawLine -- aliased, and slow (one drawLine per raster row). Route them
     * through the Direct2D path geometry instead so polygons (e.g. the projected
     * 3D quads in graphics-transform-perspective / -camera, which transformPoint
     * has already projected to screen-space corners) fill anti-aliased and match
     * the AA goldens the other ports produce.
     */
    @Override
    public void fillPolygon(Object graphics, int[] xPoints, int[] yPoints, int nPoints) {
        if (nPoints <= 0) {
            return;
        }
        com.codename1.ui.geom.GeneralPath p = new com.codename1.ui.geom.GeneralPath();
        p.moveTo(xPoints[0], yPoints[0]);
        for (int i = 1; i < nPoints; i++) {
            p.lineTo(xPoints[i], yPoints[i]);
        }
        p.closePath();
        fillShape(graphics, p);
    }

    @Override
    public void drawPolygon(Object graphics, int[] xPoints, int[] yPoints, int nPoints) {
        if (nPoints <= 0) {
            return;
        }
        com.codename1.ui.geom.GeneralPath p = new com.codename1.ui.geom.GeneralPath();
        p.moveTo(xPoints[0], yPoints[0]);
        for (int i = 1; i < nPoints; i++) {
            p.lineTo(xPoints[i], yPoints[i]);
        }
        p.closePath();
        drawShape(graphics, p, new Stroke(1f, Stroke.CAP_BUTT, Stroke.JOIN_MITER, 1f));
    }

    /** Flattened path data handed to the native geometry builder. */
    private static final class FlatPath {
        final float[] coords;
        final int[] types;
        final int typeCount;
        final int windingRule;

        FlatPath(float[] coords, int[] types, int typeCount, int windingRule) {
            this.coords = coords;
            this.types = types;
            this.typeCount = typeCount;
            this.windingRule = windingRule;
        }
    }

    /** Walks a Shape's PathIterator into the (coords, types) arrays the native
     *  Direct2D path-geometry builder consumes. Segment ops map to
     *  0=move,1=line,2=quad,3=cubic,4=close. */
    private FlatPath flattenShape(Shape shape) {
        PathIterator it = shape.getPathIterator();
        int windingRule = it.getWindingRule();
        float[] coords = new float[64];
        int[] types = new int[32];
        int ci = 0;
        int ti = 0;
        float[] seg = new float[6];
        while (!it.isDone()) {
            int type = it.currentSegment(seg);
            int mapped;
            int n;
            switch (type) {
                case PathIterator.SEG_MOVETO: mapped = 0; n = 2; break;
                case PathIterator.SEG_LINETO: mapped = 1; n = 2; break;
                case PathIterator.SEG_QUADTO: mapped = 2; n = 4; break;
                case PathIterator.SEG_CUBICTO: mapped = 3; n = 6; break;
                case PathIterator.SEG_CLOSE: mapped = 4; n = 0; break;
                default: mapped = 1; n = 2; break;
            }
            if (ti >= types.length) {
                int[] nt = new int[types.length * 2];
                System.arraycopy(types, 0, nt, 0, types.length);
                types = nt;
            }
            types[ti++] = mapped;
            for (int k = 0; k < n; k++) {
                if (ci >= coords.length) {
                    float[] nc = new float[coords.length * 2];
                    System.arraycopy(coords, 0, nc, 0, coords.length);
                    coords = nc;
                }
                coords[ci++] = seg[k];
            }
            it.next();
        }
        float[] trimmedCoords = new float[ci];
        System.arraycopy(coords, 0, trimmedCoords, 0, ci);
        int[] trimmedTypes = new int[ti];
        System.arraycopy(types, 0, trimmedTypes, 0, ti);
        return new FlatPath(trimmedCoords, trimmedTypes, ti, windingRule);
    }

    @Override
    public void fillArc(Object graphics, int x, int y, int width, int height, int startAngle, int arcAngle) {
        WindowsNative.fillArc(peer(graphics), x, y, width, height, startAngle, arcAngle);
    }

    @Override
    public void drawArc(Object graphics, int x, int y, int width, int height, int startAngle, int arcAngle) {
        WindowsNative.drawArc(peer(graphics), x, y, width, height, startAngle, arcAngle);
    }

    @Override
    public void drawString(Object graphics, String str, int x, int y) {
        WindowsNative.drawString(peer(graphics), str, x, y);
    }

    @Override
    public void drawImage(Object graphics, Object img, int x, int y) {
        WindowsNative.drawImage(peer(graphics), peer(img), x, y);
    }

    /// Direct2D scales while it draws (drawImageScaled: the same bitmap, clip and
    /// linear interpolation as the unscaled draw, into a w x h rectangle), so this
    /// port can draw an image at any size directly. It used to answer the
    /// inherited false, and Graphics.drawImage(img, x, y, w, h) then scaled the
    /// picture first -- which for an EncodedImage means EncodedImage.scaled:
    /// decode, scale, RE-ENCODE to PNG (or lossy JPEG for an opaque picture),
    /// decode again, on every paint. The Linux port had the identical gap; the
    /// transpiled Flutter gallery ran 13 PNG encodes before its first frame there.
    @Override
    public boolean isScaledImageDrawingSupported() {
        return true;
    }

    @Override
    public void drawImage(Object graphics, Object img, int x, int y, int w, int h) {
        // The native builds its destination as x..x+w, y..y+h and has no guard of
        // its own; a degenerate or inverted rectangle has nothing to draw.
        if (w <= 0 || h <= 0) {
            return;
        }
        WindowsNative.drawImageScaled(peer(graphics), peer(img), x, y, w, h);
    }

    @Override
    public void drawRGB(Object graphics, int[] rgbData, int offset, int x, int y, int w, int h, boolean processAlpha) {
        WindowsNative.drawRGB(peer(graphics), rgbData, offset, x, y, w, h, processAlpha);
    }

    /* -------------------------------------------------------------- fonts */

    @Override
    public Object createFont(int face, int style, int size) {
        return Long.valueOf(WindowsNative.createFont(face, style, size));
    }

    @Override
    public Object getDefaultFont() {
        return defaultFont;
    }

    @Override
    public int stringWidth(Object nativeFont, String str) {
        return WindowsNative.stringWidth(peer(nativeFont == null ? defaultFont : nativeFont), str);
    }

    @Override
    public int charWidth(Object nativeFont, char ch) {
        return WindowsNative.charWidth(peer(nativeFont == null ? defaultFont : nativeFont), ch);
    }

    @Override
    public int charsWidth(Object nativeFont, char[] ch, int offset, int length) {
        return WindowsNative.charsWidth(peer(nativeFont == null ? defaultFont : nativeFont), ch, offset, length);
    }

    @Override
    public int getHeight(Object nativeFont) {
        return WindowsNative.fontHeight(peer(nativeFont == null ? defaultFont : nativeFont));
    }

    // The native draw puts the baseline this far below y; the inherited default
    // (70 percent of the height) is a guess that TextBaselineTest catches on Windows.
    @Override
    public int getFontAscent(Object nativeFont) {
        return WindowsNative.fontAscent(peer(nativeFont == null ? defaultFont : nativeFont));
    }

    @Override
    public int getFontDescent(Object nativeFont) {
        return Math.max(0, getHeight(nativeFont) - getFontAscent(nativeFont));
    }

    @Override
    public boolean isTrueTypeSupported() {
        return true;
    }

    @Override
    public boolean isNativeFontSchemeSupported() {
        return true;
    }

    @Override
    public boolean isTrueTypeStreamSupported() {
        // Asked of the system rather than assumed: without DirectWrite's in-memory
        // loader every createTrueTypeFontFromData would answer null.
        return WindowsNative.isFontMemoryLoadingSupported();
    }

    /// True when data starts with a TrueType (0x00010000 or 'true'), OpenType
    /// CFF ('OTTO') or collection ('ttcf') tag.
    private static boolean isSfntHeader(byte[] data) {
        if (data == null || data.length < 12) {
            return false;
        }
        int tag = ((data[0] & 0xff) << 24) | ((data[1] & 0xff) << 16)
                | ((data[2] & 0xff) << 8) | (data[3] & 0xff);
        return tag == 0x00010000 || tag == 0x74727565 || tag == 0x4f54544f
                || tag == 0x74746366;
    }

    @Override
    public Object loadTrueTypeFontFromData(String fontName, byte[] data) {
        // The contract for data that is not a font is null. Bytes without an
        // SFNT header are rejected here; bytes with one that the native loader
        // still cannot parse or register make it answer 0, which is null too.
        if (!isSfntHeader(data)) {
            return null;
        }
        long font = WindowsNative.loadTrueTypeFontFromMemory(fontName, data);
        return font == 0 ? null : Long.valueOf(font);
    }

    @Override
    public Object loadTrueTypeFont(String fontName, String fileName) {
        long font = 0;
        // Bundled TTFs (material-design-font.ttf and any app font) ship as
        // classpath resources embedded in the exe -- load them straight from the
        // executable via the DirectWrite in-memory loader so there is no file
        // next to the exe. Falls back to the file-based loader (a font staged
        // beside the exe) when the resource isn't embedded.
        if (fileName != null && isBundledFontFile(fileName)) {
            byte[] data = readResourceFully("/" + fileName);
            if (data != null) {
                font = WindowsNative.loadTrueTypeFontFromMemory(fontName, data);
            }
        }
        if (font == 0) {
            font = WindowsNative.loadTrueTypeFont(fontName, fileName);
        }
        if (font == 0) {
            return null;
        }
        return Long.valueOf(font);
    }

    /**
     * True for a font the app bundles. DirectWrite reads the SFNT container
     * whether the outlines are glyf or CFF, so OpenType is as loadable as
     * TrueType here.
     */
    private static boolean isBundledFontFile(String fileName) {
        return endsWithIgnoreCase(fileName, ".ttf") || endsWithIgnoreCase(fileName, ".otf");
    }

    /** Locale-independent case-insensitive suffix test. */
    private static boolean endsWithIgnoreCase(String value, String suffix) {
        return value != null && value.length() >= suffix.length()
                && value.regionMatches(true, value.length() - suffix.length(), suffix, 0, suffix.length());
    }

    /** Reads an embedded classpath resource fully into a byte[], or null. */
    private byte[] readResourceFully(String resource) {
        InputStream in = getResourceAsStream(WindowsImplementation.class, resource);
        if (in == null) {
            return null;
        }
        try {
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) != -1) {
                out.write(buf, 0, n);
            }
            return out.toByteArray();
        } catch (IOException ex) {
            return null;
        } finally {
            try {
                in.close();
            } catch (IOException ignore) {
            }
        }
    }

    @Override
    public Object deriveTrueTypeFont(Object font, float size, int weight) {
        return Long.valueOf(WindowsNative.deriveTrueTypeFont(peer(font), size, weight));
    }

    /* -------------------------------------------------------------- images */

    @Override
    public Object createImage(int[] rgb, int width, int height) {
        return Long.valueOf(WindowsNative.createImageFromARGB(rgb, width, height));
    }

    @Override
    public Object createImage(String path) throws IOException {
        return Long.valueOf(WindowsNative.createImageFromFile(stripFileUrl(path)));
    }

    @Override
    public Object createImage(InputStream i) throws IOException {
        byte[] data = readFully(i);
        return Long.valueOf(WindowsNative.createImageFromBytes(data, 0, data.length));
    }

    @Override
    public Object createImage(byte[] bytes, int offset, int len) {
        return Long.valueOf(WindowsNative.createImageFromBytes(bytes, offset, len));
    }

    @Override
    public Object createMutableImage(int width, int height, int fillColor) {
        return Long.valueOf(WindowsNative.createMutableImage(width, height, fillColor));
    }

    @Override
    public int getImageWidth(Object i) {
        return WindowsNative.imageWidth(peer(i));
    }

    @Override
    public int getImageHeight(Object i) {
        return WindowsNative.imageHeight(peer(i));
    }

    @Override
    public Object scale(Object nativeImage, int width, int height) {
        return Long.valueOf(WindowsNative.scaleImage(peer(nativeImage), width, height));
    }

    @Override
    public void getRGB(Object nativeImage, int[] arr, int offset, int x, int y, int width, int height) {
        WindowsNative.imageGetRGB(peer(nativeImage), arr, offset, x, y, width, height);
    }

    /* ---------------------------------------------------------- input keys */

    /** The native EDIT-control peer of the field currently being edited, else 0. */
    private long editPeer;
    /** The field currently being edited (the native EDIT stands in for it). */
    private Component editCmp;
    /** Polls the native control for commit (Enter / focus loss) on the EDT. */
    private com.codename1.ui.util.UITimer editPoller;

    /**
     * Native input is supported: while a TextField/TextArea is edited it is
     * overlaid by a real Win32 EDIT control with a native caret, selection,
     * keyboard and IME -- so {@code TextArea} routes here instead of the
     * lightweight (CN1-drawn) editor.
     */
    @Override
    public boolean isNativeInputSupported() {
        return true;
    }

    /**
     * Asynchronous edit mode. editString returns immediately and the native
     * control owns the keystrokes; a UITimer polls for commit and the framework
     * calls {@link #hideTextEditor()} when the user scrolls the editing field away
     * (Component.setScrollY) -- so the overlay never floats detached from its
     * field. (The sync invokeAndBlock alternative would freeze the EDT and miss
     * the scroll-hide hook.)
     */
    @Override
    public boolean isAsyncEditMode() {
        return true;
    }

    /**
     * Overlays a native Win32 EDIT control over the field's text area (inside the
     * field's padding so its border/background still show), styled to match the
     * field's font and colours, and focuses it. Returns immediately (async); the
     * value is delivered through {@code Display.onEditingComplete} when the user
     * commits (Enter on a single-line field) or the edit ends (focus loss, the
     * field scrolling away, or editing another field).
     */
    @Override
    public void editString(final Component cmp, int maxSize, int constraint, String text, int initiatingKeycode) {
        // The kiosk target edits through the shared on-screen keyboard: a panel
        // usually has no physical keyboard, and the system touch keyboard is not
        // dependable once Shell Launcher has replaced explorer.
        if (Embedded.VALUE) {
            com.codename1.impl.EmbeddedTextEditor.edit(cmp, maxSize, constraint, text);
            return;
        }
        // Tapping straight from one field into another: finish the first cleanly
        // before overlaying the new one, so two controls never float at once.
        if (editPeer != 0) {
            commitEdit();
        }
        boolean singleLine = !(cmp instanceof com.codename1.ui.TextArea)
                || ((com.codename1.ui.TextArea) cmp).isSingleLineTextArea();

        com.codename1.ui.plaf.Style s = cmp.getStyle();
        int padL = s.getPaddingLeft(false);
        int padR = s.getPaddingRight(false);
        int padT = s.getPaddingTop();
        int padB = s.getPaddingBottom();
        int x = cmp.getAbsoluteX() + cmp.getScrollX() + padL;
        int y = cmp.getAbsoluteY() + cmp.getScrollY() + padT;
        int w = cmp.getWidth() - padL - padR;
        int h = cmp.getHeight() - padT - padB;

        long fontPeer = 0;
        com.codename1.ui.Font f = s.getFont();
        if (f != null && f.getNativeFont() instanceof Long) {
            fontPeer = ((Long) f.getNativeFont()).longValue();
        }

        // The editor is parented to the window the field lives in; without the slot
        // the EDIT control appeared over the main window while the user typed into a
        // secondary one.
        long peer = WindowsNative.editStringAt(x, y, w, h, text == null ? "" : text,
                singleLine, maxSize, fontPeer, s.getFgColor(), s.getBgColor(), 0,
                WindowsWindowManager.slotForComponent(cmp));
        if (peer == 0) {
            // No native window (headless) -> nothing to edit; complete with the
            // existing text so a caller awaiting the callback still proceeds.
            Display.getInstance().onEditingComplete(cmp, text);
            return;
        }
        editPeer = peer;
        editCmp = cmp;
        // The top level, not the Form: getComponentForm() is null inside a Window, so
        // binding the poller to it meant no timer ran at all there -- the native
        // control's text was never streamed back into the field and the edit never
        // auto-committed.
        com.codename1.ui.TopLevelContainer top = cmp.getTopLevelContainer();
        if (top != null) {
            editPoller = com.codename1.ui.util.UITimer.timer(30, true, top, new Runnable() {
                public void run() {
                    if (editPeer == 0) {
                        return;
                    }
                    if (WindowsNative.editIsDone(editPeer)) {
                        // Read before the editor goes.
                        boolean entered = WindowsNative.editEntered(editPeer);
                        hideTextEditor();
                        if (entered && cmp instanceof com.codename1.ui.TextArea) {
                            // Enter is the desktop's Done key. After the edit has
                            // completed, so the listener reads the text typed.
                            ((com.codename1.ui.TextArea) cmp).fireDoneEvent();
                        }
                        return;
                    }
                    // Mirror the native control's text into the field as the user
                    // types: in async edit mode TextArea.onEditComplete does NOT
                    // write the text back (it assumes the port streams it live, as
                    // iOS does), so the field must be kept in sync here or the edits
                    // are lost. Fires the field's data-change listeners too.
                    syncEditText();
                }
            });
        }
    }

    /** Pushes the native control's current text into the editing field if it changed. */
    private void syncEditText() {
        if (editPeer == 0 || !(editCmp instanceof com.codename1.ui.TextArea)) {
            return;
        }
        String t = WindowsNative.editGetText(editPeer);
        if (t != null && !t.equals(((com.codename1.ui.TextArea) editCmp).getText())) {
            ((com.codename1.ui.TextArea) editCmp).setText(t);
        }
    }

    /**
     * Reads the native control's final text, writes it back to the field (async
     * onEditComplete does not), tears the control down, and fires the field's
     * action/editing-complete events. Does not touch the framework's editingText
     * flag (the caller does) -- used both to finish the current edit before
     * starting another and as the body of {@link #hideTextEditor()}.
     */
    private void commitEdit() {
        long p = editPeer;
        Component c = editCmp;
        if (p == 0) {
            return;
        }
        String txt = WindowsNative.editGetText(p);
        if (txt != null && c instanceof com.codename1.ui.TextArea) {
            ((com.codename1.ui.TextArea) c).setText(txt);
        }
        editPeer = 0;
        editCmp = null;
        if (editPoller != null) {
            editPoller.cancel();
            editPoller = null;
        }
        WindowsNative.editClose(p);
        if (c != null) {
            Display.getInstance().onEditingComplete(c, txt != null ? txt : "");
        }
    }

    /**
     * Framework hook: invoked when the editing field is scrolled away
     * (Component.setScrollY) or editing is ended. Commits and removes the native
     * control, then clears the framework editing state via super.
     */
    @Override
    public void hideTextEditor() {
        commitEdit();
        super.hideTextEditor();
    }

    @Override
    public void stopTextEditing() {
        hideTextEditor();
    }

    /* ----------------------------------------------------------- clipboard */

    /**
     * Copies text to the real Windows clipboard so it pastes into other apps.
     * Non-string objects keep the in-memory lightweight clipboard (via super) for
     * round-tripping within the app. {@code getPasteDataFromClipboard} prefers the
     * system clipboard and falls back to the lightweight one.
     */
    @Override
    public void copyToClipboard(Object obj) {
        String text = getPlainTextForClipboard(obj);
        if (text != null) {
            WindowsNative.clipboardSetText(text);
        }
        if (obj instanceof com.codename1.ui.ClipboardContent) {
            com.codename1.ui.ClipboardContent content = (com.codename1.ui.ClipboardContent) obj;
            /*
             * Each native setter opens/empties the clipboard independently, so the
             * last one wins and clears any format written before it. Order the calls
             * so the richest representation survives: text, then files, then image.
             */
            String[] files = clipboardFilePaths(content);
            if (files != null) {
                WindowsNative.clipboardSetFiles(files);
            }
            // Through clipboardValue, like every other port read: a provider is permitted to
            // fail, and one that did threw the whole copy away rather than the one encoding
            // it could not produce.
            byte[] image = clipboardBytes(content, com.codename1.ui.ClipboardContent.MIME_PNG);
            if (image == null) {
                image = clipboardBytes(content, com.codename1.ui.ClipboardContent.MIME_JPEG);
            }
            if (image == null) {
                image = clipboardBytes(content, com.codename1.ui.ClipboardContent.MIME_GIF);
            }
            if (image != null) {
                WindowsNative.clipboardSetImage(image);
            }
        }
        super.copyToClipboard(obj);
    }

    /**
     * Extracts the MIME_FILE representation of {@code content} as a String[] of
     * paths (a single String path is wrapped), or null when no file list present.
     */
    private static String[] clipboardFilePaths(com.codename1.ui.ClipboardContent content) {
        Object value = clipboardValue(content, com.codename1.ui.ClipboardContent.MIME_FILE);
        if (value instanceof String[]) {
            return (String[]) value;
        }
        if (value instanceof String) {
            return new String[] { (String) value };
        }
        return null;
    }

    @Override
    public Object getPasteDataFromClipboard() {
        String text = WindowsNative.clipboardGetText();
        byte[] image = WindowsNative.clipboardGetImage();
        String[] files = WindowsNative.clipboardGetFiles();
        if (text != null) {
            Object lightweight = super.getPasteDataFromClipboard();
            if (lightweight instanceof com.codename1.ui.ClipboardContent
                    && text.equals(((com.codename1.ui.ClipboardContent) lightweight)
                            .getText(com.codename1.ui.ClipboardContent.MIME_TEXT))) {
                return lightweight;
            }
        }
        if (image != null || files != null) {
            com.codename1.ui.ClipboardContent content = new com.codename1.ui.ClipboardContent();
            if (text != null) {
                content.setData(com.codename1.ui.ClipboardContent.MIME_TEXT, text);
            }
            if (image != null) {
                content.setData(com.codename1.ui.ClipboardContent.MIME_PNG, image);
            }
            if (files != null) {
                content.setData(com.codename1.ui.ClipboardContent.MIME_FILE, files);
            }
            return content;
        }
        if (text != null) {
            return text;
        }
        return super.getPasteDataFromClipboard();
    }

    /* ----------------------------------------------------- shell launches
     * dial / sendSMS / sendMessage / execute all defer to the Windows shell
     * (ShellExecuteW) so they hand off to whatever handler the user actually has
     * registered (browser, dialer, Messaging, mail client). Nothing is
     * fabricated: an absent handler reports false / does nothing rather than
     * pretending to have launched, in keeping with the port's "real or
     * unsupported" rule. */

    /**
     * Opens the given URL with the default registered handler (browser for
     * http(s), the associated app for other schemes / file paths).
     */
    @Override
    public void execute(String url) {
        if (url != null) {
            WindowsNative.shellOpen(url);
        }
    }

    /**
     * Opens the Windows dialer for the number via a {@code tel:} URI. Desktops
     * without a registered dialer simply do nothing (shellOpen reports false).
     */
    @Override
    public void dial(String phoneNumber) {
        if (phoneNumber != null) {
            WindowsNative.shellOpen("tel:" + phoneNumber.trim());
        }
    }

    /**
     * Composes an SMS through the platform Messaging app via an {@code sms:} URI
     * (with the body pre-filled). This is interactive on Windows -- the user
     * confirms in the Messaging app -- so {@link #getSMSSupport()} reports
     * {@code SMS_INTERACTIVE}.
     */
    @Override
    public void sendSMS(String phoneNumber, String message, boolean interactive) throws IOException {
        String uri = "sms:" + (phoneNumber == null ? "" : phoneNumber.trim());
        if (message != null && message.length() > 0) {
            uri += "?body=" + com.codename1.io.Util.encodeUrl(message);
        }
        if (!WindowsNative.shellOpen(uri)) {
            throw new IOException("No SMS handler is registered on this device");
        }
    }

    @Override
    public int getSMSSupport() {
        return Display.SMS_INTERACTIVE;
    }

    /**
     * Opens the platform mail client through a {@code mailto:} URI carrying the
     * recipients, subject and body. Attachments are not expressible in a mailto:
     * URI, so only the textual content is passed.
     */
    /* ----------------------------------------------------------- share
     * WinRT DataTransferManager share UI (cn1_windows_winrt.cpp). Supported only
     * on a WinRT build with a window; shares the text (the common case). */

    @Override
    public boolean isNativeShareSupported() {
        // The WinRT DataTransferManager share UI is always compiled in; it just
        // needs a host window (absent only in headless screenshot mode).
        return getDisplayWidth() > 0;
    }

    @Override
    public void share(String text, String image, String mimeType, com.codename1.ui.geom.Rectangle sourceRect) {
        String title = Display.getInstance().getProperty("AppName", "Share");
        WindowsNative.shareText(text != null ? text : "", title);
    }

    @Override
    public void sendMessage(String[] recipients, String subject, com.codename1.messaging.Message msg) {
        StringBuilder uri = new StringBuilder("mailto:");
        if (recipients != null) {
            for (int i = 0; i < recipients.length; i++) {
                if (i > 0) {
                    uri.append(',');
                }
                uri.append(recipients[i]);
            }
        }
        char sep = '?';
        if (subject != null && subject.length() > 0) {
            uri.append(sep).append("subject=").append(com.codename1.io.Util.encodeUrl(subject));
            sep = '&';
        }
        String body = msg != null ? msg.getContent() : null;
        if (body != null && body.length() > 0) {
            uri.append(sep).append("body=").append(com.codename1.io.Util.encodeUrl(body));
        }
        WindowsNative.shellOpen(uri.toString());
    }

    /* --------------------------------------------------------------- printing
     * Win32 printing (cn1_windows_print.cpp): the modal system print dialog
     * (PrintDlgW) picks the printer, then the native layer rasterizes the
     * document onto the printer DC -- WIC for images, the WinRT
     * Windows.Data.Pdf renderer for PDFs. The blocking native call runs on a
     * dedicated worker thread; Display marshals the listener onto the EDT. */

    @Override
    public boolean isPrintingSupported() {
        // The Win32 print pipeline is always compiled in. A missing printer or
        // host window (headless screenshot mode) surfaces honestly as a FAILED
        // result with a message, exactly like a spooler error would.
        return true;
    }

    /**
     * Prints a document file through the Windows printing system behind the
     * native print dialog. {@code COMPLETED} means the job was handed to the
     * print spooler, {@code CANCELLED} that the user dismissed the dialog. The
     * listener fires exactly once, from the worker thread; {@code Display}
     * wraps it onto the EDT.
     */
    @Override
    public void print(final String filePath, final String mimeType, final PrintResultListener listener) {
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                PrintResult result;
                try {
                    result = printImpl(filePath, mimeType);
                } catch (Throwable err) {
                    err.printStackTrace();
                    result = PrintResult.failed("Print failed: " + err);
                }
                if (listener != null) {
                    listener.onResult(result);
                }
            }
        }, "cn1-windows-print");
        t.setDaemon(true);
        t.start();
    }

    private PrintResult printImpl(String filePath, String mimeType) {
        if (filePath == null) {
            return PrintResult.failed("Print file path is null");
        }
        String path = stripFileUrl(filePath);
        if (!WindowsNative.fileExists(path) || WindowsNative.fileIsDirectory(path)) {
            return PrintResult.failed("Print file not found: " + filePath);
        }
        boolean pdf = "application/pdf".equals(mimeType);
        if (!pdf && (mimeType == null || !mimeType.startsWith("image/"))) {
            // Reject before any UI: showing the print dialog for a document we
            // can't render would waste the user's choice.
            return PrintResult.failed("Unsupported print mime type: " + mimeType);
        }
        String jobName = Display.getInstance().getProperty("AppName", "Codename One");
        int status = WindowsNative.printDocument(path, mimeType, jobName);
        if (status == 0) {
            return PrintResult.completed();
        }
        if (status == 1) {
            return PrintResult.cancelled();
        }
        String error = WindowsNative.printLastError();
        return PrintResult.failed(error != null ? error : "Print failed");
    }

    /* -------------------------------------------------- native file picker
     * The desktop file picker is the honest gallery on Windows: a real
     * IFileOpenDialog-class common dialog filtered to the requested media type,
     * rather than the framework's in-app FileTree fallback. The native dialog is
     * modal and returns the chosen path synchronously, which is delivered through
     * the listener exactly like every other port. Multi-select gallery types are
     * not offered here (isGalleryTypeSupported reports them unsupported), so they
     * keep the cross-platform fallback. */

    @Override
    public void openGallery(com.codename1.ui.events.ActionListener response, int type) {
        if (!isGalleryTypeSupported(type)) {
            throw new IllegalArgumentException("Gallery type " + type + " not supported on this platform.");
        }
        String title = type == Display.GALLERY_VIDEO ? "Select a video" : "Select a picture";
        String path = WindowsNative.fileDialog(false, type, title);
        com.codename1.ui.events.ActionEvent result = null;
        if (path != null) {
            // Hand back a file:// URL the port's FileSystemStorage understands
            // (openInputStream strips the scheme); forward slashes keep it a valid
            // path for the native CreateFileW calls.
            result = new com.codename1.ui.events.ActionEvent("file://" + path.replace('\\', '/'));
        }
        response.actionPerformed(result);
    }

    /* IFileOpenDialog / IFileSaveDialog for Display.showOpenDialog/showSaveDialog:
     * filter list, multi selection, folders, overwrite confirmation, and the
     * portable options through IFileDialogCustomize. A Codename One accessory
     * component and a preview cannot be hosted in the shell dialog, so neither
     * is reported supported. */
    @Override
    public void showOpenDialog(com.codename1.io.filechooser.OpenFileRequest request,
                               com.codename1.util.SuccessCallback<com.codename1.io.filechooser.FileDialogResult> callback) {
        String[] answer = WindowsNative.fileDialogEx(false, request.getTitle(), request.getAcceptLabel(),
                com.codename1.impl.NativeFileDialogCodec.toNativePath(request.getInitialDirectory()), null,
                com.codename1.impl.NativeFileDialogCodec.encodeFilters(request), request.getSelectedFilter(),
                request.isMultiSelect(), request.isDirectories(), false,
                request.getBooleanHint(com.codename1.io.filechooser.FileDialogRequest.HINT_DESKTOP_SHOW_HIDDEN, false),
                com.codename1.impl.NativeFileDialogCodec.encodeOptions(request),
                request.getStringHint(com.codename1.io.filechooser.FileDialogRequest.HINT_WIN_CLIENT_GUID),
                com.codename1.impl.NativeFileDialogCodec.toNativePath(request.getStringHint(com.codename1.io.filechooser.FileDialogRequest.HINT_WIN_DEFAULT_FOLDER)));
        com.codename1.impl.NativeFileDialogCodec.deliver(callback, com.codename1.impl.NativeFileDialogCodec.decode(request, answer));
    }

    @Override
    public void showSaveDialog(com.codename1.io.filechooser.SaveFileRequest request,
                               com.codename1.util.SuccessCallback<com.codename1.io.filechooser.FileDialogResult> callback) {
        String[] answer = WindowsNative.fileDialogEx(true, request.getTitle(), request.getAcceptLabel(),
                com.codename1.impl.NativeFileDialogCodec.toNativePath(request.getInitialDirectory()),
                request.getSuggestedName(),
                com.codename1.impl.NativeFileDialogCodec.encodeFilters(request), request.getSelectedFilter(),
                false, false, request.isConfirmOverwrite(),
                request.getBooleanHint(com.codename1.io.filechooser.FileDialogRequest.HINT_DESKTOP_SHOW_HIDDEN, false),
                com.codename1.impl.NativeFileDialogCodec.encodeOptions(request),
                request.getStringHint(com.codename1.io.filechooser.FileDialogRequest.HINT_WIN_CLIENT_GUID),
                com.codename1.impl.NativeFileDialogCodec.toNativePath(request.getStringHint(com.codename1.io.filechooser.FileDialogRequest.HINT_WIN_DEFAULT_FOLDER)));
        com.codename1.io.filechooser.FileDialogResult result = com.codename1.impl.NativeFileDialogCodec.decode(request, answer);
        if (result.isCancelled()) {
            com.codename1.impl.NativeFileDialogCodec.deliver(callback, result);
        } else {
            completeSaveDialog(request, result, callback);
        }
    }

    @Override
    public boolean isFileDialogFeatureSupported(int feature) {
        return feature != com.codename1.io.filechooser.FileDialogFeatures.ACCESSORY_COMPONENT
                && feature != com.codename1.io.filechooser.FileDialogFeatures.PREVIEW;
    }

    @Override
    public void openImageGallery(com.codename1.ui.events.ActionListener response) {
        openGallery(response, Display.GALLERY_IMAGE);
    }

    @Override
    public boolean isTouchDevice() {
        return WindowsNative.isTouchDevice();
    }

    @Override
    public int getSoftkeyCount() {
        return 0;
    }

    @Override
    public int[] getSoftkeyCode(int index) {
        return null;
    }

    @Override
    public int getClearKeyCode() {
        return -1;
    }

    @Override
    public int getBackspaceKeyCode() {
        return 8;
    }

    /* Windows virtual-key codes, which is what reaches Codename One unchanged
     * from both hosts. The gamepad ones arrive only in the UWP (Xbox) build: a
     * CoreWindow app gets the controller as keys, a Win32 window never does. */
    private static final int VK_RETURN = 0x0D;
    private static final int VK_LEFT = 0x25;
    private static final int VK_UP = 0x26;
    private static final int VK_RIGHT = 0x27;
    private static final int VK_DOWN = 0x28;
    private static final int VK_GAMEPAD_A = 0xC3;
    private static final int VK_GAMEPAD_B = 0xC4;
    private static final int VK_GAMEPAD_DPAD_UP = 0xCB;
    private static final int VK_GAMEPAD_DPAD_DOWN = 0xCC;
    private static final int VK_GAMEPAD_DPAD_LEFT = 0xCD;
    private static final int VK_GAMEPAD_DPAD_RIGHT = 0xCE;
    private static final int VK_GAMEPAD_LEFT_THUMBSTICK_UP = 0xD3;
    private static final int VK_GAMEPAD_LEFT_THUMBSTICK_DOWN = 0xD4;
    private static final int VK_GAMEPAD_LEFT_THUMBSTICK_RIGHT = 0xD5;
    private static final int VK_GAMEPAD_LEFT_THUMBSTICK_LEFT = 0xD6;

    /// The Gamepad.BUTTON_* a gamepad virtual key stands for, or -1. The stick
    /// directions are left out: they are a direction, not a button, and the
    /// key events already navigate with them.
    static int gamepadButtonOf(int vk) {
        switch (vk) {
            case VK_GAMEPAD_A: return com.codename1.gaming.Gamepad.BUTTON_A;
            case VK_GAMEPAD_B: return com.codename1.gaming.Gamepad.BUTTON_B;
            case 0xC5: return com.codename1.gaming.Gamepad.BUTTON_X;
            case 0xC6: return com.codename1.gaming.Gamepad.BUTTON_Y;
            case 0xC7: return com.codename1.gaming.Gamepad.BUTTON_RIGHT_SHOULDER;
            case 0xC8: return com.codename1.gaming.Gamepad.BUTTON_LEFT_SHOULDER;
            case 0xC9: return com.codename1.gaming.Gamepad.BUTTON_LEFT_TRIGGER;
            case 0xCA: return com.codename1.gaming.Gamepad.BUTTON_RIGHT_TRIGGER;
            case VK_GAMEPAD_DPAD_UP: return com.codename1.gaming.Gamepad.BUTTON_DPAD_UP;
            case VK_GAMEPAD_DPAD_DOWN: return com.codename1.gaming.Gamepad.BUTTON_DPAD_DOWN;
            case VK_GAMEPAD_DPAD_LEFT: return com.codename1.gaming.Gamepad.BUTTON_DPAD_LEFT;
            case VK_GAMEPAD_DPAD_RIGHT: return com.codename1.gaming.Gamepad.BUTTON_DPAD_RIGHT;
            case 0xCF: return com.codename1.gaming.Gamepad.BUTTON_START;
            case 0xD0: return com.codename1.gaming.Gamepad.BUTTON_BACK;
            case 0xD1: return com.codename1.gaming.Gamepad.BUTTON_LEFT_STICK;
            case 0xD2: return com.codename1.gaming.Gamepad.BUTTON_RIGHT_STICK;
            default: return -1;
        }
    }

    /// The Xbox build gets the controller as keys and only as keys, so it is
    /// reported to Gamepads from them, as one controller in slot 0. Navigation
    /// stays with the key event itself, which is why `navigate` is false.
    private static void reportGamepadKey(int vk, boolean down) {
        int button = gamepadButtonOf(vk);
        if (button < 0) {
            return;
        }
        if (com.codename1.gaming.Gamepads.getGamepad(0) == null) {
            com.codename1.gaming.Gamepads.reportConnected(0, "Gamepad");
        }
        com.codename1.gaming.Gamepads.reportButton(0, button, down, false);
    }

    /// B on a controller, the console's universal "back". A Win32 window never
    /// receives it, so on the desktop this changes nothing.
    @Override
    public int getBackKeyCode() {
        return VK_GAMEPAD_B;
    }

    /// The arrows and Return, plus the controller's D-pad, left stick and A.
    ///
    /// This used to answer 0 for everything, so no GAME_* comparison in Form, List
    /// or any focus traversal ever matched on this port: the arrows did not move
    /// focus and Return pressed no button. On an Xbox, where the controller is the
    /// only input, an application could not be used at all.
    @Override
    public int getGameAction(int keyCode) {
        switch (keyCode) {
            case VK_UP:
            case VK_GAMEPAD_DPAD_UP:
            case VK_GAMEPAD_LEFT_THUMBSTICK_UP:
                return Display.GAME_UP;
            case VK_DOWN:
            case VK_GAMEPAD_DPAD_DOWN:
            case VK_GAMEPAD_LEFT_THUMBSTICK_DOWN:
                return Display.GAME_DOWN;
            case VK_LEFT:
            case VK_GAMEPAD_DPAD_LEFT:
            case VK_GAMEPAD_LEFT_THUMBSTICK_LEFT:
                return Display.GAME_LEFT;
            case VK_RIGHT:
            case VK_GAMEPAD_DPAD_RIGHT:
            case VK_GAMEPAD_LEFT_THUMBSTICK_RIGHT:
                return Display.GAME_RIGHT;
            case VK_RETURN:
            case VK_GAMEPAD_A:
                return Display.GAME_FIRE;
            default:
                return 0;
        }
    }

    /// The reverse of `#getGameAction(int)`, answering with the keyboard key.
    @Override
    public int getKeyCode(int gameAction) {
        switch (gameAction) {
            case Display.GAME_UP:
                return VK_UP;
            case Display.GAME_DOWN:
                return VK_DOWN;
            case Display.GAME_LEFT:
                return VK_LEFT;
            case Display.GAME_RIGHT:
                return VK_RIGHT;
            case Display.GAME_FIRE:
                return VK_RETURN;
            default:
                return 0;
        }
    }

    /// The main window minus the edges a television may crop (UWP/Xbox build
    /// only); the whole window everywhere else.
    @Override
    public com.codename1.ui.geom.Rectangle getDisplaySafeArea(com.codename1.ui.geom.Rectangle rect) {
        rect = super.getDisplaySafeArea(rect);
        int[] insets = new int[4];
        if (WindowsNative.safeAreaInsets(insets)) {
            rect.setBounds(rect.getX() + insets[0], rect.getY() + insets[1],
                    Math.max(0, rect.getWidth() - insets[0] - insets[2]),
                    Math.max(0, rect.getHeight() - insets[1] - insets[3]));
        }
        return rect;
    }

    /* ------------------------------------------------------------ network */

    @Override
    public Object connect(String url, boolean read, boolean write) throws IOException {
        long c = WindowsNative.httpOpen(url, read, write);
        if (c == 0) {
            throw new IOException("Unable to open connection to " + url);
        }
        return new WindowsHttpConnection(c);
    }

    @Override
    public Object connect(String url, boolean read, boolean write, int timeout) throws IOException {
        Object c = connect(url, read, write);
        WindowsNative.httpSetConnectTimeout(((WindowsHttpConnection) c).peer, timeout);
        return c;
    }

    @Override
    public void setHttpMethod(Object connection, String method) throws IOException {
        WindowsNative.httpSetCustomMethod(((WindowsHttpConnection) connection).peer, method);
    }

    /// True: [#setReadTimeout(Object, int)] is honoured, so a caller that checks
    /// this before setting one gets the timeout it asked for.
    @Override
    public boolean isReadTimeoutSupported() {
        return true;
    }

    @Override
    public void setReadTimeout(Object connection, int readTimeout) {
        WindowsNative.httpSetReadTimeout(((WindowsHttpConnection) connection).peer, readTimeout);
    }

    @Override
    public void setHeader(Object connection, String key, String val) {
        WindowsNative.httpSetHeader(((WindowsHttpConnection) connection).peer, key, val);
    }

    @Override
    public void setPostRequest(Object connection, boolean p) {
        WindowsNative.httpSetMethod(((WindowsHttpConnection) connection).peer, p);
    }

    @Override
    public int getContentLength(Object connection) {
        return WindowsNative.httpContentLength(((WindowsHttpConnection) connection).peer);
    }

    @Override
    public OutputStream openOutputStream(Object connection) throws IOException {
        if (connection instanceof String) {
            String path = stripFileUrl((String) connection);
            return new WindowsOutputStream(openForWrite(path, false), false);
        }
        return new WindowsOutputStream(((WindowsHttpConnection) connection).peer, true);
    }

    @Override
    public OutputStream openOutputStream(Object connection, int offset) throws IOException {
        // offset-based writing maps to opening the file for append/seek; the
        // first cut appends, which covers the common resume-write case.
        String path = stripFileUrl((String) connection);
        return new WindowsOutputStream(openForWrite(path, true), false);
    }

    @Override
    public InputStream openInputStream(Object connection) throws IOException {
        if (connection instanceof String) {
            String path = stripFileUrl((String) connection);
            long h = WindowsNative.fileOpenRead(path);
            if (h == 0) {
                // A null handle otherwise produced a stream that read as a
                // legitimately empty file, so callers could not tell a missing
                // file from an empty one -- the exact defect issue #1502
                // reported against iOS.
                throw new FileNotFoundException("No such file: " + path
                        + " (" + WindowsNative.lastIoError() + ")");
            }
            return new WindowsInputStream(h, false);
        }
        return new WindowsInputStream(((WindowsHttpConnection) connection).peer, true);
    }

    /// Opens `path` for writing, failing loudly when the platform cannot. A
    /// null handle otherwise yields a stream that discards every write and
    /// closes cleanly, which turns an unwritable path into a file that simply
    /// never appears.
    private long openForWrite(String path, boolean append) throws IOException {
        long h = WindowsNative.fileOpenWrite(path, append);
        if (h == 0) {
            throw new IOException("Unable to open " + path + " for writing ("
                    + WindowsNative.lastIoError() + ")");
        }
        return h;
    }

    /**
     * Resolves a classpath-style resource (e.g. {@code /theme.res}). The ParparVM
     * windows target embeds the app's classpath resources into the executable's PE
     * resource section, so they are served straight from the exe -- a single
     * self-contained binary, the Windows analog of the iOS .app bundle. Falls back
     * to a file shipped next to the executable (a dev/debug convenience for
     * resources that were staged rather than embedded). Returns null when absent.
     */
    @Override
    public InputStream getResourceAsStream(Class cls, String resource) {
        if (resource == null) {
            return null;
        }
        byte[] embedded = WindowsNative.resourceBytes(resource);
        if (embedded != null) {
            return new ByteArrayInputStream(embedded);
        }
        String dir = WindowsNative.executableDir();
        if (dir == null) {
            return null;
        }
        String name = resource.startsWith("/") ? resource.substring(1) : resource;
        String path = dir + "\\" + name.replace('/', '\\');
        long h = WindowsNative.fileOpenRead(path);
        if (h == 0) {
            return null;
        }
        return new WindowsInputStream(h, false);
    }

    @Override
    public int getResponseCode(Object connection) throws IOException {
        long peer = ((WindowsHttpConnection) connection).peer;
        // A transfer that failed has no status; answering -1 made ConnectionRequest
        // read an empty answer instead of reaching its error path.
        String failure = WindowsNative.httpFailure(peer);
        if (failure != null) {
            throw new IOException(failure);
        }
        return WindowsNative.httpResponseCode(peer);
    }

    @Override
    public String getResponseMessage(Object connection) throws IOException {
        return WindowsNative.httpResponseMessage(((WindowsHttpConnection) connection).peer);
    }

    @Override
    public String getHeaderField(String name, Object connection) throws IOException {
        return WindowsNative.httpHeaderField(((WindowsHttpConnection) connection).peer, name);
    }

    @Override
    public String[] getHeaderFieldNames(Object connection) throws IOException {
        return WindowsNative.httpHeaderFieldNames(((WindowsHttpConnection) connection).peer);
    }

    @Override
    public String[] getHeaderFields(String name, Object connection) throws IOException {
        String value = WindowsNative.httpHeaderField(((WindowsHttpConnection) connection).peer, name);
        if (value == null) {
            return null;
        }
        return new String[] { value };
    }

    @Override
    public void cleanup(Object o) {
        if (o instanceof WindowsHttpConnection) {
            WindowsNative.httpClose(((WindowsHttpConnection) o).peer);
            return;
        }
        super.cleanup(o);
    }

    /* ------------------------------------------------------------ sockets */

    @Override
    public boolean isSocketAvailable() {
        return true;
    }

    @Override
    public Object connectSocket(String host, int port, int connectTimeout) {
        WindowsSocket socket = new WindowsSocket(host, port, connectTimeout);
        return socket.isConnected() ? socket : null;
    }

    @Override
    public String getHostOrIP() {
        return WindowsNative.getHostOrIP();
    }

    @Override
    public void disconnectSocket(Object socket) {
        ((WindowsSocket) socket).close();
    }

    @Override
    public boolean isSocketConnected(Object socket) {
        return socket instanceof WindowsSocket && ((WindowsSocket) socket).isConnected();
    }

    @Override
    public int getSocketAvailableInput(Object socket) {
        return ((WindowsSocket) socket).available();
    }

    @Override
    public byte[] readFromSocketStream(Object socket) {
        return ((WindowsSocket) socket).readChunk();
    }

    @Override
    public void writeToSocketStream(Object socket, byte[] data) {
        ((WindowsSocket) socket).write(data, 0, data.length);
    }

    @Override
    public String getSocketErrorMessage(Object socket) {
        return ((WindowsSocket) socket).getErrorMessage();
    }

    @Override
    public int getSocketErrorCode(Object socket) {
        return ((WindowsSocket) socket).getErrorCode();
    }

    @Override
    public boolean isSocketTlsAvailable() {
        return true;
    }

    @Override
    public boolean startSocketTls(Object socket, String host) {
        return socket instanceof WindowsSocket && ((WindowsSocket) socket).startTls(host);
    }

    @Override
    public void setSocketReadTimeout(Object socket, int millis) {
        if (socket instanceof WindowsSocket) {
            ((WindowsSocket) socket).setReadTimeout(millis);
        }
    }

    /* ---------------------------------------------------------- websocket */

    @Override
    public boolean isWebSocketSupported() {
        return true;
    }

    @Override
    public WebSocketImpl createWebSocketImpl(String url) {
        return new WindowsWebSocketImpl(url);
    }

    /* --------------------------------------------------------- video I/O */

    private com.codename1.media.VideoIO videoIO;
    private boolean videoIOResolved;

    @Override
    public com.codename1.media.VideoIO getVideoIO() {
        if (!videoIOResolved) {
            videoIOResolved = true;
            try {
                if (WindowsNative.videoBackendAvailable()) {
                    videoIO = new WindowsVideoIO();
                }
            } catch (Throwable t) {
                videoIO = null;
            }
        }
        return videoIO;
    }

    /* --------------------------------------------------------- image I/O */

    @Override
    public com.codename1.ui.util.ImageIO getImageIO() {
        if (imageIO == null) {
            imageIO = new com.codename1.ui.util.ImageIO() {
                @Override
                public void save(InputStream image, OutputStream response, String format,
                        int width, int height, float quality) throws IOException {
                    com.codename1.ui.Image img = com.codename1.ui.Image.createImage(image);
                    if (width > 0 && height > 0) {
                        img = img.scaled(width, height);
                    }
                    saveImage(img, response, format, quality);
                }

                @Override
                protected void saveImage(com.codename1.ui.Image img, OutputStream response,
                        String format, float quality) throws IOException {
                    int[] rgb = img.getRGB();
                    byte[] png = WindowsNative.encodeArgbToPng(rgb, img.getWidth(), img.getHeight());
                    if (png == null) {
                        throw new IOException("PNG encoding failed");
                    }
                    response.write(png);
                }

                @Override
                public boolean isFormatSupported(String format) {
                    return FORMAT_PNG.equals(format);
                }
            };
        }
        return imageIO;
    }

    /* ------------------------------------------------------- storage/files */

    @Override
    public void deleteStorageFile(String name) {
        WindowsNative.fileDelete(storagePath(name));
    }

    @Override
    public OutputStream createStorageOutputStream(String name) throws IOException {
        // Same reason as openOutputStream: a discarded write that reports
        // success loses the entry instead of reporting that it cannot be saved.
        return new WindowsOutputStream(openForWrite(storagePath(name), false), false);
    }

    @Override
    public InputStream createStorageInputStream(String name) throws IOException {
        String path = storagePath(name);
        long h = WindowsNative.fileOpenRead(path);
        if (h == 0) {
            throw new FileNotFoundException("No such storage entry: " + name
                    + " (" + WindowsNative.lastIoError() + ")");
        }
        return new WindowsInputStream(h, false);
    }

    @Override
    public boolean storageFileExists(String name) {
        return WindowsNative.fileExists(storagePath(name));
    }

    @Override
    public String[] listStorageEntries() {
        return WindowsNative.fileList(WindowsNative.storageDir());
    }

    @Override
    public String[] listFilesystemRoots() {
        return WindowsNative.fileRoots();
    }

    /**
     * Anchors the app home at the per-user storage directory, with the
     * {@code file://} scheme Android, iOS and the Linux port also use.
     *
     * The inherited implementation builds {@code listFilesystemRoots()[0] +
     * AppName}, which here is a drive root plus an app name that is literally
     * "null" when neither the AppName property nor a package name is set --
     * every path it produced pointed at an unwritable {@code C:\null\}. The
     * scheme matters as well: {@link com.codename1.io.File} prepends the app
     * home to any path that lacks it, so a bare path made
     * {@code new File(fs.getAppHomePath() + "x")} resolve to the home
     * directory joined to itself.
     */
    /// A stable, filesystem-safe directory name for THIS application.
    ///
    /// storageDir() names the Codename One directory shared by every CN1 app
    /// under this user account, so returning it as the app home gave two
    /// applications the same getAppHomePath(): each could read and overwrite
    /// the other's files. The base implementation appends
    /// getProperty("AppName", packageName) for exactly this reason; the reason
    /// this override exists at all is that the base builds it on an unwritable
    /// filesystem root, not that the per-app component was wrong.
    ///
    /// Never returns the literal "null": an unset AppName and packageName is
    /// what made the base implementation produce "/null/" in the first place.
    /// The application's package, as the build stamped it.
    ///
    /// Read through Display rather than the implementation's own getProperty: the generated
    /// stub publishes it with setProperty, and only Display holds what was set that way. The
    /// implementation's own accessor answers from the value derived during initImpl, which a
    /// native desktop build never has -- its stub calls Display.init(null), so there is no
    /// object to take a package from.
    ///
    /// #### Returns
    ///
    /// the package name, or null when the build did not stamp one
    private String packageIdentity() {
        try {
            return com.codename1.ui.Display.getInstance().getProperty("package_name", null);
        } catch (RuntimeException tooEarly) {
            // Asked before Display is ready. The caller falls back, and the next call answers.
            return null;
        }
    }

    private String appHomeDirName() {
        // The package first, because on this platform the directory name IS the isolation
        // boundary. Android and iOS put the app home inside an OS sandbox, so two applications
        // cannot reach each other whatever the directory is called, and the simulator
        // deliberately shares one home so several projects can be run from one workspace. A
        // native desktop build has neither: it is a plain directory under the user account, and
        // anything that can be named twice is a directory two applications share.
        //
        // AppName is a display name -- two vendors can both ship "Notes", and the sanitizer below
        // maps several reserved characters onto "_", so names that differ can still collide. The
        // package is what the store, the installer and the build all treat as the application's
        // identity, so it is what this keys on. AppName remains the fallback for a build that
        // does not carry one.
        //
        // Nothing is migrated out of a directory an earlier build used. Every native desktop
        // build until now landed on the same name, so what is in there cannot be attributed to
        // one application, and moving it would hand one application another's files.
        String name = packageIdentity();
        if (name == null || name.length() == 0) {
            name = getProperty("AppName", null);
        }
        if (name == null || name.length() == 0) {
            name = getPackageName();
        }
        if (name == null || name.length() == 0 || "null".equals(name)) {
            return "CN1App";
        }
        StringBuilder safe = new StringBuilder(name.length());
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            // Reserved on Windows and awkward everywhere else; NTFS and ext4
            // both accept the rest of the printable range.
            if (c < ' ' || c == '\\' || c == '/' || c == ':' || c == '*' || c == '?'
                    || c == '"' || c == '<' || c == '>' || c == '|') {
                safe.append('_');
            } else {
                safe.append(c);
            }
        }
        return safe.toString();
    }

    @Override
    public String getAppHomePath() {
        String dir = WindowsNative.storageDir();
        if (dir == null || dir.length() == 0) {
            dir = ".";
        }
        if (!dir.endsWith("\\") && !dir.endsWith("/")) {
            dir += getFileSystemSeparator();
        }
        dir += appHomeDirName() + getFileSystemSeparator();
        // com.codename1.io.File splits paths on '/' only, so a URL carrying
        // backslashes would report the whole native path as a file's name and
        // "file:/" as its parent. Native I/O accepts either separator.
        String home = "file://" + dir.replace('\\', '/');
        if (!exists(home)) {
            mkdir(home);
        }
        return home;
    }

    @Override
    public String toNativePath(String path) {
        return stripFileUrl(path);
    }

    @Override
    public String[] listFiles(String directory) throws IOException {
        return WindowsNative.fileList(stripFileUrl(directory));
    }

    @Override
    public long getRootSizeBytes(String root) {
        return WindowsNative.fileRootSize(root);
    }

    @Override
    public long getRootAvailableSpace(String root) {
        return WindowsNative.fileRootFree(root);
    }

    @Override
    public void mkdir(String directory) {
        WindowsNative.fileMkdir(stripFileUrl(directory));
    }

    @Override
    public void deleteFile(String file) {
        WindowsNative.fileDelete(stripFileUrl(file));
    }

    @Override
    public boolean isHidden(String file) {
        return WindowsNative.fileIsHidden(stripFileUrl(file));
    }

    @Override
    public void setHidden(String file, boolean h) {
        WindowsNative.fileSetHidden(stripFileUrl(file), h);
    }

    @Override
    public long getFileLength(String file) {
        return WindowsNative.fileLength(stripFileUrl(file));
    }

    @Override
    public boolean isDirectory(String file) {
        return WindowsNative.fileIsDirectory(stripFileUrl(file));
    }

    @Override
    public boolean exists(String file) {
        return WindowsNative.fileExists(stripFileUrl(file));
    }

    @Override
    public void rename(String file, String newName) {
        WindowsNative.fileRename(stripFileUrl(file), newName);
    }

    @Override
    public char getFileSystemSeparator() {
        return '\\';
    }

    /* ------------------------------------------------------------ crypto */

    /**
     * The crypto bridge, backed by CNG. Every failure is reported as a
     * RuntimeException carrying the provider status, which
     * {@code com.codename1.security.Cipher} turns into a CryptoException --
     * an authentication failure has to be an exception rather than an empty
     * result, or a tampered message would read as an empty plaintext.
     */
    private static byte[] cryptoResult(byte[] value, String operation) {
        if (value == null) {
            throw new RuntimeException(operation + " failed: " + WindowsNative.lastCryptoError());
        }
        return value;
    }

    @Override
    public void secureRandomBytes(byte[] out) {
        // Fail loudly: KeyGenerator hands this buffer straight back as key
        // material, so a quiet return after the platform RNG failed would mint
        // a predictable key.
        if (out != null && out.length > 0 && !WindowsNative.secureRandomBytes(out)) {
            throw new RuntimeException("secure random failed: " + WindowsNative.lastCryptoError());
        }
    }

    /// Rejects an initialization vector the mode cannot use. A GCM nonce that
    /// is absent repeats across messages under one key, and a short CBC IV is
    /// read as a whole block by the platform library.
    /// AAD only binds to the ciphertext under an AEAD mode. CBC and ECB ignore it
    /// entirely, so passing it here quietly dropped data the caller believed was
    /// authenticated -- and produced ciphertext the other ports reject, because
    /// JavaSE and Android route the same call through Cipher.updateAAD, which
    /// refuses a non-AEAD mode. Refusing it keeps the ports answering alike and
    /// keeps a caller from believing in a binding that was never made.
    private static void checkAad(String transformation, byte[] aad) {
        if (aad == null || aad.length == 0) {
            return;
        }
        String mode = transformation == null ? "" : transformation;
        if (mode.indexOf("/GCM/") < 0) {
            throw new RuntimeException(
                    "Additional authenticated data requires an AEAD mode; " + mode
                            + " cannot bind it");
        }
    }

    private static void checkIv(String transformation, byte[] iv) {
        String mode = transformation == null ? "" : transformation;
        if (mode.indexOf("/GCM/") >= 0) {
            if (iv == null || iv.length == 0) {
                throw new RuntimeException("AES-GCM requires a nonce");
            }
        } else if (mode.indexOf("/ECB/") >= 0) {
            // ECB has no IV. The native ignores one, so passing it produced
            // ciphertext while quietly discarding a parameter the caller thought
            // mattered -- and JavaSE and Android reject the same call, because
            // they hand a non-null iv to JCE as an IvParameterSpec and ECB
            // refuses it. Refusing here keeps the ports answering alike.
            // Any non-null array, including a zero-length one: JavaSE branches
            // on iv != null rather than on its length, so new byte[0] builds an
            // IvParameterSpec there and ECB throws. Accepting it here would have
            // made the same call succeed on the desktop ports alone.
            if (iv != null) {
                throw new RuntimeException("AES-ECB cannot use an initialization vector");
            }
        } else if (iv == null || iv.length != 16) {
            throw new RuntimeException("AES-CBC requires a 16 byte initialization vector");
        }
    }

    @Override
    public byte[] aesEncrypt(String transformation, byte[] key, byte[] iv, byte[] aad, byte[] plaintext) {
        checkIv(transformation, iv);
        checkAad(transformation, aad);
        return cryptoResult(WindowsNative.aesCrypt(transformation, true, key, iv, aad, plaintext),
                "AES encrypt");
    }

    @Override
    public byte[] aesDecrypt(String transformation, byte[] key, byte[] iv, byte[] aad, byte[] ciphertext) {
        checkIv(transformation, iv);
        checkAad(transformation, aad);
        return cryptoResult(WindowsNative.aesCrypt(transformation, false, key, iv, aad, ciphertext),
                "AES decrypt");
    }

    @Override
    public byte[] rsaEncrypt(String transformation, byte[] publicKeyX509, byte[] plaintext) {
        return cryptoResult(WindowsNative.rsaCrypt(transformation, true, publicKeyX509, plaintext),
                "RSA encrypt");
    }

    @Override
    public byte[] rsaDecrypt(String transformation, byte[] privateKeyPkcs8, byte[] ciphertext) {
        return cryptoResult(WindowsNative.rsaCrypt(transformation, false, privateKeyPkcs8, ciphertext),
                "RSA decrypt");
    }

    @Override
    public byte[] cryptoSign(String algorithm, String keyAlgorithm, byte[] privateKeyPkcs8, byte[] data) {
        checkKeyFamily(algorithm, keyAlgorithm);
        return cryptoResult(WindowsNative.signData(algorithm, privateKeyPkcs8, data), "sign");
    }

    @Override
    public boolean cryptoVerify(String algorithm, String keyAlgorithm, byte[] publicKeyX509,
            byte[] data, byte[] signature) {
        checkKeyFamily(algorithm, keyAlgorithm);
        // An invalid signature and an unusable algorithm or key both come back
        // as false from the native. Only the second is a configuration error,
        // and JavaSE and Android raise it -- Signature.verify turns the throw
        // into a CryptoException -- so answering plain false here would let a
        // mistyped algorithm or malformed key read as "someone tampered with
        // this". Clearing the slot first is what makes the two distinguishable.
        WindowsNative.clearCryptoError();
        boolean verified = WindowsNative.verifyData(algorithm, publicKeyX509, data, signature);
        if (!verified) {
            String failure = WindowsNative.lastCryptoError();
            if (failure != null && failure.length() > 0
                    && !"unknown crypto error".equals(failure)) {
                throw new RuntimeException("verify failed: " + failure);
            }
        }
        return verified;
    }

    /// The portable contract pairs an algorithm with a key of its own family,
    /// and JavaSE rejects a mismatch when the Signature is initialised. The
    /// native here reads the family off the DER key and takes only the digest
    /// from the algorithm name, so `SHA256withRSA` handed an EC key would
    /// quietly produce an ECDSA signature -- and the matching verify would
    /// accept it, so nothing looks wrong until another port reads it. Refuse
    /// the pairing rather than silently substituting the algorithm.
    private static void checkKeyFamily(String algorithm, String keyAlgorithm) {
        if (algorithm == null || keyAlgorithm == null) {
            return;
        }
        // The label has to be one this runtime actually knows, not merely one
        // whose prefix looks familiar. startsWith("EC") called "ECfoo" an EC key
        // and every other string an RSA one, so PrivateKey.fromPkcs8("garbage",
        // der) signed happily here while JavaSE and Android hand the same label
        // to KeyFactory.getInstance and throw NoSuchAlgorithmException. Identical
        // public API calls must not depend on the port.
        String key = keyAlgorithm.toUpperCase();
        if (!"RSA".equals(key) && !"EC".equals(key)) {
            throw new RuntimeException("Unknown key algorithm: " + keyAlgorithm);
        }
        boolean wantsEc = algorithm.toUpperCase().indexOf("ECDSA") >= 0;
        boolean keyIsEc = "EC".equals(key);
        if (wantsEc != keyIsEc) {
            throw new RuntimeException(algorithm + " cannot be used with a "
                    + keyAlgorithm + " key");
        }
    }

    @Override
    public byte[][] generateRsaKeyPair(int bits) {
        byte[] blob = cryptoResult(WindowsNative.generateRsaKeyPair(bits), "RSA key generation");
        if (blob.length < 4) {
            throw new RuntimeException("RSA key generation returned a truncated pair");
        }
        int publicLength = ((blob[0] & 0xff) << 24) | ((blob[1] & 0xff) << 16)
                | ((blob[2] & 0xff) << 8) | (blob[3] & 0xff);
        if (publicLength < 0 || publicLength > blob.length - 4) {
            throw new RuntimeException("RSA key generation returned a malformed pair");
        }
        byte[] publicKey = new byte[publicLength];
        byte[] privateKey = new byte[blob.length - 4 - publicLength];
        System.arraycopy(blob, 4, publicKey, 0, publicKey.length);
        System.arraycopy(blob, 4 + publicLength, privateKey, 0, privateKey.length);
        return new byte[][] { publicKey, privateKey };
    }

    @Override
    public byte[][] generateEcKeyPair(int bits) {
        if (bits != 256) {
            throw new RuntimeException("only P-256 is supported");
        }
        byte[] raw = cryptoResult(WindowsNative.generateEcRaw(), "EC key generation");
        if (raw.length != 96) {
            throw new RuntimeException("EC key generation returned a malformed pair");
        }
        byte[] point = new byte[65];
        point[0] = 0x04;
        System.arraycopy(raw, 0, point, 1, 64);
        byte[] scalar = new byte[32];
        System.arraycopy(raw, 64, scalar, 0, 32);
        return new byte[][] {
            com.codename1.impl.EcP256Codec.spkiFromPoint(point),
            com.codename1.impl.EcP256Codec.pkcs8FromScalar(scalar, point)
        };
    }

    @Override
    public byte[] ecdhAgree(byte[] privateKeyPkcs8, byte[] publicKeyX509) {
        byte[][] parts = com.codename1.impl.EcP256Codec.fromPkcs8(privateKeyPkcs8);
        if (parts[1] == null) {
            // BCrypt's private blob carries the public coordinates as well.
            throw new RuntimeException("EC private key must include its public point");
        }
        byte[] xyd = new byte[96];
        System.arraycopy(parts[1], 1, xyd, 0, 64);
        System.arraycopy(parts[0], 0, xyd, 64, 32);
        byte[] peer = com.codename1.impl.EcP256Codec.pointFromSpki(publicKeyX509);
        byte[] xy = new byte[64];
        System.arraycopy(peer, 1, xy, 0, 64);
        return cryptoResult(WindowsNative.ecdhRaw(xyd, xy), "ECDH");
    }

    /* ------------------------------------------------------------ platform */

    @Override
    public String getPlatformName() {
        return "win";
    }

    /// Windows is a desktop, always.
    ///
    /// CodenameOneImplementation.isDesktop() answers false, and this port never
    /// overrode it, so a windows application was a mobile one as far as the framework
    /// was concerned. That reached further than it looks: no `_desktop.ovr` resource
    /// layer, no `device-desktop-` theme layer, no @defaultDesktopFontSizeInt, no
    /// @desktopTitleBarMode, and the mobile branch of Button.pointerHover,
    /// TextSelection and SplitPane.
    ///
    /// The list in that paragraph is now shorter by one: @desktopTitleBarMode is read here,
    /// because this port has a native menu bar to hand the commands to.
    @Override
    public boolean isDesktop() {
        return true;
    }


    /// @inheritDoc
    ///
    /// Without this the core answers false and Shift-Tab traverses forwards like a plain Tab,
    /// because Form.moveFocusByTab asks Display.isShiftKeyDown for the direction. Only
    /// JavaSEPort and the macOS port reported modifier state before this.
    @Override
    public boolean isShiftKeyDown() {
        return (WindowsNative.currentModifiers() & 1) != 0;
    }

    /// @inheritDoc
    ///
    /// See `#isShiftKeyDown()`.
    @Override
    public boolean isControlKeyDown() {
        return (WindowsNative.currentModifiers() & 2) != 0;
    }

    /// @inheritDoc
    ///
    /// See `#isShiftKeyDown()`.
    @Override
    public boolean isAltKeyDown() {
        return (WindowsNative.currentModifiers() & 4) != 0;
    }

    @Override
    public int[] getNativeWindowTitleBarInsets(com.codename1.ui.Component toolbar) {
        if (!(toolbar.getTopLevelContainer() instanceof com.codename1.ui.Form)
                || toolbar.getComponentForm() instanceof com.codename1.ui.Dialog) {
            return null;
        }
        int[] result = new int[5];
        WindowsNative.mainWindowTitleBarInsets(result);
        return result;
    }

    @Override
    public void setNativeWindowTitleBarRegions(com.codename1.ui.Component toolbar, int[] regions) {
        if (toolbar.getTopLevelContainer() instanceof com.codename1.ui.Form
                && !(toolbar.getComponentForm() instanceof com.codename1.ui.Dialog)) {
            WindowsNative.mainWindowTitleBarRegions(regions);
        }
    }

    // ---- native menu bar ----------------------------------------------------

    /// Commands published to the native menu bar, keyed by the id the bar echoes back.
    private java.util.Map<Integer, com.codename1.ui.Command> nativeMenuCommands =
            new java.util.HashMap<Integer, com.codename1.ui.Command>();

    /// The previous generation, kept one round.
    ///
    /// A menu selection arrives through the event queue, so it can be drained AFTER the form
    /// that published it has been replaced and the map rebuilt. Without this the command a
    /// user clicked on the way out of a screen resolves to nothing and silently does not run.
    /// One generation is enough: the click cannot outlive two form changes.
    private java.util.Map<Integer, com.codename1.ui.Command> supersededMenuCommands;



    private int nextMenuCommandId = 1;

    /// @inheritDoc
    ///
    /// True on this port: cn1_windows_menu.cpp builds a real Win32 HMENU and hangs it on the
    /// application window, so commandBehavior Native and the native title-bar mode both have
    /// somewhere to put the commands. Without this the framework normalises both away and
    /// keeps drawing the Toolbar.
    @Override
    public boolean isNativeCommandsSupported() {
        return isDesktop();
    }

    /// @inheritDoc
    ///
    /// True in desktop `native` title-bar mode, which is what suppresses the CN1 title area on
    /// a form that has no Toolbar. Without it this port drew a CN1 title strip on every such
    /// form even while the mode claimed the title belonged to the window -- the Toolbar path
    /// honoured Form.isDesktopHideToolbar() and the legacy MenuBar/title-area path did not, so
    /// the two disagreed on the same screen. The iOS/macOS and JavaSE ports have always
    /// answered this; these two never overrode it and took the base false.
    @Override
    public boolean isNativeTitle() {
        return isDesktop() && "native".equals(getDesktopTitleBarMode());
    }

    /// @inheritDoc
    ///
    /// Pushes the current form's title to the OS window, which is where isNativeTitle() above
    /// just moved it. Dialogs are skipped: a Dialog is painted inside the form rather than
    /// owning the window, so letting one retitle the window would leave the wrong title behind
    /// after it was dismissed.
    @Override
    public void refreshNativeTitle() {
        if (!isDesktop()) {
            return;
        }
        com.codename1.ui.Form f = getCurrentForm();
        if (f != null && !(f instanceof com.codename1.ui.Dialog)) {
            // With the "*" of a document that has unsaved changes, see Form.setDocumentModified.
            WindowsNative.mainWindowSetTitle(getNativeWindowTitle(f));
        }
    }

    /// @inheritDoc
    ///
    /// Null, not "toolbar", when nothing asked: the Fluent theme carries its own
    /// desktopTitleBarMode and may only answer when the project did not.
    @Override
    public String getConfiguredDesktopTitleBarMode() {
        if (!isDesktop()) {
            return null;
        }
        return Display.getInstance().getProperty("desktop.titleBar", null);
    }

    /// @inheritDoc
    @Override
    public String getDesktopTitleBarMode() {
        if (!isDesktop()) {
            return "toolbar";
        }
        String configured = Display.getInstance().getProperty("desktop.titleBar", null);
        if (configured != null && configured.length() > 0) {
            return configured;
        }
        // The installed theme answers before the default does, because Form.getDesktopTitleBarMode
        // already asks it. Resolving "toolbar" here regardless made the two disagree on the same
        // screen: Form read "native" from the Fluent theme and never attached the Toolbar,
        // while this answered "toolbar", so isNativeTitle() stayed false and the LEGACY title area
        // kept painting a title strip the mode said belonged to the window. JavaSE hit the same
        // split -- see resolveDesktopTitleBarMode there -- and lost its commands to it.
        String themed = com.codename1.ui.plaf.UIManager.getInstance()
                .getThemeConstant("desktopTitleBarMode", null);
        if (themed != null && themed.length() > 0) {
            return themed;
        }
        return "toolbar";
    }

    /// @inheritDoc
    ///
    /// Publishes the commands in the row format NativeMenuEncoder writes -- the encoding the
    /// macOS, Windows and Linux ports share, so submenu paths, separators and check state are
    /// decided once in core. The encoder strips the delimiters from every text field, so a
    /// label carrying a tab or newline cannot shift columns or split a row.
    @Override
    public void setNativeCommands(java.util.Vector commands) {
        if (!isDesktop()) {
            return;
        }
        java.util.Map<Integer, com.codename1.ui.Command> published =
                new java.util.HashMap<Integer, com.codename1.ui.Command>();
        // Submenu paths, separator groups and check state are resolved once, in core; see
        // NativeMenuEncoder for the row format the native parser reads.
        com.codename1.impl.NativeMenuEncoder encoded =
                com.codename1.impl.NativeMenuEncoder.encode(commands, nextMenuCommandId);
        nextMenuCommandId += encoded.getIdCount();
        for (com.codename1.impl.NativeMenuEncoder.Row row : encoded.getRows()) {
            if (row.getCommand() != null) {
                published.put(Integer.valueOf(row.getId()), row.getCommand());
            }
        }
        String sb = encoded.toWireFormat(false);
        supersededMenuCommands = nativeMenuCommands;
        nativeMenuCommands = published;
        WindowsNative.menuSetCommands(sb);
    }


    /// Runs the command the user chose from the native menu bar.
    ///
    /// Already on the EDT: the selection travels through the ordinary event queue, which the
    /// EDT drains, so nothing is marshalled here.
    private void fireNativeMenuCommand(int commandId) {
        Integer key = Integer.valueOf(commandId);
        com.codename1.ui.Command resolved = nativeMenuCommands.get(key);
        if (resolved == null && supersededMenuCommands != null) {
            resolved = supersededMenuCommands.get(key);
        }
        // The owning form is resolved inside dispatchNativeMenuCommand, at selection time.
        // Capturing it when the menu was published does not work: MenuBar publishes from
        // addCommand, while the form is still being built and before show() makes it current.
        dispatchNativeMenuCommand(resolved);
    }

    /// @inheritDoc
    ///
    /// Desktop layers. Matches the JavaSE desktop port and the macOS port
    /// (`desktop`, `tablet`, ...) so one override written for the desktop covers all
    /// three, with the port's own name last so a layer can name this port specifically.
    ///
    /// That last entry is `win`, spelled exactly as getPlatformName() reports it above:
    /// Resources.openLayered appends the value literally as `<resource>_<name>.ovr`, and the
    /// resource editor writes the Windows override as `_win.ovr`. Spelling it `windows` here
    /// asked for a file nothing produces, so the layer this method exists to load would never
    /// have been found. The macOS and Linux ports pair the same two the same way.
    @Override
    public String[] getPlatformOverrides() {
        return new String[] {"desktop", "tablet", "win"};
    }

    /// @inheritDoc
    ///
    /// CodenameOneImplementation.isDarkMode() answers false and this port never
    /// overrode it, so every $Dark entry in a desktop theme was dead weight in the
    /// .res: the Fluent theme's whole dark palette could never be selected.
    ///
    /// Returns Boolean rather than boolean because the contract distinguishes "the
    /// platform does not know" (null) from "light" (FALSE), and callers such as
    /// UIManager's dark-mode resolution treat the two differently.
    @Override
    public com.codename1.impl.NativeThemeSettings getNativeThemeSettings() {
        return com.codename1.impl.NativeThemeSettings.parse(WindowsNative.nativeThemeSettings());
    }

    @Override
    public Boolean isDarkMode() {
        return WindowsNative.systemUsesDarkTheme() ? Boolean.TRUE : Boolean.FALSE;
    }

    @Override
    public String getNativeLogSnapshot() {
        try {
            return WindowsNative.crashProtectionLogSnapshot();
        } catch (Throwable ignored) {
            return null;
        }
    }

    @Override
    public void installNativeCrashHandler() {
        try {
            WindowsNative.crashProtectionInstall();
        } catch (Throwable ignored) {
        }
    }

    @Override
    public String consumePendingNativeCrash() {
        try {
            return WindowsNative.crashProtectionConsumePending();
        } catch (Throwable ignored) {
            return null;
        }
    }

    /**
     * Plays audio (and decodes video) through Media Foundation. The stream is
     * read into memory and handed to the native engine, which spools it to a
     * temp file and resolves the source. Returns null only if the engine can't
     * be created.
     */
    @Override
    public Media createMedia(InputStream stream, String mimeType, Runnable onCompletion) throws IOException {
        if (stream == null) {
            return null;
        }
        byte[] data = Util.readInputStream(stream);
        long peer = WindowsNative.mediaCreate(data, data.length, mimeType);
        if (peer == 0) {
            return null;
        }
        return new WindowsMedia(peer, onCompletion);
    }

    @Override
    public boolean isAudioOutputSupported() {
        return true;
    }

    @Override
    public com.codename1.media.audio.AudioOutputPeer openAudioOutput(int sampleRate, int channels,
            com.codename1.media.audio.AudioRenderCallback callback) {
        int ch = channels == 1 ? 1 : 2;
        long h = WindowsNative.audioOutOpen(sampleRate, ch);
        if (h == 0) {
            return null;
        }
        WindowsAudioOutput out = new WindowsAudioOutput(h, WindowsNative.audioOutRate(h), ch, callback);
        out.begin();
        return out;
    }

    /// Real-time output backed by cn1_windows_audioout.c (waveOut): the render thread pushes into a
    /// native ring that a native worker thread drains to the device.
    static final class WindowsAudioOutput extends com.codename1.impl.PushAudioOutput {
        private final long handle;

        WindowsAudioOutput(long handle, int rate, int channels, com.codename1.media.audio.AudioRenderCallback cb) {
            super(rate, channels, cb);
            this.handle = handle;
        }

        void begin() {
            startThread();
        }

        @Override
        protected int offer(float[] pcm, int offset, int frames) {
            return WindowsNative.audioOutWrite(handle, pcm, offset, frames);
        }

        @Override
        protected void nativeStart() {
            WindowsNative.audioOutStart(handle);
        }

        @Override
        protected void nativeStop() {
            WindowsNative.audioOutStop(handle);
        }

        @Override
        protected void nativeClose() {
            WindowsNative.audioOutClose(handle);
        }

        @Override
        public double getOutputLatency() {
            return WindowsNative.audioOutLatency(handle);
        }
    }

    /* ---------------------------------------------------- audio recording
     * waveIn-backed PCM WAV recorder (cn1_windows_audiorec.c). createMediaRecorder
     * returns a Media whose play() starts capturing from the default microphone
     * and pause()/cleanup() finalizes the file. */

    @Override
    public Media createMediaRecorder(String path, String mimeType) throws IOException {
        if (path == null) {
            return null;
        }
        return new WindowsAudioRecorder(path, 0, 0);
    }

    @Override
    // NOTE: isRedirectToAudioBuffer() is not honoured here. MediaManager sends a
    // redirected builder to build(), which lands in this method, and this recorder
    // always writes a WAV file at getPath(). A caller asking for live PCM on this
    // port therefore gets a file recorder rather than an AudioBuffer.
    public Media createMediaRecorder(com.codename1.media.MediaRecorderBuilder builder) throws IOException {
        if (builder == null || builder.getPath() == null) {
            return null;
        }
        return new WindowsAudioRecorder(builder.getPath(), builder.getSamplingRate(), builder.getAudioChannels());
    }

    @Override
    public String[] getAvailableRecordingMimeTypes() {
        // waveIn produces 16-bit PCM WAV, which the port's MF playback also decodes.
        return new String[]{"audio/wav"};
    }

    /** English long month names; index 0 = January. */
    private static final String[] LONG_MONTHS = {
            "January", "February", "March", "April", "May", "June",
            "July", "August", "September", "October", "November", "December"
    };

    @Override
    public L10NManager getLocalizationManager() {
        if (l10n == null) {
            Locale l = Locale.getDefault();
            l10n = new L10NManager(l.getLanguage(), l.getCountry()) {
                /*
                 * Money in the user's locale. The platform reports the
                 * conventions (separators, symbol, placement) and the shared
                 * LocaleCurrencyFormat writes any currency with them. When the
                 * platform has no monetary conventions -- a minimal embedded
                 * image without locale data, or the C locale -- the base class's
                 * table-driven formatting answers.
                 */
                private com.codename1.impl.LocaleCurrencyFormat money;
                private boolean moneyRead;

                private com.codename1.impl.LocaleCurrencyFormat money() {
                    if (!moneyRead) {
                        moneyRead = true;
                        money = com.codename1.impl.LocaleCurrencyFormat.parse(WindowsNative.localeCurrency());
                    }
                    return money;
                }

                @Override
                public String getCurrencyCode() {
                    com.codename1.impl.LocaleCurrencyFormat m = money();
                    String code = m == null ? null : m.getCurrencyCode();
                    return code != null ? code : super.getCurrencyCode();
                }

                @Override
                public String formatCurrency(double amount, String currencyCode) {
                    com.codename1.impl.LocaleCurrencyFormat m = money();
                    if (m == null) {
                        return super.formatCurrency(amount, currencyCode);
                    }
                    return m.format(amount, currencyCode, new Locale(getLanguage(), getLocale() == null ? "" : getLocale()));
                }

                @Override
                public String getCurrencySymbol(String currencyCode) {
                    com.codename1.impl.LocaleCurrencyFormat m = money();
                    if (m == null) {
                        return super.getCurrencySymbol(currencyCode);
                    }
                    return m.getSymbol(currencyCode, new Locale(getLanguage(), getLocale() == null ? "" : getLocale()));
                }

                /*
                 * The base L10NManager resolves month names by formatting the
                 * date with formatDateLongStyle() (which here returns
                 * Date.toString()) and scanning for the first word -- on the
                 * clean target that yields the weekday or no word at all, so the
                 * date Picker's month wheel renders "null". Worse, the fallback
                 * routes back through DateFormatSymbols.getMonths() -> this same
                 * method, risking unbounded recursion. Resolve the month name
                 * directly from the calendar instead; getShortMonthName() derives
                 * from this, so the abbreviated form is fixed too.
                 */
                @Override
                public String getLongMonthName(Date date) {
                    Calendar c = Calendar.getInstance();
                    c.setTime(date);
                    int m = c.get(Calendar.MONTH);
                    if (m < 0 || m > 11) {
                        m = 0;
                    }
                    return LONG_MONTHS[m];
                }
            };
        }
        return l10n;
    }

    // ---------------------------------------------------------------- database

    /**
     * Resolves a database name to an absolute path. Bare names live in a "database" directory
     * under this application's own directory; a file:// URL is resolved through
     * FileSystemStorage, matching the other ports that support custom paths.
     *
     * <p>Under appHomeDirName(), not storageDir() alone. storageDir() names the Codename One
     * directory shared by every CN1 application under this user account, so two applications
     * that opened "app.db" opened one file: each could read the other's rows and overwrite
     * them, and on the plaintext path there is nothing to stop it. getAppHomePath() adds the
     * per-application component for exactly this reason.
     */
    private String resolveDatabasePath(String databaseName) {
        if (databaseName.startsWith("file://")) {
            return com.codename1.io.FileSystemStorage.getInstance().toNativePath(databaseName);
        }
        return WindowsNative.storageDir() + "\\" + appHomeDirName() + "\\database\\"
                + databaseName;
    }

    @Override
    public com.codename1.db.Database openOrCreateDB(String databaseName) throws java.io.IOException {
        return openOrCreateDB(databaseName, null);
    }

    @Override
    public boolean isInMemoryDatabaseSupported() {
        return true;
    }

    @Override
    public com.codename1.db.Database openInMemoryDB() throws java.io.IOException {
        // SQLite's own name for a private in-memory database. The open registry files every
        // such connection under the one key, which no real file has: a count, never a refusal.
        return new WindowsDatabase(":memory:", ":memory:", null);
    }

    @Override
    public com.codename1.db.Database openOrCreateDB(String databaseName,
            com.codename1.db.DatabaseConfig config) throws java.io.IOException {
        String path = resolveDatabasePath(databaseName);
        int sep = Math.max(path.lastIndexOf('/'), path.lastIndexOf('\\'));
        if (sep > 0) {
            makeDirectories(path.substring(0, sep));
        }
        String key = null;
        if (config != null && config.isEncrypted()) {
            // The resolved file, not the name it was asked for: a managed key with no explicit
            // alias is stored under what is passed here, so two accepted spellings of one database
            // would derive two different keys and the second open would report a wrong key against
            // intact data.
            key = config.resolveKeyMaterial(WindowsDatabase.registryKeyFor(path));
        }
        return new WindowsDatabase(databaseName, path, key);
    }

    /// Creates a directory and every parent of it that is missing.
    ///
    /// mkdir() is one level: the native call behind it is a bare mkdir/CreateDirectoryW, which
    /// fails when the parent is not there and reports nothing. The database lives two levels
    /// under the storage directory -- the per-application directory, then "database" -- and on a
    /// first run neither exists, so a single mkdir silently did nothing and the open that
    /// followed failed with SQLite unable to create the file.
    ///
    /// #### Parameters
    ///
    /// - `nativePath`: the directory to create, as a native path
    private void makeDirectories(String nativePath) {
        int from = 0;
        // Past the root, so the first component asked for is a real directory name: on Linux
        // that is the leading slash, on Windows the drive or the leading separators of a UNC
        // path, and asking to create either is a call that can only fail.
        while (from < nativePath.length()
                && (nativePath.charAt(from) == '/' || nativePath.charAt(from) == '\\')) {
            from++;
        }
        // Only a colon that comes before the first separator is a drive: "C:\\dir" has one,
        // "\\\\server\\share" has none because its first separator is at the start, and a colon
        // further in belongs to a directory name. Skipping every component before any colon was
        // wrong even here, and on a filesystem where a colon is an ordinary character it left the
        // parents of "tag:one" uncreated.
        int colon = nativePath.indexOf(':');
        int separator = nativePath.length();
        for (int iter = 0; iter < nativePath.length(); iter++) {
            if (nativePath.charAt(iter) == '/' || nativePath.charAt(iter) == '\\') {
                separator = iter;
                break;
            }
        }
        if (colon >= 0 && colon < separator) {
            from = colon + 1;
            while (from < nativePath.length()
                    && (nativePath.charAt(from) == '/' || nativePath.charAt(from) == '\\')) {
                from++;
            }
        }
        for (int iter = from; iter <= nativePath.length(); iter++) {
            boolean end = iter == nativePath.length();
            if (!end && nativePath.charAt(iter) != '/' && nativePath.charAt(iter) != '\\') {
                continue;
            }
            String upTo = nativePath.substring(0, iter);
            if (upTo.length() > 0 && !exists("file://" + upTo)) {
                mkdir("file://" + upTo);
            }
        }
    }

    @Override
    public boolean isDatabaseCustomPathSupported() {
        return true;
    }

    /// The file an implicit managed key is stored under; see the open path, which resolves the
    /// same way so two spellings of one database derive one key.
    @Override
    public String databaseManagedKeyIdentity(String databaseName) {
        return WindowsDatabase.registryKeyFor(resolveDatabasePath(databaseName));
    }

    /// The key open connections, attachments and claims on a database are registered under.
    ///
    /// The filesystem's own answer when there is a file to ask, because on this platform several
    /// names reach one file -- an 8.3 short name, a junction, a hard link -- and a delete or a
    /// key change asked for by one name has to see a handle opened under another. The path key
    /// when there is no file yet, which is what a database about to be created looks like.
    ///
    /// Deliberately not the managed key alias, which stays derived from the name: an alias has
    /// to survive the file being deleted and made again, and an identity is reused by Windows
    /// for whatever is created next.
    ///
    /// #### Parameters
    ///
    /// - `databaseName`: the database, as an application named it
    ///
    /// #### Returns
    ///
    /// the key it is registered under
    @Override
    public String databaseRegistryIdentity(String databaseName) {
        return WindowsDatabase.openFileKeyFor(resolveDatabasePath(databaseName));
    }

    /// The key an attached database is registered under.
    ///
    /// The engine reports whatever name it opened the file by, and on this platform two names
    /// reach one file often enough that the name alone cannot say whether a connection already
    /// holds it. Connections register the filesystem's identity as well as their path; an
    /// attachment has only this hook, so without the override it registered a path key nobody
    /// else shared -- and a key change through another alias then found itself sole and rewrote
    /// the file underneath the attachment.
    ///
    /// The managed key alias is deliberately not this: an alias has to survive the file being
    /// deleted and made again, and an identity does not.
    ///
    /// #### Parameters
    ///
    /// - `engineFile`: the filename the engine reported
    ///
    /// #### Returns
    ///
    /// the key connections on that file are registered under
    @Override
    public String databaseIdentityForEngineFile(String engineFile) {
        if (engineFile == null || engineFile.length() == 0) {
            return null;
        }
        return WindowsDatabase.openFileKeyFor(engineFile);
    }

    @Override
    public boolean isDatabaseEncryptionSupported() {
        return WindowsNative.sqlDbIsCipherAvailable();
    }

    @Override
    public boolean isBlobQueryParameterSupported() {
        return true;
    }

    @Override
    public void deleteDB(String databaseName) throws java.io.IOException {
        String path = resolveDatabasePath(databaseName);
        // The companions first, so removing the database itself is the last destructive step: a
        // failure before it leaves a database the caller can really delete again, rather than an
        // error reported over a database that is already gone. See databaseSidecarPaths.
        // A name that is not there is the documented no-op in the native binding.
        String[] sidecars = databaseSidecarPaths(path);
        for (int iter = 0; iter < sidecars.length; iter++) {
            WindowsNative.sqlDbDelete(sidecars[iter]);
        }
        WindowsNative.sqlDbDelete(path);
    }

    @Override
    public boolean existsDB(String databaseName) {
        return WindowsNative.sqlDbExists(resolveDatabasePath(databaseName));
    }

    @Override
    public String getDatabasePath(String databaseName) {
        if (databaseName.startsWith("file://")) {
            return databaseName;
        }
        return resolveDatabasePath(databaseName);
    }

    /// True on the embedded (kiosk) target. Fixed at build time; the port's JVM
    /// unit tests run with no native library, so a missing native reads as "not
    /// embedded". Caught as LinkageError: the device class library has no
    /// UnsatisfiedLinkError.
    private static final class Embedded {
        static final boolean VALUE = query();

        private static boolean query() {
            try {
                return WindowsNative.isEmbeddedDisplay();
            } catch (LinkageError notLinked) {
                return false;
            }
        }
    }

    private WindowsHardware hardware;

    @Override
    public com.codename1.hardware.Hardware getHardware() {
        if (hardware == null) {
            hardware = new WindowsHardware();
        }
        return hardware;
    }


    @Override
    protected com.codename1.impl.FeaturePlatforms createFeaturePlatforms() {
        return new com.codename1.impl.FeaturePlatforms(null, new WindowsDesktopIntegrationPlatform(), null, null);
    }

    private final class WindowsDesktopIntegrationPlatform extends com.codename1.impl.DesktopIntegrationPlatform {

        /// @inheritDoc
        @Override
        public boolean isSystemTraySupported() {
            return true;
        }

        /// @inheritDoc
        @Override
        public void setSystemTray(Image icon, String tooltip, String[] menuLabels) {
            if (icon == null) {
                WindowsNative.traySet(null, 0, 0, null, null);
                return;
            }
            String labels = null;
            if (menuLabels != null && menuLabels.length > 0) {
                StringBuilder sb = new StringBuilder();
                for (int i = 0; i < menuLabels.length; i++) {
                    if (i > 0) {
                        sb.append('\n');
                    }
                    String l = menuLabels[i];
                    sb.append(l == null ? "" : l.replace('\n', ' '));
                }
                labels = sb.toString();
            }
            WindowsNative.traySet(icon.getRGB(), icon.getWidth(), icon.getHeight(), tooltip, labels);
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
            return WindowsNative.hotkeyRegister(id, key, modifiers);
        }

        /// @inheritDoc
        @Override
        public void unregisterHotkey(int id) {
            WindowsNative.hotkeyUnregister(id);
        }

        /// @inheritDoc
        @Override
        public boolean isDesktopNotificationSupported() {
            // Local notifications are shown as Shell_NotifyIcon balloons (cn1_windows_notify.c).
            return true;
        }
    }
}
