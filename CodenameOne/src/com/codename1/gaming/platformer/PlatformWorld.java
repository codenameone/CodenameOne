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

import java.util.ArrayList;
import java.util.List;

/// The whole platformer simulation: a `TileGrid`, its `MovingPlatform`s, the
/// `Actor`s and `LevelEntity`s in it, advanced one fixed tick (1/60 s) at a time.
///
/// The world is deterministic. Given the same level and the same `Input` bits per
/// tick it reaches the same `hash()` on every device and on the server, which is
/// what `Replay` relies on to verify a run. Rendering never feeds back into it: a
/// view reads positions after each step, interpolates between them, and plays
/// the tick's `getEvents()`.
///
/// It also keeps the level's bookkeeping, the part of Corgi Engine's level and
/// game managers that affects play: score, coins, secrets, keys, lives, the
/// respawn point and the switch channels.
@com.codename1.impl.SharedWithBackend
public class PlatformWorld {
    /// The rate the world is designed for.
    public static final int TICKS_PER_SECOND = 60;

    private final TileGrid grid;
    private final List<MovingPlatform> platforms = new ArrayList<MovingPlatform>();
    private final List<Actor> actors = new ArrayList<Actor>();
    private final List<LevelEntity> entities = new ArrayList<LevelEntity>();
    private final List<LevelEntity> pending = new ArrayList<LevelEntity>();
    private final List<WorldEvent> events = new ArrayList<WorldEvent>();
    private final List<String> keys = new ArrayList<String>();
    private final Rng rng;
    private int tick;
    private int spawnX;
    private int spawnY;
    private int goalX;
    private int goalY;
    private int goalW;
    private int goalH;
    private boolean complete;
    private boolean gameOver;
    private int deaths;
    private int score;
    private int coins;
    private int secrets;
    private int lives = -1;
    private int channels;
    private int stompBounce = Fx.ratio(7, 2);
    private int tileSizeForAbilities;
    private GameRules rules;
    private int playerCount = 1;
    private final int[] counters = new int[COUNTERS];
    private boolean countersUsed;
    private Actor winner;

    /// How many game counters a world keeps.
    public static final int COUNTERS = 16;

    /// Creates a world over a grid.
    ///
    /// #### Parameters
    ///
    /// - `grid`: the level's collision map
    /// - `seed`: the random seed
    public PlatformWorld(TileGrid grid, long seed) {
        this.grid = grid;
        this.rng = new Rng(seed);
        this.tileSizeForAbilities = grid.getTileSize();
    }

    /// Adds a moving platform.
    ///
    /// #### Parameters
    ///
    /// - `p`: the platform
    public void addPlatform(MovingPlatform p) {
        platforms.add(p);
    }

    /// Adds an actor. The first one added is the player, which `step` drives
    /// with its first input; actors with a brain ignore their input slot.
    /// Unlike an entity, an actor added during a step (from the rules, a touch
    /// or a brain) joins at once and is stepped, touched and hit in that same
    /// tick; it is deterministic either way, so replays agree.
    ///
    /// #### Parameters
    ///
    /// - `c`: the actor
    public void addActor(Actor c) {
        actors.add(c);
    }

    /// Adds an entity. Added during a step, it takes part from the next tick.
    ///
    /// #### Parameters
    ///
    /// - `e`: the entity
    public void addEntity(LevelEntity e) {
        pending.add(e);
    }

    /// Adds the entities queued by `addEntity`. Called on the first tick,
    /// and by `LevelData.createWorld` so a world it builds lists them
    /// before it ever steps.
    void flushPending() {
        for (int i = 0; i < pending.size(); i++) { // NOPMD ForLoopCanBeForeach - indexed: no iterator per tick, list may grow
            LevelEntity e = pending.get(i);
            entities.add(e);
            e.onAdded(this);
        }
        pending.clear();
    }

    /// Sets the game's rules. Call before the first step.
    ///
    /// #### Parameters
    ///
    /// - `rules`: the rules, or null for a classic platformer
    public void setRules(GameRules rules) {
        this.rules = rules;
    }

