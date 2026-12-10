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
package com.codename1.components;

import com.codename1.junit.FormTest;
import com.codename1.junit.UITestBase;
import com.codename1.ui.Form;
import com.codename1.ui.spinner.Picker;
import com.codename1.ui.Image;
import com.codename1.ui.layouts.BoxLayout;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class Phase1bComponentsTest extends UITestBase {

    @Test
    void cardBrandsAndLuhn() {
        assertEquals(CreditCardField.VISA, CreditCardField.detectBrand("4111"));
        assertEquals(CreditCardField.AMEX, CreditCardField.detectBrand("3782"));
        assertEquals(CreditCardField.MASTERCARD, CreditCardField.detectBrand("2221"));
        assertEquals(CreditCardField.MASTERCARD, CreditCardField.detectBrand("5500"));
        assertEquals(CreditCardField.DISCOVER, CreditCardField.detectBrand("6011"));
        assertEquals(CreditCardField.JCB, CreditCardField.detectBrand("3530"));
        assertEquals(CreditCardField.UNKNOWN, CreditCardField.detectBrand("9"));
        assertTrue(CreditCardField.luhn("4111111111111111"));
        assertFalse(CreditCardField.luhn("4111111111111112"));
    }

    @FormTest
    void cardFieldGroupsByBrand() {
        CreditCardField f = new CreditCardField();
        f.setText("4111111111111111");
        assertEquals("4111 1111 1111 1111", f.getText());
        assertEquals(CreditCardField.VISA, f.getBrand());
        assertTrue(f.isValidNumber());
        f.setText("378282246310005");
        assertEquals("3782 822463 10005", f.getText());
        assertEquals(CreditCardField.AMEX, f.getBrand());
        assertTrue(f.isValidNumber());
        assertEquals("378282246310005", f.getNumber());
    }

    @FormTest
    void ratingBarSnapsAndClamps() {
        RatingBar r = new RatingBar(5);
        r.setValue(7);
        assertEquals(5f, r.getValue());
        r.setValue(3.3f);
        assertEquals(3.3f, r.getValue(), 0.0001f);
        Form f = new Form(BoxLayout.y());
        f.add(r);
        f.show();
        f.revalidate();
        final int[] fired = {0};
        r.addActionListener(e -> fired[0]++);
        int x = r.getAbsoluteX() + r.getStyle().getPaddingLeftNoRTL()
                + (r.getWidth() - r.getStyle().getHorizontalPadding()) * 3 / 10;
        r.pointerPressed(x, r.getAbsoluteY() + 2);
        assertEquals(2f, r.getValue(), "a tap in the second star picks 2");
        assertEquals(1, fired[0]);
        r.setStep(0.5f);
        r.pointerPressed(x, r.getAbsoluteY() + 2);
        assertEquals(1.5f, r.getValue());
        r.setEditable(false);
        r.pointerPressed(r.getAbsoluteX() + r.getWidth() - 3, r.getAbsoluteY() + 2);
        assertEquals(1.5f, r.getValue());
    }

    @FormTest
    void avatarInitialsColorAndPaint() {
        assertEquals("AL", Avatar.initials("Ada  Lovelace"));
        assertEquals("C", Avatar.initials("Cher"));
        assertEquals("", Avatar.initials("  "));
        assertEquals(Avatar.colorFor("Ada"), Avatar.colorFor("Ada"));
        Avatar withImage = new Avatar("Ada", Image.createImage(40, 20, 0xff00ff00));
        Avatar plain = new Avatar("Grace Hopper", null);
        plain.setStatusColor(0x00ff00);
        Form f = new Form(BoxLayout.y());
        f.addAll(withImage, plain);
        f.show();
        Image canvas = Image.createImage(200, 200, 0);
        withImage.paintComponent(canvas.getGraphics(), true);
        plain.paintComponent(canvas.getGraphics(), true);
        assertEquals("Grace Hopper", plain.getAccessibilityText());
    }

    @FormTest
    void avatarGroupShowsPlusN() {
        AvatarGroup g = new AvatarGroup(3);
        for (int i = 0; i < 7; i++) {
            g.addAvatar(new Avatar("P " + i, null));
        }
        assertEquals(7, g.getAvatarCount());
        assertEquals(3, g.getComponentCount());
        assertEquals("5 more", ((Avatar) g.getComponentAt(2)).getAccessibilityText());
        Form f = new Form(BoxLayout.y());
        f.add(g);
        f.show();
        f.revalidate();
        assertTrue(g.getComponentAt(1).getX() > g.getComponentAt(0).getX());
        assertTrue(g.getComponentAt(1).getX() < g.getComponentAt(0).getX() + g.getComponentAt(0).getWidth());
    }

    @FormTest
    void searchablePickerMatches() {
        Picker p = new Picker() {
            {
                assertTrue(matchesSearch("Euro zone", "ZONE"));
                assertFalse(matchesSearch("USD", "eur"));
            }
        };
        p.setStrings("USD", "EUR", "GBP");
        p.setSearchable(true);
        p.setHint("Currency");
        assertTrue(p.isSearchable());
        assertEquals("Currency", p.getText());
        p.setSelectedString("EUR");
        assertEquals("EUR", p.getText());
        assertEquals(3, p.getStrings().length);
    }
}
