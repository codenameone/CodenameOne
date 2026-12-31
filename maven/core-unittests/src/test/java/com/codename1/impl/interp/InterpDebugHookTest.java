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
package com.codename1.impl.interp;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/// The line hook a debugger uses, and the step budget that applies off the event thread.
class InterpDebugHookTest {
    private static InterpRuntime runtime(String src) throws Exception {
        Path dir = Files.createTempDirectory("interp-hook");
        Path f = dir.resolve("H.java");
        Files.write(f, src.getBytes(StandardCharsets.UTF_8));
        int rc = javax.tools.ToolProvider.getSystemJavaCompiler().run(null, null, null, "-g", "-nowarn",
                "-XDstringConcat=inline", "-d", dir.toString(), f.toString());
        assertEquals(0, rc);
        InterpBundle b = InterpBundleReader.read(new ByteArrayInputStream(
                InterpTestHarness.buildBundle(dir, "H", src)));
        ReflectionInterpLinker linker = new ReflectionInterpLinker();
        ProxyInterpObjectFactory factory = new ProxyInterpObjectFactory(linker);
        InterpRuntime rt = new InterpRuntime(b, linker, factory);
        factory.attach(rt);
        rt.setEdtBudgetMs(0);
        return rt;
    }

    @Test
    void lineHookSeesEveryLineWithFramesAndLocals() throws Throwable {
        InterpRuntime rt = runtime("public class H {\n"
                + "  static int sq(int x) {\n"
                + "    return x * x;\n"
                + "  }\n"
                + "  public static void main(String[] a) {\n"
                + "    int v = 7;\n"
                + "    int w = sq(v);\n"
                + "    String s = \"r\" + w;\n"
                + "  }\n"
                + "}\n");
        final List<String> seen = new ArrayList<String>();
        rt.setLineHook(new InterpRuntime.LineHook() {
            public boolean line(InterpRuntime r, int line) {
                seen.add(line + "@" + r.getDebugFrameName(0) + "/" + r.getDebugFrameCount()
                        + (line == 7 ? r.getDebugFrameLocals(0).get("slot1") : ""));
                return true;
            }
        });
        rt.runMain(new String[0]);
        assertEquals("[6@H.main/1, 7@H.main/17, 3@H.sq/2, 8@H.main/1, 9@H.main/1]", seen.toString());
    }

    @Test
    void lineHookCanStopTheProgram() throws Throwable {
        InterpRuntime rt = runtime("public class H {\n"
                + "  public static void main(String[] a) {\n"
                + "    for (;;) { }\n"
                + "  }\n"
                + "}\n");
        rt.setLineHook(new InterpRuntime.LineHook() {
            public boolean line(InterpRuntime r, int line) {
                return false;
            }
        });
        try {
            rt.runMain(new String[0]);
            fail("not stopped");
        } catch (InterpThrowable it) {
            assertTrue(it.getThrown() instanceof InterpCancelled);
        }
    }

    @Test
    void stepBudgetStopsAWorkerThreadLoop() throws Throwable {
        final InterpRuntime rt = runtime("public class H {\n"
                + "  public static void main(String[] a) {\n"
                + "    long n = 0; while (true) { n++; }\n"
                + "  }\n"
                + "}\n");
        rt.setStepBudget(100000);
        final Throwable[] out = new Throwable[1];
        Thread t = new Thread(new Runnable() {
            public void run() {
                try {
                    rt.runMain(new String[0]);
                } catch (Throwable e) {
                    out[0] = e;
                }
            }
        });
        t.start();
        t.join(20000);
        assertTrue(!t.isAlive(), "runaway loop was not stopped");
        assertTrue(out[0] instanceof InterpThrowable
                && ((InterpThrowable) out[0]).getThrown() instanceof InterpCancelled, String.valueOf(out[0]));
    }

    private static void stopped(InterpRuntime rt) throws Throwable {
        try {
            rt.runMain(new String[0]);
            fail("not stopped");
        } catch (InterpThrowable it) {
            assertTrue(it.getThrown() instanceof InterpCancelled, String.valueOf(it.getThrown()));
        }
    }

    /// A hook that keeps answering stop does not cut the program's cleanup short.
    @Test
    void aStopRunsTheProgramsFinally() throws Throwable {
        InterpRuntime rt = runtime("public class H {\n"
                + "  public static void main(String[] a) {\n"
                + "    try {\n"
                + "      a = null;\n"
                + "    } finally {\n"
                + "      System.setProperty(\"cn1.hook.cleanup\", \"done\");\n"
                + "    }\n"
                + "  }\n"
                + "}\n");
        rt.setLineHook(new InterpRuntime.LineHook() {
            public boolean line(InterpRuntime r, int line) {
                return line < 4;
            }
        });
        System.clearProperty("cn1.hook.cleanup");
        try {
            stopped(rt);
            assertEquals("done", System.getProperty("cn1.hook.cleanup"));
        } finally {
            System.clearProperty("cn1.hook.cleanup");
        }
    }

