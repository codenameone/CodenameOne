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

import com.codename1.maven.annotations.AnnotatedClass;
import com.codename1.maven.annotations.AnnotationValues;
import com.codename1.maven.annotations.FieldInfo;
import com.codename1.maven.annotations.JavaSourceCompiler;
import com.codename1.maven.annotations.MethodInfo;
import com.codename1.maven.annotations.ProcessingException;
import com.codename1.maven.annotations.ProcessorContext;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import org.objectweb.asm.Type;

/// The test pass: what makes a `@BackendTest` class runnable without reflection.
///
/// For each test class it writes, next to the test classes:
///
/// - **`<Test>Cn1TestContext`**, in the test's package, implementing
///   `com.codename1.impl.backend.test.TestContext`: the settings to start with and
///   the straight-line code that fills the test's `@Autowired`, `@LocalServerPort`
///   and `@MockitoBean` fields;
/// - **a test wiring**, in the main build's entry package, shared by the classes
///   whose contexts have the same key: the application's beans, resolved again
///   with the context's `@TestConfiguration` beans added and its mocks in place of
///   what they replace -- the same [BackendWiringWriter] output the application
///   ships with, plus a lookup by name for the injections above.
///
/// It also rewrites the test classes the way the main build rewrites beans, so a
/// private field gets a public setter instead of being reached by reflection.
///
/// For a compiled run it writes `<Test>Cn1TestRunner` per test class -- the
/// lifecycle and test calls JUnit would make, in the test's package so it may call
/// package-private methods -- and `cn1app.BackendTestMain` to run them all.
///
/// The application's classes, stand-ins and adapters are the main build's and are
/// not regenerated; [BackendBeans#forTests] keeps every name it computes equal to
/// the one the main build used.
final class BackendTestGenerator {
    static final String BACKEND_TEST = "Lcom/codename1/backend/test/BackendTest;";
    static final String WEB_MVC_TEST = "Lcom/codename1/backend/test/WebMvcTest;";
    static final String DATA_JPA_TEST = "Lcom/codename1/backend/test/DataJpaTest;";
    /// Every annotation that makes a class a backend test, the whole application
    /// first and then the slices.
    static final String[] TEST_ANNOTATIONS = {BACKEND_TEST, WEB_MVC_TEST, DATA_JPA_TEST};
    /// The setting a `@DataJpaTest` points at its declared database.
    static final String DATASOURCE_URL = "cn1.datasource.url";
    static final int SLICE_NONE = 0;
    static final int SLICE_WEB = 1;
    static final int SLICE_DATA = 2;
    static final String TEST_CONFIGURATION = "Lcom/codename1/backend/test/TestConfiguration;";
    static final String MOCKITO_BEAN = "Lcom/codename1/backend/test/MockitoBean;";
    static final String DYNAMIC_PROPERTY_SOURCE = "Lcom/codename1/backend/test/DynamicPropertySource;";
    private static final String DYNAMIC_PROPERTY_DESCRIPTOR =
            "(Lcom/codename1/backend/test/DynamicPropertyRegistry;)V";
    static final String LOCAL_SERVER_PORT = "Lcom/codename1/backend/test/LocalServerPort;";
    static final String WITH_MOCK_USER = "Lcom/codename1/backend/test/WithMockUser;";
    static final String WITH_ANONYMOUS_USER = "Lcom/codename1/backend/test/WithAnonymousUser;";

    static final String JUNIT_TEST = "Lorg/junit/jupiter/api/Test;";
    static final String JUNIT_BEFORE_EACH = "Lorg/junit/jupiter/api/BeforeEach;";
    static final String JUNIT_AFTER_EACH = "Lorg/junit/jupiter/api/AfterEach;";
    static final String JUNIT_BEFORE_ALL = "Lorg/junit/jupiter/api/BeforeAll;";
    static final String JUNIT_AFTER_ALL = "Lorg/junit/jupiter/api/AfterAll;";
    static final String JUNIT_DISABLED = "Lorg/junit/jupiter/api/Disabled;";

    /// The first statement of every catch in a generated runner: an
    /// OutOfMemoryError ends the run, as JUnit treats it as unrecoverable, rather
    /// than being recorded as one failure while the process carries on allocating.
    private static final String RETHROW_UNRECOVERABLE =
            "                if (err instanceof OutOfMemoryError) {\n"
            + "                    throw (OutOfMemoryError) err;\n"
            + "                }\n";
    static final String JUNIT_NESTED = "Lorg/junit/jupiter/api/Nested;";

    /// The compiled run's entry point.
    static final String MAIN_CLASS = "cn1app.BackendTestMain";

    private static final String[] WEB_ENVIRONMENTS = {"MOCK", "RANDOM_PORT", "DEFINED_PORT", "NONE"};
    /// BackendTest.Feature's names; AS_PACKAGED stands for the rest as the build has them.
    private static final String[] FEATURES = {"MANAGEMENT", "TELEMETRY", "MCP", "AS_PACKAGED"};

    private final ProcessorContext ctx;
    private final Set<String> mainClasses;
    private final Set<String> testClasses;
    private final File mainOut;
    private final boolean compiled;
    private final Map<String, String> sources = new TreeMap<String, String>();

    /// What the main build recorded about its wiring.
    private String entryPackage;
    private final List<BackendWiringWriter.Router> routers = new ArrayList<BackendWiringWriter.Router>();
    private final Map<String, String> sockets = new LinkedHashMap<String, String>();
    private final List<String[]> routes = new ArrayList<String[]>();

    /// The runner of each compiled test class, for the main.
    private final List<String> runners = new ArrayList<String>();
    /// Test classes a compiled run skips, and why.
    private final Map<String, String> skippedClasses = new TreeMap<String, String>();
    /// Helper class -> method key -> source, for [#call].
    private final Map<String, Map<String, String>> accessHelpers = new TreeMap<String, Map<String, String>>();

    /// One test class's configuration.
    private static final class Spec {
        AnnotatedClass test;
        final Set<String> configurations = new TreeSet<String>();
        final List<String> properties = new ArrayList<String>();
        /// The `@DynamicPropertySource` calls, as source: `Owner.method`.
        final List<String> dynamicProperties = new ArrayList<String>();
        String profile = "test";
        int webEnvironment;
        /// {field, internal type}
        final List<String[]> mocks = new ArrayList<String[]>();
        String key;
        /// The wiring this class's context starts; set once its key's beans are resolved.
        String wiringBinary;
        BackendBeans model;
        /// [#SLICE_NONE], [#SLICE_WEB] or [#SLICE_DATA].
        int slice;
        /// The application classes a slice wires; empty for the whole application.
        final Set<String> sliceScope = new TreeSet<String>();
        /// The annotation as the build reports it, `@WebMvcTest` and so on.
        String annotationName = "@BackendTest";
        /// Whether each test method runs in a transaction that is rolled back.
        boolean rollback;
        /// The production features the application starts with: MANAGEMENT,
        /// TELEMETRY and MCP, AS_PACKAGED already expanded.
        final Set<String> features = new TreeSet<String>();
    }

    private BackendTestGenerator(ProcessorContext ctx, Set<String> mainClasses,
                                 Set<String> testClasses, File mainOut, boolean compiled,
                                 java.util.function.Predicate<String> selection) {
        this.ctx = ctx;
        this.mainClasses = mainClasses;
        this.testClasses = testClasses;
        this.mainOut = mainOut;
        this.compiled = compiled;
        this.selection = selection;
    }

    /// Which test classes, by binary name, the compiled run runs: the ones the JVM
    /// run discovers, so the two runs exercise one set. Asked `Class#method` too,
    /// for each test of a selected class. Null runs every class.
    private final java.util.function.Predicate<String> selection;

    /// Runs the test pass over `ctx`, whose class index holds both the
    /// application's classes and the test classes, and whose output directory is
    /// where the test classes are. Errors go to `ctx`.
    ///
    /// @return the number of test classes it generated a context or runner for
    static int generate(ProcessorContext ctx, Set<String> mainClasses, Set<String> testClasses,
                        File mainOut, boolean compiled) throws ProcessingException {
        return generate(ctx, mainClasses, testClasses, mainOut, compiled, null);
    }

    /// As above, with the compiled run limited to the test classes `selection` accepts.
    static int generate(ProcessorContext ctx, Set<String> mainClasses, Set<String> testClasses,
                        File mainOut, boolean compiled, java.util.function.Predicate<String> selection)
            throws ProcessingException {
        BackendTestGenerator g = new BackendTestGenerator(ctx, mainClasses, testClasses, mainOut,
                compiled, selection);
        return g.run();
    }

    private int run() throws ProcessingException {
        List<Spec> specs = new ArrayList<Spec>();
        for (String name : new TreeSet<String>(testClasses)) {
            AnnotatedClass cls = ctx.lookup(name);
            if (cls != null && !cls.isAbstract() && backendTestOf(cls) != null) {
                Spec spec = spec(cls);
                if (spec != null) {
                    specs.add(spec);
                }
            }
        }
        if (ctx.hasErrors()) {
            return 0;
        }
        readWiringRecord();
        standaloneRouters();
        if (!specs.isEmpty()) {
            resolveContexts(specs);
            if (ctx.hasErrors()) {
                return 0;
            }
            for (Spec spec : specs) {
                String name = contextBinary(spec.test.getBinaryName());
                if (claim(name, spec.test)) {
                    sources.put(name, context(spec));
                }
            }
            if (ctx.hasErrors()) {
                return 0;
            }
        }
        int count = specs.size();
        if (compiled) {
            Map<String, Spec> byTest = new LinkedHashMap<String, Spec>();
            for (Spec spec : specs) {
                byTest.put(spec.test.getInternalName(), spec);
            }
            for (String name : new TreeSet<String>(testClasses)) {
                AnnotatedClass cls = ctx.lookup(name);
                if (cls == null || (selection != null && !selection.test(cls.getBinaryName()))) {
                    // Not a class the JVM run discovers -- a helper with an @Test
                    // method, an IntegrationSpec the includes leave out -- so not one
                    // the compiled run runs either.
                    continue;
                }
                Spec own = byTest.get(name);
                if (own == null) {
                    // A @Nested class runs in its outermost class's context, as
                    // Spring's nested tests inherit the enclosing configuration.
                    List<AnnotatedClass> outers = enclosing(cls);
                    if (outers != null && !outers.isEmpty()) {
                        own = byTest.get(outers.get(0).getInternalName());
                    }
                }
                if (runner(cls, own)) {
                    count++;
                }
            }
            accessHelperSources();
            sources.put(MAIN_CLASS, mainSource());
        }
        if (ctx.hasErrors() || sources.isEmpty()) {
            return 0;
        }
        compile();
        return count;
    }

