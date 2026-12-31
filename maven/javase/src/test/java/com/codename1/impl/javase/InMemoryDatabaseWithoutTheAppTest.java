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
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A plain unit test, with no `@CodenameOneTest`, of a class that keeps its data in memory. */
public class InMemoryDatabaseWithoutTheAppTest {
    @Test
    public void itOpensAndEachIsItsOwn() throws Exception {
        JavaSEPort before = JavaSEPort.instance;
        assertTrue(Database.isInMemorySupported());
        try (Database first = Database.openInMemory(); Database second = Database.openInMemory()) {
            first.execute("CREATE TABLE trail (title TEXT)");
            first.execute("INSERT INTO trail VALUES ('Ridge')");
            assertEquals(1, first.query("SELECT title FROM trail", row -> row.getString(0)).size());
            assertEquals(0, second.query("SELECT name FROM sqlite_master", row -> row.getString(0)).size());
        } finally {
            if (!Display.isInitialized()) {
                JavaSEPort.instance = before;
            }
        }
    }
}
