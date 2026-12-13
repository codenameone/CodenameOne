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

import com.codename1.io.Preferences;
import com.codename1.presentation.Build;
import com.codename1.presentation.PresentationModel;
import com.codename1.presentation.ShapeElement;
import com.codename1.presentation.SlideElement;
import com.codename1.presentation.SlideView;
import com.codename1.presentation.Transition;
import com.codename1.testing.junit.CodenameOneTest;
import com.codename1.ui.Button;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Display;
import com.codename1.ui.Form;
import com.codename1.ui.Image;
import com.codename1.ui.TextField;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.wordprocessing.Paragraph;
import com.codename1.wordprocessing.RichText;
import com.codename1.wordprocessing.TextStyle;
import com.codenameone.office.commands.CommandBar;
import com.codenameone.office.commands.CommandSet;
import com.codenameone.office.model.PartKind;
import com.codenameone.office.ui.EditorShell;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// The deck's Keynote-style inspector: it follows the selection, its controls read the model
/// and write it back as steps of undo, and the Transition command opens its Animate pane.
@CodenameOneTest
public class DeckInspectorTest {
    private PartEditors.DeckEditor ed;
    private CommandSet set;
    private Form form;

    private void open() throws Exception {
        com.codenameone.office.ui.OfficeScreensTest.installTheme();
        Preferences.set("office.deck.inspector", "");
        ed = (PartEditors.DeckEditor) PartEditors.open(PartKind.DECK, PartKind.DECK.empty());
        ToolStrips s = new ToolStrips(ed);
        List<Component> bar = s.build(ed::undo, ed::redo, k -> { });
        set = s.getCommands();
        form = new Form("deck", new BorderLayout());
        new EditorShell(form, PartKind.DECK, "Deck", ed.getComponent(), bar, EditorShell.embedded(() -> { }));
        assertTrue(bar.get(0) instanceof CommandBar);
        form.setWidth(1400);
        form.setHeight(900);
        form.show();
        settle();
    }

    private static void settle() {
        Display.getInstance().callSeriallyAndWait(() -> { });
    }

    private Component named(String name) {
        return find(form, name);
    }

    private static Component find(Container c, String name) {
        for (Component k : c) {
            if (name.equals(k.getName()) && k.isVisible()) {
                return k;
            }
            if (k instanceof Container) {
                Component f = find((Container) k, name);
                if (f != null) {
                    return f;
                }
            }
        }
        return null;
    }

    private DeckInspector inspector() {
        return (DeckInspector) named("deck.inspector");
    }

    private ShapeElement addText(String text, float size) {
        PresentationModel m = ed.getModel();
        List<com.codename1.wordprocessing.Block> blocks = new ArrayList<com.codename1.wordprocessing.Block>();
        blocks.add(new Paragraph(m.newId('p'), RichText.of(text, TextStyle.DEFAULT.withFont("Sans").withSize(size))));
        ShapeElement box = ShapeElement.textBox(m.newId('e'), 100, 100, 400, 120,
                new com.codename1.presentation.TextFrame(blocks));
        m.addElement(ed.getView().getSlideIndex(), box);
        return box;
    }

    private float sizeOf(String id) {
        SlideElement e = ed.getModel().getSlide(ed.getView().getSlideIndex()).find(id);
        Paragraph p = (Paragraph) ((ShapeElement) e).text.blocks.get(0);
        return p.text.runStyle(0).size;
    }

    /// A part edited from inside another document, in a desktop window: the window's title
    /// names it, and no second row names it again beside a Done button.
    @Test
    public void anEmbeddedPartOnTheDesktopNamesItselfOnce() throws Exception {
        open();
        assertEquals("Deck", form.getTitle(), "the window's title is the part's name");
        assertNull(find(form, "docTitle"), "no row repeats the name under it");
        List<Component> buttons = new ArrayList<Component>();
        collectButtons(form, buttons);
        for (Component b : buttons) {
            assertTrue(!"Done".equals(((Button) b).getText()), "no Done button on the desktop");
        }
    }

