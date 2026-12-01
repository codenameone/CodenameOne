/*
 * Copyright (c) 2026, Codename One and/or its affiliates. All rights reserved.
 * DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
 * This code is free software; you can redistribute it and/or modify it
 * under the terms of the GNU General Public License version 2 only, as
 * published by the Free Software Foundation.  Codename One designates this
 * particular file as subject to the "Classpath" exception as provided
 * by Codename One in the LICENSE file that accompanied this code.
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
 * Please contact Codename One through http://www.codenameone.com/ if
 * you need additional information or have any questions.
 */
package com.codename1.impl.javase;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.codename1.io.Properties;
import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;

/// The skins Skins > Phone and Skins > Tablet draw from the device table.
class ProgrammaticSkinTest {

    private static Map<String, byte[]> unzip(byte[] archive) throws Exception {
        Map<String, byte[]> out = new HashMap<String, byte[]>();
        ZipInputStream z = new ZipInputStream(new ByteArrayInputStream(archive));
        ZipEntry e;
        byte[] buf = new byte[8192];
        while ((e = z.getNextEntry()) != null) {
            java.io.ByteArrayOutputStream b = new java.io.ByteArrayOutputStream();
            int n;
            while ((n = z.read(buf)) > 0) {
                b.write(buf, 0, n);
            }
            out.put(e.getName(), b.toByteArray());
        }
        z.close();
        return out;
    }

    private static int i(Properties p, String k) {
        return Integer.parseInt(p.getProperty(k));
    }

    @Test
    void menuHasTenOfEachPlatformPerCategoryAndFoldables() {
        int iosPhones = 0;
        int andPhones = 0;
        int iosTablets = 0;
        int andTablets = 0;
        int foldables = 0;
        int watches = 0;
        Set<String> ids = new HashSet<String>();
        for (ProgrammaticSkin s : ProgrammaticSkin.all()) {
            assertTrue(ids.add(s.id), "duplicate id " + s.id);
            if (s.isWatch()) {
                watches++;
            } else if (s.isFoldable()) {
                foldables++;
            } else if (s.isTablet()) {
                if (s.isIOS()) {
                    iosTablets++;
                } else {
                    andTablets++;
                }
            } else if (s.isIOS()) {
                iosPhones++;
            } else {
                andPhones++;
            }
        }
        assertEquals(10, iosPhones);
        assertEquals(10, andPhones);
        assertEquals(10, iosTablets);
        assertEquals(10, andTablets);
        assertTrue(foldables >= 4);
        assertEquals(4, watches);
        assertNotNull(ProgrammaticSkin.find("prog:apple_iphone_duo"));
        assertNotNull(ProgrammaticSkin.find("samsung_samsung_galaxy_z_flip6"));
    }

    @Test
    void prefValueRoundTrips() {
        for (ProgrammaticSkin s : ProgrammaticSkin.all()) {
            assertTrue(ProgrammaticSkin.isProgrammatic(s.prefValue()));
            assertEquals(s, ProgrammaticSkin.find(s.prefValue()));
        }
        assertNull(ProgrammaticSkin.find("prog:no_such_device"));
        assertFalse(ProgrammaticSkin.isProgrammatic("/iPhoneX.skin"));
    }

