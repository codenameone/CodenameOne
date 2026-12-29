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
import java.io.DataOutputStream;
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
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;

/// Store listing metadata as code: the `cn1-metadata` folder of plain text files
/// and screenshots, scaffolded by [#scaffold] and sent to the Codename One build
/// cloud by [#push], which applies it to App Store Connect and Google Play when
/// the next build is submitted. Shared by the Maven `cn1:metadata-init` and
/// `cn1:metadata-push` goals and the Gradle `cn1MetadataInit` and
/// `cn1MetadataPush` tasks.
///
/// ```
///   cn1-metadata/
///     apple/
///       primary_locale.txt          (optional; default: the first locale)
///       primary_category.txt        (optional; ASC appCategories id)
///       secondary_category.txt      (optional)
///       en-US/
///         name.txt subtitle.txt description.txt keywords.txt
///         promotional_text.txt whats_new.txt
///         marketing_url.txt support_url.txt privacy_url.txt
///         screenshots/APP_IPHONE_67/1.png 2.png ...
///     google/
///       en-US/
///         name.txt subtitle.txt description.txt whats_new.txt support_url.txt
///         screenshots/phoneScreenshots/1.png ...
///         screenshots/featureGraphic/1.png
/// ```
///
/// For Apple a `screenshots/<dir>` name is an ASC `screenshotDisplayType`; for
/// Google it is a listing `imageType` (`phoneScreenshots`, `featureGraphic`).
/// An empty or missing field file is left out, so the store keeps its value.
public final class StoreMetadata {
    /// The default build cloud.
    public static final String DEFAULT_BASE_URL = "https://cloud.codenameone.com";

    /// The field files `scaffold` creates for Apple.
    public static final List<String> APPLE_FIELDS = Collections.unmodifiableList(Arrays.asList(
            "name.txt", "subtitle.txt", "description.txt", "keywords.txt",
            "promotional_text.txt", "whats_new.txt", "marketing_url.txt",
            "support_url.txt", "privacy_url.txt"));
    /// The field files `scaffold` creates for Google.
    public static final List<String> GOOGLE_FIELDS = Collections.unmodifiableList(Arrays.asList(
            "name.txt", "subtitle.txt", "description.txt", "whats_new.txt", "support_url.txt"));

    /// Text file name to descriptor field.
    private static final Map<String, String> FIELDS = new LinkedHashMap<String, String>();

    static {
        FIELDS.put("name.txt", "name");
        FIELDS.put("subtitle.txt", "subtitle");
        FIELDS.put("description.txt", "description");
        FIELDS.put("keywords.txt", "keywords");
        FIELDS.put("promotional_text.txt", "promotionalText");
        FIELDS.put("whats_new.txt", "whatsNew");
        FIELDS.put("release_notes.txt", "whatsNew");
        FIELDS.put("marketing_url.txt", "marketingUrl");
        FIELDS.put("support_url.txt", "supportUrl");
        FIELDS.put("privacy_url.txt", "privacyPolicyUrl");
    }

    /// Apple's age-rating content descriptors that every app must declare
    /// (App Store Connect `ageRatingDeclarations` attributes, both nullable
    /// booleans in API spec 4.6.1). Apple requires every app to answer them
    /// from 2027-01-12; Dating and Relationships forces an 18+ rating and
    /// Shared Location can change regional ratings. They are facts about what
    /// the app does, so there is deliberately no default: an unanswered key is
    /// not sent and App Store Connect keeps whatever its owner set there.
    public static final List<String> APPLE_AGE_RATING_KEYS = Collections.unmodifiableList(Arrays.asList(
            "sharedLocation", "datingAndRelationships"));

    /// The file under `apple/` holding [#APPLE_AGE_RATING_KEYS].
    public static final String APPLE_AGE_RATING_FILE = "age_rating.properties";

    private final Log log;

    /// A helper logging to `log`.
    public StoreMetadata(Log log) {
        this.log = log;
    }

