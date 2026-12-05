/*
 * Copyright (c) 2026, Codename One and/or its affiliates.
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to
 * deal in the Software without restriction, including without limitation the
 * rights to use, copy, modify, merge, publish, distribute, sublicense, and/or
 * sell copies of the Software, and to permit persons to whom the Software is
 * furnished to do so.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING
 * FROM, OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS
 * IN THE SOFTWARE.
 */
package com.codenameone.examples.brickyard;

import com.codename1.backend.DataSource;
import com.codename1.backend.HttpServer;
import com.codename1.backend.Span;
import com.codename1.backend.Tracer;
import com.codename1.backend.Tracing;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/// Measures what one call costs the database: the statements it runs and the
/// rows they return, on the calling thread only.
///
/// It is a [Tracer]: the backend opens a client span per statement and sets
/// `db.response.returned_rows` on it, so counting spans is counting
/// statements without wrapping the data source. Scalability tests measure a
/// request path, add rows the path must not read, and measure again -- a path
/// that loads a whole table returns more rows the second time, one that looks
/// rows up one by one runs more statements.
final class Scale implements Tracer {
    private final Thread owner = Thread.currentThread();
    /// DELETE statements undoing every seed, run by `cleanup` newest first. The tests share one
    /// database per configuration with the app's other test classes, so a seed left behind (a
    /// learner with five million XP, a thousand markets) would change what those tests see.
    private static final List<String> UNDO = new ArrayList<String>();
    private int statements;
    private long rows;

    /// What `call` cost: `{statements, rows}`.
    static long[] measure(Call call) throws Exception {
        Scale probe = new Scale();
        Tracing.install(probe);
        try {
            call.run();
        } finally {
            Tracing.install(null);
        }
        return new long[] {probe.statements, probe.rows};
    }

    /// A request path to measure.
    interface Call {
        void run() throws Exception;
    }

    /// Copies the first row of `table` matching `where` `count` times in one
    /// statement. `overrides` pairs a column with the SQL expression it takes
    /// instead of the copied value; `seq.i` (1..count) makes values distinct and
    /// `src.<column>` reads the original. The key column must be overridden.
    static void copies(DataSource db, String table, String where, int count, String... overrides)
            throws Exception {
        String t = resolve(db, table);
        List cols = db.query("PRAGMA table_info(" + t + ")", new Object[0]);
        StringBuilder names = new StringBuilder();
        StringBuilder values = new StringBuilder();
        for (Object o : cols) {
            String col = String.valueOf(((Map) o).get("name"));
            String expr = "src." + col;
            for (int i = 0; i < overrides.length; i += 2) {
                if (norm(overrides[i]).equals(norm(col))) {
                    expr = overrides[i + 1];
                }
            }
            if (names.length() > 0) {
                names.append(", ");
                values.append(", ");
            }
            names.append(col);
            values.append(expr);
        }
        String seq = "WITH RECURSIVE seq(i) AS (SELECT 1 UNION ALL SELECT i + 1 FROM seq WHERE i < "
                + count + ") ";
        // Undo by the primary key, which the caller must override: keying on
        // any other column could delete rows the test never seeded.
        String pk = null;
        for (Object o : cols) {
            Object flag = ((Map) o).get("pk");
            if (flag != null && "1".equals(String.valueOf(flag))) {
                pk = String.valueOf(((Map) o).get("name"));
            } else if (flag != null && !"0".equals(String.valueOf(flag))) {
                // A composite key: one column of it doesn't name a row.
                throw new IllegalArgumentException(table + " has a composite primary key");
            }
        }
        String key = null;
        for (int i = 0; pk != null && i < overrides.length && key == null; i += 2) {
            if (norm(overrides[i]).equals(norm(pk)) && overrides[i + 1].indexOf("src.") < 0) {
                key = "DELETE FROM " + t + " WHERE " + pk + " IN (" + seq + "SELECT "
                        + overrides[i + 1] + " FROM seq)";
            }
        }
        if (key == null) {
            throw new IllegalArgumentException("copies of " + table + " must override its primary key " + pk);
        }
        db.execute(seq + "INSERT INTO " + t + " (" + names + ") SELECT " + values
                + " FROM (SELECT * FROM " + t + " WHERE " + where + " LIMIT 1) src, seq",
                new Object[0]);
        UNDO.add(key);
    }

