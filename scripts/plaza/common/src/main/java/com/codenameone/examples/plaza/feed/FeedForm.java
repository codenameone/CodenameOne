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
import com.codename1.components.FloatingActionButton;
import com.codename1.ui.Button;
import com.codename1.ui.Container;
import com.codename1.ui.FontImage;
import com.codename1.ui.Form;
import com.codename1.ui.Label;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.layouts.FlowLayout;
import com.codenameone.examples.plaza.api.NetworkDto;
import com.codenameone.examples.plaza.live.LiveChannel;
import com.codenameone.examples.plaza.net.Api;
import com.codenameone.examples.plaza.ui.Layouts;
import com.codenameone.examples.plaza.admin.ReportsForm;
import com.codenameone.examples.plaza.api.UserDto;
import com.codenameone.examples.plaza.net.Session;
import com.codenameone.examples.plaza.ui.Menu;
import com.codenameone.examples.plaza.ui.Nav;
import com.codenameone.examples.plaza.ui.Ui;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/// The member's home: the feeds of the network, laid out as the network's
/// settings say.
///
/// Which feeds there are, in which layout, with which reactions and whether the
/// reader may write at all, is all read from [Network]: nothing here knows what
/// kind of network this is. The settings are fetched first when this app has not
/// read them yet, and the screen is built when they are there.
public class FeedForm implements Nav.Home {
    private final Form form;
    private final Menu menu;
    private final Container screen;
    private final Container center = new Container(new BorderLayout());
    private Button bell;
    private FeedView view;
    private String feed = "";

    public FeedForm() {
        form = Ui.home("Feed");
        menu = new Menu(form, Nav.FEED);
        center.add(BorderLayout.CENTER, Ui.empty(FontImage.MATERIAL_DYNAMIC_FEED, "Loading", null));
        Container screen = new Container(new BorderLayout());
        screen.setUIID("WlForm");
        screen.setSafeArea(true);
        screen.add(BorderLayout.CENTER, center);
        form.add(screen);
        menu.install();
        this.screen = screen;
    }

    @Override
    public Form form() {
        return form;
    }

    @Override
    public void start() {
        PostCache.clear();
        Unread.listen(this::unread);
        LiveChannel.listen(new LiveChannel.Adapter() {
            @Override
            public void changed(String type, Map<String, Object> frame) {
                if ("network".equals(type)) {
                    Network.frame(type, frame);
                } else if ("notification".equals(type)) {
                    Unread.bump();
                } else if (view != null && ("post".equals(type) || "reaction".equals(type)
                        || "comment".equals(type))) {
                    view.recount();
                }
            }
        });
        if (Network.get() == null) {
            Network.load(() -> {
                if (!Nav.isHome(form)) {
                    return;
                }
                if (Network.get() == null) {
                    center.removeAll();
                    center.add(BorderLayout.CENTER, Ui.empty(FontImage.MATERIAL_CLOUD_OFF,
                            "The network could not be read", null));
                    center.add(BorderLayout.SOUTH, FlowLayout.encloseCenter(Ui.link("Try again", "retry",
                            e -> Nav.home())));
                    form.revalidate();
                } else {
                    populate();
                }
            });
        } else {
            populate();
        }
    }

