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
package com.codenameone.examples.tells.play;

import com.codenameone.examples.tells.poker.Personality;
import com.codenameone.examples.tells.poker.SeededRandom;

/// The characters at the table. Every opponent is one of these: a name, a
/// way of playing, a look the view paints, and a mouth.
///
/// They are original characters, and the humor is theirs: what they say
/// follows what just happened to them, so a bad beat, a fold to a min-raise
/// and a fifth straight shove each get the line they deserve.
public final class Cast {
    /// One character.
    public static final class Character {
        public final String name;
        public final Personality style;
        /// Skin, then the hat or hair, then the jacket: the portrait's colors.
        public final int skin;
        public final int hat;
        public final int jacket;
        /// 0 none, 1 fedora, 2 cowboy hat, 3 curlers, 4 top hat, 5 beanie.
        public final int headwear;
        /// 0 none, 1 mustache, 2 sunglasses, 3 monocle, 4 cigar.
        public final int prop;

        Character(String name, Personality style, int skin, int hat, int jacket, int headwear, int prop) {
            this.name = name;
            this.style = style;
            this.skin = skin;
            this.hat = hat;
            this.jacket = jacket;
            this.headwear = headwear;
            this.prop = prop;
        }

        /// True for the one who smokes. The view puts the smoke where his
        /// cigar is.
        public boolean smokes() {
            return prop == 4;
        }
    }

    /// Cigar Sal always sits at the table: somebody has to be the smoke.
    public static final Character SAL = new Character("Cigar Sal", Personality.SHARK,
            0xffc98f6b, 0xff1c1d22, 0xff4a1e2a, 1, 4);

    private static final Character[] OTHERS = {
        new Character("Grandma Bluff", Personality.MANIAC, 0xfff0cdb2, 0xffdfe1e6, 0xff4b3a6b, 3, 0),
        new Character("Lucky Lou", Personality.CALLING_STATION, 0xffbf8462, 0xff2b2b2b, 0xff1f4d3a, 5, 0),
        new Character("The Accountant", Personality.ROCK, 0xffe6c09f, 0xff2a2623, 0xff2c3442, 0, 3),
        new Character("Disco Dave", Personality.MANIAC, 0xff8a5a3e, 0xff141414, 0xff7a5a22, 0, 2),
        new Character("Slow-Roll Rhonda", Personality.SHARK, 0xffeec4a4, 0xff7a2a24, 0xff1d2b4f, 2, 0),
        new Character("Captain Fold", Personality.ROCK, 0xffd9ab8a, 0xff171c28, 0xff1b2436, 4, 1),
        new Character("Professor Tilt", Personality.CALLING_STATION, 0xffe0b493, 0xffa9abb0, 0xff4e3b2a, 0, 1),
        new Character("Moneybags Mo", Personality.SHARK, 0xffa8704f, 0xff101010, 0xff17402f, 4, 2),
    };

    private Cast() {
    }

    /// The opponents for a table of `seats`: Sal and a seeded draw of the
    /// rest, so a daily table is the same table for everybody.
    public static Character[] table(int seats, SeededRandom random) {
        Character[] pool = OTHERS.clone();
        for (int i = pool.length - 1; i > 0; i--) {
            int j = random.nextInt(i + 1);
            Character t = pool[i];
            pool[i] = pool[j];
            pool[j] = t;
        }
        Character[] out = new Character[seats];
        int next = 0;
        for (int i = 1; i < seats; i++) {
            // Sal sits two to your left, where his smoke drifts across the
            // table toward you.
            out[i] = i == 2 ? SAL : pool[next++];
        }
        return out;
    }

    /// The character for a name from the server, so an online bot gets a
    /// face; a person gets a look made from their name.
    public static Character byName(String name, boolean bot) {
        if (bot) {
            if (SAL.name.equals(name)) {
                return SAL;
            }
            for (Character c : OTHERS) {
                if (name != null && name.startsWith(c.name)) {
                    return c;
                }
            }
        }
        int h = name == null ? 0 : name.hashCode();
        int[] skins = {0xfff0cdb2, 0xffd9ab8a, 0xffbf8462, 0xff8a5a3e, 0xffe6c09f, 0xff6e4630};
        int[] jackets = {0xff1d2b4f, 0xff4a1e2a, 0xff1f4d3a, 0xff2c3442, 0xff4b3a6b, 0xff4e3b2a};
        return new Character(name == null ? "?" : name, Personality.CALLING_STATION,
                skins[(h >>> 3) % skins.length], 0xff1c1a18, jackets[(h >>> 7) % jackets.length],
                (h >>> 11) % 6, (h >>> 13) % 4);
    }

    // ---- the mouths --------------------------------------------------------

    /// Things to say. Each moment has lines, and a character says one of them
    /// only sometimes, so the table does not narrate every chip.
    static final String[] WON_BIG = {
        "Read 'em and weep!", "That's what we in the business call 'money'.",
        "I'd like to thank my mother, and also your chips.", "Ship it!",
        "Was that a tell or are you just happy to see me?"
    };
    static final String[] LOST_BIG = {
        "I've been robbed!", "The river hates me personally.", "I'm calling my lawyer.",
        "That card had no business being there.", "I'm not mad. I'm writing it down."
    };
    static final String[] FOLDED = {
        "Too rich for my blood.", "I fold. Strategically.", "Nope.",
        "I was going to win that, but I'm feeling generous.", "These cards were born tired."
    };
    static final String[] SHOVED = {
        "All of it. Every chip.", "I'm all in, and I regret nothing!", "Let's dance.",
        "Mama needs a new pair of shoes."
    };
    static final String[] SAL_SMOKES = {
        "*puff* Nice hand you got there. Shame if somethin' happened to it.",
        "*puff* Kid, your face is talkin'.", "*puff* I've seen better bluffs at a funeral.",
        "*puff* Don't mind the smoke. Mind the river."
    };
    static final String[] YOU_SHOVED = {
        "Bold. Very bold. Possibly stupid.", "Somebody had their coffee.",
        "Is this a cry for help?"
    };
    static final String[] YOU_FOLDED_SMALL = {
        "You folded to a min-raise? Brave.", "Fold city, population: you.",
        "Somebody's playing scared."
    };
    static final String[] YOU_REBOUGHT = {
        "Back for more? I like you.", "The ATM is that way. Oh, you found it.",
        "Fresh chips! Fresh victim!"
    };
    static final String[] YOU_BUSTED = {
        "Don't let the door hit your empty wallet.", "Thanks for the donation!",
        "Come back when you've got chips. Or a poker face."
    };
}
