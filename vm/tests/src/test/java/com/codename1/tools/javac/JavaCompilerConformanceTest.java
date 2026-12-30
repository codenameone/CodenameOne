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
package com.codename1.tools.javac;

import com.codename1.tools.translator.CompilerHelper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * The in-tree Java compiler (vm/JavaCompiler) held to javac:
 * <ul>
 * <li>every corpus program, compiled by javac and by the compiler, prints the same
 * output and exits the same way under {@code -Xverify:all} -- so the class files,
 * StackMapTable included, pass the HotSpot verifier;</li>
 * <li>every negative case reports javac's diagnostic on javac's line;</li>
 * <li>no prefix of a real program makes the compiler throw or hang -- the Playground
 * compiles what is in the editor while it is being typed.</li>
 * </ul>
 */
class JavaCompilerConformanceTest {
    private static final Path TESTS = Paths.get("..", "JavaCompiler", "tests");

    @Test
    void corpusBehavesLikeJavac() throws Exception {
        // Pattern switch and record patterns need javac 21; the class files are
        // version 61, so they also run on 21 or later.
        Path jdk = jdkAtLeast(21);
        List<Path> corpus = javaFiles(TESTS.resolve("corpus"));
        assertTrue(corpus.size() >= 10, "corpus not found under " + TESTS.toAbsolutePath());
        String javac = jdk.resolve("bin").resolve(CompilerHelper.executableName("javac")).toString();
        String java = jdk.resolve("bin").resolve(CompilerHelper.executableName("java")).toString();
        List<String> failures = new ArrayList<String>();
        for (Path src : corpus) {
            String name = src.getFileName().toString().replace(".java", "");
            Path ref = Files.createTempDirectory("javac-ref-" + name);
            Path ours = Files.createTempDirectory("javac-ours-" + name);
            Result rc = run(Arrays.asList(javac, "-nowarn", "-d", ref.toString(), src.toString()), null);
            assertEquals(0, rc.exit, "javac rejected corpus program " + name + ": " + rc.out);
            Result oc = run(Arrays.asList(java, "-cp", System.getProperty("java.class.path"),
                    RuntimeLibraryCompile.class.getName(), ours.toString(), src.toString()), null);
            if (oc.exit != 0) {
                failures.add(name + ": the compiler rejected it:\n" + oc.out);
                continue;
            }
            Result refRun = run(Arrays.asList(java, "-Xverify:all", "-Xss512k", "-cp", ref.toString(), name), ref);
            // Two programs that crash alike say nothing about what follows the crash.
            assertEquals(0, refRun.exit, "corpus program " + name + " fails when javac compiles it: " + refRun.out);
            Result ourRun = run(Arrays.asList(java, "-Xverify:all", "-Xss512k", "-cp", ours.toString(), name), ours);
            if (refRun.exit != ourRun.exit || !refRun.out.equals(ourRun.out)) {
                failures.add(name + ": javac's program printed\n" + refRun.out + "(exit " + refRun.exit
                        + ")\nours printed\n" + ourRun.out + "(exit " + ourRun.exit + ")");
            }
        }
        if (!failures.isEmpty()) {
            fail(failures.size() + " of " + corpus.size() + " corpus programs differ from javac:\n"
                    + String.join("\n\n", failures));
        }
    }

    @Test
    void negativeCasesReportJavacsDiagnostics() throws Exception {
        List<Path> cases = javaFiles(TESTS.resolve("negative"));
        assertTrue(cases.size() >= 20, "negative cases not found under " + TESTS.toAbsolutePath());
        List<String> failures = new ArrayList<String>();
        for (Path src : cases) {
            String text = new String(Files.readAllBytes(src), StandardCharsets.UTF_8);
            // A line "// expect: LINE: message" (after the license header): javac's line
            // and (part of) its wording.
            int at = text.indexOf("\n// expect: ");
            assertTrue(at >= 0, src + " has no expectation line");
            String expect = text.substring(at + "\n// expect: ".length(), text.indexOf('\n', at + 1));
            int line = Integer.parseInt(expect.substring(0, expect.indexOf(':')).trim());
            String message = expect.substring(expect.indexOf(':') + 1).trim();
            JavaCompiler.Result r = new JavaCompiler(RuntimeLibraryCompile.RUNTIME)
                    .addSource(src.getFileName().toString(), text).compile();
            boolean found = false;
            for (Diagnostic d : r.getDiagnostics()) {
                if (d.error && d.line == line && d.message.contains(message)) {
                    found = true;
                }
            }
            if (!found || r.isSuccess() || !r.getClasses().isEmpty()) {
                failures.add(src.getFileName() + ": expected line " + line + ": " + message + ", got "
                        + r.getDiagnostics() + (r.getClasses().isEmpty() ? "" : " and class files"));
            }
        }
        if (!failures.isEmpty()) {
            fail(String.join("\n", failures));
        }
    }

