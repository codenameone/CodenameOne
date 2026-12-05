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

import com.codename1.ui.Container;
import com.codename1.ui.FontImage;
import com.codename1.ui.Form;
import com.codename1.ui.Label;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.layouts.GridLayout;
import com.codenameone.examples.lingo.ai.Tutors;
import com.codenameone.examples.lingo.api.StatsDto;
import com.codenameone.examples.lingo.api.UserDto;
import com.codenameone.examples.lingo.net.Session;
import com.codenameone.examples.lingo.ui.Lang;
import com.codenameone.examples.lingo.ui.Nav;
import com.codenameone.examples.lingo.ui.ProfileForm;
import com.codenameone.examples.lingo.ui.SettingsForm;
import com.codenameone.examples.lingo.ui.Ui;

/// The learner's own page: who they are, their numbers, and the way to
/// everything that is theirs -- badges, certificates, purchases, the AI
/// tutor's model, settings.
final class MeTab {
    private MeTab() {
    }

    static Container build(final Form home) {
        Container page = new Container(BoxLayout.y());
        page.setUIID("LnCanvas");
        page.setScrollableY(true);
        page.setScrollVisible(false);
        page.setSafeArea(true);
        page.setName("me");
        UserDto user = Session.user();
        Container head = new Container(new BorderLayout());
        head.setUIID("LnHomeTop");
        Label avatar = Ui.avatar(user == null ? "" : user.displayName());
        head.add(BorderLayout.WEST, avatar);
        Container words = new Container(BoxLayout.y());
        words.add(new Label(user == null ? "" : user.displayName(), "LnHello"));
        StatsDto s = LearnHome.stats;
        if (s != null) {
            Container chips = new Container(BoxLayout.x());
            chips.add(new Label(Lang.tr("Level {0}", "" + s.level()), "LnKindTag"));
            if (s.pro()) {
                chips.add(new Label("PRO", "LnProChip"));
            }
            words.add(chips);
        }
        head.add(BorderLayout.CENTER, words);
        page.add(head);
        if (s != null) {
            Container grid = new Container(new GridLayout(2, 2));
            // Lined up with the panels below, whose margin is 4 mm: the
            // tiles bring 1.2 mm of their own, so about 2.8 mm more.
            grid.getAllStyles().setPaddingUnit(com.codename1.ui.plaf.Style.UNIT_TYPE_DIPS);
            grid.getAllStyles().setPadding(3, 3, 3, 3);
            grid.add(tile(FontImage.MATERIAL_LOCAL_FIRE_DEPARTMENT, "" + s.streak(),
                    "Day streak", "me-streak", null));
            grid.add(tile(FontImage.MATERIAL_BOLT, "" + s.xp(), "Total XP", "me-xp", null));
            grid.add(tile(FontImage.MATERIAL_MENU_BOOK, "" + s.lessonsDone(), "Lessons",
                    "me-lessons", null));
            grid.add(tile(FontImage.MATERIAL_SCHEDULE, Ui.duration(s.minutes()), "Practised",
                    "me-minutes", null));
            page.add(grid);
        }
        Container list = new Container(BoxLayout.y());
        list.setUIID("LnBlock");
        add(list, FontImage.MATERIAL_EMOJI_EVENTS, "Achievements", "Badges and your level",
                "me-badges", () -> AchievementsForm.show(home));
        add(list, FontImage.MATERIAL_LEADERBOARD, "Leaderboard", "See who is practising most",
                "me-board", () -> LeaderboardForm.show(home));
        add(list, FontImage.MATERIAL_WORKSPACE_PREMIUM, "Certificates",
                "Signed proof of every course you finish", "me-certificates",
                () -> CertificatesForm.show(home));
        add(list, FontImage.MATERIAL_AUTO_AWESOME, "AI tutor",
                Tutors.describe(Tutors.engine().kind()), "me-tutor", () -> TutorForm.show(home));
        add(list, FontImage.MATERIAL_WORKSPACE_PREMIUM, s != null && s.pro() ? "Lingo Pro"
                : "Go Pro", "Unlimited conversations and streak freezes", "me-pro",
                () -> WalletForm.pro(home));
        add(list, FontImage.MATERIAL_RECEIPT_LONG, "Purchases", "Courses, classes and tips",
                "me-wallet", () -> WalletForm.show(home));
        page.add(list);
        Container account = new Container(BoxLayout.y());
        account.setUIID("LnBlock");
        if (user != null && (user.creator() || user.admin())) {
            add(account, FontImage.MATERIAL_VIDEO_CAMERA_FRONT, "Creator studio",
                    "Your courses, classes and earnings", "me-studio",
                    () -> Nav.switchTo(Nav.STUDIO));
        }
        if (user != null && user.admin()) {
            add(account, FontImage.MATERIAL_ADMIN_PANEL_SETTINGS, "Accounts",
                    "Who can sign in, and who teaches", "me-accounts",
                    () -> AccountsForm.show(home));
        }
        add(account, FontImage.MATERIAL_PERSON, "Profile", "Your name and language", "me-profile",
                () -> ProfileForm.show(home, () -> LearnHome.showTab(LearnHome.ME)));
        add(account, FontImage.MATERIAL_SETTINGS, "Settings", "Reminders, theme, privacy",
                "me-settings", () -> SettingsForm.show(home));
        add(account, FontImage.MATERIAL_LOGOUT, "Sign out", null, "sign-out", Nav::signOut);
        page.add(account);
        return page;
    }

    private static void add(Container list, char icon, String title, String detail, String name,
            Runnable open) {
        Container row = Ui.row(icon, Lang.tr(title), detail == null ? null : Lang.tr(detail),
                Kit.glyph(FontImage.MATERIAL_CHEVRON_RIGHT, "LnStepMeta", 4));
        Ui.tap(row, name, e -> open.run());
        list.add(row);
    }

    /// A square with an icon, a number and what it counts.
    static Container tile(char icon, String value, String label, String name, Runnable open) {
        Container tile = new Container(BoxLayout.y());
        tile.setUIID("LnProfileTile");
        tile.add(BorderLayout.west(Kit.glyph(icon, "LnProfileIcon", 4)));
        tile.add(new Label(value, "LnProfileValue"));
        tile.add(new Label(Lang.tr(label), "LnProfileLabel"));
        if (open == null) {
            tile.setName(name);
            return tile;
        }
        Container wrap = new Container(new BorderLayout());
        wrap.add(BorderLayout.CENTER, tile);
        Ui.tap(wrap, name, e -> open.run());
        return wrap;
    }
}
