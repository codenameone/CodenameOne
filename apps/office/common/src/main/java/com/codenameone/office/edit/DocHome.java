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
import com.codename1.wordprocessing.Document;
import com.codename1.wordprocessing.DocumentModel;
import com.codename1.wordprocessing.DocumentView;
import com.codename1.wordprocessing.MarkupProfile;
import com.codename1.wordprocessing.Paragraph;
import com.codename1.wordprocessing.RichText;
import com.codename1.wordprocessing.TextPosition;
import com.codename1.wordprocessing.TextStyle;
import com.codenameone.office.commands.Ask;
import com.codenameone.office.commands.CommandSet;
import com.codenameone.office.commands.OfficeCommand;
import java.util.ArrayList;
import java.util.List;

/// The Home tab of a document: clipboard, font, paragraph, styles and editing. The ids are
/// the word processing catalog's, so the same command is called the same everywhere.
final class DocHome {
    static final String[] FONTS = {"Serif", "Sans", "Mono", "Georgia", "Times New Roman", "Arial",
        "Helvetica", "Verdana", "Calibri", "Cambria", "Courier New"};
    static final float[] SIZES = {8, 9, 10, 10.5f, 11, 12, 14, 16, 18, 20, 22, 24, 26, 28, 36, 48, 72};
    static final String[] COLOR_NAMES = {"Automatic", "Black", "Dark gray", "Red", "Orange", "Gold", "Green",
        "Teal", "Blue", "Indigo", "Purple", "Pink"};
    static final int[] COLORS = {0x202833, 0x000000, 0x5f6673, 0xd92d20, 0xe8590c, 0xb08900, 0x14a35a,
        0x0e8a8a, 0x2f6bff, 0x4f5bd5, 0x8a3ffc, 0xd6336c};
    static final String[] HIGHLIGHT_NAMES = {"No color", "Yellow", "Bright green", "Turquoise", "Pink",
        "Blue", "Red", "Gray"};
    static final int[] HIGHLIGHTS = {TextStyle.NO_BACKGROUND, 0xffff00, 0x00ff00, 0x00ffff, 0xff00ff,
        0x7fb3ff, 0xff6b6b, 0xc0c0c0};
    private static final String HOME = "Home";

    private final DocumentView view;
    private final MarkupProfile profile;
    private TextStyle copiedStyle;
    private Paragraph copiedParagraph;
    private boolean painting;
    private String findText = "";

    DocHome(DocumentView view, MarkupProfile profile) {
        this.view = view;
        this.profile = profile;
    }

    private boolean allows(MarkupProfile.Feature f) {
        return profile == null || profile.allows(f);
    }

    private OfficeCommand gate(OfficeCommand c, MarkupProfile.Feature f) {
        if (!allows(f)) {
            c.disable(f.label() + " is not available in " + (profile.getFormat() == Document.Format.MARKDOWN
                    ? "Markdown" : "AsciiDoc"));
        }
        return c;
    }

    void register(final CommandSet set) {
        clipboard(set);
        font(set);
        paragraph(set);
        styles(set);
        editing(set);
        view.addCaretListener(e -> {
            if (painting && view.getSelection() != null && copiedStyle != null) {
                painting = false;
                applyCopied();
                set.fireChanged();
            }
        });
    }

    private void clipboard(CommandSet set) {
        set.add(new OfficeCommand("edit.paste", HOME, "Clipboard", "Paste", FontImage.MATERIAL_CONTENT_PASTE,
                a -> view.pasteClipboard()));
        set.add(new OfficeCommand("edit.pasteText", HOME, "Clipboard", "Paste text only",
                FontImage.MATERIAL_CONTENT_PASTE_GO, a -> pastePlain())).keywords("plain keep text");
        set.add(new OfficeCommand("edit.pasteMerge", HOME, "Clipboard", "Paste and match formatting", (char) 0,
                a -> pastePlain())).hide().keywords("merge formatting");
        set.add(new OfficeCommand("edit.cut", HOME, "Clipboard", "Cut", FontImage.MATERIAL_CONTENT_CUT,
                a -> {
                    view.cutSelection();
                    DocFileExtras.remember();
                }));
        set.add(new OfficeCommand("edit.copy", HOME, "Clipboard", "Copy", FontImage.MATERIAL_CONTENT_COPY,
                a -> {
                    view.copySelection();
                    DocFileExtras.remember();
                }));
        set.add(new OfficeCommand("edit.formatPainter", HOME, "Clipboard", "Format painter",
                FontImage.MATERIAL_FORMAT_PAINT, a -> {
                    copyFormat();
                    painting = true;
                }).on(() -> painting).keywords("copy formatting brush"));
        set.add(new OfficeCommand("edit.copyFormat", HOME, "Clipboard", "Copy formatting", (char) 0,
                a -> copyFormat())).hide();
        set.add(new OfficeCommand("edit.pasteFormat", HOME, "Clipboard", "Paste formatting", (char) 0,
                a -> applyCopied())).hide().enabledWhen(() -> copiedStyle != null, "Copy formatting first");
    }

    private void pastePlain() {
        Object o = com.codename1.ui.Display.getInstance().getPasteDataFromClipboard();
        if (o != null) {
            view.typeText(o.toString());
        }
    }

