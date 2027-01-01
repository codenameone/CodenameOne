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
package com.codename1.settings;

import com.codename1.ui.Command;
import com.codename1.ui.Form;
import com.codename1.ui.Toolbar;
import com.codename1.ui.events.ActionEvent;
import com.codename1.ui.events.ActionListener;
import com.codename1.ui.layouts.BorderLayout;

/// The settings screen `Settings#show()` opens: a `SettingsPanel` in a form of its own,
/// with a back command and a search field. A change is stored the moment it is made; there
/// is no save button.
///
/// In the `SettingsPanel.NAVIGATION` presentation the back command returns from a section's
/// page to the list of sections before it leaves the screen, and the title names the
/// section shown.
///
/// An application rarely needs this class directly; it is public so the screen can be
/// shown from a custom command, filtered from code or given another presentation.
public class SettingsForm extends Form {
    private final Form previous;
    private final SettingsPanel panel;
    // back to the list of sections, while one is open and there is no form to go back to
    private Command sectionBack;

    /// Creates the screen.
    ///
    /// #### Parameters
    ///
    /// - `previous`: the form its back command returns to, or null for none
    public SettingsForm(Form previous) {
        super(Settings.getTitle(), new BorderLayout());
        this.previous = previous;
        panel = new SettingsPanel();
        add(BorderLayout.CENTER, panel);
        if (getToolbar() == null) {
            setToolbar(new Toolbar());
            // A toolbar installed after the constructor starts out without the title.
            setTitle(Settings.getTitle());
        }
        if (previous != null) {
            getToolbar().setBackCommand(new Command("") {
                @Override
                public void actionPerformed(ActionEvent evt) {
                    back();
                }
            });
        }
        getToolbar().addSearchCommand(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent evt) {
                Object src = evt.getSource();
                String text = src instanceof String ? (String) src : "";
                setFilter(text);
            }
        });
        panel.addSectionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent evt) {
                String s = panel.getPresentation() == SettingsPanel.NAVIGATION ? panel.getSection() : null;
                setTitle(s == null ? Settings.getTitle() : s);
                updateSectionBack(s != null);
            }
        });
    }

    private void updateSectionBack(boolean open) {
        if (previous != null || open == (sectionBack != null)) {
            return;
        }
        if (open) {
            sectionBack = new Command("") {
                @Override
                public void actionPerformed(ActionEvent evt) {
                    back();
                }
            };
            getToolbar().setBackCommand(sectionBack);
        } else {
            getToolbar().removeCommand(sectionBack);
            setBackCommand(null);
            sectionBack = null;
        }
        getToolbar().revalidateLater();
    }

    // a section's page goes back to the list of sections, the list to the previous form
    private void back() {
        if (panel.getPresentation() == SettingsPanel.NAVIGATION && panel.getSection() != null) {
            panel.setSection(null);
            return;
        }
        if (previous != null) {
            previous.showBack();
        }
    }

    /// The panel this screen shows.
    ///
    /// #### Returns
    ///
    /// the panel
    public SettingsPanel getPanel() {
        return panel;
    }

    /// Shows only the settings whose title, description or group contains
    /// `text`, ignoring case. Empty shows all of them.
    ///
    /// #### Parameters
    ///
    /// - `text`: the text to look for
    public void setFilter(String text) {
        panel.setFilter(text);
    }

    /// Whether advanced settings are shown.
    ///
    /// #### Returns
    ///
    /// true when they are
    public boolean isShowAdvanced() {
        return panel.isShowAdvanced();
    }

    /// Shows or hides the advanced settings.
    ///
    /// #### Parameters
    ///
    /// - `show`: true to show them
    public void setShowAdvanced(boolean show) {
        panel.setShowAdvanced(show);
    }

    /// Rebuilds the list from the registry, for after settings were added or
    /// the unlock state changed.
    public final void rebuild() {
        panel.rebuild();
    }
}
