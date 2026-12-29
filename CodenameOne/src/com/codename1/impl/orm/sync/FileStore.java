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
package com.codename1.impl.orm.sync;

import com.codename1.impl.orm.Attribute;
import com.codename1.impl.orm.EntityModel;
import com.codename1.impl.orm.SqlAccess;
import com.codename1.orm.session.Identifier;
import com.codename1.security.Hash;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;

/// The files of a device: their content in parts, and how much of each is on
/// the server. In the database, so that a file is stored with the edit that
/// refers to it, is as private as the rows, and goes with them.
///
/// Internal ORM runtime; not an application API.
/// @hidden
public final class FileStore {
    /// The size of a part, in the database and on the network.
    public static final int PART = 128 * 1024;

    /// How many missing files are looked at together.
    private static final int LOOK = 50;
    /// To be sent to the server.
    private static final int NEW = 0;
    /// On the server too.
    private static final int SENT = 1;
    /// The server will not have it.
    private static final int REFUSED = 2;
    /// Partly received.
    private static final int COMING = 3;
    /// The server will not have it, and the user knows.
    private static final int GIVEN_UP = 4;

    private static final Object[] NONE = new Object[0];
    private static final int[] TEXT = {Attribute.TEXT};
    private static final int[] NUMBER = {Attribute.BIGINT};
    private static final int[] TEXT_NUMBER = {Attribute.TEXT, Attribute.BIGINT};

    private final SqlAccess sql;
    private final Map<String, EntityModel<?>> models;

    public FileStore(SqlAccess sql, Map<String, EntityModel<?>> models) {
        this.sql = sql;
        this.models = models;
    }

    /// Creates the tables if they are missing.
    public void open() throws IOException {
        sql.execute("CREATE TABLE IF NOT EXISTS cn1_sync_part (ref TEXT NOT NULL, start INTEGER NOT NULL,"
                + " content BLOB NOT NULL, PRIMARY KEY (ref, start))", NONE);
        // have is how much is here, sent how much of it the server has, and unused
        // when collect first found no row that refers to it.
        sql.execute("CREATE TABLE IF NOT EXISTS cn1_sync_file (ref TEXT PRIMARY KEY NOT NULL, size INTEGER NOT NULL,"
                + " have INTEGER NOT NULL, sent INTEGER NOT NULL, state INTEGER NOT NULL, created INTEGER NOT NULL,"
                + " reason TEXT, unused INTEGER)", NONE);
    }

    /// Stores a file to be sent, in the open transaction if there is one.
    public String add(byte[] content) throws IOException {
        String ref = SyncCodec.fileReference(content);
        if (isHere(ref) && isWhole(ref)) {
            // Somebody is about to refer to it, so it counts as new for collect,
            // and one that was given up is sent after all.
            sql.execute("UPDATE cn1_sync_file SET created = ?, unused = NULL, sent = CASE state WHEN " + GIVEN_UP
                    + " THEN 0 ELSE sent END, state = CASE state WHEN " + GIVEN_UP + " THEN " + NEW
                    + " ELSE state END WHERE ref = ?",
                    new Object[] {Long.valueOf(System.currentTimeMillis()), ref});
            return ref;
        }
        boolean mine = !sql.isTransactionActive();
        if (mine) {
            sql.begin();
        }
        boolean done = false;
        try {
            // What there is of it lacks a part.
            forget(ref);
            // First, as one that is not whole: if the caller commits although this
            // fails, that is what it is.
            file(ref, content.length, 0, COMING);
            for (int start = 0; start < content.length; start += PART) {
                part(ref, start, slice(content, start, Math.min(content.length, start + PART)));
            }
            sql.execute("UPDATE cn1_sync_file SET have = size, state = " + NEW + " WHERE ref = ?",
                    new Object[] {ref});
            if (mine) {
                sql.commit();
            }
            done = true;
        } finally {
            if (mine && !done && sql.isTransactionActive()) {
                sql.rollback();
            }
        }
        return ref;
    }

    private void part(String ref, long start, byte[] content) throws IOException {
        sql.execute("INSERT OR REPLACE INTO cn1_sync_part (ref, start, content) VALUES (?, ?, ?)",
                new Object[] {ref, Long.valueOf(start), content});
    }

