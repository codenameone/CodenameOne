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
package com.codename1.maven.processors;

import com.codename1.backend.HttpServer;
import com.codename1.build.SystemStreamLog;
import com.codename1.maven.annotations.AnnotatedClass;
import com.codename1.maven.annotations.ClassScanner;
import com.codename1.maven.annotations.JavaSourceCompiler;
import com.codename1.maven.annotations.ProcessorContext;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/// A write reachable from a read-only transaction fails the build.
public class ReadOnlyWriteCheckTest {
    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private static final String PKG = "package com.example;\n"
            + "import com.codename1.backend.annotations.*;\n"
            + "import com.codename1.orm.repository.*;\n";

    private static Map<String, String> base() {
        Map<String, String> s = new LinkedHashMap<String, String>();
        s.put("com.example.Note", "package com.example;\n"
                + "public class Note { public Long id; public String text; }\n");
        s.put("com.example.Notes", PKG
                + "@Repository(entity = Note.class, key = Long.class)\n"
                + "public interface Notes extends CrudRepository<Note, Long> {\n"
                + "    java.util.List<Note> findByText(String t);\n"
                + "}\n");
        s.put("com.example.Writer", PKG + "@Component public class Writer {\n"
                + "    @Transactional public void write() { }\n"
                + "    @Transactional(propagation = Propagation.REQUIRES_NEW) public void audit() { }\n"
                + "    @Transactional(readOnly = true) public int read() { return 1; }\n"
                + "}\n");
        return s;
    }

    private List<ProcessorContext.ProcessingError> check(String service) throws Exception {
        return check(Collections.<String, String>emptyMap(), service);
    }

    private List<ProcessorContext.ProcessingError> check(Map<String, String> extra, String service)
            throws Exception {
        Map<String, String> s = base();
        s.putAll(extra);
        s.put("com.example.Service", PKG + service);
        File classes = tmp.newFolder();
        URL url = HttpServer.class.getProtectionDomain().getCodeSource().getLocation();
        JavaSourceCompiler.compile(s, classes, Arrays.asList(new File(url.toURI())));
        File src = tmp.newFolder();
        for (Map.Entry<String, String> e : s.entrySet()) {
            File f = new File(src, e.getKey().replace('.', '/') + ".java");
            f.getParentFile().mkdirs();
            Files.write(f.toPath(), e.getValue().getBytes(StandardCharsets.UTF_8));
        }
        Map<String, AnnotatedClass> index = ClassScanner.scan(classes);
        ProcessorContext ctx = new ProcessorContext(classes, tmp.newFolder(), index,
                new SystemStreamLog(), tmp.newFolder(), new Properties(), null,
                Collections.singletonList(src.getAbsolutePath()), "UTF-8",
                Collections.<String>emptyList());
        ReadOnlyWriteCheck.run(ctx);
        return ctx.getErrors();
    }

    private void assertFails(String service, String expected) throws Exception {
        String errors = String.valueOf(check(service));
        assertTrue(errors, errors.contains(expected));
        assertTrue(errors, errors.contains("Mark the method read-write"));
    }

    @Test
    public void directReadWriteCallFails() throws Exception {
        assertFails("@Component public class Service {\n"
                + "    @Autowired Writer w;\n"
                + "    @Transactional(readOnly = true) public void get() { w.write(); }\n"
                + "}\n", "Service.get -> Writer.write (read-write @Transactional, REQUIRED)");
    }

    @Test
    public void indirectCallThroughAHelperAndALambdaFails() throws Exception {
        assertFails("@Component public class Service {\n"
                + "    @Autowired Writer w;\n"
                + "    @Transactional(readOnly = true) public void get() { helper(); }\n"
                + "    private void helper() { Runnable r = () -> w.write(); r.run(); }\n"
                + "}\n", "Service.get -> Service.helper -> Service.lambda$helper$0 -> Writer.write");
    }

    @Test
    public void repositorySaveFails() throws Exception {
        assertFails("@Component public class Service {\n"
                + "    @Autowired Notes notes;\n"
                + "    @Transactional(readOnly = true) public void get() { notes.save(new Note()); }\n"
                + "}\n", "Service.get -> Notes.save (repository write)");
    }

    @Test
    public void classLevelReadOnlyCoversPublicMethods() throws Exception {
        assertFails("@Component @Transactional(readOnly = true) public class Service {\n"
                + "    @Autowired Notes notes;\n"
                + "    public void get() { notes.deleteById(1L); }\n"
                + "}\n", "Service.get -> Notes.deleteById (repository write)");
    }

