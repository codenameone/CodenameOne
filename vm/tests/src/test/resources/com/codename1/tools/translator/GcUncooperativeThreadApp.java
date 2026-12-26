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

/**
 * The uncooperative-mutator half of issue #5537: what happens to everybody else while one
 * thread runs code that reaches no GC safepoint.
 *
 * <p>ParparVM's mark phase stops each lightweight thread cooperatively -- it raises
 * {@code threadBlockedByGC} and then spins on {@code threadActive} until the thread parks
 * itself -- and the translator emits no safepoint polls in generated code, neither on
 * method entry nor on loop back-edges. Every safepoint lives inside a runtime function:
 * the allocator handshakes, contended {@code monitorEnter}, {@code Thread.sleep}, and the
 * native-call bracket. A Java loop that allocates nothing and enters no contended monitor
 * therefore reaches no safepoint at all, and the collector's spin never ends -- taking
 * every other thread with it, because they park at their next allocation waiting for a
 * cycle that can never start. The reporter's debugger caught the collector ten minutes
 * into that spin while a game-tree search ran a compute-only evaluation loop.</p>
 *
 * <p>The shape here is that reduced to its two essential threads:</p>
 *
 * <ul>
 * <li><b>A spinner</b> that runs one uninterrupted long-arithmetic loop. No allocation, no
 *     monitor, no native call -- so on a VM without the escalation it is unstoppable for
 *     its whole duration.</li>
 * <li><b>An allocator</b> that churns small objects and times every chunk, reporting the
 *     LONGEST it was ever stalled. That number is the whole measurement: a mutator blocked
 *     behind a collector blocked behind the spinner.</li>
 * </ul>
 *
 * <p>Both figures are printed, and the gate compares them against each other rather than
 * against a wall-clock constant: {@code MAXSTALL} is a small fraction of {@code SPINMS}
 * when the collector can force the spinner to stop, and essentially all of it when it
 * cannot. Self-calibrating, so one pair of thresholds holds on a fast developer machine
 * and a slow CI runner alike.</p>
 *
 * <p>The spin length is calibrated at runtime for the same reason -- a fixed iteration
 * count is seconds on one machine and milliseconds on another, and a spin shorter than a
 * collection cycle cannot express the failure. Calibration runs BEFORE the allocator
 * starts, so it measures the machine rather than the contention.</p>
 *
 * <p>Note that the allocator cannot escape the wedge by finishing early: once the
 * collector is stuck on the spinner, the allocator blocks at its next page acquisition and
 * stays there until the spinner ends. Its chunk count therefore only has to be enough to
 * still be running when the spin begins.</p>
 *
 * <p>Declares no natives and uses no Codename One API, so a stock JVM runs it unchanged
 * and {@code RESULT} can be compared across the two. {@code RESULT} deliberately excludes
 * everything derived from the calibration, which is wall-clock dependent and so differs
 * between any two runs. On a stock JVM the spinner is stoppable by construction (HotSpot
 * polls at loop back-edges), which is the behaviour this gate asks ParparVM to
 * approximate.</p>
 */
public class GcUncooperativeThreadApp {

    /** How long the uninterruptible spin should last. Comfortably longer than a collection
     *  cycle on any runner, so a wedge is unmistakable next to a legitimate GC pause. */
    private static final long TARGET_SPIN_MS = 6000;

    /** Iterations used to measure the machine before sizing the real spin. Large enough to
     *  take milliseconds rather than to be swallowed by clock granularity. */
    private static final long CALIBRATE_ITERS = 20000000L;

    /** Floor on the calibrated spin, in case the calibration lands inside one clock tick. */
    private static final long MIN_SPIN_ITERS = 200000000L;

    /** Objects per timed chunk on the allocator. A chunk has to cross several BiBOP page
     *  acquisitions -- the page acquire is where the allocator's own safepoint lives, so a
     *  chunk that fitted inside one page would never park and would time nothing. */
    private static final int CHUNK_OBJECTS = 20000;

    /** Timed chunks. The measurement is a MAXIMUM, so this only has to keep the allocator
     *  running into the spin; see the class comment on why it cannot finish during one. */
    private static final int CHUNKS = 1500;

    /** Retained set, so the collector has something real to trace and cycles cost time. */
    private static final int LIVE_SET = 4000;

    /** A small reference-carrying object: reaches the mark worklist, unlike a leaf. */
    private static final class Node {
        Node next;
        long a;
        long b;