    private void populate() {
        final NetworkDto network = Network.get();
        menu.item(FontImage.MATERIAL_DYNAMIC_FEED, "Feed", "home", () -> show(feed));
        final UserDto self = Session.user();
        if (self != null) {
            menu.item(FontImage.MATERIAL_PERSON, "My profile", "profile",
                    () -> PersonForm.show(form, self.username()));
            if (Network.graph()) {
                menu.item(FontImage.MATERIAL_HUB, "My circle", "circle",
                        () -> CircleForm.show(form, self.username(), self.displayName()));
            }
        }
        menu.item(FontImage.MATERIAL_GROUP, "People", "people", () -> PeopleForm.show(form));
        if (network.groups()) {
            menu.item(FontImage.MATERIAL_GROUPS, Network.groupName(), "groups", () -> GroupsForm.show(form));
        }
        menu.item(FontImage.MATERIAL_NOTIFICATIONS, "Notifications", "notices",
                () -> NotificationsForm.show(form));
        // A moderator stays in the feed app; an admin has the console.
        UserDto me = Session.user();
        if (me != null && me.moderator() && !me.admin()) {
            menu.item(FontImage.MATERIAL_FLAG, "Reports", "reports", () -> ReportsForm.show(form));
        }
        if (network.saves()) {
            menu.item(FontImage.MATERIAL_BOOKMARK, "Saved", "saved",
                    () -> FeedScreen.show(form, "Saved", "Saved", FeedScreen.saved()));
        }

        final List<String> values = new ArrayList<String>();
        final List<String> labels = new ArrayList<String>();
        if (Network.graph()) {
            values.add("home");
            labels.add("Home");
        }
        values.add("latest");
        labels.add("Latest");
        if ("TOP".equals(network.ordering()) || "HOT".equals(network.ordering())) {
            values.add("ranked");
            labels.add("TOP".equals(network.ordering()) ? "Top" : "Hot");
        }
        feed = values.get(0);

        // Two rows: the menu, the network's name and the bell; then the feeds,
        // centred under them. The unread count is drawn on the bell itself, so
        // it never pushes the bell aside as it comes and goes.
        Container title = new Container(new BorderLayout());
        title.setUIID("WlHomeTitle");
        title.add(BorderLayout.WEST, menu.flatButton());
        Label brand = new Label(network.name() == null ? "" : network.name(), "WlHomeBrand");
        brand.setShouldLocalize(false);
        brand.getAllStyles().setFgColor(Network.primary());
        title.add(BorderLayout.CENTER, brand);
        bell = Ui.flat(FontImage.MATERIAL_NOTIFICATIONS_NONE, "notifications",
                e -> NotificationsForm.show(form));
        bell.setBadgeUIID("WlUnread");
        title.add(BorderLayout.EAST, bell);
        Container choices = Ui.choice("feeds", labels.toArray(new String[0]), values.toArray(new String[0]),
                feed, value -> show(value));
        choices.setUIID("WlFeedTabs");
        Container top = BoxLayout.encloseY(title);
        top.setUIID("WlHomeBar");
        if (values.size() > 1) {
            top.add(FlowLayout.encloseCenter(choices));
        }
        unread();
        screen.add(BorderLayout.NORTH, top);
        show(feed);
        Api.social().notifications(Net.to(found -> {
            int count = 0;
            for (int iter = 0; iter < found.size(); iter++) {
                if (!found.get(iter).read()) {
                    count++;
                }
            }
            Unread.set(count);
        }, (status, message) -> { }));
        Layouts.dress(form);
        form.revalidate();
    }

    private void unread() {
        if (bell != null) {
            int count = Unread.count();
            bell.setBadgeText(count == 0 ? null : count > 99 ? "99+" : String.valueOf(count));
            bell.setIcon(FontImage.createMaterial(count == 0 ? FontImage.MATERIAL_NOTIFICATIONS_NONE
                    : FontImage.MATERIAL_NOTIFICATIONS_ACTIVE, bell.getUnselectedStyle()));
            bell.repaint();
        }
    }

    private void show(String which) {
        feed = which;
        FeedView.Source source = "home".equals(which) ? FeedScreen.home()
                : "ranked".equals(which) ? FeedScreen.ranked() : FeedScreen.latest();
        view = new FeedView("feed", source);
        center.removeAll();
        Container content = view.view();
        if (!Network.postable().isEmpty()) {
            FloatingActionButton fab = FloatingActionButton.createFAB(FontImage.MATERIAL_EDIT);
            fab.setName("compose");
            fab.getAllStyles().setBgColor(Network.primary());
            fab.addActionListener(e -> ComposeForm.show(form, view::reload));
            content = fab.bindFabToContainer(content);
        }
        center.add(BorderLayout.CENTER, content);
        form.revalidate();
        view.reload();
    }
}
