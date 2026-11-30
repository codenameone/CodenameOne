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
import com.codename1.wordprocessing.Block;
import com.codename1.wordprocessing.Document;
import com.codename1.wordprocessing.DocumentModel;
import com.codename1.wordprocessing.DocumentReferences;
import com.codename1.wordprocessing.DocumentView;
import com.codename1.wordprocessing.Field;
import com.codename1.wordprocessing.Inline;
import com.codename1.wordprocessing.Note;
import com.codename1.wordprocessing.Paragraph;
import com.codename1.wordprocessing.Source;
import com.codename1.wordprocessing.TextPosition;
import com.codenameone.office.commands.Ask;
import com.codenameone.office.commands.CommandSet;
import com.codenameone.office.commands.OfficeCommand;
import java.util.ArrayList;
import java.util.List;

/// The References tab's notes, citations, captions, index and table of authorities commands,
/// over `DocumentReferences` in the core.
final class DocReferences {
    private static final String REFS = "References";
    private static final String[] LABELS = {"Figure", "Table", "Equation"};
    private static final String[] NOTE_FORMATS = {"1, 2, 3", "a, b, c", "i, ii, iii", "*, \u2020, \u2021"};

    private final DocumentView view;

    DocReferences(DocumentView view) {
        this.view = view;
    }

    private DocumentModel model() {
        return view.getModel();
    }

    private Document doc() {
        return view.getModel().getDocument();
    }

