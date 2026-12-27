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
package com.codename1.orm.sync;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.codename1.impl.orm.Attribute;
import com.codename1.impl.orm.EntityModel;
import com.codename1.impl.orm.Models;
import com.codename1.impl.orm.sync.SyncJournal;
import com.codename1.io.JSONParser;
import com.codename1.junit.FormTest;
import com.codename1.junit.UITestBase;
import com.codename1.orm.EntityManager;
import com.codename1.orm.session.Session;
import com.codename1.testing.TestCodenameOneImplementation;
import com.codename1.testing.TestUtils;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;

/// When [EntitySync] sends, waits, tries again and tells the app. The server is
/// a script here; both halves together are the backend's SyncConvergenceTest.
class EntitySyncTest extends UITestBase {
    private static final String URL = "https://example.com/sync";

    static class Note {
        String id;
        String text;
    }

    static class NoteModel extends EntityModel<Note> {
        private final Attribute[] attrs = {
            new Attribute("id", "id", Attribute.TEXT, true, false, false, false),
            new Attribute("text", "text", Attribute.TEXT, false, false, true, false)
        };
        @Override
        public Class<Note> type() {
            return Note.class;
        }
        @Override
        public String table() {
            return "note";
        }
        @Override
        public String syncName() {
            return "Note";
        }
        @Override
        public Attribute[] attributes() {
            return attrs;
        }
        @Override
        public Note create() {
            return new Note();
        }
        @Override
        public Object get(Note n, int i) {
            return i == 0 ? n.id : n.text;
        }
        @Override
        public void set(Note n, int i, Object value) {
            if (i == 0) {
                n.id = (String) value;
            } else {
                n.text = (String) value;
            }
        }
    }

    interface Script {
        /// The reply, or a status code as a text of three digits.
        String answer(Map<String, Object> request);
    }

    private EntityManager entities;
    private EntitySync sync;
    private final List<Map<String, Object>> requests = Collections.synchronizedList(
            new ArrayList<Map<String, Object>>());
    private int read;

    private void open(final Script script) throws Exception {
        Models.register(new NoteModel());
        Models.observeRows(new SyncJournal());
        entities = EntityManager.open(new JdbcDatabase());
        Session session = entities.openSession();
        session.createTables();
        session.close();
        sync = EntitySync.open(entities, URL, "ann");
        sync.setPollInterval(0);
        read = 0;
        implementation.setNetworkMockHandler(new TestCodenameOneImplementation.NetworkMockHandler() {
            @Override
            public void handle(TestCodenameOneImplementation.TestConnection connection) {
                if (!URL.equals(connection.getUrl())) {
                    return;
                }
                try {
                    String all = new String(connection.getOutputData(), "UTF-8");
                    JSONParser parser = new JSONParser();
                    parser.setIncludeNullsInstance(true);
                    Map<String, Object> request = parser.parseJSON(new StringReader(all.substring(read)));
                    read = all.length();
                    requests.add(request);
                    String answer = script.answer(request);
                    if (answer.length() == 3) {
                        connection.respond(Integer.parseInt(answer), "no", new byte[0]);
                    } else {
                        connection.respond(200, "OK", answer.getBytes("UTF-8"));
                    }
                } catch (Exception error) {
                    connection.respond(599, String.valueOf(error), new byte[0]);
                }
            }
        });
    }

    @AfterEach
    void close() throws Exception {
        implementation.clearNetworkMocks();
        if (sync != null) {
            sync.stop();
        }
        Models.observeRows(null);
        Models.unregister(Note.class);
        if (entities != null) {
            entities.close();
        }
        requests.clear();
    }

    private void save(String id, String text) {
        Session s = entities.openSession();
        s.beginTransaction();
        Note note = s.find(Note.class, id);
        if (note == null) {
            note = new Note();
            note.id = id;
            note.text = text;
            s.persist(note);
        } else {
            note.text = text;
        }
        s.commitTransaction();
        s.close();
    }

    private String text(String id) {
        Session s = entities.openSession();
        Note note = s.find(Note.class, id);
        s.close();
        return note == null ? null : note.text;
    }

    private interface Condition {
        boolean met() throws Exception;
    }

    private static void await(String what, Condition condition) throws Exception {
        for (int i = 0; i < 800; i++) {
            if (condition.met()) {
                return;
            }
            TestUtils.waitFor(5);
        }
        assertTrue(condition.met(), what);
    }

    private static final String NOTHING = "\"scopes\":{\"s\":{\"seq\":\"0\",\"from\":\"0\"}},\"rows\":[]}";

    /// Accepts whatever is pushed.
    private static String accept(Map<String, Object> request) {
        StringBuilder results = new StringBuilder();
        for (Object item : (List<?>) request.get("push")) {
            results.append(results.length() == 0 ? "" : ",").append("{\"id\":\"")
                    .append(((Map<?, ?>) item).get("id")).append("\",\"status\":\"ok\",\"rows\":[]}");
        }
        return "{\"results\":[" + results + "]," + NOTHING;
    }

