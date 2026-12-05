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

import java.util.List;
import java.util.Map;

/// A platformer level as data, read from JSON and turned into a `PlatformWorld`.
///
/// The format is meant to be written by hand, by the level editor and by a
/// language model alike. Positions and sizes are in tiles, speeds in pixels per
/// tick, and every number may be a decimal (read exactly, see `LevelJson`):
///
/// ```json
/// {
///   "name": "First steps",
///   "tileSize": 16,
///   "tiles": [
///     "#..............#",
///     "#.........====.#",
///     "#.....H........#",
///     "#.....H..../####",
///     "################"
///   ],
///   "spawn": [1, 3],
///   "goal": [14, 2, 1, 1],
///   "platforms": [{"path": [[3, 2], [8, 2]], "w": 2, "speed": 0.75, "pause": 30}],
///   "abilities": ["move", "ladder", "walljump", "jump", "crouch", "dash"],
///   "tuning": {"maxJumps": 2, "jumpSpeed": 4.6}
/// }
/// ```
///
/// `tiles` uses the actors listed on `Tile`. `abilities` lists the hero's
/// abilities in processing order (names on `Abilities`); omitted, the hero gets
/// move, ladder, walljump, jump, crouch and dash. `tuning` keys are listed on
/// `applyTuning`. `health` gives the hero hit points (otherwise one hit kills) and
/// `lives` limits retries (otherwise unlimited). `players` (default 1) makes that
/// many heroes, `hero`, `hero2`, ..., side by side at the spawn, for a
/// shared-screen game.
///
/// `entities` places everything else, each with `"type"` and `"at": [col, row]`:
/// `coin`, `gem`, `heart`, `life`, `key` and `powerup` (`name`: the key or the
/// ability), `spring` (`power`), `checkpoint`, `door` (`key`, `h`), `gate`
/// (`channel`, `w`, `h`, `inverted`), `lever` and `plate` (`channel`), `crumble`
/// (`w`, `delay`, `respawn`), `crate` (a `PushBlock`) and `enemy` (`kind`, `brain`, `hp`, `damage`,
/// `speed`, `range`, `stompable`, and `opens`: a channel its defeat turns on).
/// Other types go to an `EntityFactory`.
@com.codename1.impl.SharedWithBackend
public final class LevelData {
    private final Map<String, Object> json;
    private final String name;
    private final int tileSize;
    private final String[] tiles;

    /// Limits on a level, so that a published level's replay on the server has a
    /// bounded cost and every size reaching the simulation is sane.
    static final int MAX_TILE_SIZE = 256;
    static final int MAX_ROWS = 512;
    static final int MAX_COLUMNS = 4096;
    static final int MAX_CELLS = 1 << 20;
    static final int MAX_PIXELS = 30000;
    static final int MAX_ENTITIES = 2048;
    static final int MAX_PLAYERS = 4;
    static final int MAX_PLATFORMS = 256;
    static final int MAX_PATH_POINTS = 64;
    static final int MAX_TICKS_FIELD = 60 * 600;

    private LevelData(Map<String, Object> json) {
        this.json = json;
        this.name = LevelJson.str(json, "name", "Untitled");
        this.tileSize = LevelJson.integer(json, "tileSize", 16);
        List<Object> rows = LevelJson.list(json, "tiles");
        if (rows.isEmpty()) {
            throw new IllegalArgumentException("A level needs \"tiles\"");
        }
        tiles = new String[rows.size()];
        for (int i = 0; i < tiles.length; i++) {
            Object r = rows.get(i);
            if (!(r instanceof String)) {
                throw new IllegalArgumentException("tiles[" + i + "] is not a string");
            }
            tiles[i] = (String) r;
        }
        validate();
    }