    private static void collectButtons(Container c, List<Component> out) {
        for (int i = 0; i < c.getComponentCount(); i++) {
            Component k = c.getComponentAt(i);
            if (k instanceof Button) {
                out.add(k);
            }
            if (k instanceof Container) {
                collectButtons((Container) k, out);
            }
        }
    }

    @Test
    public void aSelectedTextBoxShowsItsTextAndTheSizeFieldEditsTheModelAsOneUndoStep() throws Exception {
        open();
        ShapeElement box = addText("Hello inspector", 30);
        assertNull(set.run("view.format", null));
        settle();
        assertEquals(DeckInspector.FORMAT, inspector().getPane());
        assertEquals(DeckInspector.SLIDE, inspector().getTab(), "with nothing selected Format shows the slide");
        assertNotNull(named("slide.layout"));

        ed.getView().setSelection(box.id);
        settle();
        assertNotNull(named("inspector.tab:" + DeckInspector.TEXT), "a text box has a Text tab");
        ((Button) named("inspector.tab:" + DeckInspector.TEXT)).pressed();
        ((Button) named("inspector.tab:" + DeckInspector.TEXT)).released();
        settle();
        assertEquals(DeckInspector.TEXT, inspector().getTab());
        TextField size = (TextField) named("text.size");
        assertNotNull(size, "the Text tab has the font size");
        assertEquals("30", size.getText(), "bound to the box's size");
        assertEquals("Sans", ((Button) named("text.font")).getText(), "and to its font");
        shot("inspector-text");

        size.setText("48");
        size.fireDoneEvent();
        settle();
        assertEquals(48f, sizeOf(box.id), 0.01f, "the field changed the model");
        assertTrue(ed.getModel().canUndo());
        ed.getModel().undo();
        settle();
        assertEquals(30f, sizeOf(box.id), 0.01f, "one undo takes it back");
        assertEquals("30", ((TextField) named("text.size")).getText(), "the field follows the undo");

        ((Button) named("inspector.tab:" + DeckInspector.ARRANGE)).released();
        settle();
        TextField w = (TextField) named("arrange.width");
        assertEquals("400", w.getText());
        w.setText("300");
        w.fireDoneEvent();
        settle();
        assertEquals(300f, ed.getModel().getSlide(0).find(box.id).width, 0.01f);
        shot("inspector-arrange");
        ((Button) named("inspector.tab:" + DeckInspector.STYLE)).released();
        settle();
        shot("inspector-style");
    }

    // the cell of the row that holds a named control: the row is a direct child of the
    // inspector's body, the cell that row's child the control sits in
    private Component cellOf(String name) {
        Component c = named(name);
        assertNotNull(c, name);
        Component cell = c;
        while (cell.getParent() != null && cell.getParent().getParent() != null
                && !isRowHolder(cell.getParent().getParent())) {
            cell = cell.getParent();
        }
        assertNotNull(cell.getParent(), name + " sits in an inspector row");
        return cell;
    }

    // the pane's body, or one of its disclosure groups: what holds the rows
    private static boolean isRowHolder(Component c) {
        String n = c.getName();
        return n != null && ("inspector.body".equals(n) || n.startsWith("inspector.group:"));
    }

