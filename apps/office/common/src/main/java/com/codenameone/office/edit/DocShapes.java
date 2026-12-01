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

import com.codename1.ui.FontImage;
import com.codename1.wordprocessing.DocumentModel;
import com.codename1.wordprocessing.DocumentView;
import com.codename1.wordprocessing.DrawingShape;
import com.codename1.wordprocessing.Inline;
import com.codename1.wordprocessing.Paragraph;
import com.codename1.wordprocessing.Picture;
import com.codename1.wordprocessing.TextPosition;
import com.codenameone.office.commands.Ask;
import com.codenameone.office.commands.CommandSet;
import com.codenameone.office.commands.OfficeCommand;

/// Floating shapes and text boxes: inserting them, and the Shape Format commands (fill,
/// outline, shadow, text placement) and WordArt text styles. A shape command works on the
/// drawing in the caret's paragraph, or else on the document's first drawing.
final class DocShapes {
    private static final String INSERT = "Insert";
    private static final String FORMAT = "Shape Format";
    private static final String NO_SHAPE = "There is no shape";
    private static final String COLOR_HINT = "Give a color as #rrggbb, or none";
    private static final String[] SHAPE_LABELS = {"Rectangle", "Rounded rectangle", "Oval",
        "Triangle", "Diamond", "Right arrow", "Left arrow", "Up arrow", "Down arrow", "Star",
        "Heart", "Callout", "Rounded callout", "Cloud", "Line"};
    private static final String[] SHAPES = {"rect", "roundRect", "ellipse", "triangle", "diamond",
        "rightArrow", "leftArrow", "upArrow", "downArrow", "star5", "heart", "wedgeRectCallout",
        "wedgeRoundRectCallout", "cloud", "line"};
    private static final String[] ANCHOR_LABELS = {"Top", "Middle", "Bottom"};
    private static final String[] ANCHORS = {DrawingShape.TOP, DrawingShape.MIDDLE, DrawingShape.BOTTOM};
    private static final String[] WORD_ART_LABELS = {"Fill black", "Fill blue", "Fill orange, outline",
        "Outline only", "Fill gold, outline"};
    // text color, outline color (-1 none) per WordArt style
    private static final int[][] WORD_ART = {{0x000000, -1}, {0x4472c4, -1}, {0xed7d31, 0x833c0b},
        {0xffffff, 0x000000}, {0xffc000, 0x7f6000}};
    private final DocumentView view;

    DocShapes(DocumentView view) {
        this.view = view;
    }

    /// A drawing and where it sits.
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

    /// Changes a drawing.
    private interface ShapeEdit {
        /// The changed drawing.
        DrawingShape apply(DrawingShape s);
    }

    private DocumentModel model() {
        return view.getModel();
    }

