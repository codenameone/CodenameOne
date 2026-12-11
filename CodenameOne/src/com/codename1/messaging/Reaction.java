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
package com.codename1.messaging;

/// One emoji reaction on a [ChatEntry], with how many people chose it.
public final class Reaction {
    private final String emoji;
    private final int count;
    private final boolean mine;

    /// Creates a reaction.
    ///
    /// #### Parameters
    ///
    /// - `emoji`: the emoji, or a service's name for a custom one
    ///
    /// - `count`: how many participants reacted with it
    ///
    /// - `mine`: whether the signed-in user is one of them
    public Reaction(String emoji, int count, boolean mine) {
        this.emoji = emoji;
        this.count = count;
        this.mine = mine;
    }

    /// The emoji.
    ///
    /// #### Returns
    ///
    /// the emoji text
    public String getEmoji() {
        return emoji;
    }

    /// How many participants reacted with this emoji.
    ///
    /// #### Returns
    ///
    /// the count
    public int getCount() {
        return count;
    }

    /// Whether the signed-in user reacted with this emoji.
    ///
    /// #### Returns
    ///
    /// true if it is the user's own reaction
    public boolean isMine() {
        return mine;
    }
}
