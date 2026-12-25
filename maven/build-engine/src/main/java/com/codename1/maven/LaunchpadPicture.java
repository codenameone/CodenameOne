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
import java.awt.geom.AffineTransform;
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
            int turn = "jpg".equals(ext) ? orientation(raw) : 1;
            double scale = Math.min(1, LONGEST / (double) Math.max(img.getWidth(), img.getHeight()));
            if (scale < 1) {
                img = scale(img, (int) Math.max(1, Math.round(img.getWidth() * scale)),
                        (int) Math.max(1, Math.round(img.getHeight() * scale)));
                // What is written again has no Exif block to say how the camera was held.
                img = upright(img, turn);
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

    /// How the camera was held: the Exif orientation, 1 to 8, or 1 when the file has none.
    static int orientation(byte[] jpeg) {
        int at = 2;
        while (at + 4 <= jpeg.length && (jpeg[at] & 0xff) == 0xff) {
            int marker = jpeg[at + 1] & 0xff;
            int size = number(jpeg, at + 2, 2, false);
            if (marker == 0xda || size < 2) {
                return 1;
            }
            int tiff = at + 10;
            if (marker == 0xe1 && size > 16 && number(jpeg, at + 4, 4, false) == 0x45786966) {
                boolean little = number(jpeg, tiff, 1, false) == 'I';
                int dir = number(jpeg, tiff + 4, 4, little);
                int entries = dir < 0 || dir > size ? 0 : number(jpeg, tiff + dir, 2, little);
                for (int i = 0; i < entries; i++) {
                    int entry = tiff + dir + 2 + i * 12;
                    if (number(jpeg, entry, 2, little) == 0x0112) {
                        int o = number(jpeg, entry + 8, 2, little);
                        return o >= 1 && o <= 8 ? o : 1;
                    }
                }
                return 1;
            }
            at += 2 + size;
        }
        return 1;
    }

    /// An unsigned number of a file, 0 past its end.
    private static int number(byte[] data, int at, int bytes, boolean little) {
        if (at < 0 || at + bytes > data.length) {
            return 0;
        }
        int v = 0;
        for (int i = 0; i < bytes; i++) {
            v = v << 8 | data[little ? at + bytes - 1 - i : at + i] & 0xff;
        }
        return v;
    }

    /// The picture the way it was seen, for an Exif orientation.
    private static BufferedImage upright(BufferedImage img, int orientation) {
        if (orientation == 1) {
            return img;
        }
        int w = img.getWidth();
        int h = img.getHeight();
        AffineTransform t;
        switch (orientation) {
            case 2: t = new AffineTransform(-1, 0, 0, 1, w, 0); break;
            case 3: t = new AffineTransform(-1, 0, 0, -1, w, h); break;
            case 4: t = new AffineTransform(1, 0, 0, -1, 0, h); break;
            case 5: t = new AffineTransform(0, 1, 1, 0, 0, 0); break;
            case 6: t = new AffineTransform(0, 1, -1, 0, h, 0); break;
            case 7: t = new AffineTransform(0, -1, -1, 0, h, w); break;
            default: t = new AffineTransform(0, -1, 1, 0, 0, w); break;
        }
        boolean turned = orientation > 4;
        BufferedImage to = new BufferedImage(turned ? h : w, turned ? w : h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = to.createGraphics();
        g.drawImage(img, t, null);
        g.dispose();
        return to;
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
