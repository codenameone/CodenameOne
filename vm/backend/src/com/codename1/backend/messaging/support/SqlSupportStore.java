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

import com.codename1.backend.DataSource;
import com.codename1.backend.Database;
import com.codename1.db.sql.Dialect;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/// A [SupportStore] in a SQL database: SQLite, PostgreSQL, MySQL, MariaDB,
/// SQL Server or Oracle, through the server's [DataSource].
///
/// It keeps two tables, `cn1_support_conversation` and `cn1_support_message`,
/// and creates them the first time it is used when they are missing.
///
/// ```java
/// SupportService desk = new SupportService(new SqlSupportStore(dataSource));
/// ```
///
/// A database the store cannot reach is reported as an
/// [IllegalStateException]: the desk has nothing sensible to answer without
/// its conversations, and the handler turns it into a server error.
public final class SqlSupportStore implements SupportStore {
    static final String CONVERSATIONS = "cn1_support_conversation";
    static final String MESSAGES = "cn1_support_message";
    static final String FILES = "cn1_support_file";
    static final String SETTINGS = "cn1_support_setting";
    private static final String CONVERSATION_COLUMNS = "id, visitor_id, channel, created_at,"
            + " visitor_name, email, status, human_mode, assigned_agent, updated_at, push_target,"
            + " unread, visitor_seen_at, last_preview, extras";
    private static final String MESSAGE_COLUMNS = "id, conversation_id, author, author_name, text,"
            + " created_at, guard_note, payload";

    private final DataSource db;
    private final AtomicBoolean ready = new AtomicBoolean();

    /// A store over a data source.
    public SqlSupportStore(DataSource dataSource) {
        if (dataSource == null) {
            throw new NullPointerException("dataSource");
        }
        this.db = dataSource;
    }

    /// Creates the tables when they are missing. Called on first use; call it
    /// at startup to find a schema problem before the first visitor does.
    ///
    /// Not synchronized: a monitor held across database I/O can wedge a host
    /// thread under virtual threads. Two first requests racing here both try
    /// to create a table; the loser's CREATE fails and is forgiven, since the
    /// table is there.
    public void createTables() {
        if (ready.get()) {
            return;
        }
        try {
            Dialect d = db.dialect();
            String text = d.columnType(Dialect.TEXT);
            String big = d.columnType(Dialect.BIGINT);
            String num = d.columnType(Dialect.INTEGER);
            create(CONVERSATIONS, "id " + d.varchar(64) + " NOT NULL PRIMARY KEY, visitor_id "
                    + d.varchar(200) + ", channel " + d.varchar(16) + ", created_at " + big
                    + ", visitor_name " + text + ", email " + text + ", status " + d.varchar(16)
                    + ", human_mode " + num + ", assigned_agent " + text + ", updated_at " + big
                    + ", push_target " + text + ", unread " + num + ", visitor_seen_at " + big
                    + ", last_preview " + text + ", extras " + text, "_upd", "updated_at");
            create(MESSAGES, "id " + d.generatedKeyColumn(Dialect.BIGINT, "id")
                    + ", conversation_id " + d.varchar(64) + " NOT NULL, author " + d.varchar(16)
                    + ", author_name " + text + ", text " + text + ", created_at " + big
                    + ", guard_note " + text + ", payload " + text, "_conv", "conversation_id, id");
            create(FILES, "id " + d.varchar(64) + " NOT NULL PRIMARY KEY, conversation_id "
                    + d.varchar(64) + ", name " + text + ", mime " + d.varchar(64) + ", data "
                    + d.columnType(Dialect.BLOB) + ", created_at " + big, null, null);
            create(SETTINGS, "k " + d.varchar(200) + " NOT NULL PRIMARY KEY, v " + text, null, null);
            ready.set(true);
        } catch (IOException e) {
            throw new IllegalStateException("support tables could not be created: " + e.getMessage(), e);
        }
    }

