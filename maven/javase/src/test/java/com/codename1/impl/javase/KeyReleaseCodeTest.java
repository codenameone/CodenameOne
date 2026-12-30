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
package com.codename1.impl.javase;

import com.codename1.testing.junit.CodenameOneTest;
import com.codename1.ui.Component;
import com.codename1.ui.Display;
import com.codename1.ui.Form;
import com.codename1.ui.layouts.BorderLayout;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledIfSystemProperty;

import javax.swing.SwingUtilities;
import java.awt.Container;
import java.awt.Frame;
import java.awt.GraphicsEnvironment;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CountDownLatch;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

/**
 * A key's release reaches Codename One with the code its press did.
 *
 * <p>The canvas read the key character when the key came up. A capital typed with Shift let go
 * first -- ordinary fast typing -- pressed a {@code 'T'} and released a {@code 't'}; Display
 * drops a release whose press it did not see, and a field enters its character on the release,
 * so the letter was lost. This drives the real canvas listener with the events AWT sends for
 * that sequence.</p>
 *
 * <p>Needs a display, because the canvas lives in a real frame.</p>
 */
@CodenameOneTest
@DisabledIfSystemProperty(named = "java.awt.headless", matches = "true")
class KeyReleaseCodeTest {

    /** Records the key events that reach it. */
    private static final class Keys extends Component {
        final List<Integer> pressed = new ArrayList<Integer>();
        final List<Integer> released = new ArrayList<Integer>();

        Keys() {
            setFocusable(true);
        }

        @Override
        public void keyPressed(int keyCode) {
            pressed.add(keyCode);
        }

        @Override
        public void keyReleased(int keyCode) {
            released.add(keyCode);
        }
    }

