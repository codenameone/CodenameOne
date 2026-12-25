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
package com.codename1.builders;

import com.codename1.io.JSONParser;
import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class JavaScriptPwaTest {
    @TempDir Path temp;

    private File bundle() throws Exception {
        Path app = temp.resolve("app");
        Files.createDirectories(app.resolve("assets"));
        put(app.resolve("index.html"), "<!doctype html><html><head><title>App</title></head><body>app</body></html>");
        put(app.resolve("worker.js"), "importScripts('translated_app.js', 'translated_app_1.js');");
        put(app.resolve("translated_app.js"), "self.appVersion = 'v1';");
        put(app.resolve("translated_app_1.js"), "self.chunkLoaded = true;");
        put(app.resolve("assets/font with spaces.ttf"), "font");
        put(app.resolve("assets/theme.res"), "theme-v1");
        Path portWorker = Paths.get("../../Ports/JavaScriptPort/src/main/webapp/sw.js");
        Files.copy(portWorker, app.resolve("sw.js"), StandardCopyOption.REPLACE_EXISTING);
        return app.toFile();
    }

    private BuildRequest request() throws Exception {
        BuildRequest request = new BuildRequest();
        request.setDisplayName("Tom & Jerry's App");
        BufferedImage icon = new BufferedImage(32, 32, BufferedImage.TYPE_INT_ARGB);
        icon.setRGB(0, 0, 0xff123456);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        ImageIO.write(icon, "png", bytes);
        request.setIcon(bytes.toByteArray());
        return request;
    }

    @Test void generatesInstallableMetadataAndActualIcons() throws Exception {
        File app = bundle();
        JavaScriptPwa.write(app, request());
        Map manifest = parse(new File(app, "manifest.json"));
        assertEquals("Tom & Jerry's App", manifest.get("name"));
        assertEquals("standalone", manifest.get("display"));
        assertEquals("./index.html", manifest.get("start_url"));
        assertEquals("./", manifest.get("scope"));
        assertFalse(manifest.containsKey("orientation"), "responsive apps must not be locked to portrait");
        Set<String> sizes = new HashSet<String>();
        for (Object item : (List) manifest.get("icons")) {
            Map icon = (Map) item;
            BufferedImage image = ImageIO.read(new File(app, (String) icon.get("src")));
            assertEquals(image.getWidth() + "x" + image.getHeight(), icon.get("sizes"));
            sizes.add((String) icon.get("sizes"));
        }
        assertTrue(sizes.containsAll(Arrays.asList("180x180", "192x192", "512x512")));
        String html = read(new File(app, "index.html"));
        assertTrue(html.contains("rel=\"manifest\" href=\"manifest.json\""));
        assertTrue(html.contains("apple-touch-icon"));
        assertTrue(html.contains("src=\"cn1-pwa.js?v="), "the registration script is versioned like every other");
    }

    @Test void orientationHintsAreExplicitAndManifestOverridesLegacy() throws Exception {
        File app = bundle();
        BuildRequest request = request();
        request.putArgument("javascript.orientation", "portrait-primary");
        JavaScriptPwa.write(app, request);
        assertEquals("portrait-primary", parse(new File(app, "manifest.json")).get("orientation"));
        request.putArgument("javascript.manifest.orientation", "landscape");
        JavaScriptPwa.write(app, request);
        assertEquals("landscape", parse(new File(app, "manifest.json")).get("orientation"));
    }

    @Test void preservesHintsAndStructuredManifestValues() throws Exception {
        File app = bundle();
        BuildRequest request = request();
        request.putArgument("javascript.manifest.name", "false");
        request.putArgument("javascript.manifest.description", "[A description]");
        request.putArgument("javascript.manifest.start_url", "./index.html?installed=1");
        request.putArgument("javascript.manifest.prefer_related_applications", "false");
        request.putArgument("javascript.manifest.related_applications", "[{\"platform\":\"play\",\"id\":\"com.example.app\"}]");
        request.putArgument("javascript.manifest.shortcuts", "[{\"name\":\"Open\",\"url\":\"./index.html?open=1\"}]");
        JavaScriptPwa.write(app, request);
        Map manifest = parse(new File(app, "manifest.json"));
        assertEquals("false", manifest.get("name"));
        assertEquals("[A description]", manifest.get("description"));
        assertEquals(Boolean.FALSE, manifest.get("prefer_related_applications"));
        assertEquals("com.example.app", ((Map)((List)manifest.get("related_applications")).get(0)).get("id"));
        assertTrue(manifest.get("shortcuts") instanceof List);
    }

    @Test void cachesFinalResourcesPreservesPushAndVersionsContentRatherThanAppVersion() throws Exception {
        File app = bundle();
        BuildRequest request = request();
        JavaScriptPwa.write(app, request);
        String first = read(new File(app, "sw.js"));
        String html = read(new File(app, "index.html"));
        assertTrue(first.contains("addEventListener('push'"));
        assertTrue(first.contains("addEventListener('notificationclick'"));
        assertFalse(first.contains("upup-cache"));
        assertFalse(first.contains("teavm/classes.js"));
        for (String name : Arrays.asList("worker.js", "translated_app_1.js", "assets/theme.res", "assets/font%20with%20spaces.ttf")) {
            assertTrue(first.contains(name), name);
        }
        // Every packaged bundle names its worker's scripts by content hash, so no browser can run
        // this build's page over a cached script of an earlier one.
        String worker = read(new File(app, "worker.js"));
        assertTrue(worker.matches("(?s).*'translated_app\\.js\\?v=[0-9a-f]{12}'.*"), worker);
        assertTrue(worker.matches("(?s).*'translated_app_1\\.js\\?v=[0-9a-f]{12}'.*"), worker);
        assertTrue(html.matches("(?s).*<html data-cn1-app-version=\"[0-9a-f]{12}\".*"), html);
        // The service worker knows which versions its cache holds, so an open page keeps its own
        // build's files after the host replaced them.
        java.util.regex.Matcher stamp = java.util.regex.Pattern.compile("data-cn1-app-version=\"([0-9a-f]{12})\"").matcher(html);
        assertTrue(stamp.find());
        assertTrue(first.matches("(?s).*\"bundle\":\\s*\"" + stamp.group(1) + "\".*"), first);
        java.util.regex.Matcher chunk = java.util.regex.Pattern.compile("'translated_app_1\\.js\\?v=([0-9a-f]{12})'").matcher(worker);
        assertTrue(chunk.find());
        assertTrue(first.matches("(?s).*\"translated_app_1\\.js\":\\s*\"" + chunk.group(1) + "\".*"), first);
        JavaScriptPwa.write(app, request);
        assertEquals(first, read(new File(app, "sw.js")), "identical builds must not force another update");
        assertEquals(html, read(new File(app, "index.html")), "no duplicate manifest or registration tags");
        put(new File(app, "assets/theme.res").toPath(), "theme-v2");
        JavaScriptPwa.write(app, request);
        assertNotEquals(first, read(new File(app, "sw.js")), "resource-only changes must invalidate the cache");
    }

    @Test void prefetchesWhatStartupFetchesAndLeavesExcludedFilesToTheNetwork() throws Exception {
        File app = bundle();
        Files.createDirectories(app.toPath().resolve("assets/deep"));
        put(app.toPath().resolve("assets/sample.zip"), "zip");
        put(app.toPath().resolve("assets/deep/other.zip"), "zip");
        put(app.toPath().resolve("assets/large video.mp4"), "video");
        BuildRequest request = request();
        request.putArgument("javascript.prefetch", "assets/theme.res, assets/font with spaces.ttf");
        request.putArgument("javascript.pwa.precacheExclude", "assets/*.zip, assets/large *");
        JavaScriptPwa.write(app, request);
        String html = read(new File(app, "index.html"));
        String worker = read(new File(app, "worker.js"));
        // The worker's scripts, under the very URLs it imports, so its importScripts finds them
        // in the HTTP cache instead of starting the downloads after the page's scripts ran.
        List<String> imports = JavaScriptCacheBusting.importedScripts(worker);
        assertEquals(2, imports.size(), worker);
        for (String script : imports) {
            assertTrue(html.contains("<link rel=\"prefetch\" href=\"" + script + "\">"), html);
        }
        // The named files under the bundle version, which is what the port appends to them.
        java.util.regex.Matcher stamp = java.util.regex.Pattern.compile("data-cn1-app-version=\"([0-9a-f]{12})\"").matcher(html);
        assertTrue(stamp.find());
        String themeLink = "<link rel=\"prefetch\" href=\"assets/theme.res?v=" + stamp.group(1) + "\" crossorigin>";
        assertTrue(html.contains(themeLink), html);
        assertTrue(html.indexOf(themeLink) < html.indexOf("</head>"), html);
        String sw = read(new File(app, "sw.js"));
        assertFalse(sw.contains("sample.zip"), "an excluded file is not precached");
        assertFalse(sw.contains("large%20video.mp4"), "a hint names a file as it is, not URL-encoded");
        assertTrue(sw.contains("font%20with%20spaces.ttf"), "a prefetched file is precached");
        assertTrue(sw.contains("assets/deep/other.zip"), "* stays within its folder");
        assertTrue(sw.contains("assets/theme.res"));
        // Not a preload: the worker never reads the page's preload cache, so every one was
        // reported as preloaded and unused.
        assertFalse(html.contains("rel=\"preload\""), html);
        // A rebuild after a change replaces the prefetches; it never keeps the previous version's.
        put(new File(app, "assets/theme.res").toPath(), "theme-v2");
        JavaScriptPwa.write(app, request);
        String again = read(new File(app, "index.html"));
        assertFalse(again.contains(themeLink), again);
        assertEquals(count(html, "rel=\"prefetch\""), count(again, "rel=\"prefetch\""), again);
    }

    @Test void aPrefetchThatIsNotInTheBundleFailsTheBuild() throws Exception {
        File app = bundle();
        BuildRequest request = request();
        request.putArgument("javascript.prefetch", "assets/missing.ttf");
        IOException failure = assertThrows(IOException.class, () -> JavaScriptPwa.write(app, request));
        assertTrue(failure.getMessage().contains("assets/missing.ttf"), failure.getMessage());
    }

    @Test void anExclusionThatMatchesNothingFailsTheBuild() throws Exception {
        File app = bundle();
        BuildRequest request = request();
        // The zips live under assets/templates: * stays within assets, so this names nothing.
        Files.createDirectories(app.toPath().resolve("assets/templates"));
        put(app.toPath().resolve("assets/templates/a.zip"), "zip");
        request.putArgument("javascript.pwa.precacheExclude", "assets/*.zip");
        IOException failure = assertThrows(IOException.class, () -> JavaScriptPwa.write(app, request));
        assertTrue(failure.getMessage().contains("assets/*.zip"), failure.getMessage());
    }

    @Test void anExclusionCannotTakeWhatTheAppStartsWith() throws Exception {
        // One pattern per kind of file the app cannot start offline without, each of which
        // matches nothing else: a script of the page's own, one in a folder, its stylesheet,
        // a stylesheet whose name the page writes as an entity, a worker import (named with a
        // space, which the bundle's paths URL-encode), one the build leaves unversioned (a
        // name with two dots) and a file the build prefetches.
        String[][] cases = {
            {"browser_*.js", "browser_bridge.js"},
            {"js/**", "js/fontmetrics.js"},
            {"style.*", "style.css"},
            {"a&*", "a&b.css"},
            {"my *", "my app.js"},
            {"vendor*.js", "vendor..min.js"},
            {"assets/*.res", "assets/theme.res"},
        };
        for (String[] c : cases) {
            File app = bundle();
            Files.createDirectories(app.toPath().resolve("js"));
            put(app.toPath().resolve("browser_bridge.js"), "bridge");
            put(app.toPath().resolve("js/fontmetrics.js"), "metrics");
            put(app.toPath().resolve("style.css"), "body{}");
            put(app.toPath().resolve("a&b.css"), "p{}");
            put(app.toPath().resolve("my app.js"), "self.mine = 1;");
            put(app.toPath().resolve("vendor..min.js"), "self.vendor = 1;");
            put(app.toPath().resolve("index.html"), "<!doctype html><html><head><title>App</title>"
                    + "<link rel=\"stylesheet\" href=\"./style.css\"><link rel=\"stylesheet\" href=\"a&amp;b.css\">"
                    + "<script src=\"js/fontmetrics.js\"></script>"
                    + "</head><body><script src=\"browser_bridge.js\"></script></body></html>");
            put(app.toPath().resolve("worker.js"), "importScripts('translated_app.js', './my app.js', 'vendor..min.js');");
            BuildRequest request = request();
            request.putArgument("javascript.prefetch", "assets/theme.res");
            request.putArgument("javascript.pwa.precacheExclude", c[0]);
            IOException failure = assertThrows(IOException.class, () -> JavaScriptPwa.write(app, request), c[0]);
            assertTrue(failure.getMessage().contains(c[1] + ", a file the app loads as it starts"),
                    failure.getMessage());
        }
    }

    @Test void overlappingExclusionsAndAHandWrittenPrefetchAreAccepted() throws Exception {
        File app = bundle();
        Files.createDirectories(app.toPath().resolve("assets/video"));
        put(app.toPath().resolve("assets/video/intro.mp4"), "video");
        put(app.toPath().resolve("assets/a&b.ttf"), "font");
        put(app.toPath().resolve("assets/100%.ttf"), "font");
        // The page warms the video itself; a prefetch is a hint, so leaving it out is fine.
        put(app.toPath().resolve("index.html"), "<!doctype html><html><head><title>App</title>"
                + "<link rel=\"prefetch\" href=\"assets/video/intro.mp4\"></head><body>app</body></html>");
        BuildRequest request = request();
        request.putArgument("javascript.prefetch", "assets/a&b.ttf, assets/100%.ttf");
        // Both patterns match the video: each counts as matching something.
        request.putArgument("javascript.pwa.precacheExclude", "assets/video/**, assets/video/*.mp4");
        JavaScriptPwa.write(app, request);
        String html = read(new File(app, "index.html"));
        assertFalse(read(new File(app, "sw.js")).contains("intro.mp4"));
        // An ampersand in a file name is an entity in the attribute, never a raw one.
        assertTrue(html.contains("href=\"assets/a&amp;b.ttf?v="), html);
        assertFalse(html.contains("href=\"assets/a&b.ttf"), html);
        // A percent sign is the file's own, never an escape: the URL the precache list names.
        assertTrue(html.contains("href=\"assets/100%25.ttf?v="), html);
        assertTrue(read(new File(app, "sw.js")).contains("assets/100%25.ttf"));
    }

    @Test void aPrefetchIsCheckedWhateverThePageAndInItsExactCase() throws Exception {
        File app = bundle();
        List<String> missing = java.util.Collections.singletonList("assets/missing.ttf");
        // The page could not carry the links: the misspelling still fails.
        put(app.toPath().resolve("index.html"), "<!doctype html><html><body>app</body></html>");
        assertThrows(IOException.class, () -> JavaScriptCacheBusting.apply(app, missing));
        Files.delete(app.toPath().resolve("index.html"));
        assertThrows(IOException.class, () -> JavaScriptCacheBusting.apply(app, missing));
        // On a file system that ignores case (a Mac or Windows developer's) this file exists, and
        // only the exact-name check refuses it; on the host it would be a 404. The fixture is
        // written again first, since the page was deleted above.
        bundle();
        IOException failure = assertThrows(IOException.class, () -> JavaScriptCacheBusting.apply(app,
                java.util.Collections.singletonList("assets/THEME.res")));
        assertTrue(failure.getMessage().contains("assets/THEME.res"), failure.getMessage());
        JavaScriptCacheBusting.apply(app, java.util.Collections.singletonList("assets/theme.res"));
    }

    @Test void precacheExclusionGlobs() {
        assertTrue(JavaScriptPwa.glob("assets/*.zip").matcher("assets/a.zip").matches());
        assertFalse(JavaScriptPwa.glob("assets/*.zip").matcher("assets/deep/a.zip").matches());
        assertFalse(JavaScriptPwa.glob("assets/*.zip").matcher("assets/aXzip").matches(), "a dot is literal");
        assertTrue(JavaScriptPwa.glob("**/*.zip").matcher("a.zip").matches());
        assertTrue(JavaScriptPwa.glob("**/*.zip").matcher("assets/deep/a.zip").matches());
        assertTrue(JavaScriptPwa.glob("assets/**").matcher("assets/deep/a.zip").matches());
        assertTrue(JavaScriptPwa.glob("assets/?.zip").matcher("assets/a.zip").matches());
        assertEquals(Arrays.asList("a", "b c"), JavaScriptPwa.list(" a, ,b c ,"));
    }

    private static int count(String text, String part) {
        int n = 0;
        for (int i = text.indexOf(part); i >= 0; i = text.indexOf(part, i + 1)) n++;
        return n;
    }

    @Test void proxyDisabledAndPackagedBuildsBothContainPwa() throws Exception {
        File app = bundle();
        BuildRequest request = request();
        request.putArgument("javascript.manifest.start_url", "./dashboard?installed=1");
        request.putArgument("javascript.inject_proxy", "false");
        assertNull(JavaScriptProxyPackager.packageProxy(app, temp.toFile(), "App", request, message -> {},
                new JavaScriptBuilder()));
        assertEquals("standalone", parse(new File(app, "manifest.json")).get("display"));
        request.putArgument("javascript.inject_proxy", "true");
        request.putArgument("javascript.proxy.target", "node");
        File zip = JavaScriptProxyPackager.packageProxy(app, temp.toFile(), "App", request, message -> {},
                new JavaScriptBuilder());
        try (java.util.zip.ZipFile archive = new java.util.zip.ZipFile(zip)) {
            assertNotNull(archive.getEntry("public/manifest.json"));
            assertNotNull(archive.getEntry("public/sw.js"));
            assertNotNull(archive.getEntry("public/_icons/icon-512.png"));
        }
        assertTrue(read(new File(app, "sw.js")).contains("./dashboard?installed=1"));
        // Optional local browser proof uses the real packaged output from this test.
        String fixture = System.getProperty("cn1.pwa.fixture");
        if (fixture != null) {
            Path dest = Paths.get(fixture);
            Files.createDirectories(dest);
            try (java.util.stream.Stream<Path> paths = Files.walk(app.toPath())) {
                for (Path path : (Iterable<Path>) paths::iterator) {
                    Path target = dest.resolve(app.toPath().relativize(path));
                    if (Files.isDirectory(path)) Files.createDirectories(target);
                    else Files.copy(path, target, StandardCopyOption.REPLACE_EXISTING);
                }
            }
        }
    }

    private static Map parse(File file) throws Exception {
        JSONParser parser = new JSONParser();
        parser.setUseBooleanInstance(true);
        return parser.parseJSON(new StringReader(read(file)));
    }
    private static String read(File file) throws Exception {
        return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
    }
    private static void put(Path file, String value) throws Exception {
        Files.write(file, value.getBytes(StandardCharsets.UTF_8));
    }
}
