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

import com.codename1.io.Storage;
import com.codename1.ui.FontImage;
import com.codename1.ui.Graphics;
import com.codename1.ui.Image;
import com.codename1.ui.util.ImageIO;
import com.codename1.wordprocessing.Block;
import com.codename1.wordprocessing.Bookmarks;
import com.codename1.wordprocessing.Document;
import com.codename1.wordprocessing.DocumentModel;
import com.codename1.wordprocessing.DocumentReferences;
import com.codename1.wordprocessing.DocumentView;
import com.codename1.wordprocessing.Equation;
import com.codename1.wordprocessing.Field;
import com.codename1.wordprocessing.PageSpec;
import com.codename1.wordprocessing.Paragraph;
import com.codename1.wordprocessing.Picture;
import com.codename1.wordprocessing.RichText;
import com.codename1.wordprocessing.TextPosition;
import com.codename1.wordprocessing.TextStyle;
import com.codenameone.office.commands.Ask;
import com.codenameone.office.commands.CommandSet;
import com.codenameone.office.commands.OfficeCommand;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;

/// Insert tab building blocks: bookmarks and cross-references, numbered equations, drop
/// caps, cover pages, signature lines, icons, and Quick Parts and AutoText saved in app
/// storage.
final class DocBuildingBlocks {
    private static final String INSERT = "Insert";
    private static final String LINKS = "Links";
    private static final String TEXT = "Text";
    private static final String QUICK = "office-quickpart-";
    private static final String AUTO = "office-autotext-";
    private static final String NO_CARET = "Put the cursor in the document";

    /// Cover page gallery labels.
    static final String[] COVERS = {"Classic", "Banded", "Minimal"};

    /// Icon gallery labels and their material glyphs.
    static final String[] ICON_NAMES = {"Star", "Heart", "Check", "Warning", "Info", "Home",
        "Mail", "Phone", "Person", "Lightbulb", "Flag", "Event"};
    private static final char[] ICONS = {FontImage.MATERIAL_STAR, FontImage.MATERIAL_FAVORITE,
        FontImage.MATERIAL_CHECK_CIRCLE, FontImage.MATERIAL_WARNING, FontImage.MATERIAL_INFO,
        FontImage.MATERIAL_HOME, FontImage.MATERIAL_MAIL, FontImage.MATERIAL_PHONE,
        FontImage.MATERIAL_PERSON, FontImage.MATERIAL_LIGHTBULB, FontImage.MATERIAL_FLAG,
        FontImage.MATERIAL_EVENT};

    private final DocumentView view;

    DocBuildingBlocks(DocumentView view) {
        this.view = view;
    }

    private DocumentModel model() {
        return view.getModel();
    }

    private Document doc() {
        return model().getDocument();
    }

    private static void report(String title, String error) {
        if (error != null) {
            Ask.tell(title, error);
        }
    }

