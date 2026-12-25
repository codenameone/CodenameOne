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

package com.codename1.designimport;

import java.io.File;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import javax.swing.JPanel;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;

/// Holds the forms made from ordinary HTML pages to the browser's own layout: every text and
/// every painted box of every page is where Chrome puts it, measured on the compiled form.
class HtmlLayoutTest {
    /// How far, in dp, a component may be from its element.
    private static final double SLACK = 6;

    @BeforeAll
    static void init() {
        if (!com.codename1.ui.Display.isInitialized()) {
            com.codename1.ui.Display.init(new JPanel());
        }
    }

    @Test
    void aWeekPlannerIsLaidOutAsChromeDoes(@TempDir Path tmp) throws Exception {
        laidOutAsChromeDoes("week", 4, tmp);
    }

    @Test
    void aFocusScreenIsLaidOutAsChromeDoes(@TempDir Path tmp) throws Exception {
        laidOutAsChromeDoes("focus", 3, tmp);
    }

    @Test
    void aPageWithAHeaderIsLaidOutAsChromeDoes(@TempDir Path tmp) throws Exception {
        laidOutAsChromeDoes("orders", 1, tmp);
    }

    /// Two things before the part of a row that grows, and two after it, all keep their place.
    @Test
    void aRowKeepsAllThatIsBesideWhatGrows(@TempDir Path tmp) throws Exception {
        laidOutAsChromeDoes("chat", 1, tmp);
    }

    /// A page taller than the phone is reached by scrolling, whatever lays it out.
    @Test
    void aGridThatFillsTheScreenScrolls() throws Exception {
        Preview p = preview("../tall/grid.html");
        assertTrue(scroller(p, "Card 10").contains(saying(p, "Card 1")));
    }

    /// Beside a menu, which stays where it is.
    @Test
    void aPaneBesideAMenuScrolls() throws Exception {
        Preview p = preview("../tall/panes.html");
        com.codename1.ui.Container pane = scroller(p, "Card 10");
        assertTrue(pane.contains(saying(p, "Card 1")));
        assertFalse(pane.contains(saying(p, "Files")));
    }

    /// What keeps to the bottom of the page is all there is of it, so on a phone too low for it
    /// that is what scrolls.
    @Test
    void contentAtTheBottomScrollsOnALowerPhone() throws Exception {
        Preview p = preview("../tall/end.html");
        double dp = com.codename1.ui.CN.convertToPixels(100f) * StyleStage.MM_PER_DP / 100;
        p.snapshot((int) Math.round(390 * dp), (int) Math.round(844 * dp));
        com.codename1.ui.Component end = saying(p, "Card 6");
        assertEquals(844 - 24 - 50, (end.getAbsoluteY() + end.getHeight() / 2.0) / dp, 4);
        p.snapshot((int) Math.round(390 * dp), (int) Math.round(400 * dp));
        com.codename1.ui.Container c = saying(p, "Card 6").getParent();
        while (c != null && !c.isScrollableY()) {
            c = c.getParent();
        }
        assertTrue(c != null, "nothing scrolls");
        assertTrue(c.getScrollDimension().getHeight() > c.getHeight() && c.contains(saying(p, "Card 1")));
    }

    /// What stays at the top and the bottom of a page may not cover what is between them, nor may
    /// what is between them be something that does not scroll.
    @Test
    void allOfAPageIsReachedOnALowerPhone() throws Exception {
        for (String page : new String[]{"index.html", "done.html", "../orders/index.html", "../tall/free.html",
            "../tall/layers.html", "../tall/margins.html", "../tall/narrow.html", "../tall/center.html"}) {
            Reach.everything(service(page).getSession());
        }
    }

    /// What takes the height a page leaves is as wide as it is in the page.
    @Test
    void whatGrowsInAColumnKeepsItsWidth() throws Exception {
        assertEquals(16 + 14, left("../tall/margins.html"), 3);
        assertEquals(45 + 14, left("../tall/narrow.html"), 3);
    }

    private static double left(String page) throws Exception {
        Preview p = preview(page);
        double dp = com.codename1.ui.CN.convertToPixels(100f) * StyleStage.MM_PER_DP / 100;
        p.hideScrollBars();
        p.snapshot((int) Math.round(390 * dp), (int) Math.round(844 * dp));
        return saying(p, "Card 1").getAbsoluteX() / dp;
    }

