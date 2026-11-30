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
import com.codename1.ui.FontImage;
import com.codename1.wordprocessing.Block;
import com.codename1.wordprocessing.DocumentModel;
import com.codename1.wordprocessing.DocumentView;
import com.codename1.wordprocessing.Inline;
import com.codename1.wordprocessing.Paragraph;
import com.codename1.wordprocessing.Picture;
import com.codename1.wordprocessing.Table;
import com.codename1.wordprocessing.TextPosition;
import com.codename1.wordprocessing.TextStyle;
import com.codenameone.office.commands.Ask;
import com.codenameone.office.commands.CommandSet;
import com.codenameone.office.commands.OfficeCommand;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/// The Picture Format and Arrange commands (alternative text, size, text wrapping, position,
/// stacking, the selection pane), the paragraph border, and the style commands that work on the
/// styles a document uses. A picture command works on the picture in the caret's paragraph, or
/// else on the document's first picture.
final class DocPictures {
    private static final String PICTURE = "Layout";
    private static final String HOME = "Home";
    private static final String NORMAL = "Normal";
    private static final String NO_PICTURE = "There is no picture";
    private static final String[] WRAP_LABELS = {"In line with text", "Square", "Top and bottom",
        "Behind text", "In front of text"};
    private static final String[] WRAPS = {Picture.INLINE, Picture.SQUARE, Picture.TOP_BOTTOM,
        Picture.BEHIND, Picture.IN_FRONT};
    private static final String[] ALIGN_LABELS = {"Left", "Center", "Right"};
    private static final String[] ALIGNS = {Picture.LEFT, Picture.CENTER, Picture.RIGHT};
    /// Stacking order from the back: behind the text, in the text, in front of it.
    private static final String[] STACK = {Picture.BEHIND, Picture.INLINE, Picture.IN_FRONT};
    private static final String[] STYLES = {NORMAL, "Heading1", "Heading2", "Heading3", "Quote", "Title"};
    private static final String[] BORDER_LABELS = {"No border", "Bottom border", "Box border"};

    private final DocumentView view;

    DocPictures(DocumentView view) {
        this.view = view;
    }

    private DocumentModel model() {
        return view.getModel();
    }

    /// A picture and where it sits.
    static final class Found {
        final Paragraph paragraph;
        final int offset;
        final Picture picture;

        Found(Paragraph paragraph, int offset, Picture picture) {
            this.paragraph = paragraph;
            this.offset = offset;
            this.picture = picture;
        }
    }

    /// Changes a picture.
    interface PictureEdit {
        /// The changed copy of `p`.
        ///
        /// #### Parameters
        ///
        /// - `p`: the picture
        ///
        /// #### Returns
        ///
        /// the copy
        Picture apply(Picture p);
    }

    private static void collect(Paragraph p, List<Found> out) {
        int n = p.text.length();
        for (int i = 0; i < n; i++) {
            Inline o = p.text.objectAt(i);
            if (o instanceof Picture) {
                out.add(new Found(p, i, (Picture) o));
            }
        }
    }

    private List<Found> pictures() {
        List<Found> out = new ArrayList<Found>();
        for (Paragraph p : DocWalk.paragraphs(model().getDocument())) {
            collect(p, out);
        }
        return out;
    }

    private String caretParagraph() {
        TextPosition[] sel = view.getSelection();
        if (sel != null) {
            return sel[0].paragraphId;
        }
        TextPosition c = view.getCaret();
        return c == null ? null : c.paragraphId;
    }

    /// The picture the commands act on, or null.
    Found target() {
        List<Found> all = pictures();
        if (all.isEmpty()) {
            return null;
        }
        String at = caretParagraph();
        for (Found f : all) {
            if (f.paragraph.id.equals(at)) {
                return f;
            }
        }
        return all.get(0);
    }

    private boolean hasPicture() {
        return target() != null;
    }

    private void replace(Found f, Picture p) {
        model().replaceParagraph(f.paragraph.withText(f.paragraph.text.withObject(f.offset, p)));
    }

    /// A copy of `p` with a new size and description, keeping its image and wrapping.
    static Picture rebuilt(Picture p, float w, float h, String description) {
        if (p.shape != null) {
            // a drawing has no image to rebuild from: it keeps its drawing and only resizes
            return p.withSize(w, h);
        }
        Picture q = p.isLinked() ? Picture.linked(p.id, p.source, w, h, description)
                : new Picture(p.id, p.data(), p.mimeType, w, h, description);
        return q.withWrap(p.wrap, p.align, p.offsetY, p.distance).withFormat(p.format);
    }

