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

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import javax.imageio.ImageIO;

/// The application's icon, held to what the builds take: a square PNG of 512 or 1024 pixels,
/// which they scale to every size a platform asks for.
public final class AppIcon {
    /// The sizes a build takes, in words.
    public static final String SIZES = "512x512 or 1024x1024";
    private static final int[] SIGNATURE = {0x89, 'P', 'N', 'G', 0x0d, 0x0a, 0x1a, 0x0a};

    private final BufferedImage image;

    private AppIcon(BufferedImage image) {
        this.image = image;
    }

    /// Reads an icon.
    ///
    /// @throws IOException when it is not a PNG, whatever its name says, or a damaged one
    public static AppIcon read(File file) throws IOException {
        byte[] bytes = Files.readAllBytes(file.toPath());
        for (int i = 0; i < SIGNATURE.length; i++) {
            if (i >= bytes.length || (bytes[i] & 0xff) != SIGNATURE[i]) {
                throw new IOException("it is not a PNG file");
            }
        }
        BufferedImage image;
        try {
            image = ImageIO.read(new ByteArrayInputStream(bytes));
        } catch (RuntimeException e) {
            throw new IOException("the PNG is damaged", e);
        } catch (IOException e) {
            throw new IOException("the PNG is damaged", e);
        }
        if (image == null) {
            throw new IOException("the PNG is damaged");
        }
        return new AppIcon(image);
    }

    /// Its size, `512x512`.
    public String size() {
        return image.getWidth() + "x" + image.getHeight();
    }

    /// Whether a build takes an icon of this size.
    public boolean isSizeAccepted() {
        int w = image.getWidth();
        return w == image.getHeight() && (w == 512 || w == 1024);
    }

    /// Whether any pixel lets the background through. An alpha channel in which every pixel is
    /// opaque does no harm: the asset compiler drops it.
    public boolean isTransparent() {
        if (!image.getColorModel().hasAlpha()) {
            return false;
        }
        for (int y = 0; y < image.getHeight(); y++) {
            for (int x = 0; x < image.getWidth(); x++) {
                if (image.getRGB(x, y) >>> 24 != 0xff) {
                    return true;
                }
            }
        }
        return false;
    }

    /// What stops a build from taking the icon, or null.
    static String problem(File file) {
        try {
            AppIcon icon = read(file);
            return icon.isSizeAccepted() ? null : "The icon " + file + " is " + icon.size() + ". It must be a "
                    + SIZES + " pixel PNG image. It will be scaled to the proper sizes for devices";
        } catch (IOException e) {
            return "Error reading the icon " + file + ": " + e.getMessage() + ". The icon must be a " + SIZES
                    + " pixel PNG image. It will be scaled to the proper sizes for devices";
        }
    }
}
