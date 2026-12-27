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

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Our changes to rpmalloc: blocks freed by other threads than allocated them stay intact until
 * then, and their memory goes back to the system instead of waiting on the allocating thread's
 * heap. A server whose collector frees everything grew without a limit on that queue.
 */
class RpmallocTest {
    /** More than the caches may hold when nothing is allocated, and a quarter of what upstream held. */
    private static final long IDLE_LIMIT_KB = 64 * 1024;

    @Test
    @DisplayName("memory freed by another thread is intact until then and goes back to the system")
    void crossThreadFreesAreSafeAndReturnMemory() throws Exception {
        BackendTestSupport.require(!CompilerHelper.isWindows(), "the test program uses pthreads");
        Path work = Files.createTempDirectory("rpmalloc");
        for (String name : new String[] {"rpmalloc.h", "rpmalloc.c"}) {
            try (InputStream in = ByteCodeTranslator.class.getResourceAsStream("/" + name)) {
                assertTrue(in != null, name + " is not staged on the translator classpath");
                Files.copy(in, work.resolve(name));
            }
        }
        Path source = Paths.get("rpmalloc", "test_rpmalloc.c").toAbsolutePath();
        // Its own asserts check the lists and counts as it goes.
        for (String asserts : new String[] {"-DENABLE_ASSERTS=0", "-DENABLE_ASSERTS=1"}) {
            Path binary = work.resolve("test" + asserts);
            String built = run(Arrays.asList("cc", "-O2", "-std=gnu11", asserts, "-I", work.toString(),
                    source.toString(), work.resolve("rpmalloc.c").toString(), "-lpthread",
                    "-o", binary.toString()), 5);
            assertTrue(Files.exists(binary), "it did not build:\n" + built);
            String output = run(Arrays.asList(binary.toString(), "5", "4"), 5);
            Matcher found = Pattern.compile("allocs=(\\d+) frees=(\\d+) threads=(\\d+) bad=(\\d+) "
                    + "loadedKb=(-?\\d+) idleKb=(-?\\d+)").matcher(output);
            assertTrue(found.find(), "the program did not finish:\n" + output);
            assertTrue(Long.parseLong(found.group(1)) > 10000, "it hardly ran: " + output);
            assertTrue(found.group(1).equals(found.group(2)) && "0".equals(found.group(4)), output);
            // -1 where the system has no /proc.
            assertFalse(Long.parseLong(found.group(6)) > IDLE_LIMIT_KB,
                    "everything is freed and the memory is still held: " + output);
        }
    }

    private static String run(List<String> command, int timeoutMinutes) throws Exception {
        ProcessBuilder builder = new ProcessBuilder(command);
        builder.redirectErrorStream(true);
        Process p = builder.start();

        // On a thread of its own: reading here would wait for a binary that hangs, and
        // the timeout below would never be looked at.
        final java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        Thread drain = new Thread(new Runnable() {
            public void run() {
                byte[] buffer = new byte[4096];
                int read;
                try {
                    while ((read = p.getInputStream().read(buffer)) > 0) {
                        synchronized (out) { out.write(buffer, 0, read); }
                    }
                } catch (java.io.IOException ignored) {
                    // the stream closes under us when the process is destroyed
                }
            }
        }, "rpmalloc-output");
        drain.setDaemon(true);
        drain.start();

        boolean finished = p.waitFor(timeoutMinutes, TimeUnit.MINUTES);
        if (!finished) {
            p.destroyForcibly();
        }
        // Bounded join: the drain ends when the stream closes, which destroying the
        // process guarantees, but a bound here keeps a wedged reader from replacing
        // the hang this method just avoided.
        drain.join(TimeUnit.SECONDS.toMillis(30));
        String output;
        synchronized (out) { output = new String(out.toByteArray(), StandardCharsets.UTF_8); }
        if (!finished) {
            fail("timed out: " + command + "\n" + output);
        }
        assertEquals(0, p.exitValue(), "failed: " + command + "\n" + output);
        return output;
    }
}