    /// The stores a `store` option names: `apple`, `google` or `both`.
    ///
    /// @throws BuildException for anything else, rather than pushing to a store
    ///         the cloud does not know
    public static List<String> stores(String store) throws BuildException {
        String s = store == null || store.trim().isEmpty() ? "both" : asciiLower(store.trim());
        if ("both".equals(s)) {
            return Arrays.asList("apple", "google");
        }
        if ("apple".equals(s) || "google".equals(s)) {
            return Collections.singletonList(s);
        }
        throw new BuildException("Unknown store '" + store + "': use apple, google or both");
    }

    /// Creates what is missing of the folder layout for `locale` in each store;
    /// never overwrites a file, so it is safe to run again.
    public void scaffold(File dir, String store, String locale) throws BuildException {
        String loc = locale == null || locale.trim().isEmpty() ? "en-US" : locale.trim();
        try {
            mkdirs(dir);
            writeIfMissing(new File(dir, "README.txt"), readmeText());
            for (String s : stores(store)) {
                boolean apple = "apple".equals(s);
                if (apple) {
                    mkdirs(new File(dir, s));
                    writeIfMissing(new File(new File(dir, s), APPLE_AGE_RATING_FILE), ageRatingTemplate());
                }
                File localeDir = new File(new File(dir, s), loc);
                mkdirs(localeDir);
                for (String field : apple ? APPLE_FIELDS : GOOGLE_FIELDS) {
                    writeIfMissing(new File(localeDir, field), "");
                }
                File shots = new File(localeDir, "screenshots");
                List<String> types = apple ? Collections.singletonList("APP_IPHONE_67")
                        : Arrays.asList("phoneScreenshots", "featureGraphic");
                for (String type : types) {
                    File typeDir = new File(shots, type);
                    mkdirs(typeDir);
                    writeIfMissing(new File(typeDir, ".gitkeep"), "");
                }
            }
        } catch (IOException e) {
            throw new BuildException("Could not scaffold the metadata folder under " + dir + ": " + e.getMessage(), e);
        }
        log.info("Metadata scaffold ready under " + dir + " -- fill in the .txt files, then push it.");
    }

    /// Sends every store folder under `dir` that `store` names.
    ///
    /// @param token a bearer token; see [#resolveToken]
    public void push(String baseUrl, String token, String pkg, String store, File dir) throws BuildException {
        validate(pkg, store, dir);
        String base = baseUrl == null || baseUrl.trim().isEmpty() ? DEFAULT_BASE_URL : trimSlash(baseUrl.trim());
        boolean pushedAny = false;
        for (String s : stores(store)) {
            File storeDir = new File(dir, s);
            if (!storeDir.isDirectory()) {
                log.info("No " + s + "/ folder under " + dir + "; skipping " + s + ".");
                continue;
            }
            if ("apple".equals(s)) {
                warnUnansweredAgeRating(storeDir);
            }
            pushStore(base, token, pkg.trim(), s, storeDir);
            pushedAny = true;
        }
        if (!pushedAny) {
            log.warn("Nothing to push -- no apple/ or google/ folder under " + dir);
        }
    }

    /// Checks what [#push] needs that can be checked offline, so a mistake is
    /// reported before anyone is asked to sign in.
    public static void validate(String pkg, String store, File dir) throws BuildException {
        stores(store);
        if (pkg == null || pkg.trim().isEmpty()) {
            throw new BuildException("No package id. Set codename1.packageName in "
                    + "codenameone_settings.properties, or pass the package option.");
        }
        if (!dir.isDirectory()) {
            throw new BuildException("Metadata folder not found: " + dir + " (create it with metadata-init)");
        }
        if (stores(store).contains("apple")) {
            readAgeRating(new File(dir, "apple")); // a bad value fails before the sign-in
        }
    }

    /// The token to push with: `explicit`, else the cached Codename One sign-in,
    /// else a browser sign-in (the one the cloud build and the Certificate Wizard
    /// use).
    public String resolveToken(String explicit, String baseUrl) throws BuildException {
        String base = baseUrl == null || baseUrl.trim().isEmpty() ? DEFAULT_BASE_URL : baseUrl.trim();
        CodenameOneLogin.LoginResult r = new CodenameOneLogin(log).resolve(explicit, null, true, 180, base);
        if (r.token == null || r.token.isEmpty()) {
            throw new BuildException("No Codename One sign-in. Sign in when the browser opens, "
                    + "or pass a token (-Dtoken=... / -Ptoken=...).");
        }
        return r.token;
    }

