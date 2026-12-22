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
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/// Gives every file a browser bundle loads a URL that changes when the file does.
///
/// A web build is several files loaded by name: `index.html`, the scripts it names, the
/// `worker.js` it starts and the scripts that worker imports, then the themes and assets the
/// running application fetches. A browser keeps each of those in its HTTP cache by URL, and
/// nothing forces it to recheck all of them together. A page could therefore run this build's
/// `index.html` over a previous build's `translated_app.js`: an application that draws wrong
/// (the BuildCloud console's sidebar painted labels over their icons in Firefox) until the
/// cache entry happens to expire, through any number of ordinary reloads. The scripts a worker
/// imports are the easiest to strand, because a reload revalidates the page and not
/// necessarily what its worker loads.
///
/// So the names stay as they are -- tools, hosts and tests address these files by name -- and
/// every reference gets a `?v=` query: a script's own content hash for the scripts `index.html`
/// and `worker.js` name, and the hash of the whole bundle for everything else. The bundle hash
/// goes on `<html data-cn1-app-version>`, which is what the port appends to the assets it
/// fetches and what `browser_bridge.js` appends to the worker's URL. A changed file is a new
/// URL, which no cache has; an unchanged file keeps its URL and stays cached.
///
/// `index.html` itself is the one file that cannot be renamed this way, since it is what a
/// user opens. Hosts serve it so that it is revalidated (`no-cache`), and the PWA service
/// worker refreshes it with its own versioned cache.
///
/// The rewrite is idempotent: a reference that already carries a query is left alone.
/// Keep the BuildDaemon copy identical apart from its package.
final class JavaScriptCacheBusting {
    static final String VERSION_ATTRIBUTE = "data-cn1-app-version";

    private static final Pattern IMPORT_SCRIPTS = Pattern.compile("importScripts\\(([^)]*)\\)");
    private static final Pattern QUOTED = Pattern.compile("(['\"])([^'\"]*)\\1");
    // The lookbehinds keep `data-src`, `data-rel` and `data-href` out: a word boundary alone also
    // matches after the hyphen, and the first match in a tag is the one that gets the version.
    private static final Pattern SCRIPT_SRC = Pattern.compile(
            "(<script\\b[^>]*?(?<![-\\w])src\\s*=\\s*)(['\"])([^'\"]*)\\2", Pattern.CASE_INSENSITIVE);
    private static final Pattern LINK_TAG = Pattern.compile("<link\\b[^>]*>", Pattern.CASE_INSENSITIVE);
    private static final Pattern STYLESHEET = Pattern.compile(
            "(?<![-\\w])rel\\s*=\\s*(['\"])\\s*stylesheet\\s*\\1", Pattern.CASE_INSENSITIVE);
    private static final Pattern HREF = Pattern.compile(
            "((?<![-\\w])href\\s*=\\s*)(['\"])([^'\"]*)\\2", Pattern.CASE_INSENSITIVE);
    private static final Pattern HTML_TAG = Pattern.compile("<html\\b[^>]*>", Pattern.CASE_INSENSITIVE);
    private static final Pattern VERSION_ATTR = Pattern.compile(
            "\\b" + VERSION_ATTRIBUTE + "\\s*=\\s*(['\"])[^'\"]*\\1", Pattern.CASE_INSENSITIVE);

    private JavaScriptCacheBusting() { }

    /// Versions every reference in `app`'s `index.html` and `worker.js`. Returns the bundle
    /// version written to `index.html`.
    static String apply(File app) throws IOException {
        // Refuse a symbolic link before the first write: worker.js or index.html -- or the bundle
        // directory itself -- could otherwise send the rewrite outside the bundle.
        if (Files.isSymbolicLink(app.toPath())) {
            throw new IOException("Symlink in browser bundle: " + app);
        }
        collect(app, new ArrayList<File>());
        // worker.js first: the bundle version is computed over the files as they will be
        // served, so building the same bundle twice gives the same version.
        File worker = new File(app, "worker.js");
        if (worker.isFile()) {
            write(worker, versionImports(app, read(worker)));
        }
        String version = bundleVersion(app);
        File page = new File(app, "index.html");
        if (page.isFile()) {
            String html = read(page);
            html = versionScripts(app, html);
            html = versionStylesheets(app, html);
            html = stampVersion(html, version);
            write(page, html);
        }
        return version;
    }

    static String versionImports(File app, String js) throws IOException {
        Matcher m = IMPORT_SCRIPTS.matcher(js);
        StringBuffer out = new StringBuffer();
        while (m.find()) {
            Matcher q = QUOTED.matcher(m.group(1));
            StringBuffer args = new StringBuffer();
            while (q.find()) {
                q.appendReplacement(args, Matcher.quoteReplacement(
                        q.group(1) + versioned(app, q.group(2)) + q.group(1)));
            }
            q.appendTail(args);
            m.appendReplacement(out, Matcher.quoteReplacement("importScripts(" + args + ")"));
        }
        m.appendTail(out);
        return out.toString();
    }

    static String versionScripts(File app, String html) throws IOException {
        Matcher m = SCRIPT_SRC.matcher(html);
        StringBuffer out = new StringBuffer();
        while (m.find()) {
            m.appendReplacement(out, Matcher.quoteReplacement(
                    m.group(1) + m.group(2) + versioned(app, m.group(3)) + m.group(2)));
        }
        m.appendTail(out);
        return out.toString();
    }

    static String versionStylesheets(File app, String html) throws IOException {
        Matcher m = LINK_TAG.matcher(html);
        StringBuffer out = new StringBuffer();
        while (m.find()) {
            String tag = m.group();
            if (STYLESHEET.matcher(tag).find()) {
                Matcher h = HREF.matcher(tag);
                if (h.find()) {
                    tag = tag.substring(0, h.start()) + h.group(1) + h.group(2)
                            + versioned(app, h.group(3)) + h.group(2) + tag.substring(h.end());
                }
            }
            m.appendReplacement(out, Matcher.quoteReplacement(tag));
        }
        m.appendTail(out);
        return out.toString();
    }

