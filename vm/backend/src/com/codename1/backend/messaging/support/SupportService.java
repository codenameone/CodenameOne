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
package com.codename1.backend.messaging.support;

import com.codename1.ai.guard.GuardResult;
import com.codename1.ai.guard.GuardSource;
import com.codename1.ai.guard.PromptGuard;
import com.codename1.backend.log.Logger;
import com.codename1.backend.mail.Mail;
import com.codename1.backend.mail.MailSender;

import java.security.SecureRandom;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executor;

/// The support desk: conversations between visitors, an AI assistant and the
/// team.
///
/// A conversation starts with the assistant answering, when one is configured.
/// It goes to people when the visitor asks for one, when the assistant cannot
/// help, or when an agent replies. [SupportHandler] serves all of this over
/// HTTP to the app's `SupportChat`, the agents' `SupportInbox` and the web
/// widget; server code can also drive it directly.
///
/// ```java
/// SupportService desk = new SupportService(new InMemorySupportStore())
///         .setAssistant(new SupportAi(model, "You support the Acme Notes app.")
///                 .setKnowledgeBase(kb))
///         .setNotifier(new MailAndPushNotifier(new MailSender(), push, "Acme Support")
///                 .addAgentEmail("support@acme.example"))
///         .setMailer(new MailSender());
/// ```
public final class SupportService {
    private static final Logger LOG = Logger.getLogger(SupportService.class);
    private static final String HEX = "0123456789abcdef";
    /// A visitor counts as away when nothing of theirs has polled for this long.
    static final long AWAY_MILLIS = 45000L;
    /// Agents are notified about one conversation at most this often.
    static final long AGENT_NOTIFY_MILLIS = 5 * 60000L;
    /// The longest message kept, in characters.
    static final int MAX_TEXT = 4000;
    /// How often looking at a conversation is written back to the store.
    static final long SEEN_SAVE_MILLIS = 15000L;

    private final SupportStore store;
    private final SecureRandom random = new SecureRandom();
    private final Map<String, Long> agentNotified = new HashMap<String, Long>();
    private final PromptGuard inputGuard = PromptGuard.defaults();
    private SupportAi assistant;
    private SupportNotifier notifier;
    private MailSender mailer;
    private Executor executor;
    private String assistantName = "Assistant";
    private String teamName = "Support";
    private String greeting = "Hi! How can we help?";
    private String transcriptFrom;
    private int maxMessages = 500;
    private final java.util.concurrent.atomic.AtomicBoolean assistantEnabled =
            new java.util.concurrent.atomic.AtomicBoolean(true);
    private final java.util.concurrent.atomic.AtomicBoolean showAgentTyping =
            new java.util.concurrent.atomic.AtomicBoolean(true);
    private final Map<String, Typing> visitorTyping = new HashMap<String, Typing>();
    private final Map<String, Typing> agentTyping = new HashMap<String, Typing>();
    /// How long a typing signal counts without a refresh.
    static final long TYPING_MILLIS = 6000L;
    /// The largest attachment accepted, in bytes.
    public static final int MAX_FILE_BYTES = 5 * 1024 * 1024;
    /// The most files one conversation may hold.
    public static final int MAX_FILES_PER_CONVERSATION = 10;
    /// The longest draft kept for the agents' live preview.
    static final int MAX_DRAFT = 1000;

    /// One typing signal: who, what so far (visitors only) and when.
    static final class Typing {
        final String who;
        final String draft;
        final long at;

        Typing(String who, String draft, long at) {
            this.who = who;
            this.draft = draft;
            this.at = at;
        }
    }

    /// Turns the assistant on or off for the whole desk, at run time. Off,
    /// every visitor message waits for a person; conversations keep their
    /// state, so turning it back on resumes where they were.
    public SupportService setAssistantEnabled(boolean on) {
        assistantEnabled.set(on);
        putFlag(SETTING_ASSISTANT, on);
        return this;
    }

    /// True when an assistant is configured and turned on.
    public boolean isAssistantEnabled() {
        return assistant != null && flag(SETTING_ASSISTANT, assistantEnabled.get());
    }

    /// Whether visitors see "Dana is typing". On by default; the agents'
    /// view of the visitor's typing is always on.
    public SupportService setShowAgentTyping(boolean show) {
        showAgentTyping.set(show);
        return this;
    }

    /// True when the assistant answers this conversation's next message.
    public boolean assistantAnswers(SupportConversation c) {
        return isAssistantEnabled() && !c.isHumanMode() && !c.isForgotten();
    }

    /// A desk over a store.
    public SupportService(SupportStore store) {
        if (store == null) {
            throw new NullPointerException("store");
        }
        this.store = store;
    }

    /// The store.
    public SupportStore getStore() {
        return store;
    }

    /// The AI assistant, or null to send every conversation straight to people.
    public SupportService setAssistant(SupportAi ai) {
        assistant = ai;
        return this;
    }

    /// The assistant, or null.
    public SupportAi getAssistant() {
        return assistant;
    }

    /// Who is told when a conversation needs them, or null for nobody.
    public SupportService setNotifier(SupportNotifier n) {
        notifier = n;
        return this;
    }

    /// The notifier, or null.
    public SupportNotifier getNotifier() {
        return notifier;
    }

    /// Sends transcripts, or null to disable them.
    public SupportService setMailer(MailSender m) {
        mailer = m;
        return this;
    }

    /// The sender address of transcripts; the mailer's default when null.
    public SupportService setTranscriptFrom(String address) {
        transcriptFrom = address;
        return this;
    }

    /// Runs the assistant's replies. By default each runs on a thread of its
    /// own so that a visitor's message is stored and answered at once while the
    /// model thinks; tests pass a direct executor.
    public SupportService setExecutor(Executor e) {
        executor = e;
        return this;
    }

    /// The assistant's display name.
    public SupportService setAssistantName(String name) {
        assistantName = name;
        return this;
    }

    /// The assistant's display name.
    public String getAssistantName() {
        return assistantName;
    }

    /// The team's display name.
    public SupportService setTeamName(String name) {
        teamName = name;
        return this;
    }

    /// The team's display name.
    public String getTeamName() {
        return teamName;
    }

    /// The most messages one conversation may hold; 500 by default. A visitor
    /// message past it is refused, so a script cannot grow one conversation
    /// without bound.
    public SupportService setMaxMessages(int max) {
        maxMessages = max;
        return this;
    }

    /// The first message of every conversation, or null for none.
    public SupportService setGreeting(String text) {
        greeting = text;
        return this;
    }

    /// The first message of every conversation, or null for none.
    public String getGreeting() {
        return greeting;
    }

    /// The shortest time between two transcripts a visitor asks for.
    public static final long TRANSCRIPT_INTERVAL_MS = 10L * 60L * 1000L;

    private final Map<String, Long> transcriptSent = new HashMap<String, Long>();

    /// Starts a conversation.
    ///
    /// #### Parameters
    ///
    /// - `visitorId`: a stable id for the visitor, or null to mint one
    ///
    /// - `name`: their name, or null
    ///
    /// - `email`: their address, or null; ignored when not an address
    ///
    /// - `channel`: `app` or `web`
    public SupportConversation start(String visitorId, String name, String email, String channel) {
        return start(visitorId, name, email, channel, null);
    }

    /// Starts a conversation with the client's context: page or app,
    /// platform, device, current screen and anything the developer added.
    /// The values are the client's own claim and are shown to agents as text.
    ///
    /// #### Parameters
    ///
    /// - `context`: key to value, or null
    public SupportConversation start(String visitorId, String name, String email, String channel,
            Map<String, String> context) {
        return start(visitorId, name, email, channel, context, null);
    }

    /// The prefix of the visitor id of a signed-in visitor's conversations.
    /// A client can't send one: its own id is replaced.
    static final String ACCOUNT_VISITOR = "account:";

    /// The visitor id an erased conversation is left with, followed by its own id.
    static final String FORGOTTEN_VISITOR = "forgotten:";

    /// The visitor id of one being erased, followed by the account's. No longer than
    /// `ACCOUNT_VISITOR`, so that it fits the column for every account that signed in.
    static final String FORGETTING_VISITOR = "forget:";

    /// How many conversations [#forgetAccount] loads at a time.
    private static final int FORGET_BATCH = 100;

