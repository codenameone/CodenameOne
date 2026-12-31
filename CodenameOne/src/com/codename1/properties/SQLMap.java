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

package com.codename1.properties;

import com.codename1.db.Cursor;
import com.codename1.db.Database;
import com.codename1.db.Row;
import com.codename1.io.Log;
import com.codename1.io.Util;
import com.codename1.ui.EncodedImage;
import com.codename1.util.Base64;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

/// A simple ORM wrapper for property objects. This is a very poor mans ORM that doesn't handle relations
/// properly at this time.
public final class SQLMap {
    private boolean verbose = true;
    private Database db;

    private SQLMap() {
    }

    /// Creates an SQL Map instance to the given database instance
    ///
    /// #### Parameters
    ///
    /// - `db`: the database connection instance
    ///
    /// #### Returns
    ///
    /// an instance of the SQL mapping
    public static SQLMap create(Database db) {
        SQLMap s = new SQLMap();
        s.db = db;
        return s;
    }

    private static String getColumnNameImpl(PropertyBase prop) {
        String val = (String) prop.getClientProperty("cn1$sqlColumn");
        if (val == null) {
            return prop.getName();
        }
        return val;
    }

    /// Sets the primary key for the component
    ///
    /// #### Parameters
    ///
    /// - `cmp`: the business object
    ///
    /// - `pk`: the primary key field
    public void setPrimaryKey(PropertyBusinessObject cmp, Property pk) {
        cmp.getPropertyIndex().putMetaDataOfClass("cn1$pk", pk.getName());
    }


    /// Sets the primary key for the component and makes it auto-increment
    ///
    /// #### Parameters
    ///
    /// - `cmp`: the business object
    ///
    /// - `pk`: the primary key field
    public void setPrimaryKeyAutoIncrement(PropertyBusinessObject cmp, Property pk) {
        cmp.getPropertyIndex().putMetaDataOfClass("cn1$pk", pk.getName());
        cmp.getPropertyIndex().putMetaDataOfClass("cn1$autoinc", Boolean.TRUE);
    }

    /// Sets the sql type for the column
    ///
    /// #### Parameters
    ///
    /// - `p`: the property
    ///
    /// - `type`: one of the enum values representing supported SQL data types
    public void setSqlType(PropertyBase p, SqlType type) {
        p.putClientProperty("cn1$colType", type);
    }

    /// Returns the SQL type for the given column
    ///
    /// #### Parameters
    ///
    /// - `p`: the property
    ///
    /// #### Returns
    ///
    /// the sql data type
    public SqlType getSqlType(PropertyBase p) {
        SqlType s = (SqlType) p.getClientProperty("cn1$colType");
        if (s == null) {
            if (p instanceof Property) {
                Class gt = p.getGenericType();
                if (gt != null) {
                    if (gt == Integer.class) {
                        return SqlType.SQL_INTEGER;
                    }
                    if (gt == Boolean.class) {
                        return SqlType.SQL_BOOLEAN;
                    }
                    if (gt == Long.class) {
                        return SqlType.SQL_LONG;
                    }
                    if (gt == Short.class) {
                        return SqlType.SQL_SHORT;
                    }
                    if (gt == Float.class) {
                        return SqlType.SQL_FLOAT;
                    }
                    if (gt == Double.class) {
                        return SqlType.SQL_DOUBLE;
                    }
                    if (gt == Date.class) {
                        return SqlType.SQL_DATE;
                    }
                    if (gt == EncodedImage.class || gt == byte[].class) {
                        return SqlType.SQL_BLOB;
                    }
                    return SqlType.SQL_TEXT;
                }
                Object val = p.get();
                if (val != null) {
                    if (val instanceof Long) {
                        return SqlType.SQL_LONG;
                    }
                    if (val instanceof Integer) {
                        return SqlType.SQL_INTEGER;
                    }
                    if (val instanceof Short) {
                        return SqlType.SQL_SHORT;
                    }
                    if (val instanceof Float) {
                        return SqlType.SQL_FLOAT;
                    }
                    if (val instanceof Double) {
                        return SqlType.SQL_DOUBLE;
                    }
                    if (val instanceof Date) {
                        return SqlType.SQL_DATE;
                    }
                }
            }
            return SqlType.SQL_TEXT;
        }
        return s;
    }

