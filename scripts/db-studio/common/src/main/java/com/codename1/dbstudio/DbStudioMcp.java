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
package com.codename1.dbstudio;

import com.codename1.ai.Tool;
import com.codename1.ai.ToolHandler;
import com.codename1.io.JSONParser;
import com.codename1.mcp.MCP;
import com.codename1.ui.Display;

import java.util.LinkedHashMap;
import java.util.Map;

/// The tools an assistant drives the studio with, over the app's built-in MCP server
/// (beside the portable `ui_*` tools, screenshots included).
///
/// `db_findings` is the validation entry point: after writing or changing entities, an
/// assistant compiles, calls it with `reload`, and gets the same sorted list of rule ids
/// that `mvn cn1:db-check` prints, byte for byte for the same input. The other tools
/// read the model, run read-only SQL, and put views on screen for the person watching.
final class DbStudioMcp {
    private static final String VIEWS = "summary (counts, findings per category and the entity by engine matrix), "
            + "mapping (entities beside the tables they map to, colored by their worst finding), er (target: "
            + "empty for every table, or a table to narrow to it and its neighbours), findings (target: empty, "
            + "a severity ERROR|WARNING|INFO, a category ORM|MAP|PERF|XDB, a rule id, or a subject prefix such "
            + "as entity:com.example.Customer), entity (target: the entity's class name), table (target: the "
            + "table name; its columns, keys, indexes and, with a database, its first rows), sql (target: a "
            + "read-only statement to run)";

    private final DbStudio app;
    private final ModelService service;

    DbStudioMcp(DbStudio app, ModelService service) {
        this.app = app;
        this.service = service;
    }

    void register() {
        MCP.addTool(new Tool("db_findings",
                "The deterministic findings about the project's ORM mapping and schema, sorted by severity, rule "
                        + "and subject: the same list mvn cn1:db-check prints. Each has rule (a stable id such as "
                        + "MAP-COLUMN-MISSING), severity (ERROR|WARNING|INFO), category (ORM|MAP|PERF|XDB), subject "
                        + "(entity:CLASS[.field], table:NAME[.column], query:REPO.method or build), message, hint and "
                        + "engines (empty when it applies everywhere). Filters are optional: category, minSeverity "
                        + "(ERROR shows errors only, WARNING errors and warnings), subject (a prefix). Set reload to "
                        + "true after recompiling, so the answer is about the classes as they are now.",
                "{\"type\":\"object\",\"properties\":{\"category\":{\"type\":\"string\"},\"minSeverity\":{\"type\":"
                        + "\"string\"},\"subject\":{\"type\":\"string\"},\"reload\":{\"type\":\"boolean\"}}}",
                new ToolHandler() {
                    @Override
                    public String invoke(String argumentsJson) throws Exception {
                        Map<String, Object> a = Data.parse(argumentsJson);
                        if (Data.b(a, "reload")) {
                            reloadAndRedraw();
                        }
                        String category = word(Data.s(a, "category"));
                        String severity = word(Data.s(a, "minSeverity"));
                        String subject = word(Data.s(a, "subject"));
                        return service.ask("findings " + (category == null ? "-" : category) + " "
                                + (severity == null ? "-" : severity) + (subject == null ? "" : " " + subject));
                    }
                }));
        MCP.addTool(new Tool("db_model",
                "Queries the database model without changing the screen. request is one of: summary; model (the "
                        + "whole model: entities with fields and relations, repository queries, the schema planned "
                        + "per engine, the compared schema, the entity by engine matrix and the findings); entities; "
                        + "entity CLASS; tables; table NAME; rules (the rule catalog with severities).",
                "{\"type\":\"object\",\"properties\":{\"request\":{\"type\":\"string\"}},\"required\":[\"request\"]}",
                new ToolHandler() {
                    @Override
                    public String invoke(String argumentsJson) throws Exception {
                        String req = Data.s(Data.parse(argumentsJson), "request", "summary").trim();
                        if (req.startsWith("reload")) {
                            return error("use db_reload, so the views follow");
                        }
                        if (req.startsWith("query") || req.startsWith("explain")) {
                            return error("use db_query or db_explain");
                        }
                        return service.ask(req);
                    }
                }));
        MCP.addTool(new Tool("db_query",
                "Runs one read-only statement (SELECT, WITH, VALUES, SHOW, PRAGMA without a value) on the connected "
                        + "database and answers the rows as arrays, the first one the column names, capped at the "
                        + "studio's row limit. Anything that writes is refused, and the statement runs in a "
                        + "transaction that is rolled back.",
                "{\"type\":\"object\",\"properties\":{\"sql\":{\"type\":\"string\"}},\"required\":[\"sql\"]}",
                new ToolHandler() {
                    @Override
                    public String invoke(String argumentsJson) throws Exception {
                        return sql("query", argumentsJson);
                    }
                }));
        MCP.addTool(new Tool("db_explain",
                "The engine's plan for one read-only statement: EXPLAIN QUERY PLAN on SQLite, EXPLAIN on "
                        + "PostgreSQL, MySQL and MariaDB. Use it to confirm a repository query uses an index.",
                "{\"type\":\"object\",\"properties\":{\"sql\":{\"type\":\"string\"}},\"required\":[\"sql\"]}",
                new ToolHandler() {
                    @Override
                    public String invoke(String argumentsJson) throws Exception {
                        return sql("explain", argumentsJson);
                    }
                }));
        MCP.addTool(new Tool("db_show",
                "Shows a view and answers the new state once it is on screen. view is one of: " + VIEWS
                        + ". note, when given, is shown above the view as an explanation for the person watching.",
                "{\"type\":\"object\",\"properties\":{\"view\":{\"type\":\"string\"},\"target\":{\"type\":\"string\"},"
                        + "\"note\":{\"type\":\"string\"}},\"required\":[\"view\"]}",
                new ToolHandler() {
                    @Override
                    public String invoke(String argumentsJson) throws Exception {
                        final Map<String, Object> a = Data.parse(argumentsJson);
                        final String view = Data.s(a, "view", "summary");
                        if (!known(view)) {
                            return error("no view " + view + "; views are " + VIEWS);
                        }
                        waitForModel();
                        onEdt(new Runnable() {
                            @Override
                            public void run() {
                                if (a.containsKey("note")) {
                                    app.annotate(Data.s(a, "note"));
                                }
                                app.build(view, Data.s(a, "target", ""));
                            }
                        });
                        return JSONParser.toJson(state());
                    }
                }));
        MCP.addTool(new Tool("db_annotate",
                "Shows note above the current view as an explanation for the person watching; an empty note "
                        + "clears it.",
                "{\"type\":\"object\",\"properties\":{\"note\":{\"type\":\"string\"}}}",
                new ToolHandler() {
                    @Override
                    public String invoke(String argumentsJson) throws Exception {
                        final String note = Data.s(Data.parse(argumentsJson), "note");
                        onEdt(new Runnable() {
                            @Override
                            public void run() {
                                app.annotate(note);
                            }
                        });
                        return JSONParser.toJson(state());
                    }
                }));
        MCP.addTool(new Tool("db_reload",
                "Analyses the project again (after the classes were recompiled or the database changed), redraws "
                        + "the current view and answers the new summary.",
                "{\"type\":\"object\",\"properties\":{}}",
                new ToolHandler() {
                    @Override
                    public String invoke(String argumentsJson) throws Exception {
                        reloadAndRedraw();
                        return service.ask("summary");
                    }
                }));
        MCP.addTool(new Tool("db_state",
                "What is on screen: view, target, the note shown, whether a database is connected and the "
                        + "counts of the summary.",
                "{\"type\":\"object\",\"properties\":{}}",
                new ToolHandler() {
                    @Override
                    public String invoke(String argumentsJson) throws Exception {
                        return JSONParser.toJson(state());
                    }
                }));
    }

