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

import com.codename1.ui.FontImage;
import com.codename1.wordprocessing.Document;
import com.codename1.wordprocessing.DocumentView;
import com.codename1.wordprocessing.NoteNumbering;
import com.codename1.wordprocessing.PageSpec;
import com.codename1.wordprocessing.TextStyle;
import com.codenameone.office.commands.Ask;
import com.codenameone.office.commands.CommandSet;
import com.codenameone.office.commands.OfficeCommand;

/// The page's design: paper color, a border around every page and the page number format.
final class DocDesign {
    private static final String DESIGN = "Design";
    private static final String BACKGROUND = "Page background";
    private static final String DISTANCES = "header and footer distance from the edge in points, as \"20, 24\"; or auto";
    private static final String[] FORMATS = {"1, 2, 3", "i, ii, iii", "I, II, III", "a, b, c", "A, B, C"};

    private final DocumentView view;

    DocDesign(DocumentView view) {
        this.view = view;
    }

    void register(CommandSet set) {
        set.add(new OfficeCommand("design.pageColor", DESIGN, BACKGROUND, "Page color",
                FontImage.MATERIAL_FORMAT_COLOR_FILL, a -> {
                    int c = page().pageColor;
                    String v = Ask.value("Page color", "#RRGGBB, or none", c < 0 ? "none" : hex(c));
                    if (v != null) {
                        tellError("Page color", pageColor(v));
                    }
                }).arg("#RRGGBB, or none", this::pageColor));
        set.add(new OfficeCommand("design.pageBorders", DESIGN, BACKGROUND, "Page borders",
                FontImage.MATERIAL_BORDER_OUTER, a -> {
                    PageSpec p = page();
                    String v = Ask.value("Page borders", "width in points, #RRGGBB; or none",
                            p.borderWidth <= 0 ? "none" : DocHome.sizeLabel(p.borderWidth) + ", " + hex(p.borderColor));
                    if (v != null) {
                        tellError("Page borders", pageBorders(v));
                    }
                }).arg("width in points, #RRGGBB; or none", this::pageBorders));
        set.add(new OfficeCommand("layout.pageNumberFormat", "Insert", "Header and footer", "Page number format",
                FontImage.MATERIAL_TAG, a -> {
                    Runnable[] acts = new Runnable[FORMATS.length];
                    for (int i = 0; i < acts.length; i++) {
                        final int f = i;
                        acts[i] = () -> numbering(f, page().numberStart);
                    }
                    Ask.choose(a, "Page number format", FORMATS, page().numberFormat, acts);
                }).arg("format (1, i, I, a or A) and optional start, as \"i 3\"", this::numberArg));
        for (int k = 0; k < 2; k++) {
            final boolean end = k == 1;
            final String title = end ? "Endnote numbering" : "Footnote numbering";
            set.add(new OfficeCommand(end ? "references.endnoteNumbering" : "references.footnoteNumbering",
                    "References", "Footnotes", title, FontImage.MATERIAL_FORMAT_LIST_NUMBERED, a -> {
                        String v = Ask.value(title, NOTE_RULES, noteRulesText(end));
                        if (v != null) {
                            tellError(title, noteRules(end, v));
                        }
                    }).arg(NOTE_RULES, v -> noteRules(end, v)));
        }
        set.add(new OfficeCommand("hf.position", "Insert", "Header and footer", "Header and footer position",
                FontImage.MATERIAL_VERTICAL_ALIGN_TOP, a -> {
                    PageSpec p = page();
                    String v = Ask.value("Header and footer position", DISTANCES,
                            DocHome.sizeLabel(p.headerEdge()) + ", " + DocHome.sizeLabel(p.footerEdge()));
                    if (v != null) {
                        tellError("Header and footer position", distances(v));
                    }
                }).arg(DISTANCES, this::distances));
        set.add(new OfficeCommand("layout.lineNumbers", "Layout", "Page setup", "Line numbers",
                FontImage.MATERIAL_FORMAT_LIST_NUMBERED, a -> {
                    String[] labels = {"None", "Every line", "Every 5 lines", "Every 10 lines"};
                    int[] counts = {0, 1, 5, 10};
                    Runnable[] acts = new Runnable[counts.length];
                    int current = -1;
                    for (int i = 0; i < acts.length; i++) {
                        final int c = counts[i];
                        acts[i] = () -> setPage(page().withLineNumbers(c));
                        if (counts[i] == page().lineNumbers) {
                            current = i;
                        }
                    }
                    Ask.choose(a, "Line numbers", labels, current, acts);
                }).arg("number every N lines, or none", this::lineNumbers));
        asian(set, "format.phonetic", "Phonetic guide", "the guide text over the selection, or none",
                this::phonetic);
        asian(set, "format.enclose", "Enclose characters", "circle, square or none", this::enclose);
        asian(set, "para.asianTypography", "Asian typography",
                "compress punctuation on or off", this::compress);
        asian(set, "layout.documentGrid", "Document grid",
                "lines per page and characters per line, as \"36 40\"; or none", this::grid);
        asian(set, "layout.hyphenation", "Hyphenation", "automatic or none", this::hyphenation);
        set.add(new OfficeCommand("layout.sectionRtl", "Layout", "Page setup", "Right-to-left section",
                FontImage.MATERIAL_FORMAT_TEXTDIRECTION_R_TO_L,
                a -> tellError("Right-to-left section", sectionRtl(null)))
                .on(() -> page().has(PageSpec.RTL))
                .arg("on or off", this::sectionRtl));
    }

