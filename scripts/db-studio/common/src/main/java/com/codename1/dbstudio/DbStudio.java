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

import com.codename1.components.SpanLabel;
import com.codename1.io.Log;
import com.codename1.system.Lifecycle;
import com.codename1.io.Preferences;
import com.codename1.ui.Button;
import com.codename1.ui.Command;
import com.codename1.ui.Font;
import com.codename1.ui.plaf.Style;
import com.codename1.ui.CN;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Display;
import com.codename1.ui.Form;
import com.codename1.ui.Label;
import com.codename1.ui.TextArea;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/// Codename One DB Studio: the project's ORM mapping, the schema it plans per engine and
/// the live or migrated schema it is compared with, as diagrams, charts and a list of
/// deterministic findings, plus a read-only SQL console.
///
/// Every view is built from one `model` answer, asked off the EDT. An assistant drives
/// the same views over MCP (`DbStudioMcp`); each navigation bumps `shown` so a tool can
/// wait until what it asked for is on screen.
public class DbStudio extends Lifecycle {
    /// The views, in the sidebar's order.
    static final String[] VIEWS = {"summary", "mapping", "er", "findings", "sql"};
    private static final String[] VIEW_TITLES = {"Summary", "ORM mapping", "Schema diagram", "Findings", "SQL console"};

    private static ModelService service;

    private Form form;
    private final Container center = new Container(new BorderLayout());
    private final Container sidebar = new Container(BoxLayout.y());
    private final Container noteBox = new Container(new BorderLayout());
    private final Label status = new Label("", "StudioStatusText");

    private Map<String, Object> model;
    private String loadFailure;
    private String view = "loading";
    private String target = "";
    private String note;
    private int shown;
    private Component current;
    /// The databases the application's configuration names, from the `datasources` answer.
    private Map<String, Object> datasources;
    /// The text size the View menu sets, 1 for the theme's own.
    private float fontScale = Preferences.get("dbstudio.fontScale", 1f);

    public static void setService(ModelService s) {
        service = s;
    }

    static ModelService getService() {
        return service;
    }

    /// Loads the theme (Lifecycle's `/theme`, compiled from `theme.css`); the model is
    /// asked for once the form is up.
    @Override
    public void init(Object context) {
        super.init(context);
    }

    @Override
    public void start() {
        if (form != null) {
            form.show();
            return;
        }
        form = new Form("DB Studio", new BorderLayout());
        form.getContentPane().setUIID("StudioPane");
        sidebar.setUIID("StudioSidebar");
        sidebar.setScrollableY(true);
        center.setUIID("StudioContent");
        Container south = new Container(new BorderLayout());
        south.setUIID("StudioStatusBar");
        south.add(BorderLayout.CENTER, status);
        Button again = new Button("Reload");
        again.setUIID("StudioStatusLink");
        again.addActionListener(e -> reloadAsync(true));
        south.add(BorderLayout.EAST, again);
        Container main = new Container(new BorderLayout());
        main.add(BorderLayout.NORTH, noteBox);
        main.add(BorderLayout.CENTER, center);
        form.add(BorderLayout.WEST, sidebar);
        form.add(BorderLayout.CENTER, main);
        form.add(BorderLayout.SOUTH, south);
        installMenus();
        setCenter(new Label("Analysing " + (service == null ? "nothing" : service.getRoot()) + "...", "StudioSubtle"));
        form.show();
        if (service != null) {
            new DbStudioMcp(this, service).register();
            serveMcp();
            reloadAsync(false);
        }
    }

    @Override
    public void stop() {
        // A desktop tool keeps its state while minimised.
    }

    @Override
    public void destroy() {
        // Nothing to release; the service closes its connection per request.
    }

    private void serveMcp() {
        String port = Display.getInstance().getProperty("dbstudio.mcp.port", null);
        if (port == null) {
            port = System.getProperty("dbstudio.mcp.port");
        }
        if (port == null || port.trim().length() == 0 || com.codename1.mcp.MCP.isRunning()) {
            return;
        }
        try {
            com.codename1.mcp.MCP.startSocketServer(Integer.parseInt(port.trim()));
        } catch (RuntimeException e) {
            Log.e(e);
        }
    }

    // ------------------------------------------------------------------ model

