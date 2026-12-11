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

import com.codename1.components.ChatView;
import com.codename1.components.ConversationList;
import com.codename1.components.MessagingBinding;
import com.codename1.components.ToastBar;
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
import com.codename1.ui.Command;
import com.codename1.ui.Dialog;
import com.codename1.ui.Form;
import com.codename1.ui.TextArea;
import com.codename1.ui.events.ActionEvent;
import com.codename1.ui.events.ActionListener;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.util.AsyncResource;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/// The provider's message center: every user's support conversation, for an
/// admin build of the app, over the backend's agent API.
///
/// It is a [MessagingAccount] whose conversations are the desk's, newest
/// activity first, so `ConversationList` and `ChatView` show it; [#show(String, String)]
/// is the ready-made screen. Replies go to the user at once and take the
/// conversation from the assistant; a note is seen by the team only.
///
/// ```java
/// String agentToken = "the-agent-token-from-sign-in";
/// SupportInbox.show("https://api.acme.example/support", agentToken);
/// ```
///
/// The agent token is one the server registered with
/// `SupportHandler.addAgent(token, name)`. Keep it out of the public build:
/// read it from the admin's sign-in, not from a constant.
public class SupportInbox extends MessagingAccount {
    private final String server;
    private final String token;
    private final Map<String, Conversation> conversations = new HashMap<String, Conversation>();
    private final Map<String, Long> updated = new HashMap<String, Long>();
    private final Map<String, List<ConversationMessage>> transcripts = new HashMap<String, List<ConversationMessage>>();
    private final Map<String, Long> lastIds = new HashMap<String, Long>();
    private final Participant assistant = new Participant("assistant", "Assistant");
    private final Participant desk = new Participant("desk", "Desk");
    private final Object pollLock = new Object();
    private boolean polling;
    // Each connect starts a poller of its own generation; a poller from an
    // earlier connect sees a newer generation and exits, even when connect
    // followed disconnect before it woke and saw polling turn false.
    private int pollGeneration;
    private int pollMillis = 4000;

    /// An inbox.
    ///
    /// #### Parameters
    ///
    /// - `server`: where `SupportHandler` is mounted
    ///
    /// - `agentToken`: the agent's token
    public SupportInbox(String server, String agentToken) {
        super("Support inbox", Capability.HISTORY, Capability.RECEIPTS);
        this.server = server.endsWith("/") ? server.substring(0, server.length() - 1) : server;
        this.token = agentToken;
    }

    /// How often to look for new activity; 4000 milliseconds by default.
    public SupportInbox setPollMillis(int millis) {
        pollMillis = Math.max(1000, millis);
        return this;
    }

    private String api(String path) {
        return server + "/agent/" + path;
    }

    private String conv(Conversation c, String action) {
        return api("conversations/" + SupportJson.encode(c.getId()) + (action == null ? "" : "/" + action));
    }

    @Override
    protected void doConnect() throws Exception {
        Map r = SupportJson.call("GET", api("conversations"), null, token);
        if (r == null) {
            throw new java.io.IOException("the inbox could not be opened; check the server and token");
        }
        String me = SupportJson.str(r, "agent");
        setSelf(new Participant("agent:" + me, me == null ? "Me" : me));
        absorb(r);
        final int generation;
        synchronized (pollLock) {
            polling = true;
            generation = ++pollGeneration;
        }
        new Thread(new Runnable() {
            @Override
            public void run() {
                pollLoop(generation);
            }
        }, "support-inbox-poll").start();
    }

    @Override
    protected void doDisconnect() {
        synchronized (pollLock) {
            polling = false;
            pollLock.notifyAll();
        }
    }

    void pollLoop(int generation) {
        while (true) {
            synchronized (pollLock) {
                if (polling && generation == pollGeneration) {
                    try {
                        pollLock.wait(pollMillis);
                    } catch (InterruptedException e) {
                        return;
                    }
                }
                if (!polling || generation != pollGeneration) {
                    return;
                }
            }
            Map r = SupportJson.call("GET", api("conversations"), null, token);
            if (r != null) {
                absorb(r);
            }
        }
    }