    void register(CommandSet set) {
        set.add(new OfficeCommand("references.notes", REFS, "Footnotes", "Show notes",
                FontImage.MATERIAL_SUBJECT, a -> listNotes()));
        set.add(new OfficeCommand("references.noteOptions", REFS, "Footnotes", "Note numbering",
                FontImage.MATERIAL_FORMAT_LIST_NUMBERED, a -> {
                    Runnable[] acts = new Runnable[NOTE_FORMATS.length];
                    for (int i = 0; i < acts.length; i++) {
                        final int f = i;
                        acts[i] = () -> numberNotes(f);
                    }
                    Ask.choose(a, "Note numbering", NOTE_FORMATS, -1, acts);
                }).arg("1, a, i or *", v -> {
                    int f = "a".equals(v) ? 1 : "i".equals(v) ? 2 : "*".equals(v) ? 3 : "1".equals(v) ? 0 : -1;
                    if (f < 0) {
                        return "Give 1, a, i or *";
                    }
                    numberNotes(f);
                    return null;
                }));
        set.add(new OfficeCommand("references.citation", REFS, "Citations", "Insert citation",
                FontImage.MATERIAL_FORMAT_QUOTE, a -> chooseCitation(a))
                .arg("a source tag, or author; title; year", v -> {
                    Source s = doc().source(v.trim());
                    if (s == null) {
                        s = addSource(v);
                    }
                    if (s == null) {
                        return "Give a source tag, or author; title; year";
                    }
                    cite(s);
                    return null;
                }));
        set.add(new OfficeCommand("references.sources", REFS, "Citations", "Manage sources",
                FontImage.MATERIAL_LIBRARY_BOOKS, a -> manageSources(a))
                .arg("author; title; year; publisher; address", v -> addSource(v) == null
                        ? "Give the source as author; title; year" : null));
        set.add(new OfficeCommand("references.citationStyle", REFS, "Citations", "Citation style",
                FontImage.MATERIAL_STYLE, a -> {
                    final String[] styles = DocumentReferences.citationStyles();
                    String now = DocumentReferences.citationStyle(doc());
                    int checked = -1;
                    Runnable[] acts = new Runnable[styles.length];
                    for (int i = 0; i < styles.length; i++) {
                        final String s = styles[i];
                        if (s.equals(now)) {
                            checked = i;
                        }
                        acts[i] = () -> citationStyle(s);
                    }
                    Ask.choose(a, "Citation style", styles, checked, acts);
                }).arg("APA, MLA or IEEE", v -> {
                    for (String s : DocumentReferences.citationStyles()) {
                        if (s.equalsIgnoreCase(v.trim())) {
                            citationStyle(s);
                            return null;
                        }
                    }
                    return "Give APA, MLA or IEEE";
                }));
        set.add(new OfficeCommand("references.bibliography", REFS, "Citations", "Bibliography",
                FontImage.MATERIAL_MENU_BOOK, a -> bibliography()));
        set.add(new OfficeCommand("references.caption", REFS, "Captions", "Insert caption",
                FontImage.MATERIAL_SHORT_TEXT, a -> {
                    Runnable[] acts = new Runnable[LABELS.length];
                    for (int i = 0; i < LABELS.length; i++) {
                        final String label = LABELS[i];
                        acts[i] = () -> {
                            String text = Ask.value("Caption", label + " caption", "");
                            if (text != null) {
                                caption(label, text);
                            }
                        };
                    }
                    Ask.choose(a, "Caption", LABELS, 0, acts);
                }).arg("Figure: text", v -> {
                    int colon = v.indexOf(':');
                    String label = (colon < 0 ? v : v.substring(0, colon)).trim();
                    if (label.length() == 0) {
                        return "Give the caption as label: text";
                    }
                    caption(label, colon < 0 ? "" : v.substring(colon + 1).trim());
                    return null;
                }));
        set.add(new OfficeCommand("references.tableOfFigures", REFS, "Captions", "Table of figures",
                FontImage.MATERIAL_INSERT_PHOTO, a -> tableOfFigures(true)));
        set.add(new OfficeCommand("references.updateFigures", REFS, "Captions", "Update table of figures",
                FontImage.MATERIAL_UPDATE, a -> tableOfFigures(false)));
        set.add(new OfficeCommand("references.markEntry", REFS, "Index", "Mark entry",
                FontImage.MATERIAL_BOOKMARK_BORDER, a -> {
                    String term = Ask.value("Mark index entry", "The entry; main:sub for a subentry", selected());
                    if (term != null && term.trim().length() > 0) {
                        mark(DocumentReferences.indexEntry(term.trim()));
                    }
                }).arg("the entry", v -> {
                    mark(DocumentReferences.indexEntry(v.trim()));
                    return null;
                }));
        set.add(new OfficeCommand("references.index", REFS, "Index", "Insert index",
                FontImage.MATERIAL_SORT_BY_ALPHA, a -> index(true)));
        set.add(new OfficeCommand("references.updateIndex", REFS, "Index", "Update index",
                FontImage.MATERIAL_UPDATE, a -> index(false)));
        set.add(new OfficeCommand("references.markCitation", REFS, "Table of authorities", "Mark citation",
                FontImage.MATERIAL_GAVEL, a -> {
                    final String cite = Ask.value("Mark citation", "The citation as the table lists it", selected());
                    if (cite == null || cite.trim().length() == 0) {
                        return;
                    }
                    final String[] cats = DocumentReferences.authorityCategories();
                    Runnable[] acts = new Runnable[cats.length];
                    for (int i = 0; i < cats.length; i++) {
                        final int c = i + 1;
                        acts[i] = () -> mark(DocumentReferences.authority(cite.trim(), c));
                    }
                    Ask.choose(a, "Category", cats, 0, acts);
                }).arg("the citation", v -> {
                    mark(DocumentReferences.authority(v.trim(), 1));
                    return null;
                }));
        set.add(new OfficeCommand("references.tableOfAuthorities", REFS, "Table of authorities",
                "Insert table of authorities", FontImage.MATERIAL_BALANCE, a -> authorities(true)));
        set.add(new OfficeCommand("references.updateAuthorities", REFS, "Table of authorities",
                "Update table of authorities", FontImage.MATERIAL_UPDATE, a -> authorities(false)));
    }

    // ---- notes ----

    private List<Object[]> notes() {
        List<Object[]> out = new ArrayList<Object[]>();
        for (Paragraph p : DocWalk.paragraphs(doc())) {
            for (int i = 0; i < p.text.length() && p.text.hasObjects(); i++) {
                if (p.text.objectAt(i) instanceof Note) {
                    out.add(new Object[] {p, Integer.valueOf(i), p.text.objectAt(i)});
                }
            }
        }
        return out;
    }

