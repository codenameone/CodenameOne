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
package com.codenameone.developerguide.snippets;

import com.codename1.db.Database;
import com.codename1.ui.Display;

import java.io.IOException;
import java.util.List;

/// Rows as objects, a transaction as a block and a database without a file.
public class DatabaseQuerySnippet {

    // tag::database-query[]
    List<String> longTrails(Database db, double km) throws IOException {
        return db.query("SELECT name FROM trail WHERE km > ? ORDER BY name",
                row -> row.getString(0), km);
    }
    // end::database-query[]

    // tag::database-transaction[]
    void move(Database db, int from, int to, long cents) throws IOException {
        db.transaction(() -> {
            db.execute("UPDATE account SET cents = cents - ? WHERE id = ?", cents, from);
            db.execute("UPDATE account SET cents = cents + ? WHERE id = ?", cents, to);
        });
    }
    // end::database-transaction[]

    // tag::database-in-memory[]
    long countOnce() throws IOException {
        try (Database db = Display.getInstance().openInMemoryDatabase()) {
            db.execute("CREATE TABLE visit (id INTEGER PRIMARY KEY)");
            db.execute("INSERT INTO visit DEFAULT VALUES");
            return db.query("SELECT COUNT(*) FROM visit", row -> row.getLong(0)).get(0);
        }
    }
    // end::database-in-memory[]
}
