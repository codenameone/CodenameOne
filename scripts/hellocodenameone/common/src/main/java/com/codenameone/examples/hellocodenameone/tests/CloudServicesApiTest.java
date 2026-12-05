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
package com.codenameone.examples.hellocodenameone.tests;

import com.codename1.cloud.CloudHttpTransport;
import com.codename1.cloud.firebase.DocumentSnapshot;
import com.codename1.cloud.firebase.FirebaseStorage;
import com.codename1.cloud.firebase.Firestore;
import com.codename1.cloud.firebase.ListenerRegistration;
import com.codename1.cloud.firebase.Query;
import com.codename1.cloud.firebase.QuerySnapshot;
import com.codename1.cloud.firebase.SnapshotListener;
import com.codename1.cloud.firebase.WebChannelParser;
import com.codename1.cloud.supabase.Supabase;
import com.codename1.maps.places.GooglePlacesProvider;
import com.codename1.maps.places.PhotonPlacesProvider;
import com.codename1.maps.places.PlaceDetails;
import com.codename1.maps.places.PlacePrediction;
import com.codename1.util.StringUtil;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/// Firestore, Firebase Storage, Supabase and the places providers on the
/// device's own VM, each over a fake transport that answers from a script of
/// canned responses: no request leaves the device.
public class CloudServicesApiTest extends BaseTest {

    /// Firestore transport answering from a queue of canned responses. With
    /// the queue empty a request stays open, as a stalled long poll would.
    private static final class ScriptedFirestore implements CloudHttpTransport {
        final List<String[]> requests = new ArrayList<String[]>();
        private final List<Object[]> answers = new ArrayList<Object[]>();

        ScriptedFirestore answer(int status, String body) {
            answers.add(new Object[]{Integer.valueOf(status), body});
            return this;
        }

        String lastUrl() {
            return requests.get(requests.size() - 1)[1];
        }

        String lastBody() {
            return requests.get(requests.size() - 1)[2];
        }

        @Override
        public void send(String method, String url, Map<String, String> headers, byte[] bodyBytes, CloudHttpTransport.Handler handler) {
            String body = bodyBytes == null ? null : StringUtil.newString(bodyBytes);
            requests.add(new String[]{method, url, String.valueOf(body)});
            if (answers.isEmpty()) {
                return;
            }
            Object[] a = answers.remove(0);
            handler.onResponse(((Integer) a[0]).intValue(), StringUtil.getBytes(String.valueOf(a[1])), new HashMap<String, String>());
        }
    }

    /// Byte transport for Storage, Supabase and the places providers.
    private static final class ScriptedHttp implements CloudHttpTransport {
        final List<String> urls = new ArrayList<String>();
        final List<Map<String, String>> headers = new ArrayList<Map<String, String>>();
        private final List<Object[]> answers = new ArrayList<Object[]>();

        ScriptedHttp answer(int status, String body) {
            answers.add(new Object[]{Integer.valueOf(status), body});
            return this;
        }

        @Override
        public void send(String method, String url, Map<String, String> h, byte[] body, Handler handler) {
            urls.add(url);
            headers.add(h);
            Object[] a = answers.remove(0);
            handler.onResponse(((Integer) a[0]).intValue(), StringUtil.getBytes(String.valueOf(a[1])),
                    new HashMap<String, String>());
        }
    }

    private static final class Recorder implements SnapshotListener {
        final List<QuerySnapshot> snaps = new ArrayList<QuerySnapshot>();

        @Override
        public void onSnapshot(QuerySnapshot snapshot) {
            snaps.add(snapshot);
        }

        @Override
        public void onError(Throwable error) {
        }
    }

    private static final String SF = "{\"name\":\"projects/proj/databases/(default)/documents/cities/SF\","
            + "\"fields\":{\"name\":{\"stringValue\":\"SF\"},\"pop\":{\"integerValue\":\"870000\"}},"
            + "\"updateTime\":\"2026-06-01T00:00:00Z\"}";

    @Override
    public boolean runTest() {
        try {
            firestoreRest();
            webChannelFrames();
            pollingFallback();
            storage();
            supabase();
            places();
        } catch (Throwable t) {
            fail("cloud services API failed: " + t);
            return false;
        }
        done();
        return true;
    }

