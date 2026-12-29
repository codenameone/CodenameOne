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

import com.codename1.backend.annotations.Isolation;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UnsupportedEncodingException;
import java.util.List;
import java.util.Map;

import com.codename1.db.sql.Dialect;
import com.codename1.db.sql.Engines;
import com.codename1.db.sql.QueryRows;
import com.codename1.db.sql.ServerSession;
import com.codename1.db.sql.TransactionIsolation;
import java.util.HashMap;

/// One database API over SQLite, PostgreSQL and MySQL, chosen by URL.
///
/// ```
/// Database.open("/var/lib/app/app.db")
/// Database.open(":memory:")
/// Database.open("postgres://user:secret@db.internal:5432/app?sslmode=require")
/// Database.open("mysql://user:secret@db.internal/app?sslmode=require"
///               + "&sslrootcert=/etc/ssl/rds-ca.pem")
/// ```
///
/// The point of the single type is that a handler cannot tell which engine
/// answered it. Rows come back as column-name to value maps whose values are
/// always Long, Double, String, byte\[\] or null, whichever engine produced them --
/// so the same code developed against a local SQLite file runs against a managed
/// PostgreSQL without a branch. Parameters are always bound, never interpolated,
/// on all three.
///
/// TLS has five settings, and none of them is "encrypted but unverified".
/// `sslmode=require` (and its synonym `verify-full`) demands TLS whose
/// certificate chains to a trusted root AND carries the host's name;
/// `sslmode=verify-ca` demands a chain to the root named by `sslrootcert`, which
/// it requires, and does not check the name; `sslmode=disable` is plaintext,
/// deliberately; `sslmode=prefer` uses TLS when the server offers it and fails
/// loudly rather than silently downgrading when verification does not hold. A
/// managed instance or a development container that presents a private CA is
/// reached by naming it: `sslrootcert=/path/to/ca.pem`. MySQL's own spellings are
/// accepted too: `ssl-mode=DISABLED|PREFERRED|REQUIRED|VERIFY_CA|VERIFY_IDENTITY`
/// and `ssl-ca`.
///
/// Unlike libpq and MySQL Connector, `require` here verifies. Those clients read
/// `require` as "encrypt, trust any certificate", which an on-path peer satisfies
/// with a certificate of its own; a stock `mysql:8.4` container, whose generated
/// certificate names no host, is reached with `sslmode=verify-ca` and its
/// `ca.pem` instead.
///
/// SQLite goes through [Db], which is per-target: the engine is linked into
/// the binary on the translated side and reached through a JDBC driver on the
/// local Java SE side. PostgreSQL and MySQL are the SAME code on both targets --
/// they speak the wire protocol over [Tcp], so there is no driver to install
/// and nothing that can behave differently between the two.
///
/// Statements are written ONCE, in the portable form: ? for every parameter and
/// plain unquoted names. PostgreSQL binds $1 rather than ?, and that difference
/// stops inside [#execute] and [#query] -- see [Dialect#bind] --
/// rather than at every call site. SQL already written for one engine keeps
/// working: a statement carrying no ? at all is passed through untouched, so
/// hand-written $1 is left alone.
///
/// What differs between engines and used to be papered over by the caller:
/// [#lastInsertId] is meaningful for SQLite and MySQL and always 0 for
/// PostgreSQL, which has no such concept. [#insert] is the portable form of
/// that question -- it asks whichever way this engine answers -- and
/// [#dialect] exposes the rest of the differences for code that generates
/// schema.
public final class Database {
    private final Db sqlite;
    /// Db has no isClosed, so closure is recorded where it happens -- and VOLATILE,
    /// because isOpen() reads it without the monitor.
    ///
    /// close() holds the connection gate like every other operation on this class,
    /// so a closing thread publishes this inside it -- but the pool or health check
    /// asking isOpen() never takes that lock, and without a happens-before edge the
    /// memory model lets it keep seeing false indefinitely. The connection is then
    /// handed out again and fails on its next use.
    ///
    /// Volatile rather than synchronizing isOpen(): the caller asking whether a
    /// connection is usable is exactly the caller that must not block behind a
    /// statement already running on it. HttpServer publishes its own `running` flag
    /// the same way.
    private volatile boolean sqliteClosed; //NOPMD AvoidUsingVolatile - read without the monitor, see above
    /// The server session, or null when this connection is SQLite.
    private final ServerSession engine;
    /// When it was last given back to its pool, which alone reads and writes this, with its monitor held.
    long restingSince;
    private final String describedAs;
    /// WHICH ENGINE THIS IS, as the things that differ between them rather than as
    /// a name to branch on. Chosen from the URL before anything is connected, and
    /// immutable afterwards, so asking is free on the request path.
    private final Dialect dialect;

    private Database(Db sqlite, ServerSession engine, String describedAs,
                     Dialect dialect) throws IOException {
        this.sqlite = sqlite;
        this.engine = engine;
        this.describedAs = describedAs;
        this.dialect = dialect;
        this.boundStatements = boundStatementsFor(dialect);
    }

    /// The server engines this application can open, by canonical name. The
    /// build fills it from the URLs the application declares (see
    /// [#useEngine]); an engine nobody names is never referenced and is stripped.
    private static final Map<String, ServerSession.Connector> ENGINES =
            new HashMap<String, ServerSession.Connector>();

    static {
        BackendSqlPlatform.install();
    }

    /// Lets [#open] reach the engine `connector` serves, for example
    /// `Database.useEngine(com.codename1.db.sql.Postgres.CONNECTOR)`.
    ///
    /// An application rarely calls this: the build calls it for every engine
    /// named by a `cn1.datasource.url` in `application.properties` (or its
    /// profile files). Code that opens other URLs of its own names their engines
    /// here, which is also what puts each one in the binary.
    public static void useEngine(ServerSession.Connector connector) {
        synchronized (ENGINES) {
            ENGINES.put(connector.engine(), connector);
        }
    }

    private static ServerSession.Connector engineFor(String engine) throws IOException {
        ServerSession.Connector connector;
        synchronized (ENGINES) {
            connector = ENGINES.get(engine);
        }
        if (connector == null) {
            throw new IOException("The database URL names " + engine + ", which this "
                    + "application was not built with. The build includes the engines named by "
                    + "cn1.datasource.url in application.properties and its profile files -- a URL "
                    + "supplied only at run time (CN1_DATASOURCE_URL) is not seen. Declare one, "
                    + "for example cn1.datasource.url=${CN1_DATASOURCE_URL:" + engine
                    + "://localhost/app} in application-prod.properties, or call "
                    + "Database.useEngine with the engine's CONNECTOR.");
        }
        return connector;
    }

    /// A unit of work run inside [#transaction].
    public interface Work {
        Object run(Database db) throws Exception;
    }

    /// Opens the database the URL names. Anything that is not a recognised scheme
    /// is taken as a SQLite path, so an ordinary file name keeps working.
    public static Database open(String url) throws IOException {
        if (url == null) {
            throw new IOException("No database URL");
        }
        String wanted = Engines.named(url);
        if (wanted != null) {
            ServerSession.Connector connector = engineFor(wanted);
            Url parsed = Url.parse(url, Engines.defaultPort(wanted));
            ServerSession session = connector.connect(parsed.host, parsed.port,
                    parsed.path, parsed.user, parsed.password, parsed.sslMode,
                    parsed.caFile, parsed.timeoutMillis, parsed.socketTimeoutMillis);
            return new Database(null, session, parsed.describe(wanted), session.dialect());
        }
        refuseUnportableSqliteUri(url);
        return new Database(Db.open(url), null, "sqlite:" + url, Dialect.SQLITE);
    }

    /// Refuses a SQLite file: URI, because only one of the two runtimes reads it.
    ///
    /// sqlite-jdbc parses "file:app?mode=memory&cache=shared" as a URI and
    /// gives the local development loop a shared in-memory database. sqlite3_open
    /// does NOT unless the build turns URI handling on, so the SAME url in a
    /// packaged binary opens a disk file whose name is that whole string -- and
    /// the server persists where development was ephemeral, or fails outright in
    /// a read-only working directory.
    ///
    /// This class refuses jdbc:postgresql: for exactly this reason, and it is
    /// why the jdbc:sqlite: prefix is stripped on both arms rather than honoured
    /// on one. A spelling that cannot mean the same thing in both places is worth
    /// less than the confidence that they agree, so it is refused in both.
    private static void refuseUnportableSqliteUri(String url) throws IOException {
        String path = url;
        if (path.regionMatches(true, 0, "jdbc:sqlite:", 0, 12)) {
            path = path.substring(12);
        }
        // EVERY FORM THE DRIVER PARSES, not just the first one anybody reported.
        // The rule behind all three is one fact: the local Java SE loop hands the
        // string to sqlite-jdbc, which INTERPRETS it, and a packaged binary hands
        // it to sqlite3_open, which reads the whole thing as a FILE NAME -- the C
        // call takes no URI flag. So each of these is a different database, or
        // different settings, before and after packaging. Measured against the
        // bundled driver rather than assumed:
        //
        //   file:/tmp/x.db          opens /tmp/x.db          (native: a file called "file:/tmp/x.db")
        //   /tmp/x.db?foreign_keys=on  opens /tmp/x.db, foreign keys ON
        //                                                    (native: a file called "x.db?foreign_keys=on", no pragma)
        //   :resource:a/b.db        read from the classpath   (native: a file called ":resource:a/b.db")
        //
        // The second is the one that bites hardest: it opens a real database on
        // both arms, so nothing fails -- they are just different files with
        // different integrity rules.
        //
        // This is Database's door rather than Db's on purpose: Db is the
        // per-arm primitive and its two implementations are ALLOWED to differ,
        // while Database is the one API that promises the same answer on both.
        if (path.regionMatches(true, 0, "file:", 0, 5)) {
            throw new IOException("A SQLite file: URI is not portable here: the local Java SE "
                    + "loop hands it to a driver that parses it, and a packaged binary hands "
                    + "it to sqlite3_open, which reads the whole string as a FILE NAME -- so "
                    + "the same URL is an in-memory database in development and a file on "
                    + "disk in production. Use a plain path, or \":memory:\".");
        }
        if (path.regionMatches(true, 0, ":resource:", 0, 10)) {
            throw new IOException("A SQLite :resource: URL is not portable here: the local "
                    + "Java SE loop reads it from the classpath and a packaged binary opens a "
                    + "FILE of that name. Use a plain path, or \":memory:\".");
        }
        int query = path.indexOf('?');
        if (query >= 0) {
            throw new IOException("A SQLite URL cannot carry " + path.substring(query)
                    + ": the local Java SE loop reads it as driver settings and opens "
                    + path.substring(0, query) + ", while a packaged binary opens a FILE "
                    + "whose name includes it and applies no settings at all -- two "
                    + "different databases, neither of which fails. Set pragmas with "
                    + "execute() after opening, which runs on both.");
        }
    }