    /// Takes a conversation list; reports what changed and fetches new
    /// messages of the conversations already open.
    void absorb(Map r) {
        List list = SupportJson.list(r, "conversations");
        if (list == null) {
            return;
        }
        for (Object o : list) {
            if (!(o instanceof Map)) {
                continue;
            }
            Map s = (Map) o;
            String id = SupportJson.str(s, "id");
            long when = SupportJson.num(s, "updated");
            Conversation c;
            boolean changed;
            boolean open;
            synchronized (this) {
                c = conversations.get(id);
                if (c == null) {
                    c = new Conversation(id, ConversationKind.DIRECT, id);
                    conversations.put(id, c);
                }
                Long before = updated.get(id);
                changed = before == null || before.longValue() != when;
                updated.put(id, Long.valueOf(when));
                open = transcripts.containsKey(id);
            }
            if (!changed) {
                continue;
            }
            String name = SupportJson.str(s, "name");
            String email = SupportJson.str(s, "email");
            c.setTitle(name != null ? name : email != null ? email : "Visitor " + id.substring(0, Math.min(6, id.length())));
            String status = SupportJson.str(s, "status");
            String assigned = SupportJson.str(s, "assigned");
            c.setTopic(status + (SupportJson.bool(s, "human") ? "" : " - assistant")
                    + (assigned == null ? "" : " - " + assigned) + " - " + SupportJson.str(s, "channel"));
            c.setUnreadCount((int) SupportJson.num(s, "unread"));
            String preview = SupportJson.str(s, "preview");
            if (preview != null) {
                ConversationMessage last = new ConversationMessage("preview", id, null, Direction.INCOMING, preview);
                last.setTimestamp(when);
                c.setLastMessage(last);
            }
            if (open) {
                fetch(c, true);
            }
            fireConversationUpdated(c);
        }
    }

    /// Loads the messages of `c` after the last one seen; answers them.
    List<ConversationMessage> fetch(Conversation c, boolean fire) {
        long after;
        synchronized (this) {
            Long l = lastIds.get(c.getId());
            after = l == null ? 0 : l.longValue();
        }
        Map r = SupportJson.call("GET", conv(c, null) + "?after=" + after, null, token);
        List<ConversationMessage> fresh = new ArrayList<ConversationMessage>();
        List list = SupportJson.list(r, "messages");
        if (list == null) {
            return fresh;
        }
        for (Object o : list) {
            if (o instanceof Map) {
                ConversationMessage m = record(c, (Map) o);
                if (m != null) {
                    fresh.add(m);
                }
            }
        }
        if (fire) {
            for (ConversationMessage m : fresh) {
                fireMessageReceived(c, m);
            }
        }
        return fresh;
    }

    synchronized ConversationMessage record(Conversation c, Map o) {
        long id = SupportJson.num(o, "id");
        Long last = lastIds.get(c.getId());
        if (last != null && id <= last.longValue()) {
            return null;
        }
        lastIds.put(c.getId(), Long.valueOf(id));
        String author = SupportJson.str(o, "author");
        String text = SupportJson.str(o, "text");
        String name = SupportJson.str(o, "name");
        Participant who;
        Direction d = Direction.INCOMING;
        if ("visitor".equals(author)) {
            who = c.findParticipant("visitor");
            if (who == null) {
                who = new Participant("visitor", c.getTitle());
                c.addParticipant(who);
            }
        } else if ("bot".equals(author)) {
            who = assistant;
        } else if ("agent".equals(author) || "note".equals(author)) {
            who = name != null && getSelf() != null && name.equals(getSelf().getDisplayName())
                    ? getSelf() : new Participant("agent:" + name, name == null ? "Agent" : name);
            d = Direction.OUTGOING;
            if ("note".equals(author)) {
                text = "Note: " + text;
            }
        } else {
            who = desk;
        }
        String guard = SupportJson.str(o, "guard");
        if (guard != null) {
            text = text + "\n[guard: " + guard + "]";
        }
        ConversationMessage m = new ConversationMessage("s" + id, c.getId(), who, d, text == null ? "" : text);
        long time = SupportJson.num(o, "time");
        m.setTimestamp(time > 0 ? time : System.currentTimeMillis());
        m.setStatus(DeliveryStatus.SENT);
        List<ConversationMessage> t = transcripts.get(c.getId());
        if (t == null) {
            t = new ArrayList<ConversationMessage>();
            transcripts.put(c.getId(), t);
        }
        t.add(m);
        return m;
    }

