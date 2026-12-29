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
package com.codename1.maven;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import javax.imageio.ImageIO;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AppIconTest {
    @TempDir
    File dir;

    private File icon(int w, int h, int type, String format) throws IOException {
        File f = new File(dir, w + "x" + h + type + format + ".png");
        ImageIO.write(new BufferedImage(w, h, type), format, f);
        return f;
    }

    @Test
    void aBuildTakesASquareOfEitherSize() throws IOException {
        assertNull(AppIcon.problem(icon(512, 512, BufferedImage.TYPE_INT_RGB, "png")));
        // What MakeIcon of the agent skill writes, and what Codename One Settings accepts.
        assertNull(AppIcon.problem(icon(1024, 1024, BufferedImage.TYPE_INT_RGB, "png")));
        assertNotNull(AppIcon.problem(icon(1024, 512, BufferedImage.TYPE_INT_RGB, "png")));
        assertNotNull(AppIcon.problem(icon(256, 256, BufferedImage.TYPE_INT_RGB, "png")));
        assertNotNull(AppIcon.problem(new File(dir, "none.png")));
    }

    @Test
    void theNameDoesNotMakeItAPng() throws IOException {
        String problem = AppIcon.problem(icon(512, 512, BufferedImage.TYPE_INT_RGB, "jpg"));
        assertTrue(problem.contains("it is not a PNG file"), problem);
    }

    @Test
    void anAlphaChannelAloneIsNotTransparency() throws IOException {
        File f = new File(dir, "a.png");
        BufferedImage img = new BufferedImage(512, 512, BufferedImage.TYPE_INT_ARGB);
        for (int i = 0; i < 512 * 512; i++) {
            img.setRGB(i % 512, i / 512, 0xff336699);
        }
        ImageIO.write(img, "png", f);
        assertFalse(AppIcon.read(f).isTransparent());
        img.setRGB(0, 0, 0xfe336699);
        ImageIO.write(img, "png", f);
        assertTrue(AppIcon.read(f).isTransparent());
        assertEquals("512x512", AppIcon.read(f).size());
    }
}
