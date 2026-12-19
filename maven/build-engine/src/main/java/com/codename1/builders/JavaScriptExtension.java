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

import org.json.JSONException;
import org.json.JSONObject;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Writes the companion browser extension of a JavaScript build: a Manifest V3 extension for
 * Chrome, Edge and Firefox that the web application drives through
 * {@code com.codename1.extension.BrowserExtension}.
 *
 * <p>The extension holds no application code. Its scripts are fixed resources of this module
 * ({@code javascript/extension/}); what differs between applications is the manifest, written
 * here from the {@code javascript.extension.*} build hints: which pages are the application's
 * own (where the bridge content script runs), which sites guides may visit, and the name,
 * version and icons. A guide or a surface is data the application sends at run time, so
 * changing one never needs a new extension.</p>
 *
 * <p>One package serves both browser families: {@code background.service_worker} is what
 * Chrome runs and {@code background.scripts} what Firefox runs, and each ignores the other.</p>
 */
final class JavaScriptExtension {
    static final String HINT = "javascript.extension";

    /** The fixed runtime, copied as is. */
    static final List<String> RUNTIME = Collections.unmodifiableList(Arrays.asList(
            "background.js", "bridge.js", "locator.js", "guide.js", "panel.html", "panel.js",
            "popup.html", "popup.js", "surface-render.js", "ui.css"));

    /** The runtime of an extension with Java of its own (an {@code ExtensionApplication}). */
    static final List<String> JAVA_RUNTIME = Collections.unmodifiableList(Arrays.asList(
            "ext-api.js", "ext-host.js", "ext-start.js", "page.js", "page-panel.html", "page-panel.js"));

    /**
     * The largest chunk, before minification, the translator writes for an extension. Mozilla's
     * add-on validator does not parse a script over 5 MB and fails the upload.
     */
    static final int CHUNK_BYTES = 3 * 1024 * 1024;

    // A host is DNS labels (or an IPv4 address); a space, a port or any other character a match
    // pattern does not allow there is a bad hint, reported here rather than by the browser.
    private static final Pattern MATCH_PATTERN =
            Pattern.compile("^(https?|\\*)://(\\*|\\*\\.[A-Za-z0-9-]+(?:\\.[A-Za-z0-9-]+)*"
                    + "|[A-Za-z0-9-]+(?:\\.[A-Za-z0-9-]+)*)(/.*)$");
    private static final Pattern GECKO_ID =
            Pattern.compile("^[a-zA-Z0-9._-]+@[a-zA-Z0-9._-]+$|^\\{[0-9a-fA-F-]{36}\\}$");
    private static final int[] ICON_SIZES = {16, 32, 48, 128};

    private JavaScriptExtension() {
    }

    /**
     * Whether to write the extension. {@code javascript.extension} decides when set; otherwise
     * the extension is written when the application uses {@code BrowserExtension} or names its
     * own pages ({@code @WebExtension(appUrls = ...)} or {@code javascript.extension.appUrls}),
     * since neither means anything without one.
     */
    static boolean isWanted(BuildRequest request, boolean apiReferenced) {
        if (isDisabled(request)) {
            return false;
        }
        String explicit = trim(request.getArg(HINT, null));
        if (explicit != null) {
            return "true".equalsIgnoreCase(explicit);
        }
        return apiReferenced || trim(request.getArg(HINT + ".appUrls", null)) != null;
    }

    /** Whether {@code javascript.extension=false} turns the extension off, whatever the code uses. */
    static boolean isDisabled(BuildRequest request) {
        return "false".equalsIgnoreCase(trim(request.getArg(HINT, null)));
    }


    /**
     * Writes the unpacked extension to {@code <buildDir>/<appName>-extension} and its zip beside
     * it.
     *
     * @return the zip
     */
    static File write(File buildDir, String appName, BuildRequest request) throws IOException {
        return write(buildDir, appName, request, new ExtensionUsage(), null);
    }

