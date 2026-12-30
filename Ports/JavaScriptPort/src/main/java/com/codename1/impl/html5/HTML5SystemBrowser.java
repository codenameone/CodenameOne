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
package com.codename1.impl.html5;

import com.codename1.io.oidc.OidcBrowserNative;
import com.codename1.io.oidc.SystemBrowser;
import com.codename1.ui.Dialog;
import com.codename1.ui.Display;
import com.codename1.ui.plaf.UIManager;

import java.io.UnsupportedEncodingException;

/// [SystemBrowser]'s sign-in on the web: the provider's page opens in a popup and the
/// `oauth-redirect.html` page served beside the application posts the redirect back
/// to this window (origin and `state` checked by the page's host bridge,
/// `__cn1_oauth_popup__` in browser_bridge.js).
///
/// The click that started the sign-in reached the application in a worker, so by the
/// time `window.open` runs the browser may no longer count it as a user gesture and
/// block the popup. The bridge then arms a one-shot listener on the page and this class
/// asks the user to tap once more; that tap is a gesture on the page, and the listener
/// opens the popup from it.
final class HTML5SystemBrowser implements OidcBrowserNative {
    static final int OK = 0;
    static final int CANCELLED = 1;
    static final int FAILED = 2;
    static final int BLOCKED = 3;

    /// How long a sign-in may take before it is abandoned, in milliseconds.
    static final int TIMEOUT = 5 * 60 * 1000;

    static final String PAGE = "oauth-redirect.html";

    static void install() {
        SystemBrowser.setProvider(new HTML5SystemBrowser());
    }

    /// The redirect page beside the application page at `href`.
    ///
    /// #### Parameters
    ///
    /// - `href`: the page's location, or null
    ///
    /// #### Returns
    ///
    /// the page's absolute URL, or null when `href` is not an http(s) location
    static String redirectUri(String href) {
        if (href == null || !(href.regionMatches(true, 0, "https://", 0, 8)
                || href.regionMatches(true, 0, "http://", 0, 7))) {
            return null;
        }
        int end = href.length();
        int q = href.indexOf('?');
        if (q >= 0) {
            end = q;
        }
        int h = href.indexOf('#');
        if (h >= 0 && h < end) {
            end = h;
        }
        String path = href.substring(0, end);
        int slash = path.lastIndexOf('/');
        if (slash < path.indexOf("//") + 2) {
            return path + "/" + PAGE;
        }
        return path.substring(0, slash + 1) + PAGE;
    }

    @Override
    public boolean isSupported() {
        return nativeSupported();
    }

    @Override
    public String startAuthorization(String authUrl, String redirectScheme) {
        byte[] reply = nativePopup("open", authUrl, TIMEOUT);
        if (status(reply) == BLOCKED) {
            Display.getInstance().callSeriallyAndWait(new Runnable() {
                @Override
                public void run() {
                    UIManager m = UIManager.getInstance();
                    Dialog.show(m.localize("oauth.popupBlocked.title", "Sign in"),
                            m.localize("oauth.popupBlocked.body",
                                    "The browser blocked the sign-in window. Tap Continue to open it."),
                            m.localize("oauth.popupBlocked.continue", "Continue"), null);
                }
            });
            reply = nativePopup("await", authUrl, TIMEOUT);
        }
        return answer(reply);
    }

    static int status(byte[] reply) {
        return reply == null || reply.length == 0 ? FAILED : reply[0];
    }

    /// The redirect URL from a bridge reply.
    ///
    /// #### Returns
    ///
    /// the URL, or null when the user closed the popup or it timed out
    static String answer(byte[] reply) {
        int status = status(reply);
        String text = "";
        if (reply != null && reply.length > 1) {
            try {
                text = new String(reply, 1, reply.length - 1, "UTF-8");
            } catch (UnsupportedEncodingException impossible) {
                text = "";
            }
        }
        if (status == OK) {
            return text;
        }
        if (status == CANCELLED || status == BLOCKED) {
            return null;
        }
        throw new IllegalStateException(text.length() == 0 ? "The sign-in window failed" : text);
    }

    // Bound in Ports/JavaScriptPort/src/main/webapp/port.js, forwarding to the
    // __cn1_oauth_popup__ host bridge in vm/ByteCodeTranslator/src/javascript/browser_bridge.js.

    static native boolean nativeSupported();

    static native byte[] nativePopup(String op, String url, int timeoutMs);
}
