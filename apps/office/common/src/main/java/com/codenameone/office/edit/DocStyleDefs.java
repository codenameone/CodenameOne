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
import com.codename1.wordprocessing.Document;
import com.codename1.wordprocessing.DocumentModel;
import com.codename1.wordprocessing.DocumentView;
import com.codename1.wordprocessing.Paragraph;
import com.codename1.wordprocessing.StyleDef;
import com.codename1.wordprocessing.TextPosition;
import com.codename1.wordprocessing.TextStyle;
import com.codenameone.office.commands.Ask;
import com.codenameone.office.commands.CommandSet;
import com.codenameone.office.commands.OfficeCommand;
import java.util.ArrayList;
import java.util.List;

/// Named style definitions: create a style from the caret's formatting, modify one, update one
/// to match the caret and manage the document's definitions. The definitions live in the
/// document, so every paragraph in the style changes with them.
final class DocStyleDefs {
    private static final String HOME = "Home";
    private static final String STYLES = "Styles";

    private final DocumentView view;

    DocStyleDefs(DocumentView view) {
        this.view = view;
    }

    void register(CommandSet set) {
        set.add(new OfficeCommand("styles.create", HOME, STYLES, "Create a style",
                FontImage.MATERIAL_ADD_BOX, a -> {
                    String v = Ask.value("Create a style",
                            "Name the style; it takes the caret's formatting", "");
                    report("Create a style", v == null ? null : create(v));
                }).arg("the new style's name", this::create));
        set.add(new OfficeCommand("styles.modify", HOME, STYLES, "Modify style",
                FontImage.MATERIAL_EDIT, a -> {
                    String v = Ask.value("Modify style",
                            "Name: bold italic underline plain 14pt font Arial color #2050a0",
                            currentStyle() + ": ");
                    report("Modify style", v == null ? null : modify(v));
                }).arg("the style name, a colon and its formatting", this::modify));
        set.add(new OfficeCommand("styles.updateToMatch", HOME, STYLES, "Update style to match selection",
                FontImage.MATERIAL_SYNC, a -> report("Update style", updateToMatch(currentStyle())))
                .arg("the style to update", this::updateToMatch));
        set.add(new OfficeCommand("styles.manage", HOME, STYLES, "Manage styles",
                FontImage.MATERIAL_TUNE, a -> {
                    List<StyleDef> defs = doc().styles;
                    if (defs.isEmpty()) {
                        Ask.tell("Manage styles", "The document defines no styles of its own.");
                        return;
                    }
                    String[] labels = new String[defs.size()];
                    Runnable[] acts = new Runnable[labels.length];
                    for (int i = 0; i < labels.length; i++) {
                        final String name = defs.get(i).name;
                        labels[i] = "Remove " + describe(defs.get(i));
                        acts[i] = () -> remove(name);
                    }
                    Ask.choose(a, "Manage styles", labels, -1, acts);
                }).arg("remove and a style name, or list", this::manage));
        set.add(new OfficeCommand("format.charStyle", HOME, STYLES, "Character styles",
                FontImage.MATERIAL_TEXT_FIELDS, a -> {
                    List<String> names = charStyleNames();
                    String[] labels = new String[names.size() + 1];
                    Runnable[] acts = new Runnable[labels.length];
                    for (int i = 0; i < names.size(); i++) {
                        final String name = names.get(i);
                        labels[i] = name;
                        acts[i] = () -> report("Character styles", applyCharStyle(name));
                    }
                    labels[names.size()] = "No character style";
                    acts[names.size()] = () -> applyCharStyle("none");
                    Ask.choose(a, "Character styles", labels, -1, acts);
                }).arg("a character style name, or none", this::applyCharStyle));
    }

    /// The gallery's own character styles.
    private static final String[] GALLERY = {"Strong", "Emphasis", "Intense Emphasis",
        "Subtle Emphasis", "Book Title"};