        Node(Node next, long a) {
            this.next = next;
            this.a = a;
            this.b = a * 31;
        }
    }

    /** Iterations for the spin, published before the spinner starts. */
    private static long spinIterations;

    /** Written by the spinner, read only after join. */
    private static volatile long spinResult;
    private static volatile long spinMillis;

    /** Held so the retained set cannot be optimized into nothing. */
    private static Node[] liveSet;

    /**
     * The unstoppable loop. Pure long arithmetic on locals: no allocation (so no allocator
     * handshake), no monitor, no native call, and on ParparVM no back-edge poll either.
     * Deliberately NOT split into chunks with a check between them -- a chunk boundary that
     * touches the runtime is a safepoint, and the point of this method is to have none.
     */
    // ---- screenshot-hash phase --------------------------------------------------
    // fnv1a64Hex below is the CN1SS screenshot harness's hash
    // (scripts/hellocodenameone/.../Cn1ssDeviceRunnerHelper.fnv1a64Hex and the
    // fidelity-app copy), kept verbatim so this phase measures the shape that runs on
    // the EDT for every screenshot: a per-byte loop over a multi-MB PNG that allocates
    // nothing and calls nothing, i.e. reaches no safepoint until it returns. Keep the
    // three copies identical.
    //
    // The buffer is sized at runtime, like the spin, so that every call outlives the
    // collector's 250ms forced-stop bound (CN1_GC_SAFEPOINT_WAIT_MAX_US) on any runner:
    // a collection is requested as each call starts, so an UNPARKED call is then
    // force-stopped every time, and the gate can assert the mechanism (no forced stop
    // when parked, forced stops when not) instead of inferring it from a stall. The
    // target is uncontended; the allocator running beside it only makes calls longer.
    // 400ms past the bound, for the cycle already running as a call starts to end in (see
    // HASH_LIVE_CHUNKS). A machine that hashes MAX_HASH_BYTES sooner makes shorter calls,
    // and marks faster too.
    private static final long TARGET_HASH_CALL_MS = 650;
    private static final int MIN_HASH_BYTES = 4 * 1024 * 1024;
    private static final int MAX_HASH_BYTES = 512 * 1024 * 1024;
    // Enough calls that the gate can take a median of per-call worst stalls: one
    // OS-descheduled chunk must not decide the comparison either way.
    private static final int HASH_CALLS = 12;
    // Chunks the allocator keeps alive during this phase. Few, because marking them is
    // most of a cycle here and a cycle has to be short: the hasher is force-stopped only
    // by a cycle that starts early enough in a call to wait 250ms before it ends, and the
    // cycle that was running when the call began has to finish first. With 64 of them
    // (1.3 million nodes) a slow CI runner took over 300ms to mark, most calls ended
    // before the next cycle had waited long enough, and the unparked arm counted 2 stops
    // for twelve calls. Adding 300ms to every sweep reproduces that.
    private static final int HASH_LIVE_CHUNKS = 4;
    private static volatile long hashCallMillis;
    private static volatile long hashCallMinMillis;
    // Windows (hash calls, or the baseline's sleeps) finished so far in this phase.
    private static volatile int windowsDone;
    private static volatile String hashResult;
    private static int churn;

    static String fnv1a64Hex(byte[] bytes) {
        long h = 0xcbf29ce484222325L;
        long prime = 0x100000001b3L;
        for (int i = 0; i < bytes.length; i++) {
            h ^= bytes[i] & 0xff;
            h *= prime;
        }
        StringBuilder sb = new StringBuilder(16);
        for (int i = 60; i >= 0; i -= 4) {
            int nib = (int) ((h >>> i) & 0xf);
            sb.append((char) (nib < 10 ? '0' + nib : 'a' + (nib - 10)));
        }
        return sb.toString();
    }

    private static final class Hasher implements Runnable {
        private final byte[] data;

        Hasher(byte[] data) {
            this.data = data;
        }

        public void run() {
            String r = null;
            long worst = 0;
            long best = Long.MAX_VALUE;
            for (int c = 0; c < HASH_CALLS; c++) {
                // One collection per call, requested as the call starts. gc() only sets
                // a flag and notifies, so the cycle begins while the loop below runs and
                // every call window holds one: the per-call median cannot be made of
                // calls no collection happened to overlap.
                System.gc();
                long t0 = System.currentTimeMillis();
                r = fnv1a64Hex(data);
                windowsDone = c + 1;
                long dt = System.currentTimeMillis() - t0;
                if (dt > worst) {
                    worst = dt;
                }
                if (dt < best) {
                    best = dt;
                }
            }
            hashCallMillis = worst;
            hashCallMinMillis = best;
            hashResult = r;
        }
    }

