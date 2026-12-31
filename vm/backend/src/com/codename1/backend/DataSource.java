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
import com.codename1.backend.annotations.Propagation;
import com.codename1.impl.backend.AsyncTask;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import com.codename1.db.sql.Dialect;

/// A pool of connections to ONE database, whichever engine that database is.
///
/// [DbPool] pools SQLite and only SQLite -- it opens connections from a
/// file path, so there is nowhere to put a host, a user or a password. That left
/// the server engines with the advice to share a single [Database] and
/// accept that every handler queues behind whichever exchange is on the socket,
/// because a Database over PostgreSQL or MySQL owns one wire connection and
/// synchronizes every operation on it.
///
/// Queueing is the right default for a server whose database is a local file.
/// It is the wrong one for a server whose database is a machine across a network
/// that is perfectly happy to run eight statements at once: there the single
/// connection is not a safety property, it is the bottleneck. This is the same
/// pool for all three, so which engine is behind it stops being a question the
/// application's structure has to answer.
///
/// ```java
/// DataSource db = DataSource.open("postgres://user:pw@db.internal/app");
/// List rows = db.query("SELECT id, title FROM notes WHERE author = ?",
///         new Object[] {author});
/// ```
///
/// The convenience methods above borrow a connection, run one statement and
/// release it, which is what a handler wants: it is the borrow held ACROSS
/// unrelated work that empties a pool. [#inTransaction] is the form for
/// several statements that have to be one, and it holds exactly one connection
/// for exactly the body.
///
/// Connections are opened lazily except the first, which is opened by
/// [#open] so that a wrong URL, an unreachable host or a refused password
/// fails at start-up rather than on the first request that needed the database.
///
/// An in-memory SQLite database is pooled at size one, and a configuration
/// asking for more is REFUSED rather than quietly reduced. Each connection to
/// ":memory:" gets its OWN private database, so a pool of them hands successive
/// requests different empty databases -- the one case where a bigger pool is not
/// slower but wrong, and a setting worth reporting rather than ignoring.
public final class DataSource {
    /// A unit of work run against one borrowed connection.
    public interface Work {
        Object run(Database db) throws Exception;
    }

    private final String url;
    /// What this pool is, for a log line. NEVER the URL, which carries the
    /// password: it is the first connection's own description, which
    /// [Database#toString] builds without one.
    private final String describedAs;
    private final int maxSize;
    private final int busyTimeoutMillis;
    private final long borrowTimeoutMillis;
    /// How long a connection may be idle before it is asked whether it still works.
    private static final long RESTED_MILLIS = 500;
    private final Dialect dialect;
    private final java.util.concurrent.atomic.AtomicBoolean readCommitted = new java.util.concurrent.atomic.AtomicBoolean();
    /// A statement run on every connection as it opens, or null. How a pool is
    /// pinned to one schema (`SET search_path`, `USE`) for a schema per tenant.
    private final String connectionInit;
    private final List idle = new ArrayList();
    private final List all = new ArrayList();
    /// Whether the connections are this pool's to close. False for [#of],
    /// which wraps one somebody else opened and still owns.
    private final boolean owns;
    /// What tells the database of this pool from another one: itself, or for
    /// [#of] what the connection says.
    private Object source = this;
    private boolean closed;
    /// Slots reserved by borrowers opening a connection outside the monitor.
    private int opening;
    /// Borrowers waiting for a connection right now, and borrows that gave up
    /// waiting since the pool opened. The pool's saturation, which the open and
    /// idle counts cannot show: a full pool nobody waits for is busy, and one with
    /// a queue is too small.
    /// In the order they came, and served in it: see [#served].
    private final List waiting = new ArrayList();
    private long timeouts;

    private DataSource(String url, String describedAs, int maxSize, int busyTimeoutMillis,
                       long borrowTimeoutMillis, Dialect dialect, boolean owns, String connectionInit) {
        this.connectionInit = connectionInit;
        this.url = url;
        this.describedAs = describedAs;
        this.maxSize = maxSize;
        this.busyTimeoutMillis = busyTimeoutMillis;
        this.borrowTimeoutMillis = borrowTimeoutMillis;
        this.dialect = dialect;
        this.owns = owns;
    }

