/*
 * Copyright (c) 2026, Codename One and/or its affiliates.
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to
 * deal in the Software without restriction, including without limitation the
 * rights to use, copy, modify, merge, publish, distribute, sublicense, and/or
 * sell copies of the Software, and to permit persons to whom the Software is
 * furnished to do so.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING
 * FROM, OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS
 * IN THE SOFTWARE.
 */
package com.codenameone.examples.gallery.skyline;

import com.codename1.gaming.platformer.Rng;

/// Builds Skyline Sprint's run from a seed: rooftops of varying height with
/// gaps between them, electrified barriers to hop, security drones to duck
/// or jump, and arcs of energy chips. The same seed always builds the same
/// city, so a run can be replayed or raced.
///
/// The result is level JSON, the same format a hand-built level uses -- the
/// engine does not know the level was generated.
public final class City {
    /// Rows in the level.
    public static final int ROWS = 16;

    private City() {
    }

    /// The level for `seed`, `length` columns long.
    public static String build(long seed, int length) {
        Rng rng = new Rng(seed);
        // Rows as StringBuilders, not char arrays: ParparVM keeps Latin-1
        // strings narrow only when they are built this way.
        StringBuilder[] g = new StringBuilder[ROWS];
        for (int r = 0; r < ROWS; r++) {
            g[r] = new StringBuilder(length);
            for (int c = 0; c < length; c++) {
                g[r].append('.');
            }
        }
        StringBuilder ents = new StringBuilder();
        int c = 0;
        int roof = 11;
        int coins = 0;
        while (c < length - 12) {
            // A building: its width grows with distance, so do its gaps.
            int difficulty = Math.min(4, c / 150);
            int width = 10 + rng.nextInt(12) - difficulty;
            if (c == 0) {
                width = 24;
            }
            fill(g, c, roof, Math.min(length - 1, c + width - 1));
            if (c > 0 && width > 9) {
                int kind = rng.nextInt(4);
                int at = c + 3 + rng.nextInt(width - 7);
                if (kind == 0) {
                    g[roof - 1].setCharAt(at, '^');
                } else if (kind == 1) {
                    ents.append(ents.length() == 0 ? "" : ",").append("{\"type\":\"enemy\",\"at\":[")
                            .append(at).append(',').append(roof - 3)
                            .append("],\"kind\":\"drone\",\"brain\":\"turret\",\"stompable\":true,\"hp\":1}");
                } else if (kind == 2) {
                    // an arc of chips over a jump
                    for (int k = 0; k < 5; k++) {
                        int h = k == 0 || k == 4 ? 2 : k == 2 ? 4 : 3;
                        coin(ents, at - 2 + k, roof - 1 - h);
                        coins++;
                    }
                }
            }
            // a line of chips along the roof
            for (int k = 2; k < width - 2; k += 3) {
                if (g[roof - 1].charAt(c + k) == '.' && rng.nextInt(3) == 0) {
                    coin(ents, c + k, roof - 1);
                    coins++;
                }
            }
            c += width;
            int gap = 2 + rng.nextInt(2 + difficulty / 2);
            c += gap;
            int step = rng.nextInt(5) - 2;
            roof = Math.max(8, Math.min(13, roof + step));
        }
        fill(g, c, roof, length - 1);
        StringBuilder sb = new StringBuilder();
        sb.append("{\"name\":\"Skyline Sprint\",\"tileSize\":16,\"lives\":1,\"tiles\":[");
        for (int r = 0; r < ROWS; r++) {
            sb.append(r == 0 ? "" : ",").append('"').append(g[r]).append('"');
        }
        sb.append("],\"spawn\":[3,10],\"goal\":[").append(length - 4).append(',').append(roof - 4).append(",2,4]");
        sb.append(",\"abilities\":[\"move\",\"jump\",\"crouch\"],\"tuning\":{\"runSpeed\":2.6,\"jumpSpeed\":4.8}");
        sb.append(",\"entities\":[").append(ents).append("]}");
        return sb.toString();
    }

    private static void coin(StringBuilder ents, int col, int row) {
        ents.append(ents.length() == 0 ? "" : ",").append("{\"type\":\"coin\",\"at\":[").append(col).append(',')
                .append(row).append("]}");
    }

    private static void fill(StringBuilder[] g, int c0, int roof, int c1) {
        for (int c = c0; c <= c1 && c < g[0].length(); c++) {
            for (int r = roof; r < ROWS; r++) {
                g[r].setCharAt(c, '#');
            }
        }
    }
}