    /** The baseline's stand-in for the hasher: the same windows with the same collection
     *  requested at the start of each, and nothing for the collector to wait for. */
    private static final class Sleeper implements Runnable {
        private final long window;

        Sleeper(long window) {
            this.window = window;
        }

        public void run() {
            for (int c = 0; c < HASH_CALLS; c++) {
                System.gc();
                try {
                    Thread.sleep(window);
                } catch (InterruptedException e) {
                    // a shorter window only makes the baseline stricter
                }
                windowsDone = c + 1;
            }
        }
    }

    /** Bytes one hash call should cover to last about TARGET_HASH_CALL_MS here. */
    private static int calibrateHashBytes() {
        byte[] probe = new byte[MIN_HASH_BYTES];
        // The FASTEST of several rounds: one slowed by a busy host would undersize every
        // call, and the forced-stop assertions need every call to be long. Measured: a
        // single 50ms round once sized calls at 257ms where the run before got 405ms.
        double bestBytesPerMs = 0;
        for (int round = 0; round < 5; round++) {
            long hashed = 0;
            long ms;
            long t0 = System.currentTimeMillis();
            do {
                fnv1a64Hex(probe);
                hashed += probe.length;
                ms = System.currentTimeMillis() - t0;
            } while (ms < 40);
            double rate = (double) hashed / ms;
            if (rate > bestBytesPerMs) {
                bestBytesPerMs = rate;
            }
        }
        long bytes = (long) (bestBytesPerMs * TARGET_HASH_CALL_MS);
        if (bytes < MIN_HASH_BYTES) {
            bytes = MIN_HASH_BYTES;
        }
        if (bytes > MAX_HASH_BYTES) {
            bytes = MAX_HASH_BYTES;
        }
        return (int) bytes;
    }

    /**
     * Allocates while {@code worker} runs its HASH_CALLS windows and returns the median,
     * over windows, of the worst chunk this thread waited for during each one. A stall
     * the collector spends waiting for an unparked hash recurs in every call, while a
     * one-off (an OS deschedule, one slow cycle) moves one entry only.
     */
    private static long stallDuring(Thread worker, Node[] live) throws InterruptedException {
        long[] perWindow = new long[HASH_CALLS];
        while (worker.isAlive()) {
            long t0 = System.currentTimeMillis();
            int first = windowsDone;
            Node head = null;
            for (int i = 0; i < CHUNK_OBJECTS; i++) {
                head = new Node(head, churn * 31L + i);
            }
            live[churn % live.length] = head;
            churn++;
            long dt = System.currentTimeMillis() - t0;
            // Charge the stall to every window it overlapped: a chunk the collector held
            // across several unparked calls is the hazard in each of them, and a call
            // that started no chunk of its own must not read as a 0ms stall.
            int last = windowsDone;
            for (int c = first; c <= last && c < HASH_CALLS; c++) {
                if (dt > perWindow[c]) {
                    perWindow[c] = dt;
                }
            }
        }
        worker.join();
        return median(perWindow);
    }

    // Read through a static so the translator's loop parking (LoopParking) does NOT
    // take this loop: it is the uncooperative thread the escalation is measured on.
    // A static read reaches no safepoint, so the loop is exactly as uncooperative.
    private static int burnShift = 7;

    private static long burn(long iterations) {
        long a = 1;
        for (long i = 0; i < iterations; i++) {
            a = a * 31 + i;
            a ^= (a >>> burnShift);
        }
        return a;
    }

    private static final class Spinner implements Runnable {
        public void run() {
            long t0 = System.currentTimeMillis();
            long r = burn(spinIterations);
            spinMillis = System.currentTimeMillis() - t0;
            spinResult = r;
        }
    }

    private static long median(long[] v) {
        long[] s = new long[v.length];
        System.arraycopy(v, 0, s, 0, v.length);
        java.util.Arrays.sort(s);
        return s[s.length / 2];
    }

