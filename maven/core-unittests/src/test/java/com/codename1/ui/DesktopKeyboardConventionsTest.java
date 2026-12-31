/*
 * Copyright (c) 2026, Codename One and/or its affiliates. All rights reserved.
 * DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
 * This code is free software; you can redistribute it and/or modify it
 * under the terms of the GNU General Public License version 2 only, as
 * published by the Free Software Foundation. Codename One designates this
 * particular file as subject to the "Classpath" exception as provided
 * by Codename One in the LICENSE file that accompanied this code.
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
import com.codename1.ui.events.ActionEvent;
import com.codename1.ui.events.ActionListener;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.plaf.UIManager;

import java.lang.reflect.Field;
import com.codename1.ui.geom.Dimension;

import java.util.Hashtable;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The keyboard conventions a desktop toolkit has and Codename One did not: Tab and Shift-Tab
 * move focus, and Escape cancels. The traversal order itself is old ({@code TabIterator},
 * {@code getNextComponent}); what is new is that a key is wired to it.
 *
 * <p>Every case here is also asserted in its mobile form, because the whole feature is gated on
 * {@code isDesktop()} and a gate nobody tests in both directions is not a gate.</p>
 */
class DesktopKeyboardConventionsTest extends UITestBase {

    /** Tab, as a port delivers it: the character code, not an AWT virtual key. */
    private static final int KEY_TAB = 9;

    /** Escape, likewise. */
    private static final int KEY_ESCAPE = 27;

    private Form threeButtonForm() {
        Form f = new Form("Keys", new BoxLayout(BoxLayout.Y_AXIS));
        f.add(new Button("One")).add(new Button("Two")).add(new Button("Three"));
        return f;
    }

    private Button button(Form f, int index) {
        return (Button) f.getContentPane().getComponentAt(index);
    }

    @FormTest
    void tabMovesFocusForwardOnDesktop() {
        implementation.setDesktop(true);
        Form f = threeButtonForm();
        f.show();
        DisplayTest.flushEdt();

        f.setFocused(button(f, 0));
        f.keyPressed(KEY_TAB);
        DisplayTest.flushEdt();

        assertSame(button(f, 1), f.getFocused(), "Tab must advance focus to the next component");
    }

    /** Whether a ring is drawn around a component, not only around something in it. */
    private boolean ringed(Component c) {
        // It is painted at its place in the form, which a smaller image would leave outside.
        Image i = Image.createImage(Display.getInstance().getDisplayWidth(), Display.getInstance().getDisplayHeight());
        implementation.getRoundRects().clear();
        c.paintComponent(i.getGraphics(), true);
        return implementation.getRoundRects().contains(new Dimension(c.getWidth() - 1, c.getHeight() - 1));
    }

    @FormTest
    void theKeyboardShowsWhereItIsUntilAPointerIsUsed() {
        implementation.setDesktop(true);
        Form f = threeButtonForm();
        f.show();
        DisplayTest.flushEdt();

        f.setFocused(button(f, 0));
        assertFalse(ringed(button(f, 0)), "focus nobody moved by keyboard has no ring");
        f.keyPressed(KEY_TAB);
        DisplayTest.flushEdt();
        assertTrue(ringed(button(f, 1)), "Tab shows where it went");
        assertFalse(ringed(button(f, 0)), "and nowhere else");
        f.keyPressed(KEY_TAB);
        DisplayTest.flushEdt();
        assertFalse(ringed(button(f, 1)), "the ring goes along");
        assertTrue(ringed(button(f, 2)));
        f.pointerPressed(1, 1);
        assertFalse(ringed(button(f, 2)), "a pointer needs none");
        f.setFocused(button(f, 0));
        assertFalse(ringed(button(f, 0)), "nor what a pointer leads to");
        f.keyPressed(KEY_TAB);
        f.setFocused(button(f, 2));
        assertFalse(ringed(button(f, 1)));
        assertTrue(ringed(button(f, 2)), "the ring goes along with an arrow key too");
    }

    @FormTest
    void theRingIsAroundAllOfWhatActsAsOne() {
        implementation.setDesktop(true);
        Form f = new Form("Keys", new BoxLayout(BoxLayout.Y_AXIS));
        com.codename1.components.MultiButton several = new com.codename1.components.MultiButton("Several");
        Button one = new Button("One");
        f.add(one).add(several);
        f.show();
        DisplayTest.flushEdt();

        f.setFocused(one);
        f.keyPressed(KEY_TAB);
        assertTrue(ringed(several), "the ring is around the button, not in it");
        f.setFocused(one);
        assertFalse(ringed(several), "and leaves it with the focus");
        assertTrue(ringed(one));
    }

