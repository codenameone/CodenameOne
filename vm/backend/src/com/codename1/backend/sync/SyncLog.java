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

import com.codename1.backend.Transactions;
import com.codename1.backend.annotations.Isolation;
import com.codename1.backend.annotations.Propagation;
import com.codename1.backend.log.Logger;
import com.codename1.impl.orm.Attribute;
import com.codename1.impl.orm.BackendSqlAccess;
import com.codename1.impl.orm.EntityModel;
import com.codename1.impl.orm.Relationship;
import com.codename1.impl.orm.SessionImpl;
import com.codename1.impl.orm.SqlAccess;
import com.codename1.impl.orm.TenantSource;
import com.codename1.impl.orm.sync.SyncCodec;
import com.codename1.orm.session.Identifier;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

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
/// the device would never see it. [SyncObserver] has it written as the last
/// thing before the database commits, whatever session made the change. The
/// scopes are locked in sorted order, which keeps transactions from waiting for
/// each other in a circle, except where locking them shows that more are needed:
/// then a database may end one of two, as with any rows locked in two orders.
final class SyncLog {
    static final String CHANGES = "cn1_sync_change";
    static final String SCOPES = "cn1_sync_scope";
    static final String APPLIED = "cn1_sync_applied";
    /// What an identifier column of these tables holds on every engine.
    static final int MAX_NAME = 190;
    /// What the names of our own rows in the table of scopes begin with.
    static final String OWN = "cn1:";
    /// Begins the identifier of a record that a user was forgotten.
    private static final String FORGOTTEN = OWN + "forgotten/";
    /// Longer than any request takes.
    private static final long GRACE = 10 * 60 * 1000L;
    /// Locked for rows that are in no scope, see [#record].
    private static final String NONE = OWN + "none";
    /// What the name of a scope of one tenant's rows begins with, before the
    /// tenant, a slash and the scope the rules named.
    private static final String TENANT = OWN + "tenant/";
    /// Its number is when the clean-up last began, in microseconds.
    static final String PRUNED = OWN + "pruned";
    private static final int ROUNDS = 20;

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
        // Constraints and not indexes made afterwards: a start that is stopped
        // between two statements would leave the table without them.
        create(sql, CHANGES, "(" + sql.quote("scope") + name + ", " + sql.quote("seq") + number + ", "
                + sql.quote("entity") + name + ", " + sql.quote("row_key") + name + ", "
                + sql.quote("gone") + number + ", " + sql.quote("changed") + number + ", "
                + unique(sql, "scope", "seq") + ", " + unique(sql, "entity", "row_key", "scope") + ")");
        create(sql, APPLIED, "(" + sql.quote("uid") + " " + sql.assignedKeyColumn(Attribute.TEXT) + ", "
                + sql.quote("who") + name + ", " + sql.quote("tenant") + " " + key + ", " + sql.quote("applied") + number + ", " + sql.quote("confirmed") + number + ", "
                + sql.quote("outcome") + " " + sql.columnType(Attribute.BLOB) + ")");
        SyncFiles.createTables(sql);
    }

    /// The tenant a record of a user is kept with, or null.
    static String tenant(SqlAccess sql) throws IOException {
        String tenant = ((TenantSource) sql).currentTenant();
        if (tenant != null && tenant.length() > MAX_NAME) {
            throw new IOException("The name of a tenant is limited to " + MAX_NAME + " characters");
        }
        // Oracle has no empty text.
        return tenant == null || tenant.length() == 0 ? null : tenant;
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

    static String unique(SqlAccess sql, String... columns) {
        StringBuilder result = new StringBuilder("UNIQUE (");
        for (int i = 0; i < columns.length; i++) {
            result.append(i == 0 ? "" : ", ").append(sql.quote(columns[i]));
        }
        return result.append(')').toString();
    }

    /// Tells the application that the rows of `scopes` changed. The transaction
    /// that changed them has committed but is still the thread's, and refuses
    /// further work, so it is put aside meanwhile.
    void changed(Collection<String> recorded) {
        if (recorded.isEmpty()) {
            return;
        }
        final Set<String> scopes = new LinkedHashSet<String>();
        for (String scope : recorded) {
            // As the rules named it.
            scopes.add(scope.startsWith(TENANT) ? scope.substring(scope.indexOf('/', TENANT.length()) + 1) : scope);
        }
        try {
            Transactions.execute(Propagation.NOT_SUPPORTED, false, -1, Isolation.DEFAULT, new Transactions.Work() {
                @Override
                public Object run() {
                    rules.changed(scopes);
                    return null;
                }
            });
        } catch (Exception error) {
            LOG.error("sync: SyncRules.changed failed for {}", scopes, error);
        }
    }

    /// A row a transaction wrote, and what it was before.
    static final class Row {
        final EntityModel model;
        final Object id;
        /// Null for a row that is new, or when nobody knows.
        final Object[] before;
        /// Whether the transaction created it, so that nobody else can have
        /// seen it.
        final boolean fresh;

        Row(EntityModel model, Object id, Object[] before, boolean fresh) {
            this.model = model;
            this.id = id;
            this.before = before;
            this.fresh = fresh;
        }
    }

    /// Adds rows to the log inside the transaction that wrote them, and answers
    /// the scopes that changed.
    ///
    /// Which scopes a row is in can follow from another row: a checklist goes
    /// where its job goes. One transaction may give the job away while another
    /// adds a line to it, neither sees what the other did, and the line would
    /// stay with the wrong person for good. So the scopes are worked out, locked,
    /// and worked out again: whoever comes second sees the first one's rows. Rows
    /// that are in no scope meet at a lock of their own.
    Collection<String> record(BackendSqlAccess sql, Map<String, EntityModel<?>> models, Collection<Row> rows)
            throws IOException {
        if (sql.readsUncertain()) {
            // It would see a row where it was before somebody moved it, or where
            // somebody may not move it after all, and what is recorded by that stays
            // with the wrong user.
            throw new IOException("A transaction that asks for READ_UNCOMMITTED, or on MySQL for REPEATABLE_READ,"
                    + " cannot write synced entities. Ask for no isolation, or for SERIALIZABLE.");
        }
        Set<String> locked = new TreeSet<String>();
        for (int round = 0; round < ROUNDS; round++) {
            // A session of its own each time: the one that wrote the rows may
            // hold them as they were before a bulk update, and the one of the
            // last round as they were before the lock.
            Entries entries = entries(new SessionImpl(sql, models), rows);
            Set<String> missing = new TreeSet<String>(entries.locks);
            missing.removeAll(locked);
            if (missing.isEmpty() || "sqlite".equals(sql.dialect())) {
                write(sql, entries);
                return new ArrayList<String>(entries.byScope.keySet());
            }
            for (String scope : missing) {
                reserve(sql, scope, 1);
            }
            locked.addAll(missing);
        }
        throw new IOException("The scopes of the changed rows did not settle");
    }

    private Entries entries(SessionImpl session, Collection<Row> rows) throws IOException {
        Entries entries = new Entries();
        // Every written row first: one met as a dependent of another would
        // otherwise be taken for a row that only moved.
        List<Object[]> stored = new ArrayList<Object[]>();
        for (Row row : rows) {
            stored.add(new Object[] {entry(session, row.model, row.id, true, row.fresh, entries), row});
        }
        for (Object[] pair : stored) {
            if (pair[0] != null) {
                dependents(session, pair[0], entries);
            }
            Row row = (Row) pair[1];
            if (row.before != null) {
                // What followed from the row as it was: everything of a deleted
                // one, and what it no longer points to.
                dependents(session, attached(session, row.model, row.before), entries);
            }
        }
        return entries;
    }

    /// An object of the values of a row, with what it refers to, for rules that go
    /// by that. A reference to a row that is gone is null.
    @SuppressWarnings({"unchecked", "rawtypes"})
    static Object attached(SessionImpl session, EntityModel model, Object[] values) throws IOException {
        Object result = model.hydrate(values.clone());
        Relationship[] relations = model.relationships();
        for (int i = 0; i < relations.length; i++) {
            if (relations[i].column < 0) {
                continue;
            }
            Object[] key = new Object[session.models().get(relations[i].target.getName()).idIndexes().length];
            boolean whole = true;
            for (int part = 0; part < key.length; part++) {
                key[part] = values[relations[i].column + part];
                whole &= key[part] != null;
            }
            Object other = whole ? session.find((Class<Object>) (Class) relations[i].target,
                    key.length == 1 ? key[0] : Identifier.of(key)) : null;
            if (other != null) {
                result = model.withRelation(result, i, other);
            }
        }
        return result;
    }

    static String name(EntityModel model, Object id) throws IOException {
        String key = SyncCodec.key(model, id);
        if (key.length() > MAX_NAME) {
            throw new IOException("The identifier of a synced row is limited to " + MAX_NAME + " characters: "
                    + model.syncName());
        }
        return model.syncName() + "|" + key;
    }

    /// The scopes the rules give a row; none for null. Those of a row that
    /// belongs to a tenant are that tenant's own, whatever they are called: two
    /// tenants with a `catalog` each do not read the other's.
    @SuppressWarnings({"unchecked", "rawtypes"})
    static Collection<String> scopesOf(SyncRules rules, Object row, SessionImpl session) throws IOException {
        Collection<String> scopes = named(rules.scopesOf(row, session));
        EntityModel model = session.models().get(row.getClass().getName());
        if (model == null || model.tenantIndex() < 0) {
            return scopes;
        }
        Object tenant = model.get(row, model.tenantIndex());
        if (tenant == null) {
            // It is given one when it is stored.
            tenant = ((TenantSource) session.sqlAccess()).currentTenant();
        }
        return tenant == null ? scopes : of(tenant, scopes);
    }

    /// The scopes the rules let a user read; none for null. With a tenant they
    /// are read twice: that tenant's rows, and those no tenant owns.
    static Collection<String> scopesFor(SyncRules rules, String user, SessionImpl session) throws IOException {
        Collection<String> scopes = named(rules.scopesFor(user, session));
        String tenant = ((TenantSource) session.sqlAccess()).currentTenant();
        boolean partitioned = false;
        for (EntityModel<?> model : session.models().values()) {
            partitioned |= model.syncName() != null && model.tenantIndex() >= 0;
        }
        if (tenant != null && partitioned) {
            scopes.addAll(of(tenant, scopes));
        }
        return scopes;
    }

    private static Collection<String> of(Object tenant, Collection<String> scopes) {
        Set<String> result = new LinkedHashSet<String>();
        for (String scope : scopes) {
            result.add(TENANT + tenant + "/" + scope);
        }
        return result;
    }

    /// Checks what the rules answered.
    private static Collection<String> named(Collection<String> scopes) throws IOException {
        Set<String> result = new LinkedHashSet<String>();
        if (scopes != null) {
            for (String scope : scopes) {
                // SQL Server compares names without the spaces they end in, so one
                // with a space would be another's scope there.
                if (scope == null || scope.length() == 0 || scope.startsWith(OWN) || scope.endsWith(" ")) {
                    throw new IOException("SyncRules answered a scope that is empty, begins with " + OWN
                            + " or ends in a space: " + scope);
                }
                result.add(scope);
            }
        }
        return result;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private Object entry(SessionImpl session, EntityModel model, Object id, boolean written, boolean fresh,
                         Entries entries) throws IOException {
        String name = name(model, id);
        if (!entries.seen.add(name)) {
            return null;
        }
        String key = SyncCodec.key(model, id);
        Object row = session.find(model.type(), id);
        if (written) {
            entries.files.add(new Object[] {model, key, row});
        }
        Collection<String> before = scopes(session, model, key);
        Collection<String> now = row == null ? new ArrayList<String>() : scopesOf(rules, row, session);
        for (String scope : now) {
            if (scope.length() > MAX_NAME) {
                throw new IOException("A sync scope is limited to " + MAX_NAME + " characters: " + scope);
            }
            if (written || !before.contains(scope)) {
                entries.add(scope, model.syncName(), key, false);
            }
        }
        for (String scope : before) {
            if (!now.contains(scope)) {
                entries.add(scope, model.syncName(), key, true);
            }
        }
        entries.locks.addAll(now);
        entries.locks.addAll(before);
        if (now.isEmpty() || before.isEmpty() && !fresh) {
            entries.locks.add(NONE);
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
            if (dependent == null) {
                throw new IOException("dependentsOf answered a null among the rows");
            }
            EntityModel other = session.models().get(dependent.getClass().getName());
            if (other == null || other.syncName() == null) {
                throw new IOException("dependentsOf answered a " + dependent.getClass().getName()
                        + ", which is not a @Synced entity");
            }
            // Its own content did not change, so it is only logged when it moved.
            Object moved = entry(session, other, other.identifier(dependent), false, false, entries);
            if (moved != null) {
                // cn1-rule: VisitsAgain - entry answers null for a row it has seen, so every row is followed once
                dependents(session, moved, entries);
            }
        }
    }

    /// The scopes the log has a row in.
    static Collection<String> scopes(SessionImpl session, EntityModel model, String key) throws IOException {
        SqlAccess sql = session.sqlAccess();
        List<Object[]> rows = sql.query("SELECT " + sql.quote("scope") + " FROM " + sql.quote(CHANGES) + " WHERE "
                + sql.quote("entity") + " = ? AND " + sql.quote("row_key") + " = ? AND " + sql.quote("gone") + " = 0",
                new Object[] {model.syncName(), key}, TEXT);
        List<String> result = new ArrayList<String>();
        for (Object[] row : rows) {
            result.add((String) row[0]);
        }
        return result;
    }

    private static void write(SqlAccess sql, Entries entries) throws IOException {
        TreeSet<String> touched = new TreeSet<String>();
        for (Object[] file : entries.files) {
            SyncFiles.refer(sql, (EntityModel) file[0], (String) file[1], file[2], touched);
        }
        SyncFiles.touch(sql, touched);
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
    static long reserve(SqlAccess sql, String scope, int count) throws IOException {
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
    ///
    /// In a transaction for each scope, since writers wait for the scope meanwhile.
    static void prune(SessionImpl session, long time) throws IOException {
        SqlAccess sql = session.sqlAccess();
        List<Object[]> scopes = sql.query("SELECT " + sql.quote("scope") + ", MAX(" + sql.quote("seq") + ") FROM "
                + sql.quote(CHANGES) + " WHERE " + sql.quote("gone") + " = 1 AND " + sql.quote("changed")
                + " < ? GROUP BY " + sql.quote("scope"),
                new Object[] {Long.valueOf(time)}, new int[] {Attribute.TEXT, Attribute.BIGINT});
        for (Object[] scope : scopes) {
            session.beginTransaction();
            sql.execute("UPDATE " + sql.quote(SCOPES) + " SET " + sql.quote("pruned") + " = ? WHERE "
                    + sql.quote("scope") + " = ? AND " + sql.quote("pruned") + " < ?",
                    new Object[] {scope[1], scope[0], scope[1]});
            sql.execute("DELETE FROM " + sql.quote(CHANGES) + " WHERE " + sql.quote("scope") + " = ? AND "
                    + sql.quote("gone") + " = 1 AND " + sql.quote("seq") + " <= ?", new Object[] {scope[0], scope[1]});
            session.commitTransaction();
        }
        for (Object[] scope : sql.query("SELECT " + sql.quote("scope") + " FROM " + sql.quote(SCOPES) + " WHERE "
                + unused(sql), new Object[0], TEXT)) {
            String name = (String) scope[0];
            if (name.startsWith(OWN) && !name.startsWith(TENANT)) {
                continue;
            }
            // Locked first, and then looked at again: somebody may be adding a
            // row to it. A new counter starts above this one, see createScope.
            session.beginTransaction();
            advance(sql, name, 1);
            sql.execute("DELETE FROM " + sql.quote(SCOPES) + " WHERE " + sql.quote("scope") + " = ? AND "
                    + unused(sql), scope);
            session.commitTransaction();
        }
        session.beginTransaction();
        // Only what its device knows was applied: one that lost the reply sends
        // the same change again, whenever it is back.
        sql.execute("DELETE FROM " + sql.quote(APPLIED) + " WHERE " + sql.quote("confirmed") + " = 1 AND "
                + sql.quote("applied") + " < ?",
                new Object[] {Long.valueOf(time)});
        session.commitTransaction();
        forgetLate(session);
        SyncFiles.prune(session, time);
    }

    private static String unused(SqlAccess sql) {
        return "NOT EXISTS (SELECT 1 FROM " + sql.quote(CHANGES) + " WHERE " + sql.quote(CHANGES) + "."
                + sql.quote("scope") + " = " + sql.quote(SCOPES) + "." + sql.quote("scope") + ")";
    }

    /// Whether the last clean-up of any server began longer than `period`
    /// milliseconds ago; if so, this one counts as begun. One that began longer than
    /// that from now was a server's whose clock was wrong.
    static boolean isPruneDue(SqlAccess sql, long period) throws IOException {
        long now = System.currentTimeMillis() * 1000;
        if (sql.execute("UPDATE " + sql.quote(SCOPES) + " SET " + sql.quote("seq") + " = ? WHERE "
                + sql.quote("scope") + " = ? AND (" + sql.quote("seq") + " <= ? OR " + sql.quote("seq") + " > ?)",
                new Object[] {Long.valueOf(now), PRUNED, Long.valueOf(now - period * 1000),
                    Long.valueOf(now + period * 1000)}) == 1) {
            return true;
        }
        if (sql.query("SELECT " + sql.quote("seq") + " FROM " + sql.quote(SCOPES) + " WHERE " + sql.quote("scope")
                + " = ?", new Object[] {PRUNED}, NUMBER).isEmpty()) {
            createScope(sql, PRUNED);
        }
        return false;
    }

    /// Closes a session after an attempt. When its connection was lost it cannot be
    /// rolled back either, which must not take the place of the next attempt or
    /// of what became of this one.
    static void close(SessionImpl session) {
        try {
            session.close();
        } catch (RuntimeException error) {
            LOG.warn("sync: a session could not be closed", error);
        }
    }

    /// Has the last clean-up count as begun `earlier` milliseconds before it was.
    static void pruneSooner(SqlAccess sql, long earlier) throws IOException {
        sql.execute("UPDATE " + sql.quote(SCOPES) + " SET " + sql.quote("seq") + " = " + sql.quote("seq")
                + " - ? WHERE " + sql.quote("scope") + " = ?", new Object[] {Long.valueOf(earlier * 1000), PRUNED});
    }

    /// The keys of the rows of an entity that devices may have.
    static Collection<String> keys(SqlAccess sql, String entity) throws IOException {
        Set<String> result = new LinkedHashSet<String>();
        for (Object[] row : sql.query("SELECT DISTINCT " + sql.quote("row_key") + " FROM " + sql.quote(CHANGES)
                + " WHERE " + sql.quote("entity") + " = ? AND " + sql.quote("gone") + " = 0", new Object[] {entity},
                TEXT)) {
            result.add((String) row[0]);
        }
        return result;
    }

    /// Forgets a user of the tenant this is called for, or of every one when it is
    /// called for none.
    static void forget(SqlAccess sql, String user) throws IOException {
        String tenant = tenant(sql);
        long now = System.currentTimeMillis();
        forget(sql, user, tenant, now + GRACE);
        // A request that was let in before the account was closed can still end
        // after this one, and its record is not there to be deleted yet.
        sql.execute("INSERT INTO " + sql.quote(APPLIED) + " (" + sql.quote("uid") + ", " + sql.quote("who") + ", "
                + sql.quote("tenant") + ", " + sql.quote("applied") + ", " + sql.quote("confirmed")
                + ") VALUES (?, ?, ?, ?, 0)",
                new Object[] {FORGOTTEN + sql.nextIdentifier(1, null, Attribute.TEXT), user, tenant,
                    Long.valueOf(now)});
    }

    /// Forgets what was recorded until `time`.
    private static void forget(SqlAccess sql, String user, String tenant, long time) throws IOException {
        String records = "DELETE FROM " + sql.quote(APPLIED) + " WHERE " + sql.quote("who") + " = ? AND "
                + sql.quote("applied") + " <= ?";
        if (tenant == null) {
            sql.execute(records, new Object[] {user, Long.valueOf(time)});
        } else {
            sql.execute(records + " AND " + sql.quote("tenant") + " = ?",
                    new Object[] {user, Long.valueOf(time), tenant});
        }
        // Of whichever tenant: without a sender a file is as good.
        SyncFiles.forget(sql, user, time);
    }

    /// Forgets once more who was forgotten more than [#GRACE] ago, with what was
    /// recorded until then. Whoever has the name since keeps what came later.
    private static void forgetLate(SessionImpl session) throws IOException {
        SqlAccess sql = session.sqlAccess();
        long now = System.currentTimeMillis();
        for (Object[] row : sql.query("SELECT " + sql.quote("who") + ", " + sql.quote("applied") + ", "
                + sql.quote("tenant") + ", " + sql.quote("uid") + " FROM "
                + sql.quote(APPLIED) + " WHERE " + sql.quote("uid") + " LIKE ? AND " + sql.quote("applied") + " <= ?",
                new Object[] {FORGOTTEN + "%", Long.valueOf(now - GRACE)},
                new int[] {Attribute.TEXT, Attribute.BIGINT, Attribute.TEXT, Attribute.TEXT})) {
            if (!((String) row[3]).startsWith(FORGOTTEN)) {
                // LIKE takes other letters for these on SQLite.
                continue;
            }
            session.beginTransaction();
            forget(sql, (String) row[0], (String) row[2], number(row[1]) + GRACE);
            session.commitTransaction();
        }
    }

    static long number(Object value) {
        return value instanceof Number ? ((Number) value).longValue() : 0;
    }

    /// What one transaction adds to the log, by scope in sorted order.
    private static final class Entries {
        final Map<String, List<String[]>> byScope = new TreeMap<String, List<String[]>>();
        final Set<String> seen = new LinkedHashSet<String>();
        /// The scopes the rows are in or were in, changed or not.
        final Set<String> locks = new LinkedHashSet<String>();
        /// The model, key and stored row of each row written, whose files are
        /// to be noted.
        final List<Object[]> files = new ArrayList<Object[]>();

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
