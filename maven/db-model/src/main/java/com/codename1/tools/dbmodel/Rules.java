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
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/// The rules. Each one is deterministic: it reads the mapping, the planned
/// schemas and (when there is one) the actual schema, and adds findings. No
/// rule guesses from names or samples data.
///
/// [#CATALOG] is the list a reader gets from `db-model rules`; every id a
/// rule emits must be in it, which `RulesTest` holds.
final class Rules {
    private Rules() {
    }

    /// id, severity, title. The title is the one line a rule documents itself with.
    static final String[][] CATALOG = {
        {"ORM-BUILD", "ERROR", "The build refuses this mapping (the ORM processor's own error)"},
        {"ORM-EAGER-COLLECTION", "WARNING", "A collection is fetched eagerly, so every load of the owner loads all of it"},
        {"ORM-UNORDERED-LIST", "INFO", "A List relation has no @OrderBy or @OrderColumn, so its order is whatever the engine returns"},
        {"MAP-TABLE-MISSING", "ERROR", "An entity's table does not exist"},
        {"MAP-COLUMN-MISSING", "ERROR", "A mapped column does not exist"},
        {"MAP-COLUMN-TYPE", "WARNING", "A column's type cannot hold what the field stores"},
        {"MAP-NULLABLE-FIELD", "ERROR", "The field can be null and the column refuses null"},
        {"MAP-NULLABLE-COLUMN", "WARNING", "The field is required and the column accepts null"},
        {"MAP-LENGTH", "WARNING", "The column is shorter than the text the mapping allows"},
        {"MAP-PRIMARY-KEY", "ERROR", "The table's primary key differs from the entity's identifier"},
        {"MAP-FOREIGN-KEY-MISSING", "WARNING", "A relation has no foreign key constraint behind it"},
        {"MAP-UNMAPPED-REQUIRED-COLUMN", "ERROR", "A NOT NULL column with no default is not mapped, so every insert fails"},
        {"MAP-UNMAPPED-COLUMN", "INFO", "A column no entity maps"},
        {"MAP-UNMAPPED-TABLE", "INFO", "A table no entity maps"},
        {"MAP-MIGRATION-FAILED", "ERROR", "A migration script does not run on SQLite"},
        {"PERF-FOREIGN-KEY-UNINDEXED", "WARNING", "A foreign key column has no index, so joins and cascading deletes scan the table"},
        {"PERF-QUERY-UNINDEXED", "WARNING", "A repository query filters on a column no index starts with"},
        {"PERF-BLOB-IN-ENTITY", "INFO", "A binary column is loaded with every row of its entity"},
        {"PERF-RANDOM-KEY", "WARNING", "A UUID primary key on an engine that clusters rows by primary key"},
        {"PERF-WIDE-TABLE", "INFO", "A table with more than 40 columns"},
        {"XDB-IDENTIFIER-LENGTH", "ERROR", "A name is longer than the engine accepts"},
        {"XDB-RESERVED-WORD", "INFO", "A name is a reserved word on an engine; hand-written SQL must quote it"},
        {"XDB-EMPTY-STRING-NULL", "WARNING", "Oracle stores an empty string as NULL, so this field cannot tell them apart"},
        {"XDB-REQUIRED-CYCLE", "ERROR", "Required relations form a cycle, which an engine with immediate foreign keys cannot insert"},
        {"XDB-INDEX-KEY-SIZE", "ERROR", "An index or key is wider than the engine's key limit"},
        {"XDB-EXPLICIT-TYPE", "WARNING", "@Column(type) names a type some target engine does not have"},
        {"XDB-COLLATION", "WARNING", "@Column(collation) names an engine-specific collation while several engines are targeted"},
        {"XDB-TIMESTAMP-2038", "ERROR", "A MySQL TIMESTAMP column ends in 2038"},
    };

    static String severity(String rule) {
        for (String[] r : CATALOG) {
            if (r[0].equals(rule)) {
                return r[1];
            }
        }
        throw new IllegalStateException("Rule not in the catalog: " + rule);
    }

    /// Everything a run looks at.
    static final class Input {
        OrmMappingSnapshot mapping;
        List<String> buildErrors = Collections.emptyList();
        List<String> migrationProblems = Collections.emptyList();
        List<Engine> engines = Arrays.asList(Engine.values());
        /// The schema to compare with, or null; and the engine it is on.
        Schema actual;
        Engine actualEngine;
        /// The indexes the project's migration scripts declare, of any engine.
        MigrationIndexes migrationIndexes = new MigrationIndexes();
    }

