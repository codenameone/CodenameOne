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
import com.codename1.ui.CN;
import com.codename1.ui.Container;
import com.codename1.ui.Dialog;
import com.codename1.ui.Label;
import com.codename1.ui.TextField;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import java.util.List;

/// "Tell me what you want to do": finds any command of the editor by name, including the
/// ones that have no tool on the ribbon, and runs it.
public final class TellMe {
    private static final int MAX = 12;

    private TellMe() {
    }

    /// Opens the search.
    ///
    /// #### Parameters
    ///
    /// - `commands`: what to search
    public static void show(final CommandSet commands) {
        final Dialog d = new Dialog("Tell me", new BorderLayout());
        d.setDisposeWhenPointerOutOfBounds(true);
        final TextField q = new TextField("", "What do you want to do?", 24, TextField.ANY);
        q.setUIID("SearchField");
        final Container results = new Container(BoxLayout.y());
        results.setScrollableY(true);
        q.addDataChangedListener((type, index) -> fill(d, commands, results, q.getText()));
        q.addActionListener(e -> {
            List<OfficeCommand> found = commands.search(q.getText());
            if (!found.isEmpty()) {
                d.dispose();
                runFound(commands, found.get(0));
            }
        });
        d.add(BorderLayout.NORTH, q);
        d.add(BorderLayout.CENTER, results);
        fill(d, commands, results, "");
        CN.callSerially(q::startEditingAsync);
        d.showPacked(BorderLayout.CENTER, true);
    }

    private static void fill(final Dialog d, final CommandSet commands, Container results, String query) {
        results.removeAll();
        if (query.trim().length() == 0) {
            results.add(new Label("Type a command, such as \"word count\" or \"page break\".", "DialogBody"));
        } else {
            List<OfficeCommand> found = commands.search(query);
            if (found.isEmpty()) {
                results.add(new Label("No command matches.", "DialogBody"));
            }
            for (int i = 0; i < found.size() && i < MAX; i++) {
                final OfficeCommand c = found.get(i);
                Button b = new Button(c.getLabel() + "   " + c.getTab() + " \u203a " + c.getGroup(), "MenuItem");
                if (c.getIcon() != 0) {
                    b.setMaterialIcon(c.getIcon(), 3.4f);
                }
                b.setEnabled(c.isEnabled());
                b.addActionListener(e -> {
                    d.dispose();
                    runFound(commands, c);
                });
                results.add(b);
            }
        }
        results.revalidateLater();
    }

    static void runFound(CommandSet commands, OfficeCommand c) {
        if (!c.run((com.codename1.ui.Component) null)) {
            String why = c.getDisabledReason();
            Dialog.show(c.getLabel(), why == null ? "Not available now." : why, "OK", null);
            return;
        }
        commands.fireChanged();
    }
}
