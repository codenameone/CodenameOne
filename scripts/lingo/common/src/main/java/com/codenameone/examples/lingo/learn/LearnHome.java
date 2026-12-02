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
package com.codenameone.examples.lingo.learn;

import com.codename1.appkit.Net;
import com.codename1.appkit.Skeleton;
import com.codename1.ui.Button;
import com.codename1.ui.CN;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.FontImage;
import com.codename1.ui.Form;
import com.codename1.ui.Label;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.layouts.GridLayout;
import com.codenameone.examples.lingo.api.CourseDto;
import com.codenameone.examples.lingo.api.LiveSessionDto;
import com.codenameone.examples.lingo.api.StatsDto;
import com.codenameone.examples.lingo.api.UserDto;
import com.codenameone.examples.lingo.live.LiveChannel;
import com.codenameone.examples.lingo.net.Api;
import com.codenameone.examples.lingo.net.Session;
import com.codenameone.examples.lingo.ui.Lang;
import com.codenameone.examples.lingo.ui.Nav;
import com.codenameone.examples.lingo.ui.Ui;
import java.util.ArrayList;
import java.util.List;

/// The learner's home: four tabs -- Today, Courses, Live and Me -- under one
/// bar. Today is the dashboard: the streak, the day's goal as a ring, the
/// course to carry on with, the week, and what is live soon.
public final class LearnHome implements Nav.Home {
    static final String TODAY = "today";
    static final String COURSES = "courses";
    static final String LIVE = "live";
    static final String ME = "me";

    private static final String[] TABS = {TODAY, COURSES, LIVE, ME};
    private static final String[] TAB_NAMES = {"Today", "Courses", "Live", "Me"};
    private static final char[] TAB_ICONS = {FontImage.MATERIAL_HOME, FontImage.MATERIAL_SCHOOL,
        FontImage.MATERIAL_SENSORS, FontImage.MATERIAL_PERSON};

    private static LearnHome current;

    private Form form;
    private final Button[] tabs = new Button[TABS.length];
    /// Kept across a rebuild: a change of theme or language builds the home
    /// screen again, and should not move the learner off the tab they were on.
    private static String tab = TODAY;
    private Component shown;

    /// The newest numbers, for the screens that show them.
    static StatsDto stats;
    static List<CourseDto> courses = new ArrayList<CourseDto>();

    @Override
    public void start() {
        current = this;
        form = Ui.form("", "LearnHome");
        form.getToolbar().hideToolbar();
        form.setUIID("LnCanvas");
        form.getContentPane().setUIID("LnCanvas");
        Container bar = new Container(new GridLayout(1, TABS.length));
        bar.setUIID("LnTabBar");
        bar.setSafeArea(true);
        for (int iter = 0; iter < TABS.length; iter++) {
            final String id = TABS[iter];
            Button b = new Button(Lang.tr(TAB_NAMES[iter]), "LnTab");
            b.setName("tab-" + id);
            FontImage.setMaterialIcon(b, TAB_ICONS[iter], 3.8f);
            b.setTextPosition(Component.BOTTOM);
            b.setGap(CN.convertToPixels(0.4f));
            b.addActionListener(e -> select(id));
            tabs[iter] = b;
            bar.add(b);
        }
        form.add(BorderLayout.SOUTH, bar);
        LiveChannel.listen(new LiveChannel.Adapter() {
            @Override
            public void sessionChanged(String id, String state) {
                if (Nav.isHome(form) && (LIVE.equals(tab) || TODAY.equals(tab))) {
                    select(tab);
                }
            }
        });
        select(tab);
    }

    @Override
    public Form form() {
        return form;
    }

    /// Back to the home screen, on `tab`, refreshed: after a lesson, a
    /// purchase, a certificate.
    public static void showTab(String tab) {
        if (current == null || !Nav.isHome(current.form)) {
            Nav.home();
            return;
        }
        current.select(tab);
        current.form.showBack();
    }

    /// Signing out: the next person starts on Today, with nothing of the
    /// last one's numbers.
    public static void forget() {
        tab = TODAY;
        stats = null;
        courses = new ArrayList<CourseDto>();
    }

    public static Form homeForm() {
        return current == null ? null : current.form;
    }

    void select(String id) {
        tab = id;
        for (int iter = 0; iter < TABS.length; iter++) {
            boolean on = TABS[iter].equals(id);
            tabs[iter].setUIID(on ? "LnTabOn" : "LnTab");
            FontImage.setMaterialIcon(tabs[iter], TAB_ICONS[iter], 3.8f);
        }
        Component next;
        if (COURSES.equals(id)) {
            next = CatalogTab.build(form);
        } else if (LIVE.equals(id)) {
            next = LiveTab.build(form);
        } else if (ME.equals(id)) {
            next = MeTab.build(form);
        } else {
            next = today();
        }
        if (shown != null) {
            shown.remove();
        }
        shown = next;
        form.add(BorderLayout.CENTER, next);
        form.revalidate();
    }

