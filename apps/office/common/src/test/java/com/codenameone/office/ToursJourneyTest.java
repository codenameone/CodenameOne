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
package com.codenameone.office;

import com.codename1.testing.junit.CodenameOneTest;
import com.codename1.ui.Button;
import com.codename1.ui.Component;
import com.codename1.ui.Display;
import com.codename1.ui.Form;
import com.codename1.ui.Image;
import com.codename1.ui.layouts.BoxLayout;
import com.codenameone.office.commands.CommandBar;
import com.codenameone.office.commands.OfficeCommand;
import com.codenameone.office.model.OfficeFile;
import com.codenameone.office.model.PartKind;
import com.codenameone.office.ui.AppMenus;
import com.codenameone.office.ui.HelpGuides;
import com.codenameone.office.ui.HelpViewer;
import com.codenameone.office.ui.OfficeScreensTest;
import com.codenameone.office.ui.Tour;
import com.codenameone.office.ui.TourBanner;
import com.codenameone.office.ui.TourPlayer;
import com.codenameone.office.ui.Tours;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// The tours, the help viewer and the first-open offer, driven as a person drives them:
/// clicks on the callout's buttons and on the targets a step asks for, Escape, and the Help
/// menu's own entries.
@CodenameOneTest
public class ToursJourneyTest {
    private static OfficeApp app;

    @BeforeAll
    public static void start() throws Exception {
        OfficeScreensTest.installTheme();
        UserInput.onEdt(() -> {
            app = new OfficeApp();
            app.init(null);
            app.start();
        });
        UserInput.settle();
    }

    @AfterAll
    public static void restore() throws Exception {
        UserInput.onEdt(() -> com.codename1.ui.Toolbar.setGlobalToolbar(false));
        OfficeScreensTest.restoreMode();
    }

    private static Form open(final PartKind k) throws Exception {
        UserInput.onEdt(() -> app.open(null, new OfficeFile(k, "Tour " + k.getLabel())));
        UserInput.settle();
        return Display.getInstance().getCurrent();
    }

    // the first shown component with a name
    private static Component byName(String name) {
        for (Component c : UserInput.shown()) {
            if (name.equals(c.getName())) {
                return c;
            }
        }
        return null;
    }

    // Escape, delivered to the shown form as the port delivers a key
    private static void escape() {
        UserInput.onEdt(() -> {
            Form f = Display.getInstance().getCurrent();
            f.keyPressed(27);
            f.keyReleased(27);
        });
        UserInput.settle();
    }

    private static void clickOn(Component c) {
        int[] at = UserInput.centre(c);
        UserInput.click(at[0], at[1]);
    }

    private static void clickNamed(String name) {
        Component c = byName(name);
        assertNotNull(c, name + " is shown");
        clickOn(c);
    }

