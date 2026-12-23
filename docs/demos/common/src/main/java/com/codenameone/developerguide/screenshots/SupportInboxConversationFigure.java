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

import com.codename1.messaging.support.SupportInbox;
import com.codename1.ui.Button;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Display;
import com.codename1.ui.Form;

/// A web visitor's conversation open in the team's inbox, with the page they
/// came from and the team's actions.
class SupportInboxConversationFigure implements GuideFigure {

    @Override
    public String id() {
        return "support-inbox-conversation";
    }

    @Override
    public Form build() {
        return SupportInbox.show(SupportFigureData.server, SupportFigureData.AGENT_TOKEN);
    }

    @Override
    public void afterShow(Form form) {
        SupportFigureData.waitForText(form, "Leo Park");
        Button row = find(form, "Leo Park");
        if (row == null) {
            throw new IllegalStateException("Leo Park is not in the inbox");
        }
        row.pressed();
        row.released();
        SupportFigureData.waitForText(Display.getInstance().getCurrent(), "team of 12");
        // The visitor's "Seen" mark comes with the conversation's details, a
        // second answer after the messages. A picture taken between the two
        // lacks it, and the figure then differs from one run to the next.
        SupportFigureData.waitForText(Display.getInstance().getCurrent(), "Seen");
    }

    private static Button find(Container c, String text) {
        for (int i = 0; i < c.getComponentCount(); i++) {
            Component k = c.getComponentAt(i);
            if (k instanceof Button && text.equals(((Button) k).getText())) {
                return (Button) k;
            }
            if (k instanceof Container) {
                Button b = find((Container) k, text);
                if (b != null) {
                    return b;
                }
            }
        }
        return null;
    }

    @Override
    public boolean fillsViewport() {
        return true;
    }
}
