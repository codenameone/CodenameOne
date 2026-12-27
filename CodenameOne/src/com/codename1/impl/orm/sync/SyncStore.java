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
import com.codename1.impl.orm.Relationship;
import com.codename1.impl.orm.RowChange;
import com.codename1.impl.orm.SqlAccess;
import com.codename1.orm.session.Identifier;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/// What a device knows about sync, in its own database: the edits the server has
/// not confirmed, how far each scope was read, and what needs the user.
///
/// The entity tables always show the server's rows WITH the device's edits on
/// top. While a row has an unconfirmed edit the server's version of it is kept
/// in `cn1_sync_shadow`, so a newer version can come in underneath: the row
/// becomes that version with the edits applied again.
///
/// Rows are written here with plain statements and not through a session: they
/// are not edits, so they must not be journaled, counted as a new version or
/// seen by lifecycle callbacks.
///
/// This class neither connects nor waits. A caller sends what [#request]
/// answers and hands the reply to [#apply], a few rows at a time. It works on
/// a device's SQLite only.
///
/// @hidden
public final class SyncStore {
    private static final Object[] NONE = new Object[0];
    private static final int[] TEXT = {Attribute.TEXT};
    private static final int[] NUMBER = {Attribute.BIGINT};
    private static final int[] TEXT2 = {Attribute.TEXT, Attribute.TEXT};
    private static final int MAX_REQUEST = 512 * 1024;
    /// A server reads requests of up to 8 MB. One transaction cannot be cut.
    private static final int MAX_TRANSACTION = 6 * 1024 * 1024;
    private static final String TOO_LARGE = "This change is too large to be sent.";
    /// How many rows that were here before their entity was synced go into one
    /// transaction.
    private static final int FOUND_ROWS = 50;
    private static final int FOUND_BYTES = 256 * 1024;

    private final SqlAccess sql;
    private final Map<String, EntityModel<?>> models;
    private final Set<String> changed = new LinkedHashSet<String>();

    public SyncStore(SqlAccess sql, Map<String, EntityModel<?>> models) {
        this.sql = sql;
        this.models = models;
    }

    private void createTables() throws IOException {
        if (!sql.query("SELECT name FROM sqlite_master WHERE name = 'cn1_sync_conflict'", NONE, TEXT).isEmpty()) {
            return;
        }
        String[] tables = {
            "cn1_sync_state (name TEXT PRIMARY KEY NOT NULL, value TEXT)",
            // seq is how far the scope was read; started where its log ended
            // when it was first read. After a reset every row is read again
            // under a new gen, and rows left with an older one are gone.
            "cn1_sync_cursor (scope TEXT PRIMARY KEY NOT NULL, seq INTEGER NOT NULL, started INTEGER NOT NULL,"
                + " gen INTEGER NOT NULL, sweep INTEGER NOT NULL)",
            "cn1_sync_member (scope TEXT NOT NULL, entity TEXT NOT NULL, row_key TEXT NOT NULL, gen INTEGER NOT NULL,"
                + " PRIMARY KEY (entity, row_key, scope))",
            "cn1_sync_tx (id INTEGER PRIMARY KEY AUTOINCREMENT, uid TEXT NOT NULL, created INTEGER NOT NULL,"
                + " refused INTEGER NOT NULL, reason TEXT)",
            "cn1_sync_op (id INTEGER PRIMARY KEY AUTOINCREMENT, tx INTEGER NOT NULL, entity TEXT NOT NULL,"
                + " row_key TEXT NOT NULL, was TEXT, now TEXT)",
            // Outcomes received, until the server knows they were.
            "cn1_sync_seen (uid TEXT PRIMARY KEY NOT NULL)",
            // want asks the server for the row again.
            "cn1_sync_shadow (entity TEXT NOT NULL, row_key TEXT NOT NULL, content TEXT, want INTEGER NOT NULL,"
                + " PRIMARY KEY (entity, row_key))",
            "cn1_sync_conflict (id INTEGER PRIMARY KEY AUTOINCREMENT, entity TEXT NOT NULL, row_key TEXT NOT NULL,"
                + " kind TEXT NOT NULL, field TEXT, base TEXT, device TEXT, server TEXT, won TEXT, content TEXT,"
                + " found INTEGER NOT NULL)"
        };
        // The conflict table is last: when it is there, all of them are.
        for (String table : tables) {
            sql.execute("CREATE TABLE IF NOT EXISTS " + table, NONE);
            if (table.startsWith("cn1_sync_op ")) {
                sql.execute("CREATE INDEX IF NOT EXISTS cn1_sync_op_row ON cn1_sync_op (entity, row_key)", NONE);
                sql.execute("CREATE INDEX IF NOT EXISTS cn1_sync_op_tx ON cn1_sync_op (tx)", NONE);
            } else if (table.startsWith("cn1_sync_member ")) {
                sql.execute("CREATE INDEX IF NOT EXISTS cn1_sync_member_scope ON cn1_sync_member (scope, gen)", NONE);
            }
        }
    }

    /// Whether the server has said whose data this is. From then on every
    /// request names that user, and the server refuses one that arrives with
    /// the sign-in of somebody else.
    public boolean isBound() throws IOException {
        return state("user") != null;
    }

    /// Prepares the database for `account`. A database belongs to one account:
    /// another one would send the first one's edits as its own.
    public void open(String account) throws IOException {
        sql.beginReplica();
        boolean done = false;
        try {
            createTables();
            String owner = state("account");
            if (owner != null && !owner.equals(account)) {
                throw new IOException("This database holds the data of another account. Open one database per account");
            }
            state("account", account);
            // A build with other fields has columns no pull has filled yet.
            String signature = SyncCodec.signature(models);
            if (!signature.equals(state("fields"))) {
                sql.execute("UPDATE cn1_sync_cursor SET seq = 0, started = 0, gen = gen + 1, sweep = 1", NONE);
                state("fields", signature);
            }
            Set<String> visited = new HashSet<String>();
            for (EntityModel<?> model : models.values()) {
                queueStored(model, visited);
            }
            sql.commit();
            done = true;
        } finally {
            if (!done) {
                rollback();
            }
        }
    }

