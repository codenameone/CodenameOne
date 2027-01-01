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
package com.codename1.backend;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// A file-backed database opens even when its directory does not exist yet:
/// a service booted from an empty working directory names "data/app.db".
class DbParentDirectoryTest {

    @Test
    void createsMissingParentForJdbcUrl(@TempDir File dir) throws Exception {
        File db = new File(dir, "data/nested/app.db");
        assertFalse(db.getParentFile().exists());
        Db opened = Db.open("jdbc:sqlite:" + db.getPath());
        try {
            opened.execute("CREATE TABLE t (x INTEGER)", new Object[0]);
        } finally {
            opened.close();
        }
        assertTrue(db.isFile());
    }

    @Test
    void createsMissingParentForPlainPath(@TempDir File dir) throws Exception {
        File db = new File(dir, "plain/app.db");
        Db opened = Db.open(db.getPath());
        try {
            opened.execute("CREATE TABLE t (x INTEGER)", new Object[0]);
        } finally {
            opened.close();
        }
        assertTrue(db.isFile());
    }

    @Test
    void inMemoryNamesNoDirectory() throws Exception {
        assertFalse(Db.createParentDirectory("jdbc:sqlite::memory:"));
        assertFalse(Db.createParentDirectory(":memory:"));
        assertFalse(Db.createParentDirectory(""));
        assertFalse(Db.createParentDirectory(null));
        Db.open("jdbc:sqlite::memory:").close();
        assertFalse(new File("jdbc:sqlite:").exists());
    }

    @Test
    void anotherDatabasesUrlIsRefusedWithoutItsPassword() throws Exception {
        try {
            Db.open("jdbc:postgresql://ada:hunter2@db.example.com/app?password=hunter3");
        } catch (java.io.IOException e) {
            assertTrue(e.getMessage().contains("db.example.com"), e.getMessage());
            assertTrue(!e.getMessage().contains("hunter"), e.getMessage());
            return;
        }
        throw new AssertionError("opened");
    }
}
