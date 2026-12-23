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

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

/// A browser that caches files by URL must never be able to run one build's page over another
/// build's scripts. These tests hold the bundle to the rule that makes that impossible: every
/// file the page or its worker loads is named by a URL that changes exactly when the file does.
class JavaScriptCacheBustingTest {
    @TempDir Path temp;

    private static final Pattern LOCAL_REF = Pattern.compile(
            "(?:importScripts\\(\\s*|src=\"|href=\")'?([A-Za-z0-9_./-]+\\.(?:js|css))(['\"?])");

    private File bundle() throws Exception {
        Path app = temp.resolve("app");
        Files.createDirectories(app.resolve("js"));
        Files.createDirectories(app.resolve("css"));
        put(app, "index.html", "<!doctype html>\n<html translate=\"no\">\n<head>\n"
                + "<link rel=\"stylesheet\" href=\"css/app.css\">\n"
                + "<link rel=\"manifest\" href=\"manifest.json\">\n"
                + "<script src=\"https://cdn.example.com/lib.js\"></script>\n"
                + "<script>var inline = 1;</script>\n"
                + "<script src=\"js/push.js\"></script>\n</head>\n<body>\n"
                + "<script type=\"text/javascript\" src='browser_bridge.js'></script>\n"
                + "<script src=\"missing.js\"></script>\n</body>\n</html>\n");
        put(app, "worker.js", "importScripts('parparvm_runtime.js');\nimportScripts('port.js');\n"
                + "importScripts('translated_app_1.js', 'translated_app.js');\nself.onmessage = null;\n");
        put(app, "css/app.css", "body{}");
        put(app, "manifest.json", "{}");
        put(app, "js/push.js", "push");
        put(app, "browser_bridge.js", "bridge");
        put(app, "parparvm_runtime.js", "runtime");
        put(app, "port.js", "port");
        put(app, "translated_app_1.js", "chunk v1");
        put(app, "translated_app.js", "main v1");
        put(app, "theme.res", "theme v1");
        return app.toFile();
    }

    @Test
    void everyScriptThePageAndWorkerLoadIsVersioned() throws Exception {
        File app = bundle();
        String version = JavaScriptCacheBusting.apply(app);
        String html = read(app, "index.html");
        String worker = read(app, "worker.js");
        for (String file : new String[] {"parparvm_runtime.js", "port.js", "translated_app_1.js", "translated_app.js"}) {
            assertTrue(worker.contains("'" + file + "?v="), file + " in " + worker);
        }
        assertTrue(html.contains("src=\"js/push.js?v="), html);
        assertTrue(html.contains("src='browser_bridge.js?v="), html);
        assertTrue(html.contains("href=\"css/app.css?v="), html);
        // The gate: no reference to a file of this bundle is left without a version.
        assertEquals(new ArrayList<String>(), unversioned(html + worker));

        assertTrue(html.contains("<html data-cn1-app-version=\"" + version + "\" translate=\"no\">"), html);
        assertTrue(version.matches("[0-9a-f]{12}"), version);
        assertTrue(html.contains("src=\"https://cdn.example.com/lib.js\""), "an external script is not ours to version");
        assertTrue(html.contains("src=\"missing.js\""), "a file the bundle lacks gets no invented hash");
        assertTrue(html.contains("href=\"manifest.json\""), "only stylesheets among <link>s are versioned");
        assertTrue(html.contains("<script>var inline = 1;</script>"), "inline scripts are untouched");
    }

    @Test
    void aChangedFileGetsANewUrlAndNothingElseDoes() throws Exception {
        File app = bundle();
        String before = JavaScriptCacheBusting.apply(app);
        String workerBefore = read(app, "worker.js");
        String htmlBefore = read(app, "index.html");

        File rebuilt = temp.resolve("rebuilt").toFile();
        copy(bundle(), rebuilt);
        put(rebuilt.toPath(), "translated_app.js", "main v2");
        String after = JavaScriptCacheBusting.apply(rebuilt);
        String workerAfter = read(rebuilt, "worker.js");

        assertNotEquals(before, after, "a rebuilt bundle is a new version");
        assertNotEquals(ref(workerBefore, "translated_app.js"), ref(workerAfter, "translated_app.js"));
        for (String same : new String[] {"parparvm_runtime.js", "port.js", "translated_app_1.js"}) {
            assertEquals(ref(workerBefore, same), ref(workerAfter, same), same + " did not change and stays cached");
        }
        assertEquals(ref(htmlBefore, "js/push.js"), ref(read(rebuilt, "index.html"), "js/push.js"));
    }