    /// The game's rules.
    ///
    /// #### Returns
    ///
    /// the rules, or null
    public GameRules getRules() {
        return rules;
    }

    /// Sets how many of the first actors are players: they take input, and
    /// each respawns on death instead of dying. Two for a shared-screen game.
    ///
    /// #### Parameters
    ///
    /// - `count`: one or more
    public void setPlayerCount(int count) {
        playerCount = Math.max(1, count);
    }

    /// How many of the first actors are players.
    ///
    /// #### Returns
    ///
    /// the count
    public int getPlayerCount() {
        return playerCount;
    }

    /// Whether an actor is one of the players.
    ///
    /// #### Parameters
    ///
    /// - `c`: the actor
    ///
    /// #### Returns
    ///
    /// true for one of the first `getPlayerCount()` actors
    public boolean isPlayer(Actor c) {
        int n = Math.min(playerCount, actors.size());
        for (int i = 0; i < n; i++) {
            if (actors.get(i) == c) { // NOPMD CompareObjectsWithEquals - identity is intended
                return true;
            }
        }
        return false;
    }

    /// The live player closest to an actor, for enemies that chase or aim.
    /// With one player it is that player while alive.
    ///
    /// #### Parameters
    ///
    /// - `from`: the actor looking
    ///
    /// #### Returns
    ///
    /// the nearest live player, or the first player when none is alive, or
    /// null with no actors
    public Actor nearestPlayer(Actor from) {
        int n = Math.min(playerCount, actors.size());
        if (n == 0) {
            return null;
        }
        Actor best = null;
        long bestD = Long.MAX_VALUE;
        Body fb = from.getBody();
        for (int i = 0; i < n; i++) {
            Actor a = actors.get(i);
            if (!a.isAlive()) {
                continue;
            }
            long dx = (long) a.getBody().x - fb.x;
            long dy = (long) a.getBody().y - fb.y;
            long d = dx * dx + dy * dy;
            if (d < bestD) {
                bestD = d;
                best = a;
            }
        }
        return best == null ? actors.get(0) : best;
    }

    /// Completes the level, won by an actor. Rules call this for a win that
    /// is not the goal rectangle.
    ///
    /// #### Parameters
    ///
    /// - `by`: the winner, may be null
    public void complete(Actor by) {
        if (complete || gameOver) {
            return;
        }
        complete = true;
        winner = by;
        Body b = by == null ? null : by.getBody();
        emit(WorldEvent.COMPLETE, b == null ? 0 : b.x + b.w / 2, b == null ? 0 : b.y, by == null ? null : by.getId(), null);
    }

    /// Ends the game as lost. Rules call this for a loss that is not running
    /// out of lives.
    public void endGame() {
        if (gameOver || complete) {
            return;
        }
        gameOver = true;
        emit(WorldEvent.GAME_OVER, 0, 0, null, null);
    }

    /// The actor that completed the level.
    ///
    /// #### Returns
    ///
    /// the winner, or null
    public Actor getWinner() {
        return winner;
    }

    /// A game counter: a number the rules keep that the engine does not
    /// interpret (distance run, blocks on targets, rounds won). Counters are
    /// part of `hash()`, so a replay checks them too.
    ///
    /// #### Parameters
    ///
    /// - `index`: 0 to `COUNTERS - 1`
    ///
    /// #### Returns
    ///
    /// the value
    public int getCounter(int index) {
        return counters[index];
    }

    /// Sets a game counter.
    ///
    /// #### Parameters
    ///
    /// - `index`: 0 to `COUNTERS - 1`
    /// - `value`: the value
    public void setCounter(int index, int value) {
        counters[index] = value;
        countersUsed = true;
    }

    /// Adds to a game counter.
    ///
    /// #### Parameters
    ///
    /// - `index`: 0 to `COUNTERS - 1`
    /// - `delta`: the amount
    public void addCounter(int index, int delta) {
        setCounter(index, counters[index] + delta);
    }

    /// Sets where the player starts and comes back after dying.
    ///
    /// #### Parameters
    ///
    /// - `x`: left, fixed point
    /// - `y`: top, fixed point
    public void setSpawn(int x, int y) {
        spawnX = x;
        spawnY = y;
    }

