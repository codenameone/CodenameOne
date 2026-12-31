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

import com.codename1.ai.guard.PromptGuard;
import com.codename1.ai.ChatMessage;
import com.codename1.io.Log;
import com.codename1.io.Preferences;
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
    private long revision = -1;
    private int rating;
    private boolean away;
    private String proactive;
    private String lastRatePrompt;
    private long backAt;
    private final Map<String, ConversationMessage> byKey = new HashMap<String, ConversationMessage>();
    private boolean polling;
    // Each connect starts a poller of its own generation; a poller from an
    // earlier connect sees a newer generation and exits, even when connect
    // followed disconnect before it woke and saw polling turn false.
    private int pollGeneration;
    private boolean pollSoon;
    private boolean handedOff;
    private boolean needsEmail;
    private String email;
    private boolean signedIn;
    private boolean emailVerified;
    private String authToken;
    private int localIds;
    private boolean aiActive;
    private String assistantName;
    private String teamName;
    private String agentTyping;
    private long seenAt;
    private final Map<String, Map> payloads = new HashMap<String, Map>();
    private final Map<String, String> imageUrls = new HashMap<String, String>();
    private String lastDraft = "";
    private long lastDraftAt;

    /// Participant ids, so a view can tell the roles apart: the AI assistant,
    /// the system (event lines), and the prefix of every human agent's id.
    public static final String ASSISTANT_ID = "assistant";
    /// The id of the participant that writes system lines.
    public static final String SYSTEM_ID = "desk";
    /// The prefix of a human agent's participant id.
    public static final String AGENT_PREFIX = "agent:";

    private final Map<String, String> origin;

    /// An account for a configuration. Connect it before showing it.
    public SupportAccount(SupportConfig config) {
        super(config.getAppName(), Capability.HISTORY, Capability.EDIT, Capability.DELETE);
        this.config = config;
        this.bot = config.getServer() == null ? new SupportBot(config) : null;
        this.conversation = new Conversation("support", ConversationKind.DIRECT, config.getAppName());
        this.assistant = new Participant(ASSISTANT_ID, "AI assistant");
        this.desk = new Participant("desk", config.getAppName());
        this.email = config.getEmail();
        // Read the UI state now, on the EDT, while the app's own form is still
        // current: connect() runs off the EDT, after the chat form has replaced it.
        this.origin = Display.isInitialized() && Display.getInstance().isEdt() ? collectContext() : null;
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
        // A sign-out while this runs ends the session; the conversation the
        // create POST answers must not be saved for the next user then.
        final int session = currentSession();
        // The token of that session: read again later it could be the next user's.
        final String token = bearer();
        String key = PREF + "conversation." + config.getServer();
        String id = Preferences.get(key, null);
        Map c = id == null ? null : SupportJson.call("GET", base() + "/" + SupportJson.encode(id)
                + "?after=0", null, token);
        if (session != currentSession()) {
            // signed out while the GET was in flight: the conversation is the last user's,
            // neither to be shown to the next one nor bound to their account
            throw signedOut();
        }
        if (c != null && token != null && !SupportJson.bool(c, "signedIn")) {
            // Started before the user signed in to the app, and reopened with
            // the app's token: move it to the account as signIn(token) does,
            // or it stays anonymous while the app shows the user signed in.
            String own = base() + "/" + SupportJson.encode(id);
            if (SupportJson.call("POST", own + "/account", "{}", token) != null) {
                Map bound = SupportJson.call("GET", own + "?after=0", null, token);
                if (bound != null) {
                    c = bound;
                }
            }
        }
        if (c == null) {
            String visitor = Preferences.get(PREF + "visitor", null);
            if (visitor == null) {
                // 128 bits from SecureRandom: the id is the visitor's only credential
                PromptGuard ids = new PromptGuard();
                visitor = ids.newBoundary() + ids.newBoundary();
                Preferences.set(PREF + "visitor", visitor);
            }
            String start = SupportJson.obj("visitorId", visitor, "name", config.getVisitorName(),
                    "email", getEmail(), "channel", "app");
            start = start.substring(0, start.length() - 1) + (start.length() > 2 ? "," : "")
                    + "\"context\":" + SupportJson.map(context()) + "}";
            c = SupportJson.call("POST", base(), start, token);
            if (c == null) {
                throw new java.io.IOException("the support server could not be reached");
            }
            if (session != currentSession()) {
                // signed out while the POST was in flight: saving the id would
                // hand this conversation to whoever opens the chat next
                throw signedOut();
            }
            Preferences.set(key, SupportJson.str(c, "id"));
        }
        if (session != currentSession()) {
            throw signedOut();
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

    // connect() reports whatever returns as connected
    private static java.io.IOException signedOut() {
        return new java.io.IOException("signed out while connecting");
    }

    @Override
    protected void doDisconnect() {
        synchronized (pollLock) {
            polling = false;
            pollLock.notifyAll();
        }
    }

    /// What the team sees about where this chat comes from: the app, its
    /// version, the platform and device, the locale, the time zone, the
    /// current form, the reason and the app's own context values.
    Map<String, String> context() {
        if (origin != null) {
            // origin is captured in the constructor, before a launcher calls
            // setProactive(); merge the rule chosen since, or the create
            // request omits it and the server sends the ordinary greeting.
            String rule;
            synchronized (this) {
                rule = proactive;
            }
            if (rule == null) {
                return origin;
            }
            Map<String, String> merged = new java.util.LinkedHashMap<String, String>(origin);
            merged.put("proactive", rule);
            return merged;
        }
        if (!Display.isInitialized() || Display.getInstance().isEdt()) {
            return collectContext();
        }
        final Map<String, String> out = new java.util.LinkedHashMap<String, String>();
        Display.getInstance().callSeriallyAndWait(new Runnable() {
            @Override
            public void run() {
                out.putAll(collectContext());
            }
        });
        return out;
    }

    private Map<String, String> collectContext() {
        Map<String, String> m = new java.util.LinkedHashMap<String, String>();
        m.put("app", config.getAppName());
        String rule;
        synchronized (this) {
            rule = proactive;
        }
        if (rule != null) {
            m.put("proactive", rule);
        }
        if (Display.isInitialized()) {
            Display d = Display.getInstance();
            m.put("appVersion", d.getProperty("AppVersion", null));
            m.put("platform", d.getPlatformName());
            m.put("os", d.getProperty("OS", null) + " " + d.getProperty("OSVer", ""));
            m.put("device", d.getProperty("DeviceName", d.isTablet() ? "Tablet" : "Phone"));
            m.put("screen", d.getDisplayWidth() + "x" + d.getDisplayHeight());
            com.codename1.ui.Form f = d.getCurrent();
            if (f != null) {
                String name = f.getName() != null ? f.getName() : f.getTitle();
                if (name != null && name.length() > 0) {
                    m.put("currentScreen", name);
                }
            }
        }
        m.put("locale", com.codename1.l10n.L10NManager.getInstance().getLocale());
        m.put("timezone", java.util.TimeZone.getDefault().getID());
        if (config.getReason() != null) {
            m.put("reason", config.getReason());
        }
        m.putAll(config.getContext());
        return m;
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
            long rev;
            synchronized (this) {
                after = lastServerId;
                rev = revision;
            }
            Map c = SupportJson.call("GET", url(null) + "?after=" + after
                    + (rev >= 0 ? "&rev=" + rev : ""), null, bearer());
            if (c == null) {
                wait = Math.min(30000, wait * 2);
                continue;
            }
            boolean got = ingest(c, true);
            wait = got ? Math.max(700, config.getPollMillis() / 2)
                    : Math.min(config.getPollMillis() * 4L, wait + config.getPollMillis() / 2);
        }
    }

    /// Takes a conversation reply from the server; true when it held anything new.
    boolean ingest(Map c, boolean notify) {
        synchronized (this) {
            needsEmail = SupportJson.bool(c, "needsEmail");
            signedIn = SupportJson.bool(c, "signedIn");
            emailVerified = SupportJson.bool(c, "emailVerified");
            away = SupportJson.bool(c, "away");
            backAt = SupportJson.num(c, "backAt");
            if (SupportJson.num(c, "rating") > 0) {
                rating = (int) SupportJson.num(c, "rating");
            }
            if (SupportJson.str(c, "email") != null) {
                email = SupportJson.str(c, "email");
            }
            if (SupportJson.bool(c, "human")) {
                handedOff = true;
            }
            aiActive = SupportJson.bool(c, "aiActive");
            if (SupportJson.str(c, "assistantName") != null) {
                assistantName = SupportJson.str(c, "assistantName");
                assistant.setDisplayName(assistantName);
            }
            if (SupportJson.str(c, "team") != null) {
                teamName = SupportJson.str(c, "team");
            }
        }
        applyRevisions(c);
        typingFrom(SupportJson.str(c, "agentTyping"));
        List list = SupportJson.list(c, "messages");
        boolean any = false;
        if (list != null) {
            for (Object o : list) {
                if (o instanceof Map) {
                    ConversationMessage m = fromServer((Map) o);
                    if (m != null) {
                        hydrate(m);
                        any = true;
                        fireMessageReceived(conversation, m);
                        if (notify && m.getDirection() == Direction.INCOMING) {
                            notifyIfAway(m);
                        }
                    }
                }
            }
        }
        // The read receipt is applied after the messages: on a restore the
        // transcript is still empty before the loop, and a later poll with
        // the same seenAt returns early, so applying it first would leave the
        // restored outgoing messages unread for good.
        seenUpTo(SupportJson.num(c, "seenAt"));
        fireConversationUpdated(conversation);
        return any;
    }

    /// The id of the newest "how did we do" line; a conversation closed
    /// twice asks twice, and only the newest offers the stars.
    synchronized String getLastRatePrompt() {
        return lastRatePrompt;
    }

    /// The id of the proactive message the user answered; the server opens
    /// the conversation with that message and the team sees it in the context.
    synchronized void setProactive(String ruleId) {
        proactive = ruleId;
    }

    /// The proactive rules the server offers: maps with `id`, `text`,
    /// optionally `form` and `page`, and `after` in seconds. Blocks; empty
    /// without a server, while the team is away, or when unreachable.
    static List proactiveRules(String server) {
        Map r = server == null ? null : SupportJson.call("GET", server + "/api/proactive", null, null);
        List l = r == null ? null : SupportJson.list(r, "rules");
        return l == null ? new ArrayList() : l;
    }

    /// Whether this device has a conversation with that server already.
    static boolean hasConversation(String server) {
        return Preferences.get(PREF + "conversation." + server, null) != null;
    }

    /// Whether the team said it is away (quiet mode or outside its hours).
    public synchronized boolean isAway() {
        return away;
    }

    /// When the team is back by its hours, or 0 when it didn't say.
    public synchronized long getBackAt() {
        return backAt;
    }

    /// The user's rating of the conversation, one to five, or 0.
    public synchronized int getRating() {
        return rating;
    }

    /// Rates the conversation, once, after the team resolves it.
    ///
    /// #### Parameters
    ///
    /// - `stars`: one to five
    ///
    /// - `comment`: optional
    ///
    /// #### Returns
    ///
    /// true when the server recorded it
    public AsyncResource<Boolean> rate(final int stars, final String comment) {
        return run(new Task<Boolean>() {
            @Override
            public Boolean run() {
                if (config.getServer() == null || getServerId() == null) {
                    return Boolean.FALSE;
                }
                Map r = SupportJson.call("POST", url("rating"), "{\"rating\":" + stars
                        + ",\"comment\":" + com.codename1.ai.ToolLoop.quoteJson(comment == null ? "" : comment)
                        + "}", bearer());
                if (r == null) {
                    return Boolean.FALSE;
                }
                synchronized (SupportAccount.this) {
                    rating = stars;
                }
                SupportAnalytics.rated(stars);
                return Boolean.TRUE;
            }
        });
    }

    /// The line a deleted message leaves behind.
    static final String DELETED_TEXT = "This message was deleted.";

    /// Applies edits and deletes the server reports since the last poll.
    void applyRevisions(Map c) {
        List up = SupportJson.list(c, "updated");
        ConversationMessage[] changed = new ConversationMessage[up == null ? 0 : up.size()];
        boolean[] deleted = new boolean[changed.length];
        synchronized (this) {
            if (SupportJson.num(c, "rev") > 0 || c.containsKey("rev")) {
                revision = Math.max(revision, SupportJson.num(c, "rev"));
            }
            for (int i = 0; i < changed.length; i++) {
                Object o = up.get(i);
                if (!(o instanceof Map)) {
                    continue;
                }
                Map u = (Map) o;
                ConversationMessage m = byKey.get("s" + SupportJson.num(u, "id"));
                if (m == null) {
                    continue;
                }
                deleted[i] = SupportJson.bool(u, "deleted");
                String t = SupportJson.str(u, "text");
                m.setText(deleted[i] ? DELETED_TEXT : t == null ? "" : t);
                m.setEdited(!deleted[i]);
                changed[i] = m;
            }
        }
        for (ConversationMessage m : changed) {
            if (m != null) {
                fireMessageUpdated(conversation, m);
            }
        }
    }

    private String serverId(ConversationMessage m) throws java.io.IOException {
        String id = m.getId();
        if (id == null || !id.startsWith("s")) {
            throw new java.io.IOException("not sent yet");
        }
        return id.substring(1);
    }

    @Override
    protected void doEdit(ConversationMessage message, String newText) throws Exception {
        if (SupportJson.call("POST", url("messages/" + serverId(message) + "/edit"),
                SupportJson.obj("text", newText), bearer()) == null) {
            throw new java.io.IOException("edit refused");
        }
    }

    /// The server lets a visitor change a message for fifteen minutes and
    /// never once it is deleted.
    @Override
    public boolean canChange(ConversationMessage message) {
        return !DELETED_TEXT.equals(message.getText())
                && System.currentTimeMillis() - message.getTimestamp() < CHANGE_WINDOW_MILLIS;
    }

    static final long CHANGE_WINDOW_MILLIS = 15 * 60 * 1000L;

    @Override
    protected void doDelete(ConversationMessage message) throws Exception {
        if (SupportJson.call("POST", url("messages/" + serverId(message) + "/delete"), "{}",
                bearer()) == null) {
            throw new java.io.IOException("delete refused");
        }
        message.setText(DELETED_TEXT);
        fireMessageUpdated(conversation, message);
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
        Map payload = SupportJson.sub(o, "payload");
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
            who = agentNamed(name);
            handedOff = true;
        } else {
            who = desk;
            d = Direction.SYSTEM;
        }
        ConversationMessage m = new ConversationMessage(key, conversation.getId(), who, d, text);
        if (payload != null) {
            payloads.put(key, payload);
            if ("rate".equals(SupportJson.str(payload, "event"))) {
                lastRatePrompt = key;
            }
            if ("file".equals(SupportJson.str(payload, "type"))) {
                String fid = SupportJson.str(payload, "id");
                String mime = SupportJson.str(payload, "mime");
                String fileUrl = url("files/" + SupportJson.encode(fid == null ? "" : fid));
                if (mime != null && mime.startsWith("image/")
                        && SupportJson.num(payload, "size") < 2 * 1024 * 1024) {
                    // fetched by hydrate(), outside this lock
                    imageUrls.put(key, fileUrl);
                } else {
                    m.addAttachment(new Attachment(text, mime, SupportJson.num(payload, "size"),
                            fileUrl));
                }
                m.setText("");
            }
        }
        long time = SupportJson.num(o, "time");
        m.setTimestamp(time > 0 ? time : System.currentTimeMillis());
        // A message ingested after the receipt watermark already covers it
        // starts READ; seenUpTo() only revisits messages when seenAt moves.
        m.setStatus(d == Direction.OUTGOING && m.getTimestamp() <= seenAt
                ? DeliveryStatus.READ : DeliveryStatus.SENT);
        seen.add(key);
        byKey.put(key, m);
        if (SupportJson.bool(o, "deleted")) {
            m.setText(DELETED_TEXT);
        }
        m.setEdited(SupportJson.num(o, "edited") > 0);
        transcript.add(m);
        conversation.setLastMessage(m);
        return m;
    }

    /// Downloads an image attachment so the chat shows the picture; a file
    /// that cannot be fetched shows as a link.
    void hydrate(ConversationMessage m) {
        String u;
        Map p;
        synchronized (this) {
            u = imageUrls.remove(m.getId());
            p = payloads.get(m.getId());
        }
        if (u == null) {
            return;
        }
        String name = SupportJson.str(p, "name");
        String mime = SupportJson.str(p, "mime");
        byte[] data = SupportJson.download(u, bearer());
        m.addAttachment(data != null ? new Attachment(name, mime, data)
                : new Attachment(name, mime, SupportJson.num(p, "size"), u));
    }

    private void typingFrom(String agent) {
        String before;
        synchronized (this) {
            before = agentTyping;
            agentTyping = agent;
        }
        if (agent == null ? before == null : agent.equals(before)) {
            return;
        }
        Participant who = agent == null ? null : agentNamed(agent);
        fireTyping(conversation, who == null ? desk : who, agent != null);
    }

    private synchronized Participant agentNamed(String name) {
        Participant who = agents.get(name);
        if (who == null) {
            who = new Participant(AGENT_PREFIX + name, name);
            agents.put(name, who);
            conversation.addParticipant(who);
        }
        return who;
    }

    private void seenUpTo(long t) {
        List<ConversationMessage> changed = new ArrayList<ConversationMessage>();
        synchronized (this) {
            if (t <= seenAt) {
                return;
            }
            seenAt = t;
            for (ConversationMessage m : transcript) {
                if (m.getDirection() == Direction.OUTGOING && m.getTimestamp() <= t
                        && m.getStatus() != DeliveryStatus.READ) {
                    m.setStatus(DeliveryStatus.READ);
                    changed.add(m);
                }
            }
        }
        for (ConversationMessage m : changed) {
            fireMessageUpdated(conversation, m);
        }
    }

    /// The structured content of a message from the desk, or null: a map with
    /// `type` `choices` (`options`), `card` (`title`, `body`, `url`,
    /// `button`), `file` or `event`.
    public synchronized Map getPayload(String messageId) {
        return messageId == null ? null : payloads.get(messageId);
    }

    /// True while the AI assistant answers this conversation.
    public synchronized boolean isAssistantActive() {
        return config.getServer() == null ? bot.isAvailable() && !handedOff : aiActive;
    }

    /// The team's name as the desk reports it.
    public synchronized String getTeamName() {
        return teamName == null ? config.getAppName() : teamName;
    }

    /// The assistant's name.
    public synchronized String getAssistantName() {
        return assistantName == null ? "AI assistant" : assistantName;
    }

    /// The human agents who have written in this conversation.
    public synchronized List<Participant> getAgents() {
        return new ArrayList<Participant>(agents.values());
    }

    /// Shares what the user is typing with the team (see
    /// [SupportConfig#shareDraft(boolean)]). Call it as the text changes; it
    /// sends at most every 400ms and an empty draft at once.
    public void updateDraft(final String draft) {
        if (config.getServer() == null || !config.isShareDraft()) {
            return;
        }
        final String d = draft == null ? "" : draft;
        long now = System.currentTimeMillis();
        synchronized (this) {
            if (serverId == null || d.equals(lastDraft)
                    || (d.length() > 0 && now - lastDraftAt < 400)) {
                return;
            }
            lastDraft = d;
            lastDraftAt = now;
        }
        run(new Task<Boolean>() {
            @Override
            public Boolean run() {
                return Boolean.valueOf(SupportJson.call("POST", url("typing"),
                        SupportJson.obj("draft", d), bearer()) != null);
            }
        });
    }

    /// Sends a file, at most 5MB: an image shows in the chat, anything else
    /// as a file the team downloads.
    public AsyncResource<Boolean> sendFile(final String name, final byte[] data) {
        return run(new Task<Boolean>() {
            @Override
            public Boolean run() {
                if (config.getServer() == null || data == null || data.length == 0) {
                    return Boolean.FALSE;
                }
                Map m = SupportJson.upload(url("files"), name, data, bearer());
                if (m == null) {
                    return Boolean.FALSE;
                }
                ConversationMessage sent = fromServer(m, false);
                if (sent != null) {
                    hydrate(sent);
                    fireMessageReceived(conversation, sent);
                }
                synchronized (pollLock) {
                    pollSoon = true;
                    pollLock.notifyAll();
                }
                return Boolean.TRUE;
            }
        });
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
        SupportAnalytics.messageSent();
        if (config.getServer() != null) {
            Map m = SupportJson.call("POST", url("messages"), SupportJson.obj("text", text), bearer());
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
                    ? SupportUi.t("support.chat.noTeam", "I can't reach a member of the team from here, sorry.")
                    : SupportUi.t("support.chat.emailHandoff", "A member of the team can take it from here by"
                    + " email. Use \"Email the team\" to send them this conversation.");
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
                boolean ok = SupportJson.call("POST", url("human"), "{}", bearer()) != null;
                if (ok) {
                    SupportAnalytics.handoff();
                }
                synchronized (pollLock) {
                    pollSoon = true;
                    pollLock.notifyAll();
                }
                return Boolean.valueOf(ok);
            }
        });
    }

    /// The token sent with every request, the app's own session with your
    /// server, or null.
    synchronized String bearer() {
        return authToken != null ? authToken : config.getAuthToken();
    }

    /// Whether the user is signed in to your server, so the team knows who
    /// they are. A user who only typed an email address is not.
    public synchronized boolean isSignedIn() {
        return signedIn;
    }

    /// Whether [#getEmail] came from the user's account rather than from what
    /// they typed.
    public synchronized boolean isEmailVerified() {
        return emailVerified;
    }

    /// Signs the chat in after the user signed in to your app: the token is
    /// sent with every request from now on, and the conversation moves to
    /// their account. False when the server didn't accept the token.
    ///
    /// #### Parameters
    ///
    /// - `token`: the session token your server issued, sent as a bearer
    ///   token like your app's other requests
    public AsyncResource<Boolean> signIn(final String token) {
        return run(new Task<Boolean>() {
            @Override
            public Boolean run() {
                synchronized (SupportAccount.this) {
                    authToken = token;
                }
                if (config.getServer() == null || getServerId() == null) {
                    return Boolean.TRUE;
                }
                Map r = SupportJson.call("POST", url("account"), "{}", bearer());
                if (r == null) {
                    return Boolean.FALSE;
                }
                SupportAnalytics.signedIn();
                synchronized (pollLock) {
                    pollSoon = true;
                    pollLock.notifyAll();
                }
                return Boolean.TRUE;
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
                        && SupportJson.call("POST", url("email"), SupportJson.obj("email", a), bearer()) == null) {
                    return Boolean.FALSE;
                }
                synchronized (SupportAccount.this) {
                    email = a;
                }
                SupportAnalytics.emailLeft();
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
                        && SupportJson.call("POST", url("transcript"), "{}", bearer()) != null);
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
                        && SupportJson.call("POST", url("push"), SupportJson.obj("deviceKey", deviceKey), bearer()) != null);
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

    /// Whether this device already has a conversation on that server, so a
    /// launcher can follow it before the user opens the chat again.
    static boolean hasConversation(SupportConfig config) {
        return config.getServer() != null
                && Preferences.get(PREF + "conversation." + config.getServer(), null) != null;
    }

    /// Forgets this device's anonymous visitor identity; the next
    /// conversation starts under a new one.
    public static void forgetVisitor() {
        Preferences.delete(PREF + "visitor");
    }

    private static int sessionGeneration;

    // doConnect() runs on a network thread and signOut() on the EDT, so the
    // counter is read and bumped under the class lock, like the rest of this
    // class's cross-thread state.
    private static synchronized int currentSession() {
        return sessionGeneration;
    }

    /// Ends the current session: a connect still in flight does not save the
    /// conversation it creates. Called by a sign-out.
    static synchronized void endSession() {
        sessionGeneration++;
    }

    /// Clears this device as the stored conversation's push target on the
    /// server, so a signed-out device stops receiving its reply previews.
    /// The URL and the token are taken now, before a sign-out discards them;
    /// the request runs on its own thread. The backend stores the missing
    /// `deviceKey` of an empty body as no target.
    static void revokePush(SupportConfig config, String bearer) {
        String server = config.getServer();
        String id = server == null ? null : Preferences.get(PREF + "conversation." + server, null);
        if (id == null) {
            return;
        }
        final String url = server + "/api/conversations/" + SupportJson.encode(id) + "/push";
        final String token = bearer;
        new Thread(new Runnable() {
            @Override
            public void run() {
                SupportJson.call("POST", url, "{}", token);
            }
        }, "support-push-revoke").start();
    }

    /// Forgets the stored conversation, so the next connect starts a new one.
    public static void forgetConversation(String server) {
        Preferences.delete(PREF + "conversation." + server);
    }
}
