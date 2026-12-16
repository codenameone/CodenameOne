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

import com.codename1.components.SpanLabel;
import com.codename1.ui.CN;
import com.codename1.ui.Container;
import com.codename1.ui.Display;
import com.codename1.ui.Form;
import com.codename1.ui.geom.Dimension;
import com.codename1.ui.layouts.BorderLayout;

/// A bar of text that wraps to the width it is given, however narrow: a notice above the
/// status bar. Its height is measured at its real width (or, before it has one, at the
/// width its parent or the window will give it), never as one line of the whole text, so
/// a narrow window shows every word on as many rows as it takes.
public final class WrappingBanner extends Container {
    private final SpanLabel text;
    private int measuredAt = -1;

    /// A banner showing a text with an icon before it.
    ///
    /// #### Parameters
    ///
    /// - `message`: the text, which wraps
    /// - `textUiid`: the text's and the icon's style
    /// - `icon`: the icon, or null
    /// - `uiid`: the bar's style
    public WrappingBanner(String message, String textUiid, com.codename1.ui.Image icon, String uiid) {
        super(new BorderLayout(), uiid);
        text = new SpanLabel(message, textUiid);
        text.setIconUIID(textUiid);
        if (icon != null) {
            text.setIcon(icon);
        }
        add(BorderLayout.CENTER, text);
    }

    // the width this bar has, or will have once laid out
    private int widthToMeasure() {
        if (getWidth() > 0) {
            return getWidth();
        }
        Container p = getParent();
        while (p != null) {
            if (p.getWidth() > 0) {
                return p.getWidth() - p.getStyle().getHorizontalPadding() - getStyle().getHorizontalMargins();
            }
            p = p.getParent();
        }
        Form f = getComponentForm();
        return f != null && f.getWidth() > 0 ? f.getWidth() : Display.getInstance().getDisplayWidth();
    }

    @Override
    protected Dimension calcPreferredSize() {
        int w = Math.max(1, widthToMeasure());
        int inner = Math.max(1, w - getStyle().getHorizontalPadding() - text.getStyle().getHorizontalMargins());
        // the label lays its icon and text out at this width, so the text area splits its
        // rows at the width it will paint at
        int ow = text.getWidth();
        int oh = text.getHeight();
        text.setWidth(inner);
        text.setHeight(Math.max(1, oh));
        text.setShouldCalcPreferredSize(true);
        text.getTextComponent().setShouldCalcPreferredSize(true);
        text.layoutContainer();
        text.getTextComponent().setShouldCalcPreferredSize(true);
        text.setShouldCalcPreferredSize(true);
        int h = text.getPreferredH() + text.getStyle().getVerticalMargins() + getStyle().getVerticalPadding();
        text.setWidth(ow);
        text.setHeight(oh);
        return new Dimension(w, h);
    }

    @Override
    protected void laidOut() {
        super.laidOut();
        if (getWidth() > 0 && getWidth() != measuredAt) {
            measuredAt = getWidth();
            final int before = getHeight();
            CN.callSerially(() -> {
                setShouldCalcPreferredSize(true);
                if (getPreferredH() != before && getComponentForm() != null) {
                    getComponentForm().revalidate();
                }
            });
        }
    }
}