    /// Wraps an already-open SQLite handle, for code that opened one directly.
    public static Database of(Db db) throws IOException {
        return new Database(db, null, "sqlite", Dialect.SQLITE);
    }

    /// Synchronized, like the two below, because a shared session is not safe to
    /// interleave -- and for the network engines it is worse than interleaved
    /// transactions.
    ///
    /// Postgres and MySql each own a Wire, and a Wire owns ONE 16KB buffer with a
    /// position and a limit, plus one output stream it builds every message in.
    /// MySql also carries the packet sequence number. Two handlers calling at once
    /// therefore write into the same message buffer, move each other's parse
    /// position and desynchronize the sequence: that is protocol corruption, not
    /// merely one request's work committed by another's COMMIT.
    ///
    /// The SQLite path delegates to Db, which holds a gate of its own like this one.
    /// Holding this one first is safe -- the order is always Database then Db,
    /// never the reverse -- and Db's gate is reentrant for the callbacks.
    public int execute(String sql, Object[] params) throws IOException {
        enterReady();
        try {
            return executeEntered(sql, params);
        } finally {
            exit();
        }
    }

    /// [#execute(String, Object[])], writing [#lastInsertId()] into
    /// `lastInsertId[0]` under the same hold of the connection: no other
    /// statement can come between the two, and the DB-API layer, which reads
    /// both after every statement, pays for one entry rather than two.
    public int execute(String sql, Object[] params, long[] lastInsertId) throws IOException {
        enterReady();
        try {
            int changed = executeEntered(sql, params, lastInsertId);
            if (sqlite == null) {
                lastInsertId[0] = lastInsertIdEntered();
            }
            return changed;
        } finally {
            exit();
        }
    }

    private int executeEntered(String sql, Object[] params) throws IOException {
        return executeEntered(sql, params, null);
    }

    /// With `lastInsertId`, SQLite fills it under the same engine lock as
    /// the statement, rather than taking that lock a second time.
    private int executeEntered(String sql, Object[] params, long[] lastInsertId) throws IOException {
        // A span per statement when a tracer is installed; see Tracing.startDatabase.
        Span span = Tracing.startDatabase(dialect.getName(), sql);
        if (span == null) {
            return executeUntraced(sql, params, lastInsertId);
        }
        Throwable failure = null;
        try {
            return executeUntraced(sql, params, lastInsertId);
        } catch (IOException err) {
            failure = err;
            throw err;
        } catch (RuntimeException err) {
            failure = err;
            throw err;
        } finally {
            Tracing.endDatabase(span, failure);
        }
    }

    /// Registers a scalar SQL function `name` taking `argc` arguments (-1 for
    /// any number) on this connection; a later registration of the same name
    /// and count replaces it. The body receives null, `Long`, `Double`,
    /// `String` or `byte[]` arguments, and may answer any of those, a
    /// `Boolean` or another `Number`; whatever it throws becomes the
    /// statement's error.
    ///
    /// SQLite only: PostgreSQL and MySQL run functions inside the server and
    /// cannot call back into this process, so the answer there is false and
    /// nothing is registered.
    ///
    /// The body runs on the thread executing the statement, while this
    /// connection is held; it must not use the same connection itself.
    public boolean createFunction(String name, int argc,
            java.util.function.Function<Object[], Object> body) throws IOException {
        if (name == null || body == null) {
            throw new IllegalArgumentException("a function needs a name and a body");
        }
        if (sqlite == null) {
            return false;
        }
        enter();
        try {
            return sqlite.createFunction(name, argc, body);
        } finally {
            exit();
        }
    }

    private int executeUntraced(String sql, Object[] params, long[] lastInsertId) throws IOException {
        // Every engine's failure surfaces as a DataAccessException, which
        // @Transactional rolls back for; see that class.
        try {
            params = portableParameters(params);
            String rendered = bind(sql, params);
            if (sqlite != null) {
                return sqlite.execute(rendered, params, lastInsertId);
            }
            return engine.execute(rendered, params);
        } catch (IOException err) {
            throw DataAccessException.of(err);
        }
    }

    /// Runs a query and returns every row as a column-name to value map.
    public List query(String sql, Object[] params) throws IOException {
        return query(sql, params, false);
    }

    /// Runs a query and returns every row as an `Object[]` of its values, in the
    /// order the statement projects them. [#columnNames] and [#columnTypes]
    /// answer for the result exactly as they do for [#query].
    ///
    /// For code that reads rows by position -- a database driver, a
    /// serializer -- and would otherwise turn each map straight back into an
    /// array: on SQLite the rows are built that way to begin with, which saves
    /// a map and its entries per row.
    public List queryPositional(String sql, Object[] params) throws IOException {
        return query(sql, params, true);
    }

    /// [#queryPositional] into `out`, a list the caller owns and reuses,
    /// answering the column names in projection order. The names are shared
    /// and must not be changed. Only SQLite answers this way; every other engine
    /// answers null and adds nothing, and the caller uses [#queryPositional].
    /// The DB-API layer runs a statement through here: a result list per
    /// statement, then a copy of its rows into a list of its own, was most of
    /// what a one-row query allocated.
    public String[] queryPositionalInto(String sql, Object[] params, List out) throws IOException {
        if (sqlite == null) {
            return null;
        }
        enterReady();
        try {
            Span span = Tracing.startDatabase(dialect.getName(), sql);
            if (span == null) {
                return queryIntoUntraced(sql, params, out);
            }
            Throwable failure = null;
            try {
                int before = out.size();
                String[] names = queryIntoUntraced(sql, params, out);
                Tracing.setAttribute(span, "db.response.returned_rows", out.size() - before);
                return names;
            } catch (IOException err) {
                failure = err;
                throw err;
            } catch (RuntimeException err) {
                failure = err;
                throw err;
            } finally {
                Tracing.endDatabase(span, failure);
            }
        } finally {
            exit();
        }
    }

    private String[] queryIntoUntraced(String sql, Object[] params, List out) throws IOException {
        try {
            params = portableParameters(params);
            return sqlite.queryPositionalInto(bind(sql, params), params, out);
        } catch (IOException err) {
            throw DataAccessException.of(err);
        }
    }

    private List query(String sql, Object[] params, boolean positional) throws IOException {
        enterReady();
        try {
            Span span = Tracing.startDatabase(dialect.getName(), sql);
            if (span == null) {
                return queryUntraced(sql, params, positional);
            }
            Throwable failure = null;
            try {
                List rows = queryUntraced(sql, params, positional);
                // Through the guarded hook: a tracer that throws here must not turn a
                // query that succeeded into a failure, and discard its rows.
                Tracing.setAttribute(span, "db.response.returned_rows", rows.size());
                return rows;
            } catch (IOException err) {
                failure = err;
                throw err;
            } catch (RuntimeException err) {
                failure = err;
                throw err;
            } finally {
                Tracing.endDatabase(span, failure);
            }
        } finally {
            exit();
        }
    }

    /// The column names of a query, in projection order, even when it returned
    /// no rows; null for rows this class did not produce.
    public static String[] columnNames(List rows) {
        if (rows instanceof QueryRows) {
            return ((QueryRows) rows).getColumnNames();
        }
        return null;
    }

    /// The kind of each column of a result `query` returned, in the order the
    /// statement projects them, for the columns whose values come back as text
    /// that still has to be parsed: `"decimal"` (an exact DECIMAL or NUMERIC,
    /// kept as its digits), `"date"`, `"datetime"` (no zone), `"datetimetz"`
    /// (PostgreSQL's timestamp with time zone, which carries its offset),
    /// `"time"` and `"timetz"` (PostgreSQL's time with time zone, which carries
    /// its offset). Every other column is null, because its value is already the
    /// Long, Double, String or byte\[\] it is.
    ///
    /// Answers null for rows this class did not produce, and for SQLite, which
    /// has no column types to report.
    public static String[] columnTypes(List rows) {
        if (rows instanceof QueryRows) {
            return ((QueryRows) rows).getColumnTypes();
        }
        return null;
    }

    private List queryUntraced(String sql, Object[] params, boolean positional) throws IOException {
        try {
            params = portableParameters(params);
            String rendered = bind(sql, params);
            if (sqlite != null) {
                return positional ? sqlite.queryPositional(rendered, params) : sqlite.query(rendered, params);
            }
            List rows = engine.query(rendered, params);
            return positional ? positional(rows) : rows;
        } catch (IOException err) {
            throw DataAccessException.of(err);
        }
    }

