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
import static org.junit.jupiter.api.Assertions.assertFalse;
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
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONObject;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class LaunchpadPublisherTest {
    private HttpServer server;
    private final List<String> requests = new ArrayList<String>();
    private final List<String> auth = new ArrayList<String>();
    private String base;
    private String existing = "";
    private String putStatus = "DRAFT";
    private String htmlAnswer;
    private boolean refusePublish;
    private boolean createRaced;
    private String racedStatus = "DRAFT";

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/appsec/7.0/launchpad/sites", ex -> {
            String body = body(ex);
            String path = ex.getRequestURI().getPath();
            requests.add(ex.getRequestMethod() + " " + path + " " + body);
            auth.add(ex.getRequestHeaders().getFirst("Authorization"));
            if (htmlAnswer != null) {
                byte[] b = htmlAnswer.getBytes(StandardCharsets.UTF_8);
                ex.getResponseHeaders().add("Content-Type", "text/html");
                ex.sendResponseHeaders(200, b.length);
                try (OutputStream os = ex.getResponseBody()) {
                    os.write(b);
                }
            } else if ("GET".equals(ex.getRequestMethod())) {
                reply(ex, 200, "{\"sites\":[" + existing + "]}");
            } else if (path.endsWith("/status") && refusePublish) {
                reply(ex, 403, "{\"message\":\"Confirm your email address before a site goes live.\"}");
            } else if (path.endsWith("/status")) {
                reply(ex, 200, "{\"id\":\"s1\",\"status\":\"LIVE\",\"url\":\"/launch/orbit\"}");
            } else if ("POST".equals(ex.getRequestMethod()) && createRaced) {
                // Another run created it after this one listed: the server's create says the slug is taken.
                existing = "{\"id\":\"s1\",\"slug\":\"orbit\",\"status\":\"" + racedStatus + "\"}";
                reply(ex, 409, "{\"message\":\"That address is taken; choose another slug.\"}");
            } else if ("POST".equals(ex.getRequestMethod())) {
                reply(ex, 201, "{\"id\":\"s1\",\"status\":\"DRAFT\",\"previewUrl\":\"/launch/orbit?preview=s1\"}");
            } else {
                reply(ex, new JSONObject(body).getJSONObject("spec").has("bad") ? 400 : 200,
                        new JSONObject(body).getJSONObject("spec").has("bad") ? "{\"message\":\"unknown block kind\"}"
                                : "{\"id\":\"s1\",\"status\":\"" + putStatus + "\",\"url\":\"/launch/orbit\","
                                        + "\"previewUrl\":\"/launch/orbit?preview=s1\"}");
            }
        });
        server.start();
        base = "http://127.0.0.1:" + server.getAddress().getPort();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    private static String body(HttpExchange ex) throws IOException {
        try (InputStream in = ex.getRequestBody()) {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) > -1) {
                bos.write(buf, 0, n);
            }
            return new String(bos.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    private static void reply(HttpExchange ex, int code, String json) throws IOException {
        byte[] b = json.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().add("Content-Type", "application/json");
        ex.sendResponseHeaders(code, b.length);
        try (OutputStream os = ex.getResponseBody()) {
            os.write(b);
        }
    }

    @Test
    void refusesToSendTheTokenOverPlainHttp() throws Exception {
        assertThrows(BuildException.class, () -> LaunchpadPublisher.baseUrl("http://cloud.example.com"));
        assertEquals("https://cloud.example.com", LaunchpadPublisher.baseUrl("https://cloud.example.com/"));
        assertEquals("http://127.0.0.1:8080", LaunchpadPublisher.baseUrl("http://127.0.0.1:8080"));
        assertEquals("http://localhost", LaunchpadPublisher.baseUrl("http://localhost"));
    }

    @Test
    void slugMustBeAString() throws Exception {
        File f = Files.createTempFile("site", ".json").toFile();
        Files.write(f.toPath(), "{\"slug\":123,\"spec\":{}}".getBytes(StandardCharsets.UTF_8));
        assertThrows(BuildException.class, () -> LaunchpadPublisher.read(f));
        f.delete();
    }

    @Test
    void aStarterFileAnotherRunWroteAfterTheCheckIsKept(@TempDir Path dir) throws Exception {
        Path path = dir.resolve("site.json");
        Files.write(path, "{\"mine\":true}".getBytes(StandardCharsets.UTF_8));
        // The other run writes its file between this run's exists() check and its write.
        File late = new File(path.toString()) {
            private static final long serialVersionUID = 1L;

            @Override
            public boolean exists() {
                return false;
            }
        };
        // True: this run stops too, so it never publishes a starter nobody has edited yet.
        assertTrue(new LaunchpadPublisher(new SystemStreamLog()).scaffold(late, "orbit", "Orbit"));
        assertEquals("{\"mine\":true}", new String(Files.readAllBytes(path), StandardCharsets.UTF_8));
    }

    @Test
    void aSuccessThatIsNotTheBuildCloudsAnswerFailsAsABuildError(@TempDir Path dir) throws Exception {
        File file = dir.resolve("site.json").toFile();
        Files.write(file.toPath(), "{\"slug\":\"orbit\",\"spec\":{}}".getBytes(StandardCharsets.UTF_8));
        // A -DbaseUrl pointing at a website, or a proxy's sign-in page: 200, and HTML.
        htmlAnswer = "<html><body>Sign in</body></html>";
        BuildException e = assertThrows(BuildException.class,
                () -> new LaunchpadPublisher(new SystemStreamLog()).publish(base, "t", file, null, false));
        assertTrue(e.getMessage().contains("baseUrl"), e.getMessage());
        assertEquals(1, requests.size(), "nothing is created from a listing that was not one: " + requests);
    }

    @Test
    void scaffoldsOnceThenCreatesThenUpdatesBySlug(@TempDir Path dir) throws Exception {
        File file = dir.resolve("launchpad/site.json").toFile();
        LaunchpadPublisher lp = new LaunchpadPublisher(new SystemStreamLog());
        assertTrue(lp.scaffold(file, "orbit", "Orbit"));
        assertFalse(lp.scaffold(file, "other", "Other"), "an existing file is never overwritten");

        String url = lp.publish(base, "t", file, "com.example.orbit", false);
        assertEquals(base + "/launch/orbit?preview=s1", url);
        assertTrue(requests.get(1).startsWith("POST /appsec/7.0/launchpad/sites "));
        JSONObject created = new JSONObject(requests.get(1).substring(requests.get(1).indexOf('{')));
        assertEquals("orbit", created.getString("slug"));
        assertEquals("com.example.orbit", created.getString("packageName"));

        requests.clear();
        existing = "{\"id\":\"s1\",\"slug\":\"orbit\"}";
        assertEquals(base + "/launch/orbit", lp.publish(base, "t", file, null, true));
        assertTrue(requests.get(1).startsWith("PUT /appsec/7.0/launchpad/sites/s1 "));
        assertTrue(requests.get(2).startsWith("POST /appsec/7.0/launchpad/sites/s1/status"));
        for (String a : auth) {
            assertEquals("Bearer t", a, "every call carries the build client's token");
        }
    }

    @Test
    void aClosedSiteGetsNoPreviewLinkAndANullBetaProgramUnlinks(@TempDir Path dir) throws Exception {
        File file = dir.resolve("site.json").toFile();
        Files.write(file.toPath(), "{\"slug\":\"orbit\",\"spec\":{},\"betaProgramId\":null}"
                .getBytes(StandardCharsets.UTF_8));
        existing = "{\"id\":\"s1\",\"slug\":\"orbit\"}";
        putStatus = "CLOSED";
        // The preview key opens only a draft, so a closed site's preview link would be a 404.
        assertEquals(base + "/launch/orbit", new LaunchpadPublisher(new SystemStreamLog())
                .publish(base, "t", file, null, false));
        JSONObject sent = new JSONObject(requests.get(1).substring(requests.get(1).indexOf('{')));
        assertEquals("", sent.getString("betaProgramId"), "a blank is what the server reads as unlink");

        requests.clear();
        Files.write(file.toPath(), "{\"slug\":\"orbit\",\"spec\":{}}".getBytes(StandardCharsets.UTF_8));
        new LaunchpadPublisher(new SystemStreamLog()).publish(base, "t", file, null, false);
        assertFalse(new JSONObject(requests.get(1).substring(requests.get(1).indexOf('{'))).has("betaProgramId"),
                "a file without the key keeps the link the site has");
    }

    @Test
    void aMixedCaseSlugFindsTheSiteItCreated(@TempDir Path dir) throws Exception {
        File file = dir.resolve("site.json").toFile();
        Files.write(file.toPath(), "{\"slug\":\" Orbit \",\"spec\":{}}".getBytes(StandardCharsets.UTF_8));
        LaunchpadPublisher lp = new LaunchpadPublisher(new SystemStreamLog());
        lp.publish(base, "t", file, null, false);
        assertEquals("orbit", new JSONObject(requests.get(1).substring(requests.get(1).indexOf('{')))
                .getString("slug"));

        requests.clear();
        existing = "{\"id\":\"s1\",\"slug\":\"orbit\"}";
        lp.publish(base, "t", file, null, false);
        assertTrue(requests.get(1).startsWith("PUT /appsec/7.0/launchpad/sites/s1 "), requests.toString());
    }

    @Test
    void aRefusedPublishStillLeavesTheLinkToTheDraftItSaved(@TempDir Path dir) throws Exception {
        File file = dir.resolve("launchpad/site.json").toFile();
        final List<String> lines = new ArrayList<String>();
        LaunchpadPublisher lp = new LaunchpadPublisher(new SystemStreamLog() {
            @Override
            public void info(CharSequence content) {
                lines.add(content.toString());
            }
        });
        lp.scaffold(file, "orbit", "Orbit");
        refusePublish = true;
        BuildException e = assertThrows(BuildException.class, () -> lp.publish(base, "t", file, null, true));
        assertTrue(e.getMessage().contains("Confirm your email address"), e.getMessage());
        assertTrue(lines.toString().contains(base + "/launch/orbit?preview=s1"),
                "the site was created as a draft; the run must say where it is: " + lines);
    }

    @Test
    void aCreateRacedByAnotherRunOfTheSameDeveloperUpdatesTheSiteItMade(@TempDir Path dir) throws Exception {
        File file = dir.resolve("launchpad/site.json").toFile();
        LaunchpadPublisher lp = new LaunchpadPublisher(new SystemStreamLog());
        lp.scaffold(file, "orbit", "Orbit");
        createRaced = true;
        assertEquals(base + "/launch/orbit?preview=s1", lp.publish(base, "t", file, null, false));
        assertEquals(4, requests.size(), String.valueOf(requests));
        assertTrue(requests.get(1).startsWith("POST /appsec/7.0/launchpad/sites "));
        assertTrue(requests.get(2).startsWith("GET /appsec/7.0/launchpad/sites"));
        assertTrue(requests.get(3).startsWith("PUT /appsec/7.0/launchpad/sites/s1 "));
        assertFalse(requests.get(3).contains("\"slug\""), "an edit never sends the slug: " + requests.get(3));
    }

    @Test
    void aCreateRacedByARunThatWentLiveIsNotEditedWithoutLive(@TempDir Path dir) throws Exception {
        File file = dir.resolve("launchpad/site.json").toFile();
        LaunchpadPublisher lp = new LaunchpadPublisher(new SystemStreamLog());
        lp.scaffold(file, "orbit", "Orbit");
        createRaced = true;
        racedStatus = "LIVE";
        BuildException e = assertThrows(BuildException.class, () -> lp.publish(base, "t", file, null, false));
        assertTrue(e.getMessage().contains("is live"), e.getMessage());
        assertEquals(3, requests.size(), "listed, created, listed again, and never edited: " + requests);
        for (String r : requests) {
            assertFalse(r.startsWith("PUT "), r);
        }
    }

    @Test
    void aPageFieldBesideTheSpecIsNamedAsNotRead(@TempDir Path dir) throws Exception {
        File file = dir.resolve("site.json").toFile();
        Files.write(file.toPath(), "{\"slug\":\"orbit\",\"theme\":\"dark\",\"spec\":{}}"
                .getBytes(StandardCharsets.UTF_8));
        final List<String> warnings = new ArrayList<String>();
        LaunchpadPublisher lp = new LaunchpadPublisher(new SystemStreamLog() {
            @Override
            public void warn(CharSequence content) {
                warnings.add(content.toString());
            }
        });
        lp.publish(base, "t", file, null, false);
        assertEquals(1, warnings.size(), String.valueOf(warnings));
        assertTrue(warnings.get(0).contains("\"theme\"") && warnings.get(0).contains("inside \"spec\""),
                warnings.get(0));
        warnings.clear();
        Files.write(file.toPath(), "{\"slug\":\"orbit\",\"packageName\":\"com.example.orbit\",\"spec\":{}}"
                .getBytes(StandardCharsets.UTF_8));
        lp.publish(base, "t", file, null, false);
        assertEquals(1, warnings.size(), String.valueOf(warnings));
        assertTrue(warnings.get(0).contains("codename1.packageName"), "not told to move it into spec: " + warnings);
        warnings.clear();
        File scaffolded = dir.resolve("launchpad/site.json").toFile();
        lp.scaffold(scaffolded, "orbit-two", "Orbit");
        lp.publish(base, "t", scaffolded, null, false);
        assertTrue(warnings.isEmpty(), "the file the goal writes is read whole: " + warnings);
    }

    @Test
    void aListingThatIsNotTheBuildCloudsFailsAsABuildError(@TempDir Path dir) throws Exception {
        File file = dir.resolve("site.json").toFile();
        Files.write(file.toPath(), "{\"slug\":\"orbit\",\"spec\":{}}".getBytes(StandardCharsets.UTF_8));
        LaunchpadPublisher lp = new LaunchpadPublisher(new SystemStreamLog());
        existing = "{\"slug\":\"orbit\"}";
        assertTrue(assertThrows(BuildException.class, () -> lp.publish(base, "t", file, null, false))
                .getMessage().contains("has no id"));
        existing = "5";
        assertTrue(assertThrows(BuildException.class, () -> lp.publish(base, "t", file, null, false))
                .getMessage().contains("not a list of sites"));
    }

    @Test
    void theServersRefusalIsTheMessage(@TempDir Path dir) throws Exception {
        File file = dir.resolve("site.json").toFile();
        Files.write(file.toPath(), "{\"slug\":\"orbit\",\"spec\":{\"bad\":1}}".getBytes(StandardCharsets.UTF_8));
        existing = "{\"id\":\"s1\",\"slug\":\"orbit\"}";
        BuildException e = assertThrows(BuildException.class,
                () -> new LaunchpadPublisher(new SystemStreamLog()).publish(base, "t", file, null, false));
        assertTrue(e.getMessage().contains("unknown block kind"), e.getMessage());
    }

    @Test
    void aLiveSiteChangesOnlyWhenThePushIsAskedToPublish(@TempDir Path dir) throws Exception {
        File file = dir.resolve("site.json").toFile();
        Files.write(file.toPath(), "{\"slug\":\"orbit\",\"spec\":{\"title\":\"Next\"}}".getBytes(StandardCharsets.UTF_8));
        existing = "{\"id\":\"s1\",\"slug\":\"orbit\",\"status\":\"LIVE\"}";
        putStatus = "LIVE";
        LaunchpadPublisher lp = new LaunchpadPublisher(new SystemStreamLog());
        // A run meant for a draft (a tutorial step on a slug that has since gone live) sends nothing.
        BuildException e = assertThrows(BuildException.class, () -> lp.publish(base, "t", file, null, false));
        assertTrue(e.getMessage().contains("-Dlive=true"), e.getMessage());
        assertEquals(1, requests.size(), "only the listing went out: " + requests);
        assertTrue(requests.get(0).startsWith("GET "), requests.get(0));

        assertEquals(base + "/launch/orbit", lp.publish(base, "t", file, null, true));
        assertTrue(requests.get(2).startsWith("PUT /appsec/7.0/launchpad/sites/s1 "), requests.get(2));
        assertEquals(3, requests.size(), "a live site is not published again: " + requests);
    }

    @Test
    void aFileWithoutSlugOrSpecFailsOffline(@TempDir Path dir) throws Exception {
        File file = dir.resolve("site.json").toFile();
        Files.write(file.toPath(), "{\"spec\":{}}".getBytes(StandardCharsets.UTF_8));
        assertThrows(BuildException.class, () -> LaunchpadPublisher.read(file));
        LaunchpadPublisher lp = new LaunchpadPublisher(new SystemStreamLog());
        assertThrows(BuildException.class, () -> lp.publish(base, "t", file, null, true));
        assertTrue(requests.isEmpty(), "a file that cannot be sent sends nothing: " + requests);
    }

    @Test
    void slugsFollowTheServersRule() {
        assertEquals("my-habit-app", LaunchpadPublisher.slugOf("My Habit App!"));
        assertEquals("my-app", LaunchpadPublisher.slugOf("X"));
        String longOne = LaunchpadPublisher.slugOf("A very long application name that keeps going on");
        assertTrue(longOne.length() <= 40 && !longOne.endsWith("-"), longOne);
        // The 41st character is a space: cut at 40, the slug would end on the dash it became.
        String atTheCut = LaunchpadPublisher.slugOf("Thirty nine characters exactly here abc d");
        assertEquals("thirty-nine-characters-exactly-here-abc", atTheCut);
    }
}