    @Override
    protected synchronized List<Conversation> doListConversations(Folder folder) {
        List<Conversation> out = new ArrayList<Conversation>(conversations.values());
        // newest activity first
        for (int i = 1; i < out.size(); i++) {
            Conversation x = out.get(i);
            long xu = updated.get(x.getId()).longValue();
            int j = i - 1;
            while (j >= 0 && updated.get(out.get(j).getId()).longValue() < xu) {
                out.set(j + 1, out.get(j));
                j--;
            }
            out.set(j + 1, x);
        }
        return out;
    }

    @Override
    protected MessagePage doLoadMessages(Conversation c, String olderCursor, int limit) {
        boolean loaded;
        synchronized (this) {
            loaded = transcripts.containsKey(c.getId());
        }
        if (!loaded) {
            synchronized (this) {
                transcripts.put(c.getId(), new ArrayList<ConversationMessage>());
            }
            fetch(c, false);
        }
        synchronized (this) {
            List<ConversationMessage> t = transcripts.get(c.getId());
            int end = olderCursor == null ? t.size() : Math.min(t.size(), Integer.parseInt(olderCursor));
            int start = Math.max(0, end - Math.max(1, limit));
            return new MessagePage(new ArrayList<ConversationMessage>(t.subList(start, end)),
                    start > 0 ? String.valueOf(start) : null);
        }
    }

    @Override
    protected ConversationMessage doSend(Conversation c, Draft draft) throws Exception {
        return post(c, draft.getText(), false, draft.getClientId());
    }

    private ConversationMessage post(Conversation c, String text, boolean internal) throws Exception {
        return post(c, text, internal, null);
    }

    private ConversationMessage post(Conversation c, String text, boolean internal, String clientId)
            throws Exception {
        Map m = SupportJson.call("POST", conv(c, "messages"), "{\"text\":"
                + com.codename1.ai.ToolLoop.quoteJson(text) + ",\"internal\":" + internal + "}", token);
        if (m == null) {
            throw new java.io.IOException("the reply could not be sent");
        }
        ConversationMessage sent = record(c, m);
        if (sent != null) {
            // Echo it, as the poll does for everything it records first: an
            // agent's own reply sent through the API shows only this way.
            sent.setClientId(clientId);
            fireMessageReceived(c, sent);
        }
        if (sent == null) {
            // The poll got there first; answer the copy it recorded.
            sent = find(c, "s" + SupportJson.num(m, "id"));
        }
        return sent;
    }

    private synchronized ConversationMessage find(Conversation c, String id) {
        List<ConversationMessage> t = transcripts.get(c.getId());
        if (t != null) {
            for (ConversationMessage m : t) {
                if (m.getId().equals(id)) {
                    return m;
                }
            }
        }
        return null;
    }

    /// Adds a note only the team sees.
    public AsyncResource<ConversationMessage> sendNote(final Conversation c, final String text) {
        return run(new Task<ConversationMessage>() {
            @Override
            public ConversationMessage run() throws Exception {
                ConversationMessage m = post(c, text, true);
                fireMessageReceived(c, m);
                return m;
            }
        });
    }

    @Override
    protected void doMarkRead(Conversation c, ConversationMessage upTo) {
        SupportJson.call("POST", conv(c, "read"), "{}", token);
        c.setUnreadCount(0);
        fireConversationUpdated(c);
    }

