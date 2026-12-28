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
import com.codename1.backend.test.MockMvc;
import com.codename1.impl.backend.test.TestContext;
import com.codename1.impl.backend.test.TestContexts;
import com.codename1.impl.backend.test.TestEnvironment;
import com.codename1.maven.annotations.AnnotatedClass;
import com.codename1.maven.annotations.ClassScanner;
import com.codename1.maven.annotations.JavaSourceCompiler;
import com.codename1.maven.annotations.ProcessorContext;
import com.codename1.build.BuildFailureException;
import com.codename1.build.SystemStreamLog;
import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.lang.reflect.InvocationTargetException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/// The test pass end to end on the JVM: an application and a `@BackendTest`
/// class compiled, the pass run over them, and the generated context started and
/// used the way the JUnit extension uses it.
public class BackendTestGeneratorTest {
    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private static final String MAIN = "package com.example;\n"
            + "import com.codename1.backend.annotations.*;\n";

    @After
    public void stopTheApplication() {
        TestContexts.shutdown();
    }

    private static Map<String, String> application() {
        Map<String, String> s = new LinkedHashMap<String, String>();
        s.put("com.example.Clock", MAIN + "public interface Clock { long now(); }\n");
        s.put("com.example.SystemClock", MAIN + "@Component public class SystemClock implements Clock {\n"
                + "    public long now() { return System.currentTimeMillis(); }\n}\n");
        s.put("com.example.Greeter", MAIN + "@Component public class Greeter {\n"
                + "    public String greet(String name) { return \"Hello, \" + name; }\n}\n");
        s.put("com.example.Api", MAIN + "@RestController public class Api {\n"
                + "    private final Greeter greeter;\n"
                + "    private final Clock clock;\n"
                + "    public Api(Greeter greeter, Clock clock) { this.greeter = greeter; this.clock = clock; }\n"
                + "    @GetMapping(\"/greet/{name}\") public String greet(@PathVariable(\"name\") String name) {\n"
                + "        return greeter.greet(name);\n    }\n"
                + "    @GetMapping(\"/now\") public String now() { return String.valueOf(clock.now()); }\n"
                + "}\n");
        return s;
    }

    @Test
    public void aGeneratedContextStartsTheApplicationWithTheTestsBeans() throws Exception {
        File classes = mainBuild(application());
        Map<String, String> t = new LinkedHashMap<String, String>();
        t.put("com.example.ApiTest", "package com.example;\n"
                + "import com.codename1.backend.annotations.*;\n"
                + "import com.codename1.backend.test.*;\n"
                + "import static com.codename1.backend.test.MockMvcRequestBuilders.*;\n"
                + "import static com.codename1.backend.test.MockMvcResultMatchers.*;\n"
                + "@BackendTest(properties = \"greeting.mode=test\")\n"
                + "public class ApiTest {\n"
                + "    @Autowired private MockMvc mvc;\n"
                + "    @Autowired private Greeter greeter;\n"
                + "    @LocalServerPort private int port;\n"
                + "    @TestConfiguration\n"
                + "    static class Fakes {\n"
                + "        @Bean @Primary public Clock fixedClock() {\n"
                + "            return new Clock() { public long now() { return 42; } };\n"
                + "        }\n"
                + "    }\n"
                + "    @org.junit.jupiter.api.Test\n"
                + "    void greets() throws Exception {\n"
                + "        mvc.perform(get(\"/greet/{name}\", \"Ada Lovelace\"))\n"
                + "                .andExpect(status().isOk())\n"
                + "                .andExpect(content().string(\"Hello, Ada Lovelace\"));\n"
                + "        mvc.perform(get(\"/now\")).andExpect(content().string(\"42\"));\n"
                + "        mvc.perform(get(\"/missing\")).andExpect(status().isNotFound());\n"
                + "        if (!\"Hello, Bo\".equals(greeter.greet(\"Bo\"))) throw new AssertionError(\"greeter\");\n"
                + "        if (port <= 0) throw new AssertionError(\"port \" + port);\n"
                + "    }\n"
                + "    @org.junit.jupiter.api.Test\n"
                + "    void failsLoudly() throws Exception {\n"
                + "        mvc.perform(get(\"/now\")).andExpect(content().string(\"43\"));\n"
                + "    }\n"
                + "}\n");
        File tests = testBuild(classes, t);
        URLClassLoader loader = new URLClassLoader(new URL[] {tests.toURI().toURL(),
                classes.toURI().toURL()}, getClass().getClassLoader());
        Object context = loader.loadClass("com.example.ApiTestCn1TestContext").newInstance();
        assertTrue(context instanceof TestContext);
        TestEnvironment env = TestContexts.acquire((TestContext) context);
        Object test = loader.loadClass("com.example.ApiTest").newInstance();
        ((TestContext) context).inject(test, env);
        invoke(test, "greets");
        try {
            invoke(test, "failsLoudly");
            fail("a failed expectation passed");
        } catch (AssertionError expected) {
            assertTrue(expected.getMessage(), expected.getMessage().contains("expected:<43> but was:<42>"));
        }
        // A second class with the same configuration gets the same application.
        assertTrue(env == TestContexts.acquire((TestContext) loader
                .loadClass("com.example.ApiTestCn1TestContext").newInstance()));
    }

    /// One endpoint answers the devices: the one with the rules of the test.
    @Test
    public void aTestReplacesTheSyncRules() throws Exception {
        Map<String, String> s = securedApplication();
        s.put("com.example.Rules", rules("Rules", "@Component public"));
        synced = "com.example.Job";
        File classes = mainBuild(s);
        List<String> calls = syncCalls(testBuild(classes, rulesTest("@Primary ")));
        assertEquals(java.util.Collections.singletonList("Lcom/example/Fake;"), calls);
        try {
            testBuild(classes, rulesTest(""));
            fail("two rules and no telling which");
        } catch (Exception refused) {
            assertTrue(String.valueOf(refused.getMessage()),
                    refused.getMessage().contains("Several beans of this test's application extend"));
        }
        // It would be missing without the profile, and nothing would answer then.
        try {
            testBuild(classes, rulesTest("@Primary @Profile(\"x\") "));
            fail("rules that may not be there");
        } catch (Exception refused) {
            assertTrue(String.valueOf(refused.getMessage()),
                    refused.getMessage().contains("can't depend on a profile"));
        }
        s.put("com.example.Rules", rules("Rules", "@Component @Primary public"));
        File preferred = mainBuild(s);
        try {
            testBuild(preferred, rulesTest("@Primary "));
            fail("two that are preferred");
        } catch (Exception refused) {
            String message = String.valueOf(refused.getMessage());
            assertTrue(message, message.contains("and are @Primary: ") && message.contains("com.example.Rules")
                    && message.contains("fake") && !message.contains("Mark the one"));
        }
    }

    private static String rules(String name, String modifiers) {
        return MAIN + "import com.codename1.orm.session.Session;\nimport java.util.*;\n" + modifiers + " class " + name
                + " extends com.codename1.backend.sync.SyncRules {\n"
                + "    public Collection<String> scopesFor(String user, Session s) { return Arrays.asList(user); }\n"
                + "    public Collection<String> scopesOf(Object row, Session s) { return Arrays.asList(\"x\"); }\n"
                + "}\n";
    }

    private static Map<String, String> rulesTest(String annotation) {
        Map<String, String> t = new LinkedHashMap<String, String>();
        t.put("com.example.Fake", rules("Fake", "public"));
        t.put("com.example.RulesTest", "package com.example;\n"
                + "import com.codename1.backend.annotations.*;\n"
                + "import com.codename1.backend.test.*;\n"
                + "@BackendTest public class RulesTest {\n"
                + "    @TestConfiguration static class Fakes {\n"
                + "        @Bean " + annotation + "public Fake fake() { return new Fake(); }\n"
                + "    }\n"
                + "    @org.junit.jupiter.api.Test void nothing() { }\n"
                + "}\n");
        return t;
    }

    /// The type of the rules each sync endpoint of the generated wiring gets.
    private static List<String> syncCalls(File tests) throws Exception {
        final List<String> calls = new ArrayList<String>();
        for (File f : new File(tests, "com/example").listFiles()) {
            if (!f.getName().contains("Cn1TestWiring")) {
                continue;
            }
            new org.objectweb.asm.ClassReader(Files.readAllBytes(f.toPath())).accept(
                    new org.objectweb.asm.ClassVisitor(org.objectweb.asm.Opcodes.ASM9) {
                        @Override
                        public org.objectweb.asm.MethodVisitor visitMethod(int access, String in, String desc,
                                String signature, String[] exceptions) {
                            return new org.objectweb.asm.MethodVisitor(org.objectweb.asm.Opcodes.ASM9) {
                                /// What was put on the stack last: the rules are the last argument.
                                private String last;

                                @Override
                                public void visitFieldInsn(int opcode, String owner, String name, String desc) {
                                    last = desc;
                                }

                                @Override
                                public void visitTypeInsn(int opcode, String type) {
                                    last = "L" + type + ";";
                                }

                                @Override
                                public void visitMethodInsn(int opcode, String owner, String name, String desc,
                                        boolean itf) {
                                    if (owner.endsWith("/SyncEndpoint")) {
                                        calls.add(last);
                                    }
                                    last = org.objectweb.asm.Type.getReturnType(desc).getDescriptor();
                                }
                            };
                        }
                    }, 0);
        }
        return calls;
    }

