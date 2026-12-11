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
package com.codename1.support;

import com.codename1.ai.ChatMessage;
import com.codename1.io.Log;
import com.codename1.io.Preferences;
import com.codename1.messaging.Capability;
import com.codename1.messaging.Conversation;
import com.codename1.messaging.ConversationKind;
import com.codename1.messaging.ConversationMessage;
import com.codename1.messaging.DeliveryStatus;
import com.codename1.messaging.Direction;
import com.codename1.messaging.Draft;
import com.codename1.messaging.Folder;
import com.codename1.messaging.MessagePage;
import com.codename1.messaging.MessagingAccount;
import com.codename1.messaging.Participant;
import com.codename1.notifications.LocalNotification;
import com.codename1.ui.Display;
import com.codename1.util.AsyncResource;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/// The user's side of a support chat, as a [MessagingAccount] with one
/// conversation, so `ChatView` and `MessagingBinding` show it like any other.
///
/// With a server in its [SupportConfig] the conversation lives on the
/// backend: the account keeps its id in `Preferences`, so the user comes back
/// to the same conversation, and asks for new messages on a background
/// thread, more often right after the user writes and less often while
/// nothing arrives. Without a server it is an on-device chat with
/// [SupportBot].
///
/// The user's messages are outgoing; the assistant's, the team's and the
/// desk's notices are incoming, each from its own participant.
public class SupportAccount extends MessagingAccount {
    private static final String PREF = "cn1support.";

    private final SupportConfig config;
    private final SupportBot bot;
    private final Conversation conversation;
    private final Participant assistant;
    private final Participant desk;
    private final Map<String, Participant> agents = new HashMap<String, Participant>();
    private final List<ConversationMessage> transcript = new ArrayList<ConversationMessage>();
    private final List<String> seen = new ArrayList<String>();
    private final List<ChatMessage> botHistory = new ArrayList<ChatMessage>();
    private final Object pollLock = new Object();
    private String serverId;
    private long lastServerId;
    private boolean polling;
    // Each connect starts a poller of its own generation; a poller from an
    // earlier connect sees a newer generation and exits, even when connect
    // followed disconnect before it woke and saw polling turn false.
    private int pollGeneration;
    private boolean pollSoon;
    private boolean handedOff;
    private boolean needsEmail;
    private String email;
    private int localIds;

    /// An account for a configuration. Connect it before showing it.
    public SupportAccount(SupportConfig config) {
        super(config.getAppName(), Capability.HISTORY);
        this.config = config;
        this.bot = config.getServer() == null ? new SupportBot(config) : null;
        this.conversation = new Conversation("support", ConversationKind.DIRECT, config.getAppName());
        this.assistant = new Participant("assistant", config.getAppName() + " assistant");
        this.desk = new Participant("desk", config.getAppName());
        this.email = config.getEmail();
        conversation.addParticipant(assistant);
    }

    /// The one conversation.
    public Conversation getConversation() {
        return conversation;
    }

    /// The configuration.
    public SupportConfig getConfig() {
        return config;
    }

    /// The on-device bot; null when the chat runs on a backend.
    public SupportBot getBot() {
        return bot;
    }

    /// The backend's id for the conversation, or null.
    public synchronized String getServerId() {
        return serverId;
    }

    /// True once a person is, or should be, handling the conversation.
    public synchronized boolean isHandedOff() {
        return handedOff;
    }

    /// True when the team is involved and has no address to reply to; the
    /// chat then asks for one.
    public synchronized boolean isEmailNeeded() {
        return needsEmail && email == null;
    }

    /// The user's email address, or null.
    public synchronized String getEmail() {
        return email;
    }

