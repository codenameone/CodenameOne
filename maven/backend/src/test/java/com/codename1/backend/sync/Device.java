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

import com.codename1.backend.DataSource;
import com.codename1.backend.Json;
import com.codename1.backend.orm.EntityManager;
import com.codename1.impl.orm.Models;
import com.codename1.impl.orm.RowChange;
import com.codename1.impl.orm.RowObserver;
import com.codename1.impl.orm.SessionImpl;
import com.codename1.impl.orm.SqlAccess;
import com.codename1.impl.orm.sync.FileStore;
import com.codename1.impl.orm.sync.SyncStore;
import com.codename1.orm.session.LockMode;
import java.io.IOException;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/// A device: the client's own store and journal over a SQLite database of its
/// own, and the server called directly where the network would be.
final class Device {
    interface Work {
        void run(SessionImpl session);
    }

    final String user;
    final DataSource pool;
    private final EntityManager entities;

    Device(String user) throws IOException {
        this.user = user;
        pool = DataSource.open(":memory:", 1);
        boolean open = false;
        try {
            entities = EntityManager.open(pool);
            SessionImpl session = session();
            try {
                session.createTables();
                new SyncStore(session.sqlAccess(), Models.snapshot()).open(user);
            } finally {
                session.close();
            }
            open = true;
        } finally {
            if (!open) {
                pool.close();
            }
        }
    }

    /// The backend's SQLite adapter answering as a device's does.
    SessionImpl session() {
        SqlAccess device = new DeviceSql(((SessionImpl) entities.openSession()).sqlAccess());
        SessionImpl session = new SessionImpl(device);
        session.setRowObserver(new RowObserver() {
            @Override
            public Object beforeCommit(SessionImpl s, List<RowChange> changes) throws IOException {
                new SyncStore(s.sqlAccess(), s.models()).journal(changes);
                return null;
            }
            @Override
            public void committed(Object note) {
            }
        });
        return session;
    }

    /// One transaction of the application.
    void edit(Work work) {
        SessionImpl session = session();
        try {
            session.beginTransaction();
            work.run(session);
            session.commitTransaction();
        } finally {
            session.close();
        }
    }

    <T> List<T> all(Class<T> type) {
        SessionImpl session = session();
        try {
            return session.createQuery("SELECT e FROM " + type.getName() + " e ORDER BY e.id", type).list();
        } finally {
            session.close();
        }
    }

    interface Use<T> {
        T with(SyncStore store) throws IOException;
    }

    <T> T store(Use<T> use) throws IOException {
        SessionImpl session = session();
        try {
            return use.with(new SyncStore(session.sqlAccess(), Models.snapshot()));
        } finally {
            session.close();
        }
    }

    interface FileUse<T> {
        T with(FileStore files) throws IOException;
    }

    <T> T files(FileUse<T> use) throws IOException {
        SessionImpl session = session();
        try {
            FileStore files = new FileStore(session.sqlAccess(), Models.snapshot());
            files.open();
            return use.with(files);
        } finally {
            session.close();
        }
    }

    @SuppressWarnings("unchecked")
    Map<?, ?> request(final int transactions, final int rows) throws IOException {
        Map<?, ?> request = (Map<?, ?>) Json.parse(Json.write(store(store -> store.request(transactions, rows))));
        // In no order, which would make a seed run differently each time.
        Collections.sort((List<Object>) request.get("want"), new Comparator<Object>() {
            @Override
            public int compare(Object a, Object b) {
                return name(a).compareTo(name(b));
            }
        });
        return request;
    }

    private static String name(Object wanted) {
        return ((Map<?, ?>) wanted).get("e") + "|" + ((Map<?, ?>) wanted).get("k");
    }

    void execute(String statement) throws IOException {
        SessionImpl session = session();
        try {
            session.sqlAccess().execute(statement, new Object[0]);
        } finally {
            session.close();
        }
    }

    /// What a statement finds, not by way of the mapping.
    List<Object[]> query(String statement, Object[] args, int[] kinds) throws IOException {
        SessionImpl session = session();
        try {
            return session.sqlAccess().query(statement, args, kinds);
        } finally {
            session.close();
        }
    }

    /// The queued edits to one row, as text.
    String queued(String key) throws IOException {
        SessionImpl session = session();
        try {
            StringBuilder result = new StringBuilder();
            for (Object[] row : session.sqlAccess().query("SELECT now FROM cn1_sync_op WHERE row_key = ? ORDER BY id",
                    new Object[] {key}, new int[] {com.codename1.impl.orm.Attribute.TEXT})) {
                result.append(row[0]).append(' ');
            }
            return result.toString();
        } finally {
            session.close();
        }
    }

    /// Prints what is said about one value: -Dcn1.sync.trace=ann-12.
    static final String TRACE = System.getProperty("cn1.sync.trace");

    static Map<?, ?> send(SyncServer server, String user, Map<?, ?> request) throws IOException {
        String answer = Json.write(server.sync(user, request));
        if (TRACE != null) {
            String asked = Json.write(request);
            if (asked.contains(TRACE) || answer.contains(TRACE)) {
                System.out.println("TRACE " + user + " > " + asked + "\nTRACE " + user + " < " + answer);
            }
        }
        return (Map<?, ?>) Json.parse(answer);
    }

