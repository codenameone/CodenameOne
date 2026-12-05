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
package com.codenameone.examples.gallery.cliffside;

import com.codename1.gaming.AnimatedModel;
import com.codename1.gaming.platformer.Actor;
import com.codename1.gaming.platformer.LevelData;
import com.codename1.gaming.platformer.MovementState;
import com.codename1.gaming.platformer.PlatformWorld;
import com.codename1.gaming.platformer.view.PlatformModels;
import com.codename1.gpu.GltfLoader;
import com.codename1.gpu.GltfScene;
import com.codename1.gpu.GraphicsDevice;
import com.codenameone.examples.gallery.Game;
import com.codenameone.examples.gallery.GameView;
import com.codenameone.examples.gallery.Res;
import java.io.ByteArrayInputStream;
import java.util.HashMap;
import java.util.Map;

/// A knight's climb along sea cliffs, in 2.5D: the level is a row of 3D
/// blocks seen in perspective and every character is a skinned glTF model.
///
/// What it shows of the engine: `PlatformView.setDepth` turning the same
/// tile level into 3D, `setDepthTextures` dressing the blocks with the
/// game's tile art, and `PlatformModels` replacing sprites with animated
/// models (the knight and two skeletons from KayKit, CC0) that cross-fade
/// between clips as the simulation's movement state changes. The physics
/// underneath is the 2D simulation every other game in the gallery runs.
public class Cliffside extends Game {
    private LevelData level;
    private final Map<String, GltfScene> scenes = new HashMap<String, GltfScene>();
    private final boolean flat;

    /// The game as it ships, in 2.5D.
    public Cliffside() {
        this(false);
    }

    /// With `flat`, the same game drawn as an ordinary 2D platformer, for the
    /// Workshop's side by side of the two.
    public Cliffside(boolean flat) {
        this.flat = flat;
    }

    @Override
    public String id() {
        return "cliffside";
    }

    @Override
    public String title() {
        return "Cliffside";
    }

    @Override
    public String tagline() {
        return "A knight, a key and a crumbling coast. The same engine, in 3D.";
    }

    @Override
    public String[] features() {
        return new String[] {"2.5D", "glTF models", "Perspective", "Springs + crumble"};
    }

    @Override
    public String prefix() {
        return "cs";
    }

    @Override
    public PlatformWorld createWorld(long seed) {
        if (level == null) {
            level = LevelData.parse(Res.text("/cs_level.json"));
        }
        return level.createWorld(seed);
    }

    @Override
    public double visibleRows() {
        return 10;
    }

    @Override
    public void configure(GameView view) {
        if (flat) {
            return;
        }
        view.setDepth(true);
        view.setDepthLook(40f, 0.32f, 1.6f);
        GameArtTiles t = new GameArtTiles(art());
        view.setDepthTextures(t.solid, t.ledge, t.hazard, t.ladder);
        view.setModels(new Models());
    }

    @Override
    public String hud(PlatformWorld w) {
        Actor p = w.getPlayer();
        int hp = p != null && p.getHealth() != null ? p.getHealth().getCurrent() : 0;
        return "HP " + hp + "/3   Coins " + w.getCoins() + (w.getKeys().isEmpty() ? "" : "   KEY");
    }

    @Override
    public String finishTitle(PlatformWorld w) {
        return w.isComplete() ? "Summit reached" : "Fallen";
    }

    @Override
    public String finishLine(PlatformWorld w) {
        return w.getCoins() + " coins in " + (w.getTick() / 60) + "s";
    }

    /// The models, for another view of the same characters.
    public PlatformModels models() {
        return new Models();
    }

    /// The four block faces depth mode textures, cut from this game's tiles.
    public void dressDepth(GameView view) {
        GameArtTiles t = new GameArtTiles(art());
        view.setDepthTextures(t.solid, t.ledge, t.hazard, t.ladder);
    }

    /// A packed model by name (`knight`, `skeleton_warrior`...), or null.
    public GltfScene scene(String name) {
        GltfScene s = scenes.get(name);
        if (s == null) {
            byte[] b = Res.bytes("/model_" + name + ".glb");
            if (b == null) {
                return null;
            }
            try {
                s = GltfLoader.loadScene(new ByteArrayInputStream(b));
            } catch (java.io.IOException e) {
                return null;
            }
            scenes.put(name, s);
        }
        return s;
    }

    /// The tile art of `cs_tiles.png`, cut to the four block faces depth mode
    /// textures.
    static final class GameArtTiles {
        final com.codename1.ui.Image solid;
        final com.codename1.ui.Image ledge;
        final com.codename1.ui.Image hazard;
        final com.codename1.ui.Image ladder;

        GameArtTiles(com.codenameone.examples.gallery.GameArt a) {
            solid = a.cell(1);
            ledge = a.cell(5);
            hazard = a.cell(6);
            ladder = a.cell(7);
        }
    }

    /// The knight for the hero, skeletons for the enemies.
    final class Models implements PlatformModels {
        @Override
        public AnimatedModel model(GraphicsDevice device, Actor actor) {
            String kind = actor.getKind();
            String name = "hero".equals(kind) ? "knight" : "warrior".equals(kind) ? "skeleton_warrior"
                    : "minion".equals(kind) ? "skeleton_minion" : null;
            GltfScene s = name == null ? null : scene(name);
            return s == null ? null : new AnimatedModel(device, s);
        }

        @Override
        public String clip(Actor a) {
            if (!a.isAlive()) {
                return "Death_A";
            }
            MovementState st = a.getState();
            if (st == MovementState.HURT) {
                return "Hit_A";
            }
            if (st == MovementState.JUMPING) {
                return "hero".equals(a.getKind()) ? "Jump_Start" : "Idle";
            }
            if (st == MovementState.FALLING) {
                return "hero".equals(a.getKind()) ? "Jump_Idle" : "Idle";
            }
            if (st == MovementState.RUNNING) {
                return "Running_A";
            }
            if (st == MovementState.WALKING) {
                return "Walking_A";
            }
            return "Idle";
        }

        @Override
        public float height(Actor a) {
            return "warrior".equals(a.getKind()) ? 1.9f : 1.6f;
        }
    }
}
