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
package com.codename1.maven;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UnsupportedEncodingException;
import java.net.URLDecoder;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;

/// The databases an application uses, found in its own configuration so DB Studio opens
/// connected to them rather than asking for a URL.
///
/// A server reads `cn1.datasource.url` and `cn1.tenancy.datasource.url` from
/// `application.properties` and each `application-<profile>.properties` beside it, in the
/// backend's URL form (`mysql://user:secret@host/db`), and `spring.datasource.url` with its
/// `username` and `password` in JDBC form. `${NAME:default}` resolves against the
/// environment first and the file's own keys second, as the backend resolves it; a
/// placeholder with no value and no default leaves that entry out. `CN1_DATASOURCE_URL`
/// and `DATABASE_URL` in the environment come first, because they win at run time.
///
/// A client application's database is the SQLite file the simulator keeps for it under
/// the user's home directory, one entry per file.
///
/// A password found here stays in memory: it is never written to a command line, a file
/// or a log, and `toString` leaves it out.
public final class DbDatasources {
    /// One database the application uses.
    public static final class Source {
        /// A stable, readable id: the profile and key, or the file name.
        public final String id;
        /// Where it was found, for the menu: "application.properties: cn1.datasource.url".
        private final String origin;
        /// The JDBC URL, without credentials.
        public final String jdbcUrl;
        private final String user;
        private final String password;
        /// Why it cannot be opened (an unsupported engine), or null.
        private final String unsupported;

        Source(String id, String origin, String jdbcUrl, String user, String password, String unsupported) {
            this.id = id;
            this.origin = origin;
            this.jdbcUrl = jdbcUrl;
            this.user = user;
            this.password = password;
            this.unsupported = unsupported;
        }

        /// Where it was found, for the menu.
        public String getOrigin() {
            return origin;
        }

        public String getUser() {
            return user;
        }

        public String getPassword() {
            return password;
        }

        /// Why it cannot be opened (an unsupported engine), or null.
        public String getUnsupported() {
            return unsupported;
        }

        @Override
        public String toString() {
            return id + " " + jdbcUrl;
        }
    }

    private static final String[] CN1_KEYS = {"cn1.datasource.url", "cn1.tenancy.datasource.url"};

    private DbDatasources() {
    }

    /// The databases of the module at `root`, in the order the app would prefer them.
    public static List<Source> discover(File root) {
        return discover(root, System.getenv());
    }

    static List<Source> discover(File root, Map<String, String> env) {
        Map<String, Source> out = new LinkedHashMap<String, Source>();
        for (String name : new String[]{"CN1_DATASOURCE_URL", "DATABASE_URL"}) {
            String v = env.get(name);
            if (v != null && v.trim().length() > 0) {
                add(out, fromBackendUrl("env:" + name, "environment: " + name, v.trim()));
            }
        }
        for (File dir : resourceDirs(root)) {
            File[] files = dir.listFiles();
            if (files == null) {
                continue;
            }
            Arrays.sort(files);
            List<File> ordered = new ArrayList<File>();
            for (File f : files) {
                String n = f.getName();
                if ("application.properties".equals(n)) {
                    ordered.add(0, f);
                } else if (n.startsWith("application-") && n.endsWith(".properties")) {
                    ordered.add(f);
                }
            }
            for (File f : ordered) {
                readProperties(out, f, env);
            }
        }
        for (File db : simulatorDatabases(root)) {
            add(out, new Source("sqlite:" + db.getName(), "simulator: " + db.getPath(),
                    "jdbc:sqlite:" + db.getAbsolutePath(), null, null, null));
        }
        return new ArrayList<Source>(out.values());
    }

    private static void add(Map<String, Source> out, Source s) {
        if (s == null) {
            return;
        }
        for (Source existing : out.values()) {
            if (existing.jdbcUrl.equals(s.jdbcUrl)) {
                return;
            }
        }
        out.put(s.id, s);
    }

    private static List<File> resourceDirs(File root) {
        List<File> out = new ArrayList<File>();
        for (String module : new String[]{".", "common", "server", "backend"}) {
            File d = new File(new File(root, module), "src/main/resources");
            if (d.isDirectory()) {
                out.add(d);
            }
        }
        return out;
    }

