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
 */package com.codename1.launchpad.preview;

import com.codename1.backend.HttpServer;
import com.codename1.backend.annotations.Controller;
import com.codename1.backend.annotations.GetMapping;
import com.codename1.backend.annotations.PathVariable;
import com.codename1.backend.annotations.PostMapping;
import com.codename1.backend.annotations.RequestParam;
import com.codename1.backend.mvc.Htmx;
import com.codename1.backend.mvc.Model;
import com.codename1.launchpad.LaunchpadAssets;
import com.codename1.launchpad.LaunchpadViews;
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
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/// Every block of a launch page with sample content, at `/l/demo`. Sign-ups and votes
/// are kept in memory and reset on restart; the cloud service is the real store.
/// `?theme=` and `?accent=` switch the look, so a page can be judged in each.
@Controller
public class LaunchpadPreview {
    private static final String SLUG = "demo";
    private final List<Suggestion> ideas = new ArrayList<Suggestion>();
    private int signups = 1287;

    /// Creates the preview with its sample suggestions.
    public LaunchpadPreview() {
        ideas.add(new Suggestion().setId("1").setTitle("Offline mode").setBody("Keep working on the train.")
                .setVotes(41).setStatus("Planned"));
        ideas.add(new Suggestion().setId("2").setTitle("Apple Watch app").setBody("Quick glance at today's list.")
                .setVotes(17));
    }

    /// The whole page.
    @GetMapping("/l/demo")
    public synchronized String page(
            @RequestParam(value = "theme", required = false) String theme,
            @RequestParam(value = "accent", required = false) String accent,
            Model model) {
        model.addAttribute("page", page(theme, accent))
                .addAttribute("leaderboard", leaderboard())
                .addAttribute("board", board(null));
        return LaunchpadViews.PAGE;
    }

    /// The embeddable form.
    @GetMapping("/l/demo/embed")
    public synchronized String embed(Model model) {
        model.addAttribute("page", page(null, null));
        return LaunchpadViews.EMBED;
    }

    /// A sign-up's status page.
    @GetMapping("/l/demo/me")
    public synchronized String status(Model model) {
        model.addAttribute("page", page(null, null)).addAttribute("joined", joined(true));
        return LaunchpadViews.STATUS;
    }

    /// The verification mail, rendered as a page.
    @GetMapping("/l/demo/mail")
    public String mail(Model model) {
        model.addAttribute("mail", new VerifyMail().setSiteTitle("Tidy")
                .setVerifyUrl("/l/demo/me").setStatusUrl("/l/demo/me").setUnsubscribeUrl("/l/demo"));
        return LaunchpadViews.VERIFY_MAIL;
    }

    /// Joins the waitlist. An empty address shows the form error; the honeypot field
    /// is accepted silently and ignored, as the cloud service does.
    @PostMapping("/l/demo/signup")
    public synchronized String signup(
            @RequestParam(value = "email", required = false) String email,
            Model model,
            HttpServer.Request request) {
        if (email == null || email.indexOf('@') < 1) {
            model.addAttribute("page", page(null, null).setFormError("Enter a valid email address.").setEmail(email));
            return Htmx.isRequest(request) ? LaunchpadViews.WAITLIST : LaunchpadViews.EMBED;
        }
        signups++;
        model.addAttribute("joined", joined(false)).addAttribute("page", page(null, null));
        return Htmx.isRequest(request) ? LaunchpadViews.JOINED : LaunchpadViews.STATUS;
    }

    /// The leaderboard fragment.
    @GetMapping("/l/demo/leaderboard")
    public String leaders(Model model) {
        model.addAttribute("leaderboard", leaderboard());
        return LaunchpadViews.LEADERBOARD;
    }

    /// Votes for an idea.
    @PostMapping("/l/demo/suggestions/{id}/vote")
    public synchronized String vote(@PathVariable("id") String id, Model model, HttpServer.Request request) {
        for (Suggestion idea : ideas) {
            if (idea.getId().equals(id) && !idea.isVoted()) {
                idea.setVotes(idea.getVotes() + 1).setVoted(true);
            }
        }
        model.addAttribute("board", board(null));
        return Htmx.isRequest(request) ? LaunchpadViews.SUGGESTIONS : "redirect:/l/demo";
    }

    /// Posts a new idea.
    @PostMapping("/l/demo/suggestions")
    public synchronized String suggest(
            @RequestParam(value = "title", required = false) String title,
            @RequestParam(value = "body", required = false) String body,
            Model model,
            HttpServer.Request request) {
        String notice = null;
        if (title != null && !title.trim().isEmpty()) {
            ideas.add(new Suggestion().setId(String.valueOf(ideas.size() + 1)).setTitle(title.trim())
                    .setBody(body).setVotes(1).setVoted(true));
            notice = "Thanks! Others can vote on it now.";
        }
        model.addAttribute("board", board(notice));
        return Htmx.isRequest(request) ? LaunchpadViews.SUGGESTIONS : "redirect:/l/demo";
    }

