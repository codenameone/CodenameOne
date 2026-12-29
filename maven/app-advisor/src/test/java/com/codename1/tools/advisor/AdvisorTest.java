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

import com.sun.net.httpserver.HttpServer;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.PrintStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.nio.file.StandardCopyOption;
import java.util.Collections;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// The review as a whole: what the table of rules cannot say, the command line and the session.
class AdvisorTest {
    private static final String R8 = "android.disableR8";

    @TempDir
    File dir;

    private static String read(File f) throws IOException {
        return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
    }

    private File settings() {
        return new File(dir, "common/codenameone_settings.properties");
    }

    private static Check first(Report r, String id) {
        for (Check c : r.checks()) {
            if (c.rule().id().equals(id)) {
                return c;
            }
        }
        throw new AssertionError("no row for " + id);
    }

    @Test
    void aMapWithACentreAsksForNoLocation(@TempDir File classes) throws IOException {
        for (String[] c : new String[][] {{"()V", "1"}, {"(Lcom/codename1/maps/providers/MapProvider;)V", "1"},
            {"(Lcom/codename1/maps/providers/MapProvider;Lcom/codename1/maps/Coord;I)V", "0"}}) {
            org.objectweb.asm.ClassWriter w = new org.objectweb.asm.ClassWriter(0);
            w.visit(52, 1, "a/B", null, "java/lang/Object", null);
            org.objectweb.asm.MethodVisitor m = w.visitMethod(9, "x", "()V", null, null);
            m.visitMethodInsn(183, "com/codename1/maps/MapComponent", "<init>", c[0], false);
            m.visitMaxs(9, 9);
            m.visitEnd();
            Files.write(new File(classes, "B.class").toPath(), w.toByteArray());
            assertEquals(Integer.parseInt(c[1]), ClassIndex.read(Collections.singletonList(classes),
                    Collections.<File>emptyList()).find(PermissionRules.reaches("location")).size(), c[0]);
        }
    }

    private static boolean webAsksFor(Report r, String name) {
        for (Permission p : r.permissions()) {
            if (p.target() == Target.WEB && p.name().equals(name)) {
                return true;
            }
        }
        return false;
    }

    @Test
    void aPageAsksForACall(@TempDir File dir) throws IOException {
        Report r = new Fixture(dir).call("com/codename1/webrtc/WebRtc#openUserMedia").review();
        assertTrue(webAsksFor(r, "Camera") && webAsksFor(r, "Microphone"));
        r = new Fixture(new File(dir, "voice")).call("com/codename1/webrtc/WebRtc#openUserMedia(audio)").review();
        assertTrue(!webAsksFor(r, "Camera") && webAsksFor(r, "Microphone"));
    }

    @Test
    void aPageOpensTheCameraWithItsSound(@TempDir File dir) throws IOException {
        Fixture f = new Fixture(dir).call("com/codename1/camera/Camera#open");
        assertTrue(webAsksFor(f.review(), "Microphone"));
        f.call("com/codename1/camera/CameraSessionOptions#captureAudio(false)");
        assertFalse(webAsksFor(f.review(), "Microphone"));
        f.call("com/codename1/camera/CameraSessionOptions#captureAudio");
        assertTrue(webAsksFor(f.review(), "Microphone"));
    }

    @Test
    void aBrowserAsksForWhatTheComponentsReach(@TempDir File dir) throws IOException {
        String json = new Fixture(dir).call("com/codename1/components/AudioRecorderComponent#<init>")
                .call("com/codename1/location/LocationButton#<init>").call("com/codename1/ui/Display#capturePhoto")
                .review().toJson();
        assertTrue(json.contains("Records sound.") && json.contains("Knows where") && json.contains("Takes pictures"), json);
    }

    @Test
    void whatARuntimeUsesIsShownWhereTheApplicationCallsIt(@TempDir File dir) throws IOException {
        Fixture f = new Fixture(dir).step("runtime com/codename1/ui/BrowserComponent#setURL")
                .step("call com/codename1/androidcompat/android/Web#show");
        for (Check c : f.review().checks()) {
            if ("WEB-WRAPPER".equals(c.rule().id())) {
                assertEquals("common/src/main/java/com/acme/fixture/Main.java:1", c.where());
            }
        }
    }

    @Test
    void theIconIsTheOneTheSettingsName(@TempDir File dir) throws IOException {
        File icon = new File(dir, "common/icon.png");
        Fixture f = new Fixture(dir).setting("codename1.icon=branding/app.png");
        assertTrue(new File(dir, "common/branding").mkdirs());
        assertTrue(icon.renameTo(new File(dir, "common/branding/app.png")));
        assertEquals(Arrays.asList(Outcome.PASS), Fixture.outcomes(f.review(), "ICON-MISSING"));
    }

    @Test
    void aCleanProjectHasNoFindingAndSaysWhatWasRead() throws IOException {
        Report r = new Fixture(dir).review();
        assertTrue(Check.open(r.checks()).isEmpty(), r.toText());
        for (Check c : r.checks()) {
            assertFalse(c.message().isEmpty(), c.rule().id() + " passes without saying what it read");
        }
        for (Target t : Target.values()) {
            assertEquals(Outcome.PASS, r.verdict(t));
        }
    }

    @Test
    void aPomOnTheClassPathIsNotOpenedAndADamagedJarStopsTheReview() throws IOException {
        String[] args = new Fixture(dir).write();
        File pom = new File(dir, "platform-1.0.pom");
        Files.write(pom.toPath(), "<project/>".getBytes(StandardCharsets.UTF_8));
        List<String> with = new ArrayList<String>(Arrays.asList(args));
        with.add("--libraries");
        with.add(pom.getPath());
        Options o = Options.parse(with.toArray(new String[0]));
        assertTrue(o.project().libraries().isEmpty());
        assertFalse(Advisor.review(o.project(), false, o.urls(), Options.quiet()).checks().isEmpty());
        File jar = new File(dir, "broken.jar");
        Files.write(jar.toPath(), "<project/>".getBytes(StandardCharsets.UTF_8));
        with.set(with.size() - 1, jar.getPath());
        Options broken = Options.parse(with.toArray(new String[0]));
        assertThrows(IOException.class,
                () -> Advisor.review(broken.project(), false, broken.urls(), Options.quiet()));
    }

    @Test
    void aClassThatOnlyImplementsAnInterfaceIsNamedByItsFile() throws IOException {
        Report r = new Fixture(dir).implementing("com/codename1/payment/PurchaseCallback").review();
        assertEquals("common/src/main/java/com/acme/fixture/Main.java", first(r, "IAP-NO-RESTORE").where());
    }

    @Test
    void aPaywallIsTheOneThatRestores() throws IOException {
        Report r = new Fixture(dir).implementing("com/codename1/payment/PurchaseCallback")
                .implementing("com/codename1/payment/paywall/PaywallListener").review();
        assertEquals(Outcome.PASS, first(r, "IAP-NO-RESTORE").outcome());
    }

    @Test
    void theSameProjectGivesTheSameReportWithoutNamingTheMachine() throws IOException {
        Fixture f = new Fixture(dir).hint(R8, "true").call("com/codename1/capture/Capture#capturePhoto");
        String once = f.review().toJson();
        assertEquals(once, f.review().toJson());
        assertFalse(once.contains(dir.getPath()), once);
        new org.json.JSONObject(once);
    }