    /// Creates one table and its index unless it is there. Each table is
    /// forgiven by itself: whoever lost the race for this one may be first at
    /// the next, and looking for all of them at once found the ones nobody had
    /// come to yet missing.
    private void create(String table, String columns, String index, String over)
            throws IOException {
        if (exists(table)) {
            return;
        }
        try {
            db.execute("CREATE TABLE " + table + " (" + columns + ")", new Object[0]);
        } catch (IOException e) {
            if (exists(table)) {
                return;
            }
            throw e;
        }
        if (index != null) {
            db.execute("CREATE INDEX " + table + index + " ON " + table + " (" + over + ")",
                    new Object[0]);
        }
    }

    private boolean exists(String table) {
        try {
            db.query("SELECT COUNT(*) FROM " + table + " WHERE 1 = 0", new Object[0]);
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    private void ensure() {
        if (!ready.get()) {
            createTables();
        }
    }

    @Override
    public void save(SupportConversation c) {
        ensure();
        // Each request loads its own copy of the row. Merge what this copy
        // changed onto the row as it is now, or an agent's close and a
        // visitor's read receipt saved together would undo each other. The
        // read, merge and write are one transaction holding the row, so
        // instances sharing the database merge one after the other too. No
        // Java monitor here: the transaction is the lock, and a monitor held
        // across database I/O can wedge a host thread under virtual threads.
        String sql = "SELECT " + CONVERSATION_COLUMNS + " FROM " + CONVERSATIONS + lockHint()
                + " WHERE id = ?" + lockClause();
        atomically(new SaveWork(c, sql));
        c.clearDirty();
    }

    /// Runs `work` in one transaction, again if a concurrent first insert of
    /// the same key made it fail.
    private Object atomically(DataSource.Work work) {
        Exception last = null;
        for (int attempt = 0; attempt < 3; attempt++) {
            try {
                return db.inTransaction(work);
            } catch (RuntimeException e) {
                throw e;
            } catch (Exception e) {
                last = e;
            }
        }
        throw new IllegalStateException("the support store could not be reached: " + last.getMessage(), last);
    }

    /// Row locks where the engine has them: SQLite's transactions take the
    /// write lock up front instead, and SQL Server takes a table hint.
    private String lockClause() {
        String e = db.dialect().getName();
        return "sqlite".equals(e) || "sqlserver".equals(e) ? "" : " FOR UPDATE";
    }

    private String lockHint() {
        return "sqlserver".equals(db.dialect().getName()) ? " WITH (UPDLOCK, ROWLOCK)" : "";
    }

    private static void write(Database t, SupportConversation c) throws IOException {
        Object[] values = {c.getVisitorId(), c.getChannel(), Long.valueOf(c.getCreatedAt()),
            c.getVisitorName(), c.getEmail(), c.getStatus().name(),
            Integer.valueOf(c.isHumanMode() ? 1 : 0), c.getAssignedAgent(),
            Long.valueOf(c.getUpdatedAt()), c.getPushTarget(), Integer.valueOf(c.getUnreadForAgents()),
            Long.valueOf(c.getVisitorSeenAt()), c.getLastPreview(), c.extrasJson(), c.getId()};
        int n = t.execute("UPDATE " + CONVERSATIONS + " SET visitor_id = ?, channel = ?,"
                + " created_at = ?, visitor_name = ?, email = ?, status = ?, human_mode = ?,"
                + " assigned_agent = ?, updated_at = ?, push_target = ?, unread = ?,"
                + " visitor_seen_at = ?, last_preview = ?, extras = ? WHERE id = ?", values);
        if (n == 0) {
            Object[] insert = new Object[values.length];
            insert[0] = c.getId();
            System.arraycopy(values, 0, insert, 1, values.length - 1);
            t.execute("INSERT INTO " + CONVERSATIONS + " (" + CONVERSATION_COLUMNS
                    + ") VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)", insert);
        }
    }

    @Override
    public SupportConversation get(String id) {
        if (id == null || id.length() == 0 || id.length() > 64) {
            return null;
        }
        ensure();
        try {
            Map row = db.queryOne("SELECT " + CONVERSATION_COLUMNS + " FROM " + CONVERSATIONS
                    + " WHERE id = ?", new Object[] {id});
            return row == null ? null : conversation(row);
        } catch (IOException e) {
            throw failure(e);
        }
    }

    @Override
    public List<SupportConversation> list(SupportConversation.Status status, int limit) {
        ensure();
        Dialect d = db.dialect();
        String sql = "SELECT " + CONVERSATION_COLUMNS + " FROM " + CONVERSATIONS
                + (status == null ? "" : " WHERE status = ?") + " ORDER BY updated_at DESC"
                + d.limit(Math.max(1, limit), 0, true);
        try {
            List rows = db.query(sql, status == null ? new Object[0] : new Object[] {status.name()});
            List<SupportConversation> out = new ArrayList<SupportConversation>();
            for (Object r : rows) {
                if (r instanceof Map) {
                    out.add(conversation((Map) r));
                }
            }
            return out;
        } catch (IOException e) {
            throw failure(e);
        }
    }

    @Override
    public SupportMessage append(String conversationId, SupportMessage.Author author,
            String authorName, String text, String payload, long timestamp) {
        SupportMessage m = new SupportMessage(0, conversationId, author, authorName, text, timestamp);
        m.setPayload(payload);
        return (SupportMessage) writeMessage(new MessageWork(m, true, ownerSql()));
    }

    @Override
    public void update(SupportMessage m) {
        writeMessage(new MessageWork(m, false, ownerSql()));
    }

    private String ownerSql() {
        return "SELECT visitor_id FROM " + CONVERSATIONS + lockHint() + " WHERE id = ?" + lockClause();
    }

    // Once: a commit whose answer was lost may have stored the message, and again would double it.
    private Object writeMessage(MessageWork work) {
        ensure();
        try {
            return db.inTransaction(work);
        } catch (IOException e) {
            throw failure(e);
        } catch (RuntimeException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException("the support store could not be reached: " + e.getMessage(), e);
        }
    }

    @Override
    public int count(String conversationId) {
        ensure();
        try {
            Map row = db.queryOne("SELECT COUNT(*) AS n FROM " + MESSAGES + " WHERE conversation_id = ?",
                    new Object[] {conversationId});
            return (int) number(row == null ? null : value(row, "n"));
        } catch (IOException e) {
            throw failure(e);
        }
    }

    @Override
    public List<SupportMessage> messages(String conversationId, long afterId) {
        ensure();
        return messageQuery("SELECT " + MESSAGE_COLUMNS + " FROM " + MESSAGES
                + " WHERE conversation_id = ? AND id > ? ORDER BY id", new Object[] {conversationId,
                    Long.valueOf(afterId)});
    }

    @Override
    public List<String> searchMessages(String query, int limit) {
        ensure();
        // LIKE's wildcards in the text are matched literally
        StringBuilder p = new StringBuilder("%");
        for (int i = 0; i < query.length(); i++) {
            char c = query.charAt(i);
            if (c == '%' || c == '_' || c == '!') {
                p.append('!');
            }
            p.append(c >= 'A' && c <= 'Z' ? (char) (c + 32) : c);
        }
        p.append('%');
        String sql = "SELECT conversation_id, MAX(id) AS newest FROM " + MESSAGES
                + " WHERE LOWER(text) LIKE ? ESCAPE '!' GROUP BY conversation_id ORDER BY newest DESC"
                + db.dialect().limit(Math.max(1, limit), 0, true);
        try {
            List<String> out = new ArrayList<String>();
            for (Object r : db.query(sql, new Object[] {p.toString()})) {
                String id = r instanceof Map ? str(value((Map) r, "conversation_id")) : null;
                if (id != null) {
                    out.add(id);
                }
            }
            return out;
        } catch (IOException e) {
            throw new IllegalStateException(e.getMessage(), e);
        }
    }

    @Override
    public long lastMessageId() {
        ensure();
        try {
            List rows = db.query("SELECT MAX(id) FROM " + MESSAGES, new Object[0]);
            if (!rows.isEmpty() && rows.get(0) instanceof Map) {
                for (Object v : ((Map) rows.get(0)).values()) {
                    if (v instanceof Number) {
                        return ((Number) v).longValue();
                    }
                }
            }
            return 0;
        } catch (IOException e) {
            throw new IllegalStateException(e.getMessage(), e);
        }
    }

    @Override
    public List<SupportMessage> messagesAfter(long afterId, int limit) {
        ensure();
        return messageQuery("SELECT " + MESSAGE_COLUMNS + " FROM " + MESSAGES + " WHERE id > ?"
                + " ORDER BY id" + db.dialect().limit(Math.max(1, limit), 0, true),
                new Object[] {Long.valueOf(afterId)});
    }

    @Override
    public List<SupportConversation> byVisitor(String visitorId, int limit) {
        ensure();
        String sql = "SELECT " + CONVERSATION_COLUMNS + " FROM " + CONVERSATIONS
                + " WHERE visitor_id = ? ORDER BY updated_at DESC"
                + db.dialect().limit(Math.max(1, limit), 0, true);
        try {
            List rows = db.query(sql, new Object[] {visitorId});
            List<SupportConversation> out = new ArrayList<SupportConversation>();
            for (Object r : rows) {
                if (r instanceof Map) {
                    out.add(conversation((Map) r));
                }
            }
            return out;
        } catch (IOException e) {
            throw failure(e);
        }
    }

    @Override
    public void setVisitorSeen(String conversationId, long timestamp) {
        ensure();
        try {
            db.execute("UPDATE " + CONVERSATIONS + " SET visitor_seen_at = ? WHERE id = ?",
                    new Object[] {Long.valueOf(timestamp), conversationId});
        } catch (IOException e) {
            throw failure(e);
        }
    }

    @Override
    public void deleteFile(String id) {
        ensure();
        try {
            db.execute("DELETE FROM " + FILES + " WHERE id = ?", new Object[] {id});
        } catch (IOException e) {
            throw failure(e);
        }
    }

    @Override
    public void deleteFiles(String conversationId) {
        ensure();
        try {
            db.execute("DELETE FROM " + FILES + " WHERE conversation_id = ?", new Object[] {conversationId});
        } catch (IOException e) {
            throw failure(e);
        }
    }

    @Override
    public int fileCount(String conversationId) {
        ensure();
        try {
            Map row = db.queryOne("SELECT COUNT(*) AS n FROM " + FILES + " WHERE conversation_id = ?",
                    new Object[] {conversationId});
            return (int) number(row == null ? null : value(row, "n"));
        } catch (IOException e) {
            throw failure(e);
        }
    }

    @Override
    public void saveFile(SupportFile f) {
        ensure();
        try {
            db.execute("INSERT INTO " + FILES + " (id, conversation_id, name, mime, data, created_at)"
                    + " VALUES (?, ?, ?, ?, ?, ?)", new Object[] {f.getId(), f.getConversationId(),
                        f.getName(), f.getMime(), f.getData(), Long.valueOf(f.getCreatedAt())});
        } catch (IOException e) {
            throw failure(e);
        }
    }

    @Override
    public SupportFile file(String id) {
        if (id == null || id.length() == 0 || id.length() > 64) {
            return null;
        }
        ensure();
        try {
            Map r = db.queryOne("SELECT id, conversation_id, name, mime, data, created_at FROM "
                    + FILES + " WHERE id = ?", new Object[] {id});
            if (r == null) {
                return null;
            }
            Object data = value(r, "data");
            return new SupportFile(str(value(r, "id")), str(value(r, "conversation_id")),
                    str(value(r, "name")), str(value(r, "mime")),
                    data instanceof byte[] ? (byte[]) data : new byte[0],
                    number(value(r, "created_at")));
        } catch (IOException e) {
            throw failure(e);
        }
    }

    private List<SupportMessage> messageQuery(String sql, Object[] params) {
        try {
            List rows = db.query(sql, params);
            List<SupportMessage> out = new ArrayList<SupportMessage>();
            for (Object o : rows) {
                if (!(o instanceof Map)) {
                    continue;
                }
                Map r = (Map) o;
                SupportMessage m = new SupportMessage(number(value(r, "id")),
                        str(value(r, "conversation_id")), author(str(value(r, "author"))),
                        str(value(r, "author_name")), str(value(r, "text")),
                        number(value(r, "created_at")));
                m.setGuardNote(str(value(r, "guard_note")));
                m.setPayload(str(value(r, "payload")));
                out.add(m);
            }
            return out;
        } catch (IOException e) {
            throw failure(e);
        }
    }

    private static SupportConversation conversation(Map r) {
        SupportConversation c = new SupportConversation(str(value(r, "id")),
                str(value(r, "visitor_id")), str(value(r, "channel")), number(value(r, "created_at")));
        c.setVisitorName(str(value(r, "visitor_name")));
        c.setEmail(str(value(r, "email")));
        c.setStatus(status(str(value(r, "status"))));
        c.setHumanMode(number(value(r, "human_mode")) != 0);
        c.setAssignedAgent(str(value(r, "assigned_agent")));
        c.setUpdatedAt(number(value(r, "updated_at")));
        c.setPushTarget(str(value(r, "push_target")));
        c.setUnreadForAgents((int) number(value(r, "unread")));
        c.setVisitorSeenAt(number(value(r, "visitor_seen_at")));
        c.setLastPreview(str(value(r, "last_preview")));
        c.readExtrasJson(str(value(r, "extras")));
        c.clearDirty();
        return c;
    }

    /// A column by name, whatever case the engine reports it in (Oracle
    /// answers upper case).
    static Object value(Map row, String column) {
        Object v = row.get(column);
        if (v == null && !row.containsKey(column)) {
            for (Object e : row.entrySet()) {
                Map.Entry entry = (Map.Entry) e;
                Object k = entry.getKey();
                if (k instanceof String && column.equalsIgnoreCase((String) k)) {
                    return entry.getValue();
                }
            }
        }
        return v;
    }

    private static String str(Object o) {
        if (o == null) {
            return null;
        }
        String s = o.toString();
        return s.length() == 0 ? null : s;
    }

    private static long number(Object o) {
        if (o instanceof Number) {
            return ((Number) o).longValue();
        }
        if (o instanceof Boolean) {
            return ((Boolean) o).booleanValue() ? 1 : 0;
        }
        if (o == null) {
            return 0;
        }
        try {
            return Long.parseLong(o.toString().trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static SupportConversation.Status status(String s) {
        if ("PENDING".equals(s)) {
            return SupportConversation.Status.PENDING;
        }
        if ("CLOSED".equals(s)) {
            return SupportConversation.Status.CLOSED;
        }
        return SupportConversation.Status.OPEN;
    }

    private static SupportMessage.Author author(String s) {
        for (SupportMessage.Author a : SupportMessage.Author.values()) {
            if (a.name().equals(s)) {
                return a;
            }
        }
        return SupportMessage.Author.SYSTEM;
    }

    private static IllegalStateException failure(IOException e) {
        return new IllegalStateException("the support store could not be reached: " + e.getMessage(), e);
    }

    @Override
    public String setting(String key) {
        if (key == null || key.length() > 200) {
            return null;
        }
        ensure();
        try {
            Map row = db.queryOne("SELECT v FROM " + SETTINGS + " WHERE k = ?", new Object[] {key});
            return row == null ? null : str(value(row, "v"));
        } catch (IOException e) {
            throw failure(e);
        }
    }

    @Override
    public String updateSetting(String key, SupportStore.SettingUpdate update) {
        if (key == null || key.length() > 200) {
            return null;
        }
        ensure();
        String sql = "SELECT v FROM " + SETTINGS + lockHint() + " WHERE k = ?" + lockClause();
        return (String) atomically(new SettingWork(key, update, sql));
    }

    @Override
    public void setSetting(String key, String value) {
        if (key == null || key.length() > 200) {
            return;
        }
        ensure();
        try {
            if (value == null) {
                db.execute("DELETE FROM " + SETTINGS + " WHERE k = ?", new Object[] {key});
            } else if (db.execute("UPDATE " + SETTINGS + " SET v = ? WHERE k = ?",
                    new Object[] {value, key}) == 0) {
                db.execute("INSERT INTO " + SETTINGS + " (k, v) VALUES (?, ?)",
                        new Object[] {key, value});
            }
        } catch (IOException e) {
            throw failure(e);
        }
    }

    /// [#save]'s transaction: merge onto the locked row, or insert.
    private static final class SaveWork implements DataSource.Work {
        private final SupportConversation c;
        private final String sql;

        SaveWork(SupportConversation c, String sql) {
            this.c = c;
            this.sql = sql;
        }

        @Override
        public Object run(Database t) throws Exception {
            Map row = t.queryOne(sql, new Object[] {c.getId()});
            if (row != null) {
                SupportConversation current = conversation(row);
                c.applyChangesTo(current);
                write(t, current);
            } else {
                write(t, c);
            }
            return null;
        }
    }

    /// Writes a message holding its conversation's row, without its words when the account was
    /// erased: [SupportService#forgetAccount] marks that row and then empties every message, so
    /// one written before the mark is among them and one after it is written empty.
    private static final class MessageWork implements DataSource.Work {
        private final SupportMessage m;
        private final boolean added;
        private final String sql;

        MessageWork(SupportMessage m, boolean added, String sql) {
            this.m = m;
            this.added = added;
            this.sql = sql;
        }

        @Override
        public Object run(Database t) throws Exception {
            Map row = t.queryOne(sql, new Object[] {m.getConversationId()});
            if (row != null && SupportConversation.forgotten(str(value(row, "visitor_id")))) {
                m.erase();
            }
            if (!added) {
                t.execute("UPDATE " + MESSAGES + " SET author_name = ?, guard_note = ?, text = ?, payload = ? WHERE id = ?",
                        new Object[] {m.getAuthorName(), m.getGuardNote(), m.getText(), m.getPayload(),
                                Long.valueOf(m.getId())});
                return m;
            }
            long id = t.insert("INSERT INTO " + MESSAGES + " (conversation_id, author, author_name,"
                    + " text, created_at, payload) VALUES (?, ?, ?, ?, ?, ?)", new Object[] {
                        m.getConversationId(), m.getAuthor().name(), m.getAuthorName(), m.getText(),
                        Long.valueOf(m.getTimestamp()), m.getPayload()}, "id");
            SupportMessage stored = new SupportMessage(id, m.getConversationId(), m.getAuthor(),
                    m.getAuthorName(), m.getText(), m.getTimestamp());
            stored.setPayload(m.getPayload());
            return stored;
        }
    }

    /// [#updateSetting]'s transaction on the locked setting row.
    private static final class SettingWork implements DataSource.Work {
        private final String key;
        private final SupportStore.SettingUpdate update;
        private final String sql;

        SettingWork(String key, SupportStore.SettingUpdate update, String sql) {
            this.key = key;
            this.update = update;
            this.sql = sql;
        }

        @Override
        public Object run(Database t) throws Exception {
            Map row = t.queryOne(sql, new Object[] {key});
            String v = update.apply(row == null ? null : str(value(row, "v")));
            if (v == null) {
                t.execute("DELETE FROM " + SETTINGS + " WHERE k = ?", new Object[] {key});
            } else if (row != null) {
                t.execute("UPDATE " + SETTINGS + " SET v = ? WHERE k = ?", new Object[] {v, key});
            } else {
                t.execute("INSERT INTO " + SETTINGS + " (k, v) VALUES (?, ?)", new Object[] {key, v});
            }
            return v;
        }
    }
}
