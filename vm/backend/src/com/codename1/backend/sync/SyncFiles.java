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
package com.codename1.backend.sync;

import com.codename1.backend.ConcurrencyFailureException;
import com.codename1.backend.DataIntegrityViolationException;
import com.codename1.backend.log.Logger;
import com.codename1.backend.orm.EntityManager;
import com.codename1.backend.tenancy.MissingTenantException;
import com.codename1.impl.orm.Attribute;
import com.codename1.impl.orm.BackendSqlAccess;
import com.codename1.impl.orm.EntityModel;
import com.codename1.impl.orm.SessionImpl;
import com.codename1.impl.orm.SqlAccess;
import com.codename1.impl.orm.sync.SyncCodec;
import com.codename1.orm.session.PersistenceException;
import com.codename1.security.Hash;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/// The content of the files that `@SyncedFile` fields refer to, as the devices
/// sent it and as they will read it. It is kept in the application's database,
/// in parts, so every server of a cluster has it.
///
/// Who may send or read a file follows from the rows: a user who reads a row
/// reads its files. So a reference is worth as much as the file: whoever has
/// it can put it into a row of their own and read the file. Treat it like a secret
/// link, in logs too. It is made from the content alone, so nobody can guess it who
/// could not guess the content. Who can, as of a form with one number filled in,
/// can find out whether the server has that file.
///
/// A file no row refers to any more goes with the daily
/// clean-up, see [SyncServer#prune(long)].
public final class SyncFiles {
    static final String FILES = "cn1_sync_file";
    static final String PARTS = "cn1_sync_part";
    static final String REFERENCES = "cn1_sync_ref";

    /// Answers to a part a device sent, other than how much there is now.
    static final long NOT_READABLE = -1;
    static final long TOO_LARGE = -2;
    static final long DAMAGED = -3;
    static final long PART_TOO_LARGE = -4;
    static final long PART_TOO_SMALL = -5;

    static final int MAX_PART = 1024 * 1024;
    private static final int PART = 128 * 1024;
    /// Each part is a row, so a file does not come byte by byte.
    static final int MIN_PART = 16 * 1024;
    private static final int ATTEMPTS = 4;
    /// The sender of a file whose parts came from several, or from the server.
    private static final String MANY = null;
    private static final Logger LOG = Logger.getLogger(SyncFiles.class);
    private static final int[] TEXT = {Attribute.TEXT};
    private static final int[] NUMBER = {Attribute.BIGINT};

    private final EntityManager entities;

    /// The files in the database of `entities`.
    public SyncFiles(EntityManager entities) throws IOException {
        this.entities = entities;
        SessionImpl session = session();
        try {
            createTables(session.sqlAccess());
        } finally {
            session.close();
        }
    }

    static void createTables(SqlAccess sql) throws IOException {
        String number = " " + sql.columnType(Attribute.BIGINT) + " NOT NULL";
        String name = " " + SyncLog.keyType(sql) + " NOT NULL";
        // sender is who sent the parts there are, or MANY.
        SyncLog.create(sql, FILES, "(" + sql.quote("ref") + " " + sql.assignedKeyColumn(Attribute.TEXT) + ", "
                + sql.quote("received") + number + ", " + sql.quote("created") + number + ", " + sql.quote("sender")
                + " " + SyncLog.keyType(sql) + ")");
        SyncLog.create(sql, PARTS, "(" + sql.quote("ref") + name + ", " + sql.quote("start_at") + number + ", "
                + sql.quote("content") + " " + sql.columnType(Attribute.BLOB) + " NOT NULL, "
                + SyncLog.unique(sql, "ref", "start_at") + ")");
        SyncLog.create(sql, REFERENCES, "(" + sql.quote("ref") + name + ", " + sql.quote("entity") + name + ", "
                + sql.quote("row_key") + name + ", " + SyncLog.unique(sql, "ref", "entity", "row_key") + ", "
                + SyncLog.unique(sql, "entity", "row_key", "ref") + ")");
    }

    private SessionImpl session() {
        return (SessionImpl) entities.openSession();
    }

