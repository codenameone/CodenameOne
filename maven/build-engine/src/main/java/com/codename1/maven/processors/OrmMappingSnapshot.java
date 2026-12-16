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
package com.codename1.maven.processors;

import com.codename1.maven.annotations.AnnotationValues;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/// A read-only copy of what [OrmAnnotationProcessor] decided about a module's
/// entities: tables, columns, keys, relations and indexes, in the build's own
/// terms. Produced by [OrmAnnotationProcessor#analyze] for tools that inspect a
/// mapping without building it (the database studio). Nothing here is live --
/// it is copied out, so a reader cannot disturb a processor run.
public final class OrmMappingSnapshot {
    private final List<Entity> entities;
    private final List<Query> queries;
    private final boolean serverSide;

    private OrmMappingSnapshot(List<Entity> entities, List<Query> queries, boolean serverSide) {
        this.entities = Collections.unmodifiableList(entities);
        this.queries = Collections.unmodifiableList(queries);
        this.serverSide = serverSide;
    }

    /// Every JPQL statement the generated repositories run, derived finders
    /// and non-native `@Query` methods alike, in repository order.
    public List<Query> getQueries() { return queries; }

    /// The entities, sorted by binary name.
    public List<Entity> getEntities() { return entities; }

    /// Whether the mapping was read in the server-side (backend) flavour.
    public boolean isServerSide() { return serverSide; }

    static OrmMappingSnapshot of(Iterable<OrmAnnotationProcessor.EntityClass> classes, boolean serverSide,
            List<String[]> statements) {
        List<Entity> out = new ArrayList<Entity>();
        for (OrmAnnotationProcessor.EntityClass ec : classes) {
            out.add(new Entity(ec));
        }
        List<Query> queries = new ArrayList<Query>();
        for (String[] statement : statements) {
            queries.add(new Query(statement[0], statement[1], statement[2]));
        }
        return new OrmMappingSnapshot(out, queries, serverSide);
    }

    /// One repository statement.
    public static final class Query {
        public final String repository;
        public final String method;
        public final String jpql;

        Query(String repository, String method, String jpql) {
            this.repository = repository;
            this.method = method.startsWith(repository + ".") ? method.substring(repository.length() + 1) : method;
            this.jpql = jpql;
        }
    }

    /// One mapped entity class.
    public static final class Entity {
        public final String binaryName;
        public final String tableName;
        public final String parent;
        public final String hierarchyRoot;
        public final String discriminatorValue;
        public final boolean record;
        public final boolean abstractClass;
        /// 0 identity/assigned, 1 UUID, 2 SEQUENCE, 3 TABLE.
        public final int generation;
        public final String generator;
        public final List<Field> fields;
        public final List<Relation> relations;
        public final List<Index> indexes;

        Entity(OrmAnnotationProcessor.EntityClass ec) {
            binaryName = ec.binaryName;
            tableName = ec.tableName;
            parent = ec.parent;
            hierarchyRoot = ec.hierarchyRoot;
            discriminatorValue = ec.discriminatorValue;
            record = ec.record;
            abstractClass = ec.abstractClass;
            generation = ec.generation;
            generator = ec.generator;
            List<Field> f = new ArrayList<Field>();
            for (OrmAnnotationProcessor.PersistedField pf : ec.fields) {
                f.add(new Field(pf));
            }
            fields = Collections.unmodifiableList(f);
            List<Relation> r = new ArrayList<Relation>();
            for (OrmAnnotationProcessor.RelationField rf : ec.relations) {
                r.add(new Relation(rf));
            }
            relations = Collections.unmodifiableList(r);
            List<Index> ix = new ArrayList<Index>();
            for (AnnotationValues values : ec.indexes) {
                ix.add(new Index(values, ec));
            }
            indexes = Collections.unmodifiableList(ix);
        }
    }

