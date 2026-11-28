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

import com.codename1.io.Preferences;
import com.codename1.ui.Button;
import com.codename1.ui.CN;
import com.codename1.ui.ComboBox;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.FontImage;
import com.codename1.ui.Graphics;
import com.codename1.ui.Label;
import com.codename1.ui.TextField;
import com.codename1.ui.geom.Dimension;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.layouts.FlowLayout;
import com.codename1.ui.layouts.LayeredLayout;

import java.util.Map;

/// The form as it runs: the real components, at the real size of a screen, scrolling and
/// answering clicks. The screen is any size: pick a device, type one, or drag the edges and
/// watch the form re-arrange as it would on a device that size, switching to the tablet or
/// desktop arrangement as it crosses a breakpoint.
///
/// Two modes, because a click either uses the form or asks what an element became:
/// Interact passes clicks to the form, Inspect selects the element under the pointer.
/// Fit shows a picture of the whole form scaled into the pane, for a long page or a wide one.
final class LiveView extends Container {
    /// A screen size to try: a name, and width by height in dp.
    static final String[] DEVICES = {"Small phone", "Phone", "Large phone", "Tablet", "Tablet landscape", "Laptop",
        "Desktop", "Wide desktop"};
    static final int[][] SIZES = {{360, 640}, {390, 844}, {430, 932}, {820, 1180}, {1180, 820}, {1280, 800},
        {1440, 900}, {1920, 1080}};
    static final String PREF_W = "designimport.viewW";
    static final String PREF_H = "designimport.viewH";
    static final int MIN_DP = 240;
    static final int MAX_DP = 2560;

    /// Builds the live form for a width, and tells which component a node became.
    interface Host {
        Preview build(int widthDp);

        /// The arrangement a screen this wide shows, without building it.
        ImportSession.Variant variantAt(int widthDp);

        void picked(String nodeId);

        void rebuilt();
    }

    private final Host host;
    private final ComboBox<String> device = new ComboBox<String>();
    private Container controls;
    private final TextField widthField = new TextField("", "W", 5, TextField.NUMERIC);
    private final TextField heightField = new TextField("", "H", 5, TextField.NUMERIC);
    private final Button inspect = new Button("Inspect", "WorkbenchSegmentOn");
    private final Button interact = new Button("Interact", "WorkbenchSegment");
    private final Button fit = new Button("Fit", "WorkbenchSegment");
    private final Viewport viewport = new Viewport();
    private final Cover cover = new Cover();
    /// Scrolls when the screen is bigger than the pane, but the form inside lays out at its
    /// own screen size: inside a scrolling parent a container otherwise takes its preferred
    /// size, so text ran past the screen's edge and a long form never scrolled itself.
    private final Container stage = new Stage();

    private static final class Stage extends Container {
        Stage() {
            super(new FlowLayout(Component.CENTER), "WorkbenchViewStage");
        }

        @Override
        protected boolean constrainWidthWhenScrollable() {
            return true;
        }

        @Override
        protected boolean constrainHeightWhenScrollable() {
            return true;
        }
    }
    private final FitView picture = new FitView();
    private final Container body = new Container(new BorderLayout());
    private int widthDp;
    private int heightDp;
    private boolean inspecting = true;
    private boolean fitting;
    private Preview shown;
    private Component marked;
    private boolean updating;

