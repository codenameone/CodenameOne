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

import com.codename1.io.Preferences;
import com.codename1.ui.Button;
import com.codename1.ui.CN;
import com.codename1.ui.Container;
import com.codename1.ui.FontImage;
import com.codename1.ui.layouts.BoxLayout;

/// One disclosure group of an inspector, as Keynote, Pages and Numbers fold each section of
/// their sidebars: a title with a triangle that opens and closes it, remembered per section,
/// and the rows under it. Every editor's inspector makes its sections through
/// [InspectorPane#section(String)], so they open, close and look the same everywhere.
public final class InspectorSection {
    private final Button head;
    private final Container content = new Container(BoxLayout.y());
    private final String key;

    /// Makes a section.
    ///
    /// #### Parameters
    ///
    /// - `title`: the title on its head
    /// - `key`: the preference that remembers whether it is open
    public InspectorSection(String title, String key) {
        this.key = key;
        content.setName("inspector.group:" + title);
        head = new Button(title, "InspectorSection");
        head.setName("inspector.section:" + title);
        head.setFocusable(false);
        head.setGap(Shell.mm(1));
        setOpen(Preferences.get(key, true));
        head.addActionListener(e -> {
            boolean open = content.isHidden();
            Preferences.set(key, open);
            setOpen(open);
            Container p = content.getParent();
            if (p != null) {
                p.revalidate();
            }
        });
    }

    /// The hairline that separates a section from the one before it.
    ///
    /// #### Returns
    ///
    /// the rule
    public static Container rule() {
        Container rule = new Container();
        rule.setUIID("InspectorRule");
        rule.setPreferredH(Math.max(1, CN.convertToPixels(0.2f)));
        return rule;
    }

    /// The title with its disclosure triangle.
    ///
    /// #### Returns
    ///
    /// the head
    public Button getHead() {
        return head;
    }

    /// Where the section's rows go.
    ///
    /// #### Returns
    ///
    /// the rows' container
    public Container getContent() {
        return content;
    }

    /// Whether the rows show.
    ///
    /// #### Returns
    ///
    /// true when open
    public boolean isOpen() {
        return !content.isHidden();
    }

    /// Opens or closes the section, and remembers it.
    ///
    /// #### Parameters
    ///
    /// - `open`: true to show the rows
    public void setOpen(boolean open) {
        Preferences.set(key, open);
        content.setHidden(!open);
        content.setVisible(open);
        // the button keeps the icon's character, so a switch to dark mode redraws it in the
        // dark style's colour; a FontImage made once stayed the light colour, invisible on dark
        head.setMaterialIcon(open ? FontImage.MATERIAL_ARROW_DROP_DOWN : FontImage.MATERIAL_ARROW_RIGHT, 3.6f);
    }
}