    /// The one refusal, so both paths to it say the same thing.
    private static IOException memoryCannotBePooled(int size) {
        return new IOException("An in-memory SQLite database cannot be pooled: each connection "
                + "would get its own, so rows written through one would be missing from the "
                + "next. " + Config.DATASOURCE_POOL_SIZE + " is " + size + "; leave it unset "
                + "for an in-memory database, or point the URL at a file.");
    }

    /// A pool of the default size for whatever engine `url` names.
    public static DataSource open(String url) throws IOException {
        return open(url, 0, 5000, 10000);
    }

    /// A pool of `size` connections; 0 takes the default for the engine.
    public static DataSource open(String url, int size) throws IOException {
        return open(url, size, 5000, 10000);
    }

    /// The general form.
    ///
    /// @param size how many connections at most; 0 for the engine's default
    /// @param busyTimeoutMillis how long SQLite waits on a locked database; ignored
    /// by the server engines, which have no such setting
    /// @param borrowTimeoutMillis how long a borrow waits for a free connection
    /// before failing; 0 waits forever
    public static DataSource open(String url, int size, int busyTimeoutMillis,
                                  long borrowTimeoutMillis) throws IOException {
        return open(url, size, busyTimeoutMillis, borrowTimeoutMillis, null);
    }

    /// Opens a pool whose every connection runs `connectionInit` as soon as it
    /// opens, before any borrower sees it -- `SET search_path TO tenant_a` on
    /// PostgreSQL or `USE tenant_a` on MySQL pins the pool to one schema.
    /// @param url the database URL
    /// @param size the pool size, 0 for the default
    /// @param connectionInit the statement, or null for none
    /// @return the pool
    /// @throws IOException when the first connection cannot be opened or the
    /// statement fails on it
    public static DataSource open(String url, int size, String connectionInit) throws IOException {
        return open(url, size, 5000, 10000, connectionInit);
    }

    static DataSource open(String url, int size, int busyTimeoutMillis,
                                   long borrowTimeoutMillis, String connectionInit) throws IOException {
        if (url == null || url.length() == 0) {
            throw new IOException("No database URL");
        }
        if (size < 0 || borrowTimeoutMillis < 0 || busyTimeoutMillis < 0) {
            // A NEGATIVE BUSY TIMEOUT reaches SQLite as PRAGMA busy_timeout=-1,
            // which it reads as zero: the busy handler is disabled and a pool of
            // connections to one file fails immediately with SQLITE_BUSY instead
            // of waiting. A mistyped setting should say so rather than quietly
            // becoming the opposite of what it looks like. Zero is still the
            // documented "do not wait".
            throw new IOException("A pool size, a borrow timeout and a busy timeout cannot "
                    + "be negative; use 0 for no wait");
        }
        if (connectionInit != null && connectionInit.trim().length() == 0) {
            // A profile takes the statement of the base file away with an empty one.
            connectionInit = null;
        }
        // The FIRST connection is opened here, and it is what decides the engine:
        // the alternative is parsing the URL a second time in this class and
        // having two answers to the same question.
        if (size > 1 && !namesAServerEngine(url) && isMemory(url)) {
            // BEFORE anything is opened. Refusing after the first connection was
            // made leaked its native handle every time a process caught the
            // configuration error and retried -- and this question is answered by
            // the URL alone, so there is nothing to open to ask it.
            throw memoryCannotBePooled(size);
        }
        Database first = Database.open(url);
        Dialect dialect = first.dialect();
        int limit = size > 0 ? size : defaultSize(url, dialect);
        if (dialect == Dialect.SQLITE && isMemory(url) && limit != 1) { //NOPMD CompareObjectsWithEquals - the dialects are singletons
            // ALWAYS one, whatever was asked for. Each connection to an in-memory
            // SQLite database gets its OWN database, so a second one is not more
            // capacity, it is a second empty database: the table the first
            // connection created is missing on it, and which one a request gets
            // depends on the order borrows happen in. Honouring the setting here
            // would mean honouring it into a data-loss bug, so it is refused
            // rather than clamped in silence.
            first.close();
            throw memoryCannotBePooled(limit);
        }
        DataSource out = new DataSource(url, first.toString(), limit, busyTimeoutMillis,
                borrowTimeoutMillis, dialect, true, connectionInit);
        try {
            out.configure(first);
        } catch (IOException err) {
            first.close();
            throw err;
        }
        first.belongsTo(out);
        out.all.add(first);
        out.idle.add(first);
        return out;
    }