    LiveView(Host host) {
        super(new BorderLayout(), "WorkbenchCanvas");
        this.host = host;
        widthDp = clamp(Preferences.get(PREF_W, 390));
        heightDp = clamp(Preferences.get(PREF_H, 844));
        for (int i = 0; i < DEVICES.length; i++) {
            device.addItem(DEVICES[i] + "  " + SIZES[i][0] + " x " + SIZES[i][1]);
        }
        device.addItem("Custom");
        device.addActionListener(e -> {
            if (updating) {
                return;
            }
            int i = device.getSelectedIndex();
            if (i >= 0 && i < DEVICES.length) {
                resize(SIZES[i][0], SIZES[i][1], true);
            }
        });
        widthField.setUIID("WorkbenchField");
        heightField.setUIID("WorkbenchField");
        widthField.setTooltip("Screen width in dp");
        heightField.setTooltip("Screen height in dp");
        widthField.setDoneListener(e -> typed());
        heightField.setDoneListener(e -> typed());
        Button swap = new Button("", "WorkbenchIcon");
        FontImage.setMaterialIcon(swap, FontImage.MATERIAL_SCREEN_ROTATION);
        swap.setTooltip("Turn the screen");
        swap.addActionListener(e -> resize(heightDp, widthDp, true));
        inspect.setTooltip("A click selects the element under it");
        interact.setTooltip("Clicks, typing and scrolling go to the form");
        fit.setTooltip("A picture of the whole form, scaled to the pane");
        inspect.addActionListener(e -> mode(true, false));
        interact.addActionListener(e -> mode(false, false));
        fit.addActionListener(e -> mode(inspecting, !fitting));
        Label x = new Label("x", "WorkbenchFieldLabel");
        widthField.setColumns(4);
        heightField.setColumns(4);
        // One row the host puts above the design and the form together, so neither pane
        // starts lower than the other and the two can be read side by side.
        controls = new Container(row(Component.RIGHT));
        controls.addAll(device, swap, widthField, x, heightField, inspect, interact, fit);
        controls.setUIID("WorkbenchViewBar");

        viewport.setLayout(new LayeredLayout());
        Handle right = new Handle(true, false);
        Handle bottom = new Handle(false, true);
        Handle corner = new Handle(true, true);
        Container column = new Container(new BorderLayout());
        column.add(BorderLayout.CENTER, viewport);
        column.add(BorderLayout.EAST, right);
        column.add(BorderLayout.SOUTH, BorderLayout.centerEastWest(bottom, corner, null));
        stage.add(column);
        stage.setScrollableX(true);
        stage.setScrollableY(true);
        picture.setPicker((px, py) -> pickAt(px, py, false));
        body.add(BorderLayout.CENTER, stage);
        add(BorderLayout.CENTER, body);
        syncFields();
    }

    /// The device, size and click-mode controls, for the host's toolbar.
    Container controls() {
        return controls;
    }

    int getWidthDp() {
        return widthDp;
    }

    int getHeightDp() {
        return heightDp;
    }

    Preview getShown() {
        return shown;
    }

    boolean isFitting() {
        return fitting;
    }

    Component getMarked() {
        return marked;
    }

    boolean isInspecting() {
        return inspecting;
    }

    /// Builds the form again, at the current size.
    void refresh() {
        Preview p = host.build(widthDp);
        show(p);
    }

    private void show(Preview p) {
        shown = p;
        viewport.removeAll();
        if (p != null && p.root != null) {
            p.root.remove();
            viewport.add(p.root);
        }
        viewport.add(cover);
        cover.setVisible(inspecting);
        if (fitting) {
            showPicture();
        }
        host.rebuilt();
    }

    /// Sets the screen size in dp. `rebuild` builds the form anew (the content cap and the
    /// arrangement are chosen for a width); without it the same components lay out again,
    /// which is what a drag does until the pointer is let go.
    void resize(int w, int h, boolean rebuild) {
        w = clamp(w);
        h = clamp(h);
        if (w == widthDp && h == heightDp && !rebuild) {
            return;
        }
        widthDp = w;
        heightDp = h;
        Preferences.set(PREF_W, w);
        Preferences.set(PREF_H, h);
        syncFields();
        ImportSession.Variant was = shown == null ? null : shown.variant;
        Preview next = rebuild ? host.build(w) : null;
        if (next == null && was != null && host.variantAt(w) != was) { // NOPMD CompareObjectsWithEquals - same variant
            // Crossing a breakpoint mid-drag shows the other arrangement at once.
            next = host.build(w);
        }
        if (next != null) {
            show(next);
        }
        viewport.setShouldCalcPreferredSize(true);
        if (fitting) {
            showPicture();
        }
        revalidateLater();
    }

    private void typed() {
        int w = parse(widthField.getText(), widthDp);
        int h = parse(heightField.getText(), heightDp);
        resize(w, h, true);
    }

    private static int parse(String s, int def) {
        try {
            return Integer.parseInt(s.trim());
        } catch (NumberFormatException ex) {
            return def;
        }
    }