    private void pushStore(String base, String jwt, String pkg, String store, File storeDir)
            throws BuildException {
        String descriptor = descriptor(storeDir);
        log.info("Pushing " + store + " metadata for " + pkg + " ...");
        String query = "?package=" + enc(pkg) + "&store=" + enc(store);
        HttpResult put = httpJson("PUT", base + "/appsec/7.0/metadata" + query, jwt, descriptor);
        if (put.code < 200 || put.code >= 300) {
            throw new BuildException("Metadata push failed (HTTP " + put.code + "): " + put.body);
        }
        List<Shot> shots = collectShots(storeDir);
        // Clear the previous staged set so a re-push is idempotent.
        HttpResult clear = httpJson("DELETE", base + "/appsec/7.0/metadata/screenshots" + query, jwt, null);
        if ((clear.code < 200 || clear.code >= 300) && clear.code != 404) {
            log.warn("Could not clear the previously staged screenshots (HTTP " + clear.code + "); "
                    + "the upload below replaces each one by its position.");
        }
        for (Shot shot : shots) {
            String url = base + "/appsec/7.0/metadata/screenshots" + query + "&locale=" + enc(shot.locale)
                    + "&displayType=" + enc(shot.displayType) + "&ordinal=" + shot.ordinal;
            HttpResult r = httpMultipart(url, jwt, shot.file);
            if (r.code < 200 || r.code >= 300) {
                throw new BuildException("Screenshot upload failed for " + shot.file + " (HTTP " + r.code + "): "
                        + r.body);
            }
            log.info("  uploaded " + shot.locale + "/" + shot.displayType + "/" + shot.file.getName());
        }
        log.info(store + " metadata pushed: " + shots.size() + " image(s).");
    }

    /// The AppMetadata JSON for one store folder.
    static String descriptor(File storeDir) throws BuildException {
        String primaryLocale = readOpt(new File(storeDir, "primary_locale.txt"));
        String primaryCategory = readOpt(new File(storeDir, "primary_category.txt"));
        String secondaryCategory = readOpt(new File(storeDir, "secondary_category.txt"));
        StringBuilder locales = new StringBuilder();
        String firstLocale = null;
        for (File localeDir : sortedDirs(storeDir)) {
            StringBuilder fields = new StringBuilder();
            for (Map.Entry<String, String> e : FIELDS.entrySet()) {
                String v = readOpt(new File(localeDir, e.getKey()));
                if (v != null) {
                    appendField(fields, e.getValue(), v);
                }
            }
            if (fields.length() == 0) {
                continue;
            }
            if (firstLocale == null) {
                firstLocale = localeDir.getName();
            }
            if (locales.length() > 0) {
                locales.append(',');
            }
            locales.append(jsonStr(localeDir.getName())).append(":{").append(fields).append('}');
        }
        if (primaryLocale == null) {
            primaryLocale = firstLocale != null ? firstLocale : "en-US";
        }
        StringBuilder json = new StringBuilder("{");
        appendField(json, "primaryLocale", primaryLocale);
        if (primaryCategory != null) {
            appendField(json, "primaryCategory", primaryCategory);
        }
        if (secondaryCategory != null) {
            appendField(json, "secondaryCategory", secondaryCategory);
        }
        String ageRating = ageRatingJson(storeDir);
        if (ageRating != null) {
            json.append(",\"ageRating\":").append(ageRating);
        }
        json.append(",\"locales\":{").append(locales).append("}}");
        return json.toString();
    }

