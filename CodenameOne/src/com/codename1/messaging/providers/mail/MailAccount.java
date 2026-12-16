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
package com.codename1.messaging.providers.mail;

import com.codename1.mail.Address;
import com.codename1.mail.FetchedMail;
import com.codename1.mail.MailServerSettings;
import com.codename1.mail.MimeMessage;
import com.codename1.mail.MimePart;
import com.codename1.mail.MimeWriter;
import com.codename1.mail.ReceivedMessage;
import com.codename1.mail.smtp.SmtpConnection;
import com.codename1.mail.store.ImapStore;
import com.codename1.mail.store.MailFolder;
import com.codename1.mail.store.MessageSummary;
import com.codename1.messaging.Attachment;
import com.codename1.messaging.Capability;
import com.codename1.messaging.Conversation;
import com.codename1.messaging.ConversationKind;
import com.codename1.messaging.ConversationMessage;
import com.codename1.messaging.DeliveryStatus;
import com.codename1.messaging.Direction;
import com.codename1.messaging.Draft;
import com.codename1.messaging.Folder;
import com.codename1.messaging.FolderRole;
import com.codename1.messaging.MessagePage;
import com.codename1.messaging.MessagingAccount;
import com.codename1.messaging.Participant;

import com.codename1.ui.Display;
import com.codename1.util.AsyncResource;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Timer;

/// An email account: an IMAP mailbox to read and an SMTP server to send
/// through. Folders are the mailbox's folders, with the inbox, sent mail,
/// drafts, trash, junk and archive recognised. Messages are grouped into
/// conversations by their `References` and `In-Reply-To` headers, newest
/// thread first.
///
/// [#listConversations(Folder)] reads the newest messages' headers only;
/// opening a conversation fetches its messages whole. Sent mail is filed in
/// the Sent folder when the server has one. Marking read sets `\Seen`;
/// deleting moves a message to the trash.
///
/// ```java
/// MailAccount gmail(String user, String token) {
///     return new MailAccount("Gmail",
///             new MailServerSettings("imap.gmail.com", new SocketConnector())
///                     .setAccessToken(user, token),
///             new MailServerSettings("smtp.gmail.com", new SocketConnector())
///                     .setAccessToken(user, token),
///             user, null);
/// }
/// ```
///
/// Raw sockets are not available on JavaScript, so neither is this account.
public class MailAccount extends MessagingAccount {
    private final MailServerSettings imap;
    private final MailServerSettings smtp;
    private final String address;
    private final String displayName;
    private final Random random = new Random();
    private int pageSize = 50;
    private ImapStore store;
    /// Folder names by role, from the last folder listing.
    private final Map<FolderRole, String> roles = new HashMap<FolderRole, String>();
    /// The uids of each conversation listed, oldest first.
    private final Map<String, List<String>> threads = new HashMap<String, List<String>>();
    /// The uid behind each message id handed out; ids are Message-IDs, which
    /// is what a reply names.
    private final Map<String, String> uids = new HashMap<String, String>();
    /// The thread key of each Message-ID seen in the inbox, so new mail joins
    /// the thread it answers.
    private final Map<String, String> inboxKeys = new HashMap<String, String>();
    /// The inbox conversations handed out, by id, so new mail updates the
    /// same objects a list is showing.
    private final Map<String, Conversation> inbox = new HashMap<String, Conversation>();
    /// The highest inbox uid seen, or -1 before the first listing or check;
    /// new mail is what lies above it.
    private long inboxUid = -1;
    private int pollMillis = 120000;
    private Timer poll;

    /// Creates the account; nothing connects until [#connect()].
    ///
    /// #### Parameters
    ///
    /// - `name`: the account's name, also the store's key
    ///
    /// - `imap`: the incoming server
    ///
    /// - `smtp`: the outgoing server
    ///
    /// - `address`: the user's email address, the From of what is sent
    ///
    /// - `displayName`: the name shown with it, or null
    public MailAccount(String name, MailServerSettings imap, MailServerSettings smtp,
            String address, String displayName) {
        super(name, Capability.FOLDERS, Capability.THREADS, Capability.ATTACHMENTS,
                Capability.HISTORY, Capability.DELETE);
        if (!Address.isValid(address)) {
            throw new IllegalArgumentException("Not an email address: " + address);
        }
        this.imap = imap;
        this.smtp = smtp;
        this.address = address;
        this.displayName = displayName;
    }