    // The network engines' rows, as queryPositional answers them. Their
    // protocols hand rows over one value at a time, so there is no map to save;
    // this keeps the one API answering one shape on every engine.
    private static List positional(List rows) {
        if (!(rows instanceof QueryRows)) {
            return rows;
        }
        QueryRows from = (QueryRows) rows;
        String[] names = from.getColumnNames();
        if (names == null) {
            return rows;
        }
        QueryRows out = new QueryRows(from.size());
        out.setColumnNames(names);
        out.setColumnTypes(from.getColumnTypes());
        for (int i = 0; i < from.size(); i++) {
            Object entry = from.get(i);
            Object[] values = new Object[names.length];
            if (entry instanceof Map) {
                Map row = (Map) entry;
                for (int c = 0; c < names.length; c++) {
                    values[c] = row.get(names[c]);
                }
            }
            out.add(values);
        }
        return out;
    }

    /// The one row a query is expected to return, or null when it returns none.
    ///
    /// Its own method because the alternative is written at every call site and
    /// is wrong in the same way each time: reading get(0) off a list without
    /// looking at its size, which is an IndexOutOfBoundsException on the day the
    /// row is missing rather than the null the code above it is already written to
    /// handle. More than one row is a bug in the statement, and it is reported as
    /// one rather than silently discarded.
    public Map queryOne(String sql, Object[] params) throws IOException {
        enter();
        try {
            List rows = query(sql, params);
            if (rows.isEmpty()) {
                return null;
            }
            if (rows.size() > 1) {
                throw new DataAccessException("Expected at most one row and the query returned "
                        + rows.size() + ": [" + sql + "]");
            }
            return (Map) rows.get(0);
        } finally {
            exit();
        }
    }

    /// Runs an INSERT and answers the key the database generated for it.
    ///
    /// This is the operation the engines disagree about most and the one an
    /// application needs most often. SQLite and MySQL assign the key and hold it
    /// until asked -- [#lastInsertId] -- while PostgreSQL has no such
    /// concept at all, and the only way to learn the key there is to ask the
    /// INSERT itself for it with a RETURNING clause. Written by hand that is a
    /// branch on the engine at every insert; here the dialect knows which it is.
    ///
    /// `idColumn` names the generated column, which is what RETURNING
    /// needs. It is quoted for the engine, so a column named "order" or one whose
    /// case matters is spelled correctly rather than folded.
    ///
    /// ONE ROW. A statement whose VALUES clause names more than one tuple is
    /// refused before it runs, because the three engines key a multi-row insert
    /// differently and there is no answer that means the same thing on all of
    /// them. A statement whose row count its text does NOT show -- an
    /// INSERT ... SELECT -- is refused on PostgreSQL, where RETURNING counts the
    /// rows for certain, and answers with the engine's last-insert-id on the
    /// other two, where asking would mean trusting MySQL's affected-row count,
    /// which says two for an upsert that touched one row. Use execute() for a
    /// statement that inserts an unknown number of rows.
    ///
    /// @param sql an INSERT in the portable form, with no RETURNING of its own
    /// @return the generated key, or 0 where the statement inserted no row -- an
    /// ignored conflict, most often -- or where the engine generated none
    public long insert(String sql, Object[] params, String idColumn)
            throws IOException {
        enterReady();
        try {
            // One span for the insert, whatever it runs to learn its key: the
            // statements it issues through execute and query find this one current
            // and add none of their own.
            Span span = Tracing.startDatabase(dialect.getName(), sql);
            if (span == null) {
                try {
                    return insertUntraced(sql, params, idColumn);
                } catch (IOException err) {
                    throw DataAccessException.of(err);
                }
            }
            Throwable failure = null;
            try {
                return insertUntraced(sql, params, idColumn);
            } catch (IOException err) {
                failure = err;
                throw DataAccessException.of(err);
            } catch (RuntimeException err) {
                failure = err;
                throw err;
            } finally {
                Tracing.endDatabase(span, failure);
            }
        } finally {
            exit();
        }
    }

    private long insertUntraced(String sql, Object[] params, String idColumn)
            throws IOException {
        if (idColumn == null || idColumn.length() == 0) {
            throw new IOException("insert needs the name of the generated key column");
        }
        // ONE ROW, OR THE ANSWER IS THREE DIFFERENT ANSWERS. A multi-row insert
        // leaves SQLite reporting the LAST key, MySQL the FIRST, and PostgreSQL
        // returning a row per insert -- which the single-row read below then
        // refuses, AFTER the rows are committed, so the caller sees a failure for
        // a mutation that happened. There is no key this method could return that
        // means the same thing on all three, so the statement is refused instead,
        // before it runs.
        int tuples = dialect.countInsertRows(sql);
        if (tuples == Dialect.VERSION_GATED) {
            throw new IOException("This statement's tuples sit behind a MySQL version-gated "
                    + "comment, so how many rows it inserts depends on the server and this "
                    + "client cannot ask. insert() answers with ONE generated key; use "
                    + "execute() for a statement whose shape the server decides: [" + sql + "]");
        }
        if (tuples < 0) {
            // AN INSERT WHOSE ROWS COME FROM A QUERY -- INSERT ... SELECT, or
            // MySQL's INSERT ... TABLE. How many rows it writes is the server's
            // answer, so the one key this method promises is not available:
            // SQLite and MySQL hand back one engine-specific id for however many
            // rows were written, and PostgreSQL noticed only AFTER the rows had
            // committed, from the number of RETURNING rows. Refused here, before
            // it runs, so nothing is committed behind the message. The forms
            // that write exactly one row without a tuple list -- DEFAULT VALUES,
            // and MySQL's SET -- count as one and are unaffected.
            throw new IOException("This statement's rows come from a query, so how many it "
                    + "inserts is decided by the data and insert() answers with ONE "
                    + "generated key. Use execute(), and read the keys back with a query: ["
                    + sql + "]");
        }
        if (tuples > 1) {
            throw new IOException("insert() answers with ONE generated key and this "
                    + "statement inserts " + tuples + " rows, which the three engines key "
                    + "differently (SQLite reports the last, MySQL the first, PostgreSQL "
                    + "every one). Use execute() for a multi-row insert, or insert the rows "
                    + "one at a time: [" + sql + "]");
        }
        if (!dialect.upsertKeysThroughReturning() && dialect.updatesOnConflict(sql)) {
            // AN UPSERT HAS NO GENERATED KEY TO READ on these two. When the
            // UPDATE branch runs, SQLite leaves last_insert_rowid() holding
            // whatever this connection inserted before and MySQL's
            // LAST_INSERT_ID() does not identify the updated row either -- so
            // insert() answered with ANOTHER ROW'S key, and the caller wrote it
            // into the object it believes it just stored. PostgreSQL gets the
            // real key from RETURNING and is left alone; this refusal is
            // therefore engine-specific, which is the honest shape of it.
            //
            // The STATEMENT is refused rather than the execution, because which
            // branch an upsert takes depends on the rows that happen to be
            // there: there is no run in which the key is reliably right. And it
            // is refused BEFORE the statement runs, so nothing is committed
            // behind the exception.
            throw new IOException("This statement updates a row when it conflicts, and "
                    + dialect.getName() + " reports no generated key for the row it "
                    + "updated -- last_insert_rowid() and LAST_INSERT_ID() answer for the "
                    + "CONNECTION, so insert() would return a key belonging to some earlier "
                    + "row, and Oracle's MERGE takes no RETURNING. Use execute() and read the "
                    + "key back with a query: [" + sql + "]");
        }
        if (!dialect.generatedKeysThroughReturning()) {
            // THE ROW COUNT DECIDES. last_insert_rowid() and LAST_INSERT_ID()
            // answer for the CONNECTION, not for the statement: after an
            // "INSERT OR IGNORE" (or MySQL's "INSERT IGNORE") that conflicted,
            // they still hold the id of whatever this connection inserted
            // before, so the caller writes ANOTHER ROW'S key into the object it
            // believes it just stored. Zero is what PostgreSQL already answers
            // here -- a RETURNING that matched nothing -- so the three agree.
            int changed = execute(sql, params);
            if (changed == 0) {
                return 0;
            }
            // NOT CHECKED AGAINST THE TUPLE COUNT. MySQL reports TWO affected
            // rows for a single-tuple "INSERT ... ON DUPLICATE KEY UPDATE" that
            // updated a row, and for REPLACE, so reading that number as "how
            // many rows this inserted" refused an ordinary upsert -- after it
            // had committed. The count of tuples is what the preflight above
            // decides on, and it reads the statement rather than the engine's
            // accounting.
            return lastInsertId();
        }
        // RETURNING makes this a statement that answers with rows, so it goes
        // through query rather than execute. Appended AFTER the portable form is
        // rendered would mean rendering twice; appending before costs nothing
        // because the clause holds no placeholder.
        // Not queryOne: a statement this could not see through -- INSERT ...
        // SELECT, which has no VALUES to count -- would fail its "at most one
        // row" check with a message about a query, for an insert that committed.
        // The count says the same thing in the caller's terms.
        List returned = query(withReturning(sql, idColumn), params);
        if (returned.isEmpty()) {
            return 0;
        }
        if (returned.size() > 1) {
            // RETURNING yields one row per row inserted, which is a count of
            // rows rather than of MySQL's accounting, so this one is sound. It
            // catches what the preflight cannot read -- an INSERT ... SELECT --
            // and the rows are committed by the time it does, which is what the
            // message says.
            throw new IOException("insert() answers with ONE generated key and this "
                    + "statement inserted " + returned.size() + " rows, which are committed. "
                    + "Use execute() for a statement that inserts more than one row: ["
                    + sql + "]");
        }
        Map row = (Map) returned.get(0);
        Object value = row.values().iterator().next();
        if (value instanceof Number) {
            // instanceof rather than a cast whose failure is caught: a failed cast
            // does not throw under ParparVM, it hands the wrong object on and the
            // next instruction reads a native crash out of it.
            return ((Number) value).longValue();
        }
        // A NUMERIC key comes back as exact TEXT, on purpose: PostgreSQL's decoder
        // will not put an arbitrary-precision value through a double, and
        // "numeric(19,0) DEFAULT nextval(...)" is an ordinary way to spell a key.
        // Refusing it here threw after the insert had committed. Values is the one
        // place that parses such text exactly -- it is a leaf converter with no
        // reference back to this class, so using it here adds no cycle.
        Long parsed = com.codename1.impl.orm.Values.asLongObject(value);
        if (parsed != null) {
            return parsed.longValue();
        }
        throw new IOException("The generated key came back as null, so the column named is "
                + "not the generated one: " + idColumn);
    }

