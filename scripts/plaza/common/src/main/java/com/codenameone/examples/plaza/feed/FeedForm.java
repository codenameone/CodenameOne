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
import com.codename1.ui.layouts.FoldLayout;
import com.codename1.ui.layouts.LayeredLayout;
import com.codename1.ui.CN;
import com.codename1.ui.FoldState;
import com.codenameone.examples.plaza.api.PostDto;
import com.codenameone.examples.plaza.ui.Burst;
import com.codenameone.examples.plaza.ui.Xp;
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
    /// The feed under the top bar, inside the first pane: the title, the
    /// level and the feed tabs belong to the feed, so they fold with it to
    /// its own side of the hinge rather than straddling it.
    private final Container body = new Container(new BorderLayout());
    /// The second pane: live activity, or the conversation of a post tapped in
    /// the feed. Beside the feed on a wide screen and on each side of the hinge
    /// of an unfolded phone; folded away on a phone, where a notice drops in
    /// over the feed instead and a post opens on its own screen.
    private final Container side = new Container(new BorderLayout());
    private final ActivityPane activity = new ActivityPane();
    private final FoldLayout fold;
    private static FeedForm shown;
    /// Reaching a level: a tick of the phone. The bar itself glows and says
    /// so; nothing covers the feed, which the reader is in the middle of.
    private final Xp.Listener levels = (gained, levelled) -> {
        if (levelled && Nav.isHome(form())) {
            CN.vibrate(30);
        }
    };
    private Button bell;
    private FeedView view;
    private String feed = "";

    public FeedForm() {
        form = new Form("", new LayeredLayout()) {
            @Override
            protected void onFoldChanged(FoldState state) {
                folded();
            }
        };
        form.setUIID("PzForm");
        form.setName("Feed");
        Ui.watch(form);
        form.getToolbar().hideToolbar();
        form.setScrollable(false);
        form.addSizeChangedListener(e -> folded());
        menu = new Menu(form, Nav.FEED);
        body.add(BorderLayout.CENTER, Ui.empty(FontImage.MATERIAL_DYNAMIC_FEED, "Loading", null));
        Container screen = new Container(new BorderLayout());
        screen.setUIID("PzForm");
        screen.setSafeArea(true);
        // A desktop window or a tablet always has room for both panes; a phone
        // has it only when it unfolds.
        fold = new FoldLayout(CN.isTablet() || CN.isDesktop() ? FoldLayout.FALLBACK_SPLIT
                : FoldLayout.FALLBACK_PRIMARY_ONLY);
        fold.setSplitRatio(0.62f);
        // Long enough to be seen: as the phone bends, the wide feed slides
        // back to its own half of the hinge rather than snapping there.
        fold.setFoldAnimationDuration(650);
        Container panes = new Container(fold);
        panes.setName("panes");
        side.setUIID("PzSide");
        side.setName("side");
        side.add(BorderLayout.CENTER, activity.view());
        center.add(BorderLayout.CENTER, body);
        panes.add(FoldLayout.PRIMARY, center);
        panes.add(FoldLayout.SECONDARY, side);
        screen.add(BorderLayout.CENTER, panes);
        form.add(screen);
        menu.install();
        this.screen = screen;
    }

    @Override
    public Form form() {
        return form;
    }

    /// Whether the second pane is on screen now.
    private boolean beside() {
        if (fold.getFallback() == FoldLayout.FALLBACK_SPLIT) {
            return true;
        }
        FoldState state = FoldState.current(form);
        return state != null && state.isSeparating();
    }

    /// Shows or hides the second pane as the fold says: a collapsed pane must
    /// not take focus or answer taps it is not drawn for.
    private void folded() {
        // An unfolded book-style phone is as wide as a small tablet: split it
        // too, not only when the hinge separates the panes.
        if (!CN.isTablet() && !CN.isDesktop()) {
            fold.setFallback(CN.getDisplayWidth() > CN.getDisplayHeight() * 11 / 10
                    ? FoldLayout.FALLBACK_SPLIT : FoldLayout.FALLBACK_PRIMARY_ONLY);
        }
        boolean on = beside();
        if (side.isHidden() == on) {
            side.setHidden(!on);
        }
    }

    /// Opens `post` in the second pane when it is on screen.
    ///
    /// @return false when there is no second pane, so the post opens on a
    /// screen of its own
    static boolean openBeside(final PostDto post) {
        final FeedForm home = shown;
        if (home == null || home.form != CN.getCurrentForm() || !home.beside()) {
            return false;
        }
        Container talk = new Container(new BorderLayout());
        talk.setName("conversation");
        Button live = Ui.link("Back to live activity", "live-activity", e -> home.showActivity());
        home.side.removeAll();
        home.side.add(BorderLayout.NORTH, FlowLayout.encloseIn(live));
        home.side.add(BorderLayout.CENTER, talk);
        home.side.revalidate();
        PostForm.embed(talk, post, home::showActivity,
                Math.max(CN.convertToPixels(40f), home.side.getWidth() - CN.convertToPixels(6f)));
        return true;
    }

    private void showActivity() {
        side.removeAll();
        side.add(BorderLayout.CENTER, activity.view());
        side.animateLayout(250);
    }

    /// A notice that just arrived: a row in the activity pane (or a chip over
    /// the feed when the pane is folded away), the bell rings, the post it is
    /// about cheers on screen, and the points go to the reader's level.
    private void arrived(Map<String, Object> frame) {
        // A chip only over the home screen itself: dropping in over the
        // composer or a post it covered what the member was reading or typing.
        // The notice is still counted, and waits in the pane and the bell.
        int points = activity.arrived(frame, !beside() && com.codename1.ui.CN.getCurrentForm() == form);
        String kind = ActivityPane.kind(frame);
        Object postId = frame.get("postId");
        if (view != null && postId != null) {
            PostView card = view.shownView(String.valueOf(postId));
            if (card != null) {
                card.cheer(kind);
            }
        }
        if (bell != null) {
            Burst.from(bell, FontImage.MATERIAL_NOTIFICATIONS_ACTIVE, 0xf59e0b);
        }
        Xp.earn(points);
    }

    @Override
    public void start() {
        // A new home replaces the old one; the old one's listener must not keep
        // it, and its whole screen, alive in the static list.
        if (shown != null && shown != this) {
            Xp.forget(shown.levels);
        }
        shown = this;
        folded();
        Xp.listen(levels);
        PostCache.clear();
        Unread.listen(this::unread);
        LiveChannel.listen(new LiveChannel.Adapter() {
            @Override
            public void changed(String type, Map<String, Object> frame) {
                if ("network".equals(type)) {
                    Network.frame(type, frame);
                } else if ("notification".equals(type)) {
                    Unread.bump();
                    arrived(frame);
                    if (view != null) {
                        view.recount();
                    }
                }
            }
        });
        if (Network.get() == null) {
            Network.load(() -> {
                if (!Nav.isHome(form)) {
                    return;
                }
                if (Network.get() == null) {
                    body.removeAll();
                    body.add(BorderLayout.CENTER, Ui.empty(FontImage.MATERIAL_CLOUD_OFF,
                            "The network could not be read", null));
                    body.add(BorderLayout.SOUTH, FlowLayout.encloseCenter(Ui.link("Try again", "retry",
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
        title.setUIID("PzHomeTitle");
        title.add(BorderLayout.WEST, menu.flatButton());
        Label brand = new Label(network.name() == null ? "" : network.name(), "PzHomeBrand");
        brand.setShouldLocalize(false);
        brand.getAllStyles().setFgColor(Network.primary());
        title.add(BorderLayout.CENTER, brand);
        bell = Ui.flat(FontImage.MATERIAL_NOTIFICATIONS_NONE, "notifications",
                e -> NotificationsForm.show(form));
        bell.setBadgeUIID("PzUnread");
        title.add(BorderLayout.EAST, bell);
        Container choices = Ui.choice("feeds", labels.toArray(new String[0]), values.toArray(new String[0]),
                feed, value -> show(value));
        choices.setUIID("PzFeedTabs");
        Container top = BoxLayout.encloseY(title, FlowLayout.encloseCenter(new com.codenameone.examples.plaza.ui.XpBar()));
        top.setUIID("PzHomeBar");
        if (values.size() > 1) {
            top.add(FlowLayout.encloseCenter(choices));
        }
        unread();
        center.add(BorderLayout.NORTH, top);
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
        body.removeAll();
        Container content = view.view();
        if (!Network.postable().isEmpty()) {
            FloatingActionButton fab = FloatingActionButton.createFAB(FontImage.MATERIAL_EDIT);
            fab.setName("compose");
            fab.getAllStyles().setBgColor(Network.primary());
            fab.addActionListener(e -> ComposeForm.show(form, view::reload));
            content = fab.bindFabToContainer(content);
        }
        body.add(BorderLayout.CENTER, content);
        form.revalidate();
        view.reload();
    }
}
