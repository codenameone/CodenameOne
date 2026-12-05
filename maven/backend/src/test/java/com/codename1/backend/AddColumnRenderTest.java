/*
 * Copyright (c) 2012, Codename One and/or its affiliates. All rights reserved.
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
package com.codename1.backend;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.codename1.db.sql.Dialect;
import com.codename1.db.sql.Engines;
import com.codename1.db.sql.ServerSession;
import com.codename1.db.sql.TransactionIsolation;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/// "ALTER TABLE t ADD COLUMN c" reaches SQL Server and Oracle without the
/// COLUMN, which neither accepts. The statement carries no ?, and the fast path
/// that skips the dialect for such statements once let it through as written:
/// the security schema's V10 then failed every server on both engines.
class AddColumnRenderTest {

    @Test
    void sqlServerAndOracleGetAddWithoutColumn() throws Exception {
        assertEquals("ALTER TABLE t ADD c BIGINT", sent(Engines.SQLSERVER, Dialect.SQLSERVER,
                "ALTER TABLE t ADD COLUMN c BIGINT"));
        assertEquals("ALTER TABLE t ADD c NUMBER(19)", sent(Engines.ORACLE, Dialect.ORACLE,
                "ALTER TABLE t ADD COLUMN c NUMBER(19)"));
    }

    @Test
    void enginesThatAcceptColumnGetTheStatementAsWritten() throws Exception {
        assertEquals("ALTER TABLE t ADD COLUMN c BIGINT", sent(Engines.POSTGRES, Dialect.POSTGRES,
                "ALTER TABLE t ADD COLUMN c BIGINT"));
    }

    private static String sent(String engine, Dialect dialect, String sql) throws Exception {
        java.lang.reflect.Field f = Database.class.getDeclaredField("ENGINES");
        f.setAccessible(true);
        java.util.Map<Object, Object> engines = (java.util.Map<Object, Object>) f.get(null);
        Object saved;
        synchronized (engines) {
            saved = engines.get(engine);
        }
        Recording session = new Recording(dialect);
        Database.useEngine(new ServerSession.Connector() {
            @Override
            public String engine() {
                return engine;
            }

            @Override
            public ServerSession connect(String host, int port, String database, String user,
                                         String password, String sslMode, String caFile,
                                         int timeoutMillis, int socketTimeoutMillis) {
                return session;
            }
        });
        try {
            Database db = Database.open(engine + "://u:p@127.0.0.1:1/db");
            db.execute(sql, new Object[0]);
            return session.sql.get(session.sql.size() - 1);
        } finally {
            synchronized (engines) {
                if (saved == null) {
                    engines.remove(engine);
                } else {
                    engines.put(engine, saved);
                }
            }
        }
    }

    private static final class Recording extends ServerSession {
        final List<String> sql = new ArrayList<String>();
        private final Dialect dialect;

        Recording(Dialect dialect) {
            this.dialect = dialect;
        }

        @Override
        public Dialect dialect() {
            return dialect;
        }

        @Override
        public int execute(String statement, Object[] params) {
            sql.add(statement);
            return 0;
        }

        @Override
        public List query(String statement, Object[] params) {
            sql.add(statement);
            return new ArrayList();
        }

        @Override
        public boolean ownsTransactionControl() {
            return false;
        }

        @Override
        public void begin() {
        }

        @Override
        public void beginReadOnly() {
        }

        @Override
        public void begin(boolean readOnly, TransactionIsolation isolation) {
        }

        @Override
        public void commit() {
        }

        @Override
        public void rollback() {
        }

        @Override
        public void savepoint(String verb, String name) {
        }

        @Override
        public long lastInsertId() {
            return 0;
        }

        @Override
        public void close() {
        }

        @Override
        public boolean isClosed() {
            return false;
        }
    }
}
