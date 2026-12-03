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
package com.codenameone.examples.ledge;

import com.codename1.gaming.platformer.InputLog;
import com.codename1.gaming.platformer.LevelData;
import com.codename1.gaming.platformer.Replay;
import com.codenameone.examples.ledge.levels.LevelPack;
import com.codenameone.examples.ledge.levels.LevelSketch;
import com.codename1.gaming.platformer.Solver;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Every shipped level can be finished, by its own recorded run on any seed
/// and by the solver from nothing, and its sketch is still the level that
/// ships.
class LevelsTest {
    private static final long[] SEEDS = {1, 2, 77, 123456789};

    @Test
    void everyDemoFinishesOnEverySeed() {
        for (int i = 0; i < LevelPack.IDS.length; i++) {
            InputLog log = InputLog.decode(LevelPack.demo(i), 1 << 20);
            for (long seed : SEEDS) {
                Replay.Result r = Replay.run(LevelPack.load(i), seed, log);
                assertTrue(r.isComplete(), LevelPack.IDS[i] + " on seed " + seed);
            }
        }
    }

    @Test
    void theSolverFinishesEveryLevel() {
        for (int i = 0; i < LevelPack.IDS.length; i++) {
            LevelData level = LevelPack.load(i);
            InputLog log = new Solver(level, 7, 1).solve(40_000_000L);
            assertNotNull(log, LevelPack.IDS[i] + " found no route");
            assertTrue(Replay.run(level, 7, log).isComplete(), LevelPack.IDS[i]);
        }
    }

    @Test
    void sketchesCompileToTheShippedLevels() throws Exception {
        File src = new File(new File("..", "levels"), "src");
        for (int i = 0; i < LevelPack.IDS.length; i++) {
            String sketch = read(new File(src, LevelPack.IDS[i] + ".sketch"));
            InputLog log = InputLog.decode(LevelPack.demo(i), 1 << 20);
            Replay.Result mine = Replay.run(LevelData.parse(LevelSketch.compile(sketch)), 5, log);
            Replay.Result shipped = Replay.run(LevelPack.load(i), 5, log);
            assertEquals(shipped.getHash(), mine.getHash(), LevelPack.IDS[i]);
        }
    }

    /// Records the demo of a new or changed level: `-Dledge.record=2-4` (or a
    /// comma separated list) has the solver find a route through
    /// `levels/2-4.json` and writes it to `levels/demo/2-4.log`, after checking
    /// it finishes on every seed. `tools/pack-levels.py` then packs it. Does
    /// nothing unless asked.
    @Test
    void recordsADemoWhenAsked() throws Exception {
        String ids = System.getProperty("ledge.record", "");
        // No String.split: the compiled backend's class library has no regex.
        int from = 0;
        while (from <= ids.length()) {
            int comma = ids.indexOf(',', from);
            int end = comma < 0 ? ids.length() : comma;
            String id = ids.substring(from, end).trim();
            from = end + 1;
            if (id.isEmpty()) {
                continue;
            }
            if (!isLevelId(id)) {
                throw new IllegalArgumentException("A level id is letters, digits, - and _: " + id);
            }
            File levels = new File("..", "levels");
            LevelData level = LevelData.parse(read(new File(levels, id + ".json")));
            InputLog log = new Solver(level, 7, 1).solve(200_000_000L);
            assertNotNull(log, id + ": the solver found no route; make the level easier or check its exit");
            for (long seed : SEEDS) {
                assertTrue(Replay.run(level, seed, log).isComplete(), id + " finishes on seed " + seed);
            }
            OutputStream out = new FileOutputStream(new File(new File(levels, "demo"), id + ".log"));
            try {
                out.write(log.encode().getBytes("UTF-8"));
            } finally {
                out.close();
            }
        }
    }

    // Letters, digits, - and _, at most 16: no regex, which the compiled
    // backend's class library may not carry.
    private static boolean isLevelId(String id) {
        if (id.length() > 16) {
            return false;
        }
        for (int i = 0; i < id.length(); i++) {
            char c = id.charAt(i);
            boolean ok = (c >= '0' && c <= '9') || (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')
                    || c == '-' || c == '_';
            if (!ok) {
                return false;
            }
        }
        return true;
    }

    // Not java.nio.file: the compiled backend's class library has none.
    private static String read(File f) throws IOException {
        InputStream in = new FileInputStream(f);
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
            }
            return new String(out.toByteArray(), "UTF-8");
        } finally {
            in.close();
        }
    }
}
