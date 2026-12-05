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
package com.codename1.cloud.firebase;

import com.codename1.cloud.CloudHttpTransport;
import com.codename1.io.JSONParser;
import com.codename1.junit.UITestBase;
import com.codename1.util.AsyncResource;
import com.codename1.util.StringUtil;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class FirestoreTest extends UITestBase {

    /// Records requests and answers them from a queue, synchronously.
    static final class FakeTransport implements CloudHttpTransport {
        final List<String[]> requests = new ArrayList<String[]>();
        final List<Object[]> answers = new ArrayList<Object[]>();
        final List<CloudHttpTransport.Handler> pending = new ArrayList<CloudHttpTransport.Handler>();
        boolean hold;

        FakeTransport answer(int status, String body) {
            answers.add(new Object[]{Integer.valueOf(status), body, null});
            return this;
        }

        FakeTransport answer(int status, String body, String sid) {
            Map<String, String> h = new HashMap<String, String>();
            h.put("x-http-session-id", sid);
            answers.add(new Object[]{Integer.valueOf(status), body, h});
            return this;
        }

        @Override
        public void send(String method, String url, Map<String, String> headers, byte[] bodyBytes, CloudHttpTransport.Handler handler) {
            String body = bodyBytes == null ? null : StringUtil.newString(bodyBytes);
            requests.add(new String[]{method, url, body, String.valueOf(headers)});
            if (answers.isEmpty()) {
                pending.add(handler);
                return;
            }
            Object[] a = answers.remove(0);
            Map<String, String> h = a[2] == null ? new HashMap<String, String>() : (Map<String, String>) a[2];
            handler.onResponse(((Integer) a[0]).intValue(), StringUtil.getBytes((String) a[1]), h);
        }

        String[] last() {
            return requests.get(requests.size() - 1);
        }
    }

    static final class FakeScheduler implements ListenController.Scheduler {
        final List<Object[]> tasks = new ArrayList<Object[]>();

        @Override
        public Object schedule(Runnable r, int delayMs) {
            Object[] t = new Object[]{r, Integer.valueOf(delayMs)};
            tasks.add(t);
            return t;
        }

        @Override
        public void cancel(Object handle) {
            tasks.remove(handle);
        }

        /// Runs the task with the given delay, failing if none is queued.
        void run(int delay) {
            for (int i = 0; i < tasks.size(); i++) {
                Object[] t = tasks.get(i);
                if (((Integer) t[1]).intValue() == delay) {
                    tasks.remove(i);
                    ((Runnable) t[0]).run();
                    return;
                }
            }
            fail("No task with delay " + delay + " in " + tasks.size() + " tasks");
        }

        boolean has(int delay) {
            for (int i = 0; i < tasks.size(); i++) {
                if (((Integer) tasks.get(i)[1]).intValue() == delay) {
                    return true;
                }
            }
            return false;
        }
    }

    static final class RecordingListener implements SnapshotListener {
        final List<QuerySnapshot> snaps = new ArrayList<QuerySnapshot>();
        final List<Throwable> errors = new ArrayList<Throwable>();

        @Override
        public void onSnapshot(QuerySnapshot snapshot) {
            snaps.add(snapshot);
        }

        @Override
        public void onError(Throwable error) {
            errors.add(error);
        }
    }

    // ---- codec ----------------------------------------------------------------

    @Test
    void codecRoundTripsEveryType() {
        Map<String, Object> nested = new LinkedHashMap<String, Object>();
        nested.put("k", "v");
        Map<String, Object> data = new LinkedHashMap<String, Object>();
        data.put("s", "text");
        data.put("i", Integer.valueOf(42));
        data.put("l", Long.valueOf(9007199254740993L));
        data.put("d", Double.valueOf(1.5));
        data.put("b", Boolean.TRUE);
        data.put("n", null);
        data.put("t", new Date(1709288130250L));
        data.put("bytes", new byte[]{1, 2, 3});
        data.put("geo", new GeoPoint(37.5, -122.25));
        data.put("ref", new DocumentReference("projects/p/databases/(default)/documents/a/b"));
        data.put("arr", Arrays.asList("x", Integer.valueOf(1)));
        data.put("map", nested);

        Map<String, Object> fields = FirestoreValues.encodeFields(data);
        assertEquals("9007199254740993", ((Map) fields.get("l")).get("integerValue"));
        assertEquals("2024-03-01T10:15:30.250Z", ((Map) fields.get("t")).get("timestampValue"));

        // Through real JSON text, as the server would send it.
        String json = JSONParser.toJson(fields);
        Map<String, Object> back = FirestoreValues.decodeFields(com.codename1.cloud.CloudHttp.parseJson(StringUtil.getBytes(json)));
        assertEquals("text", back.get("s"));
        assertEquals(Long.valueOf(42), back.get("i"));
        assertEquals(Long.valueOf(9007199254740993L), back.get("l"));
        assertEquals(Double.valueOf(1.5), back.get("d"));
        assertEquals(Boolean.TRUE, back.get("b"));
        assertTrue(back.containsKey("n"));
        assertNull(back.get("n"));
        assertEquals(new Date(1709288130250L), back.get("t"));
        assertArrayEquals(new byte[]{1, 2, 3}, (byte[]) back.get("bytes"));
        assertEquals(new GeoPoint(37.5, -122.25), back.get("geo"));
        assertEquals("a/b", ((DocumentReference) back.get("ref")).getPath());
        assertEquals(Arrays.asList("x", Long.valueOf(1)), back.get("arr"));
        assertEquals("v", ((Map) back.get("map")).get("k"));
    }

    @Test
    void codecHandlesServerQuirks() throws Exception {
        Map m = com.codename1.cloud.CloudHttp.parseJson(StringUtil.getBytes("{\"a\":{\"arrayValue\":{}},\"m\":{\"mapValue\":{}},"
                + "\"nan\":{\"doubleValue\":\"NaN\"},\"inf\":{\"doubleValue\":\"-Infinity\"}}"));
        Map<String, Object> d = FirestoreValues.decodeFields(m);
        assertEquals(new ArrayList<Object>(), d.get("a"));
        assertTrue(((Map) d.get("m")).isEmpty());
        assertTrue(Double.isNaN(((Double) d.get("nan")).doubleValue()));
        assertEquals(Double.NEGATIVE_INFINITY, ((Double) d.get("inf")).doubleValue());
        assertEquals("NaN", FirestoreValues.encode(Double.valueOf(Double.NaN)).get("doubleValue"));
    }

    @Test
    void timestampsParseOffsetsAndNanos() {
        assertEquals(0L, com.codename1.mapping.JsonValues.parseIso("1970-01-01T00:00:00Z"));
        assertEquals(1709288130123L, com.codename1.mapping.JsonValues.parseIso("2024-03-01T10:15:30.123456789Z"));
        assertEquals(1709288130000L, com.codename1.mapping.JsonValues.parseIso("2024-03-01T12:15:30+02:00"));
        assertEquals("1969-12-31T23:59:59.999Z", com.codename1.mapping.JsonValues.formatIso(new java.util.Date(-1)));
        assertEquals("2000-02-29T00:00:00.000Z", com.codename1.mapping.JsonValues.formatIso(new java.util.Date(951782400000L)));
    }

    // ---- REST -----------------------------------------------------------------

    @Test
    void queryBuildsStructuredQuery() {
        Query q = Query.collection("cities").where("state", "==", "CA").where("pop", ">", Integer.valueOf(5))
                .where("x", "==", null).orderBy("pop", false).limit(10);
        String json = q.toString();
        assertTrue(json.contains("\"compositeFilter\""), json);
        assertTrue(json.contains("\"GREATER_THAN\""), json);
        assertTrue(json.contains("\"IS_NULL\""), json);
        assertTrue(json.contains("\"DESCENDING\""), json);
        assertTrue(json.contains("\"collectionId\":\"cities\""), json);
        assertTrue(Query.collectionGroup("c").toString().contains("allDescendants"));
        assertThrows(IllegalArgumentException.class, () -> Query.collection("c").where("a", "~", "b"));
    }

    @Test
    void restCallsBuildUrlsAndParseResults() {
        FakeTransport t = new FakeTransport();
        Firestore db = new Firestore("proj");
        db.setTransport(t);
        db.setApiKey("KEY");

        t.answer(200, "{\"name\":\"projects/proj/databases/(default)/documents/cities/SF\","
                + "\"fields\":{\"name\":{\"stringValue\":\"SF\"}},\"updateTime\":\"2024-01-01T00:00:00Z\"}");
        AsyncResource<DocumentSnapshot> r = db.get("cities/SF");
        assertEquals("GET", t.last()[0]);
        assertEquals("https://firestore.googleapis.com/v1/projects/proj/databases/(default)/documents/cities/SF?key=KEY",
                t.last()[1]);
        assertEquals("SF", r.get().get("name"));
        assertEquals("SF", r.get().getId());

        t.answer(404, "{}");
        assertFalse(db.get("cities/none").get().exists());

        Map<String, Object> data = new LinkedHashMap<String, Object>();
        data.put("pop", Integer.valueOf(3));
        data.put("a.b", "x");
        t.answer(200, "{\"name\":\"n\"}");
        db.update("cities/SF", data).get();
        assertEquals("PATCH", t.last()[0]);
        assertTrue(t.last()[1].contains("updateMask.fieldPaths=pop&updateMask.fieldPaths=%60a.b%60"), t.last()[1]);
        assertTrue(t.last()[1].contains("currentDocument.exists=true"));
        assertTrue(t.last()[2].contains("\"integerValue\":\"3\""), t.last()[2]);

        t.answer(200, "[{\"readTime\":\"x\"},{\"document\":{\"name\":\"a/b\",\"fields\":{}}}]");
        List<DocumentSnapshot> res = db.runQuery("cities/SF", Query.collection("streets")).get();
        assertTrue(t.last()[1].contains("/documents/cities/SF:runQuery"), t.last()[1]);
        assertEquals(1, res.size());

        t.answer(200, "{}");
        db.commit(new WriteBatch().set("a/1", data).update("a/2", data).delete("a/3")).get();
        assertTrue(t.last()[1].endsWith("/documents:commit?key=KEY"), t.last()[1]);
        assertTrue(t.last()[2].contains("\"delete\":\"projects/proj/databases/(default)/documents/a/3\""), t.last()[2]);
        assertTrue(t.last()[2].contains("\"currentDocument\":{\"exists\":true}"), t.last()[2]);

        t.answer(500, "boom");
        AsyncResource<Boolean> del = db.delete("a/1");
        assertTrue(del.isDone());
        try {
            del.get();
            fail("expected error");
        } catch (Exception e) {
            assertTrue(String.valueOf(e.getCause()).contains("500") || String.valueOf(e).contains("500"));
        }
    }

    @Test
    void unauthorizedRefreshesTokenOnce() {
        FakeTransport t = new FakeTransport();
        Firestore db = new Firestore("proj");
        db.setTransport(t);
        final int[] refreshes = {0};
        db.setTokenProvider(new TokenProvider() {
            @Override
            public String getIdToken() {
                return "old";
            }

            @Override
            public AsyncResource<String> refreshIdToken() {
                refreshes[0]++;
                AsyncResource<String> r = new AsyncResource<String>();
                r.complete("new");
                return r;
            }
        });
        t.answer(401, "").answer(200, "{\"name\":\"x/y\"}");
        db.get("x/y").get();
        assertEquals(1, refreshes[0]);
        assertTrue(t.requests.get(0)[3].contains("Bearer old"));
        assertTrue(t.requests.get(1)[3].contains("Bearer new"));
    }

    // ---- listen ---------------------------------------------------------------

    @Test
    void webChannelParserHandlesSplitAndJoinedFrames() {
        WebChannelParser p = new WebChannelParser();
        String f1 = "[[0,[\"c\",\"SID1\",\"\",8,12]]]";
        String f2 = "[[1,[\"noop\"]],[2,[{\"targetChange\":{}}]]]";
        String all = f1.length() + "\n" + f1 + f2.length() + "\n" + f2;
        List<WebChannelParser.Entry> e = p.feed(all.substring(0, 5));
        assertTrue(e.isEmpty());
        e = p.feed(all.substring(5, 20));
        assertTrue(e.isEmpty());
        e = p.feed(all.substring(20));
        assertEquals(3, e.size());
        assertEquals("c", e.get(0).getControl());
        assertEquals("SID1", e.get(0).getPayload().get(1));
        assertEquals("noop", e.get(1).getControl());
        assertNotNull(e.get(2).getMessage());
        assertEquals(2, p.getLastArrayId());
        assertThrows(IllegalStateException.class, () -> new WebChannelParser().feed("<html>"));
    }

    @Test
    void snapshotDiffReportsChanges() {
        Map<String, DocumentSnapshot> prev = new LinkedHashMap<String, DocumentSnapshot>();
        prev.put("a", new DocumentSnapshot("a", new HashMap<String, Object>(), null, "1"));
        prev.put("b", new DocumentSnapshot("b", new HashMap<String, Object>(), null, "1"));
        List<DocumentSnapshot> cur = new ArrayList<DocumentSnapshot>();
        cur.add(new DocumentSnapshot("a", new HashMap<String, Object>(), null, "2"));
        cur.add(new DocumentSnapshot("c", new HashMap<String, Object>(), null, "1"));
        QuerySnapshot s = QuerySnapshot.diff(prev, cur, true);
        assertEquals("c", s.getAdded().get(0).getName());
        assertEquals("a", s.getModified().get(0).getName());
        assertEquals("b", s.getRemoved().get(0).getName());
        assertTrue(s.isFromPolling());
        assertTrue(QuerySnapshot.diff(prev, new ArrayList<DocumentSnapshot>(prev.values()), false).hasNoChanges());
    }

    private static String frame(String json) {
        return json.length() + "\n" + json;
    }

    private static final String DOC = "{\"name\":\"projects/p/databases/(default)/documents/c/d\","
            + "\"fields\":{\"v\":{\"integerValue\":\"%s\"}},\"updateTime\":\"%s\"}";

    private static String doc(int v, String time) {
        return DOC.replace("%s\"}},", v + "\"}},").replace("\"updateTime\":\"%s\"", "\"updateTime\":\"" + time + "\"");
    }

    @Test
    void channelDeliversSnapshotsThenFallsBackToPollingAndRecovers() {
        FakeTransport t = new FakeTransport();
        FakeScheduler s = new FakeScheduler();
        RecordingListener l = new RecordingListener();
        Firestore db = new Firestore("p");
        db.setTransport(t);
        ListenController c = new ListenController(db, "c/d", null, l);
        c.setScheduler(s);
        c.setTimings(1000, 5000, 200, 800);

        // Handshake, then one back channel carrying the initial state.
        t.answer(200, frame("[[0,[\"c\",\"SID\",\"\",8,12,30000]]]"), "gs1");
        t.answer(200, frame("[[1,[{\"targetChange\":{\"targetChangeType\":\"ADD\",\"targetIds\":[1]}}]],"
                + "[2,[{\"documentChange\":{\"document\":" + doc(1, "t1") + ",\"targetIds\":[1]}}]],"
                + "[3,[{\"targetChange\":{\"targetChangeType\":\"CURRENT\",\"targetIds\":[1]}}]],"
                + "[4,[{\"targetChange\":{\"readTime\":\"t1\"}}]]]"));
        c.start();
        assertTrue(t.requests.get(0)[1].contains("/google.firestore.v1.Firestore/Listen/channel?database=projects%2Fp"),
                t.requests.get(0)[1]);
        assertTrue(t.requests.get(0)[2].startsWith("count=1&ofs=0&req0___data__="));
        assertTrue(t.requests.get(1)[1].contains("gsessionid=gs1&RID=rpc&SID=SID&AID=0&CI=1"), t.requests.get(1)[1]);
        assertTrue(t.requests.get(2)[1].contains("AID=4"), t.requests.get(2)[1]);
        assertTrue(c.isLive());
        assertEquals(1, l.snaps.size());
        assertEquals(Long.valueOf(1), l.snaps.get(0).getDocuments().get(0).get("v"));
        assertFalse(l.snaps.get(0).isFromPolling());

        // The third back channel is still open; let it stall.
        assertEquals(1, t.pending.size());
        t.answer(200, "{\"name\":\"projects/p/databases/(default)/documents/c/d\","
                + "\"fields\":{\"v\":{\"integerValue\":\"2\"}},\"updateTime\":\"t2\"}");
        s.run(5000);
        assertFalse(c.isLive());
        assertTrue(c.isPolling());
        assertEquals(1, l.errors.size());
        assertEquals(2, l.snaps.size());
        assertTrue(l.snaps.get(1).isFromPolling());
        assertEquals(1, l.snaps.get(1).getModified().size());

        // A stale answer from the stalled request is ignored.
        t.pending.get(0).onResponse(200, StringUtil.getBytes(frame("[[5,[\"noop\"]]]")), new HashMap<String, String>());
        assertEquals(2, l.snaps.size());

        // Unchanged poll: no callback.
        t.answer(200, "{\"name\":\"projects/p/databases/(default)/documents/c/d\","
                + "\"fields\":{\"v\":{\"integerValue\":\"2\"}},\"updateTime\":\"t2\"}");
        s.run(1000);
        assertEquals(2, l.snaps.size());

        // Channel retry fails: backoff doubles, polling continues.
        t.answer(503, "down");
        s.run(200);
        assertEquals(800, c.getBackoff());
        assertTrue(s.has(400));
        assertTrue(c.isPolling());

        // Next retry succeeds: polling stops and the channel is live again.
        t.answer(200, frame("[[0,[\"c\",\"SID2\",\"\",8,12,30000]]]"), "gs2");
        s.run(400);
        assertTrue(c.isLive());
        assertFalse(c.isPolling());
        assertFalse(s.has(1000));
        // The handshake alone does not reset the backoff; a back channel
        // that delivers does.
        assertEquals(800, c.getBackoff());
        t.pending.get(t.pending.size() - 1).onResponse(200, StringUtil.getBytes(frame("[[1,[\"noop\"]]]")), new HashMap<String, String>());
        assertEquals(200, c.getBackoff());

        c.remove();
        assertTrue(s.tasks.isEmpty());
        int before = l.snaps.size();
        t.pending.get(t.pending.size() - 1).onResponse(200, StringUtil.getBytes(frame("[[1,[\"noop\"]]]")), new HashMap<String, String>());
        assertEquals(before, l.snaps.size());
    }

    @Test
    void queryListenerPollsWhenHandshakeIsRefused() {
        FakeTransport t = new FakeTransport();
        FakeScheduler s = new FakeScheduler();
        RecordingListener l = new RecordingListener();
        Firestore db = new Firestore("p");
        db.setTransport(t);
        ListenController c = new ListenController(db, null, Query.collection("c"), l);
        c.setScheduler(s);
        c.setTimings(1000, 5000, 200, 800);
        t.answer(404, "not here");
        t.answer(200, "[{\"document\":" + doc(1, "t1") + "}]");
        c.start();
        assertTrue(t.requests.get(0)[2].contains("structuredQuery"));
        assertTrue(t.requests.get(1)[1].endsWith(":runQuery"));
        assertEquals(1, l.snaps.size());
        assertEquals(1, l.snaps.get(0).getAdded().size());
        assertTrue(s.has(1000));
        assertTrue(s.has(200));
    }
}