    private void validate() {
        if (tileSize < 4 || tileSize > MAX_TILE_SIZE) {
            throw new IllegalArgumentException("tileSize must be 4 to " + MAX_TILE_SIZE);
        }
        if (tiles.length > MAX_ROWS) {
            throw new IllegalArgumentException("At most " + MAX_ROWS + " rows");
        }
        int cols = 1;
        for (int i = 0; i < tiles.length; i++) { // NOPMD ForLoopCanBeForeach - indexed: no iterator per tick, list may grow
            cols = Math.max(cols, tiles[i].length());
        }
        // 16.16 fixed point reaches 32767 px; keep the level, plus the fall-out
        // margin below it, well inside that.
        if (cols > MAX_COLUMNS || (long) cols * tiles.length > MAX_CELLS
                || (long) cols * tileSize > MAX_PIXELS || (long) (tiles.length + 4) * tileSize > MAX_PIXELS) {
            throw new IllegalArgumentException("The level is too large");
        }
        List<Object> ents = LevelJson.list(json, "entities");
        if (ents.size() > MAX_ENTITIES) {
            throw new IllegalArgumentException("At most " + MAX_ENTITIES + " entities");
        }
        for (int i = 0; i < ents.size(); i++) {
            Object o = ents.get(i);
            if (o instanceof Map) {
                @SuppressWarnings("unchecked")
                Map<String, Object> m = (Map<String, Object>) o;
                checkCell(LevelJson.list(m, "at"), cols, "entities[" + i + "]");
                checkTicks(m, "delay");
                checkTicks(m, "respawn");
                checkTicks(m, "interval");
                checkTicks(m, "pause");
            }
        }
        List<Object> plats = LevelJson.list(json, "platforms");
        if (plats.size() > MAX_PLATFORMS) {
            throw new IllegalArgumentException("At most " + MAX_PLATFORMS + " platforms");
        }
        for (int i = 0; i < plats.size(); i++) {
            Object o = plats.get(i);
            if (o instanceof Map) {
                @SuppressWarnings("unchecked")
                Map<String, Object> m = (Map<String, Object>) o;
                List<Object> path = LevelJson.list(m, "path");
                if (path.size() > MAX_PATH_POINTS) {
                    throw new IllegalArgumentException("platforms[" + i + "] has too many points");
                }
                for (int k = 0; k < path.size(); k++) { // NOPMD ForLoopCanBeForeach - indexed: no iterator per tick, list may grow
                    Object pt = path.get(k);
                    if (pt instanceof List) {
                        @SuppressWarnings("unchecked")
                        List<Object> cell = (List<Object>) pt;
                        checkCell(cell, cols, "platforms[" + i + "]");
                    }
                }
                int speed = LevelJson.fx(m, "speed", Fx.ONE);
                if (speed <= 0 || speed > Fx.of(tileSize)) {
                    throw new IllegalArgumentException("platforms[" + i + "] speed must be above 0 and at most "
                            + "a tile per tick");
                }
                checkTicks(m, "pause");
            }
        }
    }

    private void checkCell(List<Object> at, int cols, String where) {
        if (at.size() < 2) {
            return;
        }
        int c = num(at.get(0));
        int r = num(at.get(1));
        if (c < 0 || r < 0 || c > Fx.of(cols) || r > Fx.of(tiles.length)) {
            throw new IllegalArgumentException(where + " is outside the level");
        }
    }

    private static void checkTicks(Map<String, Object> m, String key) {
        int v = LevelJson.integer(m, key, 0);
        if (v < 0 || v > MAX_TICKS_FIELD) {
            throw new IllegalArgumentException("\"" + key + "\" must be 0 to " + MAX_TICKS_FIELD);
        }
    }

    /// Reads a level.
    ///
    /// #### Parameters
    ///
    /// - `text`: the level JSON
    ///
    /// #### Returns
    ///
    /// the level
    ///
    /// #### Throws
    ///
    /// - `IllegalArgumentException`: when the JSON or the level is malformed
    @SuppressWarnings("unchecked")
    public static LevelData parse(String text) {
        Object v = LevelJson.parse(text);
        if (!(v instanceof Map)) {
            throw new IllegalArgumentException("A level is a JSON object");
        }
        return new LevelData((Map<String, Object>) v);
    }

    /// The level's name.
    ///
    /// #### Returns
    ///
    /// the name
    public String getName() {
        return name;
    }

    /// The tile size in pixels.
    ///
    /// #### Returns
    ///
    /// the tile size
    public int getTileSize() {
        return tileSize;
    }

    /// The parsed JSON, for game-specific fields (enemies, pickups, art).
    ///
    /// #### Returns
    ///
    /// the root object
    public Map<String, Object> getJson() {
        return json;
    }