    /// How many of the newest messages a folder listing reads. 50 by default.
    ///
    /// #### Parameters
    ///
    /// - `messages`: the count, 1 or more
    public void setPageSize(int messages) {
        if (messages < 1) {
            throw new IllegalArgumentException("The page size must be 1 or more");
        }
        pageSize = messages;
    }

    /// How often the inbox is checked for new mail while connected, which
    /// arrives as message-received events. Two minutes by default; 0 turns
    /// checking off. Takes effect at the next connect.
    ///
    /// #### Parameters
    ///
    /// - `millis`: the interval in milliseconds, or 0
    public synchronized void setPollInterval(int millis) {
        if (millis < 0) {
            throw new IllegalArgumentException("The interval cannot be negative");
        }
        pollMillis = millis;
    }

    @Override
    protected void doConnect() throws Exception {
        setSelf(new Participant(address, displayName == null ? address : displayName));
        store = ImapStore.open(imap);
        synchronized (this) {
            if (pollMillis > 0 && poll == null) {
                poll = Display.getInstance().setInterval(pollMillis, new PollTick(this));
            }
        }
    }

    /// Hands each tick to the worker thread, where IMAP may block.
    private static final class PollTick implements Runnable {
        private final MailAccount account;

        PollTick(MailAccount account) {
            this.account = account;
        }

        @Override
        public void run() {
            account.checkNow();
        }
    }

    /// Checks the inbox for new mail now, rather than at the next interval.
    /// New messages arrive as message-received events.
    ///
    /// #### Returns
    ///
    /// completes with the number of new messages
    public AsyncResource<Integer> checkNow() {
        return run(new Task<Integer>() {
            @Override
            public Integer run() throws Exception {
                return pollInbox();
            }
        });
    }

    /// Fetches the inbox headers above the last uid seen and reports each as
    /// received, in the thread it belongs to. Runs on the worker thread.
    int pollInbox() throws IOException {
        if (store == null) {
            return 0;
        }
        long uidNext = store.openFolder(null).getUidNext();
        if (inboxUid < 0) {
            // Neither a listing nor a check has run: what is there now is
            // where new mail starts, not news. A server that reports no
            // UIDNEXT leaves the inbox's whole content as the baseline.
            if (uidNext > 0) {
                inboxUid = uidNext - 1;
                return 0;
            }
            for (MessageSummary m : store.listMessagesAfter(0)) {
                inboxUid = Math.max(inboxUid, Long.parseLong(m.getUid()));
            }
            inboxUid = Math.max(inboxUid, 0);
            return 0;
        }
        List<MessageSummary> fresh = store.listMessagesAfter(inboxUid);
        int count = 0;
        for (MessageSummary m : fresh) {
            long uid = Long.parseLong(m.getUid());
            if (uid <= inboxUid) {
                continue;
            }
            inboxUid = uid;
            ReceivedMessage h = m.getHeaders();
            String key = threadKey(h, inboxKeys, m.getUid());
            if (h.getMessageId() != null) {
                inboxKeys.put(h.getMessageId(), key);
            }
            String id = "INBOX\n" + key;
            Conversation c = inbox.get(id);
            if (c == null) {
                c = new Conversation(id, ConversationKind.MAIL_THREAD, baseSubject(h.getSubject()));
                inbox.put(id, c);
                threads.put(id, new ArrayList<String>());
            }
            List<String> t = threads.get(id);
            if (t == null) {
                t = new ArrayList<String>();
                threads.put(id, t);
            }
            t.add(m.getUid());
            Participant from = participant(h.getFrom());
            if (from != null && c.findParticipant(from.getId()) == null) {
                c.addParticipant(from);
            }
            if (!m.isSeen()) {
                c.setUnreadCount(c.getUnreadCount() + 1);
            }
            ConversationMessage msg = summary(id, m);
            c.setLastMessage(msg);
            fireMessageReceived(c, msg);
            count++;
        }
        return count;
    }

    @Override
    protected void doDisconnect() throws Exception {
        synchronized (this) {
            if (poll != null) {
                poll.cancel();
                poll = null;
            }
        }
        if (store != null) {
            store.close();
            store = null;
        }
    }

    private ImapStore store() throws IOException {
        if (store == null) {
            throw new IOException("The mail account is not connected");
        }
        return store;
    }

