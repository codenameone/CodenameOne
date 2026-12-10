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

import com.codename1.maven.processors.OrmMappingSnapshot;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/// One analysis: the project's mapping, the schema it is checked against, the
/// tables the ORM would create on each target engine, and the findings. This
/// is what the CLI prints and the studio draws.
public final class DbModel {
    final ProjectReader project;
    final List<Engine> engines;
    /// The schema compared with the mapping: a live database, the migrations, or null.
    final Schema actual;
    final Engine actualEngine;
    final List<Finding> findings;

    DbModel(ProjectReader project, List<Engine> engines, Schema actual, Engine actualEngine, List<String> migrationProblems) {
        this.project = project;
        this.engines = engines;
        this.actual = actual;
        this.actualEngine = actualEngine;
        Rules.Input in = new Rules.Input();
        in.mapping = project.mapping;
        in.buildErrors = project.buildErrors;
        in.migrationProblems = migrationProblems;
        in.engines = engines;
        in.actual = actual;
        in.actualEngine = actualEngine;
        in.migrationIndexes = project.migrationIndexes();
        this.findings = Collections.unmodifiableList(Rules.run(in));
    }

    public List<Finding> getFindings() {
        return findings;
    }

    /// The worst severity among findings, or null when there are none.
    Finding.Severity worst() {
        return findings.isEmpty() ? null : findings.get(0).severity;
    }

    int count(Finding.Severity s) {
        int n = 0;
        for (Finding f : findings) {
            if (f.severity == s) {
                n++;
            }
        }
        return n;
    }

    // ------------------------------------------------------------- JSON

    String summaryJson() {
        StringBuilder sb = new StringBuilder();
        Json.Writer w = new Json.Writer(sb);
        w.beginObject();
        writeSummary(w);
        w.endObject();
        return sb.toString();
    }

    private void writeSummary(Json.Writer w) {
        OrmMappingSnapshot m = project.mapping;
        w.name("flavour").value(project.serverSide ? "server" : "client")
                .name("entities").value(m == null ? 0 : m.getEntities().size())
                .name("queries").value(m == null ? 0 : m.getQueries().size())
                .name("migrations").value(project.migrations.size())
                .name("compared").value(actual == null ? "none" : actual.source)
                .name("comparedEngine").value(actual == null ? null : actualEngine == null ? actual.engine : actualEngine.key)
                .name("engines").beginArray();
        for (Engine e : engines) {
            w.value(e.key);
        }
        w.endArray().name("errors").value(count(Finding.Severity.ERROR))
                .name("warnings").value(count(Finding.Severity.WARNING))
                .name("infos").value(count(Finding.Severity.INFO));
    }

    String findingsJson(String category, String minSeverity, String subjectPrefix) {
        StringBuilder sb = new StringBuilder();
        Json.Writer w = new Json.Writer(sb);
        w.beginArray();
        for (Finding f : filter(category, minSeverity, subjectPrefix)) {
            f.write(w);
        }
        w.endArray();
        return sb.toString();
    }

    List<Finding> filter(String category, String minSeverity, String subjectPrefix) {
        Finding.Severity floor = minSeverity == null ? Finding.Severity.INFO
                : Finding.Severity.valueOf(minSeverity.toUpperCase(java.util.Locale.ROOT));
        List<Finding> out = new ArrayList<Finding>();
        for (Finding f : findings) {
            if ((category == null || category.equalsIgnoreCase(f.category)) && f.severity.compareTo(floor) <= 0
                    && (subjectPrefix == null || f.subject.startsWith(subjectPrefix))) {
                out.add(f);
            }
        }
        return out;
    }

    /// The whole model: summary, mapping, schemas and findings.
    String toJson() {
        StringBuilder sb = new StringBuilder();
        Json.Writer w = new Json.Writer(sb);
        w.beginObject().name("summary").beginObject();
        writeSummary(w);
        w.endObject();
        w.name("entities").beginArray();
        if (project.mapping != null) {
            Map<Engine, Schema> plans = plans();
            for (OrmMappingSnapshot.Entity e : project.mapping.getEntities()) {
                writeEntity(w, project.mapping, e, plans);
            }
        }
        w.endArray();
        w.name("queries").beginArray();
        if (project.mapping != null) {
            for (OrmMappingSnapshot.Query q : project.mapping.getQueries()) {
                w.beginObject().name("repository").value(q.repository).name("method").value(q.method)
                        .name("jpql").value(q.jpql).endObject();
            }
        }
        w.endArray();
        w.name("planned").beginObject();
        if (project.mapping != null) {
            for (Engine e : engines) {
                w.name(e.key);
                writeSchema(w, PlannedSchema.plan(project.mapping, e));
            }
        }
        w.endObject();
        w.name("actual");
        if (actual == null) {
            w.value((String) null);
        } else {
            writeSchema(w, actual);
        }
        w.name("matrix");
        writeMatrix(w);
        w.name("findings").beginArray();
        for (Finding f : findings) {
            f.write(w);
        }
        w.endArray().endObject();
        return sb.toString();
    }

