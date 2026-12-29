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

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Entity sync as a native program: the client's store and journal, which run on
 * a phone through ParparVM and nowhere else in CI, and the server's half.
 *
 * <p>It translates the very sources the backend module's JUnit tests run --
 * Convergence, Transfer, their fixture and devices -- together with the client classes
 * from the core, and plays the same seeds: devices that lose replies, stop
 * halfway and edit the same rows, until every copy agrees. Then a picture goes
 * from one device to another.
 */
class BackendSyncTest {
    private static final String PACKAGE = "com/codename1/backend/sync";
    private static final int SEEDS = 40;

    @Test
    @DisplayName("translated devices and a translated server converge")
    void translatedCopiesConverge(@TempDir Path work) throws Exception {
        if (CompilerHelper.isWindows()) {
            Assumptions.abort("the server-side backend is POSIX-only for now");
        }
        Path backend = BackendTestSupport.backendDir();
        BackendTestSupport.require(Files.isDirectory(backend), "vm/backend is not present");
        Path jdk8 = BackendTestSupport.findJdk8();
        BackendTestSupport.require(jdk8 != null, "no JDK 8 available to build the backend");

        Path root = backend.resolve("../..").normalize();
        Path demo = work.resolve("demo");
        Path tests = root.resolve("maven/backend/src/test/java").resolve(PACKAGE);
        for (String name : new String[] {"Convergence", "Device", "Fixture", "Transfer"}) {
            copy(tests.resolve(name + ".java"), demo.resolve(PACKAGE));
        }
        Path client = root.resolve("CodenameOne/src/com/codename1/impl/orm/sync");
        for (String name : new String[] {"SyncStore", "FileStore"}) {
            copy(client.resolve(name + ".java"), demo.resolve("com/codename1/impl/orm/sync"));
        }
        // The assertions the shared sources use; the shim is what a translated
        // JUnit test runs on as well.
        copyTree(backend.resolve("test/junit-shim"), demo);
        Path main = demo.resolve("com/demo");
        Files.createDirectories(main);
        Files.write(main.resolve("SyncCheck.java"), ("package com.demo;\n"
                + "public class SyncCheck {\n"
                + "    public static void main(String[] args) {\n"
                + "        int seed = 0;\n"
                + "        try {\n"
                + "            while (seed < " + SEEDS + ") {\n"
                + "                seed++;\n"
                + "                com.codename1.backend.sync.Convergence.run(\"SQLITE\", seed);\n"
                + "            }\n"
                + "            com.codename1.backend.sync.Transfer.run(\"SQLITE\");\n"
                + "            System.out.println(\"SYNC-OK \" + seed);\n"
                + "        } catch (Throwable error) {\n"
                + "            System.out.println(\"SYNC-FAILED seed \" + seed + \": \" + error);\n"
                + "            error.printStackTrace();\n"
                + "        }\n"
                + "        System.exit(0);\n"
                + "    }\n"
                + "}\n").getBytes("UTF-8"));

        Path binary = work.resolve("synccheck");
        String failure = BackendTestSupport.build("SyncCheck", demo.toString(), binary, jdk8, true);
        if (failure != null) {
            BackendTestSupport.skipOrFail(failure);
        }
        Process p = new ProcessBuilder(binary.toString()).redirectErrorStream(true).start();
        boolean[] timedOut = new boolean[1];
        String output = BackendTestSupport.awaitOutput(p, 5, TimeUnit.MINUTES, timedOut);
        if (timedOut[0]) {
            fail("the translated devices did not finish:\n" + output);
        }
        assertTrue(output.contains("SYNC-OK " + SEEDS), output);
    }

    private static void copy(Path file, Path into) throws IOException {
        Files.createDirectories(into);
        Files.copy(file, into.resolve(file.getFileName()));
    }

    private static void copyTree(Path from, Path to) throws IOException {
        Files.createDirectories(to);
        try (DirectoryStream<Path> entries = Files.newDirectoryStream(from)) {
            for (Path entry : entries) {
                if (Files.isDirectory(entry)) {
                    copyTree(entry, to.resolve(entry.getFileName()));
                } else {
                    copy(entry, to);
                }
            }
        }
    }
}