    /// By default the table name matches the property index name unless explicitly modified with this method
    ///
    /// #### Parameters
    ///
    /// - `cmp`: the properties business object
    ///
    /// - `name`: the name of the table
    public void setTableName(PropertyBusinessObject cmp, String name) {
        cmp.getPropertyIndex().putMetaDataOfClass("cn1$tableName", name);
    }

    /// By default the table name matches the property index name unless explicitly modified with this method
    ///
    /// #### Parameters
    ///
    /// - `cmp`: the properties business object
    ///
    /// #### Returns
    ///
    /// the name of the table
    public String getTableName(PropertyBusinessObject cmp) {
        String s = (String) cmp.getPropertyIndex().getMetaDataOfClass("cn1$tableName");
        if (s != null) {
            return s;
        }
        return cmp.getPropertyIndex().getName();
    }

    /// By default the column name matches the property name unless explicitly modified with this method
    ///
    /// #### Parameters
    ///
    /// - `prop`: a property instance, this will apply to all the property instances for the type
    ///
    /// - `name`: the name of the column
    public void setColumnName(PropertyBase prop, String name) {
        prop.putClientProperty("cn1$sqlColumn", name);
    }

    /// By default the column name matches the property name unless explicitly modified with this method
    ///
    /// #### Parameters
    ///
    /// - `prop`: a property instance, this will apply to all the property instances for the type
    ///
    /// #### Returns
    ///
    /// the name of the property
    public String getColumnName(PropertyBase prop) {
        return getColumnNameImpl(prop);
    }

    /// Creates a table matching the given property component if one doesn't exist yet
    ///
    /// #### Parameters
    ///
    /// - `cmp`: the business object
    ///
    /// #### Returns
    ///
    /// true if the table was created false if it already existed
    public boolean createTable(PropertyBusinessObject cmp) throws IOException {
        String tableName = getTableName(cmp);
        Cursor cr = null;
        boolean has = false;
        try {
            cr = executeQuery("SELECT * FROM sqlite_master WHERE type='table' AND name='" + tableName + "'");
            has = cr.next();
        } finally {
            if (cr != null) {
                cr.close();
            }
        }
        if (has) {
            return false;
        }
        StringBuilder createStatement = new StringBuilder("CREATE TABLE ");
        createStatement.append(tableName);
        createStatement.append(" (");

        String pkName = (String) cmp.getPropertyIndex().getMetaDataOfClass("cn1$pk");
        boolean autoIncrement = cmp.getPropertyIndex().getMetaDataOfClass("cn1$autoinc") != null;
        boolean first = true;
        for (PropertyBase p : cmp.getPropertyIndex()) {
            SqlType tp = getSqlType(p);
            if (tp == SqlType.SQL_EXCLUDE) {
                continue;
            }
            if (!first) {
                createStatement.append(",");
            }
            first = false;
            String columnName = getColumnName(p);
            createStatement.append(columnName);
            createStatement.append(" ");
            createStatement.append(tp.dbType);
            if (columnName.equalsIgnoreCase(pkName)) {
                createStatement.append(" PRIMARY KEY");
                if (autoIncrement) {
                    createStatement.append(" AUTOINCREMENT");
                }
            }
        }

        createStatement.append(")");

        execute(createStatement.toString());
        return true;
    }

    private void execute(String stmt) throws IOException {
        if (verbose) {
            Log.p(stmt);
        }
        db.execute(stmt);
    }

    private void execute(String stmt, Object[] args) throws IOException {
        if (verbose) {
            Log.p(stmt);
        }
        db.execute(stmt, args);
    }

    private Cursor executeQuery(String stmt, Object[] args) throws IOException {
        if (verbose) {
            Log.p(stmt);
        }
        return db.executeQuery(stmt, args);
    }

    private Cursor executeQuery(String stmt) throws IOException {
        if (verbose) {
            Log.p(stmt);
        }
        return db.executeQuery(stmt);
    }

    /// Drop a table matching the given property component
    ///
    /// #### Parameters
    ///
    /// - `cmp`: the business object
    public void dropTable(PropertyBusinessObject cmp) throws IOException {
        String tableName = getTableName(cmp);
        execute("Drop table " + tableName);
    }