    /// The tile rows.
    ///
    /// #### Returns
    ///
    /// a copy of the rows, top first
    public String[] getTiles() {
        String[] copy = new String[tiles.length];
        System.arraycopy(tiles, 0, copy, 0, tiles.length);
        return copy;
    }

    /// Builds a fresh world with the hero at the spawn point.
    ///
    /// #### Parameters
    ///
    /// - `seed`: the random seed
    ///
    /// #### Returns
    ///
    /// a world ready to step
    public PlatformWorld createWorld(long seed) {
        return createWorld(seed, null);
    }

    /// Builds a fresh world, creating unknown entity types through a factory.
    ///
    /// #### Parameters
    ///
    /// - `seed`: the random seed
    /// - `factory`: the game's own entity types, may be null
    ///
    /// #### Returns
    ///
    /// a world ready to step
    public PlatformWorld createWorld(long seed, EntityFactory factory) {
        TileGrid grid = TileGrid.parse(tiles, tileSize);
        PlatformWorld world = new PlatformWorld(grid, seed);
        int ts = grid.getTileSize();
        int heroW = Fx.mul(ts, Fx.ratio(3, 4));
        int heroH = ts + ts / 2 - Fx.of(2);
        List<Object> spawn = LevelJson.list(json, "spawn");
        int sc = spawn.size() >= 2 ? Fx.floor(num(spawn.get(0))) : 1;
        int sr = spawn.size() >= 2 ? Fx.floor(num(spawn.get(1))) : 1;
        int sx = sc * ts + (ts - heroW) / 2;
        int sy = (sr + 1) * ts - heroH;
        world.setSpawn(sx, sy);
        List<Object> goal = LevelJson.list(json, "goal");
        if (goal.size() >= 2) {
            int gw = goal.size() >= 4 ? Fx.mul(num(goal.get(2)), ts) : ts;
            int gh = goal.size() >= 4 ? Fx.mul(num(goal.get(3)), ts) : ts;
            world.setGoal(Fx.mul(num(goal.get(0)), ts), Fx.mul(num(goal.get(1)), ts), gw, gh);
        }
        List<Object> plats = LevelJson.list(json, "platforms");
        for (int i = 0; i < plats.size(); i++) { // NOPMD ForLoopCanBeForeach - indexed: no iterator per tick, list may grow
            world.addPlatform(platform(plats.get(i), ts));
        }
        int players = Math.max(1, LevelJson.integer(json, "players", 1));
        if (players > MAX_PLAYERS) {
            throw new IllegalArgumentException("At most " + MAX_PLAYERS + " players");
        }
        for (int p = 0; p < players; p++) {
            String id = p == 0 ? "hero" : "hero" + (p + 1);
            world.addActor(makeHero(id, sx + p * ts, sy, heroW, heroH, ts));
        }
        world.setPlayerCount(players);
        world.setLives(LevelJson.integer(json, "lives", -1));
        List<Object> ents = LevelJson.list(json, "entities");
        for (int i = 0; i < ents.size(); i++) {
            addEntity(world, ents.get(i), i, ts, factory);
        }
        // Entities are queued until the first tick; a world handed out
        // unstepped -- to a level preview, an editor icon -- would
        // otherwise report none. Flushing here is what that tick would do.
        world.flushPending();
        return world;
    }

    private Actor makeHero(String id, int x, int y, int heroW, int heroH, int ts) {
        Actor hero = new Actor(id, x, y, heroW, heroH);
        if (!"hero".equals(id)) {
            hero.setKind(id);
        }
        hero.getBody().setStepHeight(Math.max(Fx.of(1), ts / 2 - Fx.of(1)));
        List<Object> names = LevelJson.list(json, "abilities");
        if (names.isEmpty()) {
            String[] all = {"move", "ladder", "walljump", "jump", "crouch", "dash"};
            for (int i = 0; i < all.length; i++) { // NOPMD ForLoopCanBeForeach - indexed: no iterator per tick, list may grow
                addAbility(hero, all[i], ts);
            }
        } else {
            for (int i = 0; i < names.size(); i++) { // NOPMD ForLoopCanBeForeach - indexed: no iterator per tick, list may grow
                Object n = names.get(i);
                if (n instanceof String) {
                    addAbility(hero, (String) n, ts);
                }
            }
        }
        applyTuning(hero, LevelJson.obj(json, "tuning"));
        int hp = LevelJson.integer(json, "health", 0);
        if (hp > 0) {
            hero.setHealth(new HitPoints(hp));
        }
        return hero;
    }

