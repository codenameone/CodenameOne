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

import com.codename1.components.CoachMarks;
import com.codename1.components.SpanButton;
import com.codename1.components.SpanLabel;
import com.codename1.components.SplitPane;
import com.codename1.ui.Button;
import com.codename1.ui.ComboBox;
import com.codename1.ui.CN;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.FontImage;
import com.codename1.ui.Form;
import com.codename1.ui.Image;
import com.codename1.ui.Label;
import com.codename1.ui.TextField;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.layouts.FlowLayout;
import com.codename1.ui.layouts.GridLayout;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/// The review window: the design and the form it became side by side, each scaled to its
/// pane, with the selected element outlined on both. A click on either picture, on a layer
/// or on an issue selects that element everywhere. The guide on the right walks the open
/// issues one at a time, so nobody has to read the checklist to know where to start.
///
/// Everything it does goes through [DesignImportService], the same operations an LLM calls
/// over MCP, so the window and the headless tool cannot drift apart.
public final class Workbench {
    /// The Preferences key of the first-run tour.
    static final String TOUR = "designimport.review-tour";

    private final DesignImportService service;
    private final Form form;
    private final Container root = new Container(new BorderLayout(), "Workbench");
    private Container top;
    private final TextField path = new TextField("", "A design file (.sketch, .psd, .svg, .html) or a Figma link", 40, TextField.ANY);
    private Label status = new Label("Open a design to start.", "WorkbenchStatus");
    private Container bottom;
    private final Map<String, Button> layerRows = new java.util.HashMap<String, Button>();
    private final Container layers = new Container(BoxLayout.y(), "WorkbenchPane");
    private final FitView design = new FitView();
    private final LiveView live = new LiveView(new LiveView.Host() {
        @Override
        public Preview build(int widthDp) {
            ImportSession s = service.getSession();
            return s == null ? null : Preview.build(s, widthDp);
        }

        @Override
        public ImportSession.Variant variantAt(int widthDp) {
            ImportSession s = service.getSession();
            return s == null ? null : s.variants.size() > 1 ? s.variantFor(widthDp) : s.primary();
        }

        @Override
        public void picked(String nodeId) {
            select(nodeId);
        }

        @Override
        public void rebuilt() {
            shown = Workbench.this.live.getShown();
            if (shown != null && shown.cssError != null) {
                status.setText("CSS: " + shown.cssError);
            }
            CN.callSerially(() -> mark());
        }
    });
    private final Container guide = new Container(BoxLayout.y(), "WorkbenchCard");
    private final Container inspector = new Container(BoxLayout.y(), "WorkbenchCard");
    private final Container codeCard = new Container(BoxLayout.y(), "WorkbenchCard");
    private final Container responsive = new Container(BoxLayout.y(), "WorkbenchCard");
    private boolean codeOpen;
    private boolean responsiveOpen;
    private final Container checklist = new Container(BoxLayout.y(), "WorkbenchPane");
    private final Container right = new Container(BoxLayout.y(), "WorkbenchPane");
    private Container designPane;
    private Container livePane;
    private String selected;
    /// The issue the guide shows, by id; null starts at the first open one.
    private String current;
    private Preview shown;
    private double designScale = 1;

    public Workbench(DesignImportService service) {
        this.service = service;
        form = new Form("Design Import", new BorderLayout());
        form.setUIID("Workbench");
        path.setUIID("WorkbenchField");
        Button open = new Button("Open", "WorkbenchPrimary");
        open.addActionListener(e -> {
            // Open asks for a file; the path field is for a person who typed one instead.
            String typed = path.getText().trim();
            ImportWizard.Chooser c = DesignImportApp.chooser;
            String f = c == null ? typed : c.choose(typed);
            if (f == null || f.length() == 0) {
                if (c == null) {
                    status.setText("Type the path of a design file, then press Open.");
                    revalidate();
                }
                return;
            }
            open(f);
        });
        Button emit = new Button("Emit...", "WorkbenchButton");
        emit.addActionListener(e -> emit());
        top = BorderLayout.centerEastWest(path, FlowLayout.encloseRight(open, emit), null);
        top.setUIID("WorkbenchTop");
        root.add(BorderLayout.NORTH, top);

        design.setPicker((x, y) -> pickDesign(x, y));
        designPane = titled("Design", design);
        livePane = titled("Form", live);
        Container panes = new Container(new GridLayout(1, 2), "Workbench");
        panes.add(designPane).add(livePane);
        Container canvases = BorderLayout.center(panes);
        canvases.setUIID("Workbench");
        canvases.add(BorderLayout.NORTH, liveView().controls());
        right.setScrollableY(true);
        // What is under review first, then the list it comes from, then the selection's
        // details; code and resizing open on request.
        right.add(guide);
        right.add(new Label("All issues", "WorkbenchPaneTitle"));
        right.add(checklist);
        right.add(inspector);
        right.add(codeCard);
        right.add(responsive);
        Container middle = new SplitPane(SplitPane.HORIZONTAL_SPLIT, canvases, right, "45%", "68%", "85%");
        root.add(BorderLayout.CENTER, new SplitPane(SplitPane.HORIZONTAL_SPLIT, titled("Layers", scroll(layers)),
                middle, "10%", "18%", "40%"));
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
        current = null;
        selected = null;
        report(new LinkedHashMap<String, Object>());
        fitLongDesign();
        refreshAll();
        guideTo(firstOpen());
    }

