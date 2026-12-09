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
package com.codenameone.examples.plaza.network;

import com.codenameone.examples.plaza.api.NetworkDto;
import com.codenameone.examples.plaza.api.PostTypeDto;
import com.codenameone.examples.plaza.api.PresetDto;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/// The ready-made networks an admin starts from. Each is only a set of
/// settings: picking one and publishing it is all that turns a microblog into
/// a forum, and every one of them can be edited further from there.
public final class Presets {
    public static final String MICROBLOG = "microblog";
    public static final String FRIENDS = "friends";
    public static final String PINBOARD = "pinboard";
    public static final String FORUM = "forum";

    private static final List<String> NO_WORDS = Collections.emptyList();
    private static final List<String> REASONS = Collections.unmodifiableList(Arrays.asList(
            "spam", "harassment", "hate", "violence", "nudity", "misinformation", "other"));

    private Presets() {
    }

    /// Every preset, in the order the admin console offers them.
    public static List<PresetDto> all() {
        List<PresetDto> out = new ArrayList<>();
        out.add(new PresetDto(MICROBLOG, "Microblog",
                "Short public posts, one-way following, likes and reposts.", microblog()));
        out.add(new PresetDto(FRIENDS, "Friends",
                "Mutual friendships, posts for friends, a set of reactions and threads.",
                friends()));
        out.add(new PresetDto(PINBOARD, "Pin board",
                "Pictures on boards, laid out as a masonry wall, ordered by what is hot.",
                pinboard()));
        out.add(new PresetDto(FORUM, "Forum",
                "Titled threads in spaces, voted up and down, with deep replies.", forum()));
        return out;
    }

    /// The preset with this id, or null.
    public static NetworkDto named(String id) {
        for (PresetDto preset : all()) {
            if (preset.id().equals(id)) {
                return preset.network();
            }
        }
        return null;
    }

    /// The network a new installation starts as.
    public static NetworkDto initial() {
        return microblog();
    }

    static NetworkDto microblog() {
        return new NetworkDto(0L, "Plaza", "What is happening now", MICROBLOG, "FOLLOW",
                false, "group", types(
                        new PostTypeDto("post", "Post", "edit", false, true, 280, 4, true, true,
                                true, false, false),
                        announcement()),
                "SINGLE", list("like"), "FLAT", 1, true, true, "LIST", "LATEST", 24, 12,
                "PUBLIC", false, 1000, REASONS, 3, NO_WORDS, false, 30, "#1d6fe0", "#e0461d",
                12);
    }

    static NetworkDto friends() {
        return new NetworkDto(0L, "Plaza", "Keep up with your friends", FRIENDS, "FRIEND",
                true, "group", types(
                        new PostTypeDto("status", "Update", "chat", false, true, 5000, 10, true,
                                true, false, false, false),
                        announcement()),
                "SET", list("like", "love", "haha", "wow", "sad"), "THREADED", 2, true, true,
                "CARDS", "LATEST", 24, 12, "FRIENDS", true, 5000, REASONS, 3, NO_WORDS, false,
                20, "#3b5bdb", "#f03e3e", 14);
    }

    static NetworkDto pinboard() {
        return new NetworkDto(0L, "Plaza", "Ideas worth keeping", PINBOARD, "FOLLOW", true,
                "board", types(
                        new PostTypeDto("pin", "Pin", "push_pin", true, true, 500, 1, false, true,
                                true, true, false)),
                "SINGLE", list("like"), "FLAT", 1, false, true, "MASONRY", "HOT", 72, 24,
                "PUBLIC", false, 2000, REASONS, 3, NO_WORDS, false, 60, "#c92a2a", "#212529",
                16);
    }

    static NetworkDto forum() {
        return new NetworkDto(0L, "Plaza", "Ask, answer, discuss", FORUM, "OPEN", true,
                "space", types(
                        new PostTypeDto("thread", "Thread", "forum", true, true, 20000, 4, false,
                                true, true, false, false),
                        announcement()),
                "VOTE", list("up", "down"), "THREADED", 6, false, true, "LIST", "HOT", 24, 12,
                "PUBLIC", false, 1000000, REASONS, 3, NO_WORDS, false, 20, "#2b8a3e", "#e67700",
                8);
    }

    private static PostTypeDto announcement() {
        return new PostTypeDto("announcement", "Announcement", "campaign", true, true, 2000, 1,
                false, true, false, false, true);
    }

    private static List<PostTypeDto> types(PostTypeDto... types) {
        return Collections.unmodifiableList(Arrays.asList(types));
    }

    private static List<String> list(String... values) {
        return Collections.unmodifiableList(Arrays.asList(values));
    }
}