    /**
     * As {@link #write(File, String, BuildRequest)}, for an extension that may run Java of its
     * own: {@code bundle} is the translated {@code ExtensionApplication} (the JavaScript port's
     * dist directory), or null for a companion-only extension.
     */
    static File write(File buildDir, String appName, BuildRequest request, ExtensionUsage usage, File bundle)
            throws IOException {
        File dir = new File(buildDir, appName + "-extension");
        deleteTree(dir);
        Files.createDirectories(dir.toPath());
        for (String name : RUNTIME) {
            Files.write(new File(dir, name).toPath(), resource(name));
        }
        if (usage.applicationClass != null) {
            if (bundle == null || !new File(bundle, "translated_app.js").isFile()) {
                throw new IOException("The extension's translated application is missing");
            }
            for (String name : JAVA_RUNTIME) {
                Files.write(new File(dir, name).toPath(), resource(name));
            }
            ExtensionPages.write(bundle, new File(dir, "app"), usage);
            usage.translatedChunks.clear();
            usage.translatedChunks.addAll(ExtensionPages.translatedChunks(new File(dir, "app")));
            Files.write(new File(dir, "ext-context.js").toPath(),
                    "self.__cn1ExtContext = 'background';\n".getBytes(StandardCharsets.UTF_8));
            // The background loads the port from app/ but has no database: port.js loads SQLite
            // with a late importScripts, which an MV3 service worker refuses once it has
            // started, and the OPFS pool it opens needs a dedicated worker. Database therefore
            // reports itself unavailable there (the guide's Browser Extensions chapter says so);
            // the pages run the port in a dedicated worker under app/ and have it.
            StringBuilder sw = new StringBuilder("// Chrome's service worker; Firefox lists the same scripts in the manifest.\n"
                    + "importScripts(");
            List<String> scripts = backgroundScripts(usage);
            for (int i = 0; i < scripts.size(); i++) {
                sw.append(i == 0 ? "" : ", ").append('\'').append(scripts.get(i)).append('\'');
            }
            sw.append(");\n");
            Files.write(new File(dir, "sw.js").toPath(), sw.toString().getBytes(StandardCharsets.UTF_8));
        }
        writeIcons(dir, request.getIcon());
        Map<String, Object> manifest = manifest(request, usage);
        Files.write(new File(dir, "manifest.json").toPath(), json(manifest).getBytes(StandardCharsets.UTF_8));
        File zip = new File(buildDir, appName + "-extension.zip");
        zip(dir, zip);
        return zip;
    }

    /** The background scripts of an extension with Java, in load order. */
    static List<String> backgroundScripts(ExtensionUsage usage) {
        List<String> out = new ArrayList<String>(Arrays.asList("ext-context.js", "background.js", "ext-api.js",
                "ext-host.js", "app/parparvm_runtime.js", "app/port.js"));
        // The translation's leading chunks, then translated_app.js, which starts the main class.
        for (String chunk : usage.translatedChunks) {
            out.add("app/" + chunk);
        }
        out.add("app/translated_app.js");
        out.add("ext-start.js");
        return out;
    }

    static Map<String, Object> manifest(BuildRequest request) throws IOException {
        return manifest(request, new ExtensionUsage());
    }