    // ---------------------------------------------------------------- specs

    private Spec spec(AnnotatedClass cls) {
        Spec spec = new Spec();
        spec.test = cls;
        AnnotatedClass declaring = backendTestOf(cls);
        String descriptor = testAnnotation(declaring);
        int carried = 0;
        for (String t : TEST_ANNOTATIONS) {
            if (declaring.getClassAnnotation(t) != null) {
                carried++;
            }
        }
        if (carried > 1) {
            ctx.error(declaring, declaring.getSourceName() + " carries more than one of "
                    + "@BackendTest, @WebMvcTest and @DataJpaTest; a test class runs against "
                    + "one application.");
            return null;
        }
        AnnotationValues a = declaring.getClassAnnotation(descriptor);
        if (BACKEND_TEST.equals(descriptor)) {
            Object env = a.get("webEnvironment");
            String envName = BackendBeans.enumName(env, "MOCK");
            for (int i = 0; i < WEB_ENVIRONMENTS.length; i++) {
                if (WEB_ENVIRONMENTS[i].equals(envName)) {
                    spec.webEnvironment = i;
                }
            }
            if (!features(spec, a.get("features"))) {
                return null;
            }
        } else if (WEB_MVC_TEST.equals(descriptor)) {
            spec.slice = SLICE_WEB;
            spec.annotationName = "@WebMvcTest";
            spec.webEnvironment = 0;
            if (!webSlice(spec, cls, a)) {
                return null;
            }
        } else {
            spec.slice = SLICE_DATA;
            spec.annotationName = "@DataJpaTest";
            // NONE: the test calls the repositories itself, and makes no requests.
            spec.webEnvironment = 3;
            spec.rollback = a.getBoolOrDefault("rollback", true)
                    && !nonTransactional(annotation(cls.getClassAnnotations(), BackendBeans.TRANSACTIONAL));
            if (!includes(spec, cls, a.get("includes"))) {
                return null;
            }
        }
        spec.profile = a.getStringOrDefault("profile", "test").trim();
        Object props = a.get("properties");
        if (props instanceof List) {
            for (Object o : (List<?>) props) {
                String p = String.valueOf(o);
                int eq = p.indexOf('=');
                if (eq <= 0) {
                    ctx.error(cls, spec.annotationName + " property \"" + p
                            + "\" is not key=value.");
                    return null;
                }
                spec.properties.add(p.substring(0, eq).trim());
                spec.properties.add(p.substring(eq + 1).trim());
            }
        }
        if (!dynamicProperties(spec, cls)) {
            return null;
        }
        if (spec.slice == SLICE_DATA) {
            // The declared database, in the top layer with the test's own
            // settings, so neither the module's settings nor the environment's
            // DATABASE_URL points a persistence test at a database that outlives it.
            String database = a.getStringOrDefault("database", ":memory:").trim();
            if (database.length() == 0) {
                ctx.error(cls, "@DataJpaTest(database) is empty; name a database URL, or "
                        + "leave it out for an in-memory one.");
                return null;
            }
            if (!spec.properties.contains(DATASOURCE_URL)) {
                spec.properties.add(DATASOURCE_URL);
                spec.properties.add(database);
            }
        }
        Object listed = a.get("classes");
        if (listed instanceof List) {
            for (Object o : (List<?>) listed) {
                if (o instanceof Type) {
                    String internal = ((Type) o).getInternalName();
                    AnnotatedClass config = ctx.lookup(internal);
                    if (config == null || config.getClassAnnotation(TEST_CONFIGURATION) == null) {
                        ctx.error(cls, spec.annotationName + "(classes) lists "
                                + internal.replace('/', '.')
                                + ", which is not a @TestConfiguration of this module's tests.");
                        return null;
                    }
                    spec.configurations.add(internal);
                }
            }
        }
        // Static nested @TestConfiguration classes apply to their test, as in Spring
        // -- the class's own, and those of the base class that carries @BackendTest.
        for (AnnotatedClass owner : declaring == cls
                ? Collections.singletonList(cls) : java.util.Arrays.asList(cls, declaring)) {
            String prefix = owner.getInternalName() + "$";
            for (String name : new TreeSet<String>(testClasses)) {
                AnnotatedClass nested = ctx.lookup(name);
                // Directly nested only, as Spring: OuterTest$Nested$Config is the
                // nested test's configuration, not the outer test's.
                if (name.startsWith(prefix) && name.indexOf('$', prefix.length()) < 0
                        && nested != null
                        && nested.getClassAnnotation(TEST_CONFIGURATION) != null
                        && !spec.configurations.contains(name)) {
                    spec.configurations.add(name);
                }
            }
        }
        for (AnnotatedClass c : hierarchy(cls)) {
            for (FieldInfo f : c.getFields()) {
                if (f.getAnnotation(MOCKITO_BEAN) != null) {
                    Type t = Type.getType(f.getDescriptor());
                    if (t.getSort() != Type.OBJECT) {
                        ctx.error(cls, "@MockitoBean " + f.getName() + " is a " + t.getClassName()
                                + "; only an object type can be mocked.");
                        return null;
                    }
                    spec.mocks.add(new String[] {f.getName(), t.getInternalName()});
                }
            }
        }
        StringBuilder key = new StringBuilder();
        key.append(spec.configurations).append('|').append(spec.properties).append('|')
           .append(spec.profile).append('|').append(spec.webEnvironment).append('|');
        List<String> mockTypes = new ArrayList<String>();
        for (String[] m : spec.mocks) {
            // The field name too: it names the mock bean when the type alone does
            // not pick one, so two classes mocking one type under different names
            // are different contexts.
            mockTypes.add(m[1] + " " + m[0]);
        }
        Collections.sort(mockTypes);
        key.append(mockTypes);
        // A test that injects the database starts one the application alone may
        // not: sharing a context started without it would hand that test null.
        key.append('|').append(testInjectsDatabase(spec));
        key.append('|').append(spec.slice).append(spec.sliceScope).append('|')
           .append(spec.features).append('|').append(spec.rollback);
        if (!spec.dynamicProperties.isEmpty()) {
            // Values known only when it starts: an application of its own.
            key.append("|dynamic:").append(cls.getBinaryName());
        }
        spec.key = key.toString();
        return spec;
    }

    /// The class in `cls`'s hierarchy that carries `@BackendTest` -- `cls` itself or
    /// the nearest superclass, since the annotation is inherited -- or null.
    private AnnotatedClass backendTestOf(AnnotatedClass cls) {
        for (AnnotatedClass c : hierarchy(cls)) {
            if (testAnnotation(c) != null) {
                return c;
            }
        }
        return null;
    }

    /// Reads `@BackendTest(features)` into `spec`.
    private boolean features(Spec spec, Object listed) {
        if (!(listed instanceof List)) {
            return true;
        }
        for (Object o : (List<?>) listed) {
            String name = BackendBeans.enumName(o, null);
            if (name == null || !java.util.Arrays.asList(FEATURES).contains(name)) {
                ctx.error(spec.test, "@BackendTest(features) names " + name
                        + ", which is not a BackendTest.Feature.");
                return false;
            }
            spec.features.add(name);
        }
        return true;
    }

    /// The features `spec` starts its application with, AS_PACKAGED expanded to
    /// what the packaged server's entry point links.
    private Set<String> features(Spec spec, BackendSettings settings) {
        Set<String> out = new TreeSet<String>(spec.features);
        if (out.remove("AS_PACKAGED")) {
            if (settings.management) {
                out.add("MANAGEMENT");
            }
            if (settings.mcp || spec.model.hasTools()) {
                out.add("MCP");
            }
            if ("true".equals(settings.values.get(BackendSettings.TELEMETRY_KEY))
                    || telemetryClass() != null) {
                out.add("TELEMETRY");
            }
        }
        return out;
    }

    /// The application class carrying `@OpenTelemetry`, or null.
    private AnnotationValues telemetryClass() {
        for (String internal : mainClasses) {
            AnnotationValues a = mainAnnotation(internal,
                    RestControllerAnnotationProcessor.OPEN_TELEMETRY);
            if (a != null) {
                return a;
            }
        }
        return null;
    }

    /// The service name the exporters report, as a Java expression.
    private String telemetryServiceName() {
        AnnotationValues a = telemetryClass();
        String name = a == null ? "" : a.getStringOrDefault("serviceName", "").trim();
        return name.length() == 0 ? "null" : quote(name);
    }

    /// An application class's annotation, or null when the class is not one of
    /// the main build's.
    private AnnotationValues mainAnnotation(String internal, String descriptor) {
        AnnotatedClass c = mainClasses.contains(internal) ? ctx.lookup(internal) : null;
        return c == null ? null : c.getClassAnnotation(descriptor);
    }

    private boolean isController(String internal) {
        return mainAnnotation(internal, BackendBeans.REST_CONTROLLER) != null
                || mainAnnotation(internal, BackendBeans.MVC_CONTROLLER) != null;
    }

    /// Whether `internal` is, or inherits, `type`.
    private boolean isA(String internal, String type) {
        Set<String> seen = new HashSet<String>();
        List<String> todo = new ArrayList<String>();
        todo.add(internal);
        while (!todo.isEmpty()) {
            String n = todo.remove(todo.size() - 1);
            if (n == null || !seen.add(n)) {
                continue;
            }
            if (n.equals(type)) {
                return true;
            }
            AnnotatedClass c = ctx.lookupWithDependencies(n);
            if (c != null) {
                todo.add(c.getSuperInternalName());
                todo.addAll(c.getInterfaceInternalNames());
            }
        }
        return false;
    }

    /// The scope of a `@WebMvcTest`: the controllers it names (every one when
    /// it names none), the advice and the request hooks, and its includes.
    private boolean webSlice(Spec spec, AnnotatedClass cls, AnnotationValues a) {
        List<Object> named = new ArrayList<Object>();
        for (String attr : new String[] {"value", "controllers"}) {
            Object listed = a.get(attr);
            if (listed instanceof List) {
                named.addAll((List<?>) listed);
            }
        }
        for (Object o : named) {
            if (!(o instanceof Type)) {
                continue;
            }
            String internal = ((Type) o).getInternalName();
            if (!isController(internal)) {
                ctx.error(cls, "@WebMvcTest names " + internal.replace('/', '.')
                        + ", which is not a @RestController or @Controller of this module.");
                return false;
            }
            spec.sliceScope.add(internal);
        }
        for (String internal : mainClasses) {
            if (named.isEmpty() && isController(internal)) {
                spec.sliceScope.add(internal);
            }
            if (mainAnnotation(internal, BackendExceptionHandlers.CONTROLLER_ADVICE) != null
                    || mainAnnotation(internal, BackendExceptionHandlers.REST_CONTROLLER_ADVICE)
                    != null
                    || isA(internal, BackendWiringWriter.INTERCEPTOR_TYPE)
                    || isA(internal, BackendWiringWriter.RESOLVER_TYPE)) {
                spec.sliceScope.add(internal);
            }
        }
        return includes(spec, cls, a.get("includes"));
    }