    /// The pool a [Config] describes, which is the one a server normally
    /// wants: the URL comes from the deployment rather than from the source.
    ///
    /// With no URL configured at all this answers an in-memory SQLite database
    /// on a development profile, and refuses on any other. Defaulting silently in
    /// production is how a service comes up healthy, serves requests, writes
    /// everything into a database inside its own process and loses all of it at
    /// the next deploy.
    public static DataSource fromConfig(Config config) throws IOException {
        String url = config.get(Config.DATASOURCE_URL);
        if (url == null || url.length() == 0) {
            if (!config.isDevelopmentProfile()) {
                throw new IOException("No database is configured. Set " + Config.DATASOURCE_URL
                        + " (or DATABASE_URL) to a SQLite path or a postgres:// or mysql:// "
                        + "URL. An in-memory database is substituted only on a development "
                        + "profile, and this one is '" + config.getProfile() + "'.");
            }
            url = ":memory:";
        }
        return open(url, config.getInt(Config.DATASOURCE_POOL_SIZE, 0),
                config.getInt(Config.DATASOURCE_BUSY_MILLIS, 5000),
                config.getInt(Config.DATASOURCE_BORROW_MILLIS, 10000),
                config.get(Config.DATASOURCE_CONNECTION_INIT, null));
    }

    /// A pool of one around a connection somebody else opened, for code that has a
    /// [Database] already and wants the pooled API around it.
    ///
    /// The connection is NOT closed by [#close]: it belongs to whoever
    /// opened it.
    public static DataSource of(Database db) throws IOException {
        if (db == null) {
            throw new IOException("No database");
        }
        DataSource out = new DataSource(null, db.toString(), 1, 0, 0, db.dialect(), false, null);
        // In `all` as well as `idle`, or the pool would count itself empty and
        // try to open a second connection from a URL it does not have -- the
        // description this was constructed with is not one.
        out.source = db.source();
        if (db.pool() == null) {
            db.belongsTo(out);
        }
        out.all.add(db);
        out.idle.add(db);
        return out;
    }

    /// Takes a connection, blocking until one is free. Release it in a finally, or
    /// prefer the methods that cannot leak one.
    public Database borrow() throws IOException {
        // THE THREAD'S TRANSACTION FIRST. A thread inside a @Transactional
        // method gets that transaction's connection, so every statement it runs
        // through this pool -- directly, through a dao, through a session --
        // is part of it. Outside the lock: joining may send a BEGIN, and a
        // round trip to the database is not something to do while every other
        // borrower waits on this monitor.
        Database joined = Transactions.joined(this);
        if (joined != null) {
            return joined;
        }
        return borrowPrepared();
    }

    /// Takes a connection from the pool, as [#borrowFromPool] does, with the
    /// statement of the pool run on it. A transaction borrows with this one too.
    Database borrowPrepared() throws IOException {
        Database db = borrowFromPool();
        if (connectionInit != null) {
            // On every borrow, not only on open: native SQL run inside
            // TenantContext.allowNativeSql can move a connection to another
            // schema, and the pool would then hand that schema to the tenant's
            // next request.
            try {
                db.execute(connectionInit, new Object[0]);
            } catch (IOException err) {
                releaseToPool(db);
                throw err;
            }
        }
        return db;
    }