    static Map<String, Object> manifest(BuildRequest request, ExtensionUsage usage) throws IOException {
        boolean java = usage.applicationClass != null;
        List<String> appUrls = patterns(request, HINT + ".appUrls", !java);
        // ``hosts`` is the general name; ``guideHosts`` predates it and means the same.
        List<String> guideHosts = patterns(request, HINT + ".hosts", false);
        for (String g : patterns(request, HINT + ".guideHosts", false)) {
            if (!guideHosts.contains(g)) {
                guideHosts.add(g);
            }
        }
        List<String> optionalHosts = patterns(request, HINT + ".optionalHosts", false);
        String name = trim(request.getArg(HINT + ".name", null));
        if (name == null) {
            name = trim(request.getDisplayName());
        }
        if (name == null) {
            name = "Codename One App";
        }
        if (name.length() > 75) {
            throw new IOException(HINT + ".name is " + name.length() + " characters; browsers allow 75");
        }
        String description = trim(request.getArg(HINT + ".description", null));
        if (description == null) {
            description = java ? name + "." : "Companion extension for " + name + ".";
        }
        if (description.length() > 132) {
            throw new IOException(HINT + ".description is " + description.length()
                    + " characters; the Chrome Web Store allows 132");
        }

        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("manifest_version", 3);
        m.put("name", name);
        m.put("version", version(request));
        m.put("description", description);
        if (!appUrls.isEmpty()) {
            m.put("homepage_url", startUrl(request, appUrls));
        }

        Map<String, Object> icons = new LinkedHashMap<String, Object>();
        for (int size : ICON_SIZES) {
            icons.put(String.valueOf(size), "icons/icon-" + size + ".png");
        }
        m.put("icons", icons);
        Map<String, Object> action = new LinkedHashMap<String, Object>();
        action.put("default_title", name);
        if (usage.pages.contains("popup")) {
            action.put("default_popup", "app/popup.html");
        } else if (!appUrls.isEmpty()) {
            // The companion popup, which shows the web application's surfaces and guides.
            action.put("default_popup", "popup.html");
        }
        action.put("default_icon", icons);
        m.put("action", action);
        if (usage.pages.contains("options")) {
            Map<String, Object> options = new LinkedHashMap<String, Object>();
            options.put("page", "app/options.html");
            options.put("open_in_tab", Boolean.TRUE);
            m.put("options_ui", options);
        }
        if (usage.pages.contains("sidepanel")) {
            m.put("side_panel", Collections.singletonMap("default_path", "app/sidepanel.html"));
            Map<String, Object> sidebar = new LinkedHashMap<String, Object>();
            sidebar.put("default_panel", "app/sidepanel.html");
            sidebar.put("default_title", name);
            m.put("sidebar_action", sidebar);
        }
        Map<String, Object> commands = commands(request);
        if (!commands.isEmpty()) {
            m.put("commands", commands);
        }

        Map<String, Object> background = new LinkedHashMap<String, Object>();
        if (java) {
            background.put("service_worker", "sw.js");
            background.put("scripts", backgroundScripts(usage));
        } else {
            background.put("service_worker", "background.js");
            background.put("scripts", Collections.singletonList("background.js"));
        }
        m.put("background", background);
        List<String> permissions = new ArrayList<String>();
        permissions.add("storage");
        permissions.addAll(usage.permissions);
        m.put("permissions", permissions);
        List<String> hosts = new ArrayList<String>(appUrls);
        for (String g : guideHosts) {
            if (!hosts.contains(g)) {
                hosts.add(g);
            }
        }
        m.put("host_permissions", hosts);
        if (!optionalHosts.isEmpty()) {
            m.put("optional_host_permissions", optionalHosts);
        }

        List<Object> scripts = new ArrayList<Object>();
        List<Object> resources = new ArrayList<Object>();
        if (!appUrls.isEmpty()) {
            Map<String, Object> bridge = new LinkedHashMap<String, Object>();
            bridge.put("matches", appUrls);
            bridge.put("js", Collections.singletonList("bridge.js"));
            bridge.put("run_at", "document_start");
            scripts.add(bridge);
        }
        // The guide runtime runs on the guide hosts of a companion extension, and of an extension
        // with Java only when that Java runs guides.
        if (!guideHosts.isEmpty() && (!java || usage.usesGuides || usage.usesBrowserExtension)) {
            Map<String, Object> guide = new LinkedHashMap<String, Object>();
            guide.put("matches", guideHosts);
            guide.put("js", Arrays.asList("locator.js", "guide.js"));
            guide.put("run_at", "document_idle");
            scripts.add(guide);
            Map<String, Object> war = new LinkedHashMap<String, Object>();
            war.put("resources", Collections.singletonList("panel.html"));
            war.put("matches", origins(guideHosts));
            // Chrome serves the panel at a per-session URL, so a site cannot frame its own copy.
            war.put("use_dynamic_url", Boolean.TRUE);
            resources.add(war);
        }
        if (java && usage.usesPage) {
            // Page.showPanel can target any tab the user invokes the extension on (activeTab),
            // so the panel page cannot be limited to the declared hosts.
            Map<String, Object> war = new LinkedHashMap<String, Object>();
            war.put("resources", Collections.singletonList("page-panel.html"));
            war.put("matches", Collections.singletonList("<all_urls>"));
            war.put("use_dynamic_url", Boolean.TRUE);
            resources.add(war);
        }
        if (!resources.isEmpty()) {
            m.put("web_accessible_resources", resources);
        }
        if (!scripts.isEmpty()) {
            m.put("content_scripts", scripts);
        }

        Map<String, Object> csp = new LinkedHashMap<String, Object>();
        // 'wasm-unsafe-eval' lets the pages compile the SQLite engine's WebAssembly (Database);
        // it permits no JavaScript eval, and both stores accept it in MV3.
        csp.put("extension_pages", "script-src 'self' 'wasm-unsafe-eval'; object-src 'self'; img-src 'self' data:");
        m.put("content_security_policy", csp);

        Map<String, Object> gecko = new LinkedHashMap<String, Object>();
        gecko.put("id", geckoId(request));
        // Host permissions an MV3 add-on asks for are granted at install from 128 on; before
        // that they waited for the user to grant them by hand and the content scripts never ran.
        gecko.put("strict_min_version", "128.0");
        // addons.mozilla.org requires the declaration of every new extension, including one
        // that collects nothing; Firefox before 140 ignores the key.
        gecko.put("data_collection_permissions", Collections.singletonMap("required", dataCollection(request)));
        m.put("browser_specific_settings", Collections.singletonMap("gecko", gecko));
        return m;
    }

