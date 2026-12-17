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
import com.codename1.ui.Container;
import com.codename1.ui.FontImage;
import com.codename1.ui.Label;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codenameone.office.model.PartKind;

/// The offer of a tour the first time an editor opens: a banner above the status bar that
/// asks and blocks nothing. It is shown once per editor; the tour stays on the Help menu.
public final class TourBanner {
    /// The name of the banner, for tests and the accessibility tree.
    public static final String NAME = "tour.banner";
    private static final String PREF = "office.tourOffered.";

    private TourBanner() {
    }

    /// Whether an editor's tour was offered already.
    ///
    /// #### Parameters
    ///
    /// - `kind`: the editor's kind
    ///
    /// #### Returns
    ///
    /// true once offered
    public static boolean wasOffered(PartKind kind) {
        return Preferences.get(PREF + kind.name(), false);
    }

    /// Forgets that an editor's tour was offered, so its next open offers it again.
    ///
    /// #### Parameters
    ///
    /// - `kind`: the editor's kind
    public static void reset(PartKind kind) {
        Preferences.delete(PREF + kind.name());
    }

    /// Offers the tour in an editor that has never offered it.
    ///
    /// #### Parameters
    ///
    /// - `shell`: the editor's frame
    /// - `kind`: the editor's kind
    /// - `start`: starts the tour
    ///
    /// #### Returns
    ///
    /// true when the banner was shown
    public static boolean offer(final EditorShell shell, PartKind kind, final Runnable start) {
        if (wasOffered(kind)) {
            return false;
        }
        Preferences.set(PREF + kind.name(), true);
        Container banner = new Container(new BorderLayout(), "StatusBar");
        banner.setName(NAME);
        // a phone has room beside the buttons for two words: the long sentence was cut to
        // "New to Quantum Docs? T" there
        Label text = new Label(HomeScreen.isNarrow() ? "New here?"
                : "New to " + kind.getAppName() + "? Take a quick tour.", "StatusText");
        text.setMaterialIcon(FontImage.MATERIAL_TOUR);
        Button go = new Button("Take the tour", "ToolLabel");
        go.setName(NAME + ".start");
        go.setFocusable(false);
        Button no = Shell.tool(FontImage.MATERIAL_CLOSE, "Not now", e -> shell.setBanner(null));
        no.setName(NAME + ".dismiss");
        go.addActionListener(e -> {
            shell.setBanner(null);
            start.run();
        });
        banner.add(BorderLayout.CENTER, text);
        banner.add(BorderLayout.EAST, BoxLayout.encloseXCenter(go, no));
        shell.setBanner(banner);
        return true;
    }
}