    /// A design drawn longer than a phone screen (a profile laid out top to bottom) shows the
    /// form at the design's whole length, beside the design picture that shows it all: at the
    /// device's height everything past the first screen looked missing.
    private void fitLongDesign() {
        ImportSession.Variant v = variant();
        if (v == null || v.width <= 0) {
            return;
        }
        int w = live.getWidthDp();
        int tall = (int) Math.round(v.height * w / v.width);
        if (tall > live.getHeightDp() + 40) {
            live.resize(w, tall, false);
        }
    }

    public Form getForm() {
        return form;
    }

    /// The tour of the panes, the first time the review step is shown on this machine.
    /// Answers whether it started.
    boolean tour() {
        Form f = root.getComponentForm();
        if (f == null) {
            return false;
        }
        return new CoachMarks(f)
                .add(designPane, "The design", "Your design, as the import read it. Click anything in it to see"
                        + " what it became.")
                .add(livePane, "The form", "The real form, built from the generated code and CSS. The outline"
                        + " shows the same element on both sides.")
                .add(guide, "What needs a look", "The import's doubts, one at a time. Each one outlines the element"
                        + " it is about. Accept it, change the element, or leave the element out.")
                .add(inspector, "The element", "Change what the import decided: the kind of component, its layout,"
                        + " its UIID.")
                .showOnce(TOUR);
    }

    private Container bottomBar() {
        Container c = BorderLayout.center(status);
        c.setUIID("WorkbenchBottom");
        bottom = c;
        return c;
    }

    /// Reports into a host's status line instead of a row of its own: inside the wizard one
    /// line at the bottom says everything, and the room goes to the design.
    void reportTo(Label line) {
        if (bottom != null && bottom.getParent() != null) {
            bottom.remove();
        }
        line.setText(status.getText());
        status = line;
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
        showSession();
    }

    /// Replaces what the path field shows, without opening anything (a screenshot must not
    /// carry the machine's directory layout).
    void showPath(String text) {
        path.setText(text);
    }

    /// Shows the form on a screen `w` by `h` dp.
    void size(int w, int h) {
        live.resize(w, h, true);
        mark();
        revalidate();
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
        refreshLive();
        refreshInspector();
        refreshCode();
        refreshResponsive();
        refreshGuide();
        refreshChecklist();
        mark();
        revalidate();
    }

    private ImportSession.Variant variant() {
        ImportSession s = service.getSession();
        return s == null ? null : s.primary();
    }

    private void refreshLayers() {
        layers.removeAll();
        layerRows.clear();
        ImportSession.Variant v = variant();
        if (v != null && v.root != null) {
            addLayer(v.root, 0);
        }
    }

    private void addLayer(DNode n, int depth) {
        // A popup's backdrop reads as what it is, not as the container it is built from.
        String kind = n.overlay ? "popup" : Text.lower(n.role.name()).replace('_', ' ');
        Button b = new Button(kind + "  " + (n.name == null ? n.id : n.name),
                n.id != null && n.id.equals(selected) ? "WorkbenchLayerSelected" : "WorkbenchLayer");
        b.getAllStyles().setPaddingLeft(1 + depth * 3);
        b.putClientProperty("depth", Integer.valueOf(depth));
        b.addActionListener(e -> select(n.id));
        if (n.id != null) {
            layerRows.put(n.id, b);
        }
        layers.add(b);
        if (!n.rasterize) {
            for (int i = 0; i < n.children.size(); i++) {
                addLayer(n.children.get(i), depth + 1);
            }
        }
    }

