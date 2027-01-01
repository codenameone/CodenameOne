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

import com.codename1.components.SpanLabel;
import com.codename1.io.Log;
import com.codename1.system.Lifecycle;
import com.codename1.ui.Button;
import com.codename1.ui.CN;
import com.codename1.ui.CodeEditor;
import com.codename1.ui.Command;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Display;
import com.codename1.ui.Form;
import com.codename1.ui.Label;
import com.codename1.ui.Toolbar;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;

import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

/// Codename One App Advisor: what the application will ask its users for, what its build hints
/// do and what each store will object to, with a check mark or a finding for every rule.
///
/// Every view is built from one report, asked for off the EDT. The report itself is made by the
/// same engine as `cn1:advisor` prints without a window, so the two always agree.
public class AppAdvisor extends Lifecycle {
    /// The views, in the sidebar's order.
    static final String[] VIEWS = {"overview", "permissions", "hints", "rules", "manual"};
    private static final String[] TITLES = {"Overview", "Permissions", "Build hints", "Store rules", "Confirm yourself"};

    private static AdvisorService service;

    private Form form;
    private final Container center = new Container(new BorderLayout());
    private final Container sidebar = new Container(BoxLayout.y());
    private final Label status = new Label("", "StudioStatusText");

    private Map<String, Object> report;
    private String failure;
    /// Numbers the reviews in the order they start, on whichever thread.
    private final AtomicInteger started = new AtomicInteger();
    /// The number of the one that is shown.
    private int shown;
    private String view = "loading";
    private String target = "";
    private Component current;
    /// How many findings were fixed since the window opened.
    private int fixed;

    /// Where the review comes from; set before the window starts.
    public static void setService(AdvisorService s) {
        service = s;
    }

    static AdvisorService getService() {
        return service;
    }

    @Override
    public void start() {
        if (form != null) {
            form.show();
            return;
        }
        CodeEditor.registerSyntaxHighlighter("properties", new SettingsHighlighter());
        form = new Form("App Advisor", new BorderLayout());
        form.getContentPane().setUIID("StudioPane");
        sidebar.setUIID("StudioSidebar");
        sidebar.setScrollableY(true);
        center.setUIID("StudioContent");
        Container south = new Container(new BorderLayout());
        south.setUIID("StudioStatusBar");
        south.add(BorderLayout.CENTER, status);
        Button again = new Button("Review again");
        again.setUIID("StudioStatusLink");
        again.addActionListener(e -> leave(() -> reviewAsync(true)));
        south.add(BorderLayout.EAST, again);
        form.add(BorderLayout.WEST, sidebar);
        form.add(BorderLayout.CENTER, center);
        form.add(BorderLayout.SOUTH, south);
        installMenus();
        setCenter(new Label("Reviewing " + (service == null ? "nothing" : service.root()) + "...", "StudioSubtle"));
        form.show();
        if (service != null) {
            new AdvisorMcp(this).register();
            serveMcp();
            reviewAsync(false);
        }
    }

    private void serveMcp() {
        String port = Display.getInstance().getProperty("advisor.mcp.port", null);
        if (port == null || port.trim().length() == 0 || com.codename1.mcp.MCP.isRunning()) {
            return;
        }
        try {
            com.codename1.mcp.MCP.startSocketServer(Integer.parseInt(port.trim()));
        } catch (RuntimeException e) {
            Log.e(e);
        }
    }

    // ------------------------------------------------------------------ the report

    /// Reviews on a worker thread, then draws the view that was up.
    void reviewAsync(final boolean again) {
        status.setText("Reviewing...");
        off(() -> {
            review(again);
            CN.callSerially(this::reviewed);
        });
    }

    /// Draws what is up again with a new report; on the EDT. A file somebody is changing stays open.
    void reviewed() {
        FixView f = getFixView();
        if (f != null && (f.isDirty() || f.isBusy())) {
            f.reviewed();
            status.setText((report == null ? "" : Views.counts(report) + ". ") + service.root());
        } else {
            show(view, target);
        }
    }

    /// Closes the program, after asking when a change is not saved; on the EDT.
    void quit() {
        leave(() -> Display.getInstance().exitApplication());
    }

    /// Reviews on the calling thread, which must not be the EDT.
    void review(boolean again) {
        final int mine = started.incrementAndGet();
        final Map<String, Object> answer = Data.parse(service.report(again));
        CN.callSeriallyAndWait(() -> {
            if (mine < shown) {
                // The window and an assistant can ask at once, and the later answer is already here.
                return;
            }
            // cn1-rule: OlderReplacesNewer - an answer older than the one shown was turned away just above
            shown = mine;
            failure = Data.error(answer);
            report = failure == null ? answer : null;
            if ("loading".equals(view)) {
                view = "overview";
            }
        });
    }

    /// Runs what reads or writes the project beside the EDT.
    static void off(Runnable r) {
        Display.getInstance().startThread(r, "app-advisor").start();
    }

    // ------------------------------------------------------------------ navigation

