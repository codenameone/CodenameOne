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

import com.codename1.ui.Component;
import com.codename1.ui.Dialog;
import com.codename1.ui.FontImage;
import com.codename1.ui.Graphics;
import com.codename1.ui.geom.Dimension;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.util.UITimer;
import com.codename1.wordprocessing.DocumentLayout;
import com.codename1.wordprocessing.DocumentModel;
import com.codename1.wordprocessing.DocumentView;
import com.codename1.wordprocessing.DrawingGraphic;
import com.codename1.wordprocessing.DrawingShape;
import com.codename1.wordprocessing.Inline;
import com.codename1.wordprocessing.LayoutItem;
import com.codename1.wordprocessing.LayoutPage;
import com.codename1.wordprocessing.LayoutPainter;
import com.codename1.wordprocessing.PageSpec;
import com.codename1.wordprocessing.Paragraph;
import com.codename1.wordprocessing.Picture;
import com.codename1.wordprocessing.TextPosition;
import com.codenameone.office.commands.Ask;
import com.codenameone.office.commands.CommandSet;
import com.codenameone.office.commands.OfficeCommand;
import com.codenameone.office.ui.InspectorPane;

import java.util.ArrayList;
import java.util.List;

/// SmartArt, charts, ink and the rotation and text direction of drawings.
final class DocGraphics {
    private static final String INSERT = "Insert";
    private static final String SMART = "SmartArt Design";
    private static final String CHART = "Chart Design";
    private static final String DRAW = "Draw";
    private static final String FORMAT = "Shape Format";
    private static final String NO_SMART = "There is no SmartArt";
    private static final String NO_CHART = "There is no chart";
    private static final String NO_INK = "There is no ink";
    private static final String NO_SHAPE = "There is no shape";
    private static final String[] LAYOUTS = {"list", "process", "cycle", "hierarchy", "pyramid"};
    private static final String[] LAYOUT_LABELS = {"List", "Process", "Cycle", "Hierarchy", "Pyramid"};
    private static final String[] COLOR_LABELS = {"Blue", "Colorful", "Green", "Orange", "Gray"};
    private static final String[] TYPES = {"column", "bar", "line", "pie", "area", "doughnut", "scatter",
        "radar", "combo"};
    static final String[] TYPE_LABELS = {"Column", "Bar", "Line", "Pie", "Area", "Doughnut", "Scatter",
        "Radar", "Combo"};
    private static final String DEFAULT_OUTLINE = "Step one\nStep two\nStep three";
    private static final String DEFAULT_DATA = "\tSeries 1\tSeries 2\nA\t4\t2\nB\t3\t5\nC\t5\t3";
    private final DocumentView view;
    private String tool = DrawingGraphic.PEN;
    private int penColor;
    private float penWidth = 1.5f;
    private boolean hideInk;

    DocGraphics(DocumentView view) {
        this.view = view;
    }

    private static final class Found {
        final Paragraph paragraph;
        final int offset;
        final Picture picture;

        Found(Paragraph paragraph, int offset, Picture picture) {
            this.paragraph = paragraph;
            this.offset = offset;
            this.picture = picture;
        }
    }

    private interface Kind {
        boolean is(DrawingShape s);
    }

    private interface GraphicEdit {
        DrawingGraphic apply(DrawingGraphic g);
    }

    private interface ShapeEdit {
        DrawingShape apply(DrawingShape s);
    }

    private DocumentModel model() {
        return view.getModel();
    }

    // the drawing of a kind in the caret's paragraph, else the first in the document
    private Found find(Kind k) {
        TextPosition[] sel = view.getSelection();
        TextPosition c = view.getCaret();
        String at = sel != null ? sel[0].paragraphId : c == null ? null : c.paragraphId;
        Found first = null;
        for (Paragraph p : DocWalk.paragraphs(model().getDocument())) {
            for (int i = 0; i < p.text.length(); i++) {
                Inline o = p.text.objectAt(i);
                if (o instanceof Picture && ((Picture) o).shape != null && k.is(((Picture) o).shape)) {
                    Found f = new Found(p, i, (Picture) o);
                    if (p.id.equals(at)) {
                        return f;
                    }
                    if (first == null) {
                        first = f;
                    }
                }
            }
        }
        return first;
    }

    private static boolean smart(DrawingShape s) {
        return s.graphic != null && s.graphic.isSmartArt();
    }

    private static boolean chart(DrawingShape s) {
        return s.graphic != null && s.graphic.isChart();
    }

    private static boolean ink(DrawingShape s) {
        return s.graphic != null && s.graphic.isInk();
    }

    private static final Kind ANY = s -> s != null;

    private void replace(Found f, Picture p) {
        model().replaceParagraph(f.paragraph.withText(f.paragraph.text.withObject(f.offset, p)));
    }