    @Test
    public void anInheritedBackendTestGivesEachSubclassItsContext() throws Exception {
        // As @SpringBootTest is: the annotation, the injected fields and the tests
        // on an abstract base; the concrete subclass is what runs.
        File classes = mainBuild(application());
        Map<String, String> t = new LinkedHashMap<String, String>();
        t.put("com.example.AbstractApiTest", "package com.example;\n"
                + "import com.codename1.backend.annotations.*;\n"
                + "import com.codename1.backend.test.*;\n"
                + "import static com.codename1.backend.test.MockMvcRequestBuilders.*;\n"
                + "import static com.codename1.backend.test.MockMvcResultMatchers.*;\n"
                + "@BackendTest\n"
                + "public abstract class AbstractApiTest {\n"
                + "    @Autowired protected MockMvc mvc;\n"
                + "    @org.junit.jupiter.api.Test\n"
                + "    void greets() throws Exception {\n"
                + "        mvc.perform(get(\"/greet/{name}\", \"Ada\")).andExpect(content().string(\"Hello, Ada\"));\n"
                + "    }\n"
                + "}\n");
        t.put("com.example.ConcreteApiTest", "package com.example;\n"
                + "public class ConcreteApiTest extends AbstractApiTest {\n"
                + "}\n");
        File tests = testBuild(classes, t);
        assertFalse("the abstract base got a context of its own",
                new File(tests, "com/example/AbstractApiTestCn1TestContext.class").isFile());
        URLClassLoader loader = new URLClassLoader(new URL[] {tests.toURI().toURL(),
                classes.toURI().toURL()}, getClass().getClassLoader());
        try {
            Object context = loader.loadClass("com.example.ConcreteApiTestCn1TestContext").newInstance();
            TestEnvironment env = TestContexts.acquire((TestContext) context);
            Object test = loader.loadClass("com.example.ConcreteApiTest").newInstance();
            ((TestContext) context).inject(test, env);
            java.lang.reflect.Method greets = loader.loadClass("com.example.AbstractApiTest")
                    .getDeclaredMethod("greets");
            greets.setAccessible(true);
            greets.invoke(test);
        } finally {
            loader.close();
        }
    }

    @Test
    public void malformedInputToGeneratedBindingsIsA400() throws Exception {
        // A binary body that is not UTF-8 for a @RequestBody String, and a malformed
        // multipart body behind an optional @RequestParam: the client's errors, so
        // 400s from the generated guards rather than 500s from the argument list or
        // a handler run on a body nothing parsed.
        Map<String, String> app = application();
        app.put("com.example.Inputs", MAIN + "@RestController public class Inputs {\n"
                + "    @PostMapping(\"/text\") public String text(@RequestBody String body) {\n"
                + "        return body;\n    }\n"
                + "    @PostMapping(\"/form\") public String form(\n"
                + "            @RequestParam(value = \"a\", required = false) String a) {\n"
                + "        return \"ran:\" + a;\n    }\n"
                + "}\n");
        File classes = mainBuild(app);
        Map<String, String> t = new LinkedHashMap<String, String>();
        t.put("com.example.InputsTest", "package com.example;\n"
                + "import com.codename1.backend.annotations.*;\n"
                + "import com.codename1.backend.test.*;\n"
                + "import static com.codename1.backend.test.MockMvcRequestBuilders.*;\n"
                + "import static com.codename1.backend.test.MockMvcResultMatchers.*;\n"
                + "@BackendTest\n"
                + "public class InputsTest {\n"
                + "    @Autowired MockMvc mvc;\n"
                + "    void check() throws Exception {\n"
                + "        mvc.perform(post(\"/text\").contentType(\"application/octet-stream\")\n"
                + "                .content(new byte[] {(byte) 0xff, (byte) 0xfe}))\n"
                + "                .andExpect(status().isBadRequest());\n"
                + "        mvc.perform(post(\"/text\").contentType(\"application/octet-stream\")\n"
                + "                .content(\"plain\")).andExpect(content().string(\"plain\"));\n"
                + "        mvc.perform(post(\"/form\").contentType(\"multipart/form-data\")\n"
                + "                .content(\"--x\\r\\n\\r\\nhi\\r\\n--x--\"))\n"
                + "                .andExpect(status().isBadRequest());\n"
                + "        mvc.perform(post(\"/form\").param(\"a\", \"1\"))\n"
                + "                .andExpect(content().string(\"ran:1\"));\n"
                + "    }\n"
                + "}\n");
        File tests = testBuild(classes, t);
        URLClassLoader loader = new URLClassLoader(new URL[] {tests.toURI().toURL(),
                classes.toURI().toURL()}, getClass().getClassLoader());
        try {
            Object context = loader.loadClass("com.example.InputsTestCn1TestContext").newInstance();
            TestEnvironment env = TestContexts.acquire((TestContext) context);
            Object test = loader.loadClass("com.example.InputsTest").newInstance();
            ((TestContext) context).inject(test, env);
            invoke(test, "check");
        } finally {
            loader.close();
        }
    }

    @Test
    public void onlyADirectlyNestedTestConfigurationAppliesToItsTest() throws Exception {
        // Helper.Fakes is nested one level deeper; it must not join OuterTest's
        // context, where its second Clock would make the injection ambiguous.
        File classes = mainBuild(application());
        Map<String, String> t = new LinkedHashMap<String, String>();
        t.put("com.example.OuterTest", "package com.example;\n"
                + "import com.codename1.backend.annotations.*;\n"
                + "import com.codename1.backend.test.*;\n"
                + "@BackendTest\n"
                + "public class OuterTest {\n"
                + "    @Autowired Clock clock;\n"
                + "    static class Helper {\n"
                + "        @TestConfiguration\n"
                + "        static class Fakes {\n"
                + "            @Bean public Clock other() { return null; }\n"
                + "        }\n"
                + "    }\n"
                + "}\n");
        File tests = testBuild(classes, t);
        assertTrue("the outer test's context was not generated",
                new File(tests, "com/example/OuterTestCn1TestContext.class").isFile());
    }

    @Test
    public void testsSplitOverTwoOutputDirectoriesAreOneHierarchy() throws Exception {
        // A mixed Java and Kotlin Gradle test set: the @BackendTest base in one
        // compiler's output, the concrete test in the other's. The base's private
        // injected field is woven where its class file is.
        File classes = mainBuild(application());
        List<File> cp = new ArrayList<File>(classpath());
        cp.add(0, classes);
        File javaOut = tmp.newFolder();
        Map<String, String> base = new LinkedHashMap<String, String>();
        base.put("com.example.AbstractServedTest", "package com.example;\n"
                + "import com.codename1.backend.annotations.*;\n"
                + "import com.codename1.backend.test.*;\n"
                + "import static com.codename1.backend.test.MockMvcRequestBuilders.*;\n"
                + "import static com.codename1.backend.test.MockMvcResultMatchers.*;\n"
                + "@BackendTest\n"
                + "public abstract class AbstractServedTest {\n"
                + "    @Autowired private MockMvc mvc;\n"
                + "    public void greets() throws Exception {\n"
                + "        mvc.perform(get(\"/greet/{name}\", \"Bo\")).andExpect(content().string(\"Hello, Bo\"));\n"
                + "    }\n"
                + "}\n");
        JavaSourceCompiler.compile(base, javaOut, cp);
        File kotlinOut = tmp.newFolder();
        Map<String, String> sub = new LinkedHashMap<String, String>();
        sub.put("com.example.ConcreteServedTest", "package com.example;\n"
                + "public class ConcreteServedTest extends AbstractServedTest {\n"
                + "}\n");
        List<File> subCp = new ArrayList<File>(cp);
        subCp.add(0, javaOut);
        JavaSourceCompiler.compile(sub, kotlinOut, subCp);
        List<String> elements = new ArrayList<String>();
        elements.add(javaOut.getAbsolutePath());
        for (File f : cp) {
            elements.add(f.getAbsolutePath());
        }
        BackendTests.process(Collections.singletonList(classes), kotlinOut,
                Collections.singletonList(javaOut), tmp.newFolder(), tmp.newFolder(),
                Collections.<String>emptyList(), "UTF-8", elements, false, null, new SystemStreamLog());
        assertTrue("the concrete test in the other directory got no context",
                new File(kotlinOut, "com/example/ConcreteServedTestCn1TestContext.class").isFile());
        URLClassLoader loader = new URLClassLoader(new URL[] {kotlinOut.toURI().toURL(),
                javaOut.toURI().toURL(), classes.toURI().toURL()}, getClass().getClassLoader());
        try {
            Object context = loader.loadClass("com.example.ConcreteServedTestCn1TestContext").newInstance();
            TestEnvironment env = TestContexts.acquire((TestContext) context);
            Object test = loader.loadClass("com.example.ConcreteServedTest").newInstance();
            ((TestContext) context).inject(test, env);
            loader.loadClass("com.example.AbstractServedTest").getMethod("greets").invoke(test);
        } finally {
            loader.close();
        }
    }

