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
package com.codename1.ui;

import com.codename1.junit.FormTest;
import com.codename1.junit.UITestBase;
import com.codename1.ui.geom.Rectangle;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// A popup menu opens over its button, inside the window, and says what was picked.
class DialogPopupMenuTest extends UITestBase {
    @FormTest
    void theCurrentItemLiesOverTheButton() {
        Rectangle button = new Rectangle(100, 200, 80, 20);
        assertArrayEquals(new int[] {60, 160, 120, 90}, Dialog.popupMenuPosition(button, 120, 90, 400, 600, 50),
                "right edges level, the item's middle on the button's");
        assertArrayEquals(new int[] {60, 220, 120, 90}, Dialog.popupMenuPosition(button, 120, 90, 400, 600, -1),
                "with no current item, below the button");
        assertArrayEquals(new int[] {60, 220, 120, 230}, Dialog.popupMenuPosition(button, 120, 230, 400, 600, 215),
                "too tall to reach up, so below");
        assertArrayEquals(new int[] {830, 710, 160, 90},
                Dialog.popupMenuPosition(new Rectangle(950, 760, 40, 20), 160, 90, 1000, 800, -1),
                "pushed up and in at the window's corner");
        assertArrayEquals(new int[] {0, 0, 400, 600}, Dialog.popupMenuPosition(button, 900, 900, 400, 600, 10),
                "never larger than the window");
    }

    @FormTest
    void aMenuShownTwiceAnswersNullEachTimeItIsDismissed() {
        Form f = new Form("F", new BorderLayout());
        Button anchor = new Button("100%");
        f.add(BorderLayout.NORTH, anchor);
        f.show();
        final Dialog menu = new Dialog(BoxLayout.y());
        final Command pick = new Command("200%");
        final Button item = new Button(pick);
        menu.add(item);
        for (int i = 0; i < 2; i++) {
            Display.getInstance().callSerially(new Runnable() {
                @Override
                public void run() {
                    menu.getBackCommand().actionPerformed(new com.codename1.ui.events.ActionEvent(menu));
                    menu.actionCommandImpl(menu.getBackCommand());
                }
            });
            assertNull(menu.showPopupMenu(anchor, item), "showing " + i);
        }
        Display.getInstance().callSerially(new Runnable() {
            @Override
            public void run() {
                menu.actionCommandImpl(pick);
            }
        });
        assertSame(pick, menu.showPopupMenu(anchor, item));
    }

    /// A desktop message box puts its buttons in a trailing row, never the phone theme's
    /// edge-to-edge grid, and accents the default (Enter) button; Escape maps to cancel.
    @com.codename1.junit.EdtTest
    void desktopDialogButtonsAreATrailingRowWithAnAccentedDefault() {
        implementation.setDesktop(true);
        java.util.Hashtable<String, Object> t = new java.util.Hashtable<String, Object>();
        t.put("@dlgCommandGridBool", "true");
        t.put("RaisedButton.bgColor", "3366ff");
        com.codename1.ui.plaf.UIManager.getInstance().addThemeProps(t);
        try {
            Dialog d = new Dialog("Delete");
            Command cancel = new Command("Cancel");
            Command ok = new Command("Delete");
            d.placeButtonCommands(new Command[] {cancel, ok});
            d.setDefaultCommand(ok);
            Container area = commandArea(d);
            assertNotNull(area);
            assertTrue(area.getLayout() instanceof com.codename1.ui.layouts.FlowLayout, "a row, not a grid");
            assertEquals(Component.RIGHT, ((com.codename1.ui.layouts.FlowLayout) area.getLayout()).getAlign());
            Button last = (Button) area.getComponentAt(1);
            assertSame(ok, last.getCommand(), "the buttons keep the order they were given in");
            assertEquals("RaisedButton", last.getUIID(), "the default button is accented");
            assertNotEquals("RaisedButton", area.getComponentAt(0).getUIID());
        } finally {
            implementation.setDesktop(false);
        }
    }

    private static Container commandArea(Container c) {
        for (Component k : c) {
            if (k instanceof Container) {
                if ("DialogCommandArea".equals(k.getUIID())) {
                    return (Container) k;
                }
                Container f = commandArea((Container) k);
                if (f != null) {
                    return f;
                }
            }
        }
        return null;
    }

    @FormTest
    void aMenuTallerThanTheWindowScrolls() {
        Form f = new Form("F", new BorderLayout());
        Button anchor = new Button("100%");
        f.add(BorderLayout.NORTH, anchor);
        f.show();
        final Dialog menu = new Dialog("Choices", BoxLayout.y());
        final Button item = new Button(new Command("0"));
        menu.add(item);
        for (int i = 1; i < 200; i++) {
            menu.add(new Button("Item " + i));
        }
        final int[] height = new int[2];
        Display.getInstance().callSerially(new Runnable() {
            @Override
            public void run() {
                height[0] = menu.getContentPane().getHeight();
                height[1] = item.getHeight();
                menu.actionCommandImpl(menu.getBackCommand());
            }
        });
        menu.showPopupMenu(anchor, null);
        assertTrue(menu.getContentPane().isScrollableY(), "the later items are reached by scrolling");
        assertTrue(height[1] > 0 && height[0] <= f.getHeight());
    }

