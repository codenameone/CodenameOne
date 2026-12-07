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

import com.codename1.appkit.Net;
import com.codename1.components.Confetti;
import com.codename1.ui.CN;
import com.codename1.ui.Container;
import com.codename1.ui.Form;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.layouts.FlowLayout;
import com.codenameone.examples.plaza.api.ProfileCardDto;
import com.codenameone.examples.plaza.net.Api;
import com.codenameone.examples.plaza.ui.BadgeShelf;
import com.codenameone.examples.plaza.ui.Ui;
import com.codenameone.examples.plaza.ui.ProfileForm;

/// A person: who they are, how the reader is connected to them, what they
/// posted. The connection's button reads from the relation the server reports.
public final class PersonForm {
    private final Form form;
    private final String username;
    private final Container head = new Container(BoxLayout.y());

    private PersonForm(Form previous, String username) {
        this.username = username;
        form = Ui.form("Profile", "Person");
        Ui.back(form, previous);
        head.setUIID("WlPage");
    }

    public static void show(Form previous, String username) {
        final PersonForm screen = new PersonForm(previous, username);
        screen.form.show();
        Api.social().person(username, Net.to(card -> screen.render(card), Ui::fail));
    }

    private void render(ProfileCardDto card) {
        fill(card);
        FeedView view = new FeedView("feed", FeedScreen.user(card.username())).header(head);
        form.add(BorderLayout.CENTER, view.view());
        form.revalidate();
        view.reload();
    }

    private void fill(final ProfileCardDto card) {
        head.removeAll();
        head.add(Ui.person(card.displayName(), card.username(), null));
        if (card.bio() != null && card.bio().length() > 0) {
            head.add(Ui.text(card.bio(), "WlText"));
        }
        if (card.website() != null && card.website().length() > 0) {
            final String site = card.website();
            head.add(Ui.link(site, "website", e -> {
                if (site.regionMatches(true, 0, "http://", 0, 7) || site.regionMatches(true, 0, "https://", 0, 8)) {
                    CN.execute(site);
                }
            }));
        }
        head.add(Ui.stats(3).stat(String.valueOf(card.posts()), "Posts", "personPosts")
                .stat(String.valueOf(card.followers()), "Followers", "personFollowers")
                .stat(String.valueOf(card.following()), "Following", "personFollowing"));
        Container links = new Container(new FlowLayout());
        links.add(Ui.link("Followers", "followers", e -> PeopleForm.followers(form, card.username())));
        links.add(Ui.link("Following", "following", e -> PeopleForm.following(form, card.username())));
        head.add(links);
        String relation0 = card.relation() == null ? "NONE" : card.relation();
        head.add(new BadgeShelf(BadgeShelf.earned(card.posts(), card.followers(), card.following()),
                "SELF".equals(relation0)));
        if (Network.graph() && card.following() > 0) {
            head.add(Ui.secondary("See the circle", "circle",
                    e -> CircleForm.show(form, card.username(), card.displayName())));
        }
        String relation = card.relation() == null ? "NONE" : card.relation();
        if ("SELF".equals(relation)) {
            head.add(Ui.secondary("Edit profile", "edit", e -> ProfileForm.show(form, () -> { })));
        } else if (Network.graph()) {
            if ("INCOMING".equals(relation)) {
                head.add(Ui.primary("Accept", "accept", e -> act(Api.social()::accept)));
                head.add(Ui.secondary("Decline", "decline", e -> act(Api.social()::decline)));
            } else if ("NONE".equals(relation)) {
                head.add(Ui.primary("FRIEND".equals(Network.get().relationship()) ? "Add friend" : "Follow",
                        "follow", e -> act(Api.social()::follow)));
            } else {
                String label = "REQUESTED".equals(relation) ? "Requested"
                        : "FRIENDS".equals(relation) ? "Friends" : "Following";
                head.add(Ui.secondary(label, "unfollow", e -> act(Api.social()::unfollow)));
            }
        }
        head.revalidate();
    }

    /// A call on the person that answers their card again.
    private interface Call {
        void run(String username, com.codename1.util.OnComplete<com.codename1.io.rest.Response<ProfileCardDto>> done);
    }

    private void act(Call call) {
        call.run(username, Net.to(card -> {
            String now = card.relation() == null ? "NONE" : card.relation();
            // A new connection is worth a little party.
            if ("FOLLOWING".equals(now) || "FRIENDS".equals(now)) {
                Confetti.burst(form, 90);
                CN.vibrate(20);
            }
            fill(card);
        }, Ui::fail));
    }
}