    void register(CommandSet set) {
        set.add(new OfficeCommand("insert.bookmark", INSERT, LINKS, "Bookmark",
                FontImage.MATERIAL_BOOKMARK, a -> bookmarkDialog(a))
                .arg("a bookmark name to add at the cursor", v -> addBookmark(v)));
        set.add(new OfficeCommand("insert.crossReference", INSERT, LINKS, "Cross-reference",
                FontImage.MATERIAL_LINK, a -> crossReferenceDialog(a))
                .arg("a bookmark name; its text is inserted at the cursor",
                        v -> crossReference(v, Bookmarks.TEXT)));
        set.add(new OfficeCommand("equation.number", INSERT, "Equation", "Numbered equation",
                FontImage.MATERIAL_FORMAT_LIST_NUMBERED, a -> {
                    String v = Ask.value("Numbered equation", "the equation in linear format", "");
                    if (v != null) {
                        report("Numbered equation", numberedEquation(v));
                    }
                }).arg("the equation in linear format", v -> numberedEquation(v)));
        set.add(new OfficeCommand("insert.dropCap", INSERT, TEXT, "Drop cap",
                FontImage.MATERIAL_FORMAT_SIZE, a -> {
                    String[] labels = {"None", "Dropped", "In margin"};
                    String[] kinds = {"none", "dropped", "margin"};
                    Runnable[] acts = new Runnable[3];
                    for (int i = 0; i < 3; i++) {
                        final String k = kinds[i];
                        acts[i] = () -> report("Drop cap", dropCap(k));
                    }
                    Ask.choose(a, "Drop cap", labels, -1, acts);
                }).arg("none, dropped or margin", v -> dropCap(v)));
        set.add(new OfficeCommand("insert.coverPage", INSERT, "Pages", "Cover page",
                FontImage.MATERIAL_AUTO_STORIES, a -> {
                    Runnable[] acts = new Runnable[COVERS.length];
                    for (int i = 0; i < COVERS.length; i++) {
                        final String c = COVERS[i];
                        acts[i] = () -> report("Cover page", coverPage(c));
                    }
                    Ask.choose(a, "Cover page", COVERS, -1, acts);
                }).arg("Classic, Banded or Minimal", v -> coverPage(v)));
        set.add(new OfficeCommand("insert.signatureLine", INSERT, TEXT, "Signature line",
                FontImage.MATERIAL_DRAW, a -> {
                    String v = Ask.value("Signature line", "Signer's name, then a comma and title", "");
                    if (v != null) {
                        report("Signature line", signatureLine(v));
                    }
                }).arg("the signer's name, a comma, then the title", v -> signatureLine(v)));
        set.add(new OfficeCommand("insert.icon", INSERT, "Illustrations", "Icon",
                FontImage.MATERIAL_EMOJI_SYMBOLS, a -> {
                    Runnable[] acts = new Runnable[ICON_NAMES.length];
                    for (int i = 0; i < ICON_NAMES.length; i++) {
                        final String n = ICON_NAMES[i];
                        acts[i] = () -> report("Icon", icon(n));
                    }
                    Ask.choose(a, "Icons", ICON_NAMES, -1, acts);
                }).arg("an icon name such as Star or Heart", v -> icon(v)));
        set.add(new OfficeCommand("insert.quickParts", INSERT, TEXT, "Quick Parts",
                FontImage.MATERIAL_VIEW_QUILT, a -> gallery(a, QUICK, "Quick Parts"))
                .arg("a name: saves the selection under it, or inserts the part saved under it",
                        v -> saveOrInsert(QUICK, v)));
        set.add(new OfficeCommand("insert.autoText", INSERT, TEXT, "AutoText",
                FontImage.MATERIAL_SHORT_TEXT, a -> gallery(a, AUTO, "AutoText"))
                .arg("a name: saves the selection under it, or inserts the entry saved under it",
                        v -> saveOrInsert(AUTO, v)));
    }

    // ---- bookmarks and cross-references ----

    private void bookmarkDialog(com.codename1.ui.Component anchor) {
        List<String> names = Bookmarks.names(doc());
        String[] labels = new String[1 + names.size() * 2];
        Runnable[] acts = new Runnable[labels.length];
        labels[0] = "Add bookmark here";
        acts[0] = () -> {
            String v = Ask.value("Bookmark", "Name: letters, digits and underscores", "");
            if (v != null) {
                report("Bookmark", addBookmark(v));
            }
        };
        for (int i = 0; i < names.size(); i++) {
            final String n = names.get(i);
            labels[1 + i * 2] = "Go to " + n;
            acts[1 + i * 2] = () -> report("Bookmark", goTo(n));
            labels[2 + i * 2] = "Delete " + n;
            acts[2 + i * 2] = () -> Bookmarks.remove(model(), n);
        }
        Ask.choose(anchor, "Bookmarks", labels, -1, acts);
    }

    String addBookmark(String name) {
        TextPosition c = view.getCaret();
        if (c == null) {
            return NO_CARET;
        }
        return Bookmarks.add(model(), c.paragraphId, name) == null
                ? "A bookmark name starts with a letter and holds letters, digits and underscores" : null;
    }

    String goTo(String name) {
        Paragraph p = Bookmarks.find(doc(), name);
        if (p == null) {
            return "There is no bookmark " + name;
        }
        view.setCaret(new TextPosition(p.id, 0));
        return null;
    }

