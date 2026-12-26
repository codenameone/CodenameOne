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

import com.codename1.python.transpiler.codegen.ClassPathReader;
import com.codename1.tools.javac.StubLibrary;
import com.codename1.tools.translator.JavascriptIncremental;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Stream;
import java.util.zip.GZIPOutputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * Builds what the Playground loads the first time a Python program runs. None of it
 * is part of the application's own bundle, so a visitor who writes Java never
 * downloads it.
 *
 * <ul>
 * <li>{@code playground-python.chunk}: the transpiler, the Python runtime and the
 * Playground's adapter ({@code src/python/java}), translated against the application
 * the same way the browser translates user code.
 * <li>{@code playground-python.cn1stubs}: the Python runtime's API, which generated
 * Java compiles against.
 * <li>{@code playground-python.pack}: the data files the transpiler reads.
 * </ul>
 *
 * <p>usage (JDK 11+, run from source): {@code java -cp <class path>
 * BuildPythonToolchain.java <out dir> <work dir> <adapter source dir> <playground
 * classes> <java api jar> <core jar> <transpiler device jar> <python runtime jar>}
 */
public final class BuildPythonToolchain {
    private static final String PYTHON = "com/codename1/python/";
    /** Read by {@code PythonToolchain}, under the same name. */
    private static final String POOL_NAMES = "cn1-python-runtime-pool-names.txt";

    private static final String STRING = "java/lang/String";
    private static final Set<String> STRING_REGEX_MEMBERS = new HashSet<>(Arrays.asList(
            "matches(Ljava/lang/String;)Z",
            "split(Ljava/lang/String;)[Ljava/lang/String;",
            "split(Ljava/lang/String;I)[Ljava/lang/String;",
            "replaceAll(Ljava/lang/String;Ljava/lang/String;)Ljava/lang/String;",
            "replaceFirst(Ljava/lang/String;Ljava/lang/String;)Ljava/lang/String;"));

    private BuildPythonToolchain() {
    }

    public static void main(String[] args) throws Exception {
        if (args.length != 8) {
            System.err.println("usage: BuildPythonToolchain <out> <work> <adapter sources> <playground classes>"
                    + " <java api jar> <core jar> <transpiler device jar> <python runtime jar>");
            System.exit(2);
        }
        Path out = Paths.get(args[0]);
        Path work = Paths.get(args[1]);
        Path playground = Paths.get(args[3]);
        Path transpiler = Paths.get(args[6]);
        Path runtime = Paths.get(args[7]);

        Map<String, byte[]> host = new TreeMap<>();
        readJar(Paths.get(args[4]), "", host);
        readJar(Paths.get(args[5]), "", host);
        readTree(playground, host);
        Map<String, byte[]> runtimeClasses = new TreeMap<>();
        readJar(runtime, PYTHON, runtimeClasses);
        Map<String, byte[]> tools = new TreeMap<>(runtimeClasses);
        readJar(transpiler, PYTHON, tools);
        compileAdapter(Paths.get(args[2]), work, playground, args[5], args[6], args[7]);
        readTree(work, tools);

        tools.replaceAll((name, bytes) -> redirectStringRegex(bytes));
        requireMembers(tools, host);

        String js = JavascriptIncremental.translate(tools, host::get);
        write(out.resolve("playground-python.chunk"), js.getBytes(StandardCharsets.UTF_8));

        Map<String, byte[]> stubs = new TreeMap<>();
        runtimeClasses.forEach((name, bytes) -> stubs.put(name, StubLibrary.stub(bytes)));
        write(out.resolve("playground-python.cn1stubs"), StubLibrary.pack(stubs));

        TreeSet<String> pool = new TreeSet<>();
        for (byte[] b : runtimeClasses.values()) {
            ClassPathReader.poolNames(b, pool);
        }
        write(out.resolve("playground-python.pack"), pack(transpiler, pool));
        System.out.println("python tool chain: " + tools.size() + " classes, " + js.length() + " characters of JavaScript");
    }