    /// A bar whose tabs share its width around a button of a fixed one: every tab is a component
    /// of the bar, about where the browser has it.
    @Test
    void everyTabOfABarStays() throws Exception {
        Preview p = preview("../tabs/index.html");
        double dp = com.codename1.ui.CN.convertToPixels(100f) * StyleStage.MM_PER_DP / 100;
        p.snapshot((int) Math.round(390 * dp), (int) Math.round(844 * dp));
        String[] tabs = {"Home", "Search", "Add", "Orders", "Profile"};
        com.codename1.ui.Container bar = saying(p, tabs[0]).getParent();
        for (int i = 0; i < tabs.length; i++) {
            com.codename1.ui.Component c = saying(p, tabs[i]);
            assertTrue(bar == c.getParent(), tabs[i] + " is not in the bar");
            assertEquals(390 * (i + 0.5) / tabs.length, (c.getAbsoluteX() + c.getWidth() / 2.0) / dp, 10, tabs[i]);
        }
    }

    /// The one container that scrolls to `words`, which are under the edge of the screen.
    private static com.codename1.ui.Container scroller(Preview p, String words) {
        double dp = com.codename1.ui.CN.convertToPixels(100f) * StyleStage.MM_PER_DP / 100;
        int height = (int) Math.round(844 * dp);
        p.snapshot((int) Math.round(390 * dp), height);
        com.codename1.ui.Component end = saying(p, words);
        assertTrue(end.getAbsoluteY() > height, words + " at " + end.getAbsoluteY() + " of " + height);
        com.codename1.ui.Container scrolls = null;
        for (com.codename1.ui.Container c = end.getParent(); c != null; c = c.getParent()) {
            if (c.isScrollableY()) {
                assertEquals(null, scrolls, "one container scrolls, not one in another");
                scrolls = c;
            }
        }
        assertTrue(scrolls != null, "nothing scrolls to " + words);
        assertTrue(scrolls.getAbsoluteY() + scrolls.getScrollDimension().getHeight() >= end.getAbsoluteY() + end.getHeight());
        return scrolls;
    }

    private static com.codename1.ui.Component saying(Preview p, String words) {
        for (com.codename1.ui.Component c : p.components.values()) {
            String said = c instanceof com.codename1.ui.Label ? ((com.codename1.ui.Label) c).getText()
                    : c instanceof com.codename1.components.SpanLabel ? ((com.codename1.components.SpanLabel) c).getText() : null;
            if (words.equals(said)) {
                return c;
            }
        }
        throw new AssertionError("no component says " + words);
    }

    /// The pages leave free height, have rows with a part that grows, and equal parts.
    @Test
    void whatTheUserSetsIsKept() throws Exception {
        for (String page : new String[]{"index.html", "done.html", "../chat/index.html", "../orders/index.html"}) {
            assertTrue(UserSettings.areKept(service(page)) > 20, page);
        }
    }

    /// A heading was a node with its text in it, and what was set for it then is its text's now.
    @Test
    void whatWasSavedForAHeadingIsItsTexts() throws Exception {
        DesignImportService service = service("done.html");
        DNode text = said(service.getSession().variants.get(0).root, "One less thing");
        // A layer with no id of its own has the number of its place, and the element was before its text.
        service.getSession().override("n" + (Integer.parseInt(text.id.substring(1)) - 1)).uiid = "Heading";
        assertEquals(Boolean.TRUE, service.call("run", null).get("success"));
        assertEquals("Heading", said(service.getSession().variants.get(0).root, "One less thing").uiid);
    }

    /// The text's own settings are used and the heading's added to them.
    @Test
    void whatWasSavedForAHeadingIsAddedToItsTexts() throws Exception {
        DesignImportService service = service("done.html");
        DNode text = said(service.getSession().variants.get(0).root, "One less thing");
        service.getSession().override("n" + (Integer.parseInt(text.id.substring(1)) - 1)).uiid = "Heading";
        service.getSession().override(text.id).align = DNode.Align.RIGHT;
        assertEquals(Boolean.TRUE, service.call("run", null).get("success"));
        text = said(service.getSession().variants.get(0).root, "One less thing");
        assertEquals("Heading", text.uiid);
        assertEquals(DNode.Align.RIGHT, text.align);
    }