    private Found target() {
        TextPosition[] sel = view.getSelection();
        TextPosition c = view.getCaret();
        String at = sel != null ? sel[0].paragraphId : c == null ? null : c.paragraphId;
        Found first = null;
        for (Paragraph p : DocWalk.paragraphs(model().getDocument())) {
            for (int i = 0; i < p.text.length(); i++) {
                Inline o = p.text.objectAt(i);
                if (o instanceof Picture && ((Picture) o).shape != null) {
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

    private boolean hasShape() {
        return target() != null;
    }

    private String edit(ShapeEdit e) {
        Found f = target();
        if (f == null) {
            return NO_SHAPE;
        }
        Picture p = f.picture.withShape(e.apply(f.picture.shape));
        model().replaceParagraph(f.paragraph.withText(f.paragraph.text.withObject(f.offset, p)));
        return null;
    }

    private OfficeCommand shapeCommand(String id, String group, String label, char icon,
            OfficeCommand.Action a) {
        return new OfficeCommand(id, FORMAT, group, label, icon, a).enabledWhen(this::hasShape, NO_SHAPE);
    }

    void register(CommandSet set) {
        set.add(new OfficeCommand("insert.shape", INSERT, "Illustrations", "Shapes", FontImage.MATERIAL_CATEGORY,
                a -> {
                    Runnable[] acts = new Runnable[SHAPES.length];
                    for (int i = 0; i < acts.length; i++) {
                        final String s = SHAPES[i];
                        acts[i] = () -> insertShape(s);
                    }
                    Ask.choose(a, "Shapes", SHAPE_LABELS, -1, acts);
                }).keywords("rectangle oval arrow callout line").arg("a shape: " + join(SHAPE_LABELS),
                        this::insertShape));
        set.add(new OfficeCommand("insert.textBox", INSERT, "Text", "Text box", FontImage.MATERIAL_TEXT_FIELDS,
                a -> {
                    String v = Ask.value("Text box", "The text in the box", "");
                    if (v != null) {
                        insertTextBox(v);
                    }
                }).keywords("frame").arg("the text in the box", this::insertTextBox));
        set.add(new OfficeCommand("insert.wordArt", INSERT, "Text", "WordArt", FontImage.MATERIAL_TEXT_FORMAT,
                a -> {
                    String v = Ask.value("WordArt", "The WordArt's text", "Your text here");
                    if (v != null) {
                        say("WordArt", insertWordArt(v));
                    }
                }).keywords("fancy title text effect").arg("the WordArt's text", this::insertWordArt));
        set.add(shapeCommand("shape.fill", "Shape Styles", "Shape fill", FontImage.MATERIAL_FORMAT_COLOR_FILL, a -> {
            String v = Ask.value("Shape fill", COLOR_HINT, "#4472c4");
            if (v != null) {
                say("Shape fill", fill(v));
            }
        }).arg("a color as #rrggbb, or none", this::fill));
        set.add(shapeCommand("shape.outline", "Shape Styles", "Shape outline", FontImage.MATERIAL_BORDER_COLOR, a -> {
            String v = Ask.value("Shape outline", "A color as #rrggbb and a width in points, or none",
                    "#000000 1");
            if (v != null) {
                say("Shape outline", outline(v));
            }
        }).arg("a color as #rrggbb and a width in points, or none", this::outline));
        set.add(shapeCommand("shape.effects", "Shape Styles", "Shape effects", FontImage.MATERIAL_FILTER_DRAMA, a -> {
            Runnable[] acts = {() -> effects("none"), () -> effects("shadow")};
            Ask.choose(a, "Shape effects", new String[] {"No shadow", "Drop shadow"}, -1, acts);
        }).arg("shadow or none", this::effects));
        set.add(shapeCommand("shape.alignText", "Text", "Align text", FontImage.MATERIAL_VERTICAL_ALIGN_CENTER, a -> {
            Runnable[] acts = new Runnable[ANCHORS.length];
            for (int i = 0; i < acts.length; i++) {
                final String s = ANCHORS[i];
                acts[i] = () -> alignText(s);
            }
            Ask.choose(a, "Align text", ANCHOR_LABELS, -1, acts);
        }).arg("top, middle or bottom", this::alignText));
        set.add(shapeCommand("wordArt.style", "WordArt Styles", "WordArt styles", FontImage.MATERIAL_TEXT_FORMAT, a -> {
            Runnable[] acts = new Runnable[WORD_ART_LABELS.length];
            for (int i = 0; i < acts.length; i++) {
                final String s = WORD_ART_LABELS[i];
                acts[i] = () -> wordArt(s);
            }
            Ask.choose(a, "WordArt styles", WORD_ART_LABELS, -1, acts);
        }).arg(join(WORD_ART_LABELS), this::wordArt));
        set.add(shapeCommand("wordArt.textFill", "WordArt Styles", "Text fill", FontImage.MATERIAL_FORMAT_COLOR_TEXT, a -> {
            String v = Ask.value("Text fill", "A color as #rrggbb", "#000000");
            if (v != null) {
                say("Text fill", textFill(v));
            }
        }).arg("a color as #rrggbb", this::textFill));
        set.add(shapeCommand("wordArt.textOutline", "WordArt Styles", "Text outline", FontImage.MATERIAL_BORDER_STYLE, a -> {
            String v = Ask.value("Text outline", COLOR_HINT, "#000000");
            if (v != null) {
                say("Text outline", textOutline(v));
            }
        }).arg("a color as #rrggbb, or none", this::textOutline));
        set.add(shapeCommand("shape.link", "Shape Styles", "Link", FontImage.MATERIAL_LINK, a -> {
            String v = Ask.value("Link", "A web address or #bookmark; empty removes the link", "https://");
            if (v != null) {
                say("Link", link(v));
            }
        }).keywords("hyperlink url").arg("a web address or #bookmark, or none", this::link));
        set.add(shapeCommand("wordArt.transform", "WordArt Styles", "Transform", FontImage.MATERIAL_TEXT_ROTATION_ANGLEUP,
                a -> {
                    Runnable[] acts = new Runnable[WARPS.length];
                    for (int i = 0; i < acts.length; i++) {
                        final String w = WARPS[i];
                        acts[i] = () -> say("Transform", transform(w));
                    }
                    Ask.choose(a, "Transform", WARP_LABELS, -1, acts);
                }).arg(join(WARPS), this::transform));
    }

    /// Sets or removes the hyperlink on the shape: a web address, or `#bookmark`. A tap
    /// follows it in a read-only view, a double tap in an editable one.
    String link(String v) {
        Found f = target();
        if (f == null) {
            return NO_SHAPE;
        }
        String url = v == null ? "" : v.trim();
        com.codename1.wordprocessing.TextStyle st = f.paragraph.text.styleAt(f.offset);
        com.codename1.wordprocessing.RichText t = f.paragraph.text;
        com.codename1.wordprocessing.RichText one = com.codename1.wordprocessing.RichText.of(f.picture,
                st.withLink(url.length() == 0 || "none".equals(url) ? null : url));
        t = t.delete(f.offset, f.offset + 1).insert(f.offset, one);
        model().replaceParagraph(f.paragraph.withText(t));
        return null;
    }

    private static final String[] WARPS = {DrawingShape.NO_WARP, DrawingShape.ARCH_UP, DrawingShape.ARCH_DOWN,
        DrawingShape.WAVE, DrawingShape.SLANT_UP};
    private static final String[] WARP_LABELS = {"No transform", "Arch up", "Arch down", "Wave", "Slant up"};

    /// Bends the shape's text along a WordArt path.
    String transform(String v) {
        final String w = v == null ? "" : v.trim();
        if (!DrawingShape.isWarp(w)) {
            return "Not a transform: " + v;
        }
        return edit(s -> s.withWarp(w));
    }

    private static void say(String title, String error) {
        if (error != null) {
            Ask.tell(title, error);
        }
    }

    private static String join(String[] values) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < values.length; i++) {
            if (i > 0) {
                b.append(i == values.length - 1 ? " or " : ", ");
            }
            b.append(values[i]);
        }
        return b.toString();
    }

    private static int index(String[] labels, String[] names, String v) {
        String t = v.trim();
        for (int i = 0; i < labels.length; i++) {
            if (labels[i].equalsIgnoreCase(t) || names[i].equalsIgnoreCase(t)) {
                return i;
            }
        }
        return -1;
    }

    /// A color as `#rrggbb`, -1 for `none`, or -2 when it is neither.
    static int color(String v) {
        String t = v.trim();
        if ("none".equalsIgnoreCase(t)) {
            return -1;
        }
        int hash = t.indexOf('#');
        if (hash < 0 || hash + 7 > t.length()) {
            return -2;
        }
        try {
            return Integer.parseInt(t.substring(hash + 1, hash + 7), 16);
        } catch (NumberFormatException e) {
            return -2;
        }
    }

    private void insert(Picture p) {
        DocumentModel m = model();
        TextPosition next = m.insertObject(DocInserts.caret(view), p);
        view.setCaret(next);
    }

    private String insertShape(String v) {
        int i = index(SHAPE_LABELS, SHAPES, v);
        if (i < 0) {
            return "There is no such shape";
        }
        boolean line = "line".equals(SHAPES[i]);
        insert(Picture.shape(model().newId('i'), DrawingShape.of(SHAPES[i]), 144, line ? 2 : 96));
        return null;
    }

    private String insertTextBox(String v) {
        insert(Picture.shape(model().newId('i'), DrawingShape.textBox(v), 180, 72)
                .withWrap(Picture.SQUARE, Picture.LEFT, 0, 9));
        return null;
    }

    // a text box with neither fill nor outline in the first WordArt style
    private String insertWordArt(String v) {
        if (v.trim().length() == 0) {
            return "Give the WordArt's text";
        }
        insert(Picture.shape(model().newId('i'), DrawingShape.textBox(v.trim()), 360, 72)
                .withWrap(Picture.SQUARE, Picture.LEFT, 0, 9));
        return wordArt(WORD_ART_LABELS[0]);
    }

    private String fill(String v) {
        final int c = color(v);
        if (c == -2) {
            return COLOR_HINT;
        }
        return edit(s -> s.withFill(c));
    }

    private String outline(String v) {
        String t = v.trim();
        if ("none".equalsIgnoreCase(t)) {
            return edit(s -> s.withLine(-1, s.lineWidth));
        }
        if (t.indexOf('#') < 0 && Ask.number(t, -1) > 0) {
            // a width alone draws a black outline
            t = "#000000 " + t;
        }
        final int c = color(t);
        if (c < 0) {
            return COLOR_HINT;
        }
        String rest = t.substring(t.indexOf('#') + 7).trim();
        final float width = rest.length() == 0 ? 1 : Ask.number(rest, -1);
        if (width < 0.25f || width > 24) {
            return "The width is 0.25 to 24 points";
        }
        return edit(s -> s.withLine(c, width));
    }

    private String effects(String v) {
        String t = v.trim();
        final boolean on = "shadow".equalsIgnoreCase(t);
        if (!on && !"none".equalsIgnoreCase(t)) {
            return "Say shadow or none";
        }
        return edit(s -> s.withShadow(on));
    }

    private String alignText(String v) {
        final int i = index(ANCHOR_LABELS, ANCHORS, v);
        if (i < 0) {
            return "Say top, middle or bottom";
        }
        return edit(s -> s.withAnchor(ANCHORS[i]));
    }

    private String wordArt(String v) {
        final int i = index(WORD_ART_LABELS, WORD_ART_LABELS, v);
        if (i < 0) {
            return "There is no such WordArt style";
        }
        // WordArt is large bold text on a shape with neither fill nor outline
        return edit(s -> s.withFill(-1).withLine(-1, s.lineWidth)
                .withTextLook(WORD_ART[i][0], WORD_ART[i][1], Math.max(s.textSize, 36), true));
    }

    private String textFill(String v) {
        final int c = color(v);
        if (c < 0) {
            return "Give a color as #rrggbb";
        }
        return edit(s -> s.withTextLook(c, s.textOutline, s.textSize, s.bold));
    }

    private String textOutline(String v) {
        final int c = color(v);
        if (c == -2) {
            return COLOR_HINT;
        }
        return edit(s -> s.withTextLook(s.textColor, c, s.textSize, s.bold));
    }
}