    /// Adds a new business object into the database
    ///
    /// #### Parameters
    ///
    /// - `cmp`: the business component
    public void insert(PropertyBusinessObject cmp) throws IOException {
        String tableName = getTableName(cmp);
        StringBuilder createStatement = new StringBuilder("INSERT INTO ");
        createStatement.append(tableName);
        createStatement.append(" (");

        int count = 0;
        ArrayList<Object> values = new ArrayList<Object>();
        for (PropertyBase p : cmp.getPropertyIndex()) {
            SqlType tp = getSqlType(p);
            if (tp == SqlType.SQL_EXCLUDE) {
                continue;
            }
            if (count > 0) {
                createStatement.append(",");
            }
            if (p instanceof Property) {
                values.add(tp.asUpdateInsertValue(p.get(), (Property) p));
            } else {
                // TODO
                values.add(null);
            }
            count++;
            String columnName = getColumnName(p);
            createStatement.append(columnName);
        }

        createStatement.append(") VALUES (?");

        for (int iter = 1; iter < values.size(); iter++) {
            createStatement.append(",?");
        }

        createStatement.append(")");

        execute(createStatement.toString(), values.toArray());
    }

    /// The equivalent of an SQL update assumes that the object is already in the database
    ///
    /// #### Parameters
    ///
    /// - `cmp`: the component
    ///
    /// #### Throws
    ///
    /// - `IOException`
    public void update(PropertyBusinessObject cmp) throws IOException {
        String pkName = (String) cmp.getPropertyIndex().getMetaDataOfClass("cn1$pk");
        if (pkName == null) {
            throw new IOException("Primary key required for update");
        }
        String tableName = getTableName(cmp);
        StringBuilder createStatement = new StringBuilder("UPDATE ");
        createStatement.append(tableName);
        createStatement.append(" SET ");

        int count = 0;
        ArrayList<Object> values = new ArrayList<Object>();
        for (PropertyBase p : cmp.getPropertyIndex()) {
            SqlType tp = getSqlType(p);
            if (tp == SqlType.SQL_EXCLUDE) {
                continue;
            }
            if (count > 0) {
                createStatement.append(",");
            }
            if (p instanceof Property) {
                values.add(tp.asUpdateInsertValue(p.get(), (Property) p));
            } else {
                // TODO
                values.add(null);
            }
            count++;
            String columnName = getColumnName(p);
            createStatement.append(columnName);
            createStatement.append(" = ?");
        }

        createStatement.append(" WHERE ");

        createStatement.append(pkName);
        createStatement.append(" = ?");

        Property p = (Property) cmp.getPropertyIndex().getIgnoreCase(pkName);
        values.add(p.get());

        execute(createStatement.toString(), values.toArray());
    }

    /// Deletes a table row matching the component
    ///
    /// #### Parameters
    ///
    /// - `cmp`: the component
    public void delete(PropertyBusinessObject cmp) throws IOException {
        String pkName = (String) cmp.getPropertyIndex().getMetaDataOfClass("cn1$pk");
        String tableName = getTableName(cmp);
        StringBuilder createStatement = new StringBuilder("DELETE FROM ");
        createStatement.append(tableName);
        createStatement.append(" WHERE ");


        if (pkName != null) {
            createStatement.append(pkName);
            createStatement.append(" = ?");
            Property p = (Property) cmp.getPropertyIndex().getIgnoreCase(pkName);
            execute(createStatement.toString(), new Object[]{p.get()});
        } else {
            int count = 0;
            Object[] values = new Object[cmp.getPropertyIndex().getSize()];
            for (PropertyBase p : cmp.getPropertyIndex()) {
                if (count != 0) {
                    createStatement.append(",");
                }
                if (p instanceof Property) {
                    values[count] = p.get();
                } else {
                    // TODO
                    values[count] = null;
                }
                count++;
                String columnName = getColumnName(p);
                createStatement.append(columnName);
                createStatement.append(" = ?");
            }
            execute(createStatement.toString(), values);
        }
    }