    private void copyFormat() {
        copiedStyle = DocFormat.caretStyle(view);
        copiedParagraph = view.getParagraphAtCaret();
    }

    private void applyCopied() {
        if (copiedStyle == null) {
            return;
        }
        final TextStyle s = copiedStyle;
        view.formatSelection(old -> new TextStyle(s.font, s.size, s.color, s.bold, s.italic, s.underline,
                s.strike, s.background, old.link, s.script, old.revision).withEffectsOf(s));
        final Paragraph p = copiedParagraph;
        if (p != null) {
            view.formatParagraphs(q -> q.withStyle(p.style).withAlign(p.align)
                    .withSpacing(p.before, p.after, p.lineSpacing).withIndents(p.indent, p.firstLine, p.rightIndent));
        }
    }

    private void font(CommandSet set) {
        gate(set.add(new OfficeCommand("format.font", HOME, "Font", "Font", FontImage.MATERIAL_FONT_DOWNLOAD,
                a -> {
                    Runnable[] acts = new Runnable[FONTS.length];
                    int cur = -1;
                    for (int i = 0; i < FONTS.length; i++) {
                        final String f = FONTS[i];
                        acts[i] = () -> setFont(f);
                        if (FONTS[i].equals(DocFormat.caretStyle(view).font)) {
                            cur = i;
                        }
                    }
                    Ask.choose(a, "Font", FONTS, cur, acts);
                }).arg("a font name", v -> {
                    setFont(v);
                    return null;
                }).keywords("typeface family")), MarkupProfile.Feature.FONT_FAMILY);
        gate(set.add(new OfficeCommand("format.size", HOME, "Font", "Font size", FontImage.MATERIAL_FORMAT_SIZE,
                a -> {
                    String[] labels = new String[SIZES.length];
                    Runnable[] acts = new Runnable[SIZES.length];
                    int cur = -1;
                    for (int i = 0; i < SIZES.length; i++) {
                        final float s = SIZES[i];
                        labels[i] = sizeLabel(s);
                        acts[i] = () -> setSize(s);
                        if (Math.abs(DocFormat.caretStyle(view).size - s) < 0.01f) {
                            cur = i;
                        }
                    }
                    Ask.choose(a, "Font size", labels, cur, acts);
                }).arg("a size in points", v -> {
                    float s = Ask.number(v, -1);
                    if (s <= 0 || s > 1638) {
                        return "Not a font size: " + v;
                    }
                    setSize(s);
                    return null;
                })), MarkupProfile.Feature.FONT_SIZE);
        gate(set.add(new OfficeCommand("format.growFont", HOME, "Font", "Increase font size",
                FontImage.MATERIAL_TEXT_INCREASE, a -> step(true))), MarkupProfile.Feature.FONT_SIZE);
        gate(set.add(new OfficeCommand("format.shrinkFont", HOME, "Font", "Decrease font size",
                FontImage.MATERIAL_TEXT_DECREASE, a -> step(false))), MarkupProfile.Feature.FONT_SIZE);
        toggle(set, "format.bold", "Bold", FontImage.MATERIAL_FORMAT_BOLD, DocFormat.BOLD, MarkupProfile.Feature.BOLD);
        toggle(set, "format.italic", "Italic", FontImage.MATERIAL_FORMAT_ITALIC, DocFormat.ITALIC,
                MarkupProfile.Feature.ITALIC);
        toggle(set, "format.underline", "Underline", FontImage.MATERIAL_FORMAT_UNDERLINED, DocFormat.UNDERLINE,
                MarkupProfile.Feature.UNDERLINE);
        toggle(set, "format.strikethrough", "Strikethrough", FontImage.MATERIAL_STRIKETHROUGH_S, DocFormat.STRIKE,
                MarkupProfile.Feature.STRIKETHROUGH);
        gate(set.add(new OfficeCommand("format.subscript", HOME, "Font", "Subscript", FontImage.MATERIAL_SUBSCRIPT,
                a -> script(TextStyle.SUBSCRIPT)).on(() -> TextStyle.SUBSCRIPT.equals(DocFormat.caretStyle(view).script))),
                MarkupProfile.Feature.SUBSCRIPT);
        gate(set.add(new OfficeCommand("format.superscript", HOME, "Font", "Superscript",
                FontImage.MATERIAL_SUPERSCRIPT, a -> script(TextStyle.SUPERSCRIPT))
                .on(() -> TextStyle.SUPERSCRIPT.equals(DocFormat.caretStyle(view).script))), MarkupProfile.Feature.SUPERSCRIPT);
        gate(set.add(new OfficeCommand("format.color", HOME, "Font", "Font color",
                FontImage.MATERIAL_FORMAT_COLOR_TEXT, a -> palette(a, "Font color", COLOR_NAMES, COLORS, false))
                .arg("a colour name or #rrggbb", v -> colorArg(v, false)).keywords("text colour")),
                MarkupProfile.Feature.COLOR);
        gate(set.add(new OfficeCommand("format.highlight", HOME, "Font", "Text highlight color",
                FontImage.MATERIAL_BORDER_COLOR, a -> palette(a, "Highlight", HIGHLIGHT_NAMES, HIGHLIGHTS, true))
                .arg("a colour name or #rrggbb", v -> colorArg(v, true)).keywords("marker background")),
                MarkupProfile.Feature.HIGHLIGHT);
        effects(set);
        set.add(new OfficeCommand("format.changeCase", HOME, "Font", "Change case", FontImage.MATERIAL_TITLE,
                a -> {
                    String[] labels = {"Sentence case.", "lowercase", "UPPERCASE", "Capitalize Each Word",
                        "tOGGLE cASE"};
                    Runnable[] acts = new Runnable[labels.length];
                    for (int i = 0; i < labels.length; i++) {
                        final int mode = i;
                        acts[i] = () -> changeCase(mode);
                    }
                    Ask.choose(a, "Change case", labels, -1, acts);
                }).arg("sentence, lower, upper, title or toggle", v -> {
                    String[] names = {"sentence", "lower", "upper", "title", "toggle"};
                    for (int i = 0; i < names.length; i++) {
                        if (names[i].equalsIgnoreCase(v.trim())) {
                            changeCase(i);
                            return null;
                        }
                    }
                    return "Unknown case " + v;
                }));
        set.add(new OfficeCommand("format.clear", HOME, "Font", "Clear all formatting",
                FontImage.MATERIAL_FORMAT_CLEAR, a -> clearFormatting()));
    }

