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

/// A player or an enemy: a `Body` driven by an ordered list of `Ability`s.
///
/// Each `PlatformWorld#step` the actor takes its tick of `Input` bits (from a
/// player, a replay or an `AIBrain`), runs its abilities, applies gravity unless an
/// ability turned it off, moves the body, and settles a `MovementState` that the
/// renderer animates. All tuning is in fixed point (`Fx`), in pixels and ticks at
/// 60 ticks per second.
///
/// ```java
/// import com.codename1.gaming.platformer.*;
///
/// LevelData level = LevelData.parse("{\"tileSize\":16,\"spawn\":[1,1],\"tiles\":[\"........\",\"........\",\"########\"]}");
/// PlatformWorld world = level.createWorld(1);
/// Actor hero = new Actor("hero", Fx.of(32), Fx.of(80), Fx.of(12), Fx.of(14));
/// hero.addAbility(new MoveAbility());
/// hero.addAbility(new LadderAbility());
/// hero.addAbility(new WallJumpAbility());
/// hero.addAbility(new JumpAbility());
/// hero.addAbility(new CrouchAbility());
/// hero.addAbility(new DashAbility());
/// world.addActor(hero);
/// ```
@com.codename1.impl.SharedWithBackend
public class Actor {
    private final String id;
    private final Body body;
    private final List<Ability> abilities = new ArrayList<Ability>();
    private int input;
    private int previousInput;
    private int facing = 1;
    private MovementState state = MovementState.IDLE;
    private boolean stateClaimed;
    private boolean gravityActive;
    private int gravity = Fx.ratio(1, 4);
    private int maxFall = Fx.of(6);
    private int controlLock;
    private int airTicks;
    private boolean jumpConsumed;
    private boolean alive = true;
    private int defeatChannel;
    private final int standHeight;
    private int team;
    private HitPoints health;
    private int contactDamage;
    private boolean stompable;
    private AIBrain brain;
    private String kind = "hero";

    /// Creates an actor.
    ///
    /// #### Parameters
    ///
    /// - `id`: a name, unique in its world
    /// - `x`: left, fixed point
    /// - `y`: top, fixed point
    /// - `w`: width, fixed point
    /// - `h`: standing height, fixed point
    public Actor(String id, int x, int y, int w, int h) {
        this.id = id;
        this.body = new Body(x, y, w, h);
        this.standHeight = h;
    }

    /// Adds an ability at the end of the processing order.
    ///
    /// #### Parameters
    ///
    /// - `a`: the ability
    ///
    /// #### Returns
    ///
    /// this actor, for chaining
    public Actor addAbility(Ability a) {
        abilities.add(a);
        return this;
    }

    /// Finds an ability by class, to tune it or switch it on.
    ///
    /// #### Parameters
    ///
    /// - `type`: the ability's class
    ///
    /// #### Returns
    ///
    /// the first ability of that class or a subclass of it, or null
    @SuppressWarnings("unchecked")
    public <T extends Ability> T getAbility(Class<T> type) {
        for (int i = 0; i < abilities.size(); i++) { // NOPMD ForLoopCanBeForeach - indexed: no iterator per tick, list may grow
            Ability a = abilities.get(i);
            if (type.isInstance(a)) {
                return (T) a;
            }
        }
        return null;
    }

    /// Advances one tick. Called by `PlatformWorld#step`.
    ///
    /// #### Parameters
    ///
    /// - `world`: the world
    /// - `bits`: this tick's `Input`
    public void tick(PlatformWorld world, int bits) {
        previousInput = input;
        input = bits;
        if (!alive) {
            return;
        }
        if (health != null) {
            health.tick();
        }
        stateClaimed = false;
        gravityActive = true;
        jumpConsumed = false;
        if (controlLock > 0) {
            controlLock--;
        }
        for (int i = 0; i < abilities.size(); i++) { // NOPMD ForLoopCanBeForeach - indexed: no iterator per tick, list may grow
            Ability a = abilities.get(i);
            if (a.isEnabled()) {
                a.earlyProcess(this, world);
            }
        }
        for (int i = 0; i < abilities.size(); i++) { // NOPMD ForLoopCanBeForeach - indexed: no iterator per tick, list may grow
            Ability a = abilities.get(i);
            if (a.isEnabled()) {
                a.process(this, world);
            }
        }
        if (gravityActive) {
            body.vy = Math.min(body.vy + gravity, maxFall);
        }
        body.move(world.getGrid(), world.getPlatforms());
        if (body.isGrounded()) {
            airTicks = 0;
        } else {
            airTicks++;
        }
        for (int i = 0; i < abilities.size(); i++) { // NOPMD ForLoopCanBeForeach - indexed: no iterator per tick, list may grow
            Ability a = abilities.get(i);
            if (a.isEnabled()) {
                a.lateProcess(this, world);
            }
        }
        if (!stateClaimed) {
            if (body.isGrounded()) {
                state = body.vx == 0 ? MovementState.IDLE : MovementState.WALKING;
            } else {
                state = body.vy < 0 ? MovementState.JUMPING : MovementState.FALLING;
            }
        }
    }

