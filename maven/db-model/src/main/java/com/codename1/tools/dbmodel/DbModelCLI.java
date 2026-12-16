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
package com.codename1.tools.dbmodel;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintStream;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.sql.Connection;
import java.sql.Driver;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Properties;
import java.util.ServiceLoader;

/// The database studio's analyzer, from the command line.
///
/// ```
/// db-model analyze --classes target/classes [--classpath CP] [--project DIR]
///                  [--flavour client|server] [--dialects postgresql,mysql]
///                  [--url JDBC-URL --user U] [--driver-jar JAR]
///                  [--compare database|migrations|none] [--out FILE] [--fail-on error|warning|never]
/// db-model findings ...same options...     findings only, one JSON array
/// db-model serve ...same options...        one request per line on stdin, one JSON line back
/// db-model rules                           the rule catalog
/// ```
///
/// The password is read from `CN1_DB_PASSWORD`, never from the command line,
/// where every user of the machine can read it. `serve` answers `summary`,
/// `model`, `entities`, `entity NAME`, `tables`, `table NAME`,
/// `findings [CATEGORY|-] [SEVERITY|-] [SUBJECT-PREFIX]`, `query SQL`,
/// `explain SQL`, `rules` and `reload`. The exit status of `analyze` and
/// `findings` is 1 when a finding reaches `--fail-on` (default `error`), 2 for
/// a bad command line, 0 otherwise.
public final class DbModelCLI {
    private DbModelCLI() {
    }

    /// Parsed options; also what `reload` re-runs.
    static final class Options {
        File classes;
        List<String> classpath = new ArrayList<String>();
        File project;
        String flavour;
        String dialects;
        String url;
        String user;
        String password;
        String driverJar;
        String compare;
        File out;
        String failOn = "error";
        int maxRows = 200;
    }

    /// Exit status: 0 clean, 1 findings at or above `--fail-on`, 2 bad arguments,
    /// 3 the analysis itself failed (no database, bad credentials, unreadable classes),
    /// which the build tools must not report as findings.
    public static void main(String[] args) {
        int status;
        try {
            status = run(args, System.out, System.err);
        } catch (Exception e) {
            System.err.println("db-model: " + e);
            status = 3;
        }
        System.exit(status);
    }