    private static DNode said(DNode n, String words) {
        if (words.equals(n.text)) {
            return n;
        }
        for (DNode c : n.children) {
            DNode d = said(c, words);
            if (d != null) {
                return d;
            }
        }
        return null;
    }

    private static Preview preview(String page) throws Exception {
        return Preview.build(service(page).getSession(), 390);
    }

    private static DesignImportService service(String page) throws Exception {
        Assumptions.assumeTrue(HtmlPrototypeReader.findChrome() != null, "no Chrome installed");
        DesignImportService service = new DesignImportService();
        Map<String, Object> open = new java.util.LinkedHashMap<String, Object>();
        open.put("path", new File(HtmlLayoutTest.class.getResource("orbit/week/" + page).toURI()).getPath());
        assertEquals(Boolean.TRUE, service.call("open", open).get("success"));
        assertEquals(Boolean.TRUE, service.call("run", null).get("success"));
        return service;
    }

    /// The page leaves its free height above the button, so a shorter phone takes it from there.
    @Test
    void theButtonKeepsToTheBottomOfAShorterPhone() throws Exception {
        double[] y = middles("index.html", "Add something");
        assertEquals(844 - 24 - 28, y[0], 4);
        assertEquals(667 - 24 - 28, y[1], 4);
    }

    /// With free height above it and below it, the text stays half way at any height.
    @Test
    void whatIsInTheMiddleStaysInTheMiddleOfAShorterPhone() throws Exception {
        double[] button = middles("done.html", "Back to the week");
        assertEquals(844 - 24 - 28, button[0], 4);
        assertEquals(667 - 24 - 28, button[1], 4);
        double[] heading = middles("done.html", "One less thing");
        assertEquals((844 - 667) / 2.0, heading[0] - heading[1], 4);
    }

    /// The same under a header, which makes the rest of the page a container of its own.
    @Test
    void theMiddleUnderAHeaderStaysThereOnAShorterPhone() throws Exception {
        double[] heading = middles("../orders/index.html", "Nothing here yet");
        assertEquals((844 - 667) / 2.0, heading[0] - heading[1], 4);
        double[] button = middles("../orders/index.html", "Order now");
        assertEquals(844 - 24 - 25, button[0], 4);
        assertEquals(667 - 24 - 25, button[1], 4);
    }

    /// What is alone under a header has all of the height there to be in the middle of.
    @Test
    void whatIsAloneUnderAHeaderIsInTheMiddle() throws Exception {
        double[] words = middles("../tall/center.html", "Nothing here yet");
        assertEquals(56 + (844 - 56) / 2.0 - 15, words[0], 6);
        assertEquals((844 - 667) / 2.0, words[0] - words[1], 4);
    }

    /// The vertical middle, in dp, of the component saying `words` on a phone 844 dp high and
    /// on one of 667.
    private static double[] middles(String page, String words) throws Exception {
        Preview p = preview(page);
        double dp = com.codename1.ui.CN.convertToPixels(100f) * StyleStage.MM_PER_DP / 100;
        double[] middle = new double[2];
        for (int i = 0; i < 2; i++) {
            p.snapshot((int) Math.round(390 * dp), (int) Math.round((i == 0 ? 844 : 667) * dp));
            com.codename1.ui.Component c = saying(p, words);
            middle[i] = (c.getAbsoluteY() + c.getHeight() / 2.0) / dp;
        }
        return middle;
    }

    /// Starting the browser is what an import waits for, so all the pages share one run of it.
    @Test
    void theBrowserStartsOnceForAllThePages(@TempDir Path tmp) throws Exception {
        String chrome = HtmlPrototypeReader.findChrome();
        Assumptions.assumeTrue(chrome != null && File.separatorChar == '/', "no Chrome, or no shell to count its starts with");
        File log = new File(tmp.toFile(), "starts");
        File counting = new File(tmp.toFile(), "chrome.sh");
        java.nio.file.Files.write(counting.toPath(), ("#!/bin/sh\necho start >> '" + log + "'\nexec '" + chrome + "' \"$@\"\n")
                .getBytes("UTF-8"));
        assertTrue(counting.setExecutable(true));
        String was = System.getProperty("designimport.chrome");
        System.setProperty("designimport.chrome", counting.getPath());
        try {
            List<List<Map<String, Object>>> pages = HtmlPrototypeReader.renderPages(
                    new File(HtmlLayoutTest.class.getResource("orbit/week").toURI()), true);
            assertEquals(4, pages.size());
            for (List<Map<String, Object>> widths : pages) {
                assertEquals(390, HtmlPrototypeReader.num(widths.get(0).get("w"), 0));
                assertEquals(1440, HtmlPrototypeReader.num(widths.get(1).get("w"), 0));
            }
            assertEquals(java.util.Collections.singletonList("start"), java.nio.file.Files.readAllLines(log.toPath()));
        } finally {
            if (was == null) {
                System.clearProperty("designimport.chrome");
            } else {
                System.setProperty("designimport.chrome", was);
            }
        }
    }