    private static final Pattern COMMAND_KEY = Pattern.compile(
            "^(Ctrl|Alt|Command|MacCtrl)\\+(Shift\\+)?([A-Z0-9]|Comma|Period|Home|End|PageUp|PageDown|Space|Insert|Delete"
            + "|Up|Down|Left|Right|F[1-9]|F1[0-2])$");

    /**
     * Keyboard commands from {@code javascript.extension.commands}: {@code name:shortcut} pairs,
     * comma separated, such as {@code toggle:Ctrl+Shift+Y}. Browsers assign at most four.
     */
    static Map<String, Object> commands(BuildRequest request) throws IOException {
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        String raw = trim(request.getArg(HINT + ".commands", null));
        if (raw == null) {
            return out;
        }
        for (String part : raw.split(",")) {
            String p = part.trim();
            if (p.isEmpty()) {
                continue;
            }
            int colon = p.indexOf(':');
            String cmd = colon < 0 ? p : p.substring(0, colon).trim();
            String key = colon < 0 ? null : p.substring(colon + 1).trim();
            if (!cmd.matches("[A-Za-z0-9_.-]{1,40}") || cmd.startsWith("_")) {
                throw new IOException(HINT + ".commands has the invalid command name '" + cmd + "'");
            }
            Map<String, Object> c = new LinkedHashMap<String, Object>();
            if (key != null && !key.isEmpty()) {
                if (!COMMAND_KEY.matcher(key).matches()) {
                    throw new IOException(HINT + ".commands: '" + key + "' is not a shortcut browsers accept; use "
                            + "Ctrl, Alt, Command or MacCtrl, optionally Shift, and a letter, digit or named key");
                }
                // Command and MacCtrl exist only on macOS: under "default" other platforms refuse
                // to install, and a "mac" entry alone leaves them with no shortcut, which Chrome
                // also refuses. So the Mac gets the key as written and the default is Ctrl.
                Map<String, Object> keys = new LinkedHashMap<String, Object>();
                if (key.startsWith("Command+") || key.startsWith("MacCtrl+")) {
                    keys.put("default", "Ctrl" + key.substring(key.indexOf('+')));
                    keys.put("mac", key);
                } else {
                    keys.put("default", key);
                }
                c.put("suggested_key", keys);
            }
            c.put("description", cmd);
            out.put(cmd, c);
        }
        // The limit is on suggested shortcuts; a command without one is assigned by the user.
        int assigned = 0;
        for (Object c : out.values()) {
            if (c instanceof Map && ((Map<?, ?>) c).containsKey("suggested_key")) {
                assigned++;
            }
        }
        if (assigned > 4) {
            throw new IOException(HINT + ".commands suggests " + assigned + " shortcuts; browsers allow 4");
        }
        return out;
    }

    /** What Firefox accepts under {@code data_collection_permissions.required}. */
    private static final List<String> REQUIRED_DATA_CATEGORIES = Arrays.asList("none",
            "authenticationInfo", "bookmarksInfo", "browsingActivity", "financialAndPaymentInfo",
            "healthInfo", "locationInfo", "personalCommunications", "personallyIdentifyingInfo",
            "searchTerms", "websiteActivity", "websiteContent");

    static List<String> dataCollection(BuildRequest request) throws IOException {
        String raw = trim(request.getArg(HINT + ".dataCollection", null));
        List<String> out = new ArrayList<String>();
        for (String part : (raw == null ? "none" : raw).split(",", -1)) {
            String p = part.trim();
            if (!REQUIRED_DATA_CATEGORIES.contains(p)) {
                throw new IOException(HINT + ".dataCollection has '" + p + "', which Firefox does not take "
                        + "as required data; use one of " + REQUIRED_DATA_CATEGORIES);
            }
            if (!out.contains(p)) {
                out.add(p);
            }
        }
        if (out.size() > 1 && out.contains("none")) {
            throw new IOException(HINT + ".dataCollection cannot combine none with other categories");
        }
        return out;
    }