    private static void indent(Button row) {
        Object d = row.getClientProperty("depth");
        row.getAllStyles().setPaddingLeft(1 + (d instanceof Integer ? ((Integer) d).intValue() : 0) * 3);
    }

    /// Selects an element by node id and outlines it on both pictures.
    void select(String id) {
        // Only the two rows that change are restyled: rebuilding the list scrolled it back to
        // the top, losing the place of whoever had scrolled down to click.
        Button was = selected == null ? null : layerRows.get(selected);
        Button now = id == null ? null : layerRows.get(id);
        selected = id;
        if (was != null) {
            was.setUIID("WorkbenchLayer");
            indent(was);
        }
        if (now != null) {
            now.setUIID("WorkbenchLayerSelected");
            indent(now);
            layers.scrollComponentToVisible(now);
        } else {
            refreshLayers();
        }
        refreshInspector();
        refreshCode();
        mark();
        revalidate();
    }

    String selected() {
        return selected;
    }

    private void refreshDesign() {
        ImportSession s = service.getSession();
        ImportSession.Variant v = variant();
        if (v == null) {
            design.setImage(null);
            return;
        }
        int[] size = Fidelity.size(s, v);
        design.setImage(Preview.designImage(s, v, size[0], size[1]));
        designScale = size[0] / Math.max(1, v.width);
    }

    private void refreshLive() {
        live.refresh();
        shown = live.getShown();
    }

    /// Outlines the selected element: on the design from its bounds, on the form from the
    /// component built for it, or for the nearest element around it when it has none.
    private void mark() {
        double[] b = bounds(selected);
        design.setMark(b == null ? null : scale(b, designScale));
        live.mark(b == null ? null : liveComponent(selected, b));
    }

    private static double[] scale(double[] b, double f) {
        return new double[]{b[0] * f, b[1] * f, b[2] * f, b[3] * f};
    }

    /// The design bounds of a node id, falling back to the issue that names it.
    double[] bounds(String id) {
        if (id == null) {
            return null;
        }
        ImportSession.Variant v = variant();
        DNode n = v == null ? null : find(v.root, id);
        if (n != null) {
            return new double[]{n.x, n.y, n.w, n.h};
        }
        ImportSession s = service.getSession();
        if (s != null) {
            for (Issue is : s.getIssues()) {
                if (id.equals(is.nodeId) && is.bounds != null) {
                    return is.bounds.clone();
                }
            }
        }
        return null;
    }

    /// The component a node became; for one merged into a picture or left out, the smallest
    /// component built that holds it.
    private Component liveComponent(String id, double[] designBounds) {
        if (shown == null) {
            return null;
        }
        Component c = shown.components.get(id);
        if (c == null) {
            DNode holder = holder(shownRoot(), designBounds);
            c = holder == null ? null : shown.components.get(holder.id);
        }
        return c;
    }

    private DNode shownRoot() {
        return shown != null && shown.variant != null ? shown.variant.root : variant() == null ? null : variant().root;
    }

    private DNode holder(DNode n, double[] b) {
        if (n == null || shown == null) {
            return null;
        }
        double cx = b[0] + b[2] / 2;
        double cy = b[1] + b[3] / 2;
        if (cx < n.x || cy < n.y || cx > n.right() || cy > n.bottom()) {
            return null;
        }
        for (int i = 0; i < n.children.size(); i++) {
            DNode d = holder(n.children.get(i), b);
            if (d != null) {
                return d;
            }
        }
        return shown.components.containsKey(n.id) ? n : null;
    }

    private void pickDesign(double x, double y) {
        ImportSession.Variant v = variant();
        if (v == null) {
            return;
        }
        double[] p = {x / designScale, y / designScale, 0, 0};
        DNode n = holder(v.root, p);
        if (n == null) {
            n = deepest(v.root, p[0], p[1]);
        }
        if (n != null) {
            select(n.id);
        }
    }

