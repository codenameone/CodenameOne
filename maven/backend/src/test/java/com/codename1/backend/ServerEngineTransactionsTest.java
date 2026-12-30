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

import com.codename1.impl.backend.Scheduler;
import com.codename1.backend.annotations.Isolation;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * What the transaction, scheduler-lock and session-store code sends to a SERVER
 * engine, which is where it differs: savepoints and read-only transactions go
 * through MySQL's text protocol, and the lock and session tables are DDL built
 * from each dialect's column types.
 *
 * Runs only when pointed at a database -- CN1_TX_POSTGRES or CN1_TX_MYSQL, a
 * postgres:// or mysql:// URL -- because SQLite, which TransactionsTest covers,
 * is the engine that needs none of this.
 */
class ServerEngineTransactionsTest {

    private static DataSource open(String engine) throws IOException {
        String url = System.getenv("CN1_TX_" + engine);
        Assumptions.assumeTrue(url != null && url.length() > 0,
                "CN1_TX_" + engine + " is unset; this engine is not exercised");
        DataSource pool = DataSource.open(url, 4, 5000, 10000);
        pool.execute("DROP TABLE IF EXISTS cn1_tx_probe", null);
        pool.execute("CREATE TABLE cn1_tx_probe (v VARCHAR(40))", null);
        return pool;
    }

    private static int rows(DataSource pool) throws IOException {
        Map row = pool.queryOne("SELECT COUNT(*) AS n FROM cn1_tx_probe", null);
        return ((Number)row.get("n")).intValue();
    }

    private static void insert(DataSource pool, String v) throws IOException {
        pool.execute("INSERT INTO cn1_tx_probe (v) VALUES (?)", new Object[] {v});
    }

    /** As when the database is restarted under a server that nobody used for a while. */
    @ParameterizedTest
    @ValueSource(strings = {"POSTGRES", "MYSQL"})
    void aConnectionTheServerDroppedIsNotHandedOut(String engine) throws Exception {
        boolean postgres = "POSTGRES".equals(engine);
        DataSource pool = open(engine);
        try (AutoCloseable end = pool::close) {
            Database[] held = new Database[4];
            for (int i = 0; i < held.length; i++) {
                held[i] = pool.borrow();
            }
            Object[] ids = new Object[held.length];
            for (int i = 0; i < held.length; i++) {
                ids[i] = held[i].queryOne(postgres ? "SELECT pg_backend_pid() AS id" : "SELECT CONNECTION_ID() AS id", null).get("id");
            }
            for (Database db : held) {
                pool.release(db);
            }
            Database other = Database.open(System.getenv("CN1_TX_" + engine));
            try {
                for (Object id : ids) {
                    if (postgres) {
                        other.queryOne("SELECT pg_terminate_backend(" + id + ") AS done", null);
                    } else {
                        other.execute("KILL " + id, null);
                    }
                }
            } finally {
                other.close();
            }
            Thread.sleep(700);
            for (int i = 0; i < held.length; i++) {
                held[i] = pool.borrow();
                assertEquals(0, rows(held[i]));
            }
            for (Database db : held) {
                pool.release(db);
            }
            assertEquals(held.length, pool.getOpenCount());
        }
    }