    static List<Finding> run(Input in) {
        List<Finding> out = new ArrayList<Finding>();
        for (String error : in.buildErrors) {
            add(out, "ORM-BUILD", "build", error, "Fix the mapping; the build will refuse it with the same message.");
        }
        for (String problem : in.migrationProblems) {
            add(out, "MAP-MIGRATION-FAILED", "migrations", problem,
                    "Put engine-specific SQL in the engine's subdirectory (sqlite, postgresql, mysql, sqlserver, oracle).");
        }
        if (in.mapping != null) {
            ormRules(in, out);
            perfRules(in, out);
            crossDbRules(in, out);
            if (in.actual != null) {
                Engine engine = in.actualEngine == null ? Engine.SQLITE : in.actualEngine;
                compare(in.mapping, PlannedSchema.plan(in.mapping, engine), in.actual, engine, out);
            }
        }
        Collections.sort(out, Finding.ORDER);
        // The same finding from two paths (two engines planning one table) once.
        List<Finding> unique = new ArrayList<Finding>();
        Set<String> seen = new HashSet<String>();
        for (Finding f : out) {
            if (seen.add(f.rule + "\u0000" + f.subject + "\u0000" + f.message + "\u0000" + f.engines)) {
                unique.add(f);
            }
        }
        return unique;
    }

    private static void add(List<Finding> out, String rule, String subject, String message, String hint, Engine... engines) {
        List<String> keys = new ArrayList<String>();
        for (Engine e : engines) {
            keys.add(e.key);
        }
        out.add(new Finding(rule, Finding.Severity.valueOf(severity(rule)), subject, message, hint, keys));
    }

    private static String simple(String binaryName) {
        int dot = binaryName.lastIndexOf('.');
        return dot < 0 ? binaryName : binaryName.substring(dot + 1);
    }

    // ---------------------------------------------------------------- ORM

    private static void ormRules(Input in, List<Finding> out) {
        for (OrmMappingSnapshot.Entity e : in.mapping.getEntities()) {
            for (OrmMappingSnapshot.Relation r : e.relations) {
                String subject = "entity:" + e.binaryName + "." + r.field;
                if (r.many && !r.lazy) {
                    add(out, "ORM-EAGER-COLLECTION", subject, simple(e.binaryName) + "." + r.field
                            + " is loaded with every " + simple(e.binaryName),
                            "Use fetch = FetchType.LAZY and load it inside a session when it is needed.");
                }
                if (r.many && !r.element && (r.orderBy == null || r.orderBy.length() == 0)
                        && (r.orderColumn == null || r.orderColumn.length() == 0)
                        && (r.mapKey == null || r.mapKey.length() == 0)) {
                    add(out, "ORM-UNORDERED-LIST", subject, simple(e.binaryName) + "." + r.field
                            + " has no defined order; engines return rows in different orders",
                            "Add @OrderBy(\"field\") or @OrderColumn if the order matters.");
                }
            }
        }
    }

    // ---------------------------------------------------------------- PERF

    private static final Pattern FROM = Pattern.compile("(?i)\\bfrom\\s+([\\w.$]+)\\s+(?:as\\s+)?(\\w+)");
    private static final Pattern WHERE = Pattern.compile("(?i)\\bwhere\\b(.*?)(?:\\border\\s+by\\b|\\bgroup\\s+by\\b|$)");

