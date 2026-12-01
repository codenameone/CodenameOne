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
package com.codename1.wordprocessing;

import java.util.ArrayList;
import java.util.List;

/// Named bookmarks and the cross-references that point at them.
///
/// A bookmark names a paragraph (`Paragraph.bookmarks`); Word writes it as
/// `w:bookmarkStart`/`w:bookmarkEnd` around the paragraph's text and OpenDocument as
/// `text:bookmark-start`/`text:bookmark-end`. A cross-reference is a `REF` or `PAGEREF` field
/// naming a bookmark, refreshed by `update(DocumentModel, DocumentLayout)`.
///
/// ```java
/// DocumentModel model = new DocumentModel();
/// String paragraphId = ((Paragraph) model.getDocument().get(0)).id;
/// TextPosition caret = new TextPosition(paragraphId, 0);
/// DocumentLayout layout = new DocumentLayout(model.getDocument(), new ScreenMeasurer());
/// Bookmarks.add(model, paragraphId, "Intro");
/// model.insertObject(caret, Bookmarks.reference("Intro", Bookmarks.PAGE));
/// Bookmarks.update(model, layout);
/// ```
public final class Bookmarks {
    /// A reference that shows the target paragraph's text.
    public static final String TEXT = "text";

    /// A reference that shows the target's page number.
    public static final String PAGE = "page";

    /// A reference that shows the target's number: a caption's or an equation's sequence
    /// number.
    public static final String NUMBER = "number";

    /// What Word shows for a reference to a bookmark that no longer exists.
    public static final String MISSING = "Error! Reference source not found.";

    private Bookmarks() {
    }

    /// Splits a space separated list of names.
    ///
    /// #### Parameters
    ///
    /// - `s`: the names, or null
    ///
    /// #### Returns
    ///
    /// the names
    public static List<String> splitNames(String s) {
        List<String> out = new ArrayList<String>();
        if (s == null) {
            return out;
        }
        int start = 0;
        for (int i = 0; i <= s.length(); i++) {
            if (i == s.length() || s.charAt(i) == ' ') {
                if (i > start) {
                    out.add(s.substring(start, i));
                }
                start = i + 1;
            }
        }
        return out;
    }

    /// A name Word accepts: letters, digits and underscores, starting with a letter, at most
    /// 40 characters.
    ///
    /// #### Parameters
    ///
    /// - `name`: what the user typed
    ///
    /// #### Returns
    ///
    /// the valid name, or the empty string when nothing usable is left
    public static String validName(String name) {
        StringBuilder b = new StringBuilder();
        if (name != null) {
            for (int i = 0; i < name.length() && b.length() < 40; i++) {
                char c = name.charAt(i);
                boolean letter = c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z';
                boolean digit = c >= '0' && c <= '9';
                if (letter || b.length() > 0 && (digit || c == '_')) {
                    b.append(c);
                } else if (c == ' ' && b.length() > 0) {
                    b.append('_');
                }
            }
        }
        return b.toString();
    }

    /// Every bookmark of the document in reading order, hidden ones (`_Ref...`) left out.
    ///
    /// #### Parameters
    ///
    /// - `d`: the document
    ///
    /// #### Returns
    ///
    /// the names
    public static List<String> names(Document d) {
        List<String> out = new ArrayList<String>();
        for (Paragraph p : DocumentReferences.paragraphs(d)) {
            for (String n : p.bookmarks) {
                if (!n.startsWith("_")) {
                    out.add(n);
                }
            }
        }
        return out;
    }

    /// The paragraph a bookmark marks.
    ///
    /// #### Parameters
    ///
    /// - `d`: the document
    ///
    /// - `name`: the bookmark
    ///
    /// #### Returns
    ///
    /// the paragraph, or null
    public static Paragraph find(Document d, String name) {
        for (Paragraph p : DocumentReferences.paragraphs(d)) {
            if (p.bookmarks.contains(name)) {
                return p;
            }
        }
        return null;
    }

