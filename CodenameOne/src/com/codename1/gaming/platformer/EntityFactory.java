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

import java.util.Map;

/// Creates a game's own entity types from level JSON, for types `LevelData` does
/// not know. Pass one to `LevelData#createWorld(long, EntityFactory)`.
@com.codename1.impl.SharedWithBackend
public interface EntityFactory {
    /// Creates an entity, or declines.
    ///
    /// #### Parameters
    ///
    /// - `id`: the id to give it
    /// - `type`: the `type` field
    /// - `x`: the left edge of its cell, fixed point
    /// - `y`: the top edge of its cell, fixed point
    /// - `tileSize`: the tile size, fixed point
    /// - `spec`: the whole JSON object, for its other fields
    ///
    /// #### Returns
    ///
    /// the entity, or null if the type is not this factory's
    LevelEntity create(String id, String type, int x, int y, int tileSize, Map<String, Object> spec);
}
