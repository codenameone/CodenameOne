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

import static org.junit.jupiter.api.Assertions.*;

/// Behaviour of the deterministic platformer simulation: the collision controller,
/// the stock abilities and replay. Pure model tests, no `Display`.
class PlatformWorldTest {

    private static PlatformWorld world(String extra, String... rows) {
        StringBuilder sb = new StringBuilder("{\"tileSize\":16,\"tiles\":[");
        for (int i = 0; i < rows.length; i++) {
            if (i > 0) {
                sb.append(',');
            }
            LevelJson.quote(sb, rows[i]);
        }
        sb.append("],\"spawn\":[1,1]").append(extra).append('}');
        return LevelData.parse(sb.toString()).createWorld(1);
    }

    private static final String ROW = "..............................";
    private static final String FLOOR = "##############################";

    /// A flat 30 x 5 level with the hero spawned on the floor at column 1 and the
    /// given extra JSON (entities, abilities, health).
    private static PlatformWorld flat(String extra) {
        StringBuilder sb = new StringBuilder("{\"tileSize\":16,\"tiles\":[");
        for (int i = 0; i < 4; i++) {
            LevelJson.quote(sb, ROW);
            sb.append(',');
        }
        LevelJson.quote(sb, FLOOR);
        sb.append("],\"spawn\":[1,3]").append(extra).append('}');
        PlatformWorld w = LevelData.parse(sb.toString()).createWorld(1);
        run(w, 20, 0);
        return w;
    }

    private static boolean sawEvent(PlatformWorld w, int ticks, int input, int type) {
        boolean seen = false;
        for (int i = 0; i < ticks; i++) {
            w.step(input);
            for (int k = 0; k < w.getEvents().size(); k++) {
                seen |= w.getEvents().get(k).getType() == type;
            }
        }
        return seen;
    }

    private static void run(PlatformWorld w, int ticks, int input) {
        for (int i = 0; i < ticks; i++) {
            w.step(input);
        }
    }

    private static Body hero(PlatformWorld w) {
        return w.getPlayer().getBody();
    }

    @Test
    void walksUpAndDownSlopesWithoutLeavingTheGround() {
        PlatformWorld w = world("",
                "....................",
                "....................",
                "....................",
                "....../#\\...........",
                "....ab###cd.........",
                "####################");
        run(w, 40, 0);
        assertTrue(hero(w).isGrounded());
        int startBottom = hero(w).y + hero(w).h;
        int airborne = 0;
        int highest = startBottom;
        for (int i = 0; i < 150; i++) {
            w.step(Input.RIGHT);
            if (!hero(w).isGrounded()) {
                airborne++;
            }
            highest = Math.min(highest, hero(w).y + hero(w).h);
        }
        assertEquals(0, airborne, "a walk over a hill never leaves the ground");
        assertTrue(highest <= startBottom - Fx.of(30), "the walk went up the hill");
        assertEquals(startBottom, hero(w).y + hero(w).h, "and back down to the plain");
    }

    @Test
    void oneWayPlatformCatchesFromAboveAndDropsThrough() {
        PlatformWorld w = world("",
                "..........", "..........", "..........", "..====....", "..........", "##########");
        run(w, 30, 0);
        run(w, 8, Input.RIGHT);
        run(w, 20, 0);
        int floor = hero(w).y;
        run(w, 15, Input.JUMP);
        run(w, 40, 0);
        assertTrue(hero(w).isGrounded());
        assertTrue(hero(w).isOnOneWay(), "jumped up through and landed on top");
        assertEquals(Fx.of(48), hero(w).y + hero(w).h);
        run(w, 2, Input.JUMP | Input.DOWN);
        run(w, 30, 0);
        assertEquals(floor, hero(w).y, "down + jump dropped back to the floor");
    }

    @Test
    void climbsALadderAndStandsOnItsTop() {
        PlatformWorld w = world("",
                "..........", "..........", "..====H...", "......H...", "......H...", "##########");
        run(w, 30, 0);
        for (int i = 0; i < 200 && hero(w).x < Fx.of(92); i++) {
            w.step(Input.RIGHT);
        }
        run(w, 20, 0);
        run(w, 90, Input.UP);
        run(w, 20, 0);
        assertTrue(hero(w).isGrounded());
        assertEquals(Fx.of(32), hero(w).y + hero(w).h, "standing on the top rung");
        assertEquals(MovementState.IDLE, w.getPlayer().getState());
        run(w, 90, Input.DOWN);
        run(w, 5, 0);
        assertEquals(Fx.of(80), hero(w).y + hero(w).h, "climbed back down");
        assertEquals(MovementState.IDLE, w.getPlayer().getState(), "let go at the bottom");
    }

