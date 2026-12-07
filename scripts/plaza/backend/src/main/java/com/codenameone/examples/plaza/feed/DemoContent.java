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
import com.codename1.backend.annotations.PostConstruct;
import com.codenameone.examples.plaza.account.Accounts;
import com.codenameone.examples.plaza.account.DemoAccounts;
import com.codenameone.examples.plaza.account.Preferences;
import com.codenameone.examples.plaza.api.GroupDto;
import com.codenameone.examples.plaza.api.NewCommentDto;
import com.codenameone.examples.plaza.api.NewPostDto;
import com.codenameone.examples.plaza.api.PostDto;
import com.codenameone.examples.plaza.api.PreferencesDto;
import com.codenameone.examples.plaza.api.ProfileDto;
import com.codenameone.examples.plaza.api.ReactDto;
import com.codenameone.examples.plaza.api.RegisterDto;
import com.codenameone.examples.plaza.network.Network;
import com.codenameone.examples.plaza.repository.PostRepository;
import com.codenameone.examples.plaza.social.Social;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/// People, follows, groups and posts for a development server, so the feeds
/// have something in them straight after a checkout.
///
/// Runs when the profile is a development one and there is not one post yet,
/// after [DemoAccounts]. Everything goes through the services a client reaches,
/// so the inboxes and counters are the real ones. Nothing here is random: the
/// same start gives the same network, with ids and times that differ.
@Component
public class DemoContent {
    private static final String[][] PEOPLE = {
        {"ava", "Ava Chen", "Cyclist and amateur baker. Mornings are for sourdough."},
        {"ben", "Ben Okafor", "Backend engineer. Opinions on database indexes."},
        {"chloe", "Chloe Martin", "Photographer chasing the last light."},
        {"dev", "Dev Patel", "Building small apps for small teams."},
        {"elena", "Elena Rossi", "Private account. Books, trains and long walks."},
        {"finn", "Finn Larsen", "Runner. Slowly getting faster."},
    };

    private static final String[][] POSTS = {
        {"ava", "Sourdough number 40 is out of the oven and the crumb is finally open.", "baking,sourdough"},
        {"ben", "Rule of thumb: an index you cannot explain is an index you cannot remove.", "databases"},
        {"chloe", "Blue hour over the harbour tonight. No filter needed.", "photography"},
        {"dev", "Shipped the first beta to ten friends. Nobody crashed it yet.", "apps,beta"},
        {"finn", "Ten kilometres before breakfast. Legs say no, heart says again.", "running"},
        {"ava", "Tuesday ride: 60 km, one flat tyre, zero regrets.", "cycling"},
        {"ben", "Reading the query plan before blaming the ORM saves an afternoon.", "databases,tips"},
        {"member@plaza.example", "Hello Plaza, this is my first post.", "hello"},
        {"chloe", "Film or digital? Today it is film.", "photography,film"},
        {"dev", "Small apps, small teams, short feedback loops.", "apps"},
        {"finn", "New shoes arrived. Testing them on the hills tomorrow.", "running,gear"},
        {"ava", "Scoring tip: a hotter oven and a wet towel for the first ten minutes.", "baking,tips"},
        {"member2@plaza.example", "Anyone up for a weekend ride along the coast?", "cycling"},
        {"ben", "Migration scripts belong in version control, always.", "databases"},
        {"chloe", "Golden hour on the old bridge, third attempt.", "photography"},
        {"dev", "Dark mode shipped. The bug reports are about contrast, naturally.", "apps,design"},
        {"finn", "Rest day. Stretching and a very long coffee.", "running,rest"},
        {"elena", "Finished a novel on the 7:42 train. Highly recommended commute.", "books"},
        {"ava", "Rye and caraway this weekend, a bold experiment.", "baking"},
        {"ben", "Caches are easy. Invalidating them is the work.", "databases,tips"},
        {"moderator@plaza.example", "Reminder: be kind, report what is not.", "welcome"},
        {"chloe", "Prints are back from the lab and they look wonderful.", "photography,film"},
        {"dev", "Idea: a feed that shows only what your friends actually wrote.", "apps,ideas"},
        {"finn", "Half marathon registration is open. I have signed up.", "running"},
        {"member@plaza.example", "Coffee first, then code.", "coffee"},
        {"ava", "Cinnamon rolls for the neighbours. Recipe in the comments.", "baking"},
        {"elena", "A quiet Sunday and a very long list of books.", "books"},
        {"ben", "Learned today that NULL is not equal to NULL. Again.", "databases"},
        {"member2@plaza.example", "Tailwind on the coast road. Best ride of the month.", "cycling"},
        {"admin@plaza.example", "Welcome to Plaza. Look around, post something, say hello.", "welcome"},
    };