    /// Takes a connection from the pool itself, never the thread's transaction's.
    ///
    /// NOT synchronized as a whole, and that is the point. Opening a connection
    /// parks a virtual thread -- a TCP connect, an authentication handshake -- and
    /// a virtual thread parked while holding this monitor leaves its host free to
    /// run another that then blocks the host's OS thread on the same monitor:
    /// the opener can only resume on that host, so neither ever moves again. The
    /// slot is therefore RESERVED under the lock (`opening`), so the pool still
    /// never opens more than its size, and the open happens outside it. A full
    /// pool is waited on the same way: wait() on a virtual thread would block
    /// its host, so a virtual thread naps between looks instead, as
    /// AsyncTask.get does.
    Database borrowFromPool() throws IOException {
        long deadline = borrowTimeoutMillis == 0 ? Long.MAX_VALUE
                : AsyncTask.deadline(System.currentTimeMillis(), borrowTimeoutMillis);
        boolean virtual = VirtualThread.isVirtual();
        // This borrower's place in the queue, once it has to wait. It keeps the
        // place over a nap, which is outside the monitor, and leaves it below.
        Object place = new Object();
        try {
            return borrowInTurn(place, deadline, virtual);
        } finally {
            synchronized (this) {
                if (leave(place) && !waiting.isEmpty()) {
                    // The one behind it is a place further on, and may be served now.
                    notifyAll();
                }
            }
        }
    }

    private Database borrowInTurn(Object place, long deadline, boolean virtual) throws IOException {
        long nap = 1;
        while (true) {
            boolean reserved = false;
            Database rested = null;
            synchronized (this) {
                // Checked before the idle list rather than only when it is
                // empty: close() can run while a borrower still holds a
                // connection, and that borrower's finally releases afterwards,
                // so the list can be non-empty after closing.
                if (closed) {
                    throw new IOException("This pool is closed");
                }
                boolean served = served(place);
                while (served && !idle.isEmpty()) {
                    Database candidate = (Database) idle.remove(idle.size() - 1);
                    if (candidate.isOpen()) {
                        if (!mayHaveBeenDropped(candidate)) {
                            return candidate;
                        }
                        rested = candidate;
                        takeTurn(place);
                        break;
                    }
                    // A connection the server hung up on, or one closed by an
                    // error it could not resynchronize from. Dropping it here
                    // rather than handing it out is the difference between one
                    // failed request and every request that borrows it afterwards.
                    discard(candidate);
                }
                // One that rested is asked below, outside the monitor: it takes a round trip.
                if (rested == null && served && url != null && opening < maxSize - all.size()) {
                    opening++;
                    reserved = true;
                    // What it waited for is counted in `opening` from here on. In the
                    // queue as well it would count twice, and keep the ones behind it
                    // from a connection that is idle for as long as this one opens.
                    takeTurn(place);
                } else if (rested == null) {
                    if (url == null && all.isEmpty()) {
                        // A pool made by of(): it wraps ONE connection somebody
                        // else opened and has no URL to open another from. Once
                        // that connection has been discarded nothing can ever put
                        // one back, so waiting is waiting for an event that
                        // cannot happen.
                        throw new IOException("The connection this data source wraps was "
                                + "closed and there is no URL to open another from. Open the "
                                + "DataSource with a URL if it has to survive its connection "
                                + "being dropped.");
                    }
                    long left = deadline - System.currentTimeMillis();
                    if (left <= 0) {
                        timeouts++;
                        throw new IOException("No database connection became free within "
                                + borrowTimeoutMillis + "ms; the pool holds " + maxSize
                                + " and they are all in use. Either the work holding them is "
                                + "too slow or " + Config.DATASOURCE_POOL_SIZE + " is too low.");
                    }
                    int ahead = place(place);
                    if (!virtual) {
                        try {
                            wait(deadline == Long.MAX_VALUE ? 0 : left);
                        } catch (InterruptedException err) {
                            Thread.currentThread().interrupt();
                            throw new IOException("Interrupted while waiting for a database "
                                    + "connection", err);
                        }
                        continue;
                    }
                    // Whoever is served next looks often, so that a connection does
                    // not lie idle while it sleeps. Those further back have time.
                    nap = ahead < maxSize ? Math.min(2, nap) : nap;
                }
            }
            if (rested != null) {
                Database answered = askRested(rested);
                if (answered != null) {
                    return answered;
                }
                continue;
            }
            if (reserved) {
                return openReserved();
            }
            // A virtual thread, outside the monitor: give the host back.
            long now = System.currentTimeMillis();
            HttpServer.napUntil(Math.min(deadline, now + nap));
            nap = Math.min(20, nap * 2);
        }
    }