    private static void perfRules(Input in, List<Finding> out) {
        boolean clustered = false;
        for (Engine e : in.engines) {
            clustered |= e == Engine.MYSQL || e == Engine.MARIADB || e == Engine.SQLSERVER;
        }
        // Indexes as the ORM would create them, which are the same on every engine.
        Schema planned = PlannedSchema.plan(in.mapping, in.engines.get(0));
        for (OrmMappingSnapshot.Entity e : in.mapping.getEntities()) {
            Schema.Table table = planned.table(e.tableName);
            for (OrmMappingSnapshot.Field f : e.fields) {
                if (PlannedSchema.kind(f) == com.codename1.db.sql.Dialect.BLOB && !f.id) {
                    add(out, "PERF-BLOB-IN-ENTITY", "entity:" + e.binaryName + "." + f.fieldName,
                            e.tableName + "." + f.columnName + " is read every time a " + simple(e.binaryName) + " is loaded",
                            "Move large binary data to its own entity behind a lazy relation, or to file storage.");
                }
            }
            if (clustered && e.generation == 1) {
                List<Engine> hit = new ArrayList<Engine>();
                for (Engine engine : in.engines) {
                    if (engine == Engine.MYSQL || engine == Engine.MARIADB || engine == Engine.SQLSERVER) {
                        hit.add(engine);
                    }
                }
                add(out, "PERF-RANDOM-KEY", "entity:" + e.binaryName, e.tableName
                        + " is clustered by a random UUID key, so every insert lands on a random page",
                        "Use identity or sequence generation for the key, and keep a UUID as a unique secondary column.",
                        hit.toArray(new Engine[0]));
            }
            if (table != null && table.columns.size() > 40 && e.hierarchyRoot == null) {
                add(out, "PERF-WIDE-TABLE", "table:" + table.name, table.name + " has " + table.columns.size() + " columns",
                        "Split rarely used columns into an embedded or related entity.");
            }
        }
        for (OrmMappingSnapshot.Query q : in.mapping.getQueries()) {
            Matcher from = FROM.matcher(q.jpql);
            Matcher where = WHERE.matcher(q.jpql);
            if (!from.find() || !where.find()) {
                continue;
            }
            OrmMappingSnapshot.Entity e = byName(in.mapping, from.group(1));
            if (e == null) {
                continue;
            }
            Schema.Table table = planned.table(e.tableName);
            Matcher path = Pattern.compile("\\b" + Pattern.quote(from.group(2)) + "\\.(\\w+)\\b").matcher(where.group(1));
            Set<String> fields = new LinkedHashSet<String>();
            while (path.find()) {
                fields.add(path.group(1));
            }
            // One finding a query, and only when no filtered column can lead an index:
            // "userId = ?1 AND revoked = false" is served by an index on userId alone.
            List<OrmMappingSnapshot.Field> unindexed = new ArrayList<OrmMappingSnapshot.Field>();
            boolean served = false;
            for (String field : fields) {
                OrmMappingSnapshot.Field f = field(e, field);
                if (f == null || table == null) {
                    continue;
                }
                // Served by the mapping's own indexes, the compared schema's, or a migration's.
                Schema.Table real = in.actual == null ? null : in.actual.table(e.tableName);
                if (table.leadingIndexOn(f.columnName) || real != null && real.leadingIndexOn(f.columnName)
                        || in.migrationIndexes.leads(e.tableName, f.columnName)) {
                    served = true;
                } else {
                    unindexed.add(f);
                }
            }
            if (!served && !unindexed.isEmpty()) {
                OrmMappingSnapshot.Field f = unindexed.get(0);
                add(out, "PERF-QUERY-UNINDEXED", "query:" + q.repository + "." + q.method,
                        simple(q.repository) + "." + q.method + " filters on " + e.tableName + "." + f.columnName
                                + ", which no index starts with in the mapping"
                                + (in.actual == null ? " or the migrations" : ", the migrations or the " + in.actual.source),
                        "Add @Index(fields = \"" + f.fieldName + "\") to @Entity on " + simple(e.binaryName) + ".");
            }
        }
    }

    private static OrmMappingSnapshot.Entity byName(OrmMappingSnapshot mapping, String name) {
        for (OrmMappingSnapshot.Entity e : mapping.getEntities()) {
            if (e.binaryName.equals(name) || simple(e.binaryName).equals(name)) {
                return e;
            }
        }
        return null;
    }

    private static OrmMappingSnapshot.Field field(OrmMappingSnapshot.Entity e, String name) {
        for (OrmMappingSnapshot.Field f : e.fields) {
            if (f.fieldName.equals(name)) {
                return f;
            }
        }
        return null;
    }

    // ---------------------------------------------------------------- XDB

    /// Reserved words that a table or column of an ORM schema is likely to
    /// collide with. Not each engine's whole list -- the ORM quotes every
    /// identifier it writes, so this only warns about hand-written SQL.
    private static final Map<Engine, Set<String>> RESERVED = new HashMap<Engine, Set<String>>();

