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
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * The uncooperative-mutator gate for the collector (issue #5537).
 *
 * <p>The mark phase stops each lightweight thread by raising {@code threadBlockedByGC} and
 * spinning on {@code threadActive}, and the translator emits no safepoint polls in
 * generated code -- not on method entry, not on loop back-edges. Every safepoint lives
 * inside a runtime function, so a Java loop that allocates nothing and enters no contended
 * monitor reaches none of them and that spin never ends. The reporter's debugger caught it
 * at {@code totalwait = 609491500} microseconds -- ten minutes with the whole VM stopped
 * behind one compute loop, because every other thread parks at its next allocation waiting
 * for a cycle that can never start.</p>
 *
 * <p>{@code cn1_globals.m} now bounds that spin at {@code CN1_GC_SAFEPOINT_WAIT_MAX_US} and
 * then freezes the thread with the same SIGUSR2 stop the collector already uses for genuine
 * native threads. This gate asserts the outcome and the mechanism, and then rebuilds the
 * same translated project with the escalation compiled out ({@code -DCN1_GC_NO_FORCE_STOP})
 * and requires both to fail -- a gate that has never been watched failing proves
 * nothing.</p>
 *
 * <p>Every threshold is a RATIO of the workload's own two measurements rather than a
 * wall-clock constant, because the failure is "a mutator was stalled for as long as the
 * spinner ran" and that duration is whatever the machine makes it. See
 * {@code GcUncooperativeThreadApp} for how the two are produced.</p>
 */
@Tag("benchmark")
class GcUncooperativeThreadIntegrationTest {

    /**
     * Share of the spin a mutator may be stalled for when the escalation works. The stall
     * it should actually see is one safepoint bound (CN1_GC_SAFEPOINT_WAIT_MAX_US, 250ms)
     * plus a mark, repeated per cycle -- so this is loose on purpose. The two regimes are
     * "a fraction of a second" and "the entire spin", and a threshold tight enough to
     * flake would be measuring the machine rather than the bug.
     *
     * <p>Measured on this arm: 0.06 alone, 0.13 with the whole benchmark suite running in
     * parallel on the same host. The ablation arm measures 0.98-1.00 in both, so the two
     * are separated by roughly an order of magnitude and the margin here is deliberate
     * headroom for a loaded runner rather than a number tuned against one.</p>
     */
    private static final double MAX_STALL_SHARE_FIXED = 0.25;

    /**
     * Absolute ceiling on the stall, used when the share above would be tighter.
     *
     * <p>The share assumes the spin lasts about the six seconds the fixture calibrates
     * for. The stall does not scale with it: it is the collector's detection latency,
     * which is a fixed 250ms per forced stop, so a shorter spin makes the same stall a
     * larger SHARE without anything having got worse. Four consecutive runs of this
     * branch, one failing:</p>
     *
     * <pre>
     *   spinMs 2067  stallMs 580  share 0.28  FAILED
     *   spinMs 2790  stallMs 650  share 0.23  passed
     *   spinMs 4844  stallMs 558  share 0.12  passed
     *   spinMs 5539  stallMs 619  share 0.11  passed
     * </pre>
     *
     * <p>The run that failed stalled LESS than one that passed. What separated them was
     * how long the spinner happened to run, which is not what this gate is about and not
     * something it controls. So the allowance is whichever is larger, and the ablation
     * arm still misses it by more than three times: it measures 6100-6400ms.</p>
     */
    private static final long MAX_STALL_MS_FIXED = 2000;

    /**
     * Share of the spin the ABLATION arm must exceed. A wedged VM stalls the allocator
     * from whenever the first cycle starts until the spinner ends, so the only thing that
     * keeps this below 1.0 is how long the workload takes to get going -- measured 0.98
     * and 1.00. Set at half that, because this half of the gate only has to establish
     * that the wedge still reproduces, not to measure it.
     */
    private static final double MIN_STALL_SHARE_FAULTED = 0.5;

    /**
     * Floor on the spin itself. Below this the ratios above stop separating anything: a
     * spin shorter than a collection cycle cannot express a stall that lasts one. The
     * fixture calibrates for 6s, so this only catches a machine or a build on which the
     * calibration collapsed.
     */
    private static final long MIN_SPIN_MS = 2000;

    /**
     * Ceiling on one translated run. The ablation arm's spinner is bounded by an iteration
     * count, so even a fully wedged VM finishes -- but reading the child to EOF on this
     * thread would still hang the fork if that ever stopped being true.
     */
    private static final long VM_RUN_TIMEOUT_SECONDS = 600;

    /** What the collector prints when it has to shoot a mutator. */
    private static final String FORCE_STOP_MARKER = "force-stopped thread";

    @Test
    void aComputeOnlyThreadDoesNotStallEverybodyElse() throws Exception {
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
        // The escalation needs POSIX signals, so CN1_GC_CAN_FORCE_STOP is deliberately not
        // defined on Windows and the runtime keeps the unbounded cooperative wait there.
        // The fixed arm therefore cannot emit the force-stop marker on Windows and this
        // gate would fail for a reason that says nothing about the code under test. Skipped
        // rather than weakened: the assertions are what make it a gate, and the platform
        // that can satisfy them is the platform the feature exists on.
        org.junit.jupiter.api.Assumptions.assumeFalse(CompilerHelper.isWindows(),
                "The forced-stop escalation is not compiled on Windows (no POSIX signals),"
                        + " so there is nothing for this gate to assert there.");

        Path sourceDir = Files.createTempDirectory("gc-uncoop-sources");
        Path classesDir = Files.createTempDirectory("gc-uncoop-classes");
        Path javaApiDir = Files.createTempDirectory("gc-uncoop-javaapi");
        tempDirs.add(sourceDir);
        tempDirs.add(classesDir);
        tempDirs.add(javaApiDir);

        Path source = sourceDir.resolve("GcUncooperativeThreadApp.java");
        Files.write(source, loadAppSource().getBytes(StandardCharsets.UTF_8));

        CompilerHelper.CompilerConfig config = selectCompiler();
        if (config == null) {
            fail("No compatible compiler available for the GC uncooperative-thread test");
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
                "GcUncooperativeThreadApp should compile. " + CompilerHelper.getLastErrorLog());

        String javaResult = extractLine(runJavaMain(config, classesDir, javaApiDir), "RESULT=");
        assertTrue(javaResult.startsWith("RESULT="), "JavaSE should produce RESULT=");

        CompilerHelper.copyDirectory(javaApiDir, classesDir);
        Path outputDir = Files.createTempDirectory("gc-uncoop-output");
        tempDirs.add(outputDir);
        CleanTargetIntegrationTest.runTranslator(classesDir, outputDir, "GcUncooperativeThreadApp");
        Path distDir = outputDir.resolve("dist");
        Path cmakeLists = distDir.resolve("CMakeLists.txt");
        assertTrue(Files.exists(cmakeLists), "Translator should emit a CMake project");
        CleanTargetIntegrationTest.replaceLibraryWithExecutableTarget(
                cmakeLists, "GcUncooperativeThreadApp-src");

        // ---- 1. the gate ------------------------------------------------------
        Path fixedExe = build(distDir, tempDirs, "fixed", "");
        Run fixed = run(fixedExe, distDir);
        assertEquals(0, fixed.exit, "The workload must finish. Output: " + tail(fixed.output));
        assertTrue(fixed.output.contains("GC_UNCOOPERATIVE_DONE"),
                "The workload should run to completion. Output: " + tail(fixed.output));
        assertEquals(javaResult, extractLine(fixed.output, "RESULT="),
                "JavaSE and ParparVM should agree on the workload result");

        long fixedSpin = value(fixed.output, "SPINMS=");
        long fixedStall = value(fixed.output, "MAXSTALL=");
        report("fixed", fixedSpin, fixedStall, fixed.output.contains(FORCE_STOP_MARKER));
        assertTrue(fixedSpin >= MIN_SPIN_MS,
                "The spin only lasted " + fixedSpin + "ms, so the stall ratio below compared"
                        + " nothing. Output: " + tail(fixed.output));

        // MECHANISM: the collector had to shoot the spinner. Without this the outcome check
        // would also pass on a VM where the spinner happened to reach a safepoint for some
        // unrelated reason, and the gate would quietly stop testing the escalation.
        assertTrue(fixed.output.contains(FORCE_STOP_MARKER),
                "The collector never reported a forced stop, so the spinner parked on its own"
                        + " and this run did not exercise the escalation at all. Output: "
                        + tail(fixed.output));

        // OUTCOME: nobody waited for the spinner. Whichever allowance is larger --
        // see MAX_STALL_MS_FIXED for why a short spin makes the share alone lie.
        long stallAllowance = Math.max((long)(fixedSpin * MAX_STALL_SHARE_FIXED),
                MAX_STALL_MS_FIXED);
        assertTrue(fixedStall <= stallAllowance,
                "A mutator was stalled " + fixedStall + "ms of a " + fixedSpin + "ms spin ("
                        + "share " + share(fixedStall, fixedSpin) + ", allowed " + stallAllowance
                        + "ms), i.e. it spent the spin waiting"
                        + " for a collector waiting for a thread that reaches no safepoint."
                        + " Output: " + tail(fixed.output));

        // SCREENSHOT HASH: the CN1SS harness hashes every multi-MB PNG on the EDT with a
        // per-byte loop that reaches no safepoint (see fnv1a64Hex in the app). Unparked,
        // a collection that starts during a call waits for the call to end or for the
        // 250ms forced stop, and the allocating thread waits with it, so its worst stall
        // tracks the length of one hash call. The translator parks that loop
        // (LoopParking: it allocates, calls and loads no reference), so the collector
        // signal-stops it for its roots instead of waiting, and the stall is the baseline
        // GC pause. The app requests a collection at the start of every call (and of
        // every baseline window), so every call holds one, and hashes enough bytes to
        // outlive the forced-stop bound, so an unparked call is force-stopped every time.
        // The hash phase runs in a process of its own (the app's "hash" argument), so the
        // collector's count of forced stops starts from zero there. It prints a marker only
        // when that process-wide count reaches a power of two, and after the spin phase the
        // count stood anywhere from 4 to past 16 -- twelve unparked stops from 16 to 19
        // reach no power of two and print nothing, which failed part 3 on both CI legs.
        Run fixedHash = run(fixedExe, distDir, "hash");
        assertEquals(0, fixedHash.exit, "The hash phase must finish. Output: " + tail(fixedHash.output));
        Hash parked = hash("parked", fixedHash.output);
        // The mechanism, and the assertion that discriminates: part 3 shows it FAILS on
        // the same app translated with parking off. Counted between HASHPHASE and HASHEND
        // only. A marker names the native thread id, which Java cannot read, so a stop of the
        // ALLOCATING thread -- one the OS deschedules for 250ms on a loaded runner -- counts
        // here too, whatever the translator did. The bound therefore allows a few: an
        // unparked hasher is stopped on every one of its twelve calls, and part 3 requires
        // the same bound to fail there.
        assertTrue(parked.forcedInPhase < PARKED_MAX_FORCED_IN_PHASE,
                "The collector force-stopped threads " + parked.forcedInPhase + "+ times during"
                        + " the hash phase, so the hash loop was not parked. Output: "
                        + tail(fixedHash.output));
        // The outcome. The baseline is the same allocation loop and the same collections
        // with no hasher, i.e. this machine's own pause; the hash may add a quarter of a
        // call. NOT a discriminator on its own: translated with parking off, the excess
        // over baseline measured 0.16 of a call at 172ms calls and 0.09-0.53 across five
        // runs at 400ms+, so an unparked arm can pass this too. Only the forced-stop
        // assertions separate the arms.
        assertTrue(parked.stall <= parked.base + parked.call / 4,
                "An allocating thread was stalled " + parked.stall + "ms (baseline " + parked.base
                        + "ms) while another thread"
                        + " hashed a large byte[] in " + parked.call + "ms calls: the collector"
                        + " waited for a loop that reaches no safepoint. Output: "
                        + tail(fixedHash.output));
        // Last, so that a run translated with parking off fails on the outcome above
        // rather than here: the loop this part is about really was bracketed.
        assertTrue(hashBody(distDir).contains("CN1_LOOP_PARK("),
                "fnv1a64Hex was not translated as a parked loop, so this arm measured nothing.");

        // ---- 2. proof that the gate can fail ----------------------------------
        Run faulted = run(build(distDir, tempDirs, "faulted", "-DCN1_GC_NO_FORCE_STOP"), distDir);
        assertEquals(0, faulted.exit,
                "The ablation build must still finish -- its spinner is bounded by an"
                        + " iteration count. Output: " + tail(faulted.output));
        long faultedSpin = value(faulted.output, "SPINMS=");
        long faultedStall = value(faulted.output, "MAXSTALL=");
        report("faulted", faultedSpin, faultedStall, faulted.output.contains(FORCE_STOP_MARKER));
        assertTrue(faultedSpin >= MIN_SPIN_MS,
                "The ablation arm's spin only lasted " + faultedSpin + "ms. Output: "
                        + tail(faulted.output));
        assertFalse(faulted.output.contains(FORCE_STOP_MARKER),
                "-DCN1_GC_NO_FORCE_STOP still reported a forced stop, so the ablation did not"
                        + " remove the thing part 1 asserts. Output: " + tail(faulted.output));
        assertTrue(faultedStall >= faultedSpin * MIN_STALL_SHARE_FAULTED,
                "Without the escalation a mutator was stalled only " + faultedStall + "ms of a "
                        + faultedSpin + "ms spin (share " + share(faultedStall, faultedSpin) + "). The"
                        + " wedge did not reproduce, so part 1 proved nothing -- the workload"
                        + " has stopped reaching the state it is meant to create. Output: "
                        + tail(faulted.output));

        // ---- 3. proof that the hash gate can fail ------------------------------
        // The same app translated with loop parking OFF, and nothing else different:
        // the default C flags, so the forced stop is still compiled in. Its hash phase
        // must be force-stopped -- otherwise part 1's "no forced stop" passes whether or
        // not the loop is parked, and proves nothing.
        Path unparkedOut = Files.createTempDirectory("gc-uncoop-output-unparked");
        tempDirs.add(unparkedOut);
        String savedPark = System.getProperty("parparvm.parkLoops");
        System.setProperty("parparvm.parkLoops", "false");
        try {
            CleanTargetIntegrationTest.runTranslator(classesDir, unparkedOut, "GcUncooperativeThreadApp");
        } finally {
            if (savedPark == null) {
                System.clearProperty("parparvm.parkLoops");
            } else {
                System.setProperty("parparvm.parkLoops", savedPark);
            }
        }
        Path unparkedDist = unparkedOut.resolve("dist");
        CleanTargetIntegrationTest.replaceLibraryWithExecutableTarget(
                unparkedDist.resolve("CMakeLists.txt"), "GcUncooperativeThreadApp-src");
        assertFalse(hashBody(unparkedDist).contains("CN1_LOOP_PARK("),
                "-Dparparvm.parkLoops=false still parked fnv1a64Hex, so this arm is not a control.");
        Run unparkedRun = run(build(unparkedDist, tempDirs, "unparked", ""), unparkedDist, "hash");
        assertEquals(0, unparkedRun.exit, "The unparked build must finish. Output: "
                + tail(unparkedRun.output));
        Hash unparked = hash("unparked", unparkedRun.output);
        assertTrue(unparked.forcedInPhase >= UNPARKED_MIN_FORCED_IN_PHASE,
                "With loop parking off the collector force-stopped threads only "
                        + unparked.forcedInPhase + " times while twelve " + unparked.minCall
                        + "ms+ hash calls ran with a collection requested at each start, so part"
                        + " 1's bound would pass on an unparked loop too. Output: "
                        + tail(unparkedRun.output));
    }

    // Read from the "(N so far)" of the last marker inside the hash phase, so a count the
    // collector reached without printing is read as the power of two below it. ONE split
    // for both arms, since part 3 only has to show that part 1's bound fails unparked: a
    // parked hasher is never stopped and the allocating thread's rare OS-descheduled stops
    // stay at 3 or fewer (printing at most 2); an unparked hasher holds a collection past
    // the 250ms bound on each of twelve calls (a mark of 8 measured on an M-series Mac), so
    // a run where several escalations time out (stopErr=-1, retried every 250ms) still
    // reaches 4.
    private static final long PARKED_MAX_FORCED_IN_PHASE = 4;
    private static final long UNPARKED_MIN_FORCED_IN_PHASE = PARKED_MAX_FORCED_IN_PHASE;

    /** The app's fnv1a64Hex over the app's fill of {@code n} bytes, computed here on the JVM. */
    private static String expectedHash(int n) {
        long h = 0xcbf29ce484222325L;
        for (int i = 0; i < n; i++) {
            int b = (byte) (i * 131 + (i >>> 9));
            h ^= b & 0xff;
            h *= 0x100000001b3L;
        }
        StringBuilder sb = new StringBuilder(16);
        for (int i = 60; i >= 0; i -= 4) {
            int nib = (int) ((h >>> i) & 0xf);
            sb.append((char) (nib < 10 ? '0' + nib : 'a' + (nib - 10)));
        }
        return sb.toString();
    }

    /** One arm's screenshot-hash figures, printed on every run like the spin figures. */
    private static final class Hash {
        final long call;
        final long base;
        final long stall;
        final long minCall;
        // Forced stops between HASHPHASE and HASHEND, as the last marker there counts them.
        final long forcedInPhase;

        Hash(long call, long base, long stall, long minCall, long forcedInPhase) {
            this.call = call;
            this.base = base;
            this.stall = stall;
            this.minCall = minCall;
            this.forcedInPhase = forcedInPhase;
        }
    }

    /**
     * Shortest call either arm may have: CN1_GC_SAFEPOINT_WAIT_MAX_US (250ms, the
     * runtime's own bound) plus 100ms for the collection requested at the call's start
     * to reach the hasher -- a cycle already running when it is requested delays it. At
     * 257-316ms calls one unparked run saw no forced stop at all; at 405ms+ every run did.
     * The app hashes enough bytes for this; a machine fast enough to beat it is reported
     * here rather than letting the forced-stop assertions pass vacuously.
     */
    private static final long MIN_HASH_CALL_MS = 350;

    private Hash hash(String arm, String output) {
        int phase = output.indexOf("HASHPHASE");
        assertTrue(phase >= 0, "No HASHPHASE marker. Output: " + tail(output));
        int end = output.indexOf("HASHEND", phase);
        assertTrue(end >= 0, "No HASHEND marker. Output: " + tail(output));
        Hash h = new Hash(value(output, "HASHCALLMS="), value(output, "BASESTALL="),
                value(output, "HASHSTALL="), value(output, "HASHCALLMINMS="),
                forcedStops(output.substring(phase, end)));
        // The loop computes what HotSpot computes, parked or not.
        int bytes = (int) value(output, "HASHBYTES=");
        assertEquals("HASHRESULT=" + expectedHash(bytes), extractLine(output, "HASHRESULT="),
                "The " + arm + " arm's fnv1a64Hex disagrees with the JVM over " + bytes + " bytes."
                        + " Output: " + tail(output));
        System.out.println("[GC-UNCOOP] hash arm=" + arm + " bytes=" + value(output, "HASHBYTES=")
                + " callMs=" + h.minCall + ".." + h.call + " baseStallMs=" + h.base
                + " stallMs=" + h.stall + " excess=" + share(h.stall - h.base, h.call)
                + " forcedStop=" + h.forcedInPhase);
        assertTrue(h.minCall >= MIN_HASH_CALL_MS,
                "The " + arm + " arm's shortest hash call took " + h.minCall + "ms, not clearly"
                        + " longer than the 250ms forced-stop bound, so whether the collector"
                        + " had to force-stop it says nothing. Output: " + tail(output));
        return h;
    }

    /** The highest "(N so far)" among the forced-stop markers in {@code text}, 0 for none. */
    static long forcedStops(String text) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile(
                FORCE_STOP_MARKER + " .*?\\((\\d+) so far\\)").matcher(text);
        long most = 0;
        while (m.find()) {
            most = Math.max(most, Long.parseLong(m.group(1)));
        }
        return most;
    }

    /** The generated C body of fnv1a64Hex in a translated project. */
    private static String hashBody(Path dist) throws Exception {
        Path c;
        try (java.util.stream.Stream<Path> walk = Files.walk(dist)) {
            c = walk.filter(p -> p.getFileName().toString().equals("GcUncooperativeThreadApp.c"))
                    .findFirst().orElse(null);
        }
        assertNotNull(c, "No GcUncooperativeThreadApp.c under " + dist);
        String src = new String(Files.readAllBytes(c), StandardCharsets.UTF_8);
        String name = "GcUncooperativeThreadApp_fnv1a64Hex___";
        for (int at = src.indexOf(name); at >= 0; at = src.indexOf(name, at + 1)) {
            int eol = src.indexOf('\n', at);
            if (eol > 0 && src.substring(at, eol).trim().endsWith("{")) {
                int end = src.indexOf("\n}\n", eol);
                return src.substring(at, end < 0 ? src.length() : end);
            }
        }
        fail("No definition of fnv1a64Hex in " + c);
        return "";
    }

    /**
     * Both arms are printed on every run, passing or failing. The gate's whole claim is a
     * comparison between two numbers, and a comparison nobody can read afterwards is an
     * assertion on trust -- the same reason the steady-state gate prints its series.
     */
    private static void report(String arm, long spinMs, long stallMs, boolean forced) {
        System.out.println("[GC-UNCOOP] arm=" + arm + " spinMs=" + spinMs + " maxStallMs="
                + stallMs + " stallShare=" + share(stallMs, spinMs) + " forcedStop=" + forced);
    }

    private static String share(long part, long whole) {
        if (whole <= 0) {
            return "n/a";
        }
        return String.format("%.2f", (double) part / whole);
    }

    private static long value(String output, String prefix) {
        for (String line : output.split("\\R")) {
            if (line.startsWith(prefix)) {
                try {
                    return Long.parseLong(line.substring(prefix.length()).trim());
                } catch (NumberFormatException e) {
                    return -1;
                }
            }
        }
        return -1;
    }

    /** One build of the already-translated project, with its own flags and build dir. */
    private Path build(Path distDir, List<Path> tempDirs, String name, String cFlags) throws Exception {
        Path buildDir = Files.createTempDirectory("gc-uncoop-build-" + name);
        tempDirs.add(buildDir);
        List<String> cmake = new ArrayList<>(Arrays.asList(
                "cmake", "-S", distDir.toString(), "-B", buildDir.toString(),
                "-DCMAKE_BUILD_TYPE=Release"));
        cmake.addAll(CompilerHelper.cmakeToolchainArgs());
        // CMAKE_C_FLAGS composes with the target's own options, so the mandatory
        // -fwrapv / -fno-strict-aliasing the generated project adds are kept.
        cmake.add(CompilerHelper.cFlagsArg(cFlags));
        CleanTargetIntegrationTest.runCommand(cmake, distDir);
        CleanTargetIntegrationTest.runCommand(
                Arrays.asList("cmake", "--build", buildDir.toString()), distDir);
        Path exe = buildDir.resolve(CompilerHelper.executableName("GcUncooperativeThreadApp"));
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

    private Run run(Path executable, Path workingDir, String... args) throws Exception {
        List<String> command = new ArrayList<>();
        command.add(executable.toString());
        command.addAll(Arrays.asList(args));
        ProcessBuilder builder = new ProcessBuilder(command);
        builder.directory(workingDir.toFile());
        // A developer debugging the collector has CN1_* knobs exported, and several of them
        // would invert this result rather than fail loudly. Start from a known state.
        builder.environment().keySet().removeIf(key -> key.startsWith("CN1_"));
        builder.redirectErrorStream(true);
        final Process process = builder.start();

        // Drained concurrently: a child that fills the pipe buffer blocks in write() while
        // we block in waitFor(), and a wedged collector is precisely what this gate is
        // about -- blocking on EOF would turn a caught regression into a hung build.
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
                // The stream ends abruptly when a timed-out child is destroyed; whatever was
                // captured before that is exactly what should be reported.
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
        assertTrue(exited,
                "The workload did not finish within " + VM_RUN_TIMEOUT_SECONDS + "s. For this"
                        + " gate that is a result and not an infrastructure problem. Output so"
                        + " far:\n" + tail(output));
        return new Run(exited ? process.exitValue() : -1, output);
    }

    private String tail(String output) {
        String[] lines = output.split("\\R");
        int from = Math.max(0, lines.length - 25);
        return String.join("\n", Arrays.copyOfRange(lines, from, lines.length));
    }

    private String loadAppSource() throws Exception {
        java.io.InputStream in = GcUncooperativeThreadIntegrationTest.class
                .getResourceAsStream("/com/codename1/tools/translator/GcUncooperativeThreadApp.java");
        assertNotNull(in, "GcUncooperativeThreadApp.java test resource should exist");
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            return reader.lines().collect(Collectors.joining("\n")) + "\n";
        }
    }

    private String runJavaMain(CompilerHelper.CompilerConfig config, Path classesDir, Path javaApiDir)
            throws Exception {
        String javaExe = config.jdkHome.resolve("bin").resolve("java").toString();
        if (System.getProperty("os.name").toLowerCase().contains("win")) {
            javaExe += ".exe";
        }
        ProcessBuilder pb = new ProcessBuilder(javaExe, "-cp",
                classesDir + System.getProperty("path.separator") + javaApiDir,
                "GcUncooperativeThreadApp");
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
        try (java.util.stream.Stream<Path> walk = Files.walk(root)) {
            walk.sorted(java.util.Comparator.reverseOrder()).forEach(p -> {
                try {
                    Files.deleteIfExists(p);
                } catch (java.io.IOException ignored) {
                    // best effort; the OS reclaims the temp tree
                }
            });
        } catch (java.io.IOException ignored) {
            // best effort
        }
    }


}
