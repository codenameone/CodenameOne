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

import com.codename1.maven.annotations.AnnotatedClass;
import com.codename1.maven.annotations.ClassScanner;
import com.codename1.maven.annotations.JavaSourceCompiler;
import com.codename1.maven.annotations.ProcessingException;
import com.codename1.maven.annotations.ProcessorContext;

import com.codename1.build.SystemStreamLog;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.Opcodes;

import java.io.File;
import java.net.URL;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.fail;

/// Verifies the `@Entity` processor produces a structurally sound dao for a
/// simple POJO entity, and that the negative cases (missing @Id, relationship
/// fields) surface validation errors instead of silently emitting bad SQL.
public class OrmAnnotationProcessorTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    @Test
    public void lockableSelectReadsKeywordsNotFieldNames() {
        assertTrue(RepositoryGenerator.lockableSelect("select e from Item e where e.count > 0 and e.max < :m and e.group = 'MAX(1)'"));
        assertFalse(RepositoryGenerator.lockableSelect("select distinct e from Item e"));
        assertFalse(RepositoryGenerator.lockableSelect("select e.name, count(e) from Item e group by e.name"));
        assertFalse(RepositoryGenerator.lockableSelect("select max (e.score) from Item e"));
    }

    @Test
    public void generatedRepositoryExecutesCrudDerivedPagingLocksAndDeclaredQueries() throws Exception {
        generatedRepository(false);
        generatedRepository(true);
    }
    /// The analysis pass reports the mapping the build would use and writes
    /// nothing: no dao, no bootstrap, no repository.
    @Test
    public void analyzeReportsTheMappingAndWritesNothing() throws Exception {
        File classes=tmp.newFolder();
        Map<String,String> sources=new java.util.LinkedHashMap<String,String>();
        sources.put("shop.Customer","package shop; import com.codename1.annotations.*; import com.codename1.annotations.db.*; @Entity public class Customer { @Id public long id; public String name; @OneToMany(mappedBy=\"customer\") public java.util.List<Order> orders; }");
        sources.put("shop.Order","package shop; import com.codename1.annotations.*; import com.codename1.annotations.db.*; @Entity(table=\"orders\") public class Order { @Id public long id; @ManyToOne public Customer customer; public double total; }");
        sources.put("shop.Orders","package shop; import com.codename1.orm.repository.*; import java.util.List; @Repository(entity=Order.class,key=Long.class) public interface Orders extends CrudRepository<Order,Long> { List<Order> findByNosuch(String value); }");
        JavaSourceCompiler.compile(sources,classes,Arrays.asList(testClassesDir()));
        Map<String, AnnotatedClass> index = ClassScanner.scan(classes);
        ProcessorContext ctx = new ProcessorContext(classes, tmp.newFolder(), index, new SystemStreamLog(),
                null, null, null, Collections.<String>emptyList(), "UTF-8", Collections.<String>emptyList());
        OrmMappingSnapshot snapshot = new OrmAnnotationProcessor().analyze(ctx, false);
        assertEquals(2, snapshot.getEntities().size());
        OrmMappingSnapshot.Entity customer = snapshot.getEntities().get(0);
        OrmMappingSnapshot.Entity order = snapshot.getEntities().get(1);
        assertEquals("shop.Customer", customer.binaryName);
        assertEquals("orders", order.tableName);
        boolean fk=false;
        for (OrmMappingSnapshot.Field f : order.fields) fk |= "customer".equals(f.relationField);
        assertTrue("the to-one relation stores a column: " + order.fields.size(), fk);
        assertEquals("customer", customer.relations.get(0).mappedBy);
        assertTrue("the repository query error is reported: " + ctx.getErrors(), ctx.getErrors().toString().contains("nosuch"));
        assertFalse(new File(classes, "cn1app/DaoBootstrap.class").exists());
        assertFalse(new File(classes, "shop/OrderCn1Dao.class").exists());
    }

    private void generatedRepository(boolean backend) throws Exception {
        File classes=tmp.newFolder();
        Map<String,String> sources=new java.util.LinkedHashMap<String,String>();
        sources.put("repositories.Note","package repositories; import com.codename1.annotations.*; @Entity(table=\"repository_note\") public class Note { @Id public long id; public String name; public long score; public boolean active; public Boolean archived; }");
        sources.put("repositories.Notes","package repositories; import com.codename1.orm.repository.*; import java.util.List; @Repository(entity=Note.class,key=Long.class) public interface Notes extends CrudRepository<Note,Long> { "
            + "List<Note> findByNameAndScoreGreaterThanOrderByScoreDescIdAsc(String name,long score,PageRequest page); "
            + "List<Note> findByActiveTrue(); List<Note> findByArchivedFalse(); List<Note> findByNameAndScoreIn(String name,java.util.List<Long> scores); List<Note> findByScoreIn(Long[] scores); List<Note> findByNameIn(java.util.Set<String> names); "
            + "List<Note> findTop1ByNameOrderByScoreDesc(String name); java.util.Optional<Note> findFirstByNameOrderByScoreAsc(String name); long countByName(String name); boolean existsByName(String name); int deleteByName(String name); "
            + "@Lock(com.codename1.orm.session.LockMode.PESSIMISTIC_WRITE) Note findById(Long id); "
            + "@Lock(com.codename1.orm.session.LockMode.PESSIMISTIC_WRITE) List<Note> findByScoreGreaterThan(long score); "
            + "@Lock(com.codename1.orm.session.LockMode.PESSIMISTIC_READ) @Query(\"select e from repositories.Note e where e.name=:name\") List<Note> lockedByName(@Param(\"name\") String name); "
            + "@Query(\"select sum(case when e.score>=:floor then 1 else 0 end) from repositories.Note e\") Long qualified(@Param(\"floor\") long floor); "
            + "@Query(\"select max(e.score) from repositories.Note e where e.name='other'\") java.util.Optional<Long> highest(); "
            + "@Query(\"select count(e) from repositories.Note e where sqrt(e.score) > 1 and e.score < current_timestamp and e.score >= current_date\") Long recentRoots(); "
            + "@Query(\"select e.name, count(e) from repositories.Note e group by e.name\") List<Object[]> countsByName(); "
            + "@Query(\"select coalesce(sum(e.score),0), count(e) from repositories.Note e where e.name=:name\") Object[] totals(@Param(\"name\") String name); "
            + "@Query(\"select e.name, e.score from repositories.Note e where e.name=:name order by e.score desc\") java.util.Optional<Object[]> best(@Param(\"name\") String name); "
            + "@Modifying @Query(\"update repositories.Note e set e.score=:score where e.name=:name\") int revise(@Param(\"name\") String name,@Param(\"score\") long score); "
            + "@Modifying(clearAutomatically=true) @Query(\"update repositories.Note e set e.score=:score where e.name=:name\") void reviseAndClear(@Param(\"name\") String name,@Param(\"score\") long score); "
            + "@Query(value=\"SELECT COUNT(*) FROM repository_note WHERE name=:name\",nativeSql=true) Long nativeCount(@Param(\"name\") String name); "
            // A default method is the interface's own and reaches the generated ones through this.
            + "default long countSame() { return countByName(\"same\"); } }");
        // Compile the caller with the interface, before generating any implementation.
        sources.put("repositories.Check","package repositories; import com.codename1.orm.repository.*; import com.codename1.orm.session.*; public class Check { public static void run(Session s) { "
            + "Notes repo=Repositories.create(Notes.class,s); s.createTables(); s.beginTransaction(); Note a=new Note(); a.name=\"same\";a.score=3;a.active=true;a.archived=false;repo.insert(a);Note b=new Note();b.name=\"same\";b.score=9;repo.insert(b);s.commitTransaction(); "
            + "if(repo.count()!=2 || !repo.existsByName(\"same\") || repo.countByName(\"same\")!=2 || repo.nativeCount(\"same\")!=2) throw new AssertionError(\"counts\"); "
            + "if(repo.findByNameAndScoreGreaterThanOrderByScoreDescIdAsc(\"same\",0,new PageRequest(1,1)).get(0)!=a || repo.findTop1ByNameOrderByScoreDesc(\"same\").get(0)!=b || repo.qualified(5)!=1) throw new AssertionError(\"queries\"); "
            + "if(repo.findFirstByNameOrderByScoreAsc(\"same\").get()!=a || repo.findFirstByNameOrderByScoreAsc(\"none\").isPresent() || repo.highest().isPresent()) throw new AssertionError(\"optional\"); "
            + "java.util.List<Object[]> byName=repo.countsByName(); Object[] totals=repo.totals(\"same\"); "
            + "if(byName.size()!=1 || !\"same\".equals(byName.get(0)[0]) || ((Number)byName.get(0)[1]).longValue()!=2 || ((Number)totals[0]).longValue()!=12 || ((Number)totals[1]).longValue()!=2 "
            + "|| ((Number)repo.best(\"same\").get()[1]).longValue()!=9 || repo.best(\"none\").isPresent()) throw new AssertionError(\"row projections\"); "
            + "if(repo.findByActiveTrue().get(0)!=a || repo.findByArchivedFalse().get(0)!=a || repo.findByNameAndScoreIn(\"same\",java.util.Arrays.asList(3L)).get(0)!=a || repo.findByScoreIn(new Long[]{9L}).get(0)!=b || repo.findByNameIn(java.util.Collections.singleton(\"same\")).size()!=2) throw new AssertionError(\"typed finders\"); "
            + "s.beginTransaction(); a.score=4; if(repo.revise(\"same\",11)!=2 || !s.contains(a) || a.score!=4) throw new AssertionError(\"bulk\"); s.rollbackTransaction(); "
            + "if(s.find(Note.class,a.id).score!=3) throw new AssertionError(\"rollback\"); "
            + "s.beginTransaction(); try { repo.findById(a.id); throw new AssertionError(\"SQLite should refuse row lock\"); } catch(UnsupportedOperationException expected) {} s.rollbackTransaction(); "
            + "s.beginTransaction(); try { repo.findByScoreGreaterThan(0); throw new AssertionError(\"derived find must lock\"); } catch(UnsupportedOperationException expected) {} s.rollbackTransaction(); "
            + "s.beginTransaction(); try { repo.lockedByName(\"same\"); throw new AssertionError(\"declared query must lock\"); } catch(UnsupportedOperationException expected) {} s.rollbackTransaction(); "
            + "try { repo.findByScoreGreaterThan(0); throw new AssertionError(\"a lock needs a transaction\"); } catch(RuntimeException expected) {} "
            + "if(repo.countSame()!=2) throw new AssertionError(\"default method\"); "
            + "java.util.List<Note> byIds=repo.findAllById(java.util.Arrays.asList(b.id,-1L,a.id)); if(byIds.size()!=2 || byIds.get(0).id!=b.id || byIds.get(1).id!=a.id) throw new AssertionError(\"findAllById\"); "
            + "s.beginTransaction(); Note d=new Note(); d.name=\"bulk\"; Note e=new Note(); e.name=\"bulk\"; repo.insert(d); repo.insert(e); repo.flush(); s.commitTransaction(); "
            + "s.beginTransaction(); d.score=7; if(repo.saveAll(java.util.Arrays.asList(d,e)).size()!=2) throw new AssertionError(\"saveAll\"); repo.delete(e); s.commitTransaction(); "
            + "if(repo.countByName(\"bulk\")!=1 || s.find(Note.class,d.id).score!=7) throw new AssertionError(\"delete\"); "
            + "s.beginTransaction(); repo.deleteAll(java.util.Collections.singletonList(d)); s.commitTransaction(); if(repo.countByName(\"bulk\")!=0) throw new AssertionError(\"deleteAll(list)\"); "
            + "s.beginTransaction(); if(repo.save(a)==a) throw new AssertionError(\"merge returns managed copy\"); repo.deleteById(b.id); s.commitTransaction(); "
            + "s.beginTransaction(); if(repo.deleteByName(\"same\")!=1) throw new AssertionError(\"delete\");s.commitTransaction();if(repo.count()!=0) throw new AssertionError(); "
            + "s.beginTransaction(); Note f=new Note(); f.name=\"gone\"; repo.insert(f); s.commitTransaction(); s.beginTransaction(); repo.deleteAll(); s.commitTransaction(); if(repo.count()!=0) throw new AssertionError(\"deleteAll\"); "
            // A @Modifying statement leaves the session as it is, as Spring Data does by
            // default: an entity read before it is still managed, and a change made to it
            // afterwards is written. clearAutomatically empties the session instead.
            + "s.beginTransaction(); Note c=new Note(); c.name=\"kept\"; c.score=1; repo.insert(c); s.commitTransaction(); "
            + "s.beginTransaction(); if(s.find(Note.class,c.id)!=c || repo.revise(\"kept\",5)!=1 || !s.contains(c) || c.score!=1) throw new AssertionError(\"bulk keeps the session\"); c.name=\"renamed\"; s.commitTransaction(); "
            + "s.refresh(c); if(c.score!=5) throw new AssertionError(\"refresh after bulk\"); s.clear(); Note again=s.find(Note.class,c.id); "
            + "if(again==c || !\"renamed\".equals(again.name) || again.score!=5) throw new AssertionError(\"change after bulk was lost\"); "
            + "s.beginTransaction(); repo.reviseAndClear(\"renamed\",7); if(s.contains(again)) throw new AssertionError(\"clearAutomatically\"); again.name=\"dropped\"; s.commitTransaction(); "
            + "Note last=s.find(Note.class,c.id); if(last==again || last.score!=7 || !\"renamed\".equals(last.name)) throw new AssertionError(\"after clear\"); }}");
        JavaSourceCompiler.compile(sources,classes,Arrays.asList(testClassesDir()));
        assertFalse(new File(classes,"repositories/NotesCn1Repository.class").exists());
        ProcessorContext ctx=runProcessor(classes,backend ? backendClasspath() : Collections.<String>emptyList());assertFalse(ctx.getErrors().toString(),ctx.hasErrors());
        java.net.URLClassLoader loader=new java.net.URLClassLoader(new URL[]{classes.toURI().toURL()},getClass().getClassLoader());
        loader.loadClass(backend ? "cn1app.BackendDaoBootstrap" : "cn1app.DaoBootstrap").newInstance();
        com.codename1.backend.orm.EntityManager server=backend ? com.codename1.backend.orm.EntityManager.open(com.codename1.backend.Database.open(":memory:")) : null;
        com.codename1.orm.EntityManager client=backend ? null : com.codename1.orm.EntityManager.open(new com.codename1.impl.javase.SEDatabase(java.sql.DriverManager.getConnection("jdbc:sqlite::memory:")));
        com.codename1.orm.session.Session session=backend ? server.openSession() : client.openSession();
        try { loader.loadClass("repositories.Check").getMethod("run",com.codename1.orm.session.Session.class).invoke(null,session); }
        finally { session.close();if(server!=null)server.close();if(client!=null)client.close();loader.close(); }
    }

    /// A @Synced entity carries its protocol name, conflict rule and counters in
    /// both generated models, and is managed by a session.
    @Test
    public void syncedEntityCarriesItsRules() throws Exception {
        for (int flavour = 0; flavour < 2; flavour++) {
            File classes = tmp.newFolder();
            Map<String, String> sources = new java.util.LinkedHashMap<String, String>();
            sources.put("sync.Visit", "package sync; import com.codename1.annotations.*; import com.codename1.annotations.db.*;"
                    + " @Entity(table=\"visits\") @Synced(conflict=SyncConflict.CLIENT_WINS, counters={\"hits\"}) public class Visit {"
                    + " @Id(autoIncrement=false) public String id; public int hits; public int other; @SyncedFile public String photo; }");
            sources.put("sync.Usual", "package sync; import com.codename1.annotations.*; import com.codename1.annotations.db.*;"
                    + " @Entity @Synced public class Usual { @Id(autoIncrement=false) public String id; }");
            sources.put("sync.Made", "package sync; import com.codename1.annotations.*; import com.codename1.annotations.db.*;"
                    + " @Entity @Synced public class Made { @Id @GeneratedValue(strategy=GenerationType.UUID) public String id; }");
            sources.put("sync.Plain", "package sync; import com.codename1.annotations.*; @Entity public class Plain { @Id public long id; }");
            JavaSourceCompiler.compile(sources, classes, Arrays.asList(testClassesDir()));
            ProcessorContext ctx = runProcessor(classes, flavour == 0 ? Collections.<String>emptyList() : backendClasspath());
            assertFalse(ctx.getErrors().toString(), ctx.hasErrors());
            java.net.URLClassLoader loader = new java.net.URLClassLoader(new URL[] {classes.toURI().toURL()}, getClass().getClassLoader());
            try {
                String suffix = flavour == 0 ? "Cn1Model" : "Cn1BackendModel";
                com.codename1.impl.orm.EntityModel visit = (com.codename1.impl.orm.EntityModel)
                        loader.loadClass("sync.Visit" + suffix).newInstance();
                assertEquals("Visit", visit.syncName());
                assertTrue(visit.syncClientWins());
                assertTrue(visit.requiresSession());
                OrmAnnotationProcessor.EntityClass usualToo = new OrmAnnotationProcessor.EntityClass();
                usualToo.syncName = "Usual";
                assertTrue("the weaver has to agree", OrmEnhancer.needsState(usualToo));
                assertTrue(visit.syncCounter(visit.index("hits")));
                assertFalse(visit.syncCounter(visit.index("other")));
                assertTrue(visit.syncFile(visit.index("photo")));
                assertFalse(visit.syncFile(visit.index("other")));
                com.codename1.impl.orm.EntityModel plain = (com.codename1.impl.orm.EntityModel)
                        loader.loadClass("sync.Plain" + suffix).newInstance();
                assertEquals(null, plain.syncName());
                com.codename1.impl.orm.EntityModel usual = (com.codename1.impl.orm.EntityModel)
                        loader.loadClass("sync.Usual" + suffix).newInstance();
                assertEquals("Usual", usual.syncName());
                assertEquals("Made", ((com.codename1.impl.orm.EntityModel)
                        loader.loadClass("sync.Made" + suffix).newInstance()).syncName());
                assertFalse("the server wins unless told otherwise", usual.syncClientWins());
                // Only the synced entity's own registration names the journal, and
                // only on a device: an app without one carries nothing of sync.
                for (File generated : new File(classes, "sync").listFiles()) {
                    String code = new String(java.nio.file.Files.readAllBytes(generated.toPath()), "ISO-8859-1");
                    assertEquals(generated.getName(), generated.getName().equals("VisitCn1Dao.class")
                                    || generated.getName().equals("UsualCn1Dao.class")
                                    || generated.getName().equals("MadeCn1Dao.class"),
                            code.contains("SyncJournal"));
                }
            } finally {
                loader.close();
            }
        }
    }

    @Test
    public void syncedEntitiesHaveNamesOfTheirOwn() throws Exception {
        File classes = tmp.newFolder();
        Map<String, String> sources = new java.util.LinkedHashMap<String, String>();
        for (String name : new String[] {"one", "two"}) {
            sources.put(name + ".Note", "package " + name + "; import com.codename1.annotations.*; import com.codename1.annotations.db.*;"
                    + " @Entity(table=\"note_" + name + "\") @Synced public class Note { @Id(autoIncrement=false) public String id; }");
        }
        JavaSourceCompiler.compile(sources, classes, Arrays.asList(testClassesDir()));
        String errors = runProcessor(classes).getErrors().toString();
        assertTrue(errors, errors.contains("Two @Synced entities are called Note"));
    }

    @Test
    public void syncedEntityRefusesWhatCannotBeSynced() throws Exception {
        String[][] cases = {
            {"@Id public long id;", "", "lets the database assign its identifier"},
            {"@Id @GeneratedValue(strategy=GenerationType.SEQUENCE) public long id;", "", "database sequence"},
            {"@Id(autoIncrement=false) public String id; @ElementCollection public java.util.List<String> tags;", "", "table of its own"},
            {"@Id(autoIncrement=false) public String id; public String hits;", "(counters=\"hits\")", "not an int or long field"},
            {"@Id(autoIncrement=false) public String id;", "(counters=\"nosuch\")", "not an int or long field"},
            {"@Id(autoIncrement=false) public String id; public char hits;", "(counters=\"hits\")", "not an int or long field"},
            {"@Id(autoIncrement=false) public String id; public short hits;", "(counters=\"hits\")", "not an int or long field"},
            {"@Id(autoIncrement=false) public String id; public com.codename1.properties.DoubleProperty<Bad> hits;", "(counters=\"hits\")", "not an int or long field"},
            {"@Id @GeneratedValue(strategy=GenerationType.TABLE) public long id;", "", "database sequence"},
            {"@Id(autoIncrement=false) public String id; @ManyToMany public java.util.List<Local> all;", "", "table of its own"},
            {"@Id(autoIncrement=false) public com.codename1.properties.FloatProperty<Bad> id;", "", "text or integer identifier"},
            {"@Id(autoIncrement=false) public String id; @SyncedFile @Convert(converter=Same.class, storageType=String.class) public String photo;", "", "@SyncedFile applies to a String field"},
            {"@Id(autoIncrement=false) public String id; @Convert(converter=Number.class, storageType=String.class) public long hits;", "(counters=\"hits\")", "not an int or long field"},
            {"@Id(autoIncrement=false) public String id; @ManyToOne public Numbered other;", "", "whose identifier each database assigns"},
            {"@Id(autoIncrement=false) public String id; @ManyToOne public Numbered other;", "", "reserved for the tables of sync: cn1_sync_ids"},
            {"@Id(autoIncrement=false) public String id; @ManyToOne public Tabled other;", "", "whose identifier each database assigns"},
            {"@Id(autoIncrement=false) public String id; @ManyToOne public Indexed other;", "", "reserved for the tables of sync: cn1_sync_code"},
            {"@Id(autoIncrement=false) public long id;", "(counters=\"id\")", "not an int or long field"},
            {"@Id(autoIncrement=false) public String id; @Version public long version;", "(counters=\"version\")", "not an int or long field"},
            {"@Id(autoIncrement=false) public long id; @ManyToOne public Bad other;", "(counters=\"other\")", "not an int or long field"},
            {"@Id(autoIncrement=false) public double id;", "", "text or integer identifier"},
            {"@Id(autoIncrement=false) public byte[] id;", "", "text or integer identifier"},
            {"@Id(autoIncrement=false) public com.codename1.properties.DoubleProperty<Bad> id;", "", "text or integer identifier"},
            {"@Id(autoIncrement=false) public String id; @SyncedFile public int photo;", "", "@SyncedFile applies to a String field"},
            {"@Id(autoIncrement=false) public String id; @SyncedFile @Column(type=\"VARCHAR(40)\") public String photo;", "", "takes up to 80 characters"},
            {"@Id(autoIncrement=false) public String id; @SyncedFile @Column(type=\"VARCHAR( 40 )\") public String photo;", "", "takes up to 80 characters"},
            {"@Id(autoIncrement=false) public String id; @SyncedFile @Column(type=\"CHAR\") public String photo;", "", "takes up to 80 characters"},
            {"@Id(autoIncrement=false) public String id; @SyncedFile @Column(type=\"VARCHAR\") public String photo;", "", "such as VARCHAR(100) or TEXT"},
            {"@Id(autoIncrement=false) public String id; @SyncedFile @Column(type=\"nvarchar collate X\") public String photo;", "", "such as VARCHAR(100) or TEXT"},
            {"@Id(autoIncrement=false) public String id; @SyncedFile @Column(type=\" character varying \") public String photo;", "", "such as VARCHAR(100) or TEXT"},
            {"@Id(autoIncrement=false) public String id; @SyncedFile @Column(type=\"national character (100)\") public String photo;", "", "in a column of a varying length"},
            {"@Id(autoIncrement=false) public String id; @SyncedFile @Embedded public Value photo;", "", "@SyncedFile applies to a String field"},
            {"@SyncedFile @EmbeddedId public Value id;", "", "@SyncedFile applies to a String field"},
            {"@Id(autoIncrement=false) public String id; @ManyToOne public Taken taken;", "", "reserved for the tables of sync: cn1_sync_file"},
            {"@Id(autoIncrement=false) @SyncedFile public String id;", "", "@SyncedFile applies to a String field"},
            {"@Id(autoIncrement=false) public String id; @SyncedFile @DbTransient public String photo;", "", "@SyncedFile applies to a String field"},
            {"@Id(autoIncrement=false) public String id; @SyncedFile @ManyToOne public Bad other;", "", "@SyncedFile applies to a String field"},
            {"@Id(autoIncrement=false) public String id; @SyncedFile @ElementCollection public java.util.List<String> photos;", "", "@SyncedFile applies to a String field"},
            {"@Id(autoIncrement=false) public String id; @ManyToOne public Local local;", "", "whose identifier each database assigns"},
        };
        for (String[] c : cases) {
            File classes = tmp.newFolder();
            Map<String, String> sources = new java.util.LinkedHashMap<String, String>();
            sources.put("sync.Local", "package sync; import com.codename1.annotations.*; @Entity public class Local { @Id public long id; }");
            String head = "package sync; import com.codename1.annotations.*; import com.codename1.annotations.db.*; ";
            if (c[0].contains(" Numbered ")) sources.put("sync.Numbered", head + "@Entity public class Numbered { @Id @GeneratedValue(strategy=GenerationType.SEQUENCE,generator=\"cn1_sync_ids\") public long id; }");
            if (c[0].contains(" Tabled ")) sources.put("sync.Tabled", head + "@Entity public class Tabled { @Id @GeneratedValue(strategy=GenerationType.TABLE) public long id; }");
            if (c[0].contains(" Indexed ")) sources.put("sync.Indexed", head + "@Entity(indexes=@Index(name=\"cn1_sync_code\",fields=\"code\")) public class Indexed { @Id(autoIncrement=false) public String id; public String code; }");
            sources.put("sync.Same", "package sync; public class Same implements com.codename1.orm.session.AttributeConverter<String,String> {"
                    + " public String toDatabase(String v) { return v; } public String fromDatabase(String v) { return v; } }");
            sources.put("sync.Number", "package sync; public class Number implements com.codename1.orm.session.AttributeConverter<Long,String> {"
                    + " public String toDatabase(Long v) { return v.toString(); } public Long fromDatabase(String v) { return Long.valueOf(v); } }");
            sources.put("sync.Value", "package sync; @com.codename1.annotations.db.Embeddable public class Value { public String text; }");
            if (c[0].contains("Taken")) sources.put("sync.Taken", "package sync; import com.codename1.annotations.*; @Entity(table=\"cn1_sync_file\") public class Taken { @Id(autoIncrement=false) public String id; }");
            sources.put("sync.Bad", "package sync; import com.codename1.annotations.*; import com.codename1.annotations.db.*;"
                    + " @Entity @Synced" + c[1] + " public class Bad { " + c[0] + " }");
            JavaSourceCompiler.compile(sources, classes, Arrays.asList(testClassesDir()));
            ProcessorContext ctx = runProcessor(classes);
            assertTrue(c[0] + " -> " + ctx.getErrors(), ctx.getErrors().toString().contains(c[2]));
        }
    }

    @Test
    public void syncedIsForEntitiesWithATableOfTheirOwn() throws Exception {
        String[][] cases = {
            {"@Entity @Inheritance public class Root { @Id(autoIncrement=false) public String id; }",
                "@Entity @Synced public class Kid extends Root { public String name; }", "does not support entity inheritance: sync.Kid"},
            {"@Entity @Synced @Inheritance public class Root { @Id(autoIncrement=false) public String id; }",
                "@Entity public class Kid extends Root { public String name; }", "does not support entity inheritance: sync.Root"},
            {"@Synced public class Root { public String id; }", "public class Kid { }", "@Synced applies to an @Entity"},
            {"@Entity public class Root { @Id(autoIncrement=false) public String id; @SyncedFile public String photo; }",
                "public class Kid { }", "@SyncedFile applies to a String field"},
        };
        for (String[] c : cases) {
            File classes = tmp.newFolder();
            Map<String, String> sources = new java.util.LinkedHashMap<String, String>();
            String head = "package sync; import com.codename1.annotations.*; import com.codename1.annotations.db.*; ";
            sources.put("sync.Root", head + c[0]);
            sources.put("sync.Kid", head + c[1]);
            JavaSourceCompiler.compile(sources, classes, Arrays.asList(testClassesDir()));
            ProcessorContext ctx = runProcessor(classes);
            assertTrue(c[0] + " -> " + ctx.getErrors(), ctx.getErrors().toString().contains(c[2]));
        }
    }

    /// Properties count as well, and a row that is the same everywhere may be referred to.
    @Test
    public void syncedEntityWithPropertiesAndSharedLists() throws Exception {
        File classes = tmp.newFolder();
        Map<String, String> sources = new java.util.LinkedHashMap<String, String>();
        String head = "package sync; import com.codename1.annotations.*; import com.codename1.annotations.db.*; import com.codename1.properties.*; ";
        sources.put("sync.Unit", head + "@Entity public class Unit { @Id(autoIncrement=false) public String code; }");
        sources.put("sync.Part", head + "@Entity @Synced(counters={\"used\",\"seen\",\"total\"}) public class Part { @Id(autoIncrement=false) public String id;"
                + " public final IntProperty<Part> used = new IntProperty<Part>(\"used\"); public final LongProperty<Part> total = new LongProperty<Part>(\"total\"); public Long seen; @ManyToOne public Unit unit; }");
        JavaSourceCompiler.compile(sources, classes, Arrays.asList(testClassesDir()));
        ProcessorContext ctx = runProcessor(classes);
        assertFalse(ctx.getErrors().toString(), ctx.hasErrors());
    }

    /// What an incremental build left of a source that is gone is nobody's mistake.
    @Test
    public void aSyncedClassWithoutItsSourceIsLeftAlone() throws Exception {
        File classes = tmp.newFolder();
        Map<String, String> sources = new java.util.LinkedHashMap<String, String>();
        sources.put("sync.Gone", "package sync; @com.codename1.annotations.db.Synced public class Gone { public String id; }");
        JavaSourceCompiler.compile(sources, classes, Arrays.asList(testClassesDir()));
        File root = tmp.newFolder();
        assertTrue(new File(root, "sync").mkdirs());
        List<String> roots = Collections.singletonList(root.getAbsolutePath());
        List<String> none = Collections.<String>emptyList();
        assertEquals("[]", runProcessor(classes, none, roots).getErrors().toString());
        writeFile(new File(root, "sync/Gone.java"), sources.get("sync.Gone"));
        String errors = runProcessor(classes, none, roots).getErrors().toString();
        assertTrue(errors, errors.contains("@Synced applies to an @Entity"));
    }

    /// Rows are inserted in the order their entities were saved. The session kept them
    /// in an IdentityHashMap and flushed in hash order, so a child whose foreign key is a
    /// plain column -- nothing the ORM can order by -- could reach the database before
    /// the parent saved ahead of it: BuildCloud's push_delivery before its push_payload,
    /// an FK failure on every send. The trigger plays the foreign key.
    @Test
    public void rowsAreInsertedInTheOrderTheyWereSaved() throws Exception {
        File classes=tmp.newFolder();
        Map<String,String> sources=new java.util.LinkedHashMap<String,String>();
        sources.put("ordered.Payload","package ordered; import com.codename1.annotations.*; @Entity(table=\"ordered_payload\") public class Payload { @Id(autoIncrement=false) public String id; public String body; }");
        sources.put("ordered.Delivery","package ordered; import com.codename1.annotations.*; @Entity(table=\"ordered_delivery\") public class Delivery { @Id(autoIncrement=false) public String id; public String payloadId; }");
        sources.put("ordered.Payloads","package ordered; import com.codename1.orm.repository.*; @Repository(entity=Payload.class,key=String.class) public interface Payloads extends CrudRepository<Payload,String> { }");
        sources.put("ordered.Deliveries","package ordered; import com.codename1.orm.repository.*; @Repository(entity=Delivery.class,key=String.class) public interface Deliveries extends CrudRepository<Delivery,String> { }");
        sources.put("ordered.Check","package ordered; import com.codename1.orm.repository.*; import com.codename1.orm.session.*; public class Check { public static void run(Session s) { "
            + "Payloads payloads=Repositories.create(Payloads.class,s); Deliveries deliveries=Repositories.create(Deliveries.class,s); "
            + "for(int round=0;round<5;round++) { s.beginTransaction(); Payload p=new Payload(); p.id=\"p\"+round; p.body=\"{}\"; payloads.save(p); "
            + "java.util.List<Delivery> batch=new java.util.ArrayList<Delivery>(); for(int i=0;i<50;i++) { Delivery d=new Delivery(); d.id=\"d\"+round+\"-\"+i; d.payloadId=p.id; batch.add(d); } "
            + "deliveries.saveAll(batch); s.commitTransaction(); } "
            + "if(deliveries.count()!=250) throw new AssertionError(\"count\"); } }");
        JavaSourceCompiler.compile(sources,classes,Arrays.asList(testClassesDir()));
        ProcessorContext ctx=runProcessor(classes,Collections.<String>emptyList());assertFalse(ctx.getErrors().toString(),ctx.hasErrors());
        java.net.URLClassLoader loader=new java.net.URLClassLoader(new URL[]{classes.toURI().toURL()},getClass().getClassLoader());
        loader.loadClass("cn1app.DaoBootstrap").newInstance();
        com.codename1.orm.EntityManager client=com.codename1.orm.EntityManager.open(new com.codename1.impl.javase.SEDatabase(java.sql.DriverManager.getConnection("jdbc:sqlite::memory:")));
        com.codename1.orm.session.Session session=client.openSession();
        try {
            session.createTables();
            String column=null;
            for(String c : new String[]{"payloadId","payload_id"}) {
                try { client.database().execute("SELECT "+c+" FROM ordered_delivery"); column=c; break; } catch(Exception notThisOne) { }
            }
            assertNotNull("delivery has no payload column", column);
            client.database().execute("CREATE TRIGGER payload_first BEFORE INSERT ON ordered_delivery "
                + "WHEN NOT EXISTS (SELECT 1 FROM ordered_payload WHERE id = NEW."+column+") "
                + "BEGIN SELECT RAISE(ABORT, 'delivery inserted before its payload'); END");
            loader.loadClass("ordered.Check").getMethod("run",com.codename1.orm.session.Session.class).invoke(null,session);
        } finally { session.close();client.close();loader.close(); }
    }

    /// @PrePersist runs inside persist(), as under JPA: a callback that refuses the row
    /// throws to the caller of save() -- BuildCloud catches its erasure refusal there to
    /// log the orphaned upload -- and runs once, not again when the INSERT is written.
    /// A callback may also assign an assigned key.
    @Test
    public void prePersistRunsWhenTheEntityIsSaved() throws Exception {
        File classes=tmp.newFolder();
        Map<String,String> sources=new java.util.LinkedHashMap<String,String>();
        sources.put("cb.Build","package cb; import com.codename1.annotations.*; import com.codename1.annotations.db.*; @Entity(table=\"cb_build\") public class Build { @Id(autoIncrement=false) public String id; public String owner; "
            + "public static int calls; @PrePersist void check() { calls++; if(\"gone\".equals(owner)) throw new IllegalStateException(\"refused\"); if(id==null) id=\"k\"+calls; } }");
        sources.put("cb.Check","package cb; import com.codename1.orm.session.*; public class Check { public static void run(Session s) { "
            + "s.beginTransaction(); Build ok=new Build(); s.persist(ok); if(Build.calls!=1||ok.id==null) throw new AssertionError(\"not at persist \"+Build.calls); "
            + "Build bad=new Build(); bad.owner=\"gone\"; boolean caught=false; try { s.persist(bad); } catch(IllegalStateException e) { caught=true; } "
            + "if(!caught) throw new AssertionError(\"refusal did not reach the caller\"); s.rollbackTransaction(); s.clear(); Build.calls=0; "
            + "s.beginTransaction(); Build once=new Build(); s.persist(once); s.commitTransaction(); "
            + "if(Build.calls!=1) throw new AssertionError(\"ran \"+Build.calls+\" times\"); if(s.find(Build.class,once.id)==null) throw new AssertionError(\"row\"); } }");
        JavaSourceCompiler.compile(sources,classes,Arrays.asList(testClassesDir()));
        ProcessorContext ctx=runProcessor(classes,Collections.<String>emptyList());assertFalse(ctx.getErrors().toString(),ctx.hasErrors());
        java.net.URLClassLoader loader=new java.net.URLClassLoader(new URL[]{classes.toURI().toURL()},getClass().getClassLoader());
        loader.loadClass("cn1app.DaoBootstrap").newInstance();
        com.codename1.orm.EntityManager client=com.codename1.orm.EntityManager.open(new com.codename1.impl.javase.SEDatabase(java.sql.DriverManager.getConnection("jdbc:sqlite::memory:")));
        com.codename1.orm.session.Session session=client.openSession();
        try {
            session.createTables();
            loader.loadClass("cb.Check").getMethod("run",com.codename1.orm.session.Session.class).invoke(null,session);
        } finally { session.close();client.close();loader.close(); }
    }

    /// `@Column(collation)` reaches the DDL and the schema report: a NOCASE key
    /// on SQLite treats "ABC" and "abc" as one key, and validates instead of
    /// being refused as a case-folding key. A `@Temporal` field declared as a
    /// plain `DATETIME` is accepted too.
    @Test
    public void declaredCollationAndCoarseTemporal() throws Exception {
        declaredCollation(false);
        declaredCollation(true);
    }
    private void declaredCollation(boolean backend) throws Exception {
        File classes=tmp.newFolder();
        Map<String,String> sources=new java.util.LinkedHashMap<String,String>();
        sources.put("collated.Code","package collated; import com.codename1.annotations.*; import com.codename1.annotations.db.*; @Entity public class Code { @Id(autoIncrement=false) @Column(collation=\"NOCASE\") public String code; @Temporal(TemporalType.TIMESTAMP) @Column(type=\"DATETIME\") public java.util.Date at; }");
        sources.put("collated.Check","package collated; import com.codename1.orm.session.*; public class Check { public static void run(Session s) { "
            + "s.createTables(); if(!s.schemaReport().getIssues().isEmpty()) throw new AssertionError(\"report \"+s.schemaReport().getIssues()); s.validateSchema(); "
            + "s.beginTransaction(); Code a=new Code(); a.code=\"ABC\"; a.at=new java.util.Date(1000); s.persist(a); s.commitTransaction(); s.clear(); "
            + "if(s.find(Code.class,\"ABC\").at.getTime()!=1000) throw new AssertionError(\"temporal\"); "
            + "boolean refused=false; try { s.beginTransaction(); Code b=new Code(); b.code=\"abc\"; s.persist(b); s.commitTransaction(); } catch(RuntimeException e) { refused=true; s.rollbackTransaction(); } "
            + "if(!refused) throw new AssertionError(\"NOCASE key took a second spelling\"); } }");
        JavaSourceCompiler.compile(sources,classes,Arrays.asList(testClassesDir()));
        ProcessorContext ctx=runProcessor(classes,backend ? backendClasspath() : Collections.<String>emptyList());assertFalse(ctx.getErrors().toString(),ctx.hasErrors());
        java.net.URLClassLoader loader=new java.net.URLClassLoader(new URL[]{classes.toURI().toURL()},getClass().getClassLoader());
        loader.loadClass(backend ? "cn1app.BackendDaoBootstrap" : "cn1app.DaoBootstrap").newInstance();
        com.codename1.backend.orm.EntityManager server=backend ? com.codename1.backend.orm.EntityManager.open(com.codename1.backend.Database.open(":memory:")) : null;
        com.codename1.orm.EntityManager client=backend ? null : com.codename1.orm.EntityManager.open(new com.codename1.impl.javase.SEDatabase(java.sql.DriverManager.getConnection("jdbc:sqlite::memory:")));
        com.codename1.orm.session.Session session=backend ? server.openSession() : client.openSession();
        try { loader.loadClass("collated.Check").getMethod("run",com.codename1.orm.session.Session.class).invoke(null,session); }
        finally { session.close();if(server!=null)server.close();if(client!=null)client.close();loader.close(); }
    }

    /// CURRENT_DATE and CURRENT_TIMESTAMP bind in the storage of the field they
    /// meet -- an Instant, a LocalDate, a LocalDateTime, a @Temporal Date of
    /// either kind -- in a comparison and in a bulk assignment (issue 6310).
    @Test
    public void currentDateAndTimestampBindInEachFieldsStorage() throws Exception {
        currentClock(false);
        currentClock(true);
    }
    private void currentClock(boolean backend) throws Exception {
        File classes=tmp.newFolder();
        Map<String,String> sources=new java.util.LinkedHashMap<String,String>();
        sources.put("clock.Stamp","package clock; import com.codename1.annotations.*; import com.codename1.annotations.db.*; @Entity public class Stamp { @Id public long id; public String name; public java.time.Instant at; public java.time.LocalDate day; public java.time.LocalDateTime local; "
            + "@Temporal(TemporalType.TIMESTAMP) public java.util.Date ts; @Temporal(TemporalType.DATE) public java.util.Date d; }");
        sources.put("clock.Check","package clock; import com.codename1.orm.session.*; public class Check { "
            + "static void ok(boolean b,String m) { if(!b) throw new AssertionError(m); } "
            + "static Stamp stamp(String name,long offset) { long t=System.currentTimeMillis()+offset; Stamp x=new Stamp(); x.name=name; x.at=java.time.Instant.ofEpochMilli(t); "
            + "x.day=java.time.LocalDate.ofEpochDay(Math.floorDiv(t,86400000L)); x.local=java.time.LocalDateTime.ofEpochSecond(t/1000,0,java.time.ZoneOffset.UTC); x.ts=new java.util.Date(t); x.d=new java.util.Date(t); return x; } "
            + "public static void run(Session s) { s.createTables(); s.beginTransaction(); s.persist(stamp(\"past\",-2*86400000L)); s.persist(stamp(\"future\",2*86400000L)); s.commitTransaction(); s.clear(); "
            + "for(String f:new String[]{\"at < current_timestamp\",\"day < current_date\",\"local < current_timestamp\",\"ts < current_timestamp\",\"d < current_date\",\"local < current_date\",\"at >= current_date and at < current_timestamp\"}) { "
            + "java.util.List<Stamp> hit=s.createQuery(\"select x from clock.Stamp x where x.\"+f.replace(\" and \",\" and x.\"),Stamp.class).list(); "
            + "ok(f.contains(\">=\") ? hit.isEmpty() : hit.size()==1 && \"past\".equals(hit.get(0).name),f+\" \"+hit.size()); } "
            + "s.beginTransaction(); int n=s.createQuery(\"update clock.Stamp x set x.at = current_timestamp, x.day = current_date, x.ts = current_timestamp where x.name = 'past'\").executeUpdate(); s.commitTransaction(); s.clear(); ok(n==1,\"updated \"+n); "
            + "Stamp past=s.createQuery(\"select x from clock.Stamp x where x.name = 'past'\",Stamp.class).first(); long now=System.currentTimeMillis(); "
            + "ok(Math.abs(past.at.toEpochMilli()-now)<60000,\"instant \"+past.at); ok(Math.abs(past.ts.getTime()-now)<60000,\"date \"+past.ts); "
            + "ok(past.day.toEpochDay()==Math.floorDiv(now,86400000L),\"day \"+past.day); } }");
        JavaSourceCompiler.compile(sources,classes,Arrays.asList(testClassesDir()));
        ProcessorContext ctx=runProcessor(classes,backend ? backendClasspath() : Collections.<String>emptyList());assertFalse(ctx.getErrors().toString(),ctx.hasErrors());
        java.net.URLClassLoader loader=new java.net.URLClassLoader(new URL[]{classes.toURI().toURL()},getClass().getClassLoader());
        loader.loadClass(backend ? "cn1app.BackendDaoBootstrap" : "cn1app.DaoBootstrap").newInstance();
        com.codename1.backend.orm.EntityManager server=backend ? com.codename1.backend.orm.EntityManager.open(com.codename1.backend.Database.open(":memory:")) : null;
        com.codename1.orm.EntityManager client=backend ? null : com.codename1.orm.EntityManager.open(new com.codename1.impl.javase.SEDatabase(java.sql.DriverManager.getConnection("jdbc:sqlite::memory:")));
        com.codename1.orm.session.Session session=backend ? server.openSession() : client.openSession();
        try { loader.loadClass("clock.Check").getMethod("run",com.codename1.orm.session.Session.class).invoke(null,session); }
        catch(java.lang.reflect.InvocationTargetException e) { throw new AssertionError((backend?"backend: ":"client: ")+e.getCause(),e.getCause()); }
        finally { session.close();if(server!=null)server.close();if(client!=null)client.close();loader.close(); }
    }

    /// Native SQL that changes a @Synced entity is refused at run time, so the
    /// build says it first.
    @Test
    public void nativeSqlThatWritesASyncedTableFailsTheBuild() throws Exception {
        for (boolean backend : new boolean[]{false, true}) {
            File classes=tmp.newFolder();
            Map<String,String> sources=new java.util.LinkedHashMap<String,String>();
            sources.put("nat.Job","package nat; import com.codename1.annotations.*; import com.codename1.annotations.db.*; @Entity(table=\"job\") @Synced public class Job { @Id(autoIncrement=false) public String id; public String title; }");
            sources.put("nat.Item","package nat; import com.codename1.annotations.*; @Entity(table=\"item\") public class Item { @Id public long id; public String name; }");
            sources.put("nat.Items","package nat; import com.codename1.orm.repository.*; @Repository(entity=Item.class,key=Long.class) public interface Items extends CrudRepository<Item,Long> { "
                + "@Modifying @Query(value=\"UPDATE job SET title = 'x'\",nativeSql=true) int lost(); "
                + "@Modifying @Query(value=\"DELETE FROM item WHERE name NOT IN (SELECT job.title FROM job)\",nativeSql=true) int fine(); "
                + "@Query(value=\"SELECT name FROM item UPDATE job SET title = 'x'\",nativeSql=true) String behind(); "
                + "@Query(value=\"SELECT title FROM job\",nativeSql=true) String read(); }");
            JavaSourceCompiler.compile(sources,classes,Arrays.asList(testClassesDir()));
            String errors=runProcessor(classes,backend ? backendClasspath() : Collections.<String>emptyList()).getErrors().toString();
            assertTrue(errors,errors.contains("nat.Items.lost: Native SQL cannot change the @Synced entity nat.Job"));
            assertTrue(errors,errors.contains("nat.Items.behind: Native SQL cannot change the @Synced entity nat.Job"));
            assertFalse(errors,errors.contains("nat.Items.fine"));
            assertFalse(errors,errors.contains("nat.Items.read"));
            ProcessorContext ctx = new ProcessorContext(classes, tmp.newFolder(), ClassScanner.scan(classes), new SystemStreamLog(),
                    null, null, null, Collections.<String>emptyList(), "UTF-8", Collections.<String>emptyList());
            assertEquals(0, new OrmAnnotationProcessor().analyze(ctx, backend).getQueries().size());
            assertEquals(2, ctx.getErrors().size());
            assertTrue(ctx.getErrors().toString(), ctx.getErrors().toString().contains("nat.Items.lost: Native SQL cannot change"));
        }
    }

    /// Types a reference does fit in, one of them in an embedded value.
    @Test
    public void aFileCanBeInAnyColumnThatTakesItsReference() throws Exception {
        File classes = tmp.newFolder();
        Map<String, String> sources = new java.util.LinkedHashMap<String, String>();
        String imports = "package fits; import com.codename1.annotations.*; import com.codename1.annotations.db.*; ";
        sources.put("fits.Value", imports + "@Embeddable public class Value { @SyncedFile @Column(type=\"VARCHAR( 80 )\") public String scan; }");
        sources.put("fits.Job", imports + "@Entity @Synced public class Job { @Id(autoIncrement=false) public String id; @Embedded public Value value;"
                + " @SyncedFile public String a; @SyncedFile @Column(type=\"character varying(100)\") public String b; @SyncedFile @Column(type=\"TEXT\") public String c;"
                + " @SyncedFile @Column(type=\"NVARCHAR(MAX)\") public String d; }");
        JavaSourceCompiler.compile(sources, classes, Arrays.asList(testClassesDir()));
        assertEquals("[]", runProcessor(classes).getErrors().toString());
    }

    /// A JPQL @Query the runtime parser rejects fails the build, naming the method,
    /// instead of failing the first request that reaches it.
    @Test
    public void unsupportedJpqlFailsTheBuild() throws Exception {
        for (boolean backend : new boolean[]{false, true}) {
            File classes=tmp.newFolder();
            Map<String,String> sources=new java.util.LinkedHashMap<String,String>();
            sources.put("badjpql.Item","package badjpql; import com.codename1.annotations.*; @Entity public class Item { @Id public long id; public String name; }");
            sources.put("badjpql.Items","package badjpql; import com.codename1.orm.repository.*; import java.util.List; @Repository(entity=Item.class,key=Long.class) public interface Items extends CrudRepository<Item,Long> { "
                + "@Query(\"select i from Item i where i.nmae = :n\") List<Item> typo(@Param(\"n\") String n); "
                + "@Query(\"select i from Nothing i\") List<Item> entity(); "
                + "@Query(\"select i from Item i right join Item j on i.id = j.id\") List<Item> rightJoin(); "
                + "@Query(\"select count(i) from Item i where i.id < current_time\") Long atTime(); "
                + "@Query(\"select size(i.name) from Item i\") List<Long> sized(); "
                + "@Query(\"select i from Item i\") List<String> wrongType(); "
                + "@Query(\"select i.name, i.id from Item i\") List<String> wrongArity(); "
                + "@Query(\"select i.name from Item i\") List<Item> scalarAsEntity(); "
                + "@Query(\"select i.name, i.id from Item i\") List<Object[]> rows(); "
                + "@Query(\"select i from Item i where i.name = :n\") List<Item> fine(@Param(\"n\") String n); }");
            JavaSourceCompiler.compile(sources,classes,Arrays.asList(testClassesDir()));
            ProcessorContext ctx=runProcessor(classes,backend ? backendClasspath() : Collections.<String>emptyList());
            String errors=ctx.getErrors().toString();
            assertTrue(errors,errors.contains("badjpql.Items.typo: JPQL rejected"));
            assertTrue(errors,errors.contains("badjpql.Items.entity: JPQL rejected"));
            assertTrue(errors,errors.contains("badjpql.Items.rightJoin: JPQL rejected"));
            assertTrue(errors,errors.contains("badjpql.Items.atTime: JPQL rejected"));
            assertTrue(errors,errors.contains("badjpql.Items.sized: JPQL rejected"));
            sources.clear();
            sources.put("badjpql.Loose","package badjpql; import com.codename1.orm.repository.*; public interface Loose extends CrudRepository<Item,Long> { @Query(\"select i from Item i\") java.util.List<Item> all(); }");
            JavaSourceCompiler.compile(sources,classes,Arrays.asList(classes,testClassesDir()));
            String loose=runProcessor(classes,backend ? backendClasspath() : Collections.<String>emptyList()).getErrors().toString();
            assertTrue(loose,loose.contains("badjpql.Loose.all: @Query applies only to methods of an @Repository interface"));
            for (String bad : new String[]{"wrongType","wrongArity","scalarAsEntity"}) assertTrue(errors,errors.contains("badjpql.Items."+bad+": JPQL rejected"));
            assertFalse(errors,errors.contains("badjpql.Items.fine") || errors.contains("badjpql.Items.rows"));
        }
    }

    /// A generated @TenantId model on the backend: the session stamps the
    /// current tenant, filters every read by it, and a dao is refused because
    /// it would bypass the filter.
    @Test
    public void tenantIdEntitiesArePartitionedOnTheBackend() throws Exception {
        File classes=tmp.newFolder();
        Map<String,String> sources=new java.util.LinkedHashMap<String,String>();
        sources.put("tenanted.Invoice","package tenanted; import com.codename1.annotations.*; import com.codename1.backend.annotations.TenantId; @Entity public class Invoice { @Id public long id; @TenantId public String tenant; public String customer; }");
        sources.put("tenanted.Check","package tenanted; import com.codename1.orm.session.*; import com.codename1.backend.tenancy.TenantContext; public class Check { public static void run(Session s) throws Exception { "
            + "s.createTables(); "
            + "TenantContext.set(\"acme\"); s.beginTransaction(); Invoice a=new Invoice(); a.customer=\"x\"; s.persist(a); s.commitTransaction(); s.clear(); "
            + "if(!\"acme\".equals(a.tenant)) throw new AssertionError(\"stamped \"+a.tenant); "
            + "TenantContext.set(\"globex\"); "
            + "if(s.find(Invoice.class,a.id)!=null) throw new AssertionError(\"foreign row by id\"); "
            + "if(!s.query(Invoice.class).list().isEmpty()) throw new AssertionError(\"foreign rows by query\"); "
            + "TenantContext.clear(); } }");
        JavaSourceCompiler.compile(sources,classes,Arrays.asList(testClassesDir()));
        ProcessorContext ctx=runProcessor(classes,backendClasspath());assertFalse(ctx.getErrors().toString(),ctx.hasErrors());
        java.net.URLClassLoader loader=new java.net.URLClassLoader(new URL[]{classes.toURI().toURL()},getClass().getClassLoader());
        loader.loadClass("cn1app.BackendDaoBootstrap").newInstance();
        com.codename1.backend.orm.EntityManager server=com.codename1.backend.orm.EntityManager.open(com.codename1.backend.Database.open(":memory:"));
        com.codename1.orm.session.Session session=server.openSession();
        try {
            Class<?> invoice=loader.loadClass("tenanted.Invoice");
            try { server.dao(invoice); fail("a dao bypasses the tenant filter"); } catch(IllegalStateException expected) { }
            loader.loadClass("tenanted.Check").getMethod("run",com.codename1.orm.session.Session.class).invoke(null,session);
        } finally {
            session.close();server.close();
            // The registry is process wide; a tenant model left in it makes every
            // later test's session refuse native SQL, as it would in an application.
            com.codename1.impl.orm.Models.unregister(loader.loadClass("tenanted.Invoice"));
            loader.close();
        }
    }

    /// @TenantId must be a single String field, not a key, on the hierarchy root.
    @Test
    public void tenantIdMisuseFailsTheBuild() throws Exception {
        File classes=tmp.newFolder();
        Map<String,String> sources=new java.util.LinkedHashMap<String,String>();
        String imports="import com.codename1.annotations.*; import com.codename1.backend.annotations.TenantId; ";
        sources.put("badtenant.Numbered","package badtenant; "+imports+"@Entity public class Numbered { @Id public long id; @TenantId public long tenant; }");
        sources.put("badtenant.Twice","package badtenant; "+imports+"@Entity public class Twice { @Id public long id; @TenantId public String a; @TenantId public String b; }");
        sources.put("badtenant.Keyed","package badtenant; "+imports+"@Entity public class Keyed { @Id(autoIncrement=false) @TenantId public String tenant; }");
        JavaSourceCompiler.compile(sources,classes,Arrays.asList(testClassesDir()));
        String errors=runProcessor(classes,Collections.<String>emptyList()).getErrors().toString();
        assertTrue(errors,errors.contains("@TenantId requires a String field: tenant"));
        assertTrue(errors,errors.contains("An entity can have only one @TenantId field"));
        assertTrue(errors,errors.contains("@TenantId cannot also be @Id or @Version: tenant"));
    }

    /// A collation is spliced into DDL, so the processor refuses anything but a name.
    @Test
    public void collationMustBeAName() throws Exception {
        File classes=tmp.newFolder();
        Map<String,String> sources=new java.util.LinkedHashMap<String,String>();
        sources.put("badcollation.Code","package badcollation; import com.codename1.annotations.*; @Entity public class Code { @Id(autoIncrement=false) @Column(collation=\"NOCASE; DROP TABLE x\") public String code; }");
        JavaSourceCompiler.compile(sources,classes,Arrays.asList(testClassesDir()));
        ProcessorContext ctx=runProcessor(classes,Collections.<String>emptyList());
        assertTrue(ctx.getErrors().toString(),ctx.getErrors().toString().contains("@Column(collation) must be letters"));
        assertTrue(OrmAnnotationProcessor.collationName("utf8mb4_0900_ai_ci"));
        assertTrue(OrmAnnotationProcessor.collationName("en-x-icu"));
        assertFalse(OrmAnnotationProcessor.collationName("en x"));
        assertFalse(OrmAnnotationProcessor.collationName("a\"b"));
    }

    /// `@Column(insertable = false, updatable = false)` is a column only the
    /// application's own statement writes: a compare-and-swap claim sets it, and
    /// neither the insert nor a later save of the entity overwrites it. `@Lob` is
    /// accepted on a string and changes nothing.
    @Test
    public void readOnlyColumnIsWrittenOnlyByItsOwnStatement() throws Exception {
        readOnlyColumn(false);
        readOnlyColumn(true);
    }
    private void readOnlyColumn(boolean backend) throws Exception {
        File classes=tmp.newFolder();
        Map<String,String> sources=new java.util.LinkedHashMap<String,String>();
        sources.put("readonly.Job","package readonly; import com.codename1.annotations.*; import com.codename1.annotations.db.Lob; @Entity public class Job { @Id public long id; public String name; @Column(insertable=false,updatable=false) public String owner; @Lob public String body; }");
        sources.put("readonly.Jobs","package readonly; import com.codename1.orm.repository.*; @Repository(entity=Job.class,key=Long.class) public interface Jobs extends CrudRepository<Job,Long> { "
            + "@Modifying @Query(\"update readonly.Job e set e.owner=:owner where e.id=:id and e.owner is null\") int claim(@Param(\"id\") long id,@Param(\"owner\") String owner); }");
        sources.put("readonly.Check","package readonly; import com.codename1.orm.repository.*; import com.codename1.orm.session.*; public class Check { public static void run(Session s) { "
            + "Jobs repo=Repositories.create(Jobs.class,s); s.createTables(); "
            + "s.beginTransaction(); Job j=new Job(); j.name=\"a\"; j.owner=\"ignored\"; j.body=\"text\"; repo.insert(j); s.commitTransaction(); "
            + "s.clear(); if(repo.findById(j.id).owner!=null) throw new AssertionError(\"insertable=false wrote the column\"); "
            + "s.beginTransaction(); if(repo.claim(j.id,\"me\")!=1 || repo.claim(j.id,\"you\")!=0) throw new AssertionError(\"claim\"); s.commitTransaction(); "
            + "s.clear(); Job loaded=repo.findById(j.id); if(!\"me\".equals(loaded.owner)) throw new AssertionError(\"claimed owner\"); "
            + "s.beginTransaction(); loaded.owner=\"stolen\"; loaded.name=\"b\"; repo.save(loaded); s.commitTransaction(); "
            + "s.clear(); Job after=repo.findById(j.id); if(!\"me\".equals(after.owner) || !\"b\".equals(after.name) || !\"text\".equals(after.body)) throw new AssertionError(\"updatable=false was overwritten: \"+after.owner+\" \"+after.name); "
            + "} }");
        JavaSourceCompiler.compile(sources,classes,Arrays.asList(testClassesDir()));
        ProcessorContext ctx=runProcessor(classes,backend ? backendClasspath() : Collections.<String>emptyList());assertFalse(ctx.getErrors().toString(),ctx.hasErrors());
        java.net.URLClassLoader loader=new java.net.URLClassLoader(new URL[]{classes.toURI().toURL()},getClass().getClassLoader());
        loader.loadClass(backend ? "cn1app.BackendDaoBootstrap" : "cn1app.DaoBootstrap").newInstance();
        com.codename1.backend.orm.EntityManager server=backend ? com.codename1.backend.orm.EntityManager.open(com.codename1.backend.Database.open(":memory:")) : null;
        com.codename1.orm.EntityManager client=backend ? null : com.codename1.orm.EntityManager.open(new com.codename1.impl.javase.SEDatabase(java.sql.DriverManager.getConnection("jdbc:sqlite::memory:")));
        com.codename1.orm.session.Session session=backend ? server.openSession() : client.openSession();
        try { loader.loadClass("readonly.Check").getMethod("run",com.codename1.orm.session.Session.class).invoke(null,session); }
        finally { session.close();if(server!=null)server.close();if(client!=null)client.close();loader.close(); }
    }

    @Test
    public void lobOnANonStringFieldFailsTheBuild() throws Exception {
        File classes=tmp.newFolder();
        Map<String,String> sources=new java.util.LinkedHashMap<String,String>();
        sources.put("badlob.Row","package badlob; import com.codename1.annotations.*; @Entity public class Row { @Id public long id; @com.codename1.annotations.db.Lob public long size; }");
        JavaSourceCompiler.compile(sources,classes,Arrays.asList(testClassesDir()));
        ProcessorContext ctx=runProcessor(classes,backendClasspath());
        assertTrue(ctx.getErrors().toString(),ctx.getErrors().toString().contains("@Lob applies to"));
    }

    @Test
    public void nonPublicFieldsArePersistedOnBothRuntimes() throws Exception {
        nonPublicFields(false);
        nonPublicFields(true);
    }
    /// A method of the developer's with the exact name and descriptor of a
    /// generated accessor would leave the class with two; the build says so.
    @Test
    public void exactAccessorCollisionFailsTheBuild() throws Exception {
        File classes=tmp.newFolder();
        Map<String,String> sources=new java.util.LinkedHashMap<String,String>();
        sources.put("clash.Spot","package clash; import com.codename1.annotations.db.*; @Embeddable public class Spot { private String city; public Spot() {} "
            + "public static String __cn1OrmGet_city(Spot s) { return \"mine\"; } public String city() { return city; } public void city(String v) { city=v; } }");
        sources.put("clash.Stop","package clash; import com.codename1.annotations.*; import com.codename1.annotations.db.*; @Entity(table=\"clash_stop\") public class Stop { @Id public long id; @Embedded public Spot spot; }");
        JavaSourceCompiler.compile(sources,classes,Arrays.asList(testClassesDir()));
        String failure;
        try {
            ProcessorContext ctx=runProcessor(classes,Collections.<String>emptyList());
            failure=ctx.getErrors().toString();
        } catch(RuntimeException error) {
            failure=String.valueOf(error.getMessage());
        }
        assertTrue(failure,failure.contains("__cn1OrmGet_city") && failure.contains("rename that method"));
    }
    private void nonPublicFields(boolean backend) throws Exception {
        File classes=tmp.newFolder();
        Map<String,String> sources=new java.util.LinkedHashMap<String,String>();
        // A mapped superclass in ANOTHER package, so its fields are out of reach of
        // the generated model even when package-private or protected.
        sources.put("hiddenbase.Audited","package hiddenbase; import com.codename1.annotations.*; import com.codename1.annotations.db.*; @MappedSuperclass public abstract class Audited { private long created; protected String createdBy; long revision; "
            + "public long created() { return created; } public void created(long v) { created=v; } public String createdBy() { return createdBy; } public void createdBy(String v) { createdBy=v; } public long revision() { return revision; } public void revision(long v) { revision=v; } "
            // Package-private callback in another package: reached through a woven accessor, virtually.
            + "@DbTransient private int loads; @PostLoad void loaded() { loads++; } public int loads() { return loads; } "
            // Private: a subclass method of the same name does not override it, so it still runs.
            + "@DbTransient private int stamps; @PrePersist private void stamp() { stamps++; } public int stamps() { return stamps; } }");
        sources.put("hidden.Place","package hidden; import com.codename1.annotations.db.*; @Embeddable public class Place { public int __cn1OrmCall_mine() { return 1; } private String city; private int zip; public Place() {} "
            + "public String city() { return city; } public void city(String v) { city=v; } public int zip() { return zip; } public void zip(int v) { zip=v; } }");
        sources.put("hidden.Rider","package hidden; import com.codename1.annotations.*; import com.codename1.annotations.db.*; @Entity(table=\"hidden_rider\") public class Rider extends hiddenbase.Audited { "
            + "@Id private long id; private String name; int score; protected Boolean active; @Embedded private Place home; "
            + "private transient String cached=\"c\"; private final String constant=\"k\"; private static int counter; "
            + "public Rider() {} public long id() { return id; } public String name() { return name; } public void name(String v) { name=v; } public int score() { return score; } public void score(int v) { score=v; } "
            + "public Boolean active() { return active; } public void active(Boolean v) { active=v; } public Place home() { return home; } public void home(Place v) { home=v; } "
            + "public String cached() { return cached; } public void cached(String v) { cached=v; } public String constant() { return constant; } "
            // Private and protected callbacks on the entity itself.
            + "@DbTransient private int updates; @PrePersist private void defaults() { if(name==null) name=\"anon\"; } @PreUpdate protected void touched() { updates++; } public int updates() { return updates; } "
            // Same names as the superclass's private and other-package callbacks, which they do not override.
            + "public void stamp() { throw new IllegalStateException(\"not a callback\"); } public void loaded() { throw new IllegalStateException(\"not a callback\"); } }");
        sources.put("hidden.Riders","package hidden; import com.codename1.orm.repository.*; import java.util.List; @Repository(entity=Rider.class,key=Long.class) public interface Riders extends CrudRepository<Rider,Long> { "
            + "List<Rider> findByNameOrderByScoreDesc(String name); long countByScoreGreaterThan(int score); "
            + "long countByScoreBetween(int low,int high); long countByScoreAfter(int score); long countByScoreBefore(int score); "
            + "List<Rider> findByNameIgnoreCase(String name); long countByNameNotIgnoreCase(String name); "
            // Spring Data: a count may be declared Long, int or Integer, exists Boolean, and
            // an OrderBy property without a direction sorts ascending.
            + "Long countByName(String name); int countByScore(int score); Integer countByActive(Boolean active); "
            + "Boolean existsByName(String name); List<Rider> findByNameOrderByScore(String name); "
            + "List<Rider> findAllByOrderByNameDescScore(); }");
        sources.put("hidden.Check","package hidden; import com.codename1.orm.repository.*; import com.codename1.orm.session.*; public class Check { public static void run(Session s) { "
            + "Riders repo=Repositories.create(Riders.class,s); s.createTables(); s.beginTransaction(); "
            + "Rider a=new Rider(); a.name(\"ann\"); a.score(7); a.active(Boolean.TRUE); a.created(1234L); a.createdBy(\"ops\"); a.revision(3); a.cached(\"changed\"); Place p=new Place(); p.city(\"Haifa\"); p.zip(31000); a.home(p); repo.insert(a); "
            + "Rider b=new Rider(); b.name(\"ann\"); b.score(2); repo.insert(b); Rider c=new Rider(); repo.insert(c); s.commitTransaction(); "
            + "if(!\"anon\".equals(c.name())) throw new AssertionError(\"private @PrePersist \"+c.name()); "
            + "if(a.stamps()!=1 || c.stamps()!=1) throw new AssertionError(\"private inherited @PrePersist \"+a.stamps()); "
            + "if(a.id()==0 || b.id()==0) throw new AssertionError(\"generated id written through the accessor\"); "
            + "s.clear(); Rider back=repo.findById(a.id()); "
            + "if(back==a) throw new AssertionError(\"expected a fresh instance\"); "
            + "if(back.loads()!=1) throw new AssertionError(\"package-private inherited @PostLoad \"+back.loads()); "
            + "if(!\"ann\".equals(back.name()) || back.score()!=7 || !Boolean.TRUE.equals(back.active())) throw new AssertionError(\"own fields \"+back.name()+\" \"+back.score()+\" \"+back.active()); "
            + "if(back.created()!=1234L || !\"ops\".equals(back.createdBy()) || back.revision()!=3) throw new AssertionError(\"inherited fields\"); "
            + "if(back.home()==null || !\"Haifa\".equals(back.home().city()) || back.home().zip()!=31000) throw new AssertionError(\"embedded fields\"); "
            + "if(!\"c\".equals(back.cached()) || !\"k\".equals(back.constant())) throw new AssertionError(\"transient and final fields must not be stored\"); "
            + "java.util.List<Rider> named=repo.findByNameOrderByScoreDesc(\"ann\"); if(named.size()!=2 || named.get(0).score()!=7 || repo.countByScoreGreaterThan(5)!=1) throw new AssertionError(\"derived queries\"); "
            + "if(repo.countByScoreBetween(2,7)!=2 || repo.countByScoreBetween(3,7)!=1 || repo.countByScoreAfter(2)!=1 || repo.countByScoreBefore(7)!=2) throw new AssertionError(\"between/after/before\"); "
            + "if(repo.findByNameIgnoreCase(\"ANN\").size()!=2 || repo.countByNameNotIgnoreCase(\"Ann\")!=1) throw new AssertionError(\"ignore case\"); "
            + "if(!Long.valueOf(2).equals(repo.countByName(\"ann\")) || repo.countByScore(7)!=1 || !Integer.valueOf(1).equals(repo.countByActive(Boolean.TRUE))) throw new AssertionError(\"boxed and int counts\"); "
            + "if(!Boolean.TRUE.equals(repo.existsByName(\"ann\")) || !Boolean.FALSE.equals(repo.existsByName(\"zed\"))) throw new AssertionError(\"Boolean exists\"); "
            + "java.util.List<Rider> asc=repo.findByNameOrderByScore(\"ann\"); if(asc.get(0).score()!=2 || asc.get(1).score()!=7) throw new AssertionError(\"OrderBy defaults to ascending\"); "
            + "java.util.List<Rider> mixed=repo.findAllByOrderByNameDescScore(); if(!\"anon\".equals(mixed.get(0).name()) || mixed.get(1).score()!=2 || mixed.get(2).score()!=7) throw new AssertionError(\"Desc then default Asc \"+mixed.get(0).name()); "
            + "s.beginTransaction(); back.score(9); s.commitTransaction(); if(back.updates()!=1) throw new AssertionError(\"protected @PreUpdate \"+back.updates()); "
            + "s.clear(); if(repo.findById(a.id()).score()!=9) throw new AssertionError(\"update\"); }}");
        JavaSourceCompiler.compile(sources,classes,Arrays.asList(testClassesDir()));
        ProcessorContext ctx=runProcessor(classes,backend ? backendClasspath() : Collections.<String>emptyList());assertFalse(ctx.getErrors().toString(),ctx.hasErrors());
        // The accessors are woven into the class that declares each field, and the
        // fields themselves keep the access the developer gave them.
        java.util.Set<String> riderMethods=methodNames(new File(classes,"hidden/Rider.class"));
        assertTrue(riderMethods.toString(),riderMethods.contains("__cn1OrmGet_name") && riderMethods.contains("__cn1OrmSet_home"));
        assertFalse(riderMethods.toString(),riderMethods.contains("__cn1OrmGet_cached") || riderMethods.contains("__cn1OrmGet_constant"));
        assertTrue(methodNames(new File(classes,"hiddenbase/Audited.class")).contains("__cn1OrmSet_created"));
        assertTrue(riderMethods.toString(),riderMethods.contains("__cn1OrmCall_defaults") && riderMethods.contains("__cn1OrmCall_touched"));
        assertTrue(methodNames(new File(classes,"hiddenbase/Audited.class")).contains("__cn1OrmCall_loaded"));
        assertTrue(methodNames(new File(classes,"hidden/Place.class")).contains("__cn1OrmGet_zip"));
        // A method of the developer's that merely shares the prefix is kept.
        assertTrue(methodNames(new File(classes,"hidden/Place.class")).contains("__cn1OrmCall_mine"));
        java.net.URLClassLoader loader=new java.net.URLClassLoader(new URL[]{classes.toURI().toURL()},getClass().getClassLoader());
        assertTrue(java.lang.reflect.Modifier.isPrivate(loader.loadClass("hidden.Rider").getDeclaredField("name").getModifiers()));
        assertTrue(java.lang.reflect.Modifier.isPrivate(loader.loadClass("hidden.Rider").getDeclaredMethod("defaults").getModifiers()));
        loader.loadClass(backend ? "cn1app.BackendDaoBootstrap" : "cn1app.DaoBootstrap").newInstance();
        com.codename1.backend.orm.EntityManager server=backend ? com.codename1.backend.orm.EntityManager.open(com.codename1.backend.Database.open(":memory:")) : null;
        com.codename1.orm.EntityManager client=backend ? null : com.codename1.orm.EntityManager.open(new com.codename1.impl.javase.SEDatabase(java.sql.DriverManager.getConnection("jdbc:sqlite::memory:")));
        com.codename1.orm.session.Session session=backend ? server.openSession() : client.openSession();
        try { loader.loadClass("hidden.Check").getMethod("run",com.codename1.orm.session.Session.class).invoke(null,session); }
        catch(java.lang.reflect.InvocationTargetException error) { throw new AssertionError((backend?"backend: ":"client: ")+error.getCause(),error.getCause()); }
        finally { session.close();if(server!=null)server.close();if(client!=null)client.close();loader.close(); }
        // A second pass over the same classes, as an incremental build makes, keeps
        // exactly one accessor per field rather than adding another.
        ctx=runProcessor(classes,backend ? backendClasspath() : Collections.<String>emptyList());assertFalse(ctx.getErrors().toString(),ctx.hasErrors());
        assertEquals(riderMethods,methodNames(new File(classes,"hidden/Rider.class")));
    }

    /// A record entity: read through its canonical constructor, never written,
    /// and changed by saving a copy. The session writes a record through and
    /// answers the copy that carries the generated key and version; saving the
    /// stale copy again fails on its version. Records need a JDK that compiles
    /// them, so the test is skipped on JDK 8.
    @Test
    public void recordEntitiesAreSavedAsCopiesOnBothRuntimes() throws Exception {
        org.junit.Assume.assumeTrue("records need JDK 16+", javaFeature() >= 16);
        recordEntities(false);
        recordEntities(true);
    }
    private static int javaFeature() {
        String version=System.getProperty("java.specification.version");
        return version.startsWith("1.") ? Integer.parseInt(version.substring(2)) : Integer.parseInt(version);
    }
    private void recordEntities(boolean backend) throws Exception {
        File classes=tmp.newFolder();
        Map<String,String> sources=new java.util.LinkedHashMap<String,String>();
        sources.put("records.Mood","package records; public enum Mood { CALM, LOUD }");
        sources.put("records.Note","package records; import com.codename1.annotations.*; import com.codename1.annotations.db.*; "
            + "@Entity public record Note(@Id long id, String title, int score, Mood mood, java.util.Date when, @Version long version, @DbTransient String scratch) { "
            + "public Note { if (score < 0) throw new IllegalArgumentException(\"score\"); } }");
        sources.put("records.Tag","package records; import com.codename1.annotations.*; @Entity public record Tag(@Id long id, String name, boolean pinned) { }");
        sources.put("records.Notes","package records; import com.codename1.orm.repository.*; import java.util.List; @Repository(entity=Note.class,key=Long.class) public interface Notes extends CrudRepository<Note,Long> { "
            + "List<Note> findByTitle(String title); }");
        compileEntities(sources,classes);
        ProcessorContext ctx=runProcessor(classes,backend ? backendClasspath() : Collections.<String>emptyList());assertFalse(ctx.getErrors().toString(),ctx.hasErrors());
        // Nothing is woven into a record.
        assertFalse(methodNames(new File(classes,"records/Note.class")).contains("__cn1OrmState"));
        assertTrue(new File(classes,"records/NoteBuilder.class").isFile());
        // The check uses the generated builder, so it compiles after the processor ran.
        Map<String,String> check=new java.util.LinkedHashMap<String,String>();
        check.put("records.Check","package records; import com.codename1.orm.repository.*; import com.codename1.orm.session.*; public class Check { public static void run(Session s) { "
            + "Notes repo=Repositories.create(Notes.class,s); s.createTables(); s.beginTransaction(); "
            + "Note draft=NoteBuilder.create().title(\"a\").score(3).mood(Mood.LOUD).when(new java.util.Date(5000L)).scratch(\"x\").build(); "
            + "Note saved=repo.save(draft); "
            + "if(saved==draft || draft.id()!=0) throw new AssertionError(\"the caller's record must not change\"); "
            + "if(saved.id()==0) throw new AssertionError(\"generated key in the copy\"); "
            + "if(!\"x\".equals(saved.scratch())) throw new AssertionError(\"a copy keeps transient components\"); "
            + "if(!s.contains(saved) || s.contains(draft)) throw new AssertionError(\"the copy is the managed instance\"); "
            + "if(s.find(Note.class,saved.id())!=saved) throw new AssertionError(\"identity map holds the copy\"); "
            + "Note changed=repo.save(NoteBuilder.of(saved).score(5).build()); "
            + "if(changed.version()!=saved.version()+1 || changed.score()!=5) throw new AssertionError(\"version in the copy \"+changed); "
            + "if(s.find(Note.class,saved.id())!=changed) throw new AssertionError(\"identity map follows the newest copy\"); "
            + "s.commitTransaction(); s.clear(); "
            + "Note back=repo.findById(saved.id()); "
            + "if(back.score()!=5 || !\"a\".equals(back.title()) || back.mood()!=Mood.LOUD || back.when().getTime()!=5000L || back.version()!=changed.version() || back.scratch()!=null) throw new AssertionError(\"read back \"+back); "
            + "if(!back.equals(NoteBuilder.of(changed).scratch(null).build())) throw new AssertionError(\"record equality\"); "
            + "if(repo.findByTitle(\"a\").size()!=1) throw new AssertionError(\"derived query\"); "
            + "s.beginTransaction(); boolean stale=false; try { repo.save(saved); } catch(OptimisticLockException expected) { stale=true; } s.rollbackTransaction(); "
            + "if(!stale) throw new AssertionError(\"saving a stale copy must fail on its version\"); "
            + "s.clear(); s.beginTransaction(); Note current=repo.findById(saved.id()); s.refresh(current); repo.delete(s.find(Note.class,saved.id())); s.commitTransaction(); "
            + "s.clear(); if(repo.findById(saved.id())!=null) throw new AssertionError(\"delete\"); }}");
        List<File> classpath=new ArrayList<File>(Arrays.asList(testClassesDir()));classpath.add(classes);
        JavaSourceCompiler.compile(check,classes,classpath,"17");
        java.net.URLClassLoader loader=new java.net.URLClassLoader(new URL[]{classes.toURI().toURL()},getClass().getClassLoader());
        loader.loadClass(backend ? "cn1app.BackendDaoBootstrap" : "cn1app.DaoBootstrap").newInstance();
        com.codename1.backend.orm.EntityManager server=backend ? com.codename1.backend.orm.EntityManager.open(com.codename1.backend.Database.open(":memory:")) : null;
        com.codename1.orm.EntityManager client=backend ? null : com.codename1.orm.EntityManager.open(new com.codename1.impl.javase.SEDatabase(java.sql.DriverManager.getConnection("jdbc:sqlite::memory:")));
        com.codename1.orm.session.Session session=backend ? server.openSession() : client.openSession();
        try {
            loader.loadClass("records.Check").getMethod("run",com.codename1.orm.session.Session.class).invoke(null,session);
            // The plain daos answer the copy too. Both refuse a versioned mapping
            // outright, record or not -- that needs a session -- so this is an
            // unversioned one.
            Class tag=loader.loadClass("records.Tag");
            java.lang.reflect.Constructor make=tag.getConstructors()[0];
            Object fresh=make.newInstance(0L,"t",Boolean.TRUE);
            Object saved,renamed;
            if (backend) {
                com.codename1.backend.orm.Dao dao=server.dao(tag);
                dao.createTable();
                saved=dao.save(fresh);
                long id=((Long)tag.getMethod("id").invoke(saved)).longValue();
                assertTrue(saved.toString(),id!=0);
                assertEquals(saved,dao.findById(Long.valueOf(id)));
                renamed=make.newInstance(Long.valueOf(id),"u",Boolean.FALSE);
                assertTrue(dao.save(renamed)==renamed);
                assertEquals(renamed,dao.findById(Long.valueOf(id)));
                assertEquals(1,dao.findAll().size());
            } else {
                com.codename1.orm.Dao dao=client.dao(tag);
                dao.createTable();
                saved=dao.save(fresh);
                long id=((Long)tag.getMethod("id").invoke(saved)).longValue();
                assertTrue(saved.toString(),id!=0);
                assertEquals(saved,dao.findById(Long.valueOf(id)));
                renamed=make.newInstance(Long.valueOf(id),"u",Boolean.FALSE);
                assertTrue(dao.save(renamed)==renamed);
                assertEquals(renamed,dao.findById(Long.valueOf(id)));
                assertEquals(1,dao.findAll().size());
            }
            assertEquals(0L,((Long)tag.getMethod("id").invoke(fresh)).longValue());
        }
        catch(java.lang.reflect.InvocationTargetException error) { throw new AssertionError((backend?"backend: ":"client: ")+error.getCause(),error.getCause()); }
        finally { session.close();if(server!=null)server.close();if(client!=null)client.close();loader.close(); }
    }

    /// A record entity with a relationship it cannot hold is
    /// refused by name rather than generated into code that cannot compile.
    @Test
    public void recordEntitiesRefuseWhatTheyCannotHoldYet() throws Exception {
        org.junit.Assume.assumeTrue("records need JDK 16+", javaFeature() >= 16);
        File classes=tmp.newFolder();
        Map<String,String> sources=new java.util.LinkedHashMap<String,String>();
        sources.put("refused.Owner","package refused; import com.codename1.annotations.*; @Entity public class Owner { @Id public long id; public Owner() {} }");
        sources.put("refused.Pet","package refused; import com.codename1.annotations.*; import com.codename1.annotations.db.*; "
            + "@Entity public record Pet(@Id long id, @ManyToOne Owner owner, @ManyToOne(fetch=FetchType.LAZY) java.util.Optional<Owner> vet, "
            + "@OneToMany(mappedBy=\"x\") java.util.Map<String,Owner> byName) { }");
        compileEntities(sources,classes);
        ProcessorContext ctx=runProcessor(classes);
        String errors=ctx.getErrors().toString();
        assertTrue(errors,errors.contains("A record's to-one relationship is a Ref<T>, read on first use, or an Optional<T>, read with the row: refused.Pet.owner"));
        assertTrue(errors,errors.contains("An Optional is read with the row; a lazy to-one is a Ref<T>: refused.Pet.vet"));
        assertTrue(errors,errors.contains("A record's to-many relationship is a List or a Set: refused.Pet.byName"));
    }

    /// Relationships of a record: a lazy to-one is a Ref, read on first use and
    /// refused once the session is gone; an eager one is an Optional, read with
    /// the row; a to-many is a session list or set, changed in place. Changing a
    /// to-one is a copy with another Ref, and a target persisted through a
    /// cascade gives its key to the record pointing at it.
    @Test
    public void recordRelationshipsOnBothRuntimes() throws Exception {
        org.junit.Assume.assumeTrue("records need JDK 16+", javaFeature() >= 16);
        recordRelationships(false);
        recordRelationships(true);
    }
    private void recordRelationships(boolean backend) throws Exception {
        File classes=tmp.newFolder();
        Map<String,String> sources=new java.util.LinkedHashMap<String,String>();
        String imports="package shop; import com.codename1.annotations.*; import com.codename1.annotations.db.*; import com.codename1.orm.Ref; import java.util.*; ";
        sources.put("shop.Customer",imports+"@Entity public record Customer(@Id long id, String name) { }");
        sources.put("shop.Purchase",imports+"@Entity public record Purchase(@Id long id, String code, "
            + "@ManyToOne(cascade=CascadeType.PERSIST) Ref<Customer> customer, @ManyToOne Optional<Customer> reviewer, "
            + "@OneToMany(mappedBy=\"purchase\") List<Line> lines, @ElementCollection Set<String> tags, @Version long version) { }");
        sources.put("shop.Line",imports+"@Entity public record Line(@Id long id, String label, @ManyToOne Ref<Purchase> purchase) { }");
        compileEntities(sources,classes);
        ProcessorContext ctx=runProcessor(classes,backend ? backendClasspath() : Collections.<String>emptyList());assertFalse(ctx.getErrors().toString(),ctx.hasErrors());
        Map<String,String> check=new java.util.LinkedHashMap<String,String>();
        check.put("shop.Check","package shop; import com.codename1.orm.Ref; import com.codename1.orm.session.*; import java.util.*; public class Check { "
            + "static void ok(boolean b,String m) { if(!b) throw new AssertionError(m); } "
            + "public static void run(Session s) { s.createTables(); s.beginTransaction(); "
            + "Customer ada=s.merge(CustomerBuilder.create().name(\"Ada\").build()); ok(ada.id()!=0,\"customer key\"); "
            + "Customer draftBob=CustomerBuilder.create().name(\"Bob\").build(); "
            + "Purchase p=s.merge(PurchaseBuilder.create().code(\"p1\").customer(Ref.of(draftBob)).reviewer(Optional.of(ada)).lines(new ArrayList<Line>()).tags(new HashSet<String>(Arrays.asList(\"x\"))).build()); "
            + "ok(p.id()!=0,\"purchase key\"); Object bobId=p.customer().id(); "
            + "ok(bobId!=null && ((Long)bobId).longValue()!=0,\"the cascaded customer's key reaches the ref \"+bobId); "
            + "ok(p.customer().get()!=draftBob && \"Bob\".equals(p.customer().get().name()),\"the ref follows the saved copy\"); "
            + "ok(s.query(Customer.class).list().size()==2,\"the cascaded customer is one row\"); Line line=s.merge(LineBuilder.create().label(\"l1\").purchase(Ref.of(p)).build()); "
            + "s.commitTransaction(); s.clear(); "
            + "Purchase back=s.find(Purchase.class,p.id()); "
            + "ok(!back.customer().isLoaded() && back.customer().isPresent() && bobId.equals(back.customer().id()),\"a lazy ref answers its id without reading \"+back.customer()); "
            + "ok(back.reviewer().isPresent() && \"Ada\".equals(back.reviewer().get().name()),\"an Optional is read with the row\"); "
            + "ok(s.find(Purchase.class,p.id())==back,\"the identity map holds the copy carrying the Optional\"); "
            + "ok(\"Bob\".equals(back.customer().get().name()) && back.customer().isLoaded(),\"a ref reads on first use\"); "
            + "ok(back.lines().size()==1 && \"l1\".equals(back.lines().get(0).label()),\"to-many \"+back.lines()); "
            + "ok(back.lines().get(0).purchase().get()==back,\"back reference resolves to the managed copy\"); "
            + "ok(back.tags().contains(\"x\"),\"element collection\"); "
            // JPQL SIZE over the mappedBy foreign key and the element collection (issue 6310).
            + "Object[] sizes=(Object[])s.createQuery(\"select size(p.lines), size(p.tags) from shop.Purchase p\").list().get(0); "
            + "ok(Long.valueOf(1).equals(sizes[0]) && Long.valueOf(1).equals(sizes[1]),\"SIZE \"+Arrays.asList(sizes)); "
            + "ok(back.customer().equals(Ref.of(s.find(Customer.class,bobId))),\"refs are equal by target\"); "
            + "s.clear(); Purchase cold=s.find(Purchase.class,p.id()); s.clear(); boolean refused=false; "
            + "try { cold.customer().get(); } catch(LazyInitializationException expected) { refused=true; } "
            + "ok(refused,\"a detached unread ref refuses\"); ok(bobId.equals(cold.customer().id()),\"but still knows its id\"); "
            + "s.beginTransaction(); Purchase current=s.find(Purchase.class,p.id()); "
            + "current.tags().add(\"y\"); "
            + "Purchase moved=s.merge(PurchaseBuilder.of(current).customer(Ref.of(s.find(Customer.class,ada.id()))).build()); "
            + "ok(moved.version()==current.version()+1,\"changing a ref is an update \"+moved.version()); "
            + "s.commitTransaction(); s.clear(); "
            + "Purchase last=s.find(Purchase.class,p.id()); "
            + "ok(Long.valueOf(ada.id()).equals(last.customer().id()),\"the new ref is stored\"); "
            + "ok(last.tags().equals(new HashSet<String>(Arrays.asList(\"x\",\"y\"))),\"a session set changes in place \"+last.tags()); "
            + "s.beginTransaction(); boolean stale=false; try { s.merge(cold); } catch(OptimisticLockException expected) { stale=true; } s.rollbackTransaction(); "
            + "ok(stale,\"a detached copy from before the move is stale\"); "
            + "}}");
        List<File> classpath=new ArrayList<File>(Arrays.asList(testClassesDir()));classpath.add(classes);
        JavaSourceCompiler.compile(check,classes,classpath,"17");
        java.net.URLClassLoader loader=new java.net.URLClassLoader(new URL[]{classes.toURI().toURL()},getClass().getClassLoader());
        loader.loadClass(backend ? "cn1app.BackendDaoBootstrap" : "cn1app.DaoBootstrap").newInstance();
        com.codename1.backend.orm.EntityManager server=backend ? com.codename1.backend.orm.EntityManager.open(com.codename1.backend.Database.open(":memory:")) : null;
        com.codename1.orm.EntityManager client=backend ? null : com.codename1.orm.EntityManager.open(new com.codename1.impl.javase.SEDatabase(java.sql.DriverManager.getConnection("jdbc:sqlite::memory:")));
        com.codename1.orm.session.Session session=backend ? server.openSession() : client.openSession();
        try {
            loader.loadClass("shop.Check").getMethod("run",com.codename1.orm.session.Session.class).invoke(null,session);
        }
        catch(java.lang.reflect.InvocationTargetException error) { throw new AssertionError((backend?"backend: ":"client: ")+error.getCause(),error.getCause()); }
        finally { session.close();if(server!=null)server.close();if(client!=null)client.close();loader.close(); }
    }

    /// A value embedded in a record is a record too, read with its columns and
    /// changed with the entity's copy. A value whose columns are all null reads
    /// back as null, nested ones included, and an embedded value that is not a
    /// record is refused by name, as is a record embedded in a class.
    @Test
    public void recordEmbeddedValuesOnBothRuntimes() throws Exception {
        org.junit.Assume.assumeTrue("records need JDK 16+", javaFeature() >= 16);
        recordEmbedded(false);
        recordEmbedded(true);
    }
    private void recordEmbedded(boolean backend) throws Exception {
        File classes=tmp.newFolder();
        Map<String,String> sources=new java.util.LinkedHashMap<String,String>();
        String imports="package place; import com.codename1.annotations.*; import com.codename1.annotations.db.*; ";
        sources.put("place.Geo",imports+"@Embeddable public record Geo(double lat, double lng) { }");
        sources.put("place.Address",imports+"@Embeddable public record Address(String street, String city, @Embedded Geo geo) { }");
        sources.put("place.Venue",imports+"@Entity public record Venue(@Id long id, String name, @Embedded Address home, @Embedded Address billing, @Version long version) { }");
        compileEntities(sources,classes);
        ProcessorContext ctx=runProcessor(classes,backend ? backendClasspath() : Collections.<String>emptyList());assertFalse(ctx.getErrors().toString(),ctx.hasErrors());
        Map<String,String> check=new java.util.LinkedHashMap<String,String>();
        check.put("place.Check","package place; import com.codename1.orm.session.*; public class Check { "
            + "static void ok(boolean b,String m) { if(!b) throw new AssertionError(m); } "
            + "public static void run(Session s) { s.createTables(); s.beginTransaction(); "
            + "Address home=new Address(\"1 Main\",\"Springfield\",new Geo(1.5,2.5)); "
            + "Venue v=s.merge(VenueBuilder.create().name(\"hall\").home(home).build()); "
            + "ok(v.id()!=0 && home.equals(v.home()) && v.billing()==null,\"saved copy \"+v); "
            + "s.commitTransaction(); s.clear(); "
            + "Venue back=s.find(Venue.class,v.id()); "
            + "ok(home.equals(back.home()),\"embedded read back \"+back); ok(back.billing()==null,\"all-null columns read as null \"+back); "
            + "s.beginTransaction(); Venue moved=s.merge(VenueBuilder.of(back).billing(new Address(\"PO 7\",null,null)).home(new Address(\"2 Elm\",\"Springfield\",new Geo(1.5,2.5))).build()); "
            + "ok(moved.version()==back.version()+1,\"changing an embedded value is an update\"); "
            + "ok(\"1 Main\".equals(back.home().street()),\"the old copy keeps its value\"); "
            + "s.commitTransaction(); s.clear(); "
            + "Venue last=s.find(Venue.class,v.id()); "
            + "ok(\"2 Elm\".equals(last.home().street()) && last.home().geo().lng()==2.5,\"new value stored \"+last); "
            + "ok(\"PO 7\".equals(last.billing().street()) && last.billing().city()==null && last.billing().geo()==null,\"nested null \"+last.billing()); "
            + "ok(s.query(Venue.class).eq(\"home.city\",\"Springfield\").list().size()==1,\"query by an embedded path\"); "
            + "s.beginTransaction(); s.merge(VenueBuilder.of(last).home(null).build()); s.commitTransaction(); s.clear(); "
            + "ok(s.find(Venue.class,v.id()).home()==null,\"an embedded value set to null\"); "
            + "s.beginTransaction(); boolean stale=false; try { s.merge(back); } catch(OptimisticLockException expected) { stale=true; } s.rollbackTransaction(); "
            + "ok(stale,\"a stale copy fails on its version\"); "
            + "}}");
        List<File> classpath=new ArrayList<File>(Arrays.asList(testClassesDir()));classpath.add(classes);
        JavaSourceCompiler.compile(check,classes,classpath,"17");
        java.net.URLClassLoader loader=new java.net.URLClassLoader(new URL[]{classes.toURI().toURL()},getClass().getClassLoader());
        loader.loadClass(backend ? "cn1app.BackendDaoBootstrap" : "cn1app.DaoBootstrap").newInstance();
        com.codename1.backend.orm.EntityManager server=backend ? com.codename1.backend.orm.EntityManager.open(com.codename1.backend.Database.open(":memory:")) : null;
        com.codename1.orm.EntityManager client=backend ? null : com.codename1.orm.EntityManager.open(new com.codename1.impl.javase.SEDatabase(java.sql.DriverManager.getConnection("jdbc:sqlite::memory:")));
        com.codename1.orm.session.Session session=backend ? server.openSession() : client.openSession();
        try {
            loader.loadClass("place.Check").getMethod("run",com.codename1.orm.session.Session.class).invoke(null,session);
        }
        catch(java.lang.reflect.InvocationTargetException error) { throw new AssertionError((backend?"backend: ":"client: ")+error.getCause(),error.getCause()); }
        finally { session.close();if(server!=null)server.close();if(client!=null)client.close();loader.close(); }
        if (backend) return;
        File refused=tmp.newFolder();
        Map<String,String> wrong=new java.util.LinkedHashMap<String,String>();
        wrong.put("wrong.Mutable",imports.replace("place","wrong")+"@Embeddable public class Mutable { public String a; public Mutable() {} }");
        wrong.put("wrong.Fixed",imports.replace("place","wrong")+"@Embeddable public record Fixed(String b) { }");
        wrong.put("wrong.Rec",imports.replace("place","wrong")+"@Entity public record Rec(@Id long id, @Embedded Mutable m) { }");
        wrong.put("wrong.Cls",imports.replace("place","wrong")+"@Entity public class Cls { @Id public long id; @Embedded public Fixed f; public Cls() {} }");
        compileEntities(wrong,refused);
        String errors=runProcessor(refused).getErrors().toString();
        assertTrue(errors,errors.contains("An embedded value in a record entity is an @Embeddable record: m"));
        assertTrue(errors,errors.contains("An @Embeddable record is held by a record entity: f"));
    }

    /// What the guide says of records beyond the main paths: the inverse side of
    /// a one-to-one as a Ref reads its target on first use, since the row stores
    /// no key for it, and refuses once detached; persist hands the keyed copy to
    /// the identity map; Ref.empty and Optional.empty clear a foreign key; field
    /// annotations work on components; embedded columns are named by path.
    @Test
    public void recordCornersOnBothRuntimes() throws Exception {
        org.junit.Assume.assumeTrue("records need JDK 16+", javaFeature() >= 16);
        recordCorners(false);
        recordCorners(true);
    }
    private void recordCorners(boolean backend) throws Exception {
        File classes=tmp.newFolder();
        Map<String,String> sources=new java.util.LinkedHashMap<String,String>();
        String imports="package corner; import com.codename1.annotations.*; import com.codename1.annotations.db.*; import com.codename1.orm.Ref; import java.util.*; ";
        sources.put("corner.Code",imports+"public record Code(String text) { }");
        sources.put("corner.CodeConverter",imports+"public class CodeConverter implements com.codename1.orm.session.AttributeConverter<Code,String> { public CodeConverter() {} "
            + "public String toDatabase(Code c) { return c == null ? null : c.text(); } public Code fromDatabase(String v) { return v == null ? null : new Code(v); } }");
        sources.put("corner.Pin",imports+"@Embeddable public record Pin(double lat, double lng) { }");
        sources.put("corner.User",imports+"@Entity(table=\"people\") public record User(@Id long id, @Column(name=\"handle\") String name, "
            + "@Temporal(TemporalType.DATE) java.util.Date born, @Convert(converter=CodeConverter.class, storageType=String.class) Code code, "
            + "@Embedded Pin spot, @OneToOne(mappedBy=\"user\") Ref<Profile> profile, @ManyToOne Ref<User> mentor, @ManyToOne Optional<User> buddy) { }");
        sources.put("corner.Profile",imports+"@Entity public record Profile(@Id long id, String bio, @OneToOne Ref<User> user) { }");
        compileEntities(sources,classes);
        ProcessorContext ctx=runProcessor(classes,backend ? backendClasspath() : Collections.<String>emptyList());assertFalse(ctx.getErrors().toString(),ctx.hasErrors());
        Map<String,String> check=new java.util.LinkedHashMap<String,String>();
        check.put("corner.Check",imports+"import com.codename1.orm.session.*; public class Check { "
            + "static void ok(boolean b,String m) { if(!b) throw new AssertionError(m); } "
            + "public static void run(Session s) { s.createTables(); s.beginTransaction(); "
            + "User mentor=s.merge(UserBuilder.create().name(\"m\").build()); "
            + "User draft=UserBuilder.create().name(\"u\").born(new Date(86400000L*3)).code(new Code(\"C7\")).spot(new Pin(1.5,2.5)).mentor(Ref.of(mentor)).buddy(Optional.of(mentor)).build(); "
            + "s.persist(draft); s.flush(); "
            + "ok(draft.id()==0 && !s.contains(draft),\"persist leaves the caller's record alone\"); "
            + "List<User> named=s.query(User.class).eq(\"name\",\"u\").list(); ok(named.size()==1 && named.get(0).id()!=0 && s.contains(named.get(0)),\"persist manages the keyed copy \"+named); "
            + "User u=named.get(0); s.merge(ProfileBuilder.create().bio(\"b\").user(Ref.of(u)).build()); "
            + "s.commitTransaction(); s.clear(); "
            + "User back=s.find(User.class,u.id()); "
            + "ok(\"u\".equals(back.name()) && \"C7\".equals(back.code().text()) && back.born().getTime()==86400000L*3 && back.spot().lng()==2.5,\"component annotations \"+back); "
            + "ok(!back.profile().isLoaded(),\"the inverse side is unread \"+back.profile()); "
            + "ok(back.profile().isPresent() && back.profile().isLoaded() && \"b\".equals(back.profile().get().bio()),\"the inverse side reads on first use\"); "
            + "ok(s.createNativeQuery(\"SELECT handle FROM people WHERE spot_lat = 1.5 AND spot_lng = 2.5\",String.class).list().size()==1,\"columns named by @Column and by path\"); "
            + "s.clear(); User cold=s.find(User.class,u.id()); s.clear(); boolean refused=false; "
            + "try { cold.profile().id(); } catch(LazyInitializationException expected) { refused=true; } ok(refused,\"a detached unread inverse side refuses\"); "
            + "s.beginTransaction(); User current=s.find(User.class,u.id()); "
            + "s.merge(UserBuilder.of(current).mentor(Ref.empty()).buddy(Optional.empty()).build()); s.commitTransaction(); s.clear(); "
            + "User cleared=s.find(User.class,u.id()); "
            + "ok(!cleared.mentor().isPresent() && cleared.mentor().id()==null && !cleared.buddy().isPresent(),\"empty holders clear the keys \"+cleared); "
            + "User lone=s.find(User.class,mentor.id()); ok(!lone.profile().isPresent() && lone.profile().get()==null,\"an inverse side with no row is empty\"); "
            + "}}");
        List<File> classpath=new ArrayList<File>(Arrays.asList(testClassesDir()));classpath.add(classes);
        JavaSourceCompiler.compile(check,classes,classpath,"17");
        java.net.URLClassLoader loader=new java.net.URLClassLoader(new URL[]{classes.toURI().toURL()},getClass().getClassLoader());
        loader.loadClass(backend ? "cn1app.BackendDaoBootstrap" : "cn1app.DaoBootstrap").newInstance();
        com.codename1.backend.orm.EntityManager server=backend ? com.codename1.backend.orm.EntityManager.open(com.codename1.backend.Database.open(":memory:")) : null;
        com.codename1.orm.EntityManager client=backend ? null : com.codename1.orm.EntityManager.open(new com.codename1.impl.javase.SEDatabase(java.sql.DriverManager.getConnection("jdbc:sqlite::memory:")));
        com.codename1.orm.session.Session session=backend ? server.openSession() : client.openSession();
        try {
            loader.loadClass("corner.Check").getMethod("run",com.codename1.orm.session.Session.class).invoke(null,session);
        }
        catch(java.lang.reflect.InvocationTargetException error) { throw new AssertionError((backend?"backend: ":"client: ")+error.getCause(),error.getCause()); }
        finally { session.close();if(server!=null)server.close();if(client!=null)client.close();loader.close(); }
    }

    /// Inverse one-to-one refs and nested embedded records under pressure: an
    /// eager inverse side, owners that are classes, copies that replace the
    /// owner, targets moved or removed in the same transaction, a detached
    /// unread inverse side in a set, and plain Daos with embedded records.
    @Test
    public void recordInverseRefsAndNestedValuesOnBothRuntimes() throws Exception {
        org.junit.Assume.assumeTrue("records need JDK 16+", javaFeature() >= 16);
        StringBuilder out=new StringBuilder();
        inverseRefs(false,out);
        inverseRefs(true,out);
        assertTrue(out.toString(),out.length()==0);
    }
    private void inverseRefs(boolean backend,StringBuilder out) throws Exception {
        File classes=tmp.newFolder();
        Map<String,String> sources=new java.util.LinkedHashMap<String,String>();
        String imports="package rt; import com.codename1.annotations.*; import com.codename1.annotations.db.*; import com.codename1.orm.Ref; import java.util.*; ";
        sources.put("rt.Inner",imports+"@Embeddable public record Inner(String a, Integer n) { }");
        sources.put("rt.Mid",imports+"@Embeddable public record Mid(String b, @Embedded Inner in) { }");
        sources.put("rt.User",imports+"@Entity(table=\"rt_user\") public record User(@Id long id, String name, @OneToOne(mappedBy=\"user\") Ref<Profile> profile, @OneToOne(mappedBy=\"user\",fetch=FetchType.EAGER) Ref<Badge> badge, @OneToOne(mappedBy=\"owner\") Ref<Note> note, @Embedded Mid mid) { }");
        sources.put("rt.Profile",imports+"@Entity(table=\"rt_profile\") public record Profile(@Id long id, String bio, @OneToOne Ref<User> user) { }");
        sources.put("rt.Badge",imports+"@Entity(table=\"rt_badge\") public record Badge(@Id long id, String label, @OneToOne Ref<User> user) { }");
        sources.put("rt.Note",imports+"@Entity(table=\"rt_note\") public class Note { @Id public long id; public String text; @OneToOne public User owner; }");
        sources.put("rt.Tag",imports+"@Entity(table=\"rt_tag\") public record Tag(@Id long id, String name, @Embedded Mid mid) { }");
        compileEntities(sources,classes);
        ProcessorContext ctx=runProcessor(classes,backend ? backendClasspath() : Collections.<String>emptyList());assertFalse(ctx.getErrors().toString(),ctx.hasErrors());
        Map<String,String> check=new java.util.LinkedHashMap<String,String>();
        check.put("rt.Check",imports+"import com.codename1.orm.session.*; public class Check { "
            + "static StringBuilder f=new StringBuilder(); static void ok(boolean b,String m) { if(!b) f.append(m).append(\"; \"); } "
            + "interface R { void run() throws Exception; } static void t(String n,R r) { try { r.run(); } catch(Throwable e) { f.append(n).append(\" threw \").append(e).append(\"; \"); } } "
            + "public static String run(Session s) { f.setLength(0); s.createTables(); s.beginTransaction(); "
            + "User u=s.merge(UserBuilder.create().name(\"u\").mid(new Mid(\"m\",null)).build()); final long uid=u.id(); "
            + "Profile p=s.merge(ProfileBuilder.create().bio(\"b\").user(Ref.of(u)).build()); s.merge(BadgeBuilder.create().label(\"L\").user(Ref.of(u)).build()); "
            + "Note n=new Note(); n.text=\"t\"; n.owner=u; s.persist(n); s.commitTransaction(); s.clear(); "
            + "t(\"eager\",()->{ User b=s.find(User.class,uid); ok(b.badge().isLoaded() && b.badge().isPresent() && \"L\".equals(b.badge().get().label()),\"eager inverse \"+b.badge()); }); s.clear(); "
            + "t(\"classOwner\",()->{ User b=s.find(User.class,uid); ok(b.note().isPresent() && \"t\".equals(b.note().get().text),\"class owner inverse \"+b.note()); }); s.clear(); "
            + "t(\"toString\",()->{ User b=s.find(User.class,uid); String x=b.profile().toString()+b.toString(); ok(!b.profile().isLoaded(),\"toString loaded \"+x); }); s.clear(); "
            + "t(\"hash\",()->{ User b=s.find(User.class,uid); Ref<Profile> r1=b.profile(); User c=s.find(User.class,uid); Ref<Profile> r2=c.profile(); Set<Ref<Profile>> set=new HashSet<>(); set.add(r1); ok(set.contains(r2) && r1.equals(r2) && r1.hashCode()==r2.hashCode(),\"hash/equals \"+r1+\" \"+r2); ok(set.contains(r1),\"self contains\"); }); s.clear(); "
            + "t(\"detachedHash\",()->{ User b=s.find(User.class,uid); s.clear(); Set<User> set=new HashSet<>(); set.add(b); ok(set.contains(b) && b.equals(b),\"detached record in a set\"); }); s.clear(); "
            + "t(\"rebind\",()->{ s.beginTransaction(); User old=s.find(User.class,uid); User nu=s.merge(UserBuilder.of(old).name(\"v\").build()); s.commitTransaction(); ok(nu.profile().isPresent() && \"b\".equals(nu.profile().get().bio()),\"new copy inverse \"+nu.profile()); ok(old.profile().isPresent() && \"b\".equals(old.profile().get().bio()),\"old copy inverse \"+old.profile()); }); s.clear(); "
            + "t(\"userRef\",()->{ s.beginTransaction(); User cur=s.find(User.class,uid); Profile other=s.merge(ProfileBuilder.create().bio(\"o\").build()); User nu=s.merge(UserBuilder.of(cur).profile(Ref.of(other)).build()); s.commitTransaction(); s.clear(); User b=s.find(User.class,uid); ok(\"b\".equals(b.profile().get().bio()),\"user Ref.of on inverse changed db \"+b.profile().get()); }); s.clear(); "
            + "t(\"removeSameTx\",()->{ s.beginTransaction(); User b=s.find(User.class,uid); Profile pr=s.find(Profile.class,p.id()); s.remove(pr); s.flush(); ok(!b.profile().isPresent(),\"removed target still present \"+b.profile()); s.rollbackTransaction(); }); s.clear(); "
            + "t(\"retarget\",()->{ s.beginTransaction(); User b=s.find(User.class,uid); User w=s.merge(UserBuilder.create().name(\"w\").build()); Profile pr=s.find(Profile.class,p.id()); s.merge(ProfileBuilder.of(pr).user(Ref.of(w)).build()); s.flush(); ok(!b.profile().isPresent(),\"retargeted target still present \"+b.profile()); s.rollbackTransaction(); }); s.clear(); "
            + "t(\"nestedNull\",()->{ User b=s.find(User.class,uid); ok(b.mid()!=null && \"m\".equals(b.mid().b()) && (b.mid().in()==null || b.mid().in().a()==null),\"nested embedded \"+b.mid()); }); s.clear(); "
            + "t(\"nestedAllNull\",()->{ s.beginTransaction(); User z=s.merge(UserBuilder.create().name(\"z\").mid(new Mid(null,new Inner(\"deep\",3))).build()); s.commitTransaction(); s.clear(); User b=s.find(User.class,z.id()); ok(b.mid()!=null && b.mid().in()!=null && \"deep\".equals(b.mid().in().a()) && b.mid().in().n()==3,\"deep embedded with null middle field \"+b.mid()); }); s.clear(); "
            + "return f.toString(); }}");
        List<File> classpath=new ArrayList<File>(Arrays.asList(testClassesDir()));classpath.add(classes);
        JavaSourceCompiler.compile(check,classes,classpath,"17");
        java.net.URLClassLoader loader=new java.net.URLClassLoader(new URL[]{classes.toURI().toURL()},getClass().getClassLoader());
        loader.loadClass(backend ? "cn1app.BackendDaoBootstrap" : "cn1app.DaoBootstrap").newInstance();
        com.codename1.backend.orm.EntityManager server=backend ? com.codename1.backend.orm.EntityManager.open(com.codename1.backend.Database.open(":memory:")) : null;
        com.codename1.orm.EntityManager client=backend ? null : com.codename1.orm.EntityManager.open(new com.codename1.impl.javase.SEDatabase(java.sql.DriverManager.getConnection("jdbc:sqlite::memory:")));
        com.codename1.orm.session.Session session=backend ? server.openSession() : client.openSession();
        String tag=backend?"backend: ":"client: ";
        try {
            String r=(String)loader.loadClass("rt.Check").getMethod("run",com.codename1.orm.session.Session.class).invoke(null,session);
            if(r.length()>0) out.append(tag).append(r).append('\n');
            Class tg=loader.loadClass("rt.Tag");
            // An embedded value needs a session, for a record as for a class.
            boolean refused=false;
            try { if(backend) server.dao(tg); else client.dao(tg); }
            catch(IllegalStateException expected) { refused=true; }
            if(!refused) out.append(tag+"the plain dao must refuse an embedded mapping\n");
        }
        catch(java.lang.reflect.InvocationTargetException error) { out.append(tag+error.getCause()+"\n"); }
        finally { session.close();if(server!=null)server.close();if(client!=null)client.close();loader.close(); }
    }

    /// A merged record copy that replaces a relationship the managed record
    /// never read: the stored targets are read first, so an orphan on the
    /// inverse side of a one-to-one is deleted and the join rows of a replaced
    /// many-to-many set are unlinked.
    @Test
    public void recordReplacedUnreadRelationsOnBothRuntimes() throws Exception {
        org.junit.Assume.assumeTrue("records need JDK 16+", javaFeature() >= 16);
        StringBuilder out=new StringBuilder();
        replacedUnread(false,out); replacedUnread(true,out);
        assertTrue(out.toString(),out.length()==0);
    }
    private void replacedUnread(boolean backend,StringBuilder out) throws Exception {
        File classes=tmp.newFolder();
        Map<String,String> sources=new java.util.LinkedHashMap<String,String>();
        String imports="package rt; import com.codename1.annotations.*; import com.codename1.annotations.db.*; import com.codename1.orm.Ref; import java.util.*; ";
        sources.put("rt.User",imports+"@Entity(table=\"pc_user\") public record User(@Id long id, String name, @OneToOne(mappedBy=\"user\",cascade=CascadeType.REMOVE) Ref<Profile> profile) { }");
        sources.put("rt.Profile",imports+"@Entity(table=\"pc_profile\") public record Profile(@Id long id, String bio, @OneToOne Ref<User> user) { }");
        sources.put("rt.Owner",imports+"@Entity(table=\"pc_owner\") public record Owner(@Id long id, String name, @OneToOne(mappedBy=\"owner\",orphanRemoval=true) Ref<Pet> pet) { }");
        sources.put("rt.Pet",imports+"@Entity(table=\"pc_pet\") public record Pet(@Id long id, String bio, @OneToOne Ref<Owner> owner) { }");
        sources.put("rt.Club",imports+"@Entity(table=\"pc_club\") public record Club(@Id long id, String name, @ManyToMany Set<Pet> members) { }");
        compileEntities(sources,classes);
        ProcessorContext ctx=runProcessor(classes,backend ? backendClasspath() : Collections.<String>emptyList());assertFalse(ctx.getErrors().toString(),ctx.hasErrors());
        Map<String,String> check=new java.util.LinkedHashMap<String,String>();
        check.put("rt.Check",imports+"import com.codename1.orm.session.*; public class Check { "
            + "static StringBuilder f=new StringBuilder(); static void ok(boolean b,String m) { if(!b) f.append(m).append(\"; \"); } "
            + "interface R { void run() throws Exception; } static void t(String n,R r) { try { r.run(); } catch(Throwable e) { f.append(n).append(\" threw \").append(e).append(\"; \"); } } "
            + "public static String run(Session s) { f.setLength(0); s.createTables(); "
            + "t(\"orphan\",()->{ s.beginTransaction(); Owner u=s.merge(OwnerBuilder.create().name(\"u\").build()); Pet p=s.merge(PetBuilder.create().bio(\"b\").owner(Ref.of(u)).build()); s.commitTransaction(); s.clear(); s.beginTransaction(); Owner c=s.find(Owner.class,u.id()); s.merge(OwnerBuilder.of(c).pet(Ref.<Pet>empty()).build()); s.commitTransaction(); s.clear(); ok(s.find(Pet.class,p.id())==null,\"orphanRemoval on inverse Ref ignored Ref.empty()\"); }); s.clear(); "
            + "t(\"m2m\",()->{ s.beginTransaction(); Pet a=s.merge(PetBuilder.create().bio(\"a\").build()); Pet b=s.merge(PetBuilder.create().bio(\"z\").build()); "
            + "Club c=s.merge(ClubBuilder.create().name(\"c\").members(new HashSet<Pet>(Arrays.asList(a,b))).build()); s.commitTransaction(); s.clear(); "
            + "s.beginTransaction(); Club cold=s.find(Club.class,c.id()); Pet keep=s.find(Pet.class,a.id()); "
            + "s.merge(ClubBuilder.of(cold).members(new HashSet<Pet>(Collections.singleton(keep))).build()); s.commitTransaction(); s.clear(); "
            + "Set<Pet> now=s.find(Club.class,c.id()).members(); ok(now.size()==1 && \"a\".equals(now.iterator().next().bio()),\"replaced unread set \"+now); }); "
            + "return f.toString(); }}");
        List<File> classpath=new ArrayList<File>(Arrays.asList(testClassesDir()));classpath.add(classes);
        JavaSourceCompiler.compile(check,classes,classpath,"17");
        java.net.URLClassLoader loader=new java.net.URLClassLoader(new URL[]{classes.toURI().toURL()},getClass().getClassLoader());
        loader.loadClass(backend ? "cn1app.BackendDaoBootstrap" : "cn1app.DaoBootstrap").newInstance();
        com.codename1.backend.orm.EntityManager server=backend ? com.codename1.backend.orm.EntityManager.open(com.codename1.backend.Database.open(":memory:")) : null;
        com.codename1.orm.EntityManager client=backend ? null : com.codename1.orm.EntityManager.open(new com.codename1.impl.javase.SEDatabase(java.sql.DriverManager.getConnection("jdbc:sqlite::memory:")));
        com.codename1.orm.session.Session session=backend ? server.openSession() : client.openSession();
        String tag=backend?"backend: ":"client: ";
        try {
            String r=(String)loader.loadClass("rt.Check").getMethod("run",com.codename1.orm.session.Session.class).invoke(null,session);
            if(r.length()>0) out.append(tag).append(r).append('\n');
        }
        catch(java.lang.reflect.InvocationTargetException error) { out.append(tag+error.getCause()+"\n"); }
        finally { session.close();if(server!=null)server.close();if(client!=null)client.close();loader.close(); }
    }

    /// Compiles entity sources the way an application's javac does, with the
    /// Codename One annotation processor writing each record entity's builder.
    private static void compileEntities(Map<String,String> sources,File out) throws Exception {
        javax.tools.JavaCompiler javac=javax.tools.ToolProvider.getSystemJavaCompiler();
        javax.tools.DiagnosticCollector<javax.tools.JavaFileObject> diags=new javax.tools.DiagnosticCollector<javax.tools.JavaFileObject>();
        javax.tools.StandardJavaFileManager fm=javac.getStandardFileManager(diags,java.util.Locale.ROOT,java.nio.charset.StandardCharsets.UTF_8);
        try {
            List<File> cp=new ArrayList<File>();
            String surefire=System.getProperty("surefire.test.class.path");
            for(String e:(surefire!=null && surefire.length()>0?surefire:System.getProperty("java.class.path")).split(File.pathSeparator)) cp.add(new File(e));
            cp.add(testClassesDir());
            fm.setLocation(javax.tools.StandardLocation.CLASS_PATH,cp);
            fm.setLocation(javax.tools.StandardLocation.CLASS_OUTPUT,Collections.singletonList(out));
            File generated=new File(out.getParentFile(),out.getName()+"-generated");generated.mkdirs();
            fm.setLocation(javax.tools.StandardLocation.SOURCE_OUTPUT,Collections.singletonList(generated));
            List<javax.tools.JavaFileObject> units=new ArrayList<javax.tools.JavaFileObject>();
            for(final Map.Entry<String,String> e:sources.entrySet()) units.add(new javax.tools.SimpleJavaFileObject(java.net.URI.create("string:///"+e.getKey().replace('.','/')+".java"),javax.tools.JavaFileObject.Kind.SOURCE) {
                @Override public CharSequence getCharContent(boolean ignore) { return e.getValue(); } });
            javax.tools.JavaCompiler.CompilationTask task=javac.getTask(null,fm,diags,Arrays.asList("-Xlint:none","--release","17"),null,units);
            task.setProcessors(Collections.singletonList(new com.codename1.annotations.processing.RecordBuilderProcessor()));
            if(!task.call()) throw new java.io.IOException("Compilation failed: "+diags.getDiagnostics());
        } finally { fm.close(); }
    }

    /// A copy of a found record that keeps its unread `Ref` shares that holder
    /// with the original, and an embedded record component may be named like a
    /// method of the generated stand-ins.
    @Test
    public void recordSharedHoldersAndStandInNamesOnBothRuntimes() throws Exception {
        org.junit.Assume.assumeTrue("records need JDK 16+", javaFeature() >= 16);
        StringBuilder out=new StringBuilder();
        sharedHolders(false,out); sharedHolders(true,out);
        assertTrue(out.toString(),out.length()==0);
    }
    private void sharedHolders(boolean backend,StringBuilder out) throws Exception {
        File classes=tmp.newFolder();
        Map<String,String> sources=new java.util.LinkedHashMap<String,String>();
        String imports="package sh; import com.codename1.annotations.*; import com.codename1.annotations.db.*; import com.codename1.orm.Ref; import java.util.*; ";
        // A type-use annotation, which javac 17 prints in front of a qualified name.
        sources.put("sh.N","package sh; @java.lang.annotation.Target(java.lang.annotation.ElementType.TYPE_USE) public @interface N { }");
        sources.put("sh.Buyer",imports+"@Entity(table=\"sh_buyer\") public record Buyer(@Id long id, java.lang.@N String name) { }");
        sources.put("sh.Spot",imports+"@Embeddable public record Spot(double lat, String of) { }");
        sources.put("sh.Place",imports+"@Embeddable public record Place(String city, @Embedded Spot build) { }");
        sources.put("sh.Order",imports+"@Entity(table=\"sh_order\") public record Order(@Id long id, String note, @ManyToOne Ref<Buyer> buyer, @Embedded Place build, @OneToOne(mappedBy=\"order\") Ref<Memo> memo) { }");
        sources.put("sh.Memo",imports+"@Entity(table=\"sh_memo\") public record Memo(@Id long id, String text, @OneToOne Ref<Order> order) { }");
        // Compiled in the same pass as the entities, as application code is.
        sources.put("sh.Use",imports+"class Use { static Buyer named(String n) { return BuyerBuilder.create().name(n).build(); } }");
        compileEntities(sources,classes);
        ProcessorContext ctx=runProcessor(classes,backend ? backendClasspath() : Collections.<String>emptyList());assertFalse(ctx.getErrors().toString(),ctx.hasErrors());
        Map<String,String> check=new java.util.LinkedHashMap<String,String>();
        check.put("sh.Check",imports+"import com.codename1.orm.session.*; public class Check { "
            + "static StringBuilder f=new StringBuilder(); static void ok(boolean b,String m) { if(!b) f.append(m).append(\"; \"); } "
            + "interface R { void run() throws Exception; } static void t(String n,R r) { try { r.run(); } catch(Throwable e) { f.append(n).append(\" threw \").append(e).append(\"; \"); } } "
            + "public static String run(Session s) { f.setLength(0); s.createTables(); "
            + "t(\"copy\",()->{ s.beginTransaction(); Buyer b=s.merge(BuyerBuilder.create().name(\"b\").build()); "
            + "Order o=s.merge(OrderBuilder.create().note(\"n\").buyer(Ref.of(b)).build(new Place(\"c\",new Spot(1.5,\"x\"))).build()); s.commitTransaction(); s.clear(); "
            + "s.beginTransaction(); Order found=s.find(Order.class,o.id()); Order dup=s.merge(OrderBuilder.of(found).id(0).note(\"d\").build()); s.commitTransaction(); "
            + "ok(found.buyer().isPresent() && Long.valueOf(b.id()).equals(found.buyer().id()),\"original lost its ref \"+found.buyer()); s.clear(); "
            + "Order back=s.find(Order.class,dup.id()); ok(back!=null && back.buyer().isPresent() && Long.valueOf(b.id()).equals(back.buyer().id()),\"copy saved without its key\"); "
            + "Order first=s.find(Order.class,o.id()); ok(first.build()!=null && \"c\".equals(first.build().city()) && first.build().build().lat()==1.5 && \"x\".equals(first.build().build().of()),\"embedded build \"+first.build()); }); "
            + "t(\"detached inverse\",()->{ s.beginTransaction(); Order o=s.merge(OrderBuilder.create().note(\"i\").build()); s.merge(MemoBuilder.create().text(\"m\").order(Ref.of(o)).build()); s.commitTransaction(); s.clear(); "
            + "Order found=s.find(Order.class,o.id()); s.clear(); s.beginTransaction(); Order dup=s.merge(OrderBuilder.of(found).id(0).build()); s.commitTransaction(); s.clear(); "
            + "ok(!s.find(Order.class,dup.id()).memo().isPresent(),\"new copy took the original's inverse\"); ok(s.find(Order.class,o.id()).memo().isPresent(),\"original lost its inverse\"); }); "
            + "t(\"draft across transactions\",()->{ s.beginTransaction(); Buyer draft=BuyerBuilder.create().name(\"late\").build(); s.persist(draft); s.commitTransaction(); "
            + "s.beginTransaction(); Order o=s.merge(OrderBuilder.create().note(\"t\").buyer(Ref.of(draft)).build()); s.commitTransaction(); s.clear(); "
            + "Order back=s.find(Order.class,o.id()); Long n=s.createNativeQuery(\"SELECT COUNT(*) FROM sh_buyer WHERE name='late'\",Long.class).first(); "
            + "ok(back.buyer().isPresent() && n.longValue()==1,\"draft from an earlier transaction: \"+back.buyer()+\" rows \"+n); }); "
            + "return f.toString(); }}");
        List<File> classpath=new ArrayList<File>(Arrays.asList(testClassesDir()));classpath.add(classes);
        JavaSourceCompiler.compile(check,classes,classpath,"17");
        java.net.URLClassLoader loader=new java.net.URLClassLoader(new URL[]{classes.toURI().toURL()},getClass().getClassLoader());
        loader.loadClass(backend ? "cn1app.BackendDaoBootstrap" : "cn1app.DaoBootstrap").newInstance();
        com.codename1.backend.orm.EntityManager server=backend ? com.codename1.backend.orm.EntityManager.open(com.codename1.backend.Database.open(":memory:")) : null;
        com.codename1.orm.EntityManager client=backend ? null : com.codename1.orm.EntityManager.open(new com.codename1.impl.javase.SEDatabase(java.sql.DriverManager.getConnection("jdbc:sqlite::memory:")));
        com.codename1.orm.session.Session session=backend ? server.openSession() : client.openSession();
        String tag=backend?"backend: ":"client: ";
        try {
            String r=(String)loader.loadClass("sh.Check").getMethod("run",com.codename1.orm.session.Session.class).invoke(null,session);
            if(r.length()>0) out.append(tag).append(r).append('\n');
        }
        catch(java.lang.reflect.InvocationTargetException error) { out.append(tag+error.getCause()+"\n"); }
        finally { session.close();if(server!=null)server.close();if(client!=null)client.close();loader.close(); }
    }

    /// Adopts tables that existed before the application: explicit names, a key the
    /// database generates, native timestamp and date columns, a legacy epoch column and
    /// a tag set keyed by value. Runs on SQLite on both runtimes, and on the backend
    /// against CN1_ORM_TEST_DATABASE_URL (PostgreSQL, MySQL or MariaDB) when it is set.
    @Test
    public void existingSchemaIsAdoptedOnEveryRuntime() throws Exception {
        existingSchema(false,null);
        existingSchema(true,":memory:");
        String url=System.getenv("CN1_ORM_TEST_DATABASE_URL");
        if(url!=null && url.length()>0) existingSchema(true,url);
    }
    private void existingSchema(boolean backend,String url) throws Exception {
        File classes=tmp.newFolder();
        Map<String,String> sources=new java.util.LinkedHashMap<String,String>();
        sources.put("adopt.Customer","package adopt; import com.codename1.annotations.*; import com.codename1.annotations.db.*; import java.util.*; "
            + "@Entity(table=\"legacy_customer\") public class Customer { "
            + "@Id(autoIncrement=true) @Column(name=\"customer_no\") private long id; "
            + "@Column(name=\"full_name\",nullable=false,type=\"VARCHAR(100)\") private String name; "
            + "@Temporal(TemporalType.TIMESTAMP) @Column(name=\"signed_up\") private Date signedUp; "
            + "@Temporal(TemporalType.DATE) private Date birthday; "
            // No @Temporal: the existing column holds epoch milliseconds, the default mapping.
            + "@Column(name=\"last_seen\") private Date lastSeen; "
            + "@ElementCollection(column=\"tag\",positionColumn=\"\") @JoinTable(name=\"legacy_customer_tag\",joinColumn=\"customer_no\") private Set<String> tags=new HashSet<String>(); "
            + "@DbTransient private int loads; @PostLoad private void loaded() { loads++; } "
            + "public long id() { return id; } public void name(String v) { name=v; } public String name() { return name; } "
            + "public Date signedUp() { return signedUp; } public void signedUp(Date v) { signedUp=v; } public Date birthday() { return birthday; } public void birthday(Date v) { birthday=v; } "
            + "public Date lastSeen() { return lastSeen; } public void lastSeen(Date v) { lastSeen=v; } public Set<String> tags() { return tags; } public int loads() { return loads; } }");
        // Mapped over a table the mapping does not fit: a plain Date over a TIMESTAMP
        // column, which would need a conversion, a column nobody created yet, and a
        // DATE mapping over a timestamp column, which would drop the time it reads.
        // SQLite has no date type, but a declared TIMESTAMP still says the stored
        // values carry a time, so the last one is reported there too.
        sources.put("adopt.Visit","package adopt; import com.codename1.annotations.*; import com.codename1.annotations.db.*; import java.util.Date; @Entity(table=\"legacy_visit\") public class Visit { @Id public long id; public Date happened; public String note; @Temporal(TemporalType.DATE) public Date logged; }");
        sources.put("adopt.Code","package adopt; import com.codename1.annotations.*; import com.codename1.annotations.db.*; @Entity(table=\"legacy_code\",indexes=@Index(name=\"legacy_code_handle\",fields=\"handle\",unique=true)) public class Code { @Temporal(TemporalType.TIMESTAMP) public java.util.Date seen; @Id(autoIncrement=false) public String code; public Long n; public Byte b; public String label; public byte[] data; @Column(type=\"INT\") public Long small; public Character ch; public Double dbl; public Float flt; public Long big; public String handle; public String remark; public String fmt; @Temporal(TemporalType.TIMESTAMP) public java.util.Date touched; public Double price; }");
        // A key whose @Column narrows it to INT gives its collection join column the
        // same type, so that column is not held to the whole long range either.
        sources.put("adopt.Box","package adopt; import com.codename1.annotations.*; import com.codename1.annotations.db.*; import java.util.*; @Entity(table=\"legacy_box\") public class Box { @Id(autoIncrement=false) @Column(type=\"INT\") public Long id; @ElementCollection(column=\"item\",positionColumn=\"\") @JoinTable(name=\"legacy_box_item\",joinColumn=\"box_id\") public Set<Long> items=new HashSet<Long>(); }");
        sources.put("adopt.Check","package adopt; import com.codename1.orm.session.*; import java.util.*; public class Check { public static void run(Session s,boolean sqlite,boolean mysql,int tagIssues) { boolean postgres=!sqlite && !mysql; "
            + "List<SchemaReport.Issue> mine=new ArrayList<SchemaReport.Issue>(),tags=new ArrayList<SchemaReport.Issue>(),codes=new ArrayList<SchemaReport.Issue>(); for(SchemaReport.Issue i:s.schemaReport().getIssues()) if(i.getTable().equals(\"legacy_customer_tag\")) tags.add(i); else if(i.getTable().equals(\"legacy_code\")) codes.add(i); else if(i.getTable().startsWith(\"legacy_box\")) throw new AssertionError(\"box report \"+i); else if(i.getTable().startsWith(\"legacy_\")) mine.add(i); "
            + "if(tags.size()!=tagIssues || tagIssues>0 && !(tags.get(0).getKind()==(sqlite?SchemaReport.Kind.CONSTRAINT_MISMATCH:SchemaReport.Kind.UNSUPPORTED) && \"tag\".equals(tags.get(0).getColumn()))) throw new AssertionError(\"tag report \"+tags); "
            + "String report=codes.toString(); if(codes.size()!=(sqlite?2:mysql?11:8) || sqlite == report.contains(\"Storage type mismatch on legacy_code.price\") || mysql != report.contains(\"legacy_code.fmt\") || mysql != report.contains(\"The database generates legacy_code.touched\") || !report.contains(\"Unique column legacy_code.handle uses collation\") || mysql != report.contains(\"legacy_code.remark uses collation\") || sqlite == report.contains(\"Storage type mismatch on legacy_code.dbl\") || report.contains(\"legacy_code.flt\") || report.contains(\"legacy_code.big\") || !sqlite && !report.contains(\"legacy_code.seen\") || postgres != report.contains(\"blank-padded\") || !sqlite && !report.contains(\"Storage type mismatch on legacy_code.label\") || mysql != report.contains(\"legacy_code.data\") || report.contains(\"legacy_code.b\") || report.contains(\"legacy_code.small\") || report.contains(\"legacy_code.ch\") || !report.contains(\"folds case\") || !sqlite && !report.contains(\"Storage type mismatch on legacy_code.n\") || report.contains(\"CONSTRAINT\") || report.contains(\"MIGRATION\")) throw new AssertionError(\"code report \"+codes); "
            + "if(mine.size()!=4) throw new AssertionError(\"report \"+mine); "
            + "for(SchemaReport.Issue i:mine) { boolean ok=\"happened\".equals(i.getColumn()) || \"logged\".equals(i.getColumn()) ? i.getKind()==SchemaReport.Kind.UNSUPPORTED : \"note\".equals(i.getColumn()) ? i.getKind()==SchemaReport.Kind.MIGRATION_REQUIRED : \"source\".equals(i.getColumn()) && i.getKind()==SchemaReport.Kind.CONSTRAINT_MISMATCH; "
            + "if(!ok || !\"legacy_visit\".equals(i.getTable())) throw new AssertionError(\"classification \"+mine); } "
            + "s.beginTransaction(); Customer c=new Customer(); c.name(\"Ada\"); c.signedUp(new Date(1709214306789L)); c.birthday(new Date(-14256000000L)); c.lastSeen(new Date(1672628645000L)); "
            + "c.tags().add(\"vip\"); c.tags().add(\"beta\"); s.persist(c); s.commitTransaction(); "
            + "if(c.id()<=0) throw new AssertionError(\"generated key \"+c.id()); "
            // The stored values are the declared UTC instant and day, with no shift.
            + "Long hits=s.createNativeQuery(\"SELECT COUNT(*) FROM legacy_customer WHERE signed_up = '2024-02-29 13:45:06.789' AND birthday = '1969-07-20' AND last_seen = 1672628645000\",Long.class).first(); "
            + "if(hits==null || hits.longValue()!=1) throw new AssertionError(\"stored form \"+hits); "
            + "s.clear(); Customer back=s.find(Customer.class,Long.valueOf(c.id())); "
            + "if(back==null || back.loads()!=1 || !\"Ada\".equals(back.name())) throw new AssertionError(\"load\"); "
            + "if(back.signedUp().getTime()!=1709214306789L || back.birthday().getTime()!=-14256000000L || back.lastSeen().getTime()!=1672628645000L) throw new AssertionError(\"dates \"+back.signedUp().getTime()+\" \"+back.birthday().getTime()+\" \"+back.lastSeen().getTime()); "
            + "if(!new HashSet<String>(Arrays.asList(\"vip\",\"beta\")).equals(back.tags())) throw new AssertionError(\"tags \"+back.tags()); "
            // A native date column orders and compares as a date: PostgreSQL refuses the
            // text collation on one, and LIKE is not offered on it.
            + "Date before=new Date(1709214306000L), dayBefore=new Date(-14256000000L-86400000L), day=new Date(-14256000000L); "
            + "if(s.query(Customer.class).gt(\"signedUp\",before).le(\"birthday\",day).orderBy(\"signedUp\",false).list().size()!=1) throw new AssertionError(\"builder range\"); "
            + "if(s.createQuery(\"SELECT c FROM adopt.Customer c WHERE (SELECT MAX(v.signedUp) FROM adopt.Customer v) > :t\",Customer.class).setParameter(\"t\",before).list().size()!=1) throw new AssertionError(\"subquery parameter\"); "
            + "if(s.createQuery(\"SELECT c FROM adopt.Customer c WHERE (SELECT MAX(v.signedUp) FROM adopt.Customer v) IN :ts\",Customer.class).setParameter(\"ts\",Arrays.asList(new Date(1709214306789L))).list().size()!=1) throw new AssertionError(\"subquery IN parameter\"); "
            + "if(s.createQuery(\"SELECT c FROM adopt.Customer c WHERE :t IN (SELECT v.signedUp FROM adopt.Customer v)\",Customer.class).setParameter(\"t\",new Date(1709214306789L)).list().size()!=1) throw new AssertionError(\"parameter IN subquery\"); "
            + "if(s.createQuery(\"SELECT c FROM adopt.Customer c WHERE :t BETWEEN c.birthday AND c.signedUp\",Customer.class).setParameter(\"t\",before).list().size()!=1) throw new AssertionError(\"reversed BETWEEN\"); "
            + "if(s.createQuery(\"SELECT c FROM adopt.Customer c WHERE c.signedUp > :t AND c.birthday BETWEEN :a AND :b ORDER BY c.signedUp DESC, c.birthday\",Customer.class).setParameter(\"t\",before).setParameter(\"a\",dayBefore).setParameter(\"b\",day).list().size()!=1) throw new AssertionError(\"JPQL range\"); "
            + "if(s.createQuery(\"SELECT DISTINCT c.signedUp FROM adopt.Customer c ORDER BY c.signedUp\",Date.class).list().size()!=1) throw new AssertionError(\"distinct\"); "
            // Through expressions whose value is one of their operands.
            + "if(s.createQuery(\"SELECT c FROM adopt.Customer c WHERE COALESCE(c.signedUp, :t) > :t AND c.signedUp >= (SELECT MAX(d.signedUp) FROM adopt.Customer d) ORDER BY COALESCE(c.signedUp, :t) DESC, CASE WHEN c.id > 0 THEN c.birthday ELSE c.birthday END\",Customer.class).setParameter(\"t\",before).list().size()!=1) throw new AssertionError(\"derived\"); "
            + "try { s.query(Customer.class).like(\"signedUp\",\"2024%\").list(); throw new AssertionError(\"builder LIKE on a date\"); } catch(IllegalArgumentException expected) {} "
            + "try { s.createQuery(\"SELECT c FROM adopt.Customer c WHERE c.signedUp LIKE '2024%'\",Customer.class).list(); throw new AssertionError(\"JPQL LIKE on a date\"); } catch(IllegalArgumentException expected) {} "
            + "s.beginTransaction(); back.tags().remove(\"beta\"); back.tags().add(\"gamma\"); back.signedUp(new Date(1709214306790L)); s.commitTransaction(); "
            + "s.clear(); back=s.find(Customer.class,Long.valueOf(c.id())); "
            + "if(!new HashSet<String>(Arrays.asList(\"vip\",\"gamma\")).equals(back.tags()) || back.signedUp().getTime()!=1709214306790L) throw new AssertionError(\"update \"+back.tags()); "
            + "s.beginTransaction(); s.remove(back); s.commitTransaction(); "
            + "if(s.createNativeQuery(\"SELECT COUNT(*) FROM legacy_customer_tag\",Long.class).first().longValue()!=0) throw new AssertionError(\"tags left behind\"); }}");
        JavaSourceCompiler.compile(sources,classes,Arrays.asList(testClassesDir()));
        ProcessorContext ctx=runProcessor(classes,backend ? backendClasspath() : Collections.<String>emptyList());assertFalse(ctx.getErrors().toString(),ctx.hasErrors());
        java.net.URLClassLoader loader=new java.net.URLClassLoader(new URL[]{classes.toURI().toURL()},getClass().getClassLoader());
        loader.loadClass(backend ? "cn1app.BackendDaoBootstrap" : "cn1app.DaoBootstrap").newInstance();
        com.codename1.backend.Database db=backend ? com.codename1.backend.Database.open(url) : null;
        java.sql.Connection jdbc=backend ? null : java.sql.DriverManager.getConnection("jdbc:sqlite::memory:");
        String dialect=backend ? db.dialect().getName().toLowerCase(java.util.Locale.ROOT) : "sqlite";
        boolean postgres=dialect.startsWith("postgres"), mysql=dialect.startsWith("mysql") || dialect.startsWith("mariadb");
        String[] ddl={
            "DROP TABLE IF EXISTS legacy_customer_tag","DROP TABLE IF EXISTS legacy_code",
            // PostgreSQL: a nondeterministic ICU collation finds "A" and "a" equal,
            // and CHAR pads, so "a" and "a " are one key.
            postgres ? "CREATE COLLATION IF NOT EXISTS legacy_ci (provider = icu, locale = 'und-u-ks-level2', deterministic = false)" : "SELECT 1","CREATE TABLE legacy_code (code "+(postgres ? "CHAR(255)" : "VARCHAR(255)")+(mysql ? " COLLATE utf8mb4_0900_ai_ci" : postgres ? " COLLATE legacy_ci" : " COLLATE NOCASE")+" NOT NULL PRIMARY KEY, n "+(mysql ? "BIGINT UNSIGNED" : "INTEGER")+", b "+(mysql ? "TINYINT" : "SMALLINT")+", label VARCHAR(20), data "+(postgres ? "BYTEA" : "BLOB")+", seen "+(postgres ? "TIMESTAMP(0)" : mysql ? "DATETIME" : "TIMESTAMP")+", small INT, ch "+(mysql ? "SMALLINT UNSIGNED" : "INTEGER")+", dbl "+(mysql ? "FLOAT" : "REAL")+", flt "+(mysql ? "FLOAT" : "REAL")+", big "+(postgres || mysql ? "BIGINT" : "INT64")+", handle VARCHAR(255)"+(mysql ? " COLLATE utf8mb4_0900_ai_ci" : postgres ? " COLLATE legacy_ci" : " COLLATE NOCASE")+", remark "+(mysql ? "LONGTEXT CHARACTER SET latin1" : "TEXT")+", fmt "+(mysql ? "ENUM('plain_text','html') COLLATE utf8mb4_0900_bin" : "TEXT")+", touched "+(mysql ? "DATETIME(3) NULL DEFAULT NULL ON UPDATE CURRENT_TIMESTAMP(3)" : postgres ? "TIMESTAMP(3)" : "TIMESTAMP")+", price "+(mysql ? "DECIMAL(5,2)" : "NUMERIC(5,2)")+")","CREATE UNIQUE INDEX legacy_code_handle ON legacy_code (handle)","DROP TABLE IF EXISTS legacy_box_item","DROP TABLE IF EXISTS legacy_box","CREATE TABLE legacy_box (id INT NOT NULL PRIMARY KEY)","CREATE TABLE legacy_box_item (box_id INT NOT NULL, item BIGINT NOT NULL, PRIMARY KEY (box_id, item))","DROP TABLE IF EXISTS legacy_customer","DROP TABLE IF EXISTS legacy_visit",
            "CREATE TABLE legacy_customer (customer_no "+(postgres ? "BIGSERIAL PRIMARY KEY" : mysql ? "BIGINT AUTO_INCREMENT PRIMARY KEY" : "INTEGER PRIMARY KEY AUTOINCREMENT")
                + ", full_name VARCHAR(100) NOT NULL, signed_up "+(postgres ? "TIMESTAMP(3)" : mysql ? "DATETIME(3)" : "TIMESTAMP")+", birthday DATE, last_seen BIGINT, region VARCHAR(10) NOT NULL DEFAULT 'eu')",
            // SQLite: a composite key column without NOT NULL holds NULL. MySQL: the
            // server's default collation folds case, so "A" and "a" collide.
            "CREATE TABLE legacy_customer_tag (customer_no BIGINT NOT NULL, tag VARCHAR(255)"+(postgres ? " NOT NULL" : mysql ? " NOT NULL COLLATE utf8mb4_0900_ai_ci" : "")+", PRIMARY KEY (customer_no, tag))",
            "CREATE TABLE legacy_visit (id "+(postgres ? "BIGSERIAL PRIMARY KEY" : mysql ? "BIGINT AUTO_INCREMENT PRIMARY KEY" : "INTEGER PRIMARY KEY")+", happened "+(mysql ? "DATETIME(3)" : "TIMESTAMP")+", logged "+(mysql ? "DATETIME(3)" : "TIMESTAMP")+", source VARCHAR(10) NOT NULL)"};
        for(String statement:ddl) {
            if(backend) db.execute(statement,new Object[0]);
            else try(java.sql.Statement st=jdbc.createStatement()) { st.execute(statement); }
        }
        com.codename1.backend.orm.EntityManager server=backend ? com.codename1.backend.orm.EntityManager.open(db) : null;
        com.codename1.orm.EntityManager client=backend ? null : com.codename1.orm.EntityManager.open(new com.codename1.impl.javase.SEDatabase(jdbc));
        com.codename1.orm.session.Session session=backend ? server.openSession() : client.openSession();
        try { loader.loadClass("adopt.Check").getMethod("run",com.codename1.orm.session.Session.class,boolean.class,boolean.class,int.class).invoke(null,session,"sqlite".equals(dialect),mysql,postgres?0:1); }
        catch(java.lang.reflect.InvocationTargetException error) { throw new AssertionError(dialect+(backend?" backend: ":" client: ")+error.getCause(),error.getCause()); }
        finally { session.close();if(server!=null)server.close();if(client!=null)client.close();loader.close(); }
    }

    /// A mapping the existing schema cannot serve stops the server before it takes a
    /// request; a nullability difference only warns, and the check can be turned off.
    @Test
    public void backendRefusesToStartOnASchemaItCannotServe() throws Exception {
        File classes=tmp.newFolder();
        Map<String,String> sources=new java.util.LinkedHashMap<String,String>();
        sources.put("startup.Visit","package startup; import com.codename1.annotations.*; import java.util.Date; @Entity(table=\"startup_visit\") public class Visit { @Id public long id; public Date happened; public long hits; }");
        JavaSourceCompiler.compile(sources,classes,Arrays.asList(testClassesDir()));
        ProcessorContext ctx=runProcessor(classes,backendClasspath());assertFalse(ctx.getErrors().toString(),ctx.hasErrors());
        java.net.URLClassLoader loader=new java.net.URLClassLoader(new URL[]{classes.toURI().toURL()},getClass().getClassLoader());
        try {
            loader.loadClass("cn1app.BackendDaoBootstrap").newInstance();
            String path=new File(tmp.newFolder(),"existing.db").getAbsolutePath();
            schema(path,"CREATE TABLE startup_visit (id INTEGER PRIMARY KEY, happened TIMESTAMP, hits BIGINT NOT NULL)");
            try {
                startBackend(path,true).stop();
                fail("a plain Date over a TIMESTAMP column must not start");
            } catch(java.io.IOException expected) {
                assertTrue(expected.getMessage(),expected.getMessage().contains("cn1.orm.validateSchema=false")
                        && expected.getMessage().contains("Unsupported mappings") && expected.getMessage().contains("startup_visit.happened"));
            }
            startBackend(path,false).stop();
            // Text that merely spells the clauses is not the clauses.
            schema(path,"CREATE TABLE startup_visit (id INTEGER PRIMARY KEY, happened BIGINT DEFAULT 0, hits BIGINT NOT NULL DEFAULT 0, \"without rowid\" TEXT DEFAULT 'primary key desc') -- without rowid");
            startBackend(path,true).stop();
            // Stricter than the mapping: tolerated, and logged.
            schema(path,"CREATE TABLE startup_visit (id INTEGER PRIMARY KEY, happened BIGINT NOT NULL, hits BIGINT NOT NULL)");
            startBackend(path,true).stop();
            // Looser than the mapping: a NULL in hits could never load into a long.
            schema(path,"CREATE TABLE startup_visit (id INTEGER PRIMARY KEY, happened BIGINT, hits BIGINT)");
            try {
                startBackend(path,true).stop();
                fail("a primitive over a nullable column must not start");
            } catch(java.io.IOException expected) {
                assertTrue(expected.getMessage(),expected.getMessage().contains("Missing NOT NULL on startup_visit.hits"));
            }
            // A literal NULL default fills nothing, and a BIGINT key is not the rowid.
            for(String[] c:new String[][]{{"CREATE TABLE startup_visit (id INTEGER PRIMARY KEY, happened BIGINT, hits BIGINT NOT NULL, note TEXT NOT NULL DEFAULT NULL)","startup_visit.note"},
                    {"CREATE TABLE startup_visit (id BIGINT PRIMARY KEY, happened BIGINT, hits BIGINT NOT NULL)","The database does not generate startup_visit.id"},
                    {"CREATE TABLE startup_visit (id INTEGER PRIMARY KEY, happened BIGINT, hits BIGINT NOT NULL, note TEXT NOT NULL DEFAULT ((NULL)))","startup_visit.note"},
                    {"CREATE TABLE startup_visit (id INTEGER PRIMARY KEY DESC, happened BIGINT, hits BIGINT NOT NULL)","The database does not generate startup_visit.id"},
                    {"CREATE TABLE startup_visit (id INTEGER PRIMARY KEY, happened BIGINT, hits BIGINT NOT NULL) WITHOUT ROWID","The database does not generate startup_visit.id"},
                    // SQLite resolves names without case, so the definition is found anyway.
                    {"CREATE TABLE Startup_Visit (id INTEGER PRIMARY KEY, happened BIGINT, hits BIGINT NOT NULL) WITHOUT ROWID","The database does not generate startup_visit.id"},
                    // A key that is not the rowid holds NULL unless it says NOT NULL.
                    {"CREATE TABLE startup_visit (id BIGINT PRIMARY KEY, happened BIGINT, hits BIGINT NOT NULL)","Missing NOT NULL on startup_visit.id"}}) {
                schema(path,c[0]);
                try { startBackend(path,true).stop(); fail(c[0]); }
                catch(java.io.IOException expected) { assertTrue(expected.getMessage(),expected.getMessage().contains(c[1])); }
            }
        } finally { loader.close(); }
    }
    private static void schema(String path,String create) throws Exception {
        com.codename1.backend.Database db=com.codename1.backend.Database.open(path);
        try { db.execute("DROP TABLE IF EXISTS startup_visit",new Object[0]); db.execute(create,new Object[0]); }
        finally { db.close(); }
    }
    private static com.codename1.backend.Backend startBackend(String path,boolean validate) throws Exception {
        java.util.Properties settings=new java.util.Properties();
        int port; try(java.net.ServerSocket socket=new java.net.ServerSocket(0)) { port=socket.getLocalPort(); }
        settings.setProperty(com.codename1.backend.Config.SERVER_PORT,String.valueOf(port));
        settings.setProperty(com.codename1.backend.Config.DATASOURCE_URL,path);
        // Every entity the JVM has registered gets its table; only startup_visit is pre-existing.
        settings.setProperty(com.codename1.backend.Config.ORM_CREATE_TABLES,"true");
        settings.setProperty(com.codename1.backend.Config.ORM_VALIDATE_SCHEMA,String.valueOf(validate));
        return com.codename1.backend.Backend.builder(com.codename1.backend.Config.of(settings,"test")).quiet()
                .handler(new com.codename1.backend.HttpServer.Handler() {
                    public com.codename1.backend.HttpServer.Response handle(com.codename1.backend.HttpServer.Request request) {
                        return com.codename1.backend.HttpServer.Response.text(200,"ok");
                    }
                }).start();
    }

    @Test
    public void snakeCaseFollowsSpringPhysicalNaming() {
        String[][] cases={{"fareCents","fare_cents"},{"distanceMeters","distance_meters"},{"RideEvent","ride_event"},
            {"userID","userid"},{"URLValue","urlvalue"},{"home_zipCode","home_zip_code"},{"a1B2c","a1_b2c"},{"x","x"},{"already_snake","already_snake"},{"pdfURLs","pdfurls"}};
        for(String[] c:cases) assertEquals(c[0],c[1],OrmAnnotationProcessor.snakeCase(c[0]));
    }

    @Test
    public void backendNamesTablesAndColumnsInSnakeCaseAndTheClientKeepsFieldNames() throws Exception {
        File classes=tmp.newFolder();
        Map<String,String> sources=new java.util.LinkedHashMap<String,String>();
        sources.put("naming.RiderAccount","package naming; import com.codename1.annotations.*; @Entity public class RiderAccount { @Id public long id; }");
        sources.put("naming.HomePlace","package naming; import com.codename1.annotations.db.*; @Embeddable public class HomePlace { public String cityName; public int zipCode; }");
        sources.put("naming.RideEvent","package naming; import com.codename1.annotations.*; import com.codename1.annotations.db.*; @Entity public class RideEvent { @Id public long id; public long fareCents; public double distanceMeters; public String userID; "
            + "@Column(name=\"Kept_As_Written\") public String renamed; @Embedded public HomePlace homePlace; @ManyToOne public RiderAccount riderAccount; }");
        sources.put("naming.Fixed","package naming; import com.codename1.annotations.*; @Entity(table=\"FixedTable\") public class Fixed { @Id public long id; public String someValue; }");
        JavaSourceCompiler.compile(sources,classes,Arrays.asList(testClassesDir()));
        for(boolean backend:new boolean[]{false,true}) {
            ProcessorContext ctx=runProcessor(classes,backend ? backendClasspath() : Collections.<String>emptyList());assertFalse(ctx.getErrors().toString(),ctx.hasErrors());
            java.net.URLClassLoader loader=new java.net.URLClassLoader(new URL[]{classes.toURI().toURL()},getClass().getClassLoader());
            loader.loadClass(backend ? "cn1app.BackendDaoBootstrap" : "cn1app.DaoBootstrap").newInstance();
            com.codename1.backend.orm.EntityManager server=backend ? com.codename1.backend.orm.EntityManager.open(com.codename1.backend.Database.open(":memory:")) : null;
            com.codename1.orm.EntityManager client=backend ? null : com.codename1.orm.EntityManager.open(new com.codename1.impl.javase.SEDatabase(java.sql.DriverManager.getConnection("jdbc:sqlite::memory:")));
            com.codename1.orm.session.Session session=backend ? server.openSession() : client.openSession();
            try {
                session.createTables();
                java.util.Set<String> tables=new java.util.TreeSet<String>(session.createNativeQuery("SELECT name FROM sqlite_master WHERE type='table' AND name NOT LIKE 'sqlite%' AND name NOT LIKE 'cn1%'",String.class).list());
                // The entity registry is process-wide, so tables of entities other
                // tests registered are there too; only this test's names count.
                tables.retainAll(Arrays.asList("RideEvent","ride_event","RiderAccount","rider_account","FixedTable","fixed_table"));
                String ride=backend?"ride_event":"RideEvent";
                assertEquals(new java.util.TreeSet<String>(Arrays.asList(ride,backend?"rider_account":"RiderAccount","FixedTable")),tables);
                java.util.Set<String> columns=new java.util.TreeSet<String>(session.createNativeQuery("SELECT name FROM pragma_table_info('"+ride+"')",String.class).list());
                assertEquals(backend
                        ? new java.util.TreeSet<String>(Arrays.asList("id","fare_cents","distance_meters","userid","Kept_As_Written","home_place_city_name","home_place_zip_code","rider_account_id"))
                        : new java.util.TreeSet<String>(Arrays.asList("id","fareCents","distanceMeters","userID","Kept_As_Written","homePlace_cityName","homePlace_zipCode","riderAccount_id")),
                        columns);
                assertEquals(new java.util.TreeSet<String>(Arrays.asList("id",backend?"some_value":"someValue")),
                        new java.util.TreeSet<String>(session.createNativeQuery("SELECT name FROM pragma_table_info('FixedTable')",String.class).list()));
                // JPQL keeps speaking in field names whatever the columns are called.
                session.beginTransaction();Object event=loader.loadClass("naming.RideEvent").newInstance();
                event.getClass().getField("fareCents").setLong(event,250L);session.persist(event);session.commitTransaction();
                assertEquals(Long.valueOf(1),session.createQuery("SELECT COUNT(e) FROM naming.RideEvent e WHERE e.fareCents = :f",Long.class).setParameter("f",Long.valueOf(250)).first());
            } finally { session.close();if(server!=null)server.close();if(client!=null)client.close();loader.close(); }
        }
    }

    private static java.util.Set<String> methodNames(File classFile) throws Exception {
        final java.util.Set<String> names=new java.util.TreeSet<String>();
        java.util.List<String> all=new java.util.ArrayList<String>();
        org.objectweb.asm.ClassReader reader=new org.objectweb.asm.ClassReader(Files.readAllBytes(classFile.toPath()));
        reader.accept(new org.objectweb.asm.ClassVisitor(org.objectweb.asm.Opcodes.ASM9) {
            @Override public org.objectweb.asm.MethodVisitor visitMethod(int access,String name,String descriptor,String signature,String[] exceptions) {
                if(!names.add(name+descriptor)) names.add("DUPLICATE "+name+descriptor);
                return null;
            }
        },0);
        for(String name:names) all.add(name.indexOf('(')>0 ? name.substring(0,name.indexOf('(')) : name);
        names.addAll(all);
        return names;
    }

    @Test
    public void clientRepositoryBuildDoesNotDependOnBackend() throws Exception {
        StringBuilder classpath = new StringBuilder();
        String original = System.getProperty("surefire.test.class.path", System.getProperty("java.class.path"));
        for (String entry : original.split(java.util.regex.Pattern.quote(File.pathSeparator))) {
            File file = new File(entry);
            boolean backend = false;
            if (file.isDirectory()) {
                backend = new File(file,"com/codename1/backend/annotations/Generated.class").isFile();
            } else if (file.isFile() && entry.endsWith(".jar")) {
                try (java.util.jar.JarFile jar = new java.util.jar.JarFile(file)) {
                    backend = jar.getEntry("com/codename1/backend/annotations/Generated.class") != null;
                }
            }
            if (!backend) {
                if (classpath.length() > 0) classpath.append(File.pathSeparator);
                classpath.append(entry);
            }
        }
        File output = tmp.newFile();
        Process process = new ProcessBuilder(new File(System.getProperty("java.home"),"bin/java").getPath(),
                "-cp",classpath.toString(),ClientRepositoryCompileFixture.class.getName(),tmp.newFolder().getPath())
                .redirectErrorStream(true).redirectOutput(output).start();
        if (!process.waitFor(60, java.util.concurrent.TimeUnit.SECONDS)) {
            process.destroyForcibly();
            fail("Client compilation timed out");
        }
        assertEquals(new String(Files.readAllBytes(output.toPath()),"UTF-8"),0,process.exitValue());
    }

    @Test
    public void generatedRepositoriesRejectUnsupportedSignatures() throws Exception {
        for(String declaration:new String[]{
            "java.util.List<Note> findByMissing(String value);",
            "long findByName(String value);",
            "java.util.List<Note> findByName();",
            "java.util.List<Note> findByName(long value);",
            "java.util.List<Note> findByNameTrue();",
            "java.util.List<Note> findByScoreFalse();",
            "java.util.List<Note> findByScoreIn(String[] values);",
            "java.util.List<Note> findByScoreIn(Long[][] values);",
            "java.util.List<Note> findByScoreIn(long[] values);",
            "java.util.List<Note> findByScoreIn(java.util.List<String> values);",
            "java.util.List<Note> findByNameAndScoreIn(String name,java.util.Set<String> values);",
            "java.util.List<Note> findByScoreIn(java.util.List values);",
            "java.util.List<Note> findByScoreIn(java.util.List<?> values);",
            "java.util.List<Note> findByScoreIn(java.util.List<? extends Long> values);",
            "java.util.List<Note> findByScoreIn(java.util.List<java.util.List<Long>> values);",
            "@Query(\"select e from badrepo.Note e where e.name=:name\") Note lookup(String name);",
            "java.util.List<Object[]> findByName(String name);",
            "@Query(value=\"SELECT name, score FROM note\",nativeSql=true) java.util.List<Object[]> rows();",
            "@Query(\"select e.name from badrepo.Note e\") java.util.List<String[]> names();",
            "@Query(\"update badrepo.Note e set e.name=:name\") int rename(@Param(\"name\") String name);",
            "@Lock(com.codename1.orm.session.LockMode.PESSIMISTIC_WRITE) long countByName(String name);",
            "@Lock(com.codename1.orm.session.LockMode.PESSIMISTIC_WRITE) @Query(\"select distinct e.name from badrepo.Note e\") java.util.List<String> lockedNames();"
        }) {
            File classes=tmp.newFolder();Map<String,String> sources=new java.util.LinkedHashMap<String,String>();
            sources.put("badrepo.Note","package badrepo; import com.codename1.annotations.*; @Entity public class Note { @Id public long id; public String name; public long score; }");
            sources.put("badrepo.Notes","package badrepo; import com.codename1.orm.repository.*; @Repository(entity=Note.class,key=Long.class) public interface Notes extends CrudRepository<Note,Long> {"+declaration+"}");
            JavaSourceCompiler.compile(sources,classes,Arrays.asList(testClassesDir()));
            ProcessorContext ctx=runProcessor(classes,backendClasspath());
            assertTrue(declaration+ctx.getErrors(),ctx.hasErrors());
            assertFalse(new File(classes,"badrepo/NotesCn1Repository.class").exists());
        }
    }

    @Test
    public void nativeRepositoryParametersMustBeBindableScalars() throws Exception {
        for (boolean backend : new boolean[]{false,true}) {
            for (String type : new String[]{"java.util.List<Long>","java.lang.Iterable<Long>","java.util.ArrayList<Long>","Long[]","int[]","byte[][]","byte[]","String","long"}) {
                File classes=tmp.newFolder();Map<String,String> sources=new java.util.LinkedHashMap<String,String>();
                sources.put("nativeparams.Note","package nativeparams; import com.codename1.annotations.*; @Entity public class Note { @Id public long id; }");
                sources.put("nativeparams.Notes","package nativeparams; import com.codename1.orm.repository.*; @Repository(entity=Note.class,key=Long.class) public interface Notes extends CrudRepository<Note,Long> { @Query(value=\"SELECT COUNT(*) FROM note WHERE id=:value\",nativeSql=true) Long lookup(@Param(\"value\") "+type+" value); }");
                JavaSourceCompiler.compile(sources,classes,Arrays.asList(testClassesDir()));
                ProcessorContext ctx=runProcessor(classes,backend?backendClasspath():Collections.<String>emptyList());
                boolean supported=type.equals("byte[]")||type.equals("String")||type.equals("long");
                assertEquals(type+ctx.getErrors(),!supported,ctx.hasErrors());
                if (!supported) assertTrue(ctx.getErrors().toString(),ctx.getErrors().toString().contains("Native query parameters"));
                assertEquals(supported,new File(classes,"nativeparams/NotesCn1Repository.class").isFile());
            }
        }
    }

    @Test
    public void repositoryLikeRequiresTextStorage() throws Exception {
        for (boolean backend : new boolean[]{false,true}) {
            for (String storage : new String[]{"Long","byte[]","String"}) {
                File classes=tmp.newFolder();Map<String,String> sources=new java.util.LinkedHashMap<String,String>();
                sources.put("likeconverter.Converter","package likeconverter; public class Converter implements com.codename1.orm.session.AttributeConverter<String,"+storage+"> { public "+storage+" toDatabase(String value) { return null; } public String fromDatabase("+storage+" value) { return null; } }");
                sources.put("likeconverter.Note","package likeconverter; import com.codename1.annotations.*; import com.codename1.annotations.db.*; @Entity public class Note { @Id public long id; @Convert(converter=Converter.class,storageType="+storage+".class) public String code; }");
                sources.put("likeconverter.Notes","package likeconverter; import com.codename1.orm.repository.*; @Repository(entity=Note.class,key=Long.class) public interface Notes extends CrudRepository<Note,Long> { java.util.List<Note> findByCodeLike(String value); }");
                JavaSourceCompiler.compile(sources,classes,Arrays.asList(testClassesDir()));
                ProcessorContext ctx=runProcessor(classes,backend?backendClasspath():Collections.<String>emptyList());
                boolean supported=storage.equals("String");
                assertEquals(storage+ctx.getErrors(),!supported,ctx.hasErrors());
                if (!supported) assertTrue(ctx.getErrors().toString(),ctx.getErrors().toString().contains("Like requires a String property with text storage"));
                assertEquals(supported,new File(classes,"likeconverter/NotesCn1Repository.class").isFile());
            }
        }
    }

    @Test
    public void incrementalBuildRemovesOnlyStaleGeneratedRepositories() throws Exception {
        for (boolean backend : new boolean[]{false,true}) {
            for (boolean deleteSource : new boolean[]{false,true}) {
                File classes=tmp.newFolder(), sourcesDir=tmp.newFolder();
                Map<String,String> sources=new java.util.LinkedHashMap<String,String>();
                sources.put("incrementalrepo.Note","package incrementalrepo; import com.codename1.annotations.*; @Entity public class Note { @Id public long id; }");
                String repository="package incrementalrepo; import com.codename1.orm.repository.*; @Repository(entity=Note.class,key=Long.class) public interface Notes extends CrudRepository<Note,Long> {}";
                sources.put("incrementalrepo.Notes",repository);
                sources.put("incrementalrepo.Live",repository.replace("interface Notes", "interface Live"));
                sources.put("incrementalrepo.HandwrittenCn1Repository","package incrementalrepo; public class HandwrittenCn1Repository {}");
                File pkg=new File(sourcesDir,"incrementalrepo");assertTrue(pkg.mkdirs());
                for(Map.Entry<String,String> source:sources.entrySet()) {
                    writeFile(new File(pkg,source.getKey().substring(source.getKey().lastIndexOf('.')+1)+".java"),source.getValue());
                }
                JavaSourceCompiler.compile(sources,classes,Arrays.asList(testClassesDir()));
                List<String> cp=backend?backendClasspath():Collections.<String>emptyList();
                ProcessorContext first=runProcessor(classes,cp,Arrays.asList(sourcesDir.getAbsolutePath()));
                assertFalse(first.getErrors().toString(),first.hasErrors());
                File generated=new File(classes,"incrementalrepo/NotesCn1Repository.class");assertTrue(generated.isFile());
                File factory=new File(classes,"incrementalrepo/NotesCn1Repository$Factory.class");assertTrue(factory.isFile());
                File handwritten=new File(classes,"incrementalrepo/HandwrittenCn1Repository.class");byte[] original=Files.readAllBytes(handwritten.toPath());
                if(deleteSource) {
                    assertTrue(new File(pkg,"Notes.java").delete()); // Leave its stale .class, like Maven does.
                } else {
                    sources.clear();sources.put("incrementalrepo.Notes",repository.replace("@Repository(entity=Note.class,key=Long.class) ",""));
                    writeFile(new File(pkg,"Notes.java"),sources.get("incrementalrepo.Notes"));
                    JavaSourceCompiler.compile(sources,classes,Arrays.asList(classes,testClassesDir()));
                }
                ProcessorContext second=runProcessor(classes,cp,Arrays.asList(sourcesDir.getAbsolutePath()));
                assertFalse(second.getErrors().toString(),second.hasErrors());
                assertFalse("obsolete implementation survives incremental processing",generated.exists());
                assertFalse("obsolete factory survives incremental processing",factory.exists());
                assertTrue(new File(classes,"incrementalrepo/LiveCn1Repository.class").isFile());
                org.junit.Assert.assertArrayEquals(original,Files.readAllBytes(handwritten.toPath()));
            }
        }
    }

    @Test
    public void managedPublicContractsDoNotExposeRuntimePlumbing() {
        Class<?>[] contracts = {
            com.codename1.orm.session.Session.class,
            com.codename1.orm.session.Query.class,
            com.codename1.orm.session.JpqlQuery.class
        };
        for (Class<?> contract : contracts) {
            assertTrue(contract.getName(), contract.isInterface());
            for (java.lang.reflect.Method method : contract.getMethods()) {
                assertFalse(method.toString(), method.getGenericReturnType().getTypeName().contains(".impl."));
                for (java.lang.reflect.Type parameter : method.getGenericParameterTypes()) {
                    assertFalse(method.toString(), parameter.getTypeName().contains(".impl."));
                }
            }
        }
    }

    @Test
    public void dependencyEnhancementRefreshPreservesNewApplicationClasses() throws Exception {
        File dependency=tmp.newFolder("relation-dependency"),classes=tmp.newFolder("relation-app");
        Map<String,String> sources=new java.util.LinkedHashMap<String,String>();
        sources.put("overlay.Parent","package overlay; import com.codename1.annotations.*; import com.codename1.annotations.db.*; @Entity public class Parent { @Id public long id; }");
        sources.put("overlay.Child","package overlay; import com.codename1.annotations.*; import com.codename1.annotations.db.*; @Entity public class Child { @Id public long id; @ManyToOne(fetch=FetchType.LAZY) public Parent parent; }");
        sources.put("overlay.Reader","package overlay; public class Reader { public Parent read(Child child) { return child.parent; } }");
        JavaSourceCompiler.compile(sources,dependency,Arrays.asList(testClassesDir()));
        List<String> classpath=new ArrayList<String>(backendClasspath());classpath.add(dependency.getAbsolutePath());
        ProcessorContext first=runProcessor(classes,classpath);assertFalse(first.getErrors().toString(),first.hasErrors());
        File copied=new File(classes,"overlay/Reader.class");assertTrue(copied.isFile());
        byte[] originalDependency=Files.readAllBytes(new File(dependency,"overlay/Reader.class").toPath());
        assertFalse(Arrays.equals(originalDependency,Files.readAllBytes(copied.toPath())));
        compileInto(classes,"overlay.Reader","package overlay; public class Reader { public String applicationCode() { return \"preserved\"; } }");
        byte[] applicationClass=Files.readAllBytes(copied.toPath());
        ProcessorContext second=runProcessor(classes,classpath);assertFalse(second.getErrors().toString(),second.hasErrors());
        org.junit.Assert.assertArrayEquals(applicationClass,Files.readAllBytes(copied.toPath()));
        org.junit.Assert.assertArrayEquals(originalDependency,Files.readAllBytes(new File(dependency,"overlay/Reader.class").toPath()));
        assertTrue(new File(classes,"overlay/Child.class").isFile());
    }

    @Test
    public void clientPropertyScalarsAndCharactersUseManagedStorageConversions() throws Exception {
        File classes=tmp.newFolder("property-scalars");
        Map<String,String> sources=new java.util.LinkedHashMap<String,String>();
        sources.put("propertymodel.Bean","package propertymodel; import com.codename1.annotations.*; import com.codename1.annotations.db.*; import com.codename1.properties.*; @Entity(table=\"property_beans\") public class Bean implements PropertyBusinessObject { @Id public long id; @Version public long version; public char symbol; public final IntProperty<Bean> counter=new IntProperty<Bean>(\"counter\",0); public final CharProperty<Bean> letter=new CharProperty<Bean>(\"letter\",'Q'); public final Property<Float,Bean> fraction=new Property<Float,Bean>(\"fraction\",Float.class,1f); private final PropertyIndex index=new PropertyIndex(this,\"Bean\",counter,letter,fraction); public PropertyIndex getPropertyIndex() { return index; } }");
        JavaSourceCompiler.compile(sources,classes,Arrays.asList(testClassesDir()));
        ProcessorContext ctx=runProcessor(classes);assertFalse(ctx.getErrors().toString(),ctx.hasErrors());
        java.net.URLClassLoader loader=new java.net.URLClassLoader(new URL[]{classes.toURI().toURL()},getClass().getClassLoader());loader.loadClass("cn1app.DaoBootstrap").newInstance();Class type=loader.loadClass("propertymodel.Bean");
        Class.forName("org.sqlite.JDBC");
        com.codename1.orm.EntityManager em=com.codename1.orm.EntityManager.open(new com.codename1.impl.javase.SEDatabase(java.sql.DriverManager.getConnection("jdbc:sqlite::memory:")));
        com.codename1.orm.session.Session s=em.openSession();
        try {
            s.createTables();s.beginTransaction();Object bean=type.newInstance();s.persist(bean);s.commitTransaction();Object id=type.getField("id").get(bean);s.clear();
            Object loaded=s.query(type).eq("letter",Character.valueOf('Q')).eq("symbol",Character.valueOf((char)0)).first();org.junit.Assert.assertNotNull(loaded);
            s.beginTransaction();assertTrue(s.increment(type,id,"counter",3));s.commitTransaction();
            org.junit.Assert.assertEquals(Integer.valueOf(3),((com.codename1.properties.Property)type.getField("counter").get(loaded)).get());
            org.junit.Assert.assertEquals(Integer.valueOf(3),s.createQuery("select b.counter from propertymodel.Bean b",Integer.class).first());
            org.junit.Assert.assertEquals(Long.valueOf(3),s.createQuery("select sum(b.counter) from propertymodel.Bean b",Long.class).first());
            org.junit.Assert.assertEquals(Character.valueOf('Q'),s.createQuery("select b.letter from propertymodel.Bean b",Character.class).first());
            org.junit.Assert.assertEquals(Character.valueOf((char)0),s.createQuery("select b.symbol from propertymodel.Bean b",Character.class).first());
            s.beginTransaction();((com.codename1.properties.Property)type.getField("letter").get(loaded)).set(Character.valueOf('Z'));s.commitTransaction();s.clear();
            org.junit.Assert.assertEquals(Character.valueOf('Z'),((com.codename1.properties.Property)type.getField("letter").get(s.find(type,id))).get());
            s.beginTransaction();org.junit.Assert.assertThrows(com.codename1.orm.session.PersistenceException.class,()->s.createQuery("update propertymodel.Bean b set b.fraction=1e100").executeUpdate());s.rollbackTransaction();
        } finally { s.close();em.close();loader.close(); }
    }

    @Test
    public void scalarElementCollectionsSupportLazyReadsDirtyCheckingAndMembership() throws Exception {
        File classes=tmp.newFolder("elements");Map<String,String> sources=new java.util.LinkedHashMap<String,String>();
        sources.put("elements.Profile","package elements; import com.codename1.annotations.*; import com.codename1.annotations.db.*; @Entity(table=\"element_profiles\") public class Profile { @Id public long id; @Version public long version; @ElementCollection public java.util.List<String> tags=new java.util.ArrayList<String>(); @ElementCollection public java.util.Set<Integer> flags=new java.util.LinkedHashSet<Integer>(); @ElementCollection public java.util.Map<String,java.util.Date> dates=new java.util.LinkedHashMap<String,java.util.Date>(); }");
        sources.put("elements.Reader","package elements; public class Reader { public static java.util.List<String> tags(Profile p) { return p.tags; } public static java.util.Set<Integer> flags(Profile p) { return p.flags; } public static java.util.Map<String,java.util.Date> dates(Profile p) { return p.dates; } }");
        JavaSourceCompiler.compile(sources,classes,Arrays.asList(testClassesDir()));
        ProcessorContext client=runProcessor(classes);assertFalse(client.getErrors().toString(),client.hasErrors());
        ProcessorContext ctx=runProcessor(classes,backendClasspath());assertFalse(ctx.getErrors().toString(),ctx.hasErrors());
        java.net.URLClassLoader loader=new java.net.URLClassLoader(new URL[]{classes.toURI().toURL()},getClass().getClassLoader());loader.loadClass("cn1app.BackendDaoBootstrap").newInstance();Class type=loader.loadClass("elements.Profile"),reader=loader.loadClass("elements.Reader");
        com.codename1.backend.orm.EntityManager em=com.codename1.backend.orm.EntityManager.open(com.codename1.backend.Database.open(":memory:"));com.codename1.orm.session.Session s=em.openSession();
        try {
            s.createTables();s.beginTransaction();Object profile=type.newInstance();((List)type.getField("tags").get(profile)).addAll(Arrays.asList("a","b","a",null));((Set)type.getField("flags").get(profile)).add(7);((Map)type.getField("dates").get(profile)).put("start",new java.util.Date(1000));s.persist(profile);s.commitTransaction();Object id=type.getField("id").get(profile);s.clear();
            profile=s.find(type,id);assertFalse(s.isLoaded(profile,"tags"));org.junit.Assert.assertEquals(4,s.count(profile,"tags"));assertFalse(s.isLoaded(profile,"tags"));
            com.codename1.orm.session.Query reusable=s.query(type).eq("id",id);try { reusable.containsElement("tags",42);fail("Wrong element type"); } catch(IllegalArgumentException expected) { assertTrue(expected.getMessage().contains("element")); }org.junit.Assert.assertSame(profile,reusable.first());org.junit.Assert.assertEquals(1,reusable.containsElement("tags","a").count());
            org.junit.Assert.assertSame(profile,s.query(type).containsElement("tags","a").first());org.junit.Assert.assertEquals(1,s.query(type).containsElement("tags",null).count());
            org.junit.Assert.assertEquals(Arrays.asList("a","b","a",null),reader.getMethod("tags",type).invoke(null,profile));org.junit.Assert.assertEquals(java.util.Collections.singleton(7),reader.getMethod("flags",type).invoke(null,profile));
            Map dates=(Map)reader.getMethod("dates",type).invoke(null,profile);s.beginTransaction();((java.util.Date)dates.get("start")).setTime(2000);((List)reader.getMethod("tags",type).invoke(null,profile)).remove(0);s.commitTransaction();s.clear();
            profile=s.find(type,id);org.junit.Assert.assertEquals(Arrays.asList("b","a",null),reader.getMethod("tags",type).invoke(null,profile));org.junit.Assert.assertEquals(2000,((java.util.Date)((Map)reader.getMethod("dates",type).invoke(null,profile)).get("start")).getTime());
            s.detach(profile);((List)reader.getMethod("tags",type).invoke(null,profile)).add("merged");s.beginTransaction();profile=s.merge(profile);s.commitTransaction();org.junit.Assert.assertEquals(4,s.count(profile,"tags"));
            s.beginTransaction();s.remove(profile);s.commitTransaction();org.junit.Assert.assertEquals(0,s.query(type).count());
        } finally { s.close();em.close();loader.close(); }
    }

    @Test
    public void elementCollectionNamesItsOwnerColumnAndValueTypeAndQuotedNamesAreUnwrapped() throws Exception {
        File classes=tmp.newFolder("ecnames");Map<String,String> sources=new java.util.LinkedHashMap<String,String>();
        // Hibernate-style quoting: the runtime quotes every identifier itself, so the
        // quotes must not become part of the name.
        sources.put("ecnames.Feed","package ecnames; import com.codename1.annotations.*; import com.codename1.annotations.db.*; @Entity(table=\"`ec_feed`\") public class Feed { @Id public long id; @Column(name=\"`signal`\") public String signal; @Column(name=\"\\\"order\\\"\") public int order; @ElementCollection(joinColumn=\"`feed_ref`\",column=\"\\\"note\\\"\",type=\"LONGTEXT\") @JoinTable(name=\"`ec_feed_note`\") public java.util.List<String> notes=new java.util.ArrayList<String>(); }");
        JavaSourceCompiler.compile(sources,classes,Arrays.asList(testClassesDir()));
        ProcessorContext ctx=runProcessor(classes,backendClasspath());assertFalse(ctx.getErrors().toString(),ctx.hasErrors());
        java.net.URLClassLoader loader=new java.net.URLClassLoader(new URL[]{classes.toURI().toURL()},getClass().getClassLoader());loader.loadClass("cn1app.BackendDaoBootstrap").newInstance();Class type=loader.loadClass("ecnames.Feed");
        com.codename1.backend.orm.EntityManager em=com.codename1.backend.orm.EntityManager.open(com.codename1.backend.Database.open(":memory:"));com.codename1.orm.session.Session s=em.openSession();
        try {
            s.createTables();
            org.junit.Assert.assertEquals("LONGTEXT",s.createNativeQuery("SELECT type FROM pragma_table_info('ec_feed_note') WHERE name='note'",String.class).first());
            org.junit.Assert.assertEquals(Long.valueOf(1),s.createNativeQuery("SELECT COUNT(*) FROM pragma_table_info('ec_feed_note') WHERE name='feed_ref'",Long.class).first());
            org.junit.Assert.assertEquals(Long.valueOf(1),s.createNativeQuery("SELECT COUNT(*) FROM pragma_table_info('ec_feed') WHERE name='signal'",Long.class).first());
            org.junit.Assert.assertTrue(s.schemaReport().getIssues().toString(),s.schemaReport().getIssues().isEmpty());
            s.beginTransaction();Object feed=type.newInstance();type.getField("signal").set(feed,"up");((List)type.getField("notes").get(feed)).add("first");s.persist(feed);s.commitTransaction();Object id=type.getField("id").get(feed);s.clear();
            feed=s.find(type,id);org.junit.Assert.assertEquals("up",type.getField("signal").get(feed));org.junit.Assert.assertEquals(1,s.count(feed,"notes"));org.junit.Assert.assertEquals("first",s.createNativeQuery("SELECT note FROM ec_feed_note WHERE feed_ref="+id,String.class).first());
        } finally { s.close();em.close();loader.close(); }
        // The owner column named in both places is ambiguous.
        File conflict=tmp.newFolder("ecconflict");sources.clear();
        sources.put("ecconflict.Feed","package ecconflict; import com.codename1.annotations.*; import com.codename1.annotations.db.*; @Entity public class Feed { @Id public long id; @ElementCollection(joinColumn=\"a\") @JoinTable(name=\"ec_conflict\",joinColumn=\"b\") public java.util.List<String> notes=new java.util.ArrayList<String>(); }");
        JavaSourceCompiler.compile(sources,conflict,Arrays.asList(testClassesDir()));
        ProcessorContext bad=runProcessor(conflict,backendClasspath());assertTrue(bad.hasErrors());assertTrue(bad.getErrors().toString(),bad.getErrors().toString().contains("ElementCollection.joinColumn"));
    }

    @Test
    public void jpqlAcceptsSupplementaryJavaIdentifiers() throws Exception {
        String letter="\ud801\udc00",entityName=letter+"Entity",field=letter+"Value",continuation="tail"+letter;
        File classes=tmp.newFolder();Map<String,String> sources=new java.util.LinkedHashMap<String,String>();
        sources.put("unicodejpql."+entityName,"package unicodejpql; import com.codename1.annotations.*; @Entity(table=\"unicode_jpql\") public class "+entityName+" { @Id public long id; @Column(name=\"value_text\") public String "+field+"; @Column(name=\"tail_text\") public String "+continuation+"; }");
        JavaSourceCompiler.compile(sources,classes,Arrays.asList(testClassesDir()));ProcessorContext client=runProcessor(classes);assertFalse(client.getErrors().toString(),client.hasErrors());ProcessorContext backend=runProcessor(classes,backendClasspath());assertFalse(backend.getErrors().toString(),backend.hasErrors());
        try(java.net.URLClassLoader loader=new java.net.URLClassLoader(new URL[]{classes.toURI().toURL()},getClass().getClassLoader())) {
            Class type=loader.loadClass("unicodejpql."+entityName);
            for(String suffix:Arrays.asList("Cn1Model","Cn1BackendModel")) {
                Map<String,com.codename1.impl.orm.EntityModel<?>> models=new java.util.LinkedHashMap<String,com.codename1.impl.orm.EntityModel<?>>();models.put(type.getName(),(com.codename1.impl.orm.EntityModel)loader.loadClass(type.getName()+suffix).newInstance());
                com.codename1.backend.Database db=com.codename1.backend.Database.open(":memory:");com.codename1.orm.session.Session session=new com.codename1.impl.orm.SessionImpl(new com.codename1.impl.orm.BackendSqlAccess(null,db,db.dialect()),models);
                try {
                    session.createTables();session.beginTransaction();Object entity=type.newInstance();type.getField(field).set(entity,"first");type.getField(continuation).set(entity,"tail");session.persist(entity);session.commitTransaction();
                    for(String alias:Arrays.asList("e",letter,"prefix"+letter)) for(String parameter:Arrays.asList(letter,"prefix"+letter)) {
                        org.junit.Assert.assertSame(entity,session.createQuery("select "+alias+" from unicodejpql."+entityName+" "+alias+" where "+alias+"."+field+"=:"+parameter,type).setParameter(parameter,"first").first());
                        org.junit.Assert.assertEquals("tail",session.createQuery("select "+alias+"."+continuation+" from "+entityName+" "+alias,String.class).first());
                    }
                    session.beginTransaction();org.junit.Assert.assertEquals(1,session.createQuery("update "+entityName+" "+letter+" set "+letter+"."+field+"=:"+letter).setParameter(letter,"updated").executeUpdate());session.commitTransaction();
                    org.junit.Assert.assertEquals("updated",session.createQuery("select e."+field+" from "+entityName+" e",String.class).first());
                    for(String invalid:Arrays.asList("\ud801","\udc00","\ud83d\ude00")) {
                        org.junit.Assert.assertThrows(IllegalArgumentException.class,()->session.createQuery("select "+invalid+" from "+entityName+" "+invalid));
                        org.junit.Assert.assertThrows(IllegalArgumentException.class,()->session.createQuery("select e from "+entityName+" e where e."+field+"=:"+invalid));
                    }
                } finally { session.close();db.close(); }
            }
        }
    }

    @Test
    public void elementMapKeyLimitsCountUnicodeCharacters() throws Exception {
        File classes=tmp.newFolder();Map<String,String> sources=new java.util.LinkedHashMap<String,String>();
        sources.put("unicodekeys.Entry","package unicodekeys; import com.codename1.annotations.*; import com.codename1.annotations.db.*; @Entity(table=\"unicode_key_entries\") public class Entry { @Id public long id; @ElementCollection public java.util.Map<String,String> values=new java.util.LinkedHashMap<String,String>(); }");
        JavaSourceCompiler.compile(sources,classes,Arrays.asList(testClassesDir()));ProcessorContext client=runProcessor(classes);assertFalse(client.getErrors().toString(),client.hasErrors());ProcessorContext backend=runProcessor(classes,backendClasspath());assertFalse(backend.getErrors().toString(),backend.hasErrors());
        String boundary=new String(new char[255]).replace("\0","\ud83d\ude00"),oversize=boundary+"a";
        try(java.net.URLClassLoader loader=new java.net.URLClassLoader(new URL[]{classes.toURI().toURL()},getClass().getClassLoader())) {
            Class type=loader.loadClass("unicodekeys.Entry");
            for(String suffix:Arrays.asList("Cn1Model","Cn1BackendModel")) {
                Map<String,com.codename1.impl.orm.EntityModel<?>> models=new java.util.LinkedHashMap<String,com.codename1.impl.orm.EntityModel<?>>();models.put(type.getName(),(com.codename1.impl.orm.EntityModel)loader.loadClass(type.getName()+suffix).newInstance());
                com.codename1.backend.Database db=com.codename1.backend.Database.open(":memory:");com.codename1.orm.session.Session session=new com.codename1.impl.orm.SessionImpl(new com.codename1.impl.orm.BackendSqlAccess(null,db,db.dialect()),models);
                try {
                    session.createTables();session.beginTransaction();Object entry=type.newInstance();((Map)type.getField("values").get(entry)).put(boundary,"ok");session.persist(entry);session.commitTransaction();Object id=type.getField("id").get(entry);session.clear();
                    entry=session.find(type,id);session.initialize(entry,"values");org.junit.Assert.assertEquals("ok",((Map)type.getField("values").get(entry)).get(boundary));
                    session.beginTransaction();((Map)type.getField("values").get(entry)).put(oversize,"invalid");org.junit.Assert.assertThrows(com.codename1.orm.session.PersistenceException.class,session::flush);session.rollbackTransaction();
                    entry=session.find(type,id);session.initialize(entry,"values");org.junit.Assert.assertEquals(1,((Map)type.getField("values").get(entry)).size());
                } finally { session.close();db.close(); }
            }
        }
    }

    @Test
    public void orderedListsAndEntityMapsRoundTripWithoutLosingDuplicateLinks() throws Exception {
        File classes=tmp.newFolder("collections");Map<String,String> sources=new java.util.LinkedHashMap<String,String>();
        sources.put("collections.Thing","package collections; import com.codename1.annotations.*; import com.codename1.annotations.db.*; @Entity(table=\"collection_things\") public class Thing { @Id public long id; public String label; }");
        sources.put("collections.Box","package collections; import com.codename1.annotations.*; import com.codename1.annotations.db.*; @Entity(table=\"collection_boxes\") public class Box { @Id public long id; @Version public long version; @ManyToMany(cascade=CascadeType.PERSIST) @OrderColumn public java.util.List<Thing> sequence=new java.util.ArrayList<Thing>(); @ManyToMany(cascade=CascadeType.PERSIST) public java.util.List<Thing> bag=new java.util.ArrayList<Thing>(); @ManyToMany(cascade=CascadeType.PERSIST) @OrderBy(\"label DESC\") public java.util.List<Thing> sorted=new java.util.ArrayList<Thing>(); @OneToMany(cascade=CascadeType.PERSIST) @MapKey(name=\"label\") public java.util.Map<String,Thing> named=new java.util.LinkedHashMap<String,Thing>(); }");
        sources.put("collections.Reader","package collections; public class Reader { public static java.util.List<Thing> sequence(Box b) { return b.sequence; } public static java.util.Map<String,Thing> named(Box b) { return b.named; } }");
        JavaSourceCompiler.compile(sources,classes,Arrays.asList(testClassesDir()));
        ProcessorContext client=runProcessor(classes);assertFalse(client.getErrors().toString(),client.hasErrors());
        ProcessorContext ctx=runProcessor(classes,backendClasspath());assertFalse(ctx.getErrors().toString(),ctx.hasErrors());
        java.net.URLClassLoader loader=new java.net.URLClassLoader(new URL[]{classes.toURI().toURL()},getClass().getClassLoader());loader.loadClass("cn1app.BackendDaoBootstrap").newInstance();
        Class boxType=loader.loadClass("collections.Box"),thingType=loader.loadClass("collections.Thing"),reader=loader.loadClass("collections.Reader");
        com.codename1.backend.orm.EntityManager em=com.codename1.backend.orm.EntityManager.open(com.codename1.backend.Database.open(":memory:"));com.codename1.orm.session.Session s=em.openSession();
        try {
            s.createTables();s.beginTransaction();Object box=boxType.newInstance(),a=thingType.newInstance(),b=thingType.newInstance();thingType.getField("label").set(a,"a");thingType.getField("label").set(b,"b");
            List sequence=(List)boxType.getField("sequence").get(box);sequence.add(a);sequence.add(b);sequence.add(a);Map named=(Map)boxType.getField("named").get(box);named.put("a",a);named.put("b",b);
            ((List)boxType.getField("bag").get(box)).addAll(Arrays.asList(a,b,a));((List)boxType.getField("sorted").get(box)).addAll(Arrays.asList(a,b,a));
            s.persist(box);s.commitTransaction();Object id=boxType.getField("id").get(box);s.clear();box=s.find(boxType,id);
            assertFalse(s.isLoaded(box,"sequence"));sequence=(List)reader.getMethod("sequence",boxType).invoke(null,box);org.junit.Assert.assertSame(sequence.get(0),sequence.get(2));
            named=(Map)reader.getMethod("named",boxType).invoke(null,box);org.junit.Assert.assertSame(sequence.get(0),named.get("a"));org.junit.Assert.assertSame(sequence.get(1),named.get("b"));
            s.beginTransaction();Object first=sequence.remove(0);sequence.add(first);s.commitTransaction();s.clear();box=s.find(boxType,id);
            sequence=(List)reader.getMethod("sequence",boxType).invoke(null,box);org.junit.Assert.assertEquals("b",thingType.getField("label").get(sequence.get(0)));org.junit.Assert.assertSame(sequence.get(1),sequence.get(2));
            s.initialize(box,"bag");s.initialize(box,"sorted");List bag=(List)boxType.getField("bag").get(box),sorted=(List)boxType.getField("sorted").get(box);
            org.junit.Assert.assertEquals(3,bag.size());org.junit.Assert.assertSame(bag.get(0),bag.get(2));
            org.junit.Assert.assertEquals("b",thingType.getField("label").get(sorted.get(0)));org.junit.Assert.assertSame(sorted.get(1),sorted.get(2));
            s.beginTransaction();bag.remove(0);bag.add(bag.get(0));bag.add(bag.get(1));s.commitTransaction();s.clear();box=s.find(boxType,id);s.initialize(box,"bag");
            bag=(List)boxType.getField("bag").get(box);org.junit.Assert.assertEquals(4,bag.size());org.junit.Assert.assertSame(bag.get(0),bag.get(2));org.junit.Assert.assertSame(bag.get(1),bag.get(3));
            org.junit.Assert.assertEquals(3,s.count(box,"sequence"));s.beginTransaction();s.remove(box);s.commitTransaction();org.junit.Assert.assertEquals(2,s.query(thingType).count());
        } finally { s.close();em.close();loader.close(); }
    }

    @Test
    public void polymorphicSingleTableInheritancePreservesIdentityAndSubtypeQueries() throws Exception {
        File classes=tmp.newFolder("inheritance");Map<String,String> sources=new java.util.LinkedHashMap<String,String>();
        sources.put("hierarchy.Animal","package hierarchy; import com.codename1.annotations.*; import com.codename1.annotations.db.*; @Entity(table=\"hierarchy_animals\") @Inheritance public abstract class Animal { @Id public long id; @Version public long version; public String name; public long counter; @DbTransient public int callbacks; @PrePersist public void baseCallback() { callbacks++; } }");
        sources.put("hierarchy.Cat","package hierarchy; import com.codename1.annotations.*; import com.codename1.annotations.db.*; @Entity @DiscriminatorValue(\"cat\") public class Cat extends Animal { public int lives; @PrePersist public void catCallback() { callbacks+=10; } }");
        sources.put("hierarchy.Dog","package hierarchy; import com.codename1.annotations.*; import com.codename1.annotations.db.*; @Entity @DiscriminatorValue(\"dog\") public class Dog extends Animal { public String breed; @ManyToOne(fetch=FetchType.LAZY,cascade=CascadeType.PERSIST) public Keeper keeper; }");
        sources.put("hierarchy.Keeper","package hierarchy; import com.codename1.annotations.*; import com.codename1.annotations.db.*; @Entity(table=\"hierarchy_keepers\") public class Keeper { @Id public long id; public String name; }");
        sources.put("hierarchy.Shelter","package hierarchy; import com.codename1.annotations.*; import com.codename1.annotations.db.*; @Entity(table=\"hierarchy_shelters\") public class Shelter { @Id public long id; @OneToMany(cascade=CascadeType.ALL,orphanRemoval=true) public java.util.List<Animal> animals=new java.util.ArrayList<Animal>(); }");
        sources.put("hierarchy.Reader","package hierarchy; public class Reader { public static Keeper keeper(Dog d) { return d.keeper; } public static java.util.List<Animal> animals(Shelter s) { return s.animals; } }");
        JavaSourceCompiler.compile(sources,classes,Arrays.asList(testClassesDir()));
        ProcessorContext client=runProcessor(classes);assertFalse(client.getErrors().toString(),client.hasErrors());
        ProcessorContext ctx=runProcessor(classes,backendClasspath());assertFalse(ctx.getErrors().toString(),ctx.hasErrors());
        java.net.URLClassLoader loader=new java.net.URLClassLoader(new URL[]{classes.toURI().toURL()},getClass().getClassLoader());
        loader.loadClass("cn1app.BackendDaoBootstrap").newInstance();Class base=loader.loadClass("hierarchy.Animal"),catType=loader.loadClass("hierarchy.Cat"),dogType=loader.loadClass("hierarchy.Dog"),keeperType=loader.loadClass("hierarchy.Keeper"),shelterType=loader.loadClass("hierarchy.Shelter"),reader=loader.loadClass("hierarchy.Reader");
        com.codename1.backend.orm.EntityManager em=com.codename1.backend.orm.EntityManager.open(com.codename1.backend.Database.open(":memory:"));
        com.codename1.orm.session.Session s=em.openSession();
        try {
            em.createTables();s.validateSchema();s.beginTransaction();
            Object cat=catType.newInstance(),dog=dogType.newInstance(),keeper=keeperType.newInstance(),shelter=shelterType.newInstance();
            base.getField("name").set(cat,"Milo");catType.getField("lives").setInt(cat,9);base.getField("name").set(dog,"Fido");dogType.getField("breed").set(dog,"terrier");dogType.getField("keeper").set(dog,keeper);
            List animals=(List)shelterType.getField("animals").get(shelter);animals.add(cat);animals.add(dog);s.persist(shelter);s.commitTransaction();
            org.junit.Assert.assertEquals(11,base.getField("callbacks").getInt(cat));
            Object catId=base.getField("id").get(cat),dogId=base.getField("id").get(dog),shelterId=shelterType.getField("id").get(shelter);s.clear();
            Object foundCat=s.find(base,catId);org.junit.Assert.assertEquals(catType,foundCat.getClass());org.junit.Assert.assertSame(foundCat,s.find(catType,catId));
            org.junit.Assert.assertNull(s.find(dogType,catId));org.junit.Assert.assertEquals(2,s.query(base).count());org.junit.Assert.assertEquals(1,s.query(catType).count());
            s.beginTransaction();assertFalse(s.increment(catType,dogId,"counter",5));s.commitTransaction();
            Object sibling=s.find(dogType,dogId);org.junit.Assert.assertEquals(0,base.getField("counter").getLong(sibling));org.junit.Assert.assertEquals(0,base.getField("version").getLong(sibling));
            s.beginTransaction();assertFalse(s.increment(catType,dogId,"counter",5));assertTrue(s.increment(catType,catId,"counter",2));s.commitTransaction();
            org.junit.Assert.assertEquals(0,base.getField("counter").getLong(sibling));org.junit.Assert.assertEquals(0,base.getField("version").getLong(sibling));org.junit.Assert.assertEquals(2,base.getField("counter").getLong(foundCat));
            s.beginTransaction();assertTrue(s.increment(base,dogId,"counter",3));s.commitTransaction();org.junit.Assert.assertEquals(3,base.getField("counter").getLong(sibling));
            Object foundDog=s.find(base,dogId);assertFalse(s.isLoaded(foundDog,"keeper"));org.junit.Assert.assertNotNull(reader.getMethod("keeper",dogType).invoke(null,foundDog));
            List loaded=(List)reader.getMethod("animals",shelterType).invoke(null,s.find(shelterType,shelterId));org.junit.Assert.assertEquals(2,loaded.size());
            s.beginTransaction();catType.getField("lives").setInt(foundCat,8);s.commitTransaction();s.clear();org.junit.Assert.assertEquals(8,catType.getField("lives").getInt(s.find(base,catId)));
            s.beginTransaction();org.junit.Assert.assertEquals(1,s.createQuery("update Cat c set c.name = :name").setParameter("name","Kitty").executeUpdate());s.commitTransaction();s.clear();
            org.junit.Assert.assertEquals("Fido",base.getField("name").get(s.find(base,dogId)));
            s.beginTransaction();s.remove(s.find(shelterType,shelterId));s.commitTransaction();org.junit.Assert.assertEquals(0,s.query(base).count());
        } finally { s.close();em.close();loader.close(); }
    }

    @Test
    public void booleanConvertersAcceptDomainParameters() throws Exception {
        File classes=tmp.newFolder("logicalconverter");Map<String,String> sources=new java.util.LinkedHashMap<String,String>();
        sources.put("logicalconverter.Flag","package logicalconverter; public enum Flag { YES, NO, MISSING }");
        sources.put("logicalconverter.Converter","package logicalconverter; public class Converter implements com.codename1.orm.session.AttributeConverter<Flag,Boolean> { public Boolean toDatabase(Flag f) { return f==null||f==Flag.MISSING?null:f==Flag.YES; } public Flag fromDatabase(Boolean b) { return b==null?Flag.MISSING:b?Flag.YES:Flag.NO; } }");
        sources.put("logicalconverter.Entry","package logicalconverter; import com.codename1.annotations.*; import com.codename1.annotations.db.*; @Entity public class Entry { @Id public long id; @Convert(converter=Converter.class,storageType=Boolean.class) public Flag flag=Flag.YES; public boolean plain=true; }");
        JavaSourceCompiler.compile(sources,classes,Arrays.asList(testClassesDir()));ProcessorContext client=runProcessor(classes);assertFalse(client.getErrors().toString(),client.hasErrors());ProcessorContext backend=runProcessor(classes,backendClasspath());assertFalse(backend.getErrors().toString(),backend.hasErrors());
        try(java.net.URLClassLoader loader=new java.net.URLClassLoader(new URL[]{classes.toURI().toURL()},getClass().getClassLoader())) {
            Class type=loader.loadClass("logicalconverter.Entry"),flag=loader.loadClass("logicalconverter.Flag");Object yes=Enum.valueOf(flag,"YES"),no=Enum.valueOf(flag,"NO"),missing=Enum.valueOf(flag,"MISSING");
            for(String suffix:Arrays.asList("Cn1Model","Cn1BackendModel")) {
                Map<String,com.codename1.impl.orm.EntityModel<?>> models=new java.util.LinkedHashMap<String,com.codename1.impl.orm.EntityModel<?>>();models.put(type.getName(),(com.codename1.impl.orm.EntityModel)loader.loadClass(type.getName()+suffix).newInstance());
                com.codename1.backend.Database db=com.codename1.backend.Database.open(":memory:");com.codename1.orm.session.Session session=new com.codename1.impl.orm.SessionImpl(new com.codename1.impl.orm.BackendSqlAccess(null,db,db.dialect()),models);
                try {
                    session.createTables();session.beginTransaction();session.persist(type.newInstance());session.commitTransaction();
                    for(String predicate:Arrays.asList("e.flag=:flag",":flag=e.flag","e.flag in (:flag)","e.flag=coalesce(:flag,e.flag)")) org.junit.Assert.assertEquals(predicate,1,session.createQuery("select e from Entry e where "+predicate).setParameter("flag",predicate.contains(" in ")?Arrays.asList(yes):yes).list().size());
                    org.junit.Assert.assertEquals(1,session.query(type).eq("flag",yes).count());
                    org.junit.Assert.assertEquals(0,session.createQuery("select e from Entry e where e.flag=:flag").setParameter("flag",missing).list().size());
                    for(Object invalid:Arrays.asList("YES",Boolean.TRUE,1L)) org.junit.Assert.assertThrows(IllegalArgumentException.class,()->session.createQuery("select e from Entry e where e.flag=:flag").setParameter("flag",invalid).list());
                    org.junit.Assert.assertThrows(IllegalArgumentException.class,()->session.createQuery("select e from Entry e where e.plain=:flag").setParameter("flag",1L).list());
                    org.junit.Assert.assertEquals(1,session.query(type).eq("plain",Boolean.TRUE).count());
                    org.junit.Assert.assertEquals(1,session.query(type).in("flag",new Object[]{yes,no}).count());
                    org.junit.Assert.assertEquals(0,session.query(type).eq("plain",null).count());
                    for(Object invalid:Arrays.asList(0L,1L,2L,1.0,"true")) {
                        com.codename1.orm.session.Query reusable=session.query(type);
                        org.junit.Assert.assertThrows(IllegalArgumentException.class,()->reusable.eq("plain",invalid));
                        org.junit.Assert.assertThrows(IllegalArgumentException.class,()->reusable.in("plain",new Object[]{Boolean.TRUE,invalid}));
                        org.junit.Assert.assertEquals(1,reusable.count());
                        for(String predicate:Arrays.asList("e.plain=:flag","e.plain in (:flag)","coalesce(e.plain,false)=:flag")) org.junit.Assert.assertThrows(IllegalArgumentException.class,()->session.createQuery("select e from Entry e where "+predicate).setParameter("flag",predicate.contains(" in ")?new Object[]{invalid}:invalid).list());
                        session.beginTransaction();org.junit.Assert.assertThrows(IllegalArgumentException.class,()->session.createQuery("update Entry e set e.plain=:flag").setParameter("flag",invalid).executeUpdate());assertFalse(session.isRollbackOnly());session.commitTransaction();
                    }
                    for(boolean value:new boolean[]{false,true}) { session.beginTransaction();org.junit.Assert.assertEquals(1,session.createQuery("update Entry e set e.plain=:flag").setParameter("flag",value).executeUpdate());session.commitTransaction();org.junit.Assert.assertEquals(1,session.createQuery("select e from Entry e where e.plain="+value).list().size()); }
                    session.beginTransaction();org.junit.Assert.assertEquals(1,session.createQuery("update Entry e set e.flag=:flag").setParameter("flag",no).executeUpdate());session.commitTransaction();org.junit.Assert.assertEquals(no,session.createQuery("select e.flag from Entry e",flag).first());
                } finally { session.close();db.close(); }
            }
        }
    }

    @Test
    public void replacingUnloadedOrphansFlushesOwnershipMoves() throws Exception {
        for(boolean many:Arrays.asList(false,true)) {
            File classes=tmp.newFolder();Map<String,String> sources=new java.util.LinkedHashMap<String,String>();String imports="package movedorphan; import com.codename1.annotations.*; import com.codename1.annotations.db.*; ";
            sources.put("movedorphan.Parent",imports+"@Entity public class Parent { @Id public long id; @"+(many?"OneToMany":"OneToOne")+"(mappedBy=\"parent\",fetch=FetchType.LAZY,orphanRemoval=true) public "+(many?"java.util.List<Child>":"Child")+" children; public void clearChildren() { children="+(many?"new java.util.ArrayList<Child>()":"null")+"; } }");
            sources.put("movedorphan.Child",imports+"@Entity public class Child { @Id public long id; @"+(many?"ManyToOne":"OneToOne")+" public Parent parent; }");
            JavaSourceCompiler.compile(sources,classes,Arrays.asList(testClassesDir()));ProcessorContext client=runProcessor(classes);assertFalse(client.getErrors().toString(),client.hasErrors());ProcessorContext backend=runProcessor(classes,backendClasspath());assertFalse(backend.getErrors().toString(),backend.hasErrors());
            try(java.net.URLClassLoader loader=new java.net.URLClassLoader(new URL[]{classes.toURI().toURL()},getClass().getClassLoader())) {
                Class parent=loader.loadClass("movedorphan.Parent"),child=loader.loadClass("movedorphan.Child");
                for(String suffix:Arrays.asList("Cn1Model","Cn1BackendModel")) {
                    Map<String,com.codename1.impl.orm.EntityModel<?>> models=new java.util.LinkedHashMap<String,com.codename1.impl.orm.EntityModel<?>>();for(Class type:Arrays.asList(parent,child)) models.put(type.getName(),(com.codename1.impl.orm.EntityModel)loader.loadClass(type.getName()+suffix).newInstance());
                    com.codename1.backend.Database db=com.codename1.backend.Database.open(":memory:");com.codename1.orm.session.Session session=new com.codename1.impl.orm.SessionImpl(new com.codename1.impl.orm.BackendSqlAccess(null,db,db.dialect()),models);
                    try {
                        session.createTables();session.beginTransaction();Object oldParent=parent.newInstance(),newParent=parent.newInstance(),item=child.newInstance();child.getField("parent").set(item,oldParent);session.persist(oldParent);session.persist(newParent);session.persist(item);session.commitTransaction();Object oldId=parent.getField("id").get(oldParent),newId=parent.getField("id").get(newParent),childId=child.getField("id").get(item);session.clear();
                        oldParent=session.find(parent,oldId);newParent=session.find(parent,newId);item=session.find(child,childId);assertFalse(session.isLoaded(oldParent,"children"));session.beginTransaction();child.getField("parent").set(item,newParent);parent.getMethod("clearChildren").invoke(oldParent);session.commitTransaction();session.clear();
                        item=session.find(child,childId);org.junit.Assert.assertNotNull("Moving ownership must not delete the child",item);org.junit.Assert.assertEquals(newId,parent.getField("id").get(child.getField("parent").get(item)));org.junit.Assert.assertEquals(0,session.count(session.find(parent,oldId),"children"));org.junit.Assert.assertEquals(1,session.count(session.find(parent,newId),"children"));
                        session.clear();newParent=session.find(parent,newId);assertFalse(session.isLoaded(newParent,"children"));session.beginTransaction();parent.getMethod("clearChildren").invoke(newParent);session.commitTransaction();org.junit.Assert.assertEquals(0,session.query(child).count());
                    } finally { session.close();db.close(); }
                }
            }
        }
    }

    @Test
    public void removingParentsReconcilesPendingOwnershipMoves() throws Exception {
        for(boolean many:Arrays.asList(false,true)) for(boolean destination:Arrays.asList(false,true)) {
            File classes=tmp.newFolder();Map<String,String> sources=new java.util.LinkedHashMap<String,String>();String imports="package movedorphan; import com.codename1.annotations.*; import com.codename1.annotations.db.*; ";
            sources.put("movedorphan.Parent",imports+"@Entity public class Parent { @Id public long id; @"+(many?"OneToMany":"OneToOne")+"(mappedBy=\"parent\",fetch=FetchType.LAZY,cascade=CascadeType.REMOVE) public "+(many?"java.util.List<Child>":"Child")+" children; public void clearChildren() { children="+(many?"new java.util.ArrayList<Child>()":"null")+"; } }");
            sources.put("movedorphan.Child",imports+"@Entity public class Child { @Id public long id; @"+(many?"ManyToOne":"OneToOne")+" public Parent parent; }");
            JavaSourceCompiler.compile(sources,classes,Arrays.asList(testClassesDir()));ProcessorContext client=runProcessor(classes);assertFalse(client.getErrors().toString(),client.hasErrors());ProcessorContext backend=runProcessor(classes,backendClasspath());assertFalse(backend.getErrors().toString(),backend.hasErrors());
            try(java.net.URLClassLoader loader=new java.net.URLClassLoader(new URL[]{classes.toURI().toURL()},getClass().getClassLoader())) {
                Class parent=loader.loadClass("movedorphan.Parent"),child=loader.loadClass("movedorphan.Child");
                for(String suffix:Arrays.asList("Cn1Model","Cn1BackendModel")) {
                    Map<String,com.codename1.impl.orm.EntityModel<?>> models=new java.util.LinkedHashMap<String,com.codename1.impl.orm.EntityModel<?>>();for(Class type:Arrays.asList(parent,child)) models.put(type.getName(),(com.codename1.impl.orm.EntityModel)loader.loadClass(type.getName()+suffix).newInstance());
                    com.codename1.backend.Database db=com.codename1.backend.Database.open(":memory:");com.codename1.orm.session.Session session=new com.codename1.impl.orm.SessionImpl(new com.codename1.impl.orm.BackendSqlAccess(null,db,db.dialect()),models);
                    try {
                        session.createTables();session.beginTransaction();Object oldParent=parent.newInstance(),newParent=parent.newInstance(),item=child.newInstance();child.getField("parent").set(item,oldParent);session.persist(oldParent);session.persist(newParent);session.persist(item);session.commitTransaction();Object oldId=parent.getField("id").get(oldParent),newId=parent.getField("id").get(newParent),childId=child.getField("id").get(item);session.clear();
                        oldParent=session.find(parent,oldId);newParent=session.find(parent,newId);item=session.find(child,childId);assertFalse(session.isLoaded(oldParent,"children"));session.beginTransaction();child.getField("parent").set(item,newParent);session.remove(destination?newParent:oldParent);session.commitTransaction();session.clear();
                        item=session.find(child,childId);
                        if(destination) { org.junit.Assert.assertNull(item);org.junit.Assert.assertNotNull(session.find(parent,oldId)); }
                        else { org.junit.Assert.assertNotNull("Moved child must survive removal of its old parent",item);org.junit.Assert.assertEquals(newId,parent.getField("id").get(child.getField("parent").get(item)));org.junit.Assert.assertNull(session.find(parent,oldId)); }
                        session.clear();Object remaining=session.find(parent,destination?oldId:newId);session.beginTransaction();session.remove(remaining);session.commitTransaction();org.junit.Assert.assertEquals(0,session.query(child).count());

                    } finally { session.close();db.close(); }
                }
            }
        }
    }

    @Test
    public void removingInverseParentsReconcilesPendingJoinTableMoves() throws Exception {
        File classes=tmp.newFolder();Map<String,String> sources=new java.util.LinkedHashMap<String,String>();
        String imports="package joinmoves; import com.codename1.annotations.*; import com.codename1.annotations.db.*; ";
        sources.put("joinmoves.Parent",imports+"@Entity public class Parent { @Id public long id; @ManyToMany(mappedBy=\"parents\",fetch=FetchType.LAZY,cascade=CascadeType.REMOVE) public java.util.List<Child> children=new java.util.ArrayList<Child>(); }");
        sources.put("joinmoves.Child",imports+"@Entity public class Child { @Id public long id; @ManyToMany(fetch=FetchType.LAZY) public java.util.List<Parent> parents=new java.util.ArrayList<Parent>(); }");
        JavaSourceCompiler.compile(sources,classes,Arrays.asList(testClassesDir()));ProcessorContext client=runProcessor(classes);assertFalse(client.getErrors().toString(),client.hasErrors());ProcessorContext backend=runProcessor(classes,backendClasspath());assertFalse(backend.getErrors().toString(),backend.hasErrors());
        try(java.net.URLClassLoader loader=new java.net.URLClassLoader(new URL[]{classes.toURI().toURL()},getClass().getClassLoader())) {
            Class parent=loader.loadClass("joinmoves.Parent"),child=loader.loadClass("joinmoves.Child");
            for(String suffix:Arrays.asList("Cn1Model","Cn1BackendModel")) for(boolean destination:Arrays.asList(false,true)) for(boolean preloaded:Arrays.asList(false,true)) {
                Map<String,com.codename1.impl.orm.EntityModel<?>> models=new java.util.LinkedHashMap<String,com.codename1.impl.orm.EntityModel<?>>();
                for(Class type:Arrays.asList(parent,child)) models.put(type.getName(),(com.codename1.impl.orm.EntityModel)loader.loadClass(type.getName()+suffix).newInstance());
                com.codename1.backend.Database db=com.codename1.backend.Database.open(":memory:");com.codename1.orm.session.Session session=new com.codename1.impl.orm.SessionImpl(new com.codename1.impl.orm.BackendSqlAccess(null,db,db.dialect()),models);
                try {
                    session.createTables();session.beginTransaction();Object oldParent=parent.newInstance(),newParent=parent.newInstance(),item=child.newInstance();
                    ((java.util.List)child.getField("parents").get(item)).add(oldParent);session.persist(oldParent);session.persist(newParent);session.persist(item);session.commitTransaction();
                    Object oldId=parent.getField("id").get(oldParent),newId=parent.getField("id").get(newParent),childId=child.getField("id").get(item);session.clear();
                    oldParent=session.find(parent,oldId);newParent=session.find(parent,newId);item=session.find(child,childId);
                    assertFalse(session.isLoaded(oldParent,"children"));
                    if(preloaded) { session.initialize(oldParent,"children");session.initialize(newParent,"children"); }
                    session.initialize(item,"parents");session.beginTransaction();
                    java.util.List parents=(java.util.List)child.getField("parents").get(item);parents.clear();parents.add(newParent);
                    session.remove(destination?newParent:oldParent);session.commitTransaction();session.clear();
                    item=session.find(child,childId);
                    if(destination) { org.junit.Assert.assertNull(item);org.junit.Assert.assertNotNull(session.find(parent,oldId)); }
                    else { org.junit.Assert.assertNotNull("Pending join removal must preserve the child",item);session.initialize(item,"parents");org.junit.Assert.assertEquals(1,((java.util.List)child.getField("parents").get(item)).size());org.junit.Assert.assertEquals(newId,parent.getField("id").get(((java.util.List)child.getField("parents").get(item)).get(0))); }
                    session.clear();Object remaining=session.find(parent,destination?oldId:newId);session.beginTransaction();session.remove(remaining);session.commitTransaction();org.junit.Assert.assertEquals(0,session.query(child).count());
                } finally { session.close();db.close(); }
            }
        }
    }

    @Test
    public void owningToOneCountsUsePersistedForeignKeys() throws Exception {
        for(boolean composite:Arrays.asList(false,true)) {
            File classes=tmp.newFolder();Map<String,String> sources=new java.util.LinkedHashMap<String,String>();String imports="package storedcount; import com.codename1.annotations.*; import com.codename1.annotations.db.*; ";
            String id=composite?"@EmbeddedId public Key id=new Key();":"@Id(autoIncrement=false) public long id;";
            sources.put("storedcount.Key",imports+"@Embeddable public class Key { public long first,second; }");
            sources.put("storedcount.Parent",imports+"@Entity public class Parent { "+id+" @ManyToOne(fetch=FetchType.LAZY) public Child child; public void setChild(Child value) { child=value; } }");
            sources.put("storedcount.Child",imports+"@Entity public class Child { "+id+" }");
            JavaSourceCompiler.compile(sources,classes,Arrays.asList(testClassesDir()));ProcessorContext client=runProcessor(classes);assertFalse(client.getErrors().toString(),client.hasErrors());ProcessorContext backend=runProcessor(classes,backendClasspath());assertFalse(backend.getErrors().toString(),backend.hasErrors());
            try(java.net.URLClassLoader loader=new java.net.URLClassLoader(new URL[]{classes.toURI().toURL()},getClass().getClassLoader())) {
                Class parent=loader.loadClass("storedcount.Parent"),child=loader.loadClass("storedcount.Child");
                for(String suffix:Arrays.asList("Cn1Model","Cn1BackendModel")) {
                    Map<String,com.codename1.impl.orm.EntityModel<?>> models=new java.util.LinkedHashMap<String,com.codename1.impl.orm.EntityModel<?>>();for(Class type:Arrays.asList(parent,child)) models.put(type.getName(),(com.codename1.impl.orm.EntityModel)loader.loadClass(type.getName()+suffix).newInstance());
                    com.codename1.backend.Database db=com.codename1.backend.Database.open(":memory:");com.codename1.orm.session.Session session=new com.codename1.impl.orm.SessionImpl(new com.codename1.impl.orm.BackendSqlAccess(null,db,db.dialect()),models);
                    try {
                        session.createTables();session.beginTransaction();Object owner=parent.newInstance(),target=child.newInstance();session.persist(target);parent.getField("child").set(owner,target);session.persist(owner);session.commitTransaction();Object idValue=parent.getField("id").get(owner);session.clear();
                        parent.getField("child").set(owner,null);org.junit.Assert.assertEquals(1,session.count(owner,"child"));
                        Object managed=session.find(parent,idValue);assertFalse(session.isLoaded(managed,"child"));org.junit.Assert.assertEquals(1,session.count(managed,"child"));assertFalse(session.isLoaded(managed,"child"));
                        session.beginTransaction();parent.getMethod("setChild",child).invoke(managed,new Object[]{null});org.junit.Assert.assertEquals(0,session.count(managed,"child"));session.commitTransaction();session.clear();parent.getField("child").set(owner,target);org.junit.Assert.assertEquals(0,session.count(owner,"child"));
                        managed=session.find(parent,idValue);session.beginTransaction();session.remove(managed);session.commitTransaction();org.junit.Assert.assertEquals(0,session.count(owner,"child"));
                    } finally { session.close();db.close(); }
                }
            }
        }
    }

    @Test
    public void scalarAggregatesPreserveNonNullGuarantees() throws Exception {
        File classes=tmp.newFolder("scalarnonnull");Map<String,String> sources=new java.util.LinkedHashMap<String,String>();
        String imports="package scalarnonnull; import com.codename1.annotations.*; ";
        sources.put("scalarnonnull.Entry",imports+"@Entity public class Entry { @Id public long id; public long counter; }");
        sources.put("scalarnonnull.Other",imports+"@Entity public class Other { @Id public long id; }");
        JavaSourceCompiler.compile(sources,classes,Arrays.asList(testClassesDir()));ProcessorContext client=runProcessor(classes);assertFalse(client.getErrors().toString(),client.hasErrors());ProcessorContext backend=runProcessor(classes,backendClasspath());assertFalse(backend.getErrors().toString(),backend.hasErrors());
        try(java.net.URLClassLoader loader=new java.net.URLClassLoader(new URL[]{classes.toURI().toURL()},getClass().getClassLoader())) {
            Class entry=loader.loadClass("scalarnonnull.Entry"),other=loader.loadClass("scalarnonnull.Other");
            for(String suffix:Arrays.asList("Cn1Model","Cn1BackendModel")) {
                Map<String,com.codename1.impl.orm.EntityModel<?>> models=new java.util.LinkedHashMap<String,com.codename1.impl.orm.EntityModel<?>>();for(Class type:Arrays.asList(entry,other)) models.put(type.getName(),(com.codename1.impl.orm.EntityModel)loader.loadClass(type.getName()+suffix).newInstance());
                com.codename1.backend.Database db=com.codename1.backend.Database.open(":memory:");com.codename1.orm.session.Session session=new com.codename1.impl.orm.SessionImpl(new com.codename1.impl.orm.BackendSqlAccess(null,db,db.dialect()),models);
                try {
                    session.createTables();session.beginTransaction();Object entity=entry.newInstance();session.persist(entity);session.commitTransaction();Object id=entry.getField("id").get(entity);
                    for(String selection:Arrays.asList("count(i.id)","coalesce(sum(i.id),0)")) {
                        session.beginTransaction();org.junit.Assert.assertEquals(1,session.createQuery("update Entry e set e.counter=(select "+selection+" from Other i)").executeUpdate());session.commitTransaction();session.clear();org.junit.Assert.assertEquals(0,entry.getField("counter").getLong(session.find(entry,id)));
                    }
                    session.beginTransaction();session.persist(other.newInstance());session.persist(other.newInstance());session.commitTransaction();
                    session.beginTransaction();org.junit.Assert.assertEquals(1,session.createQuery("update Entry e set e.counter=(select count(i.id)+:delta from Other i)").setParameter("delta",3L).executeUpdate());session.commitTransaction();session.clear();org.junit.Assert.assertEquals(5,entry.getField("counter").getLong(session.find(entry,id)));
                    session.beginTransaction();org.junit.Assert.assertThrows(IllegalArgumentException.class,()->session.createQuery("update Entry e set e.counter=(select count(i.id)+:delta from Other i)").setParameter("delta",null).executeUpdate());session.rollbackTransaction();
                    for(String selection:Arrays.asList("count(i.id)","coalesce(sum(i.id),0)")) org.junit.Assert.assertThrows(IllegalArgumentException.class,()->session.createQuery("update Entry e set e.counter=(select "+selection+" from Other i having count(i.id)<0)"));
                    org.junit.Assert.assertThrows(IllegalArgumentException.class,()->session.createQuery("update Entry e set e.counter=(select sum(i.id) from Other i where i.id<0)"));
                    session.beginTransaction();org.junit.Assert.assertEquals(1,session.createQuery("update Entry e set e.counter=coalesce((select count(i.id) from Other i having count(i.id)<0),7)").executeUpdate());session.commitTransaction();session.clear();org.junit.Assert.assertEquals(7,entry.getField("counter").getLong(session.find(entry,id)));
                } finally { session.close();db.close(); }
            }
        }
    }

    @Test
    public void invalidNestedPathsLeaveQueriesUnchanged() throws Exception {
        File classes=tmp.newFolder("invalidpaths");Map<String,String> sources=new java.util.LinkedHashMap<String,String>();String imports="package invalidpaths; import com.codename1.annotations.*; import com.codename1.annotations.db.*; ";
        sources.put("invalidpaths.Child",imports+"@Entity public class Child { @Id public long id; public String name=\"child\"; @ManyToOne public Child next; }");
        sources.put("invalidpaths.Parent",imports+"@Entity public class Parent { @Id public long id; @ManyToOne(cascade=CascadeType.PERSIST) public Child child; @OneToMany(cascade=CascadeType.PERSIST) public java.util.List<Child> children=new java.util.ArrayList<Child>(); }");
        JavaSourceCompiler.compile(sources,classes,Arrays.asList(testClassesDir()));ProcessorContext client=runProcessor(classes);assertFalse(client.getErrors().toString(),client.hasErrors());ProcessorContext backend=runProcessor(classes,backendClasspath());assertFalse(backend.getErrors().toString(),backend.hasErrors());
        try(java.net.URLClassLoader loader=new java.net.URLClassLoader(new URL[]{classes.toURI().toURL()},getClass().getClassLoader())) {
            Class parent=loader.loadClass("invalidpaths.Parent"),child=loader.loadClass("invalidpaths.Child");
            for(String suffix:Arrays.asList("Cn1Model","Cn1BackendModel")) {
                Map<String,com.codename1.impl.orm.EntityModel<?>> models=new java.util.LinkedHashMap<String,com.codename1.impl.orm.EntityModel<?>>();for(Class type:Arrays.asList(parent,child)) models.put(type.getName(),(com.codename1.impl.orm.EntityModel)loader.loadClass(type.getName()+suffix).newInstance());
                com.codename1.backend.Database db=com.codename1.backend.Database.open(":memory:");com.codename1.orm.session.Session session=new com.codename1.impl.orm.SessionImpl(new com.codename1.impl.orm.BackendSqlAccess(null,db,db.dialect()),models);
                try {
                    session.createTables();session.beginTransaction();Object empty=parent.newInstance(),full=parent.newInstance(),item=child.newInstance();parent.getField("child").set(full,item);((java.util.List)parent.getField("children").get(full)).add(item);session.persist(empty);session.persist(full);session.commitTransaction();
                    for(String path:Arrays.asList("child.missing","child.next.missing","children.missing")) for(int operation=0;operation<6;operation++) {
                        com.codename1.orm.session.Query query=session.query(parent).orderBy("id",true);final int action=operation;
                        org.junit.Assert.assertThrows(path,IllegalArgumentException.class,()->{switch(action) {case 0:query.join(path);break;case 1:query.leftJoin(path);break;case 2:query.eq(path,"x");break;case 3:query.in(path,"x");break;case 4:query.like(path,"x%");break;default:query.orderBy(path,true);}});
                        org.junit.Assert.assertEquals(path,2,query.count());org.junit.Assert.assertEquals(path,2,query.list().size());
                        query.leftJoin("child").isNull("child.name");org.junit.Assert.assertEquals(1,query.count());org.junit.Assert.assertSame(empty,query.first());
                    }
                    for(boolean orderedFirst:Arrays.asList(false,true)) for(int operation=0;operation<4;operation++) {
                        com.codename1.orm.session.Query failed=session.query(parent);if(orderedFirst)failed.orderBy("child.name",true);final int action=operation;
                        org.junit.Assert.assertThrows(IllegalArgumentException.class,()->{switch(action) {case 0:failed.eq("child.name",1L);break;case 1:failed.in("child.name","valid",1L);break;case 2:failed.gt("child.next.name",null);break;default:failed.like("child.id","1%");}});
                        org.junit.Assert.assertEquals(2,failed.count());org.junit.Assert.assertEquals(orderedFirst?1:2,failed.list().size());
                    }
                    com.codename1.orm.session.Query ordered=session.query(parent).orderBy("child.name",true);
                    org.junit.Assert.assertThrows(IllegalArgumentException.class,()->ordered.eq("child.next.missing","x"));org.junit.Assert.assertEquals(2,ordered.count());org.junit.Assert.assertEquals(1,ordered.list().size());
                    com.codename1.orm.session.Query inner=session.query(parent).join("child");
                    org.junit.Assert.assertThrows(IllegalArgumentException.class,()->inner.leftJoin("child.next.missing"));org.junit.Assert.assertEquals(1,inner.count());org.junit.Assert.assertEquals(1,inner.list().size());
                } finally { session.close();db.close(); }
            }
        }
    }

    @Test
    public void nestedEmbeddedIdentifiersRejectMissingObjects() throws Exception {
        File classes=tmp.newFolder("nestedkeys");Map<String,String> sources=new java.util.LinkedHashMap<String,String>();String imports="package nestedkeys; import com.codename1.annotations.*; import com.codename1.annotations.db.*; ";
        sources.put("nestedkeys.Key",imports+"@Embeddable public class Key { public String tenant=\"tenant\"; @Embedded public Part part=new Part(); }");
        sources.put("nestedkeys.Part",imports+"@Embeddable public class Part { public String region=\"region\"; @Embedded public Leaf leaf=new Leaf(); }");
        sources.put("nestedkeys.Leaf",imports+"@Embeddable public class Leaf { public long code=7; }");
        sources.put("nestedkeys.Entry",imports+"@Entity public class Entry { @EmbeddedId public Key key=new Key(); public String name=\"saved\"; }");
        JavaSourceCompiler.compile(sources,classes,Arrays.asList(testClassesDir()));ProcessorContext client=runProcessor(classes);assertFalse(client.getErrors().toString(),client.hasErrors());ProcessorContext backend=runProcessor(classes,backendClasspath());assertFalse(backend.getErrors().toString(),backend.hasErrors());
        try(java.net.URLClassLoader loader=new java.net.URLClassLoader(new URL[]{classes.toURI().toURL()},getClass().getClassLoader())) {
            Class entry=loader.loadClass("nestedkeys.Entry"),key=loader.loadClass("nestedkeys.Key"),part=loader.loadClass("nestedkeys.Part");
            for(String suffix:Arrays.asList("Cn1Model","Cn1BackendModel")) {
                Map<String,com.codename1.impl.orm.EntityModel<?>> models=new java.util.LinkedHashMap<String,com.codename1.impl.orm.EntityModel<?>>();models.put(entry.getName(),(com.codename1.impl.orm.EntityModel)loader.loadClass(entry.getName()+suffix).newInstance());
                com.codename1.backend.Database db=com.codename1.backend.Database.open(":memory:");com.codename1.orm.session.Session session=new com.codename1.impl.orm.SessionImpl(new com.codename1.impl.orm.BackendSqlAccess(null,db,db.dialect()),models);
                try {
                    session.createTables();session.beginTransaction();session.persist(entry.newInstance());session.commitTransaction();session.clear();
                    for(int missing=0;missing<4;missing++) {
                        Object invalid=key.newInstance();Object nested=key.getField("part").get(invalid);
                        if(missing==0)key.getField("part").set(invalid,null);else if(missing==1)part.getField("leaf").set(nested,null);else if(missing==2)part.getField("region").set(nested,null);else key.getField("tenant").set(invalid,null);
                        org.junit.Assert.assertThrows("missing component "+missing,IllegalArgumentException.class,()->session.find(entry,invalid));
                    }
                    Object found=session.find(entry,key.newInstance());org.junit.Assert.assertNotNull(found);org.junit.Assert.assertEquals("saved",entry.getField("name").get(found));org.junit.Assert.assertEquals(1,session.query(entry).count());
                } finally { session.close();db.close(); }
            }
        }
    }

    @Test
    public void countOmitsOnlyOrderingJoins() throws Exception {
        File classes=tmp.newFolder("countjoins");Map<String,String> sources=new java.util.LinkedHashMap<String,String>();String imports="package countjoins; import com.codename1.annotations.*; import com.codename1.annotations.db.*; ";
        sources.put("countjoins.Child",imports+"@Entity public class Child { @Id public long id; public String name=\"child\"; @ManyToOne(cascade=CascadeType.PERSIST) public Child next; }");
        sources.put("countjoins.Parent",imports+"@Entity public class Parent { @Id public long id; @ManyToOne(cascade=CascadeType.PERSIST) public Child child; @OneToMany(cascade=CascadeType.PERSIST) public java.util.List<Child> children=new java.util.ArrayList<Child>(); }");JavaSourceCompiler.compile(sources,classes,Arrays.asList(testClassesDir()));ProcessorContext client=runProcessor(classes);assertFalse(client.getErrors().toString(),client.hasErrors());ProcessorContext backend=runProcessor(classes,backendClasspath());assertFalse(backend.getErrors().toString(),backend.hasErrors());
        try(java.net.URLClassLoader loader=new java.net.URLClassLoader(new URL[]{classes.toURI().toURL()},getClass().getClassLoader())) {
            Class parent=loader.loadClass("countjoins.Parent"),child=loader.loadClass("countjoins.Child");
            for(String suffix:Arrays.asList("Cn1Model","Cn1BackendModel")) {
                Map<String,com.codename1.impl.orm.EntityModel<?>> models=new java.util.LinkedHashMap<String,com.codename1.impl.orm.EntityModel<?>>();for(Class type:Arrays.asList(parent,child)) models.put(type.getName(),(com.codename1.impl.orm.EntityModel)loader.loadClass(type.getName()+suffix).newInstance());com.codename1.backend.Database db=com.codename1.backend.Database.open(":memory:");com.codename1.orm.session.Session session=new com.codename1.impl.orm.SessionImpl(new com.codename1.impl.orm.BackendSqlAccess(null,db,db.dialect()),models);
                try { session.createTables();session.beginTransaction();Object empty=parent.newInstance(),full=parent.newInstance(),one=child.newInstance(),two=child.newInstance();child.getField("next").set(one,two);parent.getField("child").set(full,one);((java.util.List)parent.getField("children").get(full)).addAll(Arrays.asList(one,two));session.persist(empty);session.persist(full);session.commitTransaction();
                    for(String field:Arrays.asList("child.name","child.next.name","children.name")) org.junit.Assert.assertEquals(field,2,session.query(parent).orderBy(field,true).limit(1).offset(1).count());
                    org.junit.Assert.assertEquals(1,session.query(parent).orderBy("child.name",true).list().size());
                    org.junit.Assert.assertEquals(1,session.query(parent).orderBy("child.next.name",true).eq("child.next.name","child").count());
                    org.junit.Assert.assertEquals(1,session.query(parent).eq("child.name","child").orderBy("child.next.name",true).count());
                    org.junit.Assert.assertEquals(1,session.query(parent).orderBy("child.next.name",true).join("child.next").count());
                    org.junit.Assert.assertEquals(1,session.query(parent).join("child").orderBy("child.name",true).count());
                    org.junit.Assert.assertEquals(2,session.query(parent).leftJoin("child").orderBy("child.name",true).count());
                    for(String path:Arrays.asList("child","child.next")) {
                        com.codename1.orm.session.Query after=session.query(parent).orderBy(path+".name",true).leftJoin(path).isNull(path+".name");
                        org.junit.Assert.assertEquals(path,1,after.count());org.junit.Assert.assertEquals(path,1,after.list().size());
                        org.junit.Assert.assertSame(empty,after.first());
                    }
                    org.junit.Assert.assertEquals(1,session.query(parent).orderBy("children.name",true).leftJoin("children").isNull("children.name").count());
                    org.junit.Assert.assertEquals(1,session.query(parent).orderBy("children.name",true).eq("children.name","child").count());
                    org.junit.Assert.assertEquals(1,session.query(parent).join("children").orderBy("child.next.name",true).count());
                    session.beginTransaction();Object partial=parent.newInstance();parent.getField("child").set(partial,child.newInstance());session.persist(partial);session.commitTransaction();org.junit.Assert.assertEquals(2,session.query(parent).orderBy("child.next.name",true).eq("child.name","child").count());org.junit.Assert.assertEquals(1,session.query(parent).orderBy("child.next.name",true).join("child.next").count());

                } finally { session.close();db.close(); }
            }
        }
    }

    @Test
    public void coalesceRequiresCompatibleResultMappings() throws Exception {
        File classes=tmp.newFolder("coalescemappings");Map<String,String> sources=new java.util.LinkedHashMap<String,String>();String imports="package coalescemappings; import com.codename1.annotations.*; import com.codename1.annotations.db.*; ";
        sources.put("coalescemappings.State","package coalescemappings; public enum State { ACTIVE, INACTIVE }");sources.put("coalescemappings.Color","package coalescemappings; public enum Color { RED, BLUE }");
        for(String name:Arrays.asList("First","Second")) sources.put("coalescemappings."+name,"package coalescemappings; public class "+name+" implements com.codename1.orm.session.AttributeConverter<String,String> { public String toDatabase(String v) { return v==null?null:\""+name+":\"+v; } public String fromDatabase(String v) { return v==null?null:v.substring("+(name.length()+1)+"); } }");
        sources.put("coalescemappings.Entry",imports+"@Entity public class Entry { @Id public long id; @Convert(converter=First.class) public String code,backup=\"fallback\"; @Convert(converter=Second.class) public String other=\"other\"; public String name=\"raw\"; public State state,backupState=State.ACTIVE; public Color color=Color.RED; }");JavaSourceCompiler.compile(sources,classes,Arrays.asList(testClassesDir()));ProcessorContext client=runProcessor(classes);assertFalse(client.getErrors().toString(),client.hasErrors());ProcessorContext backend=runProcessor(classes,backendClasspath());assertFalse(backend.getErrors().toString(),backend.hasErrors());
        try(java.net.URLClassLoader loader=new java.net.URLClassLoader(new URL[]{classes.toURI().toURL()},getClass().getClassLoader())) {
            Class type=loader.loadClass("coalescemappings.Entry");
            for(String suffix:Arrays.asList("Cn1Model","Cn1BackendModel")) {
                Map<String,com.codename1.impl.orm.EntityModel<?>> models=new java.util.LinkedHashMap<String,com.codename1.impl.orm.EntityModel<?>>();models.put(type.getName(),(com.codename1.impl.orm.EntityModel)loader.loadClass(type.getName()+suffix).newInstance());com.codename1.backend.Database db=com.codename1.backend.Database.open(":memory:");com.codename1.orm.session.Session session=new com.codename1.impl.orm.SessionImpl(new com.codename1.impl.orm.BackendSqlAccess(null,db,db.dialect()),models);
                try { session.createTables();session.beginTransaction();session.persist(type.newInstance());session.commitTransaction();
                    for(String expression:Arrays.asList("coalesce(e.code,e.name)","coalesce(e.name,e.code)","coalesce(e.code,e.other)","coalesce(e.state,e.color)","coalesce(e.code,lower(e.backup))","coalesce(lower(e.backup),e.code)","coalesce(e.code,(select max(i.name) from Entry i))","coalesce(e.name,coalesce(e.code,e.backup))")) { try { session.createQuery("select "+expression+" from Entry e");fail(expression); } catch(IllegalArgumentException expected) { assertTrue(expected.getMessage().contains("mapping")); } }
                    for (String operand : Arrays.asList(":value", "'fallback'")) {
                        for (String pair : Arrays.asList("e.code then 1 when e.other", "e.other then 1 when e.code", "e.code then 1 when e.name", "e.state then 1 when e.color")) {
                            try { session.createQuery("select case " + operand + " when " + pair + " then 2 else 3 end from Entry e"); fail(pair); }
                            catch (IllegalArgumentException expected) { assertTrue(expected.getMessage(), expected.getMessage().contains("mapping")); }
                        }
                        com.codename1.orm.session.JpqlQuery<Long> query=session.createQuery("select case " + operand + " when e.code then 1 when e.backup then 2 else 3 end from Entry e",Long.class);
                        if (operand.equals(":value")) query.setParameter("value","fallback");
                        assertEquals(Long.valueOf(2),query.first());
                    }
                    assertEquals(Long.valueOf(2),session.createQuery("select case :value when 'missing' then 1 when e.backup then 2 else 3 end from Entry e",Long.class).setParameter("value","fallback").first());
                    assertEquals(Long.valueOf(2),session.createQuery("select case :value when e.state then 1 when e.backupState then 2 else 3 end from Entry e",Long.class).setParameter("value",loader.loadClass("coalescemappings.State").getEnumConstants()[0]).first());
                    org.junit.Assert.assertEquals("fallback",session.createQuery("select coalesce(e.code,e.backup) from Entry e",String.class).first());org.junit.Assert.assertEquals("ACTIVE",session.createQuery("select coalesce(e.state,e.backupState) from Entry e").first().toString());
                    org.junit.Assert.assertEquals("literal",session.createQuery("select coalesce(e.code,'literal') from Entry e",String.class).first());org.junit.Assert.assertEquals("parameter",session.createQuery("select coalesce(e.code,:value) from Entry e",String.class).setParameter("value","parameter").first());
                    org.junit.Assert.assertEquals("raw",session.createQuery("select coalesce(lower(e.name),'fallback') from Entry e",String.class).first());
                    for(String predicate:Arrays.asList("e.code=e.other","e.other<>e.code","e.code=e.name","e.name=e.code","e.code>e.other","e.code between e.other and e.backup","e.code in (e.other)","e.code in (select i.name from Entry i)","e.code like e.other","nullif(e.code,e.other) is null","e.state=e.color","e.code=lower(e.backup)")) { try { session.createQuery("select e from Entry e where "+predicate);fail(predicate); } catch(IllegalArgumentException expected) { assertTrue(expected.getMessage().contains("mapping")); } }
                    session.beginTransaction();session.createQuery("update Entry e set e.code=e.backup").executeUpdate();session.commitTransaction();
                    for(String predicate:Arrays.asList("e.code=e.backup","e.code in (select i.backup from Entry i)","nullif(e.code,e.backup) is null","e.backupState=e.backupState","e.name=lower(e.name)")) org.junit.Assert.assertEquals(predicate,1,session.createQuery("select e from Entry e where "+predicate).list().size());

                } finally { session.close();db.close(); }
            }
        }
    }

    @Test
    public void generatedIntegralMappingsEnforceJavaRanges() throws Exception {
        File classes=tmp.newFolder("bounded");Map<String,String> sources=new java.util.LinkedHashMap<String,String>();sources.put("bounded.Entry","package bounded; import com.codename1.annotations.*; @Entity public class Entry { @Id(autoIncrement=false) public int id=1; public int amount; public Integer boxed; public byte narrow; public short small; public char letter; }");JavaSourceCompiler.compile(sources,classes,Arrays.asList(testClassesDir()));ProcessorContext client=runProcessor(classes);assertFalse(client.getErrors().toString(),client.hasErrors());ProcessorContext backend=runProcessor(classes,backendClasspath());assertFalse(backend.getErrors().toString(),backend.hasErrors());
        try(java.net.URLClassLoader loader=new java.net.URLClassLoader(new URL[]{classes.toURI().toURL()},getClass().getClassLoader())) {
            Class type=loader.loadClass("bounded.Entry");
            for(String suffix:Arrays.asList("Cn1Model","Cn1BackendModel")) {
                Map<String,com.codename1.impl.orm.EntityModel<?>> models=new java.util.LinkedHashMap<String,com.codename1.impl.orm.EntityModel<?>>();models.put(type.getName(),(com.codename1.impl.orm.EntityModel)loader.loadClass(type.getName()+suffix).newInstance());com.codename1.backend.Database db=com.codename1.backend.Database.open(":memory:");com.codename1.orm.session.Session session=new com.codename1.impl.orm.SessionImpl(new com.codename1.impl.orm.BackendSqlAccess(null,db,db.dialect()),models);
                try { session.createTables();session.beginTransaction();session.persist(type.newInstance());session.commitTransaction();
                    String[] fields={"amount","boxed","narrow","small","letter"};long[] lows={Integer.MIN_VALUE,Integer.MIN_VALUE,Byte.MIN_VALUE,Short.MIN_VALUE,Character.MIN_VALUE},highs={Integer.MAX_VALUE,Integer.MAX_VALUE,Byte.MAX_VALUE,Short.MAX_VALUE,Character.MAX_VALUE};
                    for(int i=0;i<fields.length;i++) {
                        for(long invalid:new long[]{lows[i]-1,highs[i]+1}) { final String predicateField=fields[i];org.junit.Assert.assertThrows(IllegalArgumentException.class,()->session.query(type).eq(predicateField,invalid));org.junit.Assert.assertThrows(IllegalArgumentException.class,()->session.createQuery("select e from Entry e where e."+predicateField+"=:value").setParameter("value",invalid).list());session.beginTransaction();try { session.createQuery("update Entry e set e."+fields[i]+"=:value").setParameter("value",invalid).executeUpdate();fail("Stored out-of-range "+fields[i]); } catch(com.codename1.orm.session.PersistenceException expected) { session.rollbackTransaction(); } }
                        for(long valid:new long[]{lows[i],highs[i]}) { session.beginTransaction();org.junit.Assert.assertEquals(1,session.createQuery("update Entry e set e."+fields[i]+"=:value").setParameter("value",valid).executeUpdate());session.commitTransaction();session.clear();Object stored=type.getField(fields[i]).get(session.find(type,1));org.junit.Assert.assertEquals(valid,stored instanceof Character?((Character)stored).charValue():((Number)stored).longValue()); }
                    }
                    session.beginTransaction();org.junit.Assert.assertEquals(1,session.createQuery("update Entry e set e.boxed=NULL").executeUpdate());session.commitTransaction();session.clear();org.junit.Assert.assertNull(type.getField("boxed").get(session.find(type,1)));
                    try { session.find(type,2147483648L);fail("Out-of-range identifier"); } catch(IllegalArgumentException expected) { assertTrue(expected.getMessage().contains("range")); }
                } finally { session.close();db.close(); }
            }
        }
    }

    @Test
    public void requiredSubtypeLiteralsValidateConvertedStorage() throws Exception {
        File classes=tmp.newFolder();Map<String,String> sources=new java.util.LinkedHashMap<String,String>();String imports="package requiredliteral; import com.codename1.annotations.*; import com.codename1.annotations.db.*; ";
        sources.put("requiredliteral.Converter","package requiredliteral; public class Converter implements com.codename1.orm.session.AttributeConverter<String,String> { public String toDatabase(String value) { return value==null?\"sentinel\":value.equals(\"missing\")?null:value; } public String fromDatabase(String value) { return \"sentinel\".equals(value)?null:value; } }");
        sources.put("requiredliteral.Base",imports+"@Entity(table=\"required_literal\") @Inheritance public abstract class Base { @Id public long id; }");
        sources.put("requiredliteral.Child",imports+"@Entity public class Child extends Base { @Column(nullable=false) @Convert(converter=Converter.class) public String code=\"valid\"; }");
        sources.put("requiredliteral.Sibling",imports+"@Entity public class Sibling extends Base { }");
        JavaSourceCompiler.compile(sources,classes,Arrays.asList(testClassesDir()));ProcessorContext client=runProcessor(classes);assertFalse(client.getErrors().toString(),client.hasErrors());ProcessorContext backend=runProcessor(classes,backendClasspath());assertFalse(backend.getErrors().toString(),backend.hasErrors());
        try(java.net.URLClassLoader loader=new java.net.URLClassLoader(new URL[]{classes.toURI().toURL()},getClass().getClassLoader())) {
            Class child=loader.loadClass("requiredliteral.Child"),sibling=loader.loadClass("requiredliteral.Sibling");
            for(String suffix:Arrays.asList("Cn1Model","Cn1BackendModel")) {
                Map<String,com.codename1.impl.orm.EntityModel<?>> models=new java.util.LinkedHashMap<String,com.codename1.impl.orm.EntityModel<?>>();for(String name:Arrays.asList("Base","Child","Sibling")) models.put("requiredliteral."+name,(com.codename1.impl.orm.EntityModel)loader.loadClass("requiredliteral."+name+suffix).newInstance());
                com.codename1.backend.Database db=com.codename1.backend.Database.open(":memory:");com.codename1.orm.session.Session session=new com.codename1.impl.orm.SessionImpl(new com.codename1.impl.orm.BackendSqlAccess(null,db,db.dialect()),models);
                try {
                    session.createTables();session.beginTransaction();session.persist(child.newInstance());session.persist(sibling.newInstance());session.commitTransaction();
                    for(String literal:Arrays.asList("'missing'","('missing')")) org.junit.Assert.assertThrows(IllegalArgumentException.class,()->session.createQuery("update Child c set c.code="+literal));
                    session.beginTransaction();org.junit.Assert.assertThrows(IllegalArgumentException.class,()->session.createQuery("update Child c set c.code=:value").setParameter("value","missing").executeUpdate());session.commitTransaction();
                    for(String assignment:Arrays.asList("NULL","(NULL)",":value")) { session.beginTransaction();com.codename1.orm.session.JpqlQuery query=session.createQuery("update Child c set c.code="+assignment);if(assignment.equals(":value")) query.setParameter("value",null);org.junit.Assert.assertEquals(1,query.executeUpdate());session.commitTransaction();org.junit.Assert.assertNull(session.createQuery("select c.code from Child c",String.class).first()); }
                    org.junit.Assert.assertEquals(1,session.query(sibling).count());
                } finally { session.close();db.close(); }
            }
        }
    }

    @Test
    public void transformingFunctionsUseStoredValuesWithoutConverters() throws Exception {
        File classes=tmp.newFolder();Map<String,String> sources=new java.util.LinkedHashMap<String,String>();String imports="package transformmapping; import com.codename1.annotations.*; import com.codename1.annotations.db.*; ";
        sources.put("transformmapping.Prefix","package transformmapping; public class Prefix implements com.codename1.orm.session.AttributeConverter<String,String> { public String toDatabase(String value) { return value==null?null:\"P:\"+value; } public String fromDatabase(String value) { if(value==null)return null;if(!value.startsWith(\"P:\"))throw new IllegalArgumentException(\"Corrupt prefix\");return value.substring(2); } }");
        sources.put("transformmapping.Negative","package transformmapping; public class Negative implements com.codename1.orm.session.AttributeConverter<Long,Long> { public Long toDatabase(Long value) { return value==null?null:-value; } public Long fromDatabase(Long value) { return value==null?null:-value; } }");
        sources.put("transformmapping.Entry",imports+"@Entity(table=\"transform_mapping\") public class Entry { @Id public long id; @Convert(converter=Prefix.class) public String code=\"AbC\"; @Convert(converter=Negative.class,storageType=Long.class) public Long amount=5L; }");
        JavaSourceCompiler.compile(sources,classes,Arrays.asList(testClassesDir()));ProcessorContext client=runProcessor(classes);assertFalse(client.getErrors().toString(),client.hasErrors());ProcessorContext backend=runProcessor(classes,backendClasspath());assertFalse(backend.getErrors().toString(),backend.hasErrors());
        try(java.net.URLClassLoader loader=new java.net.URLClassLoader(new URL[]{classes.toURI().toURL()},getClass().getClassLoader())) {
            Class type=loader.loadClass("transformmapping.Entry");
            for(String suffix:Arrays.asList("Cn1Model","Cn1BackendModel")) {
                Map<String,com.codename1.impl.orm.EntityModel<?>> models=new java.util.LinkedHashMap<String,com.codename1.impl.orm.EntityModel<?>>();models.put(type.getName(),(com.codename1.impl.orm.EntityModel)loader.loadClass(type.getName()+suffix).newInstance());
                com.codename1.backend.Database db=com.codename1.backend.Database.open(":memory:");com.codename1.orm.session.Session session=new com.codename1.impl.orm.SessionImpl(new com.codename1.impl.orm.BackendSqlAccess(null,db,db.dialect()),models);
                try {
                    session.createTables();session.beginTransaction();session.persist(type.newInstance());session.commitTransaction();
                    String[] functions={"lower(e.code)","upper(e.code)","trim(e.code)","abs(e.amount)"};Object[] stored={"p:abc","P:ABC","P:AbC",5L};
                    for(int i=0;i<functions.length;i++) {
                        String expression=functions[i];org.junit.Assert.assertEquals(stored[i],session.createQuery("select "+expression+" from Entry e").first());
                        org.junit.Assert.assertEquals(1,session.createQuery("select e from Entry e where "+expression+"=:value").setParameter("value",stored[i]).list().size());
                        org.junit.Assert.assertEquals(1,session.createQuery("select e from Entry e where "+expression+"="+(stored[i] instanceof String?"'"+stored[i]+"'":stored[i])).list().size());
                        String field=i==3?"amount":"code";org.junit.Assert.assertThrows(IllegalArgumentException.class,()->session.createQuery("update Entry e set e."+field+"="+expression));
                    }
                    org.junit.Assert.assertEquals("AbC",session.createQuery("select min(e.code) from Entry e",String.class).first());org.junit.Assert.assertEquals(1,session.createQuery("select e from Entry e where coalesce(e.code,e.code)=:value").setParameter("value","AbC").list().size());
                } finally { session.close();db.close(); }
            }
        }
    }

    @Test
    public void mappedNullLiteralsUseConverterSentinels() throws Exception {
        File classes=tmp.newFolder("nullsentinel");Map<String,String> sources=new java.util.LinkedHashMap<String,String>();String imports="package nullsentinel; import com.codename1.annotations.*; import com.codename1.annotations.db.*; ";
        sources.put("nullsentinel.Sentinel","package nullsentinel; public class Sentinel implements com.codename1.orm.session.AttributeConverter<String,String> { public String toDatabase(String value) { return value==null?\"<null>\":\"db:\"+value; } public String fromDatabase(String value) { return value==null || value.equals(\"<null>\")?null:value.substring(3); } }");
        sources.put("nullsentinel.Entry",imports+"@Entity(table=\"null_sentinel\") public class Entry { @Id public long id; @Convert(converter=Sentinel.class) public String code; }");
        JavaSourceCompiler.compile(sources,classes,Arrays.asList(testClassesDir()));ProcessorContext client=runProcessor(classes);assertFalse(client.getErrors().toString(),client.hasErrors());ProcessorContext backend=runProcessor(classes,backendClasspath());assertFalse(backend.getErrors().toString(),backend.hasErrors());
        try(java.net.URLClassLoader loader=new java.net.URLClassLoader(new URL[]{classes.toURI().toURL()},getClass().getClassLoader())) {
            Class type=loader.loadClass("nullsentinel.Entry");
            for(String suffix:Arrays.asList("Cn1Model","Cn1BackendModel")) {
                Map<String,com.codename1.impl.orm.EntityModel<?>> models=new java.util.LinkedHashMap<String,com.codename1.impl.orm.EntityModel<?>>();models.put(type.getName(),(com.codename1.impl.orm.EntityModel)loader.loadClass(type.getName()+suffix).newInstance());
                com.codename1.backend.Database db=com.codename1.backend.Database.open(":memory:");com.codename1.orm.session.Session session=new com.codename1.impl.orm.SessionImpl(new com.codename1.impl.orm.BackendSqlAccess(null,db,db.dialect()),models);
                try {
                    session.createTables();session.beginTransaction();Object entity=type.newInstance();session.persist(entity);session.commitTransaction();
                    for(String assignment:Arrays.asList("NULL","(NULL)",":value")) {
                        session.beginTransaction();session.createQuery("update Entry e set e.code='Paris'").executeUpdate();com.codename1.orm.session.JpqlQuery query=session.createQuery("update Entry e set e.code="+assignment);if(assignment.equals(":value")) query.setParameter("value",null);org.junit.Assert.assertEquals(1,query.executeUpdate());session.commitTransaction();
                        org.junit.Assert.assertEquals("<null>",((java.util.Map)db.query("select code from null_sentinel",new Object[0]).get(0)).get("code"));
                        org.junit.Assert.assertEquals(1,session.createQuery("select e from Entry e where e.code=NULL").list().size());
                        for(String operand:Arrays.asList("e.code","(e.code)","coalesce(e.code,e.code)")) {
                            org.junit.Assert.assertEquals(1,session.createQuery("select e from Entry e where "+operand+" is null").list().size());
                            org.junit.Assert.assertEquals(0,session.createQuery("select e from Entry e where "+operand+" is not null").list().size());
                        }
                        org.junit.Assert.assertEquals(1,session.query(type).isNull("code").count());org.junit.Assert.assertEquals(0,session.query(type).isNotNull("code").count());org.junit.Assert.assertEquals(1,session.createQuery("select e from Entry e where e.code=:value").setParameter("value",null).list().size());
                        org.junit.Assert.assertNull(session.createQuery("select e.code from Entry e",String.class).first());
                    }
                    org.junit.Assert.assertEquals(1,session.query(type).eq("code",null).count());org.junit.Assert.assertEquals(0,session.query(type).ne("code",null).count());org.junit.Assert.assertEquals(1,session.query(type).in("code",new Object[]{null}).count());
                    session.beginTransaction();session.createQuery("update Entry e set e.code='Paris'").executeUpdate();session.commitTransaction();org.junit.Assert.assertEquals(0,session.query(type).eq("code",null).count());org.junit.Assert.assertEquals(1,session.query(type).ne("code",null).count());
                    session.beginTransaction();org.junit.Assert.assertEquals(1,session.createQuery("update Entry e set e.code=NULL where e.code is not null").executeUpdate());org.junit.Assert.assertEquals(1,session.createQuery("delete from Entry e where e.code is null").executeUpdate());session.commitTransaction();org.junit.Assert.assertEquals(0,session.query(type).count());
                    org.junit.Assert.assertEquals(Long.valueOf(0),session.createQuery("select count(NULL) from Entry e",Long.class).first());
                } finally { session.close();db.close(); }
            }
        }
    }

    @Test
    public void prePersistCascadesJoinTheCurrentFlush() throws Exception {
        callbackCascadesJoinTheCurrentFlush(false);
    }

    @Test
    public void preUpdateCascadesJoinTheCurrentFlush() throws Exception {
        callbackCascadesJoinTheCurrentFlush(true);
    }

    @Test
    public void laterCallbacksRevisitInsertedAndUpdatedEntries() throws Exception {
        File classes=tmp.newFolder();Map<String,String> sources=new java.util.LinkedHashMap<String,String>();String imports="package callbackdirty; import com.codename1.annotations.*; import com.codename1.annotations.db.*; ";
        sources.put("callbackdirty.Entry",imports+"@Entity(table=\"callback_dirty\") public class Entry { @Id public long id; @Version public long version; public String name; @ManyToOne(cascade=CascadeType.PERSIST) public Entry child; @DbTransient public Entry other; @DbTransient public int pre,post; @DbTransient public boolean cycling; @PreUpdate public void before() { pre++;if(child!=null)child.name=\"from pre\"; } @PostUpdate public void after() { post++;if(other!=null)other.name=\"from post\";if(cycling)name=name+\"!\"; } }");
        JavaSourceCompiler.compile(sources,classes,Arrays.asList(testClassesDir()));ProcessorContext client=runProcessor(classes);assertFalse(client.getErrors().toString(),client.hasErrors());ProcessorContext backend=runProcessor(classes,backendClasspath());assertFalse(backend.getErrors().toString(),backend.hasErrors());
        try(java.net.URLClassLoader loader=new java.net.URLClassLoader(new URL[]{classes.toURI().toURL()},getClass().getClassLoader())) {
            Class type=loader.loadClass("callbackdirty.Entry");
            for(String suffix:Arrays.asList("Cn1Model","Cn1BackendModel")) {
                Map<String,com.codename1.impl.orm.EntityModel<?>> models=new java.util.LinkedHashMap<String,com.codename1.impl.orm.EntityModel<?>>();models.put(type.getName(),(com.codename1.impl.orm.EntityModel)loader.loadClass(type.getName()+suffix).newInstance());
                com.codename1.backend.Database db=com.codename1.backend.Database.open(":memory:");com.codename1.orm.session.Session session=new com.codename1.impl.orm.SessionImpl(new com.codename1.impl.orm.BackendSqlAccess(null,db,db.dialect()),models);
                try {
                    session.createTables();session.beginTransaction();Object owner=type.newInstance(),existing=type.newInstance();type.getField("name").set(owner,"owner");type.getField("name").set(existing,"existing");session.persist(owner);session.persist(existing);session.commitTransaction();
                    Object child=type.newInstance();type.getField("name").set(child,"initial");type.getField("child").set(owner,child);type.getField("other").set(owner,existing);session.beginTransaction();type.getField("name").set(owner,"dirty owner");type.getField("name").set(existing,"dirty existing");session.flush();
                    org.junit.Assert.assertEquals("from pre",type.getField("name").get(child));org.junit.Assert.assertEquals("from post",type.getField("name").get(existing));Object childId=type.getField("id").get(child),existingId=type.getField("id").get(existing);int callbacks=type.getField("pre").getInt(owner)+type.getField("pre").getInt(child)+type.getField("pre").getInt(existing);session.flush();org.junit.Assert.assertEquals(callbacks,type.getField("pre").getInt(owner)+type.getField("pre").getInt(child)+type.getField("pre").getInt(existing));session.commitTransaction();session.clear();
                    org.junit.Assert.assertEquals("from pre",type.getField("name").get(session.find(type,childId)));Object loaded=session.find(type,existingId);org.junit.Assert.assertEquals("from post",type.getField("name").get(loaded));
                    session.beginTransaction();type.getField("cycling").set(loaded,true);type.getField("name").set(loaded,"cycle");org.junit.Assert.assertThrows(com.codename1.orm.session.PersistenceException.class,session::flush);assertTrue(session.isRollbackOnly());session.rollbackTransaction();org.junit.Assert.assertEquals("from post",type.getField("name").get(session.find(type,existingId)));
                } finally { session.close();db.close(); }
            }
        }
    }

    @Test
    public void generatedModelsRetainFloatStorageWidth() throws Exception {
        File classes=tmp.newFolder();Map<String,String> sources=new java.util.LinkedHashMap<String,String>();String imports="package floatwidth; import com.codename1.annotations.*; import com.codename1.annotations.db.*; ";
        sources.put("floatwidth.Entry",imports+"@Entity(table=\"float_width\") public class Entry { @Id public long id; public float narrow=1; public Float boxed=1f; public double wide=1; }");
        JavaSourceCompiler.compile(sources,classes,Arrays.asList(testClassesDir()));ProcessorContext client=runProcessor(classes);assertFalse(client.getErrors().toString(),client.hasErrors());ProcessorContext backend=runProcessor(classes,backendClasspath());assertFalse(backend.getErrors().toString(),backend.hasErrors());
        try(java.net.URLClassLoader loader=new java.net.URLClassLoader(new URL[]{classes.toURI().toURL()},getClass().getClassLoader())) {
            Class type=loader.loadClass("floatwidth.Entry");for(String suffix:Arrays.asList("Cn1Model","Cn1BackendModel")) {
                com.codename1.impl.orm.EntityModel model=(com.codename1.impl.orm.EntityModel)loader.loadClass(type.getName()+suffix).newInstance();Map<String,com.codename1.impl.orm.EntityModel<?>> models=new java.util.LinkedHashMap<String,com.codename1.impl.orm.EntityModel<?>>();models.put(type.getName(),model);
                com.codename1.backend.Database db=com.codename1.backend.Database.open(":memory:");com.codename1.orm.session.Session session=new com.codename1.impl.orm.SessionImpl(new com.codename1.impl.orm.BackendSqlAccess(null,db,db.dialect()),models);
                try { session.createTables();session.beginTransaction();session.persist(type.newInstance());session.commitTransaction();for(String field:Arrays.asList("narrow","boxed")) { session.beginTransaction();org.junit.Assert.assertThrows(com.codename1.orm.session.PersistenceException.class,()->session.createQuery("update Entry e set e."+field+"=1e100").executeUpdate());session.rollbackTransaction(); }session.beginTransaction();org.junit.Assert.assertEquals(1,session.createQuery("update Entry e set e.wide=1e100").executeUpdate());session.commitTransaction();org.junit.Assert.assertEquals(Double.valueOf(1e100),session.createQuery("select e.wide from Entry e",Double.class).first()); } finally { session.close();db.close(); }
            }
        }
    }

    @Test
    public void postPersistAssociationsJoinTheCurrentFlush() throws Exception {
        callbackCascadesJoinTheCurrentFlush(false,true);
    }
    private void callbackCascadesJoinTheCurrentFlush(boolean updating) throws Exception {
        callbackCascadesJoinTheCurrentFlush(updating,false);
    }
    private void callbackCascadesJoinTheCurrentFlush(boolean updating,boolean post) throws Exception {
        for(boolean generated:Arrays.asList(false,true)) {
            File classes=tmp.newFolder();Map<String,String> sources=new java.util.LinkedHashMap<String,String>();String imports="package callbackcascade; import com.codename1.annotations.*; import com.codename1.annotations.db.*; ";
            sources.put("callbackcascade.Child",imports+"@Entity public class Child { @Id(autoIncrement="+generated+") public long id"+(generated?";":"=++sequence; public static long sequence=100;")+" @Version public long version; @ManyToOne(cascade=CascadeType.PERSIST) public Child next; @ElementCollection public java.util.List<String> tags=new java.util.ArrayList<String>(); @DbTransient public int depth,pre,post,updates; @PrePersist public void before() { pre++; tags.add(\"created\"); if(depth==0) { next=new Child();next.depth=1;next.next=this; } } @PostPersist public void after() { post++; } @PreUpdate public void update() { updates++; } }");
            sources.put("callbackcascade.Owner",imports+"@Entity public class Owner { @Id public long id; @Version public long version; public String name; @ManyToOne(cascade=CascadeType.PERSIST) public Child child; @OneToMany(cascade=CascadeType.PERSIST) public java.util.List<Child> children=new java.util.ArrayList<Child>(); @DbTransient public int pre,post; @"+(updating?"PreUpdate":post?"PostPersist":"PrePersist")+" public void before() { pre++;child=new Child();children.add(new Child()); } @"+(updating?"PostUpdate":post?"PrePersist":"PostPersist")+" public void after() { post++; } }");
            JavaSourceCompiler.compile(sources,classes,Arrays.asList(testClassesDir()));ProcessorContext client=runProcessor(classes);assertFalse(client.getErrors().toString(),client.hasErrors());ProcessorContext backend=runProcessor(classes,backendClasspath());assertFalse(backend.getErrors().toString(),backend.hasErrors());
            try(java.net.URLClassLoader loader=new java.net.URLClassLoader(new URL[]{classes.toURI().toURL()},getClass().getClassLoader())) {
                Class ownerType=loader.loadClass("callbackcascade.Owner"),childType=loader.loadClass("callbackcascade.Child");
                for(String suffix:Arrays.asList("Cn1Model","Cn1BackendModel")) {
                    Map<String,com.codename1.impl.orm.EntityModel<?>> models=new java.util.LinkedHashMap<String,com.codename1.impl.orm.EntityModel<?>>();for(Class type:Arrays.asList(ownerType,childType)) models.put(type.getName(),(com.codename1.impl.orm.EntityModel)loader.loadClass(type.getName()+suffix).newInstance());
                    com.codename1.backend.Database db=com.codename1.backend.Database.open(":memory:");com.codename1.orm.session.Session session=new com.codename1.impl.orm.SessionImpl(new com.codename1.impl.orm.BackendSqlAccess(null,db,db.dialect()),models);
                    try {
                        session.createTables();session.beginTransaction();Object owner=ownerType.newInstance();session.persist(owner);
                        if(updating) { session.commitTransaction();session.beginTransaction();ownerType.getField("name").set(owner,"changed"); }
                        session.flush();session.flush();org.junit.Assert.assertEquals(1,ownerType.getField("pre").getInt(owner));org.junit.Assert.assertEquals(1,ownerType.getField("post").getInt(owner));org.junit.Assert.assertEquals(updating||post?1:0,ownerType.getField("version").getLong(owner));
                        org.junit.Assert.assertEquals(4,session.query(childType).count());for(Object child:session.query(childType).list()) { org.junit.Assert.assertEquals(1,childType.getField("pre").getInt(child));org.junit.Assert.assertEquals(1,childType.getField("post").getInt(child));org.junit.Assert.assertEquals(0,childType.getField("updates").getInt(child)); }
                        Object childId=childType.getField("id").get(ownerType.getField("child").get(owner));
                        session.commitTransaction();Object id=ownerType.getField("id").get(owner);session.clear();owner=session.find(ownerType,id);session.initialize(owner,"children");org.junit.Assert.assertEquals(1,((java.util.List)ownerType.getField("children").get(owner)).size());
                        org.junit.Assert.assertEquals(childId,childType.getField("id").get(ownerType.getField("child").get(owner)));org.junit.Assert.assertEquals(updating||post?1:0,ownerType.getField("version").getLong(owner));
                        for(Object child:session.query(childType).list()) { Object next=childType.getField("next").get(child);org.junit.Assert.assertSame(child,childType.getField("next").get(next));session.initialize(child,"tags");org.junit.Assert.assertEquals(Arrays.asList("created"),childType.getField("tags").get(child)); }
                    } finally { session.close();db.close(); }
                }
            }
        }
    }

    @Test
    public void enumAssignmentsValidateDomainValuesBeforeWriting() throws Exception {
        File classes=tmp.newFolder("enumparameters");
        Map<String,String> sources=new java.util.LinkedHashMap<String,String>();
        sources.put("enumparameters.State","package enumparameters; public enum State { OPEN, CLOSED }");
        sources.put("enumparameters.Other","package enumparameters; public enum Other { OPEN, UNKNOWN }");
        sources.put("enumparameters.Entry","package enumparameters; import com.codename1.annotations.*; @Entity public class Entry { @Id public long id; public State state=State.OPEN; public String name=\"original\"; }");
        JavaSourceCompiler.compile(sources,classes,Arrays.asList(testClassesDir()));
        ProcessorContext client=runProcessor(classes);assertFalse(client.getErrors().toString(),client.hasErrors());
        ProcessorContext backend=runProcessor(classes,backendClasspath());assertFalse(backend.getErrors().toString(),backend.hasErrors());
        try(java.net.URLClassLoader loader=new java.net.URLClassLoader(new URL[]{classes.toURI().toURL()},getClass().getClassLoader())) {
            Class type=loader.loadClass("enumparameters.Entry"),stateType=loader.loadClass("enumparameters.State"),otherType=loader.loadClass("enumparameters.Other");
            Object open=Enum.valueOf(stateType,"OPEN"),closed=Enum.valueOf(stateType,"CLOSED");
            for(String suffix:Arrays.asList("Cn1Model","Cn1BackendModel")) {
                com.codename1.impl.orm.EntityModel model=(com.codename1.impl.orm.EntityModel)loader.loadClass(type.getName()+suffix).newInstance();
                assertFalse("Enums alone must not disable legacy DAOs",model.requiresSession());
                Map<String,com.codename1.impl.orm.EntityModel<?>> models=new java.util.LinkedHashMap<String,com.codename1.impl.orm.EntityModel<?>>();models.put(type.getName(),model);
                com.codename1.backend.Database db=com.codename1.backend.Database.open(":memory:");
                com.codename1.orm.session.Session session=new com.codename1.impl.orm.SessionImpl(new com.codename1.impl.orm.BackendSqlAccess(null,db,db.dialect()),models);
                try {
                    session.createTables();session.beginTransaction();Object entity=type.newInstance();session.persist(entity);session.commitTransaction();Object id=type.getField("id").get(entity);
                    session.beginTransaction();
                    for(Object invalid:Arrays.asList("INVALID",Enum.valueOf(otherType,"UNKNOWN"),Enum.valueOf(otherType,"OPEN"),Integer.valueOf(1))) {
                        try { session.createQuery("update Entry e set e.name='changed',e.state=:state").setParameter("state",invalid).executeUpdate();fail("Accepted invalid enum: "+invalid); }
                        catch(IllegalArgumentException expected) { /* Reject before executing the update. */ }
                        org.junit.Assert.assertEquals("original",session.createQuery("select e.name from Entry e",String.class).first());
                        org.junit.Assert.assertEquals(open,session.createQuery("select e.state from Entry e",stateType).first());
                    }
                    try { session.createQuery("update Entry e set e.state='INVALID'").executeUpdate();fail("Accepted invalid enum literal"); }
                    catch(IllegalArgumentException expected) { /* Literals follow the same validation. */ }
                    for(Object valid:Arrays.asList(closed,"OPEN",null)) {
                        org.junit.Assert.assertEquals(1,session.createQuery("update Entry e set e.state=:state").setParameter("state",valid).executeUpdate());
                        org.junit.Assert.assertEquals(valid==closed?closed:valid==null?null:open,session.createQuery("select e.state from Entry e",stateType).first());
                    }
                    org.junit.Assert.assertEquals(1,session.createQuery("update Entry e set e.state='CLOSED'").executeUpdate());
                    org.junit.Assert.assertEquals(1,session.createQuery("select e from Entry e where e.state=:state").setParameter("state",closed).list().size());
                    org.junit.Assert.assertEquals(1,session.createQuery("select e from Entry e where e.state='CLOSED'").list().size());
                    session.commitTransaction();session.clear();org.junit.Assert.assertEquals(closed,type.getField("state").get(session.find(type,id)));
                } finally { session.close();db.close(); }
            }
        }
    }

    /// A keyed-by-value set's key ends in the value, sized by the value's kind: three
    /// text key columns (3060 bytes) leave room for a numeric value, not a text one.
    @Test
    public void temporalIndexColumnsAreSizedAsDates() throws Exception {
        File classes=tmp.newFolder();Map<String,String> sources=new java.util.LinkedHashMap<String,String>();String imports="package temporalkey; import com.codename1.annotations.*; import com.codename1.annotations.db.*; import java.util.*; ";
        // Three 1020-byte text columns and an 8-byte timestamp: 3068 bytes, under the limit.
        sources.put("temporalkey.Entry",imports+"@Entity(indexes=@Index(fields={\"a\",\"b\",\"c\",\"at\"})) public class Entry { @Id public long id; public String a,b,c; @Temporal(TemporalType.TIMESTAMP) public Date at; }");
        JavaSourceCompiler.compile(sources,classes,Arrays.asList(testClassesDir()));
        ProcessorContext ctx=runProcessor(classes,backendClasspath());assertFalse(ctx.getErrors().toString(),ctx.hasErrors());
        try(java.net.URLClassLoader loader=new java.net.URLClassLoader(new URL[]{classes.toURI().toURL()},getClass().getClassLoader())) {
            Map<String,com.codename1.impl.orm.EntityModel<?>> models=new java.util.LinkedHashMap<String,com.codename1.impl.orm.EntityModel<?>>();
            models.put("temporalkey.Entry",(com.codename1.impl.orm.EntityModel)loader.loadClass("temporalkey.EntryCn1BackendModel").newInstance());
            com.codename1.backend.Database db=com.codename1.backend.Database.open(":memory:");
            com.codename1.orm.session.Session session=new com.codename1.impl.orm.SessionImpl(new com.codename1.impl.orm.BackendSqlAccess(null,db,db.dialect()),models);
            try { session.createTables(); } finally { session.close(); db.close(); }
        }
    }

    @Test
    public void keyedByValueSetsAreSizedByTheirValue() throws Exception {
        for(String type:Arrays.asList("Long","String")) {
            File classes=tmp.newFolder();Map<String,String> sources=new java.util.LinkedHashMap<String,String>();String imports="package widekey; import com.codename1.annotations.*; import com.codename1.annotations.db.*; import java.util.*; ";
            sources.put("widekey.Key",imports+"@Embeddable public class Key { public String a=\"a\"; public String b=\"b\"; public String c=\"c\"; }");
            sources.put("widekey.Entry",imports+"@Entity public class Entry { @EmbeddedId public Key key=new Key(); @ElementCollection(positionColumn=\"\") public Set<"+type+"> values=new HashSet<"+type+">(); }");
            JavaSourceCompiler.compile(sources,classes,Arrays.asList(testClassesDir()));
            ProcessorContext ctx=runProcessor(classes,backendClasspath());assertFalse(ctx.getErrors().toString(),ctx.hasErrors());
            try(java.net.URLClassLoader loader=new java.net.URLClassLoader(new URL[]{classes.toURI().toURL()},getClass().getClassLoader())) {
                Map<String,com.codename1.impl.orm.EntityModel<?>> models=new java.util.LinkedHashMap<String,com.codename1.impl.orm.EntityModel<?>>();
                models.put("widekey.Entry",(com.codename1.impl.orm.EntityModel)loader.loadClass("widekey.EntryCn1BackendModel").newInstance());
                com.codename1.backend.Database db=com.codename1.backend.Database.open(":memory:");
                com.codename1.orm.session.Session session=new com.codename1.impl.orm.SessionImpl(new com.codename1.impl.orm.BackendSqlAccess(null,db,db.dialect()),models);
                try {
                    if("Long".equals(type)) session.createTables();
                    else {
                        com.codename1.orm.session.PersistenceException e=org.junit.Assert.assertThrows(com.codename1.orm.session.PersistenceException.class,session::createTables);
                        assertTrue(e.getMessage(),e.getMessage().contains("exceeds the portable limit of 3072 bytes"));
                    }
                } finally { session.close();db.close(); }
            }
        }
    }

    @Test
    public void floatingPointSetsKeepTheirPositionColumn() throws Exception {
        for(String type:Arrays.asList("Double","Float","Long")) {
            File classes=tmp.newFolder();Map<String,String> sources=new java.util.LinkedHashMap<String,String>();
            sources.put("floatset.Entry","package floatset; import com.codename1.annotations.*; import com.codename1.annotations.db.*; import java.util.*; "
                + "@Entity public class Entry { @Id public long id; @ElementCollection(positionColumn=\"\") public Set<"+type+"> values=new HashSet<"+type+">(); }");
            JavaSourceCompiler.compile(sources,classes,Arrays.asList(testClassesDir()));
            ProcessorContext ctx=runProcessor(classes,Collections.<String>emptyList());
            String errors=ctx.getErrors().toString();
            if("Long".equals(type)) assertFalse(errors,ctx.hasErrors());
            else assertTrue(type+": "+errors,errors.contains("A Set of java.lang."+type+" needs its position column"));
        }
    }

    /// An explicit column type wins over the @Temporal one, so it has to be a type
    /// that holds the value the converter writes.
    @Test
    public void temporalFieldsRejectAColumnTypeThatCannotHoldThem() throws Exception {
        String[][] cases={{"TIMESTAMP","BIGINT","false"},{"TIMESTAMP","DATE","false"},{"DATE","TIMESTAMP(3)","false"},{"DATE","varchar(20)","false"},
            {"TIMESTAMP","TIMESTAMP(3)","true"},{"TIMESTAMP","datetime(3)","true"},{"TIMESTAMP","TIMESTAMPTZ","true"},{"DATE","date","true"},{"DATE","TEXT","true"},
            // A declared coarser type opts in to losing the milliseconds.
            {"TIMESTAMP","TIMESTAMP(0)","true"},{"TIMESTAMP","DATETIME","true"},{"TIMESTAMP","datetime(6)","true"},{"TIMESTAMP","TIMESTAMP","true"}};
        for(String[] c:cases) {
            File classes=tmp.newFolder();Map<String,String> sources=new java.util.LinkedHashMap<String,String>();
            sources.put("temporaltype.Entry","package temporaltype; import com.codename1.annotations.*; import com.codename1.annotations.db.*; import java.util.Date; "
                + "@Entity public class Entry { @Id public long id; @Temporal(TemporalType."+c[0]+") @Column(type=\""+c[1]+"\") public Date at; }");
            JavaSourceCompiler.compile(sources,classes,Arrays.asList(testClassesDir()));
            ProcessorContext ctx=runProcessor(classes,Collections.<String>emptyList());
            String errors=ctx.getErrors().toString();
            if(Boolean.parseBoolean(c[2])) assertFalse(c[0]+" over "+c[1]+": "+errors,ctx.hasErrors());
            else assertTrue(c[0]+" over "+c[1]+": "+errors,errors.contains("does not hold a @Temporal("+c[0]+") value: at"));
        }
        File classes=tmp.newFolder();Map<String,String> sources=new java.util.LinkedHashMap<String,String>();
        sources.put("temporaltype.Diary","package temporaltype; import com.codename1.annotations.*; import com.codename1.annotations.db.*; import java.util.*; "
            + "@Entity public class Diary { @Id public long id; @Temporal(TemporalType.DATE) @ElementCollection public List<Date> days=new ArrayList<Date>(); }");
        JavaSourceCompiler.compile(sources,classes,Arrays.asList(testClassesDir()));
        String errors=runProcessor(classes,Collections.<String>emptyList()).getErrors().toString();
        assertTrue(errors,errors.contains("@Temporal applies to a single date or time field, not a relationship or collection: days"));
    }

    /// Instant, LocalDate and LocalDateTime map without an annotation, to the
    /// numbers a Date's default writes, and to native columns under @Temporal.
    /// Both models store, load, bind a query parameter and order by each one.
    @Test
    public void javaTimeFieldsRoundTripAndQuery() throws Exception {
        File classes=tmp.newFolder("javatime");Map<String,String> sources=new java.util.LinkedHashMap<String,String>();
        sources.put("javatime.Event","package javatime; import com.codename1.annotations.*; import com.codename1.annotations.db.*; import java.time.*; "
            + "@Entity public class Event { @Id public long id; public Instant at; public LocalDate day; public LocalDateTime local; "
            + "@Temporal(TemporalType.TIMESTAMP) public Instant nativeAt; @Temporal(TemporalType.DATE) public LocalDate nativeDay; @Temporal(TemporalType.TIMESTAMP) public LocalDateTime nativeLocal; public long rawAt; @Embedded public Span span=new Span(); }");
        sources.put("javatime.Span","package javatime; import com.codename1.annotations.db.*; import java.time.*; @Embeddable public class Span { public Instant until; }");
        JavaSourceCompiler.compile(sources,classes,Arrays.asList(testClassesDir()));
        ProcessorContext client=runProcessor(classes);assertFalse(client.getErrors().toString(),client.hasErrors());
        ProcessorContext backend=runProcessor(classes,backendClasspath());assertFalse(backend.getErrors().toString(),backend.hasErrors());
        java.time.Instant early=java.time.Instant.parse("1969-07-20T20:17:40.123456Z"),late=java.time.Instant.parse("2026-10-24T09:30:00.250Z");
        try(java.net.URLClassLoader loader=new java.net.URLClassLoader(new URL[]{classes.toURI().toURL()},getClass().getClassLoader())) {
            Class type=loader.loadClass("javatime.Event");
            for(String suffix:Arrays.asList("Cn1Model","Cn1BackendModel")) {
                Map<String,com.codename1.impl.orm.EntityModel<?>> models=new java.util.LinkedHashMap<String,com.codename1.impl.orm.EntityModel<?>>();models.put(type.getName(),(com.codename1.impl.orm.EntityModel)loader.loadClass(type.getName()+suffix).newInstance());
                com.codename1.backend.Database db=com.codename1.backend.Database.open(":memory:");com.codename1.orm.session.Session session=new com.codename1.impl.orm.SessionImpl(new com.codename1.impl.orm.BackendSqlAccess(null,db,db.dialect()),models);
                try {
                    session.createTables();session.beginTransaction();
                    for(java.time.Instant at:Arrays.asList(late,early)) {
                        Object e=type.newInstance();java.time.LocalDateTime local=java.time.LocalDateTime.ofInstant(at,java.time.ZoneOffset.UTC);
                        type.getField("at").set(e,at);type.getField("nativeAt").set(e,at);type.getField("day").set(e,local.toLocalDate());type.getField("nativeDay").set(e,local.toLocalDate());
                        type.getField("local").set(e,local);type.getField("nativeLocal").set(e,local);type.getField("rawAt").setLong(e,at.toEpochMilli());
                        Object span=type.getField("span").get(e);span.getClass().getField("until").set(span,at);session.persist(e);
                    }
                    Object empty=type.newInstance();session.persist(empty);session.commitTransaction();session.clear();
                    for(String field:Arrays.asList("at","nativeAt","day","nativeDay","local","nativeLocal")) {
                        java.util.List<?> rows=session.createQuery("select e from Event e where e."+field+" is not null order by e."+field).list();
                        assertEquals(suffix+" "+field,2,rows.size());
                        Object first=rows.get(0),second=rows.get(1);
                        // Milliseconds are kept, finer digits are dropped.
                        java.time.Instant truncated=java.time.Instant.ofEpochMilli(early.toEpochMilli());
                        Object expected=field.toLowerCase().endsWith("day")?java.time.LocalDate.of(1969,7,20)
                            :field.toLowerCase().endsWith("local")?java.time.LocalDateTime.ofInstant(truncated,java.time.ZoneOffset.UTC):truncated;
                        assertEquals(suffix+" "+field,expected,type.getField(field).get(first));
                        Object after=session.createQuery("select e from Event e where e."+field+" > :v").setParameter("v",expected).first();
                        assertEquals(suffix+" "+field,type.getField(field).get(second),type.getField(field).get(after));
                    }
                    java.util.List<?> spans=session.createQuery("select e from Event e where e.span.until < :v").setParameter("v",late).list();
                    assertEquals(suffix,1,spans.size());
                    Object loadedSpan=type.getField("span").get(spans.get(0));
                    assertEquals(suffix,java.time.Instant.ofEpochMilli(early.toEpochMilli()),loadedSpan.getClass().getField("until").get(loadedSpan));
                    // An aggregate of the field answers the field's type, not its storage.
                    assertEquals(suffix,java.time.Instant.ofEpochMilli(late.toEpochMilli()),session.createQuery("select max(e.at) from Event e").first());
                    assertEquals(suffix,java.time.LocalDate.of(1969,7,20),session.createQuery("select min(e.nativeDay) from Event e").first());
                    // The default Instant column is the epoch milliseconds a long holds.
                    assertEquals(1,session.createQuery("select e from Event e where e.rawAt = :v").setParameter("v",late.toEpochMilli()).list().size());
                    Object loadedEmpty=session.find(type,type.getField("id").get(empty));
                    for(String field:Arrays.asList("at","nativeAt","day","nativeDay","local","nativeLocal")) org.junit.Assert.assertNull(suffix+" "+field,type.getField(field).get(loadedEmpty));
                } finally { session.close();db.close(); }
            }
        }
        String[][] rejected={{"@Temporal(TemporalType.DATE) public java.time.Instant at;","@Temporal(DATE) does not hold a java.time.Instant: at"},
            {"@Temporal(TemporalType.TIMESTAMP) public java.time.LocalDate at;","@Temporal(TIMESTAMP) does not hold a java.time.LocalDate: at"},
            {"@Temporal(TemporalType.DATE) public java.time.LocalDateTime at;","@Temporal(DATE) does not hold a java.time.LocalDateTime: at"},
            {"@Temporal public java.time.LocalTime at;","@Temporal requires a java.util.Date, Instant, LocalDate or LocalDateTime field: at"}};
        for(String[] c:rejected) {
            File bad=tmp.newFolder();Map<String,String> badSources=new java.util.LinkedHashMap<String,String>();
            badSources.put("javatimebad.Entry","package javatimebad; import com.codename1.annotations.*; import com.codename1.annotations.db.*; @Entity public class Entry { @Id public long id; "+c[0]+" }");
            JavaSourceCompiler.compile(badSources,bad,Arrays.asList(testClassesDir()));
            String errors=runProcessor(bad,Collections.<String>emptyList()).getErrors().toString();
            assertTrue(errors,errors.contains(c[1]));
        }
    }

    /// Where java.time cannot go, the build says so once, in its own words --
    /// not as a relationship, and not as generated code that fails to compile.
    @Test
    public void javaTimeFieldsRejectUnsupportedPlacements() throws Exception {
        String imports="package javatimeplace; import com.codename1.annotations.*; import com.codename1.annotations.db.*; import java.util.*; import java.time.*; ";
        String[][] cases={
            {"@Id(autoIncrement=false) public Instant at; public long other;","Identifier fields cannot be java.time values: at"},
            {"@Id public long id; @Version public Instant at;","Version fields cannot be java.time values: at"},
            {"@Id public long id; public final com.codename1.properties.Property<Instant,Entry> at=new com.codename1.properties.Property<Instant,Entry>(\"at\");","A Property of java.time.Instant is not supported"},
            {"@Id(autoIncrement=false) @Temporal public Instant at; public long other;","Identifier and version fields cannot be @Temporal: at"},
            {"@Id public long id; @Temporal(TemporalType.DATE) public Instant at;","@Temporal(DATE) does not hold a java.time.Instant: at"},
            {"@Id public long id; @ElementCollection public List<Instant> at=new ArrayList<Instant>();","ElementCollection requires a supported scalar value: java.time.Instant"}};
        for(String[] c:cases) {
            File classes=tmp.newFolder();Map<String,String> sources=new java.util.LinkedHashMap<String,String>();
            sources.put("javatimeplace.Entry",imports+"@Entity public class Entry { "+c[0]+" }");
            JavaSourceCompiler.compile(sources,classes,Arrays.asList(testClassesDir()));
            String errors=runProcessor(classes,Collections.<String>emptyList()).getErrors().toString();
            assertTrue(errors,errors.contains(c[1]));
            assertFalse(errors,errors.contains("relationships are not yet supported"));
        }
        // A wall clock past what a long of milliseconds holds is refused, never wrapped.
        org.junit.Assert.assertThrows(IllegalArgumentException.class,()->new com.codename1.impl.orm.JavaTimeConverter.LocalDateTimeMillis().toDatabase(java.time.LocalDateTime.MAX));
        org.junit.Assert.assertThrows(IllegalArgumentException.class,()->new com.codename1.impl.orm.JavaTimeConverter.LocalDateTimeMillis().toDatabase(java.time.LocalDateTime.MIN));
        org.junit.Assert.assertThrows(ArithmeticException.class,()->new com.codename1.impl.orm.JavaTimeConverter.InstantMillis().toDatabase(java.time.Instant.MAX));
    }

    @Test
    public void booleanMappingsRejectNativeBooleanDeclarations() throws Exception {
        for(boolean backend:Arrays.asList(false,true)) for(String declaration:Arrays.asList("BOOLEAN","bool"," Boolean NOT NULL ")) {
            File classes=tmp.newFolder();Map<String,String> sources=new java.util.LinkedHashMap<String,String>();String imports="package nativebool; import com.codename1.annotations.*; ";
            sources.put("nativebool.Entry",imports+"@Entity public class Entry { @Id public long id; @Column(type=\""+declaration+"\") public boolean flag; @Column(type=\""+declaration+"\") public Boolean optional; }");JavaSourceCompiler.compile(sources,classes,Arrays.asList(testClassesDir()));ProcessorContext ctx=runProcessor(classes,backend?backendClasspath():Collections.<String>emptyList());assertTrue(ctx.hasErrors());assertTrue(ctx.getErrors().toString(),ctx.getErrors().toString().contains("Boolean mappings use numeric storage"));
        }
        File classes=tmp.newFolder();Map<String,String> sources=new java.util.LinkedHashMap<String,String>();sources.put("numericbool.Entry","package numericbool; import com.codename1.annotations.*; @Entity public class Entry { @Id public long id; @Column(type=\"SMALLINT\") public boolean flag; public Boolean optional; }");JavaSourceCompiler.compile(sources,classes,Arrays.asList(testClassesDir()));ProcessorContext client=runProcessor(classes);assertFalse(client.getErrors().toString(),client.hasErrors());ProcessorContext backend=runProcessor(classes,backendClasspath());assertFalse(backend.getErrors().toString(),backend.hasErrors());
    }

    @Test
    public void jpqlLiteralsUseMappedConvertersLikeNamedParameters() throws Exception {
        File classes=tmp.newFolder("mappedliterals");Map<String,String> sources=new java.util.LinkedHashMap<String,String>();String imports="package mappedliterals; import com.codename1.annotations.*; import com.codename1.annotations.db.*; ";
        sources.put("mappedliterals.Prefix","package mappedliterals; public class Prefix implements com.codename1.orm.session.AttributeConverter<String,String> { public String toDatabase(String value) { return value==null?null:\"db:\"+value; } public String fromDatabase(String value) { return value==null?null:value.substring(3); } }");
        sources.put("mappedliterals.Entry",imports+"@Entity public class Entry { @Id public long id; @Convert(converter=Prefix.class) public String code; }");
        JavaSourceCompiler.compile(sources,classes,Arrays.asList(testClassesDir()));ProcessorContext client=runProcessor(classes);assertFalse(client.getErrors().toString(),client.hasErrors());ProcessorContext backend=runProcessor(classes,backendClasspath());assertFalse(backend.getErrors().toString(),backend.hasErrors());
        try(java.net.URLClassLoader loader=new java.net.URLClassLoader(new URL[]{classes.toURI().toURL()},getClass().getClassLoader())) {
            Class type=loader.loadClass("mappedliterals.Entry");
            for(String suffix:Arrays.asList("Cn1Model","Cn1BackendModel")) {
                Map<String,com.codename1.impl.orm.EntityModel<?>> models=new java.util.LinkedHashMap<String,com.codename1.impl.orm.EntityModel<?>>();models.put(type.getName(),(com.codename1.impl.orm.EntityModel)loader.loadClass(type.getName()+suffix).newInstance());
                com.codename1.backend.Database db=com.codename1.backend.Database.open(":memory:");com.codename1.orm.session.Session session=new com.codename1.impl.orm.SessionImpl(new com.codename1.impl.orm.BackendSqlAccess(null,db,db.dialect()),models);
                try {
                    session.createTables();session.beginTransaction();Object entity=type.newInstance();type.getField("code").set(entity,"Paris");session.persist(entity);session.commitTransaction();Object id=type.getField("id").get(entity);
                    for(String predicate:Arrays.asList("e.code='Paris'","'Paris'=e.code","e.code=('Paris')","e.code in ('Paris','Rome')","e.code between 'Paris' and 'Rome'","e.code like 'Par%'","e.code like 'Par%' escape '!'","coalesce(e.code,'Rome')='Paris'","e.code=nullif('Paris','Rome')")) {
                        com.codename1.orm.session.JpqlQuery query=session.createQuery("select e from Entry e where "+predicate);org.junit.Assert.assertEquals(predicate,1,query.list().size());org.junit.Assert.assertEquals(predicate,1,query.list().size());
                    }
                    org.junit.Assert.assertEquals(1,session.createQuery("select e from Entry e where e.code=:code").setParameter("code","Paris").list().size());
                    org.junit.Assert.assertEquals("Paris",session.createQuery("select 'Paris' from Entry e",String.class).first());
                    session.beginTransaction();org.junit.Assert.assertEquals(1,session.createQuery("update Entry e set e.code='Rome' where e.code='Paris'").executeUpdate());session.commitTransaction();session.clear();session.clear();org.junit.Assert.assertEquals("Rome",type.getField("code").get(session.find(type,id)));
                } finally { session.close();db.close(); }
            }
        }
    }

    @Test
    public void cancellingFreshOwnerPreservesRemovalOfPersistedDescendants() throws Exception {
        File classes=tmp.newFolder("cancelledowner");Map<String,String> sources=new java.util.LinkedHashMap<String,String>();String imports="package cancelledowner; import com.codename1.annotations.*; import com.codename1.annotations.db.*; ";
        sources.put("cancelledowner.Node",imports+"@Entity public class Node { @Id public long id; @ManyToOne(cascade=CascadeType.ALL) public Node child; }");
        JavaSourceCompiler.compile(sources,classes,Arrays.asList(testClassesDir()));ProcessorContext client=runProcessor(classes);assertFalse(client.getErrors().toString(),client.hasErrors());ProcessorContext backend=runProcessor(classes,backendClasspath());assertFalse(backend.getErrors().toString(),backend.hasErrors());
        try(java.net.URLClassLoader loader=new java.net.URLClassLoader(new URL[]{classes.toURI().toURL()},getClass().getClassLoader())) {
            Class type=loader.loadClass("cancelledowner.Node");
            for(String suffix:Arrays.asList("Cn1Model","Cn1BackendModel")) {
                Map<String,com.codename1.impl.orm.EntityModel<?>> models=new java.util.LinkedHashMap<String,com.codename1.impl.orm.EntityModel<?>>();models.put(type.getName(),(com.codename1.impl.orm.EntityModel)loader.loadClass(type.getName()+suffix).newInstance());
                com.codename1.backend.Database db=com.codename1.backend.Database.open(":memory:");com.codename1.orm.session.Session session=new com.codename1.impl.orm.SessionImpl(new com.codename1.impl.orm.BackendSqlAccess(null,db,db.dialect()),models);
                try {
                    session.createTables();session.beginTransaction();Object child=type.newInstance(),grandchild=type.newInstance();type.getField("child").set(child,grandchild);session.persist(child);session.commitTransaction();org.junit.Assert.assertEquals(2,session.query(type).count());
                    session.beginTransaction();Object owner=type.newInstance();type.getField("child").set(owner,child);session.persist(owner);session.remove(owner);assertFalse(session.contains(owner));session.commitTransaction();session.clear();org.junit.Assert.assertEquals(0,session.query(type).count());
                    session.beginTransaction();Object fresh=type.newInstance(),freshChild=type.newInstance();type.getField("child").set(fresh,freshChild);session.persist(fresh);session.remove(fresh);session.commitTransaction();org.junit.Assert.assertEquals(0,session.query(type).count());
                } finally { session.close();db.close(); }
            }
        }
    }

    @Test
    public void bulkAssignmentsRequireMatchingDomainEncodings() throws Exception {
        File classes=tmp.newFolder("assignmentdomains");Map<String,String> sources=new java.util.LinkedHashMap<String,String>();
        String imports="package assignmentdomains; import com.codename1.annotations.*; import com.codename1.annotations.db.*; ";
        sources.put("assignmentdomains.State","package assignmentdomains; public enum State { OPEN, CLOSED }");
        sources.put("assignmentdomains.Color","package assignmentdomains; public enum Color { RED, BLUE }");
        for(String converter:Arrays.asList("First","Second")) sources.put("assignmentdomains."+converter,"package assignmentdomains; public class "+converter+" implements com.codename1.orm.session.AttributeConverter<String,String> { public String toDatabase(String value) { return value==null?null:\""+converter+":\"+value; } public String fromDatabase(String value) { return value==null?null:value.substring("+(converter.length()+1)+"); } }");
        sources.put("assignmentdomains.Entry",imports+"@Entity public class Entry { @Id public long id; public State state=State.OPEN,otherState=State.CLOSED; public Color color=Color.RED; public String text=\"raw\"; @Convert(converter=First.class) public String first=\"a\",same=\"b\"; @Convert(converter=Second.class) public String second=\"c\"; }");
        JavaSourceCompiler.compile(sources,classes,Arrays.asList(testClassesDir()));
        ProcessorContext client=runProcessor(classes);assertFalse(client.getErrors().toString(),client.hasErrors());ProcessorContext backend=runProcessor(classes,backendClasspath());assertFalse(backend.getErrors().toString(),backend.hasErrors());
        try(java.net.URLClassLoader loader=new java.net.URLClassLoader(new URL[]{classes.toURI().toURL()},getClass().getClassLoader())) {
            Class type=loader.loadClass("assignmentdomains.Entry");
            for(String suffix:Arrays.asList("Cn1Model","Cn1BackendModel")) {
                Map<String,com.codename1.impl.orm.EntityModel<?>> models=new java.util.LinkedHashMap<String,com.codename1.impl.orm.EntityModel<?>>();models.put(type.getName(),(com.codename1.impl.orm.EntityModel)loader.loadClass(type.getName()+suffix).newInstance());
                com.codename1.backend.Database db=com.codename1.backend.Database.open(":memory:");com.codename1.orm.session.Session session=new com.codename1.impl.orm.SessionImpl(new com.codename1.impl.orm.BackendSqlAccess(null,db,db.dialect()),models);
                try {
                    session.createTables();session.beginTransaction();Object entity=type.newInstance();session.persist(entity);session.commitTransaction();Object id=type.getField("id").get(entity);session.beginTransaction();
                    for(String assignment:Arrays.asList("state=e.color","state=e.text","text=e.state","first=e.second","first=e.text","text=e.first","first=coalesce(e.same,e.second)","state=(select max(i.color) from Entry i)")) {
                        try { session.createQuery("update Entry e set e."+assignment);fail("Accepted incompatible assignment: "+assignment); } catch(IllegalArgumentException expected) { assertTrue(expected.getMessage().contains("mapping")); }
                    }
                    org.junit.Assert.assertEquals(1,session.createQuery("update Entry e set e.state=e.otherState,e.first=coalesce(e.same,e.first)").executeUpdate());session.commitTransaction();session.clear();
                    Object loaded=session.find(type,id);org.junit.Assert.assertEquals("CLOSED",type.getField("state").get(loaded).toString());org.junit.Assert.assertEquals("b",type.getField("first").get(loaded));org.junit.Assert.assertEquals("c",type.getField("second").get(loaded));
                } finally { session.close();db.close(); }
            }
        }
    }

    @Test
    public void embeddedIdentifiersRejectConvertersAtAnyDepth() throws Exception {
        for(boolean nested:Arrays.asList(false,true)) for(boolean backend:Arrays.asList(false,true)) {
            File classes=tmp.newFolder();Map<String,String> sources=new java.util.LinkedHashMap<String,String>();
            String imports="package convertedid; import com.codename1.annotations.*; import com.codename1.annotations.db.*; ";
            sources.put("convertedid.Prefix","package convertedid; public class Prefix implements com.codename1.orm.session.AttributeConverter<String,String> { public String toDatabase(String value) { return value; } public String fromDatabase(String value) { return value; } }");
            sources.put("convertedid.Part",imports+"@Embeddable public class Part { @Convert(converter=Prefix.class) public String value; }");
            sources.put("convertedid.Key",imports+"@Embeddable public class Key { "+(nested?"@Embedded public Part part;":"@Convert(converter=Prefix.class) public String value;")+" }");
            sources.put("convertedid.Entry",imports+"@Entity public class Entry { @EmbeddedId public Key key; }");
            JavaSourceCompiler.compile(sources,classes,Arrays.asList(testClassesDir()));ProcessorContext ctx=runProcessor(classes,backend?backendClasspath():Collections.<String>emptyList());
            assertTrue(ctx.hasErrors());assertTrue(ctx.getErrors().toString(),ctx.getErrors().toString().contains("Identifier and version fields cannot declare converters"));
        }
    }

    @Test
    public void owningCollectionsCanSwapAndMoveChildrenInOneFlush() throws Exception {
        for(boolean ordered:Arrays.asList(false,true)) {
            File classes=tmp.newFolder();Map<String,String> sources=new java.util.LinkedHashMap<String,String>();String imports="package movedlinks; import com.codename1.annotations.*; import com.codename1.annotations.db.*; ";
            sources.put("movedlinks.Child",imports+"@Entity public class Child { @Id public long id; }");
            sources.put("movedlinks.Owner",imports+"@Entity public class Owner { @Id public long id; @OneToMany(cascade=CascadeType.PERSIST) "+(ordered?"@OrderColumn(name=\"position\") ":"")+"public java.util.List<Child> children=new java.util.ArrayList<Child>(); }");
            JavaSourceCompiler.compile(sources,classes,Arrays.asList(testClassesDir()));ProcessorContext client=runProcessor(classes);assertFalse(client.getErrors().toString(),client.hasErrors());ProcessorContext backend=runProcessor(classes,backendClasspath());assertFalse(backend.getErrors().toString(),backend.hasErrors());
            try(java.net.URLClassLoader loader=new java.net.URLClassLoader(new URL[]{classes.toURI().toURL()},getClass().getClassLoader())) {
                Class ownerType=loader.loadClass("movedlinks.Owner"),childType=loader.loadClass("movedlinks.Child");
                for(String suffix:Arrays.asList("Cn1Model","Cn1BackendModel")) {
                    Map<String,com.codename1.impl.orm.EntityModel<?>> models=new java.util.LinkedHashMap<String,com.codename1.impl.orm.EntityModel<?>>();for(Class type:Arrays.asList(ownerType,childType)) models.put(type.getName(),(com.codename1.impl.orm.EntityModel)loader.loadClass(type.getName()+suffix).newInstance());
                    com.codename1.backend.Database db=com.codename1.backend.Database.open(":memory:");com.codename1.orm.session.Session session=new com.codename1.impl.orm.SessionImpl(new com.codename1.impl.orm.BackendSqlAccess(null,db,db.dialect()),models);
                    try {
                        session.createTables();session.beginTransaction();Object a=ownerType.newInstance(),b=ownerType.newInstance(),x=childType.newInstance(),y=childType.newInstance();
                        java.util.List left=(java.util.List)ownerType.getField("children").get(a),right=(java.util.List)ownerType.getField("children").get(b);left.add(x);right.add(y);session.persist(a);session.persist(b);session.commitTransaction();
                        Object aId=ownerType.getField("id").get(a),bId=ownerType.getField("id").get(b),xId=childType.getField("id").get(x),yId=childType.getField("id").get(y);
                        session.beginTransaction();left.clear();right.clear();left.add(y);right.add(x);session.commitTransaction();session.clear();
                        a=session.find(ownerType,aId);b=session.find(ownerType,bId);session.initialize(a,"children");session.initialize(b,"children");left=(java.util.List)ownerType.getField("children").get(a);right=(java.util.List)ownerType.getField("children").get(b);
                        org.junit.Assert.assertEquals(yId,childType.getField("id").get(left.get(0)));org.junit.Assert.assertEquals(xId,childType.getField("id").get(right.get(0)));
                        session.beginTransaction();left.addAll(right);right.clear();session.commitTransaction();session.clear();a=session.find(ownerType,aId);b=session.find(ownerType,bId);session.initialize(a,"children");session.initialize(b,"children");left=(java.util.List)ownerType.getField("children").get(a);right=(java.util.List)ownerType.getField("children").get(b);org.junit.Assert.assertEquals(2,left.size());assertTrue(right.isEmpty());org.junit.Assert.assertEquals(2,session.query(childType).count());
                        if(ordered) { org.junit.Assert.assertEquals(yId,childType.getField("id").get(left.get(0)));org.junit.Assert.assertEquals(xId,childType.getField("id").get(left.get(1))); }
                    } finally { session.close();db.close(); }
                }
            }
        }
    }

    @Test
    public void persistRevivesEntireRemovedAggregateIncludingCycles() throws Exception {
        File classes=tmp.newFolder("revived");Map<String,String> sources=new java.util.LinkedHashMap<String,String>();String imports="package revived; import com.codename1.annotations.*; import com.codename1.annotations.db.*; ";
        sources.put("revived.Node",imports+"@Entity public class Node { @Id public long id; @OneToMany(cascade=CascadeType.ALL) public java.util.List<Node> children=new java.util.ArrayList<Node>(); }");
        JavaSourceCompiler.compile(sources,classes,Arrays.asList(testClassesDir()));ProcessorContext client=runProcessor(classes);assertFalse(client.getErrors().toString(),client.hasErrors());ProcessorContext backend=runProcessor(classes,backendClasspath());assertFalse(backend.getErrors().toString(),backend.hasErrors());
        try(java.net.URLClassLoader loader=new java.net.URLClassLoader(new URL[]{classes.toURI().toURL()},getClass().getClassLoader())) {
            Class type=loader.loadClass("revived.Node");
            for(String suffix:Arrays.asList("Cn1Model","Cn1BackendModel")) {
                Map<String,com.codename1.impl.orm.EntityModel<?>> models=new java.util.LinkedHashMap<String,com.codename1.impl.orm.EntityModel<?>>();models.put(type.getName(),(com.codename1.impl.orm.EntityModel)loader.loadClass(type.getName()+suffix).newInstance());
                com.codename1.backend.Database db=com.codename1.backend.Database.open(":memory:");com.codename1.orm.session.Session session=new com.codename1.impl.orm.SessionImpl(new com.codename1.impl.orm.BackendSqlAccess(null,db,db.dialect()),models);
                try {
                    session.createTables();session.beginTransaction();java.util.List<Object> nodes=new java.util.ArrayList<Object>();for(int i=0;i<5;i++) nodes.add(type.newInstance());
                    for(int i=0;i<nodes.size();i++) ((java.util.List)type.getField("children").get(nodes.get(i))).add(nodes.get((i+1)%nodes.size()));session.persist(nodes.get(0));session.commitTransaction();
                    for(int round=0;round<3;round++) { session.beginTransaction();session.remove(nodes.get(0));session.persist(nodes.get(0));session.flush();session.commitTransaction();org.junit.Assert.assertEquals(5,session.query(type).count()); }
                    Object rootId=type.getField("id").get(nodes.get(0));session.clear();Object root=session.find(type,rootId),next=root;for(int i=0;i<5;i++) { session.initialize(next,"children");java.util.List children=(java.util.List)type.getField("children").get(next);org.junit.Assert.assertEquals(1,children.size());next=children.get(0); }org.junit.Assert.assertSame(root,next);
                } finally { session.close();db.close(); }
            }
        }
    }

    @Test
    public void generatedStringConvertersAndForeignKeysUsePortableValues() throws Exception {
        File classes=tmp.newFolder("portablevalues");Map<String,String> sources=new java.util.LinkedHashMap<String,String>();
        sources.put("portablevalues.Prefix","package portablevalues; public class Prefix implements com.codename1.orm.session.AttributeConverter<String,String> { public String toDatabase(String value) { return value==null?null:\"x:\"+value; } public String fromDatabase(String value) { return value==null?null:value.substring(2); } }");
        sources.put("portablevalues.Key","package portablevalues; import com.codename1.annotations.*; @Entity(table=\"portable_key\") public class Key { @Id(autoIncrement=false) public String id; }");
        sources.put("portablevalues.Holder","package portablevalues; import com.codename1.annotations.*; import com.codename1.annotations.db.*; @Entity(table=\"portable_holder\") public class Holder { @Id public long id; @ManyToOne public Key target; @Convert(converter=Prefix.class) public String code; }");
        JavaSourceCompiler.compile(sources,classes,Arrays.asList(testClassesDir()));
        ProcessorContext client=runProcessor(classes);assertFalse(client.getErrors().toString(),client.hasErrors());ProcessorContext backend=runProcessor(classes,backendClasspath());assertFalse(backend.getErrors().toString(),backend.hasErrors());
        try(java.net.URLClassLoader loader=new java.net.URLClassLoader(new URL[]{classes.toURI().toURL()},getClass().getClassLoader())) {
            Class keyType=loader.loadClass("portablevalues.Key"),holderType=loader.loadClass("portablevalues.Holder");
            for(String suffix:Arrays.asList("Cn1Model","Cn1BackendModel")) {
                Map<String,com.codename1.impl.orm.EntityModel<?>> models=new java.util.LinkedHashMap<String,com.codename1.impl.orm.EntityModel<?>>();
                for(Class type:Arrays.asList(keyType,holderType)) models.put(type.getName(),(com.codename1.impl.orm.EntityModel)loader.loadClass(type.getName()+suffix).newInstance());
                com.codename1.backend.Database db=com.codename1.backend.Database.open(":memory:");com.codename1.orm.session.Session session=new com.codename1.impl.orm.SessionImpl(new com.codename1.impl.orm.BackendSqlAccess(null,db,db.dialect()),models);
                try {
                    session.createTables();session.beginTransaction();Object holder=holderType.newInstance();holderType.getField("code").set(holder,"alpha");session.persist(holder);session.commitTransaction();
                    org.junit.Assert.assertSame(holder,session.query(holderType).like("code","al%").first());
                    String overlong=new String(new char[256]).replace('\0','a');db.execute("INSERT INTO portable_key (id) VALUES (?)",new Object[]{overlong});
                    Object key=keyType.newInstance();keyType.getField("id").set(key,overlong);Object invalid=holderType.newInstance();holderType.getField("target").set(invalid,key);session.beginTransaction();
                    try { session.persist(invalid);session.flush();fail("Foreign key must have the portable text bound"); } catch(com.codename1.orm.session.PersistenceException expected) { assertTrue(expected.getMessage().contains("255"));session.rollbackTransaction(); }
                } finally { session.close();db.close(); }
            }
        }
    }

    @Test
    public void convertersAndUniqueIndexesPreserveDomainValues() throws Exception {
        File classes=tmp.newFolder("converted");Map<String,String> sources=new java.util.LinkedHashMap<String,String>();
        sources.put("converted.Code","package converted; public class Code { public String value; public Code(String value) { this.value=value; } }");
        sources.put("converted.CodeConverter","package converted; public class CodeConverter implements com.codename1.orm.session.AttributeConverter<Code,String> { public String toDatabase(Code c) { return c==null?null:c.value; } public Code fromDatabase(String value) { return value==null?null:new Code(value); } }");
        sources.put("converted.Entry","package converted; import com.codename1.annotations.*; import com.codename1.annotations.db.*; @Entity(indexes=@Index(name=\"converted_code\",fields=\"code\",unique=true)) public class Entry { @Id public long id; @Convert(converter=CodeConverter.class) public Code code; }");
        JavaSourceCompiler.compile(sources,classes,Arrays.asList(testClassesDir()));
        ProcessorContext client=runProcessor(classes);assertFalse(client.getErrors().toString(),client.hasErrors());
        ProcessorContext ctx=runProcessor(classes,backendClasspath());assertFalse(ctx.getErrors().toString(),ctx.hasErrors());
        java.net.URLClassLoader loader=new java.net.URLClassLoader(new URL[]{classes.toURI().toURL()},getClass().getClassLoader());
        loader.loadClass("cn1app.BackendDaoBootstrap").newInstance();Class type=loader.loadClass("converted.Entry"),codeType=loader.loadClass("converted.Code");
        com.codename1.backend.orm.EntityManager em=com.codename1.backend.orm.EntityManager.open(com.codename1.backend.Database.open(":memory:"));
        com.codename1.orm.session.Session s=em.openSession();
        try {
            s.createTables();s.validateSchema();s.beginTransaction();Object entity=type.newInstance(),code=codeType.getConstructor(String.class).newInstance("ABC");type.getField("code").set(entity,code);s.persist(entity);s.commitTransaction();
            Object id=type.getField("id").get(entity);s.clear();Object loaded=s.query(type).eq("code",code).first();
            org.junit.Assert.assertEquals("ABC",codeType.getField("value").get(type.getField("code").get(loaded)));
            s.beginTransaction();codeType.getField("value").set(type.getField("code").get(loaded),"DEF");s.commitTransaction();s.clear();
            org.junit.Assert.assertEquals("DEF",codeType.getField("value").get(type.getField("code").get(s.find(type,id))));
            Object included=codeType.getConstructor(String.class).newInstance("DEF"),excluded=codeType.getConstructor(String.class).newInstance("missing");
            org.junit.Assert.assertSame(s.find(type,id),s.query(type).in("code",excluded,included).first());
            org.junit.Assert.assertSame(s.find(type,id),s.query(type).ge("code",included).first());
            s.beginTransaction();org.junit.Assert.assertEquals(1,s.createQuery("update converted.Entry e set e.code=:code").setParameter("code",included).executeUpdate());s.commitTransaction();
            Object projected=s.createQuery("select e.code from converted.Entry e",codeType).first();org.junit.Assert.assertEquals("DEF",codeType.getField("value").get(projected));
            org.junit.Assert.assertSame(s.find(type,id),s.createQuery("select e from converted.Entry e where e.code in (:first, :second)",type).setParameter("first",excluded).setParameter("second",included).first());
            org.junit.Assert.assertSame(s.find(type,id),s.createQuery("select e from converted.Entry e where e.code in (:first, :second)",type).setParameter("first",included).setParameter("second",excluded).first());
            org.junit.Assert.assertNull(s.createQuery("select e from converted.Entry e where e.code not in (:first, :second)",type).setParameter("first",excluded).setParameter("second",included).first());
            try { s.createQuery("select e from converted.Entry e where e.code in ('missing', :second)",type).setParameter("second",included).first();fail("A string literal is not a Code domain value"); } catch(IllegalArgumentException expected) { assertTrue(expected.getMessage().contains("Converter input requires")); }
            org.junit.Assert.assertSame(s.find(type,id),s.createQuery("select e from converted.Entry e where e.code = coalesce((:code), e.code)",type).setParameter("code",included).first());
            org.junit.Assert.assertSame(s.find(type,id),s.createQuery("select e from converted.Entry e where coalesce(:code, e.code) = e.code",type).setParameter("code",null).first());
            s.beginTransaction();org.junit.Assert.assertEquals(1,s.createQuery("update converted.Entry e set e.code = coalesce(:code, e.code)").setParameter("code",included).executeUpdate());s.commitTransaction();
            Object low=codeType.getConstructor(String.class).newInstance("D"),high=codeType.getConstructor(String.class).newInstance("Z");
            org.junit.Assert.assertSame(s.find(type,id),s.createQuery("select e from converted.Entry e where e.code between :low and :high",type).setParameter("low",low).setParameter("high",high).first());
            org.junit.Assert.assertNull(s.createQuery("select e from converted.Entry e where e.code not between :low and :high",type).setParameter("low",low).setParameter("high",high).first());
            org.junit.Assert.assertNull(s.createQuery("select e from converted.Entry e where e.code between :low and :high",type).setParameter("low",codeType.getConstructor(String.class).newInstance("X")).setParameter("high",high).first());
            Object pattern=codeType.getConstructor(String.class).newInstance("D%");
            org.junit.Assert.assertSame(s.find(type,id),s.createQuery("select e from converted.Entry e where e.code like :pattern",type).setParameter("pattern",pattern).first());
            org.junit.Assert.assertNull(s.createQuery("select e from converted.Entry e where e.code not like :pattern",type).setParameter("pattern",pattern).first());
            org.junit.Assert.assertSame(s.find(type,id),s.createQuery("select e from converted.Entry e where e.code like :pattern escape :escape",type).setParameter("pattern",pattern).setParameter("escape","!").first());
            org.junit.Assert.assertNull(s.createQuery("select e from converted.Entry e where e.code like :pattern",type).setParameter("pattern",null).first());
            s.beginTransaction();Object replacement=codeType.getConstructor(String.class).newInstance("BULK");
            org.junit.Assert.assertEquals(1,s.createQuery("update converted.Entry e set e.code = :code where e.id = :id").setParameter("code",replacement).setParameter("id",id).executeUpdate());s.commitTransaction();s.clear();
            org.junit.Assert.assertEquals("BULK",codeType.getField("value").get(type.getField("code").get(s.find(type,id))));
            s.beginTransaction();org.junit.Assert.assertEquals(1,s.createQuery("update converted.Entry e set e.code = :code where e.id = :id").setParameter("code",null).setParameter("id",id).executeUpdate());s.commitTransaction();s.clear();
            org.junit.Assert.assertNull(type.getField("code").get(s.find(type,id)));
            s.beginTransaction();s.createQuery("update converted.Entry e set e.code = :code").setParameter("code",codeType.getConstructor(String.class).newInstance("DEF")).executeUpdate();s.commitTransaction();
            s.beginTransaction();Object duplicate=type.newInstance();type.getField("code").set(duplicate,codeType.getConstructor(String.class).newInstance("DEF"));
            try { s.persist(duplicate);s.commitTransaction();fail("Unique index must reject duplicate domain values"); } catch(com.codename1.orm.session.PersistenceException expected) { s.rollbackTransaction(); }
        } finally { s.close();em.close();loader.close(); }
    }

    @Test
    public void scalarDomainProjectionsAndJoinedEmbeddedPathsWorkForBothModels() throws Exception {
        File classes=tmp.newFolder("scalarprojections");Map<String,String> sources=new java.util.LinkedHashMap<String,String>();
        sources.put("scalarprojections.State","package scalarprojections; public enum State { ACTIVE, INACTIVE }");
        sources.put("scalarprojections.Prefix","package scalarprojections; public class Prefix implements com.codename1.orm.session.AttributeConverter<String,String> { public String toDatabase(String value) { return value==null?null:\"db:\"+value; } public String fromDatabase(String value) { return value==null?null:value.substring(3); } }");
        sources.put("scalarprojections.Address","package scalarprojections; import com.codename1.annotations.db.*; @Embeddable public class Address { @Convert(converter=Prefix.class) public String city; }");
        sources.put("scalarprojections.Owner","package scalarprojections; import com.codename1.annotations.*; import com.codename1.annotations.db.*; @Entity(table=\"projection_owners\") @Inheritance public abstract class Owner { @Id public long id; public boolean active; public Boolean optional; public char letter; public java.util.Date moment; public State status; @Embedded public Address address=new Address(); }");
        sources.put("scalarprojections.Person","package scalarprojections; import com.codename1.annotations.*; @Entity public class Person extends Owner { public String name; }");
        sources.put("scalarprojections.Ticket","package scalarprojections; import com.codename1.annotations.*; import com.codename1.annotations.db.*; @Entity(table=\"projection_tickets\") public class Ticket { @Id public long id; @ManyToOne(cascade=CascadeType.PERSIST) public Owner owner; }");
        JavaSourceCompiler.compile(sources,classes,Arrays.asList(testClassesDir()));ProcessorContext client=runProcessor(classes);assertFalse(client.getErrors().toString(),client.hasErrors());ProcessorContext backend=runProcessor(classes,backendClasspath());assertFalse(backend.getErrors().toString(),backend.hasErrors());
        try(java.net.URLClassLoader loader=new java.net.URLClassLoader(new URL[]{classes.toURI().toURL()},getClass().getClassLoader())) {
            Class ownerType=loader.loadClass("scalarprojections.Owner"),personType=loader.loadClass("scalarprojections.Person"),ticketType=loader.loadClass("scalarprojections.Ticket"),stateType=loader.loadClass("scalarprojections.State");Object active=Enum.valueOf(stateType,"ACTIVE");
            for(String suffix:Arrays.asList("Cn1Model","Cn1BackendModel")) {
                Map<String,com.codename1.impl.orm.EntityModel<?>> models=new java.util.LinkedHashMap<String,com.codename1.impl.orm.EntityModel<?>>();for(Class type:Arrays.asList(ownerType,personType,ticketType)) models.put(type.getName(),(com.codename1.impl.orm.EntityModel)loader.loadClass(type.getName()+suffix).newInstance());
                com.codename1.backend.Database db=com.codename1.backend.Database.open(":memory:");com.codename1.orm.session.Session session=new com.codename1.impl.orm.SessionImpl(new com.codename1.impl.orm.BackendSqlAccess(null,db,db.dialect()),models);
                try {
                    session.createTables();Object owner=personType.newInstance();ownerType.getField("active").set(owner,true);ownerType.getField("letter").set(owner,'Q');ownerType.getField("moment").set(owner,new java.util.Date(1234));ownerType.getField("status").set(owner,active);Object address=ownerType.getField("address").get(owner);address.getClass().getField("city").set(address,"Paris");Object ticket=ticketType.newInstance();ticketType.getField("owner").set(ticket,owner);session.beginTransaction();session.persist(ticket);session.commitTransaction();
                    org.junit.Assert.assertEquals(Boolean.TRUE,session.createQuery("select o.active from scalarprojections.Owner o",Boolean.class).first());
                    org.junit.Assert.assertNull(session.createQuery("select o.optional from scalarprojections.Owner o",Boolean.class).first());
                    org.junit.Assert.assertEquals(Character.valueOf('Q'),session.createQuery("select o.letter from scalarprojections.Owner o",Character.class).first());
                    org.junit.Assert.assertEquals(new java.util.Date(1234),session.createQuery("select o.moment from scalarprojections.Owner o",java.util.Date.class).first());
                    org.junit.Assert.assertEquals(active,session.createQuery("select o.status from scalarprojections.Owner o",stateType).first());
                    Object[] row=(Object[])session.createQuery("select o.active,o.status,o.moment,o.letter from scalarprojections.Owner o").first();org.junit.Assert.assertArrayEquals(new Object[]{true,active,new java.util.Date(1234),'Q'},row);
                    org.junit.Assert.assertEquals(1,session.createQuery("select o from scalarprojections.Owner o where o.active and NOT false").list().size());
                    org.junit.Assert.assertSame(ticket,session.query(ticketType).eq("owner.address.city","Paris").orderBy("owner.address.city",true).first());
                    org.junit.Assert.assertSame(ticket,session.query(ticketType).join("owner").like("owner.address.city","Pa%").first());
                    org.junit.Assert.assertEquals("Paris",session.createQuery("select t.owner.address.city from scalarprojections.Ticket t where t.owner.address.city=:city",String.class).setParameter("city","Paris").first());
                    for(String query:Arrays.asList("select t.owner from scalarprojections.Ticket t","select (t.owner) from scalarprojections.Ticket t","select coalesce(t.owner,t.owner) from scalarprojections.Ticket t","select o from scalarprojections.Ticket t join t.owner o")) {
                        org.junit.Assert.assertThrows(IllegalArgumentException.class,()->session.createQuery(query));
                    }
                    org.junit.Assert.assertEquals(Long.valueOf(1),session.createQuery("select count(t.owner) from scalarprojections.Ticket t",Long.class).first());
                    org.junit.Assert.assertEquals(Boolean.TRUE,session.createQuery("select t.owner is not null from scalarprojections.Ticket t",Boolean.class).first());
                    org.junit.Assert.assertEquals(ownerType.getField("id").get(owner),session.createQuery("select t.owner.id from scalarprojections.Ticket t",Long.class).first());
                    org.junit.Assert.assertEquals("Paris",session.createQuery("select o.address.city from scalarprojections.Ticket t join t.owner o",String.class).first());
                    org.junit.Assert.assertEquals(active,session.createQuery("select (select max(o.status) from scalarprojections.Owner o) from scalarprojections.Ticket t",stateType).first());
                    // #6240: an entity bound as a parameter, theta and ad-hoc entity joins,
                    // and a relationship id path in a bulk delete.
                    org.junit.Assert.assertEquals(1,session.createQuery("select t from scalarprojections.Ticket t where t.owner = :o").setParameter("o",owner).list().size());
                    org.junit.Assert.assertEquals(1,session.createQuery("select t from scalarprojections.Ticket t, scalarprojections.Person p where t.owner.id = p.id and p.active = true").list().size());
                    org.junit.Assert.assertEquals(1,session.createQuery("select t from scalarprojections.Ticket t join scalarprojections.Person p on t.owner.id = p.id where p.active = true").list().size());
                    org.junit.Assert.assertEquals(0,session.createQuery("select t from scalarprojections.Ticket t join scalarprojections.Person p on t.owner.id = p.id where p.active = false").list().size());
                    // A joined alias navigated after its join was read: the relationship
                    // join it needs follows that alias, not the FROM text taken before.
                    org.junit.Assert.assertEquals(1,session.createQuery("select p from scalarprojections.Person p, scalarprojections.Ticket t where t.owner.id = p.id and t.owner.address.city = 'Paris' order by t.owner.address.city").list().size());
                    org.junit.Assert.assertEquals(1,session.createQuery("select p from scalarprojections.Person p join scalarprojections.Ticket t on t.owner.id = p.id where t.owner.address.city = 'Paris'").list().size());
                    org.junit.Assert.assertThrows(IllegalArgumentException.class,()->session.createQuery("select p from scalarprojections.Person p join scalarprojections.Ticket t on t.owner.address.city = p.name"));
                    session.beginTransaction();
                    org.junit.Assert.assertEquals(1,session.createQuery("delete from scalarprojections.Ticket t where t.owner.id = :oid").setParameter("oid",ownerType.getField("id").get(owner)).executeUpdate());
                    session.rollbackTransaction();
                    session.beginTransaction();
                    org.junit.Assert.assertEquals(1,session.createQuery("delete from scalarprojections.Ticket t where t.owner = :o").setParameter("o",owner).executeUpdate());
                    session.rollbackTransaction();
                } finally { session.close();db.close(); }
            }
        }
    }

    @Test
    public void inheritanceRejectsReservedDiscriminatorFieldNames() throws Exception {
        for(boolean onRoot:Arrays.asList(false,true)) {
            Map<String,String> sources=new java.util.LinkedHashMap<String,String>();
            sources.put("reservedtag.Base","package reservedtag; import com.codename1.annotations.*; import com.codename1.annotations.db.*; @Entity @Inheritance public abstract class Base { @Id public long id; "+(onRoot?"public String __cn1_discriminator;":"")+" }");
            sources.put("reservedtag.Child","package reservedtag; import com.codename1.annotations.*; @Entity public class Child extends Base { "+(onRoot?"":"public String __cn1_discriminator;")+" public String after; }");
            rejectsMappingForBothRuntimes(sources,"Reserved persistent field name: __cn1_discriminator");
        }
    }

    @Test
    public void partialCompositeForeignKeysAreRejectedForOptionalAndRequiredSubtypeRelations() throws Exception {
        File classes=tmp.newFolder("partialkeys");Map<String,String> sources=new java.util.LinkedHashMap<String,String>();
        sources.put("partialkeys.Target","package partialkeys; import com.codename1.annotations.*; @Entity(table=\"partial_targets\") public class Target { @Id(autoIncrement=false) public String first; @Id(autoIncrement=false) public String second; }");
        sources.put("partialkeys.OptionalOwner","package partialkeys; import com.codename1.annotations.*; import com.codename1.annotations.db.*; @Entity(table=\"partial_optional\") public class OptionalOwner { @Id public long id; @ManyToOne public Target target; }");
        sources.put("partialkeys.Base","package partialkeys; import com.codename1.annotations.*; import com.codename1.annotations.db.*; @Entity(table=\"partial_hierarchy\") @Inheritance public abstract class Base { @Id public long id; }");
        sources.put("partialkeys.RequiredOwner","package partialkeys; import com.codename1.annotations.*; import com.codename1.annotations.db.*; @Entity public class RequiredOwner extends Base { @ManyToOne(optional=false) public Target target; }");
        sources.put("partialkeys.Sibling","package partialkeys; import com.codename1.annotations.*; @Entity public class Sibling extends Base { public String name; }");
        JavaSourceCompiler.compile(sources,classes,Arrays.asList(testClassesDir()));ProcessorContext client=runProcessor(classes);assertFalse(client.getErrors().toString(),client.hasErrors());ProcessorContext backend=runProcessor(classes,backendClasspath());assertFalse(backend.getErrors().toString(),backend.hasErrors());
        try(java.net.URLClassLoader loader=new java.net.URLClassLoader(new URL[]{classes.toURI().toURL()},getClass().getClassLoader())) {
            Class target=loader.loadClass("partialkeys.Target");
            for(String suffix:Arrays.asList("Cn1Model","Cn1BackendModel")) {
                Map<String,com.codename1.impl.orm.EntityModel<?>> models=new java.util.LinkedHashMap<String,com.codename1.impl.orm.EntityModel<?>>();
                for(String name:Arrays.asList("Target","OptionalOwner","Base","RequiredOwner","Sibling")) { Class type=loader.loadClass("partialkeys."+name);models.put(type.getName(),(com.codename1.impl.orm.EntityModel)loader.loadClass(type.getName()+suffix).newInstance()); }
                com.codename1.backend.Database db=com.codename1.backend.Database.open(":memory:");com.codename1.orm.session.Session session=new com.codename1.impl.orm.SessionImpl(new com.codename1.impl.orm.BackendSqlAccess(null,db,db.dialect()),models);
                try {
                    session.createTables();session.validateSchema();Object valid=target.newInstance();target.getField("first").set(valid,"a");target.getField("second").set(valid,"b");session.beginTransaction();session.persist(valid);session.commitTransaction();session.clear();
                    for(String name:Arrays.asList("OptionalOwner","RequiredOwner")) {
                        Class ownerType=loader.loadClass("partialkeys."+name);Object owner=ownerType.newInstance();ownerType.getField("target").set(owner,valid);session.beginTransaction();session.persist(owner);session.commitTransaction();Object id=ownerType.getField("id").get(owner);
                        for(int missing=0;missing<3;missing++) {
                            Object partial=target.newInstance();if(missing!=0 && missing!=2) target.getField("first").set(partial,"a");if(missing!=1 && missing!=2) target.getField("second").set(partial,"b");
                            for(boolean update:Arrays.asList(false,true)) {
                                session.clear();Object changed=update?session.find(ownerType,id):ownerType.newInstance();ownerType.getField("target").set(changed,partial);session.beginTransaction();
                                try { if(!update) session.persist(changed);session.flush();fail("Partial relationship key must fail before writing"); }
                                catch(com.codename1.orm.session.PersistenceException expected) { assertTrue(expected.getMessage().contains("Incomplete relationship identifier"));session.rollbackTransaction(); }
                            }
                        }
                        session.clear();org.junit.Assert.assertNotNull(session.find(ownerType,id));
                    }
                } finally { session.close();db.close(); }
            }
        }
    }

    @Test
    public void subtypeQueriesRejectSiblingOnlyPathsWhileHydratingTheSharedTable() throws Exception {
        File classes=tmp.newFolder("querysiblings");Map<String,String> sources=new java.util.LinkedHashMap<String,String>();String imports="package querysiblings; import com.codename1.annotations.*; import com.codename1.annotations.db.*; ";
        sources.put("querysiblings.Base",imports+"@Entity(table=\"query_siblings\") @Inheritance public abstract class Base { @Id public long id; public String common; }");
        sources.put("querysiblings.A",imports+"@Entity public class A extends Base { public long aOnly; @ManyToOne public Target aRelation; @ElementCollection public java.util.List<String> tags=new java.util.ArrayList<String>(); }");
        sources.put("querysiblings.B",imports+"@Entity public class B extends Base { public long bOnly; }");
        sources.put("querysiblings.Target",imports+"@Entity public class Target { @Id public long id; }");
        sources.put("querysiblings.Holder",imports+"@Entity public class Holder { @Id public long id; @ManyToOne public B member; }");
        JavaSourceCompiler.compile(sources,classes,Arrays.asList(testClassesDir()));ProcessorContext client=runProcessor(classes);assertFalse(client.getErrors().toString(),client.hasErrors());ProcessorContext backend=runProcessor(classes,backendClasspath());assertFalse(backend.getErrors().toString(),backend.hasErrors());
        try(java.net.URLClassLoader loader=new java.net.URLClassLoader(new URL[]{classes.toURI().toURL()},getClass().getClassLoader())) {
            Class base=loader.loadClass("querysiblings.Base"),a=loader.loadClass("querysiblings.A"),b=loader.loadClass("querysiblings.B"),holder=loader.loadClass("querysiblings.Holder");
            for(String suffix:Arrays.asList("Cn1Model","Cn1BackendModel")) {
                Map<String,com.codename1.impl.orm.EntityModel<?>> models=new java.util.LinkedHashMap<String,com.codename1.impl.orm.EntityModel<?>>();for(String name:Arrays.asList("Base","A","B","Target","Holder")) { Class type=loader.loadClass("querysiblings."+name);models.put(type.getName(),(com.codename1.impl.orm.EntityModel)loader.loadClass(type.getName()+suffix).newInstance()); }
                com.codename1.backend.Database db=com.codename1.backend.Database.open(":memory:");com.codename1.orm.session.Session session=new com.codename1.impl.orm.SessionImpl(new com.codename1.impl.orm.BackendSqlAccess(null,db,db.dialect()),models);
                try {
                    session.createTables();session.beginTransaction();Object first=a.newInstance(),second=b.newInstance();a.getField("aOnly").setLong(first,5);b.getField("bOnly").setLong(second,9);base.getField("common").set(second,"shared");session.persist(first);session.persist(second);session.commitTransaction();Object id=base.getField("id").get(second);session.clear();
                    org.junit.Assert.assertEquals(2,session.query(base).list().size());org.junit.Assert.assertEquals(9,b.getField("bOnly").getLong(session.find(b,id)));
                    org.junit.Assert.assertEquals(1,session.query(b).eq("common","shared").eq("bOnly",9L).list().size());
                    org.junit.Assert.assertThrows(IllegalArgumentException.class,()->session.query(b).eq("aOnly",5L));
                    org.junit.Assert.assertThrows(IllegalArgumentException.class,()->session.query(b).orderBy("aOnly",true));
                    org.junit.Assert.assertThrows(IllegalArgumentException.class,()->session.query(b).join("aRelation"));
                    org.junit.Assert.assertThrows(IllegalArgumentException.class,()->session.query(b).fetch("aRelation"));
                    org.junit.Assert.assertThrows(IllegalArgumentException.class,()->session.query(b).containsElement("tags","x"));
                    org.junit.Assert.assertThrows(IllegalArgumentException.class,()->session.query(holder).eq("member.aOnly",5L));
                    for(String query:Arrays.asList("select b.aOnly from querysiblings.B b","select b from querysiblings.B b join fetch b.aRelation","update querysiblings.B b set b.aOnly=7")) org.junit.Assert.assertThrows(IllegalArgumentException.class,()->session.createQuery(query));
                    session.beginTransaction();org.junit.Assert.assertThrows(IllegalArgumentException.class,()->session.increment(b,id,"aOnly",1));org.junit.Assert.assertEquals(1,session.createQuery("update querysiblings.B b set b.bOnly=10").executeUpdate());session.commitTransaction();session.clear();
                    org.junit.Assert.assertEquals(Long.valueOf(5),session.createQuery("select a.aOnly from querysiblings.A a",Long.class).first());org.junit.Assert.assertEquals(10,b.getField("bOnly").getLong(session.find(b,id)));
                } finally { session.close();db.close(); }
            }
        }
    }

    @Test
    public void primitiveBulkNullsAreRejectedForBothGeneratedModels() throws Exception {
        File classes=tmp.newFolder("primitivebulk");
        Map<String,String> sources=new java.util.LinkedHashMap<String,String>();
        sources.put("primitivebulk.Entry","package primitivebulk; import com.codename1.annotations.*; import com.codename1.annotations.db.*; @Entity(table=\"primitive_bulk\") @Inheritance public class Entry { @Id public long id; public long counter; public int number; public boolean flag; public Double optional; public Long boxed; public String text; @Embedded public Details details; }");
        sources.put("primitivebulk.Details","package primitivebulk; import com.codename1.annotations.db.*; @Embeddable public class Details { public long value; }");
        sources.put("primitivebulk.Child","package primitivebulk; import com.codename1.annotations.*; @Entity public class Child extends Entry { public long childCounter; }");
        JavaSourceCompiler.compile(sources,classes,Arrays.asList(testClassesDir()));
        ProcessorContext client=runProcessor(classes);assertFalse(client.getErrors().toString(),client.hasErrors());ProcessorContext backend=runProcessor(classes,backendClasspath());assertFalse(backend.getErrors().toString(),backend.hasErrors());
        try(java.net.URLClassLoader loader=new java.net.URLClassLoader(new URL[]{classes.toURI().toURL()},getClass().getClassLoader())) {
            Class type=loader.loadClass("primitivebulk.Entry");
            for(String suffix:Arrays.asList("Cn1Model","Cn1BackendModel")) {
                Map<String,com.codename1.impl.orm.EntityModel<?>> models=new java.util.LinkedHashMap<String,com.codename1.impl.orm.EntityModel<?>>();models.put(type.getName(),(com.codename1.impl.orm.EntityModel)loader.loadClass(type.getName()+suffix).newInstance());models.put("primitivebulk.Child",(com.codename1.impl.orm.EntityModel)loader.loadClass("primitivebulk.Child"+suffix).newInstance());
                com.codename1.backend.Database db=com.codename1.backend.Database.open(":memory:");com.codename1.orm.session.Session session=new com.codename1.impl.orm.SessionImpl(new com.codename1.impl.orm.BackendSqlAccess(null,db,db.dialect()),models);
                try {
                    session.createTables();session.beginTransaction();Object entity=type.newInstance();session.persist(entity);session.commitTransaction();
                    for(String field:Arrays.asList("counter","number","flag")) {
                        org.junit.Assert.assertThrows(IllegalArgumentException.class,()->session.createQuery("update primitivebulk.Entry e set e."+field+"=NULL"));
                        session.beginTransaction();org.junit.Assert.assertThrows(IllegalArgumentException.class,()->session.createQuery("update primitivebulk.Entry e set e."+field+"=:value").setParameter("value",null).executeUpdate());session.rollbackTransaction();
                    }
                    for(String expression:Arrays.asList("e.counter/0","e.counter%0","nullif(e.counter,e.counter)","e.boxed+1","length(e.text)","(select max(i.counter) from primitivebulk.Entry i where i.id<0)","coalesce(e.boxed,nullif(e.counter,e.counter))","e.details.value","e.childCounter","(select count(i.id) from primitivebulk.Entry i having count(i.id)<0)")) {
                        org.junit.Assert.assertThrows(expression,IllegalArgumentException.class,()->session.createQuery("update primitivebulk.Entry e set e.counter="+expression));
                    }
                    session.beginTransaction();
                    org.junit.Assert.assertEquals(1,session.createQuery("update primitivebulk.Entry e set e.counter=coalesce(e.counter/0,0)+:delta,e.optional=NULL").setParameter("delta",1L).executeUpdate());
                    org.junit.Assert.assertThrows(IllegalArgumentException.class,()->session.createQuery("update primitivebulk.Entry e set e.counter=e.counter+:delta").setParameter("delta",null).executeUpdate());
                    org.junit.Assert.assertEquals(1,session.createQuery("update primitivebulk.Entry e set e.counter=coalesce(:value,e.counter)").setParameter("value",null).executeUpdate());
                    org.junit.Assert.assertEquals(1,session.createQuery("update primitivebulk.Entry e set e.counter=coalesce((select max(i.counter) from primitivebulk.Entry i where i.id<0),e.counter)").executeUpdate());
                    session.commitTransaction();
                    org.junit.Assert.assertEquals(Long.valueOf(1),session.createQuery("select e.counter from primitivebulk.Entry e",Long.class).first());
                } finally { session.close();db.close(); }
            }
        }
    }

    @Test
    public void entityMapKeysMatchUnconvertedDomainTypes() throws Exception {
        for(String[] types:new String[][]{{"String","int"},{"Integer","long"},{"String","java.util.Date"}}) {
            Map<String,String> sources=new java.util.LinkedHashMap<String,String>();
            sources.put("badmap.Child","package badmap; import com.codename1.annotations.*; @Entity public class Child { @Id public long id; public "+types[1]+" code; }");
            sources.put("badmap.Owner","package badmap; import com.codename1.annotations.*; import com.codename1.annotations.db.*; @Entity public class Owner { @Id public long id; @OneToMany @MapKey(name=\"code\") public java.util.Map<"+types[0]+",Child> values; }");
            rejectsMappingForBothRuntimes(sources,"MapKey generic must match target domain type");
        }
        File classes=tmp.newFolder("goodmap");Map<String,String> sources=new java.util.LinkedHashMap<String,String>();
        sources.put("goodmap.Code","package goodmap; public class Code { }");
        sources.put("goodmap.Converter","package goodmap; public class Converter implements com.codename1.orm.session.AttributeConverter<Code,String> { public String toDatabase(Code value) { return null; } public Code fromDatabase(String value) { return null; } }");
        sources.put("goodmap.Child","package goodmap; import com.codename1.annotations.*; import com.codename1.annotations.db.*; @Entity public class Child { @Id public long id; public int number; @Convert(converter=Converter.class) public Code code; }");
        sources.put("goodmap.Owner","package goodmap; import com.codename1.annotations.*; import com.codename1.annotations.db.*; @Entity public class Owner { @Id public long id; @OneToMany @MapKey(name=\"number\") public java.util.Map<Integer,Child> numbers; @OneToMany @MapKey(name=\"code\") public java.util.Map<Code,Child> codes; }");
        JavaSourceCompiler.compile(sources,classes,Arrays.asList(testClassesDir()));ProcessorContext client=runProcessor(classes);assertFalse(client.getErrors().toString(),client.hasErrors());ProcessorContext backend=runProcessor(classes,backendClasspath());assertFalse(backend.getErrors().toString(),backend.hasErrors());
    }

    @Test
    public void generatedCompositeKeysRespectAggregatePortableWidth() throws Exception {
        File classes=tmp.newFolder("keywidth");Map<String,String> sources=new java.util.LinkedHashMap<String,String>();
        String imports="package keywidth; import com.codename1.annotations.*; import com.codename1.annotations.db.*; ";
        sources.put("keywidth.Wide",imports+"@Entity public class Wide { @Id(autoIncrement=false) public String a,b,c,d; }");
        sources.put("keywidth.Indexed",imports+"@Entity(indexes=@Index(fields={\"a\",\"b\",\"c\",\"d\"})) public class Indexed { @Id public long id; public String a,b,c,d; }");
        sources.put("keywidth.Joined",imports+"@Entity public class Joined { @Id(autoIncrement=false) public String a,b; @ManyToMany public java.util.Set<Joined> targets; }");
        sources.put("keywidth.Mapped",imports+"@Entity public class Mapped { @Id(autoIncrement=false) public String a,b,c; @ElementCollection public java.util.Map<String,String> values; }");
        sources.put("keywidth.Boundary",imports+"@Entity public class Boundary { @Id(autoIncrement=false) public String a,b,c; @Id(autoIncrement=false) public long number; }");
        JavaSourceCompiler.compile(sources,classes,Arrays.asList(testClassesDir()));ProcessorContext client=runProcessor(classes);assertFalse(client.getErrors().toString(),client.hasErrors());ProcessorContext backend=runProcessor(classes,backendClasspath());assertFalse(backend.getErrors().toString(),backend.hasErrors());
        try(java.net.URLClassLoader loader=new java.net.URLClassLoader(new URL[]{classes.toURI().toURL()},getClass().getClassLoader())) {
            for(String suffix:Arrays.asList("Cn1Model","Cn1BackendModel")) for(String name:Arrays.asList("Wide","Indexed","Joined","Mapped","Boundary")) {
                Class type=loader.loadClass("keywidth."+name);Map<String,com.codename1.impl.orm.EntityModel<?>> models=new java.util.LinkedHashMap<String,com.codename1.impl.orm.EntityModel<?>>();models.put(type.getName(),(com.codename1.impl.orm.EntityModel)loader.loadClass(type.getName()+suffix).newInstance());
                com.codename1.backend.Database db=com.codename1.backend.Database.open(":memory:");com.codename1.orm.session.Session session=new com.codename1.impl.orm.SessionImpl(new com.codename1.impl.orm.BackendSqlAccess(null,db,db.dialect()),models);
                try {
                    if(name.equals("Boundary")) { session.createTables();session.validateSchema(); }
                    else { com.codename1.orm.session.PersistenceException error=org.junit.Assert.assertThrows(com.codename1.orm.session.PersistenceException.class,session::createTables);assertTrue(error.getMessage(),error.getMessage().contains("3072"));org.junit.Assert.assertEquals(0,db.query("SELECT name FROM sqlite_master WHERE type='table'",new Object[0]).size()); }
                } finally { session.close();db.close(); }
            }
        }
    }

    @Test
    public void elementMapKeysHaveAPortableLengthLimit() throws Exception {
        File classes=tmp.newFolder("mapkeys");Map<String,String> sources=JavaSourceCompiler.singleSource("mapkeys.Owner","package mapkeys; import com.codename1.annotations.*; import com.codename1.annotations.db.*; @Entity(table=\"mapkey_owner\") public class Owner { @Id public long id; @ElementCollection public java.util.Map<String,String> values=new java.util.LinkedHashMap<String,String>(); }");
        JavaSourceCompiler.compile(sources,classes,Arrays.asList(testClassesDir()));ProcessorContext client=runProcessor(classes);assertFalse(client.getErrors().toString(),client.hasErrors());ProcessorContext backend=runProcessor(classes,backendClasspath());assertFalse(backend.getErrors().toString(),backend.hasErrors());
        try(java.net.URLClassLoader loader=new java.net.URLClassLoader(new URL[]{classes.toURI().toURL()},getClass().getClassLoader())) {
            Class type=loader.loadClass("mapkeys.Owner");
            for(String suffix:Arrays.asList("Cn1Model","Cn1BackendModel")) {
                Map<String,com.codename1.impl.orm.EntityModel<?>> models=new java.util.LinkedHashMap<String,com.codename1.impl.orm.EntityModel<?>>();models.put(type.getName(),(com.codename1.impl.orm.EntityModel)loader.loadClass(type.getName()+suffix).newInstance());
                com.codename1.backend.Database db=com.codename1.backend.Database.open(":memory:");com.codename1.orm.session.Session session=new com.codename1.impl.orm.SessionImpl(new com.codename1.impl.orm.BackendSqlAccess(null,db,db.dialect()),models);
                try {
                    session.createTables();session.validateSchema();String boundary=new String(new char[255]).replace('\0','a');Object owner=type.newInstance();((Map)type.getField("values").get(owner)).put(boundary,"ok");session.beginTransaction();session.persist(owner);session.commitTransaction();Object id=type.getField("id").get(owner);
                    for(boolean update:Arrays.asList(false,true)) {
                        session.clear();Object changed=update?session.find(type,id):type.newInstance();if(update) session.initialize(changed,"values");((Map)type.getField("values").get(changed)).put(boundary+"b","invalid");session.beginTransaction();
                        try { if(!update) session.persist(changed);session.flush();fail("Overlong map key must be rejected"); } catch(com.codename1.orm.session.PersistenceException expected) { assertTrue(expected.getMessage().contains("255"));session.rollbackTransaction(); }
                    }
                    session.clear();Object loaded=session.find(type,id);session.initialize(loaded,"values");org.junit.Assert.assertEquals(java.util.Collections.singletonMap(boundary,"ok"),type.getField("values").get(loaded));
                } finally { session.close();db.close(); }
            }
        }
    }

    @Test
    public void compositeIdentifiersRoundTripThroughRelationsAndJoinTables() throws Exception {
        File classes=tmp.newFolder("composite");
        Map<String,String> sources=new java.util.LinkedHashMap<String,String>();
        sources.put("composite.Key","package composite; import com.codename1.annotations.*; import com.codename1.annotations.db.*; @Embeddable public class Key { public String tenant; public long number; }");
        sources.put("composite.Account","package composite; import com.codename1.annotations.*; import com.codename1.annotations.db.*; @Entity public class Account { @EmbeddedId public Key key; @Version public long version; public long counter; @OneToMany(mappedBy=\"account\",cascade=CascadeType.ALL,orphanRemoval=true) public java.util.List<Item> items=new java.util.ArrayList<Item>(); @ManyToMany(cascade=CascadeType.PERSIST) public java.util.Set<Label> labels=new java.util.LinkedHashSet<Label>(); }");
        sources.put("composite.Item","package composite; import com.codename1.annotations.*; import com.codename1.annotations.db.*; @Entity public class Item { @Id public long id; @ManyToOne(fetch=FetchType.LAZY) public Account account; }");
        sources.put("composite.Label","package composite; import com.codename1.annotations.*; import com.codename1.annotations.db.*; @Entity public class Label { @Id(autoIncrement=false) public String locale; @Id(autoIncrement=false) public long number; public String text; }");
        sources.put("composite.Reader","package composite; public class Reader { public static Account account(Item i) { return i.account; } public static java.util.Set<Label> labels(Account a) { return a.labels; } }");
        JavaSourceCompiler.compile(sources,classes,Arrays.asList(testClassesDir()));
        ProcessorContext ctx=runProcessor(classes,backendClasspath());assertFalse(ctx.getErrors().toString(),ctx.hasErrors());
        java.net.URLClassLoader loader=new java.net.URLClassLoader(new URL[]{classes.toURI().toURL()},getClass().getClassLoader());
        loader.loadClass("cn1app.BackendDaoBootstrap").newInstance();
        Class accountType=loader.loadClass("composite.Account"),keyType=loader.loadClass("composite.Key"),itemType=loader.loadClass("composite.Item"),labelType=loader.loadClass("composite.Label"),reader=loader.loadClass("composite.Reader");
        com.codename1.backend.orm.EntityManager em=com.codename1.backend.orm.EntityManager.open(com.codename1.backend.Database.open(":memory:"));
        com.codename1.orm.session.Session session=em.openSession();
        try {
            Object key=keyType.newInstance();keyType.getField("tenant").set(key,"tenant-a");keyType.getField("number").setLong(key,7);
            Object account=accountType.newInstance();accountType.getField("key").set(account,key);
            Object item=itemType.newInstance();itemType.getField("account").set(item,account);((List)accountType.getField("items").get(account)).add(item);
            Object label=labelType.newInstance();labelType.getField("locale").set(label,"en");labelType.getField("number").setLong(label,3);labelType.getField("text").set(label,"gold");((Set)accountType.getField("labels").get(account)).add(label);
            session.createTables();session.beginTransaction();session.persist(account);session.commitTransaction();
            Object itemId=itemType.getField("id").get(item);session.clear();
            Object loadedItem=session.find(itemType,itemId),loaded=reader.getMethod("account",itemType).invoke(null,loadedItem);
            org.junit.Assert.assertSame(loaded,session.find(accountType,key));
            org.junit.Assert.assertEquals(1,session.count(loaded,"items"));org.junit.Assert.assertEquals(1,session.count(loaded,"labels"));
            Object loadedLabel=((Set)reader.getMethod("labels",accountType).invoke(null,loaded)).iterator().next();
            org.junit.Assert.assertSame(loadedLabel,session.find(labelType,com.codename1.orm.session.Identifier.of("en",3)));
            org.junit.Assert.assertEquals(1,session.query(accountType).join("labels").eq("labels.text","gold").count());
            org.junit.Assert.assertSame(loaded,session.query(accountType).join("items").eq("items.id",itemId).first());
            org.junit.Assert.assertSame(loaded,session.query(accountType).join("items").orderBy("key.tenant",true).orderBy("key.number",false).first());
            org.junit.Assert.assertSame(loaded,session.query(accountType).orderBy("key.tenant",true).join("items").first());
            try { session.query(accountType).join("items").orderBy("items.id",true).list();fail("Ordering a collection join by its target must still fail"); }
            catch(IllegalArgumentException expected) { assertTrue(expected.getMessage().contains("Collection joins require ordering by a root field")); }

            session.beginTransaction();assertTrue(session.increment(accountType,key,"counter",5));session.commitTransaction();
            org.junit.Assert.assertEquals(5,accountType.getField("counter").getLong(loaded));
            session.beginTransaction();session.remove(loaded);session.commitTransaction();
            org.junit.Assert.assertNull(session.find(accountType,key));org.junit.Assert.assertEquals(0,session.query(itemType).count());
            org.junit.Assert.assertEquals(1,session.query(labelType).count());
        } finally { session.close();em.close();loader.close(); }
    }

    @Test
    public void embeddedValuesAndMappedSuperclassRoundTrip() throws Exception {
        File classes=tmp.newFolder("embedded");
        java.util.Map<String,String> sources=new java.util.LinkedHashMap<String,String>();
        sources.put("embedded.Base","package embedded; import com.codename1.annotations.*; import com.codename1.annotations.db.*; @MappedSuperclass public class Base { @Id public long id; }");
        sources.put("embedded.Address","package embedded; import com.codename1.annotations.*; import com.codename1.annotations.db.*; @Embeddable public class Address { public String city; public int postalCode; }");
        sources.put("embedded.Contact","package embedded; import com.codename1.annotations.*; import com.codename1.annotations.db.*; @Entity public class Contact extends Base { @Embedded public Address address; @Version public long version; @DbTransient public int callbacks; @PrePersist public void inserting() { callbacks++; } }");
        JavaSourceCompiler.compile(sources,classes,Arrays.asList(testClassesDir()));
        ProcessorContext ctx=runProcessor(classes,backendClasspath());assertFalse(ctx.getErrors().toString(),ctx.hasErrors());
        java.net.URLClassLoader loader=new java.net.URLClassLoader(new URL[]{classes.toURI().toURL()},getClass().getClassLoader());
        loader.loadClass("cn1app.BackendDaoBootstrap").newInstance();
        Class type=loader.loadClass("embedded.Contact"),addressType=loader.loadClass("embedded.Address");
        com.codename1.backend.orm.EntityManager em=com.codename1.backend.orm.EntityManager.open(com.codename1.backend.Database.open(":memory:"));
        com.codename1.orm.session.Session session=em.openSession();
        try {
            session.createTables();session.beginTransaction();Object entity=type.newInstance();session.persist(entity);session.commitTransaction();
            org.junit.Assert.assertEquals(1,type.getField("callbacks").getInt(entity));
            Object id=type.getField("id").get(entity);session.clear();entity=session.find(type,id);org.junit.Assert.assertNull(type.getField("address").get(entity));
            session.beginTransaction();Object address=addressType.newInstance();addressType.getField("city").set(address,"Paris");addressType.getField("postalCode").setInt(address,75000);type.getField("address").set(entity,address);session.commitTransaction();
            session.clear();Object found=session.query(type).eq("address.city","Paris").first();
            org.junit.Assert.assertEquals(75000,addressType.getField("postalCode").getInt(type.getField("address").get(found)));
            session.beginTransaction();type.getField("address").set(found,null);session.commitTransaction();
            session.clear();org.junit.Assert.assertNull(type.getField("address").get(session.find(type,id)));
        } finally { session.close();em.close();loader.close(); }
    }

    @Test
    public void generatedRelationsLoadLazilyAndPreserveIdentity() throws Exception {
        File classes=tmp.newFolder("managed-relations");
        java.util.Map<String,String> sources=new java.util.LinkedHashMap<String,String>();
        sources.put("managed.Parent","package managed; import com.codename1.annotations.*; import com.codename1.annotations.db.*; @Entity public class Parent { @Id public long id; public String name; @OneToMany(mappedBy=\"parent\", cascade=CascadeType.ALL, orphanRemoval=true) public java.util.List<Child> children=new java.util.ArrayList<Child>(); }");
        sources.put("managed.Base","package managed; import com.codename1.annotations.*; import com.codename1.annotations.db.*; @MappedSuperclass public class Base { @ManyToOne(fetch=FetchType.LAZY) public Parent parent; public Parent readParent() { return parent; } }");
        sources.put("managed.Child","package managed; import com.codename1.annotations.*; import com.codename1.annotations.db.*; @Entity public class Child extends Base { @Id public long id; @Version public long version; public String name; }");
        sources.put("managed.ChildCn1Mapper","package managed; public class ChildCn1Mapper { public static Parent serialize(Child c) { return c.parent; } }");
        sources.put("managed.Reader","package managed; public class Reader { public static Parent parent(Child c) { return c.readParent(); } public static java.util.List<Child> children(Parent p) { return p.children; } }");
        JavaSourceCompiler.compile(sources,classes,Arrays.asList(testClassesDir()));
        ProcessorContext ctx=runProcessor(classes,backendClasspath());
        assertFalse("generated relations: "+ctx.getErrors(),ctx.hasErrors());
        // A second pass must not duplicate state fields or accessor methods.
        ctx=runProcessor(classes,backendClasspath());assertFalse(ctx.hasErrors());
        java.net.URLClassLoader loader=new java.net.URLClassLoader(new URL[]{classes.toURI().toURL()},getClass().getClassLoader());
        loader.loadClass("cn1app.BackendDaoBootstrap").newInstance();
        Class parentType=loader.loadClass("managed.Parent"),childType=loader.loadClass("managed.Child"),reader=loader.loadClass("managed.Reader");
        com.codename1.backend.orm.EntityManager em=com.codename1.backend.orm.EntityManager.open(com.codename1.backend.Database.open(":memory:"));
        com.codename1.orm.session.Session session=em.openSession();
        try {
            session.createTables();session.beginTransaction();
            Object parent=parentType.newInstance(),child=childType.newInstance();
            parentType.getField("name").set(parent,"parent");childType.getField("name").set(child,"child");
            childType.getField("parent").set(child,parent);
            ((java.util.List)parentType.getField("children").get(parent)).add(child);
            session.persist(parent);session.commitTransaction();
            Object parentId=parentType.getField("id").get(parent),childId=childType.getField("id").get(child);
            session.clear();
            Object loadedChild=session.find(childType,childId);
            assertFalse(session.isLoaded(loadedChild,"parent"));
            try { loader.loadClass("managed.ChildCn1Mapper").getMethod("serialize",childType).invoke(null,loadedChild);fail("Serialization must not initialize an association"); }
            catch(java.lang.reflect.InvocationTargetException expected) { assertTrue(expected.getCause() instanceof com.codename1.orm.session.LazyInitializationException); }
            assertFalse(session.isLoaded(loadedChild,"parent"));
            Object loadedParent=reader.getMethod("parent",childType).invoke(null,loadedChild);
            assertTrue(session.isLoaded(loadedChild,"parent"));
            org.junit.Assert.assertSame(loadedParent,session.find(parentType,parentId));
            assertFalse(session.isLoaded(loadedParent,"children"));
            session.beginTransaction();Object pendingChild=childType.newInstance();childType.getField("parent").set(pendingChild,loadedParent);session.persist(pendingChild);
            java.util.List children=(java.util.List)reader.getMethod("children",parentType).invoke(null,loadedParent);
            org.junit.Assert.assertEquals(2,children.size());assertTrue(children.contains(loadedChild));assertTrue(children.contains(pendingChild));assertTrue(childType.getField("id").getLong(pendingChild)>0);
            session.commitTransaction();session.clear();loadedParent=session.find(parentType,parentId);session.beginTransaction();pendingChild=childType.newInstance();childType.getField("parent").set(pendingChild,loadedParent);session.persist(pendingChild);
            session.initialize(loadedParent,"children");children=(java.util.List)reader.getMethod("children",parentType).invoke(null,loadedParent);org.junit.Assert.assertEquals(3,children.size());assertTrue(children.contains(pendingChild));
            children.clear();session.commitTransaction();
            org.junit.Assert.assertEquals(0,session.query(childType).count());
            session.clear();Object detached=session.find(parentType,parentId);session.close();
            try { reader.getMethod("children",parentType).invoke(null,detached);fail("Detached lazy read must fail"); }
            catch(java.lang.reflect.InvocationTargetException expected) {
                assertTrue(expected.getCause() instanceof com.codename1.orm.session.LazyInitializationException);
            }
        } finally { session.close();em.close();loader.close(); }
    }


    private java.net.URLClassLoader cascadeReviewFixture() throws Exception {
        File classes=tmp.newFolder();
        Map<String,String> sources=new java.util.LinkedHashMap<String,String>();
        sources.put("cascades.Parent","package cascades; import com.codename1.annotations.*; import com.codename1.annotations.db.*; @Entity(table=\"cascade_parents\") public class Parent { @Id public long id; @ManyToOne(fetch=FetchType.LAZY,cascade={CascadeType.MERGE,CascadeType.REFRESH}) public Child selected; @OneToMany(cascade={CascadeType.MERGE,CascadeType.REFRESH}) public java.util.List<Child> children=new java.util.ArrayList<Child>(); @ElementCollection public java.util.List<String> tags=new java.util.ArrayList<String>(); @DbTransient public int pre,post; @PreUpdate public void before() { pre++; } @PostUpdate public void after() { post++; } }");
        sources.put("cascades.Child","package cascades; import com.codename1.annotations.*; import com.codename1.annotations.db.*; @Entity(table=\"cascade_children\") public class Child { @Id public long id; public String name; @ManyToOne(fetch=FetchType.LAZY,cascade={CascadeType.MERGE,CascadeType.REFRESH}) public Parent parent; }");
        JavaSourceCompiler.compile(sources,classes,Arrays.asList(testClassesDir()));
        ProcessorContext client=runProcessor(classes);assertFalse(client.getErrors().toString(),client.hasErrors());
        ProcessorContext backend=runProcessor(classes,backendClasspath());assertFalse(backend.getErrors().toString(),backend.hasErrors());
        java.net.URLClassLoader loader=new java.net.URLClassLoader(new URL[]{classes.toURI().toURL()},getClass().getClassLoader());
        loader.loadClass("cn1app.BackendDaoBootstrap").newInstance();
        return loader;
    }

    @Test
    public void managedMergeCascadesLoadedToOneAndToManyAndTerminatesCycles() throws Exception {
        try(java.net.URLClassLoader loader=cascadeReviewFixture()) {
            Class parentType=loader.loadClass("cascades.Parent"),childType=loader.loadClass("cascades.Child");
            com.codename1.backend.orm.EntityManager em=com.codename1.backend.orm.EntityManager.open(com.codename1.backend.Database.open(":memory:"));
            com.codename1.orm.session.Session s=em.openSession();
            try {
                s.createTables();s.beginTransaction();Object parent=parentType.newInstance(),a=childType.newInstance(),b=childType.newInstance();
                childType.getField("name").set(a,"a");childType.getField("name").set(b,"b");s.persist(a);s.persist(b);s.persist(parent);s.commitTransaction();
                Object parentId=parentType.getField("id").get(parent),aId=childType.getField("id").get(a),bId=childType.getField("id").get(b);
                s.detach(a);s.detach(b);childType.getField("name").set(a,"merged a");childType.getField("name").set(b,"merged b");
                childType.getField("parent").set(a,parent);childType.getField("parent").set(b,parent);
                parentType.getField("selected").set(parent,a);((List)parentType.getField("children").get(parent)).add(b);
                s.beginTransaction();org.junit.Assert.assertSame(parent,s.merge(parent));
                Object managedA=parentType.getField("selected").get(parent),managedB=((List)parentType.getField("children").get(parent)).get(0);
                assertTrue(s.contains(managedA));assertTrue(s.contains(managedB));
                org.junit.Assert.assertNotSame(a,managedA);org.junit.Assert.assertNotSame(b,managedB);
                org.junit.Assert.assertSame(parent,childType.getField("parent").get(managedA));
                s.commitTransaction();s.clear();
                org.junit.Assert.assertEquals("merged a",childType.getField("name").get(s.find(childType,aId)));
                org.junit.Assert.assertEquals("merged b",childType.getField("name").get(s.find(childType,bId)));
                parent=s.find(parentType,parentId);assertFalse(s.isLoaded(parent,"selected"));assertFalse(s.isLoaded(parent,"children"));
                s.beginTransaction();org.junit.Assert.assertSame(parent,s.merge(parent));
                assertFalse(s.isLoaded(parent,"selected"));assertFalse(s.isLoaded(parent,"children"));s.commitTransaction();
            } finally { s.close();em.close(); }
        }
    }

    @Test
    public void refreshCascadesThroughUnloadedToOneAndToManyWithoutFlushingTargets() throws Exception {
        try(java.net.URLClassLoader loader=cascadeReviewFixture()) {
            Class parentType=loader.loadClass("cascades.Parent"),childType=loader.loadClass("cascades.Child");
            com.codename1.backend.orm.EntityManager em=com.codename1.backend.orm.EntityManager.open(com.codename1.backend.Database.open(":memory:"));
            com.codename1.orm.session.Session s=em.openSession();
            try {
                s.createTables();s.beginTransaction();Object parent=parentType.newInstance(),a=childType.newInstance(),b=childType.newInstance();
                childType.getField("name").set(a,"a");childType.getField("name").set(b,"b");s.persist(a);s.persist(b);
                parentType.getField("selected").set(parent,a);((List)parentType.getField("children").get(parent)).add(b);s.persist(parent);s.commitTransaction();
                s.beginTransaction();childType.getField("parent").set(a,parent);childType.getField("parent").set(b,parent);s.commitTransaction();
                Object parentId=parentType.getField("id").get(parent),aId=childType.getField("id").get(a),bId=childType.getField("id").get(b);s.clear();
                parent=s.find(parentType,parentId);a=s.find(childType,aId);b=s.find(childType,bId);
                assertFalse(s.isLoaded(parent,"selected"));assertFalse(s.isLoaded(parent,"children"));
                s.beginTransaction();childType.getField("name").set(a,"discard a");childType.getField("name").set(b,"discard b");s.refresh(parent);
                org.junit.Assert.assertEquals("a",childType.getField("name").get(a));org.junit.Assert.assertEquals("b",childType.getField("name").get(b));
                org.junit.Assert.assertSame(a,parentType.getField("selected").get(parent));org.junit.Assert.assertSame(b,((List)parentType.getField("children").get(parent)).get(0));
                assertFalse(s.isLoaded(parent,"tags"));s.commitTransaction();s.clear();
                org.junit.Assert.assertEquals("a",childType.getField("name").get(s.find(childType,aId)));org.junit.Assert.assertEquals("b",childType.getField("name").get(s.find(childType,bId)));
            } finally { s.close();em.close(); }
        }
    }

    @Test
    public void collectionOnlyUpdatesPairLifecycleCallbacksOncePerFlush() throws Exception {
        try(java.net.URLClassLoader loader=cascadeReviewFixture()) {
            Class parentType=loader.loadClass("cascades.Parent"),childType=loader.loadClass("cascades.Child");
            com.codename1.backend.orm.EntityManager em=com.codename1.backend.orm.EntityManager.open(com.codename1.backend.Database.open(":memory:"));
            com.codename1.orm.session.Session s=em.openSession();
            try {
                s.createTables();s.beginTransaction();Object parent=parentType.newInstance(),child=childType.newInstance();s.persist(child);s.persist(parent);s.commitTransaction();
                Object id=parentType.getField("id").get(parent);
                s.beginTransaction();((List)parentType.getField("tags").get(parent)).add("tag");s.flush();
                org.junit.Assert.assertEquals(1,parentType.getField("pre").getInt(parent));org.junit.Assert.assertEquals(1,parentType.getField("post").getInt(parent));
                s.flush();org.junit.Assert.assertEquals(1,parentType.getField("post").getInt(parent));
                ((List)parentType.getField("children").get(parent)).add(child);s.flush();
                org.junit.Assert.assertEquals(2,parentType.getField("pre").getInt(parent));org.junit.Assert.assertEquals(2,parentType.getField("post").getInt(parent));
                parentType.getField("selected").set(parent,child);((List)parentType.getField("tags").get(parent)).add("second");s.flush();
                org.junit.Assert.assertEquals(3,parentType.getField("pre").getInt(parent));org.junit.Assert.assertEquals(3,parentType.getField("post").getInt(parent));
                s.commitTransaction();s.clear();parent=s.find(parentType,id);org.junit.Assert.assertEquals(2,s.count(parent,"tags"));org.junit.Assert.assertEquals(1,s.count(parent,"children"));
            } finally { s.close();em.close(); }
        }
    }

    @Test
    public void omittedAndEmptyIndexNamesGenerateWorkingIndexes() throws Exception {
        File classes=tmp.newFolder();Map<String,String> sources=new java.util.LinkedHashMap<String,String>();
        sources.put("derived.Entry","package derived; import com.codename1.annotations.*; import com.codename1.annotations.db.*; @Entity(table=\"derived_entries\",indexes={@Index(fields=\"code\",unique=true),@Index(name=\"\",fields=\"label\")}) public class Entry { @Id public long id; public String code; public String label; }");
        JavaSourceCompiler.compile(sources,classes,Arrays.asList(testClassesDir()));
        ProcessorContext client=runProcessor(classes);assertFalse(client.getErrors().toString(),client.hasErrors());
        ProcessorContext backend=runProcessor(classes,backendClasspath());assertFalse(backend.getErrors().toString(),backend.hasErrors());
        try(java.net.URLClassLoader loader=new java.net.URLClassLoader(new URL[]{classes.toURI().toURL()},getClass().getClassLoader())) {
            loader.loadClass("cn1app.BackendDaoBootstrap").newInstance();Class type=loader.loadClass("derived.Entry");
            com.codename1.backend.Database db=com.codename1.backend.Database.open(":memory:");
            com.codename1.backend.orm.EntityManager em=com.codename1.backend.orm.EntityManager.open(db);com.codename1.orm.session.Session s=em.openSession();
            try {
                s.createTables();List<Map<String,Object>> indexes=db.query("PRAGMA index_list(derived_entries)",new Object[0]);org.junit.Assert.assertEquals(2,indexes.size());
                s.beginTransaction();Object a=type.newInstance();type.getField("code").set(a,"same");s.persist(a);s.commitTransaction();
                s.beginTransaction();Object b=type.newInstance();type.getField("code").set(b,"same");
                try { s.persist(b);s.commitTransaction();fail("Derived unique index must reject duplicate values"); } catch(com.codename1.orm.session.PersistenceException expected) { s.rollbackTransaction(); }
            } finally { s.close();em.close(); }
        }
    }


    private void rejectsMappingForBothRuntimes(Map<String,String> sources,String message) throws Exception {
        for(boolean backend:new boolean[]{false,true}) {
            File classes=tmp.newFolder();JavaSourceCompiler.compile(sources,classes,Arrays.asList(testClassesDir()));
            ProcessorContext ctx=backend?runProcessor(classes,backendClasspath()):runProcessor(classes);
            assertTrue(ctx.getErrors().toString(),ctx.hasErrors());
            assertTrue(ctx.getErrors().toString(),ctx.getErrors().toString().contains(message));
        }
    }

    @Test
    public void generatorTableNameIsReservedForJoinAndElementTables() throws Exception {
        for(String collection:Arrays.asList("@ElementCollection public java.util.List<String> values=new java.util.ArrayList<String>();", "@ManyToMany public java.util.List<Target> values=new java.util.ArrayList<Target>();")) {
            Map<String,String> sources=new java.util.LinkedHashMap<String,String>();
            sources.put("reserved.Owner","package reserved; import com.codename1.annotations.*; import com.codename1.annotations.db.*; @Entity public class Owner { @Id @GeneratedValue(strategy=GenerationType.TABLE) public long id; @JoinTable(name=\"CN1_ORM_SEQUENCES\") "+collection+" }");
            sources.put("reserved.Target","package reserved; import com.codename1.annotations.*; @Entity public class Target { @Id public long id; }");
            rejectsMappingForBothRuntimes(sources,"cn1_orm_sequences is reserved");
        }
    }

    @Test
    public void siblingRelationshipDeclarationsCannotHideEachOther() throws Exception {
        Map<String,String> sources=new java.util.LinkedHashMap<String,String>();
        sources.put("siblings.Root","package siblings; import com.codename1.annotations.*; import com.codename1.annotations.db.*; @Entity @Inheritance public abstract class Root { @Id public long id; }");
        sources.put("siblings.Target","package siblings; import com.codename1.annotations.*; @Entity public class Target { @Id public long id; }");
        for(String child:Arrays.asList("First","Second")) sources.put("siblings."+child,"package siblings; import com.codename1.annotations.*; import com.codename1.annotations.db.*; @Entity public class "+child+" extends Root { @ManyToMany public java.util.List<Target> links=new java.util.ArrayList<Target>(); }");
        rejectsMappingForBothRuntimes(sources,"Conflicting inherited relationship");
    }

    @Test
    public void hierarchyIdentifiersAndVersionsMustBeInheritedFromRoot() throws Exception {
        for(String field:Arrays.asList("@Id(autoIncrement=false) public long extraId;","@Version public long version;")) {
            Map<String,String> sources=new java.util.LinkedHashMap<String,String>();
            sources.put("rootkeys.Root","package rootkeys; import com.codename1.annotations.*; import com.codename1.annotations.db.*; @Entity @Inheritance public abstract class Root { @Id(autoIncrement=false) public long id; }");
            sources.put("rootkeys.First","package rootkeys; import com.codename1.annotations.*; import com.codename1.annotations.db.*; @Entity public class First extends Root { "+field+" }");
            sources.put("rootkeys.Second","package rootkeys; import com.codename1.annotations.*; @Entity public class Second extends Root { }");
            rejectsMappingForBothRuntimes(sources,"must be declared on or inherited by the hierarchy root");
        }
    }

    @Test
    public void hierarchyRootMayInheritKeysAndRelationshipsFromMappedSuperclass() throws Exception {
        Map<String,String> sources=new java.util.LinkedHashMap<String,String>();
        sources.put("rootbase.Base","package rootbase; import com.codename1.annotations.*; import com.codename1.annotations.db.*; @MappedSuperclass public class Base { @Id public long id; @Version public long version; @ManyToMany public java.util.List<Target> links=new java.util.ArrayList<Target>(); }");
        sources.put("rootbase.Root","package rootbase; import com.codename1.annotations.*; import com.codename1.annotations.db.*; @Entity @Inheritance public abstract class Root extends Base { }");
        sources.put("rootbase.Target","package rootbase; import com.codename1.annotations.*; @Entity public class Target { @Id public long id; }");
        for(String child:Arrays.asList("First","Second")) sources.put("rootbase."+child,"package rootbase; import com.codename1.annotations.*; @Entity public class "+child+" extends Root { }");
        for(boolean backend:new boolean[]{false,true}) {
            File classes=tmp.newFolder();JavaSourceCompiler.compile(sources,classes,Arrays.asList(testClassesDir()));
            ProcessorContext ctx=backend?runProcessor(classes,backendClasspath()):runProcessor(classes);assertFalse(ctx.getErrors().toString(),ctx.hasErrors());
        }
    }

    @Test
    public void explicitIndexesCannotShareEntityCollectionOrGeneratorTableNames() throws Exception {
        for(String index:Arrays.asList("OWNERS","targets","owner_links","cn1_orm_sequences")) {
            Map<String,String> sources=new java.util.LinkedHashMap<String,String>();
            sources.put("collision.Owner","package collision; import com.codename1.annotations.*; import com.codename1.annotations.db.*; @Entity(table=\"owners\",indexes=@Index(name=\""+index+"\",fields=\"value\")) public class Owner { @Id @GeneratedValue(strategy=GenerationType.TABLE) public long id; public String value; @ManyToMany @JoinTable(name=\"owner_links\") public java.util.List<Target> links=new java.util.ArrayList<Target>(); }");
            sources.put("collision.Target","package collision; import com.codename1.annotations.*; @Entity(table=\"targets\") public class Target { @Id public long id; }");
            rejectsMappingForBothRuntimes(sources,"Index name conflicts with table");
        }
    }


    @Test
    public void explicitIndexNamesCannotDifferOnlyByCase() throws Exception {
        Map<String,String> sources=new java.util.LinkedHashMap<String,String>();
        sources.put("caseindexes.Entry","package caseindexes; import com.codename1.annotations.*; import com.codename1.annotations.db.*; @Entity(indexes={@Index(name=\"by_code\",fields=\"code\"),@Index(name=\"BY_CODE\",fields=\"label\")}) public class Entry { @Id public long id; public String code,label; }");
        rejectsMappingForBothRuntimes(sources,"Invalid or duplicate index name");
    }

    @Test
    public void relationshipFreeVersionedEntitiesHaveExclusiveSessionOwnership() throws Exception {
        File classes=tmp.newFolder();Map<String,String> sources=new java.util.LinkedHashMap<String,String>();
        sources.put("ownership.Versioned","package ownership; import com.codename1.annotations.*; import com.codename1.annotations.db.*; @Entity(table=\"ownership_versioned\") public class Versioned { @Id public long id; @Version public long version; }");
        sources.put("ownership.Assigned","package ownership; import com.codename1.annotations.*; import com.codename1.annotations.db.*; @Entity(table=\"ownership_assigned\") public class Assigned { @Id(autoIncrement=false) public String id; @Version public long version; }");
        JavaSourceCompiler.compile(sources,classes,Arrays.asList(testClassesDir()));
        ProcessorContext client=runProcessor(classes);assertFalse(client.getErrors().toString(),client.hasErrors());
        ProcessorContext backend=runProcessor(classes,backendClasspath());assertFalse(backend.getErrors().toString(),backend.hasErrors());
        // A repeated enhancement must preserve exactly one state getter/setter.
        backend=runProcessor(classes,backendClasspath());assertFalse(backend.getErrors().toString(),backend.hasErrors());
        try(java.net.URLClassLoader loader=new java.net.URLClassLoader(new URL[]{classes.toURI().toURL()},getClass().getClassLoader())) {
            loader.loadClass("cn1app.BackendDaoBootstrap").newInstance();Class versioned=loader.loadClass("ownership.Versioned"),assigned=loader.loadClass("ownership.Assigned");
            com.codename1.backend.orm.EntityManager first=com.codename1.backend.orm.EntityManager.open(com.codename1.backend.Database.open(":memory:")),second=com.codename1.backend.orm.EntityManager.open(com.codename1.backend.Database.open(":memory:"));
            com.codename1.orm.session.Session a=first.openSession(),b=second.openSession();
            try {
                a.createTables();b.createTables();Object entity=versioned.newInstance();a.beginTransaction();a.persist(entity);b.beginTransaction();
                try { b.persist(entity);fail("A pending version-only entity must belong to its original session"); }
                catch(com.codename1.orm.session.PersistenceException expected) { assertTrue(expected.getMessage().contains("already belongs to another session")); }
                assertTrue(a.contains(entity));assertFalse(b.contains(entity));b.rollbackTransaction();a.commitTransaction();
                org.junit.Assert.assertEquals(1,a.query(versioned).count());org.junit.Assert.assertEquals(0,b.query(versioned).count());
                for(int boundary=0;boundary<3;boundary++) {
                    Object keyed=assigned.newInstance();assigned.getField("id").set(keyed,"key"+boundary);a.beginTransaction();a.persist(keyed);b.beginTransaction();
                    try { b.persist(keyed);fail("Assigned ID must not bypass ownership"); }
                    catch(com.codename1.orm.session.PersistenceException expected) { assertTrue(expected.getMessage().contains("already belongs to another session")); }
                    b.rollbackTransaction();
                    if(boundary==0) { a.detach(keyed);a.commitTransaction(); }
                    else if(boundary==1) { a.clear();a.commitTransaction(); }
                    else a.close();
                    b.beginTransaction();b.persist(keyed);b.commitTransaction();assertTrue(b.contains(keyed));
                }
            } finally { a.close();b.close();first.close();second.close(); }
        }
    }


    @Test
    public void initialCollectionsDoNotTriggerUpdateCallbacksOrVersionIncrements() throws Exception {
        File classes=tmp.newFolder();Map<String,String> sources=new java.util.LinkedHashMap<String,String>();
        sources.put("insertstate.Owner","package insertstate; import com.codename1.annotations.*; import com.codename1.annotations.db.*; @Entity(table=\"insertstate_owners\") public class Owner { @Id public long id; @Version public long version; @ElementCollection public java.util.List<String> tags=new java.util.ArrayList<String>(); @ManyToMany(cascade=CascadeType.PERSIST) public java.util.List<Child> children=new java.util.ArrayList<Child>(); @DbTransient public int prePersist,postPersist,preUpdate,postUpdate; @PrePersist public void beforeInsert() { prePersist++; } @PostPersist public void afterInsert() { postPersist++; } @PreUpdate public void beforeUpdate() { preUpdate++; } @PostUpdate public void afterUpdate() { postUpdate++; } }");
        sources.put("insertstate.Child","package insertstate; import com.codename1.annotations.*; @Entity(table=\"insertstate_children\") public class Child { @Id public long id; }");
        JavaSourceCompiler.compile(sources,classes,Arrays.asList(testClassesDir()));ProcessorContext ctx=runProcessor(classes,backendClasspath());assertFalse(ctx.getErrors().toString(),ctx.hasErrors());
        try(java.net.URLClassLoader loader=new java.net.URLClassLoader(new URL[]{classes.toURI().toURL()},getClass().getClassLoader())) {
            loader.loadClass("cn1app.BackendDaoBootstrap").newInstance();Class type=loader.loadClass("insertstate.Owner"),child=loader.loadClass("insertstate.Child");
            com.codename1.backend.orm.EntityManager em=com.codename1.backend.orm.EntityManager.open(com.codename1.backend.Database.open(":memory:"));com.codename1.orm.session.Session session=em.openSession();
            try {
                session.createTables();session.beginTransaction();Object owner=type.newInstance();((List)type.getField("tags").get(owner)).add("initial");((List)type.getField("children").get(owner)).add(child.newInstance());session.persist(owner);session.flush();
                org.junit.Assert.assertEquals(0,type.getField("version").getLong(owner));org.junit.Assert.assertEquals(1,type.getField("prePersist").getInt(owner));org.junit.Assert.assertEquals(1,type.getField("postPersist").getInt(owner));
                org.junit.Assert.assertEquals(0,type.getField("preUpdate").getInt(owner));org.junit.Assert.assertEquals(0,type.getField("postUpdate").getInt(owner));
                session.flush();org.junit.Assert.assertEquals(0,type.getField("version").getLong(owner));
                ((List)type.getField("tags").get(owner)).add("updated");session.flush();org.junit.Assert.assertEquals(1,type.getField("version").getLong(owner));org.junit.Assert.assertEquals(1,type.getField("preUpdate").getInt(owner));org.junit.Assert.assertEquals(1,type.getField("postUpdate").getInt(owner));
                session.commitTransaction();Object id=type.getField("id").get(owner);session.clear();owner=session.find(type,id);org.junit.Assert.assertEquals(2,session.count(owner,"tags"));org.junit.Assert.assertEquals(1,session.count(owner,"children"));
            } finally { session.close();em.close(); }
        }
    }

    @Test
    public void cyclicAssignedAndGeneratedKeysCompleteWithoutUpdateEvents() throws Exception {
        for(boolean assigned:new boolean[]{true,false}) {
            File classes=tmp.newFolder();Map<String,String> sources=new java.util.LinkedHashMap<String,String>();
            sources.put("insertcycle.Node","package insertcycle; import com.codename1.annotations.*; import com.codename1.annotations.db.*; @Entity(table=\"insertcycle_nodes\") public class Node { "+(assigned?"@Id(autoIncrement=false) public String id;":"@Id public long id;")+" @Version public long version; @ManyToOne(optional="+(!assigned)+",cascade=CascadeType.PERSIST) public Node next; @DbTransient public int inserts,updates; @PostPersist public void inserted() { inserts++; } @PostUpdate public void updated() { updates++; } }");
            JavaSourceCompiler.compile(sources,classes,Arrays.asList(testClassesDir()));ProcessorContext ctx=runProcessor(classes,backendClasspath());assertFalse(ctx.getErrors().toString(),ctx.hasErrors());
            try(java.net.URLClassLoader loader=new java.net.URLClassLoader(new URL[]{classes.toURI().toURL()},getClass().getClassLoader())) {
                loader.loadClass("cn1app.BackendDaoBootstrap").newInstance();Class type=loader.loadClass("insertcycle.Node");
                com.codename1.backend.orm.EntityManager em=com.codename1.backend.orm.EntityManager.open(com.codename1.backend.Database.open(":memory:"));com.codename1.orm.session.Session session=em.openSession();
                try {
                    session.createTables();session.beginTransaction();Object a=type.newInstance(),b=type.newInstance();if(assigned) { type.getField("id").set(a,"a");type.getField("id").set(b,"b"); }type.getField("next").set(a,b);type.getField("next").set(b,a);session.persist(a);session.flush();
                    for(Object entity:Arrays.asList(a,b)) { org.junit.Assert.assertEquals(0,type.getField("version").getLong(entity));org.junit.Assert.assertEquals(1,type.getField("inserts").getInt(entity));org.junit.Assert.assertEquals(0,type.getField("updates").getInt(entity)); }
                    session.commitTransaction();Object id=type.getField("id").get(a);session.clear();a=session.find(type,id);session.initialize(a,"next");b=type.getField("next").get(a);org.junit.Assert.assertNotNull(b);session.initialize(b,"next");org.junit.Assert.assertSame(a,type.getField("next").get(b));
                    session.beginTransaction();session.remove(a);session.remove(b);session.commitTransaction();org.junit.Assert.assertEquals(0,session.query(type).count());
                } finally { session.close();em.close(); }
            }
        }
    }

    @Test
    public void mysqlRejectsRequiredCyclesBeforeAnyDatabaseOperation() throws Exception {
        for(String key:Arrays.asList("@Id(autoIncrement=false) public String id;","@Id @GeneratedValue(strategy=GenerationType.UUID) public String id;","@Id @GeneratedValue(strategy=GenerationType.SEQUENCE) public long id;","@Id @GeneratedValue(strategy=GenerationType.TABLE) public long id;")) {
            File classes=tmp.newFolder();JavaSourceCompiler.compile(JavaSourceCompiler.singleSource("mysqlcycle.Node","package mysqlcycle; import com.codename1.annotations.*; import com.codename1.annotations.db.*; @Entity public class Node { "+key+" @ManyToOne(optional=false) public Node next; }"),classes,Arrays.asList(testClassesDir()));
            ProcessorContext ctx=runProcessor(classes,backendClasspath());assertFalse(ctx.getErrors().toString(),ctx.hasErrors());
            try(java.net.URLClassLoader loader=new java.net.URLClassLoader(new URL[]{classes.toURI().toURL()},getClass().getClassLoader())) {
                com.codename1.impl.orm.EntityModel model=(com.codename1.impl.orm.EntityModel)loader.loadClass("mysqlcycle.NodeCn1BackendModel").newInstance();
                Map<String,com.codename1.impl.orm.EntityModel<?>> models=new java.util.LinkedHashMap<String,com.codename1.impl.orm.EntityModel<?>>();models.put(model.type().getName(),model);
                for(String dialect:Arrays.asList("mysql","sqlite","postgresql")) {
                    com.codename1.impl.orm.SqlAccess access=(com.codename1.impl.orm.SqlAccess)java.lang.reflect.Proxy.newProxyInstance(getClass().getClassLoader(),new Class[]{com.codename1.impl.orm.SqlAccess.class},(proxy,method,args)-> {
                        if(method.getName().equals("dialect")) return dialect;
                        if(method.getName().equals("close")) return null;
                        throw new AssertionError("No database operation is allowed: "+method.getName());
                    });
                    try { new com.codename1.impl.orm.SessionImpl(access,models).close();if(dialect.equals("mysql")) fail("Immediate foreign keys cannot insert a required cycle"); }
                    catch(com.codename1.orm.session.PersistenceException expected) { assertTrue(dialect.equals("mysql"));assertTrue(expected.getMessage().contains("required relationship cycles")); }
                }
            }
        }
    }

    @Test
    public void fetchJoinsApplyInnerAndLeftSemanticsBeforePagination() throws Exception {
        try(java.net.URLClassLoader loader=cascadeReviewFixture()) {
            Class parentType=loader.loadClass("cascades.Parent"),childType=loader.loadClass("cascades.Child");
            com.codename1.backend.orm.EntityManager em=com.codename1.backend.orm.EntityManager.open(com.codename1.backend.Database.open(":memory:"));com.codename1.orm.session.Session session=em.openSession();
            try {
                session.createTables();session.beginTransaction();Object empty=parentType.newInstance(),populated=parentType.newInstance(),child=childType.newInstance(),second=childType.newInstance();session.persist(empty);session.flush();session.persist(child);session.persist(second);parentType.getField("selected").set(populated,child);((List)parentType.getField("children").get(populated)).addAll(Arrays.asList(child,second));((List)parentType.getField("tags").get(populated)).add("tag");session.persist(populated);session.commitTransaction();
                Object id=parentType.getField("id").get(populated);session.clear();
                for(String field:Arrays.asList("children","selected","tags")) {
                    List inner=session.createQuery("select distinct p from cascades.Parent p join fetch p."+field+" order by p.id",parentType).limit(1).list();org.junit.Assert.assertEquals(1,inner.size());org.junit.Assert.assertEquals(id,parentType.getField("id").get(inner.get(0)));assertTrue(session.isLoaded(inner.get(0),field));
                    List left=session.createQuery("select distinct p from cascades.Parent p left join fetch p."+field+" order by p.id",parentType).list();org.junit.Assert.assertEquals(2,left.size());org.junit.Assert.assertEquals(id,parentType.getField("id").get(left.get(1)));assertTrue(session.isLoaded(left.get(0),field));session.clear();
                }
            } finally { session.close();em.close(); }
        }
    }

    @Test
    public void hiddenMappedSuperclassFieldsAreRejectedForBothRuntimes() throws Exception {
        for(String child:Arrays.asList("@Column(name=\"child_code\") public String code;","@DbTransient public String code;","public static String code;")) {
            Map<String,String> sources=new java.util.LinkedHashMap<String,String>();
            sources.put("hidden.Base","package hidden; import com.codename1.annotations.*; import com.codename1.annotations.db.*; @MappedSuperclass public class Base { @Column(name=\"base_code\") public String code; }");
            sources.put("hidden.Child","package hidden; import com.codename1.annotations.*; import com.codename1.annotations.db.*; @Entity public class Child extends Base { @Id public long id; "+child+" }");
            rejectsMappingForBothRuntimes(sources,"Hidden inherited persistent field");
        }
    }

    @Test
    public void subtypeRequirementsSurviveNullableSingleTableColumns() throws Exception {
        File classes=tmp.newFolder();Map<String,String> sources=new java.util.LinkedHashMap<String,String>();
        sources.put("requiredsub.Base","package requiredsub; import com.codename1.annotations.*; import com.codename1.annotations.db.*; @Entity @Inheritance public abstract class Base { @Id public long id; }");
        sources.put("requiredsub.Child","package requiredsub; import com.codename1.annotations.*; import com.codename1.annotations.db.*; @Entity public class Child extends Base { @Column(nullable=false) public String code; @ManyToOne(optional=false,fetch=FetchType.LAZY,cascade=CascadeType.PERSIST) public Target target; }");
        sources.put("requiredsub.Sibling","package requiredsub; import com.codename1.annotations.*; @Entity public class Sibling extends Base { }");
        sources.put("requiredsub.Target","package requiredsub; import com.codename1.annotations.*; @Entity public class Target { @Id public Long id; }");
        JavaSourceCompiler.compile(sources,classes,Arrays.asList(testClassesDir()));ProcessorContext client=runProcessor(classes);assertFalse(client.getErrors().toString(),client.hasErrors());ProcessorContext backend=runProcessor(classes,backendClasspath());assertFalse(backend.getErrors().toString(),backend.hasErrors());
        try(java.net.URLClassLoader loader=new java.net.URLClassLoader(new URL[]{classes.toURI().toURL()},getClass().getClassLoader())) {
            loader.loadClass("cn1app.BackendDaoBootstrap").newInstance();Class childType=loader.loadClass("requiredsub.Child"),targetType=loader.loadClass("requiredsub.Target"),siblingType=loader.loadClass("requiredsub.Sibling");
            com.codename1.backend.orm.EntityManager em=com.codename1.backend.orm.EntityManager.open(com.codename1.backend.Database.open(":memory:"));com.codename1.orm.session.Session session=em.openSession();
            try {
                session.createTables();session.beginTransaction();session.persist(siblingType.newInstance());session.commitTransaction();
                for(String missing:Arrays.asList("code","target")) {
                    session.beginTransaction();Object child=childType.newInstance();if(!missing.equals("code")) childType.getField("code").set(child,"valid");if(!missing.equals("target")) childType.getField("target").set(child,targetType.newInstance());session.persist(child);
                    try { session.flush();fail("Missing required subtype field must fail on insert"); } catch(com.codename1.orm.session.PersistenceException expected) { assertTrue(expected.getMessage(),expected.getMessage().contains("Required"));session.rollbackTransaction(); }
                }
                session.beginTransaction();Object child=childType.newInstance();childType.getField("code").set(child,"valid");childType.getField("target").set(child,targetType.newInstance());session.persist(child);session.commitTransaction();Object id=childType.getField("id").get(child);session.clear();
                for(String missing:Arrays.asList("code","target")) {
                    child=session.find(childType,id);session.beginTransaction();childType.getField(missing).set(child,null);
                    // Reflection bypasses enhancement; initialize before assigning a relationship.
                    if(missing.equals("target")) { session.initialize(child,"target");childType.getField("target").set(child,null); }
                    try { session.flush();fail("Missing required subtype field must fail on update"); } catch(com.codename1.orm.session.PersistenceException expected) { assertTrue(expected.getMessage(),expected.getMessage().contains("Required"));session.rollbackTransaction(); }
                }
                child=session.find(childType,id);session.beginTransaction();childType.getField("code").set(child,"changed");session.commitTransaction();assertFalse(session.isLoaded(child,"target"));
                try { session.createQuery("update requiredsub.Child c set c.code = NULL");fail("Bulk NULL must reject a required subtype column"); } catch(IllegalArgumentException expected) { assertTrue(expected.getMessage().contains("required subtype")); }
                try { session.createQuery("update requiredsub.Base c set c.code = coalesce(NULL, NULL)");fail("Unknown-nullability bulk expressions must be rejected"); } catch(IllegalArgumentException expected) { assertTrue(expected.getMessage().contains("required subtype")); }
                session.beginTransaction();try { session.createQuery("update requiredsub.Child c set c.code = :value").setParameter("value",null).executeUpdate();fail("Null bulk parameters must be rejected"); } catch(IllegalArgumentException expected) { assertTrue(expected.getMessage().contains("required subtype")); }session.rollbackTransaction();
                session.beginTransaction();org.junit.Assert.assertEquals(1,session.createQuery("update requiredsub.Child c set c.code = :value").setParameter("value","bulk").executeUpdate());session.commitTransaction();session.clear();org.junit.Assert.assertEquals("bulk",childType.getField("code").get(session.find(childType,id)));
            } finally { session.close();em.close(); }
        }
    }

    @Test
    public void compositeBinaryIdentifiersAreRejectedForBothRuntimes() throws Exception {
        Map<String,String> sources=new java.util.LinkedHashMap<String,String>();
        sources.put("binarykey.Entry","package binarykey; import com.codename1.annotations.*; @Entity public class Entry { @Id(autoIncrement=false) public byte[] binary; @Id(autoIncrement=false) public long part; }");
        rejectsMappingForBothRuntimes(sources,"Composite identifiers cannot contain binary components");
    }

    @Test
    public void sortKeyNamesOneColumnOfATwoColumnIdentifier() throws Exception {
        File classes=tmp.newFolder();Map<String,String> sources=new java.util.LinkedHashMap<String,String>();
        sources.put("sortkey.Message","package sortkey; import com.codename1.annotations.*; import com.codename1.annotations.db.*; import com.codename1.backend.annotations.Searchable; import com.codename1.backend.annotations.SearchField; import com.codename1.backend.annotations.SortKey; @Entity public class Message { @Id(autoIncrement=false) public String channel; @Id(autoIncrement=false) @SortKey public long sentAt; public String text; }");
        sources.put("sortkey.Plain","package sortkey; import com.codename1.annotations.*; @Entity public class Plain { @Id public long id; }");
        JavaSourceCompiler.compile(sources,classes,Arrays.asList(testClassesDir()));
        ProcessorContext client=runProcessor(classes);assertFalse(client.getErrors().toString(),client.hasErrors());
        ProcessorContext backend=runProcessor(classes,backendClasspath());assertFalse(backend.getErrors().toString(),backend.hasErrors());
        try(java.net.URLClassLoader loader=new java.net.URLClassLoader(new URL[]{classes.toURI().toURL()},getClass().getClassLoader())) {
            for(String suffix:Arrays.asList("Cn1Model","Cn1BackendModel")) {
                com.codename1.impl.orm.EntityModel message=(com.codename1.impl.orm.EntityModel)loader.loadClass("sortkey.Message"+suffix).newInstance();
                org.junit.Assert.assertEquals("sentAt",message.attributes()[message.sortKeyIndex()].field);
                com.codename1.impl.orm.EntityModel plain=(com.codename1.impl.orm.EntityModel)loader.loadClass("sortkey.Plain"+suffix).newInstance();
                org.junit.Assert.assertEquals(-1,plain.sortKeyIndex());
            }
        }
    }

    @Test
    public void sortKeyIsRejectedOffATwoColumnIdentifier() throws Exception {
        Map<String,String> sources=new java.util.LinkedHashMap<String,String>();
        sources.put("badsort.Single","package badsort; import com.codename1.annotations.*; import com.codename1.annotations.db.*; import com.codename1.backend.annotations.Searchable; import com.codename1.backend.annotations.SearchField; import com.codename1.backend.annotations.SortKey; @Entity public class Single { @Id(autoIncrement=false) @SortKey public long id; }");
        rejectsMappingForBothRuntimes(sources,"@SortKey requires an identifier of exactly two columns");
        sources.clear();
        sources.put("badsort.NotId","package badsort; import com.codename1.annotations.*; import com.codename1.annotations.db.*; import com.codename1.backend.annotations.Searchable; import com.codename1.backend.annotations.SearchField; import com.codename1.backend.annotations.SortKey; @Entity public class NotId { @Id(autoIncrement=false) public String a; @Id(autoIncrement=false) public long b; @SortKey public long c; }");
        rejectsMappingForBothRuntimes(sources,"@SortKey marks an identifier column");
    }

    @Test
    public void searchableNamesItsIndexAndFields() throws Exception {
        File classes=tmp.newFolder();Map<String,String> sources=new java.util.LinkedHashMap<String,String>();
        sources.put("search.Product","package search; import com.codename1.annotations.*; import com.codename1.annotations.db.*; import com.codename1.backend.annotations.Searchable; import com.codename1.backend.annotations.SearchField; import com.codename1.backend.annotations.SortKey; @Entity @Searchable(index=\"products\") public class Product { @Id public long id; @SearchField public String name; public String secret; }");
        sources.put("search.Note","package search; import com.codename1.annotations.*; import com.codename1.annotations.db.*; import com.codename1.backend.annotations.Searchable; import com.codename1.backend.annotations.SearchField; import com.codename1.backend.annotations.SortKey; @Entity(table=\"Field_Notes\") @Searchable public class Note { @Id public long id; public String body; }");
        sources.put("search.Plain","package search; import com.codename1.annotations.*; @Entity public class Plain { @Id public long id; }");
        JavaSourceCompiler.compile(sources,classes,Arrays.asList(testClassesDir()));
        ProcessorContext client=runProcessor(classes);assertFalse(client.getErrors().toString(),client.hasErrors());
        ProcessorContext backend=runProcessor(classes,backendClasspath());assertFalse(backend.getErrors().toString(),backend.hasErrors());
        try(java.net.URLClassLoader loader=new java.net.URLClassLoader(new URL[]{classes.toURI().toURL()},getClass().getClassLoader())) {
            for(String suffix:Arrays.asList("Cn1Model","Cn1BackendModel")) {
                com.codename1.impl.orm.EntityModel product=(com.codename1.impl.orm.EntityModel)loader.loadClass("search.Product"+suffix).newInstance();
                org.junit.Assert.assertEquals("products",product.searchIndex());
                for(int i=0;i<product.attributes().length;i++) {
                    String field=product.attributes()[i].field;
                    org.junit.Assert.assertEquals(field,!"secret".equals(field),product.searchField(i));
                }
                com.codename1.impl.orm.EntityModel note=(com.codename1.impl.orm.EntityModel)loader.loadClass("search.Note"+suffix).newInstance();
                org.junit.Assert.assertEquals("field_notes",note.searchIndex());
                org.junit.Assert.assertTrue(note.searchField(1));
                org.junit.Assert.assertNull(((com.codename1.impl.orm.EntityModel)loader.loadClass("search.Plain"+suffix).newInstance()).searchIndex());
            }
        }
    }

    @Test
    public void searchableRejectsABadIndexAndAStraySearchField() throws Exception {
        Map<String,String> sources=new java.util.LinkedHashMap<String,String>();
        sources.put("badsearch.Upper","package badsearch; import com.codename1.annotations.*; import com.codename1.annotations.db.*; import com.codename1.backend.annotations.Searchable; import com.codename1.backend.annotations.SearchField; import com.codename1.backend.annotations.SortKey; @Entity @Searchable(index=\"Products\") public class Upper { @Id public long id; }");
        rejectsMappingForBothRuntimes(sources,"@Searchable index 'Products'");
        sources.clear();
        sources.put("badsearch.Stray","package badsearch; import com.codename1.annotations.*; import com.codename1.annotations.db.*; import com.codename1.backend.annotations.Searchable; import com.codename1.backend.annotations.SearchField; import com.codename1.backend.annotations.SortKey; @Entity public class Stray { @Id public long id; @SearchField public String name; }");
        rejectsMappingForBothRuntimes(sources,"@SearchField name needs @Searchable");
        sources.clear();
        sources.put("badsearch.Money","package badsearch; import com.codename1.annotations.db.*; @Embeddable public class Money { public long cents; public String currency; }");
        sources.put("badsearch.Order","package badsearch; import com.codename1.annotations.*; import com.codename1.annotations.db.*; import com.codename1.backend.annotations.Searchable; import com.codename1.backend.annotations.SearchField; import com.codename1.backend.annotations.SortKey; @Entity @Searchable public class Order { @Id public long id; @Embedded @SearchField public Money total; }");
        rejectsMappingForBothRuntimes(sources,"@SearchField goes on the fields of the @Embeddable");
    }

    @Test
    public void siblingOnlyCollectionsDoNotDirtyUnchangedEntities() throws Exception {
        File classes=tmp.newFolder();Map<String,String> sources=new java.util.LinkedHashMap<String,String>();
        sources.put("cleansibling.Base","package cleansibling; import com.codename1.annotations.*; import com.codename1.annotations.db.*; @Entity(table=\"clean_sibling\") @Inheritance public abstract class Base { @Id public long id; @Version public long version; @DbTransient public int updates; @PostUpdate public void updated() { updates++; } }");
        sources.put("cleansibling.WithCollection","package cleansibling; import com.codename1.annotations.*; import com.codename1.annotations.db.*; @Entity public class WithCollection extends Base { @ElementCollection public java.util.List<String> tags=new java.util.ArrayList<String>(); }");
        sources.put("cleansibling.Empty","package cleansibling; import com.codename1.annotations.*; @Entity public class Empty extends Base { }");
        JavaSourceCompiler.compile(sources,classes,Arrays.asList(testClassesDir()));ProcessorContext ctx=runProcessor(classes,backendClasspath());assertFalse(ctx.getErrors().toString(),ctx.hasErrors());
        try(java.net.URLClassLoader loader=new java.net.URLClassLoader(new URL[]{classes.toURI().toURL()},getClass().getClassLoader())) {
            loader.loadClass("cn1app.BackendDaoBootstrap").newInstance();Class type=loader.loadClass("cleansibling.Empty");
            com.codename1.backend.orm.EntityManager em=com.codename1.backend.orm.EntityManager.open(com.codename1.backend.Database.open(":memory:"));com.codename1.orm.session.Session session=em.openSession();
            try { session.createTables();session.beginTransaction();Object entity=type.newInstance();session.persist(entity);session.commitTransaction();Object id=type.getField("id").get(entity);session.clear();entity=session.find(type,id);session.beginTransaction();session.query(type).list();session.flush();session.commitTransaction();org.junit.Assert.assertEquals(0,type.getField("version").getLong(entity));org.junit.Assert.assertEquals(0,type.getField("updates").getInt(entity));session.clear();org.junit.Assert.assertEquals(0,type.getField("version").getLong(session.find(type,id))); }
            finally { session.close();em.close(); }
        }
    }

    @Test
    public void inverseOneToOneFetchSnapshotsSupportOrphanRemoval() throws Exception {
        for(boolean eager:new boolean[]{false,true}) {
            File classes=tmp.newFolder();Map<String,String> sources=new java.util.LinkedHashMap<String,String>();
            sources.put("inverseorphan.Parent","package inverseorphan; import com.codename1.annotations.*; import com.codename1.annotations.db.*; @Entity(table=\"inverse_orphan_parents\") public class Parent { @Id public long id; @OneToOne(mappedBy=\"parent\",fetch=FetchType."+(eager?"EAGER":"LAZY")+",orphanRemoval=true) public Child child; }");
            sources.put("inverseorphan.Child","package inverseorphan; import com.codename1.annotations.*; import com.codename1.annotations.db.*; @Entity(table=\"inverse_orphan_children\") public class Child { @Id public long id; @OneToOne(fetch=FetchType.LAZY) public Parent parent; }");
            JavaSourceCompiler.compile(sources,classes,Arrays.asList(testClassesDir()));ProcessorContext ctx=runProcessor(classes,backendClasspath());assertFalse(ctx.getErrors().toString(),ctx.hasErrors());
            try(java.net.URLClassLoader loader=new java.net.URLClassLoader(new URL[]{classes.toURI().toURL()},getClass().getClassLoader())) {
                loader.loadClass("cn1app.BackendDaoBootstrap").newInstance();Class parentType=loader.loadClass("inverseorphan.Parent"),childType=loader.loadClass("inverseorphan.Child");com.codename1.backend.orm.EntityManager em=com.codename1.backend.orm.EntityManager.open(com.codename1.backend.Database.open(":memory:"));com.codename1.orm.session.Session session=em.openSession();
                try { session.createTables();session.beginTransaction();Object parent=parentType.newInstance(),child=childType.newInstance();childType.getField("parent").set(child,parent);session.persist(parent);session.persist(child);session.commitTransaction();Object id=parentType.getField("id").get(parent);session.clear();parent=eager?session.query(parentType).first():session.createQuery("select p from inverseorphan.Parent p join fetch p.child",parentType).first();assertTrue(session.isLoaded(parent,"child"));org.junit.Assert.assertNotNull(parentType.getField("child").get(parent));session.beginTransaction();parentType.getField("child").set(parent,null);session.commitTransaction();org.junit.Assert.assertEquals(0,session.query(childType).count());org.junit.Assert.assertNotNull(session.find(parentType,id)); }
                finally { session.close();em.close(); }
            }
        }
    }

    @Test
    public void countersRejectNonIntLongDomainTypes() throws Exception {
        File classes=tmp.newFolder();Map<String,String> sources=new java.util.LinkedHashMap<String,String>();
        sources.put("countertypes.NumberConverter","package countertypes; public class NumberConverter implements com.codename1.orm.session.AttributeConverter<String,Long> { public Long toDatabase(String value) { return value==null?null:Long.valueOf(value); } public String fromDatabase(Long value) { return value==null?null:value.toString(); } }");
        sources.put("countertypes.Entry","package countertypes; import com.codename1.annotations.*; import com.codename1.annotations.db.*; @Entity(table=\"counter_types\") public class Entry { @Id public long id; public int integer; public long whole; public Integer boxed=0; public Long boxedLong=0L; public byte narrow; public short small; public char letter; public boolean enabled; public java.util.Date moment; @Convert(converter=NumberConverter.class,storageType=Long.class) public String converted; }");
        JavaSourceCompiler.compile(sources,classes,Arrays.asList(testClassesDir()));ProcessorContext client=runProcessor(classes);assertFalse(client.getErrors().toString(),client.hasErrors());ProcessorContext backend=runProcessor(classes,backendClasspath());assertFalse(backend.getErrors().toString(),backend.hasErrors());
        try(java.net.URLClassLoader loader=new java.net.URLClassLoader(new URL[]{classes.toURI().toURL()},getClass().getClassLoader())) {
            loader.loadClass("cn1app.BackendDaoBootstrap").newInstance();Class type=loader.loadClass("countertypes.Entry");com.codename1.backend.orm.EntityManager em=com.codename1.backend.orm.EntityManager.open(com.codename1.backend.Database.open(":memory:"));com.codename1.orm.session.Session session=em.openSession();
            try { session.createTables();session.beginTransaction();Object entity=type.newInstance();session.persist(entity);session.commitTransaction();Object id=type.getField("id").get(entity);session.beginTransaction();
                for(String field:Arrays.asList("narrow","small","letter","enabled","moment","converted")) { try { session.increment(type,id,field,1);fail("Not a Java int/long counter: "+field); } catch(IllegalArgumentException expected) { } }
                for(String field:Arrays.asList("integer","whole","boxed","boxedLong")) assertTrue(session.increment(type,id,field,1));session.commitTransaction();
                for(String suffix:Arrays.asList("Cn1Model","Cn1BackendModel")) { com.codename1.impl.orm.EntityModel model=(com.codename1.impl.orm.EntityModel)loader.loadClass("countertypes.Entry"+suffix).newInstance();for(String field:Arrays.asList("narrow","small","letter","enabled","moment","converted")) assertFalse(model.counter(model.index(field))); }
            } finally { session.close();em.close(); }
        }
    }

    @Test
    public void hierarchyMembersShareSequenceAndTableGenerators() throws Exception {
        for(String strategy:Arrays.asList("SEQUENCE","TABLE")) for(String generator:Arrays.asList("","shared_ids")) {
            File classes=tmp.newFolder();Map<String,String> sources=new java.util.LinkedHashMap<String,String>();
            sources.put("sharedids.Base","package sharedids; import com.codename1.annotations.*; import com.codename1.annotations.db.*; @Entity(table=\"shared_entities\") @Inheritance public abstract class Base { @Id @GeneratedValue(strategy=GenerationType."+strategy+",generator=\""+generator+"\") public long id; }");
            sources.put("sharedids.First","package sharedids; import com.codename1.annotations.*; @Entity public class First extends Base { }");
            sources.put("sharedids.Second","package sharedids; import com.codename1.annotations.*; @Entity public class Second extends Base { }");
            JavaSourceCompiler.compile(sources,classes,Arrays.asList(testClassesDir()));
            ProcessorContext client=runProcessor(classes);assertFalse(client.getErrors().toString(),client.hasErrors());
            ProcessorContext backend=runProcessor(classes,backendClasspath());assertFalse(backend.getErrors().toString(),backend.hasErrors());
            try(java.net.URLClassLoader loader=new java.net.URLClassLoader(new URL[]{classes.toURI().toURL()},getClass().getClassLoader())) {
                for(String suffix:Arrays.asList("Cn1Model","Cn1BackendModel")) {
                    com.codename1.impl.orm.EntityModel root=(com.codename1.impl.orm.EntityModel)loader.loadClass("sharedids.Base"+suffix).newInstance();
                    for(String name:Arrays.asList("First","Second")) {
                        com.codename1.impl.orm.EntityModel child=(com.codename1.impl.orm.EntityModel)loader.loadClass("sharedids."+name+suffix).newInstance();
                        org.junit.Assert.assertEquals(root.generator(),child.generator());org.junit.Assert.assertEquals(root.generation(),child.generation());
                    }
                }
                loader.loadClass("cn1app.BackendDaoBootstrap").newInstance();Class base=loader.loadClass("sharedids.Base"),first=loader.loadClass("sharedids.First"),second=loader.loadClass("sharedids.Second");
                com.codename1.backend.orm.EntityManager em=com.codename1.backend.orm.EntityManager.open(com.codename1.backend.Database.open(":memory:"));com.codename1.orm.session.Session session=em.openSession();
                try {
                    session.createTables();session.beginTransaction();Object a=first.newInstance(),b=second.newInstance();session.persist(a);session.persist(b);session.commitTransaction();
                    Object aid=base.getField("id").get(a),bid=base.getField("id").get(b);assertFalse(aid.equals(bid));session.clear();
                    org.junit.Assert.assertEquals(first,session.find(base,aid).getClass());org.junit.Assert.assertEquals(second,session.find(base,bid).getClass());org.junit.Assert.assertEquals(2,session.query(base).count());
                } finally { session.close();em.close(); }
            }
        }
    }

    @Test
    public void incrementalEnhancementRestoresCallersAfterRelationRemoval() throws Exception {
        for(boolean backend:new boolean[]{false,true}) {
            File classes=tmp.newFolder();String imports="package incrementalrelation; import com.codename1.annotations.*; import com.codename1.annotations.db.*; ";Map<String,String> sources=new java.util.LinkedHashMap<String,String>();
            sources.put("incrementalrelation.Parent",imports+"@Entity public class Parent { @Id public long id; }");
            sources.put("incrementalrelation.Child",imports+"@Entity public class Child { @Id public long id; @ManyToOne public Parent parent; }");
            sources.put("incrementalrelation.Reader","package incrementalrelation; public class Reader { public static Parent read(Child child){return child.parent;}public static void write(Child child,Parent parent){child.parent=parent;} }");
            sources.put("incrementalrelation.ViewCn1Mapper","package incrementalrelation; public class ViewCn1Mapper { public static Parent read(Child child){return child.parent;} }");
            JavaSourceCompiler.compile(sources,classes,Arrays.asList(testClassesDir()));ProcessorContext first=runProcessor(classes,backend?backendClasspath():Collections.<String>emptyList());assertFalse(first.getErrors().toString(),first.hasErrors());
            byte[] caller=java.nio.file.Files.readAllBytes(new File(classes,"incrementalrelation/Reader.class").toPath());
            for(boolean relation:new boolean[]{false,true,false}) {
                String annotation=relation?"@ManyToOne":"@DbTransient";
                JavaSourceCompiler.compile(JavaSourceCompiler.singleSource("incrementalrelation.Child",imports+"@Entity public class Child { @Id public long id; "+annotation+" public Parent parent; }"),classes,Arrays.asList(testClassesDir(),classes));
                org.junit.Assert.assertArrayEquals(caller,java.nio.file.Files.readAllBytes(new File(classes,"incrementalrelation/Reader.class").toPath()));
                ProcessorContext next=runProcessor(classes,backend?backendClasspath():Collections.<String>emptyList());assertFalse(next.getErrors().toString(),next.hasErrors());
                try(java.net.URLClassLoader loader=new java.net.URLClassLoader(new URL[]{classes.toURI().toURL()},getClass().getClassLoader())) { Class child=loader.loadClass("incrementalrelation.Child"),parent=loader.loadClass("incrementalrelation.Parent");Object entity=child.newInstance(),target=parent.newInstance();loader.loadClass("incrementalrelation.Reader").getMethod("write",child,parent).invoke(null,entity,target);org.junit.Assert.assertSame(target,loader.loadClass("incrementalrelation.Reader").getMethod("read",child).invoke(null,entity));org.junit.Assert.assertSame(target,loader.loadClass("incrementalrelation.ViewCn1Mapper").getMethod("read",child).invoke(null,entity)); }
                caller=java.nio.file.Files.readAllBytes(new File(classes,"incrementalrelation/Reader.class").toPath());
            }
        }
    }

    @Test
    public void mergeDoesNotPersistConstructorDefaultRelationships() throws Exception {
        File classes=tmp.newFolder();Map<String,String> sources=new java.util.LinkedHashMap<String,String>();String imports="package mergedefaults; import com.codename1.annotations.*; import com.codename1.annotations.db.*; ";
        sources.put("mergedefaults.Child",imports+"@Entity(table=\"merge_default_child\") public class Child { @Id public long id; public String name=\"default\"; @ManyToOne(cascade=CascadeType.ALL) public Owner owner; }");
        sources.put("mergedefaults.Owner",imports+"@Entity(table=\"merge_default_owner\") public class Owner { @Id public long id; @ManyToOne(cascade=CascadeType.ALL) public Child child=new Child(); @OneToMany(cascade=CascadeType.ALL) public java.util.List<Child> children=new java.util.ArrayList<Child>(); public Owner(){children.add(new Child());} }");
        JavaSourceCompiler.compile(sources,classes,Arrays.asList(testClassesDir()));ProcessorContext client=runProcessor(classes);assertFalse(client.getErrors().toString(),client.hasErrors());ProcessorContext backend=runProcessor(classes,backendClasspath());assertFalse(backend.getErrors().toString(),backend.hasErrors());
        try(java.net.URLClassLoader loader=new java.net.URLClassLoader(new URL[]{classes.toURI().toURL()},getClass().getClassLoader())) { Class owner=loader.loadClass("mergedefaults.Owner"),child=loader.loadClass("mergedefaults.Child");
            for(String suffix:Arrays.asList("Cn1Model","Cn1BackendModel")) {
                Map<String,com.codename1.impl.orm.EntityModel<?>> models=new java.util.LinkedHashMap<String,com.codename1.impl.orm.EntityModel<?>>();for(Class type:Arrays.asList(owner,child)) { com.codename1.impl.orm.EntityModel model=(com.codename1.impl.orm.EntityModel)loader.loadClass(type.getName()+suffix).newInstance();models.put(type.getName(),model);com.codename1.impl.orm.Models.register(model); }
                com.codename1.backend.Database db=com.codename1.backend.Database.open(":memory:");com.codename1.orm.session.Session session=new com.codename1.impl.orm.SessionImpl(new com.codename1.impl.orm.BackendSqlAccess(null,db,db.dialect()),models);
                try { session.createTables();Object source=owner.newInstance(),first=owner.getField("child").get(source),second=((java.util.List)owner.getField("children").get(source)).get(0);child.getField("name").set(first,"first");child.getField("name").set(second,"second");child.getField("owner").set(first,source);child.getField("owner").set(second,source);session.beginTransaction();Object managed=session.merge(source);session.commitTransaction();org.junit.Assert.assertEquals(1,session.query(owner).count());org.junit.Assert.assertEquals(2,session.query(child).count());Object id=owner.getField("id").get(managed);session.clear();Object loaded=session.find(owner,id);session.initialize(loaded,"children");org.junit.Assert.assertEquals("first",child.getField("name").get(owner.getField("child").get(loaded)));org.junit.Assert.assertEquals("second",child.getField("name").get(((java.util.List)owner.getField("children").get(loaded)).get(0)));session.beginTransaction();Object empty=owner.newInstance();owner.getField("child").set(empty,null);((java.util.List)owner.getField("children").get(empty)).clear();session.merge(empty);session.commitTransaction();org.junit.Assert.assertEquals(2,session.query(child).count()); } finally { session.close();db.close(); }
            }
        }
    }

    @Test
    public void binaryRelationshipKeysCompareContentsForOrphanRemoval() throws Exception {
        for(String relation:Arrays.asList("@OneToOne(orphanRemoval=true) public Child child;","@OneToMany(orphanRemoval=true) public java.util.List<Child> children=new java.util.ArrayList<Child>();","@OneToMany(orphanRemoval=true) @OrderColumn public java.util.List<Child> children=new java.util.ArrayList<Child>();")) {
            File classes=tmp.newFolder();Map<String,String> sources=new java.util.LinkedHashMap<String,String>();String imports="package binaryorphan; import com.codename1.annotations.*; import com.codename1.annotations.db.*; ";boolean many=relation.contains("children");String field=many?"children":"child";
            sources.put("binaryorphan.Parent",imports+"@Entity(table=\"binary_orphan_parent\") public class Parent { @Id public long id; @Version public long version; "+relation+" }");sources.put("binaryorphan.Child",imports+"@Entity(table=\"binary_orphan_child\") public class Child { @Id(autoIncrement=false) public byte[] id; }");
            JavaSourceCompiler.compile(sources,classes,Arrays.asList(testClassesDir()));ProcessorContext client=runProcessor(classes);assertFalse(client.getErrors().toString(),client.hasErrors());
            try(java.net.URLClassLoader loader=new java.net.URLClassLoader(new URL[]{classes.toURI().toURL()},getClass().getClassLoader())) { Class parent=loader.loadClass("binaryorphan.Parent"),child=loader.loadClass("binaryorphan.Child");Map<String,com.codename1.impl.orm.EntityModel<?>> models=new java.util.LinkedHashMap<String,com.codename1.impl.orm.EntityModel<?>>();for(Class type:Arrays.asList(parent,child))models.put(type.getName(),(com.codename1.impl.orm.EntityModel)loader.loadClass(type.getName()+"Cn1Model").newInstance());
                com.codename1.backend.Database db=com.codename1.backend.Database.open(":memory:");com.codename1.orm.session.Session session=new com.codename1.impl.orm.SessionImpl(new com.codename1.impl.orm.BackendSqlAccess(null,db,db.dialect()),models);
                try { session.createTables();session.beginTransaction();Object owner=parent.newInstance(),saved=child.newInstance();child.getField("id").set(saved,new byte[]{1,2});session.persist(saved);if(many)((java.util.List)parent.getField(field).get(owner)).add(saved);else parent.getField(field).set(owner,saved);session.persist(owner);session.commitTransaction();Object id=parent.getField("id").get(owner);session.clear();owner=session.find(parent,id);session.initialize(owner,field);long version=parent.getField("version").getLong(owner);
                    Object detached=child.newInstance();child.getField("id").set(detached,new byte[]{1,2});session.beginTransaction();if(many)((java.util.List)parent.getField(field).get(owner)).set(0,detached);else parent.getField(field).set(owner,detached);session.flush();session.flush();session.commitTransaction();org.junit.Assert.assertEquals(version,parent.getField("version").getLong(owner));org.junit.Assert.assertNotNull(session.find(child,new byte[]{1,2}));
                    Object replacement=child.newInstance();child.getField("id").set(replacement,new byte[]{3,4});session.beginTransaction();session.persist(replacement);if(many)((java.util.List)parent.getField(field).get(owner)).set(0,replacement);else parent.getField(field).set(owner,replacement);session.commitTransaction();session.clear();org.junit.Assert.assertNull(session.find(child,new byte[]{1,2}));org.junit.Assert.assertNotNull(session.find(child,new byte[]{3,4}));org.junit.Assert.assertEquals(1,session.query(child).count());
                } finally { session.close();db.close(); }
            }
        }
    }

    @Test
    public void callbackOnlyEntitiesRequireManagedSessions() throws Exception {
        File classes=tmp.newFolder();Map<String,String> sources=new java.util.LinkedHashMap<String,String>();String imports="package callbackonly; import com.codename1.annotations.*; import com.codename1.annotations.db.*; ";
        sources.put("callbackonly.Base",imports+"@MappedSuperclass public class Base { @DbTransient public int inserted,loaded; @PrePersist public void before(){inserted++;} @PostLoad public void load(){loaded++;} }");sources.put("callbackonly.Entry",imports+"@Entity(table=\"callback_only\") public class Entry extends Base { @Id public long id; }");
        JavaSourceCompiler.compile(sources,classes,Arrays.asList(testClassesDir()));ProcessorContext client=runProcessor(classes);assertFalse(client.getErrors().toString(),client.hasErrors());ProcessorContext backend=runProcessor(classes,backendClasspath());assertFalse(backend.getErrors().toString(),backend.hasErrors());
        try(java.net.URLClassLoader loader=new java.net.URLClassLoader(new URL[]{classes.toURI().toURL()},getClass().getClassLoader())) { Class type=loader.loadClass("callbackonly.Entry");
            for(String suffix:Arrays.asList("Cn1Model","Cn1BackendModel")) { com.codename1.impl.orm.EntityModel model=(com.codename1.impl.orm.EntityModel)loader.loadClass(type.getName()+suffix).newInstance();assertTrue(model.requiresSession());assertTrue(com.codename1.impl.orm.ManagedEntity.class.isAssignableFrom(type));com.codename1.impl.orm.Models.register(model);
                com.codename1.backend.orm.EntityManager backendManager=com.codename1.backend.orm.EntityManager.open(com.codename1.backend.Database.open(":memory:"));com.codename1.orm.EntityManager clientManager=com.codename1.orm.EntityManager.open(new com.codename1.impl.javase.SEDatabase(java.sql.DriverManager.getConnection("jdbc:sqlite::memory:")));
                try { org.junit.Assert.assertThrows(IllegalStateException.class,()->backendManager.dao(type));org.junit.Assert.assertThrows(IllegalStateException.class,()->clientManager.dao(type));com.codename1.orm.session.Session session=backendManager.openSession();try { session.createTables();session.beginTransaction();Object entity=type.newInstance();session.persist(entity);session.commitTransaction();org.junit.Assert.assertEquals(1,type.getField("inserted").getInt(entity));Object id=type.getField("id").get(entity);session.clear();org.junit.Assert.assertEquals(1,type.getField("loaded").getInt(session.find(type,id))); } finally { session.close(); } } finally { backendManager.close();clientManager.close(); }
            }
        }
    }

    @Test
    public void mergeCompletesRequiredRelationshipsBeforeAutoFlush() throws Exception {
        File classes=tmp.newFolder();Map<String,String> sources=new java.util.LinkedHashMap<String,String>();
        sources.put("mergegraph.Child","package mergegraph; import com.codename1.annotations.*; import com.codename1.annotations.db.*; @Entity(table=\"merge_graph_child\") public class Child { @Id public long id; @Version public long version; public String name; }");
        for(String name:Arrays.asList("PlainOwner","CascadeOwner")) {
            String cascade=name.equals("CascadeOwner")?",cascade=CascadeType.MERGE":"";
            sources.put("mergegraph."+name,"package mergegraph; import com.codename1.annotations.*; import com.codename1.annotations.db.*; @Entity(table=\"merge_graph_"+name+"\") public class "+name+" { @Id public long id; @ManyToOne(optional=false"+cascade+") public Child first; @ManyToOne(optional=false"+cascade+") public Child second; }");
        }
        JavaSourceCompiler.compile(sources,classes,Arrays.asList(testClassesDir()));ProcessorContext client=runProcessor(classes);assertFalse(client.getErrors().toString(),client.hasErrors());ProcessorContext backend=runProcessor(classes,backendClasspath());assertFalse(backend.getErrors().toString(),backend.hasErrors());
        try(java.net.URLClassLoader loader=new java.net.URLClassLoader(new URL[]{classes.toURI().toURL()},getClass().getClassLoader())) {
            Class childType=loader.loadClass("mergegraph.Child");
            for(String suffix:Arrays.asList("Cn1Model","Cn1BackendModel")) for(String ownerName:Arrays.asList("PlainOwner","CascadeOwner")) {
                Class ownerType=loader.loadClass("mergegraph."+ownerName);Map<String,com.codename1.impl.orm.EntityModel<?>> models=new java.util.LinkedHashMap<String,com.codename1.impl.orm.EntityModel<?>>();
                for(String name:Arrays.asList("Child",ownerName)) models.put("mergegraph."+name,(com.codename1.impl.orm.EntityModel<?>)loader.loadClass("mergegraph."+name+suffix).newInstance());
                for(com.codename1.impl.orm.EntityModel<?> model:models.values()) com.codename1.impl.orm.Models.register(model);
                com.codename1.backend.Database db=com.codename1.backend.Database.open(":memory:");com.codename1.orm.session.Session session=new com.codename1.impl.orm.SessionImpl(new com.codename1.impl.orm.BackendSqlAccess(null,db,db.dialect()),models);
                try {
                    session.createTables();session.beginTransaction();Object first=childType.newInstance(),second=childType.newInstance();childType.getField("name").set(first,"first");childType.getField("name").set(second,"second");session.persist(first);session.persist(second);session.commitTransaction();session.clear();
                    Object source=ownerType.newInstance();ownerType.getField("first").set(source,first);ownerType.getField("second").set(source,second);childType.getField("name").set(first,"changed");
                    session.beginTransaction();Object managed=session.merge(source);assertFalse(session.isRollbackOnly());org.junit.Assert.assertNotSame(source,managed);
                    // This query must resume normal auto-flush after the entire merge graph is ready.
                    org.junit.Assert.assertEquals(1,session.query(ownerType).count());Object ownerId=ownerType.getField("id").get(managed);assertTrue(((Number)ownerId).longValue()>0);session.commitTransaction();session.clear();
                    Object saved=session.find(ownerType,ownerId);Object savedFirst=ownerType.getField("first").get(saved),savedSecond=ownerType.getField("second").get(saved);
                    org.junit.Assert.assertEquals(childType.getField("id").get(first),childType.getField("id").get(savedFirst));org.junit.Assert.assertEquals(childType.getField("id").get(second),childType.getField("id").get(savedSecond));
                    org.junit.Assert.assertEquals(ownerName.equals("CascadeOwner")?"changed":"first",childType.getField("name").get(savedFirst));
                    session.beginTransaction();try { session.merge(null);fail("Null merge must fail"); } catch(IllegalArgumentException expected) { }assertTrue(session.isRollbackOnly());session.rollbackTransaction();
                    session.beginTransaction();Object pending=childType.newInstance();childType.getField("name").set(pending,"after failure");session.persist(pending);org.junit.Assert.assertEquals(3,session.query(childType).count());assertTrue(((Number)childType.getField("id").get(pending)).longValue()>0);session.commitTransaction();
                } finally { session.close();db.close(); }
            }
        }
    }

    @Test
    public void requiredIdentityCyclesAreRejectedBeforeSchemaCreation() throws Exception {
        for(String required:Arrays.asList("@ManyToOne(optional=false)","@ManyToOne @JoinColumn(nullable=false)","@OneToOne(optional=false)")) {
            for(int length:new int[]{1,2,3}) {
                Map<String,String> sources=new java.util.LinkedHashMap<String,String>();
                for(int i=0;i<length;i++) sources.put("requiredcycle.Node"+i,"package requiredcycle; import com.codename1.annotations.*; import com.codename1.annotations.db.*; @Entity public class Node"+i+" { @Id public long id; "+required+" public Node"+((i+1)%length)+" next; }");
                rejectsMappingForBothRuntimes(sources,"Required relationship cycle with identity-generated keys");
            }
        }
        // A required dependency chain is valid, as is a cycle whose keys exist before INSERT.
        for(boolean cycle:new boolean[]{false,true}) {
            File classes=tmp.newFolder();Map<String,String> sources=new java.util.LinkedHashMap<String,String>();
            String key=cycle?"@Id @GeneratedValue(strategy=GenerationType.TABLE)":"@Id";
            sources.put("requiredcontrol.Owner","package requiredcontrol; import com.codename1.annotations.*; import com.codename1.annotations.db.*; @Entity public class Owner { "+key+" public long id; @ManyToOne(optional=false) public Target target; }");
            sources.put("requiredcontrol.Target","package requiredcontrol; import com.codename1.annotations.*; import com.codename1.annotations.db.*; @Entity public class Target { "+key+" public long id; "+(cycle?"@ManyToOne(optional=false) public Owner owner;":"")+" }");
            JavaSourceCompiler.compile(sources,classes,Arrays.asList(testClassesDir()));ProcessorContext client=runProcessor(classes);assertFalse(client.getErrors().toString(),client.hasErrors());ProcessorContext backend=runProcessor(classes,backendClasspath());assertFalse(backend.getErrors().toString(),backend.hasErrors());
        }
    }

    @Test
    public void jpqlPreservesDollarSignsInTopLevelEntityNames() throws Exception {
        File classes=tmp.newFolder();
        JavaSourceCompiler.compile(JavaSourceCompiler.singleSource("dollar.Invoice$Archive","package dollar; import com.codename1.annotations.*; @Entity(table=\"dollar_archive\") public class Invoice$Archive { @Id public long id; }"),classes,Arrays.asList(testClassesDir()));
        ProcessorContext client=runProcessor(classes);assertFalse(client.getErrors().toString(),client.hasErrors());ProcessorContext backend=runProcessor(classes,backendClasspath());assertFalse(backend.getErrors().toString(),backend.hasErrors());
        try(java.net.URLClassLoader loader=new java.net.URLClassLoader(new URL[]{classes.toURI().toURL()},getClass().getClassLoader())) {
            loader.loadClass("cn1app.BackendDaoBootstrap").newInstance();Class type=loader.loadClass("dollar.Invoice$Archive");
            com.codename1.backend.orm.EntityManager em=com.codename1.backend.orm.EntityManager.open(com.codename1.backend.Database.open(":memory:"));com.codename1.orm.session.Session session=em.openSession();
            try {
                session.createTables();session.beginTransaction();Object entity=type.newInstance();session.persist(entity);session.commitTransaction();
                for(String name:Arrays.asList("Invoice$Archive","dollar.Invoice$Archive")) org.junit.Assert.assertSame(entity,session.createQuery("select e from "+name+" e",type).first());
                try { session.createQuery("select e from Archive e",type);fail("A dollar suffix is not an entity name"); } catch(IllegalArgumentException expected) { assertTrue(expected.getMessage().contains("Unknown entity")); }
            } finally { session.close();em.close(); }
        }
    }

    @Test
    public void derivedIndexesCannotDuplicateUniqueColumnsOrRelationshipIndexes() throws Exception {
        for(String field:Arrays.asList("code","target")) {
            Map<String,String> sources=new java.util.LinkedHashMap<String,String>();
            sources.put("derivedclash.Owner","package derivedclash; import com.codename1.annotations.*; import com.codename1.annotations.db.*; @Entity(indexes=@Index(fields=\""+field+"\",unique=true)) public class Owner { @Id public long id; @Column(unique=true) public String code; @OneToOne public Target target; }");
            sources.put("derivedclash.Target","package derivedclash; import com.codename1.annotations.*; @Entity public class Target { @Id public long id; }");
            rejectsMappingForBothRuntimes(sources,"Invalid or duplicate index name");
        }
        Map<String,String> duplicate=new java.util.LinkedHashMap<String,String>();
        duplicate.put("derivedclash.Repeated","package derivedclash; import com.codename1.annotations.*; import com.codename1.annotations.db.*; @Entity(indexes={@Index(fields=\"code\"),@Index(fields=\"code\")}) public class Repeated { @Id public long id; public String code; }");
        rejectsMappingForBothRuntimes(duplicate,"Invalid or duplicate index name");
        String derived="cn1_index_"+Integer.toHexString("join_links/target_id".hashCode());
        Map<String,String> join=new java.util.LinkedHashMap<String,String>();
        join.put("derivedclash.Owner","package derivedclash; import com.codename1.annotations.*; import com.codename1.annotations.db.*; @Entity(indexes=@Index(name=\""+derived+"\",fields=\"id\")) public class Owner { @Id public long id; @ManyToMany @JoinTable(name=\"join_links\") public java.util.Set<Target> targets; }");
        join.put("derivedclash.Target","package derivedclash; import com.codename1.annotations.*; @Entity public class Target { @Id public long id; }");
        rejectsMappingForBothRuntimes(join,"Invalid or duplicate index name");
    }

    @Test
    public void sequenceNamesCannotCollideWithTablesIndexesOrExceedPortableLength() throws Exception {
        for(String name:Arrays.asList("SEQ_OWNER","seq_links","by_code","cn1_unique_"+Integer.toHexString("seq_owner/code".hashCode()),"cn1_orm_sequences",String.join("",Collections.nCopies(64,"x")))) {
            Map<String,String> sources=new java.util.LinkedHashMap<String,String>();
            sources.put("seqnames.Owner","package seqnames; import com.codename1.annotations.*; import com.codename1.annotations.db.*; @Entity(table=\"seq_owner\",indexes=@Index(name=\"by_code\",fields=\"code\")) public class Owner { @Id @GeneratedValue(strategy=GenerationType.SEQUENCE,generator=\""+name+"\") public long id; @Column(unique=true) public String code; @ElementCollection @JoinTable(name=\"seq_links\") public java.util.List<String> values; }");
            rejectsMappingForBothRuntimes(sources,name.length()>63?"Sequence name exceeds the portable limit":"Sequence name conflicts with schema object");
        }
    }

    private java.net.URLClassLoader deferredFetchFixture(boolean eager) throws Exception {
        File classes=tmp.newFolder();Map<String,String> sources=new java.util.LinkedHashMap<String,String>();
        sources.put("deferred.Owner","package deferred; import com.codename1.annotations.*; import com.codename1.annotations.db.*; @Entity(table=\"deferred_owner\") public class Owner { @Id public long id; @Version public long version; public String name; public static int updates; public static java.util.List<Owner> loaded=new java.util.ArrayList<Owner>(); @PreUpdate public void updating(){updates++;} @PostLoad public void loading(){loaded.add(this);} @ManyToOne(fetch=FetchType."+(eager?"EAGER":"LAZY")+") public Target target; @OneToMany(mappedBy=\"owner\") public java.util.List<Child> children=new java.util.ArrayList<Child>(); }");
        sources.put("deferred.Target","package deferred; import com.codename1.annotations.*; @Entity(table=\"deferred_target\") public class Target { @Id public long id; }");
        sources.put("deferred.Child","package deferred; import com.codename1.annotations.*; import com.codename1.annotations.db.*; @Entity(table=\"deferred_child\") public class Child { @Id public long id; @ManyToOne(fetch=FetchType.LAZY) public Owner owner; }");
        JavaSourceCompiler.compile(sources,classes,Arrays.asList(testClassesDir()));
        ProcessorContext client=runProcessor(classes);assertFalse(client.getErrors().toString(),client.hasErrors());
        ProcessorContext backend=runProcessor(classes,backendClasspath());assertFalse(backend.getErrors().toString(),backend.hasErrors());
        return new java.net.URLClassLoader(new URL[]{classes.toURI().toURL()},getClass().getClassLoader());
    }
    private Map<String,com.codename1.impl.orm.EntityModel<?>> deferredModels(java.net.URLClassLoader loader,String suffix) throws Exception {
        Map<String,com.codename1.impl.orm.EntityModel<?>> models=new java.util.LinkedHashMap<String,com.codename1.impl.orm.EntityModel<?>>();
        for(String name:Arrays.asList("Owner","Target","Child")) {
            Class type=loader.loadClass("deferred."+name);models.put(type.getName(),(com.codename1.impl.orm.EntityModel)loader.loadClass(type.getName()+suffix).newInstance());
        }
        return models;
    }

    @Test public void invalidJoinedOrderingDoesNotFlushPendingChanges() throws Exception {
        try(java.net.URLClassLoader loader=deferredFetchFixture(false)) {
            Class type=loader.loadClass("deferred.Owner");
            for(String suffix:Arrays.asList("Cn1Model","Cn1BackendModel")) {
                com.codename1.backend.Database db=com.codename1.backend.Database.open(":memory:");
                com.codename1.orm.session.Session session=new com.codename1.impl.orm.SessionImpl(new com.codename1.impl.orm.BackendSqlAccess(null,db,db.dialect()),deferredModels(loader,suffix));
                try {
                    type.getField("updates").setInt(null,0);session.createTables();session.beginTransaction();Object owner=type.newInstance();type.getField("name").set(owner,"first");session.persist(owner);session.commitTransaction();
                    session.beginTransaction();type.getField("name").set(owner,"pending");
                    for(int limit:new int[]{-1,0,1}) {
                        com.codename1.orm.session.Query query=session.query(type).join("children").orderBy("children.id",true);if(limit>=0) query.limit(limit);
                        org.junit.Assert.assertThrows(IllegalArgumentException.class,query::list);org.junit.Assert.assertThrows(IllegalArgumentException.class,query::first);
                    }
                    org.junit.Assert.assertEquals(0,type.getField("updates").getInt(null));org.junit.Assert.assertEquals(0,type.getField("version").getLong(owner));assertTrue(session.contains(owner));assertFalse(session.isRollbackOnly());
                    org.junit.Assert.assertEquals("first",((Map)db.query("SELECT name FROM deferred_owner",new Object[0]).get(0)).get("name"));
                    session.commitTransaction();org.junit.Assert.assertEquals(1,type.getField("updates").getInt(null));
                } finally {session.close();db.close();}
            }
        }
    }

    @Test public void deferredFetchFailuresClearContextAndMarkTransactionRollbackOnly() throws Exception {
        for(boolean eager:new boolean[]{false,true}) try(java.net.URLClassLoader loader=deferredFetchFixture(eager)) {
            Class type=loader.loadClass("deferred.Owner");
            for(String suffix:Arrays.asList("Cn1Model","Cn1BackendModel")) for(boolean transaction:new boolean[]{false,true}) {
                com.codename1.backend.Database db=com.codename1.backend.Database.open(":memory:");
                com.codename1.orm.session.Session session=new com.codename1.impl.orm.SessionImpl(new com.codename1.impl.orm.BackendSqlAccess(null,db,db.dialect()),deferredModels(loader,suffix));
                try {
                    session.createTables();session.beginTransaction();Object existing=type.newInstance();session.persist(existing);session.commitTransaction();
                    db.execute("PRAGMA foreign_keys=OFF",new Object[0]);db.execute("INSERT INTO deferred_owner(id,version,target_id) VALUES (100,0,999)",new Object[0]);
                    ((List)type.getField("loaded").get(null)).clear();if(transaction) session.beginTransaction();
                    com.codename1.orm.session.Query query=session.query(type);if(!eager) query.fetch("target");
                    com.codename1.orm.session.PersistenceException error=org.junit.Assert.assertThrows(com.codename1.orm.session.PersistenceException.class,query::list);
                    assertTrue(error.getMessage(),error.getMessage().contains("Missing"));assertFalse(session.contains(existing));
                    List loaded=(List)type.getField("loaded").get(null);assertFalse(loaded.isEmpty());for(Object root:loaded) assertFalse(session.contains(root));
                    org.junit.Assert.assertEquals(transaction,session.isRollbackOnly());if(transaction) session.rollbackTransaction();
                } finally { session.close();db.close(); }
            }
        }
    }

    private java.net.URLClassLoader reviewRelations(String idType) throws Exception {
        File classes=tmp.newFolder();
        Map<String,String> sources=new java.util.LinkedHashMap<String,String>();
        sources.put("review.Customer","package review; import com.codename1.annotations.*; import com.codename1.annotations.db.*; @Entity(table=\"review_customer\") public class Customer { @Id public "+idType+" id; public String name; }");
        sources.put("review.Purchase","package review; import com.codename1.annotations.*; import com.codename1.annotations.db.*; @Entity(table=\"review_purchase\") public class Purchase { @Id public long id; @ManyToOne(fetch=FetchType.LAZY) public Customer customer; @OneToMany(mappedBy=\"purchase\") public java.util.List<Item> items=new java.util.ArrayList<Item>(); }");
        sources.put("review.Item","package review; import com.codename1.annotations.*; import com.codename1.annotations.db.*; @Entity(table=\"review_item\") public class Item { @Id public long id; @ManyToOne(fetch=FetchType.LAZY) public Purchase purchase; }");
        JavaSourceCompiler.compile(sources,classes,Arrays.asList(testClassesDir()));
        ProcessorContext ctx=runProcessor(classes,backendClasspath());
        assertFalse(ctx.getErrors().toString(),ctx.hasErrors());
        java.net.URLClassLoader loader=new java.net.URLClassLoader(new URL[]{classes.toURI().toURL()},getClass().getClassLoader());
        loader.loadClass("cn1app.BackendDaoBootstrap").newInstance();
        return loader;
    }

    @Test
    public void updatingToOneRejectsUnsavedBoxedAndPrimitiveIdentifiers() throws Exception {
        for(String idType:Arrays.asList("Long","long")) {
            java.net.URLClassLoader loader=reviewRelations(idType);
            Class customerType=loader.loadClass("review.Customer"),purchaseType=loader.loadClass("review.Purchase");
            com.codename1.backend.orm.EntityManager em=com.codename1.backend.orm.EntityManager.open(com.codename1.backend.Database.open(":memory:"));
            com.codename1.orm.session.Session session=em.openSession();
            try {
                session.createTables();session.beginTransaction();
                Object customer=customerType.newInstance(),purchase=purchaseType.newInstance();
                session.persist(customer);purchaseType.getField("customer").set(purchase,customer);
                session.persist(purchase);session.commitTransaction();
                Object purchaseId=purchaseType.getField("id").get(purchase);
                // Test both replacement of a saved association and null -> unsaved.
                for(int iteration=0;iteration<2;iteration++) {
                    session.beginTransaction();
                    purchaseType.getField("customer").set(purchase,customerType.newInstance());
                    try { session.flush();fail("Unsaved "+idType+" association must fail during flush"); }
                    catch(com.codename1.orm.session.PersistenceException expected) {
                        assertTrue(expected.getMessage(),expected.getMessage().contains("Transient association without cascade PERSIST"));
                    }
                    assertTrue(session.isRollbackOnly());session.rollbackTransaction();
                    purchase=session.find(purchaseType,purchaseId);session.initialize(purchase,"customer");
                    org.junit.Assert.assertEquals(iteration==0, purchaseType.getField("customer").get(purchase)!=null);
                    session.beginTransaction();purchaseType.getField("customer").set(purchase,null);session.commitTransaction();
                }
                // Explicitly persisting the new target is valid without a cascade.
                session.beginTransaction();Object replacement=customerType.newInstance();session.persist(replacement);
                purchaseType.getField("customer").set(purchase,replacement);session.commitTransaction();
                session.clear();purchase=session.find(purchaseType,purchaseId);session.initialize(purchase,"customer");
                org.junit.Assert.assertNotNull(purchaseType.getField("customer").get(purchase));
            } finally { session.close();em.close();loader.close(); }
        }
    }

    @Test
    public void fetchJoinDoesNotForceDistinctWhenOrderingByRelatedColumn() throws Exception {
        java.net.URLClassLoader loader=reviewRelations("long");
        List<String> statements=new ArrayList<String>();
        com.codename1.impl.orm.SqlAccess access=(com.codename1.impl.orm.SqlAccess)java.lang.reflect.Proxy.newProxyInstance(
                getClass().getClassLoader(),new Class[]{com.codename1.impl.orm.SqlAccess.class},(proxy,method,args)-> {
                    if(method.getName().equals("quote")) return com.codename1.db.sql.Dialect.POSTGRES.quote((String)args[0]);
                    if(method.getName().equals("dialect")) return "postgresql";
                    if(method.getName().equals("orderBy")) return com.codename1.db.sql.Dialect.POSTGRES.orderBy((String)args[0],(Boolean)args[1],((Integer)args[2])==com.codename1.impl.orm.Attribute.TEXT);
                    if(method.getName().equals("orderValue")) return com.codename1.db.sql.Dialect.POSTGRES.comparison((String)args[0],((Integer)args[1])==com.codename1.impl.orm.Attribute.TEXT);
                    if(method.getName().equals("limit")) return com.codename1.db.sql.Dialect.POSTGRES.limit((Integer)args[0],(Integer)args[1]);
                    if(method.getName().equals("query")) { statements.add((String)args[0]);return Collections.emptyList(); }
                    if(method.getName().equals("close")) return null;
                    throw new AssertionError("Unexpected SQL adapter operation: "+method.getName());
                });
        com.codename1.orm.session.Session session=new com.codename1.impl.orm.SessionImpl(access);
        try {
            session.createQuery("select p from Purchase p join fetch p.items order by p.customer.name").list();
            assertTrue(statements.get(0),statements.get(0).contains("ORDER BY"));
            assertTrue(statements.get(0),statements.get(0).contains("INNER JOIN \"review_item\""));
            assertFalse("Fetch joins must not force DISTINCT for an unselected ordering expression",statements.get(0).startsWith("SELECT DISTINCT "));
            session.createQuery("select distinct p from Purchase p join fetch p.items").list();
            assertTrue("An explicit DISTINCT remains effective",statements.get(1).startsWith("SELECT DISTINCT "));
        } finally { session.close();loader.close(); }
    }

    @Test
    public void generatesDaoWithExpectedShape() throws Exception {
        File classes = compileFixture(
                "com.example.User",
                "package com.example;\n"
                        + "import com.codename1.annotations.*; import com.codename1.annotations.db.*;\n"
                        + "@Entity(table=\"users\")\n"
                        + "public class User {\n"
                        + "    @Id(autoIncrement=true) public long id;\n"
                        + "    @Column(name=\"full_name\", nullable=false) public String name;\n"
                        + "    public int age;\n"
                        + "    @DbTransient public String tempCache;\n"
                        + "    public User() {}\n"
                        + "}\n");
        runProcessorOrFail(classes);

        File daoFile = new File(classes, "com/example/UserCn1Dao.class");
        assertTrue("generated dao file should exist: " + daoFile, daoFile.exists());
        File bootstrapFile = new File(classes, "cn1app/DaoBootstrap.class");
        assertTrue("DaoBootstrap should exist", bootstrapFile.exists());

        Shape shape = readShape(daoFile);
        assertTrue("dao should implement com.codename1.orm.Dao",
                shape.interfaces.contains("com/codename1/orm/Dao"));
        assertTrue(shape.methodNames.contains("createTable"));
        assertTrue(shape.methodNames.contains("insert"));
        assertTrue(shape.methodNames.contains("update"));
        assertTrue(shape.methodNames.contains("delete"));
        assertTrue(shape.methodNames.contains("findById"));
        assertTrue(shape.methodNames.contains("findAll"));
        assertTrue(shape.methodNames.contains("find"));
        assertTrue(shape.methodNames.contains("dropTable"));
        assertTrue(shape.methodNames.contains("attach"));
    }

    @Test
    public void rejectsEntityMissingIdField() throws Exception {
        File classes = tmp.newFolder("classes");
        JavaSourceCompiler.compile(
                JavaSourceCompiler.singleSource("com.example.NoId",
                        "package com.example;\n"
                                + "import com.codename1.annotations.*; import com.codename1.annotations.db.*;\n"
                                + "@Entity public class NoId {\n"
                                + "    public String name;\n"
                                + "    public NoId() {}\n"
                                + "}\n"),
                classes, Arrays.asList(testClassesDir()));
        ProcessorContext ctx = runProcessor(classes);
        assertTrue("expected validation error when @Id is missing", ctx.hasErrors());
    }

    @Test
    public void rejectsAFlavourValueItDoesNotUnderstand() throws Exception {
        // "true".equalsIgnoreCase(v) reads EVERY other spelling as false, so a
        // typo silently selected the client flavour and skipped the
        // both-runtimes guard -- a green build and a packaged server with none
        // of its backend registrations.
        String previous = System.getProperty("cn1.backendOrm");
        System.setProperty("cn1.backendOrm", "ture");
        try {
            File classes = tmp.newFolder("classes");
            JavaSourceCompiler.compile(
                    JavaSourceCompiler.singleSource("com.example.Typo",
                            "package com.example;\n"
                                    + "import com.codename1.annotations.*; import com.codename1.annotations.db.*;\n"
                                    + "@Entity public class Typo {\n"
                                    + "    @Id public long id;\n"
                                    + "    public Typo() {}\n"
                                    + "}\n"),
                    classes, Arrays.asList(testClassesDir()));
            ProcessorContext ctx = runProcessor(classes);
            assertTrue("a flavour value that is neither true nor false must be refused",
                    ctx.hasErrors());
        } finally {
            if (previous == null) {
                System.clearProperty("cn1.backendOrm");
            } else {
                System.setProperty("cn1.backendOrm", previous);
            }
        }
    }

    @Test
    public void acceptsBothSpellingsOfTheFlavour() throws Exception {
        // THE CONTROL: the refusal above must not be "anything set is refused".
        String previous = System.getProperty("cn1.backendOrm");
        try {
            String[] values = new String[] {"true", "false", "TRUE", "False"};
            for (int iter = 0; iter < values.length; iter++) {
                String value = values[iter];
                System.setProperty("cn1.backendOrm", value);
                // Numbered, not named after the value: "true" and "TRUE" are the
                // same folder on a case-insensitive filesystem, which is most of
                // the machines this runs on.
                File classes = tmp.newFolder("classes-" + iter);
                JavaSourceCompiler.compile(
                        JavaSourceCompiler.singleSource("com.example.Fine",
                                "package com.example;\n"
                                        + "import com.codename1.annotations.*; import com.codename1.annotations.db.*;\n"
                                        + "@Entity public class Fine {\n"
                                        + "    @Id public long id;\n"
                                        + "    public Fine() {}\n"
                                        + "}\n"),
                        classes, Arrays.asList(testClassesDir()));
                ProcessorContext ctx = runProcessor(classes);
                assertFalse("-Dcn1.backendOrm=" + value + " is a value this accepts",
                        ctx.hasErrors());
            }
        } finally {
            if (previous == null) {
                System.clearProperty("cn1.backendOrm");
            } else {
                System.setProperty("cn1.backendOrm", previous);
            }
        }
    }

    @Test
    public void rejectsANestedEntity() throws Exception {
        // A public static member class can have a public no-arg constructor, so
        // this used to be ACCEPTED and then generated a dao naming the entity by
        // its binary name, com.example.Outer$Nested, which javac reads as a
        // top-level identifier and cannot resolve. The generated source did not
        // compile, for a class the processor had already approved.
        File classes = tmp.newFolder("classes");
        JavaSourceCompiler.compile(
                JavaSourceCompiler.singleSource("com.example.Outer",
                        "package com.example;\n"
                                + "import com.codename1.annotations.*; import com.codename1.annotations.db.*;\n"
                                + "public class Outer {\n"
                                + "    @Entity public static class Nested {\n"
                                + "        @Id public long id;\n"
                                + "        public String label;\n"
                                + "        public Nested() {}\n"
                                + "    }\n"
                                + "}\n"),
                classes, Arrays.asList(testClassesDir()));
        ProcessorContext ctx = runProcessor(classes);
        assertTrue("a nested @Entity must be refused rather than generated for",
                ctx.hasErrors());
    }

    @Test
    public void acceptsATopLevelEntityWithADollarInItsName() throws Exception {
        // THE CONTROL, and it is not pedantry: a dollar is legal in a top-level
        // class name, so a refusal that keyed off the "$" in the binary name
        // would reject this one too. The nesting test has to come from the
        // InnerClasses attribute, which is what getSourceName reads.
        File classes = tmp.newFolder("classes");
        JavaSourceCompiler.compile(
                JavaSourceCompiler.singleSource("com.example.Od$d",
                        "package com.example;\n"
                                + "import com.codename1.annotations.*; import com.codename1.annotations.db.*;\n"
                                + "@Entity public class Od$d {\n"
                                + "    @Id public long id;\n"
                                + "    public String label;\n"
                                + "    public Od$d() {}\n"
                                + "}\n"),
                classes, Arrays.asList(testClassesDir()));
        ProcessorContext ctx = runProcessor(classes);
        assertFalse("a top-level name containing a dollar is not a nested class",
                ctx.hasErrors());
    }

    @Test
    public void rejectsEntityWithRelationshipField() throws Exception {
        File classes = tmp.newFolder("classes");
        JavaSourceCompiler.compile(
                JavaSourceCompiler.singleSource("com.example.Order",
                        "package com.example;\n"
                                + "import com.codename1.annotations.*; import com.codename1.annotations.db.*;\n"
                                + "@Entity public class Order {\n"
                                + "    @Id public long id;\n"
                                + "    public java.util.List<String> tags;\n"
                                + "    public Order() {}\n"
                                + "}\n"),
                classes, Arrays.asList(testClassesDir()));
        ProcessorContext ctx = runProcessor(classes);
        assertTrue("expected validation error on relationship field", ctx.hasErrors());
    }

    @Test
    public void generatesAServerSideDaoWhenTheModuleIsABackendOne() throws Exception {
        // The SAME entity source as the client case. That is the whole claim of
        // sharing the annotations: one class, and the module it is compiled in
        // decides which database it is stored in.
        File classes = compileFixture(
                "com.example.Note",
                "package com.example;\n"
                        + "import com.codename1.annotations.*; import com.codename1.annotations.db.*;\n"
                        + "@Entity(table=\"notes\")\n"
                        + "public class Note {\n"
                        + "    @Id public long id;\n"
                        + "    @Column(nullable=false) public String title;\n"
                        + "    public Integer views;\n"
                        + "    public boolean pinned;\n"
                        + "    public java.util.Date created;\n"
                        + "    @DbTransient public String cache;\n"
                        + "    public Note() {}\n"
                        + "}\n");
        ProcessorContext ctx = runProcessor(classes, backendClasspath());
        assertFalse("the backend flavour reported errors: " + ctx.getErrors(), ctx.hasErrors());

        // The names are NOT the client's, deliberately: a shared module's jar can
        // carry the client dao for this very class, and both have to be able to
        // sit on one classpath.
        File dao = new File(classes, "com/example/NoteCn1BackendDao.class");
        assertTrue("generated server-side dao should exist: " + dao, dao.exists());
        assertTrue("the client dao must NOT be generated in a backend module",
                !new File(classes, "com/example/NoteCn1Dao.class").exists());
        assertTrue("BackendDaoBootstrap should exist",
                new File(classes, "cn1app/BackendDaoBootstrap.class").exists());
        assertFalse("the client bootstrap must not be generated in a backend module",
                new File(classes, "cn1app/DaoBootstrap.class").exists());

        Shape shape = readShape(dao);
        assertTrue("a server-side dao is an EntityDefinition, which is what carries the "
                        + "column descriptions the runtime builds statements from",
                shape.superName.equals("com/codename1/backend/orm/EntityDefinition"));
        // No SQL in the generated class: the statements are the runtime's, built
        // per dialect, which is what lets ONE generated dao serve SQLite,
        // PostgreSQL and MySQL.
        assertTrue(shape.methodNames.contains("columns"));
        assertTrue(shape.methodNames.contains("get"));
        assertTrue(shape.methodNames.contains("set"));
        assertTrue(shape.methodNames.contains("newInstance"));
        assertTrue(shape.methodNames.contains("table"));
    }

    @Test
    public void refusesToGenerateOverAClassTheProjectAlreadyHas() throws Exception {
        // The generated dao lands in the same output directory under a name
        // derived from the developer's entity, in the developer's own package.
        // javac never sees the two as duplicates -- the existing one is a
        // classpath class, not a second source -- so without this the
        // application class is simply overwritten and everything compiles.
        File classes = compileFixture(
                "com.example.Memo",
                "package com.example;\n"
                        + "import com.codename1.annotations.*; import com.codename1.annotations.db.*;\n"
                        + "@Entity public class Memo {\n"
                        + "    @Id public long id;\n"
                        + "    public String title;\n"
                        + "    public Memo() {}\n"
                        + "}\n");
        // The collision, compiled into the same output directory the way the
        // developer's own build would have put it there.
        compileInto(classes, "com.example.MemoCn1BackendDao",
                "package com.example;\n"
                        + "public class MemoCn1BackendDao {\n"
                        + "    public String mine() { return \"application code\"; }\n"
                        + "}\n");
        ProcessorContext ctx = runProcessor(classes, backendClasspath());
        assertTrue("a name the project already uses should be refused", ctx.hasErrors());
        assertTrue("the message should name the class: " + ctx.getErrors(),
                ctx.getErrors().toString().indexOf("MemoCn1BackendDao") >= 0);
    }

    @Test
    public void generatesTwiceWithoutReportingItsOwnOutputAsACollision() throws Exception {
        // The other half, and the one that broke @RestController before it: an
        // incremental build runs process-classes again without a clean and finds
        // the dao written on the first pass. Generated sources carry @Generated
        // so that one is recognised as ours; a real collision has no marker.
        File classes = compileFixture(
                "com.example.Card",
                "package com.example;\n"
                        + "import com.codename1.annotations.*; import com.codename1.annotations.db.*;\n"
                        + "@Entity public class Card {\n"
                        + "    @Id public long id;\n"
                        + "    public String title;\n"
                        + "    public Card() {}\n"
                        + "}\n");
        ProcessorContext first = runProcessor(classes, backendClasspath());
        assertFalse("the first pass should not have reported errors: " + first.getErrors(),
                first.hasErrors());
        assertTrue("the first pass should have generated the dao",
                new File(classes, "com/example/CardCn1BackendDao.class").exists());
        ProcessorContext second = runProcessor(classes, backendClasspath());
        assertFalse("a second pass must not report its own output as a collision: "
                + second.getErrors(), second.hasErrors());
    }

    @Test
    public void refusesANullableColumnOnAPrimitiveField() throws Exception {
        // A primitive has no null to read, so the two cannot both be true. Said
        // at build time rather than at the first row that happens to be null.
        File classes = compileFixture(
                "com.example.Gauge",
                "package com.example;\n"
                        + "import com.codename1.annotations.*; import com.codename1.annotations.db.*;\n"
                        + "@Entity public class Gauge {\n"
                        + "    @Id public long id;\n"
                        + "    @Column(nullable=true) public int reading;\n"
                        + "    public Gauge() {}\n"
                        + "}\n");
        ProcessorContext ctx = runProcessor(classes, backendClasspath());
        assertTrue("nullable=true on a primitive should be refused", ctx.hasErrors());
        assertTrue("the message should name the field: " + ctx.getErrors(),
                ctx.getErrors().toString().indexOf("reading") >= 0);
    }

    @Test
    public void removesTheBootstrapWhenTheLastEntityGoesAway() throws Exception {
        // The generated entry point asks whether the bootstrap FILE exists --
        // deliberately, because entities can come from a jar and then the file
        // is the only answer. So a bootstrap left behind by the previous run
        // made the server register definitions for entities that are gone:
        // reopening the datasource, recreating tables the developer removed, or
        // failing against fields that no longer exist, with mvn clean as the
        // only cure.
        File classes = compileFixture(
                "com.example.Draft",
                "package com.example;\n"
                        + "import com.codename1.annotations.*; import com.codename1.annotations.db.*;\n"
                        + "@Entity public class Draft {\n"
                        + "    @Id public long id;\n"
                        + "    public String title;\n"
                        + "    public Draft() {}\n"
                        + "}\n");
        ProcessorContext first = runProcessor(classes, backendClasspath());
        assertFalse("the first pass should not have reported errors: " + first.getErrors(),
                first.hasErrors());
        File bootstrap = new File(classes, "cn1app/BackendDaoBootstrap.class");
        assertTrue("the first pass should have generated the bootstrap", bootstrap.exists());

        // The SAME class without the annotation, compiled over the first one --
        // which is what an incremental build sees after the developer removes it.
        compileInto(classes, "com.example.Draft",
                "package com.example;\n"
                        + "public class Draft {\n"
                        + "    public long id;\n"
                        + "    public String title;\n"
                        + "    public Draft() {}\n"
                        + "}\n");
        ProcessorContext second = runProcessor(classes, backendClasspath());
        assertFalse("the second pass should not have reported errors: " + second.getErrors(),
                second.hasErrors());
        assertFalse("the stale bootstrap should have been removed", bootstrap.exists());
    }

    @Test
    public void doesNotResurrectAnOrphanThroughTheModulesOwnOutput() throws Exception {
        // THE REAL MOJO CLASSPATH. ProcessAnnotationsMojo passes
        // MavenProject.getCompileClasspathElements(), and Maven puts the module's
        // OWN target/classes first in it. The dependency scan then re-reads the
        // directory the module pass just walked -- with fromThisModule false,
        // which is what turns the backing-source check off -- so a class whose
        // .java is gone, skipped moments earlier as an orphan, came back as
        // somebody else's entity and its bootstrap with it.
        //
        // TWO things every other test here leaves out, and it needs both. They
        // pass only the backend jar, so the module's own output is never on the
        // classpath; and they pass NO compile source roots, which makes
        // hasBackingSource return true for everything, so the orphan skip this
        // is about never runs at all.
        File sourceRoot = tmp.newFolder();
        File pkgDir = new File(sourceRoot, "com/example");
        assertTrue("could not create the source package", pkgDir.mkdirs());
        File source = new File(pkgDir, "Ledger.java");
        String entity = "package com.example;\n"
                + "import com.codename1.annotations.*; import com.codename1.annotations.db.*;\n"
                + "@Entity public class Ledger {\n"
                + "    @Id public long id;\n"
                + "    public String memo;\n"
                + "    public Ledger() {}\n"
                + "}\n";
        writeFile(source, entity);
        File classes = compileFixture("com.example.Ledger", entity);

        List<String> withOwnOutput = new ArrayList<String>();
        withOwnOutput.add(classes.getAbsolutePath());
        withOwnOutput.addAll(backendClasspath());
        List<String> roots = Collections.singletonList(sourceRoot.getAbsolutePath());

        ProcessorContext first = runProcessor(classes, withOwnOutput, roots);
        assertFalse("the first pass should not have reported errors: " + first.getErrors(),
                first.hasErrors());
        File bootstrap = new File(classes, "cn1app/BackendDaoBootstrap.class");
        assertTrue("the first pass should have generated the bootstrap", bootstrap.exists());

        // THE SOURCE GOES, THE CLASS FILE STAYS -- still carrying @Entity, which
        // is what an incremental build leaves after a delete or a rename. This is
        // the orphan, and it is the case removing the annotation does NOT cover.
        assertTrue("could not delete the source", source.delete());
        ProcessorContext second = runProcessor(classes, withOwnOutput, roots);
        assertFalse("the second pass should not have reported errors: " + second.getErrors(),
                second.hasErrors());
        assertFalse("the orphan was re-accepted through the module's own output "
                + "being scanned as a dependency", bootstrap.exists());
    }

    @Test
    public void refusesAnExplicitTypeOnACharField() throws Exception {
        // A char is stored as its UTF-16 code unit in an integer column, so 'x'
        // binds as 120. Declared onto CHAR(1) -- the natural way to meet an
        // existing schema -- PostgreSQL refuses 120 as too long and MySQL
        // truncates it: the write and the declaration disagree. Refused rather
        // than guessed at, because deciding whether an arbitrary type string is
        // textual means parsing whatever three dialects accept.
        File classes = compileFixture(
                "com.example.Grade",
                "package com.example;\n"
                        + "import com.codename1.annotations.*; import com.codename1.annotations.db.*;\n"
                        + "@Entity public class Grade {\n"
                        + "    @Id public long id;\n"
                        + "    @Column(type=\"CHAR(1)\") public char letter;\n"
                        + "    public Grade() {}\n"
                        + "}\n");
        ProcessorContext ctx = runProcessor(classes, backendClasspath());
        assertTrue("a text type on a char field should be refused", ctx.hasErrors());
        assertTrue("the message should name the type: " + ctx.getErrors(),
                ctx.getErrors().toString().indexOf("CHAR(1)") >= 0);
    }

    @Test
    public void keepsACharFieldWithNoDeclaredType() throws Exception {
        // The other side: without a declared type the dialect chooses an integer
        // column and the code-unit mapping fits, so this must keep building.
        File classes = compileFixture(
                "com.example.Mark",
                "package com.example;\n"
                        + "import com.codename1.annotations.*; import com.codename1.annotations.db.*;\n"
                        + "@Entity public class Mark {\n"
                        + "    @Id public long id;\n"
                        + "    public char letter;\n"
                        + "    public Character optional;\n"
                        + "    public Mark() {}\n"
                        + "}\n");
        ProcessorContext ctx = runProcessor(classes, backendClasspath());
        assertFalse("a char with no declared type is fine: " + ctx.getErrors(),
                ctx.hasErrors());
    }

    @Test
    public void refusesAnIdentifierNoEngineStoresWhole() throws Exception {
        // Measured with a 70-character name: SQLite accepts it, PostgreSQL
        // accepts it and TRUNCATES to 63 bytes, MySQL refuses it. The
        // truncation is the dangerous one -- two names differing only past the
        // cut become one table and nothing reports it -- so the tightest limit
        // is the limit, and it is said at build time rather than at the first
        // CREATE TABLE in production.
        StringBuilder longName = new StringBuilder("t_");
        while (longName.length() < 70) {
            longName.append('x');
        }
        File classes = compileFixture(
                "com.example.Wide",
                "package com.example;\n"
                        + "import com.codename1.annotations.*; import com.codename1.annotations.db.*;\n"
                        + "@Entity(table=\"" + longName + "\")\n"
                        + "public class Wide {\n"
                        + "    @Id public long id;\n"
                        + "    public Wide() {}\n"
                        + "}\n");
        ProcessorContext ctx = runProcessor(classes, backendClasspath());
        assertTrue("a table name past every engine's limit should be refused",
                ctx.hasErrors());
        assertTrue("the message should give the length: " + ctx.getErrors(),
                ctx.getErrors().toString().indexOf("70 bytes") >= 0);
    }

    @Test
    public void refusesAnOverLongColumnName() throws Exception {
        StringBuilder longName = new StringBuilder("c_");
        while (longName.length() < 70) {
            longName.append('y');
        }
        File classes = compileFixture(
                "com.example.WideColumn",
                "package com.example;\n"
                        + "import com.codename1.annotations.*; import com.codename1.annotations.db.*;\n"
                        + "@Entity public class WideColumn {\n"
                        + "    @Id public long id;\n"
                        + "    @Column(name=\"" + longName + "\") public String v;\n"
                        + "    public WideColumn() {}\n"
                        + "}\n");
        ProcessorContext ctx = runProcessor(classes, backendClasspath());
        assertTrue("a column name past every engine's limit should be refused",
                ctx.hasErrors());
    }

    @Test
    public void keepsAnIdentifierThatFits() throws Exception {
        // The boundary, so the check cannot pass by refusing everything: 63
        // bytes is the limit and must still build.
        StringBuilder atLimit = new StringBuilder("t_");
        while (atLimit.length() < 63) {
            atLimit.append('z');
        }
        File classes = compileFixture(
                "com.example.Fits",
                "package com.example;\n"
                        + "import com.codename1.annotations.*; import com.codename1.annotations.db.*;\n"
                        + "@Entity(table=\"" + atLimit + "\")\n"
                        + "public class Fits {\n"
                        + "    @Id public long id;\n"
                        + "    public Fits() {}\n"
                        + "}\n");
        ProcessorContext ctx = runProcessor(classes, backendClasspath());
        assertFalse("63 bytes fits and must still build: " + ctx.getErrors(),
                ctx.hasErrors());
    }

    @Test
    public void refusesAnExplicitTypeOnAGeneratedKey() throws Exception {
        // A generated key's declaration is one indivisible form per engine --
        // SQLite's AUTOINCREMENT is legal only after the exact words INTEGER
        // PRIMARY KEY -- so there is nowhere to put BIGINT UNSIGNED. It used to
        // be discarded in silence, which made @Column(type) mean what it says on
        // every column but this one.
        File classes = compileFixture(
                "com.example.Invoice",
                "package com.example;\n"
                        + "import com.codename1.annotations.*; import com.codename1.annotations.db.*;\n"
                        + "@Entity public class Invoice {\n"
                        + "    @Id @Column(type=\"BIGINT UNSIGNED\") public long id;\n"
                        + "    public Invoice() {}\n"
                        + "}\n");
        ProcessorContext ctx = runProcessor(classes, backendClasspath());
        assertTrue("an explicit type on a generated key should be refused", ctx.hasErrors());
        assertTrue("the message should name the type: " + ctx.getErrors(),
                ctx.getErrors().toString().indexOf("BIGINT UNSIGNED") >= 0);
    }

    @Test
    public void keepsAnExplicitTypeOnAnAssignedKey() throws Exception {
        // The other side: with the application assigning the key there is no
        // engine-specific syntax to agree with, so the declared type is written
        // through and this must keep building.
        File classes = compileFixture(
                "com.example.Voucher",
                "package com.example;\n"
                        + "import com.codename1.annotations.*; import com.codename1.annotations.db.*;\n"
                        + "@Entity public class Voucher {\n"
                        + "    @Id(autoIncrement=false) @Column(type=\"CHAR(36)\")\n"
                        + "    public String code;\n"
                        + "    public Voucher() {}\n"
                        + "}\n");
        ProcessorContext ctx = runProcessor(classes, backendClasspath());
        assertFalse("an assigned key may declare its type: " + ctx.getErrors(),
                ctx.hasErrors());
    }

    @Test
    public void refusesAGeneratedStringKeyOnTheServer() throws Exception {
        // No engine generates a string key: SQLite's AUTOINCREMENT is legal only
        // after INTEGER PRIMARY KEY and the other two count. Caught here rather
        // than at start-up, where the message is the server's own syntax error.
        File classes = compileFixture(
                "com.example.Session",
                "package com.example;\n"
                        + "import com.codename1.annotations.*; import com.codename1.annotations.db.*;\n"
                        + "@Entity public class Session {\n"
                        + "    @Id public String token;\n"
                        + "    public Session() {}\n"
                        + "}\n");
        ProcessorContext ctx = runProcessor(classes, backendClasspath());
        assertTrue("a generated String key should be refused", ctx.hasErrors());
    }

    @Test
    public void managedClientMappingsRejectUnsupportedIdentityTypes() throws Exception {
        for(String key:Arrays.asList("boolean","Boolean","byte[]","byte","Byte","short","Short","char","Character","float","Float","double","Double","java.util.Date","String")) {
            for(String generated:Arrays.asList("","@GeneratedValue(strategy=GenerationType.IDENTITY)")) {
                File classes=compileFixture("managedkey.Entry","package managedkey; import com.codename1.annotations.*; import com.codename1.annotations.db.*; @Entity public class Entry { @Id "+generated+" public "+key+" id; @Version public long version; }");
                ProcessorContext ctx=runProcessor(classes);assertTrue("Managed identity type must be rejected: "+key+" "+generated,ctx.hasErrors());assertTrue(ctx.getErrors().toString(),ctx.getErrors().toString().contains("Identity generation requires"));
            }
        }
        for(boolean hierarchy:new boolean[]{false,true}) {
            File classes=tmp.newFolder();Map<String,String> sources=new java.util.LinkedHashMap<String,String>();String imports="package managedkey; import com.codename1.annotations.*; import com.codename1.annotations.db.*; ";
            sources.put("managedkey.Root",imports+"@Entity "+(hierarchy?"@Inheritance":"")+" public class Root { @Id public boolean id; "+(hierarchy?"":"@ManyToOne public Target target;")+" }");
            sources.put("managedkey.Target",imports+"@Entity public class Target "+(hierarchy?"extends Root":"")+" { "+(hierarchy?"":"@Id public long id;")+" }");
            JavaSourceCompiler.compile(sources,classes,Arrays.asList(testClassesDir()));ProcessorContext ctx=runProcessor(classes);assertTrue(ctx.hasErrors());assertTrue(ctx.getErrors().toString(),ctx.getErrors().toString().contains("Identity generation requires"));
        }
    }

    @Test
    public void supportedClientIdentityTypesAndAssignedKeysRemainUsable() throws Exception {
        for(String key:Arrays.asList("int","Integer","long","Long","IntProperty","LongProperty","String")) {
            boolean property=key.endsWith("Property"),assigned=key.equals("String");String declaration=property?"public final "+key+"<Entry> id=new "+key+"<Entry>(\"id\");":"public "+key+" id;";
            File classes=compileFixture("goodmanagedkey.Entry","package goodmanagedkey; import com.codename1.annotations.*; import com.codename1.annotations.db.*; import com.codename1.properties.*; @Entity(table=\"good_managed_key\") public class Entry "+(property?"implements PropertyBusinessObject":"")+" { @Id(autoIncrement="+(!assigned)+") "+declaration+" @Version public long version; "+(property?"private final PropertyIndex index=new PropertyIndex(this,\"Entry\",id);public PropertyIndex getPropertyIndex(){return index;}":"")+" }");
            ProcessorContext ctx=runProcessor(classes);assertFalse(key+": "+ctx.getErrors(),ctx.hasErrors());
            try(java.net.URLClassLoader loader=new java.net.URLClassLoader(new URL[]{classes.toURI().toURL()},getClass().getClassLoader())) {
                Class type=loader.loadClass("goodmanagedkey.Entry");com.codename1.impl.orm.EntityModel model=(com.codename1.impl.orm.EntityModel)loader.loadClass("goodmanagedkey.EntryCn1Model").newInstance();Map<String,com.codename1.impl.orm.EntityModel<?>> models=new java.util.LinkedHashMap<String,com.codename1.impl.orm.EntityModel<?>>();models.put(type.getName(),model);
                com.codename1.backend.Database db=com.codename1.backend.Database.open(":memory:");com.codename1.orm.session.Session session=new com.codename1.impl.orm.SessionImpl(new com.codename1.impl.orm.BackendSqlAccess(null,db,db.dialect()),models);
                try { session.createTables();session.beginTransaction();Object first=type.newInstance(),second=type.newInstance();if(assigned) { type.getField("id").set(first,"first");type.getField("id").set(second,"second"); }session.persist(first);session.persist(second);session.commitTransaction();Object firstId=model.identifier(first),secondId=model.identifier(second);assertFalse(firstId.equals(secondId));org.junit.Assert.assertSame(first,session.find(type,firstId));org.junit.Assert.assertSame(second,session.find(type,secondId));session.clear();org.junit.Assert.assertNotNull(session.find(type,firstId));org.junit.Assert.assertNotNull(session.find(type,secondId)); } finally { session.close();db.close(); }
            }
        }
        // The new managed-key check does not change legacy client DAO validation.
        for(String key:Arrays.asList("boolean","String")) {
            File classes=compileFixture("legacykey.Entry","package legacykey; import com.codename1.annotations.*; @Entity public class Entry { @Id public "+key+" id; }");ProcessorContext ctx=runProcessor(classes);assertFalse(ctx.getErrors().toString(),ctx.hasErrors());
        }
    }

    @Test
    public void refusesAGeneratedKeyNoDatabaseCanGenerate() throws Exception {
        // Every one of these fails somewhere the build cannot see: a byte[] key
        // commits the insert and then throws reading the generated Long back, and
        // a boolean key turns every generated value into true -- so the first
        // row's id is 1 and every later update and delete targets it.
        // byte and short are integers and were accepted by the first version of
        // this check, but a generated key leaves their range after 127 and
        // 32,767 rows and the setter then narrows it to a negative number.
        String[] fields = {"public byte[] id;", "public boolean id;", "public double id;",
                "public java.util.Date id;", "public byte id;", "public short id;",
                "public Short id;"};
        for (String field : fields) {
            File classes = compileFixture(
                    "com.example.Bad",
                    "package com.example;\n"
                            + "import com.codename1.annotations.*; import com.codename1.annotations.db.*;\n"
                            + "@Entity public class Bad {\n"
                            + "    @Id " + field + "\n"
                            + "    public Bad() {}\n"
                            + "}\n");
            ProcessorContext ctx = runProcessor(classes, backendClasspath());
            assertTrue("a generated key of type " + field + " should be refused",
                    ctx.hasErrors());
        }
        // And the types a database really does generate are accepted.
        String[] good = {"public long id;", "public int id;", "public Long id;"};
        for (String field : good) {
            File classes = compileFixture(
                    "com.example.Good",
                    "package com.example;\n"
                            + "import com.codename1.annotations.*; import com.codename1.annotations.db.*;\n"
                            + "@Entity public class Good {\n"
                            + "    @Id " + field + "\n"
                            + "    public Good() {}\n"
                            + "}\n");
            ProcessorContext ctx = runProcessor(classes, backendClasspath());
            assertFalse("a generated key of type " + field + " should be accepted: "
                    + ctx.getErrors(), ctx.hasErrors());
        }
    }

    @Test
    public void refusesTwoFieldsMappedToOneColumn() throws Exception {
        // Every generated statement would name the column twice: the CREATE
        // TABLE is refused for a duplicate column, and against a schema the ORM
        // did not create, a read loads the same value into both fields and a
        // write stores whichever the generated order put last. Caught at build
        // time, where both field names can be said out loud.
        File classes = compileFixture(
                "com.example.Clash",
                "package com.example;\n"
                        + "import com.codename1.annotations.*; import com.codename1.annotations.db.*;\n"
                        + "@Entity public class Clash {\n"
                        + "    @Id public long id;\n"
                        + "    @Column(name=\"label\") public String name;\n"
                        + "    @Column(name=\"label\") public String title;\n"
                        + "    public Clash() {}\n"
                        + "}\n");
        ProcessorContext ctx = runProcessor(classes, backendClasspath());
        assertTrue("two fields on one column should be refused", ctx.hasErrors());
        // And the same mapping differing only in CASE, because SQLite and MySQL
        // read those as one column even quoted while PostgreSQL keeps them
        // apart: a mapping only one of the three accepts is not portable.
        File folded = compileFixture(
                "com.example.Folded",
                "package com.example;\n"
                        + "import com.codename1.annotations.*; import com.codename1.annotations.db.*;\n"
                        + "@Entity public class Folded {\n"
                        + "    @Id public long id;\n"
                        + "    @Column(name=\"label\") public String name;\n"
                        + "    @Column(name=\"LABEL\") public String title;\n"
                        + "    public Folded() {}\n"
                        + "}\n");
        assertTrue("a case-folded duplicate should be refused too",
                runProcessor(folded, backendClasspath()).hasErrors());
        String reported = String.valueOf(ctx.getErrors());
        assertTrue(reported, reported.contains("label"));
        assertTrue(reported, reported.contains("name"));
        assertTrue(reported, reported.contains("title"));
    }

    @Test
    public void dependencyRepositoriesAreRegisteredByTheApplicationBootstrap() throws Exception {
        for (boolean backend : new boolean[]{false,true}) {
            for (boolean archive : new boolean[]{false,true}) {
                File library=tmp.newFolder();
                Map<String,String> sources=new java.util.LinkedHashMap<String,String>();
                sources.put("dependency.Entry","package dependency; @com.codename1.annotations.Entity(table=\"dependency_repository_entry\") public class Entry { @com.codename1.annotations.Id public long id; public String name; }");
                sources.put("dependency.Entries","package dependency; import com.codename1.orm.repository.*; @Repository(entity=Entry.class,key=Long.class) public interface Entries extends CrudRepository<Entry,Long> { long countByName(String name); }");
                JavaSourceCompiler.compile(sources,library,Arrays.asList(testClassesDir()));
                ProcessorContext lib=runProcessor(library,backend?backendClasspath():Collections.<String>emptyList());
                assertFalse(lib.getErrors().toString(),lib.hasErrors());
                File dependency=library;
                if (archive) {
                    dependency=tmp.newFile("repositories-"+backend+".jar");
                    try (java.util.jar.JarOutputStream out=new java.util.jar.JarOutputStream(new java.io.FileOutputStream(dependency));
                            java.util.stream.Stream<java.nio.file.Path> files=Files.walk(library.toPath())) {
                        for (java.nio.file.Path file : (Iterable<java.nio.file.Path>)files.filter(Files::isRegularFile)::iterator) {
                            addJarClass(out,library.toPath().relativize(file).toString().replace(File.separatorChar,'/'),file.toFile());
                        }
                    }
                }
                File app=tmp.newFolder();
                sources.clear();
                sources.put("consumer.Caller","package consumer; public class Caller { public static void run(com.codename1.orm.session.Session s) { dependency.Entries entries=com.codename1.orm.repository.Repositories.create(dependency.Entries.class,s); s.createTables(); s.beginTransaction(); dependency.Entry e=new dependency.Entry();e.name=\"shared\";entries.insert(e);s.commitTransaction(); if(entries.countByName(\"shared\")!=1 || entries.findById(e.id)!=e) throw new AssertionError(); } }");
                JavaSourceCompiler.compile(sources,app,Arrays.asList(dependency,testClassesDir()));
                List<String> cp=new ArrayList<String>(backend?backendClasspath():Collections.<String>emptyList());cp.add(dependency.getAbsolutePath());
                for (int pass=0;pass<2;pass++) {
                    ProcessorContext ctx=runProcessor(app,cp);
                    assertFalse(ctx.getErrors().toString(),ctx.hasErrors());
                }
                try (java.net.URLClassLoader loader=new java.net.URLClassLoader(new URL[]{app.toURI().toURL(),dependency.toURI().toURL()},getClass().getClassLoader())) {
                    loader.loadClass(backend?"cn1app.BackendDaoBootstrap":"cn1app.DaoBootstrap").newInstance();
                    com.codename1.backend.orm.EntityManager server=backend?com.codename1.backend.orm.EntityManager.open(com.codename1.backend.Database.open(":memory:")):null;
                    com.codename1.orm.EntityManager client=backend?null:com.codename1.orm.EntityManager.open(new com.codename1.impl.javase.SEDatabase(java.sql.DriverManager.getConnection("jdbc:sqlite::memory:")));
                    com.codename1.orm.session.Session session=backend?server.openSession():client.openSession();
                    try { loader.loadClass("consumer.Caller").getMethod("run",com.codename1.orm.session.Session.class).invoke(null,session); }
                    finally { session.close();if(server!=null)server.close();if(client!=null)client.close(); }
                }
            }
        }
    }

    @Test
    public void generatesForAnEntityThatLivesInADependency() throws Exception {
        // The entity in a module BOTH halves of the application depend on, which
        // is where a shared one belongs -- and then the backend module's own
        // compiled classes hold no @Entity at all. Without the classpath scan the
        // server gets no dao and fails on its first query.
        File shared = compileFixture(
                "com.example.Shared",
                "package com.example;\n"
                        + "import com.codename1.annotations.*; import com.codename1.annotations.db.*;\n"
                        + "@Entity public class Shared {\n"
                        + "    @Id public long id;\n"
                        + "    public String name;\n"
                        + "    public Shared() {}\n"
                        + "}\n");
        File moduleClasses = tmp.newFolder("module");
        List<String> classpath = new ArrayList<String>(backendClasspath());
        classpath.add(shared.getAbsolutePath());
        ProcessorContext ctx = runProcessor(moduleClasses, classpath);
        assertFalse("errors: " + ctx.getErrors(), ctx.hasErrors());
        assertTrue("a dao should be generated for an entity read off the classpath",
                new File(moduleClasses, "com/example/SharedCn1BackendDao.class").exists());
    }

    @Test
    public void ignoresVersionedEntitiesInMultiReleaseJars() throws Exception {
        File base = compileFixture("com.example.Shared",
                "package com.example; import com.codename1.annotations.*; import com.codename1.annotations.db.*; "
                + "@Entity public class Shared { @Id public long id; public String name; }");
        File versioned = compileFixture("com.example.Shared",
                "package com.example; import com.codename1.annotations.*; import com.codename1.annotations.db.*; "
                + "@Entity public class Shared { @Id public long id; public String later; }");
        File onlyVersioned = compileFixture("com.example.Later",
                "package com.example; import com.codename1.annotations.*; import com.codename1.annotations.db.*; "
                + "@Entity public class Later { @Id public long id; }");
        File jar = tmp.newFile("multi-release.jar");
        java.util.jar.Manifest manifest = new java.util.jar.Manifest();
        manifest.getMainAttributes().putValue("Manifest-Version", "1.0");
        manifest.getMainAttributes().putValue("Multi-Release", "true");
        try (java.util.jar.JarOutputStream out = new java.util.jar.JarOutputStream(
                new java.io.FileOutputStream(jar), manifest)) {
            // Put the override first so an accidental first-match scan cannot pass.
            addJarClass(out, "META-INF/versions/9/com/example/Shared.class",
                    new File(versioned, "com/example/Shared.class"));
            addJarClass(out, "META-INF/versions/11/com/example/Later.class",
                    new File(onlyVersioned, "com/example/Later.class"));
            addJarClass(out, "com/example/Shared.class",
                    new File(base, "com/example/Shared.class"));
        }
        File module = tmp.newFolder();
        List<String> classpath = new ArrayList<String>(backendClasspath());
        classpath.add(jar.getAbsolutePath());
        ProcessorContext ctx = runProcessor(module, classpath);
        assertFalse("errors: " + ctx.getErrors(), ctx.hasErrors());
        assertTrue(new File(module, "com/example/SharedCn1BackendDao.class").exists());
        assertFalse(new File(module, "com/example/LaterCn1BackendDao.class").exists());
    }

    private static void addJarClass(java.util.jar.JarOutputStream out, String name,
                                   File cls) throws Exception {
        out.putNextEntry(new java.util.jar.JarEntry(name));
        Files.copy(cls.toPath(), out);
        out.closeEntry();
    }

    @Test
    public void theEntryPointCompilesAgainstTheDaosGeneratedBeforeIt() throws Exception {
        // The packaging order, as a test rather than as a convention.
        //
        // cn1:backend-package compiles into its own class tree and generates
        // into it; the entry point it writes references cn1app.BackendDaoBootstrap
        // whenever the module has an @Entity, because that reference is what
        // keeps the generated daos in the binary. Run the controller processor
        // over a tree the entity processor has not touched and its own javac
        // fails on a class that is not there -- which is what native packaging
        // did for every project that had both.
        String entity = "package com.example;\n"
                + "import com.codename1.annotations.*; import com.codename1.annotations.db.*;\n"
                + "@Entity public class Stored {\n"
                + "    @Id public long id;\n"
                + "    public String name;\n"
                + "    public Stored() {}\n"
                + "}\n";
        String controller = "package com.example;\n"
                + "import com.codename1.backend.annotations.*;\n"
                + "@RestController public class Api {\n"
                + "    @GetMapping(\"/healthz\") public String health() { return \"ok\"; }\n"
                + "}\n";

        // Without the entity pass: the entry point cannot compile.
        File alone = tmp.newFolder("without-daos");
        java.util.Map<String, String> sources = new java.util.LinkedHashMap<String, String>();
        sources.put("com.example.Stored", entity);
        sources.put("com.example.Api", controller);
        JavaSourceCompiler.compile(sources, alone, filesOf(backendClasspath()));
        try {
            runControllers(alone, backendClasspath());
            fail("the entry point referenced a bootstrap that was never generated, so its "
                    + "compilation should have failed");
        } catch (ProcessingException expected) {
            assertTrue(expected.getMessage(),
                    expected.getMessage().contains("BackendDaoBootstrap")
                            || expected.getMessage().contains("cannot find symbol"));
        }

        // With it, in the order the packaging goal now uses.
        File together = tmp.newFolder("with-daos");
        JavaSourceCompiler.compile(sources, together, filesOf(backendClasspath()));
        ProcessorContext ctx = runProcessor(together, backendClasspath(), true);
        assertFalse("errors: " + ctx.getErrors(), ctx.hasErrors());
        assertTrue(new File(together, "cn1app/BackendDaoBootstrap.class").exists());
        runControllers(together, backendClasspath());
        assertTrue("the generated entry point should have compiled",
                new File(together, "com/example/BackendApplication.class").exists());
    }

    /** The controller processor alone, over an already-compiled tree. */
    private void runControllers(File classesDir, List<String> compileClasspath) throws Exception {
        Map<String, AnnotatedClass> index = ClassScanner.scan(classesDir);
        RestControllerAnnotationProcessor proc = new RestControllerAnnotationProcessor();
        ProcessorContext ctx = new ProcessorContext(classesDir, tmp.newFolder(),
                index, new SystemStreamLog(), null, null, null,
                Collections.<String>emptyList(), "UTF-8", compileClasspath);
        proc.start(ctx);
        for (AnnotatedClass cls : index.values()) {
            if (!cls.getAllAnnotationDescriptors().isEmpty()) proc.processClass(cls, ctx);
        }
        proc.finish(ctx);
    }

    private static List<File> filesOf(List<String> paths) {
        List<File> out = new ArrayList<File>();
        for (String p : paths) out.add(new File(p));
        return out;
    }

    // ---------------------------------------------------------------
    // Helpers
    // ---------------------------------------------------------------

    private File compileFixture(String fqn, String src) throws Exception {
        // An unnamed folder, so a test that compiles several fixtures gets a
        // fresh one each time rather than "a folder with the path 'classes'
        // already exists".
        File classes = tmp.newFolder();
        JavaSourceCompiler.compile(
                JavaSourceCompiler.singleSource(fqn, src),
                classes,
                Arrays.asList(testClassesDir()));
        return classes;
    }

    /// Compiles one more class into a directory a fixture already occupies, so
    /// the processor meets it exactly as it would meet a class the developer's
    /// own build had put there.
    private void compileInto(File classesDir, String fqn, String src) throws Exception {
        JavaSourceCompiler.compile(
                JavaSourceCompiler.singleSource(fqn, src),
                classesDir,
                Arrays.asList(testClassesDir()));
    }

    private void runProcessorOrFail(File classesDir) throws Exception {
        ProcessorContext ctx = runProcessor(classesDir);
        if (ctx.hasErrors()) {
            StringBuilder sb = new StringBuilder("processor reported errors:\n");
            for (ProcessorContext.ProcessingError e : ctx.getErrors()) sb.append(' ').append(e).append('\n');
            fail(sb.toString());
        }
    }

    private ProcessorContext runProcessor(File classesDir) throws Exception {
        return runProcessor(classesDir, Collections.<String>emptyList());
    }

    /// Where the backend runtime sits, taken from a loaded class rather than
    /// from a path so it follows the test classpath. Its presence is ALSO what
    /// the processor detects the flavour from, so this exercises the detection
    /// rather than forcing it with a system property.
    private static List<String> backendClasspath() throws Exception {
        URL url = com.codename1.backend.Database.class.getProtectionDomain()
                .getCodeSource().getLocation();
        return Collections.singletonList(new File(url.toURI()).getAbsolutePath());
    }

    private ProcessorContext runProcessor(File classesDir, List<String> compileClasspath)
            throws Exception {
        return runProcessor(classesDir, compileClasspath, false);
    }

    /// As below, with compile source roots -- which is what makes
    /// hasBackingSource able to answer at all: an empty list means "cannot
    /// tell", and it keeps every class.
    private ProcessorContext runProcessor(File classesDir, List<String> compileClasspath,
                                          List<String> sourceRoots) throws Exception {
        Map<String, AnnotatedClass> index = ClassScanner.scan(classesDir);
        OrmAnnotationProcessor proc = new OrmAnnotationProcessor();
        ProcessorContext ctx = new ProcessorContext(classesDir, tmp.newFolder(),
                index, new SystemStreamLog(), null, null, null,
                sourceRoots, "UTF-8", compileClasspath);
        proc.start(ctx);
        for (AnnotatedClass cls : index.values()) {
            if (!cls.getAllAnnotationDescriptors().isEmpty()) proc.processClass(cls, ctx);
        }
        proc.finish(ctx);
        return ctx;
    }

    private static void writeFile(File target, String content) throws Exception {
        Files.write(target.toPath(), content.getBytes("UTF-8"));
    }

    private ProcessorContext runProcessor(File classesDir, List<String> compileClasspath,
                                          boolean forceBackend) throws Exception {
        Map<String, AnnotatedClass> index = ClassScanner.scan(classesDir);
        OrmAnnotationProcessor proc = new OrmAnnotationProcessor();
        if (forceBackend) {
            // What BackendPackageMojo does: that build compiles against the
            // JavaAPI with the runtime off the classpath, so detection cannot
            // answer for it.
            proc.setBackendFlavour(true);
        }
        ProcessorContext ctx = new ProcessorContext(classesDir, tmp.newFolder(),
                index, new SystemStreamLog(), null, null, null,
                Collections.<String>emptyList(), "UTF-8", compileClasspath);
        proc.start(ctx);
        for (AnnotatedClass cls : index.values()) {
            if (!cls.getAllAnnotationDescriptors().isEmpty()) proc.processClass(cls, ctx);
        }
        proc.finish(ctx);
        return ctx;
    }

    private static File testClassesDir() throws Exception {
        URL url = OrmAnnotationProcessorTest.class.getProtectionDomain()
                .getCodeSource().getLocation();
        return new File(url.toURI());
    }

    private static Shape readShape(File classFile) throws Exception {
        final Shape shape = new Shape();
        byte[] bytes = Files.readAllBytes(classFile.toPath());
        new ClassReader(bytes).accept(new ClassVisitor(Opcodes.ASM9) {
            @Override
            public void visit(int version, int access, String name, String signature,
                              String superName, String[] interfaces) {
                shape.superName = superName;
                if (interfaces != null) {
                    for (String i : interfaces) shape.interfaces.add(i);
                }
            }

            @Override
            public org.objectweb.asm.MethodVisitor visitMethod(int access, String name,
                                                                String descriptor, String signature,
                                                                String[] exceptions) {
                shape.methodNames.add(name);
                return null;
            }
        }, ClassReader.SKIP_CODE);
        return shape;
    }

    private static final class Shape {
        String superName;
        final Set<String> interfaces = new LinkedHashSet<String>();
        final Set<String> methodNames = new LinkedHashSet<String>();
    }
}