    /// Queues the rows an entity had before it was synced: the server cannot know
    /// them. Those written since are in the queue already. What a row refers to
    /// goes before it, since the server takes no reference to a row it lacks.
    private void queueStored(EntityModel<?> model, Set<String> visited) throws IOException {
        if (model == null || model.syncName() == null || !visited.add(model.syncName())
                || state("synced " + model.syncName()) != null) {
            return;
        }
        for (Relationship relation : model.relationships()) {
            if (relation.column >= 0) {
                queueStored(models.get(relation.target.getName()), visited);
            }
        }
        state("synced " + model.syncName(), "1");
        if (sql.describe(model.table()).isEmpty()) {
            return;
        }
        int[] ids = model.idIndexes();
        int[] kinds = new int[ids.length];
        StringBuilder columns = new StringBuilder();
        for (int i = 0; i < ids.length; i++) {
            columns.append(i == 0 ? "" : ", ").append(sql.quote(model.attributes()[ids[i]].column));
            kinds[i] = model.attributes()[ids[i]].kind;
        }
        Set<String> keys = new LinkedHashSet<String>();
        for (Object[] id : sql.query("SELECT " + columns + " FROM " + sql.quote(model.table()), NONE, kinds)) {
            String key = SyncCodec.key(model, id.length == 1 ? id[0] : Identifier.of(id));
            if (count("COUNT(*) FROM cn1_sync_op WHERE entity = ? AND row_key = ?", model.syncName(), key) == 0
                    && count("COUNT(*) FROM cn1_sync_member WHERE entity = ? AND row_key = ?", model.syncName(),
                        key) == 0) {
                keys.add(key);
            }
        }
        List<Edit> edits = new ArrayList<Edit>();
        long size = 0;
        while (!keys.isEmpty()) {
            int before = keys.size();
            for (String key : new ArrayList<String>(keys)) {
                Map<String, String> row = read(model, key);
                if (refersTo(model, key, row, keys)) {
                    continue;
                }
                Edit edit = new Edit(model, key, null, row);
                if (!edits.isEmpty() && (edits.size() == FOUND_ROWS || size + edit.bytes() > FOUND_BYTES)) {
                    record(edits);
                    edits.clear();
                    size = 0;
                }
                edits.add(edit);
                size += edit.bytes();
                keys.remove(key);
            }
            if (keys.size() == before) {
                // They refer to each other in a circle, so no order is right.
                for (String key : keys) {
                    edits.add(new Edit(model, key, null, read(model, key)));
                }
                keys.clear();
            }
        }
        if (!edits.isEmpty()) {
            record(edits);
        }
    }

    /// Whether a row refers to another one of its own entity among `keys`.
    private static boolean refersTo(EntityModel<?> model, String key, Map<String, String> row, Set<String> keys)
            throws IOException {
        for (Relationship relation : model.relationships()) {
            if (relation.column < 0 || relation.target != model.type()) {
                continue;
            }
            Object[] id = new Object[model.idIndexes().length];
            boolean whole = true;
            for (int part = 0; part < id.length; part++) {
                Attribute column = model.attributes()[relation.column + part];
                id[part] = SyncCodec.decode(column, row.get(column.field));
                whole &= id[part] != null;
            }
            if (whole) {
                String other = SyncCodec.key(model, id.length == 1 ? id[0] : Identifier.of(id));
                if (!other.equals(key) && keys.contains(other)) {
                    return true;
                }
            }
        }
        return false;
    }

    private void rollback() throws IOException {
        if (sql.isTransactionActive()) {
            sql.rollback();
        }
    }

    private String state(String name) throws IOException {
        List<Object[]> rows = sql.query("SELECT value FROM cn1_sync_state WHERE name = ?", new Object[] {name}, TEXT);
        return rows.isEmpty() ? null : (String) rows.get(0)[0];
    }

    private void state(String name, String value) throws IOException {
        sql.execute("INSERT OR REPLACE INTO cn1_sync_state (name, value) VALUES (?, ?)", new Object[] {name, value});
    }

    private long count(String query, Object... parameters) throws IOException {
        List<Object[]> rows = sql.query("SELECT " + query, parameters, NUMBER);
        return rows.isEmpty() ? 0 : number(rows.get(0)[0]);
    }

    private static long number(Object value) {
        return value instanceof Number ? ((Number) value).longValue() : 0;
    }

    // ------------------------------------------------------------- journal

    /// Records one local transaction. Called inside it.
    public void journal(List<RowChange> changes) throws IOException {
        Map<String, Edit> edits = new LinkedHashMap<String, Edit>();
        for (RowChange change : changes) {
            String key = SyncCodec.key(change.model, change.key());
            Edit edit = edits.get(change.model.syncName() + "|" + key);
            Map<String, String> now = change.after == null ? null : SyncCodec.row(change.model, change.after);
            if (edit == null) {
                edit = new Edit(change.model, key,
                        change.before == null ? null : SyncCodec.row(change.model, change.before), now);
                edits.put(change.model.syncName() + "|" + key, edit);
            } else {
                edit.now = now;
            }
        }
        List<Edit> kept = new ArrayList<Edit>();
        for (Edit edit : edits.values()) {
            if (!edit.isEmpty()) {
                kept.add(edit);
            }
        }
        if (!kept.isEmpty()) {
            createTables();
            record(kept);
        }
    }

    /// Queues edits whose `was` holds the whole row.
    private void record(List<Edit> edits) throws IOException {
        long tx = sql.insert("INSERT INTO cn1_sync_tx (uid, created, refused) VALUES (?, ?, 0)",
                new Object[] {sql.nextIdentifier(1, null, Attribute.TEXT), Long.valueOf(System.currentTimeMillis())},
                "id");
        for (Edit edit : edits) {
            if (count("COUNT(*) FROM cn1_sync_op WHERE entity = ? AND row_key = ?", edit.model.syncName(),
                    edit.key) == 0) {
                shadow(edit.model, edit.key, edit.was, false);
            }
            edit.trim();
            add(tx, edit);
            files(edit);
        }
    }

    /// A file an edit refers to is offered to the server again.
    private void files(Edit edit) throws IOException {
        FileStore files = null;
        for (int i = 0; edit.now != null && i < edit.model.attributes().length; i++) {
            String ref = edit.model.syncFile(i) ? edit.now.get(edit.model.attributes()[i].field) : null;
            if (ref != null) {
                if (files == null) {
                    files = new FileStore(sql, models);
                    files.open();
                }
                files.referred(ref);
            }
        }
    }

    private void add(long tx, Edit edit) throws IOException {
        sql.execute("INSERT INTO cn1_sync_op (tx, entity, row_key, was, now) VALUES (?, ?, ?, ?, ?)",
                new Object[] {Long.valueOf(tx), edit.name, edit.key, pack(edit.was), pack(edit.now)});
    }

    private void shadow(EntityModel<?> model, String key, Map<String, String> row, boolean want) throws IOException {
        sql.execute("INSERT OR REPLACE INTO cn1_sync_shadow (entity, row_key, content, want) VALUES (?, ?, ?, ?)",
                new Object[] {model.syncName(), key, pack(row), Long.valueOf(want ? 1 : 0)});
    }

    // ------------------------------------------------------------- request