    /// Keynote's inspector header: one segmented control of the open pane's tabs, never a
    /// second row of Format, Animate and Document over it; the sections fold, and stay folded.
    @Test
    public void theHeaderIsOneSegmentedControlAndSectionsFold() throws Exception {
        open();
        ShapeElement box = addText("Header", 30);
        assertNull(set.run("view.format", null));
        ed.getView().setSelection(box.id);
        settle();
        for (String p : new String[] {DeckInspector.FORMAT, DeckInspector.ANIMATE, DeckInspector.DOCUMENT}) {
            assertNull(named("inspector.pane:" + p), "no " + p + " tab inside the inspector");
        }
        Container tabs = (Container) named("inspector.tabs");
        assertNotNull(tabs, "the header");
        assertEquals(3, tabs.getComponentCount(), "Style | Text | Arrange");
        assertEquals("inspector.tab:" + DeckInspector.STYLE, tabs.getComponentAt(0).getName());
        assertEquals("inspector.tab:" + DeckInspector.TEXT, tabs.getComponentAt(1).getName());
        assertEquals("inspector.tab:" + DeckInspector.ARRANGE, tabs.getComponentAt(2).getName());
        assertTrue(tabs.getParent() == inspector(), "directly at the top of the inspector");
        shot("inspector-header");

        ((Button) named("inspector.tab:" + DeckInspector.ARRANGE)).released();
        settle();
        Button head = (Button) named("inspector.section:Arrange");
        assertNotNull(head, "the Arrange section has a disclosure title");
        assertTrue(inspector().isSectionOpen("Arrange"), "open at first");
        assertTrue(named("arrange.width").isVisible());
        head.released();
        settle();
        assertFalse(inspector().isSectionOpen("Arrange"), "the triangle folds it");
        shot("inspector-folded");
        ((Button) named("inspector.tab:" + DeckInspector.STYLE)).released();
        settle();
        ((Button) named("inspector.tab:" + DeckInspector.ARRANGE)).released();
        settle();
        assertFalse(inspector().isSectionOpen("Arrange"), "and it stays folded when the tab comes back");
        ((Button) named("inspector.section:Arrange")).released();
        settle();
        assertTrue(inspector().isSectionOpen("Arrange"), "a second click opens it again");

        assertNull(set.run("view.animate", null));
        settle();
        assertEquals(DeckInspector.ANIMATE, inspector().getPane(), "the tool bar's Animate switches the pane");
    }

    /// Keynote's inspector: labels in one right-aligned column, every control in one column of
    /// the same x and the same width, whatever the label's length.
    @Test
    public void labelsAndControlsLineUpInTwoColumns() throws Exception {
        open();
        ShapeElement box = addText("Columns", 30);
        assertNull(set.run("view.format", null));
        ed.getView().setSelection(box.id);
        settle();
        ((Button) named("inspector.tab:" + DeckInspector.ARRANGE)).released();
        settle();
        String[] ids = {"arrange.width", "arrange.height", "arrange.x", "arrange.y", "arrange.rotation"};
        Component first = cellOf(ids[0]);
        for (String id : ids) {
            Component cell = cellOf(id);
            assertEquals(first.getX(), cell.getX(), id + " starts where the other controls start");
            assertEquals(first.getWidth(), cell.getWidth(), id + " is as wide as the other controls");
        }
        shot("inspector-arrange-columns");
        ((Button) named("inspector.tab:" + DeckInspector.STYLE)).released();
        settle();
        Component a = cellOf("style.opacity");
        Component b = cellOf("style.fillKind");
        assertEquals(a.getX(), b.getX(), "a pop-up lines up with a number field");
        assertEquals(a.getWidth(), b.getWidth(), "and is as wide");
        shot("inspector-style-columns");
    }

