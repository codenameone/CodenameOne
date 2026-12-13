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

import com.codename1.presentation.Fill;
import com.codename1.presentation.LineStyle;
import com.codename1.presentation.Presentation;
import com.codename1.presentation.PresentationModel;
import com.codename1.presentation.ShapeElement;
import com.codename1.presentation.Slide;
import com.codename1.presentation.SlideElement;
import com.codename1.testing.junit.CodenameOneTest;
import com.codename1.ui.Form;
import com.codename1.ui.layouts.BorderLayout;
import com.codenameone.office.commands.CommandSet;
import com.codenameone.office.model.PartKind;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// View > Edit Slide Layouts: edits stay in a staging copy the deck never holds, Done applies
/// them all as one undo step with the slides following, and Cancel changes nothing.
@CodenameOneTest
public class DeckLayoutModeTest {

    private static float titleY(Slide s) {
        for (SlideElement e : s.elements) {
            if (e instanceof ShapeElement && ShapeElement.TITLE.equals(((ShapeElement) e).placeholder)) {
                return e.y;
            }
        }
        return -1;
    }

    @Test
    public void layoutsAreEditedInStagingAndCommittedAsOneUndo() throws Throwable {
        DocCommandsTest.onEdt(() -> {
            PartEditors.DeckEditor ed = (PartEditors.DeckEditor) PartEditors.open(PartKind.DECK,
                    PartKind.DECK.empty());
            ToolStrips strips = new ToolStrips(ed);
            strips.build(ed::undo, ed::redo, o -> { });
            CommandSet set = strips.getCommands();
            PresentationModel model = ed.getModel();
            Form f = new Form("deck", new BorderLayout());
            f.add(BorderLayout.CENTER, ed.getComponent());
            f.show();
            while (model.getSlideCount() < 2) {
                set.run("slide.new", null);
            }
            ed.getView().setSlideIndex(0);
            Slide first = model.getPresentation().getSlides().get(0);
            model.setSlide(0, first.insert(0, new ShapeElement("t1", "Title", "rect", 40, 30, 880, 80,
                    0, false, false, Fill.NO_FILL, LineStyle.NONE, null, ShapeElement.TITLE, null)));
            assertNull(set.run("layout.newFromSlide", "Section"));
            ed.getView().setSlideIndex(1);
            assertNull(set.run("layout.apply", "Section"));
            Presentation before = model.getPresentation();
            final int[] edits = {0};
            model.addPresentationListener((m, a, b) -> edits[0]++);

            assertNull(set.run("view.editLayouts", null));
            DeckLayoutMode mode = DeckLayoutMode.current(ed.getView());
            assertNotNull(mode);
            assertTrue(set.get("view.editLayouts").isOn());
            // the mode took the view's place in the form
            assertSame(mode, f.getContentPane().getComponentAt(0));
            assertEquals("Section", mode.selected().layout);

            // move the title placeholder, rename, duplicate, add and delete -- all in staging
            PresentationModel st = mode.getStaging();
            Slide l = st.getPresentation().getSlides().get(0);
            for (SlideElement e : l.elements) {
                if (e instanceof ShapeElement && ShapeElement.TITLE.equals(((ShapeElement) e).placeholder)) {
                    st.replaceElement(0, e.withBounds(e.x, e.y + 100, e.width, e.height));
                }
            }
            assertNull(mode.rename("Chapter"));
            mode.duplicate();
            assertEquals("Chapter copy", mode.selected().layout);
            mode.add();
            assertEquals(3, st.getPresentation().getSlides().size());
            mode.delete();
            assertEquals(2, st.getPresentation().getSlides().size());
            assertSame(before, model.getPresentation());
            assertEquals(0, edits[0]);

            mode.done();
            assertNull(DeckLayoutMode.current(ed.getView()));
            assertSame(ed.getView(), f.getContentPane().getComponentAt(0));
            assertEquals(1, edits[0]);
            Presentation after = model.getPresentation();
            assertEquals(2, after.getLayouts().size());
            assertEquals("Chapter", after.getLayouts().get(0).layout);
            assertEquals("Chapter copy", after.getLayouts().get(1).layout);
            // both slides on the layout followed the rename and the moved title
            assertEquals("Chapter", after.getSlides().get(1).layout);
            assertEquals(titleY(before.getSlides().get(1)) + 100, titleY(after.getSlides().get(1)), 0.01f);

            ed.undo();
            assertEquals(before.getLayouts(), model.getPresentation().getLayouts());
            assertEquals(before.getSlides(), model.getPresentation().getSlides());

            // cancel leaves the deck alone
            mode = DeckLayoutMode.open(ed.getView(), model, null);
            mode.delete();
            Presentation now = model.getPresentation();
            mode.cancel();
            assertSame(now, model.getPresentation());
            assertNull(DeckLayoutMode.current(ed.getView()));
        });
    }