    @Test
    public void aTestThatReturnsAValueIsABuildError() throws Exception {
        Map<String, String> t = new LinkedHashMap<String, String>();
        t.put("t.ValueTest", "package t;\n"
                + "public class ValueTest {\n"
                + "    @org.junit.jupiter.api.Test int counts() { return 1; }\n"
                + "}\n");
        File tests = tmp.newFolder();
        List<File> cp = new ArrayList<File>(classpath());
        JavaSourceCompiler.compile(t, tests, cp);
        List<String> elements = new ArrayList<String>();
        elements.add(tests.getAbsolutePath());
        for (File f : cp) {
            elements.add(f.getAbsolutePath());
        }
        try {
            BackendTests.process(tmp.newFolder(), tests, tmp.newFolder(), tmp.newFolder(),
                    Collections.<String>emptyList(), "UTF-8", elements, true, new SystemStreamLog());
            fail("a value-returning test was accepted for the compiled run");
        } catch (BuildFailureException expected) {
            assertTrue(expected.getMessage(), expected.getMessage().contains("returns a value"));
        }
    }

    @Test
    public void anInterfaceHookRunsAfterTheBaseClassSetup() throws Exception {
        // JUnit: the base class's @BeforeEach, then the subclass's interfaces' default
        // hooks, then the subclass's own; and the reverse for @AfterEach.
        Map<String, String> t = new LinkedHashMap<String, String>();
        t.put("o.Base", "package o;\n"
                + "public abstract class Base {\n"
                + "    public static java.util.List<String> calls = new java.util.ArrayList<String>();\n"
                + "    @org.junit.jupiter.api.BeforeEach void baseSetUp() { calls.add(\"base-before\"); }\n"
                + "    @org.junit.jupiter.api.AfterEach void baseTearDown() { calls.add(\"base-after\"); }\n"
                + "}\n");
        t.put("o.Hooks", "package o;\n"
                + "public interface Hooks {\n"
                + "    @org.junit.jupiter.api.BeforeEach default void hookSetUp() { Base.calls.add(\"hook-before\"); }\n"
                + "    @org.junit.jupiter.api.AfterEach default void hookTearDown() { Base.calls.add(\"hook-after\"); }\n"
                + "}\n");
        t.put("o.OrderTest", "package o;\n"
                + "public class OrderTest extends Base implements Hooks {\n"
                + "    @org.junit.jupiter.api.BeforeEach void ownSetUp() { calls.add(\"own-before\"); }\n"
                + "    @org.junit.jupiter.api.Test void runs() { calls.add(\"test\"); }\n"
                + "}\n");
        File tests = tmp.newFolder();
        List<File> cp = new ArrayList<File>(classpath());
        JavaSourceCompiler.compile(t, tests, cp);
        List<String> elements = new ArrayList<String>();
        elements.add(tests.getAbsolutePath());
        for (File f : cp) {
            elements.add(f.getAbsolutePath());
        }
        BackendTests.process(tmp.newFolder(), tests, tmp.newFolder(), tmp.newFolder(),
                Collections.<String>emptyList(), "UTF-8", elements, true, new SystemStreamLog());
        java.net.URLClassLoader loader = new java.net.URLClassLoader(new java.net.URL[] {tests.toURI().toURL()},
                getClass().getClassLoader());
        try {
            loader.loadClass("o.OrderTestCn1TestRunner").getMethod("run").invoke(null);
            assertEquals(java.util.Arrays.asList("base-before", "hook-before", "own-before", "test",
                    "hook-after", "base-after"), loader.loadClass("o.Base").getField("calls").get(null));
        } finally {
            loader.close();
        }
    }

    @Test
    public void aSuperclassMethodHidesAnInterfaceDefaultTest() throws Exception {
        // Java: the inherited class method beats the interface default, so JUnit
        // sees an unannotated check() and runs no test called check.
        Map<String, String> t = new LinkedHashMap<String, String>();
        t.put("h.Base", "package h;\n"
                + "public abstract class Base {\n"
                + "    public static java.util.List<String> calls = new java.util.ArrayList<String>();\n"
                + "    public void check() { calls.add(\"base-check\"); }\n"
                + "}\n");
        t.put("h.Checks", "package h;\n"
                + "public interface Checks {\n"
                + "    @org.junit.jupiter.api.Test default void check() { Base.calls.add(\"interface-check\"); }\n"
                + "}\n");
        t.put("h.HiddenTest", "package h;\n"
                + "public class HiddenTest extends Base implements Checks {\n"
                + "    @org.junit.jupiter.api.Test void own() { calls.add(\"own\"); }\n"
                + "}\n");
        File tests = tmp.newFolder();
        List<File> cp = new ArrayList<File>(classpath());
        JavaSourceCompiler.compile(t, tests, cp);
        List<String> elements = new ArrayList<String>();
        elements.add(tests.getAbsolutePath());
        for (File f : cp) {
            elements.add(f.getAbsolutePath());
        }
        BackendTests.process(tmp.newFolder(), tests, tmp.newFolder(), tmp.newFolder(),
                Collections.<String>emptyList(), "UTF-8", elements, true, new SystemStreamLog());
        java.net.URLClassLoader loader = new java.net.URLClassLoader(new java.net.URL[] {tests.toURI().toURL()},
                getClass().getClassLoader());
        try {
            loader.loadClass("h.HiddenTestCn1TestRunner").getMethod("run").invoke(null);
            assertEquals(java.util.Collections.singletonList("own"),
                    loader.loadClass("h.Base").getField("calls").get(null));
        } finally {
            loader.close();
        }
    }

    @Test
    public void nestedClassesRunInsideTheirEnclosingInstances() throws Exception {
        Map<String, String> t = new LinkedHashMap<String, String>();
        t.put("c.OuterTest", "package c;\n"
                + "import org.junit.jupiter.api.*;\n"
                + "public class OuterTest {\n"
                + "    public static final java.util.List<String> calls = new java.util.ArrayList<String>();\n"
                + "    String state;\n"
                + "    @BeforeEach void outerUp() { state = \"o\"; calls.add(\"outer-up\"); }\n"
                + "    @AfterEach void outerDown() { calls.add(\"outer-down\"); }\n"
                + "    @Test void top() { calls.add(\"top\"); }\n"
                + "    @Nested class Inner {\n"
                + "        @BeforeEach void innerUp() { state += \"i\"; calls.add(\"inner-up\"); }\n"
                + "        @AfterEach void innerDown() { calls.add(\"inner-down\"); }\n"
                + "        @Test void sees() { calls.add(\"sees-\" + state); }\n"
                + "        @Nested class Deeper {\n"
                + "            @Test void deep() { calls.add(\"deep-\" + state); }\n"
                + "        }\n"
                + "    }\n"
                + "}\n");
        File tests = tmp.newFolder();
        List<File> cp = new ArrayList<File>(classpath());
        JavaSourceCompiler.compile(t, tests, cp);
        List<String> elements = new ArrayList<String>();
        elements.add(tests.getAbsolutePath());
        for (File f : cp) {
            elements.add(f.getAbsolutePath());
        }
        BackendTests.process(tmp.newFolder(), tests, tmp.newFolder(), tmp.newFolder(),
                Collections.<String>emptyList(), "UTF-8", elements, true, new SystemStreamLog());
        java.net.URLClassLoader loader = new java.net.URLClassLoader(new java.net.URL[] {tests.toURI().toURL()},
                getClass().getClassLoader());
        try {
            List calls = (List) loader.loadClass("c.OuterTest").getField("calls").get(null);
            loader.loadClass("c.OuterTest_InnerCn1TestRunner").getMethod("run").invoke(null);
            assertEquals("[outer-up, inner-up, sees-oi, inner-down, outer-down]", calls.toString());
            calls.clear();
            loader.loadClass("c.OuterTest_Inner_DeeperCn1TestRunner").getMethod("run").invoke(null);
            assertEquals("[outer-up, inner-up, deep-oi, inner-down, outer-down]", calls.toString());
        } finally {
            loader.close();
        }
    }

    @Test
    public void aClassWithTwoConstructorsIsNotRun() throws Exception {
        // JUnit refuses such a class, so the compiled run must not pass it.
        Map<String, String> t = new LinkedHashMap<String, String>();
        t.put("c.TwoCtorTest", "package c;\n"
                + "public class TwoCtorTest {\n"
                + "    public static final java.util.List<String> calls = new java.util.ArrayList<String>();\n"
                + "    public TwoCtorTest() { }\n"
                + "    public TwoCtorTest(int x) { }\n"
                + "    @org.junit.jupiter.api.Test void ran() { calls.add(\"ran\"); }\n"
                + "}\n");
        File tests = tmp.newFolder();
        List<File> cp = new ArrayList<File>(classpath());
        JavaSourceCompiler.compile(t, tests, cp);
        List<String> elements = new ArrayList<String>();
        elements.add(tests.getAbsolutePath());
        for (File f : cp) {
            elements.add(f.getAbsolutePath());
        }
        BackendTests.process(tmp.newFolder(), tests, tmp.newFolder(), tmp.newFolder(),
                Collections.<String>emptyList(), "UTF-8", elements, true, new SystemStreamLog());
        java.net.URLClassLoader loader = new java.net.URLClassLoader(new java.net.URL[] {tests.toURI().toURL()},
                getClass().getClassLoader());
        try {
            loader.loadClass("c.TwoCtorTestCn1TestRunner").getMethod("run").invoke(null);
            assertTrue("a class JUnit refuses ran in the compiled run",
                    ((List) loader.loadClass("c.TwoCtorTest").getField("calls").get(null)).isEmpty());
        } finally {
            loader.close();
        }
    }