    private static void laidOutAsChromeDoes(String design, int screens, Path tmp) throws Exception {
        Assumptions.assumeTrue(HtmlPrototypeReader.findChrome() != null, "no Chrome installed");
        File pages = new File(HtmlLayoutTest.class.getResource("orbit/" + design).toURI());
        File project = PrototypeTest.project(tmp);
        File out = new File(tmp.toFile(), "out");
        // In a process of its own, as it is used: the display then has a phone's density.
        List<String> said = PrototypeTest.fork(new File(tmp.toFile(), "cli.log"), java.util.Arrays.asList(
                PrototypeTest.java(), "-cp", System.getProperty("java.class.path"),
                "com.codename1.designimport.DesignImportCli", "--prototype", design, "--project", project.getPath(),
                "--design", pages.getPath(), "--package", "com.example.shop", "--out", out.getPath()));
        assertEquals("exit 0", said.get(said.size() - 1), String.valueOf(said));
        PrototypeTest.compile(project);
        List<?> made = (List<?>) PrototypeTest.manifest(out).get("screens");
        assertEquals(screens, made.size());
        List<String> steps = new ArrayList<String>();
        for (Object s : made) {
            steps.add("rects");
            steps.add((String) ((Map<?, ?>) s).get("class"));
        }
        said = PrototypeTest.play(project, "com.example.shop.Prototype" + Text.pascal(design), steps.toArray(new String[0]));
        List<String> wrong = new ArrayList<String>();
        int at = 1;
        List<List<Map<String, Object>>> chrome = HtmlPrototypeReader.renderPages(pages, true);
        for (int i = 0; i < screens; i++) {
            List<String[]> have = new ArrayList<String[]>();
            for (; !said.get(at).startsWith("end"); at++) {
                have.add(said.get(at).split(" ", 9));
            }
            at++;
            String screen = (String) ((Map<?, ?>) made.get(i)).get("name");
            int[] checked = new int[2];
            java.awt.image.BufferedImage shot = javax.imageio.ImageIO.read(new File(out, (String) ((Map<?, ?>) made.get(i)).get("shot")));
            Map<String, Object> body = HtmlPrototypeReader.obj(chrome.get(i).get(0).get("root"));
            String paper = String.format("%06x", HtmlPrototypeReader.color(HtmlPrototypeReader.obj(body.get("s")).get("bg")) & 0xffffff);
            assertEquals(paper, pixel(shot, 0.3, 422), screen + ": the page's colour reaches the left edge of the picture");
            assertEquals(paper, pixel(shot, 389.6, 422), screen + ": and the right one");
            compare(body, have, shot, screen, checked, wrong);
            assertTrue(checked[0] >= 3 && checked[1] >= 1, screen + " has " + checked[0] + " texts and " + checked[1] + " boxes");
        }
        assertTrue(wrong.isEmpty(), wrong.size() + " elements are not where Chrome puts them:\n" + String.join("\n", wrong));
    }

