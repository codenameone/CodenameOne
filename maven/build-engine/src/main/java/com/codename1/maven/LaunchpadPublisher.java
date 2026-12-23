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

import com.codename1.build.Log;
import com.codename1.builders.BuildException;
import java.io.File;
import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/// Launchpad as code: the launch site of an app kept in the project as
/// `launchpad/site.json` and sent to the build cloud, which serves it at
/// `/launch/<slug>`. The file holds `slug` and `spec` (the content the agent
/// skill's launchpad reference describes), and optionally `betaProgramId`: a
/// program's id links it, `null` unlinks it, and leaving the key out keeps
/// whatever link the site has (one made in the console survives a push).
///
/// A push creates the site the first time and replaces its content after that,
/// matched by slug. A new site stays a draft, opened through the preview link it
/// prints, unless the push is asked to publish it. A site that is already live
/// changes only when the push is asked to publish too, since its content would be
/// replaced in public at once. The Maven goal is
/// `cn1:launchpad-publish`, the Gradle task `cn1LaunchpadPublish`.
///
/// The prototypes and screenshots the page shows are files in the project, named in `spec`; the
/// push uploads them ([LaunchpadUploads]). [LaunchpadPrototype] makes the prototypes.
public final class LaunchpadPublisher {
    /// The site file, relative to the Codename One project folder.
    public static final String SITE_FILE = "launchpad" + File.separator + "site.json";

    /// The build client's twin of the console's `/api/v2/console/launchpad`: the console routes take
    /// a browser session, and only `/appsec/` verifies the bearer token this goal sends, as
    /// `cn1:metadata-push` does. It offers what a publish needs: list, create, edit, publish.
    private static final String API = "/appsec/7.0/launchpad";

    /// What the build cloud allows on one page.
    private static final int MAX_VARIANTS = 4;
    private static final int MAX_SHOTS = 10;

    private final Log log;
    private final StoreMetadata http;

    public LaunchpadPublisher(Log log) {
        this.log = log;
        this.http = new StoreMetadata(log);
    }

    /// Writes a starter `site.json` for an app; never overwrites one. A prototype that is built
    /// already is on the page, with its screens as the screenshots, and a second one becomes the
    /// version the page is compared with.
    ///
    /// @return true when this run should stop and let the developer edit the file: it wrote the
    ///     starter, or another run wrote one between the check and the write
    public boolean scaffold(File file, String slug, String title) throws BuildException {
        if (file.exists()) {
            return false;
        }
        JSONObject spec = new JSONObject();
        spec.put("title", title);
        spec.put("description", "One line on what " + title + " does for the person reading.");
        spec.put("theme", "light");
        spec.put("leaderboard", true);
        spec.put("suggestions", true);
        prototypes(file, spec);
        JSONArray blocks = new JSONArray();
        blocks.put(block("hero", title, "Be the first to try it.", "Join the waitlist"));
        blocks.put(block("waitlist", "Get early access", null, "Save my spot"));
        blocks.put(block("rewards", "Invite friends, skip the line", null, null));
        blocks.put(block("suggestions", "What should we build?", null, null));
        spec.put("blocks", blocks);
        JSONObject site = new JSONObject();
        site.put("slug", slug);
        site.put("spec", spec);
        try {
            File dir = file.getParentFile();
            if (dir != null && !dir.isDirectory() && !dir.mkdirs()) {
                throw new IOException("cannot create " + dir);
            }
            // CREATE_NEW: a run that wrote the file after the exists() check above keeps its file,
            // edits included, and this one reports it as already there.
            Files.write(file.toPath(), site.toString(2).getBytes(StandardCharsets.UTF_8),
                    StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
        } catch (FileAlreadyExistsException e) {
            // Another run (the IDE and a terminal, say) wrote it a moment ago. Publishing it from here
            // would create a draft out of starter text nobody has edited yet.
            log.info(file + " was written a moment ago by another run. Edit the content, then run this"
                    + " again to preview it.");
            return true;
        } catch (IOException e) {
            throw new BuildException("Couldn't write " + file + ": " + e.getMessage(), e);
        }
        log.info("Wrote " + file + ". Edit the content, then run this again to preview it.");
        return true;
    }

    private static void prototypes(File site, JSONObject spec) {
        File project = site.getAbsoluteFile().getParentFile().getParentFile();
        List<String> names = project == null ? new ArrayList<String>() : LaunchpadPrototype.built(project);
        JSONArray variants = new JSONArray();
        for (int i = 0; i < names.size() && i <= MAX_VARIANTS; i++) {
            JSONObject page = spec;
            if (i > 0) {
                page = new JSONObject();
                page.put("key", String.valueOf((char) ('a' + i)));
                variants.put(page);
            }
            page.put("prototype", names.get(i));
            JSONArray shots = new JSONArray();
            for (File shot : LaunchpadPrototype.shots(LaunchpadPrototype.dir(project, names.get(i)))) {
                if (shots.length() < MAX_SHOTS) {
                    shots.put(new JSONObject().put("image", "prototypes/" + names.get(i) + "/shots/" + shot.getName()));
                }
            }
            if (shots.length() > 0) {
                page.put("screenshots", shots);
            }
        }
        if (variants.length() > 0) {
            spec.put("variants", variants);
        }
    }

    private static JSONObject block(String kind, String heading, String body, String cta) {
        JSONObject b = new JSONObject();
        b.put("kind", kind);
        b.put("heading", heading);
        if (body != null) {
            b.put("body", body);
        }
        if (cta != null) {
            b.put("ctaLabel", cta);
        }
        return b;
    }

    /// Reads and checks the site file, and that the files it names are there, offline: before
    /// anyone is asked to sign in.
    public static JSONObject read(File file) throws BuildException {
        if (!file.isFile()) {
            throw new BuildException("No launch site file at " + file);
        }
        JSONObject site;
        try {
            site = new JSONObject(new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8));
        } catch (IOException | JSONException e) {
            throw new BuildException(file + " is not a JSON object: " + e.getMessage(), e);
        }
        Object slug = site.opt("slug");
        if (!(slug instanceof String) || ((String) slug).trim().isEmpty() || site.optJSONObject("spec") == null) {
            throw new BuildException(file + " needs a \"slug\" and a \"spec\" object.");
        }
        LaunchpadUploads.check(file, site.getJSONObject("spec"));
        return site;
    }