    private static DNode deepest(DNode n, double x, double y) {
        if (x < n.x || y < n.y || x > n.right() || y > n.bottom()) {
            return null;
        }
        for (int i = 0; i < n.children.size(); i++) {
            DNode d = deepest(n.children.get(i), x, y);
            if (d != null) {
                return d;
            }
        }
        return n;
    }

    private void refreshCode() {
        ImportSession s = service.getSession();
        ImportSession.Variant v = variant();
        DNode n = v == null || selected == null ? null : find(v.root, selected);
        CodeCard.fill(codeCard, s == null ? null : s.getCode(), n);
        fold(codeCard, codeOpen, () -> {
            codeOpen = !codeOpen;
            refreshCode();
            revalidate();
        });
    }

    /// Turns a card's title into a header that opens and closes the card, so the column
    /// shows what is under review and the details only on request.
    private static void fold(Container card, boolean open, Runnable toggle) {
        Component first = card.getComponentCount() == 0 ? null : card.getComponentAt(0);
        if (!(first instanceof Label)) {
            return;
        }
        Label title = (Label) first;
        Button head = new Button(title.getText(), "WorkbenchCardTitle");
        FontImage.setMaterialIcon(head, open ? FontImage.MATERIAL_EXPAND_LESS : FontImage.MATERIAL_EXPAND_MORE);
        head.setTextPosition(Component.LEFT);
        head.addActionListener(e -> toggle.run());
        card.replace(title, head, null);
        for (int i = 1; i < card.getComponentCount(); i++) {
            card.getComponentAt(i).setHidden(!open);
        }
    }

    private void refreshInspector() {
        inspector.removeAll();
        ImportSession.Variant v = variant();
        DNode n = v == null || selected == null ? null : find(v.root, selected);
        if (n == null) {
            inspector.add(new Label("Element", "WorkbenchCardTitle"));
            inspector.add(new SpanLabel(selected == null ? "Click an element in either picture."
                    : "This element is not in the form: it was left out or merged into a picture.", "WorkbenchHint"));
            return;
        }
        inspector.add(new Label(n.name == null ? n.id : n.name, "WorkbenchCardTitle"));
        inspector.add(new SpanLabel(n.reason == null ? "" : "Read as " + Text.lower(n.role.name()) + ": " + n.reason,
                "WorkbenchHint"));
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
        uiid.setUIID("WorkbenchField");
        uiid.addActionListener(e -> override(n.id, "uiid", uiid.getText()));
        Button leaveOut = new Button("Leave it out", "WorkbenchButton");
        FontImage.setMaterialIcon(leaveOut, FontImage.MATERIAL_VISIBILITY_OFF);
        leaveOut.addActionListener(e -> override(n.id, "excluded", Boolean.TRUE));
        inspector.add(new Label("Kind", "WorkbenchFieldLabel")).add(role);
        inspector.add(new Label("Layout", "WorkbenchFieldLabel")).add(layout);
        inspector.add(new Label("UIID", "WorkbenchFieldLabel")).add(uiid);
        inspector.add(new Label((int) n.w + " x " + (int) n.h + " at " + (int) n.x + ", " + (int) n.y, "WorkbenchHint"));
        if (n != v.root) { // NOPMD CompareObjectsWithEquals - identity
            inspector.add(FlowLayout.encloseIn(leaveOut));
            wrong(n);
        }
    }

    /// "Converted wrong?": the hints a person gives for an element the import got wrong. A
    /// picture of it, or its layers back; its kind is the combo above. The mark itself, with
    /// a note, is an override, so it is raised as an issue on every run (and an LLM driving
    /// the import sees it) until it is cleared.
    private void wrong(DNode n) {
        ImportSession s = service.getSession();
        ImportSession.Override o = s == null ? null : s.overrides.get(n.id);
        String flag = o == null ? null : o.flag;
        inspector.add(new Label("Converted wrong?", "WorkbenchFieldLabel"));
        Button picture = new Button(n.rasterize ? "Build it from its layers" : "Use a picture of it", "WorkbenchButton");
        FontImage.setMaterialIcon(picture, n.rasterize ? FontImage.MATERIAL_LAYERS : FontImage.MATERIAL_IMAGE);
        picture.setTooltip(n.rasterize ? "Make components of what is inside it" : "Draw it exactly as designed, as one image");
        picture.addActionListener(e -> override(n.id, "rasterize", Boolean.valueOf(!n.rasterize)));
        TextField note = new TextField(flag == null ? "" : flag, "What is wrong (optional)", 20, TextField.ANY);
        note.setUIID("WorkbenchField");
        Button mark = new Button(flag == null ? "Mark as wrong" : "Clear the mark", "WorkbenchButton");
        FontImage.setMaterialIcon(mark, flag == null ? FontImage.MATERIAL_FLAG : FontImage.MATERIAL_CHECK);
        mark.addActionListener(e -> override(n.id, "flag", flag == null ? note.getText() : Boolean.FALSE));
        note.addActionListener(e -> {
            if (flag != null) {
                override(n.id, "flag", note.getText());
            }
        });
        inspector.add(FlowLayout.encloseIn(picture));
        inspector.add(note);
        inspector.add(FlowLayout.encloseIn(mark));
    }