    /// Checks one element of the page, and those in it, against the form's components.
    private static void compare(Map<String, Object> e, List<String[]> have, java.awt.image.BufferedImage shot, String screen,
            int[] checked, List<String> wrong) {
        Map<String, Object> s = HtmlPrototypeReader.obj(e.get("s"));
        double[] box = rect(e);
        int bg = HtmlPrototypeReader.color(s.get("bg"));
        if (!"body".equals(e.get("t")) && (bg >>> 24) != 0) {
            checked[1]++;
            String color = String.format("%06x", bg & 0xffffff);
            double best = Double.MAX_VALUE;
            String nearest = "nothing in that colour";
            String[] mineIs = null;
            for (String[] h : have) {
                if ("box".equals(h[0]) && h[5].equals(color)) {
                    double off = 0;
                    for (int i = 0; i < 4; i++) {
                        // The left, top, right and bottom edges.
                        double mine = i < 2 ? num(h, i) : num(h, i - 2) + num(h, i);
                        double its = i < 2 ? box[i] : box[i - 2] + box[i];
                        off = Math.max(off, Math.abs(mine - its));
                    }
                    if (off < best) {
                        best = off;
                        nearest = String.join(" ", h);
                        mineIs = h;
                    }
                }
            }
            if (best > SLACK) {
                wrong.add(screen + ": box " + show(box) + color + " (" + e.get("cls") + "), the form has " + nearest);
            } else {
                // Its colour fills it: two dp inside each edge, which is past a hairline border.
                double x = num(mineIs, 0);
                double y = num(mineIs, 1);
                double w = num(mineIs, 2);
                double h = num(mineIs, 3);
                String edges = pixel(shot, x + 2, y + h / 2) + " " + pixel(shot, x + w - 2.4, y + h / 2) + " "
                        + pixel(shot, x + w / 2, y + 2) + " " + pixel(shot, x + w / 2, y + h - 2.4);
                if (!edges.equals(color + " " + color + " " + color + " " + color)) {
                    wrong.add(screen + ": box " + nearest + " (" + e.get("cls") + ") is painted " + edges + " at its edges");
                }
            }
        }
        List<Object> runs = HtmlPrototypeReader.list(e.get("runs"));
        Map<String, Object> ink = HtmlPrototypeReader.obj(e.get("tb"));
        Object hint = e.get("ph");
        if (!runs.isEmpty() && ink != null || hint != null) {
            checked[0]++;
            StringBuilder words = new StringBuilder();
            for (Object r : runs) {
                words.append(HtmlPrototypeReader.obj(r).get("text"));
            }
            String t = hint == null ? words.toString().trim() : (String) hint;
            double[] at = hint == null ? rect(ink) : new double[]{box[0] + n(s, "pl") + n(s, "bl"), box[1], 0, box[3]};
            boolean centred = "center".equals(s.get("ta"));
            // As many lines as Chrome breaks it into.
            long lines = hint != null ? 1 : Math.round(HtmlPrototypeReader.num(ink.get("lines"), 1));
            boolean found = false;
            String nearest = "no such text";
            for (String[] h : have) {
                if ("text".equals(h[0]) && h[8].equals(t)) {
                    double dx = centred ? num(h, 0) + num(h, 2) / 2 - at[0] - at[2] / 2 : num(h, 0) - at[0];
                    double dy = num(h, 1) + num(h, 3) / 2 - at[1] - at[3] / 2;
                    nearest = String.join(" ", h);
                    found |= Math.abs(dx) <= SLACK && Math.abs(dy) <= SLACK && h[5].equals(String.valueOf(lines))
                            && h[7].equals(hint == null ? "text" : "hint")
                            && (hint == null || h[6].equals(String.format("%06x", HtmlPrototypeReader.color(e.get("phc")) & 0xffffff)));
                }
            }
            if (!found) {
                wrong.add(screen + ": text " + show(at) + lines + " \"" + t + "\", the form has " + nearest);
            }
        }
        for (Object c : HtmlPrototypeReader.list(e.get("ch"))) {
            compare(HtmlPrototypeReader.obj(c), have, shot, screen, checked, wrong);
        }
    }

    /// The colour of a shot at a place in dp.
    private static String pixel(java.awt.image.BufferedImage shot, double x, double y) {
        double dp = shot.getWidth() / 390.0;
        return String.format("%06x", shot.getRGB((int) (x * dp), (int) (y * dp)) & 0xffffff);
    }

    private static double num(String[] h, int i) {
        return Double.parseDouble(h[i + 1]);
    }

    private static double n(Map<String, Object> m, String k) {
        return HtmlPrototypeReader.num(m.get(k), 0);
    }

    private static double[] rect(Map<String, Object> m) {
        return new double[]{n(m, "x"), n(m, "y"), n(m, "w"), n(m, "h")};
    }

    private static String show(double[] r) {
        StringBuilder sb = new StringBuilder();
        for (double v : r) {
            sb.append(Math.round(v * 10) / 10.0).append(' ');
        }
        return sb.toString();
    }
}
