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
import com.codename1.backend.Json;
import com.codename1.backend.ResponseStatusException;
import com.codename1.backend.Transactions;
import com.codename1.backend.annotations.Isolation;
import com.codename1.backend.annotations.Propagation;
import com.codename1.backend.log.Logger;
import com.codename1.backend.orm.EntityManager;
import com.codename1.backend.tenancy.MissingTenantException;
import com.codename1.backend.tenancy.TenantMismatchException;
import com.codename1.impl.orm.Attribute;
import com.codename1.impl.orm.BackendSqlAccess;
import com.codename1.impl.orm.EntityModel;
import com.codename1.impl.orm.Models;
import com.codename1.impl.orm.Relationship;
import com.codename1.impl.orm.RowObserver;
import com.codename1.impl.orm.SessionImpl;
import com.codename1.impl.orm.SqlAccess;
import com.codename1.impl.orm.sync.SyncCodec;
import com.codename1.orm.session.Identifier;
import com.codename1.orm.session.LockMode;
import com.codename1.orm.session.OptimisticLockException;
import com.codename1.orm.session.PersistenceException;
import com.codename1.orm.session.Session;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/// Applies what devices changed offline and tells them what changed here.
///
/// A device sends the transactions it made, each with the values it started
/// from, and says how far it has read each scope. Every transaction is applied
/// as one: all of it, merged field by field with what happened here meanwhile,
/// or none. It carries a unique id, so one sent twice is applied once.
///
/// The writes go through an ordinary session, so validation, lifecycle
/// callbacks, versions and the search index work as for any other write.
public final class SyncServer {
    private static final Logger LOG = Logger.getLogger(SyncServer.class);
    private static final int ATTEMPTS = 5;
    private static final int MAX_PAGE = 1000;
    /// About how many characters of rows and conflicts go into one answer, all of
    /// its parts together. A row that is longer goes alone.
    private static final int MAX_ANSWER = 2 * 1024 * 1024;
    private static final int BATCH = 200;
    /// How many changes may be made again because of others in one transaction
    /// that the database wanted in another order.
    private static final int REPEATS = 10000;
    /// How often a clean-up is tried that others get in the way of.
    private static final int PRUNES = 3;
    /// How often it is tried to note what a device has.
    private static final int CONFIRMS = 3;
    /// The name comes last in what the user may read, so that an application can
    /// translate the words before the colon.
    private static final String UNKNOWN = SyncCodec.UNKNOWN;
    private static final String REQUIRED = "Some required information is missing or not valid.";
    private static final String GONE = "You no longer have access to this item.";

    private final EntityManager entities;
    private final SyncRules rules;
    private final SyncLog log;

    private SyncServer(EntityManager entities, SyncRules rules) {
        this.entities = entities;
        this.rules = rules;
        this.log = new SyncLog(rules);
    }

    /// Opens sync over the entities of `entities`: creates its tables
    /// when they are missing, starts recording the writes of every session, and
    /// records the rows that were there before.
    ///
    /// It serves the one database `entities` works with. What sessions write to
    /// another one is not recorded, so with a database for each tenant each needs
    /// a server of its own.
    public static SyncServer open(EntityManager entities, SyncRules rules) throws IOException {
        if (entities == null || rules == null) {
            throw new IllegalArgumentException("entities/rules is null");
        }
        final SyncServer server = new SyncServer(entities, rules);
        SessionImpl session = server.session();
        BackendSqlAccess sql = (BackendSqlAccess) session.sqlAccess();
        Object source = sql.source();
        boolean committed = false;
        boolean lowered = false;
        boolean done = false;
        try {
            committed = sql.readCommitted(true);
            lowered = true;
            session.beginTransaction();
            if (sql.readsUncertain()) {
                throw new IOException("Sync needs a connection that reads what is committed, and nothing else."
                        + " On MySQL give the EntityManager a DataSource, or a connection whose default isolation is"
                        + " READ COMMITTED: at REPEATABLE_READ it goes on reading rows as they were before others moved"
                        + " them. READ_UNCOMMITTED shows what may be undone, on SQL Server too");
            }
            session.rollbackTransaction();
            SyncLog.createTables(session);
            done = true;
        } finally {
            if (lowered && !done) {
                sql.readCommitted(committed);
            }
            session.close();
        }
        SyncObserver observer = observe();
        SyncObserver.Recorder before = observer.serve(source, new SyncObserver.Recorder() {
            @Override
            public SyncLog log() {
                return server.log;
            }

            @Override
            public void late(Collection<SyncLog.Row> rows) {
                server.late(rows);
            }
        });
        Collection<SyncLog.Row> early = observer.take(source);
        done = false;
        try {
            for (EntityModel<?> model : Models.snapshot().values()) {
                if (model.syncName() != null) {
                    server.index(model);
                }
            }
            server.record(early);
            done = true;
        } finally {
            if (!done) {
                // As if it had not been tried: the next attempt finds the rows.
                sql.readCommitted(committed);
                observer.serve(source, before);
                observer.keep(source, early);
            }
        }
        return server;
    }

    /// Collects what sessions write from here on until [#open], which records it.
    /// The generated wiring calls it before it creates the first bean.
    public static void prepare() {
        // Another server of this process goes on recording with the same one.
        observe().prepare();
    }

    /// The observer of this process, which stays once it is there: servers that
    /// start at the same time share it.
    private static SyncObserver observe() {
        synchronized (SyncServer.class) {
            RowObserver installed = Models.rowObserver();
            if (installed instanceof SyncObserver) {
                return (SyncObserver) installed;
            }
            SyncObserver observer = new SyncObserver();
            Models.observeRows(observer);
            return observer;
        }
    }

    /// Records rows in transactions of its own, and answers the scopes.
    private Collection<String> record(Collection<SyncLog.Row> rows) throws IOException {
        Set<String> scopes = new LinkedHashSet<String>();
        List<SyncLog.Row> all = new ArrayList<SyncLog.Row>(rows);
        for (int start = 0; start < all.size(); start += BATCH) {
            List<SyncLog.Row> some = all.subList(start, Math.min(all.size(), start + BATCH));
            for (int attempt = 1; ; attempt++) {
                SessionImpl session = session();
                try {
                    session.beginTransaction();
                    Collection<String> changed = log.record(((BackendSqlAccess) session.sqlAccess()).reading(),
                            session.models(), some);
                    session.commitTransaction();
                    scopes.addAll(changed);
                    break;
                } catch (IOException error) {
                    if (attempt >= ATTEMPTS || !again(error)) {
                        throw error;
                    }
                } catch (PersistenceException error) {
                    if (attempt >= ATTEMPTS || !again(error)) {
                        throw error;
                    }
                } finally {
                    SyncLog.close(session);
                }
            }
        }
        return scopes;
    }

    /// Records rows that were stored while the server was starting. It runs
    /// after their commit, where the thread's transaction is over.
    private void late(final Collection<SyncLog.Row> rows) {
        try {
            Object scopes = Transactions.execute(Propagation.NOT_SUPPORTED, false, -1, Isolation.DEFAULT,
                    new Transactions.Work() {
                        @Override
                        public Object run() throws Exception {
                            return record(rows);
                        }
                    });
            log.changed(strings(scopes));
        } catch (Exception error) {
            LOG.error("sync: rows stored while the server started were not recorded", error);
        }
    }

    private static Collection<String> strings(Object values) {
        List<String> result = new ArrayList<String>();
        for (Object value : (Collection<?>) values) {
            result.add(String.valueOf(value));
        }
        return result;
    }

    private SessionImpl session() {
        return (SessionImpl) entities.openSession();
    }

