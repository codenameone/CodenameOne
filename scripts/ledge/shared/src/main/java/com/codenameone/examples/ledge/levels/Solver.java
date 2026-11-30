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

import com.codename1.gaming.platformer.Actor;
import com.codename1.gaming.platformer.Body;
import com.codename1.gaming.platformer.GlideAbility;
import com.codename1.gaming.platformer.Input;
import com.codename1.gaming.platformer.InputLog;
import com.codename1.gaming.platformer.JetpackAbility;
import com.codename1.gaming.platformer.LevelData;
import com.codename1.gaming.platformer.PlatformWorld;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/// Proves a level can be finished by finding a run that finishes it.
///
/// The simulation is deterministic, so a run is just its input, and any state a
/// run reached can be reached again by replaying that input from the start.
/// The solver keeps an archive of the places it has reached (a tile, whether
/// the hero stood, the keys held and the switches thrown), each with the
/// shortest input that got there. Every round it goes back to one of them --
/// favouring the ones nearest the goal and the ones it has tried least -- and
/// presses buttons at random from there for a moment, archiving whatever is
/// new. This is the "Go-Explore" idea, and platformers suit it well: being
/// somewhere new is almost always progress.
///
/// The level editor runs it before a level is published, the server runs it on
/// levels a language model wrote, and the template's tests run it over every
/// shipped level. The run it finds also drives the menu's attract mode.
public final class Solver {
    /// Button chords the solver holds, most of them heading right.
    private static final int[] CHORDS = {
        Input.RIGHT | Input.RUN,
        Input.RIGHT | Input.RUN | Input.JUMP,
        Input.RIGHT | Input.JUMP,
        Input.RIGHT,
        Input.LEFT | Input.RUN,
        Input.LEFT | Input.RUN | Input.JUMP,
        Input.LEFT | Input.JUMP,
        Input.JUMP,
        0,
        Input.UP,
        Input.DOWN,
        Input.DOWN | Input.JUMP,
        Input.RIGHT | Input.RUN | Input.DASH,
        Input.LEFT | Input.DASH,
        Input.UP | Input.RIGHT,
        Input.ACTIVATE,
        Input.RIGHT | Input.FIRE,
        Input.LEFT | Input.FIRE,
        Input.FIRE | Input.JUMP,
    };

    private final LevelData level;
    private final long seed;
    private final Random random;
    private final Map<Long, Cell> archive = new HashMap<Long, Cell>();
    private final List<Cell> cells = new ArrayList<Cell>();
    private int maxTicks = 60 * 60 * 5;
    private long simulatedTicks;

    private static final class Cell {
        final int[] input;
        final int distance;
        final int col;
        final int row;
        int chosen;

        Cell(int[] input, int distance, int col, int row) {
            this.input = input;
            this.distance = distance;
            this.col = col;
            this.row = row;
        }
    }

    /// A solver for one level and seed.
    ///
    /// #### Parameters
    ///
    /// - `level`: the level
    /// - `seed`: the world seed runs use
    /// - `searchSeed`: seeds the solver's own choices, so a search repeats
    public Solver(LevelData level, long seed, long searchSeed) {
        this.level = level;
        this.seed = seed;
        this.random = new Random(searchSeed);
    }

    /// The longest run the solver will consider, in ticks. Five minutes by default.
    ///
    /// #### Parameters
    ///
    /// - `ticks`: the cap
    public void setMaxTicks(int ticks) {
        maxTicks = ticks;
    }

    /// Ticks simulated so far, the solver's measure of effort.
    ///
    /// #### Returns
    ///
    /// the tick count
    public long getSimulatedTicks() {
        return simulatedTicks;
    }