    private String editShape(Kind k, String missing, ShapeEdit e) {
        Found f = find(k);
        if (f == null) {
            return missing;
        }
        replace(f, f.picture.withShape(e.apply(f.picture.shape)));
        return null;
    }

    private String editGraphic(Kind k, String missing, GraphicEdit e) {
        return editShape(k, missing, s -> s.withGraphic(e.apply(s.graphic)));
    }

    private void insert(DrawingGraphic g, float w, float h) {
        Picture p = Picture.shape(model().newId('i'), DrawingShape.of(g), w, h)
                .withWrap(Picture.TOP_BOTTOM, Picture.CENTER, 0, 9);
        view.setCaret(model().insertObject(DocInserts.caret(view), p));
    }

    private static int index(String[] labels, String[] names, String v) {
        String t = v == null ? "" : v.trim();
        for (int i = 0; i < names.length; i++) {
            if (names[i].equalsIgnoreCase(t) || labels[i].equalsIgnoreCase(t)) {
                return i;
            }
        }
        try {
            int n = Integer.parseInt(t) - 1;
            return n >= 0 && n < names.length ? n : -1;
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private static String join(String[] values) {
        return String.join(", ", values);
    }

    private static void say(String title, String error) {
        if (error != null) {
            Ask.tell(title, error);
        }
    }

    private void choose(Component anchor, String title, String[] labels, OfficeCommand.ArgAction a) {
        Runnable[] acts = new Runnable[labels.length];
        for (int i = 0; i < labels.length; i++) {
            final String v = labels[i];
            acts[i] = () -> say(title, a.run(v));
        }
        Ask.choose(anchor, title, labels, -1, acts);
    }

    private void ask(String title, String hint, String initial, OfficeCommand.ArgAction a) {
        String v = Ask.value(title, hint, initial);
        if (v != null) {
            say(title, a.run(v));
        }
    }

    private OfficeCommand cmd(String id, String tab, String group, String label, char icon,
            Kind k, String missing, OfficeCommand.Action a) {
        return new OfficeCommand(id, tab, group, label, icon, a).enabledWhen(() -> find(k) != null, missing);
    }

    /// Groups the drawings selected as objects (Ctrl- or Shift-tap, or Select objects) into one,
    /// or breaks the selected groups apart.
    String group(String v) {
        String what = v == null ? "" : v.trim();
        if ("ungroup".equals(what)) {
            return view.ungroupSelectedObjects() > 0 ? null : "Select a group first.";
        }
        if (!"group".equals(what) && what.length() > 0) {
            return "Group or ungroup, not " + v;
        }
        return view.groupSelectedObjects() != null ? null
                : "Select two or more drawings first: Ctrl- or Shift-tap them, or use Select objects.";
    }

    private static void tellGroup(String error) {
        if (error != null) {
            Ask.tell("Group", error);
        }
    }

    void register(CommandSet set) {
        set.contextual(SMART, () -> find(DocGraphics::smart) != null);
        set.contextual(CHART, () -> find(DocGraphics::chart) != null);
        registerInsert(set);
        registerSmartArt(set);
        registerChart(set);
        registerInk(set);
        registerArrange(set);
    }

    private void registerInsert(CommandSet set) {
        set.add(new OfficeCommand("insert.smartArt", INSERT, "Illustrations", "SmartArt",
                FontImage.MATERIAL_ACCOUNT_TREE, a -> choose(a, "SmartArt", LAYOUT_LABELS, this::insertSmartArt))
                .keywords("diagram process cycle hierarchy pyramid").arg("a layout: " + join(LAYOUT_LABELS),
                        this::insertSmartArt));
        set.add(new OfficeCommand("insert.chart", INSERT, "Illustrations", "Chart",
                FontImage.MATERIAL_INSERT_CHART, a -> choose(a, "Chart", TYPE_LABELS, this::insertChart))
                .keywords("graph bar pie line column").arg("a type: " + join(TYPE_LABELS), this::insertChart));
    }

    private String insertSmartArt(String v) {
        int i = index(LAYOUT_LABELS, LAYOUTS, v);
        if (i < 0) {
            return "There is no such layout";
        }
        insert(DrawingGraphic.smartArt(LAYOUTS[i], 1, DEFAULT_OUTLINE), 360, 180);
        return null;
    }

    private String insertChart(String v) {
        int i = index(TYPE_LABELS, TYPES, v);
        if (i < 0) {
            return "There is no such chart type";
        }
        insert(DrawingGraphic.chart(TYPES[i], "Chart title", DEFAULT_DATA, DrawingGraphic.LEGEND), 360, 216);
        return null;
    }

    // ------------------------------------------------------------------ SmartArt

    private void registerSmartArt(CommandSet set) {
        Kind k = DocGraphics::smart;
        set.add(cmd("smartArt.addShape", SMART, "Create Graphic", "Add shape", FontImage.MATERIAL_ADD_BOX, k,
                NO_SMART, a -> ask("Add shape", "The new shape's text", "New", this::addShape))
                .arg("the new shape's text", this::addShape));
        set.add(cmd("smartArt.promote", SMART, "Create Graphic", "Promote", FontImage.MATERIAL_FORMAT_INDENT_DECREASE,
                k, NO_SMART, a -> ask("Promote", "The line to promote, from 1", "", v -> level(v, -1)))
                .arg("the line to promote, from 1", v -> level(v, -1)));
        set.add(cmd("smartArt.demote", SMART, "Create Graphic", "Demote", FontImage.MATERIAL_FORMAT_INDENT_INCREASE,
                k, NO_SMART, a -> ask("Demote", "The line to demote, from 1", "", v -> level(v, 1)))
                .arg("the line to demote, from 1", v -> level(v, 1)));
        set.add(cmd("smartArt.removeShape", SMART, "Create Graphic", "Remove shape", FontImage.MATERIAL_DELETE,
                k, NO_SMART, a -> ask("Remove shape", "The line to remove, from 1", "", this::removeShape))
                .arg("the line to remove, from 1", this::removeShape));
        set.add(cmd("smartArt.editShape", SMART, "Create Graphic", "Edit shape text", FontImage.MATERIAL_EDIT,
                k, NO_SMART, a -> ask("Edit shape text", "The line from 1, a space, then the new text", "1 ",
                        this::editShape))
                .arg("the line from 1, a space, then the new text", this::editShape));
        set.add(cmd("smartArt.textPane", SMART, "Create Graphic", "Text pane", FontImage.MATERIAL_SUBJECT, k,
                NO_SMART, a -> {
                    Found f = find(k);
                    ask("Text pane", "Items separated by ; and each > one level deeper",
                            f == null ? "" : toPane(f.picture.shape.graphic.body), this::textPane);
                }).arg("items separated by ; and each > one level deeper", this::textPane));
        set.add(cmd("smartArt.layout", SMART, "Layouts", "Change layout", FontImage.MATERIAL_DASHBOARD, k,
                NO_SMART, a -> choose(a, "Layout", LAYOUT_LABELS, this::layout))
                .arg("a layout: " + join(LAYOUT_LABELS), this::layout));
        set.add(cmd("smartArt.colors", SMART, "SmartArt Styles", "Change colors", FontImage.MATERIAL_PALETTE, k,
                NO_SMART, a -> choose(a, "Colors", COLOR_LABELS, this::colors))
                .arg("colors: " + join(COLOR_LABELS), this::colors));
        set.add(cmd("smartArt.reset", SMART, "Reset", "Reset graphic", FontImage.MATERIAL_RESTORE, k, NO_SMART,
                a -> say("Reset graphic", resetSmartArt())));
    }

    private String addShape(String v) {
        return editGraphic(DocGraphics::smart, NO_SMART, g -> g.withItem(-1, v));
    }

    // the outline line a 1-based argument names, or -1
    private static int line(DrawingGraphic g, String v) {
        int lines = g.lines().size();
        int line = v == null || v.trim().length() == 0 ? lines - 1 : (int) Ask.number(v.trim(), 0) - 1;
        return line < 0 || line >= lines ? -1 : line;
    }

    private String removeShape(String v) {
        Found f = find(DocGraphics::smart);
        if (f == null) {
            return NO_SMART;
        }
        DrawingGraphic g = f.picture.shape.graphic;
        int line = line(g, v);
        if (line < 0) {
            return "There is no such line";
        }
        if (g.lines().size() == 1) {
            return "A graphic keeps at least one shape";
        }
        replace(f, f.picture.withShape(f.picture.shape.withGraphic(g.withoutItem(line))));
        return null;
    }

    private String editShape(String v) {
        Found f = find(DocGraphics::smart);
        if (f == null) {
            return NO_SMART;
        }
        String t = v == null ? "" : v.trim();
        int space = t.indexOf(' ');
        if (space <= 0) {
            return "Give the line number, a space, then the text";
        }
        DrawingGraphic g = f.picture.shape.graphic;
        int line = line(g, t.substring(0, space));
        if (line < 0) {
            return "There is no such line";
        }
        replace(f, f.picture.withShape(f.picture.shape.withGraphic(g.withItemText(line,
                t.substring(space + 1).trim()))));
        return null;
    }

    private String level(String v, int delta) {
        Found f = find(DocGraphics::smart);
        if (f == null) {
            return NO_SMART;
        }
        int lines = f.picture.shape.graphic.lines().size();
        int line = v == null || v.trim().length() == 0 ? lines - 1 : (int) Ask.number(v, 0) - 1;
        if (line < 0 || line >= lines) {
            return "There is no such line";
        }
        DrawingGraphic g = f.picture.shape.graphic;
        DrawingGraphic moved = g.withLevel(line, delta);
        if (moved.equals(g)) {
            return "That line cannot move further";
        }
        replace(f, f.picture.withShape(f.picture.shape.withGraphic(moved)));
        return null;
    }

    static String toPane(String outline) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < outline.length(); i++) {
            char c = outline.charAt(i);
            b.append(c == '\n' ? "; " : c == '\t' ? ">" : String.valueOf(c));
        }
        return b.toString();
    }

