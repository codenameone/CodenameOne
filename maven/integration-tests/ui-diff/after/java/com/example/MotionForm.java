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

import com.codename1.ui.Button;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Display;
import com.codename1.ui.Form;
import com.codename1.ui.Label;
import com.codename1.ui.Sheet;
import com.codename1.ui.animations.CommonTransitions;
import com.codename1.ui.animations.ComponentAnimation;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.util.UITimer;

/// One button for each way of animating. flows/motion.flow films them all. Six of them are broken, each in its own way.
public class MotionForm extends Form {
    private final Container box = new Container(BoxLayout.y());
    private final Container other = new Container(BoxLayout.y());
    private final Container list = new Container(BoxLayout.y());
    private final Container rows = new Container(BoxLayout.y());

    public MotionForm() {
        super("Motion", BoxLayout.y());
        box.add(new Label("one"));
        box.add(new Label("two"));
        other.add(new Label("three"));
        for (int i = 0; i < 6; i++) {
            rows.add(new Label("row"));
        }
        list.add(rows);
        list.add(new Label("out of view"));
        list.setScrollableY(true);
        list.setPreferredH(rows.getComponentAt(0).getPreferredH() * 2);
        // At the top, so that what an animation pushes around is on the screen.
        add(box);
        add(other);
        add(list);
        add(new Label("below"));
        button("Layout", () -> {
            box.add(new Label("more"));
            animateLayout(600);
        });
        button("Early", () -> {
            box.add(new Label("more"));
            box.revalidate(); // early
            animateLayout(300);
        });
        button("Late", () -> {
            box.add(new Label("more"));
            animateLayout(300);
            UITimer.timer(100, false, this, () -> Display.getInstance().callSerially(() -> revalidate())); // late
        });
        button("Jump", () -> {
            box.add(new Label("more"));
            box.animateLayout(300);
        });
        button("Hierarchy", () -> {
            box.add(new Label("more"));
            getContentPane().animateHierarchy(300);
        });
        button("Unlayout", () -> {
            Label first = (Label) box.getComponentAt(0);
            first.setX(box.getWidth());
            box.animateUnlayout(300, 255, () -> {
                first.remove();
                animateLayout(150);
            });
        });
        button("Replace", () -> box.replace(box.getComponentAt(0), new Label("other"),
                CommonTransitions.createFade(150)));
        button("Sheet", () -> {
            Sheet sheet = new Sheet(null, "Sheet");
            sheet.getContentPane().add(new Label("In the sheet"));
            sheet.show(300);
        });
        button("Next", () -> {
            Form next = new Form("Next", BoxLayout.y());
            next.add(new Label("The next form"));
            setTransitionOutAnimator(CommonTransitions.createSlide(CommonTransitions.SLIDE_HORIZONTAL, true, 300));
            next.show();
        });
        button("Timer", () -> {
            // Runs right before the animation puts everything back, so nobody sees it.
            box.add(new Label("more"));
            animateLayout(300);
            UITimer.timer(100, false, this, () -> revalidate());
        });
        button("Wait", () -> {
            UITimer.timer(50, false, this, () -> Display.getInstance().callSerially(() -> box.getParent().revalidate())); // waiting
            box.add(new Label("more"));
            animateLayoutAndWait(160);
            box.add(new Label("and more"));
            animateLayoutAndWait(160);
        });
        button("Two", () -> {
            box.add(new Label("more"));
            other.add(new Label("more"));
            box.animateLayout(160);
            other.animateLayout(160); // two
        });
        button("Hidden", () -> {
            // What this pushes down is scrolled out of view.
            rows.add(new Label("more"));
            rows.animateLayout(300);
        });
        button("Sequence", () -> {
            // One after the other, both from now on, so the second is half way when its turn comes.
            // Neither gets any larger, so nothing around them has to move.
            last(box);
            last(rows);
            getAnimationManager().addAnimation(ComponentAnimation.sequentialAnimation(
                    box.createAnimateLayout(160), rows.createAnimateLayout(320)));
            UITimer.timer(50, false, this, () -> rows.revalidate()); // the second one waits
        });
        button("Load", () -> {
            // Nothing moves while the data is on its way, and the animation begins only then.
            Display.getInstance().invokeAndBlock(() -> {
                try {
                    Thread.sleep(700);
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                }
            });
            box.add(new Label("loaded"));
            animateLayout(300);
        });
        button("Long", () -> {
            Form next = new Form("Next", BoxLayout.y());
            setTransitionOutAnimator(CommonTransitions.createSlide(CommonTransitions.SLIDE_HORIZONTAL, false, 4000));
            next.show();
        });
    }

    private static void last(Container c) {
        Component first = c.getComponentAt(0);
        first.remove();
        c.add(first);
    }

    private void button(String name, Runnable what) {
        Button b = new Button(name);
        b.addActionListener(e -> what.run());
        add(b);
    }
}