    private static ShapeElement title(String id, String text, com.codename1.wordprocessing.TextStyle st, String align) {
        java.util.List<com.codename1.wordprocessing.Block> b = new java.util.ArrayList<com.codename1.wordprocessing.Block>();
        b.add(new com.codename1.wordprocessing.Paragraph("p" + id, com.codename1.wordprocessing.RichText.of(text, st))
                .withAlign(align));
        return new ShapeElement(id, "Title", "rect", 40, 30, 880, 80, 0, false, false, Fill.NO_FILL,
                LineStyle.NONE, new com.codename1.presentation.TextFrame(b), ShapeElement.TITLE, null);
    }

    private static com.codename1.wordprocessing.TextStyle titleStyle(Slide s) {
        for (SlideElement e : s.elements) {
            if (e instanceof ShapeElement && ShapeElement.TITLE.equals(((ShapeElement) e).placeholder)) {
                com.codename1.wordprocessing.Paragraph p = (com.codename1.wordprocessing.Paragraph)
                        ((ShapeElement) e).text.blocks.get(0);
                return p.text.runStyle(0);
            }
        }
        return null;
    }

    @Test
    public void layoutTextStyleReachesSlidesThatKeptIt() throws Throwable {
        DocCommandsTest.onEdt(() -> {
            PartEditors.DeckEditor ed = (PartEditors.DeckEditor) PartEditors.open(PartKind.DECK,
                    PartKind.DECK.empty());
            ToolStrips strips = new ToolStrips(ed);
            strips.build(ed::undo, ed::redo, o -> { });
            CommandSet set = strips.getCommands();
            PresentationModel model = ed.getModel();
            while (model.getSlideCount() < 2) {
                set.run("slide.new", null);
            }
            com.codename1.wordprocessing.TextStyle base = com.codename1.wordprocessing.TextStyle.DEFAULT;
            Slide s0 = model.getPresentation().getSlides().get(0);
            model.setSlide(0, s0.withElements(java.util.Collections.<SlideElement>singletonList(
                    title("t1", "Kept", base, null))));
            ed.getView().setSlideIndex(0);
            assertNull(set.run("layout.newFromSlide", "Section"));
            Slide s1 = model.getPresentation().getSlides().get(1);
            // the second slide overrides the colour of its title
            model.setSlide(1, s1.withElements(java.util.Collections.<SlideElement>singletonList(
                    title("t2", "Own", base.withColor(0x00ff00), null))));
            ed.getView().setSlideIndex(1);
            assertNull(set.run("layout.apply", "Section"));

            DeckLayoutMode mode = DeckLayoutMode.open(ed.getView(), model, null);
            PresentationModel st = mode.getStaging();
            Slide l = st.getPresentation().getSlides().get(0);
            SlideElement lt = l.elements.get(0);
            st.replaceElement(0, title(lt.id, "Title", base.withSize(40).withColor(0xff0000).withFont("Sans"),
                    "center").withTransform(lt.x, lt.y, lt.width, lt.height, 0, false, false));
            mode.done();

            Presentation p = model.getPresentation();
            com.codename1.wordprocessing.TextStyle a = titleStyle(p.getSlides().get(0));
            assertEquals(40f, a.size, 0.01f);
            assertEquals(0xff0000, a.color);
            assertEquals("Sans", a.font);
            assertEquals("Kept", ((com.codename1.wordprocessing.Paragraph) ((ShapeElement) p.getSlides().get(0)
                    .elements.get(p.getSlides().get(0).elements.size() - 1)).text.blocks.get(0)).text.toString());
            com.codename1.wordprocessing.TextStyle b = titleStyle(p.getSlides().get(1));
            assertEquals(40f, b.size, 0.01f);
            assertEquals(0x00ff00, b.color);
        });
    }

