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

import com.codename1.junit.UITestBase;
import com.codename1.ui.plaf.UIManager;
import com.codename1.junit.FormTest;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class LabelTest extends UITestBase {

    @FormTest
    void testTextPositionValidation() {
        Label label = new Label();
        label.setTextPosition(Label.RIGHT);
        assertThrows(IllegalArgumentException.class, () -> label.setTextPosition(999));
    }

    @FormTest
    void testBadgeConfigurationCreatesStyleComponent() {
        Label label = new Label();
        assertNull(label.getBadgeStyleComponent());

        label.setBadgeText("9");
        label.setBadgeUIID("CustomBadge");

        assertEquals("9", label.getBadgeText());
        assertNotNull(label.getBadgeStyleComponent());
        assertEquals("CustomBadge", label.getBadgeStyleComponent().getUIID());
    }

    @FormTest
    void testLocalizationCanBeDisabledPerLabel() {
        Map<String, String> bundle = new HashMap<String, String>();
        bundle.put("key", "Localized");
        UIManager.getInstance().setBundle(bundle);

        Label localized = new Label();
        localized.setText("key");
        assertEquals("Localized", localized.getText());

        Label raw = new Label();
        raw.setShouldLocalize(false);
        raw.setText("key");
        assertEquals("key", raw.getText());
    }

    @FormTest
    void testMaskGapAndShiftSettingsPersist() {
        Label label = new Label();
        Object mask = new Object();
        label.setMaskName("rounded");
        label.setGap(7);
        label.setEndsWith3Points(false);
        label.setShiftMillimeters(5);
        assertEquals(5, label.getShiftMillimeters());

        label.setShiftMillimeters(2.5f);
        label.setShowEvenIfBlank(true);

        assertEquals("rounded", label.getMaskName());
        assertNull(label.getMask());

        label.setMask(mask);

        assertSame(mask, label.getMask());
        assertEquals("rounded", label.getMaskName());
        assertEquals(7, label.getGap());
        assertFalse(label.isEndsWith3Points());
        assertEquals(3, label.getShiftMillimeters());
        assertEquals(2.5f, label.getShiftMillimetersF(), 0.0001f);
        assertTrue(label.isShowEvenIfBlank());
    }

    // New comprehensive tests

    @FormTest
    void testDefaultConstructor() {
        Label label = new Label();
        assertNotNull(label);
        assertEquals("", label.getText());
        assertNull(label.getIcon());
    }

    @FormTest
    void testTextConstructor() {
        Label label = new Label("Hello");
        assertEquals("Hello", label.getText());
        assertNull(label.getIcon());
    }

    @FormTest
    void testTextAndUIIDConstructor() {
        Label label = new Label("World", "CustomLabel");
        assertEquals("World", label.getText());
        assertEquals("CustomLabel", label.getUIID());
    }

    @FormTest
    void testIconConstructor() {
        Image icon = Image.createImage(10, 10);
        Label label = new Label(icon);
        assertSame(icon, label.getIcon());
        assertEquals("", label.getText());
    }

    @FormTest
    void testIconAndUIIDConstructor() {
        Image icon = Image.createImage(10, 10);
        Label label = new Label(icon, "IconLabel");
        assertSame(icon, label.getIcon());
        assertEquals("IconLabel", label.getUIID());
    }

    @FormTest
    void testTextAndIconConstructor() {
        Image icon = Image.createImage(10, 10);
        Label label = new Label("Text", icon);
        assertEquals("Text", label.getText());
        assertSame(icon, label.getIcon());
    }

    @FormTest
    void testTextIconAndUIIDConstructor() {
        Image icon = Image.createImage(10, 10);
        Label label = new Label("Text", icon, "FullLabel");
        assertEquals("Text", label.getText());
        assertSame(icon, label.getIcon());
        assertEquals("FullLabel", label.getUIID());
    }

    @FormTest
    void testSetText() {
        Label label = new Label();
        label.setText("New Text");
        assertEquals("New Text", label.getText());
    }

    @FormTest
    void testSetTextNull() {
        Label label = new Label("Initial");
        label.setText(null);
        // setText(null) preserves null, doesn't convert to empty string
        assertNull(label.getText());
    }

    @FormTest
    void testSetIcon() {
        Label label = new Label();
        Image icon = Image.createImage(20, 20);
        label.setIcon(icon);
        assertSame(icon, label.getIcon());
    }

    @FormTest
    void testSetIconNull() {
        Image icon = Image.createImage(20, 20);
        Label label = new Label(icon);
        label.setIcon(null);
        assertNull(label.getIcon());
    }

    @FormTest
    void testAlignmentDefault() {
        Label label = new Label();
        // Default alignment varies, just ensure it returns a valid value
        int align = label.getAlignment();
        assertTrue(align == Component.LEFT || align == Component.CENTER || align == Component.RIGHT);
    }

    @FormTest
    void testSetAlignment() {
        Label label = new Label();
        label.setAlignment(Component.CENTER);
        assertEquals(Component.CENTER, label.getAlignment());

        label.setAlignment(Component.LEFT);
        assertEquals(Component.LEFT, label.getAlignment());

        label.setAlignment(Component.RIGHT);
        assertEquals(Component.RIGHT, label.getAlignment());
    }

    @FormTest
    void testVerticalAlignmentDefault() {
        Label label = new Label();
        int valign = label.getVerticalAlignment();
        assertTrue(valign == Component.TOP || valign == Component.CENTER || valign == Component.BOTTOM);
    }

    @FormTest
    void testSetVerticalAlignment() {
        Label label = new Label();
        label.setVerticalAlignment(Component.TOP);
        assertEquals(Component.TOP, label.getVerticalAlignment());

        label.setVerticalAlignment(Component.CENTER);
        assertEquals(Component.CENTER, label.getVerticalAlignment());

        label.setVerticalAlignment(Component.BOTTOM);
        assertEquals(Component.BOTTOM, label.getVerticalAlignment());
    }

    @FormTest
    void testTextPositionDefault() {
        Label label = new Label();
        int pos = label.getTextPosition();
        assertTrue(pos == Label.LEFT || pos == Label.RIGHT || pos == Label.BOTTOM || pos == Label.TOP);
    }

    @FormTest
    void testSetTextPosition() {
        Label label = new Label();
        label.setTextPosition(Label.LEFT);
        assertEquals(Label.LEFT, label.getTextPosition());

        label.setTextPosition(Label.RIGHT);
        assertEquals(Label.RIGHT, label.getTextPosition());

        label.setTextPosition(Label.TOP);
        assertEquals(Label.TOP, label.getTextPosition());

        label.setTextPosition(Label.BOTTOM);
        assertEquals(Label.BOTTOM, label.getTextPosition());
    }

    @FormTest
    void testGapDefault() {
        Label label = new Label();
        assertEquals(Label.getDefaultGap(), label.getGap());
    }

    @FormTest
    void testSetGap() {
        Label label = new Label();
        label.setGap(10);
        assertEquals(10, label.getGap());

        label.setGap(0);
        assertEquals(0, label.getGap());
    }

    @FormTest
    void testDefaultGapStatic() {
        int original = Label.getDefaultGap();

        Label.setDefaultGap(15);
        assertEquals(15, Label.getDefaultGap());

        Label.setDefaultGap(5);
        assertEquals(5, Label.getDefaultGap());

        // Restore
        Label.setDefaultGap(original);
    }

    @FormTest
    void testDefaultTickerEnabled() {
        boolean original = Label.isDefaultTickerEnabled();

        Label.setDefaultTickerEnabled(true);
        assertTrue(Label.isDefaultTickerEnabled());

        Label.setDefaultTickerEnabled(false);
        assertFalse(Label.isDefaultTickerEnabled());

        // Restore
        Label.setDefaultTickerEnabled(original);
    }

    @FormTest
    void testBadgeTextNull() {
        Label label = new Label();
        label.setBadgeText("Badge");
        assertEquals("Badge", label.getBadgeText());

        label.setBadgeText(null);
        assertNull(label.getBadgeText());
    }

    @FormTest
    void testBadgeUIID() {
        Label label = new Label();
        label.setBadgeText("5");
        label.setBadgeUIID("NotificationBadge");

        Component badge = label.getBadgeStyleComponent();
        assertNotNull(badge);
        assertEquals("NotificationBadge", badge.getUIID());
    }

    @FormTest
    void testIconStyleComponent() {
        Label label = new Label();
        Image icon = Image.createImage(10, 10);
        label.setIcon(icon);

        Component iconStyle = label.getIconStyleComponent();
        assertNotNull(iconStyle);
    }

    @FormTest
    void testMaterialIcon() {
        Label label = new Label();
        label.setMaterialIcon('A');
        assertEquals('A', label.getMaterialIcon());
    }

    @FormTest
    void testMaterialIconWithSize() {
        Label label = new Label();
        label.setMaterialIcon('B', 5.0f);
        assertEquals('B', label.getMaterialIcon());
        assertEquals(5.0f, label.getMaterialIconSize(), 0.001f);
    }

    @FormTest
    void testFontIcon() {
        Label label = new Label();
        // Note: setFontIcon with char only requires truetype font support
        // which may not be available in test environment. Test material icon instead.
        label.setMaterialIcon('X');
        assertEquals('X', label.getMaterialIcon());
    }

    @FormTest
    void testFontIconWithFont() {
        Label label = new Label();
        // System fonts are not truetype in test environment
        // Skip this test as it requires truetype font support
        // Just verify the getter returns 0 when not set
        assertEquals(0, label.getFontIcon());
    }

    @FormTest
    void testFontIconWithFontAndSize() {
        Label label = new Label();
        // Skip truetype font test in test environment
        // Verify default size is -1 (not set)
        assertEquals(-1.0f, label.getFontIconSize(), 0.001f);
    }

    @FormTest
    void testGetIconFont() {
        Label label = new Label();
        // Skip truetype font test in test environment
        // Verify default is null
        assertNull(label.getIconFont());
    }

    @FormTest
    void testShiftText() {
        Label label = new Label();
        label.setShiftText(5);
        assertEquals(5, label.getShiftText());

        label.setShiftText(-3);
        assertEquals(-3, label.getShiftText());
    }

    @FormTest
    void testAutoSizeDefault() {
        Label label = new Label();
        // Default values are -1 (not set)
        assertEquals(-1.0f, label.getMaxAutoSize(), 0.001f);
        assertEquals(-1.0f, label.getMinAutoSize(), 0.001f);
    }

    @FormTest
    void testSetMaxAutoSize() {
        Label label = new Label();
        label.setMaxAutoSize(10.0f);
        assertEquals(10.0f, label.getMaxAutoSize(), 0.001f);
    }

    @FormTest
    void testSetMinAutoSize() {
        Label label = new Label();
        label.setMinAutoSize(2.0f);
        assertEquals(2.0f, label.getMinAutoSize(), 0.001f);
    }

    @FormTest
    void testGetBaseline() {
        Label label = new Label("Test");
        int baseline = label.getBaseline(100, 50);
        assertTrue(baseline >= 0);
    }

    @FormTest
    void testGetBaselineResizeBehavior() {
        Label label = new Label();
        int behavior = label.getBaselineResizeBehavior();
        assertTrue(behavior >= Component.BRB_CONSTANT_ASCENT);
    }

    @FormTest
    void testSetUIIDUpdatesStyles() {
        Label label = new Label();
        String originalUIID = label.getUIID();
        label.setUIID("CustomLabelStyle");
        assertEquals("CustomLabelStyle", label.getUIID());
    }

    @FormTest
    void testRefreshTheme() {
        Label label = new Label("Test");
        // Just verify it doesn't throw
        label.refreshTheme(false);
        label.refreshTheme(true);
    }

    @FormTest
    void testEndsWith3Points() {
        Label label = new Label();
        label.setEndsWith3Points(true);
        assertTrue(label.isEndsWith3Points());

        label.setEndsWith3Points(false);
        assertFalse(label.isEndsWith3Points());
    }

    @FormTest
    void testShowEvenIfBlank() {
        Label label = new Label();
        label.setShowEvenIfBlank(true);
        assertTrue(label.isShowEvenIfBlank());

        label.setShowEvenIfBlank(false);
        assertFalse(label.isShowEvenIfBlank());
    }

    @FormTest
    void testTickerEnabled() {
        Label label = new Label();
        label.setTickerEnabled(true);
        assertTrue(label.isTickerEnabled());

        label.setTickerEnabled(false);
        assertFalse(label.isTickerEnabled());
    }

    @FormTest
    void testShouldLocalize() {
        Label label = new Label();
        label.setShouldLocalize(true);
        assertTrue(label.isShouldLocalize());

        label.setShouldLocalize(false);
        assertFalse(label.isShouldLocalize());
    }

    @FormTest
    void testMaskName() {
        Label label = new Label();
        label.setMaskName("circle");
        assertEquals("circle", label.getMaskName());

        label.setMaskName("square");
        assertEquals("square", label.getMaskName());
    }

    @FormTest
    void testMask() {
        Label label = new Label();
        Object mask1 = new Object();
        Object mask2 = new Object();

        label.setMask(mask1);
        assertSame(mask1, label.getMask());

        label.setMask(mask2);
        assertSame(mask2, label.getMask());
    }

    @FormTest
    void testShiftMillimeters() {
        Label label = new Label();
        label.setShiftMillimeters(3);
        assertEquals(3, label.getShiftMillimeters());

        label.setShiftMillimeters(7);
        assertEquals(7, label.getShiftMillimeters());
    }

    @FormTest
    void testShiftMillimetersFloat() {
        Label label = new Label();
        label.setShiftMillimeters(2.5f);
        assertEquals(2.5f, label.getShiftMillimetersF(), 0.0001f);

        label.setShiftMillimeters(4.7f);
        assertEquals(4.7f, label.getShiftMillimetersF(), 0.0001f);
    }

    @FormTest
    void testTextAndIconTogether() {
        Image icon = Image.createImage(15, 15);
        Label label = new Label("Combined", icon);

        assertEquals("Combined", label.getText());
        assertSame(icon, label.getIcon());

        label.setText("Updated");
        assertEquals("Updated", label.getText());
        assertSame(icon, label.getIcon());

        Image newIcon = Image.createImage(20, 20);
        label.setIcon(newIcon);
        assertEquals("Updated", label.getText());
        assertSame(newIcon, label.getIcon());
    }

    @FormTest
    void testTextPositionAffectsLayout() {
        Image icon = Image.createImage(10, 10);
        Label label = new Label("Text", icon);

        label.setTextPosition(Label.LEFT);
        label.setTextPosition(Label.RIGHT);
        label.setTextPosition(Label.TOP);
        label.setTextPosition(Label.BOTTOM);

        // Just verify all positions are accepted
        assertEquals(Label.BOTTOM, label.getTextPosition());
    }

    @FormTest
    void testPreferredSizeCalculation() {
        Label label = new Label("Test Label");
        int prefW = label.getPreferredW();
        int prefH = label.getPreferredH();

        assertTrue(prefW > 0);
        assertTrue(prefH > 0);
    }

    @FormTest
    void testPreferredSizeWithIcon() {
        Image icon = Image.createImage(30, 30);
        Label label = new Label("Text", icon);

        int prefW = label.getPreferredW();
        int prefH = label.getPreferredH();

        assertTrue(prefW > 0);
        assertTrue(prefH > 0);
    }

    @FormTest
    void testEmptyLabelSize() {
        Label label = new Label();
        // Empty label should still have some size
        assertTrue(label.getPreferredW() >= 0);
        assertTrue(label.getPreferredH() >= 0);
    }

    @FormTest
    void explicitIconReplacesMaterialGlyphAcrossThemeRefresh() {
        Label label = new Label("Photo");
        label.setMaterialIcon(FontImage.MATERIAL_IMAGE, 4);
        assertEquals(FontImage.MATERIAL_IMAGE, label.getMaterialIcon());
        Image thumb = Image.createImage(10, 10, 0xff00ff00);
        label.setIcon(thumb);
        assertEquals(0, label.getMaterialIcon(), "an explicit image forgets the glyph");
        label.refreshTheme(false);
        assertSame(thumb, label.getIcon(), "a theme refresh must not paint the old glyph over the image");
    }

    @FormTest
    void materialGlyphSurvivesThemeRefresh() {
        Label label = new Label("Home");
        label.setMaterialIcon(FontImage.MATERIAL_HOME, 4);
        Image before = label.getIcon();
        label.refreshTheme(false);
        assertEquals(FontImage.MATERIAL_HOME, label.getMaterialIcon());
        assertNotNull(label.getIcon());
        assertNotSame(before, label.getIcon(), "the glyph is regenerated from the current style");
    }

    @FormTest
    void materialGlyphDoesNotCopyTheComponentBackground() throws Exception {
        Label label = new Label("Opaque");
        label.getAllStyles().setBgColor(0xff0000);
        label.getAllStyles().setBgTransparency(255);
        label.setMaterialIcon(FontImage.MATERIAL_HOME, 4);
        java.lang.reflect.Field f = FontImage.class.getDeclaredField("backgroundOpacity");
        f.setAccessible(true);
        assertEquals((byte) 0, f.get(label.getIcon()), "the glyph is transparent; the label paints its own background");
    }

    @FormTest
    void themeRefreshReachesTheIconUiid() {
        java.util.Hashtable theme = new java.util.Hashtable();
        theme.put("UiLintAccent.fgColor", "ff0000");
        com.codename1.ui.plaf.UIManager.getInstance().setThemeProps(theme);
        Label label = new Label("Home");
        label.setIconUIID("UiLintAccent");
        label.setMaterialIcon(FontImage.MATERIAL_HOME, 4);
        assertEquals(0xff0000, label.getIconStyleComponent().getUnselectedStyle().getFgColor());

        theme.put("UiLintAccent.fgColor", "00ff00");
        com.codename1.ui.plaf.UIManager.getInstance().setThemeProps(theme);
        label.refreshTheme(false);
        assertEquals(0x00ff00, label.getIconStyleComponent().getUnselectedStyle().getFgColor(),
                "the icon UIID's component is outside the tree; the label refreshes it before the glyph");
    }

    @FormTest
    void aUiidGivenAfterwardsDoesNotRecolourAStaticIcon() {
        Label label = new Label("Details");
        FontImage.setMaterialIcon(label, FontImage.MATERIAL_IMAGE, 3f);
        Image drawn = label.getIcon();
        label.setUIID("SheetTitleIcon");
        assertSame(drawn, label.getIcon(), "the icon keeps the colour it was drawn in");
        label.refreshTheme(false);
        assertSame(drawn, label.getIcon());

        Label same = new Label("Details");
        FontImage.setMaterialIcon(same, FontImage.MATERIAL_IMAGE, 3f);
        Image before = same.getIcon();
        same.refreshTheme(false);
        assertNotSame(before, same.getIcon(), "in its own UIID it follows the theme");
    }

    @FormTest
    void aThemeRefreshKeepsAStateImageOfTheApplications() {
        Button b = new Button("x");
        FontImage.setMaterialIcon(b, FontImage.MATERIAL_INFO, 4);
        Image own = Image.createImage(5, 5, 0xff00ff00);
        b.setPressedIcon(own);
        Image before = b.getIcon();
        b.refreshTheme(true);
        assertNotSame(before, b.getIcon(), "the glyph is drawn again");
        assertSame(own, b.getPressedIcon());
    }

    @FormTest
    void aStateImageTakenAwayStaysAway() {
        Button b = new Button("x");
        FontImage.setMaterialIcon(b, FontImage.MATERIAL_INFO, 4);
        assertNotNull(b.getPressedIcon());
        b.setPressedIcon(null);
        Image disabled = b.getDisabledIcon();
        b.refreshTheme(true);
        assertNull(b.getPressedIcon());
        assertNotNull(b.getDisabledIcon());
        assertNotSame(disabled, b.getDisabledIcon(), "the others are drawn again");
    }
}
