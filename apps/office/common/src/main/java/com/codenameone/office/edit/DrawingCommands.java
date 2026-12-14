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
package com.codenameone.office.edit;

import com.codename1.art.ArtEditor;
import com.codename1.art.ArtModel;
import com.codename1.art.ArtNode;
import com.codename1.art.GroupNode;
import com.codename1.art.Matrix;
import com.codename1.art.ShapeNode;
import com.codename1.art.SolidPaint;
import com.codename1.art.StrokeStyle;
import com.codename1.art.TextNode;
import com.codename1.io.FileSystemStorage;
import com.codename1.io.Storage;
import com.codename1.io.Util;
import com.codename1.io.filechooser.FileTypeFilter;
import com.codename1.io.filechooser.OpenFileRequest;
import com.codename1.ui.Component;
import com.codename1.ui.Display;
import com.codename1.ui.FontImage;
import com.codenameone.office.commands.Ask;
import com.codenameone.office.commands.CommandSet;
import com.codenameone.office.commands.KeyChord;
import com.codenameone.office.commands.OfficeCommand;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/// The drawing editor's commands: its tools, the colours and stroke of the selection, the
/// stacking order, alignment, groups, layer state and zoom. Every one calls the `ArtEditor`
/// or `ArtModel` API the editor's own tool bar and panels use, so the command bar, command
/// search, macros and the MCP tools reach exactly what a pointer reaches.
final class DrawingCommands {
    static final String DRAW = "Draw";
    static final String FORMAT = "Format";
    static final String ARRANGE = "Arrange";
    static final String LAYERS = "Layers";
    static final String VIEW = "View";
    static final String HOME = "Home";

    /// The editor's tools, in its tool bar's order: id, label, icon. The index is the tool.
    private static final String[] TOOL_IDS = {"art.select", "art.pan", "art.rectangle", "art.ellipse",
        "art.line", "art.pen", "art.freehand", "art.brush", "art.eraser", "art.text", "art.eyedropper",
        "art.fill"};
    private static final String[] TOOL_LABELS = {"Select", "Pan", "Rectangle", "Ellipse", "Line", "Pen",
        "Freehand", "Brush", "Eraser", "Text", "Eyedropper", "Paint bucket"};
    private static final char[] TOOL_ICONS = {FontImage.MATERIAL_NEAR_ME, FontImage.MATERIAL_PAN_TOOL,
        FontImage.MATERIAL_CROP_SQUARE, FontImage.MATERIAL_RADIO_BUTTON_UNCHECKED, FontImage.MATERIAL_REMOVE,
        FontImage.MATERIAL_TIMELINE, FontImage.MATERIAL_GESTURE, FontImage.MATERIAL_BRUSH,
        FontImage.MATERIAL_AUTO_FIX_NORMAL, FontImage.MATERIAL_TEXT_FIELDS, FontImage.MATERIAL_COLORIZE,
        FontImage.MATERIAL_FORMAT_COLOR_FILL};
    private static final int[] TOOLS = {ArtEditor.TOOL_SELECT, ArtEditor.TOOL_PAN, ArtEditor.TOOL_RECTANGLE,
        ArtEditor.TOOL_ELLIPSE, ArtEditor.TOOL_LINE, ArtEditor.TOOL_PEN, ArtEditor.TOOL_FREEHAND,
        ArtEditor.TOOL_BRUSH, ArtEditor.TOOL_ERASER, ArtEditor.TOOL_TEXT, ArtEditor.TOOL_EYEDROPPER,
        ArtEditor.TOOL_FILL};

    private static final String[] WIDTH_NAMES = {"1 pt", "2 pt", "4 pt", "8 pt"};
    private static final float[] WIDTHS = {1, 2, 4, 8};
    private static final String[] OPACITY_NAMES = {"100%", "75%", "50%", "25%"};
    private static final float[] OPACITY = {1f, 0.75f, 0.5f, 0.25f};
    private static final String[] ZOOM_NAMES = {"50%", "100%", "200%", "400%"};
    private static final double[] ZOOMS = {0.5, 1, 2, 4};
    private static final String NO_SELECTION = "Select something in the drawing first";
    /// How far a duplicate lands from its original, in document units, so it does not hide it.
    private static final double DUPLICATE_OFFSET = 10;