    private void crossReferenceDialog(com.codename1.ui.Component anchor) {
        List<String> labels = new ArrayList<String>();
        final List<String> targets = new ArrayList<String>();
        for (String n : Bookmarks.names(doc())) {
            labels.add("Bookmark: " + n);
            targets.add(n);
        }
        for (Paragraph p : DocumentReferences.paragraphs(doc())) {
            String kind = p.isHeading() ? "Heading" : sequenceLabel(p);
            if (kind != null) {
                String t = p.text.plainText().trim();
                labels.add(kind + ": " + (t.length() > 40 ? t.substring(0, 40) : t));
                targets.add("#" + p.id);
            }
        }
        if (targets.isEmpty()) {
            Ask.tell("Cross-reference", "Add a bookmark, heading, caption or numbered equation first");
            return;
        }
        Runnable[] acts = new Runnable[targets.size()];
        for (int i = 0; i < acts.length; i++) {
            final String t = targets.get(i);
            acts[i] = () -> {
                String[] kinds = {"Text", "Page number", "Number"};
                String[] keys = {Bookmarks.TEXT, Bookmarks.PAGE, Bookmarks.NUMBER};
                Runnable[] k = new Runnable[3];
                for (int j = 0; j < 3; j++) {
                    final String key = keys[j];
                    k[j] = () -> report("Cross-reference", crossReference(t, key));
                }
                Ask.choose(anchor, "Insert reference to", kinds, -1, k);
            };
        }
        Ask.choose(anchor, "Cross-reference", labels.toArray(new String[labels.size()]), -1, acts);
    }

    private static String sequenceLabel(Paragraph p) {
        for (int i = 0; i < p.text.length() && p.text.hasObjects(); i++) {
            if (p.text.objectAt(i) instanceof Field && "SEQ".equals(((Field) p.text.objectAt(i)).type())) {
                return DocumentReferences.argument((Field) p.text.objectAt(i));
            }
        }
        return null;
    }

    /// Inserts a reference at the caret; a target starting with `#` is a paragraph id, which
    /// gets a hidden bookmark.
    String crossReference(String target, String kind) {
        TextPosition c = view.getCaret();
        if (c == null) {
            return NO_CARET;
        }
        String name = target.trim();
        if (name.startsWith("#")) {
            name = Bookmarks.target(model(), name.substring(1));
        } else if (Bookmarks.find(doc(), name) == null) {
            return "There is no bookmark " + name;
        }
        if (name == null) {
            return "That paragraph is gone";
        }
        model().beginGroup();
        try {
            TextPosition next = model().insertObject(view.getCaret(), Bookmarks.reference(name, kind));
            Bookmarks.update(model(), view.getLayout());
            view.setCaret(next);
        } finally {
            model().endGroup();
        }
        return null;
    }

    // ---- equations and paragraphs ----

    String numberedEquation(String linear) {
        if (linear == null || linear.trim().length() == 0) {
            return "Type the equation";
        }
        TextPosition c = view.getCaret();
        if (c == null) {
            return NO_CARET;
        }
        PageSpec page = doc().page;
        float width = page.width - page.left - page.right;
        int n = DocumentReferences.nextNumber(doc(), "Equation");
        Paragraph p = Bookmarks.numberedEquation(model().newId('p'), new Equation(linear.trim(), true, true),
                n, width);
        int index = DocInserts.blockIndex(model(), c.paragraphId) + 1;
        model().insertBlock(index, p);
        view.setCaret(new TextPosition(p.id, p.text.length()));
        return null;
    }

    String dropCap(String kind) {
        TextPosition c = view.getCaret();
        Paragraph p = c == null ? null : model().findParagraph(c.paragraphId);
        if (p == null) {
            return NO_CARET;
        }
        String k = kind == null ? "" : kind.trim();
        if ("none".equalsIgnoreCase(k)) {
            model().replaceParagraph(p.withDropCap(0, false));
            return null;
        }
        boolean margin = k.regionMatches(true, 0, "margin", 0, 6) || k.regionMatches(true, 0, "in margin", 0, 9);
        if (!margin && !k.regionMatches(true, 0, "drop", 0, 4)) {
            return "Choose none, dropped or margin";
        }
        if (p.text.length() < 2) {
            return "Type the paragraph first; the drop cap is its first letter";
        }
        model().replaceParagraph(p.withDropCap(3, margin));
        return null;
    }

    // ---- cover pages and signature lines ----

