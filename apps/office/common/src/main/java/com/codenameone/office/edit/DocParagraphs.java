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
import com.codename1.wordprocessing.DocumentView;
import com.codename1.wordprocessing.MarkupProfile;
import com.codename1.wordprocessing.Paragraph;
import com.codename1.wordprocessing.TabStop;
import com.codenameone.office.commands.Ask;
import com.codenameone.office.commands.CommandSet;
import com.codenameone.office.commands.OfficeCommand;
import java.util.ArrayList;
import java.util.List;

/// The paragraph commands past the basics on the Home tab: list formats, distributed alignment,
/// shading and borders, tab stops, pagination and outline levels, text direction and the
/// Paragraph dialog. Every one that asks also takes its answer as an argument.
final class DocParagraphs {
    private static final String HOME = "Home";
    private static final String GROUP = "Paragraph";
    static final String[] BULLETS = {"\u2022", "\u25e6", "\u25aa", "\u25a0", "\u2013", "\u2192", "\u2713", "\u2605",
        "\u25c6", "\u27a2"};
    static final String[] NUMBER_LABELS = {"1, 2, 3", "a, b, c", "A, B, C", "i, ii, iii", "I, II, III"};
    static final String[] NUMBER_FORMATS = {Paragraph.FORMAT_DECIMAL, Paragraph.FORMAT_LOWER_LETTER,
        Paragraph.FORMAT_UPPER_LETTER, Paragraph.FORMAT_LOWER_ROMAN, Paragraph.FORMAT_UPPER_ROMAN};
    static final String[] SHADE_NAMES = {"No colour", "Light grey", "Light yellow", "Light green", "Light blue",
        "Light red"};
    static final int[] SHADES = {-1, 0xe7e6e6, 0xfff2cc, 0xe2efd9, 0xdeeaf6, 0xfbe4d5};
    static final String[] BORDER_NAMES = {"No border", "Bottom border", "Top border", "Left border", "Right border",
        "Top and bottom", "Outside borders"};
    static final int[] BORDERS = {0, Paragraph.BORDER_BOTTOM, Paragraph.BORDER_TOP, Paragraph.BORDER_LEFT,
        Paragraph.BORDER_RIGHT, Paragraph.BORDER_TOP | Paragraph.BORDER_BOTTOM, Paragraph.BORDER_ALL};

    private final DocumentView view;
    private final MarkupProfile profile;

    DocParagraphs(DocumentView view, MarkupProfile profile) {
        this.view = view;
        this.profile = profile;
    }

    private OfficeCommand gate(OfficeCommand c, MarkupProfile.Feature f) {
        if (profile != null && !profile.allows(f)) {
            c.disable(f.label() + " is not available in this file's format");
        }
        return c;
    }

    private Paragraph caret() {
        return view.getParagraphAtCaret();
    }