    private void firestoreRest() {
        ScriptedFirestore t = new ScriptedFirestore();
        Firestore db = new Firestore("proj");
        db.setTransport(t);
        db.setApiKey("KEY");

        Map<String, Object> data = new LinkedHashMap<String, Object>();
        data.put("name", "SF");
        data.put("pop", Integer.valueOf(870000));
        t.answer(200, SF);
        db.set("cities/SF", data).get();
        assertEqual("PATCH", t.requests.get(0)[0], "set is a PATCH");
        assertBool(t.lastBody().contains("\"integerValue\":\"870000\""), "set encodes the integer");

        t.answer(200, SF);
        DocumentSnapshot sf = db.get("cities/SF").get();
        assertEqual("https://firestore.googleapis.com/v1/projects/proj/databases/(default)/documents/cities/SF?key=KEY",
                t.lastUrl(), "get URL");
        assertEqual("SF", sf.getId(), "document id");
        assertEqual("SF", String.valueOf(sf.get("name")), "string field");
        assertEqual("870000", String.valueOf(sf.get("pop")), "integer field");

        t.answer(404, "{}");
        assertBool(!db.get("cities/none").get().exists(), "missing document");

        t.answer(200, "[{\"readTime\":\"x\"},{\"document\":" + SF + "}]");
        List<DocumentSnapshot> found = db.runQuery(Query.collection("cities")
                .where("pop", ">", Integer.valueOf(5)).orderBy("pop", false).limit(10)).get();
        assertBool(t.lastUrl().contains(":runQuery"), "query URL");
        assertBool(t.lastBody().contains("\"GREATER_THAN\""), "query filter");
        assertEqual(1, found.size(), "query result");
    }

    private void webChannelFrames() {
        WebChannelParser p = new WebChannelParser();
        String f1 = "[[0,[\"c\",\"SID1\",\"\",8,12]]]";
        String f2 = "[[1,[\"noop\"]],[2,[{\"targetChange\":{}}]]]";
        String all = f1.length() + "\n" + f1 + f2.length() + "\n" + f2;
        assertEqual(0, p.feed(all.substring(0, 5)).size(), "partial length prefix");
        assertEqual(0, p.feed(all.substring(5, 20)).size(), "partial frame");
        List<WebChannelParser.Entry> e = p.feed(all.substring(20));
        assertEqual(3, e.size(), "three entries");
        assertEqual("c", e.get(0).getControl(), "control entry");
        assertEqual("SID1", String.valueOf(e.get(0).getPayload().get(1)), "session id");
        assertEqual("noop", e.get(1).getControl(), "noop entry");
        assertBool(e.get(2).getMessage() != null, "message entry");
        assertEqual(2L, p.getLastArrayId(), "last array id");
    }

    private void pollingFallback() {
        ScriptedFirestore t = new ScriptedFirestore();
        Firestore db = new Firestore("proj");
        db.setTransport(t);
        // The channel handshake is refused, so the listener polls instead.
        t.answer(404, "not here");
        t.answer(200, "[{\"document\":" + SF + "}]");
        Recorder r = new Recorder();
        ListenerRegistration reg = db.addSnapshotListener(Query.collection("cities"), r);
        try {
            assertBool(t.requests.get(0)[2].contains("structuredQuery"), "handshake carries the query");
            assertBool(t.requests.get(1)[1].endsWith(":runQuery"), "fallback polls with runQuery");
            assertEqual(1, r.snaps.size(), "one polled snapshot");
            assertBool(r.snaps.get(0).isFromPolling(), "snapshot from polling");
            assertEqual(1, r.snaps.get(0).getAdded().size(), "document added");
        } finally {
            reg.remove();
        }
    }

    private void storage() {
        ScriptedHttp t = new ScriptedHttp()
                .answer(200, "{\"name\":\"a/b c.txt\",\"size\":\"3\"}")
                .answer(200, "abc");
        FirebaseStorage s = new FirebaseStorage("p.appspot.com");
        s.setTransport(t);
        Map<String, Object> meta = s.upload("a/b c.txt", new byte[]{1, 2, 3}, "text/plain").get();
        assertEqual("https://firebasestorage.googleapis.com/v0/b/p.appspot.com/o?uploadType=media&name=a%2Fb%20c.txt",
                t.urls.get(0), "upload URL");
        assertEqual("text/plain", t.headers.get(0).get("Content-Type"), "content type");
        assertEqual("a/b c.txt", String.valueOf(meta.get("name")), "uploaded name");
        assertEqual(3, s.download("a/b c.txt").get().length, "downloaded bytes");
        assertBool(t.urls.get(1).endsWith("?alt=media"), "download asks for media");
    }

