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
package com.codename1.presentation;

/// One step of a slide's animation: an element appearing, leaving or drawing attention.
///
/// A slide's builds run in order. A build started `ON_CLICK` waits for the presenter; one
/// started `WITH_PREVIOUS` runs together with the build before it and one started
/// `AFTER_PREVIOUS` when that build ends.
public final class Build {
    /// The element appears.
    public static final String ENTRANCE = "entrance";

    /// The element leaves.
    public static final String EXIT = "exit";

    /// The element pulses where it is.
    public static final String EMPHASIS = "emphasis";

    /// Shows or hides at once.
    public static final String APPEAR = "appear";

    /// Fades.
    public static final String FADE = "fade";

    /// Moves in from, or out to, the slide's edge.
    public static final String FLY = "fly";

    /// Grows from, or shrinks to, its centre.
    public static final String ZOOM = "zoom";

    /// Is revealed by a sweeping edge.
    public static final String WIPE = "wipe";

    /// Fades in or out in a scatter of specks.
    public static final String DISSOLVE = "dissolve";

    /// Rises a short way into place, or sinks out of it, fading.
    public static final String MOVE_IN = "moveIn";

    /// Grows from nothing about its centre, or shrinks to nothing; the action build
    /// scales by `amount`.
    public static final String SCALE = "scale";

    /// Springs in past full size and settles, or pops out.
    public static final String POP = "pop";

    /// Action: moves by (`toX`, `toY`) points along an arc.
    public static final String MOVE = "move";

    /// Action: turns by `amount` degrees.
    public static final String ROTATE = "rotate";

    /// Action: fades to the opacity `amount`, 0 to 1.
    public static final String OPACITY = "opacity";

    /// Action: wobbles about its centre and settles.
    public static final String JIGGLE = "jiggle";

    /// Action: swells and returns.
    public static final String PULSE = "pulse";

    /// Waits for a click.
    public static final String ON_CLICK = "onClick";

    /// Starts with the previous build.
    public static final String WITH_PREVIOUS = "withPrevious";

    /// Starts when the previous build ends.
    public static final String AFTER_PREVIOUS = "afterPrevious";

    /// Text delivery: the whole element at once.
    public static final String ALL_AT_ONCE = "all";

    /// Text delivery: one paragraph (bullet) after another.
    public static final String BY_PARAGRAPH = "paragraph";

    /// Text delivery: one word after another.
    public static final String BY_WORD = "word";

    /// Text delivery: one letter after another.
    public static final String BY_LETTER = "letter";

    /// Text delivery: letters typed at an even pace, each appearing at once whatever the
    /// effect.
    public static final String TYPEWRITER = "typewriter";

    /// An action's amount: degrees, a scale factor or an opacity; 0 otherwise.
    public final float amount;

    /// How far a move action goes right, in points.
    public final float toX;

    /// How far a move action goes down, in points.
    public final float toY;

    /// The id of the element animated.
    public final String elementId;

    /// `ENTRANCE`, `EXIT` or `EMPHASIS`.
    public final String kind;

    /// `APPEAR`, `FADE`, `FLY`, `ZOOM` or `WIPE`.
    public final String effect;

    /// `ON_CLICK`, `WITH_PREVIOUS` or `AFTER_PREVIOUS`.
    public final String trigger;

    /// Milliseconds the effect takes.
    public final int duration;

    /// Milliseconds before it starts once triggered.
    public final int delay;

    /// For a fly: the edge, one of the `Transition.FROM_` constants.
    public final String direction;

    /// How the element's text arrives: `ALL_AT_ONCE`, `BY_PARAGRAPH`, `BY_WORD`, `BY_LETTER`
    /// or `TYPEWRITER`. Anything but all at once spreads the build's duration over the text's
    /// units in reading order.
    public final String delivery;

