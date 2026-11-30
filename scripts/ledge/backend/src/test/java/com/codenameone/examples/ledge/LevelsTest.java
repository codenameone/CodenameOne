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
import com.codenameone.examples.ledge.levels.Solver;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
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
        Path src = Paths.get("..", "levels", "src");
        for (int i = 0; i < LevelPack.IDS.length; i++) {
            String sketch = new String(Files.readAllBytes(src.resolve(LevelPack.IDS[i] + ".sketch")),
                    StandardCharsets.UTF_8);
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
        for (String id : ids.split(",")) {
            id = id.trim();
            if (id.isEmpty()) {
                continue;
            }
            if (!id.matches("[0-9A-Za-z_-]{1,16}")) {
                throw new IllegalArgumentException("A level id is letters, digits, - and _: " + id);
            }
            Path levels = Paths.get("..", "levels");
            LevelData level = LevelData.parse(new String(Files.readAllBytes(levels.resolve(id + ".json")),
                    StandardCharsets.UTF_8));
            InputLog log = new Solver(level, 7, 1).solve(200_000_000L);
            assertNotNull(log, id + ": the solver found no route; make the level easier or check its exit");
            for (long seed : SEEDS) {
                assertTrue(Replay.run(level, seed, log).isComplete(), id + " finishes on seed " + seed);
            }
            Files.write(levels.resolve("demo").resolve(id + ".log"), log.encode().getBytes(StandardCharsets.UTF_8));
        }
    }
}
