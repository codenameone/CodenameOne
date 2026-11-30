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
import com.codenameone.examples.lingo.api.ReceiptDto;
import com.codenameone.examples.lingo.net.Api;
import com.codenameone.examples.lingo.ui.Lang;
import com.codenameone.examples.lingo.ui.Ui;

/// What the learner bought, and Lingo Pro.
final class WalletForm {
    /// Pro, a month.
    static final int PRO_CENTS = 999;

    private WalletForm() {
    }

    static void show(final Form previous) {
        Form form = Ui.form(Lang.tr("Purchases"), "Wallet");
        form.setUIID("LnCanvas");
        form.getContentPane().setUIID("LnCanvas");
        Ui.back(form, previous);
        final Container page = new Container(BoxLayout.y());
        page.setScrollableY(true);
        page.setScrollVisible(false);
        page.setUIID("LnCanvas");
        page.setName("wallet");
        page.add(new Skeleton(4, "LnSkeleton"));
        form.add(BorderLayout.CENTER, page);
        form.show();
        Api.community().wallet(Net.to(wallet -> {
            page.removeAll();
            if (wallet.receipts().isEmpty()) {
                page.add(Ui.empty(FontImage.MATERIAL_RECEIPT_LONG, Lang.tr("Nothing bought yet"),
                        Lang.tr("Paid courses, live classes and tips show up here.")));
            }
            Container list = new Container(BoxLayout.y());
            list.setUIID("LnBlock");
            for (ReceiptDto r : wallet.receipts()) {
                list.add(Ui.row(icon(r.kind()), r.description(), Ui.day(r.createdAt()),
                        new Label(Kit.money(r.amountCents()), "LnLeaderXp")));
            }
            if (list.getComponentCount() > 0) {
                page.add(list);
            }
            page.revalidate();
        }, Ui.failed(page, null)));
    }

    static void pro(final Form previous) {
        final Form form = Ui.form(Lang.tr("Lingo Pro"), "Pro");
        form.setUIID("LnCanvas");
        form.getContentPane().setUIID("LnCanvas");
        Ui.back(form, previous);
        Container page = new Container(BoxLayout.y());
        page.setScrollableY(true);
        page.setUIID("LnCanvas");
        page.add(Ui.text(Lang.tr("Practise without limits"), "LnScreenTitle"));
        page.add(Ui.text(Lang.tr("Lingo is free. Pro pays for the creators and the servers, "
                + "and gives you more."), "LnScreenText"));
        boolean pro = LearnHome.stats != null && LearnHome.stats.pro();
        page.add(plan(Lang.tr("Free"), Kit.money(0), false, new String[] {
            "Every AI course", "On-device AI tutor", "Signed certificates", "One streak freeze",
        }));
        page.add(plan("Pro", Kit.money(PRO_CENTS) + Lang.tr(" / month"), true, new String[] {
            "Everything in Free", "Cloud AI tutor on any phone", "Three streak freezes a week",
            "10% off live classes", "Support the creators you learn from",
        }));
        form.add(BorderLayout.CENTER, page);
        Container foot = new Container(BoxLayout.y());
        foot.setUIID("LnLessonFoot");
        foot.setSafeArea(true);
        if (pro) {
            foot.add(Kit.pill(FontImage.MATERIAL_VERIFIED, Lang.tr("You're a Pro member. Thank "
                    + "you!"), "LnVerified"));
        } else {
            foot.add(Ui.primary(Lang.tr("Go Pro for {0}", Kit.money(PRO_CENTS)), "go-pro",
                    e -> Checkout.show("pro", "pro", PRO_CENTS, "Lingo Pro",
                            Lang.tr("Monthly, cancel any time"),
                            r -> LearnHome.showTab(LearnHome.ME))));
        }
        form.add(BorderLayout.SOUTH, foot);
        form.show();
    }

    private static Container plan(String name, String price, boolean pro, String[] ticks) {
        Container card = new Container(BoxLayout.y());
        card.setUIID(pro ? "LnPlanPro" : "LnPlan");
        card.add(new Label(name, "LnStepTitle"));
        card.add(new Label(price, "LnPlanPrice"));
        for (String t : ticks) {
            card.add(Kit.pill(FontImage.MATERIAL_CHECK, Lang.tr(t), "LnTick"));
        }
        return card;
    }

    private static char icon(String kind) {
        if ("live".equals(kind)) {
            return FontImage.MATERIAL_SENSORS;
        }
        if ("tip".equals(kind)) {
            return FontImage.MATERIAL_VOLUNTEER_ACTIVISM;
        }
        if ("pro".equals(kind)) {
            return FontImage.MATERIAL_WORKSPACE_PREMIUM;
        }
        return FontImage.MATERIAL_SCHOOL;
    }
}