    // ------------------------------------------------------------- today

    private Container today() {
        final Container page = new Container(BoxLayout.y());
        page.setUIID("LnCanvas");
        page.setScrollableY(true);
        page.setScrollVisible(false);
        page.setSafeArea(true);
        page.setName("today");
        page.add(top());
        page.add(new Skeleton(4, "LnSkeleton"));
        Api.learn().stats(Net.to(s -> {
            stats = s;
            Api.learn().courses(Net.to(list -> {
                courses = list;
                fill(page, s, list);
            }, Ui::fail));
        }, Ui.failed(page, () -> select(TODAY))));
        Ui.pull(page, () -> select(TODAY));
        return page;
    }

    private Container top() {
        UserDto user = Session.user();
        String name = user == null ? "" : first(user.displayName());
        Container top = new Container(new BorderLayout());
        top.setUIID("LnHomeTop");
        Container words = new Container(BoxLayout.y());
        words.add(Ui.text(Lang.tr(greeting()) + (name.length() > 0 ? ", " + name : ""),
                "LnHello"));
        words.add(new Label(Lang.tr("Ready for today's practice?"), "LnHelloSub"));
        top.add(BorderLayout.CENTER, words);
        top.setName("home-top");
        return top;
    }

    private void fill(Container page, StatsDto s, List<CourseDto> list) {
        page.removeAll();
        Container top = top();
        Container chips = new Container(BoxLayout.x());
        Label streak = Kit.pill(FontImage.MATERIAL_LOCAL_FIRE_DEPARTMENT, "" + s.streak(),
                "LnStreakChip");
        streak.setName("streak");
        chips.add(streak);
        chips.add(Kit.pill(FontImage.MATERIAL_BOLT, "" + s.xp(), "LnXpChip"));
        // Above the greeting, not beside it: a name and two numbers do not
        // share a phone's width without one of them being cut.
        top.add(BorderLayout.NORTH, BorderLayout.east(chips));
        page.add(top);
        page.add(hero(s, list));
        page.add(week(s));
        List<CourseDto> mine = new ArrayList<CourseDto>();
        List<CourseDto> discover = new ArrayList<CourseDto>();
        for (CourseDto c : list) {
            (c.enrolled() ? mine : discover).add(c);
        }
        if (!mine.isEmpty()) {
            page.add(Kit.section("Your courses", "All", () -> select(COURSES)));
            page.add(row(mine));
        }
        if (!discover.isEmpty()) {
            page.add(Kit.section(mine.isEmpty() ? "Start learning" : "Discover", "Browse",
                    () -> select(COURSES)));
            page.add(row(discover));
        }
        page.add(Kit.section("Live soon", "See all", () -> select(LIVE)));
        final Container live = new Container(BoxLayout.y());
        page.add(live);
        Api.community().sessions(Net.to(sessions -> {
            int shownCount = 0;
            for (LiveSessionDto session : sessions) {
                if (!"ended".equals(session.state()) && shownCount < 2) {
                    live.add(LiveTab.card(form, session));
                    shownCount++;
                }
            }
            if (shownCount == 0) {
                live.add(Ui.text(Lang.tr("No live classes are scheduled yet."), "LnScreenText"));
            }
            page.revalidate();
        }, (status, message) -> { }));
        Container more = new Container(new GridLayout(1, 2));
        more.add(MeTab.tile(FontImage.MATERIAL_EMOJI_EVENTS, "" + s.level(), "Level",
                "home-badges", () -> AchievementsForm.show(form)));
        more.add(MeTab.tile(FontImage.MATERIAL_LEADERBOARD, Lang.tr("This week"), "Leaderboard",
                "home-board", () -> LeaderboardForm.show(form)));
        Container wrap = new Container(BoxLayout.y());
        wrap.getAllStyles().setPaddingUnit(com.codename1.ui.plaf.Style.UNIT_TYPE_DIPS);
        wrap.getAllStyles().setPadding(4, 4, 8, 8);
        wrap.add(more);
        page.add(Kit.section("Progress", null, null));
        page.add(wrap);
        page.revalidate();
    }

