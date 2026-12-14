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
package com.codenameone.developerguide.support;

import com.codename1.ai.LlmClient;
import com.codename1.messaging.support.SupportChat;
import com.codename1.messaging.support.SupportConfig;
import com.codename1.messaging.support.SupportInbox;
import com.codename1.messaging.support.SupportKnowledge;
import com.codename1.messaging.support.SupportLauncher;
import com.codename1.messaging.support.SupportTool;
import com.codename1.ui.Form;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;

/// The support chat in an app.
final class SupportSnippets {
    private SupportSnippets() {
    }

    static void launcher(Form settingsForm) {
        // tag::support-launcher[]
        SupportLauncher support = SupportLauncher.create(new SupportConfig("Acme Notes")
                .server("https://api.example.com/support")
                .visitorName("Ada"));
        // the bubble follows the app from form to form, except where it is skipped
        support.installGlobally(form -> !"Checkout".equals(form.getTitle()));
        new Form("Notes", BoxLayout.y()).show();
        // end::support-launcher[]
        // tag::support-push[]
        // in your PushCallback
        String pushKey = "the key from registeredForPush";
        SupportLauncher.create(new SupportConfig("Acme Notes")
                .server("https://api.example.com/support")).registerPush(pushKey);
        // end::support-push[]
        // tag::support-launcher-sign-in[]
        SupportLauncher launcher = SupportLauncher.create(new SupportConfig("Acme Notes")
                .server("https://api.example.com/support"));
        // after the user signs in to your app
        launcher.setAuthToken("the-new-session-token");
        // and when they sign out
        launcher.signOut();
        // end::support-launcher-sign-in[]
        support.install(settingsForm);
    }

    static void withBackend() {
        // tag::support-chat-backend[]
        SupportChat.show(new SupportConfig("Acme Notes")
                .server("https://api.example.com/support")
                .visitorName("Ada"));
        // end::support-chat-backend[]
        // tag::support-chat-context[]
        SupportChat.show(new SupportConfig("Acme Notes")
                .server("https://api.example.com/support")
                .reason("Sync failed")
                .context("plan", "Pro")
                .context("account", "a-1234")
                .shareDraft(false));
        // end::support-chat-context[]
    }

    static void signedIn() {
        // tag::support-sign-in[]
        // the session token your server gave the app, or null when signed out
        String sessionToken = null;
        SupportChat chat = SupportChat.createComponent(new SupportConfig("Acme Notes")
                .server("https://api.example.com/support")
                .authToken(sessionToken)
                .signIn(account -> {
                    // show your sign-in form; once it has a token:
                    String token = "the-new-session-token";
                    account.signIn(token);
                }));
        Form help = new Form("Help", new BorderLayout());
        help.add(BorderLayout.CENTER, chat);
        help.show();
        // end::support-sign-in[]
    }

    static void onDevice() {
        // tag::support-chat-device[]
        // The model, if any: an app's own key for a provider, or LlmClient.ollama()
        LlmClient cloudModel = LlmClient.openai("your-api-key");
        SupportKnowledge help = new SupportKnowledge();
        help.add("Syncing notes",
                "Notes sync each time the app opens. Pull down on the list to sync now.",
                "https://help.example.com/sync");

        SupportTool version = SupportTool.readOnly("app_version",
                "The version of the app the user runs",
                "{\"type\":\"object\",\"properties\":{}}",
                args -> "{\"version\":\"2.4.1\"}");
        SupportTool restore = SupportTool.mutating("restore_purchases",
                "Restores the user's in-app purchases",
                "{\"type\":\"object\",\"properties\":{}}",
                "Restore your purchases now?",
                args -> "{\"restored\":true}");

        SupportConfig config = new SupportConfig("Acme Notes")
                .assistant(cloudModel)
                .knowledge(help)
                .tool(version)
                .tool(restore)
                .supportEmail("support@example.com");
        Form f = new Form("Help", new BorderLayout());
        f.add(BorderLayout.CENTER, SupportChat.createComponent(config));
        f.show();
        // end::support-chat-device[]
    }

    static void inbox() {
        // tag::support-inbox[]
        String tokenFromSignIn = "the-agent-token-from-sign-in";
        SupportInbox.show("https://api.example.com/support", tokenFromSignIn);
        // end::support-inbox[]
    }
}