    /// What to send: up to `transactions` edits that wait for nothing, and how
    /// far each scope was read.
    public Map<String, Object> request(int transactions, int rows) throws IOException {
        Map<String, Object> request = new LinkedHashMap<String, Object>();
        String user = state("user");
        if (user != null) {
            request.put("user", user);
        }
        Map<String, Object> scopes = new LinkedHashMap<String, Object>();
        for (Object[] row : sql.query("SELECT scope, seq, started FROM cn1_sync_cursor", NONE,
                new int[] {Attribute.TEXT, Attribute.BIGINT, Attribute.BIGINT})) {
            Map<String, Object> cursor = new LinkedHashMap<String, Object>();
            cursor.put("seq", String.valueOf(row[1]));
            cursor.put("from", String.valueOf(row[2]));
            scopes.put((String) row[0], cursor);
        }
        request.put("scopes", scopes);
        List<Object> push = new ArrayList<Object>();
        long size = 0;
        for (Tx tx : transactions()) {
            if (tx.refused || tx.waits) {
                continue;
            }
            Map<String, Object> item = new LinkedHashMap<String, Object>();
            List<Object> ops = new ArrayList<Object>();
            long bytes = 0;
            for (Edit edit : edits("tx = ?", Long.valueOf(tx.id))) {
                Map<String, Object> op = new LinkedHashMap<String, Object>();
                op.put("e", edit.name);
                op.put("k", edit.key);
                op.put("b", edit.was);
                op.put("a", edit.now);
                ops.add(op);
                bytes += edit.bytes();
            }
            if (bytes > MAX_TRANSACTION) {
                // It would keep everything behind it from ever being sent.
                tooLarge(tx.uid);
                return request(transactions, rows);
            }
            size += bytes;
            // At least one goes, however big it is.
            if (!push.isEmpty() && (push.size() >= transactions || size > MAX_REQUEST)) {
                break;
            }
            item.put("id", tx.uid);
            item.put("ops", ops);
            push.add(item);
        }
        request.put("push", push);
        List<Object> want = new ArrayList<Object>();
        for (Object[] row : sql.query("SELECT entity, row_key FROM cn1_sync_shadow WHERE want = 1 LIMIT 200", NONE,
                TEXT2)) {
            Map<String, Object> item = new LinkedHashMap<String, Object>();
            item.put("e", row[0]);
            item.put("k", row[1]);
            want.add(item);
        }
        request.put("want", want);
        List<Object> seen = new ArrayList<Object>();
        for (Object[] row : sql.query("SELECT uid FROM cn1_sync_seen LIMIT 200", NONE, TEXT)) {
            seen.add(row[0]);
        }
        request.put("seen", seen);
        request.put("limit", String.valueOf(rows));
        return request;
    }

    /// Gives a transaction that no request can hold to the user, as if the server
    /// had refused it.
    public void tooLarge(String uid) throws IOException {
        sql.execute("UPDATE cn1_sync_tx SET refused = 1, reason = ? WHERE uid = ?", new Object[] {TOO_LARGE, uid});
    }

    /// Every unconfirmed transaction in order. One that touches a row a refused
    /// one changed waits for it, and so does one that touches a row of that.
    private List<Tx> transactions() throws IOException {
        List<Tx> result = new ArrayList<Tx>();
        Map<Object, Tx> byId = new HashMap<Object, Tx>();
        boolean anyRefused = false;
        for (Object[] row : sql.query("SELECT id, uid, refused, reason, created FROM cn1_sync_tx ORDER BY id", NONE,
                new int[] {Attribute.BIGINT, Attribute.TEXT, Attribute.BIGINT, Attribute.TEXT, Attribute.BIGINT})) {
            Tx tx = new Tx(number(row[0]), (String) row[1], number(row[2]) != 0, (String) row[3], number(row[4]));
            anyRefused |= tx.refused;
            result.add(tx);
            byId.put(row[0], tx);
        }
        if (!anyRefused) {
            return result;
        }
        for (Object[] row : sql.query("SELECT tx, entity, row_key FROM cn1_sync_op ORDER BY tx, id", NONE,
                new int[] {Attribute.BIGINT, Attribute.TEXT, Attribute.TEXT})) {
            Tx tx = byId.get(row[0]);
            if (tx != null) {
                tx.rows.add(row[1] + "|" + row[2]);
            }
        }
        Set<String> blocked = new HashSet<String>();
        for (Tx tx : result) {
            tx.waits = !tx.refused && intersects(tx.rows, blocked);
            if (tx.refused || tx.waits) {
                blocked.addAll(tx.rows);
            }
        }
        return result;
    }

    private static boolean intersects(Set<String> a, Set<String> b) {
        for (String item : a) {
            if (b.contains(item)) {
                return true;
            }
        }
        return false;
    }

    private List<Edit> edits(String where, Object... parameters) throws IOException {
        List<Edit> result = new ArrayList<Edit>();
        for (Object[] row : sql.query("SELECT id, entity, row_key, was, now, tx FROM cn1_sync_op WHERE " + where
                + " ORDER BY tx, id", parameters, new int[] {Attribute.BIGINT, Attribute.TEXT, Attribute.TEXT,
                    Attribute.TEXT, Attribute.TEXT, Attribute.BIGINT})) {
            Edit edit = new Edit(SyncCodec.named(models, (String) row[1]), (String) row[2], unpack((String) row[3]),
                    unpack((String) row[4]));
            edit.id = number(row[0]);
            edit.tx = number(row[5]);
            edit.name = (String) row[1];
            result.add(edit);
        }
        return result;
    }

    // --------------------------------------------------------------- apply

    /// The reply of the server, cut into steps.
    public static final class Reply {
        private final List<Object[]> steps = new ArrayList<Object[]>();
        private int next;
        private final boolean more;
        private boolean retry;

        /// Reads a reply. The steps of a scope come after all rows, so that a
        /// row that moved to another scope is not removed in between.
        public Reply(Map<?, ?> reply) {
            if (reply.get("user") != null) {
                steps.add(new Object[] {"user", reply});
            }
            for (Object result : list(reply.get("results"))) {
                steps.add(new Object[] {"result", map(result)});
                retry |= "retry".equals(map(result).get("status"));
            }
            if (reply.get("seen") != null) {
                steps.add(new Object[] {"seen", reply});
            }
            for (Object row : list(reply.get("wanted"))) {
                steps.add(new Object[] {"row", map(row)});
            }
            Map<?, ?> scopes = map(reply.get("scopes"));
            for (Map.Entry<?, ?> scope : scopes.entrySet()) {
                steps.add(new Object[] {"begin", map(scope.getValue()), scope.getKey()});
            }
            for (Object row : list(reply.get("rows"))) {
                steps.add(new Object[] {"row", map(row)});
            }
            for (Map.Entry<?, ?> scope : scopes.entrySet()) {
                steps.add(new Object[] {"end", map(scope.getValue()), scope.getKey()});
            }
            if (reply.get("scopes") != null) {
                steps.add(new Object[] {"drop", scopes});
            }
            more = reply.get("more") != null;
        }