    /// The cloud's address without a trailing slash. The push sends a bearer token, so anything but
    /// HTTPS is refused, except on the loopback interface where a local server runs.
    public static String baseUrl(String baseUrl) throws BuildException {
        String base = baseUrl == null || baseUrl.trim().isEmpty() ? StoreMetadata.DEFAULT_BASE_URL
                : baseUrl.trim().replaceAll("/+$", "");
        if (base.regionMatches(true, 0, "https://", 0, 8)
                || base.matches("(?i)http://(localhost|127\\.0\\.0\\.1|\\[::1\\])(:[0-9]+)?(/.*)?")) {
            return base;
        }
        throw new BuildException("The base URL must use https:// (it carries your sign-in): " + base);
    }

    /// Creates or updates the site; with `live`, publishes it too.
    ///
    /// A site that is already `LIVE` is changed only with `live`, because its content would be
    /// replaced in public at once: a run that means to update a draft (a tutorial's step, an agent
    /// told to preview a change) is refused before it sends anything, naming the flag. Without that,
    /// `live` would guard publishing but not the edit that changes the same public page, and the
    /// approval an agent waits for over MCP to edit a live site would have a way around it here.
    /// The status is the one the listing just returned; the owner going live from the console
    /// between that read and the save is the only window, and it is their own two actions.
    ///
    /// `live` publishes under the developer's own sign-in, as `cn1:metadata-push` changes a public
    /// store listing. The approvals an agent waits for bound the token it holds over MCP, which
    /// BuildCloud refuses on the routes this goal calls; they cannot bound a tool the developer runs
    /// (or lets an agent run) with their own sign-in. The agent skill says to ask before adding it.
    ///
    /// @param token a bearer token; see [StoreMetadata#resolveToken]
    /// @param pkg the app's package, so the waitlist shows in its analytics; may be null
    /// @return the site's preview (draft) or public URL
    public String publish(String baseUrl, String token, File file, String pkg, boolean live) throws BuildException {
        JSONObject site = read(file);
        for (String key : site.keySet()) {
            if (!"slug".equals(key) && !"spec".equals(key) && !"betaProgramId".equals(key)) {
                // Only these three are sent: a page field written beside them ("theme", "blocks") is
                // dropped, and the run would report a save that changed nothing. packageName is the one
                // other key an agent copies from the API's create body; the goal sends the project's.
                log.warn("\"" + key + "\" in " + file + " is not read: "
                        + ("packageName".equals(key) ? "the goal sends the project's codename1.packageName."
                        : "only slug, spec and betaProgramId are, and page fields go inside \"spec\"."));
            }
        }
        final String base = baseUrl(baseUrl);
        // The server stores the slug folded to lower case; matching it as typed would miss the site
        // a mixed-case slug created, and every later run would try to create it again.
        String slug = asciiLower(site.getString("slug").trim());
        JSONObject body = new JSONObject();
        JSONObject spec = site.getJSONObject("spec");
        boolean uploads = LaunchpadUploads.check(file, spec);
        body.put("spec", spec);
        if (pkg != null && !pkg.trim().isEmpty()) {
            body.put("packageName", pkg.trim());
        }
        if (site.has("betaProgramId")) {
            // The server keeps the stored link for a null and unlinks for a blank, so an explicit
            // null in the file is sent as the blank that unlinks.
            Object beta = site.get("betaProgramId");
            body.put("betaProgramId", JSONObject.NULL.equals(beta) ? "" : beta);
        }
        JSONObject found = find(base, token, slug);
        String id = found == null ? null : idOf(found, base);
        refuseLiveEdit(found, live, slug);
        StoreMetadata.HttpResult r = null;
        boolean created = false;
        if (id == null) {
            JSONObject create = new JSONObject(body.toString());
            create.put("slug", slug);
            if (uploads) {
                create.put("spec", LaunchpadUploads.without(spec));
            }
            r = http.httpJson("POST", base + API + "/sites", token, create.toString());
            if (r.code == 409) {
                // Two runs at once (the IDE and a terminal) both listed no site and both created it:
                // the loser's 409 says the slug is taken, by this developer. Found now, it is edited;
                // a slug another account holds is still not in the listing, and its 409 is the answer.
                JSONObject raced = find(base, token, slug);
                if (raced != null) {
                    refuseLiveEdit(raced, live, slug);
                    id = idOf(raced, base);
                    r = null;
                }
            }
            if (r != null) {
                id = savedId(answer(r, "create the site"), r, base);
                created = true;
                r = uploads ? null : r;
            }
        }
        if (r == null) {
            if (uploads) {
                body.put("spec", upload(base, token, id, file, spec));
            }
            r = http.httpJson("PUT", base + API + "/sites/" + enc(id), token, body.toString());
        }
        JSONObject saved = answer(r, "update the site");
        id = savedId(saved, r, base);
        log.info((created ? "Created " : "Updated ") + "/launch/" + slug
                + ("LIVE".equals(saved.optString("status")) ? ": the site is live, so the change is public now." : "."));
        if (live && !"LIVE".equals(saved.optString("status"))) {
            if ("DRAFT".equals(saved.optString("status")) && !saved.optString("previewUrl").isEmpty()) {
                // Printed before publishing: when going live is refused (an unconfirmed account, the
                // content screen), the build fails here, and the draft it saved must not be one
                // the developer has no link to.
                log.info("Draft preview: " + base + saved.optString("previewUrl"));
            }
            saved = answer(http.httpJson("POST", base + API + "/sites/" + enc(id) + "/status", token,
                    "{\"status\":\"LIVE\"}"), "publish the site");
            log.info("Published: the page is public now.");
        }
        String status = saved.optString("status");
        String url;
        if ("LIVE".equals(status)) {
            url = base + saved.optString("url");
            log.info("Live at " + url);
        } else if ("DRAFT".equals(status)) {
            url = base + saved.optString("previewUrl");
            // Not private: the preview key is the site's id, so anyone holding the link can open it.
            log.info("Draft preview (not listed or indexed; anyone with this link can open it): " + url);
        } else {
            // A closed site shows visitors no page, and its preview key opens only a draft, so there
            // is no link to print that works.
            url = base + saved.optString("url");
            log.warn("The site is " + status + ", so " + url + " shows no page. Publish again with"
                    + " -Dlive=true (-Plive=true for Gradle) to reopen it.");
        }
        return url;
    }