    private void listNotes() {
        List<Object[]> all = notes();
        if (all.isEmpty()) {
            Ask.tell("Notes", "The document has no footnotes or endnotes.");
            return;
        }
        String[] labels = new String[all.size()];
        Runnable[] acts = new Runnable[all.size()];
        for (int i = 0; i < all.size(); i++) {
            final Paragraph p = (Paragraph) all.get(i)[0];
            final int at = ((Integer) all.get(i)[1]).intValue();
            Note n = (Note) all.get(i)[2];
            StringBuilder text = new StringBuilder();
            for (Block b : n.blocks) {
                if (b instanceof Paragraph) {
                    text.append(((Paragraph) b).text.plainText()).append(' ');
                }
            }
            labels[i] = (Note.ENDNOTE.equals(n.kind) ? "Endnote " : "Footnote ") + (i + 1) + ": "
                    + text.toString().trim();
            acts[i] = () -> {
                view.setCaret(new TextPosition(p.id, at + 1));
                view.revealCaret();
            };
        }
        Ask.choose(null, "Notes", labels, -1, acts);
    }

    /// The mark of the `n`th note, 1-based, in a numbering format; null for automatic numbers.
    static String noteMark(int format, int n) {
        switch (format) {
            case 1:
                return letters(n);
            case 2:
                return roman(n);
            case 3:
                String[] symbols = {"*", "\u2020", "\u2021", "\u00a7"};
                StringBuilder b = new StringBuilder();
                for (int k = 0; k <= (n - 1) / symbols.length; k++) {
                    b.append(symbols[(n - 1) % symbols.length]);
                }
                return b.toString();
            default:
                return null;
        }
    }

    private static String letters(int n) {
        StringBuilder b = new StringBuilder();
        int v = n;
        while (v > 0) {
            v--;
            b.insert(0, (char) ('a' + v % 26));
            v /= 26;
        }
        return b.toString();
    }

    private static String roman(int n) {
        int[] values = {1000, 900, 500, 400, 100, 90, 50, 40, 10, 9, 5, 4, 1};
        String[] digits = {"m", "cm", "d", "cd", "c", "xc", "l", "xl", "x", "ix", "v", "iv", "i"};
        StringBuilder b = new StringBuilder();
        int v = n;
        for (int i = 0; i < values.length; i++) {
            while (v >= values[i]) {
                b.append(digits[i]);
                v -= values[i];
            }
        }
        return b.toString();
    }

    /// Gives every note a mark in a numbering format, footnotes and endnotes counted apart.
    void numberNotes(int format) {
        List<Object[]> all = notes();
        if (all.isEmpty()) {
            Ask.tell("Note numbering", "The document has no footnotes or endnotes.");
            return;
        }
        DocumentModel m = model();
        m.beginGroup();
        try {
            int foot = 0;
            int end = 0;
            for (Object[] x : all) {
                Paragraph p = m.findParagraph(((Paragraph) x[0]).id);
                Note n = (Note) x[2];
                int k = Note.ENDNOTE.equals(n.kind) ? ++end : ++foot;
                Note next = new Note(n.id, n.kind, noteMark(format, k), n.blocks);
                if (p != null && !next.equals(n)) {
                    m.replaceParagraph(p.withText(p.text.withObject(((Integer) x[1]).intValue(), next)));
                }
            }
        } finally {
            m.endGroup();
        }
    }

    // ---- citations ----

    private void chooseCitation(com.codename1.ui.Component anchor) {
        final List<Source> sources = doc().sources;
        String[] labels = new String[sources.size() + 1];
        Runnable[] acts = new Runnable[labels.length];
        for (int i = 0; i < sources.size(); i++) {
            final Source s = sources.get(i);
            labels[i] = s.citation() + " " + s.title;
            acts[i] = () -> cite(s);
        }
        labels[sources.size()] = "Add new source...";
        acts[sources.size()] = () -> {
            Source s = askSource();
            if (s != null) {
                cite(s);
            }
        };
        Ask.choose(anchor, "Insert citation", labels, -1, acts);
    }

