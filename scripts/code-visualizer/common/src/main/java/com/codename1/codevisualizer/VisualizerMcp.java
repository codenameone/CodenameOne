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
package com.codename1.codevisualizer;

import com.codename1.ai.Tool;
import com.codename1.ai.ToolHandler;
import com.codename1.io.JSONParser;
import com.codename1.io.Util;
import com.codename1.mcp.MCP;
import com.codename1.ui.Display;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/// The tools an assistant drives the visualizer with, over the app's built-in MCP server
/// (beside the portable `ui_*` tools, screenshots included).
///
/// The model tool answers from the code model directly, so an assistant can find what to
/// point at; the navigation tools put a view on screen, wait until it is drawn and answer
/// the new state; `visualizer_annotate` shows the assistant's explanation above the view.
final class VisualizerMcp {
    private static final long SHOW_TIMEOUT_MS = 30000;
    private static final String VIEWS = "summary (the branch in numbers and charts: volume per module and "
            + "commit, the highlights to look at first, commits and files), highlights (target: a 0-based index, "
            + "default 0; the methods whose steps, decisions, calls or callers changed most, one at a time with the "
            + "diagram that shows it, why it was picked, its commit and comment), graph (the change graph; target: a module to open, empty for the "
            + "whole branch), queue (the review queue of changed files, ranked), map (treemap of the "
            + "change), impact (who calls into the change), screens (target: a screen or change id of the last UI "
            + "comparison, empty for the one that changed most; its before and after pictures), file (target: path relative to the root; line and endLine "
            + "focus a range), method (target: method id or Type#name; shows its diff), flow (same target; its flow "
            + "chart), change (same target; its flow chart before and after the branch, removed steps red and added "
            + "steps green), members (target: a changed file; its added, changed and removed methods and the classes "
            + "that call them), calls (same target; its callers and callees), overview (treemap of the code base), package "
            + "(target: package name), type (target: qualified or simple class name), search (target: text)";

    private final CodeVisualizer app;
    private final ModelService service;
    private int shown;

    VisualizerMcp(CodeVisualizer app, ModelService service) {
        this.app = app;
        this.service = service;
    }