    private static StyleDef galleryStyle(String name) {
        StyleDef d = null;
        if ("Strong".equals(name)) {
            d = new StyleDef(name, null, 0, StyleDef.NO_COLOR, true, false, false);
        } else if ("Emphasis".equals(name)) {
            d = new StyleDef(name, null, 0, StyleDef.NO_COLOR, false, true, false);
        } else if ("Intense Emphasis".equals(name)) {
            d = new StyleDef(name, null, 0, 0x2f5496, false, true, false);
        } else if ("Subtle Emphasis".equals(name)) {
            d = new StyleDef(name, null, 0, 0x595959, false, true, false);
        } else if ("Book Title".equals(name)) {
            d = new StyleDef(name, null, 0, StyleDef.NO_COLOR, true, true, false);
        }
        return d == null ? null : d.withCharacter(true);
    }

    /// The gallery's styles followed by the document's own character styles.
    List<String> charStyleNames() {
        List<String> out = new ArrayList<String>();
        for (String g : GALLERY) {
            out.add(g);
        }
        for (StyleDef d : doc().styles) {
            if (d.character && !out.contains(d.name)) {
                out.add(d.name);
            }
        }
        return out;
    }

    /// Applies a character style to the selection, defining it in the document first when it
    /// is a gallery style the document lacks. `none` takes the style name off the runs.
    String applyCharStyle(String v) {
        final String name = v == null ? "" : v.trim();
        if (name.length() == 0) {
            return "Name a character style";
        }
        if ("none".equals(name)) {
            view.formatSelection(st -> st.withCharStyle(null));
            return null;
        }
        StyleDef def = doc().styleDef(name);
        if (def == null) {
            def = galleryStyle(name);
            if (def == null) {
                return "There is no character style called " + name;
            }
            put(def);
        } else if (!def.character) {
            return name + " is a paragraph style";
        }
        view.formatSelection(def::applyToRun);
        return null;
    }

    private static void report(String title, String err) {
        if (err != null) {
            Ask.tell(title, err);
        }
    }

    private DocumentModel model() {
        return view.getModel();
    }

    private Document doc() {
        return model().getDocument();
    }

    private Paragraph caretParagraph() {
        TextPosition c = view.getCaret();
        return c == null ? null : model().findParagraph(c.paragraphId);
    }

    private String currentStyle() {
        Paragraph p = caretParagraph();
        return p == null ? "Normal" : p.style;
    }

    private TextStyle caretStyle() {
        Paragraph p = caretParagraph();
        if (p == null || p.text.length() == 0) {
            return TextStyle.DEFAULT;
        }
        TextPosition c = view.getCaret();
        return p.text.styleAt(Math.max(0, Math.min(p.text.length() - 1, c.offset)));
    }

    private void put(StyleDef def) {
        List<StyleDef> list = new ArrayList<StyleDef>();
        boolean replaced = false;
        for (StyleDef d : doc().styles) {
            if (d.name.equals(def.name)) {
                list.add(def);
                replaced = true;
            } else {
                list.add(d);
            }
        }
        if (!replaced) {
            list.add(def);
        }
        model().setDocument(doc().withStyles(list));
    }

    String create(String v) {
        final String name = v == null ? "" : v.trim();
        if (name.length() == 0) {
            return "Name the style";
        }
        if (StyleDef.isBuiltIn(name)) {
            return name + " is a built-in style; give the new one another name";
        }
        if (doc().styleDef(name) != null) {
            return "There is already a style called " + name;
        }
        put(StyleDef.of(name, caretStyle()));
        view.formatParagraphs(p -> p.withStyle(name));
        return null;
    }