    /// Sets the goal: the level is complete when the player overlaps it.
    ///
    /// #### Parameters
    ///
    /// - `x`: left, fixed point
    /// - `y`: top, fixed point
    /// - `w`: width, fixed point
    /// - `h`: height, fixed point
    public void setGoal(int x, int y, int w, int h) {
        goalX = x;
        goalY = y;
        goalW = w;
        goalH = h;
    }

    /// Advances one tick with one input per actor, in the order they were
    /// added. Actors with no input entry get no buttons.
    ///
    /// #### Parameters
    ///
    /// - `inputs`: `Input` bits per actor
    public void step(int[] inputs) {
        if (tick == 0) {
            flushPending();
            if (rules != null) {
                rules.onStart(this);
            }
        }
        tick++;
        events.clear();
        if (gameOver) {
            return;
        }
        for (int i = 0; i < platforms.size(); i++) { // NOPMD ForLoopCanBeForeach - indexed: no iterator per tick, list may grow
            platforms.get(i).step();
        }
        int n = entities.size();
        for (int i = 0; i < n; i++) {
            LevelEntity e = entities.get(i);
            if (e.isActive()) {
                e.step(this);
            }
        }
        for (int i = 0; i < actors.size(); i++) {
            Actor c = actors.get(i);
            if (!c.isAlive()) {
                continue;
            }
            int bits;
            if (c.getBrain() != null) {
                bits = c.getBrain().think(c, this) & Input.ALL;
            } else {
                bits = inputs != null && i < inputs.length ? inputs[i] & Input.ALL : 0;
            }
            Body b = c.getBody();
            boolean wasGrounded = b.isGrounded();
            MovementState before = c.getState();
            c.tick(this, bits);
            if (wasGrounded && b.vy < 0) {
                emit(WorldEvent.JUMP, b.x + b.w / 2, b.y + b.h, c.getId(), null);
            } else if (!wasGrounded && b.isGrounded()) {
                emit(WorldEvent.LAND, b.x + b.w / 2, b.y + b.h, c.getId(), null);
            }
            if (c.getState() == MovementState.DASHING && before != MovementState.DASHING) {
                emit(WorldEvent.DASH, b.x + b.w / 2, b.y + b.h / 2, c.getId(), null);
            }
            if (c.isAlive()) {
                checkHazards(c);
            }
        }
        interactActors();
        for (int i = 0; i < entities.size(); i++) { // NOPMD ForLoopCanBeForeach - indexed: no iterator per tick, list may grow
            LevelEntity e = entities.get(i);
            if (!e.isActive()) {
                continue;
            }
            int m = e.getTouchMargin();
            for (int k = 0; k < actors.size() && e.isActive(); k++) {
                Actor c = actors.get(k);
                if (c.isAlive() && c.getBody().overlaps(e.x - m, e.y - m, e.w + 2 * m, e.h + 2 * m)) {
                    e.onTouch(this, c);
                }
            }
        }
        for (int i = entities.size() - 1; i >= 0; i--) {
            if (!entities.get(i).isActive()) {
                entities.remove(i);
            }
        }
        flushPending();
        if (!complete && !gameOver && goalW > 0) {
            for (int i = 0; i < actors.size() && !complete; i++) {
                Actor p = actors.get(i);
                if (p.isAlive() && p.getBody().overlaps(goalX, goalY, goalW, goalH)
                        && (rules == null ? i == 0 : rules.reachesGoal(this, p))) {
                    complete = true;
                    winner = p;
                    emit(WorldEvent.COMPLETE, goalX + goalW / 2, goalY + goalH / 2, p.getId(), null);
                }
            }
        }
        if (rules != null && !complete && !gameOver) {
            rules.onStep(this);
        }
    }

    /// Advances one tick for a single player.
    ///
    /// #### Parameters
    ///
    /// - `input`: the player's `Input` bits
    public void step(int input) {
        step(new int[] {input});
    }