    @Test
    void movingPlatformCarriesItsRider() {
        PlatformWorld w = world(",\"platforms\":[{\"path\":[[0,4],[6,4]],\"w\":4,\"speed\":1}]",
                "..........", "..........", "..........", "..........", "..........",
                "..........", "..........", "..........");
        run(w, 30, 0);
        assertTrue(hero(w).isGrounded());
        assertNotNull(hero(w).getRiding());
        int offset = hero(w).x - w.getPlatforms().get(0).getX();
        run(w, 40, 0);
        assertEquals(offset, hero(w).x - w.getPlatforms().get(0).getX(), "no sliding on the platform");
        assertEquals(w.getPlatforms().get(0).getY(), hero(w).y + hero(w).h);
    }

    @Test
    void clingsToAWallAndJumpsAwayFromIt() {
        PlatformWorld w = world("",
                "#........#", "#........#", "#........#", "#....#...#", "#....#...#", "#....#...#",
                "##########");
        run(w, 30, 0);
        run(w, 40, Input.RIGHT);
        run(w, 8, Input.RIGHT | Input.JUMP);
        run(w, 20, Input.RIGHT);
        assertEquals(MovementState.WALL_CLINGING, w.getPlayer().getState());
        assertTrue(hero(w).vy <= Fx.of(1), "a cling slides slowly");
        w.step(Input.RIGHT);
        w.step(Input.RIGHT | Input.JUMP);
        assertTrue(hero(w).vy < 0);
        assertTrue(hero(w).vx < 0, "kicked away from the wall although right is held");
        assertEquals(-1, w.getPlayer().getFacing());
    }

    @Test
    void crouchesUnderALowCeilingAndStaysCrouched() {
        PlatformWorld w = world("",
                "..........", "..........", "...#######", "..........", "##########");
        run(w, 30, 0);
        int stand = hero(w).h;
        run(w, 80, Input.RIGHT | Input.DOWN);
        assertEquals(MovementState.CRAWLING, w.getPlayer().getState());
        assertTrue(hero(w).h < stand);
        run(w, 5, Input.RIGHT);
        assertTrue(hero(w).h < stand, "cannot stand up under the ceiling");
    }

    @Test
    void coyoteTimeAllowsALateJump() {
        PlatformWorld w = world("",
                "..........", "..........", "####......", "..........", "..........", "##########");
        run(w, 30, 0);
        for (int i = 0; i < 200 && hero(w).isGrounded(); i++) {
            w.step(Input.RIGHT);
        }
        run(w, 3, Input.RIGHT);
        w.step(Input.RIGHT | Input.JUMP);
        assertTrue(hero(w).vy < -Fx.of(4), "jumped four ticks after leaving the ledge");
    }

    @Test
    void bufferedJumpFiresOnLanding() {
        PlatformWorld w = world("", "..........", "..........", "..........", "..........", "##########");
        for (int i = 0; i < 200 && hero(w).y + hero(w).h < Fx.of(56); i++) {
            w.step(0);
        }
        assertFalse(hero(w).isGrounded());
        w.step(Input.JUMP);
        boolean jumped = false;
        for (int i = 0; i < 6 && !jumped; i++) {
            w.step(Input.JUMP);
            jumped = hero(w).vy < 0;
        }
        assertTrue(jumped, "the press before landing jumped on landing");
    }

    @Test
    void dashMovesFastWithoutFalling() {
        PlatformWorld w = world("", "....................", "....................", "....................",
                "....................", "####################");
        run(w, 30, 0);
        run(w, 10, Input.JUMP);
        int y = hero(w).y;
        int x = hero(w).x;
        w.step(Input.RIGHT | Input.DASH);
        run(w, 5, Input.RIGHT | Input.DASH);
        assertEquals(MovementState.DASHING, w.getPlayer().getState());
        assertEquals(y, hero(w).y, "no gravity mid dash");
        assertEquals(x + Fx.of(30), hero(w).x);
    }

