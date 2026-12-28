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
package com.codename1.tools.advisor;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// What the window's editor does to a project.
class WorkbenchTest {
    private static final String SHOT = "common/src/main/java/com/acme/fixture/Shot.java";
    private static final String SETTINGS = "common/codenameone_settings.properties";
    private static final String WITH = "package com.acme.fixture;\n\nimport com.codename1.capture.Capture;\n\n"
            + "public class Shot {\n    String take() {\n        return Capture.capturePhoto();\n    }\n}\n";
    private static final String WITHOUT = WITH.replace("import com.codename1.capture.Capture;\n\n", "")
            .replace("Capture.capturePhoto()", "null");

    @TempDir
    File dir;

    private AdvisorSession open(Fixture f) throws IOException {
        String[] args = f.write();
        File lib = new File(dir, "framework");
        write(lib, "Capture.java", "package com.codename1.capture;\npublic class Capture {\n"
                + "    public static String capturePhoto() { return null; }\n    public int size;\n"
                + "    public String name(int a, String b) { return null; }\n    private void hidden() { }\n}\n");
        assertEquals(0, javax.tools.ToolProvider.getSystemJavaCompiler().run(null, null, null, "-d", lib.getPath(),
                "-source", "1.8", "-target", "1.8", "-nowarn", new File(lib, "Capture.java").getPath()));
        String[] all = Arrays.copyOf(args, args.length + 2);
        all[args.length] = "--compiled-with";
        all[args.length + 1] = lib.getPath();
        return AdvisorSession.open(all);
    }

    private static Report review(String... args) throws IOException {
        return Advisor.review(Options.parse(args).project(), false, Collections.<String>emptyList(), Options.quiet());
    }

    private static void write(File d, String path, String text) throws IOException {
        File f = new File(d, path);
        Files.createDirectories(f.getParentFile().toPath());
        Files.write(f.toPath(), text.getBytes(StandardCharsets.UTF_8));
    }

    private byte[] bytes(String path) throws IOException {
        return Files.readAllBytes(new File(dir, path).toPath());
    }

    private String text(String path) throws IOException {
        return new String(bytes(path), StandardCharsets.UTF_8);
    }

    @Test
    void aSavedClassIsReviewedWithoutTouchingTheBuild() throws IOException {
        Fixture f = new Fixture(dir).file(SHOT, WITHOUT);
        try (AdvisorSession s = open(f)) {
            assertFalse(s.report().contains("NSCameraUsageDescription is not set"), s.report());
            File built = new File(dir, "common/target/classes/com/acme/fixture/Shot.class");
            byte[] before = built.isFile() ? Files.readAllBytes(built.toPath()) : null;
            String answer = s.save(SHOT, WITHOUT, WITH);
            assertTrue(answer.contains("\"errors\":[]"), answer);
            assertTrue(s.report().contains("NSCameraUsageDescription is not set"), s.report());
            assertTrue(s.reload().contains("NSCameraUsageDescription is not set"), "no build has seen it yet");
            answer = s.undo(SHOT);
            assertTrue(answer.contains("\"errors\":[]"), answer);
            assertEquals(WITHOUT, text(SHOT));
            assertFalse(s.report().contains("NSCameraUsageDescription is not set"), s.report());
            assertArrayEquals(before, built.isFile() ? Files.readAllBytes(built.toPath()) : null);
            assertTrue(s.undo(SHOT).contains("error"));
        }
    }

    @Test
    void aBuildAfterTheChangeWins() throws IOException {
        Fixture f = new Fixture(dir).file(SHOT, WITHOUT);
        try (AdvisorSession s = open(f)) {
            s.save(SHOT, WITHOUT, WITH);
            File built = new File(dir, "common/target/classes/com/acme/fixture/Shot.class");
            write(dir, SHOT, WITHOUT);
            Files.createDirectories(built.getParentFile().toPath());
            assertEquals(0, javax.tools.ToolProvider.getSystemJavaCompiler().run(null, null, null, "-d",
                    new File(dir, "common/target/classes").getPath(), "-source", "1.8", "-target", "1.8", "-nowarn",
                    new File(dir, SHOT).getPath()));
            assertTrue(built.setLastModified(System.currentTimeMillis() + 5000));
            assertFalse(s.reload().contains("NSCameraUsageDescription is not set"));
        }
    }