    /// Records every row of an entity as changed, so that devices read them
    /// again, and those that are no longer stored as deleted. For rows written by
    /// something other than an ORM session, such as a migration, an import or
    /// another program, and after a release whose [SyncRules#scopesOf] puts
    /// stored rows into other scopes.
    ///
    /// Also for what a release wrote that did not have the entity as `@Synced`
    /// yet, while a newer one was already running or after a return to the older
    /// one. The rows are only looked for by themselves the first time.
    public static void touchAll(EntityManager entities, Class<?> entity) throws IOException {
        EntityModel<?> model = Models.snapshot().get(entity.getName());
        if (model == null || model.syncName() == null) {
            throw new IllegalArgumentException("Not a @Synced entity: " + entity.getName());
        }
        if (!(Models.rowObserver() instanceof SyncObserver)) {
            throw new IllegalStateException("Sync is not open");
        }
        SessionImpl session = (SessionImpl) entities.openSession();
        try {
            if (!((SyncObserver) Models.rowObserver()).hears(((BackendSqlAccess) session.sqlAccess()).source())) {
                throw new IllegalStateException("Sync is not open for the database of this EntityManager");
            }
            List<SyncLog.Row> rows = rows(session, model);
            // Before the first server of a database is opened it has no log.
            Collection<String> deleted = session.sqlAccess().describe(SyncLog.CHANGES).isEmpty()
                    ? new ArrayList<String>() : SyncLog.keys(session.sqlAccess(), model.syncName());
            for (SyncLog.Row row : rows) {
                deleted.remove(SyncCodec.key(model, row.id));
            }
            for (String key : deleted) {
                if (isUsable(model, key)) {
                    rows.add(new SyncLog.Row(model, SyncCodec.id(model, key), null, false));
                } else {
                    LOG.warn("sync: " + model.syncName() + " had another identifier when its row {} was recorded, so"
                            + " devices are not told that it is gone", key);
                }
            }
            for (int start = 0; start < rows.size(); start += BATCH) {
                // As a write of the session would be: inside the caller's
                // transaction it is recorded, and told, when that one commits.
                session.beginTransaction();
                SyncObserver observer = (SyncObserver) Models.rowObserver();
                Object note = observer.touched(session, rows.subList(start, Math.min(rows.size(), start + BATCH)));
                session.commitTransaction();
                observer.committed(note);
            }
        } finally {
            session.close();
        }
    }

    /// Records the rows an entity had before it was synced. That it was done is
    /// noted at the end, so a start that was stopped halfway does it again. Once
    /// noted it is not done again: a row in no scope is not in the log either, so
    /// what is missing there could only be found by asking the rules about every
    /// row at every start. See [#touchAll].
    private void index(EntityModel<?> model) throws IOException {
        String mark = SyncLog.OWN + "indexed:" + model.syncName();
        SessionImpl session = session();
        try {
            SqlAccess sql = session.sqlAccess();
            if (number(session, "SELECT COUNT(*) FROM " + sql.quote(SyncLog.SCOPES) + " WHERE " + sql.quote("scope")
                    + " = ?", mark).longValue() != 0) {
                return;
            }
            record(rows(session, model));
            session.beginTransaction();
            SyncLog.reserve(sql, mark, 1);
            session.commitTransaction();
        } finally {
            session.close();
        }
    }

    /// Every stored row of an entity, of every tenant.
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static List<SyncLog.Row> rows(SessionImpl session, EntityModel model) throws IOException {
        SqlAccess sql = session.sqlAccess();
        StringBuilder columns = new StringBuilder();
        int[] ids = model.idIndexes();
        int[] kinds = new int[ids.length];
        for (int i = 0; i < ids.length; i++) {
            columns.append(i == 0 ? "" : ", ").append(sql.quote(model.attributes()[ids[i]].column));
            kinds[i] = model.attributes()[ids[i]].kind;
        }
        List<SyncLog.Row> result = new ArrayList<SyncLog.Row>();
        for (Object[] row : sql.query("SELECT " + columns + " FROM " + sql.quote(model.table()), new Object[0],
                kinds)) {
            result.add(new SyncLog.Row(model, row.length == 1 ? row[0] : Identifier.of(row), null, false));
        }
        return result;
    }

    private static Long number(SessionImpl session, String statement, Object parameter) throws IOException {
        List<Object[]> rows = session.sqlAccess().query(statement, new Object[] {parameter},
                new int[] {Attribute.BIGINT});
        return Long.valueOf(rows.isEmpty() ? 0 : SyncLog.number(rows.get(0)[0]));
    }

    /// Forgets deletions and removals older than `keepMillis`, files as old that
    /// no row refers to, and the record of
    /// transactions applied before then whose outcome reached the device. A
    /// device that was away longer reads its scopes from the start. What it wrote
    /// meanwhile is still applied, except to a row whose deletion is forgotten,
    /// which is refused as any row is that the user does not read.
    /// [SyncEndpoint] does this daily.
    public void prune(long keepMillis) throws IOException {
        SessionImpl session = session();
        try {
            SyncLog.prune(session, System.currentTimeMillis() - keepMillis);
        } finally {
            session.close();
        }
    }

    /// Cleans up, once more for each time another transaction was in the way. If
    /// that does not help it is due again when the last one began `sooner`
    /// milliseconds earlier than it did, rather than in a whole period.
    void pruneOrPostpone(long keep, long sooner) throws IOException {
        boolean done = false;
        try {
            for (int attempt = 1; !done; attempt++) {
                try {
                    prune(keep);
                    done = true;
                } catch (IOException error) {
                    if (attempt >= PRUNES || !ConcurrencyFailureException.isCauseOf(error)) {
                        throw error;
                    }
                } catch (PersistenceException error) {
                    if (attempt >= PRUNES || !ConcurrencyFailureException.isCauseOf(error)) {
                        throw error;
                    }
                }
            }
        } finally {
            if (!done) {
                postpone(sooner);
            }
        }
    }

    /// Fails with a line in the log: what made the clean-up fail is what its
    /// caller is to see.
    private void postpone(long sooner) {
        try {
            SessionImpl session = session();
            try {
                session.beginTransaction();
                SyncLog.pruneSooner(session.sqlAccess(), sooner);
                session.commitTransaction();
            } finally {
                session.close();
            }
        } catch (IOException error) {
            LOG.warn("sync: the next clean-up is a day away", error);
        } catch (RuntimeException error) {
            LOG.warn("sync: the next clean-up is a day away", error);
        }
    }

    boolean isPruneDue(long period) throws IOException {
        SessionImpl session = session();
        try {
            session.beginTransaction();
            boolean due = SyncLog.isPruneDue(session.sqlAccess(), period);
            session.commitTransaction();
            return due;
        } finally {
            session.close();
        }
    }

    /// Forgets what sync itself keeps about a user, for when an account is
    /// deleted: which changes were sent under this name, and which values lost a
    /// conflict. That record is otherwise kept for the time given to [#prune], and
    /// until the user's device has the outcome, which a lost one never does. The
    /// rows are the application's to
    /// delete, and scopes named after the user go once they hold no row. The name
    /// itself stays in one record until the first [#prune] that comes more than ten
    /// minutes later, which also removes what a request still under way left behind. So do not give the
    /// name to a new account in those ten minutes: what that one sent would be
    /// forgotten as well, and a change it sends again applied twice.
    ///
    /// A file the user sent belongs to the rows that refer to it, and other users
    /// may read it with them. Once no row does, because the application deleted
    /// them or cleared the field, it goes after the time given to [#prune].
    ///
    /// With a tenant in `TenantContext` it is the user of this name in that
    /// tenant, and otherwise the one of every tenant.
    ///
    /// In a transaction of the caller it is part of that one.
    public static void forgetUser(EntityManager entities, String user) throws IOException {
        if (user == null) {
            throw new IllegalArgumentException("Which user is to be forgotten?");
        }
        if (user.length() == 0 || user.length() > SyncLog.MAX_NAME || user.endsWith(" ")) {
            // Such a user cannot sync, so there is nothing. The columns do not hold
            // every one of these, and SQL Server would take one that ends in a
            // space for the user whose name is the same without it.
            return;
        }
        SessionImpl session = (SessionImpl) entities.openSession();
        try {
            session.beginTransaction();
            SyncLog.forget(session.sqlAccess(), user);
            session.commitTransaction();
        } finally {
            session.close();
        }
    }