    static {
        // Words reserved on every engine here: the intersection of the engines' own reserved
        // word lists, not merely SQL keywords. A word only some reserve goes on their lines;
        // listing a non-reserved keyword (MySQL's STATUS, PostgreSQL's KEY) is a false finding.
        String common = "all and as asc between by case check column constraint create cross current_date current_time "
                + "current_timestamp default delete desc distinct drop else exists foreign from grant group "
                + "having in inner insert intersect into is join left like not null on or order outer primary "
                + "references right select set table then to union unique update using values when where with";
        RESERVED.put(Engine.SQLITE, words(common + " abort autoincrement end false full glob index key limit natural"
                + " offset pragma regexp replace rowid true"));
        RESERVED.put(Engine.POSTGRESQL, words(common + " analyse analyze array do end false full limit offset only"
                + " placing returning session_user symmetric true user window"));
        RESERVED.put(Engine.MYSQL, words(common + " condition div dual false index interval key limit maxvalue mod range"
                + " read rank row rows schema separator signal sql true usage window"));
        RESERVED.put(Engine.MARIADB, RESERVED.get(Engine.MYSQL));
        RESERVED.put(Engine.SQLSERVER, words(common + " backup browse end file full identity index key open percent plan"
                + " public rule save schema session_user statistics top tran transaction trigger user view"));
        RESERVED.put(Engine.ORACLE, words(common + " access audit comment compress date file index level lock long mode"
                + " number offline online option raw resource row rowid rownum rows session share size start successful"
                + " synonym sysdate uid user validate view"));
    }

    private static Set<String> words(String s) {
        return new HashSet<String>(Arrays.asList(s.split(" ")));
    }

    /// `@Column(type)` keywords, and the engines that have them.
    private static final String[][] TYPE_SUPPORT = {
        {"JSONB", "postgresql"}, {"SERIAL", "postgresql"}, {"BYTEA", "postgresql"}, {"UUID", "postgresql"},
        {"NVARCHAR", "sqlserver,oracle,sqlite"}, {"DATETIME2", "sqlserver,sqlite"}, {"VARBINARY", "mysql,mariadb,sqlserver,sqlite"},
        {"VARCHAR2", "oracle,sqlite"}, {"NUMBER", "oracle,sqlite"}, {"CLOB", "oracle,sqlite"},
        {"TINYINT", "mysql,mariadb,sqlserver,sqlite"}, {"MEDIUMTEXT", "mysql,mariadb,sqlite"}, {"LONGTEXT", "mysql,mariadb,sqlite"},
        {"UNSIGNED", "mysql,mariadb,sqlite"}, {"DATETIME", "mysql,mariadb,sqlserver,sqlite"}, {"BOOLEAN", "postgresql,mysql,mariadb,sqlite"},
        {"TEXT", "postgresql,mysql,mariadb,sqlite"}, {"BLOB", "mysql,mariadb,oracle,sqlite"}, {"DOUBLE", "mysql,mariadb,sqlite"},
    };

    private static void crossDbRules(Input in, List<Finding> out) {
        List<Engine> engines = in.engines;
        Schema planned = PlannedSchema.plan(in.mapping, engines.get(0));
        for (Schema.Table t : planned.tables()) {
            identifier(out, engines, "table:" + t.name, t.name);
            for (Schema.Column c : t.columns) {
                identifier(out, engines, "table:" + t.name + "." + c.name, c.name);
            }
            for (Schema.Index ix : t.indexes) {
                if (ix.name.length() > 0) {
                    identifier(out, engines, "table:" + t.name + " index " + ix.name, ix.name);
                }
            }
        }
        for (Engine engine : engines) {
            Schema s = PlannedSchema.plan(in.mapping, engine);
            for (Schema.Table t : s.tables()) {
                keySize(out, engine, t, "primary key", t.primaryKey);
                for (Schema.Index ix : t.indexes) {
                    keySize(out, engine, t, ix.name.length() == 0 ? "index on " + ix.columns : "index " + ix.name, ix.columns);
                }
            }
        }
        boolean oracle = engines.contains(Engine.ORACLE);
        for (OrmMappingSnapshot.Entity e : in.mapping.getEntities()) {
            for (OrmMappingSnapshot.Field f : e.fields) {
                String subject = "entity:" + e.binaryName + "." + f.fieldName;
                if (oracle && f.nullable && !f.id && f.relationField == null && PlannedSchema.kind(f) == com.codename1.db.sql.Dialect.TEXT
                        && f.temporal == 0 && f.converter == null) {
                    add(out, "XDB-EMPTY-STRING-NULL", subject, simple(e.binaryName) + "." + f.fieldName
                            + " reads back null after \"\" is saved on Oracle",
                            "Treat empty and null alike for this field, or make it required.", Engine.ORACLE);
                }
                if (f.explicitSqlType != null) {
                    explicitType(out, engines, subject, f.explicitSqlType);
                    if (engines.contains(Engine.MYSQL) && f.temporal == 2
                            && "TIMESTAMP".equals(firstToken(f.explicitSqlType))) {
                        add(out, "XDB-TIMESTAMP-2038", subject, "TIMESTAMP on MySQL cannot store dates after 2038-01-19",
                                "Use DATETIME(3), or drop @Column(type) and let the ORM choose.", Engine.MYSQL);
                    }
                }
                if (f.collation != null && f.collation.length() > 0 && engines.size() > 1) {
                    List<Engine> missing = collationMissing(engines, f.collation);
                    if (!missing.isEmpty()) {
                        add(out, "XDB-COLLATION", subject, "collation " + f.collation + " does not exist on "
                                + names(missing), "Collation names differ per engine; keep the default unless the"
                                + " database is fixed.", missing.toArray(new Engine[0]));
                    }
                }
            }
        }
        requiredCycles(in, out);
    }

