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
package com.codename1.tools.translator;

import org.junit.jupiter.api.Test;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Native Linux (GTK3/Cairo) counterpart of the Windows cases in
 * {@link CleanTargetIntegrationTest}. Builds the real hellocodenameone screenshot
 * suite through the native Linux port -- translate the app + Kotlin stdlib + core
 * + the Linux port + JavaAPI with the {@code linux} app type, then native
 * CMake/Ninja-build the ELF -- and runs it headless (under Xvfb in CI) capturing
 * the suite over the cn1ss WebSocket. Unlike Windows the build host is the run
 * host, so there is no cross-compile: one Linux runner builds and runs.
 *
 * <p>All cases are gated on a Linux host and on the framework + suite having been
 * built (the CI job installs core + the Linux port + hellocodenameone-common
 * first); they no-op (assumeTrue) elsewhere.</p>
 */
class CleanTargetLinuxIntegrationTest {

    /** Launcher main that drives the hellocodenameone Cn1ssDeviceRunner suite on the Linux port. */
    static String linuxHelloLauncherSource() {
        return "import com.codename1.ui.Display;\n" +
                "import com.codename1.testing.TestReporting;\n" +
                "import com.codenameone.examples.hellocodenameone.tests.Cn1ssDeviceRunner;\n" +
                "import com.codenameone.examples.hellocodenameone.tests.Cn1ssDeviceRunnerReporter;\n" +
                "public class LinuxHelloMain {\n" +
                "    public static void main(String[] args) {\n" +
                "        Display.init(null);\n" +
                // The suite builds its own launcher instead of the port's generated stub, so NONE
                // of the properties that stub sets are present here -- including desktop.titleBar,
                // which hellocodenameone's codenameone_settings.properties sets to "native" and
                // which Executor.desktopTitleBarStubProperty emits for a real build. Without it
                // this suite renders chrome no shipped app has: the port resolves "toolbar",
                // keeps the legacy title area, and every golden records a title strip that a
                // built application does not draw.
                //
                // Immediately after Display.init and before anything else, which is exactly
                // where the generated stub puts package_name, the hardening properties and the
                // database switch. Nothing goes before Display.init.
                "        Display.getInstance().setProperty(\"desktop.titleBar\", \"native\");\n" +
                // Force kotlin.Unit into the translation set (reached only via lambda
                // return types otherwise), exactly as the Windows launcher does.
                "        if (kotlin.Unit.INSTANCE == null) { return; }\n" +
                // Install the transcoded SVG/Lottie registry before the first theme so
                // url(*.svg) backgrounds resolve, then load the app theme.
                "        try { com.codename1.generated.svg.SVGRegistry.installGlobal(); } catch (Throwable __svg) { __svg.printStackTrace(); }\n" +
                // The generated annotation bootstraps (the typed REST client and the rest),
                // as a real build's stub instantiates them; see annotationBootstrapLines.
                CleanTargetIntegrationTest.annotationBootstrapLines(
                        CleanTargetIntegrationTest.helloCommonClasses()) +
                "        com.codename1.ui.plaf.UIManager.initFirstTheme(\"/theme\");\n" +
                // When the suite is done the process ends the way an application that quits
                // ends: System.exit from the event dispatch thread, while this main thread is
                // still pumping GTK. The harness requires status 0. Nothing else in CI exits a
                // Linux application that way, and a race between exit's teardown and the pump
                // crashed every such app after its last frame, unseen. The exit is queued from
                // testExecutionFinished, which finishSuite calls once the last test has
                // completed: runSuite only schedules the first test and returns, and the suite
                // advances through EDT callbacks and timers, so an exit queued when runSuite
                // returned would end the process with the tests still running.
                "        TestReporting.setInstance(new Cn1ssDeviceRunnerReporter() {\n" +
                "            public void testExecutionFinished(String suiteName) {\n" +
                "                try {\n" +
                "                    super.testExecutionFinished(suiteName);\n" +
                "                } finally {\n" +
                "                    com.codename1.ui.CN.callSerially(new Runnable() {\n" +
                "                        public void run() { System.exit(0); }\n" +
                "                    });\n" +
                "                }\n" +
                "            }\n" +
                "        });\n" +
                "        Cn1ssDeviceRunner.addTest(new com.codenameone.examples.hellocodenameone.tests.KotlinUiTest());\n" +
                // The main thread owns the GTK pump (runMainEventLoop), which wakes the EDT to
                // lay out, paint and emit each screenshot over the cn1ss WebSocket.
                "        new Thread(new Runnable() {\n" +
                "            public void run() { new Cn1ssDeviceRunner().runSuite(); }\n" +
                "        }, \"CN1SS-Runner\").start();\n" +
                "        com.codename1.impl.linux.LinuxImplementation.runMainEventLoop();\n" +
                "    }\n" +
                "}\n";
    }