    /// An address for a title: lower-case ASCII letters, digits and single dashes.
    public static String slugOf(String title) {
        StringBuilder sb = new StringBuilder();
        for (char c : title.toCharArray()) {
            if (c >= 'A' && c <= 'Z') {
                sb.append((char) (c + 32));
            } else if (c >= 'a' && c <= 'z' || c >= '0' && c <= '9') {
                sb.append(c);
            } else if (sb.length() > 0 && sb.charAt(sb.length() - 1) != '-') {
                sb.append('-');
            }
        }
        String s = sb.toString();
        if (s.length() > 40) {
            s = s.substring(0, 40);
        }
        // The server's rule: no dash at either end.
        s = s.replaceAll("-+$", "");
        return s.length() < 3 ? "my-app" : s;
    }

    /// Folds ASCII letters only, independent of the default locale (unlike `toLowerCase()`).
    static String asciiLower(String s) {
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            sb.append(c >= 'A' && c <= 'Z' ? (char) (c + 32) : c);
        }
        return sb.toString();
    }

    private static void refuseLiveEdit(JSONObject found, boolean live, String slug) throws BuildException {
        if (found != null && !live && "LIVE".equals(found.optString("status"))) {
            throw new BuildException("/launch/" + slug + " is live, so saving this file would change the"
                    + " public page at once. Run again with -Dlive=true (-Plive=true for Gradle) to update it,"
                    + " or give the file another slug to try the change on a draft.");
        }
    }

    /// Sends the files the page names and answers the page with their ids. Sending a file the site
    /// already has costs the transfer and nothing else: the build cloud answers with the one it has.
    private JSONObject upload(final String base, final String token, String id, File file, JSONObject spec)
            throws BuildException {
        final String to = base + API + "/sites/" + enc(id) + "/media";
        return LaunchpadUploads.send(file, spec, new LaunchpadUploads.Sender() {
            @Override
            public String send(String kind, File f) throws BuildException {
                byte[] data;
                String name = f.getName();
                if ("prototype".equals(kind)) {
                    try {
                        data = Files.readAllBytes(f.toPath());
                    } catch (IOException e) {
                        throw new BuildException("Couldn't read " + f + ": " + e.getMessage(), e);
                    }
                    // Named by its folder; every one is an app.zip.
                    name = LaunchpadPrototype.APP.equals(name) ? f.getParentFile().getName() : name;
                } else {
                    data = LaunchpadPicture.read(f).bytes();
                }
                log.info("Uploading " + f + " (" + (data.length + 1023) / 1024 + " KB)");
                JSONObject saved = answer(http.httpUpload(to + "?kind=" + kind + "&name=" + enc(name), token, data),
                        "upload " + f);
                return idOf(saved, base);
            }
        });
    }

    private static String savedId(JSONObject saved, StoreMetadata.HttpResult r, String base) throws BuildException {
        String id = saved.optString("id", "");
        if (id.isEmpty()) {
            throw new BuildException("The build cloud saved the site but did not say which one it is"
                    + " (HTTP " + r.code + "); check that " + base + " is the Codename One build cloud.");
        }
        return id;
    }

    private static String idOf(JSONObject site, String base) throws BuildException {
        String id = site.optString("id", "");
        if (id.isEmpty()) {
            throw new BuildException("A launch site or upload in the answer has no id; check that " + base
                    + " is the Codename One build cloud.");
        }
        return id;
    }

    private JSONObject find(String base, String token, String slug) throws BuildException {
        JSONObject listing = answer(http.httpJson("GET", base + API + "/sites", token, null), "list launch sites");
        JSONArray sites = listing.optJSONArray("sites");
        if (sites == null) {
            // Read as "no sites", this would try to create one and report a misleading 409 for a slug
            // the developer already owns.
            throw new BuildException("The answer to listing launch sites has no site list; check that "
                    + base + " is the Codename One build cloud.");
        }
        for (int i = 0; i < sites.length(); i++) {
            JSONObject s = sites.optJSONObject(i);
            if (s == null) {
                throw new BuildException("The answer to listing launch sites is not a list of sites; check that "
                        + base + " is the Codename One build cloud.");
            }
            if (slug.equals(s.optString("slug"))) {
                return s;
            }
        }
        return null;
    }

    private static JSONObject answer(StoreMetadata.HttpResult r, String what) throws BuildException {
        JSONObject o;
        try {
            o = r.body == null || r.body.trim().isEmpty() ? new JSONObject() : new JSONObject(r.body);
        } catch (JSONException e) {
            if (r.code < 400) {
                // A success that is not JSON is some other server (a website, a proxy, a sign-in page a
                // redirect led to), never a save: reading it as an empty answer threw an unchecked
                // JSONException further on, past the goal's error handling.
                throw new BuildException("Couldn't " + what + ": HTTP " + r.code + " came back without"
                        + " the build cloud's JSON answer. Check -DbaseUrl (-PbaseUrl for Gradle).", e);
            }
            o = new JSONObject();
        }
        if (r.code >= 400) {
            String msg = o.optString("message", o.optString("error", ""));
            throw new BuildException("Couldn't " + what + " (HTTP " + r.code + ")"
                    + (msg.isEmpty() ? "" : ": " + msg));
        }
        return o;
    }

    private static String enc(String s) {
        try {
            return URLEncoder.encode(s, "UTF-8");
        } catch (java.io.UnsupportedEncodingException e) {
            throw new IllegalStateException(e);
        }
    }
}
