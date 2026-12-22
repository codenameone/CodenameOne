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
    // The tags below are matched with or without a "?v=" query: the bundle reaches this class
    // after JavaScriptPwa, whose JavaScriptCacheBusting gives every script reference one.
    private static final Pattern HOST_SCRIPT = Pattern.compile(
            "<script src=\"js/cn1-extension-host\\.js(?:\\?v=[^\"]*)?\"></script>");
    private static final Pattern PWA_SCRIPT = Pattern.compile(
            "<script src=\"cn1-pwa\\.js(?:\\?v=[^\"]*)?\"></script>");
    private static final Pattern MANIFEST_LINK = Pattern.compile(
            "<link rel=\"manifest\" href=\"manifest\\.json(?:\\?v=[^\"]*)?\">");

    /** The content version {@link JavaScriptCacheBusting} puts on a script or stylesheet reference. */
    private static final Pattern VERSIONED = Pattern.compile(
            "(<(?:script|link)\\b[^>]*\\b(?:src|href)=\"[^\"?]*)\\?v=[0-9a-f]+\"");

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
        html = VERSIONED.matcher(externalize(html, app)).replaceAll("$1\"");
        // The web application's offline support: a service worker and a web app manifest, which
        // an extension page neither needs nor may register (the extension has its own worker).
        html = PWA_SCRIPT.matcher(html).replaceAll("");
        html = MANIFEST_LINK.matcher(html).replaceAll("");
        Files.deleteIfExists(new File(app, "cn1-pwa.js").toPath());
        Matcher host = HOST_SCRIPT.matcher(html);
        if (!host.find()) {
            throw new IOException("The extension's index.html does not load js/cn1-extension-host.js");
        }
        String hostTag = host.group();
        Files.write(new File(app, "popup.css").toPath(),
                "html, body { width: 380px; height: 560px; }\n".getBytes(StandardCharsets.UTF_8));
        for (String page : usage.pages) {
            Files.write(new File(app, "ctx-" + page + ".js").toPath(),
                    ("self.__cn1ExtContext = '" + page + "';\n").getBytes(StandardCharsets.UTF_8));
            String out = html.replace(hostTag, "<script src=\"ctx-" + page + ".js\"></script>\n"
                    + "<script src=\"../ext-api.js\"></script>\n" + hostTag);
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