    /**
     * {@code String}'s regular expression members go to {@code StringRegex}, as every
     * application build does ({@code BytecodeCompliance}): the device's String has none.
     */
    private static byte[] redirectStringRegex(byte[] bytes) {
        ClassReader reader = new ClassReader(bytes);
        ClassWriter writer = new ClassWriter(0);
        reader.accept(new ClassVisitor(Opcodes.ASM9, writer) {
            @Override
            public MethodVisitor visitMethod(int access, String name, String desc, String signature, String[] exceptions) {
                return new MethodVisitor(Opcodes.ASM9, super.visitMethod(access, name, desc, signature, exceptions)) {
                    @Override
                    public void visitMethodInsn(int opcode, String owner, String member, String memberDesc, boolean itf) {
                        if (STRING.equals(owner) && STRING_REGEX_MEMBERS.contains(member + memberDesc)) {
                            super.visitMethodInsn(Opcodes.INVOKESTATIC, "com/codename1/util/regex/StringRegex", member,
                                    "(Ljava/lang/String;" + memberDesc.substring(1), false);
                        } else {
                            super.visitMethodInsn(opcode, owner, member, memberDesc, itf);
                        }
                    }
                };
            }
        }, 0);
        return writer.toByteArray();
    }

    /**
     * Fails for a method the browser does not have. The translator emits such a call
     * without a word, and it would fail in a visitor's Python program instead.
     */
    private static void requireMembers(Map<String, byte[]> tools, Map<String, byte[]> host) {
        Map<String, byte[]> all = new TreeMap<>(host);
        all.putAll(tools);
        Map<String, List<String>> supers = new HashMap<>();
        Map<String, Set<String>> methods = new HashMap<>();
        all.forEach((name, bytes) -> new ClassReader(bytes).accept(new ClassVisitor(Opcodes.ASM9) {
            @Override
            public void visit(int version, int access, String n, String signature, String superName, String[] interfaces) {
                List<String> up = new ArrayList<>(Arrays.asList(interfaces == null ? new String[0] : interfaces));
                up.add(superName == null ? "java/lang/Object" : superName);
                supers.put(name, up);
            }

            @Override
            public MethodVisitor visitMethod(int access, String n, String desc, String signature, String[] exceptions) {
                methods.computeIfAbsent(name, k -> new HashSet<>()).add(n + desc);
                return null;
            }
        }, ClassReader.SKIP_CODE));
        TreeSet<String> missing = new TreeSet<>();
        tools.forEach((name, bytes) -> new ClassReader(bytes).accept(new ClassVisitor(Opcodes.ASM9) {
            @Override
            public MethodVisitor visitMethod(int access, String n, String desc, String signature, String[] exceptions) {
                return new MethodVisitor(Opcodes.ASM9) {
                    @Override
                    public void visitMethodInsn(int opcode, String owner, String member, String memberDesc, boolean itf) {
                        if (owner.charAt(0) != '[' && !declares(owner, member + memberDesc, supers, methods, new HashSet<>())) {
                            missing.add(owner + "." + member + memberDesc + " (called by " + name + ")");
                        }
                    }
                };
            }
        }, 0));
        if (!missing.isEmpty()) {
            throw new IllegalStateException("the Python tool chain calls what the browser does not have:\n  "
                    + String.join("\n  ", missing));
        }
    }

    private static boolean declares(String owner, String member, Map<String, List<String>> supers,
            Map<String, Set<String>> methods, Set<String> seen) {
        if (!seen.add(owner)) {
            return false;
        }
        if (methods.getOrDefault(owner, Collections.emptySet()).contains(member)) {
            return true;
        }
        for (String s : supers.getOrDefault(owner, Collections.emptyList())) {
            if (declares(s, member, supers, methods, seen)) {
                return true;
            }
        }
        return false;
    }