    /// Registers rows the test inserted itself for `cleanup` to delete.
    static void forget(DataSource db, String table, String where) throws Exception {
        UNDO.add("DELETE FROM " + resolve(db, table) + " WHERE " + where);
    }

    /// Deletes everything `copies` and `forget` recorded, newest first. Call it from `@AfterEach`.
    static void cleanup(DataSource db) throws Exception {
        // Cleared whatever happens, so one failed delete never replays into the
        // next test's cleanup.
        // Every delete is attempted even when one fails, so one bad statement
        // doesn't leave the older seeds behind; the first failure is rethrown.
        Exception first = null;
        try {
            for (int i = UNDO.size() - 1; i >= 0; i--) {
                try {
                    db.execute(UNDO.get(i), new Object[0]);
                } catch (Exception err) {
                    if (first == null) {
                        first = err;
                    }
                }
            }
        } finally {
            UNDO.clear();
        }
        if (first != null) {
            throw first;
        }
    }

    /// The real name of an entity's table, matched without case or underscores.
    static String resolve(DataSource db, String table) throws Exception {
        List all;
        try {
            all = db.query("SELECT name FROM sqlite_master WHERE type = 'table'", new Object[0]);
        } catch (Exception notSqlite) {
            // The seeding below is SQLite's (sqlite_master, PRAGMA table_info,
            // a recursive CTE in a DELETE). What these tests measure -- how many
            // statements and rows a request costs -- does not depend on the
            // engine, and the sample's own run covers it on SQLite; on PostgreSQL,
            // MySQL, SQL Server and Oracle (sample-server-tests-on-database.sh)
            // the test is skipped, not ported four times.
            org.junit.jupiter.api.Assumptions.abort("scale seeding needs SQLite: " + notSqlite.getMessage());
            throw notSqlite;
        }
        List<String> seen = new ArrayList<String>();
        for (Object o : all) {
            String name = String.valueOf(((Map) o).get("name"));
            if (norm(name).equals(norm(table))) {
                return name;
            }
            seen.add(name);
        }
        throw new IllegalArgumentException("no table " + table + " in " + seen);
    }

    private static String norm(String s) {
        return s.replace("_", "").replace("\"", "").toLowerCase(Locale.ROOT);
    }

    @Override
    public boolean open(com.codename1.backend.Config config) {
        return true;
    }

    @Override
    public Span startSpan(String name, int kind, Span parent, String traceparent, String tracestate) {
        return new Probe(name, kind, Thread.currentThread() == owner);
    }

    @Override
    public void flush(int timeoutMillis) {
    }

    @Override
    public void shutdown(int timeoutMillis) {
    }

    @Override
    public HttpServer.Handler relay() {
        return null;
    }

    @Override
    public void metrics(Map out) {
    }

    private final class Probe extends Span {
        private final String name;
        private final int kind;
        private final boolean mine;

        Probe(String name, int kind, boolean mine) {
            this.name = name;
            this.kind = kind;
            this.mine = mine;
        }

        @Override
        public Span setAttribute(String key, String value) {
            if (mine && "db.system".equals(key)) {
                statements++;
            }
            return this;
        }

        @Override
        public Span setAttribute(String key, long value) {
            if (mine && "db.response.returned_rows".equals(key)) {
                rows += value;
            }
            return this;
        }

        @Override
        public Span setAttribute(String key, double value) {
            return this;
        }

        @Override
        public Span setAttribute(String key, boolean value) {
            return this;
        }

        @Override
        public Span recordException(Throwable error) {
            return this;
        }

        @Override
        public Span setError(String description) {
            return this;
        }

        @Override
        public Span updateName(String newName) {
            return this;
        }

        @Override
        public String getName() {
            return name;
        }

        @Override
        public int getKind() {
            return kind;
        }

        @Override
        public boolean isRecording() {
            return true;
        }

        @Override
        public String traceparent() {
            return "00-00000000000000000000000000000001-0000000000000001-01";
        }

        @Override
        public String tracestate() {
            return null;
        }

        @Override
        public void discard() {
        }

        @Override
        public void end() {
        }
    }
}
