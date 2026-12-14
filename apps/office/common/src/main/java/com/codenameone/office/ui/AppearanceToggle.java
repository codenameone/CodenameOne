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
import com.codename1.ui.Graphics;
import com.codename1.ui.layouts.BoxLayout;

/// The window's quick appearance switch: three icon segments, Light, Dark and Automatic,
/// at the right of the title bar on the home screen and in every editor. It writes the
/// same stored mode as Settings, Appearance, Theme, so either one moves the other.
public final class AppearanceToggle extends Container {
    private static final int[] MODES = {Appearance.LIGHT, Appearance.DARK, Appearance.SYSTEM};
    private static final char[] ICONS = {FontImage.MATERIAL_LIGHT_MODE, FontImage.MATERIAL_DARK_MODE,
        FontImage.MATERIAL_BRIGHTNESS_AUTO};
    private static final String[] NAMES = {"Light", "Dark", "Automatic"};
    private static final String[] KEYS = {"light", "dark", "automatic"};
    private static final String[] TIPS = {"Light appearance", "Dark appearance",
        "Automatic: follow the system's light or dark setting"};

    private final Button[] segments = new Button[MODES.length];
    private int shown = -1;

    /// A toggle showing the stored mode.
    public AppearanceToggle() {
        super(BoxLayout.x(), "AppearanceToggle");
        setName("appearance.toggle");
        for (int i = 0; i < MODES.length; i++) {
            final int mode = MODES[i];
            Button b = new Button("", "AppearanceSegment");
            b.setMaterialIcon(ICONS[i], 3.2f);
            b.setTooltip(TIPS[i]);
            b.setName("appearance." + KEYS[i]);
            // an icon alone says nothing to a screen reader
            b.setAccessibilityText("Appearance: " + NAMES[i]);
            b.setFocusable(false);
            b.addActionListener(e -> {
                if (Appearance.getMode() != mode) {
                    Appearance.setMode(mode);
                }
                sync();
            });
            segments[i] = b;
            add(b);
        }
        sync();
    }

    /// The segment for a mode, for tests and automation.
    ///
    /// #### Parameters
    ///
    /// - `mode`: `Appearance.LIGHT`, `DARK` or `SYSTEM`
    ///
    /// #### Returns
    ///
    /// the segment's button
    public Button segment(int mode) {
        for (int i = 0; i < MODES.length; i++) {
            if (MODES[i] == mode) {
                return segments[i];
            }
        }
        throw new IllegalArgumentException("mode " + mode);
    }

    /// Selects the segment of the stored mode; a no-op when it already shows.
    public void sync() {
        int mode = Appearance.getMode();
        if (mode == shown) {
            return;
        }
        shown = mode;
        for (int i = 0; i < MODES.length; i++) {
            boolean on = MODES[i] == mode;
            segments[i].setUIID(on ? "AppearanceSegmentSelected" : "AppearanceSegment");
            segments[i].setMaterialIcon(ICONS[i], 3.2f);
        }
    }

    @Override
    protected void initComponent() {
        super.initComponent();
        sync();
    }

    @Override
    public void paint(Graphics g) {
        // Settings changes the mode from another window: the next paint catches up
        int before = shown;
        sync();
        if (before != shown) {
            setShouldCalcPreferredSize(true);
            repaint();
        }
        super.paint(g);
    }
}
