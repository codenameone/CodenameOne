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

import com.codename1.backend.log.Logger;
import com.codename1.impl.orm.Attribute;
import com.codename1.impl.orm.EntityModel;
import com.codename1.impl.orm.RowChange;
import com.codename1.impl.orm.RowObserver;
import com.codename1.impl.orm.SessionImpl;
import com.codename1.impl.orm.SqlAccess;
import com.codename1.impl.orm.sync.SyncCodec;
import com.codename1.orm.session.LockMode;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/// The change log: for each scope, which row changed at which number.
///
/// It holds ONE entry per row and scope, moved to the end each time the row
/// changes. So it is also the list of what is in a scope, and a device that
/// starts from nothing reads the same log from zero. A row that leaves a scope
/// or is deleted keeps its entry, marked gone, until [#prune].
///
/// The numbers of a scope come from one row of `cn1_sync_scope`, updated in the
/// transaction that writes the change and so locked until it commits. That is
/// what makes a number visible only after every smaller one: with a sequence, a
/// slow transaction would commit number 5 after a device had already read 6, and
/// the device would never see it. Scopes are locked in sorted order, last thing
/// before the commit.
final class SyncLog implements RowObserver {
    static final String CHANGES = "cn1_sync_change";
    static final String SCOPES = "cn1_sync_scope";
    static final String APPLIED = "cn1_sync_applied";
    /// What an identifier column of these tables holds on every engine.
    static final int MAX_NAME = 190;

    private static final int[] TEXT = {Attribute.TEXT};
    private static final int[] NUMBER = {Attribute.BIGINT};

    private static final Logger LOG = Logger.getLogger(SyncLog.class);

    private final SyncRules rules;

    SyncLog(SyncRules rules) {
        this.rules = rules;
    }

    static void createTables(SessionImpl session) throws IOException {
        SqlAccess sql = session.sqlAccess();
        String key = keyType(sql);
        String number = " " + sql.columnType(Attribute.BIGINT) + " NOT NULL";
        String name = " " + key + " NOT NULL";
        create(sql, SCOPES, "(" + sql.quote("scope") + " " + sql.assignedKeyColumn(Attribute.TEXT) + ", "
                + sql.quote("seq") + number + ", " + sql.quote("pruned") + number + ")");
        boolean fresh = create(sql, CHANGES, "(" + sql.quote("scope") + name + ", " + sql.quote("seq") + number + ", "
                + sql.quote("entity") + name + ", " + sql.quote("row_key") + name + ", "
                + sql.quote("gone") + number + ", " + sql.quote("changed") + number + ")");
        if (fresh) {
            index(sql, "UNIQUE ", "cn1_sync_change_seq", CHANGES, "scope", "seq");
            index(sql, "", "cn1_sync_change_row", CHANGES, "entity", "row_key");
        }
        create(sql, APPLIED, "(" + sql.quote("uid") + " " + sql.assignedKeyColumn(Attribute.TEXT) + ", "
                + sql.quote("who") + name + ", " + sql.quote("applied") + number + ", " + sql.quote("confirmed") + number + ", "
                + sql.quote("outcome") + " " + sql.columnType(Attribute.BLOB) + ")");
        SyncFiles.createTables(sql);
    }

    /// The type of an identifier column, with the collation that tells `a`
    /// from `A`, which is what a key column has on every engine.
    static String keyType(SqlAccess sql) {
        String type = sql.assignedKeyColumn(Attribute.TEXT);
        int cut = type.length();
        for (String suffix : new String[] {" NOT NULL", " PRIMARY KEY"}) {
            int at = type.indexOf(suffix);
            cut = at >= 0 && at < cut ? at : cut;
        }
        return type.substring(0, cut);
    }

    /// Creates a table that is missing; false when it was there.
    static boolean create(SqlAccess sql, String table, String columns) throws IOException {
        if (!sql.describe(table).isEmpty()) {
            return false;
        }
        try {
            sql.execute("CREATE TABLE " + sql.quote(table) + " " + columns, new Object[0]);
            return true;
        } catch (IOException error) {
            // Another server starting at the same moment created it.
            if (sql.describe(table).isEmpty()) {
                throw error;
            }
            return false;
        }
    }

