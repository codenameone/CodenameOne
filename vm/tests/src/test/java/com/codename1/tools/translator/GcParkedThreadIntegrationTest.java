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
package com.codename1.tools.translator;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Threads parked in a blocking wait must not be signal-stopped on every collection.
 *
 * <p>The collector scans a parked thread from the capture it took when it parked. It
 * used to discard every thread's capture at the start of each cycle, so a thread that
 * stayed parked -- a pool's idle worker, for the life of the process -- could only be
 * scanned by stopping it with a signal, and each stop woke it and spun it in the
 * handler until the cycle released it. A one-core server spent most of its CPU there.
 *
 * <p>The ablation arm builds the same program with {@code -DCN1_GC_RESET_STABLE_PARKS},
 * which restores the per-cycle reset; it must show the stops, or this gate no longer
 * reaches the path it guards.
 */
class GcParkedThreadIntegrationTest {

    private static final long VM_RUN_TIMEOUT_SECONDS = 600;

    @Test
    void parkedThreadsAreNotSignalStoppedEachCycle() throws Exception {
        Assumptions.assumeFalse(CompilerHelper.isWindows(),
                "Windows has no signal-stop path; parked threads are always scanned from their capture");
        Parser.cleanup();
        List<Path> tempDirs = new ArrayList<>();
        try {
            runGate(tempDirs);
        } finally {
            for (Path dir : tempDirs) {
                deleteRecursively(dir);
            }
        }
    }

    private void runGate(List<Path> tempDirs) throws Exception {
        Path sourceDir = Files.createTempDirectory("gc-parked-sources");
        Path classesDir = Files.createTempDirectory("gc-parked-classes");
        Path javaApiDir = Files.createTempDirectory("gc-parked-javaapi");
        tempDirs.add(sourceDir);
        tempDirs.add(classesDir);
        tempDirs.add(javaApiDir);

        Path source = sourceDir.resolve("GcParkedThreadApp.java");
        Files.write(source, loadResource("GcParkedThreadApp.java").getBytes(StandardCharsets.UTF_8));

        CompilerHelper.CompilerConfig config = selectCompiler();
        if (config == null) {
            fail("No compatible compiler available for the GC parked-thread test");
        }
        CompilerHelper.compileJavaAPI(javaApiDir, config);

        List<String> compileArgs = new ArrayList<>();
        compileArgs.add("-source");
        compileArgs.add(config.targetVersion);
        compileArgs.add("-target");
        compileArgs.add(config.targetVersion);
        if (CompilerHelper.useClasspath(config)) {
            compileArgs.add("-classpath");
            compileArgs.add(javaApiDir.toString());
        } else {
            compileArgs.add("-bootclasspath");
            compileArgs.add(javaApiDir.toString());
            compileArgs.add("-Xlint:-options");
        }
        compileArgs.add("-d");
        compileArgs.add(classesDir.toString());
        compileArgs.add(source.toString());
        assertEquals(0, CompilerHelper.compile(config.jdkHome, compileArgs),
                "GcParkedThreadApp should compile. " + CompilerHelper.getLastErrorLog());

        CompilerHelper.copyDirectory(javaApiDir, classesDir);
        Path outputDir = Files.createTempDirectory("gc-parked-output");
        tempDirs.add(outputDir);
        CleanTargetIntegrationTest.runTranslator(classesDir, outputDir, "GcParkedThreadApp");
        Path distDir = outputDir.resolve("dist");
        Path cmakeLists = distDir.resolve("CMakeLists.txt");
        assertTrue(Files.exists(cmakeLists), "Translator should emit a CMake project");
        CleanTargetIntegrationTest.replaceLibraryWithExecutableTarget(cmakeLists, "GcParkedThreadApp-src");

        Run fixed = run(build(distDir, tempDirs, "fixed", " -DCN1_GC_CONFORM "), distDir);
        assertEquals(0, fixed.exit, "The workload must finish. Output: " + tail(fixed.output));
        assertTrue(fixed.output.contains("GC_PARKED_THREAD_DONE"),
                "The workload should run to completion. Output: " + tail(fixed.output));
        long fixedStops = signalStops(fixed.output);
        System.out.println("[GcParkedThread] fixed arm: signalStops=" + fixedStops);

        Run faulted = run(build(distDir, tempDirs, "faulted",
                " -DCN1_GC_CONFORM -DCN1_GC_RESET_STABLE_PARKS "), distDir);
        assertEquals(0, faulted.exit, "The ablation workload must finish. Output: " + tail(faulted.output));
        long faultedStops = signalStops(faulted.output);
        System.out.println("[GcParkedThread] ablation arm: signalStops=" + faultedStops);
        // Cycle counts are not comparable across arms (the hybrid's stop-the-world minors
        // are not in cyclesOnDemand), so the gate compares the two arms of one translation.
        // Sixteen threads stay parked throughout: with the per-cycle reset each is stopped
        // every cycle, without it a stop is the rare thread caught entering or leaving a
        // wait -- measured about 17 stops per cycle against about one.
        assertTrue(faultedStops >= 100,
                "With the reset restored the parked threads should be signal-stopped on every"
                        + " cycle; if not, this gate no longer reaches the path it guards. Output: "
                        + tail(faulted.output));
        assertTrue(fixedStops * 5 <= faultedStops,
                "Parked threads were signal-stopped on the collector's cycles (" + fixedStops
                        + " stops; the ablation arm had " + faultedStops + "). Output: "
                        + tail(fixed.output));
    }