    /** The adapter, compiled for the release the application's own classes are. */
    private static void compileAdapter(Path sources, Path work, Path playground, String... jars) throws IOException {
        // A class whose source is gone must not reach the chunk from the last build's output.
        if (Files.exists(work)) {
            try (Stream<Path> old = Files.walk(work)) {
                for (Path f : (Iterable<Path>) old.filter(x -> x.toString().endsWith(".class"))::iterator) {
                    Files.delete(f);
                }
            }
        }
        Files.createDirectories(work);
        List<String> options = new ArrayList<>(Arrays.asList("-nowarn", "-source", "8", "-target", "8", "-Xlint:-options",
                "-encoding", "US-ASCII", "-d", work.toString(), "-cp",
                playground + java.io.File.pathSeparator + String.join(java.io.File.pathSeparator, jars)));
        try (Stream<Path> files = Files.walk(sources)) {
            files.map(Path::toString).filter(f -> f.endsWith(".java")).sorted().forEach(options::add);
        }
        JavaCompiler javac = ToolProvider.getSystemJavaCompiler();
        if (javac == null) {
            throw new IllegalStateException("the Python tool chain needs a JDK, not a JRE");
        }
        if (javac.run(null, null, null, options.toArray(new String[0])) != 0) {
            throw new IllegalStateException("the Python tool chain adapter does not compile");
        }
    }

    /**
     * The transpiler's resources in one gzipped file (a browser bundle's resources are
     * flat): a count, then path, length and bytes for each, sorted.
     */
    private static byte[] pack(Path transpiler, TreeSet<String> pool) throws IOException {
        Map<String, byte[]> entries = new TreeMap<>();
        try (ZipFile z = new ZipFile(transpiler.toFile())) {
            for (Enumeration<? extends ZipEntry> e = z.entries(); e.hasMoreElements();) {
                ZipEntry ze = e.nextElement();
                if (!ze.isDirectory() && !ze.getName().endsWith(".class") && !ze.getName().startsWith("META-INF/")) {
                    entries.put(ze.getName(), read(z, ze));
                }
            }
        }
        entries.put(POOL_NAMES, (String.join("\n", pool) + "\n").getBytes(StandardCharsets.UTF_8));
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataOutputStream d = new DataOutputStream(new GZIPOutputStream(bytes))) {
            d.writeInt(entries.size());
            for (Map.Entry<String, byte[]> en : entries.entrySet()) {
                d.writeUTF(en.getKey());
                d.writeInt(en.getValue().length);
                d.write(en.getValue());
            }
        }
        return bytes.toByteArray();
    }

    private static void readJar(Path jar, String prefix, Map<String, byte[]> into) throws IOException {
        try (ZipFile z = new ZipFile(jar.toFile())) {
            for (Enumeration<? extends ZipEntry> e = z.entries(); e.hasMoreElements();) {
                ZipEntry ze = e.nextElement();
                String n = ze.getName();
                if (n.endsWith(".class") && n.startsWith(prefix) && !n.startsWith("META-INF/")
                        && !n.endsWith("-info.class")) {
                    into.put(n.substring(0, n.length() - 6), read(z, ze));
                }
            }
        }
    }

    private static void readTree(Path root, Map<String, byte[]> into) throws IOException {
        try (Stream<Path> files = Files.walk(root)) {
            for (Path p : (Iterable<Path>) files.filter(f -> f.toString().endsWith(".class"))::iterator) {
                String n = root.relativize(p).toString().replace('\\', '/');
                into.put(n.substring(0, n.length() - 6), Files.readAllBytes(p));
            }
        }
    }

    private static byte[] read(ZipFile z, ZipEntry ze) throws IOException {
        try (InputStream in = z.getInputStream(ze)) {
            return in.readAllBytes();
        }
    }

    private static void write(Path file, byte[] bytes) throws IOException {
        Files.createDirectories(file.getParent());
        Files.write(file, bytes);
    }
}
