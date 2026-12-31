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
package com.codename1.messaging;

import com.codename1.impl.orm.Attribute;
import com.codename1.impl.orm.SessionImpl;
import com.codename1.impl.orm.SqlAccess;
import com.codename1.io.Log;
import com.codename1.io.outbox.Outbox;
import com.codename1.io.outbox.OutboxMessage;
import com.codename1.orm.session.PersistenceException;
import com.codename1.orm.session.Session;
import com.codename1.util.AsyncResource;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/// A local copy of an account's messages, and the queue of what it has yet to
/// send. A client shows history from here at once, and with no network.
///
/// [#save(ConversationMessage)] records what the service reports;
/// [#load(String, String, int)] pages a conversation back from the newest;
/// [#search(String, int)] finds text. [#queue(Conversation, Participant, Draft)]
/// stores a message as pending and puts it in an [Outbox], and
/// [#flush(MessagingAccount)] sends the queue, in order, when the link is up.
///
/// A queued message has a client id ([ConversationMessage#getClientId()]),
/// which providers send with it. When the service's copy comes back, saving it
/// replaces the pending row rather than adding a second one.
///
/// Attachments are queued with their bytes and are not cached for history: a
/// stored message lists none, and a client fetches them from the account.
/// A queued draft over 8 MB is refused.
///
/// ```java
/// void sendOffline(Session session, MessagingAccount account, Conversation chat, Participant me) {
///     MessageStore store = MessageStore.open(session, account.getName());
///     store.queue(chat, me, new Draft("On my way"));
///     new Thread(() -> store.flush(account)).start();
/// }
/// ```
public final class MessageStore {
    private static final String TABLE = "cn1_messages";
    private static final int MAX_PAYLOAD = 8 * 1024 * 1024;
    private static final int FORMAT = 1;
    private static final String COLUMNS = "key_id, remote_id, client_id, conversation, sender_id, "
            + "sender_name, sender_self, direction, body, html, subject, ts, status, reply_to, "
            + "thread, unread, flagged";
    private static final int[] ROW_KINDS = {Attribute.BIGINT, Attribute.TEXT, Attribute.TEXT,
        Attribute.TEXT, Attribute.TEXT, Attribute.TEXT, Attribute.INTEGER, Attribute.INTEGER,
        Attribute.TEXT, Attribute.TEXT, Attribute.TEXT, Attribute.BIGINT, Attribute.INTEGER,
        Attribute.TEXT, Attribute.TEXT, Attribute.INTEGER, Attribute.INTEGER};
    private static final int[] KEY_KINDS = {Attribute.BIGINT};

    private final SqlAccess sql;
    private final String account;
    private final String table;
    private final Outbox outbox;
    private final Random random = new Random();

    private MessageStore(Session session, SqlAccess sql, String account) {
        this.sql = sql;
        this.account = account;
        this.table = sql.quote(TABLE);
        this.outbox = Outbox.open(session, "messaging:" + account);
    }

    /// Opens the store of `account`, creating its table on first use. Stores of
    /// different accounts share the table and never see each other's rows.
    ///
    /// #### Parameters
    ///
    /// - `session`: a session from `EntityManager.openSession()`
    ///
    /// - `account`: the account's name, [MessagingAccount#getName()]
    ///
    /// #### Returns
    ///
    /// the store
    ///
    /// #### Throws
    ///
    /// - `PersistenceException`: if the table cannot be created
    public static MessageStore open(Session session, String account) {
        if (!(session instanceof SessionImpl)) {
            throw new IllegalArgumentException(
                    "A message store needs a session from EntityManager.openSession()");
        }
        if (account == null || account.length() == 0) {
            throw new IllegalArgumentException("A message store needs an account name");
        }
        MessageStore s = new MessageStore(session, ((SessionImpl) session).sqlAccess(), account);
        s.createTable();
        return s;
    }

    private String q(String column) {
        return sql.quote(column);
    }

    private String columns() {
        StringBuilder sb = new StringBuilder();
        String[] names = split(COLUMNS);
        for (int i = 0; i < names.length; i++) {
            if (i > 0) {
                sb.append(", ");
            }
            sb.append(q(names[i]));
        }
        return sb.toString();
    }

    private static String[] split(String list) {
        List<String> out = new ArrayList<String>();
        int start = 0;
        for (int i = 0; i <= list.length(); i++) {
            if (i == list.length() || list.charAt(i) == ',') {
                out.add(list.substring(start, i).trim());
                start = i + 1;
            }
        }
        return out.toArray(new String[out.size()]);
    }