    private static void readProperties(Map<String, Source> out, File f, Map<String, String> env) {
        Properties p = new Properties();
        try (InputStream in = new FileInputStream(f)) {
            p.load(in);
        } catch (IOException unreadable) {
            return;
        }
        String profile = "application.properties".equals(f.getName()) ? ""
                : f.getName().substring("application-".length(), f.getName().length() - ".properties".length());
        String prefix = profile.length() == 0 ? "" : profile + ":";
        for (String key : CN1_KEYS) {
            String v = resolve(p.getProperty(key), p, env);
            if (v != null) {
                add(out, fromBackendUrl(prefix + key, f.getName() + ": " + key, v));
            }
        }
        String spring = resolve(p.getProperty("spring.datasource.url"), p, env);
        if (spring != null) {
            String user = resolve(p.getProperty("spring.datasource.username"), p, env);
            String password = resolve(p.getProperty("spring.datasource.password"), p, env);
            add(out, fromJdbc(prefix + "spring.datasource.url", f.getName() + ": spring.datasource.url",
                    spring, user, password));
        }
    }

    /// `${NAME}` and `${NAME:default}`, against the environment and then the file's keys.
    /// Null when a placeholder has neither a value nor a default.
    ///
    /// A default may hold placeholders of its own, `${A:${B:x}/y}`, as in Spring and in
    /// the backend's own `Config`.
    static String resolve(String value, Properties p, Map<String, String> env) {
        String s = value == null ? null : expand(value, p, env, 0);
        s = s == null ? null : s.trim();
        return s == null || s.length() == 0 ? null : s;
    }

    /// `value` with its placeholders replaced, or null when one has no value.
    private static String expand(String value, Properties p, Map<String, String> env, int depth) {
        if (depth > 16) {
            // A key that refers to itself; the backend refuses to start with one.
            return null;
        }
        StringBuilder b = new StringBuilder();
        int i = 0;
        while (i < value.length()) {
            int open = value.indexOf("${", i);
            int close = open < 0 ? -1 : closingBrace(value, open + 2);
            if (close < 0) {
                break;
            }
            b.append(value, i, open);
            String inner = value.substring(open + 2, close);
            int colon = fallbackColon(inner);
            // ${prefix.${name}}: the inner placeholder names part of the key.
            String name = expand(colon < 0 ? inner : inner.substring(0, colon), p, env, depth);
            if (name == null) {
                return null;
            }
            String v = env.get(name);
            if (v == null || v.length() == 0) {
                String configured = p.getProperty(name);
                v = configured == null ? null : expand(configured, p, env, depth + 1);
                if (configured != null && v == null) {
                    return null;
                }
            }
            if (v == null && colon >= 0) {
                v = expand(inner.substring(colon + 1), p, env, depth);
            }
            if (v == null) {
                return null;
            }
            b.append(v);
            i = close + 1;
        }
        return b.append(value, i, value.length()).toString();
    }

    /// The brace closing the placeholder whose text starts at `from`, or -1, by the
    /// rule of the backend's `Config`: plain braces pair up only in a default that
    /// starts as JSON does.
    private static int closingBrace(String value, int from) {
        int end = closingBrace(value, from, true);
        return end >= 0 ? end : closingBrace(value, from, false);
    }

    private static int closingBrace(String value, int from, boolean json) {
        int open = 0;
        boolean fallback = false;
        boolean pairs = false;
        // cn1-rule: BracketsByHand - a quote means nothing in a placeholder; Config reads these the same way at
        // run time
        for (int iter = from ; iter < value.length() ; iter++) {
            char c = value.charAt(iter);
            char next = iter + 1 < value.length() ? value.charAt(iter + 1) : 0;
            if (c == '$' && next == '{') {
                iter = json ? closingBrace(value, iter + 2) : closingBrace(value, iter + 2, false);
                if (iter < 0) {
                    return -1;
                }
            } else if (c == ':' && !fallback) {
                fallback = true;
                pairs = json && (next == '[' || value.startsWith("{\"", iter + 1)
                        || value.startsWith("{}", iter + 1));
            } else if (c == '{' && pairs) {
                open++;
            } else if (c == '}') {
                if (open == 0) {
                    return iter;
                }
                open--;
            }
        }
        return -1;
    }

    /// The colon between a name and its default, or -1: the first outside braces.
    private static int fallbackColon(String inner) {
        int nested = 0;
        // cn1-rule: BracketsByHand - a quote means nothing in a placeholder; Config reads these the same way at
        // run time
        for (int i = 0; i < inner.length(); i++) {
            char c = inner.charAt(i);
            if (c == ':' && nested == 0) {
                return i;
            }
            nested += c == '{' ? 1 : c == '}' ? -1 : 0;
        }
        return -1;
    }

