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
package com.codenameone.examples.plaza.api;

import com.codename1.annotations.Mapped;
import java.util.List;

/// Everything that makes this network the kind of network it is, as an admin
/// composed it. The app draws every screen from it and the server enforces it;
/// nothing about a post type, a reaction or a feed's order is written in code.
///
/// It is public: the app reads it before anyone signs in, and every reader shares
/// one cached copy. `version` grows by one on each publish, and the app compares it
/// to the one it has to know when to read it again.
///
/// - `relationship` -- `FOLLOW` (one way, like a microblog), `FRIEND` (both ways,
///   asked and accepted), or `OPEN` (no graph: everyone sees everything).
/// - `reactionStyle` -- `SINGLE` (one kind, a like), `SET` (one of `reactions`),
///   or `VOTE` (`up` and `down`, which add to a score).
/// - `comments` -- `OFF`, `FLAT`, or `THREADED` up to `commentDepth` levels.
/// - `layout` -- `LIST`, `CARDS`, `GRID` or `MASONRY`.
/// - `ordering` -- `LATEST`, `TOP` (most reacted in the last `topWindowHours`), or
///   `HOT` (score decayed by age, halving every `hotHalfLifeHours`).
/// - `defaultVisibility` -- what a new post is: `PUBLIC`, `FOLLOWERS` or `FRIENDS`.
/// - `celebrityThreshold` -- above this many followers an author's posts are
///   merged into readers' feeds when read instead of copied into each at posting.
/// - `autoHideReports` -- reports from different people that hide a post until a
///   moderator looks; 0 never hides.
@Mapped
public record NetworkDto(
        long version,
        String name,
        String tagline,
        String preset,
        String relationship,
        boolean groups,
        String groupNoun,
        List<PostTypeDto> postTypes,
        String reactionStyle,
        List<String> reactions,
        String comments,
        int commentDepth,
        boolean reposts,
        boolean saves,
        String layout,
        String ordering,
        int topWindowHours,
        int hotHalfLifeHours,
        String defaultVisibility,
        boolean visibilityChoice,
        int celebrityThreshold,
        List<String> reportReasons,
        int autoHideReports,
        List<String> bannedWords,
        boolean approveNewAccounts,
        int postsPerHour,
        String primaryColor,
        String accentColor,
        int cornerRadius) {
}