    @FormTest
    void textThatIsOnlyReadHasARingAndAFieldItsCaret() {
        implementation.setDesktop(true);
        Form f = new Form("Keys", new BoxLayout(BoxLayout.Y_AXIS));
        Button one = new Button("One");
        TextArea area = new TextArea("Some text");
        area.setEditable(false);
        area.setFocusable(true);
        TextField field = new TextField("Field");
        f.add(one).add(area).add(field);
        f.show();
        DisplayTest.flushEdt();
        f.setFocused(one);
        f.showFocusRing();
        f.setFocused(area);
        assertTrue(ringed(area), "nothing else shows that the focus is here");
        f.setFocused(field);
        assertFalse(ringed(field), "the caret does");
        field.setEditable(false);
        assertTrue(ringed(field), "there is none in a field that is only read");
    }

    @FormTest
    void theRingGoesToWhatReplacesTheFocusedComponent() {
        implementation.setDesktop(true);
        Form f = threeButtonForm();
        f.show();
        DisplayTest.flushEdt();
        f.setFocused(button(f, 0));
        f.keyPressed(KEY_TAB);
        Button instead = new Button("Instead");
        f.getContentPane().replace(button(f, 1), instead, null);
        f.revalidate();
        DisplayTest.flushEdt();
        assertSame(instead, f.getFocused());
        assertTrue(ringed(instead));
    }

    /// Everything is taken away and made anew, and what was there goes on to another form.
    @FormTest
    void theRingOutlivesWhatHadTheFocusAndStaysWithTheKeyboard() {
        implementation.setDesktop(true);
        implementation.setMultiWindowSupported(true);
        Form f = threeButtonForm();
        f.show();
        DisplayTest.flushEdt();
        f.setFocused(button(f, 0));
        f.keyPressed(KEY_TAB);
        Button moved = button(f, 1);
        assertTrue(ringed(moved));
        f.getContentPane().removeAll();
        Button anew = new Button("Anew");
        f.add(anew);
        f.revalidate();
        DisplayTest.flushEdt();
        f.setFocused(anew);
        assertTrue(ringed(anew), "nobody has touched a pointer");

        Window w = new Window("Other", new BoxLayout(BoxLayout.Y_AXIS));
        w.add(moved);
        w.setSize(new Dimension(300, 300));
        w.show();
        DisplayTest.flushEdt();
        w.setFocused(moved);
        assertFalse(ringed(moved), "no key brought the focus here");
        w.dispose();
    }

    @FormTest
    void theRingOfAWindowIsWhereAListenerSentTheFocus() {
        implementation.setDesktop(true);
        implementation.setMultiWindowSupported(true);
        final Window w = new Window("Keys", new BoxLayout(BoxLayout.Y_AXIS));
        Button one = new Button("One");
        Button two = new Button("Two");
        final Button three = new Button("Three");
        w.add(one).add(two).add(three);
        w.setSize(new Dimension(300, 300));
        w.show();
        DisplayTest.flushEdt();
        w.setFocused(one);
        two.addFocusListener(new com.codename1.ui.events.FocusListener() {
            @Override
            public void focusGained(Component cmp) {
                w.setFocused(three);
            }

            @Override
            public void focusLost(Component cmp) {
            }
        });
        w.moveFocusByTab(false);
        try {
            assertSame(three, w.getFocused());
            assertTrue(ringed(three));
            assertFalse(ringed(two));
        } finally {
            w.dispose();
        }
    }

    @FormTest
    void theSelectedBorderStandsForTheRingOnlyWhileItIsPainted() {
        implementation.setDesktop(true);
        Form f = threeButtonForm();
        f.show();
        DisplayTest.flushEdt();
        Button b = button(f, 1);
        b.getUnselectedStyle().setBorder(com.codename1.ui.plaf.Border.createLineBorder(1, 0));
        b.getSelectedStyle().setBorder(com.codename1.ui.plaf.Border.createLineBorder(3, 0xff0000));
        b.getPressedStyle().setBorder(com.codename1.ui.plaf.Border.createLineBorder(1, 0));
        f.setFocused(button(f, 0));
        f.keyPressed(KEY_TAB);
        assertFalse(ringed(b), "the theme says it");
        b.pressed();
        assertTrue(ringed(b), "another style is painted now");
        b.released();
    }

