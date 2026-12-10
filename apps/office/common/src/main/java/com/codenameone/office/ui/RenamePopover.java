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
package com.codenameone.office.ui;

import com.codename1.ui.CN;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Dialog;
import com.codename1.ui.Label;
import com.codename1.ui.TextField;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;

/// The popover a click on the window's title opens, as a Mac document window's does: the
/// name in a field, and where the file is. Return renames, Escape (or a click outside)
/// leaves the name as it was.
public final class RenamePopover {
    /// What a new name does.
    public interface Rename {
        /// The person confirmed a new name.
        ///
        /// #### Parameters
        ///
        /// - `name`: the new name, trimmed and not empty
        void renamed(String name);
    }

    private RenamePopover() {
    }

    /// Opens the popover under `anchor`.
    ///
    /// #### Parameters
    ///
    /// - `anchor`: the title it points at
    /// - `name`: the current name
    /// - `where`: where the file is, or null to leave the row out
    /// - `rename`: what a confirmed new name does
    public static void show(Component anchor, final String name, String where, final Rename rename) {
        final Dialog d = new Dialog(new BorderLayout());
        d.setDialogUIID("RenamePopover");
        d.getContentPane().setUIID("RenamePopoverBody");
        d.getTitleComponent().setVisible(false);
        d.getTitleArea().setUIID("Container");
        final TextField field = new TextField(name);
        field.setUIID("RenameField");
        field.setName("renameField");
        field.setColumns(Math.max(18, Math.min(36, name.length() + 4)));
        Container rows = new Container(BoxLayout.y());
        rows.add(row("Name", field));
        if (where != null && where.length() > 0) {
            Label w = new Label(where, "RenameValue");
            // the place can be selected and copied, like the rest of the window's text
            w.setTextSelectionEnabled(true);
            w.setName("renameWhere");
            rows.add(row("Where", w));
        }
        d.add(BorderLayout.CENTER, rows);
        final boolean[] done = new boolean[1];
        final Runnable commit = () -> {
            if (done[0]) {
                return;
            }
            done[0] = true;
            String t = field.getText().trim();
            d.dispose();
            if (t.length() > 0 && !t.equals(name)) {
                rename.renamed(t);
            }
        };
        // Return confirms; anything else that ends the popover (Escape, a click outside)
        // leaves the name alone, so only the done key renames
        field.setDoneListener(e -> commit.run());
        d.addKeyListener('\n', e -> commit.run());
        d.addKeyListener(27, e -> {
            done[0] = true;
            d.dispose();
        });
        d.getTextSelection().setEnabled(true);
        d.setDisposeWhenPointerOutOfBounds(true);
        d.setTransitionInAnimator(com.codename1.ui.animations.CommonTransitions.createEmpty());
        d.setTransitionOutAnimator(com.codename1.ui.animations.CommonTransitions.createEmpty());
        if (CN.isDesktop()) {
            // the name opens selected, so typing replaces it, as a Mac rename field does
            field.selectAll();
            CN.callSerially(field::startEditingAsync);
        }
        // under the title, pointing up at it, as a Mac title's popover opens
        d.setPopupDirectionBiasPortrait(Boolean.TRUE);
        d.showPopupDialog(anchor);
    }

    private static Container row(String label, Component value) {
        Label l = new Label(label, "RenameLabel");
        Container c = new Container(new BorderLayout(), "RenameRow");
        c.add(BorderLayout.WEST, l);
        c.add(BorderLayout.CENTER, value);
        return c;
    }
}