    // plays a whole tour with real clicks; every step must find its target
    private static List<String> playThrough(final Form f, final PartKind k) throws Exception {
        final TourPlayer[] p = new TourPlayer[1];
        UserInput.onEdt(() -> {
            TourPlayer.forget(Tours.id(k));
            p[0] = Tours.play(f, k, null);
        });
        UserInput.settle();
        assertNotNull(p[0], "the " + k + " editor has a tour");
        List<String> seen = new ArrayList<String>();
        int n = p[0].getTour().getSteps().size();
        for (int guard = 0; guard < 3 * n && p[0].isShowing(); guard++) {
            int i = p[0].getIndex();
            Tour.Step s = p[0].getTour().getSteps().get(i);
            if (seen.isEmpty() || !seen.get(seen.size() - 1).equals(s.getKey())) {
                seen.add(s.getKey());
                if (s.getDone() != null) {
                    shot(k.name() + "-tour-" + s.getKey());
                }
            }
            final Component[] found = new Component[1];
            UserInput.onEdt(() -> found[0] = TourPlayer.find(f, s.getAnchor()));
            assertNotNull(found[0], "step " + s.getKey() + " points at " + s.getAnchor() + "; the tour's target "
                    + p[0].getTarget() + " in " + (p[0].getTarget() == null ? null : p[0].getTarget().getComponentForm()));
            if (s.getDone() != null) {
                if (!s.getDone().met()) {
                    // the step asks for the target to be used: use it, and the tour moves on
                    clickOn(p[0].getTarget());
                    long until = System.currentTimeMillis() + 3000;
                    while (p[0].getIndex() == i && p[0].isShowing() && System.currentTimeMillis() < until) {
                        UserInput.settle();
                    }
                    assertTrue(p[0].getIndex() > i || !p[0].isShowing(),
                            "doing what step " + s.getKey() + " asks moves the tour on");
                } else {
                    UserInput.settle();
                }
            } else {
                clickNamed("tour.next");
                // a step that opens a panel or menu first shows once it is laid out
                long until = System.currentTimeMillis() + 3000;
                while (p[0].getIndex() == i && p[0].isShowing() && System.currentTimeMillis() < until) {
                    UserInput.settle();
                }
            }
        }
        assertFalse(p[0].isShowing(), "the tour ends after its last step: " + seen + " at " + p[0].getIndex());
        assertEquals(0, p[0].getSkipped(), k + " tour skipped a step whose target is missing: " + seen);
        // a step asking for what is already done (an inspector left open) moves on by itself
        for (Tour.Step s : p[0].getTour().getSteps()) {
            assertTrue(seen.contains(s.getKey()) || (s.getDone() != null && s.getDone().met()),
                    "step " + s.getKey() + " was shown: " + seen);
        }
        return seen;
    }

    @Test
    public void everyStepOfEveryTourFindsItsTarget() throws Exception {
        for (PartKind k : PartKind.values()) {
            Form f = open(k);
            playThrough(f, k);
        }
    }

    @Test
    public void nextBackEscapeResumeAndMissingTargets() throws Exception {
        final Form f = new Form("Tour", BoxLayout.y());
        final int[] clicks = new int[1];
        UserInput.onEdt(() -> {
            for (String n : new String[] {"a", "b", "c"}) {
                Button b = new Button(n);
                b.setName(n);
                b.addActionListener(e -> clicks[0]++);
                f.add(b);
            }
            f.show();
        });
        UserInput.settle();
        final Tour t = new Tour("tour.test", "Test")
                .step("one", "a", "One", "First")
                .step("gone", "missing", "Gone", "Its target is not on the form")
                .step("two", "b", "Two", "Press b").waitFor(() -> clicks[0] > 0)
                .step("three", "c", "Three", "Last");
        final TourPlayer[] p = new TourPlayer[1];
        UserInput.onEdt(() -> {
            TourPlayer.forget("tour.test");
            p[0] = TourPlayer.resume(f, t);
        });
        UserInput.settle();
        assertEquals(0, p[0].getIndex());
        assertEquals("One", ((com.codename1.ui.Label) byName("tour.title")).getText());
        shot("engine-step-one");
        spotlight(f, p[0]);
        clickNamed("tour.next");
        assertEquals(2, p[0].getIndex(), "the step with no target is passed over");
        assertEquals(1, p[0].getSkipped());
        clickNamed("tour.back");
        assertEquals(0, p[0].getIndex(), "Back passes over it too");
        clickNamed("tour.next");
        // a waiting step moves on when its target is used, through the dimmed glass
        clickNamed("b");
        assertEquals(1, clicks[0], "the target takes the click while the tour is up");
        assertEquals(3, p[0].getIndex(), "the waiting step moved on by itself");
        escape();
        assertFalse(p[0].isShowing(), "Escape ends the tour");
        assertNull(byName(TourPlayer.CALLOUT), "the callout is gone");
        assertEquals(3, TourPlayer.remembered("tour.test"), "the step it was left at is remembered");
        UserInput.onEdt(() -> p[0] = TourPlayer.resume(f, t));
        UserInput.settle();
        assertEquals(3, p[0].getIndex(), "it resumes where it was left");
        clickNamed("tour.skip");
        assertFalse(p[0].isShowing(), "Skip ends it");
        UserInput.onEdt(() -> p[0] = TourPlayer.resume(f, t));
        UserInput.settle();
        clickNamed("tour.next");
        assertFalse(p[0].isShowing(), "Done after the last step ends it");
        UserInput.onEdt(() -> p[0] = TourPlayer.resume(f, t));
        UserInput.settle();
        assertEquals(0, p[0].getIndex(), "a finished tour starts again from the top");
        UserInput.onEdt(() -> p[0].exit());
    }

