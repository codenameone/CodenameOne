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
import com.codename1.wordprocessing.DocumentOutline;
import com.codename1.wordprocessing.DocumentView;
import com.codename1.wordprocessing.Paragraph;
import com.codename1.wordprocessing.TextPosition;
import com.codenameone.office.commands.Ask;
import com.codenameone.office.commands.CommandSet;
import com.codenameone.office.commands.OfficeCommand;
import java.util.ArrayList;
import java.util.List;

/// The Outline view and its Outlining tab: levels set by promoting and demoting, sections moved
/// up and down, headings collapsed and expanded, and the levels shown. The levels are the
/// document's own (heading styles, or an explicit outline level), so they edit the model and
/// undo like any edit; what is shown is the view's alone.
final class DocOutline {
    static final String TAB = "Outlining";
    private static final String TOOLS = "Outline tools";
    private static final String CLOSE = "Close";

    private final DocumentView view;

    DocOutline(DocumentView view) {
        this.view = view;
    }

    private DocumentOutline outline() {
        DocumentOutline o = view.getOutline();
        return o == null ? new DocumentOutline() : o;
    }

    private Paragraph caret() {
        return view.getParagraphAtCaret();
    }

    void register(CommandSet set) {
        set.add(new OfficeCommand("view.outline", "View", "Views", "Outline", FontImage.MATERIAL_VIEW_HEADLINE,
                a -> view.setOutline(view.getOutline() == null ? new DocumentOutline() : null))
                .on(() -> view.getOutline() != null).keywords("outlining headings structure"));
        set.contextual(TAB, () -> view.getOutline() != null);
        level(set, "outline.promoteToHeading1", "Promote to Heading 1", FontImage.MATERIAL_KEYBOARD_DOUBLE_ARROW_LEFT, 1);
        set.add(new OfficeCommand("outline.promote", TAB, TOOLS, "Promote", FontImage.MATERIAL_ARROW_BACK,
                a -> shift(view, -1)));
        set.add(new OfficeCommand("outline.level", TAB, TOOLS, "Outline level", FontImage.MATERIAL_FORMAT_LIST_NUMBERED,
                a -> {
                    String[] labels = new String[10];
                    Runnable[] acts = new Runnable[10];
                    for (int i = 0; i < 10; i++) {
                        final int l = i < 9 ? i + 1 : 0;
                        labels[i] = l == 0 ? "Body text" : "Level " + l;
                        acts[i] = () -> setLevel(view, l);
                    }
                    Paragraph p = caret();
                    int cur = p == null ? -1 : p.outline() == 0 ? 9 : p.outline() - 1;
                    Ask.choose(a, "Outline level", labels, cur, acts);
                }).arg("1 to 9, or body", v -> {
                    String s = v.trim();
                    int l = "body".equals(s) ? 0 : (int) Ask.number(s, -1);
                    if (l < 0 || l > 9) {
                        return "Not an outline level: " + v;
                    }
                    setLevel(view, l);
                    return null;
                }));
        set.add(new OfficeCommand("outline.demote", TAB, TOOLS, "Demote", FontImage.MATERIAL_ARROW_FORWARD,
                a -> shift(view, 1)));
        level(set, "outline.demoteToBody", "Demote to body text", FontImage.MATERIAL_SHORT_TEXT, 0);
        set.add(new OfficeCommand("outline.moveUp", TAB, TOOLS, "Move up", FontImage.MATERIAL_ARROW_UPWARD,
                a -> tell(move(false))));
        set.add(new OfficeCommand("outline.moveDown", TAB, TOOLS, "Move down", FontImage.MATERIAL_ARROW_DOWNWARD,
                a -> tell(move(true))));
        set.add(new OfficeCommand("outline.expand", TAB, TOOLS, "Expand", FontImage.MATERIAL_UNFOLD_MORE,
                a -> collapse(false)).enabledWhen(this::onHeading, "Put the caret in a heading"));
        set.add(new OfficeCommand("outline.collapse", TAB, TOOLS, "Collapse", FontImage.MATERIAL_UNFOLD_LESS,
                a -> collapse(true)).on(() -> {
                    Paragraph p = caret();
                    return p != null && view.getOutline() != null && view.getOutline().isCollapsed(p.id);
                }).enabledWhen(this::onHeading, "Put the caret in a heading"));
        set.add(new OfficeCommand("outline.showLevel", TAB, TOOLS, "Show level", FontImage.MATERIAL_FILTER_LIST, a -> {
            String[] labels = new String[10];
            Runnable[] acts = new Runnable[10];
            for (int i = 0; i < 10; i++) {
                final int l = i < 9 ? i + 1 : 0;
                labels[i] = l == 0 ? "All levels" : "Level " + l;
                acts[i] = () -> view.setOutline(outline().withShowLevel(l));
            }
            int cur = view.getOutline() == null ? -1 : view.getOutline().getShowLevel() == 0 ? 9
                    : view.getOutline().getShowLevel() - 1;
            Ask.choose(a, "Show level", labels, cur, acts);
        }).on(() -> view.getOutline() != null && view.getOutline().getShowLevel() > 0)
                .arg("1 to 9, or all", v -> {
                    String s = v.trim();
                    int l = "all".equals(s) ? 0 : (int) Ask.number(s, -1);
                    if (l < 0 || l > 9) {
                        return "Not a level: " + v;
                    }
                    view.setOutline(outline().withShowLevel(l));
                    return null;
                }));
        set.add(new OfficeCommand("outline.showFormatting", TAB, TOOLS, "Show text formatting",
                FontImage.MATERIAL_TEXT_FORMAT, a -> {
                    DocumentOutline o = outline();
                    view.setOutline(o.withShowFormatting(view.getOutline() == null || !o.isShowFormatting()));
                }).on(() -> view.getOutline() != null && view.getOutline().isShowFormatting()));
        set.add(new OfficeCommand("outline.firstLineOnly", TAB, TOOLS, "Show first line only",
                FontImage.MATERIAL_SUBJECT, a -> view.setOutline(outline().withFirstLineOnly(
                        view.getOutline() == null || !view.getOutline().isFirstLineOnly())))
                .on(() -> view.getOutline() != null && view.getOutline().isFirstLineOnly()));
        set.add(new OfficeCommand("outline.close", TAB, CLOSE, "Close outline view", FontImage.MATERIAL_CLOSE,
                a -> view.setOutline(null)).enabledWhen(() -> view.getOutline() != null, "Outline view is not open"));
    }