    /// Adds a slice's `includes` to its scope; each must be an application class.
    private boolean includes(Spec spec, AnnotatedClass cls, Object listed) {
        if (!(listed instanceof List)) {
            return true;
        }
        for (Object o : (List<?>) listed) {
            if (!(o instanceof Type)) {
                continue;
            }
            String internal = ((Type) o).getInternalName();
            if (!mainClasses.contains(internal)) {
                ctx.error(cls, spec.annotationName + "(includes) lists "
                        + internal.replace('/', '.') + ", which is not a class of this module's "
                        + "application; a test bean belongs in a @TestConfiguration.");
                return false;
            }
            spec.sliceScope.add(internal);
        }
        return true;
    }

    /// The backend test annotation `cls` itself carries, or null. A class
    /// carrying two is refused by [#spec].
    private static String testAnnotation(AnnotatedClass cls) {
        for (String a : TEST_ANNOTATIONS) {
            if (cls.getClassAnnotation(a) != null) {
                return a;
            }
        }
        return null;
    }

    /// The class and its superclasses that the build can see, subclass first.
    private List<AnnotatedClass> hierarchy(AnnotatedClass cls) {
        List<AnnotatedClass> out = new ArrayList<AnnotatedClass>();
        AnnotatedClass c = cls;
        while (c != null && out.size() < 32) {
            out.add(c);
            String sup = c.getSuperInternalName();
            c = sup == null || "java/lang/Object".equals(sup) ? null : ctx.lookup(sup);
        }
        return out;
    }

    // --------------------------------------------------- standalone routers

    static final String STANDALONE_ATTRIBUTE = "cn1.backend.test.standalone";
    static final String STANDALONE_ROUTERS = "cn1app.test.Cn1StandaloneRouters";
    static final String STANDALONE_SERVICE =
            "META-INF/services/com.codename1.impl.backend.test.StandaloneRouters";

    /// `MockMvcBuilders.standaloneSetup` matches a controller to its generated
    /// router through this class, an `instanceof` per controller, named in a
    /// service file of the test output: no reflection, and nothing of it in the
    /// application's own classes.
    private void standaloneRouters() throws ProcessingException {
        File service = new File(ctx.getOutputClassDir(), STANDALONE_SERVICE);
        if (routers.isEmpty() || !Boolean.TRUE.equals(ctx.getAttribute(STANDALONE_ATTRIBUTE))) {
            if (service.isFile() && !service.delete()) {
                ctx.getLog().warn("could not remove the stale " + STANDALONE_SERVICE);
            }
            return;
        }
        StringBuilder sb = new StringBuilder("package cn1app.test;\n\n");
        sb.append("// Generated: the routers MockMvcBuilders.standaloneSetup uses. Do not edit.\n");
        sb.append("public final class Cn1StandaloneRouters extends "
                + "com.codename1.impl.backend.test.StandaloneRouters {\n");
        sb.append("    protected com.codename1.backend.HttpServer.Handler router(Object controller) {\n");
        // A controller this package cannot name -- Spring allows a package
        // private one -- is reached through a helper generated into its own
        // package; one no generated code can name (a private nested class, the
        // default package) is left out, and StandaloneRouters.of names it.
        Map<String, StringBuilder> packaged = new LinkedHashMap<String, StringBuilder>();
        for (BackendWiringWriter.Router r : routers) {
            String controller = r.controllerBinary.replace('$', '.');
            String check = "        if (controller instanceof " + controller + ") {\n"
                    + "            return new " + r.routerBinary.replace('$', '.') + "((" + controller
                    + ") controller);\n        }\n";
            int dot = r.controllerBinary.lastIndexOf('.');
            if (publiclyNamed(r.controllerBinary)) {
                sb.append(check);
            } else if (dot > 0 && r.controllerBinary.indexOf('$') < 0) {
                String pkg = r.controllerBinary.substring(0, dot);
                StringBuilder helper = packaged.get(pkg);
                if (helper == null) {
                    helper = new StringBuilder("package ").append(pkg).append(";\n\n")
                            .append("// Generated: standaloneSetup routers for this package's non-public controllers.\n")
                            .append("public final class Cn1StandaloneRoutersOfPackage {\n")
                            .append("    private Cn1StandaloneRoutersOfPackage() {\n    }\n\n")
                            .append("    public static com.codename1.backend.HttpServer.Handler router(Object controller) {\n");
                    packaged.put(pkg, helper);
                    sb.append("        com.codename1.backend.HttpServer.Handler in").append(packaged.size())
                      .append(" = ").append(pkg).append(".Cn1StandaloneRoutersOfPackage.router(controller);\n")
                      .append("        if (in").append(packaged.size()).append(" != null) {\n            return in")
                      .append(packaged.size()).append(";\n        }\n");
                }
                helper.append(check);
            }
        }
        sb.append("        return null;\n    }\n}\n");
        sources.put(STANDALONE_ROUTERS, sb.toString());
        for (Map.Entry<String, StringBuilder> e : packaged.entrySet()) {
            sources.put(e.getKey() + ".Cn1StandaloneRoutersOfPackage",
                    e.getValue().append("        return null;\n    }\n}\n").toString());
        }
        try {
            java.nio.file.Files.createDirectories(service.getParentFile().toPath());
            java.nio.file.Files.write(service.toPath(),
                    (STANDALONE_ROUTERS + "\n").getBytes(StandardCharsets.US_ASCII));
        } catch (IOException err) {
            throw new ProcessingException("Could not write " + service + ": " + err.getMessage(), err);
        }
    }

    /// True when the class and every class enclosing it are public, so that
    /// generated code in another package can name it.
    private boolean publiclyNamed(String binary) {
        String name = binary;
        while (true) {
            AnnotatedClass cls = ctx.lookup(name.replace('.', '/'));
            if (cls == null || !cls.isPublic()) {
                return false;
            }
            int nested = name.lastIndexOf('$');
            if (nested < 0) {
                return true;
            }
            name = name.substring(0, nested);
        }
    }

    // --------------------------------------------------------- wiring record

    private void readWiringRecord() throws ProcessingException {
        File record = new File(mainOut, RestControllerAnnotationProcessor.WIRING_RESOURCE);
        if (!record.isFile()) {
            return;
        }
        List<String> lines;
        try {
            lines = Files.readAllLines(record.toPath(), StandardCharsets.UTF_8);
        } catch (IOException err) {
            throw new ProcessingException("Could not read " + record + ": " + err.getMessage(), err);
        }
        for (String line : lines) {
            String[] f = line.split("\t", -1);
            if (f.length >= 2 && "package".equals(f[0])) {
                entryPackage = f[1];
            } else if (f.length >= 2 && "mvc-assets".equals(f[0]) && "true".equals(f[1])) {
                ctx.setAttribute("cn1.backend.mvc", Boolean.TRUE);
            } else if (f.length >= 3 && "router".equals(f[0])) {
                routers.add(new BackendWiringWriter.Router(f[1], f[2]));
            } else if (f.length >= 3 && "socket".equals(f[0])) {
                sockets.put(f[1], f[2]);
            } else if (f.length >= 5 && "route".equals(f[0])) {
                routes.add(new String[] {f[1], f[2], f[3], f[4]});
            }
        }
    }

    // -------------------------------------------------------------- contexts

    private void resolveContexts(List<Spec> specs) throws ProcessingException {
        Map<String, List<Spec>> byKey = new LinkedHashMap<String, List<Spec>>();
        for (Spec spec : specs) {
            List<Spec> group = byKey.get(spec.key);
            if (group == null) {
                group = new ArrayList<Spec>();
                byKey.put(spec.key, group);
            }
            group.add(spec);
        }
        Set<String> wiringNames = new LinkedHashSet<String>();
        for (List<Spec> group : byKey.values()) {
            Spec first = group.get(0);
            Set<String> scope = new LinkedHashSet<String>(first.slice == SLICE_NONE
                    ? mainClasses : first.sliceScope);
            scope.addAll(first.configurations);
            BackendBeans whole = null;
            String hint = null;
            if (first.slice != SLICE_NONE) {
                whole = wholeApplication();
                if (whole == null) {
                    return;
                }
                hint = "A " + first.annotationName + " wires " + (first.slice == SLICE_WEB
                        ? "the controllers, their advice and request hooks" : "the repositories")
                        + " and nothing else: list the class in " + first.annotationName
                        + "(includes), replace it with a @MockitoBean, or declare it in a "
                        + "@TestConfiguration.";
            }
            Set<String> weaveable = new LinkedHashSet<String>(first.configurations);
            for (Spec spec : group) {
                for (AnnotatedClass c : hierarchy(spec.test)) {
                    if (testClasses.contains(c.getInternalName())) {
                        weaveable.add(c.getInternalName());
                    }
                }
            }
            BackendBeans model = BackendBeans.forTests(ctx, scope, first.configurations,
                    first.mocks, weaveable, entryPackage, whole, hint);
            if (ctx.hasErrors()) {
                return;
            }
            // The test classes' own fields, which the beans pass does not know:
            // the port, the mocks and the clients a test asks for.
            for (Spec spec : group) {
                for (AnnotatedClass c : hierarchy(spec.test)) {
                    if (!testClasses.contains(c.getInternalName())) {
                        continue;
                    }
                    for (FieldInfo f : c.getFields()) {
                        if (f.isStatic() || f.isFinal()) {
                            continue;
                        }
                        if (f.getAnnotation(LOCAL_SERVER_PORT) != null
                                || f.getAnnotation(MOCKITO_BEAN) != null
                                || f.getAnnotation(BackendBeans.AUTOWIRED) != null) {
                            BackendWeaver.Plan plan = model.plans.get(c.getInternalName());
                            if (plan == null) {
                                plan = new BackendWeaver.Plan(c.getInternalName(), null);
                                model.plans.put(c.getInternalName(), plan);
                            }
                            plan.injectFields.put(f.getName(), f.getDescriptor());
                        }
                    }
                }
            }
            if (!model.syncRules().isEmpty()) {
                BackendBeans.Bean rules = model.syncRulesInUse();
                String refused = rules == null ? "Several beans of this test's application extend"
                        + " com.codename1.backend.sync.SyncRules. Mark the one that answers devices @Primary"
                        : BackendBeans.refuseSyncRules(rules);
                if (refused != null) {
                    ctx.error(first.test, refused);
                }
            }
            model.weaveTests(ctx.getOutputClassDir(), ctx.getClassIndex());
            String pkg = entryPackage != null ? entryPackage : model.entryPackage == null ? ""
                    : model.entryPackage;
            String base = first.test.getBinaryName();
            base = base.substring(base.lastIndexOf('.') + 1).replace('$', '_') + "Cn1TestWiring";
            String simple = base;
            for (int n = 2; !wiringNames.add(simple); n++) {
                simple = base + n;
            }
            String binary = BackendBeans.qualify(pkg, simple);
            List<BackendWiringWriter.Router> sliceRouters = routers;
            Map<String, String> sliceSockets = sockets;
            List<String[]> sliceRoutes = routes;
            if (first.slice != SLICE_NONE) {
                // Only the routes of the controllers the slice has; a router names
                // its controller bean, which a slice that left it out cannot build.
                sliceRouters = new ArrayList<BackendWiringWriter.Router>();
                for (BackendWiringWriter.Router r : routers) {
                    if (first.sliceScope.contains(r.controllerBinary.replace('.', '/'))) {
                        sliceRouters.add(r);
                    }
                }
                sliceSockets = new LinkedHashMap<String, String>();
                for (Map.Entry<String, String> e : sockets.entrySet()) {
                    if (first.sliceScope.contains(e.getValue().replace('.', '/'))) {
                        sliceSockets.put(e.getKey(), e.getValue());
                    }
                }
                sliceRoutes = new ArrayList<String[]>();
                for (String[] r : routes) {
                    if (first.sliceScope.contains(r[3].replace('.', '/'))) {
                        sliceRoutes.add(r);
                    }
                }
            }
            sources.put(binary, new BackendWiringWriter(model).write(pkg, simple, sliceRouters,
                    sliceSockets, sliceRoutes, true));
            for (Spec spec : group) {
                spec.wiringBinary = binary;
                spec.model = model;
            }
        }
    }