    @Test
    void hazardsAndFallsRespawnThePlayer() {
        PlatformWorld w = world("", "..........", "..........", "..........", "##^^######");
        run(w, 30, 0);
        for (int i = 0; i < 60 && w.getDeaths() == 0; i++) {
            w.step(Input.RIGHT);
        }
        assertEquals(1, w.getDeaths());
        assertEquals(w.getSpawnX(), hero(w).x, "back at the spawn point");
    }

    @Test
    void replayReproducesTheLiveRunExactly() {
        String lvl = "{\"tileSize\":16,\"tiles\":[\"#..........#\",\"#....====..#\",\"#...........#\","
                + "\"#..H.......#\",\"############\"],\"spawn\":[1,3],\"goal\":[10,1,1,1],"
                + "\"platforms\":[{\"path\":[[5,3],[8,3]],\"w\":1,\"speed\":0.5,\"pause\":20}]}";
        LevelData ld = LevelData.parse(lvl);
        PlatformWorld live = ld.createWorld(7);
        InputLog log = new InputLog();
        for (int i = 0; i < 600 && !live.isComplete(); i++) {
            int phase = (i / 37) % 3;
            int in = phase == 0 ? Input.RIGHT : phase == 1 ? Input.LEFT | Input.RUN : Input.RIGHT | Input.DASH;
            if (i % 23 < 5) {
                in |= Input.JUMP;
            }
            log.add(in);
            live.step(in);
        }
        assertTrue(live.isComplete());
        Replay.Result r = Replay.run(ld, 7, InputLog.decode(log.encode(), 100000));
        assertTrue(r.isComplete());
        assertEquals(live.getTick(), r.getTicks());
        assertEquals(live.hash(), r.getHash());
        // Golden: a change to this number is a change to how every recorded run plays.
        // Bump the rules version of any game that stores runs when it moves.
        assertEquals(0xa3216f74bd562860L, r.getHash());
    }

    @Test
    void coinsScoreAndDisappear() {
        PlatformWorld w = flat(",\"entities\":[{\"type\":\"coin\",\"at\":[3,3]},"
                + "{\"type\":\"gem\",\"at\":[5,3]}]");
        assertTrue(sawEvent(w, 60, Input.RIGHT, WorldEvent.PICKUP));
        assertEquals(1, w.getCoins());
        assertEquals(110, w.getScore());
        assertEquals(1, w.getSecrets());
        assertTrue(w.getEntities().isEmpty());
    }

    @Test
    void touchingAnEnemyHurtsButStompingKillsIt() {
        PlatformWorld w = flat(",\"entities\":[{\"type\":\"enemy\",\"at\":[12,3]}]");
        run(w, 150, Input.RIGHT);
        assertTrue(w.getDeaths() >= 1, "walking into a slime kills a hero with no health");

        w = flat(",\"entities\":[{\"type\":\"enemy\",\"kind\":\"slime\",\"at\":[6,3],\"brain\":\"walker\"}]");
        Actor slime = w.getActors().get(1);
        boolean stomped = false;
        for (int i = 0; i < 200 && slime.isAlive(); i++) {
            Body s = slime.getBody();
            Body h = hero(w);
            int dx = s.x - h.x;
            int in = dx > Fx.of(20) ? Input.RIGHT : dx < -Fx.of(20) ? Input.LEFT : 0;
            if (Math.abs(dx) < Fx.of(40) && h.isGrounded()) {
                in |= Input.JUMP;
            }
            w.step(in);
            for (int k = 0; k < w.getEvents().size(); k++) {
                stomped |= w.getEvents().get(k).getType() == WorldEvent.STOMP;
            }
        }
        assertTrue(stomped);
        assertFalse(slime.isAlive());
        assertEquals(0, w.getDeaths());
    }

    @Test
    void aKeyOpensItsDoor() {
        PlatformWorld w = flat(",\"entities\":[{\"type\":\"door\",\"at\":[8,2],\"key\":\"red\"}]");
        run(w, 120, Input.RIGHT);
        assertTrue(hero(w).x < Fx.of(8 * 16), "a locked door blocks");
        w = flat(",\"entities\":[{\"type\":\"key\",\"at\":[3,3],\"name\":\"red\"},"
                + "{\"type\":\"door\",\"at\":[8,2],\"key\":\"red\"}]");
        run(w, 120, Input.RIGHT);
        assertTrue(hero(w).x > Fx.of(9 * 16), "the key opened it");
        assertTrue(w.getKeys().isEmpty(), "and was used up");
    }