    @Test
    public void helpMenuOpensTheViewerAndSearchFindsAGuide() throws Exception {
        final Form f = open(PartKind.SHEET);
        final boolean[] ran = new boolean[1];
        UserInput.onEdt(() -> ran[0] = AppMenus.of(f).invoke("Help/Quantum Office Help"));
        UserInput.settle();
        assertTrue(ran[0], "Help has Quantum Office Help: " + AppMenus.of(f).paths());
        assertNotNull(byName(HelpViewer.NAME), "the help panel is shown");
        assertNotNull(byName("docTitle"), "beside the document, not in place of it");
        final List<HelpGuides.Guide> found = new ArrayList<HelpGuides.Guide>();
        UserInput.onEdt(() -> found.addAll(HelpViewer.current(f).find("CHART")));
        UserInput.settle();
        assertFalse(found.isEmpty(), "search finds a guide");
        assertEquals("sheet.charts", found.get(0).getId(), "the open editor's guide comes first");
        shot("help-search-chart");
        clickNamed("help.guide:sheet.charts");
        assertNotNull(byName("help.step"), "the guide's steps are shown");
        shot("help-guide-charts");
        clickNamed("help.showMe");
        UserInput.settle();
        assertNull(HelpViewer.current(f), "Show me closes the panel");
        TourPlayer p = TourPlayer.current(f);
        assertNotNull(p, "Show me plays the tour");
        assertEquals("chart", p.getTour().getSteps().get(p.getIndex()).getKey(), "at the guide's step");
        shot("help-showme-chart");
        escape();
        assertTrue(AppMenus.of(f).paths().contains("Help/Quantum Sheets Tour"), "Help lists the editor's tour");
        assertTrue(AppMenus.of(f).paths().contains("Help/Guides/Make a chart"), "every guide is a menu entry");
        UserInput.onEdt(() -> AppMenus.of(f).invoke("Help/What's New..."));
        UserInput.settle();
        assertNotNull(byName("help.new:deck.animate"), "What's New lists the new features");
        escape();
        assertNull(HelpViewer.current(f), "Escape closes the panel");
    }

    @Test
    public void everyGuideNamesRealCommandsAndARealTourStep() throws Exception {
        for (PartKind k : PartKind.values()) {
            Form f = open(k);
            CommandBar bar = Tours.barOf(f);
            assertNotNull(bar, k + " has a command bar");
            Set<String> ids = new HashSet<String>();
            for (OfficeCommand c : bar.getCommands().all()) {
                ids.add(c.getId());
            }
            Tour t = Tours.forKind(k, f, bar);
            for (HelpGuides.Guide g : HelpGuides.all()) {
                if (g.getKind() != null && g.getKind() != k) {
                    continue;
                }
                for (String id : g.getCommands()) {
                    assertTrue(ids.contains(id), "guide " + g.getId() + " names " + id + ", which " + k + " lacks");
                }
                assertTrue(t.indexOf(g.getTourStep()) >= 0, "guide " + g.getId() + " shows step "
                        + g.getTourStep() + ", which the " + k + " tour lacks");
            }
        }
    }