    /**
     * An interactive windowed feature-test demo launcher. Unlike the headless
     * suite, this opens a real window exercising the native-peer / dlopen'd
     * features that are hard to test automatically: single-line + multi-line text
     * editing (GtkEntry/GtkTextView), the WebKit browser, GStreamer media playback
     * + audio recording, and camera capture. Each risky action is wrapped so a
     * missing device/lib degrades to an on-screen message instead of a crash.
     */
    static String linuxDemoLauncherSource() {
        return "import com.codename1.ui.*;\n" +
                "import com.codename1.ui.events.*;\n" +
                "import com.codename1.ui.layouts.*;\n" +
                "import com.codename1.ui.plaf.UIManager;\n" +
                "import com.codename1.components.SpanLabel;\n" +
                "import com.codename1.media.Media;\n" +
                "import com.codename1.media.MediaManager;\n" +
                "import com.codename1.capture.Capture;\n" +
                "import com.codename1.impl.linux.LinuxImplementation;\n" +
                "public class LinuxHelloMain {\n" +
                "  static Form home;\n" +
                "  public static void main(String[] args) {\n" +
                "    Display.init(null);\n" +
                "    Display.getInstance().callSerially(new Runnable(){ public void run(){ build(); } });\n" +
                "    LinuxImplementation.runMainEventLoop();\n" +
                "  }\n" +
                "  static void toast(String s){ try { Dialog.show(\"Result\", s, \"OK\", null); } catch(Throwable t){ t.printStackTrace(); } }\n" +
                "  static void build(){\n" +
                "    home = new Form(\"Codename One - Linux Feature Test\", BoxLayout.y());\n" +
                "    home.add(new SpanLabel(\"Native GTK3/Cairo build. Each button exercises a native-peer / dlopen'd feature.\"));\n" +
                "    home.add(new Label(\"Single-line text (GtkEntry):\"));\n" +
                "    home.add(new TextField(\"edit me\"));\n" +
                "    home.add(new Label(\"Multi-line text (GtkTextView):\"));\n" +
                "    home.add(new TextArea(\"multiple\\nlines\\nof editable\\ntext\", 4, 30));\n" +
                "    Button browser = new Button(\"Open browser (WebKit)\");\n" +
                "    browser.addActionListener(new ActionListener(){ public void actionPerformed(ActionEvent e){\n" +
                "      try {\n" +
                "        Form bf = new Form(\"Browser\", new BorderLayout());\n" +
                "        Button back = new Button(\"< Back\");\n" +
                "        back.addActionListener(new ActionListener(){ public void actionPerformed(ActionEvent ev){ home.showBack(); } });\n" +
                "        bf.add(BorderLayout.NORTH, back);\n" +
                "        BrowserComponent bc = new BrowserComponent();\n" +
                "        bc.setURL(\"https://www.codenameone.com\");\n" +
                "        bf.add(BorderLayout.CENTER, bc);\n" +
                "        bf.show();\n" +
                "      } catch(Throwable t){ toast(\"Browser unavailable: \" + t); }\n" +
                "    } });\n" +
                "    home.add(browser);\n" +
                "    Button play = new Button(\"Play audio (GStreamer)\");\n" +
                "    play.addActionListener(new ActionListener(){ public void actionPerformed(ActionEvent e){\n" +
                "      try {\n" +
                "        Media m = MediaManager.createMedia(\"https://www.codenameone.com/img/audio/test.mp3\", false);\n" +
                "        if (m == null) { toast(\"Media playback unavailable: GStreamer not installed\"); return; }\n" +
                "        m.play();\n" +
                "        toast(\"Playing (duration \" + m.getDuration() + \"ms)\");\n" +
                "      } catch(Throwable t){ toast(\"Media playback unavailable: \" + t); }\n" +
                "    } });\n" +
                "    home.add(play);\n" +
                "    Button rec = new Button(\"Record audio (GStreamer)\");\n" +
                "    rec.addActionListener(new ActionListener(){ public void actionPerformed(ActionEvent e){\n" +
                "      try {\n" +
                "        String p = Capture.captureAudio();\n" +
                "        if (p == null) { toast(\"Recording cancelled\"); return; }\n" +
                "        Media pb = MediaManager.createMedia(p, false);\n" +
                "        if (pb != null) { pb.play(); toast(\"Recorded + playing back (\" + pb.getDuration() + \"ms): \" + p); }\n" +
                "        else { toast(\"Recorded to: \" + p); }\n" +
                "      } catch(Throwable t){ toast(\"Audio recording unavailable: \" + t); }\n" +
                "    } });\n" +
                "    home.add(rec);\n" +
                "    Button cam = new Button(\"Capture photo (camera)\");\n" +
                "    cam.addActionListener(new ActionListener(){ public void actionPerformed(ActionEvent e){\n" +
                "      try { String p = Capture.capturePhoto(); toast(p == null ? \"Capture cancelled\" : (\"Captured: \" + p)); }\n" +
                "      catch(Throwable t){ toast(\"Camera unavailable: \" + t); }\n" +
                "    } });\n" +
                "    home.add(cam);\n" +
                "    home.show();\n" +
                "  }\n" +
                "}\n";
    }

    /**
     * Translates the real hellocodenameone screenshot suite (app + Kotlin stdlib +
     * core + the Linux port + JavaAPI + the port's nativeSources) into a CMake dist
     * with the {@code linux} app type and returns the dist root. Pure Java
     * translation (no native toolchain), the Linux analog of
     * {@code translateHelloSuiteDist}.
     */
    static Path translateHelloSuiteDistLinux() throws Exception {
        return translateHelloSuiteDistLinux(linuxHelloLauncherSource());
    }

