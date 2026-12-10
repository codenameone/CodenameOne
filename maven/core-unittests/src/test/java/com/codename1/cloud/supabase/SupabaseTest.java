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

import com.codename1.cloud.CloudHttp;
import com.codename1.cloud.CloudHttpTransport;
import com.codename1.junit.UITestBase;
import com.codename1.util.StringUtil;
import com.codename1.util.SuccessCallback;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class SupabaseTest extends UITestBase {

    static final class FakeTransport implements CloudHttpTransport {
        final List<Object[]> requests = new ArrayList<Object[]>();
        final List<Object[]> answers = new ArrayList<Object[]>();

        FakeTransport answer(int status, String body) {
            answers.add(new Object[]{Integer.valueOf(status), body});
            return this;
        }

        @Override
        public void send(String method, String url, Map<String, String> headers, byte[] body, Handler handler) {
            requests.add(new Object[]{method, url, headers, body == null ? null : StringUtil.newString(body)});
            Object[] a = answers.remove(0);
            handler.onResponse(((Integer) a[0]).intValue(), StringUtil.getBytes((String) a[1]),
                    new HashMap<String, String>());
        }

        String url(int i) {
            return (String) requests.get(i)[1];
        }

        Map<String, String> headers(int i) {
            return (Map<String, String>) requests.get(i)[2];
        }
    }

    private Supabase client(FakeTransport t) {
        Supabase s = new Supabase("https://abc.supabase.co/", "anon");
        s.setTransport(t);
        s.auth().setSession(null);
        return s;
    }

    @Test
    void selectQueryString() {
        Supabase s = client(new FakeTransport());
        String url = s.from("countries").select("id,name").eq("continent", "Europe").gt("pop", 5)
                .neq("name", "X").lt("area", 10).like("name", "D*").order("name", true).order("id", false)
                .range(10, 19).buildUrl();
        assertEquals("https://abc.supabase.co/rest/v1/countries?select=id%2Cname&continent=eq.Europe&pop=gt.5"
                + "&name=neq.X&area=lt.10&name=like.D%2A&order=name.asc,id.desc&limit=10&offset=10", url);
    }

    @Test
    void inQuotesSpecialValues() {
        Supabase s = client(new FakeTransport());
        String url = s.from("t").in("name", "a", "b,c").buildUrl();
        assertTrue(url.endsWith("name=in.%28a%2C%22b%2Cc%22%29"), url);
    }

    @Test
    void writesSetPreferAndBody() {
        FakeTransport t = new FakeTransport().answer(201, "[{\"id\":1,\"name\":\"Denmark\"}]");
        Supabase s = client(t);
        Map<String, Object> row = new HashMap<String, Object>();
        row.put("name", "Denmark");
        final List<Map<String, Object>>[] got = new List[1];
        s.from("countries").upsert(row, "name").returning(true).execute()
                .ready(new SuccessCallback<List<Map<String, Object>>>() {
                    public void onSucess(List<Map<String, Object>> v) {
                        got[0] = v;
                    }
                });
        assertEquals("POST", t.requests.get(0)[0]);
        assertEquals("return=representation,resolution=merge-duplicates", t.headers(0).get("Prefer"));
        assertTrue(t.url(0).contains("on_conflict=name"));
        assertEquals("anon", t.headers(0).get("apikey"));
        assertEquals("Bearer anon", t.headers(0).get("Authorization"));
        assertEquals(1, got[0].size());
        assertEquals("Denmark", got[0].get(0).get("name"));

        PostgrestQuery del = s.from("countries").delete().eq("id", 3);
        assertEquals("DELETE", del.getMethod());
        assertEquals("return=minimal", del.buildHeaders().get("Prefer"));
        assertEquals("https://abc.supabase.co/rest/v1/countries?id=eq.3", del.buildUrl());
    }

    @Test
    void signInPersistsSessionAndUsesToken() {
        FakeTransport t = new FakeTransport()
                .answer(200, "{\"access_token\":\"A1\",\"refresh_token\":\"R1\",\"expires_in\":3600,"
                        + "\"user\":{\"id\":\"u1\",\"email\":\"a@b.c\"}}")
                .answer(200, "[]");
        Supabase s = client(t);
        s.auth().signIn("a@b.c", "pw");
        assertTrue(t.url(0).endsWith("/auth/v1/token?grant_type=password"));
        assertEquals("u1", s.auth().getSession().getUserId());

        Supabase again = new Supabase("https://abc.supabase.co", "anon");
        assertEquals("A1", again.auth().getSession().getAccessToken());
        assertEquals("R1", again.auth().getSession().getRefreshToken());

        s.from("t").execute();
        assertEquals("Bearer A1", t.headers(1).get("Authorization"));
        s.auth().setSession(null);
    }

    static final class DeferredTransport implements CloudHttpTransport {
        final List<Handler> pending = new ArrayList<Handler>();

        @Override
        public void send(String method, String url, Map<String, String> headers, byte[] body, Handler handler) {
            pending.add(handler);
        }

        void answer(int i, int status, String body) {
            pending.get(i).onResponse(status, StringUtil.getBytes(body), new HashMap<String, String>());
        }
    }

    @Test
    void refreshInFlightDoesNotUndoSignOutOrSignIn() {
        DeferredTransport t = new DeferredTransport();
        Supabase s = new Supabase("https://abc.supabase.co/", "anon");
        s.setTransport(t);
        s.auth().setSession(new SupabaseSession("OLD", "R1", 10, "u1", null));
        s.auth().refresh();
        s.auth().signOut();
        t.answer(0, 200, "{\"access_token\":\"A2\",\"refresh_token\":\"R2\",\"expires_in\":3600}");
        assertNull(s.auth().getSession(), "a late refresh must not sign the user back in");

        s.auth().setSession(new SupabaseSession("OLD", "R1", 10, "u1", null));
        s.auth().refresh();
        s.auth().signIn("b@b.c", "pw");
        int signInIndex = t.pending.size() - 1;
        t.answer(signInIndex, 200, "{\"access_token\":\"B1\",\"refresh_token\":\"RB\",\"expires_in\":3600}");
        // the stale refresh fails with 401: it must not wipe the fresh sign in
        t.answer(signInIndex - 1, 401, "{\"error\":\"invalid_grant\"}");
        assertEquals("B1", s.auth().getSession().getAccessToken());
        s.auth().setSession(null);
    }

    @Test
    void expiredSessionRefreshesFirst() {
        FakeTransport t = new FakeTransport()
                .answer(200, "{\"access_token\":\"A2\",\"refresh_token\":\"R2\",\"expires_in\":3600}")
                .answer(200, "[]");
        Supabase s = client(t);
        s.auth().setSession(new SupabaseSession("OLD", "R1", 10, "u1", null));
        s.from("t").execute();
        assertTrue(t.url(0).endsWith("grant_type=refresh_token"));
        assertTrue(((String) t.requests.get(0)[3]).contains("R1"));
        assertEquals("Bearer A2", t.headers(1).get("Authorization"));
        s.auth().setSession(null);
    }

    @Test
    void unauthorizedRefreshesAndRetries() {
        long future = System.currentTimeMillis() / 1000 + 3600;
        FakeTransport t = new FakeTransport()
                .answer(401, "{\"message\":\"JWT expired\"}")
                .answer(200, "{\"access_token\":\"A3\",\"refresh_token\":\"R3\",\"expires_in\":3600}")
                .answer(200, "[{\"id\":1}]");
        Supabase s = client(t);
        s.auth().setSession(new SupabaseSession("STALE", "R1", future, "u1", null));
        final int[] rows = {-1};
        s.from("t").execute().ready(new SuccessCallback<List<Map<String, Object>>>() {
            public void onSucess(List<Map<String, Object>> v) {
                rows[0] = v.size();
            }
        });
        assertEquals(3, t.requests.size());
        assertEquals("Bearer A3", t.headers(2).get("Authorization"));
        assertEquals(1, rows[0]);
        s.auth().setSession(null);
    }

    @Test
    void storageUrls() {
        Supabase s = client(new FakeTransport());
        assertEquals("https://abc.supabase.co/storage/v1/object/public/avatars/u%201/me.png",
                s.storage().getPublicUrl("avatars", "u 1/me.png"));
    }

    @Test
    void realtimeJoinAndDispatch() {
        Supabase s = client(new FakeTransport());
        SupabaseRealtime rt = s.realtime();
        assertEquals("wss://abc.supabase.co/realtime/v1/websocket?apikey=anon&vsn=1.0.0", rt.socketUrl());
        final List<String> sent = new ArrayList<String>();
        rt.setConnection(new SupabaseRealtime.Connection() {
            public void send(String text) {
                sent.add(text);
            }

            public void close() {
            }
        });
        final List<String> got = new ArrayList<String>();
        rt.channel("room").onPostgresChanges("INSERT", "public", "messages", null,
                new SupabaseRealtime.ChangeListener() {
                    public void onChange(String type, Map<String, Object> record, Map<String, Object> old) {
                        got.add(type + ":" + record.get("text"));
                    }
                }).subscribe();
        Map<String, Object> join = CloudHttp.parseJson(StringUtil.getBytes(sent.get(0)));
        assertEquals("phx_join", join.get("event"));
        assertEquals("realtime:room", join.get("topic"));
        assertTrue(sent.get(0).contains("postgres_changes"));

        rt.onMessage("{\"topic\":\"realtime:room\",\"event\":\"postgres_changes\",\"payload\":{\"data\":"
                + "{\"type\":\"INSERT\",\"schema\":\"public\",\"table\":\"messages\",\"record\":{\"text\":\"hi\"}}}}");
        rt.onMessage("{\"topic\":\"realtime:room\",\"event\":\"postgres_changes\",\"payload\":{\"data\":"
                + "{\"type\":\"DELETE\",\"schema\":\"public\",\"table\":\"messages\",\"old_record\":{\"id\":1}}}}");
        assertEquals(1, got.size());
        assertEquals("INSERT:hi", got.get(0));
        rt.sendHeartbeat();
        assertTrue(sent.get(sent.size() - 1).contains("heartbeat"));
        rt.disconnect();
    }

    @Test
    void inQuotesBackslashValues() {
        Supabase s = client(new FakeTransport());
        String url = s.from("t").in("name", "a\\b").buildUrl();
        assertTrue(url.endsWith("name=in.%28%22a%5C%5Cb%22%29"), url);
    }
}