    /// Out of the queue, with what this borrower waited for. Called with the monitor held.
    private void takeTurn(Object place) {
        if (leave(place) && !waiting.isEmpty()) {
            notifyAll();
        }
    }

    /// Whether a server had the time to hang up on an idle connection. It does not say so to
    /// anybody who is not reading: a database that was restarted, for an update of the machine
    /// say, left every connection here open by the look of it, and each of them failed one
    /// request. One that was used a moment ago is not asked, so a busy pool pays nothing.
    private boolean mayHaveBeenDropped(Database db) {
        if (dialect == Dialect.SQLITE) { //NOPMD CompareObjectsWithEquals - the dialects are singletons
            return false;
        }
        long rested = System.currentTimeMillis() - db.restingSince;
        return rested < 0 || rested >= RESTED_MILLIS;
    }

    /// The connection if the server still answers on it, else one opened in its place, or null
    /// for a pool that cannot open any, where the next look finds out what to say.
    ///
    /// The borrow timeout is for the wait until a connection is free, and ends before this, as it
    /// does before a connection is opened. How long a server may take to answer is said by the
    /// `socketTimeout` of the URL, which holds here as well. Without one a server that is
    /// connected and silent stops the borrower's own statement on the same socket just the same.
    private Database askRested(Database db) throws IOException {
        boolean answers = false;
        try {
            answers = db.answers();
        } finally {
            if (!answers) {
                synchronized (this) {
                    if (url != null) {
                        // Its slot is this borrower's, before anybody can take it.
                        opening++;
                    }
                    discard(db);
                }
            }
        }
        if (answers) {
            return db;
        }
        return url == null ? null : openReserved();
    }

    /// Whether it is this borrower's turn: as many connections can be had as there
    /// are borrowers that came before it, and one more.
    ///
    /// FIRST COME, FIRST SERVED. A borrower that naps looks only now and then, so a
    /// connection given back used to go to whoever arrived in the meantime. On a
    /// pool everybody waits for, half of the requests were answered at once and the
    /// others waited until they gave up. Called with the monitor held.
    private boolean served(Object place) {
        int free = idle.size() + (url == null ? 0 : Math.max(0, maxSize - all.size() - opening));
        if (waiting.size() < free) {
            return true;
        }
        for (int i = 0; i < free; i++) {
            if (waiting.get(i) == place) { //NOPMD CompareObjectsWithEquals - identity
                return true;
            }
        }
        return false;
    }

    /// The borrower's place in the queue, taken at its end the first time. Answers
    /// how many are ahead of it.
    private int place(Object place) {
        for (int i = 0; i < waiting.size(); i++) {
            if (waiting.get(i) == place) { //NOPMD CompareObjectsWithEquals - identity
                return i;
            }
        }
        waiting.add(place);
        return waiting.size() - 1;
    }

    private boolean leave(Object place) {
        for (int i = 0; i < waiting.size(); i++) {
            if (waiting.get(i) == place) { //NOPMD CompareObjectsWithEquals - identity
                waiting.remove(i);
                return true;
            }
        }
        return false;
    }

