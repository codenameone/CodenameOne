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
package com.codename1.maven;

import com.codename1.builders.BuildException;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageOutputStream;

/// A picture made ready for a launch page. A screenshot at a phone's full resolution is several
/// times what the page shows: it is drawn about 300 points wide, so at most 1560 pixels high is
/// sharp on every screen, and it is what a visitor on a phone waits for.
final class LaunchpadPicture {
    /// The longer side, in pixels.
    static final int LONGEST = 1560;
    /// A photograph kept as PNG is what this is for; a flat screenshot stays PNG, crisp.
    private static final int WORTH_JPEG = 200 * 1024;

    private final byte[] data;
    private final String ext;

    private LaunchpadPicture(byte[] data, String ext) {
        this.data = data;
        this.ext = ext;
    }

    byte[] bytes() {
        return data; //NOPMD MethodReturnsInternalArray - written straight to a request or a zip
    }

    /// `png`, `jpg` or `webp`.
    String extension() {
        return ext;
    }

    static boolean isPicture(String name) {
        String n = LaunchpadPublisher.asciiLower(name);
        return n.endsWith(".png") || n.endsWith(".jpg") || n.endsWith(".jpeg") || n.endsWith(".webp");
    }

    /// Reads a PNG, JPEG or WebP, scaled down when it is larger than the page can use. A WebP goes
    /// as it is: Java cannot read one, and it is already small.
    static LaunchpadPicture read(File file) throws BuildException {
        String name = LaunchpadPublisher.asciiLower(file.getName());
        try {
            byte[] raw = Files.readAllBytes(file.toPath());
            if (name.endsWith(".webp")) {
                return new LaunchpadPicture(raw, "webp");
            }
            BufferedImage img = ImageIO.read(file);
            if (img == null) {
                throw new BuildException(file + " is not a PNG, JPEG or WebP picture.");
            }
            String ext = name.endsWith(".png") ? "png" : "jpg";
            double scale = Math.min(1, LONGEST / (double) Math.max(img.getWidth(), img.getHeight()));
            if (scale < 1) {
                img = scale(img, (int) Math.max(1, Math.round(img.getWidth() * scale)),
                        (int) Math.max(1, Math.round(img.getHeight() * scale)));
                raw = "png".equals(ext) ? png(img) : jpeg(img);
            }
            if ("png".equals(ext) && raw.length > WORTH_JPEG && opaque(img)) {
                byte[] jpeg = jpeg(img);
                if (jpeg.length < raw.length / 2) {
                    return new LaunchpadPicture(jpeg, "jpg");
                }
            }
            return new LaunchpadPicture(raw, ext);
        } catch (IOException e) {
            throw new BuildException("Couldn't read the picture " + file + ": " + e.getMessage(), e);
        }
    }

    /// Phones save screenshots with an alpha channel nothing uses, so the pixels are asked.
    private static boolean opaque(BufferedImage img) {
        if (!img.getColorModel().hasAlpha()) {
            return true;
        }
        int[] row = new int[img.getWidth()];
        for (int y = 0; y < img.getHeight(); y++) {
            img.getRGB(0, y, row.length, 1, row, 0, row.length);
            for (int p : row) {
                if (p >>> 24 != 0xff) {
                    return false;
                }
            }
        }
        return true;
    }

    /// Halves until the last step is less than a halving, so no source pixel is skipped.
    private static BufferedImage scale(BufferedImage from, int width, int height) {
        BufferedImage img = from;
        int type = from.getColorModel().hasAlpha() ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB;
        while (img.getWidth() != width || img.getHeight() != height) {
            int w = Math.max(width, (img.getWidth() + 1) / 2);
            int h = Math.max(height, (img.getHeight() + 1) / 2);
            BufferedImage next = new BufferedImage(w, h, type);
            Graphics2D g = next.createGraphics();
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            g.drawImage(img, 0, 0, w, h, null);
            g.dispose();
            img = next;
        }
        return img;
    }

    private static byte[] png(BufferedImage img) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(img, "png", out);
        return out.toByteArray();
    }

    private static byte[] jpeg(BufferedImage from) throws IOException {
        // The encoder refuses an alpha channel and some palettes.
        BufferedImage img = new BufferedImage(from.getWidth(), from.getHeight(), BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.drawImage(from, 0, 0, null);
        g.dispose();
        ImageWriter writer = ImageIO.getImageWritersByFormatName("jpg").next();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ImageOutputStream to = ImageIO.createImageOutputStream(out)) {
            ImageWriteParam how = writer.getDefaultWriteParam();
            how.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
            how.setCompressionQuality(0.9f);
            writer.setOutput(to);
            writer.write(null, new IIOImage(img, null, null), how);
        } finally {
            writer.dispose();
        }
        return out.toByteArray();
    }
}
