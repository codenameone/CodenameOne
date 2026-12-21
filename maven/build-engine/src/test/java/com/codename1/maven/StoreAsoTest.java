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
package com.codename1.maven;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.codename1.build.SystemStreamLog;
import com.codename1.builders.BuildException;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.json.JSONObject;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class StoreAsoTest {
    private HttpServer server;
    private final List<String> requests = new ArrayList<String>();
    private String base;

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/appsec/7.0/aso/com.example.habit/keywords", ex -> {
            record(ex);
            reply(ex, 200, "{\"added\":[{\"term\":\"habit tracker\",\"rank\":2,\"difficulty\":40}]}");
        });
        server.createContext("/appsec/7.0/aso/com.example.habit/competitors", ex -> {
            record(ex);
            reply(ex, 200, "{\"title\":\"Big Rival\"}");
        });
        server.createContext("/appsec/7.0/aso/com.example.habit/insights", ex -> {
            record(ex);
            reply(ex, 200, "{\"app\":\"com.example.habit\",\"days\":30,\"keywordCount\":1,"
                    + "\"movedDown\":[{\"term\":\"mood journal\",\"store\":\"apple\",\"country\":\"us\",\"rank\":40,"
                    + "\"change\":-12}],\"demandRising\":[{\"term\":\"routine planner\",\"store\":\"apple\","
                    + "\"country\":\"us\",\"popularity\":56,\"demandChange\":15}],"
                    + "\"reviews\":{\"count\":2,\"unanswered\":1},"
                    + "\"funnel\":{\"days\":30,\"stores\":[{\"store\":\"apple\",\"state\":\"CONNECTED\","
                    + "\"stages\":[{\"stage\":\"impression\",\"count\":136065}]},{\"store\":\"google\","
                    + "\"state\":\"NOT_CONNECTED\",\"stages\":[{\"stage\":\"impression\",\"count\":null}]}]}}");
        });
        server.createContext("/appsec/7.0/aso/com.example.habit/funnel", ex -> {
            record(ex);
            reply(ex, 200, "{\"app\":\"com.example.habit\",\"days\":30,\"stores\":[{\"store\":\"apple\","
                    + "\"setup\":{\"state\":\"CONNECTED\"},\"series\":[{\"day\":\"2026-12-01\"}],"
                    + "\"stages\":[{\"stage\":\"impression\",\"count\":136065},"
                    + "{\"stage\":\"page_view\",\"count\":9660,\"conversion\":0.071},"
                    + "{\"stage\":\"download\",\"count\":1932,\"conversion\":0.2,\"belowTarget\":true},"
                    + "{\"stage\":\"first_open\",\"count\":1700,\"conversion\":0.88,\"provisional\":true},"
                    + "{\"stage\":\"goal:subscribe\",\"count\":85,\"conversion\":0.05}],"
                    + "\"biggestLeak\":{\"stage\":\"download\",\"from\":\"page_view\",\"rate\":0.2,"
                    + "\"target\":0.35,\"suggestion\":\"Rework the first screenshots.\"}},"
                    + "{\"store\":\"google\",\"setup\":{\"state\":\"NOT_CONNECTED\",\"guidance\":\"Grant the "
                    + "service account access.\"},\"stages\":[{\"stage\":\"impression\",\"count\":null,"
                    + "\"available\":false}]}]}");
        });
        server.createContext("/appsec/7.0/aso/com.example.other/insights", ex -> {
            record(ex);
            reply(ex, 404, "no such app; enroll it in analytics first");
        });
        server.start();
        base = "http://127.0.0.1:" + server.getAddress().getPort() + "/";
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    private void record(HttpExchange ex) throws IOException {
        requests.add(ex.getRequestMethod() + " " + ex.getRequestURI().getRawPath() + " "
                + ex.getRequestHeaders().getFirst("Authorization") + " " + read(ex.getRequestBody()));
    }

    private static String read(InputStream in) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int n;
        while ((n = in.read(buf)) > 0) {
            b.write(buf, 0, n);
        }
        return new String(b.toByteArray(), StandardCharsets.UTF_8);
    }

    private static void reply(HttpExchange ex, int code, String body) throws IOException {
        byte[] b = body.getBytes(StandardCharsets.UTF_8);
        ex.sendResponseHeaders(code, b.length);
        ex.getResponseBody().write(b);
        ex.close();
    }

    @Test
    void tracksTermsAndCompetitorsWithTheSignIn() throws BuildException {
        new StoreAso(new SystemStreamLog()).track(base, "jwt1", "com.example.habit", "ios", "US",
                StoreAso.list("habit tracker, ,streaks"), StoreAso.list("900"));
        assertEquals(2, requests.size());
        assertTrue(requests.get(0).startsWith("POST /appsec/7.0/aso/com.example.habit/keywords Bearer jwt1 "));
        JSONObject body = new JSONObject(requests.get(0).substring(requests.get(0).indexOf('{')));
        assertEquals("apple", body.getString("store"));
        assertEquals("us", body.getString("country"));
        assertEquals(Arrays.asList("habit tracker", "streaks"), body.getJSONArray("terms").toList());
        assertTrue(requests.get(1).contains("\"storeId\":\"900\""));
    }

    @Test
    void refusesNothingToTrackAndABadStore() {
        assertThrows(BuildException.class, () -> new StoreAso(new SystemStreamLog())
                .track(base, "t", "com.example.habit", "apple", "us", StoreAso.list(""), StoreAso.list(null)));
        assertThrows(BuildException.class, () -> StoreAso.store("windows"));
        assertTrue(requests.isEmpty());
    }

    @Test
    void reportWritesTheInsightsForTheAdvisor(@TempDir Path tmp) throws Exception {
        File out = tmp.resolve("cn1-aso/insights.json").toFile();
        JSONObject in = new StoreAso(new SystemStreamLog()).report(base, "jwt2", "com.example.habit", 30, out);
        assertTrue(requests.get(0).startsWith("GET /appsec/7.0/aso/com.example.habit/insights Bearer jwt2"));
        assertTrue(requests.get(1).startsWith("GET /appsec/7.0/aso/com.example.habit/funnel Bearer jwt2"),
                requests.toString());
        assertEquals(1, new JSONObject(new String(Files.readAllBytes(out.toPath()), StandardCharsets.UTF_8))
                .getInt("keywordCount"));
        List<String> lines = StoreAso.summary(in);
        assertTrue(lines.contains("  mood journal (apple/us): #40 (down 12)"), lines.toString());
        assertTrue(lines.contains("Reviews: 2 new, 1 unanswered"), lines.toString());
        assertTrue(lines.contains("  routine planner (apple/us): 56 (+15)"), lines.toString());
        assertTrue(lines.contains("Store funnel (apple):"), lines.toString());
        assertTrue(lines.contains("  Impressions 136,065 -> Product page views 9,660 (7.1%) -> Downloads 1,932 "
                + "(20%, below target) -> First opens 1,700 (88%, provisional) -> Goal subscribe 85 (5%)"),
                lines.toString());
        assertTrue(lines.contains("  Biggest leak: Product page views -> Downloads 20% (target 35%): "
                + "Rework the first screenshots."), lines.toString());
        assertTrue(lines.contains("  Not connected yet (NOT_CONNECTED): Grant the service account access."),
                lines.toString());
        assertTrue(!in.toString().contains("series"), "the daily series stays out of the advisor's file");
    }

    @Test
    void theCompactFunnelAloneStillSummarizes() {
        List<String> out = new ArrayList<String>();
        StoreAso.funnel(out, new JSONObject("{\"days\":30,\"stores\":[{\"store\":\"google\",\"state\":\"CONNECTED\","
                + "\"stages\":[{\"stage\":\"impression\",\"count\":null},{\"stage\":\"download\",\"count\":400},"
                + "{\"stage\":\"first_open\",\"count\":300,\"conversion\":0.75}]},{\"store\":\"apple\","
                + "\"state\":\"NOT_CONNECTED\",\"stages\":[]}]}"));
        assertEquals("  Impressions n/a -> Downloads 400 -> First opens 300 (75%)", out.get(1), out.toString());
        assertTrue(out.get(3).startsWith("  Not connected yet (NOT_CONNECTED): connect the store"), out.toString());
    }

    @Test
    void aSkippedFirstStageLeavesNoLeadingArrowAndNoStoresStillSaysSomething() {
        List<String> out = new ArrayList<String>();
        StoreAso.funnel(out, new JSONObject("{\"stores\":[{\"store\":\"google\",\"state\":\"CONNECTED\","
                + "\"stages\":[7,{\"stage\":\"download\",\"count\":400}]}]}"));
        assertEquals("  Downloads 400", out.get(1), out.toString());
        out.clear();
        StoreAso.funnel(out, new JSONObject("{\"days\":30,\"state\":\"NOT_CONNECTED\"}"));
        assertEquals(Arrays.asList("Store funnel: NOT_CONNECTED"), out);
        out.clear();
        StoreAso.funnel(out, new JSONObject("{\"days\":30}"));
        assertEquals(Arrays.asList("Store funnel: no store data yet"), out);
    }

    @Test
    void aLockedFunnelPointsAtThePlan() {
        List<String> out = new ArrayList<String>();
        StoreAso.funnel(out, new JSONObject("{\"locked\":true,\"requires\":\"enterprise\",\"reason\":\"x\"}"));
        assertEquals(Arrays.asList("Store funnel: on the Enterprise plan, see https://www.codenameone.com/pricing/"), out);
    }

    @Test
    void neverSendsTheTokenInClearAcrossANetwork() throws BuildException {
        assertThrows(BuildException.class, () -> StoreAso.requireSecure("http://cloud.example.com/appsec/7.0/aso/x"));
        StoreAso.requireSecure("https://cloud.example.com/appsec/7.0/aso/x");
        StoreAso.requireSecure("http://localhost:8080/x");
        // Checked before the token is resolved, so no sign-in starts for such a URL.
        assertThrows(BuildException.class, () -> StoreAso.checkBaseUrl("http://cloud.example.com"));
        StoreAso.checkBaseUrl(null);
    }

    @Test
    void aMissingEnrollmentSaysWhatToDo() {
        BuildException e = assertThrows(BuildException.class, () -> new StoreAso(new SystemStreamLog())
                .report(base, "t", "com.example.other", 0, null));
        assertTrue(e.getMessage().contains("Enroll the app in analytics"), e.getMessage());
    }
}