    @Test
    void whatTheBaseProjectHasIsFoundMissing() throws IOException {
        File icon = new File(dir, "common/icon.png");
        Fixture f = new Fixture(dir);
        String[] args = f.write();
        String text = read(settings());
        Files.write(settings().toPath(), text.replace("codename1.version=1.0\n", "")
                .replace("codename1.arg.ios.appUsesNonExemptEncryption=false\n", "").getBytes(StandardCharsets.UTF_8));
        File main = new File(dir, "common/src/main/java/com/acme/fixture/Main.java");
        Files.write(main.toPath(), read(main).replaceAll("(?i)privacy", "x").getBytes(StandardCharsets.UTF_8));
        assertTrue(icon.isFile());
        Options o = Options.parse(args);
        Report r = Advisor.review(o.project(), false, o.urls(), Options.quiet());
        assertEquals(Outcome.NOTE, first(r, "NO-VERSION").outcome());
        assertEquals(Outcome.NOTE, first(r, "EXPORT-COMPLIANCE").outcome());
        assertEquals("false", first(r, "EXPORT-COMPLIANCE").fix().value());
        assertEquals(Outcome.WARNING, first(r, "NO-PRIVACY-LINK").outcome());
    }

    @Test
    void everyListedRiskIsReportedForAnAnnotatedHintAndForACatalogOne() throws IOException {
        Report r = new Fixture(dir).hint(R8, "true").hint("windows.debug", "true").review();
        assertEquals(2, Fixture.outcomes(r, "HINT-RISK").size(), r.toText());
        assertEquals(R8, first(r, "HINT-RISK").fix().hint());
        for (HintRow h : r.hints()) {
            assertFalse(h.doc().isEmpty() && R8.equals(h.name()), "the window shows what a hint does");
        }
    }

    @Test
    void manyScreensAroundAWebPageAreAnApplication() throws IOException {
        Fixture f = new Fixture(dir).call("com/codename1/ui/BrowserComponent#setURL");
        assertEquals(Outcome.WARNING, first(f.review(), "WEB-WRAPPER").outcome());
        for (int i = 0; i < 3; i++) {
            f.source("Form f" + i + " = new Form();");
        }
        assertEquals(Outcome.PASS, first(f.review(), "WEB-WRAPPER").outcome());
    }

    @Test
    void anAcceptedFindingStaysInTheReportAndFailsNothing() throws IOException {
        Fixture f = new Fixture(dir).source("String s = \"Lorem ipsum\";");
        assertTrue(f.review().fails(Outcome.BLOCKER));
        f.file("store-audit-accepted.txt", "PLACEHOLDER common/src -- Sample text the user replaces\n");
        Report r = f.review();
        assertFalse(r.fails(Outcome.NOTE), r.toText());
        assertEquals(1, r.accepted());
        assertEquals("Sample text the user replaces", first(r, "PLACEHOLDER").accepted());
        f.file("store-audit-accepted.txt", "PLACEHOLDER common/else -- Another file\n");
        assertTrue(f.review().fails(Outcome.BLOCKER));
    }

    @Test
    void anExitStatusTellsAFindingFromAMistake() throws IOException {
        String[] args = new Fixture(dir).hint(R8, "true").write();
        assertEquals(0, run(args));
        assertEquals(1, run(with(args, "--fail-on", "warning")));
        assertEquals(0, run(with(args, "--fail-on", "never")));
        assertEquals(2, run(with(args, "--fail-on", "sometimes")));
        assertEquals(2, run(with(args, "--nonsense", "x")));
        assertEquals(2, run("--project", new File(dir, "nowhere").getPath()));
        assertEquals(2, run(with(args, "--capabilities", new File(dir, "nowhere").getPath())));
        assertEquals(2, run(with(args, "--accepted", new File(dir, "nowhere").getPath())));
        assertEquals(2, run(with(args, "--classes", new File(dir, "nowhere").getPath())));
        File out = new File(dir, "out/report.json");
        assertEquals(0, run(with(args, "--format", "json", "--out", out.getPath())));
        new org.json.JSONObject(read(out));
    }

    @Test
    void classesOfEveryLanguageAreRead() throws IOException {
        String[] args = new Fixture(dir).call("com/codename1/capture/Capture#capturePhoto").write();
        File java = new File(dir, "build/classes/java/main");
        File kotlin = new File(dir, "build/classes/kotlin/main/com/acme/fixture");
        Files.createDirectories(java.toPath());
        Files.createDirectories(kotlin.toPath());
        Files.move(new File(dir, "common/target/classes/com/acme/fixture/Main.class").toPath(),
                new File(kotlin, "Main.class").toPath());
        String dirs = java.getPath() + File.pathSeparator + new File(dir, "build/classes/kotlin/main").getPath()
                + File.pathSeparator + new File(dir, "build/classes/groovy/main").getPath();
        Options o = Options.parse(with(args, "--classes", dirs));
        Report r = Advisor.review(o.project(), false, o.urls(), Options.quiet());
        assertTrue(r.toText().contains("android.permission.RECORD_AUDIO"), r.toText());
    }

    @Test
    void aSettingOfTheCommandLineWinsAndIsNotChangedInTheFile() throws IOException {
        String[] args = with(new Fixture(dir).hint(R8, "false").write(), "--set", "codename1.arg." + R8 + "=true",
                "--set", "codename1.displayName=Other");
        Options o = Options.parse(args);
        Report r = Advisor.review(o.project(), false, o.urls(), Options.quiet());
        assertEquals("Other", r.name());
        assertEquals("true", hint(r, R8).value());
        assertEquals("command line or build script", hint(r, R8).where());
        String before = read(settings());
        assertTrue(AdvisorSession.open(args).apply(R8, null).contains("Change it there"));
        assertEquals(before, read(settings()));
    }

    private static HintRow hint(Report r, String name) {
        for (HintRow h : r.hints()) {
            if (h.name().equals(name)) {
                return h;
            }
        }
        throw new AssertionError("no hint " + name);
    }

    @Test
    void textIsReadInEveryLanguageOfAProject() throws IOException {
        String key = "\"sk-ant-" + "abcdefghijklmnopqrstuv\"";
        for (String path : new String[] {"unity/Assets/Net.cs", "python/net.py", "flutter/lib/net.dart"}) {
            File root = new File(dir, path.substring(0, path.indexOf('/')));
            Report r = new Fixture(root).file("common/src/main/" + path, "key = " + key + "\n").review();
            assertEquals("common/src/main/" + path + ":1", first(r, "SECRET-IN-CLIENT").where());
        }
        Report r = new Fixture(new File(dir, "res")).file("common/src/main/android/res/values/strings.xml",
                "<string name=\"a\">Coming soon</string>\n").review();
        assertEquals(Outcome.BLOCKER, first(r, "PLACEHOLDER").outcome());
    }

