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

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A custom database path is a file URL, and it names the file at that path whether the file
 * system is exposed (a desktop application) or not (the simulator). Exposed, the URL used to be
 * taken as a path itself: a relative one under a directory named "file:", so the database opened
 * there was a new, empty one beside the real file.
 */
public class JavaSEPortDatabaseFileUrlTest {

    private JavaSEPort originalInstance;

    private boolean originalExposeFilesystem;

    private JavaSEPort port;

    @BeforeEach
    public void setUp() {
        // The constructor overwrites the global instance, as the other port tests here note.
        originalInstance = JavaSEPort.instance;
        originalExposeFilesystem = JavaSEPort.isExposeFilesystem();
        port = new JavaSEPort();
    }

    @AfterEach
    public void tearDown() {
        JavaSEPort.instance = originalInstance;
        JavaSEPort.setExposeFilesystem(originalExposeFilesystem);
    }

    @Test
    public void anExposedFileSystemOpensTheFileAUrlNames(@TempDir Path dir) throws IOException {
        JavaSEPort.setExposeFilesystem(true);
        File database = assertNamesTheFile(dir);
        assertEquals(database.getCanonicalPath(), new File(port.getDatabasePath(url(database))).getCanonicalPath());
    }

    @Test
    public void theSimulatorOpensTheFileAUrlNames(@TempDir Path dir) throws IOException {
        JavaSEPort.setExposeFilesystem(false);
        assertNamesTheFile(dir);
    }

    @Test
    public void theSimulatorReportsAOneSlashUrlAsItIs(@TempDir Path dir) throws IOException {
        JavaSEPort.setExposeFilesystem(false);
        File database = new File(dir.toFile(), "custom.db");
        new FileOutputStream(database).close();
        // What File.toURI writes: file:/ and one slash.
        String url = database.toURI().toString();
        assertTrue(port.existsDB(url), url);
        assertEquals(url, port.getDatabasePath(url));
    }

    @Test
    public void aDatabaseWrittenWhereTheUrlUsedToLeadIsStillFound(@TempDir Path dir) throws IOException {
        // Windows cannot name a directory "file:", so nothing was ever written there.
        Assumptions.assumeTrue(File.separatorChar == '/');
        JavaSEPort.setExposeFilesystem(true);
        String url = url(new File(dir.toFile(), "legacy.db"));
        // Where an exposed file system used to put it: the URL taken as a path, relative to the
        // working directory.
        File legacy = new File(url);
        assertFalse(legacy.isAbsolute(), legacy.getPath());
        try {
            assertTrue(legacy.getParentFile().mkdirs() || legacy.getParentFile().isDirectory());
            new FileOutputStream(legacy).close();
            assertTrue(port.existsDB(url), url);
            assertEquals(legacy.getAbsolutePath(), port.getDatabasePath(url));
        } finally {
            // Only what this test made, leaf first: the file, then each directory it emptied.
            File f = legacy;
            while (f != null && f.delete()) {
                f = f.getParentFile();
            }
        }
    }

    private File assertNamesTheFile(Path dir) throws IOException {
        File database = new File(dir.toFile(), "custom.db");
        new FileOutputStream(database).close();
        assertTrue(port.existsDB(url(database)), url(database));
        return database;
    }

    private static String url(File f) {
        return "file://" + f.getAbsolutePath().replace('\\', '/');
    }
}
