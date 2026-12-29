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
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.codename1.backend.Json;
import com.codename1.backend.sync.Fixture.Check;
import com.codename1.backend.sync.Fixture.Job;
import com.codename1.orm.session.Session;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/// The server half on its own: what it stores, merges, refuses and hands out.
/// SQLite always runs; the others when CN1_TX_[engine] holds a database URL.
class SyncServerTest {
    private Fixture db;
    private SyncServer server;

    private void open(String engine) throws Exception {
        db = new Fixture(engine);
        server = SyncServer.open(db.entities, new Fixture.Rules());
    }

    /// Before the pool they use is closed.
    static void end(ExecutorService threads) throws InterruptedException {
        threads.shutdownNow();
        assertTrue(threads.awaitTermination(30, TimeUnit.SECONDS), "a thread of the test is still at work");
    }

    @AfterEach
    void close() {
        if (db != null) {
            db.close();
        }
    }

    static Map<String, Object> map(Object... pairs) {
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        for (int i = 0; i < pairs.length; i += 2) {
            result.put((String) pairs[i], pairs[i + 1]);
        }
        return result;
    }

    private static Map<String, Object> op(String entity, String key, Object before, Object after) {
        return map("e", entity, "k", key, "b", before, "a", after);
    }

    /// Through JSON both ways, as a request goes.
    private Map<?, ?> send(String user, Object scopes, Object... transactions) throws Exception {
        Map<String, Object> request = map("scopes", scopes, "push", Arrays.asList(transactions));
        return (Map<?, ?>) Json.parse(Json.write(server.sync(user, (Map<?, ?>) Json.parse(Json.write(request)))));
    }

    private static Map<String, Object> tx(String id, Object... ops) {
        return map("id", id, "ops", Arrays.asList(ops));
    }

    private static Map<?, ?> first(Map<?, ?> answer, String list) {
        return (Map<?, ?>) ((List<?>) answer.get(list)).get(0);
    }

    private static List<String> keys(Map<?, ?> answer) {
        List<String> result = new ArrayList<String>();
        for (Object item : (List<?>) answer.get("rows")) {
            Map<?, ?> row = (Map<?, ?>) item;
            result.add((row.get("r") == null ? "-" : "+") + row.get("k"));
        }
        return result;
    }

    private void office(String id, String title, String status, String tech) throws java.io.IOException {
        db.write(s -> {
            Job job = s.find(Job.class, id);
            boolean fresh = job == null;
            if (fresh) {
                job = new Job();
                job.id = id;
            }
            job.title = title;
            job.status = status;
            job.tech = tech;
            if (fresh) {
                s.persist(job);
            }
        });
    }

    private Job job(String id) {
        Session s = db.entities.openSession();
        try {
            return s.find(Job.class, id);
        } finally {
            s.close();
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"SQLITE", "POSTGRES", "MYSQL", "SQLSERVER", "ORACLE"})
    void mergesFieldByField(String engine) throws Exception {
        open(engine);
        office("j1", "Boiler", "open", "ann");
        // Different fields: both stay. No version or column names on the wire.
        office("j1", "Boiler, 2nd floor", "open", "ann");
        Map<?, ?> answer = send("ann", null, tx("t1", op("Job", "j1", map("status", "open"),
                map("status", "done"))));
        assertEquals("ok", first(answer, "results").get("status"));
        assertNull(first(answer, "results").get("conflicts"));
        assertEquals("Boiler, 2nd floor", job("j1").title);
        assertEquals("done", job("j1").status);
        Map<?, ?> row = (Map<?, ?>) first(answer, "rows").get("r");
        assertEquals(new TreeSet<Object>(Arrays.asList("id", "title", "status", "tech", "used")),
                new TreeSet<Object>(row.keySet()));

        // The same field: the server's stays, and the device's is not lost.
        answer = send("ann", null, tx("t2", op("Job", "j1", map("status", "open"), map("status", "parts"))));
        Map<?, ?> result = first(answer, "results");
        assertEquals("ok", result.get("status"));
        Map<?, ?> conflict = first(result, "conflicts");
        assertEquals("parts", conflict.get("device"));
        assertEquals("done", conflict.get("server"));
        assertEquals("server", conflict.get("won"));
        assertEquals("done", job("j1").status);

        // Counters add up, whatever each side started from.
        send("ann", null, tx("t3", op("Job", "j1", map("used", "0"), map("used", "3"))));
        send("ann", null, tx("t4", op("Job", "j1", map("used", "0"), map("used", "2"))));
        assertEquals(5, job("j1").used);
    }

