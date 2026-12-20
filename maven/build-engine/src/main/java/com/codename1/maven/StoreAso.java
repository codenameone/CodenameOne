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
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/// App Store Optimization from the build tools: the engine behind `cn1:aso-track` /
/// `cn1:aso-report` and the Gradle twins `cn1AsoTrack` / `cn1AsoReport`.
///
/// The build cloud crawls public store search once a day for every keyword an app tracks, and
/// records its rank, the competitors it follows, their listings and the app's reviews. This class
/// adds keywords and competitors and reads the insights back; it signs in the way
/// [StoreMetadata] does, and calls the `/appsec/7.0/aso/{package}` routes, which take the app by
/// package. The app must be enrolled in analytics, and the plan sets the limits.
///
/// [#report] also writes the raw insights to a JSON file, which `tools/AsoAdvisor.java` in the
/// agent skill reads to propose changes to the `cn1-metadata` listing text.
public final class StoreAso {
    private final Log log;

    public StoreAso(Log log) {
        this.log = log;
    }

    /// Normalizes a store name the way the cloud does: `apple` or `google`.
    public static String store(String s) throws BuildException {
        String v = s == null ? "" : s.trim();
        if ("apple".equalsIgnoreCase(v) || "ios".equalsIgnoreCase(v) || "appstore".equalsIgnoreCase(v)) {
            return "apple";
        }
        if ("google".equalsIgnoreCase(v) || "android".equalsIgnoreCase(v) || "play".equalsIgnoreCase(v)) {
            return "google";
        }
        throw new BuildException("store must be apple or google, not \"" + s + "\"");
    }

    /// Splits a comma separated list, dropping blanks.
    public static List<String> list(String csv) {
        List<String> out = new ArrayList<String>();
        if (csv == null) {
            return out;
        }
        for (String s : csv.split(",")) {
            String t = s.trim();
            if (t.length() > 0) {
                out.add(t);
            }
        }
        return out;
    }

    /// Starts tracking `terms` and following `competitors` (App Store ids or Play package names)
    /// for `pkg` in one store and country, and logs the rank each term has today.
    public void track(String baseUrl, String token, String pkg, String store, String country,
            List<String> terms, List<String> competitors) throws BuildException {
        require(pkg);
        if (terms.isEmpty() && competitors.isEmpty()) {
            throw new BuildException("Nothing to track: pass -Dterms=a,b and/or -Dcompetitors=id1,id2");
        }
        String base = base(baseUrl) + "/appsec/7.0/aso/" + enc(pkg);
        String s = store(store);
        String c = country == null || country.trim().isEmpty() ? "us" : asciiLower(country.trim());
        if (!terms.isEmpty()) {
            JSONObject body = new JSONObject().put("store", s).put("country", c).put("terms", new JSONArray(terms));
            JSONObject r = object(call("POST", base + "/keywords", token, body.toString()));
            JSONArray added = r.optJSONArray("added");
            for (int i = 0; added != null && i < added.length(); i++) {
                JSONObject k = added.getJSONObject(i);
                log.info("Tracking \"" + k.optString("term") + "\" (" + s + "/" + c + "): "
                        + rank(k.opt("rank")) + ", difficulty " + k.optInt("difficulty") + "/100");
            }
        }
        for (String id : competitors) {
            JSONObject body = new JSONObject().put("store", s).put("country", c).put("storeId", id);
            JSONObject r = object(call("POST", base + "/competitors", token, body.toString()));
            log.info("Following " + r.optString("title", id) + " (" + id + ")");
        }
    }

    /// Reads the insights for the last `days` days (0 for the cloud's default), logs a summary and,
    /// when `out` is not null, writes the raw JSON there for `tools/AsoAdvisor.java`.
    public JSONObject report(String baseUrl, String token, String pkg, int days, File out) throws BuildException {
        require(pkg);
        String url = base(baseUrl) + "/appsec/7.0/aso/" + enc(pkg) + "/insights" + (days > 0 ? "?days=" + days : "");
        String body = call("GET", url, token, null);
        JSONObject insights = object(body);
        for (String line : summary(insights)) {
            log.info(line);
        }
        if (out != null) {
            try {
                File dir = out.getAbsoluteFile().getParentFile();
                if (dir != null && !dir.isDirectory() && !dir.mkdirs()) {
                    throw new BuildException("Could not create " + dir);
                }
                Files.write(out.toPath(), insights.toString(2).getBytes(StandardCharsets.UTF_8));
                log.info("Insights written to " + out + " (java tools/AsoAdvisor.java --insights " + out + ")");
            } catch (IOException e) {
                throw new BuildException("Could not write " + out + ": " + e.getMessage(), e);
            }
        }
        return insights;
    }