    static String fromPane(String pane) {
        StringBuilder b = new StringBuilder();
        int start = 0;
        while (start <= pane.length()) {
            int semi = pane.indexOf(';', start);
            String item = (semi < 0 ? pane.substring(start) : pane.substring(start, semi)).trim();
            int lv = 0;
            while (lv < item.length() && item.charAt(lv) == '>') {
                lv++;
            }
            String text = item.substring(lv).trim();
            if (text.length() > 0) {
                if (b.length() > 0) {
                    b.append('\n');
                }
                for (int i = 0; i < lv; i++) {
                    b.append('\t');
                }
                b.append(text);
            }
            if (semi < 0) {
                break;
            }
            start = semi + 1;
        }
        return b.toString();
    }

    private String textPane(String v) {
        String outline = fromPane(v);
        if (outline.length() == 0) {
            return "Give at least one item";
        }
        return editGraphic(DocGraphics::smart, NO_SMART, g -> g.withBody(outline));
    }

    private String layout(String v) {
        int i = index(LAYOUT_LABELS, LAYOUTS, v);
        return i < 0 ? "There is no such layout"
                : editGraphic(DocGraphics::smart, NO_SMART, g -> g.withStyle(LAYOUTS[i]));
    }

    private String colors(String v) {
        int i = index(COLOR_LABELS, COLOR_LABELS, v);
        return i < 0 ? "There are no such colors"
                : editGraphic(DocGraphics::smart, NO_SMART, g -> g.withColor(i));
    }

