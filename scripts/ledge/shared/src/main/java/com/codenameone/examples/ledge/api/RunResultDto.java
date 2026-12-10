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

/// What the server made of a run.
///
/// - `accepted`: false if the replay disagreed with the client or did not finish
/// - `flagged`: the run was filed for a moderator to look at
/// - `newBest`: the score beat the player's best on this level
/// - `score`: the replayed score
/// - `ticks`: the replayed time
/// - `stars`: 0 to 3
/// - `best`: the player's best on the level after this run
/// - `rank`: the player's place on the level's all-time board, 0 if unranked
/// - `coinsEarned`: coins added to the wallet
/// - `message`: a line for the result screen
@Mapped
public record RunResultDto(boolean accepted, boolean flagged, boolean newBest, long score, int ticks, int stars, long best, int rank, int coinsEarned, String message) {
}
