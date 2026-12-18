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
package com.codenameone.developerguide.screenshots;

import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Display;
import com.codename1.ui.Form;
import com.codename1.ui.Label;
import com.codename1.ui.TextArea;

/// Where the Support Chat figures find their desk. The desktop generator starts
/// a seeded support backend before rendering and fills these in.
public final class SupportFigureData {
    /// The agent token the seeded desk accepts.
    public static final String AGENT_TOKEN = "guide-figures-agent-token-0001";
    /// The desk's base URL, such as http://127.0.0.1:port/support.
    public static String server;
    /// The seeded conversation the app's chat opens.
    public static String appConversation;

    private SupportFigureData() {
    }

    /// Lets the EDT run until a component showing `text` is on the form, so
    /// the picture is taken once the network answered, not before.
    static void waitForText(final Form form, final String text) {
        for (int i = 0; i < 100 && !contains(form, text); i++) {
            Display.getInstance().invokeAndBlock(new Runnable() {
                @Override
                public void run() {
                    try {
                        Thread.sleep(100);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                }
            });
        }
        // no caret in a focused field: it blinks, and the picture would too
        form.setFocused(null);
        form.revalidate();
    }

    private static boolean contains(Container c, String text) {
        for (int i = 0; i < c.getComponentCount(); i++) {
            Component k = c.getComponentAt(i);
            String t = k instanceof Label ? ((Label) k).getText()
                    : k instanceof TextArea ? ((TextArea) k).getText() : null;
            if (t != null && t.indexOf(text) >= 0) {
                return true;
            }
            if (k instanceof Container && contains((Container) k, text)) {
                return true;
            }
        }
        return false;
    }
}