    @Test
    void singleQuotesAreTextToo() throws IOException {
        String key = "'sk-ant-" + "abcdefghijklmnopqrstuv'";
        for (String path : new String[] {"python/net.py", "flutter/lib/net.dart"}) {
            String at = "common/src/main/" + path;
            Fixture f = new Fixture(new File(dir, path.substring(0, 4))).file(at, "it = \"it's\"\nkey = " + key
                    + "\nb = Button('Allow')\nu = 'http://foo.com/x'\ns = '''\nComing \"soon\"\n'''\nt = 'Coming soon'\n");
            Report r = f.review();
            assertEquals(at + ":2", first(r, "SECRET-IN-CLIENT").where());
            assertEquals(at + ":3", first(r, "PREPROMPT-ALLOW").where());
            assertEquals(at + ":4", first(r, "CLEARTEXT").where());
            assertEquals(at + ":8", first(r, "PLACEHOLDER").where());
        }
    }

    @Test
    void markupIsReadWithoutItsCommentsAndNames() throws IOException {
        String at = "common/src/main/android/res/values/strings.xml";
        String key = "sk-ant-" + "abcdefghijklmnopqrstuv";
        Report r = new Fixture(new File(dir, "a")).file(at, "<!DOCTYPE p SYSTEM \"http://java.sun.com/p.dtd\">\n"
                + "<p xmlns=\"http://xmlns.jcp.org/x\" xmlns:a='http://a.org/b'>\n<!-- \"Coming soon\"\n \"Coming soon\" -->\n"
                + "<!-- key --><string name='k'>" + key + "</string>\n</p>\n").review();
        assertEquals(Outcome.PASS, first(r, "CLEARTEXT").outcome());
        assertEquals(Outcome.PASS, first(r, "PLACEHOLDER").outcome());
        assertEquals(at + ":5", first(r, "SECRET-IN-CLIENT").where());
        r = new Fixture(new File(dir, "b")).file(at, "<p u='http://foo.com/x'>\n<s>\n  Coming soon\n</s></p>\n").review();
        assertEquals(at + ":1", first(r, "CLEARTEXT").where());
        assertEquals(at + ":3", first(r, "PLACEHOLDER").where());
    }

    @Test
    void textsAreFoundInEveryFormTheyAreWritten() {
        assertEquals("  <t u=\"x>y\" v=\"it's\">\"t\"</t>", SourceText.readable("xml", "  <t u='x>y' v=\"it's\">t</t>"));
        assertEquals("<t>\n \"one two\"\r\n\n</t>", SourceText.readable("xml", "<t>\n one\r\n two\n</t>"));
        assertTrue(SourceText.readable("xml", "<!DOCTYPE r SYSTEM 'http://a/b.dtd' [\n<!ENTITY k 'http://b'>\n]>")
                .contains("k \"http://b\""));
        assertFalse(SourceText.readable("xml", "<!DOCTYPE r SYSTEM 'http://a/b.dtd' [\n]>").contains("http"));
        assertEquals("p = r\"C:\\\"; u = \"x\";", SourceText.readable("dart", "p = r'C:\\'; u = 'x';"));
        assertEquals("p = \"a\\'b\"; u = \"x\"", SourceText.readable("py", "p = 'a\\'b'; u = 'x'"));
        assertEquals("  u = \"x\";", SourceText.readable("dart", "/* it's /* a ''' */ b */ u = 'x';"));
        assertEquals("t = \"a${v ? \"video/*\" : {\"x\": \"//b\"}}c\"; u = \"x\"",
                SourceText.readable("dart", "t = 'a${v ? 'video/*' : {'x': '//b'}}c'; u = 'x'"));
        assertEquals("/* a\nu = \"x\"", SourceText.readable("dart", "/* a\nu = 'x'"));
        assertEquals("<t>\"Tap 'Allow' now\"</t><t>\"Coming soon\"</t>",
                SourceText.readable("xml", "<t>Tap \"Allow\" now</t><t>\"Coming soon\"</t>"));
        assertEquals("\nu = \"x\"", SourceText.readable("py", "# it's\nu = 'x'"));
    }

    /// Whatever is in a file, nothing moves to another line and the time grows with its length.
    @Test
    void noLineMovesAndNoFileTakesLong() {
        String pieces = "<>${}!-[]='\"\\/*#r\n&a ";
        java.util.Random random = new java.util.Random(7);
        for (int i = 0; i < 3000; i++) {
            StringBuilder sb = new StringBuilder(i % 3 == 0 ? "<!DOCTYPE" : i % 3 == 1 ? "<![CDATA[" : "<!--");
            for (int j = 0; j < 60; j++) {
                sb.append(pieces.charAt(random.nextInt(pieces.length())));
            }
            for (String type : new String[] {"xml", "py", "dart", "java", "kt", "cs", "properties"}) {
                assertEquals(breaks(sb.toString()), breaks(SourceText.readable(type, sb.toString())), type + ": " + sb);
            }
        }
        for (String s : new String[] {"<!--", "<![CDATA[", "<!DOCTYPE", "<a b='", "1.5-2.3c", "/*", "'''", "'", "<", "x ='a", "'${",
            "<a/> ", "<s n=\"a\">x</s>", "<![CDATA[x]]>", "<!-- -->", "<!DOCTYPE a>", "/* */", "x\n",
            "&", "&#1", "<b ", "<b '", "<b>", " <b>x", "<a h='x'>", "<?"}) {
            StringBuilder big = new StringBuilder("<a ");
            StringBuilder plain = new StringBuilder();
            while (plain.length() < 2000000) {
                big.append(s);
                plain.append(s);
            }
            org.junit.jupiter.api.Assertions.assertTimeoutPreemptively(java.time.Duration.ofSeconds(10), () -> {
                for (String type : new String[] {"xml", "py", "dart", "java", "kt", "cs", "properties"}) {
                    SourceText.readable(type, big.toString());
                    SourceText.readable(type, plain.toString());
                }
            }, s);
        }
    }

    private static int breaks(String s) {
        return s.replaceAll("[^\n]", "").length();
    }

    @Test
    void aCommentIsNotTextAndTheCodeAfterItIs() throws IOException {
        Report r = new Fixture(new File(dir, "a")).source("/* \"Coming soon\" */ int x;").review();
        assertEquals(Outcome.PASS, first(r, "PLACEHOLDER").outcome());
        r = new Fixture(new File(dir, "b")).source("/* title */ String x = \"Coming soon\";").review();
        assertEquals(Outcome.BLOCKER, first(r, "PLACEHOLDER").outcome());
    }

    @Test
    void anAddressASignInReturnsToIsFineInEitherQuote() throws IOException {
        Report r = new Fixture(dir).file("common/src/main/python/a.py", "callback = 'http://localhost:8080/x'\n")
                .file("common/src/main/android/res/values/s.xml", "<string name='callback_url'>http://localhost:80/</string>\n")
                .review();
        assertEquals(Outcome.NOTE, first(r, "LOCAL-BACKEND").outcome());
    }

    @Test
    void oneMissingLocationTextIsOneFinding() throws IOException {
        Report r = new Fixture(dir).call("com/codename1/io/wifi/WiFi#getInstance").hint("ios.locationUsageDescription", "false")
                .hint("ios.NSLocationWhenInUseUsageDescription", "false").review();
        assertEquals(java.util.Collections.singletonList(Outcome.BLOCKER), Fixture.outcomes(r, "PURPOSE-MISSING"));
    }

