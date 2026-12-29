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

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.codename1.impl.orm.Attribute;
import com.codename1.impl.orm.EntityModel;
import com.codename1.impl.orm.Models;
import com.codename1.impl.orm.sync.SyncJournal;
import com.codename1.io.JSONParser;
import java.io.IOException;
import com.codename1.ui.events.ActionListener;
import com.codename1.io.NetworkManager;
import com.codename1.io.NetworkEvent;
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
import org.junit.jupiter.api.BeforeEach;

/// When [EntitySync] sends, waits, tries again and tells the app. The server is
/// a script here; both halves together are the backend's SyncConvergenceTest.
class EntitySyncTest extends UITestBase {
    private static final String URL = "https://example.com/sync";

    static class Note {
        String id;
        String text;
        String photo;
    }

    /// Whether the entity's own code fails. A model made meanwhile has a text that
    /// is never null, which a new object is asked for when none was sent.
    private static boolean broken;

    static class NoteModel extends EntityModel<Note> {
        private final Attribute[] attrs = {
            new Attribute("id", "id", Attribute.TEXT, true, false, false, false),
            new Attribute("text", "text", Attribute.TEXT, false, false, !broken, false),
            new Attribute("photo", "photo", Attribute.TEXT, false, false, true, false)
        };
        @Override
        public boolean syncFile(int index) {
            return index == 2;
        }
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
            if (broken) {
                throw new IllegalStateException("The constructor failed");
            }
            return new Note();
        }
        @Override
        public Object get(Note n, int i) {
            return i == 0 ? n.id : i == 1 ? n.text : n.photo;
        }
        @Override
        public void set(Note n, int i, Object value) {
            if (i == 0) {
                n.id = (String) value;
            } else if (i == 1) {
                n.text = (String) value;
            } else {
                n.photo = (String) value;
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
                if (connection.getUrl().startsWith(URL + "/file?")) {
                    file(connection);
                    return;
                }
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
                    sentRows += request.get("push");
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

    /// The first digits of the SHA-256 of "ann".
    private static final String MARK = "49915e0d7d4b402e";

    /// The files of the server: what it has of each, and what it answers instead.
    private final Map<String, byte[]> files = new java.util.concurrent.ConcurrentHashMap<String, byte[]>();
    private final List<String> askedFiles = java.util.Collections.synchronizedList(new ArrayList<String>());
    private volatile int fileStatus = 200;
    /// The one it is about, or null for every file.
    private volatile String fileFails;
    /// What the server says with it, and how it calls that.
    private volatile String fileWords = "";
    private volatile String fileType;
    private int fileRequests;
    private volatile boolean keepsFiles = true;
    /// Whether the connection ends before the answer to an upload.
    private volatile boolean losesFiles;
    /// Runs when a file request arrives, on the network thread.
    private volatile Runnable onFile;
    /// Whether the sync said it was under way while a file was.
    private volatile boolean syncingFiles;
    /// The edits that arrived, as text, and the files that came before theirs.
    private volatile String sentRows = "";
    private int tooEarly;
    /// An address that names a file or a user, which ends up in logs.
    private volatile String wrongAddress;

    private void file(TestCodenameOneImplementation.TestConnection connection) {
        fileRequests++;
        if (onFile != null) {
            onFile.run();
        }
        syncingFiles = sync.isSyncing();
        byte[] sent = connection.getOutputData();
        String ref = connection.getHeaders().get("X-Sync-File");
        String user = connection.getHeaders().get("X-Sync-User");
        // Told by close(): an error thrown here would end the network thread.
        if (ref == null || connection.getUrl().contains(ref) || connection.getUrl().contains(MARK)) {
            wrongAddress = connection.getUrl() + " for " + ref;
            connection.respond(400, "no", new byte[0]);
            return;
        }
        // The next request to this address would add to it.
        connection.clearRequest();
        if (fileType != null) {
            connection.setHeader("Content-Type", fileType);
        }
        askedFiles.add(ref);
        if (fileStatus != 200 && (fileFails == null || ref.equals(fileFails))) {
            connection.respond(fileStatus, "no", fileWords.getBytes());
            return;
        }
        String query = connection.getUrl().substring((URL + "/file?").length());
        if (!MARK.equals(user)) {
            // As the real one does for a file of somebody else.
            connection.respond(409, "no", new byte[0]);
            return;
        }
        if (losesFiles && sent != null && sent.length > 0) {
            connection.respond(200, "OK", new byte[0]);
            connection.failReading(new IOException("lost"));
            return;
        }
        int at = Integer.parseInt(query.substring(query.lastIndexOf('=') + 1));
        byte[] there = files.containsKey(ref) ? files.get(ref) : new byte[0];
        if (sent == null || sent.length == 0) {
            if (at >= there.length) {
                connection.respond(404, "no", "No such file".getBytes());
            } else {
                connection.respond(200, "OK", java.util.Arrays.copyOfRange(there, at, Math.min(there.length, at + 100000)));
            }
            return;
        }
        if (!sentRows.contains(ref)) {
            // The real one takes a file only for a row that refers to it.
            tooEarly++;
            connection.respond(404, "no", "No row of yours refers to this file".getBytes());
            return;
        }
        if (at == there.length) {
            byte[] now = java.util.Arrays.copyOf(there, at + sent.length);
            System.arraycopy(sent, 0, now, at, sent.length);
            if (keepsFiles) {
                files.put(ref, now);
            }
            there = keepsFiles ? now : there;
        }
        connection.respond(200, "OK", String.valueOf(there.length).getBytes());
    }

    private static byte[] photo(int seed, int size) {
        byte[] result = new byte[size];
        new java.util.Random(seed).nextBytes(result);
        return result;
    }

    private void attach(String id, String ref) {
        Session s = entities.openSession();
        s.beginTransaction();
        s.find(Note.class, id).photo = ref;
        s.commitTransaction();
        s.close();
    }

    @FormTest
    void aPhotoGoesOutAfterItsRow() throws Exception {
        open(new Script() {
            @Override
            public String answer(Map<String, Object> request) {
                return accept(request);
            }
        });
        fileStatus = 503;
        byte[] content = photo(1, 300000);
        String ref = sync.files().add(content);
        save("n1", "x");
        attach("n1", ref);
        final List<Boolean> done = new ArrayList<Boolean>();
        sync.syncNow(done::add);
        await("not told", () -> done.size() == 1);
        assertFalse(done.get(0).booleanValue(), "the photo is still here");
        assertEquals(503, sync.getErrorCode());
        assertNotNull(sync.getError());
        assertEquals(0, sync.getPendingCount());
        assertEquals(1, sync.files().getPendingCount());
        fileStatus = 200;
        sync.syncNow(done::add);
        await("not told", () -> done.size() == 2);
        assertTrue(done.get(1).booleanValue());
        assertTrue(syncingFiles);
        assertFalse(sync.isSyncing());
        assertTrue(sync.files().getRefused().isEmpty());
        assertEquals(0, sync.files().getPendingCount());
        org.junit.jupiter.api.Assertions.assertArrayEquals(content, files.get(ref));

        fileStatus = 413;
        String large = sync.files().add(photo(2, 10));
        attach("n1", large);
        sync.syncNow(done::add);
        await("not told", () -> done.size() == 3);
        assertTrue(sync.files().getRefusal(large).contains("413"));
        assertEquals(java.util.Collections.singletonList(large), sync.files().getRefused());
        assertEquals(0, sync.files().getPendingCount());
        fileWords = "The file is larger than this server takes";
        fileType = "text/plain; charset=utf-8";
        sync.files().retry(large);
        sync.syncNow(done::add);
        await("not told", () -> done.size() == 4);
        assertEquals(fileWords, sync.files().getRefusal(large));
        assertNull(sync.files().getRefusal(ref));
    }

    /// A screen reads a row and its photo together, and saves them together.
    @FormTest
    void filesAndCountsWorkInsideATransaction() throws Exception {
        open(new Script() {
            @Override
            public String answer(Map<String, Object> request) {
                return accept(request);
            }
        });
        save("n1", "before");
        Session s = entities.openSession();
        s.beginTransaction();
        String kept = sync.files().add(new byte[] {1, 2, 3});
        assertArrayEquals(new byte[] {1, 2, 3}, sync.files().read(kept));
        assertEquals(1, sync.getPendingCount());
        assertTrue(sync.getRefused().isEmpty());
        assertTrue(sync.getConflicts().isEmpty());
        s.commitTransaction();
        s.beginTransaction();
        String lost = sync.files().add(new byte[] {4, 5});
        s.rollbackTransaction();
        s.close();
        assertTrue(sync.files().isHere(kept));
        assertFalse(sync.files().isHere(lost));
    }

    @FormTest
    void aPhotoOfAnotherDeviceIsFetched() throws Exception {
        byte[] content = photo(3, 250000);
        final String ref = com.codename1.impl.orm.sync.SyncCodec.fileReference(content);
        final String missing = com.codename1.impl.orm.sync.SyncCodec.fileReference(photo(4, 10));
        open(new Script() {
            @Override
            public String answer(Map<String, Object> request) {
                return accept(request);
            }
        });
        files.put(ref, content);
        final List<byte[]> got = new ArrayList<byte[]>();
        sync.files().fetch(ref, got::add);
        sync.files().fetch(ref, got::add);
        sync.files().fetch(missing, got::add);
        sync.files().fetch("nonsense", got::add);
        await("not answered", () -> got.size() == 4);
        int full = 0;
        for (byte[] one : got) {
            full += java.util.Arrays.equals(content, one) ? 1 : one == null ? 0 : 100;
        }
        assertEquals(2, full);
        int asked = fileRequests;
        sync.files().fetch(ref, got::add);
        await("not answered", () -> got.size() == 5);
        assertEquals(asked, fileRequests, "it is here already");

        byte[] other = photo(5, 1000);
        final String ahead = com.codename1.impl.orm.sync.SyncCodec.fileReference(other);
        files.put(ahead, other);
        save("n1", "x");
        attach("n1", ahead);
        save("n2", "x");
        attach("n2", missing);
        sync.start();
        sync.files().setDownloadAll(true);
        await("not read ahead", () -> sync.files().isHere(ahead));
        await("never at rest", () -> !sync.isSyncing());
        assertFalse(sync.files().isHere(missing));
    }

    @AfterEach
    void close() throws Exception {
        boolean atRest = true;
        try {
            if (sync != null) {
                // The database has to be open until it is at rest.
                sync.stop();
                atRest = waitUntil(() -> !sync.isSyncing());
            }
        } finally {
            implementation.clearNetworkMocks();
            Models.observeRows(null);
            Models.unregister(Note.class);
            if (entities != null) {
                entities.close();
            }
        }
        int early = tooEarly;
        String wrong = wrongAddress;
        sync = null;
        entities = null;
        requests.clear();
        files.clear();
        fileStatus = 200;
        fileFails = null;
        fileWords = "";
        fileType = null;
        fileRequests = 0;
        askedFiles.clear();
        keepsFiles = true;
        losesFiles = false;
        onFile = null;
        syncingFiles = false;
        broken = false;
        sentRows = "";
        tooEarly = 0;
        wrongAddress = null;
        assertTrue(atRest, "still syncing");
        assertEquals(0, early, "a file was sent before its row");
        assertNull(wrong);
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

    /// When a wait gives up: before the five seconds of the whole test are over,
    /// which would not say what was waited for.
    private static long deadline;

    @BeforeEach
    void startTheClock() {
        deadline = System.currentTimeMillis() + 4500;
    }

    private static void await(String what, Condition condition) throws Exception {
        long end = deadline;
        while (System.currentTimeMillis() < end) {
            if (condition.met()) {
                return;
            }
            TestUtils.waitFor(5);
        }
        assertTrue(condition.met(), what);
    }

    private static final String NOTHING = "\"scopes\":{\"s\":{\"seq\":\"0\",\"from\":\"0\"}},\"rows\":[],\"end\":\"1\"}";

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

    /// A request that waited while somebody else signed in must not store the
    /// first user's edits as the second's, so each one says whose it is.
    @FormTest
    void aRequestNamesTheUserTheServerKnows() throws Exception {
        open(new Script() {
            @Override
            public String answer(Map<String, Object> request) {
                if (request.get("user") != null) {
                    return "409";
                }
                return "{\"user\":\"ann@example.com\"," + accept(request).substring(1);
            }
        });
        save("n1", "one");
        sync.syncNow();
        await("no first sync", () -> !sync.isSyncing() && sync.getPendingCount() == 0);
        assertFalse(requests.get(0).containsKey("user"));
        save("n1", "two");
        sync.syncNow();
        await("no second sync", () -> !sync.isSyncing() && sync.getErrorCode() != 0);
        assertEquals("ann@example.com", requests.get(requests.size() - 1).get("user"));
        assertEquals(409, sync.getErrorCode());
        assertEquals(1, sync.getPendingCount());
    }

    /// The first answer of all could be about whoever signed in after a stop.
    @FormTest
    void aFirstAnswerAfterAStopIsNotTaken() throws Exception {
        open(new Script() {
            @Override
            public String answer(Map<String, Object> request) {
                return "{\"user\":\"bob\"," + accept(request).substring(1);
            }
        });
        save("n1", "one");
        sync.start();
        sync.stop();
        await("still syncing", () -> !sync.isSyncing());
        assertEquals(1, sync.getPendingCount());
        sync.syncNow();
        await("no sync", () -> !sync.isSyncing() && sync.getPendingCount() == 0);
        assertFalse(requests.get(1).containsKey("user"));
    }

    /// With no connection at all the application's network error handler, which
    /// shows a dialog, hears nothing: being offline is how this is used.
    @FormTest
    void aLostConnectionIsNoErrorOfTheApplication() throws Exception {
        final List<NetworkEvent> alarms = Collections.synchronizedList(new ArrayList<NetworkEvent>());
        ActionListener<NetworkEvent> handler = alarms::add;
        open(new Script() {
            @Override
            public String answer(Map<String, Object> request) {
                return accept(request);
            }
        });
        implementation.setConnectionResponseProvider(url -> {
            throw EntitySyncTest.<RuntimeException>unchecked(new IOException("Connection refused"));
        });
        NetworkManager.getInstance().addErrorListener(handler);
        try {
            sync.start();
            await("the failure was not noticed", () -> !sync.isSyncing() && sync.getError() != null);
            assertEquals(0, sync.getErrorCode());
            save("n1", "written in a tunnel");
            assertEquals(1, sync.getPendingCount());
            implementation.setConnectionResponseProvider(null);
            await("never sent", () -> sync.getPendingCount() == 0 && !sync.isSyncing());
            assertNull(sync.getError());
        } finally {
            implementation.setConnectionResponseProvider(null);
            NetworkManager.getInstance().removeErrorListener(handler);
        }
        TestUtils.waitFor(50);
        assertTrue(alarms.isEmpty());
    }

    @SuppressWarnings("unchecked")
    private static <T extends Throwable> T unchecked(Throwable any) throws T {
        throw (T) any;
    }

    @FormTest
    void aReplyWaitsForTheOpenTransaction() throws Exception {
        StringBuilder rows = new StringBuilder();
        for (int i = 0; i < 120; i++) {
            rows.append(i == 0 ? "" : ",").append("{\"e\":\"Note\",\"k\":\"r").append(i)
                    .append("\",\"s\":\"s\",\"r\":{\"id\":\"r").append(i).append("\",\"text\":null}}");
        }
        final String reply = "{\"results\":[],\"scopes\":{\"s\":{\"seq\":\"120\",\"from\":\"120\"}},\"rows\":["
                + rows + "],\"end\":\"1\"}";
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
                if (request.toString().contains("wrong")) {
                    Object id = ((Map<?, ?>) ((List<?>) request.get("push")).get(0)).get("id");
                    return "{\"results\":[{\"id\":\"" + id + "\",\"status\":\"refused\",\"reason\":\"No.\"}],"
                            + NOTHING;
                }
                return accept(request);
            }
        });
        sync.start();
        save("n1", "wrong");
        save("n2", "wrong");
        await("not refused", () -> sync.getRefused().size() == 2 && !sync.isSyncing());
        RefusedEdit edit = sync.getRefused().get(0);
        assertEquals("No.", edit.getReason());
        assertEquals(1, edit.getRows().size());
        assertEquals("n1", edit.getRows().get(0).getIdentifier());
        assertEquals("wrong", edit.getRows().get(0).getNewValue("text"));
        assertTrue(edit.getRows().get(0).isInsert());
        assertEquals("wrong", text("n1"));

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

    /// Something in front of the server takes only small requests. The edits it
    /// lets through go, and the one it never will is the user's to settle.
    @FormTest
    void anEditNobodyTakesDoesNotHoldUpTheOthers() throws Exception {
        open(new Script() {
            @Override
            public String answer(Map<String, Object> request) {
                return ((List<?>) request.get("push")).size() > 1 || request.toString().contains("huge") ? "413"
                        : accept(request);
            }
        });
        save("n1", "one");
        save("n2", "huge");
        save("n3", "three");
        final List<Boolean> done = new ArrayList<Boolean>();
        sync.syncNow(done::add);
        await("not told", () -> done.size() == 1);
        assertTrue(done.get(0).booleanValue());
        assertEquals(0, sync.getPendingCount());
        assertEquals(1, sync.getRefused().size());
        assertEquals("n2", sync.getRefused().get(0).getRows().get(0).getIdentifier());
    }

    @FormTest
    void aListenerThatFailsDoesNotEndSyncingForGood() throws Exception {
        open(new Script() {
            @Override
            public String answer(Map<String, Object> request) {
                return requests.size() > 1 ? accept(request) : "{\"results\":[],\"scopes\":{\"s\":{\"seq\":\"1\","
                        + "\"from\":\"1\"}},\"rows\":[{\"e\":\"Note\",\"k\":\"r\",\"s\":\"s\",\"r\":{\"id\":\"r\","
                        + "\"text\":\"t\"}}],\"end\":\"1\"}";
            }
        });
        final int[] calls = new int[1];
        sync.addListener(new EntitySyncListener() {
            @Override
            public void rowsChanged(List<Class<?>> classes) {
                calls[0]++;
                throw new IllegalStateException("a screen that is gone");
            }
            @Override
            public void statusChanged(EntitySync source) {
                throw new IllegalStateException("a screen that is gone");
            }
        });
        sync.syncNow();
        await("still syncing", () -> !sync.isSyncing() && calls[0] == 1);
        assertNull(sync.getError());
        assertEquals("t", text("r"));
    }

    private void openAccepting() throws Exception {
        open(new Script() {
            @Override
            public String answer(Map<String, Object> request) {
                return accept(request);
            }
        });
    }

    private List<Boolean> syncAndWait() throws Exception {
        final List<Boolean> done = new ArrayList<Boolean>();
        sync.syncNow(done::add);
        await("not told", () -> done.size() == 1);
        return done;
    }

    /// What is missing from an answer would read as rows that are gone.
    @FormTest
    void anAnswerThatWasCutOffIsNotTaken() throws Exception {
        final String[] answer = {"{\"results\":[],\"scopes\":{\"s\":{\"seq\":\"1\",\"from\":\"1\"}},\"rows\":[{"
                + "\"e\":\"Note\",\"k\":\"r\",\"s\":\"s\",\"r\":{\"id\":\"r\",\"text\":\"t\"}}],\"end\":\"1\"}"};
        open(new Script() {
            @Override
            public String answer(Map<String, Object> request) {
                return answer[0];
            }
        });
        assertEquals("[true]", syncAndWait().toString());
        assertEquals("t", text("r"));
        answer[0] = "{\"results\":[],\"scopes\":{";
        assertEquals("[false]", syncAndWait().toString());
        assertEquals("t", text("r"));
        assertEquals(0, sync.getErrorCode());
        assertNotNull(sync.getError());
    }

    /// Something urgent of the application ends the request that is running.
    @FormTest
    void aRequestThatWasEndedIsMadeAgain() throws Exception {
        // With two the urgent one can go beside it.
        NetworkManager.getInstance().updateThreadCount(1);
        final boolean[] urgent = {true};
        open(new Script() {
            @Override
            public String answer(Map<String, Object> request) {
                if (urgent[0]) {
                    urgent[0] = false;
                    com.codename1.io.ConnectionRequest other = new com.codename1.io.ConnectionRequest(
                            "http://localhost/urgent", false);
                    other.setPriority(com.codename1.io.ConnectionRequest.PRIORITY_CRITICAL);
                    other.setFailSilently(true);
                    NetworkManager.getInstance().addToQueue(other);
                }
                return accept(request);
            }
        });
        save("n1", "x");
        assertEquals("[false]", syncAndWait().toString());
        assertFalse(sync.isSyncing());
        assertEquals("[true]", syncAndWait().toString());
        assertEquals(0, sync.getPendingCount());
    }

    /// Somebody else may sign in after a stop, and the server would take the
    /// edits for theirs.
    @FormTest
    void nothingIsSentAfterAStop() throws Exception {
        openAccepting();
        save("n1", "x");
        Session s = entities.openSession();
        s.beginTransaction();
        final List<Boolean> done = new ArrayList<Boolean>();
        sync.syncNow(done::add);
        sync.stop();
        s.commitTransaction();
        s.close();
        await("not told", () -> done.size() == 1);
        assertFalse(done.get(0).booleanValue());
        assertTrue(requests.isEmpty());
        assertEquals(-1, sync.getErrorCode());
    }

    @FormTest
    void editsThatDoNotPauseAreSentToo() throws Exception {
        openAccepting();
        sync.start();
        await("no first sync", () -> !sync.isSyncing());
        int before = requests.size();
        for (int i = 0; i < 10; i++) {
            save("n1", "x" + i);
            TestUtils.waitFor(100);
        }
        assertTrue(requests.size() > before, "a second of edits, and none was sent");
    }

    @FormTest
    void syncingOftenDoesNotPileUpThreads() throws Exception {
        openAccepting();
        sync.setPollInterval(3600000);
        java.util.Set<java.util.Timer> seen = new java.util.HashSet<java.util.Timer>();
        sync.start();
        await("no first sync", () -> !sync.isSyncing());
        for (int i = 0; i < 5; i++) {
            save("n" + i, "x");
            await("edit " + i, () -> {
                java.util.List<java.util.Timer> now = timers();
                seen.addAll(now);
                // The poll, an edit's, and one that is just ending.
                assertTrue(now.size() <= 3, "timers: " + now.size());
                return sync.getPendingCount() == 0 && !sync.isSyncing();
            });
        }
        seen.addAll(timers());
        assertTrue(seen.size() > 5, "only " + seen.size() + " timers were seen");
        sync.stop();
        for (java.util.Timer timer : seen) {
            // One that is not cancelled takes it, and keeps its thread.
            assertThrows(IllegalStateException.class, () -> timer.schedule(new java.util.TimerTask() {
                @Override
                public void run() {
                    cancel();
                }
            }, 3600000));
        }
    }

    private static int timerThreads() {
        int count = 0;
        for (Thread thread : Thread.getAllStackTraces().keySet()) {
            if (thread.isAlive() && thread.getClass().getName().equals("java.util.TimerThread")) {
                count++;
            }
        }
        return count;
    }

    /// Those of this engine. The threads of the process are no measure: whatever
    /// else ran in it may start a timer at any time.
    private java.util.List<java.util.Timer> timers() throws Exception {
        java.lang.reflect.Field alarms = EntitySync.class.getDeclaredField("alarms");
        alarms.setAccessible(true);
        java.util.List<java.util.Timer> found = new ArrayList<java.util.Timer>();
        for (Object alarm : (Iterable<?>) alarms.get(sync)) {
            java.lang.reflect.Field timer = alarm.getClass().getDeclaredField("timer");
            timer.setAccessible(true);
            found.add((java.util.Timer) timer.get(alarm));
        }
        return found;
    }

    @FormTest
    void theIntervalIsOnlyAboutPolling() throws Exception {
        openAccepting();
        sync.setPollInterval(200);
        sync.start();
        await("never polled", () -> requests.size() >= 3);
        sync.setPollInterval(0);
        await("still syncing", () -> !sync.isSyncing());
        TestUtils.waitFor(50);
        int before = requests.size();
        TestUtils.waitFor(500);
        assertEquals(before, requests.size(), "polled without an interval");
        save("n1", "x");
        TestUtils.waitFor(20);
        sync.setPollInterval(3600000);
        await("the edit waits for the next poll", () -> sync.getPendingCount() == 0);
    }

    @FormTest
    void aCallbackThatFailsDoesNotKeepTheOthersWaiting() throws Exception {
        openAccepting();
        final List<Boolean> done = new ArrayList<Boolean>();
        sync.syncNow(value -> {
            throw new IllegalStateException("a screen that is gone");
        });
        sync.syncNow(done::add);
        await("not told", () -> done.size() == 1 && !sync.isSyncing());

        byte[] content = photo(1, 1000);
        String ref = com.codename1.impl.orm.sync.SyncCodec.fileReference(content);
        files.put(ref, content);
        final List<byte[]> got = new ArrayList<byte[]>();
        sync.files().fetch(ref, value -> {
            throw new IllegalStateException("a screen that is gone");
        });
        sync.files().fetch(ref, got::add);
        await("not answered", () -> got.size() == 1);
        assertArrayEquals(content, got.get(0));
        assertEquals("[true]", syncAndWait().toString());
    }

    @FormTest
    void anEditAListenerMakesIsPartOfTheSync() throws Exception {
        openAccepting();
        final int[] calls = new int[1];
        final List<Integer> pending = new ArrayList<Integer>();
        sync.addListener(new EntitySyncListener() {
            @Override
            public void rowsChanged(List<Class<?>> classes) {
            }
            @Override
            public void statusChanged(EntitySync source) {
                // The one after the answer was applied.
                if (++calls[0] == 2) {
                    save("n1", "x");
                    source.syncNow(value -> {
                        try {
                            pending.add(Integer.valueOf(sync.getPendingCount()));
                        } catch (IOException error) {
                            throw new IllegalStateException(error);
                        }
                    });
                }
            }
        });
        sync.syncNow();
        await("not told", () -> pending.size() == 1);
        assertEquals(0, pending.get(0).intValue());
    }

    /// The oldest file fails each time, and those behind it still get their turn.
    @FormTest
    void aFileThatNeverWorksHoldsUpNoOther() throws Exception {
        openAccepting();
        String bad = sync.files().add(photo(1, 1000));
        String good = sync.files().add(photo(2, 1000));
        save("n1", "x");
        attach("n1", bad);
        save("n2", "x");
        attach("n2", good);
        fileFails = bad;
        fileStatus = 500;
        assertEquals("[false]", syncAndWait().toString());
        assertTrue(files.containsKey(good));
        assertFalse(files.containsKey(bad));
        assertEquals(500, sync.getErrorCode());
        assertEquals(1, sync.files().getPendingCount());
    }

    @FormTest
    void uploadsTheServerFailsAtHoldUpNoDownload() throws Exception {
        openAccepting();
        for (int i = 1; i <= 3; i++) {
            attached("n" + i, i);
        }
        fileStatus = 500;
        theNextRequestIsForAFileToCome();
        assertEquals(500, sync.getErrorCode());
    }

    @FormTest
    void anUploadThatLosesTheConnectionHoldsUpNoDownload() throws Exception {
        openAccepting();
        String bad = attached("n1", 1);
        losesFiles = true;
        String coming = theNextRequestIsForAFileToCome();
        assertEquals(0, sync.getErrorCode());
        assertTrue(sync.files().isHere(coming));
        assertFalse(files.containsKey(bad));
    }

    /// Somebody else is signed in, so no other file would be taken either.
    @FormTest
    void aFileOfAnotherUserEndsTheSync() throws Exception {
        openAccepting();
        attached("n1", 1);
        attached("n2", 2);
        fileStatus = 409;
        assertEquals("[false]", syncAndWait().toString());
        assertEquals(409, sync.getErrorCode());
        assertEquals(1, askedFiles.size());
        fileStatus = 200;
        assertEquals("[true]", syncAndWait().toString());
        assertEquals(0, sync.files().getPendingCount());
    }

    /// After a sync that failed.
    private String theNextRequestIsForAFileToCome() throws Exception {
        assertEquals("[false]", syncAndWait().toString());
        byte[] content = photo(9, 1000);
        String coming = com.codename1.impl.orm.sync.SyncCodec.fileReference(content);
        files.put(coming, content);
        save("n4", "x");
        attach("n4", coming);
        int before = askedFiles.size();
        sync.files().setDownloadAll(true);
        assertEquals("[false]", syncAndWait().toString());
        assertTrue(askedFiles.get(before).contains(coming), askedFiles.toString());
        return coming;
    }

    private String attached(String id, int seed) throws Exception {
        String ref = sync.files().add(photo(seed, 1000));
        save(id, "x");
        attach(id, ref);
        return ref;
    }

    /// As a refused edit is. The same picture taken again is a new one.
    @FormTest
    void aRefusedFileIsGivenUp() throws Exception {
        openAccepting();
        String ref = attached("n1", 1);
        // Not refused, so there is nothing to give up yet.
        sync.files().discard(ref);
        assertEquals(1, sync.files().getPendingCount());
        fileStatus = 422;
        assertEquals("[true]", syncAndWait().toString());
        assertEquals("[" + ref + "]", sync.files().getRefused().toString());
        sync.files().discard(ref);
        fileStatus = 200;
        assertTrue(sync.files().getRefused().isEmpty());
        assertEquals(0, sync.files().getPendingCount());
        assertEquals("[true]", syncAndWait().toString());
        assertFalse(files.containsKey(ref));
        assertNotNull(sync.files().read(ref), "the row still refers to it");

        assertEquals(ref, attached("n2", 1));
        assertEquals(1, sync.files().getPendingCount());
        assertEquals("[true]", syncAndWait().toString());
        assertTrue(files.containsKey(ref));
    }

    @FormTest
    void aFileTheServerRefusesIsKeptWithTheReason() throws Exception {
        openAccepting();
        String ref = attached("n1", 1);
        fileStatus = 422;
        fileType = "text/plain";
        fileWords = "Not a picture";
        assertEquals("[true]", syncAndWait().toString());
        assertEquals("[" + ref + "]", sync.files().getRefused().toString());
        assertEquals("Not a picture", sync.files().getRefusal(ref));
        assertEquals(0, sync.files().getPendingCount());
        final int[] told = {0};
        sync.addListener(new EntitySyncListener() {
            @Override
            public void rowsChanged(List<Class<?>> entities) {
            }

            @Override
            public void statusChanged(EntitySync source) {
                told[0]++;
            }
        });
        sync.files().retry(ref);
        assertEquals(1, told[0], "a list of refused files is not up to date");
        fileStatus = 200;
        fileType = null;
        assertEquals("[true]", syncAndWait().toString());
        assertTrue(files.containsKey(ref));
    }

    @FormTest
    void aServerThatFailsAtEveryFileIsLeftAlone() throws Exception {
        openAccepting();
        for (int i = 0; i < 5; i++) {
            attached("n" + i, i);
        }
        fileStatus = 500;
        assertEquals("[false]", syncAndWait().toString());
        assertEquals(3, fileRequests);
        assertEquals(500, sync.getErrorCode());
        fileStatus = 200;
        assertEquals("[true]", syncAndWait().toString());
        assertNull(sync.getError());
        assertEquals(5, files.size());
    }

    /// Two servers without one database behind them, say.
    @FormTest
    void aServerThatKeepsNothingIsNotSentItForEver() throws Exception {
        openAccepting();
        String ref = attached("n1", 1);
        keepsFiles = false;
        assertEquals("[false]", syncAndWait().toString());
        assertEquals(2, fileRequests);
        assertNotNull(sync.getError());
        assertEquals(1, sync.files().getPendingCount());
        keepsFiles = true;
        assertEquals("[true]", syncAndWait().toString());
        assertTrue(files.containsKey(ref));

        // It has one part of three, then none, and so on.
        String large = sync.files().add(photo(2, 300000));
        save("n2", "x");
        attach("n2", large);
        fileRequests = 0;
        onFile = () -> {
            if (files.containsKey(large)) {
                files.remove(large);
            }
        };
        assertEquals("[false]", syncAndWait().toString());
        assertTrue(fileRequests < 6, fileRequests + " requests");
    }

    @FormTest
    void aFileThatArrivesDamagedIsAFailure() throws Exception {
        openAccepting();
        byte[] content = photo(1, 1000);
        String ref = com.codename1.impl.orm.sync.SyncCodec.fileReference(content);
        files.put(ref, photo(2, 1000));
        save("n1", "x");
        attach("n1", ref);
        sync.files().setDownloadAll(true);
        assertEquals("[false]", syncAndWait().toString());
        assertNotNull(sync.getError());
        assertFalse(sync.files().isHere(ref));
        files.put(ref, content);
        assertEquals("[true]", syncAndWait().toString());
        assertArrayEquals(content, sync.files().read(ref));
    }

    /// The database is busy for a moment when a part is there.
    @FormTest
    void aPartWaitsForTheOpenTransaction() throws Exception {
        openAccepting();
        String ref = attached("n1", 1);
        Session s = entities.openSession();
        final boolean[] open = {false};
        onFile = () -> {
            onFile = null;
            com.codename1.ui.CN.callSeriallyAndWait(() -> {
                s.beginTransaction();
                open[0] = true;
            });
        };
        final List<Boolean> done = new ArrayList<Boolean>();
        int before = timerThreads();
        sync.syncNow(done::add);
        await("no request", () -> open[0]);
        TestUtils.waitFor(600);
        assertTrue(done.isEmpty());
        // It looked some twenty times. A few can be of others, see timers().
        assertTrue(timerThreads() <= before + 8, "timers: " + timerThreads() + " after " + before);
        s.commitTransaction();
        s.close();
        await("not told", () -> done.size() == 1);
        assertTrue(done.get(0).booleanValue());
        assertTrue(files.containsKey(ref));
    }

    @FormTest
    void aFileThatWasEndedIsSentAgain() throws Exception {
        NetworkManager.getInstance().updateThreadCount(1);
        openAccepting();
        String ref = attached("n1", 1);
        onFile = () -> {
            onFile = null;
            com.codename1.io.ConnectionRequest other = new com.codename1.io.ConnectionRequest(
                    "http://localhost/urgent", false);
            other.setPriority(com.codename1.io.ConnectionRequest.PRIORITY_CRITICAL);
            other.setFailSilently(true);
            NetworkManager.getInstance().addToQueue(other);
        };
        assertEquals("[false]", syncAndWait().toString());
        assertEquals(1, sync.files().getPendingCount());
        assertEquals("[true]", syncAndWait().toString());
        assertTrue(files.containsKey(ref));
    }

    /// Neither after a stop while the last rows arrived, nor after one between
    /// two parts, nor because somebody looks at one picture then.
    @FormTest
    void noFileIsSentAfterAStop() throws Exception {
        final boolean[] rows = {true};
        open(new Script() {
            @Override
            public String answer(Map<String, Object> request) {
                return rows[0] ? accept(request).replace("\"rows\":[],\"end\"", "\"rows\":[{\"e\":\"Note\","
                        + "\"k\":\"r\",\"s\":\"s\",\"r\":{\"id\":\"r\",\"text\":\"t\"}}],\"end\"") : accept(request);
            }
        });
        String large = sync.files().add(photo(2, 300000));
        save("n1", "x");
        attach("n1", large);
        EntitySyncListener stops = new EntitySyncListener() {
            @Override
            public void rowsChanged(List<Class<?>> entities) {
                sync.stop();
            }

            @Override
            public void statusChanged(EntitySync source) {
            }
        };
        sync.addListener(stops);
        assertEquals("[false]", syncAndWait().toString());
        assertEquals(0, fileRequests);
        assertEquals("t", text("r"));

        byte[] content = photo(3, 100);
        String asked = com.codename1.impl.orm.sync.SyncCodec.fileReference(content);
        files.put(asked, content);
        final List<byte[]> got = new ArrayList<byte[]>();
        sync.files().fetch(asked, got::add);
        await("not answered", () -> got.size() == 1 && !sync.isSyncing());
        assertArrayEquals(content, got.get(0));
        assertEquals(1, fileRequests);

        rows[0] = false;
        sync.removeListener(stops);
        onFile = () -> {
            onFile = null;
            com.codename1.ui.CN.callSeriallyAndWait(() -> sync.stop());
        };
        assertEquals("[false]", syncAndWait().toString());
        assertEquals(2, fileRequests);
        assertEquals("[true]", syncAndWait().toString());
        assertEquals(300000, files.get(large).length);
    }

    /// The code of an entity fails, which is not the end of all syncing.
    @FormTest
    void anEntityThatFailsDoesNotEndSyncingForGood() throws Exception {
        // close() puts it right again.
        broken = true;
        open(new Script() {
            @Override
            public String answer(Map<String, Object> request) {
                return accept(request).replace("\"rows\":[],\"end\"", "\"rows\":[{\"e\":\"Note\","
                        + "\"k\":\"r\",\"s\":\"s\",\"r\":{\"id\":\"r\"}}],\"end\"");
            }
        });
        try {
            assertEquals("[false]", syncAndWait().toString());
            assertEquals(-1, sync.getErrorCode());
            assertFalse(sync.isSyncing());
        } finally {
            broken = false;
        }
        assertEquals("[true]", syncAndWait().toString());
    }

    /// The network of a hotel answers every address with the page to sign in.
    @FormTest
    void aPageIsNotAFile() throws Exception {
        openAccepting();
        byte[] content = photo(1, 1000);
        String ref = com.codename1.impl.orm.sync.SyncCodec.fileReference(content);
        files.put(ref, content);
        fileType = "text/html";
        final List<byte[]> got = new ArrayList<byte[]>();
        sync.files().fetch(ref, got::add);
        await("not answered", () -> got.size() == 1);
        assertNull(got.get(0));
        fileType = "application/octet-stream";
        sync.files().fetch(ref, got::add);
        await("not answered", () -> got.size() == 2);
        assertArrayEquals(content, got.get(1));
    }

    @FormTest
    void filesAreBelowTheAddress() throws Exception {
        openAccepting();
        assertThrows(IllegalArgumentException.class, () -> EntitySync.open(entities, URL + "?a=b", "ann"));
        assertThrows(IllegalArgumentException.class, () -> EntitySync.open(entities, "", "ann"));
        assertThrows(IllegalArgumentException.class, () -> EntitySync.open(entities, "/", "ann"));
        sync = EntitySync.open(entities, URL + "/", "ann");
        byte[] content = photo(1, 100);
        String ref = com.codename1.impl.orm.sync.SyncCodec.fileReference(content);
        files.put(ref, content);
        final List<byte[]> got = new ArrayList<byte[]>();
        sync.files().fetch(ref, got::add);
        await("not answered", () -> got.size() == 1);
        assertArrayEquals(content, got.get(0));
    }

    /// A newer server may answer something this build does not know.
    @FormTest
    void anUnknownOutcomeIsAskedAboutLater() throws Exception {
        open(new Script() {
            @Override
            public String answer(Map<String, Object> request) {
                return accept(request).replace("\"ok\"", "\"maybe\"");
            }
        });
        save("n1", "x");
        assertEquals("[false]", syncAndWait().toString());
        assertEquals(1, requests.size());
        assertEquals(1, sync.getPendingCount());
    }

    /// The rows of a synced table are written with the foreign keys off, and SQL
    /// of the application must have them on again right away, also after a commit
    /// that failed for want of room, say.
    @FormTest
    void foreignKeysComeBack() throws Exception {
        final boolean[] full = {false};
        final boolean[] locked = {false};
        JdbcDatabase database = new JdbcDatabase() {
            @Override
            public void beginTransaction() throws IOException {
                if (locked[0]) {
                    locked[0] = false;
                    throw new IOException("locked");
                }
                super.beginTransaction();
            }

            @Override
            public void commitTransaction() throws IOException {
                if (full[0]) {
                    full[0] = false;
                    throw new IOException("disk full");
                }
                super.commitTransaction();
            }
        };
        try {
            com.codename1.impl.orm.SessionSqlAccess access = new com.codename1.impl.orm.SessionSqlAccess(database, true);
            access.execute("CREATE TABLE a (id INTEGER PRIMARY KEY)", new Object[0]);
            access.execute("CREATE TABLE b (id INTEGER PRIMARY KEY, a INTEGER REFERENCES a (id))", new Object[0]);
            access.beginReplica();
            access.execute("INSERT INTO b VALUES (1, 7)", new Object[0]);
            access.commit();
            assertEquals(1, foreignKeys(database), "after a commit");
            access.beginReplica();
            assertEquals(0, foreignKeys(database));
            access.rollback();
            assertEquals(1, foreignKeys(database), "after a rollback");
            access.beginReplica();
            full[0] = true;
            assertThrows(IOException.class, access::commit);
            access.rollback();
            assertEquals(1, foreignKeys(database), "after a failed commit");
            locked[0] = true;
            assertThrows(IOException.class, access::beginReplica);
            assertEquals(1, foreignKeys(database), "after one that did not begin");
        } finally {
            database.close();
        }
    }

    private static int foreignKeys(JdbcDatabase database) throws IOException {
        com.codename1.db.Cursor cursor = database.executeQuery("PRAGMA foreign_keys");
        try {
            assertTrue(cursor.next());
            return cursor.getRow().getInteger(0);
        } finally {
            cursor.close();
        }
    }

    private static String conflict(Map<String, Object> request) {
        Map<?, ?> tx = (Map<?, ?>) ((List<?>) request.get("push")).get(0);
        String row = "{\"e\":\"Note\",\"k\":\"n1\",\"s\":\"s\",\"r\":{\"id\":\"n1\",\"text\":\"office\",\"photo\":null}}";
        return "{\"results\":[{\"id\":\"" + tx.get("id") + "\",\"status\":\"ok\",\"rows\":[" + row
                + "],\"conflicts\":[{\"e\":\"Note\",\"k\":\"n1\",\"kind\":\"field\",\"f\":\"text\",\"base\":\"was\","
                + "\"device\":\"mine\",\"server\":\"office\",\"won\":\"server\"}]}],"
                + NOTHING.replace("\"rows\":[]", "\"rows\":[" + row + "]");
    }

    @FormTest
    void aConflictIsSettledByTheUser() throws Exception {
        final boolean[] agrees = new boolean[1];
        open(new Script() {
            @Override
            public String answer(Map<String, Object> request) {
                return agrees[0] || ((List<?>) request.get("push")).isEmpty() ? accept(request) : conflict(request);
            }
        });
        save("n1", "mine");
        assertEquals("[true]", syncAndWait().toString());
        assertEquals("office", text("n1"));
        EditConflict conflict = sync.getConflicts().get(0);
        assertEquals("mine", conflict.getDeviceValue());
        assertEquals("office", conflict.getServerValue());

        Session s = entities.openSession();
        s.beginTransaction();
        assertThrows(IOException.class, () -> sync.dismiss(conflict));
        assertThrows(IOException.class, () -> sync.keepDevice(conflict));
        s.rollbackTransaction();
        s.close();
        assertEquals(1, sync.getConflicts().size());

        sync.keepDevice(conflict);
        assertEquals("mine", text("n1"));
        assertTrue(sync.getConflicts().isEmpty());
        assertEquals(1, sync.getPendingCount());
        syncAndWait();
        sync.dismiss(sync.getConflicts().get(0));
        assertEquals("office", text("n1"));
        assertTrue(sync.getConflicts().isEmpty());
        assertEquals(0, sync.getPendingCount());

        agrees[0] = true;
        save("n1", "again");
        syncAndWait();
        assertTrue(sync.getConflicts().isEmpty());
        assertEquals("again", text("n1"));
    }

    @FormTest
    void aConnectionThatReturnsIsUsedAtOnce() throws Exception {
        openAccepting();
        com.codename1.io.NetworkManager network = com.codename1.io.NetworkManager.getInstance();
        sync.start();
        await("no first sync", () -> !requests.isEmpty() && !sync.isSyncing());
        int before = requests.size();
        network.fireNetworkTypeChange(com.codename1.io.NetworkManager.NETWORK_TYPE_NONE, false);
        TestUtils.waitFor(50);
        assertEquals(before, requests.size());
        network.fireNetworkTypeChange(com.codename1.io.NetworkManager.NETWORK_TYPE_WIFI, false);
        await("the connection was not used", () -> requests.size() == before + 1 && !sync.isSyncing());
        sync.stop();
        network.fireNetworkTypeChange(com.codename1.io.NetworkManager.NETWORK_TYPE_CELLULAR, false);
        TestUtils.waitFor(50);
        assertEquals(before + 1, requests.size());
    }

    /// The request refuses it as well, when nobody is there to be told.
    @FormTest
    void anAddressHasToBeHttp() throws Exception {
        openAccepting();
        for (String address : new String[] {"example.com/sync", "ftp://example.com/sync", "httpfoo"}) {
            assertThrows(IllegalArgumentException.class, () -> EntitySync.open(entities, address, "ann"), address);
        }
        assertNotNull(EntitySync.open(entities, "HTTPS://example.com/sync", "ann"));
    }

    private void set(String field, Object value) throws Exception {
        java.lang.reflect.Field due = EntitySync.class.getDeclaredField(field);
        due.setAccessible(true);
        due.set(sync, value);
    }

    /// Timers stand still while the device sleeps, and the clock does not.
    @FormTest
    void anEditDoesNotWaitForATimerThatSlept() throws Exception {
        openAccepting();
        sync.setPollInterval(60000);
        sync.start();
        await("no first sync", () -> requests.size() == 1 && !sync.isSyncing());
        set("due", Long.valueOf(System.currentTimeMillis() - 3600000));
        save("n1", "after a night");
        await("not sent", () -> sync.getPendingCount() == 0 && !sync.isSyncing());
        assertEquals(2, requests.size());
        // The clock went on, but not past the time of the timer.
        set("due", Long.valueOf(System.currentTimeMillis() + 100));
        save("n1", "after a nap");
        await("not sent", () -> sync.getPendingCount() == 0 && !sync.isSyncing());
    }

    /// The transaction of the application may be rolled back.
    @FormTest
    void aRefusalForSizeIsNotPartOfAnOpenTransaction() throws Exception {
        final Session[] open = new Session[1];
        open(new Script() {
            @Override
            public String answer(Map<String, Object> request) {
                if (((List<?>) request.get("push")).isEmpty()) {
                    return accept(request);
                }
                com.codename1.ui.CN.callSeriallyAndWait(() -> {
                    open[0] = entities.openSession();
                    open[0].beginTransaction();
                });
                return "413";
            }
        });
        save("n1", "large");
        final List<Boolean> done = new ArrayList<Boolean>();
        sync.syncNow(done::add);
        await("no request", () -> open[0] != null);
        TestUtils.waitFor(200);
        assertTrue(sync.getRefused().isEmpty(), "written into the open transaction");
        open[0].rollbackTransaction();
        open[0].close();
        await("not told", () -> done.size() == 1);
        assertEquals(1, sync.getRefused().size());
        int sent = 0;
        for (Map<String, Object> request : requests) {
            sent += ((List<?>) request.get("push")).size();
        }
        assertEquals(1, sent, "sent again");
    }

    /// The answer that was under way is not taken, and the newer request gets one.
    @FormTest
    void aSyncAskedForAfterAStopIsDone() throws Exception {
        open(new Script() {
            @Override
            public String answer(Map<String, Object> request) {
                return "{\"user\":\"u" + requests.size() + "\"," + accept(request).substring(1);
            }
        });
        save("n1", "one");
        sync.syncNow();
        sync.stop();
        assertEquals("[true]", syncAndWait().toString());
        assertNull(sync.getError());
        assertEquals(2, requests.size());
        assertEquals(0, sync.getPendingCount());
        assertEquals("[true]", syncAndWait().toString());
        assertEquals("u2", requests.get(2).get("user"));
    }

    /// A lock that is always in the way of one edit, say.
    @FormTest
    void anEditTheServerCannotStoreDoesNotHoldUpItsRows() throws Exception {
        final String[] status = {"ok"};
        open(new Script() {
            @Override
            public String answer(Map<String, Object> request) {
                int page = requests.size() - 1;
                if (page == 0) {
                    return accept(request);
                }
                String answer = accept(request).replace("\"ok\"", "\"" + status[0] + "\"");
                return page > 3 ? answer : answer.replace("\"rows\":[],\"end\"", "\"rows\":[{\"e\":\"Note\","
                        + "\"k\":\"r" + page + "\",\"s\":\"s\",\"r\":{\"id\":\"r" + page + "\",\"text\":\"t\"}}],"
                        + (page < 3 ? "\"more\":\"1\"," : "") + "\"end\"");
            }
        });
        byte[] content = photo(1, 1000);
        String ref = com.codename1.impl.orm.sync.SyncCodec.fileReference(content);
        save("n0", "x");
        attach("n0", ref);
        assertEquals("[true]", syncAndWait().toString());
        files.put(ref, content);
        sync.files().setDownloadAll(true);
        status[0] = "retry";
        save("n1", "x");
        assertEquals("[false]", syncAndWait().toString());
        assertNotNull(sync.getError());
        await("still busy", () -> !sync.isSyncing());
        assertEquals(4, requests.size());
        assertTrue(((List<?>) requests.get(2).get("push")).isEmpty(), "sent again at once");
        assertEquals("t", text("r3"));
        assertTrue(sync.files().isHere(ref), "files have their turn");
        assertNotNull(sync.getError());
        status[0] = "ok";
        assertEquals("[true]", syncAndWait().toString());
        assertEquals(0, sync.getPendingCount());
        assertNull(sync.getError());
    }

    /// Every sync would send a part of it again, and that can be often.
    @FormTest
    void aFileThatFailedRestsUntilSomebodyAsks() throws Exception {
        openAccepting();
        String ref = attached("n1", 1);
        fileStatus = 500;
        sync.start();
        await("no attempt", () -> fileRequests > 0 && !sync.isSyncing());
        int before = fileRequests;
        int rows = requests.size();
        save("n2", "x");
        await("not sent", () -> requests.size() > rows && sync.getPendingCount() == 0 && !sync.isSyncing());
        assertEquals(before, fileRequests);
        assertEquals(500, sync.getErrorCode(), "it still failed");
        // Another one does not wait for it.
        fileFails = ref;
        String other = attached("n3", 2);
        await("not sent", () -> files.containsKey(other) && !sync.isSyncing());
        assertFalse(askedFiles.subList(before, askedFiles.size()).contains(ref));
        // Each failure doubles the pause.
        assertEquals("[false]", syncAndWait().toString());
        java.lang.reflect.Field delay = EntitySync.class.getDeclaredField("fileDelay");
        delay.setAccessible(true);
        assertEquals(60000, delay.getInt(sync));
        // The pause is over.
        set("filesAt", Long.valueOf(System.currentTimeMillis()));
        fileStatus = 200;
        save("n2", "y");
        await("not sent", () -> files.containsKey(ref) && !sync.isSyncing());
        assertNull(sync.getError());
        assertEquals(0, delay.getInt(sync));
    }

    /// Also while a file waits for its next attempt, which is no poll.
    @FormTest
    void aShorterIntervalCountsAtOnce() throws Exception {
        openAccepting();
        attached("n1", 1);
        fileStatus = 500;
        sync.setPollInterval(20000);
        sync.start();
        await("no attempt", () -> fileRequests > 0 && !sync.isSyncing());
        int before = requests.size();
        sync.setPollInterval(50);
        await("no poll", () -> requests.size() > before);
    }

    /// A gateway that knows the address of the rows and not that of the files.
    @FormTest
    void aStrangers404IsAFailure() throws Exception {
        openAccepting();
        String ref = attached("n1", 1);
        fileStatus = 404;
        fileWords = "<html>404 page not found</html>";
        assertEquals("[false]", syncAndWait().toString());
        assertEquals(404, sync.getErrorCode());
        assertNotNull(sync.getError());
        // The sync server has no row for it yet.
        fileWords = "No row of yours refers to this file";
        assertEquals("[true]", syncAndWait().toString());
        assertEquals(1, sync.files().getPendingCount());
        fileStatus = 200;
        assertEquals("[true]", syncAndWait().toString());
        assertTrue(files.containsKey(ref));
    }

    /// Whatever goes wrong in there, whoever waits is told and the next sync goes on.
    @FormTest
    void anUnexpectedFailureDoesNotEndTheFiles() throws Exception {
        openAccepting();
        String ref = attached("n1", 1);
        java.lang.reflect.Field store = com.codename1.orm.sync.SyncFiles.class.getDeclaredField("store");
        store.setAccessible(true);
        Object real = store.get(sync.files());
        store.set(sync.files(), null);
        try {
            assertEquals("[false]", syncAndWait().toString());
            assertEquals(-1, sync.getErrorCode());
            assertFalse(sync.isSyncing());
            // While a part is on its way.
            store.set(sync.files(), real);
            onFile = () -> {
                try {
                    store.set(sync.files(), null);
                } catch (IllegalAccessException error) {
                    throw new IllegalStateException(error);
                }
            };
            assertEquals("[false]", syncAndWait().toString());
            assertFalse(sync.isSyncing());
        } finally {
            onFile = null;
            store.set(sync.files(), real);
        }
        assertEquals("[true]", syncAndWait().toString());
        assertTrue(files.containsKey(ref));
    }
}