    static int run(String[] args, PrintStream out, PrintStream err) throws Exception {
        if (args.length == 0) {
            err.println("usage: db-model analyze|findings|serve|rules [options]");
            return 2;
        }
        String command = args[0];
        if ("rules".equals(command)) {
            out.println(rulesJson());
            return 0;
        }
        Options o;
        try {
            o = parse(Arrays.copyOfRange(args, 1, args.length));
        } catch (IllegalArgumentException e) {
            err.println(e.getMessage());
            return 2;
        }
        if ("serve".equals(command)) {
            serve(o, new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8)), out);
            return 0;
        }
        if (!"analyze".equals(command) && !"findings".equals(command)) {
            err.println("unknown command: " + command);
            return 2;
        }
        DbModel model = analyze(o);
        String json = "analyze".equals(command) ? model.toJson() : model.findingsJson(null, null, null);
        if (o.out != null) {
            Files.write(o.out.toPath(), json.getBytes(StandardCharsets.UTF_8));
            out.println(model.summaryJson());
        } else {
            out.println(json);
        }
        if ("never".equals(o.failOn)) {
            return 0;
        }
        Finding.Severity floor = Finding.Severity.valueOf(o.failOn.toUpperCase(java.util.Locale.ROOT));
        return model.worst() != null && model.worst().compareTo(floor) <= 0 ? 1 : 0;
    }

    static Options parse(String[] args) {
        Options o = new Options();
        for (int i = 0; i < args.length; i++) {
            String a = args[i];
            if (i + 1 >= args.length) {
                throw new IllegalArgumentException("missing value for " + a);
            }
            String v = args[++i];
            switch (a) {
                case "--classes": o.classes = new File(v); break;
                case "--classpath":
                    for (String p : v.split(File.pathSeparator)) {
                        if (p.length() > 0) {
                            o.classpath.add(p);
                        }
                    }
                    break;
                case "--project": o.project = new File(v); break;
                case "--flavour": o.flavour = v; break;
                case "--dialects": o.dialects = v; break;
                case "--url":
                    if (hasPassword(v)) {
                        throw new IllegalArgumentException("--url must not carry a password; set CN1_DB_PASSWORD instead");
                    }
                    o.url = v;
                    break;
                case "--user": o.user = v; break;
                case "--driver-jar": o.driverJar = v; break;
                case "--compare": o.compare = v; break;
                case "--out": o.out = new File(v); break;
                case "--fail-on": o.failOn = v; break;
                case "--max-rows": o.maxRows = Integer.parseInt(v); break;
                default: throw new IllegalArgumentException("unknown option " + a);
            }
        }
        if (!Arrays.asList("error", "warning", "info", "never").contains(o.failOn)) {
            throw new IllegalArgumentException("--fail-on takes error, warning, info or never");
        }
        Engine.parse(o.dialects);
        o.password = System.getenv("CN1_DB_PASSWORD");
        if (o.classes != null && !o.classpath.contains(o.classes.getPath())) {
            o.classpath.add(0, o.classes.getPath());
        }
        return o;
    }

    static DbModel analyze(Options o) throws IOException, SQLException {
        ProjectReader project = ProjectReader.read(o.classes, o.classpath, o.project, o.flavour);
        List<Engine> engines = o.dialects != null ? Engine.parse(o.dialects) : targets(project, o.url);
        String compare = o.compare != null ? o.compare : o.url != null ? "database"
                : project.migrations.isEmpty() ? "none" : "migrations";
        List<String> problems = new ArrayList<String>();
        Schema actual = null;
        Engine actualEngine = null;
        if ("database".equals(compare)) {
            if (o.url == null) {
                throw new IllegalArgumentException("--compare database needs --url");
            }
            actualEngine = Engine.forUrl(o.url);
            try (Connection c = connect(o)) {
                actual = SchemaReader.read(c, actualEngine);
            }
        } else if ("migrations".equals(compare)) {
            actual = project.migrationSchema(problems);
            actualEngine = Engine.SQLITE;
        }
        return new DbModel(project, engines, actual, actualEngine, problems);
    }

    /// The engines a project targets when `--dialects` does not say: those its migration
    /// folders are written for and that of the database it connects to. A MySQL folder
    /// serves MariaDB too, as the backend reads it. With nothing to go by, every engine.
    static List<Engine> targets(ProjectReader project, String url) {
        java.util.Set<Engine> out = new java.util.LinkedHashSet<Engine>();
        for (com.codename1.maven.processors.MigrationScript m : project.migrations) {
            Engine e = m.getVendor() == null ? null : Engine.forKey(m.getVendor());
            if (e != null) {
                out.add(e);
            }
        }
        if (url != null) {
            out.add(Engine.forUrl(url));
        }
        if (out.contains(Engine.MYSQL) || out.contains(Engine.MARIADB)) {
            out.add(Engine.MYSQL);
            out.add(Engine.MARIADB);
        }
        if (out.isEmpty()) {
            return Engine.parse(null);
        }
        List<Engine> ordered = new ArrayList<Engine>();
        for (Engine e : Engine.values()) {
            if (out.contains(e)) {
                ordered.add(e);
            }
        }
        return ordered;
    }

    /// A read-only connection. The engine enforces it, which is what stops a SELECT of a
    /// function with side effects (nextval, GET_LOCK, lo_unlink) that no word list can
    /// see: SQLite opens the file read-only, the others put the session in read-only mode.
    static Connection connect(Options o) throws SQLException, IOException {
        Connection c = open(o);
        try {
            if (Engine.forUrl(o.url) != Engine.SQLITE) {
                c.setReadOnly(true);
            }
        } catch (SQLException e) {
            c.close();
            throw e;
        }
        return c;
    }

    private static Connection open(Options o) throws SQLException, IOException {
        Properties props = new Properties();
        if (Engine.forUrl(o.url) == Engine.SQLITE) {
            // sqlite-jdbc's SQLITE_OPEN_READONLY; setReadOnly after opening is refused.
            props.setProperty("open_mode", "1");
        }
        if (o.user != null) {
            props.setProperty("user", o.user);
        }
        if (o.password != null) {
            props.setProperty("password", o.password);
        }
        if (o.driverJar != null) {
            // DriverManager refuses a driver from a class loader it did not
            // load, so the driver is asked directly.
            URLClassLoader loader = new URLClassLoader(new URL[]{new File(o.driverJar).toURI().toURL()},
                    DbModelCLI.class.getClassLoader());
            for (Driver d : ServiceLoader.load(Driver.class, loader)) {
                if (d.acceptsURL(o.url)) {
                    Connection c = d.connect(o.url, props);
                    if (c != null) {
                        return c;
                    }
                }
            }
            throw new SQLException("No driver in " + o.driverJar + " accepts " + o.url);
        }
        return DriverManager.getConnection(o.url, props);
    }

    /// A `password=` parameter or `user:password@` in a JDBC URL. The URL lands on a
    /// command line and in the studio's binding file, so the password may come only
    /// from `CN1_DB_PASSWORD`.
    static boolean hasPassword(String url) {
        String u = url.replace(';', '&').replace('?', '&');
        for (String part : u.split("&")) {
            int eq = part.indexOf('=');
            if (eq > 0 && part.substring(0, eq).trim().equalsIgnoreCase("password")) {
                return true;
            }
        }
        int scheme = url.indexOf("//");
        if (scheme >= 0) {
            int end = url.indexOf('/', scheme + 2);
            String authority = url.substring(scheme + 2, end < 0 ? url.length() : end);
            int at = authority.lastIndexOf('@');
            return at > 0 && authority.substring(0, at).indexOf(':') >= 0;
        }
        // Oracle thin: jdbc:oracle:thin:user/password@host
        int at = url.indexOf('@');
        return url.regionMatches(true, 0, "jdbc:oracle:", 0, 12) && at > 0 && url.substring(0, at).indexOf('/') >= 0;
    }

    static String rulesJson() {
        StringBuilder sb = new StringBuilder();
        Json.Writer w = new Json.Writer(sb);
        w.beginArray();
        for (String[] r : Rules.CATALOG) {
            w.beginObject().name("rule").value(r[0]).name("severity").value(r[1]).name("title").value(r[2]).endObject();
        }
        w.endArray();
        return sb.toString();
    }

    // ------------------------------------------------------------- serve

    static void serve(Options o, BufferedReader in, PrintStream out) throws IOException {
        DbModel model = null;
        String line;
        while ((line = in.readLine()) != null) {
            line = line.trim();
            if (line.length() == 0) {
                continue;
            }
            try {
                if (model == null || line.equals("reload")) {
                    model = analyze(o);
                    if (line.equals("reload")) {
                        out.println(model.summaryJson());
                        out.flush();
                        continue;
                    }
                }
                out.println(answer(model, o, line));
            } catch (IOException | SQLException | RuntimeException e) {
                StringBuilder sb = new StringBuilder();
                new Json.Writer(sb).beginObject().name("error").value(String.valueOf(e.getMessage())).endObject();
                out.println(sb);
            }
            out.flush();
        }
    }

    static String answer(DbModel model, Options o, String line) throws IOException, SQLException {
        int space = line.indexOf(' ');
        String cmd = space < 0 ? line : line.substring(0, space);
        String arg = space < 0 ? "" : line.substring(space + 1).trim();
        switch (cmd) {
            case "summary": return model.summaryJson();
            case "model": return model.toJson();
            case "rules": return rulesJson();
            case "entity": return model.entityJson(arg);
            case "table": return model.tableJson(arg);
            case "entities": {
                StringBuilder sb = new StringBuilder();
                Json.Writer w = new Json.Writer(sb).beginArray();
                if (model.project.mapping != null) {
                    for (com.codename1.maven.processors.OrmMappingSnapshot.Entity e : model.project.mapping.getEntities()) {
                        w.beginObject().name("name").value(e.binaryName).name("table").value(e.tableName).endObject();
                    }
                }
                return sb.append(']').toString();
            }
            case "tables": {
                Schema s = model.actual != null ? model.actual : model.project.mapping == null ? null
                        : PlannedSchema.plan(model.project.mapping, model.engines.get(0));
                StringBuilder sb = new StringBuilder();
                Json.Writer w = new Json.Writer(sb).beginArray();
                if (s != null) {
                    for (Schema.Table t : s.tables()) {
                        w.value(t.name);
                    }
                }
                return sb.append(']').toString();
            }
            case "findings": {
                String[] p = arg.length() == 0 ? new String[0] : arg.split("\\s+", 3);
                return model.findingsJson(p.length > 0 && !"-".equals(p[0]) ? p[0] : null,
                        p.length > 1 && !"-".equals(p[1]) ? p[1] : null, p.length > 2 ? p[2] : null);
            }
            case "query":
            case "explain": {
                if (o.url == null) {
                    throw new IllegalArgumentException("no database: start with --url");
                }
                String sql = arg;
                if ("explain".equals(cmd)) {
                    Engine e = Engine.forUrl(o.url);
                    if (e == Engine.SQLITE) {
                        sql = "EXPLAIN QUERY PLAN " + arg;
                    } else if (e == Engine.POSTGRESQL || e == Engine.MYSQL || e == Engine.MARIADB) {
                        sql = "EXPLAIN " + arg;
                    } else {
                        throw new IllegalArgumentException("explain is supported on sqlite, postgresql, mysql and mariadb");
                    }
                }
                try (Connection c = connect(o)) {
                    return rowsJson(SchemaReader.query(c, sql, o.maxRows));
                }
            }
            default:
                throw new IllegalArgumentException("unknown request: " + cmd);
        }
    }

    private static String rowsJson(List<List<String>> rows) {
        StringBuilder sb = new StringBuilder();
        Json.Writer w = new Json.Writer(sb).beginArray();
        for (List<String> row : rows) {
            w.beginArray();
            for (String v : row) {
                w.value(v);
            }
            w.endArray();
        }
        return sb.append(']').toString();
    }
}