    private void interactActors() {
        for (int i = 0; i < actors.size(); i++) {
            Actor a = actors.get(i);
            if (!a.isAlive()) {
                continue;
            }
            for (int k = 0; k < actors.size(); k++) {
                Actor e = actors.get(k);
                if (k == i || !e.isAlive() || !a.isAlive() || e.getTeam() == a.getTeam()) {
                    continue;
                }
                Body ab = a.getBody();
                Body eb = e.getBody();
                if (!ab.overlaps(eb.x, eb.y, eb.w, eb.h)) {
                    continue;
                }
                boolean fromAbove = ab.vy >= 0 && ab.getPreviousY() + ab.h <= eb.y + eb.h / 3;
                if (e.isStompable() && fromAbove && a.getTeam() == 0) {
                    ab.vy = -stompBounce;
                    ab.y = eb.y - ab.h;
                    JumpAbility j = a.getAbility(JumpAbility.class);
                    if (j != null) {
                        j.resetJumps(1);
                    }
                    emit(WorldEvent.STOMP, eb.x + eb.w / 2, eb.y, a.getId(), e.getId());
                    damage(e, 1, ab.x + ab.w / 2);
                } else if (e.getContactDamage() > 0) {
                    damage(a, e.getContactDamage(), eb.x + eb.w / 2);
                }
            }
        }
    }

    private void checkHazards(Actor c) {
        Body b = c.getBody();
        boolean fell = b.y > grid.getHeight() + grid.getTileSize() * 2;
        if (fell) {
            if (c.getHealth() != null) {
                c.getHealth().hit(c.getHealth().getCurrent());
            }
            onDeath(c);
            return;
        }
        if (grid.overlaps(b.x + Fx.of(1), b.y + Fx.of(1), b.w - Fx.of(2), b.h - Fx.of(1), Tile.HAZARD)) {
            damage(c, 1, b.x + b.w / 2 + c.getFacing());
        }
    }

    /// Hurts an actor: removes hit points (respecting invulnerability), knocks it
    /// away from `fromX`, and kills it at zero. An actor without `HitPoints` dies
    /// at once.
    ///
    /// #### Parameters
    ///
    /// - `c`: the actor
    /// - `amount`: hit points
    /// - `fromX`: where the hit came from, fixed point x
    ///
    /// #### Returns
    ///
    /// true if the hit landed
    public boolean damage(Actor c, int amount, int fromX) {
        if (!c.isAlive()) {
            return false;
        }
        HitPoints h = c.getHealth();
        if (h == null) {
            emit(WorldEvent.HURT, c.getBody().x + c.getBody().w / 2, c.getBody().y, c.getId(), null);
            onDeath(c);
            return true;
        }
        if (!h.hit(amount)) {
            return false;
        }
        Body b = c.getBody();
        emit(WorldEvent.HURT, b.x + b.w / 2, b.y, c.getId(), null);
        if (h.getCurrent() <= 0) {
            onDeath(c);
            return true;
        }
        int away = b.x + b.w / 2 >= fromX ? 1 : -1;
        b.vx = away * h.knockbackX;
        b.vy = -h.knockbackY;
        c.lockControl(h.stunTicks);
        c.forceState(MovementState.HURT);
        return true;
    }

    /// Called when an actor runs out of health or falls out of the level. The
    /// player loses a life and respawns at the last checkpoint, or the game is
    /// over; any other actor dies. Override to change the rules.
    ///
    /// #### Parameters
    ///
    /// - `c`: the actor
    protected void onDeath(Actor c) {
        Body b = c.getBody();
        emit(WorldEvent.DEATH, b.x + b.w / 2, b.y + b.h / 2, c.getId(), c.getKind());
        if (rules != null && rules.onDeath(this, c)) {
            return;
        }
        if (isPlayer(c)) {
            deaths++;
            if (lives > 0) {
                lives--;
            }
            if (lives == 0) {
                c.kill();
                gameOver = true;
                emit(WorldEvent.GAME_OVER, b.x, b.y, c.getId(), null);
                return;
            }
            c.respawn(spawnX, spawnY);
            if (c.getHealth() != null) {
                c.getHealth().grantInvulnerability(60);
            }
        } else {
            c.kill();
            if (c.getDefeatChannel() > 0) {
                setChannel(c.getDefeatChannel(), true);
            }
        }
    }

