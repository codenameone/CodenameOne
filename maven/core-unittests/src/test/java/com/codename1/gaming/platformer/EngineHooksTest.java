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

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/// The hooks a game other than the stock platformer is built on: its own
/// rules, counters, several players, crates, hitscan weapons.
class EngineHooksTest {
    private static final String ROW = "..............................";
    private static final String FLOOR = "##############################";

    private static PlatformWorld flat(String extra) {
        StringBuilder sb = new StringBuilder("{\"tileSize\":16,\"tiles\":[");
        for (int i = 0; i < 4; i++) {
            LevelJson.quote(sb, ROW);
            sb.append(',');
        }
        LevelJson.quote(sb, FLOOR);
        sb.append("],\"spawn\":[1,3]").append(extra).append('}');
        return LevelData.parse(sb.toString()).createWorld(1);
    }

    private static void run(PlatformWorld w, int ticks, int input) {
        for (int i = 0; i < ticks; i++) {
            w.step(input);
        }
    }

    @Test
    void rulesDecideTheWinAndKeepCounters() {
        PlatformWorld w = flat("");
        final int[] started = {0};
        w.setRules(new GameRules() {
            @Override
            public void onStart(PlatformWorld world) {
                started[0]++;
            }

            @Override
            public void onStep(PlatformWorld world) {
                Body b = world.getPlayer().getBody();
                world.setCounter(0, Fx.floor(b.x) / 16);
                if (world.getCounter(0) >= 10) {
                    world.complete(world.getPlayer());
                }
            }
        });
        run(w, 300, Input.RIGHT);
        assertEquals(1, started[0]);
        assertTrue(w.isComplete());
        assertSame(w.getPlayer(), w.getWinner());
        assertEquals(10, w.getCounter(0));
    }

    @Test
    void countersArePartOfTheHash() {
        PlatformWorld a = flat("");
        PlatformWorld b = flat("");
        run(a, 5, 0);
        run(b, 5, 0);
        assertEquals(a.hash(), b.hash());
        b.setCounter(3, 7);
        assertNotEquals(a.hash(), b.hash());
    }

    @Test
    void rulesCanEndTheGameOnTheFirstDeath() {
        PlatformWorld w = flat(",\"entities\":[{\"type\":\"enemy\",\"at\":[6,3],\"brain\":\"walker\",\"stompable\":false}]");
        w.setRules(new GameRules() {
            @Override
            public boolean onDeath(PlatformWorld world, Actor actor) {
                if (world.isPlayer(actor)) {
                    actor.kill();
                    world.endGame();
                    return true;
                }
                return false;
            }
        });
        run(w, 400, Input.RIGHT);
        assertTrue(w.isGameOver());
        assertFalse(w.getPlayer().isAlive());
    }

    @Test
    void twoPlayersBothTakeInputAndEitherCanFinish() {
        PlatformWorld w = flat(",\"players\":2,\"goal\":[20,3]");
        assertEquals(2, w.getPlayerCount());
        List<Actor> actors = w.getActors();
        assertEquals("hero2", actors.get(1).getKind());
        w.setRules(new GameRules() {
            @Override
            public boolean reachesGoal(PlatformWorld world, Actor actor) {
                return world.isPlayer(actor);
            }
        });
        int startA = actors.get(0).getBody().x;
        for (int i = 0; i < 400 && !w.isComplete(); i++) {
            w.step(new int[] {0, Input.RIGHT});
        }
        assertEquals(startA, actors.get(0).getBody().x, "player one held still");
        assertTrue(w.isComplete());
        assertSame(actors.get(1), w.getWinner());
    }

    @Test
    void aCrateIsPushedOneTileAndPressesAPlate() {
        PlatformWorld w = flat(",\"entities\":[{\"type\":\"crate\",\"at\":[4,3]},"
                + "{\"type\":\"plate\",\"at\":[5,3],\"channel\":2}]");
        PushBlock crate = null;
        for (LevelEntity e : w.getEntities()) {
            if (e instanceof PushBlock) {
                crate = (PushBlock) e;
            }
        }
        assertNotNull(crate);
        assertEquals(Tile.SOLID, w.getGrid().get(4, 3));
        int ticks = 0;
        boolean pushing = false;
        while (Fx.floor(crate.x) < 5 * 16 && ticks < 200) {
            w.step(Input.RIGHT);
            pushing |= w.getPlayer().getState() == MovementState.PUSHING;
            ticks++;
        }
        assertTrue(pushing, "leaning on the crate reads as pushing, so a push animation plays");
        assertTrue(ticks > 8, "a brush does not push");
        run(w, 20, 0);
        assertEquals(5 * 16, Fx.floor(crate.x));
        assertEquals(Tile.EMPTY, w.getGrid().get(4, 3));
        assertEquals(Tile.SOLID, w.getGrid().get(5, 3));
        run(w, 2, 0);
        assertTrue(w.isChannelOn(2));
    }