    private void file(String ref, long size, long have, int state) throws IOException {
        sql.execute("INSERT INTO cn1_sync_file (ref, size, have, sent, state, created) VALUES (?, ?, ?, 0, ?, ?)",
                new Object[] {ref, Long.valueOf(size), Long.valueOf(have), Long.valueOf(state),
                    Long.valueOf(System.currentTimeMillis())});
    }

    private static byte[] slice(byte[] content, int from, int to) {
        if (from == 0 && to == content.length) {
            return content;
        }
        byte[] result = new byte[to - from];
        System.arraycopy(content, from, result, 0, result.length);
        return result;
    }

    private long number(String column, String ref) throws IOException {
        List<Object[]> rows = sql.query("SELECT " + column + " FROM cn1_sync_file WHERE ref = ?", new Object[] {ref},
                NUMBER);
        return rows.isEmpty() ? -1 : ((Number) rows.get(0)[0]).longValue();
    }

    private int state(String ref) throws IOException {
        return (int) number("state", ref);
    }

    /// Whether the whole file is here.
    public boolean isHere(String ref) throws IOException {
        int state = state(ref);
        return state >= 0 && state != COMING;
    }

    /// Whether no stored part of a file that should be here is missing.
    private boolean isWhole(String ref) throws IOException {
        Object stored = sql.query("SELECT SUM(LENGTH(content)) FROM cn1_sync_part WHERE ref = ?", new Object[] {ref},
                NUMBER).get(0)[0];
        return stored instanceof Number && ((Number) stored).longValue() == SyncCodec.fileSize(ref);
    }

    /// How much of a file is here.
    public long have(String ref) throws IOException {
        return Math.max(0, number("have", ref));
    }

    /// The content, or null when it is not all here.
    public byte[] read(String ref) throws IOException {
        if (!isHere(ref)) {
            return null;
        }
        byte[] result = new byte[(int) SyncCodec.fileSize(ref)];
        int filled = 0;
        for (long start : starts(ref)) {
            byte[] part = content(ref, start);
            if (start != filled || part.length > result.length - filled) {
                break;
            }
            System.arraycopy(part, 0, result, filled, part.length);
            filled += part.length;
        }
        if (filled < result.length) {
            throw new IOException("A part of the file " + SyncCodec.brief(ref) + " is missing");
        }
        return result;
    }

    private List<Long> starts(String ref) throws IOException {
        List<Long> result = new ArrayList<Long>();
        for (Object[] row : sql.query("SELECT start FROM cn1_sync_part WHERE ref = ? ORDER BY start",
                new Object[] {ref}, NUMBER)) {
            result.add(Long.valueOf(((Number) row[0]).longValue()));
        }
        return result;
    }

    private byte[] content(String ref, long start) throws IOException {
        List<Object[]> rows = sql.query("SELECT content FROM cn1_sync_part WHERE ref = ? AND start = ?",
                new Object[] {ref, Long.valueOf(start)}, new int[] {Attribute.BLOB});
        if (rows.isEmpty()) {
            throw new IOException("A part of the file " + SyncCodec.brief(ref) + " is missing");
        }
        return (byte[]) rows.get(0)[0];
    }

    // -------------------------------------------------------------- sending

    /// A file to send, and from where on.
    public static final class Part {
        public final String ref;
        public final long start;
        public final byte[] content;

        Part(String ref, long start, byte[] content) {
            this.ref = ref;
            this.start = start;
            this.content = content;
        }
    }

    /// The next part to send, or null. The server takes a file once it has the
    /// row that refers to it, so one whose edit is still queued has to wait.
    ///
    /// One of which a part is missing here cannot be sent, ever, and is refused.
    public Part nextUpload(Collection<String> skip) throws IOException {
        // This is asked for every part, and whether a file has to wait takes a look
        // at all edits and tables. So first the one that is under way, then those no
        // edit speaks of, all at once, and what edits speak of when nothing else is
        // left.
        Part part = nextUpload("sent > 0", false, skip);
        if (part == null) {
            part = nextUpload("sent = 0 AND ref IN (" + inRows() + ") AND NOT EXISTS (SELECT 1 FROM cn1_sync_op"
                    + " WHERE now LIKE '%' || cn1_sync_file.ref || '%')", true, skip);
        }
        return part != null ? part : nextUpload("sent = 0", false, skip);
    }