    /// The Font dialog's effects: double lines, capitals, hidden text, the relief effects,
    /// character spacing, position, scale and shading.
    private void effects(CommandSet set) {
        effect(set, "format.doubleUnderline", "Double underline", FontImage.MATERIAL_FORMAT_UNDERLINED,
                TextStyle.DOUBLE_UNDERLINE);
        effect(set, "format.doubleStrikethrough", "Double strikethrough", FontImage.MATERIAL_STRIKETHROUGH_S,
                TextStyle.DOUBLE_STRIKE);
        effect(set, "format.smallCaps", "Small caps", FontImage.MATERIAL_TEXT_FIELDS, TextStyle.SMALL_CAPS);
        effect(set, "format.allCaps", "All caps", FontImage.MATERIAL_TITLE, TextStyle.ALL_CAPS);
        effect(set, "format.hidden", "Hidden", FontImage.MATERIAL_VISIBILITY_OFF, TextStyle.HIDDEN);
        effect(set, "format.outline", "Outline", FontImage.MATERIAL_BORDER_STYLE, TextStyle.OUTLINE);
        effect(set, "format.shadow", "Shadow", FontImage.MATERIAL_FILTER_DRAMA, TextStyle.SHADOW);
        effect(set, "format.emboss", "Emboss", FontImage.MATERIAL_LAYERS, TextStyle.EMBOSS);
        effect(set, "format.engrave", "Engrave", FontImage.MATERIAL_BLUR_ON, TextStyle.ENGRAVE);
        set.add(new OfficeCommand("format.spacing", HOME, "Font", "Character spacing", FontImage.MATERIAL_SPACE_BAR,
                a -> askNumber("Character spacing", "points, negative to condense", 0))
                .arg("points, negative to condense", v -> numberArg(v, 0)).keywords("expanded condensed kerning"));
        set.add(new OfficeCommand("format.position", HOME, "Font", "Character position",
                FontImage.MATERIAL_VERTICAL_ALIGN_TOP,
                a -> askNumber("Raise by", "points, negative to lower", 1))
                .arg("points, negative to lower", v -> numberArg(v, 1)).keywords("raised lowered baseline"));
        set.add(new OfficeCommand("format.scale", HOME, "Font", "Character scale", FontImage.MATERIAL_FIT_SCREEN,
                a -> askNumber("Character scale", "percent, 100 for normal", 2))
                .arg("percent, 100 for normal", v -> numberArg(v, 2)).keywords("stretch width"));
        // the model has one run background: Word's shading and highlight both write it, so
        // shading takes any colour and highlight the marker palette
        set.add(new OfficeCommand("format.shading", HOME, "Font", "Character shading",
                FontImage.MATERIAL_FORMAT_COLOR_FILL, a -> palette(a, "Shading", COLOR_NAMES, COLORS, true))
                .arg("a colour name or #rrggbb", v -> {
                    for (int i = 0; i < COLOR_NAMES.length; i++) {
                        if (COLOR_NAMES[i].equalsIgnoreCase(v.trim())) {
                            setColor(COLORS[i], true);
                            return null;
                        }
                    }
                    int c = parseColor(v);
                    if (c < 0) {
                        return "Not a colour: " + v;
                    }
                    setColor(c, true);
                    return null;
                }).keywords("background fill"));
    }

    private void effect(CommandSet set, String id, String label, char icon, final int bit) {
        set.add(new OfficeCommand(id, HOME, "Font", label, icon, a -> toggleEffect(bit))
                .on(() -> DocFormat.caretStyle(view).has(bit)));
    }

    void toggleEffect(final int bit) {
        final boolean on = !DocFormat.caretStyle(view).has(bit);
        view.formatSelection(s -> {
            if (!on && bit == TextStyle.DOUBLE_UNDERLINE) {
                return s.withUnderline(false);
            }
            if (!on && bit == TextStyle.DOUBLE_STRIKE) {
                return s.withStrike(false);
            }
            return s.withEffect(bit, on);
        });
    }

