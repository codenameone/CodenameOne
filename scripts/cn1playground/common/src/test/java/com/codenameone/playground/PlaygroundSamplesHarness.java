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
package com.codenameone.playground;

import com.codename1.tools.javac.Diagnostic;
import com.codename1.tools.javac.JavaCompiler;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Display;
import com.codename1.ui.Form;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.plaf.UIManager;
import java.io.ByteArrayInputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Properties;

/**
 * Smoke test: every curated sample in {@link PlaygroundExamples} must compile
 * against the Playground's API stubs, and the listed ones must run and produce a
 * preview component without an error diagnostic.
 *
 * <p>The device-API demos added for the JavaScript port (clipboard / native
 * share / fullscreen / printing / camera) therefore resolve to real public APIs
 * of the VM the Playground ships. The GPU and physics samples are compiled but
 * not run: they need a live render surface / animation loop that the headless
 * test {@link Display} cannot provide.
 */
public final class PlaygroundSamplesHarness {
    private PlaygroundSamplesHarness() {
    }

    private static final String[] SLUGS = {
        "welcome",
        "ui-showcase",
        "hello-world",
        "lifecycle-demo",
        "date-picker",
        "menu-list",
        "profile-form",
        "tabs",
        "network-fetch",
        "rest-request",
        "camera-capture",
        "clipboard",
        "native-share",
        "fullscreen",
        "printing"
    };

