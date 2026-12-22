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
package com.codenameone.office.ui;

import com.codename1.ui.Button;
import com.codename1.ui.CN;
import com.codename1.ui.Form;

/// A button the keyboard reaches and the pointer does not focus: Tab and Shift-Tab walk to
/// it and Space or Enter presses it, as full keyboard access does on a Mac, while a click
/// on it leaves the focus where it was, so formatting the selection from the toolbar keeps
/// the caret and the selection in the text. Its theme's `.selected` state is the focus
/// ring, shown only when the keyboard put the focus there.
public class KeyButton extends Button {
    /// Client property on a form whose pointer is being watched.
    private static final String WATCHED = "office.keyFocusWatched";
    /// True from a pointer press until the events it started have been handled; the form
    /// focuses what was pressed before the button hears the press, so this is read there.
    private static boolean pointing;
    /// When that press came. A press whose release went to another window (a popup closed
    /// by the press) is never cleared there, so a press this old no longer counts.
    private static long pressedAt;
    private static final long STALE_PRESS = 10000;

    /// A button.
    ///
    /// #### Parameters
    ///
    /// - `text`: its label
    /// - `uiid`: its style
    public KeyButton(String text, String uiid) {
        super(text, uiid);
    }

    /// Whether a pointer gesture is under way, during which no key button takes the focus.
    ///
    /// #### Returns
    ///
    /// true while the pointer is down and until its release has been handled
    public static boolean isPointing() {
        return pointing && System.currentTimeMillis() - pressedAt < STALE_PRESS;
    }

    @Override
    public boolean isFocusable() {
        // Never the form's first focus: with nothing focused yet the form picks the
        // first focusable component, and a toolbar button there took the caret away
        // from the document an editor opens on.
        Form f = getComponentForm();
        return super.isFocusable() && !isPointing() && (f == null || f.getFocused() != null);
    }

    /// Answers for the button as it is, not for whether a press may focus it. The form runs
    /// its press listeners, which mark a press under way, before it asks a layer whether
    /// anything under the press responds; answering through the press-gated `isFocusable`,
    /// a key button in a layer (the format bar over a selection) said no, and the press
    /// went to the document under it, which put the caret there and lost the selection.
    @Override
    public boolean respondsToPointerEvents() {
        return super.respondsToPointerEvents() || (isVisible() && isEnabled() && super.isFocusable());
    }

    @Override
    protected void initComponent() {
        super.initComponent();
        Form f = getComponentForm();
        if (f != null && f.getClientProperty(WATCHED) == null) {
            f.putClientProperty(WATCHED, Boolean.TRUE);
            // the press listener runs before the form moves the focus to what was pressed
            f.addPointerPressedListener(e -> {
                pointing = true;
                pressedAt = System.currentTimeMillis();
            });
            // cleared after the release has been handled, which also moves the focus
            f.addPointerReleasedListener(e -> CN.callSerially(() -> pointing = false));
        }
    }
}