    static void index(SqlAccess sql, String unique, String name, String table, String first, String second)
            throws IOException {
        sql.execute("CREATE " + unique + "INDEX " + sql.quote(name) + " ON " + sql.quote(table) + " ("
                + sql.quote(first) + ", " + sql.quote(second) + ")", new Object[0]);
    }

    @Override
    public Object beforeCommit(SessionImpl session, List<RowChange> changes) throws IOException {
        // Several writes to one row are one change: the row as it ends up.
        Map<String, RowChange> rows = new LinkedHashMap<String, RowChange>();
        for (RowChange change : changes) {
            rows.put(name(change.model, change.key()), change);
        }
        Entries entries = new Entries();
        // Every written row first: one met as a dependent of another would
        // otherwise be taken for a row that only moved.
        List<Object[]> stored = new ArrayList<Object[]>();
        for (RowChange change : rows.values()) {
            Object row = record(session, change.model, change.key(), change.after == null, true, entries);
            if (row != null) {
                stored.add(new Object[] {row});
            }
        }
        for (Object[] row : stored) {
            dependents(session, row[0], entries);
        }
        write(session, entries);
        return new ArrayList<String>(entries.byScope.keySet());
    }

    @Override
    @SuppressWarnings("unchecked")
    public void committed(Object note) {
        List<String> scopes = (List<String>) note;
        if (scopes.isEmpty()) {
            return;
        }
        try {
            rules.changed(scopes);
        } catch (RuntimeException error) {
            LOG.error("sync: SyncRules.changed failed for {}", scopes, error);
        }
    }

    /// Remembers what is written before the rules are there to say who sees it:
    /// beans may store rows while the server starts.
    static final class Early implements RowObserver {
        private final Map<String, Object[]> rows = new LinkedHashMap<String, Object[]>();

        @Override
        public Object beforeCommit(SessionImpl session, List<RowChange> changes) throws IOException {
            synchronized (rows) {
                for (RowChange change : changes) {
                    rows.put(name(change.model, change.key()), new Object[] {change.model, change.key()});
                }
            }
            return null;
        }

        @Override
        public void committed(Object note) {
            // Nobody can be told yet.
        }

        List<Object[]> take() {
            synchronized (rows) {
                List<Object[]> result = new ArrayList<Object[]>(rows.values());
                rows.clear();
                return result;
            }
        }
    }

    /// Records a row as changed although nothing wrote it: rows that were there
    /// before sync was, and rows changed by SQL the session did not see.
    void touch(SessionImpl session, EntityModel model, Object id) throws IOException {
        Entries entries = new Entries();
        Object row = record(session, model, id, false, true, entries);
        if (row != null) {
            dependents(session, row, entries);
        }
        write(session, entries);
    }