    /// Sets this tick's state. The first ability to claim one wins, so the order of
    /// abilities is also their priority.
    ///
    /// #### Parameters
    ///
    /// - `s`: the state
    public void claimState(MovementState s) {
        if (!stateClaimed) {
            state = s;
            stateClaimed = true;
        }
    }

    /// Replaces this tick's state even if one was claimed, for states that override
    /// everything such as being hurt.
    ///
    /// #### Parameters
    ///
    /// - `s`: the state
    public void forceState(MovementState s) {
        state = s;
        stateClaimed = true;
    }

    /// The art kind the view draws this actor with (`"hero"`, `"slime"`).
    ///
    /// #### Returns
    ///
    /// the kind
    public String getKind() {
        return kind;
    }

    /// Sets the art kind.
    ///
    /// #### Parameters
    ///
    /// - `kind`: the kind
    ///
    /// #### Returns
    ///
    /// this actor
    public Actor setKind(String kind) {
        this.kind = kind;
        return this;
    }

    /// The team: 0 for the player's side. Projectiles and contact damage never
    /// hurt their own team.
    ///
    /// #### Returns
    ///
    /// the team
    public int getTeam() {
        return team;
    }

    /// Sets the team.
    ///
    /// #### Parameters
    ///
    /// - `team`: the team
    ///
    /// #### Returns
    ///
    /// this actor
    public Actor setTeam(int team) {
        this.team = team;
        return this;
    }

    /// Hit points, or null for an actor that dies at the first hit.
    ///
    /// #### Returns
    ///
    /// the health
    public HitPoints getHealth() {
        return health;
    }

    /// Gives the actor hit points.
    ///
    /// #### Parameters
    ///
    /// - `health`: the health, or null
    ///
    /// #### Returns
    ///
    /// this actor
    public Actor setHealth(HitPoints health) {
        this.health = health;
        return this;
    }

    /// Damage dealt to actors of another team on contact.
    ///
    /// #### Returns
    ///
    /// the damage, 0 for harmless
    public int getContactDamage() {
        return contactDamage;
    }

    /// Sets contact damage.
    ///
    /// #### Parameters
    ///
    /// - `damage`: the damage
    ///
    /// #### Returns
    ///
    /// this actor
    public Actor setContactDamage(int damage) {
        this.contactDamage = damage;
        return this;
    }

    /// Whether landing on this actor's head hurts it and bounces the player.
    ///
    /// #### Returns
    ///
    /// true if stompable
    public boolean isStompable() {
        return stompable;
    }

    /// Sets whether the actor can be stomped.
    ///
    /// #### Parameters
    ///
    /// - `stompable`: true if stompable
    ///
    /// #### Returns
    ///
    /// this actor
    public Actor setStompable(boolean stompable) {
        this.stompable = stompable;
        return this;
    }

    /// Sets a switch channel the actor's defeat turns on, so beating a boss can
    /// open the way out. 0, the default, turns nothing on.
    ///
    /// #### Parameters
    ///
    /// - `channel`: the channel
    ///
    /// #### Returns
    ///
    /// this actor
    public Actor setDefeatChannel(int channel) {
        this.defeatChannel = channel;
        return this;
    }

    /// The switch channel the actor's defeat turns on.
    ///
    /// #### Returns
    ///
    /// the channel, 0 for none
    public int getDefeatChannel() {
        return defeatChannel;
    }

    /// The brain that drives a non-player actor, or null.
    ///
    /// #### Returns
    ///
    /// the brain
    public AIBrain getBrain() {
        return brain;
    }

    /// Gives the actor a brain; the world then ignores its input slot.
    ///
    /// #### Parameters
    ///
    /// - `brain`: the brain, or null
    ///
    /// #### Returns
    ///
    /// this actor
    public Actor setBrain(AIBrain brain) {
        this.brain = brain;
        return this;
    }

    /// The actor's id.
    ///
    /// #### Returns
    ///
    /// the id
    public String getId() {
        return id;
    }

    /// The collision box.
    ///
    /// #### Returns
    ///
    /// the body
    public Body getBody() {
        return body;
    }

    /// The height the actor stands at, which crouching shrinks from.
    ///
    /// #### Returns
    ///
    /// the standing height, fixed point
    public int getStandHeight() {
        return standHeight;
    }

    /// This tick's input bits.
    ///
    /// #### Returns
    ///
    /// the input
    public int getInput() {
        return input;
    }

    /// Whether a button is held this tick.
    ///
    /// #### Parameters
    ///
    /// - `button`: an `Input` constant
    ///
    /// #### Returns
    ///
    /// true while held
    public boolean held(int button) {
        return Input.held(input, button);
    }

    /// Whether a button went down this tick.
    ///
    /// #### Parameters
    ///
    /// - `button`: an `Input` constant
    ///
    /// #### Returns
    ///
    /// true on the press edge
    public boolean pressed(int button) {
        return Input.pressed(input, previousInput, button);
    }

