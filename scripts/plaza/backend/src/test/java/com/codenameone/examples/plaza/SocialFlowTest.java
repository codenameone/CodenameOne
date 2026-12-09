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
package com.codenameone.examples.plaza;

import com.codename1.backend.Json;
import com.codename1.backend.annotations.Autowired;
import com.codename1.backend.test.BackendTest;
import com.codename1.backend.test.MockMvc;
import com.codename1.backend.test.MockRequestBuilder;
import com.codenameone.examples.plaza.account.Accounts;
import com.codenameone.examples.plaza.network.Presets;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static com.codename1.backend.test.MockMvcRequestBuilders.get;
import static com.codename1.backend.test.MockMvcRequestBuilders.post;
import static com.codename1.backend.test.MockMvcRequestBuilders.put;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Following, requests, friends, the celebrity merge, groups and notices,
/// through the HTTP API.
@BackendTest
class SocialFlowTest {
    @Autowired
    private MockMvc mvc;

    @Autowired
    private Accounts accounts;

    private void network(String preset) throws Exception {
        Calls.json(mvc, People.asAdmin(Calls.body(post("/api/admin/network"),
                Json.write(Presets.named(preset))), "social-admin"));
    }

    private String text(MockRequestBuilder request) throws Exception {
        return mvc.perform(request).andReturn().getResponse().getContentAsString();
    }

    private String publish(String who, String json) throws Exception {
        Map made = Calls.json(mvc, People.asMember(Calls.body(post("/api/posts"), json), who));
        return (String) made.get("id");
    }

    private String home(String who) throws Exception {
        return text(People.asMember(get("/api/feed/home"), who));
    }

    private Map card(String viewer, String username) throws Exception {
        return Calls.json(mvc, People.asMember(get("/api/people/" + username), viewer));
    }

    private Map act(String who, String action, String target) throws Exception {
        return Calls.json(mvc, People.asMember(post("/api/people/" + target + "/" + action), who));
    }

    private static final String NOTE = "{\"type\":\"post\",\"text\":\"note\"}";

    @Test
    void aRepostReachesTheReposterFollowersButNotTheOriginalAuthor() throws Exception {
        network("microblog");
        String author = People.member(accounts, "sf-original");
        String sharer = People.member(accounts, "sf-sharer");
        String fan = People.member(accounts, "sf-sharer-fan");
        act(author, "follow", sharer);
        act(fan, "follow", sharer);
        String original = publish(author, NOTE);
        String repost = publish(sharer, "{\"type\":\"post\",\"repostOf\":\"" + original + "\"}");
        assertTrue(home(fan).contains(repost), home(fan));
        String own = home(author);
        assertTrue(own.contains(original), own);
        assertFalse(own.contains(repost), own);
    }

    @Test
    void followingPutsPostsInTheHomeFeedAndUnfollowingTakesThemOut() throws Exception {
        network("microblog");
        String a = People.member(accounts, "sf-reader");
        String b = People.member(accounts, "sf-writer");
        String early = publish(b, NOTE);
        assertFalse(home(a).contains(early));
        Map followed = act(a, "follow", b);
        assertEquals("FOLLOWING", followed.get("relation"));
        assertEquals(1L, Calls.number(followed, "followers"));
        assertEquals(1L, Calls.number(followed, "posts"));
        // The post from before the follow is backfilled; a later one is fanned out.
        String late = publish(b, NOTE);
        String feed = home(a);
        assertTrue(feed.contains(early), feed);
        assertTrue(feed.contains(late), feed);
        assertEquals("FOLLOWING", card(a, b).get("relation"));
        assertEquals("NONE", card(b, a).get("relation"));
        assertEquals("SELF", card(a, a).get("relation"));
        assertTrue(text(get("/api/people/" + b + "/followers")).contains(a));
        assertEquals(400, Calls.statusOf(mvc, People.asMember(post("/api/people/" + a
                + "/follow"), a)));
        Map gone = act(a, "unfollow", b);
        assertEquals("NONE", gone.get("relation"));
        feed = home(a);
        assertFalse(feed.contains(early), feed);
        assertFalse(feed.contains(late), feed);
        assertEquals(404, Calls.statusOf(mvc, People.asMember(post("/api/people/nobody/follow"), a)));
    }

