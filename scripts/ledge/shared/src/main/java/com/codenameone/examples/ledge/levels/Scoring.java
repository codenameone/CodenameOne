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
import com.codename1.gaming.platformer.Replay;

/// How a run is judged, shared so the app shows exactly what the server will
/// record.
///
/// The server never takes a score from the client. It replays the run's input
/// against the level with `Replay` and scores what happened; the client runs
/// the same code to show the result screen before the server answers.
public final class Scoring {
    /// Simulation ticks per second.
    public static final int TICKS_PER_SECOND = 60;
    /// The longest run that is replayed: ten minutes.
    public static final int MAX_TICKS = 10 * 60 * TICKS_PER_SECOND;
    /// The longest encoded input accepted, in characters. A real ten-minute run
    /// encodes to a few kilobytes; this bounds what a hostile client can make the
    /// server parse.
    public static final int MAX_LOG_CHARS = 64 * 1024;
    /// Points for reaching the goal.
    public static final int FINISH_POINTS = 1000;
    /// Points per second under par.
    public static final int PAR_POINTS_PER_SECOND = 50;
    /// Points lost per death.
    public static final int DEATH_PENALTY = 100;

    private Scoring() {
    }

    /// Replays a run.
    ///
    /// #### Parameters
    ///
    /// - `index`: the level index in `LevelPack`
    /// - `seed`: the run's seed
    /// - `encodedLog`: the input in `InputLog` encoding
    ///
    /// #### Returns
    ///
    /// the outcome, or null if the log is malformed or too long
    public static Replay.Result replay(int index, long seed, String encodedLog) {
        if (index < 0 || index >= LevelPack.IDS.length || encodedLog == null
                || encodedLog.length() > MAX_LOG_CHARS) {
            return null;
        }
        InputLog log;
        try {
            log = InputLog.decode(encodedLog, MAX_TICKS);
        } catch (IllegalArgumentException e) {
            return null;
        }
        return Replay.run(LevelPack.load(index), seed, log);
    }

    /// The score of a finished run: what was collected, a finishing bonus and a
    /// bonus for every second under par, less a penalty per death.
    ///
    /// #### Parameters
    ///
    /// - `index`: the level index
    /// - `r`: the replayed outcome
    ///
    /// #### Returns
    ///
    /// the points, 0 for a run that did not finish
    public static long points(int index, Replay.Result r) {
        if (r == null || !r.isComplete()) {
            return 0;
        }
        long par = (long) LevelPack.PAR[index] * TICKS_PER_SECOND;
        long under = Math.max(0, par - r.getTicks());
        long p = r.getScore() + FINISH_POINTS + under * PAR_POINTS_PER_SECOND / TICKS_PER_SECOND
                - (long) r.getDeaths() * DEATH_PENALTY;
        return Math.max(1, p);
    }

    /// Stars for a finished run: one for finishing, one for beating par, one for
    /// every hidden gem (or, in a level without one, for finishing without dying).
    ///
    /// #### Parameters
    ///
    /// - `index`: the level index
    /// - `r`: the replayed outcome
    ///
    /// #### Returns
    ///
    /// 0 to 3
    public static int stars(int index, Replay.Result r) {
        if (r == null || !r.isComplete()) {
            return 0;
        }
        int s = 1;
        if (r.getTicks() <= LevelPack.PAR[index] * TICKS_PER_SECOND) {
            s++;
        }
        int gems = LevelPack.GEMS[index];
        if (gems > 0 ? r.getSecrets() >= gems : r.getDeaths() == 0) {
            s++;
        }
        return s;
    }

    /// The level a day's challenge is played on.
    ///
    /// #### Parameters
    ///
    /// - `day`: days since the epoch
    ///
    /// #### Returns
    ///
    /// a level index
    public static int dailyLevel(long day) {
        long n = LevelPack.IDS.length;
        return (int) (((day % n) + n) % n);
    }

    /// Formats ticks as `m:ss.cc`.
    ///
    /// #### Parameters
    ///
    /// - `ticks`: simulation ticks
    ///
    /// #### Returns
    ///
    /// the time
    public static String time(int ticks) {
        int cs = ticks * 100 / TICKS_PER_SECOND;
        int m = cs / 6000;
        int s = (cs / 100) % 60;
        int c = cs % 100;
        return m + ":" + (s < 10 ? "0" : "") + s + "." + (c < 10 ? "0" : "") + c;
    }
}