    private Part nextUpload(String which, boolean confirmed, Collection<String> skip) throws IOException {
        for (Object[] row : sql.query("SELECT ref, sent FROM cn1_sync_file WHERE state = " + NEW + " AND " + which
                + " ORDER BY created, rowid", NONE, TEXT_NUMBER)) {
            String ref = (String) row[0];
            if (!skip.contains(ref) && (confirmed || isConfirmed(ref))) {
                long sent = ((Number) row[1]).longValue();
                byte[] content = from(ref, sent);
                if (content.length > 0 || sent == SyncCodec.fileSize(ref)) {
                    return new Part(ref, sent, content);
                }
                refuse(ref, "A part of the file is missing on this device");
            }
        }
        return null;
    }

    /// The rest of the stored part that `position` falls in.
    private byte[] from(String ref, long position) throws IOException {
        List<Object[]> rows = sql.query("SELECT MAX(start) FROM cn1_sync_part WHERE ref = ? AND start <= ?",
                new Object[] {ref, Long.valueOf(position)}, NUMBER);
        if (rows.isEmpty() || rows.get(0)[0] == null) {
            return new byte[0];
        }
        long start = ((Number) rows.get(0)[0]).longValue();
        byte[] part = content(ref, start);
        return position < start + part.length ? slice(part, (int) (position - start), part.length) : new byte[0];
    }