    /// `sql` with a RETURNING clause, placed INSIDE the statement.
    ///
    /// A trailing semicolon is where this goes wrong if nobody looks for it:
    /// appending to "INSERT INTO t (a) VALUES (?);" gives
    /// "INSERT INTO t (a) VALUES (?); RETURNING id", which is two statements, the
    /// second of which is not SQL. A trailing comment is the same defect wearing
    /// a different hat -- "INSERT ... VALUES (?) -- why" swallows the clause and
    /// the insert then reports a key of zero for a row it wrote. The same call
    /// works on SQLite and MySQL, which never append anything, so either one is a
    /// portability hole in exactly the engine this method exists for.
    ///
    /// Whatever followed the statement is kept and follows the clause, so the
    /// terminator still terminates and the comment still explains.
    private String withReturning(String sql, String idColumn) throws IOException {
        int end = dialect.endOfStatement(sql);
        return sql.substring(0, end) + dialect.returningClause(dialect.quote(idColumn))
                + sql.substring(end);
    }

    /// How this connection's engine spells what the three of them spell
    /// differently: parameter placeholders, identifier quoting, column types, the
    /// declaration of a generated key.
    ///
    /// Statements passed to [#execute] and [#query] are already
    /// rendered through it, so ordinary code never needs this. Schema generation
    /// does -- it has to ask what this engine calls a 64-bit integer.
    public Dialect dialect() {
        return dialect;
    }

    /// The statement as this engine wants it. See [Dialect#bind]: a portable
    /// statement binds ? and PostgreSQL is handed $1, $2; a statement that carries
    /// no placeholder at all is passed through untouched, which is what keeps SQL
    /// written for one engine working.
    private String bind(String sql, Object[] params) throws IOException {
        int paramCount = params == null ? 0 : params.length;
        BoundCache cache = boundStatements;
        Bound[] slots = cache.slots;
        int hash = sql.hashCode();
        int slot = hash & (BOUND_STATEMENT_CACHE_SIZE - 1);
        Bound hit = slots[slot];
        if (hit != null && hit.paramCount == paramCount && hit.sql.equals(sql)) {
            refuseNulInTextParameters(params);
            return hit.rendered;
        }
        if (sql.indexOf('?') < 0 && atMostOneFinalSemicolon(sql) && !mayBeConditionalDdl(sql)) {
            // NEITHER SCAN CAN CHANGE THIS ONE: with no ? there is nothing to
            // render, and Dialect.bind's other rewrite -- CREATE ... IF NOT
            // EXISTS and DROP ... IF EXISTS in the spelling of an engine that
            // lacks them, SQL Server and Oracle -- only applies to a statement
            // mayBeConditionalDdl lets through to it; with no ; but a final one there is no second
            // statement for hasTrailingStatement to find, whatever is quoted.
            // sqlite-utils names every savepoint afresh -- SAVEPOINT
            // sqlite_utils_<random> -- so these never repeat, never hit the
            // cache, and both full scans ran for each, measured at 4% of
            // a SQLite log writer.
            refuseNulInTextParameters(params);
            return sql;
        }
        // With no ; but a final one there is no second statement to find, so
        // only a statement carrying an inner ; pays for the scan; the render
        // below still runs for the ?s.
        if (!atMostOneFinalSemicolon(sql) && dialect.hasTrailingStatement(sql)) {
            // SQLITE RUNS THE FIRST ONE AND DROPS THE REST, reporting success:
            // sqlite3_prepare_v2 is called with a null tail pointer, so
            // "INSERT INTO audit(v) VALUES (?); DELETE FROM jobs" inserts the
            // row and never deletes anything. PostgreSQL and MySQL refuse the
            // same string. Measured on all three -- and of the two answers, a
            // silent partial execution is the one nobody can debug, so this
            // makes SQLite agree with the engines that refuse.
            throw new IOException("This is more than one statement, and the three engines "
                    + "disagree about it: SQLite runs the FIRST and silently ignores the "
                    + "rest, while PostgreSQL and MySQL refuse it. Send them one at a time, "
                    + "or use inTransaction() to group them: [" + sql + "]");
        }
        refuseNulInTextParameters(params);
        String rendered = dialect.bind(sql, paramCount);
        // ADMITTED ON ITS SECOND SIGHTING. A migration sends hundreds of
        // statements that never come again -- sqlite-utils' table rebuilds
        // name a fresh random table each time -- and an application can run about 2,000
        // distinct statements next to a dozen it repeats tens of thousands of
        // times. Admitting every miss let the one-offs evict the hot ones from
        // all 256 slots, measured: the cache almost never hit. A statement now
        // takes a slot only when the same hash missed there before, so a
        // one-off costs one int and never displaces what repeats.
        int[] seen = cache.seen;
        if (seen[slot] == hash) {
            slots[slot] = new Bound(sql, paramCount, rendered);
        } else {
            seen[slot] = hash;
        }
        return rendered;
    }

    /// False only for a statement Dialect.conditionalDdl cannot rewrite: one
    /// starting, after blanks, with none of CREATE, DROP or ALTER, nor a comment
    /// that could precede one. ALTER is there for "ALTER TABLE t ADD COLUMN c",
    /// which SQL Server and Oracle accept only without the COLUMN: leaving it
    /// out sent the security schema's V10 to both engines as written, and every
    /// server on them failed its migrations.
    private static boolean mayBeConditionalDdl(String sql) {
        int i = 0;
        int n = sql.length();
        while (i < n && sql.charAt(i) <= ' ') {
            i++;
        }
        if (i >= n) {
            return false;
        }
        char c = sql.charAt(i);
        return c == '-' || c == '/' || c == '#'
                || sql.regionMatches(true, i, "CREATE", 0, 6)
                || sql.regionMatches(true, i, "DROP", 0, 4)
                || sql.regionMatches(true, i, "ALTER", 0, 5);
    }

    /// True when `sql` holds no `;`, or exactly one as its last character
    /// that is not a blank.
    private static boolean atMostOneFinalSemicolon(String sql) {
        int semi = sql.indexOf(';');
        if (semi < 0) {
            return true;
        }
        for (int i = sql.length() - 1; i > semi; i--) {
            char c = sql.charAt(i);
            if (c != ' ' && c != '\t' && c != '\n' && c != '\r') {
                return false;
            }
        }
        return true;
    }

    /// What [#bind] answered for a statement, by its SQL.
    ///
    /// Both questions bind asks -- is this one statement, and how does this
    /// engine spell its placeholders -- depend on nothing but the text and
    /// the count, and an application sends the same few statements over and
    /// over. Scanning each one again on every call was a cost CPython's
    /// sqlite3 does not have, measured on a SQLite log writer.
    ///
    /// DIRECT MAPPED, never locked and never copied: a statement has one slot,
    /// chosen by its hash, and a newer statement with the same slot replaces
    /// it. An entry is immutable, so a thread reading a slot another is
    /// writing sees the old entry or the new one, and either is checked
    /// against the SQL before it is used; a lost write is only recomputed.
    /// A synchronized map gave bind a monitor and a full frame on every
    /// statement, and a copy-on-write map copied itself on every miss -- a
    /// migration sends hundreds of distinct statements, and that copy was
    /// measured costing more than the scans the cache saves.
    ///
    /// ONE PER DIALECT, shared by every connection that speaks it: the answer
    /// depends on the text, the count and the dialect, never on the
    /// connection, and an application that opens a Database per unit of work
    /// (an application may open one per request) otherwise starts every unit with a cold
    /// cache and scans every statement again.
    private final BoundCache boundStatements;

    private static final int BOUND_STATEMENT_CACHE_SIZE = 256;

    private static final BoundCache SQLITE_BOUND = new BoundCache();
    private static final BoundCache POSTGRES_BOUND = new BoundCache();
    private static final BoundCache MYSQL_BOUND = new BoundCache();
    private static final BoundCache MARIADB_BOUND = new BoundCache();

    /// The shared cache for a dialect; a dialect outside the four gets one of
    /// its own, which is only ever colder, never wrong.
    private static BoundCache boundStatementsFor(Dialect d) {
        if (d == Dialect.SQLITE) { //NOPMD CompareObjectsWithEquals - the dialects are singletons
            return SQLITE_BOUND;
        }
        if (d == Dialect.POSTGRES) { //NOPMD CompareObjectsWithEquals - the dialects are singletons
            return POSTGRES_BOUND;
        }
        if (d == Dialect.MYSQL) { //NOPMD CompareObjectsWithEquals - the dialects are singletons
            return MYSQL_BOUND;
        }
        if (d == Dialect.MARIADB) { //NOPMD CompareObjectsWithEquals - the dialects are singletons
            return MARIADB_BOUND;
        }
        return new BoundCache();
    }