    private final ArtEditor editor;
    private final ArtModel model;

    DrawingCommands(ArtEditor editor) {
        this.editor = editor;
        this.model = editor.getModel();
    }

    // the platform file picker; a macro or the MCP tools pass a path to imageArg instead
    private void pickImage() {
        OpenFileRequest req = new OpenFileRequest().title("Insert picture");
        req.addFilter(new FileTypeFilter("Images").extensions("png", "jpg", "jpeg", "gif"));
        Display.getInstance().showOpenDialog(req, r -> {
            if (r == null || r.isCancelled() || r.getPath() == null) {
                return;
            }
            String err = imageArg(r.getPath());
            if (err != null) {
                Ask.tell("Insert picture", err);
            }
        });
    }

    /// Inserts the picture stored under a storage name or at a file path as a new layer,
    /// centered and selected; returns why it could not, or null.
    String imageArg(String name) {
        if (name == null || name.trim().length() == 0) {
            return "Give the picture's file path or storage name";
        }
        String n = name.trim();
        byte[] data;
        try {
            if (Storage.getInstance().exists(n)) {
                InputStream in = Storage.getInstance().createInputStream(n);
                try {
                    data = Util.readInputStream(in);
                } finally {
                    in.close();
                }
            } else if (FileSystemStorage.getInstance().exists(n)) {
                data = DocInserts.read(n);
            } else {
                return "No such picture: " + n;
            }
        } catch (IOException e) {
            return "That file could not be read as a picture.";
        }
        return insertImage(data);
    }

    /// Inserts encoded picture bytes as a new layer; returns why it could not, or null.
    String insertImage(byte[] data) {
        return editor.insertImage(data) == null ? "That file could not be read as a picture." : null;
    }