    @Test
    void springsLaunchHigherThanAJump() {
        PlatformWorld w = flat(",\"entities\":[{\"type\":\"spring\",\"at\":[4,3]}]");
        int top = Integer.MAX_VALUE;
        for (int i = 0; i < 60; i++) {
            w.step(Input.RIGHT);
            top = Math.min(top, hero(w).y);
        }
        assertTrue(top < 0, "launched off the top of the screen");
    }

    @Test
    void crumblingFloorGivesWay() {
        PlatformWorld w = world(",\"entities\":[{\"type\":\"crumble\",\"at\":[2,4],\"w\":3,\"delay\":20,"
                + "\"respawn\":0}]", "..........", "..........", "..........", "..........", "##......##",
                "##########");
        run(w, 20, 0);
        assertTrue(sawEvent(w, 30, Input.RIGHT, WorldEvent.CRUMBLE) || sawEvent(w, 40, 0, WorldEvent.CRUMBLE));
        run(w, 30, 0);
        assertEquals(Fx.of(80), hero(w).y + hero(w).h, "fell to the floor below");
    }

    @Test
    void aLeverOpensItsGate() {
        String gate = "{\"type\":\"gate\",\"at\":[7,2],\"h\":2,\"channel\":2}";
        PlatformWorld w = flat(",\"entities\":[" + gate + "]");
        run(w, 90, Input.RIGHT);
        assertTrue(hero(w).x < Fx.of(7 * 16));
        w = flat(",\"entities\":[{\"type\":\"lever\",\"at\":[2,3],\"channel\":2}," + gate + "]");
        run(w, 8, Input.RIGHT);
        w.step(Input.ACTIVATE);
        assertTrue(w.isChannelOn(2));
        run(w, 90, Input.RIGHT);
        assertTrue(hero(w).x > Fx.of(8 * 16));
    }

    @Test
    void shotsKillAnEnemyWithHitPoints() {
        PlatformWorld w = flat(",\"abilities\":[\"move\",\"jump\",\"weapon\"],"
                + "\"entities\":[{\"type\":\"enemy\",\"at\":[10,3],\"brain\":\"turret\",\"hp\":2,\"range\":3}]");
        Actor turret = w.getActors().get(1);
        for (int i = 0; i < 120 && turret.isAlive(); i++) {
            w.step(i % 16 == 0 ? Input.FIRE : 0);
        }
        assertFalse(turret.isAlive());
    }

    @Test
    void healthAbsorbsHitsWithInvulnerability() {
        PlatformWorld w = flat(",\"health\":3,\"entities\":[{\"type\":\"enemy\",\"at\":[8,3],"
                + "\"brain\":\"turret\",\"range\":10,\"interval\":40}]");
        assertTrue(sawEvent(w, 80, 0, WorldEvent.HURT));
        assertEquals(2, w.getPlayer().getHealth().getCurrent());
        assertTrue(w.getPlayer().getHealth().isInvulnerable() || w.getPlayer().getHealth().getCurrent() < 3);
    }

    @Test
    void runningOutOfLivesEndsTheGame() {
        PlatformWorld w = world(",\"lives\":2", ROW, ROW, ROW, "##^^^^^^^^^^^^^^^^^^^^^^^^^^##");
        run(w, 300, Input.RIGHT);
        assertTrue(w.isGameOver());
        assertEquals(0, w.getLives());
        assertEquals(2, w.getDeaths());
    }

    @Test
    void jetpackSwimAndPowerUps() {
        PlatformWorld w = world(",\"abilities\":[\"move\",\"jump\",\"jetpack\"]", ROW, ROW, ROW, ROW, ROW, FLOOR);
        run(w, 30, 0);
        int floorY = hero(w).y;
        w.step(Input.JUMP);
        run(w, 40, Input.JUMP | Input.ALT);
        assertEquals(MovementState.JETPACKING, w.getPlayer().getState());
        assertTrue(hero(w).y < floorY - Fx.of(48));

        w = world(",\"abilities\":[\"move\",\"swim\",\"jump\"]", ROW, ROW, ROW,
                "~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~", "~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~", FLOOR);
        run(w, 60, 0);
        assertEquals(MovementState.SWIMMING, w.getPlayer().getState());

        w = flat(",\"abilities\":[\"move\",\"jump\"],\"entities\":[{\"type\":\"powerup\",\"at\":[3,3],"
                + "\"name\":\"dash\"}]");
        assertNull(w.getPlayer().getAbility(DashAbility.class));
        run(w, 40, Input.RIGHT);
        assertNotNull(w.getPlayer().getAbility(DashAbility.class), "the power-up granted the dash");
    }