    String entityJson(String name) {
        if (project.mapping == null) {
            return "null";
        }
        for (OrmMappingSnapshot.Entity e : project.mapping.getEntities()) {
            if (e.binaryName.equals(name) || e.binaryName.endsWith("." + name)) {
                StringBuilder sb = new StringBuilder();
                writeEntity(new Json.Writer(sb), project.mapping, e, plans());
                return sb.toString();
            }
        }
        return "null";
    }

    String tableJson(String name) {
        Schema s = actual != null && actual.table(name) != null ? actual
                : project.mapping == null ? null : PlannedSchema.plan(project.mapping, engines.get(0));
        Schema.Table t = s == null ? null : s.table(name);
        if (t == null) {
            return "null";
        }
        StringBuilder sb = new StringBuilder();
        writeTable(new Json.Writer(sb), t);
        return sb.toString();
    }

    private Map<Engine, Schema> plans() {
        Map<Engine, Schema> out = new java.util.LinkedHashMap<Engine, Schema>();
        for (Engine e : engines) {
            out.put(e, PlannedSchema.plan(project.mapping, e));
        }
        return out;
    }

    /// One entity and how each of its fields is stored: the column, the SQL type the ORM
    /// plans for it on every engine, and the type the compared schema really has (or
    /// `missing`). A relation says what it becomes: a key column pointing at the target's
    /// key, a join or element table with its columns, or nothing on this side (`mappedBy`).
    // The mapping is a parameter rather than a read of project.mapping: every
    // caller has already null-checked it, and SpotBugs cannot see that across
    // the call (UWF_FIELD_NOT_INITIALIZED_IN_CONSTRUCTOR).
    private void writeEntity(Json.Writer w, OrmMappingSnapshot mapping, OrmMappingSnapshot.Entity e,
            Map<Engine, Schema> plans) {
        boolean generated = false;
        for (OrmMappingSnapshot.Field f : e.fields) {
            generated |= f.id && f.autoIncrement;
        }
        Schema.Table real = actual == null ? null : actual.table(e.tableName);
        w.beginObject().name("name").value(e.binaryName).name("table").value(e.tableName)
                .name("parent").value(e.parent).name("hierarchyRoot").value(e.hierarchyRoot)
                .name("discriminator").value(e.discriminatorValue).name("record").value(e.record)
                .name("tableExists").value(actual == null ? null : real == null ? "no" : "yes")
                .name("generation").value(!generated ? "assigned" : e.generation == 1 ? "uuid" : e.generation == 2
                        ? "sequence" : e.generation == 3 ? "table" : "identity").name("fields").beginArray();
        for (OrmMappingSnapshot.Field f : e.fields) {
            w.beginObject().name("field").value(f.fieldName).name("column").value(f.columnName)
                    .name("javaType").value(f.javaType).name("kind").value(f.kind)
                    .name("explicitType").value(f.explicitSqlType).name("nullable").value(f.nullable)
                    .name("id").value(f.id).name("generated").value(f.autoIncrement).name("version").value(f.version)
                    .name("unique").value(f.unique).name("relation").value(f.relationField)
                    .name("collation").value(f.collation).name("types").beginObject();
            for (Map.Entry<Engine, Schema> plan : plans.entrySet()) {
                Schema.Table t = plan.getValue().table(e.tableName);
                Schema.Column c = t == null ? null : t.column(f.columnName);
                w.name(plan.getKey().key).value(c == null ? null : c.type);
            }
            w.endObject();
            if (actual != null) {
                Schema.Column c = real == null ? null : real.column(f.columnName);
                w.name("actualType").value(c == null ? "missing" : c.type)
                        .name("actualNullable").value(c != null && c.nullable);
            }
            w.endObject();
        }
        w.endArray().name("relations").beginArray();
        Schema first = plans.isEmpty() ? null : plans.values().iterator().next();
        for (OrmMappingSnapshot.Relation r : e.relations) {
            w.beginObject().name("field").value(r.field).name("kind").value(r.kind).name("target").value(r.target)
                    .name("mappedBy").value(r.mappedBy).name("joinTable").value(r.many ? r.joinTable : null)
                    .name("lazy").value(r.lazy).name("nullable").value(r.nullable).name("cascade").value(r.cascade)
                    .name("orderBy").value(r.orderBy).name("orderColumn").value(r.orderColumn);
            OrmMappingSnapshot.Entity target = null;
            for (OrmMappingSnapshot.Entity x : mapping.getEntities()) {
                if (x.binaryName.equals(r.target)) {
                    target = x;
                }
            }
            w.name("targetTable").value(target == null ? null : target.tableName);
            // The columns this side stores: the key columns of a to-one, or nothing.
            w.name("columns").beginArray();
            for (OrmMappingSnapshot.Field f : e.fields) {
                if (r.field.equals(f.relationField)) {
                    w.value(f.columnName);
                }
            }
            w.endArray().name("targetColumns").beginArray();
            if (target != null) {
                for (String k : PlannedSchema.keyColumns(target)) {
                    w.value(k);
                }
            }
            w.endArray();
            Schema.Table join = r.many && r.joinTable != null && first != null ? first.table(r.joinTable) : null;
            if (join != null) {
                w.name("joinColumns");
                writeTable(w, join);
            }
            w.endObject();
        }
        w.endArray().name("indexes").beginArray();
        for (OrmMappingSnapshot.Index ix : e.indexes) {
            w.beginObject().name("name").value(ix.name).name("unique").value(ix.unique).name("columns").beginArray();
            for (String c : ix.columns) {
                w.value(c);
            }
            w.endArray().endObject();
        }
        w.endArray().endObject();
    }

