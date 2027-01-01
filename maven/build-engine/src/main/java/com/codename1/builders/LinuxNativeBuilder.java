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
package com.codename1.builders;

import org.apache.tools.ant.BuildException;

import java.io.File;
import java.io.IOException;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Native Linux desktop builder. Produces a standalone ELF executable (GTK3 +
 * Cairo/Pango/GdkPixbuf rendering, no JVM) from a Codename One app by running
 * ParparVM's "linux" clean C target and compiling the result with CMake + Ninja.
 * This is the Linux analog of {@link WindowsNativeBuilder}; the JVM-bundled
 * desktop path remains the separate {@code linux-desktop} (javase) target.
 *
 * <p>Build flow (mirrors the Windows pipeline):</p>
 * <ol>
 *   <li>Unzip the app into classes/res/built-in-res.</li>
 *   <li>Extract the bundled LinuxPort layer (translated platform classes + the C
 *       {@code nativeSources}).</li>
 *   <li>Run the ParparVM translator with the {@code linux} app type, which emits a
 *       CMake project that links the GTK3/Cairo/Pango/GdkPixbuf/libcurl stack
 *       (and, when present, GStreamer/WebKitGTK/libsecret/libnotify) via
 *       pkg-config and globs the port's native sources.</li>
 *   <li>Configure + build that CMake project with the selected C compiler for the
 *       target architecture.</li>
 *   <li>Collect the executable into the result directory.</li>
 * </ol>
 *
 * <p><b>libc.</b> By default the build uses {@code zig cc} targeting an OLD glibc
 * ({@code *-linux-gnu.2.28}) so the dynamically-GTK-linked binary runs on
 * essentially any mainstream distro (it ends up needing only ~{@code GLIBC_2.17}).
 * {@code linux.libc=musl} instead targets {@code *-linux-musl} -- but that is only
 * usable where GTK is itself musl-built (Alpine), because a musl process cannot
 * dynamically link a glibc-built GTK (two libcs cannot coexist, and a static musl
 * binary cannot {@code dlopen}). A glibc binary and a musl binary are therefore not
 * interchangeable: glibc is the portable default, musl is the opt-in Alpine target.
 * On an Alpine host the native {@code cc} already links musl, so {@code linux.libc=musl}
 * uses it. The GTK stack stays dynamically linked either way.</p>
 *
 * <p><b>Architecture.</b> {@code linux.arch} selects the target: {@code x64}
 * (x86-64, the default) or {@code arm64}.</p>
 *
 * <p>The native compile/link runs only on Linux (it needs the GTK dev stack +
 * pkg-config). The pure build orchestration (arch resolution, translator
 * invocation, CMake argument assembly) is platform independent and unit tested.</p>
 */
public class LinuxNativeBuilder extends Executor {

    /// Whether the application touches com.codename1.db. Held as a field because the class scan
    /// and the stub generation happen in different methods.
    private boolean usesDatabase;
    /// Whether the application's classes use the elliptic-curve or Keccak APIs, so the translator
    /// compiles in the native crypto kernels (`-Dcn1.cryptoKernels`).
    private boolean usesCryptoKernels;
    /** Supported target architectures for {@code linux.arch}. */
    public static final String ARCH_X64 = "x64";
    public static final String ARCH_ARM64 = "arm64";
    /// 32-bit ARM, hard-float (armhf). Embedded boards on a 32-bit OS.
    public static final String ARCH_ARMV7 = "armv7";
    public static final String ARCH_RISCV64 = "riscv64";

    private File resultDir;
    private File linuxExecutable;
    private boolean steamPackaging;
    private File steamDepot;

    /// Lays the result out as a Steam depot as well (the `steam` targets).
    public void setSteamPackaging(boolean steamPackaging) {
        this.steamPackaging = steamPackaging;
    }

    /// The zipped Steam depot, or null when Steam packaging was off.
    public File getSteamDepot() {
        return steamDepot;
    }

    /** The produced native executable, or {@code null} if the build failed. */
    public File getLinuxExecutable() {
        return linuxExecutable;
    }

    /** The directory holding the build output (executable + any side files). */
    public File getResultDir() {
        return resultDir;
    }

    @Override
    protected String getDeviceIdCode() {
        return "\"\"";
    }

    // The generated XxxImplCodenameOne class carries the native methods; a
    // PeerComponent-returning native interface method is bridged through a
    // long[] holding the native widget handle (the GtkWidget* pointer), exactly
    // as the Windows/iOS builders do. This is the form the translated native peer
    // code and PeerComponent.create(Object) understand.
    @Override
    protected String getImplSuffix() {
        return "ImplCodenameOne";
    }

    @Override
    protected String generatePeerComponentCreationCode(String methodCallString) {
        return "PeerComponent.create(new long[] {" + methodCallString + "})";
    }

    @Override
    protected String convertPeerComponentToNative(String param) {
        return "((long[])" + param + ".getNativePeer())[0]";
    }

    /**
     * Normalises a {@code linux.arch} hint to one of {@link #ARCH_X64} /
     * {@link #ARCH_ARM64}. Accepts common synonyms (x86_64, amd64, aarch64).
     */
    public static String normalizeArch(String arch) {
        if (arch == null) {
            return ARCH_X64;
        }
        String a = arch.trim().toLowerCase();
        if (a.equals("arm64") || a.equals("aarch64")) {
            return ARCH_ARM64;
        }
        if (a.equals("x64") || a.equals("x86_64") || a.equals("amd64") || a.equals("x86-64")) {
            return ARCH_X64;
        }
        if (a.equals("armv7") || a.equals("armhf") || a.equals("arm") || a.equals("armv7l")) {
            return ARCH_ARMV7;
        }
        if (a.equals("riscv64") || a.equals("riscv")) {
            return ARCH_RISCV64;
        }
        // Unknown values fall back to x64 rather than failing the build.
        return ARCH_X64;
    }

