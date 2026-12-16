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
package com.codenameone.examples.plaza.feed;

import com.codename1.backend.Config;
import com.codename1.backend.ResponseStatusException;
import com.codename1.backend.annotations.Component;
import com.codename1.backend.annotations.Scheduled;
import com.codenameone.examples.plaza.api.NetworkDto;
import com.codenameone.examples.plaza.api.NewCommentDto;
import com.codenameone.examples.plaza.api.NewPostDto;
import com.codenameone.examples.plaza.api.ReactDto;
import com.codenameone.examples.plaza.domain.Post;
import com.codenameone.examples.plaza.live.LiveHub;
import com.codenameone.examples.plaza.network.Network;
import com.codenameone.examples.plaza.domain.Reaction;
import com.codenameone.examples.plaza.repository.PostRepository;
import com.codenameone.examples.plaza.repository.ReactionRepository;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/// The demonstration people, awake: on a development server they like, answer
/// and repost the posts of whoever has the app open, a few seconds apart, so a
/// demo shows what a lively network feels like -- notices arriving, counts
/// moving -- without a second phone.
///
/// Everything goes through [Posts], so each act is the real one, with its
/// notice, its live frame and its counter. It does nothing on a production
/// profile and nothing while nobody is connected.
@Component
public class DemoCrowd {
    private static final String[] CROWD = {"ava", "ben", "chloe", "dev", "finn"};

    private static final String[] ANSWERS = {
        "This made my day!",
        "Wow, where is this?",
        "Saving this one.",
        "Okay, now I want to go.",
        "Following for more like this.",
        "You have to show me next time.",
        "Brilliant.",
        "How did you get that shot?",
    };

    /// What each tick does, in turn: mostly likes, an answer every few, a
    /// repost now and then.
    private static final char[] ACTS = {'L', 'L', 'C', 'L', 'R', 'L', 'C', 'L'};

    private final Posts posts;
    private final PostRepository postRows;
    private final LiveHub live;
    private final ReactionRepository reactions;
    private final Network network;
    private final Config config;
    private int tick;

    public DemoCrowd(Posts posts, PostRepository postRows, LiveHub live,
            ReactionRepository reactions, Network network, Config config) {
        this.reactions = reactions;
        this.posts = posts;
        this.postRows = postRows;
        this.live = live;
        this.network = network;
        this.config = config;
    }

    @Scheduled(fixedDelay = 2600, initialDelay = 8000, lock = "plaza-demo-crowd")
    public void act() throws IOException {
        if (!config.isDevelopmentProfile()) {
            return;
        }
        List<String> online = live.online();
        if (online.isEmpty()) {
            return;
        }
        String target = online.get(tick % online.size());
        List<Post> theirs = postRows.findTop50ByAuthorAndStateAndIdLessThanOrderByIdDesc(target, Access.LIVE, "g");
        if (theirs.isEmpty()) {
            tick++;
            return;
        }
        int step = tick++;
        // Newest posts first, so what the member sees at the top of the feed
        // is what lights up.
        Post post = theirs.get((step / ACTS.length) % Math.min(3, theirs.size()));
        String who = CROWD[step % CROWD.length] + "@plaza.example";
        NetworkDto cfg = network.current();
        try {
            switch (ACTS[step % ACTS.length]) {
                case 'C':
                    if (!"OFF".equals(cfg.comments())) {
                        posts.comment(who, post.getId(),
                                new NewCommentDto("", ANSWERS[(step / 2) % ANSWERS.length]));
                        break;
                    }
                    like(theirs, cfg);
                    break;
                case 'R':
                    // Once a post: a crowd sharing one post over and over
                    // filled the network's newest posts with copies of it.
                    if (cfg.reposts() && post.getRepostOf().length() == 0 && post.getReposts() == 0) {
                        posts.publish(who, new NewPostDto(cfg.postTypes().get(0).id(), "", "", "",
                                new ArrayList<String>(), new ArrayList<String>(), "", "",
                                post.getId()));
                        break;
                    }
                    like(theirs, cfg);
                    break;
                default:
                    like(theirs, cfg);
                    break;
            }
        } catch (ResponseStatusException refused) {
            // Already done, or not this person's to do (a private account):
            // the next tick picks someone else.
        }
    }

    /// A like from someone who has not liked it yet, on the newest post that
    /// still has such a someone: a like that is already there would change
    /// nothing anybody can see.
    private void like(List<Post> theirs, NetworkDto cfg) throws IOException {
        List<String> kinds = cfg.reactions();
        String kind = kinds == null || kinds.isEmpty() ? "like" : kinds.get(0);
        for (int post = 0; post < Math.min(6, theirs.size()); post++) {
            String id = theirs.get(post).getId();
            for (int person = 0; person < CROWD.length; person++) {
                String who = CROWD[(tick + person) % CROWD.length] + "@plaza.example";
                if (reactions.findById(Reaction.key(id, who, kind)) == null) {
                    posts.react(who, id, new ReactDto(kind, true));
                    return;
                }
            }
        }
    }
}
