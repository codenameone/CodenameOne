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
package com.codename1.tools.uimodel;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/// The audit loop as an agent drives it: the command line alone, over captures on disk.
class ReviewLoopTest {
    @TempDir
    Path tmp;
    private File before;
    private String text;
    private String errors;

    @BeforeEach
    void captureBefore() throws IOException {
        // The program prints canonical paths, and a temporary directory can be a link.
        before = new File(tmp.toFile().getCanonicalFile(), "before");
        new Screens.Side(before).add("Cart", Screens.form(), Screens.label(1, 0, "Total"))
                .add("Help", Screens.form(), Screens.label(1, 0, "Help")).add("Pay", "form", "needs an argument");
    }

    private int cli(String... args) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ByteArrayOutputStream err = new ByteArrayOutputStream();
        List<String> all = new ArrayList<String>(Arrays.asList(args));
        all.addAll(Arrays.asList("--root", tmp.toString(), "--out",
                tmp.resolve("target/cn1-ui-diff").toString()));
        int code = UiModelCLI.run(all.toArray(new String[0]), new PrintStream(out, true, "UTF-8"),
                new PrintStream(err, true, "UTF-8"));
        text = out.toString("UTF-8");
        errors = err.toString("UTF-8");
        return code;
    }

    private String page() throws IOException {
        return new String(Files.readAllBytes(tmp.resolve("target/cn1-ui-diff/index.html")), "UTF-8");
    }

    private int compare(String label, String... more) throws IOException {
        File after = new File(tmp.toFile(), "after-" + label);
        new Screens.Side(after).add("Cart", Screens.form(), Screens.label(1, 0, label))
                .add("Help", Screens.form(), Screens.label(1, 0, "Help")).add("Pay", "form", "needs an argument");
        List<String> args = new ArrayList<String>(Arrays.asList("compare", "--before", before.getPath(), "--after",
                after.getPath()));
        args.addAll(Arrays.asList(more));
        return cli(args.toArray(new String[0]));
    }

    private JSONObject cart() throws IOException {
        assertEquals(0, cli("json"));
        return new Report(new JSONObject(text)).find("Cart");
    }

    private String id() throws IOException {
        return Report.changes(cart()).get(0).getString("id");
    }

    @Test
    void differencesFailNothingUnlessExpectSaysSo() throws IOException {
        assertEquals(0, compare("Sum"));
        assertTrue(text.contains("CHANGED Cart (com.example.CartForm) [new]"), text);
        assertTrue(text.contains("UNCOVERED Pay"), "what nobody looked at has to be listed: " + text);
        assertEquals(0, compare("Sum", "--expect", "Cart"));
        assertEquals(1, compare("Sum", "--expect", "none"));
        assertTrue(errors.contains("not expected: Cart is changed"), errors);
        assertEquals(1, compare("Sum", "--expect", "Help"));
        assertEquals(0, compare("Total", "--expect", "none"));
    }

    @Test
    void aScreenThatCouldNotBeComparedFailsExpect() throws IOException {
        File after = new File(tmp.toFile(), "broken");
        new Screens.Side(after).add("Cart", "form", "NullPointerException")
                .add("Help", Screens.form(), Screens.label(1, 0, "Help"));
        assertEquals(1, cli("compare", "--before", before.getPath(), "--after", after.getPath(), "--expect", "Cart"));
        assertTrue(errors.contains("Cart is uncompared"), errors);
    }

    private int against(File after, String... more) throws IOException {
        List<String> args = new ArrayList<String>(Arrays.asList("compare", "--before", before.getPath(), "--after",
                after.getPath()));
        args.addAll(Arrays.asList(more));
        return cli(args.toArray(new String[0]));
    }

    /// There is nothing to compare it with, and it is what the change did all the same.
    @Test
    void aNewFormThatCannotBeShownIsAddedAndDecidedOn() throws IOException {
        File after = new File(tmp.toFile(), "crash");
        new Screens.Side(after).add("Cart", Screens.form(), Screens.label(1, 0, "Total"))
                .add("Help", Screens.form(), Screens.label(1, 0, "Help")).add("Pay", "form", "needs an argument")
                .add("New", "form", "java.lang.NullPointerException at com.example.New.<init>(New.java:9)");
        assertEquals(1, against(after, "--expect", "none"));
        assertTrue(text.contains("ADDED New [new]") && text.contains("NullPointerException"), text);
        assertEquals(0, against(after, "--expect", "New"));
        assertEquals(0, cli("approve", "New"));
        assertEquals(0, cli("show", "New"));
        assertTrue(text.contains("ADDED New [approved]"), text);
        assertEquals(0, against(after));
        assertTrue(text.contains("ADDED New [approved]"), text);
    }

    @Test
    void expectDoesNotCoverAnotherFormOfTheSameName() throws IOException {
        File was = new File(tmp.toFile(), "was");
        File now = new File(tmp.toFile(), "now");
        for (File side : new File[]{was, now}) {
            Screens.C words = Screens.label(1, 0, side.getName());
            new Screens.Side(side).of("com.example.CartForm", "CartForm", "ok", Screens.form(), words)
                    .of("com.example.old.CartForm", "com_example_old_CartForm", "ok",
                            Screens.form("com.example.old.CartForm"), words)
                    .of("com.example.a.Pay", "com_example_a_Pay", "ok", Screens.form("com.example.a.Pay"))
                    .of("com.example.b.Pay", "com_example_b_Pay", "ok", Screens.form("com.example.b.Pay"));
        }
        String[] args = {"compare", "--before", was.getPath(), "--after", now.getPath(), "--expect", "CartForm"};
        assertEquals(1, cli(args));
        assertTrue(errors.contains("not expected: com_example_old_CartForm"), errors);
        args[6] = "com.example.CartForm,com.example.old.CartForm";
        assertEquals(0, cli(args), errors);
        args[6] = "Pay";
        assertEquals(3, cli(args));
        assertTrue(errors.contains("Pay is several forms") && errors.contains("com.example.a.Pay"), errors);
    }

    @Test
    void nothingThatIsNotAComparisonsIsDeleted() throws IOException {
        File mine = new File(tmp.toFile(), "target/cn1-ui-diff/report/notes.txt");
        SourceChangesTest.write(mine, "mine");
        File drawn = new File(tmp.toFile(), "target/cn1-ui-diff/report/diff/marked.png");
        SourceChangesTest.write(drawn, "mine");
        assertEquals(0, compare("Sum"));
        assertEquals(0, compare("Sum again"));
        assertTrue(mine.isFile() && drawn.isFile(), "compare clears what it wrote, not the directory");
        File other = new File(tmp.toFile(), "other/index.html");
        SourceChangesTest.write(other, "mine");
        assertEquals(3, UiModelCLI.run(new String[]{"compare", "--before", before.getPath(), "--after",
            before.getPath(), "--out", other.getParent()}, System.out, System.err));
        SourceChangesTest.write(new File(tmp.toFile(), "codenameone_settings.properties"), "codename1.mainName=A\n");
        assertEquals(3, UiModelCLI.run(new String[]{"run", "--root", tmp.toString(), "--out", other.getParent()},
                System.out, System.err));
        assertEquals("mine", new String(java.nio.file.Files.readAllBytes(other.toPath()), "UTF-8"));
    }

    /// The build that started this was cancelled in the middle of a capture.
    @Test
    void whatWasStartedEndsWithTheProgram() throws Exception {
        final List<String> ends = java.util.Collections.synchronizedList(new ArrayList<String>());
        Thread running = new Thread() {
            @Override
            public void run() {
                try {
                    Proc.run(tmp.toFile(), new File(tmp.toFile(), "sleep.log"), Arrays.asList("sleep", "300"));
                    ends.add("ended");
                } catch (IOException e) {
                    ends.add(e.getMessage());
                }
            }
        };
        running.start();
        for (int i = 0; i < 200 && ends.isEmpty(); i++) {
            Proc.stopAll();
            Thread.sleep(50);
        }
        running.join(30_000);
        assertEquals(1, ends.size(), "still running");
    }

    @Test
    void ofSeveralApplicationsOneHasToBeNamed() throws IOException {
        for (String app : new String[]{"admin", "shop"}) {
            SourceChangesTest.write(new File(tmp.toFile(), app + "/codenameone_settings.properties"),
                    "codename1.packageName=com." + app + "\ncodename1.mainName=Main\n");
        }
        IOException several = org.junit.jupiter.api.Assertions.assertThrows(IOException.class,
                () -> new Project(tmp.toFile(), null).requireOnly());
        assertTrue(several.getMessage().contains("admin, shop"), several.getMessage());
        Project shop = new Project(tmp.toFile(), "shop");
        assertEquals("com.shop.Main", shop.mainClass);
        assertEquals("shop", shop.path());
        // A library has settings too, and a build leaves a copy of some. Neither can be meant.
        File one = new File(tmp.toFile(), "one");
        application(one, "shop", "shop");
        SourceChangesTest.write(new File(one, "charts/codenameone_settings.properties"),
                "codename1.packageName=com.charts\n");
        SourceChangesTest.write(new File(one, "build/codenameone_settings.properties"),
                "codename1.packageName=com.shop\ncodename1.mainName=Main\n");
        // Nor is it the application when it has the directory one usually has.
        SourceChangesTest.write(new File(one, "common/codenameone_settings.properties"),
                "codename1.packageName=com.widgets\n");
        assertEquals("shop", new Project(one, "shop").path());
        File usual = new File(tmp.toFile(), "library-and-app");
        SourceChangesTest.write(new File(usual, "common/codenameone_settings.properties"),
                "codename1.packageName=com.widgets\n");
        application(usual, "app", "shop");
        assertEquals("app", new Project(usual, null).path());
        Files.delete(new File(one, "common/codenameone_settings.properties").toPath());
        Project only = new Project(one, null);
        only.requireOnly();
        assertEquals("shop", only.path());
        // One that cannot be read may be another application.
        SourceChangesTest.write(new File(one, "zoo/codenameone_settings.properties"),
                "codename1.mainName=Zoo\nkey=C:\\users\\me\n");
        assertTrue(org.junit.jupiter.api.Assertions.assertThrows(IOException.class,
                () -> new Project(one, null).requireOnly()).getMessage().contains("shop, zoo"));
    }

    /// One that was added to a project of several would else be compared with another of them, and all
    /// of that one reported as changed into this.
    @Test
    void anApplicationIsComparedWithItselfOnly() throws IOException {
        File now = new File(tmp.toFile(), "now");
        for (String app : new String[]{"admin", "app", "courier", "shop"}) {
            application(now, app, app);
        }
        assertTrue(org.junit.jupiter.api.Assertions.assertThrows(IOException.class,
                () -> new Project(now, null).requireOnly()).getMessage().contains("admin, app, courier, shop"));
        // Each of them can be a repository of its own.
        SourceChangesTest.write(new File(now, "shop/.git"), "gitdir: ../.git/modules/shop\n");
        assertTrue(org.junit.jupiter.api.Assertions.assertThrows(IOException.class,
                () -> new Project(now, null).requireOnly()).getMessage().contains("admin, app, courier, shop"));
        File was = new File(tmp.toFile(), "was");
        application(was, "admin", "admin");
        application(was, "store", "shop");
        assertEquals("com.admin.Main", new Project(now, "admin").asOf(was).mainClass);
        assertEquals("store", new Project(now, "shop").asOf(was).path(), "it was moved");
        String none = org.junit.jupiter.api.Assertions.assertThrows(IOException.class,
                () -> new Project(now, "courier").asOf(was)).getMessage();
        assertTrue(none.contains("com.courier.Main is not in the project at the base") && none.contains("admin, store"),
                none);
        // It was moved, and another has the place it is in now.
        application(was, "shop", "other");
        assertEquals("store", new Project(now, "shop").asOf(was).path());
        // Its main class got another name, and nothing else is it.
        File renamed = new File(tmp.toFile(), "renamed");
        application(renamed, "shop", "before");
        application(renamed, "admin", "admin");
        assertEquals("shop", new Project(now, "shop").asOf(renamed).path());
        // The first one there was is not the second one, however alone it was.
        File one = new File(tmp.toFile(), "one");
        application(one, "admin", "admin");
        org.junit.jupiter.api.Assertions.assertThrows(IOException.class, () -> new Project(now, "courier").asOf(one));
        // Unless it is gone: then it is the one that has another place and another name.
        File old = new File(tmp.toFile(), "old");
        application(old, "store", "store");
        assertEquals("store", new Project(now, "shop").asOf(old).path());
        // One that was named is there however far down, and what was elsewhere is a copy of it.
        String deep = "a/b/c/d/e/f/shop";
        application(now, deep, "deep");
        application(old, deep, "deep");
        application(old, "store", "deep");
        assertEquals(deep, new Project(now, deep).asOf(old).path());
    }

    /// Gradle builds have them two directories down, and `HomeForm` of one is not that of the other.
    @Test
    void applicationsFurtherDownAreSeveralToo() throws IOException {
        File now = new File(tmp.toFile(), "gradle");
        application(now, "apps/admin", "admin");
        application(now, "apps/store", "shop");
        application(now, "apps/store/build/copy", "copy");
        application(now, "tools/src/test/projects/one", "one");
        SourceChangesTest.write(new File(now, "libs/maps/codenameone_settings.properties"), "codename1.arg.a=b\n");
        // One nobody asked about, with a path as Windows has it.
        SourceChangesTest.write(new File(now, "old/codenameone_settings.properties"), "a=C:\\users\\me\n");
        String broken = org.junit.jupiter.api.Assertions.assertThrows(IOException.class,
                () -> new Project(now, "old")).getMessage();
        assertTrue(broken.contains("codenameone_settings.properties cannot be read"), broken);
        assertEquals("{apps/admin=com.admin.Main, apps/store=com.shop.Main}",
                new Project(now, "apps/admin").applications().toString());
        UiDiffRun run = new UiDiffRun();
        run.root = now;
        run.module = "apps/admin";
        run.out = new File(now, "build/cn1-ui-diff");
        org.junit.jupiter.api.Assertions.assertThrows(IOException.class, run::run, "it is not in git");
        assertEquals(new File(now, "apps/admin/ui-review.jsonl").getCanonicalFile(), run.review.getCanonicalFile());
        // The verdicts stay where they are whatever else comes to be in the project.
        File usual = new File(tmp.toFile(), "usual");
        application(usual, "common", "shop");
        assertEquals(null, new Project(usual, null).reviewFile());
        application(usual, "samples/demo", "demo");
        application(usual, "app", "other");
        for (String path : new String[]{"common", "./common", "common/.", "../usual/common"}) {
            assertEquals(null, new Project(usual, path).reviewFile(), path);
        }
        assertEquals(new File(usual, "app/ui-review.jsonl"), new Project(usual, "app").reviewFile());
        assertEquals(new File(usual, "samples/demo/ui-review.jsonl"),
                new Project(usual, "./samples/demo").reviewFile());
        // Two marks of that one are reviewed where its other verdicts are.
        File mark = new File(tmp.toFile(), "mark");
        new Screens.Side(mark).add("Cart", Screens.form(), Screens.label(1, 0, "Total"));
        assertEquals(0, UiModelCLI.run(new String[]{"compare", "--root", usual.getPath(), "--module", "samples/demo",
            "--before", mark.getPath(), "--after", mark.getPath(), "--out", new File(usual, "out").getPath()},
                System.out, System.err));
        assertTrue(UiModelSession.open(new File(usual, "out")).json.getString("reviewFile")
                .endsWith("ui-review.jsonl"));
        assertTrue(UiModelSession.open(new File(usual, "out")).json.getString("reviewFile").contains("demo"));
        File was = new File(tmp.toFile(), "gradle-was");
        application(was, "apps/shop", "shop");
        assertEquals("apps/shop", new Project(now, "apps/store").asOf(was).path(), "it was moved");
        String none = org.junit.jupiter.api.Assertions.assertThrows(IOException.class,
                () -> new Project(now, "apps/admin").asOf(was), "the only one there was is the store").getMessage();
        assertTrue(none.contains("there is: apps/shop"), none);
        // Copied to begin another one with, and not renamed yet.
        File copied = new File(tmp.toFile(), "copied");
        application(copied, "apps/shop", "shop");
        application(copied, "apps/new", "shop");
        org.junit.jupiter.api.Assertions.assertThrows(IOException.class, () -> new Project(copied, "apps/new").asOf(was));
        assertEquals("apps/shop", new Project(copied, "apps/shop").asOf(was).path());
    }

    /// A report can be about a base that was not captured whole, which the next run tries again. That can
    /// fail, and takes minutes when it does not.
    @Test
    void theBaseIsThereUntilAnotherIs() throws IOException {
        org.junit.jupiter.api.Assumptions.assumeFalse(Proc.isWindows());
        File root = new File(tmp.toFile().getCanonicalFile(), "project");
        application(root, "common", "shop");
        SourceChangesTest.write(new File(root, "pom.xml"), "<project></project>");
        File mvn = new File(root, "mvn");
        SourceChangesTest.write(mvn, "#!/bin/sh\nexit 1\n");
        assertTrue(mvn.setExecutable(true));
        Proc.git(root, "init", "-q", "-b", "main");
        SourceChangesTest.commit(root, "one");
        UiDiffRun run = new UiDiffRun();
        run.root = root;
        run.maven = mvn.getPath();
        run.out = new File(root, "target/cn1-ui-diff");
        File base = new File(run.out, "base/0123456789ab-01234567");
        SourceChangesTest.write(new File(base, "phone-light/Cart.png"), "a picture");
        org.junit.jupiter.api.Assertions.assertThrows(IOException.class, () -> run.captureBase(
                new Project(root, null), Proc.git(root, "rev-parse", "HEAD").trim(), base, run.out));
        assertTrue(new File(base, "phone-light/Cart.png").isFile());
    }

    private static void application(File root, String dir, String name) throws IOException {
        SourceChangesTest.write(new File(root, dir + "/codenameone_settings.properties"),
                "codename1.packageName=com." + name + "\ncodename1.mainName=Main\n");
    }

    /// The result of the last run is looked at while the next one is busy, and when it failed.
    @Test
    void aRunThatFailsLeavesTheLastResultAsItWas() throws IOException {
        org.junit.jupiter.api.Assumptions.assumeFalse(Proc.isWindows());
        org.junit.jupiter.api.Assumptions.assumeTrue(!System.getProperty("java.specification.version").startsWith("1.")
                || System.getenv("JAVA17_HOME") != null, "the simulator needs it");
        org.junit.jupiter.api.Assumptions.assumeTrue(!System.getProperty("os.name").startsWith("Linux")
                || System.getenv("DISPLAY") != null || new File("/usr/bin/xvfb-run").canExecute());
        File root = new File(tmp.toFile().getCanonicalFile(), "project");
        application(root, "common", "shop");
        SourceChangesTest.write(new File(root, "pom.xml"), "<project></project>");
        File mvn = new File(root, "mvn");
        SourceChangesTest.write(mvn, "#!/bin/sh\nmkdir -p common/target/classes\n"
                + "echo codenameone-javase-1.jar > common/target/cn1-ui-diff-classpath.txt\n");
        assertTrue(mvn.setExecutable(true));
        Proc.git(root, "init", "-q", "-b", "main");
        SourceChangesTest.commit(root, "one");
        UiDiffRun run = new UiDiffRun();
        run.root = root;
        run.base = "HEAD";
        run.maven = mvn.getPath();
        run.out = new File(root, "target/cn1-ui-diff");
        SourceChangesTest.write(new File(run.out, "current/phone-light/Cart.png"), "a picture");
        SourceChangesTest.write(new File(run.out, "report/report.json"), "a report");
        String said = org.junit.jupiter.api.Assertions.assertThrows(IOException.class, run::run).getMessage();
        assertTrue(said.contains("capturing "), said);
        assertTrue(new File(run.out, "current/phone-light/Cart.png").isFile(), "its pictures");
        assertTrue(new File(run.out, "report/report.json").isFile(), "and what it says of them");
        assertTrue(new File(run.out, "current.log").isFile(), "why it failed is where it always is");
    }

    /// Nor is it lost when the captures were made and could not be compared, or the run was ended then.
    @Test
    void aComparisonThatFailsPutsTheLastResultBack() throws IOException {
        final File out = tmp.toFile();
        for (String part : new String[]{"report/report.json", "current/a.png", "again/a.png", "base/tried/a.png",
            "base/other/a.png", "build.json"}) {
            SourceChangesTest.write(new File(out, part), "one");
        }
        for (String part : new String[]{"next/current/a.png", "next/again/a.png", "next/base/tried/a.png",
            "next/base/new/a.png"}) {
            SourceChangesTest.write(new File(out, part), "two");
        }
        org.junit.jupiter.api.Assertions.assertThrows(OutOfMemoryError.class, () -> UiDiffRun.replace(out, () -> {
            assertEquals("two two false", read(out, "current/a.png") + " " + read(out, "again/a.png") + " "
                    + new File(out, "report").exists());
            assertEquals("two two one", read(out, "base/tried/a.png") + " " + read(out, "base/new/a.png") + " "
                    + read(out, "base/other/a.png"));
            assertTrue(org.junit.jupiter.api.Assertions.assertThrows(IOException.class,
                    () -> UiModelSession.open(out)).getMessage().contains("being compared right now"));
            SourceChangesTest.write(new File(out, "report/half"), "a report");
            SourceChangesTest.write(new File(out, "build.json"), "two");
            throw new OutOfMemoryError("as with a huge picture");
        }));
        assertEquals("one one one", read(out, "report/report.json") + " " + read(out, "current/a.png") + " "
                + read(out, "again/a.png"));
        assertEquals("one one", read(out, "base/tried/a.png") + " " + read(out, "base/other/a.png"),
                "the pictures the last report is about");
        assertEquals("one", read(out, "build.json"), "and how that was built");
        assertFalse(new File(out, "report/half").exists() || new File(out, UiDiffRun.LAST).exists());
        for (String part : new String[]{"next/current/a.png", "next/again/a.png"}) {
            SourceChangesTest.write(new File(out, part), "three");
        }
        final Report made = new Report(new JSONObject());
        assertEquals(made, UiDiffRun.replace(out, () -> {
            SourceChangesTest.write(new File(out, "report/report.json"), "three");
            return made;
        }));
        assertEquals("three three", read(out, "report/report.json") + " " + read(out, "current/a.png"));
        assertFalse(new File(out, UiDiffRun.LAST).exists() || new File(out, "next").exists());
        // The last one was made where its options could not be kept from others, so there are none to put back.
        Files.deleteIfExists(new File(out, "build.json").toPath());
        for (String part : new String[]{"next/current/a.png", "next/again/a.png"}) {
            SourceChangesTest.write(new File(out, part), "four");
        }
        org.junit.jupiter.api.Assertions.assertThrows(IllegalStateException.class, () -> UiDiffRun.replace(out, () -> {
            SourceChangesTest.write(new File(out, "build.json"), "four");
            throw new IllegalStateException("ended here");
        }));
        assertEquals("three three", read(out, "report/report.json") + " " + read(out, "current/a.png"));
        assertFalse(new File(out, "build.json").exists(), "it is not how that one was built");
    }

    /// Two captures are compared into a directory of somebody's own, and a comparison that fails takes neither
    /// the last result nor anything else from it.
    @Test
    void whenTwoCapturesCannotBeComparedTheLastResultStays() throws IOException {
        final File out = tmp.resolve("target/cn1-ui-diff").toFile();
        File theirs = new File(out, "report/login.diff.png");
        SourceChangesTest.write(theirs, "theirs");
        SourceChangesTest.write(new File(out, "next/notes.txt"), "theirs");
        String[] into = new String[3];
        for (int i = 0; i < into.length; i++) {
            assertEquals(0, compare("Sum " + i));
            File diff = new File(cart().getJSONObject("shots").getJSONObject("phone-light").getString("diff"));
            assertTrue(diff.isFile(), diff.getPath());
            into[i] = diff.getParentFile().getName();
            // One that ends when its pictures are made and its report is not.
            final Capture after = new Capture(new File(tmp.toFile(), "after-Sum " + i));
            org.junit.jupiter.api.Assertions.assertThrows(OutOfMemoryError.class, () -> UiDiffRun.compare(
                    new Capture(before), after, null, null, new java.util.HashMap<String, String>() {
                        private static final long serialVersionUID = 1L;

                        @Override
                        public java.util.Set<java.util.Map.Entry<String, String>> entrySet() {
                            throw new OutOfMemoryError("as with a huge report");
                        }
                    }, new File(out, "report")));
            assertTrue(diff.isFile(), "its pictures are where the report says");
            assertEquals(0, cli("show", "Cart"));
            assertTrue(text.contains("Sum " + i), text);
        }
        assertEquals("[diff, diff-2, diff]", Arrays.toString(into));
        assertEquals(0, compare("Sum"));
        assertEquals(0, new File(out, "report/diff").list().length, "those of the one before are gone");
        assertEquals(1, new File(out, "report/diff-2").list().length, "and those of the one that was broken off");
        assertTrue(theirs.isFile() && new File(out, "next/notes.txt").isFile());
        assertFalse(new File(out, "lock").exists(), "it is still not a directory a run may write over");
    }

    /// A run that ends while somebody decides on the screens of the one before: the page is of the later one.
    @Test
    void aVerdictDoesNotBringAnEarlierPageBack() throws IOException {
        compare("Sum");
        final File out = tmp.resolve("target/cn1-ui-diff").toFile();
        UiModelSession window = new UiModelSession(tmp.toFile(), null);
        assertTrue(page().contains("Sum") && !page().contains("Amount"), "the first one");
        compare("Amount");
        UiModelSession.writePage(out, tmp.toFile());
        assertTrue(page().contains("Amount"), "the page is of what is there");
        assertFalse(window.ask("verdict {\"verdict\":\"approved\",\"target\":\"Cart\"}").contains("\"error\""));
        assertTrue(page().contains("Amount"));
        // While the next one is being made there is nothing to make a page of, and that is no error.
        Files.move(new File(out, "report").toPath(), new File(out, "away").toPath());
        UiModelSession.writePage(out, tmp.toFile());
        assertTrue(page().contains("Amount"));
    }

    private static String read(File dir, String name) throws IOException {
        return new String(Files.readAllBytes(new File(dir, name).toPath()), "UTF-8");
    }

    /// Every component without a name is called nothing, the form itself included.
    @Test
    void ignoringNothingLeavesNothingOut() throws IOException {
        File was = new File(tmp.toFile(), "was-ignored");
        File now = new File(tmp.toFile(), "now-ignored");
        ignore(new Screens.Side(was).add("Cart", Screens.form(), Screens.label(1, 0, "Total")), "Cart", "");
        ignore(new Screens.Side(now).add("Cart", Screens.form(), Screens.label(1, 0, "Sum")), "Cart", "");
        assertEquals(1, cli("compare", "--before", was.getPath(), "--after", now.getPath(), "--expect", "none"));
        assertTrue(text.contains("CHANGED Cart"), text);
    }

    /// Another form of the same simple name gives both of them longer names.
    @Test
    void aVerdictStaysWithAFormThatGetsALongerName() throws IOException {
        File was = new File(tmp.toFile(), "was-one");
        File now = new File(tmp.toFile(), "now-two");
        String cls = "com.example.CartForm";
        new Screens.Side(was).of(cls, "CartForm", "ok", Screens.form(), Screens.label(1, 0, "Total"));
        new Screens.Side(now).of(cls, "CartForm", "ok", Screens.form(), Screens.label(1, 0, "Sum"));
        cli("compare", "--before", was.getPath(), "--after", now.getPath());
        assertEquals(0, cli("reject", "CartForm", "--reason", "say total"));
        File both = new File(tmp.toFile(), "now-both");
        new Screens.Side(both).of(cls, "com_example_CartForm", "ok", Screens.form(), Screens.label(1, 0, "Sum"))
                .of("com.other.CartForm", "com_other_CartForm", "ok", Screens.form("com.other.CartForm"));
        cli("compare", "--before", was.getPath(), "--after", both.getPath());
        cli("list");
        assertTrue(text.contains("CHANGED com_example_CartForm (com.example.CartForm) [rejected]"), text);
        assertFalse(text.contains("[resolved]"), text);
        assertTrue(text.contains("ADDED com_other_CartForm"), text);
    }

    /// A verdict on a screen is on all of its changes, and each of them is shown with it.
    @Test
    void whatWasSaidIsNotRepeatedWithEveryChange() throws IOException {
        int rows = 40;
        Screens.C[] a = new Screens.C[rows + 1];
        Screens.C[] b = new Screens.C[rows + 1];
        a[0] = Screens.form();
        b[0] = Screens.form();
        for (int i = 1; i <= rows; i++) {
            a[i] = Screens.named(Screens.label(1, i * 5, "Row"), "row" + i);
            b[i] = Screens.named(Screens.label(1, i * 5, "Line"), "row" + i);
        }
        File was = new File(tmp.toFile(), "was-many");
        File now = new File(tmp.toFile(), "now-many");
        new Screens.Side(was).add("Cart", a);
        new Screens.Side(now).add("Cart", b);
        cli("compare", "--before", was.getPath(), "--after", now.getPath());
        cli("json");
        int without = text.length();
        assertEquals(rows, Report.changes(cart()).size());
        cli("approve", "Cart");
        cli("json");
        assertTrue(text.length() < without + rows * 600, without + " letters became " + text.length());
        JSONObject said = Report.changes(cart()).get(rows - 1).getJSONObject("review").getJSONArray("log")
                .getJSONObject(0);
        assertEquals("approved agent", said.getString("verdict") + " " + said.getString("role"));
    }

    /// The computer went down in the middle of a verdict. It is no reason to lose all those before it.
    @Test
    void halfAVerdictAtTheEndIsNone() throws IOException {
        compare("Sum");
        assertEquals(0, cli("comment", "Cart", "--reason", "look at \u00e4ll of {this} \"[now]\", c:\\tmp"));
        java.nio.file.Path file = tmp.resolve("ui-review.jsonl");
        byte[] whole = Files.readAllBytes(file);
        Files.write(file, "{\"verdict\":\"approved\",\"by\":\"d".getBytes("UTF-8"),
                java.nio.file.StandardOpenOption.APPEND);
        assertEquals(0, cli("list"), errors);
        assertEquals("new", cart().getString("review"));
        assertEquals(0, cli("approve", "Cart", "--reason", "shows {name}, \"both\" [1] of c:\\tmp\\"));
        List<String> lines = Files.readAllLines(file);
        assertEquals(2, lines.size(), lines.toString());
        assertEquals(new String(whole, "UTF-8").trim(), lines.get(0));
        assertEquals("approved", new JSONObject(lines.get(1)).getString("verdict"));
        // Wherever it ends: also after the brace of something in it.
        String entry = lines.get(1);
        assertTrue(entry.indexOf("}") < entry.length() - 1, entry);
        for (int end = 1; end < entry.length(); end++) {
            Files.write(file, (lines.get(0) + "\n" + entry.substring(0, end)).getBytes("UTF-8"));
            assertEquals("new", UiModelSession.open(tmp.resolve("target/cn1-ui-diff").toFile()).withReview(
                    new Review(file.toFile())).getJSONArray("screens").getJSONObject(0).getString("review"));
        }
        // Anywhere else, and of anything else, it is a mistake somebody has to look at.
        for (String broken : new String[]{"{\"verdict\":\n" + lines.get(0) + "\n", lines.get(0) + "\n<<<<<<< HEAD",
            lines.get(0) + "\n" + lines.get(1).replace("\"by\":\"", "\"reason\":\"say \"why\" here\",\"by\":\""),
            lines.get(0) + "\n" + lines.get(1).replace("\"by\":\"", "\"by\":\"\""),
            lines.get(0) + "\n" + lines.get(1).replace("}]", "}")}) {
            assertFalse(broken.equals(lines.get(0) + "\n" + lines.get(1)));
            Files.write(file, broken.getBytes("UTF-8"));
            assertEquals(3, cli("list"));
            assertTrue(errors.contains("is not a review entry"), errors);
            assertEquals(3, cli("approve", "Cart"));
            assertEquals(broken, new String(Files.readAllBytes(file), "UTF-8"), "nothing is lost by it");
        }
    }

    /// The window read the verdicts before Dana rejected one of those that go with what it approves.
    @Test
    void aRejectionGivenMeanwhileIsNotTakenBack() throws IOException {
        pushed("New row", 20, 0);
        List<JSONObject> changes = Report.changes(cart());
        String row = changes.get(0).getString("id");
        String button = null;
        for (JSONObject c : changes) {
            button = c.getString("summary").startsWith("moved Button") ? c.getString("id") : button;
        }
        Report report = UiModelSession.open(tmp.resolve("target/cn1-ui-diff").toFile());
        Review before = UiModelSession.review(report, tmp.toFile());
        assertEquals(0, cli("reject", button, "--reason", "stays above the fold", "--by", "dana"));
        UiModelSession.record(report, before, Review.APPROVED, row, "kim", UiModelSession.PERSON, "");
        assertTrue(before.isRejectedByItself(button), "it knows by now");
        assertEquals("rejected", cart().getString("review"));
        assertEquals(0, cli("list"));
        assertTrue(text.contains(button + " [rejected]") && text.contains(row + " [approved]"), text);
    }

    /// An agent looks at the screens in one command and decides in the next.
    @Test
    void aVerdictInTheShellCanBeOnWhatWasShownOnly() throws IOException {
        compare("Sum");
        assertEquals(0, cli("show", "Cart"));
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("--look (\\w+)").matcher(text);
        assertTrue(m.find(), text);
        String look = m.group(1);
        compare("Amount");
        assertEquals(3, cli("approve", "Cart", "--look", look));
        assertTrue(errors.contains("compared again"), errors);
        assertEquals("new", cart().getString("review"));
        assertEquals(0, cli("approve", "Cart"));
        assertTrue(text.contains(id() + " ") || text.contains("\"Amount\""), "what was approved is said: " + text);
        compare("Sum");
        assertEquals(0, cli("approve", "Cart", "--look", look), errors);
    }

    /// A browser that reads the page while a verdict writes it once more gets the one or the other.
    @Test
    void thePageIsPutInItsPlaceWhole() throws IOException {
        compare("Sum");
        page();
        assertEquals(0, cli("approve", "Cart"));
        assertTrue(page().contains("</html>"));
        for (String name : tmp.resolve("target/cn1-ui-diff").toFile().list()) {
            assertFalse(name.endsWith(".part"), name);
        }
    }

    /// One size of the base can have been lost where the other was not.
    @Test
    void aBaseThatLacksOnePictureIsMadeAgain() throws IOException {
        File dir = new File(tmp.toFile(), "sizes");
        Screens.Side s = new Screens.Side(dir).add("Cart", "form", "needs an argument");
        for (String mode : new String[]{"phone-light", "phone-dark"}) {
            SourceChangesTest.write(new File(dir, mode + "/Cart.error.txt"), "needs an argument\n");
        }
        assertFalse(new Capture(s.dir).isIncomplete());
        SourceChangesTest.write(new File(dir, "phone-dark/Cart.error.txt"),
                "the application is stuck; its EDT is at com.example.Cart.load(Cart.java:9)\n");
        assertTrue(new Capture(s.dir).isIncomplete());
    }

    @Test
    void verdictsGivenAtOnceAreAllThere() throws Exception {
        compare("Sum");
        final Report report = UiModelSession.open(tmp.resolve("target/cn1-ui-diff").toFile());
        final File file = tmp.resolve("ui-review.jsonl").toFile();
        char[] why = new char[20_000];
        Arrays.fill(why, 'x');
        final String reason = new String(why);
        java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(4);
        List<java.util.concurrent.Future<?>> all = new ArrayList<java.util.concurrent.Future<?>>();
        for (int i = 0; i < 20; i++) {
            all.add(pool.submit(() -> {
                Review review = new Review(file);
                return UiModelSession.record(report, review, "comment", "Cart", "dana", "person", reason);
            }));
        }
        for (java.util.concurrent.Future<?> f : all) {
            f.get();
        }
        pool.shutdown();
        List<String> lines = Files.readAllLines(file.toPath());
        assertEquals(20, lines.size());
        for (String line : lines) {
            assertEquals(reason, new JSONObject(line).getString("reason"));
        }
        // Two programs, which only the lock of the file keeps apart.
        List<Process> shells = new ArrayList<Process>();
        for (int i = 0; i < 3; i++) {
            shells.add(new ProcessBuilder(System.getProperty("java.home") + "/bin/java", "-cp",
                    System.getProperty("java.class.path"), Shell.class.getName(),
                    tmp.resolve("target/cn1-ui-diff").toString(), file.getPath()).inheritIO().start());
        }
        for (Process p : shells) {
            assertEquals(0, p.waitFor());
        }
        lines = Files.readAllLines(file.toPath());
        assertEquals(20 + 3 * Shell.TIMES, lines.size());
        for (String line : lines) {
            assertTrue(new JSONObject(line).getString("reason").length() > 0);
        }
    }

    /// Somebody who has a lot to say.
    static final class Shell {
        static final int TIMES = 150;

        private Shell() {
        }

        public static void main(String[] args) throws IOException {
            Report report = UiModelSession.open(new File(args[0]));
            Review review = new Review(new File(args[1]));
            for (int i = 0; i < TIMES; i++) {
                UiModelSession.record(report, review, "comment", "Cart", "dana", "person", "look at this " + i);
            }
        }
    }

    /// What a build was given is not in the report, which people pass around, and only its owner can read it.
    @Test
    void comparingAgainBuildsAsTheLastRunDid() throws IOException {
        UiDiffRun last = new UiDiffRun();
        last.out = tmp.toFile();
        last.maven = new File(tmp.toFile(), "mvn").getPath();
        SourceChangesTest.write(new File(last.maven), "#!/bin/sh\n");
        last.buildArgs.addAll(Arrays.asList("-Pfast", "-Dkey=a b\"c"));
        last.rememberBuild();
        File file = new File(tmp.toFile(), "build.json");
        if (!Proc.isWindows()) {
            assertEquals("rw-------", java.nio.file.attribute.PosixFilePermissions.toString(
                    Files.getPosixFilePermissions(file.toPath())));
        }
        UiDiffRun again = new UiDiffRun();
        again.out = last.out;
        again.buildArgs.add("-Pother");
        again.buildLikeLast();
        assertEquals(last.buildArgs, again.buildArgs);
        assertEquals(last.maven, again.maven);
        File script = new File(tmp.toFile(), "init.gradle");
        SourceChangesTest.write(script, "// of an IDE\n");
        last.buildArgs.addAll(Arrays.asList("--init-script", script.getPath(), "--offline"));
        last.rememberBuild();
        again.buildLikeLast();
        assertEquals(last.buildArgs, again.buildArgs);
        assertEquals(Arrays.asList("-Pfast", "-Dkey=a b\"c", "// of an IDE\n"), UiDiffRun.content(last.buildArgs));
        Files.delete(script.toPath());
        again.buildLikeLast();
        assertEquals(Arrays.asList("-Pfast", "-Dkey=a b\"c", "--offline"), again.buildArgs);
        Files.delete(new File(last.maven).toPath());
        again.buildLikeLast();
        assertEquals(null, again.maven, "that Maven is gone");
        last.maven = null;
        last.rememberBuild();
        again.maven = "mvn";
        again.buildLikeLast();
        assertEquals(null, again.maven, "the last run looked for one, and so does this");
    }

    /// `phone-xl` starts as `phone` does.
    @Test
    void eachSizeHasItsOwnDensity() {
        String sizes = "phone=390x844@6:ios, phone-xl=430x932@8:ios,desktop=1280x800";
        assertEquals("6.0 8.0 0.0 0.0", UiModelSession.density(sizes, "phone-dark") + " "
                + UiModelSession.density(sizes, "phone-xl-light") + " " + UiModelSession.density(sizes, "desktop-light")
                + " " + UiModelSession.density(sizes, "tablet-light"));
    }

    /// Renamed or copied with its output directory, it has a report that names the project it was.
    @Test
    void aVerdictStaysInAProjectThatWasMoved() throws IOException {
        compare("Sum", "--review", tmp.resolve("mine.jsonl").toString());
        File old = tmp.toFile().getCanonicalFile();
        File moved = new File(old, "moved");
        File out = new File(moved, "target/cn1-ui-diff");
        assertTrue(new File(out, "report").mkdirs());
        Files.copy(UiModelSession.reportFile(new File(old, "target/cn1-ui-diff")).toPath(),
                UiModelSession.reportFile(out).toPath());
        ByteArrayOutputStream said = new ByteArrayOutputStream();
        assertEquals(0, UiModelCLI.run(new String[]{"approve", "Cart", "--out", out.getPath()},
                new PrintStream(said, true, "UTF-8"), System.err));
        assertTrue(said.toString("UTF-8").contains(new File(moved, "mine.jsonl").getPath()), said.toString("UTF-8"));
        assertTrue(new File(moved, "mine.jsonl").isFile());
        assertFalse(new File(old, "mine.jsonl").exists(), "that is another project");
        assertEquals(moved.getPath(), UiModelSession.open(out).json.getString("root"));
        assertEquals("new", cart().getString("review"));
        // A report somebody put elsewhere by hand is still that of its project.
        File elsewhere = new File(old, "saved");
        assertTrue(new File(elsewhere, "report").mkdirs());
        Files.copy(UiModelSession.reportFile(out).toPath(), UiModelSession.reportFile(elsewhere).toPath());
        assertEquals(old.getPath(), UiModelSession.open(elsewhere).json.getString("root"));
    }

    /// It is written anew by the next run, which must not need it.
    @Test
    void aReportThatWasCutOffDoesNotStopTheNextRun() throws IOException {
        compare("Sum");
        File report = UiModelSession.reportFile(tmp.resolve("target/cn1-ui-diff").toFile());
        assertEquals(1, report.getParentFile().list((dir, name) -> name.startsWith("report.json")).length);
        Files.write(report.toPath(), "{\"v\": 1, \"screens\": [".getBytes("UTF-8"));
        UiModelSession session = new UiModelSession(tmp.toFile(), null);
        assertTrue(session.ask("screens").contains("is not a report"));
        String answer = session.ask("run");
        assertTrue(answer.contains("error") && !answer.contains("is not a report"), answer);
    }

    /// Most projects are older than the tests that put the simulator on the application's class path.
    @Test
    void theSimulatorOfAProjectThatHasItInAnotherModule() {
        String sep = File.pathSeparator;
        String repo = File.separator + "com" + File.separator;
        assertEquals("7.0.201", Project.withoutSimulator("classes" + sep + repo + "codenameone-core-7.0.201.jar" + sep
                + repo + "codenameone-javase-svg-7.0.201.jar"));
        assertEquals("8.0-SNAPSHOT", Project.withoutSimulator(repo + "codenameone-core-8.0-SNAPSHOT.jar"));
        assertEquals(null, Project.withoutSimulator(repo + "codenameone-core-7.0.201.jar" + sep + repo
                + "codenameone-javase-7.0.201.jar"));
        String own = "<project><!-- <parent><groupId>no</groupId></parent> -->\n<parent>%s<groupId>com.shop</groupId>\n"
                + "<version>${revision}</version></parent><artifactId>common</artifactId></project>";
        String[][] paths = {{"", "../../../pom.xml"}, {"<relativePath/>", ""},
            {"<relativePath> ../build </relativePath>", "../../../build"}};
        for (String[] p : paths) {
            String pom = Project.simulatorPom(String.format(own, p[0]), "7.0.201");
            assertTrue(pom.contains("<parent><groupId>com.shop</groupId>\n<version>${revision}</version><relativePath>"
                    + p[1] + "</relativePath></parent>"), pom);
            assertTrue(pom.contains("<artifactId>codenameone-javase</artifactId><version>7.0.201</version>"), pom);
        }
        String alone = Project.simulatorPom("<project><repositories><repository/></repositories></project>", "7.0.201");
        assertTrue(alone.contains("<repositories><repository/></repositories>") && !alone.contains("<parent>"), alone);
    }

    @Test
    void aClassPathInTheCharacterSetOfTheMachine() throws IOException {
        File f = new File(tmp.toFile(), "cp.txt");
        java.nio.charset.Charset windows = java.nio.charset.Charset.forName("windows-1252");
        String path = "C:\\Users\\J\u00fcrgen\\a.jar";
        for (String written : new String[]{"UTF-8", "windows-1252"}) {
            Files.write(f.toPath(), (path + "\n").getBytes(written));
            assertEquals(path, Project.readPaths(f, windows), written);
        }
    }

    /// The form is shown by itself as well, and first of all, and says "7 days left" there too.
    @Test
    void whatAFlowIgnoresIsIgnoredWhereTheFormIsShownByItself() throws IOException {
        assertEquals("[]", changed(offer("a", "7 days left", "Buy", true), offer("b", "6 days left", "Buy", true)));
        assertEquals("[Home, _start, home.Home]", changed(offer("c", "7 days left", "Buy", true),
                offer("d", "6 days left", "Pay", true)));
        assertEquals("[Home, _start, home.Home]", changed(offer("e", "7 days left", "Buy", false),
                offer("f", "6 days left", "Buy", false)));
        // At the base the flow did not get there yet.
        Screens.Side base = side("g", "7 days left", "Buy", "form", "Home", "start", "_start");
        assertEquals("[home.Home]", changed(base, offer("h", "6 days left", "Buy", true)));
    }

    /// Most applications start with a `new Form(...)`. A flow that has done nothing yet shows that one.
    @Test
    void whatAFlowIgnoresAtTheStartIsIgnoredOnTheFirstScreen() throws IOException {
        for (boolean started : new boolean[]{true, false}) {
            Screens.Side[] both = new Screens.Side[2];
            for (int i = 0; i < 2; i++) {
                String left = i + " days left";
                both[i] = new Screens.Side(new File(tmp.toFile(), "first" + started + i))
                        .add("_start", "start", "ok", home("com.codename1.ui.Form", left, "Buy"))
                        .add("home.Home", "flow", "ok", home("com.codename1.ui.Form", left, "Buy"))
                        .add("orders.Orders", "flow", "ok", home("com.codename1.ui.Form", left, "Buy"));
                ignore(both[i], "home.Home", "days left" + (started ? "\nSTART" : ""));
            }
            assertEquals(started ? "[orders.Orders]" : "[_start, orders.Orders]", changed(both[0], both[1]));
        }
    }

    /// With `cn1.uidiff.forms` the class of the first screen is not among the forms.
    @Test
    void whatAFlowIgnoresIsIgnoredInARunOfSomeForms() throws IOException {
        Screens.Side[] both = new Screens.Side[2];
        for (int i = 0; i < 2; i++) {
            both[i] = side("some" + i, i + " days left", "Buy", "start", "_start", "flow", "home.Home");
            ignore(both[i], "home.Home", "days left");
        }
        java.util.Map<String, String> about = new java.util.LinkedHashMap<String, String>();
        about.put("everyScreen", "false");
        File out = new File(tmp.toFile(), "report");
        assertEquals(0, UiDiffRun.compare(new Capture(both[0].dir), new Capture(both[1].dir), null, null, about, out)
                .unexpected(new ArrayList<String>()).size());
        for (int i = 0; i < 2; i++) {
            both[i] = new Screens.Side(new File(tmp.toFile(), "plain" + i))
                    .add("_start", "start", "ok", home("com.codename1.ui.Form", "Total " + i, "Buy"))
                    .add("stats.Stats", "flow", "ok", home("com.codename1.ui.Form", "Total " + i, "Buy"));
            ignore(both[i], "stats.Stats", "Total");
        }
        assertEquals(1, UiDiffRun.compare(new Capture(both[0].dir), new Capture(both[1].dir), null, null, about, out)
                .unexpected(new ArrayList<String>()).size());
    }

    /// Somebody rejected the words, and they are left out since: nobody has put them right.
    @Test
    void whatIsIgnoredSinceItWasRejectedIsNotResolved() throws IOException {
        Review review = new Review(new File(tmp.toFile(), "review.jsonl"));
        Report r = compared(offer("a", "7 days left", "Buy", false),
                offer("b", "Trial over: 0 days left", "Pay", false));
        UiModelSession.record(r, review, "rejected", "Home", "me", "person", "both are wrong");
        r = compared(offer("c", "7 days left", "Buy", true), offer("d", "Trial over: 0 days left", "Buy", true));
        JSONObject now = r.withReview(new Review(new File(tmp.toFile(), "review.jsonl")));
        assertEquals(1, now.getJSONArray("resolved").length(), "the button is what it was");
        assertEquals(1, now.getJSONArray("unchecked").length(), now.toString(1));
        assertTrue(now.getJSONArray("unchecked").getJSONObject(0).getString("what").contains("days left"));
    }

    /// As above, of a label that is new, and says something else in every capture or has a name.
    @Test
    void whatIsNewAndIgnoredSinceItWasRejectedIsNotResolved() throws IOException {
        String[][] all = {{"Hurry", "Hurry", ""}, {"4711 people bought this", "523 people bought this", ""},
            {"Tip: apples are red", "Tip: read the news", ""}, {"Tip: apples are red", "Tip: read the news", "tip"}};
        for (int i = 0; i < all.length; i++) {
            Review review = new Review(new File(tmp.toFile(), "review" + i));
            Screens.Side base = extra(i + "base", null, "");
            Screens.Side now = extra(i + "now", all[i][0], all[i][2]);
            Screens.Side again = extra(i + "again", all[i][1], all[i][2]);
            UiModelSession.record(compared(base, now, again), review, "rejected", "home.Home", "me", "person", "no");
            assertEquals("resolved 1, not checked 0", gone(compared(base, base, base), review));
            Screens.Side other = extra(i + "other", null, "");
            Files.write(new File(other.dir, "phone-light/home.Home.tsv").toPath(), new String(Files.readAllBytes(
                    new File(other.dir, "phone-light/home.Home.tsv").toPath()), "UTF-8").replace("Buy", "Pay")
                    .getBytes("UTF-8"));
            ignore(other, "home.Home", "Pay");
            assertEquals("resolved 1, not checked 0", gone(compared(base, other, other), review), "no label");
            String words = all[i][2].length() == 0 ? all[i][0].replaceAll("^\\d+ |: .*", "") : "tip";
            ignore(now, "home.Home", words);
            ignore(again, "home.Home", words);
            assertEquals("resolved 0, not checked 1", gone(compared(base, now, again), review), all[i][0]);
            if ("tip".equals(words)) {
                Screens.Side unnamed = extra(i + "unnamed", "Hurry", "");
                ignore(unnamed, "home.Home", "Hurry");
                assertEquals("resolved 1, not checked 0", gone(compared(base, unnamed, unnamed), review));
            }
        }
    }

    private static String gone(Report r, Review review) {
        JSONObject now = r.withReview(review);
        return "resolved " + now.getJSONArray("resolved").length() + ", not checked "
                + now.getJSONArray("unchecked").length();
    }

    /// The end of a flow, with a label that is new when `text` is not null.
    private Screens.Side extra(String dir, String text, String name) throws IOException {
        List<Screens.C> all = new ArrayList<Screens.C>(Arrays.asList(Screens.form("com.example.Home"),
                Screens.at(1, "com.codename1.ui.Button", 0, 40, 200, 20, "Buy", null)));
        if (text != null) {
            Screens.C label = Screens.label(1, 60, text);
            all.add(name.length() == 0 ? label : Screens.named(label, name));
        }
        return new Screens.Side(new File(tmp.toFile(), dir)).add("home.Home", "flow", "ok",
                all.toArray(new Screens.C[0]));
    }

    /// It is said of each screen, for a change to it would not be.
    @Test
    void whatIsIgnoredIsInTheReport() throws IOException {
        Report r = compared(offer("a", "7 days left", "Buy", true), offer("b", "6 days left", "Buy", true));
        String text = ReportText.list(r.json);
        assertTrue(text.contains("Home (ignored in a flow and not compared: days left)"), text);
        assertTrue(text.contains("_start (ignored in a flow"), text);
    }

    /// Two flows that end on a `new Form(...)` end on two screens, and what one ignores the other does not.
    @Test
    void whatAFlowIgnoresIsNotIgnoredOnAnotherScreenOfTheClass() throws IOException {
        for (String cls : new String[]{"com.codename1.ui.Form", "com.example.Home"}) {
            Screens.Side[] both = new Screens.Side[2];
            for (int i = 0; i < 2; i++) {
                both[i] = new Screens.Side(new File(tmp.toFile(), cls + i))
                        .add("stats.Stats", "flow", "ok", home(cls, "Total " + i, "Buy"))
                        .add("orders.Orders", "flow", "ok", home(cls, "Total " + i, "Buy"))
                        .add("Home", "form", "ok", home("com.example.Home", "Total " + i, "Buy"))
                        .add("_start", "start", "ok", home("com.codename1.ui.Form", "Total " + i, "Buy"));
                ignore(both[i], "stats.Stats", "Total");
            }
            assertEquals((cls.startsWith("com.example") ? "[" : "[Home, ") + "_start, orders.Orders]",
                    changed(both[0], both[1]));
        }
    }

    private static Screens.C[] home(String cls, String left, String button) {
        return new Screens.C[]{Screens.form(cls), Screens.label(1, 0, left),
            Screens.at(1, "com.codename1.ui.Button", 0, 40, 200, 20, button, null)};
    }

    /// Pictures of one form: `what` has where each is from and what it is called.
    private Screens.Side side(String dir, String left, String button, String... what) throws IOException {
        Screens.Side s = new Screens.Side(new File(tmp.toFile(), dir));
        for (int i = 0; i < what.length; i += 2) {
            s.add(what[i + 1], what[i], "ok", home("com.example.Home", left, button));
        }
        return s;
    }

    /// A form by itself, as the first one and in a flow, which has a line to ignore some of it or has not.
    private Screens.Side offer(String dir, String left, String button, boolean ignore) throws IOException {
        Screens.Side s = side(dir, left, button, "form", "Home", "start", "_start", "flow", "home.Home");
        if (ignore) {
            ignore(s, "home.Home", "days left");
        }
        return s;
    }

    private static void ignore(Screens.Side s, String shot, String label) throws IOException {
        Files.write(new File(s.dir, "phone-light/" + shot + ".tsv").toPath(), ("IGNORE\t" + label + "\n")
                .getBytes(java.nio.charset.StandardCharsets.UTF_8), java.nio.file.StandardOpenOption.APPEND);
    }

    private Report compared(Screens.Side before, Screens.Side after) throws IOException {
        return compared(before, after, after);
    }

    private Report compared(Screens.Side before, Screens.Side after, Screens.Side again) throws IOException {
        return UiDiffRun.compare(new Capture(before.dir), new Capture(after.dir), new Capture(again.dir), null,
                new java.util.LinkedHashMap<String, String>(), new File(tmp.toFile(), "report"));
    }

    private String changed(Screens.Side before, Screens.Side after) throws IOException {
        List<String> names = new ArrayList<String>();
        for (JSONObject s : compared(before, after).unexpected(new ArrayList<String>())) {
            names.add(s.getString("name"));
        }
        java.util.Collections.sort(names);
        return names.toString();
    }

    /// The next run would start a second build in the directory of the first.
    @Test
    void aRunThatFailedLeavesNoBuildBehind() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeFalse(Proc.isWindows());
        File dir = tmp.toFile().getCanonicalFile();
        File pid = new File(dir, "pid");
        java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(1);
        java.util.concurrent.Future<Integer> build = pool.submit(() -> Proc.run(dir, new File(dir, "build.log"),
                Arrays.asList("sh", "-c", "trap 'sleep 1; exit' TERM; echo $$ > pid.part; mv pid.part pid; "
                        + "while true; do sleep 0.1; done")));
        while (!pid.isFile() && !build.isDone()) {
            Thread.sleep(20);
        }
        String id = new String(Files.readAllBytes(pid.toPath()), java.nio.charset.StandardCharsets.UTF_8).trim();
        UiDiffRun.end(pool);
        assertTrue(pool.isTerminated());
        assertTrue(0 != Proc.run(dir, new File(dir, "kill.log"), Arrays.asList("kill", "-0", id)), "still building");
    }

    @Test
    void aWrongSizeOrModeIsAnErrorBeforeAnythingIsBuilt() throws IOException {
        for (String[] wrong : new String[][]{{"phone", "light"}, {"phone=390", "light"}, {"phone=390x844", "dim"},
            {"phone=390x844:web", "light"}, {"phone=390x844@6:iso", "light"}}) {
            UiDiffRun run = new UiDiffRun();
            run.root = tmp.toFile();
            run.out = new File(run.root, "out");
            run.sizes = wrong[0];
            run.modes = wrong[1];
            String said = org.junit.jupiter.api.Assertions.assertThrows(IOException.class, run::run).getMessage();
            assertTrue(said.contains("cn1.uidiff.") && said.contains("takes"), said);
            assertFalse(run.out.exists());
        }
    }

    /// One directory too high there is no picture, and that is no application without screens.
    @Test
    void aDirectoryWithoutACaptureIsAnError() {
        String said = org.junit.jupiter.api.Assertions.assertThrows(IOException.class,
                () -> new Capture(tmp.toFile())).getMessage();
        assertTrue(said.startsWith("no capture in "), said);
    }

    /// It is built again for that alone: one that does not compile would only fail twice.
    @Test
    void aBaseThatNeedsADisplayToBuildGetsOne() throws IOException {
        org.junit.jupiter.api.Assumptions.assumeFalse(Proc.isWindows());
        org.junit.jupiter.api.Assumptions.assumeTrue(!System.getProperty("os.name").startsWith("Linux")
                || System.getenv("DISPLAY") != null || new File("/usr/bin/xvfb-run").canExecute());
        File root = tmp.toFile().getCanonicalFile();
        SourceChangesTest.write(new File(root, "codenameone_settings.properties"), "codename1.mainName=Main\n");
        SourceChangesTest.write(new File(root, "pom.xml"), "<project></project>");
        File mvn = new File(root, "mvn");
        SourceChangesTest.write(mvn, "#!/bin/sh\necho x >> tried\n"
                + "if [ $(wc -l < tried) -lt 2 ]; then cat why; exit 1; fi\n"
                + "if [ $(uname) = Linux ] && [ -z \"$DISPLAY$WAYLAND_DISPLAY\" ]; then cat why; exit 1; fi\n"
                + "mkdir -p target/classes; echo here > target/cn1-ui-diff-classpath.txt\n");
        assertTrue(mvn.setExecutable(true));
        UiDiffRun run = new UiDiffRun();
        run.maven = mvn.getPath();
        Project base = new Project(root, null);
        File log = new File(root, "base.log");
        SourceChangesTest.write(new File(root, "why"), "error: ';' expected\n");
        org.junit.jupiter.api.Assertions.assertThrows(IOException.class, () -> run.buildBase(base, log));
        assertEquals(1, Files.readAllLines(new File(root, "tried").toPath()).size());
        Files.delete(new File(root, "tried").toPath());
        SourceChangesTest.write(new File(root, "why"), "Caused by: java.awt.HeadlessException:\n");
        run.buildBase(base, log);
        assertTrue(base.classpath.endsWith("here"), base.classpath);
    }

    /// A wrapper out of a zip has lost the bit, and git would list it as changed if it got it back.
    @Test
    void aWrapperThatIsNotExecutableStaysThatWay() throws IOException {
        SourceChangesTest.write(new File(tmp.toFile(), "codenameone_settings.properties"),
                "codename1.packageName=com.shop\ncodename1.mainName=Main\n");
        Project shop = new Project(tmp.toFile(), null);
        String windows = Proc.isWindows() ? ".cmd" : "";
        assertEquals(Arrays.asList("mvn" + windows), shop.wrapper("mvnw", "mvn"));
        File own = new File(shop.root, "mvnw" + windows);
        SourceChangesTest.write(own, "exit 0\n");
        List<String> plain = shop.wrapper("mvnw", "mvn");
        assertEquals(own.getAbsolutePath(), plain.get(plain.size() - 1));
        if (!Proc.isWindows()) {
            assertEquals("sh", plain.get(0));
            assertFalse(own.canExecute(), "it is the person's file");
            assertTrue(own.setExecutable(true));
            assertEquals(Arrays.asList(own.getAbsolutePath()), shop.wrapper("mvnw", "mvn"));
        }
    }

    /// The project's build file gives the goal its settings, and the window has only the result.
    @Test
    void comparingAgainIsWithTheSettingsOfTheLastRun() {
        UiDiffRun first = new UiDiffRun();
        first.base = "origin/release";
        first.sizes = "tablet=1024x768@4";
        first.modes = "light";
        first.forms = "Cart";
        first.module = "shop";
        first.flows = new File(tmp.toFile(), "flows");
        java.util.Map<String, String> about = new java.util.HashMap<String, String>();
        first.describe(about);
        about.put("reviewFile", new File(tmp.toFile(), "mine.jsonl").getPath());
        UiDiffRun again = new UiDiffRun();
        again.likeLast(new JSONObject(about));
        assertEquals("origin/release tablet=1024x768@4 light Cart shop", again.base + " " + again.sizes + " "
                + again.modes + " " + again.forms + " " + again.module);
        assertEquals(first.flows.getAbsoluteFile(), again.flows);
        assertEquals("mine.jsonl", again.review.getName());
        UiDiffRun other = new UiDiffRun();
        other.base = "master";
        other.likeLast(new JSONObject(about));
        assertEquals("origin/release", other.base, "whatever the window was opened on");
        other.likeLast(new JSONObject().put("run.sizes", "phone=390x844"));
        assertEquals(null, other.base, "it was the main branch");
        other.base = "master";
        other.likeLast(new JSONObject());
        assertEquals("master", other.base, "there is no last one");
        UiDiffRun plain = new UiDiffRun();
        plain.likeLast(new JSONObject());
        assertEquals(new UiDiffRun().sizes, plain.sizes);
        assertEquals("null null null null null null", plain.base + " " + plain.modes + " " + plain.forms + " "
                + plain.module + " " + plain.flows + " " + plain.review);
    }

    @Test
    void aRejectionStaysOpenUntilItIsFixed() throws IOException {
        compare("Sum");
        String id = id();
        assertEquals(3, cli("reject", id), "a rejection says why");
        assertEquals(0, cli("reject", id, "--reason", "keep the wording", "--by", "auditor"));
        compare("Sum");
        assertTrue(text.contains(id + " [rejected]") && text.contains("rejected by auditor (agent): keep the wording"),
                text);
        compare("Total");
        assertTrue(text.contains(id + " [resolved] Cart"), text);
        assertTrue(text.contains("UNCHANGED Cart, Help"), text);
    }

    /// Comparing two marks of one screen must not claim that the rest was resolved.
    @Test
    void aComparisonOfSomeScreensResolvesNothingElsewhere() throws IOException {
        compare("Sum");
        cli("reject", "Cart", "--reason", "keep the wording");
        File one = new File(before.getParentFile(), "one");
        File two = new File(before.getParentFile(), "two");
        new Screens.Side(one).add("Help", Screens.form(), Screens.label(1, 0, "Help"));
        new Screens.Side(two).add("Help", Screens.form(), Screens.label(1, 0, "Aid"));
        assertEquals(0, cli("compare", "--before", one.getPath(), "--after", two.getPath()));
        assertFalse(text.contains("NO LONGER THERE"), text);
    }

    @Test
    void anApprovalHoldsForWhatWasApprovedOnly() throws IOException {
        compare("Sum");
        assertEquals(0, cli("approve", "Cart"));
        compare("Sum");
        assertTrue(text.contains("CHANGED Cart (com.example.CartForm) [approved]"),
                "approved screens are listed: " + text);
        assertEquals("agent", Report.changes(cart()).get(0).getJSONObject("review").getString("role"));
        String id = id();
        compare("Amount");
        assertEquals("reopened", Report.changes(cart()).get(0).getJSONObject("review").getString("state"),
                "the same label says something else now");
        assertEquals(id, id(), "and it is still the same change");
    }

    @Test
    void theWindowAndTheCommandLineShareOneReview() throws IOException {
        compare("Sum");
        UiModelSession session = new UiModelSession(tmp.toFile(), null);
        String id = id();
        JSONObject answer = new JSONObject(session.ask("verdict " + new JSONObject().put("verdict", "rejected")
                .put("target", id).put("reason", "too long").put("by", "dana").put("role", "person")));
        assertFalse(answer.has("error"), answer.toString());
        assertEquals(0, cli("show", id));
        assertTrue(text.contains("rejected by dana (person): too long"), text);
        cli("list");
        assertTrue(text.contains("rejected by dana: too long"), text);
        assertTrue(page().contains("\"reason\":\"too long\""), "the page has what was said in the window");
        cli("reject", id, "--by", "auditor", "--reason", "still too long");
        cli("list");
        assertTrue(text.contains("rejected by auditor (agent): still too long"), "whoever it calls itself: " + text);
        cli("approve", id, "--by", "auditor");
        JSONObject seen = new JSONObject(session.ask("screen Cart"));
        assertEquals("approved", seen.getString("review"));
        assertEquals("auditor", Report.changes(seen).get(0).getJSONObject("review").getString("by"));
        assertTrue(new JSONObject(session.ask("verdict {\"verdict\":\"rejected\",\"target\":\"" + id + "\"}"))
                .getString("error").contains("say why"));
        assertEquals(0, cli("show", "Cart"));
        assertTrue(text.contains("before " + before.getPath()), "an agent opens the pictures by path: " + text);
    }

    /// A build in a terminal compared again while the window showed the result before it.
    @Test
    void theWindowDecidesOnlyOnWhatItShows() throws IOException {
        compare("Sum");
        UiModelSession session = new UiModelSession(tmp.toFile(), null);
        JSONObject shown = new Report(new JSONObject(session.ask("screens"))).find("Cart");
        String approve = "verdict " + new JSONObject().put("verdict", "approved").put("target", "Cart")
                .put("role", "person").put("look", shown.getString("look"));
        compare("Amount");
        assertTrue(new JSONObject(session.ask(approve)).getString("error").contains("compared again"));
        assertEquals("new", cart().getString("review"));
        compare("Sum");
        assertFalse(new JSONObject(session.ask(approve)).has("error"), "the same result is what was looked at");
        assertEquals("approved", cart().getString("review"));
    }

    /// One entry of the window's list can stand for several changes.
    @Test
    void oneAnswerIsForAllThatAreNamed() throws IOException {
        File was = new File(tmp.toFile(), "was-two");
        File is = new File(tmp.toFile(), "is-two");
        new Screens.Side(was).add("Cart", Screens.form(), Screens.label(1, 0, "One"), Screens.label(2, 20, "Two"));
        new Screens.Side(is).add("Cart", Screens.form(), Screens.label(1, 0, "Uno"), Screens.label(2, 20, "Dos"));
        assertEquals(0, cli("compare", "--before", was.getPath(), "--after", is.getPath()));
        List<JSONObject> two = Report.changes(cart());
        assertEquals(2, two.size());
        UiModelSession session = new UiModelSession(tmp.toFile(), null);
        JSONObject no = new JSONObject().put("verdict", "rejected").put("reason", "in English").put("targets",
                new JSONArray().put(two.get(0).getString("id")).put("00000000"));
        assertTrue(new JSONObject(session.ask("verdict " + no)).getString("error").contains("00000000"));
        assertEquals("new", cart().getString("review"), "all of them or none");
        // Said of what the window shows, as it does: it is the same for all of a screen.
        cli("compare", "--before", was.getPath(), "--after", is.getPath());
        no.put("look", cart().getString("look"));
        no.put("targets", new JSONArray().put(two.get(0).getString("id")).put(two.get(1).getString("id")));
        assertFalse(new JSONObject(session.ask("verdict " + no)).has("error"));
        for (JSONObject c : Report.changes(cart())) {
            assertEquals("rejected", c.getJSONObject("review").getString("state"));
        }
    }

    private void pushed(String row, int by, int taller) throws IOException {
        File was = new File(tmp.toFile(), "was");
        File is = new File(tmp.toFile(), "is-" + row + taller);
        new Screens.Side(was).add("Cart", Screens.form(), Screens.label(1, 0, "Total"),
                Screens.button(20, 40, "Pay", "Button", "ffffff", "0,0,0,0"));
        new Screens.Side(is).add("Cart", Screens.form(), Screens.label(1, 0, row), Screens.label(1, 20, "Total"),
                Screens.button(20 + by, 40 + taller, "Pay", "Button", "ffffff", "0,0,0,0"));
        assertEquals(0, cli("compare", "--before", was.getPath(), "--after", is.getPath()));
    }

    /// The list has one line for a new row and all it pushed down, so one verdict does for it.
    @Test
    void aVerdictCoversWhatOnlyFollows() throws IOException {
        pushed("New row", 20, 0);
        List<JSONObject> changes = Report.changes(cart());
        assertEquals(3, changes.size());
        String row = changes.get(0).getString("id");
        assertTrue(text.length() > 0 && !changes.get(0).has("follows") && changes.get(1).has("follows"));
        assertEquals(0, cli("approve", row));
        assertEquals("approved", cart().getString("review"));
        assertEquals(0, cli("reject", row, "--reason", "not here"));
        File same = new File(tmp.toFile(), "was");
        assertEquals(0, cli("compare", "--before", same.getPath(), "--after", same.getPath()));
        assertTrue(text.contains(row + " [resolved]"), text);
        assertEquals(1, text.split("\\[resolved\\]").length - 1, "one line for one verdict: " + text);
    }

    /// Somebody approved the button's place below one new row, and nobody that below these two.
    @Test
    void whatFollowsFromAnUndecidedChangeNamesNobody() throws IOException {
        pushed("New row", 20, 0);
        assertEquals(0, cli("approve", "Cart", "--by", "auditor", "--reason", "fine"));
        File two = new File(tmp.toFile(), "two");
        new Screens.Side(two).add("Cart", Screens.form(), Screens.label(1, 0, "One"), Screens.label(1, 20, "Two"),
                Screens.label(1, 40, "Total"), Screens.button(60, 40, "Pay", "Button", "ffffff", "0,0,0,0"));
        assertEquals(0, cli("compare", "--before", tmp.resolve("was").toString(), "--after", two.getPath()));
        int follow = 0;
        for (JSONObject c : Report.changes(cart())) {
            if (c.has("follows")) {
                follow++;
                assertEquals("new", c.getJSONObject("review").getString("state"), c.toString());
                assertFalse(c.getJSONObject("review").has("by"), c.toString());
            }
        }
        assertEquals(2, follow, text);
    }

    /// The button did not move when the row was approved, or seemed to do so by chance.
    @Test
    void whatIsPushedLaterIsCoveredAndWhatGrewIsNot() throws IOException {
        pushed("New row", 0, 0);
        assertEquals(0, cli("approve", Report.changes(cart()).get(0).getString("id")));
        assertEquals("approved", cart().getString("review"));
        pushed("New row", 20, 0);
        assertEquals("approved", cart().getString("review"));
        assertEquals(0, cli("list"));
        assertTrue(text.contains("0 with changes not approved"), text);
        pushed("New row", 20, 30);
        assertEquals("new", cart().getString("review"));
    }

    private String[] column(File dir, int... heights) throws IOException {
        List<Screens.C> all = new ArrayList<Screens.C>(Arrays.asList(Screens.form()));
        String[] names = {"Pay", "Tax", "Foot", "Terms"};
        int y = 0;
        for (int i = 0; i < heights.length; i++) {
            if (heights[i] > 0) {
                all.add(Screens.button(y, heights[i], names[i], "Button", "ffffff", "0,0,0,0"));
                y += heights[i];
            }
        }
        new Screens.Side(dir).add("Cart", all.toArray(new Screens.C[0]));
        return new String[]{"compare", "--before", new File(tmp.toFile(), "col").getPath(), "--after", dir.getPath()};
    }

    private String called(String summary) throws IOException {
        for (JSONObject c : Report.changes(cart())) {
            if (c.getString("summary").startsWith(summary)) {
                return c.getString("id");
            }
        }
        throw new AssertionError(summary + " is not in " + Report.changes(cart()));
    }

    /// Nobody said anything about the rows below, whatever was said about the button before.
    @Test
    void aSecondVerdictCoversWhatFollowsToo() throws IOException {
        column(new File(tmp.toFile(), "col"), 30, 0, 20, 20);
        assertEquals(0, cli(column(new File(tmp.toFile(), "col1"), 60, 0, 20, 20)));
        assertEquals(0, cli("reject", called("resized Button"), "--reason", "too tall"));
        assertEquals("rejected", cart().getString("review"));
        assertEquals(0, cli("approve", called("resized Button")));
        assertEquals("approved", cart().getString("review"));
        assertEquals(0, cli(column(new File(tmp.toFile(), "col2"), 90, 0, 20, 20)));
        assertEquals("reopened", cart().getString("review"));
        assertEquals(0, cli("approve", called("resized Button")));
        assertEquals("approved", cart().getString("review"));
        // And one more below it, which pushes the rest further.
        assertEquals(0, cli(column(new File(tmp.toFile(), "col3"), 90, 40, 20, 20)));
        assertEquals(0, cli("list"));
        assertTrue(text.contains("[new] added Button \"Tax\"") && !text.contains("moved"), text);
        assertEquals(0, cli("approve", called("added Button")));
        assertEquals("approved", cart().getString("review"));
    }

    /// Dana does not want the button there. That the row above it is fine does not answer that.
    @Test
    void anApprovalDoesNotTakeBackARejection() throws IOException {
        pushed("New row", 20, 0);
        List<JSONObject> changes = Report.changes(cart());
        String row = changes.get(0).getString("id");
        String button = null;
        for (JSONObject c : changes) {
            button = c.getString("summary").startsWith("moved Button") ? c.getString("id") : button;
        }
        assertEquals(0, cli("reject", button, "--reason", "stays above the fold", "--by", "dana"));
        assertEquals(0, cli("approve", row));
        assertEquals("rejected", cart().getString("review"));
        assertEquals(0, cli("list"));
        assertTrue(text.contains(button + " [rejected]") && text.contains(row + " [approved]"), text);
        assertEquals(0, cli("approve", button));
        assertEquals("approved", cart().getString("review"));
    }

    /// The whole screen was rejected after that. Approving the row still does not answer Dana.
    @Test
    void aRejectionOfItsOwnStaysUnderOneOfAll() throws IOException {
        pushed("New row", 20, 0);
        String button = called("moved Button");
        assertEquals(0, cli("reject", button, "--reason", "stays above the fold", "--by", "dana"));
        assertEquals(0, cli("reject", "Cart", "--reason", "not yet"));
        assertEquals(0, cli("approve", called("added Label")));
        assertEquals("rejected", cart().getString("review"));
        assertEquals(0, cli("approve", button));
        assertEquals("approved", cart().getString("review"));
    }

    /// What is worked out to follow is said by an approval of where it is and not of how large.
    @Test
    void aSizeThatFollowsLaterIsNotApproved() throws IOException {
        File was = new File(tmp.toFile(), "list");
        new Screens.Side(was).add("Cart", Screens.form(), Screens.box(1, "list", 0, 300));
        String[] states = {"approved", "new"};
        for (int h = 0; h < 2; h++) {
            File is = new File(tmp.toFile(), "list" + h);
            Screens.C form = Screens.form();
            new Screens.Side(is).add("Cart", form, Screens.at(1, "com.codename1.ui.Label", 0, 0, 200, 20, "New row",
                    java.awt.Color.DARK_GRAY), Screens.box(1, "list", 20, h == 0 ? 300 : 280));
            assertEquals(0, cli("compare", "--before", was.getPath(), "--after", is.getPath()));
            if (h == 0) {
                assertEquals(0, cli("approve", called("added Label")));
            }
            assertEquals(states[h], cart().getString("review"), Report.changes(cart()).toString());
        }
    }

    /// 1 says that a screen changed, and a program that failed knows nothing about that.
    @Test
    void aFailureIsNotADifference() throws IOException {
        assertEquals(0, compare("Sum"));
        java.nio.file.Files.write(tmp.resolve("target/cn1-ui-diff/report/report.json"),
                java.util.Collections.singletonList("{\"screens\": 5}"));
        assertEquals(3, cli("list"), errors);
        assertTrue(errors.contains("says nothing about the screens"), errors);
    }

    /// Approved, and then the button was made taller too: the screen is open, and says why.
    @Test
    void whatIsOpenIsListed() throws IOException {
        pushed("New row", 20, 0);
        assertEquals(0, cli("approve", "Cart"));
        pushed("New row", 20, 60);
        assertEquals("new", cart().getString("review"));
        assertEquals(0, cli("list"));
        assertTrue(text.contains("[new] resized Button \"Pay\""), text);
    }

    /// `Sim.java mark` keeps its marks there, and can come before the first comparison.
    @Test
    void aMarkIsNoReasonNotToRun() throws IOException {
        SourceChangesTest.write(new File(tmp.toFile(), "codenameone_settings.properties"), "codename1.mainName=A\n");
        SourceChangesTest.write(new File(tmp.toFile(), "target/cn1-ui-diff/marks/before/Cart.tsv"), "x");
        SourceChangesTest.write(new File(tmp.toFile(), "target/cn1-ui-diff/recording.flow"), "x");
        assertEquals(3, cli("run"));
        assertFalse(errors.contains("not a UI diff's"), errors);
        assertTrue(errors.contains("git"), "it gets as far as asking for a base: " + errors);
    }

    /// The window is closed while it compares: the build it waits for has to end as well.
    @Test
    void aComparisonEndsWithTheWindow() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeFalse(Proc.isWindows(), "the build here is a shell script");
        File root = new File(tmp.toFile().getCanonicalFile(), "app");
        SourceChangesTest.write(new File(root, "common/codenameone_settings.properties"), "codename1.mainName=A\n"
                + "codename1.packageName=com.example\n");
        SourceChangesTest.write(new File(root, "pom.xml"), "<project/>\n");
        SourceChangesTest.write(new File(root, "mvnw"),
                "#!/bin/sh\necho $$ > pid.part\nmv pid.part pid\nexec sleep 120\n");
        assertTrue(new File(root, "mvnw").setExecutable(true));
        Proc.git(root, "init", "-q");
        SourceChangesTest.commit(root, "Start");
        Process window = new ProcessBuilder(new File(System.getProperty("java.home"), "bin/java").getPath(), "-cp",
                System.getProperty("java.class.path"), Window.class.getName(), root.getPath())
                .redirectErrorStream(true).redirectOutput(new File(tmp.toFile(), "window.log")).start();
        assertTrue(window.waitFor(60, java.util.concurrent.TimeUnit.SECONDS), "it is still open");
        String log = new String(Files.readAllBytes(new File(tmp.toFile(), "window.log").toPath()), "UTF-8");
        assertTrue(new File(root, "pid").isFile(), log);
        String pid = new String(Files.readAllBytes(new File(root, "pid").toPath()), "UTF-8").trim();
        boolean alive = true;
        for (int i = 0; alive && i < 100; i++) {
            Thread.sleep(50);
            alive = new ProcessBuilder("kill", "-0", pid).redirectErrorStream(true)
                    .redirectOutput(new File(tmp.toFile(), "kill.log")).start().waitFor() == 0;
        }
        assertFalse(alive, "the build goes on without the window: " + log);
    }

    /// A program that compares and is closed as soon as the build has begun.
    static final class Window {
        private Window() {
        }

        public static void main(final String[] args) throws Exception {
            Thread t = new Thread() {
                @Override
                public void run() {
                    System.out.println(new UiModelSession(new File(args[0]), null).ask("run"));
                }
            };
            t.setDaemon(true);
            t.start();
            for (int i = 0; i < 600 && t.isAlive() && !new File(args[0], "pid").isFile(); i++) {
                Thread.sleep(50);
            }
            System.exit(0);
        }
    }

    @Test
    void theReportIsAPageOfItsOwnThatApplicationTextCannotBreak() throws IOException {
        compare("</script><b> <!--<script>");
        String page = page();
        assertTrue(page.contains("data:image/png;base64,"));
        assertEquals(1, page.split("</script>", -1).length - 1);
        assertFalse(page.contains("<!--<script>"), "after which </script> would not end the element");
        assertTrue(Files.isRegularFile(tmp.resolve("target/cn1-ui-diff/ui-diff.jar")));
    }

    @Test
    void mistakesAreSaidPlainly() throws IOException {
        assertEquals(3, cli("list"));
        assertTrue(errors.contains("no comparison has been made yet"), errors);
        assertEquals(2, cli("compare"));
        assertEquals(2, cli("list", "--colour", "red"));
        compare("Sum");
        assertEquals(3, cli("show", "Nowhere"));
        assertEquals(2, cli("approve"));
        assertEquals(3, cli("approve", "Help"), "nothing changed there");
        assertEquals(3, cli("approve", "Cart", "Nowhere"));
        assertEquals("new", cart().getString("review"), "one of the two is misspelt, so neither is decided");
        assertEquals(3, cli("approve", "Cart", "Help"));
        assertEquals("new", cart().getString("review"), "nothing changed in one of the two");
    }

    /// As an editor leaves it that does not end the last line.
    @Test
    void aReviewFileWithoutItsLastLineEnd() throws IOException {
        compare("Sum");
        assertEquals(0, cli("comment", "Cart", "--reason", "look at this"));
        java.nio.file.Path file = tmp.resolve("ui-review.jsonl");
        String all = new String(java.nio.file.Files.readAllBytes(file), java.nio.charset.StandardCharsets.UTF_8);
        java.nio.file.Files.write(file, all.trim().getBytes(java.nio.charset.StandardCharsets.UTF_8));
        assertEquals(0, cli("approve", "Cart"));
        assertEquals("approved", cart().getString("review"));
        assertEquals(2, java.nio.file.Files.readAllLines(file).size());
    }

    /// Whoever does not say it is a person is not recorded as one.
    @Test
    void aVerdictWithoutARoleIsAnAgents() throws IOException {
        compare("Sum");
        UiModelSession session = new UiModelSession(tmp.toFile(), null);
        session.ask("verdict " + new JSONObject().put("verdict", "approved").put("target", "Cart"));
        JSONObject review = Report.changes(cart()).get(0).getJSONObject("review");
        assertEquals("agent", review.getString("role"));
        assertEquals("agent", review.getString("by"));
        assertTrue(session.ask("verdict {\"verdict\":\"approved\",\"target\":\"Cart\",\"role\":\"boss\"}")
                .contains("a role is person or agent"));
    }

    /// The application starts on the form that is also listed under its own name.
    @Test
    void aVerdictGoesToTheScreenOfThatName() throws IOException {
        File one = new File(before.getParentFile(), "one");
        File two = new File(before.getParentFile(), "two");
        for (File side : new File[]{one, two}) {
            Screens.C l = Screens.label(1, 0, side == one ? "Total" : "Sum"); // NOPMD CompareObjectsWithEquals
            new Screens.Side(side).add("_start", "start", "ok", Screens.form(), l).add("CartForm", Screens.form(), l)
                    .add("order.Cart", "flow", "ok", Screens.form("com.example.PayForm"), l)
                    .add("order.Again", "flow", "ok", Screens.form("com.example.PayForm"), l);
        }
        cli("compare", "--before", one.getPath(), "--after", two.getPath());
        assertEquals(0, cli("approve", "CartForm"));
        assertTrue(text.startsWith("approved CartForm;"), text);
        cli("list");
        assertTrue(text.contains("CHANGED CartForm [approved]"), text);
        assertTrue(text.contains("CHANGED _start (com.example.CartForm) [new]"), text);
        assertEquals(3, cli("approve", "PayForm"));
        assertTrue(errors.contains("PayForm is several screens, name one of them: order.Cart, order.Again"), errors);
        cli("approve", "order.Cart");
        cli("list");
        assertTrue(text.contains("CHANGED order.Again (com.example.PayForm) [new]"), text);
        assertEquals(0, cli("compare", "--before", one.getPath(), "--after", two.getPath(), "--expect",
                "CartForm,PayForm"), "to expect a class is to expect every screen of it: " + errors);
    }

    private void compareIn(String label, String... modes) throws IOException {
        File one = new File(before.getParentFile(), "in-before");
        File two = new File(before.getParentFile(), "in-" + label + modes.length);
        Screens.Side b = new Screens.Side(one).add("Cart", Screens.form(), Screens.label(1, 0, "Total"));
        Screens.Side a = new Screens.Side(two).add("Cart", Screens.form(), Screens.label(1, 0, label));
        for (String mode : modes) {
            b.in(mode, "Cart", Screens.form(), Screens.label(1, 0, "Total"));
            a.in(mode, "Cart", Screens.form(), Screens.label(1, 0, label));
        }
        cli("compare", "--before", one.getPath(), "--after", two.getPath());
    }

    @Test
    void anApprovalDoesNotDependOnHowManySizesWereRun() throws IOException {
        compareIn("Sum", "desktop-light");
        cli("approve", "Cart");
        compareIn("Sum");
        assertTrue(text.contains("[approved]"), "fewer sizes: " + text);
        compareIn("Sum", "desktop-light", "phone-dark");
        assertTrue(text.contains("CHANGED Cart (com.example.CartForm) [approved]"), "the same change in dark: " + text);
        compareIn("Amount", "desktop-light");
        assertTrue(text.contains("[reopened]"), text);
    }

    /// The screen a change was rejected on fails now: that is not the change being gone.
    @Test
    void aRejectionThatWasNotCheckedIsNotResolved() throws IOException {
        compareIn("Sum", "phone-dark");
        cli("reject", "Cart", "--reason", "keep the wording");
        File broken = new File(before.getParentFile(), "broken");
        new Screens.Side(broken).add("Cart", "form", "NullPointerException");
        cli("compare", "--before", new File(before.getParentFile(), "in-before").getPath(), "--after",
                broken.getPath());
        assertFalse(text.contains("[resolved]"), text);
        assertTrue(text.contains("REJECTED AND NOT CHECKED THIS TIME") && text.contains("keep the wording"), text);
        File light = new File(before.getParentFile(), "light");
        new Screens.Side(light).add("Cart", Screens.form(), Screens.label(1, 0, "Total"));
        cli("compare", "--before", light.getPath(), "--after", light.getPath());
        assertFalse(text.contains("[resolved]"), "dark mode was not looked at: " + text);
        compareIn("Total", "phone-dark");
        assertTrue(text.contains("[resolved] Cart"), text);
        assertFalse(text.contains("NOT CHECKED"), text);
    }

    /// Two captures that share no size compare nothing, and that is not "no difference".
    @Test
    void capturesWithNothingInCommonFailExpect() throws IOException {
        File other = new File(before.getParentFile(), "other");
        new Screens.Side(other).add("Cart", "form", "ok").in("watch-dark", "Cart", Screens.form(),
                Screens.label(1, 0, "Total"));
        assertEquals(1, cli("compare", "--before", before.getPath(), "--after", other.getPath(), "--expect", "none"));
        assertTrue(text.contains("no size or mode in common: phone-light and watch-dark"), text);
    }

    /// A size one side has no picture of may hide anything, whatever the others show.
    @Test
    void aSizeThatWasNotComparedFailsExpect() throws IOException {
        File one = new File(before.getParentFile(), "one");
        File two = new File(before.getParentFile(), "two");
        Screens.C[] cs = {Screens.form(), Screens.label(1, 0, "Total")};
        new Screens.Side(one).add("Cart", cs).in("phone-dark", "Cart", cs);
        new Screens.Side(two).add("Cart", "form", "NullPointerException", cs).in("phone-dark", "Cart");
        assertEquals(1, cli("compare", "--before", one.getPath(), "--after", two.getPath(), "--expect", "none"));
        assertTrue(text.contains("not compared in phone-dark: NullPointerException"), text);
    }

    /// What was approved for a change that has been merged says nothing about the next one.
    @Test
    void verdictsTheBaseAlreadyHasAreHistory() throws IOException {
        compare("Sum");
        cli("approve", "Cart");
        Report report = Report.read(UiModelSession.reportFile(tmp.resolve("target/cn1-ui-diff").toFile()));
        File file = new File(tmp.toFile(), "ui-review.jsonl");
        List<String> merged = Files.readAllLines(file.toPath());
        Review later = new Review(file, merged);
        assertEquals("new", Report.changes(report.withReview(later).getJSONArray("screens").getJSONObject(0)).get(0)
                .getJSONObject("review").getString("state"));
        assertEquals("approved", Report.changes(report.withReview(new Review(file)).getJSONArray("screens")
                .getJSONObject(0)).get(0).getJSONObject("review").getString("state"));
        compare("Total");
        assertTrue(new Report(new JSONObject(report.json.toString()).put("screens", new org.json.JSONArray()))
                .withReview(later).getJSONArray("resolved").isEmpty(), "nor is it listed as gone for ever after");
    }
}
