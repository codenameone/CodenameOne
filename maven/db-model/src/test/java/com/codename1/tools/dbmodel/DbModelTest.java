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

import com.codename1.maven.annotations.JavaSourceCompiler;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/// Each rule is shown firing on a mapping that has the problem, and the whole
/// analysis is shown to be deterministic.
class DbModelTest {
    @TempDir
    Path tmp;

    private static final String IMPORTS = "import com.codename1.annotations.*; import com.codename1.annotations.db.*; ";

    private File compile(Map<String, String> sources) throws Exception {
        File classes = Files.createTempDirectory(tmp, "classes").toFile();
        File core = new File(com.codename1.annotations.Entity.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        JavaSourceCompiler.compile(sources, classes, Collections.singletonList(core));
        return classes;
    }

    private DbModel analyze(File classes, String dialects, String url) throws Exception {
        DbModelCLI.Options o = new DbModelCLI.Options();
        o.classes = classes;
        o.classpath.add(classes.getPath());
        o.flavour = "client";
        o.dialects = dialects;
        o.url = url;
        return DbModelCLI.analyze(o);
    }

    private static List<String> rules(DbModel model) {
        List<String> out = new ArrayList<String>();
        for (Finding f : model.getFindings()) {
            out.add(f.rule + " " + f.subject);
        }
        return out;
    }

    private static void assertRule(DbModel model, String rule, String subjectPart) {
        for (Finding f : model.getFindings()) {
            if (f.rule.equals(rule) && f.subject.contains(subjectPart)) {
                return;
            }
        }
        fail(rule + " on " + subjectPart + " not found in " + rules(model));
    }

    private static void assertNoRule(DbModel model, String rule) {
        for (Finding f : model.getFindings()) {
            assertFalse(f.rule.equals(rule), "unexpected " + f.rule + " " + f.subject + ": " + f.message);
        }
    }

    private Map<String, String> shop() {
        Map<String, String> s = new LinkedHashMap<String, String>();
        s.put("shop.Customer", "package shop; " + IMPORTS + "@Entity public class Customer { @Id public long id; public String name; "
                + "@OneToMany(mappedBy=\"customer\", fetch=FetchType.EAGER) public java.util.List<Order> orders; }");
        s.put("shop.Order", "package shop; " + IMPORTS + "@Entity(table=\"orders\") public class Order { @Id public long id; "
                + "@ManyToOne public Customer customer; public double total; public String note; public byte[] receipt; public int user; }");
        s.put("shop.Orders", "package shop; import com.codename1.orm.repository.*; import java.util.List; "
                + "@Repository(entity=Order.class,key=Long.class) public interface Orders extends CrudRepository<Order,Long> { "
                + "List<Order> findByNote(String note); }");
        return s;
    }

    @Test
    void mappingRulesFire() throws Exception {
        DbModel model = analyze(compile(shop()), null, null);
        assertRule(model, "ORM-EAGER-COLLECTION", "shop.Customer.orders");
        assertRule(model, "ORM-UNORDERED-LIST", "shop.Customer.orders");
        assertRule(model, "PERF-BLOB-IN-ENTITY", "shop.Order.receipt");
        assertRule(model, "PERF-QUERY-UNINDEXED", "shop.Orders.findByNote");
        assertRule(model, "XDB-EMPTY-STRING-NULL", "shop.Order.note");
        assertRule(model, "XDB-RESERVED-WORD", "table:orders.user");
        assertNoRule(model, "ORM-BUILD");
    }

    @Test
    void ordinaryNamesAreNotReserved() throws Exception {
        Map<String, String> s = new LinkedHashMap<String, String>();
        s.put("shop.Ticket", "package shop; " + IMPORTS + "@Entity public class Ticket { @Id public long id; "
                + "public String status; public String name; public String type; public String value; }");
        DbModel model = analyze(compile(s), "mysql,postgresql", null);
        for (Finding f : model.getFindings()) {
            assertFalse(f.rule.equals("XDB-RESERVED-WORD"), "not reserved on mysql or postgresql: " + f.subject);
        }
    }

    @Test
    void redTeamTwoBypassesAreRefused() {
        assertFalse(SchemaReader.isReadOnly("SELECT [a'];COMMIT;DELETE FROM t;COMMIT--']"));
        assertFalse(SchemaReader.isReadOnly("SELECT 1 WAITFOR DELAY '00:01'"));
        assertTrue(SchemaReader.isReadOnly("SELECT * FROM `order`"));
    }

    @Test
    void passwordsInUrlsAreRefused() {
        assertTrue(DbModelCLI.hasPassword("jdbc:postgresql://h/db?user=a&password=x"));
        assertTrue(DbModelCLI.hasPassword("jdbc:sqlserver://h;databaseName=d;Password=x"));
        assertTrue(DbModelCLI.hasPassword("jdbc:mysql://a:x@h/db"));
        assertTrue(DbModelCLI.hasPassword("jdbc:oracle:thin:a/x@h:1521/svc"));
        assertFalse(DbModelCLI.hasPassword("jdbc:postgresql://h:5432/db?user=a"));
        assertFalse(DbModelCLI.hasPassword("jdbc:oracle:thin:@h:1521/svc"));
        assertFalse(DbModelCLI.hasPassword("jdbc:sqlite:/tmp/x.db"));
    }

    @Test
    void unboundedTextIndexIsAnError() throws Exception {
        Map<String, String> s = new LinkedHashMap<String, String>();
        // @Column(unique) keeps the plain LONGTEXT on MySQL (SessionImpl.keyColumn), which
        // MySQL cannot index; an @Index field or a to-one key gets VARCHAR(255) and passes.
        s.put("shop.Tag", "package shop; " + IMPORTS + "@Entity(indexes=@Index(fields=\"slug\")) "
                + "public class Tag { @Id public long id; @Column(unique=true) public String label; public String slug; }");
        DbModel model = analyze(compile(s), "mysql", null);
        boolean label = false;
        for (Finding f : model.getFindings()) {
            label |= f.rule.equals("XDB-INDEX-KEY-SIZE") && f.message.contains("label");
        }
        assertTrue(label, "unique LONGTEXT label: " + rules(model));
        for (Finding f : model.getFindings()) {
            assertFalse(f.rule.equals("XDB-INDEX-KEY-SIZE") && f.message.contains("slug"), f.message);
        }
    }

    @Test
    void migrationIndexesServeQueries() {
        MigrationIndexes ix = new MigrationIndexes();
        ix.read("CREATE TABLE `api_key` (\n  `id` varchar(36) NOT NULL,\n  `user_id` varchar(36) NOT NULL,\n"
                + "  `email` varchar(90) NOT NULL UNIQUE,\n  `owner` bigint, -- KEY (owner) in a comment\n"
                + "  PRIMARY KEY (`id`),\n  UNIQUE KEY `uk_hash` (`key_hash`),\n  KEY `idx_user` (`user_id`, `created`),\n"
                + "  CONSTRAINT fk_owner FOREIGN KEY (owner) REFERENCES users (id)\n) ENGINE=InnoDB;\n"
                + "CREATE UNIQUE INDEX IF NOT EXISTS ix_sku ON \"public\".\"product\" (\"sku\");\n"
                + "ALTER TABLE orders ADD INDEX ix_placed (placed_at);\n"
                + "ALTER TABLE orders ADD CONSTRAINT uq_ref UNIQUE (reference);\n"
                + "/* CREATE INDEX ix_gone ON orders (note); */");
        assertTrue(ix.leads("API_KEY", "user_id"));
        assertTrue(ix.leads("api_key", "key_hash"));
        assertTrue(ix.leads("api_key", "id"));
        assertTrue(ix.leads("api_key", "email"), "a column's own UNIQUE");
        assertTrue(ix.leads("product", "SKU"));
        assertTrue(ix.leads("orders", "placed_at"));
        assertTrue(ix.leads("orders", "reference"));
        assertFalse(ix.leads("api_key", "created"), "second column of an index");
        assertFalse(ix.leads("api_key", "owner"), "a foreign key is not an index on every engine");
        assertFalse(ix.leads("orders", "note"), "commented out");
    }

    @Test
    void aParenthesisInATextClosesNothing() {
        MigrationIndexes ix = new MigrationIndexes();
        ix.read("CREATE TABLE face (id int, smile varchar(9) DEFAULT ':)', url varchar(90) DEFAULT 'a--b',\n"
                + "  KEY ix_smile (smile), KEY ix_url (url));");
        assertTrue(ix.leads("face", "smile"));
        assertTrue(ix.leads("face", "url"));
    }

    @Test
    void anEscapedApostropheAndOneInANameHideNoIndex() {
        MigrationIndexes ix = new MigrationIndexes();
        ix.read("CREATE TABLE a (n int, k int, m varchar(9) DEFAULT 'it\\'s', KEY ix_n (n), o varchar(9) DEFAULT 'x');\n"
                + "CREATE TABLE b (n int COMMENT \"user's\", KEY ix_n (n), o varchar(9) DEFAULT 'x');");
        assertTrue(ix.leads("a", "n"));
        assertTrue(ix.leads("b", "n"));
    }

    @Test
    void engineScopedRulesFollowTheTargets() throws Exception {
        DbModel model = analyze(compile(shop()), "sqlite,postgresql", null);
        assertNoRule(model, "XDB-EMPTY-STRING-NULL");
    }

    @Test
    void buildErrorsAreFindings() throws Exception {
        Map<String, String> s = new LinkedHashMap<String, String>();
        s.put("bad.NoId", "package bad; " + IMPORTS + "@Entity public class NoId { public String name; }");
        DbModel model = analyze(compile(s), null, null);
        assertRule(model, "ORM-BUILD", "build");
        assertEquals(Finding.Severity.ERROR, model.worst());
    }

    @Test
    void requiredCycleOnImmediateKeyEngines() throws Exception {
        Map<String, String> s = new LinkedHashMap<String, String>();
        s.put("cyc.A", "package cyc; " + IMPORTS + "@Entity public class A { @Id public long id; @ManyToOne(optional=false) public B b; }");
        s.put("cyc.B", "package cyc; " + IMPORTS + "@Entity public class B { @Id public long id; @ManyToOne(optional=false) public A a; }");
        DbModel model = analyze(compile(s), "mysql", null);
        boolean seen = false;
        for (Finding f : model.getFindings()) {
            seen |= f.rule.equals("XDB-REQUIRED-CYCLE") || f.rule.equals("ORM-BUILD") && f.message.toLowerCase().contains("cycle");
        }
        assertTrue(seen, "a required cycle is reported: " + rules(model));
    }

    @Test
    void identifierTooLongForPostgres() throws Exception {
        Map<String, String> s = new LinkedHashMap<String, String>();
        String longName = "a_table_name_that_is_far_too_long_for_postgresql_to_accept_as_is_x";
        s.put("lng.L", "package lng; " + IMPORTS + "@Entity(table=\"" + longName + "\") public class L { @Id public long id; }");
        DbModel model = analyze(compile(s), "postgresql", null);
        boolean seen = false;
        for (Finding f : model.getFindings()) {
            seen |= f.rule.equals("XDB-IDENTIFIER-LENGTH") || f.rule.equals("ORM-BUILD");
        }
        assertTrue(seen, rules(model).toString());
    }

    @Test
    void comparesWithALiveDatabase() throws Exception {
        File db = tmp.resolve("shop.db").toFile();
        try (Connection c = DriverManager.getConnection("jdbc:sqlite:" + db); Statement st = c.createStatement()) {
            st.execute("CREATE TABLE customer (id INTEGER PRIMARY KEY, name TEXT, legacy_code TEXT NOT NULL)");
            st.execute("CREATE TABLE orders (id INTEGER PRIMARY KEY, customer INTEGER, total REAL NOT NULL)");
            st.execute("CREATE TABLE audit (id INTEGER PRIMARY KEY)");
        }
        DbModel model = analyze(compile(shop()), null, "jdbc:sqlite:" + db);
        assertRule(model, "MAP-COLUMN-MISSING", "table:orders.note");
        assertRule(model, "MAP-UNMAPPED-REQUIRED-COLUMN", ".legacy_code");
        assertNoRule(model, "MAP-NULLABLE-FIELD");
        assertRule(model, "MAP-UNMAPPED-TABLE", "table:audit");
        assertRule(model, "MAP-FOREIGN-KEY-MISSING", "table:orders");
        assertRule(model, "PERF-FOREIGN-KEY-UNINDEXED", "table:orders");
    }

    @Test
    void sameInputSameBytes() throws Exception {
        File classes = compile(shop());
        String a = analyze(classes, null, null).toJson();
        String b = analyze(classes, null, null).toJson();
        assertEquals(a, b);
        assertTrue(a.startsWith("{\"summary\":"));
    }

    /// The planner mirrors SessionImpl.createTables(); this holds the two
    /// together. The build's processor generates the models, the ORM creates
    /// the tables on SQLite, and the analyzer must find nothing to map.
    @Test
    void plannedSchemaMatchesWhatTheOrmCreates() throws Exception {
        Map<String, String> s = shop();
        s.put("shop.Tag", "package shop; " + IMPORTS + "@Entity public class Tag { @Id public long id; "
                + "@Column(type=\"VARCHAR(40)\", unique=true) public String label; @Version public int version; "
                + "@ManyToMany public java.util.List<Customer> customers; }");
        File classes = compile(s);
        Map<String, com.codename1.maven.annotations.AnnotatedClass> index =
                com.codename1.maven.annotations.ClassScanner.scan(classes);
        com.codename1.maven.annotations.ProcessorContext ctx = new com.codename1.maven.annotations.ProcessorContext(
                classes, Files.createTempDirectory(tmp, "gen").toFile(), index,
                new ProjectReader.QuietLog(), null, null, null,
                Collections.<String>emptyList(), "UTF-8", Collections.<String>emptyList());
        com.codename1.maven.processors.OrmAnnotationProcessor proc = new com.codename1.maven.processors.OrmAnnotationProcessor();
        proc.start(ctx);
        for (com.codename1.maven.annotations.AnnotatedClass c : index.values()) {
            if (!c.getAllAnnotationDescriptors().isEmpty()) {
                proc.processClass(c, ctx);
            }
        }
        proc.finish(ctx);
        assertFalse(ctx.hasErrors(), String.valueOf(ctx.getErrors()));
        File db = new File(Files.createTempDirectory(tmp, "db").toFile(), "shop.db");
        try (java.net.URLClassLoader loader = new java.net.URLClassLoader(new java.net.URL[]{classes.toURI().toURL()},
                getClass().getClassLoader())) {
            loader.loadClass("cn1app.DaoBootstrap").getDeclaredConstructor().newInstance();
            com.codename1.orm.EntityManager em = com.codename1.orm.EntityManager.open(
                    new com.codename1.impl.javase.SEDatabase(java.sql.DriverManager.getConnection("jdbc:sqlite:" + db)));
            com.codename1.orm.session.Session session = em.openSession();
            try {
                session.createTables();
            } finally {
                session.close();
                em.close();
            }
        }
        DbModel model = analyze(classes, "sqlite", "jdbc:sqlite:" + db);
        for (Finding f : model.getFindings()) {
            assertFalse(f.rule.startsWith("MAP-"), f.rule + " " + f.subject + ": " + f.message);
        }
    }

    @Test
    void sessionAnswersTheServeProtocol() throws Exception {
        File classes = compile(shop());
        DbModelSession session = DbModelSession.open("--classes", classes.getPath(), "--flavour", "client");
        assertTrue(session.ask("summary").contains("\"entities\""));
        assertTrue(session.ask("findings MAP - -").startsWith("["));
        assertTrue(session.ask("nonsense").contains("error"));
        assertFalse(session.hasDatabase());
    }

    @Test
    void everyEmittedRuleIsInTheCatalog() throws Exception {
        for (Finding f : analyze(compile(shop()), null, null).getFindings()) {
            assertNotNull(Rules.severity(f.rule));
        }
    }

    @Test
    void cliFailsOnErrors() throws Exception {
        Map<String, String> s = new LinkedHashMap<String, String>();
        s.put("bad.NoId", "package bad; " + IMPORTS + "@Entity public class NoId { public String name; }");
        File classes = compile(s);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        int status = DbModelCLI.run(new String[]{"findings", "--classes", classes.getPath(), "--flavour", "client"},
                new PrintStream(out, true, "UTF-8"), System.err);
        assertEquals(1, status);
        assertTrue(new String(out.toByteArray(), StandardCharsets.UTF_8).contains("ORM-BUILD"));
        assertEquals(2, DbModelCLI.run(new String[]{"analyze", "--bogus", "x"}, System.out, new PrintStream(new ByteArrayOutputStream())));
    }

    @Test
    void readOnlyGuard() {
        assertFalse(SchemaReader.isReadOnly("EXPLAIN ANALYZE DELETE FROM orders"));
        assertFalse(SchemaReader.isReadOnly("with gone as (delete from orders returning *) select * from gone"));
        assertFalse(SchemaReader.isReadOnly("select * into copy_of from orders"));
        assertTrue(SchemaReader.isReadOnly("select 'delete' as word from orders where note = 'update'"));
        assertTrue(SchemaReader.isReadOnly("select * from t"));
        assertTrue(SchemaReader.isReadOnly("  WITH x AS (select 1) select * from x;"));
        assertFalse(SchemaReader.isReadOnly("delete from t"));
        assertFalse(SchemaReader.isReadOnly("select 1; drop table t"));
        assertFalse(SchemaReader.isReadOnly("pragma foreign_keys = off"));
        // The red team's bypasses: a quote inside a comment, a backslash escape, a
        // function-style or writing PRAGMA, locking reads, MySQL file writes.
        assertFalse(SchemaReader.isReadOnly("SELECT 1 #'\nINTO OUTFILE '/tmp/x'"));
        assertFalse(SchemaReader.isReadOnly("SELECT 'a\\'' INTO OUTFILE '/tmp/x'"));
        assertFalse(SchemaReader.isReadOnly("EXPLAIN --'\nANALYZE DELETE FROM t --'"));
        assertFalse(SchemaReader.isReadOnly("select 'a\\' ; delete from t; --'"));
        assertFalse(SchemaReader.isReadOnly("select $q$ x $q$; delete from t"));
        assertFalse(SchemaReader.isReadOnly("PRAGMA user_version(5)"));
        assertFalse(SchemaReader.isReadOnly("PRAGMA incremental_vacuum"));
        assertFalse(SchemaReader.isReadOnly("PRAGMA optimize"));
        assertFalse(SchemaReader.isReadOnly("select * from t for update"));
        assertFalse(SchemaReader.isReadOnly("select * from t /* unterminated"));
        assertTrue(SchemaReader.isReadOnly("PRAGMA table_info"));
        assertTrue(SchemaReader.isReadOnly("select 1 -- a comment with 'a quote\n"));
        assertTrue(SchemaReader.isReadOnly("select 'it''s' /* delete */ from t"));
        assertTrue(SchemaReader.isReadOnly("select ';' from t"));
    }

    @Test
    void consoleConnectionIsReadOnly() throws Exception {
        java.io.File db = java.io.File.createTempFile("readonly", ".db");
        try (java.sql.Connection c = java.sql.DriverManager.getConnection("jdbc:sqlite:" + db);
             java.sql.Statement s = c.createStatement()) {
            s.execute("CREATE TABLE t (id INTEGER)");
        }
        DbModelCLI.Options o = DbModelCLI.parse(new String[]{"--url", "jdbc:sqlite:" + db});
        try (java.sql.Connection c = DbModelCLI.connect(o); java.sql.Statement s = c.createStatement()) {
            assertThrows(java.sql.SQLException.class, () -> s.execute("INSERT INTO t VALUES (1)"));
        }
    }
}