    @Override
    protected List<Folder> doListFolders() throws Exception {
        List<Folder> out = new ArrayList<Folder>();
        roles.clear();
        for (MailFolder f : store().listFolders()) {
            if (!f.isSelectable()) {
                continue;
            }
            FolderRole role = role(f.getSpecialUse());
            if (role != null && !roles.containsKey(role)) {
                roles.put(role, f.getName());
            }
            String name = f.getName();
            String d = f.getDelimiter();
            int cut = d == null || d.length() == 0 ? -1 : name.lastIndexOf(d);
            out.add(new Folder(name, cut < 0 ? name : name.substring(cut + d.length()), role));
        }
        return out;
    }

    static FolderRole role(String specialUse) {
        if (specialUse == null) {
            return null;
        }
        if ("\\Inbox".equalsIgnoreCase(specialUse)) {
            return FolderRole.INBOX;
        }
        if ("\\Sent".equalsIgnoreCase(specialUse)) {
            return FolderRole.SENT;
        }
        if ("\\Drafts".equalsIgnoreCase(specialUse)) {
            return FolderRole.DRAFTS;
        }
        if ("\\Trash".equalsIgnoreCase(specialUse)) {
            return FolderRole.TRASH;
        }
        if ("\\Junk".equalsIgnoreCase(specialUse)) {
            return FolderRole.SPAM;
        }
        if ("\\Archive".equalsIgnoreCase(specialUse) || "\\All".equalsIgnoreCase(specialUse)) {
            return FolderRole.ARCHIVE;
        }
        return null;
    }

    @Override
    protected List<Conversation> doListConversations(Folder folder) throws Exception {
        String name = folder == null ? null : folder.getId();
        ImapStore s = store();
        long uidNext = s.openFolder(name).getUidNext();
        List<MessageSummary> page = s.listMessages(0, pageSize);
        // Oldest first, so a thread's root is seen before its replies.
        List<MessageSummary> oldest = new ArrayList<MessageSummary>(page);
        java.util.Collections.reverse(oldest);
        String prefix = (name == null ? "INBOX" : name) + "\n";
        Map<String, Conversation> byKey = new HashMap<String, Conversation>();
        boolean isInbox = name == null || "INBOX".equalsIgnoreCase(name);
        if (isInbox && uidNext > 0) {
            // Everything below UIDNEXT is in this listing or older than it.
            inboxUid = Math.max(inboxUid, uidNext - 1);
        }
        Map<String, String> keyOfMessageId = isInbox ? inboxKeys : new HashMap<String, String>();
        List<Conversation> out = new ArrayList<Conversation>();
        for (MessageSummary m : oldest) {
            ReceivedMessage h = m.getHeaders();
            String key = threadKey(h, keyOfMessageId, m.getUid());
            if (h.getMessageId() != null) {
                keyOfMessageId.put(h.getMessageId(), key);
            }
            String id = prefix + key;
            Conversation c = byKey.get(key);
            if (c == null) {
                c = new Conversation(id, ConversationKind.MAIL_THREAD, baseSubject(h.getSubject()));
                c.setFolderId(name);
                byKey.put(key, c);
                out.add(c);
                threads.put(id, new ArrayList<String>());
            }
            threads.get(id).add(m.getUid());
            if (isInbox) {
                inbox.put(id, c);
                long uid = Long.parseLong(m.getUid());
                if (uid > inboxUid) {
                    inboxUid = uid;
                }
            }
            Participant from = participant(h.getFrom());
            if (from != null && c.findParticipant(from.getId()) == null) {
                c.addParticipant(from);
            }
            if (!m.isSeen()) {
                c.setUnreadCount(c.getUnreadCount() + 1);
            }
            c.setLastMessage(summary(id, m));
        }
        java.util.Collections.reverse(out);
        return out;
    }

    /// The thread a message belongs to: the first of its References (the
    /// root), else what it replies to, mapped through messages already seen
    /// so a reply that names only its parent joins the parent's thread; else
    /// its own Message-ID, or its uid when it has none.
    static String threadKey(ReceivedMessage h, Map<String, String> known, String uid) {
        String refs = h.header("References");
        String root = null;
        if (refs != null) {
            int lt = refs.indexOf('<');
            int gt = lt < 0 ? -1 : refs.indexOf('>', lt);
            if (gt > lt) {
                root = refs.substring(lt, gt + 1);
            }
        }
        if (root == null) {
            String parent = h.header("In-Reply-To");
            if (parent != null) {
                parent = parent.trim();
                String k = known.get(parent);
                root = k != null ? k : parent;
            }
        }
        if (root != null) {
            String k = known.get(root);
            return k != null ? k : root;
        }
        String own = h.getMessageId();
        return own != null ? own : "uid:" + uid;
    }

