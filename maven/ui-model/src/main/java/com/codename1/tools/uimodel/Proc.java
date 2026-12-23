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
package com.codename1.tools.uimodel;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/// Runs other programs: git for the base revision, the project's build, and the captures.
final class Proc {
    private static final int TAIL = 30;
    /// Seconds a program has to end in when it is told to.
    private static final int PATIENCE = 20;
    /// What is running now, for `stopAll`.
    private static final Set<Process> RUNNING = Collections.newSetFromMap(new ConcurrentHashMap<Process, Boolean>());

    private static final AtomicBoolean ENDING = new AtomicBoolean();

    private Proc() {
    }

    static boolean isWindows() {
        return File.separatorChar == '\\';
    }

    /// `git args...` in `dir`: what it prints, or an `IOException` with what it complained of.
    static String git(File dir, String... args) throws IOException {
        return git(dir, Collections.<String, String>emptyMap(), null, args);
    }

    /// As `git`, with extra environment and `stdin` (may be null) as its input.
    static String git(File dir, Map<String, String> env, byte[] stdin, String... args) throws IOException {
        List<String> cmd = new ArrayList<String>();
        cmd.add("git");
        cmd.addAll(Arrays.asList(args));
        ProcessBuilder pb = new ProcessBuilder(cmd).directory(dir);
        // A hook of git hands down where its repository is, as seen from the top of it.
        pb.environment().keySet().removeAll(Arrays.asList("GIT_DIR", "GIT_WORK_TREE", "GIT_INDEX_FILE", "GIT_PREFIX"));
        // What it complains of is looked at.
        pb.environment().put("LC_ALL", "C");
        pb.environment().putAll(env);
        // To a file: an unread pipe could block it.
        File complaints = File.createTempFile("cn1-ui-diff-git", ".err");
        try {
            pb.redirectError(complaints);
            Process p = start(pb);
            // From here on, not once it has printed all: writing out a large repository takes a while.
            started(p);
            try {
                if (stdin != null) {
                    // git reads the whole list before it prints anything, so this cannot deadlock.
                    try (OutputStream out = p.getOutputStream()) {
                        out.write(stdin);
                    }
                }
                ByteArrayOutputStream bo = new ByteArrayOutputStream();
                try (InputStream in = p.getInputStream()) {
                    byte[] buf = new byte[8192];
                    for (int n = in.read(buf); n > 0; n = in.read(buf)) {
                        bo.write(buf, 0, n);
                    }
                }
                int code = await(p);
                if (code != 0) {
                    throw new IOException("git " + args[0] + " exited with " + code + ": " + tail(complaints).trim());
                }
                return new String(bo.toByteArray(), StandardCharsets.UTF_8);
            } finally {
                RUNNING.remove(p);
                if (p.isAlive()) {
                    // What it was given or what it said broke off.
                    stop(p);
                }
            }
        } finally {
            Files.deleteIfExists(complaints.toPath());
        }
    }

    private static Process start(ProcessBuilder git) throws IOException {
        try {
            return git.start();
        } catch (IOException e) {
            throw new IOException("git cannot be started, and the screens before the change come from it. Install it, "
                    + "or add it to the PATH (" + e.getMessage() + ")", e);
        }
    }

    /// Runs `cmd` with everything it prints going to `log`; returns its exit status.
    static int run(File dir, File log, List<String> cmd) throws IOException {
        File parent = log.getParentFile();
        if (parent != null && !parent.isDirectory() && !parent.mkdirs() && !parent.isDirectory()) {
            throw new IOException("cannot create " + parent);
        }
        ProcessBuilder pb = new ProcessBuilder(cmd).directory(dir);
        pb.redirectErrorStream(true);
        pb.redirectOutput(log);
        Process p = pb.start();
        started(p);
        p.getOutputStream().close();
        return await(p);
    }

    private static void started(Process p) {
        RUNNING.add(p);
        if (ENDING.get()) {
            waitForEnd(p, stop(p));
        }
    }

    private static int await(Process p) throws IOException {
        try {
            return p.waitFor();
        } catch (InterruptedException e) {
            waitForEnd(p, stop(p));
            Thread.currentThread().interrupt();
            throw new IOException("interrupted", e);
        } finally {
            RUNNING.remove(p);
        }
    }

    /// Ends everything this program has started, and whatever it still starts: it is ending.
    static void stopForGood() {
        ENDING.set(true);
        stopAll();
    }

    /// Ends everything this program has started, and returns when it has ended.
    static void stopAll() {
        Map<Process, Object[]> told = new java.util.LinkedHashMap<Process, Object[]>();
        for (Process p : RUNNING) {
            told.put(p, stop(p));
        }
        for (Map.Entry<Process, Object[]> p : told.entrySet()) {
            waitForEnd(p.getKey(), p.getValue());
        }
    }

    /// Ends a program with what it started: `xvfb-run` and `UiShots` would leave the simulator
    /// behind, which goes on writing where the next run looks. Returns what it had started.
    private static Object[] stop(Process p) {
        Object[] children = new Object[0];
        try {
            // Java 9 and newer, and this is compiled for 8.
            Object handles = Process.class.getMethod("descendants").invoke(p);
            java.lang.reflect.Method destroy = Class.forName("java.lang.ProcessHandle").getMethod("destroy");
            children = ((java.util.stream.Stream<?>) handles).toArray();
            for (Object child : children) {
                destroy.invoke(child);
            }
        } catch (ReflectiveOperationException olderJava) {
            // Then the simulator, which needs a newer one, cannot have been started either.
            p.destroy();
            return children;
        }
        p.destroy();
        return children;
    }

    /// Waits for a program that was told to end, and for what it had started: a build finishes the file it
    /// is at. One that does not listen is ended all the same.
    private static void waitForEnd(Process p, Object... children) {
        long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(PATIENCE);
        try {
            while (System.nanoTime() < until && (p.isAlive() || isAnyAlive(children))) {
                Thread.sleep(20);
            }
            if (p.isAlive() || isAnyAlive(children)) {
                for (Object child : children) {
                    Class.forName("java.lang.ProcessHandle").getMethod("destroyForcibly").invoke(child);
                }
                p.destroyForcibly();
            }
        } catch (InterruptedException | ReflectiveOperationException e) {
            p.destroyForcibly();
        }
    }

    private static boolean isAnyAlive(Object... processes) throws ReflectiveOperationException {
        for (Object one : processes) {
            if (Boolean.TRUE.equals(Class.forName("java.lang.ProcessHandle").getMethod("isAlive").invoke(one))) {
                return true;
            }
        }
        return false;
    }

    /// The last lines of a log, for a failure message.
    static String tail(File log) throws IOException {
        List<String> lines = Arrays.asList(new String(Files.readAllBytes(log.toPath()), StandardCharsets.UTF_8)
                .split("\r?\n"));
        return String.join("\n", lines.subList(Math.max(0, lines.size() - TAIL), lines.size()));
    }

    static void deleteTree(File f) throws IOException {
        if (Files.isSymbolicLink(f.toPath())) {
            Files.delete(f.toPath());
            return;
        }
        File[] children = f.listFiles();
        if (children != null) {
            for (File c : children) {
                deleteTree(c);
            }
        }
        Files.deleteIfExists(f.toPath());
    }

    static void mkdirs(File dir) throws IOException {
        if (!dir.isDirectory() && !dir.mkdirs() && !dir.isDirectory()) {
            throw new IOException("cannot create " + dir);
        }
    }
}
