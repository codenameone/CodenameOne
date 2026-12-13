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
import com.codename1.wordprocessing.DocumentLayout;
import com.codename1.wordprocessing.DocumentModel;
import com.codename1.wordprocessing.DocumentView;
import com.codename1.wordprocessing.HeaderFooters;
import com.codename1.wordprocessing.PageSpec;
import com.codename1.wordprocessing.Paragraph;
import com.codename1.wordprocessing.SectionBreak;
import com.codename1.wordprocessing.TextPosition;
import com.codenameone.office.commands.Ask;
import com.codenameone.office.commands.CommandSet;
import com.codenameone.office.commands.OfficeCommand;
import java.util.ArrayList;
import java.util.Collections;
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
        set.add(new OfficeCommand("hf.previous", "Insert", HF, "Previous section's header", (char) 0,
                a -> step(false)).enabledWhen(() -> sectionStart(false) != null, "This is the first section")
                .hide());
        set.add(new OfficeCommand("hf.next", "Insert", HF, "Next section's header", (char) 0,
                a -> step(true)).enabledWhen(() -> sectionStart(true) != null, "This is the last section")
                .hide());

        set.add(new OfficeCommand("section.insert", "Insert", SECTIONS, "Insert section", (char) 0,
                a -> {
                    String v = Ask.value("Insert section", NAME_HINT, "Section " + (names().size() + 1));
                    if (v != null) {
                        insertSection(v);
                    }
                }).arg(NAME_HINT, this::insertSection));
        set.add(new OfficeCommand("section.goTo", "Insert", SECTIONS, "Go to section", (char) 0,
                a -> {
                    String v = Ask.value("Go to section", listHint(), "");
                    if (v != null) {
                        goTo(v);
                    }
                }).arg(LIST_HINT, this::goTo).enabledWhen(() -> !names().isEmpty(), "The document has no named sections"));
        set.add(new OfficeCommand("section.rename", "Insert", SECTIONS, "Rename section", (char) 0,
                a -> {
                    SectionBreak br = current();
                    String v = Ask.value("Rename section", NAME_HINT, br == null || br.getName() == null ? "" : br.getName());
                    if (v != null) {
                        rename(v);
                    }
                }).arg(NAME_HINT, this::rename).enabledWhen(() -> current() != null, IN_SECTION).hide());
        set.add(new OfficeCommand("section.remove", "Insert", SECTIONS, "Remove section", (char) 0,
                a -> removeSection()).enabledWhen(() -> current() != null, IN_SECTION).hide());
        set.add(new OfficeCommand("section.protect", "Insert", SECTIONS, "Protect section", (char) 0,
                a -> flags(true)).on(() -> current() != null && current().isProtected())
                .enabledWhen(() -> current() != null, IN_SECTION).hide());
        set.add(new OfficeCommand("section.hide", "Insert", SECTIONS, "Hide section", (char) 0,
                a -> flags(false)).on(() -> current() != null && current().isHidden())
                .enabledWhen(() -> current() != null, IN_SECTION).hide());
    }

    private static final String SECTIONS = "Sections";
    private static final String NAME_HINT = "the section's name";
    private static final String LIST_HINT = "the name of the section to go to";
    private static final String IN_SECTION = "The caret is not in a section";

    /// The names of the document's named sections, in order.
    List<String> names() {
        List<String> out = new ArrayList<String>();
        for (Block b : doc().blocks) {
            if (b instanceof SectionBreak && ((SectionBreak) b).getName() != null) {
                out.add(((SectionBreak) b).getName());
            }
        }
        return out;
    }

    private String listHint() {
        StringBuilder b = new StringBuilder("one of: ");
        List<String> n = names();
        for (int i = 0; i < n.size(); i++) {
            b.append(i == 0 ? "" : ", ").append(n.get(i));
        }
        return b.toString();
    }

    /// The continuous break that opened the caret's section, or null outside one.
    SectionBreak current() {
        int at = sectionBreak();
        Block b = at < 0 ? null : doc().blocks.get(at);
        return b instanceof SectionBreak && !((SectionBreak) b).newPage ? (SectionBreak) b : null;
    }

    private int caretBlock() {
        TextPosition c = view.getCaret();
        List<Block> blocks = doc().blocks;
        for (int i = 0; c != null && i < blocks.size(); i++) {
            if (blocks.get(i).id().equals(c.paragraphId)) {
                return i;
            }
        }
        return -1;
    }

    /// Puts the caret's paragraph in a new named section of its own, continuing on the page.
    String insertSection(String name) {
        String n = name == null ? "" : name.trim();
        if (n.length() == 0) {
            return "Give the section a name";
        }
        if (names().contains(n)) {
            return "A section named " + n + " already exists";
        }
        int at = caretBlock();
        if (at < 0) {
            return "Place the caret in a body paragraph";
        }
        DocumentModel m = view.getModel();
        PageSpec page = pageAt(at);
        m.beginGroup();
        try {
            m.insertBlock(at + 1, new SectionBreak(m.newId('s'), page, false));
            m.insertBlock(at, new SectionBreak(m.newId('s'), page, false).withSection(n, false, false, null, null));
        } finally {
            m.endGroup();
        }
        return null;
    }

    private PageSpec pageAt(int at) {
        PageSpec page = doc().page;
        List<Block> blocks = doc().blocks;
        for (int i = 0; i < at; i++) {
            if (blocks.get(i) instanceof SectionBreak) {
                page = ((SectionBreak) blocks.get(i)).page;
            }
        }
        return page;
    }

    /// Moves the caret to the start of the named section.
    String goTo(String name) {
        List<Block> blocks = doc().blocks;
        for (int i = 0; i < blocks.size(); i++) {
            Block b = blocks.get(i);
            if (b instanceof SectionBreak && name != null && name.trim().equals(((SectionBreak) b).getName())) {
                for (int j = i + 1; j < blocks.size() && !(blocks.get(j) instanceof SectionBreak); j++) {
                    if (blocks.get(j) instanceof Paragraph) {
                        view.setCaret(new TextPosition(blocks.get(j).id(), 0));
                        return null;
                    }
                }
                return "The section " + name + " is empty";
            }
        }
        return "No section is named " + name;
    }

    String rename(String name) {
        SectionBreak br = current();
        if (br == null) {
            return IN_SECTION;
        }
        String n = name == null ? "" : name.trim();
        if (n.length() > 0 && !n.equals(br.getName()) && names().contains(n)) {
            return "A section named " + n + " already exists";
        }
        view.getModel().setBlock(sectionBreak(), br.withSection(n.length() == 0 ? null : n,
                br.isProtected(), br.isHidden(), br.getProtectionKey(), br.getProtectionAlgorithm()));
        return null;
    }

    /// Ends the caret's section: its text joins the section before it.
    void removeSection() {
        if (current() != null) {
            view.getModel().removeBlock(sectionBreak());
        }
    }

    /// Toggles protection (`protect`) or hiding of the caret's section. Lifting protection
    /// drops its password hash: the editor has no password prompt to check it against.
    void flags(boolean protect) {
        SectionBreak br = current();
        if (br == null) {
            return;
        }
        boolean p = protect ? !br.isProtected() : br.isProtected();
        boolean h = protect ? br.isHidden() : !br.isHidden();
        view.getModel().setBlock(sectionBreak(), br.withSection(br.getName(), p, h,
                p ? br.getProtectionKey() : null, p ? br.getProtectionAlgorithm() : null));
    }

    /// The page index the caret is on, 0 when it is not laid out.
    int caretPage() {
        DocumentLayout l = view.getLayout();
        TextPosition c = view.getCaret();
        float[] r = l == null || c == null ? null : l.caretRect(c);
        return r == null ? 0 : (int) r[0];
    }

    /// The index of the section break whose own set the caret's section shows, or -1 for the
    /// document's set: a linked section shows the nearest earlier set.
    int ownerBreak() {
        List<Block> blocks = doc().blocks;
        for (int i = sectionBreak(); i >= 0; i--) {
            Block b = blocks.get(i);
            if (b instanceof SectionBreak && ((SectionBreak) b).headers != null) {
                return i;
            }
        }
        return -1;
    }

    private HeaderFooters setAt(int br) {
        if (br >= 0) {
            Block b = doc().blocks.get(br);
            if (b instanceof SectionBreak && ((SectionBreak) b).headers != null) {
                return ((SectionBreak) b).headers;
            }
        }
        return doc().headerFooters();
    }

    /// Whether editing goes to the even pages' blocks: the set has them and the caret is on an
    /// even page (page index 1 is page 2).
    private boolean even(HeaderFooters s) {
        return s.hasEven() && (caretPage() & 1) == 1;
    }

    /// The header (or footer) of the page and section the caret is on.
    List<Block> current(boolean top) {
        HeaderFooters s = setAt(ownerBreak());
        boolean e = even(s);
        List<Block> v = top ? (e ? s.evenHeader : s.header) : (e ? s.evenFooter : s.footer);
        return v == null ? Collections.<Block>emptyList() : v;
    }

    /// Replaces the header (or footer) of the page and section the caret is on, leaving every
    /// other set alone.
    void write(boolean top, List<Block> blocks) {
        int br = ownerBreak();
        HeaderFooters s = setAt(br);
        boolean e = even(s);
        List<Block> v = blocks == null ? new ArrayList<Block>() : blocks;
        HeaderFooters n = new HeaderFooters(top && !e ? v : s.header, !top && !e ? v : s.footer,
                s.firstHeader, s.firstFooter, top && e ? v : s.evenHeader, !top && e ? v : s.evenFooter);
        Block b = br < 0 ? null : doc().blocks.get(br);
        if (b instanceof SectionBreak) {
            view.getModel().setBlock(br, ((SectionBreak) b).withHeaders(n));
        } else {
            view.getModel().setDocument(doc().withHeaderFooters(n));
        }
    }

    /// Runs an interactive header edit; in a section linked to the previous one it first offers
    /// to unlink, as Word does, or to edit the shared set.
    void edit(boolean top, Runnable then) {
        if (!linked()) {
            then.run();
            return;
        }
        String what = top ? "header" : "footer";
        Runnable unlink = () -> {
            toggleLink();
            then.run();
        };
        String[] labels = {"Edit the shared " + what, "Unlink this section, then edit its " + what};
        Ask.choose(view, "Linked to previous", labels, -1, new Runnable[] {then, unlink});
    }

    /// The first position of the next (or previous) section, or null when there is none.
    TextPosition sectionStart(boolean forward) {
        List<Block> blocks = doc().blocks;
        int at = sectionBreak();
        int from;
        if (forward) {
            from = -1;
            for (int i = at + 1; i < blocks.size(); i++) {
                if (blocks.get(i) instanceof SectionBreak) {
                    from = i;
                    break;
                }
            }
            if (from < 0) {
                return null;
            }
        } else {
            if (at < 0) {
                return null;
            }
            from = -1;
            for (int i = at - 1; i >= 0; i--) {
                if (blocks.get(i) instanceof SectionBreak) {
                    from = i;
                    break;
                }
            }
        }
        for (int i = from + 1; i < blocks.size(); i++) {
            Block b = blocks.get(i);
            if (b instanceof SectionBreak) {
                return null;
            }
            if (b instanceof Paragraph) {
                return new TextPosition(b.id(), 0);
            }
        }
        return null;
    }

    /// Moves to the next (or previous) section, so the header commands then edit its set.
    void step(boolean forward) {
        TextPosition p = sectionStart(forward);
        if (p != null) {
            view.setCaret(p);
            view.revealCaret();
        }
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