        /// Whether the server has more rows to send.
        public boolean isMore() {
            return more;
        }

        /// Whether the server could not store an edit now and wants it again later.
        public boolean isRetry() {
            return retry;
        }

        public boolean isDone() {
            return next >= steps.size();
        }
    }

    /// Applies the next steps of a reply in one transaction, about `rows` rows
    /// of it. Stopping between two calls, for good even, loses nothing: how far
    /// a scope was read is stored after its rows.
    public void apply(Reply reply, int rows) throws IOException {
        int left = rows;
        int next = reply.next;
        sql.beginReplica();
        boolean done = false;
        try {
            while (left > 0 && next < reply.steps.size()) {
                Object[] step = reply.steps.get(next);
                String kind = (String) step[0];
                Map<?, ?> content = (Map<?, ?>) step[1];
                if ("result".equals(kind)) {
                    left -= result(content);
                } else if ("row".equals(kind)) {
                    pulled(content);
                    left--;
                } else if ("user".equals(kind)) {
                    state("user", String.valueOf(content.get("user")));
                } else if ("seen".equals(kind)) {
                    for (Object uid : list(content.get("seen"))) {
                        sql.execute("DELETE FROM cn1_sync_seen WHERE uid = ?", new Object[] {String.valueOf(uid)});
                    }
                } else if ("begin".equals(kind)) {
                    begin((String) step[2], content);
                } else {
                    int swept = "end".equals(kind) ? end((String) step[2], content, left) : drop(content, left);
                    left -= swept;
                    if (left <= 0) {
                        // Maybe not finished; asked again with a new allowance.
                        break;
                    }
                }
                next++;
            }
            sql.commit();
            done = true;
            reply.next = next;
        } finally {
            if (!done) {
                rollback();
            }
        }
    }

