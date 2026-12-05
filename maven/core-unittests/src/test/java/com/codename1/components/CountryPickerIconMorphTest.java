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
import com.codename1.ui.FontImage;
import com.codename1.ui.Form;
import com.codename1.ui.TextField;
import com.codename1.ui.layouts.BoxLayout;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class CountryPickerIconMorphTest extends UITestBase {

    @Test
    void countryTableIsWellFormed() {
        String[] codes = CountryPicker.getCountryCodes();
        assertTrue(codes.length > 200);
        Set<String> seen = new HashSet<String>();
        for (String c : codes) {
            assertTrue(c.matches("[A-Z]{2}"), c);
            assertTrue(seen.add(c), "duplicate " + c);
            assertTrue(CountryPicker.getDialingCode(c).matches("\\+[0-9]{1,4}"), c);
            assertTrue(CountryPicker.getCountryName(c).length() > 2, c);
        }
        assertEquals("United Kingdom", CountryPicker.getCountryName("gb"));
        assertEquals("+972", CountryPicker.getDialingCode("IL"));
        assertEquals("+1", CountryPicker.getDialingCode("US"));
        assertNull(CountryPicker.getCountryName("QQ"));
    }

    @Test
    void flagIsRegionalIndicatorPair() {
        String fr = CountryPicker.getFlag("fr");
        assertEquals(4, fr.length());
        assertEquals(0x1F1EB, fr.codePointAt(0));
        assertEquals(0x1F1F7, fr.codePointAt(2));
        assertEquals("", CountryPicker.getFlag("F1"));
    }

    @FormTest
    void selectionAndPhoneBinding() {
        Form f = new Form("C", BoxLayout.y());
        CountryPicker p = new CountryPicker();
        TextField phone = new TextField();
        p.bindPhoneField(phone);
        f.add(p).add(phone);
        f.show();
        assertNull(p.getSelectedCountryCode());
        p.setSelectedCountryCode("DE");
        assertEquals("DE", p.getSelectedCountryCode());
        assertEquals("+49", p.getDialingCode());
        assertTrue(p.getSelectedString().contains("Germany"));
        p.setSelectedCountryCode(null);
        assertNull(p.getDialingCode());
    }

    @FormTest
    void iconMorphToggles() {
        Form f = new Form("M", BoxLayout.y());
        IconMorph m = new IconMorph(FontImage.MATERIAL_MENU, FontImage.MATERIAL_ARROW_BACK);
        f.add(m);
        f.show();
        assertFalse(m.isMorphed());
        m.toggle();
        assertTrue(m.isMorphed());
        assertTrue(m.animate());
        m.setMorphed(false, false);
        assertFalse(m.isMorphed());
        assertFalse(m.animate());
        assertTrue(m.getPreferredW() > 0);
    }
}