    private void level(CommandSet set, String id, String label, char icon, final int l) {
        set.add(new OfficeCommand(id, TAB, TOOLS, label, icon, a -> setLevel(view, l)));
    }

    private boolean onHeading() {
        Paragraph p = caret();
        return p != null && p.outline() > 0;
    }

    private static void tell(String err) {
        if (err != null) {
            Ask.tell("Outline", err);
        }
    }

    /// A paragraph at an outline level: levels 1 to 6 are the heading styles, 7 to 9 an explicit
    /// level on the paragraph, and 0 body text.
    static Paragraph atLevel(Paragraph p, int level) {
        if (level >= 1 && level <= 6) {
            return p.withStyle("Heading" + level).withOutlineLevel(0);
        }
        Paragraph q = p.isHeading() ? p.withStyle("Normal") : p;
        return q.withOutlineLevel(level);
    }

    static void setLevel(DocumentView view, final int level) {
        view.formatParagraphs(p -> atLevel(p, level));
    }

    /// Promotes (`dir` -1) or demotes (+1) the selected paragraphs one level. Body text promotes
    /// to the level of the heading before it; demoting the deepest level changes nothing.
    static void shift(DocumentView view, final int dir) {
        Paragraph at = view.getParagraphAtCaret();
        int previous = 1;
        if (at != null) {
            for (Paragraph p : DocWalk.paragraphs(view.getModel().getDocument())) {
                if (p.id.equals(at.id)) {
                    break;
                }
                if (p.outline() > 0) {
                    previous = p.outline();
                }
            }
        }
        final int body = previous;
        view.formatParagraphs(p -> {
            int l = p.outline();
            if (l == 0) {
                return dir < 0 ? atLevel(p, body) : p;
            }
            return atLevel(p, Math.max(1, Math.min(9, l + dir)));
        });
    }

    private void collapse(boolean value) {
        Paragraph p = caret();
        if (p == null || p.outline() == 0) {
            return;
        }
        view.setOutline(outline().withCollapsed(p.id, value));
    }

    // the top-level blocks the outline shows, by index
    private List<Integer> shown(Document doc) {
        List<Integer> out = new ArrayList<Integer>();
        Document s = view.getOutline() == null ? doc : view.getOutline().apply(doc);
        for (int i = 0; i < doc.size(); i++) {
            if (s.indexOf(doc.get(i).id()) >= 0) {
                out.add(Integer.valueOf(i));
            }
        }
        return out;
    }

    // the blocks that move with the block at i: a collapsed heading takes its section along
    private int unitEnd(Document doc, int i) {
        Block b = doc.get(i);
        if (view.getOutline() != null && b instanceof Paragraph && view.getOutline().isCollapsed(b.id())) {
            return DocumentOutline.sectionEnd(doc, i);
        }
        return i + 1;
    }

    /// Moves the caret's paragraph, with what it heads when collapsed, past the shown block
    /// before or after it.
    String move(boolean down) {
        DocumentModel m = view.getModel();
        Document doc = m.getDocument();
        TextPosition caret = view.getCaret();
        int i = caret == null ? -1 : doc.indexOf(caret.paragraphId);
        if (i < 0) {
            return "Put the caret in a paragraph outside a table";
        }
        int end = unitEnd(doc, i);
        List<Integer> shown = shown(doc);
        int to = -1;
        if (down) {
            for (Integer k : shown) {
                if (k.intValue() >= end) {
                    to = unitEnd(doc, k.intValue());
                    break;
                }
            }
            if (to < 0) {
                return "It is already last";
            }
            to -= end - i;
        } else {
            for (Integer k : shown) {
                if (k.intValue() < i) {
                    to = k.intValue();
                }
            }
            if (to < 0) {
                return "It is already first";
            }
        }
        List<Block> unit = new ArrayList<Block>();
        for (int k = i; k < end; k++) {
            unit.add(doc.get(k));
        }
        m.beginGroup();
        try {
            for (int k = end - 1; k >= i; k--) {
                m.removeBlock(k);
            }
            for (int k = 0; k < unit.size(); k++) {
                m.insertBlock(to + k, unit.get(k));
            }
        } finally {
            m.endGroup();
        }
        view.setCaret(caret);
        return null;
    }
}