    private static void writeSchema(Json.Writer w, Schema s) {
        w.beginObject().name("source").value(s.source).name("engine").value(s.engine).name("tables").beginArray();
        for (Schema.Table t : s.tables()) {
            writeTable(w, t);
        }
        w.endArray().endObject();
    }

    private static void writeTable(Json.Writer w, Schema.Table t) {
        w.beginObject().name("name").value(t.name).name("columns").beginArray();
        for (Schema.Column c : t.columns) {
            w.beginObject().name("name").value(c.name).name("type").value(c.type).name("nullable").value(c.nullable)
                    .name("generated").value(c.autoIncrement).name("collation").value(c.collation == null ? "" : c.collation)
                    .endObject();
        }
        w.endArray().name("primaryKey").beginArray();
        for (String k : t.primaryKey) {
            w.value(k);
        }
        w.endArray().name("foreignKeys").beginArray();
        for (Schema.ForeignKey fk : t.foreignKeys) {
            w.beginObject().name("name").value(fk.name).name("columns").beginArray();
            for (String c : fk.columns) {
                w.value(c);
            }
            w.endArray().name("target").value(fk.targetTable).name("targetColumns").beginArray();
            for (String c : fk.targetColumns) {
                w.value(c);
            }
            w.endArray().endObject();
        }
        w.endArray().name("indexes").beginArray();
        for (Schema.Index ix : t.indexes) {
            w.beginObject().name("name").value(ix.name).name("unique").value(ix.unique).name("columns").beginArray();
            for (String c : ix.columns) {
                w.value(c);
            }
            w.endArray().endObject();
        }
        w.endArray().endObject();
    }

    /// Entity by engine: the worst severity of the findings about that entity
    /// (or its table) on that engine. The studio draws it as a heat map.
    private void writeMatrix(Json.Writer w) {
        w.beginObject().name("engines").beginArray();
        for (Engine e : engines) {
            w.value(e.key);
        }
        w.endArray().name("rows").beginArray();
        if (project.mapping != null) {
            for (OrmMappingSnapshot.Entity e : project.mapping.getEntities()) {
                w.beginObject().name("entity").value(e.binaryName).name("cells").beginArray();
                for (Engine engine : engines) {
                    Finding.Severity worst = null;
                    for (Finding f : findings) {
                        boolean about = f.subject.startsWith("entity:" + e.binaryName)
                                || f.subject.equals("table:" + e.tableName) || f.subject.startsWith("table:" + e.tableName + ".")
                                || f.subject.startsWith("table:" + e.tableName + " ");
                        if (about && (f.engines.isEmpty() || f.engines.contains(engine.key))
                                && (worst == null || f.severity.compareTo(worst) < 0)) {
                            worst = f.severity;
                        }
                    }
                    w.value(worst == null ? "OK" : worst.name());
                }
                w.endArray().endObject();
            }
        }
        w.endArray().endObject();
    }
}