    @Test
    public void nothingSelectedShowsTheSlideAndItsTransition() throws Exception {
        open();
        ed.getView().setSelection(null);
        assertNull(set.run("view.animate", null));
        settle();
        assertEquals(DeckInspector.ANIMATE, inspector().getPane());
        assertEquals(DeckInspector.TRANSITION, inspector().getTab());
        assertEquals("None", ((Button) named("transition.effect")).getText());
        ed.getModel().setTransition(0, Transition.of(Transition.PUSH, 700));
        settle();
        assertEquals("Push", ((Button) named("transition.effect")).getText(), "the pane follows the model");
        TextField d = (TextField) named("transition.duration");
        assertEquals("0.7", d.getText());
        d.setText("1.5");
        d.fireDoneEvent();
        settle();
        assertEquals(1500, ed.getModel().getSlide(0).transition.duration);
        shot("inspector-transition");

        ShapeElement box = addText("Build me", 24);
        ed.getView().setSelection(box.id);
        settle();
        assertEquals(DeckInspector.BUILD_IN, inspector().getTab(), "an element opens on its Build In");
        ed.getModel().addBuild(0, Build.entrance(box.id, Build.FADE));
        settle();
        assertEquals("Dissolve", ((Button) named("build.effect")).getText());
        assertNotNull(named("build.order:0"), "the build order lists it");
        shot("inspector-build");
        assertNull(set.run("view.animate", null));
        settle();
        assertNull(inspector(), "the toolbar button closes the pane it opened");
    }

    @Test
    public void theBuildOrderDrawerReordersRetimesAndSelects() throws Exception {
        open();
        ShapeElement a = addText("First", 24);
        ShapeElement b = addText("Second", 24);
        ed.getModel().addBuild(0, Build.entrance(a.id, Build.FADE));
        ed.getModel().addBuild(0, Build.entrance(b.id, Build.FLY));
        ed.getView().setSelection(a.id);
        settle();
        assertNull(set.run("view.animate", null));
        settle();
        com.codenameone.office.ui.ReorderList list =
                (com.codenameone.office.ui.ReorderList) named("build.order");
        assertNotNull(list, "the drawer is a shared reorderable list");
        assertNotNull(named("build.order.grip:1"), "each build has a grip to drag it by");
        assertEquals("Move In", ((Button) named("build.effect:1")).getText());
        list.move(1, 0);
        settle();
        assertEquals(b.id, ed.getModel().getSlide(0).builds.get(0).elementId,
                "dragging the second build first reorders the slide's builds");
        TextField delay = (TextField) named("build.delay:1");
        delay.setText("0.5");
        delay.fireDoneEvent();
        settle();
        assertEquals(500, ed.getModel().getSlide(0).builds.get(1).delay);
        TextField dur = (TextField) named("build.duration:0");
        dur.setText("2");
        dur.fireDoneEvent();
        settle();
        assertEquals(2000, ed.getModel().getSlide(0).builds.get(0).duration);
        com.codenameone.office.ui.ReorderList again =
                (com.codenameone.office.ui.ReorderList) named("build.order");
        again.select(0);
        settle();
        assertEquals(b.id, ed.getView().getSelection(),
                "selecting a build highlights its element on the slide");
        assertEquals(0, ((com.codenameone.office.ui.ReorderList) named("build.order")).getSelected(),
                "and the drawer keeps it selected after the pane rebuilds");
        reveal(list);
        shot("inspector-build-order");
    }

    private ShapeElement addNamed(String name) {
        PresentationModel m = ed.getModel();
        ShapeElement box = new ShapeElement(m.newId('e'), name, "rect", 100, 100, 400, 120, 0, false,
                false, null, null, null, null, null);
        m.addElement(ed.getView().getSlideIndex(), box);
        return box;
    }