    /// A theme makes a border for each style, and a button with round corners has them in all of them.
    @FormTest
    void roundCornersAloneDoNotStandForTheRing() {
        implementation.setDesktop(true);
        Form f = threeButtonForm();
        f.show();
        DisplayTest.flushEdt();
        Button b = button(f, 1);
        com.codename1.ui.plaf.Border[][] pairs = {
                {com.codename1.ui.plaf.RoundRectBorder.create().cornerRadius(2), com.codename1.ui.plaf.RoundRectBorder.create().cornerRadius(2)},
                {com.codename1.ui.plaf.RoundBorder.create().color(0xff), com.codename1.ui.plaf.RoundBorder.create().color(0xff)},
                {new com.codename1.ui.plaf.CSSBorder("border-radius:2mm"), new com.codename1.ui.plaf.CSSBorder("border-radius:2mm")}};
        for (com.codename1.ui.plaf.Border[] pair : pairs) {
            b.getUnselectedStyle().setBorder(pair[0]);
            b.getSelectedStyle().setBorder(pair[1]);
            f.setFocused(button(f, 0));
            f.keyPressed(KEY_TAB);
            assertTrue(ringed(b), "nothing else shows the focus with a " + pair[0].getClass().getName());
        }
        b.getSelectedStyle().setBorder(com.codename1.ui.plaf.RoundRectBorder.create().cornerRadius(2).strokeColor(0xff0000).stroke(1, true));
        b.getUnselectedStyle().setBorder(pairs[0][0]);
        assertFalse(ringed(b), "the theme draws a line around it");
    }

    @FormTest
    void theOrderOfTabKnowsItsEnds() {
        implementation.setDesktop(true);
        Form f = threeButtonForm();
        f.show();
        DisplayTest.flushEdt();
        f.setFocused(button(f, 0));
        assertTrue(f.isAtTabEnd(true));
        assertFalse(f.isAtTabEnd(false));
        f.setFocused(button(f, 1));
        assertFalse(f.isAtTabEnd(true) || f.isAtTabEnd(false));
        button(f, 2).setEnabled(false);
        assertTrue(f.isAtTabEnd(false), "Tab does not go to what is disabled");
        button(f, 2).setEnabled(true);
        assertFalse(f.isAtTabEnd(false));
        f.setFocused(button(f, 2));
        assertTrue(f.isAtTabEnd(false));
        button(f, 2).setNextFocusRight(button(f, 1));
        assertFalse(f.isAtTabEnd(false), "the last one names the next itself");

        Form alone = new Form("Alone", new BoxLayout(BoxLayout.Y_AXIS));
        Button ok = new Button("OK");
        alone.add(ok);
        alone.show();
        DisplayTest.flushEdt();
        alone.setFocused(ok);
        assertTrue(alone.isAtTabEnd(true) && alone.isAtTabEnd(false));
        alone.keyPressed(KEY_TAB);
        assertTrue(ringed(ok), "the only one shows that the keyboard is there");
    }

    @FormTest
    void shiftTabMovesFocusBackwardOnDesktop() {
        implementation.setDesktop(true);
        implementation.setShiftKeyDown(true);
        Form f = threeButtonForm();
        f.show();
        DisplayTest.flushEdt();

        f.setFocused(button(f, 2));
        f.keyPressed(KEY_TAB);
        DisplayTest.flushEdt();

        assertSame(button(f, 1), f.getFocused(), "Shift-Tab must walk focus backwards");
    }

    @FormTest
    void tabIsInertOnMobile() {
        // The mobile branch is the one that must not move, because every existing screenshot
        // baseline on every phone port was captured with Tab doing nothing.
        implementation.setDesktop(false);
        Form f = threeButtonForm();
        f.show();
        DisplayTest.flushEdt();

        Button first = button(f, 0);
        f.setFocused(first);
        f.keyPressed(KEY_TAB);
        DisplayTest.flushEdt();

        assertSame(first, f.getFocused(), "Tab must not traverse focus on a phone");
    }

    @FormTest
    void escapeFiresTheFormsBackCommand() {
        implementation.setDesktop(true);
        Form f = threeButtonForm();
        final boolean[] fired = new boolean[1];
        Command back = new Command("Back") {
            @Override
            public void actionPerformed(ActionEvent evt) {
                fired[0] = true;
            }
        };
        f.setBackCommand(back);
        f.show();
        DisplayTest.flushEdt();

        f.keyPressed(KEY_ESCAPE);
        DisplayTest.flushEdt();

        assertTrue(fired[0], "Escape must fire the back command on the desktop");
    }

