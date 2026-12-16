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

import com.codename1.backend.annotations.Autowired;
import com.codename1.backend.test.BackendTest;
import com.codename1.backend.test.MockMvc;
import com.codename1.backend.test.MockResponse;
import com.codename1.backend.Json;
import com.codenameone.examples.plaza.account.Accounts;
import com.codenameone.examples.plaza.network.Presets;
import com.codenameone.examples.plaza.web.FeedCaching;
import org.junit.jupiter.api.Test;
import java.util.Map;

import static com.codename1.backend.test.MockMvcRequestBuilders.get;
import static com.codename1.backend.test.MockMvcRequestBuilders.post;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// The web version: pages a browser reads without the app, the htmx
/// fragments its buttons swap in, and what a cache in between is told.
@BackendTest
class WebPagesTest {
    @Autowired
    private MockMvc mvc;
    @Autowired
    private Accounts accounts;

    private String publish(String who, String text) throws Exception {
        Map made = Calls.json(mvc, People.asMember(Calls.body(post("/api/posts"),
                "{\"type\":\"post\",\"text\":\"" + text + "\",\"tags\":[\"webtest\"]}"), who));
        return (String) made.get("id");
    }

    private MockResponse page(String path, String session) throws Exception {
        return session == null
                ? mvc.perform(get(path).header("Host", SignIn.HOST)).andReturn().getResponse()
                : mvc.perform(get(path).header("Host", SignIn.HOST).cookie("CN1SESSION", session))
                        .andReturn().getResponse();
    }

    private void network(String preset) throws Exception {
        Calls.json(mvc, People.asAdmin(Calls.body(post("/api/admin/network"),
                Json.write(Presets.named(preset))), "web-admin"));
    }

    @Test
    void aGroupPostDoesNotBreakTheFeedOnceGroupsAreOff() throws Exception {
        network("friends");
        String maker = People.member(accounts, "web-grouper");
        Map made = Calls.json(mvc, People.asMember(Calls.body(post("/api/groups"),
                "{\"name\":\"Web club\",\"description\":\"\"}"), maker));
        Calls.json(mvc, People.asMember(Calls.body(post("/api/posts"),
                "{\"type\":\"status\",\"text\":\"in the web club\",\"visibility\":\"PUBLIC\","
                + "\"group\":\"" + made.get("id") + "\"}"), maker));
        network("microblog");
        MockResponse feed = page("/web", null);
        String html = feed.getContentAsString();
        assertEquals(200, feed.getStatus(), html.substring(0, Math.min(600, html.length())));
    }

    private static String csrf(String html) {
        String marker = "name=\"_csrf\" value=\"";
        int at = html.indexOf(marker);
        assertTrue(at > 0, "no CSRF token on a signed-in page");
        return html.substring(at + marker.length(), html.indexOf('"', at + marker.length()));
    }

    @Test
    void aVisitorReadsTheFeedFromASharedCache() throws Exception {
        // More than a page of posts, so the feed ends in the htmx "More posts"
        // link: an hx-get that once made the CSRF token -- and so a session --
        // to keep the token's name out of its query, but only once a feed was
        // long enough, which made this test depend on the tests before it.
        // Spread over members so no preset's posts-per-hour limit applies.
        for (int member = 0; member < 10; member++) {
            String poster = People.member(accounts, "web-poster-" + member);
            for (int iter = 0; iter < 6; iter++) {
                publish(poster, "Filler " + member + "-" + iter);
            }
        }
        String who = People.member(accounts, "web-reader");
        publish(who, "Hello from the web feed");
        MockResponse feed = page("/web", null);
        String html = feed.getContentAsString();
        assertEquals(200, feed.getStatus(), html.substring(0, Math.min(600, html.length())));
        assertTrue(html.contains("Hello from the web feed"), feed.getStatus() + " " + html.substring(0, Math.min(600, html.length())));
        assertTrue(html.contains("/web/theme.css"));
        assertEquals(FeedCaching.HEAD, feed.getHeader("Cache-Control"));
        assertEquals("Cookie, HX-Request", feed.getHeader("Vary"));
        // The same bytes for every visitor: no session, no token, no form.
        assertTrue(html.contains("hx-get"), "the feed should end in the More posts link");
        assertNull(feed.getCookie("CN1SESSION"), "a visitor page made a session");
        // The More posts link names the parameter (hx-params="not _csrf") but a
        // token would be a hidden input.
        assertTrue(html.indexOf("name=\"_csrf\"") < 0, "a shared page carries a CSRF token");
    }