    /// Marks a paragraph with a bookmark, moving the name off any paragraph that had it.
    ///
    /// #### Parameters
    ///
    /// - `m`: the model
    ///
    /// - `paragraphId`: the paragraph to mark
    ///
    /// - `name`: the bookmark name, made valid unless it is a hidden `_` name
    ///
    /// #### Returns
    ///
    /// the name used, or null when it was not usable or the paragraph was not found
    public static String add(DocumentModel m, String paragraphId, String name) {
        String n = name != null && name.startsWith("_") ? name : validName(name);
        if (n.length() == 0 || m.findParagraph(paragraphId) == null) {
            return null;
        }
        m.beginGroup();
        try {
            remove(m, n);
            Paragraph p = m.findParagraph(paragraphId);
            List<String> bm = new ArrayList<String>(p.bookmarks);
            bm.add(n);
            m.replaceParagraph(p.withBookmarks(bm));
        } finally {
            m.endGroup();
        }
        return n;
    }

    /// Deletes a bookmark; references to it read as missing on the next update.
    ///
    /// #### Parameters
    ///
    /// - `m`: the model
    ///
    /// - `name`: the bookmark
    ///
    /// #### Returns
    ///
    /// true when it existed
    public static boolean remove(DocumentModel m, String name) {
        Paragraph p = find(m.getDocument(), name);
        if (p == null) {
            return false;
        }
        List<String> bm = new ArrayList<String>(p.bookmarks);
        bm.remove(name);
        m.replaceParagraph(p.withBookmarks(bm));
        return true;
    }

    /// The bookmark a heading, caption or equation is referenced through, adding a hidden
    /// `_Ref` bookmark when it has none.
    ///
    /// #### Parameters
    ///
    /// - `m`: the model
    ///
    /// - `paragraphId`: the target paragraph
    ///
    /// #### Returns
    ///
    /// the bookmark name, or null when the paragraph was not found
    public static String target(DocumentModel m, String paragraphId) {
        Paragraph p = m.findParagraph(paragraphId);
        if (p == null) {
            return null;
        }
        if (!p.bookmarks.isEmpty()) {
            return p.bookmarks.get(0);
        }
        return add(m, paragraphId, "_Ref" + validName("p" + paragraphId));
    }

    /// A cross-reference field to a bookmark, its result filled in by `update`.
    ///
    /// #### Parameters
    ///
    /// - `name`: the bookmark
    ///
    /// - `kind`: `TEXT`, `PAGE` or `NUMBER`
    ///
    /// #### Returns
    ///
    /// the field
    public static Field reference(String name, String kind) {
        if (PAGE.equals(kind)) {
            return new Field("PAGEREF " + name + " \\h", "1", false);
        }
        if (NUMBER.equals(kind)) {
            return new Field("REF " + name + " \\r \\h", "0", false);
        }
        return new Field("REF " + name + " \\h", name, false);
    }

    /// What a reference shows today.
    ///
    /// #### Parameters
    ///
    /// - `d`: the document
    ///
    /// - `layout`: the layout for page numbers, or null to answer page 1
    ///
    /// - `f`: a `REF` or `PAGEREF` field
    ///
    /// #### Returns
    ///
    /// the result, or null when the field is not a reference
    public static String resolve(Document d, DocumentLayout layout, Field f) {
        String t = f.type();
        if (!"REF".equals(t) && !"PAGEREF".equals(t)) {
            return null;
        }
        Paragraph p = find(d, DocumentReferences.argument(f));
        if (p == null) {
            return MISSING;
        }
        if ("PAGEREF".equals(t)) {
            float[] r = layout == null ? null : layout.caretRect(new TextPosition(p.id, 0));
            return String.valueOf(r == null ? 1 : (int) r[0] + 1);
        }
        if (f.instruction.indexOf("\\r") >= 0 || f.instruction.indexOf("\\n") >= 0) {
            String seq = sequenceNumber(p);
            if (seq != null) {
                return seq;
            }
        }
        return text(p);
    }