    @Test
    public void aTestThatInjectsTheDatabaseGetsOne() throws Exception {
        // The application has no entities and nothing else that needs a database;
        // the test asking for one is what starts it.
        File classes = mainBuild(application());
        Map<String, String> t = new LinkedHashMap<String, String>();
        t.put("com.example.DbTest", "package com.example;\n"
                + "import com.codename1.backend.annotations.*;\n"
                + "import com.codename1.backend.test.*;\n"
                + "@BackendTest\n"
                + "public class DbTest {\n"
                + "    @Autowired com.codename1.backend.DataSource db;\n"
                + "}\n");
        t.put("com.example.PlainTest", "package com.example;\n"
                + "import com.codename1.backend.test.*;\n"
                + "@BackendTest\n"
                + "public class PlainTest {\n"
                + "}\n");
        File tests = testBuild(classes, t);
        URLClassLoader loader = new URLClassLoader(new URL[] {tests.toURI().toURL(),
                classes.toURI().toURL()}, getClass().getClassLoader());
        try {
            Object context = loader.loadClass("com.example.DbTestCn1TestContext").newInstance();
            assertTrue("the context does not start the database the test injects",
                    ((TestContext) context).requiresDataSource());
            // A context started without the database is cached by key, so the two
            // must not share one, or whichever ran second got the first's.
            Object plain = loader.loadClass("com.example.PlainTestCn1TestContext").newInstance();
            assertFalse("the two contexts share a key",
                    ((TestContext) context).key().equals(((TestContext) plain).key()));
        } finally {
            loader.close();
        }
    }

    @Test
    public void aStaticTestIsABuildError() throws Exception {
        Map<String, String> t = new LinkedHashMap<String, String>();
        t.put("t.StaticTest", "package t;\n"
                + "public class StaticTest {\n"
                + "    @org.junit.jupiter.api.Test static void check() { }\n"
                + "}\n");
        File tests = tmp.newFolder();
        List<File> cp = new ArrayList<File>(classpath());
        JavaSourceCompiler.compile(t, tests, cp);
        List<String> elements = new ArrayList<String>();
        elements.add(tests.getAbsolutePath());
        for (File f : cp) {
            elements.add(f.getAbsolutePath());
        }
        try {
            BackendTests.process(tmp.newFolder(), tests, tmp.newFolder(), tmp.newFolder(),
                    Collections.<String>emptyList(), "UTF-8", elements, true, new SystemStreamLog());
            fail("a static @Test was accepted for the compiled run");
        } catch (BuildFailureException expected) {
            assertTrue(expected.getMessage(), expected.getMessage().contains("is static"));
        }
    }

    @Test
    public void anAmbiguousInjectionIsABuildError() throws Exception {
        File classes = mainBuild(application());
        Map<String, String> t = new LinkedHashMap<String, String>();
        t.put("com.example.BadTest", "package com.example;\n"
                + "import com.codename1.backend.annotations.*;\n"
                + "import com.codename1.backend.test.*;\n"
                + "@BackendTest\n"
                + "public class BadTest {\n"
                + "    @Autowired Clock clock;\n"
                + "    @TestConfiguration\n"
                + "    static class Fakes {\n"
                + "        @Bean public Clock other() { return null; }\n"
                + "    }\n"
                + "}\n");
        try {
            testBuild(classes, t);
            fail("an injection two beans could fill was accepted");
        } catch (BuildFailureException expected) {
            // The application's own constructor injection is where it shows first:
            // the test bean is a second Clock, and neither is @Primary.
            assertTrue(expected.getMessage(), expected.getMessage().contains(
                    "could receive any of systemClock (com.example.SystemClock), other "
                    + "(com.example.Clock)"));
        }
    }

    @Test
    public void theCompiledRunnerRunsWhatJUnitWouldAndCanReachIt() throws Exception {
        // A base class in another package: its package-private test and lifecycle
        // method are reached through a generated helper in that package, and a
        // test the subclass overrides without @Test is not a test any more.
        Map<String, String> t = new LinkedHashMap<String, String>();
        t.put("base.Base", "package base;\n"
                + "import org.junit.jupiter.api.*;\n"
                + "public abstract class Base {\n"
                + "    public static java.util.List<String> calls = new java.util.ArrayList<String>();\n"
                + "    @BeforeEach void setUp() { calls.add(\"setUp\"); }\n"
                + "    @Test void inherited() { calls.add(\"inherited\"); }\n"
                + "    @Test public void overridden() { calls.add(\"base-overridden\"); }\n"
                + "    @Test void packagePrivate() { calls.add(\"base-package-private\"); }\n"
                + "}\n");
        t.put("t.Checks", "package t;\n"
                + "public interface Checks {\n"
                + "    @org.junit.jupiter.api.Test default void fromInterface() {\n"
                + "        base.Base.calls.add(\"interface\");\n"
                + "    }\n"
                + "}\n");
        t.put("t.Fast", "package t;\n"
                + "@java.lang.annotation.Retention(java.lang.annotation.RetentionPolicy.RUNTIME)\n"
                + "@java.lang.annotation.Target(java.lang.annotation.ElementType.METHOD)\n"
                + "@org.junit.jupiter.api.Test\n"
                + "public @interface Fast {\n"
                + "}\n");
        t.put("t.Skipped", "package t;\n"
                + "@java.lang.annotation.Retention(java.lang.annotation.RetentionPolicy.RUNTIME)\n"
                + "@java.lang.annotation.Target(java.lang.annotation.ElementType.METHOD)\n"
                + "@org.junit.jupiter.api.Test\n"
                + "@org.junit.jupiter.api.Disabled(\"not on this target\")\n"
                + "public @interface Skipped {\n"
                + "}\n");
        t.put("t.OomTest", "package t;\n"
                + "public class OomTest {\n"
                + "    @org.junit.jupiter.api.Test void exhausts() { throw new OutOfMemoryError(\"simulated\"); }\n"
                + "}\n");
        t.put("t.InterfaceOnlyTest", "package t;\n"
                + "public class InterfaceOnlyTest implements Checks {\n"
                + "}\n");
        t.put("t.GatedTest", "package t;\n"
                + "public class GatedTest {\n"
                + "    @org.junit.jupiter.api.BeforeAll static void gate() {\n"
                + "        org.junit.jupiter.api.Assumptions.assumeTrue(false, \"no database here\");\n"
                + "    }\n"
                + "    @org.junit.jupiter.api.Test void gated() { base.Base.calls.add(\"gated\"); }\n"
                + "}\n");
        t.put("t.SubTest", "package t;\n"
                + "public class SubTest extends base.Base {\n"
                + "    @Override public void overridden() { calls.add(\"not-a-test\"); }\n"
                // Not an override: Base.packagePrivate is package-private in another
                // package, so JUnit still runs the base test.
                + "    void packagePrivate() { calls.add(\"sub-package-private\"); }\n"
                + "    @org.junit.jupiter.api.Test void own() { calls.add(\"own\"); }\n"
                + "    @Fast void composed() { calls.add(\"composed\"); }\n"
                + "    @Skipped void composedDisabled() { calls.add(\"ran-disabled\"); }\n"
                + "}\n");
        File classes = tmp.newFolder();
        File tests = tmp.newFolder();
        List<File> cp = new ArrayList<File>(classpath());
        JavaSourceCompiler.compile(t, tests, cp);
        List<String> elements = new ArrayList<String>();
        elements.add(tests.getAbsolutePath());
        for (File f : cp) {
            elements.add(f.getAbsolutePath());
        }
        BackendTests.process(classes, tests, tmp.newFolder(), tmp.newFolder(),
                Collections.<String>emptyList(), "UTF-8", elements, true, new SystemStreamLog());
        assertTrue("a helper was generated in the base class's package",
                new File(tests, "base/BaseCn1TestAccess.class").isFile());
        List<java.net.URL> urls = new ArrayList<java.net.URL>();
        urls.add(tests.toURI().toURL());
        java.net.URLClassLoader loader = new java.net.URLClassLoader(
                urls.toArray(new java.net.URL[0]), getClass().getClassLoader());
        try {
            loader.loadClass("t.SubTestCn1TestRunner").getMethod("run").invoke(null);
            loader.loadClass("t.InterfaceOnlyTestCn1TestRunner").getMethod("run").invoke(null);
            try {
                loader.loadClass("t.OomTestCn1TestRunner").getMethod("run").invoke(null);
                fail("an OutOfMemoryError was recorded as a failure and the run carried on");
            } catch (InvocationTargetException expected) {
                assertTrue(String.valueOf(expected.getCause()), expected.getCause() instanceof OutOfMemoryError);
            }
            java.lang.reflect.Field failed = com.codename1.impl.backend.test.TestRun.class
                    .getDeclaredField("failed");
            failed.setAccessible(true);
            int failuresBefore = failed.getInt(null);
            loader.loadClass("t.GatedTestCn1TestRunner").getMethod("run").invoke(null);
            assertEquals("an @BeforeAll assumption that does not hold is a skip, not a failure",
                    failuresBefore, failed.getInt(null));
            @SuppressWarnings("unchecked")
            List<String> calls = (List<String>) loader.loadClass("base.Base").getField("calls").get(null);
            assertTrue(calls.toString(), calls.contains("inherited"));
            assertTrue(calls.toString(), calls.contains("own"));
            assertTrue(calls.toString(), calls.contains("setUp"));
            assertFalse("an override without @Test ran as a test: " + calls,
                    calls.contains("not-a-test") || calls.contains("base-overridden"));
            assertFalse("a test ran although its @BeforeAll aborted: " + calls, calls.contains("gated"));
            assertTrue("a package-private base test a same-signature method in another package "
                    + "does not override was dropped: " + calls, calls.contains("base-package-private"));
            assertTrue("a test inherited from an interface did not run: " + calls,
                    calls.contains("interface"));
            assertTrue("a test marked with a composed @Test annotation did not run: " + calls,
                    calls.contains("composed"));
            assertFalse("a test disabled through a composed annotation ran: " + calls,
                    calls.contains("ran-disabled"));
        } finally {
            loader.close();
        }
    }