    private String resetSmartArt() {
        Found f = find(DocGraphics::smart);
        if (f == null) {
            return NO_SMART;
        }
        DrawingGraphic g = f.picture.shape.graphic;
        replace(f, f.picture.withShape(DrawingShape.of(g.withColor(1))).withSize(360, 180));
        return null;
    }

    // ------------------------------------------------------------------ charts

    private void registerChart(CommandSet set) {
        Kind k = DocGraphics::chart;
        set.add(cmd("chart.type", CHART, "Type", "Change chart type", FontImage.MATERIAL_INSERT_CHART, k, NO_CHART,
                a -> choose(a, "Chart type", TYPE_LABELS, this::chartType))
                .arg("a type: " + join(TYPE_LABELS), this::chartType));
        set.add(cmd("chart.editData", CHART, "Data", "Edit data", FontImage.MATERIAL_TABLE_CHART, k, NO_CHART,
                a -> {
                    Found f = find(k);
                    ask("Edit data", "Rows separated by ;, cells by commas, the first row naming the series",
                            f == null ? "" : toRows(f.picture.shape.graphic.body), this::editData);
                }).arg("rows separated by ;, cells by commas", this::editData));
        set.add(cmd("chart.title", CHART, "Chart Layouts", "Chart title", FontImage.MATERIAL_TITLE, k, NO_CHART,
                a -> {
                    Found f = find(k);
                    ask("Chart title", "The title, or empty for none",
                            f == null ? "" : f.picture.shape.graphic.title, this::chartTitle);
                }).arg("the title", this::chartTitle));
        set.add(cmd("chart.legend", CHART, "Chart Layouts", "Legend", FontImage.MATERIAL_LIST, k, NO_CHART,
                a -> say("Legend", flag(DrawingGraphic.LEGEND, null))).arg("on or off",
                        v -> flag(DrawingGraphic.LEGEND, v)));
        set.add(cmd("chart.dataLabels", CHART, "Chart Layouts", "Data labels", FontImage.MATERIAL_LABEL, k,
                NO_CHART, a -> say("Data labels", flag(DrawingGraphic.LABELS, null))).arg("on or off",
                        v -> flag(DrawingGraphic.LABELS, v)));
        set.add(cmd("chart.grouping", CHART, "Chart Layouts", "Grouping", FontImage.MATERIAL_STACKED_BAR_CHART, k,
                NO_CHART, a -> choose(a, "Grouping", GROUPINGS, this::grouping))
                .arg("one of: " + join(GROUPINGS), this::grouping));
        set.add(cmd("chart.trendline", CHART, "Chart Layouts", "Trendline", FontImage.MATERIAL_TRENDING_UP, k,
                NO_CHART, a -> choose(a, "Trendline", TRENDS, this::trendline))
                .arg("one of: " + join(TRENDS), this::trendline));
        set.add(cmd("chart.secondaryAxis", CHART, "Chart Layouts", "Secondary axis", FontImage.MATERIAL_SHOW_CHART,
                k, NO_CHART, a -> say("Secondary axis", flag(DrawingGraphic.SECONDARY, null)))
                .arg("on or off", v -> flag(DrawingGraphic.SECONDARY, v)));
    }