    String coverPage(String name) {
        int which = -1;
        for (int i = 0; i < COVERS.length; i++) {
            if (COVERS[i].equalsIgnoreCase(name == null ? "" : name.trim())) {
                which = i;
            }
        }
        if (which < 0) {
            return "Choose Classic, Banded or Minimal";
        }
        DocumentModel m = model();
        String title = doc().title == null || doc().title.length() == 0 ? "Document title" : doc().title;
        String author = m.getAuthor() == null || m.getAuthor().length() == 0 ? "Author" : m.getAuthor();
        List<Paragraph> cover = new ArrayList<Paragraph>();
        TextStyle base = TextStyle.DEFAULT;
        if (which == 0) {
            cover.add(para(m, "", base).withSpacing(0, 160, 1));
            cover.add(para(m, title, base.withSize(36).withBold(true)).withAlign(Paragraph.CENTER)
                    .withBorders(Paragraph.BORDER_BOTTOM, 0x1f3a5f, 2));
            cover.add(para(m, "Subtitle", base.withSize(18)).withAlign(Paragraph.CENTER).withSpacing(12, 200, 1));
            cover.add(para(m, author, base.withSize(14)).withAlign(Paragraph.CENTER));
        } else if (which == 1) {
            cover.add(para(m, title, base.withSize(32).withBold(true).withColor(0xffffff))
                    .withShading(0x1f3a5f).withSpacing(120, 0, 1));
            cover.add(para(m, "Subtitle", base.withSize(16).withColor(0xffffff)).withShading(0x1f3a5f)
                    .withSpacing(0, 240, 1));
            cover.add(para(m, author, base.withSize(14)).withAlign(Paragraph.RIGHT));
        } else {
            cover.add(para(m, "", base).withSpacing(0, 300, 1));
            cover.add(para(m, title, base.withSize(28)).withBorders(Paragraph.BORDER_LEFT, 0x808080, 3));
            cover.add(para(m, author, base.withSize(12).withColor(0x606060)).withSpacing(12, 0, 1));
        }
        m.beginGroup();
        try {
            for (int i = 0; i < cover.size(); i++) {
                m.insertBlock(i, cover.get(i));
            }
            Block after = m.size() > cover.size() ? m.getBlock(cover.size()) : null;
            if (after instanceof Paragraph) {
                m.replaceParagraph(((Paragraph) after).withPageBreak(true));
            } else {
                m.insertBlock(cover.size(), para(m, "", base).withPageBreak(true));
            }
        } finally {
            m.endGroup();
        }
        view.setCaret(new TextPosition(cover.get(which == 1 ? 0 : 1).id, 0));
        return null;
    }

    private static Paragraph para(DocumentModel m, String text, TextStyle style) {
        return new Paragraph(m.newId('p'), RichText.of(text, style));
    }

    String signatureLine(String value) {
        TextPosition c = view.getCaret();
        if (c == null) {
            return NO_CARET;
        }
        String v = value == null ? "" : value.trim();
        int comma = v.indexOf(',');
        String name = comma < 0 ? v : v.substring(0, comma).trim();
        String title = comma < 0 ? "" : v.substring(comma + 1).trim();
        DocumentModel m = model();
        PageSpec page = doc().page;
        float half = (page.width - page.left - page.right) / 2;
        List<Paragraph> block = new ArrayList<Paragraph>();
        block.add(para(m, "", TextStyle.DEFAULT).withSpacing(24, 0, 1));
        block.add(para(m, "X", TextStyle.DEFAULT.withSize(20)).withIndents(0, 0, half)
                .withBorders(Paragraph.BORDER_BOTTOM, 0x202833, 1));
        block.add(para(m, name.length() == 0 ? "Signer" : name, TextStyle.DEFAULT.withBold(true)).withSpacing(4, 0, 1));
        if (title.length() > 0) {
            block.add(para(m, title, TextStyle.DEFAULT.withColor(0x606060)));
        }
        int index = DocInserts.blockIndex(m, c.paragraphId) + 1;
        m.beginGroup();
        try {
            for (int i = 0; i < block.size(); i++) {
                m.insertBlock(index + i, block.get(i));
            }
        } finally {
            m.endGroup();
        }
        view.setCaret(new TextPosition(block.get(block.size() - 1).id, 0));
        return null;
    }