    @FormTest
    void aTitledMenuHasRoomForItsItems() {
        Form f = new Form("F", new BorderLayout());
        Button anchor = new Button("100%");
        f.add(BorderLayout.NORTH, anchor);
        f.show();
        final Dialog menu = new Dialog("Choices", BoxLayout.y());
        menu.add(new Button("One"));
        menu.add(new Button("Two"));
        final int[] got = new int[2];
        // it is placed as it shows, not before
        menu.addShowListener(new com.codename1.ui.events.ActionListener() {
            @Override
            public void actionPerformed(com.codename1.ui.events.ActionEvent evt) {
                got[0] = Display.getInstance().getDisplayHeight() - menu.getDialogStyle().getMarginTop()
                        - menu.getDialogStyle().getMarginBottom() - menu.getDialogStyle().getVerticalPadding();
                got[1] = menu.getTitleComponent().getOuterPreferredH() + menu.getContentPane().getOuterPreferredH();
                menu.actionCommandImpl(menu.getBackCommand());
            }
        });
        menu.showPopupMenu(anchor, null);
        assertTrue(got[1] > 0 && got[0] >= got[1], "room for " + got[1] + ", got " + got[0]);
    }

    @FormTest
    void aCommandBarBelowTheItemsDoesNotMoveThem() {
        assertEquals(topOfMenu(false), topOfMenu(true), "the item lies over the button either way");
    }

    private int topOfMenu(boolean bar) {
        Form f = new Form("F", BoxLayout.y());
        for (int i = 0; i < 40; i++) {
            f.add(new Button("Row " + i));
        }
        Button anchor = new Button("100%");
        f.add(anchor);
        f.show();
        final int[] shownAt = {-1};
        Dialog menu = new Dialog(BoxLayout.y()) {
            @Override
            public Command show(int top, int bottom, int left, int right, boolean includeTitle, boolean modal) {
                shownAt[0] = top;
                return null;
            }
        };
        Button item = new Button(new Command("200%"));
        menu.add(new Button("50%")).add(item);
        if (bar) {
            menu.placeButtonCommands(new Command[] {new Command("Cancel")});
        }
        menu.showPopupMenu(anchor, item);
        assertTrue(shownAt[0] > 0 && shownAt[0] < anchor.getAbsoluteY(), "over the button, at " + shownAt[0]);
        return shownAt[0];
    }

    /// A desktop message leaves the focus to the buttons, but one too long for its window can take
    /// it: a text area that cannot does not scroll.
    @FormTest
    void aLongDesktopMessageScrolls() {
        implementation.setDesktop(true);
        try {
            StringBuilder words = new StringBuilder();
            for (int i = 0; i < 4000; i++) {
                words.append("word ").append(i).append('\n');
            }
            TextArea t = Dialog.messageText(words.toString());
            assertTrue(!t.isFocusable(), "nor before it is laid out");
            Form f = new Form("F", new BorderLayout());
            f.add(BorderLayout.CENTER, t);
            f.show();
            f.revalidate();
            assertTrue(t.isScrollableY());
            t.setText("Short");
            f.revalidate();
            assertTrue(!t.isScrollableY() && !t.isFocusable());
        } finally {
            implementation.setDesktop(false);
        }
    }

    /// Stretched along an edge a dialog is as wide as its host, and so is its text: measured
    /// narrower it was given lines it does not have.
    @FormTest
    void aStretchedDialogIsAsTallAsItsTextAtTheHostsWidth() {
        new Form("Host").show();
        Dialog d = new Dialog("", new com.codename1.ui.layouts.BorderLayout());
        com.codename1.ui.TextArea text = new com.codename1.ui.TextArea(
                "one two three four five six seven eight nine ten eleven twelve thirteen fourteen", 1, 8);
        text.setGrowByContent(true);
        text.setGrowLimit(-1);
        d.add(com.codename1.ui.layouts.BorderLayout.CENTER, text);
        d.showStretched(com.codename1.ui.layouts.BorderLayout.SOUTH, false);
        try {
            d.revalidate();
            text.setShouldCalcPreferredSize(true);
            int needed = text.getOuterPreferredH();
            assertTrue(text.getHeight() + text.getStyle().getVerticalMargins() <= needed + 2,
                    text.getHeight() + " given to text " + needed + " tall");
        } finally {
            d.dispose();
        }
    }