    /// How the form adapts, changed here and seen at once in the form beside it.
    private void refreshResponsive() {
        fillResponsive();
        fold(responsive, responsiveOpen, () -> {
            responsiveOpen = !responsiveOpen;
            refreshResponsive();
            revalidate();
        });
    }

    private void fillResponsive() {
        responsive.removeAll();
        ImportSession s = service.getSession();
        responsive.add(new Label("Responsive", "WorkbenchCardTitle"));
        if (s == null) {
            return;
        }
        com.codename1.ui.CheckBox fill = new com.codename1.ui.CheckBox("Wide components stretch");
        fill.setUIID("WorkbenchCheck");
        fill.setSelected(s.fillWidth);
        fill.addActionListener(e -> option("fillWidth", Boolean.valueOf(fill.isSelected())));
        com.codename1.ui.CheckBox scroll = new com.codename1.ui.CheckBox("Content scrolls");
        scroll.setUIID("WorkbenchCheck");
        scroll.setSelected(s.scrollable);
        scroll.addActionListener(e -> option("scrollable", Boolean.valueOf(scroll.isSelected())));
        responsive.add(fill).add(scroll);
        responsive.add(numberRow("Content max width", s.maxContentWidthDp, "maxContentWidthDp",
                "Content is centred and no wider than this on large screens"));
        if (s.variants.size() > 1) {
            responsive.add(new SpanLabel("Breakpoints: the form switches arrangement at these widths.", "WorkbenchHint"));
            boolean tab = false;
            boolean desk = false;
            for (ImportSession.Variant v : s.variants) {
                tab |= v.kind == ImportSession.Kind.TABLET;
                desk |= v.kind == ImportSession.Kind.DESKTOP;
            }
            if (tab) {
                responsive.add(numberRow("Tablet from", s.tabletBreakpointDp, "tabletBreakpointDp", null));
            }
            if (desk) {
                responsive.add(numberRow("Desktop from", s.desktopBreakpointDp, "desktopBreakpointDp", null));
            }
        }
    }

    private Container numberRow(String label, int value, String key, String tip) {
        TextField f = new TextField(String.valueOf(value), label, 5, TextField.NUMERIC);
        f.setUIID("WorkbenchField");
        f.setName(key);
        if (tip != null) {
            f.setTooltip(tip);
        }
        f.setDoneListener(e -> {
            try {
                option(key, Integer.valueOf(Integer.parseInt(f.getText().trim())));
            } catch (NumberFormatException ex) {
                f.setText(String.valueOf(value));
            }
        });
        Container row = BorderLayout.centerEastWest(new Label(label, "WorkbenchGuideText"),
                FlowLayout.encloseIn(f, new Label("dp", "WorkbenchHint")), null);
        row.setUIID("Container");
        return row;
    }

    /// Changes one responsive option and runs the stages again; overrides survive.
    void option(String key, Object value) {
        Map<String, Object> set = new LinkedHashMap<String, Object>();
        set.put(key, value);
        Map<String, Object> a = new LinkedHashMap<String, Object>();
        a.put("set", set);
        if (report(service.call("options", a)) && report(service.call("run", null))) {
            refreshAll();
        }
    }

    private void override(String node, String key, Object value) {
        Map<String, Object> a = new LinkedHashMap<String, Object>();
        a.put("node", node);
        a.put(key, value);
        if (report(service.call("set", a))) {
            refreshAll();
        }
    }

