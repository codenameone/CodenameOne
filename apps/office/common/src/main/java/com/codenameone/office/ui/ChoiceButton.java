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

import com.codename1.ui.Button;
import com.codename1.ui.Container;
import com.codename1.ui.FontImage;
import com.codename1.ui.Label;
import com.codename1.ui.layouts.BorderLayout;

/// A pop-up button that picks one of a few named choices, as every inspector's Effect,
/// Start and Direction rows do: the current choice and a chevron, and a menu of the
/// choices with the current one checked. It is the effect picker of the slides' build
/// panes and Build Order drawer, and anything else that picks from a short list.
public final class ChoiceButton extends Container {
    /// What hears a choice.
    public interface Listener {
        /// A choice was picked.
        ///
        /// #### Parameters
        ///
        /// - `index`: which
        void picked(int index);
    }

    private final Button button = new Button("", "PopUpButtonText");
    private final String[] labels;
    private int chosen;

    /// A picker.
    ///
    /// #### Parameters
    ///
    /// - `name`: the button's name, for tests and scripts
    /// - `label`: what it picks, for a screen reader
    /// - `labels`: the choices
    /// - `chosen`: the current one, -1 for a mixed selection
    /// - `listener`: what hears a choice
    public ChoiceButton(String name, String label, String[] labels, int chosen,
            final Listener listener) {
        super(new BorderLayout(), "PopUpButton");
        this.labels = labels;
        button.setName(name);
        button.setAccessibilityText(label);
        button.setFocusable(false);
        Label chevrons = new Label("", "PopUpChevron");
        chevrons.setMaterialIcon(FontImage.MATERIAL_UNFOLD_MORE, 2.6f);
        add(BorderLayout.CENTER, button);
        add(BorderLayout.EAST, chevrons);
        setLeadComponent(button);
        setChosen(chosen);
        button.addActionListener(e -> {
            Runnable[] acts = new Runnable[this.labels.length];
            for (int i = 0; i < acts.length; i++) {
                final int at = i;
                acts[i] = () -> {
                    setChosen(at);
                    listener.picked(at);
                };
            }
            Shell.popup(button, this.labels, this.chosen, acts);
        });
    }

    @Override
    protected com.codename1.ui.geom.Dimension calcPreferredSize() {
        // as wide for the widest choice as for the current one, so a column of pickers
        // lines up and none of them changes width when a choice is made
        com.codename1.ui.geom.Dimension d = super.calcPreferredSize();
        com.codename1.ui.plaf.Style st = button.getStyle();
        com.codename1.ui.Font f = st.getFont();
        int now = f.stringWidth(button.getText());
        int widest = now;
        for (int i = 0; i < labels.length; i++) {
            widest = Math.max(widest, f.stringWidth(labels[i]));
        }
        return new com.codename1.ui.geom.Dimension(d.getWidth() + widest - now, d.getHeight());
    }

    /// Shows another choice as the current one.
    ///
    /// #### Parameters
    ///
    /// - `index`: the choice, -1 for mixed
    public void setChosen(int index) {
        chosen = index;
        button.setText(index < 0 || index >= labels.length ? "Mixed" : labels[index]);
    }

    /// The current choice.
    ///
    /// #### Returns
    ///
    /// its index, -1 for mixed
    public int getChosen() {
        return chosen;
    }

    /// The button that opens the menu.
    ///
    /// #### Returns
    ///
    /// the button
    public Button getButton() {
        return button;
    }
}
