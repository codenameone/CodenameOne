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

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Heap-integrity gate for the concurrent collector (issue 5425 and the
 * grace-pass defects around it).
 *
 * <p>The other GC tests assert what the program computed. They cannot see the
 * failure this collector actually has: when a sweep frees memory a surviving
 * object still references, nothing diverges at the point of the bug -- the
 * dangling reference reads whatever object recycled the slot, and the damage
 * surfaces later, elsewhere, as corrupted data. That is how #5436's grace-pass
 * regression reached a user as "non word" dictionary entries and an impossible
 * NPE instead of as a failing test.</p>
 *
 * <p>This test builds the workload with {@code -DCN1_GC_VERIFY}, which poisons
 * and quarantines reclaimed memory and, after every sweep, walks each surviving
 * object through its own generated mark function to classify every reference
 * field. A field pointing into reclaimed memory aborts the process at the cycle
 * that created it.</p>
 *
 * <p>The second half of the test is the part that keeps the first half
 * meaningful: it re-injects the exact defect #5442 fixed
 * ({@code CN1_GC_FAULT=nograce} disables the grace-subtree pass) and requires
 * the verifier to catch it. A gate that has never been watched failing proves
 * nothing, and a build where the verification silently compiled out would
 * otherwise report a permanent, meaningless pass.</p>
 */
@Tag("benchmark")
class GcHeapIntegrityIntegrationTest {