    @FormTest
    void oneEscapeKeystrokeFiresTheBackCommandOnlyOnce() throws Exception {
        // Escape is the back key on the desktop, not merely a convention beside it:
        // JavaSEPort.getBackKeyCode() returns VK_ESCAPE and Display.init assigns it to
        // MenuBar.backSK. So the PRESS runs the back command through the desktop path and the
        // RELEASE satisfies menuBar.handlesKeycode(backSK) and runs it a second time -- one
        // keystroke, two screens popped.
        //
        // backSK has to be forced to Escape for this to be a real test. The test
        // implementation reports -1 as its back key, so a press/release pair would take the
        // desktop path and never reach the MenuBar branch at all, and the test would pass with
        // the bug present. Reflection matches what MenuBarTest already does with these fields.
        Field backField = MenuBar.class.getDeclaredField("backSK");
        backField.setAccessible(true);
        int originalBack = backField.getInt(null);
        try {
            backField.setInt(null, KEY_ESCAPE);
            implementation.setDesktop(true);
            Form f = threeButtonForm();
            final int[] fired = new int[1];
            Command back = new Command("Back") {
                @Override
                public void actionPerformed(ActionEvent evt) {
                    fired[0]++;
                }
            };
            f.setBackCommand(back);
            f.show();
            DisplayTest.flushEdt();

            f.keyPressed(KEY_ESCAPE);
            f.keyReleased(KEY_ESCAPE);
            DisplayTest.flushEdt();

            assertEquals(1, fired[0],
                    "one Escape keystroke must invoke the back command exactly once; twice means "
                    + "the release reached the MenuBar back-key path after the press had already "
                    + "been consumed");
        } finally {
            backField.setInt(null, originalBack);
        }
    }

    @FormTest
    void theEscapeSuppressionIsNotSticky() throws Exception {
        // The suppression must last exactly one release. If the flag were left set, the NEXT
        // Escape's release would be swallowed too and the back command would run once per two
        // keystrokes -- trading a double fire for a missed one.
        //
        // Note what this deliberately does not assert: that a release with no matching press
        // reaches the back command. Measured, it does not, and it did not before this change
        // either -- the suppression cannot affect it, because the flag is only ever set by a
        // press. Asserting that would be inventing a contract rather than testing one.
        Field backField = MenuBar.class.getDeclaredField("backSK");
        backField.setAccessible(true);
        int originalBack = backField.getInt(null);
        try {
            backField.setInt(null, KEY_ESCAPE);
            implementation.setDesktop(true);
            Form f = threeButtonForm();
            final int[] fired = new int[1];
            Command back = new Command("Back") {
                @Override
                public void actionPerformed(ActionEvent evt) {
                    fired[0]++;
                }
            };
            f.setBackCommand(back);
            f.show();
            DisplayTest.flushEdt();

            f.keyPressed(KEY_ESCAPE);
            f.keyReleased(KEY_ESCAPE);
            f.keyPressed(KEY_ESCAPE);
            f.keyReleased(KEY_ESCAPE);
            DisplayTest.flushEdt();

            assertEquals(2, fired[0],
                    "two Escape keystrokes must invoke the back command twice; one means the "
                    + "release suppression stayed set after the first keystroke");
        } finally {
            backField.setInt(null, originalBack);
        }
    }

    @FormTest
    void aPopGuardVetoesEscapeBeforeTheBackCommandRuns() throws Exception {
        // The guard exists to stop a pop before it happens. Consulting it after the back
        // command has run means the veto lands once the command has already navigated away or
        // discarded what the guard was protecting -- MenuBar's hardware-back path checks
        // first, and on the desktop Escape IS the hardware back key.
        Field backField = MenuBar.class.getDeclaredField("backSK");
        backField.setAccessible(true);
        int originalBack = backField.getInt(null);
        try {
            backField.setInt(null, KEY_ESCAPE);
            implementation.setDesktop(true);
            Form f = threeButtonForm();
            final int[] fired = new int[1];
            Command back = new Command("Back") {
                @Override
                public void actionPerformed(ActionEvent evt) {
                    fired[0]++;
                }
            };
            f.setBackCommand(back);
            f.setPopGuard(new com.codename1.router.PopGuard() {
                @Override
                public boolean canPop(Form form, com.codename1.router.PopReason reason) {
                    return false;
                }
            });
            f.show();
            DisplayTest.flushEdt();

            f.keyPressed(KEY_ESCAPE);
            f.keyReleased(KEY_ESCAPE);
            DisplayTest.flushEdt();

            assertEquals(0, fired[0],
                    "a vetoing pop guard must stop the back command from running at all");
        } finally {
            backField.setInt(null, originalBack);
        }
    }