    void register(CommandSet set) {
        lists(set);
        gate(set.add(new OfficeCommand("para.distribute", HOME, GROUP, "Distributed", FontImage.MATERIAL_FORMAT_ALIGN_JUSTIFY,
                a -> DocFormat.setAlign(view, Paragraph.DISTRIBUTE))
                .on(() -> Paragraph.DISTRIBUTE.equals(DocFormat.align(view))).hide().keywords("justify spread")),
                MarkupProfile.Feature.ALIGNMENT);
        gate(set.add(new OfficeCommand("para.shading", HOME, GROUP, "Shading", FontImage.MATERIAL_FORMAT_COLOR_FILL, a -> {
            Runnable[] acts = new Runnable[SHADES.length];
            int checked = -1;
            Paragraph p = caret();
            for (int i = 0; i < SHADES.length; i++) {
                final int c = SHADES[i];
                acts[i] = () -> view.formatParagraphs(q -> q.withShading(c));
                if (p != null && p.shading == c) {
                    checked = i;
                }
            }
            Ask.choose(a, "Shading", SHADE_NAMES, checked, acts);
        }).arg("a colour as #rrggbb or none", this::shadingArg).keywords("background fill")),
                MarkupProfile.Feature.PAGE_FEATURES);
        gate(set.add(new OfficeCommand("para.borders", HOME, GROUP, "Borders", FontImage.MATERIAL_BORDER_ALL, a -> {
            Runnable[] acts = new Runnable[BORDERS.length];
            int checked = -1;
            Paragraph p = caret();
            for (int i = 0; i < BORDERS.length; i++) {
                final int b = BORDERS[i];
                acts[i] = () -> borders(b);
                if (p != null && p.borders == b) {
                    checked = i;
                }
            }
            Ask.choose(a, "Borders", BORDER_NAMES, checked, acts);
        }).arg("sides: top, bottom, left, right, all or none", this::bordersArg).hide().keywords("rule line box")),
                MarkupProfile.Feature.PAGE_FEATURES);
        gate(set.add(new OfficeCommand("para.tabs", HOME, GROUP, "Tabs", (char) 0, a -> {
            String v = Ask.value("Tabs", "positions in points, such as 72, 144r, 216c, 288d.", tabSpec(caret()));
            if (v != null) {
                tell("Tabs", tabsArg(v));
            }
        }).arg("tab stops in points: 72, 144r, 216c, 288d. (l, r, c, d align; . - _ leaders; none clears)",
                this::tabsArg).hide().keywords("tab stops leader")), MarkupProfile.Feature.PAGE_FEATURES);
        flag(set, "para.keepLines", "Keep lines together", p -> p.keepLines, (p, on) -> p.withKeepLines(on));
        flag(set, "para.widowControl", "Widow/Orphan control", p -> p.widowControl, (p, on) -> p.withWidowControl(on));
        set.add(new OfficeCommand("para.outlineLevel", HOME, GROUP, "Outline level", (char) 0, a -> {
            String[] labels = new String[10];
            Runnable[] acts = new Runnable[10];
            labels[0] = "Body text";
            for (int i = 0; i < 10; i++) {
                final int level = i;
                if (i > 0) {
                    labels[i] = "Level " + i;
                }
                acts[i] = () -> view.formatParagraphs(q -> q.withOutlineLevel(level));
            }
            Paragraph p = caret();
            Ask.choose(a, "Outline level", labels, p == null ? -1 : p.outlineLevel, acts);
        }).arg("1 to 9, or 0 for body text", v -> {
            final int n = (int) Ask.number(v, -1);
            if (n < 0 || n > 9) {
                return "Not an outline level: " + v;
            }
            view.formatParagraphs(q -> q.withOutlineLevel(n));
            return null;
        }).hide());
        gate(set.add(new OfficeCommand("para.rtl", HOME, GROUP, "Right-to-left", FontImage.MATERIAL_FORMAT_TEXTDIRECTION_R_TO_L,
                a -> view.formatParagraphs(p -> p.withRtl(true))).on(() -> caret() != null && caret().rtl).hide()
                .keywords("direction bidi hebrew arabic")), MarkupProfile.Feature.ALIGNMENT);
        gate(set.add(new OfficeCommand("para.ltr", HOME, GROUP, "Left-to-right", FontImage.MATERIAL_FORMAT_TEXTDIRECTION_L_TO_R,
                a -> view.formatParagraphs(p -> p.withDirection(Paragraph.DIRECTION_LTR))).on(() -> caret() != null && !caret().rtl).hide()
                .keywords("direction")), MarkupProfile.Feature.ALIGNMENT);
        set.add(new OfficeCommand("para.promote", HOME, GROUP, "Promote", (char) 0, a -> DocOutline.shift(view, -1))
                .hide().keywords("outline level heading"));
        set.add(new OfficeCommand("para.demote", HOME, GROUP, "Demote", (char) 0, a -> DocOutline.shift(view, 1))
                .hide().keywords("outline level heading"));
        set.add(new OfficeCommand("para.dialog", HOME, GROUP, "Paragraph settings", FontImage.MATERIAL_TUNE,
                this::dialog).arg("settings such as align=center; before=12; after=6; left=36; right=0; first=-18; "
                + "spacing=1.5; outline=2; keepNext; keepLines; widow=off; pageBreak; rtl", this::dialogArg)
                .hide().keywords("indents spacing format"));
    }

