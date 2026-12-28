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
package com.codename1.appadvisor;

import com.codename1.ai.Tool;
import com.codename1.ai.ToolHandler;
import com.codename1.io.JSONParser;
import com.codename1.mcp.MCP;
import com.codename1.ui.CN;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/// The tools an assistant reads the review with, over the application's built-in MCP server.
///
/// Nothing here changes the project: an assistant edits the files itself, where the person sees
/// the difference, and calls `advisor_report` with `again` to check the result.
final class AdvisorMcp {
    private static final String WAIT = "The review has not finished";

    private final AppAdvisor app;

    AdvisorMcp(AppAdvisor app) {
        this.app = app;
    }

    void register() {
        MCP.addTool(new Tool("advisor_report",
                "The review of the application, the same for the same project. part is one of: checks (every rule, with id, "
                        + "outcome BLOCKER|WARNING|NOTE|NOT_CHECKED|PASS|NOT_APPLICABLE, where, message, advice, change for a finding: the path and line to edit "
                        + "with its text, or with there=false the line or file to add, suggestion: the lines removed and "
                        + "added, where ready=false means the developer has to finish it, and fix "
                        + "when a build hint solves it: with needsText the developer writes the text and value is only an "
                        + "example, else a null value removes the hint), permissions (what each platform asks for, with the classes that "
                        + "are the reason), hints (the build hints in effect), manual (what only the developer can "
                        + "confirm), or summary (the default). filter narrows checks to open, ACCEPTED, an outcome, a "
                        + "platform such as IOS or ANDROID, an area or a rule id. Rows with accepted count as no "
                        + "other outcome. Set again to true after compiling, so the answer is "
                        + "about the project as it is now.",
                "{\"type\":\"object\",\"properties\":{\"part\":{\"type\":\"string\"},\"filter\":{\"type\":\"string\"},"
                        + "\"again\":{\"type\":\"boolean\"}}}",
                new ToolHandler() {
                    @Override
                    public String invoke(String argumentsJson) throws Exception {
                        Map<String, Object> a = Data.parse(argumentsJson);
                        if (Data.b(a, "again")) {
                            app.review(true);
                            CN.callSeriallyAndWait(() -> app.show(app.getView(), app.getTarget()));
                        }
                        return JSONParser.toJson(part(ready(), Data.s(a, "part", "summary"), Data.s(a, "filter", "")));
                    }
                }));
        MCP.addTool(new Tool("advisor_show",
                "Shows a view to the person at the computer and answers what is on screen. view is overview, permissions "
                        + "(target: a platform), hints (target: open, or a hint), rules (target: as filter in "
                        + "advisor_report) or manual.",
                "{\"type\":\"object\",\"properties\":{\"view\":{\"type\":\"string\"},\"target\":{\"type\":\"string\"}},"
                        + "\"required\":[\"view\"]}",
                new ToolHandler() {
                    @Override
                    public String invoke(String argumentsJson) throws Exception {
                        Map<String, Object> a = Data.parse(argumentsJson);
                        String view = Data.s(a, "view", "overview");
                        boolean known = false;
                        for (String v : AppAdvisor.VIEWS) {
                            known |= v.equals(view);
                        }
                        if (!known) {
                            return JSONParser.toJson(Data.error("There is no view " + view));
                        }
                        Map<String, Object> report = ready();
                        String target = Data.s(a, "target", "");
                        String problem = Data.error(report) == null ? Views.unknown(report, view, target)
                                : Data.error(report);
                        if (problem != null) {
                            return JSONParser.toJson(Data.error(problem));
                        }
                        final boolean[] writing = new boolean[1];
                        CN.callSeriallyAndWait(() -> {
                            writing[0] = app.getFixView() != null && app.getFixView().isDirty();
                            if (!writing[0]) {
                                app.show(view, target);
                            }
                        });
                        if (writing[0]) {
                            return JSONParser.toJson(Data.error("The developer is editing a file, and has not saved it"));
                        }
                        Map<String, Object> m = new LinkedHashMap<String, Object>();
                        m.put("view", app.getView());
                        m.put("target", app.getTarget());
                        return JSONParser.toJson(m);
                    }
                }));
    }

    static Map<String, Object> part(Map<String, Object> report, String part, String filter) {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        if (Data.error(report) != null) {
            return report;
        }
        if ("summary".equals(part)) {
            for (String k : new String[] {"name", "package", "counts", "features", "targets"}) {
                m.put(k, report.get(k));
            }
        } else if ("checks".equals(part)) {
            String problem = Views.unknown(report, "rules", filter);
            if (problem != null) {
                return Data.error(problem);
            }
            List<Object> out = new ArrayList<Object>();
            for (Map<String, Object> c : Data.maps(report, "checks")) {
                if (Views.matches(c, filter)) {
                    out.add(c);
                }
            }
            m.put(part, out);
        } else if (report.containsKey(part)) {
            m.put(part, report.get(part));
        } else {
            return Data.error("There is no part " + part);
        }
        return m;
    }

    /// The first review runs as the window opens; a tool that comes before it ends waits for it.
    private Map<String, Object> ready() throws InterruptedException {
        long deadline = System.currentTimeMillis() + 120000;
        while (System.currentTimeMillis() < deadline) {
            final List<Map<String, Object>> found = new ArrayList<Map<String, Object>>();
            CN.callSeriallyAndWait(() -> {
                if (app.getReport() != null) {
                    found.add(app.getReport());
                } else if (app.getFailure() != null) {
                    found.add(Data.error(app.getFailure()));
                }
            });
            if (!found.isEmpty()) {
                return found.get(0);
            }
            Thread.sleep(100);
        }
        return Data.error(WAIT);
    }
}
