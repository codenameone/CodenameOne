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
package com.codenameone.developerguide.dialogs;

import com.codename1.ui.Button;
import com.codename1.ui.Command;
import com.codename1.ui.Dialog;
import com.codename1.ui.layouts.BoxLayout;

/// The popup menu of the guide's Dialog section.
public final class PopupMenuSnippet {
    private PopupMenuSnippet() {
    }

    // tag::popup-menu[]
    /// A button that shows the current zoom and opens a menu of the others over itself.
    public static Button zoomButton() {
        final Button zoom = new Button("100%");
        zoom.addActionListener(e -> {
            Dialog menu = new Dialog(BoxLayout.y());
            Button current = null;
            for (String level : new String[] {"50%", "100%", "200%"}) {
                Button item = new Button(new Command(level));
                menu.add(item);
                if (level.equals(zoom.getText())) {
                    current = item;
                }
            }
            Command picked = menu.showPopupMenu(zoom, current);
            if (picked != null) {
                zoom.setText(picked.getCommandName());
            }
        });
        return zoom;
    }
    // end::popup-menu[]
}