    /// Fetches the components from the database matching the given cmp description, the fields that aren't
    /// null within the cmp will match the where clause
    ///
    /// #### Parameters
    ///
    /// - `cmp`: the component to match
    ///
    /// - `orderBy`: the column to order by, can be null to ignore order
    ///
    /// - `ascending`: true to indicate ascending order
    ///
    /// - `maxElements`: the maximum number of elements returned can be 0 or lower to ignore
    ///
    /// - `page`: the page within the query to match the max elements value
    ///
    /// #### Returns
    ///
    /// the result of the query
    public List<PropertyBusinessObject> select(PropertyBusinessObject cmp, Property orderBy, boolean ascending, int maxElements, int page) throws IOException, InstantiationException {
        return selectImpl(false, cmp, orderBy, ascending, maxElements, page);
    }

    /// Fetches the components from the database matching the given cmp description, the fields that aren't
    /// null within the cmp will **NOT** match the where clause
    ///
    /// #### Parameters
    ///
    /// - `cmp`: the component to match
    ///
    /// - `orderBy`: the column to order by, can be null to ignore order
    ///
    /// - `ascending`: true to indicate ascending order
    ///
    /// - `maxElements`: the maximum number of elements returned can be 0 or lower to ignore
    ///
    /// - `page`: the page within the query to match the max elements value
    ///
    /// #### Returns
    ///
    /// the result of the query
    public List<PropertyBusinessObject> selectNot(PropertyBusinessObject cmp, Property orderBy, boolean ascending, int maxElements, int page) throws IOException, InstantiationException {
        return selectImpl(true, cmp, orderBy, ascending, maxElements, page);
    }

    /// Fetches the components from the database matching the given cmp description, the fields that aren't
    /// null within the cmp will match the where clause
    ///
    /// #### Parameters
    ///
    /// - `not`: indicates if the query should be a "not" query
    ///
    /// - `orderBy`: the column to order by, can be null to ignore order
    ///
    /// - `ascending`: true to indicate ascending order
    ///
    /// - `maxElements`: the maximum number of elements returned can be 0 or lower to ignore
    ///
    /// - `page`: the page within the query to match the max elements value
    ///
    /// #### Returns
    ///
    /// the result of the query
    private List<PropertyBusinessObject> selectImpl(boolean not, PropertyBusinessObject cmp, Property orderBy, boolean ascending, int maxElements, int page) throws IOException, InstantiationException {
        ArrayList<Object> params = new ArrayList<Object>();

        StringBuilder createStatement = new StringBuilder();
        boolean found = false;
        for (PropertyBase p : cmp.getPropertyIndex()) {
            if (p instanceof Property) {
                if (p.get() != null) {
                    if (found) {
                        createStatement.append(" AND ");
                    } else {
                        createStatement.append(" WHERE ");
                    }
                    found = true;
                    params.add(p.get());
                    createStatement.append(getColumnName(p));
                    if (not) {
                        createStatement.append(" <> ?");
                    } else {
                        createStatement.append(" = ?");
                    }
                }
            }
        }
        return selectImpl(cmp, createStatement.toString(), cmp.getClass(), params.toArray(), orderBy, ascending, maxElements, page);
    }

