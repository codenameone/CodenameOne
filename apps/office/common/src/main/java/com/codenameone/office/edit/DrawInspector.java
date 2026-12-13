/*
 * Copyright (c) 2012, Codename One and/or its affiliates. All rights reserved.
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
package com.codenameone.office.edit;

import com.codename1.art.ArtDocument;
import com.codename1.art.ArtEditor;
import com.codename1.art.ArtModel;
import com.codename1.art.ArtNode;
import com.codename1.art.ArtPaint;
import com.codename1.art.GroupNode;
import com.codename1.art.Matrix;
import com.codename1.art.ShapeNode;
import com.codename1.art.SolidPaint;
import com.codename1.art.StrokeStyle;
import com.codename1.art.TextNode;
import com.codename1.art.TextRun;
import com.codename1.art.effects.Effect;
import com.codename1.art.effects.Effects;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.FontImage;
import com.codename1.ui.Label;
import com.codenameone.office.commands.CommandSet;
import com.codenameone.office.ui.InspectorPane;

import java.util.ArrayList;
import java.util.List;

/// The drawing's inspector, docked at the right of the canvas as Keynote docks its Format
/// sidebar. Its tabs follow the selection: the canvas when nothing is selected, and the style,
/// text and arrangement of what is. A control with a drawing command behind it runs that
/// command, so the inspector, the menus, macros and the MCP tools change the drawing the same
/// way; the rest write through the `ArtModel` as one step of its undo. Every control reads the
/// model back after any change, undo included. It takes the place of the editor's own
/// Properties list, which it hides while it shows, and leaves the layers where they are.
final class DrawInspector extends InspectorPane {
    static final String FORMAT = "Format";

    static final String CANVAS = "Canvas";
    static final String STYLE = "Style";
    static final String TEXT = "Text";
    static final String ARRANGE = "Arrange";

    private static final String[] PANES = {FORMAT};
    private static final char[] PANE_ICONS = {FontImage.MATERIAL_BRUSH};
    private static final String[] PANE_IDS = {"view.format"};

    private final ArtEditor editor;
    private final ArtModel model;

    private DrawInspector(ArtEditor editor) {
        super("draw", PANES, PANE_ICONS, PANE_IDS);
        this.editor = editor;
        this.model = editor.getModel();
        setPalette(DeckCommands.colorNames(), DocHome.COLORS);
        model.addArtListener((m, contentChanged) -> refresh());
    }

    /// Makes the inspector of a drawing and adds its Format pane's command, which the tool bar,
    /// the View menu and Ctrl+Alt+I toggle. Register it after the drawing's own commands, which
    /// its controls run.
    ///
    /// #### Parameters
    ///
    /// - `set`: the drawing's commands
    /// - `editor`: the drawing editor
    ///
    /// #### Returns
    ///
    /// the inspector, not yet docked
    static DrawInspector register(CommandSet set, ArtEditor editor) {
        DrawInspector in = new DrawInspector(editor);
        in.register(set);
        // Layers beside the inspector crush the canvas in a narrow window: fold them
        in.setCrowding(() -> editor.setPanelsVisible(false));
        return in;
    }

    @Override
    public void show(String p, String t) {
        super.show(p, t);
        editorProperties(false);
    }

    @Override
    public void close() {
        super.close();
        editorProperties(true);
    }

    // the editor's Properties heading and list; the Format pane replaces them while it shows
    private void editorProperties(boolean show) {
        Component list = editor.getInspector();
        Container side = list.getParent();
        if (side == null) {
            return;
        }
        int at = side.getComponentIndex(list);
        list.setHidden(!show);
        list.setVisible(show);
        if (at > 0) {
            Component head = side.getComponentAt(at - 1);
            if (head instanceof Label) {
                head.setHidden(!show);
                head.setVisible(show);
            }
        }
        side.revalidate();
    }

    // ---------------------------------------------------------------- what is selected

    private List<ArtNode> selection() {
        return new ArrayList<ArtNode>(model.getSelection());
    }

    private List<ShapeNode> shapes() {
        List<ShapeNode> out = new ArrayList<ShapeNode>();
        for (ArtNode n : model.getSelection()) {
            if (n instanceof ShapeNode) {
                out.add((ShapeNode) n);
            }
        }
        return out;
    }

    private List<TextNode> texts() {
        List<TextNode> out = new ArrayList<TextNode>();
        for (ArtNode n : model.getSelection()) {
            if (n instanceof TextNode) {
                out.add((TextNode) n);
            }
        }
        return out;
    }

    @Override
    protected List<String> tabsFor(String p) {
        List<String> out = new ArrayList<String>();
        List<ArtNode> sel = model.getSelection();
        if (sel.isEmpty()) {
            out.add(CANVAS);
            return out;
        }
        out.add(STYLE);
        if (texts().size() == sel.size()) {
            out.add(TEXT);
        }
        out.add(ARRANGE);
        return out;
    }

    @Override
    protected String contentKey() {
        StringBuilder key = new StringBuilder();
        for (ArtNode n : model.getSelection()) {
            key.append('|').append(n.getId()).append(':').append(n.getClass().getName());
        }
        return key.toString();
    }

    @Override
    protected void buildTab(String tab) {
        if (STYLE.equals(tab)) {
            stylePane();
        } else if (TEXT.equals(tab)) {
            textPane();
        } else if (ARRANGE.equals(tab)) {
            arrangePane();
        } else {
            canvasPane();
        }
    }

    @Override
    protected String unitOf(String name, String label) {
        String u = super.unitOf(name, label);
        if (u != null) {
            return u;
        }
        return "arrange.rotation".equals(name) ? "deg" : null;
    }

    private interface Of {
        float of(ArtNode n);
    }

    // one number the whole selection shares, or null; nodes answering NaN do not take part
    private Float common(List<? extends ArtNode> nodes, Of of) {
        Float v = null;
        for (ArtNode n : nodes) {
            float f = of.of(n);
            if (Float.isNaN(f)) {
                continue;
            }
            if (v == null) {
                v = f;
            } else if (Math.abs(v - f) > 0.0005f) {
                return null;
            }
        }
        return v;
    }

    private static String hex(float v) {
        if (v < 0) {
            return DeckCommands.colorNames()[0];
        }
        String h = Integer.toHexString(((int) v) & 0xffffff);
        StringBuilder b = new StringBuilder("#");
        for (int i = h.length(); i < 6; i++) {
            b.append('0');
        }
        return b.append(h).toString();
    }

    // the RGB of a solid paint, -1 for none, NaN for one with no single colour
    private static float rgbOf(ArtPaint p) {
        if (p == null) {
            return -1;
        }
        if (p instanceof SolidPaint) {
            return ((SolidPaint) p).getColor() & 0xffffff;
        }
        return Float.NaN;
    }

    private static float fillOf(ArtNode n) {
        if (n instanceof ShapeNode) {
            List<ArtPaint> f = ((ShapeNode) n).getFills();
            return f.isEmpty() ? -1 : rgbOf(f.get(0));
        }
        if (n instanceof TextNode) {
            List<TextRun> r = ((TextNode) n).getRuns();
            return r.isEmpty() ? Float.NaN : rgbOf(r.get(0).getFill());
        }
        return Float.NaN;
    }

    private static StrokeStyle strokeOf(ShapeNode s) {
        if (s.getStrokes().isEmpty()) {
            return null;
        }
        StrokeStyle st = s.getStrokes().get(0);
        return st.isEnabled() ? st : null;
    }

    private static int shadowAt(ArtNode n) {
        List<Effect> l = n.getEffects();
        for (int i = 0; i < l.size(); i++) {
            if (Effect.DROP_SHADOW.equals(l.get(i).getKind())) {
                return i;
            }
        }
        return -1;
    }

    private boolean allShadowed() {
        List<ArtNode> sel = model.getSelection();
        for (ArtNode n : sel) {
            if (shadowAt(n) < 0) {
                return false;
            }
        }
        return !sel.isEmpty();
    }

    // ---------------------------------------------------------------- Format > Canvas

    private void canvasPane() {
        final ArtDocument doc = model.getDocument();
        section("Canvas Size");
        number("canvas.width", "Width (px)", () -> (float) doc.getWidth(), v -> {
            final double w = Math.max(1, v);
            model.edit(() -> doc.setSize(w, doc.getHeight()));
            editor.getView().repaint();
        });
        number("canvas.height", "Height (px)", () -> (float) doc.getHeight(), v -> {
            final double h = Math.max(1, v);
            model.edit(() -> doc.setSize(doc.getWidth(), h));
            editor.getView().repaint();
        });
        section("New Shapes");
        color("canvas.fill", "Fill color", () -> (float) (editor.getFillColor() & 0xffffff),
                v -> run("art.fillColor", hex(v)));
        color("canvas.stroke", "Stroke color", () -> (float) (editor.getStrokeColor() & 0xffffff),
                v -> run("art.strokeColor", hex(v)));
    }

    // ---------------------------------------------------------------- Format > Style

    private void stylePane() {
        final List<ShapeNode> shapes = shapes();
        boolean fills = !shapes.isEmpty() || !texts().isEmpty();
        if (fills) {
            section("Fill");
            color("style.fill", "Color", () -> common(selection(), DrawInspector::fillOf),
                    v -> run("art.fillColor", hex(v)));
        }
        if (!shapes.isEmpty()) {
            section("Stroke");
            color("style.strokeColor", "Color", () -> common(shapes(), n -> {
                StrokeStyle st = strokeOf((ShapeNode) n);
                return st == null ? -1 : rgbOf(st.getPaint());
            }), v -> run("art.strokeColor", hex(v)));
            number("style.strokeWidth", "Width (px)", () -> common(shapes(), n -> {
                StrokeStyle st = strokeOf((ShapeNode) n);
                return st == null ? 0 : st.getWidth();
            }), v -> {
                if (v <= 0) {
                    run("art.strokeColor", hex(-1));
                } else {
                    run("art.strokeWidth", numberLabel(Math.min(v, 200)));
                }
            });
        }
        section("Shadow");
        tools(null, toggle("style.shadow", "Shadow", FontImage.MATERIAL_LAYERS, this::allShadowed, () -> {
            final boolean to = !allShadowed();
            model.beginGroup();
            try {
                for (ArtNode n : selection()) {
                    int at = shadowAt(n);
                    if (to && at < 0) {
                        model.addEffect(n, Effects.dropShadow(0x66000000, 4, 4, 8, 0));
                    } else if (!to && at >= 0) {
                        model.removeEffect(n, at);
                    }
                }
            } finally {
                model.endGroup();
            }
        }), new Label("Drop shadow", "FieldLabel"));
        section("Opacity");
        number("style.opacity", "Opacity %", () -> {
            Float f = common(selection(), ArtNode::getOpacity);
            return f == null ? null : f * 100;
        }, v -> run("art.opacity", numberLabel(Math.max(0, Math.min(100, v)))));
    }

    // ---------------------------------------------------------------- Format > Text

    private static final char[] ALIGN_ICONS = {FontImage.MATERIAL_FORMAT_ALIGN_LEFT,
        FontImage.MATERIAL_FORMAT_ALIGN_CENTER, FontImage.MATERIAL_FORMAT_ALIGN_RIGHT};
    private static final String[] ALIGN_LABELS = {"Align left", "Center", "Align right"};
    private static final int[] ALIGNS = {TextNode.ALIGN_LEFT, TextNode.ALIGN_CENTER, TextNode.ALIGN_RIGHT};

    private interface RunChange {
        void apply(TextRun r);
    }

    // every run of every selected text, as one step of undo
    private void runs(final RunChange c) {
        final List<TextNode> t = texts();
        if (t.isEmpty()) {
            return;
        }
        model.edit(() -> {
            for (TextNode n : t) {
                for (TextRun r : n.getRuns()) {
                    c.apply(r);
                }
            }
        });
    }

    private interface RunFlag {
        boolean of(TextRun r);
    }

    private boolean allRuns(RunFlag f) {
        boolean any = false;
        for (TextNode n : texts()) {
            for (TextRun r : n.getRuns()) {
                if (!f.of(r)) {
                    return false;
                }
                any = true;
            }
        }
        return any;
    }

    private static TextRun firstRun(ArtNode n) {
        List<TextRun> r = ((TextNode) n).getRuns();
        return r.isEmpty() ? null : r.get(0);
    }

    private void textPane() {
        section("Font");
        font("text.font", DocHome.FONTS, () -> {
            String f = null;
            for (TextNode n : texts()) {
                TextRun r = firstRun(n);
                String g = r == null ? null : r.getFontFamily();
                if (f != null && g != null && !f.equals(g)) {
                    return null;
                }
                f = g == null ? f : g;
            }
            return f;
        }, f -> runs(r -> r.setFontFamily(f)));
        number("text.size", "Size (pt)", () -> common(texts(), n -> {
            TextRun r = firstRun(n);
            return r == null ? Float.NaN : r.getSize();
        }), v -> {
            final float s = Math.max(1, Math.min(1000, v));
            runs(r -> r.setSize(s));
        });
        color("text.color", "Text color", () -> common(texts(), DrawInspector::fillOf),
                v -> run("art.fillColor", hex(v)));
        tools("Style",
                toggle("text.bold", "Bold", FontImage.MATERIAL_FORMAT_BOLD, () -> allRuns(TextRun::isBold), () -> {
                    final boolean to = !allRuns(TextRun::isBold);
                    runs(r -> r.setBold(to));
                }),
                toggle("text.italic", "Italic", FontImage.MATERIAL_FORMAT_ITALIC, () -> allRuns(TextRun::isItalic),
                        () -> {
                            final boolean to = !allRuns(TextRun::isItalic);
                            runs(r -> r.setItalic(to));
                        }),
                toggle("text.underline", "Underline", FontImage.MATERIAL_FORMAT_UNDERLINED,
                        () -> allRuns(TextRun::isUnderline), () -> {
                            final boolean to = !allRuns(TextRun::isUnderline);
                            runs(r -> r.setUnderline(to));
                        }));
        section("Alignment");
        alignment("text.align", "Horizontal", ALIGN_ICONS, ALIGN_LABELS, () -> {
            int k = -2;
            for (TextNode n : texts()) {
                int a = n.getAlign();
                int m = -1;
                for (int i = 0; i < ALIGNS.length; i++) {
                    if (ALIGNS[i] == a) {
                        m = i;
                    }
                }
                if (k != -2 && k != m) {
                    return -1;
                }
                k = m;
            }
            return k < 0 ? -1 : k;
        }, i -> {
            final List<TextNode> t = texts();
            model.edit(() -> {
                for (TextNode n : t) {
                    n.setAlign(ALIGNS[i]);
                }
            });
        });
    }

    // ---------------------------------------------------------------- Format > Arrange

    /// A node's box in document units, x, y, width, height; empty when it has none.
    private double[] boxOf(ArtNode n) {
        double[] b = n.getLocalBounds();
        if (b == null) {
            return new double[0];
        }
        Matrix m = model.toDocument(n);
        double minX = Double.MAX_VALUE;
        double minY = Double.MAX_VALUE;
        double maxX = -Double.MAX_VALUE;
        double maxY = -Double.MAX_VALUE;
        for (int i = 0; i < 4; i++) {
            double x = b[0] + (i % 2 == 0 ? 0 : b[2]);
            double y = b[1] + (i < 2 ? 0 : b[3]);
            double dx = m.mapX(x, y);
            double dy = m.mapY(x, y);
            minX = Math.min(minX, dx);
            minY = Math.min(minY, dy);
            maxX = Math.max(maxX, dx);
            maxY = Math.max(maxY, dy);
        }
        return new double[]{minX, minY, maxX - minX, maxY - minY};
    }

    private Float box(final int i) {
        return common(selection(), n -> {
            double[] b = boxOf(n);
            return b.length == 0 ? Float.NaN : Math.round(b[i] * 100) / 100f;
        });
    }

    private static double angleOf(Matrix m) {
        double d = Math.toDegrees(com.codename1.util.MathUtil.atan2(m.getB(), m.getA()));
        d = Math.round(d * 100) / 100.0;
        return d < 0 ? d + 360 : d;
    }

    // a change made in document space, given to the node in its parent's space
    private void inDocument(ArtNode n, Matrix doc) {
        GroupNode p = model.parentOf(n);
        Matrix pm = p == null ? Matrix.IDENTITY : model.toDocument(p);
        Matrix inv = pm.invert();
        if (inv == null) {
            return;
        }
        model.setTransform(n, inv.multiply(doc).multiply(pm).multiply(n.getTransform()));
    }

    private interface BoxChange {
        Matrix of(double[] box);
    }

    // every selected node, moved or scaled in document space, as one step of undo
    private void eachBox(BoxChange c) {
        List<ArtNode> sel = selection();
        model.beginGroup();
        try {
            for (ArtNode n : sel) {
                double[] b = boxOf(n);
                if (b.length > 0) {
                    Matrix m = c.of(b);
                    if (m != null) {
                        inDocument(n, m);
                    }
                }
            }
        } finally {
            model.endGroup();
        }
    }

    private static Matrix scaleAbout(double x, double y, double sx, double sy) {
        return Matrix.translate(x, y).multiply(Matrix.scale(sx, sy)).multiply(Matrix.translate(-x, -y));
    }

    private void arrangePane() {
        final List<ArtNode> sel = selection();
        section("Size");
        number("arrange.width", "Width (px)", () -> box(2), v -> eachBox(b -> b[2] <= 0 ? null
                : scaleAbout(b[0], b[1], Math.max(1, v) / b[2], 1)));
        number("arrange.height", "Height (px)", () -> box(3), v -> eachBox(b -> b[3] <= 0 ? null
                : scaleAbout(b[0], b[1], 1, Math.max(1, v) / b[3])));
        section("Position");
        number("arrange.x", "X (px)", () -> box(0), v -> eachBox(b -> Matrix.translate(v - b[0], 0)));
        number("arrange.y", "Y (px)", () -> box(1), v -> eachBox(b -> Matrix.translate(0, v - b[1])));
        section("Rotate");
        number("arrange.rotation", "Angle", () -> common(selection(),
                n -> (float) angleOf(model.toDocument(n))), v -> {
                    model.beginGroup();
                    try {
                        for (ArtNode n : selection()) {
                            double[] b = boxOf(n);
                            if (b.length == 0) {
                                continue;
                            }
                            double by = Math.toRadians(v - angleOf(model.toDocument(n)));
                            double cx = b[0] + b[2] / 2;
                            double cy = b[1] + b[3] / 2;
                            inDocument(n, Matrix.translate(cx, cy).multiply(Matrix.rotate(by))
                                    .multiply(Matrix.translate(-cx, -cy)));
                        }
                    } finally {
                        model.endGroup();
                    }
                });
        section("Arrange");
        tools("Order",
                action("arrange.toBack", "Send to back", FontImage.MATERIAL_FLIP_TO_BACK, () -> run("art.back", null)),
                action("arrange.toBackward", "Send backward", FontImage.MATERIAL_ARROW_DOWNWARD,
                        () -> run("art.backward", null)),
                action("arrange.toForward", "Bring forward", FontImage.MATERIAL_ARROW_UPWARD,
                        () -> run("art.forward", null)),
                action("arrange.toFront", "Bring to front", FontImage.MATERIAL_FLIP_TO_FRONT,
                        () -> run("art.front", null)));
        if (sel.size() >= 2) {
            tools("Align",
                    action("arrange.alignLeft", "Align left", FontImage.MATERIAL_ALIGN_HORIZONTAL_LEFT,
                            () -> run("art.alignLeft", null)),
                    action("arrange.alignCenter", "Align center", FontImage.MATERIAL_ALIGN_HORIZONTAL_CENTER,
                            () -> run("art.alignCenter", null)),
                    action("arrange.alignRight", "Align right", FontImage.MATERIAL_ALIGN_HORIZONTAL_RIGHT,
                            () -> run("art.alignRight", null)),
                    action("arrange.alignTop", "Align top", FontImage.MATERIAL_ALIGN_VERTICAL_TOP,
                            () -> run("art.alignTop", null)),
                    action("arrange.alignMiddle", "Align middle", FontImage.MATERIAL_ALIGN_VERTICAL_CENTER,
                            () -> run("art.alignMiddle", null)),
                    action("arrange.alignBottom", "Align bottom", FontImage.MATERIAL_ALIGN_VERTICAL_BOTTOM,
                            () -> run("art.alignBottom", null)));
        }
        if (sel.size() >= 3) {
            tools("Distribute",
                    wide("arrange.distH", "Horizontally", () -> run("art.distributeHorizontally", null)),
                    wide("arrange.distV", "Vertically", () -> run("art.distributeVertically", null)));
        }
        if (sel.size() >= 2) {
            tools(null, wide("arrange.groupNow", "Group", () -> run("art.group", null)));
        } else if (sel.size() == 1 && sel.get(0) instanceof GroupNode) {
            tools(null, wide("arrange.ungroupNow", "Ungroup", () -> run("art.ungroup", null)));
        }
        tools(null, toggle("arrange.locked", "Lock", FontImage.MATERIAL_LOCK, () -> {
            ArtNode n = model.getSelected();
            return n != null && n.isLocked();
        }, () -> run("art.lock", null)), new Label("Locked", "FieldLabel"));
    }
}