    /// Asks for the model on a worker thread and shows the summary, or the view that
    /// was up, when it arrives.
    void reloadAsync(final boolean reanalyse) {
        Display.getInstance().startThread(new Runnable() {
            @Override
            public void run() {
                reload(reanalyse);
                final String v = "loading".equals(view) ? "summary" : view;
                final String t = target;
                CN.callSerially(new Runnable() {
                    @Override
                    public void run() {
                        build(v, t);
                    }
                });
            }
        }, "dbstudio-model").start();
    }

    /// Numbers the requests for the model, in the order in which they were made.
    private final java.util.concurrent.atomic.AtomicInteger asked = new java.util.concurrent.atomic.AtomicInteger();
    /// The number of the one that is shown.
    private int answered;

    /// Asks for the model on the calling thread, which must not be the EDT.
    void reload(boolean reanalyse) {
        if (reanalyse) {
            service.ask("reload");
        }
        final int mine = asked.incrementAndGet();
        final Map<String, Object> answer = Data.parse(service.ask("model"));
        final String failure = Data.error(answer);
        final Map<String, Object> sources = Data.parse(service.ask("datasources"));
        CN.callSeriallyAndWait(new Runnable() {
            @Override
            public void run() {
                if (mine < answered) {
                    // The window and an assistant can ask at once, and the later answer is already here.
                    return;
                }
                answered = mine;
                if (failure != null) {
                    loadFailure = failure;
                } else {
                    loadFailure = null;
                    model = answer;
                }
                datasources = Data.error(sources) == null ? sources : null;
                rebuildSidebar();
            }
        });
    }

    Map<String, Object> getModel() {
        return model;
    }

    String getLoadFailure() {
        return loadFailure;
    }

    // ------------------------------------------------------------------ navigation

    /// Puts a view on screen; on the EDT. Views that need the database (a table's rows)
    /// ask for them here too, which is quick: the console caps its rows.
    void build(String v, String t) {
        view = v;
        target = t == null ? "" : t;
        Component c;
        if (model == null) {
            c = new SpanLabel(loadFailure != null ? "Could not analyse the project: " + loadFailure
                    : "Analysing...");
        } else if ("summary".equals(v)) {
            c = Views.summary(this, model);
        } else if ("mapping".equals(v)) {
            c = MappingView.show(this, model, target);
        } else if ("er".equals(v)) {
            c = Views.er(this, model, target);
        } else if ("findings".equals(v)) {
            c = Views.findings(this, model, target);
        } else if ("entity".equals(v)) {
            c = MappingView.show(this, model, target);
        } else if ("table".equals(v)) {
            c = Views.table(this, model, target, service);
        } else if ("sql".equals(v)) {
            c = Views.console(this, service, target);
        } else {
            c = new SpanLabel("No view " + v);
        }
        setCenter(c);
        updateStatus();
        rebuildSidebar();
        shown++;
    }

    /// Navigates from a click: the view is built on the EDT right away.
    void go(String v, String t) {
        build(v, t);
    }

    private void setCenter(Component c) {
        center.removeAll();
        current = c;
        center.add(BorderLayout.CENTER, c);
        if (form != null) {
            applyFontScale(form);
            form.revalidate();
        }
    }

    // ------------------------------------------------------------------ connections

    /// Switches the studio to another of the application's databases, or to none, and
    /// re-analyses against it; off the EDT, since connecting can take seconds.
    void connectAsync(final String id) {
        status.setText("Connecting to " + id + "...");
        Display.getInstance().startThread(new Runnable() {
            @Override
            public void run() {
                final String answer = service.ask("connect " + id);
                final String failure = Data.error(Data.parse(answer));
                if (failure != null) {
                    CN.callSerially(new Runnable() {
                        @Override
                        public void run() {
                            status.setText(failure);
                            com.codename1.ui.Dialog.show("Could not connect", failure, "OK", null);
                        }
                    });
                    return;
                }
                reload(false);
                final String v = "loading".equals(view) ? "summary" : view;
                final String t = target;
                CN.callSerially(new Runnable() {
                    @Override
                    public void run() {
                        build(v, t);
                    }
                });
            }
        }, "dbstudio-connect").start();
    }

    Map<String, Object> getDatasources() {
        return datasources;
    }

    // ------------------------------------------------------------------ menus and zoom