    /// Starts a conversation, for a signed-in visitor when `user` is set.
    ///
    /// #### Parameters
    ///
    /// - `user`: the account, or null for an anonymous visitor
    public SupportConversation start(String visitorId, String name, String email, String channel,
            Map<String, String> context, SupportUser user) {
        long now = System.currentTimeMillis();
        String vid = visitorId == null || visitorId.startsWith(ACCOUNT_VISITOR)
                || SupportConversation.forgotten(visitorId) ? randomId()
                : clean(visitorId, 64);
        SupportConversation c = new SupportConversation(randomId(), vid, channel, now);
        c.setVisitorName(cleanLine(name, 80));
        if (email != null && Mail.isAddress(email.trim())) {
            c.setEmail(email.trim());
        }
        c.setVisitorSeenAt(now);
        if (user != null) {
            bindAccount(c, user);
        }
        if (context != null) {
            for (Map.Entry<String, String> e : context.entrySet()) {
                c.putContext(e.getKey(), e.getValue());
            }
        }
        if (!isAssistantEnabled()) {
            c.setHumanMode(true);
        }
        store.save(c);
        // A conversation that answers a proactive message opens with it, as
        // the team's. The client names the rule by id and the text comes from
        // here, so a client can't put words in the team's mouth.
        String invited = null;
        String asked = context == null ? null : context.get("proactive");
        for (SupportProactive p : proactive) {
            if (p.getId().equals(asked)) {
                invited = p.getText();
            }
        }
        if (invited != null) {
            post(c, SupportMessage.Author.AGENT, teamName, invited, null);
        } else if (greeting != null && greeting.length() > 0) {
            post(c, isAssistantEnabled() ? SupportMessage.Author.BOT : SupportMessage.Author.AGENT,
                    isAssistantEnabled() ? assistantName : teamName, greeting, null);
        }
        if (isAssistantEnabled()) {
            event(c, SupportMessage.Author.SYSTEM, "ai", "You're chatting with " + assistantName
                    + ", our AI assistant. Ask for a person any time.");
        }
        fire(SupportListener.Event.STARTED, c, channel);
        return c;
    }

    /// A conversation, or null.
    public SupportConversation get(String id) {
        return store.get(id);
    }

    /// The messages a visitor sees, after `afterId`; also records that the
    /// visitor is looking.
    public List<SupportMessage> visitorMessages(SupportConversation c, long afterId) {
        long now = System.currentTimeMillis();
        boolean save = now - c.getVisitorSeenAt() > SEEN_SAVE_MILLIS;
        c.setVisitorSeenAt(now);
        if (save) {
            store.setVisitorSeen(c.getId(), now);
        }
        List<SupportMessage> out = new ArrayList<SupportMessage>();
        for (SupportMessage m : store.messages(c.getId(), afterId)) {
            if (m.isVisibleToVisitor()) {
                out.add(m);
            }
        }
        return out;
    }

    /// Every message, internal notes included, after `afterId`.
    public List<SupportMessage> agentMessages(SupportConversation c, long afterId) {
        return store.messages(c.getId(), afterId);
    }

    /// A visitor wrote.
    ///
    /// The message is stored at once. In assistant mode the assistant then
    /// answers on the executor; in human mode, or with no assistant, the agents
    /// are notified.
    ///
    /// #### Returns
    ///
    /// the stored message
    public SupportMessage visitorMessage(final SupportConversation c, String text) {
        String body = text == null ? "" : clean(text, MAX_TEXT);
        if (body.length() == 0) {
            throw new IllegalArgumentException("empty message");
        }
        if (c.isForgotten()) {
            throw new IllegalArgumentException("this conversation was erased; start a new one");
        }
        if (store.count(c.getId()) >= maxMessages) {
            throw new IllegalArgumentException("this conversation is full; start a new one");
        }
        long now = System.currentTimeMillis();
        c.setVisitorSeenAt(now);
        c.setSnoozedUntil(0);
        synchronized (visitorTyping) {
            visitorTyping.remove(c.getId());
        }
        if (c.getStatus() == SupportConversation.Status.CLOSED) {
            c.setStatus(c.isHumanMode() ? SupportConversation.Status.PENDING
                    : SupportConversation.Status.OPEN);
        }
        final SupportMessage m = post(c, SupportMessage.Author.VISITOR, c.getVisitorName() == null
                ? "Visitor" : c.getVisitorName(), body, null);
        if (c.isForgotten()) {
            // erased while this message was on its way, and the message with it
            return m;
        }
        // Agents see what the guard thought of every visitor message, even in
        // human mode where no model reads it.
        GuardResult g = inputGuard.check(body, GuardSource.USER);
        if (!g.getFindings().isEmpty()) {
            m.setGuardNote(g.describe());
            if (!update(c, m)) {
                return m;
            }
        }
        if (!assistantAnswers(c)) {
            c.setHumanMode(true);
            c.setStatus(SupportConversation.Status.PENDING);
            c.addUnreadForAgents();
            store.save(c);
            notifyAgents(c, m);
            return m;
        }
        store.save(c);
        Runnable reply = new Runnable() {
            @Override
            public void run() {
                assistantReply(c, m);
            }
        };
        if (executor != null) {
            executor.execute(reply);
        } else {
            Thread t = new Thread(reply, "support-assistant");
            t.start();
        }
        return m;
    }

    void assistantReply(SupportConversation asked, SupportMessage question) {
        SupportConversation c = asked;
        List<SupportMessage> history = new ArrayList<SupportMessage>();
        for (SupportMessage m : store.messages(c.getId(), 0)) {
            if (m.getId() < question.getId() && m.isVisibleToVisitor()) {
                history.add(m);
            }
        }
        SupportAi.Reply r;
        try {
            r = assistant.answer(history, question.getText());
        } catch (RuntimeException e) {
            LOG.warn("support assistant failed: {}", e.getMessage());
            SupportConversation left = store.get(c.getId());
            if (left == null || left.isForgotten()) {
                return;
            }
            handoff(c, "The assistant ran into a problem.");
            return;
        }
        SupportConversation now = store.get(c.getId());
        if (now == null || !assistantAnswers(now)) {
            // An agent took over while the model was thinking: their reply
            // stands, the assistant's is dropped. Re-read, because a
            // persistent store hands every request its own copy.
            return;
        }
        c = now;
        SupportMessage answer = post(c, SupportMessage.Author.BOT, assistantName, r.getText(), null);
        if (c.isForgotten()) {
            return;
        }
        if (r.getGuardLog() != null) {
            answer.setGuardNote(r.getGuardLog());
            if (!update(c, answer)) {
                return;
            }
            if (question.getGuardNote() == null) {
                question.setGuardNote(r.getGuardLog());
                if (!update(c, question)) {
                    return;
                }
            }
        }
        if (r.isHandoff()) {
            handoff(c, null);
        } else {
            maybeNotifyVisitor(c, answer);
        }
    }

    /// Hands a conversation to people.
    ///
    /// #### Parameters
    ///
    /// - `reason`: a note for agents, or null
    public void handoff(SupportConversation c, String reason) {
        if (c.isHumanMode() && c.getStatus() == SupportConversation.Status.PENDING) {
            return;
        }
        c.setHumanMode(true);
        c.setStatus(SupportConversation.Status.PENDING);
        c.addUnreadForAgents();
        fire(SupportListener.Event.HANDED_OFF, c, reason);
        String text;
        if (isAway()) {
            long back = backAt();
            text = "The " + teamName + " team is away right now"
                    + (back > 0 ? " and back " + backText(back) : "") + ".";
            text += c.getEmail() == null ? " Leave your email address and we'll reply there."
                    : " We'll reply by email.";
        } else {
            text = "You're in the queue for a person from " + teamName + ".";
            if (c.getEmail() == null) {
                text += " Leave your email address and we'll let you know when they reply.";
            }
        }
        SupportMessage m = event(c, SupportMessage.Author.SYSTEM, "handoff", text);
        if (reason != null) {
            post(c, SupportMessage.Author.NOTE, "System", reason, null);
        }
        notifyAgents(c, lastVisitorMessage(c, m));
    }

    /// An agent wrote.
    ///
    /// #### Parameters
    ///
    /// - `agent`: the agent's display name
    ///
    /// - `text`: the reply
    ///
    /// - `internal`: true for a note other agents see and the visitor does not
    public SupportMessage agentMessage(SupportConversation c, String agent, String text,
            boolean internal) {
        String body = text == null ? "" : clean(text, MAX_TEXT * 4);
        if (body.length() == 0) {
            throw new IllegalArgumentException("empty message");
        }
        String name = agent == null || agent.length() == 0 ? teamName : cleanLine(agent, 80);
        if (internal) {
            return post(c, SupportMessage.Author.NOTE, name, body, null);
        }
        return agentPost(c, name, body, null);
    }

    private SupportMessage agentPost(SupportConversation c, String name, String body, String payload) {
        boolean joined = !c.isHumanMode() || c.getAssignedAgent() == null;
        boolean pausedAi = isAssistantEnabled() && !c.isHumanMode();
        c.setHumanMode(true);
        synchronized (agentTyping) {
            agentTyping.remove(c.getId());
        }
        c.setStatus(SupportConversation.Status.OPEN);
        c.setUnreadForAgents(0);
        if (c.getAssignedAgent() == null) {
            c.setAssignedAgent(name);
        }
        if (joined) {
            event(c, SupportMessage.Author.SYSTEM, "joined", name + " from " + teamName
                    + " joined the conversation" + (pausedAi ? "; " + assistantName
                    + " has stepped back." : "."));
        }
        SupportMessage m = post(c, SupportMessage.Author.AGENT, name, body, payload);
        maybeNotifyVisitor(c, m);
        return m;
    }

