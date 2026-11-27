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
package com.codename1.designimport;

import com.codename1.components.SpanLabel;
import com.codename1.components.SplitPane;
import com.codename1.ui.Button;
import com.codename1.ui.CheckBox;
import com.codename1.ui.ComboBox;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Form;
import com.codename1.ui.Image;
import com.codename1.ui.Label;
import com.codename1.ui.Slider;
import com.codename1.ui.TextField;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.layouts.FlowLayout;
import com.codename1.ui.layouts.LayeredLayout;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/// The desktop window: layers on the left, the design and the live form side by side in the
/// middle, the selected layer's inspector and the issue checklist on the right, and a bar for
/// the size, the stage and the onion skin along the bottom.
///
/// Everything it does goes through [DesignImportService], the same operations an LLM calls
/// over MCP, so the window and the headless tool cannot drift apart.
public final class Workbench {
    static final int PHONE_DP = 390;
    static final int TABLET_DP = 820;

    private final DesignImportService service;
    private final Form form;
    private final Container root = new Container(new BorderLayout(), "Workbench");
    private Container top;
    private final TextField path = new TextField("", "Design file (.fig, .sketch, .psd, .svg)", 40, TextField.ANY);
    private final Label status = new Label("Open a design to start.", "WorkbenchStatus");
    private final Container layers = new Container(BoxLayout.y(), "WorkbenchPane");
    private final Container design = new Container(new BorderLayout(), "WorkbenchCanvas");
    private final Container preview = new Container(new LayeredLayout(), "WorkbenchCanvas");
    private final Container inspector = new Container(BoxLayout.y(), "WorkbenchPane");
    private final Container checklist = new Container(BoxLayout.y(), "WorkbenchPane");
    private final Slider onion = new Slider();
    private final CheckBox onionOn = CheckBox.createToggle("Onion skin");
    private int widthDp = PHONE_DP;
    private String selected;

    public Workbench(DesignImportService service) {
        this.service = service;
        form = new Form("Design Import", new BorderLayout());
        form.setUIID("Workbench");
        path.setUIID("WorkbenchField");
        Button open = new Button("Open", "WorkbenchPrimary");
        open.addActionListener(e -> open(path.getText()));
        Button emit = new Button("Emit...", "WorkbenchButton");
        emit.addActionListener(e -> emit());
        top = BorderLayout.centerEastWest(path, FlowLayout.encloseRight(open, emit), null);
        top.setUIID("WorkbenchTop");
        root.add(BorderLayout.NORTH, top);

        Container canvases = new SplitPane(SplitPane.HORIZONTAL_SPLIT, titled("Design", design),
                titled("Live form", preview), "25%", "50%", "75%");
        Container right = new SplitPane(SplitPane.VERTICAL_SPLIT, titled("Inspector", scroll(inspector)),
                titled("Checklist", scroll(checklist)), "20%", "45%", "80%");
        Container middle = new SplitPane(SplitPane.HORIZONTAL_SPLIT, canvases, right, "50%", "72%", "85%");
        root.add(BorderLayout.CENTER, new SplitPane(SplitPane.HORIZONTAL_SPLIT, titled("Layers", scroll(layers)),
                middle, "12%", "20%", "40%"));
        root.add(BorderLayout.SOUTH, bottomBar());
        form.add(BorderLayout.CENTER, root);
    }

    /// The window's content without its form, for a host that shows it as one page of its own
    /// (the import wizard). The host has its own way to choose and write a design, so the path
    /// field and the Open and Emit buttons go.
    public Container embed() {
        if (top != null) {
            root.removeComponent(top);
            top = null;
        }
        root.remove();
        return root;
    }

    /// Shows the design the session already holds, opened by someone else.
    public void showSession() {
        report(new LinkedHashMap<String, Object>());
        refreshAll();
    }

    public Form getForm() {
        return form;
    }

