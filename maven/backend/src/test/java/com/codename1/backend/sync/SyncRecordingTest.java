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
package com.codename1.backend.sync;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.codename1.backend.Json;
import com.codename1.backend.Transactions;
import com.codename1.backend.sync.Fixture.Check;
import com.codename1.backend.sync.Fixture.Job;
import com.codename1.backend.tenancy.TenantContext;
import com.codename1.impl.orm.Models;
import com.codename1.orm.session.Session;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/// What the server records of its own writes, and what it answers to changes and
/// rules that are not what it expects.
class SyncRecordingTest {
    private Fixture db;
    private SyncServer server;
    private Told rules;

    /// Rules a test can bend, which note whom they told.
    private class Told extends Fixture.Rules {
        final List<String> told = Collections.synchronizedList(new ArrayList<String>());
        RuntimeException failure;
        boolean nothing;
        /// Runs once, when the rules are next asked what a user reads.
        Work meanwhile;
        boolean everything;
        String losing;

        @Override
        public void changed(Collection<String> scopes) {
            Session s = db.entities.openSession();
            Job job = s.find(Job.class, "j1");
            s.close();
            told.add(new TreeSet<String>(scopes) + " " + (job == null ? "-" : job.title));
        }

        @Override
        public Collection<String> scopesFor(String user, Session session) {
            if (meanwhile != null) {
                Work work = meanwhile;
                meanwhile = null;
                try {
                    work.run(session);
                } catch (Exception error) {
                    throw new IllegalStateException(error);
                }
            }
            Collection<String> all = everything ? Arrays.asList("tech/ann", "tech/bob") : super.scopesFor(user, session);
            return nothing ? null : all;
        }

        @Override
        public Collection<String> scopesOf(Object row, Session session) {
            if (failure != null) {
                throw failure;
            }
            return nothing ? null : super.scopesOf(row, session);
        }

        @Override
        public String refuse(SyncWrite write, Session session) {
            if (write.getAfter() instanceof Job && "taken".equals(((Job) write.getAfter()).title)) {
                throw new com.codename1.backend.ResponseStatusException(409, "That title is taken.");
            }
            if (write.getAfter() instanceof Job && "explode".equals(((Job) write.getAfter()).title)) {
                throw new IllegalStateException("a rule with a bug");
            }
            if (write.getAfter() instanceof Job && "busy".equals(((Job) write.getAfter()).title)) {
                throw new com.codename1.orm.session.OptimisticLockException("changed meanwhile");
            }
            if (write.getAfter() instanceof Job && "bad".equals(((Job) write.getAfter()).title)) {
                return "Not that title.";
            }
            return super.refuse(write, session);
        }

        @Override
        public boolean deviceWins(SyncWrite write, String field, boolean byDefault, Session session) {
            return losing == null ? byDefault : !losing.equals(field);
        }
    }

    private void open(String engine) throws Exception {
        db = new Fixture(engine);
        rules = new Told();
        server = SyncServer.open(db.entities, rules);
    }

    @AfterEach
    void close() {
        if (db != null) {
            db.close();
        }
    }

    interface Work {
        void run(Session session) throws Exception;
    }

    /// As [#office], from another thread.
    private void elsewhere(Work work) throws Exception {
        final Throwable[] failed = new Throwable[1];
        Thread other = new Thread(() -> {
            try {
                office(work);
            } catch (Throwable error) {
                failed[0] = error;
            }
        });
        other.setDaemon(true);
        other.start();
        other.join(60000);
        assertFalse(other.isAlive(), "The other thread is still waiting");
        if (failed[0] != null) {
            throw new AssertionError("In the other thread: " + failed[0], failed[0]);
        }
    }

    private void office(Work work) throws Exception {
        Session s = db.entities.openSession();
        try {
            s.beginTransaction();
            work.run(s);
            s.commitTransaction();
        } finally {
            s.close();
        }
    }

    private static Job job(String id, String title, String tech) {
        Job job = new Job();
        job.id = id;
        job.title = title;
        job.status = "open";
        job.tech = tech;
        return job;
    }

    private static Check check(String id, String job) {
        Check check = new Check();
        check.id = id;
        check.job = job;
        return check;
    }

    private Map<?, ?> send(String user, Object scopes, Object... transactions) throws Exception {
        return ask(user, SyncServerTest.map("scopes", scopes, "push", Arrays.asList(transactions)));
    }

    private Map<?, ?> ask(String user, Map<String, Object> request) throws Exception {
        return (Map<?, ?>) Json.parse(Json.write(server.sync(user, (Map<?, ?>) Json.parse(Json.write(request)))));
    }

    private static Map<String, Object> tx(String id, Object... ops) {
        return SyncServerTest.map("id", id, "ops", Arrays.asList(ops));
    }

    private static Map<String, Object> op(String entity, String key, Object before, Object after) {
        return SyncServerTest.map("e", entity, "k", key, "b", before, "a", after);
    }

    private static List<String> keys(Map<?, ?> answer) {
        List<String> result = new ArrayList<String>();
        for (Object item : (List<?>) answer.get("rows")) {
            Map<?, ?> row = (Map<?, ?>) item;
            result.add((row.get("r") == null ? "-" : "+") + row.get("k"));
        }
        return result;
    }

    private String outcome(String user, Object... ops) throws Exception {
        Map<?, ?> result = (Map<?, ?>) ((List<?>) send(user, null, tx("t" + System.nanoTime(), ops)).get("results"))
                .get(0);
        return result.get("status") + ":" + result.get("reason");
    }

    /// Whoever is told of a change asks at once, so it has to be there; and of
    /// one that was rolled back nobody is told.
    @ParameterizedTest
    @ValueSource(strings = {"SQLITE", "POSTGRES", "MYSQL", "SQLSERVER", "ORACLE"})
    void aJoinedSessionIsRecordedWithTheTransactionItJoined(String engine) throws Exception {
        open(engine);
        Transactions.execute(() -> {
            office(s -> s.persist(job("j1", "First", "ann")));
            office(s -> s.find(Job.class, "j1").title = "Second");
            assertTrue(rules.told.isEmpty(), "told before the commit");
            return null;
        });
        assertEquals(Arrays.asList("[tech/ann] Second"), rules.told);
        assertThrows(IllegalStateException.class, () -> Transactions.execute(() -> {
            office(s -> s.find(Job.class, "j1").tech = "bob");
            throw new IllegalStateException("undone");
        }));
        assertEquals(1, rules.told.size());
        assertEquals(Arrays.asList("+j1"), keys(send("ann", null)));
        assertTrue(keys(send("bob", null)).isEmpty());
        // Of a session on its own as well.
        office(s -> s.find(Job.class, "j1").title = "Third");
        assertEquals("[tech/ann] Third", rules.told.get(1));
    }

    @ParameterizedTest
    @ValueSource(strings = {"SQLITE", "POSTGRES", "MYSQL", "SQLSERVER", "ORACLE"})
    void aBulkUpdateMovesRowsTheSessionHoldsAsTheyWere(String engine) throws Exception {
        open(engine);
        office(s -> s.persist(job("j1", "One", "ann")));
        Object cursor = send("ann", null).get("scopes");
        office(s -> {
            assertEquals("ann", s.find(Job.class, "j1").tech);
            s.createQuery("UPDATE " + Job.class.getName() + " j SET j.tech = 'bob' WHERE j.id = 'j1'").executeUpdate();
        });
        assertEquals(Arrays.asList("-j1"), keys(send("ann", cursor)));
        assertEquals(Arrays.asList("+j1"), keys(send("bob", null)));
    }

    /// One transaction gives the job away while another adds a line to it.
    @ParameterizedTest
    @ValueSource(strings = {"SQLITE", "POSTGRES", "MYSQL", "SQLSERVER", "ORACLE"})
    void aLineAddedWhileItsJobMovesFollowsIt(String engine) throws Exception {
        open(engine);
        ExecutorService threads = Executors.newFixedThreadPool(2);
        try {
            for (int i = 0; i < 15; i++) {
                final String id = "job" + i;
                // Every third one comes from nobody.
                office(s -> s.persist(job(id, "Moving", id.hashCode() % 3 == 0 ? null : "ann")));
                final CyclicBarrier both = new CyclicBarrier(2);
                List<Future<Object>> done = new ArrayList<Future<Object>>();
                for (final boolean moves : new boolean[] {true, false}) {
                    done.add(threads.submit(() -> {
                        both.await(20, TimeUnit.SECONDS);
                        for (int attempt = 0; ; attempt++) {
                            try {
                                office(s -> {
                                    if (moves) {
                                        s.find(Job.class, id).tech = "bob";
                                    } else {
                                        s.persist(check("line-" + id, id));
                                    }
                                });
                                return null;
                            } catch (RuntimeException error) {
                                if (attempt > 20) {
                                    throw error;
                                }
                            }
                        }
                    }));
                }
                for (Future<Object> one : done) {
                    one.get(60, TimeUnit.SECONDS);
                }
            }
        } finally {
            SyncServerTest.end(threads);
        }
        List<String> bob = keys(send("bob", null));
        List<String> ann = keys(send("ann", null));
        for (int i = 0; i < 15; i++) {
            assertTrue(bob.contains("+line-job" + i), "line " + i + " did not follow its job: " + bob);
            assertFalse(ann.contains("+line-job" + i), "line " + i + " stayed behind");
        }
    }

    /// A job arrives between the look for the rows a statement changes and the
    /// statement: it is recorded as well, or the statement does not commit. The
    /// look has to wait for a row the other transaction holds, and PostgreSQL then
    /// answers without the row that came with it.
    @ParameterizedTest
    @ValueSource(strings = {"SQLITE", "POSTGRES", "MYSQL", "SQLSERVER", "ORACLE"})
    void aBulkUpdateRecordsARowThatArrivesMeanwhile(String engine) throws Exception {
        open(engine);
        office(s -> s.persist(job("j1", "One", "ann")));
        ExecutorService threads = Executors.newFixedThreadPool(1);
        try {
            final java.util.concurrent.CountDownLatch held = new java.util.concurrent.CountDownLatch(1);
            final java.util.concurrent.CountDownLatch begins = new java.util.concurrent.CountDownLatch(1);
            final java.util.concurrent.CountDownLatch ended = new java.util.concurrent.CountDownLatch(1);
            Future<Object> arrives = threads.submit(() -> {
                office(s -> {
                    s.find(Job.class, "j1").title = "Two";
                    s.persist(job("j2", "New", "ann"));
                    s.flush();
                    held.countDown();
                    assertTrue(begins.await(20, TimeUnit.SECONDS), "the statement did not begin");
                    assertFalse(ended.await(700, TimeUnit.MILLISECONDS), "the statement did not wait");
                });
                return null;
            });
            assertTrue(held.await(20, TimeUnit.SECONDS), "the other transaction did not begin");
            for (int attempt = 0; ; attempt++) {
                try {
                    begins.countDown();
                    office(s -> s.createQuery("UPDATE " + Job.class.getName()
                            + " j SET j.tech = 'bob' WHERE j.tech = 'ann'").executeUpdate());
                    ended.countDown();
                    break;
                } catch (RuntimeException error) {
                    if (attempt > 20) {
                        throw error;
                    }
                    Thread.sleep(100);
                }
            }
            arrives.get(60, TimeUnit.SECONDS);
        } finally {
            SyncServerTest.end(threads);
        }
        for (String tech : new String[] {"ann", "bob"}) {
            java.util.Set<String> stored = new java.util.TreeSet<String>();
            office(s -> {
                for (Job job : s.createQuery("SELECT j FROM " + Job.class.getName() + " j WHERE j.tech = :t", Job.class)
                        .setParameter("t", tech).list()) {
                    stored.add("+" + job.id);
                }
            });
            java.util.Set<String> sent = new java.util.TreeSet<String>();
            for (String key : keys(send(tech, null))) {
                if (key.startsWith("+")) {
                    sent.add(key);
                }
            }
            assertEquals(stored, sent, tech);
        }
    }

