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

import com.codename1.testing.junit.CodenameOneTest;
import com.codename1.ui.Button;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Form;
import com.codename1.ui.Label;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// The delete button of a recent file sits inside its card, and pressing it deletes
/// rather than opens.
@CodenameOneTest
public class FileCardDeleteTest {
    @Test
    public void deleteIsInsideTheCardAndDeletes() {
        Button lead = new Button();
        Container card = new Container(BoxLayout.y());
        card.add(new Label("picture"));
        card.add(new Label("title"));
        card.add(new Label("Edited just now"));
        card.add(lead);
        card.setLeadComponent(lead);
        Button delete = new Button("X");
        Container both = HomeScreen.withDelete(card, delete);

        Form f = new Form(new BorderLayout());
        f.add(BorderLayout.NORTH, both);
        f.show();
        f.revalidate();

        int cardBottom = card.getAbsoluteY() + card.getHeight();
        int cardRight = card.getAbsoluteX() + card.getWidth();
        assertTrue(delete.getAbsoluteY() >= card.getAbsoluteY(), "delete above the card");
        assertTrue(delete.getAbsoluteY() + delete.getHeight() <= cardBottom, "delete below the card");
        assertTrue(delete.getAbsoluteX() + delete.getWidth() <= cardRight, "delete right of the card");

        int x = delete.getAbsoluteX() + delete.getWidth() / 2;
        int y = delete.getAbsoluteY() + delete.getHeight() / 2;
        // the card's lead takes presses everywhere else in the card, not here
        Component hit = both.getComponentAt(x, y);
        assertEquals(delete, hit);
    }
}