    /// Answers one sync request of `user`, who has been authenticated already.
    /// The request and the answer are the JSON objects of the protocol.
    ///
    /// Each change is a transaction of its own, which the answer tells the device
    /// of, so it cannot be called inside one: that could still take them back.
    public Map<String, Object> sync(String user, Map<?, ?> request) throws IOException {
        if (user == null || user.length() == 0) {
            throw new IllegalArgumentException("Sync needs a signed-in user");
        }
        if (Transactions.isActive()) {
            throw new IllegalStateException("Sync cannot be called inside a transaction");
        }
        if (user.length() > SyncLog.MAX_NAME) {
            throw new IllegalArgumentException("The name of a user who syncs is limited to " + SyncLog.MAX_NAME
                    + " characters");
        }
        if (user.endsWith(" ")) {
            // SQL Server compares names without the spaces they end in, so this
            // would be another user there.
            throw new IllegalArgumentException("The name of a user who syncs cannot end in a space");
        }
        Room room = new Room();
        List<Object> results = new ArrayList<Object>();
        Map<String, EntityModel<?>> models = Models.snapshot();
        Set<String> refused = new HashSet<String>();
        // Rows that are not here because what creates them was refused.
        Set<String> missing = new HashSet<String>();
        for (Object transaction : list(request.get("push"))) {
            if (room.isFull()) {
                // The device sends what got no result again.
                break;
            }
            Set<String> rows = new HashSet<String>();
            Set<String> created = new HashSet<String>();
            boolean waits = false;
            for (Object op : list(map(transaction).get("ops"))) {
                Map<?, ?> change = map(op);
                String row = change.get("e") + "|" + change.get("k");
                waits |= refused.contains(row) || !missing.isEmpty() && Ops.refers(models, change, missing);
                rows.add(row);
                if (change.get("b") == null && change.get("a") != null) {
                    created.add(row);
                }
            }
            String status = "waits";
            if (waits) {
                // It was made on top of the refused change, which the user is
                // to settle first. The device holds it back from now on.
                results.add(result(text(map(transaction).get("id")), status, null));
            } else {
                Map<String, Object> result = push(user, map(transaction), room);
                status = String.valueOf(result.get("status"));
                results.add(result);
            }
            if ("retry".equals(status)) {
                // Later ones may build on it, so they wait with it.
                break;
            }
            if (!"ok".equals(status)) {
                refused.addAll(rows);
                missing.addAll(created);
            }
        }
        Map<String, Object> answer = new LinkedHashMap<String, Object>();
        // The device names it in every request from now on.
        answer.put("user", user);
        answer.put("results", results);
        confirm(user, list(request.get("seen")), answer);
        wanted(user, list(request.get("want")), room, answer);
        if (results.isEmpty() && room.isFull()) {
            // One goes anyway, or a device that cannot store the rows it asks for
            // would never get another one.
            room.left = 1;
        }
        pull(user, map(request.get("scopes")), limit(request.get("limit")), room, answer);
        // Last, so that the device sees whether all of it arrived.
        answer.put("end", "1");
        return answer;
    }

    /// Notes which outcomes the device has, so that they can be forgotten.
    ///
    /// The changes of the request are applied, so others in the way do not keep the
    /// device from its answer: without `seen` it tells the same again next time.
    private void confirm(String user, List<?> seen, Map<String, Object> answer) throws IOException {
        if (seen.isEmpty()) {
            return;
        }
        // In one order for every request, since each locks its rows.
        TreeSet<String> uids = new TreeSet<String>();
        for (Object uid : seen) {
            uids.add(String.valueOf(uid));
        }
        for (int attempt = 1; attempt <= CONFIRMS; attempt++) {
            try {
                confirm(user, uids);
                answer.put("seen", new ArrayList<Object>(uids));
                return;
            } catch (IOException error) {
                if (!ConcurrencyFailureException.isCauseOf(error)) {
                    throw error;
                }
            } catch (PersistenceException error) {
                if (!ConcurrencyFailureException.isCauseOf(error)) {
                    throw error;
                }
            }
        }
    }

    private void confirm(String user, Collection<String> uids) throws IOException {
        SessionImpl session = session();
        try {
            SqlAccess sql = session.sqlAccess();
            session.beginTransaction();
            String tenant = SyncLog.tenant(sql);
            String theirs = "UPDATE " + sql.quote(SyncLog.APPLIED) + " SET " + sql.quote("confirmed") + " = 1 WHERE "
                    + sql.quote("uid") + " = ? AND " + sql.quote("who") + " = ? AND " + sql.quote("tenant")
                    + (tenant == null ? " IS NULL" : " = ?");
            for (String uid : uids) {
                sql.execute(theirs, tenant == null ? new Object[] {uid, user} : new Object[] {uid, user, tenant});
            }
            session.commitTransaction();
        } finally {
            SyncLog.close(session);
        }
    }

    private static int limit(Object value) {
        int limit = MAX_PAGE;
        if (value != null) {
            try {
                limit = Integer.parseInt(String.valueOf(value));
            } catch (NumberFormatException error) {
                limit = MAX_PAGE;
            }
        }
        return limit < 1 ? 1 : Math.min(limit, MAX_PAGE);
    }

    // ---------------------------------------------------------------- push

    /// How much may still go into the answer to a request.
    private static final class Room {
        int left = MAX_ANSWER;

        boolean isFull() {
            return left <= 0;
        }

        void take(int size) {
            left -= size;
        }
    }

    /// The conflicts of a transaction.
    private static final class Conflicts {
        final List<Object> all = new ArrayList<Object>();
        private final Room room;

        Conflicts(Room room) {
            this.room = room;
        }

        void add(Map<String, Object> conflict) {
            all.add(conflict);
            room.take(length(conflict));
        }

        /// A field both sides changed. The server's value is left out for a user
        /// who does not read the row, and when there is no room for it: then the
        /// row brings it when the server's won.
        void field(EntityModel<?> model, String key, String field, Map<String, String> base,
                   Map<String, String> device, String server, boolean read, boolean deviceWon) {
            add(conflict(model, key, field, base, device, read && !room.isFull() ? server : null, deviceWon));
        }
    }

    /// About how many characters a conflict is.
    private static int length(Object value) {
        int length = 16;
        if (value instanceof Map) {
            for (Object each : ((Map<?, ?>) value).values()) {
                length += length(each);
            }
        } else if (value != null) {
            length += String.valueOf(value).length();
        }
        return length;
    }

    private Map<String, Object> push(String user, Map<?, ?> transaction, Room room) {
        String uid = text(transaction.get("id"));
        if (uid == null || uid.length() == 0 || uid.length() > SyncLog.MAX_NAME || uid.endsWith(" ")
                || uid.regionMatches(true, 0, SyncLog.OWN, 0, SyncLog.OWN.length())) {
            return result(String.valueOf(uid), "refused", "The change has no usable id.");
        }
        Ops ops = new Ops(list(transaction.get("ops")));
        int left = room.left;
        for (int attempt = 1; ; attempt++) {
            SessionImpl session = session();
            room.left = left;
            ops.begun = false;
            try {
                byte[] known = outcome(session, user, uid);
                if (known != null) {
                    Map<String, Object> result = stringKeys(Json.parseObject(new String(known, "UTF-8")));
                    if ("ok".equals(result.get("status"))) {
                        for (Object conflict : list(result.get("conflicts"))) {
                            room.take(length(conflict));
                        }
                        rows(session, SyncLog.scopesFor(rules, user, session), transaction, result, room);
                    }
                    return result;
                }
                return apply(session, user, uid, transaction, ops, room);
            } catch (Refusal refusal) {
                room.left = left; // NOPMD RestoreOutsideFinally - each way out of the attempt restores it
                return refused(session, user, uid, refusal.getMessage(), refusal.recorded);
            } catch (IOException error) {
                if (!ops.isWorthAnother(error, attempt, session.models())) {
                    room.left = left; // NOPMD RestoreOutsideFinally - each way out of the attempt restores it
                    return failed(session, user, uid, error, ops.begun);
                }
            } catch (RuntimeException error) {
                if (!ops.isWorthAnother(error, attempt, session.models())) {
                    room.left = left; // NOPMD RestoreOutsideFinally - each way out of the attempt restores it
                    return failed(session, user, uid, error, ops.begun);
                }
            } finally {
                SyncLog.close(session);
            }
        }
    }

    /// The changes of a transaction in the order they are made. The device made
    /// them in one it does not tell, since it sends one change per row: one row may
    /// take a unique value that another only gives up afterwards. So one the
    /// database does not accept is made last, with what builds on it behind it, and
    /// all of them are tried again.
    private static final class Ops {
        final List<Object> all;
        /// Which one is being made.
        int at;
        /// Whether the database took the first statement of this attempt.
        boolean begun;
        private int moves;
        private int repeats;
        /// The rows that were tried to be created once more as they are.
        private final Set<String> created = new HashSet<String>();

        Ops(List<?> all) {
            this.all = new ArrayList<Object>(all);
        }