    // ---- lists ----

    private void lists(CommandSet set) {
        gate(set.add(new OfficeCommand("para.multilevel", HOME, GROUP, "Multilevel list",
                FontImage.MATERIAL_FORMAT_LIST_NUMBERED_RTL, a -> {
                    String[] labels = {"1. a. i.", "1. 1.1. 1.1.1.", "Bullets by level"};
                    Runnable[] acts = {() -> list(Paragraph.NUMBERED, ""),
                            () -> list(Paragraph.NUMBERED, Paragraph.FORMAT_MULTILEVEL), () -> list(Paragraph.BULLET, "")};
                    Paragraph p = caret();
                    int checked = p == null || p.list.length() == 0 ? -1 : Paragraph.BULLET.equals(p.list) ? 2
                            : Paragraph.FORMAT_MULTILEVEL.equals(p.listFormat) ? 1 : 0;
                    Ask.choose(a, "Multilevel list", labels, checked, acts);
                }).arg("outline (1.1.1), letters (1. a. i.) or bullets", v -> {
                    String s = v.trim();
                    if (s.startsWith("o") || s.startsWith("1.1")) {
                        list(Paragraph.NUMBERED, Paragraph.FORMAT_MULTILEVEL);
                    } else if (s.startsWith("l") || s.startsWith("1.")) {
                        list(Paragraph.NUMBERED, "");
                    } else if (s.startsWith("b")) {
                        list(Paragraph.BULLET, "");
                    } else {
                        return "Not a multilevel list: " + v;
                    }
                    return null;
                }).keywords("outline numbering")), MarkupProfile.Feature.LISTS);
        gate(set.add(new OfficeCommand("para.defineBullet", HOME, GROUP, "Define new bullet", (char) 0, a -> {
            Runnable[] acts = new Runnable[BULLETS.length];
            for (int i = 0; i < BULLETS.length; i++) {
                final String b = BULLETS[i];
                acts[i] = () -> list(Paragraph.BULLET, b);
            }
            Paragraph p = caret();
            int checked = -1;
            for (int i = 0; p != null && i < BULLETS.length; i++) {
                if (Paragraph.BULLET.equals(p.list) && BULLETS[i].equals(p.listFormat)) {
                    checked = i;
                }
            }
            Ask.choose(a, "Bullet", BULLETS, checked, acts);
        }).arg("the bullet character", v -> {
            String s = v.trim();
            if (s.length() != 1) {
                return "Give one character";
            }
            list(Paragraph.BULLET, "\u2022".equals(s) ? "" : s);
            return null;
        }).hide()), MarkupProfile.Feature.LISTS);
        gate(set.add(new OfficeCommand("para.defineNumber", HOME, GROUP, "Define new number format", (char) 0, a -> {
            Runnable[] acts = new Runnable[NUMBER_FORMATS.length];
            for (int i = 0; i < NUMBER_FORMATS.length; i++) {
                final String f = NUMBER_FORMATS[i];
                acts[i] = () -> list(Paragraph.NUMBERED, f);
            }
            Paragraph p = caret();
            int checked = -1;
            for (int i = 0; p != null && i < NUMBER_FORMATS.length; i++) {
                if (Paragraph.NUMBERED.equals(p.list) && NUMBER_FORMATS[i].equals(p.listFormat)) {
                    checked = i;
                }
            }
            Ask.choose(a, "Number format", NUMBER_LABELS, checked, acts);
        }).arg("1, a, A, i or I", v -> {
            String s = v.trim();
            String[] keys = {"1", "a", "A", "i", "I"};
            for (int i = 0; i < keys.length; i++) {
                if (keys[i].equals(s) || NUMBER_FORMATS[i].equals(s)) {
                    list(Paragraph.NUMBERED, NUMBER_FORMATS[i]);
                    return null;
                }
            }
            return "Not a number format: " + v;
        }).hide()), MarkupProfile.Feature.LISTS);
    }

