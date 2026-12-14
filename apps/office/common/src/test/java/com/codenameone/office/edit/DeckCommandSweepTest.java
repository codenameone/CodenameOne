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

import com.codename1.presentation.PresentationModel;
import com.codename1.presentation.SlideView;
import com.codename1.testing.junit.CodenameOneTest;
import com.codename1.ui.Form;
import com.codename1.ui.layouts.BorderLayout;
import com.codenameone.office.commands.Ask;
import com.codenameone.office.commands.CommandSet;
import com.codenameone.office.commands.OfficeCommand;
import com.codenameone.office.model.PartKind;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/// Runs every deck command against the middle of three slides with a selected, filled shape on
/// top of another, and fails on one that throws, or that changes nothing and says nothing.
@CodenameOneTest
public class DeckCommandSweepTest {
    /// The shows, which take over the screen until a person leaves them.
    private static final Set<String> SKIPPED = new HashSet<String>(Arrays.asList(
            // print to the machine's real printer on the JavaSE port: a test never prints
            "file.print", "file.printMarkup",
            "slide.present", "slide.presentFromStart",
            // fills the app's own clipboard and nothing a person sees; edit.paste is swept after it
            "edit.copy",
            // open the platform file picker; SheetDeckCommandsTest drives their file arguments
            "insert.image", "insert.video"));

    private final List<String> told = new ArrayList<String>();
    private static final List<Object> INSERTED = new ArrayList<Object>();

    @AfterEach
    public void reset() {
        Ask.setAnswers(null);
    }

    private static final class Fixture {
        PartEditors.DeckEditor ed;
        CommandSet set;
        PresentationModel model;
        SlideView view;
        String below;
        String top;
    }

    private static Fixture fixture(Form f) throws Exception {
        Fixture x = new Fixture();
        x.ed = (PartEditors.DeckEditor) PartEditors.open(PartKind.DECK, PartKind.DECK.empty());
        ToolStrips s = new ToolStrips(x.ed);
        s.build(x.ed::undo, x.ed::redo, INSERTED::add);
        x.set = s.getCommands();
        x.model = x.ed.getModel();
        x.view = x.ed.getView();
        f.removeAll();
        f.add(BorderLayout.CENTER, x.ed.getComponent());
        f.revalidate();
        while (x.model.getSlideCount() < 3) {
            x.set.run("slide.new", null);
        }
        x.view.setSlideIndex(1);
        x.set.run("insert.rect", null);
        x.below = x.view.getSelection();
        x.set.run("insert.rect", null);
        x.top = x.view.getSelection();
        x.set.run("shape.fill", "Green");
        // the slide on a layout, so the layout commands have one to act on
        x.set.run("layout.newFromSlide", "Sweep");
        java.util.List<com.codename1.wordprocessing.Block> text = new java.util.ArrayList<com.codename1.wordprocessing.Block>();
        text.add(new com.codename1.wordprocessing.Paragraph("p", com.codename1.wordprocessing.RichText.of("Hello")));
        x.model.setText(1, x.top, text);
        return x;
    }

    /// What a command needs first so that running it can show.
    private static void prepare(Fixture x, String id) {
        if ("view.zoom100".equals(id) || "view.zoom".equals(id)) {
            // Actual Size and the menu's Fit return a zoomed slide to its whole-slide size
            x.view.setZoom(2f);
        }
        if ("slide.master".equals(id)) {
            // a slide that looks unlike the rest, for the master to spread
            int at = x.view.getSlideIndex();
            x.model.setSlide(at, x.model.getPresentation().slides.get(at)
                    .withBackground(com.codename1.presentation.Fill.solid(0x335577)));
        }
        if ("shape.crop".equals(id)) {
            try {
                com.codename1.ui.Image img = com.codename1.ui.Image.createImage(8, 6, 0xff2f6bff);
                java.io.OutputStream o = com.codename1.io.Storage.getInstance().createOutputStream("sweep-crop.png");
                com.codename1.ui.util.ImageIO.getImageIO().save(img, o, com.codename1.ui.util.ImageIO.FORMAT_PNG, 1);
                o.close();
            } catch (java.io.IOException e) {
                throw new IllegalStateException(e);
            }
            x.set.run("insert.image", "sweep-crop.png");
        }
        if ("edit.repeat".equals(id)) {
            x.set.run("shape.rotate", null);
        }
        if ("edit.redo".equals(id)) {
            x.set.run("shape.rotate", null);
            x.ed.undo();
        } else if ("edit.paste".equals(id)) {
            x.set.run("edit.copy", null);
        } else if ("arrange.forward".equals(id) || "arrange.front".equals(id)) {
            x.view.setSelection(x.below);
        } else if ("arrange.distribute".equals(id)) {
            x.set.run("insert.rect", null);
            String third = x.view.getSelection();
            com.codename1.presentation.SlideElement e = x.model.getSlide(1).find(third);
            x.model.setBounds(1, third, e.x + 200, e.y + 150, e.width, e.height);
            x.view.setSelectedIds(Arrays.asList(x.below, x.top, third));
        } else if ("arrange.group".equals(id)) {
            x.view.setSelectedIds(Arrays.asList(x.below, x.top));
        } else if ("arrange.ungroup".equals(id)) {
            x.view.setSelectedIds(Arrays.asList(x.below, x.top));
            x.set.run("arrange.group", null);
        } else if ("format.alignLeft".equals(id)) {
            x.set.run("format.alignCenter", null);
        } else if (id.startsWith("chart.")) {
            // a chart for the chart commands to act on; inserting one selects it
            x.set.run("insert.chart", "Column");
            if ("chart.secondaryAxis".equals(id)) {
                // the one kind with a second value axis
                x.set.run("chart.type", "Combo");
            }
        } else if (id.startsWith("comment.")) {
            x.set.run("insert.comment", "Sweep note");
        } else if ("animate.remove".equals(id)) {
            x.set.run("animate.add", "fade");
        } else if ("animate.order".equals(id)) {
            x.view.setSelection(x.below);
            x.set.run("animate.add", "fade");
            x.view.setSelection(x.top);
            x.set.run("animate.add", "fade");
        }
    }