    private void syncFields() {
        updating = true;
        try {
            widthField.setText(String.valueOf(widthDp));
            heightField.setText(String.valueOf(heightDp));
            int match = DEVICES.length;
            for (int i = 0; i < DEVICES.length; i++) {
                if (SIZES[i][0] == widthDp && SIZES[i][1] == heightDp) {
                    match = i;
                }
            }
            device.setSelectedIndex(match);
        } finally {
            updating = false;
        }
    }

    static int clamp(int dp) {
        return Math.max(MIN_DP, Math.min(MAX_DP, dp));
    }

    void mode(boolean inspectMode, boolean fitMode) {
        inspecting = inspectMode;
        fitting = fitMode;
        inspect.setUIID(inspectMode ? "WorkbenchSegmentOn" : "WorkbenchSegment");
        interact.setUIID(inspectMode ? "WorkbenchSegment" : "WorkbenchSegmentOn");
        fit.setUIID(fitMode ? "WorkbenchSegmentOn" : "WorkbenchSegment");
        cover.setVisible(inspectMode);
        body.removeAll();
        if (fitMode) {
            showPicture();
            body.add(BorderLayout.CENTER, picture);
        } else {
            body.add(BorderLayout.CENTER, stage);
        }
        revalidateLater();
    }

    /// The whole form as a picture: the screen's width, and its full height when the form is
    /// longer than the screen.
    private void showPicture() {
        if (shown == null || shown.root == null) {
            picture.setImage(null);
            return;
        }
        double px = Fidelity.dpPixels();
        int w = (int) Math.round(widthDp * px);
        int h = (int) Math.round(heightDp * px);
        int full = Math.max(h, shown.root.getPreferredH());
        Preview copy = host.build(widthDp);
        picture.setImage(copy.snapshot(Math.max(1, w), Math.max(1, Math.min(full, 6000))));
        picture.setMark(marked == null ? null : rectIn(marked, copy, findId(marked)));
    }

    private double[] rectIn(Component c, Preview p, String id) {
        Component k = id == null || p == null ? null : p.components.get(id);
        if (k == null || p.root == null) {
            return new double[0];
        }
        return new double[]{k.getAbsoluteX() - p.root.getAbsoluteX(), k.getAbsoluteY() - p.root.getAbsoluteY(),
            k.getWidth(), k.getHeight()};
    }

    private String findId(Component c) {
        if (shown == null || c == null) {
            return null;
        }
        for (Map.Entry<String, Component> e : shown.components.entrySet()) {
            if (e.getValue() == c) { // NOPMD CompareObjectsWithEquals - the same component
                return e.getKey();
            }
        }
        return null;
    }

    /// Outlines the component a node became; null clears the outline.
    void mark(Component c) {
        marked = c;
        if (c != null && !fitting) {
            // Scroll the form's own scrolling container so the element is in view.
            Container p = c.getParent();
            while (p != null && p != viewport) { // NOPMD CompareObjectsWithEquals - walking up to the viewport
                if (p.isScrollableY() || p.isScrollableX()) {
                    p.scrollComponentToVisible(c);
                    break;
                }
                p = p.getParent();
            }
            stage.scrollComponentToVisible(viewport);
        }
        if (fitting) {
            showPicture();
        }
        viewport.repaint();
    }

    /// The smallest built component under a point, in viewport pixels (live) or picture
    /// pixels (fit), reported to the host as its node id.
    private void pickAt(double x, double y, boolean live) {
        Preview p = shown;
        if (p == null || p.root == null) {
            return;
        }
        Preview in = live ? p : host.build(widthDp);
        if (!live) {
            double px = Fidelity.dpPixels();
            in.snapshot((int) Math.round(widthDp * px), Math.max((int) Math.round(heightDp * px), p.root.getPreferredH()));
        }
        String best = null;
        double area = Double.MAX_VALUE;
        for (Map.Entry<String, Component> e : in.components.entrySet()) {
            Component c = e.getValue();
            if (!c.isVisible() || c.getWidth() <= 0) {
                continue;
            }
            double cx = c.getAbsoluteX() - in.root.getAbsoluteX();
            double cy = c.getAbsoluteY() - in.root.getAbsoluteY();
            double a = (double) c.getWidth() * c.getHeight();
            if (x >= cx && y >= cy && x <= cx + c.getWidth() && y <= cy + c.getHeight() && a < area) {
                area = a;
                best = e.getKey();
            }
        }
        if (best != null) {
            host.picked(best);
        }
    }