    private static Map<String, String> securedApplication() {
        String imports = MAIN + "import com.codename1.backend.security.*;\n"
                + "import com.codename1.backend.security.core.userdetails.*;\n"
                + "import com.codename1.backend.security.crypto.*;\n";
        Map<String, String> s = new LinkedHashMap<String, String>();
        s.put("com.example.SecurityConfig", imports
                + "@Configuration public class SecurityConfig {\n"
                + "    @Bean public SecurityFilterChain web(HttpSecurity http) {\n"
                + "        http.authorizeHttpRequests(auth -> auth\n"
                + "                .requestMatchers(\"/admin/**\").hasRole(\"ADMIN\")\n"
                + "                .anyRequest().authenticated())\n"
                + "            .formLogin(Customizer.withDefaults())\n"
                + "            .httpBasic(Customizer.withDefaults());\n"
                + "        return http.build();\n"
                + "    }\n"
                + "    @Bean public PasswordEncoder encoder() { return new BCryptPasswordEncoder(4); }\n"
                + "    @Bean public UserDetailsService users(PasswordEncoder encoder) {\n"
                + "        return new InMemoryUserDetailsManager(User.withUsername(\"real\")\n"
                + "                .password(encoder.encode(\"real-pw\")).roles(\"USER\").build());\n"
                + "    }\n"
                + "}\n");
        s.put("com.example.Notes", imports + "@RestController public class Notes {\n"
                + "    @GetMapping(\"/me\") public String me(Authentication who) {\n"
                + "        return who.getName() + \" \" + who.getAuthorities();\n    }\n"
                + "    @GetMapping(\"/admin/x\") public String admin() { return \"admin\"; }\n"
                + "    @PostMapping(\"/notes\") public String save() { return \"saved\"; }\n"
                + "}\n");
        return s;
    }

    private static final String SECURED_TEST = "package com.example;\n"
            + "import com.codename1.backend.annotations.*;\n"
            + "import com.codename1.backend.security.*;\n"
            + "import com.codename1.backend.test.*;\n"
            + "import static com.codename1.backend.test.MockMvcRequestBuilders.*;\n"
            + "import static com.codename1.backend.test.MockMvcResultMatchers.*;\n"
            + "import static com.codename1.backend.test.SecurityMockMvcRequestPostProcessors.*;\n"
            + "@BackendTest\n"
            + "@WithMockUser(username = \"ada\", roles = \"EDITOR\")\n"
            + "public class SecuredTest {\n"
            + "    @Autowired private MockMvc mvc;\n"
            + "    private static void runningAs(String name) {\n"
            + "        Authentication who = SecurityContextHolder.getContext().getAuthentication();\n"
            + "        String actual = who == null ? null : who.getName();\n"
            + "        if (!String.valueOf(name).equals(String.valueOf(actual))) {\n"
            + "            throw new AssertionError(\"the test thread runs as \" + actual);\n"
            + "        }\n"
            + "    }\n"
            + "    @org.junit.jupiter.api.Test\n"
            + "    void asTheClassSays() throws Exception {\n"
            + "        runningAs(\"ada\");\n"
            + "        mvc.perform(get(\"/me\")).andExpect(content().string(\"ada [ROLE_EDITOR]\"));\n"
            // Still ada after a request: the server clears the thread it served on.
            + "        runningAs(\"ada\");\n"
            + "        mvc.perform(get(\"/admin/x\")).andExpect(status().isForbidden());\n"
            + "    }\n"
            + "    @org.junit.jupiter.api.Test\n"
            + "    @WithMockUser(authorities = {\"notes:write\", \"ROLE_ADMIN\"})\n"
            + "    void asTheMethodSays() throws Exception {\n"
            + "        mvc.perform(get(\"/me\"))\n"
            + "                .andExpect(content().string(\"user [notes:write, ROLE_ADMIN]\"));\n"
            + "        mvc.perform(get(\"/admin/x\")).andExpect(content().string(\"admin\"));\n"
            + "    }\n"
            + "    @org.junit.jupiter.api.Test\n"
            + "    @WithAnonymousUser\n"
            + "    void asNobody() throws Exception {\n"
            + "        runningAs(\"anonymous\");\n"
            + "        mvc.perform(get(\"/me\")).andExpect(status().isFound())\n"
            + "                .andExpect(redirectedUrl(\"/login\"));\n"
            + "    }\n"
            + "    @org.junit.jupiter.api.Test\n"
            + "    void oneRequestAtATime() throws Exception {\n"
            + "        mvc.perform(get(\"/admin/x\").with(user(\"bob\").roles(\"ADMIN\")))\n"
            + "                .andExpect(content().string(\"admin\"));\n"
            + "        mvc.perform(get(\"/me\").with(user(\"cy\").authorities(\"a\", \"b\")))\n"
            + "                .andExpect(content().string(\"cy [a, b]\"));\n"
            // The request after is the class's user again.
            + "        runningAs(\"ada\");\n"
            + "        mvc.perform(get(\"/admin/x\")).andExpect(status().isForbidden());\n"
            + "        mvc.perform(get(\"/me\").with(anonymous())).andExpect(status().isFound());\n"
            // Real credentials, checked by the chain against the user store.
            + "        mvc.perform(get(\"/me\").with(anonymous()).with(httpBasic(\"real\", \"real-pw\")))\n"
            + "                .andExpect(content().string(\"real [ROLE_USER]\"));\n"
            + "        mvc.perform(get(\"/me\").with(anonymous()).with(httpBasic(\"real\", \"nope\")))\n"
            + "                .andExpect(status().isUnauthorized());\n"
            + "        runningAs(\"ada\");\n"
            + "    }\n"
            + "    @org.junit.jupiter.api.Test\n"
            + "    void aStateChangingRequestNeedsItsToken() throws Exception {\n"
            + "        mvc.perform(post(\"/notes\")).andExpect(status().isForbidden());\n"
            + "        mvc.perform(post(\"/notes\").with(csrf())).andExpect(content().string(\"saved\"));\n"
            + "        mvc.perform(post(\"/notes\").with(csrf().asHeader()))\n"
            + "                .andExpect(content().string(\"saved\"));\n"
            + "        mvc.perform(post(\"/notes\").with(csrf().useInvalidToken()))\n"
            + "                .andExpect(status().isForbidden());\n"
            // The token was for that one request.
            + "        mvc.perform(post(\"/notes\")).andExpect(status().isForbidden());\n"
            + "    }\n"
            + "    @org.junit.jupiter.api.Test\n"
            + "    void aTokenOrAKeyThatWasAccepted() throws Exception {\n"
            + "        mvc.perform(get(\"/me\").with(jwt())).andExpect(content().string(\"user [SCOPE_read]\"));\n"
            + "        mvc.perform(get(\"/me\").with(jwt().subject(\"svc\").scopes(\"a\", \"b\")\n"
            + "                .claim(\"tenant\", \"acme\")))\n"
            + "                .andExpect(content().string(\"svc [SCOPE_a, SCOPE_b]\"));\n"
            + "        mvc.perform(get(\"/admin/x\").with(jwt().authorities(\"ROLE_ADMIN\")))\n"
            + "                .andExpect(content().string(\"admin\"));\n"
            + "        mvc.perform(get(\"/admin/x\").with(jwt())).andExpect(status().isForbidden());\n"
            + "        mvc.perform(get(\"/me\").with(apiKey(\"billing\").scopes(\"orders:read\")))\n"
            + "                .andExpect(content().string(\"billing [SCOPE_orders:read]\"));\n"
            + "        mvc.perform(get(\"/me\").with(apiKey(\"billing\")))\n"
            + "                .andExpect(content().string(\"billing []\"));\n"
            + "        runningAs(\"ada\");\n"
            + "    }\n"
            + "    @org.junit.jupiter.api.Test\n"
            + "    void expectsTheWrongUser() throws Exception {\n"
            + "        mvc.perform(get(\"/me\")).andExpect(content().string(\"eve [ROLE_EDITOR]\"));\n"
            + "    }\n"
            + "}\n";