    /// The whole application, resolved once, for the slot numbers a slice keeps.
    private BackendBeans wholeApplication;

    private BackendBeans wholeApplication() throws ProcessingException {
        if (wholeApplication == null) {
            wholeApplication = BackendBeans.forTests(ctx, new LinkedHashSet<String>(mainClasses),
                    new TreeSet<String>(), new ArrayList<String[]>(), new TreeSet<String>(),
                    entryPackage);
            if (ctx.hasErrors()) {
                return null;
            }
        }
        return wholeApplication;
    }

    /// `pkg.Name` to `pkg.NameCn1TestContext`, a nested class's `$` written `_`.
    /// Generated class -> the test class it was named after, for [#claim].
    private final Map<String, String> generatedNames = new TreeMap<String, String>();

    /// Records that `generated` is named after `test`, or reports a build error
    /// when another test class already has that name. `$` becomes `_` in a
    /// generated name, so a nested `Outer.Inner` and a top-level `Outer_Inner` in
    /// one package would otherwise both write `Outer_InnerCn1TestContext`, and one
    /// would silently load the other's context. The JVM extension derives the same
    /// name to find a context, so the scheme stays and the collision is refused.
    private boolean claim(String generated, AnnotatedClass test) {
        String previous = generatedNames.get(generated);
        if (previous == null) {
            generatedNames.put(generated, test.getBinaryName());
            return true;
        }
        if (previous.equals(test.getBinaryName())) {
            return true;
        }
        ctx.error(test, test.getSourceName() + " and " + previous.replace('$', '.')
                + " would both generate " + generated + "; rename one of the two test classes.");
        return false;
    }

    static String contextBinary(String testBinary) {
        int dot = testBinary.lastIndexOf('.');
        String pkg = dot < 0 ? "" : testBinary.substring(0, dot + 1);
        return pkg + testBinary.substring(dot + 1).replace('$', '_') + "Cn1TestContext";
    }

    private String context(Spec spec) {
        String binary = contextBinary(spec.test.getBinaryName());
        int dot = binary.lastIndexOf('.');
        String pkg = dot < 0 ? "" : binary.substring(0, dot);
        String simple = binary.substring(dot + 1);
        String testType = spec.test.getSourceName();
        StringBuilder sb = new StringBuilder();
        if (pkg.length() > 0) {
            sb.append("package ").append(pkg).append(";\n\n");
        }
        sb.append("// Generated from @BackendTest ").append(spec.test.getBinaryName())
          .append(". Do not edit.\n");
        sb.append("@com.codename1.backend.annotations.Generated\n");
        sb.append("public final class ").append(simple)
          .append(" implements com.codename1.impl.backend.test.TestContext {\n\n");
        sb.append("    public String key() {\n        return ").append(quote(spec.key))
          .append(";\n    }\n\n");
        BackendSettings settings = BackendSettings.resolve(ctx);
        sb.append("    public String[] compiledSettings() {\n        return ")
          .append(array(settings.flat())).append(";\n    }\n\n");
        List<String> profileSettings = new ArrayList<String>();
        Properties profileFile = RestControllerAnnotationProcessor.profileApplicationProperties(
                ctx, spec.profile);
        if (profileFile != null) {
            for (String k : new TreeSet<String>(profileFile.stringPropertyNames())) {
                profileSettings.add(k);
                profileSettings.add(profileFile.getProperty(k));
            }
        }
        sb.append("    public String[] profileSettings() {\n        return ")
          .append(array(profileSettings)).append(";\n    }\n\n");
        if (spec.dynamicProperties.isEmpty()) {
            sb.append("    public String[] properties() {\n        return ")
              .append(array(spec.properties)).append(";\n    }\n\n");
        } else {
            sb.append("    public String[] properties() {\n")
              .append("        com.codename1.impl.backend.test.DynamicProperties registry =\n")
              .append("                new com.codename1.impl.backend.test.DynamicProperties(")
              .append(array(spec.properties)).append(");\n");
            // A @DynamicPropertySource method may declare checked exceptions, as
            // Spring allows (it invokes it reflectively and rethrows them wrapped);
            // catching Exception is legal even when none of them declares one.
            sb.append("        try {\n");
            for (String call : spec.dynamicProperties) {
                sb.append("            ").append(call).append("(registry);\n");
            }
            sb.append("        } catch (RuntimeException e) {\n            throw e;\n")
              .append("        } catch (Exception e) {\n")
              .append("            throw new IllegalStateException(\"@DynamicPropertySource failed: \" + e, e);\n")
              .append("        }\n");
            sb.append("        return registry.toArray();\n    }\n\n");
        }
        sb.append("    public String profile() {\n        return ").append(quote(spec.profile))
          .append(";\n    }\n\n");
        sb.append("    public int webEnvironment() {\n        return ").append(spec.webEnvironment)
          .append(";\n    }\n\n");
        sb.append("    public boolean requiresDataSource() {\n        return ")
          .append(spec.model.needsDatabase || testInjectsDatabase(spec)).append(";\n    }\n\n");
        sb.append("    public void prepare() {\n");
        if (ctx.lookup(OrmAnnotationProcessor.BACKEND_BOOTSTRAP_BINARY.replace('.', '/')) != null
                || RestControllerAnnotationProcessor.resolveClass(ctx,
                OrmAnnotationProcessor.BACKEND_BOOTSTRAP_BINARY.replace('.', '/')) != null) {
            // What the generated main does first: the daos register here.
            sb.append("        new ").append(OrmAnnotationProcessor.BACKEND_BOOTSTRAP_BINARY)
              .append("();\n");
        }
        String registry = BackendJsonCodecs.REGISTRY.replace('.', '/');
        if (ctx.lookup(registry) != null
                || RestControllerAnnotationProcessor.resolveClass(ctx, registry) != null) {
            // As the generated main installs it: Json.read(body, Release.class).
            sb.append("        com.codename1.impl.backend.JsonCodec.install(new ")
              .append(BackendJsonCodecs.REGISTRY).append("());\n");
        }
        sb.append("    }\n\n");
        sb.append("    public com.codename1.impl.backend.BackendApplication createApplication() {\n")
          .append("        return new ").append(spec.wiringBinary).append("();\n    }\n\n");
        List<String> mockNames = new ArrayList<String>();
        for (BackendBeans.Bean b : spec.model.beans) {
            if (b.mockType != null) {
                mockNames.add(b.name);
            }
        }
        sb.append("    public String[] mockBeans() {\n        return ").append(array(mockNames))
          .append(";\n    }\n\n");
        sb.append("    public void configure(com.codename1.backend.Backend.Builder builder) {\n");
        if (settings.securitySchema) {
            // As the generated main registers it, for a build that asked.
            sb.append("        com.codename1.backend.Migrations.register(")
              .append("com.codename1.backend.security.SecuritySchema.migrations());\n");
        }
        if (spec.model.hasSecurityChains()) {
            // What the generated main does for a build with a chain bean, and
            // named only here: a test application without one links none of it.
            sb.append("        com.codename1.impl.backend.BackendAccess.get().security(builder);\n");
        }
        Set<String> features = features(spec, settings);
        if (features.contains("TELEMETRY")) {
            // The exporters as the generated main installs them, named only by a
            // test that asked: one that did not links none of OTLP.
            String name = telemetryServiceName();
            sb.append("        builder.tracing(new com.codename1.backend.otel.OtlpTracer(")
              .append(name).append("))\n               .metrics(new com.codename1.backend.otel."
                      + "OtlpMetricExporter(").append(name).append("));\n");
        }
        if (features.contains("MANAGEMENT")) {
            sb.append("        com.codename1.impl.backend.BackendAccess.get().management(builder);\n");
        }
        if (features.contains("MCP")) {
            sb.append("        com.codename1.impl.backend.BackendAccess.get().mcp(builder, null);\n");
        }
        sb.append("    }\n\n");
        sb.append("    public boolean rollsBack() {\n        return ").append(spec.rollback)
          .append(";\n    }\n\n");
        sb.append("    public String[] securityContext(String method) {\n");
        Set<String> described = new LinkedHashSet<String>();
        for (AnnotatedClass c : methodHierarchy(spec.test)) {
            for (MethodInfo m : c.getMethods()) {
                if (!carries(m, JUNIT_TEST) || !described.add(m.getName())) {
                    continue;
                }
                List<String> who = securitySpec(spec.test, m);
                if (who != null) {
                    sb.append("        if (").append(quote(m.getName())).append(".equals(method)) {\n")
                      .append("            return ").append(array(who)).append(";\n        }\n");
                }
            }
        }
        sb.append("        return null;\n    }\n\n");
        sb.append("    public void inject(Object test, com.codename1.impl.backend.test.TestEnvironment "
                + "environment) throws Exception {\n");
        sb.append("        if (!(test instanceof ").append(testType).append(")) {\n")
          .append("            throw new IllegalArgumentException(\"Not a ").append(testType)
          .append(": \" + test);\n        }\n");
        sb.append("        ").append(testType).append(" t = (").append(testType).append(") test;\n");
        Set<String> injectedNames = new LinkedHashSet<String>();
        for (AnnotatedClass c : hierarchy(spec.test)) {
            for (FieldInfo f : c.getFields()) {
                if (f.isStatic() || f.isFinal()) {
                    continue;
                }
                String value = injection(spec, c, f);
                if (value == null) {
                    continue;
                }
                if (!injectedNames.add(f.getName())) {
                    // The rule the main build applies to beans, for the same reason:
                    // a field is injected through a public setter named after it, so
                    // two of one name in a hierarchy are one virtual method -- the
                    // subclass's field was set twice and the superclass's never.
                    ctx.error(c, c.getSourceName() + "." + f.getName() + " has the name of "
                            + "another injected field of " + spec.test.getSourceName()
                            + "'s class hierarchy, and the build injects a field through a "
                            + "setter named after it. Rename one.");
                    continue;
                }
                sb.append("        t.").append(BackendWeaver.INJECT_PREFIX).append(f.getName())
                  .append('(').append(value).append(");\n");
            }
        }
        sb.append("    }\n}\n");
        return sb.toString();
    }