    private void createTable() {
        try {
            if (!sql.describe(TABLE).isEmpty()) {
                return;
            }
            String text = sql.columnType(Attribute.TEXT);
            String integer = sql.columnType(Attribute.INTEGER);
            String bigint = sql.columnType(Attribute.BIGINT);
            sql.execute("CREATE TABLE " + table + " ("
                    + q("key_id") + " " + sql.generatedKeyColumn(Attribute.BIGINT, q("key_id")) + ", "
                    + q("account") + " " + text + " NOT NULL, "
                    + q("remote_id") + " " + text + ", "
                    + q("client_id") + " " + text + ", "
                    + q("conversation") + " " + text + " NOT NULL, "
                    + q("sender_id") + " " + text + ", "
                    + q("sender_name") + " " + text + ", "
                    + q("sender_self") + " " + integer + " NOT NULL, "
                    + q("direction") + " " + integer + " NOT NULL, "
                    + q("body") + " " + text + ", "
                    + q("html") + " " + text + ", "
                    + q("subject") + " " + text + ", "
                    + q("ts") + " " + bigint + " NOT NULL, "
                    + q("status") + " " + integer + " NOT NULL, "
                    + q("reply_to") + " " + text + ", "
                    + q("thread") + " " + text + ", "
                    + q("unread") + " " + integer + " NOT NULL, "
                    + q("flagged") + " " + integer + " NOT NULL)", new Object[0]);
        } catch (IOException e) {
            try {
                if (!sql.describe(TABLE).isEmpty()) {
                    return;
                }
            } catch (IOException ignored) {
                // Reported below with the first error.
            }
            throw new PersistenceException("Cannot create the message table: " + e.getMessage(), e);
        }
    }

    /// Records a message the service reported, or updates the row already
    /// holding it: the one with its id, or else the pending one with its
    /// client id.
    ///
    /// #### Parameters
    ///
    /// - `m`: the message; one with neither id nor client id is not stored
    public void save(ConversationMessage m) {
        try {
            if (m.getId() == null && m.getClientId() == null) {
                return;
            }
            Long byRemote = find("remote_id", m.getId());
            Long byClient = find("client_id", m.getClientId());
            Long key = byClient != null ? byClient : byRemote;
            if (byClient != null && byRemote != null && !byClient.equals(byRemote)) {
                // The service echoed the message before its send returned, so
                // the echo got a row of its own. The queued row is the message;
                // the echo's row goes, or history shows it twice.
                sql.execute("DELETE FROM " + table + " WHERE " + q("key_id") + " = ?",
                        new Object[] {byRemote});
            }
            Object[] values = values(m);
            if (key == null) {
                Object[] p = new Object[values.length + 1];
                p[0] = account;
                System.arraycopy(values, 0, p, 1, values.length);
                sql.insert("INSERT INTO " + table + " (" + q("account") + ", "
                        + columns().substring(columns().indexOf(',') + 2) + ") VALUES ("
                        + placeholders(p.length) + ")", p, q("key_id"));
            } else {
                String[] names = split(COLUMNS);
                StringBuilder set = new StringBuilder();
                for (int i = 1; i < names.length; i++) {
                    if (i > 1) {
                        set.append(", ");
                    }
                    set.append(q(names[i])).append(" = ?");
                }
                Object[] p = new Object[values.length + 1];
                System.arraycopy(values, 0, p, 0, values.length);
                p[values.length] = key;
                sql.execute("UPDATE " + table + " SET " + set + " WHERE " + q("key_id") + " = ?", p);
            }
        } catch (IOException e) {
            throw new PersistenceException("Cannot store a message: " + e.getMessage(), e);
        }
    }