        boolean isWorthAnother(Exception error, int attempt, Map<String, EntityModel<?>> models) {
            if (again(error)) {
                return attempt - moves - created.size() < ATTEMPTS;
            }
            if (DataIntegrityViolationException.isCauseOf(error)) {
                repeats += at + 1;
                Map<?, ?> op = at < all.size() ? map(all.get(at)) : null;
                if (op != null && op.get("b") == null && repeats <= REPEATS
                        && created.add(text(op.get("e")) + "|" + text(op.get("k")))) {
                    // Another device may have created it at this moment. Then it is
                    // there now, and this is an edit to it.
                    return true;
                }
                if (moves >= all.size() || repeats > REPEATS || !postpone(models)) {
                    return false;
                }
                moves++;
                return true;
            }
            // A connection that was lost, say. The same again is for good.
            return !(error instanceof ResponseStatusException && ((ResponseStatusException) error).getStatus() < 500)
                    && attempt - moves - created.size() < 2;
        }

        /// Moves the change that is being made behind the others, and those to the
        /// same row or to one that refers to it, in their order, behind that.
        /// False when no other one is left to go first.
        private boolean postpone(Map<String, EntityModel<?>> models) {
            if (at >= all.size()) {
                return false;
            }
            Set<String> names = new HashSet<String>();
            List<Object> later = new ArrayList<Object>();
            List<Object> sooner = new ArrayList<Object>(all.subList(0, at));
            for (int i = at; i < all.size(); i++) {
                Map<?, ?> op = map(all.get(i));
                String name = text(op.get("e")) + "|" + text(op.get("k"));
                if (i == at || names.contains(name) || refers(models, op, names)) {
                    names.add(name);
                    later.add(all.get(i));
                } else {
                    sooner.add(all.get(i));
                }
            }
            if (sooner.size() == at) {
                return false;
            }
            all.clear();
            all.addAll(sooner);
            all.addAll(later);
            return true;
        }

        private static boolean refers(Map<String, EntityModel<?>> models, Map<?, ?> op, Set<String> names) {
            EntityModel<?> model = SyncCodec.named(models, text(op.get("e")));
            if (model == null || op.get("a") == null) {
                return false;
            }
            for (Relationship relation : model.relationships()) {
                try {
                    if (names.contains(SyncCodec.target(models, model, relation, map(op.get("a"))))) {
                        return true;
                    }
                } catch (IOException error) {
                    // It is refused for this value when its turn comes.
                    LOG.debug("sync: a reference that cannot be read", error);
                }
            }
            return false;
        }
    }

    /// Whether another transaction got in the way: a lock, a stale version, or
    /// the same change arriving twice at once.
    private static boolean again(Exception error) {
        return ConcurrencyFailureException.isCauseOf(error) || error instanceof OptimisticLockException
                || error instanceof Duplicate;
    }

    /// Records a refusal, so that a copy of the request that arrives late is not
    /// applied after the user gave the change up. A device that tries again
    /// after a repair sends a new id.
    private static Map<String, Object> refused(SessionImpl session, String user, String uid, String reason,
                                               boolean recorded) {
        Map<String, Object> result = result(uid, "refused", reason);
        if (recorded) {
            return result;
        }
        try {
            if (session.isTransactionActive()) {
                session.rollbackTransaction();
            }
            session.clear();
            session.beginTransaction();
            SqlAccess sql = session.sqlAccess();
            sql.execute("INSERT INTO " + sql.quote(SyncLog.APPLIED) + " (" + sql.quote("uid") + ", "
                    + sql.quote("who") + ", " + sql.quote("tenant") + ", " + sql.quote("applied") + ", "
                    + sql.quote("confirmed") + ", " + sql.quote("outcome") + ") VALUES (?, ?, ?, ?, 0, ?)",
                    new Object[] {uid, user, SyncLog.tenant(sql), Long.valueOf(System.currentTimeMillis()),
                        Json.write(result).getBytes("UTF-8")});
            session.commitTransaction();
            return result;
        } catch (IOException error) {
            LOG.warn("sync: could not record the refusal of {}", uid, error);
        } catch (RuntimeException error) {
            LOG.warn("sync: could not record the refusal of {}", uid, error);
        }
        // Unrecorded it is not final, so the device keeps the change queued.
        return result(uid, "retry", "The server could not store this change.");
    }

    /// A change that other transactions kept in the way of may succeed later, and
    /// so may one that was never looked at, because there was no connection for it,
    /// say. So may any while the database takes nothing, which [#refused] finds out.
    /// Anything else would fail again, and since a device sends its changes in
    /// order, nothing after this one would ever arrive. So it is refused, and the
    /// user can try it again.
    private static Map<String, Object> failed(SessionImpl session, String user, String uid, Exception error,
                                              boolean begun) {
        if (again(error) || !begun) {
            LOG.error("sync: could not apply {}", uid, error);
            return result(uid, "retry", "The server could not store this change.");
        }
        if (error instanceof Hidden) {
            LOG.warn("sync: refused {}, whose user does not read the row", uid, error);
            return refused(session, user, uid, GONE, false);
        }
        if (DataIntegrityViolationException.isCauseOf(error)) {
            LOG.warn("sync: refused {}", uid, error);
            return refused(session, user, uid, "The server's database does not accept this change.", false);
        }
        if (error instanceof ResponseStatusException && ((ResponseStatusException) error).getStatus() < 500) {
            LOG.warn("sync: refused {}", uid, error);
            String reason = ((ResponseStatusException) error).getReason();
            return refused(session, user, uid, reason == null || reason.length() == 0
                    ? "Some information is missing or not valid." : reason, false);
        }
        LOG.error("sync: could not apply {}", uid, error);
        return refused(session, user, uid, "The server could not process this change.", false);
    }

    /// What became of a change this user sent before, or null. The user of the same
    /// name in another tenant is somebody else.
    private static byte[] outcome(SessionImpl session, String user, String uid) throws IOException {
        SqlAccess sql = session.sqlAccess();
        List<Object[]> rows = sql.query("SELECT " + sql.quote("who") + ", " + sql.quote("outcome") + ", "
                + sql.quote("tenant") + " FROM "
                + sql.quote(SyncLog.APPLIED) + " WHERE " + sql.quote("uid") + " = ?", new Object[] {uid},
                new int[] {Attribute.TEXT, Attribute.BLOB, Attribute.TEXT});
        if (rows.isEmpty()) {
            return null;
        }
        String tenant = SyncLog.tenant(sql);
        if (!user.equals(rows.get(0)[0])
                || !(tenant == null ? rows.get(0)[2] == null : tenant.equals(rows.get(0)[2]))) {
            throw new Refusal("This change was sent by somebody else.", true);
        }
        return (byte[]) rows.get(0)[1];
    }

    private Map<String, Object> apply(SessionImpl session, String user, String uid, Map<?, ?> transaction, Ops ops,
                                      Room room) throws IOException {
        session.beginTransaction();
        SqlAccess sql = session.sqlAccess();
        // First, so that a second copy of the request waits here for the first
        // one, and so that SQLite takes its write lock before anything is read.
        try {
            sql.execute("INSERT INTO " + sql.quote(SyncLog.APPLIED) + " (" + sql.quote("uid") + ", "
                    + sql.quote("who") + ", " + sql.quote("tenant") + ", " + sql.quote("applied") + ", "
                    + sql.quote("confirmed") + ") VALUES (?, ?, ?, ?, 0)",
                    new Object[] {uid, user, SyncLog.tenant(sql), Long.valueOf(System.currentTimeMillis())});
        } catch (IOException error) {
            if (DataIntegrityViolationException.isCauseOf(error)) {
                throw new Duplicate(error);
            }
            throw error;
        }
        ops.begun = true;
        Collection<String> scopes = SyncLog.scopesFor(rules, user, session);
        Conflicts conflicts = new Conflicts(room);
        for (ops.at = 0; ops.at < ops.all.size(); ops.at++) {
            Map<?, ?> op = map(ops.all.get(ops.at));
            String name = text(op.get("e"));
            String key = text(op.get("k"));
            EntityModel<?> model = SyncCodec.named(session.models(), name);
            if (model == null) {
                throw new Refusal(UNKNOWN + name);
            }
            // To some databases a key that ends in a space is the one without it.
            if (key == null || key.length() == 0 || key.length() > SyncLog.MAX_NAME || key.endsWith(" ")) {
                throw new Refusal("The item has no usable identifier.");
            }
            write(session, user, scopes, model, key, op, conflicts);
            store(session, Store.FLUSH, null);
            if (ops.at + 1 < ops.all.size()) {
                // A list somebody creates and what they put on it can come in one
                // transaction, and it is the first that lets them have the second.
                scopes.addAll(SyncLog.scopesFor(rules, user, session));
            }
        }
        Map<String, Object> result = result(uid, "ok", null);
        if (!conflicts.all.isEmpty()) {
            result.put("conflicts", conflicts.all);
        }
        sql.execute("UPDATE " + sql.quote(SyncLog.APPLIED) + " SET " + sql.quote("outcome") + " = ? WHERE "
                + sql.quote("uid") + " = ?", new Object[] {Json.write(result).getBytes("UTF-8"), uid});
        rows(session, SyncLog.scopesFor(rules, user, session), transaction, result, room);
        session.commitTransaction();
        return result;
    }