    /// Searches for a finishing run.
    ///
    /// #### Parameters
    ///
    /// - `budgetTicks`: how many ticks of simulation to spend before giving up
    ///
    /// #### Returns
    ///
    /// the input of a run that reaches the goal, or null when none was found in
    /// the budget
    public InputLog solve(long budgetTicks) {
        PlatformWorld start = level.createWorld(seed);
        add(new int[0], start);
        while (simulatedTicks < budgetTicks) {
            Cell from = pick();
            from.chosen++;
            PlatformWorld w = level.createWorld(seed);
            int deaths = w.getDeaths();
            for (int i = 0; i < from.input.length; i++) {
                w.step(from.input[i]);
            }
            simulatedTicks += from.input.length;
            int[] buf = new int[from.input.length + 240];
            System.arraycopy(from.input, 0, buf, 0, from.input.length);
            int n = from.input.length;
            int segments = 1 + random.nextInt(6);
            boolean dead = false;
            for (int s = 0; s < segments && !dead; s++) {
                int chord = CHORDS[random.nextInt(CHORDS.length)];
                int hold = 3 + random.nextInt(26);
                for (int t = 0; t < hold; t++) {
                    if (n >= maxTicks || n >= buf.length) {
                        dead = true;
                        break;
                    }
                    // Releasing jump for a tick now and then lets a held jump
                    // chord jump again instead of only once.
                    int in = (t == hold - 1 && (chord & Input.JUMP) != 0) ? chord & ~Input.JUMP : chord;
                    w.step(in);
                    buf[n++] = in;
                    simulatedTicks++;
                    if (w.isComplete()) {
                        int[] done = new int[n];
                        System.arraycopy(buf, 0, done, 0, n);
                        return toLog(done);
                    }
                    if (w.getDeaths() != deaths || w.isGameOver() || w.getPlayer() == null
                            || !w.getPlayer().isAlive()) {
                        dead = true;
                        break;
                    }
                    if ((t & 3) == 3) {
                        int[] in2 = new int[n];
                        System.arraycopy(buf, 0, in2, 0, n);
                        add(in2, w);
                    }
                }
            }
        }
        return null;
    }

    private void add(int[] input, PlatformWorld w) {
        Actor p = w.getPlayer();
        if (p == null) {
            return;
        }
        Body b = p.getBody();
        int ts = w.getGrid().getTileSize();
        int col = (b.x + b.w / 2) / ts;
        int row = (b.y + b.h - 1) / ts;
        long key = col;
        key = key * 1024 + row;
        key = key * 2 + (b.isGrounded() ? 1 : 0);
        key = key * 16 + Math.min(15, w.getKeys().size());
        key = key * 4 + (w.isChannelOn(1) ? 1 : 0) + (w.isChannelOn(2) ? 2 : 0);
        key = key * 4 + (p.getAbility(JetpackAbility.class) != null ? 1 : 0)
                + (p.getAbility(GlideAbility.class) != null ? 2 : 0);
        // Damage done to the enemies is progress too: a boss is beaten a hit
        // at a time, and every hit has to be a place worth coming back to.
        int foes = 0;
        List<Actor> actors = w.getActors();
        for (int i = 1; i < actors.size(); i++) {
            Actor a = actors.get(i);
            if (a.isAlive()) {
                foes += a.getHealth() == null ? 1 : a.getHealth().getCurrent();
            }
        }
        key = key * 64 + Math.min(63, foes);
        Cell old = archive.get(Long.valueOf(key));
        if (old != null && old.input.length <= input.length) {
            return;
        }
        int[] goal = w.getGoal();
        int gc = (goal[0] + goal[2] / 2) / ts;
        int gr = (goal[1] + goal[3] / 2) / ts;
        int dist = Math.abs(col - gc) + Math.abs(row - gr);
        Cell c = new Cell(input, dist, col, row);
        if (old != null) {
            c.chosen = old.chosen;
            cells.remove(old);
        }
        archive.put(Long.valueOf(key), c);
        cells.add(c);
    }

    /// Where the search came closest to the goal, for telling a level's author
    /// where it got stuck.
    ///
    /// #### Returns
    ///
    /// `{column, row, distance in tiles}`, or null before a search
    public int[] getClosest() {
        Cell best = null;
        for (int i = 0; i < cells.size(); i++) {
            Cell c = cells.get(i);
            if (best == null || c.distance < best.distance) {
                best = c;
            }
        }
        return best == null ? null : new int[] {best.col, best.row, best.distance};
    }

    /// How many distinct places the search has reached.
    ///
    /// #### Returns
    ///
    /// the archive size
    public int getExplored() {
        return cells.size();
    }

    private Cell pick() {
        if (random.nextInt(2) == 0) {
            // Among the cells nearest the goal, the least tried.
            Cell best = null;
            for (int i = 0; i < cells.size(); i++) {
                Cell c = cells.get(i);
                if (best == null || c.distance * 4 + c.chosen < best.distance * 4 + best.chosen) {
                    best = c;
                }
            }
            return best;
        }
        // Otherwise anywhere, the least tried first.
        Cell pick = cells.get(random.nextInt(cells.size()));
        for (int k = 0; k < 3; k++) {
            Cell c = cells.get(random.nextInt(cells.size()));
            if (c.chosen < pick.chosen) {
                pick = c;
            }
        }
        return pick;
    }

    private static InputLog toLog(int[] input) {
        InputLog log = new InputLog();
        for (int i = 0; i < input.length; i++) {
            log.add(input[i]);
        }
        return log;
    }
}
