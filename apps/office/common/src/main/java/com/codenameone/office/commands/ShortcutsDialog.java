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

import com.codename1.ui.Button;
import com.codename1.ui.Container;
import com.codename1.ui.Dialog;
import com.codename1.ui.Label;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.layouts.FlowLayout;

/// The keyboard shortcuts editor: every command with its shortcut, a field per command that
/// takes the next key pressed with its modifiers, conflict checks and a reset.
public final class ShortcutsDialog {
    private ShortcutsDialog() {
    }

    /// A button that, once pressed, takes the next key with the modifiers held as a shortcut.
    public static final class KeyCapture extends Button {
        private final CommandSet set;
        private final String id;
        private final Label status;
        private boolean armed;

        KeyCapture(CommandSet set, String id, Label status) {
            this.set = set;
            this.id = id;
            this.status = status;
            setUIID("Button");
            refresh();
            addActionListener(e -> {
                armed = true;
                setText("Press a shortcut");
                requestFocus();
            });
        }

        /// Whether the field waits for a key.
        ///
        /// #### Returns
        ///
        /// true after a press, until a key is taken
        public boolean isArmed() {
            return armed;
        }

        /// Starts waiting for a key, as a press on the field does.
        public void arm() {
            armed = true;
        }

        @Override
        public void keyPressed(int keyCode) {
            if (!armed) {
                super.keyPressed(keyCode);
                return;
            }
            capture(new KeyChord(KeyChord.heldModifiers(), keyCode));
        }

        /// Takes a chord as the command's shortcut; a pressed modifier alone keeps waiting.
        ///
        /// #### Parameters
        ///
        /// - `chord`: the chord pressed
        public void capture(KeyChord chord) {
            if (chord.isIncomplete()) {
                return;
            }
            armed = false;
            String why = assign(set, id, chord);
            status.setText(why == null ? chord + " runs " + label(set, id) : why);
            refresh();
            if (getParent() != null) {
                getParent().revalidate();
            }
        }

        void refresh() {
            KeyChord c = set.chordFor(id);
            setText(c == null ? "None" : c.toString());
        }
    }

    private static String label(CommandSet set, String id) {
        OfficeCommand c = set.get(id);
        return c == null ? id : c.getLabel();
    }

    /// Binds a shortcut to a command unless it would take over a built-in shortcut or one
    /// another command has; the command's previous shortcut is dropped.
    ///
    /// #### Parameters
    ///
    /// - `set`: the commands
    /// - `id`: the command
    /// - `chord`: the shortcut
    ///
    /// #### Returns
    ///
    /// null when bound, otherwise why not
    public static String assign(CommandSet set, String id, KeyChord chord) {
        if (set.get(id) == null) {
            return "No command " + id;
        }
        String builtIn = chord.builtInConflict();
        if (builtIn != null) {
            return chord + " is already " + builtIn;
        }
        String other = set.boundTo(chord);
        if (other != null && !other.equals(id)) {
            return chord + " already runs " + label(set, other);
        }
        KeyChord old = set.chordFor(id);
        if (old != null) {
            set.bindChord(old, null);
        }
        set.bindChord(chord, id);
        Customizations.saveKeys(set);
        return null;
    }

    /// Removes every custom shortcut and keeps that.
    ///
    /// #### Parameters
    ///
    /// - `set`: the commands
    public static void reset(CommandSet set) {
        set.resetKeys();
        Customizations.saveKeys(set);
    }

    /// The editor's body: a row per command with its shortcut field.
    ///
    /// #### Parameters
    ///
    /// - `set`: the commands
    /// - `status`: where conflicts and results are reported
    ///
    /// #### Returns
    ///
    /// the scrolling list
    public static Container content(CommandSet set, Label status) {
        Container list = new Container(BoxLayout.y());
        list.setScrollableY(true);
        for (OfficeCommand c : set.all()) {
            Container row = new Container(new BorderLayout());
            row.add(BorderLayout.CENTER, new Label(c.getLabel()));
            row.add(BorderLayout.EAST, new KeyCapture(set, c.getId(), status));
            row.setName(c.getId());
            list.add(row);
        }
        return list;
    }

    /// Shows the editor.
    ///
    /// #### Parameters
    ///
    /// - `set`: the commands
    public static void show(final CommandSet set) {
        final Dialog d = new Dialog("Keyboard shortcuts", new BorderLayout());
        final Label status = new Label("Press a shortcut field, then the keys");
        final Container list = content(set, status);
        d.add(BorderLayout.NORTH, status);
        d.add(BorderLayout.CENTER, list);
        Button reset = new Button("Reset", "Button");
        reset.addActionListener(e -> {
            reset(set);
            for (int i = 0; i < list.getComponentCount(); i++) {
                com.codename1.ui.Component r = list.getComponentAt(i);
                if (r instanceof Container) {
                    Container c = (Container) r;
                    for (int j = 0; j < c.getComponentCount(); j++) {
                        if (c.getComponentAt(j) instanceof KeyCapture) {
                            ((KeyCapture) c.getComponentAt(j)).refresh();
                        }
                    }
                }
            }
            status.setText("Custom shortcuts removed");
            list.revalidate();
        });
        Button close = new Button("Close", "RaisedButton");
        close.addActionListener(e -> d.dispose());
        Container row = new Container(new FlowLayout(com.codename1.ui.Component.RIGHT));
        row.add(reset);
        row.add(close);
        d.add(BorderLayout.SOUTH, row);
        d.setDisposeWhenPointerOutOfBounds(true);
        d.show();
    }
}