    @Test
    void aCapitalWhoseShiftCameUpFirstIsReleasedAsTheCapital() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless(), "the canvas lives in a real frame");
        final Keys keys = new Keys();
        runOnCn1AndWait(new Runnable() {
            @Override
            public void run() {
                Form f = new Form("keys", new BorderLayout());
                f.add(BorderLayout.CENTER, keys);
                f.show();
                keys.requestFocus();
            }
        });
        final JavaSEPort.C canvas = canvas();
        assertNotNull(canvas, "the simulator draws into a JavaSEPort canvas");

        SwingUtilities.invokeAndWait(new Runnable() {
            @Override
            public void run() {
                long now = System.currentTimeMillis();
                // Shift down, T down, Shift up, T up: AWT reports T's release by the
                // character it maps to once Shift is up
                canvas.keyPressed(new KeyEvent(canvas, KeyEvent.KEY_PRESSED, now,
                        InputEvent.SHIFT_DOWN_MASK, KeyEvent.VK_T, 'T'));
                canvas.keyReleased(new KeyEvent(canvas, KeyEvent.KEY_RELEASED, now + 40,
                        0, KeyEvent.VK_T, 't'));
                // and a plain letter, as ever
                canvas.keyPressed(new KeyEvent(canvas, KeyEvent.KEY_PRESSED, now + 80,
                        0, KeyEvent.VK_O, 'o'));
                canvas.keyReleased(new KeyEvent(canvas, KeyEvent.KEY_RELEASED, now + 120,
                        0, KeyEvent.VK_O, 'o'));
            }
        });
        flush();

        assertEquals(Arrays.asList((int) 'T', (int) 'o'), keys.pressed);
        assertEquals(Arrays.asList((int) 'T', (int) 'o'), keys.released,
                "T came up as the key that went down, not as the character it maps to now");
    }

    /** A grid that records the codes it is handed instead of acting on them. */
    private static final class Grid extends com.codename1.ui.table.DataGrid {
        final List<Integer> pressed = new ArrayList<Integer>();

        @Override
        public void keyPressed(int keyCode) {
            pressed.add(keyCode);
        }

        @Override
        public void keyReleased(int keyCode) {
        }
    }

    /**
     * Home, End and the page keys type no character, so they reached a grid as their virtual
     * key codes, and Home's 36 is a {@code '$'}: it was typed into the selected cell. And a
     * grid's arrows with Control held were blocked like any other modified key, so Control and
     * an arrow never went to the edge of the data.
     */
    @Test
    void aGridGetsItsNavigationKeysAndTheirControlChords() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless(), "the canvas lives in a real frame");
        final Grid grid = new Grid();
        runOnCn1AndWait(new Runnable() {
            @Override
            public void run() {
                Form f = new Form("grid", new BorderLayout());
                f.add(BorderLayout.CENTER, grid);
                f.show();
                grid.requestFocus();
            }
        });
        final JavaSEPort.C canvas = canvas();
        assertNotNull(canvas, "the simulator draws into a JavaSEPort canvas");
        SwingUtilities.invokeAndWait(new Runnable() {
            @Override
            public void run() {
                long now = System.currentTimeMillis();
                int[] keys = {KeyEvent.VK_HOME, KeyEvent.VK_END, KeyEvent.VK_PAGE_UP, KeyEvent.VK_PAGE_DOWN};
                for (int k = 0; k < keys.length; k++) {
                    canvas.keyPressed(new KeyEvent(canvas, KeyEvent.KEY_PRESSED, now + 80 * k, 0, keys[k],
                            KeyEvent.CHAR_UNDEFINED));
                    canvas.keyReleased(new KeyEvent(canvas, KeyEvent.KEY_RELEASED, now + 80 * k + 40, 0, keys[k],
                            KeyEvent.CHAR_UNDEFINED));
                }
                canvas.keyPressed(new KeyEvent(canvas, KeyEvent.KEY_PRESSED, now + 400,
                        InputEvent.CTRL_DOWN_MASK, KeyEvent.VK_CONTROL, KeyEvent.CHAR_UNDEFINED));
                canvas.keyPressed(new KeyEvent(canvas, KeyEvent.KEY_PRESSED, now + 440,
                        InputEvent.CTRL_DOWN_MASK, KeyEvent.VK_DOWN, KeyEvent.CHAR_UNDEFINED));
                canvas.keyReleased(new KeyEvent(canvas, KeyEvent.KEY_RELEASED, now + 480,
                        InputEvent.CTRL_DOWN_MASK, KeyEvent.VK_DOWN, KeyEvent.CHAR_UNDEFINED));
                canvas.keyReleased(new KeyEvent(canvas, KeyEvent.KEY_RELEASED, now + 520,
                        0, KeyEvent.VK_CONTROL, KeyEvent.CHAR_UNDEFINED));
            }
        });
        flush();
        List<Integer> got = new ArrayList<Integer>(grid.pressed);
        got.remove(Integer.valueOf(KeyEvent.VK_CONTROL));
        assertEquals(5, got.size(), "four navigation keys and Control+Down: " + got);
        assertEquals(Arrays.asList(-36, -35, -33, -34), got.subList(0, 4),
                "Home, End, Page Up and Page Down are the grid's negated codes, not characters");
        assertEquals(Display.GAME_DOWN, Display.getInstance().getGameAction(got.get(4)),
                "and Control+Down reaches the grid as Down");
    }

    private static void flush() throws Exception {
        // twice: the first lets the queued key events through, the second runs after them
        runOnCn1AndWait(new Runnable() {
            @Override
            public void run() {
            }
        });
        runOnCn1AndWait(new Runnable() {
            @Override
            public void run() {
            }
        });
    }

    private static JavaSEPort.C canvas() {
        for (Frame f : Frame.getFrames()) {
            if (f.isVisible()) {
                JavaSEPort.C c = find(f);
                if (c != null) {
                    return c;
                }
            }
        }
        return null;
    }

    private static JavaSEPort.C find(Container parent) {
        for (java.awt.Component c : parent.getComponents()) {
            if (c instanceof JavaSEPort.C) {
                return (JavaSEPort.C) c;
            }
            if (c instanceof Container) {
                JavaSEPort.C inner = find((Container) c);
                if (inner != null) {
                    return inner;
                }
            }
        }
        return null;
    }

    private static void runOnCn1AndWait(final Runnable r) throws Exception {
        final CountDownLatch latch = new CountDownLatch(1);
        Display.getInstance().callSerially(new Runnable() {
            @Override
            public void run() {
                try {
                    r.run();
                } finally {
                    latch.countDown();
                }
            }
        });
        latch.await();
    }
}
