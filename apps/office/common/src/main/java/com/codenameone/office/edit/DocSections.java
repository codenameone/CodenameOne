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
import com.codename1.wordprocessing.Block;
import com.codename1.wordprocessing.Document;
import com.codename1.wordprocessing.DocumentView;
import com.codename1.wordprocessing.HeaderFooters;
import com.codename1.wordprocessing.SectionBreak;
import com.codename1.wordprocessing.TextPosition;
import com.codenameone.office.commands.Ask;
import com.codenameone.office.commands.CommandSet;
import com.codenameone.office.commands.OfficeCommand;
import java.util.List;

/// Section headers and footers: different odd and even pages, linking the caret's section to
/// the one before it, and the page watermark.
final class DocSections {
    private static final String HF = "Header and footer";
    private static final String WATERMARK_HINT = "the watermark's text, or none";

    private final DocumentView view;

    DocSections(DocumentView view) {
        this.view = view;
    }

    void register(CommandSet set) {
        set.add(new OfficeCommand("layout.differentOddEven", "Insert", HF, "Different odd and even pages",
                (char) 0, a -> toggleOddEven()).on(this::oddEven).hide());
        set.add(new OfficeCommand("layout.linkToPrevious", "Insert", HF, "Link to previous",
                (char) 0, a -> toggleLink()).on(this::linked)
                .enabledWhen(() -> sectionBreak() >= 0, "The first section has no previous one").hide());
        set.add(new OfficeCommand("design.watermark", "Design", "Page background", "Watermark",
                FontImage.MATERIAL_BRANDING_WATERMARK, a -> {
                    String cur = doc().watermark;
                    String v = Ask.value("Watermark", WATERMARK_HINT, cur.length() == 0 ? "none" : cur);
                    if (v != null) {
                        watermark(v);
                    }
                }).arg(WATERMARK_HINT, this::watermark));
    }

    private Document doc() {
        return view.getModel().getDocument();
    }

    boolean oddEven() {
        return doc().evenHeader != null || doc().evenFooter != null;
    }

    void toggleOddEven() {
        Document d = doc();
        if (oddEven()) {
            view.getModel().setDocument(d.withEvenHeaders(null, null));
        } else {
            // even pages start as a copy of the odd ones, ready to be edited apart
            view.getModel().setDocument(d.withEvenHeaders(d.header, d.footer));
        }
    }

    /// The index of the section break that starts the caret's section, or -1 in the first.
    int sectionBreak() {
        TextPosition c = view.getCaret();
        List<Block> blocks = doc().blocks;
        int at = -1;
        for (int i = 0; i < blocks.size(); i++) {
            Block b = blocks.get(i);
            if (b instanceof SectionBreak) {
                at = i;
            } else if (c != null && b.id().equals(c.paragraphId)) {
                return at;
            }
        }
        return at;
    }

    boolean linked() {
        int at = sectionBreak();
        Block b = at < 0 ? null : doc().blocks.get(at);
        return b instanceof SectionBreak && ((SectionBreak) b).headers == null;
    }

    void toggleLink() {
        int at = sectionBreak();
        if (at < 0) {
            return;
        }
        Block b = doc().blocks.get(at);
        if (!(b instanceof SectionBreak)) {
            return;
        }
        SectionBreak br = (SectionBreak) b;
        if (br.headers != null) {
            view.getModel().setBlock(at, br.withHeaders(null));
            return;
        }
        // unlinking starts from what the section showed while linked
        HeaderFooters shown = doc().headerFooters();
        List<Block> blocks = doc().blocks;
        for (int i = 0; i < at; i++) {
            Block x = blocks.get(i);
            if (x instanceof SectionBreak && ((SectionBreak) x).headers != null) {
                shown = ((SectionBreak) x).headers;
            }
        }
        view.getModel().setBlock(at, br.withHeaders(shown));
    }

    String watermark(String v) {
        if (v == null) {
            return "Give the watermark's text";
        }
        String t = v.trim();
        view.getModel().setDocument(doc().withWatermark("none".equals(t) ? "" : t));
        return null;
    }
}
