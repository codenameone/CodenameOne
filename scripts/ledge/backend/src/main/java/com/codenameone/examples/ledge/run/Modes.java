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
package com.codenameone.examples.ledge.run;

import com.codename1.backend.ResponseStatusException;
import com.codenameone.examples.ledge.levels.LevelPack;

/// The levels a run can be for, and the periods a board covers.
public final class Modes {
    /// What `StartRunDto.level` says for today's challenge.
    public static final String DAILY = "daily";
    public static final String ALL = "ALL";
    public static final String WEEK = "WEEK";
    public static final String TODAY = "TODAY";
    public static final String FRIENDS = "FRIENDS";

    private Modes() {
    }

    /// `value` as an index into `LevelPack`.
    public static int level(String value) {
        int i = value == null ? -1 : LevelPack.indexOf(value);
        if (i < 0) {
            throw new ResponseStatusException(400, "No such level");
        }
        return i;
    }

    public static String period(String value) {
        if (value == null || value.length() == 0) {
            return ALL;
        }
        String[] all = {ALL, WEEK, TODAY, FRIENDS};
        for (String p : all) {
            if (p.equalsIgnoreCase(value)) {
                return p;
            }
        }
        throw new ResponseStatusException(400, "Period is ALL, WEEK, TODAY or FRIENDS");
    }
}