    /// A stand-in for the app mock: the cloud service serves the project's JavaScript build here.
    @GetMapping("/l/demo/mock/")
    public HttpServer.Response mock() {
        return new HttpServer.Response(200, "text/html; charset=utf-8",
                "<!DOCTYPE html><body style=\"font-family:sans-serif;display:grid;place-items:center;height:90vh\">"
                        .concat("<p>The app's JavaScript build runs here.</p></body>")
                        .getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    /// The page assets, as the cloud service serves them.
    @GetMapping("/l/assets/{name}")
    public HttpServer.Response asset(@PathVariable("name") String name) throws IOException {
        byte[] bytes = LaunchpadAssets.read(name);
        if (bytes == null) {
            return HttpServer.Response.text(404, "");
        }
        return new HttpServer.Response(200, LaunchpadAssets.contentType(name), bytes);
    }

    private LaunchPage page(String theme, String accent) {
        return new LaunchPage().setSlug(SLUG).setTitle("Tidy - the to-do list that plans your day")
                .setDescription("Tidy turns your list into a plan. Join the beta.")
                .setTheme(theme == null ? "light" : theme).setAccent(accent == null ? "violet" : accent)
                .setVariant("a").setLaunchDate("Beta opens in March").setWaitingCount(signups)
                .setLeaderboard(true).setSuggestions(true).setMock(true)
                .setFields(Arrays.asList(
                        new SignupField().setName("f_platform").setLabel("Your phone").setKind("select")
                                .setOptions(Arrays.asList("iPhone", "Android")),
                        new SignupField().setName("f_role").setLabel("What do you do?").setKind("text")))
                .setRewards(rewards(0))
                .setBlocks(Arrays.asList(
                        new LaunchBlock().setKind("hero").setHeading("Your to-do list, planned for you")
                                .setBody("Tidy reads your list and your calendar and lays out the day.")
                                .setCtaLabel("Get early access"),
                        new LaunchBlock().setKind("mock").setHeading("Try it right here")
                                .setBody("This is the real app, running in your browser.").setFrame("phone"),
                        new LaunchBlock().setKind("features").setHeading("Why Tidy").setItems(Arrays.asList(
                                new LaunchItem().setTitle("Plans itself").setBody("Drag nothing, schedule everything."),
                                new LaunchItem().setTitle("Works offline").setBody("Your list lives on your phone."),
                                new LaunchItem().setTitle("Private").setBody("No account needed to start."))),
                        new LaunchBlock().setKind("stats"),
                        new LaunchBlock().setKind("waitlist").setHeading("Join the beta")
                                .setBody("Confirm your email to get your place and your referral link."),
                        new LaunchBlock().setKind("rewards"),
                        new LaunchBlock().setKind("leaderboard"),
                        new LaunchBlock().setKind("suggestions")
                                .setBody("Suggest a feature or vote for one. We build the top ideas first."),
                        new LaunchBlock().setKind("quote").setHeading("From the alpha").setItems(Arrays.asList(
                                new LaunchItem().setTitle("Dana").setDetail("Nurse").setBody("I stopped rewriting my list every morning."))),
                        new LaunchBlock().setKind("faq").setItems(Arrays.asList(
                                new LaunchItem().setTitle("When does the beta start?").setBody("In March, in order of the waitlist."),
                                new LaunchItem().setTitle("Is it free?").setBody("The beta is free."))),
                        new LaunchBlock().setKind("cta").setHeading("Don't miss the first wave")));
    }

    private static List<RewardTier> rewards(int referrals) {
        return Arrays.asList(
                new RewardTier().setReferrals(1).setTitle("Skip 100 places").setDescription("Every friend moves you up.")
                        .setReached(referrals >= 1),
                new RewardTier().setReferrals(3).setTitle("First wave of the beta").setDescription("Guaranteed invite.")
                        .setReached(referrals >= 3),
                new RewardTier().setReferrals(10).setTitle("A year of Pro").setDescription("Unlocked in the app at launch.")
                        .setReached(referrals >= 10));
    }

    private SignupResult joined(boolean verified) {
        String link = "https://cloud.codenameone.com/i/tidy/K7Q2M";
        return new SignupResult().setSlug(SLUG).setTitle("Tidy").setVerified(verified).setPosition(312)
                .setTotal(signups).setReferrals(2).setReferralUrl(link)
                .setShareX("https://x.com/intent/post?url=" + link)
                .setShareLinkedIn("https://www.linkedin.com/sharing/share-offsite/?url=" + link)
                .setShareWhatsApp("https://wa.me/?text=" + link)
                .setShareEmail("mailto:?subject=Tidy%20beta&body=" + link)
                .setRewards(rewards(2));
    }

    private static Leaderboard leaderboard() {
        return new Leaderboard().setSlug(SLUG).setEntries(Arrays.asList(
                new LeaderboardEntry().setRank(1).setName("m***@gmail.com").setReferrals(23),
                new LeaderboardEntry().setRank(2).setName("j***@outlook.com").setReferrals(11),
                new LeaderboardEntry().setRank(3).setName("a***@proton.me").setReferrals(7)));
    }

    private SuggestionBoard board(String notice) {
        return new SuggestionBoard().setSlug(SLUG).setItems(ideas).setCanPost(true).setNotice(notice);
    }
}