    @Test
    public void theMasterIsTheFirstRowAndItsChangeReachesLayoutsAndSlides() throws Throwable {
        DocCommandsTest.onEdt(() -> {
            PartEditors.DeckEditor ed = (PartEditors.DeckEditor) PartEditors.open(PartKind.DECK,
                    PartKind.DECK.empty());
            PresentationModel model = ed.getModel();
            Form f = new Form("deck", new BorderLayout());
            f.add(BorderLayout.CENTER, ed.getComponent());
            f.show();
            ShapeElement mt = new ShapeElement("mt", "Title", "rect", 40, 30, 880, 80, 0, false, false,
                    Fill.NO_FILL, LineStyle.NONE, null, ShapeElement.TITLE, null);
            Slide master = new Slide("m1", "Master", Fill.solid(0xffffffff),
                    java.util.Arrays.<SlideElement>asList(mt), null, null, null, false);
            Slide layout = new Slide("l1", "Section", Fill.solid(0xffffffff),
                    java.util.Arrays.<SlideElement>asList(mt.withId("lt")), null, null, null, false);
            Presentation p = model.getPresentation().withLayouts(java.util.Arrays.asList(layout))
                    .withLayoutApplied(0, "Section").withMasterChanged(master);
            model.setPresentation(p);
            ed.getView().setSlideIndex(0);
            DeckLayoutMode mode = DeckLayoutMode.open(ed.getView(), model, null);
            PresentationModel st = mode.getStaging();
            assertEquals(2, st.getPresentation().getSlides().size());
            assertEquals("m1", st.getPresentation().getSlides().get(0).id);
            // the master cannot be deleted from the navigator
            mode.select(0);
            mode.delete();
            assertEquals(2, st.getPresentation().getSlides().size());
            // move the master's title: the layout that kept it there, and its slide, follow
            st.replaceElement(0, mt.withBounds(40, 130, 880, 80));
            mode.done();
            Presentation q = model.getPresentation();
            assertEquals(130f, q.getMaster().find("mt").y);
            assertEquals(130f, q.getLayout("Section").find("lt").y);
            assertEquals(130f, titleY(q.getSlides().get(0)));
        });
    }

    private static com.codename1.ui.Component named(com.codename1.ui.Container c, String n) {
        for (int i = 0; i < c.getComponentCount(); i++) {
            com.codename1.ui.Component x = c.getComponentAt(i);
            if (n.equals(x.getName())) {
                return x;
            }
            if (x instanceof com.codename1.ui.Container) {
                com.codename1.ui.Component r = named((com.codename1.ui.Container) x, n);
                if (r != null) {
                    return r;
                }
            }
        }
        return null;
    }

    // the first thumbnail label of a navigator's rows
    private static com.codename1.ui.Label thumbLabel(com.codename1.ui.Container c) {
        for (int i = 0; i < c.getComponentCount(); i++) {
            com.codename1.ui.Component x = c.getComponentAt(i);
            if (x instanceof com.codename1.ui.Label && "DeckLayoutThumb".equals(x.getUIID())) {
                return (com.codename1.ui.Label) x;
            }
            if (x instanceof com.codename1.ui.Container) {
                com.codename1.ui.Label l = thumbLabel((com.codename1.ui.Container) x);
                if (l != null) {
                    return l;
                }
            }
        }
        return null;
    }

    // writes the component as painted, when the run names a directory for journey shots
    private static void shot(com.codename1.ui.Component c, String name) throws Exception {
        String dir = System.getProperty("journey.out");
        if (dir == null) {
            return;
        }
        new java.io.File(dir).mkdirs();
        int w = Math.max(1, c.getWidth());
        int h = Math.max(1, c.getHeight());
        com.codename1.ui.Image img = com.codename1.ui.Image.createImage(w, h, 0xff000000);
        c.paintComponent(img.getGraphics(), true);
        java.awt.image.BufferedImage b = new java.awt.image.BufferedImage(w, h,
                java.awt.image.BufferedImage.TYPE_INT_ARGB);
        b.setRGB(0, 0, w, h, img.getRGB(), 0, w);
        javax.imageio.ImageIO.write(b, "png", new java.io.File(dir, name + ".png"));
    }