    @Test
    void anErrorIsNoFix() throws IOException {
        Fixture f = new Fixture(dir).file(SHOT, WITHOUT);
        try (AdvisorSession s = open(f)) {
            s.save(SHOT, WITHOUT, WITH);
            String broken = WITH.replace("capturePhoto()", "captureFoto()");
            assertTrue(s.check(SHOT, broken).contains("\"line\":7"), s.check(SHOT, broken));
            assertEquals(WITH, text(SHOT), "a check writes nothing");
            assertTrue(s.save(SHOT, WITH, broken).contains("captureFoto"));
            assertTrue(s.report().contains("NSCameraUsageDescription is not set"), "what compiled last still counts");
        }
    }

    @Test
    void onlyWhatWasOpenedIsWrittenOver() throws IOException {
        Fixture f = new Fixture(dir).file(SHOT, WITHOUT);
        try (AdvisorSession s = open(f)) {
            String mine = WITHOUT + "// edited elsewhere\n";
            write(dir, SHOT, mine);
            assertTrue(s.save(SHOT, WITHOUT, WITH).contains("changed by another program"));
            assertEquals(mine, text(SHOT));
            assertFalse(s.save(SHOT, mine, WITH).contains("\"error\""));
            write(dir, SHOT, mine);
            assertTrue(s.undo(SHOT).contains("left alone"));
            assertEquals(mine, text(SHOT));
            assertTrue(s.save("../outside.txt", "", "x").contains("not a file of this project"));
            assertFalse(new File(dir.getParentFile(), "outside.txt").exists());
        }
    }

    @Test
    void membersOfWhatIsBeforeTheDot() throws IOException {
        try (AdvisorSession s = open(new Fixture(dir).file(SHOT, WITHOUT))) {
            String text = WITH.replace("        return Capture.capturePhoto();\n", "        Capture.\n        return null;\n");
            String statics = s.complete(SHOT, text, text.indexOf("Capture.\n") + 8);
            assertTrue(statics.contains("\"shown\":\"capturePhoto()\""), statics);
            assertFalse(statics.contains("name(") || statics.contains("hidden"), statics);
            text = WITH.replace("        return Capture.capturePhoto();\n",
                    "        Capture c = new Capture();\n        return c.na\n");
            String members = s.complete(SHOT, text, text.indexOf("c.na\n") + 4);
            assertTrue(members.contains("name(int, String)") && members.contains("\"inserted\":\"name(\""), members);
            assertFalse(members.contains("capturePhoto") || members.contains("hidden"), members);
            text = WITH.replace("capturePhoto()", "capturePhoto().trim().");
            members = s.complete(SHOT, text, text.indexOf("trim().") + 7);
            assertTrue(members.contains("substring(int, int)"), members);
            text = WITH.replace("return Capture.capturePhoto();", "Runnable r = () -> { new Capture().\n        return null;");
            members = s.complete(SHOT, text, text.indexOf("Capture().") + 10);
            assertTrue(members.contains("name(int, String)"), members);
        }
    }

    @Test
    void theSettingsOfferHintsAndTheirValues() throws IOException {
        try (AdvisorSession s = open(new Fixture(dir))) {
            String typed = "codename1.arg.android.disa";
            assertTrue(s.complete(SETTINGS, typed, typed.length()).contains("\"inserted\":\"disableR8=\""),
                    s.complete(SETTINGS, typed, typed.length()));
            typed = "codename1.arg.android.disableR8=";
            String values = s.complete(SETTINGS, typed, typed.length());
            assertTrue(values.contains("\"true\"") && values.contains("\"false\""), values);
        }
    }

    @Test
    void aSuggestionThatIsReadySettlesItsFinding() throws IOException {
        Fixture f = new Fixture(dir).hint("android.disableR8", "true")
                .source("String s = \"http://files.acme.com/a\";").source("com.codename1.io.Log.p(\"token \" + s);");
        String[] args = f.write();
        int ready = 0;
        for (int i = 0; i < 20; i++) {
            List<Check> checks = review(args).checks();
            int next = -1;
            for (int c = 0; c < checks.size() && next < 0; c++) {
                Suggestion g = checks.get(c).suggestion();
                next = g != null && g.isReady() && !g.isCode() ? c : -1;
            }
            if (next < 0) {
                break;
            }
            Check c = checks.get(next);
            String before = String.join("\n", Files.readAllLines(new File(dir, c.change().path()).toPath())) + "\n";
            String after = c.suggestion().apply(before);
            assertFalse(before.equals(after), c.rule().id());
            write(dir, c.change().path(), after);
            for (Check now : review(args).checks()) {
                assertFalse(now.outcome().isFinding() && now.rule() == c.rule() && now.subject().equals(c.subject())
                        && now.message().equals(c.message()) && now.where().equals(c.where()), c.rule().id() + " stays");
            }
            ready++;
        }
        assertTrue(ready >= 3, ready + " were ready");
    }