    /// The human readable report, one line per item. Package visible for the tests.
    static List<String> summary(JSONObject in) {
        List<String> out = new ArrayList<String>();
        out.add("ASO for " + in.optString("app") + ", last " + in.optInt("days") + " days, "
                + in.optInt("keywordCount") + " keyword(s) tracked");
        section(out, "Moved up", in.optJSONArray("movedUp"));
        section(out, "Moved down", in.optJSONArray("movedDown"));
        JSONArray opp = in.optJSONArray("opportunities");
        if (opp != null && opp.length() > 0) {
            out.add("Opportunities:");
            for (int i = 0; i < opp.length(); i++) {
                JSONObject o = opp.optJSONObject(i);
                if (o != null) {
                    out.add("  " + o.optString("term") + " (" + o.optString("store") + "/" + o.optString("country")
                            + "): " + o.optString("why"));
                }
            }
        }
        demand(out, "Demand rising", in.optJSONArray("demandRising"));
        demand(out, "Demand falling", in.optJSONArray("demandFalling"));
        JSONArray comp = in.optJSONArray("competitorChanges");
        if (comp != null && comp.length() > 0) {
            out.add("Competitor listing changes:");
            for (int i = 0; i < comp.length(); i++) {
                JSONObject o = comp.optJSONObject(i);
                if (o != null) {
                    out.add("  " + o.optString("listing") + ": " + o.optString("field") + " \"" + o.optString("from")
                            + "\" -> \"" + o.optString("to") + "\"");
                }
            }
        }
        JSONObject change = in.optJSONObject("listingChange");
        if (change != null && change.has("changedDay")) {
            out.add("Since the listing changed: mean rank " + change.opt("meanRankBefore") + " -> "
                    + change.opt("meanRankAfter") + (change.has("note") ? " (" + change.optString("note") + ")" : ""));
        }
        String upgrade = in.optString("upgrade", "");
        if (!upgrade.isEmpty()) {
            out.add(upgrade);
        }
        JSONObject reviews = in.optJSONObject("reviews");
        if (reviews != null) {
            out.add("Reviews: " + reviews.optInt("count") + " new, " + reviews.optInt("unanswered") + " unanswered");
        }
        return out;
    }

    /// Terms whose estimated popularity moved over the period, in popularity points of 100.
    private static void demand(List<String> out, String title, JSONArray rows) {
        if (rows == null || rows.length() == 0) {
            return;
        }
        out.add(title + " (estimated popularity, 0-100):");
        for (int i = 0; i < rows.length(); i++) {
            JSONObject o = rows.optJSONObject(i);
            if (o != null) {
                int change = o.optInt("demandChange");
                out.add("  " + o.optString("term") + " (" + o.optString("store") + "/" + o.optString("country") + "): "
                        + o.optInt("popularity") + " (" + (change > 0 ? "+" : "") + change + ")");
            }
        }
    }

    private static void section(List<String> out, String title, JSONArray rows) {
        if (rows == null || rows.length() == 0) {
            return;
        }
        out.add(title + ":");
        for (int i = 0; i < rows.length(); i++) {
            JSONObject o = rows.optJSONObject(i);
            if (o != null) {
                int change = o.optInt("change");
                out.add("  " + o.optString("term") + " (" + o.optString("store") + "/" + o.optString("country") + "): "
                        + rank(o.opt("rank")) + " (" + (change > 0 ? "up " + change : change < 0 ? "down " + (-change) : "unchanged") + ")");
            }
        }
    }

    private static String rank(Object r) {
        return r instanceof Number ? "#" + r : "not in the top results";
    }

