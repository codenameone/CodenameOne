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
package com.codenameone.examples.hellocodenameone.tests;

import com.codename1.ui.Component;
import com.codename1.ui.Display;
import com.codename1.ui.Font;
import com.codename1.ui.FontImage;
import com.codename1.ui.Form;
import com.codename1.ui.Graphics;
import com.codename1.ui.Label;
import com.codename1.ui.geom.Dimension;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.plaf.Style;

/// Glyphs far larger than body text (issue #6393). The iOS Metal glyph atlas
/// once dropped any glyph whose bitmap passed 256px, so a 20mm Material icon
/// reserved its space and drew nothing. Every other test draws text under
/// 50px, which is why nothing caught it. Covered here, in fixed pixels so each
/// size lands in the same renderer path on every device:
///
/// - a FontImage icon at 300px, the reported case: above the atlas packing
///   cap, drawn from a texture of its own;
/// - a Material glyph drawn as text at 1300px: past the 1024px raster cap, so
///   it is rasterised smaller and scaled up by the quad. It is larger than a
///   phone screen on purpose and is clipped by the form.
public class LargeGlyphScreenshotTest extends BaseTest {
    private static final int ORANGE = 0xff8500;
    private static final int ICON_PX = 300;
    private static final int HUGE_PX = 1300;
    private static final int TOP_GAP = 16;

    @Override
    public boolean runTest() {
        Form form = createForm("Large glyphs", new BorderLayout(), "LargeGlyph");
        form.getContentPane().getAllStyles().setBgColor(ORANGE);
        form.getContentPane().getAllStyles().setBgTransparency(255);

        Style iconStyle = new Style();
        iconStyle.setFgColor(0xffffff);
        iconStyle.setBgTransparency(0);
        float mm = ICON_PX / (float) Display.getInstance().convertToPixels(1f);
        Label icon = new Label(FontImage.createMaterial(FontImage.MATERIAL_ACCOUNT_CIRCLE, iconStyle, mm));
        icon.getAllStyles().setBgTransparency(0);
        form.add(BorderLayout.NORTH, icon);
        form.add(BorderLayout.CENTER, new HugeGlyph());
        form.show();
        return true;
    }

    /// Paints one Material glyph at HUGE_PX straight through Graphics.drawString.
    private static final class HugeGlyph extends Component {
        private final Font font = FontImage.getMaterialDesignFont().derive(HUGE_PX, Font.STYLE_PLAIN);

        @Override
        public void paint(Graphics g) {
            g.setColor(0x1a237e);
            g.setFont(font);
            // drawString takes the top of the line, and a Material glyph sits
            // high in its em box (roughly 0.875em to 0.125em above the
            // baseline). Drawn at getY() its top lands ~500px down, below the
            // bottom of a small phone screen, so the capture showed nothing of
            // it there. Anchor the glyph's top just under the component's top
            // instead, so every screen shows a part of it.
            int baseline = getY() + TOP_GAP + HUGE_PX * 7 / 8;
            g.drawString(String.valueOf(FontImage.MATERIAL_HOME), getX(), baseline - font.getAscent());
        }

        @Override
        protected Dimension calcPreferredSize() {
            return new Dimension(HUGE_PX, HUGE_PX);
        }
    }
}
