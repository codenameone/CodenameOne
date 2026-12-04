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
import com.codename1.ui.FontImage;
import com.codename1.ui.events.ActionEvent;
import com.codename1.ui.events.ActionListener;
import com.codename1.ui.layouts.BoxLayout;

/// A button with a main action and an arrow beside it that opens more
/// actions.
///
/// ```java
/// SplitButton save = new SplitButton("Save");
/// save.addActionListener(e -> Log.p("Save"));
/// save.addMenuAction("Save as...", e -> Log.p("Save as"));
/// save.addMenuAction("Save a copy", e -> Log.p("Save a copy"));
/// ```
///
/// The arrow opens the other actions in an action `Sheet` (`Sheet.addAction`). The two halves use
/// the UIIDs `SplitButton` and `SplitButtonArrow`.
public class SplitButton extends Container {
    private final Button main;
    private final Button arrow;
    private final java.util.List<Object[]> menuActions = new java.util.ArrayList<Object[]>();

    /// A split button with the given text on its main half.
    ///
    /// #### Parameters
    ///
    /// - `text`: the text of the main action
    public SplitButton(String text) {
        super(BoxLayout.x(), "Container");
        setUIID(Palette.uiid(this, "SplitButtonContainer", "Container"));
        main = new Button(text, Palette.uiid(this, "SplitButton", Palette.raised(this)));
        arrow = new Button("", Palette.uiid(this, "SplitButtonArrow", Palette.raised(this)));
        FontImage.setMaterialIcon(arrow, FontImage.MATERIAL_ARROW_DROP_DOWN);
        arrow.setAccessibilityText("More actions");
        arrow.addActionListener(new OpenMenu(this));
        add(main);
        add(arrow);
    }

    /// The button of the main action.
    public Button getMainButton() {
        return main;
    }

    /// The arrow that opens the other actions.
    public Button getArrowButton() {
        return arrow;
    }

    /// Adds a listener for the main action.
    ///
    /// #### Parameters
    ///
    /// - `l`: the listener
    public void addActionListener(ActionListener l) {
        main.addActionListener(l);
    }

    /// Removes a listener of the main action.
    ///
    /// #### Parameters
    ///
    /// - `l`: the listener
    public void removeActionListener(ActionListener l) {
        main.removeActionListener(l);
    }

    /// Adds an action to the menu behind the arrow.
    ///
    /// #### Parameters
    ///
    /// - `text`: the label of the action
    /// - `l`: called when it is picked
    public void addMenuAction(String text, ActionListener l) {
        menuActions.add(new Object[]{text, l});
    }

    /// The number of actions behind the arrow.
    public int getMenuActionCount() {
        return menuActions.size();
    }

    /// Opens the menu of other actions.
    public void showMenu() {
        com.codename1.ui.Sheet menu = new com.codename1.ui.Sheet(null, "");
        for (Object[] a : menuActions) {
            menu.addAction((String) a[0], (ActionListener) a[1]);
        }
        menu.show();
    }

    private static final class OpenMenu implements ActionListener {
        private final SplitButton owner;

        OpenMenu(SplitButton owner) {
            this.owner = owner;
        }

        @Override
        public void actionPerformed(ActionEvent evt) {
            owner.showMenu();
        }
    }
}
