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

import com.codename1.ui.Button;
import com.codename1.ui.CN;
import com.codename1.ui.Container;
import com.codename1.ui.Dialog;
import com.codename1.ui.Label;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.layouts.FlowLayout;
import com.codename1.wordprocessing.Block;
import com.codename1.wordprocessing.Document;
import com.codename1.wordprocessing.DocumentModel;
import com.codename1.wordprocessing.DocumentView;
import com.codename1.wordprocessing.MarkupIssue;
import com.codename1.wordprocessing.MarkupProfile;
import com.codename1.wordprocessing.Paragraph;
import com.codename1.wordprocessing.TextPosition;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/// Saving a document as Markdown or AsciiDoc when it holds formatting the format cannot
/// write. Every such place is listed by kind; choosing one selects it on the page, which
/// stays live behind the window. "Simplify the document" removes exactly what the file
/// would lose, as one undoable step, so the page shows what will be saved before it is.
public final class MarkupExportWizard {
    private MarkupExportWizard() {
    }

    /// Checks the document and saves straight away when nothing would be lost.
    ///
    /// #### Parameters
    ///
    /// - `view`: the document's page
    ///
    /// - `format`: `Document.Format.MARKDOWN` or `Document.Format.ASCIIDOC`
    ///
    /// - `export`: writes the file; run once the person chooses to save
    public static void run(final DocumentView view, final Document.Format format, final Runnable export) {
        final MarkupProfile profile = MarkupProfile.forFormat(format);
        List<MarkupIssue> issues = profile.check(view.getModel().getDocument());
        if (issues.isEmpty()) {
            export.run();
            return;
        }
        final String name = format == Document.Format.MARKDOWN ? "Markdown"
                : format == Document.Format.TEX ? "LaTeX" : "AsciiDoc";
        final Dialog d = new Dialog(new BorderLayout());
        d.setDisposeWhenPointerOutOfBounds(false);
        Label title = new Label("Save as " + name, "DialogTitle");
        title.getAllStyles().setPaddingLeft(0);
        // wrapped: a phone's window cut the one-line sentence off mid-word
        com.codename1.components.SpanLabel intro = new com.codename1.components.SpanLabel(issues.size()
                + (issues.size() == 1 ? " place uses" : " places use")
                + " formatting " + name + " cannot hold. Pick one to see it on the page.");
        intro.setTextUIID("SecondaryLabel");
        Container list = new Container(BoxLayout.y());
        list.setScrollableY(true);
        Map<MarkupProfile.Feature, List<MarkupIssue>> byKind = new LinkedHashMap<MarkupProfile.Feature, List<MarkupIssue>>();
        for (MarkupIssue i : issues) {
            List<MarkupIssue> l = byKind.get(i.getFeature());
            if (l == null) {
                l = new ArrayList<MarkupIssue>();
                byKind.put(i.getFeature(), l);
            }
            l.add(i);
        }
        for (Map.Entry<MarkupProfile.Feature, List<MarkupIssue>> e : byKind.entrySet()) {
            List<MarkupIssue> l = e.getValue();
            list.add(new Label(e.getKey().label() + " (" + l.size() + ")", "SectionHeading"));
            for (final MarkupIssue i : l) {
                list.add(excerptCard(excerpt(view.getModel(), i), i.getMessage(), () -> show(view, i)));
            }
        }
        Button cancel = new Button("Cancel", "DialogButton");
        cancel.addActionListener(ev -> d.dispose());
        Button anyway = new Button("Save without them", "DialogButton");
        anyway.setTooltip("The page keeps its formatting; the file leaves out what " + name + " cannot hold");
        anyway.addActionListener(ev -> {
            d.dispose();
            export.run();
        });
        Button fix = new Button("Simplify the document", "RaisedButton");
        fix.setTooltip("Remove the formatting " + name + " cannot hold, as one step you can undo");
        fix.addActionListener(ev -> {
            simplify(view.getModel(), profile);
            d.dispose();
            export.run();
        });
        d.add(BorderLayout.NORTH, BoxLayout.encloseY(title, intro));
        d.add(BorderLayout.CENTER, list);
        d.add(BorderLayout.SOUTH, FlowLayout.encloseRight(cancel, anyway, fix));
        d.setBackCommand(new com.codename1.ui.Command("Close") {
            @Override
            public void actionPerformed(com.codename1.ui.events.ActionEvent ev) {
                d.dispose();
            }
        });
        list.setPreferredW(Math.min(CN.getDisplayWidth() * 9 / 10, CN.convertToPixels(130)));
        int room = CN.getDisplayHeight() * 6 / 10;
        if (list.getPreferredH() > room) {
            list.setPreferredH(room);
        }
        d.showPacked(BorderLayout.CENTER, false);
    }

    // A card showing the passage an issue is in. The passage wraps: as a one-line button it
    // was cut off mid-word on a phone, where the list is narrower than most excerpts.
    private static Container excerptCard(String text, String tooltip, final Runnable open) {
        com.codename1.components.SpanLabel quote = new com.codename1.components.SpanLabel(text);
        quote.setUIID("Container");
        quote.setTextUIID("CardMeta");
        Button lead = new Button();
        lead.setUIID("Container");
        lead.setAccessibilityText(text);
        lead.setTooltip(tooltip);
        lead.addActionListener(ev -> open.run());
        Container card = new Container(new BorderLayout(), "ChoiceCard");
        card.add(BorderLayout.CENTER, quote);
        card.add(BorderLayout.SOUTH, lead);
        card.setLeadComponent(lead);
        return card;
    }

    /// The words an issue covers, or the start of its block, as the row's label.
    static String excerpt(DocumentModel model, MarkupIssue i) {
        Block b = block(model, i.getBlockId());
        if (!(b instanceof Paragraph)) {
            return b == null ? i.getMessage() : "A table or picture";
        }
        String text = ((Paragraph) b).text.plainText();
        int s = i.getStart() >= 0 ? Math.min(i.getStart(), text.length()) : 0;
        int e = i.getEnd() >= 0 ? Math.min(i.getEnd(), text.length()) : text.length();
        String t = text.substring(s, e).trim();
        if (t.length() == 0) {
            t = text.trim();
        }
        if (t.length() > 70) {
            t = t.substring(0, 67) + "...";
        }
        return t.length() == 0 ? "(an empty paragraph)" : "\"" + t + "\"";
    }

    private static Block block(DocumentModel model, String id) {
        for (Block b : model.getDocument().blocks) {
            if (b.id().equals(id)) {
                return b;
            }
        }
        return null;
    }

    /// Selects what an issue covers, scrolling it into view.
    static void show(DocumentView view, MarkupIssue i) {
        Block b = block(view.getModel(), i.getBlockId());
        if (!(b instanceof Paragraph)) {
            return;
        }
        int len = ((Paragraph) b).text.length();
        int s = i.getStart() >= 0 ? Math.min(i.getStart(), len) : 0;
        int e = i.getEnd() >= 0 ? Math.min(i.getEnd(), len) : len;
        view.setSelection(new TextPosition(b.id(), s), new TextPosition(b.id(), e));
    }

    /// Brings every block to what the format can write, as one undoable step.
    static void simplify(DocumentModel model, MarkupProfile profile) {
        List<Block> blocks = model.getDocument().blocks;
        model.beginGroup();
        try {
            for (int i = 0; i < blocks.size(); i++) {
                Block b = blocks.get(i);
                Block c = profile.conform(b);
                if (!c.equals(b)) {
                    model.setBlock(i, c);
                }
            }
        } finally {
            model.endGroup();
        }
    }
}