    /// The subject without its run of Re:, Fwd: and Fw: prefixes.
    static String baseSubject(String subject) {
        String s = subject == null ? "" : subject.trim();
        boolean changed = true;
        while (changed) {
            changed = false;
            String[] prefixes = {"re:", "fwd:", "fw:"};
            for (String p : prefixes) {
                if (s.regionMatches(true, 0, p, 0, p.length())) {
                    s = s.substring(p.length()).trim();
                    changed = true;
                }
            }
        }
        return s;
    }

    private ConversationMessage summary(String conversationId, MessageSummary m) {
        ReceivedMessage h = m.getHeaders();
        Participant from = participant(h.getFrom());
        boolean mine = from != null && address.equalsIgnoreCase(from.getId());
        ConversationMessage out = new ConversationMessage(id(h, m.getUid()), conversationId,
                mine ? getSelf() : from, mine ? Direction.OUTGOING : Direction.INCOMING, "");
        out.setSubject(h.getSubject());
        out.setUnread(!m.isSeen());
        out.setFlagged(m.hasFlag("\\Flagged"));
        return out;
    }

    /// A participant from a From/To header value, or null.
    static Participant participant(String header) {
        if (header == null || header.trim().length() == 0) {
            return null;
        }
        try {
            Address a = Address.parse(header);
            return new Participant(a.getSpec(), a.getName());
        } catch (IllegalArgumentException err) {
            return new Participant(header.trim(), null);
        }
    }

    private static void addAll(ConversationMessage m, String header, boolean to) {
        if (header == null) {
            return;
        }
        List<Address> list;
        try {
            list = Address.parseList(header);
        } catch (IllegalArgumentException err) {
            return;
        }
        for (Address a : list) {
            Participant p = new Participant(a.getSpec(), a.getName());
            if (to) {
                m.addTo(p);
            } else {
                m.addCc(p);
            }
        }
    }

    @Override
    protected MessagePage doLoadMessages(Conversation conversation, String olderCursor, int limit)
            throws Exception {
        List<String> uids = threads.get(conversation.getId());
        List<ConversationMessage> out = new ArrayList<ConversationMessage>();
        if (uids == null) {
            return new MessagePage(out, null);
        }
        ImapStore s = store();
        s.openFolder(conversation.getFolderId());
        for (String uid : uids) {
            FetchedMail f = s.fetchMessage(uid);
            if (f == null || f.getMessage() == null) {
                continue;
            }
            out.add(message(conversation.getId(), uid, f.getMessage()));
        }
        return new MessagePage(out, null);
    }

    /// A message's id: its Message-ID, else its uid; remembers the uid.
    private String id(ReceivedMessage h, String uid) {
        String id = h.getMessageId() != null ? h.getMessageId().trim() : "uid:" + uid;
        uids.put(id, uid);
        return id;
    }

    private String uid(ConversationMessage m) {
        String uid = uids.get(m.getId());
        return uid != null ? uid : m.getId();
    }

    private ConversationMessage message(String conversationId, String uid, ReceivedMessage r) {
        Participant from = participant(r.getFrom());
        boolean mine = from != null && address.equalsIgnoreCase(from.getId());
        ConversationMessage m = new ConversationMessage(id(r, uid), conversationId, mine ? getSelf() : from,
                mine ? Direction.OUTGOING : Direction.INCOMING, r.getText());
        m.setSubject(r.getSubject());
        m.setHtml(r.getHtml());
        String parent = r.header("In-Reply-To");
        m.setReplyToId(parent == null ? null : parent.trim());
        // A reply's References are these plus this message's own id.
        m.setThreadId(r.header("References"));
        addAll(m, r.getTo(), true);
        addAll(m, r.getCc(), false);
        for (ReceivedMessage.Attachment a : r.getAttachments()) {
            Attachment att = new Attachment(a.getFilename(), a.getContentType(), a.getData());
            att.setContentId(a.getContentId());
            m.addAttachment(att);
        }
        return m;
    }

    @Override
    protected void doMarkRead(Conversation conversation, ConversationMessage upTo)
            throws Exception {
        List<String> uids = threads.get(conversation.getId());
        if (uids == null) {
            return;
        }
        ImapStore s = store();
        s.openFolder(conversation.getFolderId());
        for (String uid : uids) {
            s.setFlags(uid, true, new String[] {"\\Seen"});
            if (upTo != null && uid.equals(uid(upTo))) {
                break;
            }
        }
        conversation.setUnreadCount(0);
    }