    /// The targeted engines a collation name is not valid on, from its naming family:
    /// `utf8mb4_*`/`latin1_*` are MySQL and MariaDB, `SQL_*` and `*_CI_AS`-style names SQL
    /// Server, `BINARY`/`NOCASE`/`RTRIM` SQLite, `BINARY_CI`/`*_CI`/`*_AI` Oracle, and
    /// `C`, `POSIX` and ICU or libc locales (`en_US`, `und-x-icu`) PostgreSQL. An unknown
    /// name is valid nowhere it can be checked, so every engine is listed.
    static List<Engine> collationMissing(List<Engine> engines, String collation) {
        String c = Schema.fold(collation);
        Set<Engine> valid = new HashSet<Engine>();
        if (c.startsWith("utf8") || c.startsWith("latin1_") || c.startsWith("ascii_") || c.startsWith("binary")
                && !"binary".equals(c) && !c.startsWith("binary_")) {
            valid.add(Engine.MYSQL);
            valid.add(Engine.MARIADB);
        }
        if (c.startsWith("sql_") || c.matches("[a-z0-9]+(_[a-z0-9]+)*_(ci|cs)_(as|ai)(_.*)?")) {
            valid.add(Engine.SQLSERVER);
        }
        if ("binary".equals(c) || "nocase".equals(c) || "rtrim".equals(c)) {
            valid.add(Engine.SQLITE);
        }
        if (c.startsWith("binary_") || c.endsWith("_ci") && !c.startsWith("utf8") && !c.startsWith("latin1")
                || c.endsWith("_ai") && !c.contains("_ci_") && !c.contains("_cs_")) {
            valid.add(Engine.ORACLE);
        }
        if ("c".equals(c) || "posix".equals(c) || "ucs_basic".equals(c) || c.contains("-x-icu")
                || c.matches("[a-z]{2}_[a-z]{2}(\\.utf-?8)?")) {
            valid.add(Engine.POSTGRESQL);
        }
        List<Engine> out = new ArrayList<Engine>();
        for (Engine e : engines) {
            if (!valid.contains(e)) {
                out.add(e);
            }
        }
        return out;
    }

    private static String names(List<Engine> engines) {
        StringBuilder b = new StringBuilder();
        for (Engine e : engines) {
            b.append(b.length() == 0 ? "" : ", ").append(e.key);
        }
        return b.toString();
    }

    private static String firstToken(String type) {
        Matcher m = Pattern.compile("[A-Za-z0-9_]+").matcher(type);
        return m.find() ? m.group().toUpperCase(Locale.ROOT) : "";
    }

    private static void explicitType(List<Finding> out, List<Engine> engines, String subject, String type) {
        Matcher m = Pattern.compile("[A-Za-z0-9_]+").matcher(type.toUpperCase(Locale.ROOT));
        while (m.find()) {
            for (String[] row : TYPE_SUPPORT) {
                if (!row[0].equals(m.group())) {
                    continue;
                }
                List<String> supported = Arrays.asList(row[1].split(","));
                List<Engine> missing = new ArrayList<Engine>();
                for (Engine e : engines) {
                    if (!supported.contains(e.key)) {
                        missing.add(e);
                    }
                }
                if (!missing.isEmpty()) {
                    add(out, "XDB-EXPLICIT-TYPE", subject, row[0] + " is not a type on " + keys(missing),
                            "Drop @Column(type) and let the ORM pick per engine, or write a type every target has.",
                            missing.toArray(new Engine[0]));
                }
            }
        }
    }