    private final Accounts accounts;
    private final Preferences preferences;
    private final Posts posts;
    private final Social social;
    private final Network network;
    private final PostRepository postRows;
    private final Config config;

    public DemoContent(DemoAccounts demoAccounts, Accounts accounts, Preferences preferences,
            Posts posts, Social social, Network network, PostRepository postRows,
            Config config) {
        this.accounts = accounts;
        this.preferences = preferences;
        this.posts = posts;
        this.social = social;
        this.network = network;
        this.postRows = postRows;
        this.config = config;
    }

    /// Runs once, when the server starts.
    @PostConstruct
    public void seed() throws IOException {
        if (!config.isDevelopmentProfile() || postRows.count() > 0) {
            return;
        }
        for (int iter = 0; iter < PEOPLE.length; iter++) {
            person(PEOPLE[iter]);
        }
        follows();
        groups();
        List<String> ids = new ArrayList<String>();
        String type = network.current().postTypes().get(0).id();
        for (int iter = 0; iter < POSTS.length; iter++) {
            ids.add(post(type, POSTS[iter]));
        }
        talk(ids);
    }

    private static String name(String short1) {
        return short1.indexOf('@') > 0 ? short1 : short1 + "@plaza.example";
    }

    private void person(String[] row) throws IOException {
        String username = name(row[0]);
        if (accounts.exists(username)) {
            return;
        }
        accounts.register(new RegisterDto(username, "plaza-demo", row[1], "+15550120"));
        accounts.markPhoneVerified(username);
        accounts.saveProfile(username, new ProfileDto(row[1], row[2], "", ""));
        if ("elena".equals(row[0])) {
            PreferencesDto now = preferences.get(username);
            preferences.save(username, new PreferencesDto(now.language(), now.theme(),
                    now.notifyReplies(), now.notifyReactions(), now.notifyFollows(),
                    now.notifyMentions(), true, now.showSensitive()));
        }
    }

    private void follows() throws IOException {
        String[][] pairs = {
            {"member", "ava"}, {"member", "ben"}, {"member", "chloe"}, {"member", "elena"},
            {"member2", "ava"}, {"member2", "finn"}, {"member2", "member"},
            {"ava", "chloe"}, {"ava", "finn"}, {"ben", "dev"}, {"dev", "ben"}, {"dev", "ava"},
            {"chloe", "ava"}, {"finn", "member2"}, {"finn", "ava"}, {"moderator", "member"},
        };
        for (int iter = 0; iter < pairs.length; iter++) {
            social.follow(name(pairs[iter][0]), name(pairs[iter][1]));
        }
        // Elena is private: Dev asks, she lets Ava in, Member's request waits.
        social.follow(name("ava"), name("elena"));
        social.accept(name("elena"), name("ava"));
    }

    private void groups() throws IOException {
        GroupDto riders = social.makeGroup(name("ava"), "Weekend riders",
                "Routes, repairs and coffee stops.");
        social.enter(riders.id(), name("member2"));
        social.enter(riders.id(), name("finn"));
        GroupDto shooters = social.makeGroup(name("chloe"), "Photo walks",
                "Cameras out, phones welcome.");
        social.enter(shooters.id(), name("member"));
        social.enter(shooters.id(), name("ava"));
    }

    private String post(String type, String[] row) throws IOException {
        List<String> tags = new ArrayList<String>(Arrays.asList(row[2].split(",")));
        PostDto made = posts.publish(name(row[0]), new NewPostDto(type, "", row[1], "", tags,
                new ArrayList<String>(), "", "", ""));
        return made.id();
    }

    private void talk(List<String> ids) throws IOException {
        String[] likers = {"member", "member2", "ava", "ben", "chloe", "dev", "finn"};
        for (int iter = 0; iter < ids.size(); iter += 2) {
            for (int liker = 0; liker <= iter % 5; liker++) {
                String who = name(likers[(iter + liker) % likers.length]);
                if (!name(POSTS[iter][0]).equals(who)) {
                    try {
                        posts.react(who, ids.get(iter), new ReactDto("like", true));
                    } catch (ResponseStatusException cannotSee) {
                        // A private author's post is not the reader's to like.
                        continue;
                    }
                }
            }
        }
        posts.comment(name("member"), ids.get(0), new NewCommentDto("", "Looks fantastic!"));
        posts.comment(name("ben"), ids.get(0), new NewCommentDto("", "Recipe please."));
        posts.comment(name("member2"), ids.get(5), new NewCommentDto("", "Next time I am coming."));
        posts.comment(name("dev"), ids.get(2), new NewCommentDto("", "Stunning colours."));
        posts.comment(name("ava"), ids.get(12), new NewCommentDto("", "Count me in."));
    }
}