    // everything a command can change that a person would see
    // (slides compare by value: equal slides have equal elements, notes, builds and settings)
    private static List<Object> fingerprint(Fixture x) {
        List<Object> l = new ArrayList<Object>(x.model.getPresentation().slides);
        l.add((com.codenameone.office.ui.FindBar.current() == null ? "-" : "find"));
        l.add(x.view.getSlideIndex());
        l.add(String.valueOf(x.view.getSelection()));
        l.add(x.view.getSelectedIds());
        l.add(x.view.getTextEditor() != null);
        l.add(x.view.getNotesView().isVisible());
        // which inspector pane is open (Format, Animate, Document)
        for (String pane : new String[] {"view.format", "view.animate", "view.document"}) {
            l.add(x.set.get(pane) != null && x.set.get(pane).isOn());
        }
        // the comments pane, docked or not
        l.add(com.codenameone.office.ui.CommentsPane.current(x.ed.getComponent().getComponentForm()) != null);
        // the layouts, and the layout editing mode with the layout it shows
        DeckLayoutMode mode = DeckLayoutMode.current(x.view);
        l.add(mode == null ? "-" : String.valueOf(mode.selected()));
        l.add(x.model.getPresentation().getLayouts());
        l.add(x.view.getZoom() + "|" + x.view.getGrid() + "|" + x.view.isGuides() + "|" + x.view.isSorterShown());
        return l;
    }

    @Test
    public void everyCommandDoesSomething() throws Throwable {
        DocCommandsTest.onEdt(this::sweep);
    }

    private void sweep() throws Exception {
        Ask.setAnswers(new Ask.Answers() {
            @Override
            public String value(String title) {
                return "2";
            }

            @Override
            public int choice(String title, String[] labels) {
                return labels.length - 1;
            }

            @Override
            public void told(String title, String text) {
                told.add(title + ": " + text);
            }
        });
        Form f = new Form("deck", new BorderLayout());
        f.show();
        List<String> ids = new ArrayList<String>();
        for (OfficeCommand c : fixture(f).set.all()) {
            ids.add(c.getId());
        }
        List<String> dead = new ArrayList<String>();
        for (String id : ids) {
            if (SKIPPED.contains(id)) {
                continue;
            }
            // each deck opens with the inspector closed, not as the previous one left it
            com.codename1.io.Preferences.set("office.deck.inspector", "");
            Fixture x = fixture(f);
            prepare(x, id);
            OfficeCommand cmd = x.set.get(id);
            if (!cmd.isEnabled()) {
                dead.add(id + " is disabled on a selected, filled shape: " + cmd.getDisabledReason());
                continue;
            }
            System.out.println("sweep " + id);
if (com.codenameone.office.ui.FindBar.current() != null) {
                com.codenameone.office.ui.FindBar.current().close();
            }
            // nor with the comments pane a previous command docked on the shared form
            if (com.codenameone.office.ui.CommentsPane.current(f) != null) {
                com.codenameone.office.ui.CommentsPane.hide(f);
            }
            List<Object> before = fingerprint(x);
            told.clear();
            INSERTED.clear();
            String err;
            try {
                err = x.set.run(id, null);
            } catch (RuntimeException e) {
                dead.add(id + " threw " + e);
                continue;
            }
            if (before.equals(fingerprint(x)) && told.isEmpty() && INSERTED.isEmpty()) {
                dead.add(id + " did nothing" + (err == null ? "" : ": " + err));
            }
        }
        assertTrue(ids.size() > 30, "swept " + ids.size());
        System.out.println("swept " + ids.size() + " deck commands");
        if (!dead.isEmpty()) {
            fail(dead.size() + " commands:\n" + String.join("\n", dead));
        }
    }
}
