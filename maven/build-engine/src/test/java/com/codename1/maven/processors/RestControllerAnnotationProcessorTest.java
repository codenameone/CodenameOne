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
import com.codename1.maven.annotations.ClassScanner;
import com.codename1.maven.annotations.JavaSourceCompiler;
import com.codename1.maven.annotations.ProcessorContext;
import com.codename1.backend.HttpServer;
import com.codename1.backend.Json;
import com.codename1.build.SystemStreamLog;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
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

/// Proves the generated router ROUTES. The class it produces is compiled, loaded
/// and called with real `HttpServer.Request` objects here, because a router that
/// compiles and matches nothing is exactly the failure this is for -- and because
/// the matching runs on the request's bytes, which only a real Request has.
public class RestControllerAnnotationProcessorTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private static final String CONTROLLER_SOURCE =
            "package com.example;\n"
            + "import com.codename1.backend.annotations.*;\n"
            + "import java.util.*;\n"
            + "@RestController\n"
            + "@RequestMapping(\"/api\")\n"
            + "public class Notes {\n"
            + "    @GetMapping(\"/healthz\")\n"
            + "    public String health() { return \"ok\"; }\n"
            + "    @GetMapping(\"/notes/{id}\")\n"
            + "    public Map note(@PathVariable(\"id\") String id) {\n"
            + "        Map m = new LinkedHashMap(); m.put(\"id\", id); return m;\n"
            + "    }\n"
            + "    @GetMapping(\"/notes/{id}/tags/{tag}\")\n"
            + "    public Map tag(@PathVariable(\"id\") String id, @PathVariable(\"tag\") String tag) {\n"
            + "        Map m = new LinkedHashMap(); m.put(\"id\", id); m.put(\"tag\", tag); return m;\n"
            + "    }\n"
            + "    @GetMapping(\"/search\")\n"
            + "    public Map search(@RequestParam(\"q\") String q,\n"
            + "                      @RequestParam(value=\"page\", defaultValue=\"7\") int page) {\n"
            + "        Map m = new LinkedHashMap(); m.put(\"q\", q);\n"
            + "        m.put(\"page\", Integer.valueOf(page)); return m;\n"
            + "    }\n"
            + "    @GetMapping(\"/agent\")\n"
            + "    public String agent(@RequestHeader(\"user-agent\") String ua) { return ua; }\n"
            + "    @PostMapping(\"/notes\")\n"
            + "    @ResponseStatus(201)\n"
            + "    public Map create(@RequestBody Map body) { return body; }\n"
            + "    @GetMapping(\"/tags\")\n"
            + "    public Set tags() { return new LinkedHashSet(Arrays.asList(\"a\", \"b\")); }\n"
            + "    @GetMapping(\"/boom\")\n"
            + "    public String boom() throws java.io.IOException {\n"
            + "        throw new java.io.IOException(\"from the handler\");\n"
            + "    }\n"
            + "}\n";

    @Test
    public void routesEveryBindingKind() throws Exception {
        Router router = generate(CONTROLLER_SOURCE);

        assertEquals("ok", router.text("GET", "/api/healthz"));
        // A query string is not part of the route. Matching the whole target instead
        // of the path is the bug this asserts against.
        assertEquals("ok", router.text("GET", "/api/healthz?probe=1"));
        // THE SAME PATH WITH AN ESCAPE IN IT. %68 is 'h', and RFC 3986 says that
        // makes /api/%68ealthz the same URI as /api/healthz. Route selection
        // compares bytes, so the literal route used to miss and the request fell
        // through to whatever came next -- which for a controller declaring both
        // /users/me and /users/{id} means the pattern handler answers for the
        // literal one, chosen by spelling.
        assertEquals("ok", router.text("GET", "/api/%68ealthz"));
        assertEquals("ok", router.text("GET", "/api/%68ealthz?probe=1"));
        // An encoded SLASH is still not a separator: %2F must not split a segment,
        // or /notes/a%2Fb would become a two-segment path and stop matching.
        assertEquals("{\"id\":\"a/b\"}", router.text("GET", "/api/notes/a%2Fb"));
        assertEquals("{\"id\":\"42\"}", router.text("GET", "/api/notes/42"));
        assertEquals("{\"id\":\"42\"}", router.text("GET", "/api/notes/42?x=1"));
        assertEquals("{\"id\":\"a b\"}", router.text("GET", "/api/notes/a%20b"));
        // THE DECODER DIRECTLY, not through a request. The harness builds its wire
        // bytes with getBytes("UTF-8"), so a target carrying raw octets is
        // re-encoded on the way in and never reaches the router as what was
        // written -- an end-to-end assertion here reports a mismatch whether the
        // decoder is right or wrong, and measures the harness either way.
        Method decode = router.instance.getClass().getDeclaredMethod("decode", String.class);
        decode.setAccessible(true);
        String accented = "caf" + ((char)0xe9);
        assertEquals("the percent-encoded spelling decodes", accented,
                decode.invoke(null, "caf%C3%A9"));
        // THE SAME REQUEST, SENT RAW. A target arrives as one character per octet,
        // so this is what an unescaped accented letter looks like by the time the
        // router sees it -- and it used to come back untouched, because the decoder
        // returned early on any value with no '%' in it.
        assertEquals("and the raw spelling decodes to the same thing", accented,
                decode.invoke(null, "caf" + ((char)0xc3) + ((char)0xa9)));

        // AND THE VALIDATOR AGREES WITH THE DECODER. One character may be spelled
        // half raw and half escaped -- a raw 0xC3 then %A9 is an e-acute, and both
        // decode() above and the server read it as one. Checking each escape RUN
        // on its own saw %A9 alone, called it a stray continuation byte, and
        // answered 400 for a target this router's own decoder accepts.
        Method targetIsUtf8 = router.instance.getClass()
                .getDeclaredMethod("targetIsUtf8", String.class);
        targetIsUtf8.setAccessible(true);
        assertEquals("a character split across both spellings is a character",
                Boolean.TRUE,
                targetIsUtf8.invoke(null, "/api/notes/caf" + ((char)0xc3) + "%A9"));
        // Still refuses what is genuinely malformed: a lead byte with no
        // continuation after it, in either spelling.
        assertEquals("a truncated sequence is still refused", Boolean.FALSE,
                targetIsUtf8.invoke(null, "/api/notes/caf" + ((char)0xc3) + "("));
        assertEquals("and so is the escaped spelling of the same", Boolean.FALSE,
                targetIsUtf8.invoke(null, "/api/notes/caf%C3("));
        // '+' is a literal in a path segment; it means a space only in a query.
        assertEquals("{\"id\":\"a+b\"}", router.text("GET", "/api/notes/a+b"));
        assertEquals("{\"id\":\"42\",\"tag\":\"red\"}",
                router.text("GET", "/api/notes/42/tags/red"));
        assertEquals("{\"q\":\"hi\",\"page\":7}", router.text("GET", "/api/search?q=hi"));
        assertEquals("{\"q\":\"hi\",\"page\":3}", router.text("GET", "/api/search?q=hi&page=3"));
        // Not the default: defaultValue is documented as "used when the request
        // omits it", and "zz" is not an omission. Binding it to 7 handed the
        // handler a page the client never asked for, and neither could tell.
        Object malformed = router.call("GET", "/api/search?q=hi&page=zz", null);
        assertNotNull(malformed);
        assertEquals(400, Router.statusOf(malformed));
        assertEquals("[\"a\",\"b\"]", router.text("GET", "/api/tags"));
    }

    @Test
    public void bindsBodyAndStatus() throws Exception {
        Router router = generate(CONTROLLER_SOURCE);
        Object response = router.call("POST", "/api/notes", "{\"body\":\"hi\"}");
        assertNotNull("POST /api/notes did not match", response);
        assertEquals(201, ((HttpServer.Response) response).getStatus());
        assertEquals("{\"body\":\"hi\"}", Router.bodyOf(response));
    }

    /// `consumes` answers 415 to a request outside it, `produces` 406 to one that
    /// accepts none of it; the class's apply where the method names none.
    @Test
    public void consumesAndProducesNegotiate() throws Exception {
        Router router = generate("package com.example;\n"
                + "import com.codename1.backend.annotations.*;\n"
                + "@RestController @RequestMapping(value = \"/m\", produces = \"application/json\")\n"
                + "public class Notes {\n"
                + "  @PostMapping(value = \"/in\", consumes = {\"application/json\", \"text/*\"})\n"
                + "  public String in(@RequestBody String body) { return \"ok\"; }\n"
                + "  @GetMapping(value = \"/out\")\n"
                + "  public String out() { return \"ok\"; }\n"
                + "}\n");
        assertEquals(415, Router.statusOf(router.callWith("POST", "/m/in", "x", "Content-Type: application/xml")));
        assertEquals(415, Router.statusOf(router.callWith("POST", "/m/in", "x")));
        assertEquals(200, Router.statusOf(router.callWith("POST", "/m/in", "x", "Content-Type: Application/JSON; charset=utf-8")));
        assertEquals(200, Router.statusOf(router.callWith("POST", "/m/in", "x", "Content-Type: text/plain")));
        assertEquals(406, Router.statusOf(router.callWith("GET", "/m/out", null, "Accept: text/html")));
        assertEquals(406, Router.statusOf(router.callWith("GET", "/m/out", null, "Accept: application/json;q=0, text/html")));
        assertEquals(200, Router.statusOf(router.callWith("GET", "/m/out", null, "Accept: text/html, */*;q=0.1")));
        assertEquals(200, Router.statusOf(router.callWith("GET", "/m/out", null)));
        // The router's own refusals are marked, so the server hands them to the
        // application's error route; a handler's answer is not (issue 6310).
        assertTrue(frameworkError(router.callWith("POST", "/m/in", "x", "Content-Type: application/xml")));
        assertTrue(frameworkError(router.callWith("GET", "/m/out", null, "Accept: text/html")));
        assertFalse(frameworkError(router.callWith("GET", "/m/out", null)));
    }

    private static boolean frameworkError(Object response) throws Exception {
        java.lang.reflect.Field mark = com.codename1.backend.HttpServer.Response.class.getDeclaredField("frameworkError");
        mark.setAccessible(true);
        return mark.getBoolean(response);
    }

    /// A `@CrossOrigin` route reports its own policy, the preflight included, and
    /// a route without one reports none so the global policy applies.
    @Test
    public void crossOriginNamesTheRoutesPolicy() throws Exception {
        Router router = generate("package com.example;\n"
                + "import com.codename1.backend.annotations.*;\n"
                + "@RestController @RequestMapping(\"/c\")\n"
                + "public class Notes {\n"
                + "  @CrossOrigin(origins = \"https://app.example.com\", allowCredentials = true)\n"
                + "  @GetMapping(\"/items/{id}\") public String item(@PathVariable(\"id\") String id) { return id; }\n"
                + "  @GetMapping(\"/plain\") public String plain() { return \"p\"; }\n"
                + "}\n");
        assertNotNull(router.corsPolicy("GET", "/c/items/7"));
        assertNotNull("a preflight is matched by the method it asks about",
                router.corsPolicy("OPTIONS", "/c/items/7", "Origin: https://app.example.com",
                        "Access-Control-Request-Method: GET"));
        assertNull(router.corsPolicy("POST", "/c/items/7"));
        assertNull(router.corsPolicy("GET", "/c/plain"));
        // A preflight for a method no route serves gets the path's policy, which refuses
        // it (403, as Spring) rather than nothing and a 404. With no methods named the
        // policy allows the mapping's own, not every verb.
        Object asked = router.corsPolicy("OPTIONS", "/c/items/7", "Origin: https://app.example.com",
                "Access-Control-Request-Method: POST");
        assertNotNull("a preflight for another method is answered by the path's policy", asked);
        java.lang.reflect.Field methods = asked.getClass().getDeclaredField("methods");
        methods.setAccessible(true);
        assertEquals("GET,HEAD", String.valueOf(methods.get(asked)).replace(" ", ""));
        assertNull(router.corsPolicy("OPTIONS", "/c/plain", "Origin: https://app.example.com",
                "Access-Control-Request-Method: POST"));
    }

    @Test
    public void doesNotMatchWhatItShouldNot() throws Exception {
        Router router = generate(CONTROLLER_SOURCE);
        // A path variable is ONE segment: without that guard /notes/{id} swallows
        // /notes/1/2 and hands the method "1/2" as the id.
        assertNull(router.call("GET", "/api/notes/1/2", null));
        assertNull(router.call("GET", "/api/nope", null));
        assertNull("the method is part of the route", router.call("POST", "/api/healthz", null));
        assertNull("the class-level base path applies", router.call("GET", "/healthz", null));
    }

    @Test
    public void aHandlerMayThrow() throws Exception {
        Router router = generate(CONTROLLER_SOURCE);
        try {
            router.call("GET", "/api/boom", null);
            fail("the handler's IOException should reach the server");
        } catch (java.lang.reflect.InvocationTargetException err) {
            assertTrue(err.getCause() instanceof java.io.IOException);
        }
    }

    @Test
    public void aHandlerCanTakeTheRequestItself() throws Exception {
        // The escape hatch the "no binding annotation" refusal points at. The
        // parameter's type is read off the descriptor, where the member class is
        // HttpServer$Request, and the check compared it with the dotted spelling
        // only -- so a handler taking the Request was refused by the very message
        // telling it to take one.
        Router router = generate("package com.example;\n"
                + "import com.codename1.backend.HttpServer;\n"
                + "import com.codename1.backend.annotations.*;\n"
                + "@RestController\n"
                + "public class Notes {\n"
                + "    @GetMapping(\"/raw\")\n"
                + "    public String raw(HttpServer.Request request) {\n"
                + "        return request.getMethod() + \" \" + request.getTarget();\n"
                + "    }\n"
                + "}\n");
        assertEquals("GET /raw?x=1", router.text("GET", "/raw?x=1"));
    }

    @Test
    public void theEntryPointDelegatesTheWholeLifecycleToTheBuilder() throws Exception {
        // The twenty lines every server used to open with -- read PORT, start,
        // install a shutdown handler, refuse if it could not be installed, drain
        // on SIGTERM, wait -- now live in Backend.Builder.run(), and this file
        // writes the part that differs between one server and the next.
        //
        // ASSERTED ON THE EMITTED SOURCE, which is what there is: the generated
        // file is compiled straight to classes and never written anywhere a test
        // can open, and the behavioural alternative -- calling main() -- starts a
        // server. The refusal itself is tested where it now lives, against the
        // runtime, in the backend module's BackendBuilderTest.
        String bootstrap = new RestControllerAnnotationProcessor()
                .generateBootstrap("com.example");
        assertTrue("the entry point no longer goes through the builder:\n" + bootstrap,
                bootstrap.indexOf("com.codename1.backend.Backend.builder()") >= 0);
        assertTrue("the entry point does not run the server:\n" + bootstrap,
                bootstrap.indexOf(".run();") >= 0);
        // And it does NOT open a server itself: a copy of the lifecycle here is
        // a second place for it to be wrong.
        assertTrue("the entry point starts a server of its own:\n" + bootstrap,
                bootstrap.indexOf("HttpServer.start") < 0);
    }

    @Test
    public void theTracerIsReferencedOnlyWhenAskedFor() throws Exception {
        // The whole zero-cost argument: the translator keeps what something
        // reaches, and this line is the only thing that reaches the tracer.
        RestControllerAnnotationProcessor untraced = new RestControllerAnnotationProcessor();
        String plain = untraced.generateBootstrap("com.example");
        assertTrue("an untraced entry point names the tracer:\n" + plain,
                plain.indexOf("otel") < 0 && plain.indexOf(".tracing(") < 0);

        RestControllerAnnotationProcessor traced = new RestControllerAnnotationProcessor();
        traced.telemetry = true;
        traced.telemetryServiceName = "notes";
        String bootstrap = traced.generateBootstrap("com.example");
        assertTrue("a traced entry point does not install the tracer:\n" + bootstrap,
                bootstrap.indexOf(".tracing(new com.codename1.backend.otel.OtlpTracer(\"notes\"))")
                        >= 0);
    }

    private static final String TRACED_CONTROLLER_SOURCE = CONTROLLER_SOURCE.replace(
            "@RestController\n", "@RestController\n@OpenTelemetry(serviceName = \"notes\")\n");

    @Test
    public void openTelemetryOnAControllerTracesTheBuild() throws Exception {
        File classes = compile(TRACED_CONTROLLER_SOURCE);
        File root = sourceRootWith("Notes.java", TRACED_CONTROLLER_SOURCE);
        ProcessorContext ctx = run(classes, Collections.singletonList(root.getAbsolutePath()),
                tmp.newFolder());
        assertFalse(String.valueOf(ctx.getErrors()), ctx.hasErrors());
        // The router names its routes for the span: asserted on the compiled
        // class, which is what ships, rather than on a source string.
        assertTrue("the traced router does not name its routes",
                references(new File(classes, "com/example/NotesRouter.class"),
                        "com/codename1/backend/Tracing"));
        assertTrue("the route TEMPLATE is what names the span",
                references(new File(classes, "com/example/NotesRouter.class"),
                        "/api/notes/{id}"));
        assertTrue("the entry point does not install the tracer",
                references(new File(classes, "com/example/BackendApplication.class"),
                        "com/codename1/backend/otel/OtlpTracer"));
    }

    @Test
    public void aBlankServiceNameIsNoServiceName() throws Exception {
        // " " is not a name. Kept raw it reached the entry point, and the server
        // reported an empty service.name instead of unknown_service.
        String source = CONTROLLER_SOURCE.replace("@RestController\n",
                "@RestController\n@OpenTelemetry(serviceName = \"  \")\n");
        File classes = compile(source);
        File root = sourceRootWith("Notes.java", source);
        Map<String, AnnotatedClass> index = ClassScanner.scan(classes);
        ProcessorContext ctx = new ProcessorContext(classes, tmp.newFolder(), index,
                new SystemStreamLog(), tmp.newFolder(), new Properties(), null,
                Collections.singletonList(root.getAbsolutePath()), "UTF-8",
                Collections.<String>emptyList());
        RestControllerAnnotationProcessor proc = new RestControllerAnnotationProcessor();
        proc.resolveTelemetry(ctx);
        assertFalse(String.valueOf(ctx.getErrors()), ctx.hasErrors());
        assertTrue("the annotation still turns tracing on", proc.telemetry);
        assertTrue("a blank name was kept: '" + proc.telemetryServiceName + "'",
                proc.telemetryServiceName == null || proc.telemetryServiceName.length() == 0);
        assertTrue(proc.generateBootstrap("com.example")
                .indexOf(".tracing(new com.codename1.backend.otel.OtlpTracer(null))") >= 0);
    }

    /// Resolves `@VirtualThreadStack` the way the build does and returns the
    /// processor, with the context's errors left for the caller to read.
    private RestControllerAnnotationProcessor resolveStack(String source, ProcessorContext[] out)
            throws Exception {
        File classes = compile(source);
        File root = sourceRootWith("Notes.java", source);
        ProcessorContext ctx = new ProcessorContext(classes, tmp.newFolder(),
                ClassScanner.scan(classes), new SystemStreamLog(), tmp.newFolder(),
                new Properties(), null, Collections.singletonList(root.getAbsolutePath()),
                "UTF-8", Collections.<String>emptyList());
        RestControllerAnnotationProcessor proc = new RestControllerAnnotationProcessor();
        proc.resolveVirtualThreadStack(ctx);
        out[0] = ctx;
        return proc;
    }

    @Test
    public void virtualThreadStackRaisesTheStackInTheEntryPoint() throws Exception {
        ProcessorContext[] ctx = new ProcessorContext[1];
        RestControllerAnnotationProcessor proc = resolveStack(CONTROLLER_SOURCE.replace(
                "@RestController\n", "@RestController\n@VirtualThreadStack(\"2mb\")\n"), ctx);
        assertFalse(String.valueOf(ctx[0].getErrors()), ctx[0].hasErrors());
        assertEquals(2 * 1024 * 1024, proc.virtualThreadStack);
        String boot = proc.generateBootstrap("com.example");
        int call = boot.indexOf(
                "com.codename1.backend.HttpServer.requireVirtualThreadStack(2097152);");
        assertTrue(boot, call >= 0);
        assertTrue("raised before the builder can start a server",
                call < boot.indexOf("cn1Builder = "));
    }

    @Test
    public void noVirtualThreadStackLeavesTheRuntimeDefault() throws Exception {
        ProcessorContext[] ctx = new ProcessorContext[1];
        RestControllerAnnotationProcessor proc = resolveStack(CONTROLLER_SOURCE, ctx);
        assertEquals(0, proc.virtualThreadStack);
        assertTrue(proc.generateBootstrap("com.example")
                .indexOf("requireVirtualThreadStack") < 0);
    }

    @Test
    public void aBadVirtualThreadStackFailsTheBuildNamingTheClass() throws Exception {
        ProcessorContext[] ctx = new ProcessorContext[1];
        resolveStack(CONTROLLER_SOURCE.replace(
                "@RestController\n", "@RestController\n@VirtualThreadStack(\"lots\")\n"), ctx);
        assertTrue(ctx[0].hasErrors());
        assertTrue(String.valueOf(ctx[0].getErrors()),
                String.valueOf(ctx[0].getErrors()).indexOf("com.example.Notes") >= 0);
    }

    @Test
    public void stackSizesParse() {
        assertEquals(4096, RestControllerAnnotationProcessor.parseStackSize("4096"));
        assertEquals(512 * 1024, RestControllerAnnotationProcessor.parseStackSize(" 512 KB "));
        assertEquals(1024 * 1024, RestControllerAnnotationProcessor.parseStackSize("1MB"));
        assertEquals(-1, RestControllerAnnotationProcessor.parseStackSize("0"));
        assertEquals(-1, RestControllerAnnotationProcessor.parseStackSize("-1MB"));
        assertEquals(-1, RestControllerAnnotationProcessor.parseStackSize("4096MB"));
        assertEquals(-1, RestControllerAnnotationProcessor.parseStackSize("1GB"));
    }

    @Test
    public void anUntracedBuildNamesRoutesButNeverLinksTheTracer() throws Exception {
        // The same controller without the annotation. The OTLP tracer is not
        // linked -- that is what the build switch buys -- but the router still
        // names its routes, for a tracer the program installs itself.
        File classes = compile(CONTROLLER_SOURCE);
        File root = sourceRootWith("Notes.java", CONTROLLER_SOURCE);
        ProcessorContext ctx = run(classes, Collections.singletonList(root.getAbsolutePath()),
                tmp.newFolder());
        assertFalse(String.valueOf(ctx.getErrors()), ctx.hasErrors());
        assertTrue("a manually installed tracer would see every route merged under its method",
                references(new File(classes, "com/example/NotesRouter.class"),
                        "com/codename1/backend/Tracing"));
        assertFalse(references(new File(classes, "com/example/NotesRouter.class"),
                "com/codename1/backend/otel/OtlpTracer"));
        assertFalse(references(new File(classes, "com/example/BackendApplication.class"),
                "com/codename1/backend/otel/OtlpTracer"));
    }

    @Test
    public void thePropertyTracesTheBuildWithoutTheAnnotation() throws Exception {
        File classes = compile(CONTROLLER_SOURCE);
        File root = sourceRootWith("Notes.java", CONTROLLER_SOURCE);
        File project = tmp.newFolder();
        writeUtf8(new File(project, "application.properties"), "cn1.otel.enabled=true\n");
        ProcessorContext ctx = run(classes, Collections.singletonList(root.getAbsolutePath()),
                project);
        assertFalse(String.valueOf(ctx.getErrors()), ctx.hasErrors());
        assertTrue(references(new File(classes, "com/example/BackendApplication.class"),
                "com/codename1/backend/otel/OtlpTracer"));
        // A reference the build cannot resolve is not a yes.
        File unresolved = compile(CONTROLLER_SOURCE);
        File other = tmp.newFolder();
        writeUtf8(new File(other, "application.properties"),
                "cn1.otel.enabled=${TRACING}\n");
        run(unresolved, Collections.singletonList(root.getAbsolutePath()), other);
        assertFalse(references(new File(unresolved, "com/example/BackendApplication.class"),
                "com/codename1/backend/otel/OtlpTracer"));
    }

    @Test
    public void thePropertyInTheStandardResourcesPlaceTracesTheBuild() throws Exception {
        // src/main/resources/application.properties, which process-resources has
        // copied into the classes directory before this goal runs. Looking only
        // beside the module missed it, so the documented layout never traced.
        File classes = compile(CONTROLLER_SOURCE);
        File root = sourceRootWith("Notes.java", CONTROLLER_SOURCE);
        writeUtf8(new File(classes, "application.properties"), "cn1.otel.enabled=true\n");
        ProcessorContext ctx = run(classes, Collections.singletonList(root.getAbsolutePath()),
                tmp.newFolder());
        assertFalse(String.valueOf(ctx.getErrors()), ctx.hasErrors());
        assertTrue("cn1.otel.enabled in the resources copy did not trace the build",
                references(new File(classes, "com/example/BackendApplication.class"),
                        "com/codename1/backend/otel/OtlpTracer"));

        // And straight from the source tree, for a build that skipped resources.
        File untouched = compile(CONTROLLER_SOURCE);
        File project = tmp.newFolder();
        writeUtf8(new File(project, "src/main/resources/application.properties"),
                "cn1.otel.enabled=true\n");
        run(untouched, Collections.singletonList(root.getAbsolutePath()), project);
        assertTrue(references(new File(untouched, "com/example/BackendApplication.class"),
                "com/codename1/backend/otel/OtlpTracer"));
    }

    private File sourceRootWith(String file, String source) throws Exception {
        File root = tmp.newFolder();
        File pkg = new File(root, "com/example");
        assertTrue(pkg.mkdirs());
        writeUtf8(new File(pkg, file), source);
        return root;
    }

    /** Whether a class file's constant pool holds this text. */
    private static boolean references(File classFile, String text) throws Exception {
        assertTrue("not generated: " + classFile, classFile.isFile());
        byte[] bytes = java.nio.file.Files.readAllBytes(classFile.toPath());
        return new String(bytes, "ISO-8859-1").indexOf(text) >= 0;
    }

    @Test
    public void ignoresAControllerWhoseSourceIsGone() throws Exception {
        // Maven does not clean target/classes on its own, so the .class of a
        // controller whose .java was deleted or renamed is still sitting there and
        // still carries the annotation. Generating from it republishes the routes
        // of a controller the project no longer has.
        File classes = compile(CONTROLLER_SOURCE);
        File emptySourceRoot = tmp.newFolder();
        ProcessorContext ctx = run(classes,
                Collections.singletonList(emptySourceRoot.getAbsolutePath()));
        assertFalse("a class with no backing source must not be treated as an error",
                ctx.hasErrors());
        assertNull("the routes of a deleted controller were generated again",
                ctx.getEmittedResources()
                        .get(RestControllerAnnotationProcessor.MAIN_CLASS_RESOURCE));
        assertTrue("no router may be generated for a class with no source: "
                        + ctx.getEmittedClasses().keySet(),
                ctx.getEmittedClasses().isEmpty());
    }

    @Test
    public void stillGeneratesWhenTheSourceIsThere() throws Exception {
        // The other direction of the same check: a root that DOES hold the source
        // must be unaffected. Without this the test above passes for a processor
        // that never generates anything at all.
        File classes = compile(CONTROLLER_SOURCE);
        File root = tmp.newFolder();
        File pkg = new File(root, "com/example");
        assertTrue(pkg.mkdirs());
        writeUtf8(new File(pkg, "Notes.java"), CONTROLLER_SOURCE);
        ProcessorContext ctx = run(classes,
                Collections.singletonList(root.getAbsolutePath()));
        assertNotNull("a controller with its source present must still be generated",
                ctx.getEmittedResources()
                        .get(RestControllerAnnotationProcessor.MAIN_CLASS_RESOURCE));
    }

    /// An @Entity named to match compileBoth's second file.
    private static final String ORPHANED_ENTITY_SOURCE =
            "package com.example;\n"
            + "import com.codename1.annotations.*;\n"
            + "@Entity public class Other {\n"
            + "    @Id public long id;\n"
            + "    public Other() {}\n"
            + "}\n";

    @Test
    public void anOrphanedEntityDoesNotBreakTheGeneratedEntryPoint() throws Exception {
        // THE OTHER HALF OF THE STALE-ENTITY FIX, and the assertion is the exact
        // failure it produces rather than a proxy for it.
        //
        // Maven does not clean target/classes, so deleting the last entity source
        // leaves its annotated .class behind. The ORM processor now ignores that
        // class and DELETES the stale BackendDaoBootstrap -- and this processor
        // went on seeing the orphan in the class index, so the generated
        // BackendApplication still wrote `new ...BackendDaoBootstrap()` for a
        // class that had just been removed. run() compiles what it generates, so
        // that is a "cannot find symbol" here and "would not build until mvn
        // clean" in a real module.
        //
        // The controller keeps ITS source, so the entry point really is
        // generated: without one nothing is emitted at all and this would pass
        // for any implementation, which is what a first version of it did.
        File classes = compileBoth(CONTROLLER_SOURCE, ORPHANED_ENTITY_SOURCE);
        File root = tmp.newFolder();
        File pkg = new File(root, "com/example");
        assertTrue(pkg.mkdirs());
        writeUtf8(new File(pkg, "Notes.java"), CONTROLLER_SOURCE);
        ProcessorContext ctx = run(classes,
                Collections.singletonList(root.getAbsolutePath()));
        assertFalse("an entity whose source is gone must not be an error",
                ctx.hasErrors());
    }

    @Test
    public void removesTheMainMarkerWhenNoControllerRemains() throws Exception {
        // Deleting the last controller used to leave the marker behind, naming a
        // bootstrap that still chained the routers compiled beside it -- so the
        // packaging goal went on serving endpoints whose source was gone.
        File classes = tmp.newFolder();
        File marker = new File(classes,
                RestControllerAnnotationProcessor.MAIN_CLASS_RESOURCE);
        assertTrue(marker.getParentFile().mkdirs());
        writeUtf8(marker, "com.example.BackendApplication");
        run(classes);
        assertFalse("a stale backend entry point survived a build with no controllers",
                marker.exists());
    }

    private static void writeUtf8(File f, String text) throws Exception {
        f.getParentFile().mkdirs();
        java.io.OutputStream out = new java.io.FileOutputStream(f);
        try {
            out.write(text.getBytes("UTF-8"));
        } finally {
            out.close();
        }
    }

    @Test
    public void aNestedControllerIsGeneratedWithItsSourceName() throws Exception {
        // A controller declared inside another class has the binary name
        // Notes$Api, and that is what the generated router's field, its
        // constructor parameter and the bootstrap's `new` were written with.
        // javac reads it as a top-level identifier, so an otherwise valid
        // controller produced sources that would not compile -- "cannot find
        // symbol", in generated code the developer never wrote.
        String source =
                "package com.example;\n"
                + "import com.codename1.backend.annotations.*;\n"
                + "public class Notes {\n"
                + "    @RestController\n"
                + "    public static class Api {\n"
                + "        @GetMapping(\"/x\")\n"
                + "        public String x() { return \"x\"; }\n"
                + "    }\n"
                + "}\n";
        // run() compiles what the processor emits, so reaching the end without an
        // error IS the assertion: the generated sources named the type in a way
        // javac could resolve.
        ProcessorContext ctx = run(compile(source));
        assertFalse("a nested controller must generate compilable sources: "
                + ctx.getErrors(), ctx.hasErrors());
        assertNotNull("and it is still a controller, with an entry point",
                ctx.getEmittedResources()
                        .get(RestControllerAnnotationProcessor.MAIN_CLASS_RESOURCE));
    }

    @Test
    public void anEncodedLiteralInThePatternIsStillReachable() throws Exception {
        // A request target is canonicalised on arrival -- a percent-encoded
        // UNRESERVED octet is resolved, so /status%7E and /status~ are the same
        // resource and reach the router as the same bytes. The declared pattern
        // was matched exactly as written, so a pattern that kept the encoded
        // spelling matched NEITHER: not the encoded request, which no longer
        // looks like that by the time it is compared, and not the decoded one,
        // which never did. The route was simply unreachable, with nothing at
        // build time or request time to say so.
        Router router = generate(
                "package com.example;\n"
                + "import com.codename1.backend.annotations.*;\n"
                + "@RestController\n"
                + "public class Notes {\n"
                + "    @GetMapping(\"/status%7E\")\n"
                + "    public String s() { return \"ok\"; }\n"
                + "}\n");
        assertNotNull("the spelling the author declared must reach the route",
                router.call("GET", "/status%7E", null));
        assertNotNull("and so must the spelling it canonicalises to",
                router.call("GET", "/status~", null));
    }

    @Test
    public void aReservedEscapeInThePatternIsLeftEncoded() throws Exception {
        // The other half of the same rule, and the reason the decode cannot
        // simply be "unescape the pattern": %2F is a slash the author wrote
        // INSIDE a segment, not a separator. Resolving it would silently turn one
        // declared route into a two-segment one nobody wrote. The server leaves a
        // reserved octet encoded on arrival, so the pattern has to as well.
        Router router = generate(
                "package com.example;\n"
                + "import com.codename1.backend.annotations.*;\n"
                + "@RestController\n"
                + "public class Notes {\n"
                + "    @GetMapping(\"/a%2Fb\")\n"
                + "    public String s() { return \"ok\"; }\n"
                + "}\n");
        assertNotNull("the encoded slash is part of the literal",
                router.call("GET", "/a%2Fb", null));
        assertNull("and it is not a separator the author never wrote",
                router.call("GET", "/a/b", null));
    }

    @Test
    public void namesTheBootstrapForThePackagingGoal() throws Exception {
        ProcessorContext ctx = run(compile(CONTROLLER_SOURCE));
        byte[] name = ctx.getEmittedResources()
                .get(RestControllerAnnotationProcessor.MAIN_CLASS_RESOURCE);
        assertNotNull("the generated main class was not recorded", name);
        assertEquals("com.example.BackendApplication", new String(name, "UTF-8"));
    }

    @Test
    public void refusesAParameterItCannotBind() throws Exception {
        String source =
                "package com.example;\n"
                + "import com.codename1.backend.annotations.*;\n"
                + "@RestController\n"
                + "public class Bad {\n"
                + "    @GetMapping(\"/x\")\n"
                + "    public String x(String unannotated) { return unannotated; }\n"
                + "}\n";
        ProcessorContext ctx = run(compile(source));
        assertTrue("an unbindable parameter must be reported, not guessed at",
                ctx.hasErrors());
    }

    @Test
    public void refusesAPathVariableThatIsNotInTheRoute() throws Exception {
        String source =
                "package com.example;\n"
                + "import com.codename1.backend.annotations.*;\n"
                + "@RestController\n"
                + "public class Bad {\n"
                + "    @GetMapping(\"/x/{id}\")\n"
                + "    public String x(@PathVariable(\"other\") String id) { return id; }\n"
                + "}\n";
        assertTrue(run(compile(source)).hasErrors());
    }

    @Test
    public void refusesANonAsciiRouteAfterItsFirstVariable() throws Exception {
        // The prefix of a dynamic route becomes matcher BYTES, and byteArrayLiteral
        // refuses a non-ASCII character there -- but the prefix stops at the first
        // '{', and what follows was emitted as an ordinary Java string compared
        // against request.pathFrom(), which is widened wire octets. So this route
        // packaged cleanly and then matched nothing: not the raw UTF-8 spelling,
        // whose octets widen to two chars rather than one, and not the
        // percent-encoded spelling, which stays "%C3%A9". Refused at build time,
        // where a person can see it, exactly as the contract generator does.
        String source =
                "package com.example;\n"
                + "import com.codename1.backend.annotations.*;\n"
                + "@RestController\n"
                + "public class Bad {\n"
                + "    @GetMapping(\"/files/{id}/caf\u00e9\")\n"
                + "    public String x(@PathVariable(\"id\") String id) { return id; }\n"
                + "}\n";
        ProcessorContext ctx = run(compile(source));
        assertTrue("a route that can never match must fail the build",
                ctx.hasErrors());
        assertTrue("and the message must name what is wrong with it: "
                        + ctx.getErrors(),
                ctx.getErrors().toString().indexOf("non-ASCII") >= 0);
    }

    @Test
    public void stillGeneratesAnAsciiRouteWithAVariableInIt() throws Exception {
        // The control for the refusal above: the check is on the pattern's
        // characters, not on having a variable or a suffix after one.
        Router router = generate(
                "package com.example;\n"
                + "import com.codename1.backend.annotations.*;\n"
                + "@RestController\n"
                + "public class Notes {\n"
                + "    @GetMapping(\"/files/{id}/cafe\")\n"
                + "    public String x(@PathVariable(\"id\") String id) { return id; }\n"
                + "}\n");
        assertEquals("7", router.text("GET", "/files/7/cafe"));
    }

    // ----------------------------------------------------------------

    /// The generated router, loaded and callable.
    /// A second controller for the cases the first cannot express: a void route,
    /// a parameter that is explicitly optional, and a required body.
    private static final String OPTIONAL_SOURCE =
            "package com.example;\n"
            + "import com.codename1.backend.annotations.*;\n"
            + "import java.util.*;\n"
            + "@RestController\n"
            + "@RequestMapping(\"/api\")\n"
            + "public class Notes {\n"
            + "    @DeleteMapping(\"/notes/{id}\")\n"
            + "    public void remove(@PathVariable(\"id\") String id) { }\n"
            + "    @GetMapping(\"/opt\")\n"
            + "    public String opt(@RequestParam(value=\"q\", required=false) String q) {\n"
            + "        return q == null ? \"none\" : q;\n"
            + "    }\n"
            + "    @PostMapping(\"/notes\")\n"
            + "    public String create(@RequestBody String body) { return body; }\n"
            + "}\n";

    @Test
    public void aVoidRouteAnswersNoContent() throws Exception {
        Router router = generate(OPTIONAL_SOURCE);
        Object response = router.call("DELETE", "/api/notes/42", null);
        assertNotNull("DELETE /api/notes/42 matched no route", response);
        // ResponseStatus documents this default; the generator used to answer 200
        // for a void method, which made that javadoc wrong.
        assertEquals(204, Router.statusOf(response));
    }

    @Test
    public void anAbsentRequiredParamIsRefused() throws Exception {
        Router router = generate(CONTROLLER_SOURCE);
        // q is @RequestParam("q"), so required defaults to true.
        Object missing = router.call("GET", "/api/search", null);
        assertNotNull("GET /api/search matched no route", missing);
        assertEquals(400, Router.statusOf(missing));
        assertTrue(Router.bodyOf(missing), Router.bodyOf(missing).indexOf("q") >= 0);
        // and the route still works when it is supplied
        assertEquals("{\"q\":\"hi\",\"page\":7}", router.text("GET", "/api/search?q=hi"));
    }

    @Test
    public void anAbsentRequiredHeaderIsRefused() throws Exception {
        Router router = generate(CONTROLLER_SOURCE);
        // This harness builds a Request with an empty header index, so no header
        // is bindable through it -- which makes it exactly the "the client did
        // not send it" case that @RequestHeader's required element describes.
        Object response = router.call("GET", "/api/agent", null);
        assertNotNull("GET /api/agent matched no route", response);
        assertEquals(400, Router.statusOf(response));
        assertTrue(Router.bodyOf(response),
                Router.bodyOf(response).indexOf("user-agent") >= 0);
    }

    @Test
    public void anOptionalParamIsStillOptional() throws Exception {
        Router router = generate(OPTIONAL_SOURCE);
        // required=false, so its absence is not an error -- the guard must not
        // have been emitted for it.
        assertEquals("none", router.text("GET", "/api/opt"));
        assertEquals("hi", router.text("GET", "/api/opt?q=hi"));
    }

    @Test
    public void anAbsentRequiredBodyIsRefused() throws Exception {
        Router router = generate(OPTIONAL_SOURCE);
        Object response = router.call("POST", "/api/notes", null);
        assertNotNull("POST /api/notes matched no route", response);
        assertEquals(400, Router.statusOf(response));
        assertEquals("body", router.text2("POST", "/api/notes", "body"));
    }

    @Test
    public void twoRoutesOfTheSameShapeAreRefused() throws Exception {
        // The variable names differ; nothing a request carries does. The second
        // method could never have run.
        ProcessorContext ctx = run(compile(
                "package com.example;\n"
                + "import com.codename1.backend.annotations.*;\n"
                + "@RestController\n"
                + "public class Notes {\n"
                + "    @GetMapping(\"/notes/{id}\")\n"
                + "    public String byId(@PathVariable(\"id\") String id) { return id; }\n"
                + "    @GetMapping(\"/notes/{name}\")\n"
                + "    public String byName(@PathVariable(\"name\") String name) { return name; }\n"
                + "}\n"));
        assertTrue("a shape that can never match should not compile", ctx.hasErrors());
        String all = ctx.getErrors().toString();
        assertTrue(all, all.indexOf("can never run") >= 0);
    }

    @Test
    public void aDefaultThatIsNotOfTheTypeIsRefused() throws Exception {
        // to<Type> answers its fallback for anything unparseable, so this bound
        // 0 -- and a non-empty default also skips the required-value guard, so an
        // absent parameter reached the handler as a number nobody wrote. It is
        // the author's own configuration, so it is wrong at build time or never.
        ProcessorContext ctx = run(compile(
                "package com.example;\n"
                + "import com.codename1.backend.annotations.*;\n"
                + "@RestController\n"
                + "public class Notes {\n"
                + "    @GetMapping(\"/notes\")\n"
                + "    public String all(@RequestParam(value = \"limit\", "
                + "defaultValue = \"oops\") int limit) { return \"[]\"; }\n"
                + "}\n"));
        assertTrue("a default that is not an int should not compile", ctx.hasErrors());
        assertTrue(ctx.getErrors().toString(),
                ctx.getErrors().toString().indexOf("silently replaced by zero") >= 0);
    }

    @Test
    public void aWellFormedDefaultStillCompiles() throws Exception {
        ProcessorContext ctx = run(compile(
                "package com.example;\n"
                + "import com.codename1.backend.annotations.*;\n"
                + "@RestController\n"
                + "public class Notes {\n"
                + "    @GetMapping(\"/notes\")\n"
                + "    public String all(@RequestParam(value = \"limit\", "
                + "defaultValue = \"20\") int limit) { return \"[]\"; }\n"
                + "}\n"));
        assertTrue("a valid default must still compile: " + ctx.getErrors(),
                !ctx.hasErrors());
    }

    @Test
    public void anEmptyNumericValueIsRejectedRatherThanZero() throws Exception {
        // "?limit=" is a parameter the client SENT. Treating it as an omission
        // bound the default, so the handler ran on a number nobody wrote -- the
        // same defect as accepting "zz", which is already a 400.
        Router router = generate(
                "package com.example;\n"
                + "import com.codename1.backend.annotations.*;\n"
                + "@RestController\n"
                + "public class Notes {\n"
                + "    @GetMapping(\"/notes\")\n"
                + "    public String all(@RequestParam(value = \"limit\", "
                + "defaultValue = \"20\") int limit) { return String.valueOf(limit); }\n"
                + "}\n");
        Object empty = router.call("GET", "/notes?limit=", null);
        assertNotNull("GET /notes matched no route", empty);
        assertEquals(400, Router.statusOf(empty));
        // Omitting it entirely still takes the declared default.
        Object absent = router.call("GET", "/notes", null);
        assertNotNull(absent);
        assertEquals(200, Router.statusOf(absent));
        assertEquals("20", Router.bodyOf(absent));
    }

    @Test
    public void anEmptyDefaultValueMakesTheBindingOptionalAndBindsEmpty() throws Exception {
        // defaultValue = "" is indistinguishable from the attribute's own default
        // unless the class file is read, so it used to leave the binding required:
        // a request omitting ?classifier= was a 400 "missing parameter" where Spring
        // binds "". BuildCloud's IDE artifact route asked for every plain jar so.
        Router router = generate(
                "package com.example;\n"
                + "import com.codename1.backend.annotations.*;\n"
                + "import java.util.List;\n"
                + "@RestController\n"
                + "public class Notes {\n"
                + "    @GetMapping(\"/a\")\n"
                + "    public String get(@RequestParam(value = \"classifier\", defaultValue = \"\") String c,\n"
                + "            @RequestHeader(value = \"X-Tag\", defaultValue = \"\") String tag,\n"
                + "            @RequestParam(value = \"k\", defaultValue = \"\") List<String> k,\n"
                + "            @RequestParam(value = \"n\", defaultValue = \"\") Integer n) {\n"
                + "        return \"[\" + c + \"|\" + tag + \"|\" + k + \"|\" + n + \"]\";\n"
                + "    }\n"
                + "    @GetMapping(\"/b\")\n"
                + "    public String req(@RequestParam(\"classifier\") String c) { return c; }\n"
                + "}\n");
        Object absent = router.call("GET", "/a", null);
        assertNotNull("GET /a matched no route", absent);
        assertEquals(200, Router.statusOf(absent));
        assertEquals("[||[]|null]", Router.bodyOf(absent));
        Object sent = router.callWith("GET", "/a?classifier=sources&k=x&k=y&n=3", null, "X-Tag: t");
        assertEquals("[sources|t|[x, y]|3]", Router.bodyOf(sent));
        // With no defaultValue written, the parameter is still required.
        assertEquals(400, Router.statusOf(router.call("GET", "/b", null)));
    }

    @Test
    public void aBodyElementOfTheWrongTypeIs400NotACrash() throws Exception {
        // Declaring List<String> does not make the elements strings. "[1]" fills
        // it with a Long, and the handler's first read as a String throws --
        // answering 500 to what is really a malformed request.
        Router router = generate(
                "package com.example;\n"
                + "import com.codename1.backend.annotations.*;\n"
                + "import java.util.List;\n"
                + "@RestController\n"
                + "public class Notes {\n"
                + "    @PostMapping(\"/notes\")\n"
                + "    public String add(@RequestBody List<String> body) {\n"
                + "        return body.isEmpty() ? \"\" : body.get(0);\n"
                + "    }\n"
                + "}\n");
        Object wrong = router.call("POST", "/notes", "[1]");
        assertNotNull("POST /notes matched no route", wrong);
        assertEquals(400, Router.statusOf(wrong));
        // The declared shape still works.
        Object right = router.call("POST", "/notes", "[\"hi\"]");
        assertNotNull(right);
        assertEquals(200, Router.statusOf(right));
        assertEquals("hi", Router.bodyOf(right));
    }

    @Test
    public void aByteArrayBodyIsTheRawBytes() throws Exception {
        // Issue 6240: a byte[] body was JSON-decoded, so a webhook body answered
        // 400 before the handler ran. Spring binds the raw bytes.
        Router router = generate(
                "package com.example;\n"
                + "import com.codename1.backend.annotations.*;\n"
                + "@RestController\n"
                + "public class Notes {\n"
                + "    @PostMapping(\"/hook\")\n"
                + "    public String hook(@RequestBody byte[] body) {\n"
                + "        return body.length + \":\" + (char) body[0];\n"
                + "    }\n"
                + "}\n");
        Object result = router.call("POST", "/hook", "{\"a\":1}");
        assertNotNull("POST /hook matched no route", result);
        assertEquals(200, Router.statusOf(result));
        assertEquals("7:{", Router.bodyOf(result));
    }

    @Test
    public void aRetargetedRequestReachesTheGeneratedErrorRoute() throws Exception {
        // Issue 6310: the server dispatches a path nothing served to the error
        // route by pointing the same request at it. The generated router matches
        // on the request's bytes, so it has to see the new target, not the one
        // the request arrived with.
        Router router = generate(
                "package com.example;\n"
                + "import com.codename1.backend.annotations.*;\n"
                + "import com.codename1.backend.HttpServer;\n"
                + "@RestController\n"
                + "public class Notes {\n"
                + "    @RequestMapping(\"/error\")\n"
                + "    public String error(HttpServer.Request request) {\n"
                + "        return String.valueOf(request.getAttribute(\"p\"));\n"
                + "    }\n"
                + "}\n");
        HttpServer.Request request = Router.request("GET", "/no-such-page?q=1", null);
        assertNull(router.handle.invoke(router.instance, request));
        request.setAttribute("p", "/no-such-page");
        Method retarget = HttpServer.Request.class.getDeclaredMethod("retarget", String.class);
        retarget.setAccessible(true);
        Object saved = retarget.invoke(request, "/error");
        Object result = router.handle.invoke(router.instance, request);
        assertNotNull("the retargeted request matched no route", result);
        assertEquals("/no-such-page", Router.bodyOf(result));
        Method restore = HttpServer.Request.class.getDeclaredMethod("restoreTarget", Object[].class);
        restore.setAccessible(true);
        restore.invoke(request, saved);
        assertEquals("/no-such-page?q=1", request.getTarget());
        assertNull(router.handle.invoke(router.instance, request));
    }

    @Test
    public void aRequiredByteArrayBodyAcceptsBinaryOctets() throws Exception {
        // Issue 6310: the required-body guard read getBody(), which decodes the
        // octets as UTF-8 and throws on anything else -- so a JPEG upload or a
        // binary webhook bound to a required byte[] answered 500.
        Router router = generate(
                "package com.example;\n"
                + "import com.codename1.backend.annotations.*;\n"
                + "@RestController\n"
                + "public class Notes {\n"
                + "    @PostMapping(\"/image\")\n"
                + "    public String image(@RequestBody byte[] body) {\n"
                + "        return body.length + \":\" + (body[0] & 0xff);\n"
                + "    }\n"
                + "}\n");
        HttpServer.Request binary = Router.request("POST", "/image", null);
        Field bytes = HttpServer.Request.class.getDeclaredField("bodyBytes");
        bytes.setAccessible(true);
        bytes.set(binary, new byte[] {(byte) 0xff, (byte) 0xd8, (byte) 0xff, (byte) 0xe0});
        Object result = router.handle.invoke(router.instance, binary);
        assertNotNull("POST /image matched no route", result);
        assertEquals(Router.bodyOf(result), 200, Router.statusOf(result));
        assertEquals("4:255", Router.bodyOf(result));
        Object empty = router.call("POST", "/image", null);
        assertEquals(400, Router.statusOf(empty));
    }

    @Test
    public void aNestedBodyElementOfTheWrongTypeIsAlso400() throws Exception {
        // The one-level check stopped at the outer list, because a nested
        // container is not one of the scalar types it looked for. "[[1]]" then
        // reached the handler with a Long where the inner list promised a String.
        Router router = generate(
                "package com.example;\n"
                + "import com.codename1.backend.annotations.*;\n"
                + "import java.util.List;\n"
                + "@RestController\n"
                + "public class Notes {\n"
                + "    @PostMapping(\"/rows\")\n"
                + "    public String add(@RequestBody List<List<String>> rows) {\n"
                + "        return rows.isEmpty() || rows.get(0).isEmpty() ? \"\" "
                + ": rows.get(0).get(0);\n"
                + "    }\n"
                + "}\n");
        Object wrong = router.call("POST", "/rows", "[[1]]");
        assertNotNull("POST /rows matched no route", wrong);
        assertEquals(400, Router.statusOf(wrong));
        Object right = router.call("POST", "/rows", "[[\"hi\"]]");
        assertNotNull(right);
        assertEquals(200, Router.statusOf(right));
        assertEquals("hi", Router.bodyOf(right));
    }

    @Test
    public void aGetRouteAnswersHeadUnlessOneIsDeclared() throws Exception {
        // A HEAD asks what a GET would answer, and the server's writer already
        // suppresses the body -- so a controller with only @GetMapping used to
        // answer 404 to every HEAD, which breaks health checks and cache probes.
        Router router = generate(
                "package com.example;\n"
                + "import com.codename1.backend.annotations.*;\n"
                + "@RestController\n"
                + "public class Notes {\n"
                + "    @GetMapping(\"/notes\")\n"
                + "    public String all() { return \"[]\"; }\n"
                + "}\n");
        Object head = router.call("HEAD", "/notes", null);
        assertNotNull("HEAD /notes matched no route", head);
        assertEquals(200, Router.statusOf(head));
        assertEquals(200, Router.statusOf(router.call("GET", "/notes", null)));
    }

    @Test
    public void anExplicitHeadRouteWinsOverTheGetFallback() throws Exception {
        // The fallback must not swallow the specific case it defers to. Sorted
        // alphabetically GET comes first, so declaring both would have made the
        // HEAD route unreachable the moment the fallback was added.
        Router router = generate(
                "package com.example;\n"
                + "import com.codename1.backend.annotations.*;\n"
                + "@RestController\n"
                + "public class Notes {\n"
                + "    @GetMapping(\"/notes\")\n"
                + "    public String all() { return \"from-get\"; }\n"
                + "    @RequestMapping(value = \"/notes\", method = \"HEAD\")\n"
                + "    @ResponseStatus(204)\n"
                + "    public void probe() { }\n"
                + "}\n");
        // JUnit 4 order: message first.
        assertEquals("the declared HEAD route must win over the GET fallback",
                204, Router.statusOf(router.call("HEAD", "/notes", null)));
        Object get = router.call("GET", "/notes", null);
        assertEquals(200, Router.statusOf(get));
        assertEquals("from-get", Router.bodyOf(get));
    }

    @Test
    public void adjacentPathVariablesAreRefused() throws Exception {
        // Nothing separates them, so the matcher hands the first variable the
        // whole remainder and then fails because a second is still owed: the
        // route compiled and answered 404 to every request, which is the worst
        // way to be wrong -- the build says fine and the endpoint does not exist.
        ProcessorContext ctx = run(compile(
                "package com.example;\n"
                + "import com.codename1.backend.annotations.*;\n"
                + "@RestController\n"
                + "public class Notes {\n"
                + "    @GetMapping(\"/{left}{right}\")\n"
                + "    public String both(@PathVariable(\"left\") String left,\n"
                + "                       @PathVariable(\"right\") String right) { return left; }\n"
                + "}\n"));
        assertTrue("adjacent variables should not compile", ctx.hasErrors());
        assertTrue(ctx.getErrors().toString(),
                ctx.getErrors().toString().indexOf("adjacent") >= 0);
    }

    @Test
    public void variablesSeparatedByALiteralStillRoute() throws Exception {
        // The separated form is the one people write, and it has to keep working.
        Router router = generate(
                "package com.example;\n"
                + "import com.codename1.backend.annotations.*;\n"
                + "@RestController\n"
                + "public class Notes {\n"
                + "    @GetMapping(\"/{left}-{right}\")\n"
                + "    public String both(@PathVariable(\"left\") String left,\n"
                + "                       @PathVariable(\"right\") String right) {\n"
                + "        return left + \"|\" + right;\n"
                + "    }\n"
                + "}\n");
        Object response = router.call("GET", "/a-b", null);
        assertNotNull("GET /a-b matched no route", response);
        assertEquals("a|b", Router.bodyOf(response));
    }

    @Test
    public void anEmptyBooleanValueIsRejectedRatherThanFalse() throws Exception {
        // "?enabled=" is a parameter the client SENT. Binding it to false hands
        // the controller a decision nobody made -- the same defect the numeric
        // bindings were fixed for, one type over.
        Router router = generate(
                "package com.example;\n"
                + "import com.codename1.backend.annotations.*;\n"
                + "@RestController\n"
                + "public class Notes {\n"
                + "    @GetMapping(\"/flag\")\n"
                + "    public String flag(@RequestParam(value = \"enabled\", "
                + "defaultValue = \"true\") boolean enabled) { return String.valueOf(enabled); }\n"
                + "}\n");
        assertEquals(400, Router.statusOf(router.call("GET", "/flag?enabled=", null)));
        // Omitted entirely still takes the declared default, and a real value works.
        Object absent = router.call("GET", "/flag", null);
        assertEquals(200, Router.statusOf(absent));
        assertEquals("true", Router.bodyOf(absent));
        assertEquals(200, Router.statusOf(router.call("GET", "/flag?enabled=false", null)));
    }

    @Test
    public void aFloatThatOverflowsDoubleIsAlsoRejected() throws Exception {
        // The guard tested the PARSED value for infinity, but parseDouble("1e999")
        // is itself infinite -- so every double-overflowing value looked like a
        // deliberate "Infinity" and was handed to the controller.
        Router router = generate(
                "package com.example;\n"
                + "import com.codename1.backend.annotations.*;\n"
                + "@RestController\n"
                + "public class Notes {\n"
                + "    @GetMapping(\"/scale\")\n"
                + "    public String scale(@RequestParam(\"f\") float f) { return String.valueOf(f); }\n"
                + "}\n");
        assertEquals(400, Router.statusOf(router.call("GET", "/scale?f=1e999", null)));
        assertEquals(400, Router.statusOf(router.call("GET", "/scale?f=1e100", null)));
        assertEquals(200, Router.statusOf(router.call("GET", "/scale?f=1.5", null)));
    }

    @Test
    public void deeplyNestedBodyElementsAreCheckedAtEveryLevel() throws Exception {
        // The emitter used to stop below the fifth level while the build-time
        // rule accepted the whole shape, so a declaration nested deeper was
        // checked partway and the rest reached the handler unverified.
        Router router = generate(
                "package com.example;\n"
                + "import com.codename1.backend.annotations.*;\n"
                + "import java.util.List;\n"
                + "@RestController\n"
                + "public class Notes {\n"
                + "    @PostMapping(\"/deep\")\n"
                + "    public String add(@RequestBody "
                + "List<List<List<List<List<List<String>>>>>> deep) { return \"ok\"; }\n"
                + "}\n");
        // A number at the innermost string position, six levels down.
        Object wrong = router.call("POST", "/deep", "[[[[[[1]]]]]]");
        assertNotNull("POST /deep matched no route", wrong);
        assertEquals(400, Router.statusOf(wrong));
        Object right = router.call("POST", "/deep", "[[[[[[\"hi\"]]]]]]");
        assertNotNull(right);
        assertEquals(200, Router.statusOf(right));
    }

    @Test
    public void aDoubleTooLargeForADoubleIsRejected() throws Exception {
        // parseDouble answers INFINITY for 1e999 rather than throwing, so the
        // guard approved it and the handler ran on an infinite amount -- which
        // Json then writes back as null, giving the client neither its value nor
        // an error.
        Router router = generate(
                "package com.example;\n"
                + "import com.codename1.backend.annotations.*;\n"
                + "@RestController\n"
                + "public class Notes {\n"
                + "    @GetMapping(\"/amount\")\n"
                + "    public String amount(@RequestParam(\"d\") double d) { return String.valueOf(d); }\n"
                + "}\n");
        Object tooLarge = router.call("GET", "/amount?d=1e999", null);
        assertNotNull("GET /amount matched no route", tooLarge);
        assertEquals(400, Router.statusOf(tooLarge));
        Object ok = router.call("GET", "/amount?d=1.5", null);
        assertNotNull(ok);
        assertEquals(200, Router.statusOf(ok));
    }

    @Test
    public void aFloatTooLargeForAFloatIsRejected() throws Exception {
        // Float.parseFloat answers INFINITY for 1e100 rather than throwing, so
        // the guard approved it and the handler ran on a number the client did
        // not send. Every other width throws and was already refused.
        Router router = generate(
                "package com.example;\n"
                + "import com.codename1.backend.annotations.*;\n"
                + "@RestController\n"
                + "public class Notes {\n"
                + "    @GetMapping(\"/scale\")\n"
                + "    public String scale(@RequestParam(\"f\") float f) { return String.valueOf(f); }\n"
                + "}\n");
        Object tooLarge = router.call("GET", "/scale?f=1e100", null);
        assertNotNull("GET /scale matched no route", tooLarge);
        assertEquals(400, Router.statusOf(tooLarge));
        // One that fits is still served.
        Object ok = router.call("GET", "/scale?f=1.5", null);
        assertNotNull(ok);
        assertEquals(200, Router.statusOf(ok));
    }

    @Test
    public void aRelativeClassPrefixStillRoutes() throws Exception {
        // Written without the leading slash, which is the ordinary slip. Every
        // request target has one, so the route has to as well or nothing can
        // ever match it and the endpoint answers 404 while the build says fine.
        Router router = generate(
                "package com.example;\n"
                + "import com.codename1.backend.annotations.*;\n"
                + "@RestController\n"
                + "@RequestMapping(\"api\")\n"
                + "public class Notes {\n"
                + "    @GetMapping(\"/notes\")\n"
                + "    public String all() { return \"[]\"; }\n"
                + "}\n");
        Object response = router.call("GET", "/api/notes", null);
        assertNotNull("GET /api/notes matched no route", response);
        assertEquals("[]", Router.bodyOf(response));
    }

    @Test
    public void aBodyOfDtosIsDecodedByACodec() throws Exception {
        // The descriptor erases this to java.util.List, which binds as parsed --
        // a list of Map, whose first use as a Note would throw. The generic type
        // is what is checked, and a class of the application's own gets a
        // codec, as Jackson decodes it for a Spring controller.
        ProcessorContext ctx = run(compile(
                "package com.example;\n"
                + "import com.codename1.backend.annotations.*;\n"
                + "import java.util.List;\n"
                + "class Note { public String title = \"t\"; }\n"
                + "@RestController\n"
                + "public class Notes {\n"
                + "    @PostMapping(\"/notes\")\n"
                + "    public String add(@RequestBody List<Note> body) { return \"ok\"; }\n"
                + "}\n"));
        assertFalse(ctx.getErrors().toString(), ctx.hasErrors());
    }

    @Test
    public void aBodyOfMapsIsStillAllowed() throws Exception {
        // What the parser really produces, so it has to keep working.
        ProcessorContext ctx = run(compile(
                "package com.example;\n"
                + "import com.codename1.backend.annotations.*;\n"
                + "import java.util.List;\n"
                + "import java.util.Map;\n"
                + "@RestController\n"
                + "public class Notes {\n"
                + "    @PostMapping(\"/notes\")\n"
                + "    public String add(@RequestBody List<Map> body) { return \"ok\"; }\n"
                + "}\n"));
        assertTrue("List<Map> is what the parser produces: " + ctx.getErrors(),
                !ctx.hasErrors());
    }

    @Test
    public void aResponseInsideACollectionIsRefused() throws Exception {
        // Returning a Response IS how a route answers, and emitRoute sends it.
        // Inside a collection nothing does: it reaches Json's fallback and comes
        // back as the quoted result of its toString(). The exemption is real at
        // the top and false one level in.
        ProcessorContext ctx = run(compile(
                "package com.example;\n"
                + "import com.codename1.backend.annotations.*;\n"
                + "import com.codename1.backend.HttpServer;\n"
                + "import java.util.List;\n"
                + "@RestController\n"
                + "public class Notes {\n"
                + "    @GetMapping(\"/many\")\n"
                + "    public List<HttpServer.Response> many() { return null; }\n"
                + "}\n"));
        assertTrue("a collection of Response should not compile", ctx.hasErrors());
        assertTrue(ctx.getErrors().toString(),
                ctx.getErrors().toString().indexOf("cannot write as JSON") >= 0);
    }

    @Test
    public void aDirectResponseReturnIsSentAsItStands() throws Exception {
        // Not just that it compiles: that the router SENDS it. The comparison
        // this branch turns on used the dotted source spelling of a nested class
        // while the type comes from the descriptor as HttpServer$Response, so it
        // never matched -- the branch that sends a Response was dead, and a
        // controller taking control of its own reply had that reply JSON-encoded
        // instead. Status 418 is the reply here; a JSON-encoded one would be 200.
        Router router = generate(
                "package com.example;\n"
                + "import com.codename1.backend.annotations.*;\n"
                + "import com.codename1.backend.HttpServer;\n"
                + "@RestController\n"
                + "public class Notes {\n"
                + "    @GetMapping(\"/one\")\n"
                + "    public HttpServer.Response one() {\n"
                + "        return HttpServer.Response.text(418, \"teapot\");\n"
                + "    }\n"
                + "}\n");
        Object response = router.call("GET", "/one", null);
        assertNotNull("GET /one matched no route", response);
        assertEquals(418, Router.statusOf(response));
        assertEquals("teapot", Router.bodyOf(response));
    }

    @Test
    public void aJdkReturnJsonCannotWriteIsRefused() throws Exception {
        // StringBuilder has no branch in Json.writeValue and no codec, so it
        // would reach the final branch and be answered as a quoted toString()
        // from a build and a request that both reported success. (A Date has a
        // codec now: milliseconds, as the app's mapper reads it.)
        ProcessorContext ctx = run(compile(
                "package com.example;\n"
                + "import com.codename1.backend.annotations.*;\n"
                + "@RestController\n"
                + "public class Notes {\n"
                + "    @GetMapping(\"/when\")\n"
                + "    public StringBuilder when() { return null; }\n"
                + "}\n"));
        assertTrue("a JDK type Json cannot write should not compile", ctx.hasErrors());
        assertTrue(ctx.getErrors().toString(),
                ctx.getErrors().toString().indexOf("cannot write as JSON") >= 0);
    }

    @Test
    public void aStatusOutsideTheHttpRangeIsRefused() throws Exception {
        // Copied verbatim into the router, emitted verbatim as the status line
        // and as :status -- so a typo turns a working handler into a reply the
        // client rejects or cannot frame.
        ProcessorContext ctx = run(compile(
                "package com.example;\n"
                + "import com.codename1.backend.annotations.*;\n"
                + "@RestController\n"
                + "public class Notes {\n"
                + "    @GetMapping(\"/oops\")\n"
                + "    @ResponseStatus(700)\n"
                + "    public String oops() { return \"x\"; }\n"
                + "}\n"));
        assertTrue("a status outside 200..599 should not compile", ctx.hasErrors());
        assertTrue(ctx.getErrors().toString(),
                ctx.getErrors().toString().indexOf("between 200 and 599") >= 0);
    }

    @Test
    public void anInformationalStatusIsRefused() throws Exception {
        // In range for HTTP, but not an ANSWER: a generated route sends one
        // response, and a 1xx is interim -- the client waits for a final one
        // that never comes, and the writer ends the response at the headers.
        ProcessorContext ctx = run(compile(
                "package com.example;\n"
                + "import com.codename1.backend.annotations.*;\n"
                + "@RestController\n"
                + "public class Notes {\n"
                + "    @GetMapping(\"/interim\")\n"
                + "    @ResponseStatus(102)\n"
                + "    public String interim() { return \"x\"; }\n"
                + "}\n"));
        assertTrue("an interim status should not compile", ctx.hasErrors());
        assertTrue(ctx.getErrors().toString(),
                ctx.getErrors().toString().indexOf("between 200 and 599") >= 0);
    }

    @Test
    public void aMultiDimensionalArrayReturnIsRefused() throws Exception {
        // One-dimensional arrays are written as JSON arrays; an array of arrays
        // has no codec, and must not reach Json as "[[I@1a2b3c".
        ProcessorContext ctx = run(compile(
                "package com.example;\n"
                + "import com.codename1.backend.annotations.*;\n"
                + "@RestController\n"
                + "public class Notes {\n"
                + "    @GetMapping(\"/ids\")\n"
                + "    public int[][] ids() { return new int[0][]; }\n"
                + "}\n"));
        assertTrue("an array the router cannot encode should not compile", ctx.hasErrors());
        String all = ctx.getErrors().toString();
        assertTrue(all, all.indexOf("cannot write as JSON") >= 0);
    }

    @Test
    public void aByteArrayReturnIsStillAllowed() throws Exception {
        // The one array shape Json does handle: base64, deliberately.
        ProcessorContext ctx = run(compile(
                "package com.example;\n"
                + "import com.codename1.backend.annotations.*;\n"
                + "@RestController\n"
                + "public class Notes {\n"
                + "    @GetMapping(\"/blob\")\n"
                + "    public byte[] blob() { return new byte[0]; }\n"
                + "}\n"));
        assertTrue("byte[] is encodable and must still compile: " + ctx.getErrors(),
                !ctx.hasErrors());
    }

    @Test
    public void aLiteralAndAVariableInOneControllerBothWork() throws Exception {
        // The single most ordinary pair there is. They DO overlap -- /users/me is
        // a path /users/{id} would answer -- but the router emits every route
        // with no variables before any route with one, so the literal wins its
        // own path and everything else falls through.
        Router router = generate(
                "package com.example;\n"
                + "import com.codename1.backend.annotations.*;\n"
                + "@RestController\n"
                + "public class Notes {\n"
                + "    @GetMapping(\"/users/me\")\n"
                + "    public String me() { return \"me\"; }\n"
                + "    @GetMapping(\"/users/{id}\")\n"
                + "    public String byId(@PathVariable(\"id\") String id) { return id; }\n"
                + "}\n");
        Object mine = router.call("GET", "/users/me", null);
        assertNotNull("GET /users/me matched no route", mine);
        assertEquals("me", Router.bodyOf(mine));
        Object other = router.call("GET", "/users/42", null);
        assertNotNull("GET /users/42 matched no route", other);
        assertEquals("42", Router.bodyOf(other));
    }

    @Test
    public void aListOfDtosIsWrittenByACodec() throws Exception {
        // The DESCRIPTOR erases this to java.util.List, which the encodable
        // check waves through on its own name, and Json would write each Note
        // as its toString(). The generic type is what is checked, and each Note
        // is written by the codec the build generates for it.
        ProcessorContext ctx = run(compile(
                "package com.example;\n"
                + "import com.codename1.backend.annotations.*;\n"
                + "import java.util.List;\n"
                + "class Note { public String title = \"t\"; }\n"
                + "@RestController\n"
                + "public class Notes {\n"
                + "    @GetMapping(\"/notes\")\n"
                + "    public List<Note> all() { return null; }\n"
                + "}\n"));
        assertFalse(ctx.getErrors().toString(), ctx.hasErrors());
    }

    @Test
    public void aVerbTheServerDoesNotRouteIsRefused() throws Exception {
        // HttpServer compares the verb with equals and answers 501 before
        // dispatch, so this route could never be reached -- and nothing said so:
        // the build passed and the endpoint simply did not exist.
        ProcessorContext ctx = run(compile(
                "package com.example;\n"
                + "import com.codename1.backend.annotations.*;\n"
                + "@RestController\n"
                + "public class Notes {\n"
                + "    @RequestMapping(value = \"/notes\", method = \"get\")\n"
                + "    public String all() { return \"[]\"; }\n"
                + "}\n"));
        assertTrue("a verb the server cannot route should not compile", ctx.hasErrors());
        String all = ctx.getErrors().toString();
        assertTrue(all, all.indexOf("does not route") >= 0);
    }

    @Test
    public void aBodyThatIsNotJsonIsRefused() throws Exception {
        Router router = generate(CONTROLLER_SOURCE);
        // bodyAsMap answers null both for "no body" and for "not JSON", so the
        // controller used to be called with null and the client saw a 404, a 500,
        // or a side effect performed on an argument it never sent.
        Object bad = router.call("POST", "/api/notes", "{not json");
        assertNotNull("POST /api/notes matched no route", bad);
        assertEquals(400, Router.statusOf(bad));
        // A body that is valid JSON still reaches the handler with its status.
        Object good = router.call("POST", "/api/notes", "{\"a\":1}");
        assertNotNull(good);
        assertEquals(201, Router.statusOf(good));
    }

    @Test
    public void aVariableMayContainTheLiteralThatFollowsIt() throws Exception {
        Router router = generate(
                "package com.example;\n"
                + "import com.codename1.backend.annotations.*;\n"
                + "@RestController\n"
                + "public class Notes {\n"
                + "    @GetMapping(\"/download/{name}.json\")\n"
                + "    public String get(@PathVariable(\"name\") String name) { return name; }\n"
                + "}\n");
        assertEquals("foo", router.text("GET", "/download/foo.json"));
        // The value itself ends in the literal. Taking the first occurrence left
        // ".json" unconsumed and rejected a request this route does match.
        assertEquals("foo.json", router.text("GET", "/download/foo.json.json"));
        // Still one segment, and still anchored at the end.
        assertNull(router.call("GET", "/download/a/b.json", null));
        assertNull(router.call("GET", "/download/foo.jsonx", null));
    }

    @Test
    public void bindsSeveralVariablesInOneSegment() throws Exception {
        Router router = generate(
                "package com.example;\n"
                + "import com.codename1.backend.annotations.*;\n"
                + "@RestController\n"
                + "public class Notes {\n"
                + "    @GetMapping(\"/r/{a}x{b}x{c}Z\")\n"
                + "    public String get(@PathVariable(\"a\") String a,\n"
                + "            @PathVariable(\"b\") String b, @PathVariable(\"c\") String c) {\n"
                + "        return a + \"|\" + b + \"|\" + c;\n"
                + "    }\n"
                + "}\n");
        assertEquals("A|B|C", router.text("GET", "/r/AxBxCZ"));
        assertNull(router.call("GET", "/r/AxBxC", null));
        assertNull(router.call("GET", "/r/A/BxCxDZ", null));
    }

    /**
     * The route above with a path that matches nothing.
     *
     * <p>Three variables separated by repeated literals used to re-explore every
     * placement of every separator, so a path of x characters with no final Z
     * cost the square of its length -- up to the server's 64KiB header limit,
     * from one unauthenticated request. The timeout is what makes this a test
     * rather than a benchmark: bounded it is thousands of steps and returns in
     * milliseconds, unbounded it is hundreds of millions and does not return.
     */
    @Test(timeout = 20000)
    public void doesNotBacktrackForeverOverALongPath() throws Exception {
        Router router = generate(
                "package com.example;\n"
                + "import com.codename1.backend.annotations.*;\n"
                + "@RestController\n"
                + "public class Notes {\n"
                + "    @GetMapping(\"/r/{a}x{b}x{c}Z\")\n"
                + "    public String get(@PathVariable(\"a\") String a,\n"
                + "            @PathVariable(\"b\") String b, @PathVariable(\"c\") String c) {\n"
                + "        return a + b + c;\n"
                + "    }\n"
                + "}\n");
        StringBuilder path = new StringBuilder("/r/");
        for (int i = 0 ; i < 20000 ; i++) {
            path.append('x');
        }
        assertNull("a path with no final Z must not match this route",
                router.call("GET", path.toString(), null));
    }

    @Test
    public void decodesEachVariableOnceTheWholeRouteMatched() throws Exception {
        // The decode used to happen inside the search, so a candidate placement
        // that did not pan out decoded its value anyway. Nothing about the result
        // changes -- this pins the escapes down so the move cannot quietly drop
        // one.
        Router router = generate(
                "package com.example;\n"
                + "import com.codename1.backend.annotations.*;\n"
                + "@RestController\n"
                + "public class Notes {\n"
                + "    @GetMapping(\"/r/{a}-{b}\")\n"
                + "    public String get(@PathVariable(\"a\") String a,\n"
                + "            @PathVariable(\"b\") String b) { return a + \"|\" + b; }\n"
                + "}\n");
        assertEquals("a b|c/d", router.text("GET", "/r/a%20b-c%2Fd"));
        // The first separator wins and the second one is part of the second
        // value: the trailing variable runs to the end of the path, so there is
        // nothing for it to be anchored against.
        assertEquals("a|b-c", router.text("GET", "/r/a-b-c"));
    }

    @Test
    public void processingTwiceWithoutCleaningStillWorks() throws Exception {
        // The second pass of an incremental build scans target/classes, which by
        // then contains the FIRST pass's NotesRouter. The collision check looked it
        // up unconditionally and reported the processor's own output as a
        // user-defined class it would overwrite -- so every project using
        // @RestController failed its second `mvn process-classes` and only a clean
        // could get it building again.
        File classes = compile(
                "package com.example;\n"
                + "import com.codename1.backend.annotations.*;\n"
                + "@RestController\n"
                + "public class Notes {\n"
                + "    @GetMapping(\"/notes\")\n"
                + "    public String all() { return \"[]\"; }\n"
                + "}\n");
        ProcessorContext first = run(classes);
        assertFalse("the first pass should be clean: " + first.getErrors(),
                first.hasErrors());
        assertTrue("the first pass must have written the router it then trips over",
                new File(classes, "com/example/NotesRouter.class").isFile());

        ProcessorContext second = run(classes);
        assertFalse("processing twice without a clean must work: " + second.getErrors(),
                second.hasErrors());
    }

    @Test
    public void aMalformedEscapeIsA400AndNotALiteral() throws Exception {
        // %ZZ is not a character, and decoding it as the three literal characters
        // handed the controller a value no client can have meant. Worse, it
        // ALIASES: %252F is a correctly escaped %2F, and if a bad escape passes
        // through as text then a check written against one spelling is defeated
        // by the other.
        Router router = generate(
                "package com.example;\n"
                + "import com.codename1.backend.annotations.*;\n"
                + "@RestController\n"
                + "public class Notes {\n"
                + "    @GetMapping(\"/notes/{id}\")\n"
                + "    public String byId(@PathVariable(\"id\") String id) { return \"id=\" + id; }\n"
                + "}\n");
        // A GOOD escape still decodes: %41 is 'A'.
        assertEquals("id=A", router.text("GET", "/notes/%41"));

        // JUnit 4: message first.
        assertEquals("a non-hex escape is a syntax error the client can fix, so 400",
                400, Router.statusOf(router.call("GET", "/notes/%ZZ", null)));
        assertEquals("and so is a truncated one",
                400, Router.statusOf(router.call("GET", "/notes/%2", null)));

        // Two hex digits is not enough. %C3%28 is a truncated two-byte sequence,
        // and new String(_, "UTF-8") answers U+FFFD rather than failing -- so the
        // handler saw exactly what %EF%BF%BD%28 produces. One value, two spellings.
        assertEquals("malformed UTF-8 inside valid escapes is still a 400",
                400, Router.statusOf(router.call("GET", "/notes/%C3%28", null)));

        // And WELL-FORMED multi-byte UTF-8 still decodes, which is the direction a
        // guard like this breaks if it is written carelessly: %C3%A9 is a single
        // accented letter, not two characters and not an error.
        assertEquals("id=" + new String(new byte[] { (byte) 0xC3, (byte) 0xA9 }, "UTF-8"),
                router.text("GET", "/notes/%C3%A9"));
    }

    @Test
    public void anInheritedWritableIsRecognised() throws Exception {
        // Json.writeValue asks `instanceof Writable`, which is satisfied by a
        // SUPERCLASS's implementation. The check read only the directly declared
        // interfaces, so a perfectly ordinary DTO hierarchy failed to compile --
        // and failed at build time, which is the worst place to be wrong about
        // what the runtime will do.
        Map<String, String> sources = new LinkedHashMap<String, String>();
        sources.put("com.example.Base",
                "package com.example;\n"
                + "import com.codename1.backend.Json;\n"
                + "public abstract class Base implements Json.Writable {\n"
                + "    public void writeTo(com.codename1.backend.ByteSink out) { }\n"
                + "}\n");
        sources.put("com.example.Note",
                "package com.example;\n"
                + "public class Note extends Base {\n"
                + "}\n");
        sources.put("com.example.Notes",
                "package com.example;\n"
                + "import com.codename1.backend.annotations.*;\n"
                + "@RestController\n"
                + "public class Notes {\n"
                + "    @GetMapping(\"/notes\")\n"
                + "    public Note one() { return new Note(); }\n"
                + "}\n");
        File classes = tmp.newFolder();
        JavaSourceCompiler.compile(sources, classes, backendClasspath());
        ProcessorContext ctx = run(classes);
        assertFalse("a DTO inheriting Writable is encodable: " + ctx.getErrors(),
                ctx.hasErrors());
    }

    @Test
    public void aPlainClassIsWrittenByItsCodec() throws Exception {
        // No Writable anywhere in its hierarchy, and none needed: its public
        // field is written by the codec the build generates, as Jackson would.
        Map<String, String> sources = new LinkedHashMap<String, String>();
        sources.put("com.example.Plain",
                "package com.example;\n"
                + "public class Plain {\n"
                + "    public String name;\n"
                + "}\n");
        sources.put("com.example.Notes",
                "package com.example;\n"
                + "import com.codename1.backend.annotations.*;\n"
                + "@RestController\n"
                + "public class Notes {\n"
                + "    @GetMapping(\"/notes\")\n"
                + "    public Plain one() { return new Plain(); }\n"
                + "}\n");
        File classes = tmp.newFolder();
        JavaSourceCompiler.compile(sources, classes, backendClasspath());
        ProcessorContext ctx = run(classes);
        assertFalse(ctx.getErrors().toString(), ctx.hasErrors());
    }

    @Test
    public void jsonReadAndWriteReachTheCodecOfAClassNamedInCode() throws Exception {
        // Release is used by no route: only the Json.read call names it, and the
        // build has to find that call to write its codec.
        Map<String, String> sources = new LinkedHashMap<String, String>();
        sources.put("com.example.Release",
                "package com.example;\n"
                + "public class Release {\n"
                + "    public String name;\n"
                + "    public int build;\n"
                + "}\n");
        sources.put("com.example.Feed",
                "package com.example;\n"
                + "import com.codename1.backend.Json;\n"
                + "public class Feed {\n"
                + "    public static String roundTrip(String body) throws java.io.IOException {\n"
                + "        Release r = Json.read(body, Release.class);\n"
                + "        r.build++;\n"
                + "        return Json.write(r);\n"
                + "    }\n"
                + "    public static int count(String body) throws java.io.IOException {\n"
                + "        return Json.readList(body, Release.class).size();\n"
                + "    }\n"
                + "}\n");
        sources.put("com.example.Notes",
                "package com.example;\n"
                + "import com.codename1.backend.annotations.*;\n"
                + "@RestController\n"
                + "public class Notes {\n"
                + "    @GetMapping(\"/n\")\n"
                + "    public String n() { return \"n\"; }\n"
                + "}\n");
        File classes = tmp.newFolder();
        JavaSourceCompiler.compile(sources, classes, backendClasspath());
        ProcessorContext ctx = run(classes);
        assertFalse(ctx.getErrors().toString(), ctx.hasErrors());
        URLClassLoader loader = new URLClassLoader(new URL[]{ classes.toURI().toURL() },
                getClass().getClassLoader());
        com.codename1.impl.backend.JsonCodec.install((com.codename1.impl.backend.JsonCodec.Registry)
                loader.loadClass("cn1app.JsonCodecs").newInstance());
        try {
            Class<?> feed = loader.loadClass("com.example.Feed");
            assertEquals("{\"name\":\"v1\",\"build\":8}", feed.getMethod("roundTrip",
                    String.class).invoke(null, "{\"name\":\"v1\",\"build\":7}"));
            assertEquals(2, feed.getMethod("count", String.class).invoke(null,
                    "[{\"name\":\"a\"},{\"name\":\"b\"}]"));
            try {
                feed.getMethod("roundTrip", String.class).invoke(null, "{\"build\":\"x\"}");
                fail("a string where the class has an int must be refused");
            } catch (java.lang.reflect.InvocationTargetException e) {
                assertTrue(String.valueOf(e.getCause()),
                        e.getCause() instanceof IllegalArgumentException
                        && e.getCause().getMessage().indexOf("build") >= 0);
            }
            assertEquals(Long.valueOf(3), com.codename1.backend.Json.read("3", Long.class));
            assertEquals(Integer.valueOf(3), com.codename1.backend.Json.read("3", Integer.class));
        } finally {
            com.codename1.impl.backend.JsonCodec.install(null);
        }
    }

    @Test
    public void registeredClassesGetCodecsNoCallSiteNames() throws Exception {
        // Issue 6240: a class written only through an Object-typed Json.write had
        // no codec; @RegisterReflectionForBinding declares it, as in Spring AOT.
        Map<String, String> sources = new LinkedHashMap<String, String>();
        sources.put("com.example.Invoice", "package com.example;\n"
                + "public class Invoice { public String id = \"i1\"; public int cents = 250; }\n");
        sources.put("com.example.Hooks", "package com.example;\n"
                + "import com.codename1.backend.annotations.*;\n"
                + "@RegisterReflectionForBinding(Invoice.class)\n"
                + "public class Hooks {\n"
                + "    public static Object payload() { return new Invoice(); }\n"
                + "    public static String send() { return com.codename1.backend.Json.write(payload()); }\n"
                + "}\n");
        sources.put("com.example.Notes", "package com.example;\n"
                + "import com.codename1.backend.annotations.*;\n"
                + "@RestController\n"
                + "public class Notes {\n"
                + "    @GetMapping(\"/n\")\n"
                + "    public String n() { return \"n\"; }\n"
                + "}\n");
        File classes = tmp.newFolder();
        JavaSourceCompiler.compile(sources, classes, backendClasspath());
        ProcessorContext ctx = run(classes);
        assertFalse(ctx.getErrors().toString(), ctx.hasErrors());
        // And named for the JVM runtime, so a plain unit test finds it unaided.
        assertEquals("cn1app.JsonCodecs\n", new String(ctx.getEmittedResources()
                .get(RestControllerAnnotationProcessor.CODEC_SERVICE_RESOURCE), "US-ASCII"));
        URLClassLoader loader = new URLClassLoader(new URL[]{ classes.toURI().toURL() },
                getClass().getClassLoader());
        com.codename1.impl.backend.JsonCodec.install((com.codename1.impl.backend.JsonCodec.Registry)
                loader.loadClass("cn1app.JsonCodecs").newInstance());
        try {
            assertEquals("{\"id\":\"i1\",\"cents\":250}",
                    loader.loadClass("com.example.Hooks").getMethod("send").invoke(null));
        } finally {
            com.codename1.impl.backend.JsonCodec.install(null);
        }
    }

    @Test
    public void sessionAttributeClassesGetCodecs() throws Exception {
        // Issue 6353: a record put in the session failed at run time under
        // cn1.session.store=db ("No JSON codec"), only once a deployment
        // switched stores. setAttribute's argument type now gets a codec, and
        // getAttribute(name, Class) reads the stored tree back into it.
        Map<String, String> sources = new LinkedHashMap<String, String>();
        sources.put("com.example.FirstTouch", "package com.example;\n"
                + "public class FirstTouch { public String source; public int visits;\n"
                + "    public FirstTouch() {}\n"
                + "    public FirstTouch(String s, int v) { source = s; visits = v; } }\n");
        sources.put("com.example.Stamp", "package com.example;\n"
                + "public class Stamp { private final String id;\n"
                + "    public Stamp(String id) { this.id = id; }\n"
                + "    public String getId() { return id; } }\n");
        sources.put("com.example.Opaque", "package com.example;\n"
                + "public class Opaque { private final Thread t = null; }\n");
        sources.put("com.example.Track", "package com.example;\n"
                + "import com.codename1.backend.annotations.*;\n"
                + "@RestController\n"
                + "public class Track {\n"
                + "    @GetMapping(\"/t\")\n"
                + "    public String t(com.codename1.backend.HttpServer.Request request) {\n"
                + "        com.codename1.backend.HttpSession s = request.getSession(true);\n"
                + "        s.setAttribute(\"touch\", new FirstTouch(\"ad\", 2));\n"
                + "        // Not JSON-able, and still not a build error: memory sessions\n"
                + "        // hold any object.\n"
                + "        s.setAttribute(\"opaque\", new Opaque());\n"
                + "        // Writable but not readable: the stores still need its writer.\n"
                + "        s.setAttribute(\"stamp\", new Stamp(\"x\"));\n"
                + "        // Double-brace: Json writes it as the Map it extends.\n"
                + "        return com.codename1.backend.Json.write(\n"
                + "            new java.util.HashMap<String, Object>() {{ put(\"a\", 1); }});\n"
                + "    }\n"
                + "}\n");
        File classes = tmp.newFolder();
        JavaSourceCompiler.compile(sources, classes, backendClasspath());
        ProcessorContext ctx = run(classes);
        assertFalse(ctx.getErrors().toString(), ctx.hasErrors());
        URLClassLoader loader = new URLClassLoader(new URL[]{ classes.toURI().toURL() },
                getClass().getClassLoader());
        com.codename1.impl.backend.JsonCodec.install((com.codename1.impl.backend.JsonCodec.Registry)
                loader.loadClass("cn1app.JsonCodecs").newInstance());
        try {
            Object touch = loader.loadClass("com.example.FirstTouch")
                    .getConstructor(String.class, int.class).newInstance("ad", 2);
            String json = com.codename1.backend.Json.write(touch);
            assertEquals("{\"source\":\"ad\",\"visits\":2}", json);
            assertEquals("{\"id\":\"x\"}", com.codename1.backend.Json.write(
                    loader.loadClass("com.example.Stamp").getConstructor(String.class).newInstance("x")));
            Object back = com.codename1.backend.Json.convert(
                    com.codename1.backend.Json.parse(json), touch.getClass());
            assertEquals(json, com.codename1.backend.Json.write(back));
        } finally {
            com.codename1.impl.backend.JsonCodec.install(null);
        }
    }

    @Test
    public void aParameterWithTwoBindingAnnotationsIsRefused() throws Exception {
        // The binding chain is priority-ordered, so this used to bind the header
        // and ignore the @RequestParam without a word. For an authentication input
        // that is the difference between a header a proxy controls and a query
        // string the caller writes -- and the declaration named both, so nobody
        // reading the code could tell which one won.
        ProcessorContext ctx = run(compile(
                "package com.example;\n"
                + "import com.codename1.backend.annotations.*;\n"
                + "@RestController\n"
                + "public class Bad {\n"
                + "    @GetMapping(\"/whoami\")\n"
                + "    public String who(@RequestHeader(\"Authorization\")\n"
                + "                      @RequestParam(\"token\") String token) {\n"
                + "        return token;\n"
                + "    }\n"
                + "}\n"));
        assertTrue("two binding annotations on one parameter should not compile",
                ctx.hasErrors());
        String all = ctx.getErrors().toString();
        assertTrue(all, all.indexOf("more than one binding annotation") >= 0);
    }

    @Test
    public void aResponseReturnWithAResponseStatusIsRefused() throws Exception {
        // The Response the handler builds carries its own status and is returned
        // untouched, so the annotation is a promise nothing keeps: @ResponseStatus
        // (201) on a method that returns Response.text(200, ...) sends 200.
        ProcessorContext ctx = run(compile(
                "package com.example;\n"
                + "import com.codename1.backend.annotations.*;\n"
                + "import com.codename1.backend.HttpServer;\n"
                + "@RestController\n"
                + "public class Bad {\n"
                + "    @PostMapping(\"/notes\")\n"
                + "    @ResponseStatus(201)\n"
                + "    public HttpServer.Response add() {\n"
                + "        return HttpServer.Response.text(200, \"ok\");\n"
                + "    }\n"
                + "}\n"));
        assertTrue("an ignored @ResponseStatus should not compile", ctx.hasErrors());
        String all = ctx.getErrors().toString();
        assertTrue(all, all.indexOf("silently ignored") >= 0);
    }

    @Test
    public void aResponseReturnWithoutAResponseStatusIsFine() throws Exception {
        // The shape the rule protects: returning a Response is the escape hatch,
        // and it must stay usable.
        ProcessorContext ctx = run(compile(
                "package com.example;\n"
                + "import com.codename1.backend.annotations.*;\n"
                + "import com.codename1.backend.HttpServer;\n"
                + "public class Fine {\n"
                + "}\n"));
        assertFalse("a class with no controller annotation is not our business: "
                + ctx.getErrors(), ctx.hasErrors());

        Router router = generate(
                "package com.example;\n"
                + "import com.codename1.backend.annotations.*;\n"
                + "import com.codename1.backend.HttpServer;\n"
                + "@RestController\n"
                + "public class Notes {\n"
                + "    @PostMapping(\"/notes\")\n"
                + "    public HttpServer.Response add() {\n"
                + "        return HttpServer.Response.text(201, \"made\");\n"
                + "    }\n"
                + "}\n");
        assertEquals("the handler's own status is the one that is sent",
                201, Router.statusOf(router.call("POST", "/notes", null)));
    }

    @Test
    public void anOptionalPrimitiveWithoutADefaultIsRefused() throws Exception {
        // required=false says "the client may omit this", and an int cannot hold
        // that: the converter substitutes 0 and the handler cannot tell an omitted
        // value from a client that sent zero.
        ProcessorContext ctx = run(compile(
                "package com.example;\n"
                + "import com.codename1.backend.annotations.*;\n"
                + "@RestController\n"
                + "public class Bad {\n"
                + "    @GetMapping(\"/notes\")\n"
                + "    public String all(@RequestParam(value = \"limit\", required = false)\n"
                + "                      int limit) { return \"\" + limit; }\n"
                + "}\n"));
        assertTrue("an optional primitive should not compile", ctx.hasErrors());
        String all = ctx.getErrors().toString();
        assertTrue(all, all.indexOf("cannot hold") >= 0);
    }

    @Test
    public void anOptionalParameterWithADefaultIsFine() throws Exception {
        // The way out of the rule has to keep working, or the rule is just a wall.
        // Note the remedy is a defaultValue and NOT a boxed type: path, query and
        // header parameters bind to String and the primitives only, which is why
        // the error message does not suggest one.
        ProcessorContext defaulted = run(compile(
                "package com.example;\n"
                + "import com.codename1.backend.annotations.*;\n"
                + "@RestController\n"
                + "public class Defaulted {\n"
                + "    @GetMapping(\"/notes\")\n"
                + "    public String all(@RequestParam(value = \"limit\", required = false,\n"
                + "                      defaultValue = \"10\") int limit) { return \"\" + limit; }\n"
                + "}\n"));
        assertFalse("a default answers the question: " + defaulted.getErrors(),
                defaulted.hasErrors());

        // And a String stays optional without one: it can already be null.
        ProcessorContext text = run(compile(
                "package com.example;\n"
                + "import com.codename1.backend.annotations.*;\n"
                + "@RestController\n"
                + "public class Text {\n"
                + "    @GetMapping(\"/notes\")\n"
                + "    public String all(@RequestParam(value = \"q\", required = false)\n"
                + "                      String q) { return \"\" + q; }\n"
                + "}\n"));
        assertFalse("a String carries absent as null: " + text.getErrors(),
                text.hasErrors());
    }

    @Test
    public void twoControllersOfTheSameShapeAreRefused() throws Exception {
        // The bootstrap chains the routers and returns the first non-null answer,
        // so a collision ACROSS controllers hides the later one exactly as a
        // collision inside one does. Checking each controller alone missed it.
        ProcessorContext ctx = run(compileBoth(
                "package com.example;\n"
                + "import com.codename1.backend.annotations.*;\n"
                + "@RestController\n"
                + "public class Notes {\n"
                + "    @GetMapping(\"/notes/{id}\")\n"
                + "    public String byId(@PathVariable(\"id\") String id) { return id; }\n"
                + "}\n",
                "package com.example;\n"
                + "import com.codename1.backend.annotations.*;\n"
                + "@RestController\n"
                + "public class Other {\n"
                + "    @GetMapping(\"/notes/{name}\")\n"
                + "    public String byName(@PathVariable(\"name\") String name) { return name; }\n"
                + "}\n"));
        assertTrue("a shape claimed by two controllers should not compile", ctx.hasErrors());
        String all = ctx.getErrors().toString();
        assertTrue(all, all.indexOf("can never run") >= 0);
    }

    @Test
    public void aGetInOneControllerAndAHeadInAnotherAreRefused() throws Exception {
        // A generated GET block also answers HEAD, so these two DO compete even
        // though the verbs differ -- and across controllers nothing orders them:
        // the bootstrap tries the routers in turn, so whichever it lists first
        // takes the HEAD and the declared handler never runs. Inside ONE
        // controller the same pair is fine, because the comparator emits HEAD's
        // block ahead of GET's fallback.
        ProcessorContext ctx = run(compileBoth(
                "package com.example;\n"
                + "import com.codename1.backend.annotations.*;\n"
                + "@RestController\n"
                + "public class Notes {\n"
                + "    @GetMapping(\"/notes\")\n"
                + "    public String all() { return \"[]\"; }\n"
                + "}\n",
                "package com.example;\n"
                + "import com.codename1.backend.annotations.*;\n"
                + "@RestController\n"
                + "public class Other {\n"
                + "    @RequestMapping(value = \"/notes\", method = \"HEAD\")\n"
                + "    public void probe() { }\n"
                + "}\n"));
        assertTrue("a HEAD hidden by another controller's GET should not compile",
                ctx.hasErrors());
    }

    @Test
    public void aGetAndAHeadInTheSameControllerStillCompile() throws Exception {
        // The other side of that rule. Making the pair collide across controllers
        // must not make the ordinary declaration -- both in one class, which is
        // what the cross-controller message tells people to do -- unwritable.
        ProcessorContext ctx = run(compileBoth(
                "package com.example;\n"
                + "import com.codename1.backend.annotations.*;\n"
                + "@RestController\n"
                + "public class Notes {\n"
                + "    @GetMapping(\"/notes\")\n"
                + "    public String all() { return \"[]\"; }\n"
                + "    @RequestMapping(value = \"/notes\", method = \"HEAD\")\n"
                + "    public void probe() { }\n"
                + "}\n",
                "package com.example;\n"
                + "import com.codename1.backend.annotations.*;\n"
                + "@RestController\n"
                + "public class Other {\n"
                + "    @GetMapping(\"/other\")\n"
                + "    public String other() { return \"x\"; }\n"
                + "}\n"));
        assertFalse("GET and HEAD in one controller are ordered, not ambiguous: "
                + ctx.getErrors(), ctx.hasErrors());
    }

    @Test
    public void aMapBodyKeyedByANonStringIsRefused() throws Exception {
        // A JSON object's names are always strings. Long is a fine body VALUE --
        // every JSON integer arrives as one -- so the element rule approved
        // Map<Long,String>, and the emitted shape check walks values() only. The
        // handler then got a map whose keys violate its own declaration: typed
        // iteration throws, and get(1L) misses the value the client sent.
        ProcessorContext ctx = run(compile(
                "package com.example;\n"
                + "import com.codename1.backend.annotations.*;\n"
                + "@RestController\n"
                + "public class Counts {\n"
                + "    @PostMapping(\"/counts\")\n"
                + "    public String put(@RequestBody java.util.Map<Long, String> counts) {\n"
                + "        return \"ok\";\n"
                + "    }\n"
                + "}\n"));
        assertTrue("a map keyed by Long cannot be decoded and should not compile",
                ctx.hasErrors());
        String all = ctx.getErrors().toString();
        assertTrue(all, all.indexOf("names are strings") >= 0);
    }

    @Test
    public void routesWithDisjointSuffixesAreNotAmbiguous() throws Exception {
        // No request satisfies both: one ends .json, the other .xml. The overlap
        // check treated every pair of variable-carrying segments as colliding, so
        // a controller that cannot be ambiguous failed to compile -- and the
        // matcher it would have generated handles literals around a variable
        // perfectly well.
        Router router = generate(
                "package com.example;\n"
                + "import com.codename1.backend.annotations.*;\n"
                + "@RestController\n"
                + "public class Notes {\n"
                + "    @GetMapping(\"/{name}.json\")\n"
                + "    public String json(@PathVariable(\"name\") String name) {\n"
                + "        return \"json:\" + name;\n"
                + "    }\n"
                + "    @GetMapping(\"/{name}.xml\")\n"
                + "    public String xml(@PathVariable(\"name\") String name) {\n"
                + "        return \"xml:\" + name;\n"
                + "    }\n"
                + "}\n");
        assertEquals("json:a", router.text("GET", "/a.json"));
        assertEquals("xml:a", router.text("GET", "/a.xml"));
    }

    @Test
    public void routesWithOverlappingSuffixesAreStillRefused() throws Exception {
        // And the check must still bite where the two CAN collide: a bare
        // variable matches "a.json" as readily as {name}.json does.
        ProcessorContext ctx = run(compileBoth(
                "package com.example;\n"
                + "import com.codename1.backend.annotations.*;\n"
                + "@RestController\n"
                + "public class Notes {\n"
                + "    @GetMapping(\"/{name}.json\")\n"
                + "    public String json(@PathVariable(\"name\") String name) { return name; }\n"
                + "}\n",
                "package com.example;\n"
                + "import com.codename1.backend.annotations.*;\n"
                + "@RestController\n"
                + "public class Other {\n"
                + "    @GetMapping(\"/{anything}\")\n"
                + "    public String any(@PathVariable(\"anything\") String a) { return a; }\n"
                + "}\n"));
        assertTrue("a bare variable answers /a.json too, so these do collide",
                ctx.hasErrors());
    }

    @Test
    public void aMapReturnKeyedByANonStringIsRefused() throws Exception {
        // Json.writeValue calls String.valueOf on every map key whatever it is,
        // so the keys come back as object identity -- "[B@1a2b3c" -- which is
        // different on every run and describes nothing. The key was being checked
        // as though it were a value, and byte[] is a perfectly good value.
        ProcessorContext ctx = run(compile(
                "package com.example;\n"
                + "import com.codename1.backend.annotations.*;\n"
                + "@RestController\n"
                + "public class Blobs {\n"
                + "    @GetMapping(\"/blobs\")\n"
                + "    public java.util.Map<byte[], String> all() { return null; }\n"
                + "}\n"));
        assertTrue("a map keyed by byte[] cannot be written as JSON", ctx.hasErrors());
    }

    @Test
    public void aMapReturnKeyedByStringIsAccepted() throws Exception {
        // The shape the rule is protecting has to keep working.
        ProcessorContext ctx = run(compile(
                "package com.example;\n"
                + "import com.codename1.backend.annotations.*;\n"
                + "@RestController\n"
                + "public class Counts {\n"
                + "    @GetMapping(\"/counts\")\n"
                + "    public java.util.Map<String, Long> all() { return null; }\n"
                + "}\n"));
        assertFalse("Map<String,Long> is exactly what Json writes: " + ctx.getErrors(),
                ctx.hasErrors());
    }

    @Test
    public void anUnboundedWildcardReturnElementIsRefused() throws Exception {
        // "?" is not a primitive, it is UNKNOWN. Reaching the no-dot branch it was
        // read as one, so List<?> was approved and a handler returning a DTO or a
        // Date inside it got Json's quoted toString() fallback -- the malformed
        // contract this validation exists to refuse for List<Object>.
        ProcessorContext ctx = run(compile(
                "package com.example;\n"
                + "import com.codename1.backend.annotations.*;\n"
                + "@RestController\n"
                + "public class Notes {\n"
                + "    @GetMapping(\"/notes\")\n"
                + "    public java.util.List<?> all() { return null; }\n"
                + "}\n"));
        assertTrue("a List<?> return says nothing about what Json must write",
                ctx.hasErrors());
    }

    @Test
    public void aBoundedWildcardElementIsCheckedLikeItsBound() throws Exception {
        // List<? extends String> was accepted with NO runtime element check at
        // all, because every consumer read a bounded wildcard as "claims
        // nothing". The bound is a claim: a body of [1] reached the handler as a
        // list holding a Long, and the first typed read answered 500 where a 400
        // was owed. Normalising the wildcard where type arguments are produced
        // fixes the validation and the emitted check together.
        Router router = generate(
                "package com.example;\n"
                + "import com.codename1.backend.annotations.*;\n"
                + "@RestController\n"
                + "public class Notes {\n"
                + "    @PostMapping(\"/notes\")\n"
                + "    public String add(@RequestBody"
                + " java.util.List<? extends String> notes) {\n"
                + "        return \"ok\";\n"
                + "    }\n"
                + "}\n");
        assertEquals(200, Router.statusOf(router.call("POST", "/notes", "[\"a\"]")));
        // JUnit 4 order: message first.
        assertEquals("a Long where the bound promised String is the client's mistake, "
                        + "so it is a 400 and not a 500",
                400, Router.statusOf(router.call("POST", "/notes", "[1]")));
    }

    @Test
    public void aSuperBoundedWildcardElementIsNotChecked() throws Exception {
        // The other direction, and it must NOT be normalised the same way:
        // List<? super String> allows a String or any supertype, so an element
        // check against String would reject values the declaration permits.
        Router router = generate(
                "package com.example;\n"
                + "import com.codename1.backend.annotations.*;\n"
                + "@RestController\n"
                + "public class Notes {\n"
                + "    @PostMapping(\"/notes\")\n"
                + "    public String add(@RequestBody"
                + " java.util.List<? super String> notes) {\n"
                + "        return \"ok\";\n"
                + "    }\n"
                + "}\n");
        assertEquals("? super String permits a Long element, so nothing may reject it",
                200, Router.statusOf(router.call("POST", "/notes", "[1]")));
    }

    @Test
    public void aMapBodyKeyedByABoundedWildcardIsRefused() throws Exception {
        // "? extends Long" is not the same claim as "?". The bound still promises
        // every key is a Long, so `for (Long key : body.keySet())` compiles and
        // then meets the Strings a JSON object really produces -- a 500 for what
        // is a 400. Exempting everything starting with '?' let it through.
        ProcessorContext ctx = run(compile(
                "package com.example;\n"
                + "import com.codename1.backend.annotations.*;\n"
                + "@RestController\n"
                + "public class Bounded {\n"
                + "    @PostMapping(\"/counts\")\n"
                + "    public String put(@RequestBody"
                + " java.util.Map<? extends Long, String> counts) {\n"
                + "        return \"ok\";\n"
                + "    }\n"
                + "}\n"));
        assertTrue("a bounded wildcard key is still a promise about the key type",
                ctx.hasErrors());
    }

    @Test
    public void aMapBodyKeyedByAnUnboundedWildcardIsAccepted() throws Exception {
        // The unbounded one claims nothing, so it stays legal -- the rule must
        // separate "any key" from "a Long key spelled as a wildcard".
        ProcessorContext ctx = run(compile(
                "package com.example;\n"
                + "import com.codename1.backend.annotations.*;\n"
                + "@RestController\n"
                + "public class Unbounded {\n"
                + "    @PostMapping(\"/counts\")\n"
                + "    public String put(@RequestBody java.util.Map<?, ?> counts) {\n"
                + "        return \"ok\";\n"
                + "    }\n"
                + "}\n"));
        assertFalse("Map<?,?> claims nothing about its keys: " + ctx.getErrors(),
                ctx.hasErrors());
    }

    @Test
    public void aMapBodyKeyedByStringIsAccepted() throws Exception {
        // The rule must not swallow the shape it is protecting.
        ProcessorContext ctx = run(compile(
                "package com.example;\n"
                + "import com.codename1.backend.annotations.*;\n"
                + "@RestController\n"
                + "public class Counts {\n"
                + "    @PostMapping(\"/counts\")\n"
                + "    public String put(@RequestBody java.util.Map<String, Long> counts) {\n"
                + "        return \"ok\";\n"
                + "    }\n"
                + "}\n"));
        assertFalse("Map<String,Long> is exactly what a JSON object decodes to: "
                + ctx.getErrors(), ctx.hasErrors());
    }

    @Test
    public void anOverflowingDoubleDefaultIsRefused() throws Exception {
        // Double.parseDouble("1e999") answers infinity instead of throwing, so
        // this declaration was approved while the RUNTIME guard rejects the same
        // spelling arriving in a request: omit the parameter and the controller
        // runs on an infinity, send it and the client gets a 400. Two answers for
        // one value.
        ProcessorContext ctx = run(compile(
                "package com.example;\n"
                + "import com.codename1.backend.annotations.*;\n"
                + "@RestController\n"
                + "public class Rates {\n"
                + "    @GetMapping(\"/rate\")\n"
                + "    public String rate(@RequestParam(value = \"r\", defaultValue = \"1e999\")\n"
                + "                       double r) { return String.valueOf(r); }\n"
                + "}\n"));
        assertTrue("a default that parses to infinity should not compile", ctx.hasErrors());
    }

    @Test
    public void anExplicitInfinityDefaultIsStillAllowed() throws Exception {
        // The spelling is what says an infinity was meant, which is the same test
        // the generated guard uses -- so the two cannot disagree about which
        // values are infinities.
        ProcessorContext ctx = run(compile(
                "package com.example;\n"
                + "import com.codename1.backend.annotations.*;\n"
                + "@RestController\n"
                + "public class Rates {\n"
                + "    @GetMapping(\"/rate\")\n"
                + "    public String rate(@RequestParam(value = \"r\", defaultValue = \"Infinity\")\n"
                + "                       double r) { return String.valueOf(r); }\n"
                + "}\n"));
        assertFalse("a deliberate Infinity is not an overflow: " + ctx.getErrors(),
                ctx.hasErrors());
    }

    @Test
    public void aRepeatedPlaceholderNameIsRefused() throws Exception {
        // Every binding is resolved with indexOf, which answers the FIRST match,
        // so both @PathVariable("id") parameters took the first segment and the
        // second was dropped without a word -- the route matched, the handler ran,
        // and one of its arguments was the wrong one. There is no reading of
        // /pairs/{id}/{id} that makes both bindings right, so it does not compile.
        ProcessorContext ctx = run(compile(
                "package com.example;\n"
                + "import com.codename1.backend.annotations.*;\n"
                + "@RestController\n"
                + "public class Pairs {\n"
                + "    @GetMapping(\"/pairs/{id}/{id}\")\n"
                + "    public String pair(@PathVariable(\"id\") String a,\n"
                + "                       @PathVariable(\"id\") String b) { return a + b; }\n"
                + "}\n"));
        assertTrue("a route repeating a placeholder name should not compile",
                ctx.hasErrors());

        // The same two segments with DIFFERENT names are fine, so what was refused
        // is the repetition and not two variables in one route.
        ProcessorContext fine = run(compile(
                "package com.example;\n"
                + "import com.codename1.backend.annotations.*;\n"
                + "@RestController\n"
                + "public class Pairs2 {\n"
                + "    @GetMapping(\"/pairs/{left}/{right}\")\n"
                + "    public String pair(@PathVariable(\"left\") String a,\n"
                + "                       @PathVariable(\"right\") String b) { return a + b; }\n"
                + "}\n"));
        assertFalse("two differently named variables are still allowed: "
                + fine.getErrors(), fine.hasErrors());
    }

    @Test
    public void anOverflowingFloatDefaultIsRefused() throws Exception {
        // The float branch had the bug in the other direction: Double.isInfinite
        // was its "did they mean it" test, and Double.parseDouble("1e999") is
        // itself infinite, so every double-overflowing default read as deliberate.
        ProcessorContext ctx = run(compile(
                "package com.example;\n"
                + "import com.codename1.backend.annotations.*;\n"
                + "@RestController\n"
                + "public class Rates {\n"
                + "    @GetMapping(\"/rate\")\n"
                + "    public String rate(@RequestParam(value = \"r\", defaultValue = \"1e999\")\n"
                + "                       float r) { return String.valueOf(r); }\n"
                + "}\n"));
        assertTrue("a float default that parses to infinity should not compile",
                ctx.hasErrors());
    }

    private static final class Router {
        private final Object instance;
        private final Method handle;
        private static Constructor<?> requestCtor;
        private static Field bodyField;
        private static Field deferredField;
        private static Field hasDeferredField;
        private static Field statusField;

        Router(Object instance, Method handle) {
            this.instance = instance;
            this.handle = handle;
        }

        Object call(String method, String target, String body) throws Exception {
            return handle.invoke(instance, request(method, target, body));
        }

        /// A request carrying `headers`, each "Name: value".
        Object callWith(String method, String target, String body, String... headers) throws Exception {
            return handle.invoke(instance, request(method, target, body, headers));
        }

        Object corsPolicy(String method, String target, String... headers) throws Exception {
            return instance.getClass().getMethod("corsPolicy", HttpServer.Request.class)
                    .invoke(instance, request(method, target, null, headers));
        }

        String text2(String method, String target, String body) throws Exception {
            Object response = call(method, target, body);
            assertNotNull(method + " " + target + " matched no route", response);
            return bodyOf(response);
        }

        String text(String method, String target) throws Exception {
            Object response = call(method, target, null);
            assertNotNull(method + " " + target + " matched no route", response);
            return bodyOf(response);
        }

        static int statusOf(Object response) throws Exception {
            reflect();
            return statusField.getInt(response);
        }

        static String bodyOf(Object response) throws Exception {
            reflect();
            if (hasDeferredField.getBoolean(response)) {
                // respondJson leaves the value unserialised for the writer; rendering
                // it here is what the server does at write time.
                return Json.write(deferredField.get(response));
            }
            return new String((byte[]) bodyField.get(response), "UTF-8");
        }

        private static HttpServer.Request request(String method, String target, String body,
                String... headers) throws Exception {
            reflect();
            StringBuilder text = new StringBuilder(method + " " + target + " HTTP/1.1\r\n");
            int[] slices = new int[headers.length * 4];
            for (int i = 0; i < headers.length; i++) {
                int colon = headers[i].indexOf(':');
                String name = headers[i].substring(0, colon);
                String value = headers[i].substring(colon + 1).trim();
                slices[i * 4] = text.length();
                slices[i * 4 + 1] = name.length();
                text.append(name).append(": ");
                slices[i * 4 + 2] = text.length();
                slices[i * 4 + 3] = value.length();
                text.append(value).append("\r\n");
            }
            byte[] raw = text.append("\r\n").toString().getBytes("UTF-8");
            return (HttpServer.Request) requestCtor.newInstance(method, target, "HTTP/1.1", raw,
                    slices, Integer.valueOf(headers.length), body, Integer.valueOf(method.length() + 1),
                    Integer.valueOf(target.getBytes("UTF-8").length));
        }

        private static synchronized void reflect() throws Exception {
            if (requestCtor != null) {
                return;
            }
            Class<?> req = HttpServer.Request.class;
            requestCtor = req.getDeclaredConstructor(String.class, String.class, String.class,
                    byte[].class, int[].class, int.class, String.class, int.class, int.class);
            requestCtor.setAccessible(true);
            Class<?> res = HttpServer.Response.class;
            bodyField = res.getDeclaredField("body");
            bodyField.setAccessible(true);
            deferredField = res.getDeclaredField("deferredJson");
            deferredField.setAccessible(true);
            hasDeferredField = res.getDeclaredField("hasDeferredJson");
            hasDeferredField.setAccessible(true);
            statusField = res.getDeclaredField("status");
            statusField.setAccessible(true);
        }
    }

    // ------------------------------------------------ exception handlers (#5993)

    private static final String HANDLED_SOURCE =
            "package com.example;\n"
            + "import com.codename1.backend.annotations.*;\n"
            + "import com.codename1.backend.validation.*;\n"
            + "import java.util.*;\n"
            + "@RestController\n"
            + "public class Notes {\n"
            + "    public static class Addr { @NotBlank @Size(min=5, max=5) public String zip; }\n"
            + "    public static class Item {\n"
            + "        @NotBlank public String name;\n"
            + "        @Min(1) @Max(9) public int count;\n"
            + "        @Valid public Addr addr;\n"
            + "        @Valid public List<Addr> more;\n"
            + "    }\n"
            + "    public final List<String> log = new ArrayList<String>();\n"
            + "    @GetMapping(\"/iae\") public String iae() { throw new IllegalArgumentException(\"bad\"); }\n"
            + "    @GetMapping(\"/nfe\") public String nfe() { throw new NumberFormatException(\"nan\"); }\n"
            + "    @GetMapping(\"/io\") public String io() throws java.io.IOException {\n"
            + "        throw new java.io.IOException(\"disk\");\n"
            + "    }\n"
            + "    @GetMapping(\"/denied\") public String denied() {\n"
            + "        throw new com.codename1.backend.security.AccessDeniedException(\"no\");\n"
            + "    }\n"
            + "    @PostMapping(\"/items\") public Map create(@Valid @RequestBody Item item) {\n"
            + "        log.add(\"created \" + item.name);\n"
            + "        return Collections.singletonMap(\"name\", item.name);\n"
            + "    }\n"
            + "    @GetMapping(\"/page\") public String page(@RequestParam(\"n\") @Min(1) int n,\n"
            + "            @RequestParam(value=\"q\", required=false) @Size(max=3) String q) {\n"
            + "        return \"page \" + n;\n"
            + "    }\n"
            + "    @ExceptionHandler(IllegalArgumentException.class)\n"
            + "    @ResponseStatus(422)\n"
            + "    public Map onIae(IllegalArgumentException e) {\n"
            + "        return Collections.singletonMap(\"error\", \"iae:\" + e.getMessage());\n"
            + "    }\n"
            + "    @ExceptionHandler\n"
            + "    @ResponseStatus(409)\n"
            + "    public String onSecurity(SecurityException e, com.codename1.backend.web.HandlerMethod h) {\n"
            + "        return \"security:\" + h.getMethodName();\n"
            + "    }\n"
            + "}\n";

    private static final String ADVICE_SOURCE =
            "package com.example;\n"
            + "import com.codename1.backend.annotations.*;\n"
            + "import com.codename1.backend.HttpServer;\n"
            + "@ControllerAdvice\n"
            + "public class Other {\n"
            + "    @ExceptionHandler({java.io.IOException.class, Exception.class})\n"
            + "    public HttpServer.Response any(Exception e, HttpServer.Request request) {\n"
            + "        return HttpServer.Response.text(503, \"advice:\" + e.getMessage())\n"
            + "                .header(\"Retry-After\", \"5\");\n"
            + "    }\n"
            + "}\n";

    /// A router for HANDLED_SOURCE with the given hooks, and the controller.
    private Object[] handledRouter(File classes, com.codename1.backend.web.ControllerHooks hooks)
            throws Exception {
        ProcessorContext ctx = run(classes);
        if (ctx.hasErrors()) {
            fail("processor reported errors: " + ctx.getErrors());
        }
        URLClassLoader loader = new URLClassLoader(new URL[]{ classes.toURI().toURL() },
                getClass().getClassLoader());
        Class<?> controller = loader.loadClass("com.example.Notes");
        Class<?> router = loader.loadClass("com.example.NotesRouter");
        Object impl = controller.newInstance();
        Object instance = router.getConstructor(controller,
                com.codename1.backend.web.ControllerHooks.class).newInstance(impl, hooks);
        return new Object[] {new Router(instance, router.getMethod("handle",
                HttpServer.Request.class)), impl, loader};
    }

    @Test
    public void controllerExceptionHandlersPickTheClosestType() throws Exception {
        File classes = compile(HANDLED_SOURCE);
        Router router = (Router) handledRouter(classes,
                com.codename1.backend.web.ControllerHooks.none())[0];
        Object iae = router.call("GET", "/iae", null);
        assertEquals("the exact type wins over its superclass", 422, Router.statusOf(iae));
        assertEquals("{\"error\":\"iae:bad\"}", Router.bodyOf(iae));
        Object nfe = router.call("GET", "/nfe", null);
        assertEquals("a subclass with no handler of its own goes to the closest one",
                422, Router.statusOf(nfe));
        assertEquals("{\"error\":\"iae:nan\"}", Router.bodyOf(nfe));
        try {
            router.call("GET", "/io", null);
            fail("nothing handles an IOException here, so it must reach the server");
        } catch (java.lang.reflect.InvocationTargetException err) {
            assertTrue(err.getCause() instanceof java.io.IOException);
        }
    }

    @Test
    public void securityFailuresAreNeverOfferedToAHandler() throws Exception {
        // onSecurity handles java.lang.SecurityException; AccessDeniedException
        // is not one, but a global Exception handler would match it -- see
        // globalAdviceAnswersWhatTheControllerDoesNot.
        File classes = compile(HANDLED_SOURCE);
        Router router = (Router) handledRouter(classes,
                com.codename1.backend.web.ControllerHooks.none())[0];
        try {
            router.call("GET", "/denied", null);
            fail("an AccessDeniedException must reach the security chain");
        } catch (java.lang.reflect.InvocationTargetException err) {
            assertTrue(err.getCause() instanceof com.codename1.backend.security.AccessDeniedException);
        }
    }

    @Test
    public void globalAdviceAnswersWhatTheControllerDoesNot() throws Exception {
        File classes = tmp.newFolder();
        Map<String, String> sources = new LinkedHashMap<String, String>();
        sources.put("com.example.Notes", HANDLED_SOURCE);
        sources.put("com.example.Other", ADVICE_SOURCE);
        JavaSourceCompiler.compile(sources, classes, backendClasspath());
        ProcessorContext ctx = run(classes);
        assertFalse(String.valueOf(ctx.getErrors()), ctx.hasErrors());
        URLClassLoader loader = new URLClassLoader(new URL[]{ classes.toURI().toURL() },
                getClass().getClassLoader());
        Class<?> advice = loader.loadClass("com.example.Other");
        Object resolver = loader.loadClass("com.example.OtherCn1Advice")
                .getConstructor(advice).newInstance(advice.newInstance());
        com.codename1.backend.web.ControllerHooks hooks = new com.codename1.backend.web.ControllerHooks(
                new com.codename1.backend.web.HandlerInterceptor[0],
                new com.codename1.backend.web.ExceptionResolver[] {
                    (com.codename1.backend.web.ExceptionResolver) resolver});
        Router router = (Router) handledRouter(classes, hooks)[0];
        Object io = router.call("GET", "/io", null);
        assertEquals(503, Router.statusOf(io));
        assertEquals("advice:disk", Router.bodyOf(io));
        assertEquals("the controller's own handler still comes first",
                422, Router.statusOf(router.call("GET", "/iae", null)));
        // #6240: a path nothing serves reaches the advice as Spring Boot's
        // NoHandlerFoundException, so an API can answer it in its own shape.
        HttpServer.Response missing = hooks.notFound(HttpServer.Request.of("GET", "/nowhere?x=1", null, null));
        assertNotNull("a catch-all advice answers an unmatched path", missing);
        assertEquals(503, missing.getStatus());
        assertEquals("advice:No endpoint GET /nowhere",
                new String(missing.getBody(), java.nio.charset.StandardCharsets.UTF_8));
        assertNull("no advice, no answer: the server's own 404 stands",
                com.codename1.backend.web.ControllerHooks.none().notFound(
                        HttpServer.Request.of("GET", "/nowhere", null, null)));
        try {
            router.call("GET", "/denied", null);
            fail("not even a global Exception handler sees a security failure");
        } catch (java.lang.reflect.InvocationTargetException err) {
            assertTrue(err.getCause() instanceof com.codename1.backend.security.AccessDeniedException);
        }
    }

    @Test
    public void validationRejectsBeforeTheMethodRuns() throws Exception {
        File classes = compile(HANDLED_SOURCE);
        Object[] built = handledRouter(classes, com.codename1.backend.web.ControllerHooks.none());
        Router router = (Router) built[0];
        List<?> log = (List<?>) built[1].getClass().getField("log").get(built[1]);
        Object ok = router.call("POST", "/items",
                "{\"name\":\"pen\",\"count\":2,\"addr\":{\"zip\":\"12345\"}}");
        assertEquals(200, Router.statusOf(ok));
        assertEquals(1, log.size());
        Object bad = router.call("POST", "/items",
                "{\"name\":\"  \",\"count\":0,\"addr\":{\"zip\":\"12\"},"
                + "\"more\":[{\"zip\":\"12345\"},{\"zip\":\"\"}]}");
        assertEquals(400, Router.statusOf(bad));
        String body = Router.bodyOf(bad);
        assertTrue(body, body.contains("\"field\":\"name\",\"code\":\"NotBlank\""));
        assertTrue(body, body.contains("\"field\":\"count\",\"code\":\"Min\""));
        assertTrue(body, body.contains("\"field\":\"addr.zip\",\"code\":\"Size\""));
        assertTrue(body, body.contains("\"field\":\"more[1].zip\",\"code\":\"NotBlank\""));
        assertFalse(body, body.contains("more[0]"));
        assertEquals("the method never ran for invalid input", 1, log.size());

        assertEquals("page 2", router.text("GET", "/page?n=2"));
        Object low = router.call("GET", "/page?n=0&q=toolong", null);
        assertEquals(400, Router.statusOf(low));
        String lowBody = Router.bodyOf(low);
        assertTrue(lowBody, lowBody.contains("\"field\":\"n\",\"code\":\"Min\""));
        assertTrue(lowBody, lowBody.contains("\"field\":\"q\",\"code\":\"Size\""));
    }

    @Test
    public void aConstraintTheTypeCannotCarryFailsTheBuild() throws Exception {
        ProcessorContext ctx = run(compile(
                "package com.example;\n"
                + "import com.codename1.backend.annotations.*;\n"
                + "import com.codename1.backend.validation.*;\n"
                + "@RestController\n"
                + "public class Notes {\n"
                + "    @GetMapping(\"/x\") public String x(@RequestParam(\"q\") @Min(1) String q) {\n"
                + "        return q;\n"
                + "    }\n"
                + "}\n"));
        assertTrue(ctx.hasErrors());
        assertTrue(String.valueOf(ctx.getErrors()),
                String.valueOf(ctx.getErrors()).contains("@Min applies to an integral number"));
    }

    /// Records every call into a log shared with the other recorders.
    public static final class Recorder implements com.codename1.backend.web.HandlerInterceptor {
        final List<String> calls;
        final String name;
        final boolean refuse;

        Recorder(List<String> calls, String name, boolean refuse) {
            this.calls = calls;
            this.name = name;
            this.refuse = refuse;
        }

        @Override
        public HttpServer.Response preHandle(HttpServer.Request request,
                com.codename1.backend.web.HandlerMethod handler) {
            calls.add(name + ".pre " + handler.getPattern());
            return refuse ? HttpServer.Response.text(401, "refused") : null;
        }

        @Override
        public void postHandle(HttpServer.Request request,
                com.codename1.backend.web.HandlerMethod handler, HttpServer.Response response) {
            calls.add(name + ".post");
        }

        @Override
        public void afterCompletion(HttpServer.Request request,
                com.codename1.backend.web.HandlerMethod handler, HttpServer.Response response,
                Throwable failure) {
            calls.add(name + ".after " + (failure == null ? "-" : failure.getClass().getSimpleName()));
        }
    }

    @Test
    public void interceptorsCompleteOnEveryOutcome() throws Exception {
        File classes = compile(HANDLED_SOURCE);
        List<String> calls = new java.util.ArrayList<String>();
        com.codename1.backend.web.ControllerHooks hooks = new com.codename1.backend.web.ControllerHooks(
                new com.codename1.backend.web.HandlerInterceptor[] {
                    new Recorder(calls, "a", false), null, new Recorder(calls, "b", false)},
                new com.codename1.backend.web.ExceptionResolver[0]);
        Router router = (Router) handledRouter(classes, hooks)[0];

        router.call("GET", "/page?n=1", null);
        assertEquals(Arrays.asList("a.pre /page", "b.pre /page", "b.post", "a.post",
                "b.after -", "a.after -"), calls);

        calls.clear();
        assertEquals(400, Router.statusOf(router.call("GET", "/page?n=0", null)));
        assertEquals("a validation failure is handled, so no postHandle, but cleanup runs",
                Arrays.asList("a.pre /page", "b.pre /page", "b.after -", "a.after -"), calls);

        calls.clear();
        try {
            router.call("GET", "/io", null);
            fail("nothing handles the IOException");
        } catch (java.lang.reflect.InvocationTargetException expected) {
            assertTrue(expected.getCause() instanceof java.io.IOException);
        }
        assertEquals(Arrays.asList("a.pre /io", "b.pre /io", "b.after IOException",
                "a.after IOException"), calls);

        calls.clear();
        Router refused = (Router) handledRouter(classes, new com.codename1.backend.web.ControllerHooks(
                new com.codename1.backend.web.HandlerInterceptor[] {new Recorder(calls, "a", false),
                    new Recorder(calls, "gate", true), new Recorder(calls, "c", false)},
                new com.codename1.backend.web.ExceptionResolver[0]))[0];
        assertEquals(401, Router.statusOf(refused.call("GET", "/page?n=1", null)));
        assertEquals("only the interceptors before the refusal complete; nothing after it runs",
                Arrays.asList("a.pre /page", "gate.pre /page", "a.after -"), calls);
    }

    private Router generate(String controllerSource) throws Exception {
        File classes = compile(controllerSource);
        ProcessorContext ctx = run(classes);
        if (ctx.hasErrors()) {
            StringBuilder sb = new StringBuilder("processor reported errors:\n");
            for (ProcessorContext.ProcessingError e : ctx.getErrors()) {
                sb.append(' ').append(e).append('\n');
            }
            fail(sb.toString());
        }
        URLClassLoader loader = new URLClassLoader(new URL[]{ classes.toURI().toURL() },
                getClass().getClassLoader());
        Class<?> controller = loader.loadClass("com.example.Notes");
        Class<?> router = loader.loadClass("com.example.NotesRouter");
        Object instance = router.getConstructor(controller).newInstance(controller.newInstance());
        return new Router(instance, router.getMethod("handle", HttpServer.Request.class));
    }

    private File compile(String controllerSource) throws Exception {
        File classes = tmp.newFolder();
        Map<String, String> sources = new LinkedHashMap<String, String>();
        // Read out of the source rather than guessed from a pair of known names:
        // javac wants the file to match the class, so a test that declared a
        // third name failed to COMPILE and reported that as its result.
        int at = controllerSource.indexOf("public class ");
        String name = controllerSource.substring(at + "public class ".length(),
                controllerSource.indexOf(' ', at + "public class ".length() + 1));
        sources.put("com.example." + name.trim(), controllerSource);
        JavaSourceCompiler.compile(sources, classes, backendClasspath());
        return classes;
    }

    /** Compiles two controllers into one output, the way a real project has them. */
    private File compileBoth(String first, String second) throws Exception {
        File classes = tmp.newFolder();
        Map<String, String> sources = new LinkedHashMap<String, String>();
        sources.put("com.example.Notes", first);
        sources.put("com.example.Other", second);
        JavaSourceCompiler.compile(sources, classes, backendClasspath());
        return classes;
    }

    private ProcessorContext run(File classes) throws Exception {
        return run(classes, Collections.<String>emptyList());
    }

    /// Runs with explicit compile source roots, so a test can put the processor in
    /// front of a class whose `.java` is NOT among them -- a `target/classes`
    /// left over from before the source was deleted or renamed.
    private ProcessorContext run(File classes, List<String> compileSourceRoots) throws Exception {
        return run(classes, compileSourceRoots, tmp.newFolder());
    }

    /// With the module directory given, where `application.properties` is read.
    private ProcessorContext run(File classes, List<String> compileSourceRoots, File projectDir)
            throws Exception {
        Map<String, AnnotatedClass> index = ClassScanner.scan(classes);
        RestControllerAnnotationProcessor proc = new RestControllerAnnotationProcessor();
        List<String> cp = new java.util.ArrayList<String>();
        for (File f : backendClasspath()) {
            cp.add(f.getAbsolutePath());
        }
        ProcessorContext ctx = new ProcessorContext(classes, tmp.newFolder(), index,
                new SystemStreamLog(), projectDir, new Properties(), null,
                compileSourceRoots, "UTF-8", cp);
        proc.start(ctx);
        for (AnnotatedClass cls : index.values()) {
            if (!cls.getClassAnnotations().isEmpty()) {
                proc.processClass(cls, ctx);
            }
        }
        proc.finish(ctx);
        return ctx;
    }

    /// Where the backend runtime the generated code names actually sits. Taken from
    /// the loaded class rather than from a path, so it follows the test classpath.
    private static List<File> backendClasspath() throws Exception {
        URL url = HttpServer.class.getProtectionDomain().getCodeSource().getLocation();
        return Arrays.asList(new File(url.toURI()));
    }
}