    @SuppressWarnings("unchecked")
    private static void addEntity(PlatformWorld world, Object o, int index, int ts, EntityFactory factory) {
        if (!(o instanceof Map)) {
            throw new IllegalArgumentException("entities[" + index + "] is not an object");
        }
        Map<String, Object> m = (Map<String, Object>) o;
        String type = LevelJson.str(m, "type", "");
        String id = LevelJson.str(m, "id", type + index);
        List<Object> at = LevelJson.list(m, "at");
        if (at.size() < 2) {
            throw new IllegalArgumentException("entities[" + index + "] needs \"at\": [col, row]");
        }
        int x = Fx.mul(num(at.get(0)), ts);
        int y = Fx.mul(num(at.get(1)), ts);
        int w = Fx.mul(LevelJson.fx(m, "w", Fx.ONE), ts);
        int h = Fx.mul(LevelJson.fx(m, "h", Fx.ONE), ts);
        if ("enemy".equals(type)) {
            world.addActor(enemy(id, m, x, y, ts));
            return;
        }
        LevelEntity e = null;
        if (factory != null) {
            e = factory.create(id, type, x, y, ts, m);
        }
        if (e == null) {
            e = stockEntity(id, type, m, x, y, w, h, ts);
        }
        if (e == null) {
            throw new IllegalArgumentException("Unknown entity type \"" + type + "\"");
        }
        world.addEntity(e);
    }

    private static LevelEntity stockEntity(String id, String type, Map<String, Object> m, int x, int y,
                                      int w, int h, int ts) {
        if ("coin".equals(type) || "gem".equals(type) || "heart".equals(type) || "life".equals(type)
                || "key".equals(type) || "powerup".equals(type)) {
            int size = ts * 3 / 4;
            int def = "gem".equals(type) ? 100 : "coin".equals(type) ? 10 : 1;
            return new Pickup(id, type, x + (ts - size) / 2, y + (ts - size) / 2, size,
                    LevelJson.integer(m, "value", def), LevelJson.str(m, "name", null));
        }
        if ("spring".equals(type)) {
            int sh = ts / 2;
            return new Spring(id, x, y + ts - sh, w, sh, LevelJson.fx(m, "power", Fx.of(7)));
        }
        if ("checkpoint".equals(type)) {
            return new Checkpoint(id, x, y - ts, w, ts * 2);
        }
        if ("door".equals(type)) {
            return new Door(id, x, y, w, Fx.mul(LevelJson.fx(m, "h", Fx.of(2)), ts),
                    LevelJson.str(m, "key", ""));
        }
        if ("gate".equals(type)) {
            return new Gate(id, x, y, w, h, LevelJson.integer(m, "channel", 0),
                    Boolean.TRUE.equals(m.get("inverted")));
        }
        if ("lever".equals(type) || "plate".equals(type)) {
            boolean plate = "plate".equals(type);
            int sh = plate ? ts / 4 : ts;
            return new Switch(id, x, y + ts - sh, w, sh, LevelJson.integer(m, "channel", 0), plate);
        }
        if ("crate".equals(type)) {
            return new PushBlock(id, x, y, ts);
        }
        if ("crumble".equals(type)) {
            return new CrumbleBlock(id, x, y, w, h, LevelJson.integer(m, "delay", 30),
                    LevelJson.integer(m, "respawn", 180));
        }
        return null;
    }