    @Test
    void everyDeviceDrawsAConsistentSkin() throws Exception {
        for (ProgrammaticSkin s : ProgrammaticSkin.all()) {
            if (s.isWatch()) {
                // One orientation, inset safe area: WatchSkinCoordinateMapTest.
                continue;
            }
            Map<String, byte[]> entries = unzip(s.toSkinArchive(null));
            Properties p = new Properties();
            p.load(new ByteArrayInputStream(entries.get("skin.properties")));
            BufferedImage skin = ImageIO.read(new ByteArrayInputStream(entries.get("skin.png")));
            BufferedImage skinL = ImageIO.read(new ByteArrayInputStream(entries.get("skin_l.png")));
            assertNotNull(entries.get("skin_map.png"), s.id);
            assertNotNull(entries.get("skin_map_l.png"), s.id);
            assertEquals(skin.getWidth(), skinL.getHeight(), s.id);

            Rectangle screen = new Rectangle(i(p, "displayX"), i(p, "displayY"),
                    i(p, "displayWidth"), i(p, "displayHeight"));
            assertEquals(s.width, screen.width, s.id);
            assertEquals(s.height, screen.height, s.id);
            assertTrue(new Rectangle(0, 0, skin.getWidth(), skin.getHeight()).contains(screen), s.id);
            // The middle of the display is see-through, so the UI shows.
            assertEquals(0, skin.getRGB(screen.x + screen.width / 2, screen.y + screen.height / 2) >>> 24, s.id);

            Rectangle safe = new Rectangle(i(p, "safePortraitX"), i(p, "safePortraitY"),
                    i(p, "safePortraitWidth"), i(p, "safePortraitHeight"));
            assertTrue(new Rectangle(0, 0, screen.width, screen.height).contains(safe), s.id);
            assertTrue(safe.height > screen.height / 2, s.id);
            Rectangle safeL = new Rectangle(i(p, "safeLandscapeX"), i(p, "safeLandscapeY"),
                    i(p, "safeLandscapeWidth"), i(p, "safeLandscapeHeight"));
            assertTrue(new Rectangle(0, 0, screen.height, screen.width).contains(safeL), s.id);

            String cut = p.getProperty("cutouts");
            if (cut != null) {
                String[] c = cut.split(",");
                Rectangle r = new Rectangle(Integer.parseInt(c[0]), Integer.parseInt(c[1]),
                        Integer.parseInt(c[2]), Integer.parseInt(c[3]));
                assertTrue(new Rectangle(0, 0, screen.width, screen.height).contains(r), s.id);
                assertTrue(safe.y >= r.y + r.height, s.id + " safe area overlaps the cutout");
            }
            assertEquals(s.platform, p.getProperty("platformName"), s.id);
            assertEquals(String.valueOf(s.isTablet()), p.getProperty("tablet"), s.id);

            FoldableSkin fold = FoldableSkin.parse(p);
            if (s.isFoldable()) {
                assertNotNull(fold, s.id);
                assertNotNull(entries.get("cover.png"), s.id);
                BufferedImage cover = ImageIO.read(new ByteArrayInputStream(entries.get("cover.png")));
                Rectangle coverScreen = new Rectangle(i(p, "coverPortraitScreenX"), i(p, "coverPortraitScreenY"),
                        i(p, "coverPortraitScreenWidth"), i(p, "coverPortraitScreenHeight"));
                assertEquals(s.coverWidth, coverScreen.width, s.id);
                assertTrue(new Rectangle(0, 0, cover.getWidth(), cover.getHeight()).contains(coverScreen), s.id);
            } else {
                assertNull(fold, s.id);
                assertNull(entries.get("cover.png"), s.id);
            }
        }
    }

    /// The catalog's iPhone Duo row must describe the bundled skin, which
    /// the menu loads in its place while it is on the class path.
    @Test
    void iPhoneDuoRowMatchesTheBundledSkin() throws Exception {
        java.net.URL url = getClass().getResource("/iPhoneDuo.skin");
        assertNotNull(url, "iPhoneDuo.skin was not generated into the simulator's resources");
        java.io.InputStream in = url.openStream();
        java.io.ByteArrayOutputStream b = new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) {
            b.write(buf, 0, n);
        }
        in.close();
        Properties p = new Properties();
        p.load(new ByteArrayInputStream(unzip(b.toByteArray()).get("skin.properties")));
        ProgrammaticSkin duo = ProgrammaticSkin.find("apple_iphone_duo");
        assertEquals(duo.width, i(p, "displayWidth"));
        assertEquals(duo.height, i(p, "displayHeight"));
        assertEquals(duo.ppi, i(p, "ppi"));
        assertEquals(duo.coverWidth, i(p, "coverPortraitScreenWidth"));
        assertEquals(duo.coverHeight, i(p, "coverPortraitScreenHeight"));
        assertEquals("vertical", p.getProperty("foldOrientation"));
    }
}
