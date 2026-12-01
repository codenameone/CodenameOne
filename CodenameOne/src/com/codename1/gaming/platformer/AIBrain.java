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

/// Enemy behaviour as a small state machine of actions and decisions, after Corgi
/// Engine's AI Brain.
///
/// A brain does not move anything itself. Each tick it produces the `Input` bits
/// its actor would get from a player, so an enemy runs on exactly the same
/// abilities and collision as the hero, and is as deterministic. The current
/// `State` runs its `Action`, then its transitions are tried in order and the first
/// `Decision` that holds switches state.
///
/// ```java
/// import com.codename1.gaming.platformer.*;
///
/// Actor enemy = new Actor("slime", Fx.of(64), Fx.of(16), Fx.of(12), Fx.of(10));
/// AIBrain brain = new AIBrain();
/// AIBrain.State patrol = brain.addState("patrol", new AIBrain.Patrol());
/// AIBrain.State chase = brain.addState("chase", new AIBrain.Chase(true));
/// patrol.addTransition(new AIBrain.TargetWithin(Fx.of(96), true), chase);
/// chase.addTransition(new AIBrain.Not(new AIBrain.TargetWithin(Fx.of(160), false)), patrol);
/// enemy.setBrain(brain);
/// ```
@com.codename1.impl.SharedWithBackend
public final class AIBrain {
    /// Produces input for one tick.
    public interface Action {
        /// Computes this tick's buttons.
        ///
        /// #### Parameters
        ///
        /// - `brain`: the brain, for its timers and target
        /// - `self`: the actor
        /// - `world`: the world
        ///
        /// #### Returns
        ///
        /// `Input` bits
        int act(AIBrain brain, Actor self, PlatformWorld world);
    }

    /// A condition that switches state.
    public interface Decision {
        /// Whether the transition should fire.
        ///
        /// #### Parameters
        ///
        /// - `brain`: the brain
        /// - `self`: the actor
        /// - `world`: the world
        ///
        /// #### Returns
        ///
        /// true to switch
        boolean decide(AIBrain brain, Actor self, PlatformWorld world);
    }

    /// A named state: an action and its outgoing transitions.
    public static final class State {
        private final String name;
        private final Action action;
        private final List<Decision> decisions = new ArrayList<Decision>();
        private final List<State> targets = new ArrayList<State>();

        State(String name, Action action) {
            this.name = name;
            this.action = action;
        }

        /// The state's name.
        ///
        /// #### Returns
        ///
        /// the name
        public String getName() {
            return name;
        }

        /// Adds a transition, tried after earlier ones.
        ///
        /// #### Parameters
        ///
        /// - `d`: the condition
        /// - `target`: the state to switch to
        ///
        /// #### Returns
        ///
        /// this state, for chaining
        public State addTransition(Decision d, State target) {
            decisions.add(d);
            targets.add(target);
            return this;
        }
    }

    private final List<State> states = new ArrayList<State>();
    private State current;
    private int ticksInState;
    private int direction = -1;

    /// Adds a state. The first one added is where the brain starts.
    ///
    /// #### Parameters
    ///
    /// - `name`: the name
    /// - `action`: what it does each tick
    ///
    /// #### Returns
    ///
    /// the state, to add transitions to
    public State addState(String name, Action action) {
        State s = new State(name, action);
        states.add(s);
        if (current == null) {
            current = s;
        }
        return s;
    }

    /// Computes the actor's input for this tick. Called by `PlatformWorld`.
    ///
    /// #### Parameters
    ///
    /// - `self`: the actor
    /// - `world`: the world
    ///
    /// #### Returns
    ///
    /// `Input` bits
    public int think(Actor self, PlatformWorld world) {
        if (current == null) {
            return 0;
        }
        for (int i = 0; i < current.decisions.size(); i++) {
            if (current.decisions.get(i).decide(this, self, world)) {
                current = current.targets.get(i);
                ticksInState = 0;
                break;
            }
        }
        ticksInState++;
        return current.action.act(this, self, world);
    }

    /// The current state.
    ///
    /// #### Returns
    ///
    /// the state, or null for an empty brain
    public State getCurrent() {
        return current;
    }

    /// Ticks spent in the current state.
    ///
    /// #### Returns
    ///
    /// the tick count
    public int getTicksInState() {
        return ticksInState;
    }

