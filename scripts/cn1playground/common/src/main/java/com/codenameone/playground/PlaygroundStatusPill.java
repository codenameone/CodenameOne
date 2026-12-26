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
package com.codenameone.playground;

import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Display;
import com.codename1.ui.Label;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.plaf.RoundBorder;
import com.codename1.ui.plaf.Style;

final class PlaygroundStatusPill extends Container {
    private final Label dot;
    private final Label text;
    private final Container textWrap;
    private final Container dotWrap;
    private boolean darkMode;
    private boolean failed;
    private boolean busy;

    PlaygroundStatusPill(boolean darkMode) {
        super(BoxLayout.x());
        this.darkMode = darkMode;

        // The dot is a circle rendered via RoundBorder. It's built as its own
        // wrapper so BoxLayout.x's center alignment lines it up with the label
        // regardless of font ascent differences.
        dot = new Label(" ");
        int dotSize = Display.getInstance().convertToPixels(1.8f);
        dot.setPreferredW(dotSize);
        dot.setPreferredH(dotSize);
        dot.getAllStyles().setPadding(0, 0, 0, 0);
        dot.getAllStyles().setMargin(0, 0, 0, 0);
        dot.getAllStyles().setPaddingUnit(Style.UNIT_TYPE_PIXELS);
        dot.getAllStyles().setMarginUnit(Style.UNIT_TYPE_PIXELS);

        text = new Label("Live");
        text.getAllStyles().setPadding(0, 0, 0, 0);

        // Wrap the dot in a centering container; BoxLayout.x aligns children to
        // their own top edge, so wrapping in FlowLayout(CENTER, CENTER) gives us
        // a cross-axis-centered dot. Right margin matches the 1.3 mm gap used
        // between icons and labels in the top-bar buttons.
        dotWrap = new Container(new com.codename1.ui.layouts.FlowLayout(Component.CENTER, Component.CENTER));
        dotWrap.getAllStyles().setBgTransparency(0);
        dotWrap.getAllStyles().setPadding(0, 0, 0, 0);
        dotWrap.getAllStyles().setPaddingUnit(Style.UNIT_TYPE_DIPS);
        dotWrap.getAllStyles().setPadding(0f, 0f, 0f, 2f);
        dotWrap.getAllStyles().setMarginUnit(Style.UNIT_TYPE_DIPS);
        dotWrap.getAllStyles().setMargin(0f, 0f, 0f, 0f);
        dotWrap.add(dot);

        textWrap = new Container(new com.codename1.ui.layouts.FlowLayout(Component.LEFT, Component.CENTER));
        textWrap.getAllStyles().setBgTransparency(0);
        textWrap.getAllStyles().setPadding(0, 0, 0, 0);
        textWrap.getAllStyles().setMargin(0, 0, 0, 0);
        textWrap.add(text);

        add(dotWrap);
        add(textWrap);
        applyState(false, darkMode, "Live");
    }

    void setDarkMode(boolean dark) {
        this.darkMode = dark;
        applyState(failed, dark, text.getText());
    }

    /// Collapses the pill to a dot-only form for mobile. Both the text label
    /// AND its wrap get hidden so the whole pill shrinks to just the coloured
    /// dot rather than keeping the original width with an empty space to the
    /// right of the dot.
    void setCompactDot(boolean compact) {
        text.setVisible(!compact);
        text.setHidden(compact);
        textWrap.setVisible(!compact);
        textWrap.setHidden(compact);
        // The gap to the text goes with the text.
        dotWrap.getAllStyles().setPadding(0f, 0f, 0f, compact ? 0f : 2f);
        if (getComponentForm() != null) {
            revalidate();
        }
    }

    /** Neither live nor failed: something has to finish first. */
    void showBusy(String label) {
        failed = false;
        busy = true;
        applyState(false, darkMode, label);
    }

    void showLive() {
        busy = false;
        failed = false;
        applyState(false, darkMode, "Live");
    }

    void showFailed() {
        busy = false;
        failed = true;
        applyState(true, darkMode, "Build failed");
    }

    boolean isFailed() {
        return failed;
    }

    private void applyState(boolean error, boolean dark, String label) {
        text.setText(label);
        String pillUiid;
        String labelUiid;
        int dotColor;
        if (error) {
            pillUiid = dark ? "PlaygroundStatusPillErrorDark" : "PlaygroundStatusPillError";
            labelUiid = dark ? "PlaygroundStatusLabelErrorDark" : "PlaygroundStatusLabelError";
            dotColor = dark ? 0xFF6B6B : 0xD93636;
        } else {
            pillUiid = dark ? "PlaygroundStatusPillDark" : "PlaygroundStatusPill";
            labelUiid = dark ? "PlaygroundStatusLabelDark" : "PlaygroundStatusLabel";
            dotColor = busy ? (dark ? 0x4D86FF : 0x2F6BFF) : (dark ? 0xB8D532 : 0x8FB81E);
        }
        // Only the outer container carries the pill border/background. The inner
        // label uses its own UIID (transparent background, no border) so the pill
        // effect isn't drawn twice.
        setUIID(pillUiid);
        text.setUIID(labelUiid);
        RoundBorder circle = RoundBorder.create()
                .rectangle(false)
                .color(dotColor);
        dot.getAllStyles().setBorder(circle);
        dot.getAllStyles().setBgColor(dotColor);
        dot.getAllStyles().setBgTransparency(255);
        if (getComponentForm() != null) {
            revalidate();
        }
    }
}
