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
import com.codename1.ui.Button;
import com.codename1.ui.Container;
import com.codename1.ui.FontImage;
import com.codename1.ui.Label;
import com.codename1.ui.Sheet;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codenameone.examples.lingo.api.PurchaseDto;
import com.codenameone.examples.lingo.api.ReceiptDto;
import com.codenameone.examples.lingo.net.Api;
import com.codenameone.examples.lingo.ui.Lang;
import com.codenameone.examples.lingo.ui.Ui;

/// Paying: a course, a seat in a live class, Pro, or a tip.
///
/// The sample pays with a **simulated** card, which the server records as a
/// real receipt and splits with the creator (70% to them, 30% to the
/// platform). A real app replaces [#pay] with a payment provider -- the
/// platform's in-app purchase through `CommerceManager` for digital goods on
/// iOS and Android, a card processor for the rest -- and the server checks
/// the provider's receipt before it records one.
public final class Checkout {
    /// What a successful payment calls.
    public interface Paid {
        void paid(ReceiptDto receipt);
    }

    private Checkout() {
    }

    public static void show(String kind, String targetId, int cents, String title,
            String detail, Paid paid) {
        Sheet sheet = new Sheet(null, Lang.tr("Checkout"));
        Container c = sheet.getContentPane();
        c.setLayout(BoxLayout.y());
        c.setName("checkout");
        c.add(Ui.text(title, "LnCourseTitle"));
        if (detail != null) {
            c.add(Ui.text(detail, "LnCourseMeta"));
        }
        Container total = new Container(new BorderLayout());
        total.add(BorderLayout.CENTER, new Label(Lang.tr("Total"), "LnCourseMeta"));
        total.add(BorderLayout.EAST, new Label(Kit.money(cents), "LnMoney"));
        c.add(total);
        Label card = Kit.pill(FontImage.MATERIAL_CREDIT_CARD, Lang.tr("Demo card ending 4242"),
                "LnEngine");
        c.add(BorderLayout.west(card));
        if (!"pro".equals(kind)) {
            c.add(Ui.text(Lang.tr("70% goes to the creator."), "LnCourseMeta"));
        }
        Button pay = Ui.primary(Lang.tr("Pay {0}", Kit.money(cents)), "pay", null);
        pay.addActionListener(e -> {
            pay.setEnabled(false);
            pay(kind, targetId, cents, receipt -> {
                sheet.back();
                Ui.say(Lang.tr("Payment complete"));
                paid.paid(receipt);
            }, () -> pay.setEnabled(true));
        });
        c.add(pay);
        sheet.show();
    }

    static void pay(String kind, String targetId, int cents, Paid paid, Runnable failed) {
        Api.community().purchase(new PurchaseDto(kind, targetId, cents, "simulated"),
                Net.to(r -> {
                    com.codenameone.examples.lingo.Telemetry.purchased(kind);
                    paid.paid(r);
                }, (status, message) -> {
                    Ui.fail(status, message);
                    failed.run();
                }));
    }
}