    /// Marks a conversation's visitor messages read by the agents.
    public void markReadByAgents(SupportConversation c) {
        c.setUnreadForAgents(0);
        c.setAgentSeenAt(System.currentTimeMillis());
        store.save(c);
    }

    /// Assigns a conversation to an agent, or unassigns it with null.
    public void assign(SupportConversation c, String agent) {
        assign(c, agent, null);
    }

    /// Assigns a conversation, recording who did it as an internal event.
    ///
    /// #### Parameters
    ///
    /// - `agent`: the assignee, or null to unassign
    ///
    /// - `by`: the agent who made the change, or null
    public void assign(SupportConversation c, String agent, String by) {
        String a = agent == null || agent.trim().length() == 0 ? null : cleanLine(agent, 80);
        String old = c.getAssignedAgent();
        if (a == null ? old == null : a.equals(old)) {
            return;
        }
        c.setAssignedAgent(a);
        String who = by == null ? "" : " by " + cleanLine(by, 80);
        event(c, SupportMessage.Author.NOTE, "assigned", a == null ? "Unassigned" + who + "."
                : "Assigned to " + a + who + ".");
        fire(SupportListener.Event.ASSIGNED, c, a);
    }

    /// Pauses the assistant for one conversation: the visitor's next messages
    /// wait for a person.
    public void pauseAssistant(SupportConversation c, String by) {
        if (c.isHumanMode()) {
            return;
        }
        c.setHumanMode(true);
        if (c.getStatus() == SupportConversation.Status.OPEN) {
            c.setStatus(SupportConversation.Status.PENDING);
        }
        event(c, SupportMessage.Author.SYSTEM, "ai-off", assistantName
                + " has stepped back; a person from " + teamName + " will reply.");
    }

    /// Snoozes a conversation until a time, or wakes it with 0. A visitor
    /// message wakes it too.
    public void snooze(SupportConversation c, long until, String by) {
        c.setSnoozedUntil(until <= System.currentTimeMillis() ? 0 : until);
        event(c, SupportMessage.Author.NOTE, "snoozed", c.getSnoozedUntil() == 0
                ? "Woken up." : "Snoozed until "
                + new SimpleDateFormat("EEE HH:mm").format(new Date(until)) + ".");
    }

    /// Adds or removes a tag.
    public void tag(SupportConversation c, String tag, boolean add) {
        boolean changed = add ? c.addTag(tag) : c.removeTag(tag);
        if (changed) {
            store.save(c);
        }
    }

    /// Sets the priority: `high`, `urgent` or anything else for normal.
    public void setPriority(SupportConversation c, String priority) {
        c.setPriority(priority);
        store.save(c);
    }

    /// Reopens a closed conversation.
    public void reopen(SupportConversation c, String by) {
        if (c.getStatus() != SupportConversation.Status.CLOSED) {
            return;
        }
        c.setStatus(c.isHumanMode() ? SupportConversation.Status.PENDING
                : SupportConversation.Status.OPEN);
        event(c, SupportMessage.Author.SYSTEM, "reopened", "This conversation was reopened.");
        fire(SupportListener.Event.REOPENED, c, null);
    }

    /// The visitor is typing; `draft` is what they have so far, shown live to
    /// agents and never stored, guarded or given to the assistant. An empty
    /// draft means they stopped.
    public void visitorTyping(SupportConversation c, String draft) {
        String d = draft == null ? "" : clean(draft, MAX_DRAFT);
        synchronized (visitorTyping) {
            if (d.length() == 0) {
                visitorTyping.remove(c.getId());
            } else {
                visitorTyping.put(c.getId(), new Typing(null, d, System.currentTimeMillis()));
                prune(visitorTyping);
            }
        }
    }

    /// What the visitor is typing right now, or null.
    public String visitorDraft(SupportConversation c) {
        synchronized (visitorTyping) {
            Typing t = visitorTyping.get(c.getId());
            return t == null || System.currentTimeMillis() - t.at > TYPING_MILLIS ? null : t.draft;
        }
    }

    /// An agent is typing (true) or stopped (false).
    public void agentTyping(SupportConversation c, String agent, boolean typing) {
        synchronized (agentTyping) {
            if (!typing) {
                agentTyping.remove(c.getId());
            } else {
                agentTyping.put(c.getId(), new Typing(cleanLine(agent, 80), null,
                        System.currentTimeMillis()));
                prune(agentTyping);
            }
        }
    }

    /// The agent typing in a conversation, or null; always null for the
    /// visitor when [#setShowAgentTyping(boolean)] is off.
    public String agentTypingName(SupportConversation c, boolean forVisitor) {
        if (forVisitor && !showAgentTyping.get()) {
            return null;
        }
        synchronized (agentTyping) {
            Typing t = agentTyping.get(c.getId());
            return t == null || System.currentTimeMillis() - t.at > TYPING_MILLIS ? null : t.who;
        }
    }

    private static void prune(Map<String, Typing> m) {
        if (m.size() < 5000) {
            return;
        }
        long now = System.currentTimeMillis();
        java.util.Iterator<Typing> it = m.values().iterator();
        while (it.hasNext()) {
            if (now - it.next().at > TYPING_MILLIS) {
                it.remove();
            }
        }
    }

    /// Attaches a file. Images are recognised by their bytes, not by the
    /// name or the type the client claimed; a PDF is kept as one; anything
    /// else is stored as `application/octet-stream` and only ever downloaded.
    ///
    /// #### Parameters
    ///
    /// - `author`: [SupportMessage.Author#VISITOR] or [SupportMessage.Author#AGENT]
    ///
    /// - `name`: the author's name, for an agent
    ///
    /// - `fileName`: the file's name
    ///
    /// - `data`: the bytes, at most [#MAX_FILE_BYTES]
    ///
    /// #### Returns
    ///
    /// the message that carries it
    private final Object attachLock = new Object();
    /// Uploads in progress per conversation, guarded by attachLock.
    private final Map<String, Integer> uploading = new HashMap<String, Integer>();

    public SupportMessage attach(SupportConversation c, SupportMessage.Author author, String name,
            String fileName, byte[] data) {
        if (data == null || data.length == 0) {
            throw new IllegalArgumentException("empty file");
        }
        if (data.length > MAX_FILE_BYTES) {
            throw new IllegalArgumentException("file too large");
        }
        String fn = safeFileName(fileName);
        String mime = sniff(data);
        SupportFile f = new SupportFile(randomId(), c.getId(), fn, mime, data,
                System.currentTimeMillis());
        // Concurrent uploads to one conversation each reserve a place before
        // the check, so they cannot all pass it before any is counted. The
        // monitor only guards the in-memory count: holding one across the
        // store's I/O would wedge a host thread under virtual threads.
        final String cid = c.getId();
        int racing;
        synchronized (attachLock) {
            Integer n = uploading.get(cid);
            racing = n == null ? 0 : n.intValue();
            uploading.put(cid, Integer.valueOf(racing + 1));
        }
        try {
            if (store.count(cid) + racing >= maxMessages) {
                throw new IllegalArgumentException("this conversation is full; start a new one");
            }
            // Anyone can open a conversation, so files per conversation are capped
            // as well as their size; with the rate limits that bounds what one
            // address can store.
            if (store.fileCount(cid) + racing >= MAX_FILES_PER_CONVERSATION) {
                throw new IllegalArgumentException("too many files in this conversation");
            }
            store.saveFile(f);
        } finally {
            synchronized (attachLock) {
                Integer n = uploading.get(cid);
                if (n == null || n.intValue() <= 1) {
                    uploading.remove(cid);
                } else {
                    uploading.put(cid, Integer.valueOf(n.intValue() - 1));
                }
            }
        }
        Map<String, Object> p = new java.util.LinkedHashMap<String, Object>();
        p.put("type", "file");
        p.put("id", f.getId());
        p.put("name", fn);
        p.put("mime", mime);
        p.put("size", Integer.valueOf(data.length));
        String payload = com.codename1.backend.Json.write(p);
        if (author == SupportMessage.Author.AGENT) {
            return agentPost(c, name == null || name.length() == 0 ? teamName : cleanLine(name, 80),
                    fn, payload);
        }
        c.setVisitorSeenAt(System.currentTimeMillis());
        SupportMessage m = post(c, SupportMessage.Author.VISITOR, c.getVisitorName() == null
                ? "Visitor" : c.getVisitorName(), fn, payload);
        if (!assistantAnswers(c)) {
            c.setHumanMode(true);
            c.setStatus(SupportConversation.Status.PENDING);
            c.addUnreadForAgents();
            store.save(c);
            notifyAgents(c, m);
        }
        return m;
    }

    /// A stored file of this conversation, or null.
    public SupportFile file(SupportConversation c, String id) {
        SupportFile f = store.file(id);
        return f == null || !f.getConversationId().equals(c.getId()) ? null : f;
    }

