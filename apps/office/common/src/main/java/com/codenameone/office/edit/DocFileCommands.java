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
import com.codename1.wordprocessing.DocumentView;
import com.codename1.wordprocessing.PageSpec;
import com.codenameone.office.commands.Ask;
import com.codenameone.office.commands.CommandSet;
import com.codenameone.office.commands.OfficeCommand;

/// Document properties, marking a document final, page setup in one step and the vertical
/// alignment of the body on the page.
final class DocFileCommands {
    private static final String FILE = "File";
    private static final String LAYOUT = "Layout";
    private static final String SETUP = "Page setup";
    private static final String[] ALIGN_NAMES = {"top", "center", "bottom"};
    private static final String[] ALIGN_LABELS = {"Top", "Center", "Bottom"};

    private final DocumentView view;

    DocFileCommands(DocumentView view) {
        this.view = view;
    }

    void register(CommandSet set) {
        set.add(new OfficeCommand("file.properties", FILE, "Info", "Properties",
                FontImage.MATERIAL_EDIT_NOTE, a -> {
                    String t = Ask.value("Properties", "The document's title", doc().title);
                    if (t != null) {
                        title(t);
                    }
                }).arg("the document's title", v -> {
                    title(v);
                    return null;
                }));
        set.add(new OfficeCommand("file.protect", FILE, "Info", "Protect document",
                FontImage.MATERIAL_LOCK, a -> protect(!Document.READ_ONLY.equals(doc().protection)))
                .on(() -> Document.READ_ONLY.equals(doc().protection)).arg("final or editable", v -> {
                    String s = v.trim();
                    if ("final".equalsIgnoreCase(s) || "editable".equalsIgnoreCase(s)) {
                        protect("final".equalsIgnoreCase(s));
                        return null;
                    }
                    return "Give final or editable";
                }).keywords("mark final read only"));
        set.add(new OfficeCommand("layout.pageSetup", LAYOUT, SETUP, "Page setup",
                FontImage.MATERIAL_SETTINGS_OVERSCAN, a -> {
                    PageSpec p = doc().page;
                    String v = Ask.value("Page setup", "Width, height and margin in points",
                            Math.round(p.width) + " " + Math.round(p.height) + " " + Math.round(p.top));
                    if (v != null) {
                        String err = pageSetup(v);
                        if (err != null) {
                            Ask.tell("Page setup", err);
                        }
                    }
                }).arg("width, height and margin in points, such as 612 792 72", this::pageSetup));
        set.add(new OfficeCommand("layout.verticalAlign", LAYOUT, SETUP, "Vertical alignment",
                FontImage.MATERIAL_VERTICAL_ALIGN_CENTER, a -> {
                    Runnable[] acts = new Runnable[ALIGN_NAMES.length];
                    for (int i = 0; i < acts.length; i++) {
                        final int align = i;
                        acts[i] = () -> verticalAlign(align);
                    }
                    Ask.choose(a, "Vertical alignment", ALIGN_LABELS, doc().page.verticalAlign, acts);
                }).arg("top, center or bottom", v -> {
                    for (int i = 0; i < ALIGN_NAMES.length; i++) {
                        if (ALIGN_NAMES[i].equalsIgnoreCase(v.trim())) {
                            verticalAlign(i);
                            return null;
                        }
                    }
                    return "Give top, center or bottom";
                }));
    }

    private Document doc() {
        return view.getModel().getDocument();
    }

    void title(String t) {
        view.getModel().setDocument(doc().withTitle(t.trim()));
    }

    void protect(boolean markFinal) {
        view.getModel().setDocument(doc().withProtection(markFinal ? Document.READ_ONLY : Document.NO_PROTECTION));
    }

    void verticalAlign(int align) {
        view.getModel().setDocument(doc().withPage(doc().page.withVerticalAlign(align)));
    }

    /// Sets the paper size and one margin for all four sides, keeping the page's other settings.
    String pageSetup(String v) {
        String[] parts = Words.of(v.trim());
        if (parts.length != 3) {
            return "Give the width, height and margin";
        }
        float w = Ask.number(parts[0], -1);
        float h = Ask.number(parts[1], -1);
        float m = Ask.number(parts[2], -1);
        if (w < 72 || h < 72 || m < 0 || m * 2 >= w || m * 2 >= h || w > 4000 || h > 4000) {
            return "Not a page: " + v;
        }
        PageSpec p = doc().page;
        PageSpec n = new PageSpec(w, h, m, m, m, m).withColumns(p.columns, p.columnGap)
                .withPageColor(p.pageColor).withBorder(p.borderWidth, p.borderColor)
                .withNumbering(p.numberFormat, p.numberStart)
                .withHeaderDistance(p.headerDistance, p.footerDistance)
                .withLineNumbers(p.lineNumbers).withVerticalAlign(p.verticalAlign);
        view.getModel().setDocument(doc().withPage(n));
        return null;
    }
}