    /// Opens the connection a borrower reserved a slot for, outside the monitor,
    /// and gives the slot back however the open ends.
    private Database openReserved() throws IOException {
        Database opened = null;
        boolean added = false;
        try {
            try {
                opened = Database.open(url);
                opened.belongsTo(this);
            } catch (IOException err) {
                // Spring's CannotGetJdbcConnectionException is a data access
                // failure too, and rolls a transaction back.
                throw DataAccessException.of(err);
            }
            // Not in `all` yet if this throws, so nothing else could ever close
            // it: closed in the finally below, as the eager path in open() does.
            configure(opened);
            synchronized (this) {
                if (closed) {
                    throw new IOException("This pool is closed");
                }
                all.add(opened);
                added = true;
            }
            return opened;
        } finally {
            synchronized (this) {
                opening--;
                // The reservation is capacity again, whether it became a
                // connection or not; a borrower waiting for room has to look.
                notifyAll();
            }
            if (!added && opened != null) {
                opened.close();
            }
        }
    }

    /// Returns a borrowed connection to the pool.
    public void release(Database db) {
        // The transaction's connection goes back when the transaction ends, not
        // when one of the statements inside it does.
        if (Transactions.isJoined(this, db)) {
            return;
        }
        releaseToPool(db);
    }

    /// [#release], for a connection that is certainly not a transaction's.
    synchronized void releaseToPool(Database db) {
        if (db == null) {
            return;
        }
        if (closed) {
            // The borrower was still running when the pool shut down. Everything
            // else is closed already, so putting this back would repopulate an
            // idle list nobody may draw from again.
            all.remove(db);
            if (owns) {
                db.close();
            }
            return;
        }
        if (!db.isOpen()) {
            discard(db);
            return;
        }
        db.restingSince = System.currentTimeMillis();
        idle.add(db);
        notifyAll();
    }

    /// Borrows a connection, runs body, and returns it however body ends.
    public Object withConnection(Work body) throws Exception {
        Database db = borrow();
        try {
            return body.run(db);
        } finally {
            release(db);
        }
    }

    /// Whether transactions that ask for no isolation read what is committed.
    boolean isReadCommitted() {
        return root().readCommitted.get();
    }

    /// The other engines do already: PostgreSQL, SQL Server and Oracle by
    /// default, and SQLite lets one transaction write at a time. So does a MySQL
    /// that was given another default than REPEATABLE READ, which is left alone.
    void readCommitted(boolean on) throws IOException {
        DataSource root = root();
        if (on && !root.readCommitted.get()) {
            if (!"mysql".equals(dialect.getName())) {
                return;
            }
            Database db = borrow();
            try {
                if (!db.isUnfitByDefault()) {
                    return;
                }
            } finally {
                release(db);
            }
        }
        root.readCommitted.set(on);
    }

    /// The pool a wrapped connection came from, or this one. A connection that was
    /// opened by itself asks the first one it was wrapped in.
    private DataSource root() {
        if (source instanceof Database && ((Database) source).pool() != null) {
            return ((Database) source).pool();
        }
        return source instanceof DataSource ? (DataSource) source : this;
    }

    synchronized boolean isClosed() {
        return closed;
    }

    Object source() {
        return source;
    }

    /// One transaction on one borrowed connection.
    ///
    /// Everything the body does through the Database it is handed is inside
    /// that transaction. Anything it does through THIS pool is not: that borrows a
    /// second connection, which the database sees as another session entirely, and
    /// on SQLite it will simply block against the write lock the first one holds.
    public Object inTransaction(Work body) throws Exception {
        Database joined = Transactions.joined(this);
        if (joined != null) {
            // Already inside the thread's transaction, which every engine refuses
            // to nest: run as part of it, the way a joined @Transactional method
            // does -- including its failure. A body that throws leaves the whole
            // transaction unable to commit, as it rolls back when it runs alone;
            // otherwise a caller catching the exception would commit what the body
            // wrote before failing.
            try {
                return body.run(joined);
            } catch (Exception err) {
                Transactions.markRollbackOnly(this);
                throw err;
            } catch (Error err) {
                Transactions.markRollbackOnly(this);
                throw err;
            }
        }
        return withConnection(new TransactionWork(body));
    }