    @Test
    void noPrefixOfAProgramMakesTheCompilerThrowOrHang() throws Exception {
        final List<Path> corpus = javaFiles(TESTS.resolve("corpus"));
        assertFalse(corpus.isEmpty());
        // A hang never ends, so the limit only has to clear the slowest runner with
        // room to spare. On CI runners this class took 328s to 701s for the same
        // code, master and branch alike, and this test is most of it: 10 minutes
        // failed a healthy run.
        assertTimeoutPreemptively(Duration.ofMinutes(20), () -> {
            for (Path src : corpus) {
                String text = new String(Files.readAllBytes(src), StandardCharsets.UTF_8);
                // Every 7th prefix: each one cuts a token, a string or a block in a
                // different place, and all of them would take minutes.
                for (int i = 0; i <= text.length(); i += 7) {
                    String prefix = text.substring(0, i);
                    try {
                        new JavaCompiler(RuntimeLibraryCompile.RUNTIME).addSource("P.java", prefix).compile();
                    } catch (Throwable t) {
                        throw new AssertionError(src.getFileName() + ", the first " + i + " characters: the compiler threw "
                                + t + " instead of reporting a diagnostic; text ends ..."
                                + prefix.substring(Math.max(0, i - 60)), t);
                    }
                }
            }
        });
    }

    /// A local is listed from its first store to the end of its block, a parameter always, and
    /// a name that starts with a dollar sign like any other.
    @Test
    void aLocalIsListedOnlyWhileItHasAValue() throws Exception {
        String src = "class A { static int f(int p) {\n"
                + "int late; int never; int $cash = 1;\n"
                + "{ int inner = 2; $cash += inner; }\n"
                + "for (int i = 0; i < p; i++) { $cash += i; }\n"
                + "late = $cash;\n"
                + "return late; } }";
        JavaCompiler.Result r = new JavaCompiler(RuntimeLibraryCompile.RUNTIME).setLocalVariableTable(true)
                .addSource("A.java", src).compile();
        assertTrue(r.isSuccess(), String.valueOf(r.getDiagnostics()));
        org.objectweb.asm.tree.ClassNode c = new org.objectweb.asm.tree.ClassNode();
        new org.objectweb.asm.ClassReader(r.getClasses().get("A")).accept(c, 0);
        StringBuilder lines = new StringBuilder();
        for (Object o : c.methods) {
            org.objectweb.asm.tree.MethodNode m = (org.objectweb.asm.tree.MethodNode) o;
            if (!"f".equals(m.name)) {
                continue;
            }
            for (Object v : m.localVariables) {
                org.objectweb.asm.tree.LocalVariableNode lv = (org.objectweb.asm.tree.LocalVariableNode) v;
                lines.append(lv.name).append(' ').append(lineAt(m, m.instructions.indexOf(lv.start))).append('-')
                        .append(lineAt(m, m.instructions.indexOf(lv.end))).append('\n');
            }
        }
        assertTrue("p 0-6\nlate 5-6\n$cash 2-6\ninner 3-3\ni 4-4\n".equals(lines.toString()), lines.toString());
    }

    /** The source line of the code before an instruction, 0 before the first. */
    private static int lineAt(org.objectweb.asm.tree.MethodNode m, int index) {
        int line = 0;
        for (int i = 0; i < index; i++) {
            org.objectweb.asm.tree.AbstractInsnNode n = m.instructions.get(i);
            if (n instanceof org.objectweb.asm.tree.LineNumberNode) {
                line = ((org.objectweb.asm.tree.LineNumberNode) n).line;
            }
        }
        return line;
    }

