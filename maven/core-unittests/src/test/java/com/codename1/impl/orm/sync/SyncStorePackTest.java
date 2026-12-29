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
package com.codename1.impl.orm.sync;

import java.util.LinkedHashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class SyncStorePackTest {
    /// SQLite's SUBSTR ends a text at a NUL, and half a character is not kept.
    @Test
    void whatADatabaseCutsIsReplaced() {
        Map<String, String> row = new LinkedHashMap<String, String>();
        row.put("title", "a\0b");
        row.put("note", "\ud800x\0");
        row.put("none", null);
        String packed = SyncStore.pack(row);
        assertEquals(-1, packed.indexOf('\0'));
        Map<String, String> read = SyncStore.unpack(packed);
        assertEquals("a\ufffdb", read.get("title"));
        assertEquals("\ufffdx\ufffd", read.get("note"));
        assertEquals(row.keySet(), read.keySet());
    }
}
