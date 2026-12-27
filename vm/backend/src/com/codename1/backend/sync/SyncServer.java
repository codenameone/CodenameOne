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
import com.codename1.backend.log.Logger;
import com.codename1.backend.orm.EntityManager;
import com.codename1.impl.orm.Attribute;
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
import java.util.Collection;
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
    public static SyncServer open(EntityManager entities, SyncRules rules) throws IOException {
        if (entities == null || rules == null) {
            throw new IllegalArgumentException("entities/rules is null");
        }
        SyncServer server = new SyncServer(entities, rules);
        SessionImpl session = server.session();
        try {
            SyncLog.createTables(session);
        } finally {
            session.close();
        }
        RowObserver before = Models.rowObserver();
        Models.observeRows(server.log);
        for (EntityModel<?> model : Models.snapshot().values()) {
            if (model.syncName() != null) {
                server.index(model);
            }
        }
        if (before instanceof SyncLog.Early) {
            server.touch(((SyncLog.Early) before).take());
        }
        return server;
    }

    /// Collects what sessions write from here on until [#open], which records it.
    /// The generated wiring calls it before it creates the first bean.
    public static void prepare() {
        Models.observeRows(new SyncLog.Early());
    }

    private void touch(List<Object[]> rows) throws IOException {
        SessionImpl session = session();
        try {
            for (Object[] row : rows) {
                session.beginTransaction();
                log.touch(session, (EntityModel<?>) row[0], row[1]);
                session.commitTransaction();
            }
        } finally {
            session.close();
        }
    }

    private SessionImpl session() {
        return (SessionImpl) entities.openSession();
    }

    /// Records every row of an entity as changed, so that devices read them
    /// again. For rows written by something other than an ORM session: a
    /// migration, an import, another program.
    public void touchAll(Class<?> entity) throws IOException {
        EntityModel<?> model = Models.snapshot().get(entity.getName());
        if (model == null || model.syncName() == null) {
            throw new IllegalArgumentException("Not a @Synced entity: " + entity.getName());
        }
        touchRows(model, false);
    }

    private void index(EntityModel<?> model) throws IOException {
        touchRows(model, true);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private void touchRows(EntityModel model, boolean onlyUnknown) throws IOException {
        SessionImpl session = session();
        try {
            if (onlyUnknown && !number(session, "SELECT COUNT(*) FROM "
                    + session.sqlAccess().quote(SyncLog.CHANGES) + " WHERE " + session.sqlAccess().quote("entity")
                    + " = ?", model.syncName()).equals(Long.valueOf(0))) {
                return;
            }
            List<Object> keys = new ArrayList<Object>();
            SqlAccess sql = session.sqlAccess();
            StringBuilder columns = new StringBuilder();
            int[] ids = model.idIndexes();
            int[] kinds = new int[ids.length];
            for (int i = 0; i < ids.length; i++) {
                columns.append(i == 0 ? "" : ", ").append(sql.quote(model.attributes()[ids[i]].column));
                kinds[i] = model.attributes()[ids[i]].kind;
            }
            for (Object[] row : sql.query("SELECT " + columns + " FROM " + sql.quote(model.table()), new Object[0],
                    kinds)) {
                keys.add(row.length == 1 ? row[0] : Identifier.of(row));
            }
            for (int start = 0; start < keys.size(); start += 200) {
                session.beginTransaction();
                for (int i = start; i < keys.size() && i < start + 200; i++) {
                    log.touch(session, model, keys.get(i));
                }
                session.commitTransaction();
                session.clear();
            }
        } finally {
            session.close();
        }
    }

    private static Long number(SessionImpl session, String statement, Object parameter) throws IOException {
        List<Object[]> rows = session.sqlAccess().query(statement, new Object[] {parameter},
                new int[] {Attribute.BIGINT});
        return Long.valueOf(rows.isEmpty() ? 0 : SyncLog.number(rows.get(0)[0]));
    }

    /// Forgets deletions and removals older than `keepMillis`, files as old that
    /// no row refers to, and the record of
    /// transactions applied before then whose outcome reached the device. A
    /// device that was away longer reads its scopes from the start; what it wrote
    /// meanwhile is still applied. [SyncEndpoint] does this daily.
    public void prune(long keepMillis) throws IOException {
        SessionImpl session = session();
        try {
            session.beginTransaction();
            SyncLog.prune(session, System.currentTimeMillis() - keepMillis);
            session.commitTransaction();
        } finally {
            session.close();
        }
    }

    /// Answers one sync request of `user`, who has been authenticated already.
    /// The request and the answer are the JSON objects of the protocol.
    public Map<String, Object> sync(String user, Map<?, ?> request) throws IOException {
        if (user == null || user.length() == 0) {
            throw new IllegalArgumentException("Sync needs a signed-in user");
        }
        List<Object> results = new ArrayList<Object>();
        Set<String> refused = new HashSet<String>();
        for (Object transaction : list(request.get("push"))) {
            Set<String> rows = new HashSet<String>();
            boolean waits = false;
            for (Object op : list(map(transaction).get("ops"))) {
                String row = map(op).get("e") + "|" + map(op).get("k");
                waits |= refused.contains(row);
                rows.add(row);
            }
            if (waits) {
                // It was made on top of the refused change, which the user is
                // to settle first. The device holds it back from now on.
                refused.addAll(rows);
                results.add(result(text(map(transaction).get("id")), "waits", null));
                continue;
            }
            Map<String, Object> result = push(user, map(transaction));
            results.add(result);
            if ("refused".equals(result.get("status"))) {
                refused.addAll(rows);
            }
            if ("retry".equals(result.get("status"))) {
                // Later ones may build on it, so they wait with it.
                break;
            }
        }
        Map<String, Object> answer = new LinkedHashMap<String, Object>();
        // The device names it in every request from now on.
        answer.put("user", user);
        answer.put("results", results);
        confirm(user, list(request.get("seen")), answer);
        wanted(user, list(request.get("want")), answer);
        pull(user, map(request.get("scopes")), limit(request.get("limit")), answer);
        return answer;
    }

    /// Notes which outcomes the device has, so that they can be forgotten.
    private void confirm(String user, List<?> seen, Map<String, Object> answer) throws IOException {
        if (seen.isEmpty()) {
            return;
        }
        SessionImpl session = session();
        try {
            SqlAccess sql = session.sqlAccess();
            // In one order for every request, since each locks its rows.
            TreeSet<String> uids = new TreeSet<String>();
            for (Object uid : seen) {
                uids.add(String.valueOf(uid));
            }
            session.beginTransaction();
            for (String uid : uids) {
                sql.execute("UPDATE " + sql.quote(SyncLog.APPLIED) + " SET " + sql.quote("confirmed") + " = 1 WHERE "
                        + sql.quote("uid") + " = ? AND " + sql.quote("who") + " = ?", new Object[] {uid, user});
            }
            session.commitTransaction();
            answer.put("seen", new ArrayList<Object>(uids));
        } finally {
            session.close();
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

    private Map<String, Object> push(String user, Map<?, ?> transaction) {
        String uid = text(transaction.get("id"));
        if (uid == null || uid.length() == 0 || uid.length() > SyncLog.MAX_NAME) {
            return result(String.valueOf(uid), "refused", "The change has no usable id.");
        }
        for (int attempt = 1; ; attempt++) {
            SessionImpl session = session();
            try {
                byte[] known = outcome(session, user, uid);
                if (known != null) {
                    Map<String, Object> result = stringKeys(Json.parseObject(new String(known, "UTF-8")));
                    if ("ok".equals(result.get("status"))) {
                        rows(session, new LinkedHashSet<String>(rules.scopesFor(user, session)), transaction, result);
                    }
                    return result;
                }
                return apply(session, user, uid, transaction);
            } catch (Refusal refusal) {
                return refused(session, user, uid, refusal.getMessage(), refusal.recorded);
            } catch (IOException error) {
                if (attempt >= ATTEMPTS || !again(error)) {
                    return failed(session, user, uid, error);
                }
            } catch (RuntimeException error) {
                if (attempt >= ATTEMPTS || !again(error)) {
                    return failed(session, user, uid, error);
                }
            } finally {
                session.close();
            }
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
                    + sql.quote("who") + ", " + sql.quote("applied") + ", " + sql.quote("confirmed") + ", "
                    + sql.quote("outcome") + ") VALUES (?, ?, ?, 0, ?)",
                    new Object[] {uid, user, Long.valueOf(System.currentTimeMillis()),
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

    private static Map<String, Object> failed(SessionImpl session, String user, String uid, Exception error) {
        if (DataIntegrityViolationException.isCauseOf(error)) {
            LOG.warn("sync: refused {}", uid, error);
            return refused(session, user, uid, "The server's database does not accept this change.", false);
        }
        LOG.error("sync: could not apply {}", uid, error);
        return result(uid, "retry", "The server could not store this change.");
    }

    private static byte[] outcome(SessionImpl session, String user, String uid) throws IOException {
        SqlAccess sql = session.sqlAccess();
        List<Object[]> rows = sql.query("SELECT " + sql.quote("who") + ", " + sql.quote("outcome") + " FROM "
                + sql.quote(SyncLog.APPLIED) + " WHERE " + sql.quote("uid") + " = ?", new Object[] {uid},
                new int[] {Attribute.TEXT, Attribute.BLOB});
        if (rows.isEmpty()) {
            return null;
        }
        if (!user.equals(rows.get(0)[0])) {
            throw new Refusal("This change was sent by somebody else.", true);
        }
        return (byte[]) rows.get(0)[1];
    }

    private Map<String, Object> apply(SessionImpl session, String user, String uid, Map<?, ?> transaction)
            throws IOException {
        session.beginTransaction();
        SqlAccess sql = session.sqlAccess();
        // First, so that a second copy of the request waits here for the first
        // one, and so that SQLite takes its write lock before anything is read.
        try {
            sql.execute("INSERT INTO " + sql.quote(SyncLog.APPLIED) + " (" + sql.quote("uid") + ", "
                    + sql.quote("who") + ", " + sql.quote("applied") + ", " + sql.quote("confirmed")
                    + ") VALUES (?, ?, ?, 0)",
                    new Object[] {uid, user, Long.valueOf(System.currentTimeMillis())});
        } catch (IOException error) {
            if (DataIntegrityViolationException.isCauseOf(error)) {
                throw new Duplicate(error);
            }
            throw error;
        }
        Collection<String> scopes = new LinkedHashSet<String>(rules.scopesFor(user, session));
        List<Object> conflicts = new ArrayList<Object>();
        for (Object item : list(transaction.get("ops"))) {
            Map<?, ?> op = map(item);
            String name = text(op.get("e"));
            String key = text(op.get("k"));
            EntityModel<?> model = SyncCodec.named(session.models(), name);
            if (model == null) {
                throw new Refusal("The server does not know " + name + ".");
            }
            if (key == null || key.length() == 0 || key.length() > SyncLog.MAX_NAME) {
                throw new Refusal("The item has no usable identifier.");
            }
            try {
                write(session, user, scopes, model, key, op, conflicts);
                session.flush();
            } catch (Refusal refusal) {
                throw refusal;
            } catch (OptimisticLockException error) {
                throw error;
            } catch (PersistenceException error) {
                if (error.getCause() == null) {
                    // The mapping refused the value: a required field is empty.
                    LOG.warn("sync: refused {}", uid, error);
                    throw new Refusal("Some required information is missing or not valid."); //NOPMD PreserveStackTrace - logged; the device gets the words
                }
                throw error;
            }
        }
        Map<String, Object> result = result(uid, "ok", null);
        if (!conflicts.isEmpty()) {
            result.put("conflicts", conflicts);
        }
        sql.execute("UPDATE " + sql.quote(SyncLog.APPLIED) + " SET " + sql.quote("outcome") + " = ? WHERE "
                + sql.quote("uid") + " = ?", new Object[] {Json.write(result).getBytes("UTF-8"), uid});
        rows(session, scopes, transaction, result);
        session.commitTransaction();
        return result;
    }

    /// Adds the rows a transaction touched as they are now, so that the device's
    /// next change starts from them and not from what it guessed. They are not
    /// recorded with the outcome: by the time a change is sent again its device
    /// may have read newer versions, and must not go back to these.
    private void rows(SessionImpl session, Collection<String> scopes, Map<?, ?> transaction,
                      Map<String, Object> result) throws IOException {
        Map<String, Object> rows = new LinkedHashMap<String, Object>();
        for (Object item : list(transaction.get("ops"))) {
            Map<?, ?> op = map(item);
            String key = text(op.get("k"));
            EntityModel<?> model = SyncCodec.named(session.models(), text(op.get("e")));
            if (model != null && key != null) {
                rows.put(model.syncName() + "|" + key, visible(session, scopes, model, key));
            }
        }
        result.put("rows", new ArrayList<Object>(rows.values()));
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private void write(SessionImpl session, String user, Collection<String> scopes, EntityModel model, String key,
                       Map<?, ?> op, List<Object> conflicts) throws IOException {
        Object id = SyncCodec.id(model, key);
        Map<String, String> base = fields(model, op.get("b"));
        Map<String, String> wanted = fields(model, op.get("a"));
        Object entity = lock(session, model, id);
        Collection<String> before = SyncLog.scopes(session, model, key);
        if (op.get("a") == null) {
            if (entity != null) {
                delete(session, user, scopes, before, model, key, entity, base, conflicts);
            }
            return;
        }
        if (entity == null) {
            if (op.get("b") != null) {
                // Deleted here while the device edited it. Its values are in the
                // conflict, and the row in the answer says it is gone.
                conflicts.add(conflict(model, key, null, base, wanted, null, false));
                return;
            }
            insert(session, user, scopes, model, key, wanted);
            return;
        }
        Object[] stored = session.storedRow(entity);
        Map<String, String> current = SyncCodec.row(model, stored);
        List<String> changes = SyncCodec.changed(model, base, wanted);
        List<String> assigned = new ArrayList<String>();
        Map<String, String> target = new LinkedHashMap<String, String>();
        List<String> contested = new ArrayList<String>();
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
                target.put(field, SyncCodec.add(current.get(field), base.get(field), wanted.get(field)));
            } else {
                target.put(field, wanted.get(field));
                if (!SyncCodec.same(attribute, current.get(field), base.get(field))) {
                    contested.add(field);
                }
            }
            assigned.add(field);
        }
        if (assigned.isEmpty()) {
            return;
        }
        Object copy = model.hydrate(stored.clone());
        Object after = assign(session, model, entity, target);
        SyncWrite write = new SyncWrite(user, copy, after, assigned, scopes, before, rules.scopesOf(after, session));
        refuse(write, session);
        for (String field : contested) {
            boolean device = rules.deviceWins(write, field, model.syncClientWins());
            conflicts.add(conflict(model, key, field, base, wanted, current.get(field), device));
            if (!device) {
                Map<String, String> back = new LinkedHashMap<String, String>();
                back.put(field, current.get(field));
                after = assign(session, model, after, back);
            }
        }
        if (model.immutable()) {
            session.merge(after);
        }
    }

    private void delete(SessionImpl session, String user, Collection<String> scopes, Collection<String> before,
                        EntityModel<?> model, String key, Object entity, Map<String, String> base,
                        List<Object> conflicts) throws IOException {
        Object[] stored = session.storedRow(entity);
        Map<String, String> current = SyncCodec.row(model, stored);
        SyncWrite write = new SyncWrite(user, model.hydrate(stored.clone()), null, new ArrayList<String>(), scopes,
                before, new ArrayList<String>());
        refuse(write, session);
        // Only what the device knew: an older app does not have every field.
        List<String> changed = SyncCodec.changed(model, current, base);
        if (!changed.isEmpty() && !rules.deviceWins(write, changed.get(0), model.syncClientWins())) {
            // Somebody worked on what the device deleted without having seen it.
            conflicts.add(conflict(model, key, null, base, null, "", false));
            return;
        }
        session.remove(entity);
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
                    values[i] = SyncCodec.decode(attributes[i], wanted.get(attributes[i].field));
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
        entity = assign(session, model, entity, fields);
        refuse(new SyncWrite(user, null, entity, new ArrayList<String>(wanted.keySet()), scopes,
                new ArrayList<String>(), rules.scopesOf(entity, session)), session);
        session.persist(entity);
    }

    /// `entity` with `fields` written; a copy when the entity is a record.
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static Object assign(SessionImpl session, EntityModel model, Object entity, Map<String, String> fields)
            throws IOException {
        Object result = entity;
        Relationship[] relations = model.relationships();
        for (Map.Entry<String, String> field : fields.entrySet()) {
            int index = model.index(field.getKey());
            if (relation(session, relations, index) < 0) {
                result = model.with(result, index, SyncCodec.decode(model.attributes()[index], field.getValue()));
            }
        }
        for (int i = 0; i < relations.length; i++) {
            if (relations[i].column < 0 || !named(session, model, relations[i], fields)) {
                continue;
            }
            EntityModel target = session.models().get(relations[i].target.getName());
            Object[] key = new Object[target.idIndexes().length];
            boolean empty = false;
            for (int part = 0; part < key.length; part++) {
                Attribute column = model.attributes()[relations[i].column + part];
                key[part] = SyncCodec.decode(column, fields.get(column.field));
                empty |= key[part] == null;
            }
            Object other = empty ? null
                    : session.find((Class<Object>) (Class) relations[i].target,
                            key.length == 1 ? key[0] : Identifier.of(key));
            if (other == null && !empty) {
                throw new Refusal("The " + relations[i].field + " this item refers to no longer exists.");
            }
            result = model.withRelation(result, i, other);
        }
        return result;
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

    private void pull(String user, Map<?, ?> cursors, int limit, Map<String, Object> answer) throws IOException {
        SessionImpl session = session();
        try {
            SqlAccess sql = session.sqlAccess();
            Map<String, Object> scopes = new LinkedHashMap<String, Object>();
            List<Object> rows = new ArrayList<Object>();
            int room = limit;
            boolean more = false;
            for (String scope : new TreeSet<String>(rules.scopesFor(user, session))) {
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
                if (room == 0) {
                    behind = read < head;
                } else if (read < head) {
                    List<Object[]> page = sql.query("SELECT " + sql.quote("seq") + ", " + sql.quote("entity") + ", "
                            + sql.quote("row_key") + ", " + sql.quote("gone") + " FROM " + sql.quote(SyncLog.CHANGES)
                            + " WHERE " + sql.quote("scope") + " = ? AND " + sql.quote("seq") + " > ? ORDER BY "
                            + sql.quote("seq") + sql.limit(room + 1, 0), new Object[] {scope, Long.valueOf(read)},
                            new int[] {Attribute.BIGINT, Attribute.TEXT, Attribute.TEXT, Attribute.BIGINT});
                    behind = page.size() > room;
                    for (int i = 0; i < page.size() && i < room; i++) {
                        Object[] entry = page.get(i);
                        read = SyncLog.number(entry[0]);
                        Map<String, Object> row = SyncLog.number(entry[3]) != 0
                                ? gone((String) entry[1], (String) entry[2])
                                : row(session, SyncCodec.named(session.models(), (String) entry[1]),
                                        (String) entry[2]);
                        if (row != null) {
                            row.put("s", scope);
                            rows.add(row);
                        }
                    }
                    room -= Math.min(room, page.size());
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

    /// Rows a device asks for by name, because it gave up an edit to them.
    private void wanted(String user, List<?> want, Map<String, Object> answer) throws IOException {
        if (want.isEmpty()) {
            return;
        }
        SessionImpl session = session();
        try {
            Collection<String> scopes = new LinkedHashSet<String>(rules.scopesFor(user, session));
            List<Object> rows = new ArrayList<Object>();
            for (int i = 0; i < want.size() && i < MAX_PAGE; i++) {
                Map<?, ?> item = map(want.get(i));
                EntityModel<?> model = SyncCodec.named(session.models(), text(item.get("e")));
                String key = text(item.get("k"));
                if (model != null && key != null) {
                    rows.add(visible(session, scopes, model, key));
                }
            }
            answer.put("wanted", rows);
        } finally {
            session.close();
        }
    }

    /// A row as a reader of `scopes` may see it: gone when it is in none.
    @SuppressWarnings({"unchecked", "rawtypes"})
    private Map<String, Object> visible(SessionImpl session, Collection<String> scopes, EntityModel model, String key)
            throws IOException {
        Object entity = session.find(model.type(), SyncCodec.id(model, key));
        List<Object> through = new ArrayList<Object>();
        if (entity != null) {
            for (String scope : rules.scopesOf(entity, session)) {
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
        Object entity = session.find(model.type(), SyncCodec.id(model, key));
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
                throw new Refusal("The server does not know the field " + field + " of " + model.syncName() + ".");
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
    }

    /// The same change is being applied by another request right now.
    private static final class Duplicate extends RuntimeException {
        private static final long serialVersionUID = 1L;

        Duplicate(Throwable cause) {
            super(cause);
        }
    }
}
