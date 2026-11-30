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
import com.codenameone.examples.lingo.api.LeaderEntryDto;
import com.codenameone.examples.lingo.net.Api;
import com.codenameone.examples.lingo.ui.Lang;
import com.codenameone.examples.lingo.ui.Ui;

/// Who earned the most experience. Only display names are shown.
public final class LeaderboardForm {
    private LeaderboardForm() {
    }

    public static void show(Form previous) {
        Form form = Ui.form(Lang.tr("Leaderboard"), "Leaderboard");
        form.setUIID("LnCanvas");
        form.getContentPane().setUIID("LnCanvas");
        Ui.back(form, previous);
        final Container page = new Container(BoxLayout.y());
        page.setScrollableY(true);
        page.setScrollVisible(false);
        page.setUIID("LnCanvas");
        page.setName("leaderboard");
        page.add(new Skeleton(6, "LnSkeleton"));
        form.add(BorderLayout.CENTER, page);
        form.show();
        Api.learn().leaderboard(Net.to(list -> {
            page.removeAll();
            page.add(Ui.text(Lang.tr("Earn XP in lessons to climb. Keep your streak for "
                    + "bonus freezes."), "LnScreenText"));
            for (LeaderEntryDto e : list) {
                page.add(row(e));
            }
            page.revalidate();
        }, Ui.failed(page, null)));
    }

    private static Container row(LeaderEntryDto e) {
        Container row = new Container(new BorderLayout());
        row.setUIID(e.me() ? "LnLeaderMe" : "LnLeader");
        row.setName(e.me() ? "leader-me" : "leader-" + e.rank());
        Label rank;
        if (e.rank() <= 3) {
            rank = Kit.glyph(FontImage.MATERIAL_MILITARY_TECH, "LnRankTop", 5);
            rank.setText("" + e.rank());
        } else {
            rank = new Label("" + e.rank(), "LnRank");
        }
        Container west = BoxLayout.encloseX(rank, Ui.avatar(e.displayName()));
        row.add(BorderLayout.WEST, BorderLayout.centerAbsolute(west));
        Container words = new Container(BoxLayout.y());
        words.add(Ui.text(e.me() ? Lang.tr("{0} (you)", e.displayName()) : e.displayName(),
                "LnStepTitle"));
        words.add(Kit.pill(FontImage.MATERIAL_LOCAL_FIRE_DEPARTMENT,
                (e.streak() == 1 ? Lang.tr("1 day") : Lang.tr("{0} days", "" + e.streak())), "LnStepMeta"));
        row.add(BorderLayout.CENTER, words);
        row.add(BorderLayout.EAST, BorderLayout.centerAbsolute(new Label(e.xp() + " XP",
                "LnLeaderXp")));
        return row;
    }
}