    /// Whether the test itself injects the database -- an @Autowired DataSource or
    /// EntityManager -- which starts one even when the application has nothing
    /// that needs it: the field would otherwise be filled with null instead of the
    /// development profile's in-memory database.
    /// Whether a test field of type `internal` is filled with a repository: a
    /// `@Repository` interface no bean of the application implements.
    private boolean repositoryField(String internal) {
        AnnotatedClass c = ctx.lookupWithDependencies(internal);
        return c != null && c.isInterface()
                && c.getClassAnnotation(RepositoryGenerator.REPOSITORY) != null;
    }

    private boolean testInjectsDatabase(Spec spec) {
        for (AnnotatedClass c : hierarchy(spec.test)) {
            for (FieldInfo f : c.getFields()) {
                if (f.isStatic() || f.isFinal() || f.getAnnotation(BackendBeans.AUTOWIRED) == null
                        || f.getAnnotation(MOCKITO_BEAN) != null) {
                    continue;
                }
                Type t = Type.getType(f.getDescriptor());
                if (t.getSort() == Type.OBJECT && (BackendBeans.DATASOURCE_TYPE.equals(t.getInternalName())
                        || BackendBeans.ENTITIES_TYPE.equals(t.getInternalName())
                        || repositoryField(t.getInternalName()))) {
                    return true;
                }
            }
        }
        return false;
    }

    /// The expression a test field is filled with, or null when it is not injected.
    private String injection(Spec spec, AnnotatedClass owner, FieldInfo f) {
        Type t = Type.getType(f.getDescriptor());
        String where = owner.getSourceName() + "." + f.getName();
        if (f.getAnnotation(LOCAL_SERVER_PORT) != null) {
            if (t.getSort() != Type.INT) {
                ctx.error(owner, "@LocalServerPort " + where + " is a " + t.getClassName()
                        + "; a port is an int.");
                return null;
            }
            return "environment.port()";
        }
        boolean mock = f.getAnnotation(MOCKITO_BEAN) != null;
        AnnotationValues autowired = f.getAnnotation(BackendBeans.AUTOWIRED);
        if (!mock && autowired == null) {
            return null;
        }
        if (t.getSort() != Type.OBJECT) {
            ctx.error(owner, where + " is a " + t.getClassName() + ", which no bean is.");
            return null;
        }
        String type = t.getInternalName();
        String source = t.getClassName().replace('$', '.');
        if (!mock) {
            if ("com/codename1/backend/test/MockMvc".equals(type)) {
                return "environment.mockMvc()";
            }
            if ("com/codename1/backend/test/TestRestTemplate".equals(type)) {
                return "environment.restTemplate()";
            }
            if ("com/codename1/backend/Backend".equals(type)) {
                return "environment.backend()";
            }
            if (BackendBeans.CONFIG_TYPE.equals(type)) {
                return "environment.backend().getConfig()";
            }
            if (BackendBeans.DATASOURCE_TYPE.equals(type)) {
                return "environment.backend().getDataSource()";
            }
            if (BackendBeans.ENTITIES_TYPE.equals(type)) {
                return "environment.backend().getEntityManager()";
            }
            if ("com/codename1/orm/session/Session".equals(type)) {
                // The session the application's beans are injected: it forwards to
                // the calling thread's transaction -- the test method's, in a
                // rolled-back test -- and reads outside one (#6240).
                return "new com.codename1.impl.backend.TransactionSession("
                        + "environment.backend().getEntityManager())";
            }
        }
        AnnotationValues qualifier = f.getAnnotation(BackendBeans.QUALIFIER);
        if (!mock && qualifier == null && repositoryField(type)) {
            boolean implemented = false;
            for (BackendBeans.Bean b : spec.model.beans) {
                implemented |= b.types.contains(type);
            }
            if (!implemented) {
                // As the application's own beans get one: the factory the ORM's
                // bootstrap registered, over a session that forwards to the
                // calling thread's transaction -- the test method's, in a
                // @DataJpaTest.
                return "com.codename1.orm.repository.Repositories.create(" + source
                        + ".class, new com.codename1.impl.backend.TransactionSession("
                        + "environment.backend().getEntityManager()))";
            }
        }
        String wanted = qualifier == null ? null : qualifier.getStringOrDefault("value", "");
        List<BackendBeans.Bean> candidates = new ArrayList<BackendBeans.Bean>();
        for (BackendBeans.Bean b : spec.model.beans) {
            if (b.types.contains(type) && (!mock || b.mockType != null)
                    && (wanted == null || wanted.length() == 0 || wanted.equals(b.name))) {
                candidates.add(b);
            }
        }
        BackendBeans.Bean chosen = null;
        if (candidates.size() == 1) {
            chosen = candidates.get(0);
        } else {
            for (BackendBeans.Bean b : candidates) {
                if (b.primary) {
                    chosen = chosen == null ? b : null;
                }
            }
        }
        if (chosen == null) {
            boolean required = autowired == null || autowired.getBoolOrDefault("required", true);
            if (candidates.isEmpty() && !required) {
                return null;
            }
            ctx.error(owner, where + " needs a " + source + ", and "
                    + (candidates.isEmpty() ? "no bean of this test's application has that type."
                    : candidates.size() + " beans could fill it; name one with @Qualifier or mark "
                    + "one @Primary."));
            return null;
        }
        return "(" + source + ") environment.bean(" + quote(chosen.name) + ")";
    }

    // --------------------------------------------------------------- runners