    /// The slots of [#bind]'s cache, and beside each the hash of the last
    /// statement that missed there, which is what admits a statement on its
    /// second miss. Both arrays are written without a lock, as the slots
    /// always were: an int is never torn, and a stale one only delays an
    /// admission by a call.
    private static final class BoundCache {
        final Bound[] slots = new Bound[BOUND_STATEMENT_CACHE_SIZE];
        final int[] seen = new int[BOUND_STATEMENT_CACHE_SIZE];
    }

    /// One answer of [#bind]: the statement, the parameter count it was
    /// rendered for, and the text.
    private static final class Bound {
        final String sql;
        final int paramCount;
        final String rendered;

        Bound(String sql, int paramCount, String rendered) {
            this.sql = sql;
            this.paramCount = paramCount;
            this.rendered = rendered;
        }
    }

    /// A power of two: the slot is the hash masked by one less than this.

    // Refuses a NUL inside a bound string, on every engine.
    //
    // PostgreSQL cannot hold a zero byte in a text value -- it answers
    // "invalid byte sequence for encoding UTF8: 0x00" -- while SQLite and MySQL
    // store one, because both keep text with a length rather than a terminator.
    // Measured on all three. So the same parameter wrote a row on two engines
    // and failed on the third, which is the divergence this layer exists to
    // remove.
    //
    // Here rather than only in the ORM: [#execute], [#query] and
    // [#insert] all pass through this method, and a caller writing its own
    // SQL through Database or DataSource has exactly the same claim on a
    // portable answer as one going through a dao. The ORM keeps its own check
    // because it can name the FIELD, which this cannot.
    //
    // A byte\[\] parameter is untouched: that is where a NUL belongs, and all
    // three store one.
    /// `params` with the values the engines encode differently replaced by
    /// ones they agree on.
    ///
    /// A Boolean is the case. The generated entity access already binds 0 or 1
    /// -- every engine stores a boolean as an integer here, which is what lets
    /// one decoding path read it back -- but a caller writing its own SQL binds
    /// the Boolean itself, and then the encoders disagree: measured, SQLite and
    /// MySQL bind it as 1 while PostgreSQL sends "t" and its own SMALLINT column
    /// refuses it with "invalid input syntax for type smallint". The raw path has
    /// the same claim on a portable answer as the ORM, so it gets the same
    /// encoding.
    ///
    /// The caller's array is never written to: a new one is made only when
    /// there is something to change, so the common case allocates nothing and a
    /// caller reusing its array across calls is unaffected.
    private static Object[] portableParameters(Object[] params) {
        if (params == null) {
            return null;
        }
        Object[] out = params;
        for (int iter = 0 ; iter < params.length ; iter++) {
            Object canonical = canonical(params[iter]);
            if (canonical != params[iter]) { //NOPMD CompareObjectsWithEquals - copy only when canonical() replaced the object
                if (out == params) { //NOPMD CompareObjectsWithEquals - whether the array was already copied
                    out = new Object[params.length];
                    System.arraycopy(params, 0, out, 0, params.length);
                }
                out[iter] = canonical;
            }
        }
        return out;
    }

    /// A scalar as the SCHEMA stores it, or the value itself when nothing needs
    /// changing.
    ///
    /// ALL THREE of the types whose Java form is not what the column holds,
    /// not just Boolean. The generated entity access and Query.bound already
    /// encode a Date as its millisecond value and a Character as its code unit,
    /// because the server-side mapping gives both an integer column -- so raw SQL
    /// through execute() against the SAME schema has to encode them the same way
    /// or the two paths disagree about what a row means.
    ///
    /// Left unconverted they reached the driver as objects the engines render
    /// with String.valueOf, and the three then disagree: SQLite's integer
    /// affinity stores the text quite happily, while PostgreSQL and a strict
    /// MySQL refuse it as invalid integer input. One statement, a row on one
    /// engine and an error on the others, which is the whole of what this layer
    /// is for.
    private static Object canonical(Object value) {
        if (value instanceof Boolean) {
            return Long.valueOf(((Boolean) value).booleanValue() ? 1L : 0L);
        }
        if (value instanceof java.util.Date) {
            return Long.valueOf(((java.util.Date) value).getTime());
        }
        if (value instanceof Character) {
            return Long.valueOf(((Character) value).charValue());
        }
        return value;
    }

    private static void refuseNulInTextParameters(Object[] params) throws IOException {
        if (params == null) {
            return;
        }
        for (int iter = 0 ; iter < params.length ; iter++) {
            if (params[iter] instanceof Double
                    && (((Double) params[iter]).isNaN() || ((Double) params[iter]).isInfinite())) {
                // NEITHER NaN NOR AN INFINITY CAN BE WRITTEN THE SAME WAY ON
                // ALL THREE, measured:
                //
                //   NaN        sqlite NULL       postgresql NaN        mysql refuses
                //   +Infinity  sqlite Infinity   postgresql Infinity   mysql refuses
                //
                // MySQL answers "Out of range value" to both, so no encoding
                // reconciles them and the value is refused rather than written
                // as something different on each. For NaN a nullable field
                // otherwise read back null on one engine and NaN on another, and
                // a primitive field -- whose column this ORM declares NOT NULL --
                // failed to insert on SQLite while succeeding on PostgreSQL.
                //
                // Values.asDoubleObject still READS both, which is not
                // inconsistent: a column PostgreSQL already holds one in is
                // readable, and only writing has to agree across engines.
                throw new IOException("Parameter " + (iter + 1) + " is "
                        + params[iter] + ", which the engines do not store alike: MySQL "
                        + "refuses NaN and infinities outright, SQLite turns NaN into NULL, "
                        + "and PostgreSQL keeps both. Decide what it means -- a null column, "
                        + "or a sentinel you choose -- and bind that instead.");
            }
            if (params[iter] instanceof Float
                    && (((Float) params[iter]).isNaN() || ((Float) params[iter]).isInfinite())) {
                throw new IOException("Parameter " + (iter + 1) + " is " + params[iter]
                        + "; see the message for a double -- MySQL refuses NaN and "
                        + "infinities, SQLite turns NaN into NULL, and PostgreSQL keeps "
                        + "both, so none of the three agree.");
            }
            if (params[iter] instanceof String && ((String) params[iter]).indexOf(0) >= 0) {
                throw new IOException("Parameter " + (iter + 1) + " holds a NUL, which "
                        + "PostgreSQL cannot store in a text column at all -- SQLite and "
                        + "MySQL would take it, so this statement would succeed in "
                        + "development and fail in production. Strip it, or bind a byte[], "
                        + "where a NUL is an ordinary byte on every engine.");
            }
        }
    }

    private boolean managedTransaction;
    /// The pool this connection belongs to, or null.
    private DataSource pool;
    /// What the open transaction runs at, or null for the default of the session.
    private Isolation isolation;
    /// The [#caller] a transaction is reserved to, or null.
    private Object transactionOwner;

    /// THE CONNECTION GATE, which every operation holds instead of this
    /// object's monitor.
    ///
    /// An operation on a server engine waits on its socket, and on a virtual
    /// thread that wait PARKS -- the host serves other connections meanwhile. A
    /// virtual thread holding a monitor cannot park: monitor ownership is the
    /// host's, so parking would let the next virtual thread on that host into the
    /// same critical section, and the runtime pins it instead, holding the host
    /// for the whole query. So the exclusion a connection needs -- one operation
    /// at a time, and a transaction reserved to its caller -- is a flag, taken and
    /// given back under a monitor held only for that instant. A virtual thread
    /// waiting for it naps; anything else waits on the monitor, as before.
    private final Object gate = new Object();
    private Object gateOwner;
    private int gateHolds;

    /// Who is asking: the virtual thread, or the platform thread. Not
    /// Thread.currentThread() alone, which every virtual thread on a host shares.
    private static Object caller() {
        long virtual = VirtualThread.current();
        return virtual != 0 ? (Object) Long.valueOf(virtual) : Thread.currentThread();
    }

    /// Takes the gate, reentrantly; waits for it like a monitor, so an
    /// interrupt is kept for the caller rather than ending the wait.
    private void enter() {
        acquire(caller(), 1);
    }

    /// [#enter] followed by [#awaitTransactionOwner], as every statement begins,
    /// in one pass through the gate when nobody else holds it or has a
    /// transaction open -- one monitor entry instead of three, and the caller's
    /// boxed id reused from the last statement rather than made again. Any
    /// contention takes the two steps as before.
    private void enterReady() {
        long virtual = VirtualThread.current();
        synchronized (gate) {
            Object me = callerInGate(virtual);
            if (gateFreeFor(me)) {
                gateOwner = me;
                gateHolds++;
                return;
            }
        }
        enter();
        awaitTransactionOwner();
    }

    /// [#caller], inside the gate, reusing the last statement's box.
    private Object callerInGate(long virtual) {
        if (virtual == 0) {
            return Thread.currentThread();
        }
        if (lastVirtualBox == null || lastVirtual != virtual) {
            lastVirtual = virtual;
            lastVirtualBox = Long.valueOf(virtual);
        }
        return lastVirtualBox;
    }

    /// Inside the gate: nobody else holds it or has a transaction open.
    private boolean gateFreeFor(Object me) {
        return (gateOwner == null || gateOwner.equals(me))
                && (transactionOwner == null || transactionOwner.equals(me));
    }

    /// Inside the gate: gives one hold back, waking platform waiters at the last.
    private void releaseInGate() {
        gateHolds--;
        if (gateHolds <= 0) {
            gateHolds = 0;
            gateOwner = null;
            if (gateWaiters > 0) {
                gate.notifyAll();
            }
        }
    }

    /// The virtual thread [#enterReady] last boxed, and its box; read and
    /// written only inside the gate.
    private long lastVirtual;
    private Long lastVirtualBox;