    @FormTest
    void aConsumedEscapeEventSuppressesTheFormRouting() throws Exception {
        // One event has to travel through the dispatch. Building a second one for the
        // form-level routing meant a command that consumed the event could not stop it.
        Field backField = MenuBar.class.getDeclaredField("backSK");
        backField.setAccessible(true);
        int originalBack = backField.getInt(null);
        try {
            backField.setInt(null, KEY_ESCAPE);
            implementation.setDesktop(true);
            Form f = threeButtonForm();
            final int[] routed = new int[1];
            Command back = new Command("Back") {
                @Override
                public void actionPerformed(ActionEvent evt) {
                    evt.consume();
                }
            };
            f.setBackCommand(back);
            f.addCommandListener(new ActionListener() {
                @Override
                public void actionPerformed(ActionEvent evt) {
                    routed[0]++;
                }
            });
            f.show();
            DisplayTest.flushEdt();

            f.keyPressed(KEY_ESCAPE);
            f.keyReleased(KEY_ESCAPE);
            DisplayTest.flushEdt();

            assertEquals(0, routed[0],
                    "a back command that consumed the event must suppress the form routing");
        } finally {
            backField.setInt(null, originalBack);
        }
    }

    @FormTest
    void tabSkipsControlsOnAnInactiveTabPage() {
        // Tabs keeps every page in the hierarchy; TabsLayout positions the inactive ones beside
        // the visible one by an x offset, without marking anything invisible. A filter that
        // asked the component only about itself therefore admitted every control on every
        // hidden page, and Tab walked focus into a page nobody can see.
        implementation.setDesktop(true);
        Tabs tabs = new Tabs();
        Button onVisiblePage = new Button("visible");
        Button onHiddenPage = new Button("hidden");
        tabs.addTab("One", onVisiblePage);
        tabs.addTab("Two", onHiddenPage);
        Form f = new Form("Tabs", new BorderLayout());
        f.add(BorderLayout.CENTER, tabs);
        f.show();
        DisplayTest.flushEdt();

        java.util.List<Component> order = Form.buildDesktopTabIterator(f, null).getComponents();
        assertTrue(order.contains(onVisiblePage),
                "a control on the selected page belongs in the traversal");
        assertFalse(order.contains(onHiddenPage),
                "a control on an inactive page is unreachable and must not be tabbed to");
    }

    @FormTest
    void tabStillReachesContentScrolledOutOfView() {
        // The other half of the same rule, and the reason the test above cannot simply ask
        // whether a component is inside the viewport. Content below the fold is off screen too,
        // and tabbing to it is precisely how a desktop scrolls it into view.
        implementation.setDesktop(true);
        Container scroller = new Container(BoxLayout.y());
        scroller.setScrollableY(true);
        Button far = null;
        for (int i = 0; i < 60; i++) {
            Button b = new Button("row " + i);
            scroller.add(b);
            far = b;
        }
        Form f = new Form("Scroller", new BorderLayout());
        f.add(BorderLayout.CENTER, scroller);
        f.show();
        DisplayTest.flushEdt();

        java.util.List<Component> order = Form.buildDesktopTabIterator(f, null).getComponents();
        assertTrue(order.contains(far),
                "a scrollable ancestor can bring this into view, so it stays in the order");
    }

    @FormTest
    void escapeWithoutABackCommandDoesNothing() {
        // Deliberate: Escape must never be able to exit an application, so a form with nothing
        // to cancel simply ignores it rather than falling through to any exit path.
        implementation.setDesktop(true);
        Form f = threeButtonForm();
        f.show();
        DisplayTest.flushEdt();

        Button first = button(f, 0);
        f.setFocused(first);
        f.keyPressed(KEY_ESCAPE);
        DisplayTest.flushEdt();

        assertSame(f, Display.getInstance().getCurrent(), "the form must still be showing");
        assertSame(first, f.getFocused(), "and focus must be where it was");
    }

