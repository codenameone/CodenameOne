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
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Turns the translated {@code ExtensionApplication} (the JavaScript port's dist directory) into
 * the {@code app/} directory of the extension: the background loads its scripts, and each page
 * the application creates gets its own HTML file.
 *
 * <p>Extension pages run under a content security policy that refuses inline scripts, so every
 * inline script of the port's {@code index.html} is moved into a file of its own. Each page
 * loads {@code ctx-<page>.js}, which names the page, and {@code ../ext-api.js}, which answers
 * the Java side's extension calls, before the port's host script.</p>
 */
final class ExtensionPages {
    private static final Pattern INLINE = Pattern.compile("<script>(.*?)</script>", Pattern.DOTALL);
    private static final String HOST_SCRIPT = "<script src=\"js/cn1-extension-host.js\"></script>";

    private ExtensionPages() {
    }

    static void write(File bundle, File app, ExtensionUsage usage) throws IOException {
        Executor.copyDirectory(bundle, app);
        // A web application's leftovers that mean nothing in an extension.
        Files.deleteIfExists(new File(app, "manifest.json").toPath());
        Files.deleteIfExists(new File(app, "sw.js").toPath());
        File index = new File(app, "index.html");
        if (!index.isFile()) {
            throw new IOException("The extension's translated application has no index.html");
        }
        String html = new String(Files.readAllBytes(index.toPath()), StandardCharsets.UTF_8);
        // The bundle of an extension-only build has been through the web packaging, which puts a
        // ?v= on every reference so that a browser cannot mix two builds. An extension's files are
        // read from its package and never from an HTTP cache, and the lines below look for the
        // plain references, so the version comes off here: after the inline scripts have moved
        // out, whose text is not markup and stays as it was written.
        html = unversion(externalize(html, app), app);
        // The prefetches the packaging adds for what the worker imports fill the HTTP cache the
        // worker reads. An extension loads from its package and has none, and they name the
        // versioned URLs.
        html = JavaScriptCacheBusting.withoutPrefetches(html);
        // The web application's offline support: a service worker and a web app manifest, which
        // an extension page neither needs nor may register (the extension has its own worker).
        html = html.replace("<script src=\"cn1-pwa.js\"></script>", "")
                .replace("<link rel=\"manifest\" href=\"manifest.json\">", "");
        Files.deleteIfExists(new File(app, "cn1-pwa.js").toPath());
        if (!html.contains(HOST_SCRIPT)) {
            throw new IOException("The extension's index.html does not load js/cn1-extension-host.js");
        }
        Files.write(new File(app, "popup.css").toPath(),
                "html, body { width: 380px; height: 560px; }\n".getBytes(StandardCharsets.UTF_8));
        for (String page : usage.pages) {
            Files.write(new File(app, "ctx-" + page + ".js").toPath(),
                    ("self.__cn1ExtContext = '" + page + "';\n").getBytes(StandardCharsets.UTF_8));
            String out = html.replace(HOST_SCRIPT, "<script src=\"ctx-" + page + ".js\"></script>\n"
                    + "<script src=\"../ext-api.js\"></script>\n" + HOST_SCRIPT);
            if ("popup".equals(page)) {
                out = out.replace("</head>", "<link rel=\"stylesheet\" href=\"popup.css\">\n</head>");
            }
            Files.write(new File(app, page + ".html").toPath(), out.getBytes(StandardCharsets.UTF_8));
        }
        Files.delete(index.toPath());
    }

    /**
     * The translation's leading chunks in {@code app}, {@code translated_app_<n>.js}, by number.
     * Their order does not matter to the VM (each only defines classes), but a stable one keeps
     * the manifest reproducible; {@code translated_app.js} itself is loaded after them all.
     */
    static List<String> translatedChunks(File app) {
        List<String> out = new ArrayList<String>();
        String[] names = app.list();
        if (names != null) {
            for (String n : names) {
                if (n.startsWith("translated_app_") && n.endsWith(".js")) {
                    out.add(n);
                }
            }
        }
        Collections.sort(out, new java.util.Comparator<String>() {
            @Override
            public int compare(String a, String b) {
                return a.length() != b.length() ? a.length() - b.length() : a.compareTo(b);
            }
        });
        return out;
    }

    /**
     * Drops the cache-busting {@code ?v=} queries from the scripts and stylesheets
     * {@code index.html} names.
     *
     * <p>The web build's last packaging step versions every one of them, so that a browser's
     * HTTP cache can never pair one build's {@code index.html} with another build's scripts. An
     * extension has no such cache to defeat: the browser loads it from the installed package,
     * which changes only as a whole. And everything this class does to the page is written against
     * the plain names -- removing the {@code cn1-pwa.js} tag, finding the host script and putting
     * each page's context scripts before it. Left versioned, the host script was not found and
     * every extension build failed, and the tag of the deleted {@code cn1-pwa.js} stayed in the
     * pages.</p>
     *
     * <p>Only what the versioning wrote is removed: a {@code ?v=} on the references it versions,
     * and only when it is the hash of the very file in {@code app} the reference names. An
     * author's own query keeps its URL as written, even one that happens to look like a version;
     * so do an image, a {@code data-src} and a non-stylesheet link.</p>
     *
     * <p>The page is matched as text, so a reference quoted inside a script's body or another
     * attribute's value is read like a real one. That is deliberate: with the hash it has to
     * carry it names the very file in this package, and the plain name loads the same one.</p>
     */
    static String unversion(String html, File app) throws IOException {
        return JavaScriptCacheBusting.unversionScriptsAndStylesheets(app, html);
    }

    /** Moves every inline script into {@code inline-<n>.js}. */
    static String externalize(String html, File dir) throws IOException {
        Matcher m = INLINE.matcher(html);
        StringBuffer sb = new StringBuffer();
        int n = 0;
        while (m.find()) {
            n++;
            String name = "inline-" + n + ".js";
            Files.write(new File(dir, name).toPath(), m.group(1).getBytes(StandardCharsets.UTF_8));
            m.appendReplacement(sb, Matcher.quoteReplacement("<script src=\"" + name + "\"></script>"));
        }
        m.appendTail(sb);
        return sb.toString();
    }
}