    private static String name(EntityModel model, Object id) throws IOException {
        String key = SyncCodec.key(model, id);
        if (key.length() > MAX_NAME) {
            throw new IOException("The identifier of a synced row is limited to " + MAX_NAME + " characters: "
                    + model.syncName());
        }
        return model.syncName() + "|" + key;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private Object record(SessionImpl session, EntityModel model, Object id, boolean deleted, boolean contentChanged,
                          Entries entries) throws IOException {
        String key = SyncCodec.key(model, id);
        if (!entries.seen.add(model.syncName() + "|" + key)) {
            return null;
        }
        Object row = deleted ? null : session.find(model.type(), id);
        if (contentChanged) {
            SyncFiles.refer(session.sqlAccess(), model, key, row);
        }
        Collection<String> before = scopes(session, model, key);
        Collection<String> now = row == null ? new ArrayList<String>() : rules.scopesOf(row, session);
        if (now == null) {
            now = new ArrayList<String>();
        }
        for (String scope : now) {
            if (scope == null || scope.length() == 0 || scope.length() > MAX_NAME) {
                throw new IOException("A sync scope is 1 to " + MAX_NAME + " characters: " + scope);
            }
            if (contentChanged || !before.contains(scope)) {
                entries.add(scope, model.syncName(), key, false);
            }
        }
        for (String scope : before) {
            if (!now.contains(scope)) {
                entries.add(scope, model.syncName(), key, true);
            }
        }
        return row;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private void dependents(SessionImpl session, Object row, Entries entries) throws IOException {
        Collection<?> dependents = rules.dependentsOf(row, session);
        if (dependents == null) {
            return;
        }
        for (Object dependent : dependents) {
            EntityModel other = session.models().get(dependent.getClass().getName());
            if (other == null || other.syncName() == null) {
                throw new IOException("dependentsOf answered a " + dependent.getClass().getName()
                        + ", which is not a @Synced entity");
            }
            // Its own content did not change, so it is only logged when it moved.
            Object moved = record(session, other, other.identifier(dependent), false, false, entries);
            if (moved != null) {
                dependents(session, moved, entries);
            }
        }
    }

    /// The scopes the log has a row in.
    static Collection<String> scopes(SessionImpl session, EntityModel model, String key) throws IOException {
        SqlAccess sql = session.sqlAccess();
        // MySQL answers a plain read from the snapshot its transaction began
        // with, which can be older than the lock on the row.
        String lock = "mysql".equals(sql.dialect()) && session.isTransactionActive()
                ? sql.lockClause(LockMode.PESSIMISTIC_WRITE) : "";
        List<Object[]> rows = sql.query("SELECT " + sql.quote("scope") + " FROM " + sql.quote(CHANGES) + " WHERE "
                + sql.quote("entity") + " = ? AND " + sql.quote("row_key") + " = ? AND " + sql.quote("gone") + " = 0"
                + lock, new Object[] {model.syncName(), key}, TEXT);
        List<String> result = new ArrayList<String>();
        for (Object[] row : rows) {
            result.add((String) row[0]);
        }
        return result;
    }

    private static void write(SessionImpl session, Entries entries) throws IOException {
        SqlAccess sql = session.sqlAccess();
        Long now = Long.valueOf(System.currentTimeMillis());
        for (Map.Entry<String, List<String[]>> scope : entries.byScope.entrySet()) {
            long seq = reserve(sql, scope.getKey(), scope.getValue().size());
            for (String[] entry : scope.getValue()) {
                sql.execute("DELETE FROM " + sql.quote(CHANGES) + " WHERE " + sql.quote("entity") + " = ? AND "
                        + sql.quote("row_key") + " = ? AND " + sql.quote("scope") + " = ?",
                        new Object[] {entry[0], entry[1], scope.getKey()});
                sql.execute("INSERT INTO " + sql.quote(CHANGES) + " (" + sql.quote("scope") + ", " + sql.quote("seq")
                        + ", " + sql.quote("entity") + ", " + sql.quote("row_key") + ", " + sql.quote("gone") + ", "
                        + sql.quote("changed") + ") VALUES (?, ?, ?, ?, ?, ?)",
                        new Object[] {scope.getKey(), Long.valueOf(seq++), entry[0], entry[1],
                            Long.valueOf("1".equals(entry[2]) ? 1 : 0), now});
            }
        }
    }

    /// Takes `count` numbers of a scope, locking it until the transaction ends;
    /// answers the first.
    private static long reserve(SqlAccess sql, String scope, int count) throws IOException {
        if (!advance(sql, scope, count)) {
            createScope(sql, scope);
            if (!advance(sql, scope, count)) {
                throw new IOException("Could not number the changes of scope " + scope);
            }
        }
        List<Object[]> rows = sql.query("SELECT " + sql.quote("seq") + " FROM " + sql.quote(SCOPES) + " WHERE "
                + sql.quote("scope") + " = ?", new Object[] {scope}, NUMBER);
        return number(rows.get(0)[0]) - count + 1;
    }

    private static boolean advance(SqlAccess sql, String scope, int count) throws IOException {
        return sql.execute("UPDATE " + sql.quote(SCOPES) + " SET " + sql.quote("seq") + " = " + sql.quote("seq")
                + " + ? WHERE " + sql.quote("scope") + " = ?", new Object[] {Long.valueOf(count), scope}) == 1;
    }

    /// Adds the counter of a scope nobody wrote to yet. Two transactions may do
    /// it at once, and a duplicate key would end the second one on PostgreSQL,
    /// so each engine is asked to skip a row that is there.
    ///
    /// It starts at the time, in microseconds, with everything below counted as
    /// pruned. A device that read this scope from a database since replaced holds
    /// a smaller number, and so reads the scope again; counting from zero, the
    /// new log would pass that number and the device would mix the two.
    private static void createScope(SqlAccess sql, String scope) throws IOException {
        Long start = Long.valueOf(System.currentTimeMillis() * 1000);
        String table = sql.quote(SCOPES);
        String columns = " (" + sql.quote("scope") + ", " + sql.quote("seq") + ", " + sql.quote("pruned") + ") ";
        String dialect = sql.dialect();
        if ("mysql".equals(dialect)) {
            sql.execute("INSERT IGNORE INTO " + table + columns + "VALUES (?, ?, ?)",
                    new Object[] {scope, start, start});
        } else if ("sqlserver".equals(dialect)) {
            sql.execute("INSERT INTO " + table + columns + "SELECT ?, ?, ? WHERE NOT EXISTS (SELECT 1 FROM " + table
                    + " WITH (UPDLOCK, HOLDLOCK) WHERE " + sql.quote("scope") + " = ?)",
                    new Object[] {scope, start, start, scope});
        } else if ("oracle".equals(dialect)) {
            try {
                sql.execute("INSERT INTO " + table + columns + "VALUES (?, ?, ?)",
                        new Object[] {scope, start, start});
            } catch (IOException error) {
                // Oracle undoes the statement and keeps the transaction. The
                // caller's update finds the row, or reports that it cannot.
                if (!com.codename1.backend.DataIntegrityViolationException.isCauseOf(error)) {
                    throw error;
                }
            }
        } else {
            sql.execute("INSERT INTO " + table + columns + "VALUES (?, ?, ?) ON CONFLICT DO NOTHING",
                    new Object[] {scope, start, start});
        }
    }

    /// Forgets rows that left their scope before `time`, and remembers up to
    /// which number that was done: a device that read less than that has to
    /// read the scope again, see [SyncServer].
    static void prune(SessionImpl session, long time) throws IOException {
        SqlAccess sql = session.sqlAccess();
        List<Object[]> scopes = sql.query("SELECT " + sql.quote("scope") + ", MAX(" + sql.quote("seq") + ") FROM "
                + sql.quote(CHANGES) + " WHERE " + sql.quote("gone") + " = 1 AND " + sql.quote("changed")
                + " < ? GROUP BY " + sql.quote("scope") + " ORDER BY " + sql.quote("scope"),
                new Object[] {Long.valueOf(time)}, new int[] {Attribute.TEXT, Attribute.BIGINT});
        for (Object[] scope : scopes) {
            sql.execute("UPDATE " + sql.quote(SCOPES) + " SET " + sql.quote("pruned") + " = ? WHERE "
                    + sql.quote("scope") + " = ? AND " + sql.quote("pruned") + " < ?",
                    new Object[] {scope[1], scope[0], scope[1]});
            sql.execute("DELETE FROM " + sql.quote(CHANGES) + " WHERE " + sql.quote("scope") + " = ? AND "
                    + sql.quote("gone") + " = 1 AND " + sql.quote("seq") + " <= ?", new Object[] {scope[0], scope[1]});
        }
        // Only what its device knows was applied: one that lost the reply sends
        // the same change again, whenever it is back.
        sql.execute("DELETE FROM " + sql.quote(APPLIED) + " WHERE " + sql.quote("confirmed") + " = 1 AND "
                + sql.quote("applied") + " < ?",
                new Object[] {Long.valueOf(time)});
        SyncFiles.prune(sql, time);
    }

    static long number(Object value) {
        return value instanceof Number ? ((Number) value).longValue() : 0;
    }

    /// What one transaction adds to the log, by scope in sorted order.
    private static final class Entries {
        final Map<String, List<String[]>> byScope = new TreeMap<String, List<String[]>>();
        final Set<String> seen = new LinkedHashSet<String>();

        void add(String scope, String entity, String key, boolean gone) {
            List<String[]> list = byScope.get(scope);
            if (list == null) {
                list = new ArrayList<String[]>();
                byScope.put(scope, list);
            }
            list.add(new String[] {entity, key, gone ? "1" : "0"});
        }
    }
}
