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
import com.codename1.ui.Button;
import com.codename1.ui.Container;
import com.codename1.ui.FontImage;
import com.codename1.ui.Form;
import com.codename1.ui.Label;
import com.codename1.ui.TextField;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.layouts.FlowLayout;
import com.codenameone.examples.plaza.api.ProfileCardDto;
import com.codenameone.examples.plaza.net.Api;
import com.codenameone.examples.plaza.ui.Lang;
import com.codenameone.examples.plaza.ui.Ui;
import java.util.List;

/// A list of people: the search, with the requests waiting for an answer above
/// it, or whoever follows a person or is followed by them.
public final class PeopleForm {
    /// Loads the people of a list.
    interface Loader {
        void load(Net.Ok<List<ProfileCardDto>> ok, Net.Failed failed);
    }

    private final Form form;
    private final Container list = Ui.list("people");
    private final Container requests = new Container(BoxLayout.y());
    private int asked;

    private PeopleForm(Form previous, String title, String name, boolean search, final Loader loader) {
        form = Ui.form(title, name);
        Ui.back(form, previous);
        Container top = new Container(BoxLayout.y());
        top.setUIID("PzPage");
        if (search) {
            final TextField field = new TextField("", Lang.tr("Search people, or #tags"), 24, TextField.ANY);
            field.setUIID("PzField");
            field.getHintLabel().setUIID("PzFieldHint");
            field.setName("search");
            field.addDataChangedListener((type, index) -> find(field.getText().trim()));
            field.addActionListener(e -> {
                String text = field.getText().trim();
                if (text.startsWith("#") && text.length() > 1) {
                    Links.tag(text.substring(1));
                }
            });
            top.add(field);
            top.add(requests);
        }
        form.add(BorderLayout.NORTH, top);
        form.add(BorderLayout.CENTER, list);
        if (loader != null) {
            loader.load(found -> fill(found), Ui.failed(list, null));
        }
    }

    public static void show(Form previous) {
        PeopleForm screen = new PeopleForm(previous, "People", "People", true, null);
        screen.form.show();
        screen.requests();
        screen.idle();
    }

    /// Whoever follows `username`.
    public static void followers(Form previous, final String username) {
        open(previous, "Followers", "Followers", (ok, failed) -> Api.social().followers(username,
                Net.to(ok, failed)));
    }

    /// Whoever `username` follows.
    public static void following(Form previous, final String username) {
        open(previous, "Following", "Following", (ok, failed) -> Api.social().following(username,
                Net.to(ok, failed)));
    }

    private static void open(Form previous, String title, String name, Loader loader) {
        PeopleForm screen = new PeopleForm(previous, title, name, false, loader);
        screen.form.show();
    }

    private void requests() {
        Api.social().requests(Net.to(found -> {
            requests.removeAll();
            for (final ProfileCardDto card : found) {
                Container row = row(card, null);
                Container answers = new Container(new FlowLayout());
                answers.add(Ui.primary("Accept", "accept-" + card.username(), e -> Api.social().accept(
                        card.username(), Net.to(done -> requests(), Ui::fail))));
                answers.add(Ui.secondary("Decline", "decline-" + card.username(), e -> Api.social().decline(
                        card.username(), Net.to(done -> requests(), Ui::fail))));
                requests.add(row);
                requests.add(answers);
            }
            form.revalidate();
        }, (status, message) -> { }));
    }

    private void find(final String text) {
        final int mine = ++asked;
        if (text.length() < 2 || text.startsWith("#")) {
            idle();
            return;
        }
        Api.social().search(text, Net.to(found -> {
            if (mine == asked) {
                fill(found);
            }
        }, Ui::fail));
    }

    /// Before a search: the people the reader follows, a step from their
    /// profiles, rather than an empty screen saying nobody is here.
    private void idle() {
        final int mine = ++asked;
        com.codenameone.examples.plaza.api.UserDto me = com.codenameone.examples.plaza.net.Session.user();
        if (me == null) {
            hint();
            return;
        }
        Api.social().following(me.username(), Net.to(found -> {
            if (mine != asked) {
                return;
            }
            if (found.isEmpty()) {
                hint();
                return;
            }
            list.removeAll();
            Ui.section(list, "You follow");
            for (ProfileCardDto card : found) {
                list.add(row(card, null));
            }
            list.revalidate();
        }, (status, message) -> hint()));
    }

    private void hint() {
        list.removeAll();
        list.add(Ui.empty(FontImage.MATERIAL_PERSON_SEARCH, "Find your people",
                "Search by name, or a #tag for posts."));
        list.revalidate();
    }

    private void fill(List<ProfileCardDto> found) {
        list.removeAll();
        for (ProfileCardDto card : found) {
            list.add(row(card, null));
        }
        if (found.isEmpty()) {
            list.add(Ui.empty(FontImage.MATERIAL_PERSON_SEARCH, "Nobody here", null));
        }
        list.revalidate();
    }

    private static Container row(final ProfileCardDto card, Label value) {
        String detail = card.bio() == null ? "" : card.bio();
        Container row = Ui.row((char) 0, card.displayName(), detail, value);
        row.add(BorderLayout.WEST, FlowLayout.encloseCenterMiddle(Ui.avatar(card.displayName())));
        return Ui.tap(row, "person-" + card.username(), e -> Links.person(card.username()));
    }
}