    /// Builds a stock enemy. `kind` names the art; `brain` is one of `patrol`
    /// (walks, turns at walls and ledges), `walker` (walks off ledges), `chase`,
    /// `turret` (stands and shoots), `hopper`, `flyer` (chases through the air)
    /// or `boss` (patrols, then chases and shoots below half health). `hp`,
    /// `damage`, `speed` and `stompable` tune it.
    private static Actor enemy(String id, Map<String, Object> m, int x, int y, int ts) {
        String brainName = LevelJson.str(m, "brain", "patrol");
        String kind = LevelJson.str(m, "kind", brainName);
        boolean flyer = "flyer".equals(brainName);
        int ew = Fx.mul(LevelJson.fx(m, "w", Fx.ratio(3, 4)), ts);
        int eh = Fx.mul(LevelJson.fx(m, "h", Fx.ratio(3, 4)), ts);
        Actor c = new Actor(id, x + (ts - ew) / 2, y + ts - eh, ew, eh);
        c.setKind(kind).setTeam(1);
        c.getBody().setStepHeight(ts / 4);
        int speed = LevelJson.fx(m, "speed", Fx.ratio(3, 5));
        if (flyer) {
            FlyAbility f = new FlyAbility();
            f.speed = speed;
            c.addAbility(f);
        } else {
            MoveAbility mv = new MoveAbility();
            mv.walkSpeed = speed;
            mv.canRun = false;
            c.addAbility(mv);
            JumpAbility j = new JumpAbility();
            j.jumpSpeed = Fx.of(4);
            c.addAbility(j);
        }
        boolean shoots = "turret".equals(brainName) || "boss".equals(brainName);
        if (shoots) {
            WeaponAbility w = new WeaponAbility();
            w.projectileType = LevelJson.str(m, "projectile", "orb");
            w.speed = Fx.of(2);
            w.cooldownTicks = 30;
            w.lifeTicks = 120;
            w.eightWay = false;
            c.addAbility(w);
        }
        int hp = LevelJson.integer(m, "hp", "boss".equals(brainName) ? 8 : 1);
        if (hp > 1) {
            HitPoints health = new HitPoints(hp);
            health.invulnerableTicks = 30;
            c.setHealth(health);
        }
        c.setContactDamage(LevelJson.integer(m, "damage", 1));
        c.setDefeatChannel(LevelJson.integer(m, "opens", 0) & 31);
        Object st = m.get("stompable");
        c.setStompable(st instanceof Boolean ? ((Boolean) st).booleanValue() : !"turret".equals(brainName));
        AIBrain brain = new AIBrain();
        int range = Fx.mul(LevelJson.fx(m, "range", Fx.of(6)), ts);
        if ("chase".equals(brainName) || flyer) {
            AIBrain.State idle = brain.addState("idle", flyer ? new AIBrain.Idle() : new AIBrain.Patrol());
            AIBrain.State chase = brain.addState("chase", new AIBrain.Chase(!flyer));
            idle.addTransition(new AIBrain.TargetWithin(range, false), chase);
            chase.addTransition(new AIBrain.Not(new AIBrain.TargetWithin(range * 3 / 2, false)), idle);
        } else if ("turret".equals(brainName)) {
            AIBrain.State wait = brain.addState("wait", new AIBrain.Idle());
            AIBrain.State fire = brain.addState("fire", new AIBrain.Shoot(LevelJson.integer(m, "interval", 60)));
            wait.addTransition(new AIBrain.TargetWithin(range, false), fire);
            fire.addTransition(new AIBrain.Not(new AIBrain.TargetWithin(range, false)), wait);
        } else if ("hopper".equals(brainName)) {
            brain.addState("hop", new AIBrain.Hop(LevelJson.integer(m, "interval", 70)));
        } else if ("walker".equals(brainName)) {
            brain.addState("walk", new AIBrain.Patrol(false));
        } else if ("boss".equals(brainName)) {
            AIBrain.State patrol = brain.addState("patrol", new AIBrain.Both(new AIBrain.Patrol(false),
                    new AIBrain.Shoot(90)));
            AIBrain.State rage = brain.addState("rage", new AIBrain.Both(new AIBrain.Chase(true),
                    new AIBrain.Shoot(45)));
            patrol.addTransition(new AIBrain.HealthAtMost(hp / 2), rage);
        } else {
            brain.addState("patrol", new AIBrain.Patrol(true));
        }
        c.setBrain(brain);
        return c;
    }

    private static int num(Object o) {
        if (o instanceof Integer) {
            return ((Integer) o).intValue();
        }
        throw new IllegalArgumentException("Expected a number, got " + o);
    }