    void register() {
        MCP.getServer().setServerInfo("codename-one-code-visualizer", "8.0-SNAPSHOT");
        app.addPlaceListener(new Runnable() {
            @Override
            public void run() {
                shown++;
            }
        });
        MCP.addTool(new Tool("visualizer_model",
                "Queries the code model without changing the screen. request is one of: summary; packages "
                        + "[MODULE]; package NAME; type NAME|ID; method ID|Type#name; callgraph ID [DEPTH]; diff; "
                        + "search TEXT; flow LINE PATH; history [WEEKS]. Answers JSON: types and methods carry "
                        + "ids, paths relative to the root and 1-based lines; ch is A (added) or M (modified) "
                        + "on the branch; imp is the number of calls from a change. In a Codename One "
                        + "application also: ui screens (the last comparison cn1:ui-diff made of every screen with "
                        + "the base, approved, unstable and uncaptured ones included, whatever the window hides); ui "
                        + "screen NAME|CHANGE-ID (one screen: picture paths, component values, causes); ui verdict "
                        + "{\"verdict\":\"approved|rejected|comment\",\"target\":\"NAME|CHANGE-ID\",\"reason\":"
                        + "\"...\",\"by\":\"...\",\"look\":\"...\"} (records it in ui-review.jsonl, as an agent's; "
                        + "look is what ui screen answered for the screen, and with it the verdict is refused "
                        + "if the screens were compared again since and it is not the same now); ui parts "
                        + "{\"screen\":\"NAME\",\"variant\":\"phone-light\"} (every component before and after with "
                        + "its box, padding and margin in pixels, to check positions and distances). Run "
                        + "cn1:ui-diff itself to compare again.",
                "{\"type\":\"object\",\"properties\":{\"request\":{\"type\":\"string\"}},"
                        + "\"required\":[\"request\"]}",
                new ToolHandler() {
                    @Override
                    public String invoke(String argumentsJson) throws Exception {
                        // Trimmed as the session trims it, before and after its first word, so that
                        // one space more cannot pass the checks.
                        String req = Data.s(Data.parse(argumentsJson), "request", "summary").trim();
                        if (req.length() > 2 && req.startsWith("ui") && req.charAt(2) <= ' ') {
                            req = "ui " + req.substring(2).trim();
                        }
                        if (req.startsWith("reload")) {
                            return error("reload is not available here; relaunch with another base");
                        }
                        // Both change what every view shows; through here the toolbar would
                        // not know. visualizer_show's commit and the Approve buttons do it.
                        if (req.equals("commit") || req.startsWith("commit ") || req.startsWith("commit\t")
                                || req.startsWith("hide") || req.equals("ui follow") || req.startsWith("ui follow ")) {
                            return error("this request changes the views; use visualizer_show with commit");
                        }
                        // It builds the application twice: minutes no assistant's call waits for.
                        if (req.equals("ui run")) {
                            return error("run cn1:ui-diff (Gradle: cn1UiDiff) to compare again; ui screens reads "
                                    + "its result");
                        }
                        // Only the window's own buttons speak for the person in front of it. What was
                        // read here goes on and not the text: another parser can find a role in it that
                        // this one did not.
                        if (req.startsWith("ui verdict")) {
                            Map<String, Object> v = Data.parse(req.substring(10).trim());
                            if (!"agent".equals(Data.s(v, "role", "agent"))) {
                                return error("a verdict given here is recorded as an agent's; leave role out");
                            }
                            v.put("role", "agent");
                            req = "ui verdict " + JSONParser.toJson(v);
                        }
                        final String answer = service.ask(req);
                        if (req.startsWith("ui verdict")) {
                            onEdt(new Runnable() {
                                @Override
                                public void run() {
                                    if (app.current() != null && "screens".equals(app.current().kind)) {
                                        app.reloadView();
                                    }
                                }
                            });
                        }
                        return answer;
                    }
                }));
        MCP.addTool(new Tool("visualizer_show",
                "Shows a view and waits until it is on screen. view is one of: " + VIEWS + ". note, when "
                        + "given, is shown above the view as an explanation for the person watching. commit, when "
                        + "given (a sha prefix, \"uncommitted\" or \"all\"), narrows every view to that commit "
                        + "first, as the toolbar's commit picker does.",
                "{\"type\":\"object\",\"properties\":{\"view\":{\"type\":\"string\"},\"target\":{\"type\":"
                        + "\"string\"},\"line\":{\"type\":\"integer\"},\"endLine\":{\"type\":\"integer\"},"
                        + "\"title\":{\"type\":\"string\"},\"note\":{\"type\":\"string\"},\"commit\":{\"type\":"
                        + "\"string\"}},\"required\":[\"view\"]}",
                new ToolHandler() {
                    @Override
                    public String invoke(String argumentsJson) throws Exception {
                        final Map<String, Object> a = Data.parse(argumentsJson);
                        final String view = Data.s(a, "view", "graph");
                        String target = Data.s(a, "target", "");
                        if ("flow".equals(view) || "method".equals(view) || "calls".equals(view) || "change".equals(view)) {
                            target = methodId(target);
                            if (target == null) {
                                return error("no method " + Data.s(a, "target", ""));
                            }
                        }
                        final String resolved = target;
                        // The focus is asked for here, before the view, so the view drawn is
                        // the narrowed one and a commit that does not exist is an error.
                        String commit = Data.s(a, "commit");
                        final Map<String, Object> focus;
                        if (commit != null) {
                            String answer = service.ask("commit " + commit);
                            focus = Data.parse(answer);
                            if (Data.error(focus) != null) {
                                return answer;
                            }
                        } else {
                            focus = null;
                        }
                        return showAndWait(new Runnable() {
                            @Override
                            public void run() {
                                app.annotate(Data.s(a, "note"));
                                if (focus != null) {
                                    app.applyFocus(focus, false);
                                }
                                app.go(view, resolved, Data.s(a, "title"), Data.i(a, "line", 0),
                                        Data.i(a, "endLine", Data.i(a, "line", 0)));
                            }
                        });
                    }
                }));
        MCP.addTool(new Tool("visualizer_back", "Goes back one level of the drill-down and answers the state.",
                "{\"type\":\"object\",\"properties\":{}}", new ToolHandler() {
                    @Override
                    public String invoke(String argumentsJson) throws Exception {
                        return showAndWait(new Runnable() {
                            @Override
                            public void run() {
                                unchanged = !app.back();
                            }
                        });
                    }
                }));
        MCP.addTool(new Tool("visualizer_annotate",
                "Shows text above the current view (an explanation of what it shows), or clears it when text is "
                        + "empty.",
                "{\"type\":\"object\",\"properties\":{\"text\":{\"type\":\"string\"}}}", new ToolHandler() {
                    @Override
                    public String invoke(String argumentsJson) throws Exception {
                        final String text = Data.s(Data.parse(argumentsJson), "text");
                        onEdt(new Runnable() {
                            @Override
                            public void run() {
                                app.annotate(text);
                            }
                        });
                        return JSONParser.toJson(state());
                    }
                }));
        MCP.addTool(new Tool("visualizer_settings",
                "Changes how the window looks for the person watching: theme is dark or light, fontScale is the "
                        + "text size from 0.8 to 2 (1.25 by default). Answers the state.",
                "{\"type\":\"object\",\"properties\":{\"theme\":{\"type\":\"string\"},\"fontScale\":"
                        + "{\"type\":\"number\"}}}", new ToolHandler() {
                    @Override
                    public String invoke(String argumentsJson) throws Exception {
                        final Map<String, Object> a = Data.parse(argumentsJson);
                        return showAndWait(new Runnable() {
                            @Override
                            public void run() {
                                String theme = Data.s(a, "theme");
                                Object scale = a.get("fontScale");
                                if (scale instanceof Number) {
                                    Theme.setScale(((Number) scale).floatValue());
                                }
                                // One rebuild of the window, in the new theme and size.
                                app.setDark(theme == null ? Theme.isDark() : !"light".equals(theme));
                                // Before the first view there is nothing to redraw.
                                unchanged = app.current() == null;
                            }
                        });
                    }
                }));
        MCP.addTool(new Tool("visualizer_listen",
                "Waits for the person at the window to ask about something on screen and answers the "
                        + "question: {id, question, element, view, target, title} with asked true. element is what they pointed "
                        + "at: type node (a chart box: node id, label, text, the view it opens and its line), "
                        + "line (a line of code: line, oldLine, text), screen (a picture in the Screens view: "
                        + "screen, change, text), text, chart or view. Answers "
                        + "{\"question\": null} after timeoutSeconds (default 240, at most 600) with nothing "
                        + "asked; call it again to keep listening. Reply with visualizer_explain.",
                "{\"type\":\"object\",\"properties\":{\"timeoutSeconds\":{\"type\":\"integer\"}}}",
                new ToolHandler() {
                    @Override
                    public String invoke(String argumentsJson) throws Exception {
                        int seconds = Math.max(1, Math.min(600, Data.i(Data.parse(argumentsJson), "timeoutSeconds",
                                240)));
                        long deadline = System.currentTimeMillis() + seconds * 1000L;
                        final Object[] got = new Object[1];
                        while (true) {
                            onEdt(new Runnable() {
                                @Override
                                public void run() {
                                    got[0] = app.asker().take();
                                }
                            });
                            if (got[0] != null) {
                                Map<String, Object> q = new LinkedHashMap<String, Object>();
                                q.put("asked", Boolean.TRUE);
                                q.put("question", got[0]);
                                q.put("state", state());
                                return JSONParser.toJson(q);
                            }
                            if (System.currentTimeMillis() >= deadline) {
                                Map<String, Object> none = new LinkedHashMap<String, Object>();
                                none.put("asked", Boolean.FALSE);
                                return JSONParser.toJson(none);
                            }
                            Util.sleep(150);
                        }
                    }
                }));
        MCP.addTool(new Tool("visualizer_explain",
                "Explains in place, at the element a question pointed at: text in a callout beside it. "
                        + "steps (optional) is a walk through [{text, node, line}], each moving to and pulsing "
                        + "the chart box (node id) or line of code it names, paced by the person with Next and "
                        + "Back. diagram (optional) is a small chart of your own under the text: {nodes: [{id, "
                        + "label, style}], edges: [{from, to, label}]}, style one of plain, added, modified, "
                        + "removed, root. questionId is the question answered; anchor ({node} or {line}) "
                        + "places a callout without one. Show another view first with visualizer_show when "
                        + "the answer is about something elsewhere.",
                "{\"type\":\"object\",\"properties\":{\"questionId\":{\"type\":\"string\"},"
                        + "\"text\":{\"type\":\"string\"},\"steps\":{\"type\":\"array\"},"
                        + "\"diagram\":{\"type\":\"object\"},\"anchor\":{\"type\":\"object\"}},"
                        + "\"required\":[\"text\"]}",
                new ToolHandler() {
                    @Override
                    public String invoke(String argumentsJson) throws Exception {
                        final Map<String, Object> a = Data.parse(argumentsJson);
                        final String[] out = new String[1];
                        onEdt(new Runnable() {
                            @Override
                            public void run() {
                                out[0] = app.asker().explain(a);
                            }
                        });
                        Map<String, Object> s = state();
                        s.put("explained", out[0]);
                        return JSONParser.toJson(s);
                    }
                }));
        MCP.addTool(new Tool("visualizer_coach",
                "Points things out with coach marks: the window dims and each step lights one thing with "
                        + "a bubble of text, advanced by the person. steps: [{title, text, control | node | "
                        + "line}]. control is a toolbar control by name (Views, Commits, Approved changes, Ask "
                        + "about an element, Find, Take the tour, Back, Forward), node a chart box id from "
                        + "visualizer_state or a question's element, line a line of the code shown beside a "
                        + "chart. A step naming nothing on screen lights the whole view. Use it to walk the "
                        + "person through a chart; use visualizer_explain to answer a question in place.",
                "{\"type\":\"object\",\"properties\":{\"steps\":{\"type\":\"array\"}},"
                        + "\"required\":[\"steps\"]}",
                new ToolHandler() {
                    @Override
                    public String invoke(String argumentsJson) throws Exception {
                        final Map<String, Object> a = Data.parse(argumentsJson);
                        final int[] shown = new int[1];
                        onEdt(new Runnable() {
                            @Override
                            public void run() {
                                shown[0] = Tour.coach(app, Data.maps(a, "steps"));
                            }
                        });
                        Map<String, Object> s = state();
                        s.put("coached", Integer.valueOf(shown[0]));
                        return JSONParser.toJson(s);
                    }
                }));
        MCP.addTool(new Tool("visualizer_state",
                "Answers the view on screen, the breadcrumb trail, the note and the indexed root and base.",
                "{\"type\":\"object\",\"properties\":{}}", new ToolHandler() {
                    @Override
                    public String invoke(String argumentsJson) throws Exception {
                        return JSONParser.toJson(state());
                    }
                }));
    }