    /** As above but with a caller-supplied {@code LinuxHelloMain} launcher source. */
    static Path translateHelloSuiteDistLinux(String launcherSource) throws Exception {
        Path coreClasses = Paths.get("..", "..", "maven", "core", "target", "classes").normalize().toAbsolutePath();
        Path portClasses = Paths.get("..", "..", "maven", "linux", "target", "classes").normalize().toAbsolutePath();
        Path commonClasses = Paths.get("..", "..", "scripts", "hellocodenameone", "common", "target", "classes")
                .normalize().toAbsolutePath();
        Path libraryClasses = CleanTargetIntegrationTest.helloSuiteLibraryClasses();
        org.junit.jupiter.api.Assumptions.assumeTrue(Files.exists(coreClasses.resolve("com/codename1/ui/Form.class")),
                "codenameone-core must be built (maven/core/target/classes)");
        org.junit.jupiter.api.Assumptions.assumeTrue(Files.exists(portClasses.resolve("com/codename1/impl/linux/LinuxImplementation.class")),
                "LinuxPort must be built (maven/linux/target/classes)");
        org.junit.jupiter.api.Assumptions.assumeTrue(
                Files.exists(commonClasses.resolve("com/codenameone/examples/hellocodenameone/tests/Cn1ssDeviceRunner.class")),
                "hellocodenameone-common must be built (scripts/hellocodenameone/common/target/classes)");

        List<CompilerHelper.CompilerConfig> configs = new ArrayList<>();
        for (String v : new String[] { "17", "21", "25", "11", "1.8" }) {
            configs.addAll(CompilerHelper.getAvailableCompilers(v));
        }
        org.junit.jupiter.api.Assumptions.assumeFalse(configs.isEmpty(), "No JDK available to translate with");
        CompilerHelper.CompilerConfig config = configs.get(0);

        // Kotlin's runtime comes with the application's other libraries, in
        // libraryClasses (translation-libs), at the version it was compiled against.

        Parser.cleanup();
        Path sourceDir = Files.createTempDirectory("linuxhello-sources");
        Path classesDir = Files.createTempDirectory("linuxhello-classes");
        Path javaApiDir = Files.createTempDirectory("linuxhello-japi");
        Files.write(sourceDir.resolve("LinuxHelloMain.java"), launcherSource.getBytes(StandardCharsets.UTF_8));

        CompilerHelper.compileJavaAPI(javaApiDir, config);
        String cp = coreClasses + java.io.File.pathSeparator + portClasses
                + java.io.File.pathSeparator + commonClasses
                + java.io.File.pathSeparator + libraryClasses;
        List<String> appCompile = new ArrayList<>(Arrays.asList(
                "-encoding", "UTF-8",
                "-source", config.targetVersion, "-target", config.targetVersion,
                "-classpath", cp, "-d", classesDir.toString(),
                sourceDir.resolve("LinuxHelloMain.java").toString()));
        assertEquals(0, CompilerHelper.compile(config.jdkHome, appCompile),
                "LinuxHelloMain should compile:\n" + CompilerHelper.getLastErrorLog());

        Path nativeDir = Paths.get("..", "..", "Ports", "LinuxPort", "nativeSources").normalize().toAbsolutePath();
        Path nativeStage = Files.createTempDirectory("linuxhello-native");
        try (java.util.stream.Stream<Path> s = Files.list(nativeDir)) {
            for (Path p : (Iterable<Path>) s::iterator) {
                if (Files.isRegularFile(p)) {
                    Files.copy(p, nativeStage.resolve(p.getFileName().toString()), StandardCopyOption.REPLACE_EXISTING);
                }
            }
        }

        // Stage the bundled material icon font as a classpath resource so it is
        // .incbin'd into the ELF and loadTrueTypeFontFromMemory (FontConfig) can
        // resolve its family -- the icon glyphs (checkbox/radio/FAB) render.
        Path resStage = Files.createTempDirectory("linuxhello-res");
        Path font = Paths.get("..", "..", "CodenameOne", "src", "material-design-font.ttf").normalize().toAbsolutePath();
        if (Files.exists(font)) {
            Files.copy(font, resStage.resolve("material-design-font.ttf"), StandardCopyOption.REPLACE_EXISTING);
        }

        Path outputDir = Files.createTempDirectory("linuxhello-out");
        String sources = classesDir + ";" + commonClasses + ";" + coreClasses + ";"
                + portClasses + ";" + javaApiDir + ";" + nativeStage + ";" + libraryClasses + ";" + resStage;
        CleanTargetIntegrationTest.runTranslatorMultiSource(sources, outputDir, "LinuxHelloMain", "linux");

        Path cmakeRoot = outputDir.resolve("dist");
        assertTrue(Files.exists(cmakeRoot.resolve("CMakeLists.txt")), "translator should emit a CMake project");
        return cmakeRoot;
    }

    /**
     * Translates + native-builds the hellocodenameone suite ELF with CMake/Ninja
     * (the C compiler the runner provides; {@code cc} by default). Returns the ELF.
     */
    static Path buildHelloCodenameOneElf() throws Exception {
        return buildHelloCodenameOneElf(linuxHelloLauncherSource());
    }

