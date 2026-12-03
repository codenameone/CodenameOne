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
package com.codenameone.developerguide.snippets;

import com.codename1.gaming.level.GameLevel;
import com.codename1.gaming.platformer.AIBrain;
import com.codename1.gaming.platformer.Ability;
import com.codename1.gaming.platformer.Actor;
import com.codename1.gaming.platformer.Fx;
import com.codename1.gaming.platformer.Input;
import com.codename1.gaming.platformer.InputLog;
import com.codename1.gaming.platformer.LevelData;
import com.codename1.gaming.platformer.PlatformWorld;
import com.codename1.gaming.platformer.Replay;
import com.codename1.gaming.platformer.Solver;
import com.codename1.gaming.platformer.TiledImport;
import com.codename1.gaming.platformer.view.GameLevelImport;
import com.codename1.gaming.platformer.view.InputMapper;
import com.codename1.gaming.platformer.view.PlatformView;
import com.codename1.gaming.platformer.view.ProceduralArt;
import com.codename1.gaming.platformer.view.SheetImport;
import com.codename1.io.Util;
import com.codename1.ui.Display;
import com.codename1.ui.Form;
import com.codename1.ui.Image;
import com.codename1.ui.layouts.BorderLayout;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;

/** Compiled source snippets for the platformer games guide chapter. */
public class PlatformerSnippets {

    public void firstLevel() {
        // tag::platformer-first-level[]
        String json = "{\"name\":\"First steps\",\"tileSize\":16,"
                + "\"tiles\":["
                + "\"#..............#\","
                + "\"#.........====.#\","
                + "\"#.....H........#\","
                + "\"#.....H..../####\","
                + "\"################\"],"
                + "\"spawn\":[1,3],\"goal\":[14,2,1,1],"
                + "\"abilities\":[\"move\",\"ladder\",\"jump\",\"dash\"]}";
        LevelData level = LevelData.parse(json);
        PlatformWorld world = level.createWorld(42L);

        Form form = new Form("First steps", new BorderLayout());
        PlatformView view = new PlatformView(world, new ProceduralArt(level.getTileSize()));
        view.setVisibleRows(12);
        form.add(BorderLayout.CENTER, view);
        form.show();
        view.start();
        // end::platformer-first-level[]
    }

    public void headlessTicks(LevelData level) {
        // tag::platformer-headless[]
        PlatformWorld world = level.createWorld(42L);
        for (int t = 0; t < 120; t++) {
            // Two seconds of holding right, with a jump on tick 30.
            int bits = Input.RIGHT;
            if (t == 30) {
                bits |= Input.JUMP;
            }
            world.step(bits);
        }
        int x = Fx.floor(world.getPlayer().getBody().x);
        long fingerprint = world.hash();
        // end::platformer-headless[]
        Display.getInstance().setProperty("x", x + ":" + fingerprint);
    }

    public void fixedPoint() {
        // tag::platformer-fx[]
        int speed = Fx.ratio(3, 2);        // 1.5 pixels a tick
        int pos = Fx.of(64);               // 64 pixels
        pos += Fx.mul(speed, Fx.of(10));   // ten ticks later: 79 pixels
        int pixels = Fx.floor(pos);
        // end::platformer-fx[]
        Display.getInstance().setProperty("pixels", "" + pixels);
    }

    // tag::platformer-custom-ability[]
    /** Holding UP while airborne halves gravity: a simple float. */
    public static class FloatAbility extends Ability {
        @Override
        public void process(Actor c, PlatformWorld world) {
            if (!c.getBody().isGrounded() && c.held(Input.UP) && c.getBody().vy > 0) {
                c.getBody().vy -= Fx.ratio(1, 8);
            }
        }
    }
    // end::platformer-custom-ability[]

    public void addAbility(PlatformWorld world) {
        // tag::platformer-add-ability[]
        world.getPlayer().addAbility(new FloatAbility());
        // end::platformer-add-ability[]
    }