    @Test
    void sweepNeverLeavesASurvivorPointingAtReclaimedMemory() throws Exception {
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

    /**
     * The stop-the-world hold cannot be escaped at a resume (cn1GcTryResumeActive).
     *
     * <p>Every resume site used to be "wait while threadBlockedByGC, then threadActive =
     * TRUE". A thread preempted between the two let the collector raise the block, read
     * threadActive as FALSE and hold the thread as parked while it ran -- and a
     * stop-the-world cycle frees what such a thread allocates and stores. This gate caught
     * it once on an oversubscribed arm64 runner, which is far too rare to guard against a
     * regression, so this half opens the window on purpose: CN1_GC_FAULT=resumewindow
     * sleeps inside every resume window, and CN1_GC_HYBRID_FORCE=1 makes most cycles
     * stop-the-world so the hold is what is under test.</p>
     *
     * <p>The run with the handshake must stay clean AND must show the handshake doing
     * work, or "clean" would only mean the window was never reached. The run with the
     * re-check removed (resumeescape, the pre-fix protocol) must be caught, or this half
     * proves nothing -- and it is caught on the invariant ("HELD THREAD RAN": a thread the
     * cycle took as parked resumed before release), because whether an escape goes on to
     * leave a dangling reference depends on the interleaving, and on a CI runner it never
     * did.</p>
     */
    /**
     * A finalizer never reads an object the same sweep reclaimed (cn1GcDeferFinalizers).
     *
     * <p>The collector used to run finalize() inline in the sweep, after that sweep could
     * already have recycled what the finalizer reads: Socket's stream finalizer read its
     * native handle out of a reclaimed Long and froze an iOS app with the GC thread spinning
     * in objc_msgSend. FinalizerReachApp's Holders die together with the Payloads they alone
     * reference and check them in finalize(); the verifier poisons reclaimed slots, so a
     * finalizer that reads one counts it BAD. The run with deferral must finalize with no
     * BAD read and nothing finalized twice; the run with the pre-fix behaviour restored
     * (CN1_GC_FAULT=inlinefinalize) must report BAD reads, or this half proves nothing.</p>
     */
    @Test
    void aFinalizerNeverReadsAnObjectTheSameSweepReclaimed() throws Exception {
        Parser.cleanup();

        List<Path> tempDirs = new ArrayList<>();
        try {
            VerifiedBuild built = buildVerified(tempDirs, "FinalizerReachApp");

            Run deferred = run(built.executable, built.buildDir, new HashMap<String, String>());
            String line = extractLine(deferred.output, "FINALIZED=");
            assertEquals(0, deferred.exit, "Deferred run failed. Output: " + tail(deferred.output));
            assertTrue(line.startsWith("FINALIZED="), "No summary. Output: " + tail(deferred.output));
            assertTrue(counter(line, "FINALIZED=") > 1000,
                    "Too few finalizers ran for the check to mean anything: " + line);
            assertEquals(0, counter(line, "BAD="), "A finalizer read reclaimed memory: " + line);
            assertEquals(0, counter(line, "TWICE="), "An object was finalized twice: " + line);
            assertFalse(deferred.output.contains("FINALIZE-UNSCHEDULED"),
                    "A sweep freed a finalizable object the mark had not scheduled. Output: "
                    + tail(deferred.output));

            System.out.println("[finalizer-reach] deferred: " + line);
            // Every eighth Holder owns a legacy-heap array, which the sweep frees before it
            // walks any page, so a faulted run shows the defect whatever the page order (see
            // the fixture). Measured on that array alone: thousands of bad reads in four
            // faulted runs of five; the fifth finalized nothing. Hence the retries.
            Map<String, String> fault = new HashMap<String, String>();
            fault.put("CN1_GC_FAULT", "inlinefinalize");
            fault.put("CN1_GC_VERIFY_SOFT", "1");
            boolean caught = false;
            StringBuilder seen = new StringBuilder();
            for (int attempt = 0; attempt < 5 && !caught; attempt++) {
                Run inline = run(built.executable, built.buildDir, fault);
                assertTrue(inline.output.contains("[GC-FAULT] finalizers run inline"),
                        "The inline-finalize fault did not engage. Output: " + tail(inline.output));
                String faulted = extractLine(inline.output, "FINALIZED=");
                System.out.println("[finalizer-reach] inline #" + attempt + ": " + faulted);
                seen.append("exit ").append(inline.exit).append(": ").append(faulted).append('\n');
                // A memory fault is the defect showing too: the finalizer dereferenced
                // poison. Only that kind of death counts -- any other missing summary (a
                // timeout, an unrelated abort) would let this half pass having seen nothing.
                // The JDK reports a signal death as 128 + signal: SIGBUS 10 on macOS
                // (7 on Linux), SIGSEGV 11.
                boolean memoryFault = inline.exit == 128 + 10 || inline.exit == 128 + 7
                        || inline.exit == 128 + 11;
                caught = faulted.startsWith("FINALIZED=") ? counter(faulted, "BAD=") > 0
                        : memoryFault;
            }
            assertTrue(caught, "With finalizers inline again the check saw no reclaimed read in "
                    + "five runs, so it cannot catch the defect:\n" + seen);
        } finally {
            for (Path dir : tempDirs) {
                deleteRecursively(dir);
            }
        }
    }

    /**
     * <p>Deferred finalization under the collector's own cycles: three threads allocate
     * finalizable objects with no explicit collection, so minor, major and concurrent
     * cycles all free them. A finalizer must never run on an object its thread still
     * uses (LIVE), never find what it reaches reclaimed (BAD), and every finalizable
     * object a sweep frees must have been scheduled by the mark first -- the verifier
     * build prints FINALIZE-UNSCHEDULED for any finalizer run at the free.</p>
     */
    @Test
    void finalizersRunOnlyOnUnreachableObjectsUnderAllocationPressure() throws Exception {
        runFinalizerLive(false, new HashMap<String, String>());
    }

    /**
     * The same workload with a 2ms safepoint bound, so one worker's compute-only stretches
     * are force-stopped by signal over and over. A force-stopped thread is released as soon
     * as its roots are captured and allocates through the rest of the mark; the deferral
     * must judge what it allocated by the sweep's own rule, or it finalizes objects the
     * sweep keeps. Not under CN1_GC_HYBRID_FORCE: its stop-the-world phases never reached
     * the escalation here, which made the run vacuous -- hence the force-stop assertion.
     */
    @Test
    void finalizersRunOnlyOnUnreachableObjectsWithForceStoppedThreads() throws Exception {
        runFinalizerLive(true, new HashMap<String, String>(), "-DCN1_GC_SAFEPOINT_WAIT_MAX_US=2000");
    }

    /**
     * The quarantine of freed legacy blocks is bounded in bytes, not only in blocks.
     * By count alone a program whose garbage is large arrays kept gigabytes of
     * poisoned memory the collector does not account for: a backend server answering
     * with 25KB bodies was OOM-killed in a 512MB container within seconds, and on the
     * way there stalled in the kernel long enough for every cycle to force-stop its
     * threads and skip its sweep. The bound releases only blocks a verify pass has
     * already seen, so one cycle's garbage may sit above it.
     */
    @Test
    void theQuarantineOfLargeBlocksIsBoundedInBytes() throws Exception {
        Parser.cleanup();

        List<Path> tempDirs = new ArrayList<>();
        try {
            VerifiedBuild built = buildVerified(tempDirs, "QuarantineBoundApp");
            Map<String, String> env = new HashMap<String, String>();
            env.put("CN1_GC_VERIFY_LOG", "1");
            // A cycle's own garbage is held until the pass that follows it, so the
            // cycles are kept short: left to itself this workload collects four
            // times, 600MB apart, and the bound is lost in what one cycle frees.
            env.put("CN1_GC_TRIGGER_MB", "32");
            Run r = run(built.executable, built.buildDir, env);
            assertEquals(0, r.exit, "Run failed. Output: " + tail(r.output));
            assertTrue(r.output.contains("RESULT="), "No summary. Output: " + tail(r.output));
            long passes = 0;
            long peakKb = 0;
            for (String line : r.output.split("\\R")) {
                if (line.contains("[GC-VERIFY] epoch=") && line.contains("quarantineKB=")) {
                    passes++;
                    peakKb = Math.max(peakKb, counter(line, "quarantineKB="));
                }
            }
            System.out.println("[quarantine-bound] passes=" + passes + " peakKB=" + peakKb);
            // Cycles are started by allocation volume, not by time, so the count does
            // not depend on the runner; a handful is enough to pass the bound.
            assertTrue(passes >= 4, "Too few verify passes for the bound to have been reached: " + passes);
            assertTrue(peakKb > 0, "Nothing was quarantined, so the check is vacuous. Output: " + tail(r.output));
            // 32MB of bound plus the garbage of one cycle; unbounded, this run ends
            // holding all 2.5GB.
            assertTrue(peakKb < 256 * 1024, "The quarantine held " + peakKb + "KB");
        } finally {
            for (Path dir : tempDirs) {
                deleteRecursively(dir);
            }
        }
    }

    private void runFinalizerLive(boolean requireForceStop, Map<String, String> env, String... defines) throws Exception {
        Parser.cleanup();

        List<Path> tempDirs = new ArrayList<>();
        try {
            VerifiedBuild built = buildVerified(tempDirs, "FinalizerLiveApp", defines);
            for (int attempt = 0; attempt < 3; attempt++) {
                Run r = run(built.executable, built.buildDir, new HashMap<String, String>(env));
                String line = extractLine(r.output, "FINALIZED=");
                System.out.println("[finalizer-live] #" + attempt + ": " + line);
                assertEquals(0, r.exit, "Run failed. Output: " + tail(r.output));
                assertTrue(line.startsWith("FINALIZED="), "No summary. Output: " + tail(r.output));
                assertFalse(r.output.contains("FINALIZE-UNSCHEDULED"),
                        "A sweep freed a finalizable object the mark had not scheduled. Output: "
                        + tail(r.output));
                assertTrue(counter(line, "FINALIZED=") > 10000,
                        "Too few finalizers ran for the check to mean anything: " + line);
                assertEquals(0, counter(line, "LIVE="), "A finalizer ran on a live object: " + line);
                assertEquals(0, counter(line, "BAD="), "A finalizer read reclaimed memory: " + line);
                if (requireForceStop) {
                    // Without a force-stop this run proves nothing the other test does not.
                    assertTrue(r.output.contains("force-stopped"),
                            "No thread was force-stopped, so the check is vacuous. Output: " + tail(r.output));
                }
            }
        } finally {
            for (Path dir : tempDirs) {
                deleteRecursively(dir);
            }
        }
    }

    /**
     * A thread spinning on a StringBuilder's lock word goes active again through the
     * handshake (cn1BuilderLock in cn1_globals.m).
     *
     * <p>That spin parks when the collector raises its block and used to restore the saved
     * threadActive with a plain store -- the pre-handshake resume, which the sweep that
     * installed cn1GcTryResumeActive missed because it stores a variable rather than
     * JAVA_TRUE. GcBuilderLockResumeApp contends on one builder while the main thread
     * collects continuously, under forced stop-the-world cycles and
     * {@code CN1_GC_FAULT=builderwindow}: the resume window of the test above, plus a hold
     * that keeps the parked thread inactive until the collector raises its NEXT block.
     * This resume only ever follows a release, so a timed window alone opens just after a
     * cycle and closes before the next one -- it met a block in 0 of 80 windows. The build with the handshake must stay clean; the build
     * with the plain store reinstated ({@code -DCN1_GC_FAULT_BUILDER_PLAIN_RESUME}) must
     * be caught on the invariant, or the clean half proves nothing. That build is the only
     * one with an unprotected resume, so it being caught also shows this workload reaches
     * the builder park. {@code -Dcn1.gc.builderLockRuns=N} repeats each arm.</p>
     */
    @Test
    void aThreadSpinningOnABuilderLockGoesActiveThroughTheHandshake() throws Exception {
        int runs = Integer.getInteger("cn1.gc.builderLockRuns", 1);
        // Zero would skip both arms and compare a count of zero with zero: a pass that ran nothing.
        assertTrue(runs > 0, "-Dcn1.gc.builderLockRuns must be at least 1, was " + runs);
        Map<String, String> window = new HashMap<String, String>();
        window.put("CN1_GC_HYBRID_FORCE", "1");
        window.put("CN1_GC_FAULT", "builderwindow");

        List<Path> tempDirs = new ArrayList<>();
        try {
            Parser.cleanup();
            VerifiedBuild plain = buildVerified(tempDirs, "GcBuilderLockResumeApp",
                    "-DCN1_GC_FAULT_BUILDER_PLAIN_RESUME");
            int caught = 0;
            String lastMissed = null;
            for (int i = 0; i < runs; i++) {
                Run r = run(plain.executable, plain.buildDir, new HashMap<String, String>(window));
                assertTrue(r.output.contains("[GC-FAULT] every resume window widened"),
                        "The resume-window fault did not engage. Output: " + tail(r.output));
                System.out.println("[builder-lock] plain #" + i + " exit=" + r.exit + " "
                        + extractLine(r.output, "[GC-FAULT] builder-lock parks=") + " "
                        + extractLine(r.output, "[COLLECTIONS]"));
                if (r.output.contains("HELD THREAD RAN") && r.exit != 0) {
                    caught++;
                } else {
                    lastMissed = tail(r.output);
                }
            }
            System.out.println("[builder-lock] plain store caught in " + caught + " of " + runs);

            Parser.cleanup();
            VerifiedBuild fixed = buildVerified(tempDirs, "GcBuilderLockResumeApp");
            int clean = 0;
            String lastDirty = null;
            for (int i = 0; i < runs; i++) {
                Run r = run(fixed.executable, fixed.buildDir, new HashMap<String, String>(window));
                assertTrue(r.output.contains("[GC-FAULT] every resume window widened"),
                        "The resume-window fault did not engage. Output: " + tail(r.output));
                String site = extractLine(r.output, "[GC-FAULT] builder-lock parks=");
                System.out.println("[builder-lock] fixed #" + i + " exit=" + r.exit + " " + site
                        + " " + extractLine(r.output, "[COLLECTIONS]"));
                // steppeddown counts handshakes at THIS site that found the block raised
                // inside the window and stepped back down: without it, a clean run would
                // only mean the fault never met a cycle here.
                if (r.exit == 0 && !r.output.contains("HELD THREAD RAN")
                        && !r.output.contains("DANGLING REFERENCE")
                        && counter(site, "steppeddown=") > 0
                        && verifyPasses(r.output) > 0
                        && fixed.javaResult.equals(extractLine(r.output, "RESULT="))) {
                    clean++;
                } else {
                    lastDirty = violationExcerpt(r.output) + "\n--- tail ---\n" + tail(r.output);
                }
            }
            System.out.println("[builder-lock] handshake clean in " + clean + " of " + runs);

            assertEquals(runs, clean,
                    "With the handshake, a thread resuming from the builder-lock park must never "
                            + "run while a stop-the-world cycle holds it, and the hold must have "
                            + "met a block there (steppeddown > 0).\n" + lastDirty);
            assertEquals(runs, caught,
                    "The verifier did NOT detect a thread running through the builder-lock resume "
                            + "with the plain store reinstated, so the clean half proves nothing. "
                            + "Output: " + lastMissed);
        } finally {
            for (Path dir : tempDirs) {
                deleteRecursively(dir);
            }
        }
    }

    private static long counter(String line, String key) {
        int at = line.indexOf(key);
        if (at < 0) {
            return -1;
        }
        int start = at + key.length();
        int end = start;
        while (end < line.length() && (Character.isDigit(line.charAt(end)) || line.charAt(end) == '-')) {
            end++;
        }
        return Long.parseLong(line.substring(start, end));
    }

    @Test
    void aThreadHeldByAStopTheWorldCycleNeverRunsThroughAResume() throws Exception {
        Parser.cleanup();

        List<Path> tempDirs = new ArrayList<>();
        try {
            VerifiedBuild built = buildVerified(tempDirs, "GcResumeWindowApp");

            Map<String, String> window = new HashMap<String, String>();
            window.put("CN1_GC_HYBRID_FORCE", "1");
            window.put("CN1_GC_FAULT", "resumewindow");
            Run held = run(built.executable, built.buildDir, window);
            assertTrue(held.output.contains("[GC-FAULT] every resume window widened"),
                    "The resume-window fault did not engage, so nothing was tested. Output: "
                            + tail(held.output));
            assertEquals(0, held.exit,
                    "With the resume handshake, a widened resume window must not let a held "
                            + "thread run.\n" + violationExcerpt(held.output)
                            + "\n--- tail ---\n" + tail(held.output));
            assertTrue(!held.output.contains("DANGLING REFERENCE")
                            && !held.output.contains("HELD THREAD RAN"),
                    "A held thread ran through a resume.\n" + violationExcerpt(held.output));
            java.util.regex.Matcher caught = java.util.regex.Pattern
                    .compile("resume handshake caught (\\d+) block").matcher(held.output);
            assertTrue(caught.find(), "The handshake never reported. Output: " + tail(held.output));
            assertTrue(Long.parseLong(caught.group(1)) > 0,
                    "No block was ever raised inside a resume window, so the clean result above "
                            + "did not exercise the hold: " + caught.group(0));
            assertTrue(verifyPasses(held.output) > 0,
                    "The verifier never ran. Output: " + tail(held.output));
            assertEquals(built.javaResult, extractLine(held.output, "RESULT="),
                    "JavaSE and ParparVM should agree on the workload result");

            Map<String, String> escape = new HashMap<String, String>(window);
            escape.put("CN1_GC_FAULT", "resumeescape");
            Run escaped = run(built.executable, built.buildDir, escape);
            assertTrue(escaped.output.contains("re-check skipped"),
                    "The resume-escape fault did not engage. Output: " + tail(escaped.output));
            // HELD THREAD RAN is the invariant itself (cn1GcVerifyHeldThreadsStayedHeld), so
            // it fires whenever a block lands in an escaped window. A DANGLING REFERENCE is
            // only the damage an escape can do, and whether it does any depends on the
            // interleaving: one host produced it every run and a CI runner never did.
            assertTrue(escaped.output.contains("HELD THREAD RAN"),
                    "The verifier did NOT detect a thread running while a stop-the-world cycle "
                            + "held it (the pre-handshake resume protocol, re-injected), so the "
                            + "half above proves nothing. Output: " + tail(escaped.output));
            assertTrue(escaped.exit != 0,
                    "A detected dangling reference must fail the process. Exit was 0.");

            // A reference the verifier finds before the bump that covers it is visible --
            // what an arm64 core shows it while the mutator's newest bump store is still in
            // flight (cn1GcVerifyPublishedLate). Linux arm64 CI reported exactly that as a
            // recycled slot twice on a sound heap; a host that keeps stores in order never
            // shows it, so CN1_GC_FAULT=stalebump hides owned pages' newest fresh slots from
            // the post-sweep pass. Clean, and the path actually taken, or this half is not
            // testing it.
            Map<String, String> stale = new HashMap<String, String>(window);
            stale.put("CN1_GC_FAULT", "stalebump");
            Run late = run(built.executable, built.buildDir, stale);
            assertTrue(late.output.contains("[GC-FAULT] verifier reads owned pages' bump short"),
                    "The stale-bump fault did not engage. Output: " + tail(late.output));
            assertEquals(0, late.exit,
                    "A reference to an object whose bump was not yet visible was reported as "
                            + "reclaimed.\n" + violationExcerpt(late.output));
            java.util.regex.Matcher seen = java.util.regex.Pattern
                    .compile("LATEPUBLISH seen=(\\d+)").matcher(late.output);
            assertTrue(seen.find(), "The verifier never reported late publications. Output: "
                    + tail(late.output));
            assertTrue(Long.parseLong(seen.group(1)) > 0,
                    "No reference ever met a stale bump, so the run above did not exercise the "
                            + "late-publication path: " + seen.group(0));
            assertEquals(built.javaResult, extractLine(late.output, "RESULT="),
                    "JavaSE and ParparVM should agree on the workload result");
        } finally {
            for (Path dir : tempDirs) {
                deleteRecursively(dir);
            }
        }
    }

    /** A verified build of one fixture, and what the JVM says it computes. */
    private static final class VerifiedBuild {
        final Path executable;
        final Path buildDir;
        final String javaResult;

        VerifiedBuild(Path executable, Path buildDir, String javaResult) {
            this.executable = executable;
            this.buildDir = buildDir;
            this.javaResult = javaResult;
        }
    }

    /** Compiles, runs on the JVM, translates and builds {@code appName} with -DCN1_GC_VERIFY. */
    private VerifiedBuild buildVerified(List<Path> tempDirs, String appName, String... extraDefines) throws Exception {
        Path sourceDir = Files.createTempDirectory("gc-verify-sources");
        Path classesDir = Files.createTempDirectory("gc-verify-classes");
        Path javaApiDir = Files.createTempDirectory("gc-verify-javaapi");
        tempDirs.add(sourceDir);
        tempDirs.add(classesDir);
        tempDirs.add(javaApiDir);

        Path source = sourceDir.resolve(appName + ".java");
        Files.write(source, loadAppSource(appName).getBytes(StandardCharsets.UTF_8));

        CompilerHelper.CompilerConfig config = selectCompiler();
        if (config == null) {
            fail("No compatible compiler available for the GC heap-integrity test");
        }
        assertTrue(CompilerHelper.isJavaApiCompatible(config),
                "JDK " + config.jdkVersion + " must target matching bytecode level for JavaAPI");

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
                appName + " should compile. " + CompilerHelper.getLastErrorLog());

        String javaOutput = runJavaMain(config, classesDir, javaApiDir, appName);
        String javaResult = extractLine(javaOutput, "RESULT=");
        assertTrue(javaResult.startsWith("RESULT="),
                "JavaSE should produce RESULT=. Output: " + javaOutput);

        CompilerHelper.copyDirectory(javaApiDir, classesDir);

        Path outputDir = Files.createTempDirectory("gc-verify-output");
        tempDirs.add(outputDir);
        CleanTargetIntegrationTest.runTranslator(classesDir, outputDir, appName);

        Path distDir = outputDir.resolve("dist");
        Path cmakeLists = distDir.resolve("CMakeLists.txt");
        assertTrue(Files.exists(cmakeLists), "Translator should emit a CMake project");
        CleanTargetIntegrationTest.replaceLibraryWithExecutableTarget(cmakeLists, appName + "-src");

        Path buildDir = distDir.resolve("build");
        Files.createDirectories(buildDir);

        // CMAKE_C_FLAGS composes with the target's own options, so the mandatory
        // -fwrapv / -fno-strict-aliasing set the generated project adds are kept.
        CleanTargetIntegrationTest.runCommand(Arrays.asList(
                "cmake",
                "-S", distDir.toString(),
                "-B", buildDir.toString(),
                "-DCMAKE_BUILD_TYPE=Release",
                "-DCMAKE_C_COMPILER=clang",
                "-DCMAKE_OBJC_COMPILER=clang",
                CompilerHelper.cFlagsArg(verifyFlags(extraDefines)),
                CompilerHelper.objcFlagsArg(verifyFlags(extraDefines))
        ), distDir);
        CleanTargetIntegrationTest.runCommand(Arrays.asList("cmake", "--build", buildDir.toString()), distDir);

        Path executable = buildDir.resolve(appName);
        assertTrue(Files.exists(executable), "ParparVM build should produce a runnable executable");
        return new VerifiedBuild(executable, buildDir, javaResult);
    }