    @Test
    void anAddressASignInReturnsToKeepsItsValue() throws IOException {
        Report r = new Fixture(dir).source("String redirectUri = \"http://127.0.0.1/callback\";").review();
        int seen = 0;
        for (Check c : r.checks()) {
            if ("LOCAL-BACKEND".equals(c.rule().id()) && c.outcome() == Outcome.NOTE) {
                assertEquals(null, c.suggestion());
                seen++;
            }
        }
        assertEquals(1, seen, r.toText());
    }

    @Test
    void aLineNobodyChangedKeepsItsEnd() {
        assertEquals("a\r\nX\r\nc\nd", Workbench.merge("a\r\nb\r\nc\nd", "a\nX\nc\nd"));
        assertEquals("a\nb\r\nnew\nc\r\n", Workbench.merge("a\nb\r\nc\r\n", "a\nb\nnew\nc\n"));
        assertEquals("a\r\n", Workbench.merge("a\r\nb\r\n", "a\n"));
        assertEquals("x\ny\n", Workbench.merge("", "x\ny\n"));
        assertEquals("A\r\nb\nc\r\nD\r\n", Workbench.merge("a\r\nb\nc\r\nd\n", "A\nb\nc\nD\n"));
    }

    @Test
    void aNewSourceThatIsTakenBackLeavesNoClass() throws IOException {
        try (AdvisorSession s = open(new Fixture(dir))) {
            assertTrue(s.save(SHOT, "", WITH).contains("\"errors\":[]"));
            assertTrue(s.report().contains("NSCameraUsageDescription is not set"), s.report());
            assertTrue(s.undo(SHOT).contains("\"errors\":[]"));
            assertFalse(new File(dir, SHOT).exists());
            assertFalse(s.report().contains("NSCameraUsageDescription is not set"), s.report());
        }
    }

    @Test
    void aTestThatIsTakenBackLeavesTheApplicationsClass() throws IOException {
        String test = "common/src/test/java/com/acme/fixture/Shot.java";
        try (AdvisorSession s = open(new Fixture(dir).file(SHOT, WITHOUT))) {
            assertTrue(s.save(SHOT, WITHOUT, WITH).contains("\"errors\":[]"));
            assertFalse(s.save(test, "", WITHOUT).contains("\"error\""));
            assertFalse(s.undo(test).contains("\"error\""));
            assertTrue(s.report().contains("NSCameraUsageDescription is not set"), s.report());
        }
    }

    @Test
    void aFileThatGrewTooLargeIsTakenBack() throws IOException {
        StringBuilder big = new StringBuilder(WITHOUT);
        while (big.length() < 2000000) {
            big.append("// Every line of this is only here to make the file large.\n");
        }
        try (AdvisorSession s = open(new Fixture(dir).file(SHOT, WITHOUT))) {
            s.save(SHOT, WITHOUT, big.toString());
            assertTrue(new File(dir, SHOT).length() > 2000000);
            s.undo(SHOT);
            assertEquals(WITHOUT, text(SHOT));
        }
    }

    @Test
    void aClassBesideTheMainOneGoesWithItsSource() throws IOException {
        try (AdvisorSession s = open(new Fixture(dir).file(SHOT, WITHOUT))) {
            String two = WITHOUT + "class Helper { String s = com.codename1.capture.Capture.capturePhoto(); }\n";
            assertTrue(s.save(SHOT, WITHOUT, two).contains("\"errors\":[]"));
            assertTrue(s.report().contains("NSCameraUsageDescription is not set"), s.report());
            assertTrue(s.save(SHOT, two, WITHOUT).contains("\"errors\":[]"));
            assertFalse(s.report().contains("NSCameraUsageDescription is not set"), s.report());
        }
    }