    void register(CommandSet set) {
        com.codenameone.office.ui.FindBar.commands(set, DRAW, "Find", new DrawFind(model, editor.getView()));
        for (int i = 0; i < TOOLS.length; i++) {
            final int t = TOOLS[i];
            set.add(new OfficeCommand(TOOL_IDS[i], DRAW, i < 2 ? "Pointer" : i < 4 ? "Shapes"
                    : i < 9 ? "Lines" : "Tools", TOOL_LABELS[i], TOOL_ICONS[i], a -> editor.setTool(t))
                    .on(() -> editor.getTool() == t));
        }
        OfficeCommand.Check any = () -> !model.getSelection().isEmpty();
        OfficeCommand.Check styled = () -> model.getSelected() instanceof ShapeNode
                || model.getSelected() instanceof TextNode;
        OfficeCommand.Check two = () -> model.getSelection().size() >= 2;
        OfficeCommand.Check three = () -> model.getSelection().size() >= 3;
        set.add(new OfficeCommand("art.insertImage", DRAW, "Insert", "Picture", FontImage.MATERIAL_IMAGE,
                a -> pickImage()).arg("a file path or storage name", this::imageArg)
                .keywords("image photo picture bitmap"));
        set.add(new OfficeCommand("art.delete", HOME, "Edit", "Delete", FontImage.MATERIAL_DELETE_OUTLINE,
                a -> model.removeSelection()).enabledWhen(any, NO_SELECTION).keywords("remove erase"));
        set.add(new OfficeCommand("art.duplicate", HOME, "Edit", "Duplicate", FontImage.MATERIAL_CONTENT_COPY,
                a -> duplicate()).enabledWhen(any, NO_SELECTION).keywords("copy clone"));
        set.add(new OfficeCommand("art.selectAll", HOME, "Select", "Select all", FontImage.MATERIAL_SELECT_ALL,
                a -> selectAll()).enabledWhen(() -> !model.getDocument().getRoot().getChildren().isEmpty(),
                "The drawing is empty"));
        set.add(new OfficeCommand("art.deselect", HOME, "Select", "Select none", FontImage.MATERIAL_DESELECT,
                a -> model.clearSelection()).enabledWhen(any, "Nothing is selected"));

        set.add(new OfficeCommand("art.fillColor", FORMAT, "Colour", "Fill colour",
                FontImage.MATERIAL_FORMAT_COLOR_FILL, a -> palette(a, "Fill colour", this::fill))
                .arg("a colour name or #rrggbb", v -> DeckCommands.colorArg(v, this::fill)));
        set.add(new OfficeCommand("art.strokeColor", FORMAT, "Colour", "Stroke colour",
                FontImage.MATERIAL_BORDER_COLOR, a -> palette(a, "Stroke colour", this::stroke))
                .arg("a colour name or #rrggbb", v -> DeckCommands.colorArg(v, this::stroke)));
        set.add(new OfficeCommand("art.strokeWidth", FORMAT, "Stroke", "Stroke width",
                FontImage.MATERIAL_LINE_WEIGHT, a -> choose(a, "Stroke width", WIDTH_NAMES, i -> width(WIDTHS[i])))
                .arg("a width in points such as 2", v -> {
                    float w = number(v);
                    if (w <= 0) {
                        return "A stroke width is a number of points above zero";
                    }
                    width(w);
                    return null;
                }));
        set.add(new OfficeCommand("art.opacity", FORMAT, "Stroke", "Opacity", FontImage.MATERIAL_OPACITY,
                a -> choose(a, "Opacity", OPACITY_NAMES, i -> opacity(OPACITY[i])))
                .arg("a percentage such as 50", v -> {
                    float p = number(v);
                    if (p < 0 || p > 100) {
                        return "Opacity is a percentage from 0 to 100";
                    }
                    opacity(p / 100f);
                    return null;
                }).enabledWhen(any, NO_SELECTION));

        set.add(new OfficeCommand("art.front", ARRANGE, "Order", "Bring to front", FontImage.MATERIAL_FLIP_TO_FRONT,
                a -> stack(true, true)).enabledWhen(any, NO_SELECTION));
        set.add(new OfficeCommand("art.forward", ARRANGE, "Order", "Bring forward", FontImage.MATERIAL_ARROW_UPWARD,
                a -> stack(false, true)).enabledWhen(any, NO_SELECTION));
        set.add(new OfficeCommand("art.backward", ARRANGE, "Order", "Send backward",
                FontImage.MATERIAL_ARROW_DOWNWARD, a -> stack(false, false)).enabledWhen(any, NO_SELECTION));
        set.add(new OfficeCommand("art.back", ARRANGE, "Order", "Send to back", FontImage.MATERIAL_FLIP_TO_BACK,
                a -> stack(true, false)).enabledWhen(any, NO_SELECTION));
        set.add(new OfficeCommand("art.group", ARRANGE, "Group", "Group", FontImage.MATERIAL_GROUP_WORK,
                a -> model.group(new ArrayList<ArtNode>(model.getSelection())))
                .enabledWhen(two, "Select two or more things to group"));
        set.add(new OfficeCommand("art.ungroup", ARRANGE, "Group", "Ungroup", FontImage.MATERIAL_WORKSPACES,
                a -> model.ungroup((GroupNode) model.getSelected()))
                .enabledWhen(() -> model.getSelected() instanceof GroupNode, "Select a group first"));
        String[] alignIds = {"art.alignLeft", "art.alignCenter", "art.alignRight", "art.alignTop",
            "art.alignMiddle", "art.alignBottom"};
        String[] alignLabels = {"Align left", "Align centers", "Align right", "Align top", "Align middles",
            "Align bottom"};
        char[] alignIcons = {FontImage.MATERIAL_ALIGN_HORIZONTAL_LEFT, FontImage.MATERIAL_ALIGN_HORIZONTAL_CENTER,
            FontImage.MATERIAL_ALIGN_HORIZONTAL_RIGHT, FontImage.MATERIAL_ALIGN_VERTICAL_TOP,
            FontImage.MATERIAL_ALIGN_VERTICAL_CENTER, FontImage.MATERIAL_ALIGN_VERTICAL_BOTTOM};
        for (int i = 0; i < alignIds.length; i++) {
            final int axis = i < 3 ? 0 : 1;
            final int edge = i % 3;
            set.add(new OfficeCommand(alignIds[i], ARRANGE, "Align", alignLabels[i], alignIcons[i],
                    a -> align(axis, edge)).enabledWhen(two, "Select two or more things to align"));
        }
        set.add(new OfficeCommand("art.distributeHorizontally", ARRANGE, "Align", "Distribute horizontally",
                FontImage.MATERIAL_HORIZONTAL_DISTRIBUTE, a -> distribute(0))
                .enabledWhen(three, "Select three or more things to distribute"));
        set.add(new OfficeCommand("art.distributeVertically", ARRANGE, "Align", "Distribute vertically",
                FontImage.MATERIAL_VERTICAL_DISTRIBUTE, a -> distribute(1))
                .enabledWhen(three, "Select three or more things to distribute"));

        set.add(new OfficeCommand("art.hide", LAYERS, "Layer", "Hide", FontImage.MATERIAL_VISIBILITY_OFF,
                a -> eachSelected(n -> model.setVisible(n, !n.isVisible())))
                .on(() -> model.getSelected() != null && !model.getSelected().isVisible())
                .enabledWhen(any, NO_SELECTION));
        set.add(new OfficeCommand("art.lock", LAYERS, "Layer", "Lock", FontImage.MATERIAL_LOCK,
                a -> eachSelected(n -> model.setLocked(n, !n.isLocked())))
                .on(() -> model.getSelected() != null && model.getSelected().isLocked())
                .enabledWhen(any, NO_SELECTION));
        set.add(new OfficeCommand("art.rename", LAYERS, "Layer", "Rename", FontImage.MATERIAL_DRIVE_FILE_RENAME_OUTLINE,
                a -> {
                    ArtNode n = model.getSelected();
                    String name = Ask.value("Rename", "The layer's name", n == null ? "" : n.getName());
                    if (name != null && n != null) {
                        model.setName(n, name);
                    }
                }).arg("the new name", v -> {
                    ArtNode n = model.getSelected();
                    if (n == null) {
                        return NO_SELECTION;
                    }
                    model.setName(n, v == null ? "" : v.trim());
                    return null;
                }).enabledWhen(() -> model.getSelected() != null, NO_SELECTION));
        set.add(new OfficeCommand("art.panels", LAYERS, "Panels", "Layers and properties", FontImage.MATERIAL_LAYERS,
                a -> editor.setPanelsVisible(!panelsShown())).on(this::panelsShown));

        set.add(new OfficeCommand("art.zoomIn", VIEW, "Zoom", "Zoom in", FontImage.MATERIAL_ZOOM_IN,
                a -> zoom(editor.getView().getZoom() * 1.25)));
        set.add(new OfficeCommand("art.zoomOut", VIEW, "Zoom", "Zoom out", FontImage.MATERIAL_ZOOM_OUT,
                a -> zoom(editor.getView().getZoom() / 1.25)));
        set.add(new OfficeCommand("art.zoom", VIEW, "Zoom", "Zoom", FontImage.MATERIAL_SEARCH,
                a -> choose(a, "Zoom", ZOOM_NAMES, i -> zoom(ZOOMS[i])))
                .arg("a percentage such as 150", v -> {
                    float p = number(v);
                    if (p <= 0) {
                        return "Zoom is a percentage above zero";
                    }
                    zoom(p / 100.0);
                    return null;
                }));
        set.add(new OfficeCommand("art.fit", VIEW, "Zoom", "Fit to window", FontImage.MATERIAL_ZOOM_OUT_MAP,
                a -> editor.getView().fit()));
        set.contextual(FORMAT, styled);
        set.bindChord(new KeyChord(KeyChord.CTRL, 'G'), "art.group");
        set.bindChord(new KeyChord(KeyChord.CTRL | KeyChord.SHIFT, 'G'), "art.ungroup");
        set.bindChord(new KeyChord(KeyChord.CTRL, 'D'), "art.duplicate");
        set.bindChord(new KeyChord(KeyChord.CTRL, 'A'), "art.selectAll");
        // Cmd+0 is Actual Size in every editor's View menu; Cmd+9 fits, as there
        set.bindChord(new KeyChord(KeyChord.CTRL, '9'), "art.fit");
        set.bindChord(new KeyChord(KeyChord.CTRL, ']'), "art.forward");
        set.bindChord(new KeyChord(KeyChord.CTRL, '['), "art.backward");
    }

