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
package com.codename1.art;

import com.codename1.junit.UITestBase;
import com.codename1.ui.Form;
import com.codename1.ui.layouts.BorderLayout;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// An SVG opened in the editor and driven through the view's real pointer events, in screen
/// pixels, through zoom and pan, then saved and opened again.
class ArtSvgEditingTest extends UITestBase {
    private static final String SVG = "<svg xmlns='http://www.w3.org/2000/svg' width='200' height='100'>"
            + "<g id='outer' transform='translate(20,10)'><g id='inner' transform='scale(2)'>"
            + "<rect id='r' x='5' y='5' width='20' height='10' fill='#ff0000'/></g></g>"
            + "<circle id='c' cx='150' cy='50' r='20' fill='#0000ff'/>"
            + "<line id='l' x1='10' y1='90' x2='190' y2='90' stroke='#000000' stroke-width='6'/>"
            + "<text id='t' x='100' y='20' font-size='12'>Hello</text></svg>";

    private static ArtEditor open() throws Exception {
        ArtEditor e = new ArtEditor(new ArtModel(ArtFormats.read(SVG.getBytes("UTF-8"))));
        Form f = new Form("Art", new BorderLayout());
        f.add(BorderLayout.CENTER, e);
        f.show();
        e.getView().fit();
        return e;
    }

    private static int sx(ArtView v, double x) {
        return (int) Math.round(v.getAbsoluteX() + v.getViewTransform().getE() + x * v.getZoom());
    }

    private static int sy(ArtView v, double y) {
        return (int) Math.round(v.getAbsoluteY() + v.getViewTransform().getF() + y * v.getZoom());
    }

    private static void drag(ArtView v, double x0, double y0, double x1, double y1) {
        v.pointerPressed(sx(v, x0), sy(v, y0));
        v.pointerDragged(sx(v, (x0 + x1) / 2), sy(v, (y0 + y1) / 2));
        v.pointerDragged(sx(v, x1), sy(v, y1));
        v.pointerReleased(sx(v, x1), sy(v, y1));
    }

    private static double[] docBounds(ArtModel m, String id) {
        ArtNode n = m.findById(id);
        double[] b = n.getLocalBounds();
        Matrix t = m.toDocument(n);
        return new double[]{t.mapX(b[0], b[1]), t.mapY(b[0], b[1]), t.mapX(b[0] + b[2], b[1] + b[3]),
            t.mapY(b[0] + b[2], b[1] + b[3])};
    }

    @Test
    void fullEditingSession() throws Exception {
        ArtEditor e = open();
        ArtView v = e.getView();
        ArtModel m = e.getModel();
        e.setTool(ArtEditor.TOOL_SELECT);
        assertEquals("r", v.nodeAt(50, 30).getId());
        assertEquals("l", v.nodeAt(100, 92.5).getId(), "stroke width counts");
        v.setZoom(v.getZoom() * 3);
        v.setPan(v.getViewTransform().getE() - 40, v.getViewTransform().getF() - 20);
        drag(v, 50, 30, 60, 35);
        double[] b = docBounds(m, "r");
        assertEquals(40, b[0], 0.6);
        assertEquals(25, b[1], 0.6);
        assertTrue(m.canUndo());
        m.undo();
        assertEquals(30, docBounds(m, "r")[0], 0.01);
        m.redo();
        assertEquals(40, docBounds(m, "r")[0], 0.6);
        m.select(m.findById("r"), false);
        drag(v, 80, 45, 100, 55);
        b = docBounds(m, "r");
        assertEquals(40, b[0], 0.6);
        assertEquals(100, b[2], 0.6);
        assertEquals(55, b[3], 0.6);
        m.undo();
        assertEquals(80, docBounds(m, "r")[2], 0.6);
        m.select(m.findById("r"), false);
        m.select(m.findById("c"), true);
        double cx = docBounds(m, "c")[0];
        drag(v, 150, 50, 155, 50);
        assertEquals(cx + 5, docBounds(m, "c")[0], 0.6, "multi-selection moves together");
        assertEquals(45, docBounds(m, "r")[0], 0.6, "multi-selection moves together");
        m.setText((TextNode) m.findById("t"), "World");
        m.select(m.findById("l"), false);
        m.removeSelection();
        assertNull(m.findById("l"));
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        SvgWriter.write(m.getDocument(), out);
        String svg = out.toString("UTF-8");
        ArtModel back = new ArtModel(ArtFormats.read(out.toByteArray()));
        assertNotNull(back.findById("r"), svg);
        assertNotNull(back.findById("c"), svg);
        assertNull(back.findById("l"), svg);
        assertEquals(45, docBounds(back, "r")[0], 0.6, svg);
        assertEquals(cx + 5, docBounds(back, "c")[0], 0.6, svg);
        TextNode t = (TextNode) back.findById("t");
        assertNotNull(t, svg);
        assertEquals("World", t.getText(), svg);
        assertEquals(0xffff0000, ArtRenderer.render(back.getDocument(), 1).get(60, 35), svg);
    }