    // puts the selected paragraphs in a list of a kind and format, keeping each one's level
    private void list(final String kind, final String format) {
        view.formatParagraphs(p -> p.withList(kind, p.list.length() > 0 ? p.listLevel : 0).withListFormat(format));
    }

    // ---- shading and borders ----

    static int parseColor(String v) {
        String s = v.trim();
        if (s.startsWith("#")) {
            s = s.substring(1);
        }
        if (s.length() != 6) {
            return -2;
        }
        int out = 0;
        for (int i = 0; i < 6; i++) {
            int d = Character.digit(s.charAt(i), 16);
            if (d < 0) {
                return -2;
            }
            out = out << 4 | d;
        }
        return out;
    }

    private String shadingArg(String v) {
        final int c = "none".equals(v.trim()) ? -1 : parseColor(v);
        if (c < -1) {
            return "Not a colour: " + v;
        }
        view.formatParagraphs(p -> p.withShading(c));
        return null;
    }

    private void borders(final int sides) {
        view.formatParagraphs(p -> p.withBorders(sides, p.borders == 0 ? 0 : p.borderColor,
                p.borders == 0 ? 0.5f : p.borderWidth));
    }

    private String bordersArg(String v) {
        int sides = 0;
        for (String w : v.split("[ ,;]+")) {
            if (w.length() == 0) {
                continue;
            }
            if ("top".equals(w)) {
                sides |= Paragraph.BORDER_TOP;
            } else if ("bottom".equals(w)) {
                sides |= Paragraph.BORDER_BOTTOM;
            } else if ("left".equals(w)) {
                sides |= Paragraph.BORDER_LEFT;
            } else if ("right".equals(w)) {
                sides |= Paragraph.BORDER_RIGHT;
            } else if ("all".equals(w) || "box".equals(w) || "outside".equals(w)) {
                sides |= Paragraph.BORDER_ALL;
            } else if (!"none".equals(w)) {
                return "Not a side: " + w;
            }
        }
        borders(sides);
        return null;
    }

    // ---- tabs ----

    static String tabSpec(Paragraph p) {
        StringBuilder b = new StringBuilder();
        if (p == null) {
            return "";
        }
        for (TabStop t : p.tabs) {
            if (b.length() > 0) {
                b.append(", ");
            }
            float pos = t.position;
            b.append(Math.abs(pos - Math.round(pos)) < 0.01f ? String.valueOf(Math.round(pos)) : String.valueOf(pos));
            if (TabStop.RIGHT.equals(t.alignment)) {
                b.append('r');
            } else if (TabStop.CENTER.equals(t.alignment)) {
                b.append('c');
            } else if (TabStop.DECIMAL.equals(t.alignment)) {
                b.append('d');
            }
            if (t.leader != 0 && t.leader != ' ') {
                b.append(t.leader);
            }
        }
        return b.toString();
    }

