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
package com.codename1.orm.sync;

import com.codename1.db.Cursor;
import com.codename1.db.Database;
import com.codename1.db.Row;
import com.codename1.db.RowExt;
import java.io.IOException;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

/// SQLite in memory behind the Codename One API, with what the ORM asks of it.
class JdbcDatabase extends Database {
    private final Connection connection;
    private boolean transaction;

    JdbcDatabase() throws SQLException {
        connection = DriverManager.getConnection("jdbc:sqlite::memory:");
    }

    @Override
    public boolean isInTransaction() {
        return transaction;
    }

    @Override
    public void beginTransaction() throws IOException {
        execute("BEGIN");
        transaction = true;
    }

    @Override
    public void commitTransaction() throws IOException {
        execute("COMMIT");
        transaction = false;
    }

    @Override
    public void rollbackTransaction() throws IOException {
        execute("ROLLBACK");
        transaction = false;
    }

    @Override
    public void close() throws IOException {
        try {
            connection.close();
        } catch (SQLException error) {
            throw new IOException(error);
        }
    }

    private PreparedStatement prepare(String sql, Object[] params) throws SQLException {
        PreparedStatement statement = connection.prepareStatement(sql);
        try {
            for (int i = 0; params != null && i < params.length; i++) {
                statement.setObject(i + 1, params[i]);
            }
        } catch (SQLException error) {
            statement.close();
            throw error;
        }
        return statement;
    }

    @Override
    public void execute(String sql) throws IOException {
        execute(sql, new Object[0]);
    }

    @Override
    public void execute(String sql, String[] params) throws IOException {
        execute(sql, (Object[]) params);
    }

    @Override
    public void execute(String sql, Object... params) throws IOException {
        try (PreparedStatement statement = prepare(sql, params)) {
            statement.execute();
        } catch (SQLException error) {
            throw new IOException(error.getMessage(), error);
        }
    }

    @Override
    public Cursor executeQuery(String sql) throws IOException {
        return executeQuery(sql, new Object[0]);
    }

    @Override
    public Cursor executeQuery(String sql, String[] params) throws IOException {
        return executeQuery(sql, (Object[]) params);
    }

    /// Only what SessionSqlAccess calls: forward reading by column index.
    @Override
    public Cursor executeQuery(String sql, Object... params) throws IOException {
        PreparedStatement statement = null;
        try {
            statement = prepare(sql, params);
            return (Cursor) Proxy.newProxyInstance(getClass().getClassLoader(),
                    new Class<?>[] {Cursor.class, Row.class, RowExt.class},
                    new Rows(statement, statement.executeQuery()));
        } catch (SQLException error) {
            if (statement != null) {
                try {
                    statement.close();
                } catch (SQLException ignored) {
                    // The first failure is the one to tell.
                }
            }
            throw new IOException(error.getMessage(), error);
        }
    }

    private static final class Rows implements InvocationHandler {
        private final PreparedStatement statement;
        private final ResultSet rows;

        Rows(PreparedStatement statement, ResultSet rows) {
            this.statement = statement;
            this.rows = rows;
        }

        @Override
        public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
            try {
                return "getRow".equals(method.getName()) ? proxy : answer(method.getName(), args);
            } catch (SQLException error) {
                throw new IOException(error.getMessage(), error);
            } catch (InvocationTargetException error) {
                throw new IOException(error.getCause());
            }
        }

        private Object answer(String name, Object[] args) throws Exception {
            if ("getColumnCount".equals(name)) {
                return Integer.valueOf(rows.getMetaData().getColumnCount());
            }
            if ("next".equals(name)) {
                return Boolean.valueOf(rows.next());
            }
            if ("wasNull".equals(name)) {
                return Boolean.valueOf(rows.wasNull());
            }
            if ("close".equals(name)) {
                statement.close();
                return null;
            }
            int column = ((Integer) args[0]).intValue() + 1;
            if ("getBlob".equals(name)) {
                return rows.getBytes(column);
            }
            if ("getInteger".equals(name)) {
                return Integer.valueOf(rows.getInt(column));
            }
            return ResultSet.class.getMethod(name, int.class).invoke(rows, Integer.valueOf(column));
        }
    }
}