    /// The window's menu bar: File, View (the views and text size) and Database (the
    /// application's databases). Installed where the window has a native menu bar.
    private void installMenus() {
        if (!CN.isDesktop() || form.getToolbar() == null) {
            return;
        }
        com.codename1.ui.Toolbar tb = form.getToolbar();
        Command reload = Command.create("Reload Project", null, e -> reloadAsync(true));
        reload.setDesktopMenu(Command.DESKTOP_MENU_FILE);
        reload.setDesktopShortcut('r');
        tb.addCommandToSideMenu(reload);
        tb.addCommandToSideMenu(Command.createDesktopRole(Command.DESKTOP_ROLE_QUIT,
                e -> Display.getInstance().exitApplication()));
        for (int k = 0; k < VIEWS.length; k++) {
            final String v = VIEWS[k];
            Command go = Command.create(VIEW_TITLES[k], null, e -> go(v, ""));
            go.setDesktopMenu(Command.DESKTOP_MENU_VIEW);
            go.setDesktopShortcut((char) ('1' + k));
            tb.addCommandToSideMenu(go);
        }
        tb.addCommandToSideMenu(Command.createDesktopSeparator(Command.DESKTOP_MENU_VIEW));
        Command bigger = Command.create("Zoom In", null, e -> zoomFonts(fontScale * 1.15f));
        bigger.setDesktopMenu(Command.DESKTOP_MENU_VIEW);
        bigger.setDesktopShortcut('=');
        tb.addCommandToSideMenu(bigger);
        Command smaller = Command.create("Zoom Out", null, e -> zoomFonts(fontScale / 1.15f));
        smaller.setDesktopMenu(Command.DESKTOP_MENU_VIEW);
        smaller.setDesktopShortcut('-');
        tb.addCommandToSideMenu(smaller);
        Command actual = Command.create("Actual Size", null, e -> zoomFonts(1f));
        actual.setDesktopMenu(Command.DESKTOP_MENU_VIEW);
        actual.setDesktopShortcut('0');
        tb.addCommandToSideMenu(actual);
        tb.addCommandToSideMenu(Command.createDesktopRole(Command.DESKTOP_ROLE_FULL_SCREEN, e -> {
            Display d = Display.getInstance();
            if (d.isInFullScreenMode()) {
                d.exitFullScreen();
            } else {
                d.requestFullScreen();
            }
        }));
        Command chooser = Command.create("Switch Database...", null, e -> chooseDatabase());
        chooser.setDesktopMenu("Database");
        chooser.setDesktopShortcut('d');
        tb.addCommandToSideMenu(chooser);
        Command disconnect = Command.create("Disconnect", null, e -> connectAsync("none"));
        disconnect.setDesktopMenu("Database");
        tb.addCommandToSideMenu(disconnect);
        Command console = Command.create("SQL Console", null, e -> go("sql", ""));
        console.setDesktopMenu("Database");
        console.setDesktopShortcut('e');
        tb.addCommandToSideMenu(console);
    }

    /// The databases the application uses, each a button that connects to it.
    void chooseDatabase() {
        com.codename1.ui.Dialog d = new com.codename1.ui.Dialog("Databases", BoxLayout.y());
        List<Map<String, Object>> sources = Data.maps(datasources, "sources");
        String on = Data.s(datasources, "connected", "");
        if (sources.isEmpty()) {
            d.add(new SpanLabel("The project configures no database: no cn1.datasource.url or "
                    + "spring.datasource.url in application.properties, and no simulator database."));
        }
        for (Map<String, Object> src : sources) {
            final String id = Data.s(src, "id", "");
            String problem = Data.s(src, "problem", "");
            com.codename1.components.SpanButton b = new com.codename1.components.SpanButton(
                    (id.equals(on) ? "\u2713 " : "") + id + "\n" + Data.s(src, "url", "")
                    + (problem.length() > 0 ? "\n" + problem : ""));
            b.setTextUIID(id.equals(on) ? "StudioNavOn" : "StudioNav");
            b.addActionListener(e -> {
                d.dispose();
                connectAsync(id);
            });
            d.add(b);
        }
        Button close = new Button("Cancel");
        close.setUIID("StudioTool");
        close.addActionListener(e -> d.dispose());
        d.add(close);
        d.show();
    }

    void zoomFonts(float scale) {
        fontScale = Math.max(0.6f, Math.min(2.5f, scale));
        Preferences.set("dbstudio.fontScale", fontScale);
        if (form != null) {
            applyFontScale(form);
            form.revalidate();
            form.repaint();
        }
    }

    float getFontScale() {
        return fontScale;
    }

