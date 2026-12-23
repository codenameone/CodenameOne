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
package com.codename1.impl.html5;

import com.codename1.system.AppUpdates;
import com.codename1.util.SuccessCallback;

/// `AppUpdates` for a web application. The store is the server the page came from: the browser
/// downloads a new version in the background, where the service worker keeps it until the
/// application asks for the switch. The page decides both things (cn1-pwa.js, which the build
/// adds); a page without a service worker never has an update.
final class HTML5AppUpdates implements AppUpdates.Provider {
    @Override
    public void check(final SuccessCallback<AppUpdates.UpdateInfo> callback) {
        // The answer waits for the server and for a download it starts, so not on the EDT.
        new Thread(new Runnable() {
            @Override
            public void run() {
                callback.onSucess(new AppUpdates.UpdateInfo(nativeUpdateReady(), null, null));
            }
        }).start();
    }

    @Override
    public boolean startUpdate(boolean immediate) {
        return nativeStartUpdate();
    }

    private static native boolean nativeUpdateReady();

    /// Answers false when no new version is ready. Otherwise the page reloads in a moment.
    private static native boolean nativeStartUpdate();
}