    /// Platform threads blocked in `gate.wait`: only they need the
    /// notification [#exit] sends. A virtual thread polls instead.
    private int gateWaiters;

    private void acquire(Object me, int holds) {
        boolean virtual = VirtualThread.isVirtual();
        boolean interrupted = false;
        long nap = 1;
        while (true) {
            synchronized (gate) {
                if (gateOwner == null || gateOwner.equals(me)) {
                    gateOwner = me;
                    gateHolds += holds;
                    break;
                }
                if (!virtual) {
                    gateWaiters++;
                    try {
                        gate.wait();
                    } catch (InterruptedException error) {
                        interrupted = true;
                    } finally {
                        gateWaiters--;
                    }
                    continue;
                }
            }
            HttpServer.napUntil(System.currentTimeMillis() + nap);
            nap = Math.min(20, nap * 2);
        }
        if (interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    private void exit() {
        synchronized (gate) {
            releaseInGate();
        }
    }

    /// Waits, inside the gate, for another caller's transaction to end -- giving
    /// the gate up meanwhile, as wait() gives up a monitor, so that caller can
    /// finish it.
    private void awaitTransactionOwner() {
        Object me = caller();
        boolean virtual = VirtualThread.isVirtual();
        boolean interrupted = false;
        long nap = 1;
        while (true) {
            int saved;
            synchronized (gate) {
                if (transactionOwner == null || transactionOwner.equals(me)) {
                    break;
                }
                saved = gateHolds;
                gateHolds = 0;
                gateOwner = null;
                gate.notifyAll();
                if (!virtual) {
                    gateWaiters++;
                    try {
                        // Bounded: the owner's commit notifies, and the bound only
                        // covers a notification that lands between these lines.
                        gate.wait(50);
                    } catch (InterruptedException error) {
                        interrupted = true;
                    } finally {
                        gateWaiters--;
                    }
                }
            }
            if (virtual) {
                HttpServer.napUntil(System.currentTimeMillis() + nap);
                nap = Math.min(20, nap * 2);
            }
            acquire(me, saved);
        }
        if (interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    /// Begins a transaction reserved to the calling thread until commit, rollback,
    /// or close. Other threads' database operations wait for that boundary, as they
    /// do while [#transaction] holds the monitor around its callback.
    /// The owning thread must complete this transaction; do not hand it to another thread.
    public void beginExclusiveTransaction() throws IOException {
        enter();
        try {
            beginTransaction();
        } finally {
            exit();
        }
    }

    private void transactionFinished() {
        managedTransaction = false;
        isolation = null;
        synchronized (gate) {
            transactionOwner = null;
            gate.notifyAll();
        }
    }

    /// Whether a transaction opened through this Database API is active.
    /// Waits for another thread's transaction to finish before checking,
    /// like other operations on this connection.
    public boolean isInTransaction() {
        enterReady();
        try {
            return managedTransaction;
        } finally {
            exit();
        }
    }

    /// Begins a transaction reserved to the calling thread until commit, rollback,
    /// or close. Other threads wait before using this connection. The initiating
    /// thread must complete the transaction; it cannot be handed to another thread.
    /// SQLite's write lock is acquired immediately.
    public void beginTransaction() throws IOException {
        enterReady();
        try {
            if (managedTransaction) {
                throw new IOException("Transaction already active");
            }
            if (isLowered()) {
                beginTransaction(false, Isolation.READ_COMMITTED);
                return;
            }
            control(sqlite == null ? "BEGIN" : "BEGIN IMMEDIATE");
            managedTransaction = true;
            transactionOwner = caller();
        } finally {
            exit();
        }
    }

    /// Begins a transaction like [#beginTransaction], telling the engine
    /// when it will only read.
    ///
    /// A read-only one is a real promise on two of the engines: PostgreSQL and
    /// MySQL refuse a write inside it, and SQLite takes no write lock up front
    /// (BEGIN DEFERRED rather than IMMEDIATE), so it does not queue other writers
    /// behind a transaction that will never write.
    public void beginTransaction(boolean readOnly) throws IOException {
        enter();
        try {
            if (!readOnly) {
                beginTransaction();
                return;
            }
            awaitTransactionOwner();
            if (managedTransaction) {
                throw new IOException("Transaction already active");
            }
            if (isLowered()) {
                beginTransaction(true, Isolation.READ_COMMITTED);
                return;
            }
            if (ownsTransactionControl()) {
                engine.beginReadOnly();
            } else {
                execute(sqlite == null ? "BEGIN READ ONLY" : "BEGIN DEFERRED", null);
            }
            managedTransaction = true;
            transactionOwner = caller();
        } finally {
            exit();
        }
    }

    /// Begins a transaction with explicit isolation. Settings are transaction-local,
    /// so commit/rollback restore the connection's defaults without session SETs.
    /// SQLite accepts only SERIALIZABLE and refuses a connection configured with
    /// read_uncommitted. PostgreSQL refuses READ_UNCOMMITTED instead of upgrading it.
    public void beginTransaction(boolean readOnly,
                                 Isolation isolation) throws IOException {
        if (isolation == null) {
            throw new IllegalArgumentException("Isolation is required");
        }
        enterReady();
        try {
            if (managedTransaction) {
                throw new IOException("Transaction already active");
            }
            if (isolation == Isolation.DEFAULT) {
                beginTransaction(readOnly);
                return;
            }
            if (sqlite != null) {
                if (isolation != Isolation.SERIALIZABLE) {
                    throw new IOException("SQLite supports only SERIALIZABLE isolation");
                }
                Map row = queryOne("PRAGMA read_uncommitted", null);
                if (((Number) row.get("read_uncommitted")).intValue() != 0) {
                    throw new IOException("SERIALIZABLE is incompatible with SQLite PRAGMA read_uncommitted");
                }
                beginTransaction(readOnly);
                return;
            }
            if (ownsTransactionControl()) {
                try {
                    engine.begin(readOnly, TransactionIsolation.valueOf(isolation.name()));
                } catch (IOException err) {
                    // A failed START may leave the next-transaction setting armed.
                    // Discard the connection rather than lend that setting to another caller.
                    close();
                    throw err;
                }
            } else {
                if (isolation == Isolation.READ_UNCOMMITTED) {
                    throw new IOException("PostgreSQL does not provide READ_UNCOMMITTED isolation");
                }
                execute("BEGIN ISOLATION LEVEL " + isolation.name().replace('_', ' ')
                        + (readOnly ? " READ ONLY" : " READ WRITE"), null);
            }
            this.isolation = isolation;
            managedTransaction = true;
            transactionOwner = caller();
        } finally {
            exit();
        }
    }

    /// Marks a savepoint inside the open transaction, which
    /// [#rollbackToSavepoint] can return to without ending the transaction.
    /// The name must be a plain identifier; it is written into the statement.
    public void savepoint(String name) throws IOException {
        enter();
        try {
            savepointControl("SAVEPOINT", name);
        } finally {
            exit();
        }
    }

    /// Undoes everything since the savepoint, keeping the transaction open.
    public void rollbackToSavepoint(String name) throws IOException {
        enter();
        try {
            savepointControl("ROLLBACK TO SAVEPOINT", name);
        } finally {
            exit();
        }
    }

    /// Forgets a savepoint, keeping what was done since it.
    public void releaseSavepoint(String name) throws IOException {
        enter();
        try {
            savepointControl("RELEASE SAVEPOINT", name);
        } finally {
            exit();
        }
    }

    private void savepointControl(String verb, String name) throws IOException {
        awaitTransactionOwner();
        if (!managedTransaction) {
            throw new IOException("No active transaction");
        }
        String checked = Dialect.checkIdentifier(name);
        if (ownsTransactionControl()) {
            engine.savepoint(verb, checked);
            return;
        }
        execute(verb + " " + checked, null);
    }

    /// Commits the transaction opened through this API.
    public void commitTransaction() throws IOException {
        enterReady();
        try {
            if (!managedTransaction) {
                throw new IOException("No active transaction");
            }
            control("COMMIT");
            transactionFinished();
        } finally {
            exit();
        }
    }

    /// Rolls back the transaction opened through this API.
    public void rollbackTransaction() throws IOException {
        enterReady();
        try {
            if (!managedTransaction) {
                throw new IOException("No active transaction");
            }
            try {
                control("ROLLBACK");
            } catch (IOException refused) {
                // Still a failure: whoever ended it may have committed.
                if (sqliteEndedTransaction()) {
                    transactionFinished();
                }
                throw refused;
            }
            transactionFinished();
        } finally {
            exit();
        }
    }

    /// Whether SQLite has ended the transaction by itself, as it does for
    /// `ON CONFLICT ROLLBACK`, `RAISE(ROLLBACK)` or a full disk, and so refuses
    /// a `ROLLBACK`. Taken for open, it would keep every other thread waiting
    /// for its owner. SQLite refuses a `BEGIN` while one is open, and a deferred
    /// one takes no lock.
    private boolean sqliteEndedTransaction() throws IOException {
        if (sqlite == null) {
            return false;
        }
        try {
            execute("BEGIN DEFERRED", null);
        } catch (IOException open) {
            return false;
        }
        execute("ROLLBACK", null);
        return true;
    }

    /// Runs body inside a transaction, committing when it returns and rolling back
    /// if it throws. Its isolation is [Isolation#DEFAULT].
    ///
    /// SQLite gets BEGIN IMMEDIATE, which takes the write lock up front rather than
    /// discovering the conflict at the first write.
    public Object transaction(Work body) throws Exception {
        return transaction(Isolation.DEFAULT, body);
    }

    /// Whether a transaction that names no isolation is to read what is
    /// committed, which its engine would not have it do.
    private boolean isLowered() {
        return pool != null && pool.isReadCommitted();
    }

    DataSource pool() {
        return pool;
    }

    /// What tells this database from another one: the pool the connection came
    /// from, or the connection itself.
    Object source() {
        return pool == null ? this : pool.source();
    }

    /// Whether reads of the open transaction can show something else than what is
    /// committed. MySQL at REPEATABLE_READ goes on showing what others have changed
    /// since, although writes see it: PostgreSQL refuses such a write, and a
    /// serializable transaction of MySQL locks what it reads. READ_UNCOMMITTED shows
    /// what may yet be rolled back, on the engines that have it.
    boolean readsUncertain() throws IOException {
        String engine = dialect().getName();
        if ("sqlserver".equals(engine)) {
            // A pool can have set another level on the connection than the default.
            return isolation == null ? isDirtyByDefault() : isolation == Isolation.READ_UNCOMMITTED;
        }
        return "mysql".equals(engine) && (isolation == null ? isUnfitByDefault()
                : isolation == Isolation.REPEATABLE_READ || isolation == Isolation.READ_UNCOMMITTED);
    }

    /// Whether SQL Server runs what names no isolation on this connection at READ
    /// UNCOMMITTED, which is the number 1 there. Every session may see itself.
    private boolean isDirtyByDefault() throws IOException {
        Map row = queryOne("SELECT transaction_isolation_level AS level FROM sys.dm_exec_sessions"
                + " WHERE session_id = @@SPID", null);
        return row != null && "1".equals(String.valueOf(row.values().iterator().next()));
    }

    /// Whether MySQL or MariaDB runs what names no isolation on this connection at
    /// REPEATABLE READ or READ UNCOMMITTED. The variable has two names, and no
    /// version knows both.
    boolean isUnfitByDefault() throws IOException {
        for (Object row : query("SHOW VARIABLES WHERE Variable_name IN ('transaction_isolation', 'tx_isolation')",
                null)) {
            if (((Map) row).values().contains("REPEATABLE-READ")
                    || ((Map) row).values().contains("READ-UNCOMMITTED")) {
                return true;
            }
        }
        return false;
    }

    void belongsTo(DataSource owner) {
        pool = owner;
    }

    /// Runs a connection-local transaction at the requested isolation. For scoped
    /// resources and synchronization hooks, use Transactions.execute instead.
    public Object transaction(Isolation isolation, Work body) throws Exception {
        enter();
        try {
            beginTransaction(false, isolation);
            boolean committed = false;
            try {
                Object result = body.run(this);
                commitTransaction();
                committed = true;
                return result;
            } finally {
                if (!committed) {
                    try {
                        rollbackTransaction();
                    } catch (Exception err) {
                        // Closed, not left for a pool to lend again: a connection
                        // whose ROLLBACK failed still believes a transaction is open
                        // and owned, and its next borrower would wait on that owner
                        // for ever. A pool discards a closed connection.
                        System.err.println("rollback failed; closing the connection: " + err);
                        close();
                    }
                }
            }
        } finally {
            exit();
        }
    }

    /// Transaction control. MySQL will not PREPARE these statements, so they go
    /// through its text protocol; PostgreSQL prepares them like anything else. The
    /// strings are constants in this file, never a caller's, which is what keeps
    /// the text path from being an injection route.
    private void control(String sql) throws IOException {
        if (ownsTransactionControl()) {
            if ("BEGIN".equals(sql)) {
                engine.begin();
            } else if ("COMMIT".equals(sql)) {
                engine.commit();
            } else {
                engine.rollback();
            }
            return;
        }
        execute(sql, null);
    }

    /// Whether the engine takes transaction control through its own calls rather
    /// than as statements; see [ServerSession#ownsTransactionControl]. SQLite
    /// never does.
    private boolean ownsTransactionControl() {
        return engine != null && engine.ownsTransactionControl();
    }

    /// The id the most recent insert produced, or 0 where the engine has no such
    /// concept. PostgreSQL is the case that has none: use INSERT ... RETURNING.
    ///
    /// INSIDE THE GATE like every other operation on this class, which is the
    /// point: it was the one that was not. A close on another thread -- a pool
    /// shutting down, a reconnect -- could therefore run between this reading the
    /// engine and the engine reading its own state.
    public long lastInsertId() {
        enterReady();
        try {
            awaitTransactionOwner();
            return lastInsertIdEntered();
        } finally {
            exit();
        }
    }

    private long lastInsertIdEntered() {
        if (sqlite != null) {
            return sqlite.lastInsertId();
        }
        return engine.lastInsertId();
    }

    /// SQLite-only tuning, ignored elsewhere. Write-ahead logging is what lets
    /// readers run while a writer is active, and it has no counterpart on a server
    /// engine that already does.
    public void tuneForConcurrency(int busyTimeoutMillis) throws IOException {
        enterReady();
        try {
            if (sqlite != null) {
                sqlite.enableWriteAheadLog();
                sqlite.setBusyTimeout(busyTimeoutMillis);
            }
        } finally {
            exit();
        }
    }

    /// The underlying SQLite handle, or null when this is a server engine.
    public Db asSqlite() {
        return sqlite;
    }

    /// Inside the connection gate, like execute, query and transaction.
    ///
    /// Without it a shutdown or a reconnect could close the engine while another
    /// handler was inside an operation, so Postgres.close or MySql.close wrote its
    /// termination packet into a Wire another thread was mid-exchange on -- and on
    /// the packaged TLS path freed the native session while that thread was reading
    /// through it. The engines' own close() methods were given this lock already;
    /// the facade that fronts them was not, which left the same race one level up.
    public void close() {
        enterReady();
        try {
            try {
                if (sqlite != null) {
                    sqliteClosed = true;
                    sqlite.close();
                } else {
                    engine.close();
                }
            } finally {
                transactionFinished();
            }
        } finally {
            exit();
        }
    }

    /// Whether the server answers on this connection, which takes asking it. What it says does
    /// not matter: an engine that wants another spelling of the question is there as well.
    boolean answers() {
        try {
            queryOne("SELECT 1", null);
        } catch (IOException err) {
            return isOpen();
        }
        return isOpen();
    }

    /// Whether this connection is still usable, which a pool has to know.
    public boolean isOpen() {
        if (engine != null) {
            return !engine.isClosed();
        }
        // The SQLite arm used to answer "yes" whatever had happened to it, so a
        // pool asking the documented usability question put a CLOSED connection
        // back and the next caller got "Database is closed" instead. Db has no
        // isClosed of its own, so closure is recorded here, where it happens.
        return sqlite != null && !sqliteClosed;
    }

    @Override
    public String toString() {
        return describedAs;
    }

    /// The bit of URL parsing these two schemes need, written here rather than
    /// pulled from java.net: URI is not on the server-safe surface, and the
    /// password in the userinfo has to be percent-decoded, which a hand-rolled
    /// split usually forgets.
    static final class Url {
        String host = "localhost";
        int port;
        String path = "";
        String user = "";
        String password = "";
        String sslMode = "prefer";
        String caFile;
        int timeoutMillis = 10000;
        int socketTimeoutMillis;

        static Url parse(String url, int defaultPort) throws IOException {
            Url out = new Url();
            out.port = defaultPort;
            int schemeEnd = url.indexOf("://");
            String rest = url.substring(schemeEnd + 3);
            String query = "";
            int queryAt = rest.indexOf('?');
            if (queryAt >= 0) {
                query = rest.substring(queryAt + 1);
                rest = rest.substring(0, queryAt);
            }
            int slash = rest.indexOf('/');
            if (slash >= 0) {
                out.path = decode(rest.substring(slash + 1));
                rest = rest.substring(0, slash);
            }
            int at = rest.lastIndexOf('@');
            if (at >= 0) {
                String credentials = rest.substring(0, at);
                rest = rest.substring(at + 1);
                int colon = credentials.indexOf(':');
                if (colon >= 0) {
                    out.user = decode(credentials.substring(0, colon));
                    out.password = decode(credentials.substring(colon + 1));
                } else {
                    out.user = decode(credentials);
                }
            }
            if (rest.length() > 0) {
                int colon = rest.lastIndexOf(':');
                // A bare IPv6 literal has colons of its own; only a colon after the
                // closing bracket is a port.
                int bracket = rest.lastIndexOf(']');
                if (colon > bracket) {
                    out.host = strip(rest.substring(0, colon));
                    // An EXPLICIT port has to be a real one. Integer.parseInt accepts
                    // a sign, so "host:-1" parsed cleanly and handed -1 downstream,
                    // where Postgres.connect and MySql.connect both read any
                    // non-positive port as "unset" and substituted 5432 / 3306 --
                    // a mistyped deployment setting silently connecting to the
                    // default port of a database nobody meant to reach, rather than
                    // failing at startup where it can be seen. An ABSENT port still
                    // takes the default; out.port was seeded with it above, and this
                    // branch runs only when the URL spelled one out.
                    String portText = rest.substring(colon + 1).trim();
                    out.port = portNumber(portText);
                    if (out.port < 1) {
                        // The URL carries the PASSWORD, and this string goes to a
                        // log. describe() exists because of that and omits it; an
                        // error path that pastes the whole URL undoes the care
                        // taken everywhere else.
                        throw new IOException("Not a port number in the database URL for "
                                + strip(rest.substring(0, colon)));
                    }
                } else {
                    out.host = strip(rest);
                }
            }
            applyQuery(out, query);
            return out;
        }

        /// `text` as a TCP port, or -1 unless it is 1 to 65535 written in
        /// plain ASCII digits. Every rejected spelling -- a sign, a decimal point,
        /// an empty string, a number past the port space -- answers the same way,
        /// so the caller has one test rather than a parse plus a range check that
        /// could disagree.
        private static int portNumber(String text) {
            if (text.length() < 1 || text.length() > 5) {
                return -1;
            }
            int out = 0;
            for (int iter = 0 ; iter < text.length() ; iter++) {
                char c = text.charAt(iter);
                if (c < '0' || c > '9') {
                    return -1;
                }
                out = out * 10 + (c - '0');
            }
            return (out < 1 || out > 65535) ? -1 : out;
        }

        private static void applyQuery(Url out, String query) throws IOException {
            int at = 0;
            while (at < query.length()) {
                int end = query.indexOf('&', at);
                if (end < 0) {
                    end = query.length();
                }
                String pair = query.substring(at, end);
                at = end + 1;
                int equals = pair.indexOf('=');
                if (equals < 0) {
                    continue;
                }
                String key = pair.substring(0, equals);
                String value = decode(pair.substring(equals + 1));
                if ("sslmode".equals(key) || "ssl".equals(key)
                        || "ssl-mode".equals(key) || "sslMode".equals(key)) {
                    // Validated here, before any socket, and handed on as
                    // written so the drivers' errors name the user's spelling.
                    // strict is SQL Server's TDS 8.0 alone; every other driver
                    // refuses it when it connects.
                    if (!"strict".equals(value.trim())) {
                        canonicalSslMode(value);
                    }
                    out.sslMode = value.trim();
                } else if ("user".equals(key)) {
                    out.user = value;
                } else if ("password".equals(key)) {
                    out.password = value;
                } else if ("sslrootcert".equals(key) || "sslca".equals(key)
                        || "ssl-ca".equals(key)) {
                    out.caFile = value;
                } else if ("connectTimeout".equals(key)) {
                    try {
                        out.timeoutMillis = Integer.parseInt(value.trim());
                    } catch (NumberFormatException err) {
                        throw new IOException("connectTimeout must be a number of "
                                + "milliseconds, not '" + value + "'", err);
                    }
                    // A negative one is refused here so the two arms cannot fail
                    // differently: Java SE throws IllegalArgumentException out of
                    // Socket.connect, while the packaged client reads any
                    // non-positive value as "block forever" and waits out the
                    // OS TCP timeout. Same URL, one an error and the other a
                    // hang, which is the worst kind of difference to debug.
                    if (out.timeoutMillis < 0) {
                        throw new IOException("connectTimeout must not be negative: '"
                                + value + "'. Use 0 for the platform default.");
                    }
                } else if ("socketTimeout".equals(key)) {
                    // A DEADLINE ON THE CONVERSATION, not on reaching the host.
                    // connectTimeout is spent by the time a query goes out, and a
                    // peer that answers the handshake and then stops replying
                    // holds the calling thread for as long as it likes -- a
                    // request worker, or a virtual thread's carrier, so a few
                    // stalled connections are the whole server.
                    //
                    // Default 0, meaning none, because that is what pgjdbc and
                    // MySQL's own client default to, for a reason worth keeping:
                    // a legitimate query can take longer than any number picked
                    // here, and aborting one is a worse failure than the hang it
                    // prevents. A deployment that knows its queries sets it.
                    try {
                        out.socketTimeoutMillis = Integer.parseInt(value.trim());
                    } catch (NumberFormatException err) {
                        throw new IOException("socketTimeout must be a number of "
                                + "milliseconds, not '" + value + "'", err);
                    }
                    if (out.socketTimeoutMillis < 0) {
                        throw new IOException("socketTimeout must not be negative: '"
                                + value + "'. Use 0 for no deadline.");
                    }
                }
            }
        }

        /// Never includes the password: this ends up in logs.
        String describe(String scheme) {
            return scheme + "://" + user + "@" + host + ":" + port + "/" + path
                    + " (sslmode=" + sslMode
                    + (caFile == null ? "" : ", sslrootcert=" + caFile) + ")";
        }

        private static String strip(String host) {
            if (host.length() > 1 && host.charAt(0) == '['
                    && host.charAt(host.length() - 1) == ']') {
                return host.substring(1, host.length() - 1);
            }
            return host;
        }

        /// Reduces every accepted spelling of an sslmode to the three-plus-one values
        /// the drivers implement: `disable`, `prefer`, `require` (verify-full) and
        /// `verify-ca`. Anything else is refused rather than read as prefer, which
        /// would accept plaintext.
        ///
        /// Folding verify-full (and MySQL's VERIFY_IDENTITY) into `require` is
        /// safe only because `require` here is stricter than libpq's: it verifies
        /// the certificate chain AND the host name (`SqlLimits.verifiesHost`
        /// answers true for it). If `require` ever stops checking the host, this
        /// mapping silently weakens verify-full, so `DatabaseUrlSslModeTest`
        /// holds both facts together.
        static String canonicalSslMode(String value) throws IOException {
            String v = value == null ? "" : value.trim();
            if ("disable".equals(v) || "DISABLED".equals(v) || "false".equals(v)) {
                return "disable";
            }
            if ("prefer".equals(v) || "PREFERRED".equals(v)) {
                return "prefer";
            }
            if ("require".equals(v) || "REQUIRED".equals(v) || "true".equals(v)
                    || "verify-full".equals(v) || "VERIFY_IDENTITY".equals(v)) {
                return "require";
            }
            if ("verify-ca".equals(v) || "VERIFY_CA".equals(v)) {
                return "verify-ca";
            }
            throw new IOException("sslmode must be disable, prefer, require, verify-ca "
                    + "or verify-full (or MySQL's DISABLED, PREFERRED, REQUIRED, "
                    + "VERIFY_CA, VERIFY_IDENTITY), not '" + value + "'");
        }

        private static String decode(String value) throws IOException {
            if (value.indexOf('%') < 0) {
                return value;
            }
            // A LITERAL CHARACTER IS ENCODED, not narrowed. Writing (byte)c put
            // the low eight bits of a UTF-16 char into a buffer that is then read
            // back as UTF-8, so a password of "p\u00e4ss%40word" became byte 0xE4
            // -- a lone continuation-less lead byte -- and decoded to U+FFFD. The
            // credential, database name or CA path silently became a DIFFERENT
            // string, and only when something else in it needed escaping: with no
            // escape anywhere this method is never reached.
            //
            // Literals are gathered and handed to the platform encoder rather than
            // encoded by hand, which is what makes a surrogate pair come out as
            // the one four-byte sequence it is instead of two malformed halves.
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            StringBuilder literal = new StringBuilder();
            try {
                for (int iter = 0 ; iter < value.length() ; iter++) {
                    char c = value.charAt(iter);
                    if (c == '%') {
                        int high = iter + 2 < value.length()
                                ? digit(value.charAt(iter + 1)) : -1;
                        int low = iter + 2 < value.length()
                                ? digit(value.charAt(iter + 2)) : -1;
                        if (high < 0 || low < 0) {
                            // A '%' INTRODUCES TWO HEX DIGITS OR THE URL IS
                            // MALFORMED. RFC 3986 2.1 leaves no other reading, and
                            // this used to append the '%' as a literal: "p%ZZ" and
                            // "p%2" became passwords containing a percent sign, so
                            // the client authenticated with a value the URL does
                            // not contain and the operator read a remote
                            // authentication failure rather than a typo in their
                            // own configuration -- the same silent substitution
                            // the UTF-8 check below exists for, arriving earlier.
                            //
                            // The request target takes the OPPOSITE decision, and
                            // on purpose: browsers do send a bare '%', and a
                            // server that refused one would reject real traffic. A
                            // database URL is configuration somebody typed, so
                            // there is no such traffic to keep working, and the
                            // index is all this says about it -- the component may
                            // be a password.
                            throw new IOException("The URL holds a '%' at index "
                                    + iter + " that is not followed by two hex "
                                    + "digits; percent-encode it as %25");
                        }
                        flushLiteral(literal, out);
                        out.write((high << 4) | low);
                        iter += 2;
                        continue;
                    }
                    literal.append(c);
                }
                flushLiteral(literal, out);
                byte[] bytes = out.toByteArray();
                // AND THE RESULT HAS TO BE TEXT. Each escape can be a valid
                // triplet while the run they form is not valid UTF-8 -- "%C3%28"
                // is a lead byte followed by something that cannot continue it --
                // and new String does not refuse that, it SUBSTITUTES U+FFFD. The
                // same silent change of credential, database name or CA path the
                // comment above describes, arriving by the other road: the client
                // then authenticates with a password the URL does not contain and
                // the operator reads a remote authentication failure instead of a
                // malformed setting.
                if (!Utf8.isValid(bytes, 0, bytes.length)) {
                    throw new IOException("A percent-escape in the database URL is "
                            + "not valid UTF-8, so the value it names cannot be "
                            + "read; check the escaping of the user, password, "
                            + "database name or file path");
                }
                return new String(bytes, 0, bytes.length, "UTF-8");
            } catch (UnsupportedEncodingException err) {
                return value;
            }
        }

        /// Writes the pending literal run as UTF-8 and empties it.
        private static void flushLiteral(StringBuilder literal, ByteArrayOutputStream out)
                throws UnsupportedEncodingException {
            if (literal.length() == 0) {
                return;
            }
            byte[] encoded = literal.toString().getBytes("UTF-8");
            out.write(encoded, 0, encoded.length);
            literal.setLength(0);
        }

        private static int digit(char c) {
            if (c >= '0' && c <= '9') {
                return c - '0';
            }
            if (c >= 'a' && c <= 'f') {
                return c - 'a' + 10;
            }
            if (c >= 'A' && c <= 'F') {
                return c - 'A' + 10;
            }
            return -1;
        }
    }
}
