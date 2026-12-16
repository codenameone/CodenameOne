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

import com.codename1.maven.DbDatasources;

import java.io.IOException;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/// The `serve` protocol in process: one request in, one JSON document out. The
/// database studio's desktop side holds one of these. Not thread safe; the
/// caller serialises requests.
public final class DbModelSession {
    private final DbModelCLI.Options options;
    private DbModel model;
    /// The databases the application's configuration names, found once.
    private List<DbDatasources.Source> sources;
    /// The id of the one connected, "url" for a `--url` given on the command line, or null.
    private String connected;
    /// Why each source could not be opened, by id, for the connection menu.
    private final Map<String, String> failures = new LinkedHashMap<String, String>();
    /// The `--user` the studio was started with: the account for a configured database
    /// whose URL names none (`mysql://localhost/app`).
    private String defaultUser;

    private DbModelSession(DbModelCLI.Options options) {
        this.options = options;
    }

    /// Opens a session with the CLI's options (`--classes`, `--url`, ...).
    /// The project is analysed on the first request.
    public static DbModelSession open(String... args) {
        return new DbModelSession(DbModelCLI.parse(args));
    }

    /// Whether a database is connected, so `query` and `explain` can answer.
    public synchronized boolean hasDatabase() {
        return options.url != null;
    }

    /// Whether a request runs SQL (`query` or `explain`) rather than reading the model.
    /// Those are safe to answer while another thread analyses: each opens its own
    /// read-only connection, with a timeout, and touches nothing the session holds.
    public static boolean isStatement(String request) {
        String line = request.trim();
        return line.startsWith("query ") || line.startsWith("explain ");
    }

    public String ask(String request) {
        try {
            String line = request.trim();
            if (isStatement(line)) {
                // A console statement needs no model; it opens its own connection.
                return DbModelCLI.answer(null, snapshot(), line);
            }
            if ("datasources".equals(line)) {
                discover();
                return datasourcesJson();
            }
            if (line.startsWith("connect ")) {
                discover();
                connect(line.substring(8).trim());
                model = DbModelCLI.analyze(options);
                return datasourcesJson();
            }
            if (model == null) {
                discover();
                startConnection();
            }
            if (model == null || "reload".equals(line)) {
                model = DbModelCLI.analyze(options);
                if ("reload".equals(line)) {
                    return model.summaryJson();
                }
            }
            return DbModelCLI.answer(model, snapshot(), line);
        } catch (IOException | SQLException | RuntimeException e) {
            StringBuilder sb = new StringBuilder();
            new Json.Writer(sb).beginObject().name("error").value(String.valueOf(e.getMessage())).endObject();
            return sb.toString();
        }
    }

    /// The options as they are now, copied so a statement on another thread is not
    /// switched to another database halfway.
    private synchronized DbModelCLI.Options snapshot() {
        DbModelCLI.Options o = new DbModelCLI.Options();
        o.classes = options.classes;
        o.classpath = options.classpath;
        o.project = options.project;
        o.flavour = options.flavour;
        o.dialects = options.dialects;
        o.url = options.url;
        o.user = options.user;
        o.password = options.password;
        o.driverJar = options.driverJar;
        o.compare = options.compare;
        o.maxRows = options.maxRows;
        return o;
    }

    /// Connects to the application's database on the first request, unless a `--url`
    /// already names one.
    private synchronized void startConnection() {
        if (options.url == null) {
            autoConnect();
        } else if (connected == null) {
            connected = "url";
        }
    }

    private synchronized void discover() {
        if (sources == null) {
            defaultUser = options.user;
            sources = options.project == null ? new ArrayList<DbDatasources.Source>()
                    : DbDatasources.discover(options.project);
        }
    }

    /// Opens the first configured database that answers. A server's local database is
    /// often not running; that is a note in the menu, not a failure of the studio.
    private synchronized void autoConnect() {
        for (DbDatasources.Source s : sources) {
            if (s.getUnsupported() != null) {
                failures.put(s.id, s.getUnsupported());
                continue;
            }
            if (reachable(s)) {
                use(s);
                return;
            }
        }
    }

    private synchronized void connect(String id) {
        if ("none".equals(id)) {
            synchronized (this) {
                options.url = null;
                options.user = null;
                options.password = System.getenv("CN1_DB_PASSWORD");
                options.compare = null;
                connected = null;
            }
            return;
        }
        for (DbDatasources.Source s : sources) {
            if (s.id.equals(id)) {
                if (s.getUnsupported() != null) {
                    throw new IllegalArgumentException(s.getUnsupported());
                }
                if (!reachable(s)) {
                    throw new IllegalArgumentException("Could not connect to " + s.jdbcUrl + ": " + failures.get(s.id));
                }
                use(s);
                return;
            }
        }
        throw new IllegalArgumentException("No database " + id);
    }

    private synchronized void use(DbDatasources.Source s) {
        options.url = s.jdbcUrl;
        options.user = s.getUser() != null ? s.getUser() : defaultUser;
        // CN1_DB_PASSWORD overrides what the configuration says, as on the command line.
        String env = System.getenv("CN1_DB_PASSWORD");
        options.password = env != null ? env : s.getPassword();
        options.compare = "database";
        connected = s.id;
        failures.remove(s.id);
    }

    private synchronized boolean reachable(DbDatasources.Source s) {
        DbModelCLI.Options o = snapshot();
        o.url = s.jdbcUrl;
        o.user = s.getUser() != null ? s.getUser() : defaultUser;
        String env = System.getenv("CN1_DB_PASSWORD");
        o.password = env != null ? env : s.getPassword();
        int timeout = DriverManager.getLoginTimeout();
        DriverManager.setLoginTimeout(5);
        try (Connection c = DbModelCLI.connect(o)) {
            return c != null;
        } catch (SQLException | IOException | RuntimeException e) {
            failures.put(s.id, String.valueOf(e.getMessage()));
            return false;
        } finally {
            DriverManager.setLoginTimeout(timeout);
        }
    }

    /// The configured databases, which one is connected and why the others are not.
    /// Never a password.
    private synchronized String datasourcesJson() {
        StringBuilder sb = new StringBuilder();
        Json.Writer w = new Json.Writer(sb).beginObject().name("connected").value(connected)
                .name("url").value(options.url).name("sources").beginArray();
        for (DbDatasources.Source s : sources) {
            w.beginObject().name("id").value(s.id).name("origin").value(s.getOrigin()).name("url").value(s.jdbcUrl)
                    .name("user").value(s.getUser()).name("problem").value(s.getUnsupported() != null ? s.getUnsupported()
                    : failures.get(s.id)).endObject();
        }
        return sb.append("]}").toString();
    }
}
