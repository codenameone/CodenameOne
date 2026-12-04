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
package com.codenameone.examples.ledge.api;

import com.codename1.annotations.Mapped;
import java.util.List;

/// The signed-in player.
///
/// - `username`: the account
/// - `displayName`: the name shown
/// - `coins`: the wallet
/// - `progress`: stars per level in `LevelPack` order, one digit each
/// - `bestDaily`: the best daily score
/// - `runs`: verified runs
/// - `admin`: may open the console
/// - `suspended`: may not submit runs
/// - `flagged`: has a run waiting for a moderator
/// - `scarf`: the scarf worn
/// - `owned`: shop items owned
@Mapped
public record PlayerDto(String username, String displayName, int coins, String progress, long bestDaily, int runs, boolean admin, boolean suspended, boolean flagged, String scarf, List<String> owned) {
}