    /// One persisted column of an entity, including the columns a to-one
    /// relation stores.
    public static final class Field {
        public final String fieldName;
        public final String columnName;
        public final String javaType;
        /// The type the ORM writes for the column, or null when it is chosen
        /// per dialect at run time (see `dialectKind`).
        public final String sqlType;
        /// `@Column(type)` as written, or null.
        public final String explicitSqlType;
        /// The portable kind, a `com.codename1.db.sql.Dialect` constant (server flavour).
        public final int dialectKind;
        /// The value kind, as a `PropertyTypeKind.Kind` name.
        public final String kind;
        public final boolean nullable;
        public final boolean id;
        public final boolean autoIncrement;
        public final boolean version;
        public final boolean unique;
        public final boolean discriminator;
        public final boolean primitive;
        public final boolean lob;
        public final String collation;
        public final String converter;
        public final int temporal;
        /// The relation field this column belongs to, or null.
        public final String relationField;

        Field(OrmAnnotationProcessor.PersistedField pf) {
            fieldName = pf.fieldName;
            columnName = pf.columnName;
            javaType = pf.javaType;
            sqlType = pf.sqlType;
            explicitSqlType = pf.explicitSqlType;
            dialectKind = pf.dialectKind;
            kind = pf.kind == null ? null : pf.kind.kind.name();
            nullable = pf.nullable;
            id = pf.isId;
            autoIncrement = pf.autoIncrement;
            version = pf.version;
            unique = pf.unique;
            discriminator = pf.discriminator;
            primitive = pf.primitive;
            lob = pf.explicitSqlType != null && pf.explicitSqlType.toUpperCase(java.util.Locale.ROOT).contains("LOB");
            collation = pf.collation;
            converter = pf.converter;
            temporal = pf.temporal;
            relationField = pf.relation == null ? null : pf.relation.field;
        }
    }

    /// One relationship or element collection.
    public static final class Relation {
        public final String field;
        /// ManyToOne, OneToOne, OneToMany, ManyToMany or ElementCollection.
        public final String kind;
        public final String target;
        public final String mappedBy;
        public final String joinTable;
        public final String ownerColumn;
        public final String targetColumn;
        public final String orderColumn;
        public final String orderBy;
        public final String mapKey;
        public final boolean many;
        public final boolean lazy;
        public final boolean nullable;
        public final boolean unique;
        public final boolean element;
        public final boolean orphanRemoval;
        public final int cascade;

        Relation(OrmAnnotationProcessor.RelationField rf) {
            field = rf.field;
            kind = rf.kind;
            target = rf.target;
            mappedBy = rf.mappedBy == null ? "" : rf.mappedBy;
            joinTable = rf.table;
            ownerColumn = rf.ownerColumn;
            targetColumn = rf.targetColumn;
            orderColumn = rf.orderColumn;
            orderBy = rf.orderBy;
            mapKey = rf.mapKey;
            many = rf.many;
            lazy = rf.lazy;
            nullable = rf.nullable;
            unique = rf.unique;
            element = rf.element;
            orphanRemoval = rf.orphan;
            cascade = rf.cascade;
        }
    }

    /// One declared `@Index`, with its fields resolved to columns.
    public static final class Index {
        public final String name;
        public final boolean unique;
        public final List<String> columns;

        Index(AnnotationValues values, OrmAnnotationProcessor.EntityClass ec) {
            name = values.getStringOrDefault("name", "");
            unique = values.getBoolOrDefault("unique", false);
            List<String> cols = new ArrayList<String>();
            Object declared = values.get("fields");
            if (declared instanceof List) {
                for (Object fieldName : (List<?>) declared) {
                    String column = String.valueOf(fieldName);
                    for (OrmAnnotationProcessor.PersistedField pf : ec.fields) {
                        if (pf.fieldName.equals(column)) {
                            column = pf.columnName;
                            break;
                        }
                    }
                    cols.add(column);
                }
            }
            columns = Collections.unmodifiableList(cols);
        }
    }
}
