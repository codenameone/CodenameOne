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

import com.codename1.junit.FormTest;
import com.codename1.junit.UITestBase;
import com.codename1.ui.DisplayTest;
import com.codename1.ui.Form;
import com.codename1.ui.accessibility.AccessibilityAction;
import com.codename1.ui.accessibility.AccessibilityManager;
import com.codename1.ui.accessibility.AccessibilityNodeSnapshot;
import com.codename1.ui.accessibility.AccessibilityRole;
import com.codename1.ui.accessibility.AccessibilityTreeSnapshot;
import com.codename1.ui.layouts.BorderLayout;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// A screen reader cannot read a painted drawing. The view was one silent focusable box:
/// nothing on it could be read, reached or picked.
class ArtViewAccessibilityTest extends UITestBase {
    private Form form;
    private ArtModel model;
    private ShapeNode logo;
    private ShapeNode locked;

    private ArtView shown() {
        model = new ArtModel(new ArtDocument(200, 100));
        logo = ShapeNode.rect(10, 10, 40, 30, 0);
        logo.setName("Logo");
        model.add(logo);
        model.clearSelection();
        TextNode hello = new TextNode("Hello there", 12, 0xff000000);
        hello.setTransform(Matrix.translate(100, 20));
        model.add(hello);
        model.clearSelection();
        model.add(ShapeNode.ellipse(150, 70, 10, 10));
        model.clearSelection();
        locked = ShapeNode.rect(60, 60, 20, 20, 0);
        locked.setName("Frame");
        locked.setLocked(true);
        model.add(locked);
        model.clearSelection();
        ArtView v = new ArtView(model);
        form = new Form("Art", new BorderLayout());
        form.add(BorderLayout.CENTER, v);
        form.show();
        DisplayTest.flushEdt();
        return v;
    }

    private AccessibilityTreeSnapshot tree() {
        return AccessibilityManager.getInstance().getSnapshot(form);
    }

    private static AccessibilityNodeSnapshot node(AccessibilityTreeSnapshot t, String label) {
        for (AccessibilityNodeSnapshot n : t.getNodes().values()) {
            if (label.equals(n.getLabel())) {
                return n;
            }
        }
        return null;
    }

    @FormTest
    void eachElementIsReadWhereItIsDrawn() {
        ArtView v = shown();
        AccessibilityTreeSnapshot t = tree();
        AccessibilityNodeSnapshot l = node(t, "Logo");
        assertNotNull(l, "a shape by its name: " + t.toJson());
        assertEquals(AccessibilityRole.IMAGE, l.getRole());
        AccessibilityNodeSnapshot text = node(t, "Hello there");
        assertNotNull(text, "text by what it says");
        assertEquals(AccessibilityRole.STATIC_TEXT, text.getRole());
        assertNotNull(node(t, "Shape"), "and one with neither by what it is");
        double[] b = v.viewBounds(logo);
        assertEquals(v.getAbsoluteX() + (int) Math.floor(b[0]), l.getBounds().getX(), "where it is drawn");
        assertEquals(v.getAbsoluteY() + (int) Math.floor(b[1]), l.getBounds().getY());
        assertTrue(l.getBounds().getX() < text.getBounds().getX(), "the logo is left of the text");
        AccessibilityNodeSnapshot frame = node(t, "Frame");
        assertNotNull(frame, "a locked element is read");
        assertNull(frame.getAction(AccessibilityAction.ACTIVATE), "and cannot be picked, as a tap cannot");
    }

    @FormTest
    void activatingAnElementSelectsIt() {
        shown();
        AccessibilityNodeSnapshot l = node(tree(), "Logo");
        assertNotNull(l.getAction(AccessibilityAction.ACTIVATE));
        assertTrue(AccessibilityManager.getInstance().performAction(l.getId(), AccessibilityAction.ACTIVATE, null));
        DisplayTest.flushEdt();
        assertSame(logo, model.getSelected(), "the logo is selected");
        assertEquals(Boolean.TRUE, node(tree(), "Logo").getSelected(), "and read as selected");
        assertEquals(l.getId(), node(tree(), "Logo").getId(), "it is the same node, so focus stays on it");
    }

    @FormTest
    void anUndoneElementLeavesTheTree() {
        shown();
        assertNotNull(node(tree(), "Frame"));
        long before = node(tree(), "Logo").getId();
        model.undo();
        DisplayTest.flushEdt();
        assertNull(node(tree(), "Frame"), "what is no longer drawn is no longer read");
        AccessibilityNodeSnapshot l = node(tree(), "Logo");
        assertEquals(before, l.getId(), "an element still there keeps its node when another goes");
        assertTrue(AccessibilityManager.getInstance().performAction(l.getId(), AccessibilityAction.ACTIVATE, null),
                "an element that is still there can still be picked after the undo");
        DisplayTest.flushEdt();
        assertEquals("Logo", model.getSelected().getName());
    }
}