    /// The content of a file, or null when a device has yet to send it.
    public byte[] read(String reference) throws IOException {
        int size = (int) SyncCodec.fileSize(reference);
        if (size < 1) {
            return null;
        }
        SessionImpl session = session();
        try {
            SqlAccess sql = session.sqlAccess();
            if (received(sql, reference) != size) {
                return null;
            }
            byte[] result = new byte[size];
            int filled = 0;
            for (long start : starts(sql, reference)) {
                byte[] part = part(sql, reference, start);
                if (part == null || start != filled || part.length > size - filled) {
                    break;
                }
                System.arraycopy(part, 0, result, filled, part.length);
                filled += part.length;
            }
            // Less when the clean-up removed it while it was being read.
            return filled == size ? result : null;
        } finally {
            session.close();
        }
    }

    /// Stores a file and answers the reference to put into a row. The devices
    /// that read the row can then fetch it.
    public String store(byte[] content) throws IOException {
        String reference = SyncCodec.fileReference(content);
        long at = 0;
        int restarts = 0;
        while (at < content.length) {
            byte[] part = new byte[(int) Math.min(PART, content.length - at)];
            System.arraycopy(content, (int) at, part, 0, part.length);
            long now = append(MANY, reference, at, part);
            if (now <= at) {
                // A device had sent a part that was wrong, or others are at it.
                restarts++;
            }
            if (now < 0 || restarts > ATTEMPTS) {
                throw new IOException("The file could not be stored");
            }
            at = now;
        }
        return reference;
    }

    // ------------------------------------------------------------- devices

    /// Takes a part from a device. Answers how much of the file there is, which
    /// is where the device goes on, or one of the constants above.
    long put(String user, SyncRules rules, String reference, long at, byte[] content, long maxSize)
            throws IOException {
        long size = SyncCodec.fileSize(reference);
        if (size < 1 || !isReadable(user, rules, reference)) {
            return NOT_READABLE;
        }
        if (size > maxSize && !isComplete(reference)) {
            return TOO_LARGE;
        }
        if (content.length > MAX_PART) {
            return PART_TOO_LARGE;
        }
        if (content.length > 0 && content.length < MIN_PART && at + content.length < size
                && (at + content.length) % PART != 0) {
            // The rest of a part that was cut elsewhere on another device is fine.
            return PART_TOO_SMALL;
        }
        long received = append(user, reference, at, content);
        if (received == size) {
            try {
                rules.fileArrived(user, reference, referring(reference));
            } catch (IOException error) {
                LOG.error("sync: SyncRules.fileArrived was not called for {}", SyncCodec.brief(reference), error);
            } catch (RuntimeException error) {
                // The file is stored. Failing here, the device would send it
                // again, and none of its other files would get their turn.
                LOG.error("sync: SyncRules.fileArrived failed for {}", SyncCodec.brief(reference), error);
            }
        }
        return received;
    }

    /// Whether all of a file is here, as one the server stored itself, which has no
    /// limit.
    private boolean isComplete(String reference) throws IOException {
        SessionImpl session = session();
        try {
            return received(session.sqlAccess(), reference) == SyncCodec.fileSize(reference);
        } finally {
            session.close();
        }
    }

    /// The part from `at` on, or null when there is none for this user.
    byte[] get(String user, SyncRules rules, String reference, long at) throws IOException {
        long size = SyncCodec.fileSize(reference);
        if (at < 0 || at >= size || !isReadable(user, rules, reference)) {
            return null;
        }
        SessionImpl session = session();
        try {
            SqlAccess sql = session.sqlAccess();
            if (received(sql, reference) != size) {
                return null;
            }
            List<Object[]> rows = sql.query("SELECT MAX(" + sql.quote("start_at") + ") FROM " + sql.quote(PARTS)
                    + " WHERE " + sql.quote("ref") + " = ? AND " + sql.quote("start_at") + " <= ?",
                    new Object[] {reference, Long.valueOf(at)}, NUMBER);
            long start = SyncLog.number(rows.get(0)[0]);
            byte[] part = part(sql, reference, start);
            if (part == null || start + part.length <= at) {
                return null;
            }
            byte[] result = new byte[(int) (start + part.length - at)];
            System.arraycopy(part, (int) (at - start), result, 0, result.length);
            return result;
        } finally {
            session.close();
        }
    }

