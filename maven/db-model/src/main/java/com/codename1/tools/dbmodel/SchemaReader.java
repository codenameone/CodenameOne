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

    /// The PRAGMAs that only read; any other, and any with an argument, can write.
    private static final String[] READ_PRAGMAS = {"table_info", "table_xinfo", "table_list", "index_list",
        "index_info", "index_xinfo", "foreign_key_list", "database_list", "collation_list", "compile_options",
        "function_list", "module_list", "pragma_list", "encoding", "page_count", "page_size", "freelist_count",
        "schema_version", "user_version", "application_id", "journal_mode", "foreign_keys", "integrity_check",
        "quick_check", "foreign_key_check"};

    /// Seconds a console statement may run before the driver cancels it.
    static final int QUERY_TIMEOUT_SECONDS = 30;

    /// Runs `sql` and returns at most `maxRows` rows, header first. Three locks: anything
    /// but a read is refused before it reaches the engine, the connection is read-only
    /// (`DbModelCLI.connect`), and the statement runs in a transaction that is rolled back.
    static List<List<String>> query(Connection connection, String sql, int maxRows) throws SQLException {
        if (!isReadOnly(sql)) {
            throw new SQLException("Only read-only statements are allowed here (SELECT, WITH, EXPLAIN, SHOW, PRAGMA)");
        }
        boolean auto = connection.getAutoCommit();
        connection.setAutoCommit(false);
        Statement st = connection.createStatement();
        try {
            if (isOracle(connection)) {
                // ojdbc's setReadOnly is SET TRANSACTION READ ONLY, which ends with the
                // transaction; the rollback below ends it after every statement, so each
                // statement opens a read-only transaction of its own.
                st.execute("SET TRANSACTION READ ONLY");
            }
            st.setMaxRows(maxRows);
            st.setQueryTimeout(QUERY_TIMEOUT_SECONDS);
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

    private static boolean isOracle(Connection connection) throws SQLException {
        String product = connection.getMetaData().getDatabaseProductName();
        return product != null && product.regionMatches(true, 0, "Oracle", 0, 6);
    }

    static boolean isReadOnly(String sql) {
        List<String> words = new ArrayList<String>();
        // The words outside literals and comments; null when the text cannot be read
        // with confidence (an unterminated literal or comment, a second statement).
        if (sql == null || !words(sql, words) || words.isEmpty()) {
            return false;
        }
        String first = words.get(0);
        if ("pragma".equals(first)) {
            // PRAGMA name, nothing more: "= value", "(value)" and every other name may write.
            return words.size() == 2 && sql.indexOf('=') < 0 && sql.indexOf('(') < 0
                    && contains(READ_PRAGMAS, words.get(1));
        }
        if (!contains(READ_ONLY, first)) {
            return false;
        }
        for (String w : words) {
            if (contains(WRITE_WORDS, w)) {
                return false;
            }
        }
        return true;
    }

    private static boolean contains(String[] list, String word) {
        for (String s : list) {
            if (s.equals(word)) {
                return true;
            }
        }
        return false;
    }

    private static final String[] WRITE_WORDS = {"insert", "update", "delete", "merge", "upsert", "replace",
        "drop", "alter", "create", "truncate", "grant", "revoke", "call", "exec", "execute", "copy", "attach",
        "detach", "vacuum", "reindex", "lock", "set", "analyze", "into", "outfile", "dumpfile", "for", "do",
        "handler", "load", "prepare", "deallocate", "commit", "rollback", "begin", "start", "savepoint",
        "backup", "restore", "kill", "shutdown", "dbcc", "waitfor", "checkpoint"};

    /// Collects the words of `sql` outside quoted literals and comments, folded to lower
    /// case. Understands `--` line comments, `/* */` block comments and doubled quotes
    /// inside literals, so a quote inside a comment cannot hide a word. What engines read
    /// differently is refused rather than guessed at: `#` (a comment on MySQL, an operator
    /// on PostgreSQL), `$` (dollar quoting on PostgreSQL, an identifier character on
    /// MySQL) and a backslash (an escape in MySQL literals, a plain character in standard
    /// SQL) could each make this scanner and the engine disagree on where a literal ends.
    /// Also refused: an unterminated literal or comment, and a second statement.
    /// Over-refusing a read is fine; the console is read-only.
    static boolean words(String sql, List<String> out) {
        int i = 0;
        int n = sql.length();
        while (i < n) {
            char c = sql.charAt(i);
            // '[' is SQL Server's identifier quote: [a'] is one name there, and reading
            // the ' as a literal would hide everything after it from this scanner.
            if (c == '#' || c == '$' || c == '\\' || c == '[') {
                return false;
            }
            if (c == '-' && i + 1 < n && sql.charAt(i + 1) == '-') {
                while (i < n && sql.charAt(i) != '\n') {
                    i++;
                }
                continue;
            }
            if (c == '/' && i + 1 < n && sql.charAt(i + 1) == '*') {
                int close = sql.indexOf("*/", i + 2);
                if (close < 0) {
                    return false;
                }
                i = close + 2;
                continue;
            }
            if (c == '\'' || c == '"' || c == '`') {
                i++;
                boolean closed = false;
                while (i < n) {
                    char d = sql.charAt(i);
                    if (d == '\\') {
                        return false;
                    }
                    if (d == c) {
                        if (i + 1 < n && sql.charAt(i + 1) == c) {
                            i += 2;
                            continue;
                        }
                        closed = true;
                        i++;
                        break;
                    }
                    i++;
                }
                if (!closed) {
                    return false;
                }
                continue;
            }
            if (c == ';') {
                for (int k = i + 1; k < n; k++) {
                    if (!Character.isWhitespace(sql.charAt(k))) {
                        return false;
                    }
                }
                return true;
            }
            if (Character.isLetter(c) || c == '_') {
                int start = i;
                while (i < n && (Character.isLetterOrDigit(sql.charAt(i)) || sql.charAt(i) == '_')) {
                    i++;
                }
                out.add(Schema.fold(sql.substring(start, i)));
                continue;
            }
            i++;
        }
        return true;
    }
}
