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
package com.codename1.pos;

/// A weight read from a [Scale].
public final class Weight {
    private final long milligrams;
    private final boolean stable;

    /// Creates a reading.
    ///
    /// #### Parameters
    ///
    /// - `milligrams`: the net weight in milligrams
    /// - `stable`: true when the scale reported the reading as settled
    public Weight(long milligrams, boolean stable) {
        this.milligrams = milligrams;
        this.stable = stable;
    }

    /// The net weight in milligrams.
    ///
    /// #### Returns
    ///
    /// the weight
    public long getMilligrams() {
        return milligrams;
    }

    /// The net weight in grams, rounded down.
    ///
    /// #### Returns
    ///
    /// the weight
    public long getGrams() {
        return milligrams / 1000;
    }

    /// Whether the scale had settled. Price only a stable weight; legal for
    /// trade rules in most countries require it.
    ///
    /// #### Returns
    ///
    /// true when stable
    public boolean isStable() {
        return stable;
    }

    @Override
    public String toString() {
        return milligrams + " mg" + (stable ? "" : " (unstable)");
    }
}