    @SuppressWarnings("unchecked")
    private static MovingPlatform platform(Object o, int ts) {
        if (!(o instanceof Map)) {
            throw new IllegalArgumentException("A platform is an object");
        }
        Map<String, Object> m = (Map<String, Object>) o;
        List<Object> path = LevelJson.list(m, "path");
        if (path.isEmpty()) {
            throw new IllegalArgumentException("A platform needs a \"path\"");
        }
        int[] pts = new int[path.size() * 2];
        for (int i = 0; i < path.size(); i++) {
            Object p = path.get(i);
            if (!(p instanceof List) || ((List<Object>) p).size() < 2) {
                throw new IllegalArgumentException("A path point is [col, row]");
            }
            List<Object> pt = (List<Object>) p;
            pts[i * 2] = Fx.mul(num(pt.get(0)), ts);
            pts[i * 2 + 1] = Fx.mul(num(pt.get(1)), ts);
        }
        int w = Fx.mul(LevelJson.fx(m, "w", Fx.of(2)), ts);
        int h = Fx.mul(LevelJson.fx(m, "h", Fx.ratio(1, 2)), ts);
        int speed = LevelJson.fx(m, "speed", Fx.of(1));
        int pause = LevelJson.integer(m, "pause", 0);
        return new MovingPlatform(pts, w, h, speed, pause);
    }

    private static void addAbility(Actor c, String name, int ts) {
        Ability a = Abilities.create(name, ts);
        if (a == null) {
            throw new IllegalArgumentException("Unknown ability \"" + name + "\"");
        }
        c.addAbility(a);
    }

    /// Applies tuning to an actor's abilities. Keys, all optional, in pixels and
    /// ticks: `gravity`, `maxFall`, `walkSpeed`, `runSpeed`, `jumpSpeed`,
    /// `maxJumps`, `coyoteTicks`, `bufferTicks`, `climbSpeed`, `dashSpeed`,
    /// `dashTicks`, `wallSlide`, `automaticFire`, `shotGravity`, `fireCooldown`.
    /// Unknown keys are ignored so a game can keep its own
    /// keys in the same object.
    ///
    /// #### Parameters
    ///
    /// - `c`: the actor
    /// - `t`: the tuning object, may be null
    public static void applyTuning(Actor c, Map<String, Object> t) {
        if (t == null) {
            return;
        }
        c.setGravity(LevelJson.fx(t, "gravity", c.getGravity()));
        c.setMaxFall(LevelJson.fx(t, "maxFall", c.getMaxFall()));
        MoveAbility m = c.getAbility(MoveAbility.class);
        if (m != null) {
            m.walkSpeed = LevelJson.fx(t, "walkSpeed", m.walkSpeed);
            m.runSpeed = LevelJson.fx(t, "runSpeed", m.runSpeed);
        }
        JumpAbility j = c.getAbility(JumpAbility.class);
        if (j != null) {
            j.jumpSpeed = LevelJson.fx(t, "jumpSpeed", j.jumpSpeed);
            j.maxJumps = LevelJson.integer(t, "maxJumps", j.maxJumps);
            j.coyoteTicks = LevelJson.integer(t, "coyoteTicks", j.coyoteTicks);
            j.bufferTicks = LevelJson.integer(t, "bufferTicks", j.bufferTicks);
        }
        LadderAbility l = c.getAbility(LadderAbility.class);
        if (l != null) {
            l.climbSpeed = LevelJson.fx(t, "climbSpeed", l.climbSpeed);
        }
        DashAbility d = c.getAbility(DashAbility.class);
        if (d != null) {
            d.dashSpeed = LevelJson.fx(t, "dashSpeed", d.dashSpeed);
            d.dashTicks = LevelJson.integer(t, "dashTicks", d.dashTicks);
        }
        WallJumpAbility w = c.getAbility(WallJumpAbility.class);
        if (w != null) {
            w.slideSpeed = LevelJson.fx(t, "wallSlide", w.slideSpeed);
        }
        WeaponAbility weapon = c.getAbility(WeaponAbility.class);
        if (weapon != null) {
            weapon.automatic = Boolean.TRUE.equals(t.get("automaticFire"));
            weapon.gravity = LevelJson.fx(t, "shotGravity", weapon.gravity);
            weapon.cooldownTicks = LevelJson.integer(t, "fireCooldown", weapon.cooldownTicks);
        }
    }
}