    /// The rows a subquery names change between the look and the statement, one
    /// for one: what is written is recorded all the same.
    @ParameterizedTest
    @ValueSource(strings = {"POSTGRES", "MYSQL", "SQLSERVER", "ORACLE"})
    void aBulkUpdateRecordsARowThatTookTheOthersPlace(String engine) throws Exception {
        open(engine);
        office(s -> {
            s.persist(job("j1", "One", "ann"));
            s.persist(job("j2", "Two", "ann"));
            s.persist(check("c1", "j1"));
        });
        Object cursor = send("ann", null).get("scopes");
        ExecutorService threads = Executors.newFixedThreadPool(1);
        try {
            final java.util.concurrent.CountDownLatch held = new java.util.concurrent.CountDownLatch(1);
            final java.util.concurrent.CountDownLatch begins = new java.util.concurrent.CountDownLatch(1);
            final java.util.concurrent.CountDownLatch ended = new java.util.concurrent.CountDownLatch(1);
            Future<Object> swaps = threads.submit(() -> {
                office(s -> {
                    s.find(Job.class, "j1").status = "held";
                    s.find(Check.class, "c1").job = "j2";
                    s.flush();
                    held.countDown();
                    assertTrue(begins.await(20, TimeUnit.SECONDS), "the statement did not begin");
                    assertFalse(ended.await(700, TimeUnit.MILLISECONDS), "the statement did not wait");
                });
                return null;
            });
            assertTrue(held.await(20, TimeUnit.SECONDS), "the other transaction did not begin");
            for (int attempt = 0; ; attempt++) {
                try {
                    begins.countDown();
                    office(s -> s.createQuery("UPDATE " + Job.class.getName()
                            + " j SET j.title = 'Bulk' WHERE j.id IN (SELECT c.job FROM " + Check.class.getName()
                            + " c)").executeUpdate());
                    ended.countDown();
                    break;
                } catch (RuntimeException error) {
                    if (attempt > 20) {
                        throw error;
                    }
                    Thread.sleep(100);
                }
            }
            swaps.get(60, TimeUnit.SECONDS);
        } finally {
            SyncServerTest.end(threads);
        }
        java.util.Set<String> stored = new java.util.TreeSet<String>();
        office(s -> {
            for (Job job : s.createQuery("SELECT j FROM " + Job.class.getName() + " j", Job.class).list()) {
                if ("Bulk".equals(job.title)) {
                    stored.add(job.id);
                }
            }
        });
        java.util.Set<String> sent = new java.util.TreeSet<String>();
        for (Object item : (List<?>) send("ann", cursor).get("rows")) {
            Map<?, ?> row = (Map<?, ?>) item;
            if (row.get("r") != null && "Bulk".equals(((Map<?, ?>) row.get("r")).get("title"))) {
                sent.add((String) row.get("k"));
            }
        }
        assertEquals(1, stored.size());
        assertEquals(stored, sent);
    }

    /// A server names the rows it found by their keys, in groups. Values may come
    /// from another table then, also those that name the row itself, but not from
    /// what the groups before changed.
    @ParameterizedTest
    @ValueSource(strings = {"SQLITE", "POSTGRES", "MYSQL", "SQLSERVER", "ORACLE"})
    void aBulkStatementWithASubqueryChangesManyRows(String engine) throws Exception {
        open(engine);
        office(s -> {
            for (int i = 0; i < 620; i++) {
                s.persist(job("j" + i, "One", "ann"));
            }
            s.persist(check("c1", "j1"));
        });
        String job = Job.class.getName();
        String check = Check.class.getName();
        String found = " WHERE NOT EXISTS (SELECT c.id FROM " + check + " c WHERE c.id = 'none')";
        office(s -> assertEquals(620, s.createQuery("UPDATE " + job + " j SET j.title = 'Two', j.used = j.used"
                + " + (SELECT COUNT(c) FROM " + check + " c WHERE c.job = j.id)" + found).executeUpdate()));
        office(s -> {
            assertEquals(620L, s.createQuery("SELECT COUNT(j) FROM " + job + " j WHERE j.title = 'Two'", Long.class)
                    .first().longValue());
            assertEquals(1L, s.createQuery("SELECT SUM(j.used) FROM " + job + " j", Long.class).first().longValue());
        });
        String counted = "UPDATE " + job + " j SET j.used = (SELECT COUNT(o) FROM " + job + " o)" + found;
        if ("SQLITE".equals(engine)) {
            office(s -> assertEquals(620, s.createQuery(counted).executeUpdate()));
        } else {
            RuntimeException refused = assertThrows(RuntimeException.class,
                    () -> office(s -> s.createQuery(counted).executeUpdate()));
            // MySQL has no such statement at all.
            assertTrue(refused.getMessage().contains("MYSQL".equals(engine)
                    ? "cannot read the mutation target table" : "rows at a time, not 620"), refused.getMessage());
            office(s -> assertEquals(1L, s.createQuery("SELECT SUM(j.used) FROM " + job + " j", Long.class).first()
                    .longValue()));
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"SQLITE", "POSTGRES", "MYSQL", "SQLSERVER", "ORACLE"})
    void aBulkStatementOfATenantIsRecorded(String engine) throws Exception {
        db = new Fixture(engine);
        rules = new Told();
        Models.register(new Fixture.JobModel() {
            @Override
            public int tenantIndex() {
                return 3;
            }
        });
        server = SyncServer.open(db.entities, rules);
        for (String tenant : new String[] {"ann", "bob"}) {
            TenantContext.runAs(tenant, () -> {
                office(s -> s.persist(job("of-" + tenant, "One", null)));
                return null;
            });
        }
        String job = Job.class.getName();
        TenantContext.runAs("ann", () -> {
            office(s -> assertEquals(1, s.createQuery("UPDATE " + job + " j SET j.title = 'Two'").executeUpdate()));
            office(s -> assertEquals(1, s.createQuery("UPDATE " + job + " j SET j.title = 'Three'"
                    + " WHERE NOT EXISTS (SELECT c.id FROM " + Check.class.getName() + " c)").executeUpdate()));
            Object cursor = send("ann", null).get("scopes");
            office(s -> assertEquals(1, s.createQuery("DELETE FROM " + job + " j").executeUpdate()));
            assertEquals("[-of-ann]", sorted(keys(send("ann", cursor))));
            return null;
        });
        TenantContext.runAs("bob", () -> {
            office(s -> assertEquals("One", s.find(Job.class, "of-bob").title));
            return null;
        });
    }

    @ParameterizedTest
    @ValueSource(strings = {"SQLITE", "POSTGRES", "MYSQL", "SQLSERVER", "ORACLE"})
    void whatFollowedFromADeletedRowLeavesWithIt(String engine) throws Exception {
        open(engine);
        office(s -> {
            s.persist(job("j1", "One", "ann"));
            s.persist(check("c1", "j1"));
        });
        Object cursor = send("ann", null).get("scopes");
        office(s -> s.remove(s.find(Job.class, "j1")));
        assertEquals(new TreeSet<String>(Arrays.asList("-c1", "-j1")),
                new TreeSet<String>(keys(send("ann", cursor))));
    }

    /// A start that fails halfway is done again by the next one, and loses
    /// nothing that beans stored before it.
    @ParameterizedTest
    @ValueSource(strings = {"SQLITE", "POSTGRES", "MYSQL", "SQLSERVER", "ORACLE"})
    void aFailedStartIsRepeated(String engine) throws Exception {
        db = new Fixture(engine);
        rules = new Told();
        office(s -> s.persist(job("before", "Before", "ann")));
        SyncServer.prepare();
        office(s -> s.persist(job("early", "Early", "ann")));
        Object observer = Models.rowObserver();
        rules.failure = new IllegalStateException("not yet");
        assertThrows(IllegalStateException.class, () -> SyncServer.open(db.entities, rules));
        assertTrue(observer == Models.rowObserver());
        office(s -> s.persist(job("between", "Between", "ann")));
        rules.failure = null;
        Session old = db.entities.openSession();
        try {
            server = SyncServer.open(db.entities, rules);
            assertEquals(new TreeSet<String>(Arrays.asList("+before", "+between", "+early")),
                    new TreeSet<String>(keys(send("ann", null))));
            // A session from before the start reports as well.
            old.beginTransaction();
            old.persist(job("old", "Old", "ann"));
            old.commitTransaction();
        } finally {
            old.close();
        }
        assertTrue(keys(send("ann", null)).contains("+old"));

        // Started again the server does not look for rows any more, so an early one is
        // only known from what was kept.
        Models.observeRows(null);
        SyncServer.prepare();
        office(s -> s.persist(job("again", "Again", "ann")));
        rules.failure = new IllegalStateException("not yet");
        assertThrows(IllegalStateException.class, () -> SyncServer.open(db.entities, rules));
        rules.failure = null;
        server = SyncServer.open(db.entities, rules);
        assertTrue(keys(send("ann", null)).contains("+again"));
    }

    @Test
    void touchingRowsTellsWhoReadsThem() throws Exception {
        open("SQLITE");
        office(s -> s.persist(job("j1", "One", "ann")));
        rules.told.clear();
        SyncServer.touchAll(db.entities, Job.class);
        assertEquals(Arrays.asList("[tech/ann] One"), rules.told);
        rules.told.clear();
        Transactions.execute(() -> {
            SyncServer.touchAll(db.entities, Job.class);
            assertTrue(rules.told.isEmpty());
            return null;
        });
        assertEquals(1, rules.told.size());
    }

    /// Who had a row hears the rule's own reason after it left them, such as who
    /// has the job now. Who never had it does not.
    @Test
    void whoHadARowIsToldWhyNotAnyMore() throws Exception {
        open("SQLITE");
        office(s -> s.persist(job("j1", "One", "bob")));
        office(s -> s.persist(job("j2", "Two", "ann")));
        office(s -> s.find(Job.class, "j1").tech = "ann");
        String gone = "refused:You no longer have access to this item.";
        assertEquals("refused:Not that title.", outcome("bob", op("Job", "j1",
                SyncServerTest.map("title", "One"), SyncServerTest.map("title", "bad"))));
        assertEquals(gone, outcome("bob", op("Job", "j2",
                SyncServerTest.map("title", "Two"), SyncServerTest.map("title", "bad"))));
    }

