/*
 * Copyright (c) 2012, Codename One and/or its affiliates. All rights reserved.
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
package com.codename1.wordprocessing;

import com.codename1.junit.FormTest;
import com.codename1.junit.UITestBase;
import com.codename1.testing.TestCodenameOneImplementation;
import com.codename1.ui.Font;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/// A document's font family reaches the screen when the platform has it installed.
class ScreenMeasurerFontFamilyTest extends UITestBase {

    private static TextStyle style(String family, boolean bold, boolean italic) {
        return new TextStyle(family, 12, 0, bold, italic, false, false, -1, null, null);
    }

    @FormTest
    void installedFamilyIsUsedWithItsStyle() {
        implementation.addInstalledFontFamily("Georgia");
        Font f = new ScreenMeasurer().font(style("Georgia", true, true), 48);
        assertEquals("Georgia", TestCodenameOneImplementation.getInstalledFontName(f.getNativeFont()));
        assertEquals(Font.STYLE_BOLD | Font.STYLE_ITALIC, f.getStyle());
        assertEquals(2 * TestCodenameOneImplementation.INSTALLED_FONT_CHAR_WIDTH, f.stringWidth("ab"));
    }

    @FormTest
    void aFontThatArrivesLaterReplacesItsStandIn() {
        ScreenMeasurer m = new ScreenMeasurer();
        assertNull(TestCodenameOneImplementation.getInstalledFontName(
                m.font(style("Produkt", false, false), 48).getNativeFont()), "drawn in a replacement meanwhile");
        int before = Font.getInstalledFontGeneration();
        // the platform fetched it in the background and says so
        implementation.addInstalledFontFamily("Produkt");
        implementation.installedFontsChanged();
        assertEquals(before + 1, Font.getInstalledFontGeneration());
        assertEquals("Produkt", TestCodenameOneImplementation.getInstalledFontName(
                m.font(style("Produkt", false, false), 48).getNativeFont()),
                "the same measurer looks the family up again");
    }

    @FormTest
    void missingFamilyFallsBackToNativeFont() {
        implementation.addInstalledFontFamily("Georgia");
        Font f = new ScreenMeasurer().font(style("Produkt", false, false), 48);
        assertNull(TestCodenameOneImplementation.getInstalledFontName(f.getNativeFont()));
    }

    @FormTest
    void genericFamilyKeepsNativeFontEvenWhenInstalled() {
        implementation.addInstalledFontFamily("Serif");
        Font f = new ScreenMeasurer().font(style("Serif", false, false), 48);
        assertNull(TestCodenameOneImplementation.getInstalledFontName(f.getNativeFont()));
    }

    // "Serif" came out in the native sans-serif face: a document that asked for a serif face
    // got the opposite. It is drawn in the first serif family the platform has.
    @FormTest
    void genericSerifIsDrawnInAnInstalledSerifFamily() {
        implementation.addInstalledFontFamily("Georgia");
        implementation.addInstalledFontFamily("Times");
        Font f = new ScreenMeasurer().font(style("Serif", false, false), 48);
        assertEquals("Times", TestCodenameOneImplementation.getInstalledFontName(f.getNativeFont()));
        assertEquals("Times", TestCodenameOneImplementation.getInstalledFontName(
                new ScreenMeasurer().font(style("serif", true, false), 48).getNativeFont()), "named in any case");
    }

    // Georgia on a host without it came out sans-serif; a serif family that is missing is drawn
    // in one that is there, after its own substitute
    @FormTest
    void aMissingSerifFamilyIsDrawnInAnotherSerifFamily() {
        implementation.addInstalledFontFamily("Liberation Serif");
        assertEquals("Liberation Serif", TestCodenameOneImplementation.getInstalledFontName(
                new ScreenMeasurer().font(style("Georgia", false, false), 48).getNativeFont()));
        assertEquals("Liberation Serif", TestCodenameOneImplementation.getInstalledFontName(
                new ScreenMeasurer().font(style("Cambria", false, false), 48).getNativeFont()),
                "Cambria's substitute is Georgia, which is missing too");
        assertNull(TestCodenameOneImplementation.getInstalledFontName(
                new ScreenMeasurer().font(style("Produkt", false, false), 48).getNativeFont()),
                "a family of no known kind keeps the native font");
    }

    @FormTest
    void genericSerifWithNoSerifFamilyKeepsTheNativeFont() {
        Font f = new ScreenMeasurer().font(style("Serif", false, false), 48);
        assertNull(TestCodenameOneImplementation.getInstalledFontName(f.getNativeFont()));
    }

    @FormTest
    void missingOfficeFamilyUsesItsSubstitute() {
        implementation.addInstalledFontFamily("Georgia");
        Font f = new ScreenMeasurer().font(style("Cambria", false, false), 48);
        assertEquals("Georgia", TestCodenameOneImplementation.getInstalledFontName(f.getNativeFont()));
    }

    @FormTest
    void postScriptNameFindsTheFaceByItsFullName() {
        implementation.addInstalledFontFamily("Helvetica Neue Light");
        Font f = new ScreenMeasurer().font(style("HelveticaNeue-Light", false, false), 48);
        assertEquals("Helvetica Neue Light", TestCodenameOneImplementation.getInstalledFontName(f.getNativeFont()));
    }

    @FormTest
    void missingFamilyFallsBackInTheWeightItsNameCarries() {
        // Keynote's HelveticaNeue-Light drawn in the regular weight was heavier and wider
        // than Keynote's, and wrapped lines Keynote fits on one
        assertEquals("native:MainLight", ScreenMeasurer.nativeFallback(style("HelveticaNeue-Light", false, false)));
        assertEquals("native:ItalicThin", ScreenMeasurer.nativeFallback(style("Avenir Next UltraLight", false, true)));
        assertEquals("native:MainBlack", ScreenMeasurer.nativeFallback(style("Futura-Heavy", false, false)));
        assertEquals("native:MainBold", ScreenMeasurer.nativeFallback(style("Produkt-Light", true, false)));
        assertEquals("native:MainRegular", ScreenMeasurer.nativeFallback(style("Lightfoot", false, false)));
        assertEquals("native:MainRegular", ScreenMeasurer.nativeFallback(style(null, false, false)));
    }
}
