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
package com.codename1.impl.html5;

public final class JavaScriptKeyboardInteractionAdapter {
    private JavaScriptKeyboardInteractionAdapter() {
    }

    public interface KeyEventView {
        int getKeyCode();
        int getCharCode();
        boolean isShiftKey();
    }

    /// The arrows, as the desktop port reports them. The browser's own codes (37 to 40) are
    /// also the characters `%`, `&`, `'` and `(`, so a typed parenthesis read as Down.
    public static final int GAME_KEY_UP = -91;
    public static final int GAME_KEY_DOWN = -92;
    public static final int GAME_KEY_LEFT = -93;
    public static final int GAME_KEY_RIGHT = -94;

    /// Delete, as the desktop port reports it. The browser's 46 is also the character `.`.
    public static final int KEY_DELETE = 127;

    /// F2 while a grid has the focus: `com.codename1.ui.table.DataGrid.KEY_CODE_F2`.
    public static final int KEY_GRID_F2 = -0xF2;

    /// What [#keyPoint] answers for an event without a `key`, as old browsers send.
    public static final int KEY_ABSENT = -2;

    /// What [#keyPoint] answers for a named key (`Home`, `F5`, `Dead`): it types nothing.
    public static final int KEY_NAMED = -1;

    /// What [#keyPoint] answers for F2.
    public static final int KEY_NAMED_F2 = -3;

    /// The event's `key`, read in the page as a number: the code point a key types, or one
    /// of [#KEY_ABSENT], [#KEY_NAMED] and [#KEY_NAMED_F2]. Telling a character from a key
    /// name is done where the string is, so a name such as `Shift` or `F5` can never be taken
    /// for its first letter, and a character outside the Basic Multilingual Plane arrives as
    /// one code point.
    public static final String KEY_POINT_SCRIPT = "var k = evt.key; if (typeof k !== 'string' || k.length === 0) return -2;"
            + " if (k === 'F2') return -3; if (k.length === 1) return k.charCodeAt(0);"
            + " var c = k.codePointAt(0); return k.length === 2 && c > 0xFFFF ? c : -1;";

    /// The code Codename One sees for a key that went down.
    ///
    /// A key that types something is the character it types, read from the event's `key`,
    /// as the desktop port reports the key's character. The browser's `keyCode` names a
    /// key, not a character: it was passed on for everything but the letters, so `=`
    /// arrived as 187 (right-pointing double angle quote, U+00BB) and `-` as 189, and a letter took its character from the last
    /// keypress, which an overlapping key had already replaced. A key that types nothing
    /// keeps a code that can never be read as a character.
    ///
    /// @param keyCode the event's `keyCode`
    /// @param keyPoint the event's `key` as [#KEY_POINT_SCRIPT] reads it
    /// @param charCode the event's `charCode`
    /// @param lastCharCode the character of the last keypress, for a browser without `key`
    /// @param gridFocused whether a grid has the focus, which takes F2 as "edit the cell"
    public static int translateKeyCode(int keyCode, int keyPoint, int charCode, int lastCharCode,
            boolean gridFocused) {
        switch (keyCode) {
            case 37:
                return GAME_KEY_LEFT;
            case 38:
                return GAME_KEY_UP;
            case 39:
                return GAME_KEY_RIGHT;
            case 40:
                return GAME_KEY_DOWN;
            case 8:
            case 9:
            case 13:
            case 27:
            case 16:
            case 17:
            case 18:
            case 91:
            case 92:
            case 93:
            case 224:
                // Backspace, Tab, Enter, Escape and the modifiers keep the codes they always had
                return keyCode;
            case 46:
                return KEY_DELETE;
            default:
                break;
        }
        if (keyPoint >= 0) {
            return keyPoint;
        }
        if (keyPoint == KEY_NAMED_F2 && gridFocused) {
            return KEY_GRID_F2;
        }
        if (keyPoint != KEY_ABSENT) {
            // Home, End, the page keys, the function keys, a dead key: a name, never a character
            return -Math.abs(keyCode == 0 ? 1 : keyCode);
        }
        if (keyCode >= 'A' && keyCode <= 'Z') {
            return charCode != 0 ? charCode : lastCharCode;
        }
        return keyCode;
    }

    /// Whether a key types a character, rather than being a shortcut or a key without one.
    /// AltGr, which types `@` and `[` on many keyboards, arrives as Ctrl and Alt together.
    ///
    /// @param code the code [#translateKeyCode] gave the key
    /// @param ctrl whether Ctrl is held
    /// @param meta whether Cmd or the Windows key is held
    /// @param alt whether Alt is held
    public static boolean typesCharacter(int code, boolean ctrl, boolean meta, boolean alt) {
        return code >= 32 && code != KEY_DELETE && !meta && ctrl == alt;
    }

    public interface EditingState {
        boolean isEditing();
    }

    public interface BacksideHooks {
        void installBacksideHooksInUserInteraction();
    }

    public interface KeyDispatch {
        void preventDefault();
        void nativeCallSerially(Runnable runnable);
        void callSerially(Runnable runnable);
        void setShiftKeyDown(boolean down);
        void setLastCharCode(int code);
        int translateKeyCode(KeyEventView event);
        void keyPressed(int code);
        void keyReleased(int code);
        void editFocusedTextArea(KeyEventView event);
    }

    /// The code each held key went down with, by the browser's key code, so that its keyup
    /// is reported with that code.
    ///
    /// A keyup carries no character, and a letter's code comes from the last character
    /// typed. With two keys down at once -- ordinary fast typing -- the first key up was
    /// reported as the second: Display released the second key while it was still down,
    /// dropped the second key's own release as one whose press it never saw, and held the
    /// first. A key whose keyup never came (the page lost focus while it was down) is
    /// overwritten by its next press, and the oldest is dropped when the table fills.
    static final class PressedKeys {
        private static final int SIZE = 16;
        private final int[] keyCodes = new int[SIZE];
        private final int[] codes = new int[SIZE];
        private int count;
        // which press each is, counted from 1
        private final int[] presses = new int[SIZE];
        private int lastPress;