    /// A row whose items are centred on one line. FlowLayout's vertical alignment places the
    /// whole row in its container; only valign-by-row centres a short button beside a taller
    /// field, which is what a toolbar needs.
    static FlowLayout row(int align) {
        FlowLayout f = new FlowLayout(align, Component.CENTER);
        f.setValignByRow(true);
        return f;
    }

    /// Holds the form at exactly the screen size, and outlines the selected element over it.
    final class Viewport extends Container {
        Viewport() {
            setUIID("WorkbenchViewport");
        }

        @Override
        protected Dimension calcPreferredSize() {
            double px = Fidelity.dpPixels();
            return new Dimension((int) Math.round(widthDp * px), (int) Math.round(heightDp * px));
        }

        @Override
        public void paint(Graphics g) {
            super.paint(g);
            Component c = marked;
            if (c == null || !c.isVisible() || c.getWidth() <= 0) {
                return;
            }
            int x = c.getAbsoluteX() - getAbsoluteX() + getX();
            int y = c.getAbsoluteY() - getAbsoluteY() + getY();
            int[] clip = g.getClip();
            g.clipRect(getX(), getY(), getWidth(), getHeight());
            FitView.spotlight(g, new double[]{1, 0, 0}, new double[]{x, y, c.getWidth(), c.getHeight()},
                    getX(), getY(), getWidth(), getHeight());
            g.setClip(clip);
        }
    }

    /// Lies over the form in Inspect mode and turns a click into a selection.
    final class Cover extends Component {
        Cover() {
            setUIID("Container");
            setFocusable(false);
        }

        @Override
        public void pointerReleased(int x, int y) {
            super.pointerReleased(x, y);
            pickAt(x - viewport.getAbsoluteX(), y - viewport.getAbsoluteY(), true);
        }

        @Override
        protected Dimension calcPreferredSize() {
            return new Dimension(1, 1);
        }
    }

    /// An edge or the corner of the screen, dragged to resize it.
    final class Handle extends Component {
        private final boolean horizontal;
        private final boolean vertical;
        private int startX;
        private int startY;
        private int startW;
        private int startH;

        Handle(boolean horizontal, boolean vertical) {
            this.horizontal = horizontal;
            this.vertical = vertical;
            setUIID("WorkbenchHandle");
            setFocusable(false);
            setTooltip(horizontal && vertical ? "Drag to resize the screen" : horizontal ? "Drag to change the width"
                    : "Drag to change the height");
        }

        @Override
        public void pointerPressed(int x, int y) {
            startX = x;
            startY = y;
            startW = widthDp;
            startH = heightDp;
        }

        @Override
        public void pointerDragged(int x, int y) {
            double px = Fidelity.dpPixels();
            int w = horizontal ? (int) Math.round(startW + (x - startX) / px) : widthDp;
            int h = vertical ? (int) Math.round(startH + (y - startY) / px) : heightDp;
            resize(w, h, false);
        }

        @Override
        public void pointerReleased(int x, int y) {
            resize(widthDp, heightDp, true);
        }

        @Override
        protected Dimension calcPreferredSize() {
            int s = CN.convertToPixels(2.5f);
            return new Dimension(s, s);
        }

        @Override
        public void paint(Graphics g) {
            super.paint(g);
            g.setColor(0x8a919c);
            int cx = getX() + getWidth() / 2;
            int cy = getY() + getHeight() / 2;
            int r = Math.max(2, CN.convertToPixels(0.6f));
            if (horizontal && !vertical) {
                g.fillRect(cx - 1, cy - r * 3, 2, r * 6);
            } else if (vertical && !horizontal) {
                g.fillRect(cx - r * 3, cy - 1, r * 6, 2);
            } else {
                g.fillRect(cx - r, cy - r, r * 2, r * 2);
            }
        }
    }
}
