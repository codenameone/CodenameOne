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
package com.codename1.cloud.supabase;

import com.codename1.junit.UITestBase;
import com.codename1.ui.CN;
import com.codename1.util.StringUtil;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

class SupabaseRealtimeResilienceTest extends UITestBase {

    static final class FakeConn implements SupabaseRealtime.Connection {
        final List<String> sent = new ArrayList<String>();
        boolean closed;

        public void send(String text) {
            sent.add(text);
        }

        public void close() {
            closed = true;
        }

        String last() {
            return sent.isEmpty() ? "" : sent.get(sent.size() - 1);
        }
    }

    static final class FakeConnector implements SupabaseRealtime.Connector {
        final List<FakeConn> opened = new ArrayList<FakeConn>();

        public SupabaseRealtime.Connection open(SupabaseRealtime rt, String url) {
            FakeConn c = new FakeConn();
            opened.add(c);
            return c;
        }
    }

    static final class ZeroRandom extends Random {
        @Override
        public int nextInt(int n) {
            return 0;
        }
    }

    private static final SupabaseRealtime.ChangeListener NOOP = new SupabaseRealtime.ChangeListener() {
        public void onChange(String type, Map<String, Object> record, Map<String, Object> old) {
        }
    };

    private Supabase client() {
        Supabase s = new Supabase("https://abc.supabase.co", "anon");
        s.auth().setSession(null);
        return s;
    }

    @Test
    void onlyTheCurrentSocketCountsAndOneReconnectIsPending() {
        SupabaseRealtime rt = client().realtime();
        FakeConnector fc = new FakeConnector();
        rt.setConnector(fc);
        rt.channel("room").onPostgresChanges("*", "public", "t", null, NOOP).subscribe();
        assertEquals(1, fc.opened.size());
        FakeConn c1 = fc.opened.get(0);
        rt.onConnected(c1);
        assertTrue(c1.last().contains("phx_join"));

        // Error then close from the same socket: one reconnect, not two.
        rt.onLost(c1);
        assertTrue(rt.hasPendingReconnect());
        rt.onLost(c1);
        assertTrue(rt.hasPendingReconnect());
        rt.reconnect();
        assertEquals(2, fc.opened.size());
        FakeConn c2 = fc.opened.get(1);
        rt.onConnected(c2);

        // A late close from the old socket must not kill the live one.
        rt.onLost(c1);
        assertFalse(rt.hasPendingReconnect());
        rt.onConnected(c1);
        rt.sendHeartbeat();
        assertTrue(c2.last().contains("heartbeat"));
        assertFalse(c1.last().contains("heartbeat"));

        // Nothing happens after disconnect.
        rt.disconnect();
        assertTrue(c2.closed);
        rt.onLost(c2);
        assertFalse(rt.hasPendingReconnect());
        assertEquals(2, fc.opened.size());
    }

    @Test
    void backoffIsExponentialCappedAndResetByAJoinReply() {
        SupabaseRealtime rt = client().realtime();
        rt.setRandom(new ZeroRandom());
        int[] expected = {500, 1000, 2000, 4000, 8000, 16000, 30000, 30000, 30000};
        for (int i = 0; i < expected.length; i++) {
            assertEquals(expected[i], rt.nextDelay(), "attempt " + i);
        }
        rt.onMessage("{\"topic\":\"realtime:room\",\"event\":\"phx_reply\",\"payload\":{\"status\":\"error\"}}");
        assertEquals(30000, rt.nextDelay());
        rt.onMessage("{\"topic\":\"realtime:room\",\"event\":\"phx_reply\",\"payload\":{\"status\":\"ok\"}}");
        assertEquals(500, rt.nextDelay());

        SupabaseRealtime jittered = client().realtime();
        for (int i = 0; i < 20; i++) {
            int d = jittered.nextDelay();
            assertTrue(d >= 500 && d <= SupabaseRealtime.MAX_BACKOFF_MS, "delay " + d);
        }
    }