    /// The inverse of [#versionScripts] and [#versionStylesheets]: drops the `?v=` this class
    /// writes from exactly the references it writes it on, a script's `src` and a stylesheet
    /// link's `href`, and only where it is what [#versioned] writes for that path in `app`.
    /// Anything else keeps its query -- an author's own `?v=` above all, which this class never
    /// writes over, since it leaves a reference that already has a query alone. Judged by shape,
    /// an author's twelve hex digits would be stripped and the page would load a different URL.
    static String unversionScriptsAndStylesheets(File app, String html) throws IOException {
        Matcher m = SCRIPT_SRC.matcher(html);
        StringBuffer out = new StringBuffer();
        while (m.find()) {
            m.appendReplacement(out, Matcher.quoteReplacement(
                    m.group(1) + m.group(2) + unversioned(app, m.group(3)) + m.group(2)));
        }
        m.appendTail(out);
        m = LINK_TAG.matcher(out.toString());
        out = new StringBuffer();
        while (m.find()) {
            String tag = m.group();
            if (STYLESHEET.matcher(tag).find()) {
                Matcher h = HREF.matcher(tag);
                if (h.find()) {
                    tag = tag.substring(0, h.start()) + h.group(1) + h.group(2)
                            + unversioned(app, h.group(3)) + h.group(2) + tag.substring(h.end());
                }
            }
            m.appendReplacement(out, Matcher.quoteReplacement(tag));
        }
        m.appendTail(out);
        return out.toString();
    }

    private static final Pattern VERSION_SUFFIX = Pattern.compile("\\?v=[0-9a-f]{12}$");

    /// `path` without the version [#versioned] put on it, or `path` unchanged when the query is
    /// not exactly that: the hash of the file the rest of the path names.
    private static String unversioned(File app, String path) throws IOException {
        Matcher m = VERSION_SUFFIX.matcher(path);
        if (!m.find()) {
            return path;
        }
        String plain = path.substring(0, m.start());
        return versioned(app, plain).equals(path) ? plain : path;
    }

    static String stampVersion(String html, String version) {
        Matcher m = HTML_TAG.matcher(html);
        if (!m.find()) {
            return html;
        }
        String tag = m.group();
        String attr = VERSION_ATTRIBUTE + "=\"" + version + "\"";
        Matcher v = VERSION_ATTR.matcher(tag);
        String stamped = v.find()
                ? tag.substring(0, v.start()) + attr + tag.substring(v.end())
                : "<html " + attr + tag.substring("<html".length());
        return html.substring(0, m.start()) + stamped + html.substring(m.end());
    }

    /// `path?v=<hash of the file>` for a file of this bundle; anything else -- an absolute or
    /// external URL, a reference that already has a query, a file that is not there -- is
    /// returned as it is.
    static String versioned(File app, String path) throws IOException {
        if (path.isEmpty() || path.indexOf('?') >= 0 || path.indexOf('#') >= 0 || path.indexOf(':') >= 0
                || path.startsWith("/") || path.startsWith("\\") || path.indexOf("..") >= 0) {
            return path;
        }
        File file = new File(app, path);
        if (!file.isFile()) {
            return path;
        }
        return path + "?v=" + fileHash(file);
    }

    /// The version a file's own URL carries: twelve hex digits of its SHA-256.
    static String fileHash(File file) throws IOException {
        MessageDigest digest = sha256();
        update(digest, file);
        return hex(digest.digest());
    }

    /// The hash of every file in the bundle, by path and content. Two are left out: `index.html`,
    /// which carries this version and is never fetched under it, and `sw.js`, which the PWA step
    /// rewrites after this one from the bundle this version describes.
    static String bundleVersion(File app) throws IOException {
        List<File> files = new ArrayList<File>();
        collect(app, files);
        Collections.sort(files);
        MessageDigest digest = sha256();
        for (File file : files) {
            String path = app.toURI().relativize(file.toURI()).toASCIIString();
            if ("sw.js".equals(path) || "index.html".equals(path)) {
                continue;
            }
            digest.update(path.getBytes(StandardCharsets.UTF_8));
            digest.update((byte) 0);
            update(digest, file);
        }
        return hex(digest.digest());
    }

    private static void collect(File dir, List<File> out) throws IOException {
        File[] children = dir.listFiles();
        if (children == null) {
            return;
        }
        for (File child : children) {
            if (Files.isSymbolicLink(child.toPath())) {
                throw new IOException("Symlink in browser bundle: " + child);
            }
            if (child.isDirectory()) {
                collect(child, out);
            } else if (child.isFile()) {
                out.add(child);
            }
        }
    }

    private static MessageDigest sha256() throws IOException {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IOException(e);
        }
    }

    private static void update(MessageDigest digest, File file) throws IOException {
        byte[] buffer = new byte[8192];
        try (InputStream in = new FileInputStream(file)) {
            int count;
            while ((count = in.read(buffer)) != -1) {
                digest.update(buffer, 0, count);
            }
        }
    }

    /// Twelve hex digits: 48 bits, far past any chance of two builds of one file colliding.
    private static String hex(byte[] bytes) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 6; i++) {
            sb.append(String.format(Locale.ROOT, "%02x", bytes[i] & 255));
        }
        return sb.toString();
    }

    private static String read(File file) throws IOException {
        return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
    }

    private static void write(File file, String value) throws IOException {
        Files.write(file.toPath(), value.getBytes(StandardCharsets.UTF_8));
    }
}
