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
package com.codename1.components;

import com.codename1.ui.Button;
import com.codename1.ui.Container;
import com.codename1.ui.Sheet;
import com.codename1.ui.events.ActionEvent;
import com.codename1.ui.events.ActionListener;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;

import java.util.ArrayList;
import java.util.List;

/// A list of actions that slides up from the bottom of the screen, with a
/// cancel button under it: the action sheet of iOS and the bottom sheet menu
/// of Material.
///
/// ```java
/// ActionSheet sheet = new ActionSheet("Photo");
/// sheet.addAction("Share", e -> Log.p("Share"));
/// sheet.addAction("Duplicate", e -> Log.p("Duplicate"));
/// sheet.addDestructiveAction("Delete", e -> Log.p("Delete"));
/// sheet.show();
/// ```
///
/// Picking an action closes the sheet and then calls its listener. A
/// destructive action is drawn in the UIID `ActionSheetDestructive`, red in
/// the native themes; the others use `ActionSheetItem` and the cancel button
/// `ActionSheetCancel`. `setCancelText(null)` removes the cancel button; the
/// sheet still closes by swiping it down or tapping outside it.
public class ActionSheet {
    private final String title;
    private final List<Object[]> actions = new ArrayList<Object[]>();
    private String cancelText = "Cancel";

    /// An action sheet without a title.
    public ActionSheet() {
        this(null);
    }

    /// An action sheet with a title.
    ///
    /// #### Parameters
    ///
    /// - `title`: the title over the actions, or null for none
    public ActionSheet(String title) {
        this.title = title;
    }

    /// Adds an action.
    ///
    /// #### Parameters
    ///
    /// - `text`: the label of the action
    /// - `l`: called when it is picked; may be null
    ///
    /// #### Returns
    ///
    /// this sheet, to chain calls
    public ActionSheet addAction(String text, ActionListener l) {
        actions.add(new Object[]{text, l, Boolean.FALSE});
        return this;
    }

    /// Adds an action that deletes or discards something, drawn in red.
    ///
    /// #### Parameters
    ///
    /// - `text`: the label of the action
    /// - `l`: called when it is picked; may be null
    ///
    /// #### Returns
    ///
    /// this sheet, to chain calls
    public ActionSheet addDestructiveAction(String text, ActionListener l) {
        actions.add(new Object[]{text, l, Boolean.TRUE});
        return this;
    }

    /// Sets the text of the cancel button; null removes it.
    ///
    /// #### Parameters
    ///
    /// - `text`: the text, "Cancel" by default
    ///
    /// #### Returns
    ///
    /// this sheet, to chain calls
    public ActionSheet setCancelText(String text) {
        cancelText = text;
        return this;
    }

    /// The number of actions, the cancel button not counted.
    public int getActionCount() {
        return actions.size();
    }

    /// Builds the sheet without showing it.
    ///
    /// #### Returns
    ///
    /// the sheet holding the actions
    public Sheet createSheet() {
        Sheet sheet = new Sheet(null, title == null ? "" : title);
        Container content = sheet.getContentPane();
        content.setLayout(new BorderLayout());
        Container list = new Container(BoxLayout.y(), Palette.uiid("ActionSheetList", "Container"));
        for (Object[] a : actions) {
            boolean destructive = Boolean.TRUE.equals(a[2]);
            Button b = new Button(String.valueOf(a[0]), destructive ? Palette.uiid("ActionSheetDestructive", "Button") : Palette.uiid("ActionSheetItem", "Button"));
            ActionListener l = a[1] instanceof ActionListener ? (ActionListener) a[1] : null;
            b.addActionListener(new Pick(sheet, l));
            list.add(b);
        }
        content.add(BorderLayout.CENTER, list);
        if (cancelText != null) {
            Button cancel = new Button(cancelText, Palette.uiid("ActionSheetCancel", "Button"));
            cancel.addActionListener(new Pick(sheet, null));
            content.add(BorderLayout.SOUTH, cancel);
        }
        return sheet;
    }

    /// Shows the sheet.
    ///
    /// #### Returns
    ///
    /// the sheet shown
    public Sheet show() {
        Sheet s = createSheet();
        s.show();
        return s;
    }

    private static final class Pick implements ActionListener {
        private final Sheet sheet;
        private final ActionListener target;

        Pick(Sheet sheet, ActionListener target) {
            this.sheet = sheet;
            this.target = target;
        }

        @Override
        public void actionPerformed(ActionEvent evt) {
            sheet.back();
            if (target != null) {
                target.actionPerformed(evt);
            }
        }
    }
}