    /// Reads `age_rating.properties` as the answers it holds: only `true` and
    /// `false` are accepted, and a key left out or blank is unanswered.
    static Map<String, Boolean> readAgeRating(File storeDir) throws BuildException {
        Map<String, Boolean> out = new LinkedHashMap<String, Boolean>();
        File f = new File(storeDir, APPLE_AGE_RATING_FILE);
        if (!f.isFile()) {
            return out;
        }
        Properties p = new Properties();
        try (InputStream in = Files.newInputStream(f.toPath())) {
            p.load(in);
        } catch (IOException e) {
            throw new BuildException("Could not read " + f + ": " + e.getMessage(), e);
        }
        for (String key : p.stringPropertyNames()) {
            if (!APPLE_AGE_RATING_KEYS.contains(key)) {
                throw new BuildException(f + ": unknown key '" + key + "'; expected one of "
                        + APPLE_AGE_RATING_KEYS);
            }
        }
        for (String key : APPLE_AGE_RATING_KEYS) {
            String v = p.getProperty(key, "").trim();
            if (v.isEmpty()) {
                continue;
            }
            if ("true".equalsIgnoreCase(v)) {
                out.put(key, Boolean.TRUE);
            } else if ("false".equalsIgnoreCase(v)) {
                out.put(key, Boolean.FALSE);
            } else {
                throw new BuildException(f + ": " + key + " must be true or false, not '" + v + "'");
            }
        }
        return out;
    }

    private static String ageRatingJson(File storeDir) throws BuildException {
        Map<String, Boolean> answers = readAgeRating(storeDir);
        if (answers.isEmpty()) {
            return null;
        }
        StringBuilder b = new StringBuilder("{");
        for (Map.Entry<String, Boolean> e : answers.entrySet()) {
            if (b.length() > 1) {
                b.append(',');
            }
            b.append(jsonStr(e.getKey())).append(':').append(e.getValue().booleanValue());
        }
        return b.append('}').toString();
    }

    private void warnUnansweredAgeRating(File storeDir) throws BuildException {
        Map<String, Boolean> answers = readAgeRating(storeDir);
        List<String> missing = new ArrayList<String>();
        for (String key : APPLE_AGE_RATING_KEYS) {
            if (!answers.containsKey(key)) {
                missing.add(key);
            }
        }
        if (!missing.isEmpty()) {
            log.warn("Apple age rating: " + missing + " not answered in apple/" + APPLE_AGE_RATING_FILE
                    + ". Apple requires every app to declare them (from 2027-01-12); answer them there"
                    + " or in App Store Connect before submitting.");
        }
    }

    /// The age rating file before anybody answered it.
    public static String ageRatingTemplate() {
        return "# Apple age-rating content descriptors. Every app must answer both before\n"
                + "# submitting (Apple requires them for all apps from 2027-01-12).\n"
                + "# Answer true or false from what the app really does; a blank value is not\n"
                + "# sent, and App Store Connect keeps the answer set there.\n"
                + "#\n"
                + "# Can users share their location with other users (live location, find a\n"
                + "# friend, meet-up maps)? May change the rating in some regions.\n"
                + "sharedLocation=\n"
                + "# Is dating, romantic or relationship matching a feature? Rated 18+.\n"
                + "datingAndRelationships=\n";
    }

    /// Every `screenshots/<type>/` (and `images/<type>/`) image, numbered names in
    /// number order; the ordinal is its position within its locale and type.
    static List<Shot> collectShots(File storeDir) {
        List<Shot> out = new ArrayList<Shot>();
        for (File localeDir : sortedDirs(storeDir)) {
            // One running ordinal per type, so screenshots/<t> and images/<t> never collide.
            Map<String, Integer> next = new LinkedHashMap<String, Integer>();
            for (String root : new String[] {"screenshots", "images"}) {
                for (File typeDir : sortedDirs(new File(localeDir, root))) {
                    File[] imgs = typeDir.listFiles((d, n) -> {
                        String l = asciiLower(n);
                        return l.endsWith(".png") || l.endsWith(".jpg") || l.endsWith(".jpeg");
                    });
                    if (imgs == null) {
                        continue;
                    }
                    Arrays.sort(imgs, StoreMetadata::compareNames);
                    String type = typeDir.getName();
                    int ordinal = next.containsKey(type) ? next.get(type) : 0;
                    for (File img : imgs) {
                        out.add(new Shot(localeDir.getName(), type, ordinal++, img));
                    }
                    next.put(type, ordinal);
                }
            }
        }
        return out;
    }