    String edit(PictureEdit e) {
        Found f = target();
        if (f == null) {
            return NO_PICTURE;
        }
        replace(f, e.apply(f.picture));
        return null;
    }

    OfficeCommand pictureCommand(String id, String group, String label, char icon,
            OfficeCommand.Action a) {
        return new OfficeCommand(id, PICTURE, group, label, icon, a).enabledWhen(this::hasPicture, NO_PICTURE);
    }

    void register(CommandSet set) {
        altText(set, "picture.altText");
        altText(set, "object.altText");
        set.add(pictureCommand("picture.size", "Size", "Size", FontImage.MATERIAL_PHOTO_SIZE_SELECT_LARGE, a -> {
            Found f = target();
            String v = Ask.value("Picture width", "The width in points; the height keeps the proportions",
                    f == null ? "" : Integer.toString((int) f.picture.width));
            if (v != null) {
                size(v);
            }
        }).arg("the width in points", this::size));
        set.add(pictureCommand("picture.reset", "Adjust", "Reset picture", FontImage.MATERIAL_RESTORE,
                a -> reset()));
        choice(set, "arrange.wrap", "Wrap text", WRAP_LABELS, WRAPS, true);
        choice(set, "arrange.position", "Position", ALIGN_LABELS, ALIGNS, false);
        set.add(pictureCommand("arrange.align", "Arrange", "Align", FontImage.MATERIAL_FORMAT_ALIGN_CENTER, a -> {
            Runnable[] acts = new Runnable[ALIGNS.length];
            for (int i = 0; i < ALIGNS.length; i++) {
                final String al = ALIGNS[i];
                acts[i] = () -> edit(p -> p.withWrap(p.wrap, al, p.offsetY, p.distance));
            }
            Ask.choose(a, "Align", ALIGN_LABELS, -1, acts);
        }).arg("left, center or right", v -> {
            final int i = index(ALIGNS, v.trim());
            if (i < 0) {
                return "Say left, center or right";
            }
            return edit(p -> p.withWrap(p.wrap, ALIGNS[i], p.offsetY, p.distance));
        }));
        set.add(pictureCommand("arrange.bringForward", "Arrange", "Bring forward",
                FontImage.MATERIAL_FLIP_TO_FRONT, a -> stack(1)));
        set.add(pictureCommand("arrange.sendBackward", "Arrange", "Send backward",
                FontImage.MATERIAL_FLIP_TO_BACK, a -> stack(-1)));
        set.add(new OfficeCommand("arrange.selectionPane", PICTURE, "Arrange", "Selection pane",
                FontImage.MATERIAL_LAYERS, this::selectionPane).arg("the number of the object to select", v -> {
                    int n = (int) Ask.number(v.trim(), -1);
                    return select(n - 1) ? null : "There is no such object";
                }));
        styles(set);
    }

    private void reset() {
        Found f = target();
        if (f == null) {
            return;
        }
        Picture p = f.picture;
        Picture q = rebuilt(p, p.width, p.height, p.description).withWrap(Picture.INLINE, Picture.LEFT, 0, 9)
                .withFormat(null);
        if (q.equals(p)) {
            Ask.tell("Reset picture", "The picture already has its original layout.");
            return;
        }
        replace(f, q);
    }

    private void altText(CommandSet set, String id) {
        set.add(pictureCommand(id, "Accessibility", "Alt text", FontImage.MATERIAL_CLOSED_CAPTION, a -> {
            Found f = target();
            String v = Ask.value("Alt text", "Describe the picture for people who cannot see it",
                    f == null || f.picture.description == null ? "" : f.picture.description);
            if (v != null) {
                describe(v);
            }
        }).arg("the description", this::describe));
    }

    private String describe(String v) {
        final String d = v.trim().length() == 0 ? null : v.trim();
        return edit(p -> rebuilt(p, p.width, p.height, d));
    }

    private String size(String v) {
        final float w = Ask.number(v.trim(), -1);
        if (w <= 0) {
            return "Give a width in points";
        }
        return edit(p -> rebuilt(p, w, Math.max(1, p.height * w / p.width), p.description));
    }

