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
    public static void reset() {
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
