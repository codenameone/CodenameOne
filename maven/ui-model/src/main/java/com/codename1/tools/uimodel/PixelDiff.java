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
package com.codename1.tools.uimodel;

import java.awt.image.BufferedImage;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.List;
import java.util.zip.CRC32;

/// Compares two pictures of one screen. Both sides are rendered by the same JVM on the same
/// machine, so any difference past a rounding step is a real one; there is no similarity
/// score to tune.
final class PixelDiff {
    /// A channel may differ this much and still be the same colour, as in
    /// `TestUtils.imagesWithinTolerance`.
    private static final int TOLERANCE = 3;
    private static final int TILE = 8;
    private static final int HIGHLIGHT = 0xffff2d55;

    final int width;
    final int height;
    private final boolean[] changed;
    private final int tilesX;
    private final int tilesY;

    private PixelDiff(int width, int height) {
        this.width = width;
        this.height = height;
        tilesX = (width + TILE - 1) / TILE;
        tilesY = (height + TILE - 1) / TILE;
        changed = new boolean[width * height];
    }

    static PixelDiff compare(BufferedImage a, BufferedImage b) {
        int w = Math.max(a.getWidth(), b.getWidth());
        int h = Math.max(a.getHeight(), b.getHeight());
        PixelDiff d = new PixelDiff(w, h);
        int[] ra = new int[w];
        int[] rb = new int[w];
        for (int y = 0; y < h; y++) {
            row(a, y, ra);
            row(b, y, rb);
            for (int x = 0; x < w; x++) {
                d.changed[y * w + x] = differs(ra[x], rb[x]);
            }
        }
        return d;
    }

    /// A row of `img`, transparent where the other picture is larger.
    private static void row(BufferedImage img, int y, int[] out) {
        java.util.Arrays.fill(out, 0);
        if (y < img.getHeight()) {
            img.getRGB(0, y, img.getWidth(), 1, out, 0, out.length);
        }
    }

    static boolean differs(int p, int q) {
        if (p == q) {
            return false;
        }
        for (int shift = 0; shift < 32; shift += 8) {
            if (Math.abs((p >>> shift & 0xff) - (q >>> shift & 0xff)) > TOLERANCE) {
                return true;
            }
        }
        return false;
    }