    /// Guessing values, or which rows there are, gets the same answer each time.
    @Test
    void whatAUserCannotReadCannotBeProbed() throws Exception {
        open("SQLITE");
        office(s -> s.persist(job("j1", "Secret", "ann")));
        office(s -> s.persist(job("j2", "Gone", "ann")));
        office(s -> s.remove(s.find(Job.class, "j2")));
        TreeSet<String> answers = new TreeSet<String>();
        for (String key : new String[] {"j1", "j2", "never"}) {
            for (String guess : new String[] {"Secret", "Wrong"}) {
                answers.add(outcome("bob", op("Job", key, SyncServerTest.map("title", "x"),
                        SyncServerTest.map("title", guess))));
                answers.add(outcome("bob", op("Job", key, SyncServerTest.map("title", guess), null)));
            }
            answers.add(outcome("bob", op("Job", key, SyncServerTest.map("id", key),
                    SyncServerTest.map("id", "other"))));
            answers.add(outcome("bob", op("Job", key, SyncServerTest.map("used", "0"),
                    SyncServerTest.map("used", "many"))));
        }
        assertEquals(1, answers.size(), answers.toString());
        assertTrue(answers.first().startsWith("refused:"), answers.toString());
        assertEquals("ok:null", outcome("ann", op("Job", "j2", SyncServerTest.map("title", "Gone"), null)));
    }

    @Test
    void rulesJudgeWhatWillBeStored() throws Exception {
        open("SQLITE");
        office(s -> s.persist(job("j1", "Office", "ann")));
        // The title was changed here meanwhile, so the device's never gets in.
        assertEquals("ok:null", outcome("ann", op("Job", "j1", SyncServerTest.map("title", "Was", "status", "open"),
                SyncServerTest.map("title", "bad", "status", "done"))));
        office(s -> {
            assertEquals("Office", s.find(Job.class, "j1").title);
            assertEquals("done", s.find(Job.class, "j1").status);
        });
        assertEquals("refused:Not that title.", outcome("ann", op("Job", "j1", SyncServerTest.map("title", "Office"),
                SyncServerTest.map("title", "bad"))));
    }

    @Test
    void aDeleteHasToWinEveryField() throws Exception {
        open("SQLITE");
        office(s -> s.persist(job("j1", "New", "ann")));
        Map<String, Object> known = SyncServerTest.map("title", "Old", "status", "new", "tech", "ann", "used", "0");
        rules.losing = "status";
        assertEquals("ok:null", outcome("ann", op("Job", "j1", known, null)));
        office(s -> assertNotNull(s.find(Job.class, "j1"), "status was not the device's to decide"));
        rules.losing = "nothing";
        assertEquals("ok:null", outcome("ann", op("Job", "j1", known, null)));
        office(s -> assertNull(s.find(Job.class, "j1")));
    }

    /// What can never be stored must not keep what follows it from being sent.
    @ParameterizedTest
    @ValueSource(strings = {"SQLITE", "POSTGRES", "MYSQL", "SQLSERVER", "ORACLE"})
    void whatWouldFailAgainIsRefused(String engine) throws Exception {
        open(engine);
        office(s -> s.persist(job("j1", "One", "ann")));
        Map<String, Object> was = SyncServerTest.map("used", "0");
        for (Object op : new Object[] {
            op("Job", "j1", was, SyncServerTest.map("used", "many")),
            op("Check", "c1", null, SyncServerTest.map("job", "j1", "done", null, "photo", null)),
            op("Job", "j1", SyncServerTest.map("title", "One"), SyncServerTest.map("title", "explode")),
            op("Nobody", "x", null, was), op("Job", null, null, was)}) {
            String answer = outcome("ann", op);
            assertTrue(answer.startsWith("refused:"), String.valueOf(op));
            if (String.valueOf(op).contains("Check")) {
                assertEquals("refused:Some required information is missing or not valid.", answer);
            }
        }
        assertEquals("ok:null", outcome("ann", op("Job", "j1", was, SyncServerTest.map("used", "1"))));
        // A row that was asked for and cannot be is answered, not ignored.
        List<?> wanted = (List<?>) ask("ann", SyncServerTest.map("want", Arrays.asList(
                SyncServerTest.map("e", "Nobody", "k", "x"), SyncServerTest.map("e", "Job", "k", "j1"),
                SyncServerTest.map("e", "Job", "k", "none")))).get("wanted");
        assertEquals(3, wanted.size());
        assertNull(((Map<?, ?>) wanted.get(0)).get("r"));
        assertNotNull(((Map<?, ?>) wanted.get(1)).get("r"));
    }

    /// A device can go on asking for rows it is not able to store. It gets what
    /// changed all the same, a part of the answer or at least a row.
    @Test
    void rowsAskedForLeaveRoomForWhatChanged() throws Exception {
        open("SQLITE");
        String much = String.join("", Collections.nCopies(900000, "x"));
        List<Object> want = new ArrayList<Object>();
        for (int i = 0; i < 3; i++) {
            final String id = "j" + i;
            office(s -> s.persist(job(id, much, "ann")));
            want.add(SyncServerTest.map("e", "Job", "k", id));
        }
        Object cursor = send("ann", null).get("scopes");
        while (!keys(send("ann", cursor)).isEmpty()) {
            cursor = send("ann", cursor).get("scopes");
        }
        office(s -> s.persist(job("new", "New", "ann")));
        Map<?, ?> answer = ask("ann", SyncServerTest.map("want", want, "scopes", cursor));
        assertEquals(2, ((List<?>) answer.get("wanted")).size());
        assertEquals(Arrays.asList("+new"), keys(answer));
        // One that fills the answer by itself.
        office(s -> s.find(Job.class, "j0").title = much + much + much);
        office(s -> s.persist(job("newer", "Newer", "ann")));
        answer = ask("ann", SyncServerTest.map("want", want, "scopes", answer.get("scopes")));
        assertEquals(1, ((List<?>) answer.get("wanted")).size());
        assertEquals(1, keys(answer).size());
        assertNotNull(answer.get("more"));
    }

    @Test
    void rulesMayAnswerNothing() throws Exception {
        open("SQLITE");
        rules.nothing = true;
        office(s -> s.persist(job("j1", "One", "ann")));
        assertTrue(keys(send("ann", null)).isEmpty());
        assertTrue(outcome("ann", op("Job", "j1", SyncServerTest.map("title", "One"),
                SyncServerTest.map("title", "Two"))).startsWith("refused:"));
    }

    /// A device must not lose a row it still reads until it is told so.
    @Test
    void aRowThatMovesBetweenTwoScopesOfOneUserComesAlong() throws Exception {
        open("SQLITE");
        rules.everything = true;
        office(s -> s.persist(job("j1", "One", "bob")));
        Object cursor = send("ann", null).get("scopes");
        office(s -> s.find(Job.class, "j1").tech = "ann");
        office(s -> s.persist(job("j2", "Two", "ann")));
        cursor = send("ann", cursor).get("scopes");
        office(s -> s.find(Job.class, "j1").tech = "bob");
        // One row fits, and that is the removal.
        Map<String, Object> request = SyncServerTest.map("scopes", cursor, "limit", "1");
        assertEquals(Arrays.asList("+j1", "-j1"), keys(ask("ann", request)));
    }

    @Test
    void anAnswerIsLimitedInSizeToo() throws Exception {
        open("SQLITE");
        char[] much = new char[900000];
        Arrays.fill(much, 'x');
        for (int i = 0; i < 6; i++) {
            final String id = "j" + i;
            office(s -> s.persist(job(id, new String(much), "ann")));
        }
        Map<?, ?> answer = send("ann", null);
        assertEquals(3, keys(answer).size());
        assertEquals("1", answer.get("more"));
        Device ann = new Device("ann");
        ann.settle(server);
        assertEquals(6, ann.all(Job.class).size());
        ann.close();
    }

    /// Also when the rows come along with their removal from another scope.
    @Test
    void anAnswerWithRowsThatMovedIsLimitedInSize() throws Exception {
        open("SQLITE");
        rules.everything = true;
        String much = String.join("", Collections.nCopies(900000, "x"));
        for (int i = 0; i < 6; i++) {
            final String id = "j" + i;
            office(s -> s.persist(job(id, much, "ann")));
        }
        Device ann = new Device("ann");
        ann.settle(server);
        Object cursor = send("ann", null).get("scopes");
        while (true) {
            Object next = send("ann", cursor).get("scopes");
            if (next.equals(cursor)) {
                break;
            }
            cursor = next;
        }
        office(s -> {
            for (int i = 0; i < 6; i++) {
                s.find(Job.class, "j" + i).tech = "bob";
            }
        });
        Map<?, ?> answer = send("ann", cursor);
        assertEquals("1", answer.get("more"));
        assertTrue(Json.write(answer).length() < 4 * 1024 * 1024);
        ann.settle(server);
        assertEquals(6, ann.all(Job.class).size());
        ann.close();
    }

    /// A device sends the fields it changed and is answered with whole rows.
    @Test
    void theOutcomeOfAnEditIsLimitedInSize() throws Exception {
        open("SQLITE");
        String much = String.join("", Collections.nCopies(900000, "x"));
        for (int i = 0; i < 6; i++) {
            final String id = "j" + i;
            office(s -> s.persist(job(id, much, "ann")));
        }
        Device ann = new Device("ann");
        ann.settle(server);
        ann.edit(s -> {
            for (int i = 0; i < 6; i++) {
                s.find(Job.class, "j" + i).status = "closed";
            }
        });
        office(s -> s.find(Job.class, "j5").used = 7);
        Map<?, ?> answer = Device.send(server, "ann", ann.request(10, 1));
        List<?> rows = (List<?>) ((Map<?, ?>) ((List<?>) answer.get("results")).get(0)).get("rows");
        assertEquals(6, rows.size());
        assertNotNull(((Map<?, ?>) rows.get(2)).get("r"));
        assertEquals("1", ((Map<?, ?>) rows.get(3)).get("later"));
        ann.apply(answer, 1000, 1000);
        assertTrue(ann.store(store -> Integer.valueOf(store.wanted())).intValue() > 0);
        ann.settle(server);
        for (Job job : ann.all(Job.class)) {
            assertEquals("closed", job.status);
            assertEquals("j5".equals(job.id) ? 7 : 0, job.used);
        }
        assertEquals(0, ann.store(store -> Integer.valueOf(store.wanted())).intValue());
        ann.close();
    }

    /// The rules may have the session write the row before they say no.
    @Test
    void theDatabaseDoesNotTellAStrangerEither() throws Exception {
        db = new Fixture("SQLITE");
        db.uniqueTitles();
        server = SyncServer.open(db.entities, new Fixture.Rules() {
            @Override
            public Collection<String> scopesOf(Object row, Session session) {
                session.createQuery("SELECT j FROM " + Job.class.getName() + " j", Job.class).list();
                return super.scopesOf(row, session);
            }
        });
        office(s -> s.persist(job("j1", "Secret", "ann")));
        office(s -> s.persist(job("j2", "Other", "ann")));
        TreeSet<String> answers = new TreeSet<String>();
        for (String was : new String[] {"Secret", "Wrong"}) {
            for (String title : new String[] {"Other", "Free"}) {
                answers.add(outcome("bob", op("Job", "j1", SyncServerTest.map("title", was),
                        SyncServerTest.map("title", title))));
            }
        }
        assertEquals(Collections.singleton("refused:You no longer have access to this item."), answers);
        assertEquals("refused:The server's database does not accept this change.", outcome("ann", op("Job", "j1",
                SyncServerTest.map("title", "Secret"), SyncServerTest.map("title", "Other"))));
    }

