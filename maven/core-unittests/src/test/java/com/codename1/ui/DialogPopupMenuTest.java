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
package com.codename1.ui;

import com.codename1.junit.FormTest;
import com.codename1.junit.UITestBase;
import com.codename1.ui.geom.Rectangle;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

/// A popup menu opens over its button, inside the window, and says what was picked.
class DialogPopupMenuTest extends UITestBase {
    @FormTest
    void theCurrentItemLiesOverTheButton() {
        Rectangle button = new Rectangle(100, 200, 80, 20);
        assertArrayEquals(new int[] {60, 160, 120, 90}, Dialog.popupMenuPosition(button, 120, 90, 400, 600, 50),
                "right edges level, the item's middle on the button's");
        assertArrayEquals(new int[] {60, 220, 120, 90}, Dialog.popupMenuPosition(button, 120, 90, 400, 600, -1),
                "with no current item, below the button");
        assertArrayEquals(new int[] {60, 220, 120, 230}, Dialog.popupMenuPosition(button, 120, 230, 400, 600, 215),
                "too tall to reach up, so below");
        assertArrayEquals(new int[] {0, 0, 400, 600}, Dialog.popupMenuPosition(button, 900, 900, 400, 600, 10),
                "never larger than the window");
    }

    @FormTest
    void aMenuShownTwiceAnswersNullEachTimeItIsDismissed() {
        Form f = new Form("F", new BorderLayout());
        Button anchor = new Button("100%");
        f.add(BorderLayout.NORTH, anchor);
        f.show();
        final Dialog menu = new Dialog(BoxLayout.y());
        final Command pick = new Command("200%");
        final Button item = new Button(pick);
        menu.add(item);
        for (int i = 0; i < 2; i++) {
            Display.getInstance().callSerially(new Runnable() {
                @Override
                public void run() {
                    menu.getBackCommand().actionPerformed(new com.codename1.ui.events.ActionEvent(menu));
                    menu.actionCommandImpl(menu.getBackCommand());
                }
            });
            assertNull(menu.showPopupMenu(anchor, item), "showing " + i);
        }
        Display.getInstance().callSerially(new Runnable() {
            @Override
            public void run() {
                menu.actionCommandImpl(pick);
            }
        });
        assertSame(pick, menu.showPopupMenu(anchor, item));
    }
}