    @Test
    void aPostPageShowsItsComments() throws Exception {
        String who = People.member(accounts, "web-commenter");
        String id = publish(who, "A post with a thread");
        String session = SignIn.session(mvc, who, People.PASSWORD);
        MockResponse own = page("/web/p/" + id, session);
        String html = own.getContentAsString();
        assertEquals(200, own.getStatus());
        mvc.perform(SignIn.formPost("/web/p/" + id + "/comment", "text", "First comment here",
                "_csrf", csrf(html)).header("Host", SignIn.HOST).cookie("CN1SESSION", session))
                .andReturn();
        MockResponse visitor = page("/web/p/" + id, null);
        assertEquals(200, visitor.getStatus());
        assertTrue(visitor.getContentAsString().contains("A post with a thread"));
        assertTrue(visitor.getContentAsString().contains("First comment here"));
        assertEquals(FeedCaching.HEAD, visitor.getHeader("Cache-Control"));
        assertEquals(404, page("/web/p/no-such-post", null).getStatus());
    }

    @Test
    void anHtmxLikeAnswersWithTheActionsAlone() throws Exception {
        String author = People.member(accounts, "web-author");
        String fan = People.member(accounts, "web-fan");
        String id = publish(author, "Like me on the web");
        String session = SignIn.session(mvc, fan, People.PASSWORD);
        MockResponse signedIn = page("/web/p/" + id, session);
        assertEquals(FeedCaching.PERSONAL, signedIn.getHeader("Cache-Control"));
        String token = csrf(signedIn.getContentAsString());
        MockResponse liked = mvc.perform(SignIn.formPost("/web/p/" + id + "/react",
                        "kind", "like", "on", "1", "_csrf", token)
                .header("Host", SignIn.HOST).header("HX-Request", "true")
                .cookie("CN1SESSION", session)).andReturn().getResponse();
        assertEquals(200, liked.getStatus());
        String fragment = liked.getContentAsString();
        assertTrue(fragment.startsWith("<div") && fragment.contains("class=\"acts"), fragment);
        assertTrue(fragment.indexOf("<html") < 0, fragment);
        assertTrue(fragment.contains("aria-pressed=\"true\""), fragment);

        // Without JavaScript the same form redirects back to a page.
        MockResponse plain = mvc.perform(SignIn.formPost("/web/p/" + id + "/react",
                        "kind", "like", "on", "0", "_csrf", token)
                .header("Host", SignIn.HOST).cookie("CN1SESSION", session))
                .andReturn().getResponse();
        assertEquals(303, plain.getStatus());
        assertNotNull(plain.getRedirectedUrl());
    }

    @Test
    void aVisitorIsSentToSignInAndPagesAreTheirs() throws Exception {
        String who = People.member(accounts, "web-profile");
        publish(who, "On my profile");
        MockResponse profile = page("/web/u/" + who, null);
        assertEquals(200, profile.getStatus());
        assertTrue(profile.getContentAsString().contains("On my profile"));
        MockResponse tag = page("/web/t/webtest", null);
        assertEquals(200, tag.getStatus());
        MockResponse signIn = page("/web/signin", null);
        assertEquals(FeedCaching.MINE, signIn.getHeader("Cache-Control"));
        MockResponse theme = page("/web/theme.css", null);
        assertTrue(theme.getContentAsString().contains("--brand:"));
        assertEquals(FeedCaching.SETTINGS, theme.getHeader("Cache-Control"));
    }
}