    /// Turns the section's right-to-left reading on or off: its columns then fill from the right
    /// and its paragraphs and tables read right to left. Null flips it.
    String sectionRtl(String v) {
        PageSpec p = page();
        String t = v == null ? "" : v.trim();
        boolean on;
        if (v == null) {
            on = !p.has(PageSpec.RTL);
        } else if ("on".equals(t) || "rtl".equals(t) || "true".equals(t)) {
            on = true;
        } else if ("off".equals(t) || "ltr".equals(t) || "false".equals(t)) {
            on = false;
        } else {
            return "Say on or off";
        }
        setPage(p.withTextFlags(on ? p.textFlags | PageSpec.RTL : p.textFlags & ~PageSpec.RTL));
        return null;
    }

    private void asian(CommandSet set, String id, String label, String hint,
            OfficeCommand.ArgAction apply) {
        set.add(new OfficeCommand(id, "Layout", "Asian layout", label, (char) 0, a -> {
            String v = Ask.value(label, hint, "");
            if (v != null) {
                tellError(label, apply.run(v));
            }
        }).arg(hint, apply));
    }

    String phonetic(String v) {
        if (v == null) {
            return "Give the guide text";
        }
        final String t = "none".equals(v.trim()) ? "" : v.trim();
        view.formatSelection(s -> s.withRuby(t));
        return null;
    }

    String enclose(String v) {
        String t = v == null ? "" : v.trim();
        final int kind = "circle".equals(t) ? TextStyle.ENCLOSE_CIRCLE : "square".equals(t)
                ? TextStyle.ENCLOSE_SQUARE : "none".equals(t) ? TextStyle.ENCLOSE_NONE : -1;
        if (kind < 0) {
            return "Not an enclosure: " + v;
        }
        view.formatSelection(s -> s.withEnclose(kind));
        return null;
    }

    String compress(String v) {
        String t = v == null ? "" : v.trim();
        int on = t.endsWith("on") ? 1 : t.endsWith("off") ? 0 : -1;
        if (on < 0) {
            return "Say on or off";
        }
        PageSpec p = page();
        setPage(p.withTextFlags(on == 1 ? p.textFlags | PageSpec.COMPRESS_PUNCTUATION
                : p.textFlags & ~PageSpec.COMPRESS_PUNCTUATION));
        return null;
    }

    String hyphenation(String v) {
        String t = v == null ? "" : v.trim();
        int on = "automatic".equals(t) || "on".equals(t) ? 1 : "none".equals(t) || "off".equals(t)
                ? 0 : -1;
        if (on < 0) {
            return "Say automatic or none";
        }
        PageSpec p = page();
        setPage(p.withTextFlags(on == 1 ? p.textFlags | PageSpec.HYPHENATE
                : p.textFlags & ~PageSpec.HYPHENATE));
        return null;
    }

    String grid(String v) {
        String t = v == null ? "" : v.trim();
        if ("none".equals(t)) {
            setPage(page().withGrid(0, 0));
            return null;
        }
        int sp = t.indexOf(' ');
        int lines = (int) Ask.number(sp < 0 ? t : t.substring(0, sp), -1);
        int chars = sp < 0 ? 0 : (int) Ask.number(t.substring(sp + 1).trim(), -1);
        if (lines < 0 || lines > 200 || chars < 0 || chars > 200) {
            return "Not a grid: " + v;
        }
        setPage(page().withGrid(lines, chars));
        return null;
    }

    String distances(String v) {
        if (v == null || v.trim().length() == 0) {
            return "Give a distance";
        }
        String t = v.trim();
        if ("auto".equals(t)) {
            setPage(page().withHeaderDistance(-1, -1));
            return null;
        }
        int comma = t.indexOf(',');
        float h = Ask.number(comma < 0 ? t : t.substring(0, comma), -1);
        float f = comma < 0 ? h : Ask.number(t.substring(comma + 1), -1);
        PageSpec p = page();
        if (h < 0 || f < 0 || h >= p.top + 72 || f >= p.bottom + 72) {
            return "Not a distance: " + v;
        }
        setPage(p.withHeaderDistance(h, f));
        return null;
    }

    String lineNumbers(String v) {
        if (v == null || v.trim().length() == 0) {
            return "Give a count";
        }
        String t = v.trim();
        if ("none".equals(t) || "0".equals(t)) {
            setPage(page().withLineNumbers(0));
            return null;
        }
        int n = (int) Ask.number(t, -1);
        if (n < 1 || n > 100) {
            return "Not a line count: " + v;
        }
        setPage(page().withLineNumbers(n));
        return null;
    }