    /// Fetches the components from the database matching the given cmp description, the fields that aren't
    /// null within the cmp will match the where clause
    ///
    /// #### Parameters
    ///
    /// - `where`: the where statement
    ///
    /// - `propertyClass`: the class of the property business object
    ///
    /// - `params`: the parameters to use in the where statement
    ///
    /// - `orderBy`: the column to order by, can be null to ignore order
    ///
    /// - `ascending`: true to indicate ascending order
    ///
    /// - `maxElements`: the maximum number of elements returned can be 0 or lower to ignore
    ///
    /// - `page`: the page within the query to match the max elements value
    ///
    /// #### Returns
    ///
    /// the result of the query
    private List<PropertyBusinessObject> selectImpl(PropertyBusinessObject cmp, String where, Class propertyClass, Object[] params, Property orderBy, boolean ascending, int maxElements, int page) throws IOException, InstantiationException {
        String tableName = getTableName(cmp);
        StringBuilder createStatement = new StringBuilder("SELECT * FROM ");
        createStatement.append(tableName);

        if (where != null && where.length() > 0) {
            if (!where.toUpperCase().startsWith(" WHERE ")) {
                createStatement.append(" WHERE ");
            }
            createStatement.append(where);
        }

        if (orderBy != null) {
            createStatement.append(" ORDER BY ");
            createStatement.append(getColumnName(orderBy));
            if (!ascending) {
                createStatement.append(" DESC");
            }
        }

        if (maxElements > 0) {
            createStatement.append(" LIMIT ");
            createStatement.append(maxElements);
            if (page > 0) {
                createStatement.append(" OFFSET ");
                createStatement.append(page * maxElements);
            }
        }

        Cursor c = null; //NOPMD CloseResource - closed after the last row and in the catch below
        try {
            ArrayList<PropertyBusinessObject> response = new ArrayList<PropertyBusinessObject>();
            c = executeQuery(createStatement.toString(), params);
            while (c.next()) {
                PropertyBusinessObject pb = (PropertyBusinessObject) propertyClass.newInstance();
                for (PropertyBase p : pb.getPropertyIndex()) {
                    Row currentRow = c.getRow();
                    SqlType t = getSqlType(p);
                    if (t == SqlType.SQL_EXCLUDE) {
                        continue;
                    }
                    Object value = t.getValue(currentRow, c.getColumnIndex(getColumnName(p)), p);
                    if (p instanceof Property) {
                        ((Property) p).set(value);
                    }
                }
                response.add(pb);
            }
            c.close();
            return response;
        } catch (Throwable t) {
            Log.e(t);
            if (c != null) {
                c.close();
            }
            throw new IOException(t.toString(), t);
        }
    }

    /// Fetches the components from the database matching the given select builder query
    ///
    /// #### Returns
    ///
    /// the result of the query
    public SelectBuilder selectBuild() {
        return new SelectBuilder().seed();
    }

    /// Toggle verbose mode
    ///
    /// #### Parameters
    ///
    /// - `verbose`
    public void setVerbose(boolean verbose) {
        this.verbose = verbose;
    }

    public enum SqlType {
        SQL_EXCLUDE(null),
        SQL_TEXT("TEXT"),
        SQL_INTEGER("INTEGER") {
            @Override
            protected Object getValue(Row row, int index, PropertyBase base) throws IOException {
                return row.getInteger(index);
            }
        },
        SQL_BOOLEAN("BOOLEAN") {
            @Override
            protected Object getValue(Row row, int index, PropertyBase base) throws IOException {
                Integer i = row.getInteger(index);
                if (i == null) {
                    return null;
                }
                return i.intValue() == 1;
            }

            @Override
            protected Object asUpdateInsertValue(Object data, Property p) {
                if (data == null) {
                    return null;
                }
                return Util.toBooleanValue(data) ? 1 : 0;
            }
        },
        SQL_LONG("INTEGER") {
            @Override
            protected Object getValue(Row row, int index, PropertyBase base) throws IOException {
                return row.getLong(index);
            }
        },
        SQL_DATE("INTEGER") {
            @Override
            protected Object getValue(Row row, int index, PropertyBase base) throws IOException {
                return new Date(row.getLong(index) * 1000);
            }

            @Override
            protected Object asUpdateInsertValue(Object data, Property p) {
                if (data == null) {
                    return null;
                }
                return ((Date) data).getTime() / 1000;
            }
        },
        SQL_SHORT("INTEGER") {
            @Override
            protected Object getValue(Row row, int index, PropertyBase base) throws IOException {
                return row.getShort(index);
            }
        },
        SQL_FLOAT("REAL") {
            @Override
            protected Object getValue(Row row, int index, PropertyBase base) throws IOException {
                return row.getFloat(index);
            }
        },
        SQL_BLOB("TEXT") {
            @Override
            protected Object getValue(Row row, int index, PropertyBase base) throws IOException {
                String s = row.getString(index);
                if (s == null) {
                    return null;
                }
                byte[] d = Base64.decode(com.codename1.util.StringUtil.getBytes(s));
                Class t = base.getGenericType();
                if (t == EncodedImage.class) {
                    return EncodedImage.create(d);
                }
                return d;
            }

            @Override
            protected Object asUpdateInsertValue(Object data, Property p) {
                if (data == null) {
                    return null;
                }
                Class t = p.getGenericType();
                if (t == EncodedImage.class) {
                    return Base64.encode(((EncodedImage) data).getImageData());
                }
                return Base64.encode((byte[]) data);
            }
        },
        SQL_DOUBLE("REAL") {
            @Override
            protected Object getValue(Row row, int index, PropertyBase base) throws IOException {
                return row.getDouble(index);
            }
        };

