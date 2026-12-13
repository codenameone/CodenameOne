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

import com.codename1.art.ArtModel;
import com.codename1.art.ShapeNode;
import com.codename1.art.SolidPaint;
import com.codename1.art.StrokeStyle;
import com.codename1.art.TextNode;
import com.codename1.io.Preferences;
import com.codename1.testing.junit.CodenameOneTest;
import com.codename1.ui.Button;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Display;
import com.codename1.ui.Form;
import com.codename1.ui.Image;
import com.codename1.ui.TextField;
import com.codename1.ui.layouts.BorderLayout;
import com.codenameone.office.model.PartKind;
import com.codenameone.office.commands.CommandSet;
import com.codenameone.office.commands.CommandBar;
import com.codenameone.office.ui.EditorShell;
import com.codenameone.office.ui.InspectorPane;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// The drawing's Keynote-style inspector: its tabs follow the selection, its controls read the
/// model and write it back as single steps of undo, and Ctrl+Alt+I toggles its Format pane.
@CodenameOneTest
public class DrawInspectorTest {
    private PartEditors.DrawingEditor ed;
    private CommandSet set;
    private Form form;

    private void open() throws Exception {
        com.codenameone.office.ui.OfficeScreensTest.installTheme();
        Preferences.set("office.draw.inspector", "");
        ed = (PartEditors.DrawingEditor) PartEditors.open(PartKind.DRAWING, PartKind.DRAWING.empty());
        ToolStrips s = new ToolStrips(ed);
        List<Component> bar = s.build(ed::undo, ed::redo, k -> { });
        set = s.getCommands();
        form = new Form("drawing", new BorderLayout());
        new EditorShell(form, PartKind.DRAWING, "Drawing", ed.getComponent(), bar, EditorShell.embedded(() -> { }));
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

    private DrawInspector inspector() {
        return (DrawInspector) named("draw.inspector");
    }

    private void tab(String t) {
        Button b = (Button) named("inspector.tab:" + t);
        assertNotNull(b, "a " + t + " tab");
        b.pressed();
        b.released();
        settle();
    }

    private static void type(Component f, String v) {
        ((TextField) f).setText(v);
        ((TextField) f).fireDoneEvent();
        settle();
    }

    private ShapeNode addRect() {
        ArtModel m = ed.getModel();
        ShapeNode r = ShapeNode.rect(100, 100, 200, 120, 0);
        r.fill(new SolidPaint(0xff4472c4));
        r.stroke(new StrokeStyle(new SolidPaint(0xff202833), 2));
        m.add(r);
        m.clearSelection();
        m.select(r, false);
        settle();
        return r;
    }

    @Test
    public void theFormatPaneFollowsTheSelectionAndWritesTheModelAsOneUndoStep() throws Exception {
        open();
        assertEquals(InspectorPane.TOGGLE_FORMAT, set.chordFor("view.format"), "Ctrl+Alt+I toggles Format");
        assertNull(set.run("view.format", null));
        settle();
        assertEquals(DrawInspector.FORMAT, inspector().getPane());
        assertEquals(DrawInspector.CANVAS, inspector().getTab(), "with nothing selected Format shows the canvas");
        assertEquals(String.valueOf((int) ed.getModel().getDocument().getWidth()),
                ((TextField) named("canvas.width")).getText());
        assertTrue(ed.getEditor().getInspector().isHidden(), "the Format pane replaces the editor's own list");

        ShapeNode r = addRect();
        assertEquals(DrawInspector.STYLE, inspector().getTab(), "a shape opens on its style");
        assertNull(named("inspector.tab:" + DrawInspector.TEXT), "a shape has no Text tab");
        assertEquals("2", ((TextField) named("style.strokeWidth")).getText(), "bound to the stroke");
        assertEquals("100", ((TextField) named("style.opacity")).getText());

        type(named("style.strokeWidth"), "6");
        assertEquals(6f, r.getStrokes().get(0).getWidth(), 0.01f, "the field changed the model");
        ed.getModel().undo();
        settle();
        assertEquals(2f, ((ShapeNode) ed.getModel().getSelection().get(0)).getStrokes().get(0).getWidth(), 0.01f,
                "one undo takes it back");
        assertEquals("2", ((TextField) named("style.strokeWidth")).getText(), "the field follows the undo");

        type(named("style.opacity"), "40");
        ShapeNode now = (ShapeNode) ed.getModel().getSelection().get(0);
        assertEquals(0.4f, now.getOpacity(), 0.01f);
        ((Button) named("style.shadow")).released();
        settle();
        now = (ShapeNode) ed.getModel().getSelection().get(0);
        assertEquals(1, now.getEffects().size(), "the toggle adds a drop shadow");
        ed.getModel().undo();
        settle();
        assertEquals(0, ((ShapeNode) ed.getModel().getSelection().get(0)).getEffects().size());

        tab(DrawInspector.ARRANGE);
        // the box is what is painted, the stroke included
        String w0 = ((TextField) named("arrange.width")).getText();
        type(named("arrange.x"), "150");
        assertEquals("150", ((TextField) named("arrange.x")).getText(), "the box moved");
        assertEquals(w0, ((TextField) named("arrange.width")).getText(), "and kept its size");
        type(named("arrange.width"), "300");
        assertEquals("300", ((TextField) named("arrange.width")).getText());
        assertEquals("150", ((TextField) named("arrange.x")).getText(), "scaled from its left edge");
        ed.getModel().undo();
        settle();
        assertEquals(w0, ((TextField) named("arrange.width")).getText(), "one undo per change");
        type(named("arrange.rotation"), "90");
        assertEquals("90", ((TextField) named("arrange.rotation")).getText());
        ed.getModel().undo();
        settle();
        assertEquals("0", ((TextField) named("arrange.rotation")).getText());
        tab(DrawInspector.STYLE);
        shots("insp-draw");
    }

    @Test
    public void aTextHasATextTab() throws Exception {
        open();
        assertNull(set.run("view.format", null));
        TextNode t = new TextNode("Hello", 24, 0xff000000);
        ed.getModel().add(t);
        ed.getModel().clearSelection();
        ed.getModel().select(t, false);
        settle();
        tab(DrawInspector.TEXT);
        assertEquals("24", ((TextField) named("text.size")).getText());
        type(named("text.size"), "36");
        TextNode now = (TextNode) ed.getModel().getSelection().get(0);
        assertEquals(36f, now.getRuns().get(0).getSize(), 0.01f);
        ed.getModel().undo();
        settle();
        assertEquals("24", ((TextField) named("text.size")).getText());
        assertNull(set.run("view.format", null));
        settle();
        assertNull(inspector(), "the command closes it again");
        assertTrue(!ed.getEditor().getInspector().isHidden(), "and the editor's list comes back");
    }

    private void shots(String name) throws Exception {
        for (final boolean dark : new boolean[] {false, true}) {
            Display.getInstance().callSeriallyAndWait(() -> {
                com.codenameone.office.ui.Appearance.setMode(dark
                        ? com.codenameone.office.ui.Appearance.DARK : com.codenameone.office.ui.Appearance.LIGHT);
                form.revalidate();
            });
            settle();
            shot(name + (dark ? "-dark" : "-light"));
        }
        Display.getInstance().callSeriallyAndWait(() ->
                com.codenameone.office.ui.Appearance.setMode(com.codenameone.office.ui.Appearance.LIGHT));
    }

    private void shot(String name) throws Exception {
        String dir = System.getProperty("journey.out");
        if (dir == null) {
            return;
        }
        int w = form.getWidth();
        int h = form.getHeight();
        final Image img = Image.createImage(w, h, 0xffffffff);
        // on the EDT: the editor rebuilds its panels in a later call, which a paint must not race
        settle();
        Display.getInstance().callSeriallyAndWait(() -> form.paintComponent(img.getGraphics(), true));
        int[] px = img.getRGB();
        java.awt.image.BufferedImage b = new java.awt.image.BufferedImage(w, h,
                java.awt.image.BufferedImage.TYPE_INT_ARGB);
        b.setRGB(0, 0, w, h, px, 0, w);
        javax.imageio.ImageIO.write(b, "png", new java.io.File(dir, name + ".png"));
    }
}