    /// Writes the compiled runner of one test class; false when it has no tests.
    private boolean runner(AnnotatedClass cls, Spec spec) {
        if (cls.isAbstract() || cls.isInterface() || cls.isSynthetic()) {
            return false;
        }
        List<AnnotatedClass> chain = methodHierarchy(cls);
        List<MethodInfo> tests = new ArrayList<MethodInfo>();
        OverrideScan seen = new OverrideScan(chain);
        java.util.IdentityHashMap<MethodInfo, AnnotatedClass> owners =
                new java.util.IdentityHashMap<MethodInfo, AnnotatedClass>();
        for (AnnotatedClass c : chain) {
            for (MethodInfo m : c.getMethods()) {
                if (carries(m, JUNIT_TEST)) {
                    // -Dtest=Class#method narrows the JVM run to that method; the
                    // compiled run runs the same ones.
                    if (!seen.covers(c, m) && (selection == null
                            || selection.test(cls.getBinaryName() + "#" + m.getName()))) {
                        tests.add(m);
                        owners.put(m, c);
                    }
                }
                // An override without @Test is not a test, and it hides the
                // superclass's: JUnit runs neither. Collected anyway, the
                // generated call would dispatch to the override.
                seen.declare(c, m);
            }
        }
        if (tests.isEmpty()) {
            return false;
        }
        String testType = cls.getSourceName();
        String binary = cls.getBinaryName();
        String runnerBinary = binary.replace('$', '_') + "Cn1TestRunner";
        if (!claim(runnerBinary, cls)) {
            return false;
        }
        int dot = runnerBinary.lastIndexOf('.');
        String pkg = dot < 0 ? "" : runnerBinary.substring(0, dot);
        String simple = runnerBinary.substring(dot + 1);
        String skip = null;
        AnnotationValues classDisabled = annotation(cls.getClassAnnotations(), JUNIT_DISABLED);
        if (classDisabled != null) {
            skip = "disabled: " + classDisabled.getStringOrDefault("value", "");
        }
        List<AnnotatedClass> outers = null;
        if (skip == null && (cls.getClassAnnotation(JUNIT_NESTED) != null || isInner(cls))) {
            outers = enclosing(cls);
            if (outers == null || cls.getClassAnnotation(JUNIT_NESTED) == null) {
                skip = "an inner test class runs only as a @Nested class of a test class "
                        + "whose enclosing classes have one constructor, without arguments";
            } else if (spec != null && spec.test != cls && nestedWithInjectedFields(cls, outers) != null) {
                // Neither run injects them -- the JVM extension leaves a nested
                // instance alone -- so this is an error, not a run that differs.
                // That holds for a @Nested class between the outermost and this
                // one as much as for this one.
                AnnotatedClass injected = nestedWithInjectedFields(cls, outers);
                ctx.error(cls, injected.getSourceName() + " is @Nested and declares @Autowired "
                        + "fields; a nested test uses its enclosing test's application, so "
                        + "declare them on " + outers.get(0).getSourceName());
                return false;
            } else {
                for (AnnotatedClass o : outers) {
                    AnnotationValues d = annotation(o.getClassAnnotations(), JUNIT_DISABLED);
                    if (d != null) {
                        skip = "disabled: " + d.getStringOrDefault("value", "");
                    }
                }
            }
        }
        if (skip != null) {
            // already decided
        } else if (spec != null && !spec.mocks.isEmpty()) {
            skip = "@MockitoBean needs Mockito, which runs only on the JVM";
        } else if (outers == null && !hasNoArgConstructor(cls)) {
            skip = "a test class needs exactly one constructor, without arguments";
        }
        StringBuilder sb = new StringBuilder();
        if (pkg.length() > 0) {
            sb.append("package ").append(pkg).append(";\n\n");
        }
        sb.append("// Generated from the tests of ").append(binary).append(". Do not edit.\n");
        sb.append("@com.codename1.backend.annotations.Generated\n");
        sb.append("public final class ").append(simple).append(" {\n");
        sb.append("    private static final String CLS = ").append(quote(binary)).append(";\n\n");
        sb.append("    private ").append(simple).append("() {\n    }\n\n");
        sb.append("    public static void run() {\n");
        if (skip != null) {
            for (MethodInfo m : tests) {
                sb.append("        com.codename1.impl.backend.test.TestRun.skipped(CLS, ")
                  .append(quote(m.getName())).append(", ").append(quote(skip)).append(");\n");
            }
            sb.append("    }\n}\n");
            sources.put(runnerBinary, sb.toString());
            skippedClasses.put(binary, skip);
            runners.add(runnerBinary);
            return true;
        }
        List<MethodInfo> beforeAll = lifecycle(chain, JUNIT_BEFORE_ALL, true, true, owners);
        List<MethodInfo> afterAll = lifecycle(chain, JUNIT_AFTER_ALL, true, false, owners);
        sb.append("        boolean ready = true;\n");
        sb.append("        String notReady = \"@BeforeAll failed\";\n");
        for (MethodInfo m : beforeAll) {
            // An assumption that does not hold aborts the class, as JUnit aborts the
            // container: its tests are skipped, not failed, so an environment-gated
            // class has the same result in both runs.
            sb.append("        if (ready) {\n            try {\n                ")
              .append(call(owners.get(m), m, pkg, testType)).append(";\n")
              .append("            } catch (Throwable err) {\n")
              .append(RETHROW_UNRECOVERABLE)
              .append("                if (com.codename1.impl.backend.test.TestRun.isAbort(err)) {\n")
              .append("                    notReady = ").append(quote("@BeforeAll " + m.getName() + " aborted: "))
              .append(" + err.getMessage();\n")
              .append("                } else {\n")
              .append("                    com.codename1.impl.backend.test.TestRun.lifecycleFailed(CLS, ")
              .append(quote("@BeforeAll " + m.getName())).append(", err);\n")
              .append("                }\n")
              .append("                ready = false;\n            }\n        }\n");
        }
        int index = 0;
        for (MethodInfo m : tests) {
            // Composed too, as JUnit finds it: @Fast @Disabled-meta skips on both runs.
            AnnotationValues disabled = annotation(m.getAnnotations(), JUNIT_DISABLED);
            if (disabled != null) {
                sb.append("        com.codename1.impl.backend.test.TestRun.skipped(CLS, ")
                  .append(quote(m.getName())).append(", ")
                  .append(quote("disabled: " + disabled.getStringOrDefault("value", "")))
                  .append(");\n");
            } else {
                sb.append("        if (ready) {\n            t").append(index).append("();\n")
                  .append("        } else {\n")
                  .append("            com.codename1.impl.backend.test.TestRun.skipped(CLS, ")
                  .append(quote(m.getName())).append(", notReady);\n        }\n");
            }
            index++;
        }
        for (MethodInfo m : afterAll) {
            sb.append("        try {\n            ").append(call(owners.get(m), m, pkg, testType))
              .append(";\n        } catch (Throwable err) {\n")
              .append(RETHROW_UNRECOVERABLE)
              .append("            com.codename1.impl.backend.test.TestRun.lifecycleFailed(CLS, ")
              .append(quote("@AfterAll " + m.getName())).append(", err);\n        }\n");
        }
        sb.append("    }\n\n");
        List<MethodInfo> beforeEach = lifecycle(chain, JUNIT_BEFORE_EACH, false, true, owners);
        List<MethodInfo> afterEach = lifecycle(chain, JUNIT_AFTER_EACH, false, false, owners);
        index = 0;
        String afterSecurity = "";
        for (MethodInfo m : tests) {
            checkCallable(cls, m, false);
            sb.append("    private static void t").append(index++).append("() {\n");
            sb.append("        long started = com.codename1.impl.backend.test.TestRun.started();\n");
            sb.append("        ").append(testType).append(" test = null;\n");
            if (outers != null) {
                for (int o = 0; o < outers.size(); o++) {
                    sb.append("        ").append(outers.get(o).getSourceName()).append(" outer")
                      .append(o).append(" = null;\n");
                }
            }
            sb.append("        Throwable failure = null;\n");
            sb.append("        try {\n");
            String injected = "test";
            if (outers == null) {
                sb.append("            test = new ").append(testType).append("();\n");
            } else {
                // Outermost first, each the enclosing instance of the next, as
                // JUnit builds a @Nested test.
                for (int o = 0; o < outers.size(); o++) {
                    AnnotatedClass oc = outers.get(o);
                    sb.append("            outer").append(o).append(" = ").append(o == 0 ? "new " + oc.getSourceName() + "()"
                              : "outer" + (o - 1) + ".new " + innerName(oc) + "()").append(";\n");
                }
                sb.append("            test = outer").append(outers.size() - 1).append(".new ")
                  .append(innerName(cls)).append("();\n");
                injected = "outer0";
            }
            if (spec != null) {
                String contextOf = spec.test.getBinaryName();
                sb.append("            ").append(contextBinary(contextOf)).append(" context = new ")
                  .append(contextBinary(contextOf)).append("();\n");
                sb.append("            context.inject(").append(injected)
                  .append(", com.codename1.impl.backend.test.TestContexts.acquire(context));\n");
            }
            if (outers != null) {
                for (int o = 0; o < outers.size(); o++) {
                    for (MethodInfo b : lifecycle(methodHierarchy(outers.get(o)), JUNIT_BEFORE_EACH,
                            false, true, owners)) {
                        sb.append("            ").append(call(owners.get(b), b, pkg, "outer" + o))
                          .append(";\n");
                    }
                }
            }
            // Who the test runs as, written down here as a literal: the JUnit
            // extension asks the generated context instead, and a runner whose
            // tests name nobody links none of the security layer.
            List<String> who = securitySpec(cls, m);
            if (who != null && spec == null) {
                ctx.error(cls, cls.getSourceName() + "." + m.getName() + " carries "
                        + "@WithMockUser or @WithAnonymousUser, which act on the requests of "
                        + "a @BackendTest; this class is not one.");
                who = null;
            }
            if (who != null) {
                sb.append("            com.codename1.impl.backend.test.TestSecurity.apply(")
                  .append(array(who)).append(");\n");
            }
            for (MethodInfo b : beforeEach) {
                sb.append("            ").append(call(owners.get(b), b, pkg, "test")).append(";\n");
            }
            if (spec != null && spec.rollback
                    && !nonTransactional(annotation(m.getAnnotations(), BackendBeans.TRANSACTIONAL))) {
                // The test method alone in the transaction, as the JUnit
                // extension runs it: the @BeforeEach methods above and the
                // @AfterEach ones below see the database as it was.
                sb.append("            final ").append(testType).append(" body = test;\n");
                sb.append("            com.codename1.impl.backend.test.TestTransactions.rollingBack("
                        + "new com.codename1.impl.backend.test.TestTransactions.Body() {\n"
                        + "                public void run() throws Throwable {\n"
                        + "                    ").append(call(owners.get(m), m, pkg, "body"))
                  .append(";\n                }\n            });\n");
            } else {
                sb.append("            ").append(call(owners.get(m), m, pkg, "test")).append(";\n");
            }
            sb.append("        } catch (Throwable err) {\n").append(RETHROW_UNRECOVERABLE)
              .append("            failure = err;\n        }\n");
            if (who != null) {
                // Before the @AfterEach methods would be Spring's order reversed;
                // after them, so a teardown still acts as the test's user.
                afterSecurity = "        com.codename1.impl.backend.test.TestSecurity.clear();\n";
            } else {
                afterSecurity = "";
            }
            if (!afterEach.isEmpty()) {
                sb.append("        if (test != null) {\n");
                for (MethodInfo a : afterEach) {
                    sb.append("            try {\n                ").append(call(owners.get(a), a, pkg, "test"))
                      .append(";\n            } catch (Throwable err) {\n")
                      .append(RETHROW_UNRECOVERABLE)
                      // A real teardown failure fails the test even after an
                      // assumption aborted it, as JUnit reports it.
                      .append("                if (failure == null || (com.codename1.impl.backend.test.TestRun"
                              + ".isAbort(failure) && !com.codename1.impl.backend.test.TestRun.isAbort(err))) {\n")
                      .append("                    failure = err;\n                }\n")
                      .append("            }\n");
                }
                sb.append("        }\n");
            }
            if (outers != null) {
                sb.append(outerTeardown(outers, owners, pkg));
            }
            sb.append(afterSecurity);
            // Reported under the method name, never @DisplayName: Surefire's default
            // XML names JVM tests the same way, so the two runs' reports line up.
            sb.append("        com.codename1.impl.backend.test.TestRun.finished(CLS, ")
              .append(quote(m.getName())).append(", started, failure);\n    }\n\n");
        }
        sb.append("}\n");
        sources.put(runnerBinary, sb.toString());
        runners.add(runnerBinary);
        return true;
    }

    /// Who a test method runs as -- its own `@WithMockUser` or
    /// `@WithAnonymousUser`, else the nearest one on its class or a superclass --
    /// as the argument `TestSecurity.apply` takes; null when there is neither.
    private List<String> securitySpec(AnnotatedClass cls, MethodInfo m) {
        AnnotationValues user = annotation(m.getAnnotations(), WITH_MOCK_USER);
        AnnotationValues anonymous = annotation(m.getAnnotations(), WITH_ANONYMOUS_USER);
        String where = cls.getSourceName() + "." + m.getName();
        if (user == null && anonymous == null) {
            for (AnnotatedClass c : hierarchy(cls)) {
                user = annotation(c.getClassAnnotations(), WITH_MOCK_USER);
                anonymous = annotation(c.getClassAnnotations(), WITH_ANONYMOUS_USER);
                if (user != null || anonymous != null) {
                    where = c.getSourceName();
                    break;
                }
            }
        }
        if (user != null && anonymous != null) {
            ctx.error(cls, where + " carries both @WithMockUser and @WithAnonymousUser; a "
                    + "test runs as one or the other.");
            return null;
        }
        List<String> out = new ArrayList<String>();
        if (anonymous != null) {
            out.add("anonymous");
            return out;
        }
        if (user == null) {
            return null;
        }
        String name = user.getStringOrDefault("username", "");
        if (name.length() == 0) {
            name = user.getStringOrDefault("value", "user");
        }
        if (name.length() == 0) {
            ctx.error(cls, "@WithMockUser on " + where + " names no user.");
            return null;
        }
        out.add("user");
        out.add(name);
        out.add(user.getStringOrDefault("password", "password"));
        List<String> authorities = stringList(user.get("authorities"));
        List<String> roles = user.get("roles") == null ? java.util.Arrays.asList("USER")
                : stringList(user.get("roles"));
        if (authorities.isEmpty()) {
            for (String role : roles) {
                if (role.startsWith("ROLE_")) {
                    ctx.error(cls, "@WithMockUser on " + where + " names the role \"" + role
                            + "\"; roles cannot start with ROLE_, which is added. Got " + role);
                    return null;
                }
                out.add("ROLE_" + role);
            }
        } else if (!(roles.size() == 1 && "USER".equals(roles.get(0)))) {
            ctx.error(cls, "@WithMockUser on " + where + " gives both roles and authorities; "
                    + "authorities replace roles, so give one of them.");
            return null;
        } else {
            out.addAll(authorities);
        }
        return out;
    }