    /// A method id for a target that is an id or `Type#name`.
    private String methodId(String target) {
        String t = target.trim();
        String depth = "";
        int sp = t.indexOf(' ');
        if (sp > 0) {
            depth = t.substring(sp);
            t = t.substring(0, sp);
        }
        if (t.length() > 0 && Character.isDigit(t.charAt(0))) {
            return t + depth;
        }
        Map<String, Object> m = Data.map(Data.parse(service.ask("method " + t)), "method");
        return m == null ? null : Data.i(m, "id", -1) + depth;
    }

    /// Set on the EDT by a navigation passed to `showAndWait` that changed nothing.
    private boolean unchanged;

    private String showAndWait(final Runnable navigate) throws InterruptedException {
        final int[] before = new int[1];
        onEdt(new Runnable() {
            @Override
            public void run() {
                before[0] = shown;
                unchanged = false;
                navigate.run();
            }
        });
        // A navigation that had nothing to do (Back at the first view) draws nothing to wait for.
        final boolean[] idle = new boolean[1];
        onEdt(new Runnable() {
            @Override
            public void run() {
                idle[0] = unchanged;
            }
        });
        if (idle[0]) {
            return JSONParser.toJson(state());
        }
        long deadline = System.currentTimeMillis() + SHOW_TIMEOUT_MS;
        final int[] now = new int[1];
        while (System.currentTimeMillis() < deadline) {
            onEdt(new Runnable() {
                @Override
                public void run() {
                    now[0] = shown;
                }
            });
            if (now[0] != before[0]) {
                // One more EDT turn, so the layout and the fit that follow a show have run.
                onEdt(new Runnable() {
                    @Override
                    public void run() {
                        app.getCurrentCenter();
                    }
                });
                return JSONParser.toJson(state());
            }
            Util.sleep(50);
        }
        Map<String, Object> s = state();
        s.put("warning", "the view did not finish loading within " + SHOW_TIMEOUT_MS + " ms");
        return JSONParser.toJson(s);
    }

    private Map<String, Object> state() {
        final Map<String, Object> s = new LinkedHashMap<String, Object>();
        onEdt(new Runnable() {
            @Override
            public void run() {
                s.put("root", service.getRoot());
                s.put("base", service.getBase());
                Place p = app.current();
                if (p != null) {
                    s.put("view", p.kind);
                    s.put("target", p.arg);
                    s.put("title", p.title);
                    if (app.getFocusCommit() != null) {
                        s.put("commit", Data.s(app.getFocusCommit(), "sha", ""));
                    }
                    if (p.line > 0) {
                        s.put("line", Integer.valueOf(p.line));
                        s.put("endLine", Integer.valueOf(p.endLine));
                    }
                }
                List<String> trail = new ArrayList<String>();
                for (Place t : app.trail()) {
                    trail.add(t.title);
                }
                s.put("trail", trail);
                s.put("note", app.getNote());
                s.put("theme", Theme.isDark() ? "dark" : "light");
                s.put("fontScale", Double.valueOf(Theme.getScale()));
            }
        });
        return s;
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