    /// Runs a REQUIRED thread-bound transaction with explicit isolation. Pool
    /// operations in the body join it, and transaction callbacks/resources are available.
    public Object inTransaction(final Isolation isolation,
                                final Work body) throws Exception {
        return Transactions.execute(Propagation.REQUIRED,
                false, -1, isolation, new Transactions.Work() {
                    @Override
                    public Object run() throws Exception {
                        return body.run(borrow());
                    }
                });
    }

    /// [#inTransaction]'s body, run inside a transaction on the borrowed
    /// connection.
    private static final class TransactionWork implements Work {
        private final Work body;

        TransactionWork(Work body) {
            this.body = body;
        }

        @Override
        public Object run(Database db) throws Exception {
            return db.transaction(new Body(body));
        }
    }

    /// A pool's unit of work, run as a connection's.
    private static final class Body implements Database.Work {
        private final Work body;

        Body(Work body) {
            this.body = body;
        }

        @Override
        public Object run(Database inner) throws Exception {
            return body.run(inner);
        }
    }

    /// One statement on a borrowed connection.
    public int execute(String sql, Object[] params) throws IOException {
        Database db = borrow();
        try {
            return db.execute(sql, params);
        } finally {
            release(db);
        }
    }

    /// One query on a borrowed connection.
    public List query(String sql, Object[] params) throws IOException {
        Database db = borrow();
        try {
            return db.query(sql, params);
        } finally {
            release(db);
        }
    }

    /// One query that returns at most one row, on a borrowed connection.
    public Map queryOne(String sql, Object[] params) throws IOException {
        Database db = borrow();
        try {
            return db.queryOne(sql, params);
        } finally {
            release(db);
        }
    }

    /// One INSERT on a borrowed connection, answering the key the database
    /// generated.
    ///
    /// The connection is held across the insert AND the question that reads the
    /// key back, which is what makes the answer this insert's on the engines where
    /// the key is a property of the session -- SQLite's last_insert_rowid and
    /// MySQL's LAST_INSERT_ID both answer for the connection they are asked on. A
    /// pooled insert that released between the two would read whatever the next
    /// borrower had done.
    public long insert(String sql, Object[] params, String idColumn) throws IOException {
        Database db = borrow();
        try {
            return db.insert(sql, params, idColumn);
        } finally {
            release(db);
        }
    }

    /// How this pool's engine spells things. See [Dialect].
    public Dialect dialect() {
        return dialect;
    }

    /// How many connections this pool may hold.
    public int getMaxSize() {
        return maxSize;
    }

    /// How many are open right now, borrowed or idle.
    public synchronized int getOpenCount() {
        return all.size();
    }

    /// How many are open and free right now.
    public synchronized int getIdleCount() {
        return idle.size();
    }

    /// How many borrowers are waiting for a connection right now, because every
    /// one the pool may hold is in use.
    public synchronized int getPendingCount() {
        return waiting.size();
    }

    /// How many borrows gave up since the pool opened, because no connection
    /// became free within the borrow timeout.
    public synchronized long getTimeoutCount() {
        return timeouts;
    }

    /// Closes every connection. Borrowed ones are closed as they come back.
    public synchronized void close() {
        closed = true;
        for (Object item : idle) {
            Database db = (Database) item;
            all.remove(db);
            if (owns) {
                db.close();
            }
        }
        idle.clear();
        notifyAll();
    }

    @Override
    public String toString() {
        return describedAs + " (pool of " + maxSize + ")";
    }

    /// Drops a connection that can no longer be used. Call under the monitor.
    private void discard(Database db) {
        all.remove(db);
        if (owns) {
            db.close();
        }
        // AND WAKE THE WAITERS. Dropping a connection is the one event that
        // creates capacity without putting anything back in the idle list, so a
        // borrower parked because the pool was full has to be told it can open a
        // replacement. Without this, a release() that discards leaves them
        // waiting: for the borrow timeout, or -- with the documented 0, meaning
        // wait forever -- for good.
        notifyAll();
    }