    /// The stored rows that refer to a file.
    @SuppressWarnings({"unchecked", "rawtypes"})
    private Collection<Object> referring(String reference) throws IOException {
        List<Object> result = new ArrayList<Object>();
        SessionImpl session = session();
        try {
            SqlAccess sql = session.sqlAccess();
            for (Object[] row : sql.query("SELECT " + sql.quote("entity") + ", " + sql.quote("row_key") + " FROM "
                    + sql.quote(REFERENCES) + " WHERE " + sql.quote("ref") + " = ?", new Object[] {reference},
                    new int[] {Attribute.TEXT, Attribute.TEXT})) {
                EntityModel model = SyncCodec.named(session.models(), (String) row[0]);
                try {
                    Object entity = model == null ? null
                            : session.find(model.type(), SyncCodec.id(model, (String) row[1]));
                    if (entity != null) {
                        result.add(entity);
                    }
                } catch (MissingTenantException error) {
                    // A tenant's, and this request is of none.
                    continue;
                }
            }
            return result;
        } finally {
            session.close();
        }
    }

    /// The rows that refer to a file are in the log, and so are their scopes.
    @SuppressWarnings("rawtypes")
    private boolean isReadable(String user, SyncRules rules, String reference) throws IOException {
        SessionImpl session = session();
        try {
            SqlAccess sql = session.sqlAccess();
            Set<String> mine = new LinkedHashSet<String>(SyncLog.scopesFor(rules, user, session));
            for (Object[] row : sql.query("SELECT " + sql.quote("entity") + ", " + sql.quote("row_key") + " FROM "
                    + sql.quote(REFERENCES) + " WHERE " + sql.quote("ref") + " = ?", new Object[] {reference},
                    new int[] {Attribute.TEXT, Attribute.TEXT})) {
                EntityModel model = SyncCodec.named(session.models(), (String) row[0]);
                if (model == null) {
                    continue;
                }
                for (String scope : SyncLog.scopes(session, model, (String) row[1])) {
                    if (mine.contains(scope)) {
                        return true;
                    }
                }
            }
            return false;
        } finally {
            session.close();
        }
    }

    // ------------------------------------------------------------- content

    private long append(String sender, String reference, long at, byte[] content) throws IOException {
        for (int attempt = 1; ; attempt++) {
            SessionImpl session = session();
            boolean own = true;
            try {
                session.beginTransaction();
                // One that is the caller's is lost with the first failure.
                BackendSqlAccess joined = (BackendSqlAccess) session.sqlAccess();
                own = !joined.isJoined();
                if (joined.readsUncertain()) {
                    // It would not see what others do to the file meanwhile.
                    throw new IOException("A transaction that asks for READ_UNCOMMITTED, or on MySQL for"
                            + " REPEATABLE_READ, cannot store files. Ask for no isolation, or for SERIALIZABLE.");
                }
                long result = append(session.sqlAccess(), sender, reference, at, content);
                session.commitTransaction();
                return result;
            } catch (IOException error) {
                if (!own || attempt >= ATTEMPTS || !again(error)) {
                    throw error;
                }
            } catch (PersistenceException error) {
                if (!own || attempt >= ATTEMPTS || !again(error)) {
                    throw error;
                }
            } finally {
                // Rolls back what was not committed.
                SyncLog.close(session);
            }
        }
    }

    /// Two requests may bring the first part of one file at once; the second
    /// then finds it there.
    private static boolean again(Exception error) {
        return ConcurrencyFailureException.isCauseOf(error) || DataIntegrityViolationException.isCauseOf(error);
    }

