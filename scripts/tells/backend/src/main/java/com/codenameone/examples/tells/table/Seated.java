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
package com.codenameone.examples.tells.table;

import com.codenameone.examples.tells.poker.Bot;

/// Somebody at a table: an account, or a bot standing in for one.
final class Seated {
    /// The account name, or "bot:N" for a bot.
    final String id;
    final String name;
    /// Null for a person.
    final Bot bot;
    int chips;
    /// The table and seat, or -1 once busted.
    int table = -1;
    int seat = -1;
    /// False once the person closed the app: they are folded when their turn
    /// comes, and their chips blind away, as at a real table.
    boolean present = true;
    int handsPlayed;

    Seated(String id, String name, Bot bot, int chips) {
        this.id = id;
        this.name = name;
        this.bot = bot;
        this.chips = chips;
    }

    boolean isBot() {
        return bot != null;
    }
}