    private static String placeholders(int n) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < n; i++) {
            sb.append(i == 0 ? "?" : ", ?");
        }
        return sb.toString();
    }

    private Long find(String column, String value) throws IOException {
        if (value == null) {
            return null;
        }
        List<Object[]> rows = sql.query("SELECT " + q("key_id") + " FROM " + table + " WHERE "
                + q("account") + " = ? AND " + q(column) + " = ?",
                new Object[] {account, value}, KEY_KINDS);
        return rows.isEmpty() ? null : (Long) rows.get(0)[0];
    }

    /// The values of every column after key_id, in COLUMNS order.
    private static Object[] values(ConversationMessage m) {
        Participant s = m.getSender();
        return new Object[] {m.getId(), m.getClientId(),
            m.getConversationId() == null ? "" : m.getConversationId(),
            s == null ? null : s.getId(), s == null ? null : s.getDisplayName(),
            Integer.valueOf(s != null && s.isSelf() ? 1 : 0),
            Integer.valueOf(m.getDirection().ordinal()), m.getText(), m.getHtml(), m.getSubject(),
            Long.valueOf(m.getTimestamp()), Integer.valueOf(m.getStatus().ordinal()),
            m.getReplyToId(), m.getThreadId(), Integer.valueOf(m.isUnread() ? 1 : 0),
            Integer.valueOf(m.isFlagged() ? 1 : 0)};
    }

    private static ConversationMessage message(Object[] r) {
        Participant sender = null;
        if (r[4] != null) {
            sender = new Participant((String) r[4], (String) r[5]);
            sender.setSelf(intValue(r[6]) == 1);
        }
        ConversationMessage m = new ConversationMessage((String) r[1], (String) r[3], sender,
                Direction.values()[intValue(r[7])], (String) r[8]);
        m.setClientId((String) r[2]);
        m.setHtml((String) r[9]);
        m.setSubject((String) r[10]);
        m.setTimestamp(((Long) r[11]).longValue());
        m.setStatus(DeliveryStatus.values()[intValue(r[12])]);
        m.setReplyToId((String) r[13]);
        m.setThreadId((String) r[14]);
        m.setUnread(intValue(r[15]) == 1);
        m.setFlagged(intValue(r[16]) == 1);
        return m;
    }

    private static int intValue(Object o) {
        return o instanceof Number ? ((Number) o).intValue() : 0;
    }

    /// A page of a conversation, oldest first, ending just before `cursor`.
    ///
    /// #### Parameters
    ///
    /// - `conversationId`: the conversation
    ///
    /// - `cursor`: [MessagePage#getOlderCursor()] of the page after it, or null
    ///   for the newest page
    ///
    /// - `limit`: the most messages to return
    ///
    /// #### Returns
    ///
    /// the page; its cursor is null when nothing older is stored
    public MessagePage load(String conversationId, String cursor, int limit) {
        try {
            List<Object> params = new ArrayList<Object>();
            params.add(account);
            params.add(conversationId);
            String where = q("account") + " = ? AND " + q("conversation") + " = ?";
            if (cursor != null) {
                int colon = cursor.indexOf(':');
                Long ts;
                Long key;
                try {
                    ts = Long.valueOf(Long.parseLong(cursor.substring(0, colon)));
                    key = Long.valueOf(Long.parseLong(cursor.substring(colon + 1)));
                } catch (RuntimeException bad) { // NOPMD PreserveStackTrace - a parse error says nothing the message does not
                    throw new IllegalArgumentException("Not a cursor this store returned: " + cursor); // NOPMD PreserveStackTrace - see above
                }
                // (ts, key) < cursor: a key tiebreak, so equal times page exactly.
                where += " AND (" + q("ts") + " < ? OR (" + q("ts") + " = ? AND " + q("key_id")
                        + " < ?))";
                params.add(ts);
                params.add(ts);
                params.add(key);
            }
            List<Object[]> rows = sql.query("SELECT " + columns() + " FROM " + table + " WHERE "
                    + where + " ORDER BY " + q("ts") + " DESC, " + q("key_id") + " DESC"
                    + sql.limit(limit + 1, 0), params.toArray(), ROW_KINDS);
            boolean older = rows.size() > limit;
            int n = Math.min(limit, rows.size());
            List<ConversationMessage> out = new ArrayList<ConversationMessage>(n);
            for (int i = n - 1; i >= 0; i--) {
                out.add(message(rows.get(i)));
            }
            String next = null;
            if (older && n > 0) {
                Object[] oldest = rows.get(n - 1);
                next = oldest[11] + ":" + oldest[0];
            }
            return new MessagePage(out, next);
        } catch (IOException e) {
            throw new PersistenceException("Cannot read messages: " + e.getMessage(), e);
        }
    }

    /// Messages whose text or subject contains `text`, newest first.
    ///
    /// #### Parameters
    ///
    /// - `text`: what to find; the device's SQLite compares case-sensitively
    ///
    /// - `limit`: the most messages to return
    ///
    /// #### Returns
    ///
    /// the messages
    public List<ConversationMessage> search(String text, int limit) {
        if (text == null) {
            throw new IllegalArgumentException("text is required");
        }
        try {
            // A LIKE pattern with ! escaping, which the dialect rewrites to what
            // it runs (GLOB on the device's SQLite).
            String pattern = sql.likePattern("%" + text.replace("!", "!!").replace("%", "!%")
                    .replace("_", "!_") + "%", "!");
            String like = sql.likeOperator(true);
            List<Object[]> rows = sql.query("SELECT " + columns() + " FROM " + table + " WHERE "
                    + q("account") + " = ? AND (" + q("body") + like + " OR " + q("subject") + like
                    + ") ORDER BY " + q("ts") + " DESC, " + q("key_id") + " DESC"
                    + sql.limit(limit, 0), new Object[] {account, pattern, pattern}, ROW_KINDS);
            List<ConversationMessage> out = new ArrayList<ConversationMessage>(rows.size());
            for (Object[] r : rows) {
                out.add(message(r));
            }
            return out;
        } catch (IOException e) {
            throw new PersistenceException("Cannot search messages: " + e.getMessage(), e);
        }
    }

    /// Stores `draft` as a pending message from `self` and queues it.
    ///
    /// #### Parameters
    ///
    /// - `conversation`: where it goes; null for mail that starts a thread
    ///
    /// - `self`: the account's own participant, shown as the sender
    ///
    /// - `draft`: what to send; it is given a client id when it has none
    ///
    /// #### Returns
    ///
    /// the pending message, to show at once
    ///
    /// #### Throws
    ///
    /// - `IllegalArgumentException`: if the draft is over 8 MB with its attachments
    public ConversationMessage queue(Conversation conversation, Participant self, Draft draft) {
        if (draft.getClientId() == null) {
            draft.setClientId(Long.toString(System.currentTimeMillis(), 36) + "-"
                    + Long.toString(random.nextLong() & Long.MAX_VALUE, 36));
        }
        byte[] payload = encode(conversation, draft);
        if (payload.length > MAX_PAYLOAD) {
            throw new IllegalArgumentException("A queued message is limited to 8 MB with its "
                    + "attachments");
        }
        String conversationId = conversation == null ? "" : conversation.getId();
        ConversationMessage m = new ConversationMessage(null, conversationId, self,
                Direction.OUTGOING, draft.getText());
        m.setClientId(draft.getClientId());
        m.setHtml(draft.getHtml());
        m.setSubject(draft.getSubject());
        m.setReplyToId(draft.getReplyToId());
        m.setThreadId(draft.getThreadId());
        m.setTimestamp(System.currentTimeMillis());
        m.setStatus(DeliveryStatus.PENDING);
        save(m);
        outbox.enqueue(conversationId, payload);
        return m;
    }

    /// How many queued messages are waiting.
    ///
    /// #### Returns
    ///
    /// the count
    public int pendingCount() {
        return outbox.size();
    }

    /// Sends the queue through `account`, oldest first, until it is empty or a
    /// send has to wait. A sent message's row takes the service's id and
    /// status. A send the service refuses for good (an
    /// `UnsupportedOperationException`, `IllegalArgumentException` or other
    /// runtime error) leaves the queue and marks its row
    /// [DeliveryStatus#FAILED]. An `IOException` is retried with backoff.
    ///
    /// It blocks on the network: call it off the EDT and off the account's
    /// own worker thread (so not from a provider's `do` methods), when the
    /// account connects and whenever a client wants to retry.
    ///
    /// #### Parameters
    ///
    /// - `account`: the connected account
    ///
    /// #### Returns
    ///
    /// how many messages were sent
    public int flush(final MessagingAccount account) {
        return outbox.flush(new Outbox.Transport() {
            @Override
            public int deliver(OutboxMessage message) throws IOException {
                return deliverQueued(account, message.getPayload());
            }
        });
    }

    int deliverQueued(MessagingAccount account, byte[] payload) throws IOException {
        if (account.isWorkerThread()) {
            // send() queues on this very thread and get() would wait for it forever.
            throw new IllegalStateException("flush blocks on the account's worker thread; "
                    + "call it from another thread");
        }
        Object[] decoded;
        try {
            decoded = decode(payload);
        } catch (IOException bad) {
            // A payload that cannot be read never will be: retrying it would
            // hold back everything queued after it.
            Log.e(bad);
            return Outbox.REJECTED;
        }
        Conversation conversation = (Conversation) decoded[0];
        Draft draft = (Draft) decoded[1];
        AsyncResource<ConversationMessage> r = account.send(conversation, draft);
        ConversationMessage sent;
        try {
            sent = r.get();
        } catch (AsyncResource.AsyncExecutionException e) {
            Throwable cause = e.getCause();
            if (cause instanceof IOException) {
                throw (IOException) cause;
            }
            markFailed(draft.getClientId());
            return Outbox.REJECTED;
        }
        if (sent != null) {
            sent.setClientId(draft.getClientId());
            if (sent.getStatus() == DeliveryStatus.PENDING) {
                sent.setStatus(DeliveryStatus.SENT);
            }
            save(sent);
        }
        return Outbox.DELIVERED;
    }

    private void markFailed(String clientId) throws IOException {
        sql.execute("UPDATE " + table + " SET " + q("status") + " = ? WHERE " + q("account")
                + " = ? AND " + q("client_id") + " = ?", new Object[] {
                    Integer.valueOf(DeliveryStatus.FAILED.ordinal()), account, clientId});
    }

    static byte[] encode(Conversation c, Draft d) {
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            DataOutputStream out = new DataOutputStream(bytes);
            out.writeInt(FORMAT);
            out.writeBoolean(c != null);
            if (c != null) {
                out.writeUTF(c.getId());
                out.writeInt(c.getKind().ordinal());
                writeString(out, c.getTitle());
            }
            writeString(out, d.getClientId());
            writeString(out, d.getText());
            writeString(out, d.getHtml());
            writeString(out, d.getSubject());
            writeString(out, d.getReplyToId());
            writeString(out, d.getThreadId());
            writeParticipants(out, d.getTo());
            writeParticipants(out, d.getCc());
            writeParticipants(out, d.getBcc());
            out.writeInt(d.getAttachments().size());
            for (Attachment a : d.getAttachments()) {
                writeString(out, a.getName());
                writeString(out, a.getMimeType());
                writeString(out, a.getContentId());
                byte[] data = a.getData();
                out.writeBoolean(data != null);
                if (data != null) {
                    out.writeInt(data.length);
                    out.write(data);
                } else {
                    out.writeLong(a.getSize());
                    out.writeUTF(a.getUrl());
                }
            }
            out.flush();
            return bytes.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException("Cannot encode a draft: " + e.getMessage(), e);
        }
    }

    static Object[] decode(byte[] payload) throws IOException {
        DataInputStream in = new DataInputStream(new ByteArrayInputStream(payload));
        int format = in.readInt();
        if (format != FORMAT) {
            throw new IOException("Queued message in an unknown format " + format);
        }
        Conversation c = null;
        if (in.readBoolean()) {
            String id = in.readUTF();
            ConversationKind kind = ConversationKind.values()[in.readInt()];
            c = new Conversation(id, kind, readString(in));
        }
        Draft d = new Draft();
        d.setClientId(readString(in));
        d.setText(readString(in));
        d.setHtml(readString(in));
        d.setSubject(readString(in));
        d.setReplyToId(readString(in));
        d.setThreadId(readString(in));
        for (Participant p : readParticipants(in)) {
            d.addTo(p);
        }
        for (Participant p : readParticipants(in)) {
            d.addCc(p);
        }
        for (Participant p : readParticipants(in)) {
            d.addBcc(p);
        }
        int n = in.readInt();
        for (int i = 0; i < n; i++) {
            String name = readString(in);
            String type = readString(in);
            String cid = readString(in);
            Attachment a;
            if (in.readBoolean()) {
                byte[] data = new byte[in.readInt()]; // NOPMD InputSizedArray - read from the storage of the app
                in.readFully(data);
                a = new Attachment(name, type, data);
            } else {
                long size = in.readLong();
                a = new Attachment(name, type, size, in.readUTF());
            }
            a.setContentId(cid);
            d.addAttachment(a);
        }
        return new Object[] {c, d};
    }

    /// A string as UTF-8 bytes with a length, so text past writeUTF's 64 KB fits.
    private static void writeString(DataOutputStream out, String s) throws IOException {
        if (s == null) {
            out.writeInt(-1);
            return;
        }
        byte[] b = s.getBytes("UTF-8");
        out.writeInt(b.length);
        out.write(b);
    }

    private static String readString(DataInputStream in) throws IOException {
        int n = in.readInt();
        if (n < 0) {
            return null;
        }
        byte[] b = new byte[n]; // NOPMD InputSizedArray - read from the storage of the app
        in.readFully(b);
        return new String(b, "UTF-8");
    }

    private static void writeParticipants(DataOutputStream out, List<Participant> list)
            throws IOException {
        out.writeInt(list.size());
        for (Participant p : list) {
            writeString(out, p.getId());
            writeString(out, p.getDisplayName());
        }
    }

    private static List<Participant> readParticipants(DataInputStream in) throws IOException {
        int n = in.readInt();
        List<Participant> out = new ArrayList<Participant>(n);
        for (int i = 0; i < n; i++) {
            out.add(new Participant(readString(in), readString(in)));
        }
        return out;
    }
}
