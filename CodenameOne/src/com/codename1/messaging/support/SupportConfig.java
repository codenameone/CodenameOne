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
package com.codename1.messaging.support;

import com.codename1.ai.LlmClient;
import com.codename1.ai.rag.InMemoryVectorStore;
import com.codename1.ai.rag.KnowledgeBase;
import com.codename1.util.SuccessCallback;

import java.util.ArrayList;
import java.util.List;

/// What a [SupportChat] talks to and how it introduces itself.
///
/// ```java
/// SupportConfig cfg = new SupportConfig("Acme Notes")
///         .server("https://api.acme.example/support")
///         .greeting("Hi! Ask me anything about Acme Notes.");
/// SupportChat.show(cfg);
/// ```
///
/// With `server` the backend owns the conversation, its assistant and its
/// people. Without it the chat runs on the device: [#assistant(LlmClient)]
/// (the operating system's model when none is given and the device has one),
/// [#knowledge(KnowledgeBase)] and [#tool(SupportTool)] apply, and
/// [#supportEmail(String)] is where a user who wants a person is sent.
public final class SupportConfig {
    private final String appName;
    private String server;
    private String greeting;
    private String visitorName;
    private String email;
    private LlmClient assistant;
    private boolean useSystemModel = true;
    private String operatorPrompt;
    private KnowledgeBase knowledge;
    private int articles;
    private final List<SupportTool> tools = new ArrayList<SupportTool>();
    private String supportEmail;
    private int pollMillis = 3000;
    private boolean notifyInBackground = true;
    private String authToken;
    private Runnable signInAction;
    private SuccessCallback<SupportAccount> signInCallback;
    private String pushKey;

    /// A configuration for an app.
    public SupportConfig(String appName) {
        this.appName = appName == null ? "Support" : appName;
    }

    /// The session token your server gave the signed-in user, sent with the
    /// chat's requests as a bearer token. The server's `SupportIdentity`
    /// turns it into the account, so the team knows who they're talking to
    /// and nobody else can open the conversation. Without a token the user
    /// is anonymous, and an email address they type is only a claim.
    public SupportConfig authToken(String token) {
        this.authToken = token;
        return this;
    }

    /// The token set by [#authToken(String)], or null.
    public String getAuthToken() {
        return authToken;
    }

    /// What the chat's "Sign in" button does when it needs nothing from the
    /// chat. [#signIn(SuccessCallback)] hands the action the account to sign
    /// in, which is usually what you want.
    public SupportConfig signIn(Runnable action) {
        this.signInAction = action;
        this.signInCallback = null;
        return this;
    }

    /// What the chat's "Sign in" button does: typically show your app's
    /// sign-in form, then call `account.signIn(token)` with the new token on
    /// the account it is handed. With an action the chat asks a signed-out
    /// user to sign in before it offers to take an email address.
    ///
    /// ```java
    /// SupportConfig config = new SupportConfig("Acme Notes");
    /// config.signIn(account -> account.signIn("the-session-token-after-login"));
    /// ```
    public SupportConfig signIn(SuccessCallback<SupportAccount> action) {
        this.signInCallback = action;
        this.signInAction = null;
        return this;
    }

    /// The sign-in action set by [#signIn(Runnable)], or null.
    public Runnable getSignInAction() {
        return signInAction;
    }

    /// The sign-in action set by [#signIn(SuccessCallback)], or null.
    public SuccessCallback<SupportAccount> getSignInCallback() {
        return signInCallback;
    }

    /// Whether either sign-in action is set.
    public boolean hasSignIn() {
        return signInAction != null || signInCallback != null;
    }

    /// The push key from `PushCallback.registeredForPush`, so the backend can
    /// notify this device when the team replies while the app is closed. The
    /// chat registers it once its conversation is open;
    /// `SupportLauncher.registerPush` does the same for a key that arrives
    /// later.
    public SupportConfig pushKey(String deviceKey) {
        this.pushKey = deviceKey;
        return this;
    }

    /// The key set by [#pushKey(String)], or null.
    public String getPushKey() {
        return pushKey;
    }

    /// The URL the backend's `SupportHandler` is mounted at, for example
    /// `https://api.acme.example/support`.
    public SupportConfig server(String url) {
        server = url == null ? null : url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
        return this;
    }

    /// The first message, from the assistant. A backend sends its own.
    public SupportConfig greeting(String text) {
        greeting = text;
        return this;
    }

    /// The signed-in user's name, sent to the team.
    public SupportConfig visitorName(String name) {
        visitorName = name;
        return this;
    }

    /// The signed-in user's email address, so the team can reply after the
    /// app is closed and the chat need not ask for it.
    public SupportConfig email(String address) {
        email = address;
        return this;
    }

    /// The model for an on-device chat: `LlmClient.local(...)`, a provider
    /// client, or null for the operating system's model.
    public SupportConfig assistant(LlmClient client) {
        assistant = client;
        return this;
    }