    private static long append(SqlAccess sql, String sender, String reference, long at, byte[] content)
            throws IOException {
        long size = SyncCodec.fileSize(reference);
        long received = received(sql, reference);
        if (received == size) {
            // Somebody is about to refer to it, so it counts as new again for the
            // clean-up of files no row refers to.
            if (sql.execute("UPDATE " + sql.quote(FILES) + " SET " + sql.quote("created") + " = ? WHERE "
                    + sql.quote("ref") + " = ? AND " + sql.quote("received") + " = ?",
                    new Object[] {Long.valueOf(System.currentTimeMillis()), reference, Long.valueOf(size)}) == 1) {
                return size;
            }
            // Which was just deleting it.
            received = -1;
        }
        if (received < 0) {
            sql.execute("INSERT INTO " + sql.quote(FILES) + " (" + sql.quote("ref") + ", " + sql.quote("received")
                    + ", " + sql.quote("created") + ", " + sql.quote("sender") + ") VALUES (?, 0, ?, ?)",
                    new Object[] {reference, Long.valueOf(System.currentTimeMillis()), sender});
            received = 0;
        }
        if (at != received || content.length == 0) {
            return received;
        }
        long now = at + content.length;
        if (now > size) {
            return DAMAGED;
        }
        // The row is locked from here on, and a part that arrived twice at once
        // finds the number moved.
        if (sql.execute("UPDATE " + sql.quote(FILES) + " SET " + sql.quote("received") + " = ?, "
                + sql.quote("created") + " = ? WHERE "
                + sql.quote("ref") + " = ? AND " + sql.quote("received") + " = ?",
                new Object[] {Long.valueOf(now), Long.valueOf(System.currentTimeMillis()), reference,
                Long.valueOf(at)}) != 1) {
            return Math.max(0, received(sql, reference));
        }
        if (sender == null) {
            sql.execute("UPDATE " + sql.quote(FILES) + " SET " + sql.quote("sender") + " = NULL WHERE "
                    + sql.quote("ref") + " = ?", new Object[] {reference});
        } else if (at == 0) {
            sql.execute("UPDATE " + sql.quote(FILES) + " SET " + sql.quote("sender") + " = ? WHERE "
                    + sql.quote("ref") + " = ?", new Object[] {sender, reference});
        } else {
            sql.execute("UPDATE " + sql.quote(FILES) + " SET " + sql.quote("sender") + " = NULL WHERE "
                    + sql.quote("ref") + " = ? AND " + sql.quote("sender") + " <> ?",
                    new Object[] {reference, sender});
        }
        sql.execute("INSERT INTO " + sql.quote(PARTS) + " (" + sql.quote("ref") + ", " + sql.quote("start_at") + ", "
                + sql.quote("content") + ") VALUES (?, ?, ?)", new Object[] {reference, Long.valueOf(at), content});
        if (now == size) {
            Hash hash = Hash.create(Hash.SHA256);
            for (long start : starts(sql, reference)) {
                byte[] stored = part(sql, reference, start);
                if (stored == null) {
                    throw new IOException("A part of the file " + SyncCodec.brief(reference) + " is missing");
                }
                hash.update(stored);
            }
            if (!reference.startsWith(Hash.toHex(hash.digest()))) {
                sql.execute("DELETE FROM " + sql.quote(PARTS) + " WHERE " + sql.quote("ref") + " = ?",
                        new Object[] {reference});
                sql.execute("UPDATE " + sql.quote(FILES) + " SET " + sql.quote("received") + " = 0 WHERE "
                        + sql.quote("ref") + " = ?", new Object[] {reference});
                // Whose part was wrong is only known when all were one user's.
                // Otherwise this one sends the whole file, which settles it.
                List<Object[]> senders = sql.query("SELECT " + sql.quote("sender") + " FROM " + sql.quote(FILES)
                        + " WHERE " + sql.quote("ref") + " = ?", new Object[] {reference}, TEXT);
                return sender != null && sender.equals(senders.get(0)[0]) ? DAMAGED : 0;
            }
            // Of use only while a part can be wrong.
            sql.execute("UPDATE " + sql.quote(FILES) + " SET " + sql.quote("sender") + " = NULL WHERE "
                    + sql.quote("ref") + " = ?", new Object[] {reference});
        }
        return now;
    }

    private static long received(SqlAccess sql, String reference) throws IOException {
        List<Object[]> rows = sql.query("SELECT " + sql.quote("received") + " FROM " + sql.quote(FILES) + " WHERE "
                + sql.quote("ref") + " = ?", new Object[] {reference}, NUMBER);
        return rows.isEmpty() ? -1 : SyncLog.number(rows.get(0)[0]);
    }

    private static List<Long> starts(SqlAccess sql, String reference) throws IOException {
        List<Long> result = new ArrayList<Long>();
        for (Object[] row : sql.query("SELECT " + sql.quote("start_at") + " FROM " + sql.quote(PARTS) + " WHERE "
                + sql.quote("ref") + " = ? ORDER BY " + sql.quote("start_at"), new Object[] {reference}, NUMBER)) {
            result.add(Long.valueOf(SyncLog.number(row[0])));
        }
        return result;
    }

    /// A stored part, or null when it is not there.
    private static byte[] part(SqlAccess sql, String reference, long start) throws IOException {
        List<Object[]> rows = sql.query("SELECT " + sql.quote("content") + " FROM " + sql.quote(PARTS) + " WHERE "
                + sql.quote("ref") + " = ? AND " + sql.quote("start_at") + " = ?",
                new Object[] {reference, Long.valueOf(start)}, new int[] {Attribute.BLOB});
        return rows.isEmpty() ? null : (byte[]) rows.get(0)[0];
    }