    @Test
    public void theModeIsThemedAndEditsAPlaceholderInTheInspector() throws Throwable {
        final int savedMode = com.codenameone.office.ui.Appearance.getMode();
        // the app's theme over the native one, as OfficeScreensTest installs it
        DocCommandsTest.onEdt(() -> {
            com.codename1.ui.util.Resources nat = com.codename1.ui.util.Resources.open("/AndroidMaterialTheme.res");
            com.codename1.ui.plaf.UIManager.getInstance().setThemeProps(nat.getTheme(nat.getThemeResourceNames()[0]));
            com.codename1.ui.util.Resources app = com.codename1.ui.util.Resources.open("/theme.res");
            com.codename1.ui.plaf.UIManager.getInstance().addThemeProps(app.getTheme(app.getThemeResourceNames()[0]));
        });
        for (String uiid : new String[] {"DeckLayoutNavigator", "DeckLayoutBar", "DeckLayoutBarTitle",
            "DeckLayoutThumb", "DeckLayoutName"}) {
            assertTrue(com.codename1.ui.plaf.UIManager.getInstance().isThemeStyleDefined(uiid), uiid);
        }
        for (final boolean dark : new boolean[] {false, true}) {
            DocCommandsTest.onEdt(() -> {
                com.codenameone.office.ui.Appearance.setMode(dark ? com.codenameone.office.ui.Appearance.DARK
                        : com.codenameone.office.ui.Appearance.LIGHT);
                PartEditors.DeckEditor ed = (PartEditors.DeckEditor) PartEditors.open(PartKind.DECK,
                        PartKind.DECK.empty());
                PresentationModel model = ed.getModel();
                ShapeElement mt = new ShapeElement("mt", "Title", "rect", 40, 30, 880, 80, 0, false, false,
                        Fill.NO_FILL, LineStyle.NONE, null, ShapeElement.TITLE, null);
                Slide master = new Slide("m1", "Master", Fill.solid(0xffffffff),
                        java.util.Arrays.<SlideElement>asList(mt), null, null, null, false);
                Slide layout = new Slide("l1", "Title Slide", Fill.solid(0xffffffff),
                        java.util.Arrays.<SlideElement>asList(mt.withId("lt")), null, null, null, false);
                model.setPresentation(model.getPresentation().withLayouts(java.util.Arrays.asList(layout))
                        .withLayoutApplied(0, "Title Slide").withMasterChanged(master));
                Form f = new Form("deck", new BorderLayout());
                f.add(BorderLayout.CENTER, ed.getComponent());
                f.show();
                ed.getView().setSlideIndex(0);
                DeckLayoutMode mode = DeckLayoutMode.open(ed.getView(), model, null);
                mode.select(1);
                mode.getCanvas().setSelection("lt");
                f.revalidate();
                com.codename1.ui.Container nav = mode.getNavigator();
                assertEquals(2, nav.getComponentCount(), "the master and the layout are listed");
                com.codename1.ui.Component row = nav.getComponentAt(0);
                assertTrue(row.getHeight() > 0 && row.getWidth() > 0 && nav.getParent().getWidth() > 0,
                        "row " + row.getWidth() + "x" + row.getHeight() + " nav " + nav.getWidth() + "x" + nav.getHeight()
                        + " side " + nav.getParent().getWidth()
                        + " visible " + nav.isVisible() + " hidden " + nav.isHidden());
                DeckInspector in = mode.getInspector();
                assertNotNull(in.getDock().getParent(), "the inspector is docked beside the canvas");
                assertEquals(DeckInspector.FORMAT, in.getPane());
                assertTrue(DeckInspector.STYLE.equals(in.getTab()) || DeckInspector.TEXT.equals(in.getTab())
                        || DeckInspector.ARRANGE.equals(in.getTab()), String.valueOf(in.getTab()));
                // moving the placeholder through the inspector's model lands in staging only
                mode.getStaging().replaceElement(1, mt.withId("lt").withBounds(40, 200, 880, 80));
                assertEquals(200f, mode.getStaging().getPresentation().getSlides().get(1).find("lt").y);
                assertEquals(30f, model.getPresentation().getLayout("Title Slide").find("lt").y);
                // the navigator's rows, rebuilt by that edit, are laid out again
                com.codename1.ui.Component again = nav.getComponentAt(0);
                assertTrue(again.getHeight() > 0 && again.getWidth() > 0, "rows after an edit are laid out");
                // the thumbnail's border hugs the image: the row used to stretch the label past it
                com.codename1.ui.Label pic = thumbLabel(nav);
                assertNotNull(pic, "a navigator row has a thumbnail");
                assertEquals(pic.getPreferredW(), pic.getWidth(), "the thumbnail's box is as wide as its image");
                // an accent button is the accent, with no native tonal border over it
                com.codename1.ui.Button done = (com.codename1.ui.Button) named(mode, "deck.layouts.done");
                com.codename1.ui.plaf.Style ds = done.getUnselectedStyle();
                assertEquals(dark ? 0x8b93ff : 0x4f5bd5, ds.getBgColor(), "accent fill");
                assertTrue(ds.getBorder() instanceof com.codename1.ui.plaf.RoundRectBorder,
                        "no native tonal border over the accent fill: " + ds.getBorder());
                com.codename1.ui.plaf.Style dss = done.getSelectedStyle();
                assertEquals(dark ? 0x8b93ff : 0x4f5bd5, dss.getBgColor(), "accent fill while focused");
                assertTrue(dss.getBorder() instanceof com.codename1.ui.plaf.RoundRectBorder, "no tonal focused border: " + dss.getBorder());
                // a layout has no speaker notes, and their empty page shows below the slide
                assertTrue(!mode.getCanvas().isNotesShown(), "notes are hidden in layout mode");
                for (int i = 0; i < mode.getCanvas().getComponentCount(); i++) {
                    com.codename1.ui.Component c = mode.getCanvas().getComponentAt(i);
                    assertTrue(!c.getClass().getSimpleName().equals("DocumentView") || !c.isVisible(),
                            "the notes page is not shown under the layout");
                }
                shot(f, dark ? "deck-layout-mode-dark" : "deck-layout-mode-light");
                mode.cancel();
            });
        }
        DocCommandsTest.onEdt(() -> com.codenameone.office.ui.Appearance.setMode(savedMode));
    }
}