    @Test
    void takingAChangeBackSaysWhatDoesNotCompile() throws IOException {
        String broken = WITHOUT + "class {\n";
        try (AdvisorSession s = open(new Fixture(dir).file(SHOT, broken))) {
            assertTrue(s.save(SHOT, broken, WITHOUT).contains("\"errors\":[]"));
            String answer = s.undo(SHOT);
            assertTrue(answer.contains("\"message\""), answer);
        }
    }

    @Test
    void aNameInAnyScriptCompiles() throws IOException {
        String path = SHOT.replace("Shot", "Fl\u00e4che");
        try (AdvisorSession s = open(new Fixture(dir))) {
            String answer = s.check(path, WITHOUT.replace("Shot", "Fl\u00e4che"));
            assertTrue(answer.contains("\"errors\":[]"), answer);
        }
    }

    @Test
    void whatAConditionDoesIsNotTakenFromIt() throws IOException {
        String key = "{ }";
        for (String above : new String[] {"if (debug)", "else", "for (;;) // all", "x();"}) {
            Fixture f = new Fixture(new File(dir, "p" + above.length())).source("void a(boolean debug, String email) {")
                    .source(above).source("Log.p(\"for \" + email);").source("next(); }");
            for (Check c : f.review().checks()) {
                if ("LOGS-PII".equals(c.rule().id()) && c.outcome().isFinding()) {
                    String text = String.join("\n", Files.readAllLines(new File(f.root(), c.change().path()).toPath()));
                    assertEquals(!"x();".equals(above), c.suggestion().apply(text).contains(key), above);
                    key = "{ }";
                }
            }
        }
    }

    @Test
    void oneOfTwoAddressesIsNoFinishedFix() throws IOException {
        Report r = new Fixture(dir).source("String[] s = {\"http://a.acme.com/a\", \"http://b.acme.com/b\"};").review();
        for (Check c : r.checks()) {
            if ("CLEARTEXT".equals(c.rule().id())) {
                assertFalse(c.suggestion().isReady());
            }
        }
    }

    @Test
    void aPropertyIsNotAddedToTheValueAboveIt() {
        for (String end : new String[] {"a=b\\", "a=b\\\n"}) {
            assertEquals("a=b\\\n\nc=d\n", SettingsFile.parse(end).apply("d", "c").text);
        }
        assertEquals("# b\\\nc=d\n", SettingsFile.parse("# b\\\n").apply("d", "c").text);
        assertEquals("a=b\nc=d\n", SettingsFile.parse("a=b").apply("d", "c").text);
    }

    @Test
    void codeGoesWhereTheCursorIsWithItsImports() {
        Suggestion s = Suggestion.code("t", Collections.singletonList("a.b.C"), Arrays.asList("C c = new C();", "c.go();"));
        assertEquals("package p;\nimport a.b.C;\nclass X {\n    void m() {\n        C c = new C();\n        c.go();\n    }\n}\n",
                s.placed("package p;\nclass X {\n    void m() {\n    }\n}\n", "package p;\nclass X {\n    void m() {\n".length()));
        assertEquals("import a.b.*;\nC c = new C();\nc.go();\nint i;", s.placed("import a.b.*;\nint i;", 16));
    }

    @Test
    void theTransparentPartOfAnIconIsFilledAndCanBeTakenBack() throws IOException {
        Fixture f = new Fixture(dir);
        try (AdvisorSession s = AdvisorSession.open(f.write())) {
            BufferedImage img = new BufferedImage(512, 512, BufferedImage.TYPE_INT_ARGB);
            for (int y = 40; y < 472; y++) {
                for (int x = 40; x < 472; x++) {
                    img.setRGB(x, y, 0xff2060a0);
                }
            }
            File icon = new File(dir, "common/icon.png");
            javax.imageio.ImageIO.write(img, "png", icon);
            byte[] before = Files.readAllBytes(icon.toPath());
            assertTrue(s.reload().contains("transparent pixels, and"), s.report());
            assertFalse(s.fillIcon("common/icon.png").contains("\"error\""));
            assertFalse(s.report().contains("transparent pixels, and"), s.report());
            int corner = javax.imageio.ImageIO.read(icon).getRGB(0, 0);
            assertEquals(0x2060a0 & 0xf0f0f0, corner & 0xf0f0f0, "it continues the picture's own background");
            assertFalse(s.undo("common/icon.png").contains("\"error\""));
            assertArrayEquals(before, Files.readAllBytes(icon.toPath()));
        }
    }
}
