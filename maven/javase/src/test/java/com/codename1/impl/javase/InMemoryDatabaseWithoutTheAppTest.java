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
package com.codename1.impl.javase;

import com.codename1.db.Database;
import com.codename1.ui.Display;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * A plain unit test, with no `@CodenameOneTest`, of a class that keeps its data in memory. It runs in a
 * JVM of its own: in this one a test before it may have started the app, which then never ends.
 */
public class InMemoryDatabaseWithoutTheAppTest {
    @Test
    public void itOpensAndEachIsItsOwn(@TempDir File folder) throws Exception {
        Process p = new ProcessBuilder(System.getProperty("java.home") + File.separator + "bin" + File.separator + "java",
                "-Djava.awt.headless=true", "-cp", System.getProperty("java.class.path"), WithoutTheApp.class.getName())
                .directory(folder).redirectErrorStream(true).start();
        ByteArrayOutputStream said = new ByteArrayOutputStream();
        byte[] part = new byte[4096];
        try (InputStream in = p.getInputStream()) {
            for (int n = in.read(part); n >= 0; n = in.read(part)) {
                said.write(part, 0, n);
            }
        }
        assertEquals(0, p.waitFor(), said.toString("UTF-8"));
    }

    /** What the other JVM runs. */
    public static class WithoutTheApp {
        public static void main(String[] args) throws Exception {
            check(!Display.isInitialized(), "no app yet");
            check(Database.isInMemorySupported(), "supported");
            check(Database.isBlobQueryParameterSupported(), "blobs as parameters");
            try (Database first = Database.openInMemory(); Database second = Database.openInMemory()) {
                first.execute("CREATE TABLE trail (title TEXT)");
                first.execute("INSERT INTO trail VALUES ('Ridge')");
                check(first.query("SELECT title FROM trail", row -> row.getString(0)).size() == 1, "one row");
                check(second.query("SELECT name FROM sqlite_master", row -> row.getString(0)).isEmpty(), "its own");
            }
            // The folder of this JVM is a temporary one that the test deletes.
            String path = new File("attached.db").getAbsolutePath().replace("'", "''");
            try (Database memory = Database.openInMemory()) {
                memory.execute("ATTACH DATABASE '" + path + "' AS other");
                memory.execute("CREATE TABLE other.kept (id INTEGER)");
                memory.execute("DETACH DATABASE other");
                try {
                    memory.execute("ATTACH DATABASE 'relative.db' AS other");
                    memory.execute("DETACH DATABASE other");
                } catch (IOException refused) {
                    // also right: the name has no folder to be in
                }
            }
            theFirstFailureIsTheOneReported();
            check(!Display.isInitialized(), "no app after it either");
            System.exit(0);
        }

        /** The cleanup fails as well, and there is no app whose log could take that. */
        private static void theFirstFailureIsTheOneReported() throws Exception {
            try (Database db = Database.openInMemory()) {
                try {
                    db.transaction(() -> {
                        db.close();
                        throw new IOException("the work");
                    });
                    check(false, "it has to fail");
                } catch (IOException err) {
                    check("the work".equals(err.getMessage()), "not the first failure: " + err);
                }
            }
        }

        private static void check(boolean ok, String what) {
            if (!ok) {
                throw new IllegalStateException(what);
            }
        }
    }
}