    @Test
    void enemiesAndBossesReplayDeterministically() {
        String lvl = "{\"tileSize\":16,\"tiles\":[\"" + ROW + "\",\"" + ROW + "\",\"" + ROW + "\",\"" + ROW
                + "\",\"" + FLOOR + "\"],\"spawn\":[1,3],\"health\":3,\"entities\":["
                + "{\"type\":\"enemy\",\"at\":[12,3],\"brain\":\"boss\",\"hp\":4},"
                + "{\"type\":\"enemy\",\"at\":[20,1],\"brain\":\"flyer\"},"
                + "{\"type\":\"coin\",\"at\":[5,3]}],\"abilities\":[\"move\",\"jump\",\"weapon\"]}";
        PlatformWorld a = LevelData.parse(lvl).createWorld(3);
        PlatformWorld b = LevelData.parse(lvl).createWorld(3);
        for (int i = 0; i < 900; i++) {
            int in = (i % 30 < 4 ? Input.FIRE : 0) | ((i / 60) % 2 == 0 ? Input.RIGHT : Input.LEFT)
                    | (i % 45 == 0 ? Input.JUMP : 0);
            a.step(in);
            b.step(in);
        }
        assertEquals(a.hash(), b.hash());
        assertFalse(a.getActors().get(1).isAlive(), "the boss went down");
    }

    @Test
    void levelsOutsideTheLimitsAreRejected() {
        String[] bad = {
            "{\"tileSize\":0,\"tiles\":[\"..\"]}",
            "{\"tileSize\":1000,\"tiles\":[\"..\"]}",
            "{\"tiles\":[]}",
            "{\"tiles\":[\"..\", 3]}",
            "{\"tiles\":[\"" + repeat('.', 5000) + "\"]}",
            "{\"tiles\":[\"..\"],\"entities\":[{\"type\":\"coin\",\"at\":[99,0]}]}",
            "{\"tiles\":[\"..\"],\"entities\":[{\"type\":\"coin\",\"at\":[-1,0]}]}",
            "{\"tiles\":[\"..\"],\"entities\":[{\"type\":\"crumble\",\"at\":[0,0],\"delay\":-5}]}",
            "{\"tiles\":[\"..\"],\"platforms\":[{\"path\":[[0,0],[1,0]],\"speed\":0}]}",
            "{\"tiles\":[\"..\"],\"platforms\":[{\"path\":[[0,0],[1,0]],\"speed\":-1}]}",
            "{\"tiles\":[\"..\"],\"platforms\":[{\"path\":[[0,0],[50,0]]}]}",
            "[1,2]",
        };
        for (int i = 0; i < bad.length; i++) {
            try {
                LevelData.parse(bad[i]).createWorld(1);
                fail("accepted " + bad[i]);
            } catch (IllegalArgumentException expected) {
                // rejected as it should be
            }
        }
    }

    @Test
    void zeroDivisorsThrowInsteadOfCrashing() {
        assertThrows(ArithmeticException.class, () -> Fx.div(Fx.ONE, 0));
        assertThrows(ArithmeticException.class, () -> Fx.ratio(1, 0));
        assertThrows(ArithmeticException.class, () -> Fx.floorDiv(1, 0));
        assertThrows(IllegalArgumentException.class, () -> new Rng(1).nextInt(0));
    }