    // ---- icons ----

    String icon(String name) {
        char glyph = 0;
        for (int i = 0; i < ICON_NAMES.length; i++) {
            if (ICON_NAMES[i].equalsIgnoreCase(name == null ? "" : name.trim())) {
                glyph = ICONS[i];
            }
        }
        if (glyph == 0) {
            return "Choose an icon: Star, Heart, Check, Warning, Info, Home, Mail, Phone, Person, "
                    + "Lightbulb, Flag or Event";
        }
        TextPosition c = view.getCaret();
        if (c == null) {
            return NO_CARET;
        }
        byte[] png = iconPng(glyph, 96);
        if (png.length == 0) {
            return "Icons cannot be drawn on this device";
        }
        DocumentModel m = model();
        view.setCaret(m.insertObject(c, new Picture(m.newId('i'), png, "image/png", 48, 48, name.trim())));
        return null;
    }

    static byte[] iconPng(char glyph, int size) {
        ImageIO io = ImageIO.getImageIO();
        if (io == null) {
            return new byte[0];
        }
        FontImage f = FontImage.createFixed("" + glyph, FontImage.getMaterialDesignFont(), 0x1f3a5f, size, size);
        Image img = Image.createImage(size, size, 0);
        Graphics g = img.getGraphics();
        g.drawImage(f, 0, 0);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            io.save(img, out, ImageIO.FORMAT_PNG, 1);
        } catch (IOException e) {
            return new byte[0];
        }
        return out.toByteArray();
    }

    // ---- quick parts and autotext ----

    private void gallery(com.codename1.ui.Component anchor, final String prefix, final String title) {
        final List<String> names = saved(prefix);
        String[] labels = new String[names.size() + 1];
        Runnable[] acts = new Runnable[labels.length];
        labels[0] = "Save selection to gallery";
        acts[0] = () -> {
            String v = Ask.value(title, "A name for the selection", "");
            if (v != null) {
                report(title, save(prefix, v));
            }
        };
        for (int i = 0; i < names.size(); i++) {
            final String n = names.get(i);
            labels[i + 1] = n;
            acts[i + 1] = () -> report(title, insertSaved(prefix, n));
        }
        Ask.choose(anchor, title, labels, -1, acts);
    }

    /// The names saved under a gallery's prefix.
    static List<String> saved(String prefix) {
        List<String> out = new ArrayList<String>();
        String[] entries = Storage.getInstance().listEntries();
        if (entries != null) {
            for (String e : entries) {
                if (e.startsWith(prefix)) {
                    out.add(e.substring(prefix.length()));
                }
            }
        }
        return out;
    }

    String saveOrInsert(String prefix, String name) {
        String n = Bookmarks.validName(name);
        if (view.getSelection() != null) {
            return save(prefix, name);
        }
        if (n.length() > 0 && Storage.getInstance().exists(prefix + n)) {
            return insertSaved(prefix, n);
        }
        return "Select text to save, or give the name of a saved entry";
    }

    String save(String prefix, String name) {
        String n = Bookmarks.validName(name);
        if (n.length() == 0) {
            return "A name starts with a letter";
        }
        Document d = view.selectionDocument();
        if (d == null) {
            return "Select the text to save first";
        }
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try {
            d.write(bytes, Document.Format.NATIVE);
            OutputStream out = Storage.getInstance().createOutputStream(prefix + n);
            try {
                out.write(bytes.toByteArray());
            } finally {
                out.close();
            }
        } catch (IOException e) {
            return "The entry could not be saved";
        }
        return null;
    }

    String insertSaved(String prefix, String name) {
        if (view.getCaret() == null) {
            return NO_CARET;
        }
        Document d;
        try {
            InputStream in = Storage.getInstance().createInputStream(prefix + name);
            try {
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                byte[] buf = new byte[4096];
                for (int r = in.read(buf); r > 0; r = in.read(buf)) {
                    bytes.write(buf, 0, r);
                }
                d = Document.read(new ByteArrayInputStream(bytes.toByteArray()), Document.Format.NATIVE);
            } finally {
                in.close();
            }
        } catch (IOException e) {
            return "There is no saved entry " + name;
        }
        view.insertDocument(d);
        return null;
    }
}