    /// Parses a tab specification: comma-separated positions in points, each optionally followed
    /// by an alignment letter and a leader character.
    static List<TabStop> parseTabs(String v) {
        List<TabStop> out = new ArrayList<TabStop>();
        if ("none".equals(v.trim()) || v.trim().length() == 0) {
            return out;
        }
        for (String part : v.split(",")) {
            String s = part.trim();
            int i = 0;
            while (i < s.length() && (Character.isDigit(s.charAt(i)) || s.charAt(i) == '.')
                    && !(s.charAt(i) == '.' && i == s.length() - 1)) {
                i++;
            }
            float pos = Ask.number(s.substring(0, i), -1);
            if (pos <= 0 || pos > 2000) {
                return null;
            }
            String align = TabStop.LEFT;
            char leader = 0;
            for (int k = i; k < s.length(); k++) {
                char c = s.charAt(k);
                if (c == 'r') {
                    align = TabStop.RIGHT;
                } else if (c == 'c') {
                    align = TabStop.CENTER;
                } else if (c == 'd') {
                    align = TabStop.DECIMAL;
                } else if (c == '.' || c == '-' || c == '_') {
                    leader = c;
                } else if (c != 'l' && c != ' ') {
                    return null;
                }
            }
            out.add(new TabStop(pos, align, leader));
        }
        return out;
    }

    private String tabsArg(String v) {
        final List<TabStop> tabs = parseTabs(v);
        if (tabs == null) {
            return "Not tab stops: " + v;
        }
        view.formatParagraphs(p -> p.withTabs(tabs));
        return null;
    }

    // ---- flags ----

    private interface Get {
        boolean get(Paragraph p);
    }

    private interface Put {
        Paragraph set(Paragraph p, boolean on);
    }

    private void flag(CommandSet set, String id, String label, final Get get, final Put put) {
        set.add(new OfficeCommand(id, HOME, GROUP, label, (char) 0, a -> {
            Paragraph p = caret();
            final boolean on = p == null || !get.get(p);
            view.formatParagraphs(q -> put.set(q, on));
        }).on(() -> caret() != null && get.get(caret())).hide().keywords("pagination"));
    }

    // ---- the Paragraph dialog ----

    private void dialog(com.codename1.ui.Component anchor) {
        final Paragraph p = caret();
        if (p == null) {
            Ask.tell("Paragraph", "Put the caret in a paragraph first.");
            return;
        }
        String[] labels = {"Indents and spacing...", "Outline level...", "Keep with next", "Keep lines together",
            "Widow/Orphan control", "Page break before", "Right-to-left"};
        Runnable[] acts = {
                () -> {
                    String v = Ask.value("Indents and spacing", "settings", spec(p));
                    if (v != null) {
                        tell("Paragraph", dialogArg(v));
                    }
                },
                () -> {
                    String v = Ask.value("Outline level", "1 to 9, or 0 for body text", String.valueOf(p.outlineLevel));
                    if (v != null) {
                        tell("Paragraph", dialogArg("outline=" + v));
                    }
                },
                () -> view.formatParagraphs(q -> q.withKeepNext(!p.keepNext)),
                () -> view.formatParagraphs(q -> q.withKeepLines(!p.keepLines)),
                () -> view.formatParagraphs(q -> q.withWidowControl(!p.widowControl)),
                () -> view.formatParagraphs(q -> q.withPageBreak(!p.pageBreak)),
                () -> view.formatParagraphs(q -> q.withDirection(p.rtl ? Paragraph.DIRECTION_LTR : Paragraph.DIRECTION_RTL))};
        Ask.choose(anchor, "Paragraph", labels, -1, acts);
    }

    private static String num(float f) {
        return Math.abs(f - Math.round(f)) < 0.001f ? String.valueOf(Math.round(f)) : String.valueOf(f);
    }

    /// The dialog's settings for a paragraph, in the form `dialogArg` reads.
    static String spec(Paragraph p) {
        return "align=" + p.align + "; before=" + num(p.before) + "; after=" + num(p.after) + "; left="
                + num(p.indent) + "; right=" + num(p.rightIndent) + "; first=" + num(p.firstLine) + "; spacing="
                + num(p.lineSpacing);
    }

    private static void tell(String title, String err) {
        if (err != null) {
            Ask.tell(title, err);
        }
    }