    private static void require(String pkg) throws BuildException {
        if (pkg == null || pkg.trim().isEmpty()) {
            throw new BuildException("No package: set codename1.packageName or pass -Dpackage=...");
        }
    }

    private static String base(String baseUrl) {
        String b = baseUrl == null || baseUrl.trim().isEmpty() ? StoreMetadata.DEFAULT_BASE_URL : baseUrl.trim();
        return b.endsWith("/") ? b.substring(0, b.length() - 1) : b;
    }

    private static JSONObject object(String body) throws BuildException {
        try {
            return new JSONObject(body);
        } catch (JSONException e) {
            throw new BuildException("The build cloud answered something that is not JSON: " + body, e);
        }
    }

    /// The sign-in token is a bearer credential: it goes over HTTPS, or plain HTTP to this machine
    /// only (a local build cloud or a test fixture), never in clear text across a network.
    static void requireSecure(String url) throws BuildException {
        URL u;
        try {
            u = new URL(url);
        } catch (java.net.MalformedURLException e) {
            throw new BuildException("Not a URL: " + url, e);
        }
        String host = u.getHost();
        if (!"https".equalsIgnoreCase(u.getProtocol()) && !"localhost".equalsIgnoreCase(host)
                && !"127.0.0.1".equals(host) && !"[::1]".equals(host) && !"::1".equals(host)) {
            throw new BuildException("Refusing to send the sign-in token to " + u.getProtocol() + "://" + host
                    + ": use an https:// base URL.");
        }
    }

    private String call(String method, String url, String token, String body) throws BuildException {
        try {
            HttpURLConnection con = (HttpURLConnection) new URL(url).openConnection();
            con.setRequestMethod(method);
            con.setConnectTimeout(20000);
            // Adding a keyword reads the store's search results before it answers.
            con.setReadTimeout(120000);
            requireSecure(url);
            con.setRequestProperty("Authorization", "Bearer " + token);
            con.setRequestProperty("Accept", "application/json");
            if (body != null) {
                con.setDoOutput(true);
                con.setRequestProperty("Content-Type", "application/json");
                try (OutputStream os = con.getOutputStream()) {
                    os.write(body.getBytes(StandardCharsets.UTF_8));
                }
            }
            int code = con.getResponseCode();
            String text = read(code >= 400 ? con.getErrorStream() : con.getInputStream());
            if (code < 200 || code >= 300) {
                throw new BuildException(explain(code, text));
            }
            return text;
        } catch (IOException e) {
            throw new BuildException("HTTP " + method + " " + url + " failed: " + e.getMessage(), e);
        }
    }

    /// Store country codes are ASCII; folded by hand so a Turkish locale cannot change them.
    static String asciiLower(String s) {
        StringBuilder b = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            b.append(ch >= 'A' && ch <= 'Z' ? (char) (ch + 32) : ch);
        }
        return b.toString();
    }

    /// The cloud's own message, with the next step for the statuses a developer can fix.
    static String explain(int code, String text) {
        String msg = text == null || text.trim().isEmpty() ? "HTTP " + code : text.trim() + " (HTTP " + code + ")";
        switch (code) {
            case 401:
                return msg + ". The sign-in was refused: sign in again with the Codename One build client, or pass a token from the console with -Dtoken=...";
            case 402:
                return msg + ". That is a limit of your plan: untrack some in the console, or see "
                        + "https://www.codenameone.com/pricing/ for the plans.";
            case 403:
                return msg + ". Search rank tracking is not on your plan; see https://www.codenameone.com/pricing/.";
            case 404:
                return msg + ". Enroll the app in analytics in the console first (Analytics > Add app).";
            default:
                return msg;
        }
    }

    private static String read(InputStream in) throws IOException {
        if (in == null) {
            return "";
        }
        try (InputStream i = in) {
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] b = new byte[8192];
            int n;
            while ((n = i.read(b)) > 0) {
                bo.write(b, 0, n);
            }
            return new String(bo.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    private static String enc(String s) {
        try {
            return URLEncoder.encode(s.trim(), "UTF-8");
        } catch (java.io.UnsupportedEncodingException e) {
            throw new IllegalStateException(e);
        }
    }
}
