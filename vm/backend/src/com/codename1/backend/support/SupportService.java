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
package com.codename1.backend.support;

import com.codename1.backend.ai.guard.GuardResult;
import com.codename1.backend.ai.guard.GuardSource;
import com.codename1.backend.ai.guard.PromptGuard;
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
        long now = System.currentTimeMillis();
        SupportConversation c = new SupportConversation(randomId(), visitorId == null ? randomId()
                : visitorId, channel, now);
        c.setVisitorName(cleanLine(name, 80));
        if (email != null && Mail.isAddress(email.trim())) {
            c.setEmail(email.trim());
        }
        c.setVisitorSeenAt(now);
        if (assistant == null) {
            c.setHumanMode(true);
        }
        store.save(c);
        if (greeting != null && greeting.length() > 0) {
            post(c, SupportMessage.Author.BOT, assistant == null ? teamName : assistantName, greeting);
        }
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
            store.save(c);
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
        if (store.count(c.getId()) >= maxMessages) {
            throw new IllegalArgumentException("this conversation is full; start a new one");
        }
        long now = System.currentTimeMillis();
        c.setVisitorSeenAt(now);
        if (c.getStatus() == SupportConversation.Status.CLOSED) {
            c.setStatus(c.isHumanMode() ? SupportConversation.Status.PENDING
                    : SupportConversation.Status.OPEN);
        }
        final SupportMessage m = post(c, SupportMessage.Author.VISITOR, c.getVisitorName() == null
                ? "Visitor" : c.getVisitorName(), body);
        // Agents see what the guard thought of every visitor message, even in
        // human mode where no model reads it.
        GuardResult g = inputGuard.check(body, GuardSource.USER);
        if (!g.getFindings().isEmpty()) {
            m.setGuardNote(g.describe());
            store.update(m);
        }
        if (c.isHumanMode() || assistant == null) {
            c.setHumanMode(true);
            c.setStatus(SupportConversation.Status.PENDING);
            c.setUnreadForAgents(c.getUnreadForAgents() + 1);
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
            handoff(c, "The assistant ran into a problem.");
            return;
        }
        SupportConversation now = store.get(c.getId());
        if (now == null || now.isHumanMode()) {
            // An agent took over while the model was thinking: their reply
            // stands, the assistant's is dropped. Re-read, because a
            // persistent store hands every request its own copy.
            return;
        }
        c = now;
        SupportMessage answer = post(c, SupportMessage.Author.BOT, assistantName, r.getText());
        if (r.getGuardLog() != null) {
            answer.setGuardNote(r.getGuardLog());
            store.update(answer);
            if (question.getGuardNote() == null) {
                question.setGuardNote(r.getGuardLog());
                store.update(question);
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
        c.setUnreadForAgents(c.getUnreadForAgents() + 1);
        String text = "A member of the team will reply here.";
        if (c.getEmail() == null) {
            text += " Leave your email address and we'll let you know when they do.";
        }
        SupportMessage m = post(c, SupportMessage.Author.SYSTEM, teamName, text);
        if (reason != null) {
            post(c, SupportMessage.Author.NOTE, "System", reason);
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
            return post(c, SupportMessage.Author.NOTE, name, body);
        }
        boolean joined = !c.isHumanMode() || c.getAssignedAgent() == null;
        c.setHumanMode(true);
        c.setStatus(SupportConversation.Status.OPEN);
        c.setUnreadForAgents(0);
        if (c.getAssignedAgent() == null) {
            c.setAssignedAgent(name);
        }
        if (joined) {
            post(c, SupportMessage.Author.SYSTEM, teamName, name + " joined the conversation.");
        }
        SupportMessage m = post(c, SupportMessage.Author.AGENT, name, body);
        maybeNotifyVisitor(c, m);
        return m;
    }

    /// Marks a conversation's visitor messages read by the agents.
    public void markReadByAgents(SupportConversation c) {
        c.setUnreadForAgents(0);
        store.save(c);
    }

    /// Assigns a conversation to an agent, or unassigns it with null.
    public void assign(SupportConversation c, String agent) {
        c.setAssignedAgent(agent);
        c.setUpdatedAt(System.currentTimeMillis());
        store.save(c);
    }

    /// Hands a conversation back to the assistant.
    public void returnToAssistant(SupportConversation c) {
        if (assistant == null) {
            return;
        }
        c.setHumanMode(false);
        c.setStatus(SupportConversation.Status.OPEN);
        post(c, SupportMessage.Author.SYSTEM, teamName, assistantName + " is back to help.");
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
        post(c, SupportMessage.Author.SYSTEM, teamName, "This conversation was closed.");
        if (emailTranscript && c.getEmail() != null) {
            emailTranscript(c, c.getEmail());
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
        boolean first = c.getEmail() == null;
        if (!first) {
            // The address is the visitor's own claim, never verified, and every
            // mail the desk sends goes there. Changing it would let one
            // conversation reach any number of strangers under the desk's
            // sender, one transcript each. A visitor with a new address starts
            // a new conversation.
            return e.equalsIgnoreCase(c.getEmail());
        }
        c.setEmail(e);
        c.setUpdatedAt(System.currentTimeMillis());
        store.save(c);
        if (first) {
            post(c, SupportMessage.Author.SYSTEM, teamName, "Thanks, we'll email " + e
                    + " when we reply.");
        }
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
        if (to == null) {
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

    /// Conversations for the agents' inbox, most recent first.
    public List<SupportConversation> inbox(SupportConversation.Status status, int limit) {
        return store.list(status, limit);
    }

    private SupportMessage post(SupportConversation c, SupportMessage.Author author, String name,
            String text) {
        long now = System.currentTimeMillis();
        SupportMessage m = store.append(c.getId(), author, name, text, now);
        c.setUpdatedAt(now);
        if (author != SupportMessage.Author.NOTE) {
            c.setLastPreview(MailAndPushNotifier.preview(text));
        }
        store.save(c);
        return m;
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
        if (notifier == null) {
            return;
        }
        long now = System.currentTimeMillis();
        synchronized (agentNotified) {
            Long last = agentNotified.get(c.getId());
            if (last != null && now - last.longValue() < AGENT_NOTIFY_MILLIS) {
                return;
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