    String modify(String v) {
        String s = v == null ? "" : v.trim();
        int colon = s.indexOf(':');
        String name;
        String rest;
        if (colon >= 0) {
            name = s.substring(0, colon).trim();
            rest = s.substring(colon + 1);
        } else {
            String[] w = Words.of(s);
            name = w.length == 0 ? "" : w[0];
            rest = w.length == 0 ? "" : s.substring(s.indexOf(name) + name.length());
        }
        if (name.length() == 0) {
            return "Name the style to modify";
        }
        if (StyleDef.isBuiltIn(name)) {
            return name + " is a built-in style and keeps its look";
        }
        StyleDef d = doc().styleDef(name);
        if (d == null) {
            d = new StyleDef(name, null, 0, StyleDef.NO_COLOR, false, false, false);
        }
        String[] w = Words.of(rest);
        if (w.length == 0) {
            return "Say how to change the style: bold, italic, underline, plain, 14pt, font or color";
        }
        String font = d.font;
        float size = d.size;
        int color = d.color;
        boolean bold = d.bold;
        boolean italic = d.italic;
        boolean underline = d.underline;
        for (int i = 0; i < w.length; i++) {
            String t = w[i];
            if ("bold".equalsIgnoreCase(t)) {
                bold = true;
            } else if ("italic".equalsIgnoreCase(t)) {
                italic = true;
            } else if ("underline".equalsIgnoreCase(t)) {
                underline = true;
            } else if ("plain".equalsIgnoreCase(t)) {
                bold = false;
                italic = false;
                underline = false;
            } else if ("font".equalsIgnoreCase(t) && i + 1 < w.length) {
                i++;
                font = w[i];
            } else if ("color".equalsIgnoreCase(t) && i + 1 < w.length) {
                i++;
                int c = hex(w[i]);
                if (c < 0) {
                    return "Give the color as #RRGGBB";
                }
                color = c;
            } else {
                float pt = points(t);
                if (pt <= 0) {
                    return "Not understood: " + t;
                }
                size = pt;
            }
        }
        put(new StyleDef(name, font, size, color, bold, italic, underline));
        return null;
    }

    String updateToMatch(String v) {
        String name = v == null ? "" : v.trim();
        if (name.length() == 0) {
            return "Name the style to update";
        }
        if (StyleDef.isBuiltIn(name)) {
            return name + " is a built-in style and keeps its look";
        }
        put(StyleDef.of(name, caretStyle()));
        return null;
    }

    String manage(String v) {
        String[] w = Words.of(v);
        if (w.length == 0 || "list".equalsIgnoreCase(w[0])) {
            StringBuilder b = new StringBuilder();
            for (StyleDef d : doc().styles) {
                b.append(describe(d)).append('\n');
            }
            Ask.tell("Manage styles", b.length() == 0 ? "The document defines no styles of its own."
                    : b.toString());
            return null;
        }
        if (!"remove".equalsIgnoreCase(w[0]) || w.length < 2) {
            return "Say remove and a style name, or list";
        }
        String s = v.trim();
        String name = s.substring(s.indexOf(w[0]) + w[0].length()).trim();
        return remove(name) ? null : "No style called " + name + " is defined";
    }

    private boolean remove(String name) {
        List<StyleDef> list = new ArrayList<StyleDef>();
        boolean found = false;
        for (StyleDef d : doc().styles) {
            if (d.name.equals(name)) {
                found = true;
            } else {
                list.add(d);
            }
        }
        if (found) {
            model().setDocument(doc().withStyles(list));
        }
        return found;
    }

    static String describe(StyleDef d) {
        StringBuilder b = new StringBuilder(d.name).append(':');
        if (d.font != null) {
            b.append(' ').append(d.font);
        }
        if (d.size > 0) {
            b.append(' ').append((int) d.size).append("pt");
        }
        b.append(d.bold ? " bold" : "").append(d.italic ? " italic" : "")
                .append(d.underline ? " underline" : "");
        return b.toString();
    }

    private static float points(String t) {
        String s = t;
        if (s.length() > 2 && (s.endsWith("pt") || s.endsWith("PT"))) {
            s = s.substring(0, s.length() - 2);
        }
        try {
            float f = Float.parseFloat(s);
            return f > 0 && f <= 1638 ? f : -1;
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private static int hex(String t) {
        String s = t.startsWith("#") ? t.substring(1) : t;
        if (s.length() != 6) {
            return -1;
        }
        int out = 0;
        for (int i = 0; i < 6; i++) {
            int d = Character.digit(s.charAt(i), 16);
            if (d < 0) {
                return -1;
            }
            out = out * 16 + d;
        }
        return out;
    }
}