    /// A callback stopped at its very entry leaves the entry around it as it found it.
    @Test
    void aCallbackStoppedAsItStartsLeavesTheOuterEntryAsItWas() throws Throwable {
        final InterpRuntime rt = runtime("public class H implements Runnable {\n"
                + "  public void run() { }\n"
                + "  public static void main(String[] a) {\n"
                + "    Thread t = new Thread(new H());\n"
                + "    try {\n"
                + "      t.run();\n"
                + "    } catch (Throwable stop) {\n"
                + "      a = null;\n"
                + "    }\n"
                + "  }\n"
                + "}\n");
        rt.setStepsPerCheck(1);
        final int[] depth = {99};
        rt.setLineHook(new InterpRuntime.LineHook() {
            public boolean line(InterpRuntime r, int line) {
                if (line == 6) {
                    r.requestCancel();
                } else if (line == 8) {
                    depth[0] = hostCallDepth(r);
                }
                return true;
            }
        });
        try {
            rt.runMain(new String[0]);
        } catch (InterpThrowable stopped) {
            // the request stands, and may stop the program again further on
        }
        // the hook that asks is one itself
        assertEquals(1, depth[0], "host calls counted around the line after the stopped callback");
    }

    private static InterpMethod staticMethod(InterpRuntime r, String name, String desc)
            throws ReflectiveOperationException {
        java.lang.reflect.Method m = InterpRuntime.class.getDeclaredMethod("resolveStatic",
                InterpClass.class, String.class, String.class);
        m.setAccessible(true);
        return (InterpMethod) m.invoke(null, r.getBundle().findClass("H"), name, desc);
    }

    private static int hostCallDepth(InterpRuntime r) {
        try {
            java.lang.reflect.Method m = InterpRuntime.class.getDeclaredMethod("state");
            m.setAccessible(true);
            Object st = m.invoke(r);
            java.lang.reflect.Field f = st.getClass().getDeclaredField("hostCallDepth");
            f.setAccessible(true);
            return f.getInt(st);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    /// Time spent looking at a stopped program is not time it ran.
    @Test
    void timeInTheDebuggerIsNotTheProgramsOwn() throws Throwable {
        InterpRuntime rt = runtime("public class H {\n"
                + "  public static void main(String[] a) {\n"
                + "    a = null;\n"
                + "    a = null;\n"
                + "  }\n"
                + "}\n");
        final long[] start = new long[2];
        rt.setLineHook(new InterpRuntime.LineHook() {
            public boolean line(InterpRuntime r, int line) {
                if (line == 3) {
                    start[0] = runStart(r);
                    try {
                        Thread.sleep(300);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                } else if (line == 4) {
                    start[1] = runStart(r);
                }
                return true;
            }
        });
        rt.runMain(new String[0]);
        assertTrue(start[1] - start[0] >= 290, "the clock moved on by the pause: " + (start[1] - start[0]));
    }

    private static long runStart(InterpRuntime r) {
        try {
            java.lang.reflect.Method m = InterpRuntime.class.getDeclaredMethod("state");
            m.setAccessible(true);
            Object st = m.invoke(r);
            java.lang.reflect.Field f = st.getClass().getDeclaredField("runStartMs");
            f.setAccessible(true);
            return f.getLong(st);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    /// A callback that runs while the debugger holds the program has a budget of its own.
    @Test
    void aCallbackDuringAPauseHasItsOwnBudget() throws Throwable {
        final InterpRuntime rt = runtime("public class H {\n"
                + "  static int n;\n"
                + "  public static int called() { int k = 0; for (int i = 0; i < 9; i++) { k += i; } return k; }\n"
                + "  public static void main(String[] a) {\n"
                + "    n = 1;\n"
                + "  }\n"
                + "}\n");
        rt.setEdtBudgetMs(100);
        rt.setStepsPerCheck(1);
        final Object[] got = new Object[1];
        rt.setLineHook(new InterpRuntime.LineHook() {
            public boolean line(InterpRuntime r, int line) {
                if (line == 5) {
                    try {
                        Thread.sleep(250);
                        got[0] = r.invoke(staticMethod(r, "called", "()I"), null, new Object[0]);
                    } catch (Throwable t) {
                        got[0] = t;
                    }
                }
                return true;
            }
        });
        rt.runMain(new String[0]);
        assertEquals(Integer.valueOf(36), got[0]);
    }

    /// What a cancelled program does in its `finally` runs, calls it makes included, and is
    /// cancelled in turn when it never ends.
    @Test
    void aCancelledProgramCleansUpHoweverOftenItIsChecked() throws Throwable {
        final InterpRuntime rt = runtime("public class H {\n"
                + "  static void cleanup(String[] a) { a[0] = \"clean\"; }\n"
                + "  public static void main(String[] a) {\n"
                + "    try {\n"
                + "      for (;;) { }\n"
                + "    } finally {\n"
                + "      cleanup(a);\n"
                + "      for (;;) { }\n"
                + "    }\n"
                + "  }\n"
                + "}\n");
        rt.setStepsPerCheck(1);
        rt.setStepBudget(100);
        String[] said = {null};
        try {
            rt.runMain(said);
            fail("it never ends by itself");
        } catch (InterpThrowable stopped) {
            assertTrue(stopped.getThrown() instanceof InterpCancelled);
        }
        assertEquals("clean", said[0]);
    }
}