    /** As above but for a caller-supplied launcher (e.g. the interactive demo). */
    static Path buildHelloCodenameOneElf(String launcherSource) throws Exception {
        Path cmakeRoot = translateHelloSuiteDistLinux(launcherSource);
        Path buildDir = cmakeRoot.resolve("build");
        Files.createDirectories(buildDir);
        String cc = System.getenv().getOrDefault("CN1_CC", "cc");
        // Drive both C and the .incbin ASM unit through the same compiler so a zig
        // cc wrapper (used for the portable old-glibc build) links the whole binary.
        List<String> configure = new ArrayList<>(Arrays.asList(
                "cmake", "-S", cmakeRoot.toString(), "-B", buildDir.toString(),
                "-DCMAKE_BUILD_TYPE=Release", "-G", "Ninja",
                "-DCMAKE_C_COMPILER=" + cc, "-DCMAKE_ASM_COMPILER=" + cc));
        // Full DWARF into the <exe>.debug companion when CI asks for it. The generated
        // project defaults to -g1, which is lines and function names and nothing about
        // variables or types -- so a post-mortem of a crash from this suite answers
        // "No locals" for every frame and the core cannot be decoded past the backtrace.
        // That is what left an intermittent SIGSEGV here undiagnosed across four
        // occurrences. The binary stays stripped either way; only the companion grows.
        if (Boolean.parseBoolean(System.getenv("CN1_LINUX_FULL_DEBUG"))) {
            configure.add("-DCN1_DEBUG_INFO_LEVEL=3");
        }
        // No ThinLTO: this suite checks behaviour, and with ThinLTO every byte of
        // code is generated inside the single link step. Its link alone took 76
        // minutes of an arm64 run, and x64 runners were lost inside it. Speed is
        // the performance gate's to measure, which builds its own binaries.
        configure.add("-DCN1_THIN_LTO=OFF");
        // Diagnostic defines, e.g. CN1_GC_VERIFY for the collector's heap-integrity
        // checker. Unset it and the build is exactly what it was.
        String extraDefines = System.getenv("CN1_LINUX_EXTRA_DEFINES");
        if (extraDefines != null && !extraDefines.trim().isEmpty()) {
            configure.add("-DCN1_EXTRA_DEFINES=" + extraDefines.trim());
        }
        // Printed so a diagnostic build proves itself from the job log. A define
        // that silently fails to reach the compiler leaves a clean-looking run that
        // measured nothing, which is worse than no diagnostic at all.
        System.out.println("CN1SS:HARNESS: cmake configure: " + String.join(" ", configure));
        CleanTargetIntegrationTest.runCommand(configure, cmakeRoot);
        CleanTargetIntegrationTest.runCmakeBuild(buildDir, cmakeRoot);
        Path elf = buildDir.resolve("LinuxHelloMain");
        assertTrue(Files.exists(elf), "native ELF should be produced: " + elf);
        return elf;
    }