    /// An agent sends quick replies: the visitor sees buttons, and the one
    /// they tap is sent as their message.
    public SupportMessage agentChoices(SupportConversation c, String agent, String text,
            List<String> options) {
        List<String> clean = new ArrayList<String>();
        if (options != null) {
            for (String o : options) {
                String t = o == null ? "" : cleanLine(o, 60);
                if (t.length() > 0 && clean.size() < 8) {
                    clean.add(t);
                }
            }
        }
        if (clean.isEmpty()) {
            throw new IllegalArgumentException("no options");
        }
        String body = clean(text, MAX_TEXT);
        Map<String, Object> p = new java.util.LinkedHashMap<String, Object>();
        p.put("type", "choices");
        p.put("options", clean);
        return agentPost(c, agentName(agent), body == null || body.length() == 0 ? "Choose one:"
                : body, com.codename1.backend.Json.write(p));
    }

    /// An agent sends a card: a title, a body and an optional link button.
    /// The link must be http or https.
    public SupportMessage agentCard(SupportConversation c, String agent, String title, String body,
            String url, String button) {
        String t = cleanLine(title, 120);
        if (t == null || t.length() == 0) {
            throw new IllegalArgumentException("a card needs a title");
        }
        Map<String, Object> p = new java.util.LinkedHashMap<String, Object>();
        p.put("type", "card");
        p.put("title", t);
        p.put("body", body == null ? "" : clean(body, 1000));
        if (url != null && url.trim().length() > 0) {
            String u = url.trim();
            if (!(u.regionMatches(true, 0, "https://", 0, 8)
                    || u.regionMatches(true, 0, "http://", 0, 7)) || u.length() > 2000) {
                throw new IllegalArgumentException("a card link must be http or https");
            }
            p.put("url", u);
            p.put("button", button == null || button.trim().length() == 0 ? "Open"
                    : cleanLine(button, 40));
        }
        return agentPost(c, agentName(agent), t, com.codename1.backend.Json.write(p));
    }

    private String agentName(String agent) {
        return agent == null || agent.length() == 0 ? teamName : cleanLine(agent, 80);
    }

    /// The visitor's conversations, most recent first.
    public List<SupportConversation> visitorHistory(SupportConversation c, int limit) {
        return store.byVisitor(c.getVisitorId(), limit);
    }

    /// Which conversations an inbox view shows.
    public enum View {
        /// Open and pending, not snoozed.
        OPEN,
        /// Assigned to the agent asking.
        MINE,
        /// Open or pending with nobody assigned.
        UNASSIGNED,
        /// Snoozed.
        SNOOZED,
        /// Closed.
        RESOLVED,
        /// Everything.
        ALL
    }

    /// The agents' inbox: one view, filtered by a search over the visitor's
    /// name, email, tags, the assigned agent and every message's text, most
    /// recent first.
    ///
    /// #### Parameters
    ///
    /// - `view`: which conversations
    ///
    /// - `agent`: the agent asking, for [View#MINE]
    ///
    /// - `query`: search text, or null
    ///
    /// - `limit`: at most this many
    public List<SupportConversation> inbox(View view, String agent, String query, int limit) {
        long now = System.currentTimeMillis();
        List<SupportConversation> out = new ArrayList<SupportConversation>();
        String q = query == null ? "" : query.trim();
        java.util.Set<String> inMessages = q.length() == 0 ? java.util.Collections.<String>emptySet()
                : new java.util.HashSet<String>(store.searchMessages(q, 500));
        for (SupportConversation c : store.list(view == View.RESOLVED
                ? SupportConversation.Status.CLOSED : null, Math.max(limit * 4, 200))) {
            boolean closed = c.getStatus() == SupportConversation.Status.CLOSED;
            boolean snoozed = c.getSnoozedUntil() > now;
            boolean keep;
            switch (view) {
                case MINE:
                    keep = !closed && agent != null && agent.equals(c.getAssignedAgent());
                    break;
                case UNASSIGNED:
                    keep = !closed && !snoozed && c.getAssignedAgent() == null;
                    break;
                case SNOOZED:
                    keep = !closed && snoozed;
                    break;
                case RESOLVED:
                    keep = closed;
                    break;
                case ALL:
                    keep = true;
                    break;
                default:
                    keep = !closed && !snoozed;
                    break;
            }
            if (keep && q.length() > 0) {
                keep = contains(c.getVisitorName(), q) || contains(c.getEmail(), q)
                        || contains(c.getLastPreview(), q) || contains(c.getTags().toString(), q)
                        || contains(c.getAssignedAgent(), q) || inMessages.contains(c.getId());
            }
            if (keep) {
                out.add(c);
                if (out.size() >= limit) {
                    break;
                }
            }
        }
        return out;
    }

    private static boolean contains(String hay, String needle) {
        if (hay == null) {
            return false;
        }
        int n = needle.length();
        for (int i = 0; i + n <= hay.length(); i++) {
            if (hay.regionMatches(true, i, needle, 0, n)) {
                return true;
            }
        }
        return false;
    }

    static String safeFileName(String name) {
        String n = name == null ? "" : cleanLine(name, 120);
        StringBuilder b = new StringBuilder(n.length());
        for (int i = 0; i < n.length(); i++) {
            char ch = n.charAt(i);
            b.append(ch == '/' || ch == '\\' || ch == '"' || ch == ';' ? '_' : ch);
        }
        String t = b.toString().trim();
        return t.length() == 0 ? "file" : t;
    }

    /// The type of a file by its first bytes.
    static String sniff(byte[] d) {
        if (d.length >= 8 && (d[0] & 0xff) == 0x89 && d[1] == 'P' && d[2] == 'N' && d[3] == 'G') {
            return "image/png";
        }
        if (d.length >= 3 && (d[0] & 0xff) == 0xff && (d[1] & 0xff) == 0xd8 && (d[2] & 0xff) == 0xff) {
            return "image/jpeg";
        }
        if (d.length >= 6 && d[0] == 'G' && d[1] == 'I' && d[2] == 'F' && d[3] == '8') {
            return "image/gif";
        }
        if (d.length >= 12 && d[0] == 'R' && d[1] == 'I' && d[2] == 'F' && d[3] == 'F'
                && d[8] == 'W' && d[9] == 'E' && d[10] == 'B' && d[11] == 'P') {
            return "image/webp";
        }
        if (d.length >= 5 && d[0] == '%' && d[1] == 'P' && d[2] == 'D' && d[3] == 'F' && d[4] == '-') {
            return "application/pdf";
        }
        return "application/octet-stream";
    }

    /// Hands a conversation back to the assistant.
    public void returnToAssistant(SupportConversation c) {
        if (assistant == null) {
            return;
        }
        if (!c.isHumanMode()) {
            return;
        }
        c.setHumanMode(false);
        c.setStatus(SupportConversation.Status.OPEN);
        event(c, SupportMessage.Author.SYSTEM, "ai-on", assistantName
                + ", our AI assistant, is back to help. Ask for a person any time.");
    }

    /// Closes a conversation.
    ///
    /// #### Parameters
    ///
    /// - `emailTranscript`: true to email the visitor the transcript, when they
    ///   left an address and a mailer is configured
    public void close(SupportConversation c, boolean emailTranscript) {
        c.setStatus(SupportConversation.Status.CLOSED);
        c.setUnreadForAgents(0);
        c.setClosedAt(System.currentTimeMillis());
        event(c, SupportMessage.Author.SYSTEM, "resolved", "This conversation was marked resolved.");
        if (askForRating.get() && c.getRating() == 0) {
            event(c, SupportMessage.Author.SYSTEM, "rate", "How did we do?");
        }
        if (emailTranscript && c.getEmail() != null) {
            emailTranscript(c, c.getEmail());
        }
        fire(SupportListener.Event.CLOSED, c, null);
    }

    private final java.util.concurrent.atomic.AtomicBoolean quietMode =
            new java.util.concurrent.atomic.AtomicBoolean();
    private final java.util.concurrent.atomic.AtomicReference<SupportHours> hours =
            new java.util.concurrent.atomic.AtomicReference<SupportHours>();

    /// Sets when the team answers, or null (the default) for always.
    public void setHours(SupportHours h) {
        hours.set(h);
    }

    /// The team's hours, or null.
    public SupportHours getHours() {
        return hours.get();
    }

    static final String SETTING_QUIET = "desk.quiet";
    static final String SETTING_ASSISTANT = "desk.assistant";
    static final String SETTING_REPLIES = "desk.replies";
    static final String OPT_OUT = "optout:";
    private static final long FLAG_TTL_MS = 5000;
    private final Map<String, long[]> flags = new HashMap<String, long[]>();

    /// A desk switch the inbox flips at run time. It lives in the store, so it
    /// survives a restart and every instance behind a load balancer agrees;
    /// each instance re-reads it at most every few seconds. `fallback` is the
    /// value set in code, used until someone flips it.
    private boolean flag(String key, boolean fallback) {
        long now = System.currentTimeMillis();
        synchronized (flags) {
            long[] f = flags.get(key);
            if (f != null && now - f[1] < FLAG_TTL_MS) {
                return f[0] == 1;
            }
        }
        String v = store.setting(key);
        boolean on = v == null ? fallback : "true".equals(v);
        synchronized (flags) {
            flags.put(key, new long[] {on ? 1 : 0, now});
        }
        return on;
    }