    /**
     * LLVM/zig target triple for the given (normalised) architecture and libc.
     * The default is an OLD glibc ({@code *-linux-gnu.2.28}) so the dynamically
     * GTK-linked binary runs on essentially any mainstream distro; {@code musl}
     * selects {@code *-linux-musl}, which only runs where GTK is itself musl-built
     * (Alpine). A glibc binary and a musl binary are not interchangeable.
     */
    public static String targetTriple(String arch, boolean musl) {
        String n = normalizeArch(arch);
        if (ARCH_ARMV7.equals(n)) {
            return musl ? "arm-linux-musleabihf" : "arm-linux-gnueabihf.2.28";
        }
        if (ARCH_RISCV64.equals(n)) {
            // glibc gained riscv64 in 2.27; 2.28 is still the floor.
            return musl ? "riscv64-linux-musl" : "riscv64-linux-gnu.2.28";
        }
        String a = ARCH_ARM64.equals(n) ? "aarch64" : "x86_64";
        return musl ? (a + "-linux-musl") : (a + "-linux-gnu.2.28");
    }

    /** Whether the {@code linux.libc=musl} (or legacy {@code linux.musl=true}) hint is set. */
    static boolean isMuslRequested(BuildRequest request) {
        String libc = request.getArg("linux.libc", "glibc");
        return "musl".equalsIgnoreCase(libc) || "true".equalsIgnoreCase(request.getArg("linux.musl", "false"));
    }