    /** A comma-separated list of match patterns. */
    static List<String> patterns(BuildRequest request, String hint, boolean required) throws IOException {
        String raw = trim(request.getArg(hint, null));
        List<String> out = new ArrayList<String>();
        if (raw == null) {
            if (required) {
                throw new IOException("The application uses the browser extension, which needs the address of "
                        + "the web application: add @WebExtension(appUrls = \"https://app.example.com/*\") to the "
                        + "main class (or the " + hint + " build hint), or set " + HINT + "=false to build "
                        + "without the extension");
            }
            return out;
        }
        for (String part : raw.split(",")) {
            String p = part.trim();
            if (p.isEmpty()) {
                continue;
            }
            if ("<all_urls>".equals(p) || p.startsWith("*://*/") || p.startsWith("https://*/")
                    || p.startsWith("http://*/")) {
                throw new IOException(hint + " names every site (" + p + "). List the sites the extension "
                        + "needs; store review rejects an extension that asks for all of them");
            }
            if (!MATCH_PATTERN.matcher(p).matches()) {
                throw new IOException(hint + " has an invalid match pattern '" + p + "'. Expected "
                        + "scheme://host/path such as https://app.example.com/* -- without a port, "
                        + "which a match pattern does not take: it matches every port");
            }
            // Browsers report hosts in lower case and the extension compares case-sensitively.
            int hostStart = p.indexOf("://") + 3;
            int hostEnd = p.indexOf('/', hostStart);
            p = p.substring(0, hostStart) + asciiLower(p.substring(hostStart, hostEnd)) + p.substring(hostEnd);
            if (!out.contains(p)) {
                out.add(p);
            }
        }
        if (required && out.isEmpty()) {
            throw new IOException(hint + " lists no match patterns");
        }
        return out;
    }

    /** Chrome takes one to four dot-separated integers up to 65535, and nothing else. */
    static String version(BuildRequest request) throws IOException {
        String explicit = trim(request.getArg(HINT + ".version", null));
        if (explicit != null) {
            if (!validVersion(explicit)) {
                throw new IOException(HINT + ".version '" + explicit + "' is not 1 to 4 dot-separated "
                        + "numbers up to 65535, not all zero");
            }
            return explicit;
        }
        String app = request.getVersion();
        Matcher m = Pattern.compile("^(\\d+(?:\\.\\d+){0,3})").matcher(app == null ? "" : app.trim());
        if (m.find()) {
            // Browsers reject leading zeros, so a date version such as 2024.10.01 is read as
            // 2024.10.1. A part past 65535 cannot be expressed; @WebExtension(version) can.
            String[] parts = m.group(1).split("\\.");
            StringBuilder sb = new StringBuilder();
            for (String p : parts) {
                String digits = p.replaceFirst("^0+(?=\\d)", "");
                if (digits.length() > 5 || Integer.parseInt(digits) > 65535) {
                    return "1.0";
                }
                sb.append(sb.length() == 0 ? "" : ".").append(digits);
            }
            return validVersion(sb.toString()) ? sb.toString() : "1.0";
        }
        return "1.0";
    }

    /** Web-accessible resources take an origin only: Chrome rejects any path but {@code /*}. */
    static List<String> origins(List<String> patterns) {
        List<String> out = new ArrayList<String>();
        for (String p : patterns) {
            String origin = p.substring(0, p.indexOf('/', p.indexOf("://") + 3)) + "/*";
            if (!out.contains(origin)) {
                out.add(origin);
            }
        }
        return out;
    }

