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
import java.util.Arrays;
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
/// `index.html` also prefetches what the application needs before it can paint: the scripts
/// its worker imports, which the browser would otherwise only discover after the page's own
/// scripts ran and started the worker, and whatever the build names in `javascript.prefetch`
/// (fonts and resource files the port fetches while it starts). They then download alongside
/// the page instead of one after another.
///
/// The rewrite is idempotent: a reference that already carries a query is left alone, and the
/// prefetches are written anew each time.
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
    private static final Pattern HEAD_END = Pattern.compile("</head\\s*>", Pattern.CASE_INSENSITIVE);
    private static final Pattern REL = Pattern.compile(
            "\\brel\\s*=\\s*(['\"])([^'\"]*)\\1", Pattern.CASE_INSENSITIVE);
    /// A prefetch this step wrote: dropped and written again on every run, so a rebuild never
    /// keeps one naming the previous build's version. A link written by hand in exactly this
    /// form, a 12-digit version included, could only have been copied from a build's output,
    /// and would name that build's files.
    private static final Pattern GENERATED_PREFETCH = Pattern.compile(
            "<link rel=\"prefetch\" href=\"[^\"]*\\?v=[0-9a-f]{12}\"(?: crossorigin)?>\n");

    private JavaScriptCacheBusting() { }

    /// Versions every reference in `app`'s `index.html` and `worker.js`. Returns the bundle
    /// version written to `index.html`.
    static String apply(File app) throws IOException {
        return apply(app, Collections.<String>emptyList());
    }

    /// As [#apply(File)], also prefetching `fetched`: bundle paths, relative to `app`, that the
    /// running application fetches under the bundle version while it starts.
    static String apply(File app, List<String> fetched) throws IOException {
        // Refuse a symbolic link before the first write: worker.js or index.html -- or the bundle
        // directory itself -- could otherwise send the rewrite outside the bundle.
        if (Files.isSymbolicLink(app.toPath())) {
            throw new IOException("Symlink in browser bundle: " + app);
        }
        collect(app, new ArrayList<File>());
        List<String> paths = bundlePaths(app, fetched);
        // worker.js first: the bundle version is computed over the files as they will be
        // served, so building the same bundle twice gives the same version.
        File worker = new File(app, "worker.js");
        List<String> imports = new ArrayList<String>();
        if (worker.isFile()) {
            String js = versionImports(app, read(worker));
            write(worker, js);
            imports = importedScripts(js);
        }
        String version = bundleVersion(app);
        File page = new File(app, "index.html");
        if (page.isFile()) {
            String html = read(page);
            html = versionScripts(app, html);
            html = versionStylesheets(app, html);
            html = stampVersion(html, version);
            html = prefetch(html, imports, paths, version);
            write(page, html);
        }
        return version;
    }

    /// The versioned scripts of this bundle that `worker` (already rewritten) imports, in order.
    static List<String> importedScripts(String worker) {
        List<String> out = new ArrayList<String>();
        Matcher m = IMPORT_SCRIPTS.matcher(worker);
        while (m.find()) {
            Matcher q = QUOTED.matcher(m.group(1));
            while (q.find()) {
                String path = q.group(2);
                // Only what versioned() rewrote: a file of this bundle, under its own hash.
                if (path.contains("?v=") && !path.startsWith("?v=") && path.indexOf(':') < 0 && !path.startsWith("/")) {
                    out.add(path);
                }
            }
        }
        return out;
    }

    /// Every script of this bundle that `worker` imports, as written and without its query:
    /// versioned or not. A name [#versioned] leaves as it is, such as `vendor..min.js`, is
    /// still one the worker cannot start without.
    static List<String> localImports(String worker) {
        List<String> out = new ArrayList<String>();
        Matcher m = IMPORT_SCRIPTS.matcher(worker);
        while (m.find()) {
            Matcher q = QUOTED.matcher(m.group(1));
            while (q.find()) {
                String path = q.group(2);
                int end = path.length();
                int query = path.indexOf('?');
                int fragment = path.indexOf('#');
                if (query >= 0) end = query;
                if (fragment >= 0 && fragment < end) end = fragment;
                path = path.substring(0, end);
                if (!path.isEmpty() && path.indexOf(':') < 0 && !path.startsWith("/")) {
                    out.add(path);
                }
            }
        }
        return out;
    }

    /// Adds a `<link rel="prefetch">` to `html`'s head for each worker import (the URL the
    /// worker asks for) and each `fetched` path (under the bundle version, the URL the port asks
    /// for). Both fill the HTTP cache, which the worker reads, so its import finds the script
    /// already downloaded -- or revalidates it, under `no-cache`, the backend's default. A host
    /// that answers with `no-store` would have the worker download it again; nothing Codename One
    /// ships or documents sends that for a web build's files.
    ///
    /// Not `rel="preload"`: a preload fills the page's own preload cache, which a worker never
    /// reads, so Chrome warned of every one of them that it was preloaded and not used. A
    /// prefetch was as fast (the Initializr's first frame in 3.5 s on a 20 Mbit/s link, against
    /// 4.6 s with neither) and warns of nothing. Safari ignores it and loads as it did before.
    static String prefetch(String html, List<String> imports, List<String> fetched, String version) {
        html = withoutPrefetches(html);
        Matcher head = HEAD_END.matcher(html);
        if (!head.find()) {
            return html;
        }
        StringBuilder links = new StringBuilder();
        for (String script : imports) {
            appendPrefetch(html, links, script, "");
        }
        for (String p : fetched) {
            // The port fetches these and loads fonts through FontFace, both in CORS mode.
            appendPrefetch(html, links, urlPath(p) + "?v=" + version, " crossorigin");
        }
        if (links.length() == 0) {
            return html;
        }
        return html.substring(0, head.start()) + links + html.substring(head.start());
    }

    /// `html` without the prefetches [#prefetch] wrote. A page that is not served over HTTP --
    /// an extension's, read from its package -- has no cache for them to fill, and they name the
    /// versioned URLs that page does not use.
    static String withoutPrefetches(String html) {
        return GENERATED_PREFETCH.matcher(html).replaceAll("");
    }

    /// `fetched` trimmed, each checked to be a file of the bundle under exactly that name. It
    /// runs before anything is written, whether or not the page can carry the links: a
    /// misspelled hint would otherwise fetch nothing early, silently. Letter case counts
    /// although the default macOS and Windows file systems ignore it, because the host the
    /// bundle is deployed to commonly does not, and the prefetch would then be a 404.
    static List<String> bundlePaths(File app, List<String> fetched) throws IOException {
        List<String> out = new ArrayList<String>();
        for (String path : fetched) {
            String p = path.trim();
            if (p.isEmpty()) {
                continue;
            }
            if (p.indexOf('?') >= 0 || p.indexOf('#') >= 0 || p.indexOf(':') >= 0 || p.startsWith("/")
                    || p.indexOf("..") >= 0 || !isFileNamedExactly(app, p)) {
                throw new IOException("javascript.prefetch names " + p + ", which is not a file of the bundle");
            }
            out.add(p);
        }
        return out;
    }

    private static boolean isFileNamedExactly(File app, String path) {
        File at = app;
        for (String part : path.split("/", -1)) {
            String[] names = at.list();
            if (part.isEmpty() || names == null || !Arrays.asList(names).contains(part)) {
                return false;
            }
            at = new File(at, part);
        }
        return at.isFile();
    }

    /// The bundle files `html` loads itself: its scripts and the targets of its stylesheet,
    /// manifest and module preload links, as written (still URL-encoded) and without a query.
    /// A prefetch or preload link is a hint, not a load: the page works without its target.
    static List<String> pageFiles(String html) {
        List<String> out = new ArrayList<String>();
        Matcher script = SCRIPT_SRC.matcher(html);
        while (script.find()) {
            addLocal(out, script.group(3));
        }
        Matcher link = LINK_TAG.matcher(html);
        while (link.find()) {
            String tag = link.group();
            Matcher rel = REL.matcher(tag);
            Matcher href = HREF.matcher(tag);
            if (rel.find() && href.find() && loadsAtStart(rel.group(2))) {
                addLocal(out, href.group(3));
            }
        }
        return out;
    }

    private static boolean loadsAtStart(String rel) {
        for (String token : rel.trim().split("\\s+")) {
            for (String kind : new String[] {"stylesheet", "manifest", "modulepreload"}) {
                if (kind.equalsIgnoreCase(token)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static void addLocal(List<String> out, String ref) {
        String path = unescapeAttribute(ref.trim());
        int end = path.length();
        for (char stop : new char[] {'?', '#'}) {
            int at = path.indexOf(stop);
            if (at >= 0 && at < end) {
                end = at;
            }
        }
        path = path.substring(0, end);
        while (path.startsWith("./")) {
            path = path.substring(2);
        }
        if (!path.isEmpty() && path.indexOf(':') < 0 && !path.startsWith("/")) {
            out.add(path);
        }
    }

    private static void appendPrefetch(String html, StringBuilder links, String href, String mode) {
        String attr = "href=\"" + escapeAttribute(href) + "\"";
        // One the page already names, as a prefetch or a preload, is left to the page.
        if (html.contains("rel=\"prefetch\" " + attr) || html.contains("rel=\"preload\" " + attr)
                || links.indexOf(attr) >= 0) {
            return;
        }
        links.append("<link rel=\"prefetch\" ").append(attr).append(mode).append(">\n");
    }

    /// A bundle path, named as the file is, as a relative URL: a file may be named `100%.ttf`,
    /// which written as it is reads as an escape. Encoded as the precache list encodes the
    /// bundle's paths (`File.toURI`), so both name the file by one URL. [#bundlePaths] has
    /// refused a `:`, so the first segment never reads as a scheme.
    private static String urlPath(String path) {
        try {
            return new java.net.URI(null, null, path, null).toASCIIString();
        } catch (java.net.URISyntaxException e) {
            return path;
        }
    }

    /// `value` as the text of a double-quoted HTML attribute: a file may be named `a&b.ttf` or
    /// even `a"b.ttf`, and the browser decodes the entity before it resolves the URL.
    private static String escapeAttribute(String value) {
        StringBuilder out = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '&': out.append("&amp;"); break;
                case '"': out.append("&quot;"); break;
                case '<': out.append("&lt;"); break;
                case '>': out.append("&gt;"); break;
                default: out.append(c);
            }
        }
        return out.toString();
    }

    /// The text of an HTML attribute as the browser reads it: `a&amp;b.css` names `a&b.css`.
    private static String unescapeAttribute(String value) {
        if (value.indexOf('&') < 0) {
            return value;
        }
        StringBuilder out = new StringBuilder(value.length());
        int i = 0;
        while (i < value.length()) {
            char c = value.charAt(i);
            int end = c == '&' ? value.indexOf(';', i) : -1;
            String decoded = end > i ? entity(value.substring(i + 1, end)) : null;
            if (decoded == null) {
                out.append(c);
                i++;
            } else {
                out.append(decoded);
                i = end + 1;
            }
        }
        return out.toString();
    }

    private static String entity(String name) {
        if ("amp".equals(name)) return "&";
        if ("quot".equals(name)) return "\"";
        if ("apos".equals(name)) return "'";
        if ("lt".equals(name)) return "<";
        if ("gt".equals(name)) return ">";
        if (name.length() > 1 && name.charAt(0) == '#') {
            try {
                boolean hex = name.charAt(1) == 'x' || name.charAt(1) == 'X';
                int code = hex ? Integer.parseInt(name.substring(2), 16) : Integer.parseInt(name.substring(1));
                return code > 0 && code <= Character.MAX_CODE_POINT ? new String(Character.toChars(code)) : null;
            } catch (NumberFormatException e) {
                return null;
            }
        }
        return null;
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
