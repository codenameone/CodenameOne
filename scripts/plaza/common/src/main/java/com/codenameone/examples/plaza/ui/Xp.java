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
package com.codenameone.examples.plaza.ui;

import com.codename1.io.Preferences;
import com.codenameone.examples.plaza.api.UserDto;
import com.codenameone.examples.plaza.net.Session;
import java.util.ArrayList;
import java.util.List;

/// Points for taking part, and the levels they add up to.
///
/// Giving counts and so does being answered: a like given is worth a point, an
/// answer written five, and what others do to the reader's posts is worth more,
/// because that is the network working. The points live on this device, per
/// account; a product would keep them on the server with the badges.
public final class Xp {
    public interface Listener {
        /// @param gained the points just earned
        /// @param levelled whether they took the reader to a new level
        void changed(int gained, boolean levelled);
    }

    /// The points at which each level starts, and its name.
    private static final int[] LEVELS = {0, 25, 60, 110, 180, 280, 420, 600};
    private static final String[] NAMES = {"Newcomer", "Regular", "Rising", "Connector", "Star",
        "Trendsetter", "Icon", "Legend"};

    public static final int LIKE_GIVEN = 1;
    public static final int REPOST_GIVEN = 3;
    public static final int ANSWER_GIVEN = 5;
    public static final int POST_WRITTEN = 10;
    public static final int LIKE_RECEIVED = 2;
    public static final int ANSWER_RECEIVED = 5;
    public static final int REPOST_RECEIVED = 8;

    private static final List<Listener> LISTENERS = new ArrayList<Listener>();

    private Xp() {
    }

    public static void listen(Listener listener) {
        if (!LISTENERS.contains(listener)) {
            LISTENERS.add(listener);
        }
    }

    public static void forget(Listener listener) {
        LISTENERS.remove(listener);
    }

    private static String key() {
        UserDto me = Session.user();
        return "plaza-points-" + (me == null ? "" : me.username());
    }

    public static int points() {
        return Preferences.get(key(), 0);
    }

    public static void earn(int gained) {
        if (gained <= 0 || Session.user() == null) {
            return;
        }
        int before = points();
        int after = before + gained;
        Preferences.set(key(), after);
        boolean levelled = level(after) > level(before);
        for (Listener listener : new ArrayList<Listener>(LISTENERS)) {
            listener.changed(gained, levelled);
        }
    }

    /// The level `points` reach, from 1.
    public static int level(int points) {
        int level = 1;
        for (int iter = 1; iter < LEVELS.length; iter++) {
            if (points >= LEVELS[iter]) {
                level = iter + 1;
            }
        }
        return level;
    }

    public static String name(int level) {
        return Lang.tr(NAMES[Math.max(0, Math.min(NAMES.length, level) - 1)]);
    }

    /// Where `points` are between the start of their level and the next, from 0
    /// to 1; 1 at the top level.
    public static float progress(int points) {
        int level = level(points);
        if (level >= LEVELS.length) {
            return 1f;
        }
        int from = LEVELS[level - 1];
        int to = LEVELS[level];
        return (points - from) / (float) (to - from);
    }

    /// The points the next level starts at, or the current total at the top.
    public static int next(int points) {
        int level = level(points);
        return level >= LEVELS.length ? points : LEVELS[level];
    }
}