    // The number a caption or numbered equation shows: its SEQ field's result, in the
    // parentheses an equation number is written in.
    private static String sequenceNumber(Paragraph p) {
        RichText t = p.text;
        for (int i = 0; i < t.length() && t.hasObjects(); i++) {
            Inline o = t.objectAt(i);
            if (o instanceof Field && "SEQ".equals(((Field) o).type())) {
                String r = ((Field) o).result;
                boolean paren = i > 0 && t.objectAt(i - 1) == null
                        && "(".equals(t.substring(i - 1, i).plainText());
                return paren ? "(" + r + ")" : r;
            }
        }
        return null;
    }

    private static String text(Paragraph p) {
        StringBuilder b = new StringBuilder();
        RichText t = p.text;
        for (int i = 0; i < t.runCount(); i++) {
            Inline o = t.runObject(i);
            if (o instanceof Equation) {
                continue;
            }
            String s = o != null ? o.displayText() : t.runText(i);
            for (int k = 0; k < s.length(); k++) {
                char c = s.charAt(k);
                b.append(c == '\t' || c == '\n' ? ' ' : c);
            }
        }
        return b.toString().trim();
    }

    /// Refreshes every unlocked `REF` and `PAGEREF` field of the body, as one undo step.
    ///
    /// #### Parameters
    ///
    /// - `m`: the model
    ///
    /// - `layout`: the layout for page numbers, or null
    ///
    /// #### Returns
    ///
    /// the number of fields that changed
    public static int update(DocumentModel m, DocumentLayout layout) {
        int changed = 0;
        Document d = m.getDocument();
        m.beginGroup();
        try {
            for (Paragraph p : DocumentReferences.paragraphs(d)) {
                RichText t = p.text;
                boolean touched = false;
                for (int i = 0; i < t.length() && t.hasObjects(); i++) {
                    Inline o = t.objectAt(i);
                    if (!(o instanceof Field) || ((Field) o).locked) {
                        continue;
                    }
                    Field f = (Field) o;
                    String now = resolve(d, layout, f);
                    if (now != null && !now.equals(f.result)) {
                        t = t.withObject(i, f.withResult(now));
                        touched = true;
                        changed++;
                    }
                }
                if (touched) {
                    m.replaceParagraph(p.withText(t));
                }
            }
        } finally {
            m.endGroup();
        }
        return changed;
    }

    /// A numbered display equation: the equation centred, its number `(n)` at the right
    /// margin, the paragraph bookmarked so it can be cross-referenced by number.
    ///
    /// #### Parameters
    ///
    /// - `id`: the paragraph id
    ///
    /// - `equation`: the equation
    ///
    /// - `number`: its number in the `Equation` sequence
    ///
    /// - `width`: the text width in points
    ///
    /// #### Returns
    ///
    /// the paragraph
    public static Paragraph numberedEquation(String id, Equation equation, int number, float width) {
        Equation inline = new Equation(equation.tree(), false, equation.professional);
        RichText.Builder b = new RichText.Builder();
        b.append("\t", TextStyle.DEFAULT);
        b.append(inline, TextStyle.DEFAULT);
        b.append("\t(", TextStyle.DEFAULT);
        b.append(DocumentReferences.sequence("Equation", number), TextStyle.DEFAULT);
        b.append(")", TextStyle.DEFAULT);
        List<TabStop> tabs = new ArrayList<TabStop>();
        tabs.add(new TabStop(width / 2, TabStop.CENTER, (char) 0));
        tabs.add(new TabStop(width, TabStop.RIGHT, (char) 0));
        List<String> bm = new ArrayList<String>();
        bm.add("_RefEq" + validName("p" + id));
        return new Paragraph(id, b.build()).withTabs(tabs).withBookmarks(bm);
    }
}