    /** True when a {@code zig} executable is resolvable (CN1_ZIG or on PATH). */
    private static boolean zigAvailable() {
        String env = System.getenv("CN1_ZIG");
        if (env != null && !env.isEmpty()) {
            return true;
        }
        String path = System.getenv("PATH");
        if (path != null) {
            for (String dir : path.split(java.io.File.pathSeparator)) {
                if (new File(dir, "zig").canExecute()) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Best-effort detection of the build host architecture. */
    static String detectHostArch() {
        String a = System.getProperty("os.arch", "").toLowerCase();
        if (a.contains("aarch64") || a.contains("arm64")) {
            return ARCH_ARM64;
        }
        if (a.startsWith("arm")) {
            return ARCH_ARMV7;
        }
        if (a.contains("riscv64")) {
            return ARCH_RISCV64;
        }
        return ARCH_X64;
    }

    /// True for `linux.embedded=true`: the application owns the screen through
    /// DRM/KMS or fbdev with no window system and no GTK (see
    /// `cn1_linux_embedded.c`).
    static boolean isEmbeddedRequested(BuildRequest request) {
        return "true".equalsIgnoreCase(request.getArg("linux.embedded", "false"));
    }

    /// Preprocessor defaults the embedded display unit reads when the matching
    /// `CN1_*` environment variable is not set on the device: the board profile's,
    /// overridden by the individual hints.
    static String embeddedDefines(BuildRequest request, EmbeddedBoardProfile profile) {
        String display = EmbeddedBoardProfile.normalizeDisplay(
                request.getArg("linux.embedded.display", profile.display));
        int rotation = EmbeddedBoardProfile.normalizeRotation(
                parseIntOr(request.getArg("linux.embedded.rotation", null), profile.rotation));
        int dpi = Math.max(0, parseIntOr(request.getArg("linux.embedded.dpi", null), profile.dpi));
        return "CN1_DEFAULT_DISPLAY_NAME=" + display + ";CN1_DEFAULT_ROTATION=" + rotation
                + ";CN1_DEFAULT_DPI=" + dpi;
    }

    /// True when the embedded build compiles the GPU renderer: the
    /// `linux.embedded.renderer` hint, or the board profile's default.
    static boolean isGpuRenderer(BuildRequest request, EmbeddedBoardProfile profile) {
        return EmbeddedBoardProfile.RENDERER_GPU.equals(EmbeddedBoardProfile.normalizeRenderer(
                request.getArg("linux.embedded.renderer", null), profile.renderer));
    }

    private static int parseIntOr(String value, int def) {
        if (value == null || value.trim().isEmpty()) {
            return def;
        }
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException ex) {
            return def;
        }
    }

    @Override
    protected String hardeningPlatform(BuildRequest request) {
        return "linux";
    }

    @Override
    public boolean build(File sourceZip, BuildRequest request) throws BuildException {
        boolean embedded = isEmbeddedRequested(request);
        EmbeddedBoardProfile board = EmbeddedBoardProfile.forBoard(request.getArg("linux.embedded.board", null));
        // A board implies its architecture; linux.arch still wins when given.
        String arch = normalizeArch(request.getArg("linux.arch", embedded ? board.arch : ARCH_X64));
        if (embedded) {
            log("Embedded Linux target, board profile " + board.name + " (" + board.description + "), "
                    + (isGpuRenderer(request, board) ? "GPU" : "software") + " renderer");
        }
        log("Building native Linux app for arch=" + arch + " (triple " + targetTriple(arch, isMuslRequested(request)) + ")");

        File tmpFile = getBuildDirectory();
        tmpFile.mkdirs();
        File classesDir = new File(tmpFile, "classes");
        File resDir = new File(tmpFile, "res");
        File buildinRes = new File(tmpFile, "btres");
        // Emptied, not merely created, for the reason MacOSNativeBuilder gives:
        // these paths are stable across builds and unzip() only overwrites what
        // the archive carries, so a class deleted since the last build would still
        // be translated -- and a removed @OpenTelemetry or @Route would leave its
        // generated bootstrap behind, which annotationFrameworksInstallSource()
        // probes this directory for and would keep installing.
        try {
            MacOSNativeBuilder.deleteRecursively(classesDir);
            MacOSNativeBuilder.deleteRecursively(resDir);
            MacOSNativeBuilder.deleteRecursively(buildinRes);
        } catch (IOException ex) {
            throw new BuildException("Failed to clear the staged build inputs", ex);
        }
        classesDir.mkdirs();
        resDir.mkdirs();
        buildinRes.mkdirs();

        try {
            unzip(sourceZip, classesDir, resDir, resDir, buildinRes);
        } catch (Exception ex) {
            throw new BuildException("Failed to unzip the application sources", ex);
        }

        // The JDK class set the translator emits as java_lang_*.c/.h /
        // java_util_*.c/.h is shipped as a separate classpath resource inside
        // the codenameone-parparvm bundle. Unzipping it into classesDir adds
        // those classes to the translator source roots; without this step the
        // translator emits cn1_globals.c referencing java_lang_Class.h but
        // never produces the header (iOS uses the same wire-up).
        try {
            unzip(getResourceAsStream("/parparvm-java-api.jar"), classesDir, classesDir, classesDir);
        } catch (Exception ex) {
            throw new BuildException("Failed to load JavaAPI.jar", ex);
        }

        // ParparVM translator + the LinuxPort native layer (translated platform
        // classes and the C nativeSources) are bundled with the build.
        File parparVMCompilerJar;
        File portClasses;
        File nativeSources;
        try {
            parparVMCompilerJar = getResourceAsFile("/parparvm-compiler.jar", ".jar");
            File portDir = new File(tmpFile, "linuxPort");
            portClasses = new File(portDir, "classes");
            nativeSources = new File(portDir, "nativeSources");
            portClasses.mkdirs();
            nativeSources.mkdirs();
            // Provided on the plugin classpath by the codenameone-linux 'bundle'
            // artifact (LinuxPort.jar = platform classes, nativelinux.jar = C
            // sources), the same mechanism parparvm-compiler.jar uses.
            extractJarResource("/LinuxPort.jar", portClasses);
            extractJarResource("/nativelinux.jar", nativeSources);
            // The port installs its bundled theme from init() whenever the file is there,
            // before any application code runs, so the custom theme mode -- the
            // application's own theme is the only one -- is honoured by not shipping it.
            if (NativeThemes.desktopShipsNoTheme(request.getArg("desktop.themeMode", null),
                    request.getArg("nativeTheme", null), request.getArg("cn1.nativeTheme", null))
                    && NativeThemes.removeDesktopTheme(portClasses, "linuxNativeTheme.res")) {
                log("Native theme not used by this build, not shipped: linuxNativeTheme.res");
            }
        } catch (Exception ex) {
            throw new BuildException("Failed to stage the LinuxPort native layer. The codenameone-linux "
                    + "'bundle' artifact this build resolved must carry LinuxPort.jar and "
                    + "nativelinux.jar; a truncated download or a bundle of another version does not.", ex);
        }

        // The bundled SQLite engine is emitted only for applications that use com.codename1.db,
        // and its cipher only for those that configure encryption, so nobody else pays for either.
        // Attributed to the class that makes the reference: the tree scanned below is the
        // application merged with the framework, and Display alone carries
        // openOrCreate(String, DatabaseConfig), so a callback that cannot say who referenced what
        // answers yes for every application ever built.
        //
        // Ahead of the stub generation below, which needs the answer: the generated bootstrap
        // decides there whether to switch the database into compatibility mode, and it can only
        // do that for an application it knows uses a database. Scanning afterwards would also
        // read the stub's own reference back and call every application a database user.
        DatabaseUsage databaseUsage;
        try {
            // The libraries as well as the loose classes. unzip() routes a submitted .jar to the
            // libs directory, which is btres here, and the translator reads it alongside the
            // application -- so an application whose dependency is the only thing that calls
            // DatabaseConfig scanned as using no database at all, and the build then compiled
            // without the SQLite amalgamation the library needs.
            databaseUsage = scanForDatabaseUsage(classesDir)
                    .merge(scanForDatabaseUsage(buildinRes));
        } catch (IOException ex) {
            throw new BuildException("Failed to scan for database usage", ex);
        }
        usesDatabase = databaseUsage.usesDatabase();
        usesCryptoKernels = databaseUsage.usesCryptoKernels();
        final boolean usesDatabaseCipher = databaseUsage.usesDatabaseCipher();

        // Native interface binding + app bootstrap (see WindowsNativeBuilder for the
        // full description of the three generated stub kinds). All generated stubs
        // are compiled into classesDir (a translator source root) so the executable
        // links the app, the port and the native bindings.
        try {
            generateNativeInterfaceAndBootstrapStubs(request, classesDir, portClasses);
        } catch (BuildException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new BuildException("Failed to generate native interface / bootstrap stubs", ex);
        }

        String version = request.getVersion() != null ? request.getVersion() : "1.0";
        File translatedOut = new File(tmpFile, "translated");
        translatedOut.mkdirs();

        // The "linux" app type makes the translator emit a standalone executable
        // CMake project (add_executable + the GTK/Cairo pkg-config link set) and
        // copy the port's nativeSources into srcRoot, binding
        // CodenameOneImplementation to its @Concrete linux() target
        // (LinuxImplementation) during translation.
        // First-class Bluetooth: only when the app references
        // com.codename1.bluetooth do we compile the real (libcn1ble-backed)
        // path of cn1_linux_ble.c and ship the library next to the binary.
        // Otherwise the bridge stays the no-op stub and the port links
        // standalone -- the same usage-gated approach the iOS builder takes
        // for CoreBluetooth.
        final boolean[] usesBluetoothHolder = {false};
        try {
            scanClassesForPermissions(classesDir, new Executor.ClassScanner() {
                @Override
                public void implementsInterface(String cls, String iface) {
                }

                @Override
                public void usesClass(String cls) {
                    if (cls != null && cls.startsWith("com/codename1/bluetooth/")) {
                        usesBluetoothHolder[0] = true;
                    }
                }

                @Override
                public void usesClassMethod(String cls, String method) {
                }
            });
        } catch (IOException ex) {
            throw new BuildException("Failed to scan for Bluetooth usage", ex);
        }
        boolean usesBluetooth = usesBluetoothHolder[0];

        List<String> parparCmd = new ArrayList<String>();
        parparCmd.add("java");
        // Extra translator JVM options from CN1_TRANSLATOR_OPTS, honoured on every
        // target so the escape hatch does not work on some and silently do nothing
        // on others.
        List<String> translatorOpts = TranslatorHeap.extraJvmOptions();
        parparCmd.addAll(translatorOpts);
        // Heap sized from the machine (see TranslatorHeap), floored at 2g: the
        // clean target's readNativeFiles loads both .m and .c (clean's
        // extension), so the in-memory native-source set is ~2x what the iOS
        // target loads, and the markDependencies/NativeSymbolIndex pass needs
        // headroom on top of that. Without the JavaAPI in classesDir the
        // translator never reaches that stage at scale; once JavaAPI is added
        // the older 768m cap GC-thrashes. A -Xmx in CN1_TRANSLATOR_OPTS wins.
        boolean heapOverridden = TranslatorHeap.specifiesHeap(translatorOpts);
        int heapMB = TranslatorHeap.maxHeapMB(2048);
        if (!heapOverridden) {
            parparCmd.add("-Xmx" + heapMB + "m");
        }
        parparCmd.add("-Dcn1.sqlite=" + usesDatabase);
        parparCmd.add("-Dcn1.cryptoKernels=" + usesCryptoKernels);
        parparCmd.add("-Dcn1.sqlcipher=" + usesDatabaseCipher);
        parparCmd.add("-Dcn1.linux.embedded=" + embedded);
        NativeVerifyOption.addTo(parparCmd, request, "linux");
        parparCmd.add("-jar");
        parparCmd.add(parparVMCompilerJar.getAbsolutePath());
        parparCmd.add("clean");
        // ';'-separated source roots: app classes, the LinuxPort platform classes,
        // resources, built-in resources, and the native sources (copied verbatim
        // into the generated srcRoot).
        parparCmd.add(join(";", classesDir, portClasses, resDir, buildinRes, nativeSources));
        parparCmd.add(translatedOut.getAbsolutePath());
        parparCmd.add(request.getMainClass());
        parparCmd.add(request.getPackageName());
        parparCmd.add(request.getDisplayName());
        parparCmd.add(version);
        parparCmd.add("linux"); // project type
        parparCmd.add("none");  // additional native frameworks (none on Linux)
        try {
            int outputMark = message.length();
            if (!exec(tmpFile, 600000, parparCmd.toArray(new String[0]))) {
                // Name the failure rather than leaving the build to report a bare
                // "translator failed" -- an out-of-memory death is fixable by the
                // developer, but only if we say so.
                if (!heapOverridden && TranslatorHeap.looksOutOfMemory(message.substring(outputMark))) {
                    error(TranslatorHeap.outOfMemoryAdvice(heapMB, true), null);
                }
                return false;
            }
        } catch (Exception ex) {
            throw new BuildException("Failure while running the ParparVM translator (linux target)", ex);
        }

        File cmakeRoot = new File(translatedOut, "dist");
        File cmakeLists = new File(cmakeRoot, "CMakeLists.txt");
        if (!cmakeLists.exists()) {
            throw new BuildException("Translator did not emit a CMake project at " + cmakeLists.getAbsolutePath());
        }

        // Enable the libcn1ble path in cn1_linux_ble.c. Appended after the
        // translator's add_executable so target_compile_definitions resolves
        // ${PROJECT_NAME}. No link line is needed -- the C loads libcn1ble at
        // runtime via dlopen -- so this only flips the #ifdef.
        if (usesBluetooth) {
            try {
                java.nio.file.Files.write(cmakeLists.toPath(),
                        ("\n# First-class Bluetooth (com.codename1.bluetooth)\n"
                        + "target_compile_definitions(${PROJECT_NAME} PRIVATE CN1_INCLUDE_BLUETOOTH)\n")
                                .getBytes("UTF-8"),
                        java.nio.file.StandardOpenOption.APPEND);
            } catch (IOException ex) {
                throw new BuildException("Failed to enable CN1_INCLUDE_BLUETOOTH in the CMake project", ex);
            }
        }

        File buildDir = new File(cmakeRoot, "build");
        buildDir.mkdirs();

        // Optimized + stripped Release by default (smallest self-contained binary).
        // linux.debug=true keeps the symbols (RelWithDebInfo) so a native crash
        // address can be symbolized during development.
        boolean debugSymbols = "true".equalsIgnoreCase(request.getArg("linux.debug", "false"));
        String buildType = debugSymbols ? "RelWithDebInfo" : "Release";

        String cc = resolveCCompiler(request, arch);

        List<String> configure = new ArrayList<String>();
        configure.add("cmake");
        configure.add("-S");
        configure.add(cmakeRoot.getAbsolutePath());
        configure.add("-B");
        configure.add(buildDir.getAbsolutePath());
        configure.add("-DCMAKE_BUILD_TYPE=" + buildType);
        configure.add("-G");
        configure.add("Ninja");
        configure.add("-DCMAKE_C_COMPILER=" + cc);
        // Drive the .incbin ASM unit through the same compiler so a zig cc wrapper
        // links the whole binary.
        configure.add("-DCMAKE_ASM_COMPILER=" + cc);
        if (embedded) {
            configure.add("-DCN1_EXTRA_DEFINES=" + embeddedDefines(request, board));
            configure.add("-DCN1_EMBEDDED_GPU=" + (isGpuRenderer(request, board) ? "ON" : "OFF"));
        }
        // A board's own sysroot (Yocto SDK, Buildroot staging, a Pi OS image's
        // root): headers and pkg-config data for the target architecture.
        String sysroot = request.getArg("linux.sysroot", null);
        if (sysroot != null && !sysroot.trim().isEmpty()) {
            configure.add("-DCMAKE_TOOLCHAIN_FILE=" + writeSysrootToolchain(sysroot.trim(), arch).getAbsolutePath());
        }

        try {
            if (!exec(cmakeRoot, 1800000, configure.toArray(new String[0]))) {
                return false;
            }
            List<String> buildCmd = new ArrayList<String>();
            buildCmd.add("cmake");
            buildCmd.add("--build");
            buildCmd.add(buildDir.getAbsolutePath());
            if (!exec(cmakeRoot, 1800000, buildCmd.toArray(new String[0]))) {
                return false;
            }
        } catch (Exception ex) {
            throw new BuildException("Native Linux build (CMake/Ninja) failed", ex);
        }

        File built = new File(buildDir, request.getMainClass());
        if (!built.exists()) {
            throw new BuildException("Expected executable not produced: " + built.getAbsolutePath());
        }
        resultDir = new File(tmpFile, "result");
        resultDir.mkdirs();
        linuxExecutable = new File(resultDir, request.getMainClass());
        try {
            copy(built, linuxExecutable);
            linuxExecutable.setExecutable(true);
        } catch (Exception ex) {
            throw new BuildException("Failed to collect the built executable", ex);
        }
        // Ship libcn1ble next to the executable so the runtime dlopen in
        // cn1_linux_ble.c finds it (it loads by the executable's own
        // directory). The arch-keyed library is staged into the native bundle
        // from cn1-binaries by the maven/linux build.
        if (usesBluetooth) {
            File bleLib = new File(nativeSources, "ble/" + arch + "/libcn1ble.so");
            if (bleLib.isFile()) {
                try {
                    copy(bleLib, new File(resultDir, "libcn1ble.so"));
                } catch (Exception ex) {
                    throw new BuildException("Failed to bundle libcn1ble.so", ex);
                }
            } else {
                log("WARNING: com.codename1.bluetooth is used but no libcn1ble.so "
                        + "was bundled for arch " + arch + " (" + bleLib.getAbsolutePath()
                        + "); native Bluetooth will report unavailable at runtime.");
            }
        }
        log("Native Linux executable: " + linuxExecutable.getAbsolutePath() + " (" + arch + ")");
        if (steamPackaging || "true".equalsIgnoreCase(request.getArg("steam.package", "false"))) {
            SteamDepotPackager.Input in = new SteamDepotPackager.Input(resultDir, linuxExecutable,
                    SteamDepotPackager.appIdOf(request.getArg("steam.appId", null)));
            in.depotId = request.getArg("steam.depotId", null);
            in.branch = request.getArg("steam.branch", "");
            in.description = request.getArg("steam.buildDescription",
                    request.getDisplayName() + " " + request.getVersion());
            in.fullscreen = !"false".equalsIgnoreCase(request.getArg("steam.fullscreen", "true"));
            in.arch = arch;
            String sdk = request.getArg("steam.sdkPath", System.getenv("STEAMWORKS_SDK"));
            in.sdkDir = sdk == null || sdk.trim().isEmpty() ? null : new File(sdk.trim());
            try {
                steamDepot = SteamDepotPackager.packageDepot(in, this::log);
            } catch (com.codename1.builders.BuildException ex) {
                throw new BuildException(ex.getMessage(), ex);
            }
        }
        return true;
    }

    /**
     * Resolves the C compiler CMake should use. Precedence:
     * <ol>
     *   <li>{@code linux.cc} build hint, else the {@code CN1_CC} environment
     *       variable -- used verbatim (point it at a {@code zig cc} wrapper, a
     *       {@code musl-gcc}, or any cross {@code cc}).</li>
     *   <li>{@code linux.toolchain=zig}: generate a tiny wrapper that runs
     *       {@code zig cc -target <musl-triple>}, so a glibc host can emit musl
     *       binaries for the selected arch (the {@code zig} executable is taken
     *       from {@code CN1_ZIG}, else {@code zig} on PATH).</li>
     *   <li>Otherwise the host's default {@code cc} -- which on a musl host
     *       (Alpine) already links musl.</li>
     * </ol>
     */
    private String resolveCCompiler(BuildRequest request, String arch) {
        String hint = request.getArg("linux.cc", null);
        if (hint == null || hint.isEmpty()) {
            hint = System.getenv("CN1_CC");
        }
        if (hint != null && !hint.isEmpty()) {
            return hint;
        }
        boolean musl = isMuslRequested(request);
        if (musl) {
            // musl is only correct where GTK is itself musl-built (Alpine). Use the
            // host cc there (Alpine's gcc already links musl); use the zig musl
            // triple if explicitly building musl on a non-Alpine host.
            if (zigAvailable() && !"true".equalsIgnoreCase(request.getArg("linux.muslNativeCc", "false"))) {
                return writeZigCcWrapper(arch, true).getAbsolutePath();
            }
            return "cc";
        }
        // Default (glibc): build against an OLD glibc with zig so the binary is
        // portable across distros. Fall back to the host cc when zig is absent --
        // that ties the binary to the build host's glibc version.
        if (zigAvailable() || "zig".equalsIgnoreCase(request.getArg("linux.toolchain", ""))) {
            return writeZigCcWrapper(arch, false).getAbsolutePath();
        }
        // The host cc only builds for the host. A board of another architecture with
        // no cross compiler used to "succeed" here and fail far later, or hand the
        // board a binary it cannot run; say what is needed instead.
        if (!arch.equals(detectHostArch())
                && request.getArg("linux.sysroot", "").trim().isEmpty()) {
            throw new BuildException("Building for " + arch + " on a " + detectHostArch()
                    + " machine needs a cross compiler, and zig was not found. Install zig "
                    + "(https://ziglang.org/download/) and put it on the PATH or set CN1_ZIG, "
                    + "or point linux.cc at a cross compiler, or set linux.sysroot to a board SDK.");
        }
        log("zig not found (set CN1_ZIG or install zig); building with the host 'cc'. "
                + "The binary will require the build host's glibc version -- install zig for a "
                + "portable old-glibc binary.");
        return "cc";
    }

    /// A CMake toolchain file that points the compiler and pkg-config at a
    /// target sysroot, so the cairo/pango/drm the embedded build links are the
    /// board's and not the build host's.
    private File writeSysrootToolchain(String sysroot, String arch) {
        String n = normalizeArch(arch);
        String multiarch = ARCH_ARM64.equals(n) ? "aarch64-linux-gnu"
                : ARCH_ARMV7.equals(n) ? "arm-linux-gnueabihf"
                : ARCH_RISCV64.equals(n) ? "riscv64-linux-gnu" : "x86_64-linux-gnu";
        File file = new File(getBuildDirectory(), "sysroot-toolchain.cmake");
        String root = sysroot.replace("\\", "/");
        StringBuilder sb = new StringBuilder();
        sb.append("set(CMAKE_SYSTEM_NAME Linux)\n");
        sb.append("set(CMAKE_SYSROOT \"").append(root).append("\")\n");
        sb.append("set(CMAKE_FIND_ROOT_PATH \"").append(root).append("\")\n");
        sb.append("set(CMAKE_FIND_ROOT_PATH_MODE_PROGRAM NEVER)\n");
        sb.append("set(CMAKE_FIND_ROOT_PATH_MODE_LIBRARY ONLY)\n");
        sb.append("set(CMAKE_FIND_ROOT_PATH_MODE_INCLUDE ONLY)\n");
        sb.append("set(ENV{PKG_CONFIG_SYSROOT_DIR} \"").append(root).append("\")\n");
        sb.append("set(ENV{PKG_CONFIG_LIBDIR} \"").append(root).append("/usr/lib/pkgconfig:")
                .append(root).append("/usr/share/pkgconfig:")
                .append(root).append("/usr/lib/").append(multiarch).append("/pkgconfig\")\n");
        try (OutputStream out = new FileOutputStream(file)) {
            out.write(sb.toString().getBytes(StandardCharsets.UTF_8));
        } catch (IOException ex) {
            throw new BuildException("Failed to write the sysroot toolchain file", ex);
        }
        return file;
    }

    /**
     * Writes an executable wrapper script that invokes {@code zig cc -target
     * <triple>} for the selected arch/libc, so CMake can treat it as a single C
     * compiler. {@code zig} is a self-contained toolchain shipping glibc (every
     * version) and musl, which is the simplest way to pin an old glibc -- or emit a
     * musl binary -- from any host.
     */
    private File writeZigCcWrapper(String arch, boolean musl) {
        String zig = System.getenv("CN1_ZIG");
        if (zig == null || zig.isEmpty()) {
            zig = "zig";
        }
        String triple = targetTriple(arch, musl);
        File wrapper = new File(getBuildDirectory(), "zig-cc-" + normalizeArch(arch) + (musl ? "-musl" : ""));
        try {
            StringBuilder sh = new StringBuilder();
            sh.append("#!/bin/sh\n");
            sh.append("exec \"").append(zig).append("\" cc -target ").append(triple);
            if (!musl) {
                // Old glibc on a modern host: declare BSD funcs (usleep) WITHOUT
                // enabling C23 (which redirects strtol -> __isoc23_strtol, a 2.38
                // symbol the shim covers), silence the benign __GLIBC_MINOR__
                // redefinition, and add the host's GTK lib dirs (zig does not search
                // system paths). The arch dir is resolved at run time so the same
                // wrapper works native or cross.
                sh.append(" -D_DEFAULT_SOURCE -Wno-macro-redefined");
                sh.append(" -L/usr/lib/$(uname -m)-linux-gnu -L/usr/lib64 -L/lib/$(uname -m)-linux-gnu");
            }
            sh.append(" \"$@\"\n");
            try (OutputStream out = new FileOutputStream(wrapper)) {
                out.write(sh.toString().getBytes(StandardCharsets.UTF_8));
            }
            wrapper.setExecutable(true);
        } catch (Exception ex) {
            throw new BuildException("Failed to write the zig cc wrapper", ex);
        }
        return wrapper;
    }

    /**
     * Scans the app classes for native interfaces and generates the binding +
     * bootstrap stubs into a temp source tree, then compiles them into
     * {@code classesDir} so the translator picks them up. Mirrors
     * {@link WindowsNativeBuilder} exactly except for the bootstrap event loop,
     * which calls {@code LinuxImplementation.runMainEventLoop()}.
     */
    private void generateNativeInterfaceAndBootstrapStubs(BuildRequest request, File classesDir, File portClasses)
            throws Exception {
        File stubSource = new File(getBuildDirectory(), "stub");
        stubSource.mkdirs();

        ClassLoader scanLoader = new URLClassLoader(
                new URL[]{ classesDir.toURI().toURL(), portClasses.toURI().toURL() },
                getClass().getClassLoader());
        String registerNatives = registerNativeImplementationsAndCreateStubs(scanLoader, stubSource, classesDir);

        Class[] natives = getNativeInterfaces();
        if (natives != null) {
            for (Class currentNative : natives) {
                writeNativeImplCodenameOne(stubSource, currentNative);
            }
        }

        writeBootstrapStub(request, classesDir, stubSource, registerNatives, usesDatabase);

        String javacPath = System.getProperty("java.home") + "/../bin/javac";
        if (!new File(javacPath).exists()) {
            javacPath = System.getProperty("java.home") + "/bin/javac";
        }
        if (!new File(javacPath).exists()) {
            javacPath = "javac";
        }
        String[] st = stubCompileSourceTarget(javacPath);
        // App classes + Linux port classes + every JAR on this plugin's
        // own classloader (which includes codenameone-core via the
        // plugin's pom). System.getProperty("java.class.path") sees only
        // Maven's launcher jar -- not the plugin's resolved deps. See
        // WindowsNativeBuilder#buildStubCompileClasspath for the same
        // pattern.
        String cp = buildStubCompileClasspath(classesDir, portClasses);
        if (!execWithFiles(stubSource, stubSource, ".java", javacPath, "-source", st[0], "-target", st[1],
                "-classpath", cp, "-d", classesDir.getAbsolutePath())) {
            throw new BuildException("Failed to compile the generated native interface / bootstrap stubs");
        }
    }

    /**
     * Writes {@code XxxImplCodenameOne}: a class with one {@code native} method per
     * interface method. PeerComponent returns/params are bridged as a {@code long}
     * (the native handle the {@code XxxStub} wraps). The translator emits the
     * matching C functions which the app's {@code nativeSources} define.
     */
    private void writeNativeImplCodenameOne(File stubSource, Class currentNative) throws Exception {
        File folder = new File(stubSource, currentNative.getPackage().getName().replace('.', File.separatorChar));
        folder.mkdirs();
        String simple = currentNative.getSimpleName();
        StringBuilder src = new StringBuilder();
        src.append("package ").append(currentNative.getPackage().getName()).append(";\n\n");
        src.append("public class ").append(simple).append("ImplCodenameOne {\n");
        for (Method m : currentNative.getMethods()) {
            String name = m.getName();
            if (name.equals("hashCode") || name.equals("equals") || name.equals("toString")) {
                continue;
            }
            Class returnType = m.getReturnType();
            src.append("    public native ").append(nativeTypeName(returnType)).append(' ').append(name).append('(');
            Class[] params = m.getParameterTypes();
            for (int i = 0; i < params.length; i++) {
                if (i > 0) {
                    src.append(", ");
                }
                src.append(nativeTypeName(params[i])).append(" param").append(i);
            }
            src.append(");\n");
        }
        src.append("}\n");
        try (OutputStream out = new FileOutputStream(new File(folder, simple + "ImplCodenameOne.java"))) {
            out.write(src.toString().getBytes(StandardCharsets.UTF_8));
        }
    }

    /**
     * The Java type used in the generated native method signature for a given
     * interface type. PeerComponent is bridged as a {@code long} handle; every
     * other type maps to its canonical name.
     */
    private static String nativeTypeName(Class<?> type) {
        if (type.getName().equals("com.codename1.ui.PeerComponent")) {
            return "long";
        }
        return type.getCanonicalName();
    }

    /**
     * Writes {@code <MainClass>Stub.java} -- the executable entry point. Its
     * {@code main()} registers the native implementations and boots the Lifecycle
     * app windowed. The clean target auto-selects this as the C {@code main}
     * because it is the only class carrying a {@code main(String[])} method.
     */
    private void writeBootstrapStub(BuildRequest request, File classesDir, File stubSource, String registerNatives,
            boolean usesDatabase)
            throws Exception {
        String pkg = request.getPackageName();
        String main = request.getMainClass();
        File pkgDir = new File(stubSource, pkg.replace('.', File.separatorChar));
        pkgDir.mkdirs();

        String svgInstall = "";
        if (new File(classesDir, "com/codename1/generated/svg/SVGRegistry.class").isFile()) {
            svgInstall = "        try { com.codename1.generated.svg.SVGRegistry.installGlobal(); }"
                    + " catch (Throwable __svg) { __svg.printStackTrace(); }\n";
        }

        StringBuilder src = new StringBuilder();
        src.append("package ").append(pkg).append(";\n\n");
        src.append("import com.codename1.system.NativeLookup;\n");
        src.append("import com.codename1.ui.Display;\n\n");
        src.append("public final class ").append(main).append("Stub {\n");
        src.append("    private ").append(main).append("Stub() { }\n\n");
        src.append("    public static void main(String[] argv) {\n");
        src.append(registerNatives);
        src.append("        final ").append(main).append(" app = new ").append(main).append("();\n");
        // The generated @Route dispatcher and annotation-framework bootstraps, before
        // Display.init as the iOS and Android stubs install them. This stub used to
        // install neither, so @Route, @Mapped, the generated REST/gRPC/GraphQL
        // clients and @OpenTelemetry all compiled here and did nothing at run time.
        src.append(routeDispatcherInstallSource(classesDir, "        "));
        src.append(annotationFrameworksInstallSource(classesDir, "        "));
        // desktop.width/height: before init, which creates the window. See
        // Executor.desktopWindowSizeStubCall.
        src.append(desktopWindowSizeStubCall(request, "com.codename1.impl.linux.LinuxImplementation"));
        src.append("        Display.init(null);\n");
        // The application's identity, which nothing else gives this platform. The stub passes
        // null to Display.init, so the implementation never derives a package from an object, and
        // without this the port has only the display name to key the per-application directory on
        // -- which is not unique between applications, and was absent in these builds anyway, so
        // every native desktop application shared one home directory and one set of databases.
        src.append("        Display.getInstance().setProperty(\"package_name\", \"")
                .append(request.getPackageName()).append("\");\n");
        // Stamp the hardening metadata so Hardening.isHardened() and crash reports carry the
        // mapping id / level on this port too (parity with iOS and Android).
        src.append(hardeningRuntimeProperties(request));
        // The commerce switch, endpoint and signing key, which CommerceManager reads through
        // Display.getProperty and nothing else puts there.
        src.append(CommerceBuildHints.stubProperties(request));
        // Hints the application lists in appProperties (AppPropertyHints).
        src.append(AppPropertyHints.stubProperties(request));
        // And the database compatibility switch, before the lifecycle below starts, so it is in
        // force by the time anything opens a database.
        src.append(databaseLegacyStubProperty(request, usesDatabase));
        src.append(modernDefaultsStubProperty(request));
        // And the desktop title-bar mode, so a project that set desktop.titleBar actually gets
        // it. Without this line the hint never reaches the port and the theme constant decides
        // alone -- which on Adwaita means "custom", so an app that asked for "native" kept its
        // Toolbar. See Executor.desktopTitleBarStubProperty.
        src.append(desktopTitleBarStubProperty(request));
        src.append(svgInstall);
        src.append("        Display.getInstance().callSerially(new Runnable() {\n");
        src.append("            public void run() {\n");
        src.append("                app.init(app);\n");
        src.append("                app.start();\n");
        src.append("            }\n");
        src.append("        });\n");
        src.append("        com.codename1.impl.linux.LinuxImplementation.runMainEventLoop();\n");
        src.append("    }\n");
        src.append("}\n");
        try (OutputStream out = new FileOutputStream(new File(pkgDir, main + "Stub.java"))) {
            out.write(src.toString().getBytes(StandardCharsets.UTF_8));
        }
    }

    /**
     * Picks a {@code -source}/{@code -target} pair the running javac accepts for the
     * generated stubs (JDK 9+ dropped 1.6; fall back to 8). Mirrors the Windows builder.
     */
    private String[] stubCompileSourceTarget(String javacPath) {
        int major = -1;
        try {
            String versionOutput = execString(getBuildDirectory(), javacPath, "-version");
            if (versionOutput != null && versionOutput.trim().length() > 0) {
                String[] parts = versionOutput.trim().split("\\s+");
                major = majorJavaVersion(parts[parts.length - 1]);
            }
        } catch (Exception ex) {
            debug("Failed to resolve javac version for Linux stub compile: " + ex.getMessage());
        }
        if (major < 0) {
            major = majorJavaVersion(System.getProperty("java.version"));
        }
        if (major >= 9) {
            return new String[]{"8", "8"};
        }
        return new String[]{"1.6", "1.6"};
    }

    /** Parses a Java version string ("1.8.0_292", "17.0.1", "21") to its feature number, or -1. */
    private static int majorJavaVersion(String version) {
        if (version == null) {
            return -1;
        }
        String v = version.trim();
        if (v.startsWith("1.")) {
            v = v.substring(2);
        }
        int dot = v.indexOf('.');
        if (dot >= 0) {
            v = v.substring(0, dot);
        }
        int us = v.indexOf('_');
        if (us >= 0) {
            v = v.substring(0, us);
        }
        try {
            return Integer.parseInt(v);
        } catch (NumberFormatException ex) {
            return -1;
        }
    }

    private void extractJarResource(String resource, File destDir) throws Exception {
        InputStream is = getResourceAsStream(resource);
        if (is == null) {
            throw new BuildException("Required bundled resource missing: " + resource);
        }
        java.util.zip.ZipInputStream zis = new java.util.zip.ZipInputStream(is);
        try {
            java.util.zip.ZipEntry entry;
            byte[] buf = new byte[8192];
            String destCanon = destDir.getCanonicalPath() + File.separator;
            while ((entry = zis.getNextEntry()) != null) {
                File out = new File(destDir, entry.getName());
                // Guard against Zip Slip: reject entries that escape destDir via
                // '..' or absolute paths.
                if (!out.getCanonicalPath().startsWith(destCanon)) {
                    throw new BuildException("Refusing to extract entry outside the target directory (zip slip): "
                            + entry.getName());
                }
                if (entry.isDirectory()) {
                    out.mkdirs();
                    continue;
                }
                out.getParentFile().mkdirs();
                java.io.FileOutputStream fos = new java.io.FileOutputStream(out);
                try {
                    int n;
                    while ((n = zis.read(buf)) != -1) {
                        fos.write(buf, 0, n);
                    }
                } finally {
                    fos.close();
                }
            }
        } finally {
            zis.close();
        }
    }

    private static String join(String sep, File... files) {
        StringBuilder sb = new StringBuilder();
        for (File f : files) {
            if (sb.length() > 0) {
                sb.append(sep);
            }
            sb.append(f.getAbsolutePath());
        }
        return sb.toString();
    }

    /**
     * Build the classpath used to compile the generated stub .java files.
     * Includes the app classes, the Linux port classes, and every JAR on
     * this maven plugin's own classloader -- the latter is how
     * codenameone-core (which provides the abstract
     * com.codename1.impl.CodenameOneImplementation base class) lands on cp.
     * Mirrors WindowsNativeBuilder#buildStubCompileClasspath.
     */
    private String buildStubCompileClasspath(File classesDir, File portClasses) {
        StringBuilder cp = new StringBuilder();
        cp.append(classesDir.getAbsolutePath())
          .append(File.pathSeparator)
          .append(portClasses.getAbsolutePath());
        ClassLoader cl = getClass().getClassLoader();
        java.util.LinkedHashSet<String> seen = new java.util.LinkedHashSet<>();
        while (cl != null) {
            if (cl instanceof java.net.URLClassLoader) {
                for (java.net.URL u : ((java.net.URLClassLoader) cl).getURLs()) {
                    if ("file".equalsIgnoreCase(u.getProtocol())) {
                        try {
                            seen.add(new File(u.toURI()).getAbsolutePath());
                        } catch (Throwable ignored) {
                            /* malformed URL -- skip */
                        }
                    }
                }
            }
            cl = cl.getParent();
        }
        for (String p : seen) {
            cp.append(File.pathSeparator).append(p);
        }
        return cp.toString();
    }
}