    /// The day's goal, and the lesson to do next.
    private Container hero(StatsDto s, List<CourseDto> list) {
        final CourseDto next = nextCourse(list);
        Container card = new Container(new BorderLayout());
        card.setUIID("LnHeroCard");
        card.setName("hero");
        Container words = new Container(BoxLayout.y());
        Button go;
        if (next != null) {
            words.add(new Label(Lang.tr("CONTINUE"), "LnHeroKicker"));
            words.add(Ui.text(next.title(), "LnContinueTitle"));
            words.add(new Label(Lang.tr("Lesson {0} of {1}", "" + Math.min(next.lessons(),
                    next.completedLessons() + 1), "" + next.lessons()), "LnDashText"));
            go = new Button(Lang.tr("Practice now"), "LnHeroButton");
            go.addActionListener(e -> CourseForm.continueCourse(next.id(), form));
        } else {
            words.add(new Label(Lang.tr("WELCOME"), "LnHeroKicker"));
            words.add(Ui.text(Lang.tr("Pick your first course"), "LnDashTitle"));
            words.add(Ui.text(Lang.tr("An AI tutor that listens, on your phone."), "LnDashText"));
            go = new Button(Lang.tr("Browse courses"), "LnHeroButton");
            go.addActionListener(e -> select(COURSES));
        }
        FontImage.setMaterialIcon(go, FontImage.MATERIAL_PLAY_ARROW, 3.4f);
        go.setName("practice");
        card.add(BorderLayout.CENTER, words);
        // Under both columns, so the label never competes with the ring.
        Container foot = BorderLayout.west(go);
        foot.getAllStyles().setPaddingUnit(com.codename1.ui.plaf.Style.UNIT_TYPE_DIPS);
        foot.getAllStyles().setPaddingTop(3);
        card.add(BorderLayout.SOUTH, foot);
        int goal = Math.max(1, s.dailyGoal());
        Kit.Ring ring = new Kit.Ring("LnGoalRing", "LnGoalTrack", 17,
                Math.min(1f, s.todayXp() / (float) goal), Math.min(s.todayXp(), goal) + "/" + goal);
        ring.setName("goal");
        Container side = new Container(BoxLayout.y());
        side.add(ring);
        side.add(new Label(s.todayXp() >= goal ? Lang.tr("Goal met!") : Lang.tr("XP today"),
                "LnGoalCaption"));
        card.add(BorderLayout.EAST, BorderLayout.centerAbsolute(side));
        return card;
    }

    /// The week's streak, a dot a day ending today.
    private Container week(StatsDto s) {
        Container panel = new Container(BoxLayout.y());
        panel.setUIID("LnBlock");
        Container days = new Container(new GridLayout(1, 7));
        String[] names = {"S", "M", "T", "W", "T", "F", "S"};
        long now = System.currentTimeMillis();
        java.util.Calendar cal = java.util.Calendar.getInstance();
        List<Integer> week = s.week();
        for (int iter = 6; iter >= 0; iter--) {
            cal.setTime(new java.util.Date(now - iter * 86400000L));
            int dow = cal.get(java.util.Calendar.DAY_OF_WEEK) - 1;
            int index = 6 - iter;
            boolean done = week != null && index < week.size() && week.get(index).intValue() > 0;
            Container day = new Container(BoxLayout.y());
            String uiid = done ? "LnWeekDotDone" : iter == 0 ? "LnWeekDotToday" : "LnWeekDot";
            char icon = done ? FontImage.MATERIAL_LOCAL_FIRE_DEPARTMENT
                    : iter == 0 ? FontImage.MATERIAL_RADIO_BUTTON_CHECKED
                    : FontImage.MATERIAL_CIRCLE;
            day.add(Kit.glyph(icon, uiid, 4.4f));
            day.add(new Label(names[dow], "LnWeekDay"));
            days.add(day);
        }
        panel.add(days);
        String note = s.streak() == 0 ? Lang.tr("Do a lesson today to start a streak.")
                : s.streak() == 1 ? Lang.tr("1 day streak. Come back tomorrow!")
                : Lang.tr("{0} day streak. Best: {1}.", "" + s.streak(), "" + s.bestStreak());
        if (s.freezes() > 0) {
            note += Ui.DOT + Lang.tr("{0} freezes", "" + s.freezes());
        }
        panel.add(Ui.text(note, "LnWeekNote"));
        panel.setName("week");
        return panel;
    }

    private Container row(List<CourseDto> list) {
        Container row = new Container(BoxLayout.x());
        row.setUIID("LnScrollX");
        row.setScrollableX(true);
        row.setScrollVisible(false);
        for (final CourseDto c : list) {
            row.add(Kit.courseCard(c, 46, () -> CourseForm.show(c.id(), form)));
        }
        return row;
    }

    static CourseDto nextCourse(List<CourseDto> list) {
        CourseDto best = null;
        for (CourseDto c : list) {
            if (c.enrolled() && c.completedLessons() < c.lessons()) {
                if (best == null || c.completedLessons() > best.completedLessons()) {
                    best = c;
                }
            }
        }
        return best;
    }

    private static String greeting() {
        int hour = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY);
        return hour < 12 ? "Good morning" : hour < 18 ? "Good afternoon" : "Good evening";
    }

    static String first(String name) {
        if (name == null) {
            return "";
        }
        int space = name.indexOf(' ');
        return space > 0 ? name.substring(0, space) : name;
    }
}
