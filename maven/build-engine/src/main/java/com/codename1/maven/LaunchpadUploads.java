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

import com.codename1.builders.BuildException;
import java.io.File;
import java.util.LinkedHashMap;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONObject;

/// The files a `site.json` names: prototypes and screenshots, on the page and in each version
/// compared with it. The build cloud knows an upload by its id, so publishing sends the files
/// and puts the ids in their place; the file in the project keeps the names.
///
/// - `"prototype": "orbit"` is `launchpad/prototypes/orbit/app.zip`, which
///   `cn1:launchpad-prototype` builds; `"prototype": "builds/demo.zip"` is that browser build
/// - `"screenshots": [{"image": "prototypes/orbit/shots/01-home.png", "caption": "Your week"}]`
///   names pictures
///
/// Paths are relative to `site.json`. An id, 32 hexadecimal digits, is an upload made in the
/// console and is sent as it is.
final class LaunchpadUploads {
    /// Sends one file and answers its id.
    interface Sender {
        String send(String kind, File file) throws BuildException;
    }

    private LaunchpadUploads() {
    }

    /// Fails when a file the page names is missing, before anything is sent.
    ///
    /// @return whether the page names any file
    static boolean check(File site, JSONObject spec) throws BuildException {
        final boolean[] any = new boolean[1];
        replace(site, new JSONObject(spec.toString()), new Sender() {
            @Override
            public String send(String kind, File file) {
                any[0] = true;
                return "";
            }
        });
        return any[0];
    }

    /// The page with every file sent, once each, and named by its id.
    static JSONObject send(File site, JSONObject spec, final Sender sender) throws BuildException {
        final Map<File, String> sent = new LinkedHashMap<File, String>();
        JSONObject out = new JSONObject(spec.toString());
        replace(site, out, new Sender() {
            @Override
            public String send(String kind, File file) throws BuildException {
                String id = sent.get(file);
                if (id == null) {
                    id = sender.send(kind, file);
                    sent.put(file, id);
                }
                return id;
            }
        });
        return out;
    }

    /// The page without its uploads: a new site exists before anything can be uploaded to it, and
    /// the build cloud refuses one that names a file it does not have.
    static JSONObject without(JSONObject spec) {
        JSONObject out = new JSONObject(spec.toString());
        out.remove("prototype");
        out.remove("screenshots");
        out.remove("variants");
        return out;
    }

    /// The key of the version that shows a prototype, "a" for the page itself; null for none.
    static String shows(JSONObject spec, String name) {
        if (name.equals(spec.optString("prototype"))) {
            return "a";
        }
        JSONArray variants = spec.optJSONArray("variants");
        for (int i = 0; variants != null && i < variants.length(); i++) {
            JSONObject v = variants.optJSONObject(i);
            if (v != null && name.equals(v.optString("prototype"))) {
                return v.optString("key");
            }
        }
        return null;
    }

    private static void replace(File site, JSONObject spec, Sender sender) throws BuildException {
        page(site, spec, sender);
        JSONArray variants = spec.optJSONArray("variants");
        for (int i = 0; variants != null && i < variants.length(); i++) {
            if (variants.optJSONObject(i) != null) {
                page(site, variants.getJSONObject(i), sender);
            }
        }
    }

    private static void page(File site, JSONObject page, Sender sender) throws BuildException {
        File dir = site.getAbsoluteFile().getParentFile();
        Object prototype = page.opt("prototype");
        if (prototype instanceof String && isFile((String) prototype)) {
            String p = ((String) prototype).trim();
            boolean named = !LaunchpadPublisher.asciiLower(p).endsWith(".zip");
            File f = named ? new File(dir, "prototypes/" + p + "/" + LaunchpadPrototype.APP) : file(dir, p);
            if (!f.isFile()) {
                throw new BuildException(site + " shows the prototype \"" + p + "\", and there is no " + f
                        + (named ? ". Build it with cn1:launchpad-prototype -Dcn1.prototype=" + p
                        + " (cn1LaunchpadPrototype -Pcn1.prototype=" + p + " for Gradle)." : "."));
            }
            page.put("prototype", sender.send("prototype", f));
        }
        Object shots = page.opt("screenshots");
        if (shots == null || JSONObject.NULL.equals(shots)) {
            return;
        }
        if (!(shots instanceof JSONArray)) {
            throw notShots(site);
        }
        for (int i = 0; i < ((JSONArray) shots).length(); i++) {
            JSONObject shot = ((JSONArray) shots).optJSONObject(i);
            if (shot == null || !(shot.opt("image") instanceof String)) {
                throw notShots(site);
            }
            String image = shot.getString("image");
            if (isFile(image)) {
                File f = file(dir, image.trim());
                if (!f.isFile() || !LaunchpadPicture.isPicture(f.getName())) {
                    throw new BuildException(site + " names the screenshot \"" + image + "\", and " + f
                            + (f.isFile() ? " is not a PNG, JPEG or WebP picture." : " is not there."));
                }
                shot.put("image", sender.send("image", f));
            }
        }
    }

    private static BuildException notShots(File site) {
        return new BuildException("\"screenshots\" in " + site + " is a list like"
                + " [{\"image\": \"screens/home.png\", \"caption\": \"Your week\"}].");
    }

    /// Not blank, which a version uses to show none, and not the id of an upload.
    private static boolean isFile(String s) {
        return !s.trim().isEmpty() && !s.trim().matches("[0-9a-f]{32}");
    }

    private static File file(File dir, String path) {
        File f = new File(path);
        return f.isAbsolute() ? f : new File(dir, path);
    }
}