    private static int counter(String name) throws Exception {
        java.lang.reflect.Field f = com.codename1.impl.backend.test.TestRun.class
                .getDeclaredField(name);
        f.setAccessible(true);
        return f.getInt(null);
    }

    @Test
    public void aTestRunsAsTheUserItNamesOnTheJvmAndCompiled() throws Exception {
        File classes = mainBuild(securedApplication());
        Map<String, String> t = new LinkedHashMap<String, String>();
        t.put("com.example.SecuredTest", SECURED_TEST);
        File tests = testBuild(classes, t, true);
        URLClassLoader loader = new URLClassLoader(new URL[] {tests.toURI().toURL(),
                classes.toURI().toURL()}, getClass().getClassLoader());
        try {
            // What the JUnit extension asks the generated context before a test.
            TestContext context = (TestContext) loader
                    .loadClass("com.example.SecuredTestCn1TestContext").newInstance();
            assertEquals("[user, ada, password, ROLE_EDITOR]",
                    Arrays.asList(context.securityContext("asTheClassSays")).toString());
            assertEquals("[user, user, password, notes:write, ROLE_ADMIN]",
                    Arrays.asList(context.securityContext("asTheMethodSays")).toString());
            assertEquals("[anonymous]",
                    Arrays.asList(context.securityContext("asNobody")).toString());
            assertNull(context.securityContext("noSuchTest"));

            // And the same tests as the compiled run runs them: the generated
            // runner carries each test's user as a literal.
            int passed = counter("passed");
            int failed = counter("failed");
            loader.loadClass("com.example.SecuredTestCn1TestRunner").getMethod("run").invoke(null);
            assertEquals("exactly the test that expects another user fails",
                    failed + 1, counter("failed"));
            assertEquals(passed + 6, counter("passed"));
            // Nothing of the last test's user is left on this thread.
            assertNull(com.codename1.impl.backend.security.SecurityAccess.get().testContext());
            assertNull(com.codename1.backend.security.SecurityContextHolder.getContext()
                    .getAuthentication());

            // The JUnit extension's own sequence, by hand: apply, test, clear.
            TestEnvironment env = TestContexts.acquire(context);
            Object test = loader.loadClass("com.example.SecuredTest").newInstance();
            context.inject(test, env);
            for (String name : new String[] {"asTheClassSays", "asTheMethodSays", "asNobody",
                "oneRequestAtATime", "aStateChangingRequestNeedsItsToken",
                "aTokenOrAKeyThatWasAccepted"}) {
                com.codename1.impl.backend.test.TestSecurity.apply(context.securityContext(name));
                try {
                    invoke(test, name);
                } finally {
                    com.codename1.impl.backend.test.TestSecurity.clear();
                }
            }
            // Without the user the annotations name, the same test does not pass.
            try {
                invoke(test, "asTheClassSays");
                fail("a test passed without the user it runs as");
            } catch (AssertionError expected) {
                assertTrue(expected.getMessage(), expected.getMessage().contains(
                        "the test thread runs as null"));
            }
        } finally {
            loader.close();
        }
    }

    @Test
    public void aTestApplicationWithoutAChainLinksNoSecurity() throws Exception {
        File classes = mainBuild(application());
        Map<String, String> t = new LinkedHashMap<String, String>();
        t.put("com.example.PlainTest", "package com.example;\n"
                + "import com.codename1.backend.annotations.*;\n"
                + "import com.codename1.backend.test.*;\n"
                + "@BackendTest\n"
                + "public class PlainTest {\n"
                + "    @Autowired private MockMvc mvc;\n"
                + "    @org.junit.jupiter.api.Test void nothing() { }\n"
                + "}\n");
        File tests = testBuild(classes, t, true);
        String context = classFile(tests, "com/example/PlainTestCn1TestContext.class");
        assertFalse("the context of an application with no chain links the layer",
                callsSecurityLink(context));
        for (String generated : new String[] {"com/example/PlainTestCn1TestContext.class",
            "com/example/PlainTestCn1TestRunner.class"}) {
            String bytes = classFile(tests, generated);
            assertFalse(generated + " names the security layer",
                    bytes.contains("backend/security/"));
            assertFalse(generated + " names the security layer", bytes.contains("TestSecurity"));
        }

        // The control: with a chain, the same generated classes do link it.
        File secured = mainBuild(securedApplication());
        t = new LinkedHashMap<String, String>();
        t.put("com.example.SecuredTest", SECURED_TEST);
        File securedTests = testBuild(secured, t, true);
        assertTrue(callsSecurityLink(classFile(securedTests,
                "com/example/SecuredTestCn1TestContext.class")));
        assertTrue(classFile(securedTests, "com/example/SecuredTestCn1TestRunner.class")
                .contains("com/codename1/impl/backend/test/TestSecurity"));
    }

    private static String classFile(File dir, String name) throws Exception {
        return new String(Files.readAllBytes(new File(dir, name).toPath()), "ISO-8859-1");
    }

    /// Whether a class file's constant pool names a method called exactly
    /// `security`: BackendAccess.security(builder), the call that links the layer.
    /// A UTF-8 constant is a tag of 1, a two-byte length and the text.
    private static boolean callsSecurityLink(String classBytes) {
        String constant = String.valueOf((char) 1) + (char) 0 + (char) 8 + "security";
        return classBytes.contains(constant);
    }

    @Test
    public void aMockUserThatCannotBeBuiltIsABuildError() throws Exception {
        File classes = mainBuild(securedApplication());
        String head = "package com.example;\n"
                + "import com.codename1.backend.test.*;\n"
                + "@BackendTest public class BadTest {\n";
        String[][] cases = {
            {"    @org.junit.jupiter.api.Test @WithMockUser(roles = \"ROLE_ADMIN\") void t() { }\n",
                "roles cannot start with ROLE_, which is added. Got ROLE_ADMIN"},
            {"    @org.junit.jupiter.api.Test @WithMockUser @WithAnonymousUser void t() { }\n",
                "carries both @WithMockUser and @WithAnonymousUser"},
            {"    @org.junit.jupiter.api.Test\n"
                + "    @WithMockUser(roles = \"A\", authorities = \"b\") void t() { }\n",
                "gives both roles and authorities"},
        };
        for (String[] c : cases) {
            Map<String, String> t = new LinkedHashMap<String, String>();
            t.put("com.example.BadTest", head + c[0] + "}\n");
            try {
                testBuild(classes, t, true);
                fail("accepted: " + c[0]);
            } catch (BuildFailureException expected) {
                assertTrue(expected.getMessage(), expected.getMessage().contains(c[1]));
            }
        }
        // Outside a @BackendTest there are no requests for it to act on.
        Map<String, String> t = new LinkedHashMap<String, String>();
        t.put("com.example.LooseTest", "package com.example;\n"
                + "import com.codename1.backend.test.*;\n"
                + "public class LooseTest {\n"
                + "    @org.junit.jupiter.api.Test @WithMockUser void t() { }\n}\n");
        try {
            testBuild(classes, t, true);
            fail("@WithMockUser was accepted outside a @BackendTest");
        } catch (BuildFailureException expected) {
            assertTrue(expected.getMessage(), expected.getMessage().contains(
                    "act on the requests of a @BackendTest; this class is not one"));
        }
    }

    @Test
    public void mvcTestContextServesCompiledViewsAndEmbeddedAssets() throws Exception {
        File project = tmp.newFolder();
        File template = new File(project, "src/main/resources/templates/page.html");
        template.getParentFile().mkdirs();
        Files.write(template.toPath(), "<p>Hello MVC</p>".getBytes("UTF-8"));
        File asset = new File(project, "src/main/resources/static/test.txt");
        asset.getParentFile().mkdirs();
        Files.write(asset.toPath(), "embedded".getBytes("UTF-8"));
        File classes = mainBuild(Collections.singletonMap("com.example.Pages", MAIN
                + "@Controller public class Pages { @GetMapping(\"/page\") public String page(){return \"page\";} }"), project);
        Map<String,String> sources = new LinkedHashMap<String,String>();
        sources.put("com.example.PagesTest", "package com.example; "
                + "import com.codename1.backend.annotations.*; import com.codename1.backend.test.*; "
                + "import static com.codename1.backend.test.MockMvcRequestBuilders.*; "
                + "import static com.codename1.backend.test.MockMvcResultMatchers.*; "
                + "@BackendTest public class PagesTest { @Autowired MockMvc mvc; "
                + "@org.junit.jupiter.api.Test public void works() throws Exception { "
                + "mvc.perform(get(\"/page\")).andExpect(status().isOk()).andExpect(content().string(\"<html><head></head><body><p>Hello MVC</p></body></html>\")); "
                + "mvc.perform(get(\"/static/test.txt\")).andExpect(status().isOk()).andExpect(content().string(\"embedded\")); } }");
        File tests = testBuild(classes, sources);
        URLClassLoader loader = new URLClassLoader(new URL[]{tests.toURI().toURL(), classes.toURI().toURL()},getClass().getClassLoader());
        TestContext context = (TestContext)loader.loadClass("com.example.PagesTestCn1TestContext").newInstance();
        Object test = loader.loadClass("com.example.PagesTest").newInstance();
        context.inject(test,TestContexts.acquire(context));
        invoke(test,"works");
    }