    private Source askSource() {
        String v = Ask.value("New source", "author; title; year; publisher; address", "");
        return v == null ? null : addSource(v);
    }

    /// Adds a source from `author; title; year; publisher; address`, tagged from the author and
    /// year, and answers it; null when the text names nothing.
    Source addSource(String spec) {
        String[] f = new String[5];
        int from = 0;
        for (int i = 0; i < f.length; i++) {
            int semi = i == f.length - 1 ? -1 : spec.indexOf(';', from);
            f[i] = (semi < 0 ? spec.substring(Math.min(from, spec.length())) : spec.substring(from, semi)).trim();
            from = semi < 0 ? spec.length() : semi + 1;
        }
        if (f[0].length() == 0 && f[1].length() == 0) {
            return null;
        }
        String base = tagBase(f[0].length() > 0 ? f[0] : f[1]) + f[2];
        String tag = base;
        for (int n = 2; doc().source(tag) != null; n++) {
            tag = base + n;
        }
        Source s = new Source(tag, f[4].length() > 0 ? Source.WEB : Source.BOOK, f[0], f[1], f[2], f[3], f[4]);
        List<Source> list = new ArrayList<Source>(doc().sources);
        list.add(s);
        model().setDocument(doc().withSources(list));
        return s;
    }

    private static String tagBase(String name) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < name.length() && b.length() < 3; i++) {
            char c = name.charAt(i);
            if (c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z' || c >= '0' && c <= '9') {
                b.append(c);
            }
        }
        return b.length() == 0 ? "Src" : b.toString();
    }

    private void cite(Source s) {
        TextPosition c = view.getCaret();
        if (c == null) {
            return;
        }
        Document d = doc();
        String style = DocumentReferences.citationStyle(d);
        List<Source> cited = DocumentReferences.cited(d);
        int n = cited.indexOf(s) < 0 ? cited.size() + 1 : cited.indexOf(s) + 1;
        view.setCaret(model().insertObject(c, DocumentReferences.citation(s, style, n)));
    }

    private void manageSources(com.codename1.ui.Component anchor) {
        final List<Source> sources = doc().sources;
        String[] labels = new String[sources.size() + 1];
        Runnable[] acts = new Runnable[labels.length];
        for (int i = 0; i < sources.size(); i++) {
            final Source s = sources.get(i);
            labels[i] = "Remove " + s.citation() + " " + s.title;
            acts[i] = () -> {
                List<Source> list = new ArrayList<Source>(doc().sources);
                list.remove(s);
                model().setDocument(doc().withSources(list));
            };
        }
        labels[sources.size()] = "Add new source...";
        acts[sources.size()] = this::askSource;
        Ask.choose(anchor, "Sources", labels, -1, acts);
    }

    void citationStyle(String style) {
        if (DocumentReferences.cited(doc()).isEmpty()) {
            Ask.tell("Citation style", "Insert a citation first.");
            return;
        }
        DocumentReferences.restyleCitations(model(), style);
    }

    private void bibliography() {
        if (doc().sources.isEmpty()) {
            Ask.tell("Bibliography", "Add a source first.");
            return;
        }
        DocumentModel m = model();
        DocumentReferences.replace(m, DocumentReferences.BIBLIOGRAPHY,
                DocumentReferences.bibliography(m, DocumentReferences.citationStyle(doc())), after());
    }

    // ---- captions, index and authorities ----

    /// The block index after the caret's block, where a generated table or caption goes.
    private int after() {
        DocWalk.Place p = DocWalk.place(doc(), view.getCaret());
        return p == null ? doc().blocks.size() : p.block + 1;
    }

    void caption(String label, String text) {
        DocumentModel m = model();
        int at = after();
        Paragraph p = DocumentReferences.caption(m.newId('p'), label,
                DocumentReferences.nextNumber(doc(), label), text);
        m.beginGroup();
        try {
            m.insertBlock(at, p);
            // a caption put before others renumbers the ones after it
            DocumentReferences.renumber(m);
        } finally {
            m.endGroup();
        }
        view.setCaret(new TextPosition(p.id, m.findParagraph(p.id).text.length()));
    }

    private void tableOfFigures(boolean insert) {
        DocumentModel m = model();
        m.beginGroup();
        try {
            int changed = DocumentReferences.renumber(m);
            boolean has = DocumentReferences.has(doc(), DocumentReferences.TABLE_OF_FIGURES);
            if (!insert && !has) {
                Ask.tell("Table of figures", changed > 0 ? "Captions renumbered; there is no table of figures."
                        : "There is no table of figures.");
                return;
            }
            List<Paragraph> entries = DocumentReferences.tableOfFigures(m, "Figure", view.getLayout());
            if (entries.isEmpty()) {
                for (String label : LABELS) {
                    if (entries.isEmpty()) {
                        entries = DocumentReferences.tableOfFigures(m, label, view.getLayout());
                    }
                }
            }
            if (entries.isEmpty()) {
                Ask.tell("Table of figures", "Insert a caption first.");
                return;
            }
            DocumentReferences.replace(m, DocumentReferences.TABLE_OF_FIGURES, entries, after());
        } finally {
            m.endGroup();
        }
    }

    private void index(boolean insert) {
        DocumentModel m = model();
        if (!insert && !DocumentReferences.has(doc(), DocumentReferences.INDEX)) {
            Ask.tell("Index", "There is no index.");
            return;
        }
        List<Paragraph> entries = DocumentReferences.index(m, view.getLayout());
        if (entries.isEmpty()) {
            Ask.tell("Index", "Mark an index entry first.");
            return;
        }
        DocumentReferences.replace(m, DocumentReferences.INDEX, entries, after());
    }

    private void authorities(boolean insert) {
        DocumentModel m = model();
        if (!insert && !DocumentReferences.has(doc(), DocumentReferences.TABLE_OF_AUTHORITIES)) {
            Ask.tell("Table of authorities", "There is no table of authorities.");
            return;
        }
        List<Paragraph> entries = DocumentReferences.tableOfAuthorities(m, view.getLayout());
        if (entries.isEmpty()) {
            Ask.tell("Table of authorities", "Mark a citation first.");
            return;
        }
        DocumentReferences.replace(m, DocumentReferences.TABLE_OF_AUTHORITIES, entries, after());
    }

    /// The selected text, or the word at the caret.
    private String selected() {
        TextPosition[] sel = view.getSelection();
        Paragraph p = view.getParagraphAtCaret();
        if (p == null) {
            return "";
        }
        String t = p.text.plainText();
        if (sel != null && sel[0].paragraphId.equals(sel[1].paragraphId) && sel[0].paragraphId.equals(p.id)) {
            int a = Math.min(sel[0].offset, sel[1].offset);
            int b = Math.max(sel[0].offset, sel[1].offset);
            return t.substring(Math.max(0, a), Math.min(t.length(), b)).trim();
        }
        int[] w = DocReview.wordAt(t, view.getCaret() == null ? 0 : view.getCaret().offset);
        return t.substring(w[0], w[1]);
    }

    /// Puts a hidden entry field after the selection, or at the caret.
    void mark(Field f) {
        TextPosition at = view.getCaret();
        TextPosition[] sel = view.getSelection();
        if (sel != null) {
            at = model().order(sel[0], sel[1])[1];
        }
        if (at == null) {
            return;
        }
        Paragraph p = model().findParagraph(at.paragraphId);
        Inline before = p == null || at.offset == 0 ? null : p.text.objectAt(at.offset - 1);
        if (f.equals(before)) {
            Ask.tell("Mark", "That entry is already marked here.");
            return;
        }
        view.setCaret(model().insertObject(at, f));
    }
}