    @Override
    protected void doConnect() throws Exception {
        Participant me = new Participant("visitor", config.getVisitorName() == null ? "You"
                : config.getVisitorName());
        setSelf(me);
        conversation.addParticipant(me);
        if (config.getServer() == null) {
            String g = config.getGreeting();
            if (g == null) {
                g = bot.isAvailable() ? "Hi! How can I help with " + config.getAppName() + "?"
                        : "Hi! How can we help?";
            }
            fireMessageReceived(conversation, record("l" + (localIds++), assistant, Direction.INCOMING, g));
            return;
        }
        String key = PREF + "conversation." + config.getServer();
        String id = Preferences.get(key, null);
        Map c = id == null ? null : SupportJson.call("GET", base() + "/" + SupportJson.encode(id)
                + "?after=0", null, null);
        if (c == null) {
            String visitor = Preferences.get(PREF + "visitor", null);
            if (visitor == null) {
                visitor = SupportBot.boundary() + SupportBot.boundary();
                Preferences.set(PREF + "visitor", visitor);
            }
            c = SupportJson.call("POST", base(), SupportJson.obj("visitorId", visitor,
                    "name", config.getVisitorName(), "email", getEmail(), "channel", "app"), null);
            if (c == null) {
                throw new java.io.IOException("the support server could not be reached");
            }
            Preferences.set(key, SupportJson.str(c, "id"));
        }
        synchronized (this) {
            serverId = SupportJson.str(c, "id");
        }
        ingest(c, false);
        final int generation;
        synchronized (pollLock) {
            polling = true;
            generation = ++pollGeneration;
        }
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                pollLoop(generation);
            }
        }, "support-poll");
        t.start();
    }

    @Override
    protected void doDisconnect() {
        synchronized (pollLock) {
            polling = false;
            pollLock.notifyAll();
        }
    }

    private String base() {
        return config.getServer() + "/api/conversations";
    }

    private String url(String action) {
        String id;
        synchronized (this) {
            id = serverId;
        }
        return base() + "/" + SupportJson.encode(id) + (action == null ? "" : "/" + action);
    }

    void pollLoop(int generation) {
        long wait = config.getPollMillis();
        while (true) {
            synchronized (pollLock) {
                if (!pollSoon && polling && generation == pollGeneration) {
                    try {
                        pollLock.wait(wait);
                    } catch (InterruptedException e) {
                        return;
                    }
                }
                if (!polling || generation != pollGeneration) {
                    return;
                }
                if (pollSoon) {
                    wait = 700;
                }
                pollSoon = false;
            }
            long after;
            synchronized (this) {
                after = lastServerId;
            }
            Map c = SupportJson.call("GET", url(null) + "?after=" + after, null, null);
            if (c == null) {
                wait = Math.min(30000, wait * 2);
                continue;
            }
            boolean got = ingest(c, true);
            wait = got ? Math.max(700, config.getPollMillis() / 2)
                    : Math.min(config.getPollMillis() * 4, wait + config.getPollMillis() / 2);
        }
    }

    /// Takes a conversation reply from the server; true when it held anything new.
    boolean ingest(Map c, boolean notify) {
        synchronized (this) {
            needsEmail = SupportJson.bool(c, "needsEmail");
            if (SupportJson.bool(c, "human")) {
                handedOff = true;
            }
        }
        List list = SupportJson.list(c, "messages");
        boolean any = false;
        if (list != null) {
            for (Object o : list) {
                if (o instanceof Map) {
                    ConversationMessage m = fromServer((Map) o);
                    if (m != null) {
                        any = true;
                        fireMessageReceived(conversation, m);
                        if (notify && m.getDirection() == Direction.INCOMING) {
                            notifyIfAway(m);
                        }
                    }
                }
            }
        }
        fireConversationUpdated(conversation);
        return any;
    }

    /// Records a server message once; null when it was already shown.
    synchronized ConversationMessage fromServer(Map o) {
        return fromServer(o, true);
    }

    /// `advance` is false for the answer to the visitor's own POST: a reply the
    /// team wrote just before it has a lower id and has not been polled yet, so
    /// moving the cursor past the POSTed message would skip that reply for
    /// good. The next poll returns the POSTed message again and `seen` drops it.
    synchronized ConversationMessage fromServer(Map o, boolean advance) {
        long id = SupportJson.num(o, "id");
        if (advance && id > lastServerId) {
            lastServerId = id;
        }
        String key = "s" + id;
        if (seen.contains(key)) {
            return null;
        }
        String author = SupportJson.str(o, "author");
        String text = SupportJson.str(o, "text");
        if (text == null || "note".equals(author)) {
            return null;
        }
        Participant who;
        Direction d = Direction.INCOMING;
        if ("visitor".equals(author)) {
            who = getSelf();
            d = Direction.OUTGOING;
        } else if ("bot".equals(author)) {
            who = assistant;
        } else if ("agent".equals(author)) {
            String name = SupportJson.str(o, "name");
            name = name == null ? "Support" : name;
            who = agents.get(name);
            if (who == null) {
                who = new Participant("agent:" + name, name);
                agents.put(name, who);
                conversation.addParticipant(who);
            }
            handedOff = true;
        } else {
            who = desk;
        }
        ConversationMessage m = new ConversationMessage(key, conversation.getId(), who, d, text);
        long time = SupportJson.num(o, "time");
        m.setTimestamp(time > 0 ? time : System.currentTimeMillis());
        m.setStatus(DeliveryStatus.SENT);
        seen.add(key);
        transcript.add(m);
        conversation.setLastMessage(m);
        return m;
    }

    private void notifyIfAway(ConversationMessage m) {
        if (!config.isNotifyInBackground() || !Display.isInitialized()
                || !Display.getInstance().isMinimized()) {
            return;
        }
        LocalNotification n = new LocalNotification();
        n.setId("cn1support-" + m.getId());
        n.setAlertTitle(m.getSender() == null ? config.getAppName() : m.getSender().getDisplayName());
        String t = m.getText();
        n.setAlertBody(t.length() > 120 ? t.substring(0, 117) + "..." : t);
        try {
            Display.getInstance().scheduleLocalNotification(n, System.currentTimeMillis() + 1000,
                    LocalNotification.REPEAT_NONE);
        } catch (RuntimeException e) {
            Log.e(e);
        }
    }

    @Override
    protected List<Conversation> doListConversations(Folder folder) {
        return Collections.singletonList(conversation);
    }

    @Override
    protected synchronized MessagePage doLoadMessages(Conversation c, String olderCursor, int limit) {
        int end = olderCursor == null ? transcript.size() : Integer.parseInt(olderCursor);
        end = Math.min(end, transcript.size());
        int start = Math.max(0, end - Math.max(1, limit));
        return new MessagePage(new ArrayList<ConversationMessage>(transcript.subList(start, end)),
                start > 0 ? String.valueOf(start) : null);
    }

    @Override
    protected ConversationMessage doSend(Conversation c, Draft draft) throws Exception {
        String text = draft.getText().trim();
        if (text.length() == 0) {
            throw new IllegalArgumentException("empty message");
        }
        if (config.getServer() != null) {
            Map m = SupportJson.call("POST", url("messages"), SupportJson.obj("text", text), null);
            if (m == null) {
                throw new java.io.IOException("the message could not be sent");
            }
            ConversationMessage sent = fromServer(m, false);
            if (sent != null) {
                // The echo every listener sees; a binding matches it to its
                // pending bubble by the client id. A message sent through the
                // API rather than the composer appears only through this,
                // since the poll that returns it again finds it already seen.
                sent.setClientId(draft.getClientId());
                fireMessageReceived(conversation, sent);
            }
            synchronized (pollLock) {
                pollSoon = true;
                pollLock.notifyAll();
            }
            if (sent == null) {
                synchronized (this) {
                    sent = find("s" + SupportJson.num(m, "id"));
                }
            }
            fireConversationUpdated(conversation);
            return sent;
        }
        final ConversationMessage sent;
        synchronized (this) {
            sent = record("l" + (localIds++), getSelf(), Direction.OUTGOING, text);
        }
        sent.setClientId(draft.getClientId());
        fireMessageReceived(conversation, sent);
        List<ChatMessage> history;
        synchronized (this) {
            history = new ArrayList<ChatMessage>(botHistory);
        }
        fireTyping(conversation, assistant, true);
        SupportBot.Reply reply = bot.answer(history, text);
        fireTyping(conversation, assistant, false);
        synchronized (this) {
            botHistory.add(ChatMessage.user(text));
            if (reply.getText().length() > 0) {
                botHistory.add(ChatMessage.assistant(reply.getText()));
            }
        }
        if (reply.getText().length() > 0) {
            fireMessageReceived(conversation, record("l" + (localIds++), assistant,
                    Direction.INCOMING, reply.getText()));
        }
        if (reply.isHandoff()) {
            handOffLocally();
        }
        return sent;
    }

    private void handOffLocally() {
        String notice;
        synchronized (this) {
            if (handedOff) {
                return;
            }
            handedOff = true;
            notice = config.getSupportEmail() == null
                    ? "I can't reach a member of the team from here, sorry."
                    : "A member of the team can take it from here by email. Use \"Email the team\""
                    + " to send them this conversation.";
        }
        fireMessageReceived(conversation, record("l" + (localIds++), desk, Direction.INCOMING, notice));
        fireConversationUpdated(conversation);
    }

    private ConversationMessage find(String id) {
        for (ConversationMessage m : transcript) {
            if (m.getId().equals(id)) {
                return m;
            }
        }
        return null;
    }

    private synchronized ConversationMessage record(String id, Participant who, Direction d, String text) {
        ConversationMessage m = new ConversationMessage(id, conversation.getId(), who, d, text);
        m.setTimestamp(System.currentTimeMillis());
        m.setStatus(DeliveryStatus.SENT);
        transcript.add(m);
        conversation.setLastMessage(m);
        return m;
    }

    /// Asks for a person. On a backend the conversation goes to the team's
    /// inbox; on the device the user is offered the support address.
    public AsyncResource<Boolean> requestHuman() {
        return run(new Task<Boolean>() {
            @Override
            public Boolean run() {
                if (config.getServer() == null) {
                    handOffLocally();
                    return Boolean.TRUE;
                }
                boolean ok = SupportJson.call("POST", url("human"), "{}", null) != null;
                synchronized (pollLock) {
                    pollSoon = true;
                    pollLock.notifyAll();
                }
                return Boolean.valueOf(ok);
            }
        });
    }

    /// Gives the team an address to reply to. False when the server refused
    /// it as not an address.
    public AsyncResource<Boolean> setEmail(final String address) {
        return run(new Task<Boolean>() {
            @Override
            public Boolean run() {
                String a = address == null ? "" : address.trim();
                if (a.indexOf('@') < 1 || a.indexOf(' ') >= 0) {
                    return Boolean.FALSE;
                }
                if (config.getServer() != null
                        && SupportJson.call("POST", url("email"), SupportJson.obj("email", a), null) == null) {
                    return Boolean.FALSE;
                }
                synchronized (SupportAccount.this) {
                    email = a;
                }
                fireConversationUpdated(conversation);
                return Boolean.TRUE;
            }
        });
    }

    /// Emails the transcript to the user's address (a backend chat).
    public AsyncResource<Boolean> emailTranscript() {
        return run(new Task<Boolean>() {
            @Override
            public Boolean run() {
                return Boolean.valueOf(config.getServer() != null
                        && SupportJson.call("POST", url("transcript"), "{}", null) != null);
            }
        });
    }

    /// Lets the backend notify this device by push when the team replies:
    /// call it with the key from `PushCallback.registeredForPush`.
    public AsyncResource<Boolean> registerPush(final String deviceKey) {
        return run(new Task<Boolean>() {
            @Override
            public Boolean run() {
                return Boolean.valueOf(config.getServer() != null && deviceKey != null
                        && SupportJson.call("POST", url("push"), SupportJson.obj("deviceKey", deviceKey), null) != null);
            }
        });
    }

    /// The conversation as plain text, for an email.
    public synchronized String transcriptText() {
        StringBuilder b = new StringBuilder();
        for (ConversationMessage m : transcript) {
            b.append(m.getSender() == null ? "" : m.getSender().getDisplayName()).append(": ")
                    .append(m.getText()).append("\n\n");
        }
        return b.toString();
    }

    /// Forgets the stored conversation, so the next connect starts a new one.
    public static void forgetConversation(String server) {
        Preferences.delete(PREF + "conversation." + server);
    }
}
