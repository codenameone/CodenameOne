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
package com.codename1.tools.dbmodel;

import com.codename1.db.sql.Dialect;
import com.codename1.maven.processors.OrmMappingSnapshot;
import java.util.List;
import java.util.Locale;

/// The tables the ORM would create for a mapping on one engine: what
/// `SessionImpl.createTables()` writes, rebuilt from the build's mapping
/// snapshot with the same `Dialect` the runtime uses. The live round-trip test
/// (create through the ORM, introspect, compare with this) is what holds the
/// two together.
final class PlannedSchema {
    private PlannedSchema() {
    }

    static Schema plan(OrmMappingSnapshot mapping, Engine engine) {
        Schema schema = new Schema("orm", engine.key);
        Dialect d = engine.dialect;
        for (OrmMappingSnapshot.Entity entity : mapping.getEntities()) {
            Schema.Table table = schema.table(entity.tableName);
            if (table == null) {
                // A single-table hierarchy shares one table; its members add columns.
                table = schema.add(new Schema.Table(entity.tableName));
            }
            for (OrmMappingSnapshot.Field f : entity.fields) {
                if (table.column(f.columnName) != null) {
                    continue;
                }
                int kind = kind(f);
                String type = type(f, kind, d, keyColumn(entity, f));
                boolean nullable = f.nullable && !f.id && !f.primitive
                        || engine == Engine.ORACLE && kind == Dialect.TEXT && f.temporal == 0 && !f.id && !f.autoIncrement;
                Schema.Column column = new Schema.Column(f.columnName, type, nullable, size(type), f.autoIncrement, f.collation);
                column.primitive = f.primitive;
                table.columns.add(column);
                if (f.id) {
                    table.primaryKey.add(f.columnName);
                }
                if (f.unique) {
                    Schema.Index ix = new Schema.Index("", true);
                    ix.columns.add(f.columnName);
                    table.indexes.add(ix);
                }
            }
            for (OrmMappingSnapshot.Index declared : entity.indexes) {
                Schema.Index ix = new Schema.Index(declared.name, declared.unique);
                ix.columns.addAll(declared.columns);
                table.indexes.add(ix);
            }
        }
        // Second pass, when every table exists: keys, join and element tables.
        for (OrmMappingSnapshot.Entity entity : mapping.getEntities()) {
            Schema.Table table = schema.table(entity.tableName);
            for (OrmMappingSnapshot.Relation r : entity.relations) {
                OrmMappingSnapshot.Entity target = entity(mapping, r.target);
                if (!r.many && r.mappedBy.length() == 0 && target != null) {
                    Schema.ForeignKey fk = new Schema.ForeignKey("", target.tableName);
                    for (OrmMappingSnapshot.Field f : entity.fields) {
                        if (r.field.equals(f.relationField)) {
                            fk.columns.add(f.columnName);
                        }
                    }
                    fk.targetColumns.addAll(keyColumns(target));
                    if (!fk.columns.isEmpty() && !containsKey(table, fk)) {
                        table.foreignKeys.add(fk);
                        // The runtime indexes every owning to-one key.
                        if (!table.leadingIndexOn(fk.columns.get(0))) {
                            Schema.Index ix = new Schema.Index("", r.unique);
                            ix.columns.addAll(fk.columns);
                            table.indexes.add(ix);
                        }
                    }
                } else if (r.many && r.mappedBy.length() == 0 && r.joinTable != null && r.joinTable.length() > 0
                        && schema.table(r.joinTable) == null) {
                    schema.add(joinTable(entity, r, target, d));
                }
            }
        }
        return schema;
    }

    private static boolean containsKey(Schema.Table table, Schema.ForeignKey fk) {
        for (Schema.ForeignKey existing : table.foreignKeys) {
            if (existing.columns.equals(fk.columns)) {
                return true;
            }
        }
        return false;
    }

    private static Schema.Table joinTable(OrmMappingSnapshot.Entity owner, OrmMappingSnapshot.Relation r,
            OrmMappingSnapshot.Entity target, Dialect d) {
        Schema.Table t = new Schema.Table(r.joinTable);
        List<String> ownerKeys = keyColumns(owner);
        Schema.ForeignKey ownerFk = new Schema.ForeignKey("", owner.tableName);
        for (String key : ownerKeys) {
            String col = r.ownerColumn + (ownerKeys.size() == 1 ? "" : "_" + key);
            t.columns.add(new Schema.Column(col, keyType(owner, key, d), false, -1, false, null));
            t.primaryKey.add(col);
            ownerFk.columns.add(col);
            ownerFk.targetColumns.add(key);
        }
        t.foreignKeys.add(ownerFk);
        boolean ordered = r.orderColumn != null && r.orderColumn.length() > 0;
        boolean keyed = r.mapKey != null && r.mapKey.length() > 0;
        if (r.element || target == null) {
            // createElementTable: a Set with no position is keyed by its value,
            // anything else by the position (or the map key) beside the owner.
            boolean byValue = !ordered && !keyed;
            t.columns.add(new Schema.Column(r.targetColumn, "", !byValue, -1, false, null));
            if (byValue) {
                t.primaryKey.add(r.targetColumn);
            }
        } else {
            List<String> targetKeys = keyColumns(target);
            Schema.ForeignKey targetFk = new Schema.ForeignKey("", target.tableName);
            Schema.Index ix = new Schema.Index("", r.unique);
            for (String key : targetKeys) {
                String col = r.targetColumn + (targetKeys.size() == 1 ? "" : "_" + key);
                t.columns.add(new Schema.Column(col, keyType(target, key, d), false, -1, false, null));
                if (!ordered) {
                    // An ordered list is keyed by its position, not its target.
                    t.primaryKey.add(col);
                }
                targetFk.columns.add(col);
                targetFk.targetColumns.add(key);
                ix.columns.add(col);
            }
            t.foreignKeys.add(targetFk);
            t.indexes.add(ix);
        }
        if (ordered) {
            t.columns.add(new Schema.Column(r.orderColumn, "INTEGER", false, -1, false, null));
        }
        if (keyed && (r.element || target == null)) {
            t.columns.add(new Schema.Column(r.mapKey, d.assignedKeyColumn(Dialect.TEXT)
                    .replace(" PRIMARY KEY", "").replace(" NOT NULL", ""), false, -1, false, null));
            t.primaryKey.add(r.mapKey);
        } else if (ordered && (r.element || target == null || !keyed)) {
            t.primaryKey.add(r.orderColumn);
        }
        return t;
    }