    /// The application with a component no slice may build: its constructor
    /// throws, so a context that wires it fails to start.
    private static Map<String, String> applicationWithAService() {
        Map<String, String> s = application();
        s.put("com.example.Mailer", MAIN + "@Component public class Mailer {\n"
                + "    public Mailer() { throw new IllegalStateException(\"no mail server in a test\"); }\n"
                + "}\n");
        return s;
    }

    private static final String SLICE_IMPORTS = "package com.example;\n"
            + "import com.codename1.backend.annotations.*;\n"
            + "import com.codename1.backend.test.*;\n"
            + "import static com.codename1.backend.test.MockMvcRequestBuilders.*;\n"
            + "import static com.codename1.backend.test.MockMvcResultMatchers.*;\n";

    @Test
    public void aWebSliceWiresTheControllerAndNothingElse() throws Exception {
        File classes = mainBuild(applicationWithAService());
        Map<String, String> t = new LinkedHashMap<String, String>();
        t.put("com.example.ApiSliceTest", SLICE_IMPORTS
                + "@WebMvcTest(controllers = Api.class, includes = {Greeter.class, SystemClock.class})\n"
                + "public class ApiSliceTest {\n"
                + "    @Autowired private MockMvc mvc;\n"
                + "    @org.junit.jupiter.api.Test\n"
                + "    void greets() throws Exception {\n"
                + "        mvc.perform(get(\"/greet/{name}\", \"Ada\")).andExpect(content().string(\"Hello, Ada\"));\n"
                + "    }\n"
                + "}\n");
        File tests = testBuild(classes, t);
        URLClassLoader loader = new URLClassLoader(new URL[] {tests.toURI().toURL(),
                classes.toURI().toURL()}, getClass().getClassLoader());
        try {
            TestContext context = (TestContext) loader.loadClass(
                    "com.example.ApiSliceTestCn1TestContext").newInstance();
            assertEquals(0, context.webEnvironment());
            assertFalse(context.requiresDataSource());
            assertFalse(context.rollsBack());
            // Starts although Mailer cannot be built: the slice never names it.
            TestEnvironment env = TestContexts.acquire(context);
            Object test = loader.loadClass("com.example.ApiSliceTest").newInstance();
            context.inject(test, env);
            invoke(test, "greets");
        } finally {
            loader.close();
        }
    }

    @Test
    public void aWebSliceMissingADependencyFailsTheBuildWithTheWayOut() throws Exception {
        File classes = mainBuild(applicationWithAService());
        Map<String, String> t = new LinkedHashMap<String, String>();
        t.put("com.example.ThinSliceTest", SLICE_IMPORTS
                + "@WebMvcTest(Api.class)\n"
                + "public class ThinSliceTest {\n"
                + "    @Autowired private MockMvc mvc;\n"
                + "}\n");
        try {
            testBuild(classes, t);
            fail("a slice without the controller's dependencies was accepted");
        } catch (BuildFailureException expected) {
            assertTrue(expected.getMessage(), expected.getMessage().contains("@WebMvcTest(includes)"));
            assertTrue(expected.getMessage(), expected.getMessage().contains("@MockitoBean"));
        }
    }

    @Test
    public void aWebSliceNamingANonControllerIsABuildError() throws Exception {
        File classes = mainBuild(application());
        Map<String, String> t = new LinkedHashMap<String, String>();
        t.put("com.example.WrongSliceTest", SLICE_IMPORTS
                + "@WebMvcTest(Greeter.class)\n"
                + "public class WrongSliceTest {\n"
                + "}\n");
        try {
            testBuild(classes, t);
            fail("a slice of a component was accepted");
        } catch (BuildFailureException expected) {
            assertTrue(expected.getMessage(), expected.getMessage().contains(
                    "com.example.Greeter, which is not a @RestController"));
        }
    }

    @Test
    public void aDataSliceRollsEachTestBackAndUsesItsDeclaredDatabase() throws Throwable {
        File classes = mainBuild(applicationWithAService());
        Map<String, String> t = new LinkedHashMap<String, String>();
        t.put("com.example.StoreTest", SLICE_IMPORTS
                + "@DataJpaTest\n"
                + "public class StoreTest {\n"
                + "    @Autowired com.codename1.backend.DataSource db;\n"
                + "    @org.junit.jupiter.api.Test\n"
                + "    void writes() throws Exception {\n"
                + "        db.execute(\"INSERT INTO notes(body) VALUES (?)\", new Object[] {\"draft\"});\n"
                + "        if (db.query(\"SELECT body FROM notes\", new Object[0]).size() != 1) {\n"
                + "            throw new AssertionError(\"the write is not visible inside its test\");\n"
                + "        }\n"
                + "    }\n"
                + "}\n");
        File tests = testBuild(classes, t, true);
        URLClassLoader loader = new URLClassLoader(new URL[] {tests.toURI().toURL(),
                classes.toURI().toURL()}, getClass().getClassLoader());
        try {
            TestContext context = (TestContext) loader.loadClass(
                    "com.example.StoreTestCn1TestContext").newInstance();
            assertTrue(context.rollsBack());
            assertEquals(3, context.webEnvironment());
            assertTrue(Arrays.asList(context.properties()).contains(":memory:"));
            TestEnvironment env = TestContexts.acquire(context);
            final Object test = loader.loadClass("com.example.StoreTest").newInstance();
            context.inject(test, env);
            com.codename1.backend.DataSource db = env.backend().getDataSource();
            db.execute("CREATE TABLE notes(body TEXT)", new Object[0]);
            for (int i = 0; i < 2; i++) {
                com.codename1.impl.backend.test.TestTransactions.rollingBack(
                        new com.codename1.impl.backend.test.TestTransactions.Body() {
                            @Override
                            public void run() throws Throwable {
                                invoke(test, "writes");
                            }
                        });
            }
            assertEquals("a rolled back test left its row", 0,
                    db.query("SELECT body FROM notes", new Object[0]).size());
            // The compiled runner wraps the same method the same way.
            java.lang.reflect.Field failed = com.codename1.impl.backend.test.TestRun.class
                    .getDeclaredField("failed");
            failed.setAccessible(true);
            int failuresBefore = failed.getInt(null);
            loader.loadClass("com.example.StoreTestCn1TestRunner").getMethod("run").invoke(null);
            assertEquals("the compiled run of the test failed", failuresBefore, failed.getInt(null));
            assertEquals("the compiled run left its row", 0,
                    db.query("SELECT body FROM notes", new Object[0]).size());
        } finally {
            loader.close();
        }
    }

    @Test
    public void testSupportFromIssue6240() throws Throwable {
        Map<String, String> app = application();
        // Spring allows a package-private controller; the standalone registry
        // in cn1app.test cannot name it and reaches it through its package.
        app.put("com.example.Hidden", MAIN + "@RestController class Hidden {\n"
                + "    @GetMapping(\"/hidden\") public String hidden() { return \"h\"; }\n}\n");
        File classes = mainBuild(app);
        Map<String, String> t = new LinkedHashMap<String, String>();
        t.put("com.example.LiveTest", SLICE_IMPORTS
                + "@DataJpaTest(properties = \"fixed=1\")\n"
                + "@Transactional(propagation = Propagation.NOT_SUPPORTED)\n"
                + "public class LiveTest {\n"
                + "    @Autowired com.codename1.orm.session.Session session;\n"
                + "    @DynamicPropertySource\n"
                + "    static void props(DynamicPropertyRegistry registry) {\n"
                + "        registry.add(\"fixed\", () -> \"2\");\n"
                + "        registry.add(\"started\", () -> \"yes\");\n"
                + "    }\n"
                + "}\n");
        // Spring invokes a @DynamicPropertySource reflectively, so it may declare
        // checked exceptions; the generated call has to compile and rethrow them.
        t.put("com.example.ThrowingSourceTest", SLICE_IMPORTS
                + "@DataJpaTest\n"
                + "public class ThrowingSourceTest {\n"
                + "    @DynamicPropertySource\n"
                + "    static void props(DynamicPropertyRegistry registry) throws Exception {\n"
                + "        throw new java.io.IOException(\"no temp dir\");\n"
                + "    }\n"
                + "}\n");
        t.put("com.example.StandaloneTest", SLICE_IMPORTS
                + "public class StandaloneTest {\n"
                + "    public static MockMvc mvc() {\n"
                + "        return MockMvcBuilders.standaloneSetup(new Api(new Greeter(), () -> 7L)).build();\n"
                + "    }\n"
                + "    public static MockMvc hidden() {\n"
                + "        return MockMvcBuilders.standaloneSetup(new Hidden()).build();\n"
                + "    }\n"
                + "}\n");
        File tests = testBuild(classes, t, false);
        URLClassLoader loader = new URLClassLoader(new URL[] {tests.toURI().toURL(),
                classes.toURI().toURL()}, getClass().getClassLoader());
        ClassLoader previous = Thread.currentThread().getContextClassLoader();
        Thread.currentThread().setContextClassLoader(loader);
        try {
            TestContext context = (TestContext) loader.loadClass(
                    "com.example.LiveTestCn1TestContext").newInstance();
            assertFalse("NOT_SUPPORTED on the class runs its tests outside the rolled-back transaction",
                    context.rollsBack());
            List<String> props = Arrays.asList(context.properties());
            assertEquals("the dynamic value comes after, and wins over, the fixed one",
                    Arrays.asList("fixed", "2", "started", "yes"),
                    props.subList(props.size() - 4, props.size()));
            assertTrue(props.indexOf("1") >= 0 && props.indexOf("1") < props.size() - 4);
            TestContext throwing = (TestContext) loader.loadClass(
                    "com.example.ThrowingSourceTestCn1TestContext").newInstance();
            try {
                throwing.properties();
                fail("a failing @DynamicPropertySource must fail the test's application");
            } catch (IllegalStateException expected) {
                assertTrue(expected.getCause() instanceof java.io.IOException);
            }
            assertTrue("a dynamic source gets an application of its own",
                    context.key().contains("dynamic:com.example.LiveTest"));
            TestEnvironment env = TestContexts.acquire(context);
            Object test = loader.loadClass("com.example.LiveTest").newInstance();
            context.inject(test, env);
            java.lang.reflect.Field session = test.getClass().getDeclaredField("session");
            session.setAccessible(true);
            assertNotNull("a test can autowire the Session", session.get(test));

            Object mvc = loader.loadClass("com.example.StandaloneTest").getMethod("mvc").invoke(null);
            com.codename1.backend.test.ResultActions now = ((com.codename1.backend.test.MockMvc) mvc)
                    .perform(com.codename1.backend.test.MockMvcRequestBuilders.get("/now"));
            assertEquals("7", now.andReturn().getResponse().getContentAsString());
            assertEquals(404, ((com.codename1.backend.test.MockMvc) mvc)
                    .perform(com.codename1.backend.test.MockMvcRequestBuilders.get("/none"))
                    .andReturn().getResponse().getStatus());
            Object hidden = loader.loadClass("com.example.StandaloneTest").getMethod("hidden").invoke(null);
            assertEquals("h", ((com.codename1.backend.test.MockMvc) hidden)
                    .perform(com.codename1.backend.test.MockMvcRequestBuilders.get("/hidden"))
                    .andReturn().getResponse().getContentAsString());
        } finally {
            Thread.currentThread().setContextClassLoader(previous);
            loader.close();
        }
    }