    /// A build.
    ///
    /// #### Parameters
    ///
    /// - `elementId`: the element
    ///
    /// - `kind`: `ENTRANCE`, `EXIT` or `EMPHASIS`
    ///
    /// - `effect`: `APPEAR`, `FADE`, `FLY`, `ZOOM` or `WIPE`
    ///
    /// - `trigger`: `ON_CLICK`, `WITH_PREVIOUS` or `AFTER_PREVIOUS`
    ///
    /// - `duration`: milliseconds
    ///
    /// - `delay`: milliseconds
    ///
    /// - `direction`: a `Transition.FROM_` constant for a fly
    public Build(String elementId, String kind, String effect, String trigger, int duration,
            int delay, String direction) {
        this(elementId, kind, effect, trigger, duration, delay, direction, 0, 0, 0);
    }

    /// A build with the parameters of an action: an `EMPHASIS` build is an action, whose
    /// `effect` is `MOVE`, `ROTATE`, `SCALE`, `OPACITY`, `JIGGLE` or `PULSE`.
    ///
    /// #### Parameters
    ///
    /// - `elementId`: the element
    ///
    /// - `kind`: `ENTRANCE`, `EXIT` or `EMPHASIS`
    ///
    /// - `effect`: the effect
    ///
    /// - `trigger`: `ON_CLICK`, `WITH_PREVIOUS` or `AFTER_PREVIOUS`
    ///
    /// - `duration`: milliseconds
    ///
    /// - `delay`: milliseconds
    ///
    /// - `direction`: a `Transition.FROM_` constant for a fly
    ///
    /// - `amount`: degrees for a rotation, the factor for a scale, the opacity for a fade
    ///
    /// - `toX`: how far a move goes right, in points
    ///
    /// - `toY`: how far a move goes down, in points
    public Build(String elementId, String kind, String effect, String trigger, int duration,
            int delay, String direction, float amount, float toX, float toY) {
        this(elementId, kind, effect, trigger, duration, delay, direction, amount, toX, toY,
                ALL_AT_ONCE);
    }

    /// A build whose text arrives a unit at a time.
    ///
    /// #### Parameters
    ///
    /// - `elementId`: the element
    ///
    /// - `kind`: `ENTRANCE`, `EXIT` or `EMPHASIS`
    ///
    /// - `effect`: the effect
    ///
    /// - `trigger`: `ON_CLICK`, `WITH_PREVIOUS` or `AFTER_PREVIOUS`
    ///
    /// - `duration`: milliseconds
    ///
    /// - `delay`: milliseconds
    ///
    /// - `direction`: a `Transition.FROM_` constant for a fly
    ///
    /// - `amount`: the action amount
    ///
    /// - `toX`: how far a move goes right, in points
    ///
    /// - `toY`: how far a move goes down, in points
    ///
    /// - `delivery`: `ALL_AT_ONCE`, `BY_PARAGRAPH`, `BY_WORD`, `BY_LETTER` or `TYPEWRITER`
    @SuppressWarnings("PMD.ExcessiveParameterList")
    public Build(String elementId, String kind, String effect, String trigger, int duration,
            int delay, String direction, float amount, float toX, float toY, String delivery) {
        if (elementId == null || elementId.length() == 0) {
            throw new IllegalArgumentException("A build needs an element");
        }
        this.elementId = elementId;
        this.kind = EXIT.equals(kind) || EMPHASIS.equals(kind) ? kind : ENTRANCE;
        // a typewriter types each letter at once, so its effect is always appear
        this.effect = EMPHASIS.equals(this.kind) ? action(effect)
                : TYPEWRITER.equals(delivery) ? APPEAR : appearance(effect);
        this.amount = Float.isNaN(amount) || Float.isInfinite(amount) ? 0
                : Math.max(-3600, Math.min(3600, amount));
        this.toX = Float.isNaN(toX) || Float.isInfinite(toX) ? 0 : toX;
        this.toY = Float.isNaN(toY) || Float.isInfinite(toY) ? 0 : toY;
        this.trigger = WITH_PREVIOUS.equals(trigger) || AFTER_PREVIOUS.equals(trigger) ? trigger
                : ON_CLICK;
        this.duration = Math.max(0, Math.min(60000, duration));
        this.delay = Math.max(0, Math.min(60000, delay));
        this.direction = Transition.FROM_LEFT.equals(direction)
                || Transition.FROM_TOP.equals(direction)
                || Transition.FROM_BOTTOM.equals(direction) ? direction : Transition.FROM_BOTTOM;
        this.delivery = BY_PARAGRAPH.equals(delivery) || BY_WORD.equals(delivery)
                || BY_LETTER.equals(delivery) || TYPEWRITER.equals(delivery) ? delivery
                : ALL_AT_ONCE;
    }