    public static void main(String[] args) {
        List<String> failures = new ArrayList<String>();
        int passed = 0;
        HarnessSupport.initDisplay();
        HarnessSupport.install();
        for (int i = 0; i < PlaygroundExamples.SAMPLES.length; i++) {
            PlaygroundExamples.Sample sample = PlaygroundExamples.SAMPLES[i];
            if (sample.script == null) {
                continue;
            }
            try {
                PlaygroundRunner.compile(sample.script);
            } catch (PlaygroundRunner.CompileFailure f) {
                StringBuilder b = new StringBuilder();
                for (PlaygroundRunner.Diagnostic d : f.diagnostics) {
                    b.append(" [").append(d.line).append(':').append(d.column).append("] ").append(d.message);
                }
                failures.add(sample.title + ": does not compile:" + b);
            } catch (Exception e) {
                failures.add(sample.title + ": compiler failed: " + e);
            }
            checkDownload(sample.title, sample.script, null, failures);
        }
        checkDownload("no imports", "Form f = new Form(\"x\", BoxLayout.y());\nList<String> l = new ArrayList<>();\n"
                + "Log.p(\"\" + l);\n", "x", failures);
        checkDownload("a form in a listener", "Form main = new Form(\"Main\", BoxLayout.y());\nButton b = new Button(\"Go\");\n"
                + "b.addActionListener(e -> {\n    Form next = new Form(\"Next\", BoxLayout.y());\n    next.show();\n});\n"
                + "main.add(b);\nmain.show(); // now\n", "Main", failures);
        checkDownload("two forms, neither shown but by a listener", "Form main = new Form(\"Main\");\n"
                + "Form details = new Form(\"Details\");\nButton b = new Button(\"Go\");\n"
                + "b.addActionListener(e -> details.show());\nmain.add(b);\n", "Main", failures);
        checkDownload("a final expression", "Container root = new Container(BoxLayout.y());\nroot.add(new Label(\"x\"));\nroot",
                "PlaygroundSnippet", failures);
        checkDownload("names the download uses", "class PlaygroundProgram {}\nclass PlaygroundSnippet {}\nclass PlaygroundApp {}\n"
                + "int runPlaygroundScript() {\n    return 1;\n}\nreturn new Form(\"Names\");\n", "Names", failures);
        checkDownload("a last value that is no component", "Form f = new Form(\"Beside\");\n42", "Beside", failures);
        checkDownload("a last value that is no component, and ctx", "ctx.log(ctx.toString());\nForm f = new Form(\"Ctx\");\n42",
                "Ctx", failures);
        checkDownload("a last value among others", "Form first = new Form(\"First\");\nForm last = new Form(\"Last\");\nlast",
                "Last", failures);
        checkDownload("a form that is null", "Form first = null;\nForm actual = new Form(\"Actual\");\n", "Actual", failures);
        checkDownload("a form set to null", "Form first = new Form(\"Gone\");\nForm actual = new Form(\"Kept\");\nfirst = null;\n",
                "Kept", failures);
        checkDownload("a form declared as a component", "Component first = new Form(\"First\");\nForm second = new Form(\"Second\");\n",
                "First", failures);
        checkDownload("a form class of the script", "class Mine extends Form {\n    Mine() {\n        super(\"Mine\");\n    }\n}\n"
                + "Mine first = new Mine();\nForm second = new Form(\"Second\");\n", "Mine", failures);
        String sink = "class Sink {\n    void log(String s) {\n        new Form(s).show();\n    }\n}\n";
        checkDownload("a nested form class", "class Outer {\n    static class Mine extends Form {\n        Mine() {\n"
                + "            super(\"Nested\");\n        }\n    }\n}\nOuter.Mine first = new Outer.Mine();\n"
                + "Form second = new Form(\"Second\");\n", "Nested", failures);
        checkDownload("something else that is shown", "class Status {\n    void show() {\n    }\n}\n"
                + "Form f = new Form(\"Form\");\nStatus s = new Status();\ns.show();\n", "Form", failures);
        checkDownload("showBack()", "Form a = new Form(\"A\");\nForm b = new Form(\"B\");\nb.showBack();\n", "B", failures);
        checkDownload("show by reference", "Form a = new Form(\"A\");\nForm b = new Form(\"B\");\nRunnable r = b::show;\nr.run();\n",
                "B", failures);
        checkPreview("a Lifecycle", "import com.codename1.system.Lifecycle;\npublic class MyApp extends Lifecycle {\n"
                + "    public void runApp() {\n        new Form(\"App\").show();\n    }\n"
                + "    Object build() {\n        return new Label(\"No\");\n    }\n}\n", "App", failures);
        String app = "import com.codename1.system.Lifecycle;\npublic class MyApp extends Lifecycle {\n";
        checkPreview("a Lifecycle without runApp()", app + "}\n", "Hello", failures);
        checkPreview("a Lifecycle that calls its parent", app + "    public void init(Object context) {\n        super.init(context);\n"
                + "    }\n    public void start() {\n        super.start();\n    }\n"
                + "    public void runApp() {\n        super.runApp();\n        getTheme();\n        new Form(\"Own\").show();\n    }\n}\n",
                "Own", failures);
        checkPreview("a Lifecycle run by its parent", "import com.codename1.system.Lifecycle;\nabstract class Base extends Lifecycle {\n"
                + "    public void init(Object context) {\n        super.init(context);\n    }\n"
                + "    public void start() {\n        runApp();\n    }\n}\npublic class MyApp extends Base {\n    int inits;\n"
                + "    public void init(Object context) {\n        super.init(context);\n        inits++;\n    }\n"
                + "    public void runApp() {\n        launch(this);\n    }\n    static void launch(Lifecycle a) {\n"
                + "        a.init(null);\n        new Form(\"Runs \" + ((MyApp) a).inits).show();\n    }\n}\n", "Runs 2", failures);
        checkPreview("a Lifecycle with constructors", app + "    private final String name;\n    public MyApp() {\n        this(\"Made\");\n"
                + "    }\n    MyApp(String name) {\n        super();\n        this.name = name;\n    }\n"
                + "    protected void bindCrashProtection() {\n        bound = true;\n    }\n    boolean bound;\n"
                + "    public void runApp() {\n        new Form(name + bound).show();\n    }\n}\n", "Madetrue", failures);
        checkPreview("a plain Lifecycle", "com.codename1.system.Lifecycle l = new com.codename1.system.Lifecycle();\n"
                + "l.init(null);\nl.start();\n", "Hello", failures);
        checkPreview("a Lifecycle by reference", "interface Maker {\n    com.codename1.system.Lifecycle make();\n}\n"
                + "Maker m = com.codename1.system.Lifecycle::new;\nm.make().runApp();\n", "Hello", failures);
        checkPreview("a protected method from an inner class", "class Mine extends Form {\n    Mine() {\n        super(\"Size\");\n"
                + "        new Runnable() {\n            public void run() {\n                calcPreferredSize();\n            }\n"
                + "        }.run();\n    }\n}\nnew Mine().show();\n", "Size", failures);
        checkPreview("a Lifecycle with only start()", app + "    public void start() {\n        super.start();\n    }\n}\n",
                "Hello", failures);
        checkPreview("a Lifecycle without a name", "com.codename1.system.Lifecycle l = new com.codename1.system.Lifecycle() {\n"
                + "    public void runApp() {\n        new Form(\"Unnamed\").show();\n    }\n};\nl.init(null);\nl.start();\n",
                "Unnamed", failures);
        checkPreview("an application without Lifecycle", "import com.codename1.io.*;\nimport com.codename1.ui.plaf.*;\n"
                + "public class MyApp {\n    public void init(Object context) {\n        UIManager.initFirstTheme(\"/theme\");\n"
                + "        Log.bindCrashProtection(true);\n        CN.addNetworkErrorListener(e -> e.consume());\n    }\n"
                + "    public void start() {\n        new Form(\"Classic\").show();\n    }\n}\n", "Classic", failures);
        checkPreview("a form shown from inside another class", "class Mine extends Form {\n    Mine() {\n        super(\"Inner\");\n    }\n"
                + "    public void show() {\n        new Runnable() {\n            public void run() {\n"
                + "                Mine.super.show();\n            }\n        }.run();\n    }\n}\nnew Mine().show();\n",
                "Inner", failures);
        checkPreview("a Lifecycle after a class with start()", "class Game {\n    void start() {\n    }\n}\n"
                + app.replace("import com.codename1.system.Lifecycle;\n", "").replace("Lifecycle", "com.codename1.system.Lifecycle")
                + "    public void runApp() {\n        new Form(\"Game\").show();\n    }\n}\n", "Game", failures);
        checkPreview("a form that overrides show()", "class Mine extends Form {\n    Mine() {\n        super(\"Over\");\n    }\n"
                + "    public void show() {\n        super.show();\n    }\n}\nnew Mine().show();\n", "Over", failures);
        checkDownload("a Lifecycle through its parent", "import com.codename1.system.Lifecycle;\nabstract class Base extends Lifecycle {\n}\n"
                + "public class MyApp extends Base {\n    public void runApp() {\n        new Form(\"Child\").show();\n    }\n}\n",
                "Child", failures);
        checkPreview("a Lifecycle through its parent", "import com.codename1.system.Lifecycle;\nabstract class Base extends Lifecycle {\n}\n"
                + "public class MyApp extends Base {\n    public void runApp() {\n        new Form(\"Child\").show();\n    }\n}\n",
                "Child", failures);
        checkDownload("a field called ctx", sink + "class Holder {\n    Sink ctx = new Sink();\n}\nHolder h = new Holder();\n"
                + "h.ctx.log(\"Field\");\n", "Field", failures);
        checkDownload("a parameter called ctx", sink + "void go(Sink ctx) {\n    ctx.log(\"Parameter\");\n}\ngo(new Sink());\n",
                "Parameter", failures);
        checkDownload("a lambda's ctx", sink + "java.util.List<Sink> all = new java.util.ArrayList<>();\nall.add(new Sink());\n"
                + "all.forEach(ctx -> ctx.log(\"Lambda\"));\n", "Lambda", failures);
        checkDownload("one button", "// a comment\nButton b = new Button(\"Hi\");\n", "PlaygroundSnippet", failures);
        checkDownload("var", "var f = new Form(\"Var\");\n", "Var", failures);
        checkDownload("build(ctx)", "Component build(PlaygroundContext ctx) {\n    ctx.log(\"x\");\n"
                + "    Form f = new Form(\"Built\");\n    return f;\n}\n", "Built", failures);
        checkDownload("a helper method and a field", "private static final int GAP = 4;\nLabel row(String s) {\n"
                + "    return new Label(s + GAP);\n}\nForm f = new Form(\"Rows\", BoxLayout.y());\nf.add(row(\"a\"));\nf.show();\n",
                "Rows", failures);
        checkDownload("a script that returns", "Form f = new Form(\"Returned\");\nreturn f;\n", "Returned", failures);
        String returned = "Form first = new Form(\"First\");\nfirst.show();\n";
        checkDownload("a script that returns an array", returned + "return new Object[] {new Form(\"Wrong\")};\n", "First", failures);
        checkDownload("a script that may return an array", returned
                + "if (first != null) {\n    return new Object[] {new Form(\"Wrong\"), first};\n}\nnew Form(\"Last\");\n", "First", failures);
        checkDownload("a script that may return", "Form f = new Form(\"Kept\");\nif (f == null) {\n    return null;\n}\nint n = 1;\n",
                "Kept", failures);
        checkDownload("a script that always returns", "int x = 1;\nif (x > 0) {\n    return new Form(\"Either\");\n} else {\n"
                + "    return new Form(\"Or\");\n}\n", "Either", failures);
        checkDownload("a script that returns from a try", "try {\n    Thread.sleep(1);\n    return new Form(\"Tried\");\n"
                + "} catch (Exception e) {\n    return null;\n}\n", "Tried", failures);
        checkDownload("a checked exception", "Thread.sleep(1);\nForm f = new Form(\"Checked\");\n", "Checked", failures);
        checkDownload("ctx in the script", "Form f = new Form(ctx.getTheme() == null ? \"Ctx\" : \"Ctx\");\nf.show();\n",
                "Ctx", failures);
        checkDownload("ctx in a method and a class", "Label title() {\n    return new Label(ctx.getTheme() == null ? \"a\" : \"b\");\n}\n"
                + "class Item {\n    String name = ctx.getTheme() == null ? \"Item\" : \"Item\";\n}\n"
                + "Form f = new Form(new Item().name);\nf.add(title());\nf.show();\n", "Item", failures);
        checkSettings(failures);
        checkDownload("a result after another form", "Form first = new Form(\"First\");\nfirst.show();\n"
                + "Form form = new Form(\"Result\");\nform;\n", "Result", failures);
        checkDownload("a returned form after another", "Form first = new Form(\"First\");\nfirst.show();\n"
                + "return new Form(\"Returned\");\n", "Returned", failures);
        checkDownload("a returned component of the form that is showing", "Form first = new Form(\"First\");\n"
                + "Label child = new Label(\"Child\");\nfirst.add(child);\nfirst.show();\nchild;\n", "PlaygroundSnippet", failures);
        checkDownload("a returned content pane of the form that is showing", "Form first = new Form(\"First\");\n"
                + "first.show();\nreturn first.getContentPane();\n", "First", failures);
        checkDownload("the preview root", "ctx.getPreviewRoot().add(BorderLayout.CENTER, new Label(\"Hello\"));\n"
                + "if (ctx.getPreviewRoot().getComponentCount() != 1) {\n    throw new RuntimeException(\"another root\");\n}\n"
                + "return ctx.getPreviewRoot();\n", "PlaygroundSnippet", failures);
        if (PlaygroundJavaProgram.CONTEXT_SOURCE.indexOf("return previewRoot;") < 0) {
            // The run above has the Playground's own context.
            failures.add("the downloaded context has no preview root of its own");
        }
        checkDownload("ctx.log in a literal", "// ctx.log(1)\nctx.log(\"x\");\nnew Form(\"ctx.log(\").show();\n",
                "ctx.log(", failures);
        checkDownload("public in an annotation", "import com.codename1.system.Lifecycle;\n"
                + "@SuppressWarnings(\"public\") class Helper {}\npublic class MyApp extends Lifecycle {\n"
                + "    public void runApp() {\n        new Form(\"Public\").show();\n    }\n}\n", "Public", failures);
        checkDownload("an escaped line break", "int a = 1; // comment\\u000aint b = 2;\nnew Form(\"Break\" + (a + b)).show();\n",
                "Break3", failures);
        checkDownload("a component subclass inside nested boxes", "Form f = new Form(\"Boxes\", BoxLayout.y());\n"
                + "f.add(BoxLayout.encloseY(BoxLayout.encloseX(new Button(\"Go\") {\n"
                + "    protected Dimension calcPreferredSize() {\n        Dimension d = super.calcPreferredSize();\n"
                + "        Runnable r = () -> d.setWidth(200);\n        r.run();\n        return d;\n    }\n})));\n"
                + "f.show();\n", "Boxes", failures);
        checkDownload("no final semicolon", "Form f = new Form(\"Hi\");\nf.show() // now", "Hi", failures);
        checkDownload("a method after the return", "Form f = new Form(\"Early\");\nf.add(row(\"x\"));\nreturn f;\n"
                + "Label row(String s) {\n    return new Label(s);\n}\n", "Early", failures);
        checkDownload("a method called run", "void run() {\n    new Form(\"Run\" + (ctx.getTheme() == null ? \"\" : \"\")).show();\n}\n"
                + "run();\n", "Run", failures);
        checkDownload("ctx.setTitle", "ctx.setTitle(\"Demo\");\nForm f = new Form(\"Titled\");\nf.show();\n", "Titled", failures);
        checkDownload("ctx in a Lifecycle", "import com.codename1.system.Lifecycle;\npublic class MyApp extends Lifecycle {\n"
                + "    public void runApp() {\n        new Form(ctx.getTheme() == null ? \"App\" : \"App\").show();\n    }\n}\n",
                "App", failures);
        checkDownload("start() in the script", "Form f;\nvoid start() {\n    new Form(\"Started\").show();\n}\n",
                "Started", failures);
        checkDownload("a class after another", "class Item {\n    String name = \"Item\";\n}\n"
                + "public final class MyApp {\n    private Form f;\n    void init() {\n        f = new Form(new Item().name);\n    }\n"
                + "    public Form start() {\n        return f;\n    }\n}\n", "Item", failures);
        checkDownload("a package", "package my.app;\nimport com.codename1.ui.*;\npublic class MyApp {\n"
                + "    public void init(Object o) {\n    }\n    public void start() {\n        new Form(\"Packed\").show();\n"
                + "    }\n}\n", "Packed", failures);
        checkDownload("a Lifecycle", "import com.codename1.system.Lifecycle;\nclass Helper {\n}\n"
                + "public class MyApp extends Lifecycle {\n    @Override\n    public void runApp() {\n"
                + "        new Form(\"Lifecycle\").show();\n    }\n}\n", "Lifecycle", failures);
        checkDownload("a text block", "Form f = new Form(\"Block\");\nLabel l = new Label(\"\"\"\n    a\n      b\"\"\");\nf.add(l);\n",
                "Block", failures);
        for (int i = 0; i < SLUGS.length; i++) {
            String slug = SLUGS[i];
            PlaygroundExamples.Sample sample = PlaygroundExamples.findBySlug(slug);
            if (sample == null) {
                failures.add(slug + ": sample not found");
                continue;
            }
            String error = evaluate(sample.script);
            if (error != null) {
                failures.add(sample.title + " (" + slug + "): " + error);
            } else {
                passed++;
                System.out.println("PASS: " + sample.title);
            }
        }

        if (!failures.isEmpty()) {
            System.out.println();
            System.out.println("FAILURES (" + failures.size() + "):");
            for (int i = 0; i < failures.size(); i++) {
                System.out.println("  - " + failures.get(i));
            }
            System.out.flush();
            // Display.init() starts the non-daemon EDT, which keeps the JVM
            // alive after main() returns; exit explicitly like the sibling
            // harnesses so the build doesn't hang.
            System.exit(1);
        }
        System.out.println();
        System.out.println("All " + passed + " sample scripts evaluated cleanly.");
        System.out.flush();
        System.exit(0);
    }