    /// Scales every font under `root` from the size the theme gave it, which each
    /// component remembers the first time, so zooming twice never compounds.
    private void applyFontScale(Component root) {
        Style[] styles = {root.getUnselectedStyle(), root.getSelectedStyle(), root.getPressedStyle(),
            root.getDisabledStyle()};
        for (int k = 0; k < styles.length; k++) {
            String key = "dbstudio.font" + k;
            Font base = (Font) root.getClientProperty(key);
            if (base == null) {
                base = styles[k].getFont();
                if (base == null) {
                    continue;
                }
                root.putClientProperty(key, base);
            }
            if (base.isTTFNativeFont()) {
                styles[k].setFont(fontScale == 1f ? base : base.derive(base.getPixelSize() * fontScale, base.getStyle()));
            }
        }
        if (root instanceof Container) {
            Container c = (Container) root;
            for (int i = 0; i < c.getComponentCount(); i++) {
                applyFontScale(c.getComponentAt(i));
            }
        }
    }

    /// Shows the assistant's explanation above the view; null or empty clears it.
    void annotate(String text) {
        note = text == null || text.trim().length() == 0 ? null : text.trim();
        noteBox.removeAll();
        if (note != null) {
            SpanLabel l = new SpanLabel(note);
            l.setUIID("StudioNote");
            noteBox.add(BorderLayout.CENTER, l);
        }
        if (form != null) {
            form.revalidate();
        }
    }

    String getView() {
        return view;
    }

    String getTarget() {
        return target;
    }

    String getNote() {
        return note;
    }

    int getShown() {
        return shown;
    }

    Component getCurrentCenter() {
        return current;
    }

    private void updateStatus() {
        Map<String, Object> s = Data.map(model, "summary");
        if (s == null) {
            status.setText(service == null ? "" : service.getRoot());
            return;
        }
        status.setText(Data.i(s, "entities", 0) + " entities, " + Data.i(s, "errors", 0) + " errors, "
                + Data.i(s, "warnings", 0) + " warnings, " + Data.i(s, "infos", 0) + " notes. Compared with: "
                + Data.s(s, "compared", "none") + (service != null && service.hasDatabase() ? "" : " (no database)"));
    }

    private void rebuildSidebar() {
        sidebar.removeAll();
        sidebar.add(new Label("DB Studio", "StudioBrand"));
        sidebar.add(new Label("VIEWS", "StudioSection"));
        for (int k = 0; k < VIEWS.length; k++) {
            sidebar.add(nav(VIEW_TITLES[k], VIEWS[k], ""));
        }
        sidebar.add(new Label("DATABASE", "StudioSection"));
        String on = Data.s(datasources, "connected", "");
        List<Map<String, Object>> sources = Data.maps(datasources, "sources");
        for (Map<String, Object> src : sources) {
            final String id = Data.s(src, "id", "");
            Button b = new Button(id);
            String problem = Data.s(src, "problem", "");
            b.setUIID(id.equals(on) ? "StudioNavOn" : problem.length() > 0 ? "StudioNavProblem" : "StudioNav");
            b.addActionListener(e -> connectAsync(id));
            sidebar.add(b);
        }
        if (on.length() == 0) {
            Label none = new Label(sources.isEmpty() ? "None configured" : "Not connected", "StudioSubtle");
            none.getAllStyles().setPaddingLeft(Display.getInstance().convertToPixels(3.6f));
            sidebar.add(none);
        } else if ("url".equals(on)) {
            sidebar.add(nav("Command-line URL", "sql", ""));
        }
        List<String> tables = tableNames();
        if (!tables.isEmpty()) {
            sidebar.add(new Label("TABLES", "StudioSection"));
            for (String t : tables) {
                sidebar.add(nav(t, "table", t));
            }
        }
        if (form != null) {
            form.revalidate();
        }
    }

    /// A sidebar row; the one for what is on screen is drawn selected.
    private Button nav(String title, final String v, final String t) {
        Button b = new Button(title);
        boolean on = v.equals(view) && t.equals(target);
        b.setUIID(on ? "StudioNavOn" : "StudioNav");
        b.addActionListener(e -> go(v, t));
        return b;
    }

    /// The tables of the compared schema, or of the first engine's plan when nothing
    /// is compared.
    List<String> tableNames() {
        List<String> out = new ArrayList<String>();
        for (Map<String, Object> t : Data.maps(Views.schema(model), "tables")) {
            out.add(Data.s(t, "name", ""));
        }
        return out;
    }

    static TextArea readOnlyText(String text) {
        TextArea a = new TextArea(text);
        a.setEditable(false);
        a.setUIID("StudioMono");
        return a;
    }
}