    /// Applies up to `steps` transactions of a reply; the rest never happens.
    boolean apply(Map<?, ?> answer, final int rows, final int steps) throws IOException {
        final SyncStore.Reply reply = new SyncStore.Reply(answer);
        return store(store -> {
            for (int i = 0; i < steps && !reply.isDone(); i++) {
                store.apply(reply, rows);
            }
            return Boolean.valueOf(reply.isDone());
        }).booleanValue();
    }

    /// Syncs until there is nothing left to exchange.
    void settle(SyncServer server) throws IOException {
        for (int round = 0; round < 500; round++) {
            Map<?, ?> answer = send(server, user, request(20, 100));
            apply(answer, 50, Integer.MAX_VALUE);
            if (answer.get("more") == null && ((List<?>) answer.get("rows")).isEmpty()
                    && ((List<?>) answer.get("results")).isEmpty() && answer.get("wanted") == null) {
                return;
            }
        }
        throw new IOException(user + " does not settle: " + request(20, 100));
    }

    void close() {
        pool.close();
    }

    /// Everything as the backend's adapter does it, but for what a device does
    /// otherwise: it has a limit for a row, holds a copy of some rows only, and can
    /// write without enforcing foreign keys. Written out: a translated program has
    /// no proxies.
    private static final class DeviceSql implements SqlAccess {
        private final SqlAccess real;

        DeviceSql(SqlAccess real) {
            this.real = real;
        }

        @Override
        public String dialect() {
            return real.dialect();
        }

        @Override
        public List<Object[]> describe(String table) throws IOException {
            return real.describe(table);
        }

        @Override
        public String quote(String name) {
            return real.quote(name);
        }

        @Override
        public String columnType(int kind) {
            return real.columnType(kind);
        }

        @Override
        public String generatedKeyColumn(int kind, String quotedName) {
            return real.generatedKeyColumn(kind, quotedName);
        }

        @Override
        public String assignedKeyColumn(int kind) {
            return real.assignedKeyColumn(kind);
        }

        @Override
        public String insertDefaults(String quotedTable, String quotedKeyColumn) {
            return real.insertDefaults(quotedTable, quotedKeyColumn);
        }

        @Override
        public String limit(int limit, int offset) {
            return real.limit(limit, offset);
        }

        @Override
        public String orderValue(String expression, int kind) {
            return real.orderValue(expression, kind);
        }

        @Override
        public String indexTerm(String quotedColumn, int kind, boolean nonNull) {
            return real.indexTerm(quotedColumn, kind, nonNull);
        }

        @Override
        public String orderBy(String expression, boolean ascending, int kind, boolean nonNull) {
            return real.orderBy(expression, ascending, kind, nonNull);
        }

        @Override
        public String likeOperator(boolean escaped) {
            return real.likeOperator(escaped);
        }

        @Override
        public String likePattern(String pattern, String escape) {
            return real.likePattern(pattern, escape);
        }

        @Override
        public String likeExpression(String expression) {
            return real.likeExpression(expression);
        }

        @Override
        public String lockClause(LockMode mode) {
            return real.lockClause(mode);
        }

        @Override
        public List<Object[]> query(String sql, Object[] params, int[] kinds) throws IOException {
            List<Object[]> rows = real.query(sql, params, kinds);
            for (Object[] row : rows) {
                long size = 0;
                for (Object value : row) {
                    size += value instanceof String ? utf8((String) value)
                            : value instanceof byte[] ? ((byte[]) value).length : 8;
                }
                if (size > 2000000) {
                    // As Android does.
                    throw new IOException("Row too big to fit into CursorWindow: " + sql);
                }
            }
            return rows;
        }

        private static long utf8(String text) {
            long size = 0;
            for (int i = 0; i < text.length(); i++) {
                char c = text.charAt(i);
                // Each half of a pair is two of its four bytes.
                size += c < 0x80 ? 1 : c < 0x800 || c >= 0xD800 && c < 0xE000 ? 2 : 3;
            }
            return size;
        }

        @Override
        public int execute(String sql, Object[] params) throws IOException {
            return real.execute(sql, params);
        }

        @Override
        public long insert(String sql, Object[] params, String keyColumn) throws IOException {
            return real.insert(sql, params, keyColumn);
        }

        @Override
        public void prepareGenerator(int strategy, String name) throws IOException {
            real.prepareGenerator(strategy, name);
        }

        @Override
        public Object nextIdentifier(int strategy, String name, int kind) throws IOException {
            return real.nextIdentifier(strategy, name, kind);
        }

        @Override
        public void begin() throws IOException {
            real.begin();
        }

        @Override
        public boolean partialCopy() {
            return true;
        }

        @Override
        public void beginReplica() throws IOException {
            // The adapter switches foreign keys on before each transaction, and in
            // one the switch does nothing.
            real.begin();
            real.execute("ROLLBACK", new Object[0]);
            real.execute("PRAGMA foreign_keys = OFF", new Object[0]);
            real.execute("BEGIN IMMEDIATE", new Object[0]);
        }

        @Override
        public boolean isTransactionActive() {
            return real.isTransactionActive();
        }

        @Override
        public void commit() throws IOException {
            real.commit();
        }

        @Override
        public void rollback() throws IOException {
            real.rollback();
        }

        @Override
        public void close() throws IOException {
            real.close();
        }
    }
}
