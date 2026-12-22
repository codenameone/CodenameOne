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
package com.codename1.presentation;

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
import com.codename1.ui.plaf.UIManager;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// A screen reader cannot read a painted slide. The editor was one silent focusable box: the
/// slide, what was on it and the thumbnails could not be read, reached or chosen.
class SlideViewAccessibilityTest extends UITestBase {
    private Form form;

    private SlideView shown() {
        SlideView v = new SlideView(new PresentationModel(Decks.everything()));
        form = new Form("Edit", new BorderLayout());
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

    // the slide being edited, which is named as its thumbnail is: not one of the list's items
    private static AccessibilityNodeSnapshot editing(AccessibilityTreeSnapshot t, String label) {
        for (AccessibilityNodeSnapshot n : t.getNodes().values()) {
            if (label.equals(n.getLabel()) && n.getRole() != AccessibilityRole.LIST_ITEM) {
                return n;
            }
        }
        return null;
    }

    private void perform(String label, String action) {
        AccessibilityTreeSnapshot t = tree();
        AccessibilityNodeSnapshot n = null;
        for (AccessibilityNodeSnapshot c : t.getNodes().values()) {
            if (label.equals(c.getLabel()) && c.getAction(action) != null) {
                n = c;
            }
        }
        assertNotNull(n, label + " can " + action + ": " + t.toJson());
        assertTrue(AccessibilityManager.getInstance().performAction(n.getId(), action, null), action);
        DisplayTest.flushEdt();
    }

    @FormTest
    void theSlideAndWhatIsOnItAreRead() {
        shown();
        AccessibilityTreeSnapshot t = tree();
        AccessibilityNodeSnapshot slide = editing(t, "Slide 1 of 3: Quarterly review");
        assertNotNull(slide, "the slide being edited is named: " + t.toJson());
        AccessibilityNodeSnapshot title = node(t, "Quarterly review");
        assertNotNull(title, "its title is read");
        assertEquals(AccessibilityRole.HEADING, title.getRole());
        assertEquals(1, title.getHeadingLevel());
        AccessibilityNodeSnapshot picture = node(t, "red square");
        assertNotNull(picture, "a picture is read by its alternative text");
        assertEquals(AccessibilityRole.IMAGE, picture.getRole());
        assertNotNull(node(t, "Star"), "a shape without text by its name");
        assertNotNull(node(t, "Line"), "and one without a name by what it is");
        // each where it is drawn, on the slide
        assertTrue(title.getBounds().getWidth() > 0 && title.getBounds().getHeight() > 0);
        assertTrue(slide.getBounds().contains(title.getBounds().getX() + 1, title.getBounds().getY() + 1),
                "the title is on the slide: " + title.getBounds() + " in " + slide.getBounds());
        assertTrue(title.getBounds().getY() < picture.getBounds().getY(), "the title is above the picture");
    }

    @FormTest
    void activatingSelectsAndActivatingAgainEdits() {
        SlideView v = shown();
        long star = node(tree(), "Star").getId();
        perform("Star", AccessibilityAction.ACTIVATE);
        assertEquals("e2", v.getSelection(), "the star is selected");
        assertEquals(Boolean.TRUE, node(tree(), "Star").getSelected(), "and read as selected");
        assertEquals(star, node(tree(), "Star").getId(),
                "it is the same node, so a screen reader's focus stays on it for the second activation");
        perform("Quarterly review", AccessibilityAction.ACTIVATE);
        assertEquals("e1", v.getSelection());
        assertNull(v.getTextEditor(), "one activation only selects");
        perform("Quarterly review", AccessibilityAction.ACTIVATE);
        assertNotNull(v.getTextEditor(), "a second one edits the title, as a second tap does");
    }

    @FormTest
    void scrollingMovesThroughTheSlides() {
        SlideView v = shown();
        perform("Slide 1 of 3: Quarterly review", AccessibilityAction.SCROLL_FORWARD);
        assertEquals(1, v.getSlideIndex());
        AccessibilityTreeSnapshot t = tree();
        assertNotNull(editing(t, "Slide 2 of 3: Numbers"), t.toJson());
        boolean chart = false;
        boolean table = false;
        for (AccessibilityNodeSnapshot n : t.getNodes().values()) {
            chart |= n.getLabel() != null && n.getLabel().startsWith("Chart");
            table |= n.getLabel() != null && n.getLabel().startsWith("Table: ") && n.getLabel().contains("North");
        }
        assertTrue(chart, "the chart on the new slide is read");
        assertTrue(table, "and the table, with what is in it");
        perform("Slide 2 of 3: Numbers", AccessibilityAction.SCROLL_BACKWARD);
        assertEquals(0, v.getSlideIndex());
    }

    @FormTest
    void whatIsSaidIsInTheApplicationsLanguage() {
        Map<String, String> fr = new HashMap<String, String>();
        fr.put("Slide {0} of {1}: {2}", "Diapositive {0} sur {1} : {2}");
        fr.put("{0}, hidden", "{0}, masquee");
        UIManager.getInstance().setBundle(fr);
        try {
            shown();
            AccessibilityTreeSnapshot t = tree();
            assertNotNull(editing(t, "Diapositive 1 sur 3 : Quarterly review"), t.toJson());
            assertNotNull(node(t, "Slide 3 of 3, masquee"),
                    "each part is translated by itself, and an untranslated one stays English: " + t.toJson());
        } finally {
            UIManager.getInstance().setBundle(null);
        }
    }

    @FormTest
    void eachThumbnailIsASlideToChoose() {
        SlideView v = shown();
        AccessibilityTreeSnapshot t = tree();
        int thumbs = 0;
        for (AccessibilityNodeSnapshot n : t.getNodes().values()) {
            if (n.getRole() == AccessibilityRole.LIST_ITEM && n.getLabel() != null && n.getLabel().startsWith("Slide ")) {
                thumbs++;
            }
        }
        assertEquals(3, thumbs, "a thumbnail per slide: " + t.toJson());
        AccessibilityNodeSnapshot hidden = node(t, "Slide 3 of 3, hidden");
        assertNotNull(hidden, "a hidden slide says so");
        assertEquals(AccessibilityRole.LIST_ITEM, hidden.getRole());
        perform("Slide 3 of 3, hidden", AccessibilityAction.ACTIVATE);
        assertEquals(2, v.getSlideIndex(), "activating a thumbnail opens its slide");
    }
}