    /// The open issues in the order the guide walks them: what most likely needs a change
    /// first, notes about faithful compromises last.
    List<Issue> walk() {
        List<Issue> out = new ArrayList<Issue>();
        ImportSession s = service.getSession();
        if (s == null) {
            return out;
        }
        Issue.Severity[] order = {Issue.Severity.WARNING, Issue.Severity.TODO, Issue.Severity.INFO};
        for (int k = 0; k < order.length; k++) {
            for (Issue is : s.getIssues()) {
                if (!is.resolved && is.severity == order[k]) {
                    out.add(is);
                }
            }
        }
        return out;
    }

    private String firstOpen() {
        List<Issue> w = walk();
        return w.isEmpty() ? null : w.get(0).id;
    }

    /// Shows an issue in the guide and selects the element it is about.
    void guideTo(String issueId) {
        current = issueId;
        Issue is = issue(issueId);
        if (is != null && is.nodeId != null) {
            selected = is.nodeId;
            refreshLayers();
            refreshInspector();
            refreshCode();
            mark();
        }
        refreshGuide();
        refreshChecklist();
        revalidate();
    }

    String current() {
        return current;
    }

    private Issue issue(String id) {
        ImportSession s = service.getSession();
        if (s == null || id == null) {
            return null;
        }
        for (Issue is : s.getIssues()) {
            if (is.id.equals(id)) {
                return is;
            }
        }
        return null;
    }

    private void refreshGuide() {
        guide.removeAll();
        List<Issue> w = walk();
        Issue is = issue(current);
        int at = is == null ? -1 : w.indexOf(is);
        if (w.isEmpty()) {
            guide.add(new Label("Nothing left to review", "WorkbenchCardTitle"));
            guide.add(new SpanLabel("Every issue was accepted or fixed. Go on to write the form.", "WorkbenchHint"));
            return;
        }
        if (at < 0) {
            is = w.get(0);
            current = is.id;
            at = 0;
        }
        Label chip = new Label(Text.lower(is.severity.name()), "WorkbenchChip" + Text.lower(is.severity.name()));
        Container head = BorderLayout.centerEastWest(new Label((at + 1) + " of " + w.size() + " to review",
                "WorkbenchCardTitle"), chip, null);
        head.setUIID("Container");
        guide.add(head);
        guide.add(new SpanLabel(is.message, "WorkbenchGuideText"));
        if (is.fix != null) {
            guide.add(new SpanLabel(is.fix, "WorkbenchHint"));
        }
        if (is.nodeId == null) {
            guide.add(new SpanLabel("About the whole design, not one element.", "WorkbenchHint"));
        }
        final int index = at;
        final Issue shownIssue = is;
        Button prev = new Button("", "WorkbenchIcon");
        FontImage.setMaterialIcon(prev, FontImage.MATERIAL_CHEVRON_LEFT);
        prev.setEnabled(index > 0);
        prev.addActionListener(e -> guideTo(w.get(index - 1).id));
        Button next = new Button("", "WorkbenchIcon");
        FontImage.setMaterialIcon(next, FontImage.MATERIAL_CHEVRON_RIGHT);
        next.setEnabled(index < w.size() - 1);
        next.addActionListener(e -> guideTo(w.get(index + 1).id));
        Button fine = new Button("Fine as is", "WorkbenchPrimary");
        FontImage.setMaterialIcon(fine, FontImage.MATERIAL_CHECK);
        fine.addActionListener(e -> acceptAndAdvance(shownIssue, w, index));
        guide.add(BorderLayout.centerEastWest(FlowLayout.encloseIn(fine), FlowLayout.encloseRight(prev, next), null));
        List<Object[]> alt = alternatives(is);
        if (!alt.isEmpty()) {
            guide.add(new Label("Or try", "WorkbenchFieldLabel"));
            Container tries = new Container(new FlowLayout(), "Container");
            for (Object[] a : alt) {
                final String key = (String) a[1];
                final Object value = a[2];
                final String node = is.nodeId;
                Button b = new Button((String) a[0], "WorkbenchButton");
                b.setTooltip((String) a[3]);
                b.addActionListener(e -> {
                    resolve(shownIssue.id);
                    override(node, key, value);
                    select(node);
                    guideTo(firstOpen());
                });
                tries.add(b);
            }
            guide.add(tries);
        }
        int notes = 0;
        for (Issue o : w) {
            if (o.severity == Issue.Severity.INFO) {
                notes++;
            }
        }
        if (notes > 1) {
            Button all = new Button("Accept all " + notes + " notes", "WorkbenchLink");
            all.addActionListener(e -> acceptNotes());
            guide.add(all);
        }
    }

