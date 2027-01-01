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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import java.awt.GraphicsEnvironment;
import java.awt.Toolkit;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import javax.swing.Action;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/// Command-A, C, X and V in a field being edited act on the field. The look and feel binds
/// them to Control, so on a Mac they fell through to the window's menu bar, whose Copy
/// copied the document under the field and whose Select All selected all of it. A binding
/// on the field itself is consulted before any menu accelerator.
class JavaSEPortEditShortcutsTest {

    private static final class Field extends JTextField {
        final StringBuilder calls = new StringBuilder();

        Field(String text) {
            super(text);
        }

        @Override
        public void copy() {
            calls.append("copy ");
        }

        @Override
        public void cut() {
            calls.append("cut ");
        }

        @Override
        public void paste() {
            calls.append("paste ");
        }
    }

    private static void press(Field f, int vk) {
        KeyStroke ks = KeyStroke.getKeyStroke(vk, Toolkit.getDefaultToolkit().getMenuShortcutKeyMask());
        Object name = f.getInputMap().get(ks);
        assertNotNull(name, "the field binds " + ks);
        Action a = f.getActionMap().get(name);
        assertNotNull(a, "the field has the action " + name);
        a.actionPerformed(new ActionEvent(f, ActionEvent.ACTION_PERFORMED, String.valueOf(name)));
    }

    /// A field is edited without a display too, by a test; there is no shortcut key to bind then.
    @Test
    void aFieldCanBeEditedWithoutADisplay() {
        Assumptions.assumeTrue(GraphicsEnvironment.isHeadless(), "the toolkit throws only without a display");
        JavaSEPort.bindMenuShortcutEditKeys(new Field("quarterly report"));
    }

    @Test
    void menuShortcutKeysEditTheField() {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "needs the menu shortcut key");
        Field f = new Field("quarterly report");
        JavaSEPort.bindMenuShortcutEditKeys(f);
        press(f, KeyEvent.VK_A);
        assertEquals("quarterly report", f.getSelectedText(), "Command-A selects the field's text");
        press(f, KeyEvent.VK_C);
        press(f, KeyEvent.VK_X);
        press(f, KeyEvent.VK_V);
        assertEquals("copy cut paste ", f.calls.toString(), "Command-C, X and V reach the field");
    }
}
