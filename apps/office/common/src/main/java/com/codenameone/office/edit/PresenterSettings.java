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
package com.codenameone.office.edit;

import com.codename1.io.Preferences;

/// What the presenter display shows and how, as Keynote's Customize Presenter Display
/// panel chooses it, kept in `Preferences` so the next show opens the way the last one
/// was left.
public final class PresenterSettings {
    /// The prefix of every key this class keeps.
    public static final String PREFIX = "office.presenter.";

    /// The elements that can be shown or hidden, by key.
    public static final String CURRENT = "current";
    /// The next slide.
    public static final String NEXT = "next";
    /// The presenter notes.
    public static final String NOTES = "notes";
    /// The time of day.
    public static final String CLOCK = "clock";
    /// The elapsed or countdown timer.
    public static final String TIMER = "timer";
    /// The "3 of 24" counter.
    public static final String COUNTER = "counter";
    /// The red or green bar saying whether a build is still playing.
    public static final String READY = "ready";

    static final String[] ELEMENTS = {CURRENT, NEXT, NOTES, CLOCK, TIMER, COUNTER, READY};

    /// The smallest and largest notes text, in millimetres.
    static final int NOTES_MIN = 2;
    static final int NOTES_MAX = 12;

    private PresenterSettings() {
    }

    /// Whether an element shows; every one does until hidden.
    ///
    /// #### Parameters
    ///
    /// - `element`: one of the element keys
    ///
    /// #### Returns
    ///
    /// true when shown
    public static boolean isShown(String element) {
        return Preferences.get(PREFIX + "show." + element, true);
    }

    /// Shows or hides one element of the presenter display.
    ///
    /// #### Parameters
    ///
    /// - `element`: one of the element keys
    /// - `value`: true to show it
    public static void setShown(String element, boolean value) {
        Preferences.set(PREFIX + "show." + element, value);
    }

    /// True when the next slide is the large one and the current slide the small one.
    ///
    /// #### Returns
    ///
    /// true for the next slide in front
    public static boolean isNextProminent() {
        return Preferences.get(PREFIX + "nextProminent", false);
    }

    static void setNextProminent(boolean value) {
        Preferences.set(PREFIX + "nextProminent", value);
    }

    /// True for a countdown timer, false for the time elapsed.
    ///
    /// #### Returns
    ///
    /// true when counting down
    public static boolean isCountdown() {
        return Preferences.get(PREFIX + "countdown", false);
    }

    static void setCountdown(boolean value) {
        Preferences.set(PREFIX + "countdown", value);
    }

    /// The length of the countdown, in minutes.
    ///
    /// #### Returns
    ///
    /// the minutes
    public static int getCountdownMinutes() {
        return Math.max(1, Preferences.get(PREFIX + "countdownMinutes", 20));
    }

    static void setCountdownMinutes(int value) {
        Preferences.set(PREFIX + "countdownMinutes", Math.max(1, Math.min(600, value)));
    }

    /// The notes text size, in millimetres.
    ///
    /// #### Returns
    ///
    /// the size
    public static int getNotesSize() {
        return Math.max(NOTES_MIN, Math.min(NOTES_MAX, Preferences.get(PREFIX + "notesSize", 5)));
    }

    static void setNotesSize(int value) {
        Preferences.set(PREFIX + "notesSize", Math.max(NOTES_MIN, Math.min(NOTES_MAX, value)));
    }

    /// Where the divider between the large slide and the side column sits, in thousandths
    /// of the width.
    ///
    /// #### Returns
    ///
    /// the position, 250 to 800
    public static int getDivider() {
        return clampDivider(Preferences.get(PREFIX + "divider", 620));
    }

    static void setDivider(int value) {
        Preferences.set(PREFIX + "divider", clampDivider(value));
    }

    static int clampDivider(int v) {
        return Math.max(250, Math.min(800, v));
    }

    /// Forgets every choice, returning to the defaults.
    /// The elements that can be moved and resized on the presenter display, in the order
    /// they are drawn (the last is on top).
    static final String[] ARRANGED = {CURRENT, NEXT, NOTES, CLOCK, TIMER};

    /// The smallest side of an arranged element, in thousandths of the display.
    static final int MIN_SIDE = 40;

    /// Whether the presenter display has been arranged by hand (Keynote's "Customize
    /// Presenter Display" with an element moved or resized), so each element sits in the
    /// box `getRect` gives instead of the standard layout.
    ///
    /// #### Returns
    ///
    /// true when every arranged element has its own box
    public static boolean isArranged() {
        for (String e : ARRANGED) {
            if (getRect(e).length == 0) {
                return false;
            }
        }
        return true;
    }

    /// The box an element was arranged into, as `{x, y, width, height}` in thousandths of
    /// the area under the header, or an empty array when it has none.
    ///
    /// #### Parameters
    ///
    /// - `element`: one of `ARRANGED`
    ///
    /// #### Returns
    ///
    /// the box, or an empty array
    public static int[] getRect(String element) {
        return parseRect(Preferences.get(PREFIX + "rect." + element, (String) null));
    }

    static void setRect(String element, int[] r) {
        int[] c = clampRect(r);
        Preferences.set(PREFIX + "rect." + element, c[0] + "," + c[1] + "," + c[2] + "," + c[3]);
    }

    /// Back to the standard layout: every element's box is forgotten.
    static void clearArrangement() {
        for (String e : ARRANGED) {
            Preferences.delete(PREFIX + "rect." + e);
        }
    }

    private static final int[] NONE = new int[0];

    // four comma separated integers, or an empty array for anything else
    static int[] parseRect(String v) {
        if (v == null) {
            return NONE;
        }
        int[] out = new int[4];
        int start = 0;
        for (int i = 0; i < 4; i++) {
            int end = i < 3 ? v.indexOf(',', start) : v.length();
            if (end < 0 || end == start) {
                return NONE;
            }
            int n = 0;
            for (int k = start; k < end; k++) {
                char ch = v.charAt(k);
                if (ch < '0' || ch > '9' || n > 100000) {
                    return NONE;
                }
                n = n * 10 + (ch - '0');
            }
            out[i] = n;
            start = end + 1;
        }
        return clampRect(out);
    }

    // a box at least MIN_SIDE on a side and inside the area
    static int[] clampRect(int[] r) {
        int w = Math.max(MIN_SIDE, Math.min(1000, r[2]));
        int h = Math.max(MIN_SIDE, Math.min(1000, r[3]));
        int x = Math.max(0, Math.min(1000 - w, r[0]));
        int y = Math.max(0, Math.min(1000 - h, r[1]));
        return new int[] {x, y, w, h};
    }

    public static void reset() {
        clearArrangement();
        for (String e : ELEMENTS) {
            Preferences.delete(PREFIX + "show." + e);
        }
        Preferences.delete(PREFIX + "nextProminent");
        Preferences.delete(PREFIX + "countdown");
        Preferences.delete(PREFIX + "countdownMinutes");
        Preferences.delete(PREFIX + "notesSize");
        Preferences.delete(PREFIX + "divider");
    }
}