    @ParameterizedTest
    @ValueSource(strings = {"SQLITE", "POSTGRES", "MYSQL", "SQLSERVER", "ORACLE"})
    void appliesOnceAndWholly(String engine) throws Exception {
        open(engine);
        office("j1", "Boiler", "open", "ann");
        Map<String, Object> change = tx("t1", op("Job", "j1", map("used", "0"), map("used", "4")),
                op("Check", "c1", null, map("job", "j1", "done", "0")));
        Object once = first(send("ann", null, change), "results");
        assertEquals(once, first(send("ann", null, change), "results"), "the answer to a resend differs");
        assertEquals(4, job("j1").used);

        // The second half is refused, so the first is not stored either.
        Map<?, ?> refused = first(send("ann", null, tx("t2", op("Job", "j1", map("used", "4"), map("used", "9")),
                op("Job", "j1", map("tech", "ann"), map("tech", "bob")))), "results");
        assertEquals("refused", refused.get("status"));
        assertEquals("Only the office may do that.", refused.get("reason"));
        assertEquals(4, job("j1").used);

        // Somebody else's row, and an id somebody else used.
        Map<String, Object> strangers = tx("t3", op("Job", "j1", map("status", "open"), map("status", "x")));
        Object no = first(send("bob", null, strangers), "results");
        assertEquals("refused", ((Map<?, ?>) no).get("status"));
        assertEquals("refused", first(send("bob", null, change), "results").get("status"));
        assertEquals("refused", first(send("ann", null, tx("t5", op("Job", "j1", map("nope", "1"),
                map("nope", "2")))), "results").get("status"));
        assertEquals("open", job("j1").status);

        // A refusal is final for what was sent, also once the reason is gone: a copy
        // that arrives late is of a change the user may have given up.
        office("j1", "Boiler", "open", "bob");
        assertEquals(no, first(send("bob", null, strangers), "results"));
        assertEquals("open", job("j1").status);
        assertEquals("ok", first(send("bob", null, tx("t6", op("Job", "j1", map("status", "open"),
                map("status", "x")))), "results").get("status"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"SQLITE", "POSTGRES", "MYSQL", "SQLSERVER", "ORACLE"})
    void rowsFollowTheirScope(String engine) throws Exception {
        open(engine);
        office("j1", "Boiler", "open", "ann");
        Map<?, ?> answer = send("ann", null, tx("t1", op("Check", "c1", null, map("job", "j1", "done", "0"))));
        assertEquals(Arrays.asList("+j1", "+c1"), keys(answer));
        Object ann = answer.get("scopes");
        assertEquals(new ArrayList<String>(), keys(send("ann", ann)));

        // Given to bob: it leaves ann with its checklist, which nobody wrote.
        office("j1", "Boiler", "open", "bob");
        answer = send("ann", ann);
        assertEquals(new TreeSet<String>(Arrays.asList("-j1", "-c1")), new TreeSet<String>(keys(answer)));
        assertEquals(new TreeSet<String>(Arrays.asList("+j1", "+c1")),
                new TreeSet<String>(keys(send("bob", null))));

        // Ann edited it offline before she knew.
        Map<?, ?> late = first(send("ann", ann, tx("t2", op("Job", "j1", map("status", "open"),
                map("status", "done")))), "results");
        assertEquals("refused", late.get("status"));
        assertEquals("open", job("j1").status);
    }

    @ParameterizedTest
    @ValueSource(strings = {"SQLITE", "POSTGRES", "MYSQL", "SQLSERVER", "ORACLE"})
    void deletesMeetEdits(String engine) throws Exception {
        open(engine);
        office("j1", "Boiler", "open", "ann");
        office("j2", "Pump", "open", "ann");
        Object cursor = send("ann", null).get("scopes");
        db.write(s -> s.remove(s.find(Job.class, "j1")));
        Map<?, ?> answer = send("ann", cursor, tx("t1", op("Job", "j1", map("status", "open"),
                map("status", "done"))));
        Map<?, ?> conflict = first(first(answer, "results"), "conflicts");
        assertEquals("deleted", conflict.get("kind"));
        assertEquals("done", ((Map<?, ?>) conflict.get("row")).get("status"));
        assertEquals(Arrays.asList("-j1"), keys(answer));

        // The device deletes what the office changed: it stays.
        office("j2", "Pump", "urgent", "ann");
        answer = send("ann", cursor, tx("t2", op("Job", "j2", map("status", "open"), null)));
        assertEquals("changed", first(first(answer, "results"), "conflicts").get("kind"));
        assertEquals("urgent", job("j2").status);
        // Deleting what it saw works.
        answer = send("ann", cursor, tx("t3", op("Job", "j2", map("status", "urgent"), null)));
        assertNull(first(answer, "results").get("conflicts"));
        assertNull(job("j2"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"SQLITE", "POSTGRES", "MYSQL", "SQLSERVER", "ORACLE"})
    void pagesAndStartsOverAfterPruning(String engine) throws Exception {
        open(engine);
        for (int i = 0; i < 7; i++) {
            office("j" + i, "Job", "open", "ann");
        }
        Object old = send("ann", null).get("scopes");
        List<String> seen = new ArrayList<String>();
        Object cursor = null;
        Map<?, ?> answer;
        int pages = 0;
        do {
            answer = (Map<?, ?>) Json.parse(Json.write(server.sync("ann", map("scopes", cursor, "limit", "3"))));
            seen.addAll(keys(answer));
            cursor = answer.get("scopes");
            pages++;
        } while (answer.get("more") != null);
        assertEquals(3, pages);
        assertEquals(7, new TreeSet<String>(seen).size());

        office("j0", "Job", "open", "bob");
        office("j1", "Job", "changed", "ann");
        Thread.sleep(5);
        server.prune(0);
        answer = send("ann", old);
        Map<?, ?> scope = (Map<?, ?>) ((Map<?, ?>) answer.get("scopes")).get("tech/ann");
        assertEquals("1", scope.get("reset"));
        assertEquals(6, keys(answer).size());
        assertFalse(keys(answer).contains("+j0"));
        answer = send("ann", answer.get("scopes"));
        assertNull(((Map<?, ?>) ((Map<?, ?>) answer.get("scopes")).get("tech/ann")).get("reset"));
        assertTrue(keys(answer).isEmpty());
        // A device that starts now is not sent round again either.
        Object fresh = send("ann", null).get("scopes");
        assertTrue(keys(send("ann", fresh)).isEmpty());
    }

    /// The log is cleaned while a device is between two pages of it.
    @ParameterizedTest
    @ValueSource(strings = {"SQLITE", "POSTGRES", "MYSQL", "SQLSERVER", "ORACLE"})
    void pruningBetweenTwoPagesLosesNothing(String engine) throws Exception {
        open(engine);
        for (int i = 0; i < 7; i++) {
            office("j" + i, "Job", "open", "ann");
        }
        Map<?, ?> answer = (Map<?, ?>) Json.parse(Json.write(server.sync("ann", map("limit", "3"))));
        assertNotNull(answer.get("more"));
        Set<String> here = new TreeSet<String>();
        apply(answer, here);
        // One that was read goes, and one that was not changes.
        String gone = here.iterator().next();
        office(gone, "Job", "open", "bob");
        office("j6", "Changed", "open", "ann");
        Thread.sleep(5);
        server.prune(0);
        int pages = 0;
        boolean again = false;
        do {
            answer = (Map<?, ?>) Json.parse(Json.write(server.sync("ann", map("scopes", answer.get("scopes"),
                    "limit", "3"))));
            Map<?, ?> scope = (Map<?, ?>) ((Map<?, ?>) answer.get("scopes")).get("tech/ann");
            if (scope.get("reset") != null) {
                // What the device then does not find again it removes.
                again = true;
                here.clear();
            }
            apply(answer, here);
            assertTrue(++pages < 10, "it never ends");
        } while (answer.get("more") != null);
        Set<String> expected = new TreeSet<String>(Arrays.asList("j0", "j1", "j2", "j3", "j4", "j5", "j6"));
        expected.remove(gone);
        assertEquals(expected, here, "started over: " + again);
    }

    /// Cursors that let somebody in when the server looks for one, which is after it
    /// read how far the scope goes and before it reads the page.
    private Map<String, Object> letting(Object cursors, java.util.concurrent.Callable<Object> in) {
        final boolean[] was = new boolean[1];
        return new LinkedHashMap<String, Object>(cursors == null ? map() : typed(cursors)) {
            @Override
            public Object get(Object scope) {
                if (!was[0]) {
                    was[0] = true;
                    try {
                        in.call();
                    } catch (Exception error) {
                        throw new IllegalStateException(error);
                    }
                }
                return super.get(scope);
            }
        };
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> typed(Object map) {
        return (Map<String, Object>) map;
    }

    /// The log is cleaned while a page of it is read, and what goes is not in the
    /// page: the device has to be told to start over, or it keeps the row.
    @ParameterizedTest
    @ValueSource(strings = {"SQLITE", "POSTGRES", "MYSQL", "SQLSERVER", "ORACLE"})
    void pruningWithinAPageLosesNothing(String engine) throws Exception {
        open(engine);
        for (int i = 0; i < 3; i++) {
            office("j" + i, "Job", "open", "ann");
        }
        Object cursor = send("ann", null).get("scopes");
        office("j0", "Job", "open", "bob");
        office("j1", "Changed", "open", "ann");
        Thread.sleep(5);
        Map<String, Object> scopes = letting(cursor, () -> {
            server.prune(0);
            return null;
        });
        Map<?, ?> answer = (Map<?, ?>) Json.parse(Json.write(server.sync("ann", map("scopes", scopes))));
        assertEquals("1", ((Map<?, ?>) ((Map<?, ?>) answer.get("scopes")).get("tech/ann")).get("reset"));
        assertEquals(new TreeSet<String>(Arrays.asList("+j1", "+j2")), new TreeSet<String>(keys(answer)));
    }

    /// A row becomes somebody else's between its entry in the log and the row.
    @ParameterizedTest
    @ValueSource(strings = {"SQLITE", "POSTGRES", "MYSQL", "SQLSERVER", "ORACLE"})
    void aRowThatMovesWithinAPageIsNotShown(String engine) throws Exception {
        open(engine);
        office("j1", "Boiler", "open", "ann");
        final boolean[] armed = new boolean[1];
        com.codename1.impl.orm.Models.register(new Fixture.JobModel() {
            @Override
            public String syncName() {
                // Asked for once the page is there, to find the row of an entry.
                if (armed[0]) {
                    armed[0] = false;
                    try {
                        office("j1", "Secret", "open", "bob");
                    } catch (java.io.IOException error) {
                        throw new IllegalStateException(error);
                    }
                }
                return super.syncName();
            }
        });
        Map<String, Object> scopes = letting(null, () -> {
            armed[0] = true;
            return null;
        });
        String text = Json.write(server.sync("ann", map("scopes", scopes)));
        assertFalse(armed[0], "nobody came in between");
        assertFalse(text.contains("Secret"), text);
        assertEquals(Arrays.asList("-j1"), keys(send("ann", ((Map<?, ?>) Json.parse(text)).get("scopes"))));
    }

    private static void apply(Map<?, ?> answer, Set<String> here) {
        for (String key : keys(answer)) {
            if (key.charAt(0) == '+') {
                here.add(key.substring(1));
            } else {
                here.remove(key.substring(1));
            }
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"SQLITE", "POSTGRES", "MYSQL", "SQLSERVER", "ORACLE"})
    void rowsFromBeforeSyncAreIndexed(String engine) throws Exception {
        db = new Fixture(engine);
        office("j1", "Old", "open", "ann");
        server = SyncServer.open(db.entities, new Fixture.Rules());
        assertEquals(Arrays.asList("+j1"), keys(send("ann", null)));
        // Opening again finds its tables and does not log everything anew.
        Object cursor = send("ann", null).get("scopes");
        server = SyncServer.open(db.entities, new Fixture.Rules());
        assertTrue(keys(send("ann", cursor)).isEmpty());
        SyncServer.touchAll(db.entities, Job.class);
        assertEquals(Arrays.asList("+j1"), keys(send("ann", cursor)));
    }

    /// Writers of one scope race while a reader follows the log. Nothing may be
    /// passed by, which is what a number taken before the commit would cause.
    @ParameterizedTest
    @ValueSource(strings = {"SQLITE", "POSTGRES", "MYSQL", "SQLSERVER", "ORACLE"})
    void aReaderMissesNothingWhileOthersWrite(String engine) throws Exception {
        open(engine);
        office("shared", "Shared", "open", "ann");
        final int writers = 3;
        final int each = 25;
        ExecutorService threads = Executors.newFixedThreadPool(writers);
        List<Future<Integer>> results = new ArrayList<Future<Integer>>();
        for (int w = 0; w < writers; w++) {
            final int me = w;
            results.add(threads.submit(new Callable<Integer>() {
                @Override
                public Integer call() throws Exception {
                    int applied = 0;
                    for (int i = 0; i < each; i++) {
                        String id = "w" + me + "-" + i;
                        Map<String, Object> change = tx(id,
                                op("Job", id, null, map("title", "t", "status", "open", "tech", "ann", "used", "0")),
                                op("Job", "shared", map("used", "0"), map("used", "1")));
                        for (int attempt = 0; attempt < 50; attempt++) {
                            Object status = first(send("ann", null, change), "results").get("status");
                            if ("ok".equals(status)) {
                                applied++;
                                break;
                            }
                            assertEquals("retry", status);
                        }
                    }
                    return applied;
                }
            }));
        }
        TreeSet<String> seen = new TreeSet<String>();
        Object cursor = null;
        boolean last = false;
        try {
            while (true) {
                Map<?, ?> answer = send("ann", cursor);
                cursor = answer.get("scopes");
                seen.addAll(keys(answer));
                if (last) {
                    break;
                }
                last = true;
                for (Future<Integer> result : results) {
                    last &= result.isDone();
                }
            }
        } finally {
            end(threads);
        }
        for (Future<Integer> result : results) {
            assertEquals(each, result.get().intValue());
        }
        assertEquals(writers * each + 1, seen.size());
        assertEquals(writers * each, job("shared").used);
    }

    /// What waits for a refused change is waited for as well.
    @ParameterizedTest
    @ValueSource(strings = {"SQLITE"})
    void whatIsBuiltOnAWaitingChangeWaitsToo(String engine) throws Exception {
        open(engine);
        for (String id : new String[] {"a", "b", "c"}) {
            office(id, id, "open", "ann");
        }
        Map<?, ?> answer = send("ann", null,
                tx("t1", op("Job", "a", map("tech", "ann"), map("tech", "bob"))),
                tx("t2", op("Job", "a", map("status", "open"), map("status", "x")),
                        op("Job", "b", map("status", "open"), map("status", "x"))),
                tx("t3", op("Job", "b", map("status", "x"), map("status", "y"))),
                tx("t4", op("Job", "c", map("status", "open"), map("status", "z"))));
        List<Object> outcomes = new ArrayList<Object>();
        for (Object result : (List<?>) answer.get("results")) {
            outcomes.add(((Map<?, ?>) result).get("status"));
        }
        assertEquals(Arrays.<Object>asList("refused", "waits", "waits", "ok"), outcomes);
        assertEquals("open", job("b").status);
        assertEquals("z", job("c").status);
    }

    @ParameterizedTest
    @ValueSource(strings = {"SQLITE"})
    void namesThatCannotBeUsedAreRefused(String engine) throws Exception {
        open(engine);
        office("j1", "Boiler", "open", "ann");
        StringBuilder text = new StringBuilder();
        while (text.length() < SyncLog.MAX_NAME) {
            text.append('x');
        }
        String longest = text.toString();
        for (Object id : new Object[] {null, "", longest + "x", SyncLog.OWN + "x"}) {
            assertEquals("refused", first(send("ann", null, map("id", id, "ops", Arrays.asList(
                    op("Job", "n", null, map("title", "t", "tech", "ann"))))), "results").get("status"));
        }
        for (String key : new String[] {null, "", longest + "x"}) {
            assertEquals("The item has no usable identifier.", first(send("ann", null, tx("k" + (key == null ? -1 : key.length()),
                    op("Job", key, null, map("title", "t", "tech", "ann")))), "results").get("reason"));
        }
        assertEquals("ok", first(send("ann", null, tx(longest, op("Job", longest, null,
                map("title", "t", "tech", "ann")))), "results").get("status"));
        assertEquals("The identifier of an item cannot change.", first(send("ann", null, tx("id",
                op("Job", "j1", map("id", "j1"), map("id", "j2")))), "results").get("reason"));
        assertEquals("Boiler", job("j1").title);
    }
}
