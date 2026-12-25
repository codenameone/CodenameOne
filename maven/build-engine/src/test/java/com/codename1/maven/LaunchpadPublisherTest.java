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

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.codename1.build.SystemStreamLog;
import com.codename1.builders.BuildException;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.awt.image.BufferedImage;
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
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;
import javax.imageio.ImageIO;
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
    private int uploaded;
    private boolean refuseUpload;

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/appsec/7.0/launchpad/sites", ex -> {
            String body = body(ex);
            String path = ex.getRequestURI().getPath();
            if (path.endsWith("/media")) {
                // The files are bytes: only what was sent about them is recorded.
                requests.add("UPLOAD " + path + "?" + ex.getRequestURI().getQuery());
                auth.add(ex.getRequestHeaders().getFirst("Authorization"));
                String id = String.format("%032x", ++uploaded);
                reply(ex, refuseUpload ? 400 : 201, refuseUpload ? "{\"message\":\"A prototype needs an index.html.\"}"
                        : "{\"id\":\"" + id + "\",\"kind\":\"image\"}");
                return;
            }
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

    /// A project whose launch page shows one prototype, compares it with another and has two shots.
    private static File siteWithFiles(Path dir) throws Exception {
        prototype(dir, "orbit");
        prototype(dir, "calm");
        File site = dir.resolve("launchpad/site.json").toFile();
        Files.write(site.toPath(), ("{\"slug\":\"orbit\",\"spec\":{\"title\":\"Orbit\",\"prototype\":\"orbit\","
                + "\"screenshots\":[{\"image\":\"prototypes/orbit/shots/01-home.png\",\"caption\":\"Your week\"},"
                + "{\"image\":\"ffffffffffffffffffffffffffffffff\"}],"
                + "\"variants\":[{\"key\":\"b\",\"prototype\":\"calm\",\"screenshots\":[]},"
                + "{\"key\":\"c\",\"prototype\":\"\",\"screenshots\":"
                + "[{\"image\":\"prototypes/orbit/shots/01-home.png\"}]}]}}").getBytes(StandardCharsets.UTF_8));
        return site;
    }

    private static void prototype(Path dir, String name) throws Exception {
        Path at = dir.resolve("launchpad/prototypes/" + name);
        Files.createDirectories(at.resolve("shots"));
        ImageIO.write(new BufferedImage(1170, 2532, BufferedImage.TYPE_INT_ARGB), "png",
                at.resolve("shots/01-home.png").toFile());
        Files.write(at.resolve("app.zip"), new byte[] {1, 2, 3});
    }

    @Test
    void theFilesAPageNamesAreSentOnceAndNamedByTheirIds(@TempDir Path dir) throws Exception {
        File site = siteWithFiles(dir);
        new LaunchpadPublisher(new SystemStreamLog()).publish(base, "tok", site, "com.acme", false);
        // The site has to exist before a file can go to it, so it is made without any.
        JSONObject made = new JSONObject(requests.get(1).substring(requests.get(1).indexOf('{'))).getJSONObject("spec");
        assertEquals("{\"title\":\"Orbit\"}", made.toString());
        assertEquals("UPLOAD /appsec/7.0/launchpad/sites/s1/media?kind=prototype&name=orbit", requests.get(2));
        assertEquals("UPLOAD /appsec/7.0/launchpad/sites/s1/media?kind=image&name=01-home.png", requests.get(3));
        assertEquals("UPLOAD /appsec/7.0/launchpad/sites/s1/media?kind=prototype&name=calm", requests.get(4));
        assertEquals(6, requests.size());
        JSONObject spec = new JSONObject(requests.get(5).substring(requests.get(5).indexOf('{'))).getJSONObject("spec");
        String app = "00000000000000000000000000000001";
        String shot = "00000000000000000000000000000002";
        assertEquals(app, spec.getString("prototype"));
        assertEquals(shot, spec.getJSONArray("screenshots").getJSONObject(0).getString("image"));
        assertEquals("Your week", spec.getJSONArray("screenshots").getJSONObject(0).getString("caption"));
        assertEquals("ffffffffffffffffffffffffffffffff",
                spec.getJSONArray("screenshots").getJSONObject(1).getString("image"));
        assertEquals("00000000000000000000000000000003",
                spec.getJSONArray("variants").getJSONObject(0).getString("prototype"));
        assertEquals("", spec.getJSONArray("variants").getJSONObject(1).getString("prototype"));
        assertEquals(shot, spec.getJSONArray("variants").getJSONObject(1).getJSONArray("screenshots")
                .getJSONObject(0).getString("image"));
        for (String a : auth) {
            assertEquals("Bearer tok", a);
        }
    }

    @Test
    void aFileThatIsNotThereFailsBeforeAnythingIsSent(@TempDir Path dir) throws Exception {
        File site = siteWithFiles(dir);
        Files.delete(dir.resolve("launchpad/prototypes/calm/app.zip"));
        BuildException e = assertThrows(BuildException.class, () -> LaunchpadPublisher.read(site));
        assertTrue(e.getMessage().contains("cn1:launchpad-prototype -Dcn1.prototype=calm"), e.getMessage());
        assertThrows(BuildException.class,
                () -> new LaunchpadPublisher(new SystemStreamLog()).publish(base, "tok", site, null, false));
        assertTrue(requests.isEmpty());
    }

    @Test
    void aRefusedUploadLeavesThePageAsItWas(@TempDir Path dir) throws Exception {
        File site = siteWithFiles(dir);
        existing = "{\"id\":\"s1\",\"slug\":\"orbit\",\"status\":\"DRAFT\"}";
        refuseUpload = true;
        BuildException e = assertThrows(BuildException.class,
                () -> new LaunchpadPublisher(new SystemStreamLog()).publish(base, "tok", site, null, false));
        assertTrue(e.getMessage().contains("A prototype needs an index.html."), e.getMessage());
        assertEquals(2, requests.size());
    }

    @Test
    void aStarterPageShowsTheBuiltPrototypeAndComparesTheSecond(@TempDir Path dir) throws Exception {
        prototype(dir, "calm");
        prototype(dir, "orbit");
        File site = dir.resolve("launchpad/site.json").toFile();
        assertTrue(new LaunchpadPublisher(new SystemStreamLog()).scaffold(site, "orbit", "Orbit"));
        JSONObject spec = LaunchpadPublisher.read(site).getJSONObject("spec");
        assertEquals("calm", spec.getString("prototype"));
        assertEquals("prototypes/calm/shots/01-home.png",
                spec.getJSONArray("screenshots").getJSONObject(0).getString("image"));
        JSONObject b = spec.getJSONArray("variants").getJSONObject(0);
        assertEquals("b", b.getString("key"));
        assertEquals("orbit", b.getString("prototype"));
        assertEquals("a", LaunchpadUploads.shows(spec, "calm"));
        assertEquals("b", LaunchpadUploads.shows(spec, "orbit"));
        assertNull(LaunchpadUploads.shows(spec, "other"));
    }

    @Test
    void aBuiltPrototypeCarriesItsStartScreenAndIsTheSameFileTwice(@TempDir Path dir) throws Exception {
        prototype(dir, "orbit");
        Path at = dir.resolve("launchpad/prototypes/orbit");
        BufferedImage start = new BufferedImage(1170, 2532, BufferedImage.TYPE_INT_RGB);
        start.setRGB(0, 0, 0xff0000);
        ImageIO.write(start, "png", at.resolve("shots/02-week.png").toFile());
        Files.write(at.resolve("prototype.json"), ("{\"start\":\"Week\",\"screens\":["
                + "{\"name\":\"Home\",\"shot\":\"shots/01-home.png\"},{\"name\":\"Week\",\"shot\":\"shots/02-week.png\"}]}")
                .getBytes(StandardCharsets.UTF_8));
        byte[] first = null;
        for (int i = 0; i < 2; i++) {
            File bundle = dir.resolve("bundle" + i + ".zip").toFile();
            try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(bundle.toPath()))) {
                ZipEntry e = new ZipEntry("index.html");
                e.setTime(1000000000000L + i * 86400000L);
                out.putNextEntry(e);
                out.write("<html>".getBytes(StandardCharsets.UTF_8));
            }
            byte[] kept = Files.readAllBytes(new LaunchpadPrototype(new SystemStreamLog())
                    .keep(bundle, dir.toFile(), "orbit").toPath());
            if (first != null) {
                assertArrayEquals(first, kept);
            }
            first = kept;
        }
        try (ZipFile zip = new ZipFile(at.resolve("app.zip").toFile())) {
            BufferedImage poster = ImageIO.read(zip.getInputStream(zip.getEntry("lp-poster.png")));
            assertEquals(1560, poster.getHeight());
            assertEquals(721, poster.getWidth());
            // The start screen's picture, which is opaque; the first shot is transparent.
            assertEquals(0xff, poster.getRGB(300, 300) >>> 24);
        }
    }

    /// The launch page looks for a PNG or a JPEG in the bundle, so a WebP is not the poster.
    @Test
    void aWebpIsNotThePoster(@TempDir Path dir) throws Exception {
        Path shots = Files.createDirectories(dir.resolve("launchpad/prototypes/orbit/shots"));
        Files.write(shots.resolve("a.webp"), new byte[] {'R', 'I', 'F', 'F'});
        File bundle = dir.resolve("bundle.zip").toFile();
        try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(bundle.toPath()))) {
            out.putNextEntry(new ZipEntry("index.html"));
        }
        LaunchpadPrototype prototypes = new LaunchpadPrototype(new SystemStreamLog());
        try (ZipFile zip = new ZipFile(prototypes.keep(bundle, dir.toFile(), "orbit"))) {
            assertEquals(1, zip.size());
        }
        ImageIO.write(new BufferedImage(10, 20, BufferedImage.TYPE_INT_RGB), "png", shots.resolve("b.png").toFile());
        try (ZipFile zip = new ZipFile(prototypes.keep(bundle, dir.toFile(), "orbit"))) {
            assertEquals(2, zip.size());
            assertTrue(zip.getEntry("lp-poster.png") != null);
        }
    }

    @Test
    void aPrototypesNameComesFromTheDesignsFile() throws Exception {
        assertEquals("orbit", LaunchpadPrototype.name("orbit", "designs/x.fig"));
        assertEquals("orbitappv2", LaunchpadPrototype.name(null, "designs/Orbit App v2.fig"));
        assertEquals("main", LaunchpadPrototype.name(" ", "https://www.figma.com/design/AbC/Orbit"));
        assertEquals("main", LaunchpadPrototype.name(null, "www.figma.com/design/AbC/Orbit?node-id=1-2"));
        assertEquals("PrototypeOrbit", LaunchpadPrototype.mainName("orbit"));
        for (String bad : new String[] {"Orbit", "2go", "a-b", "averyveryverylongname"}) {
            assertThrows(BuildException.class, () -> LaunchpadPrototype.name(bad, null));
        }
    }

    @Test
    void aPhotographIsSentAsAJpegAndAFlatScreenshotStaysPng(@TempDir Path dir) throws Exception {
        BufferedImage photo = new BufferedImage(600, 900, BufferedImage.TYPE_INT_ARGB);
        java.util.Random r = new java.util.Random(1);
        for (int y = 0; y < 900; y++) {
            for (int x = 0; x < 600; x++) {
                photo.setRGB(x, y, 0xff000000 | 0x404040 + (r.nextInt(24) * 0x010101));
            }
        }
        File f = dir.resolve("photo.png").toFile();
        ImageIO.write(photo, "png", f);
        assertEquals("jpg", LaunchpadPicture.read(f).extension());
        ImageIO.write(new BufferedImage(600, 900, BufferedImage.TYPE_INT_ARGB), "png", f);
        assertEquals("png", LaunchpadPicture.read(f).extension());
        Files.write(f.toPath(), new byte[] {1, 2, 3});
        assertThrows(BuildException.class, () -> LaunchpadPicture.read(f));
    }

    /// A phone stores a portrait photo on its side and says so in the Exif block, which a picture
    /// that is written again does not have.
    @Test
    void aPhotoTakenUprightIsShownUpright(@TempDir Path tmp) throws Exception {
        java.awt.image.BufferedImage stored = new java.awt.image.BufferedImage(2000, 1000, java.awt.image.BufferedImage.TYPE_INT_RGB);
        java.awt.Graphics2D g = stored.createGraphics();
        g.setColor(java.awt.Color.RED);
        g.fillRect(0, 0, 1000, 1000);
        g.dispose();
        java.io.ByteArrayOutputStream jpeg = new java.io.ByteArrayOutputStream();
        javax.imageio.ImageIO.write(stored, "jpg", jpeg);
        byte[] plain = jpeg.toByteArray();
        for (int o = 1; o <= 8; o++) {
            byte[] exif = {(byte) 0xff, (byte) 0xe1, 0, 34, 'E', 'x', 'i', 'f', 0, 0, 'I', 'I', 42, 0, 8, 0, 0, 0, 1, 0,
                    0x12, 1, 3, 0, 1, 0, 0, 0, (byte) o, 0, 0, 0, 0, 0, 0, 0};
            byte[] photo = new byte[plain.length + exif.length];
            System.arraycopy(plain, 0, photo, 0, 2);
            System.arraycopy(exif, 0, photo, 2, exif.length);
            System.arraycopy(plain, 2, photo, 2 + exif.length, plain.length - 2);
            Path file = tmp.resolve("photo" + o + ".jpg");
            java.nio.file.Files.write(file, photo);
            java.awt.image.BufferedImage shown = javax.imageio.ImageIO.read(
                    new java.io.ByteArrayInputStream(LaunchpadPicture.read(file.toFile()).bytes()));
            assertEquals(o > 4 ? 780 : 1560, shown.getWidth(), "orientation " + o);
            assertEquals(o > 4 ? 1560 : 780, shown.getHeight(), "orientation " + o);
            // The red half of the stored picture: left, right, right, left, top, top, bottom, bottom.
            int[] red = {195, 1365, 1365, 195, 390, 390, 390, 390};
            int[] redY = {390, 390, 390, 390, 195, 195, 1365, 1365};
            int[] blackY = {390, 390, 390, 390, 1365, 1365, 195, 195};
            assertTrue((shown.getRGB(red[o - 1], redY[o - 1]) >> 16 & 0xff) > 200, "orientation " + o);
            assertTrue((shown.getRGB(o > 4 ? 390 : 1560 - red[o - 1], blackY[o - 1]) >> 16 & 0xff) < 50, "orientation " + o);
        }
    }
}