    /// SQLite tuning, which is a no-op on the server engines.
    ///
    /// Write-ahead logging is what lets a reader run while a writer is active,
    /// and without it a pool over a SQLite file is no better than one connection.
    /// It is a property of the FILE rather than the connection, so setting it on
    /// each one is redundant and harmless; the busy timeout is per connection and
    /// is not.
    private void configure(Database db) throws IOException {
        // ALWAYS, not only when a timeout was asked for. tuneForConcurrency does
        // two things -- it turns on write-ahead logging and it sets the busy
        // timeout -- and skipping it for a zero timeout skipped the WAL as well.
        // A pool of connections to one SQLite file without WAL is the thing this
        // class exists to avoid: readers and writers then contend on the rollback
        // journal and get SQLITE_BUSY, so the extra connections buy nothing.
        // Zero is a legitimate timeout, meaning do not wait, and it stays that.
        db.tuneForConcurrency(busyTimeoutMillis);
        if (connectionInit != null) {
            db.execute(connectionInit, new Object[0]);
        }
    }

    /// How many connections to hold when nobody said.
    ///
    /// One for an in-memory SQLite database, because a second would be a second
    /// database. Four for a SQLite file: WAL gives real read concurrency and the
    /// writes serialize behind one lock whatever the number is. Eight for a server
    /// engine, which is a machine that can genuinely run that many at once and
    /// whose connection limit is measured in hundreds.
    private static int defaultSize(String url, Dialect dialect) {
        if (dialect != Dialect.SQLITE) { //NOPMD CompareObjectsWithEquals - the dialects are singletons
            return 8;
        }
        return isMemory(url) ? 1 : 4;
    }

    /// Whether this URL names an in-memory SQLite database.
    ///
    /// ":memory:" is the plain spelling; a file: URI carrying mode=memory as a
    /// QUERY PARAMETER is the other one SQLite accepts, and a pool over it has
    /// the same defect.
    ///
    /// The parameter is matched as a parameter rather than as a substring. A
    /// plain search found "mode=memory" in an ordinary path -- /tmp/mode=memory.db
    /// is a file somebody may reasonably have -- and in any part of a server URL,
    /// including a password. Ask [#namesAServerEngine] first: this question
    /// is only ever about SQLite.
    private static boolean isMemory(String url) {
        // Db.open accepts a jdbc:sqlite: URL verbatim, so that prefix is a
        // spelling of the same database and has to come off before the question
        // is asked. It is the one the local development loop meets, because
        // sqlite-jdbc is what serves it.
        //
        // The file: URI forms -- "file::memory:", "file:app?mode=memory" -- do
        // NOT appear here: Database.open refuses them outright, because only the
        // Java SE arm parses a URI and a packaged binary would read the whole
        // string as a file name. That refusal is what keeps this question to two
        // spellings of the same private database.
        String path = url;
        if (path.regionMatches(true, 0, "jdbc:sqlite:", 0, 12)) {
            path = path.substring(12);
        }
        // AN EMPTY PATH IS ONE OF THESE TOO. "jdbc:sqlite:" with nothing after it
        // names no file, and SQLite answers that with a private temporary
        // database PER CONNECTION -- measured: a table created on the first
        // connection is "no such table" on the second. Classified as a file, it
        // took the four-connection default and handed successive requests four
        // different empty databases, which is exactly what pooling ":memory:"
        // does and what this refuses it for.
        //
        // Reached only through the jdbc: spelling: DataSource.open rejects an
        // empty URL outright before anything gets here.
        return ":memory:".equals(path) || path.length() == 0;
    }

    /// Whether the URL names one of the engines that is reached over a network,
    /// which is the same test [Database#open] makes -- by scheme, ignoring
    /// case, because RFC 3986 says a scheme is case insensitive. Anything else is
    /// a SQLite path.
    private static boolean namesAServerEngine(String url) {
        return com.codename1.db.sql.Engines.named(url) != null;
    }
}
