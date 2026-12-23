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
package com.codename1.tools.codemodel;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CodeModelTest {
    @TempDir
    File tmp;

    private static void write(File root, String path, String text) throws IOException {
        File f = new File(root, path);
        f.getParentFile().mkdirs();
        Files.write(f.toPath(), text.getBytes(StandardCharsets.UTF_8));
    }

    private static CodeModel.Method method(CodeModel model, String type, String name, int arity) {
        CodeModel.Type t = model.typesByName.get(type);
        assertNotNull(t, type);
        for (CodeModel.Method m : t.methods) {
            if (m.name.equals(name) && m.paramTypes.size() == arity) {
                return m;
            }
        }
        throw new AssertionError("no " + type + "#" + name + "/" + arity);
    }

    private static List<String> calls(CodeModel.Method m) {
        List<String> out = new ArrayList<String>();
        for (CodeModel.Method c : m.calls) {
            out.add(c.owner.name + "." + c.name + "/" + c.paramTypes.size());
        }
        return out;
    }

    private File fixture() throws IOException {
        File root = new File(tmp, "proj");
        write(root, "src/a/Display.java", "package a;\n"
                + "public class Display {\n"
                + "    static Display instance;\n"
                + "    public static Display getInstance() { return instance; }\n"
                + "    public void callSerially(Runnable r) { }\n"
                + "    public Impl impl() { return null; }\n"
                + "    public static class Impl {\n"
                + "        public void flush() { }\n"
                + "        public native void nativeFlush(int x);\n"
                + "    }\n"
                + "}\n");
        write(root, "src/a/Base.java", "package a;\n"
                + "public abstract class Base {\n"
                + "    public void paint() { }\n"
                + "    public void paint(int x) { }\n"
                + "}\n");
        write(root, "src/b/Util.java", "package b;\n"
                + "public final class Util {\n"
                + "    public static int twice(int v) { return v * 2; }\n"
                + "}\n");
        write(root, "src/b/Widget.java", "package b;\n"
                + "import a.Base;\n"
                + "import a.Display;\n"
                + "import static b.Util.twice;\n"
                + "public class Widget extends Base {\n"
                + "    private Display display;\n"
                + "    @Override public void paint() {\n"
                + "        Display.getInstance().callSerially(null);\n"
                + "        display.impl().flush();\n"
                + "        Display.Impl local = null;\n"
                + "        local.flush();\n"
                + "        super.paint(1);\n"
                + "        int t = twice(3);\n"
                + "        if (t > 2 && t < 9) { helper(); }\n"
                + "        new Widget();\n"
                + "    }\n"
                + "    void helper() { }\n"
                + "}\n");
        write(root, "native/a_Display_Impl.m", "#include \"x.h\"\n"
                + "JAVA_VOID a_Display_Impl_nativeFlush___int(CODENAME_ONE_THREAD_STATE, JAVA_OBJECT me, JAVA_INT x) {\n"
                + "    if (x) { other(); }\n"
                + "}\n"
                + "@implementation Foo\n"
                + "- (void)viewDidLoad:(BOOL)animated {\n"
                + "}\n"
                + "@end\n");
        return root;
    }

    @Test
    void approvalFingerprintIgnoresReformattingButNotLiterals() {
        String base = "int f() { return g(\"a b\", ' '); }";
        assertEquals(Approvals.hash(base), Approvals.hash("int f()\n{\n    return g(\"a b\",' ');\n}"));
        assertFalse(Approvals.hash(base).equals(Approvals.hash("int f() { return g(\"ab\", ' '); }")));
        assertFalse(Approvals.hash(base).equals(Approvals.hash("int f() { return g(\"a b\", '\\t'); }")));
        // A string after a line comment still counts its spaces.
        assertFalse(Approvals.hash("// note\nlog(\"a b\");\n").equals(Approvals.hash("// note\nlog(\"ab\");\n")));
        // A comment with an apostrophe can be reflowed; a text block's spaces count.
        assertEquals(Approvals.hash("// don't  do this\nint x;"), Approvals.hash("//   don't do this\n  int x;"));
        assertFalse(Approvals.hash("String s = \"\"\"\n  a b\n\"\"\";").equals(
                Approvals.hash("String s = \"\"\"\n  ab\n\"\"\";")));
    }

    @Test
    void resolvesReceiversOverloadsAndStaticImports() throws IOException {
        CodeModel model = new ProjectScanner(fixture()).scan();
        CodeModel.Method paint = method(model, "b.Widget", "paint", 0);
        List<String> c = calls(paint);
        assertTrue(c.contains("Display.getInstance/0"), c.toString());
        assertTrue(c.contains("Display.callSerially/1"), "a chain types through a return type: " + c);
        assertTrue(c.contains("Impl.flush/0"), "a field, a method and a nested type: " + c);
        assertTrue(c.contains("Base.paint/1"), "super call picks the overload by arity: " + c);
        assertFalse(c.contains("Base.paint/0"), c.toString());
        assertTrue(c.contains("Util.twice/1"), "static import: " + c);
        assertTrue(c.contains("Widget.helper/0"), c.toString());
        assertTrue(c.contains("Widget.<init>/0") || model.typesByName.get("b.Widget").dependencies.size() > 0);
        assertEquals(3, paint.complexity, "1, plus one if and one &&");
        assertTrue(paint.overrides.contains(method(model, "a.Base", "paint", 0)));
        assertTrue(method(model, "a.Display", "callSerially", 1).callers.contains(paint));
        CodeModel.Type widget = model.typesByName.get("b.Widget");
        assertEquals("a.Base", widget.superType.qualifiedName);
        assertEquals(7, paint.line);
        assertEquals(16, paint.endLine);
    }

    @Test
    void linksParparVmNativesAndFindsObjcMethods() throws IOException {
        CodeModel model = new ProjectScanner(fixture()).scan();
        CodeModel.NativeFunction nf = null;
        boolean objc = false;
        for (CodeModel.NativeFunction f : model.natives) {
            if (f.name.startsWith("a_Display_Impl_nativeFlush")) {
                nf = f;
            }
            objc |= "-viewDidLoad:".equals(f.name);
        }
        assertNotNull(nf);
        assertEquals(2, nf.line);
        assertEquals(4, nf.endLine);
        assertEquals("nativeFlush", nf.javaMethod.name);
        assertTrue(objc);
    }

    @Test
    void queriesAnswerAsJson() throws IOException {
        ModelQueries q = new ModelQueries(new ProjectScanner(fixture()).scan());
        assertTrue(q.answer("type b.Widget").contains("\"q\":\"a.Base\""));
        assertTrue(q.answer("method b.Widget#paint").contains("\"callees\""));
        assertTrue(q.answer("search twice").contains("\"n\":\"twice\""));
        assertTrue(q.answer("diff").contains("error"));
        assertTrue(q.answer("nonsense").contains("error"));
        assertTrue(q.answer("packages").contains("[\"b\",\"a\","));
    }

    private static void git(File dir, String... args) throws IOException {
        String[] all = new String[args.length + 4];
        all[0] = "-c";
        all[1] = "user.email=test@example.com";
        all[2] = "-c";
        all[3] = "user.name=test";
        System.arraycopy(args, 0, all, 4, args.length);
        Git.run(dir, all);
    }

    @Test
    void marksBranchChangesWithRootInSubdirectory() throws IOException {
        File repo = new File(tmp, "repo");
        File app = new File(repo, "app");
        write(app, "src/p/Keep.java", "package p;\npublic class Keep {\n    void a() {\n        b();\n    }\n"
                + "    void b() {\n    }\n    void gone() {\n    }\n}\n");
        write(app, "src/p/Dead.java", "package p;\npublic class Dead {\n}\n");
        git(repo, "init", "-q", "-b", "main");
        git(repo, "add", "-A");
        git(repo, "commit", "-q", "-m", "base");
        git(repo, "checkout", "-q", "-b", "topic");
        write(app, "src/p/Keep.java", "package p;\npublic class Keep {\n    void a() {\n        b();\n    }\n"
                + "    void b() {\n        int x = 1;\n    }\n    void fresh() {\n    }\n}\n");
        new File(app, "src/p/Dead.java").delete();
        write(app, "src/p/Untracked.java", "package p;\nclass Untracked {\n    void u() {\n        new Keep().b();\n    }\n}\n");

        CodeModel model = new ProjectScanner(app).scan();
        new GitChanges(model).apply("main");
        Impact.compute(model, Impact.DEFAULT_DEPTH);

        assertEquals("M", model.filesByPath.get("src/p/Keep.java").change);
        assertEquals("A", model.filesByPath.get("src/p/Untracked.java").change,
                "untracked files count when the root is below the git top level");
        assertEquals("M", method(model, "p.Keep", "b", 0).change);
        assertNull(method(model, "p.Keep", "a", 0).change);
        assertEquals(1, method(model, "p.Keep", "a", 0).impact, "a calls the changed b");
        assertEquals("A", method(model, "p.Keep", "fresh", 0).change);
        boolean gone = false;
        boolean dead = false;
        for (CodeModel.Removed r : model.removed) {
            gone |= "gone()".equals(r.signature);
            dead |= "p.Dead".equals(r.owner);
        }
        assertTrue(gone, "a removed method is recorded");
        assertTrue(dead, "a deleted file's types are recorded");
    }

    @Test
    void renamedFileUnderAPathWithASpaceDiffsAgainstItsOldName() throws IOException {
        File repo = new File(tmp, "spaced");
        File app = new File(repo, "My App");
        StringBuilder body = new StringBuilder("package p;\npublic class Old {\n");
        for (int i = 0; i < 8; i++) {
            body.append("    void m").append(i).append("() {\n    }\n");
        }
        body.append("}\n");
        write(app, "src/p/Old.java", body.toString());
        write(app, "src/p/Edited.java", "package p;\nclass Edited {\n    void e() {\n    }\n}\n");
        String moved = "package p;\nclass Moved {\n    void a() {\n    }\n    void b() {\n    }\n}\n";
        write(app, "src/p/Moved.java", moved);
        git(repo, "init", "-q", "-b", "main");
        git(repo, "add", "-A");
        git(repo, "commit", "-q", "-m", "base");
        git(repo, "checkout", "-q", "-b", "topic");
        new File(app, "src/p/Old.java").delete();
        write(app, "src/p/New.java", body.toString().replace("class Old", "class New"));
        write(app, "src/p/Edited.java", "package p;\nclass Edited {\n    void e() {\n        int x = 1;\n    }\n}\n");
        new File(app, "src/p/Moved.java").delete();
        write(app, "src/p/sub/Moved.java", moved);
        git(repo, "add", "-A");

        CodeModel model = new ProjectScanner(app).scan();
        new GitChanges(model).apply("main");

        assertEquals("M", model.filesByPath.get("src/p/Edited.java").change,
                "git ends a header with a TAB when the path holds a space");
        assertEquals("M", method(model, "p.Edited", "e", 0).change);
        assertEquals("M", model.filesByPath.get("src/p/sub/Moved.java").change,
                "a rename with no edit has no hunks but is still a change");
        String diff = FileDiff.of(model, "src/p/New.java");
        int added = diff.split("\\[\"\\+\"", -1).length - 1;
        assertEquals(1, added, "only the renamed class line is new: " + diff);
    }

    /// A bundle, a form's file and what a stylesheet imports are why a screen changed as well.
    @Test
    void theDiffOfAFileThatIsNoCode() throws IOException {
        File repo = new File(tmp, "bundle");
        write(repo, "src/p/A.java", "package p;\nclass A {\n}\n");
        write(repo, "l10n/Bundle.properties", "pay=Pay\ntotal=Total\n");
        write(repo, "l10n/Same.properties", "a=b\n");
        write(repo, "l10n/Gone.properties", "g=h\n");
        write(repo, "l10n/One [1].properties", "n=1\n");
        git(repo, "init", "-q", "-b", "main");
        git(repo, "add", "-A");
        git(repo, "commit", "-q", "-m", "base");
        write(repo, "l10n/Bundle.properties", "pay=Pay now\ntotal=Total\n");
        write(repo, "l10n/One [1].properties", "n=2\n");
        assertTrue(new File(repo, "l10n/Gone.properties").delete());
        write(repo, "l10n/New.properties", "x=y\n");
        write(repo, "l10n/Staged.properties", "x=y\n");
        write(repo, "l10n/picture.bin", "a\0b");
        git(repo, "add", "l10n/Staged.properties");
        write(tmp, "outside.properties", "secret=1\n");

        CodeModel model = new ProjectScanner(repo).scan();
        assertTrue(FileDiff.of(model, "l10n/Bundle.properties").contains("[\" \",1,1,\"pay=Pay now\"]"),
                "without a base");
        new GitChanges(model).apply("main");
        String diff = FileDiff.of(model, "l10n/Bundle.properties");
        assertTrue(diff.contains("\"ch\":\"M\"") && diff.contains("[\"-\",1,0,\"pay=Pay\"]")
                && diff.contains("[\"+\",0,1,\"pay=Pay now\"]") && diff.contains("[\" \",2,2,\"total=Total\"]"), diff);
        for (String added : new String[]{"New", "Staged"}) {
            diff = FileDiff.of(model, "l10n/" + added + ".properties");
            assertTrue(diff.contains("\"ch\":\"A\"") && diff.contains("[\"+\",0,1,\"x=y\"]"), diff);
        }
        diff = FileDiff.of(model, "l10n/Same.properties");
        assertTrue(diff.contains("\"ch\":\"\"") && diff.contains("[\" \",1,1,\"a=b\"]"), diff);
        for (String no : new String[]{"../outside.properties", "l10n/../../outside.properties",
            new File(tmp, "outside.properties").getPath(), "", "l10n", "l10n/None.properties", "l10n/picture.bin",
            ":(top)l10n/Gone.properties", "l10n/G*.properties"}) {
            assertTrue(FileDiff.of(model, no).contains("\"error\""), no);
        }
        // What names it as it was called is told.
        assertTrue(FileDiff.of(model, "l10n/Gone.properties").contains("\"ch\":\"D\""));
        diff = FileDiff.of(model, "l10n/One [1].properties");
        assertTrue(diff.contains("\"ch\":\"M\"") && diff.contains("[\"+\",0,1,\"n=2\"]"), diff);
    }

    /// The screens are compared with a commit whether or not the code was indexed against one.
    @Test
    void theDiffSinceACommit() throws IOException {
        File repo = new File(tmp, "since");
        write(repo, "app/src/My Row.java", "class Row {\n}\n");
        write(repo, "app/src/A.java", "class A {\n    int a = 1;\n}\n");
        write(repo, "app/l10n/Bundle.properties", "pay=Pay\n");
        git(repo, "init", "-q", "-b", "main");
        git(repo, "add", "-A");
        git(repo, "commit", "-q", "-m", "base");
        String first = Git.run(repo, "rev-parse", "HEAD").trim();
        write(repo, "app/src/A.java", "class A {\n    int a = 2;\n}\n");
        git(repo, "commit", "-q", "-a", "-m", "two");
        assertTrue(new File(repo, "app/src/My Row.java").delete());
        write(repo, "app/l10n/Bundle.properties", "pay=Pay now\n");
        write(repo, "app/src/New.java", "class New {\n}\n");

        CodeModelSession s = CodeModelSession.open(new File(repo, "app").getPath(), null);
        String was = "[\"-\",2,0,\"    int a = 1;\"]";
        assertFalse(s.ask("filediff src/A.java").contains(was), "without a base");
        assertTrue(s.ask("filediffsince " + first + " src/A.java").contains(was));
        assertFalse(s.ask("filediffsince " + Git.run(repo, "rev-parse", "HEAD").trim() + " src/A.java").contains(was));
        assertTrue(s.ask("filediffsince " + first + " l10n/Bundle.properties").contains("[\"-\",1,0,\"pay=Pay\"]"));
        assertTrue(s.ask("filediffsince " + first + " src/New.java").contains("[\"+\",0,1,\"class New {\"]"));
        // Moved to another package with an edit, it is that class and not a new one.
        write(repo, "app/src/p/Moved.java", "package p;\nclass Moved {\n    int one = 1;\n    int two = 2;\n"
                + "    int three = 3;\n    int four = 4;\n    int five = 5;\n}\n");
        git(repo, "add", "app/src/p");
        git(repo, "commit", "-q", "-m", "three");
        String third = Git.run(repo, "rev-parse", "HEAD").trim();
        assertTrue(new File(repo, "app/src/q").mkdirs());
        git(repo, "mv", "app/src/p/Moved.java", "app/src/q/Moved.java");
        write(repo, "app/src/q/Moved.java", "package q;\nclass Moved {\n    int one = 1;\n    int two = 2;\n"
                + "    int three = 3;\n    int four = 4;\n    int five = 5;\n}\n");
        String renamed = s.ask("filediffsince " + third + " src/q/Moved.java");
        assertTrue(renamed.contains("\"ch\":\"M\"") && renamed.contains("[\"-\",1,0,\"package p;\"]")
                && renamed.contains("[\" \",2,2,\"class Moved {\"]"), renamed);
        if (String.valueOf(System.getProperty("sun.jnu.encoding")).startsWith("UTF")) {
            write(repo, "app/l10n/\u00dcber.properties", "a=1\nb=2\nc=3\nd=4\n");
            git(repo, "add", "-A");
            git(repo, "commit", "-q", "-m", "four");
            String fourth = Git.run(repo, "rev-parse", "HEAD").trim();
            git(repo, "mv", "app/l10n/\u00dcber.properties", "app/l10n/\u00dcbers.properties");
            write(repo, "app/l10n/\u00dcbers.properties", "a=1\nb=2\nc=3\nd=5\n");
            String umlaut = s.ask("filediffsince " + fourth + " l10n/\u00dcbers.properties");
            assertTrue(umlaut.contains("[\"-\",4,0,\"d=4\"]"), umlaut);
        }
        String deleted = s.ask("filediffsince " + first + " src/My Row.java");
        assertTrue(deleted.contains("\"ch\":\"D\"") && deleted.contains("[\"-\",1,0,\"class Row {\"]"), deleted);
        for (String no : new String[]{"src/My Row.java", "HEAD src/A.java", "--output=x src/A.java", first,
                first + " src/None.java", first + " ../app", "0000000000 src/A.java"}) {
            assertTrue(s.ask("filediffsince " + no).contains("\"error\""), no);
        }
    }

    @Test
    void highlightsRankAReworkedMethodAboveNewBoilerplate() throws IOException {
        File repo = new File(tmp, "hl");
        write(repo, "src/p/Router.java", "package p;\npublic class Router {\n    int route(int x) {\n"
                + "        return send(x);\n    }\n    int send(int x) {\n        return x;\n    }\n}\n");
        write(repo, "src/p/Caller.java", "package p;\nclass Caller {\n    int go() {\n"
                + "        return new Router().route(1);\n    }\n}\n");
        git(repo, "init", "-q", "-b", "main");
        git(repo, "add", "-A");
        git(repo, "commit", "-q", "-m", "base");
        write(repo, "src/p/Router.java", "package p;\npublic class Router {\n    int route(int x) {\n"
                + "        if (x < 0) {\n            return drop(x);\n        }\n        for (int i = 0; i < x; i++) {\n"
                + "            send(i);\n        }\n        return send(x);\n    }\n    int send(int x) {\n"
                + "        return x;\n    }\n    int drop(int x) {\n        return 0;\n    }\n"
                + "    int getX() {\n        return 1;\n    }\n}\n");

        CodeModel model = new ProjectScanner(repo).scan();
        new GitChanges(model).apply("main");
        List<Highlights.Item> items = new Highlights(model).rank();

        assertFalse(items.isEmpty(), "the reworked method is a highlight");
        Highlights.Item top = items.get(0);
        assertEquals("route", top.method.name);
        assertEquals("flow", top.kind);
        assertEquals("change", top.view);
        assertEquals(0, top.decisionsBefore);
        assertEquals(2, top.decisionsAfter);
        assertTrue(top.stepsAdded >= 4, "if, return, loop and call are new steps: " + top.stepsAdded);
        assertTrue(top.newCalls.contains("Router.drop"), String.valueOf(top.newCalls));
        assertTrue(top.ripple.contains("Caller.go"), "an untouched caller elsewhere runs the new code");
        for (Highlights.Item it : items) {
            assertFalse("getX".equals(it.method.name) || "drop".equals(it.method.name),
                    "a new method without branches is not a highlight: " + it.method.name);
        }
    }

    @Test
    void aBodyMovedIntoANewOverloadIsComparedWhereItWent() throws IOException {
        File repo = new File(tmp, "moved");
        String body = "        if (x < 0) {\n            return 0;\n        }\n        for (int i = 0; i < x; i++) {\n"
                + "            x += step(i);\n        }\n        return x;\n    }\n";
        write(repo, "src/p/Ex.java", "package p;\nclass Ex {\n    int await(int x) {\n" + body
                + "    int step(int i) {\n        return i;\n    }\n}\n");
        git(repo, "init", "-q", "-b", "main");
        git(repo, "add", "-A");
        git(repo, "commit", "-q", "-m", "base");
        write(repo, "src/p/Ex.java", "package p;\nclass Ex {\n    int await(int x) {\n        return await(x, true);\n"
                + "    }\n\n    int await(int x, boolean close) {\n        if (close) {\n            step(-1);\n        }\n"
                + body + "    int step(int i) {\n        return i;\n    }\n}\n");

        CodeModel model = new ProjectScanner(repo).scan();
        new GitChanges(model).apply("main");
        CodeModel.Method proxy = method(model, "p.Ex", "await", 1);
        CodeModel.Method moved = method(model, "p.Ex", "await", 2);
        assertEquals(moved, proxy.bodyMovedTo, "the old body lives in the new overload");
        assertEquals("M", moved.change);
        assertEquals("p.Ex#await(int)", moved.oldKey);

        List<Highlights.Item> items = new Highlights(model).rank();
        assertFalse(items.isEmpty());
        Highlights.Item top = items.get(0);
        assertEquals(moved, top.method, "the overload is the change, compared against the old body");
        assertEquals(0, top.stepsRemoved, "nothing of the old flow was lost");
        assertEquals(2, top.stepsAdded, "only the new if and its call");
        assertEquals(2, top.decisionsBefore);
        assertEquals(3, top.decisionsAfter);
        for (Highlights.Item it : items) {
            assertFalse(it.method == proxy, "the delegate is not reported as a deleted flow");
        }
    }

    @Test
    void lineOverlapWithoutACallIsNotADelegation() throws IOException {
        File repo = new File(tmp, "nodelegate");
        String body = "        if (x < 0) {\n            return 0;\n        }\n        for (int i = 0; i < x; i++) {\n"
                + "            x += step(i);\n        }\n        return x;\n    }\n";
        write(repo, "src/p/Ex.java", "package p;\nclass Ex {\n    int await(int x) {\n" + body
                + "    int step(int i) {\n        return i;\n    }\n}\n");
        git(repo, "init", "-q", "-b", "main");
        git(repo, "add", "-A");
        git(repo, "commit", "-q", "-m", "base");
        // await is rewritten in place; a new method that does not call back takes the old lines.
        write(repo, "src/p/Ex.java", "package p;\nclass Ex {\n    int await(int x) {\n        return 7;\n"
                + "    }\n\n    int other(int x) {\n" + body + "    int step(int i) {\n        return i;\n    }\n}\n");

        CodeModel model = new ProjectScanner(repo).scan();
        new GitChanges(model).apply("main");
        CodeModel.Method await = method(model, "p.Ex", "await", 1);
        assertNull(await.bodyMovedTo, "no call to the other method, so no delegation is claimed");
        assertEquals("p.Ex#await(int)", await.oldKey);
        assertEquals("A", method(model, "p.Ex", "other", 1).change);
    }

    @Test
    void aFlowChartGoesInsideCallbacks() {
        String text = "package p;\nclass Cb {\n    void load() {\n        ask(\"x\", r -> {\n"
                + "            if (r == null) {\n                return;\n            }\n            use(r);\n"
                + "        });\n    }\n    void ask(String q, java.util.function.Consumer<String> c) { }\n"
                + "    void use(String r) { }\n}\n";
        FlowNode flow = com.codename1.tools.javac.SourceOutliner.flow("Cb.java", text, 3);
        assertNotNull(flow);
        FlowNode call = flow.getBranches().get(0).get(0);
        assertEquals("call", call.getKind());
        assertEquals(1, call.getBranches().size(), "the lambda's body is a branch of the call");
        assertEquals("r ->", call.getBranchLabels().get(0));
        List<FlowNode> body = call.getBranches().get(0);
        assertEquals("if", body.get(0).getKind());
        assertEquals("call", body.get(1).getKind());
    }

    @Test
    void anApprovedMethodLeavesEveryAnswerUntilTheBranchChangesItAgain() throws IOException {
        File repo = new File(tmp, "ap");
        write(repo, "src/p/A.java", "package p;\npublic class A {\n    int one() {\n        return 1;\n    }\n"
                + "    int two() {\n        return 2;\n    }\n}\n");
        git(repo, "init", "-q", "-b", "main");
        git(repo, "add", "-A");
        git(repo, "commit", "-q", "-m", "base");
        write(repo, "src/p/A.java", "package p;\npublic class A {\n    int one() {\n        return 10;\n    }\n"
                + "    int two() {\n        return 20;\n    }\n}\n");
        CodeModelSession s = CodeModelSession.open(repo.getPath(), "main");
        String diff = s.ask("diff");
        assertTrue(diff.contains("\"k\":\"p.A#one()\""), diff);
        CodeModel.Method one = method(modelOf(s), "p.A", "one", 0);
        String fp = modelOf(s).approvals.fingerprint(one);

        s.ask("hide p.A#one()=" + fp);
        assertNull(method(modelOf(s), "p.A", "one", 0).change, "approved: no longer a change");
        assertEquals("M", method(modelOf(s), "p.A", "two", 0).change);
        assertEquals("M", modelOf(s).filesByPath.get("src/p/A.java").change, "two still changes the file");

        s.ask("hide p.A#one()=" + fp + "|p.A#two()=" + modelOf(s).approvals.fingerprint(method(modelOf(s), "p.A",
                "two", 0)));
        assertNull(modelOf(s).filesByPath.get("src/p/A.java").change, "every change approved: the file is quiet");

        s.ask("hide");
        assertEquals("M", method(modelOf(s), "p.A", "one", 0).change, "showing all brings it back");

        // Review feedback changes one() again: its old approval no longer matches.
        write(repo, "src/p/A.java", "package p;\npublic class A {\n    int one() {\n        return 11;\n    }\n"
                + "    int two() {\n        return 20;\n    }\n}\n");
        s.ask("reload");
        s.ask("hide p.A#one()=" + fp);
        assertEquals("M", method(modelOf(s), "p.A", "one", 0).change, "changed since approval: back for review");
    }

    @Test
    void aFlowDiffCarriesTheCommentsAndCommitsThatExplainIt() throws IOException {
        File repo = new File(tmp, "fn");
        write(repo, "src/p/A.java", "package p;\npublic class A {\n    int f(Object o) {\n"
                + "        // the old way\n        return 1;\n    }\n}\n");
        git(repo, "init", "-q", "-b", "main");
        git(repo, "add", "-A");
        git(repo, "commit", "-q", "-m", "base");
        git(repo, "checkout", "-q", "-b", "work");
        write(repo, "src/p/A.java", "package p;\npublic class A {\n    int f(Object o) {\n"
                + "        if (o == null) { // nothing to measure\n            return 0;\n        }\n"
                + "        return 2;\n    }\n}\n");
        git(repo, "commit", "-q", "-am", "Guard null inputs");
        CodeModelSession s = CodeModelSession.open(repo.getPath(), "main");
        String fd = s.ask("flowdiff p.A#f");
        assertTrue(fd.contains("\"comment\":\"nothing to measure\""), fd);
        assertTrue(fd.contains("\"subject\":\"Guard null inputs\""), "the commit that wrote the line: " + fd);
        assertTrue(fd.contains("\"oldNotes\":[{\"line\":5,\"comment\":\"the old way\"}]"),
                "the removed step's comment comes from the base: " + fd);
        assertTrue(fd.contains("\"commits\":[{"), fd);
    }

    private static CodeModel modelOf(CodeModelSession s) {
        return s.model();
    }
}
