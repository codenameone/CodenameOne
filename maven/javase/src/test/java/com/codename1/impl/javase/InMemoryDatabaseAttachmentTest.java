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
import com.codename1.testing.junit.CodenameOneTest;
import java.io.IOException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** A database in memory has no file of its own, and holds the files attached to it until it closes. */
@CodenameOneTest
public class InMemoryDatabaseAttachmentTest {
    @Test
    public void closingItReleasesTheFilesAttachedToIt() throws Exception {
        String name = "attached_to_memory.db";
        Database file = Database.openOrCreate(name);
        file.execute("CREATE TABLE IF NOT EXISTS kept (id INTEGER PRIMARY KEY)");
        String path = file.query("PRAGMA database_list", row -> row.getString(2)).get(0);
        file.close();
        Database memory = Database.openInMemory();
        try {
            memory.execute("ATTACH DATABASE '" + path.replace("'", "\'\'") + "' AS other");
            assertThrows(IOException.class, () -> Database.delete(name), "it is in use");
        } finally {
            memory.close();
        }
        Database.delete(name);
        assertFalse(Database.exists(name));
    }
}