    private void askNumber(String title, String hint, int kind) {
        TextStyle s = DocFormat.caretStyle(view);
        String cur = kind == 0 ? sizeLabel(s.spacing) : kind == 1 ? sizeLabel(s.position)
                : Integer.toString(s.scale);
        String v = Ask.value(title, hint, cur);
        if (v != null) {
            String err = numberArg(v, kind);
            if (err != null) {
                Ask.tell(title, err);
            }
        }
    }

    /// Sets character spacing (`kind` 0), position (1) or scale (2) from typed text.
    String numberArg(String v, int kind) {
        final float n = Ask.number(v, Float.NaN);
        if (Float.isNaN(n) || kind == 2 && (n < 1 || n > 600) || kind != 2 && Math.abs(n) > 1584) {
            return "Not a valid value: " + v;
        }
        if (kind == 0) {
            view.formatSelection(s -> s.withSpacing(n));
        } else if (kind == 1) {
            view.formatSelection(s -> s.withPosition(n));
        } else {
            view.formatSelection(s -> s.withScale(Math.round(n)));
        }
        return null;
    }

    private void toggle(CommandSet set, String id, String label, char icon, final int attr,
            MarkupProfile.Feature f) {
        gate(set.add(new OfficeCommand(id, HOME, "Font", label, icon, a -> DocFormat.toggle(view, attr))
                .on(() -> DocFormat.has(view, attr))), f);
    }

    static String sizeLabel(float s) {
        return Math.abs(s - Math.round(s)) < 0.001f ? Integer.toString(Math.round(s)) : Float.toString(s);
    }

    void setFont(final String f) {
        view.formatSelection(s -> s.withFont(f));
    }

    void setSize(final float size) {
        view.formatSelection(s -> s.withSize(size));
    }

    private void step(final boolean up) {
        view.formatSelection(s -> s.withSize(next(s.size, up)));
    }

    static float next(float size, boolean up) {
        if (up) {
            for (float s : SIZES) {
                if (s > size + 0.01f) {
                    return s;
                }
            }
            return Math.min(1638, size + 10);
        }
        for (int i = SIZES.length - 1; i >= 0; i--) {
            if (SIZES[i] < size - 0.01f) {
                return SIZES[i];
            }
        }
        return Math.max(1, size - 1);
    }

    private void script(final String kind) {
        final boolean off = kind.equals(DocFormat.caretStyle(view).script);
        view.formatSelection(s -> s.withScript(off ? TextStyle.BASELINE : kind));
    }

    private void palette(Component anchor, String title, String[] names, final int[] colors, final boolean bg) {
        Runnable[] acts = new Runnable[colors.length];
        for (int i = 0; i < colors.length; i++) {
            final int c = colors[i];
            acts[i] = () -> setColor(c, bg);
        }
        Ask.choose(anchor, title, names, -1, acts);
    }

    private String colorArg(String v, boolean bg) {
        String[] names = bg ? HIGHLIGHT_NAMES : COLOR_NAMES;
        int[] colors = bg ? HIGHLIGHTS : COLORS;
        for (int i = 0; i < names.length; i++) {
            if (names[i].equalsIgnoreCase(v.trim())) {
                setColor(colors[i], bg);
                return null;
            }
        }
        int c = parseColor(v);
        if (c < 0) {
            return "Not a colour: " + v;
        }
        setColor(c, bg);
        return null;
    }