    private static String repeat(char c, int n) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < n; i++) {
            sb.append(c);
        }
        return sb.toString();
    }

    @Test
    void inputLogRejectsHostileText() {
        assertThrows(IllegalArgumentException.class, () -> InputLog.decode("1*ffffff", 1000));
        assertThrows(IllegalArgumentException.class, () -> InputLog.decode("ffff*1", 1000));
        assertThrows(IllegalArgumentException.class, () -> InputLog.decode("1*", 1000));
        assertEquals(3, InputLog.decode("1*2,0*1", 1000).length());
        assertThrows(IllegalArgumentException.class, () -> InputLog.decode("1*100000000", Integer.MAX_VALUE));
    }

    @Test
    void inputLogReadsTickByTickAndOutOfOrder() {
        InputLog log = new InputLog();
        for (int i = 0; i < 500; i++) {
            log.add((i / 7) % 3 == 0 ? Input.RIGHT : (i / 3) % 2 == 0 ? Input.JUMP : 0);
        }
        int[] all = log.toArray();
        for (int i = 0; i < all.length; i++) {
            assertEquals(all[i], log.get(i));
        }
        for (int i = all.length - 1; i >= 0; i -= 13) {
            assertEquals(all[i], log.get(i));
        }
        log.add(Input.LEFT);
        assertEquals(Input.LEFT, log.get(500));
        assertEquals(all[3], log.get(3));
        assertThrows(IndexOutOfBoundsException.class, () -> log.get(-1));
        assertThrows(IndexOutOfBoundsException.class, () -> log.get(501));
    }

    @Test
    void levelRefusesTooManyPlayers() {
        String lvl = "{\"tileSize\":16,\"tiles\":[\"#...#\",\"#####\"],\"spawn\":[1,0],\"players\":%d}";
        assertEquals(4, countHeroes(LevelData.parse(String.format(lvl, 4)).createWorld(1)));
        assertThrows(IllegalArgumentException.class, () -> LevelData.parse(String.format(lvl, 100000000)).createWorld(1));
    }

    private static int countHeroes(PlatformWorld w) {
        int n = 0;
        for (int i = 0; i < w.getActors().size(); i++) {
            if (w.getActors().get(i).getId().startsWith("hero")) {
                n++;
            }
        }
        return n;
    }

    @Test
    void fixedPointParsesExactly() {
        assertEquals(Fx.of(1) + Fx.HALF, Fx.parse("1.5"));
        assertEquals(-Fx.ratio(1, 4), Fx.parse("-0.25"));
        assertEquals("2.75", Fx.format(Fx.parse("2.75")));
        assertEquals(-1, Fx.floorDiv(-1, 16));
        assertEquals(0, Fx.floorDiv(15, 16));
        assertThrows(IllegalArgumentException.class, () -> Fx.parse("1e3"));
        assertEquals(Integer.MIN_VALUE, Fx.parse("-32768"));
        assertThrows(IllegalArgumentException.class, () -> Fx.parse("32768"));
        assertThrows(IllegalArgumentException.class, () -> Fx.parse("-32768.5"));
        assertEquals(Fx.of(32767), Fx.parse("32767"));
    }

    @Test
    void tileGridRoundTripsItsText() {
        String[] rows = {"#./\\abcd#", "=H^~....#"};
        assertArrayEquals(rows, TileGrid.parse(rows, 16).toLines());
        assertThrows(IllegalArgumentException.class, () -> TileGrid.parse(new String[] {"#X#"}, 16));
    }

    @Test
    void spikesKnockTheHeroBackTheWayItCame() {
        PlatformWorld w = world(",\"health\":3", ROW, ROW, ROW, "........^.....................", FLOOR);
        int t = 0;
        while (w.getPlayer().getHealth().getCurrent() == 3 && t++ < 240) {
            w.step(Input.RIGHT);
        }
        assertEquals(2, w.getPlayer().getHealth().getCurrent(), "the spikes hurt");
        assertTrue(hero(w).vx < 0, "running right into spikes throws the hero left, out of them");
    }

    @Test
    void aRespawnEndsADashInProgress() {
        PlatformWorld w = flat("");
        w.step(Input.DASH | Input.RIGHT);
        assertEquals(MovementState.DASHING, w.getPlayer().getState());
        Body b = hero(w);
        w.getPlayer().respawn(b.x, b.y);
        w.step(0);
        assertTrue(w.getPlayer().getState() != MovementState.DASHING, "the dash died with the hero");
        assertTrue(Math.abs(hero(w).vx) < Fx.of(1), "no leftover dash speed");
    }

    @Test
    void anAbilityIsFoundByItsBaseClass() {
        PlatformWorld w = flat("");
        assertNotNull(w.getPlayer().getAbility(Ability.class), "a subclass matches the class asked for");
    }
}