    private static String keys(List<Engine> engines) {
        StringBuilder b = new StringBuilder();
        for (Engine e : engines) {
            b.append(b.length() == 0 ? "" : ", ").append(e.key);
        }
        return b.toString();
    }

    private static void identifier(List<Finding> out, List<Engine> engines, String subject, String name) {
        int bytes = name.getBytes(StandardCharsets.UTF_8).length;
        List<Engine> tooLong = new ArrayList<Engine>();
        List<Engine> reserved = new ArrayList<Engine>();
        for (Engine e : engines) {
            if (e.identifierLimit > 0 && bytes > e.identifierLimit) {
                tooLong.add(e);
            }
            if (RESERVED.get(e).contains(Schema.fold(name))) {
                reserved.add(e);
            }
        }
        if (!tooLong.isEmpty()) {
            add(out, "XDB-IDENTIFIER-LENGTH", subject, name + " is " + bytes + " bytes, over the limit on " + keys(tooLong),
                    "Shorten it with @Entity(table) / @Column(name).", tooLong.toArray(new Engine[0]));
        }
        if (!reserved.isEmpty()) {
            add(out, "XDB-RESERVED-WORD", subject, name + " is reserved on " + keys(reserved),
                    "The ORM quotes it; quote it in migrations and native queries too, or rename it.",
                    reserved.toArray(new Engine[0]));
        }
    }

    /// Bytes per character the engine's ORM text type stores in an index.
    private static int bytesPerChar(Engine e) {
        return e == Engine.MYSQL || e == Engine.MARIADB || e == Engine.ORACLE ? 4 : e == Engine.SQLSERVER ? 2 : 1;
    }

    private static void keySize(List<Finding> out, Engine engine, Schema.Table t, String what, List<String> columns) {
        if (engine.indexKeyBytes == 0) {
            return;
        }
        int bytes = 0;
        for (String name : columns) {
            Schema.Column c = t.column(name);
            if (c == null) {
                continue;
            }
            String type = c.type.toUpperCase(Locale.ROOT);
            if (type.contains("TEXT") || type.contains("(MAX)") || type.contains("CLOB") || type.equals("BLOB")) {
                // MySQL and MariaDB index a TEXT only with a prefix length, which the ORM
                // never writes (error 1170); SQL Server never indexes a (MAX) column.
                if (engine == Engine.MYSQL || engine == Engine.MARIADB || engine == Engine.SQLSERVER) {
                    add(out, "XDB-INDEX-KEY-SIZE", "table:" + t.name, t.name + " " + what + " includes " + name
                            + ", a " + c.type + " column " + engine.key + " cannot index",
                            "Give the field a length with @Column(length) so it maps to VARCHAR.", engine);
                    return;
                }
                bytes += 8;
            } else if (type.contains("CHAR")) {
                int size = c.size > 0 ? c.size : 255;
                bytes += size * bytesPerChar(engine);
            } else {
                bytes += 8;
            }
        }
        // SQL Server's 900 bytes binds the clustered key, which the primary key is by
        // default; a nonclustered index or unique constraint may take 1700 (2016 and later).
        int limit = engine == Engine.SQLSERVER && !"primary key".equals(what) ? 1700 : engine.indexKeyBytes;
        if (bytes > limit) {
            add(out, "XDB-INDEX-KEY-SIZE", "table:" + t.name, t.name + " " + what + " needs up to " + bytes
                    + " bytes; " + engine.key + " allows " + limit,
                    "Index fewer or shorter text columns (@Column(length)).", engine);
        }
    }

    /// Required to-one relations that lead back to where they started. On an
    /// engine that checks foreign keys per statement neither row can go first.
    private static void requiredCycles(Input in, List<Finding> out) {
        List<Engine> strict = new ArrayList<Engine>();
        for (Engine e : in.engines) {
            if (e.immediateForeignKeys) {
                strict.add(e);
            }
        }
        if (strict.isEmpty()) {
            return;
        }
        Map<String, List<String[]>> edges = new HashMap<String, List<String[]>>();
        for (OrmMappingSnapshot.Entity e : in.mapping.getEntities()) {
            List<String[]> list = new ArrayList<String[]>();
            for (OrmMappingSnapshot.Relation r : e.relations) {
                if (!r.many && r.mappedBy.length() == 0 && !r.nullable && r.target != null) {
                    list.add(new String[]{r.target, r.field});
                }
            }
            edges.put(e.binaryName, list);
        }
        Set<String> reported = new HashSet<String>();
        for (OrmMappingSnapshot.Entity e : in.mapping.getEntities()) {
            List<String> path = new ArrayList<String>();
            cycle(e.binaryName, e.binaryName, edges, path, new HashSet<String>(), out, strict, reported);
        }
    }