    /// A slide with five builds of every kind and long names, to look at the Build Order drawer
    /// in both appearances, and a scrolled inspector that keeps its place when a build changes.
    @Test
    public void theBuildOrderDrawerWithManyBuildsKeepsItsScrollAndReadsInBothModes() throws Exception {
        open();
        String[] names = {"Quarterly revenue headline", "A very long title that cannot possibly fit the inspector",
            "Logo", "Customer quote with attribution and a long tail", "Roadmap"};
        ShapeElement first = null;
        for (int i = 0; i < names.length; i++) {
            ShapeElement e = addNamed(names[i]);
            first = first == null ? e : first;
            Build b = Build.entrance(e.id, i % 2 == 0 ? Build.FADE : Build.FLY);
            if (i == 3) {
                b = new Build(e.id, Build.EXIT, Build.FADE, Build.AFTER_PREVIOUS, 500, 250, null);
            } else if (i == 4) {
                b = new Build(e.id, Build.EMPHASIS, Build.PULSE, Build.WITH_PREVIOUS, 500, 0, null);
            }
            ed.getModel().addBuild(0, b);
        }
        // filler builds after the five above, so the drawer is taller than the pane whatever the
        // theme's row height is; the pane only scrolls when its content overflows it
        final int total = 14;
        for (int i = names.length; i < total; i++) {
            ed.getModel().addBuild(0, Build.entrance(addNamed("Filler " + i).id, Build.FADE));
        }
        ed.getView().setSelection(first.id);
        settle();
        assertNull(set.run("view.animate", null));
        settle();
        com.codenameone.office.ui.ReorderList list =
                (com.codenameone.office.ui.ReorderList) named("build.order");
        assertNotNull(list);
        Component body = named("inspector.body");
        body.setSmoothScrolling(false);
        reveal(named("build.delay:" + (total - 1)));
        int scrolled = body.getScrollY();
        assertTrue(scrolled > 0, "the drawer is below the fold of the pane, so the pane scrolls");
        ((TextField) named("build.delay:2")).setText("0.5");
        ((TextField) named("build.delay:2")).fireDoneEvent();
        settle();
        settle();
        // a few pixels may go where the rebuilt rows are shorter, but never back to the top
        assertTrue(Math.abs(scrolled - named("inspector.body").getScrollY()) < 20,
                "changing a build rebuilds the pane without losing the user's place in it");
        for (final boolean dark : new boolean[] {false, true}) {
            Display.getInstance().callSeriallyAndWait(() -> {
                com.codenameone.office.ui.Appearance.setMode(dark
                        ? com.codenameone.office.ui.Appearance.DARK : com.codenameone.office.ui.Appearance.LIGHT);
                form.revalidate();
            });
            settle();
            ((com.codenameone.office.ui.ReorderList) named("build.order")).select(1);
            settle();
            reveal(named("build.delay:4"));
            shot("drawer-" + (dark ? "dark" : "light"));
        }
        Display.getInstance().callSeriallyAndWait(() ->
                com.codenameone.office.ui.Appearance.setMode(com.codenameone.office.ui.Appearance.LIGHT));
    }

    @Test
    public void aPointerDragThroughTheGripReordersBuilds() throws Exception {
        open();
        ShapeElement a = addText("First", 24);
        ShapeElement b = addText("Second", 24);
        ed.getModel().addBuild(0, Build.entrance(a.id, Build.FADE));
        ed.getModel().addBuild(0, Build.entrance(b.id, Build.FLY));
        ed.getView().setSelection(a.id);
        settle();
        assertNull(set.run("view.animate", null));
        settle();
        Component list = named("build.order");
        reveal(list);
        Component grip = named("build.order.grip:1");
        Component target = named("build.order:0");
        int x = grip.getAbsoluteX() + grip.getWidth() / 2;
        int y = grip.getAbsoluteY() + grip.getHeight() / 2;
        int ty = target.getAbsoluteY() + target.getHeight() / 3;
        // pointer events go through the EDT, as a port delivers them: sent from the test
        // thread, the drop's layout raced the EDT's paint of the same list and threw
        Display.getInstance().callSeriallyAndWait(() -> form.pointerPressed(x, y));
        settle();
        int steps = 12;
        for (int i = 1; i <= steps; i++) {
            final int px = x + (i % 2);
            final int py = y + (ty - y) * i / steps;
            Display.getInstance().callSeriallyAndWait(() -> form.pointerDragged(px, py));
            settle();
        }
        Display.getInstance().callSeriallyAndWait(() -> form.pointerReleased(x, ty));
        settle();
        assertEquals(b.id, ed.getModel().getSlide(0).builds.get(0).elementId,
                "a real drag of the second build's grip onto the first row moves it first");
    }