    private void putFlag(String key, boolean on) {
        if (store == null) {
            return;
        }
        store.setSetting(key, on ? "true" : "false");
        synchronized (flags) {
            flags.put(key, new long[] {on ? 1 : 0, System.currentTimeMillis()});
        }
    }

    private final List<SupportListener> listeners =
            new java.util.concurrent.CopyOnWriteArrayList<SupportListener>();

    /// Adds a listener for what happens to conversations; see
    /// [SupportListener].
    public SupportService addListener(SupportListener l) {
        if (l != null) {
            listeners.add(l);
        }
        return this;
    }

    /// Removes a listener.
    public void removeListener(SupportListener l) {
        listeners.remove(l);
    }

    private void fire(SupportListener.Event e, SupportConversation c, String detail) {
        for (SupportListener l : listeners) {
            try {
                l.onEvent(e, c, detail);
            } catch (RuntimeException ex) {
                LOG.warn("support listener failed: {}", ex.getMessage());
            }
        }
    }

    /// The team's saved replies, shared by every agent and every device.
    public List<String> getSavedReplies() {
        return parseReplies(store.setting(SETTING_REPLIES));
    }

    private static List<String> parseReplies(String v) {
        List<String> out = new ArrayList<String>();
        if (v == null) {
            return out;
        }
        try {
            Object o = com.codename1.backend.Json.parse(v);
            if (o instanceof List) {
                for (Object x : (List) o) {
                    if (x instanceof String) {
                        out.add((String) x);
                    }
                }
            }
        } catch (java.io.IOException e) {
            LOG.warn("saved replies unreadable: {}", e.getMessage());
        }
        return out;
    }

    /// The most saved replies the team keeps.
    public static final int MAX_SAVED_REPLIES = 200;

    /// Adds one of the team's saved replies, `"name text"`, replacing the one
    /// with the same name. Throws IllegalArgumentException when the team
    /// already has [#MAX_SAVED_REPLIES] and this is a new name.
    public void addSavedReply(String reply) {
        String r = reply == null ? "" : clean(reply, 2000).trim();
        int sp = r.indexOf(' ');
        if (sp <= 0) {
            throw new IllegalArgumentException("a saved reply is a name, a space and its text");
        }
        String name = r.substring(0, sp + 1);
        store.updateSetting(SETTING_REPLIES, new AddReply(name, r));
    }

    /// Removes the team's saved reply with this name.
    public void removeSavedReply(String name) {
        if (name == null || name.trim().length() == 0) {
            return;
        }
        String prefix = name.trim() + " ";
        store.updateSetting(SETTING_REPLIES, new RemoveReply(prefix));
    }

    /// [#addSavedReply]'s change to the stored list.
    private static final class AddReply implements SupportStore.SettingUpdate {
        private final String name;
        private final String reply;

        AddReply(String name, String reply) {
            this.name = name;
            this.reply = reply;
        }

        @Override
        public String apply(String current) {
            List<String> all = parseReplies(current);
            boolean replaced = false;
            for (int i = 0; i < all.size(); i++) {
                if (all.get(i).startsWith(name)) {
                    all.set(i, reply);
                    replaced = true;
                }
            }
            if (!replaced) {
                if (all.size() >= MAX_SAVED_REPLIES) {
                    throw new IllegalArgumentException("the team already has "
                            + MAX_SAVED_REPLIES + " saved replies; delete one first");
                }
                all.add(reply);
            }
            return com.codename1.backend.Json.write(all);
        }
    }

    /// [#removeSavedReply]'s change to the stored list.
    private static final class RemoveReply implements SupportStore.SettingUpdate {
        private final String prefix;

        RemoveReply(String prefix) {
            this.prefix = prefix;
        }

        @Override
        public String apply(String current) {
            List<String> all = parseReplies(current);
            for (int i = all.size() - 1; i >= 0; i--) {
                if (all.get(i).startsWith(prefix)) {
                    all.remove(i);
                }
            }
            return com.codename1.backend.Json.write(all);
        }
    }

    /// Replaces the team's saved replies; at most [#MAX_SAVED_REPLIES], each
    /// at most 2000 characters, blanks dropped.
    public void setSavedReplies(List<String> replies) {
        List<String> clean = new ArrayList<String>();
        if (replies != null) {
            for (String r : replies) {
                String t = r == null ? "" : clean(r, 2000).trim();
                if (t.length() > 0 && clean.size() < MAX_SAVED_REPLIES) {
                    clean.add(t);
                }
            }
        }
        store.setSetting(SETTING_REPLIES, com.codename1.backend.Json.write(clean));
    }

    /// Quiet mode: the team is away whatever the hours say, and agents get no
    /// alerts. Visitors are told so, and the assistant keeps answering.
    public void setQuietMode(boolean quiet) {
        quietMode.set(quiet);
        putFlag(SETTING_QUIET, quiet);
    }

    /// Whether quiet mode is on.
    public boolean isQuietMode() {
        return flag(SETTING_QUIET, quietMode.get());
    }

    /// Whether visitors should expect no person to answer now: quiet mode,
    /// or outside the hours.
    public boolean isAway() {
        SupportHours h = hours.get();
        return isQuietMode() || h != null && !h.isOpen(System.currentTimeMillis());
    }

    /// When the team is back by its hours, or 0 when unknown (quiet mode, or
    /// no hours).
    public long backAt() {
        SupportHours h = hours.get();
        if (isQuietMode() || h == null) {
            return 0;
        }
        return h.nextOpen(System.currentTimeMillis());
    }

    private String backText(long back) {
        SupportHours h = hours.get();
        java.util.Calendar c = java.util.Calendar.getInstance(h.getTimeZone());
        c.setTime(new Date(back));
        String[] days = {"", "Sunday", "Monday", "Tuesday", "Wednesday", "Thursday", "Friday",
            "Saturday"};
        int m = c.get(java.util.Calendar.MINUTE);
        return "on " + days[c.get(java.util.Calendar.DAY_OF_WEEK)] + " at "
                + c.get(java.util.Calendar.HOUR_OF_DAY) + ":" + (m < 10 ? "0" : "") + m
                + " (" + h.getTimeZone().getID() + ")";
    }

    /// Makes a campaign mail's unsubscribe link; [SupportHandler] installs
    /// one when it is given its public address.
    interface UnsubscribeLinks {
        String link(String email);
    }

    private UnsubscribeLinks unsubscribeLinks;

    void setUnsubscribeLinks(UnsubscribeLinks links) {
        unsubscribeLinks = links;
    }

    static final String CAMPAIGN_PAYLOAD = "{\"type\":\"campaign\"}";

    /// Sends a campaign; see [SupportCampaign]. The 5000 most recently active
    /// conversations get the message; opt-outs are read from every
    /// conversation, so an old unsubscribe still holds.
    public SupportCampaign.Result sendCampaign(SupportCampaign campaign) {
        long now = System.currentTimeMillis();
        List<SupportConversation> all = store.list(null, 5000);
        java.util.Set<String> mailed = new java.util.HashSet<String>();
        int chats = 0;
        // Addresses, not conversations: one person in three chats counts once.
        java.util.Set<String> unverified = new java.util.HashSet<String>();
        java.util.Set<String> unsubscribed = new java.util.HashSet<String>();
        boolean mail = campaign.getSubject() != null && mailer != null && unsubscribeLinks != null;
        for (SupportConversation c : all) {
            if (!campaign.matches(c, now)) {
                continue;
            }
            // appended without touching the update time or the preview: a
            // broadcast must not reorder the inbox, show as every row's last
            // message, or make everyone "active" for the next campaign
            store.append(c.getId(), SupportMessage.Author.AGENT, teamName, campaign.getText(),
                    CAMPAIGN_PAYLOAD, now);
            chats++;
            String to = c.getEmail() == null ? null : c.getEmail().trim();
            if (!mail || to == null || mailed.contains(asciiLower(to))) {
                continue;
            }
            if (!c.isEmailVerified()) {
                unverified.add(asciiLower(to));
            } else if (isUnsubscribed(to)) {
                unsubscribed.add(asciiLower(to));
            } else {
                mailed.add(asciiLower(to));
                String link = unsubscribeLinks.link(to);
                try {
                    Mail.Builder b = Mail.to(to).subject(campaign.getSubject())
                            .text(campaign.getText() + "\n\n--\nYou get this because you talked to "
                                    + teamName + ". Unsubscribe: " + link)
                            .header("List-Unsubscribe", "<" + link + ">")
                            .header("List-Unsubscribe-Post", "List-Unsubscribe=One-Click");
                    if (transcriptFrom != null) {
                        b.from(transcriptFrom);
                    }
                    mailer.send(b.build());
                } catch (Exception e) {
                    LOG.warn("support campaign mail failed: {}", e.getMessage());
                    mailed.remove(asciiLower(to));
                }
            }
        }
        // An address one conversation verified was reached; another
        // conversation leaving it unverified does not make it skipped.
        unverified.removeAll(mailed);
        return new SupportCampaign.Result(chats, mailed.size(), unverified.size(), unsubscribed.size());
    }

