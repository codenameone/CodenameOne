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
import com.codename1.ui.Container;
import com.codename1.ui.Form;
import com.codename1.ui.Painter;
import com.codename1.ui.Sheet;
import com.codename1.ui.events.ActionEvent;
import com.codename1.ui.events.ActionListener;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.table.DataGrid;
import com.codename1.ui.table.DefaultTableModel;
import com.codename1.util.Linkify;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class Phase1cComponentsTest extends UITestBase {

    private static final class Counter implements ActionListener {
        int count;

        @Override
        public void actionPerformed(ActionEvent evt) {
            count++;
        }
    }

    @Test
    void paginatorItemsUseEllipsis() {
        assertArrayEquals(new int[]{0, 1, 2, 3, 4}, Paginator.pageItems(2, 5, 1));
        assertArrayEquals(new int[]{0, -1, 4, 5, 6, -1, 19}, Paginator.pageItems(5, 20, 1));
        assertArrayEquals(new int[]{0, 1, -1, 19}, Paginator.pageItems(0, 20, 1));
        assertArrayEquals(new int[]{0}, Paginator.pageItems(0, 1, 1));
    }

    @FormTest
    void paginatorFiresOnPageChange() {
        Paginator p = new Paginator(10);
        Counter c = new Counter();
        p.addActionListener(c);
        p.selectPage(3);
        assertEquals(3, p.getPage());
        p.selectPage(3);
        p.selectPage(99);
        assertEquals(9, p.getPage());
        assertEquals(2, c.count);
        p.setPageCount(4);
        assertEquals(3, p.getPage());
        p.setCompact(true);
        assertEquals(3, p.getComponentCount());
    }

    @FormTest
    void dataGridPages() {
        Object[][] data = new Object[25][];
        for (int i = 0; i < data.length; i++) {
            data[i] = new Object[]{Integer.valueOf(i)};
        }
        DataGrid grid = new DataGrid(new DefaultTableModel(new String[]{"N"}, data));
        assertEquals(25, grid.getRowCount());
        assertEquals(1, grid.getPageCount());
        grid.setPageSize(10);
        assertEquals(10, grid.getRowCount());
        assertEquals(3, grid.getPageCount());
        assertEquals(25, grid.getTotalRowCount());
        grid.setPage(2);
        assertEquals(5, grid.getRowCount());
        assertEquals(20, grid.getModelRow(0));
        grid.setPage(7);
        assertEquals(2, grid.getPage());
        grid.setPageSize(0);
        assertEquals(25, grid.getRowCount());
    }

    @Test
    void linkifyFindsLinks() {
        String t = "See HTTPS://Example.com/a, write to bob.smith@mail.example.org. Call +1 (555) 123-4567 or www.codenameone.com! Pi is 3.14159265.";
        List<Linkify.Link> links = Linkify.find(t);
        assertEquals(4, links.size());
        assertEquals("HTTPS://Example.com/a", links.get(0).getText());
        assertEquals(Linkify.URL, links.get(0).getType());
        assertEquals("mailto:bob.smith@mail.example.org", links.get(1).getUri());
        assertEquals(Linkify.PHONE, links.get(2).getType());
        assertEquals("tel:+15551234567", links.get(2).getUri());
        assertEquals("https://www.codenameone.com", links.get(3).getUri());
        assertEquals(0, Linkify.find("file.txt and a@b and 12345").size());
        assertEquals(1, Linkify.find(t, Linkify.EMAIL).size());
    }

    @Test
    void linkifySkipsDatesTimesAndAddresses() {
        assertEquals(0, Linkify.find("Meet 2026-12-02 10:30 sharp", Linkify.PHONE).size());
        assertEquals(0, Linkify.find("Due 2026/12/02.", Linkify.PHONE).size());
        assertEquals(0, Linkify.find("Ping 192.168.100.200 now", Linkify.PHONE).size());
        assertEquals(1, Linkify.find("Call 555.123.4567 today", Linkify.PHONE).size());
        assertEquals(1, Linkify.find("Call 555-123-4567 today", Linkify.PHONE).size());
        assertEquals(1, Linkify.find("Call +44 20 7946 0958", Linkify.PHONE).size());
    }

    @FormTest
    void spanLabelAutoLinkUsesListener() {
        SpanLabel l = new SpanLabel("Mail me at a@example.com");
        l.setAutoLink(true);
        assertTrue(l.isAutoLink());
        final String[] got = new String[1];
        l.setLinkListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent evt) {
                got[0] = ((Linkify.Link) evt.getSource()).getUri();
            }
        });
        l.linkTapped();
        assertEquals("mailto:a@example.com", got[0]);
        l.setAutoLink(false);
        assertFalse(l.isAutoLink());
    }

    @FormTest
    void actionSheetBuildsItems() {
        Counter c = new Counter();
        Sheet s = new Sheet(null, "Photo");
        s.addAction("Share", c);
        s.addDestructiveAction("Delete", c);
        assertEquals(2, s.getActionCount());
        Container list = (Container) s.getContentPane().getComponentAt(0);
        // Unthemed, the parts fall back to UIIDs every theme defines.
        assertEquals("Button", list.getComponentAt(1).getUIID());
        java.util.Hashtable<String, Object> props = new java.util.Hashtable<String, Object>();
        props.put("ActionSheetDestructive.fgColor", "ff0000");
        com.codename1.ui.plaf.UIManager.getInstance().addThemeProps(props);
        Sheet themedSheet = new Sheet(null, "Photo");
        themedSheet.addAction("Share", c);
        themedSheet.addDestructiveAction("Delete", c);
        Container themed = (Container) themedSheet.getContentPane().getComponentAt(0);
        assertEquals("ActionSheetDestructive", themed.getComponentAt(1).getUIID());
        assertEquals("Button", themed.getComponentAt(0).getUIID());
        assertEquals("Cancel", s.getCancelText());
        s.show();
        assertEquals(2, s.getContentPane().getComponentCount());
        Sheet noCancel = new Sheet(null, "Photo");
        noCancel.addAction("Share", c);
        noCancel.setCancelText(null);
        noCancel.show();
        assertEquals(1, noCancel.getContentPane().getComponentCount());
    }

    @FormTest
    void splitButtonAndBreadcrumbs() {
        SplitButton sb = new SplitButton("Save");
        sb.addMenuAction("Save as", null);
        assertEquals(1, sb.getMenuActionCount());
        assertEquals("Save", sb.getMainButton().getText());

        Breadcrumbs b = new Breadcrumbs("Home", "Docs", "Invoices");
        assertEquals(5, b.getComponentCount());
        Counter c = new Counter();
        b.addActionListener(c);
        b.select(1);
        assertEquals("Docs", b.getSelectedItem());
        assertEquals(2, b.getItems().length);
        assertEquals(1, c.count);
        b.push("Reports");
        assertEquals(3, b.getItems().length);
    }

    @FormTest
    void bannerDismisses() {
        Form f = new Form(BoxLayout.y());
        Banner banner = new Banner("Offline");
        banner.addAction("Retry", null);
        banner.setDismissible(true);
        assertTrue(banner.isDismissible());
        Counter c = new Counter();
        banner.addDismissListener(c);
        f.add(banner);
        f.show();
        banner.dismiss();
        assertNull(banner.getParent());
        assertEquals(1, c.count);
    }

    @FormTest
    void confettiFallsAndEnds() {
        Confetti c = new Confetti(30, 400, 800, 42);
        assertEquals(30, c.getParticleCount());
        assertTrue(c.step(16));
        boolean alive = true;
        for (int i = 0; i < 400 && alive; i++) {
            alive = c.step(16);
        }
        assertFalse(alive);
        Form f = new Form(BoxLayout.y());
        f.show();
        Confetti b = Confetti.burst(f, 10);
        assertSame(b, f.getGlassPane());
        b.stop();
        assertTrue(b.isFinished());
        assertNotSame(b, f.getGlassPane());

        // Overlapping bursts: the first finishes while the second is on top.
        Painter original = f.getGlassPane();
        Confetti first = Confetti.burst(f, 10);
        Confetti second = Confetti.burst(f, 10);
        first.stop();
        assertSame(second, f.getGlassPane());
        second.stop();
        assertSame(original, f.getGlassPane());

        // And in the other order.
        first = Confetti.burst(f, 10);
        second = Confetti.burst(f, 10);
        second.stop();
        assertSame(first, f.getGlassPane());
        first.stop();
        assertSame(original, f.getGlassPane());
    }

    @FormTest
    void typewriterTypes() {
        TypewriterLabel t = new TypewriterLabel();
        t.setCharactersPerSecond(10);
        Counter c = new Counter();
        t.addCompletionListener(c);
        t.type("Hello");
        assertEquals("", t.getText());
        t.advance(250);
        assertEquals("He", t.getText());
        t.advance(1000);
        assertEquals("Hello", t.getText());
        assertFalse(t.isTyping());
        assertEquals(1, c.count);
        t.type("Again");
        t.skip();
        assertEquals("Again", t.getText());
    }

    @FormTest
    void typewriterSkipAtDefaultSpeedShowsEverything() {
        // skip() once advanced by a constant whose product with the default speed
        // overflowed a long and threw StringIndexOutOfBoundsException.
        TypewriterLabel t = new TypewriterLabel();
        t.type("Welcome back");
        t.skip();
        assertEquals("Welcome back", t.getText());
        assertFalse(t.isTyping());
    }

    @FormTest
    void animatedNumberCounts() {
        assertEquals("1249.50", AnimatedNumber.format(1249.5, 2));
        assertEquals("-3", AnimatedNumber.format(-2.6, 0));
        assertEquals("0", AnimatedNumber.format(-0.2, 0));
        AnimatedNumber n = new AnimatedNumber();
        n.setPrefix("$");
        n.setDuration(1000);
        n.setValue(100);
        n.advance(500);
        double mid = n.getDisplayedValue();
        assertTrue(mid > 50 && mid < 100, "eased past the middle: " + mid);
        n.advance(600);
        assertEquals("$100", n.getText());
        assertFalse(n.isCounting());
        n.setValueNow(7);
        assertEquals("$7", n.getText());
    }

    @FormTest
    void slideToConfirmNeedsTheEnd() {
        SlideToConfirm s = new SlideToConfirm("Slide to pay");
        Counter c = new Counter();
        s.addActionListener(c);
        s.dragTo(0.5f);
        s.release();
        assertFalse(s.isConfirmed());
        assertEquals(0f, s.getPosition(), 0f);
        s.dragTo(0.95f);
        s.release();
        assertTrue(s.isConfirmed());
        assertEquals(1, c.count);
        s.dragTo(0.1f);
        assertEquals(1f, s.getPosition(), 0f);
        s.reset();
        assertFalse(s.isConfirmed());
    }
}