    /// The backend's URL form to JDBC: `mysql://user:pw@host:3306/db?sslMode=...`.
    static Source fromBackendUrl(String id, String origin, String url) {
        if (url.regionMatches(true, 0, "jdbc:", 0, 5)) {
            return fromJdbc(id, origin, url, null, null);
        }
        int scheme = url.indexOf("://");
        if (scheme < 0) {
            // Anything that is not a recognised scheme is a SQLite path, as Database.open reads it.
            String path = url.regionMatches(true, 0, "sqlite:", 0, 7) ? url.substring(7) : url;
            return new Source(id, origin, "jdbc:sqlite:" + path, null, null, null);
        }
        String name = url.substring(0, scheme).toLowerCase(java.util.Locale.ROOT);
        String rest = url.substring(scheme + 3);
        String query = "";
        int q = rest.indexOf('?');
        if (q >= 0) {
            query = rest.substring(q + 1);
            rest = rest.substring(0, q);
        }
        String user = null;
        String password = null;
        int at = rest.lastIndexOf('@');
        if (at >= 0) {
            String credentials = rest.substring(0, at);
            rest = rest.substring(at + 1);
            int colon = credentials.indexOf(':');
            user = decode(colon < 0 ? credentials : credentials.substring(0, colon));
            password = colon < 0 ? null : decode(credentials.substring(colon + 1));
        }
        for (String part : query.split("&")) {
            int eq = part.indexOf('=');
            if (eq > 0) {
                String k = part.substring(0, eq);
                if ("user".equalsIgnoreCase(k)) {
                    user = decode(part.substring(eq + 1));
                } else if ("password".equalsIgnoreCase(k)) {
                    password = decode(part.substring(eq + 1));
                }
            }
        }
        int slash = rest.indexOf('/');
        String host = slash < 0 ? rest : rest.substring(0, slash);
        String db = slash < 0 ? "" : rest.substring(slash + 1);
        String jdbc;
        if ("mysql".equals(name)) {
            jdbc = "jdbc:mysql://" + host + "/" + db;
        } else if ("mariadb".equals(name)) {
            jdbc = "jdbc:mariadb://" + host + "/" + db;
        } else if ("postgres".equals(name) || "postgresql".equals(name)) {
            jdbc = "jdbc:postgresql://" + host + "/" + db;
        } else if ("sqlserver".equals(name) || "mssql".equals(name)) {
            jdbc = "jdbc:sqlserver://" + host + (db.length() == 0 ? "" : ";databaseName=" + db) + ";encrypt=false";
        } else if ("oracle".equals(name)) {
            jdbc = "jdbc:oracle:thin:@//" + host + "/" + db;
        } else {
            return new Source(id, origin, url, null, null, "DB Studio does not open " + name + " databases");
        }
        return new Source(id, origin, jdbc, user, password, null);
    }

    static Source fromJdbc(String id, String origin, String url, String user, String password) {
        String unsupported = DbStudioSupport.driverFor(url) == null && !url.startsWith("jdbc:sqlite:")
                ? "DB Studio does not open " + engineOf(url) + " databases" : null;
        return new Source(id, origin, url, user, password, unsupported);
    }

    private static String engineOf(String jdbc) {
        String[] parts = jdbc.split(":");
        return parts.length > 1 ? parts[1] : jdbc;
    }

    private static String decode(String s) {
        try {
            return URLDecoder.decode(s, "UTF-8");
        } catch (UnsupportedEncodingException | IllegalArgumentException e) {
            return s;
        }
    }

    /// The SQLite files the simulator keeps for a client app: `~/<main class>/database`.
    private static List<File> simulatorDatabases(File root) {
        File settings = new File(root, "codenameone_settings.properties");
        if (!settings.isFile()) {
            settings = new File(new File(root, "common"), "codenameone_settings.properties");
        }
        if (!settings.isFile()) {
            return Collections.emptyList();
        }
        Properties p = new Properties();
        try (InputStream in = new FileInputStream(settings)) {
            p.load(in);
        } catch (IOException unreadable) {
            return Collections.emptyList();
        }
        String pkg = p.getProperty("codename1.packageName");
        String main = p.getProperty("codename1.mainName");
        if (pkg == null || main == null) {
            return Collections.emptyList();
        }
        File dir = new File(new File(System.getProperty("user.home"), pkg + "." + main), "database");
        File[] files = dir.listFiles();
        List<File> out = new ArrayList<File>();
        if (files != null) {
            Arrays.sort(files);
            for (File f : files) {
                if (f.isFile() && !f.getName().endsWith("-journal") && !f.getName().endsWith("-wal")
                        && !f.getName().endsWith("-shm")) {
                    out.add(f);
                }
            }
        }
        return out;
    }
}
