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
package com.codename1.tools.dbmodel;

import com.codename1.db.sql.Dialect;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/// The engines the ORM supports, with the facts the cross-database rules need.
/// `Dialect` answers how to write SQL for an engine; this answers what the
/// engine will refuse or quietly change.
enum Engine {
    SQLITE("sqlite", Dialect.SQLITE, 0, false, false, 0),
    POSTGRESQL("postgresql", Dialect.POSTGRES, 63, false, false, 2704),
    MYSQL("mysql", Dialect.MYSQL, 64, true, false, 3072),
    MARIADB("mariadb", Dialect.MARIADB, 64, true, false, 3072),
    SQLSERVER("sqlserver", Dialect.SQLSERVER, 128, true, false, 900),
    ORACLE("oracle", Dialect.ORACLE, 128, false, true, 6398);

    /// The name a user types (`--dialects`) and the JSON carries.
    final String key;
    final Dialect dialect;
    /// Longest identifier the engine accepts, in bytes; 0 for no practical limit.
    final int identifierLimit;
    /// Foreign keys are checked per statement and cannot be deferred, so a
    /// required cycle can never be inserted.
    final boolean immediateForeignKeys;
    /// An empty string is stored as NULL.
    final boolean emptyStringIsNull;
    /// Largest index key in bytes; 0 for no practical limit.
    final int indexKeyBytes;

    Engine(String key, Dialect dialect, int identifierLimit, boolean immediateForeignKeys,
            boolean emptyStringIsNull, int indexKeyBytes) {
        this.key = key;
        this.dialect = dialect;
        this.identifierLimit = identifierLimit;
        this.immediateForeignKeys = immediateForeignKeys;
        this.emptyStringIsNull = emptyStringIsNull;
        this.indexKeyBytes = indexKeyBytes;
    }

    static Engine forKey(String key) {
        if (key == null) {
            return null;
        }
        String k = Schema.fold(key.trim());
        if ("postgres".equals(k)) {
            return POSTGRESQL;
        }
        if ("mssql".equals(k)) {
            return SQLSERVER;
        }
        for (Engine e : values()) {
            if (e.key.equals(k)) {
                return e;
            }
        }
        return null;
    }

    /// Parses a comma separated list; null or empty means every engine.
    static List<Engine> parse(String list) {
        if (list == null || list.trim().length() == 0) {
            return Arrays.asList(values());
        }
        List<Engine> out = new ArrayList<Engine>();
        for (String part : list.split(",")) {
            Engine e = forKey(part);
            if (e == null) {
                throw new IllegalArgumentException("Unknown engine: " + part.trim()
                        + " (expected sqlite, postgresql, mysql, mariadb, sqlserver or oracle)");
            }
            if (!out.contains(e)) {
                out.add(e);
            }
        }
        return out;
    }

    /// The engine a JDBC URL names, or null.
    static Engine forUrl(String url) {
        if (url == null) {
            return null;
        }
        String u = Schema.fold(url);
        if (u.startsWith("jdbc:sqlite:")) {
            return SQLITE;
        }
        if (u.startsWith("jdbc:postgresql:")) {
            return POSTGRESQL;
        }
        if (u.startsWith("jdbc:mariadb:")) {
            return MARIADB;
        }
        if (u.startsWith("jdbc:mysql:")) {
            return MYSQL;
        }
        if (u.startsWith("jdbc:sqlserver:")) {
            return SQLSERVER;
        }
        if (u.startsWith("jdbc:oracle:")) {
            return ORACLE;
        }
        return null;
    }
}