    private static void cycle(String start, String at, Map<String, List<String[]>> edges, List<String> path,
            Set<String> visiting, List<Finding> out, List<Engine> strict, Set<String> reported) {
        List<String[]> next = edges.get(at);
        if (next == null || !visiting.add(at)) {
            return;
        }
        for (String[] edge : next) {
            path.add(simple(at) + "." + edge[1]);
            if (edge[0].equals(start)) {
                List<String> key = new ArrayList<String>(path);
                Collections.sort(key);
                if (reported.add(key.toString())) {
                    add(out, "XDB-REQUIRED-CYCLE", "entity:" + start, "required relations form a cycle: "
                            + String.join(" -> ", path) + " -> " + simple(start),
                            "Make one relation in the cycle nullable, set it after both rows exist.",
                            strict.toArray(new Engine[0]));
                }
            } else {
                cycle(start, edge[0], edges, path, visiting, out, strict, reported);
            }
            path.remove(path.size() - 1);
        }
        visiting.remove(at);
    }

    // ---------------------------------------------------------------- MAP

    /// Type families, so `INT` and `INTEGER`, `TEXT` and `VARCHAR(255)`, compare equal.
    static String family(String type) {
        String t = type.toUpperCase(Locale.ROOT);
        if (t.contains("CHAR") || t.contains("TEXT") || t.contains("CLOB") || t.contains("STRING")) {
            return "text";
        }
        if (t.contains("BOOL") || t.equals("BIT") || t.equals("BIT(1)")) {
            return "boolean";
        }
        if (t.contains("DATE") || t.contains("TIME")) {
            return "time";
        }
        if (t.contains("INT") || t.contains("SERIAL") || t.startsWith("NUMBER") && !t.contains(",")) {
            return "integer";
        }
        if (t.contains("REAL") || t.contains("FLOA") || t.contains("DOUB") || t.contains("NUMERIC") || t.contains("DECIMAL")
                || t.startsWith("NUMBER")) {
            return "real";
        }
        if (t.contains("BLOB") || t.contains("BINARY") || t.contains("BYTEA") || t.equals("RAW")) {
            return "binary";
        }
        return t;
    }

    /// Whether a column of family `actual` can hold what a column of family `planned` holds.
    private static boolean compatible(String planned, String actual, Engine engine) {
        if (planned.equals(actual) || planned.length() == 0 || actual.length() == 0) {
            return true;
        }
        // SQLite is typed by value; integers hold booleans and timestamps everywhere the ORM writes them.
        if (engine == Engine.SQLITE) {
            return !"binary".equals(planned) || "binary".equals(actual);
        }
        return "integer".equals(actual) && ("boolean".equals(planned) || "time".equals(planned))
                || "boolean".equals(planned) && "integer".equals(actual)
                || "integer".equals(planned) && "real".equals(actual) && engine == Engine.ORACLE
                || "boolean".equals(planned) && "real".equals(actual) && engine == Engine.ORACLE;
    }