    /// The groupings `chart.grouping` takes, in `ChartSpec` order.
    static final String[] GROUPINGS = InspectorPane.chartGroupings();
    /// The trendlines `chart.trendline` takes, in `ChartSpec` order.
    static final String[] TRENDS = InspectorPane.chartTrends();

    private String grouping(String v) {
        int i = index(GROUPINGS, GROUPINGS, v);
        return i < 0 ? "There is no such grouping" : editGraphic(DocGraphics::chart, NO_CHART,
                g -> g.withFlag(DrawingGraphic.STACKED, i == 1).withFlag(DrawingGraphic.PERCENT_STACKED, i == 2));
    }

    private String trendline(String v) {
        int i = index(TRENDS, TRENDS, v);
        return i < 0 ? "There is no such trendline" : editGraphic(DocGraphics::chart, NO_CHART,
                g -> g.withFlag(1 << DrawingGraphic.TREND_SHIFT, (i & 1) != 0)
                        .withFlag(2 << DrawingGraphic.TREND_SHIFT, (i & 2) != 0)
                        .withFlag(0xff << DrawingGraphic.PERIOD_SHIFT, false)
                        .withFlag((i == 3 ? 2 : 0) << DrawingGraphic.PERIOD_SHIFT, true));
    }

    private String chartType(String v) {
        int i = index(TYPE_LABELS, TYPES, v);
        return i < 0 ? "There is no such chart type"
                : editGraphic(DocGraphics::chart, NO_CHART, g -> g.withStyle(TYPES[i]));
    }