    /// Forgets the differences in `area`: a region two runs of the same code draw differently
    /// says nothing about the change. Returns what was forgotten.
    PixelDiff subtract(PixelDiff area) {
        PixelDiff taken = copy();
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                if (area.has(x, y)) {
                    changed[y * width + x] = false;
                } else {
                    taken.changed[y * width + x] = false;
                }
            }
        }
        return taken;
    }

    /// Whether the two pictures differ there.
    boolean has(int x, int y) {
        return x >= 0 && y >= 0 && x < width && y < height && changed[y * width + x];
    }

    /// Whether the two pictures differ anywhere in `box`.
    boolean touches(int[] box) {
        for (int y = box[1]; y < box[1] + box[3]; y++) {
            for (int x = box[0]; x < box[0] + box[2]; x++) {
                if (has(x, y)) {
                    return true;
                }
            }
        }
        return false;
    }

    /// The differences with what is around them, tile by tile: the box around two noisy corners
    /// would take everything between them.
    PixelDiff spread() {
        PixelDiff d = new PixelDiff(width, height);
        boolean[] tiles = tiles();
        for (int t = 0; t < tiles.length; t++) {
            if (tiles[t]) {
                d.set((t % tilesX - 1) * TILE, (t / tilesX - 1) * TILE, 3 * TILE, 3 * TILE, true);
            }
        }
        return d;
    }

    PixelDiff copy() {
        PixelDiff d = new PixelDiff(width, height);
        System.arraycopy(changed, 0, d.changed, 0, changed.length);
        return d;
    }

    void clear(int x, int y, int w, int h) {
        set(x, y, w, h, false);
    }

    void fill(int[] box) {
        set(box[0], box[1], box[2], box[3], true);
    }

    private void set(int x, int y, int w, int h, boolean to) {
        for (int py = Math.max(0, y); py < Math.min(height, y + h); py++) {
            for (int px = Math.max(0, x); px < Math.min(width, x + w); px++) {
                changed[py * width + px] = to;
            }
        }
    }

    int count() {
        int n = 0;
        for (boolean c : changed) {
            if (c) {
                n++;
            }
        }
        return n;
    }

    /// Part of the screen that differs, from 0 to 1.
    double fraction() {
        return changed.length == 0 ? 0 : (double) count() / changed.length;
    }

    /// The changed areas as `{x, y, w, h}`, neighbouring ones joined, top to bottom.
    List<int[]> boxes() {
        boolean[] tiles = tiles();
        List<int[]> out = new ArrayList<int[]>();
        for (int t = 0; t < tiles.length; t++) {
            if (tiles[t]) {
                out.add(flood(tiles, t));
            }
        }
        return out;
    }

    private boolean[] tiles() {
        boolean[] tiles = new boolean[tilesX * tilesY];
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                if (changed[y * width + x]) {
                    tiles[y / TILE * tilesX + x / TILE] = true;
                }
            }
        }
        return tiles;
    }

    /// Takes the group of tiles around `start`, two apart at most, and returns the box of
    /// the pixels in it.
    private int[] flood(boolean[] tiles, int start) {
        int x0 = Integer.MAX_VALUE;
        int y0 = Integer.MAX_VALUE;
        int x1 = -1;
        int y1 = -1;
        Deque<Integer> queue = new ArrayDeque<Integer>();
        queue.add(Integer.valueOf(start));
        tiles[start] = false;
        while (!queue.isEmpty()) {
            int t = queue.poll().intValue();
            int tx = t % tilesX;
            int ty = t / tilesX;
            for (int y = ty * TILE; y < Math.min(height, (ty + 1) * TILE); y++) {
                for (int x = tx * TILE; x < Math.min(width, (tx + 1) * TILE); x++) {
                    if (changed[y * width + x]) {
                        x0 = Math.min(x0, x);
                        y0 = Math.min(y0, y);
                        x1 = Math.max(x1, x);
                        y1 = Math.max(y1, y);
                    }
                }
            }
            for (int ny = Math.max(0, ty - 2); ny <= Math.min(tilesY - 1, ty + 2); ny++) {
                for (int nx = Math.max(0, tx - 2); nx <= Math.min(tilesX - 1, tx + 2); nx++) {
                    int n = ny * tilesX + nx;
                    if (tiles[n]) {
                        tiles[n] = false;
                        queue.add(Integer.valueOf(n));
                    }
                }
            }
        }
        return new int[]{x0, y0, x1 - x0 + 1, y1 - y0 + 1};
    }

    /// The new picture, faded, with what differs in one strong colour.
    BufferedImage picture(BufferedImage after) {
        BufferedImage out = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        int[] row = new int[width];
        for (int y = 0; y < height; y++) {
            row(after, y, row);
            for (int x = 0; x < width; x++) {
                if (changed[y * width + x]) {
                    row[x] = HIGHLIGHT;
                } else {
                    int p = row[x];
                    int grey = ((p >> 16 & 0xff) * 30 + (p >> 8 & 0xff) * 59 + (p & 0xff) * 11) / 100;
                    int v = 200 + grey * 55 / 255;
                    row[x] = 0xff000000 | v << 16 | v << 8 | v;
                }
            }
            out.setRGB(0, y, width, 1, row, 0, width);
        }
        return out;
    }

    /// A checksum of one area of a picture, so a repaint of the same area reads as new.
    static String checksum(BufferedImage img, int[] box) {
        return checksum(img, box, Collections.<int[]>emptyList());
    }

    /// A checksum of what `img` shows where the two pictures differ, and of where that is.
    String checksum(BufferedImage img) {
        CRC32 crc = new CRC32();
        int[] row = new int[width];
        for (int y = 0; y < height; y++) {
            row(img, y, row);
            for (int x = 0; x < width; x++) {
                if (changed[y * width + x]) {
                    for (int v : new int[]{x >> 8, x, y >> 8, y, row[x] >> 16, row[x] >> 8, row[x]}) {
                        crc.update(v);
                    }
                }
            }
        }
        return Long.toHexString(crc.getValue());
    }

    /// As `checksum`, without what lies in the `skip` boxes.
    static String checksum(BufferedImage img, int[] box, List<int[]> skip) {
        CRC32 crc = new CRC32();
        for (int y = Math.max(0, box[1]); y < Math.min(img.getHeight(), box[1] + box[3]); y++) {
            for (int x = Math.max(0, box[0]); x < Math.min(img.getWidth(), box[0] + box[2]); x++) {
                if (!isIn(skip, x, y)) {
                    int p = img.getRGB(x, y);
                    crc.update(p >> 16);
                    crc.update(p >> 8);
                    crc.update(p);
                }
            }
        }
        return Long.toHexString(crc.getValue());
    }

    /// About the colour there is most of in an area. It says little about it, and says the same
    /// when the area is a digit wider.
    static String mainColour(BufferedImage img, int[] box, List<int[]> skip) {
        int[] counts = new int[512];
        int best = 0;
        for (int y = Math.max(0, box[1]); y < Math.min(img.getHeight(), box[1] + box[3]); y++) {
            for (int x = Math.max(0, box[0]); x < Math.min(img.getWidth(), box[0] + box[2]); x++) {
                if (!isIn(skip, x, y)) {
                    int p = img.getRGB(x, y);
                    int about = (p >> 21 & 7) << 6 | (p >> 13 & 7) << 3 | p >> 5 & 7;
                    counts[about]++;
                    best = counts[about] > counts[best] ? about : best;
                }
            }
        }
        return "about " + best;
    }

    static boolean isIn(List<int[]> boxes, int x, int y) {
        for (int[] b : boxes) {
            if (x >= b[0] && y >= b[1] && x < b[0] + b[2] && y < b[1] + b[3]) {
                return true;
            }
        }
        return false;
    }
}
