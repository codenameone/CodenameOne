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

package com.codename1.gaming.platformer;

/// Plays a recorded run against a level and reports what happened, which is how a
/// server verifies a score instead of trusting it.
///
/// ```java
/// Replay.Result r = Replay.run(LevelData.parse(levelJson), seed, InputLog.decode(upload, 60 * 60 * 15));
/// if (r.isComplete() && r.getTicks() == claimedTicks) {
///     // the time is real
/// }
/// ```
@com.codename1.impl.SharedWithBackend
public final class Replay {
    private Replay() {
    }

    /// The outcome of a replay.
    public static final class Result {
        private final boolean complete;
        private final int ticks;
        private final int deaths;
        private final long hash;

        Result(boolean complete, int ticks, int deaths, long hash) {
            this.complete = complete;
            this.ticks = ticks;
            this.deaths = deaths;
            this.hash = hash;
        }

        /// Whether the run reached the goal.
        ///
        /// #### Returns
        ///
        /// true if complete
        public boolean isComplete() {
            return complete;
        }

        /// The tick the goal was reached on, or the log's length if never.
        ///
        /// #### Returns
        ///
        /// the tick count
        public int getTicks() {
            return ticks;
        }

        /// Deaths during the run.
        ///
        /// #### Returns
        ///
        /// the death count
        public int getDeaths() {
            return deaths;
        }

        /// The world hash where the replay stopped.
        ///
        /// #### Returns
        ///
        /// the hash
        public long getHash() {
            return hash;
        }
    }

    /// Replays a log, stopping at the tick the goal is reached.
    ///
    /// #### Parameters
    ///
    /// - `level`: the level
    /// - `seed`: the seed the run used
    /// - `log`: the recorded input
    ///
    /// #### Returns
    ///
    /// the outcome
    public static Result run(LevelData level, long seed, InputLog log) {
        PlatformWorld w = level.createWorld(seed);
        int[] in = log.toArray();
        for (int i = 0; i < in.length && !w.isComplete(); i++) {
            w.step(in[i]);
        }
        return new Result(w.isComplete(), w.getTick(), w.getDeaths(), w.hash());
    }
}
