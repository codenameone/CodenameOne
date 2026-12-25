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
package com.codenameone.office.server;

import com.codename1.messaging.support.SupportConfig;
import com.codename1.messaging.support.SupportInbox;
import com.codename1.ui.CN;
import com.codename1.ui.Command;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Form;
import com.codename1.ui.util.UITimer;

/// Help > Contact Us and Administration > Support: Codename One's support chat
/// ([com.codename1.messaging.support.SupportChat]) and its team inbox ([SupportInbox]) over
/// the desk this server serves at `/support`. A person chats as their account; the
/// server's administrators answer from the inbox.
///
/// Both take a session token, and this server's access tokens live for minutes, so while
/// either is open the token is renewed and handed over again ([OfficeServer#freshAccessToken]).
public final class SupportChat {
    /// The product name the chat's title is made from ("Quantum Office Support").
    public static final String APP_NAME = "Quantum Office";

    /// Where the server serves the desk.
    public static final String PATH = "/support";

    // how often an open chat or inbox checks that its token is still the current one
    private static final int TOKEN_CHECK_MS = 60000;

    // starts signing in, set by the app: the chat signs in through the app's own sign-in
    private static Runnable signIn = () -> { };

    // a sign-in started from the chat, which reopens it once the person is signed in
    private static boolean reopenAfterSignIn;

    private SupportChat() {
    }

    /// Sets how the chat starts a sign-in when it is opened signed out.
    ///
    /// #### Parameters
    ///
    /// - `r`: starts signing in to a server
    public static void signInWith(Runnable r) {
        signIn = r == null ? () -> { } : r;
    }

    /// Opens this person's conversation. Signed out, the chat asks them to sign in first and
    /// comes back once they have.
    ///
    /// #### Returns
    ///
    /// the chat's form, or null while an expiring token is renewed first (it opens then)
    public static Form show() {
        if (!OfficeServer.isSignedIn()) {
            return showWith(null);
        }
        final Form[] shown = new Form[1];
        OfficeServer.freshAccessToken(token -> shown[0] = showWith(token));
        return shown[0];
    }

    private static Form showWith(String token) {
        SupportConfig config = config(token);
        final Form f = com.codename1.messaging.support.SupportChat.show(config);
        final com.codename1.messaging.support.SupportChat chat = find(f.getContentPane());
        if (chat != null) {
            final String[] current = {token};
            // a sign-in the chat started usually comes back to this form, not by the file
            // list: signed in by then, the chat moves its conversation to the account; while
            // it stays open the renewed token is handed over the same way
            final Runnable follow = () -> {
                if (OfficeServer.isSignedIn()) {
                    OfficeServer.freshAccessToken(t -> {
                        if (t != null && !t.equals(current[0])) {
                            current[0] = t;
                            reopenAfterSignIn = false;
                            chat.getAccount().signIn(t);
                        }
                    });
                }
            };
            f.addShowListener(e -> follow.run());
            UITimer.timer(TOKEN_CHECK_MS, true, f, follow);
        }
        return f;
    }

    /// The chat's settings for this server and token.
    ///
    /// #### Parameters
    ///
    /// - `token`: the session's access token, or null signed out
    ///
    /// #### Returns
    ///
    /// the settings
    static SupportConfig config(String token) {
        SupportConfig c = new SupportConfig(APP_NAME).server(address());
        if (token != null) {
            c.authToken(token);
        } else {
            c.signIn(() -> {
                reopenAfterSignIn = true;
                signIn.run();
            });
        }
        return c;
    }

    /// Reopens the chat when a sign-in it started finished on the file list rather than back
    /// on the chat; asked when the app reaches its file list.
    public static void resumeAfterSignIn() {
        if (reopenAfterSignIn && OfficeServer.isSignedIn()) {
            reopenAfterSignIn = false;
            show();
        }
    }

    /// The team's inbox, for an administrator. It stops polling when they leave it.
    ///
    /// #### Returns
    ///
    /// the inbox's form, or null when nobody is signed in or while an expiring token is
    /// renewed first (it opens then)
    public static Form inbox() {
        final Form previous = CN.getCurrentForm();
        final Form[] shown = new Form[1];
        OfficeServer.freshAccessToken(token -> {
            if (token == null) {
                return;
            }
            final SupportInbox desk = new SupportInbox(address(), token);
            Form f = SupportInbox.show(desk);
            final String[] current = {token};
            UITimer.timer(TOKEN_CHECK_MS, true, f, () -> OfficeServer.freshAccessToken(t -> {
                if (t != null && !t.equals(current[0])) {
                    current[0] = t;
                    desk.setAgentToken(t);
                }
            }));
            if (previous != null && f.getToolbar() != null) {
                f.getToolbar().setBackCommand(Command.create("Back", null, e -> {
                    desk.disconnect();
                    previous.showBack();
                }));
            }
            shown[0] = f;
        });
        return shown[0];
    }

    // where the desk is: the server this device uses, or the default one before it chose
    /// Forgets this device's support conversation when the person signs out: it is bound to
    /// their account, so whoever signs in next (or nobody) would be refused it, and the next
    /// person to use the device starts a conversation of their own.
    static void signedOut() {
        reopenAfterSignIn = false;
        com.codename1.messaging.support.SupportAccount.forgetConversation(address());
        com.codename1.messaging.support.SupportAccount.forgetVisitor();
    }

    static String address() {
        String server = OfficeServer.isKnown() ? OfficeServer.address("") : OfficeServer.defaultServer();
        return server + PATH;
    }

    // the chat inside the form core built
    private static com.codename1.messaging.support.SupportChat find(Container c) {
        for (int i = 0; i < c.getComponentCount(); i++) {
            Component k = c.getComponentAt(i);
            if (k instanceof com.codename1.messaging.support.SupportChat) {
                return (com.codename1.messaging.support.SupportChat) k;
            }
            if (k instanceof Container) {
                com.codename1.messaging.support.SupportChat in = find((Container) k);
                if (in != null) {
                    return in;
                }
            }
        }
        return null;
    }
}
