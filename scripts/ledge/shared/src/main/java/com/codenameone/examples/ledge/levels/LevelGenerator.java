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
package com.codenameone.examples.ledge.levels;

import com.codename1.gaming.platformer.InputLog;
import com.codename1.gaming.platformer.LevelData;
import com.codename1.gaming.platformer.Solver;
import java.util.Random;

/// Builds a level sketch from hand-made pieces -- a gap, a pit of spikes under
/// a ledge, a ladder up to a gem, a patrolling slime -- chosen by a seed and
/// weighted by the words of a request ("a long cave full of spikes"), then
/// has the engine's `Solver` prove it can be finished.
///
/// This is what the editor's "Surprise me" makes on the device, and what the
/// server answers with when no language model is configured or the model's
/// level cannot be finished.
public final class LevelGenerator {
    /// The rows of every generated level; the floor's top is row 14.
    public static final int ROWS = 16;

    private static final String HEADER_ABILITIES =
            "\"abilities\": [\"move\", \"ladder\", \"walljump\", \"jump\", \"crouch\", \"dash\"]";

    /// Pieces, each its columns' bottom rows (the last two are the floor);
    /// the rest of the column above is open air. A piece starts and ends on
    /// the floor so any two can follow each other.
    private static final String[][] PIECES = {
        // 0 a run with a coin arc
        {"..ooo...", "........", "........", "########", "########"},
        // 1 a short gap
        {"...o.o..", "........", "........", "###...##", "###...##"},
        // 2 a hill
        {"....o.....", "...###....", "..######..", "##########", "##########"},
        // 3 spikes under a ledge
        {"...=====....", "............", "............", "............",
            "##^^^^^^^^##", "############"},
        // 4 a slime on patrol
        {"..ooo.....", "..........", "....e.....", "##########", "##########"},
        // 5 floating ledges over a wide gap
        {".....ooo.......", "....=====......", "...............", "...............",
            "##...........##", "##...........##"},
        // 6 a ladder to a coin shelf
        {".==ooo===.", ".H........", ".H........", ".H........", "##########", "##########"},
        // 7 slopes
        {"....o.....", "...##.....", "../##\\....", "./####\\...", "##########", "##########"},
        // 8 a beetle and a step
        {".........", "......###", "..w...###", "#########", "#########"},
        // 9 a bat over a gap
        {"....V.....", "..........", "..........", "##......##", "##......##"},
        // 10 a spring up to a high shelf
        {".....=====o", "...........", "...........", "...........", "...........",
            "..s........", "###########", "###########"},
        // 11 a turret on a tower
        {"......T..", ".....###.", ".....###.", "#########", "#########"},
    };

    private static final int SPIKES = 3;
    private static final int[] ENEMIES = {4, 8, 9, 11};
    private static final int LADDER = 6;
    private static final int GAP = 1;
    private static final int WIDE_GAP = 5;

    private LevelGenerator() {
    }

    /// The world a request reads as, by its words: a cave, a foundry, the sky
    /// or a forge, and the meadow otherwise.
    public static String theme(String request) {
        String r = asciiLower(request);
        if (r.indexOf("cave") >= 0 || r.indexOf("crystal") >= 0 || r.indexOf("dark") >= 0) {
            return "cavern";
        }
        if (r.indexOf("factory") >= 0 || r.indexOf("foundry") >= 0 || r.indexOf("machine") >= 0) {
            return "foundry";
        }
        if (r.indexOf("sky") >= 0 || r.indexOf("cloud") >= 0) {
            return "sky";
        }
        if (r.indexOf("lava") >= 0 || r.indexOf("fire") >= 0 || r.indexOf("forge") >= 0) {
            return "forge";
        }
        return "meadow";
    }