    @Test
    void aPrivateAccountIsFollowedByRequest() throws Exception {
        network("microblog");
        String owner = People.member(accounts, "sf-private");
        String fan = People.member(accounts, "sf-fan");
        String refused = People.member(accounts, "sf-refused");
        String stranger = People.member(accounts, "sf-outsider");
        Map prefs = Calls.json(mvc, People.asMember(get("/api/account/preferences"), owner));
        prefs.put("privateAccount", Boolean.TRUE);
        Calls.json(mvc, People.asMember(Calls.body(put("/api/account/preferences"),
                Json.write(prefs)), owner));
        String id = publish(owner, "{\"type\":\"post\",\"text\":\"for approved eyes\"}");
        assertEquals("REQUESTED", act(fan, "follow", owner).get("relation"));
        assertEquals("REQUESTED", act(refused, "follow", owner).get("relation"));
        assertEquals("INCOMING", card(owner, fan).get("relation"));
        // Nothing yet: not the post, not the list of followers.
        assertEquals("[]", text(People.asMember(get("/api/posts?ids=" + id), fan)).trim());
        assertFalse(home(fan).contains(id));
        String waiting = text(People.asMember(get("/api/people/requests"), owner));
        assertTrue(waiting.contains(fan) && waiting.contains(refused), waiting);
        assertTrue(text(People.asMember(get("/api/notifications"), owner)).contains("\"request\""));
        // Only the account itself can accept.
        assertEquals(404, Calls.statusOf(mvc, People.asMember(post("/api/people/" + fan
                + "/accept"), stranger)));
        act(owner, "accept", fan);
        assertEquals("FOLLOWING", card(fan, owner).get("relation"));
        assertTrue(text(People.asMember(get("/api/posts?ids=" + id), fan)).contains("for approved eyes"));
        assertTrue(home(fan).contains(id));
        assertTrue(text(People.asMember(get("/api/notifications"), fan)).contains("\"follow\""));
        act(owner, "decline", refused);
        assertEquals("NONE", card(refused, owner).get("relation"));
        // A stranger sees a private account's lists empty, a follower sees them.
        assertEquals("[]", text(People.asMember(get("/api/people/" + owner + "/followers"),
                stranger)).trim());
        assertTrue(text(People.asMember(get("/api/people/" + owner + "/followers"), fan))
                .contains(fan));
        assertEquals(true, card(stranger, owner).get("privateAccount"));
    }

    @Test
    void friendsMustAcceptAndFriendsPostsAreForFriends() throws Exception {
        network("friends");
        String author = People.member(accounts, "sf-friend-a");
        String other = People.member(accounts, "sf-friend-b");
        String stranger = People.member(accounts, "sf-friend-c");
        String id = publish(author,
                "{\"type\":\"status\",\"text\":\"friends only\",\"visibility\":\"FRIENDS\"}");
        assertEquals("REQUESTED", act(other, "follow", author).get("relation"));
        assertEquals("INCOMING", card(author, other).get("relation"));
        assertFalse(text(People.asMember(get("/api/posts?ids=" + id), other))
                .contains("friends only"));
        act(author, "accept", other);
        assertEquals("FRIENDS", card(author, other).get("relation"));
        assertEquals("FRIENDS", card(other, author).get("relation"));
        assertTrue(text(People.asMember(get("/api/posts?ids=" + id), other))
                .contains("friends only"));
        assertTrue(home(other).contains(id));
        assertFalse(text(People.asMember(get("/api/posts?ids=" + id), stranger))
                .contains("friends only"));
        assertEquals("[]", text(People.asMember(get("/api/posts?ids=" + id), stranger)).trim());
        // Unfriending ends it for both.
        assertEquals("NONE", act(other, "unfollow", author).get("relation"));
        assertEquals("NONE", card(author, other).get("relation"));
        assertFalse(home(other).contains(id));
        assertEquals("[]", text(People.asMember(get("/api/posts?ids=" + id), other)).trim());
        // Asking each other at the same moment settles it.
        act(author, "follow", other);
        assertEquals("FRIENDS", act(other, "follow", author).get("relation"));
        // An open network has nobody to follow.
        network("forum");
        assertEquals(409, Calls.statusOf(mvc, People.asMember(post("/api/people/" + other
                + "/follow"), stranger)));
    }

    @Test
    void aCelebrityIsMergedWhenTheFeedIsRead() throws Exception {
        Map config = Json.parseObject(Json.write(Presets.named("microblog")));
        config.put("celebrityThreshold", Integer.valueOf(0));
        Calls.json(mvc, People.asAdmin(Calls.body(post("/api/admin/network"),
                Json.write(config)), "social-admin"));
        String star = People.member(accounts, "sf-star");
        String fan = People.member(accounts, "sf-star-fan");
        String before = publish(star, NOTE);
        act(fan, "follow", star);
        String after = publish(star, NOTE);
        // Neither was written to the fan's inbox; both are in the feed.
        String feed = home(fan);
        assertTrue(feed.contains(before), feed);
        assertTrue(feed.contains(after), feed);
        network("microblog");
    }