    private void supabase() {
        ScriptedHttp t = new ScriptedHttp()
                .answer(200, "[{\"id\":1,\"name\":\"Denmark\"},{\"id\":2,\"name\":\"Norway\"}]")
                .answer(200, "xyz");
        Supabase s = new Supabase("https://abc.supabase.co", "anon");
        s.setTransport(t);
        List<Map<String, Object>> rows = s.from("countries").select("id,name").eq("continent", "Europe")
                .order("name", true).execute().get();
        assertEqual("https://abc.supabase.co/rest/v1/countries?select=id%2Cname&continent=eq.Europe&order=name.asc",
                t.urls.get(0), "PostgREST URL");
        assertEqual("anon", t.headers.get(0).get("apikey"), "API key header");
        assertEqual(2, rows.size(), "two rows");
        assertEqual("Norway", String.valueOf(rows.get(1).get("name")), "second row");
        assertEqual(3, s.storage().download("avatars", "me.png").get().length, "storage download");
        assertBool(t.urls.get(1).startsWith("https://abc.supabase.co/storage/v1/object/avatars/"), "storage URL");
        assertEqual("https://abc.supabase.co/storage/v1/object/public/avatars/me.png",
                s.storage().getPublicUrl("avatars", "me.png"), "public URL");
    }

    private void places() {
        ScriptedHttp t = new ScriptedHttp()
                .answer(200, "{\"suggestions\":[{\"placePrediction\":{\"placeId\":\"ChIJ1\","
                        + "\"text\":{\"text\":\"Golden Gate Bridge, SF\"},\"structuredFormat\":{"
                        + "\"mainText\":{\"text\":\"Golden Gate Bridge\"},"
                        + "\"secondaryText\":{\"text\":\"San Francisco, CA\"}}}},"
                        + "{\"queryPrediction\":{\"text\":{\"text\":\"golden gate park\"}}}]}")
                .answer(200, "{\"id\":\"ChIJ1\",\"displayName\":{\"text\":\"Golden Gate Bridge\"},"
                        + "\"formattedAddress\":\"Golden Gate Bridge, San Francisco, CA, USA\","
                        + "\"location\":{\"latitude\":37.8199,\"longitude\":-122.4783}}");
        GooglePlacesProvider g = new GooglePlacesProvider("KEY");
        g.setTransport(t);
        List<PlacePrediction> p = g.autocomplete("golden", "S1", null).get();
        assertEqual(1, p.size(), "query predictions are skipped");
        assertEqual("ChIJ1", p.get(0).getPlaceId(), "place id");
        assertEqual("San Francisco, CA", p.get(0).getSecondaryText(), "secondary text");
        PlaceDetails d = g.getDetails("ChIJ1", "S1").get();
        assertEqual("Golden Gate Bridge", d.getName(), "details name");
        assertEqual(37.8199, d.getLocation().getLatitude(), 1e-9, "details latitude");

        ScriptedHttp pt = new ScriptedHttp().answer(200, "{\"features\":[{\"geometry\":"
                + "{\"coordinates\":[13.38,52.51],\"type\":\"Point\"},\"properties\":{\"osm_id\":1,"
                + "\"osm_type\":\"N\",\"name\":\"Brandenburger Tor\",\"city\":\"Berlin\",\"country\":\"Germany\"}}]}");
        PhotonPlacesProvider photon = new PhotonPlacesProvider();
        photon.setTransport(pt);
        List<PlacePrediction> pp = photon.autocomplete("brand", null, null).get();
        assertEqual(1, pp.size(), "one photon feature");
        assertEqual("Brandenburger Tor", pp.get(0).getMainText(), "photon name");
        PlaceDetails pd = photon.getDetails(pp.get(0).getPlaceId(), null).get();
        assertEqual(52.51, pd.getLocation().getLatitude(), 1e-9, "photon latitude from coordinates");
    }
}