    private static int rows(Database db) throws IOException {
        return ((Number) db.queryOne("SELECT COUNT(*) AS n FROM cn1_tx_probe", null).get("n")).intValue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"POSTGRES", "MYSQL", "SQLSERVER"})
    void explicitIsolationDoesNotLeakIntoPooledConnections(String engine) throws Exception {
        DataSource pool = open(engine);
        Database db = pool.borrow();
        try {
            String query = "POSTGRES".equals(engine) ? "SHOW transaction_isolation"
                    : "SQLSERVER".equals(engine)
                    ? "SELECT transaction_isolation_level AS transaction_isolation FROM sys.dm_exec_sessions"
                            + " WHERE session_id = @@SPID"
                    : "SELECT @@session.transaction_isolation AS transaction_isolation";
            Object baseline;
            try {
                baseline = db.queryOne(query, null).get("transaction_isolation");
            } catch (IOException oldMySqlOrMariaDb) {
                if (!"MYSQL".equals(engine)) { throw oldMySqlOrMariaDb; }
                query = "SELECT @@session.tx_isolation AS transaction_isolation";
                baseline = db.queryOne(query, null).get("transaction_isolation");
            }
            for (Isolation isolation : new Isolation[] {
                    Isolation.READ_COMMITTED,
                    Isolation.REPEATABLE_READ,
                    Isolation.SERIALIZABLE}) {
                for (boolean rollback : new boolean[] {false, true}) {
                    db.beginTransaction(false, isolation);
                    if ("POSTGRES".equals(engine)) {
                        assertEquals(isolation.name().toLowerCase(java.util.Locale.ROOT).replace('_', ' '),
                                db.queryOne(query, null).get("transaction_isolation"));
                    }
                    db.execute("INSERT INTO cn1_tx_probe VALUES ('isolation')", null);
                    if (rollback) { db.rollbackTransaction(); } else { db.commitTransaction(); }
                    pool.release(db);
                    Database next = pool.borrow();
                    org.junit.jupiter.api.Assertions.assertSame(db, next);
                    assertFalse(next.isInTransaction());
                    assertEquals(baseline, next.queryOne(query, null).get("transaction_isolation"));
                }
            }
            if ("POSTGRES".equals(engine)) {
                final Database connection = db;
                assertThrows(IOException.class, () -> connection.beginTransaction(false,
                        Isolation.READ_UNCOMMITTED));
                assertFalse(db.isInTransaction());
            }
        } finally {
            if (db.isInTransaction()) { db.rollbackTransaction(); }
            pool.release(db);
            pool.execute("DROP TABLE IF EXISTS cn1_tx_probe", null);
            pool.close();
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"POSTGRES", "MYSQL", "SQLSERVER"})
    void explicitRepeatableReadKeepsSnapshotAndReadCommittedSeesNewRows(String engine) throws Exception {
        DataSource pool = open(engine);
        Database observer = pool.borrow();
        try {
            for (Isolation isolation : new Isolation[] {
                    Isolation.READ_COMMITTED,
                    Isolation.REPEATABLE_READ}) {
                observer.beginTransaction(true, isolation);
                int before = ((Number) observer.queryOne("SELECT COUNT(*) AS n FROM cn1_tx_probe", null).get("n")).intValue();
                insert(pool, "other-connection");
                int after = ((Number) observer.queryOne("SELECT COUNT(*) AS n FROM cn1_tx_probe", null).get("n")).intValue();
                // SQL Server's REPEATABLE READ is the ANSI level: the rows read
                // stay as they were, and a row inserted since is seen.
                boolean phantoms = isolation == Isolation.READ_COMMITTED || "SQLSERVER".equals(engine);
                assertEquals(before + (phantoms ? 1 : 0), after);
                observer.commitTransaction();
            }
        } finally {
            if (observer.isInTransaction()) { observer.rollbackTransaction(); }
            pool.release(observer);
            pool.execute("DROP TABLE IF EXISTS cn1_tx_probe", null);
            pool.close();
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"POSTGRES", "MYSQL", "SQLSERVER"})
    void commitRollbackAndSavepoints(String engine) throws Exception {
        DataSource pool = open(engine);
        try {
            Transactions.Transaction tx = Transactions.begin(Transactions.REQUIRED, false, -1);
            insert(pool, "a");
            Transactions.commit(tx);
            assertEquals(1, rows(pool));

            tx = Transactions.begin(Transactions.REQUIRED, false, -1);
            insert(pool, "b");
            Transactions.afterThrow(tx, true);
            assertEquals(1, rows(pool), "a rolled-back insert was kept");

            Transactions.Transaction outer = Transactions.begin(Transactions.REQUIRED, false, -1);
            insert(pool, "kept");
            Transactions.Transaction nested = Transactions.begin(Transactions.NESTED, false, -1);
            insert(pool, "undone");
            Transactions.afterThrow(nested, true);
            Transactions.commit(outer);
            assertEquals(2, rows(pool), "the savepoint did not undo exactly its own insert");

            // REQUIRES_NEW on a second connection commits while the outer
            // transaction -- which a server engine lets both write -- rolls back.
            outer = Transactions.begin(Transactions.REQUIRED, false, -1);
            insert(pool, "outer");
            Transactions.Transaction inner = Transactions.begin(Transactions.REQUIRES_NEW, false, -1);
            insert(pool, "inner");
            Transactions.commit(inner);
            Transactions.afterThrow(outer, true);
            assertEquals(3, rows(pool), "REQUIRES_NEW did not commit independently");
        } finally {
            pool.execute("DROP TABLE IF EXISTS cn1_tx_probe", null);
            pool.close();
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"POSTGRES", "MYSQL", "SQLSERVER"})
    void aReadOnlyTransactionRefusesWrites(String engine) throws Exception {
        Assumptions.assumeFalse("SQLSERVER".equals(engine),
                "SQL Server has no read-only transaction; readOnly is a hint there");
        DataSource pool = open(engine);
        try {
            final DataSource p = pool;
            Transactions.Transaction tx = Transactions.begin(Transactions.REQUIRED, true, -1);
            assertThrows(IOException.class, () -> insert(p, "x"),
                    "the engine accepted a write in a read-only transaction");
            Transactions.afterThrow(tx, true);
            assertEquals(0, rows(pool));
        } finally {
            pool.execute("DROP TABLE IF EXISTS cn1_tx_probe", null);
            pool.close();
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"POSTGRES", "MYSQL", "SQLSERVER"})
    void theSessionStoreRoundTrips(String engine) throws Exception {
        DataSource pool = open(engine);
        try {
            pool.execute("DROP TABLE IF EXISTS cn1_http_session", null);
            Sessions.Db store = new Sessions.Db(pool);
            long now = System.currentTimeMillis();
            HttpSession s = new HttpSession("abc", now, now, 60);
            s.markNew();                                   // only a new session inserts
            s.setAttribute("user", "ada");
            s.setAttribute("visits", new Long(3));
            store.save(s, null);
            HttpSession back = store.load("abc");
            assertNotNull(back);
            assertEquals("ada", back.getAttribute("user"));
            assertEquals(3L, ((Number)back.getAttribute("visits")).longValue());
            store.save(back, null);                        // the update path
            // Two copies of one session, each changing its own attribute: the
            // second save must merge onto the first, not replace it.
            HttpSession one = store.load("abc");
            HttpSession two = store.load("abc");
            one.setAttribute("theme", "dark");
            two.setAttribute("lang", "en");
            store.save(one, null);
            store.save(two, null);
            HttpSession both = store.load("abc");
            assertEquals("dark", both.getAttribute("theme"), "a stale copy discarded a change");
            assertEquals("en", both.getAttribute("lang"));
            assertEquals("ada", both.getAttribute("user"));
            HttpSession renamed = new HttpSession("def", now, now, 60);
            store.save(renamed, "abc");
            assertNull(store.load("abc"), "the old id survived a rename");
            HttpSession stale = new HttpSession("old", now - 120000, now - 120000, 60);
            stale.markNew();
            store.save(stale, null);
            // A 30-day timeout: its multiplication once overflowed PostgreSQL's
            // INTEGER and failed every purge.
            HttpSession month = new HttpSession("month", now, now, 2592000);
            month.markNew();
            store.save(month, null);
            assertTrue(store.purgeExpired(now) >= 1);
            assertNull(store.load("old"));
            assertNotNull(store.load("month"), "a live 30-day session was purged");
        } finally {
            pool.execute("DROP TABLE IF EXISTS cn1_http_session", null);
            pool.execute("DROP TABLE IF EXISTS cn1_tx_probe", null);
            pool.close();
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"POSTGRES", "MYSQL", "SQLSERVER"})
    void theSchedulerLockIsExclusive(String engine) throws Exception {
        DataSource pool = open(engine);
        try {
            pool.execute("DROP TABLE IF EXISTS cn1_scheduler_lock", null);
            final int[] ran = new int[2];
            final Scheduler first = new Scheduler(pool);
            final Scheduler second = new Scheduler(pool);
            final java.util.concurrent.CountDownLatch holding = new java.util.concurrent.CountDownLatch(1);
            final java.util.concurrent.CountDownLatch release = new java.util.concurrent.CountDownLatch(1);
            first.fixedDelay("job", 1000000, 1000000, null, Tasks.PLATFORM, "job", 60000,
                    new Runnable() {
                        public void run() {
                            ran[0]++;
                            holding.countDown();
                            try {
                                release.await();
                            } catch (InterruptedException ignored) {
                                // test
                            }
                        }
                    });
            second.fixedDelay("job", 1000000, 1000000, null, Tasks.PLATFORM, "job", 60000,
                    new Runnable() {
                        public void run() {
                            ran[1]++;
                        }
                    });
            first.start();
            second.start();
            assertTrue(first.trigger("job"));
            assertTrue(holding.await(10, java.util.concurrent.TimeUnit.SECONDS));
            assertTrue(second.trigger("job"));
            long deadline = System.currentTimeMillis() + 5000;
            while(System.currentTimeMillis() < deadline
                    && ((Number)((Map)second.describe().get(0)).get("skipped")).longValue() == 0) {
                Thread.sleep(20);
            }
            assertEquals(0, ran[1], "the second instance ran while the first held the lock");
            release.countDown();
            first.stop(5000);
            second.stop(5000);
            // Released: now the second one may run.
            Scheduler third = new Scheduler(pool);
            final boolean[] thirdRan = new boolean[1];
            third.fixedDelay("job", 1000000, 1000000, null, Tasks.PLATFORM, "job", 60000,
                    new Runnable() {
                        public void run() {
                            thirdRan[0] = true;
                        }
                    });
            third.start();
            assertTrue(third.trigger("job"));
            deadline = System.currentTimeMillis() + 5000;
            while(!thirdRan[0] && System.currentTimeMillis() < deadline) {
                Thread.sleep(20);
            }
            third.stop(5000);
            assertTrue(thirdRan[0], "a released lock could not be claimed again");
            assertFalse(ran[0] == 0);
        } finally {
            Tasks.shutdown(2000);
            pool.execute("DROP TABLE IF EXISTS cn1_scheduler_lock", null);
            pool.execute("DROP TABLE IF EXISTS cn1_tx_probe", null);
            pool.close();
        }
    }
}
