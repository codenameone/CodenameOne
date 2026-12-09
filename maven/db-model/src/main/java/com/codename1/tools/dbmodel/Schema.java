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

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/// A database schema: tables with their columns, keys and indexes. The same
/// shape whatever it was read from -- a live database, migration scripts
/// applied to a scratch database, or the tables the ORM would create -- so the
/// rules compare like with like.
///
/// Names are kept as the source spelled them; lookups fold ASCII case, since
/// the engines disagree about identifier case and the ORM's names are
/// lower-case snake case.
public final class Schema {
    /// Where this schema came from: "database", "migrations" or "orm".
    final String source;
    /// The engine it was read from or planned for, as `Dialect.getName()`; null if unknown.
    final String engine;
    private final Map<String, Table> tables = new TreeMap<String, Table>();

    Schema(String source, String engine) {
        this.source = source;
        this.engine = engine;
    }

    Table add(Table table) {
        tables.put(fold(table.name), table);
        return table;
    }

    Table table(String name) {
        return name == null ? null : tables.get(fold(name));
    }

    /// The tables, in folded-name order.
    List<Table> tables() {
        return new ArrayList<Table>(tables.values());
    }

    static String fold(String s) {
        StringBuilder b = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            b.append(c >= 'A' && c <= 'Z' ? (char) (c + 32) : c);
        }
        return b.toString();
    }

    /// One table.
    static final class Table {
        final String name;
        final List<Column> columns = new ArrayList<Column>();
        final List<String> primaryKey = new ArrayList<String>();
        final List<ForeignKey> foreignKeys = new ArrayList<ForeignKey>();
        final List<Index> indexes = new ArrayList<Index>();

        Table(String name) {
            this.name = name;
        }

        Column column(String column) {
            if (column == null) {
                return null;
            }
            String f = fold(column);
            for (Column c : columns) {
                if (fold(c.name).equals(f)) {
                    return c;
                }
            }
            return null;
        }

        /// Whether some index (or the primary key) starts with `column`, which
        /// is what lets the engine use it for a lookup on that column alone.
        boolean leadingIndexOn(String column) {
            String f = fold(column);
            if (!primaryKey.isEmpty() && fold(primaryKey.get(0)).equals(f)) {
                return true;
            }
            for (Index ix : indexes) {
                if (!ix.columns.isEmpty() && fold(ix.columns.get(0)).equals(f)) {
                    return true;
                }
            }
            return false;
        }
    }

    /// One column. `type` is the engine's spelling, upper case.
    static final class Column {
        final String name;
        final String type;
        final boolean nullable;
        /// Declared length for character types, -1 when none.
        final int size;
        final boolean autoIncrement;
        final String collation;
        /// The column has a default, so an insert may leave it out. Known for a
        /// live database only.
        boolean hasDefault;
        /// Planned only: a primitive field, which never writes null. The ORM
        /// still creates its column nullable, so a nullable one is no gap.
        boolean primitive;

        Column(String name, String type, boolean nullable, int size, boolean autoIncrement, String collation) {
            this.name = name;
            this.type = type == null ? "" : type.toUpperCase(Locale.ROOT);
            this.nullable = nullable;
            this.size = size;
            this.autoIncrement = autoIncrement;
            this.collation = collation;
        }
    }

    /// A foreign key from `columns` to `targetTable(targetColumns)`.
    static final class ForeignKey {
        final String name;
        final List<String> columns = new ArrayList<String>();
        final String targetTable;
        final List<String> targetColumns = new ArrayList<String>();

        ForeignKey(String name, String targetTable) {
            this.name = name == null ? "" : name;
            this.targetTable = targetTable;
        }
    }

    /// A secondary index.
    static final class Index {
        final String name;
        final boolean unique;
        final List<String> columns = new ArrayList<String>();

        Index(String name, boolean unique) {
            this.name = name == null ? "" : name;
            this.unique = unique;
        }
    }
}