    /// The debugger shows a local under its name only when the class file has it; without
    /// the option the output is what it always was.
    @Test
    void localsAreNamedOnlyWhenAsked() throws Exception {
        String src = "class A { static int f(int first, long wide) { String text = \"x\"; return first + text.length(); } }";
        for (final boolean on : new boolean[] {false, true}) {
            JavaCompiler.Result r = new JavaCompiler(RuntimeLibraryCompile.RUNTIME).setLocalVariableTable(on)
                    .addSource("A.java", src).compile();
            assertTrue(r.isSuccess(), String.valueOf(r.getDiagnostics()));
            final List<String> named = new ArrayList<String>();
            new org.objectweb.asm.ClassReader(r.getClasses().get("A")).accept(
                    new org.objectweb.asm.ClassVisitor(org.objectweb.asm.Opcodes.ASM9) {
                        @Override
                        public org.objectweb.asm.MethodVisitor visitMethod(int access, String name, String desc,
                                String signature, String[] exceptions) {
                            if (!"f".equals(name)) {
                                return null;
                            }
                            return new org.objectweb.asm.MethodVisitor(org.objectweb.asm.Opcodes.ASM9) {
                                @Override
                                public void visitLocalVariable(String local, String type, String sig,
                                        org.objectweb.asm.Label start, org.objectweb.asm.Label end, int index) {
                                    named.add(index + " " + local + " " + type);
                                }
                            };
                        }
                    }, 0);
            assertTrue(named.equals(on ? java.util.Arrays.asList("0 first I", "1 wide J",
                    "3 text Ljava/lang/String;") : new ArrayList<String>()), on + ": " + named);
        }
    }

    @Test
    void stubLibraryKeepsNonAsciiClassNames() {
        // The JavaSE Playground packs every run's classes through StubLibrary; a name
        // above U+00FF used to be stored one byte a character and could not be found.
        // Written as escapes: Java sources here are ASCII.
        String[] names = {"p/\u7ec4\u4ef6", "p/Caf\u00e9", "p/Plain", "p/\ud83d\ude00Emoji"};
        java.util.Map<String, byte[]> in = new java.util.LinkedHashMap<String, byte[]>();
        for (int i = 0; i < names.length; i++) {
            in.put(names[i], new byte[]{(byte) i, 42});
        }
        StubLibrary lib = new StubLibrary(StubLibrary.pack(in));
        for (int i = 0; i < names.length; i++) {
            byte[] got = lib.classBytes(names[i]);
            assertTrue(got != null && got[0] == i && got[1] == 42, "lost class " + names[i]);
        }
    }

    @Test
    void aClassNamedInAnyScriptCompilesAndRuns() throws Exception {
        String src = "public class Main {\n"
                + "    static class \u7ec4\u4ef6 { String hi() { return \"ok\"; } }\n"
                + "    public static void main(String[] a) { System.out.println(new \u7ec4\u4ef6().hi()); }\n"
                + "}\n";
        JavaCompiler.Result r = new JavaCompiler(RuntimeLibraryCompile.RUNTIME).addSource("Main.java", src).compile();
        assertTrue(r.isSuccess(), String.valueOf(r.getDiagnostics()));
        assertTrue(r.getClasses().containsKey("Main$\u7ec4\u4ef6"), String.valueOf(r.getClasses().keySet()));
        StubLibrary packed = new StubLibrary(StubLibrary.pack(r.getClasses()));
        assertTrue(packed.classBytes("Main$\u7ec4\u4ef6") != null, "the packed classes lost the nested class");
    }

    @Test
    void aHostReplacesMethodsAndASuperclass(@TempDir Path dir) throws Exception {
        String src = "class B { String who() { return \"B\"; } }\n"
                + "class M extends B { String who() { return \"M\" + super.who(); } }\n"
                + "class R extends M { R() { super(); } String who() { return \"R\" + super.who(); } }\n"
                + "class U extends B { U() { super(); } U(int i) { this(); } String who() { return \"U\" + super.who(); } }\n"
                + "class Hook {\n"
                + "    static void removeRange(java.util.ArrayList<?> l, int a, int b) { System.out.println(\"hook \" + a + b); }\n"
                + "    static int parse(String s) { return 42; }\n}\n"
                + "public class Main extends java.util.ArrayList<String> {\n"
                + "    static M choose(boolean r) { return r ? new R() : new M(); }\n"
                + "    void cut() { new Runnable() { public void run() {\n"
                + "        removeRange(0, 1);\n        Main.super.removeRange(0, 2);\n    } }.run(); removeRange(0, 3); }\n"
                + "    public static void main(String[] a) {\n"
                + "        System.out.println(new U(1).who() + \" \" + new B() { }.who() + \" \" + new B().who());\n"
                + "        System.out.println(choose(true).who() + \" \" + choose(false).who() + \" \" + Integer.parseInt(\"1\"));\n"
                + "        new Main().cut();\n    }\n}\n";
        JavaCompiler.Result r = new JavaCompiler(RuntimeLibraryCompile.RUNTIME).addSource("Main.java", src)
                .replaceSuperclass("B", "R")
                .redirectCall("java/util/ArrayList", "removeRange", "(II)V", "Hook", "removeRange")
                .redirectCall("java/lang/Integer", "parseInt", "(Ljava/lang/String;)I", "Hook", "parse").compile();
        assertTrue(r.isSuccess(), String.valueOf(r.getDiagnostics()));
        for (Map.Entry<String, byte[]> c : r.getClasses().entrySet()) {
            Files.write(dir.resolve(c.getKey() + ".class"), c.getValue());
        }
        Result ran = run(Arrays.asList(jdkAtLeast(17).resolve("bin/java").toString(), "-Xverify:all", "-cp",
                dir.toString(), "Main"), dir);
        assertEquals("URMB RMB RMB\nRMB MB 42\nhook 01\nhook 02\nhook 03\n", ran.out.replace("\r\n", "\n"));
    }