        String dbType;

        SqlType(String dbType) {
            this.dbType = dbType;
        }

        protected Object getValue(Row row, int index, PropertyBase base) throws IOException {
            return row.getString(index);
        }

        protected Object asUpdateInsertValue(Object data, Property p) {
            return data;
        }
    }

    /// Used to build the where statement as a builder pattern
    public class SelectBuilder {
        private final PropertyBase property;
        private final String operator;
        private final String prefix;
        private final String suffix;
        private final SelectBuilder parent;
        private SelectBuilder child;

        private SelectBuilder() {
            this(null, null, null, null, null);
        }

        private SelectBuilder(PropertyBase property, String operator, String prefix, String suffix, SelectBuilder parent) {
            this.property = property;
            this.operator = operator;
            this.prefix = prefix;
            this.suffix = suffix;
            this.parent = parent;
            if (parent != null) {
                parent.child = this;
            }
        }

        /// An orderBy clause
        ///
        /// #### Parameters
        ///
        /// - `property`: the property
        ///
        /// - `ascending`: direction of the order by
        ///
        /// #### Returns
        ///
        /// the builder instance
        public SelectBuilder orderBy(PropertyBase property, boolean ascending) {
            return new SelectBuilder(property, null, " ORDER BY ", ascending ? "ASC" : "DESC", this);
        }

        /// An equals `=` operator
        ///
        /// #### Parameters
        ///
        /// - `property`: the property
        ///
        /// #### Returns
        ///
        /// the builder instance
        @SuppressWarnings("PMD.SuspiciousEqualsMethodName")
        public SelectBuilder equals(PropertyBase property) {
            return new SelectBuilder(property, " = ", null, null, this);
        }

        /// A not equals `<>` operator
        ///
        /// #### Parameters
        ///
        /// - `property`: the property
        ///
        /// #### Returns
        ///
        /// the builder instance
        public SelectBuilder notEquals(PropertyBase property) {
            return new SelectBuilder(property, " <> ", null, null, this);
        }

        /// A greater that `>` operator
        ///
        /// #### Parameters
        ///
        /// - `property`: the property
        ///
        /// #### Returns
        ///
        /// the builder instance
        public SelectBuilder gt(PropertyBase property) {
            return new SelectBuilder(property, " > ", null, null, this);
        }

        /// A lesser than `<` operator
        ///
        /// #### Parameters
        ///
        /// - `property`: the property
        ///
        /// #### Returns
        ///
        /// the builder instance
        public SelectBuilder lt(PropertyBase property) {
            return new SelectBuilder(property, " < ", null, null, this);
        }

        public List<PropertyBusinessObject> build(PropertyBusinessObject obj, int maxElements, int page) throws IOException, InstantiationException {
            SelectBuilder root = this;
            while (root.parent.property != null) {
                root = root.parent;
            }

            StringBuilder createStatement = new StringBuilder();

            boolean found = false;
            List<Object> paramList = new ArrayList<Object>();
            for (SelectBuilder sb = root; sb != null; sb = sb.child) {
                if (sb.prefix != null) {
                    createStatement.append(sb.prefix);
                }
                if (sb.property != null) {
                    if (found) {
                        createStatement.append(" AND ");
                    } else {
                        createStatement.append(" WHERE ");
                    }
                    found = true;
                    String columnName = getColumnNameImpl(sb.property);
                    createStatement.append(columnName);
                    createStatement.append(operator);
                    createStatement.append(" ? ");
                    paramList.add(obj.getPropertyIndex().get(sb.property.getName()).get());
                }
                if (sb.suffix != null) {
                    createStatement.append(sb.suffix);
                }
            }

            return selectImpl(obj, createStatement.toString(), obj.getClass(), paramList.toArray(),
                    null, false, maxElements, page);
        }

        SelectBuilder seed() {
            return new SelectBuilder(null, null, null, null, null);
        }
    }
}
