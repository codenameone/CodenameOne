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
import com.codename1.ui.Component;
import com.codename1.ui.Display;
import com.codename1.ui.Form;
import com.codename1.ui.plaf.Border;
import com.codenameone.office.model.PartKind;
import com.codenameone.office.ui.Appearance;
import com.codenameone.office.ui.KeyButton;
import com.codenameone.office.ui.OfficeScreensTest;
import java.util.LinkedHashSet;
import java.util.Set;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Full keyboard access, as a Mac offers it: Tab walks the home screen's places and cards
/// and an editor's toolbar, the focused control shows a ring in both themes, and a click
/// on a toolbar button leaves the focus in the document.
@CodenameOneTest
public class KeyboardAccessJourneyTest {
    private static final int TAB = 9;
    private static OfficeApp app;

    @BeforeAll
    public static void start() throws Exception {
        OfficeScreensTest.installTheme();
        UserInput.onEdt(() -> {
            app = new OfficeApp();
            app.init(null);
            app.start();
            app.showFiles();
        });
        UserInput.settle();
    }

    @AfterAll
    public static void restore() throws Exception {
        UserInput.onEdt(() -> com.codename1.ui.Toolbar.setGlobalToolbar(false));
        OfficeScreensTest.restoreMode();
    }

    private static Set<String> tabThrough(int presses) throws Exception {
        Set<String> reached = new LinkedHashSet<String>();
        for (int i = 0; i < presses; i++) {
            UserInput.key(TAB);
            Component f = Display.getInstance().getCurrent().getFocused();
            if (f != null) {
                reached.add(f.getName() == null ? f.getUIID() : f.getName());
                if (f instanceof KeyButton && f.getParent() != null && f.getParent().getLeadComponent() == f) {
                    reached.add("card:" + f.getParent().getUIID());
                }
            }
        }
        return reached;
    }

    @Test
    public void tabWalksTheHomeScreen() throws Exception {
        assertTrue(Display.getInstance().isDesktop(), "Tab is a desktop convention");
        Set<String> reached = tabThrough(40);
        boolean place = false;
        for (String s : reached) {
            place |= s.startsWith("place.");
        }
        assertTrue(place, "a place in the sidebar: " + reached);
        assertTrue(reached.contains("home.settings"), "Settings: " + reached);
        // a card's focus is its lead, reported under the card's style
        assertTrue(reached.contains("card:TemplateCard") || reached.contains("TemplateCard"),
                "a template card: " + reached);
    }

    @Test
    public void tabReachesTheToolbarAndAClickLeavesTheFocusAlone() throws Exception {
        UserInput.onEdt(() -> app.newFile(PartKind.DOCUMENT));
        UserInput.settle();
        Set<String> reached = tabThrough(80);
        boolean tool = false;
        for (String s : reached) {
            tool |= "Tool".equals(s) || s.startsWith("topbar.");
        }
        assertTrue(tool, "a toolbar button: " + reached);
        // a click on a tool keeps the focus where it was, so the selection stays in the text
        final Component[] tools = new Component[1];
        for (Component c : UserInput.shown()) {
            if (c instanceof KeyButton && "Tool".equals(c.getUIID())) {
                tools[0] = c;
                break;
            }
        }
        assertNotNull(tools[0]);
        Form form = Display.getInstance().getCurrent();
        // the focus somewhere other than the tool, then a click on the tool
        UserInput.onEdt(() -> form.setFocused(null));
        int[] at = UserInput.centre(tools[0]);
        Component before = form.getFocused();
        UserInput.click(at[0], at[1]);
        assertTrue(form.getFocused() == before || form.getFocused() != tools[0],
                "a click moved the focus onto the tool");
        UserInput.onEdt(() -> app.showFiles());
        UserInput.settle();
    }

    @Test
    public void theFocusRingShowsInBothThemes() throws Exception {
        for (final int mode : new int[] {Appearance.LIGHT, Appearance.DARK}) {
            final Border[] b = new Border[2];
            UserInput.onEdt(() -> {
                Appearance.setMode(mode);
                for (String uiid : new String[] {"Tool", "NavItem", "BarIcon", "Button", "FileCard"}) {
                    KeyButton k = new KeyButton("x", uiid);
                    b[0] = k.getUnselectedStyle().getBorder();
                    b[1] = k.getSelectedStyle().getBorder();
                    assertNotNull(b[1], uiid);
                    assertNotSame(b[0], b[1], uiid + " has no focus ring");
                    assertTrue(!b[1].isEmptyBorder(), uiid + " ring is empty");
                }
            });
        }
        UserInput.onEdt(() -> Appearance.setMode(Appearance.LIGHT));
    }

    /// Screens for review, not assertions: the ring on the home screen and an
    /// explained failure, in each theme (target/shell, or office.shell.shots).
    @Test
    public void screensForReview() throws Exception {
        for (final int mode : new int[] {Appearance.LIGHT, Appearance.DARK}) {
            final String name = mode == Appearance.DARK ? "dark" : "light";
            UserInput.onEdt(() -> {
                Appearance.setMode(mode);
                app.showFiles();
            });
            UserInput.settle();
            tabThrough(4);
            WindowShellTest.shot("focus-" + name);
            com.codename1.ui.CN.callSerially(() -> com.codenameone.office.commands.Trouble.show("Cannot open",
                    new java.io.IOException("Cannot read the spreadsheet: it has more cells than a workbook "
                            + "is read with, 1000000; see Workbook.setCellLimit")));
            UserInput.settle();
            WindowShellTest.shot("trouble-" + name);
            UserInput.onEdt(() -> {
                if (Display.getInstance().getCurrent() instanceof com.codename1.ui.Dialog) {
                    ((com.codename1.ui.Dialog) Display.getInstance().getCurrent()).dispose();
                }
            });
            UserInput.settle();
        }
        UserInput.onEdt(() -> Appearance.setMode(Appearance.LIGHT));
    }
}