    @Test
    public void textDeliveryIsPickedInTheBuildPane() throws Exception {
        open();
        ShapeElement a = addText("One two three", 24);
        ed.getModel().addBuild(0, Build.entrance(a.id, Build.FADE));
        ed.getView().setSelection(a.id);
        settle();
        assertNull(set.run("view.animate", null));
        settle();
        assertEquals("All at Once", ((Button) named("build.delivery")).getText());
    }

    @Test
    public void theTransitionCommandOpensAnimateTransition() throws Exception {
        open();
        ShapeElement box = addText("Selected", 24);
        ed.getView().setSelection(box.id);
        assertNull(set.run("slide.transition", null));
        settle();
        assertNotNull(inspector(), "no dialog: the inspector opened");
        assertEquals(DeckInspector.ANIMATE, inspector().getPane());
        assertEquals(DeckInspector.TRANSITION, inspector().getTab());
        assertNull(ed.getView().getSelection(), "the slide's transition, so nothing stays selected");
        assertEquals(null, set.run("slide.transition", "fade"), "voice still sets one by name");
        settle();
        assertEquals(Transition.FADE, ed.getModel().getSlide(0).transition.type);
        assertEquals("Dissolve", ((Button) named("transition.effect")).getText());
        assertNull(set.run("view.document", null));
        settle();
        assertNotNull(named("document.size"));
        shot("inspector-document");
    }

    /// An inserted chart, selected, shows the shared chart section on Format > Style.
    @Test
    public void theStyleTabShowsTheSelectedChart() throws Exception {
        open();
        assertNull(set.run("insert.chart", "Column"));
        settle();
        set.run("view.format", null);
        settle();
        Component tab = named("inspector.tab:" + DeckInspector.STYLE);
        if (tab != null) {
            Display.getInstance().callSeriallyAndWait(() -> {
                ((Button) tab).pressed();
                ((Button) tab).released();
            });
            settle();
        }
        assertNotNull(named("chart.type"), "the chart section shows");
        shotBoth("insp-chart-deck-");
    }

    private void shotBoth(String prefix) throws Exception {
        for (final boolean dark : new boolean[] {false, true}) {
            Display.getInstance().callSeriallyAndWait(() -> {
                com.codenameone.office.ui.Appearance.setMode(dark
                        ? com.codenameone.office.ui.Appearance.DARK : com.codenameone.office.ui.Appearance.LIGHT);
                form.revalidate();
            });
            settle();
            shot(prefix + (dark ? "dark" : "light"));
        }
        Display.getInstance().callSeriallyAndWait(() ->
                com.codenameone.office.ui.Appearance.setMode(com.codenameone.office.ui.Appearance.LIGHT));
    }

    // scrolls the pane holding a component so all of it shows, at once rather than smoothly
    private void reveal(Component c) throws Exception {
        Component scroller = c.getParent();
        while (scroller != null && !scroller.isScrollableY()) {
            scroller = scroller.getParent();
        }
        if (scroller != null) {
            scroller.setSmoothScrolling(false);
            if (scroller instanceof com.codename1.ui.Container) {
                ((com.codename1.ui.Container) scroller).scrollComponentToVisible(c);
            }
        }
        settle();
    }

    private void shot(String name) throws Exception {
        String dir = System.getProperty("journey.out");
        if (dir == null) {
            return;
        }
        int w = form.getWidth();
        int h = form.getHeight();
        Image img = Image.createImage(w, h, 0xffffffff);
        form.paintComponent(img.getGraphics(), true);
        int[] px = img.getRGB();
        java.awt.image.BufferedImage b = new java.awt.image.BufferedImage(w, h,
                java.awt.image.BufferedImage.TYPE_INT_ARGB);
        b.setRGB(0, 0, w, h, px, 0, w);
        javax.imageio.ImageIO.write(b, "png", new java.io.File(dir, name + ".png"));
    }
}
