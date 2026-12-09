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

import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/// Reads a schema through JDBC metadata, and runs read-only queries.
///
/// JDBC rather than the core's wire drivers: this runs on a developer's JVM,
/// where every engine ships a driver and `DatabaseMetaData` answers the same
/// questions for all of them. The ORM's own introspection
/// (`BackendSqlAccess`) answers a narrower question -- does this one table
/// match -- and only for the engines a server runs on.
final class SchemaReader {
    private SchemaReader() {
    }

    static Schema read(Connection connection, Engine engine) throws SQLException {
        Schema schema = new Schema("database", engine == null ? null : engine.key);
        DatabaseMetaData meta = connection.getMetaData();
        String catalog = connection.getCatalog();
        String schemaName = currentSchema(connection, engine);
        ResultSet tables = meta.getTables(catalog, schemaName, "%", new String[]{"TABLE"});
        List<String> names = new ArrayList<String>();
        try {
            while (tables.next()) {
                String name = tables.getString("TABLE_NAME");
                if (name != null && !name.startsWith("sqlite_")) {
                    names.add(name);
                }
            }
        } finally {
            tables.close();
        }
        for (String name : names) {
            Schema.Table table = schema.add(new Schema.Table(name));
            readColumns(meta, catalog, schemaName, table);
            readPrimaryKey(meta, catalog, schemaName, table);
            readForeignKeys(meta, catalog, schemaName, table);
            readIndexes(meta, catalog, schemaName, table);
        }
        return schema;
    }

    private static String currentSchema(Connection connection, Engine engine) {
        if (engine == Engine.MYSQL || engine == Engine.MARIADB || engine == Engine.SQLITE) {
            return null;
        }
        try {
            return connection.getSchema();
        } catch (SQLException | AbstractMethodError unsupported) {
            return null;
        }
    }

    private static void readColumns(DatabaseMetaData meta, String catalog, String schema, Schema.Table table)
            throws SQLException {
        ResultSet rs = meta.getColumns(catalog, schema, table.name, "%");
        try {
            while (rs.next()) {
                String type = rs.getString("TYPE_NAME");
                int size = rs.getInt("COLUMN_SIZE");
                boolean character = type != null && Schema.fold(type).contains("char");
                String auto = optional(rs, "IS_AUTOINCREMENT");
                Schema.Column column = new Schema.Column(rs.getString("COLUMN_NAME"),
                        character && size > 0 && size < Integer.MAX_VALUE ? type + "(" + size + ")" : type,
                        rs.getInt("NULLABLE") != DatabaseMetaData.columnNoNulls,
                        character ? size : -1, "YES".equals(auto), null);
                column.hasDefault = optional(rs, "COLUMN_DEF") != null;
                table.columns.add(column);
            }
        } finally {
            rs.close();
        }
    }

    private static String optional(ResultSet rs, String column) {
        try {
            return rs.getString(column);
        } catch (SQLException absent) {
            return null;
        }
    }

    private static void readPrimaryKey(DatabaseMetaData meta, String catalog, String schema, Schema.Table table)
            throws SQLException {
        ResultSet rs = meta.getPrimaryKeys(catalog, schema, table.name);
        Map<Integer, String> ordered = new java.util.TreeMap<Integer, String>();
        try {
            while (rs.next()) {
                ordered.put(rs.getInt("KEY_SEQ"), rs.getString("COLUMN_NAME"));
            }
        } finally {
            rs.close();
        }
        table.primaryKey.addAll(ordered.values());
    }

    private static void readForeignKeys(DatabaseMetaData meta, String catalog, String schema, Schema.Table table)
            throws SQLException {
        ResultSet rs = meta.getImportedKeys(catalog, schema, table.name);
        Map<String, Schema.ForeignKey> keys = new LinkedHashMap<String, Schema.ForeignKey>();
        try {
            while (rs.next()) {
                String target = rs.getString("PKTABLE_NAME");
                String name = rs.getString("FK_NAME");
                String id = (name == null || name.length() == 0 ? target + "#" + rs.getString("FKCOLUMN_NAME") : name);
                if (rs.getInt("KEY_SEQ") > 1 && name == null) {
                    id = target + "#" + keys.size();
                }
                Schema.ForeignKey fk = keys.get(id);
                if (fk == null) {
                    fk = new Schema.ForeignKey(name, target);
                    keys.put(id, fk);
                }
                fk.columns.add(rs.getString("FKCOLUMN_NAME"));
                fk.targetColumns.add(rs.getString("PKCOLUMN_NAME"));
            }
        } finally {
            rs.close();
        }
        table.foreignKeys.addAll(keys.values());
    }