    private static List<String> stringList(Object value) {
        List<String> out = new ArrayList<String>();
        if (value instanceof List) {
            for (Object o : (List<?>) value) {
                out.add(String.valueOf(o));
            }
        } else if (value instanceof String) {
            out.add((String) value);
        }
        return out;
    }

    /// The lifecycle methods of a kind across the hierarchy: superclass first for
    /// a "before", subclass first for an "after", as JUnit orders them.
    private List<MethodInfo> lifecycle(List<AnnotatedClass> chain, String annotation,
                                       boolean isStatic, boolean superFirst,
                                       java.util.Map<MethodInfo, AnnotatedClass> owners) {
        List<MethodInfo> out = new ArrayList<MethodInfo>();
        OverrideScan seen = new OverrideScan(chain);
        for (AnnotatedClass c : chain) {
            List<MethodInfo> level = new ArrayList<MethodInfo>();
            for (MethodInfo m : c.getMethods()) {
                if (!carries(m, annotation)) {
                    // As for tests: an unannotated override or hiding method is
                    // what JUnit sees, and it is not a lifecycle method.
                    seen.declare(c, m);
                    continue;
                }
                boolean covered = seen.covers(c, m);
                seen.declare(c, m);
                if (!covered) {
                    owners.put(m, c);
                    if (m.isStatic() != isStatic) {
                        ctx.error(c, m.getName() + " is " + (isStatic ? "not " : "")
                                + "static; " + annotation.substring(annotation.lastIndexOf('/') + 1,
                                annotation.length() - 1) + " methods are "
                                + (isStatic ? "static." : "instance methods."));
                        continue;
                    }
                    checkCallable(c, m, isStatic);
                    level.add(m);
                }
            }
            if (superFirst) {
                out.addAll(0, level);
            } else {
                out.addAll(level);
            }
        }
        return out;
    }

    /// Whether `m` carries `annotation` directly or through a composed annotation
    /// -- one whose own type is annotated with it, at any depth -- as JUnit finds
    /// `@Test` and the lifecycle annotations. A composed annotation the build
    /// cannot see (from a library jar rather than this module) is not followed.
    private boolean carries(MethodInfo m, String annotation) {
        return annotation(m.getAnnotations(), annotation) != null;
    }

    /// Collects the `@DynamicPropertySource` methods of `cls` and its superclasses,
    /// superclass first as Spring calls them; false after reporting one the
    /// generated context cannot call.
    private boolean dynamicProperties(Spec spec, AnnotatedClass cls) {
        List<AnnotatedClass> chain = new ArrayList<AnnotatedClass>(methodHierarchy(cls));
        Collections.reverse(chain);
        String testPkg = packageOf(cls.getBinaryName());
        boolean ok = true;
        for (AnnotatedClass c : chain) {
            for (MethodInfo m : c.getMethods()) {
                if (!carries(m, DYNAMIC_PROPERTY_SOURCE)) {
                    continue;
                }
                String where = c.getSourceName() + "." + m.getName();
                if (!m.isStatic() || !DYNAMIC_PROPERTY_DESCRIPTOR.equals(m.getDescriptor())) {
                    ctx.error(c, "@DynamicPropertySource " + where + " must be static and take one "
                            + "DynamicPropertyRegistry.");
                    ok = false;
                } else if (m.isPrivate() || (!m.isPublic() && !packageOf(c.getBinaryName()).equals(testPkg))) {
                    ctx.error(c, "@DynamicPropertySource " + where + " is called from the test's "
                            + "generated context in " + (testPkg.length() == 0 ? "the default package" : testPkg)
                            + "; make it package-private there, or public.");
                    ok = false;
                } else {
                    spec.dynamicProperties.add(c.getSourceName() + "." + m.getName());
                }
            }
        }
        return ok;
    }

    /// True for `@Transactional(propagation = NOT_SUPPORTED)` or `NEVER` on a test
    /// class or method: as in Spring, the test then runs outside the rolled-back
    /// test transaction and what it writes stays written (#6240).
    private static boolean nonTransactional(AnnotationValues tx) {
        if (tx == null) {
            return false;
        }
        String propagation = BackendBeans.enumName(tx.get("propagation"), "REQUIRED");
        return "NOT_SUPPORTED".equals(propagation) || "NEVER".equals(propagation);
    }

