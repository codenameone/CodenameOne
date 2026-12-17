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
package com.codenameone.office.edit;

import com.codename1.ui.CN;
import com.codename1.ui.Form;
import com.codename1.ui.layouts.BorderLayout;

/// The screen tour's way to the presenter view. A show puts it on a second display, which a
/// one-window capture never sees, so the tour shows the same view on a form of its own.
public final class PresenterTour {
    private static Form editor;

    private PresenterTour() {
    }

    /// Remembers the editor the show is started from, to return to.
    public static void begin() {
        editor = CN.getCurrentForm();
    }

    /// Shows the presenter view of the running show.
    /// The audience's screen in the main window: on a desktop the show runs in a borderless
    /// window of its own, which a capture of the main window never sees.
    public static void audience() {
        Presenting p = Presenting.active();
        if (p == null) {
            throw new IllegalStateException("no show is running");
        }
        PresentShow seen = new PresentShow(p.getShow().getPresentation());
        seen.follow(p.getShow());
        Form f = new Form(new BorderLayout());
        f.getToolbar().hideToolbar();
        f.setUIID("SlideShowForm");
        f.add(BorderLayout.CENTER, seen);
        f.show();
    }

    public static void show() {
        Presenting p = Presenting.active();
        if (p == null) {
            throw new IllegalStateException("no show is running");
        }
        PresentShow next = new PresentShow(p.getShow().getPresentation());
        next.follow(p.getShow());
        Form f = new Form(new BorderLayout());
        f.getToolbar().hideToolbar();
        f.setUIID("SlideShowForm");
        f.add(BorderLayout.CENTER, new PresenterView(p.getShow(), next));
        f.show();
    }

    /// Ends the show and returns to the editor.
    public static void exit() {
        Presenting p = Presenting.active();
        if (p != null) {
            p.exit();
        }
        if (editor != null) {
            editor.showBack();
            editor = null;
        }
    }
}