    @Override
    protected void doDelete(ConversationMessage message) throws Exception {
        ImapStore s = store();
        // Conversation ids are "folder\nthread"; the message lives in that folder.
        String conv = message.getConversationId();
        int nl = conv == null ? -1 : conv.indexOf('\n');
        s.openFolder(nl < 0 ? null : conv.substring(0, nl));
        String trash = roles.get(FolderRole.TRASH);
        if (trash != null) {
            s.move(uid(message), trash);
        } else {
            s.delete(uid(message));
        }
    }

    @Override
    protected ConversationMessage doSend(Conversation conversation, Draft draft) throws Exception {
        String domain = address.substring(address.indexOf('@') + 1);
        String local = draft.getClientId() != null ? draft.getClientId()
                : Long.toString(System.currentTimeMillis(), 36) + "."
                        + Long.toString(random.nextLong() & Long.MAX_VALUE, 36);
        String messageId = local + "@" + domain;
        long now = System.currentTimeMillis();
        List<String> recipients = new ArrayList<String>();
        Address[] to = addresses(draft.getTo(), recipients);
        Address[] cc = addresses(draft.getCc(), recipients);
        addresses(draft.getBcc(), recipients);
        if (recipients.isEmpty()) {
            throw new IllegalArgumentException("A mail needs at least one recipient");
        }
        List<String> headers = new ArrayList<String>();
        if (draft.getReplyToId() != null) {
            headers.add("In-Reply-To");
            headers.add(draft.getReplyToId());
            headers.add("References");
            headers.add(draft.getThreadId() != null ? draft.getThreadId() + " "
                    + draft.getReplyToId() : draft.getReplyToId());
        }
        List<MimePart> parts = new ArrayList<MimePart>();
        List<MimePart> inline = new ArrayList<MimePart>();
        for (Attachment a : draft.getAttachments()) {
            byte[] data = a.getData();
            if (data == null) {
                throw new IllegalArgumentException("Attachment " + a.getName()
                        + " has no data; mail carries attachments inline");
            }
            MimePart p = new MimePart(a.getName(), a.getMimeType(), data, a.getContentId());
            (a.getContentId() != null ? inline : parts).add(p);
        }
        Address from = Address.parse(displayName == null ? address
                : "\"" + displayName.replace("\"", "") + "\" <" + address + ">");
        MimeMessage mime = new MimeMessage(from, null, to, cc, draft.getSubject(),
                draft.getText(), draft.getHtml(), parts.toArray(new MimePart[parts.size()]),
                inline.toArray(new MimePart[inline.size()]),
                headers.toArray(new String[headers.size()]));
        byte[] bytes = MimeWriter.write(mime, messageId,
                "=_" + Long.toString(random.nextLong() & Long.MAX_VALUE, 36), now);
        SmtpConnection c = SmtpConnection.open(smtp, domain);
        try {
            c.send(address, recipients.toArray(new String[recipients.size()]), bytes);
        } finally {
            c.close();
        }
        String sent = roles.get(FolderRole.SENT);
        if (sent != null && store != null) {
            try {
                store.append(sent, new String[] {"\\Seen"}, bytes);
            } catch (IOException err) {
                // The mail went out; failing to file a copy must not report it unsent.
                com.codename1.io.Log.e(err);
            }
        }
        ConversationMessage m = new ConversationMessage("<" + messageId + ">",
                conversation == null ? "" : conversation.getId(), getSelf(), Direction.OUTGOING,
                draft.getText());
        m.setClientId(draft.getClientId());
        m.setSubject(draft.getSubject());
        m.setHtml(draft.getHtml());
        m.setTimestamp(now);
        m.setStatus(DeliveryStatus.SENT);
        return m;
    }

    private static Address[] addresses(List<Participant> list, List<String> recipients) {
        Address[] out = new Address[list.size()];
        for (int i = 0; i < out.length; i++) {
            Participant p = list.get(i);
            String n = p.getDisplayName();
            String spec = p.getId();
            out[i] = Address.parse(n == null || n.equals(spec) ? spec
                    : "\"" + n.replace("\"", "") + "\" <" + spec + ">");
            recipients.add(out[i].getSpec());
        }
        return out;
    }
}
