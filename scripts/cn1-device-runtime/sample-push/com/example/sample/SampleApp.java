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
package com.example.sample;

import com.codename1.components.SpanLabel;
import com.codename1.system.Lifecycle;
import com.codename1.ui.Button;
import com.codename1.ui.Form;
import com.codename1.ui.Label;
import com.codename1.ui.events.ActionEvent;
import com.codename1.ui.events.ActionListener;
import com.codename1.ui.layouts.BoxLayout;

/// The sample "Try a sample push" sends. It arrives the way a program pushed
/// from a computer does, so this is the source a reviewer sees under "View and
/// edit source" -- edit it there and run it again.
public class SampleApp extends Lifecycle {
    private int taps;

    @Override
    public void runApp() {
        Form f = new Form("Sample push", BoxLayout.y());
        f.add(new SpanLabel("This program was sent to the app the same way a computer"
                + " sends one: paired with a code, approved on the device, then run"
                + " by the interpreter."));
        final Label count = new Label("Not tapped yet");
        Button tap = new Button("Tap me");
        tap.addActionListener(new ActionListener() {
            public void actionPerformed(ActionEvent e) {
                taps++;
                count.setText("Tapped " + taps + (taps == 1 ? " time" : " times"));
                count.getParent().revalidate();
            }
        });
        f.add(tap).add(count);
        f.show();
        System.out.println("CN1SS:SAMPLE running");
    }
}