    private static String appearance(String e) {
        String[] known = {FADE, FLY, ZOOM, WIPE, DISSOLVE, MOVE_IN, SCALE, POP};
        for (String k : known) {
            if (k.equals(e)) {
                return e;
            }
        }
        return APPEAR;
    }

    private static String action(String e) {
        String[] known = {MOVE, ROTATE, SCALE, OPACITY, JIGGLE};
        for (String k : known) {
            if (k.equals(e)) {
                return e;
            }
        }
        return PULSE;
    }

    /// An entrance on click.
    ///
    /// #### Parameters
    ///
    /// - `elementId`: the element
    ///
    /// - `effect`: the effect
    ///
    /// #### Returns
    ///
    /// the build
    public static Build entrance(String elementId, String effect) {
        return new Build(elementId, ENTRANCE, effect, ON_CLICK, 500, 0, Transition.FROM_BOTTOM);
    }

    /// This build with another trigger.
    ///
    /// #### Parameters
    ///
    /// - `value`: the trigger
    ///
    /// #### Returns
    ///
    /// the build
    public Build withTrigger(String value) {
        return new Build(elementId, kind, effect, value, duration, delay, direction, amount,
                toX, toY, delivery);
    }

    /// This build of another element, for copies.
    ///
    /// #### Parameters
    ///
    /// - `value`: the element id
    ///
    /// #### Returns
    ///
    /// the build
    public Build withElement(String value) {
        return new Build(value, kind, effect, trigger, duration, delay, direction, amount, toX,
                toY, delivery);
    }

    /// This build after another delay.
    ///
    /// #### Parameters
    ///
    /// - `value`: milliseconds
    ///
    /// #### Returns
    ///
    /// the build
    public Build withDelay(int value) {
        return new Build(elementId, kind, effect, trigger, duration, value, direction, amount,
                toX, toY, delivery);
    }

    /// This build taking another time.
    ///
    /// #### Parameters
    ///
    /// - `value`: milliseconds
    ///
    /// #### Returns
    ///
    /// the build
    public Build withDuration(int value) {
        return new Build(elementId, kind, effect, trigger, value, delay, direction, amount,
                toX, toY, delivery);
    }

    /// This build with another effect of the same kind.
    ///
    /// #### Parameters
    ///
    /// - `value`: the effect
    ///
    /// #### Returns
    ///
    /// the build
    public Build withEffect(String value) {
        return new Build(elementId, kind, value, trigger, duration, delay, direction, amount,
                toX, toY, delivery);
    }

    /// This build delivering its text another way.
    ///
    /// #### Parameters
    ///
    /// - `value`: `ALL_AT_ONCE`, `BY_PARAGRAPH`, `BY_WORD`, `BY_LETTER` or `TYPEWRITER`
    ///
    /// #### Returns
    ///
    /// the build
    public Build withDelivery(String value) {
        return new Build(elementId, kind, effect, trigger, duration, delay, direction, amount,
                toX, toY, value);
    }

    /// True when the text arrives a unit at a time.
    ///
    /// #### Returns
    ///
    /// whether the delivery is anything but all at once
    public boolean isTextDelivery() {
        return !ALL_AT_ONCE.equals(delivery);
    }

    @Override
    public boolean equals(Object o) {
        if (!(o instanceof Build)) {
            return false;
        }
        Build b = (Build) o;
        return elementId.equals(b.elementId) && kind.equals(b.kind) && effect.equals(b.effect)
                && trigger.equals(b.trigger) && duration == b.duration && delay == b.delay
                && direction.equals(b.direction) && same(amount, b.amount) && same(toX, b.toX)
                && same(toY, b.toY) && delivery.equals(b.delivery);
    }

    private static boolean same(float a, float b) {
        return Float.floatToIntBits(a) == Float.floatToIntBits(b);
    }

    @Override
    public int hashCode() {
        return elementId.hashCode() * 31 + kind.hashCode() + effect.hashCode() * 7;
    }
}