    @Test
    void aFallingHeroGripsALedgeHangsAndClimbsUp() {
        String level = "{\"tileSize\":16,\"tiles\":[\"..........\",\"..........\",\"......####\","
                + "\"......####\",\"......####\",\"......####\",\"......####\",\"......####\",\"......####\",\"##########\"],\"spawn\":[5,1],"
                + "\"abilities\":[\"move\",\"grip\",\"jump\"]}";
        PlatformWorld w = LevelData.parse(level).createWorld(1);
        Actor hero = w.getPlayer();
        run(w, 40, Input.RIGHT);
        assertEquals(MovementState.GRIPPING, hero.getState());
        int y = hero.getBody().y;
        assertEquals(2 * 16, Fx.floor(y), "hangs with its head at the corner");
        run(w, 60, Input.RIGHT);
        assertEquals(y, hero.getBody().y, "hanging does not slip");
        run(w, 1, Input.UP);
        run(w, 4, 0);
        assertTrue(hero.getBody().isGrounded());
        assertTrue(Fx.floor(hero.getBody().x) >= 6 * 16, "stands on the ledge");
        assertEquals(2 * 16, Fx.floor(hero.getBody().y + hero.getBody().h));
    }

    @Test
    void lettingGoOfALedgeFallsAndDoesNotRegrabAtOnce() {
        String level = "{\"tileSize\":16,\"tiles\":[\"..........\",\"..........\",\"......####\","
                + "\"......####\",\"......####\",\"......####\",\"......####\",\"......####\",\"......####\",\"##########\"],\"spawn\":[5,1],"
                + "\"abilities\":[\"move\",\"grip\",\"jump\"]}";
        PlatformWorld w = LevelData.parse(level).createWorld(1);
        Actor hero = w.getPlayer();
        run(w, 40, Input.RIGHT);
        assertEquals(MovementState.GRIPPING, hero.getState());
        run(w, 1, Input.DOWN | Input.RIGHT);
        run(w, 6, Input.RIGHT);
        assertTrue(hero.getState() != MovementState.GRIPPING);
        assertTrue(Fx.floor(hero.getBody().y) > 2 * 16);
    }

    @Test
    void platesOnOneChannelHoldItTogether() {
        // Two players each on a plate of channel 1: the first to step off must
        // not close the gate while the other still stands on its plate.
        PlatformWorld w = flat(",\"players\":2,\"entities\":[{\"type\":\"plate\",\"at\":[1,3],\"channel\":1},"
                + "{\"type\":\"plate\",\"at\":[3,3],\"channel\":1}]");
        for (int i = 0; i < 40; i++) {
            w.step(new int[] {0, i < 14 ? Input.RIGHT : 0});
        }
        assertTrue(w.isChannelOn(1), "both plates held");
        for (int i = 0; i < 60; i++) {
            w.step(new int[] {Input.LEFT, 0});
        }
        assertTrue(w.isChannelOn(1), "the second plate keeps the channel on");
        for (int i = 0; i < 60; i++) {
            w.step(new int[] {0, Input.RIGHT});
        }
        assertFalse(w.isChannelOn(1), "off once nobody stands on either");
    }

    @Test
    void aCrateFallsWhenUnsupported() {
        StringBuilder sb = new StringBuilder("{\"tileSize\":16,\"tiles\":[");
        String[] rows = {"..........", "..........", "....#.....", "..........", "##########"};
        for (int i = 0; i < rows.length; i++) {
            if (i > 0) {
                sb.append(',');
            }
            LevelJson.quote(sb, rows[i]);
        }
        sb.append("],\"spawn\":[1,3],\"entities\":[{\"type\":\"crate\",\"at\":[4,1]}]}");
        PlatformWorld w = LevelData.parse(sb.toString()).createWorld(1);
        w.getGrid().set(4, 2, Tile.EMPTY);
        run(w, 60, 0);
        assertEquals(Tile.SOLID, w.getGrid().get(4, 3));
        assertEquals(Tile.EMPTY, w.getGrid().get(4, 1));
    }

    @Test
    void aHitscanShotHitsTheFirstEnemyInstantly() {
        PlatformWorld w = flat(",\"abilities\":[\"move\",\"weapon\"],\"entities\":[{\"type\":\"enemy\",\"at\":[12,3],"
                + "\"brain\":\"turret\",\"hp\":1,\"stompable\":false}]");
        WeaponAbility gun = w.getPlayer().getAbility(WeaponAbility.class);
        assertNotNull(gun);
        gun.hitscan = true;
        gun.range = Fx.of(400);
        run(w, 10, 0);
        Actor enemy = w.getActors().get(1);
        assertTrue(enemy.isAlive());
        w.step(Input.FIRE);
        assertFalse(enemy.isAlive(), "the shot lands in the tick it is fired");
    }

    @Test
    void aWallStopsAHitscanShot() {
        PlatformWorld w = flat(",\"abilities\":[\"move\",\"weapon\"],\"entities\":[{\"type\":\"enemy\",\"at\":[12,3],"
                + "\"brain\":\"turret\",\"hp\":1,\"stompable\":false}]");
        w.getGrid().set(8, 3, Tile.SOLID);
        WeaponAbility gun = w.getPlayer().getAbility(WeaponAbility.class);
        gun.hitscan = true;
        run(w, 10, 0);
        w.step(Input.FIRE);
        assertTrue(w.getActors().get(1).isAlive());
    }

    @Test
    void enemiesChaseTheNearestPlayer() {
        PlatformWorld w = flat(",\"players\":2");
        Actor far = w.getActors().get(0);
        Actor near = w.getActors().get(1);
        near.getBody().x = Fx.of(200);
        Actor probe = new Actor("probe", Fx.of(220), Fx.of(48), Fx.of(12), Fx.of(16));
        assertSame(near, w.nearestPlayer(probe));
        near.kill();
        assertSame(far, w.nearestPlayer(probe));
    }
}