    private static String verifyFlags(String... extraDefines) {
        StringBuilder sb = new StringBuilder("-DCN1_GC_VERIFY");
        for (String d : extraDefines) {
            sb.append(' ').append(d);
        }
        return sb.toString();
    }

    private void runGate(List<Path> tempDirs) throws Exception {
        VerifiedBuild built = buildVerified(tempDirs, "GcVerifyApp");
        Path executable = built.executable;
        Path buildDir = built.buildDir;
        String javaResult = built.javaResult;

        // ---- 1. the gate ------------------------------------------------------
        Run clean = run(executable, buildDir, new HashMap<String, String>());
        assertEquals(0, clean.exit,
                "The verified build must finish without a heap-integrity abort.\n"
                        + violationExcerpt(clean.output)
                        + "\n--- full output ---\n" + clean.output);
        assertTrue(!clean.output.contains("DANGLING REFERENCE"),
                "The sweep left a surviving object pointing at reclaimed memory.\n"
                        + violationExcerpt(clean.output));
        // A recycled slot is NOT dangling: it holds a live, valid object, just not
        // the one the field pointed at. That is why the dangling check above passed
        // through the failure a Linux core caught -- ArrayList.add running on a
        // charts.compat.Canvas. cn1GcVerifyFieldType asks the other question, whether
        // what a field HOLDS is assignable to what it was DECLARED as.
        assertTrue(!clean.output.contains("TYPE CONFUSION"),
                "A reference field holds an object of an unrelated type -- a live "
                        + "object was reclaimed and its slot recycled.\n"
                        + violationExcerpt(clean.output));
        // And prove that detector RAN. Inverting its condition on the first version
        // produced no output whatever, which is how it was found to be checking
        // nothing; silence from a detector that never executes is indistinguishable
        // from silence from a clean heap.
        java.util.regex.Matcher ft = java.util.regex.Pattern
                .compile("FIELDTYPE checks=(\\d+) findings=(\\d+)").matcher(clean.output);
        assertTrue(ft.find(),
                "the field-type verifier never reported, so it did not run: " + clean.output);
        assertTrue(Long.parseLong(ft.group(1)) > 0,
                "the field-type verifier ran but checked no field, which is not a pass: "
                        + ft.group(0));
        assertTrue(clean.output.contains("GC_VERIFY_APP_DONE"),
                "The workload should run to completion. Output: " + clean.output);
        // A workload that never finishes a collection cycle never runs the
        // verifier, and "no violations" would then mean only that nothing was
        // ever checked -- the same hollow result the fault injection below
        // exists to rule out.
        assertTrue(verifyPasses(clean.output) > 0,
                "The verifier never ran: the workload completed no GC cycle, so the clean "
                        + "result above checked nothing. Output: " + tail(clean.output));
        assertEquals(javaResult, extractLine(clean.output, "RESULT="),
                "JavaSE and ParparVM should agree on the workload result");

        // ---- 2. proof that the gate can fail ----------------------------------
        // Without this, a build in which the verification compiled out (wrong
        // flag, #ifdef drift, a future refactor) would pass part 1 forever.
        Map<String, String> fault = new HashMap<String, String>();
        fault.put("CN1_GC_FAULT", "nograce");
        Run faulted = run(executable, buildDir, fault);
        assertTrue(faulted.output.contains("[GC-FAULT] grace-subtree pass DISABLED"),
                "Fault injection did not engage -- CN1_GC_VERIFY is not active in this build, "
                        + "so the clean run above proved nothing. Output: " + tail(faulted.output));
        assertTrue(faulted.output.contains("DANGLING REFERENCE"),
                "The verifier did NOT detect the re-injected grace-pass defect (issue 5425 / PR 5442). "
                        + "The heap-integrity gate is inert. Output: " + tail(faulted.output));
        assertTrue(faulted.exit != 0,
                "A detected dangling reference must fail the process, not just log. Exit was 0.");
    }