    private static void tellError(String title, String error) {
        if (error != null) {
            Ask.tell(title, error);
        }
    }

    private PageSpec page() {
        return view.getModel().getDocument().page;
    }

    private void setPage(PageSpec p) {
        Document d = view.getModel().getDocument();
        view.getModel().setDocument(d.withPage(p));
    }

    private static String hex(int rgb) {
        String h = Integer.toHexString(rgb & 0xffffff);
        while (h.length() < 6) {
            h = "0" + h;
        }
        return "#" + h;
    }

    String pageColor(String v) {
        if (v == null) {
            return "Give a color";
        }
        if ("none".equals(v.trim()) || v.trim().length() == 0) {
            setPage(page().withPageColor(-1));
            return null;
        }
        int c = DocHome.parseColor(v);
        if (c < 0) {
            return "Not a colour: " + v;
        }
        setPage(page().withPageColor(c));
        return null;
    }

    String pageBorders(String v) {
        if (v == null) {
            return "Give a width";
        }
        String t = v.trim();
        if ("none".equals(t) || t.length() == 0) {
            setPage(page().withBorder(0, 0));
            return null;
        }
        int comma = t.indexOf(',');
        float w = Ask.number(comma < 0 ? t : t.substring(0, comma), -1);
        int c = comma < 0 ? 0 : DocHome.parseColor(t.substring(comma + 1));
        if (w <= 0 || w > 12 || c < 0) {
            return "Not a border: " + v;
        }
        setPage(page().withBorder(w, c));
        return null;
    }

    private void numbering(int format, int start) {
        setPage(page().withNumbering(format, start));
    }

    String numberArg(String v) {
        if (v == null || v.trim().length() == 0) {
            return "Give a format";
        }
        String t = v.trim();
        int sp = t.indexOf(' ');
        String f = sp < 0 ? t : t.substring(0, sp);
        int format = "1".equals(f) ? 0 : "i".equals(f) ? 1 : "I".equals(f) ? 2 : "a".equals(f) ? 3
                : "A".equals(f) ? 4 : -1;
        if (format < 0) {
            return "Not a page number format: " + f;
        }
        int start = page().numberStart;
        if (sp > 0) {
            start = (int) Ask.number(t.substring(sp + 1), -1);
            if (start < 0) {
                return "Not a starting number: " + t.substring(sp + 1);
            }
        }
        numbering(format, start);
        return null;
    }

    static final String NOTE_RULES = "format (1, i, I, a, A or *), optional start, continuous, section"
            + " or page, and bottom, beneath, section-end or document-end, as \"i 1 section beneath\"";
    private static final String[] NOTE_FORMATS = {"1", "i", "I", "a", "A", "*"};
    private static final String[] NOTE_RESTARTS = {"continuous", "section", "page"};
    // indexed by NoteNumbering's POSITION_ constants
    private static final String[] NOTE_POSITIONS = {"bottom", "beneath", "section-end", "document-end"};

    private NoteNumbering noteRulesOf(boolean end) {
        NoteNumbering n = end ? page().endnoteNumbering() : page().footnoteNumbering();
        return n != null ? n : end ? NoteNumbering.ENDNOTES : NoteNumbering.FOOTNOTES;
    }

    String noteRulesText(boolean end) {
        NoteNumbering n = noteRulesOf(end);
        return NOTE_FORMATS[n.format] + " " + n.start + " " + NOTE_RESTARTS[n.restart] + " "
                + NOTE_POSITIONS[n.position];
    }

    /// Sets the document's footnote or endnote numbering from "format [start] [restart]".
    String noteRules(boolean end, String v) {
        if (v == null || v.trim().length() == 0) {
            return "Give a format";
        }
        NoteNumbering n = noteRulesOf(end);
        String rest = v.trim();
        int word = 0;
        while (rest.length() > 0) {
            int sp = rest.indexOf(' ');
            String w = sp < 0 ? rest : rest.substring(0, sp);
            rest = sp < 0 ? "" : rest.substring(sp + 1).trim();
            int f = indexOf(NOTE_FORMATS, w);
            int r = indexOf(NOTE_RESTARTS, w);
            int at = indexOf(NOTE_POSITIONS, w);
            if (word == 0 && f >= 0) {
                n = n.withFormat(f);
            } else if (r >= 0) {
                n = n.withRestart(r);
            } else if (at >= 0) {
                n = n.withPosition(at);
            } else if (word > 0 && Ask.number(w, -1) >= 1) {
                n = n.withStart((int) Ask.number(w, 1));
            } else {
                return "Not a numbering rule: " + w;
            }
            word++;
        }
        PageSpec p = page();
        setPage(end ? p.withNoteNumbering(p.footnoteNumbering(), n) : p.withNoteNumbering(n, p.endnoteNumbering()));
        return null;
    }

    private static int indexOf(String[] a, String w) {
        for (int i = 0; i < a.length; i++) {
            if (a[i].equals(w)) {
                return i;
            }
        }
        return -1;
    }
}
