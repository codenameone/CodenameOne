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
package com.codename1.extension;

/// A running `Guide`, returned by `BrowserExtension.startGuide(Guide, GuideListener)`.
public final class GuideSession {
    /// The guide is running.
    public static final int STATE_RUNNING = 0;

    /// The user sent the collected values.
    public static final int STATE_COMPLETED = 1;

    /// The guide ended without values.
    public static final int STATE_CANCELLED = 2;

    private final String id;
    private final Guide guide;
    private final GuideListener listener;
    private int state = STATE_RUNNING;
    private int step;

    GuideSession(String id, Guide guide, GuideListener listener) {
        this.id = id;
        this.guide = guide;
        this.listener = listener;
    }

    /// Returns the session id the extension knows this run by.
    ///
    /// #### Returns
    ///
    /// the session id
    public String getId() {
        return id;
    }

    /// Returns the guide.
    ///
    /// #### Returns
    ///
    /// the guide, or null for an outcome delivered to the recovery listener
    public Guide getGuide() {
        return guide;
    }

    /// Returns the state: one of the `STATE_` constants.
    ///
    /// #### Returns
    ///
    /// the state
    public int getState() {
        return state;
    }

    /// Returns the index of the step the user is on.
    ///
    /// #### Returns
    ///
    /// the step index, counting from 0
    public int getStep() {
        return step;
    }

    /// Ends the guide: the extension closes its panel, and the listener's `cancelled` is called
    /// with the reason `app`. Does nothing once the guide has ended. Should the user's Send have
    /// reached the extension first, the completion still arrives, at the listener set with
    /// `BrowserExtension.setRecoveryListener`.
    public void cancel() {
        if (state != STATE_RUNNING) {
            return;
        }
        BrowserExtension.cancelGuide(this);
    }

    GuideListener getListener() {
        return listener;
    }

    void setStep(int step) {
        this.step = step;
    }

    void setState(int state) {
        this.state = state;
    }
}