    /// Records an event for the view.
    ///
    /// #### Parameters
    ///
    /// - `type`: a `WorldEvent` constant
    /// - `x`: where, fixed point
    /// - `y`: where, fixed point
    /// - `subject`: the id involved, may be null
    /// - `detail`: extra detail, may be null
    public void emit(int type, int x, int y, String subject, String detail) {
        events.add(new WorldEvent(type, x, y, subject, detail));
    }

    /// The events of the last tick.
    ///
    /// #### Returns
    ///
    /// the live list, cleared at the start of each step
    public List<WorldEvent> getEvents() {
        return events;
    }

    /// Switches an ability on for an actor, creating it if the actor lacks
    /// it, as a power-up does.
    ///
    /// #### Parameters
    ///
    /// - `c`: the actor
    /// - `name`: a stock ability name (see `Abilities`)
    public void enableAbility(Actor c, String name) {
        Class<? extends Ability> type = Abilities.typeOf(name);
        if (type == null) {
            return;
        }
        Ability a = c.getAbility(type);
        if (a == null) {
            a = Abilities.create(name, tileSizeForAbilities);
            c.addAbility(a);
        }
        a.setEnabled(true);
    }

    /// Whether a switch channel is on.
    ///
    /// #### Parameters
    ///
    /// - `channel`: 0 to 31
    ///
    /// #### Returns
    ///
    /// true while on
    public boolean isChannelOn(int channel) {
        return (channels & (1 << (channel & 31))) != 0;
    }

    /// Turns a switch channel on or off.
    ///
    /// #### Parameters
    ///
    /// - `channel`: 0 to 31
    /// - `on`: the new state
    public void setChannel(int channel, boolean on) {
        int bit = 1 << (channel & 31);
        channels = on ? channels | bit : channels & ~bit;
    }

    /// Adds to the score.
    ///
    /// #### Parameters
    ///
    /// - `points`: the points
    public void addScore(int points) {
        score += points;
    }

    /// Adds coins.
    ///
    /// #### Parameters
    ///
    /// - `n`: the coins
    public void addCoins(int n) {
        coins += n;
    }

    /// Counts a secret found.
    public void addSecret() {
        secrets++;
    }

    /// Adds a life, when lives are limited.
    public void addLife() {
        if (lives >= 0) {
            lives++;
        }
    }

    /// Adds a key to the inventory.
    ///
    /// #### Parameters
    ///
    /// - `name`: the key name
    public void addKey(String name) {
        keys.add(name == null ? "" : name);
    }

    /// Uses up a key.
    ///
    /// #### Parameters
    ///
    /// - `name`: the key name
    ///
    /// #### Returns
    ///
    /// true if the key was held
    public boolean useKey(String name) {
        return keys.remove(name == null ? "" : name);
    }

    /// The keys held.
    ///
    /// #### Returns
    ///
    /// the live list
    public List<String> getKeys() {
        return keys;
    }

    /// Lives left; negative means unlimited.
    ///
    /// #### Returns
    ///
    /// the lives
    public int getLives() {
        return lives;
    }

    /// Sets the lives; negative means unlimited.
    ///
    /// #### Parameters
    ///
    /// - `lives`: the lives
    public void setLives(int lives) {
        this.lives = lives;
    }

    /// The upward speed of a stomp bounce.
    ///
    /// #### Parameters
    ///
    /// - `speed`: fixed point per tick
    public void setStompBounce(int speed) {
        this.stompBounce = speed;
    }

    /// The score.
    ///
    /// #### Returns
    ///
    /// the score
    public int getScore() {
        return score;
    }

    /// The coins collected.
    ///
    /// #### Returns
    ///
    /// the coins
    public int getCoins() {
        return coins;
    }

    /// The secrets found.
    ///
    /// #### Returns
    ///
    /// the secrets
    public int getSecrets() {
        return secrets;
    }