    @FormTest
    void escapeIsInertOnMobile() {
        implementation.setDesktop(false);
        Form f = threeButtonForm();
        final boolean[] fired = new boolean[1];
        Command back = new Command("Back") {
            @Override
            public void actionPerformed(ActionEvent evt) {
                fired[0] = true;
            }
        };
        f.setBackCommand(back);
        f.show();
        DisplayTest.flushEdt();

        f.keyPressed(KEY_ESCAPE);
        DisplayTest.flushEdt();

        assertFalse(fired[0], "Escape is a desktop convention and must stay inert on a phone");
    }

    @FormTest
    void escapeDisposesADialogWithNoBackCommand() {
        implementation.setDesktop(true);
        Form host = threeButtonForm();
        host.show();
        DisplayTest.flushEdt();

        Dialog d = new Dialog("Confirm");
        d.add(new Label("Body"));
        d.setDisposeWhenPointerOutOfBounds(false);
        d.showModeless();
        DisplayTest.flushEdt();

        d.keyPressed(KEY_ESCAPE);
        DisplayTest.flushEdt();

        assertFalse(d.isVisible() && d.getParent() != null,
                "Escape must close a dialog that has nothing else to cancel");
    }

    /**
     * The theme constant only speaks when the project did not. Windows and macOS themes carry
     * {@code native}, GNOME carries {@code custom}, and a project that spelled out
     * {@code desktop.titleBar} must still win.
     */
    @FormTest
    void themeConstantSuppliesTheTitleBarModeWhenNothingElseDid() {
        implementation.setDesktop(true);
        Hashtable props = new Hashtable();
        props.put("@desktopTitleBarMode", "native");
        UIManager.getInstance().addThemeProps(props);
        Toolbar.setGlobalToolbar(true);

        Form f = new Form("Themed");
        f.show();
        DisplayTest.flushEdt();

        assertEquals("native", f.getDesktopTitleBarMode(),
                "with no build hint the installed theme's constant must be read");
    }

    @FormTest
    void aConfiguredModeOutranksTheThemeConstant() {
        implementation.setDesktop(true);
        implementation.setConfiguredDesktopTitleBarMode("toolbar");
        Hashtable props = new Hashtable();
        props.put("@desktopTitleBarMode", "native");
        UIManager.getInstance().addThemeProps(props);
        Toolbar.setGlobalToolbar(true);

        Form f = new Form("Themed");
        f.show();
        DisplayTest.flushEdt();

        assertEquals("toolbar", f.getDesktopTitleBarMode(),
                "a project that asked for the legacy look must keep it");
    }

    @FormTest
    void themeConstantIsIgnoredOffTheDesktop() {
        implementation.setDesktop(false);
        Hashtable props = new Hashtable();
        props.put("@desktopTitleBarMode", "native");
        UIManager.getInstance().addThemeProps(props);

        Form f = new Form("Themed");
        f.show();
        DisplayTest.flushEdt();

        assertEquals("toolbar", f.getDesktopTitleBarMode(),
                "a phone that somehow loaded a desktop theme still draws its own chrome");
    }

    /**
     * The four interactive-scrollbar UIIDs are picked by {@code LookAndFeel.initScroll} but were
     * seeded by nothing, so a theme that turned the constant on without defining all four drew a
     * track and a thumb out of the blank default style -- an invisible scrollbar that still
     * reserved its gutter, with nothing reporting a problem.
     */
    @FormTest
    void theInteractiveScrollbarUiidsAreSeeded() {
        UIManager m = UIManager.getInstance();
        assertNotNull(m.getComponentStyle("DesktopScroll"), "DesktopScroll must have a style");
        assertNotNull(m.getComponentStyle("DesktopScrollThumb"), "DesktopScrollThumb must have a style");
        assertNotNull(m.getComponentStyle("DesktopHorizontalScroll"),
                "DesktopHorizontalScroll must have a style");
        assertNotNull(m.getComponentStyle("DesktopHorizontalScrollThumb"),
                "DesktopHorizontalScrollThumb must have a style");

        assertTrue(m.getComponentStyle("DesktopScroll").getPaddingRight(false) > 0,
                "the vertical track needs a gutter wide enough to grab");
        assertTrue(m.getComponentStyle("DesktopHorizontalScroll").getPaddingTop() > 0,
                "the horizontal track needs one too");
        assertNotNull(m.getComponentSelectedStyle("DesktopScrollThumb"),
                "the thumb needs a hover (selected) style to highlight with");
        assertNotNull(m.getComponentCustomStyle("DesktopScrollThumb", "press"),
                "and a pressed style to highlight with while dragged");
    }
}
