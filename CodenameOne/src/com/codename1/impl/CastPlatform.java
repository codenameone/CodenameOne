/*
 * Copyright (c) 2012, Codename One and/or its affiliates. All rights reserved.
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
package com.codename1.impl;

import com.codename1.ui.Display;
import com.codename1.util.SuccessCallback;

/// Media casting behind `com.codename1.media.Cast`.
///
/// A port returns its own subclass from the matching `create...Platform()`
/// method of `CodenameOneImplementation`; every default here answers "not
/// supported" so a port that does not override them degrades gracefully.
public class CastPlatform {
    // ---- com.codename1.media.Cast and GoogleCast. kind is Cast.KIND_*.
    public boolean isCastSupported(int kind) {
        return false;
    }

    public boolean showCastRoutePicker(int kind) {
        return false;
    }

    public boolean isCastSessionActive(int kind) {
        return false;
    }

    public boolean castLoad(int kind, String url, String contentType, String title, String subtitle,
            String imageUrl, long startMillis) {
        return false;
    }

    public boolean castControl(int kind, int op, long arg) {
        return false;
    }

    private final SuccessCallback[] castListeners = new SuccessCallback[2];

    public void setCastStateListener(int kind, SuccessCallback<Integer> listener) {
        if (kind >= 0 && kind < castListeners.length) {
            castListeners[kind] = listener;
        }
    }

    /// Reports a cast session state change from a port; delivered on the EDT.
    ///
    /// #### Parameters
    ///
    /// - `kind`: the route kind
    ///
    /// - `state`: the new state
    public void fireCastStateChanged(int kind, int state) {
        if (kind >= 0 && kind < castListeners.length && castListeners[kind] != null) {
            Display.getInstance().callSerially(new CastNotify(castListeners[kind], state));
        }
    }

    private static final class CastNotify implements Runnable {
        private final SuccessCallback listener;
        private final int state;

        CastNotify(SuccessCallback listener, int state) {
            this.listener = listener;
            this.state = state;
        }

        @Override
        public void run() {
            listener.onSucess(Integer.valueOf(state));
        }
    }
}