        /// Remembers `code` as the code `keyCode` went down with, and returns it.
        int pressed(int keyCode, int code) {
            int n = count;
            for (int i = 0; i < n; i++) {
                if (keyCodes[i] == keyCode) {
                    codes[i] = code;
                    return code;
                }
            }
            if (n == SIZE) {
                System.arraycopy(keyCodes, 1, keyCodes, 0, n - 1);
                System.arraycopy(codes, 1, codes, 0, n - 1);
                System.arraycopy(presses, 1, presses, 0, n - 1);
                n--;
            }
            keyCodes[n] = keyCode;
            codes[n] = code;
            lastPress++;
            presses[n] = lastPress;
            count = n + 1;
            return code;
        }

        /// Whether `keyCode` went down here and has not come up.
        boolean isDown(int keyCode) {
            for (int i = 0; i < count; i++) {
                if (keyCodes[i] == keyCode) {
                    return true;
                }
            }
            return false;
        }

        /// The number of the latest press with `code` that has not come up, or 0.
        int pressOf(int code) {
            int press = 0;
            for (int i = 0; i < count; i++) {
                if (codes[i] == code && presses[i] > press) {
                    press = presses[i];
                }
            }
            return press;
        }

        /// Forgets a press by its number, if it has not come up. By number, as the same key can
        /// be down again: the second letter of `aa`, still to be typed on its release.
        void forgetPress(int press) {
            for (int i = 0; i < count; i++) {
                if (presses[i] == press) {
                    released(keyCodes[i], 0);
                    return;
                }
            }
        }

        /// The code `keyCode` went down with, forgotten now that it is up, or `code` when
        /// its press was never seen.
        int released(int keyCode, int code) {
            int n = count;
            for (int i = 0; i < n; i++) {
                if (keyCodes[i] == keyCode) {
                    int pressedCode = codes[i];
                    System.arraycopy(keyCodes, i + 1, keyCodes, i, n - i - 1);
                    System.arraycopy(codes, i + 1, codes, i, n - i - 1);
                    System.arraycopy(presses, i + 1, presses, i, n - i - 1);
                    count = n - 1;
                    return pressedCode;
                }
            }
            return code;
        }
    }

    public static boolean shouldPreventDefaultOnKeyDown(boolean editing, KeyEventView event) {
        return !editing && (event.getKeyCode() == 9 || event.getKeyCode() == 11);
    }

    /** How many keys were pressed while Shift was held, Shift itself among them. */
    private static int pressesWithShift;

    public static void handleKeyDown(final EditingState editingState, final BacksideHooks hooks, final KeyDispatch dispatch, final KeyEventView event,
            final PressedKeys pressedKeys) {
        if (shouldPreventDefaultOnKeyDown(editingState.isEditing(), event)) {
            dispatch.preventDefault();
        }
        hooks.installBacksideHooksInUserInteraction();
        dispatch.nativeCallSerially(new Runnable() {
            @Override
            public void run() {
                // Every key says whether Shift is held: a key sent by a tool, or one whose Shift was
                // pressed while another window had the keyboard, comes without a Shift of its own.
                boolean shift = event.getKeyCode() == 16 || event.isShiftKey();
                if (shift) {
                    pressesWithShift++;
                }
                dispatch.setShiftKeyDown(shift);
                if (event.getCharCode() != 0) {
                    dispatch.setLastCharCode(event.getCharCode());
                }
                dispatch.keyPressed(pressedKeys.pressed(event.getKeyCode(), dispatch.translateKeyCode(event)));
            }
        });
    }

    public static void handleKeyUp(final BacksideHooks hooks, final KeyDispatch dispatch, final KeyEventView event,
            final PressedKeys pressedKeys) {
        hooks.installBacksideHooksInUserInteraction();
        dispatch.nativeCallSerially(new Runnable() {
            @Override
            public void run() {
                if (event.getKeyCode() == 16) {
                    final int before = pressesWithShift;
                    // Behind the keys that were pressed with it, which may still be waiting for the
                    // event thread: a quick Shift-Tab went forward. The first turn may belong to the
                    // cycle that has not looked at those keys yet, the one after it cannot.
                    dispatch.callSerially(new Runnable() {
                        @Override
                        public void run() {
                            dispatch.callSerially(new Runnable() {
                                @Override
                                public void run() {
                                    // Unless it is down again by now.
                                    if (before == pressesWithShift) {
                                        dispatch.setShiftKeyDown(false);
                                    }
                                }
                            });
                        }
                    });
                }
                dispatch.keyReleased(pressedKeys.released(event.getKeyCode(), dispatch.translateKeyCode(event)));
            }
        });
    }

    public static void handleKeyPress(final EditingState editingState, final BacksideHooks hooks, final KeyDispatch dispatch, final KeyEventView event) {
        if (editingState.isEditing()) {
            return;
        }
        if (event.getCharCode() != 0) {
            dispatch.setLastCharCode(event.getCharCode());
        }
        hooks.installBacksideHooksInUserInteraction();
        dispatch.nativeCallSerially(new Runnable() {
            @Override
            public void run() {
                if (event.getCharCode() != 0) {
                    dispatch.setLastCharCode(event.getCharCode());
                }
            }
        });
        dispatch.callSerially(new Runnable() {
            @Override
            public void run() {
                dispatch.editFocusedTextArea(event);
            }
        });
    }
}