    @Test
    public void theFirstOpenOffersTheTourOnce() throws Exception {
        UserInput.onEdt(() -> TourBanner.reset(PartKind.DRAWING));
        open(PartKind.DRAWING);
        assertNotNull(byName(TourBanner.NAME), "the first open offers the tour");
        assertNotNull(byName("art.select"), "the editor works under the banner");
        shot("first-open-banner");
        clickNamed(TourBanner.NAME + ".dismiss");
        assertNull(byName(TourBanner.NAME), "Not now takes it away");
        open(PartKind.DRAWING);
        assertNull(byName(TourBanner.NAME), "the next open does not offer it again");
        UserInput.onEdt(() -> TourBanner.reset(PartKind.DRAWING));
        Form f = open(PartKind.DRAWING);
        clickNamed(TourBanner.NAME + ".start");
        UserInput.settle();
        TourPlayer p = TourPlayer.current(f);
        assertNotNull(p, "Take the tour starts it");
        assertTrue(p.isShowing());
        escape();
    }

    // Keynote's coach mark: the whole window dimmed, the title bar too; the target left
    // bright inside a rounded hole; and the callout pointing at it with an arrow in its own
    // colour, its rounded corners dimmed like the rest rather than left as white squares
    private static void spotlight(Form f, TourPlayer p) {
        final int w = Display.getInstance().getDisplayWidth();
        int[] px = UserInput.snapshot();
        Component target = p.getTarget();
        Component callout = byName(TourPlayer.CALLOUT);
        assertNotNull(callout);
        int pad = Display.getInstance().convertToPixels(1);
        int hx = target.getAbsoluteX() - pad;
        int hy = target.getAbsoluteY() - pad;
        // the title bar is the form's: dimmed like the rest of the window
        Component titleArea = f.getTitleArea();
        int tx = titleArea.getAbsoluteX() + titleArea.getWidth() - 4;
        int ty = titleArea.getAbsoluteY() + titleArea.getHeight() / 2;
        assertTrue(lum(px[ty * w + tx]) < 200, "the title bar is dimmed: " + Integer.toHexString(px[ty * w + tx]));
        // the very corner of the hole is outside its rounding, so dimmed (where it is on screen)
        assertTrue(hx < 0 || hy < 0 || lum(px[(hy + 1) * w + hx + 1]) < lum(px[(target.getAbsoluteY() + target.getHeight() / 2) * w
                + target.getAbsoluteX() + 4]), "the hole is rounded");
        int[] a = TourPlayer.arrow(callout.getAbsoluteX(), callout.getAbsoluteY(), callout.getWidth(),
                callout.getHeight(), new int[] {hx, hy, target.getWidth() + 2 * pad, target.getHeight() + 2 * pad},
                Display.getInstance().convertToPixels(1.5f), Display.getInstance().convertToPixels(2.5f));
        assertTrue(a.length == 6, "the callout faces its target");
        int ay = (a[1] + a[5]) / 2;
        int bg = callout.getStyle().getBgColor() & 0xffffff;
        assertEquals(Integer.toHexString(bg), Integer.toHexString(px[ay * w + a[4]] & 0xffffff),
                "an arrow in the callout's colour points at the target");
        int cx = callout.getAbsoluteX();
        int cy = callout.getAbsoluteY() + callout.getHeight() - 1;
        assertTrue(lum(px[cy * w + cx]) < 200, "the callout's rounded corner is not a white square: "
                + Integer.toHexString(px[cy * w + cx]));
    }

    private static int lum(int p) {
        return (((p >> 16) & 0xff) + ((p >> 8) & 0xff) + (p & 0xff)) / 3;
    }

    private static void shot(String name) throws Exception {
        String dir = System.getProperty("journey.out");
        if (dir == null) {
            return;
        }
        final Form f = Display.getInstance().getCurrent();
        final int w = Display.getInstance().getDisplayWidth();
        final int h = Display.getInstance().getDisplayHeight();
        final int[][] px = new int[1][];
        UserInput.onEdt(() -> {
            Image img = Image.createImage(w, h, 0xff000000);
            f.paintComponent(img.getGraphics(), true);
            px[0] = img.getRGB();
        });
        java.awt.image.BufferedImage b = new java.awt.image.BufferedImage(w, h,
                java.awt.image.BufferedImage.TYPE_INT_ARGB);
        b.setRGB(0, 0, w, h, px[0], 0, w);
        javax.imageio.ImageIO.write(b, "png", new java.io.File(dir, name + ".png"));
    }
}