    /// A second finger landing mid-drag turns the gesture into a pinch, and the release that
    /// followed never reached the tool: its undo group stayed open, so every later edit was
    /// folded into it and undo jumped back past all of them.
    @Test
    void aPinchDuringADragStillEndsTheToolsGesture() throws Exception {
        ArtEditor e = open();
        ArtView v = e.getView();
        ArtModel m = e.getModel();
        e.setTool(ArtEditor.TOOL_SELECT);
        v.pointerPressed(sx(v, 150), sy(v, 50));
        v.pointerDragged(sx(v, 155), sy(v, 50));
        v.pinch(1.5f);
        v.pointerReleased(sx(v, 155), sy(v, 50));
        double afterFirst = docBounds(m, "c")[0];
        drag(v, 50, 30, 60, 30);
        assertEquals(40, docBounds(m, "r")[0], 0.6);
        m.undo();
        assertEquals(30, docBounds(m, "r")[0], 0.6, "undo reverts only the last move");
        assertEquals(afterFirst, docBounds(m, "c")[0], 0.01, "and leaves the earlier one");
    }

    /// The resize handles' reach is a fixed number of millimetres, so on a shape smaller than
    /// twice that every press landed in some corner's zone: a small selected shape could only
    /// be resized, never moved.
    @Test
    void aSmallSelectedShapeMovesWhenPressedInside() throws Exception {
        ArtEditor e = open();
        ArtView v = e.getView();
        ArtModel m = e.getModel();
        e.setTool(ArtEditor.TOOL_SELECT);
        // the 40 unit wide rectangle shown 1.5 handle reaches wide on screen
        v.setZoom(1.5 * com.codename1.ui.Display.getInstance().convertToPixels(2.5f) / 40.0);
        m.select(m.findById("r"), false);
        double[] b0 = docBounds(m, "r");
        double w0 = b0[2] - b0[0];
        drag(v, 50, 30, 60, 30);
        double[] b = docBounds(m, "r");
        assertEquals(w0, b[2] - b[0], 0.01, "not resized");
        assertEquals(b0[0] + 10, b[0], 2, "moved, within a screen pixel");
    }

    /// Text moved in the editor is where it was put after saving and opening again.
    @Test
    void movedTextSurvivesTheRoundTrip() throws Exception {
        ArtEditor e = open();
        ArtModel m = e.getModel();
        double[] t0 = docBounds(m, "t");
        m.select(m.findById("t"), false);
        m.translateSelection(7, 3);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        SvgWriter.write(m.getDocument(), out);
        ArtModel back = new ArtModel(ArtFormats.read(out.toByteArray()));
        double[] t = docBounds(back, "t");
        assertEquals(t0[0] + 7, t[0], 0.6, out.toString("UTF-8"));
        assertEquals(t0[1] + 3, t[1], 0.6, out.toString("UTF-8"));
    }
}