    /// Whether the server has a row that refers to the file: one here does, and it
    /// is not an edit still queued that makes it.
    private boolean isConfirmed(String ref) throws IOException {
        String like = "%" + ref + "%";
        if (sql.query("SELECT 1 FROM cn1_sync_op WHERE now LIKE ? LIMIT 1", new Object[] {like}, NUMBER).isEmpty()) {
            return isReferenced(ref);
        }
        for (EntityModel<?> model : models.values()) {
            for (String column : columns(model)) {
                int[] ids = model.idIndexes();
                int[] kinds = new int[ids.length];
                StringBuilder key = new StringBuilder();
                for (int i = 0; i < ids.length; i++) {
                    key.append(i == 0 ? "" : ", ").append(sql.quote(model.attributes()[ids[i]].column));
                    kinds[i] = model.attributes()[ids[i]].kind;
                }
                for (Object[] row : sql.query("SELECT " + key + " FROM " + sql.quote(model.table()) + " WHERE "
                        + column + " = ?", new Object[] {ref}, kinds)) {
                    if (sql.query("SELECT 1 FROM cn1_sync_op WHERE entity = ? AND row_key = ? AND now LIKE ? LIMIT 1",
                            new Object[] {model.syncName(),
                                SyncCodec.key(model, row.length == 1 ? row[0] : Identifier.of(row)), like},
                            NUMBER).isEmpty()) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /// Whether a row on this device refers to the file.
    private boolean isReferenced(String ref) throws IOException {
        for (EntityModel<?> model : models.values()) {
            for (String column : columns(model)) {
                if (!sql.query("SELECT 1 FROM " + sql.quote(model.table()) + " WHERE " + column + " = ? LIMIT 1",
                        new Object[] {ref}, NUMBER).isEmpty()) {
                    return true;
                }
            }
        }
        return false;
    }

    private List<String> columns(EntityModel<?> model) {
        List<String> result = new ArrayList<String>();
        if (model.syncName() != null) {
            for (int i = 0; i < model.attributes().length; i++) {
                if (model.syncFile(i)) {
                    result.add(sql.quote(model.attributes()[i].column));
                }
            }
        }
        return result;
    }

    /// Notes how much of a file the server has.
    public void sent(String ref, long received) throws IOException {
        sql.execute("UPDATE cn1_sync_file SET sent = ?, state = CASE WHEN size = ? THEN 1 ELSE 0 END"
                + " WHERE ref = ? AND state = 0", new Object[] {Long.valueOf(received), Long.valueOf(received), ref});
    }

    /// Gives up sending a file.
    public void refuse(String ref, String reason) throws IOException {
        sql.execute("UPDATE cn1_sync_file SET state = " + REFUSED + ", reason = ? WHERE ref = ? AND state = 0",
                new Object[] {reason, ref});
    }

    /// Sends a refused file again.
    public void retry(String ref) throws IOException {
        sql.execute("UPDATE cn1_sync_file SET state = 0, sent = 0, reason = NULL WHERE ref = ? AND state = "
                + REFUSED, new Object[] {ref});
    }

    /// Gives up on a refused file, which stays on this device while a row refers
    /// to it.
    public void discard(String ref) throws IOException {
        sql.execute("UPDATE cn1_sync_file SET state = " + GIVEN_UP + ", reason = NULL WHERE ref = ? AND state = "
                + REFUSED,
                new Object[] {ref});
    }

    /// A row refers to the file again, and the server may have let go of it
    /// since: offers it once more, which costs one empty request if not.
    void referred(String ref) throws IOException {
        sql.execute("UPDATE cn1_sync_file SET state = " + NEW + " WHERE ref = ? AND state = " + SENT,
                new Object[] {ref});
        sql.execute("UPDATE cn1_sync_file SET unused = NULL WHERE ref = ? AND unused IS NOT NULL", new Object[] {ref});
    }

    /// Why the server refused a file, or null.
    public String reason(String ref) throws IOException {
        List<Object[]> rows = sql.query("SELECT reason FROM cn1_sync_file WHERE ref = ?", new Object[] {ref}, TEXT);
        return rows.isEmpty() ? null : (String) rows.get(0)[0];
    }

    /// The files in rows that the server does not have yet.
    public int pending() throws IOException {
        return referenced(NEW).size();
    }

    /// The files in rows that the server will not take.
    public List<String> refused() throws IOException {
        return referenced(REFUSED);
    }

    private List<String> referenced(int state) throws IOException {
        List<String> result = new ArrayList<String>();
        for (Object[] row : sql.query("SELECT ref FROM cn1_sync_file WHERE state = " + state + " AND ref IN ("
                + inRows() + ") ORDER BY created, rowid", NONE, TEXT)) {
            result.add((String) row[0]);
        }
        return result;
    }

    /// A query for the references in all rows. A row's column has no index, so
    /// asking for each file would read the tables as often as there are files;
    /// SQLite reads this one once.
    private String inRows() {
        StringBuilder query = new StringBuilder();
        for (EntityModel<?> model : models.values()) {
            for (String column : columns(model)) {
                query.append(query.length() == 0 ? "" : " UNION ALL ").append("SELECT ").append(column)
                        .append(" FROM ").append(sql.quote(model.table())).append(" WHERE ").append(column)
                        .append(" <> ''");
            }
        }
        return query.length() == 0 ? "SELECT ''" : query.toString();
    }

    // ------------------------------------------------------------ receiving

    /// A file some row refers to that is not here, or null.
    public String nextDownload(Collection<String> skip) throws IOException {
        for (EntityModel<?> model : models.values()) {
            for (String column : columns(model)) {
                // Few at a time: there can be thousands, and the first will do.
                int from = 0;
                boolean more = true;
                while (more) {
                    List<Object[]> some = sql.query("SELECT DISTINCT t." + column + " FROM " + sql.quote(model.table())
                            + " t LEFT JOIN cn1_sync_file f ON f.ref = t." + column + " WHERE t." + column
                            + " <> '' AND (f.ref IS NULL OR f.state = " + COMING + ")"
                            + sql.limit(LOOK, from), NONE, TEXT);
                    more = some.size() == LOOK;
                    from += LOOK;
                    for (Object[] row : some) {
                        String ref = (String) row[0];
                        if (!skip.contains(ref) && SyncCodec.fileSize(ref) > 0) {
                            return ref;
                        }
                    }
                }
            }
        }
        return null;
    }

    /// Stores a part that begins at `at`, unless this device's copy does not end
    /// there: then something else added to it meanwhile. False when the file is
    /// complete and not what its reference says, or longer: it is dropped then. An
    /// empty part is false as well, and leaves what is there.
    public boolean receive(String ref, long at, byte[] content) throws IOException {
        long size = SyncCodec.fileSize(ref);
        long have = have(ref);
        if (isHere(ref)) {
            return true;
        }
        if (content.length == 0) {
            return false;
        }
        if (at != have) {
            return true;
        }
        if (size < 1 || have + content.length > size) {
            forget(ref);
            return false;
        }
        sql.begin();
        boolean good = true;
        boolean done = false;
        try {
            if (have == 0) {
                // Its parts, which an attempt to keep it here can have left.
                sql.execute("DELETE FROM cn1_sync_part WHERE ref = ?", new Object[] {ref});
                sql.execute("DELETE FROM cn1_sync_file WHERE ref = ?", new Object[] {ref});
                file(ref, size, content.length, COMING);
            }
            part(ref, have, content);
            have += content.length;
            if (have == size) {
                Hash hash = Hash.create(Hash.SHA256);
                for (long start : starts(ref)) {
                    hash.update(content(ref, start));
                }
                good = ref.startsWith(Hash.toHex(hash.digest()));
            }
            // Where it came from, there is all of it.
            sql.execute("UPDATE cn1_sync_file SET have = ?, sent = size, state = ? WHERE ref = ?",
                    new Object[] {Long.valueOf(have), Long.valueOf(have == size ? SENT : COMING), ref});
            if (!good) {
                forget(ref);
            }
            sql.commit();
            done = true;
        } finally {
            if (!done && sql.isTransactionActive()) {
                sql.rollback();
            }
        }
        return good;
    }

    /// Lets go of a file the server has, so that it can be read again.
    public void forgetSent(String ref) throws IOException {
        // One that a row referred to again is offered once more, although the
        // server had all of it.
        if (state(ref) == SENT || !sql.query("SELECT 1 FROM cn1_sync_file WHERE ref = ? AND state = " + NEW
                + " AND sent = size", new Object[] {ref}, NUMBER).isEmpty()) {
            forget(ref);
        }
    }

    private void forget(String ref) throws IOException {
        boolean mine = !sql.isTransactionActive();
        if (mine) {
            sql.begin();
        }
        boolean done = false;
        try {
            sql.execute("DELETE FROM cn1_sync_part WHERE ref = ?", new Object[] {ref});
            sql.execute("DELETE FROM cn1_sync_file WHERE ref = ?", new Object[] {ref});
            if (mine) {
                sql.commit();
            }
            done = true;
        } finally {
            if (mine && !done && sql.isTransactionActive()) {
                sql.rollback();
            }
        }
    }

    /// Drops the files that an earlier call, before `time`, found without a row that
    /// refers to them, and that nothing here speaks of now: no row, no edit waiting
    /// and no conflict.
    public void collect(long time) throws IOException {
        String rows = inRows();
        sql.execute("UPDATE cn1_sync_file SET unused = NULL WHERE unused IS NOT NULL AND ref IN (" + rows + ")", NONE);
        sql.execute("UPDATE cn1_sync_file SET unused = ? WHERE unused IS NULL AND ref NOT IN (" + rows + ")",
                new Object[] {Long.valueOf(System.currentTimeMillis())});
        for (Object[] row : sql.query("SELECT ref FROM cn1_sync_file WHERE unused < ?",
                new Object[] {Long.valueOf(time)}, TEXT)) {
            String ref = (String) row[0];
            String like = "%" + ref + "%";
            if (sql.query("SELECT 1 FROM cn1_sync_op WHERE now LIKE ? OR was LIKE ? UNION ALL"
                    + " SELECT 1 FROM cn1_sync_conflict WHERE device LIKE ? OR server LIKE ? OR content LIKE ?"
                    + " UNION ALL SELECT 1 FROM cn1_sync_shadow WHERE content LIKE ?",
                    new Object[] {like, like, like, like, like, like}, NUMBER).isEmpty()) {
                forget(ref);
            }
        }
    }
}
