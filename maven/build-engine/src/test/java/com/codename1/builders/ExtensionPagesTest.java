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

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// The extension's pages are made from the web bundle AFTER its last packaging step, so they see
/// `index.html` the way that step leaves it: every script and stylesheet versioned with `?v=`.
/// The JavaScript screenshot nightly failed on exactly that ("does not load
/// js/cn1-extension-host.js") the night the versioning landed.
class ExtensionPagesTest {

    private static void write(File dir, String name, String text) throws IOException {
        File f = new File(dir, name);
        f.getParentFile().mkdirs();
        Files.write(f.toPath(), text.getBytes(StandardCharsets.UTF_8));
    }

    private static String read(File f) throws IOException {
        return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
    }

    @Test
    void pagesAreMadeFromAVersionedBundle(@TempDir File dir) throws Exception {
        File bundle = new File(dir, "bundle");
        write(bundle, "index.html", "<html><head>\n"
                + "<link rel=\"manifest\" href=\"manifest.json\">\n"
                + "<link rel=\"stylesheet\" href=\"style.css\">\n"
                + "<script src=\"cn1-pwa.js\"></script>\n"
                + "<script>var inline = 1;</script>\n"
                + "<script src=\"js/cn1-extension-host.js\"></script>\n"
                + "</head><body></body></html>\n");
        write(bundle, "style.css", "body {}\n");
        write(bundle, "cn1-pwa.js", "// pwa\n");
        write(bundle, "manifest.json", "{}\n");
        write(bundle, "js/cn1-extension-host.js", "// host\n");
        write(bundle, "worker.js", "importScripts('translated_app.js');\n");
        write(bundle, "translated_app.js", "// app\n");

        // The web build's last step, exactly as every packaging path runs it.
        JavaScriptCacheBusting.apply(bundle);
        String versioned = read(new File(bundle, "index.html"));
        assertTrue(versioned.contains("js/cn1-extension-host.js?v="), versioned);
        assertTrue(versioned.contains("cn1-pwa.js?v="), versioned);

        ExtensionUsage usage = new ExtensionUsage();
        usage.pages.add("popup");
        File app = new File(dir, "app");
        ExtensionPages.write(bundle, app, usage);

        String popup = read(new File(app, "popup.html"));
        int ctx = popup.indexOf("<script src=\"ctx-popup.js\"></script>");
        int api = popup.indexOf("<script src=\"../ext-api.js\"></script>");
        int host = popup.indexOf("<script src=\"js/cn1-extension-host.js\"></script>");
        assertTrue(ctx >= 0 && api > ctx && host > api, popup);
        // The deleted offline-support script must not be loaded by an extension page.
        assertFalse(popup.contains("cn1-pwa.js"), popup);
        assertFalse(new File(app, "cn1-pwa.js").exists());
        assertFalse(popup.contains("?v="), popup);
        // The packaging prefetched what the worker imports; an extension page has no HTTP cache.
        assertTrue(versioned.contains("<link rel=\"prefetch\" href=\"translated_app.js?v="), versioned);
        assertFalse(popup.contains("rel=\"prefetch\""), popup);
        assertTrue(popup.contains("<link rel=\"stylesheet\" href=\"style.css\">"), popup);
        assertTrue(popup.contains("<script src=\"inline-1.js\"></script>"), popup);
        assertEquals("var inline = 1;", read(new File(app, "inline-1.js")));
    }

    @Test
    void onlyTheVersionQueryIsDropped(@TempDir File app) throws Exception {
        write(app, "a.js", "// a\n");
        write(app, "b.css", "b {}\n");
        write(app, "own.js", "// the author versions this one by hand\n");
        write(app, "a.png", "png");
        String a = JavaScriptCacheBusting.fileHash(new File(app, "a.js"));
        String b = JavaScriptCacheBusting.fileHash(new File(app, "b.css"));
        String png = JavaScriptCacheBusting.fileHash(new File(app, "a.png"));
        assertEquals("<script src=\"a.js\"></script><link rel=\"stylesheet\" href='b.css'>",
                ExtensionPages.unversion("<script src=\"a.js?v=" + a + "\"></script>"
                        + "<link rel=\"stylesheet\" href='b.css?v=" + b + "'>", app));
        // Not what the versioning writes: an author's own version that looks like one but is not
        // the file's hash, a version on a file the bundle does not have, another file's hash,
        // another query, an author's short or uppercase version, an image, a data-src, a
        // non-stylesheet link, a query in the middle, a mismatched quote.
        String keep = "<script src=\"own.js?v=0123456789ab\"></script>"
                + "<link rel=\"stylesheet\" href=\"gone.css?v=0123456789ab\">"
                + "<script src=\"own.js?v=" + a + "\"></script>"
                + "<script src=\"a.js?x=1\"></script><script src=\"lib.js?v=123\"></script>"
                + "<script src=\"up.js?v=0123456789AB\"></script>"
                + "<img src=\"a.png?v=" + png + "\"><div data-src=\"a.js?v=" + a + "\"></div>"
                + "<link rel=\"icon\" href=\"a.png?v=" + png + "\">"
                + "<script src=\"a.js?v=" + a + "&w=3\"></script><script src=\"a.js?v=" + a + "'></script>"
                // Not a reference: an attribute whose name only ends like one, on the tags the
                // versioning reads. A word boundary also matches after the hyphen.
                + "<script data-src=\"a.js?v=" + a + "\"></script>"
                + "<link rel=\"stylesheet\" data-href=\"b.css?v=" + b + "\">"
                + "<link data-rel=\"stylesheet\" href=\"b.css?v=" + b + "\">"
                // Not the whole query: the tail of an author's own query or fragment.
                + "<link rel=\"stylesheet\" href=\"b.css?next=?v=" + b + "\">"
                + "<link rel=\"stylesheet\" href=\"b.css#?v=" + b + "\">";
        assertEquals(keep, ExtensionPages.unversion(keep, app));
    }

    /// The reference is versioned, whatever stands before it in its tag.
    @Test
    void aDataAttributeIsNotTheReference(@TempDir File app) throws Exception {
        write(app, "a.js", "// a\n");
        write(app, "b.css", "b {}\n");
        String js = "?v=" + JavaScriptCacheBusting.fileHash(new File(app, "a.js"));
        String css = "?v=" + JavaScriptCacheBusting.fileHash(new File(app, "b.css"));
        assertEquals("<script data-src=\"a.js\" src=\"a.js" + js + "\"></script>",
                JavaScriptCacheBusting.versionScripts(app, "<script data-src=\"a.js\" src=\"a.js\"></script>"));
        assertEquals("<link data-href=\"b.css\" rel=\"stylesheet\" href=\"b.css" + css + "\">",
                JavaScriptCacheBusting.versionStylesheets(app,
                        "<link data-href=\"b.css\" rel=\"stylesheet\" href=\"b.css\">"));
        assertEquals("<link data-rel=\"stylesheet\" href=\"b.css\">",
                JavaScriptCacheBusting.versionStylesheets(app, "<link data-rel=\"stylesheet\" href=\"b.css\">"));
        // No space before the name is still the attribute: a browser reads it so.
        assertEquals("<script id=\"x\"src=\"a.js" + js + "\"></script>",
                JavaScriptCacheBusting.versionScripts(app, "<script id=\"x\"src=\"a.js\"></script>"));
    }
}