    static int parseColor(String v) {
        String t = v.trim();
        if (t.startsWith("#")) {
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

    private void setColor(final int c, boolean bg) {
        if (bg) {
            view.formatSelection(s -> s.withBackground(c));
        } else {
            view.formatSelection(s -> s.withColor(c));
        }
    }

    private void clearFormatting() {
        view.formatSelection(s -> new TextStyle(TextStyle.DEFAULT.font, TextStyle.DEFAULT.size,
                TextStyle.DEFAULT.color, false, false, false, false, TextStyle.NO_BACKGROUND, s.link,
                TextStyle.BASELINE, s.revision));
        view.formatParagraphs(p -> p.withStyle("Normal"));
    }

    /// Rewrites the case of the selected text, or of the word at the caret.
    void changeCase(int mode) {
        DocumentModel m = view.getModel();
        TextPosition[] sel = view.getSelection();
        TextPosition from;
        TextPosition to;
        if (sel == null) {
            Paragraph p = view.getParagraphAtCaret();
            TextPosition c = view.getCaret();
            if (p == null || c == null) {
                return;
            }
            String t = p.text.plainText();
            int a = c.offset;
            int b = c.offset;
            while (a > 0 && Character.isLetterOrDigit(t.charAt(a - 1))) {
                a--;
            }
            while (b < t.length() && Character.isLetterOrDigit(t.charAt(b))) {
                b++;
            }
            from = new TextPosition(p.id, a);
            to = new TextPosition(p.id, b);
        } else {
            from = sel[0];
            to = sel[1];
        }
        List<Paragraph> all = DocWalk.paragraphs(m.getDocument());
        boolean in = false;
        boolean sentenceStart = true;
        m.beginGroup();
        try {
            for (Paragraph p : all) {
                boolean first = p.id.equals(from.paragraphId);
                boolean last = p.id.equals(to.paragraphId);
                if (first) {
                    in = true;
                }
                if (in) {
                    int a = first ? from.offset : 0;
                    int b = last ? to.offset : p.text.length();
                    RichText changed = recase(p.text, a, b, mode, sentenceStart);
                    sentenceStart = true;
                    if (!changed.equals(p.text)) {
                        m.replaceParagraph(p.withText(changed));
                    }
                }
                if (last) {
                    break;
                }
            }
        } finally {
            m.endGroup();
        }
        view.setSelection(from, to);
    }

    static RichText recase(RichText text, int a, int b, int mode, boolean sentenceStart) {
        String plain = text.plainText();
        RichText.Builder out = new RichText.Builder();
        boolean wordStart = a == 0 || !Character.isLetterOrDigit(plain.charAt(a - 1));
        boolean sentence = sentenceStart && a == 0;
        int pos = 0;
        for (int r = 0; r < text.runCount(); r++) {
            String run = text.runText(r);
            TextStyle st = text.runStyle(r);
            if (text.runObject(r) != null) {
                out.append(text.runObject(r), st);
                pos += run.length();
                continue;
            }
            StringBuilder sb = new StringBuilder(run.length());
            for (int i = 0; i < run.length(); i++, pos++) {
                char ch = run.charAt(i);
                if (pos >= a && pos < b) {
                    boolean letter = Character.isLetterOrDigit(ch);
                    switch (mode) {
                        case 0:
                            ch = sentence && letter ? Character.toUpperCase(ch) : Character.toLowerCase(ch);
                            break;
                        case 1:
                            ch = Character.toLowerCase(ch);
                            break;
                        case 2:
                            ch = Character.toUpperCase(ch);
                            break;
                        case 3:
                            ch = wordStart && letter ? Character.toUpperCase(ch) : Character.toLowerCase(ch);
                            break;
                        default:
                            ch = Character.isUpperCase(ch) ? Character.toLowerCase(ch) : Character.toUpperCase(ch);
                            break;
                    }
                    if (letter) {
                        sentence = false;
                    } else if (ch == '.' || ch == '!' || ch == '?') {
                        sentence = true;
                    }
                    wordStart = !letter;
                }
                sb.append(ch);
            }
            out.append(sb.toString(), st);
        }
        return out.build();
    }

    private void paragraph(CommandSet set) {
        gate(set.add(new OfficeCommand("para.bullets", HOME, "Paragraph", "Bullets",
                FontImage.MATERIAL_FORMAT_LIST_BULLETED, a -> DocFormat.toggleList(view, Paragraph.BULLET))
                .on(() -> DocFormat.inList(view, Paragraph.BULLET))), MarkupProfile.Feature.LISTS);
        gate(set.add(new OfficeCommand("para.numbering", HOME, "Paragraph", "Numbering",
                FontImage.MATERIAL_FORMAT_LIST_NUMBERED, a -> DocFormat.toggleList(view, Paragraph.NUMBERED))
                .on(() -> DocFormat.inList(view, Paragraph.NUMBERED))), MarkupProfile.Feature.LISTS);
        gate(set.add(new OfficeCommand("para.listLevel", HOME, "Paragraph", "Change list level", (char) 0, a -> {
            String[] labels = new String[9];
            Runnable[] acts = new Runnable[9];
            for (int i = 0; i < 9; i++) {
                final int level = i;
                labels[i] = "Level " + (i + 1);
                acts[i] = () -> view.formatParagraphs(p -> p.withList(p.list, level));
            }
            Paragraph p = view.getParagraphAtCaret();
            Ask.choose(a, "List level", labels, p == null ? -1 : p.listLevel, acts);
        }).hide().enabledWhen(() -> {
            Paragraph p = view.getParagraphAtCaret();
            return p != null && p.list.length() > 0;
        }, "Put the caret in a list first")), MarkupProfile.Feature.LISTS);
        gate(set.add(new OfficeCommand("para.restartNumbering", HOME, "Paragraph", "Restart numbering", (char) 0,
                a -> view.formatParagraphs(p -> p.withListStart(1))).hide()
                .enabledWhen(() -> DocFormat.inList(view, Paragraph.NUMBERED), "Put the caret in a numbered list")),
                MarkupProfile.Feature.LISTS);
        gate(set.add(new OfficeCommand("para.setNumberingValue", HOME, "Paragraph", "Set numbering value",
                (char) 0, a -> {
                    String v = Ask.value("Set numbering value", "Start at", "1");
                    setStart(v);
                }).hide().arg("the number to start at", v -> setStart(v))
                .enabledWhen(() -> DocFormat.inList(view, Paragraph.NUMBERED), "Put the caret in a numbered list")),
                MarkupProfile.Feature.LISTS);
        gate(set.add(new OfficeCommand("para.outdent", HOME, "Paragraph", "Decrease indent",
                FontImage.MATERIAL_FORMAT_INDENT_DECREASE, a -> indent(-1))), MarkupProfile.Feature.INDENT);
        gate(set.add(new OfficeCommand("para.indent", HOME, "Paragraph", "Increase indent",
                FontImage.MATERIAL_FORMAT_INDENT_INCREASE, a -> indent(1))), MarkupProfile.Feature.INDENT);
        align(set, "para.alignLeft", "Align left", FontImage.MATERIAL_FORMAT_ALIGN_LEFT, Paragraph.LEFT);
        align(set, "para.alignCenter", "Center", FontImage.MATERIAL_FORMAT_ALIGN_CENTER, Paragraph.CENTER);
        align(set, "para.alignRight", "Align right", FontImage.MATERIAL_FORMAT_ALIGN_RIGHT, Paragraph.RIGHT);
        align(set, "para.justify", "Justify", FontImage.MATERIAL_FORMAT_ALIGN_JUSTIFY, Paragraph.JUSTIFY);
        // the reading direction of the paragraph at the caret, shown checked when it reads
        // right to left; body paragraphs and table cells alike, kept in Word as w:bidi
        set.add(new OfficeCommand("para.rightToLeft", HOME, "Paragraph", "Right to left",
                FontImage.MATERIAL_FORMAT_TEXTDIRECTION_R_TO_L,
                x -> view.setParagraphDirection(!view.isRightToLeftAtCaret()))
                .on(view::isRightToLeftAtCaret).keywords("rtl ltr bidi direction hebrew arabic"));
        gate(set.add(new OfficeCommand("para.lineSpacing", HOME, "Paragraph", "Line spacing",
                FontImage.MATERIAL_FORMAT_LINE_SPACING, a -> {
                    final float[] values = {1, 1.15f, 1.5f, 2, 2.5f, 3};
                    String[] labels = new String[values.length];
                    Runnable[] acts = new Runnable[values.length];
                    Paragraph cur = view.getParagraphAtCaret();
                    int checked = -1;
                    for (int i = 0; i < values.length; i++) {
                        final float v = values[i];
                        labels[i] = Math.abs(values[i] - Math.round(values[i])) < 0.001f ? Math.round(values[i]) + ".0"
                            : Float.toString(values[i]);
                        acts[i] = () -> lineSpacing(v);
                        if (cur != null && Math.abs(cur.lineSpacing - v) < 0.01f) {
                            checked = i;
                        }
                    }
                    Ask.choose(a, "Line spacing", labels, checked, acts);
                }).arg("a multiple of a line, such as 1.5", v -> {
                    float f = Ask.number(v, -1);
                    if (f <= 0 || f > 10) {
                        return "Not a line spacing: " + v;
                    }
                    lineSpacing(f);
                    return null;
                })), MarkupProfile.Feature.LINE_SPACING);
        gate(set.add(new OfficeCommand("para.addSpaceBefore", HOME, "Paragraph", "Add space before paragraph",
                (char) 0, a -> view.formatParagraphs(p -> p.withSpacing(p.before > 0 ? 0 : 12, p.after,
                        p.lineSpacing))).hide().keywords("spacing")), MarkupProfile.Feature.LINE_SPACING);
        gate(set.add(new OfficeCommand("para.removeSpaceAfter", HOME, "Paragraph", "Remove space after paragraph",
                (char) 0, a -> view.formatParagraphs(p -> p.withSpacing(p.before, p.after > 0 ? 0 : 8,
                        p.lineSpacing))).hide().keywords("spacing")), MarkupProfile.Feature.LINE_SPACING);
        set.add(new OfficeCommand("para.keepNext", HOME, "Paragraph", "Keep with next", (char) 0,
                a -> {
                    final boolean on = !keepNext();
                    view.formatParagraphs(p -> p.withKeepNext(on));
                }).on(this::keepNext).hide());
        set.add(new OfficeCommand("para.pageBreakBefore", HOME, "Paragraph", "Page break before", (char) 0,
                a -> {
                    final boolean on = !breakBefore();
                    view.formatParagraphs(p -> p.withPageBreak(on));
                }).on(this::breakBefore).hide());
        set.add(new OfficeCommand("para.hangingIndent", HOME, "Paragraph", "Hanging indent", (char) 0,
                a -> view.formatParagraphs(p -> p.firstLine < 0 ? p.withIndents(Math.max(0, p.indent - 36), 0,
                        p.rightIndent) : p.withIndents(p.indent + 36, -36, p.rightIndent))).hide());
        set.add(new OfficeCommand("para.sort", HOME, "Paragraph", "Sort", FontImage.MATERIAL_SORT_BY_ALPHA,
                a -> {
                    String[] labels = {"A to Z", "Z to A"};
                    Runnable[] acts = {() -> sort(true), () -> sort(false)};
                    Ask.choose(a, "Sort paragraphs", labels, -1, acts);
                }).hide().keywords("alphabetical order"));
    }

    private String setStart(String v) {
        final int n = (int) Ask.number(v, -1);
        if (n < 0) {
            return "Not a number: " + v;
        }
        view.formatParagraphs(p -> p.withListStart(n));
        return null;
    }

    private boolean keepNext() {
        Paragraph p = view.getParagraphAtCaret();
        return p != null && p.keepNext;
    }

    private boolean breakBefore() {
        Paragraph p = view.getParagraphAtCaret();
        return p != null && p.pageBreak;
    }

    private void align(CommandSet set, String id, String label, char icon, final String a) {
        OfficeCommand c = set.add(new OfficeCommand(id, HOME, "Paragraph", label, icon, x -> DocFormat.setAlign(view, a))
                .on(() -> a.equals(DocFormat.align(view))));
        if (!Paragraph.LEFT.equals(a)) {
            gate(c, MarkupProfile.Feature.ALIGNMENT);
        }
    }

    private void indent(final int dir) {
        view.formatParagraphs(p -> {
            if (p.list.length() > 0) {
                return p.withList(p.list, Math.max(0, Math.min(8, p.listLevel + dir)));
            }
            return p.withIndents(Math.max(0, p.indent + dir * 36), p.firstLine, p.rightIndent);
        });
    }

    private void lineSpacing(final float v) {
        view.formatParagraphs(p -> p.withSpacing(p.before, p.after, v));
    }

    /// Sorts the selected paragraphs, or all top-level paragraphs, by their text.
    void sort(final boolean ascending) {
        DocumentModel m = view.getModel();
        Document d = m.getDocument();
        TextPosition[] sel = view.getSelection();
        int first = 0;
        int last = d.blocks.size() - 1;
        if (sel != null) {
            DocWalk.Place a = DocWalk.place(d, sel[0]);
            DocWalk.Place b = DocWalk.place(d, sel[1]);
            if (a != null && b != null && !a.inTable() && !b.inTable()) {
                first = a.block;
                last = b.block;
            }
        }
        List<Paragraph> run = new ArrayList<Paragraph>();
        for (int i = first; i <= last; i++) {
            Block b = d.blocks.get(i);
            if (!(b instanceof Paragraph)) {
                return;
            }
            run.add((Paragraph) b);
        }
        List<Paragraph> sorted = new ArrayList<Paragraph>(run);
        for (int i = 1; i < sorted.size(); i++) {
            Paragraph x = sorted.get(i);
            int j = i - 1;
            while (j >= 0 && compare(sorted.get(j), x, ascending) > 0) {
                sorted.set(j + 1, sorted.get(j));
                j--;
            }
            sorted.set(j + 1, x);
        }
        m.beginGroup();
        try {
            for (int i = 0; i < sorted.size(); i++) {
                if (sorted.get(i) != run.get(i)) { //NOPMD CompareObjectsWithEquals - the same paragraph object means it did not move
                    m.setBlock(first + i, sorted.get(i));
                }
            }
        } finally {
            m.endGroup();
        }
    }

    private static int compare(Paragraph a, Paragraph b, boolean ascending) {
        String x = a.text.plainText();
        String y = b.text.plainText();
        int n = Math.min(x.length(), y.length());
        int r = 0;
        for (int i = 0; i < n && r == 0; i++) {
            r = Character.toLowerCase(x.charAt(i)) - Character.toLowerCase(y.charAt(i));
        }
        if (r == 0) {
            r = x.length() - y.length();
        }
        return ascending ? r : -r;
    }

    private void styles(CommandSet set) {
        set.add(new OfficeCommand("para.style", HOME, "Styles", "Styles", FontImage.MATERIAL_STYLE, a -> {
            Runnable[] acts = new Runnable[DocFormat.styleCount()];
            for (int i = 0; i < acts.length; i++) {
                final int n = i;
                acts[i] = () -> DocFormat.setStyle(view, n);
            }
            Ask.choose(a, "Paragraph style", DocFormat.styleLabels(), DocFormat.styleIndex(view), acts);
        }).arg("a style name, such as Heading 1", v -> {
            for (int i = 0; i < DocFormat.styleCount(); i++) {
                if (DocFormat.styleLabel(i).equalsIgnoreCase(v.trim())) {
                    DocFormat.setStyle(view, i);
                    return null;
                }
            }
            return "No style " + v;
        }).wide().keywords("styles gallery heading title"));
        styleCommand(set, "para.normal", "Normal", 0);
        styleCommand(set, "para.heading1", "Heading 1", 2);
        styleCommand(set, "para.heading2", "Heading 2", 3);
        styleCommand(set, "para.heading3", "Heading 3", 4);
    }

    private void styleCommand(CommandSet set, String id, String label, final int index) {
        OfficeCommand c = set.add(new OfficeCommand(id, HOME, "Styles", label, (char) 0,
                a -> DocFormat.setStyle(view, index)).on(() -> DocFormat.styleIndex(view) == index).hide());
        if (index > 0) {
            gate(c, MarkupProfile.Feature.HEADINGS);
        }
    }

    private void editing(CommandSet set) {
        set.add(new OfficeCommand("edit.find", HOME, "Editing", "Find", FontImage.MATERIAL_SEARCH, a -> {
            String v = Ask.value("Find", "Text to find", findText);
            if (v != null && !find(v, true)) {
                Ask.tell("Find", "\"" + v + "\" is not in the document.");
            }
        }).arg("the text to find", v -> find(v, true) ? null : "Not found: " + v).keywords("search"));
        set.add(new OfficeCommand("edit.findNext", HOME, "Editing", "Find next", (char) 0,
                a -> findOrTell(true)).hide().enabledWhen(() -> findText.length() > 0, "Find something first"));
        set.add(new OfficeCommand("edit.findPrevious", HOME, "Editing", "Find previous", (char) 0,
                a -> findOrTell(false)).hide().enabledWhen(() -> findText.length() > 0, "Find something first"));
        set.add(new OfficeCommand("edit.replace", HOME, "Editing", "Replace", FontImage.MATERIAL_FIND_REPLACE,
                a -> {
                    String what = Ask.value("Replace", "Text to find", findText);
                    if (what == null) {
                        return;
                    }
                    String with = Ask.value("Replace with", "Replacement", "");
                    int n = replaceAll(what, with == null ? "" : with);
                    Ask.tell("Replace", n == 0 ? "Nothing matched." : "Replaced " + n
                            + (n == 1 ? " occurrence." : " occurrences."));
                }).arg("find=>replacement", v -> {
                    int at = v.indexOf("=>");
                    if (at <= 0) {
                        return "Give the text and its replacement as find=>replacement";
                    }
                    replaceAll(v.substring(0, at), v.substring(at + 2));
                    return null;
                }));
        set.add(new OfficeCommand("edit.replaceAll", HOME, "Editing", "Replace all", (char) 0,
                a -> set.get("edit.replace").run(a)).hide()
                .arg("find=>replacement", v -> set.get("edit.replace").run(v)));
        set.add(new OfficeCommand("select.all", HOME, "Editing", "Select all", FontImage.MATERIAL_SELECT_ALL,
                a -> view.selectAll()));
        set.add(new OfficeCommand("select.objects", HOME, "Editing", "Select objects", FontImage.MATERIAL_HIGHLIGHT_ALT,
                a -> {
                    if (view.selectObjects() == 0) {
                        Ask.tell("Select objects", "There are no floating drawings to select.");
                    }
                }).keywords("drawings shapes multiple"));
        set.add(new OfficeCommand("select.similar", HOME, "Editing", "Select text with similar formatting",
                (char) 0, a -> selectSimilar()).hide());
    }

    private void findOrTell(boolean forward) {
        if (!find(findText, forward)) {
            Ask.tell("Find", "\"" + findText + "\" is not in the document.");
        }
    }

    /// Finds the next (or previous) match from the caret and selects it, wrapping around.
    boolean find(String text, boolean forward) {
        findText = text;
        List<Paragraph> all = DocWalk.paragraphs(view.getModel().getDocument());
        if (all.isEmpty() || text.length() == 0) {
            return false;
        }
        TextPosition[] sel = view.getSelection();
        TextPosition from = sel != null ? (forward ? sel[1] : sel[0]) : view.getCaret();
        int start = 0;
        int offset = 0;
        if (from != null) {
            for (int i = 0; i < all.size(); i++) {
                if (all.get(i).id.equals(from.paragraphId)) {
                    start = i;
                    offset = from.offset;
                    break;
                }
            }
        }
        int n = all.size();
        for (int k = 0; k <= n; k++) {
            int i = forward ? (start + k) % n : (start - k + n) % n;
            String t = all.get(i).text.plainText();
            int at;
            if (forward) {
                at = DocWalk.indexOf(t, text, k == 0 ? offset : 0, false);
            } else {
                at = DocWalk.lastIndexOf(t, text, k == 0 ? offset : t.length(), false);
            }
            if (at >= 0) {
                String id = all.get(i).id;
                view.setSelection(new TextPosition(id, at), new TextPosition(id, at + text.length()));
                view.revealCaret();
                return true;
            }
        }
        return false;
    }

    /// Replaces every match, as one step of undo.
    int replaceAll(String what, String with) {
        findText = what;
        DocumentModel m = view.getModel();
        int count = 0;
        m.beginGroup();
        try {
            for (Paragraph p : DocWalk.paragraphs(m.getDocument())) {
                String t = p.text.plainText();
                int at = DocWalk.indexOf(t, what, 0, false);
                if (at < 0) {
                    continue;
                }
                RichText text = p.text;
                int shift = 0;
                while (at >= 0) {
                    TextStyle st = text.styleAt(at + shift);
                    text = text.delete(at + shift, at + shift + what.length())
                            .insert(at + shift, RichText.of(with, st));
                    shift += with.length() - what.length();
                    count++;
                    at = DocWalk.indexOf(t, what, at + what.length(), false);
                }
                m.replaceParagraph(p.withText(text));
            }
        } finally {
            m.endGroup();
        }
        return count;
    }

    private void selectSimilar() {
        TextStyle s = DocFormat.caretStyle(view);
        for (Paragraph p : DocWalk.paragraphs(view.getModel().getDocument())) {
            for (int i = 0; i < p.text.length(); i++) {
                TextStyle t = p.text.styleAt(i);
                if (t.bold == s.bold && t.italic == s.italic && Math.abs(t.size - s.size) < 0.01f && t.font.equals(s.font)) {
                    int e = i;
                    while (e < p.text.length() && p.text.styleAt(e).equals(t)) {
                        e++;
                    }
                    view.setSelection(new TextPosition(p.id, i), new TextPosition(p.id, e));
                    return;
                }
            }
        }
    }
}