    /// Adds the rows a transaction touched as they are now, so that the device's
    /// next change starts from them and not from what it guessed. They are not
    /// recorded with the outcome: by the time a change is sent again its device
    /// may have read newer versions, and must not go back to these.
    ///
    /// A device sends only the fields that changed, and gets whole rows. Those
    /// there is no room for are only named, and it asks for them, see [#wanted].
    private void rows(SessionImpl session, Collection<String> scopes, Map<?, ?> transaction,
                      Map<String, Object> result, Room room) throws IOException {
        Map<String, Object> rows = new LinkedHashMap<String, Object>();
        for (Object item : list(transaction.get("ops"))) {
            Map<?, ?> op = map(item);
            String key = text(op.get("k"));
            EntityModel<?> model = SyncCodec.named(session.models(), text(op.get("e")));
            if (model == null || key == null || rows.containsKey(model.syncName() + "|" + key)) {
                continue;
            }
            Map<String, Object> row;
            if (!room.isFull()) {
                row = visible(session, scopes, model, key);
                room.take(size(row));
            } else {
                row = gone(model.syncName(), key);
                row.put("later", "1");
            }
            rows.put(model.syncName() + "|" + key, row);
        }
        result.put("rows", new ArrayList<Object>(rows.values()));
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private void write(SessionImpl session, String user, Collection<String> scopes, EntityModel model, String key,
                       Map<?, ?> op, Conflicts conflicts) throws IOException {
        Object id = identifier(model, key);
        Map<String, String> base = fields(model, op.get("b"));
        Map<String, String> wanted = fields(model, op.get("a"));
        Object entity = lock(session, model, id);
        Collection<String> before = SyncLog.scopes(session, model, key);
        if (entity == null) {
            if (op.get("a") == null) {
                requireKnown(session, scopes, model, key);
                return;
            }
            if (op.get("b") != null) {
                requireKnown(session, scopes, model, key);
                // Deleted here while the device edited it. Its values are in the
                // conflict, and the row in the answer says it is gone.
                conflicts.add(conflict(model, key, null, base, wanted, null, false));
                return;
            }
            insert(session, user, scopes, model, key, wanted);
            return;
        }
        // To somebody who never had it, any reason would tell that there is such a
        // row, and so would what the database says of a value: a query of the rules
        // has the session write the row before they have said no. Who had it may
        // hear why it left them. Asked now, since nothing can be after a failure.
        boolean known = !Collections.disjoint(before, scopes) || isKnown(session, scopes, model, key);
        try {
            if (op.get("a") == null) {
                delete(session, user, scopes, before, model, key, entity, base, conflicts);
            } else {
                update(session, user, scopes, before, model, key, entity, base, wanted, conflicts);
            }
        } catch (Refusal error) {
            throw known ? error : new Refusal(GONE, error);
        } catch (RuntimeException error) {
            if (known || again(error)) {
                throw error;
            }
            throw new Hidden(error);
        } catch (IOException error) {
            if (known || again(error)) {
                throw error;
            }
            throw new Hidden(error);
        }
    }

    private enum Store { PERSIST, MERGE, REMOVE, FLUSH }

    /// Has the session store something. What its mapping does not accept is the
    /// device's to correct; anything that fails while the rules run is not.
    private static void store(SessionImpl session, Store how, Object entity) {
        try {
            switch (how) {
                case PERSIST:
                    session.persist(entity);
                    break;
                case MERGE:
                    session.merge(entity);
                    break;
                case REMOVE:
                    session.remove(entity);
                    break;
                default:
                    session.flush();
                    break;
            }
        } catch (OptimisticLockException error) {
            throw error;
        } catch (MissingTenantException error) {
            throw error;
        } catch (TenantMismatchException error) {
            throw error;
        } catch (PersistenceException error) {
            if (error.getCause() == null) {
                throw new Refusal(REQUIRED, error);
            }
            throw error;
        }
    }

    /// Refuses an empty value where one is required. Asked before the rules are:
    /// a query of theirs has the session write the row, and it would be theirs
    /// that fails.
    private static void requireValues(EntityModel<?> model, Map<String, String> fields) {
        for (Map.Entry<String, String> field : fields.entrySet()) {
            if (field.getValue() == null && !model.attributes()[model.index(field.getKey())].nullable) {
                throw new Refusal(REQUIRED);
            }
        }
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private void update(SessionImpl session, String user, Collection<String> scopes, Collection<String> before,
                        EntityModel model, String key, Object entity, Map<String, String> base,
                        Map<String, String> wanted, Conflicts conflicts) throws IOException {
        Object[] stored = session.storedRow(entity);
        Map<String, String> current = SyncCodec.row(model, stored);
        List<String> changes = SyncCodec.changed(model, base, wanted);
        List<String> assigned = new ArrayList<String>();
        Map<String, String> target = new LinkedHashMap<String, String>();
        List<String> contested = new ArrayList<String>();
        List<String> lost = new ArrayList<String>();
        references(session, model, changes, current, base, wanted, target, assigned, contested);
        for (String field : changes) {
            int index = model.index(field);
            Attribute attribute = model.attributes()[index];
            // A counter that already stands where the device's does got there by
            // other increments, and the device's are still to be added.
            if (!model.syncCounter(index) && SyncCodec.same(attribute, current.get(field), wanted.get(field))) {
                continue;
            }
            if (attribute.id) {
                throw new Refusal("The identifier of an item cannot change.");
            }
            if (model.syncCounter(index)) {
                target.put(field, count(attribute, current.get(field), base.get(field), wanted.get(field)));
            } else {
                target.put(field, wanted.get(field));
                if (!SyncCodec.same(attribute, current.get(field), base.get(field))) {
                    contested.add(field);
                }
            }
            assigned.add(field);
        }
        boolean read = !Collections.disjoint(before, scopes);
        for (String field : new ArrayList<String>(contested)) {
            Relationship relation = relationOf(session, model, model.index(field));
            if (relation != null && isLost(session, scopes, model, relation, target, stored)) {
                // The device's value cannot be stored, so there is nothing to ask.
                conflicts.field(model, key, field, base, wanted, current.get(field), read, false);
                lost.add(field);
            }
        }
        for (String field : lost) {
            contested.remove(field);
            target.remove(field);
            assigned.remove(field);
        }
        // Asked with the device's values in place. What it loses goes back before
        // the rules see the row that will really be stored.
        if (!contested.isEmpty()) {
            Object proposed = assign(session, scopes, model,
                    SyncLog.attached(session, model, stored), target, stored);
            SyncWrite proposal = new SyncWrite(user, model.hydrate(stored.clone()), proposed,
                    new ArrayList<String>(assigned), scopes, before, SyncLog.scopesOf(rules, proposed, session));
            // By the relationship's first column: a model answers new ones each time.
            Map<Integer, Boolean> decided = new HashMap<Integer, Boolean>();
            for (String field : contested) {
                // The columns of one reference win or lose together.
                Relationship relation = relationOf(session, model, model.index(field));
                Integer column = Integer.valueOf(relation == null ? -1 : relation.column);
                Boolean known = decided.get(column);
                boolean device = relation != null && known != null ? known.booleanValue()
                        : rules.deviceWins(proposal, field, model.syncClientWins(), session);
                decided.put(column, Boolean.valueOf(device));
                conflicts.field(model, key, field, base, wanted, current.get(field), read, device);
                if (!device) {
                    target.remove(field);
                    assigned.remove(field);
                }
            }
        }
        Object copy = model.hydrate(stored.clone());
        requireValues(model, target);
        Object after = assign(session, scopes, model, entity, target, stored);
        // Also when nothing is left to store: an answer that tells a right guess
        // from a wrong one would let anybody find out what a row holds.
        refuse(new SyncWrite(user, copy, after, assigned, scopes, before, SyncLog.scopesOf(rules, after, session)),
                session);
        if (!assigned.isEmpty() && model.immutable()) {
            store(session, Store.MERGE, after);
        }
    }

    /// Takes the references of several columns out of `changes` and treats each as
    /// the one value it is: half of the device's and half of the server's would
    /// name a row that nobody chose. An app sends all columns of one it changed.
    private static void references(SessionImpl session, EntityModel<?> model, List<String> changes,
                                   Map<String, String> current, Map<String, String> base,
                                   Map<String, String> wanted, Map<String, String> target, List<String> assigned,
                                   List<String> contested) {
        for (Relationship relation : model.relationships()) {
            int width = relation.column < 0 ? 0
                    : session.models().get(relation.target.getName()).idIndexes().length;
            List<String> fields = new ArrayList<String>();
            boolean changed = false;
            boolean arrived = true;
            boolean met = false;
            for (int part = 0; width > 1 && part < width; part++) {
                Attribute column = model.attributes()[relation.column + part];
                fields.add(column.field);
                changed |= changes.contains(column.field);
                if (wanted.containsKey(column.field)) {
                    arrived &= SyncCodec.same(column, current.get(column.field), wanted.get(column.field));
                    met |= !SyncCodec.same(column, current.get(column.field), base.get(column.field));
                }
            }
            if (!changed) {
                continue;
            }
            for (String field : fields) {
                changes.remove(field);
                if (!arrived && wanted.containsKey(field)) {
                    if (model.attributes()[model.index(field)].id) {
                        throw new Refusal("The identifier of an item cannot change.");
                    }
                    target.put(field, wanted.get(field));
                    assigned.add(field);
                    if (met) {
                        contested.add(field);
                    }
                }
            }
        }
    }

    /// A row that is not there, or not theirs, is only spoken of to users who had
    /// it: others get one and the same answer.
    private static void requireKnown(SessionImpl session, Collection<String> scopes, EntityModel<?> model, String key)
            throws IOException {
        if (!isKnown(session, scopes, model, key)) {
            throw new Refusal(GONE);
        }
    }

    /// Whether a row is or was in one of `scopes`.
    private static boolean isKnown(SessionImpl session, Collection<String> scopes, EntityModel<?> model, String key)
            throws IOException {
        SqlAccess sql = session.sqlAccess();
        for (Object[] row : sql.query("SELECT " + sql.quote("scope") + " FROM " + sql.quote(SyncLog.CHANGES)
                + " WHERE " + sql.quote("entity") + " = ? AND " + sql.quote("row_key") + " = ?",
                new Object[] {model.syncName(), key}, new int[] {Attribute.TEXT})) {
            if (scopes.contains((String) row[0])) {
                return true;
            }
        }
        return false;
    }

    private static Object identifier(EntityModel<?> model, String key) {
        try {
            return SyncCodec.id(model, key);
        } catch (IOException error) {
            throw new Refusal("The item has no usable identifier.", error);
        }
    }

    private static String count(Attribute attribute, String current, String before, String after) {
        try {
            return SyncCodec.add(attribute, current, before, after);
        } catch (IOException error) {
            throw new Refusal("A value of this item is not valid.", error);
        }
    }

    /// The value of a text a device sent.
    private static Object value(EntityModel<?> model, int index, String text) {
        try {
            Object value = SyncCodec.decode(model.attributes()[index], text);
            if (value == null && model.primitive(index)) {
                throw new Refusal(REQUIRED);
            }
            return value;
        } catch (IOException error) {
            throw new Refusal("A value of this item is not valid.", error);
        }
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private void delete(SessionImpl session, String user, Collection<String> scopes, Collection<String> before,
                        EntityModel<?> model, String key, Object entity, Map<String, String> base,
                        Conflicts conflicts) throws IOException {
        Object[] stored = session.storedRow(entity);
        Map<String, String> current = SyncCodec.row(model, stored);
        SyncWrite write = new SyncWrite(user, model.hydrate(stored.clone()), null, new ArrayList<String>(), scopes,
                before, new ArrayList<String>());
        refuse(write, session);
        // Only what the device knew: an older app does not have every field.
        List<String> changed = SyncCodec.changed(model, current, base);
        Set<Integer> asked = new HashSet<Integer>();
        for (String field : changed) {
            // A reference of several columns is one value, as in an update.
            Relationship relation = relationOf(session, model, model.index(field));
            if (relation != null && !asked.add(Integer.valueOf(relation.column))) {
                continue;
            }
            String name = field;
            for (int i = relation == null ? model.index(field) : relation.column; i < model.index(field); i++) {
                if (base.containsKey(model.attributes()[i].field)) {
                    name = model.attributes()[i].field;
                    break;
                }
            }
            if (!rules.deviceWins(write, name, model.syncClientWins(), session)) {
                // Somebody worked on what the device deleted without having seen it.
                conflicts.add(conflict(model, key, null, base, null, "", false));
                return;
            }
        }
        store(session, Store.REMOVE, entity);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private void insert(SessionImpl session, String user, Collection<String> scopes, EntityModel model, String key,
                        Map<String, String> wanted) throws IOException {
        Object[] id = SyncCodec.keyValues(model, key);
        Attribute[] attributes = model.attributes();
        Object entity;
        if (model.immutable()) {
            Object[] values = new Object[attributes.length];
            for (int i = 0; i < values.length; i++) {
                values[i] = model.primitive(i) ? Long.valueOf(0) : null;
                if (wanted.containsKey(attributes[i].field)) {
                    values[i] = value(model, i, wanted.get(attributes[i].field));
                }
            }
            int[] ids = model.idIndexes();
            for (int i = 0; i < ids.length; i++) {
                values[ids[i]] = id[i];
            }
            entity = model.hydrate(values);
        } else {
            entity = model.create();
            int[] ids = model.idIndexes();
            for (int i = 0; i < ids.length; i++) {
                model.set(entity, ids[i], id[i]);
            }
        }
        Map<String, String> fields = new LinkedHashMap<String, String>(wanted);
        for (int index : model.idIndexes()) {
            fields.remove(attributes[index].field);
        }
        requireValues(model, fields);
        entity = assign(session, scopes, model, entity, fields, null);
        refuse(new SyncWrite(user, null, entity, new ArrayList<String>(wanted.keySet()), scopes,
                new ArrayList<String>(), SyncLog.scopesOf(rules, entity, session)), session);
        store(session, Store.PERSIST, entity);
    }

    /// `entity` with `fields` written; a copy when the entity is a record. What a
    /// reference has in columns that are not among them is in `stored`, which is
    /// null for a row that is new.
    @SuppressWarnings({"unchecked", "rawtypes"})
    private Object assign(SessionImpl session, Collection<String> scopes, EntityModel model, Object entity,
                          Map<String, String> fields, Object[] stored) throws IOException {
        Object result = entity;
        Relationship[] relations = model.relationships();
        for (Map.Entry<String, String> field : fields.entrySet()) {
            int index = model.index(field.getKey());
            if (relation(session, relations, index) < 0) {
                result = model.with(result, index, value(model, index, field.getValue()));
            }
        }
        for (int i = 0; i < relations.length; i++) {
            if (relations[i].column < 0 || !named(session, model, relations[i], fields)) {
                continue;
            }
            Object[] key = reference(session, model, relations[i], fields, stored);
            Object other = key == null ? null : referred(session, scopes, relations[i], key);
            if (other == null && key != null && stored == null && relations[i].target.equals(model.type()) && !model.immutable()
                    && Arrays.equals(key, identifier(model, result))) {
                // The root of a tree that is its own parent. It is not stored yet.
                other = result;
            }
            if (other == null && key != null) {
                throw new Refusal("What this item refers to no longer exists: " + relations[i].field);
            }
            result = model.withRelation(result, i, other);
        }
        return result;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static Object[] identifier(EntityModel model, Object entity) {
        int[] ids = model.idIndexes();
        Object[] result = new Object[ids.length];
        for (int i = 0; i < ids.length; i++) {
            result[i] = model.get(entity, ids[i]);
        }
        return result;
    }

    /// The key a reference gets from `fields`, with what they do not name out of
    /// `stored`. Null when it is to refer to nothing.
    private static Object[] reference(SessionImpl session, EntityModel<?> model, Relationship relation,
                                      Map<String, String> fields, Object[] stored) {
        Object[] key = new Object[session.models().get(relation.target.getName()).idIndexes().length];
        boolean empty = false;
        for (int part = 0; part < key.length; part++) {
            int index = relation.column + part;
            String field = model.attributes()[index].field;
            key[part] = stored != null && !fields.containsKey(field) ? stored[index]
                    : value(model, index, fields.get(field));
            empty |= key[part] == null;
        }
        return empty ? null : key;
    }

    /// The row a reference names, or null when it is not there. One the user does
    /// not read is not there for them, or trying identifiers would tell which
    /// exist. Who may read an entity that is not synced nobody has said, see
    /// SyncRules.refuse.
    @SuppressWarnings({"unchecked", "rawtypes"})
    private Object referred(SessionImpl session, Collection<String> scopes, Relationship relation, Object[] key)
            throws IOException {
        Object other = session.find((Class<Object>) (Class) relation.target,
                key.length == 1 ? key[0] : Identifier.of(key));
        if (other == null || session.models().get(relation.target.getName()).syncName() == null) {
            return other;
        }
        return Collections.disjoint(SyncLog.scopesOf(rules, other, session), scopes) ? null : other;
    }

    /// Whether the device has a reference to a row that is not there for it.
    private boolean isLost(SessionImpl session, Collection<String> scopes, EntityModel<?> model,
                           Relationship relation, Map<String, String> fields, Object[] stored) throws IOException {
        Object[] key = reference(session, model, relation, fields, stored);
        return key != null && referred(session, scopes, relation, key) == null;
    }

    private static Relationship relationOf(SessionImpl session, EntityModel<?> model, int index) {
        int relation = relation(session, model.relationships(), index);
        return relation < 0 ? null : model.relationships()[relation];
    }

    /// The to-one relationship attribute `index` is a key column of, or -1.
    private static int relation(SessionImpl session, Relationship[] relations, int index) {
        for (int i = 0; i < relations.length; i++) {
            if (relations[i].column >= 0 && index >= relations[i].column && index < relations[i].column
                    + session.models().get(relations[i].target.getName()).idIndexes().length) {
                return i;
            }
        }
        return -1;
    }

    private static boolean named(SessionImpl session, EntityModel<?> model, Relationship relation,
                                 Map<String, String> fields) {
        int width = session.models().get(relation.target.getName()).idIndexes().length;
        for (int part = 0; part < width; part++) {
            if (fields.containsKey(model.attributes()[relation.column + part].field)) {
                return true;
            }
        }
        return false;
    }

    private void refuse(SyncWrite write, Session session) {
        String reason = rules.refuse(write, session);
        if (reason != null) {
            throw new Refusal(reason);
        }
    }

    /// The row, locked until the transaction ends: two devices changing the same
    /// field would otherwise both find it as they left it. SQLite has no row
    /// locks and needs none, since only one transaction writes at a time.
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static Object lock(SessionImpl session, EntityModel model, Object id) {
        // The rules may have read it already, before it was locked, and the
        // session would answer with that. Everything written is flushed.
        session.clear();
        if ("sqlite".equals(session.sqlAccess().dialect())) {
            return session.find(model.type(), id);
        }
        return session.find(model.type(), id, LockMode.PESSIMISTIC_WRITE);
    }

    private static Map<String, Object> conflict(EntityModel<?> model, String key, String field,
                                                Map<String, String> base, Map<String, String> device, String server,
                                                boolean deviceWon) {
        Map<String, Object> conflict = new LinkedHashMap<String, Object>();
        conflict.put("e", model.syncName());
        conflict.put("k", key);
        if (field == null) {
            // The whole row: one side deleted it, and the other changed it.
            conflict.put("kind", device == null ? "changed" : "deleted");
            if (device != null) {
                Map<String, String> lost = new LinkedHashMap<String, String>(base);
                lost.putAll(device);
                conflict.put("row", lost);
            }
        } else {
            conflict.put("kind", "field");
            conflict.put("f", field);
            conflict.put("base", base.get(field));
            conflict.put("device", device.get(field));
            conflict.put("server", server);
            conflict.put("won", deviceWon ? "device" : "server");
        }
        return conflict;
    }

    private static Map<String, Object> result(String uid, String status, String reason) {
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("id", uid);
        result.put("status", status);
        if (reason != null) {
            result.put("reason", reason);
        }
        return result;
    }

    // ---------------------------------------------------------------- pull

    private void pull(String user, Map<?, ?> cursors, int limit, Room room, Map<String, Object> answer)
            throws IOException {
        SessionImpl session = session();
        try {
            SqlAccess sql = session.sqlAccess();
            Map<String, Object> scopes = new LinkedHashMap<String, Object>();
            List<Object> rows = new ArrayList<Object>();
            int left = limit;
            boolean more = false;
            Collection<String> mine = SyncLog.scopesFor(rules, user, session);
            List<String> waiting = new ArrayList<String>(new TreeSet<String>(mine));
            while (!waiting.isEmpty()) {
                String scope = waiting.get(0);
                List<Object[]> state = sql.query("SELECT " + sql.quote("seq") + ", " + sql.quote("pruned") + " FROM "
                        + sql.quote(SyncLog.SCOPES) + " WHERE " + sql.quote("scope") + " = ?", new Object[] {scope},
                        new int[] {Attribute.BIGINT, Attribute.BIGINT});
                long head = state.isEmpty() ? 0 : SyncLog.number(state.get(0)[0]);
                long pruned = state.isEmpty() ? 0 : SyncLog.number(state.get(0)[1]);
                Map<?, ?> cursor = map(cursors.get(scope));
                long read = longOf(cursor.get("seq"));
                // Where the log ended when the device began reading from zero:
                // it holds nothing that was removed before then.
                long from = longOf(cursor.get("from"));
                boolean reset = Math.max(read, from) < pruned || read > head;
                if (cursor.isEmpty() || reset) {
                    read = 0;
                    from = head;
                }
                boolean behind = false;
                if (left == 0 || room.isFull()) {
                    behind = read < head;
                } else if (read < head) {
                    long start = read;
                    List<Object[]> page = page(sql, scope, start, left + 1);
                    int count = Math.min(left, page.size());
                    behind = page.size() > left;
                    // What the session read before its entry may be older.
                    session.clear();
                    List<Map<String, Object>> found = new ArrayList<Map<String, Object>>();
                    for (int i = 0; i < count; i++) {
                        Object[] entry = page.get(i);
                        EntityModel<?> model = SyncCodec.named(session.models(), (String) entry[1]);
                        Map<String, Object> row = null;
                        if (model == null ? SyncLog.number(entry[3]) != 0 : isUsable(model, (String) entry[2])) {
                            row = SyncLog.number(entry[3]) != 0 ? gone((String) entry[1], (String) entry[2])
                                    : row(session, model, (String) entry[2]);
                        }
                        found.add(row);
                        room.take(size(row));
                        if (room.isFull() && i + 1 < page.size()) {
                            count = i + 1;
                            behind = true;
                        }
                    }
                    // What a row holds was read after its entry. If the entry is
                    // still the same one, nothing changed in between; if not,
                    // the row may have become somebody else's, and what is to
                    // be known about it here comes with a later number.
                    Set<String> same = new HashSet<String>();
                    for (Object[] entry : page(sql, scope, start, count)) {
                        same.add(name(entry));
                    }
                    if (Math.max(start, from) < pruned(sql, scope)) {
                        // The clean-up came in between, and what it took away was
                        // not in the page. Then the scope is read from the start.
                        continue;
                    }
                    for (int i = 0; i < count; i++) {
                        Object[] entry = page.get(i);
                        read = SyncLog.number(entry[0]);
                        Map<String, Object> row = found.get(i);
                        if (row == null || !same.contains(name(entry))) {
                            // Null for an entity this release does not have. The
                            // log keeps those of one that is no longer synced, so
                            // it cannot be waited for: a release that adds one is
                            // to run on every server before any device has it.
                            // Null as well for a key from before the entity's
                            // identifier changed, which devices cannot read either.
                            continue;
                        }
                        if (SyncLog.number(entry[3]) != 0) {
                            // Moved between two scopes of this user: it comes
                            // along, so that the device does not lose it until
                            // it has read the other scope.
                            Map<String, Object> elsewhere = moved(session, mine, (String) entry[1],
                                    (String) entry[2]);
                            if (elsewhere != null) {
                                rows.add(elsewhere);
                                room.take(size(elsewhere));
                                if (room.isFull() && i + 1 < count) {
                                    count = i + 1;
                                    behind = true;
                                }
                            }
                        }
                        row.put("s", scope);
                        rows.add(row);
                    }
                    left -= count;
                    if (!behind) {
                        // Some numbers have no row of their own.
                        read = head > read ? head : read;
                    }
                }
                more |= behind;
                Map<String, Object> next = new LinkedHashMap<String, Object>();
                next.put("seq", String.valueOf(read));
                next.put("from", String.valueOf(from));
                if (reset) {
                    next.put("reset", "1");
                }
                if (behind) {
                    next.put("more", "1");
                }
                scopes.put(scope, next);
                waiting.remove(0);
            }
            answer.put("scopes", scopes);
            answer.put("rows", rows);
            if (more) {
                answer.put("more", "1");
            }
        } finally {
            session.close();
        }
    }

    private static long pruned(SqlAccess sql, String scope) throws IOException {
        List<Object[]> rows = sql.query("SELECT " + sql.quote("pruned") + " FROM " + sql.quote(SyncLog.SCOPES)
                + " WHERE " + sql.quote("scope") + " = ?", new Object[] {scope}, new int[] {Attribute.BIGINT});
        return rows.isEmpty() ? 0 : SyncLog.number(rows.get(0)[0]);
    }

    private static List<Object[]> page(SqlAccess sql, String scope, long after, int limit) throws IOException {
        return sql.query("SELECT " + sql.quote("seq") + ", " + sql.quote("entity") + ", " + sql.quote("row_key")
                + ", " + sql.quote("gone") + " FROM " + sql.quote(SyncLog.CHANGES) + " WHERE " + sql.quote("scope")
                + " = ? AND " + sql.quote("seq") + " > ? ORDER BY " + sql.quote("seq") + sql.limit(limit, 0),
                new Object[] {scope, Long.valueOf(after)},
                new int[] {Attribute.BIGINT, Attribute.TEXT, Attribute.TEXT, Attribute.BIGINT});
    }

    private static String name(Object[] entry) {
        return entry[0] + "|" + entry[3] + "|" + entry[1] + "|" + entry[2];
    }

    private static int size(Map<String, Object> row) {
        int size = 0;
        Object fields = row == null ? null : row.get("r");
        if (fields instanceof Map) {
            for (Map.Entry<?, ?> field : ((Map<?, ?>) fields).entrySet()) {
                size += 16 + (field.getValue() == null ? 0 : String.valueOf(field.getValue()).length());
            }
        }
        return size + 64;
    }

    /// A row that left one scope, when the user reads it through another.
    private Map<String, Object> moved(SessionImpl session, Collection<String> mine, String entity, String key)
            throws IOException {
        EntityModel<?> model = SyncCodec.named(session.models(), entity);
        if (model == null) {
            return null;
        }
        Map<String, Object> row = visible(session, mine, model, key);
        return row.get("r") == null ? null : row;
    }

    /// Rows a device asks for by name, because it gave up an edit to them or an
    /// answer had no room for them.
    private void wanted(String user, List<?> want, Room room, Map<String, Object> answer) throws IOException {
        if (want.isEmpty()) {
            return;
        }
        if (room.isFull()) {
            // Without this a device that has nothing else to send would stop here.
            answer.put("more", "1");
            return;
        }
        SessionImpl session = session();
        try {
            Collection<String> scopes = SyncLog.scopesFor(rules, user, session);
            List<Object> rows = new ArrayList<Object>();
            // What there is no room for is asked for again. Half is left for what
            // changed: a device can go on asking for rows it is not able to store.
            for (int i = 0; i < want.size() && i < MAX_PAGE
                    && (i == 0 || room.left > MAX_ANSWER / 2); i++) {
                Map<?, ?> item = map(want.get(i));
                EntityModel<?> model = SyncCodec.named(session.models(), text(item.get("e")));
                String key = text(item.get("k"));
                boolean usable = model != null && key != null && isUsable(model, key);
                // Also for what this server does not know there is an answer, or
                // the device would ask for ever.
                Map<String, Object> row = usable ? visible(session, scopes, model, key)
                        : gone(text(item.get("e")), key);
                rows.add(row);
                room.take(size(row));
            }
            answer.put("wanted", rows);
        } finally {
            session.close();
        }
    }

    private static boolean isUsable(EntityModel<?> model, String key) {
        try {
            return SyncCodec.id(model, key) != null;
        } catch (IOException error) {
            LOG.debug("sync: a key that cannot be read", error);
            return false;
        }
    }

    /// The row with this key, or null. Also null for one of a tenant when this
    /// request is of none.
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static Object find(SessionImpl session, EntityModel model, String key) throws IOException {
        try {
            return session.find(model.type(), SyncCodec.id(model, key));
        } catch (MissingTenantException error) {
            LOG.debug("sync: a row of a tenant was asked for without one", error);
            return null;
        }
    }

    /// A row as a reader of `scopes` may see it: gone when it is in none.
    @SuppressWarnings({"unchecked", "rawtypes"})
    private Map<String, Object> visible(SessionImpl session, Collection<String> scopes, EntityModel model, String key)
            throws IOException {
        Object entity = find(session, model, key);
        List<Object> through = new ArrayList<Object>();
        if (entity != null) {
            for (String scope : SyncLog.scopesOf(rules, entity, session)) {
                if (scopes.contains(scope)) {
                    through.add(scope);
                }
            }
        }
        if (through.isEmpty()) {
            return gone(model.syncName(), key);
        }
        // Named, since this row did not come out of a scope's log: the device
        // has to know when it is to go again.
        Map<String, Object> row = row(session, model, key);
        row.put("in", through);
        return row;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static Map<String, Object> row(SessionImpl session, EntityModel model, String key) throws IOException {
        if (model == null) {
            return null;
        }
        Object entity = find(session, model, key);
        if (entity == null) {
            return gone(model.syncName(), key);
        }
        Map<String, Object> row = new LinkedHashMap<String, Object>();
        row.put("e", model.syncName());
        row.put("k", key);
        row.put("r", SyncCodec.row(model, session.storedRow(entity)));
        return row;
    }

    private static Map<String, Object> gone(String entity, String key) {
        Map<String, Object> row = new LinkedHashMap<String, Object>();
        row.put("e", entity);
        row.put("k", key);
        return row;
    }

    // -------------------------------------------------------------- reading

    private static Map<String, String> fields(EntityModel<?> model, Object value) {
        Map<String, String> result = new LinkedHashMap<String, String>();
        for (Map.Entry<?, ?> entry : map(value).entrySet()) {
            String field = String.valueOf(entry.getKey());
            boolean known = false;
            for (int i = 0; i < model.attributes().length; i++) {
                known |= model.attributes()[i].field.equals(field) && SyncCodec.travels(model, i);
            }
            if (!known) {
                throw new Refusal(UNKNOWN + model.syncName() + "." + field);
            }
            result.put(field, text(entry.getValue()));
        }
        return result;
    }

    private static String text(Object value) {
        return value == null ? null : String.valueOf(value);
    }

    private static long longOf(Object value) {
        try {
            return value == null ? 0 : Long.parseLong(String.valueOf(value));
        } catch (NumberFormatException error) {
            return 0;
        }
    }

    private static Map<?, ?> map(Object value) {
        return value instanceof Map ? (Map<?, ?>) value : new LinkedHashMap<Object, Object>();
    }

    private static List<?> list(Object value) {
        return value instanceof List ? (List<?>) value : new ArrayList<Object>();
    }

    private static Map<String, Object> stringKeys(Map<?, ?> source) {
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        for (Map.Entry<?, ?> entry : source.entrySet()) {
            result.put(String.valueOf(entry.getKey()), entry.getValue());
        }
        return result;
    }

    /// The change is not acceptable; the message is for the user.
    private static final class Refusal extends RuntimeException {
        private static final long serialVersionUID = 1L;

        /// Whether another request already holds the id.
        final boolean recorded;

        Refusal(String message) {
            this(message, false);
        }

        Refusal(String message, boolean recorded) {
            super(message);
            this.recorded = recorded;
        }

        Refusal(String message, Throwable cause) {
            super(message, cause);
            this.recorded = false;
        }
    }

    /// What went wrong with a change to a row its user has never had. They are not
    /// told, since that would tell them of the row.
    private static final class Hidden extends RuntimeException {
        private static final long serialVersionUID = 1L;

        Hidden(Throwable cause) {
            super(cause);
        }
    }

    /// The same change is being applied by another request right now.
    private static final class Duplicate extends RuntimeException {
        private static final long serialVersionUID = 1L;

        Duplicate(Throwable cause) {
            super(cause);
        }
    }
}