    /// The patrol direction, -1 or 1, shared by the stock actions.
    ///
    /// #### Returns
    ///
    /// the direction
    public int getDirection() {
        return direction;
    }

    /// Sets the patrol direction.
    ///
    /// #### Parameters
    ///
    /// - `d`: -1 or 1
    public void setDirection(int d) {
        direction = d < 0 ? -1 : 1;
    }

    long hash(long h) {
        int idx = current == null ? -1 : states.indexOf(current);
        return Ability.mix(Ability.mix(Ability.mix(h, idx), ticksInState), direction);
    }

    private static int dirBits(int d) {
        return d < 0 ? Input.LEFT : d > 0 ? Input.RIGHT : 0;
    }

    /// Whether the cell ahead of an actor's feet has no floor.
    ///
    /// #### Parameters
    ///
    /// - `self`: the actor
    /// - `world`: the world
    /// - `dir`: -1 or 1
    ///
    /// #### Returns
    ///
    /// true at a ledge
    public static boolean ledgeAhead(Actor self, PlatformWorld world, int dir) {
        Body b = self.getBody();
        TileGrid g = world.getGrid();
        int probeX = dir > 0 ? b.x + b.w + Fx.of(1) : b.x - Fx.of(1);
        int k = g.get(g.col(probeX), g.row(b.y + b.h + Fx.of(1)));
        return k == Tile.EMPTY || k == Tile.HAZARD || k == Tile.WATER;
    }

    /// Walks back and forth, turning at walls and, if `turnAtLedges`, at drops.
    public static final class Patrol implements Action {
        private final boolean turnAtLedges;

        /// A patrol that turns at walls and ledges.
        public Patrol() {
            this(true);
        }

        /// A patrol.
        ///
        /// #### Parameters
        ///
        /// - `turnAtLedges`: whether to turn at a drop instead of walking off it
        public Patrol(boolean turnAtLedges) {
            this.turnAtLedges = turnAtLedges;
        }

        @Override
        public int act(AIBrain brain, Actor self, PlatformWorld world) {
            Body b = self.getBody();
            int d = brain.direction;
            if ((d < 0 && b.hitLeft()) || (d > 0 && b.hitRight())
                    || (turnAtLedges && b.isGrounded() && ledgeAhead(self, world, d))) {
                d = -d;
                brain.direction = d;
            }
            return dirBits(d);
        }
    }

    /// Moves toward the player, jumping at walls if `jumps`.
    public static final class Chase implements Action {
        private final boolean jumps;

        /// A chase.
        ///
        /// #### Parameters
        ///
        /// - `jumps`: whether to jump when blocked by a wall
        public Chase(boolean jumps) {
            this.jumps = jumps;
        }

        @Override
        public int act(AIBrain brain, Actor self, PlatformWorld world) {
            Actor t = world.nearestPlayer(self);
            if (t == null || t == self) { // NOPMD CompareObjectsWithEquals - identity is intended
                return 0;
            }
            Body b = self.getBody();
            Body tb = t.getBody();
            int dx = (tb.x + tb.w / 2) - (b.x + b.w / 2);
            int d = dx > Fx.of(2) ? 1 : dx < -Fx.of(2) ? -1 : 0;
            if (d != 0) {
                brain.direction = d;
            }
            int bits = dirBits(d);
            if (jumps && b.isGrounded() && ((d < 0 && b.hitLeft()) || (d > 0 && b.hitRight()))) {
                bits |= Input.JUMP;
            }
            int dy = tb.y - b.y;
            if (self.getGravity() == 0) {
                bits |= dy < -Fx.of(2) ? Input.UP : dy > Fx.of(2) ? Input.DOWN : 0;
            }
            return bits;
        }
    }

    /// Stands still, facing the player, and fires every `interval` ticks.
    public static final class Shoot implements Action {
        private final int interval;

        /// A turret action.
        ///
        /// #### Parameters
        ///
        /// - `interval`: ticks between shots
        public Shoot(int interval) {
            this.interval = Math.max(1, interval);
        }

        @Override
        public int act(AIBrain brain, Actor self, PlatformWorld world) {
            Actor t = world.nearestPlayer(self);
            if (t != null) {
                int dx = t.getBody().x - self.getBody().x;
                self.setFacing(dx < 0 ? -1 : 1);
            }
            return brain.ticksInState % interval == 0 ? Input.FIRE : 0;
        }
    }

