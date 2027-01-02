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

import com.codename1.backend.Backend;
import com.codename1.impl.backend.BackendAccess;
import com.codename1.impl.backend.BackendApplication;
import com.codename1.backend.Config;
import com.codename1.backend.HttpServer;
import com.codename1.maven.annotations.AnnotatedClass;
import com.codename1.maven.annotations.AnnotationProcessor;
import com.codename1.maven.annotations.ClassScanner;
import com.codename1.maven.annotations.JavaSourceCompiler;
import com.codename1.maven.annotations.ProcessorContext;
import com.codename1.build.SystemStreamLog;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.ServerSocket;
import java.net.URL;
import java.nio.file.Files;
import java.net.URLClassLoader;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/// The Spring-style programming model, end to end: sources that use it are
/// compiled, the processors resolve, weave and generate, and the generated
/// wiring then RUNS -- a real server on a real port, a real SQLite database --
/// because a wiring that compiles and injects the wrong bean, or a transaction
/// that begins and never rolls back, is exactly what a source-text assertion
/// would miss.
public class BackendBeansTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private static final String PKG = "package com.example;\n"
            + "import com.codename1.backend.*;\n"
            + "import com.codename1.backend.annotations.*;\n"
            + "import java.util.*;\n"
            + "import java.util.concurrent.*;\n"
            + "import java.util.concurrent.atomic.*;\n";

    private static Map<String, String> sample() {
        Map<String, String> s = new LinkedHashMap<String, String>();
        s.put("com.example.Greeter", PKG
                + "public interface Greeter { String greet(String name); }\n");
        s.put("com.example.PoliteGreeter", PKG
                + "@Component\n"
                + "public class PoliteGreeter implements Greeter {\n"
                + "    @Value(\"${greeting.prefix:Hello}\") private String prefix;\n"
                + "    private int initialized;\n"
                + "    @PostConstruct void init() { initialized++; }\n"
                + "    public String greet(String name) {\n"
                + "        return prefix + \", \" + name + \" (\" + initialized + \")\";\n"
                + "    }\n"
                + "}\n");
        s.put("com.example.Notes", PKG
                + "@Component\n"
                + "public class Notes {\n"
                + "    private final DataSource db;\n"
                + "    public Notes(DataSource db) { this.db = db; }\n"
                + "    @PostConstruct public void schema() throws java.io.IOException {\n"
                + "        db.execute(\"CREATE TABLE IF NOT EXISTS notes (text TEXT)\", null);\n"
                + "    }\n"
                + "    @Transactional\n"
                + "    public void addTwo(String a, String b) throws java.io.IOException {\n"
                + "        db.execute(\"INSERT INTO notes (text) VALUES (?)\", new Object[] {a});\n"
                + "        if (b == null) { throw new IllegalStateException(\"no second note\"); }\n"
                + "        db.execute(\"INSERT INTO notes (text) VALUES (?)\", new Object[] {b});\n"
                + "    }\n"
                + "    @Transactional(readOnly = true)\n"
                + "    public int count() throws java.io.IOException {\n"
                + "        Map row = db.queryOne(\"SELECT COUNT(*) AS n FROM notes\", null);\n"
                + "        return ((Number) row.get(\"n\")).intValue();\n"
                + "    }\n"
                + "}\n");
        s.put("com.example.Jobs", PKG
                + "@Component\n"
                + "public class Jobs {\n"
                + "    public final AtomicInteger runs = new AtomicInteger();\n"
                + "    @Scheduled(fixedRate = 20)\n"
                + "    public void tick() { runs.incrementAndGet(); }\n"
                + "    @Async\n"
                + "    public Future later(String v) {\n"
                + "        return AsyncResult.of(v + \" on \" + (Thread.currentThread().getName()"
                + ".startsWith(\"cn1-task\") ? \"a task thread\" : \"the caller\"));\n"
                + "    }\n"
                + "}\n");
        s.put("com.example.RequestInfo", PKG
                + "@Component @Scope(\"request\")\n"
                + "public class RequestInfo {\n"
                + "    private final String id = String.valueOf(System.nanoTime());\n"
                + "    public String id() { return id; }\n"
                + "}\n");
        s.put("com.example.Cache", PKG
                + "@Component @ManagedResource(objectName = \"cache\")\n"
                + "public class Cache {\n"
                + "    private int cleared;\n"
                + "    @ManagedAttribute public int getSize() { return 3 - cleared; }\n"
                + "    @ManagedOperation public void clear() { cleared = 3; }\n"
                + "}\n");
        s.put("com.example.Api", PKG
                + "@RestController\n"
                + "public class Api {\n"
                + "    @Autowired private Greeter greeter;\n"
                + "    @Autowired private RequestInfo request;\n"
                + "    private final Notes notes;\n"
                + "    private final Jobs jobs;\n"
                + "    public Api(Notes notes, Jobs jobs) { this.notes = notes; this.jobs = jobs; }\n"
                + "    @GetMapping(\"/hello/{name}\")\n"
                + "    public String hello(@PathVariable(\"name\") String name) {\n"
                + "        return greeter.greet(name);\n"
                + "    }\n"
                + "    @PostMapping(\"/notes\")\n"
                + "    public String add(@RequestParam(\"a\") String a,\n"
                + "                      @RequestParam(value = \"b\", required = false) String b)\n"
                + "            throws Exception {\n"
                + "        try { notes.addTwo(a, b); } catch (IllegalStateException e) {\n"
                + "            return \"rolled back\";\n"
                + "        }\n"
                + "        return \"ok\";\n"
                + "    }\n"
                + "    @GetMapping(\"/notes/count\")\n"
                + "    public String count() throws Exception { return String.valueOf(notes.count()); }\n"
                + "    @GetMapping(\"/async\")\n"
                + "    public String async() throws Exception { return (String) jobs.later(\"x\").get(); }\n"
                + "    @GetMapping(\"/ticks\")\n"
                + "    public String ticks() { return String.valueOf(jobs.runs.get()); }\n"
                + "    @GetMapping(\"/rid\")\n"
                + "    public String rid() { return request.id() + \"|\" + request.id(); }\n"
                + "    @McpTool(description = \"Greets someone\")\n"
                + "    public String greet(@McpParam(\"name\") String name) { return greeter.greet(name); }\n"
                + "}\n");
        return s;
    }

    @Test
    public void theGeneratedWiringRunsTheSample() throws Exception {
        File classes = compile(sample());
        ProcessorContext ctx = process(classes);
        assertNoErrors(ctx);
        URLClassLoader loader = new URLClassLoader(new URL[] {classes.toURI().toURL()},
                getClass().getClassLoader());
        BackendApplication app = (BackendApplication) loader
                .loadClass("com.example.BackendWiring").newInstance();
        int port = freePort();
        Properties settings = new Properties();
        settings.setProperty(Config.SERVER_PORT, String.valueOf(port));
        settings.setProperty("greeting.prefix", "Hi");
        // What the generated main does, with the development tools a JVM build has.
        Backend backend = withApplication(withManagement(withMcp(Backend.builder(Config.of(settings, "dev"))
                .quiet()
                .requiresDataSource(), new com.codename1.impl.backend.mcp.DevTools())), app)
                .start();
        try {
            // Field injection into a private field, @Value, and a package-private
            // @PostConstruct that ran exactly once.
            assertEquals("Hi, Ada (1)", http("GET", port, "/hello/Ada"));
            // A transaction that commits, and one whose unchecked exception
            // rolls back the insert that came before it.
            assertEquals("ok", http("POST", port, "/notes?a=one&b=two"));
            assertEquals("2", http("GET", port, "/notes/count"));
            assertEquals("rolled back", http("POST", port, "/notes?a=three"));
            assertEquals("the first insert of a rolled-back transaction was kept", "2",
                    http("GET", port, "/notes/count"));
            // @Async runs on a task thread and the caller's Future completes.
            assertEquals("x on a task thread", http("GET", port, "/async"));
            // Request scope: one instance within a request, another in the next.
            String first = http("GET", port, "/rid");
            String[] halves = first.split("\\|");
            assertEquals("a request-scoped bean changed within one request", halves[0], halves[1]);
            assertNotEquals("two requests shared a request-scoped bean", first,
                    http("GET", port, "/rid"));
            // The scheduled job fires on its own.
            long deadline = System.currentTimeMillis() + 5000;
            while (Integer.parseInt(http("GET", port, "/ticks")) < 3
                    && System.currentTimeMillis() < deadline) {
                Thread.sleep(20);
            }
            assertTrue("the fixed-rate job did not run",
                    Integer.parseInt(http("GET", port, "/ticks")) >= 3);
            // The MCP endpoint lists and calls the tool, and the dev tools see
            // the routes and the managed bean.
            String tools = post(port, "/mcp",
                    "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"tools/list\"}");
            assertTrue(tools, tools.contains("\"greet\""));
            String call = post(port, "/mcp", "{\"jsonrpc\":\"2.0\",\"id\":2,\"method\":"
                    + "\"tools/call\",\"params\":{\"name\":\"greet\",\"arguments\":"
                    + "{\"name\":\"Bob\"}}}");
            assertTrue(call, call.contains("Hi, Bob (1)"));
            String managed = http("GET", port, "/manage/managed");
            assertTrue(managed, managed.contains("\"size\":3"));
            String routes = post(port, "/mcp", "{\"jsonrpc\":\"2.0\",\"id\":3,\"method\":"
                    + "\"tools/call\",\"params\":{\"name\":\"backend_routes\"}}");
            // backend_call sends a request through the running server. Its method
            // was once named like McpTool.call, and the tool recursed into itself.
            String sent = post(port, "/mcp", "{\"jsonrpc\":\"2.0\",\"id\":31,\"method\":"
                    + "\"tools/call\",\"params\":{\"name\":\"backend_call\",\"arguments\":"
                    + "{\"method\":\"GET\",\"path\":\"/hello/Cy\"}}}");
            assertTrue(sent, sent.contains("Hi, Cy") && sent.contains("\"isError\":false"));
            assertTrue(routes, routes.contains("/hello/{name}"));
            String beans = post(port, "/mcp", "{\"jsonrpc\":\"2.0\",\"id\":4,\"method\":"
                    + "\"tools/call\",\"params\":{\"name\":\"backend_beans\"}}");
            assertTrue(beans, beans.contains("politeGreeter"));
            String sql = post(port, "/mcp", "{\"jsonrpc\":\"2.0\",\"id\":5,\"method\":"
                    + "\"tools/call\",\"params\":{\"name\":\"backend_sql\",\"arguments\":"
                    + "{\"sql\":\"SELECT text FROM notes ORDER BY text\"}}}");
            assertTrue(sql, sql.contains("one") && sql.contains("two") && !sql.contains("three"));
            String refused = post(port, "/mcp", "{\"jsonrpc\":\"2.0\",\"id\":6,\"method\":"
                    + "\"tools/call\",\"params\":{\"name\":\"backend_sql\",\"arguments\":"
                    + "{\"sql\":\"DELETE FROM notes\"}}}");
            assertTrue("a write ran without write=true: " + refused,
                    refused.contains("\"isError\":true"));
            // Begins like a read, deletes like a write: the engine must refuse it.
            String disguised = post(port, "/mcp", "{\"jsonrpc\":\"2.0\",\"id\":7,\"method\":"
                    + "\"tools/call\",\"params\":{\"name\":\"backend_sql\",\"arguments\":"
                    + "{\"sql\":\"WITH x AS (SELECT 1) DELETE FROM notes\"}}}");
            assertTrue("a disguised write ran without write=true: " + disguised,
                    disguised.contains("\"isError\":true"));
            String still = post(port, "/mcp", "{\"jsonrpc\":\"2.0\",\"id\":8,\"method\":"
                    + "\"tools/call\",\"params\":{\"name\":\"backend_sql\",\"arguments\":"
                    + "{\"sql\":\"SELECT text FROM notes ORDER BY text\"}}}");
            assertTrue(still, still.contains("one") && still.contains("two"));
            String metrics = http("GET", port, "/manage/prometheus");
            assertTrue(metrics, metrics.contains("http_server_request_duration_bucket"));
            // The scheduler is built by the application after the server knows it
            // measures; its runs must still be recorded.
            assertTrue("the scheduled job's runs were not measured: " + metrics,
                    metrics.contains("Jobs.tick"));
        } finally {
            backend.stop();
        }
    }

    @Test
    public void theEntryPointNamesTheWiring() throws Exception {
        File classes = compile(sample());
        RestControllerAnnotationProcessor proc = new RestControllerAnnotationProcessor();
        ProcessorContext ctx = process(classes, proc);
        assertNoErrors(ctx);
        String bootstrap = proc.generateBootstrap("com.example");
        assertTrue(bootstrap, bootstrap.contains("cn1Access.application(cn1Builder, new com.example.BackendWiring())"));
        assertTrue("a bean takes a DataSource, so the entry point must ask for a database:\n"
                + bootstrap, bootstrap.contains(".requiresDataSource()"));
        String wiring = proc.generateWiring("com.example");
        assertTrue(wiring, wiring.contains("new com.example.Api("));
        assertTrue("the private field is injected through the woven setter:\n" + wiring,
                wiring.contains(".cn1$inject$greeter("));
    }

    private static Map<String, String> dtoSample() {
        Map<String, String> s = new LinkedHashMap<String, String>();
        s.put("com.example.Priority", PKG + "public enum Priority { LOW, HIGH }\n");
        s.put("com.example.Tag", PKG + "public class Tag {\n"
                + "    public String name;\n"
                + "    public Tag() { }\n"
                + "    public Tag(String name) { this.name = name; }\n"
                + "}\n");
        s.put("com.example.Note", PKG + "public class Note {\n"
                + "    public long id;\n"
                + "    public String title;\n"
                + "    public Date due;\n"
                + "    public Priority priority;\n"
                + "    public List<Tag> tags;\n"
                + "    @com.codename1.annotations.JsonProperty(\"is_done\") public boolean done;\n"
                + "    @com.codename1.annotations.JsonIgnore public String secret = \"s3cret\";\n"
                + "    public transient String cache = \"cached\";\n"
                + "    private int rank;\n"
                + "    public int getRank() { return rank; }\n"
                + "    public void setRank(int rank) { this.rank = rank; }\n"
                + "    public byte[] blob;\n"
                + "    public Map<String, Integer> counts;\n"
                + "    public Note() { }\n"
                + "}\n");
        s.put("com.example.Special", PKG + "public class Special extends Note {\n"
                + "    public String extra = \"more\";\n"
                + "}\n");
        s.put("com.example.Node", PKG + "public class Node {\n"
                + "    public Node next;\n"
                + "}\n");
        s.put("com.example.Box", PKG + "public class Box {\n"
                + "    public Object content;\n"
                + "    public Map extras = new LinkedHashMap();\n"
                + "}\n");
        s.put("com.example.Loner", PKG + "public class Loner {\n"
                + "    public String x = \"y\";\n"
                + "}\n");
        s.put("com.example.Api", PKG
                + "@RestController public class Api {\n"
                + "    static Note note() {\n"
                + "        Note n = new Note();\n"
                + "        n.id = 7; n.title = \"hi\"; n.due = new Date(86400000L);\n"
                + "        n.priority = Priority.HIGH; n.done = true; n.setRank(3);\n"
                + "        n.tags = new ArrayList<Tag>(); n.tags.add(new Tag(\"a\"));\n"
                + "        n.blob = new byte[] {1, 2, 3};\n"
                + "        n.counts = new LinkedHashMap<String, Integer>(); n.counts.put(\"x\", 1);\n"
                + "        return n;\n"
                + "    }\n"
                + "    @GetMapping(\"/note\") public Note one() { return note(); }\n"
                + "    @GetMapping(\"/notes\") public List<Note> all() {\n"
                + "        List<Note> out = new ArrayList<Note>();\n"
                + "        out.add(note()); out.add(new Special());\n"
                + "        return out;\n"
                + "    }\n"
                + "    @PostMapping(\"/echo\") public Note echo(@RequestBody Note n) { return n; }\n"
                + "    @PostMapping(\"/count\") public String count(@RequestBody List<Note> ns) {\n"
                + "        return ns.size() + \":\" + ns.get(1).tags.get(0).name;\n"
                + "    }\n"
                + "    @GetMapping(\"/loop\") public Node loop() {\n"
                + "        Node a = new Node(); a.next = a; return a;\n"
                + "    }\n"
                + "    @GetMapping(\"/box\") public Box box() {\n"
                + "        Box b = new Box(); b.content = new Tag(\"inside\");\n"
                + "        b.extras.put(\"when\", new Date(5L));\n"
                + "        b.extras.put(\"level\", Priority.LOW);\n"
                + "        return b;\n"
                + "    }\n"
                + "    @GetMapping(\"/opaque\") public Box opaque() {\n"
                + "        Box b = new Box(); b.content = new Loner(); return b;\n"
                + "    }\n"
                + "}\n");
        return s;
    }

    @Test
    public void aControllerReturnsAndAcceptsItsOwnClassesAsJson() throws Exception {
        File classes = compile(dtoSample());
        assertNoErrors(process(classes));
        int port = freePort();
        Backend backend = start(classes, port, new Properties());
        try {
            String one = http("GET", port, "/note");
            for (String part : new String[] {"\"id\":7", "\"title\":\"hi\"", "\"due\":86400000",
                    "\"priority\":\"HIGH\"", "\"tags\":[{\"name\":\"a\"}]", "\"is_done\":true",
                    "\"rank\":3", "\"blob\":\"AQID\"", "\"counts\":{\"x\":1}"}) {
                assertTrue(part + " missing from " + one, one.contains(part));
            }
            assertFalse("@JsonIgnore was written: " + one, one.contains("s3cret"));
            assertFalse("a transient field was written: " + one, one.contains("cached"));

            String all = http("GET", port, "/notes");
            assertTrue("a subclass was written as its declared type: " + all,
                    all.contains("\"extra\":\"more\""));

            String echoed = post(port, "/echo", "{\"id\":9,\"title\":\"t\",\"unknown\":[1],"
                    + "\"due\":\"1970-01-02T00:00:00Z\",\"priority\":\"LOW\",\"is_done\":true,"
                    + "\"rank\":5,\"tags\":[{\"name\":\"b\"}],\"blob\":\"AQID\","
                    + "\"counts\":{\"y\":2}}");
            for (String part : new String[] {"\"id\":9", "\"due\":86400000", "\"priority\":\"LOW\"",
                    "\"is_done\":true", "\"rank\":5", "\"tags\":[{\"name\":\"b\"}]",
                    "\"blob\":\"AQID\"", "\"counts\":{\"y\":2}"}) {
                assertTrue(part + " missing from " + echoed, echoed.contains(part));
            }
            assertTrue(post(port, "/count", "[{},{\"tags\":[{\"name\":\"z\"}]}]").equals("2:z"));

            assertEquals("HTTP 400: $.id: expected a whole number from -9223372036854775808 to "
                    + "9223372036854775807, got a string", post(port, "/echo", "{\"id\":\"x\"}"));
            assertEquals("HTTP 400: $[1].tags[0].name: expected a string, got the number 5",
                    post(port, "/count", "[{},{\"tags\":[{\"name\":5}]}]"));
            assertEquals("HTTP 400: $.priority: expected one of LOW, HIGH, got a string",
                    post(port, "/echo", "{\"priority\":\"MEDIUM\"}"));
            assertEquals("HTTP 400: The request body is not valid JSON",
                    post(port, "/echo", "{nope"));
            assertTrue(http("GET", port, "/loop").startsWith("HTTP 500"));
            // An Object field is written by what it holds: a class this build
            // writes goes through its codec, a Date as millis, an enum by name.
            assertEquals("{\"content\":{\"name\":\"inside\"},\"extras\":{\"when\":5,"
                    + "\"level\":\"LOW\"}}", http("GET", port, "/box"));
            // A class with no codec is refused, never written as its toString().
            assertTrue(http("GET", port, "/opaque").startsWith("HTTP 500"));
        } finally {
            backend.stop();
        }
    }

    @Test
    public void theGuidesOrderExampleWorksAsDocumented() throws Exception {
        // The developer guide's own files, not a copy: what the chapter shows is
        // what builds and answers here.
        File dir = new File("../../docs/demos/backend/src/main/java/com/codenameone/"
                + "developerguide/backend/orders");
        assertTrue(dir.getAbsolutePath(), dir.isDirectory());
        Map<String, String> s = new LinkedHashMap<String, String>();
        for (String name : new String[] {"Order", "OrderLine", "OrdersApi"}) {
            s.put("com.codenameone.developerguide.backend.orders." + name, new String(
                    java.nio.file.Files.readAllBytes(new File(dir, name + ".java").toPath()),
                    "UTF-8"));
        }
        File classes = compile(s);
        assertNoErrors(process(classes));
        URLClassLoader loader = new URLClassLoader(new URL[] {classes.toURI().toURL()},
                getClass().getClassLoader());
        BackendApplication app = (BackendApplication) loader.loadClass(
                "com.codenameone.developerguide.backend.orders.BackendWiring").newInstance();
        int port = freePort();
        Properties settings = new Properties();
        settings.setProperty(Config.SERVER_PORT, String.valueOf(port));
        Backend backend = withApplication(Backend.builder(Config.of(settings, "dev")).quiet(), app)
                .start();
        try {
            String placed = post(port, "/orders",
                    "{\"customer\":\"Ada\",\"lines\":[{\"sku\":\"A-1\",\"quantity\":2}]}");
            assertTrue(placed, placed.matches("\\{\"id\":1,\"customer\":\"Ada\","
                    + "\"placed_at\":[0-9]+,\"lines\":\\[\\{\"sku\":\"A-1\",\"quantity\":2\\}\\]\\}"));
            assertEquals(placed, http("GET", port, "/orders/1"));
            assertTrue(http("GET", port, "/orders/2").startsWith("HTTP 404"));
        } finally {
            backend.stop();
        }
    }

    @Test
    public void anMcpToolReadsAndWritesItsTypesThroughTheCodecs() throws Exception {
        Map<String, String> s = new LinkedHashMap<String, String>();
        s.put("com.example.Tag", PKG + "public class Tag { public String name; }\n");
        s.put("com.example.Shop", PKG
                + "@Component public class Shop {\n"
                + "    @McpTool(description = \"Totals the ids under a tag\")\n"
                + "    public Tag total(@McpParam(\"ids\") List<Integer> ids,\n"
                + "                     @McpParam(\"tag\") Tag tag) {\n"
                + "        int sum = 0;\n"
                + "        for (Integer id : ids) { sum += id.intValue(); }\n"
                + "        Tag out = new Tag(); out.name = tag.name + sum; return out;\n"
                + "    }\n"
                + "}\n");
        s.put("com.example.Api", PKG + "@RestController public class Api {\n"
                + "    @GetMapping(\"/x\") public String x() { return \"x\"; }\n"
                + "}\n");
        File classes = compile(s);
        assertNoErrors(process(classes));
        URLClassLoader loader = new URLClassLoader(new URL[] {classes.toURI().toURL()},
                getClass().getClassLoader());
        BackendApplication app = (BackendApplication) loader
                .loadClass("com.example.BackendWiring").newInstance();
        int port = freePort();
        Properties settings = new Properties();
        settings.setProperty(Config.SERVER_PORT, String.valueOf(port));
        Backend backend = withApplication(withMcp(Backend.builder(Config.of(settings, "dev")).quiet(), null), app).start();
        try {
            String tools = post(port, "/mcp", "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":"
                    + "\"tools/list\"}");
            assertTrue(tools, tools.contains("\"ids\":{\"type\":\"array\""));
            assertTrue(tools, tools.contains("\"tag\":{\"type\":\"object\""));
            // List<Integer> holds Integers, not the parser's Longs, and the Tag
            // that comes back is an object, not its toString().
            String call = post(port, "/mcp", "{\"jsonrpc\":\"2.0\",\"id\":2,\"method\":"
                    + "\"tools/call\",\"params\":{\"name\":\"total\",\"arguments\":"
                    + "{\"ids\":[1,2],\"tag\":{\"name\":\"x\"}}}}");
            assertTrue(call, call.contains("\"text\":\"{\\\"name\\\":\\\"x3\\\"}\""));
            assertTrue(call, call.contains("\"isError\":false"));
            String wrong = post(port, "/mcp", "{\"jsonrpc\":\"2.0\",\"id\":3,\"method\":"
                    + "\"tools/call\",\"params\":{\"name\":\"total\",\"arguments\":"
                    + "{\"ids\":[\"a\"],\"tag\":{}}}}");
            assertTrue(wrong, wrong.contains("$.ids[0]: expected a whole number"));
            assertTrue(wrong, wrong.contains("\"isError\":true"));
            String missing = post(port, "/mcp", "{\"jsonrpc\":\"2.0\",\"id\":4,\"method\":"
                    + "\"tools/call\",\"params\":{\"name\":\"total\",\"arguments\":"
                    + "{\"ids\":[]}}}");
            assertTrue(missing, missing.contains("Missing required argument \\\"tag\\\""));
        } finally {
            backend.stop();
        }
    }

    @Test
    public void anMcpToolTheCodecsCannotServeIsABuildError() throws Exception {
        Map<String, String> s = new LinkedHashMap<String, String>();
        s.put("com.example.Shop", PKG
                + "@Component public class Shop {\n"
                + "    @McpTool(description = \"a\")\n"
                + "    public String a(@McpParam(\"ids\") int[][] ids) { return \"a\"; }\n"
                + "    @McpTool(description = \"b\")\n"
                + "    public StringBuilder b() { return null; }\n"
                + "}\n");
        String errors = String.valueOf(process(compile(s)).getErrors());
        assertTrue(errors, errors.contains("Parameter 1 of @McpTool"));
        assertTrue(errors, errors.contains("which has more than one dimension"));
        assertTrue(errors, errors.contains("returns java.lang.StringBuilder, which cannot be "
                + "written as JSON"));
    }

    @Test
    public void twoClassesFoldingToOneCodecNameFailTheBuild() throws Exception {
        Map<String, String> s = new LinkedHashMap<String, String>();
        s.put("com.example.Outer_Inner", PKG + "public class Outer_Inner { public int a; }\n");
        s.put("com.example.Outer", PKG + "public class Outer {\n"
                + "    public static class Inner { public int b; }\n"
                + "}\n");
        s.put("com.example.Api", PKG + "@RestController public class Api {\n"
                + "    @GetMapping(\"/a\") public Outer_Inner a() { return null; }\n"
                + "    @GetMapping(\"/b\") public Outer.Inner b() { return null; }\n"
                + "}\n");
        String errors = String.valueOf(process(compile(s)).getErrors());
        assertTrue(errors, errors.contains("would both get the JSON codec "
                + "com.example.Outer_InnerCn1Json. Rename one of them."));
    }

    /// The JSON contract options of #5995 on one running server: renamed and
    /// aliased members, required ones, absent versus explicit null, a strict
    /// class, members left out when null, string-shaped numbers and dates, an
    /// adapter on a field and on a class, an immutable class read through its
    /// @JsonCreator, a generic class used with its type argument, and arrays.
    @Test
    public void jsonContractOptionsHoldEndToEnd() throws Exception {
        String a = "@com.codename1.annotations.";
        Map<String, String> s = new LinkedHashMap<String, String>();
        s.put("com.example.Money", PKG + a + "JsonAdapter(MoneyAdapter.class)\n"
                + "public final class Money {\n"
                + "    public final long cents;\n"
                + "    public Money(long cents) { this.cents = cents; }\n"
                + "}\n");
        s.put("com.example.MoneyAdapter", PKG + "public class MoneyAdapter implements "
                + "com.codename1.annotations.JsonTypeAdapter<Money> {\n"
                + "    public Object toJson(Money m) {\n"
                + "        return m == null ? null : (m.cents / 100) + \".\" + (m.cents % 100 < 10 ? \"0\" : \"\") + (m.cents % 100);\n"
                + "    }\n"
                + "    public Money fromJson(Object j) {\n"
                + "        if (!(j instanceof String)) { throw new IllegalArgumentException(\"expected an amount\"); }\n"
                + "        String t = (String) j;\n"
                + "        int dot = t.indexOf('.');\n"
                + "        return new Money(Long.parseLong(t.substring(0, dot)) * 100 + Long.parseLong(t.substring(dot + 1)));\n"
                + "    }\n"
                + "}\n");
        s.put("com.example.Upper", PKG + "public class Upper implements "
                + "com.codename1.annotations.JsonTypeAdapter<String> {\n"
                + "    public Object toJson(String v) { return v == null ? null : \"<\" + v + \">\"; }\n"
                + "    public String fromJson(Object j) { return j == null ? null : String.valueOf(j) + \"!\"; }\n"
                + "}\n");
        s.put("com.example.Point", PKG + a + "JsonStrict\n"
                + "public final class Point {\n"
                + "    private final int x;\n"
                + "    private final int y;\n"
                + "    " + a + "JsonCreator\n"
                + "    public Point(" + a + "JsonProperty(value = \"x\", required = true) int x,\n"
                + "                 " + a + "JsonProperty(value = \"y\", aliases = \"why\") int y) {\n"
                + "        this.x = x; this.y = y;\n"
                + "    }\n"
                + "    public int getX() { return x; }\n"
                + "    public int getY() { return y; }\n"
                + "}\n");
        s.put("com.example.Page", PKG + "public class Page<T> {\n"
                + "    public List<T> items;\n"
                + "    public T first;\n"
                + "    public T[] none;\n"
                + "}\n");
        s.put("com.example.Order", PKG + a + "JsonOmitNull\n"
                + "public class Order {\n"
                + "    " + a + "JsonProperty(value = \"order_id\", aliases = {\"orderId\", \"id\"}, required = true)\n"
                + "    public String id;\n"
                + "    public String note = \"unset\";\n"
                + "    " + a + "JsonFormat(com.codename1.annotations.JsonFormat.Shape.STRING)\n"
                + "    public long big;\n"
                + "    " + a + "JsonFormat(com.codename1.annotations.JsonFormat.Shape.STRING)\n"
                + "    public Date at;\n"
                + "    public Money total;\n"
                + "    " + a + "JsonAdapter(Upper.class) public String shout;\n"
                + "    public int[] counts;\n"
                + "    public Point[] path;\n"
                + "    public Page<Point> page;\n"
                + "}\n");
        s.put("com.example.Api", PKG + "@RestController public class Api {\n"
                + "    @PostMapping(\"/order\") public Order order(@RequestBody Order o) { return o; }\n"
                + "    @PostMapping(\"/note\") public String note(@RequestBody Order o) {\n"
                + "        return String.valueOf(o.note);\n"
                + "    }\n"
                + "    @PostMapping(\"/point\") public Point point(@RequestBody Point p) { return p; }\n"
                + "}\n");
        File classes = compile(s);
        ProcessorContext ctx = process(classes);
        assertNoErrors(ctx);
        int port = freePort();
        Backend backend = start(classes, port, new Properties());
        try {
            String order = post(port, "/order", "{\"orderId\":\"o1\",\"big\":\"9007199254740993\","
                    + "\"at\":86400000,\"total\":\"12.05\",\"shout\":\"hey\",\"counts\":[1,2],"
                    + "\"path\":[{\"x\":1,\"why\":2}],\"page\":{\"items\":[{\"x\":3,\"y\":4}],"
                    + "\"first\":{\"x\":5}},\"extra\":true}");
            assertEquals("{\"order_id\":\"o1\",\"note\":\"unset\",\"big\":\"9007199254740993\","
                    + "\"at\":\"1970-01-02T00:00:00.000Z\",\"total\":\"12.05\",\"shout\":\"<hey!>\","
                    + "\"counts\":[1,2],\"path\":[{\"x\":1,\"y\":2}],\"page\":{\"items\":"
                    + "[{\"x\":3,\"y\":4}],\"first\":{\"x\":5,\"y\":0},\"none\":null}}", order);
            // Absent leaves the field as constructed; an explicit null sets it.
            assertEquals("unset", post(port, "/note", "{\"id\":\"a\"}"));
            assertEquals("null", post(port, "/note", "{\"id\":\"a\",\"note\":null}"));
            // Required: missing under every name is refused; explicit null is a value.
            assertEquals("HTTP 400: $.order_id: required member is missing",
                    post(port, "/note", "{\"note\":\"n\"}"));
            assertEquals("null", post(port, "/note", "{\"order_id\":null,\"note\":null}"));
            // A value read from an alias is reported under the alias it came in.
            String alias = post(port, "/note", "{\"orderId\":5}");
            assertTrue(alias, alias.startsWith("HTTP 400: $.orderId: "));
            assertEquals("HTTP 400: $.x: required member is missing",
                    post(port, "/point", "{\"y\":1}"));
            assertEquals("HTTP 400: $.x: expected a value, got null",
                    post(port, "/point", "{\"x\":null}"));
            // Strict refuses an unknown member, by path, nested too.
            assertEquals("HTTP 400: $.z: unknown member",
                    post(port, "/point", "{\"x\":1,\"z\":0}"));
            assertEquals("HTTP 400: $.path[0].colour: unknown member",
                    post(port, "/order", "{\"id\":\"a\",\"path\":[{\"x\":1,\"colour\":2}]}"));
            // An adapter's refusal is located; a numeric string must be a number.
            assertEquals("HTTP 400: $.total: expected an amount",
                    post(port, "/order", "{\"id\":\"a\",\"total\":5}"));
            assertTrue(post(port, "/order", "{\"id\":\"a\",\"big\":\"lots\"}")
                    .startsWith("HTTP 400: $.big: expected a whole number"));
            assertEquals("HTTP 400: $.counts[1]: expected a whole number from -2147483648 to "
                    + "2147483647, got a string",
                    post(port, "/order", "{\"id\":\"a\",\"counts\":[1,\"2\"]}"));
        } finally {
            backend.stop();
        }
    }

    @Test
    public void unsupportedJsonShapesFailTheBuildByName() throws Exception {
        String format = "@com.codename1.annotations.JsonFormat("
                + "com.codename1.annotations.JsonFormat.Shape.STRING)";
        assertJsonBuildError("public class Shape { public int[][] cells; }",
                "the array int[][], which has more than one dimension");
        assertJsonBuildError("public class Shape { " + format + " public boolean flag; }",
                "is marked @JsonFormat(STRING), which a boolean has no form of");
        assertJsonBuildError("public class Shape<T> { public T value; }",
                "has a type variable for its type (com.example.Shape)");
        assertJsonBuildError("public class Shape { @com.codename1.annotations.JsonAdapter("
                + "Conv.class) public String s; }\n"
                + "class Conv implements com.codename1.annotations.JsonTypeAdapter<String> {\n"
                + "    public Object toJson(String v) { return v; }\n"
                + "    public String fromJson(Object j) { return null; }\n"
                + "}", "which the generated code cannot create");
    }

    /// Builds a route returning `Shape`, declared by `source`, and expects `error`.
    @Test
    public void aGenericCodecNameThatFoldsOntoAClassIsABuildError() throws Exception {
        Map<String, String> s = new LinkedHashMap<String, String>();
        s.put("com.example.Page", PKG + "public class Page<T> { public T item; }\n");
        s.put("com.example.User", PKG + "public class User { public String n; }\n");
        // Page<com.example.User> and this class both mangle to one codec name.
        s.put("com.example.Page_com_example_User", PKG
                + "public class Page_com_example_User { public String n; }\n");
        s.put("com.example.Api", PKG + "@RestController public class Api {\n"
                + "    @GetMapping(\"/p\") public Page<User> p() { return null; }\n"
                + "    @GetMapping(\"/q\") public Page_com_example_User q() { return null; }\n"
                + "}\n");
        String errors = String.valueOf(process(compile(s)).getErrors());
        assertTrue(errors, errors.contains("would both get the JSON codec "
                + "com.example.Page_com_example_UserCn1Json"));
    }

    private void assertJsonBuildError(String source, String error) throws Exception {
        Map<String, String> s = new LinkedHashMap<String, String>();
        s.put("com.example.Shape", PKG + source + "\n");
        s.put("com.example.Api", PKG + "@RestController public class Api {\n"
                + "    @GetMapping(\"/s\") public Shape s() { return null; }\n"
                + "}\n");
        String errors = String.valueOf(process(compile(s)).getErrors());
        assertTrue(errors, errors.contains(error));
    }

    @Test
    public void aProjectClassWithAGeneratedNameFailsTheBuild() throws Exception {
        Map<String, String> s = new LinkedHashMap<String, String>();
        s.put("com.example.Foo", PKG + "@Component public class Foo {\n"
                + "    @Timed(\"foo.work\") public void work() { }\n"
                + "}\n");
        // Exactly the support class the build would generate for Foo's aspects.
        s.put("com.example.FooCn1Aspects", PKG + "public class FooCn1Aspects { }\n");
        s.put("com.example.Api", PKG + "@RestController public class Api {\n"
                + "    @GetMapping(\"/x\") public String x() { return \"x\"; }\n"
                + "}\n");
        String errors = String.valueOf(process(compile(s)).getErrors());
        assertTrue(errors, errors.contains("com.example.FooCn1Aspects already exists, and the "
                + "class the build generates under that name would replace it"));
    }

    @Test
    public void aSubclassReachingTheTypeThroughADependencyIsDispatched() throws Exception {
        // The library is compiled on its own and seen only on the classpath, the
        // way a dependency jar is.
        Map<String, String> lib = new LinkedHashMap<String, String>();
        lib.put("com.lib.LibraryBase", "package com.lib;\n"
                + "public class LibraryBase { public String base = \"b\"; }\n");
        lib.put("com.lib.LibraryResult", "package com.lib;\n"
                + "public class LibraryResult extends LibraryBase { public String mid = \"m\"; }\n");
        File libClasses = compile(lib);
        Map<String, String> s = new LinkedHashMap<String, String>();
        s.put("com.example.AppResult", PKG + "public class AppResult extends "
                + "com.lib.LibraryResult { public String app = \"a\"; }\n");
        s.put("com.example.Api", PKG + "@RestController public class Api {\n"
                + "    @GetMapping(\"/r\") public com.lib.LibraryBase r() { return new AppResult(); }\n"
                + "}\n");
        File classes = tmp.newFolder();
        List<File> cp = new ArrayList<File>(backendClasspath());
        cp.add(libClasses);
        JavaSourceCompiler.compile(s, classes, cp);
        ProcessorContext ctx = process(classes, new RestControllerAnnotationProcessor(),
                libClasses);
        assertNoErrors(ctx);
        String base = BackendJsonCodecs.of(ctx).sources().get("com.lib.LibraryBaseCn1Json");
        assertNotNull(base);
        assertTrue("the project subclass was left out of the dispatch:\n" + base,
                base.contains("v instanceof com.example.AppResult"));
    }

    /// cn1.json.omitNulls is spring.jackson.default-property-inclusion=non_null:
    /// the expected bodies are what Jackson 2.18 wrote for the same objects --
    /// null properties and null Map values (nested and top level) left out, a
    /// null inside a list kept. Without the setting nulls are written, as before.
    @Test
    public void omitNullsMatchesJacksonNonNull() throws Exception {
        Map<String, String> s = new LinkedHashMap<String, String>();
        s.put("com.example.D", PKG + "public class D {\n"
                + "    public String a; public String b = \"x\";\n"
                + "    public java.util.List<String> l;\n"
                + "    public java.util.Map<String, Integer> m;\n"
                + "}\n");
        s.put("com.example.Api", PKG + "@RestController public class Api {\n"
                + "    @GetMapping(\"/d\") public D d() {\n"
                + "        D d = new D(); d.l = new java.util.ArrayList<String>();\n"
                + "        d.l.add(\"p\"); d.l.add(null);\n"
                + "        d.m = new java.util.LinkedHashMap<String, Integer>();\n"
                + "        d.m.put(\"k\", null); d.m.put(\"v\", 1); return d;\n"
                + "    }\n"
                + "    @GetMapping(\"/map\") public java.util.Map<String, Object> map() {\n"
                + "        java.util.Map<String, Object> m = new java.util.LinkedHashMap<String, Object>();\n"
                + "        m.put(\"n\", null); m.put(\"y\", 2); return m;\n"
                + "    }\n"
                + "}\n");
        String[][] cases = {
            {"cn1.json.omitNulls=true\n", "{\"b\":\"x\",\"l\":[\"p\",null],\"m\":{\"v\":1}}",
                "{\"y\":2}"},
            {"", "{\"a\":null,\"b\":\"x\",\"l\":[\"p\",null],\"m\":{\"k\":null,\"v\":1}}",
                "{\"n\":null,\"y\":2}"},
        };
        for (String[] c : cases) {
            File classes = compile(s);
            writeProperties(classes, "application.properties", c[0]);
            assertNoErrors(process(classes));
            int port = freePort();
            Properties settings = new Properties();
            if (c[0].length() > 0) {
                settings.setProperty("cn1.json.omitNulls", "true");
            }
            Backend backend = start(classes, port, settings);
            try {
                assertEquals(c[0], c[1], get(port, "/d"));
                assertEquals(c[0], c[2], get(port, "/map"));
            } finally {
                backend.stop();
            }
        }
    }

    /// cn1.json.getterProperties and cn1.json.isoDates are what a Spring Boot
    /// application's Jackson does by default. The expected members are what
    /// Jackson 2.17 (WRITE_DATES_AS_TIMESTAMPS off, as Spring Boot sets it) wrote
    /// for the same class: getters with no field are written under their bean
    /// name (URL -> url), an inherited one too; a transient field's getter is
    /// written; @JsonIgnore on the getter or on its field leaves it out;
    /// @JsonProperty renames it; a Date is ISO-8601 with a +00:00 offset.
    /// Compared as a set: Jackson's order follows reflection and means nothing.
    @Test
    public void getterPropertiesAndIsoDatesMatchSpringJackson() throws Exception {
        Map<String, String> s = new LinkedHashMap<String, String>();
        s.put("com.example.Base", PKG + "public class Base {\n"
                + "    public String getInherited() { return \"i\"; }\n"
                + "}\n");
        s.put("com.example.D", PKG + "public class D extends Base {\n"
                + "    public String first = \"Ada\"; public String last = \"L\";\n"
                + "    public transient String t = \"T\";\n"
                + "    @com.codename1.annotations.JsonIgnore public String hidden = \"h\";\n"
                + "    public java.util.Date when = new java.util.Date(1761381000000L);\n"
                + "    public String getFullName() { return first + \" \" + last; }\n"
                + "    public boolean isActive() { return true; }\n"
                + "    public String getURL() { return \"u\"; }\n"
                + "    public String getT() { return t; }\n"
                + "    public String getHidden() { return \"H\"; }\n"
                + "    @com.codename1.annotations.JsonIgnore public String getSecret() { return \"s\"; }\n"
                + "    @com.codename1.annotations.JsonProperty(\"nick\") public String getNickname() { return \"n\"; }\n"
                + "    public String getNothing() { return null; }\n"
                + "}\n");
        s.put("com.example.Api", PKG + "@RestController public class Api {\n"
                + "    @GetMapping(\"/d\") public D d() { return new D(); }\n"
                + "}\n");
        String[][] cases = {
            {"cn1.json.getterProperties=true\ncn1.json.isoDates=true\n",
                "{\"first\":\"Ada\",\"last\":\"L\",\"when\":\"2025-10-25T08:30:00.000+00:00\","
                + "\"active\":true,\"url\":\"u\",\"t\":\"T\",\"nothing\":null,"
                + "\"fullName\":\"Ada L\",\"inherited\":\"i\",\"nick\":\"n\"}"},
            {"", "{\"first\":\"Ada\",\"last\":\"L\",\"when\":1761381000000}"},
        };
        for (String[] c : cases) {
            File classes = compile(s);
            writeProperties(classes, "application.properties", c[0]);
            assertNoErrors(process(classes));
            int port = freePort();
            Backend backend = start(classes, port, new Properties());
            try {
                assertEquals(c[0], members(c[1]), members(get(port, "/d")));
            } finally {
                backend.stop();
            }
        }
    }

    /// Empty answers: by default a void handler sends 204 and a null result 404.
    /// Under cn1.web.springEmptyResponses both answer as Spring MVC does -- 200
    /// (or the @ResponseStatus) with an empty body -- for a String, a codec class
    /// and a Map alike. @ResponseStatus wins in both modes.
    @Test
    public void springEmptyResponsesFollowTheSetting() throws Exception {
        Map<String, String> s = new LinkedHashMap<String, String>();
        s.put("com.example.D", PKG + "public class D { public String a; }\n");
        s.put("com.example.Api", PKG + "@RestController public class Api {\n"
                + "    @PostMapping(\"/v\") public void v() { }\n"
                + "    @PostMapping(\"/a\") @ResponseStatus(202) public void a() { }\n"
                + "    @PostMapping(\"/s\") public String s() { return null; }\n"
                + "    @PostMapping(\"/d\") public D d() { return null; }\n"
                + "    @PostMapping(\"/m\") public Map<String, Object> m() { return null; }\n"
                + "    @PostMapping(\"/c\") @ResponseStatus(201) public D c() { return null; }\n"
                + "}\n");
        String[] routes = {"/v", "/a", "/s", "/d", "/m", "/c"};
        String[][] cases = {
            {"", "204", "202", "404", "404", "404", "404"},
            {"cn1.web.springEmptyResponses=true\n", "200", "202", "200", "200", "200", "201"},
        };
        for (String[] c : cases) {
            File classes = compile(s);
            writeProperties(classes, "application.properties", c[0]);
            assertNoErrors(process(classes));
            int port = freePort();
            Backend backend = start(classes, port, new Properties());
            try {
                for (int i = 0; i < routes.length; i++) {
                    HttpURLConnection h = (HttpURLConnection) new URL("http://127.0.0.1:"
                            + port + routes[i]).openConnection();
                    h.setRequestMethod("POST");
                    h.setDoOutput(true);
                    h.getOutputStream().close();
                    int code = h.getResponseCode();
                    assertEquals(c[0] + routes[i], Integer.parseInt(c[i + 1]), code);
                    java.io.InputStream in = code < 400 ? h.getInputStream() : h.getErrorStream();
                    assertEquals(c[0] + routes[i], -1, in == null ? -1 : in.read());
                    h.disconnect();
                }
            } finally {
                backend.stop();
            }
        }
    }

    /// @RequestParam binding as Spring MVC does it -- the expected answers were
    /// read off Spring 6.2's own converters: an empty value is null for a boxed
    /// number (and so missing when required), a blank one is a 400; a List
    /// splits ONE value on commas and trims, but takes repeated values as sent.
    @Test
    public void requestParamsBindAsSpringDoes() throws Exception {
        Map<String, String> s = new LinkedHashMap<String, String>();
        s.put("com.example.Api", PKG + "@RestController public class Api {\n"
                + "    @GetMapping(\"/n\") public String n(@RequestParam(value = \"n\", required = false) Long n) {\n"
                + "        return String.valueOf(n);\n"
                + "    }\n"
                + "    @GetMapping(\"/i\") public String i(@RequestParam(value = \"i\", required = false) Integer i) {\n"
                + "        return String.valueOf(i);\n"
                + "    }\n"
                + "    @GetMapping(\"/r\") public String r(@RequestParam(\"n\") Long n) { return String.valueOf(n); }\n"
                + "    @GetMapping(\"/l\") public String l(@RequestParam(\"d\") List<String> d) { return d.toString(); }\n"
                + "}\n");
        File classes = compile(s);
        assertNoErrors(process(classes));
        int port = freePort();
        Backend backend = start(classes, port, new Properties());
        try {
            String[][] cases = {
                {"/n?n=", "200", "null"}, {"/n", "200", "null"}, {"/n?n=5", "200", "5"},
                {"/n?n=%20%20", "400", null}, {"/i?i=", "200", "null"},
                {"/r?n=", "400", null}, {"/r?n=7", "200", "7"},
                {"/l?d=a,b", "200", "[a, b]"}, {"/l?d=a,%20b", "200", "[a, b]"},
                {"/l?d=a,b&d=c", "200", "[a,b, c]"}, {"/l?d=x", "200", "[x]"},
            };
            for (String[] c : cases) {
                HttpURLConnection h = (HttpURLConnection) new URL("http://127.0.0.1:" + port
                        + c[0]).openConnection();
                int code = h.getResponseCode();
                String err = code >= 400 && h.getErrorStream() != null
                        ? new String(readAll(h.getErrorStream()), "UTF-8") : "";
                assertEquals(c[0] + " " + err, Integer.parseInt(c[1]), code);
                if (c[2] != null) {
                    java.io.InputStream in = h.getInputStream();
                    String body = new String(readAll(in), "UTF-8");
                    assertEquals(c[0], c[2], body);
                }
                h.disconnect();
            }
        } finally {
            backend.stop();
        }
    }

    /// @ControllerAdvice selectors beyond basePackages, as Spring's
    /// HandlerTypePredicate applies them: assignableTypes (through an
    /// interface), annotations, and basePackageClasses; a controller none of
    /// them selects falls through to the default answer.
    @Test
    public void controllerAdviceSelectsByTypeAnnotationAndPackageClass() throws Exception {
        Map<String, String> s = new LinkedHashMap<String, String>();
        s.put("com.example.Pushy", PKG + "public interface Pushy {}\n");
        s.put("com.example.Marked", PKG + "@java.lang.annotation.Retention(java.lang.annotation.RetentionPolicy.CLASS)\n"
                + "public @interface Marked {}\n");
        s.put("com.example.PushApi", PKG + "@RestController public class PushApi implements Pushy {\n"
                + "    @GetMapping(\"/push\") public String push() { throw new IllegalArgumentException(\"p\"); }\n}\n");
        s.put("com.example.MarkedApi", PKG + "@RestController @Marked public class MarkedApi {\n"
                + "    @GetMapping(\"/marked\") public String marked() { throw new IllegalStateException(\"m\"); }\n}\n");
        s.put("com.example.OtherApi", PKG + "@RestController public class OtherApi {\n"
                + "    @GetMapping(\"/other\") public String other() { throw new IllegalArgumentException(\"o\"); }\n"
                + "    @GetMapping(\"/other2\") public String other2() { throw new IllegalStateException(\"o\"); }\n}\n");
        s.put("com.example.sub.SubApi", "package com.example.sub;\nimport com.codename1.backend.annotations.*;\n"
                + "@RestController public class SubApi {\n"
                + "    @GetMapping(\"/sub\") public String sub() { throw new UnsupportedOperationException(\"s\"); }\n}\n");
        s.put("com.example.PushAdvice", PKG + "@RestControllerAdvice(assignableTypes = Pushy.class)\n"
                + "public class PushAdvice {\n"
                + "    @ExceptionHandler(IllegalArgumentException.class) @ResponseStatus(418) public String bad(IllegalArgumentException e) { return \"push\"; }\n}\n");
        s.put("com.example.MarkAdvice", PKG + "@RestControllerAdvice(annotations = Marked.class)\n"
                + "public class MarkAdvice {\n"
                + "    @ExceptionHandler(IllegalStateException.class) @ResponseStatus(409) public String bad(IllegalStateException e) { return \"mark\"; }\n}\n");
        s.put("com.example.SubAdvice", PKG + "@RestControllerAdvice(basePackageClasses = com.example.sub.SubApi.class)\n"
                + "public class SubAdvice {\n"
                + "    @ExceptionHandler(UnsupportedOperationException.class) @ResponseStatus(422) public String bad(UnsupportedOperationException e) { return \"sub\"; }\n}\n");
        File classes = compile(s);
        assertNoErrors(process(classes));
        int port = freePort();
        Backend b = start(classes, port, new Properties());
        try {
            String[][] cases = {{"/push", "418"}, {"/marked", "409"}, {"/sub", "422"},
                {"/other", "500"}, {"/other2", "500"}};
            for (String[] c : cases) {
                HttpURLConnection h = (HttpURLConnection) new URL("http://127.0.0.1:" + port + c[0]).openConnection();
                assertEquals(c[0], Integer.parseInt(c[1]), h.getResponseCode());
            }
        } finally {
            b.stop();
        }
    }

    /// Spring's trailing /**: the prefix itself, any segments under it, never a
    /// longer name that merely starts the same; a more specific route still wins.
    @Test
    public void trailingDoubleStarMatchesAsSpringDoes() throws Exception {
        Map<String, String> s = new LinkedHashMap<String, String>();
        s.put("com.example.Ide", PKG + "@RestController public class Ide {\n"
                + "    @GetMapping(\"/ide/**\") public String any() { return \"any\"; }\n"
                + "    @GetMapping(\"/ide/index.html\") public String index() { return \"index\"; }\n"
                + "}\n");
        File classes = compile(s);
        assertNoErrors(process(classes));
        int port = freePort();
        Backend b = start(classes, port, new Properties());
        try {
            assertEquals("any", http("GET", port, "/ide"));
            assertEquals("any", http("GET", port, "/ide/"));
            assertEquals("any", http("GET", port, "/ide/a/b.js"));
            assertEquals("index", http("GET", port, "/ide/index.html"));
            HttpURLConnection h = (HttpURLConnection) new URL("http://127.0.0.1:" + port + "/idex").openConnection();
            assertEquals(404, h.getResponseCode());
        } finally {
            b.stop();
        }
        Map<String, String> bad = new LinkedHashMap<String, String>();
        bad.put("com.example.Bad", PKG + "@RestController public class Bad {\n"
                + "    @GetMapping(\"/a/*/b\") public String x() { return \"x\"; }\n}\n");
        ProcessorContext ctx = process(compile(bad));
        assertEquals(1, ctx.getErrors().size());
        assertTrue(ctx.getErrors().get(0).toString(), ctx.getErrors().get(0).toString().contains("'*' outside a variable"));
    }

    /// The Spring behaviours BuildCloud's port had worked around, each against a
    /// running server: produces on a String handler, an @ExceptionHandler that
    /// returns a DTO at its @ResponseStatus, repeated form fields into String[],
    /// @ModelAttribute with Spring's default name, a @Value String[] split on
    /// commas and trimmed, and a mapping inherited from a plain base class.
    @Test
    public void springHandlerAndValueParity() throws Exception {
        Map<String, String> s = new LinkedHashMap<String, String>();
        s.put("com.example.PaddleForm", PKG + "public class PaddleForm { private String a; private int b;\n"
                + " public String getA() { return a; } public void setA(String a) { this.a = a; }\n"
                + " public int getB() { return b; } public void setB(int b) { this.b = b; } }\n");
        s.put("com.example.Err", PKG + "public class Err { private String m; public Err(String m) { this.m = m; } public String getM() { return m; } }\n");
        s.put("com.example.Base", PKG + "public class Base {\n"
                + "    @GetMapping(\"/inherited\") public String inherited() { return \"base\"; }\n}\n");
        s.put("com.example.Api", PKG + "@RestController public class Api extends Base {\n"
                + "    @Value(\"${probe.list}\") String[] list;\n"
                + "    @Value(\"${probe.none:}\") String[] none;\n"
                + "    @GetMapping(value = \"/sj\", produces = \"application/json\") public String sj() { return \"{}\"; }\n"
                + "    @GetMapping(value = \"/sh\", produces = \"text/html\") public String sh() { return \"<b>\"; }\n"
                + "    @GetMapping(\"/boom\") public String boom() { throw new IllegalStateException(\"x\"); }\n"
                + "    @PostMapping(\"/fu\") public String fu(@RequestParam(\"fu\") String[] fu) { return Arrays.toString(fu); }\n"
                + "    @GetMapping(\"/fo\") public String fo(@RequestParam(value = \"fo\", required = false) String[] fo) { return Arrays.toString(fo); }\n"
                + "    @GetMapping(\"/lo\") public String lo(@RequestParam(value = \"lo\", required = false) List<String> lo) { return String.valueOf(lo); }\n"
                + "    @GetMapping(\"/ma\") public String ma(@ModelAttribute PaddleForm f) { return f.getA() + \"/\" + f.getB(); }\n"
                + "    @GetMapping(\"/val\") public String val() { return Arrays.toString(list) + none.length; }\n"
                + "    @ExceptionHandler(IllegalStateException.class) @ResponseStatus(400) public Err bad(IllegalStateException e) { return new Err(e.getMessage()); }\n"
                + "}\n");
        File classes = compile(s);
        assertNoErrors(process(classes));
        int port = freePort();
        Properties props = new Properties();
        props.setProperty("probe.list", "a, b ,c");
        Backend backend = start(classes, port, props);
        try {
            String[][] cases = {
                {"GET", "/sj", null, "200", "application/json", "{}"},
                {"GET", "/sh", null, "200", "text/html", "<b>"},
                {"GET", "/boom", null, "400", "application/json", "{\"m\":\"x\"}"},
                {"POST", "/fu", "fu=a&fu=b", "200", "text/plain", "[a, b]"},
                {"GET", "/fo", null, "200", "text/plain", "null"},
                {"GET", "/fo?fo=a,b", null, "200", "text/plain", "[a, b]"},
                {"GET", "/lo", null, "200", "text/plain", "null"},
                {"GET", "/lo?lo=x&lo=y", null, "200", "text/plain", "[x, y]"},
                {"GET", "/ma?a=x&b=3", null, "200", "text/plain", "x/3"},
                {"GET", "/val", null, "200", "text/plain", "[a, b, c]0"},
                {"GET", "/inherited", null, "200", "text/plain", "base"},
            };
            for (String[] c : cases) {
                HttpURLConnection h = (HttpURLConnection) new URL("http://127.0.0.1:" + port + c[1]).openConnection();
                h.setRequestMethod(c[0]);
                if (c[2] != null) {
                    h.setDoOutput(true);
                    h.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
                    h.getOutputStream().write(c[2].getBytes("UTF-8"));
                }
                int code = h.getResponseCode();
                java.io.InputStream in = code >= 400 ? h.getErrorStream() : h.getInputStream();
                assertEquals(c[1], Integer.parseInt(c[3]), code);
                assertTrue(c[1] + " " + h.getContentType(), h.getContentType().startsWith(c[4]));
                assertEquals(c[1], c[5], new String(readAll(in), "UTF-8"));
            }
        } finally {
            backend.stop();
        }
    }

    /// Jackson binds a JsonNode body, field or return value as a tree. Here the
    /// application's own tree type, with no constructor without arguments, gets
    /// the same through a class-level @JsonAdapter -- how a port replaces
    /// JsonNode -- as a body, a DTO field, a list element, absent, and returned.
    @Test
    public void aTreeTypeBindsThroughItsClassAdapterEverywhere() throws Exception {
        Map<String, String> s = new LinkedHashMap<String, String>();
        s.put("com.example.Node", PKG
                + "@com.codename1.annotations.JsonAdapter(NodeAdapter.class)\n"
                + "public final class Node {\n"
                + "    final Object tree;\n"
                + "    public Node(Object tree) { this.tree = tree; }\n"
                + "    public String kind() { return tree == null ? \"null\" : tree instanceof java.util.Map ? \"object\"\n"
                + "        : tree instanceof java.util.List ? \"array\" : tree.getClass().getSimpleName(); }\n"
                + "}\n");
        s.put("com.example.NodeAdapter", PKG
                + "public final class NodeAdapter implements com.codename1.annotations.JsonTypeAdapter<Node> {\n"
                + "    public Object toJson(Node n) { return n == null ? null : n.tree; }\n"
                + "    public Node fromJson(Object json) { return new Node(json); }\n"
                + "}\n");
        s.put("com.example.Send", PKG + "public class Send {\n"
                + "    public String title; public Node message; public List<Node> extra; public Node absent;\n"
                + "}\n");
        s.put("com.example.Api", PKG + "@RestController public class Api {\n"
                + "    @PostMapping(\"/body\") public String body(@RequestBody Node n) {\n"
                + "        return n.kind() + \":\" + ((java.util.Map) n.tree).get(\"a\");\n"
                + "    }\n"
                + "    @PostMapping(\"/send\") public String send(@RequestBody Send b) {\n"
                + "        return b.title + \":\" + b.message.kind() + \":\" + b.extra.size() + \":\"\n"
                + "            + b.extra.get(1).kind() + \":\" + (b.absent == null ? \"none\" : b.absent.kind());\n"
                + "    }\n"
                + "    @PostMapping(\"/echo\") public Node echo(@RequestBody Node n) { return n; }\n"
                + "}\n");
        File classes = compile(s);
        assertNoErrors(process(classes));
        int port = freePort();
        Backend backend = start(classes, port, new Properties());
        try {
            String[][] cases = {
                {"/body", "{\"a\":[1,2]}", "object:[1, 2]"},
                {"/send", "{\"title\":\"t\",\"message\":{\"x\":1},\"extra\":[{},[3]]}", "t:object:2:array:none"},
                {"/echo", "{\"k\":[true,null,\"s\"]}", "{\"k\":[true,null,\"s\"]}"},
            };
            for (String[] c : cases) {
                HttpURLConnection h = (HttpURLConnection) new URL("http://127.0.0.1:" + port + c[0]).openConnection();
                h.setRequestMethod("POST");
                h.setDoOutput(true);
                h.setRequestProperty("Content-Type", "application/json");
                h.getOutputStream().write(c[1].getBytes("UTF-8"));
                int code = h.getResponseCode();
                java.io.InputStream in = code >= 400 ? h.getErrorStream() : h.getInputStream();
                String got = new String(readAll(in), "UTF-8");
                assertEquals(c[0] + " " + got, 200, code);
                // List.toString spaces its elements; the JSON echo has none.
                assertEquals(c[0], c[2].replace(" ", ""), got.replace(" ", ""));
            }
        } finally {
            backend.stop();
        }
    }

    /// Spring's HandlerMapping names a request's handler before it runs; so does
    /// Backend.matchRoute, with the template getMatchedRoute names afterwards.
    @Test
    public void matchRouteNamesTheRouteWithoutRunningIt() throws Exception {
        Map<String, String> s = new LinkedHashMap<String, String>();
        s.put("com.example.Api", PKG + "@RestController public class Api {\n"
                + "    public static int ran;\n"
                + "    @GetMapping(\"/pets/{id}\") public String pet(@PathVariable(\"id\") String id) { ran++; return id; }\n"
                + "    @PostMapping(\"/pets\") public String add() { ran++; return \"added\"; }\n"
                + "    @GetMapping(\"/files/**\") public String files() { ran++; return \"file\"; }\n"
                + "    @GetMapping(\"/ran\") public String ran() { return String.valueOf(ran); }\n"
                + "}\n");
        File classes = compile(s);
        assertNoErrors(process(classes));
        int port = freePort();
        Backend backend = start(classes, port, new Properties());
        try {
            Map<String, String> none = new java.util.HashMap<String, String>();
            String[][] cases = {
                {"GET", "/pets/7", "/pets/{id}"},
                {"HEAD", "/pets/7", "/pets/{id}"},
                {"POST", "/pets", "/pets"},
                {"DELETE", "/pets/7", null},
                {"GET", "/nothing", null},
                {"GET", "/pets/%zz", null},
                {"GET", "/files/a/b.txt", "/files/**"},
                {"GET", "/files", "/files/**"},
                {"GET", "/filesx", null},
            };
            for (String[] c : cases) {
                assertEquals(c[0] + " " + c[1], c[2], backend.matchRoute(
                        com.codename1.backend.HttpServer.Request.of(c[0], c[1], none, null)));
            }
            // Matching ran no handler.
            assertEquals("0", http("GET", port, "/ran"));
            assertEquals("file", http("GET", port, "/files/a/b.txt"));
        } finally {
            backend.stop();
        }
    }

    private static byte[] readAll(java.io.InputStream in) throws java.io.IOException {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        for (int n; (n = in.read(buf)) > 0; ) {
            out.write(buf, 0, n);
        }
        in.close();
        return out.toByteArray();
    }

    /// The top-level members of a flat JSON object, sorted (values hold no commas).
    private static java.util.List<String> members(String json) {
        java.util.List<String> out = new java.util.ArrayList<String>(
                Arrays.asList(json.substring(1, json.length() - 1).split(",")));
        java.util.Collections.sort(out);
        return out;
    }

    @Test
    public void aServerWithOnlyManagementStillGetsAnEntryPoint() throws Exception {
        Map<String, String> s = new LinkedHashMap<String, String>();
        s.put("com.example.Ops", PKG + "@Configuration public class Ops { }\n");
        File classes = compile(s);
        writeProperties(classes, "application.properties", "cn1.management.enabled=true\n");
        assertNoErrors(process(classes));
        assertTrue("cn1.management.enabled alone produced nothing runnable",
                new File(classes, "com/example/BackendApplication.class").isFile());
    }

    @Test
    public void aManagedOperationReturnsItsDtoAsJson() throws Exception {
        Map<String, String> s = new LinkedHashMap<String, String>();
        s.put("com.example.Tag", PKG + "public class Tag { public String name; }\n");
        s.put("com.example.Reports", PKG
                + "@Component @ManagedResource(objectName = \"reports\")\n"
                + "public class Reports {\n"
                + "    @ManagedOperation public Tag latest() {\n"
                + "        Tag t = new Tag(); t.name = \"q3\"; return t;\n"
                + "    }\n"
                + "}\n");
        File classes = compile(s);
        assertNoErrors(process(classes));
        URLClassLoader loader = new URLClassLoader(new URL[] {classes.toURI().toURL()},
                getClass().getClassLoader());
        BackendApplication app = (BackendApplication) loader
                .loadClass("com.example.BackendWiring").newInstance();
        int port = freePort();
        Properties settings = new Properties();
        settings.setProperty(Config.SERVER_PORT, String.valueOf(port));
        settings.setProperty("cn1.management.token", "t0k");
        Backend backend = withApplication(withManagement(Backend.builder(Config.of(settings, "dev")).quiet()), app).start();
        try {
            HttpURLConnection c = (HttpURLConnection) new URL("http://127.0.0.1:" + port
                    + "/manage/managed/reports/latest").openConnection();
            c.setRequestMethod("POST");
            c.setDoOutput(true);
            c.setRequestProperty("Authorization", "Bearer t0k");
            c.setRequestProperty("Content-Type", "application/json");
            c.getOutputStream().write("{}".getBytes("UTF-8"));
            c.getOutputStream().close();
            String body = read(c);
            // An object, not the quoted toString() of one.
            assertTrue(body, body.contains("\"result\":{\"name\":\"q3\"}"));
        } finally {
            backend.stop();
        }

        s.put("com.example.Reports", PKG
                + "@Component @ManagedResource(objectName = \"reports\")\n"
                + "public class Reports {\n"
                + "    @ManagedOperation public StringBuilder latest() { return null; }\n"
                + "}\n");
        String errors = String.valueOf(process(compile(s)).getErrors());
        assertTrue(errors, errors.contains("@ManagedOperation com.example.Reports.latest "
                + "returns java.lang.StringBuilder, which cannot be written as JSON"));
    }

    @Test
    public void aManagedAttributeThatIsNotAGaugeFailsTheBuild() throws Exception {
        Map<String, String> s = new LinkedHashMap<String, String>();
        s.put("com.example.Cache", PKG + "@Component @ManagedResource(objectName = \"cache\")\n"
                + "public class Cache {\n"
                + "    @ManagedAttribute public String getName() { return \"c\"; }\n"
                + "    @ManagedAttribute public int getSize() { return 1; }\n"
                + "}\n");
        String errors = String.valueOf(process(compile(s)).getErrors());
        assertTrue(errors, errors.contains("@ManagedAttribute com.example.Cache.getName returns "
                + "java.lang.String; an attribute is a gauge"));
        assertFalse("a numeric attribute was refused: " + errors, errors.contains("getSize"));
    }

    @Test
    public void aServerThatOnlyServesFilesStillGetsAnEntryPoint() throws Exception {
        Map<String, String> s = new LinkedHashMap<String, String>();
        s.put("com.example.Site", PKG + "@Configuration public class Site { }\n");
        File classes = compile(s);
        writeProperties(classes, "application.properties", "cn1.static.root=www\n");
        assertNoErrors(process(classes));
        assertTrue("cn1.static.root alone produced nothing runnable",
                new File(classes, "com/example/BackendApplication.class").isFile());
    }

    @Test
    public void aServerThatOnlyProxiesNeedsNoBean() throws Exception {
        Map<String, String> s = new LinkedHashMap<String, String>();
        s.put("com.example.Plain", "package com.example;\npublic class Plain { }\n");
        File classes = compile(s);
        writeProperties(classes, "application.properties", "cn1.corsProxy.enabled=true\n");
        assertNoErrors(process(classes));
        assertTrue("cn1.corsProxy.enabled alone produced nothing runnable",
                new File(classes, "BackendApplication.class").isFile());
    }

    @Test
    public void aClassNoCodecCanBeWrittenForIsABuildError() throws Exception {
        Map<String, String> s = new LinkedHashMap<String, String>();
        s.put("com.example.Page", PKG + "public class Page<T> { public List<T> items; }\n");
        s.put("com.example.Fixed", PKG + "public class Fixed {\n"
                + "    public final String id;\n"
                + "    public Fixed(String id) { this.id = id; }\n"
                + "}\n");
        // One controller each: a class stops at its first refused route.
        s.put("com.example.PageApi", PKG
                + "@RestController public class PageApi {\n"
                + "    @GetMapping(\"/p\") public Page<String> page() { return null; }\n"
                + "}\n");
        s.put("com.example.FixedApi", PKG
                + "@RestController public class FixedApi {\n"
                + "    @PostMapping(\"/f\") public String f(@RequestBody Fixed f) { return f.id; }\n"
                + "}\n");
        s.put("com.example.ArrayApi", PKG
                + "@RestController public class ArrayApi {\n"
                + "    @GetMapping(\"/a\") public int[][] a() { return null; }\n"
                + "}\n");
        s.put("com.example.Unordered", PKG + "public class Unordered { public String n; }\n");
        s.put("com.example.SetApi", PKG
                + "@RestController public class SetApi {\n"
                + "    @PostMapping(\"/s\") public String s(@RequestBody TreeSet<Unordered> s) {\n"
                + "        return \"x\";\n"
                + "    }\n"
                + "    @PostMapping(\"/t\") public String t(@RequestBody TreeSet<String> s) {\n"
                + "        return \"x\";\n"
                + "    }\n"
                + "}\n");
        String errors = String.valueOf(process(compile(s)).getErrors());
        // A parameterized DTO gets a codec of its own per type argument.
        assertFalse("Page<String> is a typed generic DTO: " + errors,
                errors.contains("com.example.PageApi"));
        assertTrue(errors, errors.contains("has no constructor without arguments"));
        assertTrue(errors, errors.contains("which has more than one dimension"));
        assertTrue(errors, errors.contains("a TreeSet of com.example.Unordered, which is not "
                + "Comparable"));
        assertFalse("a TreeSet of String is ordered by String: " + errors,
                errors.contains("TreeSet of java.lang.String"));
    }

    @Test
    public void aPackagedServerLinksManagementAndMcpOnlyWhenAsked() throws Exception {
        Map<String, String> plain = new LinkedHashMap<String, String>();
        plain.put("com.example.Api", PKG
                + "@RestController public class Api {\n"
                + "    @GetMapping(\"/x\") public String x() { return \"x\"; }\n"
                + "}\n");
        RestControllerAnnotationProcessor proc = new RestControllerAnnotationProcessor();
        proc.setDevTools(false);
        File classes = compile(plain);
        assertNoErrors(process(classes, proc));
        String bootstrap = proc.generateBootstrap("com.example");
        assertFalse("nothing asked for management, yet the entry point names it:\n" + bootstrap,
                bootstrap.contains("cn1Access.management(cn1Builder)"));
        assertFalse("nothing asked for MCP, yet the entry point names it:\n" + bootstrap,
                bootstrap.contains("cn1Access.mcp("));
        assertFalse(bootstrap, bootstrap.contains("cn1Access.compiledSettings("));

        classes = compile(plain);
        writeProperties(classes, "application.properties", "cn1.management.enabled=true\n"
                + "cn1.management.path=/ops\n"
                + "cn1.mcp.allowedOrigins=https://a.example,https://b.example\n");
        proc = new RestControllerAnnotationProcessor();
        proc.setDevTools(false);
        assertNoErrors(process(classes, proc));
        bootstrap = proc.generateBootstrap("com.example");
        assertTrue(bootstrap, bootstrap.contains("cn1Access.management(cn1Builder)"));
        assertTrue(bootstrap, bootstrap.contains("cn1Access.mcp(cn1Builder, null)"));
        assertTrue(bootstrap, bootstrap.contains("\"cn1.management.enabled\", \"true\""));
        assertTrue(bootstrap, bootstrap.contains("\"cn1.management.path\", \"/ops\""));
        assertTrue(bootstrap, bootstrap.contains(
                "\"cn1.mcp.allowedOrigins\", \"https://a.example,https://b.example\""));
        assertFalse("naming the origins links the endpoint; whether it serves stays the "
                + "endpoint's own default:\n" + bootstrap, bootstrap.contains("cn1.mcp.enabled"));

        // The property, in a profile's file, asks as surely as the base file.
        classes = compile(plain);
        java.io.FileWriter w = new java.io.FileWriter(new File(classes, "application.properties"));
        w.write("cn1.profile=prod\n");
        w.close();
        w = new java.io.FileWriter(new File(classes, "application-prod.properties"));
        w.write("cn1.management.enabled=true\n");
        w.close();
        proc = new RestControllerAnnotationProcessor();
        proc.setDevTools(false);
        assertNoErrors(process(classes, proc));
        assertTrue(proc.generateBootstrap("com.example").contains("cn1Access.management(cn1Builder)"));

        // With no base file at all: Config still loads the profile's file.
        classes = compile(plain);
        w = new java.io.FileWriter(new File(classes, "application-dev.properties"));
        w.write("cn1.management.enabled=true\n");
        w.close();
        proc = new RestControllerAnnotationProcessor();
        proc.setDevTools(false);
        assertNoErrors(process(classes, proc));
        assertTrue("a profile file without a base file was not read",
                proc.generateBootstrap("com.example").contains("cn1Access.management(cn1Builder)"));
    }

    @Test
    public void aPackagedServerLinksTheCorsProxyOnlyWhenAsked() throws Exception {
        Map<String, String> plain = new LinkedHashMap<String, String>();
        plain.put("com.example.Api", PKG
                + "@RestController public class Api {\n"
                + "    @GetMapping(\"/x\") public String x() { return \"x\"; }\n"
                + "}\n");
        RestControllerAnnotationProcessor proc = new RestControllerAnnotationProcessor();
        proc.setDevTools(true);
        File classes = compile(plain);
        assertNoErrors(process(classes, proc));
        assertFalse("not asked for, yet the entry point names the CORS proxy",
                proc.generateBootstrap("com.example").contains("cn1Access.corsProxy("));

        classes = compile(plain);
        writeProperties(classes, "application.properties", "cn1.corsProxy.enabled=true\n");
        proc = new RestControllerAnnotationProcessor();
        proc.setDevTools(false);
        assertNoErrors(process(classes, proc));
        assertTrue(proc.generateBootstrap("com.example").contains("cn1Access.corsProxy(cn1Builder)"));
    }

    @Test
    public void applicationPropertiesBecomeCompiledSettings() throws Exception {
        File classes = compile(sample());
        writeProperties(classes, "application.properties", "cn1.server.port=8081\n"
                + "cn1.session.store=db\n"
                + "cn1.datasource.url=${DATABASE_URL}\n"
                + "greeting.prefix=Hi\n");
        writeProperties(classes, "application-dev.properties", "cn1.datasource.url=:memory:\n");
        RestControllerAnnotationProcessor proc = new RestControllerAnnotationProcessor();
        assertNoErrors(process(classes, proc));
        String bootstrap = proc.generateBootstrap("com.example");
        for (String pair : new String[] {"\"cn1.server.port\", \"8081\"",
                "\"cn1.session.store\", \"db\"",
                "\"cn1.datasource.url\", \"${DATABASE_URL}\"",
                "\"greeting.prefix\", \"Hi\""}) {
            assertTrue(pair + " missing from:\n" + bootstrap, bootstrap.contains(pair));
        }
        // A profile file describes another deployment; compiling it in would make
        // the dev settings a production binary's defaults.
        assertFalse("a profile file was compiled in:\n" + bootstrap, bootstrap.contains(":memory:"));
    }

    @Test
    public void propertiesFilesAreReadAsUtf8AndAProfileFileStandsAlone() throws Exception {
        File classes = compile(sample());
        // Only the profile's file: a test on that profile must still get it.
        java.nio.file.Files.write(new File(classes, "application-test.properties").toPath(),
                "greeting=Gr\u00fc\u00dfe\n".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        ProcessorContext ctx = process(classes, new RestControllerAnnotationProcessor());
        assertNull("there is no base file", RestControllerAnnotationProcessor.baseApplicationProperties(ctx));
        java.util.Properties profile = RestControllerAnnotationProcessor.profileApplicationProperties(ctx, "test");
        assertNotNull("the profile file was not found without a base file", profile);
        // Read as UTF-8, as Config reads it at run time, not as ISO-8859-1.
        assertEquals("Gr\u00fc\u00dfe", profile.getProperty("greeting"));
        java.nio.file.Files.write(new File(classes, "application.properties").toPath(),
                "password=p\u00e4ss\n".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        assertEquals("p\u00e4ss", RestControllerAnnotationProcessor.baseApplicationProperties(ctx)
                .getProperty("password"));
    }

    @Test
    public void aMissingBeanIsABuildErrorNamingTheInjectionPoint() throws Exception {
        Map<String, String> s = new LinkedHashMap<String, String>();
        s.put("com.example.Mailer", PKG + "public interface Mailer { }\n");
        s.put("com.example.Api", PKG
                + "@RestController public class Api {\n"
                + "    public Api(Mailer mailer) { }\n"
                + "    @GetMapping(\"/x\") public String x() { return \"x\"; }\n"
                + "}\n");
        ProcessorContext ctx = process(compile(s));
        assertTrue("a constructor needing a bean nobody provides built", ctx.hasErrors());
        assertTrue(String.valueOf(ctx.getErrors()), String.valueOf(ctx.getErrors())
                .contains("constructor parameter 1 of com.example.Api needs a com.example.Mailer"));
    }

    @Test
    public void twoCandidatesWithoutPrimaryAreAmbiguous() throws Exception {
        Map<String, String> s = new LinkedHashMap<String, String>();
        s.put("com.example.Mailer", PKG + "public interface Mailer { }\n");
        s.put("com.example.SmtpMailer", PKG + "@Component public class SmtpMailer implements Mailer { }\n");
        s.put("com.example.LogMailer", PKG + "@Component public class LogMailer implements Mailer { }\n");
        s.put("com.example.Api", PKG
                + "@RestController public class Api {\n"
                + "    public Api(Mailer mailer) { }\n"
                + "    @GetMapping(\"/x\") public String x() { return \"x\"; }\n"
                + "}\n");
        ProcessorContext ctx = process(compile(s));
        assertTrue(String.valueOf(ctx.getErrors()), String.valueOf(ctx.getErrors())
                .contains("Mark one @Primary, or name one with @Qualifier"));
        s.put("com.example.LogMailer", PKG
                + "@Component @Primary public class LogMailer implements Mailer { }\n");
        assertNoErrors(process(compile(s)));
    }

    @Test
    public void aConstructorCycleIsRefused() throws Exception {
        Map<String, String> s = new LinkedHashMap<String, String>();
        s.put("com.example.A", PKG + "@Component public class A { public A(B b) { } }\n");
        s.put("com.example.B", PKG + "@Component public class B { public B(A a) { } }\n");
        ProcessorContext ctx = process(compile(s));
        assertTrue(String.valueOf(ctx.getErrors()), String.valueOf(ctx.getErrors())
                .contains("The constructors form a cycle"));
    }

    @Test
    public void aFieldCycleIsFine() throws Exception {
        Map<String, String> s = new LinkedHashMap<String, String>();
        s.put("com.example.A", PKG + "@Component public class A { @Autowired B b; public B b() { return b; } }\n");
        s.put("com.example.B", PKG + "@Component public class B { @Autowired A a; public A a() { return a; } }\n");
        s.put("com.example.Api", PKG
                + "@RestController public class Api {\n"
                + "    private final A a;\n"
                + "    public Api(A a) { this.a = a; }\n"
                + "    @GetMapping(\"/x\") public String x() {\n"
                + "        return String.valueOf(a.b().a() == a);\n"
                + "    }\n"
                + "}\n");
        File classes = compile(s);
        assertNoErrors(process(classes));
        int port = freePort();
        Backend backend = start(classes, port, new Properties());
        try {
            assertEquals("true", http("GET", port, "/x"));
        } finally {
            backend.stop();
        }
    }

    @Test
    public void anInvalidCronExpressionIsABuildError() throws Exception {
        Map<String, String> s = new LinkedHashMap<String, String>();
        s.put("com.example.Jobs", PKG
                + "@Component public class Jobs {\n"
                + "    @Scheduled(cron = \"0 0 25 * * *\") public void never() { }\n"
                + "}\n");
        ProcessorContext ctx = process(compile(s));
        assertTrue(String.valueOf(ctx.getErrors()), String.valueOf(ctx.getErrors())
                .contains("the hour field of \"0 0 25 * * *\" names 25"));
    }

    @Test
    public void anAsyncMethodMustReturnVoidOrFuture() throws Exception {
        Map<String, String> s = new LinkedHashMap<String, String>();
        s.put("com.example.Jobs", PKG
                + "@Component public class Jobs {\n"
                + "    @Async public String now() { return \"x\"; }\n"
                + "}\n");
        ProcessorContext ctx = process(compile(s));
        assertTrue(String.valueOf(ctx.getErrors()), String.valueOf(ctx.getErrors())
                .contains("can only receive nothing or a java.util.concurrent.Future"));
    }

    @Test
    public void profilesPickTheBeanAtStartUp() throws Exception {
        Map<String, String> s = new LinkedHashMap<String, String>();
        s.put("com.example.Mailer", PKG + "public interface Mailer { String name(); }\n");
        s.put("com.example.DevMailer", PKG + "@Component @Profile(\"dev\") public class DevMailer "
                + "implements Mailer { public String name() { return \"dev\"; } }\n");
        s.put("com.example.ProdMailer", PKG + "@Component @Profile(\"!dev\") public class ProdMailer "
                + "implements Mailer { public String name() { return \"prod\"; } }\n");
        s.put("com.example.Api", PKG
                + "@RestController public class Api {\n"
                + "    private final Mailer mailer;\n"
                + "    public Api(Mailer mailer) { this.mailer = mailer; }\n"
                + "    @GetMapping(\"/x\") public String x() { return mailer.name(); }\n"
                + "}\n");
        File classes = compile(s);
        assertNoErrors(process(classes));
        int port = freePort();
        Backend dev = start(classes, port, new Properties());
        try {
            assertEquals("dev", http("GET", port, "/x"));
        } finally {
            dev.stop();
        }
    }

    @Test
    public void aFactoryBeanIsConditionalOnItsConfigurationClass() throws Exception {
        // A @Profile("prod") configuration's @Bean methods, static or not, exist
        // only on prod -- as in Spring -- rather than being built on every
        // profile, the instance one through a configuration object that is null.
        Map<String, String> s = new LinkedHashMap<String, String>();
        s.put("com.example.Marker", PKG + "public class Marker { }\n");
        s.put("com.example.ProdConfig", PKG + "@Configuration @Profile(\"prod\")\n"
                + "@ConditionalOnProperty(\"prod.enabled\") public class ProdConfig {\n"
                + "    @Bean public StringBuilder prodThing() { return new StringBuilder(\"p\"); }\n"
                + "    @Bean public static Marker prodMarker() { return new Marker(); }\n"
                + "}\n");
        s.put("com.example.Api", PKG
                + "@RestController public class Api {\n"
                + "    @Autowired(required = false) private StringBuilder thing;\n"
                + "    @Autowired(required = false) private Marker marker;\n"
                + "    @GetMapping(\"/x\") public String x() {\n"
                + "        return (thing != null) + \",\" + (marker != null);\n"
                + "    }\n"
                + "}\n");
        File classes = compile(s);
        assertNoErrors(process(classes));
        int port = freePort();
        Backend dev = start(classes, port, new Properties());
        try {
            assertEquals("false,false", http("GET", port, "/x"));
        } finally {
            dev.stop();
        }
    }

    @Test
    public void aRequestScopedFactoryBeanIsDestroyedByItsDestroyMethod() throws Exception {
        Map<String, String> s = new LinkedHashMap<String, String>();
        s.put("com.example.Handle", PKG + "public class Handle {\n"
                + "    public static int closed;\n"
                + "    public void close() { closed++; }\n"
                + "    public String use() { return \"used\"; }\n"
                + "}\n");
        s.put("com.example.Handles", PKG + "@Configuration public class Handles {\n"
                + "    @Bean(destroyMethod = \"close\") @Scope(\"request\")\n"
                + "    public Handle handle() { return new Handle(); }\n"
                + "}\n");
        s.put("com.example.Api", PKG
                + "@RestController public class Api {\n"
                + "    @Autowired private Handle handle;\n"
                + "    @GetMapping(\"/x\") public String x() {\n"
                + "        handle.use();\n"
                + "        return String.valueOf(Handle.closed);\n"
                + "    }\n"
                + "}\n");
        File classes = compile(s);
        assertNoErrors(process(classes));
        int port = freePort();
        Backend backend = start(classes, port, new Properties());
        try {
            assertEquals("0", http("GET", port, "/x"));
            assertEquals("the first request's bean was never closed", "1",
                    http("GET", port, "/x"));
        } finally {
            backend.stop();
        }
    }

    @Test
    public void membersInheritedFromABaseClassAreInjected() throws Exception {
        Map<String, String> s = new LinkedHashMap<String, String>();
        s.put("com.example.Clock", PKG + "@Component public class Clock "
                + "{ public String now() { return \"t\"; } }\n");
        s.put("com.example.BaseService", PKG + "public abstract class BaseService {\n"
                + "    @Autowired private Clock clock;\n"
                + "    @Value(\"${label:base}\") protected String label;\n"
                + "    protected int inits;\n"
                + "    @PostConstruct void baseInit() { inits++; }\n"
                + "    protected String stamp() { return clock.now() + label; }\n"
                + "}\n");
        s.put("com.example.Orders", PKG + "@Component public class Orders extends BaseService {\n"
                + "    @PostConstruct void ownInit() { inits += 10; }\n"
                + "    public String describe() { return stamp() + inits; }\n"
                + "}\n");
        s.put("com.example.Api", PKG
                + "@RestController public class Api {\n"
                + "    private final Orders orders;\n"
                + "    public Api(Orders orders) { this.orders = orders; }\n"
                + "    @GetMapping(\"/x\") public String x() { return orders.describe(); }\n"
                + "}\n");
        File classes = compile(s);
        assertNoErrors(process(classes));
        int port = freePort();
        Backend backend = start(classes, port, new Properties());
        try {
            // Base field and value injected, base @PostConstruct run, then the bean's.
            assertEquals("tbase11", http("GET", port, "/x"));
        } finally {
            backend.stop();
        }
    }

    @Test
    public void aMissingBeanDefaultStepsAsideForAnotherImplementation() throws Exception {
        Map<String, String> s = new LinkedHashMap<String, String>();
        s.put("com.example.Mailer", PKG + "public interface Mailer { String name(); }\n");
        s.put("com.example.DefaultMailer", PKG + "@Component @ConditionalOnMissingBean\n"
                + "public class DefaultMailer implements Mailer "
                + "{ public String name() { return \"default\"; } }\n");
        s.put("com.example.SmtpMailer", PKG + "@Component public class SmtpMailer "
                + "implements Mailer { public String name() { return \"smtp\"; } }\n");
        s.put("com.example.Api", PKG
                + "@RestController public class Api {\n"
                + "    private final Mailer mailer;\n"
                + "    public Api(Mailer mailer) { this.mailer = mailer; }\n"
                + "    @GetMapping(\"/x\") public String x() { return mailer.name(); }\n"
                + "}\n");
        File classes = compile(s);
        assertNoErrors(process(classes));
        int port = freePort();
        Backend backend = start(classes, port, new Properties());
        try {
            assertEquals("smtp", http("GET", port, "/x"));
        } finally {
            backend.stop();
        }
    }

    @Test
    public void aSynchronizedAsyncMethodHoldsItsMonitorWhereTheBodyRuns() throws Exception {
        Map<String, String> s = new LinkedHashMap<String, String>();
        s.put("com.example.Worker", PKG + "@Component public class Worker {\n"
                + "    @Async public synchronized void work() { }\n"
                + "}\n");
        s.put("com.example.Api", PKG
                + "@RestController public class Api {\n"
                + "    private final Worker w;\n"
                + "    public Api(Worker w) { this.w = w; }\n"
                + "    @GetMapping(\"/x\") public String x() { w.work(); return \"ok\"; }\n"
                + "}\n");
        File classes = compile(s);
        assertNoErrors(process(classes));
        URLClassLoader loader = new URLClassLoader(new URL[] {classes.toURI().toURL()},
                getClass().getClassLoader());
        Class<?> worker = loader.loadClass("com.example.Worker");
        java.lang.reflect.Method body = worker.getDeclaredMethod(
                BackendWeaver.bodyName("com/example/Worker", "work"));
        assertTrue("the woven body lost its synchronized, so executor threads could run it "
                + "at once", java.lang.reflect.Modifier.isSynchronized(body.getModifiers()));
    }

    @Test
    public void emptyNegatedProfilesAndFutureLifecyclesAreCaught() throws Exception {
        Map<String, String> s = new LinkedHashMap<String, String>();
        s.put("com.example.Everywhere", PKG + "@Component @Profile(\"!\") public class Everywhere {\n"
                + "}\n");
        s.put("com.example.Starter", PKG + "@Component public class Starter {\n"
                + "    @PostConstruct public Future warm() { return AsyncResult.of(\"x\"); }\n"
                + "}\n");
        String errors = String.valueOf(process(compile(s)).getErrors());
        assertTrue(errors, errors.contains("has \"!\", which names no profile"));
        assertTrue(String.valueOf(warnings), String.valueOf(warnings)
                .contains("@PostConstruct method com.example.Starter.warm returns a Future"));
    }

    @Test
    public void anAsyncLifecycleMethodRunsSynchronously() throws Exception {
        Map<String, String> s = new LinkedHashMap<String, String>();
        s.put("com.example.Warm", PKG + "@Component public class Warm {\n"
                + "    public static volatile String state = \"cold\";\n"
                + "    @PostConstruct @Async public void init() throws Exception {\n"
                + "        Thread.sleep(200);\n"
                + "        state = \"warm\";\n"
                + "    }\n"
                + "}\n");
        s.put("com.example.Api", PKG + "@RestController public class Api {\n"
                + "    @Autowired private Warm warm;\n"
                + "    @GetMapping(\"/x\") public String x() { return Warm.state; }\n"
                + "}\n");
        File classes = compile(s);
        assertNoErrors(process(classes));
        assertTrue(String.valueOf(warnings), String.valueOf(warnings)
                .contains("com.example.Warm.init is a lifecycle method"));
        int port = freePort();
        Backend backend = start(classes, port, new Properties());
        try {
            assertEquals("the server was ready before @PostConstruct had run", "warm",
                    http("GET", port, "/x"));
        } finally {
            backend.stop();
        }
    }

    @Test
    public void twoScopedFactoryBeansOfOneClassKeepTheirOwnStandIns() throws Exception {
        Map<String, String> s = new LinkedHashMap<String, String>();
        s.put("com.example.Label", PKG + "public class Label {\n"
                + "    private final String text;\n"
                + "    public Label() { this(\"none\"); }\n"
                + "    public Label(String text) { this.text = text; }\n"
                + "    public String text() { return text; }\n"
                + "}\n");
        s.put("com.example.Labels", PKG + "@Configuration public class Labels {\n"
                + "    @Bean @Scope(\"request\") public Label east() { return new Label(\"east\"); }\n"
                + "    @Bean @Scope(\"request\") public Label west() { return new Label(\"west\"); }\n"
                + "}\n");
        s.put("com.example.Api", PKG + "@RestController public class Api {\n"
                + "    @Autowired @Qualifier(\"east\") private Label east;\n"
                + "    @Autowired @Qualifier(\"west\") private Label west;\n"
                + "    @GetMapping(\"/x\") public String x() { return east.text() + \",\" + west.text(); }\n"
                + "}\n");
        File classes = compile(s);
        assertNoErrors(process(classes));
        int port = freePort();
        Backend backend = start(classes, port, new Properties());
        try {
            assertEquals("east,west", http("GET", port, "/x"));
        } finally {
            backend.stop();
        }
    }

    @Test
    public void aScopedBeanWhoseConstructorCallsAnOverridableMethodStarts() throws Exception {
        Map<String, String> s = new LinkedHashMap<String, String>();
        s.put("com.example.Greeter", PKG + "@Component @Scope(\"request\") public class Greeter {\n"
                + "    private final String greeting;\n"
                + "    public Greeter() { greeting = prefix() + \" there\"; }\n"
                + "    public String prefix() { return \"hi\"; }\n"
                + "    public String hello() { return greeting; }\n"
                + "}\n");
        s.put("com.example.Api", PKG + "@RestController public class Api {\n"
                + "    @Autowired private Greeter greeter;\n"
                + "    @GetMapping(\"/x\") public String x() { return greeter.hello(); }\n"
                + "}\n");
        File classes = compile(s);
        assertNoErrors(process(classes));
        int port = freePort();
        Backend backend = start(classes, port, new Properties());
        try {
            assertEquals("hi there", http("GET", port, "/x"));
        } finally {
            backend.stop();
        }
    }

    @Test
    public void supportNamesStayDistinct() throws Exception {
        // Aa and BB share a Java hash; Outer_Inner and Outer$Inner folded alike.
        assertEquals("Aa".hashCode(), "BB".hashCode());
        assertNotEquals(BackendWeaver.bodyName("p/Aa", "work"),
                BackendWeaver.bodyName("p/BB", "work"));
        assertNotEquals(BackendBeans.baseName("p/Outer_Inner"),
                BackendBeans.baseName("p/Outer$Inner"));
        assertNotEquals(BackendBeans.baseName("p/A$_B"), BackendBeans.baseName("p/A_$B"));
        Map<String, String> s = new LinkedHashMap<String, String>();
        s.put("com.example.Aa", PKG + "public class Aa {\n"
                + "    @Timed(\"aa.work\") public String work() { return \"base\"; }\n"
                + "}\n");
        s.put("com.example.BB", PKG + "public class BB extends Aa {\n"
                + "    @Timed(\"bb.work\") public String work() { return \"sub+\" + super.work(); }\n"
                + "}\n");
        s.put("com.example.Outer_Inner", PKG + "public class Outer_Inner {\n"
                + "    @Timed(\"flat.work\") public String work() { return \"flat\"; }\n"
                + "}\n");
        s.put("com.example.Outer", PKG + "public class Outer {\n"
                + "    public static class Inner {\n"
                + "        @Timed(\"nested.work\") public String work() { return \"nested\"; }\n"
                + "    }\n"
                + "}\n");
        File classes = compile(s);
        assertNoErrors(process(classes));
        URLClassLoader loader = new URLClassLoader(new URL[] {classes.toURI().toURL()},
                getClass().getClassLoader());
        Object sub = loader.loadClass("com.example.BB").newInstance();
        assertEquals("sub+base", sub.getClass().getMethod("work").invoke(sub));
        Object flat = loader.loadClass("com.example.Outer_Inner").newInstance();
        assertEquals("flat", flat.getClass().getMethod("work").invoke(flat));
        Object nested = loader.loadClass("com.example.Outer$Inner").newInstance();
        assertEquals("nested", nested.getClass().getMethod("work").invoke(nested));
    }

    @Test
    public void aWovenOverrideCallingSuperRunsTheBaseBody() throws Exception {
        Map<String, String> s = new LinkedHashMap<String, String>();
        s.put("com.example.Base", PKG + "public class Base {\n"
                + "    @Timed(\"base.work\") public String work() { return \"base\"; }\n"
                + "}\n");
        s.put("com.example.Sub", PKG + "public class Sub extends Base {\n"
                + "    @Timed(\"sub.work\") public String work() { return \"sub+\" + super.work(); }\n"
                + "}\n");
        File classes = compile(s);
        assertNoErrors(process(classes));
        URLClassLoader loader = new URLClassLoader(new URL[] {classes.toURI().toURL()},
                getClass().getClassLoader());
        Object sub = loader.loadClass("com.example.Sub").newInstance();
        try {
            assertEquals("sub+base", sub.getClass().getMethod("work").invoke(sub));
        } catch (java.lang.reflect.InvocationTargetException err) {
            throw new AssertionError("the base body was overridden by the subclass's: "
                    + err.getCause(), err.getCause());
        }
    }

    @Test
    public void anAspectOnAMethodNamingAPrivateNestedClassRuns() throws Exception {
        // The helper is a top-level class, where javac refuses the name of a
        // private member class -- in the return type, a parameter, an array, and
        // the local the helper keeps the result in. Generic arguments and thrown
        // types are here too, to show neither reaches the helper's source.
        Map<String, String> s = new LinkedHashMap<String, String>();
        s.put("com.example.Mini", PKG + "public class Mini {\n"
                + "    static class Shown { String v; }\n"
                + "    private static class Hidden extends Shown { }\n"
                + "    private static final class Answer extends Hidden {\n"
                + "        Answer(String v) { this.v = v; }\n"
                + "    }\n"
                + "    private interface Label { String label(); }\n"
                + "    private static class Boom extends Exception { }\n"
                + "    @Timed(\"mini.work\") @Counted(\"mini.calls\")\n"
                + "    private Answer work(Answer in, List<Answer> all, Answer[][] many, int n,\n"
                + "            long wide, Label label) throws Boom {\n"
                + "        if (n < 0) { throw new Boom(); }\n"
                + "        return new Answer(in.v + all.get(0).v + many[0][0].v + n + wide\n"
                + "                + label.label());\n"
                + "    }\n"
                + "    @Timed(\"mini.twice\") private static Answer[] twice(Answer a) {\n"
                + "        return new Answer[] {a, a};\n"
                + "    }\n"
                + "    @Counted(\"mini.label\") Label label(final String text) {\n"
                + "        return new Label() { public String label() { return text; } };\n"
                + "    }\n"
                + "    public String run() throws Exception {\n"
                + "        List<Answer> all = new ArrayList<Answer>();\n"
                + "        all.add(new Answer(\"b\"));\n"
                + "        Answer[][] many = {{new Answer(\"c\")}};\n"
                + "        Answer a = work(new Answer(\"a\"), all, many, 4, 5L, label(\"!\"));\n"
                + "        String thrown = \"none\";\n"
                + "        try { work(a, all, many, -1, 0L, null); } catch (Boom e) { thrown = \"boom\"; }\n"
                + "        return a.v + twice(a).length + thrown;\n"
                + "    }\n"
                + "}\n");
        File classes = compile(s);
        ProcessorContext ctx = process(classes);
        assertNoErrors(ctx);
        URLClassLoader loader = new URLClassLoader(new URL[] {classes.toURI().toURL()},
                getClass().getClassLoader());
        Class<?> mini = loader.loadClass("com.example.Mini");
        assertEquals("abc45!2boom", mini.getMethod("run").invoke(mini.newInstance()));
        // The helper is written against the nearest superclass it can name --
        // Shown, past the private Hidden -- and Object for the private interface.
        Class<?> helper = loader.loadClass("com.example.MiniCn1Aspects");
        Class<?> shown = loader.loadClass("com.example.Mini$Shown");
        java.lang.reflect.Method work = null;
        for (java.lang.reflect.Method m : helper.getDeclaredMethods()) {
            if ("work".equals(m.getName())) {
                work = m;
            }
        }
        assertNotNull(work);
        assertEquals(shown, work.getReturnType());
        assertEquals(Arrays.<Class<?>>asList(mini, shown, List.class,
                java.lang.reflect.Array.newInstance(shown, 0, 0).getClass(), int.class,
                long.class, Object.class), Arrays.asList(work.getParameterTypes()));
        // And the method itself still has the signature its author wrote.
        Class<?> answer = loader.loadClass("com.example.Mini$Answer");
        assertEquals(answer, mini.getDeclaredMethod("twice", answer).getReturnType()
                .getComponentType());
    }

    @Test
    public void aTransactionOnAPrivateMethodReturningAPrivateClassCommitsAndRollsBack()
            throws Exception {
        Map<String, String> s = new LinkedHashMap<String, String>();
        s.put("com.example.Rows", PKG + "@Component public class Rows {\n"
                + "    private static class Answer {\n"
                + "        final String v;\n"
                + "        Answer(String v) { this.v = v; }\n"
                + "    }\n"
                + "    private final DataSource db;\n"
                + "    public Rows(DataSource db) { this.db = db; }\n"
                + "    @PostConstruct public void schema() throws java.io.IOException {\n"
                + "        db.execute(\"CREATE TABLE r (v TEXT)\", null);\n"
                + "    }\n"
                + "    @Transactional private Answer work(Answer in, boolean fail)\n"
                + "            throws java.io.IOException {\n"
                + "        db.execute(\"INSERT INTO r (v) VALUES (?)\", new Object[] {in.v});\n"
                + "        if (fail) { throw new IllegalStateException(\"undo\"); }\n"
                + "        return new Answer(in.v + \"!\");\n"
                + "    }\n"
                + "    @Async private Future later(Answer in) { return AsyncResult.of(in.v + \"?\"); }\n"
                + "    public String run() throws Exception {\n"
                + "        String out = work(new Answer(\"a\"), false).v;\n"
                + "        try { work(new Answer(\"b\"), true); } catch (IllegalStateException e) { }\n"
                + "        Map row = db.queryOne(\"SELECT COUNT(*) AS n FROM r\", null);\n"
                + "        return out + row.get(\"n\") + later(new Answer(\"c\")).get();\n"
                + "    }\n"
                + "}\n");
        s.put("com.example.Api", PKG
                + "@RestController public class Api {\n"
                + "    private final Rows rows;\n"
                + "    public Api(Rows rows) { this.rows = rows; }\n"
                + "    @GetMapping(\"/run\") public String run() throws Exception {\n"
                + "        return rows.run();\n"
                + "    }\n"
                + "}\n");
        File classes = compile(s);
        assertNoErrors(process(classes));
        int port = freePort();
        URLClassLoader loader = new URLClassLoader(new URL[] {classes.toURI().toURL()},
                getClass().getClassLoader());
        Properties settings = new Properties();
        settings.setProperty(Config.SERVER_PORT, String.valueOf(port));
        Backend backend = withApplication(Backend.builder(Config.of(settings, "dev")).quiet()
                .requiresDataSource(), (BackendApplication) loader
                        .loadClass("com.example.BackendWiring").newInstance())
                .start();
        try {
            // One row: the first call committed, the second was undone.
            assertEquals("a!1c?", http("GET", port, "/run"));
        } finally {
            backend.stop();
        }
    }

    /// `@Cacheable`, `@CachePut` and `@CacheEvict` woven into a bean, run against
    /// the in-process store -- or a Redis server when `CN1_TEST_REDIS` names one,
    /// which is how the same test proves the wire client.
    @Test
    public void cachingAnnotationsAnswerFromTheStoreAndEvict() throws Exception {
        Map<String, String> s = new LinkedHashMap<String, String>();
        s.put("com.example.Product", PKG + "public class Product {\n"
                + "    public long id;\n"
                + "    public String name;\n"
                + "    public List<String> tags;\n"
                + "    public long getId() { return id; }\n"
                + "}\n");
        s.put("com.example.Catalog", PKG + "@Component @EnableCaching public class Catalog {\n"
                + "    public final AtomicInteger loads = new AtomicInteger();\n"
                + "    @Cacheable(value = \"products\", key = \"#p0\")\n"
                + "    public Product product(long id) {\n"
                + "        loads.incrementAndGet();\n"
                + "        Product p = new Product();\n"
                + "        p.id = id; p.name = \"p\" + id;\n"
                + "        p.tags = new ArrayList<String>(Arrays.asList(\"a\", \"b\"));\n"
                + "        return p;\n"
                + "    }\n"
                + "    @Cacheable(\"counts\") public int count(String a, int b) {\n"
                + "        loads.incrementAndGet();\n"
                + "        return a.length() + b;\n"
                + "    }\n"
                + "    @CachePut(value = \"products\", key = \"#p0.id\")\n"
                + "    public Product save(Product p) { return p; }\n"
                + "    @CacheEvict(value = \"products\", key = \"#a0\") public void drop(long id) { }\n"
                + "    @CacheEvict(value = \"products\", allEntries = true) public void clear() { }\n"
                + "    @CacheEvict(cacheNames = \"counts\", allEntries = true) public void clearCounts() { }\n"
                + "    @CacheEvict(value = \"maybe\", allEntries = true) public void clearMaybe() { }\n"
                + "    @Cacheable(value = \"maybe\", key = \"'k'\", unless = \"#result == null\")\n"
                + "    public String nothing() { loads.incrementAndGet(); return null; }\n"
                + "    @Cacheable(value = \"maybe\", key = \"#root.methodName + ':' + #p0 + #p1\")\n"
                + "    public Map<String, Integer> pair(String a, String b) {\n"
                + "        loads.incrementAndGet();\n"
                + "        Map<String, Integer> m = new LinkedHashMap<String, Integer>();\n"
                + "        m.put(a, Integer.valueOf(a.length())); m.put(b, Integer.valueOf(b.length()));\n"
                + "        return m;\n"
                + "    }\n"
                + "}\n");
        s.put("com.example.Api", PKG
                + "@RestController public class Api {\n"
                + "    private final Catalog c;\n"
                + "    private final com.codename1.backend.kv.KeyValueStore kv;\n"
                + "    public Api(Catalog c, com.codename1.backend.kv.KeyValueStore kv) {\n"
                + "        this.c = c; this.kv = kv;\n"
                + "    }\n"
                + "    @GetMapping(\"/run\") public String run() throws Exception {\n"
                + "        c.clear(); c.clearCounts(); c.clearMaybe(); c.drop(1);\n"
                + "        StringBuilder sb = new StringBuilder();\n"
                + "        Product a = c.product(1);\n"
                + "        Product b = c.product(1);\n"
                + "        sb.append(a.name).append(b.name).append(b.tags.size()).append(c.loads.get());\n"
                + "        Product x = new Product(); x.id = 1; x.name = \"x\";\n"
                + "        c.save(x);\n"
                + "        sb.append(' ').append(c.product(1).name).append(c.loads.get());\n"
                + "        c.drop(1);\n"
                + "        sb.append(' ').append(c.product(1).name).append(c.loads.get());\n"
                + "        sb.append(' ').append(c.count(\"ab\", 3)).append(c.count(\"ab\", 3))\n"
                + "          .append(c.count(\"ab\", 4)).append(c.loads.get());\n"
                + "        c.clear();\n"
                + "        c.product(1);\n"
                + "        sb.append(' ').append(c.loads.get());\n"
                + "        c.nothing(); c.nothing();\n"
                + "        sb.append(' ').append(c.loads.get());\n"
                + "        sb.append(' ').append(c.pair(\"q\", \"rr\")).append(c.pair(\"q\", \"rr\"))\n"
                + "          .append(c.loads.get());\n"
                + "        sb.append(' ').append(kv.get(\"cn1:cache:products:1\") != null);\n"
                + "        return sb.toString();\n"
                + "    }\n"
                + "}\n");
        File classes = compile(s);
        assertNoErrors(process(classes));
        int port = freePort();
        URLClassLoader loader = new URLClassLoader(new URL[] {classes.toURI().toURL()},
                getClass().getClassLoader());
        Properties settings = new Properties();
        settings.setProperty(Config.SERVER_PORT, String.valueOf(port));
        String redis = System.getenv("CN1_TEST_REDIS");
        settings.setProperty("cn1.kv.url", redis == null || redis.length() == 0
                ? "memory:" : redis);
        Backend backend = withApplication(Backend.builder(Config.of(settings, "dev")).quiet(),
                (BackendApplication) loader.loadClass("com.example.BackendWiring")
                        .newInstance()).start();
        try {
            assertEquals("p1p121 x1 p12 5564 5 7 {q=1, rr=2}{q=1, rr=2}8 true",
                    http("GET", port, "/run"));
        } finally {
            backend.stop();
        }
    }

    /// Listeners under all four annotation names, a retried message, a dead
    /// letter and a send that rolls back, over `memory:` and `db:` -- the
    /// database a SQLite file, or `CN1_TEST_DB_URL` (PostgreSQL, MySQL) when set.
    @Test
    public void messagingRegistersOnlyTheTransportsTheConfigurationNames() throws Exception {
        String[][] cases = {
            // Nothing named: the URL comes from the deployment, so all of them.
            {"", "redis amqp"},
            {"cn1.messaging.url=db:\n", ""},
            {"cn1.messaging.transports=amqp\n", "amqp"},
            {"cn1.messaging.url=redis://cache:6379\n", "redis"},
            {"cn1.messaging.url=amqps://u:p@rabbit/%2F\n", "amqp"},
            {"spring.rabbitmq.host=rabbit\n", "amqp"},
            {"cn1.messaging.url=${BROKER}\n", "redis amqp"},
        };
        // A module of listeners alone is a server: it is the only thing that
        // starts them.
        for (String[] c : cases) {
            Map<String, String> s = new LinkedHashMap<String, String>();
            s.put("com.example.Inbox", PKG + "@Component public class Inbox {\n"
                    + "    @MessageListener(\"q\") public void on(String text) { }\n"
                    + "}\n");
            File classes = compile(s);
            writeProperties(classes, "application.properties", c[0]);
            assertNoErrors(process(classes));
            String wiring = new String(Files.readAllBytes(new File(classes,
                    "com/example/BackendWiring.class").toPath()), "ISO-8859-1");
            assertEquals(c[0], c[1].indexOf("redis") >= 0,
                    wiring.indexOf("messaging/redis/RedisStreamTransport") >= 0);
            assertEquals(c[0], c[1].indexOf("amqp") >= 0,
                    wiring.indexOf("messaging/amqp/AmqpTransport") >= 0);
        }
    }

    /// Mail is wired by the same rule: the transport the configuration names
    /// and no other, for a bean that is given a `MailSender` or a
    /// configuration that names a mail server -- and nothing of it otherwise.
    @Test
    public void mailRegistersOnlyTheTransportsTheConfigurationNames() throws Exception {
        String sender = PKG + "@Component public class Welcome {\n"
                + "    private final com.codename1.backend.mail.MailSender mail;\n"
                + "    public Welcome(com.codename1.backend.mail.MailSender mail) { this.mail = mail; }\n"
                + "}\n";
        // {injects a MailSender, properties, transports registered, wired at all}
        String[][] cases = {
            {"y", "", "smtp ses", "y"},
            {"y", "cn1.mail.url=memory:\n", "", "y"},
            {"y", "cn1.mail.url=smtp://mail.example.com:587\n", "smtp", "y"},
            {"y", "cn1.mail.url=smtps://mail.example.com\n", "smtp", "y"},
            {"y", "cn1.mail.url=ses://eu-west-1\n", "ses", "y"},
            {"y", "spring.mail.host=mail.example.com\n", "smtp", "y"},
            {"y", "cn1.mail.url=${MAIL_URL}\n", "smtp ses", "y"},
            {"y", "cn1.mail.transports=ses\n", "ses", "y"},
            // A development URL in the properties, the deployment's own set outside.
            {"n", "cn1.mail.url=log:\ncn1.mail.transports=smtp\n", "smtp", "y"},
            {"n", "cn1.mail.url=log:\ncn1.mail.transports=smtps\n", "smtp", "y"},
            // No bean takes one, and a server is named: MailSender.current()
            // and the security flows still have to find it.
            {"n", "cn1.mail.url=smtp://mail.example.com\n", "smtp", "y"},
            {"n", "", "", "n"},
        };
        for (String[] c : cases) {
            Map<String, String> s = new LinkedHashMap<String, String>();
            s.put("com.example.Inbox", PKG + "@Component public class Inbox {\n"
                    + "    @MessageListener(\"q\") public void on(String text) { }\n"
                    + "}\n");
            if ("y".equals(c[0])) {
                s.put("com.example.Welcome", sender);
            }
            File classes = compile(s);
            writeProperties(classes, "application.properties", c[1]);
            assertNoErrors(process(classes));
            String wiring = new String(Files.readAllBytes(new File(classes,
                    "com/example/BackendWiring.class").toPath()), "ISO-8859-1");
            String what = c[0] + " " + c[1];
            assertEquals(what, c[2].indexOf("smtp") >= 0,
                    wiring.indexOf("mail/smtp/SmtpTransport") >= 0);
            assertEquals(what, c[2].indexOf("ses") >= 0,
                    wiring.indexOf("mail/ses/SesTransport") >= 0);
            assertEquals(what, "y".equals(c[3]), wiring.indexOf("backend/mail/Mailers") >= 0);
        }
    }

    /// Object storage follows the same rule: only the provider `cn1.storage.url`
    /// names is registered, so only that one is compiled in.
    @Test
    public void storageRegistersOnlyTheProviderTheConfigurationNames() throws Exception {
        String user = PKG + "@Component public class Avatars {\n"
                + "    private final com.codename1.backend.storage.ObjectStorage storage;\n"
                + "    public Avatars(com.codename1.backend.storage.ObjectStorage storage) {\n"
                + "        this.storage = storage;\n"
                + "    }\n"
                + "}\n";
        // {injects ObjectStorage, properties, providers referenced, registry referenced}
        String[][] cases = {
            // No URL in the properties: it may come from the deployment, so
            // every provider, the way messaging transports are wired.
            {"y", "", "S3 Gcs Azure", "y"},
            {"y", "cn1.storage.url=memory:\n", "", "y"},
            // Only the scheme of a URL decides; a placeholder after it does not.
            {"y", "cn1.storage.url=r2://${CF_ACCOUNT}\n", "S3", "y"},
            {"y", "cn1.storage.url=${STORAGE_URL}\ncn1.storage.providers=gs\n", "Gcs", "y"},
            {"n", "cn1.storage.providers=azblob\n", "Azure", "y"},
            {"y", "cn1.storage.url=s3://us-east-1\n", "S3", "y"},
            {"y", "cn1.storage.url=r2://0123abcd\n", "S3", "y"},
            {"y", "cn1.storage.url=gs://proj\n", "Gcs", "y"},
            {"y", "cn1.storage.url=AZBLOB://acct\n", "Azure", "y"},
            {"y", "cn1.storage.url=${STORAGE}\n", "S3 Gcs Azure", "y"},
            {"n", "cn1.storage.url=gs://proj\n", "Gcs", "y"},
            {"n", "", "", "n"},
        };
        for (String[] c : cases) {
            Map<String, String> s = new LinkedHashMap<String, String>();
            s.put("com.example.Inbox", PKG + "@Component public class Inbox {\n"
                    + "    @MessageListener(\"q\") public void on(String text) { }\n"
                    + "}\n");
            if ("y".equals(c[0])) {
                s.put("com.example.Avatars", user);
            }
            File classes = compile(s);
            writeProperties(classes, "application.properties", c[1]);
            assertNoErrors(process(classes));
            String wiring = new String(Files.readAllBytes(new File(classes,
                    "com/example/BackendWiring.class").toPath()), "ISO-8859-1");
            String what = c[0] + " " + c[1];
            assertEquals(what, c[2].indexOf("S3") >= 0, wiring.indexOf("aws/S3$Factory") >= 0);
            assertEquals(what, c[2].indexOf("Gcs") >= 0,
                    wiring.indexOf("gcs/GcsStorage$Factory") >= 0);
            assertEquals(what, c[2].indexOf("Azure") >= 0,
                    wiring.indexOf("azure/AzureBlobStorage$Factory") >= 0);
            assertEquals(what, "y".equals(c[3]),
                    wiring.indexOf("storage/ObjectStorages") >= 0);
        }
    }

    @Test
    public void messageListenersReceiveRetryAndDeadLetter() throws Exception {
        Map<String, String> s = new LinkedHashMap<String, String>();
        s.put("com.example.Order", PKG + "public class Order {\n"
                + "    public long id;\n"
                + "    public String name;\n"
                + "}\n");
        s.put("com.example.Inbox", PKG + "@Component public class Inbox {\n"
                + "    public final Map<String, String> got = new ConcurrentHashMap<String, String>();\n"
                + "    public final AtomicInteger flaky = new AtomicInteger();\n"
                + "    @MessageListener(value = \"orders\", concurrency = 2)\n"
                + "    public void order(Order o) { got.put(\"order\", o.id + o.name); }\n"
                + "    @KafkaListener(topics = \"raw\", groupId = \"g\")\n"
                + "    public void raw(String text) { got.put(\"raw\", text); }\n"
                + "    @RabbitListener(queues = \"${q.name}\", concurrency = \"1-3\")\n"
                + "    public void flaky(com.codename1.backend.messaging.Message m) {\n"
                + "        if (flaky.incrementAndGet() < 3) throw new IllegalStateException(\"again\");\n"
                + "        got.put(\"flaky\", String.valueOf(m.getAttempt()));\n"
                + "    }\n"
                + "    @JmsListener(destination = \"poison\")\n"
                + "    public void poison(byte[] b) { throw new IllegalArgumentException(\"boom\"); }\n"
                + "    @MessageListener(\"poison.dlq\")\n"
                + "    public void dead(com.codename1.backend.messaging.Message m) {\n"
                + "        got.put(\"dead\", m.getHeader(\"cn1-origin\") + \":\"\n"
                + "                + m.getHeader(\"cn1-error\").substring(m.getHeader(\"cn1-error\").indexOf(':') + 2));\n"
                + "    }\n"
                + "    @MessageListener(\"tx\")\n"
                + "    public void tx(String text) { String was = got.get(\"tx\"); got.put(\"tx\", was == null ? text : was + text); }\n"
                + "}\n");
        s.put("com.example.Sender", PKG + "@Component public class Sender {\n"
                + "    private final com.codename1.backend.messaging.MessageTemplate t;\n"
                + "    public Sender(com.codename1.backend.messaging.MessageTemplate t) { this.t = t; }\n"
                + "    @Transactional public void ok() throws Exception { t.send(\"tx\", \"c1\"); }\n"
                + "    @Transactional public void bad() throws Exception {\n"
                + "        t.send(\"tx\", \"r1\");\n"
                + "        throw new IllegalStateException(\"no\");\n"
                + "    }\n"
                + "}\n");
        s.put("com.example.Api", PKG
                + "@RestController public class Api {\n"
                + "    private final Inbox in; private final Sender sender;\n"
                + "    private final com.codename1.backend.messaging.MessageTemplate t;\n"
                + "    public Api(Inbox in, Sender sender, com.codename1.backend.messaging.MessageTemplate t) {\n"
                + "        this.in = in; this.sender = sender; this.t = t;\n"
                + "    }\n"
                + "    private Order order() { Order o = new Order(); o.id = 7; o.name = \"x\"; return o; }\n"
                + "    @GetMapping(\"/run\") public String run() throws Exception {\n"
                + "        t.send(\"orders\", order());\n"
                + "        t.send(\"raw\", \"hello\");\n"
                + "        t.send(\"flaky\", \"f\");\n"
                + "        t.send(\"poison\", new byte[] {1});\n"
                + "        sender.ok();\n"
                + "        try { sender.bad(); } catch (IllegalStateException expected) { }\n"
                + "        long end = System.currentTimeMillis() + 20000;\n"
                + "        while (in.got.size() < 5 && System.currentTimeMillis() < end) Thread.sleep(20);\n"
                + "        Thread.sleep(300);\n"
                + "        return in.got.get(\"order\") + \" \" + in.got.get(\"raw\") + \" \"\n"
                + "            + in.got.get(\"flaky\") + \" \" + in.got.get(\"dead\") + \" \" + in.got.get(\"tx\")\n"
                + "            + \" \" + t.getClass().getSimpleName();\n"
                + "    }\n"
                + "}\n");
        File classes = compile(s);
        // A placeholder URL: the build cannot tell which broker, so it registers
        // every transport, and each run below picks one.
        writeProperties(classes, "application.properties",
                "cn1.messaging.url=${CN1_MESSAGING_URL:memory:}\n");
        assertNoErrors(process(classes));
        List<String[]> runs = new ArrayList<String[]>();
        File dir = Files.createTempDirectory("cn1-msg").toFile();
        String redis = System.getenv("CN1_TEST_REDIS");
        if (redis != null && redis.length() > 0) {
            runs.add(new String[] {redis, new File(dir, "c.db").getAbsolutePath()});
        }
        String amqp = System.getenv("CN1_TEST_AMQP");
        if (amqp != null && amqp.length() > 0) {
            runs.add(new String[] {amqp, new File(dir, "d.db").getAbsolutePath()});
        }
        String kafka = System.getenv("CN1_TEST_KAFKA");
        if (kafka != null && kafka.length() > 0) {
            runs.add(new String[] {kafka, new File(dir, "e.db").getAbsolutePath()});
        }
        String sqs = System.getenv("CN1_TEST_SQS");
        if (sqs != null && sqs.length() > 0) {
            runs.add(new String[] {sqs, new File(dir, "f.db").getAbsolutePath()});
        }
        String pubsub = System.getenv("CN1_TEST_PUBSUB");
        if (pubsub != null && pubsub.length() > 0) {
            runs.add(new String[] {pubsub, new File(dir, "g.db").getAbsolutePath()});
        }
        runs.add(new String[] {"memory:", new File(dir, "a.db").getAbsolutePath()});
        runs.add(new String[] {"db:", new File(dir, "b.db").getAbsolutePath()});
        String external = System.getenv("CN1_TEST_DB_URL");
        if (external != null && external.length() > 0) {
            runs.add(new String[] {"db:", external});
        }
        // The ORM's entity registries are process wide, and a server creates every
        // registered table: entities an earlier test in this JVM registered
        // (SQLite collations among them) would be created here too.
        clearRegistry(com.codename1.impl.orm.Models.class);
        clearRegistry(com.codename1.backend.orm.EntityManager.class);
        for (String[] run : runs) {
            int port = freePort();
            URLClassLoader loader = new URLClassLoader(new URL[] {classes.toURI().toURL()},
                    getClass().getClassLoader());
            Properties settings = new Properties();
            settings.setProperty(Config.SERVER_PORT, String.valueOf(port));
            settings.setProperty("cn1.messaging.url", run[0]);
            settings.setProperty(Config.DATASOURCE_URL, run[1]);
            settings.setProperty("q.name", "flaky");
            // The generated entry point installs the codecs; this test starts the
            // wiring directly, so it does what that line does.
            com.codename1.impl.backend.JsonCodec.install((com.codename1.impl.backend.JsonCodec.Registry)
                    loader.loadClass("cn1app.JsonCodecs").newInstance());
            settings.setProperty("cn1.messaging.retry.backoff", "50");
            settings.setProperty("cn1.messaging.db.poll", "50");
            Backend backend = withApplication(Backend.builder(Config.of(settings, "dev")).quiet(),
                    (BackendApplication) loader.loadClass("com.example.BackendWiring")
                            .newInstance()).start();
            try {
                if (run[1].indexOf("://") > 0) {
                    backend.getDataSource().execute("DELETE FROM cn1_messages", new Object[0]);
                }
                assertEquals(run[0] + " " + run[1], "7x hello 3 poison:boom c1 MessageTemplate",
                        http("GET", port, "/run"));
            } finally {
                backend.stop();
                com.codename1.impl.backend.JsonCodec.install(null);
            }
        }
    }

    /// Replicas over one Redis, with no database anywhere: a job whose lock
    /// another replica holds does not run, and a session one server stored is read
    /// by the next.
    /// Needs `CN1_TEST_REDIS`; the in-process store is per server and shares
    /// nothing, so without one only the build half runs.
    @Test
    public void replicasShareLocksAndSessionsThroughTheStore() throws Exception {
        Map<String, String> s = new LinkedHashMap<String, String>();
        s.put("com.example.Jobs", PKG + "@Component public class Jobs {\n"
                + "    public static final AtomicInteger inside = new AtomicInteger();\n"
                + "    public static final AtomicInteger most = new AtomicInteger();\n"
                + "    public static final AtomicInteger runs = new AtomicInteger();\n"
                + "    @Scheduled(fixedRate = 10, lock = \"tick\", lockAtMostFor = 5000)\n"
                + "    public void tick() throws Exception {\n"
                + "        int now = inside.incrementAndGet();\n"
                + "        int seen;\n"
                + "        while ((seen = most.get()) < now && !most.compareAndSet(seen, now)) { }\n"
                + "        Thread.sleep(30);\n"
                + "        inside.decrementAndGet();\n"
                + "        runs.incrementAndGet();\n"
                + "    }\n"
                + "}\n");
        s.put("com.example.Api", PKG
                + "@RestController public class Api {\n"
                + "    @GetMapping(\"/put\") public String put(HttpServer.Request r) {\n"
                + "        r.getSession(true).setAttribute(\"who\", \"alice\");\n"
                + "        return \"ok\";\n"
                + "    }\n"
                + "    @GetMapping(\"/get\") public String get(HttpServer.Request r) {\n"
                + "        HttpSession session = r.getSession(false);\n"
                + "        return session == null ? \"none\" : String.valueOf(session.getAttribute(\"who\"));\n"
                + "    }\n"
                + "}\n");
        File classes = compile(s);
        String redis = System.getenv("CN1_TEST_REDIS");
        String url = redis == null || redis.length() == 0 ? "redis://127.0.0.1:1/0" : redis;
        // The build accepts the lock without a database because the module names
        // a shared store.
        writeProperties(classes, "application.properties", "cn1.kv.url=" + url + "\n");
        assertNoErrors(process(classes));
        org.junit.Assume.assumeTrue("CN1_TEST_REDIS names no Redis server", redis != null
                && redis.length() > 0);
        URLClassLoader loader = new URLClassLoader(new URL[] {classes.toURI().toURL()},
                getClass().getClassLoader());
        Class<?> jobs = loader.loadClass("com.example.Jobs");
        java.util.concurrent.atomic.AtomicInteger runs =
                (java.util.concurrent.atomic.AtomicInteger) jobs.getField("runs").get(null);
        // Another replica holds the lock for the next 1.5 seconds.
        com.codename1.backend.kv.KeyValueStore kv =
                com.codename1.backend.kv.KeyValueStores.open(url, 5000, 1);
        String cookie;
        try {
            kv.set("cn1:lock:tick", "another-replica".getBytes("UTF-8"), 1500);
            Backend a = startShared(loader, url);
            try {
                Thread.sleep(700);
                assertEquals("the job ran while another replica held its lock", 0, runs.get());
                HttpURLConnection first = (HttpURLConnection) new URL("http://127.0.0.1:"
                        + lastPort + "/put").openConnection();
                assertEquals("ok", read(first));
                cookie = first.getHeaderField("Set-Cookie");
                assertNotNull("no session cookie", cookie);
                Thread.sleep(1800);
                assertTrue("the job never ran once the lock was free", runs.get() > 0);
            } finally {
                a.stop();
            }
            assertNull("the lock outlived the server that held it", kv.get("cn1:lock:tick"));
        } finally {
            kv.close();
        }
        // A different server -- the one process runs one at a time -- reads the
        // session the first one stored.
        Backend b = startShared(loader, url);
        try {
            HttpURLConnection second = (HttpURLConnection) new URL("http://127.0.0.1:"
                    + lastPort + "/get").openConnection();
            second.setRequestProperty("Cookie", cookie.substring(0, cookie.indexOf(';')));
            assertEquals("alice", read(second));
        } finally {
            b.stop();
        }
        int most = ((java.util.concurrent.atomic.AtomicInteger) jobs.getField("most")
                .get(null)).get();
        assertEquals("the locked job overlapped itself", 1, most);
    }

    private int lastPort;

    private Backend startShared(URLClassLoader loader, String url) throws Exception {
        lastPort = freePort();
        Properties settings = new Properties();
        settings.setProperty(Config.SERVER_PORT, String.valueOf(lastPort));
        settings.setProperty("cn1.kv.url", url);
        settings.setProperty("cn1.session.store", "kv");
        return withApplication(Backend.builder(Config.of(settings, "dev")).quiet(),
                (BackendApplication) loader.loadClass("com.example.BackendWiring")
                        .newInstance()).start();
    }

    /// A key expression the build cannot compile fails the build, naming why.
    @Test
    public void anUncompilableCacheKeyFailsTheBuild() throws Exception {
        Map<String, String> s = new LinkedHashMap<String, String>();
        s.put("com.example.Bad", PKG + "@Component public class Bad {\n"
                + "    @Cacheable(value = \"c\", key = \"#id.toString()\")\n"
                + "    public String one(String id) { return id; }\n"
                + "    @Cacheable(value = \"c\", key = \"#nope\")\n"
                + "    public String two(String id) { return id; }\n"
                + "    @Cacheable(\"c\") public void three() { }\n"
                + "    @Cacheable(value = \"c\", unless = \"#result.isEmpty()\")\n"
                + "    public String four() { return \"\"; }\n"
                + "}\n");
        ProcessorContext ctx = process(compile(s));
        String errors = String.valueOf(ctx.getErrors());
        assertTrue(errors, errors.contains("one cannot be compiled"));
        assertTrue(errors, errors.contains("\"#nope\" names no parameter"));
        assertTrue(errors, errors.contains("three returns nothing"));
        assertTrue(errors, errors.contains("only \"#result == null\" is supported"));
    }

    /// A key part whose text is its identity -- an array, an object with no
    /// toString() of its own -- would key every call apart, and after a restart
    /// could hit another object's entry, so the build refuses it. A value type,
    /// a record, an enum or a property of the object is fine.
    @Test
    public void aCacheKeyThatIsAnIdentityFailsTheBuild() throws Exception {
        Map<String, String> s = new LinkedHashMap<String, String>();
        s.put("com.example.Query", PKG + "public class Query { public long id; }\n");
        s.put("com.example.Named", PKG + "public class Named {\n"
                + "    public String toString() { return \"n\"; }\n}\n");
        s.put("com.example.Keys", PKG + "@Component public class Keys {\n"
                + "    @Cacheable(\"c\") public String plain(Query q) { return \"\"; }\n"
                + "    @Cacheable(\"c\") public String array(long[] ids) { return \"\"; }\n"
                + "    @Cacheable(value = \"c\", key = \"#p0.id\")\n"
                + "    public String byId(Query q) { return \"\"; }\n"
                + "    @Cacheable(\"c\") public String named(Named n) { return \"\"; }\n"
                + "}\n");
        String errors = String.valueOf(process(compile(s)).getErrors());
        assertTrue(errors, errors.contains("plain cannot be compiled"));
        assertTrue(errors, errors.contains("array cannot be compiled"));
        assertFalse(errors, errors.contains("byId"));
        assertFalse(errors, errors.contains("named"));
    }

    /// `null` and the text "null" are two keys, alone and among others.
    @Test
    public void aNullKeyPartIsNotTheTextNull() throws Exception {
        Class<?> rt = Class.forName("com.codename1.impl.backend.CacheRuntime");
        java.lang.reflect.Method key = rt.getMethod("key", Object[].class);
        assertFalse(key.invoke(null, new Object[] {new Object[] {null}})
                .equals(key.invoke(null, new Object[] {new Object[] {"null"}})));
        assertFalse(key.invoke(null, new Object[] {new Object[] {"a", null}})
                .equals(key.invoke(null, new Object[] {new Object[] {"a", "null"}})));
    }

    /// A `@Repository` interface is injected like a bean: built once from the
    /// factory the ORM's bootstrap registered, over the injected Session, so it
    /// works inside the caller's @Transactional method and every injection point
    /// gets the same instance.
    @Test
    public void aRepositoryInterfaceIsInjectedOverTheTransactionSession() throws Exception {
        Map<String, String> s = new LinkedHashMap<String, String>();
        s.put("com.example.Trip", "package com.example;\n"
                + "import com.codename1.annotations.*;\n"
                + "@Entity(table = \"injected_trips\") public class Trip {\n"
                + "    public static int committed;\n"
                + "    @Id(autoIncrement = true) public long id;\n"
                + "    private String rider;\n"
                // Fires during the flush the commit performs, which must still
                // accept a synchronization (#6184), as Hibernate's does.
                + "    @com.codename1.annotations.db.PrePersist void track() {\n"
                + "        com.codename1.backend.Transactions.registerSynchronization(\n"
                + "            new com.codename1.backend.Transactions.Synchronization() {\n"
                + "                public void afterCommit() { committed++; }\n"
                + "            });\n"
                + "    }\n"
                + "    public String rider() { return rider; }\n"
                + "    public void rider(String r) { rider = r; }\n"
                + "}\n");
        s.put("com.example.Trips", "package com.example;\n"
                + "import com.codename1.orm.repository.*;\n"
                + "import java.util.*;\n"
                + "@Repository(entity = Trip.class, key = Long.class)\n"
                + "public interface Trips extends CrudRepository<Trip, Long> {\n"
                + "    List<Trip> findByRiderOrderByIdAsc(String rider);\n"
                + "    long countByRider(String rider);\n"
                + "    Optional<Trip> findFirstByRiderOrderByIdDesc(String rider);\n"
                + "    @Modifying @Query(\"update Trip t set t.rider = :to where t.rider = :from\")\n"
                + "    int rename(@Param(\"from\") String from, @Param(\"to\") String to);\n"
                + "    @com.codename1.backend.annotations.Transactional\n"
                + "    @Modifying @Query(\"update Trip t set t.rider = :to where t.rider = :from\")\n"
                + "    int renameTx(@Param(\"from\") String from, @Param(\"to\") String to);\n"
                // Spring Data keywords BuildCloud's port had to rewrite as @Query.
                + "    List<Trip> findAllByOrderByIdDesc();\n"
                + "    List<Trip> findByRiderStartingWith(String prefix);\n"
                + "    List<Trip> findByRiderContainingIgnoreCase(String part);\n"
                + "    long countByRiderNotNull();\n"
                + "    long countByRiderIsNot(String rider);\n"
                + "    List<Trip> findByRiderNotIn(Collection<String> riders);\n"
                + "    long deleteByRiderEndingWith(String suffix);\n"
                + "}\n");
        s.put("com.example.TripService", PKG
                + "@Component public class TripService {\n"
                + "    private final Trips trips;\n"
                + "    @Autowired Trips same;\n"
                // A List of a repository type: Spring hands every candidate, so
                // here the one generated repository, the same instance.
                + "    @Autowired List<Trips> listed;\n"
                + "    public String listed() { return listed.size() + \":\" + (!listed.isEmpty() && listed.get(0) == trips); }\n"
                + "    public TripService(Trips trips) { this.trips = trips; }\n"
                + "    @Transactional public long add(String rider) {\n"
                + "        Trip t = new Trip(); t.rider(rider); trips.insert(t); return 1;\n"
                + "    }\n"
                + "    @Transactional(readOnly = true) public String describe(String rider) {\n"
                + "        Optional<Trip> last = trips.findFirstByRiderOrderByIdDesc(rider);\n"
                + "        Optional<Trip> none = trips.findFirstByRiderOrderByIdDesc(\"nobody\");\n"
                + "        return trips.countByRider(rider) + \":\" + trips.findByRiderOrderByIdAsc(rider).size()\n"
                + "                + \":\" + (last.isPresent() ? last.get().id : -1) + \":\" + none.isPresent()\n"
                + "                + \":\" + (trips == same);\n"
                + "    }\n"
                + "    public int renameOutside(String a, String b) { return trips.rename(a, b); }\n"
                + "    public int renameTxOutside(String a, String b) { return trips.renameTx(a, b); }\n"
                + "    @Transactional public void renameThenFail(String a, String b) {\n"
                + "        trips.renameTx(a, b); throw new IllegalStateException(\"boom\");\n"
                + "    }\n"
                + "    @Transactional(readOnly = true) public long count(String r) { return trips.countByRider(r); }\n"
                + "    @Transactional public String derived() {\n"
                + "        return trips.findAllByOrderByIdDesc().size() + \":\" + trips.findByRiderStartingWith(\"a_\").size()\n"
                + "            + \":\" + trips.findByRiderContainingIgnoreCase(\"N\").size() + \":\" + trips.countByRiderNotNull()\n"
                + "            + \":\" + trips.countByRiderIsNot(\"ann\")\n"
                + "            + \":\" + trips.findByRiderNotIn(Arrays.asList(\"ann\", \"ben\")).size()\n"
                + "            + \":\" + trips.deleteByRiderEndingWith(\"ve\") + \":\" + trips.count()\n"
                + "            + \":\" + trips.findAllByOrderByIdDesc().get(0).rider();\n"
                + "    }\n"
                + "    public String outside() {\n"
                + "        try { trips.count(); Trip t = new Trip(); t.rider(\"eve\"); trips.insert(t);\n"
                + "              return trips.countByRider(\"eve\") == 1 ? \"ran\" : \"lost\"; }\n"
                + "        catch (RuntimeException e) { return \"refused\"; }\n"
                + "    }\n"
                + "}\n");
        s.put("com.example.Api", PKG
                + "@RestController public class Api {\n"
                + "    private final TripService service;\n"
                + "    public Api(TripService service) { this.service = service; }\n"
                + "    @PostMapping(\"/trips/{rider}\") public String add(@PathVariable(\"rider\") String r) {\n"
                + "        return String.valueOf(service.add(r));\n"
                + "    }\n"
                + "    @GetMapping(\"/trips/{rider}\") public String get(@PathVariable(\"rider\") String r) {\n"
                + "        return service.describe(r);\n"
                + "    }\n"
                + "    @GetMapping(\"/outside\") public String outside() { return service.outside(); }\n"
                + "    @PostMapping(\"/rename/{a}/{b}\") public String rename(@PathVariable(\"a\") String a,\n"
                + "            @PathVariable(\"b\") String b) {\n"
                + "        return service.renameOutside(a, b) + \":\" + service.count(b);\n"
                + "    }\n"
                + "    @PostMapping(\"/renametx/{a}/{b}\") public String renameTx(@PathVariable(\"a\") String a,\n"
                + "            @PathVariable(\"b\") String b) {\n"
                + "        return service.renameTxOutside(a, b) + \":\" + service.count(b);\n"
                + "    }\n"
                + "    @PostMapping(\"/derived\") public String derived() { return service.derived(); }\n"
                + "    @GetMapping(\"/listed\") public String listed() { return service.listed(); }\n"
                + "    @PostMapping(\"/renamefail/{a}/{b}\") public String renameFail(@PathVariable(\"a\") String a,\n"
                + "            @PathVariable(\"b\") String b) {\n"
                + "        try { service.renameThenFail(a, b); return \"no-throw\"; }\n"
                + "        catch (IllegalStateException e) { return service.count(a) + \":\" + service.count(b); }\n"
                + "    }\n"
                + "}\n");
        File classes = compile(s);
        ormPass(classes);
        assertNoErrors(process(classes));
        String wiring = new String(java.nio.file.Files.readAllBytes(
                new File(classes, "com/example/BackendWiring.class").toPath()), "ISO-8859-1");
        assertTrue(wiring.contains("com/codename1/orm/repository/Repositories"));
        URLClassLoader loader = new URLClassLoader(new URL[] {classes.toURI().toURL()},
                getClass().getClassLoader());
        loader.loadClass("cn1app.BackendDaoBootstrap").newInstance();
        int port = freePort();
        Properties settings = new Properties();
        settings.setProperty(Config.SERVER_PORT, String.valueOf(port));
        settings.setProperty(Config.DATASOURCE_URL, ":memory:");
        Backend backend = withApplication(Backend.builder(Config.of(settings, "dev")).quiet()
                .requiresDataSource(), (BackendApplication) loader
                        .loadClass("com.example.BackendWiring").newInstance())
                .start();
        try {
            for (String rider : new String[] {"ada", "ada", "bob"}) {
                assertEquals("1", http("POST", port, "/trips/" + rider));
            }
            assertEquals("2:2:2:false:true", http("GET", port, "/trips/ada"));
            // Spring Data's contract, not the bare Session's: a repository method
            // with no transaction open runs in one of its own (#6184).
            assertEquals("ran", http("GET", port, "/outside"));
            // @Modifying @Query, with and without @Transactional on the repository
            // method: outside any transaction each commits in one of its own, and
            // inside one it joins it, so the caller's failure rolls it back -- the
            // Spring Data behaviour BuildCloud's port believed missing.
            assertEquals("2:2", http("POST", port, "/rename/ada/ann"));
            assertEquals("1:1", http("POST", port, "/renametx/bob/ben"));
            assertEquals("2:0", http("POST", port, "/renamefail/ann/zed"));
            // Riders now: ann, ann, ben, eve, and a_n -- which "a_" must match
            // alone: the derived pattern escapes _ and %, as Spring Data does.
            assertEquals("1", http("POST", port, "/trips/a_n"));
            assertEquals("5:1:4:5:3:2:1:4:a_n", http("POST", port, "/derived"));
            assertEquals("1:true", http("GET", port, "/listed"));
            // Five inserts committed: ada, ada, bob, eve and a_n.
            assertEquals(5, loader.loadClass("com.example.Trip").getField("committed").getInt(null));
        } finally {
            backend.stop();
            loader.close();
        }
    }

    @Test
    public void whatTheAspectClassCannotNameAtAllIsABuildError() throws Exception {
        Map<String, String> s = new LinkedHashMap<String, String>();
        s.put("com.example.Outer", PKG + "public class Outer {\n"
                + "    private static class Hidden {\n"
                + "        @Timed(\"hidden.work\") void work() { }\n"
                + "    }\n"
                + "    private static class Boom extends RuntimeException { }\n"
                + "    @Transactional(noRollbackFor = Boom.class) void keep() { }\n"
                + "    private static class Key { }\n"
                + "    @Counted(\"outer.find\") void find(Key k) { }\n"
                + "    @Counted(\"outer.find2\") void find(Object k) { }\n"
                + "    void use() { new Hidden().work(); }\n"
                + "}\n");
        String errors = String.valueOf(process(compile(s)).getErrors());
        assertTrue(errors, errors.contains("com.example.Outer.Hidden.work has an aspect "
                + "annotation"));
        assertTrue(errors, errors.contains("com.example.Outer.Hidden is a private, local or "
                + "anonymous class"));
        assertTrue(errors, errors.contains("@Transactional on com.example.Outer.keep lists "
                + "com.example.Outer.Boom in noRollbackFor, which is a private class"));
        assertTrue(errors, errors.contains("remove `private` from its declaration"));
        assertTrue(errors, errors.contains("com.example.Outer has two methods named find with "
                + "aspect annotations whose parameters differ only in a private class "
                + "(com.example.Outer.Key)"));
    }

    @Test
    public void sessionScopedBeansAreDestroyedWhenTheSessionIsInvalidated() throws Exception {
        Map<String, String> s = new LinkedHashMap<String, String>();
        s.put("com.example.Cart", PKG + "@Component @Scope(\"session\") public class Cart {\n"
                + "    public static int destroyed;\n"
                + "    private int items;\n"
                + "    public int add() { return ++items; }\n"
                + "    @PreDestroy void close() { destroyed++; }\n"
                + "}\n");
        s.put("com.example.Api", PKG
                + "@RestController public class Api {\n"
                + "    @Autowired private Cart cart;\n"
                + "    @GetMapping(\"/add\") public String add() { return String.valueOf(cart.add()); }\n"
                + "    @GetMapping(\"/logout\") public String logout(HttpServer.Request r) {\n"
                + "        r.getSession(true).invalidate();\n"
                + "        return \"out\";\n"
                + "    }\n"
                + "    @GetMapping(\"/destroyed\") public String destroyed() {\n"
                + "        return String.valueOf(Cart.destroyed);\n"
                + "    }\n"
                + "}\n");
        File classes = compile(s);
        assertNoErrors(process(classes));
        int port = freePort();
        Backend backend = start(classes, port, new Properties());
        try {
            HttpURLConnection first = (HttpURLConnection) new URL("http://127.0.0.1:" + port
                    + "/add").openConnection();
            assertEquals("1", read(first));
            String cookie = first.getHeaderField("Set-Cookie");
            String pair = cookie.substring(0, cookie.indexOf(';'));
            HttpURLConnection out = (HttpURLConnection) new URL("http://127.0.0.1:" + port
                    + "/logout").openConnection();
            out.setRequestProperty("Cookie", pair);
            assertEquals("out", read(out));
            assertEquals("the invalidated session's bean was never destroyed", "1",
                    http("GET", port, "/destroyed"));
            // A session still open when the server stops is destroyed with it.
            assertEquals("1", http("GET", port, "/add"));
        } finally {
            backend.stop();
        }
        URLClassLoader loader = (URLClassLoader) BackendAccess.get().applicationOf(backend).getClass()
                .getClassLoader();
        assertEquals(2, loader.loadClass("com.example.Cart").getField("destroyed").getInt(null));
    }

    @Test
    public void aScopedOrOverloadedManagedResourceIsABuildError() throws Exception {
        Map<String, String> s = new LinkedHashMap<String, String>();
        s.put("com.example.Visits", PKG + "@Component @Scope(\"session\") @ManagedResource\n"
                + "public class Visits {\n"
                + "    @ManagedAttribute public int getCount() { return 1; }\n"
                + "}\n");
        s.put("com.example.Cache", PKG + "@Component @ManagedResource public class Cache {\n"
                + "    @ManagedOperation public void evict() { }\n"
                + "    @ManagedOperation public void evict(String key) { }\n"
                + "}\n");
        ProcessorContext ctx = process(compile(s));
        String errors = String.valueOf(ctx.getErrors());
        assertTrue(errors, errors.contains("must be a singleton"));
        assertTrue(errors, errors.contains("is overloaded"));
    }

    @Test
    public void aFactoryBeanRunsInheritedCallbacksAndDestroysSubclassFirst() throws Exception {
        Map<String, String> s = new LinkedHashMap<String, String>();
        s.put("com.example.Log", PKG + "public class Log { public static String text = \"\"; }\n");
        s.put("com.example.BaseClient", PKG + "public class BaseClient {\n"
                + "    @PostConstruct public void open() { Log.text += \"open,\"; }\n"
                + "    @PreDestroy public void closeBase() { Log.text += \"base,\"; }\n"
                + "}\n");
        s.put("com.example.Client", PKG + "public class Client extends BaseClient {\n"
                + "    @PreDestroy public void flush() { Log.text += \"sub,\"; }\n"
                + "}\n");
        s.put("com.example.Clients", PKG + "@Configuration public class Clients {\n"
                + "    @Bean public Client client() { return new Client(); }\n"
                + "}\n");
        s.put("com.example.Api", PKG
                + "@RestController public class Api {\n"
                + "    @Autowired private Client client;\n"
                + "    @GetMapping(\"/x\") public String x() { return Log.text; }\n"
                + "}\n");
        File classes = compile(s);
        assertNoErrors(process(classes));
        int port = freePort();
        Backend backend = start(classes, port, new Properties());
        try {
            assertEquals("open,", http("GET", port, "/x"));
        } finally {
            backend.stop();
        }
        Class<?> log = BackendAccess.get().applicationOf(backend).getClass().getClassLoader()
                .loadClass("com.example.Log");
        assertEquals("the subclass must release its state before the base tears down",
                "open,sub,base,", log.getField("text").get(null));
    }

    @Test
    public void aRequestBeanCanUseAnotherWhileItIsDestroyed() throws Exception {
        Map<String, String> s = new LinkedHashMap<String, String>();
        s.put("com.example.Clock", PKG + "@Component @Scope(\"request\") public class Clock {\n"
                + "    public String now() { return \"t\"; }\n"
                + "}\n");
        s.put("com.example.Audit", PKG + "@Component @Scope(\"request\") public class Audit {\n"
                + "    public static String last = \"none\";\n"
                + "    @Autowired private Clock clock;\n"
                + "    public void touch() { }\n"
                + "    @PreDestroy public void done() { last = clock.now(); }\n"
                + "}\n");
        s.put("com.example.Api", PKG
                + "@RestController public class Api {\n"
                + "    @Autowired private Audit audit;\n"
                + "    @GetMapping(\"/x\") public String x() { audit.touch(); return Audit.last; }\n"
                + "}\n");
        File classes = compile(s);
        assertNoErrors(process(classes));
        int port = freePort();
        Backend backend = start(classes, port, new Properties());
        try {
            assertEquals("none", http("GET", port, "/x"));
            assertEquals("the @PreDestroy could not reach a request-scoped dependency", "t",
                    http("GET", port, "/x"));
        } finally {
            backend.stop();
        }
    }

    @Test
    public void aSessionBeanBuiltByAFailingRequestIsStillDestroyed() throws Exception {
        Map<String, String> s = new LinkedHashMap<String, String>();
        s.put("com.example.Cart", PKG + "@Component @Scope(\"session\") public class Cart {\n"
                + "    public static int destroyed;\n"
                + "    public void add() { }\n"
                + "    @PreDestroy void close() { destroyed++; }\n"
                + "}\n");
        s.put("com.example.Api", PKG
                + "@RestController public class Api {\n"
                + "    @Autowired private Cart cart;\n"
                + "    @GetMapping(\"/fail\") public String fail() {\n"
                + "        cart.add();\n"
                + "        throw new IllegalStateException(\"boom\");\n"
                + "    }\n"
                + "}\n");
        File classes = compile(s);
        assertNoErrors(process(classes));
        int port = freePort();
        Backend backend = start(classes, port, new Properties());
        try {
            HttpURLConnection c = (HttpURLConnection) new URL("http://127.0.0.1:" + port
                    + "/fail").openConnection();
            assertEquals(500, c.getResponseCode());
        } finally {
            backend.stop();
        }
        Class<?> cart = BackendAccess.get().applicationOf(backend).getClass().getClassLoader()
                .loadClass("com.example.Cart");
        assertEquals("a session bean built by a failing request was dropped undestroyed", 1,
                cart.getField("destroyed").getInt(null));
    }

    @Test
    public void aConfigurationThatStepsAsideTakesItsFactoriesWithIt() throws Exception {
        Map<String, String> s = new LinkedHashMap<String, String>();
        s.put("com.example.Store", PKG + "public interface Store { String name(); }\n");
        s.put("com.example.DefaultStores", PKG
                + "@Configuration @ConditionalOnMissingBean(DbStore.class)\n"
                + "public class DefaultStores {\n"
                + "    @Bean public static Store memoryStore() {\n"
                + "        return new Store() { public String name() { return \"memory\"; } };\n"
                + "    }\n"
                + "}\n");
        s.put("com.example.DbStore", PKG + "@Component public class DbStore implements Store "
                + "{ public String name() { return \"db\"; } }\n");
        s.put("com.example.Api", PKG
                + "@RestController public class Api {\n"
                + "    private final Store store;\n"
                + "    public Api(Store store) { this.store = store; }\n"
                + "    @GetMapping(\"/x\") public String x() { return store.name(); }\n"
                + "}\n");
        File classes = compile(s);
        assertNoErrors(process(classes));
        int port = freePort();
        Backend backend = start(classes, port, new Properties());
        try {
            assertEquals("db", http("GET", port, "/x"));
        } finally {
            backend.stop();
        }
    }

    @Test
    public void futuresFromToolsAndOperationsAreBuildErrors() throws Exception {
        Map<String, String> s = new LinkedHashMap<String, String>();
        s.put("com.example.Tools", PKG + "@Component public class Tools {\n"
                + "    @McpTool(description = \"a\")\n"
                + "    public Future pending() { return AsyncResult.of(\"x\"); }\n"
                + "}\n");
        s.put("com.example.Ops", PKG + "@Component @ManagedResource(objectName = \"ops\")\n"
                + "public class Ops {\n"
                + "    @ManagedOperation @Async public Future rebuild() {\n"
                + "        return AsyncResult.of(\"done\");\n"
                + "    }\n"
                + "    @ManagedOperation @Async public void refresh() { }\n"
                + "    @ManagedAttribute public Future getLevel() { return AsyncResult.of(1); }\n"
                + "}\n");
        String errors = String.valueOf(process(compile(s)).getErrors());
        assertTrue(errors, errors.contains("@McpTool method com.example.Tools.pending returns "
                + "a Future"));
        assertTrue(errors, errors.contains("@ManagedOperation com.example.Ops.rebuild returns "
                + "a Future"));
        assertFalse(errors, errors.contains("com.example.Ops.refresh"));
        assertTrue(errors, errors.contains("@ManagedAttribute com.example.Ops.getLevel returns "
                + "a Future"));
    }

    @Test
    public void oneMetricNameForTwoKindsIsABuildError() throws Exception {
        Map<String, String> s = new LinkedHashMap<String, String>();
        s.put("com.example.Work", PKG + "@Component public class Work {\n"
                + "    @Timed(\"work\") @Counted(\"work\") public void both() { }\n"
                + "}\n");
        String errors = String.valueOf(process(compile(s)).getErrors());
        assertTrue(errors, errors.contains("Metric work is a counter for @Counted on "
                + "com.example.Work.both and a histogram for @Timed on com.example.Work.both"));
        // Across two methods too: the instruments are the process's.
        s.put("com.example.Work", PKG + "@Component public class Work {\n"
                + "    @Timed(\"jobs\") public void a() { }\n"
                + "    @Counted(\"jobs\") public void b() { }\n"
                + "}\n");
        errors = String.valueOf(process(compile(s)).getErrors());
        assertTrue(errors, errors.contains("Metric jobs is a"));
        // Two names that fold to one Prometheus name clash as surely.
        s.put("com.example.Work", PKG + "@Component public class Work {\n"
                + "    @Timed(\"latency.ms\") public void a() { }\n"
                + "    @Timed(\"latency_ms\") public void b() { }\n"
                + "}\n");
        errors = String.valueOf(process(compile(s)).getErrors());
        assertTrue(errors, errors.contains("would be exported to Prometheus as latency_ms"));
        // The server's own instruments are taken, by name and by Prometheus series.
        s.put("com.example.Work", PKG + "@Component public class Work {\n"
                + "    @Timed(\"http.server.request.duration\") public void a() { }\n"
                + "    @Timed(\"process_uptime\") public void b() { }\n"
                + "}\n");
        errors = String.valueOf(process(compile(s)).getErrors());
        assertTrue(errors, errors.contains("Metric http.server.request.duration for @Timed on "
                + "com.example.Work.a is one of the server's own instruments"));
        assertTrue(errors, errors.contains("would be exported to Prometheus as process_uptime, "
                + "which metric process.uptime (the server's own instruments)"));
        s.put("com.example.Work", PKG + "@Component public class Work {\n"
                + "    @Timed(\"jobs.time\") @Counted(\"jobs\") public void a() { }\n"
                + "    @Counted(\"jobs\") public void b() { }\n"
                + "}\n");
        assertNoErrors(process(compile(s)));
    }

    @Test
    public void anOverloadedPropertySetterBindsOnce() throws Exception {
        Map<String, String> s = new LinkedHashMap<String, String>();
        s.put("com.example.Timeouts", PKG + "@Component @ConfigurationProperties(\"t\")\n"
                + "public class Timeouts {\n"
                + "    public String calls = \"\";\n"
                + "    private int timeout;\n"
                + "    public void setTimeout(String v) { calls += \"string:\" + v + \",\"; }\n"
                + "    public void setTimeout(int v) { timeout = v; calls += \"int:\" + v + \",\"; }\n"
                + "    public int getTimeout() { return timeout; }\n"
                + "}\n");
        s.put("com.example.Api", PKG + "@RestController public class Api {\n"
                + "    @Autowired private Timeouts timeouts;\n"
                + "    @GetMapping(\"/x\") public String x() { return timeouts.calls; }\n"
                + "}\n");
        File classes = compile(s);
        assertNoErrors(process(classes));
        int port = freePort();
        Properties settings = new Properties();
        settings.setProperty("t.timeout", "5");
        Backend backend = start(classes, port, settings);
        try {
            assertEquals("each overload bound the same key", "int:5,", http("GET", port, "/x"));
        } finally {
            backend.stop();
        }
    }

    @Test
    public void anInactiveControllerIsNotListed() throws Exception {
        Map<String, String> s = new LinkedHashMap<String, String>();
        s.put("com.example.Api", PKG + "@RestController public class Api {\n"
                + "    @GetMapping(\"/x\") public String x() { return \"x\"; }\n"
                + "}\n");
        s.put("com.example.Admin", PKG + "@RestController @ConditionalOnProperty(\"admin.on\")\n"
                + "public class Admin {\n"
                + "    @GetMapping(\"/admin\") public String admin() { return \"admin\"; }\n"
                + "}\n");
        File classes = compile(s);
        assertNoErrors(process(classes));
        URLClassLoader loader = new URLClassLoader(new URL[] {classes.toURI().toURL()},
                getClass().getClassLoader());
        BackendApplication app = (BackendApplication) loader
                .loadClass("com.example.BackendWiring").newInstance();
        int port = freePort();
        Properties off = new Properties();
        off.setProperty(Config.SERVER_PORT, String.valueOf(port));
        Backend backend = withApplication(Backend.builder(Config.of(off, "dev")).quiet(), app).start();
        try {
            String listed = String.valueOf(app.describeRoutes());
            assertTrue(listed, listed.contains("/x"));
            assertFalse("an inactive controller's route was listed: " + listed,
                    listed.contains("/admin"));
        } finally {
            backend.stop();
        }
        Properties on = new Properties();
        on.setProperty(Config.SERVER_PORT, String.valueOf(port));
        on.setProperty("admin.on", "true");
        backend = withApplication(Backend.builder(Config.of(on, "dev")).quiet(), app).start();
        try {
            assertTrue(String.valueOf(app.describeRoutes()).contains("/admin"));
        } finally {
            backend.stop();
        }
    }

    @Test
    public void anInactiveOptionalDependencyKeepsTheInitializer() throws Exception {
        Map<String, String> s = new LinkedHashMap<String, String>();
        s.put("com.example.Feature", PKG + "public class Feature {\n"
                + "    public String name() { return \"fallback\"; }\n"
                + "}\n");
        s.put("com.example.RealFeature", PKG + "@Component @ConditionalOnProperty(\"feature.x\")\n"
                + "public class RealFeature extends Feature {\n"
                + "    public String name() { return \"real\"; }\n"
                + "}\n");
        s.put("com.example.Api", PKG
                + "@RestController public class Api {\n"
                + "    @Autowired(required = false) private Feature feature = new Feature();\n"
                + "    private Feature viaSetter = new Feature();\n"
                + "    @Autowired(required = false) public void use(Feature f) { viaSetter = f; }\n"
                + "    @GetMapping(\"/x\") public String x() {\n"
                + "        return feature.name() + \" \" + viaSetter.name();\n"
                + "    }\n"
                + "}\n");
        File classes = compile(s);
        assertNoErrors(process(classes));
        int port = freePort();
        Backend off = start(classes, port, new Properties());
        try {
            assertEquals("an inactive conditional bean overwrote the initializer with null",
                    "fallback fallback", http("GET", port, "/x"));
        } finally {
            off.stop();
        }
        Properties settings = new Properties();
        settings.setProperty("feature.x", "true");
        Backend on = start(classes, port, settings);
        try {
            assertEquals("real real", http("GET", port, "/x"));
        } finally {
            on.stop();
        }
    }

    /// Spring's "neither key configured" idiom: quoted placeholders with an empty
    /// default compared to '', joined by `and`. Unset and empty both count.
    @Test
    public void anExpressionConditionMatchesWhenBothKeysAreUnsetOrEmpty() throws Exception {
        Map<String, String> s = new LinkedHashMap<String, String>();
        s.put("com.example.Feature", PKG + "public interface Feature { String name(); }\n");
        s.put("com.example.Open", PKG + "@Component @ConditionalOnExpression(\n"
                + "    \"'${a.issuer:}' == '' and '${b.client:}' == ''\")\n"
                + "public class Open implements Feature { public String name() { return \"open\"; } }\n");
        s.put("com.example.Api", PKG
                + "@RestController public class Api {\n"
                + "    @Autowired(required = false) private Feature feature;\n"
                + "    @GetMapping(\"/x\") public String x() { return feature == null ? \"closed\" : feature.name(); }\n"
                + "}\n");
        File classes = compile(s);
        assertNoErrors(process(classes));
        String[][] cases = {
            {null, null, "open"}, {"", "", "open"}, {"", null, "open"},
            {"https://idp", null, "closed"}, {null, "web", "closed"}, {"https://idp", "web", "closed"},
        };
        for (String[] c : cases) {
            Properties p = new Properties();
            if (c[0] != null) p.setProperty("a.issuer", c[0]);
            if (c[1] != null) p.setProperty("b.client", c[1]);
            int port = freePort();
            Backend b = start(classes, port, p);
            try {
                assertEquals(c[0] + "/" + c[1], c[2], http("GET", port, "/x"));
            } finally {
                b.stop();
            }
        }
    }

    @Test
    public void anExpressionConditionReadsPropertiesWithDefaults() throws Exception {
        Map<String, String> s = new LinkedHashMap<String, String>();
        s.put("com.example.Feature", PKG + "public interface Feature { String name(); }\n");
        s.put("com.example.On", PKG + "@Component @ConditionalOnExpression(\n"
                + "    \"${mode:dev} == 'prod' && !${legacy:false}\")\n"
                + "public class On implements Feature { public String name() { return \"on\"; } }\n");
        s.put("com.example.Api", PKG
                + "@RestController public class Api {\n"
                + "    @Autowired(required = false) private Feature feature;\n"
                + "    @GetMapping(\"/x\") public String x() {\n"
                + "        return feature == null ? \"off\" : feature.name();\n"
                + "    }\n"
                + "    @GetMapping(value = \"/csv\", produces = \"text/csv\") public String csv() {\n"
                + "        return \"a,b\";\n"
                + "    }\n"
                + "}\n");
        File classes = compile(s);
        assertNoErrors(process(classes));
        int port = freePort();
        Backend off = start(classes, port, new Properties());
        try {
            assertEquals("off", http("GET", port, "/x"));
            HttpURLConnection c = (HttpURLConnection) new URL("http://127.0.0.1:" + port + "/csv")
                    .openConnection();
            assertEquals("text/csv; charset=utf-8", c.getContentType());
            c.getInputStream().close();
        } finally {
            off.stop();
        }
        Properties prod = new Properties();
        prod.setProperty("mode", "prod");
        Backend on = start(classes, port, prod);
        try {
            assertEquals("on", http("GET", port, "/x"));
        } finally {
            on.stop();
        }
        prod.setProperty("legacy", "true");
        Backend legacy = start(classes, port, prod);
        try {
            assertEquals("off", http("GET", port, "/x"));
        } finally {
            legacy.stop();
        }
    }

    @Test
    public void runnersAndReadyListenersRunInOrderOnceTheServerIsUp() throws Exception {
        Map<String, String> s = new LinkedHashMap<String, String>();
        s.put("com.example.Log", PKG
                + "public class Log { public static final StringBuilder SEEN = new StringBuilder(); }\n");
        s.put("com.example.Api", PKG
                + "@RestController public class Api { @GetMapping(\"/\") public String home() { return \"\"; } }\n");
        s.put("com.example.Second", PKG
                + "@Component @Order(2) public class Second implements com.codename1.backend.ApplicationRunner {\n"
                + "    public void run(com.codename1.backend.ApplicationArguments a) {\n"
                + "        Log.SEEN.append(\"app\").append(a.getOptionValues(\"mode\")).append(' ');\n"
                + "    }\n"
                + "}\n");
        s.put("com.example.First", PKG
                + "@Component @Order(1) public class First implements com.codename1.backend.CommandLineRunner {\n"
                + "    public void run(String... args) { Log.SEEN.append(\"line\").append(args.length).append(' '); }\n"
                + "    @com.codename1.backend.annotations.EventListener public void ready(com.codename1.backend.ApplicationReadyEvent e) {\n"
                + "        Log.SEEN.append(e.getBackend() != null ? \"ready\" : \"none\");\n"
                + "    }\n"
                + "}\n");
        File classes = compile(s);
        assertNoErrors(process(classes));
        URLClassLoader loader = new URLClassLoader(new URL[] {classes.toURI().toURL()},
                getClass().getClassLoader());
        BackendApplication app = (BackendApplication) loader
                .loadClass("com.example.BackendWiring").newInstance();
        Properties settings = new Properties();
        settings.setProperty(Config.SERVER_PORT, String.valueOf(freePort()));
        Backend b = withApplication(Backend.builder(Config.of(settings, "dev")).quiet()
                .arguments("--mode=x", "file"), app).start();
        try {
            Object seen = loader.loadClass("com.example.Log").getField("SEEN").get(null);
            assertEquals("line2 app[x] ready", seen.toString());
            assertEquals(Arrays.asList("file"), b.getArguments().getNonOptionArgs());
        } finally {
            b.stop();
        }
    }

    @Test
    public void aListenerForAnyOtherEventIsRefused() throws Exception {
        Map<String, String> s = new LinkedHashMap<String, String>();
        s.put("com.example.L", PKG
                + "@Component public class L { @com.codename1.backend.annotations.EventListener public void on(String event) { } }\n");
        String errors = String.valueOf(process(compile(s)).getErrors());
        assertTrue(errors, errors.contains("ApplicationReadyEvent or nothing"));
    }

    @Test
    public void mappingsAreInheritedFromBaseClassesAndInterfaces() throws Exception {
        Map<String, String> s = new LinkedHashMap<String, String>();
        s.put("com.example.ItemApi", PKG
                + "@RequestMapping(\"/items\") public interface ItemApi {\n"
                + "    @GetMapping(\"/{id}\") String get(@PathVariable(\"id\") String id);\n"
                + "}\n");
        s.put("com.example.Base", PKG
                + "public abstract class Base {\n"
                + "    @GetMapping(\"/ping\") public String ping() { return \"pong\"; }\n"
                + "    @GetMapping(\"/over\") public String over() { return \"base\"; }\n"
                + "    @GetMapping(\"/boom\") public String boom() { throw new IllegalStateException(\"no\"); }\n"
                + "    @GetMapping(\"/bad\") public String bad() { throw new IllegalArgumentException(\"arg\"); }\n"
                + "    @ExceptionHandler(IllegalStateException.class) @ResponseStatus(409)\n"
                + "    public String conflict(IllegalStateException e) { return \"base:\" + e.getMessage(); }\n"
                + "    @ExceptionHandler(IllegalArgumentException.class) @ResponseStatus(400)\n"
                + "    public String badArg(IllegalArgumentException e) { return \"base-arg\"; }\n"
                + "}\n");
        s.put("com.example.Items", PKG
                + "@RestController public class Items extends Base implements ItemApi {\n"
                + "    public String get(String id) { return \"item \" + id; }\n"
                + "    @Override public String over() { return \"derived\"; }\n"
                + "    @Override public String badArg(IllegalArgumentException e) { return \"derived-arg\"; }\n"
                + "}\n");
        File classes = compile(s);
        assertNoErrors(process(classes));
        int port = freePort();
        Backend b = start(classes, port, new Properties());
        try {
            assertEquals("item 4", http("GET", port, "/items/4"));
            assertEquals("pong", http("GET", port, "/items/ping"));
            assertEquals("derived", http("GET", port, "/items/over"));
            // A base class's @ExceptionHandler applies to the subclass, as in
            // Spring; an override without the annotation still answers.
            assertEquals("HTTP 409: base:no", http("GET", port, "/items/boom"));
            assertEquals("HTTP 400: derived-arg", http("GET", port, "/items/bad"));
        } finally {
            b.stop();
        }
    }

    @Test
    public void aRequestMappingWithoutAVerbAnswersEveryVerbAsInSpring() throws Exception {
        Map<String, String> s = new LinkedHashMap<String, String>();
        s.put("com.example.Proxy", PKG
                + "@RestController public class Proxy {\n"
                + "    @RequestMapping(\"/any\") public String any(HttpServer.Request r) {\n"
                + "        return \"any:\" + r.getMethod();\n"
                + "    }\n"
                + "    @PostMapping(\"/any\") public String post() {\n"
                + "        return \"post\";\n"
                + "    }\n"
                + "    @RequestMapping(value = \"/get\", method = \"GET\") public String get() {\n"
                + "        return \"get\";\n"
                + "    }\n"
                + "}\n");
        File classes = compile(s);
        assertNoErrors(process(classes));
        int port = freePort();
        Backend b = start(classes, port, new Properties());
        try {
            assertEquals("any:GET", http("GET", port, "/any"));
            assertEquals("any:PUT", http("PUT", port, "/any"));
            assertEquals("any:DELETE", http("DELETE", port, "/any"));
            // A verb-specific mapping on the same path wins, as in Spring.
            assertEquals("post", http("POST", port, "/any"));
            // A named verb still answers only that verb.
            assertEquals("get", http("GET", port, "/get"));
            String refused = http("POST", port, "/get");
            assertTrue(refused, refused.startsWith("HTTP 4"));
        } finally {
            b.stop();
        }
    }

    @Test
    public void aRegexVariableStaysInOneSegmentAsInSpring() throws Exception {
        Map<String, String> s = new LinkedHashMap<String, String>();
        s.put("com.example.Files", PKG
                + "@RestController public class Files {\n"
                + "    @GetMapping(\"/files/{path:.+}\") public String file(@PathVariable(\"path\") String p) {\n"
                + "        return \"f:\" + p;\n"
                + "    }\n"
                + "    @GetMapping(\"/files/{id}/info\") public String info(@PathVariable(\"id\") String id) {\n"
                + "        return \"i:\" + id;\n"
                + "    }\n"
                + "    @GetMapping(\"/ota/{id:.+}/{name:.+}\") public String ota(@PathVariable(\"id\") String id,\n"
                + "            @PathVariable(\"name\") String name) {\n"
                + "        return \"o:\" + id + \"|\" + name;\n"
                + "    }\n"
                + "    @GetMapping(\"/opt/{name:.*}\") public String opt(@PathVariable(\"name\") String n) {\n"
                + "        return \"p:\" + n;\n"
                + "    }\n"
                + "    @GetMapping(\"/raw/{*rest}\") public String raw(@PathVariable(\"rest\") String r) {\n"
                + "        return \"r:\" + r;\n"
                + "    }\n"
                + "}\n");
        File classes = compile(s);
        assertNoErrors(process(classes));
        int port = freePort();
        Backend b = start(classes, port, new Properties());
        try {
            // Spring 6 PathPattern: a {name:regex} variable never spans a '/'.
            assertEquals("f:c.txt", http("GET", port, "/files/c.txt"));
            assertTrue(http("GET", port, "/files/a/b/c.txt").startsWith("HTTP 404"));
            assertEquals("i:42", http("GET", port, "/files/42/info"));
            // .+ is allowed in any segment and keeps the dots.
            assertEquals("o:1.2|app.ipa", http("GET", port, "/ota/1.2/app.ipa"));
            assertTrue(http("GET", port, "/ota/1/a/b.ipa").startsWith("HTTP 404"));
            // .* as the last segment may also be empty, still one segment.
            assertEquals("p:", http("GET", port, "/opt/"));
            assertTrue(http("GET", port, "/opt/a/b").startsWith("HTTP 404"));
            // Only {*name} takes the rest, and, as in Spring, with its slash.
            assertEquals("r:/a/b", http("GET", port, "/raw/a/b"));
            assertEquals("r:/", http("GET", port, "/raw/"));
            assertEquals("r:", http("GET", port, "/raw"));
            assertTrue(http("GET", port, "/rawx").startsWith("HTTP 404"));
        } finally {
            b.stop();
        }
    }

    @Test
    public void anyOtherVariablePatternIsRefused() throws Exception {
        String[] bad = {"/n/{id:[0-9]+}", "/n/{*rest}/tail", "/n/{x:.*}/tail"};
        for (String route : bad) {
            Map<String, String> s = new LinkedHashMap<String, String>();
            s.put("com.example.Files", PKG
                    + "@RestController public class Files {\n"
                    + "    @GetMapping(\"" + route + "\") public String n() {\n"
                    + "        return \"\";\n"
                    + "    }\n"
                    + "}\n");
            String errors = String.valueOf(process(compile(s)).getErrors());
            assertTrue(route + ": " + errors, errors.contains("Supported: {name:.+} in any segment"));
        }
    }

    @Test
    public void repeatedAndBoxedRequestParamsBind() throws Exception {
        Map<String, String> s = new LinkedHashMap<String, String>();
        s.put("com.example.Api", PKG
                + "@RestController public class Api {\n"
                + "    @GetMapping(\"/tags\") public String tags(@RequestParam(\"t\") List<String> t,\n"
                + "            @RequestParam(value = \"x\", required = false) String[] x,\n"
                + "            @RequestParam(value = \"n\", required = false) Integer n,\n"
                + "            @RequestParam(value = \"d\", defaultValue = \"7\") Long d) {\n"
                + "        return t + \" \" + (x == null ? \"null\" : String.valueOf(x.length)) + \" \" + n + \" \" + d;\n"
                + "    }\n"
                + "}\n");
        File classes = compile(s);
        assertNoErrors(process(classes));
        int port = freePort();
        Backend b = start(classes, port, new Properties());
        try {
            // Absent and optional: null, as Spring binds it (not an empty array).
            assertEquals("[a, b] null null 7", http("GET", port, "/tags?t=a&t=b"));
            assertEquals("[c] 2 5 9", http("GET", port, "/tags?t=c&x=1&x=2&n=5&d=9"));
            HttpURLConnection c = (HttpURLConnection) new URL("http://127.0.0.1:" + port
                    + "/tags?x=1").openConnection();
            assertEquals(400, c.getResponseCode());
            c = (HttpURLConnection) new URL("http://127.0.0.1:" + port
                    + "/tags?t=a&n=zz").openConnection();
            assertEquals(400, c.getResponseCode());
        } finally {
            b.stop();
        }
    }

    @Test
    public void aRestartedApplicationForgetsTheBeansOfTheLastStart() throws Exception {
        Map<String, String> s = new LinkedHashMap<String, String>();
        s.put("com.example.Feature", PKG + "@Component @ConditionalOnProperty(\"feature.x\")\n"
                + "public class Feature { }\n");
        s.put("com.example.Api", PKG
                + "@RestController public class Api {\n"
                + "    @Autowired(required = false) private Feature feature;\n"
                + "    @GetMapping(\"/x\") public String x() { return String.valueOf(feature != null); }\n"
                + "}\n");
        File classes = compile(s);
        assertNoErrors(process(classes));
        URLClassLoader loader = new URLClassLoader(new URL[] {classes.toURI().toURL()},
                getClass().getClassLoader());
        BackendApplication app = (BackendApplication) loader
                .loadClass("com.example.BackendWiring").newInstance();
        int port = freePort();
        Properties on = new Properties();
        on.setProperty(Config.SERVER_PORT, String.valueOf(port));
        on.setProperty("feature.x", "true");
        Backend first = withApplication(Backend.builder(Config.of(on, "dev")).quiet(), app).start();
        try {
            assertEquals("true", http("GET", port, "/x"));
        } finally {
            first.stop();
        }
        Properties off = new Properties();
        off.setProperty(Config.SERVER_PORT, String.valueOf(port));
        Backend second = withApplication(Backend.builder(Config.of(off, "dev")).quiet(), app).start();
        try {
            assertEquals("the second start injected the first start's destroyed bean",
                    "false", http("GET", port, "/x"));
        } finally {
            second.stop();
        }
    }

    @Test
    public void aModuleWithOnlyAManagedResourceGetsAnApplication() throws Exception {
        Map<String, String> s = new LinkedHashMap<String, String>();
        s.put("com.example.Stats", PKG + "@Component @ManagedResource public class Stats {\n"
                + "    @ManagedAttribute public int getCount() { return 1; }\n"
                + "}\n");
        File classes = compile(s);
        assertNoErrors(process(classes));
        assertTrue("no application was generated for a managed-resource-only module",
                new File(classes, "com/example/BackendWiring.class").isFile());
    }

    @Test
    public void aScopedBeanForwardsMethodsItInheritsFromALibrary() throws Exception {
        Map<String, String> lib = new LinkedHashMap<String, String>();
        lib.put("org.lib.BaseCounter", "package org.lib;\n"
                + "public class BaseCounter {\n"
                + "    private int n;\n"
                + "    public int next() { return ++n; }\n"
                + "}\n");
        File libClasses = tmp.newFolder();
        JavaSourceCompiler.compile(lib, libClasses, backendClasspath());
        List<File> cp = new ArrayList<File>(backendClasspath());
        cp.add(libClasses);
        Map<String, String> s = new LinkedHashMap<String, String>();
        s.put("com.example.Visits", PKG + "@Component @Scope(\"request\")\n"
                + "public class Visits extends org.lib.BaseCounter { }\n");
        s.put("com.example.Api", PKG
                + "@RestController public class Api {\n"
                + "    @Autowired private Visits visits;\n"
                + "    @GetMapping(\"/x\") public String x() {\n"
                + "        visits.next();\n"
                + "        return String.valueOf(visits.next());\n"
                + "    }\n"
                + "}\n");
        File classes = tmp.newFolder();
        JavaSourceCompiler.compile(s, classes, cp);
        assertNoErrors(process(classes, new RestControllerAnnotationProcessor(), libClasses));
        URLClassLoader loader = new URLClassLoader(new URL[] {classes.toURI().toURL(),
                libClasses.toURI().toURL()}, getClass().getClassLoader());
        Class<?> proxy = loader.loadClass("com.example.VisitsCn1Scoped");
        assertNotNull("the stand-in does not forward next(), which its bean inherits",
                proxy.getDeclaredMethod("next"));
    }

    @Test
    public void aRequestBeanDestroyedAfterTheHandlerCanStillUseTheSession() throws Exception {
        Map<String, String> s = new LinkedHashMap<String, String>();
        s.put("com.example.Visit", PKG + "@Component @Scope(\"request\") public class Visit {\n"
                + "    @Autowired private HttpServer.Request request;\n"
                + "    public void touch() { }\n"
                + "    @PreDestroy public void done() {\n"
                + "        request.getSession(true).setAttribute(\"seen\", \"yes\");\n"
                + "    }\n"
                + "}\n");
        s.put("com.example.Api", PKG
                + "@RestController public class Api {\n"
                + "    @Autowired private Visit visit;\n"
                + "    @GetMapping(\"/x\") public String x(HttpServer.Request r) {\n"
                + "        visit.touch();\n"
                + "        HttpSession session = r.getSession(false);\n"
                + "        return session == null ? \"none\" : String.valueOf(session.getAttribute(\"seen\"));\n"
                + "    }\n"
                + "}\n");
        File classes = compile(s);
        assertNoErrors(process(classes));
        int port = freePort();
        Backend backend = start(classes, port, new Properties());
        try {
            HttpURLConnection first = (HttpURLConnection) new URL("http://127.0.0.1:" + port
                    + "/x").openConnection();
            assertEquals("none", read(first));
            String cookie = first.getHeaderField("Set-Cookie");
            assertNotNull("the session a @PreDestroy started was never sent to the client",
                    cookie);
            HttpURLConnection second = (HttpURLConnection) new URL("http://127.0.0.1:" + port
                    + "/x").openConnection();
            second.setRequestProperty("Cookie", cookie.substring(0, cookie.indexOf(';')));
            assertEquals("yes", read(second));
        } finally {
            backend.stop();
        }
    }

    @Test
    public void aFailedStatementRollsBackAndAnotherCheckedExceptionCommits() throws Exception {
        Map<String, String> s = new LinkedHashMap<String, String>();
        s.put("com.example.Rows", PKG + "@Component public class Rows {\n"
                + "    private final DataSource db;\n"
                + "    public Rows(DataSource db) { this.db = db; }\n"
                + "    @PostConstruct public void schema() throws java.io.IOException {\n"
                + "        db.execute(\"CREATE TABLE r (v TEXT)\", null);\n"
                + "    }\n"
                + "    @Transactional public void badStatement() throws java.io.IOException {\n"
                + "        db.execute(\"INSERT INTO r (v) VALUES ('a')\", null);\n"
                + "        db.execute(\"INSERT INTO no_such_table (v) VALUES ('b')\", null);\n"
                + "    }\n"
                + "    @Transactional public void fileFailure() throws java.io.IOException {\n"
                + "        db.execute(\"INSERT INTO r (v) VALUES ('c')\", null);\n"
                + "        throw new java.io.IOException(\"the file was not there\");\n"
                + "    }\n"
                + "    public int count() throws java.io.IOException {\n"
                + "        return ((Number) db.queryOne(\"SELECT COUNT(*) AS n FROM r\", null)"
                + ".get(\"n\")).intValue();\n"
                + "    }\n"
                + "}\n");
        s.put("com.example.Api", PKG
                + "@RestController public class Api {\n"
                + "    private final Rows rows;\n"
                + "    public Api(Rows rows) { this.rows = rows; }\n"
                + "    @GetMapping(\"/bad\") public String bad() throws java.io.IOException {\n"
                + "        try { rows.badStatement(); } catch (DataAccessException e) { }\n"
                + "        return String.valueOf(rows.count());\n"
                + "    }\n"
                + "    @GetMapping(\"/file\") public String file() throws java.io.IOException {\n"
                + "        try { rows.fileFailure(); } catch (java.io.IOException e) { }\n"
                + "        return String.valueOf(rows.count());\n"
                + "    }\n"
                + "}\n");
        File classes = compile(s);
        assertNoErrors(process(classes));
        int port = freePort();
        URLClassLoader loader = new URLClassLoader(new URL[] {classes.toURI().toURL()},
                getClass().getClassLoader());
        Properties settings = new Properties();
        settings.setProperty(Config.SERVER_PORT, String.valueOf(port));
        Backend backend = withApplication(Backend.builder(Config.of(settings, "dev")).quiet()
                .requiresDataSource(), (BackendApplication) loader
                        .loadClass("com.example.BackendWiring").newInstance())
                .start();
        try {
            // As in Spring, where a failed statement is an unchecked
            // DataAccessException: the insert before it is undone.
            assertEquals("a failed statement committed the work before it", "0",
                    http("GET", port, "/bad"));
            // And any other checked exception commits, as Spring's rule says.
            assertEquals("1", http("GET", port, "/file"));
        } finally {
            backend.stop();
        }
    }

    @Test
    public void declarativeIsolationIsWovenAndMethodOverridesClassDefault() throws Exception {
        Map<String, String> sources = new LinkedHashMap<String, String>();
        sources.put("com.example.Isolated", PKG
                + "@Component @Transactional(isolation = Isolation.SERIALIZABLE) public class Isolated {\n"
                + "    public String outer() {\n"
                + "        try { inner(); return \"wrong\"; }\n"
                + "        catch (TransactionException.IllegalState expected) { return \"checked\"; }\n"
                + "    }\n"
                + "    @Transactional(isolation = Isolation.READ_COMMITTED) public void inner() { }\n"
                + "}\n");
        File classes = compile(sources);
        assertNoErrors(process(classes));
        try (URLClassLoader loader = new URLClassLoader(new URL[] {classes.toURI().toURL()},
                getClass().getClassLoader())) {
            Object bean = loader.loadClass("com.example.Isolated").newInstance();
            assertEquals("checked", bean.getClass().getMethod("outer").invoke(bean));
        }
        assertFalse(com.codename1.backend.Transactions.isActive());
    }

    @Test
    public void duplicateToolAndManagedNamesAreBuildErrors() throws Exception {
        Map<String, String> s = new LinkedHashMap<String, String>();
        s.put("com.example.a.Stats", "package com.example.a;\n"
                + "import com.codename1.backend.annotations.*;\n"
                + "@Component @ManagedResource public class Stats {\n"
                + "    @ManagedAttribute public int getN() { return 1; }\n"
                + "    @McpTool(description = \"x\") public String find() { return \"a\"; }\n"
                + "}\n");
        s.put("com.example.b.Stats", "package com.example.b;\n"
                + "import com.codename1.backend.annotations.*;\n"
                + "@Component(\"otherStats\") @ManagedResource public class Stats {\n"
                + "    @ManagedAttribute public int getN() { return 2; }\n"
                + "    @McpTool(description = \"y\") public String find() { return \"b\"; }\n"
                + "}\n");
        ProcessorContext ctx = process(compile(s));
        String errors = String.valueOf(ctx.getErrors());
        assertTrue(errors, errors.contains("Two @McpTool methods are named \"find\""));
        assertTrue(errors, errors.contains("Two @ManagedResource beans are named \"Stats\""));
    }

    @Test
    public void jobsOfSameNamedClassesGetDistinctNames() throws Exception {
        Map<String, String> s = new LinkedHashMap<String, String>();
        for (String pkg : new String[] {"a", "b"}) {
            s.put("com.example." + pkg + ".Cleanup", "package com.example." + pkg + ";\n"
                    + "import com.codename1.backend.annotations.*;\n"
                    + "@Component" + ("b".equals(pkg) ? "(\"cleanupB\")" : "")
                    + " public class Cleanup {\n"
                    + "    @Scheduled(fixedDelay = 1000000, initialDelay = 1000000)\n"
                    + "    public void run() { }\n"
                    + "}\n");
        }
        File classes = compile(s);
        assertNoErrors(process(classes));
        int port = freePort();
        // The entry point goes in the first bean's package.
        URLClassLoader loader = new URLClassLoader(new URL[] {classes.toURI().toURL()},
                getClass().getClassLoader());
        Properties settings = new Properties();
        settings.setProperty(Config.SERVER_PORT, String.valueOf(port));
        Backend backend = withApplication(Backend.builder(Config.of(settings, "dev")).quiet(), (BackendApplication) loader
                        .loadClass("com.example.a.BackendWiring").newInstance())
                .start();
        try {
            String jobs = String.valueOf(BackendAccess.get().applicationOf(backend).getScheduler().describe());
            assertTrue(jobs, jobs.contains("com.example.a.Cleanup.run")
                    && jobs.contains("com.example.b.Cleanup.run"));
            assertTrue(BackendAccess.get().applicationOf(backend).getScheduler()
                    .trigger("com.example.b.Cleanup.run"));
        } finally {
            backend.stop();
        }
    }

    @Test
    public void beansAreDestroyedAfterWhatDependsOnThem() throws Exception {
        Map<String, String> s = new LinkedHashMap<String, String>();
        s.put("com.example.Log", PKG + "public class Log { public static String text = \"\"; }\n");
        // Aaa is found first and Zzz depends on it: Zzz must go first.
        s.put("com.example.Aaa", PKG + "@Component @Scope(\"request\") public class Aaa {\n"
                + "    public void use() { }\n"
                + "    @PreDestroy public void done() { Log.text += \"aaa,\"; }\n"
                + "}\n");
        s.put("com.example.Zzz", PKG + "@Component @Scope(\"request\") public class Zzz {\n"
                + "    @Autowired private Aaa aaa;\n"
                + "    public void use() { aaa.use(); }\n"
                + "    @PreDestroy public void done() { Log.text += \"zzz,\"; }\n"
                + "}\n");
        s.put("com.example.Store", PKG + "@Component public class Store {\n"
                + "    @PreDestroy public void close() { Log.text += \"store,\"; }\n"
                + "}\n");
        s.put("com.example.Report", PKG + "@Component @Lazy public class Report {\n"
                + "    @Autowired private Store store;\n"
                + "    public String make() { return \"r\"; }\n"
                + "    @PreDestroy public void flush() { Log.text += \"report,\"; }\n"
                + "}\n");
        s.put("com.example.Api", PKG
                + "@RestController public class Api {\n"
                + "    @Autowired private Zzz zzz;\n"
                + "    @Autowired private Report report;\n"
                + "    @GetMapping(\"/x\") public String x() { zzz.use(); report.make(); "
                + "return Log.text; }\n"
                + "}\n");
        File classes = compile(s);
        assertNoErrors(process(classes));
        int port = freePort();
        Backend backend = start(classes, port, new Properties());
        try {
            http("GET", port, "/x");
            assertEquals("same-scope beans were destroyed before their dependents",
                    "zzz,aaa,", http("GET", port, "/x"));
        } finally {
            backend.stop();
        }
        Class<?> log = BackendAccess.get().applicationOf(backend).getClass().getClassLoader()
                .loadClass("com.example.Log");
        String text = String.valueOf(log.getField("text").get(null));
        assertTrue("a lazy bean was destroyed after the eager bean it uses: " + text,
                text.endsWith("report,store,"));
    }

    @Test
    public void managedGaugesLeaveWithTheirServer() throws Exception {
        Map<String, String> s = new LinkedHashMap<String, String>();
        s.put("com.example.Stats", PKG + "@Component @ManagedResource(objectName = \"gaugestats\")\n"
                + "public class Stats {\n"
                + "    @ManagedAttribute public int getCount() { return 7; }\n"
                + "}\n");
        File classes = compile(s);
        assertNoErrors(process(classes));
        int port = freePort();
        Backend backend = start(classes, port, new Properties());
        try {
            assertNotNull(com.codename1.backend.metrics.Metrics.get("gaugestats.count"));
        } finally {
            backend.stop();
        }
        assertTrue("a stopped server's managed gauge still reads its destroyed bean",
                com.codename1.backend.metrics.Metrics.get("gaugestats.count") == null);
    }

    @Test
    public void asyncOnARequestBeanOrAScheduledMethodIsABuildError() throws Exception {
        Map<String, String> s = new LinkedHashMap<String, String>();
        s.put("com.example.Visit", PKG + "@Component @Scope(\"request\") public class Visit {\n"
                + "    @Async public void later() { }\n"
                + "}\n");
        s.put("com.example.Jobs", PKG + "@Component public class Jobs {\n"
                + "    @Scheduled(fixedRate = 1000) @Async public void tick() { }\n"
                + "}\n");
        s.put("com.example.Cart", PKG + "@Component @Scope(\"session\") public class Cart {\n"
                + "    @Async public void recount() { }\n"
                + "}\n");
        s.put("com.example.Stats", PKG + "@Component @ManagedResource(objectName = \"cache/main\")\n"
                + "public class Stats {\n"
                + "    @ManagedAttribute public int getN() { return 1; }\n"
                + "}\n");
        ProcessorContext ctx = process(compile(s));
        String errors = String.valueOf(ctx.getErrors());
        // Warnings, as Spring runs them: the task calls the instance itself.
        assertTrue(String.valueOf(warnings), String.valueOf(warnings)
                .contains("is on a @Scope(\"request\") bean"));
        assertTrue(String.valueOf(warnings), String.valueOf(warnings)
                .contains("is on a @Scope(\"session\") bean"));
        assertFalse(errors, errors.contains("is on a @"));
        assertTrue(errors, errors.contains("is a segment of the management URL"));
        assertTrue(errors, errors.contains("is also @Async"));
    }

    @Test
    public void aFieldDependencyIsInitializedBeforeItsUser() throws Exception {
        Map<String, String> s = new LinkedHashMap<String, String>();
        // Aaa is found first and uses Zzz, injected into a field, in its own
        // @PostConstruct: Zzz's must have run by then.
        s.put("com.example.Aaa", PKG + "@Component public class Aaa {\n"
                + "    @Autowired private Zzz zzz;\n"
                + "    public String seen = \"unset\";\n"
                + "    @PostConstruct public void init() { seen = zzz.state(); }\n"
                + "}\n");
        s.put("com.example.Zzz", PKG + "@Component public class Zzz {\n"
                + "    private String state = \"cold\";\n"
                + "    @PostConstruct public void warm() { state = \"warm\"; }\n"
                + "    public String state() { return state; }\n"
                + "}\n");
        s.put("com.example.Api", PKG
                + "@RestController public class Api {\n"
                + "    @Autowired private Aaa aaa;\n"
                + "    @GetMapping(\"/x\") public String x() { return aaa.seen; }\n"
                + "}\n");
        File classes = compile(s);
        assertNoErrors(process(classes));
        int port = freePort();
        Backend backend = start(classes, port, new Properties());
        try {
            assertEquals("a @PostConstruct ran before its field dependency's", "warm",
                    http("GET", port, "/x"));
        } finally {
            backend.stop();
        }
    }

    @Test
    public void aspectsOnInterfacesAreBuildErrors() throws Exception {
        Map<String, String> s = new LinkedHashMap<String, String>();
        s.put("com.example.Ledger", PKG + "public interface Ledger {\n"
                + "    @Transactional default void post() { }\n"
                + "    @Timed void total();\n"
                + "}\n");
        s.put("com.example.Audit", PKG + "@Async public interface Audit {\n"
                + "    void record();\n"
                + "}\n");
        String errors = String.valueOf(process(compile(s)).getErrors());
        assertTrue(errors, errors.contains("@Transactional on com.example.Ledger.post is not "
                + "applied"));
        assertTrue(errors, errors.contains("neither this default method"));
        assertTrue(errors, errors.contains("@Timed on com.example.Ledger.total is not applied"));
        assertTrue(errors, errors.contains("@Async on interface com.example.Audit is not "
                + "applied"));
    }

    @Test
    public void aScheduledFutureIsWarnedAbout() throws Exception {
        Map<String, String> s = new LinkedHashMap<String, String>();
        s.put("com.example.Sync", PKG + "@Component public class Sync {\n"
                + "    @Scheduled(fixedRate = 60000)\n"
                + "    public Future run() { return AsyncResult.of(\"x\"); }\n"
                + "}\n");
        assertNoErrors(process(compile(s)));
        assertTrue(String.valueOf(warnings), String.valueOf(warnings)
                .contains("@Scheduled method com.example.Sync.run returns a Future"));
    }

    @Test
    public void aPrototypeWithJobsIsWarnedAbout() throws Exception {
        Map<String, String> s = new LinkedHashMap<String, String>();
        s.put("com.example.Ticker", PKG + "@Component @Scope(\"prototype\") public class Ticker {\n"
                + "    @Scheduled(fixedRate = 60000) public void tick() { }\n"
                + "}\n");
        // Built, as Spring runs it; but said, since it behaves as a singleton.
        assertNoErrors(process(compile(s)));
        String warned = String.valueOf(warnings);
        assertTrue(warned, warned.contains("ticker (com.example.Ticker) has @Scheduled methods "
                + "but is prototype-scoped"));
    }

    @Test
    public void aClassLevelAsyncReachesOnlyItsOwnMethods() throws Exception {
        // The subclass's @Async weaves only what the subclass declares, so the
        // inherited scheduled method stays synchronous and is valid.
        Map<String, String> s = new LinkedHashMap<String, String>();
        s.put("com.example.Base", PKG + "public class Base {\n"
                + "    @Scheduled(fixedRate = 1000) public void tick() { }\n"
                + "}\n");
        s.put("com.example.Worker", PKG + "@Component @Async public class Worker extends Base {\n"
                + "    public void send() { }\n"
                + "}\n");
        String errors = String.valueOf(process(compile(s)).getErrors());
        assertFalse(errors, errors.contains("is also @Async"));

        // The base class's own @Async does reach it, inherited or not.
        s = new LinkedHashMap<String, String>();
        s.put("com.example.Base", PKG + "@Async public class Base {\n"
                + "    @Scheduled(fixedRate = 1000) public void tick() { }\n"
                + "}\n");
        s.put("com.example.Worker", PKG + "@Component public class Worker extends Base {\n"
                + "}\n");
        errors = String.valueOf(process(compile(s)).getErrors());
        assertTrue(errors, errors.contains("is also @Async"));
    }

    @Test
    public void anAsyncRouteReturningAFutureIsABuildError() throws Exception {
        Map<String, String> s = new LinkedHashMap<String, String>();
        s.put("com.example.Api", PKG + "@RestController public class Api {\n"
                + "    @GetMapping(\"/x\") @Async\n"
                + "    public Future<String> x() { return AsyncResult.of(\"x\"); }\n"
                + "}\n");
        String errors = String.valueOf(process(compile(s)).getErrors());
        assertTrue(errors, errors.contains("com.example.Api.x returns a "
                + "java.util.concurrent.Future"));
        assertTrue(errors, errors.contains("the client would get the pending task"));
    }

    @Test
    public void asyncToolsAndDuplicateParametersAreBuildErrors() throws Exception {
        Map<String, String> s = new LinkedHashMap<String, String>();
        s.put("com.example.Tools", PKG + "@Component public class Tools {\n"
                + "    @McpTool(description = \"a\") @Async\n"
                + "    public Future slow() { return AsyncResult.of(\"x\"); }\n"
                + "    @McpTool(description = \"b\")\n"
                + "    public String pair(@McpParam(\"id\") String a, @McpParam(\"id\") String b) {\n"
                + "        return a + b;\n"
                + "    }\n"
                + "}\n");
        ProcessorContext ctx = process(compile(s));
        String errors = String.valueOf(ctx.getErrors());
        assertTrue(errors, errors.contains("is also @Async"));
        assertTrue(errors, errors.contains("named \"id\" like another"));
    }

    @Test
    public void anEscapedWebSocketPathIsABuildError() throws Exception {
        Map<String, String> s = new LinkedHashMap<String, String>();
        s.put("com.example.Chat", PKG + "@WebSocketMapping(\"/ch%61t\")\n"
                + "public class Chat implements WebSocket {\n"
                + "    public void onOpen(WebSocketSession s) { }\n"
                + "    public void onText(WebSocketSession s, String m) { }\n"
                + "    public void onBinary(WebSocketSession s, byte[] m, int o, int l) { }\n"
                + "}\n");
        ProcessorContext ctx = process(compile(s));
        assertTrue(String.valueOf(ctx.getErrors()), String.valueOf(ctx.getErrors())
                .contains("must not contain a percent escape"));
    }

    @Test
    public void anInheritedScheduledMethodRuns() throws Exception {
        Map<String, String> s = new LinkedHashMap<String, String>();
        s.put("com.example.BaseJob", PKG + "public abstract class BaseJob {\n"
                + "    public static int runs;\n"
                + "    @Scheduled(fixedRate = 20) public void tick() { runs++; }\n"
                + "}\n");
        s.put("com.example.Cleanup", PKG + "@Component public class Cleanup extends BaseJob { }\n");
        File classes = compile(s);
        assertNoErrors(process(classes));
        int port = freePort();
        Backend backend = start(classes, port, new Properties());
        Class<?> base = BackendAccess.get().applicationOf(backend).getClass().getClassLoader()
                .loadClass("com.example.BaseJob");
        try {
            long deadline = System.currentTimeMillis() + 5000;
            while (base.getField("runs").getInt(null) < 2
                    && System.currentTimeMillis() < deadline) {
                Thread.sleep(20);
            }
            assertTrue("an inherited @Scheduled method never ran",
                    base.getField("runs").getInt(null) >= 2);
        } finally {
            backend.stop();
        }
    }

    @Test
    public void aFactoryBuiltBeanKeepsItsScheduledJobs() throws Exception {
        Map<String, String> s = new LinkedHashMap<String, String>();
        s.put("com.example.Ticker", PKG + "public class Ticker {\n"
                + "    public static volatile int runs;\n"
                + "    @Scheduled(fixedRate = 20) public void tick() { runs++; }\n"
                + "}\n");
        s.put("com.example.Setup", PKG + "@Configuration public class Setup {\n"
                + "    @Bean public Ticker ticker() { return new Ticker(); }\n"
                + "}\n");
        File classes = compile(s);
        assertNoErrors(process(classes));
        Backend backend = start(classes, freePort(), new Properties());
        Class<?> ticker = BackendAccess.get().applicationOf(backend).getClass().getClassLoader()
                .loadClass("com.example.Ticker");
        try {
            long deadline = System.currentTimeMillis() + 5000;
            while (ticker.getField("runs").getInt(null) < 2
                    && System.currentTimeMillis() < deadline) {
                Thread.sleep(20);
            }
            assertTrue("a @Bean-built class's @Scheduled method never ran",
                    ticker.getField("runs").getInt(null) >= 2);
        } finally {
            backend.stop();
        }
    }

    @Test
    public void twoBeansOfOneClassScheduleTheirJobsSeparately() throws Exception {
        Map<String, String> s = new LinkedHashMap<String, String>();
        s.put("com.example.Worker", PKG + "public class Worker {\n"
                + "    public static volatile int runs;\n"
                + "    @Scheduled(fixedRate = 20) public void tick() { runs++; }\n"
                + "}\n");
        s.put("com.example.Setup", PKG + "@Configuration public class Setup {\n"
                + "    @Bean public Worker east() { return new Worker(); }\n"
                + "    @Bean public Worker west() { return new Worker(); }\n"
                + "}\n");
        File classes = compile(s);
        assertNoErrors(process(classes));
        // Both started: the same job name twice refused the start.
        Backend backend = start(classes, freePort(), new Properties());
        try {
            String jobs = String.valueOf(BackendAccess.get().applicationOf(backend).getScheduler().describe());
            assertTrue(jobs, jobs.contains("east.tick") && jobs.contains("west.tick"));
        } finally {
            backend.stop();
        }
    }

    @Test
    public void scopedBeansReachedThroughASingletonAreRefusedOffRequest() throws Exception {
        Map<String, String> s = new LinkedHashMap<String, String>();
        s.put("com.example.Visit", PKG + "@Component @Scope(\"request\") public class Visit { }\n");
        s.put("com.example.Helper", PKG + "@Component public class Helper {\n"
                + "    @Autowired private Visit visit;\n"
                + "}\n");
        s.put("com.example.Chat", PKG + "@WebSocketMapping(\"/chat\")\n"
                + "public class Chat implements WebSocket {\n"
                + "    @Autowired private Helper helper;\n"
                + "    public void onOpen(WebSocketSession s) { }\n"
                + "    public void onText(WebSocketSession s, String m) { }\n"
                + "    public void onBinary(WebSocketSession s, byte[] m, int o, int l) { }\n"
                + "}\n");
        s.put("com.example.Nightly", PKG + "@Component public class Nightly {\n"
                + "    public Nightly(Helper helper) { }\n"
                + "    @Scheduled(fixedRate = 60000) public void run() { }\n"
                + "}\n");
        // Warned, not refused: Spring starts this, and the stand-in throws only
        // when it is really used with no request current.
        assertNoErrors(process(compile(s)));
        String warned = String.valueOf(warnings);
        assertTrue(warned, warned.contains("Websocket endpoint chat (com.example.Chat) reaches "
                + "visit (com.example.Visit) through helper (com.example.Helper)"));
        assertTrue(warned, warned.contains("A websocket callback runs outside any HTTP request"));
        assertTrue(warned, warned.contains("nightly (com.example.Nightly) reaches visit"));
        assertTrue(warned, warned.contains("A scheduled job runs outside any HTTP request"));
        // The singleton itself may inject it: it is used from requests.
        s.remove("com.example.Chat");
        s.remove("com.example.Nightly");
        assertNoErrors(process(compile(s)));
        assertFalse(String.valueOf(warnings), String.valueOf(warnings).contains("reaches"));
    }

    @Test
    public void anAsyncBeanReachingAScopedBeanIsWarned() throws Exception {
        Map<String, String> s = new LinkedHashMap<String, String>();
        s.put("com.example.Visit", PKG + "@Component @Scope(\"request\") public class Visit { }\n");
        s.put("com.example.Helper", PKG + "@Component public class Helper {\n"
                + "    @Autowired private Visit visit;\n"
                + "}\n");
        s.put("com.example.Mailer", PKG + "@Component public class Mailer {\n"
                + "    @Autowired private Helper helper;\n"
                + "    @Async public void send() { }\n"
                + "}\n");
        // Warned, as Spring starts it and fails only on a use off the request.
        assertNoErrors(process(compile(s)));
        String warned = String.valueOf(warnings);
        assertTrue(warned, warned.contains("Bean with @Async methods mailer (com.example.Mailer) "
                + "reaches visit (com.example.Visit) through helper (com.example.Helper)"));
    }

    /// Spring's container caps a websocket message at its buffer size; the
    /// mapping's maxMessageBytes reaches the registration. A conditional
    /// endpoint whose property is off is not registered at all, which is what
    /// a Spring WebSocketConfigurer behind @ConditionalOnProperty gave.
    @Test
    public void aWebSocketMappingCarriesItsLimitAndItsCondition() throws Exception {
        Map<String, String> s = new LinkedHashMap<String, String>();
        s.put("com.example.Chat", PKG + "@WebSocketMapping(value = \"/chat\", maxMessageBytes = 8192)\n"
                + "@ConditionalOnProperty(name = \"chat.enabled\", matchIfMissing = true)\n"
                + "public class Chat implements WebSocket {\n"
                + "    public void onOpen(WebSocketSession s) { }\n"
                + "    public void onText(WebSocketSession s, String m) { }\n"
                + "    public void onBinary(WebSocketSession s, byte[] m, int o, int l) { }\n"
                + "}\n");
        s.put("com.example.Feed", PKG + "@WebSocketMapping(\"/feed\")\n"
                + "public class Feed implements WebSocket {\n"
                + "    public void onOpen(WebSocketSession s) { }\n"
                + "    public void onText(WebSocketSession s, String m) { }\n"
                + "    public void onBinary(WebSocketSession s, byte[] m, int o, int l) { }\n"
                + "}\n");
        File classes = compile(s);
        RestControllerAnnotationProcessor proc = new RestControllerAnnotationProcessor();
        assertNoErrors(process(classes, proc));
        String wiring = proc.generateWiring("com.example");
        assertTrue(wiring, wiring.contains("registry.route(\"/chat\", ") && wiring.contains(", 8192L);"));
        assertTrue(wiring, java.util.regex.Pattern.compile("registry\\.route\\(\"/feed\", [^,;]+\\);")
                .matcher(wiring).find());
        // The condition switches the endpoint off: the upgrade finds no route.
        for (String enabled : new String[] {"true", "false"}) {
            Properties p = new Properties();
            p.setProperty("chat.enabled", enabled);
            int port = freePort();
            Backend b = start(classes, port, p);
            try {
                java.net.Socket sock = new java.net.Socket("127.0.0.1", port);
                try {
                    sock.getOutputStream().write(("GET /chat HTTP/1.1\r\nHost: x\r\nUpgrade: websocket\r\n"
                            + "Connection: Upgrade\r\nSec-WebSocket-Version: 13\r\n"
                            + "Sec-WebSocket-Key: dGhlIHNhbXBsZSBub25jZQ==\r\n\r\n").getBytes("US-ASCII"));
                    String status = new java.io.BufferedReader(new java.io.InputStreamReader(
                            sock.getInputStream(), "US-ASCII")).readLine();
                    assertEquals(enabled + ": " + status, "true".equals(enabled),
                            status.startsWith("HTTP/1.1 101"));
                } finally {
                    sock.close();
                }
            } finally {
                b.stop();
            }
        }
        s.put("com.example.Feed", s.get("com.example.Feed").replace("(\"/feed\")",
                "(value = \"/feed\", maxMessageBytes = -1)"));
        String errors = String.valueOf(process(compile(s)).getErrors());
        assertTrue(errors, errors.contains("maxMessageBytes must be positive"));
    }

    /// Spring's view controller `/console/` -> `forward:/console/index.html`:
    /// a `forward:` view answers with what the application serves at the
    /// target -- a static file or a route -- on the same request.
    @Test
    public void aForwardViewServesTheTargetOnTheSameRequest() throws Exception {
        Map<String, String> s = new LinkedHashMap<String, String>();
        s.put("com.example.Pages", PKG + "@Controller public class Pages {\n"
                + "    @GetMapping(\"/console/\") public String console() { return \"forward:/console/index.html\"; }\n"
                + "    @GetMapping(\"/alias\") public String alias() { return \"forward:/api/who\"; }\n"
                + "    @GetMapping(\"/loop\") public String loop() { return \"forward:/loop\"; }\n"
                + "    @GetMapping(\"/gone\") public String gone() { return \"forward:/nothing-here\"; }\n"
                + "}\n");
        s.put("com.example.Api", PKG + "@RestController public class Api {\n"
                + "    @GetMapping(\"/api/who\") public String who(HttpServer.Request r, @RequestParam(value = \"q\", required = false) String q) {\n"
                + "        return r.getAttribute(com.codename1.backend.web.RequestDispatcher.FORWARD_REQUEST_URI) + \" \" + q;\n"
                + "    }\n"
                + "}\n");
        File classes = compile(s);
        assertNoErrors(process(classes));
        File root = java.nio.file.Files.createTempDirectory("fwd").toFile();
        assertTrue(new File(root, "console").mkdirs());
        java.nio.file.Files.write(new File(root, "console/index.html").toPath(), "<h1>console</h1>".getBytes("UTF-8"));
        Properties p = new Properties();
        p.setProperty("cn1.static.root", root.getAbsolutePath());
        p.setProperty("cn1.static.prefix", "/");
        int port = freePort();
        Backend backend = start(classes, port, p);
        try {
            HttpURLConnection c = (HttpURLConnection) new URL("http://127.0.0.1:" + port + "/console/").openConnection();
            assertEquals(200, c.getResponseCode());
            assertTrue(c.getContentType(), c.getContentType().startsWith("text/html"));
            assertEquals("<h1>console</h1>", new String(readAll(c.getInputStream()), "UTF-8"));
            assertEquals("/alias 7", http("GET", port, "/alias?q=7"));
            HttpURLConnection loop = (HttpURLConnection) new URL("http://127.0.0.1:" + port + "/loop").openConnection();
            assertEquals(500, loop.getResponseCode());
            HttpURLConnection gone = (HttpURLConnection) new URL("http://127.0.0.1:" + port + "/gone").openConnection();
            assertEquals(404, gone.getResponseCode());
        } finally {
            backend.stop();
        }
    }

    /// @RequestBodyLimit refuses a larger body from the head -- before a
    /// 100 Continue invites it, and a chunked one as it passes the limit --
    /// where Spring's handler bounded its own read with readNBytes(LIMIT + 1).
    @Test
    public void aRouteBodyLimitRefusesALargerBodyBeforeReadingIt() throws Exception {
        Map<String, String> s = new LinkedHashMap<String, String>();
        s.put("com.example.Sign", PKG + "@RestController @RequestBodyLimit(32) public class Sign {\n"
                + "    @PostMapping(\"/sign\") public String sign(@RequestBody String b) { return \"ok\" + b.length(); }\n"
                + "    @PostMapping(\"/tiny\") @RequestBodyLimit(4) public String tiny(@RequestBody String b) { return \"ok\" + b.length(); }\n"
                + "}\n");
        s.put("com.example.Open", PKG + "@RestController public class Open {\n"
                + "    @PostMapping(\"/open\") public String open(@RequestBody String b) { return \"ok\" + b.length(); }\n"
                + "}\n");
        File classes = compile(s);
        assertNoErrors(process(classes));
        int port = freePort();
        Backend backend = start(classes, port, new Properties());
        try {
            String at = new String(new char[32]).replace('\0', 'a');
            String over = at + "a";
            assertEquals("HTTP/1.1 200", raw(port, "/sign", at, null).substring(0, 12));
            assertEquals("HTTP/1.1 413", raw(port, "/sign", over, null).substring(0, 12));
            assertEquals("HTTP/1.1 413", raw(port, "/tiny", "abcde", null).substring(0, 12));
            assertEquals("HTTP/1.1 200", raw(port, "/tiny", "abcd", null).substring(0, 12));
            assertEquals("HTTP/1.1 200", raw(port, "/open", over + over, null).substring(0, 12));
            // Expect: 100-continue is answered with the 413, never the invitation.
            assertEquals("HTTP/1.1 413", raw(port, "/sign", over, "Expect: 100-continue\r\n").substring(0, 12));
            // Chunked: no length up front, refused once it passes the limit.
            assertEquals("HTTP/1.1 413", raw(port, "/sign", over, "chunk size").substring(0, 12));
            assertEquals("HTTP/1.1 200", raw(port, "/sign", at, "chunked").substring(0, 12));
        } finally {
            backend.stop();
        }
        s.put("com.example.Open", PKG + "@RestController public class Open {\n"
                + "    @PostMapping(\"/open\") @RequestBodyLimit(-1) public String open(@RequestBody String b) { return b; }\n"
                + "}\n");
        String errors = String.valueOf(process(compile(s)).getErrors());
        assertTrue(errors, errors.contains("@RequestBodyLimit must be 0 or more bytes"));
    }

    /// The same limit over HTTP/2 (h2c with prior knowledge, which the local
    /// runtime serves): the body arrives under the server's own limits and the
    /// route's refuses it with the same 413.
    @Test
    public void aRouteBodyLimitHoldsOverHttp2() throws Exception {
        Map<String, String> s = new LinkedHashMap<String, String>();
        s.put("com.example.Sign", PKG + "@RestController public class Sign {\n"
                + "    @PostMapping(\"/sign\") @RequestBodyLimit(32) public String sign(@RequestBody String b) { return \"ok\" + b.length(); }\n"
                + "    @PostMapping(\"/open\") public String open(@RequestBody String b) { return \"ok\" + b.length(); }\n"
                + "}\n");
        File classes = compile(s);
        assertNoErrors(process(classes));
        int port = freePort();
        Backend backend = start(classes, port, new Properties());
        try {
            String at = new String(new char[32]).replace('\0', 'a');
            assertEquals("200", h2cPost(port, "/sign", at));
            assertEquals("413", h2cPost(port, "/sign", at + "a"));
            assertEquals("200", h2cPost(port, "/open", at + at));
        } finally {
            backend.stop();
        }
    }

    /// One h2c POST with prior knowledge; answers the response's :status.
    private static String h2cPost(int port, String path, String body) throws Exception {
        java.net.Socket sock = new java.net.Socket("127.0.0.1", port);
        try {
            sock.setSoTimeout(5000);
            java.io.DataOutputStream out = new java.io.DataOutputStream(sock.getOutputStream());
            java.io.DataInputStream in = new java.io.DataInputStream(sock.getInputStream());
            byte[] data = body.getBytes("UTF-8");
            out.write("PRI * HTTP/2.0\r\n\r\nSM\r\n\r\n".getBytes("US-ASCII"));
            h2Frame(out, 4, 0, 0, new byte[0]);
            byte[] block = new com.codename1.backend.h2.Hpack.Encoder().encode(java.util.Arrays.asList(
                    ":method", "POST", ":scheme", "http", ":path", path, ":authority", "x",
                    "content-type", "text/plain", "content-length", String.valueOf(data.length)));
            h2Frame(out, 1, 0x4, 1, block);
            h2Frame(out, 0, 0x1, 1, data);
            out.flush();
            com.codename1.backend.h2.Hpack.Decoder decoder =
                    new com.codename1.backend.h2.Hpack.Decoder(4096, 65536);
            while (true) {
                int length = (in.readUnsignedByte() << 16) | (in.readUnsignedByte() << 8) | in.readUnsignedByte();
                int type = in.readUnsignedByte();
                int flags = in.readUnsignedByte();
                int stream = in.readInt() & 0x7fffffff;
                byte[] payload = new byte[length];
                in.readFully(payload);
                if (type == 4 && (flags & 0x1) == 0) {
                    h2Frame(out, 4, 0x1, 0, new byte[0]);
                    out.flush();
                } else if (type == 1 && stream == 1) {
                    List<String> headers = decoder.decode(payload, 0, payload.length);
                    for (int i = 0; i + 1 < headers.size(); i += 2) {
                        if (":status".equals(headers.get(i))) {
                            return headers.get(i + 1);
                        }
                    }
                    return "no :status in " + headers;
                } else if (type == 7) {
                    return "GOAWAY";
                }
            }
        } finally {
            sock.close();
        }
    }

    private static void h2Frame(java.io.DataOutputStream out, int type, int flags, int stream,
            byte[] payload) throws java.io.IOException {
        out.write(payload.length >>> 16);
        out.write(payload.length >>> 8);
        out.write(payload.length);
        out.write(type);
        out.write(flags);
        out.writeInt(stream);
        out.write(payload);
    }

    /// One POST over a raw socket; `extra` is a header block, or "chunked" to
    /// send the body as one chunk, or "chunk size" for no more than that chunk's size. Answers the status line and what follows,
    /// with only the head written first when the request expects a 100.
    private static String raw(int port, String path, String body, String extra) throws Exception {
        java.net.Socket sock = new java.net.Socket("127.0.0.1", port);
        try {
            sock.setSoTimeout(5000);
            byte[] bytes = body.getBytes("UTF-8");
            boolean sizeOnly = "chunk size".equals(extra);
            boolean chunked = sizeOnly || "chunked".equals(extra);
            StringBuilder head = new StringBuilder("POST " + path + " HTTP/1.1\r\nHost: x\r\n"
                    + "Content-Type: text/plain\r\nConnection: close\r\n");
            head.append(chunked ? "Transfer-Encoding: chunked\r\n" : "Content-Length: " + bytes.length + "\r\n");
            if (extra != null && !chunked) {
                head.append(extra);
            }
            head.append("\r\n");
            java.io.OutputStream out = sock.getOutputStream();
            out.write(head.toString().getBytes("US-ASCII"));
            out.flush();
            java.io.InputStream in = sock.getInputStream();
            if (extra != null && extra.startsWith("Expect")) {
                // The server's answer to the head alone.
                byte[] status = new byte[12];
                new java.io.DataInputStream(in).readFully(status);
                return new String(status, "US-ASCII");
            }
            if (chunked) {
                out.write((Integer.toHexString(bytes.length) + "\r\n").getBytes("US-ASCII"));
                // A chunk that is too large is refused for its size. Were it sent as well, the server
                // would close on bytes it has not read, and that reset can overtake the answer.
                if (!sizeOnly) {
                    out.write(bytes);
                    out.write("\r\n0\r\n\r\n".getBytes("US-ASCII"));
                }
            } else {
                out.write(bytes);
            }
            out.flush();
            return new String(readAll(in), "US-ASCII");
        } finally {
            sock.close();
        }
    }

    @Test
    public void oneExecutorNameWithTwoThreadKindsIsRefused() throws Exception {
        Map<String, String> s = new LinkedHashMap<String, String>();
        s.put("com.example.Reports", PKG + "@Component public class Reports {\n"
                + "    @Async(value = \"reports\", thread = ThreadKind.PLATFORM) public void db() { }\n"
                + "    @Async(value = \"reports\", thread = ThreadKind.VIRTUAL) public void cpu() { }\n"
                + "}\n");
        String errors = String.valueOf(process(compile(s)).getErrors());
        assertTrue(errors, errors.contains("Executor \"reports\" is asked for"));
        s.put("com.example.Reports", PKG + "@Component public class Reports {\n"
                + "    @Async(value = \"reports\", thread = ThreadKind.PLATFORM) public void db() { }\n"
                + "    @Async(value = \"reports\", thread = ThreadKind.AUTO) public void any() { }\n"
                + "}\n");
        assertNoErrors(process(compile(s)));
    }

    @Test
    public void aScopedBeanInheritingAnAsyncMethodIsWarned() throws Exception {
        Map<String, String> s = new LinkedHashMap<String, String>();
        s.put("com.example.Worker", PKG + "public abstract class Worker {\n"
                + "    @Async public void later() { }\n"
                + "}\n");
        s.put("com.example.Visit", PKG + "@Component @Scope(\"request\") public class Visit "
                + "extends Worker { }\n");
        assertNoErrors(process(compile(s)));
        String warned = String.valueOf(warnings);
        assertTrue(warned, warned.contains("@Async method com.example.Visit.later is on a "
                + "@Scope(\"request\") bean"));
    }

    @Test
    public void aScopedConfigurationCannotBuildASingleton() throws Exception {
        Map<String, String> s = new LinkedHashMap<String, String>();
        s.put("com.example.PerRequest", PKG + "@Configuration @Scope(\"request\") public class PerRequest {\n"
                + "    @Bean public StringBuilder buffer() { return new StringBuilder(); }\n"
                + "}\n");
        String errors = String.valueOf(process(compile(s)).getErrors());
        assertTrue(errors, errors.contains("@Bean method com.example.PerRequest.buffer builds a "
                + "singleton bean"));
        s.put("com.example.PerRequest", PKG + "@Configuration @Scope(\"request\") public class PerRequest {\n"
                + "    @Bean public static StringBuilder buffer() { return new StringBuilder(); }\n"
                + "}\n");
        assertNoErrors(process(compile(s)));
    }

    @Test
    public void aConditionalPrimaryFallsBackToTheActiveAlternative() throws Exception {
        Map<String, String> s = new LinkedHashMap<String, String>();
        s.put("com.example.Greeter", PKG + "public interface Greeter { String greet(); }\n");
        s.put("com.example.ProdGreeter", PKG + "@Component @Primary @Profile(\"prod\") "
                + "public class ProdGreeter implements Greeter {\n"
                + "    public String greet() { return \"prod\"; }\n"
                + "}\n");
        s.put("com.example.DevGreeter", PKG + "@Component @Profile(\"dev\") "
                + "public class DevGreeter implements Greeter {\n"
                + "    public String greet() { return \"dev\"; }\n"
                + "}\n");
        s.put("com.example.Api", PKG + "@RestController public class Api {\n"
                + "    private final Greeter greeter;\n"
                + "    public Api(Greeter greeter) { this.greeter = greeter; }\n"
                + "    @GetMapping(\"/who\") public String who() { return greeter.greet(); }\n"
                + "}\n");
        File classes = compile(s);
        assertNoErrors(process(classes));
        int port = freePort();
        Backend backend = start(classes, port, new Properties());   // the dev profile
        try {
            String answer = http("GET", port, "/who");
            assertTrue(answer, answer.contains("dev"));
        } finally {
            backend.stop();
        }
    }

    @Test
    public void aPrototypeControllerIsBuiltOnce() throws Exception {
        Map<String, String> s = new LinkedHashMap<String, String>();
        s.put("com.example.Api", PKG + "@RestController @Scope(\"prototype\") public class Api {\n"
                + "    public static final AtomicInteger BUILT = new AtomicInteger();\n"
                + "    public Api() { BUILT.incrementAndGet(); }\n"
                + "    @GetMapping(\"/x\") public String x() { return \"x\"; }\n"
                + "}\n");
        File classes = compile(s);
        assertNoErrors(process(classes));
        Backend backend = start(classes, freePort(), new Properties());
        try {
            Class<?> api = BackendAccess.get().applicationOf(backend).getClass().getClassLoader()
                    .loadClass("com.example.Api");
            assertEquals("the router's controller was built twice, one discarded", 1,
                    ((java.util.concurrent.atomic.AtomicInteger) api.getField("BUILT").get(null))
                            .get());
        } finally {
            backend.stop();
        }
    }

    @Test
    public void aFactoryReturningNullStopsTheStart() throws Exception {
        Map<String, String> s = new LinkedHashMap<String, String>();
        s.put("com.example.Setup", PKG + "@Configuration public class Setup {\n"
                + "    @Bean public StringBuilder buffer() { return null; }\n"
                + "}\n");
        s.put("com.example.Api", PKG + "@RestController public class Api {\n"
                + "    public Api(StringBuilder buffer) { }\n"
                + "    @GetMapping(\"/x\") public String x() { return \"x\"; }\n"
                + "}\n");
        File classes = compile(s);
        assertNoErrors(process(classes));
        try {
            start(classes, freePort(), new Properties()).stop();
            fail("a @Bean method that returned null let the server start");
        } catch (Exception expected) {
            String all = String.valueOf(expected);
            for (Throwable t = expected.getCause(); t != null; t = t.getCause()) {
                all += " / " + t;
            }
            assertTrue(all, all.contains("@Bean com.example.Setup.buffer returned null"));
        }
    }

    @Test
    public void sessionBeansAndSocketsCannotHoldRequestState() throws Exception {
        Map<String, String> s = new LinkedHashMap<String, String>();
        s.put("com.example.Cart", PKG + "@Component @Scope(\"session\") public class Cart {\n"
                + "    @Autowired private HttpSession session;\n"
                + "}\n");
        s.put("com.example.Visit", PKG + "@Component @Scope(\"request\") public class Visit { }\n");
        s.put("com.example.Chat", PKG + "@WebSocketMapping(\"/chat\")\n"
                + "public class Chat implements WebSocket {\n"
                + "    @Autowired private Visit visit;\n"
                + "    public void onOpen(WebSocketSession s) { }\n"
                + "    public void onText(WebSocketSession s, String m) { }\n"
                + "    public void onBinary(WebSocketSession s, byte[] m, int o, int l) { }\n"
                + "}\n");
        ProcessorContext ctx = process(compile(s));
        String errors = String.valueOf(ctx.getErrors());
        assertTrue(errors, errors.contains("a session bean outlives the request"));
        assertTrue(String.valueOf(warnings), String.valueOf(warnings)
                .contains("A websocket callback runs outside any HTTP request"));
    }

    @Test
    public void everyScopeAndBindingWorksAtRunTime() throws Exception {
        Map<String, String> s = new LinkedHashMap<String, String>();
        s.put("com.example.Handler", PKG + "public interface Handler { String name(); }\n");
        s.put("com.example.AHandler", PKG + "@Component public class AHandler implements Handler "
                + "{ public String name() { return \"a\"; } }\n");
        s.put("com.example.BHandler", PKG + "@Component(\"special\") public class BHandler "
                + "implements Handler { public String name() { return \"b\"; } }\n");
        s.put("com.example.Ticket", PKG + "@Component @Scope(\"prototype\") public class Ticket {\n"
                + "    private static int made;\n"
                + "    private final int number = ++made;\n"
                + "    public int number() { return number; }\n"
                + "}\n");
        // The expensive part is @PostConstruct, which is the contract: the
        // generated stand-in extends the class and so runs its constructor once
        // at start-up, but only the real instance -- built on first use -- is
        // initialized.
        s.put("com.example.Expensive", PKG + "@Component @Lazy public class Expensive {\n"
                + "    public static int built;\n"
                + "    @PostConstruct void warm() { built++; }\n"
                + "    public String hello() { return \"lazy\"; }\n"
                + "}\n");
        s.put("com.example.Cart", PKG + "@Component @Scope(\"session\") public class Cart {\n"
                + "    private int items;\n"
                + "    public int add() { return ++items; }\n"
                + "}\n");
        s.put("com.example.Limits", PKG + "@Component @ConfigurationProperties(\"limits\")\n"
                + "public class Limits {\n"
                + "    private int maxSize = 5;\n"
                + "    private String label = \"none\";\n"
                + "    public void setMaxSize(int v) { maxSize = v; }\n"
                + "    public void setLabel(String v) { label = v; }\n"
                + "    public String describe() { return label + \"/\" + maxSize; }\n"
                + "}\n");
        s.put("com.example.Clients", PKG + "@Configuration public class Clients {\n"
                + "    @Bean public StringBuilder greeting(@Value(\"${greeting:hi}\") String g) {\n"
                + "        return new StringBuilder(g);\n"
                + "    }\n"
                + "}\n");
        s.put("com.example.Beta", PKG + "@Component @ConditionalOnProperty(\"feature.beta\")\n"
                + "public class Beta { }\n");
        s.put("com.example.Api", PKG
                + "@RestController public class Api {\n"
                + "    @Autowired private List<Handler> handlers;\n"
                + "    @Autowired @Qualifier(\"special\") private Handler special;\n"
                + "    @Autowired private Ticket first;\n"
                + "    @Autowired private Ticket second;\n"
                + "    @Autowired private Expensive expensive;\n"
                + "    @Autowired private Cart cart;\n"
                + "    @Autowired private Limits limits;\n"
                + "    @Autowired private StringBuilder greeting;\n"
                + "    @Autowired(required = false) private Beta beta;\n"
                + "    @GetMapping(\"/handlers\") public String handlers() {\n"
                + "        String out = \"\";\n"
                + "        for (Handler h : handlers) { out += h.name(); }\n"
                + "        return out + \"|\" + special.name();\n"
                + "    }\n"
                + "    @GetMapping(\"/tickets\") public String tickets() {\n"
                + "        return first.number() + \",\" + second.number();\n"
                + "    }\n"
                + "    @GetMapping(\"/lazy\") public String lazy() {\n"
                + "        int before = Expensive.built;\n"
                + "        return before + \":\" + expensive.hello() + \":\" + Expensive.built;\n"
                + "    }\n"
                + "    @GetMapping(\"/cart\") public String cart() { return String.valueOf(cart.add()); }\n"
                + "    @GetMapping(\"/config\") public String config() {\n"
                + "        return limits.describe() + \"|\" + greeting + \"|\" + (beta != null);\n"
                + "    }\n"
                + "}\n");
        File classes = compile(s);
        assertNoErrors(process(classes));
        int port = freePort();
        Properties settings = new Properties();
        settings.setProperty("limits.max-size", "9");
        settings.setProperty("limits.label", "gold");
        settings.setProperty("greeting", "hey");
        Backend backend = start(classes, port, settings);
        try {
            assertEquals("ab|b", http("GET", port, "/handlers"));
            String[] tickets = http("GET", port, "/tickets").split(",");
            assertNotEquals("a prototype was shared between two injection points",
                    tickets[0], tickets[1]);
            assertEquals("a lazy bean was built before its first use", "0:lazy:1",
                    http("GET", port, "/lazy"));
            assertEquals("gold/9|hey|false", http("GET", port, "/config"));
            // One cart per session: the same cookie keeps adding to one cart.
            HttpURLConnection first = (HttpURLConnection) new URL("http://127.0.0.1:" + port
                    + "/cart").openConnection();
            assertEquals("1", read(first));
            String cookie = first.getHeaderField("Set-Cookie");
            assertTrue("a session-scoped bean did not start a session", cookie != null);
            String pair = cookie.substring(0, cookie.indexOf(';'));
            HttpURLConnection again = (HttpURLConnection) new URL("http://127.0.0.1:" + port
                    + "/cart").openConnection();
            again.setRequestProperty("Cookie", pair);
            assertEquals("2", read(again));
            assertEquals("a new client shared another's session bean", "1",
                    http("GET", port, "/cart"));
        } finally {
            backend.stop();
        }
    }

    @Test
    public void theCronCompilerAgreesWithTheRuntimeParser() throws Exception {
        String[] expressions = {"0 0 * * * *", "*/15 * * * * *", "0 30 9-17 * * MON-FRI",
                "0 0 0 1 JAN,JUL ?", "5,10,15 1/5 0-23/2 L * *", "@daily", "@hourly",
                "0 0 12 ? * SUN", "0 0 0 * * 7"};
        for (String e : expressions) {
            CronCompiler built = CronCompiler.compile(e);
            com.codename1.impl.backend.CronSchedule runtime =
                    com.codename1.impl.backend.CronSchedule.parse(e, "UTC");
            com.codename1.impl.backend.CronSchedule fromMasks = new com.codename1.impl.backend.CronSchedule(
                    built.seconds, built.minutes, built.hours, built.daysOfMonth, built.months,
                    built.daysOfWeek, built.lastDayOfMonth, "UTC", e);
            long t = 1767225600000L; // 2026-01-01T00:00:00Z
            for (int i = 0; i < 20; i++) {
                long a = runtime.next(t);
                long b = fromMasks.next(t);
                assertEquals("the build and the runtime disagree about " + e, a, b);
                t = a;
            }
        }
    }

    @Test
    public void orderDecidesWhereABeanStandsInAnInjectedList() throws Exception {
        Map<String, String> s = new LinkedHashMap<String, String>();
        s.put("com.example.Step", PKG + "public interface Step { String name(); }\n");
        // Declared against the order asked for: without @Order a list follows the
        // order the build found the beans in, which is this one.
        s.put("com.example.Alpha", PKG + "@Component @Order(30)\n"
                + "public class Alpha implements Step { public String name() { return \"alpha\"; } }\n");
        s.put("com.example.Beta", PKG + "@Component\n"
                + "public class Beta implements Step { public String name() { return \"beta\"; } }\n");
        s.put("com.example.Gamma", PKG + "@Component @Order(-1)\n"
                + "public class Gamma implements Step { public String name() { return \"gamma\"; } }\n");
        s.put("com.example.Delta", PKG + "@Component\n"
                + "public class Delta implements Step { public String name() { return \"delta\"; } }\n");
        s.put("com.example.Steps", PKG + "@Configuration public class Steps {\n"
                + "    @Bean @Order(5) public Step made() {\n"
                + "        return new Step() { public String name() { return \"made\"; } };\n"
                + "    }\n"
                + "}\n");
        s.put("com.example.Api", PKG
                + "@RestController public class Api {\n"
                + "    private final List<Step> steps;\n"
                + "    public Api(List<Step> steps) { this.steps = steps; }\n"
                + "    @GetMapping(\"/steps\") public String steps() {\n"
                + "        StringBuilder sb = new StringBuilder();\n"
                + "        for (Step step : steps) { sb.append(step.name()).append(' '); }\n"
                + "        return sb.toString().trim();\n"
                + "    }\n"
                + "}\n");
        File classes = compile(s);
        assertNoErrors(process(classes));
        int port = freePort();
        Backend backend = start(classes, port, new Properties());
        try {
            // Lowest value first; the two without one come last, as they were found.
            assertEquals("gamma made alpha beta delta", http("GET", port, "/steps"));
        } finally {
            backend.stop();
        }
    }

    private static final String SECURED = PKG
            + "import com.codename1.backend.security.*;\n"
            + "import com.codename1.backend.security.core.userdetails.*;\n"
            + "import com.codename1.backend.security.crypto.*;\n";

    private static Map<String, String> secured() {
        Map<String, String> s = new LinkedHashMap<String, String>();
        s.put("com.example.SecurityConfig", SECURED
                + "@Configuration public class SecurityConfig {\n"
                // Declared against their order: the catch-all first.
                + "    @Bean @Order(2) public SecurityFilterChain pagesChain(HttpSecurity http) {\n"
                + "        http.authorizeHttpRequests(auth -> auth.anyRequest().permitAll())\n"
                + "            .csrf(csrf -> csrf.ignoringRequestMatchers(\"/open/**\"));\n"
                + "        return http.build();\n"
                + "    }\n"
                + "    @Bean @Order(1) public SecurityFilterChain apiChain(HttpSecurity http) {\n"
                + "        http.securityMatcher(\"/api/**\")\n"
                + "            .authorizeHttpRequests(auth -> auth.anyRequest().authenticated())\n"
                + "            .httpBasic(Customizer.withDefaults())\n"
                + "            .csrf(csrf -> csrf.disable());\n"
                + "        return http.build();\n"
                + "    }\n"
                + "    @Bean public PasswordEncoder encoder() { return new BCryptPasswordEncoder(4); }\n"
                + "    @Bean public UserDetailsService users(PasswordEncoder encoder) {\n"
                + "        return new InMemoryUserDetailsManager(User.withUsername(\"ada\")\n"
                + "                .password(encoder.encode(\"ada-pw\")).roles(\"USER\").build());\n"
                + "    }\n"
                + "}\n");
        s.put("com.example.Api", SECURED
                + "@RestController public class Api {\n"
                + "    @GetMapping(\"/api/me\") public String me(Authentication who) {\n"
                + "        return who == null ? \"nobody\" : who.getName();\n"
                + "    }\n"
                + "    @GetMapping(\"/api/user\") public String user(\n"
                + "            @AuthenticationPrincipal UserDetails user,\n"
                + "            @RequestParam(value = \"x\", defaultValue = \"-\") String x) {\n"
                + "        return (user == null ? \"none\" : user.getUsername() + user.getAuthorities()) + x;\n"
                + "    }\n"
                // The principal is a User: declared as another type it is null,
                // not a failed cast.
                + "    @GetMapping(\"/api/odd\") public String odd(@AuthenticationPrincipal Integer n,\n"
                + "            @AuthenticationPrincipal User user) {\n"
                + "        return n + \" \" + (user == null ? \"none\" : user.getUsername());\n"
                + "    }\n"
                + "    @GetMapping(\"/open/who\") public String who(Authentication who,\n"
                + "            @AuthenticationPrincipal UserDetails user,\n"
                + "            @AuthenticationPrincipal String name) {\n"
                + "        return who + \" \" + user + \" \" + name;\n"
                + "    }\n"
                + "    @GetMapping(\"/open/csrf\") public String csrf(CsrfToken token) {\n"
                + "        return token.getHeaderName() + \" \" + token.getParameterName() + \" \"\n"
                + "                + (token.getToken().length() > 40);\n"
                + "    }\n"
                + "}\n");
        return s;
    }

    private static String call(int port, String path, String user, String password)
            throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL("http://127.0.0.1:" + port + path)
                .openConnection();
        if (user != null) {
            c.setRequestProperty("Authorization", "Basic " + com.codename1.backend.Base64.encode(
                    (user + ":" + password).getBytes("UTF-8")));
        }
        return read(c);
    }

    @Test
    public void aSecurityFilterChainBeanLinksTheLayerAndGuardsTheRoutes() throws Exception {
        File classes = compile(secured());
        RestControllerAnnotationProcessor proc = new RestControllerAnnotationProcessor();
        proc.setDevTools(false);
        assertNoErrors(process(classes, proc));
        String bootstrap = proc.generateBootstrap("com.example");
        assertTrue("a chain bean did not link the security layer:\n" + bootstrap,
                bootstrap.contains("        cn1Access.security(cn1Builder);\n"));
        String wiring = proc.generateWiring("com.example");
        // Each chain method gets its own HttpSecurity, handed the beans it picks
        // its user store and encoder from.
        assertEquals(wiring, 2, wiring.split("SecuritySupport\\.http\\(config, new Object\\[\\] \\{"
                + "b_encoder, b_users\\}, new String\\[\\] \\{\"encoder\", \"users\"\\}, "
                + "new boolean\\[\\] \\{false, false\\}\\)", -1).length - 1);
        assertTrue(wiring, wiring.contains("environment.registerSecurityFilterChain(b_pagesChain, 2);"));
        assertTrue(wiring, wiring.contains("environment.registerSecurityFilterChain(b_apiChain, 1);"));

        URLClassLoader loader = new URLClassLoader(new URL[] {classes.toURI().toURL()},
                getClass().getClassLoader());
        BackendApplication app = (BackendApplication) loader
                .loadClass("com.example.BackendWiring").newInstance();
        int port = freePort();
        Properties settings = new Properties();
        settings.setProperty(Config.SERVER_PORT, String.valueOf(port));
        Backend.Builder builder = withApplication(Backend.builder(Config.of(settings, "dev")).quiet(), app);
        // What the generated main does.
        BackendAccess.get().security(builder);
        Backend backend = builder.start();
        try {
            // @Order(1) is asked first although it was declared second: /api is
            // its, and needs credentials.
            assertEquals("HTTP 401: Unauthorized", call(port, "/api/me", null, null));
            assertEquals("HTTP 401: Unauthorized", call(port, "/api/me", "ada", "wrong"));
            assertEquals("ada", call(port, "/api/me", "ada", "ada-pw"));
            assertEquals("ada[ROLE_USER]-", call(port, "/api/user", "ada", "ada-pw"));
            assertEquals("ada[ROLE_USER]7", call(port, "/api/user?x=7", "ada", "ada-pw"));
            assertEquals("null ada", call(port, "/api/odd", "ada", "ada-pw"));
            // Nobody signed in: no Authentication, no UserDetails, and the
            // anonymous principal for a parameter of its type.
            assertEquals("null null anonymousUser", call(port, "/open/who", null, null));
            assertEquals("X-CSRF-TOKEN _csrf true", call(port, "/open/csrf", null, null));
        } finally {
            backend.stop();
        }
        // Without the layer linked, a wiring that has chains refuses to start
        // rather than serve its routes to anybody.
        app = (BackendApplication) loader.loadClass("com.example.BackendWiring").newInstance();
        try {
            withApplication(Backend.builder(Config.of(settings, "dev")).quiet(), app).start();
            fail("a server with chains and no security layer started");
        } catch (IllegalStateException refused) {
            assertTrue(refused.getMessage(), refused.getMessage().contains(
                    "the security layer was not linked into this server"));
        }
    }

    /// A chain that takes tokens and API keys, with what verifies each declared
    /// as beans rather than handed to the DSL.
    private static Map<String, String> tokenSecured() {
        Map<String, String> s = new LinkedHashMap<String, String>();
        s.put("com.example.TokenConfig", SECURED
                + "import com.codename1.backend.security.apikey.*;\n"
                + "import com.codename1.backend.security.oauth2.jwt.*;\n"
                + "import com.codename1.backend.security.ratelimit.*;\n"
                + "@Configuration public class TokenConfig {\n"
                + "    public static final byte[] SECRET = new byte[32];\n"
                + "    public static final GeneratedApiKey KEY =\n"
                + "            new ApiKeyGenerator().generate(\"ci-bot\", \"deploy\");\n"
                + "    @Bean public SecurityFilterChain api(HttpSecurity http) {\n"
                + "        http.authorizeHttpRequests(auth -> auth.anyRequest().authenticated())\n"
                + "            .oauth2ResourceServer(o -> o.jwt(Customizer.withDefaults()))\n"
                + "            .apiKey(Customizer.withDefaults())\n"
                + "            .rateLimit(\"/limited\", RateLimitKeys.principal(), null);\n"
                + "        return http.build();\n"
                + "    }\n"
                + "    @Bean public JwtDecoder decoder() {\n"
                + "        return DefaultJwtDecoder.withSecretKey(SECRET).build();\n"
                + "    }\n"
                + "    @Bean public ApiKeyRepository keys() {\n"
                + "        return new InMemoryApiKeyRepository(KEY.getApiKey());\n"
                + "    }\n"
                + "    @Bean public RateLimiter limiter() { return new InMemoryRateLimiter(1, 3600); }\n"
                + "}\n");
        s.put("com.example.TokenApi", SECURED
                + "import com.codename1.backend.security.apikey.ApiKey;\n"
                + "import com.codename1.backend.security.oauth2.jwt.Jwt;\n"
                + "@RestController public class TokenApi {\n"
                + "    @GetMapping(\"/me\") public String me(Authentication who,\n"
                + "            @AuthenticationPrincipal Jwt jwt, @AuthenticationPrincipal ApiKey key) {\n"
                + "        return who.getName() + who.getAuthorities() + \" \"\n"
                + "                + (jwt == null ? \"-\" : jwt.getClaimAsString(\"tenant\")) + \" \"\n"
                + "                + (key == null ? \"-\" : key.getOwner());\n"
                + "    }\n"
                + "    @GetMapping(\"/limited\") public String limited() { return \"ok\"; }\n"
                + "}\n");
        return s;
    }

    private static String bearer(int port, String path, String credential) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL("http://127.0.0.1:" + port + path)
                .openConnection();
        if (credential != null) {
            c.setRequestProperty("Authorization", "Bearer " + credential);
        }
        int status = c.getResponseCode();
        if (status >= 400) {
            return status + " " + c.getHeaderField("WWW-Authenticate") + " "
                    + c.getHeaderField("Retry-After");
        }
        return read(c);
    }

    @Test
    public void tokenAndApiKeyBeansReachTheChainThatAsksForThem() throws Exception {
        File classes = compile(tokenSecured());
        RestControllerAnnotationProcessor proc = new RestControllerAnnotationProcessor();
        proc.setDevTools(false);
        assertNoErrors(process(classes, proc));
        String wiring = proc.generateWiring("com.example");
        // The decoder, the key repository and the limiter are handed to the
        // HttpSecurity, which picks each by its type.
        assertTrue(wiring, wiring.contains(
                "SecuritySupport.http(config, new Object[] {b_decoder, b_keys, b_limiter}, "
                + "new String[] {\"decoder\", \"keys\", \"limiter\"}, "
                + "new boolean[] {false, false, false})"));

        URLClassLoader loader = new URLClassLoader(new URL[] {classes.toURI().toURL()},
                getClass().getClassLoader());
        BackendApplication app = (BackendApplication) loader
                .loadClass("com.example.BackendWiring").newInstance();
        Object generated = loader.loadClass("com.example.TokenConfig").getField("KEY").get(null);
        String apiKey = (String) generated.getClass().getMethod("getPlaintext").invoke(generated);
        long now = System.currentTimeMillis() / 1000L;
        String token = new com.codename1.backend.security.oauth2.jwt.DefaultJwtEncoder(
                com.codename1.backend.security.crypto.JwkSet.of(
                        com.codename1.backend.security.crypto.Jwk.ofSecret(new byte[32])))
                .encode(com.codename1.backend.security.oauth2.jwt.JwtEncoderParameters.from(
                        com.codename1.backend.security.oauth2.jwt.JwtClaimsSet.builder()
                                .subject("ada").expiresAt(now + 300).claim("scope", "read")
                                .claim("tenant", "acme").build())).getTokenValue();
        int port = freePort();
        Properties settings = new Properties();
        settings.setProperty(Config.SERVER_PORT, String.valueOf(port));
        Backend.Builder builder = withApplication(Backend.builder(Config.of(settings, "test")).quiet(),
                app);
        BackendAccess.get().security(builder);
        Backend backend = builder.start();
        try {
            // A JWT: the principal is the Jwt, and is not an ApiKey.
            assertEquals("ada[SCOPE_read] acme -", bearer(port, "/me", token));
            // An API key: the other way round.
            assertEquals("ci-bot[SCOPE_deploy] - ci-bot", bearer(port, "/me", apiKey));
            assertEquals("401 Bearer null", bearer(port, "/me", null));
            assertTrue(bearer(port, "/me", "cn1_wrong").startsWith(
                    "401 Bearer error=\"invalid_token\", error_description=\"The API key is not valid\""));
            assertTrue(bearer(port, "/me", "a.b.c").startsWith("401 Bearer error=\"invalid_token\""));
            // The RateLimiter bean, keyed by who signed in.
            assertEquals("ok", bearer(port, "/limited", token));
            assertEquals("429 null 3600", bearer(port, "/limited", token));
            assertEquals("ok", bearer(port, "/limited", apiKey));
        } finally {
            backend.stop();
        }
    }

    @Test
    public void theChainIsToldWhichOfTwoLimiterBeansIsPrimary() throws Exception {
        // Two RateLimiter beans and a rule that names none: the chain picks the
        // @Primary one, which it can only do because the wiring says which that is.
        Map<String, String> sources = tokenSecured();
        String config = sources.get("com.example.TokenConfig");
        String one = "    @Bean public RateLimiter limiter() { return new InMemoryRateLimiter(1, 3600); }\n";
        assertTrue(config.contains(one));
        sources.put("com.example.TokenConfig", config.replace(one, one
                + "    @Bean @com.codename1.backend.annotations.Primary public RateLimiter wide() {\n"
                + "        return new InMemoryRateLimiter(3, 3600);\n    }\n"));
        File classes = compile(sources);
        RestControllerAnnotationProcessor proc = new RestControllerAnnotationProcessor();
        proc.setDevTools(false);
        assertNoErrors(process(classes, proc));
        String wiring = proc.generateWiring("com.example");
        assertTrue(wiring, wiring.contains("new String[] {\"decoder\", \"keys\", \"limiter\", "
                + "\"wide\"}, new boolean[] {false, false, false, true})"));

        URLClassLoader loader = new URLClassLoader(new URL[] {classes.toURI().toURL()},
                getClass().getClassLoader());
        BackendApplication app = (BackendApplication) loader
                .loadClass("com.example.BackendWiring").newInstance();
        Object generated = loader.loadClass("com.example.TokenConfig").getField("KEY").get(null);
        String apiKey = (String) generated.getClass().getMethod("getPlaintext").invoke(generated);
        int port = freePort();
        Properties settings = new Properties();
        settings.setProperty(Config.SERVER_PORT, String.valueOf(port));
        Backend.Builder builder = withApplication(Backend.builder(Config.of(settings, "test")).quiet(),
                app);
        BackendAccess.get().security(builder);
        Backend backend = builder.start();
        try {
            // Three an hour is the @Primary bean's limit; the other bean allows one.
            assertEquals("ok", bearer(port, "/limited", apiKey));
            assertEquals("ok", bearer(port, "/limited", apiKey));
            assertEquals("ok", bearer(port, "/limited", apiKey));
            assertTrue(bearer(port, "/limited", apiKey).startsWith("429 "));
        } finally {
            backend.stop();
        }
    }

    @Test
    public void aServerWithoutAChainLinksNoSecurity() throws Exception {
        Map<String, String> plain = new LinkedHashMap<String, String>();
        plain.put("com.example.Api", PKG
                + "@RestController public class Api {\n"
                + "    @GetMapping(\"/x\") public String x() { return \"x\"; }\n"
                + "}\n");
        RestControllerAnnotationProcessor proc = new RestControllerAnnotationProcessor();
        proc.setDevTools(false);
        assertNoErrors(process(compile(plain), proc));
        String bootstrap = proc.generateBootstrap("com.example");
        assertFalse("nothing declares a chain, yet the entry point names the layer:\n" + bootstrap,
                bootstrap.contains("security"));
        String wiring = proc.generateWiring("com.example");
        assertFalse(wiring, wiring.contains("security"));
        assertFalse(wiring, wiring.contains("Security"));
    }

    @Test
    public void securityParametersAndChainsAreCheckedAtBuildTime() throws Exception {
        // A handler that reads who is signed in, in a module where nobody can be.
        Map<String, String> s = new LinkedHashMap<String, String>();
        s.put("com.example.Api", SECURED
                + "@RestController public class Api {\n"
                + "    @GetMapping(\"/me\") public String me(Authentication who) { return \"x\"; }\n"
                + "    @GetMapping(\"/t\") public String t(CsrfToken token) { return \"x\"; }\n"
                + "    @GetMapping(\"/u\") public String u(@AuthenticationPrincipal UserDetails u) {\n"
                + "        return \"x\";\n    }\n"
                + "}\n");
        String errors = String.valueOf(process(compile(s)).getErrors());
        assertTrue(errors, errors.contains("The Authentication parameter 1 of com.example.Api.me "
                + "is filled in by the security layer, and this module declares no "
                + "SecurityFilterChain bean"));
        assertTrue(errors, errors.contains("The CsrfToken parameter 1 of com.example.Api.t"));
        assertTrue(errors, errors.contains("@AuthenticationPrincipal parameter 1 of "
                + "com.example.Api.u"));

        s = secured();
        s.put("com.example.Api", SECURED
                + "@RestController public class Api {\n"
                + "    @GetMapping(\"/n\") public String n(@AuthenticationPrincipal int n) { return \"x\"; }\n"
                + "}\n");
        errors = String.valueOf(process(compile(s)).getErrors());
        assertTrue(errors, errors.contains("@AuthenticationPrincipal parameter 1 of "
                + "com.example.Api.n is a int. Declare the type of the principal"));

        s = secured();
        s.put("com.example.Api", SECURED
                + "@RestController public class Api {\n"
                + "    @GetMapping(\"/n\") public String n(\n"
                + "            @AuthenticationPrincipal @RequestParam(\"n\") String n) { return n; }\n"
                + "}\n");
        errors = String.valueOf(process(compile(s)).getErrors());
        assertTrue(errors, errors.contains("carries more than one binding annotation"));
        assertTrue(errors, errors.contains("@RequestBody or @AuthenticationPrincipal, and drop "
                + "the others"));

        // A chain built later than start-up, or per request, would guard nothing.
        s = secured();
        s.put("com.example.Late", SECURED
                + "@Configuration public class Late {\n"
                + "    @Bean @Lazy public SecurityFilterChain lateChain(HttpSecurity http) {\n"
                + "        return http.securityMatcher(\"/late/**\").build();\n"
                + "    }\n"
                + "    @Bean @Scope(\"request\") public DefaultSecurityFilterChain eachChain(HttpSecurity http) {\n"
                + "        return http.securityMatcher(\"/each/**\").build();\n"
                + "    }\n"
                + "}\n");
        errors = String.valueOf(process(compile(s)).getErrors());
        assertTrue(errors, errors.contains("SecurityFilterChain lateChain (com.codename1.backend."
                + "security.SecurityFilterChain) is @Lazy; the server takes its chains when it "
                + "starts"));
        assertTrue(errors, errors.contains("is request-scoped; the server takes its chains "
                + "when it starts"));
    }

    // ------------------------------------------------------------------ helpers

    /// A handler that NAMES a security failure answers it, as Spring's resolver
    /// gives an explicit `@ExceptionHandler(AccessDeniedException.class)` the
    /// denial -- while a catch-all, local or global, still lets it through to
    /// the chain's 403.
    @Test
    public void anExplicitSecurityHandlerAnswersADenialAndACatchAllStillDoesNot() throws Exception {
        Map<String, String> s = secured();
        s.put("com.example.Billing", SECURED
                + "import com.codename1.backend.security.AccessDeniedException;\n"
                + "@RestController public class Billing {\n"
                + "    @PreAuthorize(\"hasRole('ADMIN')\") @GetMapping(\"/api/billing\")\n"
                + "    public String billing() { return \"billing\"; }\n"
                + "    @ExceptionHandler(AccessDeniedException.class) @ResponseStatus(403)\n"
                + "    public String denied(AccessDeniedException e) { return \"no billing for you\"; }\n"
                + "}\n");
        s.put("com.example.Broad", SECURED
                + "@RestController public class Broad {\n"
                + "    @PreAuthorize(\"hasRole('ADMIN')\") @GetMapping(\"/api/broad\")\n"
                + "    public String broad() { return \"broad\"; }\n"
                + "    @ExceptionHandler(RuntimeException.class) @ResponseStatus(200)\n"
                + "    public String swallow(RuntimeException e) { return \"swallowed\"; }\n"
                + "}\n");
        s.put("com.example.Errors", SECURED
                + "@RestControllerAdvice public class Errors {\n"
                + "    @ExceptionHandler(Exception.class) @ResponseStatus(418)\n"
                + "    public String any(Exception e) { return \"handled:\" + e.getMessage(); }\n"
                + "}\n");
        File classes = compile(s);
        RestControllerAnnotationProcessor proc = new RestControllerAnnotationProcessor();
        proc.setDevTools(false);
        assertNoErrors(process(classes, proc));
        proc.generateWiring("com.example");
        URLClassLoader loader = new URLClassLoader(new URL[] {classes.toURI().toURL()},
                getClass().getClassLoader());
        BackendApplication app = (BackendApplication) loader
                .loadClass("com.example.BackendWiring").newInstance();
        int port = freePort();
        Properties settings = new Properties();
        settings.setProperty(Config.SERVER_PORT, String.valueOf(port));
        Backend.Builder builder = withApplication(Backend.builder(Config.of(settings, "dev")).quiet(), app);
        BackendAccess.get().security(builder);
        Backend backend = builder.start();
        try {
            assertEquals("HTTP 403: no billing for you", call(port, "/api/billing", "ada", "ada-pw"));
            String broad = call(port, "/api/broad", "ada", "ada-pw");
            assertTrue("a broad local handler must not answer a denial: " + broad,
                    broad.startsWith("HTTP 403") && !broad.contains("swallowed")
                    && !broad.contains("handled:"));
        } finally {
            backend.stop();
        }
    }

    /// #5993 end to end: an interceptor bean and a global advice wired by the
    /// build, running INSIDE the security chain -- a request it refuses meets
    /// neither, and a method-security denial passes a catch-all handler
    /// untouched on its way back to the chain's 403.
    @Test
    public void interceptorsAndAdviceRunInsideTheSecurityChain() throws Exception {
        Map<String, String> s = secured();
        s.put("com.example.Guarded", SECURED
                + "@RestController public class Guarded {\n"
                + "    @GetMapping(\"/api/hello\") public String hello() { return \"hello\"; }\n"
                + "    @GetMapping(\"/api/boom\") public String boom() { throw new IllegalStateException(\"boom\"); }\n"
                + "    @PreAuthorize(\"hasRole('ADMIN')\") @GetMapping(\"/api/admin\")\n"
                + "    public String admin() { return \"admin\"; }\n"
                + "}\n");
        s.put("com.example.Audit", SECURED
                + "import com.codename1.backend.web.*;\n"
                + "@Component public class Audit implements HandlerInterceptor {\n"
                + "    public static final List<String> LOG = new java.util.ArrayList<String>();\n"
                + "    public HttpServer.Response preHandle(HttpServer.Request r, HandlerMethod h) {\n"
                + "        LOG.add(\"pre \" + h.getMethodName()); return null;\n"
                + "    }\n"
                + "    public void afterCompletion(HttpServer.Request r, HandlerMethod h,\n"
                + "            HttpServer.Response response, Throwable failure) {\n"
                + "        LOG.add(\"after \" + h.getMethodName() + \" \" + (failure == null ? \"ok\"\n"
                + "                : failure.getClass().getSimpleName()));\n"
                + "    }\n"
                + "}\n");
        s.put("com.example.Errors", SECURED
                + "@RestControllerAdvice public class Errors {\n"
                + "    @ExceptionHandler(Exception.class) @ResponseStatus(418)\n"
                + "    public String any(Exception e) { return \"handled:\" + e.getMessage(); }\n"
                + "}\n");
        File classes = compile(s);
        RestControllerAnnotationProcessor proc = new RestControllerAnnotationProcessor();
        proc.setDevTools(false);
        assertNoErrors(process(classes, proc));
        String wiring = proc.generateWiring("com.example");
        assertTrue(wiring, wiring.contains("new com.codename1.backend.web.HandlerInterceptor[] {"
                + "(com.codename1.backend.web.HandlerInterceptor) b_audit}"));
        assertTrue(wiring, wiring.contains("new com.example.ErrorsCn1Advice("));

        URLClassLoader loader = new URLClassLoader(new URL[] {classes.toURI().toURL()},
                getClass().getClassLoader());
        @SuppressWarnings("unchecked")
        List<String> log = (List<String>) loader.loadClass("com.example.Audit").getField("LOG")
                .get(null);
        BackendApplication app = (BackendApplication) loader
                .loadClass("com.example.BackendWiring").newInstance();
        int port = freePort();
        Properties settings = new Properties();
        settings.setProperty(Config.SERVER_PORT, String.valueOf(port));
        Backend.Builder builder = withApplication(Backend.builder(Config.of(settings, "dev")).quiet(), app);
        BackendAccess.get().security(builder);
        Backend backend = builder.start();
        try {
            assertEquals("HTTP 401: Unauthorized", call(port, "/api/hello", null, null));
            assertTrue("security refused it, so no interceptor ran: " + log, log.isEmpty());
            assertEquals("hello", call(port, "/api/hello", "ada", "ada-pw"));
            assertEquals(Arrays.asList("pre hello", "after hello ok"), log);
            log.clear();
            assertEquals("HTTP 418: handled:boom", call(port, "/api/boom", "ada", "ada-pw"));
            assertEquals(Arrays.asList("pre boom", "after boom ok"), log);
            log.clear();
            String denied = call(port, "/api/admin", "ada", "ada-pw");
            assertTrue("a catch-all handler must not answer a denial: " + denied,
                    denied.startsWith("HTTP 403"));
            assertEquals(Arrays.asList("pre admin", "after admin AccessDeniedException"), log);
        } finally {
            backend.stop();
        }
    }

    private Backend start(File classes, int port, Properties settings) throws Exception {
        URLClassLoader loader = new URLClassLoader(new URL[] {classes.toURI().toURL()},
                getClass().getClassLoader());
        BackendApplication app = (BackendApplication) loader
                .loadClass("com.example.BackendWiring").newInstance();
        settings.setProperty(Config.SERVER_PORT, String.valueOf(port));
        return withApplication(Backend.builder(Config.of(settings, "dev")).quiet(), app).start();
    }

    private static final String GRAPHQL_SCHEMA = "type Query {\n"
            + "  book(id: ID!): Book\n  books(limit: Int): [Book!]!\n}\n"
            + "type Mutation { addBook(input: BookInput!): Book! }\n"
            + "input BookInput { title: String! year: Int }\n"
            + "type Book { id: ID! title: String! year: Int author: Author shout: String! }\n"
            + "type Author { name: String! }\n";

    private static Map<String, String> graphQLSample() {
        Map<String, String> s = new LinkedHashMap<String, String>();
        s.put("com.example.Book", PKG + "public class Book {\n"
                + "    public String id; public String title; public Integer year;\n"
                + "    public Book() {}\n"
                + "    public Book(String id, String title, Integer year) {\n"
                + "        this.id = id; this.title = title; this.year = year;\n    }\n}\n");
        s.put("com.example.BookInput", PKG + "public class BookInput {\n"
                + "    public String title; public Integer year;\n}\n");
        s.put("com.example.Author", PKG + "public class Author {\n"
                + "    public String name;\n"
                + "    public Author() {}\n"
                + "    public Author(String name) { this.name = name; }\n}\n");
        s.put("com.example.Books", PKG + "@Controller public class Books {\n"
                + "    final List<Book> all = new ArrayList<Book>();\n"
                + "    public static final AtomicInteger AUTHOR_CALLS = new AtomicInteger();\n"
                + "    public Books() {\n"
                + "        all.add(new Book(\"1\", \"Dune\", 1965));\n"
                + "        all.add(new Book(\"2\", \"Emma\", null));\n    }\n"
                + "    @QueryMapping public Book book(@Argument(\"id\") String id) {\n"
                + "        for (Book b : all) { if (b.id.equals(id)) { return b; } }\n"
                + "        return null;\n    }\n"
                + "    @QueryMapping List<Book> books(@Argument(\"limit\") Integer limit) {\n"
                + "        return limit == null ? all : all.subList(0, limit);\n    }\n"
                + "    @MutationMapping public Book addBook(@Argument(\"input\") BookInput in) {\n"
                + "        Book b = new Book(String.valueOf(all.size() + 1), in.title, in.year);\n"
                + "        all.add(b);\n        return b;\n    }\n"
                + "    @SchemaMapping public String shout(Book b) { return b.title + \"!\"; }\n"
                + "    @BatchMapping public Map<Book, Author> author(List<Book> books) {\n"
                + "        AUTHOR_CALLS.incrementAndGet();\n"
                + "        Map<Book, Author> m = new HashMap<Book, Author>();\n"
                + "        for (Book b : books) { m.put(b, new Author(\"A\" + b.id)); }\n"
                + "        return m;\n    }\n}\n");
        return s;
    }

    @Test
    public void graphQLControllersAreWiredToTheEndpoint() throws Exception {
        File classes = compile(graphQLSample());
        File schemaDir = new File(classes, "graphql");
        assertTrue(schemaDir.mkdirs());
        writeProperties(schemaDir, "schema.graphqls", GRAPHQL_SCHEMA);
        ProcessorContext ctx = process(classes);
        assertNoErrors(ctx);
        URLClassLoader loader = new URLClassLoader(new URL[] {classes.toURI().toURL()},
                getClass().getClassLoader());
        BackendApplication app = (BackendApplication) loader
                .loadClass("com.example.BackendWiring").newInstance();
        int port = freePort();
        Properties settings = new Properties();
        settings.setProperty(Config.SERVER_PORT, String.valueOf(port));
        // What the generated main installs before it starts the server.
        com.codename1.impl.backend.JsonCodec.install((com.codename1.impl.backend.JsonCodec.Registry)
                loader.loadClass("cn1app.JsonCodecs").newInstance());
        Backend backend = withApplication(Backend.builder(Config.of(settings, "dev")).quiet(), app)
                .start();
        try {
            String one = post(port, "/graphql",
                    "{\"query\":\"{ book(id: \\\"1\\\") { title year shout } }\"}");
            assertTrue(one, one.contains("\"title\":\"Dune\"") && one.contains("\"year\":1965")
                    && one.contains("\"shout\":\"Dune!\""));
            String list = post(port, "/graphql",
                    "{\"query\":\"{ books { id author { name } } }\"}");
            assertTrue(list, list.contains("\"name\":\"A1\"") && list.contains("\"name\":\"A2\""));
            assertEquals("the batch mapping was called once per list", "1",
                    String.valueOf(loader.loadClass("com.example.Books").getField("AUTHOR_CALLS")
                            .get(null)));
            String added = post(port, "/graphql", "{\"query\":\"mutation($in: BookInput!) "
                    + "{ addBook(input: $in) { id title year } }\",\"variables\":"
                    + "{\"in\":{\"title\":\"Ulysses\",\"year\":1922}}}");
            assertTrue(added, added.contains("\"id\":\"3\"") && added.contains("\"year\":1922"));
            String limited = post(port, "/graphql", "{\"query\":\"{ books(limit: 1) { id } }\"}");
            assertTrue(limited, limited.contains("\"books\":[{\"id\":\"1\"}]"));
        } finally {
            backend.stop();
            com.codename1.impl.backend.JsonCodec.install(null);
        }
    }

    @Test
    public void graphQlExceptionHandlersAnswerLocalFirstThenAdvice() throws Exception {
        Map<String, String> s = graphQLSample();
        s.put("com.example.Missing", PKG + "public class Missing extends RuntimeException {\n"
                + "    public Missing(String m) { super(m); }\n}\n");
        s.put("com.example.Vague", PKG + "public class Vague extends IllegalStateException {\n}\n");
        s.put("com.example.Books", s.get("com.example.Books")
                .replace("        for (Book b : all) { if (b.id.equals(id)) { return b; } }\n",
                        "        if (\"9\".equals(id)) { throw new Missing(\"no 9\"); }\n"
                        + "        if (\"8\".equals(id)) { throw new Vague(); }\n"
                        + "        for (Book b : all) { if (b.id.equals(id)) { return b; } }\n")
                .replace("    @SchemaMapping public String shout",
                        "    @com.codename1.backend.annotations.GraphQlExceptionHandler\n"
                        + "    public com.codename1.backend.graphql.GraphQLError missing(Missing e,\n"
                        + "            com.codename1.backend.graphql.DataFetchingEnvironment env) {\n"
                        + "        return com.codename1.backend.graphql.GraphQLError.newError()\n"
                        + "            .errorType(com.codename1.backend.graphql.GraphQLError.ErrorType.NOT_FOUND)\n"
                        + "            .message(\"local \" + e.getMessage() + \" at \" + env.getFieldName()).build();\n    }\n"
                        + "    @SchemaMapping public String shout"));
        s.put("com.example.Advice", PKG + "@ControllerAdvice public class Advice {\n"
                + "    @com.codename1.backend.annotations.GraphQlExceptionHandler(IllegalStateException.class)\n"
                + "    public java.util.List<com.codename1.backend.graphql.GraphQLError> any(RuntimeException e) {\n"
                + "        return java.util.Collections.singletonList(com.codename1.backend.graphql.GraphQLError\n"
                + "            .newError().errorType(\"CONFLICT\").message(\"advised\").build());\n    }\n}\n");
        File classes = compile(s);
        File schemaDir = new File(classes, "graphql");
        assertTrue(schemaDir.mkdirs());
        writeProperties(schemaDir, "schema.graphqls", GRAPHQL_SCHEMA);
        ProcessorContext ctx = process(classes);
        assertNoErrors(ctx);
        URLClassLoader loader = new URLClassLoader(new URL[] {classes.toURI().toURL()},
                getClass().getClassLoader());
        BackendApplication app = (BackendApplication) loader
                .loadClass("com.example.BackendWiring").newInstance();
        int port = freePort();
        Properties settings = new Properties();
        settings.setProperty(Config.SERVER_PORT, String.valueOf(port));
        com.codename1.impl.backend.JsonCodec.install((com.codename1.impl.backend.JsonCodec.Registry)
                loader.loadClass("cn1app.JsonCodecs").newInstance());
        Backend backend = withApplication(Backend.builder(Config.of(settings, "dev")).quiet(), app)
                .start();
        try {
            String local = post(port, "/graphql", "{\"query\":\"{ book(id: \\\"9\\\") { title } }\"}");
            assertTrue(local, local.contains("local no 9 at book")
                    && local.contains("\"classification\":\"NOT_FOUND\"")
                    && local.contains("\"path\":[\"book\"]"));
            String advised = post(port, "/graphql", "{\"query\":\"{ book(id: \\\"8\\\") { title } }\"}");
            assertTrue(advised, advised.contains("advised") && advised.contains("CONFLICT"));
            String fine = post(port, "/graphql", "{\"query\":\"{ book(id: \\\"1\\\") { title } }\"}");
            assertTrue(fine, fine.contains("Dune") && !fine.contains("errors"));
        } finally {
            backend.stop();
            com.codename1.impl.backend.JsonCodec.install(null);
        }
    }

    @Test
    public void graphQlExceptionHandlerShapesAreChecked() throws Exception {
        Map<String, String> s = graphQLSample();
        s.put("com.example.Advice", PKG + "@ControllerAdvice public class Advice {\n"
                + "    @com.codename1.backend.annotations.GraphQlExceptionHandler\n"
                + "    public String bad(RuntimeException e) { return null; }\n}\n");
        File classes = compile(s);
        File schemaDir = new File(classes, "graphql");
        assertTrue(schemaDir.mkdirs());
        writeProperties(schemaDir, "schema.graphqls", GRAPHQL_SCHEMA);
        ProcessorContext ctx = process(classes);
        assertTrue(String.valueOf(ctx.getErrors()), String.valueOf(ctx.getErrors())
                .contains("returns java.lang.String"));
    }

    private static final String GRPC_IMPORTS = "import com.codename1.backend.grpc.*;\n"
            + "import com.codename1.annotations.grpc.Rpc;\n"
            + "import com.codename1.io.grpc.*;\n";

    private static Map<String, String> grpcSample() {
        Map<String, String> s = new LinkedHashMap<String, String>();
        s.put("com.example.Msg", PKG + "public class Msg {\n"
                + "    public String text;\n    public Msg() {}\n"
                + "    public Msg(String t) { text = t; }\n}\n");
        // What ProtoMessageAnnotationProcessor writes for a one-field message.
        s.put("com.example.MsgProtoCodec", PKG + GRPC_IMPORTS
                + "public final class MsgProtoCodec implements ProtoCodec<Msg> {\n"
                + "    public static final MsgProtoCodec INSTANCE = new MsgProtoCodec();\n"
                + "    public void write(ProtoWriter w, Msg m) throws java.io.IOException {\n"
                + "        if (m.text != null) { w.writeString(1, m.text); }\n    }\n"
                + "    public Msg read(ProtoReader r) throws java.io.IOException {\n"
                + "        Msg m = new Msg();\n"
                + "        while (!r.isAtEnd()) { int t = r.readTag();\n"
                + "            if (t >>> 3 == 1) { m.text = r.readString(); } else { r.skipField(t); } }\n"
                + "        return m;\n    }\n}\n");
        s.put("com.example.Echo", PKG + GRPC_IMPORTS
                + "@GrpcService(\"test.Echo\") public class Echo {\n"
                + "    @Rpc(\"Say\") public Msg say(Msg m, GrpcContext c) {\n"
                + "        return new Msg(\"hello \" + m.text + \" \" + c.getMethod());\n    }\n"
                + "    @Rpc(\"Count\") void count(Msg m, StreamObserver<Msg> out) {\n"
                + "        for (int i = 0; i < Integer.parseInt(m.text); i++) { out.onNext(new Msg(\"n\" + i)); }\n"
                + "    }\n"
                + "    @Rpc(\"Join\") public Msg join(Iterator<Msg> in) {\n"
                + "        StringBuilder b = new StringBuilder();\n"
                + "        while (in.hasNext()) { b.append(in.next().text); }\n"
                + "        return new Msg(b.toString());\n    }\n"
                + "    @Rpc(\"Chat\") public void chat(Iterator<Msg> in, StreamObserver<Msg> out) {\n"
                + "        while (in.hasNext()) { out.onNext(new Msg(\"re:\" + in.next().text)); }\n"
                + "    }\n}\n");
        return s;
    }

    @Test
    public void grpcServicesAreWiredToTheServer() throws Exception {
        File classes = compile(grpcSample());
        ProcessorContext ctx = process(classes);
        assertNoErrors(ctx);
        URLClassLoader loader = new URLClassLoader(new URL[] {classes.toURI().toURL()},
                getClass().getClassLoader());
        BackendApplication app = (BackendApplication) loader
                .loadClass("com.example.BackendWiring").newInstance();
        int port = freePort();
        Properties settings = new Properties();
        settings.setProperty(Config.SERVER_PORT, String.valueOf(port));
        Backend backend = withApplication(Backend.builder(Config.of(settings, "dev")).quiet(), app)
                .start();
        try {
            com.codename1.io.grpc.ProtoCodec codec = (com.codename1.io.grpc.ProtoCodec) loader
                    .loadClass("com.example.MsgProtoCodec").getField("INSTANCE").get(null);
            Class<?> msg = loader.loadClass("com.example.Msg");
            java.lang.reflect.Field text = msg.getField("text");
            com.codename1.backend.grpc.GrpcChannel ch =
                    com.codename1.backend.grpc.GrpcChannel.forTarget("http://127.0.0.1:" + port);
            Object said = ch.unary("/test.Echo/Say", codec, codec,
                    msg.getConstructor(String.class).newInstance("you"));
            assertEquals("hello you /test.Echo/Say", text.get(said));
            com.codename1.backend.grpc.GrpcChannel.Call call = ch.serverStreaming(
                    "/test.Echo/Count", codec, codec, msg.getConstructor(String.class).newInstance("3"));
            List<Object> got = new ArrayList<Object>();
            while (call.hasNext()) {
                got.add(text.get(call.next()));
            }
            call.close();
            assertEquals(Arrays.asList("n0", "n1", "n2"), got);
            List<Object> parts = new ArrayList<Object>();
            for (String p : new String[] {"a", "b"}) {
                parts.add(msg.getConstructor(String.class).newInstance(p));
            }
            assertEquals("ab", text.get(ch.clientStreaming("/test.Echo/Join", codec, codec,
                    parts.iterator())));
            com.codename1.backend.grpc.GrpcChannel.Call chat =
                    ch.bidiStreaming("/test.Echo/Chat", codec, codec);
            chat.send(msg.getConstructor(String.class).newInstance("x"));
            chat.complete();
            assertEquals("re:x", text.get(chat.next()));
            assertFalse(chat.hasNext());
            chat.close();
        } finally {
            backend.stop();
        }
    }

    @Test
    public void grpcServiceInterfacesFromTheProtoGeneratorAreServed() throws Exception {
        Map<String, String> s = grpcSample();
        s.remove("com.example.Echo");
        // The shape cn1:generate-grpc -Dcn1.grpc.target=backend writes.
        s.put("com.example.EchoService", PKG + GRPC_IMPORTS
                + "public interface EchoService {\n"
                + "    @Rpc(value = \"Say\", service = \"test.Echo\") Msg say(Msg request);\n}\n");
        s.put("com.example.EchoImpl", PKG + GRPC_IMPORTS
                + "@GrpcService(\"test.Echo\") public class EchoImpl implements EchoService {\n"
                + "    public Msg say(Msg m) { return new Msg(\"impl \" + m.text); }\n}\n");
        File classes = compile(s);
        ProcessorContext ctx = process(classes);
        assertNoErrors(ctx);
        URLClassLoader loader = new URLClassLoader(new URL[] {classes.toURI().toURL()},
                getClass().getClassLoader());
        BackendApplication app = (BackendApplication) loader
                .loadClass("com.example.BackendWiring").newInstance();
        int port = freePort();
        Properties settings = new Properties();
        settings.setProperty(Config.SERVER_PORT, String.valueOf(port));
        Backend backend = withApplication(Backend.builder(Config.of(settings, "dev")).quiet(), app)
                .start();
        try {
            com.codename1.io.grpc.ProtoCodec codec = (com.codename1.io.grpc.ProtoCodec) loader
                    .loadClass("com.example.MsgProtoCodec").getField("INSTANCE").get(null);
            Class<?> msg = loader.loadClass("com.example.Msg");
            Object said = com.codename1.backend.grpc.GrpcChannel.forTarget("http://127.0.0.1:" + port)
                    .unary("/test.Echo/Say", codec, codec,
                            msg.getConstructor(String.class).newInstance("x"));
            assertEquals("impl x", msg.getField("text").get(said));
        } finally {
            backend.stop();
        }
    }

    @Test
    public void grpcServicesTakeNestedMessagesAndWildcards() throws Exception {
        // A static nested message's codec is the top-level class
        // ProtoMessageAnnotationProcessor writes, Outer$InnerProtoCodec, and a
        // wildcard type argument names its message like a plain one.
        Map<String, String> s = new LinkedHashMap<String, String>();
        s.put("com.example.Outer", PKG + "public class Outer {\n"
                + "    public static class Inner { public String text; }\n}\n");
        s.put("com.example.Outer$InnerProtoCodec", PKG + GRPC_IMPORTS
                + "public final class Outer$InnerProtoCodec implements ProtoCodec<Outer.Inner> {\n"
                + "    public static final Outer$InnerProtoCodec INSTANCE = new Outer$InnerProtoCodec();\n"
                + "    public void write(ProtoWriter w, Outer.Inner m) throws java.io.IOException {}\n"
                + "    public Outer.Inner read(ProtoReader r) throws java.io.IOException {\n"
                + "        while (!r.isAtEnd()) { r.skipField(r.readTag()); }\n"
                + "        return new Outer.Inner();\n    }\n}\n");
        s.put("com.example.Nested", PKG + GRPC_IMPORTS
                + "@GrpcService(\"test.Nested\") public class Nested {\n"
                + "    @Rpc(\"Say\") public Outer.Inner say(Outer.Inner m) { return m; }\n"
                + "    @Rpc(\"Many\") public void many(Iterator<? extends Outer.Inner> in,\n"
                + "            StreamObserver<? super Outer.Inner> out) {}\n}\n");
        File classes = compile(s);
        ProcessorContext ctx = process(classes);
        assertNoErrors(ctx);
        URLClassLoader loader = new URLClassLoader(new URL[] {classes.toURI().toURL()},
                getClass().getClassLoader());
        assertTrue(loader.loadClass("com.example.BackendWiring") != null);
    }

    @Test
    public void grpcMethodsGrpcCannotServeFailTheBuild() throws Exception {
        Map<String, String> s = grpcSample();
        s.put("com.example.Bad", PKG + GRPC_IMPORTS
                + "@GrpcService(\"test.Bad\") public class Bad {\n"
                + "    @Rpc(\"Two\") public Msg two(Msg a, Msg b) { return a; }\n"
                + "    @Rpc(\"Ret\") public Msg ret(Msg a, StreamObserver<Msg> o) { return a; }\n"
                + "    @Rpc(\"Raw\") public Msg raw(Iterator in) { return null; }\n"
                + "}\n");
        String errors = String.valueOf(process(compile(s)).getErrors());
        assertTrue(errors, errors.contains("Bad.two has a signature gRPC cannot serve"));
        assertTrue(errors, errors.contains("Bad.ret streams its responses"));
        assertTrue(errors, errors.contains("Bad.raw leaves a message type unnamed"));
        s = grpcSample();
        s.put("com.example.Dup", PKG + GRPC_IMPORTS
                + "@GrpcService(\"test.Echo\") public class Dup {\n"
                + "    @Rpc(\"Say\") public Msg say(Msg a) { return a; }\n}\n");
        errors = String.valueOf(process(compile(s)).getErrors());
        assertTrue(errors, errors.contains("serves /test.Echo/Say, which another @Rpc method"));
    }

    @Test
    public void graphQLMappingsTheSchemaLacksFailTheBuild() throws Exception {
        Map<String, String> s = new LinkedHashMap<String, String>();
        s.put("com.example.Book", PKG + "public class Book { public String id; }\n");
        s.put("com.example.Bad", PKG + "@Controller public class Bad {\n"
                + "    @QueryMapping public Book missing() { return null; }\n"
                + "    @QueryMapping public Book book(@Argument(\"isbn\") String isbn) { return null; }\n"
                + "    @QueryMapping public List<Book> books(@Argument(\"limit\") int limit) {\n"
                + "        return null;\n    }\n"
                + "    @SchemaMapping(typeName = \"Book\", field = \"title\")\n"
                + "    public String t1(Book b) { return null; }\n"
                + "    @SchemaMapping(typeName = \"Book\", field = \"title\")\n"
                + "    public String t2(Book b) { return null; }\n"
                + "}\n");
        File classes = compile(s);
        File schemaDir = new File(classes, "graphql");
        assertTrue(schemaDir.mkdirs());
        writeProperties(schemaDir, "schema.graphqls", GRAPHQL_SCHEMA);
        String errors = String.valueOf(process(classes).getErrors());
        assertTrue(errors, errors.contains("Query.missing, which the schema does not have"));
        assertTrue(errors, errors.contains("binds @Argument(\"isbn\"), but Query.book has no "
                + "such argument"));
        assertTrue(errors, errors.contains("binds the nullable argument \"limit\" to a primitive"));
        assertTrue(errors, errors.contains("both resolve Book.title"));
    }

    @Test
    public void graphQLBatchArgumentsInterfacesAndDuplicateTypesFailTheBuild() throws Exception {
        Map<String, String> s = new LinkedHashMap<String, String>();
        s.put("com.example.Book", PKG + "public class Book { public String id; }\n");
        s.put("com.example.Bad", PKG + "@Controller public class Bad {\n"
                + "    @BatchMapping(typeName = \"Book\", field = \"title\")\n"
                + "    public List<String> titles(List<Book> books, @Argument(\"x\") Integer x) {\n"
                + "        return null;\n    }\n"
                + "    @SchemaMapping(typeName = \"Node\", field = \"id\")\n"
                + "    public String id(Book b) { return null; }\n"
                + "}\n");
        File classes = compile(s);
        File schemaDir = new File(classes, "graphql");
        assertTrue(schemaDir.mkdirs());
        // Read in name order: the extension comes before the type it extends.
        writeProperties(schemaDir, "a.graphqls", "extend type Query { more: String }\n");
        writeProperties(schemaDir, "schema.graphqls", "type Query { book: Book }\n"
                + "interface Node { id: ID! }\n"
                + "type Book implements Node { id: ID! title(x: Int): String }\n");
        String errors = String.valueOf(process(classes).getErrors());
        assertTrue(errors, errors.contains("which a @BatchMapping cannot"));

        // Collection errors stop the schema checks, so the rest runs without it.
        s.put("com.example.Bad", PKG + "@Controller public class Bad {\n"
                + "    @SchemaMapping(typeName = \"Node\", field = \"id\")\n"
                + "    public String id(Book b) { return null; }\n"
                + "}\n");
        classes = compile(s);
        schemaDir = new File(classes, "graphql");
        assertTrue(schemaDir.mkdirs());
        writeProperties(schemaDir, "a.graphqls", "extend type Query { more: String }\n");
        writeProperties(schemaDir, "schema.graphqls", "type Query { book: Book }\n"
                + "interface Node { id: ID! }\n"
                + "type Book implements Node { id: ID! title(x: Int): String }\n");
        errors = String.valueOf(process(classes).getErrors());
        assertTrue(errors, errors.contains("which is an interface"));
        assertFalse(errors, errors.contains("does not parse"));

        writeProperties(schemaDir, "b.graphqls", "type Book { other: String }\n");
        errors = String.valueOf(process(classes).getErrors());
        assertTrue(errors, errors.contains("there can be only one type named Book"));
    }

    @Test
    public void graphQLMappingsWithNoSchemaFailTheBuild() throws Exception {
        Map<String, String> s = new LinkedHashMap<String, String>();
        s.put("com.example.Api", PKG + "@Controller public class Api {\n"
                + "    @QueryMapping public String hello() { return \"hi\"; }\n}\n");
        String errors = String.valueOf(process(compile(s)).getErrors());
        assertTrue(errors, errors.contains("the module has no schema"));
        s.put("com.example.Api", PKG + "@Controller public class Api {\n"
                + "    @SubscriptionMapping public String ticks() { return null; }\n}\n");
        errors = String.valueOf(process(compile(s)).getErrors());
        assertTrue(errors, errors.contains("must return a GraphQLStream"));
    }

    private File compile(Map<String, String> sources) throws Exception {
        File classes = tmp.newFolder();
        JavaSourceCompiler.compile(sources, classes, backendClasspath());
        return classes;
    }

    /// What the last process() logged as warnings.
    private final List<String> warnings = new ArrayList<String>();

    /// The synced entity that the pass over the entities found, which [#process]
    /// leaves out.
    private String synced;

    private ProcessorContext process(File classes) throws Exception {
        return process(classes, new RestControllerAnnotationProcessor());
    }

    private ProcessorContext process(File classes, RestControllerAnnotationProcessor proc,
                                     File... extraClasspath) throws Exception {
        Map<String, AnnotatedClass> index = ClassScanner.scan(classes);
        List<String> cp = new ArrayList<String>();
        for (File f : backendClasspath()) {
            cp.add(f.getAbsolutePath());
        }
        for (File f : extraClasspath) {
            cp.add(f.getAbsolutePath());
        }
        warnings.clear();
        ProcessorContext ctx = new ProcessorContext(classes, tmp.newFolder(), index,
                new SystemStreamLog() {
                    @Override
                    public void warn(CharSequence content) {
                        warnings.add(String.valueOf(content));
                        super.warn(content);
                    }
                }, tmp.newFolder(), new Properties(), null,
                Collections.<String>emptyList(), "UTF-8", cp);
        if (synced != null) {
            ctx.setAttribute(OrmAnnotationProcessor.SYNCED_ENTITY, synced);
        }
        BackendBeanAnnotationProcessor beans = new BackendBeanAnnotationProcessor();
        beans.start(ctx);
        proc.start(ctx);
        for (AnnotatedClass cls : index.values()) {
            if (!cls.getClassAnnotations().isEmpty()) {
                proc.processClass(cls, ctx);
            }
        }
        beans.finish(ctx);
        proc.finish(ctx);
        return ctx;
    }

    private static void assertNoErrors(ProcessorContext ctx) {
        if (ctx.hasErrors()) {
            fail("the processors reported errors: " + ctx.getErrors());
        }
    }

    private static List<File> backendClasspath() throws Exception {
        URL url = HttpServer.class.getProtectionDomain().getCodeSource().getLocation();
        return Arrays.asList(new File(url.toURI()));
    }

    private static void clearRegistry(Class<?> owner) throws Exception {
        java.lang.reflect.Field registry = owner.getDeclaredField("REGISTRY");
        registry.setAccessible(true);
        synchronized (owner) {
            ((Map<?, ?>) registry.get(null)).clear();
        }
    }

    // Below the ephemeral range (49152+ on macOS, 32768+ on Linux). A port from
    // new ServerSocket(0) is ephemeral, and once the probe closes the OS hands the
    // same port to the next outgoing connection -- this JVM's HTTP clients, or a
    // test run in another checkout -- so the server's bind lost the race now and
    // then ("Could not bind 127.0.0.1:63545"). Each call moves on from a random
    // start, so two concurrent runs rarely probe the same ports.
    private static final java.util.concurrent.atomic.AtomicInteger NEXT_PORT =
            new java.util.concurrent.atomic.AtomicInteger(20000 + new java.util.Random().nextInt(10000));

    private static int freePort() throws Exception {
        for (int tries = 0; tries < 200; tries++) {
            int port = NEXT_PORT.getAndIncrement();
            if (port >= 32000) {
                NEXT_PORT.set(20000);
                continue;
            }
            ServerSocket s = new ServerSocket();
            try {
                // The wildcard, as the backend binds: a listener on another local
                // address (127.0.0.2) would pass a loopback probe and fail the server.
                s.bind(new java.net.InetSocketAddress(port));
                return port;
            } catch (java.io.IOException taken) {
                // in use; try the next one
            } finally {
                s.close();
            }
        }
        throw new java.io.IOException("no free port below the ephemeral range");
    }

    @Test
    public void multipartPartsAndFormFieldsBindToParameters() throws Exception {
        Map<String, String> s = new LinkedHashMap<String, String>();
        s.put("com.example.Uploads", PKG
                + "@RestController public class Uploads {\n"
                + "    @PostMapping(\"/upload\")\n"
                + "    public String upload(@RequestPart(\"file\") HttpServer.Part file,\n"
                + "            @RequestPart(\"raw\") byte[] raw, @RequestPart(\"note\") String note,\n"
                + "            @RequestParam(\"title\") String title,\n"
                + "            @RequestPart(value = \"extra\", required = false) String extra) {\n"
                + "        return file.getFilename() + \":\" + file.getSize() + \":\" + raw.length\n"
                + "                + \":\" + note + \":\" + title + \":\" + extra;\n"
                + "    }\n"
                + "    @PostMapping(\"/form\")\n"
                + "    public String form(@RequestParam(\"a\") String a, @RequestParam(\"n\") int n) {\n"
                + "        return a + \"/\" + n;\n"
                + "    }\n"
                + "}\n");
        File classes = compile(s);
        assertNoErrors(process(classes));
        URLClassLoader loader = new URLClassLoader(new URL[] {classes.toURI().toURL()},
                getClass().getClassLoader());
        BackendApplication app = (BackendApplication) loader
                .loadClass("com.example.BackendWiring").newInstance();
        int port = freePort();
        Properties settings = new Properties();
        settings.setProperty(Config.SERVER_PORT, String.valueOf(port));
        Backend backend = withApplication(Backend.builder(Config.of(settings, "dev")).quiet(), app)
                .start();
        try {
            String boundary = "b0undary";
            String body = "--" + boundary + "\r\n"
                    + "Content-Disposition: form-data; name=\"title\"\r\n\r\nHello\r\n"
                    + "--" + boundary + "\r\n"
                    + "Content-Disposition: form-data; name=\"note\"\r\n\r\nshort\r\n"
                    + "--" + boundary + "\r\n"
                    + "Content-Disposition: form-data; name=\"raw\"\r\n\r\nabc\r\n"
                    + "--" + boundary + "\r\n"
                    + "Content-Disposition: form-data; name=\"file\"; filename=\"a.txt\"\r\n"
                    + "Content-Type: text/plain\r\n\r\n12345\r\n"
                    + "--" + boundary + "--\r\n";
            String type = "multipart/form-data; boundary=" + boundary;
            assertEquals("a.txt:5:3:short:Hello:null", send(port, "/upload", type, body));
            // A missing required part, and a body that is not multipart at all.
            String partial = "--" + boundary + "\r\n"
                    + "Content-Disposition: form-data; name=\"title\"\r\n\r\nHello\r\n"
                    + "--" + boundary + "--\r\n";
            assertTrue(send(port, "/upload", type, partial).startsWith("HTTP 400"));
            assertTrue(send(port, "/upload", type, "--" + boundary + "\r\nbroken")
                    .startsWith("HTTP 400"));
            // A urlencoded form is @RequestParam too, converted like a query value.
            assertEquals("x y/7", send(port, "/form", "application/x-www-form-urlencoded",
                    "a=x+y&n=7"));
        } finally {
            backend.stop();
        }
    }

    private static String send(int port, String path, String type, String body) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL("http://127.0.0.1:" + port + path)
                .openConnection();
        c.setRequestMethod("POST");
        c.setDoOutput(true);
        c.setRequestProperty("Content-Type", type);
        OutputStream out = c.getOutputStream();
        out.write(body.getBytes("UTF-8"));
        out.close();
        return read(c);
    }

    private static String http(String method, int port, String path) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL("http://127.0.0.1:" + port + path)
                .openConnection();
        c.setRequestMethod(method);
        if ("POST".equals(method)) {
            c.setDoOutput(true);
            c.getOutputStream().close();
        }
        return read(c);
    }

    private static String post(int port, String path, String json) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL("http://127.0.0.1:" + port + path)
                .openConnection();
        c.setRequestMethod("POST");
        c.setDoOutput(true);
        c.setRequestProperty("Content-Type", "application/json");
        OutputStream out = c.getOutputStream();
        out.write(json.getBytes("UTF-8"));
        out.close();
        return read(c);
    }

    private static String get(int port, String path) throws Exception {
        return read((HttpURLConnection) new URL("http://127.0.0.1:" + port + path)
                .openConnection());
    }

    private static String read(HttpURLConnection c) throws Exception {
        int status = c.getResponseCode();
        InputStream in = status >= 400 ? c.getErrorStream() : c.getInputStream();
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        if (in != null) {
            byte[] chunk = new byte[4096];
            int n;
            while ((n = in.read(chunk)) > 0) {
                buffer.write(chunk, 0, n);
            }
        }
        String body = new String(buffer.toByteArray(), "UTF-8");
        if (status >= 400) {
            return "HTTP " + status + ": " + body;
        }
        return body;
    }

    // The build's own builder calls go through the runtime's internal access,
    // as the generated entry point does; these keep the tests' chains readable.
    private static Backend.Builder withApplication(Backend.Builder builder,
                                                   BackendApplication application) {
        BackendAccess.get().application(builder, application);
        return builder;
    }

    private static Backend.Builder withMcp(Backend.Builder builder,
                                           com.codename1.impl.backend.mcp.McpServer.Extension devTools) {
        BackendAccess.get().mcp(builder, devTools);
        return builder;
    }

    private static Backend.Builder withManagement(Backend.Builder builder) {
        BackendAccess.get().management(builder);
        return builder;
    }

    private static void writeProperties(File dir, String name, String content) throws IOException {
        java.io.FileWriter w = new java.io.FileWriter(new File(dir, name));
        try {
            w.write(content);
        } finally {
            w.close();
        }
    }

    /// A SyncRules bean makes the application answer devices, as the signed-in
    /// user only, with rows a bean stored while the server started included.
    @Test
    public void syncRulesMakeASyncServer() throws Exception {
        Map<String, String> s = new LinkedHashMap<String, String>();
        s.put("com.example.SecurityConfig", secured().get("com.example.SecurityConfig")
                .replace("/api/**", "/sync/**"));
        s.put("com.example.SyncedJob", "package com.example; import com.codename1.annotations.*;"
                + " import com.codename1.annotations.db.*;"
                + " @Entity(table = \"jobs\") @Synced public class SyncedJob {"
                + " @Id(autoIncrement = false) public String id; public String title; public String tech; }");
        s.put("com.example.Seed", PKG + "import com.codename1.backend.orm.EntityManager;\n"
                + "import com.codename1.orm.session.Session;\n"
                + "@Component public class Seed {\n"
                + "    public Seed(EntityManager entities) {\n"
                + "        Session s = entities.openSession(); s.beginTransaction();\n"
                + "        long n = s.createQuery(\"SELECT COUNT(j) FROM SyncedJob j\", Long.class).first().longValue();\n"
                + "        SyncedJob j = new SyncedJob(); j.id = \"s\" + n; j.title = \"Boiler\" + n; j.tech = \"ada\";\n"
                + "        s.persist(j); s.commitTransaction(); s.close();\n"
                + "    }\n}\n");
        s.put("com.example.Rules", PKG + "import com.codename1.orm.session.Session;\n"
                + "@Component public class Rules extends com.codename1.backend.sync.SyncRules {\n"
                + "    static final List<String> TOLD = new ArrayList<String>();\n"
                + "    public Rules(Seed first) { }\n"
                + "    public Collection<String> scopesFor(String user, Session s) { return Arrays.asList(user); }\n"
                + "    public Collection<String> scopesOf(Object row, Session s) { return Arrays.asList(((SyncedJob) row).tech); }\n"
                + "    public void changed(Collection<String> scopes) { TOLD.addAll(scopes); }\n"
                + "}\n");
        File classes = compile(s);
        ormPass(classes);
        synced = "com.example.SyncedJob";
        assertNoErrors(process(classes));
        URLClassLoader loader = new URLClassLoader(new URL[] {classes.toURI().toURL()},
                getClass().getClassLoader());
        String database = new File(tmp.newFolder(), "sync.db").getPath();
        int port = freePort();
        Backend backend = null;
        try {
            loader.loadClass("cn1app.BackendDaoBootstrap").newInstance();
            backend = startSync(loader, port, database);
            assertEquals("HTTP 401: Unauthorized", sync(port, null, "{}"));
            String answer = sync(port, "ada", "{\"push\":[{\"id\":\"t1\",\"ops\":[{\"e\":\"SyncedJob\","
                    + "\"k\":\"j2\",\"b\":null,\"a\":{\"title\":\"Pump\",\"tech\":\"ada\"}}]}]}");
            assertTrue(answer, answer.contains("Boiler0") && answer.contains("Pump")
                    && answer.contains("\"status\":\"ok\""));
            assertTrue(sync(port, "ada", "[1]").startsWith("HTTP 400"));
            Class<?> rules = loader.loadClass("com.example.Rules");
            java.lang.reflect.Field told = rules.getDeclaredField("TOLD");
            told.setAccessible(true);
            assertEquals("[ada]", String.valueOf(told.get(null)));

            // What a bean stores during a later start is not found by looking
            // through the tables again, so it has to be recorded from the first.
            Backend first = backend;
            backend = null;
            first.stop();
            port = freePort();
            backend = startSync(loader, port, database);
            answer = sync(port, "ada", "{}");
            assertTrue(answer, answer.contains("Boiler0") && answer.contains("Boiler2"));
        } finally {
            try {
                if (backend != null) {
                    backend.stop();
                }
            } finally {
                // Both are of the whole process, and later tests start servers too.
                com.codename1.impl.orm.Models.observeRows(null);
                clearRegistry(com.codename1.impl.orm.Models.class);
                clearRegistry(com.codename1.backend.orm.EntityManager.class);
                loader.close();
            }
        }
    }

    private Backend startSync(ClassLoader loader, int port, String database) throws Exception {
        Properties settings = new Properties();
        settings.setProperty(Config.SERVER_PORT, String.valueOf(port));
        settings.setProperty(Config.DATASOURCE_URL, database);
        Backend.Builder builder = withApplication(Backend.builder(Config.of(settings, "dev")).quiet()
                .requiresDataSource(), (BackendApplication) loader
                        .loadClass("com.example.BackendWiring").newInstance());
        BackendAccess.get().security(builder);
        return builder.start();
    }

    /// Rules that are not always there, or only in a request, would fail the
    /// server when it starts or a job when it writes a row.
    @Test
    public void syncRulesAreAlwaysThere() throws Exception {
        assertSyncRulesRefused("@Profile(\"prod\") ", true, "can't depend on a profile");
        assertSyncRulesRefused("@ConditionalOnProperty(\"sync\") ", true, "can't depend on a profile");
        assertSyncRulesRefused("@Scope(\"request\") ", true, "outside requests");
        assertSyncRulesRefused("@Scope(\"session\") ", true, "outside requests");
        assertSyncRulesRefused("", false, "SecurityFilterChain");
        assertSyncRulesRefused("", true, "no @Synced entity");
        synced = "com.example.Job";
        for (String fine : new String[] {"", "@Lazy ", "@Scope(\"prototype\") "}) {
            assertEquals(fine, "[]", syncRulesErrors(fine, true));
        }
    }

    private void assertSyncRulesRefused(String annotation, boolean chain, String why) throws Exception {
        String errors = syncRulesErrors(annotation, chain);
        assertTrue(errors, errors.contains(why));
    }

    private String syncRulesErrors(String annotation, boolean chain) throws Exception {
        Map<String, String> s = new LinkedHashMap<String, String>();
        if (chain) {
            s.put("com.example.SecurityConfig", secured().get("com.example.SecurityConfig"));
        }
        s.put("com.example.Rules", PKG + "import com.codename1.orm.session.Session;\n"
                + "@Component " + annotation + "public class Rules extends com.codename1.backend.sync.SyncRules {\n"
                + "    public Collection<String> scopesFor(String user, Session s) { return Arrays.asList(user); }\n"
                + "    public Collection<String> scopesOf(Object row, Session s) { return Arrays.asList(\"x\"); }\n"
                + "}\n");
        return String.valueOf(process(compile(s)).getErrors());
    }

    /// Without rules nothing would record what the server writes, and devices
    /// would keep old rows for good.
    @Test
    public void syncedEntitiesNeedRules() throws Exception {
        Map<String, String> s = new LinkedHashMap<String, String>();
        s.put("com.example.Job", "package com.example; import com.codename1.annotations.*;"
                + " import com.codename1.annotations.db.*;"
                + " @Entity @Synced public class Job { @Id(autoIncrement = false) public String id; }");
        File entity = compile(s);
        s.put("com.example.Api", PKG + "@RestController public class Api {\n"
                + "    @GetMapping(\"/x\") public String x() { return \"x\"; }\n}\n");
        String errors = errorsOfAWholeBuild(compile(s));
        assertTrue(errors, errors.contains("com.example.Job is @Synced, so this server needs a bean"));
        // As an application has it: the entity is in a module both sides share.
        s.remove("com.example.Job");
        errors = errorsOfAWholeBuild(compile(s), entity);
        assertTrue(errors, errors.contains("com.example.Job is @Synced, so this server needs a bean"));
        assertEquals("[]", errorsOfAWholeBuild(compile(s)));
    }

    @Test
    public void onlyOneBeanHasTheSyncRules() throws Exception {
        Map<String, String> s = new LinkedHashMap<String, String>();
        s.put("com.example.SecurityConfig", secured().get("com.example.SecurityConfig"));
        for (String name : new String[] {"One", "Two"}) {
            s.put("com.example." + name, PKG + "import com.codename1.orm.session.Session;\n"
                    + "@Component public class " + name + " extends com.codename1.backend.sync.SyncRules {\n"
                    + "    public Collection<String> scopesFor(String user, Session s) { return Arrays.asList(user); }\n"
                    + "    public Collection<String> scopesOf(Object row, Session s) { return Arrays.asList(\"x\"); }\n"
                    + "}\n");
        }
        String errors = errorsOfAWholeBuild(compile(s));
        assertTrue(errors, errors.contains("Several beans extend"));
    }

    /// The entities and then the controllers in one context, as a build runs them.
    private String errorsOfAWholeBuild(File classes, File... dependencies) throws Exception {
        Map<String, AnnotatedClass> index = ClassScanner.scan(classes);
        List<String> cp = new ArrayList<String>();
        for (File f : backendClasspath()) {
            cp.add(f.getAbsolutePath());
        }
        for (File f : dependencies) {
            cp.add(f.getAbsolutePath());
        }
        ProcessorContext ctx = new ProcessorContext(classes, tmp.newFolder(), index, new SystemStreamLog(),
                tmp.newFolder(), new Properties(), null, Collections.<String>emptyList(), "UTF-8", cp);
        for (AnnotationProcessor processor : new AnnotationProcessor[] {new OrmAnnotationProcessor(),
                new BackendBeanAnnotationProcessor(), new RestControllerAnnotationProcessor()}) {
            processor.start(ctx);
            for (AnnotatedClass cls : index.values()) {
                if (!Collections.disjoint(processor.getAnnotationDescriptors(), cls.getAllAnnotationDescriptors())) {
                    processor.processClass(cls, ctx);
                }
            }
            processor.finish(ctx);
        }
        return String.valueOf(ctx.getErrors());
    }

    private void ormPass(File classes) throws Exception {
        // The ORM pass the build runs first: the entity's dao, the repository's
        // implementation and the bootstrap that registers both.
        Map<String, AnnotatedClass> index = ClassScanner.scan(classes);
        List<String> cp = new ArrayList<String>();
        for (File f : backendClasspath()) {
            cp.add(f.getAbsolutePath());
        }
        ProcessorContext orm = new ProcessorContext(classes, tmp.newFolder(), index,
                new SystemStreamLog(), null, null, null, Collections.<String>emptyList(), "UTF-8", cp);
        OrmAnnotationProcessor ormProcessor = new OrmAnnotationProcessor();
        ormProcessor.start(orm);
        for (AnnotatedClass cls : index.values()) {
            if (!cls.getClassAnnotations().isEmpty()) {
                ormProcessor.processClass(cls, orm);
            }
        }
        ormProcessor.finish(orm);
        assertNoErrors(orm);
    }

    private static String sync(int port, String user, String body) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL("http://127.0.0.1:" + port + "/sync").openConnection();
        c.setRequestMethod("POST");
        c.setDoOutput(true);
        c.setRequestProperty("Content-Type", "application/json");
        if (user != null) {
            c.setRequestProperty("Authorization", "Basic " + com.codename1.backend.Base64.encode(
                    (user + ":" + user + "-pw").getBytes("UTF-8")));
        }
        c.getOutputStream().write(body.getBytes("UTF-8"));
        return read(c);
    }
}
