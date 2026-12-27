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
        boolean everything;
        String losing;

        @Override
        public void changed(Collection<String> scopes) {
            Session s = db.entities.openSession();
            Job job = db.pool == null ? null : s.find(Job.class, "j1");
            s.close();
            told.add(new TreeSet<String>(scopes) + " " + (job == null ? "-" : job.title));
        }

        @Override
        public Collection<String> scopesFor(String user, Session session) {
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
            if (write.getAfter() instanceof Job && "explode".equals(((Job) write.getAfter()).title)) {
                throw new IllegalStateException("a rule with a bug");
            }
            if (write.getAfter() instanceof Job && "bad".equals(((Job) write.getAfter()).title)) {
                return "Not that title.";
            }
            return super.refuse(write, session);
        }

        @Override
        public boolean deviceWins(SyncWrite write, String field, boolean byDefault) {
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
            threads.shutdown();
        }
        List<String> bob = keys(send("bob", null));
        List<String> ann = keys(send("ann", null));
        for (int i = 0; i < 15; i++) {
            assertTrue(bob.contains("+line-job" + i), "line " + i + " did not follow its job: " + bob);
            assertFalse(ann.contains("+line-job" + i), "line " + i + " stayed behind");
        }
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
        server = SyncServer.open(db.entities, rules);
        assertEquals(new TreeSet<String>(Arrays.asList("+before", "+between", "+early")),
                new TreeSet<String>(keys(send("ann", null))));
        // A session from before the start reports as well.
        old.beginTransaction();
        old.persist(job("old", "Old", "ann"));
        old.commitTransaction();
        old.close();
        assertTrue(keys(send("ann", null)).contains("+old"));
    }

    @Test
    void touchingRowsTellsWhoReadsThem() throws Exception {
        open("SQLITE");
        office(s -> s.persist(job("j1", "One", "ann")));
        rules.told.clear();
        server.touchAll(Job.class);
        assertEquals(Arrays.asList("[tech/ann] One"), rules.told);
        rules.told.clear();
        Transactions.execute(() -> {
            server.touchAll(Job.class);
            assertTrue(rules.told.isEmpty());
            return null;
        });
        assertEquals(1, rules.told.size());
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
            assertTrue(outcome("ann", op).startsWith("refused:"), String.valueOf(op));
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
    @Test
    void aUniqueValueMayPassFromRowToRow() throws Exception {
        open("SQLITE");
        db.pool.inTransaction(database -> {
            database.execute("CREATE UNIQUE INDEX one_title ON sync_job (title)", null);
            return null;
        });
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
}
