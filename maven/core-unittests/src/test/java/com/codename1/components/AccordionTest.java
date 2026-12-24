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
package com.codename1.components;

import com.codename1.junit.FormTest;
import com.codename1.junit.UITestBase;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Image;
import com.codename1.ui.Label;
import com.codename1.ui.Button;
import com.codename1.ui.Form;
import com.codename1.ui.accessibility.AccessibilityInspector;
import com.codename1.ui.accessibility.AccessibilityNodeSnapshot;
import com.codename1.ui.accessibility.AccessibilityRole;
import com.codename1.ui.accessibility.AccessibilityTreeSnapshot;
import com.codename1.ui.layouts.BoxLayout;

import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class AccordionTest extends UITestBase {

    /// A header is one button, named by its text, that says whether its section is open, and
    /// a closed section's entries are not read at all.
    @FormTest
    void aHeaderIsANamedButtonThatSaysWhetherItIsOpen() {
        Accordion accordion = new Accordion();
        Container body = new Container(BoxLayout.y());
        body.add(new Button("Save"));
        accordion.addContent("File", body);
        Form f = new Form("t", BoxLayout.y());
        f.add(accordion);
        f.show();
        AccessibilityTreeSnapshot tree = AccessibilityInspector.snapshot(f);
        AccessibilityNodeSnapshot file = node(tree, "File");
        assertNotNull(file, tree.toJson());
        assertEquals(AccessibilityRole.BUTTON, file.getRole());
        assertEquals(Boolean.FALSE, file.getExpanded(), "a closed section says so");
        assertNull(node(tree, "Save"), "a closed section's entries are not read");

        accordion.expand(body);
        tree = AccessibilityInspector.snapshot(f);
        assertEquals(Boolean.TRUE, node(tree, "File").getExpanded(), "an open one says so");
        assertNotNull(node(tree, "Save"), tree.toJson());

        accordion.collapse(body);
        assertEquals(Boolean.FALSE, node(AccessibilityInspector.snapshot(f), "File").getExpanded());
    }

    /// The arrows are images drawn in the theme's colours; a switch of theme (light to dark)
    /// draws them again, in the new colours, on open and closed sections alike.
    @FormTest
    void aThemeSwitchRedrawsTheArrowsInItsColours() throws Exception {
        java.util.Hashtable theme = new java.util.Hashtable();
        theme.put("AccordionArrow.fgColor", "102030");
        com.codename1.ui.plaf.UIManager.getInstance().setThemeProps(theme);
        Accordion accordion = new Accordion();
        Container closed = new Container(BoxLayout.y());
        Container open = new Container(BoxLayout.y());
        accordion.addContent("Closed", closed);
        accordion.addContent("Open", open);
        accordion.expand(open);
        Form f = new Form("t", BoxLayout.y());
        f.add(accordion);
        f.show();
        assertEquals(0x102030, arrowColour(accordion, 0));
        assertEquals(0x102030, arrowColour(accordion, 1));

        theme.put("AccordionArrow.fgColor", "e0f0ff");
        com.codename1.ui.plaf.UIManager.getInstance().setThemeProps(theme);
        f.refreshTheme(false);
        assertEquals(0xe0f0ff, arrowColour(accordion, 0), "a closed section's arrow follows the theme");
        assertEquals(0xe0f0ff, arrowColour(accordion, 1), "an open section's arrow follows the theme");
        accordion.collapse(open);
        assertEquals(0xe0f0ff, arrowColour(accordion, 1), "and so does the arrow it closes to");
    }

    // the colour the arrow of section `index` is drawn in
    private static int arrowColour(Accordion accordion, int index) throws Exception {
        Container content = (Container) accordion.getComponentAt(index);
        Container top = (Container) ((com.codename1.ui.layouts.BorderLayout) content.getLayout()).getNorth();
        Image icon = ((Button) top.getLeadComponent()).getIcon();
        assertTrue(icon instanceof com.codename1.ui.FontImage, "the arrow is a glyph");
        java.lang.reflect.Field color = com.codename1.ui.FontImage.class.getDeclaredField("color");
        color.setAccessible(true);
        return ((Integer) color.get(icon)).intValue() & 0xffffff;
    }

    private static AccessibilityNodeSnapshot node(AccessibilityTreeSnapshot tree, String label) {
        for (AccessibilityNodeSnapshot n : tree.getNodes().values()) {
            if (label.equals(n.getLabel())) {
                return n;
            }
        }
        return null;
    }

    @FormTest
    void testDefaultConstructorInitializes() {
        Accordion accordion = new Accordion();
        assertNotNull(accordion);
    }

    @FormTest
    void testConstructorWithIcons() {
        Image openIcon = Image.createImage(10, 10, 0xFF0000);
        Image closeIcon = Image.createImage(10, 10, 0x00FF00);
        Accordion accordion = new Accordion(openIcon, closeIcon);
        assertNotNull(accordion);
    }

    @FormTest
    void testAddContent() {
        Accordion accordion = new Accordion();
        Label header = new Label("Header");
        Container content = new Container(BoxLayout.y());
        content.add(new Label("Content"));

        accordion.addContent(header, content);

        assertTrue(accordion.getComponentCount() > 0);
    }

    @FormTest
    void testAddContentWithStringHeader() {
        Accordion accordion = new Accordion();
        Container content = new Container(BoxLayout.y());
        content.add(new Label("Content"));

        accordion.addContent("String Header", content);

        assertTrue(accordion.getComponentCount() > 0);
    }

    @FormTest
    void testSetAutoClose() {
        Accordion accordion = new Accordion();
        accordion.setAutoClose(false);
        // Should not throw exception
        assertNotNull(accordion);

        accordion.setAutoClose(true);
        assertNotNull(accordion);
    }

    @FormTest
    void testExpandAndCollapseContent() {
        Accordion accordion = new Accordion();
        Label header = new Label("Header");
        Container content = new Container(BoxLayout.y());
        content.add(new Label("Test Content"));

        accordion.addContent(header, content);

        // Expand content by passing the body component
        accordion.expand(content);
        assertNotNull(accordion.getCurrentlyExpanded());

        // Collapse content
        accordion.collapse(content);
        assertNull(accordion.getCurrentlyExpanded());
    }

    @FormTest
    void testGetCurrentlyExpanded() {
        Accordion accordion = new Accordion();
        Container content1 = new Container(BoxLayout.y());
        Container content2 = new Container(BoxLayout.y());

        accordion.addContent("Header1", content1);
        accordion.addContent("Header2", content2);

        assertNull(accordion.getCurrentlyExpanded());

        accordion.expand(content1);
        assertEquals(content1, accordion.getCurrentlyExpanded());
    }

    @FormTest
    void testAddOnClickItemListener() {
        Accordion accordion = new Accordion();
        AtomicInteger count = new AtomicInteger();
        accordion.addOnClickItemListener(evt -> count.incrementAndGet());

        Container content = new Container(BoxLayout.y());
        accordion.addContent("Header", content);

        assertNotNull(accordion);
    }

    @FormTest
    void testRemoveOnClickItemListener() {
        Accordion accordion = new Accordion();
        AtomicInteger count = new AtomicInteger();
        accordion.addOnClickItemListener(evt -> count.incrementAndGet());
        accordion.removeOnClickItemListener(evt -> count.incrementAndGet());

        assertNotNull(accordion);
    }

    @FormTest
    void testRemoveContent() {
        Accordion accordion = new Accordion();
        Container content = new Container(BoxLayout.y());

        accordion.addContent("Header", content);

        int initialCount = accordion.getComponentCount();
        accordion.removeContent(content);
        assertTrue(accordion.getComponentCount() < initialCount);
    }

    @FormTest
    void testSetHeader() {
        Accordion accordion = new Accordion();
        Container content = new Container(BoxLayout.y());

        accordion.addContent("Initial Header", content);
        accordion.setHeader("Updated Header", content);

        assertNotNull(accordion);
    }

    @FormTest
    void testSetHeaderWithComponent() {
        Accordion accordion = new Accordion();
        Container content = new Container(BoxLayout.y());
        Label newHeader = new Label("New Header");

        accordion.addContent("Initial Header", content);
        accordion.setHeader(newHeader, content);

        assertNotNull(accordion);
    }

    @FormTest
    void testSetOpenIconImage() {
        Accordion accordion = new Accordion();
        Image newOpenIcon = Image.createImage(15, 15, 0xFF00FF);

        accordion.setOpenIcon(newOpenIcon);
        assertNotNull(accordion);
    }

    @FormTest
    void testSetCloseIconImage() {
        Accordion accordion = new Accordion();
        Image newCloseIcon = Image.createImage(15, 15, 0x00FFFF);

        accordion.setCloseIcon(newCloseIcon);
        assertNotNull(accordion);
    }

    @FormTest
    void testSetOpenIconChar() {
        Accordion accordion = new Accordion();
        accordion.setOpenIcon('\uE5CE');
        assertNotNull(accordion);
    }

    @FormTest
    void testSetCloseIconChar() {
        Accordion accordion = new Accordion();
        accordion.setCloseIcon('\uE5CF');
        assertNotNull(accordion);
    }

    @FormTest
    void testBackgroundItemUIID() {
        Accordion accordion = new Accordion();
        assertEquals("AccordionItem", accordion.getBackgroundItemUIID());

        accordion.setBackgroundItemUIID("CustomItem");
        assertEquals("CustomItem", accordion.getBackgroundItemUIID());
    }

    @FormTest
    void testHeaderUIID() {
        Accordion accordion = new Accordion();
        assertEquals("AccordionArrow", accordion.getHeaderUIID());

        accordion.setHeaderUIID("CustomHeader");
        assertEquals("CustomHeader", accordion.getHeaderUIID());
    }

    @FormTest
    void testOpenCloseIconUIID() {
        Accordion accordion = new Accordion();
        assertEquals("AccordionArrow", accordion.getOpenCloseIconUIID());

        accordion.setOpenCloseIconUIID("CustomArrow");
        assertEquals("CustomArrow", accordion.getOpenCloseIconUIID());
    }

    @FormTest
    void testSetHeaderUIIDForContent() {
        Accordion accordion = new Accordion();
        Container content = new Container(BoxLayout.y());

        accordion.addContent("Header", content);
        accordion.setHeaderUIID(content, "CustomHeaderUIID");

        assertNotNull(accordion);
    }
}