    // ---------------------------------------------------------- references

    /// Notes which files a row refers to now; none for a deleted one. Adds those it
    /// referred to before to `gone`, for [#letGo].
    @SuppressWarnings({"unchecked", "rawtypes"})
    static void refer(SqlAccess sql, EntityModel model, String key, Object row, Set<String> touched)
            throws IOException {
        Collection<String> references = new LinkedHashSet<String>();
        boolean files = false;
        for (int i = 0; i < model.attributes().length; i++) {
            if (model.syncFile(i)) {
                files = true;
                Object value = row == null ? null : model.get(row, i);
                if (value instanceof String && SyncCodec.fileSize((String) value) > 0) {
                    references.add((String) value);
                }
            }
        }
        if (!files && row != null) {
            // It can have had such a field once. What that referred to stays with
            // the row and goes with it: another server may know the field yet.
            return;
        }
        Set<String> before = new LinkedHashSet<String>();
        for (Object[] each : sql.query("SELECT " + sql.quote("ref") + " FROM " + sql.quote(REFERENCES) + " WHERE "
                + sql.quote("entity") + " = ? AND " + sql.quote("row_key") + " = ?",
                new Object[] {model.syncName(), key}, TEXT)) {
            before.add((String) each[0]);
        }
        for (String reference : references) {
            if (!before.remove(reference)) {
                touched.add(reference);
            }
        }
        touched.addAll(before);
        sql.execute("DELETE FROM " + sql.quote(REFERENCES) + " WHERE " + sql.quote("entity") + " = ? AND "
                + sql.quote("row_key") + " = ?", new Object[] {model.syncName(), key});
        for (String reference : references) {
            sql.execute("INSERT INTO " + sql.quote(REFERENCES) + " (" + sql.quote("ref") + ", " + sql.quote("entity")
                    + ", " + sql.quote("row_key") + ") VALUES (?, ?, ?)",
                    new Object[] {reference, model.syncName(), key});
        }
    }

    /// Files a row let go of are kept as long from now on as ones that came now. Those
    /// a row began to refer to are marked as well, which has [#prune] wait for
    /// that row, and then keep the file: it cannot see the reference before. When
    /// it was first, the file is one that has not arrived, and the device that has
    /// it sends it after its edit. They are all those of a transaction, in one
    /// order: each locks its row.
    static void touch(SqlAccess sql, TreeSet<String> touched) throws IOException {
        for (String reference : touched) {
            sql.execute("UPDATE " + sql.quote(FILES) + " SET " + sql.quote("created") + " = ? WHERE "
                    + sql.quote("ref") + " = ?", new Object[] {Long.valueOf(System.currentTimeMillis()), reference});
        }
    }

    /// Forgets that `user` sent parts until `time`.
    static void forget(SqlAccess sql, String user, long time) throws IOException {
        sql.execute("UPDATE " + sql.quote(FILES) + " SET " + sql.quote("sender") + " = NULL WHERE "
                + sql.quote("sender") + " = ? AND " + sql.quote("created") + " <= ?",
                new Object[] {user, Long.valueOf(time)});
    }

    /// Deletes the files that no row refers to since `time` or longer, each in a
    /// transaction of its own: there may be many, and writers wait.
    static void prune(SessionImpl session, long time) throws IOException {
        SqlAccess sql = session.sqlAccess();
        String free = " NOT EXISTS (SELECT 1 FROM " + sql.quote(REFERENCES) + " WHERE " + sql.quote(REFERENCES) + "."
                + sql.quote("ref") + " = " + sql.quote(FILES) + "." + sql.quote("ref") + ")";
        for (Object[] row : sql.query("SELECT " + sql.quote("ref") + " FROM " + sql.quote(FILES) + " WHERE "
                + sql.quote("created") + " < ? AND" + free, new Object[] {Long.valueOf(time)}, TEXT)) {
            session.beginTransaction();
            // It may have been stored again since, for a row to come.
            if (sql.execute("DELETE FROM " + sql.quote(FILES) + " WHERE " + sql.quote("ref") + " = ? AND "
                    + sql.quote("created") + " < ? AND" + free, new Object[] {row[0], Long.valueOf(time)}) == 1) {
                sql.execute("DELETE FROM " + sql.quote(PARTS) + " WHERE " + sql.quote("ref") + " = ?", row);
            }
            session.commitTransaction();
        }
    }
}
