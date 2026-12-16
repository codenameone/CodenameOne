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
import com.codename1.testing.junit.CodenameOneTest;
import com.codename1.ui.CN;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Display;
import com.codename1.ui.Font;
import com.codename1.ui.FontImage;
import com.codename1.ui.Label;
import com.codename1.ui.TextArea;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// The view-only notice above an editor's status bar wraps at every window width: no word
/// runs off its right edge and the bar is as tall as its rows.
@CodenameOneTest
public class WrappingBannerTest {
    private static final String NOTICE = "View only in Google Docs: your changes are saved to \"Board minutes "
            + "(your copy)\" in your My Drive, and the original stays as it is.";

    // this display's pixels for a length in CSS pixels
    private static int px(double cssPx) {
        double perMm = Display.getInstance().convertToPixels(1000) / 1000.0;
        return (int) Math.round(cssPx * 25.4 / 96 * perMm);
    }

    @Test
    public void theNoticeWrapsInANarrowWindow() {
        final List<String> problems = new ArrayList<String>();
        for (final int css : new int[] {320, 390, 600, 1280}) {
            CN.callSeriallyAndWait(() -> {
                int w = px(css);
                WrappingBanner banner = new WrappingBanner(NOTICE, "StatusText",
                        FontImage.createMaterial(FontImage.MATERIAL_INFO_OUTLINE, "StatusText", 3.5f), "StatusBar");
                SpanLabel text = (SpanLabel) banner.getComponentAt(0);
                Label status = new Label("1 page");
                // as the editor holds it: the notice and the status bar at the window's foot
                Container window = new Container(new BorderLayout());
                window.add(BorderLayout.CENTER, new Container());
                window.add(BorderLayout.SOUTH, BoxLayout.encloseY(banner, status));
                window.setWidth(w);
                window.setHeight(px(700));
                window.layoutContainer();
                // a second pass, as the form's revalidate after the first layout does
                window.setShouldCalcPreferredSize(true);
                window.layoutContainer();
                TextArea ta = text.getTextComponent();
                Font f = ta.getStyle().getFont();
                int rows = ta.getLines();
                StringBuilder all = new StringBuilder();
                for (int i = 0; i < rows; i++) {
                    String row = ta.getTextAt(i);
                    all.append(row);
                    if (f.stringWidth(row.trim()) > ta.getWidth() - ta.getStyle().getHorizontalPadding()) {
                        problems.add(css + "px: row " + i + " is wider than the bar: " + row);
                    }
                }
                if (!all.toString().replace(" ", "").equals(NOTICE.replace(" ", ""))) {
                    problems.add(css + "px: the text is not whole: " + all);
                }
                if (css <= 390 && rows < 2) {
                    problems.add(css + "px: one row in a narrow window");
                }
                if (ta.getHeight() < rows * f.getHeight()) {
                    problems.add(css + "px: " + rows + " rows in " + ta.getHeight() + "px");
                }
                Component[] kids = {banner, text, ta};
                for (Component k : kids) {
                    if (k.getAbsoluteX() + k.getWidth() > window.getAbsoluteX() + w) {
                        problems.add(css + "px: " + k + " runs past the window");
                    }
                }
                if (banner.getY() + banner.getHeight() > status.getY()) {
                    problems.add(css + "px: the notice runs under the status bar");
                }
            });
        }
        assertTrue(problems.isEmpty(), String.join("\n", problems));
    }
}
