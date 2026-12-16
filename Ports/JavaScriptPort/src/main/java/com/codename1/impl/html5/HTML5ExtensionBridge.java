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

import com.codename1.extension.BrowserExtension;
import com.codename1.extension.spi.ExtensionBridge;

/// Reaches the companion browser extension through the page. The page script
/// `js/cn1-extension-host.js` talks to the extension's content script with `window.postMessage`
/// and queues what the extension sends; this class reaches that script through one host call,
/// `__cn1_ext__`, which runs on the main thread (see `port.js`).
///
/// A daemon thread waits on the `next` operation and hands each message to
/// `BrowserExtension.dispatchMessage(String)`. It starts with the application, before any code asks
/// for the extension, because a tap in the extension's popup can be what opened the application
/// and that action is waiting to be delivered.
final class HTML5ExtensionBridge implements ExtensionBridge {
    private static HTML5ExtensionBridge instance;

    private HTML5ExtensionBridge() {
    }

    static synchronized HTML5ExtensionBridge getInstance() {
        if (instance == null) {
            instance = new HTML5ExtensionBridge();
        }
        return instance;
    }

    /// Starts the thread that receives the extension's messages.
    static void install() {
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                // Null is either a page script with no host support or a transient bridge
                // error; neither may end delivery for the life of the tab, so back off and ask
                // again, slowly enough that an old page script costs nothing.
                long backoff = 1000;
                while (true) {
                    String message = nativeCall("next", null);
                    if (message == null) {
                        try {
                            Thread.sleep(backoff);
                        } catch (InterruptedException e) {
                            return;
                        }
                        backoff = Math.min(backoff * 2, 60000);
                        continue;
                    }
                    backoff = 1000;
                    BrowserExtension.dispatchMessage(message);
                }
            }
        }, "cn1-extension");
        t.setDaemon(true);
        t.start();
    }

    @Override
    public String getVersion() {
        return nativeCall("probe", null);
    }

    @Override
    public void post(String json) {
        nativeCall("post", json);
    }

    /// The single host call. `probe` answers the extension version or null, `post` sends `body`
    /// and answers null, `next` blocks until the extension sends a message and answers it.
    static native String nativeCall(String op, String body);
}