    private static void readIndexes(DatabaseMetaData meta, String catalog, String schema, Schema.Table table)
            throws SQLException {
        ResultSet rs = meta.getIndexInfo(catalog, schema, table.name, false, true);
        Map<String, Schema.Index> indexes = new LinkedHashMap<String, Schema.Index>();
        try {
            while (rs.next()) {
                String name = rs.getString("INDEX_NAME");
                String column = rs.getString("COLUMN_NAME");
                if (name == null || column == null || rs.getShort("TYPE") == DatabaseMetaData.tableIndexStatistic) {
                    continue;
                }
                Schema.Index ix = indexes.get(name);
                if (ix == null) {
                    ix = new Schema.Index(name, !rs.getBoolean("NON_UNIQUE"));
                    indexes.put(name, ix);
                }
                ix.columns.add(column);
            }
        } finally {
            rs.close();
        }
        for (Schema.Index ix : indexes.values()) {
            // The primary key's own index is the key, not a secondary index.
            if (!ix.columns.equals(table.primaryKey)) {
                table.indexes.add(ix);
            }
        }
    }

    /// The leading keyword of a statement this tool lets through as read-only.
    private static final String[] READ_ONLY = {"select", "with", "explain", "show", "pragma", "describe", "values"};

    /// Runs `sql` and returns at most `maxRows` rows, header first. Anything
    /// but a read is refused before it reaches the engine, and the statement
    /// runs in a transaction that is rolled back, so a `WITH` that hides a
    /// write still changes nothing on an engine with transactional DDL.
    static List<List<String>> query(Connection connection, String sql, int maxRows) throws SQLException {
        if (!isReadOnly(sql)) {
            throw new SQLException("Only read-only statements are allowed here (SELECT, WITH, EXPLAIN, SHOW, PRAGMA)");
        }
        boolean auto = connection.getAutoCommit();
        connection.setAutoCommit(false);
        Statement st = connection.createStatement();
        try {
            st.setMaxRows(maxRows);
            List<List<String>> out = new ArrayList<List<String>>();
            if (st.execute(sql)) {
                ResultSet rs = st.getResultSet();
                try {
                    ResultSetMetaData md = rs.getMetaData();
                    List<String> header = new ArrayList<String>();
                    for (int i = 1; i <= md.getColumnCount(); i++) {
                        header.add(md.getColumnLabel(i));
                    }
                    out.add(header);
                    while (rs.next() && out.size() <= maxRows) {
                        List<String> row = new ArrayList<String>();
                        for (int i = 1; i <= md.getColumnCount(); i++) {
                            Object v = rs.getObject(i);
                            row.add(v == null ? null : v instanceof byte[] ? "<" + ((byte[]) v).length + " bytes>" : v.toString());
                        }
                        out.add(row);
                    }
                } finally {
                    rs.close();
                }
            }
            return out;
        } finally {
            st.close();
            connection.rollback();
            connection.setAutoCommit(auto);
        }
    }

    static boolean isReadOnly(String sql) {
        String s = sql == null ? "" : sql.trim();
        int semi = s.indexOf(';');
        if (semi >= 0 && semi < s.length() - 1 && s.substring(semi + 1).trim().length() > 0) {
            // More than one statement: the second could be anything.
            return false;
        }
        int end = 0;
        while (end < s.length() && Character.isLetter(s.charAt(end))) {
            end++;
        }
        String first = Schema.fold(s.substring(0, end));
        if ("pragma".equals(first) && s.indexOf('=') >= 0) {
            // PRAGMA name = value changes the connection or the file.
            return false;
        }
        boolean allowedFirst = false;
        for (String allowed : READ_ONLY) {
            if (allowed.equals(first)) {
                allowedFirst = true;
                break;
            }
        }
        return allowedFirst && !writesInside(s);
    }

    private static final String[] WRITE_WORDS = {"insert", "update", "delete", "merge", "upsert", "replace",
        "drop", "alter", "create", "truncate", "grant", "revoke", "call", "exec", "execute", "copy", "attach",
        "detach", "vacuum", "reindex", "lock", "set", "analyze", "into"};

    /// Whether a word that writes appears anywhere outside a quoted literal:
    /// `EXPLAIN ANALYZE DELETE ...` executes the delete on PostgreSQL, and
    /// `WITH x AS (DELETE ... RETURNING *) SELECT ...` is a write that starts
    /// with WITH. Over-refusing a read is fine; the console is read-only. The
    /// transaction is still rolled back, so this is the first of two locks.
    static boolean writesInside(String sql) {
        int i = 0;
        int n = sql.length();
        while (i < n) {
            char c = sql.charAt(i);
            if (c == '\'' || c == '"' || c == '`') {
                int close = sql.indexOf(c, i + 1);
                i = close < 0 ? n : close + 1;
                continue;
            }
            if (Character.isLetter(c)) {
                int start = i;
                while (i < n && (Character.isLetterOrDigit(sql.charAt(i)) || sql.charAt(i) == '_')) {
                    i++;
                }
                String word = Schema.fold(sql.substring(start, i));
                for (String w : WRITE_WORDS) {
                    if (w.equals(word)) {
                        return true;
                    }
                }
                continue;
            }
            i++;
        }
        return false;
    }
}