    private static String keyType(OrmMappingSnapshot.Entity entity, String column, Dialect d) {
        for (OrmMappingSnapshot.Field f : entity.fields) {
            if (f.columnName.equals(column)) {
                return type(f, kind(f), d);
            }
        }
        return "";
    }

    static OrmMappingSnapshot.Entity entity(OrmMappingSnapshot mapping, String binaryName) {
        for (OrmMappingSnapshot.Entity e : mapping.getEntities()) {
            if (e.binaryName.equals(binaryName)) {
                return e;
            }
        }
        return null;
    }

    static List<String> keyColumns(OrmMappingSnapshot.Entity entity) {
        List<String> out = new java.util.ArrayList<String>();
        for (OrmMappingSnapshot.Field f : entity.fields) {
            if (f.id) {
                out.add(f.columnName);
            }
        }
        return out;
    }

    /// The portable storage kind, a `Dialect` constant. The server flavour
    /// records it; the client flavour is derived from the value kind the same
    /// way the generated model does.
    static int kind(OrmMappingSnapshot.Field f) {
        if (f.dialectKind != 0 || f.kind == null) {
            return f.dialectKind;
        }
        String k = f.kind;
        String type = f.javaType == null ? "" : f.javaType;
        if ("INT".equals(k) || "SHORT".equals(k) || "BYTE".equals(k) || "CHAR".equals(k)) {
            return Dialect.INTEGER;
        }
        if ("LONG".equals(k)) {
            return Dialect.BIGINT;
        }
        if ("DOUBLE".equals(k) || "FLOAT".equals(k)) {
            return Dialect.REAL;
        }
        if ("BOOLEAN".equals(k)) {
            return Dialect.BOOLEAN;
        }
        if ("DATE".equals(k) || type.startsWith("java.time.")) {
            return Dialect.TIMESTAMP;
        }
        if ("BYTE_ARRAY".equals(k)) {
            return Dialect.BLOB;
        }
        return Dialect.TEXT;
    }

    /// SessionImpl.keyColumn: an id, a field some `@Index` names, or a to-one key column
    /// takes the engine's bounded key type (VARCHAR(255) on MySQL) rather than the plain
    /// one. A `unique` field does not; on MySQL it stays LONGTEXT, which is why the rules
    /// report it.
    static boolean keyColumn(OrmMappingSnapshot.Entity entity, OrmMappingSnapshot.Field f) {
        if (f.id || f.relationField != null) {
            return true;
        }
        for (OrmMappingSnapshot.Index ix : entity.indexes) {
            for (String c : ix.columns) {
                if (c.equalsIgnoreCase(f.columnName)) {
                    return true;
                }
            }
        }
        return false;
    }

    static String type(OrmMappingSnapshot.Field f, int kind, Dialect d) {
        return type(f, kind, d, f.id && !f.autoIncrement);
    }

    static String type(OrmMappingSnapshot.Field f, int kind, Dialect d, boolean key) {
        if (f.explicitSqlType != null) {
            return f.explicitSqlType.toUpperCase(Locale.ROOT);
        }
        if (f.temporal == 1) {
            return "DATE";
        }
        if (f.temporal == 2) {
            String n = d.getName();
            return "sqlserver".equals(n) ? "DATETIME2(3)" : "postgresql".equals(n) ? "TIMESTAMP(3)"
                    : "mysql".equals(n) ? "DATETIME(3)" : "TIMESTAMP";
        }
        if (key && !f.autoIncrement) {
            String declaration = d.assignedKeyColumn(kind);
            int end = declaration.indexOf(" PRIMARY KEY");
            return (end < 0 ? d.columnType(kind) : declaration.substring(0, end).replace(" NOT NULL", ""))
                    .toUpperCase(Locale.ROOT);
        }
        String type = d.columnType(kind);
        int collate = type.indexOf(" COLLATE ");
        return (collate < 0 ? type : type.substring(0, collate)).toUpperCase(Locale.ROOT);
    }

    /// The declared length of a character type, `VARCHAR(255)` -> 255; -1 if none.
    static int size(String type) {
        int open = type.indexOf('(');
        int close = type.indexOf(')', open + 1);
        if (open < 0 || close < 0 || !type.contains("CHAR")) {
            return -1;
        }
        try {
            return Integer.parseInt(type.substring(open + 1, close).trim());
        } catch (NumberFormatException max) {
            return -1;
        }
    }
}