    @Test
    void groupsAreMadeJoinedAndPostedIn() throws Exception {
        network("microblog");
        String maker = People.member(accounts, "sf-maker");
        assertEquals(404, Calls.statusOf(mvc, get("/api/groups")));
        assertEquals(404, Calls.statusOf(mvc, People.asMember(Calls.body(post("/api/groups"),
                "{\"name\":\"Nope\",\"description\":\"\"}"), maker)));
        network("friends");
        String joiner = People.member(accounts, "sf-joiner");
        String name = "Club " + maker;
        Map made = Calls.json(mvc, People.asMember(Calls.body(post("/api/groups"),
                "{\"name\":\"" + name + "\",\"description\":\"all welcome\"}"), maker));
        String id = (String) made.get("id");
        assertEquals(1L, Calls.number(made, "members"));
        assertEquals(true, made.get("joined"));
        assertEquals(409, Calls.statusOf(mvc, People.asMember(Calls.body(post("/api/groups"),
                "{\"name\":\"" + name.replace("Club", "CLUB")
                + "\",\"description\":\"\"}"), joiner)));
        assertEquals(422, Calls.statusOf(mvc, People.asMember(Calls.body(post("/api/groups"),
                "{\"name\":\"x\",\"description\":\"\"}"), joiner)));
        String listed = text(People.asMember(get("/api/groups"), joiner));
        assertTrue(listed.contains(name) && listed.contains("\"joined\":false"), listed);
        String groupPost = "{\"type\":\"status\",\"text\":\"to the club\",\"visibility\":\"PUBLIC\",\"group\":\""
                + id + "\"}";
        assertEquals(403, Calls.statusOf(mvc, People.asMember(Calls.body(post("/api/posts"),
                groupPost), joiner)));
        String postId = publish(maker, groupPost);
        Map joined = Calls.json(mvc, People.asMember(post("/api/groups/" + id + "/join"), joiner));
        assertEquals(2L, Calls.number(joined, "members"));
        assertEquals(true, joined.get("joined"));
        assertTrue(text(People.asMember(get("/api/feed/group/" + id), joiner)).contains(postId));
        assertTrue(text(People.asMember(get("/api/posts?ids=" + postId), joiner))
                .contains("to the club"));
        Map left = Calls.json(mvc, People.asMember(post("/api/groups/" + id + "/leave"), joiner));
        assertEquals(1L, Calls.number(left, "members"));
        assertEquals(false, left.get("joined"));
        assertEquals(404, Calls.statusOf(mvc, People.asMember(post("/api/groups/none/join"),
                joiner)));
        network("microblog");
    }

    @Test
    void repliesAndReactionsAreNoticedUntilRead() throws Exception {
        network("microblog");
        String author = People.member(accounts, "sf-noticed");
        String other = People.member(accounts, "sf-noticer");
        String id = publish(author, NOTE);
        Calls.json(mvc, People.asMember(Calls.body(post("/api/posts/" + id + "/comments"),
                "{\"parentId\":\"\",\"text\":\"well said\"}"), other));
        Calls.json(mvc, People.asMember(Calls.body(post("/api/posts/" + id + "/react"),
                "{\"kind\":\"like\",\"on\":true}"), other));
        String shown = text(People.asMember(get("/api/notifications"), author));
        assertTrue(shown.contains("\"reply\"") && shown.contains("\"reaction\""), shown);
        assertTrue(shown.contains("\"read\":false"), shown);
        assertTrue(shown.contains("\"actor\":\"" + other + "\""), shown);
        assertTrue(shown.contains("\"postId\":\"" + id + "\""), shown);
        assertEquals(0L, Calls.number(Calls.json(mvc, People.asMember(post("/api/notifications/read"),
                author)), "count"));
        shown = text(People.asMember(get("/api/notifications"), author));
        assertFalse(shown.contains("\"read\":false"), shown);
        assertEquals("[]", text(People.asMember(get("/api/notifications"), other)).trim());
    }

    @Test
    void peopleAreFoundByNamePrefixAndSuspendedOnesAreNot() throws Exception {
        network("microblog");
        String seeker = People.member(accounts, "sf-seeker");
        String found = People.member(accounts, "Zelda-Quest");
        String hit = text(People.asMember(get("/api/people?q=zeld"), seeker));
        assertTrue(hit.contains(found), hit);
        assertTrue(text(People.asMember(get("/api/people?q=ZELDA-q"), seeker)).contains(found));
        assertEquals("[]", text(People.asMember(get("/api/people?q="), seeker)).trim());
        accounts.suspend("admin@plaza.example", found, true, "test");
        assertFalse(text(People.asMember(get("/api/people?q=zeld"), seeker)).contains(found));
        assertEquals(404, Calls.statusOf(mvc, People.asMember(get("/api/people/" + found), seeker)));
    }
}