    /**
     * First milestone: the full app + Kotlin stdlib + reachable component graph
     * translates and LINKS through the native Linux port (every native method it
     * reaches has a C implementation). Running the suite + capturing the
     * screenshots is the separate case below.
     */
    @Test
    void buildsHelloCodenameOneLinuxNative() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeTrue(CompilerHelper.isLinux(),
                "Native Linux build is Linux-only");
        Path elf = buildHelloCodenameOneElf();
        System.out.println("CN1_HELLO_ELF=" + elf.toAbsolutePath() + " (" + (Files.size(elf) / 1024) + "KB)");
        String out = System.getenv("CN1_LINUX_ELF_OUT");
        if (out != null && !out.trim().isEmpty()) {
            Path dest = Paths.get(out.trim());
            if (dest.getParent() != null) { Files.createDirectories(dest.getParent()); }
            Files.copy(elf, dest, StandardCopyOption.REPLACE_EXISTING);
            dest.toFile().setExecutable(true);
            System.out.println("Native Linux suite ELF copied to " + dest.toAbsolutePath());
        }
    }

    /**
     * Runs the suite ELF (built here, or {@code CN1_PREBUILT_EXE} when a job hands
     * over a prebuilt one) and captures every screenshot over the cn1ss WebSocket.
     * The ELF connects to ws://127.0.0.1:8765 (Cn1ssDeviceRunnerHelper default)
     * through the port's POSIX socket layer. CI runs this under Xvfb (the test
     * inherits DISPLAY).
     */
    @Test
    void capturesHelloSuiteOverWebSocketLinux() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeTrue(CompilerHelper.isLinux(),
                "Native Linux websocket capture is Linux-only");
        Path elf;
        String prebuilt = System.getenv("CN1_PREBUILT_EXE");
        if (prebuilt != null && !prebuilt.trim().isEmpty()) {
            elf = Paths.get(prebuilt.trim()).toAbsolutePath();
            org.junit.jupiter.api.Assumptions.assumeTrue(Files.exists(elf),
                    "CN1_PREBUILT_EXE does not exist: " + elf);
            elf.toFile().setExecutable(true);
            System.out.println("Running prebuilt suite ELF: " + elf);
        } else {
            elf = buildHelloCodenameOneElf();
        }

        // Start the CI test server: screenshots in over the websocket, REST out.
        List<CompilerHelper.CompilerConfig> configs = new ArrayList<>();
        for (String v : new String[] { "17", "21", "25", "11", "1.8" }) {
            configs.addAll(CompilerHelper.getAvailableCompilers(v));
        }
        CompilerHelper.CompilerConfig jdk = configs.get(0);
        int port = 8765;
        Path outDir = Files.createTempDirectory("cn1ss-linux-out");
        Process server = Cn1ssTestServer.processBuilder(jdk.jdkHome, port, outDir).start();
        Process app = null;
        try {
            final CountDownLatch ready = new CountDownLatch(1);
            final StringBuilder serverLog = new StringBuilder();
            Thread sreader = new Thread(() -> {
                try (BufferedReader r = new BufferedReader(new InputStreamReader(server.getInputStream(), StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = r.readLine()) != null) {
                        synchronized (serverLog) { serverLog.append(line).append('\n'); }
                        if (line.contains(Cn1ssTestServer.READY)) { ready.countDown(); }
                    }
                } catch (IOException ignore) {
                }
            });
            sreader.setDaemon(true);
            sreader.start();
            // With the server's own output when it does not: a build or start-up
            // failure in it otherwise read as a bare timeout.
            if (!ready.await(900, TimeUnit.SECONDS)) {
                String log;
                synchronized (serverLog) { log = serverLog.toString(); }
                org.junit.jupiter.api.Assertions.fail("cn1ss server should start listening; it printed:\n"
                        + (log.length() > 6000 ? log.substring(log.length() - 6000) : log));
            }

            ProcessBuilder appPb = new ProcessBuilder(elf.toAbsolutePath().toString());
            appPb.directory(elf.getParent().toFile());
            appPb.redirectErrorStream(true);
            app = appPb.start();
            final AtomicBoolean finished = new AtomicBoolean(false);
            // Set by the suite watchdog when a test blocks the event dispatch thread;
            // the run cannot progress past that point, so stop instead of waiting.
            final java.util.concurrent.atomic.AtomicReference<String> wedged = new java.util.concurrent.atomic.AtomicReference<>();
            // The last test the suite announced. The in-app watchdog names a wedging
            // test itself, but it cannot always get the message out: a test that blocks
            // the event dispatch thread in a tight loop also blocks the collector, so
            // the watchdog's own log call can be stuck waiting to allocate. Reading the
            // announcement from outside the process always works, and "stopped in X" is
            // the difference between a diagnosable failure and a silent one.
            final java.util.concurrent.atomic.AtomicReference<String> lastStarted = new java.util.concurrent.atomic.AtomicReference<>();
            // When the app last said anything at all. A stall is only diagnosable
            // from the state it stalls IN: by the time the 40-minute cap expires
            // the picture has settled and every thread looks idle. Sampling while
            // it is stuck is what distinguishes "waiting for a callback that never
            // came" from "still working".
            final java.util.concurrent.atomic.AtomicLong lastOutputAt =
                    new java.util.concurrent.atomic.AtomicLong(System.currentTimeMillis());
            final Process appF = app;
            Thread areader = new Thread(() -> {
                // Tee the app's merged stdout/stderr to CN1_APP_LOG_TEE when
                // set: when the suite wedges mid-run on CI this is the only
                // record of the exception/diagnostic output that preceded it.
                java.io.PrintWriter tee = null;
                try {
                    String teePath = System.getenv("CN1_APP_LOG_TEE");
                    if (teePath != null) {
                        java.io.File teeFile = new java.io.File(teePath);
                        if (teeFile.getParentFile() != null) {
                            teeFile.getParentFile().mkdirs();
                        }
                        tee = new java.io.PrintWriter(new java.io.FileWriter(teeFile, true), true);
                    }
                } catch (IOException ignore) {
                }
                try (BufferedReader r = new BufferedReader(new InputStreamReader(appF.getInputStream(), StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = r.readLine()) != null) {
                        if (tee != null) { tee.println(line); }
                        if (line.contains("CN1SS:SUITE:FINISHED")) { finished.set(true); }
                        if (line.contains("CN1SS:SUITE:WEDGED")) { wedged.set(line); }
                        lastOutputAt.set(System.currentTimeMillis());
                        int startedAt = line.indexOf("CN1SS:INFO:suite starting test=");
                        if (startedAt >= 0) {
                            lastStarted.set(line.substring(
                                    startedAt + "CN1SS:INFO:suite starting test=".length()).trim());
                        }
                    }
                } catch (IOException ignore) {
                }
            });
            areader.setDaemon(true);
            areader.start();

            // Finish once the bulk of screenshots have landed and none has arrived
            // for a stabilization window (the trailing non-rendering API tests burn
            // their per-test timeout after the last image). 40-minute hard cap.
            int minPngs = 100;
            // The stability window must outlast the suite's longest legitimate
            // no-new-screenshot stretch: the ~30 non-rendering API tests between
            // the last theme screenshot and DesktopMode produce no PNGs and ran
            // ~140s on the slow arm64 runner -- 150s left single-digit margin,
            // and any tail slowdown truncated the last three screenshot tests
            // (the suite was force-killed mid-run, gate rc=17). Healthy runs
            // never wait this out: SUITE:FINISHED breaks the loop first. Only a
            // genuinely wedged suite pays the longer window, bounded by the
            // 40-minute hard cap either way.
            long stableMs = 300_000L;
            long deadline = System.currentTimeMillis() + 40L * 60 * 1000;
            // Screenshot stabilization is a weak completion signal: DesktopMode,
            // the VideoIO grid, the VR scene and the 360 panorama all capture
            // AFTER the non-rendering API tail, so a slow tail trips the window
            // while real screenshot tests are still queued -- the suite is then
            // force-killed and every trailing test is reported as never run.
            // CN1_REQUIRE_SUITE (as on the Windows arm64 pipeline) demands the
            // suite's own completion marker instead.
            boolean requireSuite = Boolean.parseBoolean(System.getenv("CN1_REQUIRE_SUITE"));
            int pngs = 0, lastPngs = -1;
            int stallSamples = 0;
            long lastChange = System.currentTimeMillis();
            while (System.currentTimeMillis() < deadline) {
                if (finished.get()) { break; }
                if (wedged.get() != null) {
                    System.out.println("CN1SS:HARNESS: " + wedged.get());
                    break;
                }
                if (!app.isAlive()) {
                    // The launcher exits right after the suite finishes, so the process can
                    // be gone before the reader has handed over its last lines. Let the
                    // reader reach end of stream before calling this an early exit.
                    areader.join(10_000);
                    if (finished.get()) { break; }
                    // The suite intermittently DIES mid-run with no output (the
                    // tee cuts mid-line): surface the exit status -- 128+N means
                    // signal N (e.g. 139 = SIGSEGV) -- instead of burning the
                    // stabilization window waiting on a dead process.
                    System.out.println("CN1SS:HARNESS: suite process exited early, exitValue="
                            + app.exitValue() + " pngs=" + CleanTargetIntegrationTest.countPngFiles(outDir));
                    break;
                }
                pngs = CleanTargetIntegrationTest.countPngFiles(outDir);
                if (pngs != lastPngs) { lastPngs = pngs; lastChange = System.currentTimeMillis(); }
                long silentMs = System.currentTimeMillis() - lastOutputAt.get();
                if (silentMs >= STALL_SAMPLE_AFTER_MS && stallSamples < MAX_STALL_SAMPLES) {
                    stallSamples++;
                    System.out.println("CN1SS:HARNESS: no output for " + (silentMs / 1000)
                            + "s after " + lastStarted.get() + "; sampling thread stacks ("
                            + stallSamples + "/" + MAX_STALL_SAMPLES + ")");
                    dumpLiveThreadStacks();
                    // Re-arm so the next sample needs another quiet stretch rather
                    // than firing on every poll.
                    lastOutputAt.set(System.currentTimeMillis());
                }
                if (!requireSuite && pngs >= minPngs
                        && (System.currentTimeMillis() - lastChange) >= stableMs) { break; }
                Thread.sleep(3000);
            }
            pngs = CleanTargetIntegrationTest.countPngFiles(outDir);
            // A finished suite exits by itself (see linuxHelloLauncherSource); how it
            // exits is asserted below, after the capture is copied out.
            Integer exitStatus = null;
            if (finished.get() && app.waitFor(60, TimeUnit.SECONDS)) {
                exitStatus = app.exitValue();
                System.out.println("CN1SS:HARNESS: suite process exited with status " + exitStatus);
            }
            if (!finished.get() && app.isAlive()) {
                // The suite is still running and has stopped saying anything. The
                // post-mortem in the workflow only fires on a core file, so a HANG --
                // as opposed to the crash that comment describes -- has so far produced
                // no evidence at all. Attach to the live process and take every thread's
                // stack before killing it; that is the difference between knowing which
                // call is stuck and guessing at it.
                dumpLiveThreadStacks();
            }
            if (!finished.get()) {
                String stoppedIn = lastStarted.get();
                System.out.println("CN1SS:HARNESS: suite never emitted CN1SS:SUITE:FINISHED; pngs=" + pngs
                        + "; stopped in " + (stoppedIn == null ? "<no test announced>" : stoppedIn)
                        + " -- that test and every one after it is reported as never run.");
            }
            // Copy the capture out BEFORE asserting on it, for the same reason as
            // the Windows harness: these assertions fire precisely when the suite
            // came up short, and throwing first left whatever screenshots it did
            // manage stranded in the temporary directory. The partial capture is
            // what normalization reads to report which tests ran and which never
            // did, so losing it is how a failed run ends up with no report at all.
            String outEnv = System.getenv("CN1_SHOT_OUTPUT_DIR");
            if (outEnv != null) {
                Path dest = Paths.get(outEnv);
                Files.createDirectories(dest);
                try (java.util.stream.Stream<Path> s = Files.list(outDir)) {
                    for (Path p : (Iterable<Path>) s::iterator) {
                        if (p.getFileName().toString().endsWith(".png")) {
                            Files.copy(p, dest.resolve(p.getFileName().toString()), StandardCopyOption.REPLACE_EXISTING);
                        }
                    }
                }
            }

            assertTrue(wedged.get() == null,
                    "the suite stopped because a test blocked the event dispatch thread: "
                    + wedged.get());
            assertTrue(finished.get() || (!requireSuite && pngs >= minPngs),
                    "hello suite capture incomplete: pngs=" + pngs + " (need " + minPngs + ")"
                    + " suiteFinished=" + finished.get()
                    + " stoppedIn=" + (lastStarted.get() == null ? "<none>" : lastStarted.get())
                    + "\n" + serverLog);
            // 128+N is signal N: 139 is a SIGSEGV during exit's teardown, after the
            // last screenshot, which no screenshot comparison can see.
            if (finished.get()) {
                // The loop can end on the screenshot window just before the marker arrives;
                // the marker then lands while the capture is copied, after the wait above
                // was skipped. Take the status here too, or a clean exit reads as null.
                if (exitStatus == null && app.waitFor(60, TimeUnit.SECONDS)) {
                    exitStatus = app.exitValue();
                    System.out.println("CN1SS:HARNESS: suite process exited with status " + exitStatus);
                }
                assertEquals(Integer.valueOf(0), exitStatus,
                        "the suite finished but System.exit(0) from the EDT did not end the process"
                        + " with status 0 (null: still running 60 s later)");
            }

            System.out.println("CN1_HELLO_SUITE_PNGS=" + pngs);
        } finally {
            if (app != null) { app.destroyForcibly(); }
            server.destroy();
        }

        // Best-effort: also emit the interactive *feature-test demo* ELF -- a real
        // windowed app exercising the native-peer features (text editing, WebKit
        // browser, GStreamer media/recording, camera) -- by translating the demo
        // launcher and building it the same way (zig old-glibc via CN1_CC). A fresh
        // translation rather than a relink, since the demo introduces its own
        // classes. Runs only when CN1_LINUX_DEMO_OUT is set; wrapped so it can never
        // fail the suite test.
        String demoOut = System.getenv("CN1_LINUX_DEMO_OUT");
        if (demoOut != null && !demoOut.trim().isEmpty()
                && (prebuilt == null || prebuilt.trim().isEmpty())) {
            try {
                Path demoElf = buildHelloCodenameOneElf(linuxDemoLauncherSource());
                Path dest = Paths.get(demoOut.trim());
                if (dest.getParent() != null) { Files.createDirectories(dest.getParent()); }
                Files.copy(demoElf, dest, StandardCopyOption.REPLACE_EXISTING);
                dest.toFile().setExecutable(true);
                // Ship the split-out symbol companion next to it (Release builds
                // emit <exe>.debug via objcopy) so a crash address can be turned
                // back into a Java method/line with addr2line/gdb.
                Path demoDebug = Paths.get(demoElf.toString() + ".debug");
                if (Files.exists(demoDebug)) {
                    Files.copy(demoDebug, Paths.get(dest.toString() + ".debug"), StandardCopyOption.REPLACE_EXISTING);
                }
                System.out.println("CN1_LINUX_DEMO_ELF=" + dest.toAbsolutePath()
                        + " (" + (Files.size(dest) / 1024) + "KB)");
            } catch (Throwable t) {
                System.out.println("Interactive demo build failed (non-fatal): " + t);
            }
        }
    }

    /**
     * Rewrites the generated suite launcher ({@code LinuxHelloMain.c}) into a
     * windowed demo: instead of driving the cn1ss screenshot suite it builds and
     * shows a small Form (title + two labels + a button) and enters the GTK event
     * loop. Lets the same translated dist produce a self-contained binary one can
     * double-click on a Linux desktop. Mirrors the operand-stack / GC-root
     * discipline of the generated {@code main} so the new objects stay reachable.
     */
    static void spliceWindowedDemoLauncher(Path launcherC) throws IOException {
        String s = new String(Files.readAllBytes(launcherC), StandardCharsets.UTF_8);
        // 1) pull in the Form/Label/Button headers the demo body calls (otherwise
        //    __NEW_* is implicitly declared and its pointer return is truncated).
        String incAnchor = "#include \"com_codename1_ui_plaf_UIManager.h\"\n";
        if (s.contains(incAnchor) && !s.contains("com_codename1_ui_Form.h")) {
            s = s.replace(incAnchor, incAnchor
                    + "#include \"com_codename1_ui_Form.h\"\n"
                    + "#include \"com_codename1_ui_Label.h\"\n"
                    + "#include \"com_codename1_ui_Button.h\"\n");
        }
        // 2) replace the suite-construction body (the Reporter..Thread.start span)
        //    with a Form build+show; keep Display.init + theme above it and
        //    runMainEventLoop below it.
        int start = s.indexOf("__NEW_com_codenameone_examples_hellocodenameone_tests_Cn1ssDeviceRunnerReporter");
        int end = s.indexOf("com_codename1_impl_linux_LinuxImplementation_runMainEventLoop__");
        if (start < 0 || end < 0 || end < start) {
            throw new IOException("launcher anchors not found; cannot splice windowed demo");
        }
        start = s.lastIndexOf('\n', start) + 1;     // start of the Reporter line
        end = s.lastIndexOf('\n', end) + 1;         // start of the runMainEventLoop line
        String body =
            "    /* --- windowed demo: build & show a Form (replaces the cn1ss suite) --- */\n" +
            "    PUSH_POINTER(__NEW_com_codename1_ui_Form(threadStateData));\n" +
            "    BC_DUP();\n" +
            "    com_codename1_ui_Form___INIT____(threadStateData, SP[-1].data.o);     SP -= 1;\n" +
            "    virtual_com_codename1_ui_Form_setTitle___java_lang_String(threadStateData, SP[-1].data.o, newStringFromCString(threadStateData, \"Codename One - Native Linux (GTK3 / Cairo)\"));\n" +
            "    PUSH_POINTER(__NEW_com_codename1_ui_Label(threadStateData));\n" +
            "    BC_DUP();\n" +
            "    com_codename1_ui_Label___INIT_____java_lang_String(threadStateData, SP[-1].data.o, newStringFromCString(threadStateData, \"This window is a single, self-contained native ELF.\"));     SP -= 1;\n" +
            "    virtual_com_codename1_ui_Form_addComponent___com_codename1_ui_Component(threadStateData, SP[-2].data.o, SP[-1].data.o);     SP -= 1;\n" +
            "    PUSH_POINTER(__NEW_com_codename1_ui_Label(threadStateData));\n" +
            "    BC_DUP();\n" +
            "    com_codename1_ui_Label___INIT_____java_lang_String(threadStateData, SP[-1].data.o, newStringFromCString(threadStateData, \"2D rendered by Cairo, text by Pango, widgets by GTK3.\"));     SP -= 1;\n" +
            "    virtual_com_codename1_ui_Form_addComponent___com_codename1_ui_Component(threadStateData, SP[-2].data.o, SP[-1].data.o);     SP -= 1;\n" +
            "    PUSH_POINTER(__NEW_com_codename1_ui_Button(threadStateData));\n" +
            "    BC_DUP();\n" +
            "    com_codename1_ui_Button___INIT_____java_lang_String(threadStateData, SP[-1].data.o, newStringFromCString(threadStateData, \"It works!\"));     SP -= 1;\n" +
            "    virtual_com_codename1_ui_Form_addComponent___com_codename1_ui_Component(threadStateData, SP[-2].data.o, SP[-1].data.o);     SP -= 1;\n" +
            "    virtual_com_codename1_ui_Form_show__(threadStateData, SP[-1].data.o);     SP -= 1;\n";
        s = s.substring(0, start) + body + s.substring(end);
        Files.write(launcherC, s.getBytes(StandardCharsets.UTF_8));
    }
    /// How long the suite may say nothing before it is worth photographing, and
    /// how many photographs to take. Two minutes is far longer than the gap
    /// between any two tests in a healthy run, and a handful of samples spread
    /// across the stall shows whether it is stuck or merely crawling.
    private static final long STALL_SAMPLE_AFTER_MS = 120_000L;
    private static final int MAX_STALL_SAMPLES = 6;

    private static int runGdbAttach(java.io.File out, String pid, boolean viaSudo) throws Exception {
        java.util.List<String> cmd = new java.util.ArrayList<>();
        if (viaSudo) {
            cmd.add("sudo");
            cmd.add("-n");
        }
        cmd.add("gdb");
        cmd.add("-p");
        cmd.add(pid);
        cmd.add("-batch");
        cmd.add("-ex");
        cmd.add("set pagination off");
        cmd.add("-ex");
        cmd.add("thread apply all bt");
        Process gdb = new ProcessBuilder(cmd)
                .redirectErrorStream(true)
                .redirectOutput(ProcessBuilder.Redirect.appendTo(out))
                .start();
        return gdb.waitFor();
    }

    /// Dumps every thread's native stack from the still-running suite process.
    ///
    /// Best effort by design: gdb may be absent and ptrace may be restricted, and
    /// neither should turn a diagnostic into a second failure. Output goes next to
    /// the app log so it is uploaded with the screenshot artifact.
    private static void dumpLiveThreadStacks() {
        try {
            String teePath = System.getenv("CN1_APP_LOG_TEE");
            if (teePath == null) {
                return;
            }
            Process pgrep = new ProcessBuilder("pgrep", "-f", "LinuxHelloMain")
                    .redirectErrorStream(true).start();
            String pid;
            try (BufferedReader r = new BufferedReader(
                    new InputStreamReader(pgrep.getInputStream(), StandardCharsets.UTF_8))) {
                pid = r.readLine();
            }
            pgrep.waitFor();
            if (pid == null || pid.trim().isEmpty()) {
                return;
            }
            java.io.File out = new java.io.File(
                    new java.io.File(teePath).getParentFile(), "hang-stacks.txt");
            try (java.io.PrintWriter header = new java.io.PrintWriter(
                    new java.io.FileWriter(out, true), true)) {
                header.println("===== sample at " + new java.util.Date()
                        + " (pid " + pid.trim() + ") =====");
            }
            // Plain gdb first; if yama still refuses the attach, retry through sudo,
            // which the runner allows passwordless. Either way a refusal must not
            // become a second failure -- but it must not be SILENT either. Four
            // occurrences of this stall produced a hang-stacks.txt holding nothing but
            // sample headers, because gdb is absent from the runner image, the install
            // is best-effort, and the resulting IOException was swallowed whole. A
            // diagnostic that can quietly produce nothing is not a diagnostic, and it
            // is the reason this hang has no root cause yet.
            long before = out.length();
            int rc = runGdbAttach(out, pid.trim(), false);
            if (rc != 0) {
                rc = runGdbAttach(out, pid.trim(), true);
            }
            if (out.length() > before) {
                System.out.println("CN1SS:HARNESS: wrote live thread stacks for pid " + pid.trim()
                        + " to " + out);
            } else {
                System.out.println("CN1SS:HARNESS: NO thread stacks captured for pid "
                        + pid.trim() + " (gdb exit " + rc + ", gdb "
                        + (gdbOnPath() ? "on PATH" : "NOT on PATH")
                        + ") -- this stall will again have no evidence. Install gdb on the"
                        + " runner and allow ptrace before believing any conclusion about"
                        + " where it hung.");
            }
        } catch (Exception e) {
            // A missing gdb or a denied ptrace must not mask the real failure -- but say
            // so, rather than leaving the empty file to be read as "nothing was wrong".
            System.out.println("CN1SS:HARNESS: thread-stack capture failed outright: "
                    + e.getClass().getName() + ": " + e.getMessage()
                    + " -- gdb " + (gdbOnPath() ? "is" : "is NOT") + " on PATH.");
        }
    }

    /// Whether {@code gdb} can be executed at all.
    ///
    /// Reported alongside a failed capture because the two failure modes need
    /// different fixes and look identical in an empty file: a missing binary is a
    /// runner-image problem, while a present binary that captured nothing is a ptrace
    /// or attach problem.
    ///
    /// @return true when gdb runs
    private static boolean gdbOnPath() {
        try {
            Process p = new ProcessBuilder("gdb", "--version")
                    .redirectErrorStream(true).start();
            try (java.io.InputStream in = p.getInputStream()) {
                while (in.read() >= 0) {
                    // Drain so the process can exit rather than block on a full pipe.
                }
            }
            return p.waitFor() == 0;
        } catch (Exception e) {
            return false;
        }
    }

}
