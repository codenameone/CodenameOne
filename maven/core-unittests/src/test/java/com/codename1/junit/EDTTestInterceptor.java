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
package com.codename1.junit;

import com.codename1.ui.CN;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.junit.jupiter.api.extension.InvocationInterceptor;
import org.junit.jupiter.api.extension.ReflectiveInvocationContext;

import java.lang.reflect.Method;
import java.util.concurrent.atomic.AtomicReference;

public class EDTTestInterceptor  implements InvocationInterceptor {

    private static final long DEFAULT_TIMEOUT_MILLIS = 5000;

    @Override
    public void interceptTestMethod(Invocation<Void> invocation,
                                    ReflectiveInvocationContext<Method> ctx,
                                    ExtensionContext ext) throws Throwable {
        CURRENT_TEST.set(testName(ext));
        // Bounded like every other dispatch. This was CN.callSeriallyAndWait,
        // which waits forever: once a previous test had wedged the dispatch
        // thread, a class with no @Timeout (TextFieldCenterAlignmentTest) sat
        // here for 78 minutes until CI cancelled the job.
        dispatch(() -> pretest(ctx.getExecutable().getName()));
        runOnMyThread(invocation);
    }

    @Override
    public void interceptBeforeEachMethod(Invocation<Void> invocation,
                                          ReflectiveInvocationContext<Method> ctx,
                                          ExtensionContext ext) throws Throwable {
        CURRENT_TEST.set(testName(ext));
        beforePretest();
        runOnMyThread(invocation);
    }

    @Override
    public void interceptAfterEachMethod(Invocation<Void> invocation,
                                         ReflectiveInvocationContext<Method> ctx,
                                         ExtensionContext ext) throws Throwable {
        runOnMyThread(invocation);
    }

    /// The test whose dispatch never came back, while the thread it ran on is
    /// still inside it. Null when the dispatch thread is free.
    ///
    /// A dispatch runs ON the dispatch thread, so one that never returns holds
    /// that thread for good, and every later test in the JVM queues behind it:
    /// in CI the first wedged test of UtilCoverageTest took the other eight
    /// with it, 5 s each, and then a class without @Timeout hung. Waiting 5 s
    /// per test to rediscover that is pointless and hides which test did it,
    /// so while this is set every dispatch fails at once naming the culprit.
    /// It clears itself if the abandoned work ever does finish -- a slow
    /// dispatch is not treated as a dead one.
    private static final AtomicReference<String> WEDGED_BY = new AtomicReference<>();
    private static final AtomicReference<String> CURRENT_TEST = new AtomicReference<>("?");

    private void runOnMyThread(Invocation<Void> invocation) throws Throwable {
        dispatch(invocation::proceed);
    }

    private interface Work {
        void run() throws Throwable;
    }

    private void dispatch(final Work work) throws Throwable {
        String wedged = WEDGED_BY.get();
        if (wedged != null) {
            throw new AssertionError("Not dispatched: the EDT is still wedged inside " + wedged
                    + ", which never returned; see that test's failure for the EDT stack. "
                    + "Every later EDT test would only queue behind it.");
        }
        // Immediately before the dispatch, not once per test. The teardown that
        // takes the Display down belongs to the PREVIOUS class's dispatch thread
        // and runs whenever that thread is next scheduled, so a check anywhere
        // earlier leaves a window between itself and the callSerially below.
        // Recovering only in beforePretest took ValidatorTest from twelve
        // failures to one; the survivor was a test whose window opened after
        // that check.
        //
        // On the test thread, which is the only place it can work: this method
        // is what puts work on the dispatch thread, so a repair scheduled there
        // would queue behind the failure it exists to repair.
        ensureDisplayAlive();
        AtomicReference<Throwable> thrown = new AtomicReference<>();
        final Object lock = new Object();
        final boolean[] completed = new boolean[1];
        final AtomicReference<Thread> ranOn = new AtomicReference<>();
        final String owner = CURRENT_TEST.get();

        CN.callSerially(() -> {
            ranOn.set(Thread.currentThread());
            try {
                work.run();
            } catch (Throwable t) {
                thrown.set(t);
            }
            synchronized (lock) {
                completed[0] = true;
                lock.notifyAll();
            }
            // Abandoned work that finishes after all frees the thread again.
            WEDGED_BY.compareAndSet(owner, null);
        });

        // A deadline loop, not a single wait. Object.wait may return before the
        // timeout for reasons of its own, and the previous `if` treated any such
        // return as expiry -- reporting "timed out after 5000ms" without having
        // waited 5000ms, from a run that was about to succeed.
        try {
            long deadline = System.currentTimeMillis() + DEFAULT_TIMEOUT_MILLIS;
            synchronized (lock) {
                while (!completed[0]) {
                    long remaining = deadline - System.currentTimeMillis();
                    if (remaining <= 0) {
                        break;
                    }
                    lock.wait(remaining);
                }
            }
        } catch (InterruptedException ie) {
            // JUnit's own @Timeout interrupts this wait at the same moment as the
            // deadline above, so this exit must record a wedge too.
            markWedgedIfRunning(lock, completed, ranOn, owner);
            Thread.currentThread().interrupt();
            throw ie;
        }

        if (!completed[0]) {
            boolean started = markWedgedIfRunning(lock, completed, ranOn, owner);
            AssertionError err = new AssertionError("FormTest timed out after " + DEFAULT_TIMEOUT_MILLIS
                    + "ms; edt=" + edtState() + (started ? "; the work is still running on the EDT, "
                    + "whose stack is the cause below" : "; the work never started"));
            Thread t = ranOn.get();
            if (t != null) {
                Throwable where = new Throwable("EDT stack at timeout (" + t.getName() + ", " + t.getState() + ")");
                where.setStackTrace(t.getStackTrace());
                err.initCause(where);
            }
            throw err;
        }

        Throwable t = thrown.get();
        if (t != null) throw t; // preserves the original stack trace
    }

    /// Records the wedge when the dispatched work started and has not finished.
    /// Work that never started is not a wedge of the thread by this test.
    private static boolean markWedgedIfRunning(Object lock, boolean[] completed,
                                               AtomicReference<Thread> ranOn, String owner) {
        synchronized (lock) {
            if (completed[0] || ranOn.get() == null) {
                return false;
            }
            WEDGED_BY.compareAndSet(null, owner);
            return true;
        }
    }

    private static String testName(ExtensionContext ext) {
        return ext.getRequiredTestClass().getName() + "."
                + ext.getTestMethod().map(Method::getName).orElse("?");
    }

    protected void beforePretest() {}

    /// Hook for a subclass that can bring a torn-down Display back. The plain
    /// EDT interceptor has nothing to restore, so this does nothing here.
    protected void ensureDisplayAlive() {}

    protected void pretest(String testName) {
    }

    /// Whether the dispatch thread was even running when the wait expired. A
    /// timeout means one of two very different things -- the work was slow, or it
    /// was never going to run -- and the message could not tell them apart.
    private static String edtState() {
        try {
            if (!com.codename1.ui.Display.isInitialized()) {
                return "display-not-initialized";
            }
            // Serial calls queued but undrained is the signature of a dispatch that
            // was discarded rather than one that ran slowly.
            java.lang.reflect.Field f =
                    com.codename1.ui.Display.class.getDeclaredField("pendingSerialCalls");
            f.setAccessible(true);
            Object pending = f.get(com.codename1.ui.Display.getInstance());
            int queued = pending instanceof java.util.List ? ((java.util.List<?>) pending).size() : -1;
            return "initialized pendingSerialCalls=" + queued;
        } catch (Throwable unavailable) {
            return "unavailable";
        }
    }
}