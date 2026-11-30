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
import com.codename1.gaming.platformer.PlatformWorld;
import com.codename1.gaming.platformer.WorldEvent;
import java.util.List;

/// Where players die. A recorded run is replayed and every tile the hero died
/// on is counted -- the same replay that verifies a score, so the map is of
/// what really happened rather than of what a client reported.
public final class Heatmap {
    private Heatmap() {
    }

    /// Adds one run's deaths to a count per tile.
    ///
    /// #### Parameters
    ///
    /// - `index`: the level index
    /// - `seed`: the seed the run was played with
    /// - `encodedLog`: its input, in `InputLog` encoding
    /// - `counts`: one entry per tile, row by row, `cols * rows` long
    ///
    /// #### Returns
    ///
    /// the deaths added, or -1 when the log could not be replayed
    public static int add(int index, long seed, String encodedLog, int[] counts) {
        if (index < 0 || index >= LevelPack.IDS.length || encodedLog == null
                || encodedLog.length() > Scoring.MAX_LOG_CHARS) {
            return -1;
        }
        InputLog log;
        try {
            log = InputLog.decode(encodedLog, Scoring.MAX_TICKS);
        } catch (IllegalArgumentException e) {
            return -1;
        }
        PlatformWorld w = LevelPack.load(index).createWorld(seed);
        int cols = w.getGrid().getCols();
        int rows = w.getGrid().getRows();
        int tile = w.getGrid().getTileSize();
        if (counts.length != cols * rows) {
            throw new IllegalArgumentException("counts must hold cols * rows entries");
        }
        int added = 0;
        int[] in = log.toArray();
        for (int i = 0; i < in.length && !w.isComplete() && !w.isGameOver(); i++) {
            w.step(in[i]);
            List<WorldEvent> events = w.getEvents();
            for (int k = 0; k < events.size(); k++) {
                WorldEvent e = events.get(k);
                if (e.getType() == WorldEvent.DEATH && "hero".equals(e.getDetail())) {
                    int c = Math.max(0, Math.min(cols - 1, e.getX() / tile));
                    int r = Math.max(0, Math.min(rows - 1, e.getY() / tile));
                    counts[r * cols + c]++;
                    added++;
                }
            }
        }
        return added;
    }
}