    /// Numbered names in number order (2.png before 10.png), then the rest by name.
    static int compareNames(File a, File b) {
        long na = leadingNumber(a.getName());
        long nb = leadingNumber(b.getName());
        if (na != nb) {
            return na < nb ? -1 : 1;
        }
        return a.getName().compareTo(b.getName());
    }

    private static long leadingNumber(String name) {
        int i = 0;
        while (i < name.length() && i < 18 && name.charAt(i) >= '0' && name.charAt(i) <= '9') {
            i++;
        }
        return i == 0 ? Long.MAX_VALUE : Long.parseLong(name.substring(0, i));
    }

    private static File[] sortedDirs(File dir) {
        File[] dirs = dir.listFiles(File::isDirectory);
        if (dirs == null) {
            return new File[0];
        }
        Arrays.sort(dirs);
        return dirs;
    }

    HttpResult httpJson(String method, String url, String jwt, String body) throws BuildException {
        try {
            HttpURLConnection con = (HttpURLConnection) new URL(url).openConnection();
            con.setRequestMethod(method);
            con.setConnectTimeout(20000);
            con.setReadTimeout(60000);
            con.setRequestProperty("Authorization", "Bearer " + jwt);
            if (body != null) {
                con.setDoOutput(true);
                con.setRequestProperty("Content-Type", "application/json");
                try (OutputStream os = con.getOutputStream()) {
                    os.write(body.getBytes(StandardCharsets.UTF_8));
                }
            }
            return read(con);
        } catch (IOException e) {
            throw new BuildException("HTTP " + method + " " + url + " failed: " + e.getMessage(), e);
        }
    }

    /// Posts a file as the request's whole body.
    HttpResult httpUpload(String url, String jwt, byte[] data) throws BuildException {
        try {
            HttpURLConnection con = (HttpURLConnection) new URL(url).openConnection();
            con.setRequestMethod("POST");
            con.setConnectTimeout(20000);
            con.setReadTimeout(300000);
            con.setDoOutput(true);
            con.setFixedLengthStreamingMode(data.length);
            con.setRequestProperty("Authorization", "Bearer " + jwt);
            con.setRequestProperty("Content-Type", "application/octet-stream");
            try (OutputStream os = con.getOutputStream()) {
                os.write(data);
            }
            return read(con);
        } catch (IOException e) {
            throw new BuildException("Upload to " + url + " failed: " + e.getMessage(), e);
        }
    }

