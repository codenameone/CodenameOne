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
package com.codenameone.office.server;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/// One `CollabClient` process: a real Office app in a JVM of its own, with its own home
/// directory, driven line by line.
final class ClientProcess {
    private static final String LAUNCHER = "com.codenameone.office.CollabClient";
    final String name;
    private final Process process;
    private final Writer in;
    private final BlockingQueue<String> answers = new LinkedBlockingQueue<String>();
    private final File log;

    private ClientProcess(String name, Process process, File log) {
        this.name = name;
        this.process = process;
        this.log = log;
        in = new OutputStreamWriter(process.getOutputStream(), StandardCharsets.UTF_8);
        Thread t = new Thread(() -> {
            try (BufferedReader r = new BufferedReader(new InputStreamReader(process.getInputStream(),
                    StandardCharsets.UTF_8))) {
                String line;
                while ((line = r.readLine()) != null) {
                    if (line.startsWith("@@")) {
                        answers.add(line);
                    }
                }
            } catch (IOException gone) {
                // the process ended
            }
            answers.add("@@ERR the client process ended; see " + ClientProcess.this.log);
        }, "client-" + name);
        t.setDaemon(true);
        t.start();
    }

    /// Starts a client whose files live under `home`, its output in `home/../<name>.log`.
    static ClientProcess start(String name, File home) throws IOException {
        home.mkdirs();
        String cp = System.getProperty("surefire.test.class.path", System.getProperty("java.class.path"));
        List<String> cmd = new ArrayList<String>();
        cmd.add(System.getProperty("java.home") + File.separator + "bin" + File.separator + "java");
        cmd.add("-Duser.home=" + home.getAbsolutePath());
        cmd.add("-Xmx768m");
        cmd.add("-cp");
        cmd.add(cp);
        cmd.add(LAUNCHER);
        File log = new File(home.getParentFile(), name + ".log");
        ProcessBuilder pb = new ProcessBuilder(cmd).redirectError(log);
        return new ClientProcess(name, pb.start(), log);
    }

    /// Sends a command and waits for its answer.
    String send(long timeoutMs, String... command) throws Exception {
        synchronized (this) {
            in.write(String.join("\t", command) + "\n");
            in.flush();
            String a = answers.poll(timeoutMs, TimeUnit.MILLISECONDS);
            if (a == null) {
                throw new IllegalStateException(name + ": no answer to " + command[0] + " in " + timeoutMs
                        + " ms; see " + log);
            }
            String payload = unescape(a.substring(a.indexOf(' ') + 1));
            if (!a.startsWith("@@OK")) {
                throw new IllegalStateException(name + ": " + command[0] + " failed: " + payload);
            }
            return payload;
        }
    }

    /// As `send`, 90 seconds at most.
    String send(String... command) throws Exception {
        return send(90000, command);
    }

    /// Sends on another thread.
    CompletableFuture<String> later(String... command) {
        CompletableFuture<String> f = new CompletableFuture<String>();
        Thread t = new Thread(() -> {
            try {
                f.complete(send(command));
            } catch (Exception e) { // NOPMD AvoidCatchingGenericException - handed to whoever waits
                f.completeExceptionally(e);
            }
        }, "client-" + name + "-" + command[0]);
        t.setDaemon(true);
        t.start();
        return f;
    }

    private static String unescape(String s) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\\' && i + 1 < s.length()) {
                char n = s.charAt(++i);
                b.append(n == 'n' ? '\n' : n);
            } else {
                b.append(c);
            }
        }
        return b.toString();
    }

    /// Ends the process.
    void stop() {
        try {
            in.write("quit\n");
            in.flush();
            if (!process.waitFor(5, TimeUnit.SECONDS)) {
                process.destroyForcibly();
            }
        } catch (IOException | InterruptedException gone) {
            process.destroyForcibly();
        }
    }

    /// The tail of the client's log, for a failure message.
    String tail() {
        try {
            List<String> lines = Files.readAllLines(log.toPath(), StandardCharsets.UTF_8);
            return String.join("\n", lines.subList(Math.max(0, lines.size() - 40), lines.size()));
        } catch (IOException e) {
            return "";
        }
    }
}
