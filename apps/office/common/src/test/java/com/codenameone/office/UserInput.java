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

import com.codename1.ui.CN;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Display;
import com.codename1.ui.Form;
import com.codename1.ui.Image;

import java.util.ArrayList;
import java.util.List;

/// Drives the app the way a person does: every press, drag, release, wheel and key goes in
/// through `Display`, the entry the native port calls, and reaches a component only by
/// hit testing, focus and the form's own dispatch. Nothing here calls a component's
/// handlers directly, so a component that cannot be reached that way cannot pass.
///
/// What a test checks is what the screen shows: `snapshot` paints the shown form, and
/// `changed` compares a component's area before and after, so a surface passes whatever
/// way it scrolls -- a scrollable container, a custom offset, a canvas of its own.
public final class UserInput {
    private UserInput() {
    }

    /// Runs on the EDT and waits for it, rethrowing what it threw.
    public static void onEdt(final Runnable r) {
        final Throwable[] err = new Throwable[1];
        CN.callSeriallyAndWait(() -> {
            try {
                r.run();
            } catch (Throwable t) {
                err[0] = t;
            }
        });
        if (err[0] instanceof RuntimeException) {
            throw (RuntimeException) err[0];
        }
        if (err[0] instanceof Error) {
            throw (Error) err[0];
        }
        if (err[0] != null) {
            throw new IllegalStateException(err[0]);
        }
    }

    /// Lets queued input, animations and kinetic scrolling finish: waits until two paints a
    /// frame apart are the same, for at most two seconds.
    public static void settle() {
        int[] last = null;
        long end = System.currentTimeMillis() + 2000;
        int same = 0;
        while (System.currentTimeMillis() < end) {
            sleep(40);
            onEdt(() -> { });
            int[] now = snapshot();
            if (last != null && java.util.Arrays.equals(last, now)) {
                if (++same >= 2) {
                    return;
                }
            } else {
                same = 0;
            }
            last = now;
        }
    }

    /// The shown form painted as the user sees it, one ARGB value per pixel.
    public static int[] snapshot() {
        final int[][] out = new int[1][];
        onEdt(() -> {
            Form f = Display.getInstance().getCurrent();
            int w = Math.max(1, f.getWidth());
            int h = Math.max(1, f.getHeight());
            Image img = Image.createImage(w, h, 0xff000000);
            f.paintComponent(img.getGraphics(), true);
            out[0] = img.getRGB();
        });
        return out[0];
    }

    /// The pixels of a component's on-screen box, from a snapshot.
    public static int[] area(int[] snap, Component c) {
        Form f = c.getComponentForm();
        int fw = f.getWidth();
        int x0 = Math.max(0, c.getAbsoluteX() - f.getAbsoluteX());
        int y0 = Math.max(0, c.getAbsoluteY() - f.getAbsoluteY());
        int x1 = Math.min(fw, x0 + c.getWidth());
        int y1 = Math.min(f.getHeight(), y0 + c.getHeight());
        int[] out = new int[Math.max(0, (x1 - x0) * (y1 - y0))];
        int k = 0;
        for (int y = y0; y < y1; y++) {
            for (int x = x0; x < x1; x++) {
                out[k++] = snap[y * fw + x];
            }
        }
        return out;
    }

    /// True when the component shows something different in the second snapshot.
    public static boolean changed(int[] before, int[] after, Component c) {
        return !java.util.Arrays.equals(area(before, c), area(after, c));
    }

    /// The centre of a component on screen.
    public static int[] centre(Component c) {
        return new int[] {c.getAbsoluteX() + c.getWidth() / 2, c.getAbsoluteY() + c.getHeight() / 2};
    }

    /// Turns the wheel over a point, a notch at a time, as the Mac port delivers it;
    /// positive notches show what is below. The port's delta is the other way round -- a
    /// positive one is the wheel turned up, toward the top, and core scrolls by
    /// `position - delta` -- so a notch down is a negative delta.
    public static void wheel(final int x, final int y, int notches) {
        int step = notches > 0 ? 1 : -1;
        for (int i = 0; i != notches; i += step) {
            final int s = -step * 40;
            onEdt(() -> Display.getInstance().fireMouseWheelEvent(x, y, 0, s, true, 0));
            sleep(16);
        }
        settle();
    }

    /// Turns the wheel over the middle of a component.
    public static void wheel(Component c, int notches) {
        int[] p = centre(c);
        wheel(p[0], p[1], notches);
    }

    /// Presses, moves in small steps and releases, as a finger or a mouse does.
    public static void drag(int x0, int y0, int x1, int y1) {
        Display d = Display.getInstance();
        d.pointerPressed(new int[] {x0}, new int[] {y0});
        sleep(30);
        int steps = 12;
        for (int i = 1; i <= steps; i++) {
            d.pointerDragged(new int[] {x0 + (x1 - x0) * i / steps}, new int[] {y0 + (y1 - y0) * i / steps});
            sleep(16);
        }
        // a pause before the release, so the drag ends without a fling
        sleep(120);
        d.pointerReleased(new int[] {x1}, new int[] {y1});
        settle();
    }

    /// Clicks a point: a press and a release in place.
    public static void click(int x, int y) {
        Display d = Display.getInstance();
        d.pointerPressed(new int[] {x}, new int[] {y});
        sleep(40);
        d.pointerReleased(new int[] {x}, new int[] {y});
        settle();
    }

    /// Presses and releases a key, through the same queue the port feeds.
    public static void key(int code) {
        Display d = Display.getInstance();
        d.keyPressed(code);
        sleep(20);
        d.keyReleased(code);
        settle();
    }

    /// Every component of the shown form that is visible and has an area, depth first.
    public static List<Component> shown() {
        final List<Component> out = new ArrayList<Component>();
        onEdt(() -> collect(Display.getInstance().getCurrent(), out));
        return out;
    }

    private static void collect(Container c, List<Component> out) {
        for (int i = 0; i < c.getComponentCount(); i++) {
            Component k = c.getComponentAt(i);
            if (!k.isVisible() || k.getWidth() <= 0 || k.getHeight() <= 0) {
                continue;
            }
            out.add(k);
            if (k instanceof Container) {
                collect((Container) k, out);
            }
        }
    }

    /// The first shown component with a UIID.
    public static Component byUiid(String uiid) {
        for (Component c : shown()) {
            if (uiid.equals(c.getUIID())) {
                return c;
            }
        }
        return null;
    }

    /// The first shown component with a name.
    public static Component byName(String name) {
        for (Component c : shown()) {
            if (name.equals(c.getName())) {
                return c;
            }
        }
        return null;
    }

    /// The first shown component of a type.
    public static <T> T byType(Class<T> type) {
        for (Component c : shown()) {
            if (type.isInstance(c)) {
                return type.cast(c);
            }
        }
        return null;
    }

    /// A short description of a component for a failure message.
    public static String describe(Component c) {
        return c.getClass().getName() + "[" + c.getUIID() + (c.getName() == null ? "" : " " + c.getName())
                + " " + c.getWidth() + "x" + c.getHeight() + " content " + c.getScrollDimension().getWidth()
                + "x" + c.getScrollDimension().getHeight() + "]";
    }

    static void sleep(int ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
