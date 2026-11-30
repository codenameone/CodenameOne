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
import com.codename1.ui.Container;
import com.codename1.ui.FontImage;
import com.codename1.ui.Form;
import com.codename1.ui.Label;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codenameone.examples.lingo.api.LiveSessionDto;
import com.codenameone.examples.lingo.api.Languages;
import com.codenameone.examples.lingo.live.LiveRoom;
import com.codenameone.examples.lingo.net.Api;
import com.codenameone.examples.lingo.ui.Lang;
import com.codenameone.examples.lingo.ui.Ui;
import java.text.SimpleDateFormat;
import java.util.Date;

/// Live classes with a teacher: scheduled ones to book a seat in, and the
/// ones on air now to walk into.
public final class LiveTab {
    private LiveTab() {
    }

    static Container build(final Form home) {
        final Container page = new Container(BoxLayout.y());
        page.setUIID("LnCanvas");
        page.setScrollableY(true);
        page.setScrollVisible(false);
        page.setSafeArea(true);
        page.setName("live");
        page.add(new Label(Lang.tr("Live classes"), "LnScreenTitle"));
        page.add(Ui.text(Lang.tr("Small groups with a real teacher, on video."),
                "LnScreenText"));
        final Container list = new Container(BoxLayout.y());
        list.add(new Skeleton(3, "LnSkeleton"));
        page.add(list);
        Api.community().sessions(Net.to(sessions -> {
            list.removeAll();
            int count = 0;
            for (LiveSessionDto s : sessions) {
                if (!"ended".equals(s.state())) {
                    list.add(card(home, s));
                    count++;
                }
            }
            if (count == 0) {
                list.add(Ui.empty(FontImage.MATERIAL_SENSORS, Lang.tr("Nothing scheduled"),
                        Lang.tr("Creators schedule live classes from their studio.")));
            }
            page.revalidate();
        }, Ui.failed(list, null)));
        Ui.pull(page, () -> LearnHome.showTab(LearnHome.LIVE));
        return page;
    }

    /// A session as a card: its date, what it is, who teaches, and what to do.
    public static Container card(final Form from, final LiveSessionDto s) {
        Container card = new Container(new BorderLayout());
        card.setUIID("LnLiveCard");
        card.setName("session-" + s.id());
        Container date = new Container(BoxLayout.y());
        date.setUIID("LnLiveDate");
        boolean live = "live".equals(s.state());
        if (live) {
            date.add(Kit.glyph(FontImage.MATERIAL_SENSORS, "LnLiveDay", 5));
            date.add(new Label(Lang.tr("NOW"), "LnLiveWhen"));
        } else {
            date.add(new Label(new SimpleDateFormat("EEE").format(new Date(s.startsAt())),
                    "LnLiveDay"));
            date.add(new Label(new SimpleDateFormat("HH:mm").format(new Date(s.startsAt())),
                    "LnLiveWhen"));
        }
        card.add(BorderLayout.WEST, date);
        Container words = new Container(BoxLayout.y());
        Container tags = new Container(BoxLayout.x());
        tags.add(new Label(live ? Lang.tr("LIVE") : Lang.tr("SOON"),
                live ? "LnLiveBadge" : "LnSoonBadge"));
        words.add(tags);
        words.add(Ui.text(s.title(), "LnStepTitle"));
        words.add(new Label(s.hostName() + Ui.DOT + Languages.name(s.language()) + " "
                + s.level() + Ui.DOT + Ui.duration(s.minutes()), "LnStepMeta"));
        int left = Math.max(0, s.seats() - s.booked());
        words.add(new Label(s.joined() ? Lang.tr("You have a seat")
                : s.mine() ? Lang.tr("You host this")
                : Lang.tr("{0} of {1} seats left", "" + left, "" + s.seats()) + Ui.DOT
                + Kit.money(s.priceCents()), "LnStepMeta"));
        card.add(BorderLayout.CENTER, words);
        Button action;
        if (live && (s.joined() || s.mine())) {
            action = new Button(Lang.tr("Join"), "LnLiveBadge");
            action.addActionListener(e -> LiveRoom.enter(s, from));
        } else if (s.joined() || s.mine()) {
            action = null;
        } else if (left == 0) {
            action = null;
        } else {
            action = new Button(s.priceCents() > 0 ? Kit.money(s.priceCents()) : Lang.tr("Book"),
                    "LnSoonBadge");
            action.addActionListener(e -> book(s, from));
        }
        if (action != null) {
            action.setName("book-" + s.id());
            card.add(BorderLayout.EAST, BorderLayout.centerAbsolute(action));
        }
        return card;
    }

    static void book(final LiveSessionDto s, final Form from) {
        Runnable seated = () -> {
            Ui.say(Lang.tr("Your seat is booked. We'll remind you."));
            LearnHome.showTab(LearnHome.LIVE);
        };
        if (s.priceCents() > 0) {
            Checkout.show("live", s.id(), s.priceCents(), s.title(),
                    Lang.tr("Live with {0}", s.hostName()), r -> seated.run());
        } else {
            Api.community().join(s.id(), Net.to(joined -> seated.run(), Ui::fail));
        }
    }
}