    @Test
    public void featuresAreWiredOnlyWhenATestAsksForThem() throws Exception {
        File classes = mainBuild(application());
        Map<String, String> t = new LinkedHashMap<String, String>();
        String props = "properties = {\"cn1.management.token=s3cret\",\n"
                + "                \"cn1.otel.endpoint=http://127.0.0.1:9/\"}";
        t.put("com.example.PlainFeaturesTest", SLICE_IMPORTS
                + "@BackendTest(webEnvironment = BackendTest.WebEnvironment.RANDOM_PORT, " + props + ")\n"
                + "public class PlainFeaturesTest { }\n");
        t.put("com.example.ManagedTest", SLICE_IMPORTS
                + "@BackendTest(webEnvironment = BackendTest.WebEnvironment.RANDOM_PORT,\n"
                + "        features = {BackendTest.Feature.MANAGEMENT, BackendTest.Feature.TELEMETRY},\n"
                + "        " + props + ")\n"
                + "public class ManagedTest implements ManagementContract {\n"
                + "    @Autowired TestRestTemplate rest;\n"
                + "    public TestRestTemplate managementClient() { return rest; }\n"
                + "    public String managementToken() { return \"s3cret\"; }\n"
                + "}\n");
        File tests = testBuild(classes, t, true);
        URLClassLoader loader = new URLClassLoader(new URL[] {tests.toURI().toURL(),
                classes.toURI().toURL()}, getClass().getClassLoader());
        try {
            TestEnvironment plain = TestContexts.acquire((TestContext) loader.loadClass(
                    "com.example.PlainFeaturesTestCn1TestContext").newInstance());
            assertEquals("a test that did not ask has management endpoints", 404,
                    status(plain.port(), "/manage/schema", "s3cret"));
            assertNull("a test that did not ask has an exporter", plain.backend().getTracer());
            TestContext context = (TestContext) loader.loadClass(
                    "com.example.ManagedTestCn1TestContext").newInstance();
            TestEnvironment env = TestContexts.acquire(context);
            assertTrue(String.valueOf(env.backend().getTracer()), env.backend().getTracer()
                    instanceof com.codename1.backend.otel.OtlpTracer);
            assertEquals(401, status(env.port(), "/manage/schema", null));
            assertEquals(401, status(env.port(), "/manage/schema", "wrong"));
            assertEquals(200, status(env.port(), "/manage/schema", "s3cret"));
            assertEquals(200, status(env.port(), "/manage/health/liveness", null));
            // The shared contract, through the compiled runner: its four tests
            // are the interface's default methods.
            java.lang.reflect.Field failed = com.codename1.impl.backend.test.TestRun.class
                    .getDeclaredField("failed");
            failed.setAccessible(true);
            int failuresBefore = failed.getInt(null);
            loader.loadClass("com.example.ManagedTestCn1TestRunner").getMethod("run").invoke(null);
            assertEquals("the management contract failed", failuresBefore, failed.getInt(null));
        } finally {
            loader.close();
        }
    }

    private static int status(int port, String path, String token) throws Exception {
        java.net.HttpURLConnection c = (java.net.HttpURLConnection) new URL(
                "http://127.0.0.1:" + port + path).openConnection();
        if (token != null) {
            c.setRequestProperty("Authorization", "Bearer " + token);
        }
        try {
            return c.getResponseCode();
        } finally {
            c.disconnect();
        }
    }

    private static void invoke(Object test, String name) throws Exception {
        java.lang.reflect.Method m = test.getClass().getDeclaredMethod(name);
        m.setAccessible(true);
        try {
            m.invoke(test);
        } catch (InvocationTargetException err) {
            if (err.getCause() instanceof Exception) {
                throw (Exception) err.getCause();
            }
            if (err.getCause() instanceof Error) {
                throw (Error) err.getCause();
            }
            throw err;
        }
    }

    /// The synced entity that the pass over the entities found, which [#mainBuild]
    /// leaves out.
    private String synced;

    /// Compiles and processes the application the way process-annotations does,
    /// wiring record included.
    private File mainBuild(Map<String, String> sources) throws Exception {
        return mainBuild(sources, tmp.newFolder());
    }

    private File mainBuild(Map<String, String> sources, File project) throws Exception {
        File classes = tmp.newFolder();
        JavaSourceCompiler.compile(sources, classes, classpath());
        Map<String, AnnotatedClass> index = ClassScanner.scan(classes);
        List<String> cp = new ArrayList<String>();
        for (File f : classpath()) {
            cp.add(f.getAbsolutePath());
        }
        ProcessorContext ctx = new ProcessorContext(classes, tmp.newFolder(), index,
                new SystemStreamLog(), project, new Properties(), null,
                Collections.<String>emptyList(), "UTF-8", cp);
        if (synced != null) {
            ctx.setAttribute(OrmAnnotationProcessor.SYNCED_ENTITY, synced);
        }
        BackendBeanAnnotationProcessor beans = new BackendBeanAnnotationProcessor();
        RestControllerAnnotationProcessor proc = new RestControllerAnnotationProcessor();
        beans.start(ctx);
        proc.start(ctx);
        for (AnnotatedClass cls : index.values()) {
            if (!cls.getClassAnnotations().isEmpty()) {
                proc.processClass(cls, ctx);
            }
        }
        beans.finish(ctx);
        proc.finish(ctx);
        if (ctx.hasErrors()) {
            fail("the processors reported errors: " + ctx.getErrors());
        }
        for (Map.Entry<String, byte[]> e : ctx.getEmittedResources().entrySet()) {
            File f = new File(classes, e.getKey());
            f.getParentFile().mkdirs();
            Files.write(f.toPath(), e.getValue());
        }
        return classes;
    }

    private File testBuild(File classes, Map<String, String> sources) throws Exception {
        return testBuild(classes, sources, false);
    }

    /// @param compiled whether to generate the runners of a compiled test run too
    private File testBuild(File classes, Map<String, String> sources, boolean compiled)
            throws Exception {
        File tests = tmp.newFolder();
        List<File> cp = new ArrayList<File>(classpath());
        cp.add(0, classes);
        JavaSourceCompiler.compile(sources, tests, cp);
        List<String> elements = new ArrayList<String>();
        for (File f : cp) {
            elements.add(f.getAbsolutePath());
        }
        BackendTests.process(classes, tests, tmp.newFolder(), tmp.newFolder(),
                Collections.<String>emptyList(), "UTF-8", elements, compiled, new SystemStreamLog());
        return tests;
    }

    private static List<File> classpath() throws Exception {
        List<File> out = new ArrayList<File>();
        out.add(jarOf(HttpServer.class));
        out.add(jarOf(MockMvc.class));
        out.add(jarOf(org.junit.jupiter.api.Test.class));
        return out;
    }

    private static File jarOf(Class<?> c) throws Exception {
        return new File(c.getProtectionDomain().getCodeSource().getLocation().toURI());
    }
}
