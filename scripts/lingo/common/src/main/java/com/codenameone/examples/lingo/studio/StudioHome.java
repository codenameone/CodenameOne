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
package com.codenameone.examples.lingo.studio;

import com.codename1.appkit.Net;
import com.codename1.appkit.Skeleton;
import com.codename1.ui.Button;
import com.codename1.ui.Container;
import com.codename1.ui.FontImage;
import com.codename1.ui.Form;
import com.codename1.ui.Label;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.layouts.FlowLayout;
import com.codename1.ui.layouts.GridLayout;
import com.codename1.ui.layouts.LayeredLayout;
import com.codenameone.examples.lingo.api.CourseDto;
import com.codenameone.examples.lingo.api.LiveSessionDto;
import com.codenameone.examples.lingo.api.StudioDto;
import com.codenameone.examples.lingo.api.UserDto;
import com.codenameone.examples.lingo.learn.Kit;
import com.codenameone.examples.lingo.live.LiveChannel;
import com.codenameone.examples.lingo.live.LiveRoom;
import com.codenameone.examples.lingo.net.Api;
import com.codenameone.examples.lingo.net.Session;
import com.codenameone.examples.lingo.ui.Lang;
import com.codenameone.examples.lingo.ui.Nav;
import com.codenameone.examples.lingo.ui.Ui;

/// The creator's studio: what they earned, their courses (drafts and
/// published), their live classes -- and the button to make something new.
public final class StudioHome implements Nav.Home {
    private static StudioHome current;
    private Form form;
    private Container page;

    @Override
    public void start() {
        current = this;
        form = Ui.form("", "StudioHome");
        form.getToolbar().hideToolbar();
        form.setUIID("LnCanvas");
        form.getContentPane().setUIID("LnCanvas");
        page = new Container(BoxLayout.y());
        page.setUIID("LnCanvas");
        page.setScrollableY(true);
        page.setScrollVisible(false);
        page.setSafeArea(true);
        page.setName("studio");
        Button fab = new Button("", "LnFab");
        fab.setName("create");
        FontImage.setMaterialIcon(fab, FontImage.MATERIAL_ADD, 5);
        fab.addActionListener(e -> CourseEditor.create(form));
        Container layers = new Container(new LayeredLayout());
        layers.add(page);
        layers.add(FlowLayout.encloseRightBottom(fab));
        form.add(BorderLayout.CENTER, layers);
        LiveChannel.listen(new LiveChannel.Adapter() {
            @Override
            public void sessionChanged(String id, String state) {
                if (Nav.isHome(form)) {
                    load();
                }
            }
        });
        load();
    }

    @Override
    public Form form() {
        return form;
    }

    /// Back to the studio, refreshed.
    static void back() {
        if (current == null || !Nav.isHome(current.form)) {
            Nav.home();
            return;
        }
        current.load();
        current.form.showBack();
    }

    static Form home() {
        return current == null ? null : current.form;
    }

    void load() {
        page.removeAll();
        page.add(head());
        page.add(new Skeleton(4, "LnSkeleton"));
        page.revalidate();
        Api.studio().studio(Net.to(this::fill, Ui.failed(page, this::load)));
    }

    private Container head() {
        UserDto user = Session.user();
        Container top = new Container(new BorderLayout());
        top.setUIID("LnHomeTop");
        Container words = new Container(BoxLayout.y());
        words.add(new Label(Lang.tr("Studio"), "LnHello"));
        words.add(new Label(user == null ? "" : user.displayName(), "LnHelloSub"));
        top.add(BorderLayout.CENTER, words);
        Container east = new Container(BoxLayout.x());
        if (user != null && user.admin()) {
            // Where a deployment makes its creators: registering makes a learner.
            Button people = new Button("", "LnClose");
            people.setName("accounts");
            FontImage.setMaterialIcon(people, FontImage.MATERIAL_ADMIN_PANEL_SETTINGS, 4);
            people.addActionListener(e -> com.codenameone.examples.lingo.learn.AccountsForm.show(
                    people.getComponentForm()));
            east.add(people);
        }
        if (user != null && user.learner()) {
            Button learn = new Button(Lang.tr("Learn"), "LnKindTag");
            learn.setName("to-learn");
            FontImage.setMaterialIcon(learn, FontImage.MATERIAL_SCHOOL, 3);
            learn.addActionListener(e -> Nav.switchTo(Nav.LEARN));
            east.add(learn);
        } else {
            Button out = new Button("", "LnClose");
            out.setName("sign-out");
            FontImage.setMaterialIcon(out, FontImage.MATERIAL_LOGOUT, 4);
            out.addActionListener(e -> Nav.signOut());
            east.add(out);
        }
        top.add(BorderLayout.EAST, BorderLayout.centerAbsolute(east));
        return top;
    }

