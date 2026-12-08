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
import com.codename1.wordprocessing.DocumentView;
import com.codename1.wordprocessing.Paragraph;
import com.codename1.wordprocessing.Picture;
import com.codename1.wordprocessing.RichText;
import com.codename1.wordprocessing.TextPosition;
import com.codenameone.office.commands.Ask;
import com.codenameone.office.commands.CommandSet;
import com.codenameone.office.commands.OfficeCommand;

/// Smaller word processor commands: document information and inspection, multi-step undo and
/// the horizontal line.
final class DocExtras {
    private static final String FILE = "File";
    private static final String INSERT = "Insert";
    private static final String HOME = "Home";
    private static final String INFO = "Info";

    private final DocumentView view;

    DocExtras(DocumentView view) {
        this.view = view;
    }

    void register(CommandSet set) {
        set.add(new OfficeCommand("file.stats", FILE, INFO, "Document statistics",
                FontImage.MATERIAL_INFO, a -> Ask.tell(INFO, info())));
        set.add(new OfficeCommand("file.inspect", FILE, INFO, "Inspect document",
                FontImage.MATERIAL_MANAGE_SEARCH, a -> Ask.tell("Inspect document", inspect())));
        set.add(new OfficeCommand("file.accessibility", FILE, INFO, "Check accessibility",
                FontImage.MATERIAL_ACCESSIBILITY, a -> Ask.tell("Accessibility", accessibility())));
        set.add(new OfficeCommand("file.compatibility", FILE, INFO, "Check compatibility",
                FontImage.MATERIAL_FACT_CHECK, a -> Ask.tell("Compatibility", compatibility())));
        set.add(new OfficeCommand("edit.undoTo", HOME, "Undo", "Undo several",
                FontImage.MATERIAL_UNDO, a -> {
                    String v = Ask.value("Undo several", "How many steps to undo", "2");
                    if (v != null) {
                        undoSteps(v);
                    }
                }).arg("the number of steps to undo", v -> undoSteps(v) ? null : "Give a positive number"));
        set.add(new OfficeCommand("insert.horizontalLine", INSERT, "Text", "Horizontal line",
                FontImage.MATERIAL_HORIZONTAL_RULE, a -> horizontalLine()));
    }

    private Document doc() {
        return view.getModel().getDocument();
    }

    private static boolean blank(String s) {
        return s == null || s.trim().length() == 0;
    }

    String info() {
        Document d = doc();
        int paragraphs = 0;
        int words = 0;
        int chars = 0;
        for (Block b : d.blocks) {
            if (b instanceof Paragraph) {
                paragraphs++;
                String t = ((Paragraph) b).plainText();
                chars += t.length();
                words += Words.of(t).length;
            }
        }
        return "Title: " + (blank(d.title) ? "(none)" : d.title)
                + "\nParagraphs: " + paragraphs + "\nWords: " + words + "\nCharacters: " + chars
                + "\nComments: " + d.comments.size() + "\nProtection: " + d.protection;
    }

    String inspect() {
        Document d = doc();
        StringBuilder sb = new StringBuilder();
        sb.append(d.comments.size()).append(" comment(s)\n");
        sb.append(d.trackChanges ? "Changes are tracked\n" : "Changes are not tracked\n");
        sb.append(d.header.isEmpty() && d.footer.isEmpty() ? "No headers or footers\n" : "Headers or footers present\n");
        sb.append(blank(d.title) ? "No title" : "Title: " + d.title);
        return sb.toString();
    }

    String accessibility() {
        int missing = 0;
        int headings = 0;
        for (Block b : doc().blocks) {
            if (b instanceof Picture) {
                if (blank(((Picture) b).description)) {
                    missing++;
                }
            } else if (b instanceof Paragraph) {
                String s = ((Paragraph) b).style;
                if (s != null && s.startsWith("Heading")) {
                    headings++;
                }
            }
        }
        StringBuilder sb = new StringBuilder();
        sb.append(missing == 0 ? "Every picture has alternative text" : missing + " picture(s) lack alternative text");
        sb.append(headings == 0 ? "\nNo headings: add them so readers can navigate" : "\n" + headings + " heading(s)");
        return sb.toString();
    }

    String compatibility() {
        Document d = doc();
        StringBuilder sb = new StringBuilder("Word (DOCX): every feature is kept");
        sb.append("\nOpenDocument (ODT): every feature is kept");
        if (!d.comments.isEmpty() || d.trackChanges) {
            sb.append("\nPlain text and Markdown: comments and tracked changes are lost");
        } else {
            sb.append("\nPlain text and Markdown: formatting is lost");
        }
        return sb.toString();
    }

    boolean undoSteps(String v) {
        int n;
        try {
            n = Integer.parseInt(v.trim());
        } catch (NumberFormatException e) {
            return false;
        }
        if (n < 1) {
            return false;
        }
        DocumentModel m = view.getModel();
        for (int i = 0; i < n && m.canUndo(); i++) {
            m.undo();
        }
        return true;
    }

    void horizontalLine() {
        DocumentModel m = view.getModel();
        int index = DocInserts.blockIndex(m, DocInserts.caret(view).paragraphId) + 1;
        m.insertBlock(index, new Paragraph(m.newId('p'), RichText.of(""))
                .withBorders(Paragraph.BORDER_BOTTOM, 0x808080, 1f));
        Paragraph after = new Paragraph(m.newId('p'), RichText.of(""));
        m.insertBlock(index + 1, after);
        view.setCaret(new TextPosition(after.id, 0));
    }
}