    private static void compare(OrmMappingSnapshot mapping, Schema planned, Schema actual, Engine engine, List<Finding> out) {
        Set<String> mappedTables = new HashSet<String>();
        for (Schema.Table p : planned.tables()) {
            mappedTables.add(Schema.fold(p.name));
            Schema.Table a = actual.table(p.name);
            String where = "table:" + p.name;
            if (a == null) {
                add(out, "MAP-TABLE-MISSING", where, p.name + " does not exist in the " + actual.source,
                        "Add a migration that creates it, or call createTables() on a development database.", engine);
                continue;
            }
            Set<String> mappedColumns = new HashSet<String>();
            for (Schema.Column pc : p.columns) {
                mappedColumns.add(Schema.fold(pc.name));
                Schema.Column ac = a.column(pc.name);
                String col = where + "." + pc.name;
                if (ac == null) {
                    add(out, "MAP-COLUMN-MISSING", col, p.name + "." + pc.name + " does not exist in the " + actual.source,
                            "Add a migration: ALTER TABLE " + p.name + " ADD " + pc.name + " " + pc.type + ".", engine);
                    continue;
                }
                if (!compatible(family(pc.type), family(ac.type), engine)) {
                    add(out, "MAP-COLUMN-TYPE", col, p.name + "." + pc.name + " is " + ac.type + "; the mapping stores "
                            + pc.type, "Change the column type in a migration, or the field's type.", engine);
                }
                if (pc.nullable && !ac.nullable && !p.primaryKey.contains(pc.name) && !ac.hasDefault) {
                    add(out, "MAP-NULLABLE-FIELD", col, p.name + "." + pc.name
                            + " is NOT NULL, and the field can hold null", "Mark the field @Required or allow NULL in the column.",
                            engine);
                } else if (!pc.nullable && ac.nullable && !pc.autoIncrement && !pc.primitive) {
                    add(out, "MAP-NULLABLE-COLUMN", col, p.name + "." + pc.name + " accepts NULL, which the field cannot hold",
                            "Add NOT NULL to the column, or make the field nullable.", engine);
                }
                if (pc.size > 0 && ac.size > 0 && ac.size < pc.size) {
                    add(out, "MAP-LENGTH", col, p.name + "." + pc.name + " holds " + ac.size + " characters; the mapping allows "
                            + pc.size, "Widen the column or set @Column(length = " + ac.size + ").", engine);
                }
            }
            if (!p.primaryKey.isEmpty() && !foldAll(p.primaryKey).equals(foldAll(a.primaryKey))) {
                add(out, "MAP-PRIMARY-KEY", where, p.name + " has primary key " + a.primaryKey + "; the entity's identifier is "
                        + p.primaryKey, "Make the table's primary key the identifier's columns.", engine);
            }
            for (Schema.ForeignKey fk : p.foreignKeys) {
                if (!hasForeignKey(a, fk)) {
                    add(out, "MAP-FOREIGN-KEY-MISSING", where + "." + String.join(",", fk.columns), p.name + "." + fk.columns
                            + " references " + fk.targetTable + " without a constraint",
                            "Add FOREIGN KEY (" + String.join(", ", fk.columns) + ") REFERENCES " + fk.targetTable + ".", engine);
                }
                if (!fk.columns.isEmpty() && !a.leadingIndexOn(fk.columns.get(0))) {
                    add(out, "PERF-FOREIGN-KEY-UNINDEXED", where + "." + fk.columns.get(0), p.name + "." + fk.columns.get(0)
                            + " has no index", "CREATE INDEX ON " + p.name + " (" + String.join(", ", fk.columns) + ").", engine);
                }
            }
            for (Schema.Column ac : a.columns) {
                if (mappedColumns.contains(Schema.fold(ac.name))) {
                    continue;
                }
                if (!ac.nullable && !ac.hasDefault && !ac.autoIncrement) {
                    add(out, "MAP-UNMAPPED-REQUIRED-COLUMN", where + "." + ac.name, p.name + "." + ac.name
                            + " is NOT NULL with no default and no field maps it", "Map it, give it a default, or allow NULL.",
                            engine);
                } else {
                    add(out, "MAP-UNMAPPED-COLUMN", where + "." + ac.name, p.name + "." + ac.name + " is not mapped", null,
                            engine);
                }
            }
        }
        for (Schema.Table a : actual.tables()) {
            String f = Schema.fold(a.name);
            if (!mappedTables.contains(f) && !"cn1_orm_sequences".equals(f) && !"flyway_schema_history".equals(f)) {
                add(out, "MAP-UNMAPPED-TABLE", "table:" + a.name, a.name + " is not mapped by any entity", null, engine);
            }
        }
    }

    private static List<String> foldAll(List<String> names) {
        List<String> out = new ArrayList<String>();
        for (String n : names) {
            out.add(Schema.fold(n));
        }
        return out;
    }

    private static boolean hasForeignKey(Schema.Table t, Schema.ForeignKey wanted) {
        for (Schema.ForeignKey fk : t.foreignKeys) {
            if (foldAll(fk.columns).equals(foldAll(wanted.columns))
                    && Schema.fold(fk.targetTable).equals(Schema.fold(wanted.targetTable))) {
                return true;
            }
        }
        return false;
    }
}