    /// Whether the side column with the layers and the inspector shows; the editor's own tool
    /// bar toggles it too, so this asks the components rather than keeping a flag.
    private boolean panelsShown() {
        // hiding takes the column out of the editor, so the panel no longer reaches it
        for (Component c = editor.getLayersPanel(); c != null; c = c.getParent()) {
            if (c == editor) { // NOPMD CompareObjectsWithEquals - component identity
                return true;
            }
        }
        return false;
    }

    private interface Pick {
        void picked(int index);
    }

    private interface NodeAction {
        void apply(ArtNode n);
    }

    private static void choose(Component anchor, String title, String[] labels, final Pick pick) {
        Runnable[] acts = new Runnable[labels.length];
        for (int i = 0; i < labels.length; i++) {
            final int n = i;
            acts[i] = () -> pick.picked(n);
        }
        Ask.choose(anchor, title, labels, -1, acts);
    }

    private static void palette(Component anchor, String title, final DeckCommands.Color color) {
        choose(anchor, title, DeckCommands.colorNames(), i -> color.set(i == 0 ? -1 : DocHome.COLORS[i]));
    }

    private static float number(String v) {
        String t = v == null ? "" : v.trim();
        if (t.endsWith("%")) {
            t = t.substring(0, t.length() - 1).trim();
        }
        try {
            return Float.parseFloat(t);
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private void eachSelected(NodeAction act) {
        List<ArtNode> sel = new ArrayList<ArtNode>(model.getSelection());
        if (sel.isEmpty()) {
            return;
        }
        model.beginGroup();
        try {
            for (ArtNode n : sel) {
                act.apply(n);
            }
        } finally {
            model.endGroup();
        }
    }

    /// The fill colour for new shapes, given also to every selected shape or text; -1 is none.
    private void fill(final int rgb) {
        final int argb = rgb < 0 ? 0 : 0xff000000 | rgb;
        if (rgb >= 0) {
            editor.setFillColor(argb);
        }
        eachSelected(n -> {
            if (n instanceof ShapeNode) {
                model.setFill((ShapeNode) n, rgb < 0 ? null : new SolidPaint(argb));
            } else if (n instanceof TextNode && rgb >= 0) {
                final TextNode t = (TextNode) n;
                model.edit(() -> {
                    for (int i = 0; i < t.getRuns().size(); i++) {
                        t.getRuns().get(i).setFill(new SolidPaint(argb));
                    }
                });
            }
        });
    }

    /// The stroke colour for new lines, given also to every selected shape; -1 removes it.
    private void stroke(final int rgb) {
        final int argb = 0xff000000 | Math.max(0, rgb);
        if (rgb >= 0) {
            editor.setStrokeColor(argb);
        }
        eachSelected(n -> {
            if (n instanceof ShapeNode) {
                ShapeNode s = (ShapeNode) n;
                if (rgb < 0) {
                    model.setStroke(s, null);
                } else {
                    StrokeStyle st = s.getStrokes().isEmpty() ? new StrokeStyle(new SolidPaint(argb), 1)
                            : s.getStrokes().get(0).copy();
                    st.setPaint(new SolidPaint(argb));
                    model.setStroke(s, st);
                }
            }
        });
    }

    private void width(final float w) {
        editor.setStrokeWidth(w);
        eachSelected(n -> {
            if (n instanceof ShapeNode) {
                ShapeNode s = (ShapeNode) n;
                StrokeStyle st = s.getStrokes().isEmpty()
                        ? new StrokeStyle(new SolidPaint(editor.getStrokeColor()), w) : s.getStrokes().get(0).copy();
                st.setWidth(w);
                model.setStroke(s, st);
            }
        });
    }

    private void opacity(final float o) {
        eachSelected(n -> model.setOpacity(n, o));
    }

    private void zoom(double z) {
        editor.getView().setZoom(z);
        editor.getView().repaint();
        com.codenameone.office.ui.ZoomControl.refresh(editor.getView());
    }

    private void selectAll() {
        List<ArtNode> top = model.getDocument().getRoot().getChildren();
        model.clearSelection();
        for (ArtNode n : top) {
            model.select(n, true);
        }
    }

    /// A copy of each selected node just above it, moved aside; the copies end up selected.
    private void duplicate() {
        List<ArtNode> sel = new ArrayList<ArtNode>(model.getSelection());
        if (sel.isEmpty()) {
            return;
        }
        List<ArtNode> copies = new ArrayList<ArtNode>();
        model.beginGroup();
        try {
            for (ArtNode n : sel) {
                GroupNode p = model.parentOf(n);
                if (p == null) {
                    continue;
                }
                ArtNode c = n.copy();
                model.insert(p, p.getChildren().indexOf(n) + 1, c);
                copies.add(c);
            }
            model.clearSelection();
            for (ArtNode c : copies) {
                model.select(c, true);
            }
            model.translateSelection(DUPLICATE_OFFSET, DUPLICATE_OFFSET);
        } finally {
            model.endGroup();
        }
    }

    /// One step (or all the way) up or down among the node's siblings.
    private void stack(final boolean all, final boolean up) {
        eachSelected(n -> {
            if (all) {
                GroupNode p = model.parentOf(n);
                model.move(n, p, up ? -1 : 0);
            } else {
                model.reorder(n, up);
            }
        });
    }

    /// A node's box in document units, x, y, width, height; empty when it has none.
    private double[] bounds(ArtNode n) {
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

    /// Moves one node by an offset in document units, as `ArtModel.translateSelection` does.
    private void shift(ArtNode n, double dx, double dy) {
        if (dx == 0 && dy == 0) {
            return;
        }
        GroupNode p = model.parentOf(n);
        Matrix inv = (p == null ? Matrix.IDENTITY : model.toDocument(p)).invert();
        if (inv == null) {
            return;
        }
        double ox = inv.mapX(dx, dy) - inv.mapX(0, 0);
        double oy = inv.mapY(dx, dy) - inv.mapY(0, 0);
        model.setTransform(n, Matrix.translate(ox, oy).multiply(n.getTransform()));
    }

    /// Lines the selection up on the near edge (0), the center (1) or the far edge (2) of the
    /// box around all of it, across (axis 0) or down (axis 1).
    private void align(final int axis, final int edge) {
        final List<ArtNode> sel = new ArrayList<ArtNode>(model.getSelection());
        final List<double[]> boxes = new ArrayList<double[]>();
        double lo = Double.MAX_VALUE;
        double hi = -Double.MAX_VALUE;
        for (ArtNode n : sel) {
            double[] b = bounds(n);
            boxes.add(b);
            if (b.length > 0) {
                lo = Math.min(lo, b[axis]);
                hi = Math.max(hi, b[axis] + b[axis + 2]);
            }
        }
        if (lo > hi) {
            return;
        }
        final double target = edge == 0 ? lo : edge == 1 ? (lo + hi) / 2 : hi;
        model.beginGroup();
        try {
            for (int i = 0; i < sel.size(); i++) {
                double[] b = boxes.get(i);
                if (b.length == 0) {
                    continue;
                }
                double at = edge == 0 ? b[axis] : edge == 1 ? b[axis] + b[axis + 2] / 2 : b[axis] + b[axis + 2];
                double d = target - at;
                shift(sel.get(i), axis == 0 ? d : 0, axis == 0 ? 0 : d);
            }
        } finally {
            model.endGroup();
        }
    }

    /// Spaces the selection so the gaps between neighbours are equal, the outermost two staying.
    private void distribute(final int axis) {
        List<ArtNode> nodes = new ArrayList<ArtNode>();
        List<double[]> boxes = new ArrayList<double[]>();
        for (ArtNode n : model.getSelection()) {
            double[] b = bounds(n);
            if (b.length == 0) {
                continue;
            }
            int at = 0;
            while (at < boxes.size() && boxes.get(at)[axis] <= b[axis]) {
                at++;
            }
            nodes.add(at, n);
            boxes.add(at, b);
        }
        int count = nodes.size();
        if (count < 3) {
            return;
        }
        double total = 0;
        for (double[] b : boxes) {
            total += b[axis + 2];
        }
        double start = boxes.get(0)[axis];
        double end = boxes.get(count - 1)[axis] + boxes.get(count - 1)[axis + 2];
        double gap = (end - start - total) / (count - 1);
        model.beginGroup();
        try {
            double pos = start;
            for (int i = 0; i < count; i++) {
                double[] b = boxes.get(i);
                double d = pos - b[axis];
                shift(nodes.get(i), axis == 0 ? d : 0, axis == 0 ? 0 : d);
                pos += b[axis + 2] + gap;
            }
        } finally {
            model.endGroup();
        }
    }
}