    /// Addresses compare without case; folded by hand, since
    /// `toLowerCase` follows the server's locale.
    private static String asciiLower(String value) {
        StringBuilder b = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            b.append(c >= 'A' && c <= 'Z' ? (char) (c + ('a' - 'A')) : c);
        }
        return b.toString();
    }

    /// How the team is doing over the last `days` days, from what the store
    /// holds (the 5000 most recent conversations):
    ///
    /// | key | meaning |
    /// |---|---|
    /// | `conversations` | conversations started |
    /// | `web`, `app` | of those, by channel |
    /// | `handedOff` | how many reached a person |
    /// | `firstResponseMedianMs` | median time from the visitor's first message to the first answer, by the assistant or a person; -1 with none |
    /// | `firstHumanResponseMedianMs` | the same, counting only people |
    /// | `resolutionMedianMs` | median time from start to resolved, for resolved ones; -1 with none |
    /// | `resolved`, `open`, `pending` | by status now |
    /// | `ratings`, `ratingAverage`, `csat` | ratings given, their mean, and the share of 4 and 5 in percent |
    ///
    /// It reads every message of every conversation in the window, so call it
    /// for a report, not per request.
    public Map<String, Object> metrics(int days) {
        long now = System.currentTimeMillis();
        long from = days <= 0 ? 0 : now - days * 86400000L;
        int count = 0;
        int web = 0;
        int handed = 0;
        int resolved = 0;
        int open = 0;
        int pending = 0;
        int ratings = 0;
        int ratingSum = 0;
        int happy = 0;
        List<Long> first = new ArrayList<Long>();
        List<Long> firstHuman = new ArrayList<Long>();
        List<Long> resolution = new ArrayList<Long>();
        for (SupportConversation c : store.list(null, 5000)) {
            if (c.getCreatedAt() < from) {
                continue;
            }
            count++;
            if ("web".equals(c.getChannel())) {
                web++;
            }
            if (c.isHumanMode()) {
                handed++;
            }
            switch (c.getStatus()) {
                case CLOSED:
                    resolved++;
                    if (c.getClosedAt() > 0) {
                        resolution.add(Long.valueOf(c.getClosedAt() - c.getCreatedAt()));
                    }
                    break;
                case PENDING:
                    pending++;
                    break;
                default:
                    open++;
            }
            if (c.getRating() > 0) {
                ratings++;
                ratingSum += c.getRating();
                if (c.getRating() >= 4) {
                    happy++;
                }
            }
            long asked = -1;
            boolean answered = false;
            for (SupportMessage m : store.messages(c.getId(), 0)) {
                if (m.getPayload() != null && m.getPayload().startsWith(CAMPAIGN_PAYLOAD)) {
                    continue; // a broadcast is no answer
                }
                SupportMessage.Author a = m.getAuthor();
                if (a == SupportMessage.Author.VISITOR && asked < 0) {
                    asked = m.getTimestamp();
                } else if (asked >= 0 && (a == SupportMessage.Author.BOT || a == SupportMessage.Author.AGENT)) {
                    if (!answered) {
                        first.add(Long.valueOf(m.getTimestamp() - asked));
                        answered = true;
                    }
                    if (a == SupportMessage.Author.AGENT) {
                        firstHuman.add(Long.valueOf(m.getTimestamp() - asked));
                        break;
                    }
                }
            }
        }
        Map<String, Object> out = new java.util.LinkedHashMap<String, Object>();
        out.put("days", Integer.valueOf(days));
        out.put("conversations", Integer.valueOf(count));
        out.put("web", Integer.valueOf(web));
        out.put("app", Integer.valueOf(count - web));
        out.put("handedOff", Integer.valueOf(handed));
        out.put("firstResponseMedianMs", Long.valueOf(median(first)));
        out.put("firstHumanResponseMedianMs", Long.valueOf(median(firstHuman)));
        out.put("resolutionMedianMs", Long.valueOf(median(resolution)));
        out.put("resolved", Integer.valueOf(resolved));
        out.put("open", Integer.valueOf(open));
        out.put("pending", Integer.valueOf(pending));
        out.put("ratings", Integer.valueOf(ratings));
        out.put("ratingAverage", Double.valueOf(ratings == 0 ? 0 : Math.round(ratingSum * 10.0 / ratings) / 10.0));
        out.put("csat", Integer.valueOf(ratings == 0 ? 0 : happy * 100 / ratings));
        return out;
    }

    private static long median(List<Long> values) {
        if (values.isEmpty()) {
            return -1;
        }
        long[] v = new long[values.size()];
        for (int i = 0; i < v.length; i++) {
            v[i] = values.get(i).longValue();
        }
        java.util.Arrays.sort(v);
        return v[v.length / 2];
    }

    /// Stops campaign mail to an address, on every conversation it has.
    public void unsubscribe(String email) {
        if (email == null) {
            return;
        }
        // one row per address, not a flag on each of its conversations: a
        // one-click unsubscribe must not scan or rewrite the whole table
        String key = optOutKey(email);
        if (key != null) {
            store.setSetting(key, "true");
        }
    }

    /// Whether the address asked for no more campaign mail.
    public boolean isUnsubscribed(String email) {
        String key = optOutKey(email);
        return key != null && store.setting(key) != null;
    }

    private static String optOutKey(String email) {
        String e = email == null ? "" : asciiLower(email.trim());
        return e.length() == 0 || e.length() > 190 ? null : OPT_OUT + e;
    }

    private final List<SupportProactive> proactive =
            new java.util.concurrent.CopyOnWriteArrayList<SupportProactive>();

    /// Adds a message the team offers before the visitor writes; see
    /// [SupportProactive]. A rule with the same id replaces the old one.
    public void addProactive(SupportProactive rule) {
        removeProactive(rule.getId());
        proactive.add(rule);
    }

    /// Removes a proactive message by id.
    @SuppressWarnings("ModifyCollectionInEnhancedForLoop") // a list that is copied on each write
    public void removeProactive(String id) {
        for (SupportProactive p : proactive) {
            if (p.getId().equals(id)) {
                proactive.remove(p);
            }
        }
    }

    /// The proactive messages, in the order added.
    public List<SupportProactive> getProactive() {
        return new ArrayList<SupportProactive>(proactive);
    }

    /// The rules as the clients read them; none while the team is away, so
    /// nobody is invited to a chat nobody answers.
    List<Object> proactiveJson() {
        List<Object> out = new ArrayList<Object>();
        if (!isAway()) {
            for (SupportProactive p : proactive) {
                out.add(p.toJson());
            }
        }
        return out;
    }

    private final java.util.concurrent.atomic.AtomicBoolean askForRating =
            new java.util.concurrent.atomic.AtomicBoolean(true);

    /// Whether resolving a conversation asks the visitor to rate it (on by
    /// default). The answer is [SupportConversation#getRating()], one to five.
    public void setAskForRating(boolean ask) {
        askForRating.set(ask);
    }

    /// Records the visitor's rating of a conversation, once: a second rating
    /// is refused, so a script can't fill the team's view with notes. The
    /// team sees it as a note.
    ///
    /// #### Parameters
    ///
    /// - `stars`: one to five
    ///
    /// - `comment`: optional, what the visitor wrote with it
    ///
    /// #### Returns
    ///
    /// false when `stars` is out of range or the conversation is rated
    public synchronized boolean rate(SupportConversation c, int stars, String comment) {
        if (stars < 1 || stars > 5 || c.getRating() > 0) {
            return false;
        }
        String note = comment == null ? null : clean(comment, 1000);
        if (note != null && note.trim().length() == 0) {
            note = null;
        }
        c.setRating(stars, note);
        store.save(c);
        if (c.lastSaveRejected()) {
            // rated by a request that loaded the same unrated row
            return false;
        }
        post(c, SupportMessage.Author.NOTE, "System", "The visitor rated this conversation "
                + stars + " of 5" + (note == null ? "." : ": " + note), null);
        fire(SupportListener.Event.RATED, c, String.valueOf(stars));
        return true;
    }

    /// Ties a conversation to the account the visitor signed in with: the
    /// account's name and address replace what the visitor typed, and their
    /// earlier conversations are found by the account from then on.
    ///
    /// #### Returns
    ///
    /// false when the conversation already belongs to another account
    public synchronized boolean signIn(SupportConversation c, SupportUser user) {
        if (c.isForgotten()) {
            // a token issued before the account was erased is still valid for a while
            return false;
        }
        if (c.getAccount() != null) {
            return c.getAccount().equals(user.getId());
        }
        bindAccount(c, user);
        c.setUpdatedAt(System.currentTimeMillis());
        store.save(c);
        if (c.lastSaveRejected()) {
            // another account bound it after this copy was loaded
            return false;
        }
        event(c, SupportMessage.Author.SYSTEM, "account", "Signed in"
                + (user.getName() == null ? "" : " as " + cleanLine(user.getName(), 80)) + ".");
        fire(SupportListener.Event.SIGNED_IN, c, user.getId());
        return true;
    }

    private void bindAccount(SupportConversation c, SupportUser user) {
        c.setAccount(user.getId());
        c.setVisitorId(ACCOUNT_VISITOR + user.getId());
        if (user.getName() != null) {
            c.setVisitorName(cleanLine(user.getName(), 80));
        }
        String e = user.getEmail() == null ? null : user.getEmail().trim();
        if (e != null && Mail.isAddress(e)) {
            c.setVerifiedEmail(e);
        }
    }

    /// Records the visitor's email address.
    ///
    /// #### Returns
    ///
    /// false when the text is not an address
    public boolean setEmail(SupportConversation c, String email) {
        String e = email == null ? "" : email.trim();
        if (!Mail.isAddress(e) || e.length() > 254) {
            return false;
        }
        if (c.getEmail() != null) {
            // An account's address came from the sign-in and stays. The address is the visitor's own claim, never verified, and every
            // mail the desk sends goes there. Changing it would let one
            // conversation reach any number of strangers under the desk's
            // sender, one transcript each. A visitor with a new address starts
            // a new conversation.
            return e.equalsIgnoreCase(c.getEmail());
        }
        c.setEmail(e);
        c.setUpdatedAt(System.currentTimeMillis());
        store.save(c);
        event(c, SupportMessage.Author.SYSTEM, "email", "Thanks, we'll email " + e
                + " when we reply.");
        return true;
    }

    /// Records the visitor's name.
    public void setVisitorName(SupportConversation c, String name) {
        c.setVisitorName(cleanLine(name, 80));
        store.save(c);
    }

    /// Records the device a visitor's app registered for push, by its
    /// `Push.getPushKey()` value.
    public void setPushTarget(SupportConversation c, String deviceKey) {
        c.setPushTarget(clean(deviceKey, 4096));
        store.save(c);
    }

    /// The conversation as plain text, without internal notes.
    public String transcript(SupportConversation c) {
        SimpleDateFormat fmt = new SimpleDateFormat("yyyy-MM-dd HH:mm");
        StringBuilder b = new StringBuilder();
        b.append(teamName).append(" conversation ").append(c.getId()).append("\n\n");
        for (SupportMessage m : store.messages(c.getId(), 0)) {
            if (!m.isVisibleToVisitor()) {
                continue;
            }
            b.append('[').append(fmt.format(new Date(m.getTimestamp()))).append("] ")
                    .append(m.getAuthorName()).append(": ").append(m.getText()).append("\n");
        }
        return b.toString();
    }

    /// Emails the transcript.
    ///
    /// #### Returns
    ///
    /// false when no mailer is configured, the address is invalid or sending failed
    public boolean emailTranscript(SupportConversation c, String to) {
        if (mailer == null || to == null || !Mail.isAddress(to.trim())) {
            return false;
        }
        try {
            Mail.Builder b = Mail.to(to.trim()).subject("Your conversation with " + teamName)
                    .text(transcript(c));
            if (transcriptFrom != null) {
                b.from(transcriptFrom);
            }
            mailer.send(b.build());
            return true;
        } catch (Exception e) {
            LOG.warn("support transcript failed: {}", e.getMessage());
            return false;
        }
    }

    /// Emails the transcript to the address the visitor left, at most once per
    /// conversation in [#TRANSCRIPT_INTERVAL_MS]. The visitor routes call this:
    /// a conversation's text is the visitor's own, so a desk that mailed it on
    /// every request would deliver spam to the address under its own sender.
    ///
    /// #### Returns
    ///
    /// false when there is no address, the last transcript is too recent or
    /// the mail could not be sent
    public boolean visitorTranscript(SupportConversation c) {
        String to = c.getEmail();
        if (to == null || !hasReply(c)) {
            return false;
        }
        long now = System.currentTimeMillis();
        synchronized (transcriptSent) {
            Long last = transcriptSent.get(c.getId());
            if (last != null && now - last.longValue() < TRANSCRIPT_INTERVAL_MS) {
                return false;
            }
            if (transcriptSent.size() >= 10000) {
                // Only entries past their interval go; clearing the whole map
                // would let a flood of conversations reset every limit.
                java.util.Iterator<Long> it = transcriptSent.values().iterator();
                while (it.hasNext()) {
                    if (now - it.next().longValue() >= TRANSCRIPT_INTERVAL_MS) {
                        it.remove();
                    }
                }
                if (transcriptSent.size() >= 10000) {
                    return false;
                }
            }
            transcriptSent.put(c.getId(), Long.valueOf(now));
        }
        return emailTranscript(c, to);
    }

    /// Whether an agent or the assistant has answered. The address is the
    /// visitor's unverified claim, so until someone answered, a transcript
    /// would only carry text the requester wrote to whoever they named.
    /// The opening line -- the greeting or a proactive invite, posted when the
    /// conversation is created -- is not an answer: counting it would let
    /// anyone mail text of their own to any address from a fresh conversation.
    private boolean hasReply(SupportConversation c) {
        boolean opening = true;
        for (SupportMessage m : store.messages(c.getId(), 0)) {
            SupportMessage.Author a = m.getAuthor();
            if (a == SupportMessage.Author.SYSTEM) {
                continue;
            }
            if (opening) {
                opening = false;
                if (a != SupportMessage.Author.VISITOR) {
                    continue;
                }
            }
            if (a == SupportMessage.Author.AGENT || a == SupportMessage.Author.BOT) {
                return true;
            }
        }
        return false;
    }

    /// Conversations for the agents' inbox, most recent first.
    public List<SupportConversation> inbox(SupportConversation.Status status, int limit) {
        return store.list(status, limit);
    }

    private SupportMessage event(SupportConversation c, SupportMessage.Author author, String event,
            String text) {
        return post(c, author, author == SupportMessage.Author.NOTE ? "System" : teamName, text,
                "{\"type\":\"event\",\"event\":\"" + event + "\"}");
    }

    private SupportMessage post(SupportConversation c, SupportMessage.Author author, String name,
            String text, String payload) {
        long now = System.currentTimeMillis();
        SupportMessage m = store.append(c.getId(), author, name, text, payload, now);
        if (m.isErased()) {
            // the store kept nothing of it, and the file it named goes too, before the save
            // below can fail
            deleteFileOf(payload);
        }
        c.setUpdatedAt(now);
        if (author != SupportMessage.Author.NOTE && (payload == null
                || !payload.startsWith("{\"type\":\"event\""))) {
            c.setLastPreview(MailAndPushNotifier.preview(text), m.getId());
        }
        store.save(c);
        if (c.isForgotten()) {
            // the account was erased between loading the conversation and here
            erase(m);
        }
        return m;
    }

    /// How long a visitor may edit or delete their own message.
    public static final long VISITOR_EDIT_MILLIS = 15 * 60000L;

    /// Revisions to messages already sent (edits and deletes), newest last,
    /// so open clients can replace what they show. Kept in memory: a client
    /// that missed one reloads the conversation.
    private final List<long[]> revisions = new ArrayList<long[]>();
    private final List<String> revisionConversations = new ArrayList<String>();
    private long revisionSeq;
    private static final int MAX_REVISIONS = 500;

    /// The newest revision number; a client passes it back to learn what
    /// changed since.
    public synchronized long revision() {
        return revisionSeq;
    }

    /// The ids of the messages of a conversation revised after `since`, or of
    /// every conversation when `conversationId` is null.
    public synchronized List<Long> revisedSince(String conversationId, long since) {
        List<Long> out = new ArrayList<Long>();
        for (int i = 0; i < revisions.size(); i++) {
            long[] r = revisions.get(i);
            if (r[0] > since && (conversationId == null
                    || conversationId.equals(revisionConversations.get(i)))) {
                Long id = Long.valueOf(r[1]);
                if (!out.contains(id)) {
                    out.add(id);
                }
            }
        }
        return out;
    }

    private synchronized void revised(SupportMessage m) {
        revisions.add(new long[] {++revisionSeq, m.getId()});
        revisionConversations.add(m.getConversationId());
        if (revisions.size() > MAX_REVISIONS) {
            revisions.remove(0);
            revisionConversations.remove(0);
        }
    }

    /// One message of a conversation, or null.
    public SupportMessage message(SupportConversation c, long id) {
        for (SupportMessage m : store.messages(c.getId(), id - 1)) {
            if (m.getId() == id) {
                return m;
            }
            if (m.getId() > id) {
                break;
            }
        }
        return null;
    }

    /// Whether `who` may change a message: a visitor their own messages for
    /// [#VISITOR_EDIT_MILLIS], an agent their own replies and notes. Nobody
    /// edits the assistant's answers, system lines or someone else's words.
    ///
    /// #### Parameters
    ///
    /// - `agent`: the agent asking, or null for the visitor
    public boolean mayChange(SupportMessage m, String agent) {
        if (m == null || m.isDeleted()) {
            return false;
        }
        if (agent == null) {
            return m.getAuthor() == SupportMessage.Author.VISITOR
                    && System.currentTimeMillis() - m.getTimestamp() < VISITOR_EDIT_MILLIS;
        }
        return (m.getAuthor() == SupportMessage.Author.AGENT
                || m.getAuthor() == SupportMessage.Author.NOTE)
                && m.getAuthorName().equals(agentName(agent));
    }

    /// Replaces a message's text and marks it edited.
    ///
    /// #### Parameters
    ///
    /// - `agent`: the agent editing, or null for the visitor
    ///
    /// #### Returns
    ///
    /// the edited message, or null when it isn't theirs to change
    public SupportMessage editMessage(SupportConversation c, long id, String agent, String text) {
        SupportMessage m = message(c, id);
        String t = clean(text, MAX_TEXT);
        if (!mayChange(m, agent) || t == null || t.trim().length() == 0 || isAttachment(m)) {
            return null;
        }
        m.setText(t);
        m.setPayload(withKey(m.getPayload(), "edited", Long.valueOf(System.currentTimeMillis())));
        if (agent == null) {
            // The assistant re-checks every past visitor message each turn, so
            // an edit can't smuggle text past the guard; this keeps what the
            // agents see about the message current.
            GuardResult g = inputGuard.check(t, GuardSource.USER);
            m.setGuardNote(g.getFindings().isEmpty() ? null : g.describe());
        }
        if (!update(c, m)) {
            return null;
        }
        revised(m);
        return m;
    }

    // Writes a message read earlier, whole. When the account was erased since, that brought back
    // its author and words: they go again, and the answer is false. An erasure that starts after
    // the check finds the message as it is written here, in its own last pass.
    private boolean update(SupportConversation c, SupportMessage m) {
        store.update(m);
        SupportConversation now = store.get(c.getId());
        if (now != null && now.isForgotten()) {
            erase(m);
            return false;
        }
        return true;
    }

    /// Erases what an account told the desk, for when the account itself is
    /// deleted: in each of its conversations every message loses its text and
    /// attachment, by whoever wrote it, and the conversation loses the name,
    /// addresses, device, context and rating the visitor gave, and its tags. Each
    /// conversation stays, closed and tied to no one, so the desk's figures
    /// still count it; nothing can lead back to the account.
    ///
    /// #### Parameters
    ///
    /// - `accountId`: the account's id, as [SupportIdentity] reported it
    ///
    /// #### Returns
    ///
    /// how many conversations were erased
    public synchronized int forgetAccount(String accountId) {
        if (accountId == null || accountId.length() == 0) {
            return 0;
        }
        // the second are those an earlier call was stopped in the middle of
        return forgetAll(ACCOUNT_VISITOR + accountId, accountId) + forgetAll(FORGETTING_VISITOR + accountId, accountId);
    }

    private int forgetAll(String visitorId, String accountId) {
        int n = 0;
        List<SupportConversation> batch = store.byVisitor(visitorId, FORGET_BATCH);
        while (!batch.isEmpty()) {
            for (SupportConversation c : batch) {
                forget(c, accountId);
                n++;
            }
            // each one erased left the account, so what is found now is the rest
            batch = store.byVisitor(visitorId, FORGET_BATCH);
        }
        return n;
    }

    private void forget(SupportConversation c, String accountId) {
        eraseMessages(c);
        for (String key : new ArrayList<String>(c.getContext().keySet())) {
            c.putContext(key, null);
        }
        for (String tag : new ArrayList<String>(c.getTags())) {
            c.removeTag(tag);
        }
        c.setVisitorName(null);
        c.setVerifiedEmail(null);
        c.setPushTarget(null);
        c.setRating(0, null);
        c.setLastPreview("");
        c.setAccount(null);
        // Erased, and still found by the account until the last message is: a failure below would
        // otherwise leave one that no later call reaches.
        c.setVisitorId(FORGETTING_VISITOR + accountId);
        c.setStatus(SupportConversation.Status.CLOSED);
        c.setUpdatedAt(System.currentTimeMillis());
        store.save(c);
        // A message stored while the first pass ran is still there. One stored from here on
        // is erased by the request that stores it: its save finds the row erased (post).
        eraseMessages(c);
        // and the file of an upload whose message was stored erased, if deleting it there failed:
        // nothing names it any more, and no later call finds this conversation
        store.deleteFiles(c.getId());
        c.setVisitorId(FORGOTTEN_VISITOR + c.getId());
        store.save(c);
        synchronized (visitorTyping) {
            visitorTyping.remove(c.getId());
        }
    }

    private void eraseMessages(SupportConversation c) {
        for (SupportMessage m : store.messages(c.getId(), 0)) {
            // one its author deleted has the same payload, and still the name and the note
            if (!m.isErased() || m.getGuardNote() != null
                    || m.getAuthor() == SupportMessage.Author.VISITOR && m.getAuthorName() != null
                    && m.getAuthorName().length() > 0) {
                erase(m);
            }
        }
    }

    private void erase(SupportMessage m) {
        deleteFileOf(m.getPayload());
        m.erase();
        store.update(m);
        // a client that has the conversation open replaces what it shows
        revised(m);
    }

    /// Deletes a message: its text and attachment reference are removed
    /// from storage, and a "deleted" line stays in their place.
    ///
    /// #### Returns
    ///
    /// the deleted message, or null when it isn't theirs to delete
    public SupportMessage deleteMessage(SupportConversation c, long id, String agent) {
        SupportMessage m = message(c, id);
        if (!mayChange(m, agent)) {
            return null;
        }
        deleteFileOf(m.getPayload());
        m.setText("");
        m.setPayload(SupportMessage.ERASED);
        update(c, m);
        revised(m);
        return m;
    }

    private static boolean isAttachment(SupportMessage m) {
        return isFile(m.getPayload());
    }

    private static boolean isFile(String payload) {
        return payload != null && payload.startsWith("{\"type\":\"file\"");
    }

    private void deleteFileOf(String payload) {
        if (!isFile(payload)) {
            return;
        }
        Object fid = null;
        try {
            fid = com.codename1.backend.Json.parseObject(payload).get("id");
        } catch (java.io.IOException e) {
            // a damaged payload names no file
        }
        if (fid instanceof String) {
            store.deleteFile((String) fid);
        }
    }

    private static String withKey(String payload, String key, Object value) {
        Map<String, Object> o = new java.util.LinkedHashMap<String, Object>();
        if (payload != null) {
            try {
                for (Object e : com.codename1.backend.Json.parseObject(payload).entrySet()) {
                    Map.Entry en = (Map.Entry) e;
                    o.put(String.valueOf(en.getKey()), en.getValue());
                }
            } catch (java.io.IOException bad) {
                // a damaged payload is replaced
            }
        }
        o.put(key, value);
        return com.codename1.backend.Json.write(o);
    }

    private SupportMessage lastVisitorMessage(SupportConversation c, SupportMessage fallback) {
        SupportMessage last = fallback;
        for (SupportMessage m : store.messages(c.getId(), 0)) {
            if (m.getAuthor() == SupportMessage.Author.VISITOR) {
                last = m;
            }
        }
        return last;
    }

    private void maybeNotifyVisitor(SupportConversation c, SupportMessage m) {
        if (notifier == null) {
            return;
        }
        if (System.currentTimeMillis() - c.getVisitorSeenAt() > AWAY_MILLIS) {
            notifier.notifyVisitor(c, m);
        }
    }

    private void notifyAgents(SupportConversation c, SupportMessage m) {
        // Quiet mode is the team's do-not-disturb: the inbox still fills, but
        // nobody is paged. Outside office hours the alert still goes out, so
        // whoever is on call decides.
        if (notifier == null || isQuietMode()) {
            return;
        }
        long now = System.currentTimeMillis();
        synchronized (agentNotified) {
            Long last = agentNotified.get(c.getId());
            if (last != null && now - last.longValue() < AGENT_NOTIFY_MILLIS) {
                return;
            }
            if (agentNotified.size() >= 10000) {
                java.util.Iterator<Long> it = agentNotified.values().iterator();
                while (it.hasNext()) {
                    if (now - it.next().longValue() >= AGENT_NOTIFY_MILLIS) {
                        it.remove();
                    }
                }
            }
            agentNotified.put(c.getId(), Long.valueOf(now));
        }
        notifier.notifyAgents(c, m);
    }

    String randomId() {
        byte[] b = new byte[16];
        synchronized (random) {
            random.nextBytes(b);
        }
        StringBuilder s = new StringBuilder(32);
        for (byte x : b) {
            s.append(HEX.charAt((x >> 4) & 15)).append(HEX.charAt(x & 15));
        }
        return s.toString();
    }

    static String clean(String s, int max) {
        if (s == null) {
            return null;
        }
        String t = s.trim();
        return t.length() > max ? t.substring(0, max) : t;
    }

    /// A one-line value, such as a name. Control characters and line
    /// separators become spaces: a name ends up in a mail subject, where a
    /// line break makes the mail unsendable.
    static String cleanLine(String s, int max) {
        if (s == null) {
            return null;
        }
        StringBuilder b = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            b.append(c < ' ' || c == 0x7f || c == 0x2028 || c == 0x2029 ? ' ' : c);
        }
        String t = b.toString().trim();
        return t.length() > max ? t.substring(0, max) : t;
    }
}