    /// Whether a button was released this tick.
    ///
    /// #### Parameters
    ///
    /// - `button`: an `Input` constant
    ///
    /// #### Returns
    ///
    /// true on the release edge
    public boolean released(int button) {
        return Input.pressed(previousInput, input, button);
    }

    /// Facing: 1 right, -1 left.
    ///
    /// #### Returns
    ///
    /// the facing
    public int getFacing() {
        return facing;
    }

    /// Sets the facing.
    ///
    /// #### Parameters
    ///
    /// - `facing`: 1 right, -1 left
    public void setFacing(int facing) {
        this.facing = facing < 0 ? -1 : 1;
    }

    /// The state settled in the last tick.
    ///
    /// #### Returns
    ///
    /// the state
    public MovementState getState() {
        return state;
    }

    /// Whether an ability already claimed this tick's state.
    ///
    /// #### Returns
    ///
    /// true once claimed
    public boolean isStateClaimed() {
        return stateClaimed;
    }

    /// Turns gravity off for this tick (a ladder, a dash, a jetpack).
    public void suspendGravity() {
        gravityActive = false;
    }

    /// Gravity, fixed point per tick squared.
    ///
    /// #### Returns
    ///
    /// the gravity
    public int getGravity() {
        return gravity;
    }

    /// Sets gravity.
    ///
    /// #### Parameters
    ///
    /// - `gravity`: fixed point per tick squared
    public void setGravity(int gravity) {
        this.gravity = gravity;
    }

    /// Terminal falling speed. Keep it under a tile per tick.
    ///
    /// #### Returns
    ///
    /// the speed, fixed point per tick
    public int getMaxFall() {
        return maxFall;
    }

    /// Sets the terminal falling speed.
    ///
    /// #### Parameters
    ///
    /// - `maxFall`: fixed point per tick
    public void setMaxFall(int maxFall) {
        this.maxFall = maxFall;
    }

    /// Locks horizontal control for a number of ticks, so a wall jump or a
    /// knock-back carries the actor away before input steers again.
    ///
    /// #### Parameters
    ///
    /// - `ticks`: how long input is ignored by `MoveAbility`
    public void lockControl(int ticks) {
        controlLock = Math.max(controlLock, ticks);
    }

    /// Whether horizontal control is locked.
    ///
    /// #### Returns
    ///
    /// true while locked
    public boolean isControlLocked() {
        return controlLock > 0;
    }

    /// Ticks since the actor last stood on something.
    ///
    /// #### Returns
    ///
    /// 0 while grounded
    public int getAirTicks() {
        return airTicks;
    }

    /// Marks this tick's jump press as used, so later abilities do not act on it.
    public void consumeJump() {
        jumpConsumed = true;
    }

    /// Whether an earlier ability used this tick's jump press.
    ///
    /// #### Returns
    ///
    /// true once consumed
    public boolean isJumpConsumed() {
        return jumpConsumed;
    }

    /// Whether the actor is alive.
    ///
    /// #### Returns
    ///
    /// false after `kill`
    public boolean isAlive() {
        return alive;
    }

    /// Kills the actor; it stops processing until `respawn`.
    public void kill() {
        alive = false;
        state = MovementState.DEAD;
        body.vx = 0;
        body.vy = 0;
    }

    /// Brings the actor back at a point, standing and still.
    ///
    /// #### Parameters
    ///
    /// - `x`: left, fixed point
    /// - `y`: top, fixed point
    public void respawn(int x, int y) {
        alive = true;
        body.x = x;
        body.y = y;
        body.vx = 0;
        body.vy = 0;
        body.h = standHeight;
        body.setIgnoreOneWay(false);
        state = MovementState.IDLE;
        controlLock = 0;
        airTicks = 0;
        if (health != null) {
            health.reset();
        }
        for (int i = 0; i < abilities.size(); i++) { // NOPMD ForLoopCanBeForeach - indexed: no iterator per respawn
            abilities.get(i).reset();
        }
    }

    /// The actor's state as a hash, for replay verification.
    ///
    /// #### Parameters
    ///
    /// - `h`: the running hash
    ///
    /// #### Returns
    ///
    /// the updated hash
    public long hash(long h) {
        long r = Ability.mix(h, body.x);
        r = Ability.mix(r, body.y);
        r = Ability.mix(r, body.vx);
        r = Ability.mix(r, body.vy);
        r = Ability.mix(r, body.h);
        r = Ability.mix(r, state.ordinal());
        r = Ability.mix(r, facing);
        r = Ability.mix(r, alive ? 1 : 0);
        for (int i = 0; i < abilities.size(); i++) { // NOPMD ForLoopCanBeForeach - indexed: no iterator per tick, list may grow
            r = abilities.get(i).hashState(r);
        }
        if (health != null) {
            r = health.hash(r);
        }
        if (brain != null) {
            r = brain.hash(r);
        }
        return r;
    }
}