    public void enemyBrain(PlatformWorld world) {
        // tag::platformer-brain[]
        Actor slime = new Actor("slime", Fx.of(64), Fx.of(16), Fx.of(12), Fx.of(10));
        AIBrain brain = new AIBrain();
        AIBrain.State patrol = brain.addState("patrol", new AIBrain.Patrol());
        AIBrain.State chase = brain.addState("chase", new AIBrain.Chase(true));
        patrol.addTransition(new AIBrain.TargetWithin(Fx.of(96), true), chase);
        chase.addTransition(new AIBrain.Not(new AIBrain.TargetWithin(Fx.of(160), false)), patrol);
        slime.setBrain(brain);
        world.addActor(slime);
        // end::platformer-brain[]
    }

    public String record(final PlatformView view) {
        // tag::platformer-record[]
        final InputLog log = new InputLog();
        view.setInputSource(new PlatformView.InputSource() {
            @Override
            public int[] next(PlatformWorld world, int local) {
                log.add(local);
                return new int[] {local};
            }
        });
        // ...when the level ends, upload this text with the score:
        String upload = log.encode();
        // end::platformer-record[]
        return upload;
    }

    public PlatformWorld fromGameLevel(GameLevel level, long seed) {
        // tag::platformer-game-level[]
        Map<String, Character> tiles = new HashMap<String, Character>();
        tiles.put("grass", Character.valueOf('#'));
        tiles.put("plank", Character.valueOf('='));
        Map<String, String> entities = new HashMap<String, String>();
        entities.put("start", "spawn");
        entities.put("coin", "coin");
        PlatformWorld world = GameLevelImport.toLevelData(level, tiles, entities).createWorld(seed);
        // end::platformer-game-level[]
        return world;
    }

    public boolean verify(String levelJson, long seed, String upload, int claimedTicks) {
        // tag::platformer-verify[]
        LevelData level = LevelData.parse(levelJson);
        InputLog log = InputLog.decode(upload, 60 * 60 * 15);
        Replay.Result r = Replay.run(level, seed, log);
        boolean genuine = r.isComplete() && r.getTicks() == claimedTicks;
        // end::platformer-verify[]
        return genuine;
    }

    public void ghost(PlatformView view, LevelData level, long seed, String bestRun) {
        // tag::platformer-ghost[]
        InputLog best = InputLog.decode(bestRun, 60 * 60 * 15);
        view.addGhost(level.createWorld(seed), best.toArray(), 110);
        // end::platformer-ghost[]
    }

    public InputLog solve(LevelData level) {
        // tag::platformer-solver[]
        Solver solver = new Solver(level, 42L, 7L);
        solver.setMaxTicks(60 * 120);
        InputLog run = solver.solve(2000000L);
        if (run == null) {
            int[] closest = solver.getClosest();
            Display.getInstance().setProperty("closest", closest[0] + "," + closest[1]);
        }
        // end::platformer-solver[]
        return run;
    }

    public void depthAndParallax(PlatformView view, Image hills, Image clouds) {
        // tag::platformer-view[]
        view.addBackground(clouds, 0.2f, 0);    // far: moves at a fifth of the camera
        view.addBackground(hills, 0.5f, 40);    // nearer: half speed
        view.getCamera().setDeadZone(48, 32);
        view.getCamera().setLookAhead(0.2);
        view.setDepth(true);                    // the same world, drawn in 2.5D
        view.setDepthLook(40f, 0.25f, 1.5f);
        // end::platformer-view[]
    }

    public void importArt() throws IOException {
        // tag::platformer-import[]
        Display d = Display.getInstance();
        Image sheetImage = Image.createImage(d.getResourceAsStream(null, "/hero.png"));
        String sheetJson = Util.readToString(d.getResourceAsStream(null, "/hero.json"));
        SheetImport hero = SheetImport.read(sheetImage, sheetJson);
        // A PlatformArt answers sheet(actor) with hero.getSheet()
        // and animator(actor) with hero.getAnimator().

        String tmj = Util.readToString(d.getResourceAsStream(null, "/map.tmj"));
        LevelData level = LevelData.parse(TiledImport.toLevelJson(tmj));
        // end::platformer-import[]
        d.setProperty("level", level.getName() + hero.getClips().size());
    }

    public void twoPlayers(PlatformView view) {
        // tag::platformer-mappers[]
        InputMapper p1 = InputMapper.forPlayer(0);
        InputMapper p2 = InputMapper.forPlayer(1);
        p1.setAlwaysRun(true);
        view.setPlayerMappers(p1, p2);
        view.setFrameAllPlayers(true);
        // end::platformer-mappers[]
    }
}