    private void fill(StudioDto studio) {
        page.removeAll();
        page.add(head());
        Container earnings = new Container(new BorderLayout());
        earnings.setUIID("LnHeroCard");
        earnings.setName("earnings");
        Container words = new Container(BoxLayout.y());
        words.add(new Label(Lang.tr("YOUR EARNINGS"), "LnHeroKicker"));
        words.add(new Label(Kit.amount(studio.earningsCents()), "LnDashTitle"));
        words.add(new Label(Lang.tr("{0} learners in your courses", "" + studio.learners()),
                "LnDashText"));
        earnings.add(BorderLayout.CENTER, words);
        earnings.add(BorderLayout.EAST, BorderLayout.centerAbsolute(
                Kit.glyph(FontImage.MATERIAL_SAVINGS, "LnGoalRing", 9)));
        page.add(earnings);
        int published = 0;
        for (CourseDto c : studio.courses()) {
            published += c.published() ? 1 : 0;
        }
        Container stats = new Container(new GridLayout(1, 3));
        stats.getAllStyles().setPaddingUnit(com.codename1.ui.plaf.Style.UNIT_TYPE_DIPS);
        stats.getAllStyles().setPadding(0, 0, 5, 5);
        stats.add(stat("" + published, Lang.tr("Published")));
        stats.add(stat("" + (studio.courses().size() - published), Lang.tr("Drafts")));
        stats.add(stat("" + studio.sessions().size(), Lang.tr("Live classes")));
        page.add(stats);

        page.add(Kit.section("Courses", "New", () -> CourseEditor.create(form)));
        if (studio.courses().isEmpty()) {
            page.add(Ui.empty(FontImage.MATERIAL_VIDEO_LIBRARY, Lang.tr("Teach what you know"),
                    Lang.tr("Make a course of videos, phrases and conversations.")));
        }
        for (final CourseDto c : studio.courses()) {
            Container row = new Container(new BorderLayout());
            row.setUIID("LnLiveCard");
            Label cover = new Label(com.codenameone.examples.lingo.api.Languages.code(
                    c.language()), Kit.cover(c.accent()));
            Container coverBox = BorderLayout.centerAbsolute(cover);
            coverBox.getAllStyles().setPaddingUnit(com.codename1.ui.plaf.Style.UNIT_TYPE_DIPS);
            coverBox.getAllStyles().setPaddingRight(3);
            row.add(BorderLayout.WEST, coverBox);
            Container text = new Container(BoxLayout.y());
            Container tags = new Container(BoxLayout.x());
            tags.add(new Label(c.published() ? Lang.tr("Published") : Lang.tr("Draft"),
                    c.published() ? "LnKindTag" : "LnDraftTag"));
            text.add(tags);
            text.add(Ui.text(c.title(), "LnStepTitle"));
            text.add(Ui.text(Lang.tr("{0} lessons", "" + c.lessons()) + Ui.DOT
                    + Lang.tr("{0} learners", "" + c.learners()) + Ui.DOT
                    + Kit.money(c.priceCents()), "LnStepMeta"));
            row.add(BorderLayout.CENTER, text);
            Ui.tap(row, "edit-" + c.id(), e -> CourseEditor.edit(c.id(), form));
            page.add(row);
        }

        page.add(Kit.section("Live classes", "Schedule", () -> LiveScheduler.show(form)));
        for (final LiveSessionDto s : studio.sessions()) {
            page.add(session(s));
        }
        if (studio.sessions().isEmpty()) {
            page.add(Ui.text(Lang.tr("Teach a small group on video. Learners book seats, free "
                    + "or paid."), "LnScreenText"));
        }
        Label pad = new Label(" ");
        pad.setPreferredH(com.codename1.ui.CN.convertToPixels(20));
        page.add(pad);
        page.revalidate();
    }

    private Container session(final LiveSessionDto s) {
        Container card = com.codenameone.examples.lingo.learn.LiveTab.card(form, s);
        com.codename1.ui.Component action = null;
        if ("scheduled".equals(s.state())) {
            Button start = new Button(Lang.tr("Go live"), "LnLiveBadge");
            start.setName("start-" + s.id());
            start.addActionListener(e -> Api.studio().start(s.id(), Net.to(live -> {
                LiveRoom.enter(live, form);
            }, Ui::fail)));
            action = start;
        } else if ("live".equals(s.state())) {
            Button end = new Button(Lang.tr("End"), "LnDraftTag");
            end.setName("end-" + s.id());
            end.addActionListener(e -> Api.studio().end(s.id(), Net.to(ended -> load(),
                    Ui::fail)));
            Button join = new Button(Lang.tr("Join"), "LnLiveBadge");
            join.setName("join-" + s.id());
            join.addActionListener(e -> LiveRoom.enter(s, form));
            action = BoxLayout.encloseY(join, end);
        }
        if (action != null) {
            com.codename1.ui.Component old = ((BorderLayout) card.getLayout()).getEast();
            if (old != null) {
                old.remove();
            }
            card.add(BorderLayout.EAST, BorderLayout.centerAbsolute(action));
        }
        return card;
    }

    private static Container stat(String value, String label) {
        Container c = new Container(BoxLayout.y());
        c.setUIID("LnStudioStat");
        c.add(new Label(value, "LnProfileValue"));
        c.add(new Label(label, "LnProfileLabel"));
        return c;
    }
}