    private Container bottomBar() {
        Button phone = new Button("Phone", "WorkbenchButton");
        phone.addActionListener(e -> size(PHONE_DP));
        Button tablet = new Button("Tablet", "WorkbenchButton");
        tablet.addActionListener(e -> size(TABLET_DP));
        Slider width = new Slider();
        width.setEditable(true);
        width.setMinValue(280);
        width.setMaxValue(1400);
        width.setProgress(PHONE_DP);
        width.setPreferredW(com.codename1.ui.CN.convertToPixels(40));
        width.addDataChangedListener((t, i) -> size(width.getProgress()));
        onion.setEditable(true);
        onion.setMinValue(0);
        onion.setMaxValue(100);
        onion.setProgress(50);
        onion.setPreferredW(com.codename1.ui.CN.convertToPixels(25));
        onion.addDataChangedListener((t, i) -> refreshPreview());
        onionOn.addActionListener(e -> refreshPreview());
        Container c = FlowLayout.encloseIn(phone, tablet, new Label("Width", "WorkbenchStatus"), width, onionOn, onion,
                status);
        c.setUIID("WorkbenchBottom");
        return c;
    }

    private static Container titled(String title, Component body) {
        Container c = BorderLayout.center(body);
        c.add(BorderLayout.NORTH, new Label(title, "WorkbenchPaneTitle"));
        c.setUIID("WorkbenchPaneFrame");
        return c;
    }

    private static Container scroll(Container c) {
        c.setScrollableY(true);
        return c;
    }

    /// Opens a design and runs every stage.
    public void open(String file) {
        Map<String, Object> a = new LinkedHashMap<String, Object>();
        a.put("path", file);
        if (!report(service.call("open", a))) {
            return;
        }
        path.setText(file);
        report(service.call("run", null));
        refreshAll();
    }

    /// Replaces what the path field shows, without opening anything (a screenshot must not
    /// carry the machine's directory layout).
    void showPath(String text) {
        path.setText(text);
    }

    void size(int dp) {
        widthDp = dp;
        refreshPreview();
    }

    private boolean report(Map<String, Object> r) {
        if (r.get("error") != null) {
            status.setText(String.valueOf(r.get("error")));
            revalidate();
            return false;
        }
        ImportSession s = service.getSession();
        status.setText(s == null ? "" : s.openIssueCount() + " open issues, " + s.variants.size() + " variant(s)");
        return true;
    }

    void refreshAll() {
        refreshLayers();
        refreshDesign();
        refreshPreview();
        refreshInspector();
        refreshChecklist();
        revalidate();
    }

    private void refreshLayers() {
        layers.removeAll();
        ImportSession s = service.getSession();
        if (s != null && s.primary() != null && s.primary().root != null) {
            addLayer(s.primary().root, 0);
        }
    }

    private void addLayer(DNode n, int depth) {
        Button b = new Button(Text.lower(n.role.name()) + "  " + (n.name == null ? n.id : n.name),
                n.id != null && n.id.equals(selected) ? "WorkbenchLayerSelected" : "WorkbenchLayer");
        b.getAllStyles().setPaddingLeft(1 + depth * 3);
        b.addActionListener(e -> select(n.id));
        layers.add(b);
        if (!n.rasterize) {
            for (int i = 0; i < n.children.size(); i++) {
                addLayer(n.children.get(i), depth + 1);
            }
        }
    }

    void select(String id) {
        selected = id;
        refreshLayers();
        refreshInspector();
        revalidate();
    }

    private void refreshDesign() {
        design.removeAll();
        ImportSession s = service.getSession();
        if (s == null) {
            return;
        }
        ImportSession.Variant v = s.primary();
        int[] size = Fidelity.size(s, v);
        Label l = new Label(Preview.designImage(s, v, size[0], size[1]), "WorkbenchImage");
        design.add(BorderLayout.CENTER, l);
    }

    private void refreshPreview() {
        preview.removeAll();
        ImportSession s = service.getSession();
        if (s == null) {
            return;
        }
        Preview p = Preview.build(s, widthDp);
        if (p.cssError != null) {
            status.setText("CSS: " + p.cssError);
        }
        // The form on a white surface the size of the screen it is built for, like the design.
        Container live = BorderLayout.center(p.root);
        live.setUIID("WorkbenchSurface");
        preview.add(live);
        if (onionOn.isSelected()) {
            ImportSession.Variant v = s.primary();
            int[] size = Fidelity.size(s, v);
            Image img = Preview.designImage(s, v, size[0], size[1]);
            int alpha = onion.getProgress() * 255 / 100;
            preview.add(new Label(img.modifyAlpha((byte) alpha), "WorkbenchImage"));
        }
        preview.revalidateLater();
    }