    public static void main(String[] args) throws Exception {
        // Retained set first: a collection that finds nothing to do finishes instantly and
        // would not hold the allocator long enough for the comparison to mean anything.
        liveSet = new Node[LIVE_SET];
        for (int i = 0; i < LIVE_SET; i++) {
            liveSet[i] = new Node(i > 0 ? liveSet[i - 1] : null, i);
        }

        // "hash" runs the screenshot-hash phase alone, in a process of its own. The gate reads
        // that phase's forced stops from the collector's own markers, which print only when
        // the PROCESS-wide count reaches a power of two. After an unparked spin phase that
        // count stood anywhere from 4 to past 16, so a dozen stops in the hash phase could
        // land between two powers of two and print nothing (16 to 19 plus twelve stays under
        // 32). Started from zero, the phase's own stops are what the markers count.
        if (args != null && args.length > 0 && "hash".equals(args[0])) {
            hashPhase(calibrateHashBytes());
            System.out.println("GC_UNCOOPERATIVE_DONE");
            return;
        }

        // Size the spin against THIS machine, before any contention exists.
        long calStart = System.currentTimeMillis();
        long calAcc = burn(CALIBRATE_ITERS);
        long calMs = System.currentTimeMillis() - calStart;
        long iters = calMs <= 0 ? MIN_SPIN_ITERS : (CALIBRATE_ITERS * TARGET_SPIN_MS) / calMs;
        if (iters < MIN_SPIN_ITERS) {
            iters = MIN_SPIN_ITERS;
        }
        spinIterations = iters;

        Thread spinner = new Thread(new Spinner());
        spinner.start();

        // The allocator. Every chunk is timed; the maximum is the report.
        long maxStallMs = 0;
        long checksum = 0;
        for (int chunk = 0; chunk < CHUNKS; chunk++) {
            long t0 = System.currentTimeMillis();
            Node head = null;
            for (int i = 0; i < CHUNK_OBJECTS; i++) {
                head = new Node(head, chunk * 31L + i);
            }
            checksum += head.b;
            // Read next and a: DeadFieldElimination (#5903) deletes instance fields nothing
            // reads, and with both write-only Node was a leaf, not the reference-carrying
            // object the comment on it promises the mark worklist.
            if (head.next != null) {
                checksum += head.next.a;
            }
            // Keep the retained set churning so marking has real work every cycle.
            liveSet[chunk % LIVE_SET] = new Node(null, chunk);
            long dt = System.currentTimeMillis() - t0;
            if (dt > maxStallMs) {
                maxStallMs = dt;
            }
        }

        spinner.join();

        System.out.println("SPINMS=" + spinMillis);
        System.out.println("MAXSTALL=" + maxStallMs);
        System.out.println("SPINACC=" + spinResult);
        System.out.println("RESULT=" + (checksum ^ calAcc ^ liveSet[0].b));
        System.out.println("GC_UNCOOPERATIVE_DONE");
    }

    private static void hashPhase(int hashBytes) throws InterruptedException {
        // Screenshot-hash phase: one thread hashes a large byte[] the way the harness
        // hashes a PNG while this thread allocates, with one collection requested at the
        // start of every call. HASHSTALL is the median over calls of the longest this
        // thread waited for a chunk of allocations during that call; HASHCALLMS the
        // longest single call. BASESTALL is the same measurement with a sleeper in place
        // of the hasher. The gate compares the three, so it is relative to this machine.
        byte[] png = new byte[hashBytes];
        for (int i = 0; i < hashBytes; i++) {
            png[i] = (byte) (i * 131 + (i >>> 9));
        }
        // After the fill, not before it: the fill is a loop on this thread, and a forced
        // stop landing in it must not count as the hash phase's in either arm.
        System.out.println("HASHPHASE");
        Node[] hashLive = new Node[HASH_LIVE_CHUNKS];
        windowsDone = 0;
        Thread hasher = new Thread(new Hasher(png));
        hasher.start();
        long hashStall = stallDuring(hasher, hashLive);
        // Every forced stop of the hash phase prints between these two markers (stdout
        // is unbuffered on this target, stderr too, so the order is the real one).
        System.out.println("HASHEND");
        long window = hashCallMillis < 1 ? 1 : hashCallMillis;
        windowsDone = 0;
        Thread sleeper = new Thread(new Sleeper(window));
        sleeper.start();
        long baseStall = stallDuring(sleeper, hashLive);
        System.out.println("HASHBYTES=" + hashBytes);
        System.out.println("BASESTALL=" + baseStall);
        System.out.println("HASHCALLMS=" + hashCallMillis);
        System.out.println("HASHCALLMINMS=" + hashCallMinMillis);
        System.out.println("HASHSTALL=" + hashStall);
        System.out.println("HASHRESULT=" + hashResult);
    }
}