    static String toRows(String table) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < table.length(); i++) {
            char c = table.charAt(i);
            b.append(c == '\n' ? "; " : c == '\t' ? ", " : String.valueOf(c));
        }
        return b.toString();
    }

    static String fromRows(String rows) {
        StringBuilder b = new StringBuilder();
        int start = 0;
        while (start <= rows.length()) {
            int semi = rows.indexOf(';', start);
            String row = semi < 0 ? rows.substring(start) : rows.substring(start, semi);
            if (b.length() > 0) {
                b.append('\n');
            }
            int cs = 0;
            boolean firstCell = true;
            while (cs <= row.length()) {
                int comma = row.indexOf(',', cs);
                if (!firstCell) {
                    b.append('\t');
                }
                b.append((comma < 0 ? row.substring(cs) : row.substring(cs, comma)).trim());
                firstCell = false;
                if (comma < 0) {
                    break;
                }
                cs = comma + 1;
            }
            if (semi < 0) {
                break;
            }
            start = semi + 1;
        }
        return b.toString();
    }

    private String editData(String v) {
        String table = fromRows(v);
        if (table.indexOf('\n') < 0) {
            return "Give a row naming the series and at least one row of values";
        }
        return editGraphic(DocGraphics::chart, NO_CHART, g -> g.withBody(table));
    }

    private String chartTitle(String v) {
        return editGraphic(DocGraphics::chart, NO_CHART, g -> g.withTitle(v.trim()));
    }

    private String flag(int bit, String v) {
        return editGraphic(DocGraphics::chart, NO_CHART, g -> g.withFlag(bit, v == null
                ? (g.flags & bit) == 0 : "on".equalsIgnoreCase(v.trim()) || "yes".equalsIgnoreCase(v.trim())));
    }

    // ------------------------------------------------------------------ ink

    private void registerInk(CommandSet set) {
        set.add(new OfficeCommand("draw.select", DRAW, "Tools", "Select", FontImage.MATERIAL_NEAR_ME,
                a -> view.setInkListener(null)));
        set.add(pen("draw.pen", "Pen", FontImage.MATERIAL_CREATE, DrawingGraphic.PEN, 1.5f));
        set.add(pen("draw.pencil", "Pencil", FontImage.MATERIAL_EDIT, DrawingGraphic.PENCIL, 1));
        set.add(pen("draw.highlighter", "Highlighter", FontImage.MATERIAL_BORDER_COLOR, DrawingGraphic.HIGHLIGHTER, 12));
        set.add(new OfficeCommand("draw.addPen", DRAW, "Pens", "Add pen", FontImage.MATERIAL_ADD,
                a -> ask("Add pen", "A color as #rrggbb and a width in points", "#c00000 2", this::addPen))
                .arg("a color as #rrggbb and a width in points", this::addPen));
        set.add(new OfficeCommand("draw.eraser", DRAW, "Tools", "Eraser", FontImage.MATERIAL_AUTO_FIX_NORMAL,
                a -> view.setInkListener(this::erase)));
        set.add(new OfficeCommand("draw.lasso", DRAW, "Tools", "Lasso select", FontImage.MATERIAL_GESTURE,
                a -> view.setInkListener(this::lasso)));
        set.add(cmd("draw.inkToShape", DRAW, "Convert", "Ink to shape", FontImage.MATERIAL_CATEGORY,
                DocGraphics::ink, NO_INK, a -> say("Ink to shape", inkToShape())));
        set.add(cmd("draw.replay", DRAW, "Replay", "Ink replay", FontImage.MATERIAL_REPLAY,
                DocGraphics::ink, NO_INK, a -> replay()));
        set.add(new OfficeCommand("review.hideInk", "Review", "Ink", "Hide ink", FontImage.MATERIAL_VISIBILITY_OFF,
                a -> {
                    hideInk = !hideInk;
                    view.setInkHidden(hideInk);
                }));
    }

    private OfficeCommand pen(String id, String label, char icon, String name, float width) {
        return new OfficeCommand(id, DRAW, "Pens", label, icon, a -> startPen(name, width, null))
                .arg("a color as #rrggbb", v -> startPen(name, width, v));
    }

    private String startPen(String name, float width, String color) {
        int c = color == null ? DrawingGraphic.HIGHLIGHTER.equals(name) ? 0xffff00 : 0
                : parseColor(color);
        if (c < 0) {
            return "Give a color as #rrggbb";
        }
        tool = name;
        penColor = c;
        penWidth = width;
        view.setInkListener(this::stroke);
        return null;
    }

    private String addPen(String v) {
        String t = v.trim();
        int sp = t.indexOf(' ');
        int c = parseColor(sp < 0 ? t : t.substring(0, sp));
        if (c < 0) {
            return "Give a color as #rrggbb";
        }
        float w = sp < 0 ? 1.5f : Ask.number(t.substring(sp + 1), 1.5f);
        tool = DrawingGraphic.PEN;
        penColor = c;
        penWidth = Math.max(0.25f, Math.min(24, w));
        view.setInkListener(this::stroke);
        return null;
    }

    private static int parseColor(String s) {
        String t = s.trim();
        if (t.length() > 0 && t.charAt(0) == '#') {
            t = t.substring(1);
        }
        if (t.length() != 6) {
            return -1;
        }
        try {
            return Integer.parseInt(t, 16);
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    // the ink drawing laid out on a page, with its box
    private LayoutItem inkOn(int page) {
        DocumentLayout l = view.getLayout();
        if (page < 0 || page >= l.getPageCount()) {
            return null;
        }
        for (LayoutItem it : l.getPage(page).getItems()) {
            if (it.picture != null && it.picture.shape != null && ink(it.picture.shape)) {
                return it;
            }
        }
        return null;
    }

    private Found foundFor(Picture p) {
        for (Paragraph para : DocWalk.paragraphs(model().getDocument())) {
            for (int i = 0; i < para.text.length(); i++) {
                if (para.text.objectAt(i) instanceof Picture && ((Picture) para.text.objectAt(i)).id.equals(p.id)) {
                    return new Found(para, i, (Picture) para.text.objectAt(i));
                }
            }
        }
        return null;
    }

    /// Adds a stroke drawn on `page`, in page points, to that page's ink drawing, starting
    /// one at the paragraph above the stroke when the page has none.
    void stroke(int page, float[] points) {
        if (points.length < 2) {
            return;
        }
        float[] b = DrawingGraphic.bounds(points);
        LayoutItem at = inkOn(page);
        Found f = at == null ? null : foundFor(at.picture);
        if (f != null) {
            // a stroke above the drawing moves the drawing up and its strokes down by as much
            float up = Math.max(0, Math.min(f.picture.offsetY, at.y - b[1] + penWidth));
            DrawingGraphic g = f.picture.shape.graphic;
            if (up > 0) {
                DrawingGraphic moved = g.withBody("");
                for (DrawingGraphic.InkStroke s : g.strokes()) {
                    moved = moved.withStroke(s.tool, s.color, s.width, shift(s.points, 0, -up));
                }
                g = moved;
            }
            float ox = at.x;
            float oy = at.y - up;
            g = g.withStroke(tool, penColor, penWidth, shift(points, ox, oy));
            float w = Math.max(f.picture.width, b[2] - ox + penWidth);
            float h = Math.max(f.picture.height + up, b[3] - oy + penWidth);
            replace(f, f.picture.withShape(f.picture.shape.withGraphic(g)).withSize(w, h)
                    .withWrap(f.picture.wrap, f.picture.align, f.picture.offsetY - up, f.picture.distance));
            return;
        }
        newInk(page, points, b);
    }

    private void newInk(int page, float[] points, float[] b) {
        DocumentLayout l = view.getLayout();
        if (page < 0 || page >= l.getPageCount()) {
            return;
        }
        LayoutPage lp = l.getPage(page);
        String para = null;
        float top = 0;
        for (LayoutItem it : lp.getItems()) {
            if (it.kind == LayoutItem.TEXT && it.paragraphId != null && it.picture == null
                    && (para == null || it.y <= b[1] && it.y > top)) {
                para = it.paragraphId;
                top = it.y;
            }
        }
        if (para == null) {
            return;
        }
        for (LayoutItem it : lp.getItems()) {
            if (para.equals(it.paragraphId)) {
                top = Math.min(top, it.y);
            }
        }
        PageSpec spec = model().getDocument().page;
        float pad = penWidth;
        float oy = Math.max(0, b[1] - top - pad);
        float ox = spec.left;
        float[] rel = shift(points, ox, top + oy);
        DrawingGraphic g = DrawingGraphic.ink().withStroke(tool, penColor, penWidth, rel);
        float w = Math.max(8, spec.width - spec.left - spec.right);
        float h = Math.max(8, b[3] - top - oy + pad);
        Picture p = Picture.shape(model().newId('i'), DrawingShape.of(g), w, h)
                .withWrap(Picture.IN_FRONT, Picture.LEFT, oy, 0);
        model().insertObject(new TextPosition(para, 0), p);
    }

    private static float[] shift(float[] points, float dx, float dy) {
        float[] out = new float[points.length];
        for (int i = 0; i + 1 < points.length; i += 2) {
            out[i] = Math.max(0, points[i] - dx);
            out[i + 1] = Math.max(0, points[i + 1] - dy);
        }
        return out;
    }

    /// Erases every stroke the eraser's path passes over.
    void erase(int page, float[] points) {
        LayoutItem at = inkOn(page);
        Found f = at == null ? null : foundFor(at.picture);
        if (f == null) {
            return;
        }
        DrawingGraphic g = f.picture.shape.graphic;
        for (int i = 0; i + 1 < points.length; i += 2) {
            g = g.erase(points[i] - at.x, points[i + 1] - at.y, 6);
        }
        replace(f, f.picture.withShape(f.picture.shape.withGraphic(g)));
    }

    private float[] lassoBox;

    /// Selects the ink drawing and remembers the box the lasso encloses, which ink to shape
    /// then converts.
    void lasso(int page, float[] points) {
        LayoutItem at = inkOn(page);
        if (at == null) {
            return;
        }
        float[] b = DrawingGraphic.bounds(points);
        lassoBox = new float[] {b[0] - at.x, b[1] - at.y, b[2] - at.x, b[3] - at.y};
        Found f = foundFor(at.picture);
        if (f != null) {
            view.setSelection(new TextPosition(f.paragraph.id, f.offset),
                    new TextPosition(f.paragraph.id, f.offset + 1));
        }
    }

    /// The strokes of the ink drawing -- those the lasso enclosed, or all -- that read as a
    /// line, a rectangle or an oval, replaced by real shapes.
    String inkToShape() {
        Found f = find(DocGraphics::ink);
        if (f == null) {
            return NO_INK;
        }
        DrawingGraphic g = f.picture.shape.graphic;
        DrawingGraphic pool = lassoBox == null ? g : g.lasso(lassoBox[0], lassoBox[1], lassoBox[2], lassoBox[3], true);
        DrawingGraphic keep = g.withBody("");
        List<Picture> made = new ArrayList<Picture>();
        List<DrawingGraphic.InkStroke> chosen = pool.strokes();
        for (DrawingGraphic.InkStroke s : g.strokes()) {
            String geometry = contains(chosen, s) ? DrawingGraphic.recognize(s.points) : null;
            if (geometry == null) {
                keep = keep.withStroke(s.tool, s.color, s.width, s.points);
                continue;
            }
            float[] b = DrawingGraphic.bounds(s.points);
            boolean line = "line".equals(geometry);
            DrawingShape shape = DrawingShape.of(geometry).withLine(s.color, s.width);
            if (!line) {
                shape = shape.withFill(-1);
            }
            made.add(Picture.shape(model().newId('i'), shape, Math.max(2, b[2] - b[0]), Math.max(2, b[3] - b[1]))
                    .withWrap(Picture.IN_FRONT, Picture.LEFT, f.picture.offsetY + b[1], 0));
        }
        lassoBox = null;
        if (made.isEmpty()) {
            return "No stroke looks like a shape";
        }
        Paragraph p = f.paragraph.withText(f.paragraph.text.withObject(f.offset,
                f.picture.withShape(f.picture.shape.withGraphic(keep))));
        model().replaceParagraph(p);
        for (Picture m : made) {
            model().insertObject(new TextPosition(p.id, f.offset + 1), m);
        }
        return null;
    }

    private static boolean contains(List<DrawingGraphic.InkStroke> list, DrawingGraphic.InkStroke s) {
        for (DrawingGraphic.InkStroke o : list) {
            if (java.util.Arrays.equals(o.points, s.points) && o.color == s.color) {
                return true;
            }
        }
        return false;
    }

    /// Plays the ink drawing back, stroke by stroke, in a dialog.
    private void replay() {
        Found f = find(DocGraphics::ink);
        if (f == null) {
            say("Ink replay", NO_INK);
            return;
        }
        Picture pic = f.picture;
        int total = Math.max(1, pic.shape.graphic.pointCount());
        int[] shown = {0};
        LayoutPainter painter = new LayoutPainter(view.getLayout().getMeasurer());
        ReplayCanvas canvas = new ReplayCanvas(pic, painter, shown);
        Dialog d = new Dialog("Ink replay", new BorderLayout());
        d.add(BorderLayout.CENTER, canvas);
        d.setDisposeWhenPointerOutOfBounds(true);
        UITimer.timer(30, true, d, () -> {
            shown[0] = Math.min(total, shown[0] + Math.max(1, total / 60));
            canvas.repaint();
        });
        d.showPacked(BorderLayout.CENTER, false);
    }

    /// Paints an ink drawing as it stood after its first `shown[0]` points.
    private static final class ReplayCanvas extends Component {
        private final Picture pic;
        private final LayoutPainter painter;
        private final int[] shown;

        ReplayCanvas(Picture pic, LayoutPainter painter, int[] shown) {
            this.pic = pic;
            this.painter = painter;
            this.shown = shown;
        }

        @Override
        public void paint(Graphics g) {
            Picture frame = pic.withShape(pic.shape.withGraphic(pic.shape.graphic.replay(shown[0])));
            g.setColor(0xffffff);
            g.fillRect(getX(), getY(), getWidth(), getHeight());
            painter.paintPicture(g, frame, getX(), getY(), getWidth(), getHeight());
        }

        @Override
        protected Dimension calcPreferredSize() {
            return new Dimension(Math.round(pic.width * 1.5f), Math.round(pic.height * 1.5f));
        }
    }

    // ------------------------------------------------------------------ arrange

    private void registerArrange(CommandSet set) {
        Kind k = ANY;
        set.add(new OfficeCommand("arrange.group", "Layout", "Arrange", "Group", FontImage.MATERIAL_GROUP_WORK,
                a -> {
                    Runnable[] acts = {() -> tellGroup(group("group")), () -> tellGroup(group("ungroup"))};
                    Ask.choose(a, "Group", new String[] {"Group", "Ungroup"}, -1, acts);
                }).arg("group or ungroup", this::group));
        set.add(cmd("arrange.rotate", "Layout", "Arrange", "Rotate", FontImage.MATERIAL_ROTATE_RIGHT, k, NO_SHAPE,
                a -> choose(a, "Rotate", new String[] {"Right 90", "Left 90"}, this::rotate))
                .arg("right or left", this::rotate));
        set.add(cmd("arrange.rotation", FORMAT, "Size", "Rotation", FontImage.MATERIAL_ROTATE_90_DEGREES_CCW, k,
                NO_SHAPE, a -> ask("Rotation", "Degrees, clockwise", "0", this::rotation))
                .arg("degrees, clockwise", this::rotation));
        set.add(cmd("shape.textDirection", FORMAT, "Text", "Text direction", FontImage.MATERIAL_TEXT_ROTATE_VERTICAL,
                k, NO_SHAPE, a -> say("Text direction", editShape(k, NO_SHAPE,
                        s -> s.withVerticalText(!s.verticalText)))));
        set.add(new OfficeCommand("layout.textDirection", "Layout", "Text", "Text direction",
                FontImage.MATERIAL_TEXT_ROTATE_VERTICAL, a -> say("Text direction", textDirection(set, null)))
                .arg("horizontal, down or up", v -> textDirection(set, v)));
    }

    /// The way text runs in the selected text box, or in the current table cell when no shape
    /// is selected: horizontal, down (top to bottom) or up (bottom to top). Null steps to the
    /// next of the three.
    private String textDirection(CommandSet set, String v) {
        if (find(ANY) == null) {
            return set.run("table.textDirection", v);
        }
        String t = v == null ? "" : v.trim();
        if (v != null && !"up".equals(t) && !"down".equals(t) && !"horizontal".equals(t)) {
            return "Say horizontal, down or up";
        }
        return editShape(ANY, NO_SHAPE, s -> "up".equals(t) ? s.withUpwardText()
                : "down".equals(t) ? s.withVerticalText(true) : "horizontal".equals(t) ? s.withVerticalText(false)
                : !s.verticalText ? s.withVerticalText(true) : s.upwardText ? s.withVerticalText(false)
                : s.withUpwardText());
    }

    private String rotate(String v) {
        String t = v == null ? "" : v.trim();
        int by = t.regionMatches(true, 0, "left", 0, 4) ? -90 : t.regionMatches(true, 0, "right", 0, 5) ? 90 : 0;
        if (by == 0) {
            return "Rotate right or left";
        }
        return editShape(ANY, NO_SHAPE, s -> s.withRotation(s.rotation + by));
    }

    private String rotation(String v) {
        float d = Ask.number(v, Float.NaN);
        if (Float.isNaN(d)) {
            return "Give the rotation in degrees";
        }
        return editShape(ANY, NO_SHAPE, s -> s.withRotation(Math.round(d)));
    }
}