    @FormTest
    void aMenuWhoseItemsWrapIsAsHighAsTheyAre() {
        Form f = new Form("F", new BorderLayout());
        Button anchor = new Button("100%");
        f.add(BorderLayout.NORTH, anchor);
        f.show();
        final Dialog menu = new Dialog(BoxLayout.y());
        StringBuilder words = new StringBuilder();
        for (int i = 0; i < 40; i++) {
            words.append("word ");
        }
        // narrower than the window, in which it needed fewer lines
        final TextArea item = new TextArea(words.toString());
        item.setEditable(false);
        item.setRows(2);
        item.setColumns(10);
        item.setGrowByContent(true);
        menu.add(item);
        final int[] got = new int[3];
        menu.addShowListener(new com.codename1.ui.events.ActionListener() {
            @Override
            public void actionPerformed(com.codename1.ui.events.ActionEvent evt) {
                got[0] = Display.getInstance().getDisplayHeight() - menu.getDialogStyle().getMarginTop()
                        - menu.getDialogStyle().getMarginBottom() - menu.getDialogStyle().getVerticalPadding();
                got[1] = menu.getTitleComponent().getOuterPreferredH() + menu.getContentPane().getOuterPreferredH();
                got[2] = item.getLines();
                menu.actionCommandImpl(menu.getBackCommand());
            }
        });
        menu.showPopupMenu(anchor, null);
        assertTrue(got[2] > 2, "it wraps: " + got[2]);
        assertTrue(got[0] >= got[1], got[0] + " for " + got[1]);
    }

    @FormTest
    void aMenuThatGrewToFillTheWindowKeepsNoMargins() {
        Form f = new Form("F", new BorderLayout());
        Button anchor = new Button("100%");
        f.add(BorderLayout.NORTH, anchor);
        f.show();
        final Dialog menu = new Dialog(BoxLayout.y());
        menu.add(new Button("One"));
        final int[] margins = new int[1];
        menu.addShowListener(new com.codename1.ui.events.ActionListener() {
            @Override
            public void actionPerformed(com.codename1.ui.events.ActionEvent evt) {
                margins[0] = menu.getDialogStyle().getVerticalMargins() + menu.getDialogStyle().getHorizontalMargins();
                menu.actionCommandImpl(menu.getBackCommand());
            }
        });
        menu.showPopupMenu(anchor, null);
        assertTrue(margins[0] > 0);
        Label big = new Label("Big");
        big.setPreferredSize(new com.codename1.ui.geom.Dimension(5000, 5000));
        menu.add(big);
        menu.showPopupMenu(anchor, null);
        assertEquals(0, margins[0], "inset by where the small one stood");
    }

    @FormTest
    void theApplicationsOwnBackCommandIsNoChoiceEither() {
        Form f = new Form("F", new BorderLayout());
        Button anchor = new Button("100%");
        f.add(BorderLayout.NORTH, anchor);
        f.show();
        final Dialog menu = new Dialog(BoxLayout.y());
        final Command cancel = new Command("Cancel");
        menu.setBackCommand(cancel);
        menu.add(new Button("One"));
        Display.getInstance().callSerially(new Runnable() {
            @Override
            public void run() {
                menu.cancel();
            }
        });
        assertNull(menu.showPopupMenu(anchor, null));
        Display.getInstance().callSerially(new Runnable() {
            @Override
            public void run() {
                menu.actionCommandImpl(cancel);
            }
        });
        assertSame(cancel, menu.showPopupMenu(anchor, null), "picked in the menu it is one");
    }

    @FormTest
    void theKeyboardStartsOnTheCurrentChoice() {
        Form f = new Form("F", new BorderLayout());
        Button anchor = new Button("100%");
        f.add(BorderLayout.NORTH, anchor);
        f.show();
        final Dialog menu = new Dialog(BoxLayout.y());
        final Button one = new Button("One");
        final Button two = new Button("Two");
        menu.add(one).add(two);
        final com.codename1.ui.Component[] on = new com.codename1.ui.Component[2];
        final int[] shown = new int[1];
        menu.addShowListener(new com.codename1.ui.events.ActionListener() {
            @Override
            public void actionPerformed(com.codename1.ui.events.ActionEvent evt) {
                on[shown[0]++] = menu.getFocused();
                menu.cancel();
            }
        });
        menu.showPopupMenu(anchor, two);
        menu.showPopupMenu(anchor, one);
        assertSame(two, on[0]);
        assertSame(one, on[1], "and again when the choice is another");
    }

    @FormTest
    void aChoiceMadeAfterACancelThatWasRefusedCounts() {
        assertEquals("One", cancelThenPick(false));
        assertNull(cancelThenPick(true), "the listener closed the menu itself");
    }

    private static String cancelThenPick(final boolean closes) {
        Form f = new Form("F", new BorderLayout());
        Button anchor = new Button("100%");
        f.add(BorderLayout.NORTH, anchor);
        f.show();
        final Dialog menu = new Dialog(BoxLayout.y());
        final Command back = new Command("Cancel");
        final Command one = new Command("One");
        menu.setBackCommand(back);
        menu.add(new Button(one));
        menu.addCommandListener(new com.codename1.ui.events.ActionListener() {
            @Override
            public void actionPerformed(com.codename1.ui.events.ActionEvent evt) {
                if (evt.getCommand() == back) {
                    evt.consume();
                    if (closes) {
                        menu.dispose();
                    }
                }
            }
        });
        Display.getInstance().callSerially(new Runnable() {
            @Override
            public void run() {
                menu.cancel();
                if (!closes) {
                    menu.actionCommandImpl(one);
                }
            }
        });
        Command picked = menu.showPopupMenu(anchor, null);
        return picked == null ? null : picked.getCommandName();
    }
}