    /// Nobody looked at the change, so nobody can have refused it.
    @Test
    void anEditWaitsForAConnection() throws Exception {
        db = new Fixture("SQLITE");
        java.io.File file = java.io.File.createTempFile("small", ".db");
        com.codename1.backend.DataSource small = com.codename1.backend.DataSource.open(file.getPath(), 1, 5000, 1000);
        try {
            com.codename1.backend.orm.EntityManager entities = com.codename1.backend.orm.EntityManager.open(small);
            Session s = entities.openSession();
            s.createTables();
            s.close();
            server = SyncServer.open(entities, new Fixture.Rules());
            com.codename1.backend.Database held = small.borrow();
            // It comes back once every attempt was made and the server is on to the
            // changes, which wait for a connection as well.
            final Thread syncing = Thread.currentThread();
            Thread back = new Thread(() -> {
                try {
                    while (!isPulling(syncing)) {
                        Thread.sleep(5);
                    }
                } catch (InterruptedException error) {
                    // The request is over already.
                    assertNotNull(error);
                } finally {
                    small.release(held);
                }
            });
            back.setDaemon(true);
            back.start();
            Map<?, ?> push = SyncServerTest.map("push", Arrays.asList(SyncServerTest.map("id", "one", "ops",
                    Arrays.asList(op("Job", "j1", null, SyncServerTest.map("title", "Mine", "tech", "ann"))))));
            List<?> results;
            try {
                results = (List<?>) server.sync("ann", push).get("results");
            } finally {
                back.interrupt();
                back.join(30000);
            }
            assertFalse(back.isAlive(), "the connection did not come back");
            assertEquals("retry", ((Map<?, ?>) results.get(0)).get("status"));
            results = (List<?>) server.sync("ann", push).get("results");
            assertEquals("ok", ((Map<?, ?>) results.get(0)).get("status"));
        } finally {
            small.close();
            Fixture.drop(file);
        }
    }

    /// The connection dies in the middle of a change, once.
    @Test
    void aLostConnectionIsAnotherAttempt() throws Exception {
        db = new Fixture("SQLITE");
        final int[] lost = new int[1];
        rules = new Told() {
            @Override
            public Collection<String> scopesOf(Object row, Session session) {
                com.codename1.impl.orm.SqlAccess sql = ((com.codename1.impl.orm.SessionImpl) session).sqlAccess();
                if (lost[0] == 1) {
                    lost[0] = 2;
                    try {
                        java.lang.reflect.Field open = sql.getClass().getDeclaredField("transaction");
                        open.setAccessible(true);
                        ((com.codename1.backend.Database) open.get(sql)).close();
                    } catch (Exception error) {
                        throw new AssertionError(error);
                    }
                }
                return super.scopesOf(row, session);
            }
        };
        server = SyncServer.open(db.entities, rules);
        lost[0] = 1;
        assertEquals("ok:null", outcome("ann", op("Job", "j1", null,
                SyncServerTest.map("title", "Mine", "tech", "ann"))));
        assertEquals(2, lost[0]);
        assertEquals(1, count("sync_job", "id", "j1"));
    }

    /// Two devices create the row of one day, say. The later one edits it.
    @ParameterizedTest
    @ValueSource(strings = {"POSTGRES", "MYSQL", "SQLSERVER", "ORACLE"})
    void aRowCreatedTwiceAtOnceIsMerged(String engine) throws Exception {
        open(engine);
        Session other = db.entities.openSession();
        java.util.concurrent.ExecutorService threads = java.util.concurrent.Executors.newFixedThreadPool(1);
        try {
            other.beginTransaction();
            other.persist(job("j1", "Theirs", "ann"));
            other.flush();
            java.util.concurrent.CountDownLatch begins = new java.util.concurrent.CountDownLatch(1);
            java.util.concurrent.Future<Map<?, ?>> second = threads.submit(() -> {
                begins.countDown();
                return send("ann", null, tx("t1", op("Job", "j1", null,
                        SyncServerTest.map("title", "Mine", "tech", "ann"))));
            });
            assertTrue(begins.await(20, TimeUnit.SECONDS));
            Thread.sleep(700);
            assertFalse(second.isDone(), "it did not wait for the other one");
            other.commitTransaction();
            Map<?, ?> result = (Map<?, ?>) ((List<?>) second.get(60, TimeUnit.SECONDS).get("results")).get(0);
            assertEquals("ok", result.get("status"), String.valueOf(result));
            assertEquals(1, ((List<?>) result.get("conflicts")).size());
            Map<?, ?> conflict = (Map<?, ?>) ((List<?>) result.get("conflicts")).get(0);
            assertEquals(Arrays.asList("title", "Mine", "Theirs", "server"), Arrays.asList(conflict.get("f"),
                    conflict.get("device"), conflict.get("server"), conflict.get("won")));
        } finally {
            other.close();
            SyncServerTest.end(threads);
        }
        office(s -> assertEquals("Theirs", s.find(Job.class, "j1").title));
    }

    /// A release changed what identifies an entity: the log has old keys still.
    @Test
    void aKeyThatCannotBeReadStopsNobody() throws Exception {
        open("SQLITE");
        office(s -> s.persist(job("j1", "One", "ann")));
        office(s -> ((com.codename1.impl.orm.SessionImpl) s).sqlAccess().execute("UPDATE " + SyncLog.CHANGES
                + " SET row_key = 'old|key'", new Object[0]));
        office(s -> s.persist(job("j2", "Two", "ann")));
        assertEquals(Arrays.asList("+j2"), keys(send("ann", null)));
        office(s -> ((com.codename1.impl.orm.SessionImpl) s).sqlAccess().execute("UPDATE " + SyncLog.CHANGES
                + " SET gone = 1 WHERE row_key = 'old|key'", new Object[0]));
        assertEquals(Arrays.asList("+j2"), keys(send("ann", null)));
        office(s -> ((com.codename1.impl.orm.SessionImpl) s).sqlAccess().execute("UPDATE " + SyncLog.CHANGES
                + " SET gone = 0", new Object[0]));
        SyncServer.touchAll(db.entities, Job.class);
        List<String> found = keys(send("ann", null));
        Collections.sort(found);
        assertEquals(Arrays.asList("+j1", "+j2"), found);
    }