    private static final class Run {
        final int exit;
        final String output;

        Run(int exit, String output) {
            this.exit = exit;
            this.output = output;
        }
    }

    private Run run(Path executable, Path workingDir, Map<String, String> env) throws Exception {
        ProcessBuilder builder = new ProcessBuilder(executable.toString());
        builder.directory(workingDir.toFile());
        // Both halves of this test are decided by environment variables, and a
        // developer debugging the collector has exactly those variables exported
        // (CN1_GC_VERIFY_SOFT downgrades the abort the faulted half asserts on,
        // CN1_GC_FAULT injects the defect the clean half asserts is absent). An
        // inherited knob would invert a result rather than fail loudly, so the
        // child starts from a known state and gets only what this test sets.
        builder.environment().keySet().removeIf(key -> key.startsWith("CN1_"));
        builder.environment().putAll(env);
        builder.redirectErrorStream(true);
        Process process = builder.start();
        String output;
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
            output = reader.lines().collect(Collectors.joining("\n"));
        }
        return new Run(process.waitFor(), output);
    }

    /** Completed verify passes, from the summary the verified build prints at exit. */
    private long verifyPasses(String output) {
        for (String line : output.split("\\R")) {
            int at = line.indexOf("SUMMARY passes=");
            if (at >= 0) {
                String rest = line.substring(at + "SUMMARY passes=".length());
                int end = 0;
                while (end < rest.length() && Character.isDigit(rest.charAt(end))) {
                    end++;
                }
                if (end > 0) {
                    return Long.parseLong(rest.substring(0, end));
                }
            }
        }
        return 0;
    }

    /** The verifier's own report is the useful part of a failure message. */
    private String violationExcerpt(String output) {
        StringBuilder sb = new StringBuilder();
        String[] lines = output.split("\\R");
        for (int i = 0; i < lines.length && sb.length() < 4000; i++) {
            if (lines[i].contains("GC-VERIFY")) {
                sb.append(lines[i]).append('\n');
                for (int j = i + 1; j < lines.length && j <= i + 4 && lines[j].startsWith("      "); j++) {
                    sb.append(lines[j]).append('\n');
                }
            }
        }
        return sb.length() == 0 ? "(no [GC-VERIFY] report in the output)" : sb.toString();
    }

    private String tail(String output) {
        String[] lines = output.split("\\R");
        int from = Math.max(0, lines.length - 25);
        return String.join("\n", Arrays.copyOfRange(lines, from, lines.length));
    }

    private String loadAppSource(String appName) throws Exception {
        java.io.InputStream in = GcHeapIntegrityIntegrationTest.class
                .getResourceAsStream("/com/codename1/tools/translator/" + appName + ".java");
        assertNotNull(in, appName + ".java test resource should exist");
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            return reader.lines().collect(Collectors.joining("\n")) + "\n";
        }
    }

    private String runJavaMain(CompilerHelper.CompilerConfig config, Path classesDir, Path javaApiDir,
                               String appName) throws Exception {
        String javaExe = config.jdkHome.resolve("bin").resolve("java").toString();
        if (System.getProperty("os.name").toLowerCase().contains("win")) {
            javaExe += ".exe";
        }
        // "reference" tells the app it is the JVM run: the collector handshake it uses to place
        // its hazards inside a mark is a ParparVM symbol, and this run has neither that collector
        // nor any reason to synchronize with one -- it exists only to say what the program
        // computes. The translated run below gets no argument and uses the handshake.
        ProcessBuilder pb = new ProcessBuilder(javaExe, "-cp",
                classesDir + System.getProperty("path.separator") + javaApiDir, appName,
                "reference");
        pb.redirectErrorStream(true);
        Process process = pb.start();
        String output;
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
            output = reader.lines().collect(Collectors.joining("\n"));
        }
        assertEquals(0, process.waitFor(), "JVM run should exit cleanly. Output: " + output);
        return output;
    }

    private String extractLine(String output, String prefix) {
        for (String line : output.split("\\R")) {
            if (line.startsWith(prefix)) {
                return line.trim();
            }
        }
        return "";
    }

    private CompilerHelper.CompilerConfig selectCompiler() {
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
        final java.io.IOException[] firstFailure = new java.io.IOException[1];
        try (java.util.stream.Stream<Path> walk = Files.walk(root)) {
            walk.sorted(java.util.Comparator.reverseOrder()).forEach(p -> {
                try {
                    Files.deleteIfExists(p);
                } catch (java.io.IOException e) {
                    if (firstFailure[0] == null) {
                        firstFailure[0] = e;
                    }
                }
            });
        } catch (java.io.IOException e) {
            if (firstFailure[0] == null) {
                firstFailure[0] = e;
            }
        }
        if (firstFailure[0] != null) {
            System.err.println("GcHeapIntegrityIntegrationTest: temp cleanup incomplete under "
                    + root + " (first failure: " + firstFailure[0] + ")");
        }
    }


}
