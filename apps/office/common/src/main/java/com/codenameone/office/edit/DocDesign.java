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
import com.codename1.wordprocessing.PageSpec;
import com.codenameone.office.commands.Ask;
import com.codenameone.office.commands.CommandSet;
import com.codenameone.office.commands.OfficeCommand;

/// The page's design: paper color, a border around every page and the page number format.
final class DocDesign {
    private static final String DESIGN = "Design";
    private static final String BACKGROUND = "Page background";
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
}