    /// `annotation` among `annotations`, directly or through a composed annotation
    /// -- its values as the composing type declares them -- or null.
    private AnnotationValues annotation(java.util.Map<String, AnnotationValues> annotations,
                                        String annotation) {
        AnnotationValues direct = annotations.get(annotation);
        if (direct != null) {
            return direct;
        }
        Set<String> seen = new java.util.HashSet<String>();
        for (String descriptor : annotations.keySet()) {
            AnnotationValues found = composedOf(descriptor, annotation, seen);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    private AnnotationValues composedOf(String descriptor, String annotation, Set<String> seen) {
        if (!descriptor.startsWith("L") || !descriptor.endsWith(";") || !seen.add(descriptor)
                || seen.size() > 16) {
            return null;
        }
        AnnotatedClass type = ctx.lookup(descriptor.substring(1, descriptor.length() - 1));
        if (type == null || !type.isAnnotation()) {
            return null;
        }
        AnnotationValues meta = type.getClassAnnotation(annotation);
        if (meta != null) {
            return meta;
        }
        for (String next : type.getClassAnnotations().keySet()) {
            AnnotationValues found = composedOf(next, annotation, seen);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    /// The class, its superclasses and every interface they implement, for the
    /// methods JUnit collects: each class followed by the interfaces it brings in
    /// (theirs before their super-interfaces'), subclass first. lifecycle()
    /// prepends each element for a "before" and appends it for an "after", which
    /// is then JUnit's order level by level -- a superclass's setup, the
    /// subclass's interfaces' default hooks, then the subclass's own -- where all
    /// interfaces after all classes ran a subclass-level interface hook ahead of
    /// the base class setup it may depend on.
    /// Interfaces read off the test classpath, misses included, for [#interfaceClass].
    private final Map<String, AnnotatedClass> libraryInterfaces = new java.util.HashMap<String, AnnotatedClass>();

    /// A test class's interface: one of the module's, or one a library ships.
    /// The pass's dependency index is empty unless another processor asked for
    /// one, so a library's is read here, once.
    private AnnotatedClass interfaceClass(String name) {
        AnnotatedClass own = ctx.lookup(name);
        if (own != null) {
            return own;
        }
        if (!libraryInterfaces.containsKey(name)) {
            AnnotatedClass read = null;
            try {
                read = com.codename1.maven.annotations.DependencyClasses.read(
                        ctx.getCompileClasspath(), name);
            } catch (ProcessingException unreadable) {
                read = null;
            }
            libraryInterfaces.put(name, read);
        }
        return libraryInterfaces.get(name);
    }

    private List<AnnotatedClass> methodHierarchy(AnnotatedClass cls) {
        List<AnnotatedClass> out = new ArrayList<AnnotatedClass>();
        Set<String> visited = new LinkedHashSet<String>();
        for (AnnotatedClass c : hierarchy(cls)) {
            out.add(c);
            java.util.ArrayDeque<String> pending = new java.util.ArrayDeque<String>(c.getInterfaceInternalNames());
            while (!pending.isEmpty() && visited.size() < 64) {
                String name = pending.removeFirst();
                // From the dependencies too: a contract a test library ships
                // as an interface of default @Test methods runs compiled as it
                // runs under JUnit.
                AnnotatedClass i = visited.add(name) ? interfaceClass(name) : null;
                if (i != null) {
                    out.add(i);
                    pending.addAll(i.getInterfaceInternalNames());
                }
            }
        }
        return out;
    }

    /// What hides what across a [#methodHierarchy] chain, which interleaves each
    /// class with its interfaces for the lifecycle ORDER. Overriding follows Java,
    /// not that order: a class method -- inherited from any superclass -- beats an
    /// interface default of the same signature, so a superclass's unannotated
    /// check() hides an interface's default @Test check() even though the
    /// interface comes first in the chain; and an interface default never hides a
    /// class method. Class methods are therefore checked only against classes
    /// lower down, interface defaults against every class plus lower interfaces.
    private static final class OverrideScan {
        private final Overrides classes = new Overrides();
        private final Overrides interfaces = new Overrides();
        private final Overrides everyClass = new Overrides();

        OverrideScan(List<AnnotatedClass> chain) {
            for (AnnotatedClass c : chain) {
                if (!c.isInterface()) {
                    for (MethodInfo m : c.getMethods()) {
                        everyClass.declare(c, m);
                    }
                }
            }
        }

        boolean covers(AnnotatedClass owner, MethodInfo m) {
            return owner.isInterface() ? everyClass.covers(owner, m) || interfaces.covers(owner, m)
                    : classes.covers(owner, m);
        }

        void declare(AnnotatedClass owner, MethodInfo m) {
            (owner.isInterface() ? interfaces : classes).declare(owner, m);
        }
    }

    /// The methods declared lower in a hierarchy, by signature, and what they
    /// override or hide from JUnit when they carry no annotation of their own.
    private static final class Overrides {
        private final Map<String, List<String>> packages = new java.util.HashMap<String, List<String>>();

        /// Records `m`, declared by `owner`: any method but a private one, a
        /// constructor or a synthetic bridge can override or hide.
        void declare(AnnotatedClass owner, MethodInfo m) {
            if (m.isPrivate() || m.isConstructor() || m.isSynthetic()) {
                return;
            }
            String signature = m.getName() + m.getDescriptor();
            List<String> pkgs = packages.get(signature);
            if (pkgs == null) {
                pkgs = new ArrayList<String>();
                packages.put(signature, pkgs);
            }
            pkgs.add(packageOf(owner.getBinaryName()));
        }

        /// Whether a method recorded so far overrides or hides `m`, declared higher
        /// up by `owner`. A public or protected one is covered by any; a
        /// package-private one only from its own package -- Java's rule, so a
        /// same-signature method in a subclass elsewhere does not override it, and
        /// JUnit still runs the base class's test.
        boolean covers(AnnotatedClass owner, MethodInfo m) {
            List<String> pkgs = packages.get(m.getName() + m.getDescriptor());
            if (pkgs == null || m.isPrivate()) {
                return false;
            }
            if (m.isPublic() || m.isProtected() || owner.isInterface()) {
                return true;
            }
            return pkgs.contains(packageOf(owner.getBinaryName()));
        }
    }

    /// The call to `m`, declared by `owner`, from a runner in package `runnerPkg`:
    /// `target.m()`, or `Type.m()` for a static one. A method that is not public
    /// and is declared in another package -- a JUnit base class's package-private
    /// or protected test -- cannot be called from there, so it goes through a
    /// helper generated in its own package; JUnit reaches it reflectively, which
    /// the compiled run cannot.
    private String call(AnnotatedClass owner, MethodInfo m, String runnerPkg, String target) {
        String ownerPkg = packageOf(owner.getBinaryName());
        if (m.isPublic() || ownerPkg.equals(runnerPkg)) {
            return (m.isStatic() ? owner.getSourceName() : target) + "." + m.getName() + "()";
        }
        String helper = (ownerPkg.length() == 0 ? "" : ownerPkg + ".")
                + owner.getBinaryName().substring(owner.getBinaryName().lastIndexOf('.') + 1)
                        .replace('$', '_') + "Cn1TestAccess";
        java.util.Map<String, String> calls = accessHelpers.get(helper);
        if (calls == null) {
            calls = new TreeMap<String, String>();
            accessHelpers.put(helper, calls);
        }
        String body = m.isStatic()
                ? "    public static void " + m.getName() + "() throws Throwable {\n        "
                        + owner.getSourceName() + "." + m.getName() + "();\n    }\n"
                : "    public static void " + m.getName() + "(" + owner.getSourceName()
                        + " target) throws Throwable {\n        target." + m.getName() + "();\n    }\n";
        calls.put(m.getName() + (m.isStatic() ? "/static" : ""), body);
        return helper + "." + m.getName() + "(" + (m.isStatic() ? "" : target) + ")";
    }

    private static String packageOf(String binaryName) {
        int dot = binaryName.lastIndexOf('.');
        return dot < 0 ? "" : binaryName.substring(0, dot);
    }

    /// The access helpers [#call] asked for, as their sources.
    private void accessHelperSources() {
        for (java.util.Map.Entry<String, java.util.Map<String, String>> e : accessHelpers.entrySet()) {
            String binary = e.getKey();
            int dot = binary.lastIndexOf('.');
            StringBuilder sb = new StringBuilder();
            if (dot > 0) {
                sb.append("package ").append(binary, 0, dot).append(";\n\n");
            }
            sb.append("// Calls the compiled test runners cannot make from their own package. Do not edit.\n");
            sb.append("@com.codename1.backend.annotations.Generated\n");
            sb.append("public final class ").append(binary.substring(dot + 1)).append(" {\n");
            sb.append("    private ").append(binary.substring(dot + 1)).append("() {\n    }\n\n");
            for (String body : e.getValue().values()) {
                sb.append(body).append('\n');
            }
            sb.append("}\n");
            sources.put(binary, sb.toString());
        }
    }

    /// A test or lifecycle method the runner can call: not private, taking nothing.
    private void checkCallable(AnnotatedClass owner, MethodInfo m, boolean isStatic) {
        if (m.isStatic() != isStatic) {
            // JUnit does not run a static @Test (nor an instance @BeforeAll); called
            // anyway, the compiled run reported a pass the JVM run never gave.
            ctx.error(owner, owner.getSourceName() + "." + m.getName() + " is "
                    + (isStatic ? "not static" : "static") + "; a test method is an instance method, "
                    + "as JUnit requires.");
        }
        if (m.isPrivate()) {
            ctx.error(owner, owner.getSourceName() + "." + m.getName() + " is private; a test "
                    + "method is package-private or public, as JUnit requires.");
        }
        if (!m.getDescriptor().startsWith("()")) {
            ctx.error(owner, owner.getSourceName() + "." + m.getName() + " takes parameters, "
                    + "which a compiled test cannot supply.");
        } else if (!m.getDescriptor().endsWith("V")) {
            // JUnit does not run a test or lifecycle method that returns a value; the
            // runner would call it and report a pass the JVM run never gave.
            ctx.error(owner, owner.getSourceName() + "." + m.getName() + " returns a value; a "
                    + "test or lifecycle method is void, as JUnit requires.");
        }
    }

    /// The classes enclosing an inner class, outermost first, or null when one
    /// cannot be built: the outermost needs a no-argument constructor and every
    /// one inside it must be an inner class whose only constructor takes just its
    /// enclosing instance.
    private List<AnnotatedClass> enclosing(AnnotatedClass cls) {
        List<AnnotatedClass> out = new ArrayList<AnnotatedClass>();
        AnnotatedClass current = cls;
        while (true) {
            String outerDesc = null;
            for (FieldInfo f : current.getFields()) {
                if (f.getName().startsWith("this$")) {
                    outerDesc = f.getDescriptor();
                }
            }
            if (outerDesc == null) {
                break;
            }
            if (!innerConstructorOnly(current, outerDesc)) {
                return null;
            }
            AnnotatedClass outer = ctx.lookup(Type.getType(outerDesc).getInternalName());
            if (outer == null || outer.isAbstract()) {
                return null;
            }
            out.add(0, outer);
            current = outer;
        }
        if (out.isEmpty() || !hasNoArgConstructor(out.get(0))) {
            return null;
        }
        return out;
    }

    private static boolean innerConstructorOnly(AnnotatedClass cls, String outerDesc) {
        int count = 0;
        boolean usable = false;
        for (MethodInfo m : cls.getMethods()) {
            if (m.isConstructor()) {
                count++;
                usable = ("(" + outerDesc + ")V").equals(m.getDescriptor()) && !m.isPrivate();
            }
        }
        return count == 1 && usable;
    }

    private static String innerName(AnnotatedClass cls) {
        String b = cls.getBinaryName();
        return b.substring(b.lastIndexOf('$') + 1);
    }

    /// The first class, from this one outwards and short of the outermost, that
    /// declares injected fields; null when none does.
    private static AnnotatedClass nestedWithInjectedFields(AnnotatedClass cls, List<AnnotatedClass> outers) {
        if (hasInjectedFields(cls)) {
            return cls;
        }
        for (int i = 1; i < outers.size(); i++) {
            if (hasInjectedFields(outers.get(i))) {
                return outers.get(i);
            }
        }
        return null;
    }

    private static boolean hasInjectedFields(AnnotatedClass cls) {
        for (FieldInfo f : cls.getFields()) {
            if (f.getAnnotation(BackendBeans.AUTOWIRED) != null) {
                return true;
            }
        }
        return false;
    }

    /// The enclosing classes' `@AfterEach` methods, innermost class first, each
    /// run even when an earlier one failed, as JUnit tears a nested test down.
    private String outerTeardown(List<AnnotatedClass> outers,
                                 java.util.IdentityHashMap<MethodInfo, AnnotatedClass> owners,
                                 String pkg) {
        StringBuilder sb = new StringBuilder();
        for (int o = outers.size() - 1; o >= 0; o--) {
            List<MethodInfo> after = lifecycle(methodHierarchy(outers.get(o)), JUNIT_AFTER_EACH,
                    false, false, owners);
            for (MethodInfo a : after) {
                sb.append("        if (outer").append(o).append(" != null) {\n            try {\n                ")
                  .append(call(owners.get(a), a, pkg, "outer" + o))
                  .append(";\n            } catch (Throwable err) {\n").append(RETHROW_UNRECOVERABLE)
                  .append("                if (failure == null) {\n                    failure = err;\n")
                  .append("                }\n            }\n        }\n");
            }
        }
        return sb.toString();
    }

    private boolean isInner(AnnotatedClass cls) {
        for (FieldInfo f : cls.getFields()) {
            if (f.getName().startsWith("this$")) {
                return true;
            }
        }
        return false;
    }

    /// Whether the class has the single, no-argument, non-private constructor
    /// both runs can use. JUnit refuses a test class with two constructors, so
    /// the compiled run skips one too rather than passing what the JVM fails.
    private static boolean hasNoArgConstructor(AnnotatedClass cls) {
        boolean usable = false;
        int count = 0;
        for (MethodInfo m : cls.getMethods()) {
            if (m.isConstructor()) {
                count++;
                usable = "()V".equals(m.getDescriptor()) && !m.isPrivate();
            }
        }
        return count == 1 && usable;
    }

    private String mainSource() {
        StringBuilder sb = new StringBuilder();
        sb.append("package cn1app;\n\n");
        sb.append("// Generated: runs every compiled backend test. Do not edit.\n");
        sb.append("@com.codename1.backend.annotations.Generated\n");
        sb.append("public final class BackendTestMain {\n");
        sb.append("    private BackendTestMain() {\n    }\n\n");
        sb.append("    public static void main(String[] args) {\n");
        for (String r : runners) {
            sb.append("        ").append(r).append(".run();\n");
        }
        sb.append("        com.codename1.impl.backend.test.TestContexts.shutdown();\n");
        sb.append("        int failures = com.codename1.impl.backend.test.TestRun.finish();\n");
        sb.append("        System.exit(failures == 0 ? 0 : 1);\n");
        sb.append("    }\n}\n");
        return sb.toString();
    }

    // -------------------------------------------------------------- helpers

    private void compile() throws ProcessingException {
        List<File> cp = new ArrayList<File>();
        cp.add(ctx.getOutputClassDir());
        for (String element : ctx.getCompileClasspath()) {
            cp.add(new File(element));
        }
        try {
            JavaSourceCompiler.compile(sources, ctx.getOutputClassDir(), cp);
        } catch (IOException err) {
            throw new ProcessingException("Could not compile the generated test sources: "
                    + err.getMessage(), err);
        }
        ctx.getLog().info("cn1: generated " + sources.size() + " backend test class(es)"
                + (skippedClasses.isEmpty() ? "" : "; a compiled run skips "
                + skippedClasses.keySet()));
    }

    private static String array(List<String> values) {
        StringBuilder sb = new StringBuilder("new String[] {");
        for (int i = 0; i < values.size(); i++) {
            sb.append(i == 0 ? "" : ", ").append(quote(values.get(i)));
        }
        return sb.append('}').toString();
    }

    private static String quote(String value) {
        return BackendSources.quote(value);
    }
}