    /// False to never use the operating system's model; true by default.
    public SupportConfig useSystemModel(boolean use) {
        useSystemModel = use;
        return this;
    }

    /// Who the assistant is, for example "You are the support assistant for
    /// Acme Notes, a note-taking app."
    public SupportConfig operatorPrompt(String prompt) {
        operatorPrompt = prompt;
        return this;
    }

    /// Help content for an on-device assistant: the same [KnowledgeBase] a
    /// backend uses, lexical (BM25) when it has no embedding endpoint, which
    /// works offline with the on-device model.
    public SupportConfig knowledge(KnowledgeBase kb) {
        knowledge = kb;
        return this;
    }

    /// Adds a help article to the knowledge base, creating a lexical one in
    /// memory if none is set.
    ///
    /// #### Parameters
    ///
    /// - `title`: shown to the model with each passage
    /// - `text`: the article
    /// - `url`: where the article lives, or null
    public SupportConfig article(String title, String text, String url) {
        if (knowledge == null) {
            knowledge = new KnowledgeBase(new InMemoryVectorStore());
        }
        try {
            knowledge.addDocument("article-" + (++articles), title, text, url);
        } catch (java.io.IOException e) {
            // only an embedding endpoint fails; a lexical base never does
            throw new IllegalStateException("could not index " + title + ": " + e.getMessage()); // NOPMD PreserveStackTrace - CLDC has no cause constructor
        }
        return this;
    }

    /// An app action the on-device assistant may call.
    public SupportConfig tool(SupportTool tool) {
        if (tool != null) {
            tools.add(tool);
        }
        return this;
    }

    /// Where a user of an on-device chat who wants a person is asked to
    /// write; the chat offers to send the transcript there.
    public SupportConfig supportEmail(String address) {
        supportEmail = address;
        return this;
    }

    /// How often a backend chat asks for new messages, in milliseconds; 3000
    /// by default. It waits longer while nothing arrives.
    public SupportConfig pollMillis(int millis) {
        pollMillis = Math.max(500, millis);
        return this;
    }

    /// False to show no notification when a reply arrives while the app is in
    /// the background.
    public SupportConfig notifyInBackground(boolean notify) {
        notifyInBackground = notify;
        return this;
    }

    /// The app's name.
    public String getAppName() {
        return appName;
    }

    /// The backend URL, or null.
    public String getServer() {
        return server;
    }

    /// The greeting, or null.
    public String getGreeting() {
        return greeting;
    }

    /// The user's name, or null.
    public String getVisitorName() {
        return visitorName;
    }

    /// The user's email address, or null.
    public String getEmail() {
        return email;
    }

    /// The configured model, or null.
    public LlmClient getAssistant() {
        return assistant;
    }

    /// Whether the operating system's model may be used.
    public boolean isUseSystemModel() {
        return useSystemModel;
    }

    /// The operator prompt, or null.
    public String getOperatorPrompt() {
        return operatorPrompt;
    }

    /// The knowledge base, or null.
    public KnowledgeBase getKnowledge() {
        return knowledge;
    }

    /// The app's tools.
    public List<SupportTool> getTools() {
        return tools;
    }

    /// The support address, or null.
    public String getSupportEmail() {
        return supportEmail;
    }

    /// The poll interval.
    public int getPollMillis() {
        return pollMillis;
    }

    /// Whether background replies show a notification.
    public boolean isNotifyInBackground() {
        return notifyInBackground;
    }

    private final java.util.LinkedHashMap<String, String> context =
            new java.util.LinkedHashMap<String, String>();
    private String reason;
    private boolean shareDraft = true;

    /// Adds a context value the team sees beside the conversation, such as a
    /// plan, an account id or the screen the user came from. The app, its
    /// version, the platform, the device, the locale, the time zone and the
    /// current form are added on their own.
    ///
    /// #### Parameters
    ///
    /// - `key`: a short label
    ///
    /// - `value`: its value; null removes it
    public SupportConfig context(String key, String value) {
        if (value == null) {
            context.remove(key);
        } else {
            context.put(key, value);
        }
        return this;
    }

    /// Why the chat was opened, e.g. "checkout failed"; shown to the team.
    public SupportConfig reason(String why) {
        reason = why;
        return this;
    }

    /// Whether the team sees what the user is typing before it is sent, as
    /// Crisp's MagicType does. On by default; it never reaches the assistant
    /// and is not stored.
    public SupportConfig shareDraft(boolean share) {
        shareDraft = share;
        return this;
    }

    /// The context values the app added.
    public java.util.Map<String, String> getContext() {
        return context;
    }

    /// The reason given, or null.
    public String getReason() {
        return reason;
    }

    /// True when the draft is shared with the team.
    public boolean isShareDraft() {
        return shareDraft;
    }
}