    @Test
    void socketEventsFromABackgroundThreadReachListenersOnTheEdt() throws Exception {
        final SupabaseRealtime rt = client().realtime();
        final FakeConn c = new FakeConn();
        rt.setConnection(c);
        final List<Boolean> onEdt = new ArrayList<Boolean>();
        rt.channel("room").onPostgresChanges("INSERT", "public", "messages", null,
                new SupabaseRealtime.ChangeListener() {
                    public void onChange(String type, Map<String, Object> record, Map<String, Object> old) {
                        onEdt.add(Boolean.valueOf(CN.isEdt()));
                    }
                }).subscribe();
        Thread t = new Thread(new Runnable() {
            public void run() {
                rt.post(c, SupabaseRealtime.EVENT_TEXT, "{\"topic\":\"realtime:room\",\"event\":\"postgres_changes\","
                        + "\"payload\":{\"data\":{\"type\":\"INSERT\",\"schema\":\"public\",\"table\":\"messages\",\"record\":{}}}}");
            }
        });
        t.start();
        t.join();
        flushSerialCalls();
        assertEquals(1, onEdt.size());
        assertTrue(onEdt.get(0).booleanValue());
    }

    @Test
    void aRefreshedSessionPushesTheTokenToJoinedChannels() {
        Supabase s = client();
        SupabaseRealtime rt = s.realtime();
        FakeConn c = new FakeConn();
        rt.setConnection(c);
        rt.channel("room").onPostgresChanges("*", "public", "t", null, NOOP).subscribe();
        s.auth().setSession(new SupabaseSession("fresh-token", "r", 0L, "u", "e@example.com"));
        assertTrue(c.last().contains("\"access_token\""), c.last());
        assertTrue(c.last().contains("fresh-token"), c.last());
        assertTrue(c.last().contains("realtime:room"), c.last());
        s.auth().setSession(null);
        rt.disconnect();
    }

    static final class Recorder implements SupabaseRealtime.ChangeListener {
        final List<Object> got = new ArrayList<Object>();

        public void onChange(String type, Map<String, Object> record, Map<String, Object> old) {
            got.add(record.get("user_id"));
        }
    }

    private static String change(String schema, String ids, int userId) {
        return "{\"topic\":\"realtime:room\",\"event\":\"postgres_changes\",\"payload\":{\"data\":"
                + "{\"type\":\"INSERT\",\"schema\":\"" + schema + "\",\"table\":\"messages\","
                + (ids == null ? "" : "\"ids\":" + ids + ",")
                + "\"record\":{\"user_id\":" + userId + "}}}}";
    }

    @Test
    void filteredBindingsOnOneChannelReceiveOnlyTheirOwnRows() {
        SupabaseRealtime rt = client().realtime();
        FakeConn c = new FakeConn();
        rt.setConnection(c);
        Recorder one = new Recorder();
        Recorder two = new Recorder();
        rt.channel("room")
                .onPostgresChanges("INSERT", "public", "messages", "user_id=eq.1", one)
                .onPostgresChanges("INSERT", "public", "messages", "user_id=eq.2", two)
                .subscribe();
        String joinRef = String.valueOf(com.codename1.cloud.CloudHttp.parseJson(
                StringUtil.getBytes(c.last())).get("ref"));
        // Before the reply assigns ids nothing filtered can be delivered.
        rt.onMessage(change("public", "[11]", 1));
        assertTrue(one.got.isEmpty());
        rt.onMessage("{\"topic\":\"realtime:room\",\"event\":\"phx_reply\",\"ref\":\"" + joinRef + "\","
                + "\"payload\":{\"status\":\"ok\",\"response\":{\"postgres_changes\":["
                + "{\"id\":11,\"event\":\"INSERT\",\"schema\":\"public\",\"table\":\"messages\"},"
                + "{\"id\":22,\"event\":\"INSERT\",\"schema\":\"public\",\"table\":\"messages\"}]}}}");
        rt.onMessage(change("public", "[11]", 1));
        rt.onMessage(change("public", "[22]", 2));
        rt.onMessage(change("public", "[33]", 3));
        // No ids: a filtered binding cannot be judged locally, so neither gets it.
        rt.onMessage(change("public", null, 1));
        assertEquals(1, one.got.size());
        assertEquals(1, two.got.size());
        assertEquals("1", String.valueOf(one.got.get(0)));
        assertEquals("2", String.valueOf(two.got.get(0)));
        rt.disconnect();
    }

    @Test
    void anUnfilteredBindingWithoutIdsMatchesSchemaExactly() {
        SupabaseRealtime rt = client().realtime();
        FakeConn c = new FakeConn();
        rt.setConnection(c);
        Recorder r = new Recorder();
        rt.channel("room").onPostgresChanges("INSERT", "public", "messages", null, r).subscribe();
        rt.onMessage(change("private", null, 1));
        assertTrue(r.got.isEmpty());
        rt.onMessage(change("public", null, 2));
        assertEquals(1, r.got.size());
        rt.disconnect();
    }
}
