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
import com.codename1.ui.Container;
import com.codename1.ui.FontImage;
import com.codename1.ui.Form;
import com.codename1.ui.Label;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.layouts.GridLayout;
import com.codenameone.examples.lingo.api.AchievementDto;
import com.codenameone.examples.lingo.api.StatsDto;
import com.codenameone.examples.lingo.net.Api;
import com.codenameone.examples.lingo.ui.Lang;
import com.codenameone.examples.lingo.ui.Ui;

/// The badges: earned ones in gold, the rest grey with how far along they are.
/// The server decides what was earned; the app only shows it.
public final class AchievementsForm {
    private AchievementsForm() {
    }

    public static void show(Form previous) {
        Form form = Ui.form(Lang.tr("Achievements"), "Achievements");
        form.setUIID("LnCanvas");
        form.getContentPane().setUIID("LnCanvas");
        Ui.back(form, previous);
        final Container page = new Container(BoxLayout.y());
        page.setScrollableY(true);
        page.setScrollVisible(false);
        page.setUIID("LnCanvas");
        page.add(new Skeleton(4, "LnSkeleton"));
        form.add(BorderLayout.CENTER, page);
        form.show();
        Api.learn().stats(Net.to(stats -> Api.learn().achievements(Net.to(list -> {
            page.removeAll();
            page.add(level(stats));
            int earned = 0;
            for (AchievementDto a : list) {
                earned += a.unlocked() ? 1 : 0;
            }
            page.add(Kit.section(Lang.tr("{0} of {1} badges", "" + earned, "" + list.size()),
                    null, null));
            Container grid = new Container(new GridLayout(2));
            grid.getAllStyles().setPaddingUnit(com.codename1.ui.plaf.Style.UNIT_TYPE_DIPS);
            grid.getAllStyles().setPadding(0, 8, 3, 3);
            for (AchievementDto a : list) {
                grid.add(tile(a));
            }
            page.add(grid);
            page.revalidate();
        }, Ui.failed(page, null))), Ui.failed(page, null)));
    }

    private static Container level(StatsDto s) {
        Container card = new Container(new BorderLayout());
        card.setUIID("LnHeroCard");
        Container words = new Container(BoxLayout.y());
        words.add(new Label(Lang.tr("LEVEL {0}", "" + s.level()), "LnHeroKicker"));
        words.add(new Label(Lang.tr("{0} XP", "" + s.xp()), "LnDashTitle"));
        // levelXp is how far into this level the learner is, nextLevelXp how
        // much the level holds.
        int into = s.levelXp();
        int span = Math.max(1, s.nextLevelXp());
        words.add(new Label(Lang.tr("{0} XP to level {1}", "" + Math.max(0, span - into),
                "" + (s.level() + 1)), "LnDashText"));
        card.add(BorderLayout.CENTER, words);
        card.add(BorderLayout.EAST, new Kit.Ring("LnGoalRing", "LnGoalTrack", 16,
                into / (float) span, "" + s.level()));
        card.setName("level");
        return card;
    }

    private static Container tile(AchievementDto a) {
        Container tile = new Container(BoxLayout.y());
        tile.setUIID("LnBadgeTile");
        tile.setName("badge-" + a.id());
        Label icon = Kit.glyph(icon(a.icon()), a.unlocked() ? "LnBadgeIcon" : "LnBadgeIconLocked",
                5.4f);
        tile.add(BorderLayout.centerAbsolute(icon));
        tile.add(Ui.text(a.title(), "LnBadgeName"));
        if (a.unlocked()) {
            tile.add(Ui.text(a.description(), "LnBadgeText"));
        } else {
            tile.add(new Label(Math.min(a.progress(), a.goal()) + " / " + a.goal(),
                    "LnBadgeText"));
            tile.add(new Kit.Bar("LnBarGold", a.goal() <= 0 ? 0
                    : Math.min(1f, a.progress() / (float) a.goal())));
        }
        return tile;
    }

    /// The material icon a badge names.
    static char icon(String name) {
        if ("record_voice_over".equals(name)) {
            return FontImage.MATERIAL_RECORD_VOICE_OVER;
        }
        if ("local_fire_department".equals(name)) {
            return FontImage.MATERIAL_LOCAL_FIRE_DEPARTMENT;
        }
        if ("graphic_eq".equals(name)) {
            return FontImage.MATERIAL_GRAPHIC_EQ;
        }
        if ("forum".equals(name)) {
            return FontImage.MATERIAL_FORUM;
        }
        if ("menu_book".equals(name)) {
            return FontImage.MATERIAL_MENU_BOOK;
        }
        if ("bolt".equals(name)) {
            return FontImage.MATERIAL_BOLT;
        }
        if ("workspace_premium".equals(name)) {
            return FontImage.MATERIAL_WORKSPACE_PREMIUM;
        }
        if ("translate".equals(name)) {
            return FontImage.MATERIAL_TRANSLATE;
        }
        if ("volunteer_activism".equals(name)) {
            return FontImage.MATERIAL_VOLUNTEER_ACTIVISM;
        }
        return FontImage.MATERIAL_STAR;
    }
}
