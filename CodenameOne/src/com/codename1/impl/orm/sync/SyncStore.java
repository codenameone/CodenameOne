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
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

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
    /// Android hands out a row of a query only if it fits into two megabytes, and
    /// a row here holds what a row of the application had before and after. So
    /// longer texts are read in pieces of this many characters.
    private static final int PIECE = 100 * 1024;
    private static final String TOO_LARGE = "This change is too large to be sent.";

    /// Whether a row is in its table, and what its shadow wants.
    private static final int STORED = 0;
    private static final int WANTED = 1;
    private static final int NOT_HELD = 2;
    /// Begins the name of the mark that the rows of an entity were queued.
    private static final String FOUND = "synced ";
    /// How many transactions are looked at together.
    private static final int PAGE = 200;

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
            // want 1 asks the server for the row again; 2 is one this build has
            // no way to store, which the next build asks for.
            "cn1_sync_shadow (entity TEXT NOT NULL, row_key TEXT NOT NULL, content TEXT, want INTEGER NOT NULL,"
                + " PRIMARY KEY (entity, row_key))",
            "cn1_sync_conflict (id INTEGER PRIMARY KEY AUTOINCREMENT, entity TEXT NOT NULL, row_key TEXT NOT NULL,"
                + " kind TEXT NOT NULL, field TEXT, base TEXT, device TEXT, server TEXT, won TEXT, content TEXT,"
                + " found INTEGER NOT NULL, tx INTEGER NOT NULL)"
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
                forgetFormer();
                state("fields", signature);
            }
            // What an earlier build could not hold, this one may.
            sql.execute("UPDATE cn1_sync_shadow SET want = 1 WHERE want = 2", NONE);
            queueFound();
            sql.commit();
            done = true;
        } finally {
            if (!done) {
                rollback();
            }
        }
    }

    /// Drops what is kept of entities and fields this build does not sync. Nobody can
    /// settle a conflict about those. An entity that is synced again in a later build
    /// may have got rows in between, which are to be found then.
    private void forgetFormer() throws IOException {
        for (Object[] row : sql.query("SELECT name FROM cn1_sync_state", NONE, TEXT)) {
            String name = (String) row[0];
            if (name.startsWith(FOUND) && SyncCodec.named(models, name.substring(FOUND.length())) == null) {
                sql.execute("DELETE FROM cn1_sync_state WHERE name = ?", new Object[] {name});
            }
        }
        for (Object[] row : sql.query("SELECT DISTINCT entity, field FROM cn1_sync_conflict", NONE, TEXT2)) {
            EntityModel<?> model = SyncCodec.named(models, (String) row[0]);
            if (model == null) {
                sql.execute("DELETE FROM cn1_sync_conflict WHERE entity = ?", new Object[] {row[0]});
            } else if (row[1] != null && !has(model, (String) row[1])) {
                sql.execute("DELETE FROM cn1_sync_conflict WHERE entity = ? AND field = ?", row);
            }
        }
    }

    /// Queues the rows the entities had before they were synced: the server cannot
    /// know them. Each goes alone, so that one the server refuses takes no other
    /// along, and what a row refers to goes before it.
    ///
    /// They go in front of the edits made since, but behind the one that makes a
    /// row they refer to. One that was edited or deleted since goes as it was
    /// before that, which is what those edits start from.
    ///
    /// All in one go, however many there are: this happens once for an entity, and
    /// an edit made between two parts of it would have no place among them.
    private void queueFound() throws IOException {
        Map<String, Found> found = new LinkedHashMap<String, Found>();
        for (EntityModel<?> model : models.values()) {
            if (model.syncName() == null || state(FOUND + model.syncName()) != null) {
                continue;
            }
            state(FOUND + model.syncName(), "1");
            if (!sql.describe(model.table()).isEmpty()) {
                find(model, found);
            }
        }
        if (found.isEmpty()) {
            return;
        }
        final Map<String, Found> rows = found;
        // By the transaction they follow. This is in front of all: rows an earlier
        // update found can be waiting still, with numbers of 0 and below.
        final long front = Math.min(0, count("COALESCE(MIN(id), 1) FROM cn1_sync_tx") - 1);
        final TreeMap<Long, List<Edit>> places = new TreeMap<Long, List<Edit>>();
        final Map<String, Long> placed = new HashMap<String, Long>();
        new InOrder(models) {
            @Override
            boolean isNew(String name) {
                return rows.containsKey(name);
            }

            @Override
            Edit take(String name) throws IOException {
                Found row = rows.get(name);
                return new Edit(row.model, row.key, null, row.edited
                        ? shadowOf(row.model, row.key) : read(row.model, row.key));
            }

            @Override
            void next(Edit edit) throws IOException {
                String own = edit.model.syncName() + "|" + edit.key;
                long place = placed.containsKey(own) ? placed.get(own).longValue() : front;
                for (Relationship relation : edit.model.relationships()) {
                    String other = target(models, edit.model, relation, edit.now);
                    if (other != null && !other.equals(own)) {
                        place = Math.max(place, placed.containsKey(other) ? placed.get(other).longValue()
                                : madeBy(other, front));
                    }
                }
                if (rows.get(own).edited) {
                    // Whatever else, it comes before what was done to it.
                    place = Math.min(place, count("COALESCE(MIN(tx), 1) FROM cn1_sync_op WHERE entity = ?"
                            + " AND row_key = ?", edit.model.syncName(), edit.key) - 1);
                }
                placed.put(own, Long.valueOf(place));
                List<Edit> edits = places.get(Long.valueOf(place));
                if (edits == null) {
                    edits = new ArrayList<Edit>();
                    places.put(Long.valueOf(place), edits);
                }
                // Its content is read again when it is written, or all rows
                // would be in memory at once. What was cut from it is not much.
                edits.add(edit.was == null ? new Edit(edit.model, edit.key, null, cut(edit)) : edit);
            }
        }.run(rows.keySet());
        insertFound(places, rows);
        for (Found row : rows.values()) {
            shadow(row.model, row.key, null, STORED);
        }
    }

    /// The last transaction here that makes the row of this name, or `none`.
    private long madeBy(String name, long none) throws IOException {
        int bar = name.indexOf('|');
        return count("COALESCE(MAX(tx), " + none + ") FROM cn1_sync_op WHERE entity = ? AND row_key = ? AND was IS NULL"
                + " AND now IS NOT NULL", name.substring(0, bar), name.substring(bar + 1));
    }

    /// Queues found rows, each a transaction, behind the one it is placed at. The
    /// transactions after that get higher numbers, which nothing outside knows yet.
    private void insertFound(TreeMap<Long, List<Edit>> places, Map<String, Found> rows) throws IOException {
        List<Long> ids = new ArrayList<Long>();
        for (Object[] row : sql.query("SELECT id FROM cn1_sync_tx ORDER BY id", NONE, new int[] {Attribute.BIGINT})) {
            ids.add(Long.valueOf(number(row[0])));
        }
        long first = ids.isEmpty() ? 1 : ids.get(0).longValue();
        int front = 0;
        for (Map.Entry<Long, List<Edit>> place : places.entrySet()) {
            if (ids.isEmpty() || place.getKey().longValue() < first) {
                front += place.getValue().size();
            }
        }
        long id = first - front;
        long shift = 0;
        int passed = 0;
        List<long[]> moved = new ArrayList<long[]>();
        List<Edit> edits = new ArrayList<Edit>();
        List<Long> numbers = new ArrayList<Long>();
        for (Map.Entry<Long, List<Edit>> place : places.entrySet()) {
            while (passed < ids.size() && ids.get(passed).longValue() <= place.getKey().longValue()) {
                long old = ids.get(passed++).longValue();
                moved.add(new long[] {old, old + shift});
                id = old + shift + 1;
            }
            for (Edit edit : place.getValue()) {
                edits.add(edit);
                numbers.add(Long.valueOf(id++));
                if (passed > 0) {
                    shift++;
                }
            }
        }
        while (passed < ids.size() && shift > 0) {
            long old = ids.get(passed++).longValue();
            moved.add(new long[] {old, old + shift});
        }
        // From the last one, or a number would be taken still.
        for (int i = moved.size() - 1; i >= 0; i--) {
            Object[] numbersOf = {Long.valueOf(moved.get(i)[1]), Long.valueOf(moved.get(i)[0])};
            if (moved.get(i)[0] != moved.get(i)[1]) {
                sql.execute("UPDATE cn1_sync_tx SET id = ? WHERE id = ?", numbersOf);
                sql.execute("UPDATE cn1_sync_op SET tx = ? WHERE tx = ?", numbersOf);
            }
        }
        for (int i = 0; i < edits.size(); i++) {
            Edit edit = edits.get(i);
            Found row = rows.get(edit.model.syncName() + "|" + edit.key);
            if (edit.was == null) {
                Map<String, String> whole = row.edited ? shadowOf(edit.model, edit.key) : read(edit.model, edit.key);
                whole.putAll(edit.now);
                edit.now = whole;
            }
            sql.execute("INSERT INTO cn1_sync_tx (id, uid, created, refused) VALUES (?, ?, ?, 0)",
                    new Object[] {numbers.get(i), sql.nextIdentifier(1, null, Attribute.TEXT),
                        Long.valueOf(System.currentTimeMillis())});
            add(numbers.get(i).longValue(), edit);
            files(edit);
        }
        // Changing a number does not tell SQLite which one to give next.
        sql.execute("UPDATE sqlite_sequence SET seq = MAX(seq, (SELECT MAX(id) FROM cn1_sync_tx))"
                + " WHERE name = 'cn1_sync_tx'", NONE);
    }

    private void find(EntityModel<?> model, Map<String, Found> found) throws IOException {
        int[] ids = model.idIndexes();
        int[] kinds = new int[ids.length];
        StringBuilder columns = new StringBuilder();
        for (int i = 0; i < ids.length; i++) {
            columns.append(i == 0 ? "" : ", ").append(sql.quote(model.attributes()[ids[i]].column));
            kinds[i] = model.attributes()[ids[i]].kind;
        }
        Set<String> keys = new LinkedHashSet<String>();
        for (Object[] id : sql.query("SELECT " + columns + " FROM " + sql.quote(model.table()), NONE, kinds)) {
            keys.add(SyncCodec.key(model, id.length == 1 ? id[0] : Identifier.of(id)));
        }
        Set<String> edited = new HashSet<String>();
        for (Object[] row : sql.query("SELECT DISTINCT row_key FROM cn1_sync_op WHERE entity = ?",
                new Object[] {model.syncName()}, TEXT)) {
            edited.add((String) row[0]);
        }
        // Also those that were deleted: the deletion is on its way.
        keys.addAll(edited);
        for (String key : keys) {
            if (count("COUNT(*) FROM cn1_sync_member WHERE entity = ? AND row_key = ?", model.syncName(), key) == 0
                    && (!edited.contains(key) || shadowOf(model, key) != null)) {
                found.put(model.syncName() + "|" + key, new Found(model, key, edited.contains(key)));
            }
        }
    }

    /// A row that was here before its entity was synced.
    private static final class Found {
        final EntityModel<?> model;
        final String key;
        final boolean edited;

        Found(EntityModel<?> model, String key, boolean edited) {
            this.model = model;
            this.key = key;
            this.edited = edited;
        }
    }

    /// Puts edits in an order where a new row comes before what refers to it: the
    /// server takes no reference to a row it lacks. Of rows that refer to each
    /// other in a circle, one is made without its reference and then given it.
    private abstract static class InOrder {
        private final Map<String, EntityModel<?>> all;
        private final Set<String> done = new HashSet<String>();
        private final Set<String> open = new HashSet<String>();
        private final Set<String> made = new HashSet<String>();
        private final Map<String, List<Edit>> after = new HashMap<String, List<Edit>>();
        /// By row, the references it is made without.
        private final Map<String, Map<String, String>> cuts = new HashMap<String, Map<String, String>>();

        InOrder(Map<String, EntityModel<?>> all) {
            this.all = all;
        }

        /// Whether the row of this name is among those that are made.
        abstract boolean isNew(String name);

        abstract Edit take(String name) throws IOException;

        abstract void next(Edit edit) throws IOException;

        void run(Collection<String> names) throws IOException {
            for (String first : new ArrayList<String>(names)) {
                while (!done.contains(first)) {
                    visit(first);
                }
            }
        }

        /// Without recursion: a list can be a chain of thousands of rows. Ends
        /// early when a circle had to be opened at a row it had passed already.
        private void visit(String first) throws IOException {
            List<Visit> path = new ArrayList<Visit>();
            done.add(first);
            path.add(enter(first));
            while (!path.isEmpty()) {
                Visit visit = path.get(path.size() - 1);
                if (visit.next < visit.refers.size()) {
                    Reference reference = visit.refers.get(visit.next++);
                    if (done.add(reference.name)) {
                        path.add(enter(reference.name));
                    } else if (open.contains(reference.name) && cutEarlier(path, reference)) {
                        for (Visit begun : path) {
                            done.remove(begun.name);
                        }
                        open.clear();
                        return;
                    }
                    continue;
                }
                path.remove(path.size() - 1);
                open.remove(visit.name);
                made.add(visit.name);
                next(visit.edit);
                List<Edit> waiting = after.remove(visit.name);
                for (int i = 0; waiting != null && i < waiting.size(); i++) {
                    Edit edit = waiting.get(i);
                    String own = edit.model.syncName() + "|" + edit.key;
                    if (made.contains(own)) {
                        next(edit);
                    } else {
                        postpone(own, edit);
                    }
                }
            }
        }

        private Visit enter(String name) throws IOException {
            open.add(name);
            Edit edit = take(name);
            Map<String, String> without = cuts.get(name);
            if (without != null) {
                edit.now = new LinkedHashMap<String, String>(edit.now);
                edit.now.putAll(without);
            }
            List<Reference> refers = new ArrayList<Reference>();
            if (edit.model != null && edit.now != null) {
                for (Relationship relation : edit.model.relationships()) {
                    String other = target(all, edit.model, relation, edit.now);
                    if (other != null && isNew(other)) {
                        refers.add(new Reference(relation, other));
                    }
                }
            }
            return new Visit(name, edit, refers);
        }

        /// Opens the circle that `reference` closes: at the row that has it, or
        /// else at another one of the circle, and then the rows on the way to it
        /// have to be visited again. When no reference in it can be empty no order
        /// is right, and the server says so.
        private boolean cutEarlier(List<Visit> path, Reference reference) {
            Visit last = path.get(path.size() - 1);
            if (cut(last, reference)) {
                return false;
            }
            for (int i = path.size() - 1; !path.get(i).name.equals(reference.name); i--) {
                Visit earlier = path.get(i - 1);
                if (cut(earlier, earlier.refers.get(earlier.next - 1))) {
                    return true;
                }
            }
            return false;
        }

        private boolean cut(Visit visit, Reference reference) {
            Edit edit = visit.edit;
            int width = all.get(reference.relation.target.getName()).idIndexes().length;
            Map<String, String> without = new LinkedHashMap<String, String>();
            Map<String, String> with = new LinkedHashMap<String, String>();
            for (int part = 0; part < width; part++) {
                Attribute column = edit.model.attributes()[reference.relation.column + part];
                if (!column.nullable || column.id || edit.was != null) {
                    return false;
                }
                without.put(column.field, null);
                with.put(column.field, edit.now.get(column.field));
            }
            edit.now = new LinkedHashMap<String, String>(edit.now);
            edit.now.putAll(without);
            postpone(reference.name, new Edit(edit.model, edit.key, without, with));
            Map<String, String> known = cuts.get(visit.name);
            if (known == null) {
                cuts.put(visit.name, new LinkedHashMap<String, String>(without));
            } else {
                known.putAll(without);
            }
            return true;
        }

        private void postpone(String name, Edit edit) {
            List<Edit> waiting = after.get(name);
            if (waiting == null) {
                waiting = new ArrayList<Edit>();
                after.put(name, waiting);
            }
            waiting.add(edit);
        }

        /// Which of an edit's references were postponed.
        Map<String, String> cut(Edit edit) {
            Map<String, String> without = cuts.get(edit.model.syncName() + "|" + edit.key);
            return without == null ? new LinkedHashMap<String, String>() : new LinkedHashMap<String, String>(without);
        }
    }

    private static final class Visit {
        final String name;
        final Edit edit;
        final List<Reference> refers;
        int next;

        Visit(String name, Edit edit, List<Reference> refers) {
            this.name = name;
            this.edit = edit;
            this.refers = refers;
        }
    }

    private static final class Reference {
        final Relationship relation;
        final String name;

        Reference(Relationship relation, String name) {
            this.relation = relation;
            this.name = name;
        }
    }

    /// `edits`, by the names of their rows, in an order the server can take.
    private List<Edit> inOrder(Map<String, Edit> edits) throws IOException {
        Given order = new Given(models, edits);
        order.run(edits.keySet());
        return order.result;
    }

    private static final class Given extends InOrder {
        final List<Edit> result = new ArrayList<Edit>();
        private final Map<String, Edit> edits;

        Given(Map<String, EntityModel<?>> all, Map<String, Edit> edits) {
            super(all);
            this.edits = edits;
        }

        @Override
        boolean isNew(String name) {
            Edit edit = edits.get(name);
            return edit != null && edit.was == null && edit.now != null;
        }

        @Override
        Edit take(String name) {
            return edits.get(name);
        }

        @Override
        void next(Edit edit) {
            result.add(edit);
        }
    }

    /// The server's version of a row as far as it is known here, when that is not
    /// what the table shows; otherwise null.
    private Map<String, String> shadowOf(EntityModel<?> model, String key) throws IOException {
        List<Object[]> rows = sql.query("SELECT " + piece("content") + ", rowid FROM cn1_sync_shadow"
                + " WHERE entity = ? AND row_key = ?", new Object[] {model.syncName(), key},
                new int[] {Attribute.TEXT, Attribute.BIGINT});
        return rows.isEmpty() ? null
                : unpack(whole(rows.get(0)[0], "cn1_sync_shadow", "content", number(rows.get(0)[1])));
    }

    /// The first piece of a column, for [#whole].
    private static String piece(String column) {
        return "SUBSTR(" + column + ", 1, " + PIECE + ")";
    }

    /// The text that begins with this piece.
    private String whole(Object first, String table, String column, long rowid) throws IOException {
        String text = (String) first;
        // A character may be two of Java's.
        if (text == null || text.length() < PIECE) {
            return text;
        }
        StringBuilder all = new StringBuilder(text);
        for (long at = PIECE + 1L;; at += PIECE) {
            String next = (String) sql.query("SELECT SUBSTR(" + column + ", " + at + ", " + PIECE + ") FROM " + table
                    + " WHERE rowid = ?", new Object[] {Long.valueOf(rowid)}, TEXT).get(0)[0];
            all.append(next);
            if (next.length() < PIECE) {
                return all.toString();
            }
        }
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
            Map<String, String> before = change.before == null ? null : SyncCodec.row(change.model, change.before);
            Map<String, String> last = before;
            if (edit == null) {
                edit = new Edit(change.model, key, before, now);
                edits.put(change.model.syncName() + "|" + key, edit);
            } else {
                last = edit.now;
                edit.now = now;
            }
            if (before != null) {
                edit.written(last, before, SyncCodec.row(change.model, change.seen));
            }
        }
        for (Edit edit : edits.values()) {
            count(edit);
        }
        List<Edit> kept = new ArrayList<Edit>();
        for (Edit edit : inOrder(edits)) {
            if (!edit.isEmpty()) {
                kept.add(edit);
            }
        }
        if (!kept.isEmpty()) {
            createTables();
            record(kept);
        }
    }

    /// Stores the counters of an edit that somebody else had counted on since they
    /// were read for it.
    private void count(Edit edit) throws IOException {
        if (edit.now == null || edit.counted.isEmpty()) {
            return;
        }
        StringBuilder statement = new StringBuilder("UPDATE ").append(sql.quote(edit.model.table())).append(" SET ");
        List<Object> values = new ArrayList<Object>();
        for (String field : edit.counted) {
            Attribute attribute = edit.model.attributes()[edit.model.index(field)];
            statement.append(values.isEmpty() ? "" : ", ").append(sql.quote(attribute.column)).append(" = ?");
            values.add(SyncCodec.decode(attribute, edit.now.get(field)));
        }
        int[] ids = edit.model.idIndexes();
        for (int i = 0; i < ids.length; i++) {
            statement.append(i == 0 ? " WHERE " : " AND ")
                    .append(sql.quote(edit.model.attributes()[ids[i]].column)).append(" = ?");
        }
        for (Object part : SyncCodec.keyValues(edit.model, edit.key)) {
            values.add(part);
        }
        sql.execute(statement.toString(), values.toArray());
    }

    /// Has an edit start from the values it was made on. The table may have newer
    /// ones, which the server then finds in the way, as if they had not come here
    /// yet. What an edit made here is still to be sent is built on in any case.
    private void startFromSeen(Edit edit, boolean first) throws IOException {
        if (edit.was == null || edit.seen.isEmpty()) {
            return;
        }
        if (!first) {
            for (Edit earlier : edits("entity = ? AND row_key = ?", edit.model.syncName(), edit.key)) {
                if (earlier.was == null || earlier.now == null) {
                    return;
                }
                edit.seen.keySet().removeAll(earlier.now.keySet());
            }
        }
        for (Map.Entry<String, String> field : edit.seen.entrySet()) {
            if (edit.was.containsKey(field.getKey()) && !edit.isCounter(field.getKey())) {
                edit.was.put(field.getKey(), field.getValue());
            }
        }
    }

    /// Queues edits whose `was` holds the whole row.
    private void record(List<Edit> edits) throws IOException {
        long tx = sql.insert("INSERT INTO cn1_sync_tx (uid, created, refused) VALUES (?, ?, 0)",
                new Object[] {sql.nextIdentifier(1, null, Attribute.TEXT), Long.valueOf(System.currentTimeMillis())},
                "id");
        for (Edit edit : edits) {
            boolean first = count("COUNT(*) FROM cn1_sync_op WHERE entity = ? AND row_key = ?",
                    edit.model.syncName(), edit.key) == 0;
            if (first) {
                shadow(edit.model, edit.key, edit.was, STORED);
            }
            edit.trim(models);
            startFromSeen(edit, first);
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

    private void shadow(EntityModel<?> model, String key, Map<String, String> row, int want) throws IOException {
        sql.execute("INSERT OR REPLACE INTO cn1_sync_shadow (entity, row_key, content, want) VALUES (?, ?, ?, ?)",
                new Object[] {model.syncName(), key, pack(row), Long.valueOf(want)});
    }

    // ------------------------------------------------------------- request

    /// What to send: up to `transactions` edits that wait for nothing, which can be
    /// none, and how far each scope was read.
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
        for (Tx tx : transactions == 0 ? new ArrayList<Tx>() : transactions(transactions)) {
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
        for (Object[] row : sql.query("SELECT entity, row_key FROM cn1_sync_shadow WHERE want = 1 ORDER BY RANDOM()"
                // Not the same ones each time: some may never fit.
                + " LIMIT 200", NONE, TEXT2)) {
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

    /// Every unconfirmed transaction in order.
    private List<Tx> transactions() throws IOException {
        return transactions(Integer.MAX_VALUE);
    }

    /// The unconfirmed transactions in order, up to the one that makes it `sendable`
    /// that can be sent: a long queue is asked for its beginning again and again. One
    /// that touches a row a refused one changed waits for it, or that refers to a row
    /// it creates, and so does one that builds on that in the same way.
    private List<Tx> transactions(int sendable) throws IOException {
        List<Tx> result = new ArrayList<Tx>();
        boolean anyRefused = count("COUNT(*) FROM cn1_sync_tx WHERE refused = 1") != 0;
        Set<String> blocked = new HashSet<String>();
        // Rows the server does not have.
        Set<String> missing = new HashSet<String>();
        int found = 0;
        List<Tx> page = page(Long.MIN_VALUE);
        while (!page.isEmpty()) {
            long last = page.get(page.size() - 1).id;
            if (anyRefused) {
                rows(page, last);
            }
            for (Tx tx : page) {
                if (anyRefused) {
                    refer(tx, missing);
                    tx.waits = !tx.refused && (intersects(tx.rows, blocked) || !tx.needs.isEmpty());
                    if (tx.refused || tx.waits) {
                        blocked.addAll(tx.rows);
                        missing.addAll(tx.made);
                    }
                }
                result.add(tx);
                if (!tx.refused && !tx.waits) {
                    found++;
                    if (found >= sendable) {
                        return result;
                    }
                }
            }
            page = last == Long.MAX_VALUE ? new ArrayList<Tx>() : page(last + 1);
        }
        return result;
    }

    /// The next transactions from number `first` on.
    private List<Tx> page(long first) throws IOException {
        List<Tx> result = new ArrayList<Tx>();
        for (Object[] row : sql.query("SELECT id, uid, refused, reason, created FROM cn1_sync_tx WHERE id >= ?"
                + " ORDER BY id LIMIT " + PAGE, new Object[] {Long.valueOf(first)},
                new int[] {Attribute.BIGINT, Attribute.TEXT, Attribute.BIGINT, Attribute.TEXT, Attribute.BIGINT})) {
            result.add(new Tx(number(row[0]), (String) row[1], number(row[2]) != 0, (String) row[3], number(row[4])));
        }
        return result;
    }

    /// Notes which rows the transactions of a page, up to number `last`, write.
    private void rows(List<Tx> page, long last) throws IOException {
        Map<Object, Tx> byId = new HashMap<Object, Tx>();
        for (Tx tx : page) {
            byId.put(Long.valueOf(tx.id), tx);
        }
        for (Object[] row : sql.query("SELECT tx, entity, row_key, CASE WHEN was IS NULL AND now IS NOT NULL THEN 1"
                + " ELSE 0 END FROM cn1_sync_op WHERE tx >= ? AND tx <= ? ORDER BY tx, id",
                new Object[] {Long.valueOf(page.get(0).id), Long.valueOf(last)},
                new int[] {Attribute.BIGINT, Attribute.TEXT, Attribute.TEXT, Attribute.BIGINT})) {
            Tx tx = byId.get(Long.valueOf(number(row[0])));
            if (tx != null) {
                String name = row[1] + "|" + row[2];
                tx.rows.add(name);
                if (number(row[3]) != 0) {
                    tx.made.add(name);
                }
            }
        }
    }

    /// Notes which of `missing` a transaction refers to. Its edits are only read
    /// when one of its entities can.
    private void refer(Tx tx, Set<String> missing) throws IOException {
        boolean can = false;
        for (String row : missing.isEmpty() ? new HashSet<String>() : tx.rows) {
            EntityModel<?> model = SyncCodec.named(models, row.substring(0, row.indexOf('|')));
            for (Relationship relation : model == null ? new Relationship[0] : model.relationships()) {
                can |= relation.column >= 0;
            }
        }
        if (!can) {
            return;
        }
        for (Edit edit : edits("tx = ?", Long.valueOf(tx.id))) {
            if (edit.model == null || edit.now == null) {
                continue;
            }
            for (Relationship relation : edit.model.relationships()) {
                String target = target(models, edit.model, relation, edit.now);
                if (target != null && missing.contains(target)) {
                    tx.needs.add(target);
                }
            }
        }
    }

    /// What a row refers to, or null: also when this build cannot read the reference,
    /// which was made by an earlier one.
    private static String target(Map<String, EntityModel<?>> models, EntityModel<?> model, Relationship relation,
                                 Map<String, String> row) {
        try {
            return SyncCodec.target(models, model, relation, row);
        } catch (IOException error) {
            return null;
        }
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
        for (Object[] row : sql.query("SELECT id, entity, row_key, " + piece("was") + ", " + piece("now")
                + ", tx FROM cn1_sync_op WHERE " + where
                + " ORDER BY tx, id", parameters, new int[] {Attribute.BIGINT, Attribute.TEXT, Attribute.TEXT,
                    Attribute.TEXT, Attribute.TEXT, Attribute.BIGINT})) {
            long id = number(row[0]);
            Edit edit = new Edit(SyncCodec.named(models, (String) row[1]), (String) row[2],
                    unpack(whole(row[3], "cn1_sync_op", "was", id)), unpack(whole(row[4], "cn1_sync_op", "now", id)));
            edit.id = id;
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
        private boolean settled;

        /// Reads a reply. The steps of a scope come after all rows, so that a
        /// row that moved to another scope is not removed in between.
        public Reply(Map<?, ?> reply) {
            if (reply.get("user") != null) {
                steps.add(new Object[] {"user", reply});
            }
            for (Object result : list(reply.get("results"))) {
                steps.add(new Object[] {"result", map(result)});
                Object status = map(result).get("status");
                // What this build does not know is not an outcome either.
                retry |= !"ok".equals(status) && !"refused".equals(status) && !"waits".equals(status);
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

        /// Whether an edit got its outcome. Sending the others again at once is
        /// only of use if so.
        public boolean isSettled() {
            return settled;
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
                    int written = result(content);
                    reply.settled |= written > 0;
                    left -= Math.max(1, written);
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

    /// Takes the outcome of a transaction. Answers how much was written, 0 when it
    /// is not one, or not one that was waited for.
    private int result(Map<?, ?> result) throws IOException {
        List<Object[]> found = sql.query("SELECT id FROM cn1_sync_tx WHERE uid = ?",
                new Object[] {String.valueOf(result.get("id"))}, NUMBER);
        if (found.isEmpty()) {
            return 0;
        }
        Object tx = found.get(0)[0];
        if ("refused".equals(result.get("status"))) {
            sql.execute("UPDATE cn1_sync_tx SET refused = 1, reason = ? WHERE id = ?",
                    new Object[] {text(result.get("reason")), tx});
            seen(result);
            return 1;
        }
        if (!"ok".equals(result.get("status"))) {
            return 0;
        }
        List<Edit> sent = edits("tx = ?", tx);
        sql.execute("DELETE FROM cn1_sync_op WHERE tx = ?", new Object[] {tx});
        sql.execute("DELETE FROM cn1_sync_tx WHERE id = ?", new Object[] {tx});
        seen(result);
        for (Object item : list(result.get("conflicts"))) {
            Map<?, ?> conflict = map(item);
            Map<String, String> content = row(conflict.get("row"));
            String edited = text(conflict.get("device"));
            String base = text(conflict.get("base"));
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
                        // What a counter counted from here is only known here.
                        base = pack(edit.was);
                        whole = whole == null ? new LinkedHashMap<String, String>(edit.was) : whole;
                    }
                }
                if (whole != null) {
                    whole.putAll(content);
                    content = whole;
                }
            }
            sql.execute("INSERT INTO cn1_sync_conflict (entity, row_key, kind, field, base, device, server, won,"
                    + " content, found, tx) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                    new Object[] {text(conflict.get("e")), text(conflict.get("k")), text(conflict.get("kind")),
                        text(conflict.get("f")), base, edited,
                        text(conflict.get("server")), text(conflict.get("won")), pack(content),
                        Long.valueOf(System.currentTimeMillis()), tx});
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
        if (row.get("later") != null) {
            // There was no room for it. The edit it answers left a shadow.
            sql.execute("UPDATE cn1_sync_shadow SET want = 1 WHERE entity = ? AND row_key = ?",
                    new Object[] {model.syncName(), key});
            return;
        }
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
    private int serverRow(EntityModel<?> model, String key, Map<String, String> row) throws IOException {
        List<Edit> edits = edits("entity = ? AND row_key = ?", model.syncName(), key);
        if (row == null && !edits.isEmpty()) {
            keepWhole(model, key, edits);
        }
        Map<String, String> view = row;
        for (Edit edit : edits) {
            view = edit.over(view);
        }
        int stored = store(model, key, view);
        if (!edits.isEmpty() || stored != STORED) {
            shadow(model, key, row, stored);
        } else {
            sql.execute("DELETE FROM cn1_sync_shadow WHERE entity = ? AND row_key = ?",
                    new Object[] {model.syncName(), key});
        }
        return stored;
    }

    /// The server has no such row any more, and it is about to go from here. The
    /// edits to it take the whole row along, which will be in their conflicts.
    private void keepWhole(EntityModel<?> model, String key, List<Edit> edits) throws IOException {
        Map<String, String> last = shadowOf(model, key);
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

    /// Writes a row, or removes it for null. [#WANTED] when a unique index of this
    /// device's table does not allow it: two rows traded a value and the other is
    /// still to come, or an edit made here has taken it. The old version then
    /// goes, which lets the other row in, and this one is asked for again.
    ///
    /// A row with a value this build cannot hold is removed as well, or no query
    /// that finds it could be answered. It would come the same, so it is only
    /// asked for when the application starts again, which may be an update.
    private int store(EntityModel<?> model, String key, Map<String, String> row) throws IOException {
        Attribute[] attributes = model.attributes();
        StringBuilder where = new StringBuilder(" WHERE ");
        int[] ids = model.idIndexes();
        for (int i = 0; i < ids.length; i++) {
            where.append(i == 0 ? "" : " AND ").append(sql.quote(attributes[ids[i]].column)).append(" = ?");
        }
        Object[] id;
        try {
            id = SyncCodec.keyValues(model, key);
        } catch (IOException error) {
            // An identifier this build cannot hold: no such row is here.
            return row == null ? STORED : NOT_HELD;
        }
        String table = sql.quote(model.table());
        // cn1-rule: ReservedThenFails - a name too many makes the application read those rows once more, and
        // nothing else
        changed.add(model.type().getName());
        if (row == null) {
            sql.execute("DELETE FROM " + table + where, id);
            return STORED;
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
                return NOT_HELD;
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
                    return NOT_HELD;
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
            return STORED;
        }
        if (exists) {
            for (Object part : id) {
                values.add(part);
            }
        }
        try {
            sql.execute(exists ? "UPDATE " + table + " SET " + names + where
                    : "INSERT INTO " + table + " (" + names + ") VALUES (" + marks + ")", values.toArray());
        } catch (IOException error) {
            if (!sql.isTransactionActive() || !isConstraint(error)) {
                throw error;
            }
            sql.execute("DELETE FROM " + table + where, id);
            return WANTED;
        }
        if (isHeld(model, key)) {
            return STORED;
        }
        sql.execute("DELETE FROM " + table + where, id);
        return NOT_HELD;
    }

    /// Whether an object can be made of a stored row: an enum of a newer server has
    /// more constants, and its number may be too large for the field here.
    private boolean isHeld(EntityModel<?> model, String key) throws IOException {
        try {
            Object[] stored = stored(model, key);
            return stored == null || model.hydrate(stored) != null;
        } catch (IOException error) {
            // Android hands out no row of more than 2 MB, although it takes one.
            return false;
        } catch (RuntimeException error) {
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
        Object[] stored = stored(model, key);
        return stored == null ? null : SyncCodec.row(model, stored);
    }

    private Object[] stored(EntityModel<?> model, String key) throws IOException {
        Object[] id;
        try {
            id = SyncCodec.keyValues(model, key);
        } catch (IOException error) {
            return null;
        }
        Attribute[] attributes = model.attributes();
        StringBuilder columns = new StringBuilder();
        int[] kinds = new int[attributes.length];
        for (int i = 0; i < attributes.length; i++) {
            columns.append(i == 0 ? "" : ", ").append(sql.quote(attributes[i].column));
            kinds[i] = attributes[i].kind;
        }
        StringBuilder where = new StringBuilder();
        for (int index : model.idIndexes()) {
            where.append(where.length() == 0 ? "" : " AND ").append(sql.quote(attributes[index].column)).append(" = ?");
        }
        List<Object[]> rows = sql.query("SELECT " + columns + " FROM " + sql.quote(model.table()) + " WHERE " + where,
                id, kinds);
        return rows.isEmpty() ? null : rows.get(0);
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
        for (Tx tx : transactions(1)) {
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
        for (Object[] row : sql.query("SELECT id, uid, reason, created FROM cn1_sync_tx WHERE refused = 1 ORDER BY id",
                NONE, new int[] {Attribute.BIGINT, Attribute.TEXT, Attribute.TEXT, Attribute.BIGINT})) {
            Tx tx = new Tx(number(row[0]), (String) row[1], true, (String) row[2], number(row[3]));
            tx.edits.addAll(edits("tx = ?", Long.valueOf(tx.id)));
            result.add(tx);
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
            Map<String, Edit> merged = new LinkedHashMap<String, Edit>();
            List<Tx> joined = new ArrayList<Tx>();
            boolean unknown = false;
            for (Tx tx : transactions()) {
                if (joined.isEmpty() ? tx.id != id || !tx.refused : !tx.follows(rows)) {
                    continue;
                }
                if (!joined.isEmpty() && tx.refused) {
                    // It builds on these, so they have to stay before it, and what
                    // comes later is sent by itself.
                    break;
                }
                rows.addAll(tx.rows);
                joined.add(tx);
                unknown |= tx.refused && tx.reason != null && tx.reason.startsWith(SyncCodec.UNKNOWN);
                for (Edit edit : edits("tx = ?", Long.valueOf(tx.id))) {
                    Edit first = merged.get(edit.name + "|" + edit.key);
                    if (first == null) {
                        merged.put(edit.name + "|" + edit.key, edit);
                    } else {
                        first.then(edit, models);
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
                List<Edit> gone = new ArrayList<Edit>();
                for (Edit edit : inOrder(merged)) {
                    if (unknown && edit.model != null) {
                        // The server lacks a field, and this build may as well: it
                        // would be refused for that however often it is sent.
                        edit.was = held(edit.model, edit.was);
                        edit.now = held(edit.model, edit.now);
                    }
                    if (!edit.isEmpty()) {
                        add(place, edit);
                        any = true;
                    } else if (edit.model != null) {
                        gone.add(edit);
                    }
                }
                refetch(gone);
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
            List<Edit> known = new ArrayList<Edit>();
            for (Edit edit : dropped) {
                if (edit.model != null) {
                    rebase(edit);
                    known.add(edit);
                }
            }
            refetch(known);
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
                edit.trim(models);
                if (edit.isEmpty()) {
                    sql.execute("DELETE FROM cn1_sync_op WHERE id = ?", new Object[] {Long.valueOf(edit.id)});
                    break;
                }
            } else {
                for (String field : new ArrayList<String>(edit.was.keySet())) {
                    if (edit.isCounter(field)) {
                        // Every later value has the dropped increment in it.
                        if (dropped.now != null && dropped.now.containsKey(field)) {
                            boolean counts = edit.now != null && edit.now.containsKey(field);
                            String from = exact(edit.model, field, edit.was.get(field), dropped.now.get(field),
                                    dropped.was.get(field));
                            String to = counts ? exact(edit.model, field, edit.now.get(field), dropped.now.get(field),
                                    dropped.was.get(field)) : null;
                            // The server only reads the difference. When one of the
                            // two does not fit without the dropped increment, both
                            // stay, and the server says whether the sum does.
                            if (from != null && (to != null || !counts)) {
                                edit.was.put(field, from);
                                if (counts) {
                                    edit.now.put(field, to);
                                }
                            }
                        }
                    } else if (before.containsKey(field)) {
                        edit.was.put(field, before.get(field));
                        if (edit.now == null || edit.now.containsKey(field)) {
                            // Later ones start from what this one made of it.
                            before.remove(field);
                        }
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

    /// Shows the last known version of the rows of `edits` and asks for the current
    /// ones.
    private void refetch(List<Edit> edits) throws IOException {
        List<Edit> left = edits;
        int before = -1;
        // One can need a unique value that another gives back only after it.
        while (!left.isEmpty() && left.size() != before) {
            before = left.size();
            List<Edit> out = new ArrayList<Edit>();
            for (Edit edit : left) {
                Map<String, String> last = shadowOf(edit.model, edit.key);
                if (serverRow(edit.model, edit.key, last) != STORED) {
                    out.add(edit);
                }
                shadow(edit.model, edit.key, last, WANTED);
            }
            left = out;
        }
    }

    /// The recorded conflicts, oldest first.
    public List<Conflict> conflicts() throws IOException {
        List<Conflict> result = new ArrayList<Conflict>();
        for (Object[] row : sql.query("SELECT id, entity, row_key, kind, field, " + piece("base") + ", "
                + piece("device") + ", " + piece("server") + ", won, " + piece("content")
                + ", found, tx FROM cn1_sync_conflict ORDER BY id", NONE,
                new int[] {Attribute.BIGINT, Attribute.TEXT, Attribute.TEXT, Attribute.TEXT, Attribute.TEXT,
                    Attribute.TEXT, Attribute.TEXT, Attribute.TEXT, Attribute.TEXT, Attribute.TEXT,
                    Attribute.BIGINT, Attribute.BIGINT})) {
            String[] texts = {"base", "device", "server", null, "content"};
            for (int i = 0; i < texts.length; i++) {
                if (texts[i] != null) {
                    row[5 + i] = whole(row[5 + i], "cn1_sync_conflict", texts[i], number(row[0]));
                }
            }
            Conflict conflict = new Conflict(row, SyncCodec.named(models, (String) row[1]),
                    unpack((String) row[9]));
            // An update may have taken the entity away, or the field.
            if (conflict.model != null && (conflict.field == null || has(conflict.model, conflict.field))) {
                result.add(conflict);
            }
        }
        return result;
    }

    /// Forgets a conflict: what the server has stands.
    public void dismiss(Conflict conflict) throws IOException {
        sql.beginReplica();
        boolean done = false;
        try {
            for (Conflict one : together(conflict)) {
                sql.execute("DELETE FROM cn1_sync_conflict WHERE id = ?", new Object[] {Long.valueOf(one.id)});
            }
            sql.commit();
            done = true;
        } finally {
            if (!done) {
                rollback();
            }
        }
    }

    /// `conflict` and those about the other columns of the same reference. They
    /// are settled as one: half of each side would name a row nobody chose.
    private List<Conflict> together(Conflict conflict) throws IOException {
        List<Conflict> result = new ArrayList<Conflict>();
        result.add(conflict);
        if (!"field".equals(conflict.kind)) {
            return result;
        }
        for (Relationship relation : conflict.model.relationships()) {
            int width = relation.column < 0 ? 0 : models.get(relation.target.getName()).idIndexes().length;
            Set<String> fields = new HashSet<String>();
            for (int part = 0; part < width; part++) {
                fields.add(conflict.model.attributes()[relation.column + part].field);
            }
            if (width < 2 || !fields.contains(conflict.field)) {
                continue;
            }
            for (Conflict other : conflicts()) {
                if (other.id != conflict.id && "field".equals(other.kind) && fields.contains(other.field)
                        && other.key.equals(conflict.key)
                        && other.model.syncName().equals(conflict.model.syncName())) {
                    result.add(other);
                }
            }
        }
        return result;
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
            Map<String, String> was = current(conflict.model, conflict.key);
            Map<String, String> now;
            List<Conflict> settled = together(conflict);
            if ("changed".equals(conflict.kind)) {
                now = null;
            } else if ("deleted".equals(conflict.kind)) {
                now = conflict.row;
                if (was != null) {
                    // Somebody brought it back already, and may have gone on
                    // from there. Only what was edited here is the device's side.
                    now = conflict.over(was);
                }
            } else if (was == null) {
                throw new IOException("The item is not on this device now, so its value cannot be kept");
            } else {
                now = new LinkedHashMap<String, String>(was);
                // Those of other edits are settled with it, but not mixed in.
                for (Conflict one : settled) {
                    if (one.tx == conflict.tx) {
                        now.put(one.field, one.device);
                    }
                }
            }
            // The conflict can be from before an update that dropped a field.
            Edit edit = new Edit(conflict.model, conflict.key, held(conflict.model, was), held(conflict.model, now));
            if (!edit.isEmpty()) {
                List<Edit> edits = new ArrayList<Edit>();
                edits.add(edit);
                record(edits);
                int stored = store(conflict.model, conflict.key, now);
                if (stored != STORED) {
                    // Its place is taken; it comes back with the server's row.
                    sql.execute("UPDATE cn1_sync_shadow SET want = ? WHERE entity = ? AND row_key = ?",
                            new Object[] {Long.valueOf(stored), conflict.model.syncName(), conflict.key});
                }
            }
            for (Conflict one : settled) {
                sql.execute("DELETE FROM cn1_sync_conflict WHERE id = ?", new Object[] {Long.valueOf(one.id)});
            }
            sql.commit();
            done = true;
        } finally {
            if (!done) {
                rollback();
            }
        }
    }

    /// A row with the edits made here, also one that a unique index keeps out of
    /// its table for the moment; null when the device has none.
    private Map<String, String> current(EntityModel<?> model, String key) throws IOException {
        Map<String, String> row = read(model, key);
        if (row == null) {
            row = shadowOf(model, key);
            for (Edit edit : edits("entity = ? AND row_key = ?", model.syncName(), key)) {
                row = edit.over(row);
            }
        }
        return row;
    }

    // --------------------------------------------------------------- values

    /// As [SyncCodec#add], for what is only shown until the server has answered:
    /// it is the one to refuse a sum that does not fit, and until then the device
    /// has to go on working with the row.
    private static String sum(EntityModel<?> model, String field, String current, String before, String after) {
        try {
            return SyncCodec.add(model.attributes()[model.index(field)], current, before, after);
        } catch (IOException error) {
            return after;
        }
    }

    /// The sum, or null when it does not fit.
    private static String exact(EntityModel<?> model, String field, String current, String before, String after) {
        try {
            return SyncCodec.add(model.attributes()[model.index(field)], current, before, after);
        } catch (IOException error) {
            return null;
        }
    }

    /// The part of `row` this build has fields for, or null for null.
    private static Map<String, String> held(EntityModel<?> model, Map<String, String> row) {
        if (row == null) {
            return null;
        }
        Map<String, String> result = new LinkedHashMap<String, String>();
        for (String field : known(model, row)) {
            result.put(field, row.get(field));
        }
        return result;
    }

    static boolean has(EntityModel<?> model, String field) {
        for (Attribute attribute : model.attributes()) {
            if (attribute.field.equals(field)) {
                return true;
            }
        }
        return false;
    }

    /// The fields of a row this build has, of those in `row`.
    static List<String> known(EntityModel<?> model, Map<String, String> row) {
        List<String> result = new ArrayList<String>();
        for (String field : row.keySet()) {
            if (has(model, field)) {
                result.add(field);
            }
        }
        return result;
    }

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
    /// Half of a surrogate pair, which cutting a text can leave, is replaced: a
    /// database that keeps UTF-8 loses it, or takes the next length for the rest.
    /// So is a NUL, where SQLite's SUBSTR ends the text; see [#piece].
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
                result.append(field.getValue().length()).append(':');
                appendWhole(result, field.getValue());
            }
        }
        return result.toString();
    }

    private static void appendWhole(StringBuilder result, String value) {
        int from = 0;
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c != 0 && (c < 0xd800 || c > 0xdfff)) {
                continue;
            }
            if (c != 0 && c < 0xdc00 && i + 1 < value.length() && value.charAt(i + 1) >= 0xdc00
                    && value.charAt(i + 1) <= 0xdfff) {
                i++;
                continue;
            }
            result.append(value.substring(from, i)).append((char) 0xfffd);
            from = i + 1;
        }
        result.append(from == 0 ? value : value.substring(from));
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
        final Set<String> made = new HashSet<String>();
        /// Rows it refers to that a refused transaction, or one that waits for
        /// such, creates.
        final Set<String> needs = new HashSet<String>();
        boolean waits;

        Tx(long id, String uid, boolean refused, String reason, long created) {
            this.id = id;
            this.uid = uid;
            this.refused = refused;
            this.reason = reason;
            this.created = created;
        }

        /// Whether it builds on what others made of `names`.
        boolean follows(Set<String> names) {
            return intersects(rows, names) || intersects(needs, names);
        }
    }

    /// What one transaction did to one row: null `was` creates it, null `now`
    /// deletes it, and otherwise `now` holds the fields that changed and `was` what
    /// they were, with the rest of the row in some cases, see [#keepWhole].
    public static final class Edit {
        public final EntityModel<?> model;
        public final String key;
        public Map<String, String> was;
        public Map<String, String> now;
        String name;
        long id;
        long tx;
        /// The values it was made on, by field, where the table had others.
        final Map<String, String> seen = new LinkedHashMap<String, String>();
        /// The fields a write of its transaction changed so far.
        private final Set<String> began = new LinkedHashSet<String>();
        /// The counters whose value in `now` is not yet in the table.
        final Set<String> counted = new LinkedHashSet<String>();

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

        /// Takes in one write of the transaction: `last` is what the row was with the
        /// ones before it, `before` what the table had, and `known` what the
        /// writer saw.
        void written(Map<String, String> last, Map<String, String> before, Map<String, String> known) {
            List<String> changed = now == null ? new ArrayList<String>(before.keySet())
                    : SyncCodec.changed(model, before, now);
            for (String field : changed) {
                if (!isCounter(field) && !began.contains(field)) {
                    began.add(field);
                    if (!SyncCodec.same(model.attributes()[model.index(field)], before.get(field), known.get(field))) {
                        seen.put(field, known.get(field));
                    }
                }
            }
            for (int i = 0; now != null && last != null && i < model.attributes().length; i++) {
                String field = model.attributes()[i].field;
                if (!model.syncCounter(i) || same(last.get(field), known.get(field))) {
                    continue;
                }
                // Without a sum that fits, what was written stays.
                String sum = exact(model, field, last.get(field), known.get(field), now.get(field));
                if (sum != null && !sum.equals(now.get(field))) {
                    now.put(field, sum);
                    counted.add(field);
                } else {
                    counted.remove(field);
                }
            }
        }

        private static boolean same(String a, String b) {
            return a == null ? b == null : a.equals(b);
        }

        boolean isCounter(String field) {
            return model != null && has(model, field) && model.syncCounter(model.index(field));
        }

        /// The fields this build has of those that were changed.
        public List<String> fields() {
            return known(model, now == null ? was : now);
        }

        /// Keeps only what changed. A reference that takes several columns goes
        /// whole, or half of one could be merged with half of another.
        void trim(Map<String, EntityModel<?>> models) {
            if (was == null || now == null || model == null) {
                return;
            }
            Map<String, String> before = new LinkedHashMap<String, String>();
            Map<String, String> after = new LinkedHashMap<String, String>();
            for (String field : SyncCodec.changed(model, was, now)) {
                before.put(field, was.get(field));
                after.put(field, now.get(field));
            }
            for (Relationship relation : model.relationships()) {
                int width = relation.column < 0 ? 0 : models.get(relation.target.getName()).idIndexes().length;
                boolean any = false;
                for (int part = 0; part < width; part++) {
                    any |= after.containsKey(model.attributes()[relation.column + part].field);
                }
                for (int part = 0; any && part < width; part++) {
                    String field = model.attributes()[relation.column + part].field;
                    before.put(field, was.get(field));
                    after.put(field, now.get(field));
                }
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
                        ? sum(model, field.getKey(), row.get(field.getKey()), was.get(field.getKey()), field.getValue())
                        : field.getValue());
            }
            return result;
        }

        /// Takes in an edit that followed this one.
        void then(Edit next, Map<String, EntityModel<?>> models) throws IOException {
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
                trim(models);
                return;
            }
            for (Map.Entry<String, String> field : next.now.entrySet()) {
                boolean first = !now.containsKey(field.getKey());
                if (was != null && first) {
                    was.put(field.getKey(), next.was == null ? null : next.was.get(field.getKey()));
                }
                String value = field.getValue();
                if (!first && next.was != null && isCounter(field.getKey())) {
                    String to = exact(model, field.getKey(), now.get(field.getKey()), next.was.get(field.getKey()), value);
                    if (to != null) {
                        value = to;
                    } else if (was != null) {
                        // Only the difference counts, so the start moves instead.
                        String from = exact(model, field.getKey(), was.get(field.getKey()), now.get(field.getKey()),
                                next.was.get(field.getKey()));
                        if (from != null) {
                            was.put(field.getKey(), from);
                        }
                    }
                }
                now.put(field.getKey(), value);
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
        /// here, whose edited fields are packed in `device` and what they were
        /// before that in `base`, `changed` for one
        /// deleted here while the server changed it.
        public final String kind;
        public final String field;
        public final String base;
        public final String device;
        public final String server;
        public final boolean deviceWon;
        public final Map<String, String> row;
        public final long found;
        /// The transaction that met it.
        final long tx;

        /// `row`, which came back, with what was edited here made to it again.
        Map<String, String> over(Map<String, String> row) throws IOException {
            Map<String, String> from = unpack(base);
            return new Edit(model, key, from == null ? new LinkedHashMap<String, String>() : from, edited()).over(row);
        }

        /// The fields this build has of those that were changed in a deleted row.
        public List<String> fields() {
            return known(model, edited());
        }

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
            this.tx = number(values[11]);
        }
    }
}