    private void choice(CommandSet set, String id, final String label, final String[] labels,
            final String[] values, final boolean wrap) {
        set.add(pictureCommand(id, label, label, wrap ? FontImage.MATERIAL_WRAP_TEXT
                : FontImage.MATERIAL_PICTURE_IN_PICTURE, a -> {
                    Runnable[] acts = new Runnable[values.length];
                    for (int i = 0; i < values.length; i++) {
                        final String v = values[i];
                        acts[i] = () -> place(v, wrap);
                    }
                    Ask.choose(a, label, labels, -1, acts);
                }).arg("one of " + join(values), v -> {
                    int i = index(values, v.trim());
                    if (i < 0) {
                        return "Say one of " + join(values);
                    }
                    place(values[i], wrap);
                    return null;
                }));
    }

    /// Sets the wrapping, or the horizontal place; placing an in-line picture floats it first.
    private void place(final String v, final boolean wrap) {
        edit(p -> wrap ? p.withWrap(v, p.align, p.offsetY, p.distance)
                : p.withWrap(Picture.INLINE.equals(p.wrap) ? Picture.SQUARE : p.wrap, v, p.offsetY, p.distance));
    }

    private static String join(String[] values) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < values.length; i++) {
            if (i > 0) {
                b.append(", ");
            }
            b.append(values[i]);
        }
        return b.toString();
    }

    private static int index(String[] values, String v) {
        for (int i = 0; i < values.length; i++) {
            if (values[i].equalsIgnoreCase(v)) {
                return i;
            }
        }
        return -1;
    }

    private void stack(int step) {
        Found f = target();
        if (f == null) {
            return;
        }
        int at = index(STACK, f.picture.wrap);
        // square and top-and-bottom wrapping sit in the text, as an in-line picture does
        int from = at < 0 ? 1 : at;
        int next = Math.max(0, Math.min(STACK.length - 1, from + step));
        if (next == from) {
            Ask.tell(step > 0 ? "Bring forward" : "Send backward", step > 0 ? "The picture is already in front."
                    : "The picture is already behind the text.");
            return;
        }
        Picture p = f.picture;
        replace(f, p.withWrap(STACK[next], p.align, p.offsetY, p.distance));
    }

    /// Every picture and table, in document order; `where` gets the place to select for each.
    private List<String> objects(List<TextPosition> where) {
        List<String> labels = new ArrayList<String>();
        int pics = 0;
        int tables = 0;
        for (Block b : model().getDocument().blocks) {
            List<Block> one = new ArrayList<Block>();
            one.add(b);
            List<Paragraph> in = new ArrayList<Paragraph>();
            DocWalk.collect(one, in);
            if (b instanceof Table && !in.isEmpty()) {
                tables++;
                labels.add("Table " + tables);
                where.add(new TextPosition(in.get(0).id, 0));
            }
            if (b instanceof Paragraph) {
                List<Found> fs = new ArrayList<Found>();
                collect((Paragraph) b, fs);
                for (Found f : fs) {
                    pics++;
                    labels.add("Picture " + pics + (f.picture.description == null ? "" : ": " + f.picture.description));
                    where.add(new TextPosition(f.paragraph.id, f.offset));
                }
            }
        }
        return labels;
    }

    private void selectionPane(Component anchor) {
        List<String> labels = objects(new ArrayList<TextPosition>());
        if (labels.isEmpty()) {
            Ask.tell("Selection pane", "The document has no pictures or tables.");
            return;
        }
        Runnable[] acts = new Runnable[labels.size()];
        for (int i = 0; i < acts.length; i++) {
            final int n = i;
            acts[i] = () -> select(n);
        }
        Ask.choose(anchor, "Selection pane", labels.toArray(new String[labels.size()]), -1, acts);
    }

    private boolean select(int n) {
        List<TextPosition> where = new ArrayList<TextPosition>();
        objects(where);
        if (n < 0 || n >= where.size()) {
            return false;
        }
        TextPosition p = where.get(n);
        view.setSelection(p, new TextPosition(p.paragraphId, p.offset + 1));
        return true;
    }

    // ---- Styles ----

    private void styles(CommandSet set) {
        set.add(new OfficeCommand("styles.apply", HOME, "Styles", "Apply styles", FontImage.MATERIAL_STYLE, a -> {
            Runnable[] acts = new Runnable[STYLES.length];
            for (int i = 0; i < STYLES.length; i++) {
                final String s = STYLES[i];
                acts[i] = () -> view.formatParagraphs(p -> p.withStyle(s));
            }
            Ask.choose(a, "Apply styles", STYLES, -1, acts);
        }).arg("the style name", this::applyStyle));
        set.add(new OfficeCommand("styles.pane", HOME, "Styles", "Styles pane", FontImage.MATERIAL_VIEW_LIST, a -> {
            Map<String, Integer> used = used();
            String[] labels = new String[used.size()];
            Runnable[] acts = new Runnable[labels.length];
            int i = 0;
            for (Map.Entry<String, Integer> e : used.entrySet()) {
                final String s = e.getKey();
                labels[i] = s + " (" + e.getValue() + ")";
                acts[i] = () -> view.formatParagraphs(p -> p.withStyle(s));
                i++;
            }
            Ask.choose(a, "Styles in use", labels, -1, acts);
        }).arg("the style to apply", this::applyStyle));
        set.add(new OfficeCommand("styles.inspector", HOME, "Styles", "Style inspector",
                FontImage.MATERIAL_MANAGE_SEARCH, a -> Ask.tell("Style inspector", inspect())));
        set.add(new OfficeCommand("styles.delete", HOME, "Styles", "Delete style", FontImage.MATERIAL_DELETE, a -> {
            String v = Ask.value("Delete style", "Paragraphs in this style go back to Normal", currentStyle());
            if (v != null) {
                String err = deleteStyle(v);
                if (err != null) {
                    Ask.tell("Delete style", err);
                }
            }
        }).arg("the style to delete", this::deleteStyle));
        set.add(new OfficeCommand("format.border", HOME, "Paragraph", "Paragraph border",
                FontImage.MATERIAL_BORDER_OUTER, a -> {
                    Runnable[] acts = new Runnable[BORDER_LABELS.length];
                    for (int i = 0; i < acts.length; i++) {
                        final int n = i;
                        acts[i] = () -> border(n);
                    }
                    Ask.choose(a, "Paragraph border", BORDER_LABELS, -1, acts);
                }).arg("none, bottom or box", v -> {
                    String s = v.trim();
                    int n = index(new String[] {"none", "bottom", "box"}, s);
                    if (n < 0) {
                        return "Say none, bottom or box";
                    }
                    border(n);
                    return null;
                }));
    }

    private String applyStyle(String v) {
        final String s = v.trim();
        if (s.length() == 0) {
            return "Name a style";
        }
        view.formatParagraphs(p -> p.withStyle(s));
        return null;
    }

    private void border(int kind) {
        final int sides = kind == 0 ? 0 : kind == 1 ? Paragraph.BORDER_BOTTOM
                : Paragraph.BORDER_TOP | Paragraph.BORDER_BOTTOM | Paragraph.BORDER_LEFT | Paragraph.BORDER_RIGHT;
        view.formatParagraphs(p -> p.withBorders(sides, 0, sides == 0 ? 0 : 0.75f));
    }

    private Map<String, Integer> used() {
        Map<String, Integer> used = new LinkedHashMap<String, Integer>();
        for (Paragraph p : DocWalk.paragraphs(model().getDocument())) {
            Integer n = used.get(p.style);
            used.put(p.style, n == null ? 1 : n + 1);
        }
        return used;
    }

    private Paragraph caretParagraphBlock() {
        String id = caretParagraph();
        return id == null ? null : model().findParagraph(id);
    }

    private String currentStyle() {
        Paragraph p = caretParagraphBlock();
        return p == null ? NORMAL : p.style;
    }

    /// What the style inspector says about the caret's paragraph and text.
    String inspect() {
        Paragraph p = caretParagraphBlock();
        if (p == null) {
            return "Put the caret in a paragraph.";
        }
        TextPosition c = view.getCaret();
        int off = c == null ? 0 : Math.max(0, Math.min(p.text.length() - 1, c.offset));
        TextStyle t = p.text.length() == 0 ? TextStyle.DEFAULT : p.text.styleAt(off);
        StringBuilder b = new StringBuilder("Paragraph style: ").append(p.style).append("\nAlignment: ")
                .append(p.align).append("\nText: ");
        b.append(t.bold ? "bold " : "").append(t.italic ? "italic " : "").append(t.underline ? "underlined " : "");
        b.append(t.size > 0 ? (int) t.size + " pt" : "default size");
        return b.toString();
    }

    private String deleteStyle(String v) {
        String s = v.trim();
        if (s.length() == 0 || NORMAL.equals(s)) {
            return "The Normal style cannot be deleted";
        }
        boolean any = false;
        for (Paragraph p : DocWalk.paragraphs(model().getDocument())) {
            if (s.equals(p.style)) {
                model().replaceParagraph(p.withStyle(NORMAL));
                any = true;
            }
        }
        return any ? null : "No paragraph uses " + s;
    }
}