    private AsyncResource<Boolean> action(final Conversation c, final String action, final String body) {
        return run(new Task<Boolean>() {
            @Override
            public Boolean run() {
                Map r = SupportJson.call("POST", conv(c, action), body, token);
                if (r != null) {
                    Map wrap = new HashMap();
                    List one = new ArrayList();
                    one.add(r);
                    wrap.put("conversations", one);
                    synchronized (SupportInbox.this) {
                        updated.remove(c.getId());
                    }
                    absorb(wrap);
                }
                return Boolean.valueOf(r != null);
            }
        });
    }

    /// Closes the conversation and emails the user the transcript when there
    /// is an address.
    public AsyncResource<Boolean> close(Conversation c) {
        return action(c, "close", "{}");
    }

    /// Gives the conversation back to the assistant.
    public AsyncResource<Boolean> returnToAssistant(Conversation c) {
        return action(c, "assistant", "{}");
    }

    /// Assigns the conversation to this agent.
    public AsyncResource<Boolean> assignToMe(Conversation c) {
        return action(c, "assign", "{}");
    }

    /// Lets the backend push new conversations and messages to this device:
    /// call it with the key from `PushCallback.registeredForPush`.
    public AsyncResource<Boolean> registerPush(final String deviceKey) {
        return run(new Task<Boolean>() {
            @Override
            public Boolean run() {
                return Boolean.valueOf(SupportJson.call("POST", api("devices"),
                        SupportJson.obj("deviceKey", deviceKey), token) != null);
            }
        });
    }

    /// Shows the inbox: the conversation list, and a chat with the team's
    /// actions for the one tapped.
    public static Form show(String server, String agentToken) {
        final SupportInbox inbox = new SupportInbox(server, agentToken);
        final Form f = new Form("Support inbox", new BorderLayout());
        SupportChat.ensureToolbar(f);
        final ConversationList list = new ConversationList();
        f.add(BorderLayout.CENTER, list);
        inbox.connect().ready(new com.codename1.util.SuccessCallback<Boolean>() {
            @Override
            public void onSucess(Boolean value) {
                list.bind(inbox, null);
            }
        }).except(new com.codename1.util.SuccessCallback<Throwable>() {
            @Override
            public void onSucess(Throwable err) {
                ToastBar.showErrorMessage(err.getMessage());
            }
        });
        list.addSelectionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent evt) {
                Conversation c = list.getSelected();
                if (c != null) {
                    inbox.openChat(c, f);
                }
            }
        });
        f.show();
        return f;
    }

    private static Command backTo(final MessagingBinding binding, final Form back) {
        return new Command("Inbox") {
            @Override
            public void actionPerformed(ActionEvent evt) {
                binding.unbind();
                back.showBack();
            }
        };
    }

    void openChat(final Conversation c, final Form back) {
        final Form f = new Form(c.getTitle(), new BorderLayout());
        SupportChat.ensureToolbar(f);
        ChatView view = new ChatView();
        view.setShowSenders(true);
        f.add(BorderLayout.CENTER, view);
        final MessagingBinding binding = MessagingBinding.bind(view, this, c);
        markRead(c, null);
        f.getToolbar().setBackCommand(backTo(binding, back));
        f.getToolbar().addCommandToOverflowMenu(new Command("Add a note") {
            @Override
            public void actionPerformed(ActionEvent evt) {
                TextArea t = new TextArea(3, 30);
                Command add = new Command("Add");
                if (Dialog.show("Note for the team", t, new Command("Cancel"), add) == add // NOPMD CompareObjectsWithEquals - Dialog returns the instance it was given
                        && t.getText().trim().length() > 0) {
                    sendNote(c, t.getText().trim());
                }
            }
        });
        f.getToolbar().addCommandToOverflowMenu(new Command("Assign to me") {
            @Override
            public void actionPerformed(ActionEvent evt) {
                assignToMe(c);
            }
        });
        f.getToolbar().addCommandToOverflowMenu(new Command("Back to the assistant") {
            @Override
            public void actionPerformed(ActionEvent evt) {
                returnToAssistant(c);
            }
        });
        f.getToolbar().addCommandToOverflowMenu(new Command("Close") {
            @Override
            public void actionPerformed(ActionEvent evt) {
                close(c);
                binding.unbind();
                back.showBack();
            }
        });
        f.show();
    }
}
