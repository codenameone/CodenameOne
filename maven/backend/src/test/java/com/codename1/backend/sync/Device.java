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
import java.io.IOException;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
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
        entities = EntityManager.open(pool);
        SessionImpl session = session();
        session.createTables();
        new SyncStore(session.sqlAccess(), Models.snapshot()).open(user);
        session.close();
    }

    /// The backend's SQLite adapter answering as a device's does.
    private SessionImpl session() {
        final SqlAccess real = ((SessionImpl) entities.openSession()).sqlAccess();
        SqlAccess device = (SqlAccess) Proxy.newProxyInstance(Device.class.getClassLoader(),
                new Class<?>[] {SqlAccess.class}, new InvocationHandler() {
                    @Override
                    public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
                        if ("partialCopy".equals(method.getName())) {
                            return Boolean.TRUE;
                        }
                        if ("beginReplica".equals(method.getName())) {
                            real.begin();
                            return null;
                        }
                        try {
                            return method.invoke(real, args);
                        } catch (InvocationTargetException error) {
                            throw error.getCause();
                        }
                    }
                });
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

    Map<?, ?> request(final int transactions, final int rows) throws IOException {
        return (Map<?, ?>) Json.parse(Json.write(store(store -> store.request(transactions, rows))));
    }

    void execute(String statement) throws IOException {
        SessionImpl session = session();
        try {
            session.sqlAccess().execute(statement, new Object[0]);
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
}