    /// Makes a sketch from a request and a seed, without checking it.
    ///
    /// #### Parameters
    ///
    /// - `request`: what the player asked for, in words; may be empty
    /// - `seed`: picks the pieces
    ///
    /// #### Returns
    ///
    /// the sketch
    public static String sketch(String request, long seed) {
        String r = asciiLower(request);
        Random rnd = new Random(seed);
        int[] weights = new int[PIECES.length];
        for (int i = 0; i < weights.length; i++) {
            weights[i] = 3;
        }
        if (r.indexOf("spike") >= 0 || r.indexOf("thorn") >= 0) {
            weights[SPIKES] = 12;
        }
        if (r.indexOf("enem") >= 0 || r.indexOf("monster") >= 0 || r.indexOf("slime") >= 0) {
            for (int e : ENEMIES) {
                weights[e] = 9;
            }
        }
        if (r.indexOf("ladder") >= 0 || r.indexOf("climb") >= 0) {
            weights[LADDER] = 12;
        }
        if (r.indexOf("jump") >= 0 || r.indexOf("gap") >= 0) {
            weights[GAP] = 10;
            weights[WIDE_GAP] = 8;
        }
        boolean easy = r.indexOf("easy") >= 0 || r.indexOf("gentle") >= 0 || r.indexOf("first") >= 0;
        if (easy) {
            weights[SPIKES] = 1;
            weights[WIDE_GAP] = 1;
            weights[11] = 0;
        }
        int count = r.indexOf("long") >= 0 ? 14 : r.indexOf("short") >= 0 ? 5 : 9;
        StringBuilder[] rows = new StringBuilder[ROWS];
        for (int i = 0; i < ROWS; i++) {
            rows[i] = new StringBuilder();
        }
        append(rows, new String[] {"......", "..S...", "######", "######"});
        int total = 0;
        for (int w : weights) {
            total += w;
        }
        int last = -1;
        for (int n = 0; n < count; n++) {
            int pick;
            do {
                int roll = rnd.nextInt(total);
                pick = 0;
                while (roll >= weights[pick]) {
                    roll -= weights[pick];
                    pick++;
                }
            } while (pick == last);
            last = pick;
            if (n == count / 2) {
                append(rows, new String[] {"...", ".C.", "###", "###"});
            }
            append(rows, PIECES[pick]);
        }
        append(rows, new String[] {"........", "....X...", "########", "########"});
        String theme = theme(r);
        StringBuilder sb = new StringBuilder();
        sb.append("{\"name\": \"").append(name(rnd, theme)).append("\", \"theme\": \"").append(theme)
                .append("\", \"par\": ").append(20 + count * 6)
                .append(", \"health\": 3, \"tuning\": {\"maxJumps\": 2},\n ").append(HEADER_ABILITIES).append("}\n---\n");
        for (int i = 0; i < ROWS; i++) {
            sb.append(rows[i]).append('\n');
        }
        return sb.toString();
    }

    /// Makes a level from a request and proves it can be finished, trying
    /// further seeds until the solver finds a route.
    ///
    /// #### Parameters
    ///
    /// - `request`: what the player asked for, in words
    /// - `seed`: the first seed to try
    /// - `budgetTicks`: the solver's budget for each try
    ///
    /// #### Returns
    ///
    /// the sketch, or null when no try could be finished
    public static String solvable(String request, long seed, long budgetTicks) {
        for (int attempt = 0; attempt < 6; attempt++) {
            String s = sketch(request, seed + attempt * 7919L);
            if (check(s, budgetTicks) != null) {
                return s;
            }
        }
        return null;
    }

    /// Proves a sketch can be finished.
    ///
    /// #### Parameters
    ///
    /// - `sketch`: the level
    /// - `budgetTicks`: how much simulation the solver may spend
    ///
    /// #### Returns
    ///
    /// a finishing run's input, or null when the sketch is not a level or no
    /// route was found in the budget
    public static InputLog check(String sketch, long budgetTicks) {
        LevelData level;
        try {
            level = LevelData.parse(LevelSketch.compile(sketch));
        } catch (RuntimeException e) {
            return null;
        }
        return new Solver(level, 7, 1).solve(budgetTicks);
    }

    /// Folds ASCII letters by hand: `toLowerCase` is locale sensitive, and on
    /// a Turkish device "SPIKES" would not contain "spike".
    private static String asciiLower(String s) {
        if (s == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            sb.append(c >= 'A' && c <= 'Z' ? (char) (c + 32) : c);
        }
        return sb.toString();
    }

    private static void append(StringBuilder[] rows, String[] piece) {
        int width = piece[0].length();
        int top = ROWS - piece.length;
        for (int i = 0; i < ROWS; i++) {
            if (i < top) {
                for (int c = 0; c < width; c++) {
                    rows[i].append('.');
                }
            } else {
                rows[i].append(piece[i - top]);
            }
        }
    }

    private static String name(Random rnd, String theme) {
        String[] first = {"Windy", "Hidden", "Crooked", "Golden", "Restless", "Quiet", "Tumbling"};
        String[] meadow = {"Hollow", "Meadow", "Ridge", "Path"};
        String[] cavern = {"Grotto", "Depths", "Tunnels", "Hollow"};
        String[] foundry = {"Works", "Gears", "Furnace", "Line"};
        String[] sky = {"Heights", "Drift", "Isles", "Stair"};
        String[] forge = {"Embers", "Crucible", "Cinders", "Anvil"};
        String[] second = "cavern".equals(theme) ? cavern : "foundry".equals(theme) ? foundry
                : "sky".equals(theme) ? sky : "forge".equals(theme) ? forge : meadow;
        return first[rnd.nextInt(first.length)] + " " + second[rnd.nextInt(second.length)];
    }
}