    private void refreshInspector() {
        inspector.removeAll();
        ImportSession s = service.getSession();
        DNode n = s == null || selected == null || s.primary() == null ? null : find(s.primary().root, selected);
        if (n == null) {
            inspector.add(new SpanLabel("Select a layer.", "WorkbenchHint"));
            return;
        }
        inspector.add(new Label(n.name == null ? n.id : n.name, "WorkbenchHeading"));
        inspector.add(new SpanLabel(n.reason == null ? "" : n.reason, "WorkbenchHint"));
        ComboBox<String> role = new ComboBox<String>();
        for (DNode.Role r : DNode.Role.values()) {
            role.addItem(Text.lower(r.name()));
        }
        role.setSelectedItem(Text.lower(n.role.name()));
        role.addActionListener(e -> override(n.id, "role", role.getSelectedItem()));
        ComboBox<String> layout = new ComboBox<String>();
        for (DNode.Layout l : DNode.Layout.values()) {
            layout.addItem(Text.lower(l.name()));
        }
        layout.setSelectedItem(Text.lower(n.layout.name()));
        layout.addActionListener(e -> override(n.id, "layout", layout.getSelectedItem()));
        TextField uiid = new TextField(n.uiid == null ? "" : n.uiid, "UIID", 20, TextField.ANY);
        uiid.addActionListener(e -> override(n.id, "uiid", uiid.getText()));
        inspector.add(new Label("Role", "WorkbenchFieldLabel")).add(role);
        inspector.add(new Label("Layout", "WorkbenchFieldLabel")).add(layout);
        inspector.add(new Label("UIID", "WorkbenchFieldLabel")).add(uiid);
        inspector.add(new Label((int) n.w + " x " + (int) n.h + " at " + (int) n.x + ", " + (int) n.y, "WorkbenchHint"));
    }

    private void override(String node, String key, Object value) {
        Map<String, Object> a = new LinkedHashMap<String, Object>();
        a.put("node", node);
        a.put(key, value);
        if (report(service.call("set", a))) {
            refreshAll();
        }
    }

    private void refreshChecklist() {
        checklist.removeAll();
        ImportSession s = service.getSession();
        if (s == null) {
            return;
        }
        List<Issue> issues = s.getIssues();
        String stage = null;
        for (int i = 0; i < issues.size(); i++) {
            Issue is = issues.get(i);
            if (!is.stage.equals(stage)) {
                stage = is.stage;
                checklist.add(new Label(stage, "WorkbenchStage"));
            }
            SpanLabel msg = new SpanLabel(is.message + (is.fix == null ? "" : "\n" + is.fix),
                    is.resolved ? "WorkbenchIssueDone" : "WorkbenchIssue" + Text.lower(is.severity.name()));
            Container row = BorderLayout.center(msg);
            row.setUIID("WorkbenchIssueRow");
            if (!is.resolved) {
                Button accept = new Button("Accept", "WorkbenchButton");
                accept.addActionListener(e -> resolve(is.id));
                row.add(BorderLayout.EAST, accept);
            }
            if (is.nodeId != null) {
                msg.addPointerReleasedListener(e -> select(is.nodeId));
            }
            checklist.add(row);
        }
    }

    private void resolve(String id) {
        Map<String, Object> a = new LinkedHashMap<String, Object>();
        a.put("issue", id);
        if (report(service.call("resolve", a))) {
            refreshChecklist();
            revalidate();
        }
    }

    private void emit() {
        Map<String, Object> a = new LinkedHashMap<String, Object>();
        String file = path.getText();
        int slash = Math.max(file.lastIndexOf('/'), file.lastIndexOf('\\'));
        a.put("dir", slash > 0 ? file.substring(0, slash) + "/designimport-out" : "designimport-out");
        Map<String, Object> r = service.call("emit", a);
        if (report(r)) {
            status.setText("Wrote " + r.get("written"));
        }
    }

    private void revalidate() {
        Form f = root.getComponentForm();
        if (f != null) {
            f.revalidateLater();
        }
    }

    static DNode find(DNode n, String id) {
        if (n == null) {
            return null;
        }
        if (id.equals(n.id)) {
            return n;
        }
        for (int i = 0; i < n.children.size(); i++) {
            DNode f = find(n.children.get(i), id);
            if (f != null) {
                return f;
            }
        }
        return null;
    }
}