    @Test
    void scriptsOfTheUnityEditorDoNotShip() throws IOException {
        String text = "var s = \"Coming soon\";\n";
        assertEquals(Outcome.PASS, first(new Fixture(new File(dir, "a")).file(
                "common/src/main/unity/Assets/Editor/Tool.cs", text).review(), "PLACEHOLDER").outcome());
        File module = new File(dir, "m/src/main/unity/Assets/Editor");
        Files.createDirectories(module.toPath());
        Files.write(new File(module, "Tool.cs").toPath(), text.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        assertEquals(0, Sources.read(new File(dir, "m"), java.util.Collections.singletonList(new File(dir, "m/src/main")))
                .count());
        assertEquals(Outcome.BLOCKER, first(new Fixture(new File(dir, "b")).file(
                "common/src/main/unity/Assets/Game/Tool.cs", text).review(), "PLACEHOLDER").outcome());
    }

    @Test
    void reviewingAgainSeesWhatWasBuiltSince() throws IOException {
        String[] args = new Fixture(dir).write();
        File kotlin = new File(dir, "build/kotlin");
        AdvisorSession s = AdvisorSession.open(with(args, "--classes", new File(dir, "common/target/classes").getPath()
                + File.pathSeparator + kotlin.getPath()));
        assertFalse(s.report().contains("RECORD_AUDIO"));
        File made = new File(dir, "made");
        new Fixture(made).call("com/codename1/capture/Capture#capturePhoto").write();
        Files.createDirectories(kotlin.toPath());
        Files.copy(new File(made, "common/target/classes/com/acme/fixture/Main.class").toPath(),
                new File(kotlin, "Photo.class").toPath());
        assertTrue(s.reload().contains("RECORD_AUDIO"));
    }

    @Test
    void whatCannotBeReadIsNoCleanReport() throws IOException {
        AdvisorSession s = AdvisorSession.open(new Fixture(dir).write());
        File settings = new File(dir, "common/codenameone_settings.properties");
        File aside = new File(dir, "aside");
        assertTrue(settings.renameTo(aside));
        assertTrue(s.reload().contains("\"error\""));
        assertTrue(s.markdown().contains("\"error\""), s.markdown());
        assertTrue(aside.renameTo(settings));
        assertFalse(s.reload().contains("\"error\""));
        Files.delete(new File(dir, "common/target/classes/com/acme/fixture/Main.class").toPath());
        assertTrue(s.reload().contains("Compile the project first"), s.report());
    }

    @Test
    void theVersionOfJavaALibraryNeedsIsAMinimum() throws IOException {
        Fixture f = new Fixture(dir).hint("java.version", "17")
                .file("lib/META-INF/codenameone/a/codenameone_library_required.properties", "codename1.arg.java.version=17\n");
        f.argument("--libraries", new File(dir, "lib").getPath());
        AdvisorSession s = AdvisorSession.open(f.write());
        assertTrue(s.preview("java.version", "8").contains("needs Java 17"), s.preview("java.version", "8"));
        assertTrue(s.preview("java.version", "abc").contains("needs Java 17"));
        assertTrue(s.preview("java.version", null).contains("needs Java 17"));
        assertTrue(s.preview("java.version", "21").contains("added"));
    }

    @Test
    void theCommentsOfCodeAreLeftOut() {
        assertEquals("a(\"/*\", '\"');  b", SourceText.readable("java", "a(\"/*\", '\"');/* \"x */ b// c"));
        assertEquals("a = @\"c:\\\"; ", SourceText.readable("cs", "a = @\"c:\\\"; // \"b\""));
        assertEquals("a = \"\"\"\n// \"x\"\n\"\"\" ", SourceText.readable("kt", "a = \"\"\"\n// \"x\"\n\"\"\" // y"));
        assertEquals("\n  b", SourceText.readable("kt", "/* a /* c */\n */ b"));
        assertEquals("a.b =\"c: d\"\r\n\nk=\"v\"\n\"x://y\"\n", SourceText.readable("properties",
                "a.b = c\\: d\r\n! no\nk v \\\n  x://y\n"));
        assertEquals("x /* y", SourceText.readable("java", "x /* y"));
    }

    @Test
    void bothNamesOfAConflictShowIt() throws IOException {
        Report r = new Fixture(dir).hint("and.captureRecord", "enabled").hint("android.captureRecord", "disabled").review();
        assertEquals(Outcome.WARNING, hint(r, "and.captureRecord").outcome());
        assertEquals(Outcome.WARNING, hint(r, "android.captureRecord").outcome());
    }

    @Test
    void acceptingOneModeAcceptsNoOther() throws IOException {
        Fixture f = new Fixture(dir).hint("ios.background_modes", "location,remote-notification");
        String[] args = f.write();
        assertFalse(AdvisorSession.open(args).accept("UNUSED-ENTITLEMENT", "location", "A test").contains("error"));
        int open = 0;
        for (Check c : f.review().checks()) {
            open += "UNUSED-ENTITLEMENT".equals(c.rule().id()) && c.isOpen() ? 1 : 0;
        }
        assertEquals(1, open);
    }

    @Test
    void aTextEndsWhereItsLanguageEndsIt() throws IOException {
        String cs = "common/src/main/unity/Assets/Net.cs";
        assertEquals(Outcome.BLOCKER, first(new Fixture(new File(dir, "a")).file(cs, "class N { void F() {\n"
                + "string redirect = @\"C:\\\"; Get(\"http://localhost/api\");\n} }\n").review(), "LOCAL-BACKEND").outcome());
        assertEquals(Outcome.BLOCKER, first(new Fixture(new File(dir, "b")).source(
                "String redirect = \"a\\\";b\"; get(\"http://localhost/api\");").review(), "LOCAL-BACKEND").outcome());
        assertEquals(Outcome.NOTE, first(new Fixture(new File(dir, "c")).file("common/src/main/python/net.py",
                "redirect = \"\"\"a\\\"\"\"; get(\"http://localhost/api\")\n\"\"\"\n").review(), "LOCAL-BACKEND").outcome());
        assertEquals("a = \"\"\"\"x\"\"\"y\"\"\"\"; ", SourceText.readable("cs", "a = \"\"\"\"x\"\"\"y\"\"\"\"; // z"));
        assertEquals("a = \"\"\"x\"\"\"\"; ", SourceText.readable("kt", "a = \"\"\"x\"\"\"\"; // z"));
        assertEquals("a = @\"\"\"x\"\"\"; ", SourceText.readable("cs", "a = @\"\"\"x\"\"\"; // z"));
        StringBuilder pad = new StringBuilder();
        while (pad.length() < 350) {
            pad.append("x, ");
        }
        String kt = "common/src/main/kotlin/A.kt";
        String get = "; get(\"http://localhost/api\")";
        String[][] cases = {
            {"BLOCKER", "common/src/main/java/A.java", "String p = \"" + pad + "redirect\"" + get + ";"},
            {"BLOCKER", kt, "val redirect = \"\"\"a\"\"\"\"" + get},
            {"BLOCKER", cs, "string redirect = \"\"\"\"a\"\"\"b\"\"\"\"" + get + ";"},
            {"BLOCKER", cs, "string redirect = @\"\"\"a\"\"\"" + get + ";"},
            {"NOTE", "common/src/main/java/A.java", "String u = oauthUrl(\n" + pad + "\n" + pad + "\n\"http://localhost/api\");"},
            {"NOTE", "common/src/main/java/A.java", "String u = oauthUrl(" + pad + "\"http://localhost/a\", " + pad + "\"http://localhost/b\");"},
            {"BLOCKER", "common/src/main/java/A.java", "String u = url(\n" + pad + "\n\"http://localhost/api\");"},
            {"BLOCKER", "common/src/main/java/A.java", "oauth(" + pad + "); u = \"http://localhost/api\";"}};
        for (int i = 0; i < cases.length; i++) {
            assertEquals(cases[i][0], first(new Fixture(new File(dir, "case" + i)).file(cases[i][1], cases[i][2] + "\n").review(),
                    "LOCAL-BACKEND").outcome().name(), cases[i][1] + ": " + i);
        }
        String kept = "f(\"\"\"C:\\\"\"\")";
        assertFalse(LocalAddress.isOpen(kept, "kt") || LocalAddress.isOpen(kept, "cs"));
        assertTrue(LocalAddress.isOpen(kept, "py") && LocalAddress.isOpen(kept, "java"));
        assertFalse(LocalAddress.isOpen("f(r\"C:\\\")", "dart"));
        assertTrue(LocalAddress.isOpen("f(r\"C:\\\")", "py"));
    }

    @Test
    void aPortIsPartOfAnAddressAndALineIsNot() {
        Check c = new Check(RuleCatalog.get("CLEARTEXT"), Outcome.WARNING, "https://acme.com:8443", "m", "");
        assertEquals("CLEARTEXT https://acme.com:8443 -- why", Accepted.line("CLEARTEXT", c.where(), "why"));
        assertTrue(Accepted.matches(c, "https://acme.com:8443"));
        assertFalse(Accepted.matches(c, "https://acme.com:9443"));
        assertEquals("CLEARTEXT src/A.java -- why", Accepted.line("CLEARTEXT", "src/A.java:12:3", "why"));
    }

    @Test
    void whatIsWrongWithTheFileOfDismissalsIsNotDismissed() throws IOException {
        AdvisorSession s = AdvisorSession.open(new Fixture(dir).file("store-audit-accepted.txt", "CLEARTEXT x -- why\n").write());
        assertTrue(s.accept("STALE-ACCEPT", "store-audit-accepted.txt:1", "why").contains("error"));
        assertTrue(s.accept("ACCEPT-NO-REASON", "store-audit-accepted.txt:1", "why").contains("error"));
    }

    @Test
    void theClassesOfAnAndroidLibraryAreRead() throws IOException {
        java.io.ByteArrayOutputStream jar = new java.io.ByteArrayOutputStream();
        try (java.util.zip.ZipOutputStream z = new java.util.zip.ZipOutputStream(jar)) {
            z.putNextEntry(new java.util.zip.ZipEntry("com/acme/A.class"));
            z.write(7);
        }
        File aar = new File(dir, "lib.aar");
        try (java.util.zip.ZipOutputStream z = new java.util.zip.ZipOutputStream(Files.newOutputStream(aar.toPath()))) {
            z.putNextEntry(new java.util.zip.ZipEntry("classes.jar"));
            z.write(jar.toByteArray());
        }
        assertEquals(Collections.singleton("com/acme/A.class"), ClassIndex.entries(aar, "").keySet());
    }

    @Test
    void aPictureOfAnotherFormatIsAFinding() throws IOException {
        String at = "common/cn1-metadata/apple/en-US/screenshots/APP_IPHONE_67/1.png";
        Fixture f = new Fixture(dir).step("png " + at + " 1290 2796");
        javax.imageio.ImageIO.write(new java.awt.image.BufferedImage(1290, 2796, java.awt.image.BufferedImage.TYPE_INT_RGB),
                "bmp", new File(dir, at));
        assertEquals(Outcome.WARNING, first(f.review(), "LISTING-IMAGES").outcome());
    }

    @Test
    void aRiskIsAboutWhatTheBuildReads() {
        assertTrue(risk("linux.debug", "TRUE") && risk("windows.debug", "True") && risk("ios.interpHost", "TRUE"));
        assertTrue(risk("android.enableProguard", "FALSE") && risk("android.enableProguard", "false"));
        assertFalse(risk("android.enableProguard", "true"));
        String off = "<key>NSAllowsArbitraryLoads</key><true/>";
        assertTrue(risk("ios.plistInject", off));
        assertFalse(risk("ios.plistInject", "<!-- " + off + " -->"));
    }

    private static boolean risk(String hint, String value) {
        return com.codename1.build.shared.BuildHints.byName(hint).riskOf(value) != null;
    }

    @Test
    void aSubjectWithTheSeparatorIsWrittenAndMatched() {
        Check c = new Check(RuleCatalog.get("BUILD-REFUSES"), Outcome.BLOCKER, "iOS build", "m", "").about("a -- b\n c:12 d");
        String line = Accepted.line("BUILD-REFUSES", c.subject(), "why");
        assertEquals("BUILD-REFUSES a - b c d -- why", line);
        for (String s : new String[] {"a localhost:8080\n second", "tab:5\tz", "at 10:20:30 now", "x -- -- y", "-- z --",
            "two  spaces", "a :1 :2 b"}) {
            Check odd = new Check(c.rule(), Outcome.BLOCKER, "iOS build", "m", "").about(s);
            String l = Accepted.line("BUILD-REFUSES", s, "why");
            assertTrue(Accepted.matches(odd, l.substring("BUILD-REFUSES ".length(), l.indexOf(" -- "))), l);
        }
        Check place = new Check(c.rule(), Outcome.BLOCKER, "java/my -- lib/two  sp/A.java:7", "m", "");
        assertTrue(Accepted.matches(place, "java/my - lib/two sp/A.java"));
        assertTrue(Accepted.matches(place, "java/my"));
        assertTrue(Accepted.matches(c, "a - b c d"));
        assertFalse(Accepted.matches(new Check(c.rule(), Outcome.BLOCKER, "iOS build", "m", "").about("other"), "a - b c d"));
    }

    @Test
    void aTextThatIsTurnedOffIsMissing() throws IOException {
        Fixture f = new Fixture(dir).call("com/codename1/nfc/Nfc#getInstance").hint("ios.NFCReaderUsageDescription", "false");
        assertEquals(Outcome.BLOCKER, first(f.review(), "PURPOSE-MISSING").outcome());
    }

    @Test
    void aLibraryThatIsNotThereIsAMistake() throws IOException {
        String[] args = new Fixture(dir).write();
        assertEquals(2, run(with(args, "--libraries", new File(dir, "gone.jar").getPath())));
        assertEquals(0, run(with(args, "--libraries", new File(dir, "resources").getPath())));
    }

    @Test
    void aBindingKeepsEveryArgument() {
        assertEquals(Arrays.asList("C:\\new\\repo", "a\nb\rc", ""),
                AdvisorCLI.arguments(Arrays.asList("# binding", "arg=C:\\\\new\\\\repo", "arg=a\\nb\\rc", "arg=")));
    }

    @Test
    void aFileOfAcceptedFindingsCanBeShown() throws IOException {
        String[] args = new Fixture(dir).file("store-audit-accepted.txt", "NOTHING-LIKE-IT -- why\n").write();
        assertTrue(AdvisorSession.open(args).edit("store-audit-accepted.txt", 1, -1).contains("NOTHING-LIKE-IT"));
    }

    @Test
    void theTextNamesWhatAPrivacyPolicyHasTo() throws IOException {
        Report r = new Fixture(dir).call("com/codename1/capture/Capture#capturePhoto").review();
        assertTrue(r.toText().contains("\nUses: camera"), r.toText());
        assertTrue(r.toMarkdown().contains("Uses: camera"));
        assertTrue(r.toMarkdown().contains("## Passed"));
    }

    @Test
    void aWatchApplicationIsReviewedAsTheBuildMakesIt() throws IOException {
        Fixture f = new Fixture(dir).call("com/codename1/health/HealthStore#readSamples")
                .hint("android.health.read", "heart_rate")
                .hint("android.health.privacyPolicyUrl", "https://acme.com/privacy");
        assertFalse(f.review().targets().contains(Target.WATCH));
        f.setting("codename1.watchMain=com.acme.fixture.Main").setting("codename1.tvMain=com.acme.fixture.Main");
        Report r = f.review();
        assertTrue(r.targets().contains(Target.WATCH) && r.targets().contains(Target.TV), r.targets().toString());
        // The phone's build stops for the same text, and one hint settles both.
        assertTrue(first(r, "BUILD-REFUSES").message().contains("NSHealth"), first(r, "BUILD-REFUSES").message());
        assertFalse(r.toText().contains("The watch application uses health data"), r.toText());
        r = new Fixture(dir).setting("codename1.watchMain=com.acme.fixture.Main").hint("watchNative.health", "true").review();
        Check c = first(r, "PURPOSE-MISSING");
        assertTrue(c.message().startsWith("The watch application"), c.message());
        assertEquals("common/codenameone_settings.properties:5", c.where());
    }

    @Test
    void theGroupOfTheWidgetsIsRead() throws IOException {
        Fixture f = new Fixture(dir).call("com/codename1/surfaces/Surfaces#publish")
                .setting("codename1.watchMain=com.acme.fixture.Main");
        assertTrue(f.review().toText().contains("has no surfaces.json"), f.review().toText());
        f.file("common/target/classes/surfaces.json",
                "{\"appGroup\":\"group.com.acme.shared\",\"kinds\":[{\"id\":\"now\",\"iosFamilies\":[\"small\",\"watchCircular\"]}]}");
        String json = f.review().toJson();
        int phone = json.indexOf("group.com.acme.shared");
        assertTrue(phone > 0 && json.indexOf("group.com.acme.shared", phone + 1) > 0, "the phone and the watch have it");
    }

    @Test
    void anEntryPointIsChangedWhereItIsDeclared() throws IOException {
        AdvisorSession s = AdvisorSession.open(new Fixture(dir).setting("codename1.watchMain=com.acme.A").write());
        String changed = s.preview("watchMain", "com.acme.B");
        assertTrue(changed.contains("codename1.watchMain=com.acme.B") && changed.contains("codename1.watchMain=com.acme.A"),
                changed);
        assertTrue(s.preview("watchMain", null).contains("codename1.watchMain=com.acme.A"));
        assertTrue(s.preview("tvMain", null).contains("not set"), s.preview("tvMain", null));
    }

    @Test
    void anEntryPointOfALibraryNamesTheLibrary() throws IOException {
        Fixture f = new Fixture(dir).file("lib/META-INF/codenameone/a/codenameone_library_required.properties",
                "codename1.watchMain=com.lib.Watch\n");
        f.argument("--libraries", new File(dir, "lib").getPath());
        String json = f.review().toJson();
        assertTrue(json.contains("com.lib.Watch"), json);
        assertFalse(json.contains("codenameone_settings.properties:0"), json);
    }

    @Test
    void aTextWithoutAnExampleIsNotARemoval() throws IOException {
        String json = new Fixture(dir).hint("ios.NSGKFriendListUsageDescription", "This app needs access").review().toJson();
        assertTrue(json.contains("\"needsText\":true"), json);
        assertFalse(json.contains("\"value\":null,\"needsText\":true"), json);
    }

    @Test
    void everyPromptHasAnExampleOfItsOwn() {
        for (String key : new String[] {"NSCameraUsageDescription", "NFCReaderUsageDescription",
            "NSHealthShareUsageDescription", "NSHealthUpdateUsageDescription", "NSHomeKitUsageDescription",
            "NSRemindersFullAccessUsageDescription", "NSSpeechRecognitionUsageDescription", "NSSiriUsageDescription"}) {
            assertTrue(PermissionRules.example(key) != null, key);
        }
        assertTrue(PermissionRules.example("NFCReaderUsageDescription").contains("card"));
        assertEquals(null, PermissionRules.example("NSSomethingNewUsageDescription"));
    }

    private static String[] with(String[] args, String... more) {
        String[] all = java.util.Arrays.copyOf(args, args.length + more.length);
        System.arraycopy(more, 0, all, args.length, more.length);
        return all;
    }

    private static int run(String... args) {
        PrintStream nowhere = new PrintStream(new ByteArrayOutputStream());
        return AdvisorCLI.run(nowhere, nowhere, args);
    }

    @Test
    void applyDoesWhatPreviewShowedAndNothingElse() throws IOException {
        AdvisorSession s = AdvisorSession.open(new Fixture(dir).hint(R8, "true").setting("# a comment").write());
        assertTrue(s.report().contains("HINT-RISK"));
        String before = read(settings());
        String preview = s.preview(R8, null);
        assertTrue(preview.contains("codename1.arg.android.disableR8=true"), preview);
        assertEquals(before, read(settings()));
        assertEquals(preview, s.apply(R8, null));
        assertEquals(before.replace("codename1.arg.android.disableR8=true\n", ""), read(settings()));
        assertTrue(s.preview(R8, null).contains("error"));
        s.apply("ios.NSCameraUsageDescription", "Scan a receipt: caf\u00e9 = 1");
        assertEquals("Scan a receipt: caf\u00e9 = 1",
                Hints.load(settings()).getProperty("codename1.arg.ios.NSCameraUsageDescription"));
        assertTrue(s.apply("x=1\ny", "2").contains("error"));
    }

    @Test
    void acceptingNeedsAReasonAndIsReadBack() throws IOException {
        AdvisorSession s = AdvisorSession.open(new Fixture(dir).source("String s = \"Lorem ipsum\";").write());
        Report r = new Fixture(dir).source("String s = \"Lorem ipsum\";").review();
        String where = first(r, "PLACEHOLDER").where();
        assertTrue(where.startsWith("common/src/main/java/com/acme/fixture/Main.java:"), where);
        assertTrue(s.accept("PLACEHOLDER", where, "  ").contains("error"));
        assertFalse(new File(dir, "store-audit-accepted.txt").exists());
        assertFalse(s.accept("PLACEHOLDER", where, "Sample\ntext").contains("error"));
        assertTrue(s.report().contains("\"accepted\":\"Sample text\""), s.report());
        assertTrue(s.edit(where.substring(0, where.lastIndexOf(':')), 1, -1).contains("Lorem ipsum"));
        assertTrue(s.edit("../../etc/passwd.txt", 1, -1).contains("not a file of this project"));
    }

    @Test
    void acceptingOneHintAcceptsNoOther() throws IOException {
        Fixture f = new Fixture(dir).hint(R8, "true").hint("windows.debug", "true");
        AdvisorSession s = AdvisorSession.open(f.write());
        assertFalse(s.accept("HINT-RISK", first(f.review(), "HINT-RISK").subject(), "Needed").contains("error"));
        assertTrue(read(new File(dir, "store-audit-accepted.txt")).contains("HINT-RISK " + R8 + " -- Needed"));
        Report r = f.review();
        assertEquals(1, r.accepted(), r.toText());
        assertEquals(Outcome.PASS, first(r, "STALE-ACCEPT").outcome());
    }

    @Test
    void aLineOfAnOlderFileStillMatches() throws IOException {
        Fixture f = new Fixture(dir).hint(R8, "true").source("String s = \"Lorem ipsum\";");
        f.file("store-audit-accepted.txt", "HINT-RISK codenameone_settings.properties -- Known\n"
                + "PLACEHOLDER common\\src\\main -- Sample\nPLACEHOLDER common/src/main/java -- The same again\n");
        Report r = f.review();
        assertEquals(2, r.accepted(), r.toText());
        assertEquals("Sample", first(r, "PLACEHOLDER").accepted());
        assertEquals(Outcome.PASS, first(r, "STALE-ACCEPT").outcome());
    }

    @Test
    void anOldNameIsRemovedOnlyWhereTheNewOneSaysTheSame() throws IOException {
        Fixture f = new Fixture(dir).hint("and.captureRecord", "enabled");
        assertNull(first(f.review(), "HINT-DEPRECATED").fix());
        assertEquals("and.captureRecord", first(f.hint("android.captureRecord", "enabled").review(), "HINT-DEPRECATED")
                .fix().hint());
        Report differ = f.hint("android.captureRecord", "disabled").review();
        assertNull(first(differ, "HINT-DEPRECATED").fix());
        assertNull(first(differ, "HINT-CONFLICT").fix());
    }

    @Test
    void settingsAreReadAndWrittenAsABuildReadsThem() throws IOException {
        AdvisorSession s = AdvisorSession.open(new Fixture(dir).write());
        byte[] before = ("codename1.displayName=Caf\u00e9\rcodename1.packageName=com.acme\r"
                + "codename1.arg.x=1\\\r  2\rcodename1.arg." + R8 + "=true\r").getBytes(StandardCharsets.ISO_8859_1);
        Files.write(settings().toPath(), before);
        assertTrue(s.report().contains("Caf\u00e9") || s.report().contains("Caf\\u00e9"), s.report());
        assertFalse(s.apply(R8, "false").contains("error"));
        String after = new String(Files.readAllBytes(settings().toPath()), StandardCharsets.ISO_8859_1);
        assertEquals(new String(before, StandardCharsets.ISO_8859_1).replace("=true", "=false"), after);
        assertEquals(2, SettingsFile.parse("a=1\r\na=2\r\n").lineOf("a"));
        assertFalse(s.edit("common/codenameone_settings.properties", 1, -1).contains("error"));
    }

    @Test
    void codeThatEncryptsGetsNoAnswerSuggested() throws IOException {
        Fixture f = new Fixture(dir).call("com/codename1/security/Cipher#encrypt");
        f.write();
        Files.write(settings().toPath(), read(settings()).replaceAll("codename1.arg.ios.appUses.*\n", "")
                .getBytes(StandardCharsets.UTF_8));
        Options o = Options.parse("--project", dir.getPath());
        Check c = first(Advisor.review(o.project(), false, o.urls(), Options.quiet()), "EXPORT-COMPLIANCE");
        assertEquals(Outcome.NOTE, c.outcome());
        assertNull(c.fix());
    }

    @Test
    void aProjectWithoutSourcesIsNotPassed() throws IOException {
        String[] args = new Fixture(dir).write();
        Files.delete(new File(dir, "common/src/main/java/com/acme/fixture/Main.java").toPath());
        Options o = Options.parse(args);
        Report r = Advisor.review(o.project(), false, o.urls(), Options.quiet());
        for (String id : StoreRules.TEXT_RULES) {
            assertEquals(Collections.singletonList(Outcome.NOT_CHECKED), Fixture.outcomes(r, id), id);
        }
    }

    @Test
    void aBranchOfTheApplicationsOwnIsNoTracker() throws IOException {
        Fixture f = new Fixture(dir).call("com/acme/bank/Branch#getName");
        assertEquals(Outcome.BLOCKER, first(f.review(), "ATT-MISSING").outcome());
        org.objectweb.asm.ClassWriter w = new org.objectweb.asm.ClassWriter(0);
        w.visit(org.objectweb.asm.Opcodes.V1_8, 0, "com/acme/bank/Branch", null, "java/lang/Object", null);
        w.visitEnd();
        File cls = new File(dir, "common/target/classes/com/acme/bank/Branch.class");
        Files.createDirectories(cls.getParentFile().toPath());
        Files.write(cls.toPath(), w.toByteArray());
        assertEquals(Outcome.NOT_APPLICABLE, first(f.review(), "ATT-MISSING").outcome());
    }

    @Test
    void whatIsAppendedComesBeforeWhatIsRequired() throws IOException {
        Fixture f = new Fixture(dir);
        String meta = "/META-INF/codenameone/com.acme/";
        f.file("a" + meta + "a/codenameone_library_required.properties", "codename1.arg.ios.add_libs=X\n");
        f.file("b" + meta + "b/codenameone_library_appended.properties", "codename1.arg.ios.add_libs=Y\n");
        f.argument("--libraries", new File(dir, "a") + File.pathSeparator + new File(dir, "b"));
        Report r = f.review();
        assertEquals(Outcome.BLOCKER, first(r, "BUILD-REFUSES").outcome(), r.toText());
    }

    @Test
    void whatIsNotAnArchiveIsNoLibrary() throws IOException {
        Fixture f = new Fixture(dir).file("libx.so", "ELF").file("x.properties", "a=b");
        f.argument("--libraries", new File(dir, "libx.so") + File.pathSeparator + new File(dir, "x.properties"));
        assertTrue(Options.parse(f.write()).project().libraries().isEmpty());
    }

    @Test
    void aReleaseIsToldByItsVariantAndNotByTheProjectsPath() throws IOException {
        File root = new File(dir, "release-1");
        Fixture f = new Fixture(root);
        String path = "android/target/merged_manifests/";
        f.file(path + "release/AndroidManifest.xml", "<manifest/>").file(path + "debug/AndroidManifest.xml", "<manifest/>");
        assertTrue(new File(root, path + "release/AndroidManifest.xml").setLastModified(1000000L));
        assertTrue(Options.parse(f.write()).project().mergedManifest().getPath().contains("release" + File.separator + "And"));
    }

    @Test
    void anAddressThatCannotBeFetchedIsAFindingAndNoFailure() {
        for (String url : new String[] {"https:///privacy", "file:/etc/hosts", "nonsense"}) {
            assertEquals(Outcome.BLOCKER, network("URL-UNREACHABLE", url, "example.com"), url);
        }
    }

    @Test
    void aTextOfAndroidIsReadWhole() {
        assertEquals("<t>\"Tap Allow when\"\n\n</t>", SourceText.readable("xml", "<t>Tap <b>\nAllow</b>\n when</t>"));
        assertEquals("<t>\"Allow\" \"http://a\"</t>", SourceText.readable("xml", "<t><a href='http://a'>Allow</a></t>"));
        assertEquals("<i18n url=\"http://a\"/>", SourceText.readable("xml", "<i18n url='http://a'/>"));
        assertEquals("<t>\"x\"</t>", SourceText.readable("xml", "<t><a xmlns='https://my.ns/x'>x</a></t>"));
        assertTrue(SourceText.readable("xml", "<font url='http://a'/>").contains("\"http://a\""));
    }

    @Test
    void aLongLineIsReadInTime() throws IOException {
        StringBuilder sb = new StringBuilder("String redirect");
        for (int i = 0; i < 20000; i++) {
            sb.append(i % 2 == 0 ? " " : "redirect");
        }
        Fixture f = new Fixture(dir).source(sb.append("; x = \"http://localhost:8080/api\";").toString());
        assertEquals(Outcome.BLOCKER,
                assertTimeoutPreemptively(Duration.ofSeconds(20), () -> first(f.review(), "LOCAL-BACKEND").outcome()));
    }

    @Test
    void aRedirectIsFollowedAndABadPortIsAFinding() throws IOException {
        assertEquals(Outcome.BLOCKER, network("URL-UNREACHABLE", "http://localhost:99999/p", "::1"));
        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", e -> {
            String path = e.getRequestURI().getPath();
            if (path.startsWith("/to")) {
                e.getResponseHeaders().add("Location", path.substring(3));
            }
            e.sendResponseHeaders(path.startsWith("/to") ? 301 : "/privacy".equals(path) ? 200 : 404, -1);
            e.close();
        });
        server.start();
        try {
            String base = "http://127.0.0.1:" + server.getAddress().getPort();
            assertEquals(Outcome.PASS, network("URL-UNREACHABLE", base + "/to/to/privacy", "::1"));
            assertEquals(Outcome.BLOCKER, network("URL-UNREACHABLE", base + "/to/gone", "::1"));
            assertEquals(Outcome.BLOCKER, network("URL-UNREACHABLE", base + "/to", "::1"));
        } finally {
            server.stop(0);
        }
        assertEquals(Outcome.WARNING, network("HOST-UNRESOLVED", "nonsense", "myexample.com.invalid"));
    }

    @Test
    void itNamesItsOptions() {
        assertEquals(0, run("--help"));
        assertEquals(0, run("--network", "--help"));
    }

    @Test
    void anEntryPointInTwoPlacesIsChangedInBoth() throws IOException {
        AdvisorSession s = AdvisorSession.open(new Fixture(dir).setting("codename1.watchMain=com.acme.A")
                .hint("watchMain", "com.acme.B").write());
        String removed = s.preview("watchMain", null);
        assertTrue(removed.contains("=com.acme.A") && removed.contains("=com.acme.B"), removed);
        Fixture f = new Fixture(new File(dir, "two")).file("lib/META-INF/codenameone/a/codenameone_library_required.properties",
                "codename1.arg.watchMain=com.lib.Watch\n");
        f.argument("--libraries", new File(dir, "two/lib").getPath());
        AdvisorSession library = AdvisorSession.open(f.write());
        assertTrue(library.preview("watchMain", "com.acme.Mine").contains("requires it"));
    }

    @Test
    void aFileOfWidgetsTheBuildRefusesIsAFinding() throws IOException {
        for (String json : new String[] {"{}", "{\"kinds\":[{\"id\":\"Bad-Id\"}]}",
            "{\"kinds\":[{\"id\":\"a\",\"families\":[\"smal\"]}]}", "{\"liveActivities\":true,\"appGroup\":\"acme\"}"}) {
            Fixture f = new Fixture(dir).call("com/codename1/surfaces/Surfaces#publish")
                    .file("common/target/classes/surfaces.json", json);
            assertEquals(Outcome.BLOCKER, first(f.review(), "BUILD-REFUSES").outcome(), json);
        }
    }

    @Test
    void theNetworkRulesAnswerWhenAsked() throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", e -> {
            e.sendResponseHeaders("/privacy".equals(e.getRequestURI().getPath()) ? 200 : 404, -1);
            e.close();
        });
        server.start();
        try {
            String base = "http://127.0.0.1:" + server.getAddress().getPort();
            assertEquals(Outcome.PASS, network("URL-UNREACHABLE", base + "/privacy", "::1"));
            assertEquals(Outcome.BLOCKER, network("URL-UNREACHABLE", base + "/gone", "::1"));
            assertEquals(Outcome.PASS, network("HOST-UNRESOLVED", base + "/privacy", "::1"));
            assertEquals(Outcome.WARNING, network("HOST-UNRESOLVED", base + "/privacy", "nowhere.invalid"));
            assertEquals(Outcome.NOT_CHECKED, network("NO-IPV6", base + "/privacy", "nowhere.invalid"));
            assertEquals(Outcome.NOT_APPLICABLE, network("NO-IPV6", base + "/privacy", "www.example.com"));
            assertEquals(Outcome.PASS, network("NO-IPV6", base + "/privacy", "::1"));
            assertEquals(Outcome.NOTE, network("NO-IPV6", base + "/privacy", "127.0.0.1"));
        } finally {
            server.stop(0);
        }
    }

    private static Outcome network(String rule, String url, String host) {
        Findings out = new Findings();
        NetworkRules.run(out, Collections.singletonList(url), Collections.singletonList(host));
        for (Check c : out.sorted()) {
            if (c.rule().id().equals(rule)) {
                return c.outcome();
            }
        }
        throw new AssertionError(rule + " gave no answer");
    }

    @Test
    void theIconOfTheArchetypeIsRecognized() throws IOException {
        Fixture f = new Fixture(dir);
        File stock = new File("../cn1app-archetype/src/main/resources/archetype-resources/common/icon.png");
        Files.copy(stock.toPath(), new File(dir, "common/icon.png").toPath(), StandardCopyOption.REPLACE_EXISTING);
        assertEquals(Outcome.BLOCKER, first(f.review(), "DEFAULT-ICON").outcome());
    }

    @Test
    void aHintShowsWhatAnyRuleFoundAboutIt() throws IOException {
        Fixture f = new Fixture(dir).hint("android.targetSDKVersion", "34");
        assertEquals(Outcome.WARNING, target(f.review()).outcome());
        f.file("store-audit-accepted.txt", "PLAY-TARGET-PINNED -- Another store takes it\n");
        assertEquals(Outcome.PASS, target(f.review()).outcome());
        assertEquals("Dismissed: Another store takes it", target(f.review()).message());
    }

    private static HintRow target(Report r) {
        for (HintRow h : r.hints()) {
            if ("android.targetSDKVersion".equals(h.name())) {
                return h;
            }
        }
        throw new AssertionError("no row");
    }

    @Test
    void anEmptyAddressOfAVideoIsNoVideo(@TempDir File dir) throws IOException {
        Fixture f = new Fixture(dir).call("com/codename1/nfc/Nfc#getInstance").file("store/review-video-url.txt", "");
        assertEquals(Outcome.WARNING, first(f.review(), "REVIEW-VIDEO").outcome());
    }
}