    /// Applies `key=value` settings, separated by semicolons, to the selected paragraphs; a key
    /// with no value switches a flag on, and `off` or `false` switches it off.
    String dialogArg(String v) {
        final List<String[]> settings = new ArrayList<String[]>();
        for (String part : v.split(";")) {
            String s = part.trim();
            if (s.length() == 0) {
                continue;
            }
            int eq = s.indexOf('=');
            String key = eq < 0 ? s : s.substring(0, eq).trim();
            String val = eq < 0 ? "on" : s.substring(eq + 1).trim();
            String err = check(key, val);
            if (err != null) {
                return err;
            }
            settings.add(new String[] {key, val});
        }
        if (settings.isEmpty()) {
            return "Give settings such as align=center; before=12";
        }
        view.formatParagraphs(p -> {
            Paragraph q = p;
            for (String[] kv : settings) {
                q = apply(q, kv[0], kv[1]);
            }
            return q;
        });
        return null;
    }

    private static boolean onOff(String v) {
        return !("off".equals(v) || "false".equals(v) || "no".equals(v) || "0".equals(v));
    }

    private static String check(String key, String val) {
        if ("align".equals(key)) {
            return Paragraph.LEFT.equals(val) || Paragraph.CENTER.equals(val) || Paragraph.RIGHT.equals(val)
                    || Paragraph.JUSTIFY.equals(val) || Paragraph.DISTRIBUTE.equals(val) ? null
                    : "Not an alignment: " + val;
        }
        if ("before".equals(key) || "after".equals(key) || "left".equals(key) || "right".equals(key)) {
            float f = Ask.number(val, -1);
            return f < 0 || f > 1000 ? "Not a size in points: " + val : null;
        }
        if ("first".equals(key)) {
            float f = Ask.number(val.startsWith("-") ? val.substring(1) : val, -1);
            return f < 0 || f > 1000 ? "Not a size in points: " + val : null;
        }
        if ("spacing".equals(key)) {
            float f = Ask.number(val, -1);
            return f <= 0 || f > 10 ? "Not a line spacing: " + val : null;
        }
        if ("outline".equals(key)) {
            float f = Ask.number(val, -1);
            return f < 0 || f > 9 ? "Not an outline level: " + val : null;
        }
        if ("keepNext".equals(key) || "keepLines".equals(key) || "widow".equals(key) || "pageBreak".equals(key)
                || "rtl".equals(key)) {
            return null;
        }
        return "Unknown setting: " + key;
    }

    private static Paragraph apply(Paragraph p, String key, String val) {
        if ("align".equals(key)) {
            return p.withAlign(val);
        }
        if ("before".equals(key)) {
            return p.withSpacing(Ask.number(val, 0), p.after, p.lineSpacing);
        }
        if ("after".equals(key)) {
            return p.withSpacing(p.before, Ask.number(val, 0), p.lineSpacing);
        }
        if ("spacing".equals(key)) {
            return p.withSpacing(p.before, p.after, Ask.number(val, 1));
        }
        if ("left".equals(key)) {
            return p.withIndents(Ask.number(val, 0), p.firstLine, p.rightIndent);
        }
        if ("right".equals(key)) {
            return p.withIndents(p.indent, p.firstLine, Ask.number(val, 0));
        }
        if ("first".equals(key)) {
            float f = val.startsWith("-") ? -Ask.number(val.substring(1), 0) : Ask.number(val, 0);
            return p.withIndents(p.indent, f, p.rightIndent);
        }
        if ("outline".equals(key)) {
            return p.withOutlineLevel((int) Ask.number(val, 0));
        }
        boolean on = onOff(val);
        if ("keepNext".equals(key)) {
            return p.withKeepNext(on);
        }
        if ("keepLines".equals(key)) {
            return p.withKeepLines(on);
        }
        if ("widow".equals(key)) {
            return p.withWidowControl(on);
        }
        if ("pageBreak".equals(key)) {
            return p.withPageBreak(on);
        }
        return p.withRtl(on);
    }
}
