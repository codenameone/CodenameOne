/*
 * Copyright (c) 2026, Codename One and/or its affiliates. All rights reserved.
 * DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
 * This code is free software; you can redistribute it and/or modify it
 * under the terms of the GNU General Public License version 2 only, as
 * published by the Free Software Foundation.  Codename One designates this
 * particular file as subject to the "Classpath" exception as provided
 * by Oracle in the LICENSE file that accompanied this code.
 *
 * This code is distributed in the hope that it will be useful, but WITHOUT
 * ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or
 * FITNESS FOR A PARTICULAR PURPOSE.  See the GNU General Public License
 * version 2 for more details (a copy is included in the LICENSE file that
 * accompanied this code).
 *
 * You should have received a copy of the GNU General Public License version
 * 2 along with this work; if not, write to the Free Software Foundation,
 * Inc., 51 Franklin St, Fifth Floor, Boston, MA 02110-1301 USA.
 *
 * Please contact Codename One through http://www.codenameone.com/ if you
 * need additional information or have any questions.
 */
package com.example;

import com.codename1.components.InteractionDialog;
import com.codename1.system.Lifecycle;
import com.codename1.ui.Button;
import com.codename1.ui.CN;
import com.codename1.ui.Form;
import com.codename1.ui.Label;
import com.codename1.ui.layouts.BoxLayout;
import java.util.concurrent.atomic.AtomicBoolean;

/** An application that waits for the user where it could go on: in its start and in a tap. */
public class WaitingApp extends Lifecycle {
    private final AtomicBoolean in = new AtomicBoolean();
    private final AtomicBoolean sure = new AtomicBoolean();

    @Override
    public void runApp() {
        Form sign = new Form("Sign in", BoxLayout.y());
        sign.add(button("Enter", () -> in.set(true)));
        sign.show();
        await(in);

        Form home = new Form("Basket", BoxLayout.y());
        // The words of a button, on a label before it. The button itself is called something else.
        home.add(new Label("Pay"));
        Button pay = button("Pay", () -> home.setTitle("Paid"));
        pay.setAccessibilityText("Pay the order");
        home.add(pay);
        home.add(button("Delete", () -> {
            InteractionDialog ask = new InteractionDialog("Sure?");
            ask.setLayout(BoxLayout.y());
            ask.add(button("Yes", () -> sure.set(true)));
            ask.show(100, 100, 20, 20);
            await(sure);
            ask.dispose();
            home.setTitle("Deleted");
        }));
        home.show();
    }

    private static Button button(String text, Runnable then) {
        Button b = new Button(text);
        b.addActionListener(e -> then.run());
        return b;
    }

    private static void await(AtomicBoolean done) {
        CN.invokeAndBlock(() -> {
            try {
                while (!done.get()) {
                    Thread.sleep(50);
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
    }
}
