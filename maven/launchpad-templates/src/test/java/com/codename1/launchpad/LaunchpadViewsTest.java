/*
 * Copyright (c) 2012, Codename One and/or its affiliates. All rights reserved.
 * DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
 * This code is free software; you can redistribute it and/or modify it
 * under the terms of the GNU General Public License version 2 only, as
 * published by the Free Software Foundation.  Codename One designates this
 * particular file as subject to the "Classpath" exception as provided
 * by Oracle in the LICENSE file that accompanied this code.
 *
 * This code is distributed in the hope that it will be useful, but WITHOUT
 * ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or
 * FITNESS FOR A PARTICULAR PURPOSE.  See the GNU General Public License
 * version 2 for more details (a copy is included in the LICENSE file that
 * accompanied this code).
 *
 * You should have received a copy of the GNU General Public License version
 * 2 along with this work; if not, write to the Free Software Foundation,
 * Inc., 51 Franklin St, Fifth Floor, Boston, MA 02110-1301 USA.
 *
 * Please contact Codename One through http://www.codenameone.com/ if you
 * need additional information or have any questions.
 */package com.codename1.launchpad;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import com.codename1.backend.mvc.Model;
import com.codename1.generated.mvc.Views;
import com.codename1.launchpad.view.LaunchBlock;
import com.codename1.launchpad.view.LaunchItem;
import com.codename1.launchpad.view.LaunchPage;
import com.codename1.launchpad.view.Leaderboard;
import com.codename1.launchpad.view.LeaderboardEntry;
import com.codename1.launchpad.view.RewardTier;
import com.codename1.launchpad.view.SignupField;
import com.codename1.launchpad.view.SignupResult;
import com.codename1.launchpad.view.Suggestion;
import com.codename1.launchpad.view.SuggestionBoard;
import com.codename1.launchpad.view.VerifyMail;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;
import org.junit.Test;

/// Renders the compiled views the way the cloud service does, with content a
/// developer or an agent wrote, including hostile content.
public class LaunchpadViewsTest {
    private static final String[] KINDS = {
        "hero", "features", "mock", "waitlist", "stats", "rewards", "leaderboard", "suggestions", "faq", "quote", "cta"
    };

    private static String render(String view, Model model) {
        return new String(Views.render(view, model), StandardCharsets.UTF_8);
    }

    private static LaunchPage page() {
        LaunchBlock[] blocks = new LaunchBlock[KINDS.length];
        for (int i = 0; i < KINDS.length; i++) {
            blocks[i] = new LaunchBlock().setKind(KINDS[i]).setHeading("Heading " + KINDS[i]).setBody("Body " + KINDS[i])
                    .setCtaLabel("Go").setItems(Collections.singletonList(new LaunchItem().setTitle("T").setBody("B")));
        }
        return new LaunchPage().setSlug("my-app").setTitle("My app").setDescription("d").setVariant("b")
                .setReferralCode("R1").setWaitingCount(10).setMock(true).setLeaderboard(true).setSuggestions(true)
                .setFields(Arrays.asList(
                        new SignupField().setName("f_os").setLabel("OS").setKind("select").setOptions(Arrays.asList("iOS", "Android")),
                        new SignupField().setName("f_ok").setLabel("Agree").setKind("checkbox").setRequired(true)))
                .setRewards(Collections.singletonList(new RewardTier().setReferrals(3).setTitle("Beta").setDescription("Early")))
                .setBlocks(Arrays.asList(blocks));
    }

    private static Leaderboard leaderboard() {
        return new Leaderboard().setSlug("my-app")
                .setEntries(Collections.singletonList(new LeaderboardEntry().setRank(1).setName("a***@x.com").setReferrals(4)));
    }

    private static SuggestionBoard board() {
        return new SuggestionBoard().setSlug("my-app").setCanPost(true)
                .setItems(Collections.singletonList(new Suggestion().setId("s 1").setTitle("Dark mode").setVotes(3)));
    }

    @Test
    public void everyBlockKindRenders() {
        String html = render(LaunchpadViews.PAGE, new Model().addAttribute("page", page())
                .addAttribute("leaderboard", leaderboard()).addAttribute("board", board()));
        for (String kind : KINDS) {
            if (!"stats".equals(kind)) {
                assertTrue(kind, html.contains("Heading " + kind) || html.contains("Body " + kind));
            }
        }
        assertTrue(html.contains("src=\"/l/my-app/mock/?v=b\""));
        assertTrue(html.contains("hx-post=\"/l/my-app/signup\""));
        assertTrue(html.contains("name=\"ref\" value=\"R1\""));
        assertTrue(html.contains("/l/my-app/suggestions/s%201/vote"));
        assertTrue(html.contains("a***@x.com"));
        assertTrue(html.contains("<option value=\"Android\">"));
        assertTrue(html.contains("lp lp-theme-light lp-accent-blue"));
    }

    @Test
    public void optionalModelsAreNotNeededWhenTheirBlocksAreOff() {
        String html = render(LaunchpadViews.PAGE, new Model().addAttribute("page",
                page().setLeaderboard(false).setSuggestions(false).setMock(false)));
        assertFalse(html.contains("id=\"lp-leaders\""));
        assertFalse(html.contains("id=\"lp-suggestions\""));
        assertFalse(html.contains("<iframe"));
    }

