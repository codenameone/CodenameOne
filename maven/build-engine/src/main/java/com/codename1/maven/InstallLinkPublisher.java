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
import com.codename1.builders.BuildRequest;
import java.io.File;
import java.io.IOException;
import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Properties;
import java.util.TreeSet;
import org.json.JSONArray;
import org.json.JSONObject;

/// Sends the project's `install.*` build hints to the app's install link,
/// `https://cn1.co/<slug>`: the page that detects a visitor's platform and
/// offers the store or download for it. A release build on the build cloud sends
/// the same hints; this is the way to change the page without one. The Maven goal
/// is `cn1:install-link`, the Gradle task `cn1InstallLink`.
public final class InstallLinkPublisher {
    /// The QR code's file name in the build directory.
    public static final String QR_FILE = "install-link.svg";

    public static final String NOT_CONFIGURED = "This project has no install.* build hints. Add the app's"
            + " store pages to codenameone_settings.properties, for example"
            + " codename1.arg.install.play=https://play.google.com/store/apps/details?id=<package>.";

    private static final String API = "/appsec/7.0/install-links/";
    private static final String ARG = "codename1.arg.";
    private static final String HINT = ARG + "install.";
    private static final String SLUG = HINT + "slug";

    private final Log log;
    private final StoreMetadata http;

    public InstallLinkPublisher(Log log) {
        this.log = log;
        this.http = new StoreMetadata(log);
    }

    /// Whether the project has any `install.*` hint. Without one there is nothing to send.
    public static boolean isConfigured(Properties settings) {
        for (String name : settings.stringPropertyNames()) {
            if (name.startsWith(HINT)) {
                return true;
            }
        }
        return false;
    }

    /// Replaces the link's settings with the project's and saves its QR code.
    ///
    /// @param base     the build cloud, from [LaunchpadPublisher#baseUrl]
    /// @param token    a Codename One bearer token
    /// @param settings the project's `codenameone_settings.properties`
    /// @param qrFile   where the QR code is written, as SVG
    /// @return the link
    public String publish(String base, String token, Properties settings, File qrFile) throws BuildException {
        String pkg = settings.getProperty("codename1.packageName", "").trim();
        if (pkg.isEmpty()) {
            throw new BuildException("codename1.packageName is not set in codenameone_settings.properties.");
        }
        JSONObject link = LaunchpadPublisher.answer(
                http.httpJson("PUT", base + API + enc(pkg), token, body(settings).toString()),
                "save the install link");
        String url = link.optString("url", "");
        String qr = link.optString("qrSvg", "");
        if (url.isEmpty() || qr.isEmpty()) {
            throw new BuildException("The answer to saving the install link has no address; check that "
                    + base + " is the Codename One build cloud.");
        }
        try {
            File dir = qrFile.getAbsoluteFile().getParentFile();
            Files.createDirectories(dir.toPath());
            Files.write(qrFile.toPath(), qr.getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new BuildException("Saved " + url + ", but couldn't write " + qrFile + ": " + e.getMessage(), e);
        }
        log.info("Install link: " + url);
        JSONArray targets = link.optJSONArray("targets");
        for (int i = 0; targets != null && i < targets.length(); i++) {
            JSONObject t = targets.getJSONObject(i);
            log.info("  " + t.optString("label") + ": " + t.optString("url"));
        }
        if (targets == null || targets.length() == 0) {
            log.warn("The page offers nothing yet. Set codename1.arg.install.play, install.appstore or"
                    + " another install.* build hint.");
        }
        if (link.has("suspendedReason")) {
            log.warn("The page is suspended: " + link.optString("suspendedReason"));
        }
        log.info("QR code: " + qrFile);
        return url;
    }

    private static JSONObject body(Properties settings) {
        // Read as a build reads them, which expands ${var.name}.
        BuildRequest hints = new BuildRequest();
        for (String name : settings.stringPropertyNames()) {
            if (name.startsWith(ARG)) {
                hints.putArgument(name.substring(ARG.length()), settings.getProperty(name));
            }
        }
        JSONObject targets = new JSONObject();
        boolean named = false;
        for (String name : new TreeSet<String>(settings.stringPropertyNames())) {
            if (!name.startsWith(HINT) || SLUG.equals(name)) {
                continue;
            }
            named = true;
            String value = hints.getArg(name.substring(ARG.length()), "").trim();
            if (!value.isEmpty()) {
                targets.put(name.substring(HINT.length()), value);
            }
        }
        JSONObject body = new JSONObject();
        body.put("name", settings.getProperty("codename1.displayName", ""));
        body.put("version", settings.getProperty("codename1.version", ""));
        body.put("slug", hints.getArg("install.slug", "").trim());
        if (named) {
            // Left out for a project that only names its link: the console may hold the addresses.
            body.put("targets", targets);
        }
        return body;
    }

    private static String enc(String s) {
        try {
            return URLEncoder.encode(s, "UTF-8");
        } catch (UnsupportedEncodingException e) {
            throw new IllegalStateException(e);
        }
    }
}