    @Test
    void diagnosticsPointAtTheSourceTheUserWroteAfterUnicodeEscapes() {
        // The escape is written as backslash + "u0078" so this file's own javac does not translate it.
        String line = "    void f() { int " + "\\" + "u0078 = missing; }";
        String src = "public class E {\n" + line + "\n}\n";
        JavaCompiler.Result r = new JavaCompiler(RuntimeLibraryCompile.RUNTIME).addSource("E.java", src).compile();
        assertFalse(r.isSuccess());
        Diagnostic d = r.getDiagnostics().get(0);
        assertEquals(2, d.line, String.valueOf(r.getDiagnostics()));
        assertEquals(line.indexOf("missing") + 1, d.column, "the column must count the escape as written: " + d);
    }

    @Test
    void textBlocksNormalizeEveryLineTerminator() throws Exception {
        // CR, LF and CRLF all end a line (JLS 3.4); a text block turns each into \n.
        String q = "\"\"\"";
        String src = "public class T {\n    public static String s() {\n        return " + q + "\r"
                + "            a\r            b\r\n            c\n            " + q + ";\n    }\n}\n";
        JavaCompiler.Result r = new JavaCompiler(RuntimeLibraryCompile.RUNTIME).addSource("T.java", src).compile();
        assertTrue(r.isSuccess(), String.valueOf(r.getDiagnostics()));
        // The string constant, as its CONSTANT_Utf8 entry (tag 1, length 6): read from the class
        // file rather than by loading it, since this test may run on a JVM older than the output.
        byte[] bytes = r.getClasses().get("T");
        byte[] entry = {1, 0, 6, 'a', '\n', 'b', '\n', 'c', '\n'};
        assertTrue(indexOf(bytes, entry) >= 0, "T has no constant \"a\\nb\\nc\\n\"");
        assertTrue(indexOf(bytes, new byte[] {'a', '\r'}) < 0 && indexOf(bytes, new byte[] {'b', '\r'}) < 0,
                "a carriage return survived into the text block");
    }

    private static int indexOf(byte[] hay, byte[] needle) {
        outer:
        for (int i = 0; i + needle.length <= hay.length; i++) {
            for (int j = 0; j < needle.length; j++) {
                if (hay[i + j] != needle[j]) {
                    continue outer;
                }
            }
            return i;
        }
        return -1;
    }

    private static Path jdkAtLeast(int major) {
        for (CompilerHelper.CompilerConfig c : CompilerHelper.getAvailableCompilers(String.valueOf(major))) {
            if (CompilerHelper.parseJavaMajor(c.jdkVersion) >= major) {
                return c.jdkHome;
            }
        }
        fail("This test needs a JDK " + major + " or later (JDK_21_HOME or JDK_25_HOME); none was found.");
        return null;
    }

    private static List<Path> javaFiles(Path dir) throws IOException {
        List<Path> out = new ArrayList<Path>();
        if (Files.isDirectory(dir)) {
            try (DirectoryStream<Path> ds = Files.newDirectoryStream(dir, "*.java")) {
                for (Path p : ds) {
                    out.add(p);
                }
            }
        }
        Collections.sort(out);
        return out;
    }

    private static final class Result {
        int exit;
        String out;
    }

    private static Result run(List<String> cmd, Path dir) throws Exception {
        ProcessBuilder pb = new ProcessBuilder(cmd).redirectErrorStream(true);
        if (dir != null) {
            pb.directory(dir.toFile());
        }
        Process p = pb.start();
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        InputStream in = p.getInputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) {
            bytes.write(buf, 0, n);
        }
        if (!p.waitFor(5, TimeUnit.MINUTES)) {
            p.destroyForcibly();
            fail("timed out: " + String.join(" ", cmd));
        }
        Result r = new Result();
        r.exit = p.exitValue();
        r.out = new String(bytes.toByteArray(), StandardCharsets.UTF_8);
        return r;
    }
}