    private static String asciiLower(String s) {
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            sb.append(c >= 'A' && c <= 'Z' ? (char) (c + 32) : c);
        }
        return sb.toString();
    }

    private static boolean validVersion(String v) {
        String[] parts = v.split("\\.", -1);
        if (parts.length < 1 || parts.length > 4) {
            return false;
        }
        boolean nonZero = false;
        for (String p : parts) {
            if (!p.matches("0|[1-9]\\d{0,4}") || Integer.parseInt(p) > 65535) {
                return false;
            }
            nonZero |= !"0".equals(p);
        }
        // The stores reject 0, 0.0 and every other all-zero version.
        return nonZero;
    }


    /**
     * The path with "." and ".." segments resolved, as a browser resolves them, including their
     * percent-encoded spellings ({@code %2e}), which {@code URI.normalize()} leaves alone.
     */
    static String removeDotSegments(String path) {
        List<String> out = new ArrayList<String>();
        String[] segs = path.split("/", -1);
        boolean trailing = false;
        for (int i = 1; i < segs.length; i++) {
            String d = segs[i].replace("%2e", ".").replace("%2E", ".");
            trailing = false;
            if (".".equals(d)) {
                trailing = true;
            } else if ("..".equals(d)) {
                if (!out.isEmpty()) {
                    out.remove(out.size() - 1);
                }
                trailing = true;
            } else {
                out.add(segs[i]);
            }
        }
        StringBuilder b = new StringBuilder();
        for (String seg : out) {
            b.append('/').append(seg);
        }
        if (trailing || b.length() == 0) {
            b.append('/');
        }
        return b.toString();
    }

    /**
     * Whether a browser would apply match pattern {@code pattern} to {@code url}: scheme
     * ({@code *} is http or https), host ({@code *.x} is x and its subdomains), any port, and
     * the path and query against the pattern's path glob.
     */
    static boolean urlMatches(String url, String pattern) {
        Matcher m = MATCH_PATTERN.matcher(pattern);
        if (!m.matches()) {
            return false;
        }
        java.net.URI u;
        try {
            u = new java.net.URI(url);
        } catch (java.net.URISyntaxException ex) {
            return false;
        }
        String scheme = u.getScheme();
        String host = u.getHost();
        if (scheme == null || host == null) {
            return false;
        }
        String ps = m.group(1);
        if ("*".equals(ps) ? !("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme))
                : !ps.equalsIgnoreCase(scheme)) {
            return false;
        }
        String ph = m.group(2);
        if (ph.startsWith("*.")) {
            String base = ph.substring(2);
            if (!host.equalsIgnoreCase(base) && !host.regionMatches(true, host.length() - base.length() - 1,
                    "." + base, 0, base.length() + 1)) {
                return false;
            }
        } else if (!"*".equals(ph) && !host.equalsIgnoreCase(ph)) {
            return false;
        }
        // Matched as the browser will open it: "/other/../app/" is "/app/".
        String path = removeDotSegments(u.getRawPath() == null || u.getRawPath().isEmpty() ? "/" : u.getRawPath());
        if (u.getRawQuery() != null) {
            path += "?" + u.getRawQuery();
        }
        StringBuilder re = new StringBuilder();
        String[] pieces = m.group(3).split("\\*", -1);
        for (int i = 0; i < pieces.length; i++) {
            if (i > 0) {
                re.append(".*");
            }
            if (!pieces[i].isEmpty()) {
                re.append(Pattern.quote(pieces[i]));
            }
        }
        return Pattern.compile(re.toString(), Pattern.DOTALL).matcher(path).matches();
    }

    /** Where the popup's Open button goes: the hint, else the first app pattern made concrete. */
    static String startUrl(BuildRequest request, List<String> appUrls) throws IOException {
        String explicit = trim(request.getArg(HINT + ".startUrl", null));
        if (explicit != null) {
            String host = null;
            String scheme = null;
            try {
                java.net.URI u = new java.net.URI(explicit);
                host = u.getHost();
                scheme = u.getScheme();
            } catch (java.net.URISyntaxException ex) {
                // reported below
            }
            if (host == null || host.isEmpty() || !("https".equals(scheme) || "http".equals(scheme))) {
                throw new IOException(HINT + ".startUrl must be a complete http(s) address, not " + explicit);
            }
            // The bridge runs only where appUrls match; an address outside them would open a page
            // the extension and the application cannot talk on.
            boolean paired = false;
            for (String pattern : appUrls) {
                paired |= urlMatches(explicit, pattern);
            }
            if (!paired) {
                throw new IOException(HINT + ".startUrl (" + explicit + ") is not matched by any of " + HINT
                        + ".appUrls " + appUrls + ", so the bridge would not run on the page it opens");
            }
            return explicit;
        }
        Matcher m = MATCH_PATTERN.matcher(appUrls.get(0));
        if (!m.matches() || "*".equals(m.group(1)) || m.group(2).contains("*")) {
            throw new IOException(HINT + ".startUrl is required: the first entry of " + HINT
                    + ".appUrls (" + appUrls.get(0) + ") has a wildcard scheme or host, so the address "
                    + "the popup opens the application at cannot be derived from it");
        }
        String path = m.group(3);
        int star = path.indexOf('*');
        if (star >= 0 && star < path.length() - 1) {
            // Cutting "/app/*/main" at the star gives "/app/", which the pattern itself rejects,
            // so the bridge would never run on the page the popup opens.
            throw new IOException(HINT + ".startUrl is required: the first entry of " + HINT
                    + ".appUrls (" + appUrls.get(0) + ") has a wildcard inside its path, so no address "
                    + "the popup could open is known to match it");
        }
        if (star >= 0) {
            path = path.substring(0, star);
        }
        return m.group(1) + "://" + m.group(2) + path;
    }

    static String geckoId(BuildRequest request) throws IOException {
        String id = trim(request.getArg(HINT + ".geckoId", null));
        if (id == null) {
            String pkg = trim(request.getPackageName());
            id = (pkg == null ? "app" : pkg) + "@extension";
        }
        if (!GECKO_ID.matcher(id).matches()) {
            throw new IOException(HINT + ".geckoId '" + id + "' is neither name@domain nor a {GUID}");
        }
        return id;
    }

    private static void writeIcons(File dir, byte[] iconBytes) throws IOException {
        BufferedImage icon = iconBytes == null ? null : ImageIO.read(new ByteArrayInputStream(iconBytes));
        if (icon == null && iconBytes != null) {
            throw new IOException("Invalid application icon");
        }
        File icons = new File(dir, "icons");
        Files.createDirectories(icons.toPath());
        for (int size : ICON_SIZES) {
            BufferedImage out = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
            Graphics2D g = out.createGraphics();
            try {
                if (icon == null) {
                    g.setColor(new Color(35, 103, 241));
                    g.fillRect(0, 0, size, size);
                } else {
                    g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
                    g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
                    g.drawImage(icon, 0, 0, size, size, null);
                }
            } finally {
                g.dispose();
            }
            ImageIO.write(out, "png", new File(icons, "icon-" + size + ".png"));
        }
    }

    private static byte[] resource(String name) throws IOException {
        try (InputStream in = JavaScriptExtension.class.getResourceAsStream("javascript/extension/" + name)) {
            if (in == null) {
                throw new IOException("Missing browser extension resource " + name);
            }
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int count;
            while ((count = in.read(buffer)) != -1) {
                bytes.write(buffer, 0, count);
            }
            return bytes.toByteArray();
        }
    }

    private static String json(Map<String, Object> value) throws IOException {
        try {
            return new JSONObject(value).toString(2) + "\n";
        } catch (JSONException invalid) {
            throw new IOException("Cannot encode the extension manifest", invalid);
        }
    }

    private static void zip(File dir, File zip) throws IOException {
        List<File> files = new ArrayList<File>();
        collect(dir, files);
        Collections.sort(files);
        try (OutputStream raw = new FileOutputStream(zip); ZipOutputStream out = new ZipOutputStream(raw)) {
            for (File f : files) {
                String entry = dir.toURI().relativize(f.toURI()).getPath();
                ZipEntry e = new ZipEntry(entry);
                // A fixed time keeps two builds of the same extension byte-identical.
                e.setTime(0L);
                out.putNextEntry(e);
                Files.copy(f.toPath(), out);
                out.closeEntry();
            }
        }
    }

    private static void collect(File dir, List<File> out) throws IOException {
        File[] children = dir.listFiles();
        if (children == null) {
            throw new IOException("Cannot list " + dir);
        }
        for (File c : children) {
            if (c.isDirectory()) {
                collect(c, out);
            } else {
                out.add(c);
            }
        }
    }

    private static void deleteTree(File f) throws IOException {
        if (!f.exists()) {
            return;
        }
        File[] children = f.listFiles();
        if (children != null) {
            for (File c : children) {
                deleteTree(c);
            }
        }
        Files.delete(f.toPath());
    }

    private static String trim(String s) {
        if (s == null) {
            return null;
        }
        String t = s.trim();
        return t.isEmpty() ? null : t.toLowerCase(Locale.ROOT).equals("null") ? null : t;
    }
}