    /// The collision map.
    ///
    /// #### Returns
    ///
    /// the grid
    public TileGrid getGrid() {
        return grid;
    }

    /// The moving platforms.
    ///
    /// #### Returns
    ///
    /// the live list
    public List<MovingPlatform> getPlatforms() {
        return platforms;
    }

    /// The actors, the player first.
    ///
    /// #### Returns
    ///
    /// the live list
    public List<Actor> getActors() {
        return actors;
    }

    /// The active entities.
    ///
    /// #### Returns
    ///
    /// the live list
    public List<LevelEntity> getEntities() {
        return entities;
    }

    /// The player, the first actor added.
    ///
    /// #### Returns
    ///
    /// the player, or null in an empty world
    public Actor getPlayer() {
        return actors.isEmpty() ? null : actors.get(0);
    }

    /// The world's random generator. Only the simulation may draw from it.
    ///
    /// #### Returns
    ///
    /// the generator
    public Rng getRng() {
        return rng;
    }

    /// Ticks stepped so far.
    ///
    /// #### Returns
    ///
    /// the tick count
    public int getTick() {
        return tick;
    }

    /// Whether the player reached the goal.
    ///
    /// #### Returns
    ///
    /// true once complete
    public boolean isComplete() {
        return complete;
    }

    /// Whether the player ran out of lives.
    ///
    /// #### Returns
    ///
    /// true once the game is over
    public boolean isGameOver() {
        return gameOver;
    }

    /// How many times the player died.
    ///
    /// #### Returns
    ///
    /// the death count
    public int getDeaths() {
        return deaths;
    }

    /// Spawn x, fixed point.
    ///
    /// #### Returns
    ///
    /// the spawn's left edge
    public int getSpawnX() {
        return spawnX;
    }

    /// Spawn y, fixed point.
    ///
    /// #### Returns
    ///
    /// the spawn's top edge
    public int getSpawnY() {
        return spawnY;
    }

    /// The goal rectangle as `{x, y, w, h}`, fixed point.
    ///
    /// #### Returns
    ///
    /// a new array
    public int[] getGoal() {
        return new int[] {goalX, goalY, goalW, goalH};
    }

    /// A 64-bit digest of the whole simulation state. Two worlds that stepped the
    /// same level with the same inputs have the same hash; a replay compares it.
    ///
    /// #### Returns
    ///
    /// the hash
    public long hash() {
        long h = 0xcbf29ce484222325L;
        h = Ability.mix(h, tick);
        h = Ability.mix(h, rng.state());
        h = Ability.mix(h, complete ? 1 : 0);
        h = Ability.mix(h, deaths);
        h = Ability.mix(h, score);
        h = Ability.mix(h, coins);
        h = Ability.mix(h, lives);
        h = Ability.mix(h, channels);
        h = Ability.mix(h, keys.size());
        for (int i = 0; i < keys.size(); i++) { // NOPMD ForLoopCanBeForeach - indexed: no iterator per hash
            h = Ability.mix(h, keys.get(i).hashCode());
        }
        h = Ability.mix(h, secrets);
        h = Ability.mix(h, gameOver ? 1 : 0);
        h = Ability.mix(h, winner == null ? -1 : actors.indexOf(winner));
        h = Ability.mix(h, grid.editsHash());
        if (countersUsed) {
            for (int i = 0; i < COUNTERS; i++) {
                h = Ability.mix(h, counters[i]);
            }
        }
        for (int i = 0; i < platforms.size(); i++) { // NOPMD ForLoopCanBeForeach - indexed: no iterator per tick, list may grow
            MovingPlatform p = platforms.get(i);
            h = Ability.mix(h, p.getX());
            h = Ability.mix(h, p.getY());
        }
        for (int i = 0; i < actors.size(); i++) { // NOPMD ForLoopCanBeForeach - indexed: no iterator per tick, list may grow
            h = actors.get(i).hash(h);
        }
        for (int i = 0; i < entities.size(); i++) { // NOPMD ForLoopCanBeForeach - indexed: no iterator per tick, list may grow
            h = entities.get(i).hashState(h);
        }
        return h;
    }
}