    private String sql(String kind, String argumentsJson) {
        String statement = Data.s(Data.parse(argumentsJson), "sql", "").trim();
        if (statement.length() == 0) {
            return error("sql is required");
        }
        if (!service.hasDatabase()) {
            return error("no database is connected; start the studio with -Ddbstudio.url=JDBC-URL");
        }
        return service.ask(kind + " " + statement);
    }

    /// The MCP server answers on its own reader thread; reload waits for the EDT, so a
    /// handler that was somehow called on the EDT must not run it there.
    private void reloadAndRedraw() {
        if (Display.getInstance().isEdt()) {
            throw new IllegalStateException("db_reload cannot run on the EDT");
        }
        app.reload(true);
        onEdt(new Runnable() {
            @Override
            public void run() {
                app.build("loading".equals(app.getView()) ? "summary" : app.getView(), app.getTarget());
            }
        });
    }

    /// The first analysis runs as the window opens; a tool that arrives before it ends
    /// waits for it, up to a minute.
    private void waitForModel() throws InterruptedException {
        long deadline = System.currentTimeMillis() + 60000;
        while (System.currentTimeMillis() < deadline) {
            final boolean[] ready = new boolean[1];
            onEdt(new Runnable() {
                @Override
                public void run() {
                    ready[0] = app.getModel() != null || app.getLoadFailure() != null;
                }
            });
            if (ready[0]) {
                return;
            }
            Thread.sleep(100);
        }
    }

    private Map<String, Object> state() {
        final Map<String, Object> m = new LinkedHashMap<String, Object>();
        onEdt(new Runnable() {
            @Override
            public void run() {
                m.put("view", app.getView());
                m.put("target", app.getTarget());
                m.put("note", app.getNote());
                m.put("database", Boolean.valueOf(service.hasDatabase()));
                m.put("root", service.getRoot());
                Map<String, Object> s = Data.map(app.getModel(), "summary");
                if (s != null) {
                    m.put("summary", s);
                }
                if (app.getLoadFailure() != null) {
                    m.put("error", app.getLoadFailure());
                }
            }
        });
        return m;
    }

    private static boolean known(String view) {
        for (String v : DbStudio.VIEWS) {
            if (v.equals(view)) {
                return true;
            }
        }
        return "entity".equals(view) || "table".equals(view);
    }

    /// One word of the findings request; the line protocol splits on spaces.
    private static String word(String s) {
        if (s == null || s.trim().length() == 0) {
            return null;
        }
        String t = s.trim();
        int sp = t.indexOf(' ');
        return sp < 0 ? t : t.substring(0, sp);
    }

    private static String error(String message) {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("error", message);
        return JSONParser.toJson(m);
    }

    private static void onEdt(Runnable r) {
        Display d = Display.getInstance();
        if (d.isEdt()) {
            r.run();
        } else {
            d.callSeriallyAndWait(r);
        }
    }
}