    private int result(Map<?, ?> result) throws IOException {
        List<Object[]> found = sql.query("SELECT id FROM cn1_sync_tx WHERE uid = ?",
                new Object[] {String.valueOf(result.get("id"))}, NUMBER);
        if (found.isEmpty()) {
            return 1;
        }
        Object tx = found.get(0)[0];
        if ("refused".equals(result.get("status"))) {
            sql.execute("UPDATE cn1_sync_tx SET refused = 1, reason = ? WHERE id = ?",
                    new Object[] {text(result.get("reason")), tx});
            seen(result);
            return 1;
        }
        if (!"ok".equals(result.get("status"))) {
            return 1;
        }
        List<Edit> sent = edits("tx = ?", tx);
        sql.execute("DELETE FROM cn1_sync_op WHERE tx = ?", new Object[] {tx});
        sql.execute("DELETE FROM cn1_sync_tx WHERE id = ?", new Object[] {tx});
        seen(result);
        for (Object item : list(result.get("conflicts"))) {
            Map<?, ?> conflict = map(item);
            Map<String, String> content = row(conflict.get("row"));
            String edited = text(conflict.get("device"));
            EntityModel<?> model = SyncCodec.named(models, text(conflict.get("e")));
            if (content != null && model != null) {
                // The server knows the fields that were sent. Here the row is
                // still whole, until the step after this one removes it.
                // It is already gone when an earlier edit to it met the same,
                // but then the edit has the whole row, see keepWhole.
                Map<String, String> whole = read(model, required(conflict.get("k")));
                for (Edit edit : sent) {
                    if (edit.was != null && edit.model == model //NOPMD CompareObjectsWithEquals - one model each
                            && edit.key.equals(conflict.get("k"))) {
                        edited = pack(edit.now);
                        whole = whole == null ? new LinkedHashMap<String, String>(edit.was) : whole;
                    }
                }
                if (whole != null) {
                    whole.putAll(content);
                    content = whole;
                }
            }
            sql.execute("INSERT INTO cn1_sync_conflict (entity, row_key, kind, field, base, device, server, won,"
                    + " content, found) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                    new Object[] {text(conflict.get("e")), text(conflict.get("k")), text(conflict.get("kind")),
                        text(conflict.get("f")), text(conflict.get("base")), edited,
                        text(conflict.get("server")), text(conflict.get("won")), pack(content),
                        Long.valueOf(System.currentTimeMillis())});
        }
        int rows = 0;
        for (Object item : list(result.get("rows"))) {
            pulled(map(item));
            rows++;
        }
        return rows == 0 ? 1 : rows;
    }

    private void seen(Map<?, ?> result) throws IOException {
        sql.execute("INSERT OR IGNORE INTO cn1_sync_seen (uid) VALUES (?)", new Object[] {text(result.get("id"))});
    }

    private void pulled(Map<?, ?> row) throws IOException {
        EntityModel<?> model = SyncCodec.named(models, text(row.get("e")));
        if (model == null) {
            // From a newer server; this build has no table for it. A build that
            // does reads everything again, see open.
            sql.execute("UPDATE cn1_sync_shadow SET want = 0 WHERE entity = ? AND row_key = ?",
                    new Object[] {text(row.get("e")), text(row.get("k"))});
            return;
        }
        String key = required(row.get("k"));
        String scope = text(row.get("s"));
        Map<String, String> content = row(row.get("r"));
        if (scope != null && content == null) {
            leave(scope, model.syncName(), key);
            return;
        }
        if (scope != null) {
            join(scope, model.syncName(), key);
        }
        for (Object through : list(row.get("in"))) {
            join(String.valueOf(through), model.syncName(), key);
        }
        serverRow(model, key, content);
    }

    /// Notes that a row is here because of a scope. One that was not read yet has
    /// no cursor, and its first reading sweeps what it does not find again.
    private void join(String scope, String entity, String key) throws IOException {
        sql.execute("INSERT OR REPLACE INTO cn1_sync_member (scope, entity, row_key, gen) VALUES (?, ?, ?,"
                + " COALESCE((SELECT gen FROM cn1_sync_cursor WHERE scope = ?), 0))",
                new Object[] {scope, entity, key, scope});
    }

    /// Takes a row out of a scope, and off the device when it was the last one.
    private void leave(String scope, String entity, String key) throws IOException {
        sql.execute("DELETE FROM cn1_sync_member WHERE entity = ? AND row_key = ? AND scope = ?",
                new Object[] {entity, key, scope});
        EntityModel<?> model = SyncCodec.named(models, entity);
        if (model != null && count("COUNT(*) FROM cn1_sync_member WHERE entity = ? AND row_key = ?", entity,
                key) == 0) {
            serverRow(model, key, null);
        }
    }

    private void begin(String scope, Map<?, ?> cursor) throws IOException {
        boolean known = count("COUNT(*) FROM cn1_sync_cursor WHERE scope = ?", scope) != 0;
        if (!known) {
            sql.execute("INSERT INTO cn1_sync_cursor (scope, seq, started, gen, sweep) VALUES (?, 0, ?, 1, 1)",
                    new Object[] {scope, Long.valueOf(longOf(cursor.get("from")))});
        } else if (cursor.get("reset") != null) {
            sql.execute("UPDATE cn1_sync_cursor SET seq = 0, started = ?, gen = gen + 1, sweep = 1 WHERE scope = ?",
                    new Object[] {Long.valueOf(longOf(cursor.get("from"))), scope});
        }
    }

    private int end(String scope, Map<?, ?> cursor, int limit) throws IOException {
        int swept = 0;
        if (cursor.get("more") == null
                && count("sweep FROM cn1_sync_cursor WHERE scope = ?", scope) != 0) {
            swept = sweep("scope = ? AND gen < (SELECT gen FROM cn1_sync_cursor WHERE scope = ?)", limit, scope,
                    scope);
            if (swept >= limit) {
                return swept;
            }
            sql.execute("UPDATE cn1_sync_cursor SET sweep = 0 WHERE scope = ?", new Object[] {scope});
        }
        sql.execute("UPDATE cn1_sync_cursor SET seq = ?, started = ? WHERE scope = ?",
                new Object[] {Long.valueOf(longOf(cursor.get("seq"))), Long.valueOf(longOf(cursor.get("from"))),
                    scope});
        return swept;
    }

    /// Removes the scopes the user no longer reads, also one of which a row came
    /// by name and whose own log was never begun.
    private int drop(Map<?, ?> scopes, int limit) throws IOException {
        int swept = 0;
        for (Object[] row : sql.query("SELECT scope FROM cn1_sync_cursor UNION SELECT scope FROM"
                + " cn1_sync_member", NONE, TEXT)) {
            if (scopes.containsKey(row[0])) {
                continue;
            }
            swept += sweep("scope = ?", limit - swept, row[0]);
            if (swept >= limit) {
                return swept;
            }
            sql.execute("DELETE FROM cn1_sync_cursor WHERE scope = ?", new Object[] {row[0]});
        }
        return swept;
    }

    private int sweep(String where, int limit, Object... parameters) throws IOException {
        int swept = 0;
        for (Object[] member : sql.query("SELECT scope, entity, row_key FROM cn1_sync_member WHERE " + where
                + " LIMIT " + limit, parameters, new int[] {Attribute.TEXT, Attribute.TEXT, Attribute.TEXT})) {
            leave((String) member[0], (String) member[1], (String) member[2]);
            swept++;
        }
        return swept;
    }

    // ---------------------------------------------------------------- rows

    /// Takes the server's version of a row, null for none, under the edits the
    /// server has not confirmed.
    private void serverRow(EntityModel<?> model, String key, Map<String, String> row) throws IOException {
        List<Edit> edits = edits("entity = ? AND row_key = ?", model.syncName(), key);
        if (row == null && !edits.isEmpty()) {
            keepWhole(model, key, edits);
        }
        Map<String, String> view = row;
        for (Edit edit : edits) {
            view = edit.over(view);
        }
        boolean stored = store(model, key, view);
        if (!edits.isEmpty() || !stored) {
            shadow(model, key, row, !stored);
        } else {
            sql.execute("DELETE FROM cn1_sync_shadow WHERE entity = ? AND row_key = ?",
                    new Object[] {model.syncName(), key});
        }
    }

    /// The server has no such row any more, and it is about to go from here. The
    /// edits to it take the whole row along, which will be in their conflicts.
    private void keepWhole(EntityModel<?> model, String key, List<Edit> edits) throws IOException {
        List<Object[]> rows = sql.query("SELECT content FROM cn1_sync_shadow WHERE entity = ? AND row_key = ?",
                new Object[] {model.syncName(), key}, TEXT);
        Map<String, String> last = rows.isEmpty() ? null : unpack((String) rows.get(0)[0]);
        for (Edit edit : edits) {
            if (last == null || edit.was == null || edit.now == null) {
                return;
            }
            Map<String, String> next = edit.over(last);
            last.putAll(edit.was);
            sql.execute("UPDATE cn1_sync_op SET was = ? WHERE id = ?",
                    new Object[] {pack(last), Long.valueOf(edit.id)});
            last = next;
        }
    }

    /// Writes a row, or removes it for null. False when a unique index of this
    /// device's table does not allow it: two rows traded a value and the other is
    /// still to come, or an edit made here has taken it. The old version then
    /// goes, which lets the other row in, and this one is asked for again.
    ///
    /// A row with a value this build cannot hold is removed as well, but not asked
    /// for: it would come the same. A build with other fields reads all rows again.
    private boolean store(EntityModel<?> model, String key, Map<String, String> row) throws IOException {
        Attribute[] attributes = model.attributes();
        StringBuilder where = new StringBuilder(" WHERE ");
        int[] ids = model.idIndexes();
        for (int i = 0; i < ids.length; i++) {
            where.append(i == 0 ? "" : " AND ").append(sql.quote(attributes[ids[i]].column)).append(" = ?");
        }
        Object[] id = SyncCodec.keyValues(model, key);
        String table = sql.quote(model.table());
        changed.add(model.type().getName());
        if (row == null) {
            sql.execute("DELETE FROM " + table + where, id);
            return true;
        }
        boolean exists = count("COUNT(*) FROM " + table + where, id) != 0;
        StringBuilder names = new StringBuilder();
        StringBuilder marks = new StringBuilder();
        List<Object> values = new ArrayList<Object>();
        for (int i = 0; i < attributes.length; i++) {
            boolean travels = SyncCodec.travels(model, i) && row.containsKey(attributes[i].field);
            if (exists && (!travels || attributes[i].id)) {
                continue;
            }
            Object value = null;
            try {
                value = travels ? SyncCodec.decode(attributes[i], row.get(attributes[i].field)) : null;
            } catch (IOException error) {
                sql.execute("DELETE FROM " + table + where, id);
                return true;
            }
            if (attributes[i].id) {
                for (int part = 0; part < ids.length; part++) {
                    value = ids[part] == i ? id[part] : value;
                }
            }
            if (value == null && (!attributes[i].nullable || attributes[i].version)) {
                value = empty(model, i);
                if (value == null) {
                    sql.execute("DELETE FROM " + table + where, id);
                    return true;
                }
            }
            names.append(names.length() == 0 ? "" : ", ").append(sql.quote(attributes[i].column));
            if (exists) {
                names.append(" = ?");
            } else {
                marks.append(marks.length() == 0 ? "?" : ", ?");
            }
            values.add(value);
        }
        if (exists && values.isEmpty()) {
            return true;
        }
        if (exists) {
            for (Object part : id) {
                values.add(part);
            }
        }
        try {
            sql.execute(exists ? "UPDATE " + table + " SET " + names + where
                    : "INSERT INTO " + table + " (" + names + ") VALUES (" + marks + ")", values.toArray());
            return true;
        } catch (IOException error) {
            if (!sql.isTransactionActive() || !isConstraint(error)) {
                throw error;
            }
            sql.execute("DELETE FROM " + table + where, id);
            return false;
        }
    }

    private static boolean isConstraint(IOException error) {
        String message = String.valueOf(error.getMessage());
        return message.indexOf("constraint") >= 0 || message.indexOf("CONSTRAINT") >= 0
                || message.indexOf("UNIQUE") >= 0
                // SQLite before 3.8, which Android 4 has.
                || message.indexOf("not unique") >= 0 || message.indexOf("may not be NULL") >= 0;
    }

    /// What a column that takes no null gets when the server sent no value: what
    /// a new object has there, or else an empty value. Null when there is no
    /// saying: an empty text names no constant of an enum.
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static Object empty(EntityModel model, int index) {
        Attribute attribute = model.attributes()[index];
        Object initial = model.immutable() ? null : model.get(model.create(), index);
        if (initial != null || model.mapping(index).length() > 0) {
            return initial;
        }
        switch (attribute.kind) {
            case Attribute.TEXT:
                return "";
            case Attribute.BLOB:
                return new byte[0];
            case Attribute.REAL:
                return Double.valueOf(0);
            default:
                return Long.valueOf(0);
        }
    }

    /// The row as the device shows it, or null.
    private Map<String, String> read(EntityModel<?> model, String key) throws IOException {
        Attribute[] attributes = model.attributes();
        StringBuilder columns = new StringBuilder();
        int[] kinds = new int[attributes.length];
        for (int i = 0; i < attributes.length; i++) {
            columns.append(i == 0 ? "" : ", ").append(sql.quote(attributes[i].column));
            kinds[i] = attributes[i].kind;
        }
        StringBuilder where = new StringBuilder();
        for (int id : model.idIndexes()) {
            where.append(where.length() == 0 ? "" : " AND ").append(sql.quote(attributes[id].column)).append(" = ?");
        }
        List<Object[]> rows = sql.query("SELECT " + columns + " FROM " + sql.quote(model.table()) + " WHERE " + where,
                SyncCodec.keyValues(model, key), kinds);
        return rows.isEmpty() ? null : SyncCodec.row(model, rows.get(0));
    }

    /// The class names of the entities rows were written of since the last call.
    public List<String> takeChanged() {
        List<String> result = new ArrayList<String>(changed);
        changed.clear();
        return result;
    }

    // ------------------------------------------------- what needs the user

    /// How many transactions wait to be sent or confirmed, refused ones aside.
    public int pending() throws IOException {
        return (int) count("COUNT(*) FROM cn1_sync_tx WHERE refused = 0");
    }

    /// Whether [#request] would send an edit.
    public boolean canPush() throws IOException {
        for (Tx tx : transactions()) {
            if (!tx.refused && !tx.waits) {
                return true;
            }
        }
        return false;
    }

    /// How many rows are to be asked for again.
    public int wanted() throws IOException {
        return (int) count("COUNT(*) FROM cn1_sync_shadow WHERE want = 1");
    }

    /// The transactions the server refused, oldest first, with their edits.
    public List<Tx> refused() throws IOException {
        List<Tx> result = new ArrayList<Tx>();
        for (Tx tx : transactions()) {
            if (tx.refused) {
                tx.edits.addAll(edits("tx = ?", Long.valueOf(tx.id)));
                result.add(tx);
            }
        }
        return result;
    }

    /// Sends a refused transaction again together with the edits that waited for
    /// it, as one: the edit that repairs it is usually among those. Does nothing
    /// for one that is not refused any more.
    public void retry(long id) throws IOException {
        sql.beginReplica();
        boolean done = false;
        try {
            Set<String> rows = new HashSet<String>();
            // Rows of what stays where it is although it follows on these.
            Set<String> held = new HashSet<String>();
            Map<String, Edit> merged = new LinkedHashMap<String, Edit>();
            List<Tx> joined = new ArrayList<Tx>();
            for (Tx tx : transactions()) {
                if (joined.isEmpty() ? tx.id != id || !tx.refused : !intersects(tx.rows, rows)
                        && !intersects(tx.rows, held)) {
                    continue;
                }
                if (!joined.isEmpty() && (tx.refused || intersects(tx.rows, held))) {
                    held.addAll(tx.rows);
                    continue;
                }
                rows.addAll(tx.rows);
                joined.add(tx);
                for (Edit edit : edits("tx = ?", Long.valueOf(tx.id))) {
                    Edit first = merged.get(edit.name + "|" + edit.key);
                    if (first == null) {
                        merged.put(edit.name + "|" + edit.key, edit);
                    } else {
                        first.then(edit);
                    }
                }
            }
            if (!joined.isEmpty()) {
                // It takes the place of the last one: that one may build on
                // edits in between, and none of those builds on it.
                long place = joined.get(joined.size() - 1).id;
                for (Tx tx : joined) {
                    sql.execute("DELETE FROM cn1_sync_op WHERE tx = ?", new Object[] {Long.valueOf(tx.id)});
                    if (tx.id != place) {
                        sql.execute("DELETE FROM cn1_sync_tx WHERE id = ?", new Object[] {Long.valueOf(tx.id)});
                    }
                }
                boolean any = false;
                for (Edit edit : merged.values()) {
                    if (!edit.isEmpty()) {
                        add(place, edit);
                        any = true;
                    } else if (edit.model != null) {
                        refetch(edit.model, edit.key);
                    }
                }
                if (any) {
                    // A new uid, as the content is new.
                    sql.execute("UPDATE cn1_sync_tx SET refused = 0, reason = NULL, uid = ?, created = ? WHERE id = ?",
                            new Object[] {sql.nextIdentifier(1, null, Attribute.TEXT),
                                Long.valueOf(joined.get(0).created), Long.valueOf(place)});
                } else {
                    sql.execute("DELETE FROM cn1_sync_tx WHERE id = ?", new Object[] {Long.valueOf(place)});
                }
            }
            sql.commit();
            done = true;
        } finally {
            if (!done) {
                rollback();
            }
        }
    }

    /// Gives up a refused transaction. Later edits stay, except those to a row
    /// it created.
    public void discard(long id) throws IOException {
        sql.beginReplica();
        boolean done = false;
        try {
            List<Edit> dropped = count("COUNT(*) FROM cn1_sync_tx WHERE refused = 1 AND id = ?", Long.valueOf(id)) == 0
                    ? new ArrayList<Edit>() : edits("tx = ?", Long.valueOf(id));
            if (!dropped.isEmpty()) {
                sql.execute("DELETE FROM cn1_sync_op WHERE tx = ?", new Object[] {Long.valueOf(id)});
                sql.execute("DELETE FROM cn1_sync_tx WHERE id = ?", new Object[] {Long.valueOf(id)});
            }
            for (Edit edit : dropped) {
                if (edit.model == null) {
                    continue;
                }
                rebase(edit);
                refetch(edit.model, edit.key);
            }
            sql.execute("DELETE FROM cn1_sync_tx WHERE NOT EXISTS (SELECT 1 FROM cn1_sync_op WHERE tx ="
                    + " cn1_sync_tx.id)", NONE);
            sql.commit();
            done = true;
        } finally {
            if (!done) {
                rollback();
            }
        }
    }

    /// Makes the edits that followed a dropped one start from what it started
    /// from, or the server would compare them with a value it never had.
    private void rebase(Edit dropped) throws IOException {
        Map<String, String> before = dropped.was == null ? null : new LinkedHashMap<String, String>(dropped.was);
        for (Edit edit : edits("entity = ? AND row_key = ? AND tx > ?", dropped.model.syncName(), dropped.key,
                Long.valueOf(dropped.tx))) {
            if (edit.was == null && dropped.now != null) {
                // The row was deleted and made anew, which builds on nothing.
                break;
            }
            if (before == null) {
                sql.execute("DELETE FROM cn1_sync_op WHERE id = ?", new Object[] {Long.valueOf(edit.id)});
                continue;
            }
            if (edit.was == null) {
                edit.was = new LinkedHashMap<String, String>(before);
            } else {
                for (String field : new ArrayList<String>(edit.was.keySet())) {
                    if (edit.isCounter(field)) {
                        // Every later value has the dropped increment in it.
                        if (dropped.now != null && dropped.now.containsKey(field)) {
                            edit.was.put(field, SyncCodec.add(edit.was.get(field), dropped.now.get(field),
                                    dropped.was.get(field)));
                            if (edit.now != null && edit.now.containsKey(field)) {
                                edit.now.put(field, SyncCodec.add(edit.now.get(field), dropped.now.get(field),
                                        dropped.was.get(field)));
                            }
                        }
                    } else if (before.containsKey(field)) {
                        edit.was.put(field, before.remove(field));
                    }
                }
            }
            sql.execute("UPDATE cn1_sync_op SET was = ?, now = ? WHERE id = ?",
                    new Object[] {pack(edit.was), pack(edit.now), Long.valueOf(edit.id)});
            if (edit.now == null || dropped.now == null) {
                break;
            }
        }
    }

    /// Shows the last known version of a row and asks for the current one.
    private void refetch(EntityModel<?> model, String key) throws IOException {
        List<Object[]> rows = sql.query("SELECT content FROM cn1_sync_shadow WHERE entity = ? AND row_key = ?",
                new Object[] {model.syncName(), key}, TEXT);
        Map<String, String> last = rows.isEmpty() ? null : unpack((String) rows.get(0)[0]);
        serverRow(model, key, last);
        shadow(model, key, last, true);
    }

    /// The recorded conflicts, oldest first.
    public List<Conflict> conflicts() throws IOException {
        List<Conflict> result = new ArrayList<Conflict>();
        for (Object[] row : sql.query("SELECT id, entity, row_key, kind, field, base, device, server, won, content,"
                + " found FROM cn1_sync_conflict ORDER BY id", NONE,
                new int[] {Attribute.BIGINT, Attribute.TEXT, Attribute.TEXT, Attribute.TEXT, Attribute.TEXT,
                    Attribute.TEXT, Attribute.TEXT, Attribute.TEXT, Attribute.TEXT, Attribute.TEXT,
                    Attribute.BIGINT})) {
            Conflict conflict = new Conflict(row, SyncCodec.named(models, (String) row[1]),
                    unpack((String) row[9]));
            if (conflict.model != null) {
                result.add(conflict);
            }
        }
        return result;
    }

    /// Forgets a conflict: what the server has stands.
    public void dismiss(long id) throws IOException {
        sql.execute("DELETE FROM cn1_sync_conflict WHERE id = ?", new Object[] {Long.valueOf(id)});
    }

    /// Makes the device's side of a conflict a new edit.
    public void keepDevice(Conflict conflict) throws IOException {
        sql.beginReplica();
        boolean done = false;
        try {
            if (count("COUNT(*) FROM cn1_sync_conflict WHERE id = ?", Long.valueOf(conflict.id)) == 0) {
                // Settled already; the row may have been edited since.
                sql.commit();
                done = true;
                return;
            }
            Map<String, String> was = read(conflict.model, conflict.key);
            Map<String, String> now;
            if ("changed".equals(conflict.kind)) {
                now = null;
            } else if ("deleted".equals(conflict.kind)) {
                now = conflict.row;
                if (was != null) {
                    // Somebody brought it back already, and may have gone on
                    // from there. Only what was edited here is the device's side.
                    now = new LinkedHashMap<String, String>(was);
                    now.putAll(conflict.edited());
                }
            } else if (was == null) {
                now = null;
            } else {
                now = new LinkedHashMap<String, String>(was);
                now.put(conflict.field, conflict.device);
            }
            Edit edit = new Edit(conflict.model, conflict.key, was, now);
            if (!edit.isEmpty()) {
                List<Edit> edits = new ArrayList<Edit>();
                edits.add(edit);
                record(edits);
                if (!store(conflict.model, conflict.key, now)) {
                    // Its place is taken; it comes back with the server's row.
                    sql.execute("UPDATE cn1_sync_shadow SET want = 1 WHERE entity = ? AND row_key = ?",
                            new Object[] {conflict.model.syncName(), conflict.key});
                }
            }
            sql.execute("DELETE FROM cn1_sync_conflict WHERE id = ?", new Object[] {Long.valueOf(conflict.id)});
            sql.commit();
            done = true;
        } finally {
            if (!done) {
                rollback();
            }
        }
    }

    // --------------------------------------------------------------- values

    private static String text(Object value) {
        return value == null ? null : String.valueOf(value);
    }

    private static long longOf(Object value) throws IOException {
        try {
            return value == null ? 0 : Long.parseLong(String.valueOf(value));
        } catch (NumberFormatException error) {
            throw new IOException("Not a position the server could send: " + value, error);
        }
    }

    private static String required(Object key) throws IOException {
        if (key == null) {
            throw new IOException("The server sent a row without its identifier");
        }
        return String.valueOf(key);
    }

    private static Map<?, ?> map(Object value) {
        return value instanceof Map ? (Map<?, ?>) value : new LinkedHashMap<Object, Object>();
    }

    private static List<?> list(Object value) {
        return value instanceof List ? (List<?>) value : new ArrayList<Object>();
    }

    private static Map<String, String> row(Object value) {
        if (!(value instanceof Map)) {
            return null;
        }
        Map<String, String> result = new LinkedHashMap<String, String>();
        for (Map.Entry<?, ?> entry : ((Map<?, ?>) value).entrySet()) {
            result.put(text(entry.getKey()), text(entry.getValue()));
        }
        return result;
    }

    /// Fields as one text: each name and value behind its length, `-` for null.
    static String pack(Map<String, String> row) {
        if (row == null) {
            return null;
        }
        StringBuilder result = new StringBuilder();
        for (Map.Entry<String, String> field : row.entrySet()) {
            result.append(field.getKey().length()).append(':').append(field.getKey());
            if (field.getValue() == null) {
                result.append('-');
            } else {
                result.append(field.getValue().length()).append(':').append(field.getValue());
            }
        }
        return result.toString();
    }

    static Map<String, String> unpack(String text) {
        if (text == null) {
            return null;
        }
        Map<String, String> result = new LinkedHashMap<String, String>();
        int at = 0;
        while (at < text.length()) {
            int colon = text.indexOf(':', at);
            int end = colon + 1 + Integer.parseInt(text.substring(at, colon));
            String name = text.substring(colon + 1, end);
            at = end;
            if (text.charAt(at) == '-') {
                result.put(name, null);
                at++;
            } else {
                colon = text.indexOf(':', at);
                end = colon + 1 + Integer.parseInt(text.substring(at, colon));
                result.put(name, text.substring(colon + 1, end));
                at = end;
            }
        }
        return result;
    }

    /// One local transaction.
    public static final class Tx {
        public final long id;
        public final String reason;
        public final long created;
        public final List<Edit> edits = new ArrayList<Edit>();
        final String uid;
        final boolean refused;
        final Set<String> rows = new HashSet<String>();
        boolean waits;

        Tx(long id, String uid, boolean refused, String reason, long created) {
            this.id = id;
            this.uid = uid;
            this.refused = refused;
            this.reason = reason;
            this.created = created;
        }
    }

    /// What one transaction did to one row: null `was` creates it, null `now`
    /// deletes it, and otherwise both hold the fields that changed.
    public static final class Edit {
        public final EntityModel<?> model;
        public final String key;
        public Map<String, String> was;
        public Map<String, String> now;
        String name;
        long id;
        long tx;

        Edit(EntityModel<?> model, String key, Map<String, String> was, Map<String, String> now) {
            this.model = model;
            this.name = model == null ? null : model.syncName();
            this.key = key;
            this.was = was;
            this.now = now;
        }

        /// About how long it is in a request.
        long bytes() {
            return 64 + bytes(was) + bytes(now);
        }

        private static long bytes(Map<String, String> row) {
            long result = 0;
            if (row != null) {
                for (Map.Entry<String, String> field : row.entrySet()) {
                    result += field.getKey().length() + 8;
                    String value = field.getValue();
                    for (int i = 0; value != null && i < value.length(); i++) {
                        char c = value.charAt(i);
                        result += c < ' ' ? 6 : c == '"' || c == '\\' ? 2 : c < 128 ? 1 : c < 2048 ? 2 : 3;
                    }
                }
            }
            return result;
        }

        boolean isEmpty() {
            if (model == null) {
                // Of an entity this build does not have; the server may.
                return was == null && now == null;
            }
            return was == null && now == null
                    || was != null && now != null && SyncCodec.changed(model, was, now).isEmpty();
        }

        boolean isCounter(String field) {
            return model != null && has(field) && model.syncCounter(model.index(field));
        }

        private boolean has(String field) {
            for (Attribute attribute : model.attributes()) {
                if (attribute.field.equals(field)) {
                    return true;
                }
            }
            return false;
        }

        /// Keeps only what changed.
        void trim() {
            if (was == null || now == null || model == null) {
                return;
            }
            Map<String, String> before = new LinkedHashMap<String, String>();
            Map<String, String> after = new LinkedHashMap<String, String>();
            for (String field : SyncCodec.changed(model, was, now)) {
                before.put(field, was.get(field));
                after.put(field, now.get(field));
            }
            was = before;
            now = after;
        }

        /// The row `row` with this edit made to it.
        Map<String, String> over(Map<String, String> row) throws IOException {
            if (now == null) {
                return null;
            }
            if (row == null) {
                // Without the row an update has nothing to apply to.
                return was == null ? now : null;
            }
            Map<String, String> result = new LinkedHashMap<String, String>(row);
            for (Map.Entry<String, String> field : now.entrySet()) {
                result.put(field.getKey(), was != null && isCounter(field.getKey())
                        ? SyncCodec.add(row.get(field.getKey()), was.get(field.getKey()), field.getValue())
                        : field.getValue());
            }
            return result;
        }

        /// Takes in an edit that followed this one.
        void then(Edit next) throws IOException {
            if (next.now == null) {
                if (was != null) {
                    // The delete's own `was` is the row including this edit.
                    Map<String, String> before = new LinkedHashMap<String, String>(next.was);
                    before.putAll(was);
                    was = before;
                }
                now = null;
                return;
            }
            if (now == null) {
                now = new LinkedHashMap<String, String>(next.now);
                trim();
                return;
            }
            for (Map.Entry<String, String> field : next.now.entrySet()) {
                boolean first = !now.containsKey(field.getKey());
                if (was != null && first) {
                    was.put(field.getKey(), next.was == null ? null : next.was.get(field.getKey()));
                }
                now.put(field.getKey(), !first && next.was != null && isCounter(field.getKey())
                        ? SyncCodec.add(now.get(field.getKey()), next.was.get(field.getKey()), field.getValue())
                        : field.getValue());
            }
        }
    }

    /// A value, or a row, of the device that did not make it to the server or
    /// that replaced what the server had.
    public static final class Conflict {
        public final long id;
        public final EntityModel<?> model;
        public final String key;
        /// `field`, `deleted` for a row the server deleted while it was edited
        /// here, whose edited fields are packed in `device`, `changed` for one
        /// deleted here while the server changed it.
        public final String kind;
        public final String field;
        public final String base;
        public final String device;
        public final String server;
        public final boolean deviceWon;
        public final Map<String, String> row;
        public final long found;

        /// Of a row the server deleted: the fields that were changed here.
        public Map<String, String> edited() {
            Map<String, String> fields = "deleted".equals(kind) ? unpack(device) : null;
            return fields != null ? fields : row != null ? row : new LinkedHashMap<String, String>();
        }

        Conflict(Object[] values, EntityModel<?> model, Map<String, String> row) {
            this.id = number(values[0]);
            this.model = model;
            this.key = (String) values[2];
            this.kind = (String) values[3];
            this.field = (String) values[4];
            this.base = (String) values[5];
            this.device = (String) values[6];
            this.server = (String) values[7];
            this.deviceWon = "device".equals(values[8]);
            this.row = row;
            this.found = number(values[10]);
        }
    }
}
