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

/// SplitMix64, the simulation's only source of randomness.
///
/// Seeded from the level and the run, it yields the same sequence on every runtime,
/// so an enemy that picks a random patrol turn picks the same one in a replay.
@com.codename1.impl.SharedWithBackend
public final class Rng {
    private long state;

    /// Creates a generator.
    ///
    /// #### Parameters
    ///
    /// - `seed`: the seed
    public Rng(long seed) {
        this.state = seed;
    }

    /// The next 64 random bits.
    ///
    /// #### Returns
    ///
    /// a random `long`
    public long nextLong() {
        state += 0x9E3779B97F4A7C15L;
        long z = state;
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        return z ^ (z >>> 31);
    }

    /// A random whole number in `[0, bound)`.
    ///
    /// #### Parameters
    ///
    /// - `bound`: the exclusive upper bound, positive
    ///
    /// #### Returns
    ///
    /// a random whole number
    public int nextInt(int bound) {
        if (bound <= 0) {
            throw new IllegalArgumentException("bound must be positive");
        }
        return (int) ((nextLong() >>> 1) % bound);
    }

    /// The generator's state, folded into the world hash.
    ///
    /// #### Returns
    ///
    /// the internal state
    public long state() {
        return state;
    }
}