    private static long signalStops(String output) {
        return field(output, "[GCSTALL] cause=signalStop ", "count=", 0);
    }

    private static long field(String output, String linePrefix, String key, long absent) {
        for (String line : output.split("\\R")) {
            if (!line.startsWith(linePrefix)) {
                continue;
            }
            int at = line.indexOf(key);
            if (at < 0) {
                continue;
            }
            int from = at + key.length();
            int to = from;
            while (to < line.length() && Character.isDigit(line.charAt(to))) {
                to++;
            }
            return Long.parseLong(line.substring(from, to));
        }
        return absent;
    }

    private Path build(Path distDir, List<Path> tempDirs, String name, String cFlags) throws Exception {
        Path buildDir = Files.createTempDirectory("gc-parked-build-" + name);
        tempDirs.add(buildDir);
        List<String> cmake = new ArrayList<>(Arrays.asList(
                "cmake", "-S", distDir.toString(), "-B", buildDir.toString(),
                "-DCMAKE_BUILD_TYPE=Release"));
        cmake.addAll(CompilerHelper.cmakeToolchainArgs());
        cmake.add(CompilerHelper.cFlagsArg(cFlags));
        CleanTargetIntegrationTest.runCommand(cmake, distDir);
        CleanTargetIntegrationTest.runCommand(
                Arrays.asList("cmake", "--build", buildDir.toString()), distDir);
        Path exe = buildDir.resolve(CompilerHelper.executableName("GcParkedThreadApp"));
        assertTrue(Files.exists(exe), "ParparVM build should produce a runnable executable at " + exe);
        return exe;
    }

    private static final class Run {
        final int exit;
        final String output;

        Run(int exit, String output) {
            this.exit = exit;
            this.output = output;
        }
    }

    private Run run(Path executable, Path workingDir) throws Exception {
        ProcessBuilder builder = new ProcessBuilder(executable.toString());
        builder.directory(workingDir.toFile());
        builder.environment().keySet().removeIf(key -> key.startsWith("CN1_"));
        builder.redirectErrorStream(true);
        final Process process = builder.start();
        final StringBuilder captured = new StringBuilder();
        Thread drain = new Thread(() -> {
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    synchronized (captured) {
                        captured.append(line).append('\n');
                    }
                }
            } catch (Exception e) {
                // A destroyed child ends the stream abruptly; what was captured is reported.
            }
        });
        drain.setDaemon(true);
        drain.start();
        boolean exited = process.waitFor(VM_RUN_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        if (!exited) {
            process.destroyForcibly();
            process.waitFor(10, TimeUnit.SECONDS);
        }
        drain.join(10_000);
        String output;
        synchronized (captured) {
            output = captured.toString();
        }
        assertTrue(exited, "The workload did not finish within " + VM_RUN_TIMEOUT_SECONDS
                + "s. Output so far:\n" + tail(output));
        return new Run(process.exitValue(), output);
    }

    private static String tail(String output) {
        String[] lines = output.split("\\R");
        int from = Math.max(0, lines.length - 25);
        return String.join("\n", Arrays.copyOfRange(lines, from, lines.length));
    }

    private static String loadResource(String name) throws Exception {
        InputStream in = GcParkedThreadIntegrationTest.class
                .getResourceAsStream("/com/codename1/tools/translator/" + name);
        assertNotNull(in, name + " test resource should exist");
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            return reader.lines().collect(Collectors.joining("\n")) + "\n";
        }
    }

    private static CompilerHelper.CompilerConfig selectCompiler() {
        String[] preferredTargets = {"11", "17", "21", "25", "1.8"};
        for (String target : preferredTargets) {
            for (CompilerHelper.CompilerConfig config : CompilerHelper.getAvailableCompilers(target)) {
                if (CompilerHelper.isJavaApiCompatible(config)) {
                    return config;
                }
            }
        }
        return null;
    }

    private static void deleteRecursively(Path root) {
        if (root == null || !Files.exists(root)) {
            return;
        }
        try (java.util.stream.Stream<Path> walk = Files.walk(root)) {
            walk.sorted(java.util.Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
        } catch (Exception ignore) {
            // Best effort; a leftover temp dir is not a test failure.
        }
    }
}