    @Test
    public void legalShapesPass() throws Exception {
        assertEquals(Collections.emptyList(), check("@Component public class Service {\n"
                + "    @Autowired Writer w;\n"
                + "    @Autowired Notes notes;\n"
                + "    @Transactional(readOnly = true) public int get() {\n"
                + "        w.audit(); notes.findByText(\"x\"); notes.findById(1L);\n"
                + "        return w.read();\n"
                + "    }\n"
                + "}\n"));
    }

    @Test
    public void suppressionPasses() throws Exception {
        assertEquals(Collections.emptyList(), check("@Component public class Service {\n"
                + "    @Autowired Writer w;\n"
                + "    @SuppressWarnings(\"" + ReadOnlyWriteCheck.SUPPRESS_KEY + "\")\n"
                + "    @Transactional(readOnly = true) public void get() { w.write(); }\n"
                + "}\n"));
    }

    @Test
    public void aQuoteAsACharacterDoesNotHideTheSuppression() throws Exception {
        assertEquals(Collections.emptyList(), check("@interface Mark { char value(); String note(); }\n"
                + "@Component public class Service {\n"
                + "    @Autowired Writer w;\n"
                + "    @Mark(value = '\"', note = \")\") int count;\n"
                + "    @SuppressWarnings(\"" + ReadOnlyWriteCheck.SUPPRESS_KEY + "\")\n"
                + "    @Transactional(readOnly = true) public void get() { w.write(); }\n"
                + "}\n"));
    }

    @Test
    public void repositoryThroughAnIntermediateInterfaceFails() throws Exception {
        Map<String, String> extra = new LinkedHashMap<String, String>();
        extra.put("com.example.BaseRepo", PKG
                + "public interface BaseRepo<T, K> extends CrudRepository<T, K> { }\n");
        extra.put("com.example.MidRepo", PKG
                + "public interface MidRepo extends BaseRepo<Note, Long> { }\n");
        String errors = String.valueOf(check(extra, "@Component public class Service {\n"
                + "    @Autowired MidRepo notes;\n"
                + "    @Transactional(readOnly = true) public void get() { notes.save(new Note()); }\n"
                + "}\n"));
        assertTrue(errors, errors.contains("MidRepo.save (repository write)"));
    }

    @Test
    public void superclassAnnotationIsNotInheritedAsTheWeaverDoesNot() throws Exception {
        // The weaver reads @Transactional from the method or its declaring class
        // only, so a subclass method of a read-only class runs in no read-only
        // transaction and is no root.
        Map<String, String> extra = new LinkedHashMap<String, String>();
        extra.put("com.example.Base", PKG
                + "@Transactional(readOnly = true) public class Base { }\n");
        assertEquals(Collections.emptyList(), check(extra, "@Component public class Service "
                + "extends Base {\n"
                + "    @Autowired Notes notes;\n"
                + "    public void get() { notes.save(new Note()); }\n"
                + "}\n"));
    }

    @Test
    public void modifyingMethodInheritedFromABaseInterfaceFails() throws Exception {
        Map<String, String> extra = new LinkedHashMap<String, String>();
        extra.put("com.example.BaseRepo", PKG
                + "public interface BaseRepo<T, K> extends CrudRepository<T, K> {\n"
                + "    @Modifying @Query(\"update Note n set n.text = 'x'\") int bump();\n"
                + "}\n");
        extra.put("com.example.MidRepo", PKG
                + "public interface MidRepo extends BaseRepo<Note, Long> { }\n");
        String errors = String.valueOf(check(extra, "@Component public class Service {\n"
                + "    @Autowired MidRepo notes;\n"
                + "    @Transactional(readOnly = true) public void get() { notes.bump(); }\n"
                + "}\n"));
        assertTrue(errors, errors.contains("MidRepo.bump (repository write)"));
    }

    @Test
    public void sessionIncrementFailsAndFlushPasses() throws Exception {
        String errors = String.valueOf(check("@Component public class Service {\n"
                + "    @Autowired com.codename1.orm.session.Session s;\n"
                + "    @Transactional(readOnly = true) public void get() { s.increment(Note.class, 1L, \"id\", 1L); }\n"
                + "    @Transactional(readOnly = true) public void peek() { s.flush(); }\n"
                + "}\n"));
        assertTrue(errors, errors.contains("increment"));
        assertTrue(errors, !errors.contains("flush"));
    }
}