    private HttpResult httpMultipart(String url, String jwt, File file) throws BuildException {
        String boundary = "----cn1meta" + Long.toHexString(System.nanoTime());
        String lower = asciiLower(file.getName());
        String type = lower.endsWith(".jpg") || lower.endsWith(".jpeg") ? "image/jpeg" : "image/png";
        try {
            HttpURLConnection con = (HttpURLConnection) new URL(url).openConnection();
            con.setRequestMethod("POST");
            con.setConnectTimeout(20000);
            con.setReadTimeout(120000);
            con.setDoOutput(true);
            con.setRequestProperty("Authorization", "Bearer " + jwt);
            con.setRequestProperty("Content-Type", "multipart/form-data; boundary=" + boundary);
            try (DataOutputStream out = new DataOutputStream(con.getOutputStream())) {
                out.write(("--" + boundary + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\""
                        + file.getName().replace("\"", "") + "\"\r\nContent-Type: " + type + "\r\n\r\n")
                        .getBytes(StandardCharsets.UTF_8));
                out.write(Files.readAllBytes(file.toPath()));
                out.write(("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
            }
            return read(con);
        } catch (IOException e) {
            throw new BuildException("Screenshot upload " + url + " failed: " + e.getMessage(), e);
        }
    }

    private static HttpResult read(HttpURLConnection con) throws IOException {
        int code = con.getResponseCode();
        String body = "";
        try (InputStream in = code >= 400 ? con.getErrorStream() : con.getInputStream()) {
            if (in != null) {
                ByteArrayOutputStream bos = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > -1) {
                    bos.write(buf, 0, n);
                }
                body = new String(bos.toByteArray(), StandardCharsets.UTF_8);
            }
        } finally {
            con.disconnect();
        }
        return new HttpResult(code, body);
    }

    private static String readOpt(File f) throws BuildException {
        if (!f.isFile()) {
            return null;
        }
        try {
            String s = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
            // Strip one trailing newline (editors add one); keep internal newlines.
            if (s.endsWith("\r\n")) {
                s = s.substring(0, s.length() - 2);
            } else if (s.endsWith("\n")) {
                s = s.substring(0, s.length() - 1);
            }
            return s.trim().isEmpty() ? null : s;
        } catch (IOException e) {
            throw new BuildException("Could not read " + f + ": " + e.getMessage(), e);
        }
    }

    private void mkdirs(File d) throws IOException {
        if (!d.isDirectory() && !d.mkdirs()) {
            throw new IOException("could not create " + d);
        }
    }

    private void writeIfMissing(File f, String content) throws IOException {
        if (f.exists()) {
            log.debug("exists, skipping " + f);
            return;
        }
        Files.write(f.toPath(), content.getBytes(StandardCharsets.UTF_8));
        log.info("  created " + f.getParentFile().getName() + "/" + f.getName());
    }

    private static String readmeText() {
        return "cn1-metadata -- store listing metadata as code.\n\n"
                + "Layout: <store>/<locale>/<field>.txt and <store>/<locale>/screenshots/<type>/*.png\n"
                + "  store  : apple | google\n"
                + "  locale : e.g. en-US, fr-FR (one folder per locale)\n"
                + "  fields : name, subtitle, description, keywords (apple), promotional_text (apple),\n"
                + "           whats_new, marketing_url, support_url, privacy_url\n"
                + "  screenshots type: Apple screenshotDisplayType (e.g. APP_IPHONE_67) /\n"
                + "                    Google imageType (e.g. phoneScreenshots, featureGraphic)\n\n"
                + "Agents: .agent-skills/codename-one/references/store-launch.md renders the images\n"
                + "(tools/PromoImage.java) and checks this folder (tools/ListingCopy.java).\n\n"
                + "Empty files are ignored (the store keeps its current value). Optional store-level\n"
                + "files: primary_locale.txt, primary_category.txt, secondary_category.txt (apple),\n"
                + "and apple/age_rating.properties (sharedLocation, datingAndRelationships: true or\n"
                + "false -- Apple's required age-rating declarations).\n"
                + "Push with: mvn cn1:metadata-push (Gradle: ./gradlew cn1MetadataPush). The next\n"
                + "submission of a build applies it to the store.\n";
    }

    static void appendField(StringBuilder sb, String field, String value) {
        if (sb.length() > 0 && sb.charAt(sb.length() - 1) != '{') {
            sb.append(',');
        }
        sb.append(jsonStr(field)).append(':').append(jsonStr(value));
    }

    static String jsonStr(String s) {
        StringBuilder b = new StringBuilder("\"");
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"':
                    b.append("\\\"");
                    break;
                case '\\':
                    b.append("\\\\");
                    break;
                case '\n':
                    b.append("\\n");
                    break;
                case '\r':
                    b.append("\\r");
                    break;
                case '\t':
                    b.append("\\t");
                    break;
                default:
                    if (c < 0x20) {
                        b.append(String.format("\\u%04x", (int) c));
                    } else {
                        b.append(c);
                    }
            }
        }
        return b.append('"').toString();
    }

    private static String enc(String s) {
        try {
            return URLEncoder.encode(s, "UTF-8");
        } catch (java.io.UnsupportedEncodingException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String trimSlash(String s) {
        return s.endsWith("/") ? s.substring(0, s.length() - 1) : s;
    }

    /// Locale independent: a store name and a file extension are ASCII by definition.
    static String asciiLower(String s) {
        StringBuilder b = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            b.append(c >= 'A' && c <= 'Z' ? (char) (c + 32) : c);
        }
        return b.toString();
    }

    /// One image to upload.
    static final class Shot {
        final String locale;
        final String displayType;
        final int ordinal;
        final File file;

        Shot(String locale, String displayType, int ordinal, File file) {
            this.locale = locale;
            this.displayType = displayType;
            this.ordinal = ordinal;
            this.file = file;
        }
    }

    static final class HttpResult {
        final int code;
        final String body;

        HttpResult(int code, String body) {
            this.code = code;
            this.body = body;
        }
    }
}
