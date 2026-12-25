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
import com.codename1.io.Preferences;
import com.codename1.testing.junit.CodenameOneTest;
import com.codename1.ui.CN;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Form;
import com.codenameone.office.UserInput;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Help > Contact Us on the device: Codename One's support chat over this server's desk,
/// signed in as the account, or asking for the sign-in first.
@CodenameOneTest
public class SupportChatTest {
    @Test
    public void theChatTalksToTheServersDeskAsTheAccount() {
        SupportConfig c = SupportChat.config("token-1");
        assertTrue(c.getServer().endsWith("/support"), c.getServer());
        assertEquals("token-1", c.getAuthToken());
        assertFalse(c.hasSignIn(), "a signed-in chat has nothing to sign in to");
    }

    @Test
    public void signedOutTheChatAsksForTheSignInAndComesBackAfterIt() {
        final boolean[] asked = new boolean[1];
        final Form[] shown = new Form[1];
        UserInput.onEdt(() -> {
            SupportChat.signInWith(() -> asked[0] = true);
            shown[0] = SupportChat.show();
        });
        UserInput.settle();
        try {
            assertNotNull(shown[0]);
            assertEquals("Quantum Office Support", shown[0].getTitle());
            assertNotNull(chatIn(shown[0].getContentPane()), "the chat is Codename One's support chat");
            SupportConfig c = SupportChat.config(null);
            assertTrue(c.hasSignIn());
            assertNull(c.getAuthToken());
            UserInput.onEdt(() -> c.getSignInAction().run());
            assertTrue(asked[0], "the chat's sign-in is the app's");
            // still signed out: nothing reopens yet
            UserInput.onEdt(SupportChat::resumeAfterSignIn);
            UserInput.settle();
            assertFalse(OfficeServer.isSignedIn());
            assertTrue(shown[0] == com.codename1.ui.CN.getCurrentForm(), "no second chat over the first"); //NOPMD CompareObjectsWithEquals
        } finally {
            SupportChat.signInWith(null);
        }
    }

    @Test
    public void aSignInStartedFromTheChatSignsTheChatIn() throws Exception {
        String live = System.getProperty("office.liveServer");
        Assumptions.assumeTrue(live != null && live.length() > 0, "no live server named");
        final String origin = "default".equals(live) ? OfficeServer.DEFAULT_SERVER : live;
        final String[] failure = new String[1];
        final boolean[] done = new boolean[2];
        UserInput.onEdt(() -> OfficeServer.connect(origin, () -> done[0] = true,
                (status, message) -> failure[0] = "connect " + status + ": " + message));
        until(() -> done[0] || failure[0] != null);
        assertNull(failure[0], failure[0]);
        final Form[] shown = new Form[1];
        UserInput.onEdt(() -> shown[0] = SupportChat.show());
        final com.codename1.messaging.support.SupportChat chat =
                (com.codename1.messaging.support.SupportChat) chatIn(shown[0].getContentPane());
        // the anonymous conversation exists before the sign-in, as it does for a person
        until(() -> chat.getAccount().getServerId() != null);
        assertFalse(chat.getAccount().isSignedIn());
        try {
            UserInput.onEdt(() -> OfficeServer.signIn("bob@office.example", "office-demo", () -> done[1] = true,
                    (status, message) -> failure[0] = "sign in " + status + ": " + message));
            until(() -> done[1] || failure[0] != null);
            assertNull(failure[0], failure[0]);
            // the sign-in page goes back to the chat it came from
            UserInput.onEdt(() -> shown[0].showBack());
            until(() -> chat.getAccount().isSignedIn());
            assertTrue(chat.getAccount().isSignedIn(), "the conversation moved to bob's account");
        } finally {
            UserInput.onEdt(OfficeServer::signOut);
        }
    }

    @Test
    public void theNextPersonToSignInOnTheDeviceGetsAConversationOfTheirOwn() throws Exception {
        String live = System.getProperty("office.liveServer");
        Assumptions.assumeTrue(live != null && live.length() > 0, "no live server named");
        final String origin = "default".equals(live) ? OfficeServer.DEFAULT_SERVER : live;
        final String[] failure = new String[1];
        final boolean[] done = new boolean[3];
        UserInput.onEdt(() -> OfficeServer.connect(origin, () -> done[0] = true,
                (status, message) -> failure[0] = "connect " + status + ": " + message));
        until(() -> done[0] || failure[0] != null);
        assertNull(failure[0], failure[0]);
        try {
            UserInput.onEdt(() -> OfficeServer.signIn("bob@office.example", "office-demo", () -> done[1] = true,
                    (status, message) -> failure[0] = "sign in " + status + ": " + message));
            until(() -> done[1] || failure[0] != null);
            assertNull(failure[0], failure[0]);
            final com.codename1.messaging.support.SupportChat bobs = openChat();
            until(() -> bobs.getAccount().isSignedIn());
            assertTrue(bobs.getAccount().isSignedIn(), "bob chats as his account");
            final String bobsConversation = bobs.getAccount().getServerId();
            final String visitor = Preferences.get("cn1support.visitor", null);
            UserInput.onEdt(OfficeServer::signOut);
            // the device forgets bob's conversation and the identity his chats were grouped
            // under, so whoever uses it next is not shown to the team as him
            assertNull(Preferences.get("cn1support.conversation." + SupportChat.address(), null));
            assertNotEquals(visitor, Preferences.get("cn1support.visitor", null));

            UserInput.onEdt(() -> OfficeServer.signIn("alice@office.example", "office-demo", () -> done[2] = true,
                    (status, message) -> failure[0] = "sign in " + status + ": " + message));
            until(() -> done[2] || failure[0] != null);
            assertNull(failure[0], failure[0]);
            final com.codename1.messaging.support.SupportChat alices = openChat();
            until(() -> alices.getAccount().isSignedIn());
            // with bob's conversation still remembered the server refuses it to alice, and the
            // chat stays signed out on a conversation she can't read
            assertTrue(alices.getAccount().isSignedIn(), "alice chats as her own account");
            assertNotEquals(bobsConversation, alices.getAccount().getServerId());
        } finally {
            UserInput.onEdt(OfficeServer::signOut);
        }
    }

    private static com.codename1.messaging.support.SupportChat openChat() throws Exception {
        final Form[] shown = new Form[1];
        final Form[] before = new Form[1];
        UserInput.onEdt(() -> {
            before[0] = CN.getCurrentForm();
            SupportChat.show();
        });
        until(() -> {
            // the signed-in chat opens once a fresh token is in, after the call returns
            Form f = CN.getCurrentForm();
            if (f != null && f != before[0] && chatIn(f.getContentPane()) != null) {
                shown[0] = f;
                return true;
            }
            return false;
        });
        com.codename1.messaging.support.SupportChat chat =
                (com.codename1.messaging.support.SupportChat) chatIn(shown[0].getContentPane());
        until(() -> chat.getAccount().getServerId() != null);
        return chat;
    }

    private interface Check {
        boolean ok();
    }

    private static void until(Check c) throws InterruptedException {
        long end = System.currentTimeMillis() + 30000;
        while (!c.ok() && System.currentTimeMillis() < end) {
            Thread.sleep(100);
        }
    }

    private static Component chatIn(Container c) {
        for (Component k : c) {
            if (k instanceof com.codename1.messaging.support.SupportChat) {
                return k;
            }
            if (k instanceof Container) {
                Component in = chatIn((Container) k);
                if (in != null) {
                    return in;
                }
            }
        }
        return null;
    }
}