    @FormTest
    void anEditMadeOfflineGoesOutByItself() throws Exception {
        final boolean[] online = new boolean[1];
        open(new Script() {
            @Override
            public String answer(Map<String, Object> request) {
                return online[0] ? accept(request) : "503";
            }
        });
        sync.start();
        await("no first attempt", () -> !sync.isSyncing());
        assertEquals(503, sync.getErrorCode());
        assertNotNull(sync.getError());
        save("n1", "written in a basement");
        assertEquals(1, sync.getPendingCount());
        await("the edit was not tried", () -> requests.size() >= 2 && !sync.isSyncing());
        assertEquals(1, sync.getPendingCount());
        online[0] = true;
        await("never sent again", () -> sync.getPendingCount() == 0 && !sync.isSyncing());
        assertNull(sync.getError());
        assertNotNull(sync.getLastSync());
        assertEquals("written in a basement", text("n1"));
        Map<?, ?> op = (Map<?, ?>) ((List<?>) ((Map<?, ?>) ((List<?>) requests.get(requests.size() - 1)
                .get("push")).get(0)).get("ops")).get(0);
        assertNull(op.get("b"));
        assertEquals("written in a basement", ((Map<?, ?>) op.get("a")).get("text"));
    }

    @FormTest
    void aReplyWaitsForTheOpenTransaction() throws Exception {
        StringBuilder rows = new StringBuilder();
        for (int i = 0; i < 120; i++) {
            rows.append(i == 0 ? "" : ",").append("{\"e\":\"Note\",\"k\":\"r").append(i)
                    .append("\",\"s\":\"s\",\"r\":{\"id\":\"r").append(i).append("\",\"text\":null}}");
        }
        final String reply = "{\"results\":[],\"scopes\":{\"s\":{\"seq\":\"120\",\"from\":\"120\"}},\"rows\":["
                + rows + "]}";
        open(new Script() {
            @Override
            public String answer(Map<String, Object> request) {
                return ((List<?>) request.get("push")).isEmpty() && requests.size() == 1 ? reply : accept(request);
            }
        });
        final List<Class<?>> told = new ArrayList<Class<?>>();
        sync.addListener(new EntitySyncListener() {
            @Override
            public void rowsChanged(List<Class<?>> classes) {
                told.addAll(classes);
            }
            @Override
            public void statusChanged(EntitySync source) {
                assertEquals(sync, source);
            }
        });
        sync.start();
        Session s = entities.openSession();
        s.beginTransaction();
        await("no request", () -> !requests.isEmpty());
        TestUtils.waitFor(100);
        assertTrue(sync.isSyncing());
        assertTrue(told.isEmpty(), "rows were written into the app's transaction");
        Note note = new Note();
        note.id = "mine";
        note.text = "x";
        s.persist(note);
        s.commitTransaction();
        await("not applied", () -> !sync.isSyncing() && sync.getPendingCount() == 0);
        assertEquals(120L + 1, s.createQuery("SELECT COUNT(n) FROM " + Note.class.getName() + " n", Long.class)
                .first().longValue());
        s.close();
        assertTrue(told.size() > 1, "120 rows were written in one step");
        assertEquals(Note.class, told.get(0));
    }

    @FormTest
    void aRefusedEditIsSettledByTheUser() throws Exception {
        open(new Script() {
            @Override
            public String answer(Map<String, Object> request) {
                if (request.toString().contains("bad")) {
                    Object id = ((Map<?, ?>) ((List<?>) request.get("push")).get(0)).get("id");
                    return "{\"results\":[{\"id\":\"" + id + "\",\"status\":\"refused\",\"reason\":\"No.\"}],"
                            + NOTHING;
                }
                return accept(request);
            }
        });
        sync.start();
        save("n1", "bad");
        save("n2", "bad");
        await("not refused", () -> sync.getRefused().size() == 2 && !sync.isSyncing());
        RefusedEdit edit = sync.getRefused().get(0);
        assertEquals("No.", edit.getReason());
        assertEquals(1, edit.getRows().size());
        assertEquals("n1", edit.getRows().get(0).getIdentifier());
        assertEquals("bad", edit.getRows().get(0).getNewValue("text"));
        assertTrue(edit.getRows().get(0).isInsert());
        assertEquals("bad", text("n1"));

        save("n1", "good");
        sync.retry(edit);
        await("the repaired edit did not go", () -> sync.getRefused().size() == 1 && sync.getPendingCount() == 0
                && !sync.isSyncing());
        assertEquals("good", text("n1"));
        sync.discard(sync.getRefused().get(0));
        assertNull(text("n2"));
        assertTrue(sync.getRefused().isEmpty());
    }

    @FormTest
    void theCallerLearnsHowItWent() throws Exception {
        final String[] answer = {"401"};
        open(new Script() {
            @Override
            public String answer(Map<String, Object> request) {
                return answer[0] == null ? accept(request) : answer[0];
            }
        });
        final List<Boolean> done = new ArrayList<Boolean>();
        // Not started: once, as a background worker does it.
        sync.syncNow(done::add);
        await("not told", () -> done.size() == 1);
        assertFalse(done.get(0).booleanValue());
        assertEquals(401, sync.getErrorCode());
        // A page of a hotel's Wi-Fi is not a sync server.
        answer[0] = "{\"login\":\"please\"}";
        sync.syncNow(done::add);
        await("not told", () -> done.size() == 2);
        assertFalse(done.get(1).booleanValue());
        answer[0] = "<html>";
        sync.syncNow(done::add);
        await("not told", () -> done.size() == 3);
        assertFalse(done.get(2).booleanValue());
        answer[0] = null;
        sync.syncNow(done::add);
        sync.syncNow(done::add);
        await("not told", () -> done.size() == 5);
        assertTrue(done.get(3).booleanValue() && done.get(4).booleanValue());
        int sent = requests.size();
        save("n1", "x");
        TestUtils.waitFor(600);
        assertEquals(sent, requests.size(), "it was never started");
    }
}