    /// The wiring of two servers of one process, on two threads.
    @Test
    void serversThatStartAtOnceShareTheObserver() throws Exception {
        db = new Fixture("SQLITE");
        java.util.concurrent.ExecutorService threads = java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            for (int i = 0; i < 300; i++) {
                Models.observeRows(null);
                java.util.concurrent.CyclicBarrier start = new java.util.concurrent.CyclicBarrier(2);
                java.util.concurrent.Callable<Object> prepare = () -> {
                    start.await();
                    SyncServer.prepare();
                    return Models.rowObserver();
                };
                java.util.concurrent.Future<Object> one = threads.submit(prepare);
                java.util.concurrent.Future<Object> two = threads.submit(prepare);
                org.junit.jupiter.api.Assertions.assertSame(one.get(), two.get());
            }
        } finally {
            SyncServerTest.end(threads);
        }
    }

    /// A server without rules starts after one that had them stopped, as the
    /// applications of two tests do. Nobody is missing a server then.
    @Test
    void aServerThatStoppedIsForgotten() throws Exception {
        db = new Fixture("SQLITE");
        rules = new Told();
        second(entities -> SyncServer.open(entities, new Fixture.Rules()));
        SyncObserver observer = (SyncObserver) Models.rowObserver();
        assertTrue(observer.hears(source(db.entities)));
        office(s -> s.persist(job("j1", "One", "ann")));
        SyncServer.touchAll(db.entities, Job.class);
        // What is kept has an end when no server may ever ask for it, and none for
        // one that is about to start.
        Object other = new Object();
        for (int limit : new int[] {SyncObserver.MAX_EARLY, 2 * SyncObserver.MAX_EARLY}) {
            for (int from = 0; from < 2 * SyncObserver.MAX_EARLY; from += 1000) {
                Map<String, SyncLog.Row> rows = new java.util.HashMap<String, SyncLog.Row>();
                for (int i = from; i < from + 1000; i++) {
                    rows.put("Job|" + i, new SyncLog.Row(Models.snapshot().get(Job.class.getName()),
                            String.valueOf(i), null, true));
                }
                assertNull(observer.keepOrRecorder(other, rows));
            }
            assertEquals(limit, observer.take(other).size());
            SyncServer.prepare();
        }
        server = SyncServer.open(db.entities, rules);
        assertEquals(Arrays.asList("+j1"), keys(send("ann", null)));
    }

    private static boolean isPulling(Thread thread) {
        for (StackTraceElement frame : thread.getStackTrace()) {
            if (frame.getClassName().equals(SyncServer.class.getName()) && "pull".equals(frame.getMethodName())) {
                return true;
            }
        }
        return false;
    }

    /// Another database, with sync tables of its own.
    private interface Second {
        void with(com.codename1.backend.orm.EntityManager entities) throws Exception;
    }

    private static void second(Second work) throws Exception {
        java.io.File file = java.io.File.createTempFile("second", ".db");
        com.codename1.backend.DataSource pool = com.codename1.backend.DataSource.open(file.getPath(), 4);
        try {
            com.codename1.backend.orm.EntityManager entities = com.codename1.backend.orm.EntityManager.open(pool);
            Session s = entities.openSession();
            s.createTables();
            s.close();
            work.with(entities);
        } finally {
            pool.close();
            Fixture.drop(file);
        }
    }

    private static void write(com.codename1.backend.orm.EntityManager entities, Job job) {
        write(entities.openSession(), job);
    }

    private static void write(Session s, Job job) {
        try {
            s.beginTransaction();
            s.persist(job);
            s.commitTransaction();
        } finally {
            s.close();
        }
    }

    private static List<String> all(SyncServer server) throws Exception {
        return keys((Map<?, ?>) Json.parse(Json.write(server.sync("ann", new java.util.HashMap<String, Object>()))));
    }

    /// Two servers in one process. The beans of the second store rows before it
    /// opens, the first goes on recording, and neither has the other's rows.
    @Test
    void twoDatabasesAreRecordedApart() throws Exception {
        open("SQLITE");
        final Object[] closed = new Object[1];
        second(entities -> {
            closed[0] = source(entities);
            // Its entities were there in an earlier run, so opening looks for nothing.
            SyncServer.open(entities, new Fixture.Rules());
            ((SyncObserver) Models.rowObserver()).serve(source(entities), null);
            SyncServer.prepare();
            write(entities, job("there", "There", "ann"));
            office(s -> s.persist(job("here", "Here", "ann")));
            SyncServer other = SyncServer.open(entities, new Fixture.Rules());
            write(entities, job("later", "Later", "ann"));
            assertEquals(Arrays.asList("+here"), all(server));
            assertEquals(Arrays.asList("+there", "+later"), all(other));
        });
        // The pool of the second one is closed, and nothing holds on to it.
        SyncObserver observer = (SyncObserver) Models.rowObserver();
        assertFalse(observer.hears(closed[0]));
        office(s -> s.persist(job("last", "Last", "ann")));
        assertEquals(Arrays.asList("+here", "+last"), all(server));
    }

    private static Object source(com.codename1.backend.orm.EntityManager entities) throws Exception {
        com.codename1.impl.orm.SessionImpl session = (com.codename1.impl.orm.SessionImpl) entities.openSession();
        try {
            return ((com.codename1.impl.orm.BackendSqlAccess) session.sqlAccess()).source();
        } finally {
            session.close();
        }
    }

    /// One that never gets a server does not fill the memory with its rows.
    @Test
    void rowsForNobodyAreNotKeptForEver() throws Exception {
        Models.register(new Fixture.JobModel());
        try {
            SyncObserver observer = new SyncObserver();
            Object served = new Object();
            Object stranger = new Object();
            observer.serve(served, new SyncObserver.Recorder() {
                @Override
                public SyncLog log() {
                    return null;
                }

                @Override
                public void late(Collection<SyncLog.Row> rows) {
                }
            });
            for (int from = 0; from < 2 * SyncObserver.MAX_EARLY; from += 1000) {
                Map<String, SyncLog.Row> rows = new java.util.HashMap<String, SyncLog.Row>();
                for (int i = from; i < from + 1000; i++) {
                    rows.put("Job|" + i, new SyncLog.Row(Models.snapshot().get(Job.class.getName()),
                            String.valueOf(i), null, true));
                }
                assertNull(observer.keepOrRecorder(stranger, rows));
            }
            Collection<SyncLog.Row> kept = observer.take(stranger);
            assertEquals(SyncObserver.MAX_EARLY, kept.size());
            assertFalse(kept.iterator().next().fresh, "others can have seen it by now");
            assertEquals(0, observer.take(stranger).size());
        } finally {
            Models.unregister(Job.class);
        }
    }

    /// What the server has of a field can be long, and every conflict tells it.
    @Test
    void conflictsAreLimitedInSizeToo() throws Exception {
        open("SQLITE");
        String much = String.join("", Collections.nCopies(900000, "x"));
        for (int i = 0; i < 8; i++) {
            final String id = "j" + i;
            office(s -> s.persist(job(id, "short", "ann")));
        }
        Device ann = new Device("ann");
        ann.settle(server);
        for (int i = 0; i < 8; i++) {
            final String id = "j" + i;
            office(s -> s.find(Job.class, id).title = much);
        }
        // Five at once, for two of which there is no room, and each other for itself.
        ann.edit(s -> {
            for (int i = 0; i < 5; i++) {
                s.find(Job.class, "j" + i).title = "mine";
            }
        });
        for (int i = 5; i < 8; i++) {
            final String id = "j" + i;
            ann.edit(s -> s.find(Job.class, id).title = "mine");
        }
        String answer = Json.write(server.sync("ann", ann.request(10, 100)));
        assertTrue(answer.length() < 3 * 1024 * 1024 + 900000, "answered " + answer.length());
        List<?> results = (List<?>) ((Map<?, ?>) Json.parse(answer)).get("results");
        assertEquals(1, results.size(), "the others are for the next request");
        List<Object> theirs = new ArrayList<Object>();
        for (Object conflict : (List<?>) ((Map<?, ?>) results.get(0)).get("conflicts")) {
            assertEquals("mine", ((Map<?, ?>) conflict).get("device"));
            theirs.add(((Map<?, ?>) conflict).get("server"));
        }
        assertEquals(Arrays.asList(much, much, much, null, null), theirs);
        // Sent again it is as short, and the device gets everything in the end.
        assertTrue(Json.write(server.sync("ann", ann.request(10, 100))).length() < 3 * 1024 * 1024 + 900000);
        ann.settle(server);
        for (Job job : ann.all(Job.class)) {
            assertEquals(900000, job.title.length(), job.id);
        }
        assertEquals(8, ann.store(store -> Integer.valueOf(store.conflicts().size())).intValue());
        for (com.codename1.impl.orm.sync.SyncStore.Conflict conflict : ann.store(store -> store.conflicts())) {
            // The row has it where there was no room.
            boolean fits = !"j3".equals(conflict.key) && !"j4".equals(conflict.key);
            assertTrue(fits ? much.equals(conflict.server) : conflict.server == null, conflict.key);
        }
        assertEquals(0, ann.store(store -> Integer.valueOf(store.pending())).intValue());
        ann.close();
    }

    /// Rules may let somebody write what they do not read. A conflict is not to
    /// become a way to read it.
    @Test
    void aConflictDoesNotTellWhatTheUserDoesNotRead() throws Exception {
        db = new Fixture("SQLITE");
        server = SyncServer.open(db.entities, new Fixture.Rules() {
            @Override
            public String refuse(SyncWrite write, Session session) {
                return null;
            }
        });
        office(s -> s.persist(job("j1", "Secret", "ann")));
        for (String user : new String[] {"bob", "ann"}) {
            Map<?, ?> result = (Map<?, ?>) ((List<?>) send(user, null, tx("t-" + user, op("Job", "j1",
                    SyncServerTest.map("title", "Guess"), SyncServerTest.map("title", "Mine")))).get("results")).get(0);
            assertEquals("ok", result.get("status"));
            Map<?, ?> conflict = (Map<?, ?>) ((List<?>) result.get("conflicts")).get(0);
            assertEquals("server", conflict.get("won"));
            assertEquals("ann".equals(user) ? "Secret" : null, conflict.get("server"));
        }
    }

    /// What fails for a while is tried again, whoever asked, and what fails for
    /// good does not tell a stranger that there is such a row.
    @Test
    void aFailureForSomebodyWhoDoesNotReadTheRow() throws Exception {
        open("SQLITE");
        office(s -> s.persist(job("j1", "One", "ann")));
        Map<String, Object> explode = op("Job", "j1", SyncServerTest.map("title", "One"),
                SyncServerTest.map("title", "explode"));
        assertEquals("refused:You no longer have access to this item.", outcome("bob", explode));
        assertEquals("refused:The server could not process this change.", outcome("ann", explode));
        final int[] asked = new int[1];
        SyncServer unsteady = SyncServer.open(db.entities, new Fixture.Rules() {
            @Override
            public String refuse(SyncWrite write, Session session) {
                if (asked[0]++ == 0) {
                    throw new IllegalStateException("a connection that was lost");
                }
                return null;
            }
        });
        Map<?, ?> result = (Map<?, ?>) ((List<?>) unsteady.sync("bob", SyncServerTest.map("push", Arrays.asList(
                tx("again", op("Job", "j1", SyncServerTest.map("title", "One"), SyncServerTest.map("title", "Two"))))))
                .get("results")).get(0);
        assertEquals("ok", result.get("status"));
        assertEquals(2, asked[0]);
    }

    /// What it answers is final, and a transaction around it is not.
    @Test
    void syncIsNotPartOfATransaction() throws Exception {
        open("SQLITE");
        assertThrows(IllegalStateException.class, () -> com.codename1.backend.Transactions.execute(
                () -> server.sync("ann", Collections.<String, Object>emptyMap())));
    }

    @Test
    void aDependentThatIsNullIsNamed() throws Exception {
        db = new Fixture("SQLITE");
        server = SyncServer.open(db.entities, new Fixture.Rules() {
            @Override
            public Collection<?> dependentsOf(Object row, Session session) {
                return Collections.singletonList(null);
            }
        });
        Exception error = assertThrows(RuntimeException.class, () -> office(s -> s.persist(job("j1", "One", "ann"))));
        assertTrue(error.getMessage().contains("dependentsOf"), error.getMessage());
    }

    /// A clean-up that fails is due again before its period is over.
    @Test
    void aCleanUpThatFailsIsTriedAgainSoon() throws Exception {
        open("SQLITE");
        long day = 24L * 60 * 60 * 1000;
        server.isPruneDue(day);
        assertFalse(server.isPruneDue(day));
        office(s -> ((com.codename1.impl.orm.SessionImpl) s).sqlAccess().execute("DROP TABLE " + SyncFiles.FILES,
                new Object[0]));
        try {
            server.pruneOrPostpone(1000, day);
            org.junit.jupiter.api.Assertions.fail("it cannot have worked");
        } catch (java.io.IOException expected) {
            assertTrue(server.isPruneDue(day));
        }
        // Another server ran with a clock that was years ahead.
        assertFalse(server.isPruneDue(day));
        office(s -> ((com.codename1.impl.orm.SessionImpl) s).sqlAccess().execute(
                "UPDATE " + SyncLog.SCOPES + " SET seq = seq * 2 WHERE scope = '" + SyncLog.PRUNED + "'",
                new Object[0]));
        assertTrue(server.isPruneDue(day));
        assertFalse(server.isPruneDue(day));
    }

    /// SQL Server takes a name with a space behind it for the one without, and
    /// SQLite's LIKE takes a mark of ours in capitals for ours.
    @Test
    void namesThatOnlySeemToBeAnothersAreRefused() throws Exception {
        open("SQLITE");
        office(s -> s.persist(job("j1", "One", "ann")));
        Map<?, ?> answer = server.sync("ann", SyncServerTest.map("push", Arrays.asList(SyncServerTest.map(
                "id", "CN1:forgotten/x", "ops", Arrays.asList(op("Job", "j1", SyncServerTest.map("title", "One"),
                        SyncServerTest.map("title", "Two")))))));
        assertEquals("refused", ((Map<?, ?>) ((List<?>) answer.get("results")).get(0)).get("status"));
        answer = server.sync("ann", SyncServerTest.map("push", Arrays.asList(
                SyncServerTest.map("id", "u1 ", "ops", Arrays.asList(op("Job", "j1", SyncServerTest.map("title", "One"),
                        SyncServerTest.map("title", "Two")))),
                SyncServerTest.map("id", "u2", "ops", Arrays.asList(op("Job", "j1 ", null,
                        SyncServerTest.map("title", "Two", "tech", "ann")))))));
        List<Object> reasons = new ArrayList<Object>();
        for (Object result : (List<?>) answer.get("results")) {
            assertEquals("refused", ((Map<?, ?>) result).get("status"));
            reasons.add(((Map<?, ?>) result).get("reason"));
        }
        assertEquals(Arrays.asList("The change has no usable id.", "The item has no usable identifier."), reasons);
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> server.sync("ann ", SyncServerTest.map("limit", "10")));
        org.junit.jupiter.api.Assertions.assertThrows(RuntimeException.class,
                () -> office(s -> s.persist(job("j2", "Two", "ann "))));
    }

    /// Two tenants can each have an ann.
    @ParameterizedTest
    @ValueSource(strings = {"SQLITE", "POSTGRES", "MYSQL", "SQLSERVER", "ORACLE"})
    void aUserIsForgottenInTheirTenant(String engine) throws Exception {
        open(engine);
        office(s -> s.persist(job("j1", "One", "ann")));
        for (String tenant : new String[] {"a", "b"}) {
            TenantContext.runAs(tenant, () -> {
                assertEquals("ok:null", outcome("ann", op("Job", "j1", SyncServerTest.map("status", "open"),
                        SyncServerTest.map("status", tenant))));
                return null;
            });
        }
        assertEquals(0, markers("a"));
        TenantContext.runAs("a", () -> {
            SyncServer.forgetUser(db.entities, "ann");
            return null;
        });
        // The marker of the first and nothing else, and what the second sent.
        assertEquals(1, count(SyncLog.APPLIED, "tenant", "a"));
        assertEquals(1, markers("a"));
        assertEquals(1, count(SyncLog.APPLIED, "tenant", "b"));
        assertEquals(0, markers("b"));
        SyncServer.forgetUser(db.entities, "ann");
        assertEquals(0, count(SyncLog.APPLIED, "tenant", "b"));
    }

    /// The user of the same name in another tenant is somebody else, also to a
    /// change identifier that is known.
    @Test
    void anOutcomeIsForTheTenantThatSentIt() throws Exception {
        open("SQLITE");
        office(s -> s.persist(job("j1", "One", "ann")));
        Map<?, ?> request = SyncServerTest.map("push", Arrays.asList(SyncServerTest.map("id", "u1", "ops",
                Arrays.asList(op("Job", "j1", SyncServerTest.map("title", "One"), SyncServerTest.map("title", "Two"))))));
        String[] expected = {"ok", "refused", "ok"};
        String[] tenants = {"a", "b", "a"};
        for (int i = 0; i < tenants.length; i++) {
            String wanted = expected[i];
            TenantContext.runAs(tenants[i], () -> {
                Map<?, ?> answer = server.sync("ann", request);
                assertEquals(wanted, ((Map<?, ?>) ((List<?>) answer.get("results")).get(0)).get("status"));
                return null;
            });
        }
        TenantContext.runAs("b", () -> server.sync("ann", SyncServerTest.map("seen", Arrays.asList("u1"))));
        assertEquals(1, count(SyncLog.APPLIED, "confirmed", "0"));
        TenantContext.runAs("a", () -> server.sync("ann", SyncServerTest.map("seen", Arrays.asList("u1"))));
        assertEquals(0, count(SyncLog.APPLIED, "confirmed", "0"));
        // Nor is one whose name ends in a space.
        for (String nobody : new String[] {"ann ", "", String.join("", Collections.nCopies(300, "n"))}) {
            SyncServer.forgetUser(db.entities, nobody);
        }
        assertEquals(1, count(SyncLog.APPLIED, "who", "ann"));
        assertEquals(0, count(SyncLog.APPLIED, "who", ""));
    }

    /// A connection that is closed is let go of like a pool.
    @Test
    void aClosedConnectionHasNoRecorder() throws Exception {
        open("SQLITE");
        com.codename1.backend.Database single = com.codename1.backend.Database.open(":memory:");
        com.codename1.backend.orm.EntityManager entities = com.codename1.backend.orm.EntityManager.open(single);
        Session s = entities.openSession();
        s.createTables();
        Object source = ((com.codename1.impl.orm.BackendSqlAccess) ((com.codename1.impl.orm.SessionImpl) s)
                .sqlAccess()).source();
        s.close();
        SyncServer.open(entities, rules);
        SyncObserver observer = (SyncObserver) Models.rowObserver();
        SyncObserver.Recorder recorder = observer.serve(source, null);
        assertNotNull(recorder);
        observer.serve(source, recorder);
        single.close();
        assertNull(observer.serve(source, null));
    }

    /// How many records there are that a user of the tenant was forgotten.
    private int markers(String tenant) throws Exception {
        Session s = db.entities.openSession();
        try {
            com.codename1.impl.orm.SqlAccess sql = ((com.codename1.impl.orm.SessionImpl) s).sqlAccess();
            return ((Number) sql.query("SELECT COUNT(*) FROM " + sql.quote(SyncLog.APPLIED) + " WHERE "
                    + sql.quote("tenant") + " = ? AND " + sql.quote("uid") + " LIKE ?",
                    new Object[] {tenant, SyncLog.OWN + "%"}, new int[] {com.codename1.impl.orm.Attribute.BIGINT})
                    .get(0)[0]).intValue();
        } finally {
            s.close();
        }
    }

    @Test
    void rowsOfEveryTenantAreIndexed() throws Exception {
        db = new Fixture("SQLITE");
        rules = new Told();
        office(s -> s.persist(job("j1", "One", "ann")));
        office(s -> s.persist(job("j2", "Two", "bob")));
        Models.register(new Fixture.JobModel() {
            @Override
            public int tenantIndex() {
                return 3;
            }
        });
        server = SyncServer.open(db.entities, rules);
        Session s = db.entities.openSession();
        assertEquals(2L, ((Number) ((com.codename1.impl.orm.SessionImpl) s).sqlAccess().query(
                "SELECT COUNT(*) FROM cn1_sync_change", new Object[0],
                new int[] {com.codename1.impl.orm.Attribute.BIGINT}).get(0)[0]).longValue());
        s.close();
    }

    /// The device names one change per row, in no particular order.
    @ParameterizedTest
    @ValueSource(strings = {"SQLITE", "POSTGRES", "MYSQL", "SQLSERVER", "ORACLE"})
    void aUniqueValueMayPassFromRowToRow(String engine) throws Exception {
        open(engine);
        db.uniqueTitles();
        for (String id : new String[] {"a", "b", "c"}) {
            office(s -> s.persist(job(id, id, "ann")));
        }
        assertEquals("ok:null", outcome("ann",
                op("Job", "a", SyncServerTest.map("title", "a"), SyncServerTest.map("title", "b")),
                op("Job", "b", SyncServerTest.map("title", "b"), SyncServerTest.map("title", "c")),
                op("Job", "c", SyncServerTest.map("title", "c"), SyncServerTest.map("title", "d"))));
        office(s -> assertEquals("bcd", s.find(Job.class, "a").title + s.find(Job.class, "b").title
                + s.find(Job.class, "c").title));
        assertTrue(outcome("ann", op("Job", "a", SyncServerTest.map("title", "b"), SyncServerTest.map("title", "c")))
                .startsWith("refused:"));
    }

    @Test
    void aUserNameHasAnEnd() throws Exception {
        open("SQLITE");
        char[] much = new char[191];
        Arrays.fill(much, 'x');
        assertThrows(IllegalArgumentException.class, () -> server.sync(new String(much),
                Collections.<String, Object>emptyMap()));
        assertNotNull(server.sync(new String(much, 0, 190), Collections.<String, Object>emptyMap()));
    }

    /// The rules may read a row themselves, and somebody may change it then.
    @ParameterizedTest
    @ValueSource(strings = {"SQLITE", "POSTGRES", "MYSQL", "SQLSERVER", "ORACLE"})
    void whatTheRulesReadIsReadAgainForTheDevice(String engine) throws Exception {
        open(engine);
        office(s -> s.persist(job("j1", "First", "ann")));
        rules.meanwhile = session -> {
            assertEquals("First", session.find(Job.class, "j1").title);
            office(s -> s.find(Job.class, "j1").title = "Second");
        };
        Map<?, ?> answer = send("ann", null);
        assertEquals(1, ((List<?>) answer.get("rows")).size());
        assertEquals("Second", ((Map<?, ?>) ((Map<?, ?>) ((List<?>) answer.get("rows")).get(0)).get("r")).get("title"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"POSTGRES", "MYSQL", "SQLSERVER", "ORACLE"})
    void whatTheRulesReadIsNotWhatADeviceIsComparedWith(String engine) throws Exception {
        open(engine);
        office(s -> s.persist(job("j1", "First", "ann")));
        office(s -> s.persist(check("c1", "j1")));
        rules.meanwhile = session -> {
            assertNull(session.find(Check.class, "c1").photo);
            office(s -> s.find(Check.class, "c1").photo = "office");
        };
        Map<?, ?> answer = send("ann", null, tx("t1", op("Check", "c1", SyncServerTest.map("photo", null),
                SyncServerTest.map("photo", "device"))));
        Map<?, ?> result = (Map<?, ?>) ((List<?>) answer.get("results")).get(0);
        assertEquals(1, ((List<?>) result.get("conflicts")).size(), result.toString());
        office(s -> assertEquals("office", s.find(Check.class, "c1").photo));
    }

    @ParameterizedTest
    @ValueSource(strings = {"SQLITE", "POSTGRES", "MYSQL", "SQLSERVER", "ORACLE"})
    void aTenantsScopeIsItsOwn(String engine) throws Exception {
        db = new Fixture(engine);
        rules = new Told() {
            @Override
            public Collection<String> scopesFor(String user, Session session) {
                return Arrays.asList("catalog");
            }

            @Override
            public Collection<String> scopesOf(Object row, Session session) {
                return Arrays.asList("catalog");
            }
        };
        // The technician stands for the tenant.
        Models.register(new Fixture.JobModel() {
            @Override
            public int tenantIndex() {
                return 3;
            }
        });
        server = SyncServer.open(db.entities, rules);
        byte[] content = {1, 2, 3};
        String ref = new SyncFiles(db.entities).store(content);
        TenantContext.runAs("a", () -> {
            office(s -> s.persist(job("j1", "Of a", null)));
            office(s -> s.persist(job("j2", "Also of a", null)));
            office(s -> s.find(Job.class, "j1").status = "busy");
            office(s -> s.remove(s.find(Job.class, "j2")));
            return null;
        });
        assertTrue(rules.told.toString().contains("[catalog]"), rules.told.toString());
        office(s -> {
            Check check = check("c1", "none");
            check.photo = ref;
            s.persist(check);
        });
        assertEquals("[+j1, -j2, +c1]", TenantContext.runAs("a", () -> sorted(keys(send("ann", null)))));
        assertEquals("[+c1]", TenantContext.runAs("b", () -> sorted(keys(send("ann", null)))));
        // What no tenant owns is everybody's.
        assertNotNull(TenantContext.runAs("b", () -> new SyncFiles(db.entities).get("bob", rules, ref, 0)));
        // Asked for by a user who is of no tenant.
        Map<?, ?> named = server.sync("ann", SyncServerTest.map("want", Arrays.asList(
                SyncServerTest.map("e", "Job", "k", "j1"))));
        assertNull(((Map<?, ?>) ((List<?>) named.get("wanted")).get(0)).get("r"));
        assertEquals("refused:You no longer have access to this item.", TenantContext.runAs("b",
                () -> outcome("bob", op("Job", "j1", SyncServerTest.map("title", "Of a"),
                        SyncServerTest.map("title", "Mine")))));
    }

    private static String sorted(List<String> keys) {
        List<String> result = new ArrayList<String>(keys);
        Collections.sort(result, (a, b) -> a.substring(1).compareTo(b.substring(1)) * (a.endsWith("c1")
                == b.endsWith("c1") ? 1 : -1));
        return result.toString();
    }

    @Test
    void rowsAnotherProgramDeletedAreTouchedToo() throws Exception {
        open("SQLITE");
        office(s -> s.persist(job("j1", "One", "ann")));
        office(s -> s.persist(job("j2", "Two", "ann")));
        Object cursor = send("ann", null).get("scopes");
        db.pool.inTransaction(database -> {
            database.execute("DELETE FROM sync_job WHERE id = 'j2'", null);
            return null;
        });
        SyncServer.touchAll(db.entities, Job.class);
        assertEquals(new TreeSet<String>(Arrays.asList("+j1", "-j2")),
                new TreeSet<String>(keys(send("ann", cursor))));
    }

    @Test
    void aReasonGivenWithAStatusReachesTheUser() throws Exception {
        open("SQLITE");
        office(s -> s.persist(job("j1", "One", "ann")));
        assertEquals("refused:That title is taken.", outcome("ann", op("Job", "j1",
                SyncServerTest.map("title", "One"), SyncServerTest.map("title", "taken"))));
    }

    @Test
    void aScopeWithoutANameIsReported() throws Exception {
        open("SQLITE");
        SyncServer other = SyncServer.open(db.entities, new Fixture.Rules() {
            @Override
            public Collection<String> scopesFor(String user, Session session) {
                return Arrays.asList("tech/" + user, null);
            }
        });
        java.io.IOException error = assertThrows(java.io.IOException.class,
                () -> other.sync("ann", Collections.<String, Object>emptyMap()));
        assertTrue(error.getMessage().contains("empty"), error.getMessage());
    }

    @Test
    void theFirstStateOfARowIsKeptWhileNobodyRecords() throws Exception {
        db = new Fixture("SQLITE");
        SyncObserver observer = new SyncObserver();
        Object source = new Object();
        Fixture.JobModel model = new Fixture.JobModel();
        for (String before : new String[] {"A", "B"}) {
            observer.keepOrRecorder(source, Collections.singletonMap("Job|j1",
                    new SyncLog.Row(model, "j1", new Object[] {before}, false)));
        }
        Collection<SyncLog.Row> rows = observer.take(source);
        assertEquals(1, rows.size());
        assertEquals("A", rows.iterator().next().before[0]);
        observer.keep(source, rows);
        assertEquals(1, observer.take(source).size());
        assertTrue(observer.take(source).isEmpty());
    }

    /// An application may keep the same entities in a second database.
    @Test
    void anotherDatabaseIsNotRecorded(@org.junit.jupiter.api.io.TempDir java.nio.file.Path folder) throws Exception {
        open("SQLITE");
        com.codename1.backend.DataSource second = com.codename1.backend.DataSource.open(
                folder.resolve("second.db").toString(), 2);
        try {
            com.codename1.backend.orm.EntityManager entities = com.codename1.backend.orm.EntityManager.open(second);
            Session s = entities.openSession();
            s.createTables();
            write(s, job("j9", "Elsewhere", "ann"));
            assertTrue(keys(send("ann", null)).isEmpty());
            // With a server of its own it is, and the first goes on.
            SyncServer other = SyncServer.open(entities, new Fixture.Rules());
            office(session -> session.persist(job("j1", "Here", "ann")));
            assertEquals(Arrays.asList("+j1"), keys(send("ann", null)));
            assertEquals(Arrays.asList("+j9"), keys(other.sync("ann", Collections.<String, Object>emptyMap())));
        } finally {
            second.close();
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"SQLITE", "POSTGRES", "MYSQL", "SQLSERVER", "ORACLE"})
    void nothingIsLeftOfAUserWhoIsForgotten(String engine) throws Exception {
        open(engine);
        office(s -> s.persist(job("j1", "One", "ann")));
        Object known = send("ann", null).get("scopes");
        assertEquals("ok:null", outcome("ann", op("Job", "j1", SyncServerTest.map("status", "open"),
                SyncServerTest.map("status", "done"))));
        office(s -> s.remove(s.find(Job.class, "j1")));
        assertEquals(1, count(SyncLog.APPLIED, "who", "ann"));
        SyncServer.forgetUser(db.entities, "ann");
        // Only that this one is to be forgotten is left.
        assertEquals(1, count(SyncLog.APPLIED, "who", "ann"));
        // One that was under way ends, and is forgotten as well, but not before
        // the last of them can have ended.
        assertEquals("ok:null", outcome("ann", op("Job", "j1", SyncServerTest.map("title", "One"),
                SyncServerTest.map("title", "Late"))));
        server.prune(1000 * 60);
        assertEquals(2, count(SyncLog.APPLIED, "who", "ann"));
        office(s -> ((com.codename1.impl.orm.SessionImpl) s).sqlAccess().execute("UPDATE " + SyncLog.APPLIED
                + " SET applied = applied - 700000", new Object[0]));
        assertEquals("ok:null", outcome("ann", op("Job", "j1", SyncServerTest.map("title", "Late"),
                SyncServerTest.map("title", "Somebody new"))));
        server.prune(1000 * 60);
        assertEquals(1, count(SyncLog.APPLIED, "who", "ann"));
        assertEquals(1, count(SyncLog.SCOPES, "scope", "tech/ann"));
        server.prune(-1000);
        assertEquals(0, count(SyncLog.SCOPES, "scope", "tech/ann"));
        assertEquals(0, count(SyncLog.CHANGES, "scope", "tech/ann"));
        // A device that knew the scope reads it from the start again.
        office(s -> s.persist(job("j2", "Two", "ann")));
        // One that knows a later number than there is had it from another history.
        for (Object cursor : new Object[] {known, SyncServerTest.map("tech/ann",
                SyncServerTest.map("seq", String.valueOf(Long.MAX_VALUE), "from", String.valueOf(Long.MAX_VALUE)))}) {
            Map<?, ?> answer = send("ann", cursor);
            assertEquals(Arrays.asList("+j2"), keys(answer));
            assertEquals("1", ((Map<?, ?>) ((Map<?, ?>) answer.get("scopes")).get("tech/ann")).get("reset"));
        }
        assertFalse(server.isPruneDue(1000 * 60));
        assertFalse(server.isPruneDue(1000 * 60));
        assertTrue(server.isPruneDue(-1000));
    }

    private int count(String table, String column, String value) throws Exception {
        Session s = db.entities.openSession();
        try {
            com.codename1.impl.orm.SqlAccess sql = ((com.codename1.impl.orm.SessionImpl) s).sqlAccess();
            return ((Number) sql.query("SELECT COUNT(*) FROM " + sql.quote(table) + " WHERE " + sql.quote(column)
                    + " = ?", new Object[] {value}, new int[] {com.codename1.impl.orm.Attribute.BIGINT})
                    .get(0)[0]).intValue();
        } finally {
            s.close();
        }
    }

    /// A user who makes a row that gives them a scope may go on in it at once.
    @Test
    void aScopeGainedInATransactionCountsInIt() throws Exception {
        db = new Fixture("SQLITE");
        server = SyncServer.open(db.entities, new Fixture.Rules() {
            @Override
            public Collection<String> scopesFor(String user, Session session) {
                Collection<String> all = new ArrayList<String>(super.scopesFor(user, session));
                for (Job job : session.createQuery("SELECT j FROM " + Job.class.getName() + " j WHERE j.tech = :tech",
                        Job.class).setParameter("tech", user).list()) {
                    all.add("job/" + job.id);
                }
                return all;
            }
            @Override
            public Collection<String> scopesOf(Object row, Session session) {
                return row instanceof Check ? Arrays.asList("job/" + ((Check) row).job) : super.scopesOf(row, session);
            }
        });
        assertEquals("ok:null", outcome("ann",
                op("Job", "j1", null, SyncServerTest.map("title", "Mine", "tech", "ann")),
                op("Check", "c1", null, SyncServerTest.map("job", "j1"))));
        assertTrue(outcome("bob", op("Check", "c2", null, SyncServerTest.map("job", "j1"))).startsWith("refused"));
    }

    @Test
    void touchingNeedsADatabaseThatIsRecorded(@org.junit.jupiter.api.io.TempDir java.nio.file.Path folder)
            throws Exception {
        open("SQLITE");
        com.codename1.backend.DataSource second = com.codename1.backend.DataSource.open(
                folder.resolve("second.db").toString(), 2);
        try {
            com.codename1.backend.orm.EntityManager entities = com.codename1.backend.orm.EntityManager.open(second);
            assertThrows(IllegalStateException.class, () -> SyncServer.touchAll(entities, Job.class));
        } finally {
            second.close();
        }
    }

    /// A connection borrowed from the pool writes to the same database.
    @Test
    void aSessionOnABorrowedConnectionIsRecorded() throws Exception {
        open("SQLITE");
        db.pool.withConnection(connection -> {
            write(com.codename1.backend.orm.EntityManager.open(connection), job("j1", "One", "ann"));
            return null;
        });
        assertEquals(Arrays.asList("+j1"), keys(send("ann", null)));
    }

    /// The rules are asked while the transaction completes, and what they do can
    /// still end it.
    @Test
    void aRuleThatDoomsTheTransactionIsHeard() throws Exception {
        db = new Fixture("SQLITE");
        final boolean[] doom = {true};
        server = SyncServer.open(db.entities, new Fixture.Rules() {
            @Override
            public java.util.Collection<String> scopesOf(Object row, Session session) {
                if (doom[0]) {
                    Transactions.setRollbackOnly();
                }
                return super.scopesOf(row, session);
            }
        });
        Transactions.execute(() -> {
            office(s -> s.persist(job("j1", "One", "ann")));
            return null;
        });
        assertEquals(0, count("sync_job", "id", "j1"));
        doom[0] = false;
        assertEquals(Arrays.asList(), keys(send("ann", null)));
    }

    /// A pool of one around a connection of another pool is the same database.
    @Test
    void aWrappedConnectionStaysWithItsPool() throws Exception {
        open("SQLITE");
        com.codename1.backend.Database connection = db.pool.borrow();
        try {
            com.codename1.backend.DataSource wrapper = com.codename1.backend.DataSource.of(connection);
            com.codename1.backend.orm.EntityManager[] ways = {com.codename1.backend.orm.EntityManager.open(wrapper),
                com.codename1.backend.orm.EntityManager.open(connection)};
            for (int i = 0; i < 2; i++) {
                if (i == 1) {
                    wrapper.close();
                }
                write(ways[i], job("j" + i, "One", "ann"));
            }
        } finally {
            db.pool.release(connection);
        }
        assertEquals(Arrays.asList("+j0", "+j1"), keys(send("ann", null)));
    }

    /// A server that names another default keeps it, and one on a single
    /// connection is asked what it runs at.
    @ParameterizedTest
    @ValueSource(strings = {"MYSQL"})
    void theDefaultIsolationIsOnlyLoweredFromASnapshot(String engine) throws Exception {
        open(engine);
        String url = System.getenv("CN1_TX_" + engine);
        for (String level : new String[] {"SERIALIZABLE", "REPEATABLE READ", "READ UNCOMMITTED"}) {
            com.codename1.backend.DataSource pool = com.codename1.backend.DataSource.open(url, 2,
                    "SET SESSION TRANSACTION ISOLATION LEVEL " + level);
            try {
                SyncServer other = SyncServer.open(com.codename1.backend.orm.EntityManager.open(pool), rules);
                com.codename1.backend.Database connection = pool.borrow();
                try {
                    connection.beginTransaction();
                    String id = "iso-" + level.length();
                    String title = "SELECT title FROM sync_job WHERE id = '" + id + "'";
                    boolean before = connection.queryOne(title, null) == null;
                    if (!"SERIALIZABLE".equals(level)) {
                        java.util.concurrent.CountDownLatch written = new java.util.concurrent.CountDownLatch(1);
                        java.util.concurrent.CountDownLatch looked = new java.util.concurrent.CountDownLatch(1);
                        ExecutorService threads = Executors.newSingleThreadExecutor();
                        try {
                            Future<?> other2 = threads.submit(() -> {
                                office(s -> {
                                    s.persist(job(id, "One", "ann"));
                                    s.flush();
                                    written.countDown();
                                    assertTrue(looked.await(60, java.util.concurrent.TimeUnit.SECONDS));
                                });
                                return null;
                            });
                            assertTrue(written.await(60, java.util.concurrent.TimeUnit.SECONDS));
                            assertEquals(null, connection.queryOne(title, null), "read what may be undone");
                            looked.countDown();
                            other2.get(60, java.util.concurrent.TimeUnit.SECONDS);
                        } finally {
                            looked.countDown();
                            SyncServerTest.end(threads);
                        }
                        assertTrue(before);
                        assertNotNull(connection.queryOne(title, null), "read a snapshot");
                    } else {
                        // It locks what it reads, so nobody changes it meanwhile.
                        AssertionError waited = assertThrows(AssertionError.class, () -> elsewhere(s -> {
                            ((com.codename1.impl.orm.SessionImpl) s).sqlAccess().execute(
                                    "SET SESSION innodb_lock_wait_timeout = 1", new Object[0]);
                            s.persist(job(id, "One", "ann"));
                        }));
                        assertTrue(com.codename1.backend.ConcurrencyFailureException.isCauseOf(waited.getCause()),
                                waited.getMessage());
                    }
                    connection.rollbackTransaction();
                } finally {
                    pool.release(connection);
                }
                assertNotNull(other);
            } finally {
                pool.close();
            }
        }
        com.codename1.backend.Database single = com.codename1.backend.Database.open(url);
        try {
            com.codename1.backend.orm.EntityManager entities = com.codename1.backend.orm.EntityManager.open(single);
            Exception error = assertThrows(java.io.IOException.class, () -> SyncServer.open(entities, rules));
            assertTrue(error.getMessage().contains("REPEATABLE_READ"), error.getMessage());
            // The second pool around a connection leads to the first.
            com.codename1.backend.Database wrapped = com.codename1.backend.Database.open(url);
            try {
                com.codename1.backend.DataSource.of(wrapped);
                com.codename1.backend.orm.EntityManager second = com.codename1.backend.orm.EntityManager.open(
                        com.codename1.backend.DataSource.of(wrapped));
                SyncServer.open(second, rules);
                write(second, job("wrapped", "One", "ann"));
            } finally {
                wrapped.close();
            }
            single.execute("SET SESSION TRANSACTION ISOLATION LEVEL READ COMMITTED", null);
            SyncServer.open(entities, rules);
            write(entities, job("single", "One", "ann"));
        } finally {
            single.close();
        }
    }

    /// Telling the devices fails, which is no reason not to tell anybody else.
    @Test
    void anErrorWhileTellingDoesNotSkipTheApplicationsHooks() throws Exception {
        db = new Fixture("SQLITE");
        server = SyncServer.open(db.entities, new Fixture.Rules() {
            @Override
            public void changed(java.util.Collection<String> scopes) {
                throw new AssertionError("no push");
            }
        });
        final boolean[] told = new boolean[1];
        assertThrows(com.codename1.backend.TransactionException.class, () -> Transactions.execute(() -> {
            Transactions.registerSynchronization(new Transactions.Synchronization() {
                @Override
                public void afterCommit() {
                    told[0] = true;
                }
            });
            office(s -> s.persist(job("j1", "One", "ann")));
            return null;
        }));
        assertTrue(told[0]);
        assertEquals(1, count("sync_job", "id", "j1"));
    }

    /// A transaction that began before another one committed sees what it wrote,
    /// on every way to begin one.
    @ParameterizedTest
    @ValueSource(strings = {"POSTGRES", "MYSQL", "SQLSERVER", "ORACLE"})
    void everyTransactionOfThePoolReadsWhatIsCommitted(String engine) throws Exception {
        open(engine);
        office(s -> s.persist(job("j1", "One", "ann")));
        String title = "SELECT title FROM sync_job WHERE id = 'j1'";
        db.pool.inTransaction(connection -> {
            assertEquals("One", connection.queryOne(title, null).values().iterator().next());
            elsewhere(s -> s.find(Job.class, "j1").title = "Two");
            assertEquals("Two", connection.queryOne(title, null).values().iterator().next());
            return null;
        });
        db.entities.transaction(entities -> {
            assertEquals("Two", entities.database().queryOne(title, null).values().iterator().next());
            elsewhere(s -> s.find(Job.class, "j1").title = "Three");
            assertEquals("Three", entities.database().queryOne(title, null).values().iterator().next());
            return null;
        });
    }

    /// MySQL shows such a transaction rows where they were before others moved
    /// them, and lets it write all the same.
    @ParameterizedTest
    @ValueSource(strings = {"POSTGRES", "MYSQL"})
    void aSnapshotCannotWriteSyncedRowsWhereItWouldMislead(String engine) throws Exception {
        open(engine);
        com.codename1.backend.DataSource.Work write = connection -> {
            office(s -> s.persist(job("j1", "One", "ann")));
            return null;
        };
        if ("MYSQL".equals(engine)) {
            Exception refused = assertThrows(Exception.class, () -> db.pool.inTransaction(
                    com.codename1.backend.annotations.Isolation.REPEATABLE_READ, write));
            assertTrue(refused.getMessage().contains("REPEATABLE_READ"), refused.getMessage());
            assertEquals(0, count("sync_job", "id", "j1"));
            refused = assertThrows(Exception.class, () -> db.pool.inTransaction(
                    com.codename1.backend.annotations.Isolation.REPEATABLE_READ,
                    connection -> new SyncFiles(db.entities).store(new byte[] {1, 2, 3})));
            assertTrue(refused.getMessage().contains("REPEATABLE_READ"), refused.getMessage());
            db.pool.inTransaction(com.codename1.backend.annotations.Isolation.SERIALIZABLE, write);
        } else {
            db.pool.inTransaction(com.codename1.backend.annotations.Isolation.REPEATABLE_READ, write);
        }
        assertEquals(Arrays.asList("+j1"), keys(send("ann", null)));
    }

    /// It would record rows by what somebody may yet undo.
    @ParameterizedTest
    @ValueSource(strings = {"MYSQL", "SQLSERVER"})
    void aTransactionThatReadsUncommittedCannotWriteSyncedRows(String engine) throws Exception {
        open(engine);
        com.codename1.backend.DataSource.Work write = connection -> {
            office(s -> s.persist(job("j1", "One", "ann")));
            return null;
        };
        com.codename1.backend.annotations.Isolation level =
                com.codename1.backend.annotations.Isolation.READ_UNCOMMITTED;
        Exception refused = assertThrows(Exception.class, () -> db.pool.inTransaction(level, write));
        assertTrue(refused.getMessage().contains("READ_UNCOMMITTED"), refused.getMessage());
        assertEquals(0, count("sync_job", "id", "j1"));
        // Which is no reason not to read.
        db.pool.inTransaction(level, connection -> connection.queryOne("SELECT id FROM sync_job WHERE id = 'j1'", null));
        db.pool.inTransaction(com.codename1.backend.annotations.Isolation.READ_COMMITTED, write);
        assertEquals(Arrays.asList("+j1"), keys(send("ann", null)));
    }

    /// The pool can set that on its connections, and no transaction asks for it.
    @ParameterizedTest
    @ValueSource(strings = {"SQLSERVER"})
    void aPoolThatReadsUncommittedIsNoneForSync(String engine) throws Exception {
        open(engine);
        com.codename1.backend.DataSource pool = com.codename1.backend.DataSource.open(
                System.getenv("CN1_TX_" + engine), 1, "SET TRANSACTION ISOLATION LEVEL READ UNCOMMITTED");
        try {
            com.codename1.backend.orm.EntityManager entities = com.codename1.backend.orm.EntityManager.open(pool);
            Exception refused = assertThrows(java.io.IOException.class, () -> SyncServer.open(entities, rules));
            assertTrue(refused.getMessage().contains("READ_UNCOMMITTED"), refused.getMessage());
        } finally {
            pool.close();
        }
    }

    /// What a transaction did last to a row is what counts.
    @Test
    void aRowTouchedAndThenDeletedIsGone() throws Exception {
        open("SQLITE");
        office(s -> {
            s.persist(job("j1", "One", "ann"));
            s.persist(check("c1", "j1"));
        });
        Map<?, ?> first = send("ann", null);
        assertEquals(new TreeSet<String>(Arrays.asList("+c1", "+j1")), new TreeSet<String>(keys(first)));
        Transactions.execute(() -> {
            SyncServer.touchAll(db.entities, Job.class);
            office(s -> s.remove(s.find(Job.class, "j1")));
            return null;
        });
        // The checklist goes by what the job was before.
        assertEquals(new TreeSet<String>(Arrays.asList("-c1", "-j1")),
                new TreeSet<String>(keys(send("ann", first.get("scopes")))));
    }

    /// Changes the database never accepts, in any order, are not tried in all.
    @ParameterizedTest
    @ValueSource(strings = {"SQLITE", "POSTGRES", "MYSQL", "SQLSERVER", "ORACLE"})
    void tryingOtherOrdersHasAnEnd(String engine) throws Exception {
        final int[] asked = new int[1];
        db = new Fixture(engine);
        server = SyncServer.open(db.entities, new Fixture.Rules() {
            @Override
            public String refuse(SyncWrite write, Session session) {
                asked[0]++;
                return null;
            }
        });
        db.uniqueTitles();
        office(s -> s.persist(job("j0", "taken twice", "ann")));
        Object[] ops = new Object[400];
        for (int i = 0; i < ops.length; i++) {
            ops[i] = op("Job", "n" + i, null, SyncServerTest.map("tech", "ann", "title",
                    i < 200 ? "title " + i : "taken twice"));
        }
        assertTrue(outcome("ann", ops).startsWith("refused"));
        assertTrue(asked[0] < 11000, asked[0] + " changes were made");
        assertEquals(1, count(SyncLog.SCOPES, "scope", "tech/ann"));
        assertEquals(Arrays.asList("+j0"), keys(send("ann", null)));
    }

    /// A transaction can commit on both sides of the moment recording begins.
    @Test
    void aRowCommittedWhileRecordingBeginsIsRecorded() throws Exception {
        open("SQLITE");
        ((SyncObserver) Models.rowObserver()).serve(source(db.entities), null);
        SyncServer.prepare();
        final com.codename1.impl.orm.RowObserver real = Models.rowObserver();
        Models.observeRows(new com.codename1.impl.orm.RowObserver() {
            @Override
            public Object beforeCommit(com.codename1.impl.orm.SessionImpl session,
                    List<com.codename1.impl.orm.RowChange> changes) throws java.io.IOException {
                Object note = real.beforeCommit(session, changes);
                ((SyncObserver) real).take(((com.codename1.impl.orm.BackendSqlAccess) session.sqlAccess()).source());
                return note;
            }
            @Override
            public void committed(Object note) {
                Models.observeRows(real);
                try {
                    server = SyncServer.open(db.entities, rules);
                } catch (java.io.IOException error) {
                    throw new IllegalStateException(error);
                }
                real.committed(note);
            }
        });
        office(s -> s.persist(job("j1", "One", "ann")));
        assertEquals(Arrays.asList("+j1"), keys(send("ann", null)));
    }

    /// A field that kept the server's value is not one the device changes.
    @Test
    void rulesAreAskedAboutTheFieldsThatWillBeStored() throws Exception {
        final List<List<String>> asked = new ArrayList<List<String>>();
        db = new Fixture("SQLITE");
        server = SyncServer.open(db.entities, new Fixture.Rules() {
            @Override
            public String refuse(SyncWrite write, Session session) {
                asked.add(write.getChangedFields());
                return write.changesOnly("status") ? null : "no";
            }
        });
        office(s -> s.persist(job("j1", "Office", "ann")));
        assertEquals("ok:null", outcome("ann", op("Job", "j1", SyncServerTest.map("title", "Was", "status", "open"),
                SyncServerTest.map("title", "Mine", "status", "done"))));
        assertEquals(Arrays.asList(Arrays.asList("status")), asked);
    }

    /// What follows a change that could not be judged now may build on it.
    @Test
    void nothingIsAppliedAheadOfAChangeThatIsTriedAgain() throws Exception {
        open("SQLITE");
        office(s -> s.persist(job("j1", "One", "ann")));
        List<?> results = (List<?>) send("ann", null,
                tx("t1", op("Job", "j1", SyncServerTest.map("title", "One"), SyncServerTest.map("title", "busy"))),
                tx("t2", op("Job", "j2", null, SyncServerTest.map("title", "Two", "tech", "ann")))).get("results");
        assertEquals("retry", ((Map<?, ?>) results.get(0)).get("status"));
        assertEquals(1, results.size());
        office(s -> assertNull(s.find(Job.class, "j2")));
    }
}