    /// The build compiles the CSS only when the settings say so, and wants an icon and a version.
    private static void checkSettings(List<String> failures) {
        try {
            Map<String, byte[]> files = new PlaygroundProjectExporter().projectFiles("new Form().show();",
                    PlaygroundLanguage.JAVA, "Button { color: red; }");
            Properties settings = new Properties();
            settings.load(new ByteArrayInputStream(files.get("common/codenameone_settings.properties")));
            if (!"true".equals(settings.getProperty("codename1.cssTheme"))
                    || !files.containsKey("common/" + settings.getProperty("codename1.icon"))
                    || settings.getProperty("codename1.version") == null
                    || !"17".equals(settings.getProperty("codename1.arg.java.version"))
                    || !"PlaygroundSnippet".equals(settings.getProperty("codename1.mainName"))
                    || !"com.cn1.playground.snippet".equals(settings.getProperty("codename1.packageName"))
                    || !new String(files.get("common/src/main/css/theme.css"), "UTF-8").contains("color: red")) {
                failures.add("download settings: " + settings);
            }
        } catch (Exception e) {
            failures.add("download settings: " + e);
        }
    }

    private static void checkPreview(String title, String script, String shows, List<String> failures) {
        java.util.Hashtable<String, Object> mark = new java.util.Hashtable<>();
        mark.put("@harnessMark", "here");
        UIManager.getInstance().addThemeProps(mark);
        PlaygroundContext context = HarnessSupport.context(new ArrayList<String>());
        PlaygroundRunner.RunResult[] result = new PlaygroundRunner.RunResult[1];
        Display.getInstance().callSeriallyAndWait(() -> result[0] = new PlaygroundRunner().run(script, context));
        Component shown = result[0].getComponent();
        if (Display.getInstance().getCurrent() != context.getHostForm()) {
            failures.add(title + " takes the Playground's place");
        }
        if (UIManager.getInstance().getThemeConstant("harnessMark", null) == null) {
            failures.add(title + " replaces the Playground's theme");
        }
        if (!(shown instanceof Form) || !shows.equals(((Form) shown).getTitle())) {
            failures.add(title + " is not previewed: " + HarnessSupport.summarize(result[0]));
        }
    }