    /// Does nothing.
    public static final class Idle implements Action {
        @Override
        public int act(AIBrain brain, Actor self, PlatformWorld world) {
            return 0;
        }
    }

    /// Patrols and hops every `interval` ticks.
    public static final class Hop implements Action {
        private final int interval;
        private final Patrol patrol = new Patrol(false);

        /// A hopping patrol.
        ///
        /// #### Parameters
        ///
        /// - `interval`: ticks between hops
        public Hop(int interval) {
            this.interval = Math.max(2, interval);
        }

        @Override
        public int act(AIBrain brain, Actor self, PlatformWorld world) {
            int bits = patrol.act(brain, self, world);
            if (brain.ticksInState % interval < 3) {
                bits |= Input.JUMP;
            }
            return bits;
        }
    }

    /// Runs two actions and combines their buttons, such as a patrol that shoots.
    public static final class Both implements Action {
        private final Action a;
        private final Action b;

        /// A combined action.
        ///
        /// #### Parameters
        ///
        /// - `a`: the first action
        /// - `b`: the second action
        public Both(Action a, Action b) {
            this.a = a;
            this.b = b;
        }

        @Override
        public int act(AIBrain brain, Actor self, PlatformWorld world) {
            return a.act(brain, self, world) | b.act(brain, self, world);
        }
    }

    /// Holds when the player is within a distance, and optionally in front.
    public static final class TargetWithin implements Decision {
        private final int range;
        private final boolean inFront;

        /// A range check.
        ///
        /// #### Parameters
        ///
        /// - `range`: the distance, fixed point, measured on each axis
        /// - `inFront`: whether the player must also be on the facing side
        public TargetWithin(int range, boolean inFront) {
            this.range = range;
            this.inFront = inFront;
        }

        @Override
        public boolean decide(AIBrain brain, Actor self, PlatformWorld world) {
            Actor t = world.nearestPlayer(self);
            if (t == null || t == self || !t.isAlive()) { // NOPMD CompareObjectsWithEquals - identity is intended
                return false;
            }
            int dx = t.getBody().x - self.getBody().x;
            int dy = t.getBody().y - self.getBody().y;
            if (Math.abs(dx) > range || Math.abs(dy) > range) {
                return false;
            }
            return !inFront || (dx >= 0) == (brain.direction >= 0);
        }
    }

    /// Holds after a number of ticks in the current state.
    public static final class After implements Decision {
        private final int ticks;

        /// A timer.
        ///
        /// #### Parameters
        ///
        /// - `ticks`: the time in the state
        public After(int ticks) {
            this.ticks = ticks;
        }

        @Override
        public boolean decide(AIBrain brain, Actor self, PlatformWorld world) {
            return brain.ticksInState >= ticks;
        }
    }

    /// Holds with a chance per tick, drawn from the world's deterministic `Rng`.
    public static final class Chance implements Decision {
        private final int perThousand;

        /// A random check.
        ///
        /// #### Parameters
        ///
        /// - `perThousand`: the chance per tick, out of 1000
        public Chance(int perThousand) {
            this.perThousand = perThousand;
        }

        @Override
        public boolean decide(AIBrain brain, Actor self, PlatformWorld world) {
            return world.getRng().nextInt(1000) < perThousand;
        }
    }

    /// Holds while the actor's health is at or below a value.
    public static final class HealthAtMost implements Decision {
        private final int hp;

        /// A health check, for a boss changing phase.
        ///
        /// #### Parameters
        ///
        /// - `hp`: the threshold
        public HealthAtMost(int hp) {
            this.hp = hp;
        }

        @Override
        public boolean decide(AIBrain brain, Actor self, PlatformWorld world) {
            return self.getHealth() != null && self.getHealth().getCurrent() <= hp;
        }
    }

    /// Inverts a decision.
    public static final class Not implements Decision {
        private final Decision d;

        /// An inversion.
        ///
        /// #### Parameters
        ///
        /// - `d`: the decision to invert
        public Not(Decision d) {
            this.d = d;
        }

        @Override
        public boolean decide(AIBrain brain, Actor self, PlatformWorld world) {
            return !d.decide(brain, self, world);
        }
    }
}