    @Test
    void applyingTwiceChangesNothing() throws Exception {
        File app = bundle();
        JavaScriptCacheBusting.apply(app);
        String worker = read(app, "worker.js");
        String html = read(app, "index.html");
        JavaScriptCacheBusting.apply(app);
        assertEquals(worker, read(app, "worker.js"));
        assertEquals(html.replaceAll("data-cn1-app-version=\"\\w+\"", ""),
                read(app, "index.html").replaceAll("data-cn1-app-version=\"\\w+\"", ""));
    }

    @Test
    void anExistingVersionAttributeIsReplaced() {
        assertEquals("<html data-cn1-app-version=\"abc\" lang=\"en\"><body></body></html>",
                JavaScriptCacheBusting.stampVersion("<html data-cn1-app-version=\"{APP_VERSION}\" lang=\"en\"><body></body></html>", "abc"));
        assertEquals("<!doctype html><html data-cn1-app-version=\"abc\">",
                JavaScriptCacheBusting.stampVersion("<!doctype html><html>", "abc"));
    }

    @Test
    void pathsOutsideTheBundleAreNeverVersioned() throws Exception {
        File app = bundle();
        for (String path : new String[] {"", "/port.js", "../port.js", "port.js?x=1", "port.js#a", "data:text/javascript,1", "blob:x"}) {
            assertEquals(path, JavaScriptCacheBusting.versioned(app, path), path);
        }
    }

    /// The port loads some scripts itself, on demand, after the worker has started. Those calls
    /// are not in worker.js for the build to rewrite, so each must version its own URL.
    @Test
    void scriptsThePortLoadsOnDemandAreVersionedToo() throws Exception {
        String port = new String(Files.readAllBytes(java.nio.file.Paths.get(
                "../../Ports/JavaScriptPort/src/main/webapp/port.js")), StandardCharsets.UTF_8);
        Matcher m = Pattern.compile("importScripts\\(([^)]*)\\)").matcher(port);
        int calls = 0;
        while (m.find()) {
            calls++;
            assertTrue(m.group(1).trim().startsWith("cn1BundleUrl("), "unversioned lazy load: " + m.group());
        }
        assertTrue(calls >= 2, "the port's on-demand loads were not found");
    }

    private static List<String> unversioned(String text) {
        List<String> out = new ArrayList<String>();
        Matcher m = LOCAL_REF.matcher(text);
        while (m.find()) {
            if (!"?".equals(m.group(2)) && !m.group(1).equals("missing.js")) {
                out.add(m.group(1));
            }
        }
        return out;
    }

    private static String ref(String text, String file) {
        Matcher m = Pattern.compile(Pattern.quote(file) + "\\?v=([0-9a-f]+)").matcher(text);
        assertTrue(m.find(), file + " in " + text);
        return m.group(1);
    }

    private static void copy(File from, File to) throws Exception {
        try (java.util.stream.Stream<Path> paths = Files.walk(from.toPath())) {
            for (Path p : (Iterable<Path>) paths::iterator) {
                Path target = to.toPath().resolve(from.toPath().relativize(p).toString());
                if (Files.isDirectory(p)) {
                    Files.createDirectories(target);
                } else {
                    Files.copy(p, target);
                }
            }
        }
    }

    private static void put(Path app, String name, String content) throws Exception {
        Files.write(app.resolve(name), content.getBytes(StandardCharsets.UTF_8));
    }

    private static String read(File app, String name) throws Exception {
        return new String(Files.readAllBytes(new File(app, name).toPath()), StandardCharsets.UTF_8);
    }
}
