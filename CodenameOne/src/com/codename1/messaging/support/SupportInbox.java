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

import com.codename1.messaging.Attachment;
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
import com.codename1.ui.Form;
import com.codename1.ui.events.ActionEvent;
import com.codename1.ui.events.ActionListener;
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
    // replaced only through setAgentToken, while the inbox is disconnected
    private String token;
    private boolean admin = true;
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
    private final Map<String, Map> summaries = new HashMap<String, Map>();
    private final Map<String, Map> details = new HashMap<String, Map>();
    private final Map<String, Map> payloads = new HashMap<String, Map>();
    private final java.util.Set<String> notes = new java.util.HashSet<String>();
    // "<conversation>/<message id>" of every message already recorded
    private final java.util.Set<String> shown = new java.util.HashSet<String>();
    private Map listInfo;
    private String watched;
    private ActionListener changes;

    /// An inbox.
    ///
    /// #### Parameters
    ///
    /// - `server`: where `SupportHandler` is mounted
    ///
    /// - `agentToken`: the agent's token
    public SupportInbox(String server, String agentToken) {
        super("Support inbox", Capability.HISTORY, Capability.RECEIPTS, Capability.EDIT,
                Capability.DELETE);
        this.server = server.endsWith("/") ? server.substring(0, server.length() - 1) : server;
        this.token = agentToken;
    }

    /// How often to look for new activity; 4000 milliseconds by default.
    public SupportInbox setPollMillis(int millis) {
        pollMillis = Math.max(1000, millis);
        return this;
    }

    /// Replaces the agent token, for example after the server rejected the
    /// old one ([#isTokenRejected(Throwable)]). Call it before connecting
    /// again.
    public SupportInbox setAgentToken(String agentToken) {
        this.token = agentToken;
        return this;
    }

    /// Whether `err`, from connecting or loading the inbox, means the server
    /// refused the agent token (HTTP 401 or 403).
    public static boolean isTokenRejected(Throwable err) {
        return err instanceof TokenRejectedException;
    }

    /// Whether this agent administers the desk: only an administrator may
    /// change quiet mode and the assistant, or send a campaign. True for a
    /// server that does not say.
    public synchronized boolean isAdmin() {
        return admin;
    }

    /// The server refused the agent token.
    static final class TokenRejectedException extends java.io.IOException {
        TokenRejectedException() {
            super("the server rejected the agent token");
        }
    }

    private String api(String path) {
        return server + "/agent/" + path;
    }

    private String conv(Conversation c, String action) {
        return api("conversations/" + SupportJson.encode(c.getId()) + (action == null ? "" : "/" + action));
    }

    @Override
    protected void doConnect() throws Exception {
        int[] status = new int[1];
        Map r = SupportJson.call("GET", api("conversations"), null, token, status);
        if (r == null) {
            if (status[0] == 401 || status[0] == 403) {
                throw new TokenRejectedException();
            }
            throw new java.io.IOException("the inbox could not be opened; check the server and token");
        }
        Map who = SupportJson.call("GET", api("me"), null, token);
        if (who != null && who.containsKey("admin")) {
            synchronized (this) {
                admin = SupportJson.bool(who, "admin");
            }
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
        long listedAt = System.currentTimeMillis();
        while (true) {
            String open;
            synchronized (this) {
                open = watched;
            }
            synchronized (pollLock) {
                if (polling && generation == pollGeneration) {
                    try {
                        // the open conversation is followed closely, for the
                        // visitor's live draft
                        pollLock.wait(open == null ? pollMillis : Math.min(pollMillis, 1500));
                    } catch (InterruptedException e) {
                        return;
                    }
                }
                if (!polling || generation != pollGeneration) {
                    return;
                }
            }
            Conversation oc = null;
            synchronized (this) {
                if (watched != null) {
                    oc = conversations.get(watched);
                }
            }
            if (oc != null) {
                fetch(oc, true);
            }
            if (oc == null || System.currentTimeMillis() - listedAt >= pollMillis) {
                listedAt = System.currentTimeMillis();
                Map r = SupportJson.call("GET", api("conversations"), null, token);
                if (r != null) {
                    absorb(r);
                }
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
        if (r.containsKey("counts")) {
            synchronized (this) {
                listInfo = r;
            }
            changed("list");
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
                c = conversation(id);
                summaries.put(id, s);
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
            changed("list");
        }
    }

    synchronized Conversation conversation(String id) {
        Conversation c = conversations.get(id);
        if (c == null) {
            c = new Conversation(id, ConversationKind.DIRECT, id);
            conversations.put(id, c);
        }
        return c;
    }

    /// Tells the screen something changed: "list", or a conversation id.
    void changed(final String what) {
        final ActionListener l;
        synchronized (this) {
            l = changes;
        }
        if (l == null) {
            return;
        }
        Runnable r = new Runnable() {
            @Override
            public void run() {
                l.actionPerformed(new ActionEvent(what));
            }
        };
        if (com.codename1.ui.CN.isEdt()) {
            r.run();
        } else {
            com.codename1.ui.CN.callSerially(r);
        }
    }

    synchronized void setChangeListener(ActionListener l) {
        changes = l;
    }

    /// Follows `c` closely (its draft, its new messages); null stops.
    synchronized void watch(Conversation c) {
        watched = c == null ? null : c.getId();
        synchronized (pollLock) {
            pollLock.notifyAll();
        }
    }

    synchronized Map summary(String id) {
        return summaries.get(id);
    }

    /// The conversation's details: context, draft, history, agents,
    /// visitorSeenAt, tags, priority; null before it was opened.
    synchronized Map details(String id) {
        return details.get(id);
    }

    synchronized Map listInfo() {
        return listInfo;
    }

    synchronized Map payload(String messageId) {
        return payloads.get(messageId);
    }

    synchronized boolean isNote(String messageId) {
        return notes.contains(messageId);
    }

    String token() {
        return token;
    }

    String fileUrl(Conversation c, String fileId) {
        return conv(c, "files/" + SupportJson.encode(fileId == null ? "" : fileId));
    }

    /// Loads the messages of `c` after the last one seen; answers them.
    List<ConversationMessage> fetch(Conversation c, boolean fire) {
        long after;
        synchronized (this) {
            Long l = lastIds.get(c.getId());
            after = l == null ? 0 : l.longValue();
        }
        Long rv;
        synchronized (this) {
            rv = revisions.get(c.getId());
        }
        Map r = SupportJson.call("GET", conv(c, null) + "?after=" + after
                + (rv == null ? "" : "&rev=" + rv), null, token);
        if (r != null) {
            applyRevisions(c, r);
        }
        List<ConversationMessage> fresh = new ArrayList<ConversationMessage>();
        List list = SupportJson.list(r, "messages");
        if (r != null) {
            Map d = new HashMap(r);
            d.remove("messages");
            Map before;
            synchronized (this) {
                before = details.put(c.getId(), d);
            }
            if (before == null || !same(before, d)) {
                changed(c.getId());
            }
        }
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
        for (ConversationMessage m : fresh) {
            hydrate(c, m);
        }
        if (fire) {
            for (ConversationMessage m : fresh) {
                fireMessageReceived(c, m);
            }
        }
        return fresh;
    }

    private static boolean same(Map a, Map b) {
        String[] keys = {"draft", "visitorSeenAt", "status", "assigned", "priority", "tags",
            "snoozedUntil", "aiActive", "human", "assistant", "name", "email", "signedIn", "emailVerified", "rating"};
        for (String k : keys) {
            Object x = a.get(k);
            Object y = b.get(k);
            if (x == null ? y != null : !x.equals(y)) {
                return false;
            }
        }
        return true;
    }

    /// Fetches a small image attachment, with the agent's token, so the chat
    /// shows the picture; anything else shows as a link.
    void hydrate(Conversation c, ConversationMessage m) {
        Map p = payload(m.getId());
        if (p == null || !"file".equals(SupportJson.str(p, "type"))) {
            return;
        }
        String name = SupportJson.str(p, "name");
        String mime = SupportJson.str(p, "mime");
        long size = SupportJson.num(p, "size");
        String u = fileUrl(c, SupportJson.str(p, "id"));
        byte[] data = mime != null && mime.startsWith("image/") && size < 2L * 1024 * 1024
                ? SupportJson.download(u, token) : null;
        m.addAttachment(data != null ? new Attachment(name, mime, data)
                : new Attachment(name, mime, size, u));
    }

    /// A message from a fetched batch: it also advances the fetch cursor.
    synchronized ConversationMessage record(Conversation c, Map o) {
        return record(c, o, true);
    }

    /// `advance` is false for the answer to the agent's own POST (a reply,
    /// a note, a file, choices or a card): a visitor message sent just before
    /// it has a lower id and has not been fetched yet, so moving the cursor
    /// past the POSTed message would lose that visitor message for good.
    /// Duplicates are dropped by `shown`, never by the cursor.
    synchronized ConversationMessage record(Conversation c, Map o, boolean advance) {
        long id = SupportJson.num(o, "id");
        if (advance) {
            Long last = lastIds.get(c.getId());
            if (last == null || id > last.longValue()) {
                lastIds.put(c.getId(), Long.valueOf(id));
            }
        }
        if (!shown.add(c.getId() + "/" + id)) {
            return null;
        }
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
                notes.add("s" + id);
                // a full-width line of its own, not a reply bubble
                d = Direction.SYSTEM;
            }
        } else {
            who = desk;
            d = Direction.SYSTEM;
        }
        Map payload = SupportJson.sub(o, "payload");
        if (payload != null) {
            payloads.put("s" + id, payload);
            String type = SupportJson.str(payload, "type");
            if ("event".equals(type)) {
                d = Direction.SYSTEM;
            } else if ("file".equals(type)) {
                text = "";
            }
        }
        String guard = SupportJson.str(o, "guard");
        if (guard != null) {
            text = text + "\n[guard: " + guard + "]";
        }
        if (SupportJson.bool(o, "deleted")) {
            text = SupportAccount.DELETED_TEXT;
        }
        ConversationMessage m = new ConversationMessage("s" + id, c.getId(), who, d, text == null ? "" : text);
        m.setEdited(SupportJson.num(o, "edited") > 0);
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
        ConversationMessage sent = record(c, m, false);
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

    private final Map<String, Long> revisions = new HashMap<String, Long>();

    /// Applies the edits and deletes the server reports for `c`.
    void applyRevisions(Conversation c, Map r) {
        List up = SupportJson.list(r, "updated");
        if (r.containsKey("rev")) {
            synchronized (this) {
                revisions.put(c.getId(), Long.valueOf(SupportJson.num(r, "rev")));
            }
        }
        if (up == null) {
            return;
        }
        for (Object o : up) {
            if (!(o instanceof Map)) {
                continue;
            }
            Map u = (Map) o;
            ConversationMessage m = find(c, "s" + SupportJson.num(u, "id"));
            if (m == null) {
                continue;
            }
            boolean gone = SupportJson.bool(u, "deleted");
            String t = SupportJson.str(u, "text");
            m.setText(gone ? SupportAccount.DELETED_TEXT : t == null ? "" : t);
            m.setEdited(!gone);
            fireMessageUpdated(c, m);
        }
    }

    private Conversation conversationOf(ConversationMessage m) {
        synchronized (this) {
            return conversations.get(m.getConversationId());
        }
    }

    private String change(ConversationMessage m, String op, String body) throws java.io.IOException {
        String id = m.getId();
        Conversation c = conversationOf(m);
        if (c == null || id == null || !id.startsWith("s")) {
            throw new java.io.IOException("not sent yet");
        }
        if (SupportJson.call("POST", conv(c, "messages/" + id.substring(1) + "/" + op), body,
                token) == null) {
            throw new java.io.IOException(op + " refused");
        }
        return id;
    }

    @Override
    protected void doEdit(ConversationMessage message, String newText) throws Exception {
        change(message, "edit", SupportJson.obj("text", newText));
    }

    @Override
    protected void doDelete(ConversationMessage message) throws Exception {
        change(message, "delete", "{}");
        message.setText(SupportAccount.DELETED_TEXT);
        Conversation c = conversationOf(message);
        if (c != null) {
            fireMessageUpdated(c, message);
        }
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
                // post() reports it, as it does every reply
                return post(c, text, true);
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
                if (r != null && r.containsKey("id")) {
                    Map wrap = new HashMap();
                    List one = new ArrayList();
                    one.add(r);
                    wrap.put("conversations", one);
                    synchronized (SupportInbox.this) {
                        updated.remove(c.getId());
                    }
                    absorb(wrap);
                }
                if (r != null) {
                    fetch(c, true);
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

    /// The team's saved replies, shared by every agent; null when the server
    /// could not be reached.
    AsyncResource<List<String>> savedReplies() {
        return run(new Task<List<String>>() {
            @Override
            public List<String> run() {
                return replies(SupportJson.call("GET", api("replies"), null, token));
            }
        });
    }

    /// Adds or replaces one of the team's saved replies (`"name text"`), or
    /// removes one by name, on the server; answers the list the server kept,
    /// or null when it could not be reached. One reply at a time, so two
    /// agents saving at once each keep theirs.
    AsyncResource<List<String>> editReply(final boolean add, final String value) {
        return run(new Task<List<String>>() {
            @Override
            public List<String> run() {
                String b = "{\"" + (add ? "add" : "remove") + "\":"
                        + com.codename1.ai.ToolLoop.quoteJson(value) + "}";
                return replies(SupportJson.call("POST", api("replies"), b, token));
            }
        });
    }

    private static List<String> replies(Map r) {
        if (r == null) {
            return null;
        }
        List<String> out = new ArrayList<String>();
        List l = SupportJson.list(r, "replies");
        if (l != null) {
            for (Object o : l) {
                if (o instanceof String) {
                    out.add((String) o);
                }
            }
        }
        return out;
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

    /// Assigns the conversation to the named agent.
    public AsyncResource<Boolean> assign(Conversation c, String agent) {
        return action(c, "assign", SupportJson.obj("agent", agent));
    }

    /// Takes the conversation off whoever it is assigned to.
    public AsyncResource<Boolean> unassign(Conversation c) {
        return action(c, "unassign", "{}");
    }

    /// Stops the AI assistant answering this conversation; people answer it.
    public AsyncResource<Boolean> pauseAssistant(Conversation c) {
        return action(c, "pause-assistant", "{}");
    }

    /// Opens a resolved conversation again.
    public AsyncResource<Boolean> reopen(Conversation c) {
        return action(c, "reopen", "{}");
    }

    /// Hides the conversation from the open view for `minutes`; 0 unsnoozes.
    /// A new visitor message brings it back early.
    public AsyncResource<Boolean> snooze(Conversation c, int minutes) {
        return action(c, "snooze", "{\"minutes\":" + Math.max(0, minutes) + "}");
    }

    /// Adds or removes a tag.
    public AsyncResource<Boolean> tag(Conversation c, String tag, boolean add) {
        return action(c, "tag", "{\"tag\":" + com.codename1.ai.ToolLoop.quoteJson(tag)
                + ",\"add\":" + add + "}");
    }

    /// Sets the priority: `normal`, `high` or `urgent`.
    public AsyncResource<Boolean> setPriority(Conversation c, String priority) {
        return action(c, "priority", SupportJson.obj("priority", priority));
    }

    /// Turns the AI assistant on or off for every conversation.
    public AsyncResource<Boolean> setAssistantEnabled(final boolean on) {
        return run(new Task<Boolean>() {
            @Override
            public Boolean run() {
                Map r = SupportJson.call("POST", api("settings"), "{\"assistant\":" + on + "}", token);
                if (r != null) {
                    synchronized (SupportInbox.this) {
                        if (listInfo != null) {
                            Map copy = new HashMap(listInfo);
                            copy.put("assistant", Boolean.valueOf(SupportJson.bool(r, "assistant")));
                            listInfo = copy;
                        }
                    }
                    changed("list");
                }
                return Boolean.valueOf(r != null && SupportJson.bool(r, "assistant") == on);
            }
        });
    }

    /// The team's numbers over the last `days` days (the backend's
    /// `SupportService.metrics`): volume, median first-response and
    /// resolution times, ratings and CSAT. Null when it failed.
    public AsyncResource<Map> metrics(final int days) {
        return run(new Task<Map>() {
            @Override
            public Map run() {
                return SupportJson.call("GET", api("metrics") + "?days=" + days, null, token);
            }
        });
    }

    /// Sends a message to many conversations at once (the backend's
    /// `SupportCampaign`): those active in the last `activeDays` days (0 for
    /// all), optionally only signed-in visitors, and mailed with `subject`
    /// to verified addresses when it isn't null. The result counts `chats`,
    /// `emails`, `unverified` and `unsubscribed`; null when it failed.
    public AsyncResource<Map> sendCampaign(final String text, final String subject, final int activeDays,
            final boolean signedInOnly) {
        return run(new Task<Map>() {
            @Override
            public Map run() {
                String body = "{\"text\":" + com.codename1.ai.ToolLoop.quoteJson(text)
                        + (subject == null ? "" : ",\"subject\":" + com.codename1.ai.ToolLoop.quoteJson(subject))
                        + ",\"activeDays\":" + activeDays + ",\"signedIn\":" + signedInOnly + "}";
                return SupportJson.call("POST", api("campaigns"), body, token);
            }
        });
    }

    /// Quiet mode, the team's do-not-disturb: visitors are told the team is
    /// away and agents get no alerts.
    public AsyncResource<Boolean> setQuietMode(final boolean on) {
        return run(new Task<Boolean>() {
            @Override
            public Boolean run() {
                Map r = SupportJson.call("POST", api("settings"), "{\"quiet\":" + on + "}", token);
                if (r != null) {
                    synchronized (SupportInbox.this) {
                        if (listInfo != null) {
                            Map copy = new HashMap(listInfo);
                            copy.put("quiet", Boolean.valueOf(SupportJson.bool(r, "quiet")));
                            listInfo = copy;
                        }
                    }
                    changed("list");
                }
                return Boolean.valueOf(r != null && SupportJson.bool(r, "quiet") == on);
            }
        });
    }

    /// Agents may change their own messages until they delete them.
    @Override
    public boolean canChange(ConversationMessage message) {
        return !SupportAccount.DELETED_TEXT.equals(message.getText());
    }

    /// Tells the visitor this agent is typing, or stopped.
    public AsyncResource<Boolean> sendTyping(Conversation c, boolean typing) {
        return post(c, "typing", "{\"typing\":" + typing + "}");
    }

    /// Sends a question with quick-reply buttons.
    public AsyncResource<Boolean> sendChoices(Conversation c, String text, List<String> options) {
        StringBuilder b = new StringBuilder("{\"text\":").append(com.codename1.ai.ToolLoop.quoteJson(text))
                .append(",\"options\":[");
        for (int i = 0; i < options.size(); i++) {
            b.append(i > 0 ? "," : "").append(com.codename1.ai.ToolLoop.quoteJson(options.get(i)));
        }
        return post(c, "choices", b.append("]}").toString());
    }

    /// Sends a card: a title, a body and a button that opens `url`.
    public AsyncResource<Boolean> sendCard(Conversation c, String title, String body, String url,
            String button) {
        return post(c, "card", SupportJson.obj("title", title, "body", body, "url", url,
                "button", button));
    }

    /// Sends a file to the visitor.
    public AsyncResource<Boolean> sendFile(final Conversation c, final String name, final byte[] data) {
        return run(new Task<Boolean>() {
            @Override
            public Boolean run() {
                Map m = SupportJson.upload(conv(c, "files"), name, data, token);
                echo(c, m);
                return Boolean.valueOf(m != null);
            }
        });
    }

    private AsyncResource<Boolean> post(final Conversation c, final String action, final String body) {
        return run(new Task<Boolean>() {
            @Override
            public Boolean run() {
                Map m = SupportJson.call("POST", conv(c, action), body, token);
                if (!"typing".equals(action)) {
                    echo(c, m);
                }
                return Boolean.valueOf(m != null);
            }
        });
    }

    private void echo(Conversation c, Map m) {
        if (m == null || !m.containsKey("id")) {
            return;
        }
        ConversationMessage sent = record(c, m, false);
        if (sent != null) {
            hydrate(c, sent);
            fireMessageReceived(c, sent);
        }
    }

    /// One view of the desk, for the screen: `open`, `mine`, `unassigned`,
    /// `snoozed` or `resolved`, optionally searched. Answers the summaries
    /// and remembers the counts, agents and assistant switch.
    AsyncResource<List<Map>> listView(final String view, final String query) {
        return run(new Task<List<Map>>() {
            @Override
            public List<Map> run() throws Exception {
                int[] status = new int[1];
                Map r = SupportJson.call("GET", api("conversations?view=" + SupportJson.encode(view)
                        + (query == null || query.length() == 0 ? "" : "&q=" + SupportJson.encode(query))),
                        null, token, status);
                if (r == null && (status[0] == 401 || status[0] == 403)) {
                    throw new TokenRejectedException();
                }
                if (r == null) {
                    throw new java.io.IOException("the inbox could not be loaded");
                }
                List<Map> out = new ArrayList<Map>();
                List list = SupportJson.list(r, "conversations");
                if (list != null) {
                    for (Object o : list) {
                        if (o instanceof Map) {
                            out.add((Map) o);
                            synchronized (SupportInbox.this) {
                                summaries.put(SupportJson.str((Map) o, "id"), (Map) o);
                            }
                        }
                    }
                }
                synchronized (SupportInbox.this) {
                    listInfo = r;
                }
                return out;
            }
        });
    }

    /// Fetches the conversation's details and anything new now.
    AsyncResource<Boolean> refresh(final Conversation c) {
        return run(new Task<Boolean>() {
            @Override
            public Boolean run() {
                fetch(c, true);
                return Boolean.TRUE;
            }
        });
    }

    /// Shows the inbox: the conversation list with its views, search and the
    /// assistant switch, and the conversation with the team's actions, the
    /// visitor's details and their live draft for the one tapped.
    ///
    /// The inbox it creates keeps polling for the life of the app. To stop it,
    /// for example when the agent leaves the desk, create the inbox yourself and
    /// show it with [#show(SupportInbox)], then call `disconnect()` on it.
    public static Form show(String server, String agentToken) {
        return SupportInboxScreen.show(new SupportInbox(server, agentToken));
    }

    /// Shows the desk over an inbox you created, so you can `disconnect()` it
    /// when the agent leaves:
    ///
    /// ```java
    /// SupportInbox inbox = new SupportInbox("https://api.example.com/support", "agent-token");
    /// SupportInbox.show(inbox);
    /// // when the agent leaves the desk
    /// inbox.disconnect();
    /// ```
    public static Form show(SupportInbox inbox) {
        return SupportInboxScreen.show(inbox);
    }
}