    @Test
    public void contentIsEscapedNeverMarkup() {
        LaunchPage page = page().setTitle("</title><script>alert(1)</script>")
                .setBlocks(Collections.singletonList(new LaunchBlock().setKind("hero")
                        .setHeading("<img src=x onerror=alert(1)>").setBody("\" onmouseover=\"x")));
        String html = render(LaunchpadViews.PAGE, new Model().addAttribute("page", page));
        assertFalse(html.contains("<script>alert"));
        assertFalse(html.contains("<img src=x"));
        assertTrue(html.contains("&lt;img src=x onerror=alert(1)&gt;"));
    }

    @Test
    public void unknownThemeAndAccentFallBack() {
        LaunchPage page = new LaunchPage().setTheme("x\" onload=\"y").setAccent("red;}");
        assertEquals("lp lp-theme-light lp-accent-blue", page.getBodyClass());
        assertEquals("lp lp-theme-dark lp-accent-teal", page.setTheme("dark").setAccent("teal").getBodyClass());
        assertEquals("lp-frame lp-frame-phone", new LaunchBlock().setFrame("javascript").getFrameClass());
    }

    @Test
    public void executableShareUrlsAreRefused() {
        SignupResult joined = new SignupResult().setSlug("my-app").setVerified(true).setPosition(4).setTotal(9)
                .setReferralUrl("https://cloud.codenameone.com/i/my-app/K1").setShareX("javascript:alert(1)")
                .setShareLinkedIn("https://www.linkedin.com/").setShareWhatsApp("https://wa.me/")
                .setShareEmail("mailto:?body=x");
        // The engine refuses the whole render rather than drop the attribute, so a
        // server must build share URLs itself and never pass one through from a visitor.
        try {
            render(LaunchpadViews.JOINED, new Model().addAttribute("joined", joined));
            fail("rendered an executable URL");
        } catch (IllegalArgumentException refused) {
            assertEquals("Unsafe URL scheme", refused.getMessage());
        }
    }

    @Test
    public void signupFlowViewsRender() {
        SignupResult joined = new SignupResult().setSlug("my-app").setVerified(true).setPosition(4).setTotal(9)
                .setReferrals(3).setReferralUrl("https://cloud.codenameone.com/i/my-app/K1")
                .setShareX("https://x.com/intent/post?url=u").setShareLinkedIn("https://www.linkedin.com/")
                .setShareWhatsApp("https://wa.me/").setShareEmail("mailto:?body=x")
                .setRewards(Collections.singletonList(new RewardTier().setReferrals(3).setTitle("Beta").setReached(true)));
        String status = render(LaunchpadViews.STATUS, new Model().addAttribute("page", page()).addAttribute("joined", joined));
        assertTrue(status.contains("data-lp-copy=\"https://cloud.codenameone.com/i/my-app/K1\""));
        assertTrue(status.contains("lp-reached"));
        String pending = render(LaunchpadViews.JOINED, new Model().addAttribute("joined", joined.setVerified(false)));
        assertTrue(pending.contains("Check your inbox"));
        assertFalse(pending.contains("Your place"));
        String error = render(LaunchpadViews.WAITLIST, new Model().addAttribute("page",
                page().setFormError("Enter a valid email address.").setEmail("nope")));
        assertTrue(error.contains("Enter a valid email address."));
        assertTrue(error.contains("value=\"nope\""));
        assertTrue(render(LaunchpadViews.EMBED, new Model().addAttribute("page", page())).contains("lp-embed"));
        assertTrue(render(LaunchpadViews.SUGGESTIONS, new Model().addAttribute("board", board())).contains("Dark mode"));
        assertTrue(render(LaunchpadViews.LEADERBOARD, new Model().addAttribute("leaderboard", leaderboard()))
                .contains("hx-get=\"/l/my-app/leaderboard\""));
    }

    @Test
    public void verifyMailRenders() {
        String html = render(LaunchpadViews.VERIFY_MAIL, new Model().addAttribute("mail", new VerifyMail()
                .setSiteTitle("My <app>").setVerifyUrl("https://cloud.codenameone.com/l/my-app/verify/t1")
                .setUnsubscribeUrl("https://cloud.codenameone.com/l/my-app/unsubscribe/t1")));
        assertTrue(html.contains("href=\"https://cloud.codenameone.com/l/my-app/verify/t1\""));
        assertTrue(html.contains("My &lt;app&gt;"));
    }

    @Test
    public void onlyListedAssetsAreReadable() throws Exception {
        assertNotNull(LaunchpadAssets.read("launchpad.css"));
        assertNotNull(LaunchpadAssets.read("htmx-2.0.11.min.js"));
        assertEquals("text/css; charset=utf-8", LaunchpadAssets.contentType("launchpad.css"));
        assertNull(LaunchpadAssets.read("../view/LaunchPage.class"));
        assertNull(LaunchpadAssets.read("LaunchpadAssets.class"));
        assertNull(LaunchpadAssets.contentType(null));
    }
}
