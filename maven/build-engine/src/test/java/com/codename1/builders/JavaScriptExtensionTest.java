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

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JavaScriptExtensionTest {

    private static BuildRequest request() {
        BuildRequest r = new BuildRequest();
        r.setDisplayName("Demo App");
        r.setPackageName("com.example.demo");
        r.setVersion("2.3");
        r.putArgument("javascript.extension", "true");
        r.putArgument("javascript.extension.appUrls", "https://app.example.com/*, http://localhost/*");
        r.putArgument("javascript.extension.guideHosts", "https://portal.example.org/*");
        return r;
    }

    @Test
    void manifestCoversBothBrowsers() throws Exception {
        JSONObject m = new JSONObject(JavaScriptExtension.manifest(request()));
        assertEquals(3, m.getInt("manifest_version"));
        assertEquals("Demo App", m.getString("name"));
        assertEquals("2.3", m.getString("version"));
        assertEquals("https://app.example.com/", m.getString("homepage_url"));
        JSONObject bg = m.getJSONObject("background");
        assertEquals("background.js", bg.getString("service_worker"));
        assertEquals("background.js", bg.getJSONArray("scripts").getString(0));
        assertEquals("com.example.demo@extension",
                m.getJSONObject("browser_specific_settings").getJSONObject("gecko").getString("id"));
        JSONArray hosts = m.getJSONArray("host_permissions");
        assertEquals(3, hosts.length());
        JSONArray scripts = m.getJSONArray("content_scripts");
        assertEquals("bridge.js", scripts.getJSONObject(0).getJSONArray("js").getString(0));
        assertEquals("guide.js", scripts.getJSONObject(1).getJSONArray("js").getString(1));
        assertEquals("panel.html", m.getJSONArray("web_accessible_resources").getJSONObject(0)
                .getJSONArray("resources").getString(0));
        String csp = m.getJSONObject("content_security_policy").getString("extension_pages");
        assertFalse(csp.contains("'unsafe-eval'") || csp.contains("'unsafe-inline'"), csp);
        assertTrue(csp.contains("'wasm-unsafe-eval'"), "the pages compile SQLite's WebAssembly");
    }

    @Test
    void storeRulesForHostsVersionsAndFirefox() throws Exception {
        BuildRequest r = request();
        r.putArgument("javascript.extension.appUrls", "https://APP.Example.com/Path/*");
        r.putArgument("javascript.extension.guideHosts", "https://portal.example.org/app/*");
        JSONObject m = new JSONObject(JavaScriptExtension.manifest(r));
        assertEquals("https://app.example.com/Path/*",
                m.getJSONArray("content_scripts").getJSONObject(0).getJSONArray("matches").getString(0));
        assertEquals("https://portal.example.org/*", m.getJSONArray("web_accessible_resources")
                .getJSONObject(0).getJSONArray("matches").getString(0));
        assertEquals("none", m.getJSONObject("browser_specific_settings").getJSONObject("gecko")
                .getJSONObject("data_collection_permissions").getJSONArray("required").getString(0));
        r.putArgument("javascript.extension.dataCollection", "none,websiteContent");
        assertThrows(IOException.class, () -> JavaScriptExtension.manifest(r));
        r.putArgument("javascript.extension.dataCollection", "technicalAndInteraction");
        assertThrows(IOException.class, () -> JavaScriptExtension.manifest(r));
        r.putArgument("javascript.extension.dataCollection", ",");
        assertThrows(IOException.class, () -> JavaScriptExtension.manifest(r));
        r.putArgument("javascript.extension.dataCollection", "websiteContent,");
        assertThrows(IOException.class, () -> JavaScriptExtension.manifest(r));
        r.putArgument("javascript.extension.dataCollection", "");
        r.putArgument("javascript.extension.version", "0.0");
        assertThrows(IOException.class, () -> JavaScriptExtension.version(r));
        r.putArgument("javascript.extension.version", "");
        r.setVersion("0.0.0");
        assertEquals("1.0", JavaScriptExtension.version(r));
    }

    @Test
    void withoutGuideHostsThereIsNoGuideScript() throws Exception {
        BuildRequest r = request();
        r.putArgument("javascript.extension.guideHosts", "");
        Map<String, Object> m = JavaScriptExtension.manifest(r);
        assertFalse(m.containsKey("web_accessible_resources"));
        assertEquals(1, new JSONObject(m).getJSONArray("content_scripts").length());
    }

    @Test
    void rejectsBadHints() {
        final List<String[]> bad = new ArrayList<String[]>();
        bad.add(new String[]{"javascript.extension.appUrls", ""});
        bad.add(new String[]{"javascript.extension.appUrls", "<all_urls>"});
        bad.add(new String[]{"javascript.extension.appUrls", "https://app.example.com:8080/*"});
        bad.add(new String[]{"javascript.extension.guideHosts", "*://*/*"});
        bad.add(new String[]{"javascript.extension.version", "1.2.3.4.5"});
        bad.add(new String[]{"javascript.extension.version", "70000"});
        bad.add(new String[]{"javascript.extension.geckoId", "not an id"});
        bad.add(new String[]{"javascript.extension.startUrl", "file:///x"});
        bad.add(new String[]{"javascript.extension.startUrl", "https://www.example.com/"});
        for (final String[] hint : bad) {
            final BuildRequest r = request();
            r.putArgument(hint[0], hint[1]);
            assertThrows(IOException.class, () -> JavaScriptExtension.manifest(r), hint[0] + "=" + hint[1]);
        }
        BuildRequest spaced = request();
        spaced.putArgument("javascript.extension.hosts", "https://bad host.example/*");
        assertThrows(IOException.class, () -> JavaScriptExtension.manifest(spaced));
        BuildRequest bare = request();
        bare.putArgument("javascript.extension.startUrl", "https://");
        assertThrows(IOException.class, () -> JavaScriptExtension.manifest(bare));
        BuildRequest wild = request();
        wild.putArgument("javascript.extension.appUrls", "https://*.example.com/*");
        assertThrows(IOException.class, () -> JavaScriptExtension.manifest(wild));
        // A wildcard inside the path leaves no address the pattern is known to match.
        BuildRequest inner = request();
        inner.putArgument("javascript.extension.appUrls", "https://app.example.com/app/*/main");
        assertThrows(IOException.class, () -> JavaScriptExtension.manifest(inner));
        inner.putArgument("javascript.extension.startUrl", "https://app.example.com/app/x/main");
        assertDoesNotThrow(() -> JavaScriptExtension.manifest(inner));
    }

    @Test
    void versionFallsBackToNumericPrefix() throws Exception {
        BuildRequest r = request();
        r.setVersion("4.1-SNAPSHOT");
        assertEquals("4.1", JavaScriptExtension.version(r));
        r.setVersion("beta");
        assertEquals("1.0", JavaScriptExtension.version(r));
        r.setVersion("2024.10.01");
        assertEquals("2024.10.1", JavaScriptExtension.version(r));
        r.setVersion("20241001");
        assertEquals("1.0", JavaScriptExtension.version(r));
    }

    @Test
    void writesRuntimeIconsAndReproducibleZip(@TempDir File dir) throws Exception {
        File zip = JavaScriptExtension.write(new JavaScriptBuilder(), dir, "Demo", request());
        List<String> names = new ArrayList<String>();
        try (ZipFile z = new ZipFile(zip)) {
            for (ZipEntry e : Collections.list(z.entries())) {
                names.add(e.getName());
            }
        }
        assertTrue(names.contains("manifest.json"));
        assertTrue(names.contains("icons/icon-128.png"));
        for (String f : JavaScriptExtension.RUNTIME) {
            assertTrue(names.contains(f), f);
        }
        byte[] first = java.nio.file.Files.readAllBytes(zip.toPath());
        File again = JavaScriptExtension.write(new JavaScriptBuilder(), dir, "Demo", request());
        assertTrue(java.util.Arrays.equals(first, java.nio.file.Files.readAllBytes(again.toPath())));
    }

    /**
     * An extension-only build hands over a bundle whose references the web packaging has already
     * versioned. The pages must still find the host script, and must not load the web
     * application's offline support, which is deleted.
     */
    @Test
    void pagesAreWrittenFromAVersionedBundle(@TempDir File dir) throws Exception {
        File bundle = new File(dir, "bundle");
        assertTrue(new File(bundle, "js").mkdirs());
        file(bundle, "js/cn1-extension-host.js", "host();");
        file(bundle, "browser_bridge.js", "bridge();");
        file(bundle, "cn1-pwa.js", "pwa();");
        file(bundle, "style.css", "body { }");
        file(bundle, "index.html", "<html><head><link rel=\"stylesheet\" href=\"style.css\">"
                + "<link rel=\"manifest\" href=\"manifest.json\"></head><body>"
                + "<script>var q = '<link href=\"a?v=0123456789ab\">';</script>"
                + "<script src=\"js/cn1-extension-host.js\"></script><script src=\"browser_bridge.js\"></script>"
                + "<script src=\"cn1-pwa.js\"></script></body></html>");
        JavaScriptCacheBusting.apply(bundle);
        assertTrue(text(bundle, "index.html").contains("js/cn1-extension-host.js?v="));

        ExtensionUsage usage = new ExtensionUsage();
        usage.pages.add("popup");
        File app = new File(dir, "app");
        ExtensionPages.write(bundle, app, usage);

        String page = text(app, "popup.html");
        assertTrue(page.contains("<script src=\"ctx-popup.js\"></script>\n<script src=\"../ext-api.js\"></script>\n"
                + "<script src=\"js/cn1-extension-host.js\"></script>"), page);
        assertTrue(page.contains("<script src=\"browser_bridge.js\"></script>"), page);
        assertTrue(page.contains("href=\"style.css\""), page);
        assertFalse(page.contains("cn1-pwa.js"), page);
        assertFalse(page.contains("manifest.json"), page);
        assertEquals("var q = '<link href=\"a?v=0123456789ab\">';", text(app, "inline-1.js").trim());
    }

    private static void file(File dir, String name, String content) throws Exception {
        Files.write(new File(dir, name).toPath(), content.getBytes(StandardCharsets.UTF_8));
    }

    private static String text(File dir, String name) throws Exception {
        return new String(Files.readAllBytes(new File(dir, name).toPath()), StandardCharsets.UTF_8);
    }

    @Test
    void wantedWhenUsedOrConfiguredUnlessTurnedOff() {
        BuildRequest r = new BuildRequest();
        assertFalse(JavaScriptExtension.isWanted(r, false));
        assertTrue(JavaScriptExtension.isWanted(r, true));
        r.putArgument("javascript.extension.appUrls", "https://app.example.com/*");
        assertTrue(JavaScriptExtension.isWanted(r, false));
        r.putArgument("javascript.extension", "false");
        assertFalse(JavaScriptExtension.isWanted(r, true));
        r.putArgument("javascript.extension", "FALSE");
        assertTrue(JavaScriptExtension.isDisabled(r));
        BuildRequest forced = new BuildRequest();
        forced.putArgument("javascript.extension", "true");
        assertTrue(JavaScriptExtension.isWanted(forced, false));
    }

    @Test
    void urlMatchesFollowsBrowserMatchPatterns() {
        assertTrue(JavaScriptExtension.urlMatches("https://app.example.com/x?y=1", "https://app.example.com/*"));
        assertTrue(JavaScriptExtension.urlMatches("http://localhost:8080/", "http://localhost/*"));
        assertTrue(JavaScriptExtension.urlMatches("https://a.b.example.com/", "*://*.example.com/*"));
        assertTrue(JavaScriptExtension.urlMatches("https://example.com/", "https://*.example.com/*"));
        assertTrue(JavaScriptExtension.urlMatches("https://app.example.com/app/x/main", "https://app.example.com/app/*/main"));
        assertFalse(JavaScriptExtension.urlMatches("https://www.example.com/", "https://app.example.com/*"));
        assertFalse(JavaScriptExtension.urlMatches("https://badexample.com/", "https://*.example.com/*"));
        assertFalse(JavaScriptExtension.urlMatches("http://app.example.com/", "https://app.example.com/*"));
        assertFalse(JavaScriptExtension.urlMatches("https://app.example.com/other", "https://app.example.com/app/*"));
        // Matched as the browser opens it, dot segments resolved, encoded ones too.
        assertTrue(JavaScriptExtension.urlMatches("https://app.example.com/other/../app/", "https://app.example.com/app/*"));
        assertFalse(JavaScriptExtension.urlMatches("https://app.example.com/app/../other", "https://app.example.com/app/*"));
        assertFalse(JavaScriptExtension.urlMatches("https://app.example.com/app/%2e%2E/other", "https://app.example.com/app/*"));
        assertEquals("/a/", JavaScriptExtension.removeDotSegments("/a/b/.."));
        assertEquals("/", JavaScriptExtension.removeDotSegments("/.."));
    }

    @Test
    void usingTheApiWithoutAppUrlsExplainsTheFix() {
        BuildRequest r = new BuildRequest();
        IOException e = assertThrows(IOException.class, () -> JavaScriptExtension.manifest(r));
        assertTrue(e.getMessage().contains("@WebExtension"), e.getMessage());
    }
}