    /// The project Download makes of a script is plain Java: it has to compile without
    /// what the Playground adds, and to show the form the preview shows when a title says which.
    static void checkDownload(String title, String script, String shows, List<String> failures) {
        try {
            JavaCompiler compiler = new JavaCompiler(PlaygroundApi.library());
            String root = "common/src/main/java/";
            String main = null;
            for (Map.Entry<String, byte[]> file : new PlaygroundProjectExporter()
                    .projectFiles(script, PlaygroundLanguage.JAVA, "").entrySet()) {
                if (file.getKey().startsWith(root)) {
                    String source = new String(file.getValue(), "UTF-8");
                    compiler.addSource(file.getKey().substring(root.length()), source);
                    main = file.getKey().contains("/snippet/") ? source : main;
                }
            }
            int before = failures.size();
            for (Diagnostic d : compiler.compile().getDiagnostics()) {
                if (d.error) {
                    failures.add(title + ": the downloaded project does not compile: " + d.file + ":" + d.line
                            + " " + d.message + "\n" + main);
                }
            }
            if (shows == null || failures.size() > before) {
                return;
            }
            // An application starts with nothing showing; this harness has a form up already.
            int at = main.indexOf("public class ") + "public class ".length();
            String name = main.substring(at, main.indexOf(' ', at));
            String run = main.replace("com.codename1.ui.Display.getInstance().getCurrent()",
                            "com.codenameone.playground.PlaygroundGlobals.ctx.getShownForm()")
                    .replace("import static com.codenameone.playground.PlaygroundContext.ctx",
                            "import static com.codenameone.playground.PlaygroundGlobals.ctx")
                    .replace("\npublic class " + name, "\nclass StartDownload {\n    void start() {\n        new " + name
                            + "().runApp();\n    }\n}\n\npublic class " + name);
            PlaygroundContext context = HarnessSupport.context(new ArrayList<String>());
            PlaygroundRunner.RunResult[] result = new PlaygroundRunner.RunResult[1];
            Display.getInstance().callSeriallyAndWait(() -> result[0] = new PlaygroundRunner().run(run, context));
            Form shown = context.getShownForm();
            if (shown == null || !shows.equals(shown.getTitle())) {
                failures.add(title + ": the downloaded project shows " + (shown == null ? "nothing" : shown.getTitle())
                        + " " + HarnessSupport.summarize(result[0]) + "\n" + main);
            }
        } catch (Exception e) {
            failures.add(title + ": download failed: " + e);
        }
    }

    private static String evaluate(String script) {
        HarnessSupport.initDisplay();
        HarnessSupport.install();
        Form host = new Form("Host", new BorderLayout());
        Container preview = new Container(new BorderLayout());
        host.add(BorderLayout.CENTER, preview);
        host.show();

        PlaygroundContext context = new PlaygroundContext(host, preview, null,
                new PlaygroundContext.Logger() {
                    public void log(String message) {
                    }
                });

        PlaygroundRunner.RunResult result;
        try {
            result = new PlaygroundRunner().run(script, context);
        } catch (Throwable t) {
            return "threw " + t.getClass().getSimpleName() + ": " + t.getMessage();
        }

        List<PlaygroundRunner.Diagnostic> diagnostics = result.getDiagnostics();
        for (int i = 0; i < diagnostics.size(); i++) {
            if ("error".equalsIgnoreCase(diagnostics.get(i).severity)) {
                return diagnostics.get(i).message;
            }
        }
        if (result.getComponent() == null) {
            return "no preview component produced";
        }
        return null;
    }
}