    /// Puts a view on screen; on the EDT. `target` narrows it: a platform for the permissions, an
    /// outcome for the hints, an outcome, an area or a rule for the rules.
    void show(String v, String t) {
        // Made again after a change or a review: a person who works through a long list stays in place.
        Views.Body old = v.equals(view) && (t == null ? "" : t).equals(target) ? body() : null;
        int place = old == null ? 0 : old.getScrollY();
        view = v;
        target = t == null ? "" : t;
        Component c;
        if (report == null) {
            c = new SpanLabel(failure == null ? "Reviewing..." : "The project could not be reviewed. " + failure);
        } else if ("permissions".equals(v)) {
            c = Views.permissions(this, report, target);
        } else if ("hints".equals(v)) {
            c = Views.hints(this, report, target);
        } else if ("rules".equals(v)) {
            c = Views.rules(this, report, target);
        } else if ("manual".equals(v)) {
            c = Views.manual(report);
        } else {
            c = Views.overview(this, report);
        }
        setCenter(c);
        rebuildSidebar();
        if (place > 0 && body() != null) {
            body().scrollBack(place);
        }
        status.setText(report == null ? "" : Views.counts(report) + ". " + service.root());
    }

    /// Opens the editor on a finding, or on a file for -1. `apply` makes the suggested fix at once.
    void fix(int number, String path, int line, boolean apply) {
        FixView v = new FixView(this, number, path, line, apply);
        setCenter(v);
        status.setText(Views.counts(report) + ". " + service.root());
    }

    /// Opens the editor on the next open finding, the worst first.
    void fixNext() {
        int next = Views.next(report);
        if (next < 0) {
            back();
        } else {
            Views.fix(this, next, false);
        }
    }

    /// Back to the view the editor was opened from.
    void back() {
        show(view, target);
    }

    void countFixed() {
        fixed++;
    }

    void reopened() {
        fixed = Math.max(0, fixed - 1);
    }

    int getFixed() {
        return fixed;
    }

    /// The editor when it is up, or null.
    FixView getFixView() {
        return current instanceof FixView ? (FixView) current : null;
    }

    private void leave(Runnable then) {
        Changes.leave(getFixView(), then);
    }

    /// The list of the view that is up, or null.
    private Views.Body body() {
        if (current instanceof Container) {
            for (Component c : (Container) current) {
                if (c instanceof Views.Body) {
                    return (Views.Body) c;
                }
            }
        }
        return null;
    }

    private void setCenter(Component c) {
        center.removeAll();
        current = c;
        center.add(BorderLayout.CENTER, c);
        form.revalidate();
    }

    private void rebuildSidebar() {
        sidebar.removeAll();
        sidebar.add(new Label("App Advisor", "StudioBrand"));
        for (int i = 0; i < VIEWS.length; i++) {
            final String v = VIEWS[i];
            Button b = new Button(TITLES[i], v.equals(view) ? "StudioNavOn" : "StudioNav");
            b.addActionListener(e -> leave(() -> show(v, "")));
            sidebar.add(b);
        }
        form.revalidate();
    }

    private void installMenus() {
        if (!CN.isDesktop() || form.getToolbar() == null) {
            return;
        }
        Toolbar tb = form.getToolbar();
        Command again = Command.create("Review Again", null, e -> leave(() -> reviewAsync(true)));
        again.setDesktopMenu(Command.DESKTOP_MENU_FILE);
        again.setDesktopShortcut('r');
        tb.addCommandToSideMenu(again);
        Command save = Command.create("Save and Check", null, e -> {
            if (getFixView() != null) {
                getFixView().save();
            }
        });
        save.setDesktopMenu(Command.DESKTOP_MENU_FILE);
        save.setDesktopShortcut('s');
        tb.addCommandToSideMenu(save);
        Command copy = Command.create("Copy Checklist as Markdown", null, e -> off(() -> {
            final String text = service.markdown();
            CN.callSerially(() -> {
                String failed = text.startsWith("{") ? Data.error(Data.parse(text)) : null;
                if (failed != null) {
                    status.setText("Nothing was copied. " + failed);
                    return;
                }
                Display.getInstance().copyToClipboard(text);
                status.setText("The checklist is on the clipboard.");
            });
        }));
        copy.setDesktopMenu(Command.DESKTOP_MENU_FILE);
        tb.addCommandToSideMenu(copy);
        tb.addCommandToSideMenu(Command.createDesktopRole(Command.DESKTOP_ROLE_QUIT,
                e -> quit()));
        for (int i = 0; i < VIEWS.length; i++) {
            final String v = VIEWS[i];
            Command go = Command.create(TITLES[i], null, e -> leave(() -> show(v, "")));
            go.setDesktopMenu(Command.DESKTOP_MENU_VIEW);
            go.setDesktopShortcut((char) ('1' + i));
            tb.addCommandToSideMenu(go);
        }
    }

    // ------------------------------------------------------------------ state

    Map<String, Object> getReport() {
        return report;
    }

    String getFailure() {
        return failure;
    }

    String getView() {
        return view;
    }

    String getTarget() {
        return target;
    }

    Component getCurrentCenter() {
        return current;
    }
}