    /// Other ways to settle an issue, each one change to its element: {label, key, value,
    /// what it does}. A doubt about what an element is offers the other likely kinds; an
    /// effect CSS cannot draw offers a picture of it; something left out offers it back.
    List<Object[]> alternatives(Issue is) {
        List<Object[]> out = new ArrayList<Object[]>();
        ImportSession.Variant v = variant();
        DNode n = v == null || is == null || is.nodeId == null ? null : find(v.root, is.nodeId);
        if (n == null) {
            return out;
        }
        String k = is.kind == null ? "" : is.kind;
        if (k.equals("low-confidence-role") || k.equals("classify")) {
            DNode.Role[] likely = {DNode.Role.BUTTON, DNode.Role.LABEL, DNode.Role.TEXT_FIELD, DNode.Role.IMAGE,
                DNode.Role.CARD, DNode.Role.CONTAINER};
            for (DNode.Role r : likely) {
                if (r != n.role) {
                    String name = Text.lower(r.name()).replace('_', ' ');
                    out.add(new Object[]{"It's a " + name, "role", Text.lower(r.name()),
                        "Build it as a " + name + " instead of a " + Text.lower(n.role.name()).replace('_', ' ')});
                }
            }
        } else if (k.equals("flattened")) {
            out.add(new Object[]{"Keep its layers", "rasterize", Boolean.FALSE,
                "Build it from components rather than one picture"});
        } else if (k.equals("chrome") || k.equals("device-skin")) {
            out.add(new Object[]{"Keep it in the form", "excluded", Boolean.FALSE, "It is part of the app, not the phone"});
        } else if (k.equals("uneven-spacing") || k.equals("misaligned")) {
            out.add(new Object[]{"Keep exact positions", "layout", "layered",
                "Place the children where the design has them instead of in a row or column"});
        } else if (!n.rasterize && n != v.root) { // NOPMD CompareObjectsWithEquals - identity
            // Anything CSS draws only approximately (a clip, a blend, a gradient, an effect).
            out.add(new Object[]{"Use a picture of it", "rasterize", Boolean.TRUE,
                "Draw it exactly as designed, as an image; it stops being editable components"});
        }
        if (n != v.root && !k.equals("chrome") && !k.equals("device-skin")) { // NOPMD CompareObjectsWithEquals - identity
            out.add(new Object[]{"Leave it out", "excluded", Boolean.TRUE, "Remove it from the form"});
        }
        return out;
    }

    private void acceptAndAdvance(Issue is, List<Issue> w, int index) {
        String after = index + 1 < w.size() ? w.get(index + 1).id : null;
        resolve(is.id);
        guideTo(after);
    }

    /// Accepts every open note: the faithful compromises (a shadow as an elevation, a mask as
    /// a picture) that are rarely worth a change, so the walk is left with what is.
    void acceptNotes() {
        for (Issue is : walk()) {
            if (is.severity == Issue.Severity.INFO) {
                resolve(is.id);
            }
        }
        guideTo(firstOpen());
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
            // Wrapped, never cut off: the whole message is the point of the row.
            SpanButton row = new SpanButton(is.message);
            row.setUIID("Container");
            row.setTextUIID(is.id.equals(current) ? "WorkbenchIssueOn"
                    : is.resolved ? "WorkbenchIssueDone" : "WorkbenchIssue" + Text.lower(is.severity.name()));
            row.setTooltip(is.fix == null ? is.message : is.message + "\n" + is.fix);
            // The column stays where it is: the row lights up and the guide above it shows
            // the issue, so the person never loses the place they clicked.
            row.addActionListener(e -> guideTo(is.id));
            checklist.add(row);
        }
    }

    private void resolve(String id) {
        Map<String, Object> a = new LinkedHashMap<String, Object>();
        a.put("issue", id);
        report(service.call("resolve", a));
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

    /// The design picture and the form picture, for tests and screenshots.
    FitView designView() {
        return design;
    }

    LiveView liveView() {
        return live;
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

    /// Whether a picture pane has something drawn in it.
    static boolean hasPicture(FitView v) {
        Image i = v.getImage();
        return i != null && i.getWidth() > 0;
    }
}
