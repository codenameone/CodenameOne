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
package com.codenameone.office.commands;

import com.codename1.ui.Display;

/// A keyboard shortcut: modifier keys held with one key. Kept as `"<modifiers>:<code>"`, or the
/// bare code when no modifier is held, so bindings saved before modifiers existed still load.
public final class KeyChord {
    /// Shift held.
    public static final int SHIFT = 1;
    /// Control held.
    public static final int CTRL = 2;
    /// Alt (Option) held.
    public static final int ALT = 4;
    /// Command (Meta) held.
    public static final int META = 8;

    // shortcuts the editor and the app already answer with Ctrl or Cmd held, as {other
    // modifiers, key}, and their names
    private static final int[][] BUILT_IN = {
        {0, 'C'}, {0, 'X'}, {0, 'V'}, {0, 'A'}, {0, 'Z'}, {SHIFT, 'Z'}, {0, 'Y'}, {0, '/'},
    };
    private static final String[] BUILT_IN_NAMES = {
        "Copy", "Cut", "Paste", "Select all", "Undo", "Redo", "Redo", "Search commands",
    };

    /// The modifiers.
    public final int modifiers;
    /// The key, letters in upper case.
    public final int key;

    /// A chord.
    ///
    /// #### Parameters
    ///
    /// - `modifiers`: a mask of `SHIFT`, `CTRL`, `ALT` and `META`
    /// - `key`: the key code
    public KeyChord(int modifiers, int key) {
        int k = key;
        int m = modifiers & (SHIFT | CTRL | ALT | META);
        if (k >= 1 && k <= 26 && (m & CTRL) != 0) {
            // Ctrl with a letter arrives as the control character on some platforms
            k = 'A' + k - 1;
        }
        if (k >= 'a' && k <= 'z') {
            k = k - 'a' + 'A';
        }
        this.modifiers = m;
        this.key = k;
    }

    /// The modifiers the platform reports held right now.
    ///
    /// #### Returns
    ///
    /// a mask of `SHIFT`, `CTRL`, `ALT` and `META`
    public static int heldModifiers() {
        Display d = Display.getInstance();
        int m = 0;
        if (d.isShiftKeyDown()) {
            m |= SHIFT;
        }
        if (d.isControlKeyDown()) {
            m |= CTRL;
        }
        if (d.isAltKeyDown()) {
            m |= ALT;
        }
        if (d.isMetaKeyDown()) {
            m |= META;
        }
        return m;
    }

    /// Whether the chord is only a modifier being pressed, which a capture keeps waiting past.
    ///
    /// #### Returns
    ///
    /// true for a key code no shortcut can use
    public boolean isIncomplete() {
        return key == 0 || key == 0xffff;
    }

    /// The stored form.
    ///
    /// #### Returns
    ///
    /// the bare code with no modifiers, otherwise `"<modifiers>:<code>"`
    public String storageKey() {
        return modifiers == 0 ? String.valueOf(key) : modifiers + ":" + key;
    }

    /// Reads a stored form.
    ///
    /// #### Parameters
    ///
    /// - `s`: what `storageKey` wrote
    ///
    /// #### Returns
    ///
    /// the chord, or null when `s` is not one
    public static KeyChord fromStorage(String s) {
        int colon = s.indexOf(':');
        int mods = colon < 0 ? 0 : (int) Ask.number(s.substring(0, colon), -1);
        int code = (int) Ask.number(s.substring(colon + 1), 0);
        if (mods < 0 || code == 0) {
            return null;
        }
        return new KeyChord(mods, code);
    }

    /// Reads a typed shortcut such as `Ctrl+Shift+B`, `Cmd+K`, `Alt+F5`, `D` or a key code.
    ///
    /// #### Parameters
    ///
    /// - `spec`: the typed shortcut
    ///
    /// #### Returns
    ///
    /// the chord, or null when it names no key
    public static KeyChord parse(String spec) {
        int mods = 0;
        String rest = spec.trim();
        int plus = rest.indexOf('+', 1);
        while (plus > 0) {
            String m = rest.substring(0, plus).trim();
            if ("ctrl".equalsIgnoreCase(m) || "control".equalsIgnoreCase(m)) {
                mods |= CTRL;
            } else if ("cmd".equalsIgnoreCase(m) || "meta".equalsIgnoreCase(m) || "command".equalsIgnoreCase(m)) {
                mods |= META;
            } else if ("alt".equalsIgnoreCase(m) || "option".equalsIgnoreCase(m)) {
                mods |= ALT;
            } else if ("shift".equalsIgnoreCase(m)) {
                mods |= SHIFT;
            } else {
                return null;
            }
            rest = rest.substring(plus + 1).trim();
            plus = rest.indexOf('+', 1);
        }
        if (rest.length() == 1) {
            return new KeyChord(mods, rest.charAt(0));
        }
        if (rest.length() > 1 && (rest.charAt(0) == 'F' || rest.charAt(0) == 'f')) {
            int n = (int) Ask.number(rest.substring(1), 0);
            if (n >= 1 && n <= 12) {
                // the function keys as the ports report them
                return new KeyChord(mods, -20 - n);
            }
        }
        int code = (int) Ask.number(rest, 0);
        return code == 0 ? null : new KeyChord(mods, code);
    }

    /// The chord as a person reads it, such as `Ctrl+Shift+B`.
    ///
    /// #### Returns
    ///
    /// the readable form
    @Override
    public String toString() {
        StringBuilder b = new StringBuilder();
        if ((modifiers & CTRL) != 0) {
            b.append("Ctrl+");
        }
        if ((modifiers & META) != 0) {
            b.append("Cmd+");
        }
        if ((modifiers & ALT) != 0) {
            b.append("Alt+");
        }
        if ((modifiers & SHIFT) != 0) {
            b.append("Shift+");
        }
        if (key <= -21 && key >= -32) {
            b.append('F').append(-20 - key);
        } else if (key > 32 && key < 127) {
            b.append((char) key);
        } else if (key == 32) {
            b.append("Space");
        } else {
            b.append(key);
        }
        return b.toString();
    }

    /// What built-in shortcut the chord would take over.
    ///
    /// #### Returns
    ///
    /// the built-in's name, or null when the chord is free
    public String builtInConflict() {
        int primary = modifiers & (CTRL | META);
        if (primary == 0) {
            return null;
        }
        int others = modifiers & ~(CTRL | META);
        for (int i = 0; i < BUILT_IN.length; i++) {
            if (BUILT_IN[i][0] == others && BUILT_IN[i][1] == key) {
                return BUILT_IN_NAMES[i];
            }
        }
        return null;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof KeyChord && ((KeyChord) o).modifiers == modifiers && ((KeyChord) o).key == key;
    }

    @Override
    public int hashCode() {
        return modifiers * 31 + key;
    }
}
