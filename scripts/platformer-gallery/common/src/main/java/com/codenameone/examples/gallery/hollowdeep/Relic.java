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
package com.codenameone.examples.gallery.hollowdeep;

import com.codename1.gaming.platformer.Actor;
import com.codename1.gaming.platformer.JumpAbility;
import com.codename1.gaming.platformer.Pickup;
import com.codename1.gaming.platformer.PlatformWorld;
import com.codename1.gaming.platformer.WorldEvent;

/// A relic: picking it up gives the hero a new way to move, which is what
/// opens the next part of the map. `weapon` and `dash` switch on the
/// engine's own abilities; `doublejump` is not an ability at all but a
/// tuning of `JumpAbility` -- a game-defined entity, made by the level's
/// `EntityFactory` (see `Hollowdeep`), without changing the engine.
///
/// Every relic counts in counter `Hollowdeep.RELICS`, which the HUD shows
/// and the world's hash (and so a replay) includes.
public class Relic extends Pickup {
    /// A relic granting `name`, at a tile's top-left `x`, `y`.
    public Relic(String id, String name, int x, int y, int tileSize) {
        super(id, "powerup", x + tileSize / 8, y + tileSize / 8, tileSize * 3 / 4, 0, name);
    }

    @Override
    public void onTouch(PlatformWorld world, Actor c) {
        if (!world.isPlayer(c) || !isActive()) {
            return;
        }
        String name = getName();
        if ("doublejump".equals(name)) {
            JumpAbility j = c.getAbility(JumpAbility.class);
            if (j != null) {
                j.maxJumps = 2;
            }
        } else {
            world.enableAbility(c, name);
        }
        world.addCounter(Hollowdeep.RELICS, 1);
        world.emit(WorldEvent.PICKUP, x + w / 2, y + h / 2, getId(), "relic");
        deactivate();
    }
}
