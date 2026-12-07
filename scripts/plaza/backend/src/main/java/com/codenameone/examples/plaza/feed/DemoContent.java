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

import com.codename1.backend.Base64;
import com.codename1.backend.Config;
import com.codename1.backend.ResponseStatusException;
import com.codename1.backend.annotations.Component;
import com.codename1.backend.annotations.PostConstruct;
import com.codenameone.examples.plaza.account.Accounts;
import com.codenameone.examples.plaza.account.DemoAccounts;
import com.codenameone.examples.plaza.account.Preferences;
import com.codenameone.examples.plaza.api.GroupDto;
import com.codenameone.examples.plaza.api.NewCommentDto;
import com.codenameone.examples.plaza.api.MediaUploadDto;
import com.codenameone.examples.plaza.api.NewPostDto;
import com.codenameone.examples.plaza.api.PostDto;
import com.codenameone.examples.plaza.api.PreferencesDto;
import com.codenameone.examples.plaza.api.ProfileDto;
import com.codenameone.examples.plaza.api.ReactDto;
import com.codenameone.examples.plaza.api.RegisterDto;
import com.codenameone.examples.plaza.network.Network;
import com.codenameone.examples.plaza.repository.PostRepository;
import com.codenameone.examples.plaza.social.Social;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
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

    /// Author, text, tags and the photo, a file in demo-photos, or empty.
    private static final String[][] POSTS = {
        {"ava", "Lemon and lavender loaf cooling on the rack. Sourdough number 41 can wait.", "baking,sourdough", "sourdough"},
        {"ben", "Rule of thumb: an index you cannot explain is an index you cannot remove.", "databases", ""},
        {"chloe", "Blue hour over the harbour tonight. No filter needed.", "photography", "travel-harbour"},
        {"dev", "Shipped the first beta to ten friends. Nobody crashed it yet.", "apps,beta", ""},
        {"finn", "Out on the ridge before breakfast. The sign says 50, my legs say no.", "running", "running-jogger"},
        {"ava", "Tuesday ride: 60 km, one flat tyre, zero regrets.", "cycling", "cycling-group"},
        {"ben", "Reading the query plan before blaming the ORM saves an afternoon.", "databases,tips", ""},
        {"member@plaza.example", "Hello Plaza, this is my first post. Meet the office manager.", "hello", "pet-dog"},
        {"chloe", "Film or digital? Today it is film.", "photography,film", "camera-film"},
        {"dev", "Small apps, small teams, short feedback loops.", "apps", ""},
        {"finn", "New shoes arrived. Testing them on the hills tomorrow.", "running,gear", "running-shoes"},
        {"ava", "Puff pastry with pancetta and asparagus. Hotter oven, wet towel for the first ten minutes.", "baking,tips", "baking-rolls"},
        {"member2@plaza.example", "Anyone up for a weekend ride along the coast?", "cycling", "coast-road"},
        {"ben", "Migration scripts belong in version control, always.", "databases", ""},
        {"chloe", "Blue hour on the trestle bridge, third attempt.", "photography", "architecture-bridge"},
        {"dev", "Dark mode shipped. The bug reports are about contrast, naturally.", "apps,design", ""},
        {"finn", "Rest day. Stretching and a very long coffee.", "running,rest", "coffee-beans"},
        {"elena", "Finished a novel on the 7:42 train. Highly recommended commute.", "books", "train-ride"},
        {"ava", "Rye and caraway this weekend, a bold experiment.", "baking", ""},
        {"ben", "Caches are easy. Invalidating them is the work.", "databases,tips", ""},
        {"moderator@plaza.example", "Reminder: be kind, report what is not.", "welcome", ""},
        {"chloe", "Prints are back from the lab: the skyline at sunset looks wonderful.", "photography,film", "city-skyline"},
        {"dev", "Idea: a feed that shows only what your friends actually wrote.", "apps,ideas", ""},
        {"finn", "Half marathon registration is open. I have signed up, rain or not.", "running", "running-trail"},
        {"member@plaza.example", "Coffee first, then code.", "coffee", "coffee-cup"},
        {"ava", "Lunch for the neighbours: pear, walnut and lettuce salad. Recipe in the comments.", "baking,recipes", "food-plate"},
        {"elena", "A quiet Sunday and a very long list of books.", "books", "interior-shelf"},
        {"ben", "Learned today that NULL is not equal to NULL. Again.", "databases", ""},
        {"member2@plaza.example", "Tailwind on the Sea Cliff Bridge road. Best ride of the month.", "cycling", "coast-cliffs"},
        {"admin@plaza.example", "Welcome to Plaza. Look around, post something, say hello.", "welcome", "mountains-lake"},
        {"elena", "Sunset ridge walk, back before dark.", "hiking", "hiking-trail"},
        {"ben", "A cafe with good light and decent wifi is a rare combination.", "coffee", "interior-cafe"},
        {"chloe", "Concrete, light and one good afternoon.", "photography,architecture", "architecture-modern"},
        {"ava", "Pasta night for six. The wine was the hard part.", "recipes,food", "recipe-pasta"},
        {"member2@plaza.example", "Spotted on the way to the market: a red commuter I would happily take home.", "cycling", "bike-gear"},
        {"dev", "The white bike got me through the whole commute today. Boring and reliable wins.", "cycling,tips", "bike-workshop"},
        {"finn", "Foggy morning trail, nobody else out.", "running,trail", "hiking-forest"},
        {"member@plaza.example", "Snowline above the lake. Worth the climb.", "hiking,mountains", "mountains-peak"},
        {"member2@plaza.example", "Found an old photo of my school friends. Same grins.", "friends", "friends-picnic"},
        {"ava", "The holiday table is set: dates, pomegranate, spiced cookies.", "baking,food", "party-lights"},
        {"chloe", "Sleeping on the job again.", "pets", "pet-cat"},
        {"dev", "Edinburgh by bike: hills, cobbles, no regrets.", "cycling,travel", "cycling-road"},
        {"chloe", "Johnson Street Bridge from underneath.", "photography,city", "city-street"},
    };

    /// The pictures of [#POSTS], files under demo-photos with their size in
    /// pixels. They are CC0, see demo-photos/PROVENANCE.md.
    private static final String[][] PHOTOS = {
        {"architecture-bridge", "1080", "720"},
        {"architecture-modern", "720", "1080"},
        {"baking-rolls", "1080", "720"},
        {"bike-gear", "1080", "840"},
        {"bike-workshop", "1080", "709"},
        {"camera-film", "1080", "840"},
        {"city-skyline", "1080", "721"},
        {"city-street", "540", "960"},
        {"coast-cliffs", "768", "960"},
        {"coast-road", "1080", "608"},
        {"coffee-beans", "810", "1080"},
        {"coffee-cup", "1080", "851"},
        {"cycling-group", "1080", "720"},
        {"cycling-road", "1080", "782"},
        {"food-plate", "1080", "1044"},
        {"friends-picnic", "1080", "718"},
        {"hiking-forest", "720", "1080"},
        {"hiking-trail", "1080", "720"},
        {"interior-cafe", "720", "1080"},
        {"interior-shelf", "720", "1080"},
        {"mountains-lake", "1080", "810"},
        {"mountains-peak", "717", "1080"},
        {"party-lights", "569", "840"},
        {"pet-cat", "717", "1080"},
        {"pet-dog", "1080", "864"},
        {"recipe-pasta", "726", "1080"},
        {"running-jogger", "1080", "721"},
        {"running-shoes", "1080", "1080"},
        {"running-trail", "1080", "720"},
        {"sourdough", "1080", "864"},
        {"train-ride", "1080", "720"},
        {"travel-harbour", "1080", "720"},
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
            ids.add(post(type, iter, POSTS[iter]));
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
            {"admin", "ava"}, {"admin", "ben"}, {"admin", "chloe"}, {"admin", "dev"},
            {"admin", "finn"}, {"admin", "member"}, {"admin", "member2"},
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

    private String post(String type, int index, String[] row) throws IOException {
        List<String> tags = new ArrayList<String>(Arrays.asList(row[2].split(",")));
        List<String> media = new ArrayList<String>();
        if (row[3].length() > 0) {
            media.add(photo(name(row[0]), row[3]));
        }
        PostDto made = posts.publish(name(row[0]), new NewPostDto(type, "", row[1], "", tags,
                media, "", "", ""));
        return made.id();
    }

    /// Stores the demo photo named by `file` as an upload of `owner` and answers the media id.
    private String photo(String owner, String file) throws IOException {
        String[] size = null;
        for (int iter = 0; iter < PHOTOS.length; iter++) {
            if (PHOTOS[iter][0].equals(file)) {
                size = PHOTOS[iter];
            }
        }
        if (size == null) {
            throw new IOException("No demo photo " + file);
        }
        // getResourceAsStream, not getResource: the compiled backend's class
        // library has no URLs for resources.
        InputStream in = DemoContent.class.getResourceAsStream("/demo-photos/" + file + ".jpg");
        if (in == null) {
            throw new IOException("Missing demo photo " + file);
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            byte[] chunk = new byte[16384];
            int read = in.read(chunk);
            while (read >= 0) {
                out.write(chunk, 0, read);
                read = in.read(chunk);
            }
        } finally {
            in.close();
        }
        return posts.upload(owner, new MediaUploadDto("image/jpeg", Base64.encode(out.toByteArray()),
                Integer.parseInt(size[1]), Integer.parseInt(size[2]))).id();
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
